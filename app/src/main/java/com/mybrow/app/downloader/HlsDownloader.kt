package com.mybrow.app.downloader

import android.content.Context
import com.mybrow.app.data.DownloadDao
import com.mybrow.app.data.DownloadEntity
import com.mybrow.app.data.DownloadStatus
import com.mybrow.app.sniffer.M3u8Parser
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Downloads HLS (.m3u8) streams concurrently (with AES-128 key decryption + Pause/Resume)
 * and remuxes segments into a clean .mp4 using zero-FFmpeg MediaExtractor + MediaMuxer.
 */
class HlsDownloader(
    private val context: Context,
    private val okHttpClient: OkHttpClient,
    private val downloadDao: DownloadDao
) {
    suspend fun execute(
        entity: DownloadEntity,
        isCancelledOrPaused: () -> Boolean,
        onProgressSnapshot: (downloadedBytes: Long, estTotalBytes: Long, speedBps: Long) -> Unit
    ): Result<DownloadCompletion> = coroutineScope {
        val tempDir = File(entity.tempDir).apply { mkdirs() }
        val videoSegDir = File(tempDir, "video").apply { mkdirs() }
        val audioSegDir = File(tempDir, "audio").apply { mkdirs() }

        try {
            var mediaPlaylistUrl = entity.url
            var playlistText = fetchText(mediaPlaylistUrl, entity)
                ?: error("Failed to fetch HLS playlist")

            var parsed = M3u8Parser.parse(mediaPlaylistUrl, playlistText)
            if (parsed.isMaster) {
                val chosen = parsed.variants.firstOrNull() ?: error("Master playlist has no variants")
                mediaPlaylistUrl = chosen.url
                playlistText = fetchText(mediaPlaylistUrl, entity)
                    ?: error("Failed to fetch HLS variant playlist")
                parsed = M3u8Parser.parse(mediaPlaylistUrl, playlistText)
            }

            if (parsed.isEncryptedDrm) {
                error("DRM-protected HLS streams cannot be downloaded")
            }
            if (parsed.segments.isEmpty()) {
                error("HLS playlist contains no media segments")
            }

            val totalBytesCounter = AtomicLong(0L)
            val completedSegs = AtomicInteger(0)
            val totalSegs = parsed.segments.size
            val keyCache = ConcurrentHashMap<String, ByteArray>()
            val startTime = System.currentTimeMillis()

            val concurrency = entity.threadCount.coerceIn(1, 6)
            val semaphore = Semaphore(concurrency)

            // Download optional fMP4 init segment
            val initFile = parsed.initMapUrl?.let { mapUrl ->
                val f = File(videoSegDir, "init.mp4")
                if (!f.exists()) {
                    val bytes = fetchBytes(mapUrl, entity) ?: error("Failed to fetch HLS init segment")
                    f.writeBytes(bytes)
                }
                f
            }

            // Download all video segments with Pause/Resume skip support
            val jobs = parsed.segments.mapIndexed { idx, seg ->
                async(Dispatchers.IO) {
                    if (isCancelledOrPaused()) return@async
                    val segFile = File(videoSegDir, "seg_${idx.toString().padStart(6, '0')}.ts")
                    if (segFile.exists() && segFile.length() > 0L) {
                        totalBytesCounter.addAndGet(segFile.length())
                        completedSegs.incrementAndGet()
                        return@async
                    }

                    semaphore.withPermit {
                        if (isCancelledOrPaused()) return@withPermit
                        var data = fetchBytesWithRetry(seg.url, entity)
                            ?: error("Failed segment $idx")
                        val key = seg.key
                        if (key != null && key.method.equals("AES-128", ignoreCase = true) && key.uri != null) {
                            val keyBytes = keyCache.getOrPut(key.uri) {
                                fetchBytesWithRetry(key.uri, entity) ?: error("Failed AES key")
                            }
                            data = decryptAes128(data, keyBytes, key.ivHex, seg.sequenceNumber)
                        }
                        val tmpPart = File(videoSegDir, "seg_${idx.toString().padStart(6, '0')}.part")
                        tmpPart.writeBytes(data)
                        tmpPart.renameTo(segFile)

                        val downloadedNow = totalBytesCounter.addAndGet(data.size.toLong())
                        val doneCount = completedSegs.incrementAndGet()
                        val estTotal = if (doneCount > 0) (downloadedNow * totalSegs) / doneCount else -1L
                        val elapsedSec = ((System.currentTimeMillis() - startTime) / 1000L).coerceAtLeast(1L)
                        val speed = downloadedNow / elapsedSec
                        val eta = if (estTotal > downloadedNow && speed > 0L) (estTotal - downloadedNow) / speed else -1L
                        downloadDao.updateProgress(entity.id, downloadedNow, estTotal, speed, eta)
                        onProgressSnapshot(downloadedNow, estTotal, speed)
                    }
                }
            }
            jobs.awaitAll()

            if (isCancelledOrPaused()) {
                return@coroutineScope Result.failure(CancellationException("Paused or canceled"))
            }

            // Optional separate audio track
            var combinedAudioFile: File? = null
            if (!entity.audioUrl.isNullOrBlank()) {
                val audioText = fetchText(entity.audioUrl, entity)
                if (audioText != null) {
                    val audioParsed = M3u8Parser.parse(entity.audioUrl, audioText)
                    if (!audioParsed.isMaster && audioParsed.segments.isNotEmpty() && !audioParsed.isEncryptedDrm) {
                        audioParsed.segments.mapIndexed { idx, seg ->
                            async(Dispatchers.IO) {
                                if (isCancelledOrPaused()) return@async
                                val f = File(audioSegDir, "aud_${idx.toString().padStart(6, '0')}.ts")
                                if (!f.exists()) {
                                    semaphore.withPermit {
                                        fetchBytesWithRetry(seg.url, entity)?.let { f.writeBytes(it) }
                                    }
                                }
                            }
                        }.awaitAll()
                        combinedAudioFile = File(tempDir, "audio_combined.ts")
                        concatenateFiles(
                            files = (0 until audioParsed.segments.size).map {
                                File(audioSegDir, "aud_${it.toString().padStart(6, '0')}.ts")
                            },
                            dest = combinedAudioFile
                        )
                    }
                }
            }

            if (isCancelledOrPaused()) {
                return@coroutineScope Result.failure(CancellationException("Paused or canceled"))
            }

            downloadDao.updateStatus(entity.id, DownloadStatus.MERGING)

            val combinedVideoFile = File(tempDir, "video_combined.ts")
            val orderedSegments = buildList {
                if (initFile != null) add(initFile)
                for (i in 0 until totalSegs) {
                    add(File(videoSegDir, "seg_${i.toString().padStart(6, '0')}.ts"))
                }
            }
            concatenateFiles(orderedSegments, combinedVideoFile)

            val outputMp4 = File(tempDir, "output.mp4")
            val remuxed = if (initFile == null) {
                Mp4Remuxer.remuxToMp4(combinedVideoFile, combinedAudioFile, outputMp4)
            } else {
                // fMP4 init + m4s already form an MP4 byte stream
                combinedVideoFile.renameTo(outputMp4)
            }

            val finalFile = if (remuxed && outputMp4.exists()) outputMp4 else combinedVideoFile
            val finalSize = finalFile.length()
            val finalName = if (finalFile == outputMp4) ensureMp4Extension(entity.fileName) else entity.fileName.substringBeforeLast('.') + ".ts"
            val finalMime = if (finalFile == outputMp4) "video/mp4" else "video/mp2t"

            val exportedUri = MediaStoreExporter.exportToDownloads(
                context = context,
                sourceFile = finalFile,
                displayName = finalName,
                mimeType = finalMime
            ) ?: error("Failed to save HLS video to Downloads/Mybrow")

            tempDir.deleteRecursively()
            Result.success(DownloadCompletion(exportedUri.toString(), finalSize))
        } catch (ce: CancellationException) {
            Result.failure(ce)
        } catch (t: Throwable) {
            Result.failure(t)
        }
    }

    private fun concatenateFiles(files: List<File>, dest: File) {
        FileOutputStream(dest).use { out ->
            val buf = ByteArray(64 * 1024)
            for (file in files) {
                if (!file.exists()) continue
                file.inputStream().use { inp ->
                    while (true) {
                        val read = inp.read(buf)
                        if (read == -1) break
                        out.write(buf, 0, read)
                    }
                }
            }
        }
    }

    private fun ensureMp4Extension(name: String): String {
        val base = name.substringBeforeLast('.')
        return "$base.mp4"
    }

    private fun decryptAes128(
        data: ByteArray,
        keyBytes: ByteArray,
        ivHex: String?,
        sequenceNumber: Long
    ): ByteArray {
        val iv = ByteArray(16)
        if (!ivHex.isNullOrBlank()) {
            val hex = ivHex.removePrefix("0x").removePrefix("0X").padStart(32, '0')
            for (i in 0 until 16) {
                iv[i] = hex.substring(i * 2, i * 2 + 2).toInt(16).toByte()
            }
        } else {
            // Standard RFC 8216: sequence number big-endian in last 8 bytes
            var seq = sequenceNumber
            for (i in 15 downTo 8) {
                iv[i] = (seq and 0xFF).toByte()
                seq = seq ushr 8
            }
        }
        val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(keyBytes, "AES"), IvParameterSpec(iv))
        return cipher.doFinal(data)
    }

    private fun fetchText(url: String, entity: DownloadEntity): String? {
        val req = buildReq(url, entity)
        return runCatching {
            okHttpClient.newCall(req).execute().use { resp ->
                if (resp.isSuccessful) resp.body?.string() else null
            }
        }.getOrNull()
    }

    private fun fetchBytesWithRetry(url: String, entity: DownloadEntity, attempts: Int = 3): ByteArray? {
        repeat(attempts) {
            fetchBytes(url, entity)?.let { return it }
        }
        return null
    }

    private fun fetchBytes(url: String, entity: DownloadEntity): ByteArray? {
        val req = buildReq(url, entity)
        return runCatching {
            okHttpClient.newCall(req).execute().use { resp ->
                if (resp.isSuccessful) resp.body?.bytes() else null
            }
        }.getOrNull()
    }

    private fun buildReq(url: String, entity: DownloadEntity): Request {
        return Request.Builder().url(url).apply {
            entity.referer?.takeIf { it.isNotBlank() }?.let { header("Referer", it) }
            entity.userAgent?.takeIf { it.isNotBlank() }?.let { header("User-Agent", it) }
            entity.cookies?.takeIf { it.isNotBlank() }?.let { header("Cookie", it) }
        }.build()
    }
}
