package com.volam.cloneandroid.core

import com.volam.cloneandroid.data.ProxyGroup
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URI
import java.util.Base64
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory

data class ProxyTestResult(
    val ok: Boolean,
    val protocol: String,
    val exitIp: String,
    val colo: String,
    val hostDirectIp: String,
    val distinctFromHost: Boolean,
    val latencyMs: Long
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("ok", ok)
        put("protocol", protocol)
        put("exitIp", exitIp)
        put("colo", colo)
        put("hostDirectIp", hostDirectIp)
        put("distinctFromHost", distinctFromHost)
        put("latencyMs", latencyMs)
    }
}

/**
 * Maintains zero-auth local loopback SOCKS5 servers (127.0.0.1:<port>) so Android WebView
 * ProxyController can use authenticated upstream SOCKS5 (RFC 1929) seamlessly across processes.
 */
class Socks5BridgeManager {

    private class BridgeEntry(
        val sig: String,
        val server: ServerSocket,
        val localPort: Int,
        val remoteHost: String,
        val remotePort: Int,
        val username: String,
        val password: String
    ) {
        val active = AtomicBoolean(true)
        @Volatile var lastError: String = ""
        @Volatile var lastErrorAt: Long = 0L
        @Volatile var failCount: Int = 0
        @Volatile var connectCount: Int = 0
    }

    private val bridges = ConcurrentHashMap<String, BridgeEntry>()
    private val activeTunnels: MutableSet<Socket> = Collections.newSetFromMap(ConcurrentHashMap<Socket, Boolean>())
    private val ioPool = Executors.newCachedThreadPool { r ->
        Thread(r, "Socks5BridgeIO").apply { isDaemon = true }
    }

    fun isAuthenticatedSocks5(group: ProxyGroup?): Boolean {
        val raw = group?.proxyUrl?.trim() ?: ""
        return raw.startsWith("socks5://", ignoreCase = true) &&
            (group?.username?.isNotEmpty() == true || group?.password?.isNotEmpty() == true)
    }

    private fun buildSig(g: ProxyGroup): String =
        "${g.proxyUrl.trim()}|${g.username}|${g.password}"

    fun ensureBridge(group: ProxyGroup): String {
        if (!isAuthenticatedSocks5(group)) {
            closeOne(group.id)
            return group.proxyUrl.trim()
        }
        val sig = buildSig(group)
        val existing = bridges[group.id]
        if (existing != null && existing.sig == sig && !existing.server.isClosed) {
            return "socks5://127.0.0.1:${existing.localPort}"
        }
        closeOne(group.id)

        val uri = URI(group.proxyUrl.trim())
        val remoteHost = uri.host ?: throw IllegalArgumentException("Proxy thiếu host")
        val remotePort = if (uri.port > 0) uri.port else 1080
        val server = ServerSocket(0, 64, InetAddress.getByName("127.0.0.1"))
        val localPort = server.localPort
        val entry = BridgeEntry(
            sig = sig,
            server = server,
            localPort = localPort,
            remoteHost = remoteHost,
            remotePort = remotePort,
            username = group.username,
            password = group.password
        )
        bridges[group.id] = entry

        ioPool.execute {
            while (entry.active.get() && !server.isClosed) {
                try {
                    val clientSock = server.accept()
                    ioPool.execute { handleClientSocket(clientSock, entry) }
                } catch (_: Throwable) {
                    if (!entry.active.get() || server.isClosed) break
                }
            }
        }
        return "socks5://127.0.0.1:$localPort"
    }

    fun getEffectiveProxyGroup(group: ProxyGroup): ProxyGroup {
        if (!isAuthenticatedSocks5(group)) return group
        val b = bridges[group.id] ?: return group
        if (b.server.isClosed) return group
        val recentErr = if (b.lastError.isNotEmpty() && (System.currentTimeMillis() - b.lastErrorAt) < 120_000L) {
            b.lastError
        } else ""
        return group.copy(
            proxyUrl = "socks5://127.0.0.1:${b.localPort}",
            username = "",
            password = "",
            socksBridged = true,
            lastError = recentErr.ifBlank { group.lastError }
        )
    }

    fun syncAll(proxyGroups: List<ProxyGroup>) {
        val validIds = HashSet<String>()
        for (g in proxyGroups) {
            if (isAuthenticatedSocks5(g)) {
                validIds.add(g.id)
                try {
                    ensureBridge(g)
                } catch (_: Throwable) {}
            }
        }
        for (gid in bridges.keys.toList()) {
            if (!validIds.contains(gid)) closeOne(gid)
        }
    }

    fun closeOne(groupId: String?) {
        if (groupId.isNullOrBlank()) return
        val b = bridges.remove(groupId) ?: return
        b.active.set(false)
        try { b.server.close() } catch (_: Throwable) {}
    }

    fun stopAll() {
        for (gid in bridges.keys.toList()) {
            closeOne(gid)
        }
        resetActiveTunnels()
    }

    /**
     * Closes all currently open SOCKS5 tunnel sockets so half-open connections fail fast
     * after a WiFi/5G handoff instead of hanging until TCP timeout.
     */
    fun resetActiveTunnels() {
        val snapshot = activeTunnels.toList()
        activeTunnels.clear()
        for (s in snapshot) {
            closeQuiet(s)
        }
    }

    /**
     * Lightweight fail-closed TCP reachability probe (never logs raw host/port).
     */
    fun probeTcpReachable(host: String, port: Int, timeoutMs: Int = 3500): Boolean {
        if (host.isBlank() || port !in 1..65535) return false
        val sock = Socket()
        return try {
            sock.connect(InetSocketAddress(host, port), timeoutMs)
            true
        } catch (_: Throwable) {
            false
        } finally {
            closeQuiet(sock)
        }
    }

    private fun handleClientSocket(clientSock: Socket, entry: BridgeEntry) {
        var upstream: Socket? = null
        try {
            clientSock.tcpNoDelay = true
            clientSock.keepAlive = true
            clientSock.soTimeout = 15_000
            activeTunnels.add(clientSock)
            val cIn = BufferedInputStream(clientSock.getInputStream())
            val cOut = clientSock.getOutputStream()

            // 1. Client SOCKS5 greeting
            val ver = cIn.read()
            val nMethods = cIn.read()
            if (ver != 0x05 || nMethods <= 0) return
            val methods = ByteArray(nMethods)
            if (!readFully(cIn, methods)) return
            cOut.write(byteArrayOf(0x05, 0x00))
            cOut.flush()

            // 2. Client SOCKS5 CONNECT request
            val reqHead = ByteArray(4)
            if (!readFully(cIn, reqHead)) return
            if (reqHead[0].toInt() != 0x05 || reqHead[1].toInt() != 0x01) {
                sendSocksError(cOut, 0x07)
                return
            }
            val atyp = reqHead[3].toInt() and 0xFF
            val addrBytes: ByteArray = when (atyp) {
                0x01 -> ByteArray(4).also { if (!readFully(cIn, it)) return }
                0x04 -> ByteArray(16).also { if (!readFully(cIn, it)) return }
                0x03 -> {
                    val len = cIn.read()
                    if (len < 0) return
                    val dom = ByteArray(len)
                    if (!readFully(cIn, dom)) return
                    byteArrayOf(len.toByte()) + dom
                }
                else -> {
                    sendSocksError(cOut, 0x08)
                    return
                }
            }
            val portBytes = ByteArray(2)
            if (!readFully(cIn, portBytes)) return
            val connectPacket = reqHead + addrBytes + portBytes

            // 3. Connect upstream & keep 15s timeout across greeting + auth + CONNECT reply
            upstream = Socket()
            upstream.tcpNoDelay = true
            upstream.keepAlive = true
            upstream.soTimeout = 15_000
            activeTunnels.add(upstream)
            upstream.connect(InetSocketAddress(entry.remoteHost, entry.remotePort), 15_000)
            val uIn = BufferedInputStream(upstream.getInputStream())
            val uOut = upstream.getOutputStream()

            uOut.write(byteArrayOf(0x05, 0x02, 0x00, 0x02))
            uOut.flush()
            val greetReply = ByteArray(2)
            if (!readFully(uIn, greetReply) || greetReply[0].toInt() != 0x05) {
                recordBridgeError(entry, "SOCKS5 greeting thất bại")
                sendSocksError(cOut, 0x05)
                return
            }
            val chosenMethod = greetReply[1].toInt() and 0xFF
            if (chosenMethod == 0xFF) {
                recordBridgeError(entry, "SOCKS5 từ chối phương thức xác thực")
                sendSocksError(cOut, 0x05)
                return
            }
            if (chosenMethod == 0x02) {
                val uBytes = entry.username.toByteArray(Charsets.UTF_8)
                val pBytes = entry.password.toByteArray(Charsets.UTF_8)
                if (uBytes.size > 255 || pBytes.size > 255) {
                    recordBridgeError(entry, "SOCKS5 user/pass quá dài")
                    sendSocksError(cOut, 0x05)
                    return
                }
                val authPkt = ByteArrayOutputStream().apply {
                    write(0x01)
                    write(uBytes.size)
                    write(uBytes)
                    write(pBytes.size)
                    write(pBytes)
                }.toByteArray()
                uOut.write(authPkt)
                uOut.flush()
                val authRep = ByteArray(2)
                if (!readFully(uIn, authRep) || authRep[1].toInt() != 0x00) {
                    recordBridgeError(entry, "SOCKS5 sai tài khoản hoặc mật khẩu")
                    sendSocksError(cOut, 0x05)
                    return
                }
            }

            uOut.write(connectPacket)
            uOut.flush()
            val uHead = ByteArray(4)
            if (!readFully(uIn, uHead)) {
                recordBridgeError(entry, "SOCKS5 timeout phản hồi CONNECT")
                sendSocksError(cOut, 0x05)
                return
            }
            val uAtyp = uHead[3].toInt() and 0xFF
            val uAddr: ByteArray = when (uAtyp) {
                0x01 -> ByteArray(4).also { if (!readFully(uIn, it)) return }
                0x04 -> ByteArray(16).also { if (!readFully(uIn, it)) return }
                0x03 -> {
                    val l = uIn.read()
                    if (l < 0) return
                    val d = ByteArray(l)
                    if (!readFully(uIn, d)) return
                    byteArrayOf(l.toByte()) + d
                }
                else -> {
                    sendSocksError(cOut, 0x01)
                    return
                }
            }
            val uPort = ByteArray(2)
            if (!readFully(uIn, uPort)) return

            cOut.write(uHead + uAddr + uPort)
            cOut.flush()
            if ((uHead[1].toInt() and 0xFF) != 0x00) {
                recordBridgeError(entry, "SOCKS5 CONNECT bị từ chối (rep=${uHead[1].toInt() and 0xFF})")
                return
            }

            // Tunnel established: keep-alive + 3m idle timeout clears half-open sockets silently dropped by NAT/5G
            entry.connectCount++
            entry.lastError = ""
            clientSock.soTimeout = 180_000
            upstream.soTimeout = 180_000

            val upRef = upstream
            val f1 = ioPool.submit { pipeStream(cIn, uOut) { closeQuiet(clientSock); closeQuiet(upRef) } }
            pipeStream(uIn, cOut) { closeQuiet(clientSock); closeQuiet(upRef) }
            try { f1.get() } catch (_: Throwable) {}
        } catch (err: Throwable) {
            recordBridgeError(entry, err.message ?: "SOCKS5 lỗi kết nối")
        } finally {
            activeTunnels.remove(clientSock)
            if (upstream != null) activeTunnels.remove(upstream)
            closeQuiet(clientSock)
            closeQuiet(upstream)
        }
    }

    private fun recordBridgeError(entry: BridgeEntry, msg: String) {
        entry.failCount++
        entry.lastError = msg
        entry.lastErrorAt = System.currentTimeMillis()
    }

    fun fetchHostDirectIp(timeoutMs: Int = 6000): String {
        val sock = Socket()
        var tls: SSLSocket? = null
        return try {
            sock.connect(InetSocketAddress("www.cloudflare.com", 443), timeoutMs)
            sock.soTimeout = timeoutMs
            tls = (SSLSocketFactory.getDefault() as SSLSocketFactory).createSocket(sock, "www.cloudflare.com", 443, true) as SSLSocket
            tls.startHandshake()
            val out = tls.outputStream
            out.write("GET /cdn-cgi/trace HTTP/1.1\r\nHost: www.cloudflare.com\r\nConnection: close\r\n\r\n".toByteArray(Charsets.US_ASCII))
            out.flush()
            val raw = tls.inputStream.readBytes().toString(Charsets.UTF_8)
            val body = raw.substringAfter("\r\n\r\n", "")
            parseTraceIp(body).first
        } catch (_: Throwable) {
            ""
        } finally {
            closeQuiet(tls)
            closeQuiet(sock)
        }
    }

    fun testProxyGroup(
        group: ProxyGroup,
        gameUrl: String = "https://volamidle.vn/",
        hostDirectIp: String = ""
    ): ProxyTestResult {
        if (group.proxyUrl.isBlank()) {
            throw IllegalArgumentException("Nhóm này là IP Gốc trực tiếp, không có Proxy.")
        }
        val t0 = System.currentTimeMillis()
        val isSocks = group.proxyUrl.trim().startsWith("socks5://", ignoreCase = true)
        val traceBody: String
        val gameStatus: Int

        if (isSocks) {
            val effUrl = if (isAuthenticatedSocks5(group)) ensureBridge(group) else group.proxyUrl.trim()
            val u = URI(effUrl)
            val pHost = u.host
            val pPort = if (u.port > 0) u.port else 1080
            val tr = socks5HttpsRequest(pHost, pPort, "www.cloudflare.com", 443, "GET", "/cdn-cgi/trace", 8000)
            if (tr.first != 200) throw IllegalStateException("Trace HTTP ${tr.first}")
            traceBody = tr.second
            val gu = URI(gameUrl.ifBlank { "https://volamidle.vn/" })
            val gm = socks5HttpsRequest(pHost, pPort, gu.host, if (gu.port > 0) gu.port else 443, "HEAD", "/", 9000)
            gameStatus = gm.first
        } else {
            val u = URI(group.proxyUrl.trim())
            val pHost = u.host
            val pPort = if (u.port > 0) u.port else 8080
            val tr = httpConnectHttpsRequest(pHost, pPort, group.username, group.password, "www.cloudflare.com", 443, "GET", "/cdn-cgi/trace", 8000)
            if (tr.first != 200) throw IllegalStateException("Trace HTTP ${tr.first}")
            traceBody = tr.second
            val gu = URI(gameUrl.ifBlank { "https://volamidle.vn/" })
            val gm = httpConnectHttpsRequest(pHost, pPort, group.username, group.password, gu.host, if (gu.port > 0) gu.port else 443, "HEAD", "/", 9000)
            gameStatus = gm.first
        }

        if (gameStatus < 200 || gameStatus >= 400) {
            throw IllegalStateException("Server game trả HTTP $gameStatus qua Proxy")
        }
        val (exitIp, colo) = parseTraceIp(traceBody)
        if (exitIp.isBlank()) throw IllegalStateException("Không lấy được Exit IP từ Proxy")
        return ProxyTestResult(
            ok = true,
            protocol = if (isSocks) "SOCKS5" else "HTTP",
            exitIp = exitIp,
            colo = colo,
            hostDirectIp = hostDirectIp,
            distinctFromHost = hostDirectIp.isBlank() || exitIp != hostDirectIp,
            latencyMs = System.currentTimeMillis() - t0
        )
    }

    private fun socks5HttpsRequest(
        socksHost: String,
        socksPort: Int,
        targetHost: String,
        targetPort: Int,
        method: String,
        path: String,
        timeoutMs: Int
    ): Pair<Int, String> {
        val sock = Socket()
        var tls: SSLSocket? = null
        try {
            sock.connect(InetSocketAddress(socksHost, socksPort), timeoutMs)
            sock.soTimeout = timeoutMs
            val sIn = BufferedInputStream(sock.getInputStream())
            val sOut = sock.getOutputStream()
            sOut.write(byteArrayOf(0x05, 0x01, 0x00))
            sOut.flush()
            val gr = ByteArray(2)
            if (!readFully(sIn, gr) || gr[0].toInt() != 0x05 || gr[1].toInt() != 0x00) {
                throw IllegalStateException("SOCKS5 greeting lỗi")
            }
            val hostBytes = targetHost.toByteArray(Charsets.UTF_8)
            val req = ByteArrayOutputStream().apply {
                write(byteArrayOf(0x05, 0x01, 0x00, 0x03, hostBytes.size.toByte()))
                write(hostBytes)
                write((targetPort shr 8) and 0xFF)
                write(targetPort and 0xFF)
            }.toByteArray()
            sOut.write(req)
            sOut.flush()
            val repHead = ByteArray(4)
            if (!readFully(sIn, repHead) || repHead[1].toInt() != 0x00) {
                throw IllegalStateException("SOCKS5 CONNECT thất bại (${repHead[1].toInt() and 0xFF})")
            }
            when (repHead[3].toInt() and 0xFF) {
                0x01 -> readFully(sIn, ByteArray(6))
                0x04 -> readFully(sIn, ByteArray(18))
                0x03 -> {
                    val l = sIn.read().coerceAtLeast(0)
                    readFully(sIn, ByteArray(l + 2))
                }
            }
            tls = (SSLSocketFactory.getDefault() as SSLSocketFactory).createSocket(sock, targetHost, targetPort, true) as SSLSocket
            tls.startHandshake()
            return executeHttpOverTls(tls, targetHost, method, path)
        } finally {
            closeQuiet(tls)
            closeQuiet(sock)
        }
    }

    private fun httpConnectHttpsRequest(
        proxyHost: String,
        proxyPort: Int,
        user: String,
        pass: String,
        targetHost: String,
        targetPort: Int,
        method: String,
        path: String,
        timeoutMs: Int
    ): Pair<Int, String> {
        val sock = Socket()
        var tls: SSLSocket? = null
        try {
            sock.connect(InetSocketAddress(proxyHost, proxyPort), timeoutMs)
            sock.soTimeout = timeoutMs
            val sIn = sock.getInputStream()
            val sOut = sock.getOutputStream()
            val sb = StringBuilder()
                .append("CONNECT ").append(targetHost).append(':').append(targetPort).append(" HTTP/1.1\r\n")
                .append("Host: ").append(targetHost).append(':').append(targetPort).append("\r\n")
                .append("Proxy-Connection: keep-alive\r\n")
            if (user.isNotEmpty() || pass.isNotEmpty()) {
                val tok = Base64.getEncoder().encodeToString("$user:$pass".toByteArray(Charsets.UTF_8))
                sb.append("Proxy-Authorization: Basic ").append(tok).append("\r\n")
            }
            sb.append("\r\n")
            sOut.write(sb.toString().toByteArray(Charsets.US_ASCII))
            sOut.flush()

            val headerLine = readHttpHeaders(sIn).substringBefore("\r\n")
            val code = Regex("^HTTP/\\d\\.\\d\\s+(\\d{3})").find(headerLine)?.groupValues?.get(1)?.toIntOrNull() ?: 0
            if (code !in 200..299) {
                throw IllegalStateException("HTTP CONNECT thất bại ($headerLine)")
            }
            tls = (SSLSocketFactory.getDefault() as SSLSocketFactory).createSocket(sock, targetHost, targetPort, true) as SSLSocket
            tls.startHandshake()
            return executeHttpOverTls(tls, targetHost, method, path)
        } finally {
            closeQuiet(tls)
            closeQuiet(sock)
        }
    }

    private fun executeHttpOverTls(tls: SSLSocket, host: String, method: String, path: String): Pair<Int, String> {
        val out = tls.outputStream
        out.write(
            "$method $path HTTP/1.1\r\nHost: $host\r\nUser-Agent: CloneAndroid-ProxyTest/1.0\r\nAccept: */*\r\nConnection: close\r\n\r\n"
                .toByteArray(Charsets.US_ASCII)
        )
        out.flush()
        val raw = if (method.equals("HEAD", ignoreCase = true)) {
            readHttpHeaders(tls.inputStream)
        } else {
            tls.inputStream.readBytes().toString(Charsets.UTF_8)
        }
        val statusLine = raw.substringBefore("\r\n")
        val status = Regex("^HTTP/\\d\\.\\d\\s+(\\d{3})").find(statusLine)?.groupValues?.get(1)?.toIntOrNull() ?: 0
        val body = raw.substringAfter("\r\n\r\n", "")
        return status to body
    }

    private fun readHttpHeaders(inp: InputStream): String {
        val buf = ByteArrayOutputStream()
        var prev4 = 0
        while (buf.size() < 16384) {
            val b = inp.read()
            if (b < 0) break
            buf.write(b)
            prev4 = (prev4 shl 8) or (b and 0xFF)
            if (prev4 == 0x0D0A0D0A) break
        }
        return buf.toString("ISO_8859_1")
    }

    private fun parseTraceIp(body: String): Pair<String, String> {
        var ip = ""
        var colo = ""
        for (line in body.split('\n')) {
            val idx = line.indexOf('=')
            if (idx <= 0) continue
            val k = line.substring(0, idx).trim()
            val v = line.substring(idx + 1).trim()
            if (k == "ip") ip = v else if (k == "colo") colo = v
        }
        return ip to colo
    }

    private fun pipeStream(inp: InputStream, out: OutputStream, onDone: () -> Unit) {
        val buf = ByteArray(8192)
        try {
            while (true) {
                val n = inp.read(buf)
                if (n <= 0) break
                out.write(buf, 0, n)
                out.flush()
            }
        } catch (_: Throwable) {
        } finally {
            onDone()
        }
    }

    private fun readFully(inp: InputStream, dst: ByteArray): Boolean {
        var off = 0
        while (off < dst.size) {
            val n = inp.read(dst, off, dst.size - off)
            if (n <= 0) return false
            off += n
        }
        return true
    }

    private fun sendSocksError(out: OutputStream, rep: Int) {
        try {
            out.write(byteArrayOf(0x05, rep.toByte(), 0x00, 0x01, 0, 0, 0, 0, 0, 0))
            out.flush()
        } catch (_: Throwable) {}
    }

    private fun closeQuiet(s: Socket?) {
        try { s?.close() } catch (_: Throwable) {}
    }
}
