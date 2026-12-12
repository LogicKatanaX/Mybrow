package com.mybrow.app.sniffer

import com.mybrow.app.data.DownloadType
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.StringReader
import java.net.URI

/**
 * Lightweight parser for unencrypted DASH (.mpd) manifests.
 * Extracts video/audio BaseURL representations and flags Widevine/ContentProtection DRM manifests.
 */
object MpdParser {

    data class ParsedMpd(
        val variants: List<VideoVariant>,
        val hasDrmProtection: Boolean
    )

    fun parse(mpdUrl: String, xml: String): ParsedMpd {
        var hasDrm = false
        val videoVariants = ArrayList<VideoVariant>()
        var bestAudioUrl: String? = null
        var bestAudioBw = 0L

        runCatching {
            val factory = XmlPullParserFactory.newInstance()
            val parser = factory.newPullParser()
            parser.setInput(StringReader(xml))

            var currentAdaptationMime: String? = null
            var currentAdaptationContentType: String? = null
            var inRepresentation = false
            var repBandwidth = 0L
            var repWidth = 0
            var repHeight = 0
            var repMime: String? = null
            var repBaseUrl: String? = null
            var mpdBaseUrl: String? = null

            var event = parser.eventType
            while (event != XmlPullParser.END_DOCUMENT) {
                when (event) {
                    XmlPullParser.START_TAG -> {
                        when (parser.name) {
                            "ContentProtection" -> hasDrm = true
                            "AdaptationSet" -> {
                                currentAdaptationMime = parser.getAttributeValue(null, "mimeType")
                                currentAdaptationContentType = parser.getAttributeValue(null, "contentType")
                            }
                            "Representation" -> {
                                inRepresentation = true
                                repBandwidth = parser.getAttributeValue(null, "bandwidth")?.toLongOrNull() ?: 0L
                                repWidth = parser.getAttributeValue(null, "width")?.toIntOrNull() ?: 0
                                repHeight = parser.getAttributeValue(null, "height")?.toIntOrNull() ?: 0
                                repMime = parser.getAttributeValue(null, "mimeType") ?: currentAdaptationMime
                                repBaseUrl = null
                            }
                            "BaseURL" -> {
                                val text = parser.nextText().trim()
                                if (inRepresentation) {
                                    repBaseUrl = text
                                } else if (mpdBaseUrl == null) {
                                    mpdBaseUrl = text
                                }
                            }
                        }
                    }
                    XmlPullParser.END_TAG -> {
                        if (parser.name == "Representation" && inRepresentation) {
                            inRepresentation = false
                            val effectiveBase = mpdBaseUrl?.let { resolveUrl(mpdUrl, it) } ?: mpdUrl
                            val resolved = repBaseUrl?.let { resolveUrl(effectiveBase, it) }
                            if (resolved != null) {
                                val isAudio = currentAdaptationContentType == "audio" ||
                                    repMime?.startsWith("audio/") == true
                                if (isAudio) {
                                    if (repBandwidth >= bestAudioBw) {
                                        bestAudioBw = repBandwidth
                                        bestAudioUrl = resolved
                                    }
                                } else {
                                    val label = when {
                                        repHeight > 0 -> "${repHeight}p"
                                        repBandwidth > 0 -> "${repBandwidth / 1000} kbps"
                                        else -> "DASH"
                                    }
                                    val resStr = if (repWidth > 0 && repHeight > 0) "${repWidth}x${repHeight}" else null
                                    videoVariants.add(
                                        VideoVariant(
                                            url = resolved,
                                            qualityLabel = label,
                                            bandwidth = repBandwidth,
                                            resolution = resStr,
                                            type = DownloadType.DASH
                                        )
                                    )
                                }
                            }
                        } else if (parser.name == "AdaptationSet") {
                            currentAdaptationMime = null
                            currentAdaptationContentType = null
                        }
                    }
                }
                event = parser.next()
            }
        }

        val enriched = videoVariants
            .map { if (it.audioUrl == null && bestAudioUrl != null) it.copy(audioUrl = bestAudioUrl) else it }
            .sortedByDescending { it.bandwidth }

        return ParsedMpd(variants = enriched, hasDrmProtection = hasDrm)
    }

    private fun resolveUrl(baseUrl: String, rel: String): String {
        if (rel.startsWith("http://") || rel.startsWith("https://")) return rel
        return runCatching { URI(baseUrl).resolve(rel).toString() }.getOrDefault(rel)
    }
}
