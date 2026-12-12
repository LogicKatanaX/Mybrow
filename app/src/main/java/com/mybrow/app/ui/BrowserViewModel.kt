package com.mybrow.app.ui

import android.app.Application
import android.content.Intent
import android.net.Uri
import android.webkit.WebView
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.mybrow.app.MybrowApp
import com.mybrow.app.browser.BrowserEvent
import com.mybrow.app.browser.BrowserTab
import com.mybrow.app.browser.FullscreenVideoState
import com.mybrow.app.data.BookmarkEntity
import com.mybrow.app.data.BrowserPreferences
import com.mybrow.app.data.DohProvider
import com.mybrow.app.data.DownloadEntity
import com.mybrow.app.data.DownloadType
import com.mybrow.app.data.HistoryEntity
import com.mybrow.app.data.ProxyMode
import com.mybrow.app.data.SearchEngine
import com.mybrow.app.data.SiteRuleEntity
import com.mybrow.app.network.ConnectionDiagnostic
import com.mybrow.app.network.VpnStatus
import com.mybrow.app.network.WgConfigSummary
import com.mybrow.app.sniffer.DetectedVideo
import com.mybrow.app.sniffer.VideoVariant
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class BrowserViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as MybrowApp

    val tabs: StateFlow<List<BrowserTab>> = app.tabManager.tabs
    val activeTabId: StateFlow<String?> = app.tabManager.activeTabId
    val events = app.tabManager.events
    val fullscreenVideo: StateFlow<FullscreenVideoState?> = app.tabManager.fullscreenVideo

    val preferences: StateFlow<BrowserPreferences> = app.preferencesRepository.preferences
        .stateIn(viewModelScope, SharingStarted.Eagerly, BrowserPreferences())

    val siteRules: StateFlow<Map<String, SiteRuleEntity>> = app.database.siteRuleDao().observeAll()
        .combine(MutableStateFlow(Unit)) { list, _ -> list.associateBy { it.host } }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())

    val activeTab: StateFlow<BrowserTab?> = combine(tabs, activeTabId) { list, id ->
        list.firstOrNull { it.id == id } ?: list.firstOrNull()
    }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    val detectedVideosForActiveTab: StateFlow<List<DetectedVideo>> = combine(
        app.videoSniffer.videosByTab,
        activeTabId
    ) { byTab, id ->
        if (id == null) emptyList() else byTab[id].orEmpty()
    }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val activeDownloads: StateFlow<List<DownloadEntity>> = app.downloadController.activeDownloads
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val completedDownloads: StateFlow<List<DownloadEntity>> = app.downloadController.completedDownloads
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val bookmarks: StateFlow<List<BookmarkEntity>> = app.database.bookmarkDao().observeAll()
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val history: StateFlow<List<HistoryEntity>> = app.database.historyDao().observeRecent()
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val adBlockRuleCount: StateFlow<Int> = app.adBlockManager.loadedRuleCount

    private val _isUpdatingFilters = MutableStateFlow(false)
    val isUpdatingFilters: StateFlow<Boolean> = _isUpdatingFilters

    val lastDohError: StateFlow<String?> = app.networkManager.lastDohError

    private val _diagnosticState = MutableStateFlow<ConnectionDiagnostic?>(null)
    val diagnosticState: StateFlow<ConnectionDiagnostic?> = _diagnosticState

    private val _isDiagnosing = MutableStateFlow(false)
    val isDiagnosing: StateFlow<Boolean> = _isDiagnosing

    val vpnStatus: StateFlow<VpnStatus> = app.builtInVpnManager.status
    val vpnHasConfig: StateFlow<Boolean> = app.builtInVpnManager.hasSavedConfig
    val vpnConfigSummary: StateFlow<WgConfigSummary?> = app.builtInVpnManager.configSummary
    val vpnLastError: StateFlow<String?> = app.builtInVpnManager.lastError

    fun getOrCreateWebView(tabId: String): WebView = app.tabManager.getOrCreateWebView(tabId)
    fun loadUrlOrSearch(input: String) = app.tabManager.loadUrlOrSearch(input)
    fun goBack() = app.tabManager.goBack()
    fun goForward() = app.tabManager.goForward()
    fun goHome() = app.tabManager.goHome()
    fun reload() = app.tabManager.reload()
    fun stopLoading() = app.tabManager.stopLoading()
    fun createNewTab(url: String? = null, incognito: Boolean = false) {
        val target = url ?: app.tabManager.defaultHomeUrl()
        app.tabManager.createNewTab(target, incognito, select = true)
    }
    fun allowAndOpenPopupUrl(url: String) = app.tabManager.allowAndOpenPopupUrl(url)
    fun selectTab(tabId: String) = app.tabManager.selectTab(tabId)
    fun closeTab(tabId: String) = app.tabManager.closeTab(tabId)
    fun toggleDesktopMode() = app.tabManager.toggleDesktopMode()
    fun triggerDeepVideoScan() = app.tabManager.triggerDeepVideoScan()
    fun findInPage(q: String) = app.tabManager.findInPage(q)
    fun findNext(forward: Boolean) = app.tabManager.findNext(forward)
    fun exitFullscreenVideo() = app.tabManager.exitFullscreenVideo()
    fun notifyPipTransition() = app.tabManager.notifyPipTransition()
    fun pauseActiveMediaOnPipDismiss() = app.tabManager.pauseActiveMediaOnPipDismiss()
    fun requestInlineVideoFullscreenForPip(onReady: () -> Unit) =
        app.tabManager.requestInlineVideoFullscreenForPip(onReady)
    fun launchExternalUri(url: String) = app.tabManager.launchExternalUri(url)

    fun toggleBookmark(title: String, url: String, currentlyBookmarked: Boolean) {
        viewModelScope.launch {
            if (currentlyBookmarked) {
                app.database.bookmarkDao().deleteByUrl(url)
            } else {
                app.database.bookmarkDao().insert(BookmarkEntity(title = title.ifBlank { url }, url = url))
            }
        }
    }

    fun clearHistory() {
        viewModelScope.launch { app.database.historyDao().clearAll() }
    }

    fun deleteHistoryItem(id: Long) {
        viewModelScope.launch { app.database.historyDao().deleteById(id) }
    }

    // AdBlock / Anti-Adblock / Popup controls
    fun setGlobalAdBlock(enabled: Boolean) = viewModelScope.launch {
        app.preferencesRepository.setGlobalAdBlock(enabled)
    }

    fun setGlobalAntiAdblock(enabled: Boolean) = viewModelScope.launch {
        app.preferencesRepository.setGlobalAntiAdblock(enabled)
    }

    fun setGlobalPopupGuard(enabled: Boolean) = viewModelScope.launch {
        app.preferencesRepository.setGlobalPopupGuard(enabled)
    }

    fun toggleSiteAdBlock(host: String) = viewModelScope.launch {
        val clean = host.lowercase()
        val existing = app.database.siteRuleDao().getForHost(clean)
        val next = if (existing == null) {
            SiteRuleEntity(host = clean, adBlockEnabled = false, antiAdblockEnabled = false)
        } else {
            existing.copy(
                adBlockEnabled = !existing.adBlockEnabled,
                antiAdblockEnabled = !existing.adBlockEnabled,
                updatedAt = System.currentTimeMillis()
            )
        }
        app.database.siteRuleDao().upsert(next)
        app.tabManager.reload()
    }

    fun toggleSitePopupGuard(host: String) = viewModelScope.launch {
        val clean = host.lowercase()
        val existing = app.database.siteRuleDao().getForHost(clean)
        val next = (existing ?: SiteRuleEntity(host = clean)).copy(
            popupGuardEnabled = !(existing?.popupGuardEnabled ?: true),
            updatedAt = System.currentTimeMillis()
        )
        app.database.siteRuleDao().upsert(next)
    }

    fun updateFilterLists(onResult: (Result<Int>) -> Unit) {
        if (_isUpdatingFilters.value) return
        viewModelScope.launch {
            _isUpdatingFilters.value = true
            val res = app.adBlockManager.downloadRemoteFilterList(app.okHttpClient)
            _isUpdatingFilters.value = false
            onResult(res)
        }
    }

    // Video & Download Actions
    fun downloadDetectedVideo(video: DetectedVideo, variant: VideoVariant? = null) {
        val targetUrl = variant?.url ?: video.url
        val targetType = variant?.type ?: video.type
        val label = variant?.qualityLabel ?: video.qualityLabel
        val baseTitle = video.title.substringBeforeLast('.')
        val ext = if (targetType == DownloadType.HLS || targetType == DownloadType.DASH) ".mp4" else {
            val origExt = video.title.substringAfterLast('.', "mp4")
            ".$origExt"
        }
        val finalName = "${baseTitle}_$label$ext"
        app.downloadController.enqueueDownload(
            url = targetUrl,
            fileName = finalName,
            mimeType = if (targetType == DownloadType.DIRECT) video.mimeType else "video/mp4",
            type = targetType,
            qualityLabel = label,
            audioUrl = variant?.audioUrl,
            referer = video.referer,
            userAgent = video.userAgent,
            cookies = video.cookies,
            totalBytesHint = if (variant == null) video.sizeBytes else -1L
        )
    }

    fun enqueueManualUrl(url: String, fileName: String?) {
        val dlType = when {
            url.contains(".m3u8", ignoreCase = true) -> DownloadType.HLS
            url.contains(".mpd", ignoreCase = true) -> DownloadType.DASH
            else -> DownloadType.DIRECT
        }
        val name = fileName?.takeIf { it.isNotBlank() }
            ?: Uri.parse(url).lastPathSegment?.takeIf { it.isNotBlank() }
            ?: "download_${System.currentTimeMillis()}.mp4"
        app.downloadController.enqueueDownload(url = url, fileName = name, type = dlType)
    }

    fun pauseDownload(id: Long) = app.downloadController.pause(id)
    fun resumeDownload(id: Long) = app.downloadController.resume(id)
    fun retryDownload(id: Long) = app.downloadController.retry(id)
    fun refreshDownloadUrl(id: Long, newUrl: String) = app.downloadController.refreshUrlAndRetry(id, newUrl)
    fun renameDownload(id: Long, newName: String) = app.downloadController.rename(id, newName)
    fun cancelDownload(entity: DownloadEntity) = app.downloadController.cancelAndDelete(entity)
    fun deleteCompleted(entities: List<DownloadEntity>) = app.downloadController.deleteCompleted(entities)

    // Preferences
    fun setSearchEngine(engine: SearchEngine) = viewModelScope.launch {
        app.preferencesRepository.setSearchEngine(engine)
    }
    fun setNativeHomeScreen(enabled: Boolean) = viewModelScope.launch {
        app.preferencesRepository.setNativeHomeScreen(enabled)
        if (enabled && activeTab.value?.url == preferences.value.searchEngine.homeUrl) {
            app.tabManager.goHome()
        }
    }
    fun setBottomAddressBar(bottom: Boolean) = viewModelScope.launch {
        app.preferencesRepository.setBottomAddressBar(bottom)
    }
    fun setForceDarkWeb(dark: Boolean) = viewModelScope.launch {
        app.preferencesRepository.setForceDarkWeb(dark)
    }
    fun setThreadsPerDownload(threads: Int) = viewModelScope.launch {
        app.preferencesRepository.setThreadsPerDownload(threads)
    }
    fun setMaxConcurrentDownloads(max: Int) = viewModelScope.launch {
        app.preferencesRepository.setMaxConcurrentDownloads(max)
    }
    fun setWifiOnlyDownloads(wifiOnly: Boolean) = viewModelScope.launch {
        app.preferencesRepository.setWifiOnlyDownloads(wifiOnly)
    }
    fun setDohProvider(provider: DohProvider) = viewModelScope.launch {
        app.preferencesRepository.setDohProvider(provider)
    }
    fun setStrictDoh(enabled: Boolean) = viewModelScope.launch {
        app.preferencesRepository.setStrictDoh(enabled)
    }
    fun enableDohAndRetry(provider: DohProvider, url: String) = viewModelScope.launch {
        val next = preferences.value.copy(dohProvider = provider, proxyMode = ProxyMode.DIRECT)
        app.preferencesRepository.setDohProvider(provider)
        app.preferencesRepository.setProxyMode(ProxyMode.DIRECT)
        app.networkManager.applyPreferences(next) {
            app.tabManager.loadUrlOrSearch(url)
        }
    }
    fun setProxyMode(mode: ProxyMode) = viewModelScope.launch {
        app.preferencesRepository.setProxyMode(mode)
    }
    fun setCustomProxy(scheme: String, host: String, port: Int) = viewModelScope.launch {
        app.preferencesRepository.setCustomProxy(scheme, host, port)
        app.preferencesRepository.setProxyMode(ProxyMode.CUSTOM)
    }

    fun clearSiteDataAndRetry(url: String, openInPrivate: Boolean) =
        app.tabManager.clearSiteDataAndRetry(url, openInPrivate)

    fun runConnectionDiagnostic(url: String) {
        viewModelScope.launch {
            _isDiagnosing.value = true
            _diagnosticState.value = null
            _diagnosticState.value = app.networkManager.diagnoseConnection(url)
            _isDiagnosing.value = false
        }
    }

    fun testProxyReachable(host: String, port: Int, onResult: (Result<Long>) -> Unit) {
        viewModelScope.launch {
            onResult(app.networkManager.testProxyReachable(host, port))
        }
    }

    fun isOrbotInstalled(): Boolean = app.networkManager.isOrbotInstalled()
    fun launchOrbotApp(): Boolean = app.networkManager.launchOrbotApp()
    fun isWarpInstalled(): Boolean = app.networkManager.isWarpInstalled()
    fun launchWarpApp(): Boolean = app.networkManager.launchWarpApp()
    fun openAndroidVpnSettings() = app.networkManager.openAndroidVpnSettings()
    fun openAndroidNetworkSettings() = app.networkManager.openAndroidNetworkSettings()

    // Built-in WireGuard VPN
    fun prepareVpnIntent(): Intent? = app.builtInVpnManager.prepareVpnIntent()
    fun saveVpnConfig(confText: String): Result<WgConfigSummary> = app.builtInVpnManager.saveConfig(confText)
    fun clearVpnConfig() {
        viewModelScope.launch { app.builtInVpnManager.clearConfig() }
    }
    fun connectVpn() {
        viewModelScope.launch { app.builtInVpnManager.connect() }
    }
    fun disconnectVpn() {
        viewModelScope.launch { app.builtInVpnManager.disconnect() }
    }
}
