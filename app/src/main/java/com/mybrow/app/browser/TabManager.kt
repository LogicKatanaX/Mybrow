package com.mybrow.app.browser

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Bundle
import android.os.Message
import android.webkit.CookieManager
import android.webkit.DownloadListener
import android.webkit.JavascriptInterface
import android.webkit.URLUtil
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.webkit.WebSettingsCompat
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import com.mybrow.app.adblock.AdBlockManager
import com.mybrow.app.data.BrowserPreferences
import com.mybrow.app.data.DownloadType
import com.mybrow.app.data.HOME_SCREEN_URL
import com.mybrow.app.data.HistoryDao
import com.mybrow.app.data.HistoryEntity
import com.mybrow.app.data.SearchEngine
import com.mybrow.app.downloader.DownloadManagerController
import com.mybrow.app.sniffer.VideoSniffer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.UUID

data class BrowserTab(
    val id: String = UUID.randomUUID().toString(),
    val parentTabId: String? = null,
    val url: String = HOME_SCREEN_URL,
    val title: String = "New Tab",
    val progress: Int = 0,
    val isLoading: Boolean = false,
    val canGoBack: Boolean = false,
    val canGoForward: Boolean = false,
    val isIncognito: Boolean = false,
    val isDesktopMode: Boolean = false,
    val blockedAdsCount: Int = 0,
    val blockedPopupsCount: Int = 0,
    val antiAdblockTriggeredCount: Int = 0
)

sealed class BrowserEvent {
    data class PopupBlocked(val url: String, val tabId: String) : BrowserEvent()
    data class OpenPopupDialog(val title: String, val webView: WebView) : BrowserEvent()
    data object ClosePopupDialog : BrowserEvent()
    data class DownloadQueued(val fileName: String) : BrowserEvent()
    data class ConfirmExternalIntent(val url: String) : BrowserEvent()
    data class SiteAccessIssue(
        val url: String,
        val host: String,
        val reason: String,
        val isConnectionResetOrDns: Boolean
    ) : BrowserEvent()
}

data class FullscreenVideoState(
    val customView: android.view.View,
    val callback: WebChromeClient.CustomViewCallback
)

/**
 * Manages browser tabs with aggressive memory efficiency:
 * - Only the active tab (plus at most 1 warm MRU background tab) retains a live WebView.
 * - Inactive tabs serialize state into a Bundle via WebView.saveState() and destroy their WebView.
 */
class TabManager(
    private val context: Context,
    private val adBlockManager: AdBlockManager,
    private val videoSniffer: VideoSniffer,
    private val downloadController: DownloadManagerController,
    private val historyDao: HistoryDao,
    private val onFirstWebViewCreated: () -> Unit = {}
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val liveWebViews = LinkedHashMap<String, WebView>(4, 0.75f, true)
    private val savedStates = HashMap<String, Bundle>()
    private val sessionAllowedHosts = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    private val tabUserAgents = java.util.concurrent.ConcurrentHashMap<String, String>()
    private val transientRetryTimestamps = java.util.concurrent.ConcurrentHashMap<String, Long>()
    private val previousUrlBeforeHome = java.util.concurrent.ConcurrentHashMap<String, String>()
    @Volatile
    private var prefsAppliedOnce = false

    private val _tabs = MutableStateFlow<List<BrowserTab>>(emptyList())
    val tabs: StateFlow<List<BrowserTab>> = _tabs

    private val _activeTabId = MutableStateFlow<String?>(null)
    val activeTabId: StateFlow<String?> = _activeTabId

    private val _events = MutableSharedFlow<BrowserEvent>(extraBufferCapacity = 16)
    val events: SharedFlow<BrowserEvent> = _events

    private val _fullscreenVideo = MutableStateFlow<FullscreenVideoState?>(null)
    val fullscreenVideo: StateFlow<FullscreenVideoState?> = _fullscreenVideo
    private var fullscreenWebView: java.lang.ref.WeakReference<WebView>? = null

    @Volatile
    private var prefs = BrowserPreferences()

    private val popupGuard = PopupGuard(context, adBlockManager)

    private val videoSnifferJs: String by lazy {
        runCatching {
            context.assets.open("js/video_sniffer.js").bufferedReader().use { it.readText() }
        }.getOrDefault("")
    }

    private val fullscreenContinuityJs: String by lazy {
        runCatching {
            context.assets.open("js/fullscreen_continuity.js").bufferedReader().use { it.readText() }
        }.getOrDefault("")
    }

    init {
        createNewTab(initialUrl = defaultHomeUrl(), isIncognito = false)
    }

    fun defaultHomeUrl(): String =
        if (prefs.nativeHomeScreen) HOME_SCREEN_URL else prefs.searchEngine.homeUrl

    fun updateGlobalPrefs(newPrefs: BrowserPreferences) {
        val darkChanged = prefs.forceDarkWeb != newPrefs.forceDarkWeb
        val isFirstCollect = !prefsAppliedOnce
        prefsAppliedOnce = true
        prefs = newPrefs
        if (isFirstCollect && !newPrefs.nativeHomeScreen) {
            val currentTabs = _tabs.value
            if (currentTabs.size == 1 &&
                currentTabs[0].url == HOME_SCREEN_URL &&
                !previousUrlBeforeHome.containsKey(currentTabs[0].id) &&
                !liveWebViews.containsKey(currentTabs[0].id)
            ) {
                loadUrlOrSearch(newPrefs.searchEngine.homeUrl, currentTabs[0].id)
            }
        }
        if (darkChanged) {
            scope.launch {
                liveWebViews.values.forEach { applyDarkMode(it, newPrefs.forceDarkWeb) }
            }
        }
    }

    fun createNewTab(
        initialUrl: String = defaultHomeUrl(),
        isIncognito: Boolean = false,
        select: Boolean = true,
        parentTabId: String? = null
    ): String {
        val tab = BrowserTab(
            parentTabId = parentTabId,
            url = initialUrl,
            isIncognito = isIncognito,
            title = if (isIncognito) "Private Tab" else "New Tab"
        )
        _tabs.value = _tabs.value + tab
        if (select) {
            selectTab(tab.id)
        }
        return tab.id
    }

    fun allowAndOpenPopupUrl(url: String) {
        val host = runCatching { Uri.parse(url).host?.lowercase() }.getOrNull()
        if (!host.isNullOrBlank()) {
            sessionAllowedHosts.add(host)
        }
        createNewTab(initialUrl = url, isIncognito = _tabs.value.firstOrNull { it.id == _activeTabId.value }?.isIncognito ?: false)
    }

    fun isSessionAllowed(url: String): Boolean {
        val host = runCatching { Uri.parse(url).host?.lowercase() }.getOrNull() ?: return false
        return host in sessionAllowedHosts
    }

    fun selectTab(tabId: String) {
        if (_fullscreenVideo.value != null) exitFullscreenVideo()
        _activeTabId.value = tabId
        trimExcessWebViews(keepMax = 2)
    }

    fun closeTab(tabId: String) {
        if (_fullscreenVideo.value != null) exitFullscreenVideo()
        val current = _tabs.value
        val idx = current.indexOfFirst { it.id == tabId }
        if (idx < 0) return

        liveWebViews.remove(tabId)?.let { wv ->
            (wv.parent as? android.view.ViewGroup)?.removeView(wv)
            wv.stopLoading()
            wv.destroy()
        }
        savedStates.remove(tabId)
        previousUrlBeforeHome.remove(tabId)
        videoSniffer.clearTab(tabId)

        val remaining = current.filterNot { it.id == tabId }
        if (remaining.isEmpty()) {
            _tabs.value = emptyList()
            createNewTab(defaultHomeUrl(), isIncognito = false)
        } else {
            _tabs.value = remaining
            if (_activeTabId.value == tabId) {
                val parentId = current[idx].parentTabId
                val nextId = if (parentId != null && remaining.any { it.id == parentId }) {
                    parentId
                } else {
                    val nextIdx = (idx - 1).coerceAtLeast(0).coerceAtMost(remaining.lastIndex)
                    remaining[nextIdx].id
                }
                _activeTabId.value = nextId
            }
        }
    }

    fun getOrCreateWebView(tabId: String): WebView {
        liveWebViews[tabId]?.let { return it }

        val tab = _tabs.value.firstOrNull { it.id == tabId } ?: BrowserTab(id = tabId)
        val webView = WebView(context)
        onFirstWebViewCreated()
        configureWebView(webView, tabId, tab.isIncognito, tab.isDesktopMode)

        val bundle = savedStates.remove(tabId)
        if (bundle != null) {
            webView.restoreState(bundle)
        } else if (tab.url != HOME_SCREEN_URL) {
            webView.loadUrl(tab.url)
        }

        liveWebViews[tabId] = webView
        tabUserAgents[tabId] = webView.settings.userAgentString
        trimExcessWebViews(keepMax = 2)
        return webView
    }

    fun goHome(tabId: String? = _activeTabId.value) {
        val id = tabId ?: return
        val current = _tabs.value.firstOrNull { it.id == id } ?: return
        if (defaultHomeUrl() == HOME_SCREEN_URL) {
            if (current.url != HOME_SCREEN_URL) {
                previousUrlBeforeHome[id] = current.url
                liveWebViews[id]?.evaluateJavascript(
                    "document.querySelectorAll('video,audio').forEach(function(m){m.pause();});",
                    null
                )
            }
            updateTab(id) {
                it.copy(
                    url = HOME_SCREEN_URL,
                    title = if (it.isIncognito) "Private Tab" else "New Tab",
                    isLoading = false,
                    progress = 0,
                    canGoBack = previousUrlBeforeHome.containsKey(id),
                    canGoForward = false
                )
            }
        } else {
            loadUrlOrSearch(defaultHomeUrl(), id)
        }
    }

    fun loadUrlOrSearch(input: String, tabId: String? = _activeTabId.value) {
        val targetId = tabId ?: return
        val resolved = resolveAddressOrSearch(input)
        if (resolved == HOME_SCREEN_URL) {
            goHome(targetId)
            return
        }
        previousUrlBeforeHome.remove(targetId)
        updateTab(targetId) { it.copy(url = resolved, isLoading = true, progress = 10) }
        liveWebViews[targetId]?.loadUrl(resolved)
    }

    fun goBack(tabId: String? = _activeTabId.value) {
        val id = tabId ?: return
        val current = _tabs.value.firstOrNull { it.id == id }
        if (current?.url == HOME_SCREEN_URL) {
            val prevUrl = previousUrlBeforeHome.remove(id) ?: return
            val wv = liveWebViews[id]
            updateTab(id) {
                it.copy(
                    url = prevUrl,
                    title = wv?.title?.takeIf { t -> t.isNotBlank() } ?: prevUrl,
                    canGoBack = wv?.canGoBack() ?: false,
                    canGoForward = wv?.canGoForward() ?: false
                )
            }
            return
        }
        val wv = liveWebViews[id] ?: return
        if (wv.canGoBack()) wv.goBack()
    }

    fun goForward(tabId: String? = _activeTabId.value) {
        val wv = tabId?.let { liveWebViews[it] } ?: return
        if (wv.canGoForward()) wv.goForward()
    }

    fun reload(tabId: String? = _activeTabId.value) {
        val id = tabId ?: return
        if (_tabs.value.firstOrNull { it.id == id }?.url == HOME_SCREEN_URL) return
        liveWebViews[id]?.reload()
    }

    fun stopLoading(tabId: String? = _activeTabId.value) {
        tabId?.let { liveWebViews[it] }?.stopLoading()
    }

    fun toggleDesktopMode(tabId: String? = _activeTabId.value) {
        val id = tabId ?: return
        val tab = _tabs.value.firstOrNull { it.id == id } ?: return
        val newMode = !tab.isDesktopMode
        updateTab(id) { it.copy(isDesktopMode = newMode) }
        liveWebViews[id]?.let { wv ->
            applyUserAgent(wv, newMode)
            wv.reload()
        }
    }

    fun triggerDeepVideoScan(tabId: String? = _activeTabId.value) {
        val id = tabId ?: return
        liveWebViews[id]?.evaluateJavascript("window.__mybrowScanVideos && window.__mybrowScanVideos();", null)
    }

    fun findInPage(query: String, tabId: String? = _activeTabId.value) {
        val wv = tabId?.let { liveWebViews[it] } ?: return
        if (query.isBlank()) wv.clearMatches() else wv.findAllAsync(query)
    }

    fun findNext(forward: Boolean, tabId: String? = _activeTabId.value) {
        tabId?.let { liveWebViews[it] }?.findNext(forward)
    }

    fun trimInactiveWebViews() {
        trimExcessWebViews(keepMax = 1)
    }

    private fun trimExcessWebViews(keepMax: Int) {
        val activeId = _activeTabId.value
        val keysToEvict = liveWebViews.keys.filter { it != activeId }
        val excess = liveWebViews.size - keepMax
        if (excess <= 0) return

        keysToEvict.take(excess).forEach { id ->
            val wv = liveWebViews.remove(id) ?: return@forEach
            val outState = Bundle()
            wv.saveState(outState)
            savedStates[id] = outState
            (wv.parent as? android.view.ViewGroup)?.removeView(wv)
            wv.stopLoading()
            wv.destroy()
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun configureWebView(
        webView: WebView,
        tabId: String,
        isIncognito: Boolean,
        isDesktopMode: Boolean
    ) {
        if (com.mybrow.app.BuildConfig.DEBUG) {
            WebView.setWebContentsDebuggingEnabled(true)
        }
        webView.isNestedScrollingEnabled = true
        webView.overScrollMode = android.view.View.OVER_SCROLL_IF_CONTENT_SCROLLS
        webView.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = !isIncognito
            databaseEnabled = !isIncognito
            useWideViewPort = true
            loadWithOverviewMode = true
            builtInZoomControls = true
            displayZoomControls = false
            setSupportMultipleWindows(true)
            javaScriptCanOpenWindowsAutomatically = false
            mediaPlaybackRequiresUserGesture = false
            mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
            cacheMode = if (isIncognito) WebSettings.LOAD_NO_CACHE else WebSettings.LOAD_DEFAULT
        }
        applyUserAgent(webView, isDesktopMode)
        applyDarkMode(webView, prefs.forceDarkWeb)

        CookieManager.getInstance().apply {
            setAcceptCookie(!isIncognito)
            setAcceptThirdPartyCookies(webView, !isIncognito)
        }
        if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT) && fullscreenContinuityJs.isNotBlank()) {
            WebViewCompat.addDocumentStartJavaScript(webView, fullscreenContinuityJs, setOf("*"))
        }

        // Document-start scripts for anti-adblock, deep video sniffer & fullscreen continuity
        if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
            val combinedDocStart = buildString {
                if (adBlockManager.antiAdblockScriptJs.isNotBlank()) {
                    append(adBlockManager.antiAdblockScriptJs).append('\n')
                }
                if (videoSnifferJs.isNotBlank()) {
                    append(videoSnifferJs).append('\n')
                }
                if (fullscreenContinuityJs.isNotBlank()) {
                    append(fullscreenContinuityJs).append('\n')
                }
            }
            if (combinedDocStart.isNotBlank()) {
                WebViewCompat.addDocumentStartJavaScript(webView, combinedDocStart, setOf("*"))
            }
        }

        webView.addJavascriptInterface(
            WebBridge(tabId, webView),
            "__mybrowBridge"
        )

        webView.setDownloadListener(
            DownloadListener { url, userAgent, contentDisposition, mimetype, contentLength ->
                if (url.isNullOrBlank() || !url.startsWith("http")) return@DownloadListener
                val name = URLUtil.guessFileName(url, contentDisposition, mimetype)
                val cookies = runCatching { CookieManager.getInstance().getCookie(url) }.getOrNull()
                val currentPage = _tabs.value.firstOrNull { it.id == tabId }?.url
                val dlType = when {
                    url.contains(".m3u8", ignoreCase = true) -> DownloadType.HLS
                    url.contains(".mpd", ignoreCase = true) -> DownloadType.DASH
                    else -> DownloadType.DIRECT
                }
                downloadController.enqueueDownload(
                    url = url,
                    fileName = name,
                    mimeType = mimetype ?: "application/octet-stream",
                    type = dlType,
                    referer = currentPage,
                    userAgent = userAgent,
                    cookies = cookies,
                    totalBytesHint = contentLength
                )
                _events.tryEmit(BrowserEvent.DownloadQueued(name))
            }
        )

        webView.webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(
                view: WebView?,
                request: WebResourceRequest?
            ): WebResourceResponse? {
                val req = request ?: return null
                val urlStr = req.url?.toString() ?: return null
                val currentTab = _tabs.value.firstOrNull { it.id == tabId }
                val refererUrl = req.requestHeaders["Referer"]
                val topUrl = currentTab?.url?.takeIf { it.startsWith("http") } ?: refererUrl
                val pageHost = topUrl?.let { runCatching { Uri.parse(it).host }.getOrNull() }

                val blockedResp = adBlockManager.interceptRequest(
                    request = req,
                    pageHost = pageHost,
                    onBlocked = {
                        updateTab(tabId) { it.copy(blockedAdsCount = it.blockedAdsCount + 1) }
                    },
                    onSurrogateUsed = {
                        updateTab(tabId) {
                            it.copy(
                                blockedAdsCount = it.blockedAdsCount + 1,
                                antiAdblockTriggeredCount = it.antiAdblockTriggeredCount + 1
                            )
                        }
                    }
                )
                if (blockedResp != null) return blockedResp

                val pageUrl = refererUrl ?: currentTab?.url.orEmpty()
                val pageTitle = currentTab?.title.orEmpty()
                val ua = req.requestHeaders["User-Agent"] ?: tabUserAgents[tabId]
                videoSniffer.inspectNetworkRequest(tabId, urlStr, pageUrl, pageTitle, ua)
                return null
            }

            override fun shouldOverrideUrlLoading(
                view: WebView?,
                request: WebResourceRequest?
            ): Boolean {
                val req = request ?: return false
                val url = req.url?.toString() ?: return false
                val currentHost = _tabs.value.firstOrNull { it.id == tabId }?.url
                    ?.let { runCatching { Uri.parse(it).host }.getOrNull() }

                if (url.startsWith("http://") || url.startsWith("https://")) {
                    if (req.isForMainFrame && !isSessionAllowed(url)) {
                        val shouldBlock = adBlockManager.shouldBlockMainFrameRedirect(
                            targetUrl = url,
                            currentHost = currentHost,
                            hasUserGesture = req.hasGesture(),
                            isServerRedirect = req.isRedirect
                        )
                        if (shouldBlock) {
                            updateTab(tabId) { it.copy(blockedPopupsCount = it.blockedPopupsCount + 1) }
                            _events.tryEmit(BrowserEvent.PopupBlocked(url, tabId))
                            return true
                        }
                    }
                    return false
                }

                // Non-http schemes (intent://, market://, etc.)
                if (adBlockManager.isPopupGuardActiveForHost(currentHost) &&
                    (!req.hasGesture() || adBlockManager.shouldBlockMainFrameRedirect(url, currentHost, req.hasGesture(), req.isRedirect))
                ) {
                    // Check if intent:// carries a safe browser_fallback_url
                    val fallbackUrl = extractIntentFallbackUrl(url)
                    if (fallbackUrl != null && !adBlockManager.shouldBlockPopupUrl(fallbackUrl, currentHost)) {
                        view?.loadUrl(fallbackUrl)
                        return true
                    }
                    updateTab(tabId) { it.copy(blockedPopupsCount = it.blockedPopupsCount + 1) }
                    return true
                }
                _events.tryEmit(BrowserEvent.ConfirmExternalIntent(url))
                return true
            }

            override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                val cleanUrl = url ?: return
                videoSniffer.clearTab(tabId)
                updateTab(tabId) {
                    it.copy(
                        url = cleanUrl,
                        isLoading = true,
                        progress = 10,
                        blockedAdsCount = 0,
                        blockedPopupsCount = 0,
                        antiAdblockTriggeredCount = 0,
                        canGoBack = view?.canGoBack() ?: false,
                        canGoForward = view?.canGoForward() ?: false
                    )
                }
                val host = runCatching { Uri.parse(cleanUrl).host }.getOrNull()
                if (adBlockManager.isAntiAdblockActiveForHost(host) && adBlockManager.antiAdblockScriptJs.isNotBlank()) {
                    view?.evaluateJavascript(adBlockManager.antiAdblockScriptJs, null)
                }
                if (videoSnifferJs.isNotBlank()) {
                    view?.evaluateJavascript(videoSnifferJs, null)
                }
                if (fullscreenContinuityJs.isNotBlank()) {
                    view?.evaluateJavascript(fullscreenContinuityJs, null)
                }
                adBlockManager.buildCosmeticCssInjectionJs(host)?.let { cssJs ->
                    view?.evaluateJavascript(cssJs, null)
                }
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                val cleanUrl = url ?: return
                val host = runCatching { Uri.parse(cleanUrl).host }.getOrNull()
                if (adBlockManager.isAntiAdblockActiveForHost(host) && adBlockManager.antiAdblockScriptJs.isNotBlank()) {
                    view?.evaluateJavascript(adBlockManager.antiAdblockScriptJs, null)
                }
                adBlockManager.buildCosmeticCssInjectionJs(host)?.let { cssJs ->
                    view?.evaluateJavascript(cssJs, null)
                }
                if (videoSnifferJs.isNotBlank()) {
                    view?.evaluateJavascript(videoSnifferJs, null)
                    view?.evaluateJavascript("window.__mybrowScanVideos && window.__mybrowScanVideos();", null)
                }
                if (fullscreenContinuityJs.isNotBlank()) {
                    view?.evaluateJavascript(fullscreenContinuityJs, null)
                }

                val currentTab = _tabs.value.firstOrNull { it.id == tabId }
                val title = view?.title?.takeIf { it.isNotBlank() } ?: cleanUrl
                updateTab(tabId) {
                    it.copy(
                        url = cleanUrl,
                        title = title,
                        isLoading = false,
                        progress = 100,
                        canGoBack = view?.canGoBack() ?: false,
                        canGoForward = view?.canGoForward() ?: false
                    )
                }

                if (currentTab?.isIncognito == false && cleanUrl.startsWith("http")) {
                    ioScope.launch {
                        historyDao.insert(HistoryEntity(title = title, url = cleanUrl))
                    }
                }
            }

            override fun onReceivedError(
                view: WebView?,
                request: WebResourceRequest?,
                error: WebResourceError?
            ) {
                if (request?.isForMainFrame != true) return
                val url = request.url?.toString() ?: return
                val host = runCatching { Uri.parse(url).host }.getOrNull().orEmpty()
                val desc = error?.description?.toString().orEmpty()
                val code = error?.errorCode ?: 0
                val isTransientSocketError = desc.contains("SOCKET_NOT_CONNECTED", ignoreCase = true) ||
                    desc.contains("NETWORK_CHANGED", ignoreCase = true) ||
                    desc.contains("CONNECTION_ABORTED", ignoreCase = true)

                if (isTransientSocketError) {
                    val now = System.currentTimeMillis()
                    val lastRetry = transientRetryTimestamps[url] ?: 0L
                    if (now - lastRetry > 10_000L) {
                        transientRetryTimestamps[url] = now
                        view?.postDelayed({ view.reload() }, 500L)
                        return
                    }
                }

                val isNetResetOrDns = isTransientSocketError ||
                    code == ERROR_CONNECT ||
                    code == ERROR_HOST_LOOKUP ||
                    code == ERROR_TIMEOUT ||
                    code == ERROR_IO ||
                    desc.contains("RESET", ignoreCase = true) ||
                    desc.contains("NAME_NOT_RESOLVED", ignoreCase = true) ||
                    desc.contains("TIMED_OUT", ignoreCase = true) ||
                    desc.contains("CONNECTION_CLOSED", ignoreCase = true) ||
                    desc.contains("TUNNEL_CONNECTION_FAILED", ignoreCase = true)
                if (isNetResetOrDns) {
                    _events.tryEmit(
                        BrowserEvent.SiteAccessIssue(
                            url = url,
                            host = host.ifBlank { url },
                            reason = desc.ifBlank { "Connection error ($code)" },
                            isConnectionResetOrDns = true
                        )
                    )
                }
            }

            override fun onReceivedHttpError(
                view: WebView?,
                request: WebResourceRequest?,
                errorResponse: WebResourceResponse?
            ) {
                if (request?.isForMainFrame != true) return
                val status = errorResponse?.statusCode ?: return
                if (status == 403 || status == 429) {
                    val url = request.url?.toString() ?: return
                    val host = runCatching { Uri.parse(url).host }.getOrNull().orEmpty()
                    _events.tryEmit(
                        BrowserEvent.SiteAccessIssue(
                            url = url,
                            host = host.ifBlank { url },
                            reason = "HTTP $status",
                            isConnectionResetOrDns = false
                        )
                    )
                }
            }
        }

        webView.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                updateTab(tabId) {
                    it.copy(
                        progress = newProgress,
                        isLoading = newProgress < 100,
                        canGoBack = view?.canGoBack() ?: it.canGoBack,
                        canGoForward = view?.canGoForward() ?: it.canGoForward
                    )
                }
            }

            override fun onReceivedTitle(view: WebView?, title: String?) {
                if (!title.isNullOrBlank()) {
                    updateTab(tabId) { it.copy(title = title) }
                }
            }

            override fun onJsBeforeUnload(
                view: WebView?,
                url: String?,
                message: String?,
                result: android.webkit.JsResult?
            ): Boolean {
                // Allow leaving pages without annoying "Are you sure you want to leave?" spam traps
                result?.confirm()
                return true
            }

            override fun onShowCustomView(view: android.view.View?, callback: CustomViewCallback?) {
                showCustomViewFor(webView, view, callback)
            }

            override fun onHideCustomView() {
                hideCustomViewFor()
            }

            override fun onCreateWindow(
                view: WebView?,
                isDialog: Boolean,
                isUserGesture: Boolean,
                resultMsg: Message?
            ): Boolean {
                val parent = view ?: return false
                val currentTab = _tabs.value.firstOrNull { it.id == tabId }
                val parentHost = currentTab?.url?.let { runCatching { Uri.parse(it).host }.getOrNull() }

                return popupGuard.handleCreateWindow(
                    parentWebView = parent,
                    parentHost = parentHost,
                    isDialog = isDialog,
                    isUserGesture = isUserGesture,
                    resultMsg = resultMsg,
                    isSessionAllowed = ::isSessionAllowed,
                    configureChildWebView = { child ->
                        child.settings.javaScriptEnabled = true
                        child.settings.domStorageEnabled = true
                        child.settings.setSupportMultipleWindows(true)
                        applyDarkMode(child, prefs.forceDarkWeb)
                    },
                    onDecision = { decision ->
                        when (decision) {
                            is PopupGuard.PopupDecision.Blocked -> {
                                updateTab(tabId) { it.copy(blockedPopupsCount = it.blockedPopupsCount + 1) }
                                _events.tryEmit(BrowserEvent.PopupBlocked(decision.url, tabId))
                            }
                            is PopupGuard.PopupDecision.OpenInNewTab -> {
                                val newId = UUID.randomUUID().toString()
                                val newTab = BrowserTab(
                                    id = newId,
                                    parentTabId = tabId,
                                    url = decision.url,
                                    title = decision.url,
                                    isIncognito = currentTab?.isIncognito ?: false
                                )
                                configureWebView(
                                    decision.adoptedWebView,
                                    newId,
                                    newTab.isIncognito,
                                    newTab.isDesktopMode
                                )
                                liveWebViews[newId] = decision.adoptedWebView
                                _tabs.value = _tabs.value + newTab
                                selectTab(newId)
                            }
                            is PopupGuard.PopupDecision.OpenInDialog -> {
                                configurePopupDialogWebView(
                                    decision.dialogWebView,
                                    currentTab?.isIncognito ?: false,
                                    decision.initialUrl
                                )
                                _events.tryEmit(BrowserEvent.OpenPopupDialog("Popup Window", decision.dialogWebView))
                            }
                        }
                    },
                    onCloseRequested = { _ ->
                        _events.tryEmit(BrowserEvent.ClosePopupDialog)
                    }
                )
            }
        }
    }

    private fun configurePopupDialogWebView(
        webView: WebView,
        isIncognito: Boolean,
        initialUrl: String
    ) {
        val currentPopupUrl = java.util.concurrent.atomic.AtomicReference(initialUrl)

        if (com.mybrow.app.BuildConfig.DEBUG) {
            WebView.setWebContentsDebuggingEnabled(true)
        }
        webView.isNestedScrollingEnabled = true
        webView.overScrollMode = android.view.View.OVER_SCROLL_IF_CONTENT_SCROLLS
        webView.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = !isIncognito
            useWideViewPort = true
            loadWithOverviewMode = true
            setSupportMultipleWindows(true)
            javaScriptCanOpenWindowsAutomatically = false
        }
        applyDarkMode(webView, prefs.forceDarkWeb)
        CookieManager.getInstance().apply {
            setAcceptCookie(!isIncognito)
            setAcceptThirdPartyCookies(webView, !isIncognito)
        }
        if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT) && fullscreenContinuityJs.isNotBlank()) {
            WebViewCompat.addDocumentStartJavaScript(webView, fullscreenContinuityJs, setOf("*"))
        }
        webView.webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(
                view: WebView?,
                request: WebResourceRequest?
            ): WebResourceResponse? {
                val req = request ?: return null
                val sourceUrl = currentPopupUrl.get().takeIf { it.startsWith("http") }
                    ?: req.requestHeaders["Referer"]
                val host = runCatching { Uri.parse(sourceUrl).host }.getOrNull()
                return adBlockManager.interceptRequest(req, host, onBlocked = {}, onSurrogateUsed = {})
            }

            override fun shouldOverrideUrlLoading(
                view: WebView?,
                request: WebResourceRequest?
            ): Boolean {
                val req = request ?: return false
                val targetUrl = req.url?.toString() ?: return false
                val host = runCatching { Uri.parse(currentPopupUrl.get()).host }.getOrNull()
                return adBlockManager.shouldBlockMainFrameRedirect(
                    targetUrl = targetUrl,
                    currentHost = host,
                    hasUserGesture = req.hasGesture(),
                    isServerRedirect = req.isRedirect
                )
            }

            override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                if (!url.isNullOrBlank()) {
                    currentPopupUrl.set(url)
                }
            }
        }
        webView.webChromeClient = object : WebChromeClient() {
            override fun onShowCustomView(view: android.view.View?, callback: CustomViewCallback?) {
                showCustomViewFor(webView, view, callback)
            }

            override fun onHideCustomView() {
                hideCustomViewFor()
            }

            override fun onCloseWindow(window: WebView?) {
                _events.tryEmit(BrowserEvent.ClosePopupDialog)
            }
        }
    }

    private fun showCustomViewFor(
        owner: WebView,
        view: android.view.View?,
        callback: WebChromeClient.CustomViewCallback?
    ) {
        val custom = view ?: return
        val cb = callback ?: return
        owner.evaluateJavascript("window.__mybrowOnFsTransitionStart && window.__mybrowOnFsTransitionStart();", null)
        _fullscreenVideo.value?.let { prev ->
            runCatching { prev.callback.onCustomViewHidden() }
        }
        fullscreenWebView = java.lang.ref.WeakReference(owner)
        _fullscreenVideo.value = FullscreenVideoState(custom, cb)
        scheduleFullscreenResume(owner)
    }

    private fun hideCustomViewFor() {
        val wv = fullscreenWebView?.get()
        wv?.evaluateJavascript("window.__mybrowOnFsTransitionStart && window.__mybrowOnFsTransitionStart();", null)
        if (_fullscreenVideo.value == null) return
        _fullscreenVideo.value = null
        fullscreenWebView = null
        wv?.let(::scheduleFullscreenResume)
    }

    fun exitFullscreenVideo() {
        val current = _fullscreenVideo.value ?: return
        val wv = fullscreenWebView?.get()
        wv?.evaluateJavascript("window.__mybrowOnFsTransitionStart && window.__mybrowOnFsTransitionStart();", null)
        _fullscreenVideo.value = null
        fullscreenWebView = null
        runCatching { current.callback.onCustomViewHidden() }
        wv?.let(::scheduleFullscreenResume)
    }

    fun notifyPipTransition() {
        val wv = fullscreenWebView?.get() ?: _activeTabId.value?.let { liveWebViews[it] } ?: return
        wv.evaluateJavascript("window.__mybrowOnFsTransitionStart && window.__mybrowOnFsTransitionStart();", null)
        scheduleFullscreenResume(wv)
    }

    fun pauseActiveMediaOnPipDismiss() {
        val wv = fullscreenWebView?.get() ?: _activeTabId.value?.let { liveWebViews[it] } ?: return
        wv.evaluateJavascript(
            "document.querySelectorAll('video,audio').forEach(function(m){m.pause();});",
            null
        )
    }

    fun requestInlineVideoFullscreenForPip(onReady: () -> Unit) {
        if (_fullscreenVideo.value != null) {
            notifyPipTransition()
            onReady()
            return
        }
        val wv = _activeTabId.value?.let { liveWebViews[it] }
        if (wv == null) {
            onReady()
            return
        }
        val js = """
            (function(){
                var vids = Array.prototype.slice.call(document.querySelectorAll('video'));
                var target = vids.find(function(v){ return !v.paused && !v.ended; }) || vids[0];
                if (!target) return false;
                if (window.__mybrowOnFsTransitionStart) window.__mybrowOnFsTransitionStart();
                try {
                    if (target.requestFullscreen) { target.requestFullscreen(); return true; }
                    if (target.webkitRequestFullscreen) { target.webkitRequestFullscreen(); return true; }
                    if (target.webkitEnterFullscreen) { target.webkitEnterFullscreen(); return true; }
                } catch(_) {}
                return false;
            })();
        """.trimIndent()
        wv.evaluateJavascript(js) { rawResult ->
            if (rawResult == "true") {
                wv.postDelayed({ onReady() }, 180L)
            } else {
                onReady()
            }
        }
    }

    private fun scheduleFullscreenResume(webView: WebView) {
        val resumeScript = "window.__mybrowResumeFsPlayback && window.__mybrowResumeFsPlayback();"
        webView.postDelayed({ webView.evaluateJavascript(resumeScript, null) }, 140L)
        webView.postDelayed({ webView.evaluateJavascript(resumeScript, null) }, 400L)
    }

    private fun extractIntentFallbackUrl(intentUrl: String): String? {
        if (!intentUrl.startsWith("intent:", ignoreCase = true)) return null
        val match = Regex("""S\.browser_fallback_url=([^;]+)""").find(intentUrl) ?: return null
        return runCatching { Uri.decode(match.groupValues[1]) }.getOrNull()
            ?.takeIf { it.startsWith("http://") || it.startsWith("https://") }
    }

    private fun applyUserAgent(webView: WebView, desktopMode: Boolean) {
        val ua = if (desktopMode) {
            "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
        } else {
            WebSettings.getDefaultUserAgent(context)
        }
        webView.settings.userAgentString = ua
        liveWebViews.entries.firstOrNull { it.value === webView }?.key?.let { tabId ->
            tabUserAgents[tabId] = ua
        }
    }

    private fun applyDarkMode(webView: WebView, enabled: Boolean) {
        if (WebViewFeature.isFeatureSupported(WebViewFeature.ALGORITHMIC_DARKENING)) {
            WebSettingsCompat.setAlgorithmicDarkeningAllowed(webView.settings, enabled)
        }
    }

    private fun resolveAddressOrSearch(raw: String): String =
        resolveAddressOrSearchUrl(raw, prefs.searchEngine, defaultHomeUrl())

    companion object {
        internal fun resolveAddressOrSearchUrl(
            raw: String,
            engine: SearchEngine,
            fallbackHomeUrl: String
        ): String {
            val input = raw.trim()
            if (input.isEmpty()) return fallbackHomeUrl
            if (input == HOME_SCREEN_URL) return HOME_SCREEN_URL
            if (input.startsWith("http://") || input.startsWith("https://")) return input
            if (!input.contains(' ') && input.contains('.') && !input.endsWith(".")) {
                return "https://$input"
            }
            val encoded = java.net.URLEncoder.encode(input, "UTF-8")
            return engine.queryTemplate.replace("%s", encoded)
        }
    }

    private fun updateTab(tabId: String, transform: (BrowserTab) -> BrowserTab) {
        _tabs.update { list -> list.map { if (it.id == tabId) transform(it) else it } }
    }

    fun launchExternalUri(url: String) {
        runCatching {
            val intent = Intent.parseUri(url, Intent.URI_INTENT_SCHEME).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        }
    }

    fun clearSiteDataAndRetry(url: String, openInPrivate: Boolean) {
        runCatching {
            val uri = Uri.parse(url)
            val origin = "${uri.scheme}://${uri.host}"
            WebStorage.getInstance().deleteOrigin(origin)
            CookieManager.getInstance().flush()
            liveWebViews[_activeTabId.value]?.clearCache(true)
        }
        if (openInPrivate) {
            createNewTab(initialUrl = url, isIncognito = true, select = true)
        } else {
            loadUrlOrSearch(url)
        }
    }

    private inner class WebBridge(
        private val tabId: String,
        private val webView: WebView
    ) {
        @JavascriptInterface
        fun onVideoDetected(jsonPayload: String) {
            val tab = _tabs.value.firstOrNull { it.id == tabId }
            val ua = tabUserAgents[tabId]
            videoSniffer.onJsVideoJson(
                tabId = tabId,
                jsonPayload = jsonPayload,
                fallbackPageUrl = tab?.url.orEmpty(),
                fallbackTitle = tab?.title.orEmpty(),
                userAgent = ua
            )
        }

        @JavascriptInterface
        fun onAntiAdblockTriggered() {
            scope.launch {
                updateTab(tabId) { it.copy(antiAdblockTriggeredCount = it.antiAdblockTriggeredCount + 1) }
            }
        }
    }
}
