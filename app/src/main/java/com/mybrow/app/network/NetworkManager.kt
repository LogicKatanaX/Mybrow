package com.mybrow.app.network

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.Log
import androidx.webkit.ProxyConfig
import androidx.webkit.ProxyController
import androidx.webkit.WebViewFeature
import com.mybrow.app.data.BrowserPreferences
import com.mybrow.app.data.DohProvider
import com.mybrow.app.data.ProxyMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import okhttp3.Dns
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.dnsoverhttps.DnsOverHttps
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.ProxySelector
import java.net.Socket
import java.net.SocketAddress
import java.net.URI
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executor
import java.util.concurrent.TimeUnit
import javax.net.ssl.SNIHostName
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory

enum class DiagnosticStageStatus {
    OK,
    DNS_BLOCKED,
    TCP_UNREACHABLE,
    SNI_TLS_RESET,
    UNKNOWN_ERROR
}

data class ConnectionDiagnostic(
    val host: String,
    val port: Int,
    val dnsLabel: String,
    val resolvedIp: String?,
    val dnsOk: Boolean,
    val tcpOk: Boolean,
    val tlsOk: Boolean,
    val status: DiagnosticStageStatus,
    val summary: String
)

/**
 * Coordinates encrypted DNS-over-HTTPS (DoH), user-configured Proxy / Orbot routing,
 * 3-stage connection diagnostics, and VPN/tunnel app launchers.
 */
class NetworkManager(private val context: Context) {

    @Volatile
    private var currentPrefs = BrowserPreferences()

    private val bootstrapClient = OkHttpClient.Builder()
        .dns(Dns.SYSTEM)
        .proxy(Proxy.NO_PROXY)
        .connectTimeout(6, TimeUnit.SECONDS)
        .readTimeout(6, TimeUnit.SECONDS)
        .build()

    private val dohClients = ConcurrentHashMap<DohProvider, Dns>()

    private val localDohServer = LocalDohProxyServer { host ->
        okHttpDns.lookup(host)
    }

    private val mainHandler = Handler(Looper.getMainLooper())
    private val mainExecutor = Executor { runnable ->
        mainHandler.post(runnable)
    }

    @Volatile
    private var webViewReady: Boolean = false

    @Volatile
    private var pendingProxyRule: String? = null

    private val _lastDohError = MutableStateFlow<String?>(null)
    val lastDohError: StateFlow<String?> = _lastDohError

    fun markWebViewReady() {
        if (!webViewReady) {
            webViewReady = true
            applyWebViewProxyRule(pendingProxyRule, null)
        }
    }

    val okHttpDns: Dns = object : Dns {
        override fun lookup(hostname: String): List<InetAddress> {
            val provider = currentPrefs.dohProvider
            if (provider == DohProvider.SYSTEM ||
                hostname.equals("localhost", ignoreCase = true) ||
                hostname == "127.0.0.1" ||
                !hostname.contains('.')
            ) {
                return Dns.SYSTEM.lookup(hostname)
            }
            val doh = getOrCreateDoh(provider) ?: return Dns.SYSTEM.lookup(hostname)
            return try {
                val res = doh.lookup(hostname)
                _lastDohError.value = null
                Log.d("MybrowNet", "DoH(${provider.name}) $hostname -> ${res.joinToString { it.hostAddress ?: "" }}")
                res
            } catch (e: IOException) {
                val msg = "${provider.label} failed for $hostname: ${e.message ?: "error"}"
                _lastDohError.value = msg
                Log.w("MybrowNet", msg)
                if (currentPrefs.strictDoh) {
                    throw e
                }
                Dns.SYSTEM.lookup(hostname)
            }
        }
    }

    val okHttpProxySelector: ProxySelector = object : ProxySelector() {
        override fun select(uri: URI?): List<Proxy> {
            val host = uri?.host.orEmpty()
            if (host == "127.0.0.1" || host.equals("localhost", ignoreCase = true)) {
                return listOf(Proxy.NO_PROXY)
            }
            val prefs = currentPrefs
            return when (prefs.proxyMode) {
                ProxyMode.DIRECT -> listOf(Proxy.NO_PROXY)
                ProxyMode.ORBOT -> listOf(Proxy(Proxy.Type.HTTP, InetSocketAddress("127.0.0.1", ORBOT_HTTP_PORT)))
                ProxyMode.CUSTOM -> {
                    val type = if (prefs.customProxyScheme == "socks5") Proxy.Type.SOCKS else Proxy.Type.HTTP
                    if (prefs.customProxyHost.isBlank()) listOf(Proxy.NO_PROXY)
                    else listOf(Proxy(type, InetSocketAddress(prefs.customProxyHost, prefs.customProxyPort)))
                }
            }
        }

        override fun connectFailed(uri: URI?, sa: SocketAddress?, ioe: IOException?) {}
    }

    fun applyPreferences(prefs: BrowserPreferences, onApplied: (() -> Unit)? = null) {
        currentPrefs = prefs
        val needsLocalDohRelay = prefs.proxyMode == ProxyMode.DIRECT && prefs.dohProvider != DohProvider.SYSTEM
        val relayPort = if (needsLocalDohRelay) localDohServer.start() else -1

        val rule = buildWebViewProxyRule(prefs, relayPort)
        pendingProxyRule = rule
        val afterProxyApplied: () -> Unit = {
            if (!needsLocalDohRelay) {
                localDohServer.stop()
            }
            onApplied?.invoke()
        }
        if (webViewReady) {
            applyWebViewProxyRule(rule, afterProxyApplied)
        } else {
            afterProxyApplied()
        }
    }

    private fun applyWebViewProxyRule(proxyRule: String?, onApplied: (() -> Unit)?) {
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.PROXY_OVERRIDE)) {
            Log.w("MybrowNet", "PROXY_OVERRIDE not supported on this WebView")
            onApplied?.invoke()
            return
        }
        val runBlock = Runnable {
            Log.d("MybrowNet", "Applying WebView proxyRule=$proxyRule")
            if (proxyRule == null) {
                runCatching {
                    ProxyController.getInstance().clearProxyOverride(mainExecutor) { onApplied?.invoke() }
                }.onFailure {
                    Log.e("MybrowNet", "clearProxyOverride failed: ${it.message}")
                    onApplied?.invoke()
                }
            } else {
                val config = ProxyConfig.Builder()
                    .addProxyRule(proxyRule)
                    .build()
                runCatching {
                    ProxyController.getInstance().setProxyOverride(config, mainExecutor) {
                        Log.d("MybrowNet", "setProxyOverride active for $proxyRule")
                        onApplied?.invoke()
                    }
                }.onFailure {
                    Log.e("MybrowNet", "setProxyOverride failed: ${it.message}")
                    onApplied?.invoke()
                }
            }
        }
        if (Looper.myLooper() == Looper.getMainLooper()) {
            runBlock.run()
        } else {
            mainHandler.post(runBlock)
        }
    }

    /**
     * Runs a 3-stage network diagnostic (DNS -> TCP connect -> TLS ClientHello with SNI)
     * to pinpoint whether ERR_CONNECTION_RESET comes from DNS filtering or ISP TLS SNI DPI.
     */
    suspend fun diagnoseConnection(url: String): ConnectionDiagnostic = withContext(Dispatchers.IO) {
        val uri = runCatching { URI(url) }.getOrNull()
        val host = uri?.host.orEmpty()
        val isHttps = url.startsWith("https://", ignoreCase = true) || (uri?.port ?: -1) == 443
        val port = when {
            uri != null && uri.port > 0 -> uri.port
            isHttps -> 443
            else -> 80
        }
        val provider = currentPrefs.dohProvider
        if (host.isBlank()) {
            return@withContext classifyDiagnostic(
                host = url,
                port = port,
                dnsLabel = provider.label,
                resolvedIp = null,
                dnsError = "Invalid URL",
                tcpError = null,
                tlsError = null
            )
        }

        // Stage 1: DNS resolution without silent fallback
        var resolvedAddress: InetAddress? = null
        var dnsError: String? = null
        try {
            val dns = if (provider != DohProvider.SYSTEM) getOrCreateDoh(provider) ?: Dns.SYSTEM else Dns.SYSTEM
            val list = dns.lookup(host)
            resolvedAddress = list.firstOrNull()
            if (resolvedAddress == null) dnsError = "No IP returned"
        } catch (t: Throwable) {
            dnsError = t.message ?: t.javaClass.simpleName
        }

        if (resolvedAddress == null) {
            return@withContext classifyDiagnostic(
                host = host,
                port = port,
                dnsLabel = provider.label,
                resolvedIp = null,
                dnsError = dnsError ?: "DNS lookup failed",
                tcpError = null,
                tlsError = null
            )
        }

        val resolvedIp = resolvedAddress.hostAddress

        // Stage 2: Raw TCP Connect
        var tcpError: String? = null
        val tcpSocket = Socket()
        try {
            tcpSocket.connect(InetSocketAddress(resolvedAddress, port), 5000)
        } catch (t: Throwable) {
            tcpError = t.message ?: t.javaClass.simpleName
        } finally {
            runCatching { tcpSocket.close() }
        }

        if (tcpError != null) {
            return@withContext classifyDiagnostic(
                host = host,
                port = port,
                dnsLabel = provider.label,
                resolvedIp = resolvedIp,
                dnsError = null,
                tcpError = tcpError,
                tlsError = null
            )
        }

        // Stage 3: TLS ClientHello with SNI
        if (!isHttps) {
            return@withContext classifyDiagnostic(host, port, provider.label, resolvedIp, null, null, null)
        }

        var tlsError: String? = null
        var sslSocket: SSLSocket? = null
        try {
            val factory = SSLSocketFactory.getDefault() as SSLSocketFactory
            val raw = Socket()
            raw.connect(InetSocketAddress(resolvedAddress, port), 5000)
            raw.soTimeout = 5000
            sslSocket = factory.createSocket(raw, host, port, true) as SSLSocket
            val params = sslSocket.sslParameters
            params.serverNames = listOf(SNIHostName(host))
            sslSocket.sslParameters = params
            sslSocket.startHandshake()
        } catch (t: Throwable) {
            tlsError = t.message ?: t.javaClass.simpleName
        } finally {
            runCatching { sslSocket?.close() }
        }

        classifyDiagnostic(
            host = host,
            port = port,
            dnsLabel = provider.label,
            resolvedIp = resolvedIp,
            dnsError = null,
            tcpError = null,
            tlsError = tlsError
        )
    }

    suspend fun testProxyReachable(host: String, port: Int): Result<Long> = withContext(Dispatchers.IO) {
        runCatching {
            val start = System.currentTimeMillis()
            Socket().use { sock ->
                sock.connect(InetSocketAddress(host.trim(), port.coerceIn(1, 65535)), 3000)
            }
            (System.currentTimeMillis() - start).coerceAtLeast(1L)
        }
    }

    private fun getOrCreateDoh(provider: DohProvider): Dns? {
        val urlStr = provider.dohUrl ?: return null
        return dohClients.getOrPut(provider) {
            val bootstrap = provider.bootstrapIps.mapNotNull { ip ->
                runCatching { InetAddress.getByName(ip) }.getOrNull()
            }
            DnsOverHttps.Builder()
                .client(bootstrapClient)
                .url(urlStr.toHttpUrl())
                .bootstrapDnsHosts(bootstrap)
                .includeIPv6(false)
                .build()
        }
    }

    fun isOrbotInstalled(): Boolean = isPackageInstalled(ORBOT_PACKAGE)
    fun isWarpInstalled(): Boolean = isPackageInstalled(WARP_PACKAGE)

    fun launchOrbotApp(): Boolean = launchAppPackage(ORBOT_PACKAGE)
    fun launchWarpApp(): Boolean = launchAppPackage(WARP_PACKAGE)

    fun openAndroidVpnSettings() {
        val vpnIntent = Intent(Settings.ACTION_VPN_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val launched = runCatching { context.startActivity(vpnIntent); true }.getOrDefault(false)
        if (!launched) {
            openAndroidNetworkSettings()
        }
    }

    fun openAndroidNetworkSettings() {
        val intent = Intent(Settings.ACTION_WIRELESS_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { context.startActivity(intent) }
    }

    private fun isPackageInstalled(pkg: String): Boolean {
        return runCatching {
            context.packageManager.getPackageInfo(pkg, 0)
            true
        }.getOrDefault(false)
    }

    private fun launchAppPackage(pkg: String): Boolean {
        val launchIntent = context.packageManager.getLaunchIntentForPackage(pkg) ?: return false
        launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(launchIntent)
        return true
    }

    fun shutdown() {
        localDohServer.stop()
    }

    companion object {
        const val ORBOT_PACKAGE = "org.torproject.android"
        const val WARP_PACKAGE = "com.cloudflare.onedotonedotonedotone"
        const val ORBOT_HTTP_PORT = 8118

        fun buildWebViewProxyRule(prefs: BrowserPreferences, localDohRelayPort: Int): String? {
            return when (prefs.proxyMode) {
                ProxyMode.ORBOT -> "http://127.0.0.1:$ORBOT_HTTP_PORT"
                ProxyMode.CUSTOM -> {
                    val host = prefs.customProxyHost.trim()
                    if (host.isEmpty()) return null
                    val scheme = if (prefs.customProxyScheme == "socks5") "socks5" else "http"
                    "$scheme://$host:${prefs.customProxyPort.coerceIn(1, 65535)}"
                }
                ProxyMode.DIRECT -> {
                    if (prefs.dohProvider != DohProvider.SYSTEM && localDohRelayPort > 0) {
                        "http://127.0.0.1:$localDohRelayPort"
                    } else {
                        null
                    }
                }
            }
        }

        fun classifyDiagnostic(
            host: String,
            port: Int,
            dnsLabel: String,
            resolvedIp: String?,
            dnsError: String?,
            tcpError: String?,
            tlsError: String?
        ): ConnectionDiagnostic {
            return when {
                dnsError != null -> ConnectionDiagnostic(
                    host = host,
                    port = port,
                    dnsLabel = dnsLabel,
                    resolvedIp = null,
                    dnsOk = false,
                    tcpOk = false,
                    tlsOk = false,
                    status = DiagnosticStageStatus.DNS_BLOCKED,
                    summary = "DNS failed ($dnsLabel): $dnsError. Try another DoH provider or VPN/Orbot."
                )
                tcpError != null -> ConnectionDiagnostic(
                    host = host,
                    port = port,
                    dnsLabel = dnsLabel,
                    resolvedIp = resolvedIp,
                    dnsOk = true,
                    tcpOk = false,
                    tlsOk = false,
                    status = DiagnosticStageStatus.TCP_UNREACHABLE,
                    summary = "IP $resolvedIp unreachable on :$port ($tcpError). Destination IP may be blocked—use VPN, Orbot, or Proxy."
                )
                tlsError != null -> {
                    val lower = tlsError.lowercase()
                    val isReset = lower.contains("reset") || lower.contains("eof") || lower.contains("closed") || lower.contains("handshake")
                    ConnectionDiagnostic(
                        host = host,
                        port = port,
                        dnsLabel = dnsLabel,
                        resolvedIp = resolvedIp,
                        dnsOk = true,
                        tcpOk = true,
                        tlsOk = false,
                        status = if (isReset) DiagnosticStageStatus.SNI_TLS_RESET else DiagnosticStageStatus.UNKNOWN_ERROR,
                        summary = if (isReset) {
                            "DNS & TCP to $resolvedIp succeeded, but TLS SNI handshake was reset by network/ISP DPI. A VPN (1.1.1.1 WARP), Orbot, or Proxy is required."
                        } else {
                            "TLS failed ($tlsError)"
                        }
                    )
                }
                else -> ConnectionDiagnostic(
                    host = host,
                    port = port,
                    dnsLabel = dnsLabel,
                    resolvedIp = resolvedIp,
                    dnsOk = true,
                    tcpOk = true,
                    tlsOk = true,
                    status = DiagnosticStageStatus.OK,
                    summary = "DNS ($resolvedIp), TCP :$port, and TLS SNI all succeeded."
                )
            }
        }
    }
}
