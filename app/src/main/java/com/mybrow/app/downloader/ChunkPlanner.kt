package com.mybrow.app.downloader

/**
 * Splits a file of known length into balanced HTTP byte-range chunks for IDM-style downloading.
 */
object ChunkPlanner {

    data class ByteRange(
        val index: Int,
        val startByte: Long,
        val endByte: Long
    )

    private const val MIN_CHUNK_SIZE_BYTES = 256L * 1024L // 256 KB

    fun planRanges(totalBytes: Long, requestedThreads: Int, supportsRange: Boolean): List<ByteRange> {
        if (!supportsRange || totalBytes <= 0L || requestedThreads <= 1) {
            val end = if (totalBytes > 0L) totalBytes - 1L else -1L
            return listOf(ByteRange(index = 0, startByte = 0L, endByte = end))
        }

        val maxSensibleThreads = (totalBytes / MIN_CHUNK_SIZE_BYTES).toInt().coerceAtLeast(1)
        val count = requestedThreads.coerceIn(1, 8).coerceAtMost(maxSensibleThreads)
        if (count == 1) {
            return listOf(ByteRange(index = 0, startByte = 0L, endByte = totalBytes - 1L))
        }

        val chunkSize = totalBytes / count
        val ranges = ArrayList<ByteRange>(count)
        var start = 0L
        for (i in 0 until count) {
            val end = if (i == count - 1) totalBytes - 1L else start + chunkSize - 1L
            ranges.add(ByteRange(index = i, startByte = start, endByte = end))
            start = end + 1L
        }
        return ranges
    }
}
