package com.mybrow.app.adblock

import android.content.Context
import android.net.Uri
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import com.mybrow.app.data.SiteRuleEntity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.ByteArrayInputStream
import java.io.File
import java.util.concurrent.ConcurrentHashMap

class AdBlockManager(
    private val context: Context,
    private val okHttpClient: OkHttpClient
) {

    @Volatile
    private var engine = FilterEngine()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val legacyListFile = File(context.filesDir, "custom_easylist.txt")
    private val customListFile = File(context.filesDir, "custom_easylist_v2.txt")

    private val siteRulesCache = ConcurrentHashMap<String, SiteRuleEntity>()

    @Volatile
    var globalAdBlockEnabled: Boolean = true

    @Volatile
    var globalAntiAdblockEnabled: Boolean = true

    @Volatile
    var globalPopupGuardEnabled: Boolean = true

    private val _loadedRuleCount = MutableStateFlow(0)
    val loadedRuleCount: StateFlow<Int> = _loadedRuleCount

    @Volatile
    var antiAdblockScriptJs: String = ""
        private set

    init {
        scope.launch {
            if (legacyListFile.exists()) {
                runCatching { legacyListFile.delete() }
            }
            reloadRules()
            val sevenDaysMs = 7L * 24L * 60L * 60L * 1000L
            val needsAutoSync = !customListFile.exists() ||
                (System.currentTimeMillis() - customListFile.lastModified()) > sevenDaysMs
            if (needsAutoSync) {
                downloadRemoteFilterList(okHttpClient)
            }
        }
    }

    fun updateSiteRules(rules: List<SiteRuleEntity>) {
        siteRulesCache.clear()
        rules.forEach { siteRulesCache[it.host.lowercase()] = it }
    }

    fun isAdBlockActiveForHost(host: String?): Boolean {
        if (!globalAdBlockEnabled) return false
        val rule = host?.lowercase()?.let { siteRulesCache[it] }
        return rule?.adBlockEnabled ?: true
    }

    fun isAntiAdblockActiveForHost(host: String?): Boolean {
        if (!globalAdBlockEnabled || !globalAntiAdblockEnabled) return false
        val rule = host?.lowercase()?.let { siteRulesCache[it] }
        return rule?.antiAdblockEnabled ?: true
    }

    fun isPopupGuardActiveForHost(host: String?): Boolean {
        if (!globalPopupGuardEnabled) return false
        val rule = host?.lowercase()?.let { siteRulesCache[it] }
        return rule?.popupGuardEnabled ?: true
    }

    fun reloadRules() {
        val nextEngine = FilterEngine()
        runCatching {
            context.assets.open("filters/core_adblock.txt").bufferedReader().useLines { lines ->
                nextEngine.loadLines(lines)
            }
        }
        if (customListFile.exists()) {
            runCatching {
                customListFile.bufferedReader().useLines { lines ->
                    nextEngine.loadLines(lines)
                }
            }
        }
        antiAdblockScriptJs = runCatching {
            context.assets.open("js/anti_adblock.js").bufferedReader().use { it.readText() }
        }.getOrDefault("")

        engine = nextEngine
        _loadedRuleCount.value = nextEngine.ruleCount
    }

    suspend fun downloadRemoteFilterList(
        client: OkHttpClient,
        urls: List<String> = DEFAULT_FILTER_LIST_URLS
    ): Result<Int> = runCatching {
        val combined = StringBuilder()
        for (url in urls) {
            val req = Request.Builder().url(url).build()
            client.newCall(req).execute().use { resp ->
                if (resp.isSuccessful) {
                    resp.body?.string()?.let { body ->
                        combined.append(body).append('\n')
                    }
                }
            }
        }
        if (combined.isNotEmpty()) {
            customListFile.writeText(combined.toString())
            reloadRules()
        }
        engine.ruleCount
    }

    fun interceptRequest(
        request: WebResourceRequest,
        pageHost: String?,
        onBlocked: () -> Unit,
        onSurrogateUsed: () -> Unit
    ): WebResourceResponse? {
        if (request.isForMainFrame) return null
        if (!isAdBlockActiveForHost(pageHost)) return null

        val url = request.url?.toString() ?: return null
        if (!url.startsWith("http")) return null

        val resourceType = inferResourceType(request, url)
        val antiAdblock = isAntiAdblockActiveForHost(pageHost)

        return when (val result = engine.evaluateRequest(url, pageHost, resourceType, antiAdblock)) {
            is FilterEngine.MatchResult.Allow -> null
            is FilterEngine.MatchResult.Surrogate -> {
                onSurrogateUsed()
                WebResourceResponse(
                    result.script.mimeType,
                    "UTF-8",
                    200,
                    "OK",
                    mapOf("Cache-Control" to "no-store", "Access-Control-Allow-Origin" to "*"),
                    ByteArrayInputStream(result.script.body.toByteArray(Charsets.UTF_8))
                )
            }
            is FilterEngine.MatchResult.Block -> {
                onBlocked()
                emptyBlockResponse(resourceType)
            }
        }
    }

    fun shouldBlockPopupUrl(popupUrl: String, parentHost: String?): Boolean {
        if (!isPopupGuardActiveForHost(parentHost)) return false
        val lower = popupUrl.lowercase()
        if (lower.startsWith("intent:") || lower.startsWith("market:") || lower.startsWith("about:blank#")) {
            return true
        }
        if (matchesSuspiciousPopupPattern(lower)) return true
        val result = engine.evaluateRequest(
            requestUrl = popupUrl,
            pageHost = parentHost,
            resourceType = FilterEngine.ResourceType.DOCUMENT,
            antiAdblockSurrogatesEnabled = false,
            isPopupNavigation = true
        )
        return result is FilterEngine.MatchResult.Block
    }

    fun shouldBlockMainFrameRedirect(
        targetUrl: String,
        currentHost: String?,
        hasUserGesture: Boolean,
        isServerRedirect: Boolean
    ): Boolean {
        if (!isPopupGuardActiveForHost(currentHost)) return false
        val lower = targetUrl.lowercase()
        if (lower.startsWith("intent:") || lower.startsWith("market:")) {
            return !hasUserGesture || matchesSuspiciousPopupPattern(lower)
        }
        val targetHost = runCatching { Uri.parse(targetUrl).host?.lowercase() }.getOrNull().orEmpty()
        val isCrossHost = !currentHost.isNullOrBlank() && targetHost.isNotEmpty() &&
            targetHost != currentHost.lowercase() && !targetHost.endsWith(".${currentHost.lowercase()}")

        // Block known ad/popup domains even on tap overlays, or cross-host non-gesture/redirect hijacks
        val eval = engine.evaluateRequest(
            requestUrl = targetUrl,
            pageHost = currentHost,
            resourceType = FilterEngine.ResourceType.DOCUMENT,
            antiAdblockSurrogatesEnabled = false,
            isPopupNavigation = true
        )
        if (eval is FilterEngine.MatchResult.Block) return true
        if (isCrossHost && (isServerRedirect || !hasUserGesture) && matchesSuspiciousPopupPattern(lower)) {
            return true
        }
        return false
    }

    private fun matchesSuspiciousPopupPattern(lowerUrl: String): Boolean {
        return lowerUrl.contains("popunder") ||
            lowerUrl.contains("popads") ||
            lowerUrl.contains("popcash") ||
            lowerUrl.contains("onclick") ||
            lowerUrl.contains("adsterra") ||
            lowerUrl.contains("propeller") ||
            lowerUrl.contains("exoclick") ||
            lowerUrl.contains("ad-maven") ||
            lowerUrl.contains("admaven") ||
            lowerUrl.contains("monetag") ||
            lowerUrl.contains("hilltopads") ||
            lowerUrl.contains("clickadu")
    }

    fun buildCosmeticCssInjectionJs(host: String?): String? {
        if (!isAdBlockActiveForHost(host)) return null
        val css = engine.getCosmeticCssForHost(host, skipBaitTokens = isAntiAdblockActiveForHost(host))
        if (css.isEmpty()) return null
        val escaped = css.replace("\\", "\\\\").replace("'", "\\'").replace("\n", "")
        return """
            (function(){
              var id='__mybrow_cosmetic_css';
              var el=document.getElementById(id);
              if(!el){
                el=document.createElement('style');
                el.id=id;
                var target=document.head||document.documentElement;
                if(!target)return;
                target.appendChild(el);
              }
              el.textContent='$escaped';
            })();
        """.trimIndent()
    }

    private fun inferResourceType(request: WebResourceRequest, url: String): FilterEngine.ResourceType {
        val dest = request.requestHeaders["Sec-Fetch-Dest"]?.lowercase().orEmpty()
        when (dest) {
            "script" -> return FilterEngine.ResourceType.SCRIPT
            "image" -> return FilterEngine.ResourceType.IMAGE
            "iframe", "frame" -> return FilterEngine.ResourceType.SUBDOCUMENT
            "video", "audio" -> return FilterEngine.ResourceType.MEDIA
            "empty" -> return FilterEngine.ResourceType.XHR
        }
        val accept = request.requestHeaders["Accept"]?.lowercase().orEmpty()
        val xrw = request.requestHeaders["X-Requested-With"]
        val lower = url.lowercase()
        val path = Uri.parse(url).path?.lowercase().orEmpty()
        return when {
            path.endsWith(".js") || accept.contains("javascript") -> FilterEngine.ResourceType.SCRIPT
            path.endsWith(".png") || path.endsWith(".jpg") || path.endsWith(".jpeg") ||
                path.endsWith(".webp") || path.endsWith(".gif") || accept.startsWith("image/") -> FilterEngine.ResourceType.IMAGE
            xrw != null || accept.contains("application/json") -> FilterEngine.ResourceType.XHR
            lower.contains("iframe") || accept.contains("text/html") -> FilterEngine.ResourceType.SUBDOCUMENT
            path.endsWith(".mp4") || path.endsWith(".m3u8") || path.endsWith(".mpd") -> FilterEngine.ResourceType.MEDIA
            else -> FilterEngine.ResourceType.OTHER
        }
    }

    private fun emptyBlockResponse(type: FilterEngine.ResourceType): WebResourceResponse {
        val mime = when (type) {
            FilterEngine.ResourceType.SCRIPT -> "application/javascript"
            FilterEngine.ResourceType.IMAGE -> "image/gif"
            else -> "text/plain"
        }
        val bytes = if (type == FilterEngine.ResourceType.IMAGE) TRANSPARENT_GIF_1X1 else EMPTY_BYTES
        return WebResourceResponse(
            mime,
            "UTF-8",
            200,
            "OK",
            mapOf("Access-Control-Allow-Origin" to "*"),
            ByteArrayInputStream(bytes)
        )
    }

    companion object {
        private val EMPTY_BYTES = ByteArray(0)
        private val TRANSPARENT_GIF_1X1 = byteArrayOf(
            0x47, 0x49, 0x46, 0x38, 0x39, 0x61, 0x01, 0x00, 0x01, 0x00,
            0x80.toByte(), 0x00, 0x00, 0x00, 0x00, 0x00, 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(),
            0x21, 0xF9.toByte(), 0x04, 0x01, 0x00, 0x00, 0x00, 0x00,
            0x2C, 0x00, 0x00, 0x00, 0x00, 0x01, 0x00, 0x01, 0x00, 0x00,
            0x02, 0x02, 0x44, 0x01, 0x00, 0x3B
        )

        val DEFAULT_FILTER_LIST_URLS = listOf(
            "https://easylist.to/easylist/easylist.txt",
            "https://easylist.to/easylist/easyprivacy.txt"
        )
    }
}
