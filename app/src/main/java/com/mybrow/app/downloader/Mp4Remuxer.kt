package com.mybrow.app.downloader

import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer

/**
 * Pure JVM-testable timeline aligner that stitches HLS segment PTS resets and high base offsets
 * into a smooth, strictly monotonic MP4 timeline compatible with Android Gallery & Media3.
 */
internal class SegmentTimelineAligner(
    private val defaultDeltaUs: Long
) {
    var runningBasePtsUs: Long = 0L
        private set
    private var lastWrittenPtsUs: Long = -1L
    private var estimatedDeltaUs: Long = defaultDeltaUs

    fun beginSegment() {
        // Nothing needed before samples arrive; segmentMinRawPts supplied per sample batch
    }

    fun mapSamplePts(rawPtsUs: Long, segmentMinRawPtsUs: Long, prevRawDeltaUs: Long): Long {
        if (prevRawDeltaUs in 1_000L..250_000L) {
            estimatedDeltaUs = prevRawDeltaUs
        }
        val relUs = (rawPtsUs - segmentMinRawPtsUs).coerceAtLeast(0L)
        val candidate = runningBasePtsUs + relUs
        val safePts = if (candidate <= lastWrittenPtsUs) {
            lastWrittenPtsUs + 1L
        } else {
            candidate
        }
        lastWrittenPtsUs = safePts
        return safePts
    }

    fun finishSegment(segmentSpanUs: Long) {
        val advance = segmentSpanUs.coerceAtLeast(0L) + estimatedDeltaUs.coerceAtLeast(1_000L)
        runningBasePtsUs = maxOf(runningBasePtsUs + advance, lastWrittenPtsUs + estimatedDeltaUs.coerceAtLeast(1_000L))
    }
}

/**
 * Zero-FFmpeg MP4 remuxer built on Android's MediaExtractor + MediaMuxer.
 * Handles per-segment PTS resets, high MPEG-TS initial offsets, separate audio streams,
 * and fMP4 init+fragment remuxing into a single standard Gallery-compatible .mp4 file.
 */
object Mp4Remuxer {

    private data class MuxTrackState(
        val destTrackIndex: Int,
        val aligner: SegmentTimelineAligner,
        val isVideo: Boolean
    )

    fun remuxToMp4(
        videoInput: File,
        audioInput: File?,
        outputMp4: File
    ): Boolean {
        val vList = if (videoInput.exists()) listOf(videoInput) else emptyList()
        val aList = if (audioInput != null && audioInput.exists()) listOf(audioInput) else emptyList()
        return remuxSegmentsToMp4(vList, aList, outputMp4, initSegment = null)
    }

    fun remuxSegmentsToMp4(
        videoSegments: List<File>,
        audioSegments: List<File>,
        outputMp4: File,
        initSegment: File? = null
    ): Boolean {
        val validVideo = videoSegments.filter { it.exists() && it.length() > 0L }
        val validAudio = audioSegments.filter { it.exists() && it.length() > 0L }
        if (validVideo.isEmpty() && validAudio.isEmpty()) return false

        val hasSeparateAudio = validAudio.isNotEmpty()
        var muxer: MediaMuxer? = null
        var muxerStarted = false

        return try {
            outputMp4.parentFile?.mkdirs()
            if (outputMp4.exists()) outputMp4.delete()

            muxer = MediaMuxer(outputMp4.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)

            var videoTrackState: MuxTrackState? = null
            var audioTrackState: MuxTrackState? = null
            var maxBufferSize = 1024 * 1024

            // Pass 1: discover track formats from the first decodable segment
            val firstVideoSource = prepareReadableSegment(validVideo.firstOrNull(), initSegment)
            try {
                if (firstVideoSource != null) {
                    val probe = MediaExtractor()
                    try {
                        probe.setDataSource(firstVideoSource.file.absolutePath)
                        for (i in 0 until probe.trackCount) {
                            val format = probe.getTrackFormat(i)
                            val mime = format.getString(MediaFormat.KEY_MIME).orEmpty()
                            if (mime.startsWith("video/") && videoTrackState == null) {
                                val destIdx = muxer.addTrack(format)
                                videoTrackState = MuxTrackState(destIdx, SegmentTimelineAligner(33_333L), isVideo = true)
                                if (format.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) {
                                    maxBufferSize = maxOf(maxBufferSize, format.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE))
                                }
                            } else if (!hasSeparateAudio && mime.startsWith("audio/") && audioTrackState == null) {
                                val destIdx = muxer.addTrack(format)
                                audioTrackState = MuxTrackState(destIdx, SegmentTimelineAligner(21_333L), isVideo = false)
                                if (format.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) {
                                    maxBufferSize = maxOf(maxBufferSize, format.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE))
                                }
                            }
                        }
                    } finally {
                        runCatching { probe.release() }
                    }
                }
            } finally {
                firstVideoSource?.cleanup()
            }

            if (hasSeparateAudio) {
                val firstAudio = validAudio.firstOrNull()
                if (firstAudio != null) {
                    val probe = MediaExtractor()
                    try {
                        probe.setDataSource(firstAudio.absolutePath)
                        for (i in 0 until probe.trackCount) {
                            val format = probe.getTrackFormat(i)
                            val mime = format.getString(MediaFormat.KEY_MIME).orEmpty()
                            if (mime.startsWith("audio/") && audioTrackState == null) {
                                val destIdx = muxer.addTrack(format)
                                audioTrackState = MuxTrackState(destIdx, SegmentTimelineAligner(21_333L), isVideo = false)
                                if (format.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) {
                                    maxBufferSize = maxOf(maxBufferSize, format.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE))
                                }
                                break
                            }
                        }
                    } finally {
                        runCatching { probe.release() }
                    }
                }
            }

            if (videoTrackState == null && audioTrackState == null) {
                return false
            }

            muxer.start()
            muxerStarted = true

            val buffer = ByteBuffer.allocate(maxBufferSize.coerceAtLeast(1024 * 1024))
            val bufferInfo = MediaCodec.BufferInfo()

            // Pass 2: stream every video segment monotonically (and muxed audio if interleaved)
            for (seg in validVideo) {
                val prepared = prepareReadableSegment(seg, initSegment) ?: continue
                try {
                    val includeAudioHere = if (hasSeparateAudio) null else audioTrackState
                    copySegmentSamples(
                        segmentFile = prepared.file,
                        muxer = muxer,
                        videoTrack = videoTrackState,
                        audioTrack = includeAudioHere,
                        buffer = buffer,
                        bufferInfo = bufferInfo
                    )
                } finally {
                    prepared.cleanup()
                }
            }

            // Pass 3: stream separate audio track segments if provided
            if (hasSeparateAudio && audioTrackState != null) {
                for (audSeg in validAudio) {
                    copySegmentSamples(
                        segmentFile = audSeg,
                        muxer = muxer,
                        videoTrack = null,
                        audioTrack = audioTrackState,
                        buffer = buffer,
                        bufferInfo = bufferInfo
                    )
                }
            }

            muxer.stop()
            muxerStarted = false
            muxer.release()
            muxer = null

            verifyOutputMp4(outputMp4)
        } catch (_: Throwable) {
            runCatching { outputMp4.delete() }
            false
        } finally {
            if (muxerStarted) {
                runCatching { muxer?.stop() }
            }
            runCatching { muxer?.release() }
        }
    }

    private class PreparedFile(val file: File, private val deleteAfter: Boolean) {
        fun cleanup() {
            if (deleteAfter) runCatching { file.delete() }
        }
    }

    private fun prepareReadableSegment(segment: File?, initSegment: File?): PreparedFile? {
        if (segment == null || !segment.exists()) return null
        if (initSegment == null || !initSegment.exists()) return PreparedFile(segment, deleteAfter = false)
        val tmp = File(segment.parentFile, "mux_${segment.nameWithoutExtension}.mp4")
        FileOutputStream(tmp).use { out ->
            initSegment.inputStream().use { it.copyTo(out, 32 * 1024) }
            segment.inputStream().use { it.copyTo(out, 64 * 1024) }
        }
        return PreparedFile(tmp, deleteAfter = true)
    }

    private fun copySegmentSamples(
        segmentFile: File,
        muxer: MediaMuxer,
        videoTrack: MuxTrackState?,
        audioTrack: MuxTrackState?,
        buffer: ByteBuffer,
        bufferInfo: MediaCodec.BufferInfo
    ) {
        val extractor = MediaExtractor()
        try {
            extractor.setDataSource(segmentFile.absolutePath)
            val sourceToDest = HashMap<Int, MuxTrackState>()
            for (i in 0 until extractor.trackCount) {
                val mime = extractor.getTrackFormat(i).getString(MediaFormat.KEY_MIME).orEmpty()
                when {
                    mime.startsWith("video/") && videoTrack != null && !sourceToDest.containsValue(videoTrack) -> {
                        extractor.selectTrack(i)
                        sourceToDest[i] = videoTrack
                    }
                    mime.startsWith("audio/") && audioTrack != null && !sourceToDest.containsValue(audioTrack) -> {
                        extractor.selectTrack(i)
                        sourceToDest[i] = audioTrack
                    }
                }
            }
            if (sourceToDest.isEmpty()) return

            var segMinRawPts = Long.MAX_VALUE
            val segMaxRawPtsByTrack = HashMap<Int, Long>()
            val prevRawPtsByTrack = HashMap<Int, Long>()
            var samplesWritten = 0

            videoTrack?.aligner?.beginSegment()
            audioTrack?.aligner?.beginSegment()

            while (true) {
                val srcTrack = extractor.sampleTrackIndex
                if (srcTrack < 0) break
                val state = sourceToDest[srcTrack]
                if (state == null) {
                    extractor.advance()
                    continue
                }

                buffer.clear()
                val size = extractor.readSampleData(buffer, 0)
                if (size < 0) break

                val rawPts = extractor.sampleTime.coerceAtLeast(0L)
                if (segMinRawPts == Long.MAX_VALUE || rawPts < segMinRawPts) {
                    segMinRawPts = rawPts
                }
                val prevRaw = prevRawPtsByTrack[srcTrack] ?: rawPts
                val rawDelta = (rawPts - prevRaw).coerceAtLeast(0L)
                prevRawPtsByTrack[srcTrack] = rawPts

                val prevMax = segMaxRawPtsByTrack[srcTrack] ?: segMinRawPts
                if (rawPts > prevMax) {
                    segMaxRawPtsByTrack[srcTrack] = rawPts
                }

                val mappedPts = state.aligner.mapSamplePts(rawPts, segMinRawPts, rawDelta)
                bufferInfo.offset = 0
                bufferInfo.size = size
                bufferInfo.presentationTimeUs = mappedPts
                @Suppress("DEPRECATION")
                bufferInfo.flags = extractor.sampleFlags

                muxer.writeSampleData(state.destTrackIndex, buffer, bufferInfo)
                samplesWritten++
                extractor.advance()
            }

            if (samplesWritten > 0 && segMinRawPts != Long.MAX_VALUE) {
                val overallMaxRaw = segMaxRawPtsByTrack.values.maxOrNull() ?: segMinRawPts
                val spanUs = (overallMaxRaw - segMinRawPts).coerceAtLeast(0L)
                sourceToDest.values.distinct().forEach { state ->
                    state.aligner.finishSegment(spanUs)
                }
            }
        } finally {
            runCatching { extractor.release() }
        }
    }

    private fun verifyOutputMp4(outputMp4: File): Boolean {
        if (!outputMp4.exists() || outputMp4.length() < 1024L) return false
        val verifier = MediaExtractor()
        return try {
            verifier.setDataSource(outputMp4.absolutePath)
            verifier.trackCount > 0
        } catch (_: Throwable) {
            false
        } finally {
            runCatching { verifier.release() }
        }
    }
}
