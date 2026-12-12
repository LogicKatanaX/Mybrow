package com.mybrow.app.network

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URI

/**
 * Lightweight localhost-only HTTP/CONNECT relay so Android System WebView can resolve
 * domain names over encrypted DNS-over-HTTPS (DoH) without MITM or external VPN apps.
 */
class LocalDohProxyServer(
    private val dnsLookup: (String) -> List<InetAddress>
) {
    data class HostPort(val host: String, val port: Int)

    private var scope: CoroutineScope? = null
    private var serverSocket: ServerSocket? = null
    private var acceptJob: Job? = null

    @Volatile
    var port: Int = -1
        private set

    @Synchronized
    fun start(): Int {
        if (serverSocket != null && serverSocket?.isClosed == false && port > 0) {
            return port
        }
        stop()
        val ipv4Loopback = InetAddress.getByAddress(byteArrayOf(127, 0, 0, 1))
        val ss = ServerSocket(0, 64, ipv4Loopback)
        serverSocket = ss
        port = ss.localPort
        val newScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        scope = newScope
        acceptJob = newScope.launch {
            while (isActive && !ss.isClosed) {
                val client = runCatching { ss.accept() }.getOrNull() ?: break
                newScope.launch {
                    handleClient(client)
                }
            }
        }
        return port
    }

    @Synchronized
    fun stop() {
        port = -1
        runCatching { acceptJob?.cancel() }
        runCatching { serverSocket?.close() }
        runCatching { scope?.cancel() }
        acceptJob = null
        serverSocket = null
        scope = null
    }

    private suspend fun handleClient(client: Socket) {
        var upstream: Socket? = null
        try {
            client.tcpNoDelay = true
            client.soTimeout = 30_000
            val inp = client.getInputStream()
            val out = client.getOutputStream()

            val headerResult = readHttpHeaders(inp) ?: return
            val headerText = headerResult.headerBytes.toString(Charsets.ISO_8859_1)
            val lines = headerText.split("\r\n")
            val requestLine = lines.firstOrNull()?.trim() ?: return
            val parts = requestLine.split(' ')
            if (parts.size < 3) return

            val method = parts[0].uppercase()
            val target = parts[1]
            val version = parts[2]

            if (method == "CONNECT") {
                val hp = parseHostPort(target, defaultPort = 443) ?: run {
                    sendBadGateway(out, "Invalid CONNECT target")
                    return
                }
                upstream = connectResolved(hp.host, hp.port) ?: run {
                    sendBadGateway(out, "DNS/Connect failed for ${hp.host}")
                    return
                }
                out.write("HTTP/1.1 200 Connection Established\r\n\r\n".toByteArray(Charsets.ISO_8859_1))
                out.flush()

                // Disable read timeout once the tunnel is established so idle HTTP/2 streams stay open
                client.soTimeout = 0
                upstream.soTimeout = 0

                if (headerResult.leftover.isNotEmpty()) {
                    upstream.getOutputStream().write(headerResult.leftover)
                    upstream.getOutputStream().flush()
                }
                tunnelBidirectional(client, upstream)
            } else {
                val uri = runCatching { URI(target) }.getOrNull()
                val host = uri?.host ?: findHeaderHost(lines) ?: run {
                    sendBadGateway(out, "Missing host")
                    return
                }
                val port = if (uri != null && uri.port > 0) uri.port else 80
                upstream = connectResolved(host, port) ?: run {
                    sendBadGateway(out, "DNS/Connect failed for $host")
                    return
                }

                val path = buildString {
                    val rawPath = uri?.rawPath?.takeIf { it.isNotEmpty() } ?: "/"
                    append(rawPath)
                    uri?.rawQuery?.let { append('?').append(it) }
                }

                val rebuiltHeaders = buildString {
                    append("$method $path $version\r\n")
                    for (i in 1 until lines.size) {
                        val line = lines[i]
                        if (line.isBlank()) continue
                        if (line.startsWith("Proxy-Connection:", ignoreCase = true)) continue
                        append(line).append("\r\n")
                    }
                    append("\r\n")
                }

                val upOut = upstream.getOutputStream()
                upOut.write(rebuiltHeaders.toByteArray(Charsets.ISO_8859_1))
                if (headerResult.leftover.isNotEmpty()) {
                    upOut.write(headerResult.leftover)
                }
                upOut.flush()
                client.soTimeout = 0
                upstream.soTimeout = 0
                tunnelBidirectional(client, upstream)
            }
        } catch (_: Throwable) {
            // Connection closed or reset cleanly
        } finally {
            runCatching { upstream?.close() }
            runCatching { client.close() }
        }
    }

    private fun connectResolved(host: String, port: Int): Socket? {
        val addresses = runCatching { dnsLookup(host) }.getOrNull().orEmpty()
        for (addr in addresses) {
            val sock = Socket()
            val connected = runCatching {
                sock.tcpNoDelay = true
                sock.connect(InetSocketAddress(addr, port), 10_000)
                sock.soTimeout = 0
                true
            }.getOrDefault(false)
            if (connected) return sock
            runCatching { sock.close() }
        }
        return null
    }

    private suspend fun tunnelBidirectional(a: Socket, b: Socket) {
        val aIn = a.getInputStream()
        val aOut = a.getOutputStream()
        val bIn = b.getInputStream()
        val bOut = b.getOutputStream()

        kotlinx.coroutines.coroutineScope {
            val job1 = launch(Dispatchers.IO) { copyUntilEof(aIn, bOut) }
            val job2 = launch(Dispatchers.IO) { copyUntilEof(bIn, aOut) }
            job1.join()
            runCatching { b.shutdownOutput() }
            job2.join()
            runCatching { a.shutdownOutput() }
        }
    }

    private fun copyUntilEof(inp: InputStream, out: OutputStream) {
        val buf = ByteArray(16 * 1024)
        try {
            while (true) {
                val read = inp.read(buf)
                if (read == -1) break
                out.write(buf, 0, read)
                out.flush()
            }
        } catch (_: Throwable) {
            // Peer closed
        }
    }

    private class HeaderReadResult(val headerBytes: ByteArray, val leftover: ByteArray)

    private fun readHttpHeaders(inp: InputStream): HeaderReadResult? {
        val baos = ByteArrayOutputStream(1024)
        val buf = ByteArray(2048)
        var endIdx = -1
        while (baos.size() < 32 * 1024) {
            val read = inp.read(buf)
            if (read == -1) break
            baos.write(buf, 0, read)
            val arr = baos.toByteArray()
            endIdx = findHeaderEnd(arr)
            if (endIdx >= 0) {
                val headerPart = arr.copyOfRange(0, endIdx)
                val leftover = if (endIdx < arr.size) arr.copyOfRange(endIdx, arr.size) else ByteArray(0)
                return HeaderReadResult(headerPart, leftover)
            }
        }
        return null
    }

    private fun findHeaderEnd(bytes: ByteArray): Int {
        for (i in 0 until bytes.size - 3) {
            if (bytes[i] == '\r'.code.toByte() &&
                bytes[i + 1] == '\n'.code.toByte() &&
                bytes[i + 2] == '\r'.code.toByte() &&
                bytes[i + 3] == '\n'.code.toByte()
            ) {
                return i + 4
            }
        }
        return -1
    }

    private fun findHeaderHost(lines: List<String>): String? {
        val hostLine = lines.firstOrNull { it.startsWith("Host:", ignoreCase = true) } ?: return null
        return hostLine.substringAfter(':').trim().substringBefore(':')
    }

    private fun sendBadGateway(out: OutputStream, msg: String) {
        runCatching {
            val resp = "HTTP/1.1 502 Bad Gateway\r\nContent-Length: ${msg.length}\r\nConnection: close\r\n\r\n$msg"
            out.write(resp.toByteArray(Charsets.ISO_8859_1))
            out.flush()
        }
    }

    companion object {
        fun parseHostPort(target: String, defaultPort: Int): HostPort? {
            val clean = target.trim()
            if (clean.isEmpty()) return null
            if (clean.startsWith("[")) {
                val close = clean.indexOf(']')
                if (close <= 1) return null
                val host = clean.substring(1, close)
                val port = if (close + 1 < clean.length && clean[close + 1] == ':') {
                    clean.substring(close + 2).toIntOrNull() ?: return null
                } else {
                    defaultPort
                }
                return HostPort(host, port)
            }
            val colonIdx = clean.lastIndexOf(':')
            return if (colonIdx > 0) {
                val host = clean.substring(0, colonIdx)
                val port = clean.substring(colonIdx + 1).toIntOrNull() ?: return null
                HostPort(host, port)
            } else {
                HostPort(clean, defaultPort)
            }
        }
    }
}
