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
    var antiAdblockScriptJs: String = loadAntiAdblockScript()
        private set

    init {
        // Load bundled rules synchronously (<3ms) so cold-start tabs never browse unprotected
        reloadBundledRulesOnly()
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

    private fun loadAntiAdblockScript(): String = runCatching {
        context.assets.open("js/anti_adblock.js").bufferedReader().use { it.readText() }
    }.getOrDefault("")

    private fun reloadBundledRulesOnly() {
        val bundled = FilterEngine()
        runCatching {
            context.assets.open("filters/core_adblock.txt").bufferedReader().useLines { lines ->
                bundled.loadLines(lines)
            }
        }
        engine = bundled
        _loadedRuleCount.value = bundled.ruleCount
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
        antiAdblockScriptJs = loadAntiAdblockScript()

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
        return evaluateRedirectBlock(engine, targetUrl, currentHost, hasUserGesture, isServerRedirect)
    }

    private fun matchesSuspiciousPopupPattern(lowerUrl: String): Boolean =
        isSuspiciousRedirectUrl(lowerUrl)

    fun buildCosmeticCssInjectionJs(host: String?): String? {
        if (!isAdBlockActiveForHost(host)) return null
        val css = engine.getCosmeticCssForHost(host, skipBaitTokens = isAntiAdblockActiveForHost(host))
        if (css.isEmpty()) return null
        val escaped = css.replace("\\", "\\\\").replace("'", "\\'").replace("\n", "")
        return """
            (function(){
              var css='$escaped';
              function applyCss(){
                var id='__mybrow_cosmetic_css';
                var target=document.head||document.documentElement;
                if(!target)return false;
                var el=document.getElementById(id);
                if(!el){
                  el=document.createElement('style');
                  el.id=id;
                  target.appendChild(el);
                }
                el.textContent=css;
                return true;
              }
              if(!applyCss()){
                document.addEventListener('DOMContentLoaded',applyCss,{once:true});
              }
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
            "style" -> return FilterEngine.ResourceType.STYLESHEET
            "font" -> return FilterEngine.ResourceType.FONT
            "empty" -> return FilterEngine.ResourceType.XHR
        }
        val accept = request.requestHeaders["Accept"]?.lowercase().orEmpty()
        val xrw = request.requestHeaders["X-Requested-With"]
        val lower = url.lowercase()
        val path = Uri.parse(url).path?.lowercase().orEmpty()
        return when {
            path.endsWith(".js") || accept.contains("javascript") -> FilterEngine.ResourceType.SCRIPT
            path.endsWith(".css") || accept.contains("text/css") -> FilterEngine.ResourceType.STYLESHEET
            path.endsWith(".woff2") || path.endsWith(".woff") || path.endsWith(".ttf") -> FilterEngine.ResourceType.FONT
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

        private val SUSPICIOUS_REDIRECT_PATTERNS = listOf(
            "popunder", "popads", "popcash", "onclick", "adsterra", "propeller",
            "exoclick", "ad-maven", "admaven", "monetag", "hilltopads", "clickadu",
            "galaksion", "evadav", "rollerads", "trafficstars", "juicyads",
            "trafficjunky", "adcash", "bidvertiser", "clickaine", "realsrv",
            "magsrv", "tsyndicate", "doubleclick", "googlesyndication", "acscdn",
            "highperformanceformat", "topcreativeformat", "profitablecpmrate",
            "effectivegatecpm", "shrinkme", "gplinks", "shorte.st", "adf.ly",
            "ouo.io", "linkvertise", "/afu.php", "smartlink", "adurl="
        )

        private val SAFE_REDIRECT_HOSTS = setOf(
            "google.com", "gstatic.com", "googleapis.com", "youtube.com",
            "duckduckgo.com", "bing.com", "github.com", "wikipedia.org",
            "apple.com", "microsoft.com", "microsoftonline.com", "live.com",
            "paypal.com", "stripe.com", "cloudflare.com"
        )

        internal fun isSuspiciousRedirectUrl(lowerUrl: String): Boolean =
            SUSPICIOUS_REDIRECT_PATTERNS.any { lowerUrl.contains(it) }

        internal fun isSafeAuthOrSearchHost(host: String): Boolean =
            SAFE_REDIRECT_HOSTS.any { host == it || host.endsWith(".$it") }

        internal fun evaluateRedirectBlock(
            engine: FilterEngine,
            targetUrl: String,
            currentHost: String?,
            hasUserGesture: Boolean,
            isServerRedirect: Boolean
        ): Boolean {
            val lower = targetUrl.lowercase()
            if (lower.startsWith("intent:") || lower.startsWith("market:")) {
                return !hasUserGesture || isSuspiciousRedirectUrl(lower)
            }
            val targetHost = runCatching { java.net.URI(targetUrl).host?.lowercase() }.getOrNull().orEmpty()
            val cleanCurrent = currentHost?.lowercase().orEmpty()
            val isCrossHost = cleanCurrent.isNotEmpty() && targetHost.isNotEmpty() &&
                !isSameSiteDomain(targetHost, cleanCurrent)

            val eval = engine.evaluateRequest(
                requestUrl = targetUrl,
                pageHost = currentHost,
                resourceType = FilterEngine.ResourceType.DOCUMENT,
                antiAdblockSurrogatesEnabled = false,
                isPopupNavigation = true
            )
            if (eval is FilterEngine.MatchResult.Block) return true
            if (isCrossHost && isSuspiciousRedirectUrl(lower)) return true

            // Block unsolicited background JS redirects to unknown third-party domains
            if (isCrossHost && !hasUserGesture && !isServerRedirect && !isSafeAuthOrSearchHost(targetHost)) {
                return true
            }
            return false
        }

        private fun isSameSiteDomain(hostA: String, hostB: String): Boolean {
            if (hostA == hostB || hostA.endsWith(".$hostB") || hostB.endsWith(".$hostA")) return true
            val partsA = hostA.split('.')
            val partsB = hostB.split('.')
            val baseA = if (partsA.size >= 2) "${partsA[partsA.size - 2]}.${partsA.last()}" else hostA
            val baseB = if (partsB.size >= 2) "${partsB[partsB.size - 2]}.${partsB.last()}" else hostB
            return baseA == baseB
        }
    }
}
