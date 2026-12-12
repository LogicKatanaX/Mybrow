package com.mybrow.app.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "mybrow_prefs")

const val HOME_SCREEN_URL = "mybrow://home"

enum class SearchEngine(val label: String, val queryTemplate: String, val homeUrl: String) {
    GOOGLE("Google", "https://www.google.com/search?q=%s", "https://www.google.com"),
    DUCKDUCKGO("DuckDuckGo", "https://duckduckgo.com/?q=%s", "https://duckduckgo.com"),
    BING("Bing", "https://www.bing.com/search?q=%s", "https://www.bing.com");

    companion object {
        fun fromName(name: String?): SearchEngine =
            entries.firstOrNull { it.name == name } ?: GOOGLE
    }
}

enum class DohProvider(val label: String, val dohUrl: String?, val bootstrapIps: List<String>) {
    SYSTEM("System DNS", null, emptyList()),
    CLOUDFLARE("Cloudflare (1.1.1.1)", "https://cloudflare-dns.com/dns-query", listOf("1.1.1.1", "1.0.0.1")),
    GOOGLE("Google (8.8.8.8)", "https://dns.google/dns-query", listOf("8.8.8.8", "8.8.4.4")),
    QUAD9("Quad9 (9.9.9.9)", "https://dns.quad9.net/dns-query", listOf("9.9.9.9", "149.112.112.112"));

    companion object {
        fun fromName(name: String?): DohProvider =
            entries.firstOrNull { it.name == name } ?: SYSTEM
    }
}

enum class ProxyMode(val label: String) {
    DIRECT("Direct"),
    ORBOT("Orbot / Tor"),
    CUSTOM("Custom Proxy");

    companion object {
        fun fromName(name: String?): ProxyMode =
            entries.firstOrNull { it.name == name } ?: DIRECT
    }
}

data class BrowserPreferences(
    val globalAdBlockEnabled: Boolean = true,
    val globalAntiAdblockEnabled: Boolean = true,
    val globalPopupGuardEnabled: Boolean = true,
    val searchEngine: SearchEngine = SearchEngine.GOOGLE,
    val nativeHomeScreen: Boolean = true,
    val maxConcurrentDownloads: Int = 2,
    val threadsPerDownload: Int = 4,
    val wifiOnlyDownloads: Boolean = false,
    val bottomAddressBar: Boolean = false,
    val forceDarkWeb: Boolean = false,
    val dohProvider: DohProvider = DohProvider.SYSTEM,
    val strictDoh: Boolean = false,
    val proxyMode: ProxyMode = ProxyMode.DIRECT,
    val customProxyScheme: String = "http",
    val customProxyHost: String = "127.0.0.1",
    val customProxyPort: Int = 8080
)

class PreferencesRepository(private val context: Context) {
    private object Keys {
        val AD_BLOCK = booleanPreferencesKey("ad_block_enabled")
        val ANTI_ADBLOCK = booleanPreferencesKey("anti_adblock_enabled")
        val POPUP_GUARD = booleanPreferencesKey("popup_guard_enabled")
        val SEARCH_ENGINE = stringPreferencesKey("search_engine")
        val NATIVE_HOME_SCREEN = booleanPreferencesKey("native_home_screen")
        val MAX_CONCURRENT = intPreferencesKey("max_concurrent_downloads")
        val THREADS_PER_DOWNLOAD = intPreferencesKey("threads_per_download")
        val WIFI_ONLY = booleanPreferencesKey("wifi_only_downloads")
        val BOTTOM_BAR = booleanPreferencesKey("bottom_address_bar")
        val FORCE_DARK = booleanPreferencesKey("force_dark_web")
        val DOH_PROVIDER = stringPreferencesKey("doh_provider")
        val STRICT_DOH = booleanPreferencesKey("strict_doh")
        val PROXY_MODE = stringPreferencesKey("proxy_mode")
        val CUSTOM_PROXY_SCHEME = stringPreferencesKey("custom_proxy_scheme")
        val CUSTOM_PROXY_HOST = stringPreferencesKey("custom_proxy_host")
        val CUSTOM_PROXY_PORT = intPreferencesKey("custom_proxy_port")
    }

    val preferences: Flow<BrowserPreferences> = context.dataStore.data.map { prefs ->
        BrowserPreferences(
            globalAdBlockEnabled = prefs[Keys.AD_BLOCK] ?: true,
            globalAntiAdblockEnabled = prefs[Keys.ANTI_ADBLOCK] ?: true,
            globalPopupGuardEnabled = prefs[Keys.POPUP_GUARD] ?: true,
            searchEngine = SearchEngine.fromName(prefs[Keys.SEARCH_ENGINE]),
            nativeHomeScreen = prefs[Keys.NATIVE_HOME_SCREEN] ?: true,
            maxConcurrentDownloads = (prefs[Keys.MAX_CONCURRENT] ?: 2).coerceIn(1, 3),
            threadsPerDownload = (prefs[Keys.THREADS_PER_DOWNLOAD] ?: 4).coerceIn(1, 8),
            wifiOnlyDownloads = prefs[Keys.WIFI_ONLY] ?: false,
            bottomAddressBar = prefs[Keys.BOTTOM_BAR] ?: false,
            forceDarkWeb = prefs[Keys.FORCE_DARK] ?: false,
            dohProvider = DohProvider.fromName(prefs[Keys.DOH_PROVIDER]),
            strictDoh = prefs[Keys.STRICT_DOH] ?: false,
            proxyMode = ProxyMode.fromName(prefs[Keys.PROXY_MODE]),
            customProxyScheme = prefs[Keys.CUSTOM_PROXY_SCHEME]?.takeIf { it == "http" || it == "socks5" } ?: "http",
            customProxyHost = prefs[Keys.CUSTOM_PROXY_HOST]?.takeIf { it.isNotBlank() } ?: "127.0.0.1",
            customProxyPort = (prefs[Keys.CUSTOM_PROXY_PORT] ?: 8080).coerceIn(1, 65535)
        )
    }

    suspend fun setGlobalAdBlock(enabled: Boolean) = update(Keys.AD_BLOCK, enabled)
    suspend fun setGlobalAntiAdblock(enabled: Boolean) = update(Keys.ANTI_ADBLOCK, enabled)
    suspend fun setGlobalPopupGuard(enabled: Boolean) = update(Keys.POPUP_GUARD, enabled)
    suspend fun setSearchEngine(engine: SearchEngine) = update(Keys.SEARCH_ENGINE, engine.name)
    suspend fun setNativeHomeScreen(enabled: Boolean) = update(Keys.NATIVE_HOME_SCREEN, enabled)
    suspend fun setMaxConcurrentDownloads(count: Int) = update(Keys.MAX_CONCURRENT, count.coerceIn(1, 3))
    suspend fun setThreadsPerDownload(count: Int) = update(Keys.THREADS_PER_DOWNLOAD, count.coerceIn(1, 8))
    suspend fun setWifiOnlyDownloads(enabled: Boolean) = update(Keys.WIFI_ONLY, enabled)
    suspend fun setBottomAddressBar(enabled: Boolean) = update(Keys.BOTTOM_BAR, enabled)
    suspend fun setForceDarkWeb(enabled: Boolean) = update(Keys.FORCE_DARK, enabled)
    suspend fun setDohProvider(provider: DohProvider) = update(Keys.DOH_PROVIDER, provider.name)
    suspend fun setStrictDoh(enabled: Boolean) = update(Keys.STRICT_DOH, enabled)
    suspend fun setProxyMode(mode: ProxyMode) = update(Keys.PROXY_MODE, mode.name)

    suspend fun setCustomProxy(scheme: String, host: String, port: Int) {
        context.dataStore.edit {
            it[Keys.CUSTOM_PROXY_SCHEME] = if (scheme == "socks5") "socks5" else "http"
            it[Keys.CUSTOM_PROXY_HOST] = host.trim()
            it[Keys.CUSTOM_PROXY_PORT] = port.coerceIn(1, 65535)
        }
    }

    private suspend fun <T> update(key: Preferences.Key<T>, value: T) {
        context.dataStore.edit { it[key] = value }
    }
}
