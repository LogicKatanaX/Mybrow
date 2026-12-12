package com.mybrow.app.downloader

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.mybrow.app.MainActivity
import com.mybrow.app.MybrowApp
import com.mybrow.app.R
import com.mybrow.app.data.DownloadEntity
import com.mybrow.app.data.DownloadStatus
import com.mybrow.app.data.DownloadType
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap

class DownloadService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val activeJobs = ConcurrentHashMap<Long, Job>()
    private val pausedOrCanceledFlags = ConcurrentHashMap<Long, Boolean>()
    private var dispatcherLoopStarted = false

    private lateinit var app: MybrowApp
    private lateinit var chunkDownloader: ChunkDownloader
    private lateinit var hlsDownloader: HlsDownloader

    override fun onCreate() {
        super.onCreate()
        app = application as MybrowApp
        chunkDownloader = ChunkDownloader(this, app.okHttpClient, app.database.downloadDao())
        hlsDownloader = HlsDownloader(this, app.okHttpClient, app.database.downloadDao())
        ensureChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_PAUSE -> {
                val id = intent.getLongExtra(EXTRA_DOWNLOAD_ID, -1L)
                if (id > 0L) pauseDownload(id)
            }
            ACTION_PAUSE_ALL -> {
                activeJobs.keys.forEach { pauseDownload(it) }
            }
            ACTION_CANCEL -> {
                val id = intent.getLongExtra(EXTRA_DOWNLOAD_ID, -1L)
                if (id > 0L) cancelDownload(id)
            }
            else -> {
                promoteForeground("Preparing downloads…", 0, 0)
                startQueueDispatcherIfNeeded()
            }
        }
        return START_STICKY
    }

    private fun startQueueDispatcherIfNeeded() {
        if (dispatcherLoopStarted) return
        dispatcherLoopStarted = true

        serviceScope.launch {
            val dao = app.database.downloadDao()
            while (true) {
                val prefs = app.preferencesRepository.preferences.first()
                val runnable = dao.getRunnableDownloads()
                val activeCount = activeJobs.size

                if (runnable.isEmpty() && activeCount == 0) {
                    dispatcherLoopStarted = false
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf()
                    break
                }

                if (prefs.wifiOnlyDownloads && !isOnWifi()) {
                    promoteForeground("Waiting for Wi-Fi…", 0, runnable.size)
                    delay(2000L)
                    continue
                }

                val slotsAvailable = (prefs.maxConcurrentDownloads - activeCount).coerceAtLeast(0)
                if (slotsAvailable > 0) {
                    val toStart = runnable
                        .filter { !activeJobs.containsKey(it.id) }
                        .take(slotsAvailable)
                    for (item in toStart) {
                        launchDownloadJob(item)
                    }
                }

                updateSummaryNotification(runnable)
                delay(800L)
            }
        }
    }

    private fun launchDownloadJob(entity: DownloadEntity) {
        pausedOrCanceledFlags[entity.id] = false
        val job = serviceScope.launch {
            val dao = app.database.downloadDao()
            dao.updateStatus(entity.id, DownloadStatus.DOWNLOADING)

            val result = when (entity.type) {
                DownloadType.HLS -> hlsDownloader.execute(
                    entity = entity,
                    isCancelledOrPaused = { pausedOrCanceledFlags[entity.id] == true },
                    onProgressSnapshot = { _, _, _ -> }
                )
                DownloadType.DIRECT, DownloadType.DASH -> chunkDownloader.execute(
                    initialEntity = entity,
                    isCancelledOrPaused = { pausedOrCanceledFlags[entity.id] == true },
                    onProgressSnapshot = { _, _, _, _ -> }
                )
            }

            if (pausedOrCanceledFlags[entity.id] == true) {
                // Keep PAUSED or CANCELED status set by caller
            } else if (result.isSuccess) {
                val completion = result.getOrNull()
                val current = dao.getById(entity.id)
                if (current != null && completion != null) {
                    val finalBytes = if (completion.finalBytes > 0L) completion.finalBytes else current.downloadedBytes
                    dao.update(
                        current.copy(
                            status = DownloadStatus.COMPLETED,
                            contentUri = completion.contentUri,
                            speedBytesPerSec = 0L,
                            etaSeconds = 0L,
                            totalBytes = if (current.totalBytes > 0L) current.totalBytes else finalBytes,
                            downloadedBytes = finalBytes,
                            updatedAt = System.currentTimeMillis()
                        )
                    )
                }
                showCompletedNotification(entity.fileName)
            } else {
                val msg = result.exceptionOrNull()?.message ?: "Download failed"
                dao.updateStatus(entity.id, DownloadStatus.FAILED, error = msg)
            }

            activeJobs.remove(entity.id)
            pausedOrCanceledFlags.remove(entity.id)
        }
        activeJobs[entity.id] = job
    }

    private fun pauseDownload(id: Long) {
        pausedOrCanceledFlags[id] = true
        activeJobs[id]?.cancel()
        activeJobs.remove(id)
        serviceScope.launch {
            app.database.downloadDao().updateStatus(id, DownloadStatus.PAUSED)
        }
    }

    private fun cancelDownload(id: Long) {
        pausedOrCanceledFlags[id] = true
        activeJobs[id]?.cancel()
        activeJobs.remove(id)
        serviceScope.launch {
            val dao = app.database.downloadDao()
            val item = dao.getById(id)
            if (item != null) {
                runCatching { java.io.File(item.tempDir).deleteRecursively() }
                dao.deleteById(id)
            }
        }
    }

    private fun isOnWifi(): Boolean {
        val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val network = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(network) ?: return false
        return caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
    }

    private fun ensureChannel() {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val ch = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.download_channel_name),
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = getString(R.string.download_channel_desc)
        }
        nm.createNotificationChannel(ch)
    }

    private fun updateSummaryNotification(runnable: List<DownloadEntity>) {
        if (runnable.isEmpty()) return
        val first = runnable.first()
        val total = runnable.sumOf { if (it.totalBytes > 0) it.totalBytes else 0L }
        val done = runnable.sumOf { it.downloadedBytes }
        val pct = if (total > 0L) ((done * 100L) / total).toInt().coerceIn(0, 100) else 0
        val title = if (runnable.size == 1) first.fileName else "${runnable.size} active downloads"
        promoteForeground(title, pct, runnable.size)
    }

    private fun promoteForeground(title: String, progressPct: Int, count: Int) {
        val openIntent = Intent(this, MainActivity::class.java).apply {
            putExtra(EXTRA_OPEN_DOWNLOADS, true)
        }
        val contentPending = PendingIntent.getActivity(
            this, 0, openIntent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val pauseAllPending = PendingIntent.getService(
            this, 1,
            Intent(this, DownloadService::class.java).setAction(ACTION_PAUSE_ALL),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification: Notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(title)
            .setContentText(if (count > 0 && progressPct > 0) "$progressPct% completed" else "Downloading in background")
            .setProgress(100, progressPct, progressPct == 0)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(contentPending)
            .addAction(android.R.drawable.ic_media_pause, "Pause All", pauseAllPending)
            .build()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun showCompletedNotification(fileName: String) {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val openIntent = Intent(this, MainActivity::class.java).apply {
            putExtra(EXTRA_OPEN_DOWNLOADS, true)
        }
        val pi = PendingIntent.getActivity(
            this, fileName.hashCode(), openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notif = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setContentTitle("Download complete")
            .setContentText(fileName)
            .setAutoCancel(true)
            .setContentIntent(pi)
            .build()
        nm.notify(fileName.hashCode(), notif)
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        serviceScope.cancel()
        super.onDestroy()
    }

    companion object {
        const val CHANNEL_ID = "mybrow_downloads"
        const val NOTIFICATION_ID = 4041
        const val ACTION_START = "com.mybrow.app.action.START_DOWNLOADS"
        const val ACTION_PAUSE = "com.mybrow.app.action.PAUSE_DOWNLOAD"
        const val ACTION_PAUSE_ALL = "com.mybrow.app.action.PAUSE_ALL"
        const val ACTION_CANCEL = "com.mybrow.app.action.CANCEL_DOWNLOAD"
        const val EXTRA_DOWNLOAD_ID = "extra_download_id"
        const val EXTRA_OPEN_DOWNLOADS = "extra_open_downloads"
    }
}
