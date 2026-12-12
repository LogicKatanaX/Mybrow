package com.mybrow.app.network

import com.mybrow.app.data.BrowserPreferences
import com.mybrow.app.data.DohProvider
import com.mybrow.app.data.ProxyMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket

class NetworkManagerTest {

    @Test
    fun `parses ipv4, domain, and ipv6 host port targets`() {
        val hp1 = LocalDohProxyServer.parseHostPort("example.com:443", 443)
        assertEquals(LocalDohProxyServer.HostPort("example.com", 443), hp1)

        val hp2 = LocalDohProxyServer.parseHostPort("example.org", 80)
        assertEquals(LocalDohProxyServer.HostPort("example.org", 80), hp2)

        val hp3 = LocalDohProxyServer.parseHostPort("[2001:db8::1]:8443", 443)
        assertEquals(LocalDohProxyServer.HostPort("2001:db8::1", 8443), hp3)

        assertNull(LocalDohProxyServer.parseHostPort("", 443))
    }

    @Test
    fun `builds expected webview proxy rules for direct, doh, orbot, and custom modes`() {
        assertNull(
            NetworkManager.buildWebViewProxyRule(
                BrowserPreferences(proxyMode = ProxyMode.DIRECT, dohProvider = DohProvider.SYSTEM),
                localDohRelayPort = -1
            )
        )

        assertEquals(
            "http://127.0.0.1:45678",
            NetworkManager.buildWebViewProxyRule(
                BrowserPreferences(proxyMode = ProxyMode.DIRECT, dohProvider = DohProvider.CLOUDFLARE),
                localDohRelayPort = 45678
            )
        )

        assertEquals(
            "http://127.0.0.1:8118",
            NetworkManager.buildWebViewProxyRule(
                BrowserPreferences(proxyMode = ProxyMode.ORBOT),
                localDohRelayPort = -1
            )
        )

        assertEquals(
            "socks5://10.0.0.2:1080",
            NetworkManager.buildWebViewProxyRule(
                BrowserPreferences(
                    proxyMode = ProxyMode.CUSTOM,
                    customProxyScheme = "socks5",
                    customProxyHost = "10.0.0.2",
                    customProxyPort = 1080
                ),
                localDohRelayPort = -1
            )
        )
    }

    @Test
    fun `local doh proxy server tunnels CONNECT traffic end to end`() {
        val echoServer = ServerSocket(0, 1, InetAddress.getLoopbackAddress())
        val relay = LocalDohProxyServer { listOf(InetAddress.getLoopbackAddress()) }
        try {
            val echoThread = Thread {
                echoServer.accept().use { s ->
                    val inp = s.getInputStream()
                    val out = s.getOutputStream()
                    val buf = ByteArray(16)
                    val read = inp.read(buf)
                    if (read > 0) {
                        out.write(buf, 0, read)
                        out.flush()
                    }
                }
            }
            echoThread.start()

            val relayPort = relay.start()
            assertTrue(relayPort > 0)

            Socket(InetAddress.getLoopbackAddress(), relayPort).use { client ->
                client.soTimeout = 5000
                val out = client.getOutputStream()
                val inp = client.getInputStream()

                out.write("CONNECT mock.test:${echoServer.localPort} HTTP/1.1\r\nHost: mock.test:${echoServer.localPort}\r\n\r\n".toByteArray())
                out.flush()

                val respBuf = ByteArray(256)
                val headerRead = inp.read(respBuf)
                val headerStr = String(respBuf, 0, headerRead, Charsets.ISO_8859_1)
                assertTrue(headerStr.startsWith("HTTP/1.1 200"))

                out.write("PING".toByteArray())
                out.flush()

                val echoBuf = ByteArray(16)
                val echoRead = inp.read(echoBuf)
                assertEquals("PING", String(echoBuf, 0, echoRead))
            }
            echoThread.join(3000)
        } finally {
            relay.stop()
            runCatching { echoServer.close() }
        }
    }

    @Test
    fun `classifies 3-stage connection diagnostics accurately`() {
        val dnsFail = NetworkManager.classifyDiagnostic(
            host = "blocked.example",
            port = 443,
            dnsLabel = "Cloudflare (1.1.1.1)",
            resolvedIp = null,
            dnsError = "UnknownHostException",
            tcpError = null,
            tlsError = null
        )
        assertEquals(DiagnosticStageStatus.DNS_BLOCKED, dnsFail.status)

        val tcpFail = NetworkManager.classifyDiagnostic(
            host = "blocked.example",
            port = 443,
            dnsLabel = "Cloudflare (1.1.1.1)",
            resolvedIp = "104.21.1.1",
            dnsError = null,
            tcpError = "ConnectException",
            tlsError = null
        )
        assertEquals(DiagnosticStageStatus.TCP_UNREACHABLE, tcpFail.status)

        val sniReset = NetworkManager.classifyDiagnostic(
            host = "blocked.example",
            port = 443,
            dnsLabel = "Cloudflare (1.1.1.1)",
            resolvedIp = "104.21.1.1",
            dnsError = null,
            tcpError = null,
            tlsError = "Connection reset"
        )
        assertEquals(DiagnosticStageStatus.SNI_TLS_RESET, sniReset.status)
        assertTrue(sniReset.dnsOk && sniReset.tcpOk && !sniReset.tlsOk)

        val ok = NetworkManager.classifyDiagnostic(
            host = "ok.example",
            port = 443,
            dnsLabel = "Cloudflare (1.1.1.1)",
            resolvedIp = "93.184.216.34",
            dnsError = null,
            tcpError = null,
            tlsError = null
        )
        assertEquals(DiagnosticStageStatus.OK, ok.status)
        assertTrue(ok.dnsOk && ok.tcpOk && ok.tlsOk)
    }
}
