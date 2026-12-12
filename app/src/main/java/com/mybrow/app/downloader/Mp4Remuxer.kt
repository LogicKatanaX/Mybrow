package com.mybrow.app.downloader

import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import java.io.File
import java.nio.ByteBuffer

/**
 * Zero-FFmpeg MP4 remuxer built on Android's MediaExtractor + MediaMuxer.
 * Works universally across all ABIs without bundling native .so binaries.
 */
object Mp4Remuxer {

    fun remuxToMp4(
        videoInput: File,
        audioInput: File?,
        outputMp4: File
    ): Boolean {
        var videoExtractor: MediaExtractor? = null
        var audioExtractor: MediaExtractor? = null
        var muxer: MediaMuxer? = null

        return try {
            videoExtractor = MediaExtractor().apply { setDataSource(videoInput.absolutePath) }
            muxer = MediaMuxer(outputMp4.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)

            val trackMap = HashMap<Int, Int>()
            var maxBufferSize = 512 * 1024

            for (i in 0 until videoExtractor.trackCount) {
                val format = videoExtractor.getTrackFormat(i)
                val mime = format.getString(MediaFormat.KEY_MIME).orEmpty()
                if (mime.startsWith("video/") || (audioInput == null && mime.startsWith("audio/"))) {
                    videoExtractor.selectTrack(i)
                    val outTrack = muxer.addTrack(format)
                    trackMap[i] = outTrack
                    if (format.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) {
                        maxBufferSize = maxOf(maxBufferSize, format.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE))
                    }
                }
            }

            var audioSourceTrack = -1
            var audioDestTrack = -1
            if (audioInput != null && audioInput.exists()) {
                audioExtractor = MediaExtractor().apply { setDataSource(audioInput.absolutePath) }
                for (i in 0 until audioExtractor.trackCount) {
                    val format = audioExtractor.getTrackFormat(i)
                    val mime = format.getString(MediaFormat.KEY_MIME).orEmpty()
                    if (mime.startsWith("audio/")) {
                        audioExtractor.selectTrack(i)
                        audioSourceTrack = i
                        audioDestTrack = muxer.addTrack(format)
                        if (format.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) {
                            maxBufferSize = maxOf(maxBufferSize, format.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE))
                        }
                        break
                    }
                }
            }

            if (trackMap.isEmpty() && audioDestTrack < 0) return false

            muxer.start()
            val buffer = ByteBuffer.allocate(maxBufferSize)
            val bufferInfo = MediaCodec.BufferInfo()

            if (trackMap.isNotEmpty()) {
                copySamples(videoExtractor, muxer, trackMap, buffer, bufferInfo)
            }
            if (audioExtractor != null && audioSourceTrack >= 0 && audioDestTrack >= 0) {
                copySamples(audioExtractor, muxer, mapOf(audioSourceTrack to audioDestTrack), buffer, bufferInfo)
            }
            true
        } catch (_: Throwable) {
            runCatching { outputMp4.delete() }
            false
        } finally {
            runCatching { videoExtractor?.release() }
            runCatching { audioExtractor?.release() }
            runCatching {
                muxer?.stop()
                muxer?.release()
            }
        }
    }

    private fun copySamples(
        extractor: MediaExtractor,
        muxer: MediaMuxer,
        trackMap: Map<Int, Int>,
        buffer: ByteBuffer,
        bufferInfo: MediaCodec.BufferInfo
    ) {
        var lastPtsByTrack = HashMap<Int, Long>()
        while (true) {
            val sampleTrack = extractor.sampleTrackIndex
            if (sampleTrack < 0) break
            val destTrack = trackMap[sampleTrack]
            if (destTrack == null) {
                extractor.advance()
                continue
            }
            buffer.clear()
            val sampleSize = extractor.readSampleData(buffer, 0)
            if (sampleSize < 0) break

            val rawPts = extractor.sampleTime
            val prevPts = lastPtsByTrack[destTrack] ?: -1L
            val safePts = if (rawPts <= prevPts) prevPts + 1L else rawPts
            lastPtsByTrack[destTrack] = safePts

            bufferInfo.offset = 0
            bufferInfo.size = sampleSize
            bufferInfo.presentationTimeUs = safePts
            @Suppress("DEPRECATION")
            bufferInfo.flags = extractor.sampleFlags

            muxer.writeSampleData(destTrack, buffer, bufferInfo)
            extractor.advance()
        }
    }
}
