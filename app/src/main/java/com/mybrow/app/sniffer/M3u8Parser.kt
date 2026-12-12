package com.mybrow.app.sniffer

import com.mybrow.app.data.DownloadType
import java.net.URI

/**
 * Pure-Kotlin parser for HLS (.m3u8) master and media playlists.
 */
object M3u8Parser {

    data class KeyInfo(
        val method: String,
        val uri: String?,
        val ivHex: String?
    )

    data class MediaSegment(
        val url: String,
        val durationSeconds: Double,
        val key: KeyInfo? = null,
        val sequenceNumber: Long = 0L
    )

    data class ParsedPlaylist(
        val isMaster: Boolean,
        val variants: List<VideoVariant> = emptyList(),
        val segments: List<MediaSegment> = emptyList(),
        val initMapUrl: String? = null,
        val isEncryptedDrm: Boolean = false
    )

    fun parse(playlistUrl: String, content: String): ParsedPlaylist {
        val lines = content.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()
        val isMaster = lines.any { it.startsWith("#EXT-X-STREAM-INF") }

        return if (isMaster) {
            parseMasterPlaylist(playlistUrl, lines)
        } else {
            parseMediaPlaylist(playlistUrl, lines)
        }
    }

    private fun parseMasterPlaylist(baseUrl: String, lines: List<String>): ParsedPlaylist {
        val audioGroups = HashMap<String, String>()
        val variants = ArrayList<VideoVariant>()

        for (line in lines) {
            if (line.startsWith("#EXT-X-MEDIA:") && line.contains("TYPE=AUDIO")) {
                val attrs = parseAttributes(line.removePrefix("#EXT-X-MEDIA:"))
                val groupId = attrs["GROUP-ID"]
                val uri = attrs["URI"]?.let { resolveUrl(baseUrl, it) }
                if (groupId != null && uri != null && !audioGroups.containsKey(groupId)) {
                    audioGroups[groupId] = uri
                }
            }
        }

        var i = 0
        while (i < lines.size) {
            val line = lines[i]
            if (line.startsWith("#EXT-X-STREAM-INF:")) {
                val attrs = parseAttributes(line.removePrefix("#EXT-X-STREAM-INF:"))
                val nextUrlLine = lines.drop(i + 1).firstOrNull { !it.startsWith("#") }
                if (nextUrlLine != null) {
                    val bandwidth = attrs["BANDWIDTH"]?.toLongOrNull() ?: 0L
                    val resolution = attrs["RESOLUTION"]
                    val audioGroup = attrs["AUDIO"]
                    val qualityLabel = buildQualityLabel(resolution, bandwidth)
                    variants.add(
                        VideoVariant(
                            url = resolveUrl(baseUrl, nextUrlLine),
                            qualityLabel = qualityLabel,
                            bandwidth = bandwidth,
                            resolution = resolution,
                            audioUrl = audioGroup?.let { audioGroups[it] },
                            type = DownloadType.HLS
                        )
                    )
                }
            }
            i++
        }

        val sorted = variants.sortedByDescending { variantScore(it) }
        return ParsedPlaylist(isMaster = true, variants = sorted)
    }

    private fun parseMediaPlaylist(baseUrl: String, lines: List<String>): ParsedPlaylist {
        val segments = ArrayList<MediaSegment>()
        var currentKey: KeyInfo? = null
        var currentDuration = 0.0
        var mediaSequence = 0L
        var initMapUrl: String? = null
        var hasDrm = false

        for (line in lines) {
            when {
                line.startsWith("#EXT-X-MEDIA-SEQUENCE:") -> {
                    mediaSequence = line.removePrefix("#EXT-X-MEDIA-SEQUENCE:").toLongOrNull() ?: 0L
                }
                line.startsWith("#EXT-X-KEY:") -> {
                    val attrs = parseAttributes(line.removePrefix("#EXT-X-KEY:"))
                    val method = attrs["METHOD"] ?: "NONE"
                    if (method.equals("NONE", ignoreCase = true)) {
                        currentKey = null
                    } else if (method.equals("AES-128", ignoreCase = true)) {
                        val keyUri = attrs["URI"]?.let { resolveUrl(baseUrl, it) }
                        currentKey = KeyInfo(method = method, uri = keyUri, ivHex = attrs["IV"])
                    } else {
                        // SAMPLE-AES / FairPlay / Widevine key signaling
                        hasDrm = true
                        currentKey = KeyInfo(method = method, uri = attrs["URI"], ivHex = attrs["IV"])
                    }
                }
                line.startsWith("#EXT-X-MAP:") -> {
                    val attrs = parseAttributes(line.removePrefix("#EXT-X-MAP:"))
                    attrs["URI"]?.let { initMapUrl = resolveUrl(baseUrl, it) }
                }
                line.startsWith("#EXTINF:") -> {
                    val durStr = line.removePrefix("#EXTINF:").substringBefore(',').trim()
                    currentDuration = durStr.toDoubleOrNull() ?: 0.0
                }
                !line.startsWith("#") -> {
                    segments.add(
                        MediaSegment(
                            url = resolveUrl(baseUrl, line),
                            durationSeconds = currentDuration,
                            key = currentKey,
                            sequenceNumber = mediaSequence++
                        )
                    )
                    currentDuration = 0.0
                }
            }
        }

        return ParsedPlaylist(
            isMaster = false,
            segments = segments,
            initMapUrl = initMapUrl,
            isEncryptedDrm = hasDrm
        )
    }

    private fun buildQualityLabel(resolution: String?, bandwidth: Long): String {
        val height = resolution?.substringAfter('x')?.toIntOrNull()
        return when {
            height != null -> "${height}p"
            bandwidth > 0 -> "${bandwidth / 1000} kbps"
            else -> "HLS"
        }
    }

    private fun variantScore(v: VideoVariant): Long {
        val height = v.resolution?.substringAfter('x')?.toLongOrNull() ?: 0L
        return height * 100_000_000L + v.bandwidth
    }

    private fun parseAttributes(input: String): Map<String, String> {
        val map = LinkedHashMap<String, String>()
        var i = 0
        while (i < input.length) {
            while (i < input.length && (input[i] == ',' || input[i] == ' ')) i++
            val eqIdx = input.indexOf('=', i)
            if (eqIdx < 0) break
            val key = input.substring(i, eqIdx).trim().uppercase()
            i = eqIdx + 1
            if (i >= input.length) break
            val value = if (input[i] == '"') {
                val closeQuote = input.indexOf('"', i + 1)
                if (closeQuote < 0) {
                    val rest = input.substring(i + 1)
                    i = input.length
                    rest
                } else {
                    val v = input.substring(i + 1, closeQuote)
                    i = closeQuote + 1
                    v
                }
            } else {
                val comma = input.indexOf(',', i)
                if (comma < 0) {
                    val rest = input.substring(i).trim()
                    i = input.length
                    rest
                } else {
                    val v = input.substring(i, comma).trim()
                    i = comma + 1
                    v
                }
            }
            map[key] = value
        }
        return map
    }

    fun resolveUrl(baseUrl: String, relativeOrAbs: String): String {
        if (relativeOrAbs.startsWith("http://") || relativeOrAbs.startsWith("https://")) {
            return relativeOrAbs
        }
        return runCatching { URI(baseUrl).resolve(relativeOrAbs).toString() }.getOrDefault(relativeOrAbs)
    }
}
