package com.volam.cloneandroid.server

import android.content.Context
import com.volam.cloneandroid.BuildConfig
import com.volam.cloneandroid.core.CoordinatorService
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors

class LocalDashboardServer(
    private val context: Context,
    private val coordinator: CoordinatorService,
    private val port: Int
) {
    private val executor = Executors.newCachedThreadPool()
    private val sseWriters = CopyOnWriteArrayList<SseClient>()

    @Volatile
    private var running = false
    private var serverSocket: ServerSocket? = null
    private var unsubEvents: (() -> Unit)? = null

    private data class SseClient(val socket: Socket, val out: OutputStream) {
        @Synchronized
        fun writeRaw(bytes: ByteArray): Boolean {
            return try {
                out.write(bytes)
                out.flush()
                true
            } catch (_: Throwable) {
                false
            }
        }
    }

    @Volatile
    private var lastStateBroadcastAt: Long = 0L

    fun start() {
        if (running) return
        running = true
        unsubEvents = coordinator.addEventListener { ev, payload ->
            if (sseWriters.isEmpty()) return@addEventListener
            if (ev == "state") {
                val now = System.currentTimeMillis()
                if (now - lastStateBroadcastAt < 300L) return@addEventListener
                lastStateBroadcastAt = now
            }
            executor.submit {
                try {
                    broadcastSse(ev, payload.toString())
                } catch (_: Throwable) {}
            }
        }

        executor.submit {
            try {
                val ss = ServerSocket(port, 50, InetAddress.getByName("127.0.0.1"))
                serverSocket = ss
                while (running) {
                    val sock = try {
                        ss.accept()
                    } catch (_: Throwable) {
                        break
                    }
                    executor.submit { handleClient(sock) }
                }
            } catch (_: Throwable) {
            }
        }

        executor.submit {
            val pingBytes = ": ping\n\n".toByteArray(Charsets.UTF_8)
            while (running) {
                try {
                    Thread.sleep(15_000L)
                } catch (_: InterruptedException) {
                    break
                }
                for (c in sseWriters) {
                    if (!c.writeRaw(pingBytes)) {
                        sseWriters.remove(c)
                        try { c.socket.close() } catch (_: Throwable) {}
                    }
                }
            }
        }
    }

    fun stop() {
        running = false
        unsubEvents?.invoke()
        unsubEvents = null
        try { serverSocket?.close() } catch (_: Throwable) {}
        serverSocket = null
        for (c in sseWriters) {
            try { c.socket.close() } catch (_: Throwable) {}
        }
        sseWriters.clear()
        executor.shutdownNow()
    }

    private fun broadcastSse(event: String, jsonStr: String) {
        if (sseWriters.isEmpty()) return
        val bytes = "event: $event\ndata: $jsonStr\n\n".toByteArray(Charsets.UTF_8)
        for (c in sseWriters) {
            if (!c.writeRaw(bytes)) {
                sseWriters.remove(c)
                try { c.socket.close() } catch (_: Throwable) {}
            }
        }
    }

    private fun readAsset(assetPath: String): ByteArray =
        context.assets.open(assetPath).use { it.readBytes() }

    private fun handleClient(socket: Socket) {
        var keepOpen = false
        try {
            socket.soTimeout = 15_000
            val inp = BufferedInputStream(socket.getInputStream())
            val out = socket.getOutputStream()

            val headerBytes = ByteArrayOutputStream()
            var prev4 = 0
            while (headerBytes.size() < 65536) {
                val b = inp.read()
                if (b < 0) break
                headerBytes.write(b)
                prev4 = (prev4 shl 8) or (b and 0xFF)
                if (prev4 == 0x0D0A0D0A) break
            }
            val headerStr = headerBytes.toString("UTF-8")
            if (headerStr.isBlank()) return
            val lines = headerStr.split("\r\n")
            val reqParts = lines.firstOrNull()?.split(' ') ?: return
            if (reqParts.size < 2) return

            val method = reqParts[0].uppercase()
            val fullTarget = reqParts[1]
            val qIdx = fullTarget.indexOf('?')
            val rawPath = if (qIdx >= 0) fullTarget.substring(0, qIdx) else fullTarget
            val queryStr = if (qIdx >= 0) fullTarget.substring(qIdx + 1) else ""

            var contentLength = 0
            for (line in lines.drop(1)) {
                val colon = line.indexOf(':')
                if (colon > 0) {
                    val k = line.substring(0, colon).trim().lowercase()
                    val v = line.substring(colon + 1).trim()
                    if (k == "content-length") {
                        contentLength = v.toIntOrNull()?.coerceIn(0, 2 * 1024 * 1024) ?: 0
                    }
                }
            }

            val bodyStr = if (contentLength > 0) {
                val buf = ByteArray(contentLength)
                var read = 0
                while (read < contentLength) {
                    val n = inp.read(buf, read, contentLength - read)
                    if (n <= 0) break
                    read += n
                }
                String(buf, 0, read, Charsets.UTF_8)
            } else {
                ""
            }

            // Static assets
            if (method == "GET" && (rawPath == "/" || rawPath == "/index.html")) {
                sendBytes(out, 200, "text/html; charset=utf-8", readAsset("ui/index.html"))
                return
            }
            if (method == "GET" && rawPath == "/app.js") {
                sendBytes(out, 200, "application/javascript; charset=utf-8", readAsset("ui/app.js"))
                return
            }

            // SSE Stream
            if (method == "GET" && rawPath == "/api/events") {
                socket.soTimeout = 0
                val hdr = (
                    "HTTP/1.1 200 OK\r\n" +
                    "Content-Type: text/event-stream; charset=utf-8\r\n" +
                    "Cache-Control: no-cache\r\n" +
                    "Connection: keep-alive\r\n\r\n"
                ).toByteArray(Charsets.UTF_8)
                out.write(hdr)
                val initial = "event: state\ndata: ${coordinator.getDashboardSnapshot()}\n\n".toByteArray(Charsets.UTF_8)
                out.write(initial)
                out.flush()
                sseWriters.add(SseClient(socket, out))
                keepOpen = true
                return
            }

            val jsonBody = try {
                if (bodyStr.isBlank()) JSONObject() else JSONObject(bodyStr)
            } catch (_: Exception) {
                sendJson(out, 400, JSONObject().put("ok", false).put("error", "Invalid JSON body"))
                return
            }

            routeApi(method, rawPath, queryStr, jsonBody, out)
        } catch (err: Throwable) {
            try {
                sendJson(socket.getOutputStream(), 400, JSONObject().put("ok", false).put("error", err.message ?: "Bad Request"))
            } catch (_: Throwable) {}
        } finally {
            if (!keepOpen) {
                try { socket.close() } catch (_: Throwable) {}
            }
        }
    }

    private fun routeApi(method: String, p: String, query: String, body: JSONObject, out: OutputStream) {
        val store = coordinator.store

        if (method == "GET" && p == "/api/health") {
            sendJson(out, 200, JSONObject().apply {
                put("ok", true)
                put("port", port)
                put("accounts", store.listAccounts().size)
                put("buildId", BuildConfig.VERSION_NAME)
                put("system", coordinator.getSystemMetrics())
            })
            return
        }
        if (method == "GET" && p == "/api/crash-log") {
            val crashFile = java.io.File(context.filesDir, "crash.log")
            val text = if (crashFile.exists()) {
                val raw = try { crashFile.readText(Charsets.UTF_8) } catch (_: Throwable) { "" }
                if (raw.length > 32768) raw.takeLast(32768) else raw
            } else ""
            sendJson(out, 200, JSONObject().put("ok", true).put("text", text))
            return
        }
        if (method == "POST" && p == "/api/crash-log/clear") {
            try {
                val crashFile = java.io.File(context.filesDir, "crash.log")
                if (crashFile.exists()) crashFile.writeText("", Charsets.UTF_8)
            } catch (_: Throwable) {}
            sendJson(out, 200, JSONObject().put("ok", true))
            return
        }
        if (method == "GET" && p == "/api/state") {
            sendJson(out, 200, coordinator.getDashboardSnapshot())
            return
        }
        if (method == "GET" && p == "/api/daily-report") {
            val qMap = query.split("&").mapNotNull { kv ->
                val idx = kv.indexOf('=')
                if (idx <= 0) null else java.net.URLDecoder.decode(kv.substring(0, idx), "UTF-8") to java.net.URLDecoder.decode(kv.substring(idx + 1), "UTF-8")
            }.toMap()
            val accId = qMap["accountId"] ?: "ALL"
            val force = qMap["force"] == "1" || qMap["force"] == "true"
            val rep = runBlocking { coordinator.getDailyReport(accId, force) }
            sendJson(out, 200, rep)
            return
        }

        if (method == "POST" && p == "/api/system/start-all") {
            coordinator.startAllWithShiftPlan()
            sendJson(out, 200, JSONObject().put("ok", true))
            return
        }
        if (method == "POST" && p == "/api/system/stop-all") {
            runBlocking { coordinator.stopAll() }
            sendJson(out, 200, JSONObject().put("ok", true))
            return
        }
        if (method == "POST" && p == "/api/system/free-ram") {
            sendJson(out, 200, coordinator.freeRamAll())
            return
        }
        if (method == "POST" && p == "/api/system/clear-web-data") {
            val res = coordinator.freeRamAll()
            sendJson(out, 200, JSONObject().put("ok", true).put("tabsCleared", res.optInt("tabsCleaned", 0)).put("itemsRemoved", 0))
            return
        }
        if (method == "POST" && p == "/api/system/reset-transfer-stats") {
            val n = coordinator.resetTransferStats()
            sendJson(out, 200, JSONObject().put("ok", true).put("resetCount", n))
            return
        }
        if (method == "POST" && p == "/api/system/reset-daily-queue") {
            val accId = body.optString("accountId", "").ifBlank { null }
            val n = coordinator.resetDailyQueue(accId)
            sendJson(out, 200, JSONObject().put("ok", true).put("resetCount", n))
            return
        }
        if (method == "POST" && p == "/api/system/clear-rare-loot") {
            val n = store.clearRareLootHistory()
            broadcastSse("state", coordinator.getDashboardSnapshot().toString())
            sendJson(out, 200, JSONObject().put("ok", true).put("clearedCount", n))
            return
        }
        if (method == "GET" && p == "/api/system/update-status") {
            val force = query.contains("force=1")
            val st = coordinator.updater.getStatus(forceRemote = force)
            st.put("ok", true)
            sendJson(out, 200, st)
            return
        }
        if (method == "POST" && p == "/api/system/apply-update") {
            val res = coordinator.updater.applyUpdate()
            sendJson(out, 200, res)
            return
        }
        if (method == "POST" && p == "/api/system/exit-app") {
            sendJson(out, 200, JSONObject().put("ok", true).put("exiting", true))
            coordinator.exitApp()
            return
        }
        if (method == "POST" && p == "/api/settings") {
            val updated = store.updateSettings(body)
            broadcastSse("state", coordinator.getDashboardSnapshot().toString())
            sendJson(out, 200, JSONObject().put("ok", true).put("settings", updated.toJson()))
            return
        }

        // Proxies
        if (method == "POST" && p == "/api/proxies") {
            val rec = store.upsertProxyGroup(body)
            coordinator.syncProxies()
            broadcastSse("state", coordinator.getDashboardSnapshot().toString())
            sendJson(out, 200, JSONObject().put("ok", true).put("proxyGroup", rec.toJson()))
            return
        }
        Regex("^/api/proxies/([^/]+)/test$").matchEntire(p)?.let { m ->
            if (method == "POST") {
                val gid = URLDecoder.decode(m.groupValues[1], "UTF-8")
                val testRes = coordinator.testProxyGroup(gid)
                broadcastSse("state", coordinator.getDashboardSnapshot().toString())
                sendJson(out, 200, testRes.toJson())
                return
            }
        }
        Regex("^/api/proxies/([^/]+)/rotate$").matchEntire(p)?.let { m ->
            if (method == "POST") {
                val gid = URLDecoder.decode(m.groupValues[1], "UTF-8")
                runBlocking { coordinator.rotateProxyGroupShift(gid) }
                sendJson(out, 200, JSONObject().put("ok", true))
                return
            }
        }
        Regex("^/api/proxies/([^/]+)$").matchEntire(p)?.let { m ->
            if (method == "DELETE") {
                val gid = URLDecoder.decode(m.groupValues[1], "UTF-8")
                store.deleteProxyGroup(gid)
                coordinator.syncProxies()
                broadcastSse("state", coordinator.getDashboardSnapshot().toString())
                sendJson(out, 200, JSONObject().put("ok", true))
                return
            }
        }

        // Accounts
        if (method == "POST" && p == "/api/accounts") {
            val acc = store.upsertAccount(body)
            if (acc.role == "MAIN" && body.has("username")) {
                if (acc.charName.isNotEmpty()) {
                    coordinator.syncMainCharNameToClones(acc.id, acc.charName)
                } else {
                    runBlocking { coordinator.scanMainCharName(acc.id) }
                }
            }
            if (body.optBoolean("pushRunning", false)) {
                coordinator.pushAutoConfigToRunning(acc.id, immediate = true)
            }
            broadcastSse("state", coordinator.getDashboardSnapshot().toString())
            sendJson(out, 200, JSONObject().put("ok", true).put("account", acc.toJson(maskPassword = true)))
            return
        }
        if (method == "GET" && p == "/api/accounts/export") {
            val text = store.exportAccountsText()
            val filename = "volam-accounts.txt"
            if (query.contains("download=1")) {
                val bytes = text.toByteArray(Charsets.UTF_8)
                val hdr = (
                    "HTTP/1.1 200 OK\r\n" +
                    "Content-Type: text/plain; charset=utf-8\r\n" +
                    "Content-Disposition: attachment; filename=\"$filename\"\r\n" +
                    "Content-Length: ${bytes.size}\r\n" +
                    "Cache-Control: no-store\r\n" +
                    "Connection: close\r\n\r\n"
                ).toByteArray(Charsets.UTF_8)
                out.write(hdr)
                out.write(bytes)
                out.flush()
                return
            }
            sendJson(out, 200, JSONObject().apply {
                put("ok", true)
                put("filename", filename)
                put("count", store.listAccounts().size)
                put("text", text)
            })
            return
        }
        if (method == "POST" && p == "/api/accounts/bulk") {
            val defaults = body.optJSONObject("defaults") ?: JSONObject()
            val res = store.bulkImportAccounts(
                text = body.optString("text", ""),
                defaultRole = defaults.optString("role", "CLONE"),
                defaultProxyGroupId = defaults.optString("proxyGroupId", "direct"),
                defaultMainAccountId = defaults.optString("mainAccountId", ""),
                updateExisting = body.optBoolean("updateExisting", false)
            )
            broadcastSse("state", coordinator.getDashboardSnapshot().toString())
            sendJson(out, 200, JSONObject().apply {
                put("ok", true)
                put("addedCount", res.added.size)
                put("updatedCount", res.updated.size)
                put("skipped", JSONArray(res.skipped))
            })
            return
        }
        if (method == "POST" && p == "/api/accounts/reorder") {
            val idsArr = body.optJSONArray("orderedIds")
            val orderedIds = if (idsArr != null) {
                (0 until idsArr.length()).mapNotNull { idsArr.optString(it).takeIf { s -> s.isNotBlank() } }
            } else null
            val targetIndex = if (body.has("targetIndex") && !body.isNull("targetIndex")) {
                body.optInt("targetIndex")
            } else null
            val list = store.reorderAccounts(
                orderedIds = orderedIds,
                accountId = body.optString("accountId", ""),
                direction = body.optString("direction", ""),
                targetIndex = targetIndex,
                sortBy = body.optString("sortBy", "")
            )
            broadcastSse("state", coordinator.getDashboardSnapshot().toString())
            sendJson(out, 200, JSONObject().put("ok", true).put("count", list.size))
            return
        }
        if (method == "POST" && p == "/api/accounts/preset") {
            val scope = if (body.optString("scope", "CLONE").equals("ALL", ignoreCase = true)) "ALL" else "CLONE"
            val idsArr = body.optJSONArray("accountIds")
            val accIds = if (idsArr != null) (0 until idsArr.length()).map { idsArr.optString(it) } else null
            val cnt = store.applyPreset(
                autoPatch = body.optJSONObject("autoConfig"),
                transferPatch = body.optJSONObject("transferConfig"),
                accountIds = accIds,
                scope = scope
            )
            for (acc in store.listAccounts()) {
                val shouldPush = scope == "ALL" || acc.role == "CLONE" || (accIds != null && accIds.contains(acc.id))
                if (shouldPush) coordinator.pushAutoConfigToRunning(acc.id, immediate = true)
            }
            broadcastSse("state", coordinator.getDashboardSnapshot().toString())
            sendJson(out, 200, JSONObject().put("ok", true).put("updatedCount", cnt))
            return
        }
        if (method == "POST" && p == "/api/accounts/apply-auto-all") {
            val ac = body.optJSONObject("autoConfig") ?: run {
                sendJson(out, 400, JSONObject().put("ok", false).put("error", "Thiếu dữ liệu autoConfig"))
                return
            }
            val updatedCount = store.applyAutoToAllAccounts(ac)
            var pushed = 0
            for (acc in store.listAccounts()) {
                val snap = coordinator.getDashboardSnapshot()
                val accArr = snap.optJSONArray("accounts")
                val st = (0 until (accArr?.length() ?: 0))
                    .mapNotNull { accArr?.optJSONObject(it) }
                    .find { it.optString("id") == acc.id }
                    ?.optJSONObject("runtime")
                    ?.optString("status")
                if (st == "RUNNING") {
                    coordinator.pushAutoConfigToRunning(acc.id, immediate = true)
                    pushed++
                }
            }
            broadcastSse("state", coordinator.getDashboardSnapshot().toString())
            sendJson(out, 200, JSONObject().put("ok", true).put("updatedCount", updatedCount).put("pushedRunningCount", pushed))
            return
        }
        if (method == "POST" && p == "/api/accounts/apply-compact-preset") {
            val res = coordinator.applyCompactFarmPresetAll()
            res.put("ok", true)
            broadcastSse("state", coordinator.getDashboardSnapshot().toString())
            sendJson(out, 200, res)
            return
        }
        if (method == "POST" && p == "/api/mains/claim-all") {
            val res = runBlocking { coordinator.claimAllOnMains() }
            sendJson(out, 200, JSONObject().put("ok", true).put("results", res))
            return
        }
        if (method == "POST" && p == "/api/horse-share/run") {
            val r = runBlocking { coordinator.maybeRunHorseShare(coordinator.store.getSettings(), manual = true) }
            broadcastSse("state", coordinator.getDashboardSnapshot().toString())
            sendJson(out, 200, r)
            return
        }
        if (method == "POST" && p == "/api/gold-set-share/run") {
            val r = runBlocking { coordinator.maybeRunGoldSetShare(coordinator.store.getSettings(), manual = true) }
            broadcastSse("state", coordinator.getDashboardSnapshot().toString())
            sendJson(out, 200, r)
            return
        }
        if (method == "POST" && p == "/api/vuot-ai/funnel-loot") {
            val inc = if (body.has("includeChests")) body.optBoolean("includeChests", true) else null
            val r = runBlocking { coordinator.unlockAndFunnelVuotAiLoot(inc) }
            broadcastSse("state", coordinator.getDashboardSnapshot().toString())
            sendJson(out, 200, r)
            return
        }
        if (method == "POST" && p == "/api/hkmp-shards/scan") {
            val r = runBlocking { coordinator.scanHkmpShards() }
            broadcastSse("state", coordinator.getDashboardSnapshot().toString())
            sendJson(out, 200, r)
            return
        }
        val exGoldRegex = Regex("^/api/accounts/([^/]+)/exchange-gold-sets$")
        val exGoldMatch = if (method == "POST") exGoldRegex.matchEntire(p) else null
        if (exGoldMatch != null) {
            val id = URLDecoder.decode(exGoldMatch.groupValues[1], "UTF-8")
            val r = runBlocking { coordinator.exchangeGoldSetsForAccount(id) }
            broadcastSse("state", coordinator.getDashboardSnapshot().toString())
            sendJson(out, if (r.optBoolean("ok", false)) 200 else 400, r)
            return
        }
        if (method == "POST" && p == "/api/hkmp-shards/send") {
            val mode = if (body.optString("mode", "TO_MAIN").equals("BY_FACTION", ignoreCase = true)) "BY_FACTION" else "TO_MAIN"
            val filterFaction = body.optString("filterFaction", "").trim()
            val filterLabel = body.optString("filterLabel", "").trim()
            val filterGrps = LinkedHashSet<Int>()
            val grpsArr = body.optJSONArray("filterGrps")
            if (grpsArr != null) {
                for (i in 0 until grpsArr.length()) {
                    val g = grpsArr.optInt(i, 0)
                    if (g > 0) filterGrps.add(g)
                }
            }
            val r = runBlocking { coordinator.runHkmpShardTransfer(mode, filterFaction, filterGrps, filterLabel) }
            broadcastSse("state", coordinator.getDashboardSnapshot().toString())
            sendJson(out, if (r.optBoolean("ok", false)) 200 else 400, r)
            return
        }
        if (method == "POST" && p == "/api/hkmp-shards/unpack") {
            val r = runBlocking { coordinator.unpackMainHkmpShards() }
            broadcastSse("state", coordinator.getDashboardSnapshot().toString())
            sendJson(out, if (r.optBoolean("ok", false)) 200 else 400, r)
            return
        }
        if (method == "POST" && p == "/api/market-sell-shards/scan") {
            val r = runBlocking { coordinator.runMarketShardSellScan(manual = true) }
            broadcastSse("state", coordinator.getDashboardSnapshot().toString())
            sendJson(out, if (r.optBoolean("ok", false)) 200 else 400, r)
            return
        }
        if (method == "POST" && p == "/api/sync/import-proxy-mapping") {
            try {
                val r = coordinator.store.importProxyMappingFromPc(body)
                broadcastSse("state", coordinator.getDashboardSnapshot().toString())
                sendJson(out, 200, r)
            } catch (e: IllegalArgumentException) {
                sendJson(out, 400, JSONObject().put("ok", false).put("error", e.message ?: "invalid_payload"))
            }
            return
        }
        if (method == "POST" && p == "/api/vuotai/refresh") {
            val va = runBlocking { coordinator.refreshVuotAiState() }
            broadcastSse("state", coordinator.getDashboardSnapshot().toString())
            sendJson(out, 200, JSONObject().put("ok", true).put("vuotAi", va))
            return
        }
        if (method == "POST" && p == "/api/vuotai/start") {
            val r = runBlocking { coordinator.startVuotAiRun(pay = body.optBoolean("pay", false), force = body.optBoolean("force", false)) }
            broadcastSse("state", coordinator.getDashboardSnapshot().toString())
            sendJson(out, if (r.optBoolean("ok", false)) 200 else 400, r)
            return
        }
        if (method == "POST" && p == "/api/vuotai/prepare") {
            val r = runBlocking { coordinator.prepareVuotAiRoom(pay = body.optBoolean("pay", false), force = body.optBoolean("force", false), manual = true) }
            broadcastSse("state", coordinator.getDashboardSnapshot().toString())
            sendJson(out, if (r.optBoolean("ok", false)) 200 else 400, r)
            return
        }
        if (method == "POST" && p == "/api/vuotai/begin") {
            val r = runBlocking { coordinator.beginVuotAiBattle(force = body.optBoolean("force", false)) }
            broadcastSse("state", coordinator.getDashboardSnapshot().toString())
            sendJson(out, if (r.optBoolean("ok", false)) 200 else 400, r)
            return
        }
        if (method == "POST" && p == "/api/vuotai/recall") {
            val r = runBlocking {
                coordinator.recallMissingVuotAiMembers(payOverride = if (body.has("pay")) body.optBoolean("pay") else null)
            }
            broadcastSse("state", coordinator.getDashboardSnapshot().toString())
            sendJson(out, if (r.optBoolean("ok", false)) 200 else 400, r)
            return
        }
        if (method == "POST" && p == "/api/vuotai/leave") {
            val r = runBlocking { coordinator.leaveVuotAiRun() }
            broadcastSse("state", coordinator.getDashboardSnapshot().toString())
            sendJson(out, 200, r)
            return
        }
        if (method == "POST" && p == "/api/vuotai/join-code") {
            val r = runBlocking {
                coordinator.joinVuotAiByCode(
                    rawCode = body.optString("code", ""),
                    pay = body.optBoolean("pay", false)
                )
            }
            broadcastSse("state", coordinator.getDashboardSnapshot().toString())
            sendJson(out, if (r.optBoolean("ok", false)) 200 else 400, r)
            return
        }
        if (method == "POST" && p == "/api/vuotai/claim") {
            val r = runBlocking { coordinator.claimVuotAiXp() }
            broadcastSse("state", coordinator.getDashboardSnapshot().toString())
            sendJson(out, 200, r)
            return
        }
        if (method == "POST" && p == "/api/ev/unlock-gate") {
            val r = runBlocking { coordinator.unlockEvSeedGate(body.optString("accountId", "")) }
            broadcastSse("state", coordinator.getDashboardSnapshot().toString())
            sendJson(out, 200, r)
            return
        }
        if (method == "POST" && p == "/api/vuotai/open-chests") {
            val r = runBlocking { coordinator.openVuotAiChests(body.optInt("count", 1)) }
            broadcastSse("state", coordinator.getDashboardSnapshot().toString())
            sendJson(out, 200, r)
            return
        }

        Regex("^/api/accounts/([^/]+)/(start|stop|reload|visible|transfer|push-auto|scan-name)$").matchEntire(p)?.let { m ->
            if (method == "POST") {
                val id = URLDecoder.decode(m.groupValues[1], "UTF-8")
                when (m.groupValues[2]) {
                    "start" -> coordinator.startAccount(id, bypassStagger = true)
                    "stop" -> runBlocking { coordinator.stopAccount(id, gracefulLogout = false, manualPause = true) }
                    "reload" -> coordinator.reloadAccount(id)
                    "visible" -> runBlocking { coordinator.openVisibleInspector(id) }
                    "transfer" -> {
                        val trRes = runBlocking { coordinator.runTransferForAccount(id, manual = true) }
                        sendJson(out, 200, trRes)
                        return
                    }
                    "scan-name" -> {
                        val scanRes = runBlocking { coordinator.scanMainCharName(id) }
                        scanRes.put("ok", true)
                        broadcastSse("state", coordinator.getDashboardSnapshot().toString())
                        sendJson(out, 200, scanRes)
                        return
                    }
                    "push-auto" -> {
                        if (body.has("autoConfig") || body.has("transferConfig")) {
                            val patch = JSONObject(body.toString()).put("id", id)
                            store.upsertAccount(patch)
                        }
                        coordinator.pushAutoConfigToRunning(id, immediate = true)
                    }
                }
                broadcastSse("state", coordinator.getDashboardSnapshot().toString())
                sendJson(out, 200, JSONObject().put("ok", true))
                return
            }
        }

        Regex("^/api/accounts/([^/]+)$").matchEntire(p)?.let { m ->
            if (method == "DELETE") {
                val id = URLDecoder.decode(m.groupValues[1], "UTF-8")
                runBlocking { coordinator.stopAccount(id, gracefulLogout = false) }
                store.deleteAccount(id)
                broadcastSse("state", coordinator.getDashboardSnapshot().toString())
                sendJson(out, 200, JSONObject().put("ok", true))
                return
            }
        }

        sendJson(out, 404, JSONObject().put("ok", false).put("error", "Not Found"))
    }

    private fun sendJson(out: OutputStream, status: Int, data: JSONObject) {
        sendBytes(out, status, "application/json; charset=utf-8", data.toString().toByteArray(Charsets.UTF_8))
    }

    private fun sendBytes(out: OutputStream, status: Int, contentType: String, bytes: ByteArray) {
        val statusText = when (status) {
            200 -> "OK"
            400 -> "Bad Request"
            404 -> "Not Found"
            else -> "Error"
        }
        val hdr = (
            "HTTP/1.1 $status $statusText\r\n" +
            "Content-Type: $contentType\r\n" +
            "Content-Length: ${bytes.size}\r\n" +
            "Cache-Control: no-store\r\n" +
            "Connection: close\r\n\r\n"
        ).toByteArray(Charsets.UTF_8)
        out.write(hdr)
        out.write(bytes)
        out.flush()
    }
}
