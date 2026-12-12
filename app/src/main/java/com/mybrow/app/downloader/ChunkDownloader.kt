package com.mybrow.app.downloader

import android.content.Context
import com.mybrow.app.data.DownloadCategory
import com.mybrow.app.data.DownloadChunkEntity
import com.mybrow.app.data.DownloadDao
import com.mybrow.app.data.DownloadEntity
import com.mybrow.app.data.DownloadStatus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.RandomAccessFile
import java.util.concurrent.atomic.AtomicLong

/**
 * IDM-style multi-connection HTTP/HTTPS downloader with byte-range chunk persistence.
 */
class ChunkDownloader(
    private val context: Context,
    private val okHttpClient: OkHttpClient,
    private val downloadDao: DownloadDao
) {
    suspend fun execute(
        initialEntity: DownloadEntity,
        isCancelledOrPaused: () -> Boolean,
        onProgressSnapshot: (downloaded: Long, total: Long, speedBps: Long, etaSec: Long) -> Unit
    ): Result<DownloadCompletion> = coroutineScope {
        val tempDir = File(initialEntity.tempDir).apply { mkdirs() }
        val stagingFile = File(tempDir, "payload.part")

        try {
            // 1. Probe metadata if totalBytes unknown or first start
            var entity = initialEntity
            var chunks = downloadDao.getChunks(entity.id)

            if (chunks.isEmpty()) {
                val probe = probeRemote(entity)
                val ranges = ChunkPlanner.planRanges(
                    totalBytes = probe.totalBytes,
                    requestedThreads = entity.threadCount,
                    supportsRange = probe.supportsRange
                )
                val resolvedName = probe.suggestedName ?: entity.fileName
                val resolvedMime = probe.mimeType ?: entity.mimeType
                entity = entity.copy(
                    finalUrl = probe.finalUrl,
                    totalBytes = probe.totalBytes,
                    supportsRange = probe.supportsRange,
                    mimeType = resolvedMime,
                    fileName = resolvedName,
                    category = DownloadCategory.fromFileNameAndMime(resolvedName, resolvedMime)
                )
                downloadDao.update(entity)

                if (probe.totalBytes > 0L) {
                    RandomAccessFile(stagingFile, "rw").use { raf ->
                        raf.setLength(probe.totalBytes)
                    }
                }

                val newChunks = ranges.map { r ->
                    DownloadChunkEntity(
                        downloadId = entity.id,
                        chunkIndex = r.index,
                        startByte = r.startByte,
                        endByte = r.endByte
                    )
                }
                downloadDao.insertChunks(newChunks)
                chunks = downloadDao.getChunks(entity.id)
            }

            val totalBytes = entity.totalBytes
            val totalDownloaded = AtomicLong(chunks.sumOf { it.downloadedBytes })

            // Periodic speed / ETA reporter & Room progress updater
            val reporterJob = launch(Dispatchers.IO) {
                var lastBytes = totalDownloaded.get()
                var lastTime = System.currentTimeMillis()
                while (isActive && !isCancelledOrPaused()) {
                    delay(500L)
                    val now = System.currentTimeMillis()
                    val current = totalDownloaded.get()
                    val dtMs = (now - lastTime).coerceAtLeast(1L)
                    val speed = ((current - lastBytes) * 1000L) / dtMs
                    val eta = if (totalBytes > 0L && speed > 0L) (totalBytes - current) / speed else -1L
                    lastBytes = current
                    lastTime = now
                    downloadDao.updateProgress(entity.id, current, totalBytes, speed, eta)
                    onProgressSnapshot(current, totalBytes, speed, eta)
                }
            }

            try {
                val jobs = chunks.filter { !it.completed }.map { chunk ->
                    async(Dispatchers.IO) {
                        downloadChunk(entity, chunk, stagingFile, totalDownloaded, isCancelledOrPaused)
                    }
                }
                jobs.awaitAll()
            } finally {
                reporterJob.cancel()
            }

            if (isCancelledOrPaused()) {
                return@coroutineScope Result.failure(CancellationException("Paused or canceled"))
            }

            downloadDao.updateStatus(entity.id, DownloadStatus.MERGING)
            val finalSize = stagingFile.length()
            val exportedUri = MediaStoreExporter.exportToDownloads(
                context = context,
                sourceFile = stagingFile,
                displayName = entity.fileName,
                mimeType = entity.mimeType
            ) ?: error("Failed to export file to Downloads/Mybrow")

            tempDir.deleteRecursively()
            downloadDao.deleteChunks(entity.id)
            Result.success(DownloadCompletion(exportedUri.toString(), finalSize))
        } catch (ce: CancellationException) {
            Result.failure(ce)
        } catch (t: Throwable) {
            Result.failure(t)
        }
    }

    private suspend fun downloadChunk(
        entity: DownloadEntity,
        chunk: DownloadChunkEntity,
        stagingFile: File,
        totalDownloaded: AtomicLong,
        isCancelledOrPaused: () -> Boolean
    ) {
        val currentOffset = chunk.startByte + chunk.downloadedBytes
        if (chunk.endByte >= 0L && currentOffset > chunk.endByte) {
            downloadDao.updateChunkProgress(chunk.id, chunk.downloadedBytes, true)
            return
        }

        val reqBuilder = buildBaseRequest(entity.finalUrl, entity)
        if (chunk.endByte >= 0L) {
            reqBuilder.header("Range", "bytes=$currentOffset-${chunk.endByte}")
        } else if (currentOffset > 0L && entity.supportsRange) {
            reqBuilder.header("Range", "bytes=$currentOffset-")
        }

        okHttpClient.newCall(reqBuilder.build()).execute().use { resp ->
            if (!resp.isSuccessful && resp.code != 206) {
                error("HTTP ${resp.code} while downloading chunk ${chunk.chunkIndex}")
            }

            // If server ignored Range on a 200 OK for non-zero offset, reset to 0 and subtract prior count
            val resetFromZero = resp.code == 200 && currentOffset > 0L
            val startWritePos = if (resetFromZero) 0L else currentOffset
            var chunkDownloaded = if (resetFromZero) {
                totalDownloaded.addAndGet(-chunk.downloadedBytes)
                0L
            } else {
                chunk.downloadedBytes
            }

            val bodyStream = resp.body?.byteStream() ?: error("Empty response body")
            RandomAccessFile(stagingFile, "rw").use { raf ->
                raf.seek(startWritePos)
                val buf = ByteArray(32 * 1024)
                var lastPersistTime = System.currentTimeMillis()
                while (!isCancelledOrPaused()) {
                    val read = bodyStream.read(buf)
                    if (read == -1) break
                    raf.write(buf, 0, read)
                    chunkDownloaded += read
                    totalDownloaded.addAndGet(read.toLong())

                    val now = System.currentTimeMillis()
                    if (now - lastPersistTime >= 500L) {
                        downloadDao.updateChunkProgress(chunk.id, chunkDownloaded, false)
                        lastPersistTime = now
                    }
                }
            }
            val done = !isCancelledOrPaused()
            downloadDao.updateChunkProgress(chunk.id, chunkDownloaded, done)
        }
    }

    private data class ProbeResult(
        val finalUrl: String,
        val totalBytes: Long,
        val supportsRange: Boolean,
        val mimeType: String?,
        val suggestedName: String?
    )

    private fun probeRemote(entity: DownloadEntity): ProbeResult {
        var headProbe: ProbeResult? = null
        val headReq = buildBaseRequest(entity.url, entity).head().build()
        runCatching {
            okHttpClient.newCall(headReq).execute().use { resp ->
                if (resp.isSuccessful) {
                    val len = resp.header("Content-Length")?.toLongOrNull() ?: -1L
                    val acceptRanges = resp.header("Accept-Ranges")?.equals("bytes", ignoreCase = true) == true
                    val ct = resp.header("Content-Type")?.substringBefore(';')?.trim()
                    val name = parseDispositionName(resp.header("Content-Disposition"))
                    headProbe = ProbeResult(
                        finalUrl = resp.request.url.toString(),
                        totalBytes = len,
                        supportsRange = acceptRanges && len > 0L,
                        mimeType = ct,
                        suggestedName = name
                    )
                }
            }
        }
        val hp = headProbe
        if (hp != null && hp.supportsRange && hp.totalBytes > 0L) {
            return hp
        }

        // Probe tiny range GET (many CDNs strip Accept-Ranges on HEAD or block HEAD)
        val rangeReq = buildBaseRequest(hp?.finalUrl ?: entity.url, entity).header("Range", "bytes=0-0").build()
        runCatching {
            okHttpClient.newCall(rangeReq).execute().use { resp ->
                val cr = resp.header("Content-Range") // bytes 0-0/12345
                val total = cr?.substringAfter('/')?.toLongOrNull()
                    ?: resp.header("Content-Length")?.toLongOrNull()
                    ?: hp?.totalBytes
                    ?: -1L
                val supports = resp.code == 206 && total > 0L
                val ct = resp.header("Content-Type")?.substringBefore(';')?.trim() ?: hp?.mimeType
                val name = parseDispositionName(resp.header("Content-Disposition")) ?: hp?.suggestedName
                return ProbeResult(
                    finalUrl = resp.request.url.toString(),
                    totalBytes = total,
                    supportsRange = supports,
                    mimeType = ct,
                    suggestedName = name
                )
            }
        }
        return hp ?: ProbeResult(entity.url, -1L, false, null, null)
    }

    private fun parseDispositionName(header: String?): String? {
        if (header.isNullOrBlank()) return null
        val match = Regex("""filename\*?=(?:UTF-8'')?"?([^";\r\n]+)"?""", RegexOption.IGNORE_CASE)
            .find(header)
        return match?.groupValues?.getOrNull(1)?.trim()?.takeIf { it.isNotBlank() }
    }

    private fun buildBaseRequest(url: String, entity: DownloadEntity): Request.Builder {
        return Request.Builder().url(url).apply {
            entity.referer?.takeIf { it.isNotBlank() }?.let { header("Referer", it) }
            entity.userAgent?.takeIf { it.isNotBlank() }?.let { header("User-Agent", it) }
            entity.cookies?.takeIf { it.isNotBlank() }?.let { header("Cookie", it) }
        }
    }
}
