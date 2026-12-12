package com.mybrow.app.sniffer

import android.net.Uri
import android.webkit.CookieManager
import com.mybrow.app.data.DownloadType
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap

/**
 * 3-layer Deep Video Sniffer:
 * 1. Network URL inspection from WebViewClient.shouldInterceptRequest
 * 2. JS bridge ingestion from fetch/XHR/HTMLMediaElement/ShadowDOM/inline-script hooks
 * 3. Async HTTP HEAD + M3U8/MPD variant resolution with session cookie/referer inheritance
 */
class VideoSniffer(private val okHttpClient: OkHttpClient) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val tabVideos = ConcurrentHashMap<String, LinkedHashMap<String, DetectedVideo>>()
    private val pendingProbes = ConcurrentHashMap.newKeySet<String>()

    private val _videosByTab = MutableStateFlow<Map<String, List<DetectedVideo>>>(emptyMap())
    val videosByTab: StateFlow<Map<String, List<DetectedVideo>>> = _videosByTab

    fun clearTab(tabId: String) {
        tabVideos.remove(tabId)
        emitSnapshot()
    }

    fun inspectNetworkRequest(
        tabId: String,
        url: String,
        pageUrl: String,
        pageTitle: String,
        userAgent: String?
    ) {
        if (!looksLikeVideoUrl(url)) return
        val cookies = runCatching { CookieManager.getInstance().getCookie(url) }.getOrNull()
        enqueueDetection(
            tabId = tabId,
            url = url,
            mimeTypeHint = "",
            pageUrl = pageUrl,
            pageTitle = pageTitle,
            userAgent = userAgent,
            cookies = cookies
        )
    }

    fun onJsVideoJson(
        tabId: String,
        jsonPayload: String,
        fallbackPageUrl: String,
        fallbackTitle: String,
        userAgent: String?
    ) {
        val obj = runCatching { JSONObject(jsonPayload) }.getOrNull() ?: return
        val url = obj.optString("url")
        if (url.isBlank() || !url.startsWith("http")) return
        val mime = obj.optString("mimeType")
        val pageUrl = obj.optString("pageUrl").ifBlank { fallbackPageUrl }
        val title = obj.optString("title").ifBlank { fallbackTitle }
        val cookies = runCatching { CookieManager.getInstance().getCookie(url) }.getOrNull()

        enqueueDetection(
            tabId = tabId,
            url = url,
            mimeTypeHint = mime,
            pageUrl = pageUrl,
            pageTitle = title,
            userAgent = userAgent,
            cookies = cookies
        )
    }

    private fun enqueueDetection(
        tabId: String,
        url: String,
        mimeTypeHint: String,
        pageUrl: String,
        pageTitle: String,
        userAgent: String?,
        cookies: String?
    ) {
        val cleanUrl = url.trim()
        if (isIgnoredSegmentOrAd(cleanUrl)) return
        val dedupKey = "$tabId|$cleanUrl"
        val map = tabVideos.getOrPut(tabId) { LinkedHashMap() }
        if (map.containsKey(cleanUrl) || !pendingProbes.add(dedupKey)) return

        val initialType = inferDownloadType(cleanUrl, mimeTypeHint)
        val initialTitle = deriveTitle(cleanUrl, pageTitle)
        val initialVideo = DetectedVideo(
            id = dedupKey,
            url = cleanUrl,
            pageUrl = pageUrl,
            title = initialTitle,
            mimeType = mimeTypeHint.ifBlank { defaultMimeFor(initialType) },
            type = initialType,
            qualityLabel = when (initialType) {
                DownloadType.HLS -> "HLS Stream"
                DownloadType.DASH -> "DASH Stream"
                DownloadType.DIRECT -> "Video"
            },
            referer = pageUrl,
            userAgent = userAgent,
            cookies = cookies
        )

        synchronized(map) {
            map[cleanUrl] = initialVideo
        }
        emitSnapshot()

        // Async metadata & playlist variant enrichment
        scope.launch {
            try {
                enrichVideoMetadata(tabId, initialVideo)
            } finally {
                pendingProbes.remove(dedupKey)
            }
        }
    }

    private fun enrichVideoMetadata(tabId: String, video: DetectedVideo) {
        val reqBuilder = Request.Builder().url(video.url)
        video.referer?.let { reqBuilder.header("Referer", it) }
        video.userAgent?.let { reqBuilder.header("User-Agent", it) }
        video.cookies?.let { reqBuilder.header("Cookie", it) }

        if (video.type == DownloadType.HLS) {
            val bodyStr = runCatching {
                okHttpClient.newCall(reqBuilder.get().build()).execute().use { resp ->
                    if (!resp.isSuccessful) return@use null
                    resp.body?.string()
                }
            }.getOrNull() ?: return

            val parsed = M3u8Parser.parse(video.url, bodyStr)
            if (parsed.isEncryptedDrm) {
                // Keep entry flagged or drop DRM-only manifest so user sees honest notice
                updateVideo(tabId, video.copy(qualityLabel = "DRM Protected (Unsupported)"))
                return
            }
            if (parsed.isMaster && parsed.variants.isNotEmpty()) {
                val top = parsed.variants.first()
                updateVideo(
                    tabId,
                    video.copy(
                        qualityLabel = "${top.qualityLabel} (HLS)",
                        variants = parsed.variants
                    )
                )
            } else if (parsed.segments.isNotEmpty()) {
                updateVideo(
                    tabId,
                    video.copy(qualityLabel = "HLS (${parsed.segments.size} segments)")
                )
            }
        } else if (video.type == DownloadType.DASH) {
            val bodyStr = runCatching {
                okHttpClient.newCall(reqBuilder.get().build()).execute().use { resp ->
                    if (!resp.isSuccessful) return@use null
                    resp.body?.string()
                }
            }.getOrNull() ?: return
            val parsed = MpdParser.parse(video.url, bodyStr)
            if (parsed.hasDrmProtection) {
                updateVideo(tabId, video.copy(qualityLabel = "DRM Protected (Unsupported)"))
            } else if (parsed.variants.isNotEmpty()) {
                updateVideo(
                    tabId,
                    video.copy(
                        qualityLabel = "${parsed.variants.first().qualityLabel} (DASH)",
                        variants = parsed.variants
                    )
                )
            }
        } else {
            // Direct progressive video: HEAD or bytes=0-0 probe to get Content-Length & exact Content-Type
            runCatching {
                okHttpClient.newCall(reqBuilder.head().build()).execute().use { resp ->
                    val len = resp.header("Content-Length")?.toLongOrNull() ?: -1L
                    val ct = resp.header("Content-Type")?.substringBefore(';')?.trim()
                    updateVideo(
                        tabId,
                        video.copy(
                            sizeBytes = len,
                            mimeType = ct?.takeIf { it.isNotBlank() } ?: video.mimeType,
                            qualityLabel = ct?.substringAfter('/')?.uppercase() ?: "MP4"
                        )
                    )
                }
            }
        }
    }

    private fun updateVideo(tabId: String, updated: DetectedVideo) {
        val map = tabVideos[tabId] ?: return
        synchronized(map) {
            if (map.containsKey(updated.url)) {
                map[updated.url] = updated
            }
        }
        emitSnapshot()
    }

    private fun emitSnapshot() {
        val copy = HashMap<String, List<DetectedVideo>>(tabVideos.size)
        tabVideos.forEach { (tabId, map) ->
            synchronized(map) {
                copy[tabId] = map.values.toList()
            }
        }
        _videosByTab.value = copy
    }

    fun looksLikeVideoUrl(url: String): Boolean {
        if (!url.startsWith("http")) return false
        val uri = Uri.parse(url)
        val path = uri.path?.lowercase().orEmpty()
        if (path.endsWith(".mp4") || path.endsWith(".m3u8") || path.endsWith(".mpd") ||
            path.endsWith(".webm") || path.endsWith(".mkv") || path.endsWith(".mov")
        ) {
            return true
        }
        val query = uri.query?.lowercase().orEmpty()
        return query.contains("mime=video") || query.contains(".m3u8") || query.contains(".mp4") || query.contains(".mpd")
    }

    private fun isIgnoredSegmentOrAd(url: String): Boolean {
        val path = Uri.parse(url).path?.lowercase().orEmpty()
        return path.endsWith(".ts") || path.endsWith(".m4s") || path.endsWith(".aac") ||
            path.endsWith(".vtt") || path.endsWith(".jpg") || path.endsWith(".png")
    }

    private fun inferDownloadType(url: String, mime: String): DownloadType {
        val lowerMime = mime.lowercase()
        val path = Uri.parse(url).path?.lowercase().orEmpty()
        return when {
            path.endsWith(".m3u8") || lowerMime.contains("mpegurl") -> DownloadType.HLS
            path.endsWith(".mpd") || lowerMime.contains("dash+xml") -> DownloadType.DASH
            else -> DownloadType.DIRECT
        }
    }

    private fun defaultMimeFor(type: DownloadType): String = when (type) {
        DownloadType.HLS -> "application/vnd.apple.mpegurl"
        DownloadType.DASH -> "application/dash+xml"
        DownloadType.DIRECT -> "video/mp4"
    }

    private fun deriveTitle(url: String, pageTitle: String): String {
        val lastSeg = Uri.parse(url).lastPathSegment?.substringBefore('?').orEmpty()
        if (lastSeg.length in 4..64 && (lastSeg.contains('.') || pageTitle.isBlank())) {
            return lastSeg
        }
        val cleanPage = pageTitle.trim().replace(Regex("[\\\\/:*?\"<>|]"), "_")
        val ext = when {
            url.contains(".m3u8", ignoreCase = true) || url.contains(".mpd", ignoreCase = true) -> ".mp4"
            url.contains(".webm", ignoreCase = true) -> ".webm"
            else -> ".mp4"
        }
        return if (cleanPage.isNotBlank()) "${cleanPage.take(48)}$ext" else "video_${System.currentTimeMillis()}$ext"
    }
}
