package com.mybrow.app.downloader

import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import com.mybrow.app.data.DownloadCategory
import com.mybrow.app.data.DownloadDao
import com.mybrow.app.data.DownloadEntity
import com.mybrow.app.data.DownloadStatus
import com.mybrow.app.data.DownloadType
import com.mybrow.app.data.PreferencesRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.io.File
import java.util.UUID

class DownloadManagerController(
    private val context: Context,
    private val downloadDao: DownloadDao,
    private val preferencesRepository: PreferencesRepository
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val activeDownloads: Flow<List<DownloadEntity>> = downloadDao.observeActive()
    val completedDownloads: Flow<List<DownloadEntity>> = downloadDao.observeCompleted()

    fun enqueueDownload(
        url: String,
        fileName: String,
        mimeType: String = "application/octet-stream",
        type: DownloadType = DownloadType.DIRECT,
        qualityLabel: String? = null,
        audioUrl: String? = null,
        referer: String? = null,
        userAgent: String? = null,
        cookies: String? = null,
        totalBytesHint: Long = -1L
    ) {
        scope.launch {
            val prefs = preferencesRepository.preferences.first()
            val cleanName = sanitizeFileName(fileName)
            val stagingDir = File(context.cacheDir, "dl_${UUID.randomUUID()}").apply { mkdirs() }
            val entity = DownloadEntity(
                url = url,
                finalUrl = url,
                fileName = cleanName,
                mimeType = mimeType,
                category = DownloadCategory.fromFileNameAndMime(cleanName, mimeType),
                type = type,
                totalBytes = totalBytesHint,
                status = DownloadStatus.QUEUED,
                threadCount = prefs.threadsPerDownload,
                referer = referer,
                userAgent = userAgent,
                cookies = cookies,
                qualityLabel = qualityLabel ?: if (type == DownloadType.DIRECT) "${prefs.threadsPerDownload}x IDM" else "HLS",
                audioUrl = audioUrl,
                tempDir = stagingDir.absolutePath
            )
            downloadDao.insert(entity)
            startService()
        }
    }

    fun pause(id: Long) {
        val intent = Intent(context, DownloadService::class.java).apply {
            action = DownloadService.ACTION_PAUSE
            putExtra(DownloadService.EXTRA_DOWNLOAD_ID, id)
        }
        context.startService(intent)
    }

    fun resume(id: Long) {
        scope.launch {
            downloadDao.updateStatus(id, DownloadStatus.QUEUED)
            startService()
        }
    }

    fun retry(id: Long) = resume(id)

    fun refreshUrlAndRetry(id: Long, newUrl: String) {
        scope.launch {
            downloadDao.refreshUrl(id, newUrl)
            startService()
        }
    }

    fun rename(id: Long, newName: String) {
        scope.launch {
            downloadDao.rename(id, sanitizeFileName(newName))
        }
    }

    fun cancelAndDelete(entity: DownloadEntity) {
        val intent = Intent(context, DownloadService::class.java).apply {
            action = DownloadService.ACTION_CANCEL
            putExtra(DownloadService.EXTRA_DOWNLOAD_ID, entity.id)
        }
        context.startService(intent)
    }

    fun deleteCompleted(entities: List<DownloadEntity>) {
        scope.launch {
            entities.forEach { entity ->
                entity.contentUri?.let { uriStr ->
                    runCatching {
                        context.contentResolver.delete(android.net.Uri.parse(uriStr), null, null)
                    }
                }
                runCatching { File(entity.tempDir).deleteRecursively() }
            }
            downloadDao.deleteByIds(entities.map { it.id })
        }
    }

    private fun startService() {
        val intent = Intent(context, DownloadService::class.java).setAction(DownloadService.ACTION_START)
        ContextCompat.startForegroundService(context, intent)
    }

    private fun sanitizeFileName(raw: String): String {
        val clean = raw.trim().replace(Regex("[\\\\/:*?\"<>|]"), "_")
        return clean.ifBlank { "download_${System.currentTimeMillis()}" }.take(120)
    }
}
