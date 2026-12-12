package com.mybrow.app

import android.app.Application
import android.content.ComponentCallbacks2
import com.mybrow.app.adblock.AdBlockManager
import com.mybrow.app.browser.TabManager
import com.mybrow.app.data.MybrowDatabase
import com.mybrow.app.data.PreferencesRepository
import com.mybrow.app.downloader.DownloadManagerController
import com.mybrow.app.network.BuiltInVpnManager
import com.mybrow.app.network.NetworkManager
import com.mybrow.app.sniffer.VideoSniffer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

class MybrowApp : Application() {

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    lateinit var database: MybrowDatabase
        private set
    lateinit var preferencesRepository: PreferencesRepository
        private set
    lateinit var networkManager: NetworkManager
        private set
    lateinit var builtInVpnManager: BuiltInVpnManager
        private set
    lateinit var okHttpClient: OkHttpClient
        private set
    lateinit var adBlockManager: AdBlockManager
        private set
    lateinit var videoSniffer: VideoSniffer
        private set
    lateinit var downloadController: DownloadManagerController
        private set
    lateinit var tabManager: TabManager
        private set

    override fun onCreate() {
        super.onCreate()
        database = MybrowDatabase.getInstance(this)
        preferencesRepository = PreferencesRepository(this)
        networkManager = NetworkManager(this)
        builtInVpnManager = BuiltInVpnManager(this)
        okHttpClient = OkHttpClient.Builder()
            .dns(networkManager.okHttpDns)
            .proxySelector(networkManager.okHttpProxySelector)
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
        adBlockManager = AdBlockManager(this, okHttpClient)
        videoSniffer = VideoSniffer(okHttpClient)
        downloadController = DownloadManagerController(
            context = this,
            downloadDao = database.downloadDao(),
            preferencesRepository = preferencesRepository
        )
        tabManager = TabManager(
            context = this,
            adBlockManager = adBlockManager,
            videoSniffer = videoSniffer,
            downloadController = downloadController,
            historyDao = database.historyDao(),
            onFirstWebViewCreated = { networkManager.markWebViewReady() }
        )

        appScope.launch {
            preferencesRepository.preferences.collect { prefs ->
                adBlockManager.globalAdBlockEnabled = prefs.globalAdBlockEnabled
                adBlockManager.globalAntiAdblockEnabled = prefs.globalAntiAdblockEnabled
                adBlockManager.globalPopupGuardEnabled = prefs.globalPopupGuardEnabled
                networkManager.applyPreferences(prefs)
                tabManager.updateGlobalPrefs(prefs)
            }
        }
        appScope.launch {
            database.siteRuleDao().observeAll().collect { rules ->
                adBlockManager.updateSiteRules(rules)
            }
        }
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW) {
            tabManager.trimInactiveWebViews()
        }
    }
}
