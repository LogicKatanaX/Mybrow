package com.mybrow.app.network

import android.content.Context
import android.content.Intent
import android.net.VpnService
import com.wireguard.android.backend.GoBackend
import com.wireguard.android.backend.Tunnel
import com.wireguard.config.Config
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import java.io.BufferedReader
import java.io.File
import java.io.StringReader

enum class VpnStatus {
    DISCONNECTED,
    CONNECTING,
    CONNECTED,
    ERROR
}

data class WgConfigSummary(
    val endpoint: String,
    val dns: String,
    val allowedIps: String
)

/**
 * Manages an in-app WireGuard VpnService tunnel using the user's imported .conf profile.
 * Requires explicit OS VpnService consent via VpnService.prepare(context).
 */
class BuiltInVpnManager(private val context: Context) {

    private val configFile = File(context.filesDir, "mybrow_wg.conf")
    private val backend: GoBackend by lazy { GoBackend(context.applicationContext) }

    private val _status = MutableStateFlow(VpnStatus.DISCONNECTED)
    val status: StateFlow<VpnStatus> = _status

    private val _hasSavedConfig = MutableStateFlow(configFile.exists())
    val hasSavedConfig: StateFlow<Boolean> = _hasSavedConfig

    private val _configSummary = MutableStateFlow<WgConfigSummary?>(null)
    val configSummary: StateFlow<WgConfigSummary?> = _configSummary

    private val _lastError = MutableStateFlow<String?>(null)
    val lastError: StateFlow<String?> = _lastError

    private val tunnel = object : Tunnel {
        override fun getName(): String = "mybrow_vpn"
        override fun onStateChange(newState: Tunnel.State) {
            _status.value = when (newState) {
                Tunnel.State.UP -> VpnStatus.CONNECTED
                Tunnel.State.DOWN -> VpnStatus.DISCONNECTED
                Tunnel.State.TOGGLE -> _status.value
            }
        }
    }

    init {
        if (configFile.exists()) {
            runCatching {
                _configSummary.value = parseConfigSummary(configFile.readText())
            }
        }
    }

    fun prepareVpnIntent(): Intent? = VpnService.prepare(context)

    fun saveConfig(rawText: String): Result<WgConfigSummary> = runCatching {
        val trimmed = rawText.trim()
        require(trimmed.isNotEmpty()) { "Config cannot be empty" }
        // Validate strictly with WireGuard's official parser
        Config.parse(BufferedReader(StringReader(trimmed)))
        val summary = parseConfigSummary(trimmed)
        configFile.writeText(trimmed)
        _hasSavedConfig.value = true
        _configSummary.value = summary
        _lastError.value = null
        summary
    }.onFailure { err ->
        _lastError.value = err.message ?: "Invalid WireGuard config"
    }

    fun getSavedConfigText(): String? = if (configFile.exists()) configFile.readText() else null

    suspend fun clearConfig() {
        disconnect()
        runCatching { configFile.delete() }
        _hasSavedConfig.value = false
        _configSummary.value = null
        _lastError.value = null
    }

    suspend fun connect(): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            if (!configFile.exists()) error("No WireGuard .conf imported yet")
            _status.value = VpnStatus.CONNECTING
            _lastError.value = null
            val wgConfig = Config.parse(BufferedReader(StringReader(configFile.readText())))
            val finalState = backend.setState(tunnel, Tunnel.State.UP, wgConfig)
            _status.value = if (finalState == Tunnel.State.UP) VpnStatus.CONNECTED else VpnStatus.DISCONNECTED
        }.onFailure { err ->
            _status.value = VpnStatus.ERROR
            _lastError.value = err.message ?: "VPN connection failed"
        }
    }

    suspend fun disconnect() = withContext(Dispatchers.IO) {
        runCatching {
            backend.setState(tunnel, Tunnel.State.DOWN, null)
        }
        _status.value = VpnStatus.DISCONNECTED
    }

    companion object {
        /**
         * Pure-Kotlin helper extracting non-secret endpoint/DNS/AllowedIPs summary fields
         * (never extracts or exposes PrivateKey).
         */
        fun parseConfigSummary(confText: String): WgConfigSummary {
            var endpoint = "Configured peer"
            var dns = "Tunnel default"
            var allowedIps = "0.0.0.0/0"
            confText.lineSequence().forEach { raw ->
                val line = raw.substringBefore('#').trim()
                val eq = line.indexOf('=')
                if (eq > 0) {
                    val key = line.substring(0, eq).trim().lowercase()
                    val value = line.substring(eq + 1).trim()
                    when (key) {
                        "endpoint" -> if (value.isNotEmpty()) endpoint = value
                        "dns" -> if (value.isNotEmpty()) dns = value
                        "allowedips" -> if (value.isNotEmpty()) allowedIps = value
                    }
                }
            }
            return WgConfigSummary(endpoint = endpoint, dns = dns, allowedIps = allowedIps)
        }
    }
}
