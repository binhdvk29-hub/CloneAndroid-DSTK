package com.volam.cloneandroid.inject

import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileInputStream
import java.io.InputStream
import java.io.RandomAccessFile
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.nio.channels.FileLock
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import java.util.zip.GZIPInputStream

object GamePatcher {
    private val GAME_JS_REGEX = Regex("game\\.js(\\?|$)", RegexOption.IGNORE_CASE)
    private val GAME_JS_SRC_REGEX = Regex("""<script[^>]+src=["']([^"']*game\.js[^"']*)["']""", RegexOption.IGNORE_CASE)
    private const val FRESH_TTL_MS = 4 * 60 * 60_000L
    private const val STALE_FALLBACK_TTL_MS = 24 * 60 * 60_000L
    private const val PATCHER_CACHE_VER = "p84"

    private fun readResponseText(conn: HttpURLConnection): String {
        val rawStream = conn.inputStream
        val stream = if (conn.contentEncoding?.contains("gzip", ignoreCase = true) == true) {
            GZIPInputStream(rawStream)
        } else {
            rawStream
        }
        return stream.bufferedReader(Charsets.UTF_8).use { it.readText() }
    }

    private inline fun <T> withCrossProcessLock(cacheDir: File?, block: () -> T): T {
        if (cacheDir == null) return block()
        val dir = File(cacheDir, "vlm_gamejs_cache")
        try {
            if (!dir.exists()) dir.mkdirs()
        } catch (_: Throwable) {}
        val lockFile = File(dir, "patch.lock")
        var raf: RandomAccessFile? = null
        var lock: FileLock? = null
        try {
            raf = RandomAccessFile(lockFile, "rw")
            lock = raf.channel.lock()
            return block()
        } catch (_: Throwable) {
            return block()
        } finally {
            try { lock?.release() } catch (_: Throwable) {}
            try { raf?.close() } catch (_: Throwable) {}
        }
    }

    private class CachedEntry(
        val bytes: ByteArray? = null,
        val cachedAt: Long,
        val etag: String = "",
        val lastModified: String = "",
        val file: File? = null
    )

    private fun entryStream(entry: CachedEntry): InputStream {
        val f = entry.file
        if (f != null && f.isFile) {
            return FileInputStream(f)
        }
        return ByteArrayInputStream(entry.bytes ?: ByteArray(0))
    }

    private val memCache = ConcurrentHashMap<String, CachedEntry>()
    private val fetchLock = Any()

    private fun cacheKey(url: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest("$PATCHER_CACHE_VER|$url".toByteArray(Charsets.UTF_8))
        return digest.take(12).joinToString("") { "%02x".format(it) }
    }

    fun clearCache(cacheDir: File? = null) {
        memCache.clear()
        if (cacheDir != null) {
            try {
                File(cacheDir, "vlm_gamejs_cache").deleteRecursively()
            } catch (_: Throwable) {}
        }
    }

    private fun readEntry(url: String, cacheDir: File? = null, nowMs: Long = System.currentTimeMillis(), maxAgeMs: Long = FRESH_TTL_MS): CachedEntry? {
        val hit = memCache[url]
        if (hit != null && (nowMs - hit.cachedAt) < maxAgeMs) {
            return hit
        }
        if (cacheDir != null) {
            try {
                val dir = File(cacheDir, "vlm_gamejs_cache")
                val key = cacheKey(url)
                val f = File(dir, "$key.js")
                if (f.isFile && f.length() > 1024L && (nowMs - f.lastModified()) < maxAgeMs) {
                    val metaFile = File(dir, "$key.meta")
                    var etag = ""
                    var lm = ""
                    if (metaFile.isFile) {
                        val lines = metaFile.readLines(Charsets.UTF_8)
                        etag = lines.getOrNull(0)?.trim().orEmpty()
                        lm = lines.getOrNull(1)?.trim().orEmpty()
                    }
                    val entry = CachedEntry(null, f.lastModified(), etag, lm, f)
                    memCache[url] = entry
                    return entry
                }
            } catch (_: Throwable) {}
        }
        return null
    }

    fun readCachedPatchedBytes(url: String, cacheDir: File? = null, nowMs: Long = System.currentTimeMillis()): ByteArray? {
        val entry = readEntry(url, cacheDir, nowMs, FRESH_TTL_MS) ?: return null
        return entry.bytes ?: entry.file?.takeIf { it.isFile }?.readBytes()
    }

    private fun touchEntry(url: String, entry: CachedEntry, cacheDir: File? = null, nowMs: Long = System.currentTimeMillis()) {
        val refreshed = CachedEntry(entry.bytes, nowMs, entry.etag, entry.lastModified, entry.file)
        memCache[url] = refreshed
        if (cacheDir != null) {
            try {
                File(File(cacheDir, "vlm_gamejs_cache"), "${cacheKey(url)}.js").setLastModified(nowMs)
            } catch (_: Throwable) {}
        }
    }

    fun writeCachedPatchedBytes(
        url: String,
        bytes: ByteArray,
        cacheDir: File? = null,
        nowMs: Long = System.currentTimeMillis(),
        etag: String = "",
        lastModified: String = ""
    ) {
        memCache[url] = CachedEntry(bytes, nowMs, etag, lastModified)
        if (cacheDir != null) {
            try {
                val dir = File(cacheDir, "vlm_gamejs_cache")
                if (!dir.exists()) dir.mkdirs()
                val key = cacheKey(url)
                val tmp = File(dir, "$key.${android.os.Process.myPid()}.tmp")
                val dst = File(dir, "$key.js")
                tmp.writeBytes(bytes)
                if (!tmp.renameTo(dst)) {
                    dst.writeBytes(bytes)
                    tmp.delete()
                }
                if (etag.isNotEmpty() || lastModified.isNotEmpty()) {
                    File(dir, "$key.meta").writeText("$etag\n$lastModified", Charsets.UTF_8)
                }
                if (dst.isFile) {
                    memCache[url] = CachedEntry(null, nowMs, etag, lastModified, dst)
                }
            } catch (_: Throwable) {}
        }
        if (memCache[url] == null) {
            memCache[url] = CachedEntry(bytes, nowMs, etag, lastModified, null)
        }
    }

    fun interceptGameJsIfMatched(
        request: WebResourceRequest?,
        userAgent: String? = null,
        @Suppress("UNUSED_PARAMETER") cookieManager: CookieManager? = null,
        cacheDir: File? = null
    ): WebResourceResponse? {
        val url = request?.url?.toString() ?: return null
        if (url.startsWith("data:", true) || url.startsWith("blob:", true)) return null
        if (!GAME_JS_REGEX.containsMatchIn(url)) return null

        readEntry(url, cacheDir, maxAgeMs = FRESH_TTL_MS)?.let { fresh ->
            return WebResourceResponse("application/javascript", "utf-8", entryStream(fresh))
        }

        return synchronized(fetchLock) {
            withCrossProcessLock(cacheDir) {
                readEntry(url, cacheDir, maxAgeMs = FRESH_TTL_MS)?.let { fresh ->
                    return@withCrossProcessLock WebResourceResponse("application/javascript", "utf-8", entryStream(fresh))
                }
                val stale = readEntry(url, cacheDir, maxAgeMs = STALE_FALLBACK_TTL_MS)
                for (attempt in 0..1) {
                    var conn: HttpURLConnection? = null
                    try {
                        // Static public JS: never send account Cookie over direct socket (avoids real-IP/proxy session mismatch)
                        conn = (URL(url).openConnection() as HttpURLConnection).apply {
                            connectTimeout = 15000
                            readTimeout = 45000
                            instanceFollowRedirects = true
                            requestMethod = "GET"
                            val ua = userAgent ?: request.requestHeaders?.get("User-Agent")
                            if (!ua.isNullOrBlank()) setRequestProperty("User-Agent", ua)
                            if (stale != null) {
                                if (stale.etag.isNotEmpty()) setRequestProperty("If-None-Match", stale.etag)
                                if (stale.lastModified.isNotEmpty()) setRequestProperty("If-Modified-Since", stale.lastModified)
                            }
                            request.requestHeaders?.forEach { (k, v) ->
                                if (!k.equals("Accept-Encoding", true) && !k.equals("Cookie", true) && !k.equals("Authorization", true)) {
                                    setRequestProperty(k, v)
                                }
                            }
                            setRequestProperty("Accept-Encoding", "gzip")
                        }
                        val code = conn.responseCode
                        if (code == HttpURLConnection.HTTP_NOT_MODIFIED && stale != null) {
                            touchEntry(url, stale, cacheDir)
                            return@withCrossProcessLock WebResourceResponse("application/javascript", "utf-8", entryStream(stale))
                        }
                        if (code !in 200..299) {
                            if (attempt == 0) continue
                            return@withCrossProcessLock stale?.let {
                                WebResourceResponse("application/javascript", "utf-8", entryStream(it))
                            }
                        }
                        val etag = conn.getHeaderField("ETag").orEmpty().trim()
                        val lastMod = conn.getHeaderField("Last-Modified").orEmpty().trim()
                        val raw = readResponseText(conn)
                        val patched = patchGameScriptSource(raw)
                        val bytes = patched.toByteArray(Charsets.UTF_8)
                        writeCachedPatchedBytes(url, bytes, cacheDir, etag = etag, lastModified = lastMod)
                        return@withCrossProcessLock WebResourceResponse("application/javascript", "utf-8", ByteArrayInputStream(bytes))
                    } catch (_: Throwable) {
                        if (attempt == 0) continue
                    } finally {
                        try { conn?.disconnect() } catch (_: Throwable) {}
                    }
                }
                stale?.let {
                    WebResourceResponse("application/javascript", "utf-8", entryStream(it))
                }
            }
        }
    }

    /**
     * Pre-downloads and patches game.js once in the coordinator process so worker processes
     * (:slot1..8, :inspect) read the patched file directly from disk without heap spikes.
     */
    fun prewarmGameJsCache(gameUrl: String, cacheDir: File, forceCheck: Boolean = false): Boolean {
        val baseUrl = gameUrl.trim().ifBlank { return false }
        var resolvedJsUrl = ""
        var htmlConn: HttpURLConnection? = null
        try {
            htmlConn = (URL(baseUrl).openConnection() as HttpURLConnection).apply {
                connectTimeout = 10000
                readTimeout = 15000
                instanceFollowRedirects = true
                requestMethod = "GET"
                setRequestProperty("Accept-Encoding", "gzip")
            }
            if (htmlConn.responseCode in 200..299) {
                val html = readResponseText(htmlConn)
                val match = GAME_JS_SRC_REGEX.find(html)
                val rawSrc = match?.groupValues?.getOrNull(1)?.trim().orEmpty()
                if (rawSrc.isNotEmpty()) {
                    resolvedJsUrl = URI(baseUrl).resolve(rawSrc).toString()
                }
            }
        } catch (_: Throwable) {
        } finally {
            try { htmlConn?.disconnect() } catch (_: Throwable) {}
        }

        if (resolvedJsUrl.isBlank()) {
            resolvedJsUrl = try {
                val u = URI(baseUrl)
                val portPart = if (u.port > 0) ":${u.port}" else ""
                "${u.scheme}://${u.host}$portPart/app/game.js?v=622"
            } catch (_: Throwable) {
                return false
            }
        }

        return synchronized(fetchLock) {
            withCrossProcessLock(cacheDir) {
                if (!forceCheck && readEntry(resolvedJsUrl, cacheDir, maxAgeMs = FRESH_TTL_MS) != null) {
                    return@withCrossProcessLock true
                }
                val stale = readEntry(resolvedJsUrl, cacheDir, maxAgeMs = STALE_FALLBACK_TTL_MS)
                var conn: HttpURLConnection? = null
                try {
                    conn = (URL(resolvedJsUrl).openConnection() as HttpURLConnection).apply {
                        connectTimeout = 15000
                        readTimeout = 45000
                        instanceFollowRedirects = true
                        requestMethod = "GET"
                        setRequestProperty("Accept-Encoding", "gzip")
                        if (stale != null) {
                            if (stale.etag.isNotEmpty()) setRequestProperty("If-None-Match", stale.etag)
                            if (stale.lastModified.isNotEmpty()) setRequestProperty("If-Modified-Since", stale.lastModified)
                        }
                    }
                    val code = conn.responseCode
                    if (code == HttpURLConnection.HTTP_NOT_MODIFIED && stale != null) {
                        touchEntry(resolvedJsUrl, stale, cacheDir)
                        return@withCrossProcessLock true
                    }
                    if (code in 200..299) {
                        val etag = conn.getHeaderField("ETag").orEmpty().trim()
                        val lastMod = conn.getHeaderField("Last-Modified").orEmpty().trim()
                        val raw = readResponseText(conn)
                        val patched = patchGameScriptSource(raw)
                        val bytes = patched.toByteArray(Charsets.UTF_8)
                        writeCachedPatchedBytes(resolvedJsUrl, bytes, cacheDir, etag = etag, lastModified = lastMod)
                        return@withCrossProcessLock true
                    }
                } catch (_: Throwable) {
                } finally {
                    try { conn?.disconnect() } catch (_: Throwable) {}
                }
                stale != null
            }
        }
    }

    fun patchGameScriptSource(code: String): String {
        var patched = code.replace("\r\n", "\n")

        val isSatThuHelper = """
var __vlmIsSatThu = (s) => Boolean(s && (s.sat || s.satG || /sát thủ/i.test(s.n || "") || /^hộ vệ\s*·/i.test(s.n || "")));
var __vlmDoingSatThu = () => !!l.sat && !l.dg && !l.tower && !l.battlefield;
""".trimStart()

        val oDAnchor = "  const A = l.P,\n    n = _1().filter(target => !(typeof arenaSimulator !== \"undefined\" && arenaSimulator?.isHidden?.(target)));\n  if (!n.length) return 0.3;"
        val oDRepl = "  const A = l.P,\n" +
            "    n = _1().filter(target => !(typeof arenaSimulator !== \"undefined\" && arenaSimulator?.isHidden?.(target)) && (__vlmDoingSatThu() || !__vlmIsSatThu(target)));\n" +
            "  if (!n.length) { if (l.moveTo && !__vlmDoingSatThu() && __vlmIsSatThu(l.moveTo)) l.moveTo = null; return 0.3; }"
        if (patched.contains(oDAnchor)) {
            patched = patched.replace(oDAnchor, oDRepl)
        }

        val qsSatAnchor = "  if (A && (A.sat || A.satG)) return !0;"
        val qsSatRepl = "  if (A && (A.sat || A.satG)) return __vlmDoingSatThu();"
        if (patched.contains(qsSatAnchor)) {
            patched = patched.replace(qsSatAnchor, qsSatRepl)
        }

        val iDAnchor = "  let a = A,\n    i = !1;"
        val iDRepl = "  let a = __vlmDoingSatThu() ? A : A.filter((w) => !__vlmIsSatThu(w)),\n    i = !1;\n  if (!a.length) a = A;"
        if (patched.contains(iDAnchor)) {
            patched = patched.replace(iDAnchor, iDRepl)
        }

        val questAnchor = "if (n && o.mode === \"quest\" && typeof Qs == \"function\") {"
        val questRepl = "if (n && (window.__VLM_TARGET_PRIO__ === \"quest\" || (window.__VLM_TARGET_PRIO__ !== \"boss\" && o.mode === \"quest\")) && typeof Qs == \"function\") {"
        if (patched.contains(questAnchor)) {
            patched = patched.replace(questAnchor, questRepl)
        }

        val questConcatAnchor = "((a = w.length ? u.concat(w) : u), (i = !0));"
        val questConcatRepl = "((a = window.__VLM_TARGET_PRIO__ === \"quest\" ? u : (w.length ? u.concat(w) : u)), (i = !0));"
        if (patched.contains(questConcatAnchor)) {
            patched = patched.replace(questConcatAnchor, questConcatRepl)
        }

        val jdAnchor = "var jd = () => (o.tgtPri === \"near\" ? \"near\" : o.tgtPri || o.bossFirst ? \"hk\" : \"near\");"
        val jdRepl = isSatThuHelper +
            "var jd = () => { const p = window.__VLM_TARGET_PRIO__; if (p === \"boss\") return \"boss3tier\"; if (p === \"quest\") return \"near\"; if (p === \"near\") return \"near\"; return (o.tgtPri === \"near\" ? \"near\" : o.tgtPri || o.bossFirst ? \"hk\" : \"near\"); };"
        if (patched.contains(jdAnchor)) {
            patched = patched.replace(jdAnchor, jdRepl)
        }

        val jDAnchor = "  hk: (s) => (s.goldBoss ? 2 : s.cls === \"boss\" ? 1 : 0),"
        val jDRepl = "  boss3tier: (s) => (s.goldBoss ? 3 : s.cls === \"boss\" ? 2 : s.cls === \"elite\" ? 1 : 0),\n  hk: (s) => (s.goldBoss ? 2 : s.cls === \"boss\" ? 1 : 0),"
        if (patched.contains(jDAnchor)) {
            patched = patched.replace(jDAnchor, jDRepl)
        }

        val compAnchor = "if (inReach && actor.t <= 1e-9) {"
        val compRepl = "if (inReach && actor.t <= 1e-9 && !window.__VLM_VA_BLOCK_COMPANION__) {"
        if (patched.contains(compAnchor)) {
            patched = patched.replace(compAnchor, compRepl)
        }

        val towerKiteHelper = """
window.__VLM_GAME_PATCHED__ = true;
window.__VLM_TOWER_KITE_NATIVE__ = true;
var __vlmGetTowerCorners = function () {
  const g = typeof Z0 !== "undefined" && Z0 ? Z0.g : null;
  const key = (typeof Z0 !== "undefined" && Z0 && Z0.key) || (g ? (g.gw + "x" + g.gh) : "default");
  if (l.__vlmCornerCache && l.__vlmCornerCache.key === key && l.__vlmCornerCache.corners.length === 4) {
    return l.__vlmCornerCache.corners;
  }
  const canPlace = (x, y) => {
    if (typeof wt !== "function") return true;
    return wt(x, y) && wt(x + 14, y) && wt(x - 14, y) && wt(x, y + 8) && wt(x, y - 8);
  };
  let corners = [];
  if (g && g.ok && g.gw > 0 && g.gh > 0) {
    let sumX = 0, sumY = 0, cnt = 0;
    let minY = 1e9, maxY = -1, minX = 1e9, maxX = -1;
    let minSum = 1e9, maxSum = -1e9, minDiff = 1e9, maxDiff = -1e9;
    let ptT = null, ptB = null, ptL = null, ptR = null;
    let ptTL = null, ptTR = null, ptBL = null, ptBR = null;
    for (let r = 0; r < g.gh; r++) {
      const rowOff = r * g.gw;
      const y = (r + 0.5) * g.ch;
      for (let c = 0; c < g.gw; c++) {
        if (g.ok[rowOff + c] !== 1) continue;
        const x = (c + 0.5) * g.cw;
        sumX += x; sumY += y; cnt++;
        if (y < minY) { minY = y; ptT = { x, y }; }
        if (y > maxY) { maxY = y; ptB = { x, y }; }
        if (x < minX) { minX = x; ptL = { x, y }; }
        if (x > maxX) { maxX = x; ptR = { x, y }; }
        if (x + y < minSum) { minSum = x + y; ptTL = { x, y }; }
        if (x + y > maxSum) { maxSum = x + y; ptBR = { x, y }; }
        if (x - y < minDiff) { minDiff = x - y; ptBL = { x, y }; }
        if (x - y > maxDiff) { maxDiff = x - y; ptTR = { x, y }; }
      }
    }
    if (cnt > 0) {
      const cx = sumX / cnt, cy = sumY / cnt;
      const isDiamond = ptT && ptB && ptL && ptR &&
        Math.hypot(ptT.x - ptL.x, ptT.y - ptL.y) >= 200 &&
        Math.hypot(ptB.x - ptR.x, ptB.y - ptR.y) >= 200 &&
        Math.hypot(ptT.x - ptR.x, ptT.y - ptR.y) >= 200;
      const raw = isDiamond ? [ptT, ptR, ptB, ptL] : [ptTL, ptTR, ptBR, ptBL];
      corners = raw.filter(Boolean).map((p) => {
        const dx = cx - p.x, dy = cy - p.y;
        const len = Math.hypot(dx, dy) || 1;
        const ux = dx / len, uy = dy / len;
        for (const stepIn of [20, 32, 48, 64, 80]) {
          const tx = p.x + ux * stepIn, ty = p.y + uy * stepIn;
          if (canPlace(tx, ty)) return { x: Math.round(tx), y: Math.round(ty) };
        }
        return { x: Math.round(p.x + ux * 32), y: Math.round(p.y + uy * 32) };
      });
    }
  }
  if (corners.length < 4) {
    const bw = (typeof O0 !== "undefined" && O0 && O0.w) || (Z0 && Z0.bounds && Z0.bounds.w) || 3584;
    const bh = (typeof O0 !== "undefined" && O0 && O0.h) || (Z0 && Z0.bounds && Z0.bounds.h) || 3584;
    const padX = Math.min(180, bw * 0.14), padY = Math.min(180, bh * 0.14);
    corners = [
      { x: Math.round(bw * 0.5), y: Math.round(padY) },
      { x: Math.round(bw - padX), y: Math.round(bh * 0.5) },
      { x: Math.round(bw * 0.5), y: Math.round(bh - padY) },
      { x: Math.round(padX), y: Math.round(bh * 0.5) }
    ];
  }
  l.__vlmCornerCache = { key, corners };
  return corners;
};

var __vlmGetTowerArena = function () {
  const g = typeof Z0 !== "undefined" && Z0 ? Z0.g : null;
  const key = (typeof Z0 !== "undefined" && Z0 && Z0.key) || (g ? (g.gw + "x" + g.gh) : "default");
  if (l.__vlmArenaCache && l.__vlmArenaCache.key === key) {
    return l.__vlmArenaCache;
  }
  let cx = null, cy = null, wallIsoR = 900;
  if (g && g.ok && g.gw > 0 && g.gh > 0) {
    let sumX = 0, sumY = 0, cnt = 0;
    for (let r = 0; r < g.gh; r++) {
      const rowOff = r * g.gw;
      const y = (r + 0.5) * g.ch;
      for (let c = 0; c < g.gw; c++) {
        if (g.ok[rowOff + c] !== 1) continue;
        sumX += (c + 0.5) * g.cw;
        sumY += y;
        cnt++;
      }
    }
    if (cnt > 0) {
      cx = sumX / cnt;
      cy = sumY / cnt;
      let minWallIso = Infinity;
      for (let r = 0; r < g.gh; r++) {
        const rowOff = r * g.gw;
        const y = (r + 0.5) * g.ch;
        for (let c = 0; c < g.gw; c++) {
          if (g.ok[rowOff + c] === 1) continue;
          const x = (c + 0.5) * g.cw;
          const dIso = Math.hypot(x - cx, (y - cy) * 2) / QA;
          if (dIso < minWallIso) minWallIso = dIso;
        }
      }
      if (Number.isFinite(minWallIso) && minWallIso > 120) wallIsoR = minWallIso;
    }
  }
  if (cx == null || cy == null) {
    const fw = (typeof O0 !== "undefined" && O0 && O0.w) ? O0.w * 0.5 : 1792;
    const fh = (typeof O0 !== "undefined" && O0 && O0.h) ? O0.h * 0.5 : 1792;
    if (typeof X0 === "function") {
      const resolved = X0(fw, fh);
      cx = resolved && Number.isFinite(resolved[0]) ? resolved[0] : fw;
      cy = resolved && Number.isFinite(resolved[1]) ? resolved[1] : fh;
    } else {
      cx = fw;
      cy = fh;
    }
  }
  const arena = { key, cx, cy, wallIsoR };
  l.__vlmArenaCache = arena;
  return arena;
};

var __vlmIsSafeTowerPos = function (x, y) {
  const arena = __vlmGetTowerArena();
  if (q0({ x, y }, { x: arena.cx, y: arena.cy }) > Math.max(220, arena.wallIsoR - 140)) return false;
  if (typeof wt === "function") {
    if (!wt(x, y)) return false;
    if (!wt(x + 26, y) || !wt(x - 26, y) || !wt(x, y + 16) || !wt(x, y - 16)) return false;
  }
  return true;
};

var __vlmTowerAuthMode = function () {
  return {
    auth: typeof localEquipmentSourceAuthoritative === "function" && localEquipmentSourceAuthoritative(),
    pred: typeof localEquipmentSourcePredicting === "function" && localEquipmentSourcePredicting()
  };
};

var __vlmBlockTowerMount = function () {
  const km = window.__VLM_TOWER_KITE__ || "auto";
  if (!l.tower || l.town || km === "off" || km === "corner") return false;
  const ms = l.P && l.P.main;
  return Boolean(ms && typeof T !== "undefined" && T[ms.id] && typeof E3 === "function" && !E3(T[ms.id], true));
};

var __vlmClearOwnMoveTarget = function () {
  if (typeof Y !== "undefined" && Y && Y.__vlmAutoTarget) {
    Y.target = null;
    Y.tmp = false;
    Y.__vlmAutoTarget = false;
  }
};

var __vlmSetAuthMoveTarget = function (x, y) {
  if (typeof Y !== "undefined" && Y) {
    Y.target = { x: Math.round(x), y: Math.round(y) };
    Y.tmp = true;
    Y.__vlmAutoTarget = true;
  }
};

var __vlmTowerKiteStep = function (dt) {
  const kiteMode = window.__VLM_TOWER_KITE__ || "auto";
  if (kiteMode === "off" || !l.tower || l.town || l.dg || l.battlefield || l.deadT > 0 || l.stunT > 0) {
    window.__vlmOrbitTowerActive = false;
    if (!l.__vlmVaState) __vlmClearOwnMoveTarget();
    l.__vlmKiteGoal = null;
    return;
  }
  if (typeof Y !== "undefined" && Y) {
    if (Y.__vlmAutoTarget && !Y.target) {
      Y.tmp = false;
      Y.__vlmAutoTarget = false;
    }
    const userMoving = (Y.active && Y.moved) ||
      (typeof T1 !== "undefined" && (T1.v[0] || T1.v[1])) ||
      !!(Y.keys && (Y.keys.ArrowRight || Y.keys.d || Y.keys.ArrowLeft || Y.keys.a || Y.keys.ArrowDown || Y.keys.s || Y.keys.ArrowUp || Y.keys.w)) ||
      (Y.target && !Y.__vlmAutoTarget && Math.hypot(Y.target.x - v.x, Y.target.y - v.y) >= 6);
    if (userMoving) {
      window.__vlmOrbitTowerActive = false;
      Y.__vlmAutoTarget = false;
      l.__vlmKiteGoal = null;
      return;
    }
  }
  const authMode = __vlmTowerAuthMode();
  const live = _1().filter((e) => !e.dead && e.hp > 0);
  if (kiteMode === "corner") {
    window.__vlmOrbitTowerActive = false;
    if (${'$'}1() || hA() || actorActionLocked(v)) return;
    const corners = __vlmGetTowerCorners();
    if (!corners.length) return;
    const mapKey = (typeof Z0 !== "undefined" && Z0 && Z0.key) || "tower";
    if (l.__vlmCornerKey !== mapKey || l.__vlmCornerIdx == null || !corners[l.__vlmCornerIdx]) {
      let bestIdx = 0;
      let bestScore = Infinity;
      for (let i = 0; i < corners.length; i++) {
        const c = corners[i];
        let sc = Math.hypot(c.x - v.x, c.y - v.y);
        for (const e of live) {
          if (Math.hypot(e.x - c.x, e.y - c.y) < 160) sc += 220;
        }
        if (sc < bestScore) {
          bestScore = sc;
          bestIdx = i;
        }
      }
      l.__vlmCornerIdx = bestIdx;
      l.__vlmCornerKey = mapKey;
    }
    const corner = corners[l.__vlmCornerIdx];
    const distCorner = Math.hypot(corner.x - v.x, corner.y - v.y);
    if (live.length) {
      const mainSkillC = l.P && l.P.main;
      const rawReachC = mainSkillC
        ? (mainSkillC.geo && mainSkillC.geo.k === "self" ? (mainSkillC.geo.r || mainSkillC.rad) : mainSkillC.rad)
        : 140;
      const effSkillRC = Math.max(85, rawReachC || 180);
      let minDC = Infinity;
      for (const e of live) {
        const d = q0(v, e);
        if (d < minDC) minDC = d;
      }
      if (minDC > effSkillRC * 0.96 && (l.clock || 0) - (l.tgtHitT || 0) >= 4.5) {
        __vlmClearOwnMoveTarget();
        l.moveTo = null;
        return;
      }
    }
    if (distCorner <= 18) {
      __vlmClearOwnMoveTarget();
      l.moveTo = null;
      return;
    }
    l.moveTo = null;
    if (authMode.auth) {
      __vlmSetAuthMoveTarget(corner.x, corner.y);
      if (!authMode.pred) return;
    }
    const stepC = 150 * Ra() * dt;
    const bx = v.x, by = v.y;
    if (typeof wa === "function") wa(v, corner.x, corner.y, stepC);
    if (Math.hypot(v.x - bx, v.y - by) < 0.1 && typeof gt === "function") {
      const uxC = (corner.x - v.x) / distCorner;
      const uyC = (corner.y - v.y) / distCorner;
      gt(v, v.x + uxC * stepC, v.y + uyC * stepC);
    }
    const dxC = corner.x - v.x;
    v.face = dxC >= 0 ? 1 : -1;
    if (typeof kn === "function" && v.act !== "at") v.dir = kn(dxC, corner.y - v.y);
    return;
  }

  window.__vlmOrbitTowerActive = live.length > 0;

  const arena = __vlmGetTowerArena();
  const arenaCx = arena.cx;
  const arenaCy = arena.cy;
  const dCenterNow = q0(v, { x: arenaCx, y: arenaCy });

  const mainSkill = l.P && l.P.main;
  const rawReach = mainSkill
    ? (mainSkill.geo && mainSkill.geo.k === "self" ? (mainSkill.geo.r || mainSkill.rad) : mainSkill.rad)
    : 140;

  let isRanged = false;
  if (kiteMode === "melee") isRanged = false;
  else if (kiteMode === "ranged") isRanged = true;
  else isRanged = mainSkill ? (!mainSkill.melee && rawReach >= 130) : (window.__VLM_COMBAT_RANGE__ !== "MELEE");

  // Với cận chiến: giữ nguyên nhịp Hit & Run, khi sắp ra chiêu thì dừng chạy để áp sát đánh
  if (live.length > 0 && !isRanged && l.atkT <= 0.08) {
    __vlmClearOwnMoveTarget();
    l.__vlmKiteGoal = null;
    return;
  }

  if (typeof Y !== "undefined" && Y && Y.__vlmAutoTarget && Y.target) {
    const remOwn = Math.hypot(Y.target.x - v.x, Y.target.y - v.y);
    const goalAge = (l.clock || 0) - (l.__vlmKiteGoalAt || 0);
    const staleBetweenFloors = !live.length && (dCenterNow <= 220 || Math.hypot(Y.target.x - arenaCx, Y.target.y - arenaCy) > 60);
    if (remOwn < 14 || goalAge >= 2.4 || goalAge < -0.5 || staleBetweenFloors) {
      __vlmClearOwnMoveTarget();
      l.__vlmKiteGoal = null;
      if (remOwn < 14 && live.length > 0) {
        l.__vlmKiteLastEndAt = l.clock || 0;
        l.__vlmKiteLastHitRef = l.tgtHitT || 0;
        return;
      }
    } else if (!actorActionLocked(v)) {
      if (l.__vlmKiteLastX == null) {
        l.__vlmKiteLastX = v.x;
        l.__vlmKiteLastY = v.y;
      }
      l.__vlmKiteStuckT = (l.__vlmKiteStuckT || 0) + dt;
      if (l.__vlmKiteStuckT >= 0.55) {
        const movedS = Math.hypot(v.x - l.__vlmKiteLastX, v.y - l.__vlmKiteLastY);
        l.__vlmKiteLastX = v.x;
        l.__vlmKiteLastY = v.y;
        l.__vlmKiteStuckT = 0;
        if (movedS < 6) {
          l.__vlmKiteDir = -(l.__vlmKiteDir || 1);
          l.__vlmKiteFlipT = l.clock || 0;
          l.__vlmKiteEscapeT = 0.7;
          __vlmClearOwnMoveTarget();
          l.__vlmKiteGoal = null;
        } else {
          return;
        }
      } else {
        return;
      }
    } else {
      return;
    }
  }

  if (${'$'}1() || hA() || actorActionLocked(v)) return;
  if (l.__vlmKiteEscapeT > 0) l.__vlmKiteEscapeT = Math.max(0, l.__vlmKiteEscapeT - dt);

  if (!live.length) {
    if (dCenterNow > 220) {
      const dxC = arenaCx - v.x;
      const dyC = arenaCy - v.y;
      const distC = Math.hypot(dxC, dyC);
      if (distC >= 14) {
        l.__vlmKiteGoal = { x: arenaCx, y: arenaCy, at: l.clock || 0 };
        l.__vlmKiteGoalAt = l.clock || 0;
        l.__vlmKiteLastX = v.x;
        l.__vlmKiteLastY = v.y;
        l.__vlmKiteStuckT = 0;
        __vlmSetAuthMoveTarget(arenaCx, arenaCy);
        return;
      }
    }
    __vlmClearOwnMoveTarget();
    l.__vlmKiteGoal = null;
    return;
  }

  if (l.mounted && __vlmBlockTowerMount() && (l.rideCd || 0) <= 0 && typeof Ka === "function") {
    Ka(false, true);
  }

  let sumX = 0, sumY = 0, minD = Infinity, nearest = live[0], maxMReach = 60;
  for (const e of live) {
    sumX += e.x;
    sumY += e.y;
    const d = q0(v, e);
    const mr = e.ranged ? (e.reach || 200) : Math.max(((e.r || 17) + 24) / QA, Math.min(e.reach || 0, 90));
    if (d < minD) {
      minD = d;
      nearest = e;
      maxMReach = mr;
    }
  }

  const focusTgt = (l.tgt && !l.tgt.dead && l.tgt.hp > 0 && live.includes(l.tgt)) ? l.tgt : nearest;
  const cx = sumX / live.length;
  const cy = sumY / live.length;

  const effSkillR = Math.max(135, rawReach || 220);
  const orbitR = isRanged
    ? Math.max(105, Math.min(effSkillR * 0.85, Math.max(maxMReach + 55, effSkillR * 0.72)))
    : Math.max(95, Math.min(145, maxMReach + 42));
  const safeMin = isRanged
    ? Math.min(orbitR - 12, maxMReach + 34)
    : Math.max(70, maxMReach + 22);

  const ringR = isRanged
    ? Math.min(arena.wallIsoR * 0.40, Math.max(290, Math.min(355, effSkillR * 1.25)))
    : Math.min(arena.wallIsoR * 0.34, Math.max(210, Math.min(265, orbitR * 1.85)));
  const homeMaxR = Math.min(arena.wallIsoR - 240, ringR + 115);
  const chaseStray = (l.clock || 0) - (l.tgtHitT || 0) >= 4.0 && q0(v, focusTgt) > effSkillR * 0.96;
  const effHomeMaxR = chaseStray ? arena.wallIsoR - 180 : homeMaxR;

  // Neo tâm vòng tròn chặt quanh trung tâm thật của bản đồ (tránh bị kéo sát tường qua nhiều tầng)
  let ox, oy;
  if (!chaseStray) {
    const packX = focusTgt.x * 0.6 + cx * 0.4;
    const packY = focusTgt.y * 0.6 + cy * 0.4;
    let offX = (packX - arenaCx) * 0.15;
    let offY = (packY - arenaCy) * 0.15;
    const offIso = Math.hypot(offX, offY * 2) / QA;
    const maxOffIso = Math.min(85, arena.wallIsoR * 0.10);
    if (offIso > maxOffIso && offIso > 0) {
      const sc = maxOffIso / offIso;
      offX *= sc;
      offY *= sc;
    }
    ox = arenaCx + offX;
    oy = arenaCy + offY;
  } else {
    ox = (arenaCx + focusTgt.x) * 0.5;
    oy = (arenaCy + focusTgt.y) * 0.5;
  }

  // Nếu quái áp sát quá gần vòng nguy hiểm, không để l.moveTo kéo nhân vật lao thẳng vào quái
  if (isRanged && l.moveTo && minD < safeMin && q0(v, focusTgt) <= effSkillR * 0.94) {
    l.moveTo = null;
  }

  // Chỉ di chuyển né vòng khi quái áp sát mức nguy hiểm cao hoặc dạt khỏi vùng trung tâm;
  // sau mỗi bước né luôn đảm bảo đánh ít nhất 1 chiêu (trừ khi quái áp sát quá gần)
  const dangerR = isRanged
    ? (nearest.ranged
      ? Math.min(effSkillR * 0.65, Math.max(115, safeMin * 0.72))
      : Math.max(115, Math.min(155, maxMReach + 65)))
    : safeMin;
  if (isRanged) {
    const nowC = l.clock || 0;
    const sinceEnd = nowC - (l.__vlmKiteLastEndAt || -99);
    const hitSinceLastStride = (l.tgtHitT || 0) > (l.__vlmKiteLastHitRef || -1) + 0.01;
    const pointBlank = minD < Math.max(62, maxMReach + 12);
    if (!hitSinceLastStride && sinceEnd < 1.15 && !pointBlank && !chaseStray) {
      __vlmClearOwnMoveTarget();
      l.__vlmKiteGoal = null;
      return;
    }
    if (minD >= dangerR && dCenterNow <= homeMaxR && !chaseStray) {
      __vlmClearOwnMoveTarget();
      l.__vlmKiteGoal = null;
      return;
    }
  } else if (minD >= dangerR && dCenterNow <= homeMaxR && !chaseStray) {
    __vlmClearOwnMoveTarget();
    l.__vlmKiteGoal = null;
    return;
  }

  l.__vlmKiteDir = l.__vlmKiteDir || 1;
  l.__vlmKiteFlipT = l.__vlmKiteFlipT || 0;
  l.__vlmKiteStuckT = l.__vlmKiteStuckT || 0;

  let goalX = null, goalY = null;
  if (goalX == null) {
    const ix = (v.x - ox) / QA;
    const iy = ((v.y - oy) * 2) / QA;
    const baseAng = Math.atan2(iy, ix);
    const targetStepPx = isRanged ? 275 : 165;
    const pxPerRad = ringR * QA * Math.hypot(Math.sin(baseAng), 0.5 * Math.cos(baseAng));
    const stepAng = Math.max(0.85, Math.min(1.60, targetStepPx / Math.max(70, pxPerRad)));
    const outerR = Math.min(effHomeMaxR - 20, ringR + 65);
    const desiredR = minD < safeMin ? Math.min(outerR, ringR + 35) : ringR;
    const dir = l.__vlmKiteDir;

    const candidates = [
      { tx: ox + Math.cos(baseAng + dir * stepAng) * desiredR * QA, ty: oy + Math.sin(baseAng + dir * stepAng) * desiredR * QA * 0.5, dir: dir, bias: 22 },
      { tx: ox + Math.cos(baseAng + dir * Math.min(1.75, stepAng * 1.15)) * outerR * QA, ty: oy + Math.sin(baseAng + dir * Math.min(1.75, stepAng * 1.15)) * outerR * QA * 0.5, dir: dir, bias: 14 },
      { tx: ox + Math.cos(baseAng + dir * (stepAng * 0.78)) * desiredR * QA, ty: oy + Math.sin(baseAng + dir * (stepAng * 0.78)) * desiredR * QA * 0.5, dir: dir, bias: 8 },
      { tx: ox + Math.cos(baseAng - dir * stepAng) * desiredR * QA, ty: oy + Math.sin(baseAng - dir * stepAng) * desiredR * QA * 0.5, dir: -dir, bias: 2 },
      { tx: ox + Math.cos(baseAng - dir * Math.min(1.75, stepAng * 1.15)) * outerR * QA, ty: oy + Math.sin(baseAng - dir * Math.min(1.75, stepAng * 1.15)) * outerR * QA * 0.5, dir: -dir, bias: -2 }
    ];

    // Ứng viên kéo cong về vùng trung tâm bản đồ nếu đang dạt ra xa tâm hoặc bị kẹt
    const toCx = arenaCx - v.x;
    const toCy = arenaCy - v.y;
    const toCDist = Math.hypot(toCx, toCy) || 1;
    const retAng = Math.atan2(toCy, toCx) + dir * 0.35;
    const retDist = Math.min(targetStepPx, Math.max(60, toCDist));
    candidates.push({
      tx: v.x + Math.cos(retAng) * retDist,
      ty: v.y + Math.sin(retAng) * retDist,
      dir: dir,
      bias: dCenterNow > homeMaxR || l.__vlmKiteEscapeT > 0 ? 36 : -8
    });

    let best = null;
    let bestScore = -1e9;
    const maxSkillCap = isRanged ? effSkillR * 0.95 : orbitR * 1.3;

    for (const c of candidates) {
      const tx = c.tx;
      const ty = c.ty;
      if (typeof wt === "function" && !wt(tx, ty)) continue;
      if (typeof ${'$'}5 === "function" && !${'$'}5(v.x, v.y, tx, ty)) continue;

      let score = c.bias;
      if (__vlmIsSafeTowerPos(tx, ty)) score += 45;
      else score -= 60;

      let segMinD = Infinity;
      for (const frac of [0.35, 0.65, 1.0]) {
        const px = v.x + (tx - v.x) * frac;
        const py = v.y + (ty - v.y) * frac;
        for (const e of live) {
          const d = q0({ x: px, y: py }, e);
          if (d < segMinD) segMinD = d;
        }
      }
      if (segMinD >= safeMin) score += 48;
      else score -= (safeMin - segMinD) * 2.2;

      const dCandCenter = q0({ x: tx, y: ty }, { x: arenaCx, y: arenaCy });
      if (dCandCenter <= effHomeMaxR) score += 65 - Math.abs(dCandCenter - ringR) * 0.12;
      else score -= 130 + (dCandCenter - effHomeMaxR) * 1.4;

      const stepPx = Math.hypot(tx - v.x, ty - v.y);
      if (stepPx >= targetStepPx * 0.72) score += 24;
      else if (stepPx < targetStepPx * 0.45) score -= 40;

      const dFoc = q0({ x: tx, y: ty }, focusTgt);
      if (dFoc <= maxSkillCap) score += 12;
      else score -= Math.min(35, (dFoc - maxSkillCap) * 0.15);

      if (score > bestScore) {
        bestScore = score;
        best = { tx, ty, dir: c.dir };
      }
    }

    if (best) {
      if (best.dir !== l.__vlmKiteDir && (l.clock || 0) - l.__vlmKiteFlipT > 0.7) {
        l.__vlmKiteDir = best.dir;
        l.__vlmKiteFlipT = l.clock || 0;
      }
      goalX = best.tx;
      goalY = best.ty;
    } else {
      const toDist = Math.hypot(arenaCx - v.x, arenaCy - v.y) || 1;
      const pullDist = Math.min(targetStepPx, toDist);
      goalX = v.x + ((arenaCx - v.x) / toDist) * pullDist;
      goalY = v.y + ((arenaCy - v.y) / toDist) * pullDist;
    }

    const distCheck = Math.hypot(goalX - v.x, goalY - v.y);
    if (distCheck < 4) {
      __vlmClearOwnMoveTarget();
      l.__vlmKiteGoal = null;
      return;
    }
    l.__vlmKiteGoal = { x: goalX, y: goalY, at: l.clock || 0 };
    l.__vlmKiteGoalAt = l.clock || 0;
    l.__vlmKiteLastX = v.x;
    l.__vlmKiteLastY = v.y;
    l.__vlmKiteStuckT = 0;

    __vlmSetAuthMoveTarget(goalX, goalY);
    return;
  }
};
""".trimIndent()

        val buffBridgeHelper = """
window.__VLM_GAME_BUFFS__ = {
  getState: function () {
    if (typeof o === "undefined" || !o || !o.fac) return null;
    const now = Date.now();
    const buf = o.buf || {};
    const remSec = function (k) {
      const e = buf[k];
      return e && e.until > now ? Math.max(0, Math.round((e.until - now) / 1000)) : 0;
    };
    const countInv = function (k) {
      if (!Array.isArray(o.inv)) return 0;
      let total = 0;
      for (const it of o.inv) {
        if (it && it.ktc && it.ktc.k === k) total += (it.ktc.c | 0);
      }
      return total;
    };
    return {
      ttRem: remSec("tt"),
      tt2Rem: remSec("tt2"),
      luckRem: remSec("luck"),
      ttCount: countInv("tt"),
      ttspCount: countInv("ttsp"),
      qhtCount: countInv("qht")
    };
  },
  useBuffBottle: function (itemKey) {
    if (typeof o === "undefined" || !o || !o.fac || !Array.isArray(o.inv)) {
      return { ok: false, reason: "no_char" };
    }
    if (typeof localTownOnlyEnabled === "function" && localTownOnlyEnabled() && typeof localTownReady === "function" && !localTownReady() &&
        !(typeof localTownCombatTokens !== "undefined" && localTownCombatTokens && typeof localTownCombatTokens.has === "function" && localTownCombatTokens.has(itemKey))) {
      return { ok: false, reason: "need_town" };
    }
    if ((typeof localRewardBusy !== "undefined" && localRewardBusy) ||
        (typeof localRewardPending === "function" && localRewardPending()) ||
        (window.localGameStorage && window.localGameStorage.frozen) ||
        (typeof localEquipmentJobs !== "undefined" && localEquipmentJobs && localEquipmentJobs.size > 0)) {
      return { ok: false, reason: "reward_busy" };
    }
    if (typeof c6 !== "function") return { ok: false, reason: "no_fn" };
    const item = o.inv.find(function (a) {
      return a && a.ktc && a.ktc.k === itemKey && (a.ktc.c | 0) > 0;
    });
    if (!item) return { ok: false, reason: "empty" };
    return { ok: !!c6(item) };
  },
  buyAndUseFromKtc: async function (itemKey, reqQty) {
    if (typeof o === "undefined" || !o || !o.fac) {
      return { ok: false, reason: "no_char" };
    }
    if ((itemKey === "tt" || itemKey === "ttsp" || itemKey === "qht") &&
        typeof localTownOnlyEnabled === "function" && localTownOnlyEnabled() && typeof localTownReady === "function" && !localTownReady()) {
      return { ok: false, reason: "need_town" };
    }
    if (window.__vlmKtcBuyBusy) return { ok: false, reason: "busy" };
    if (typeof localRewardBusy !== "undefined" && localRewardBusy) return { ok: false, reason: "reward_busy" };
    if (typeof localRewardPending === "function" && localRewardPending()) return { ok: false, reason: "reward_pending" };
    if (window.localGameStorage && window.localGameStorage.frozen) return { ok: false, reason: "storage_frozen" };
    if (typeof J0 === "undefined" || (typeof Ba !== "function" && typeof u6 !== "function")) {
      return { ok: false, reason: "no_fn" };
    }
    const entry = J0.find(function (x) {
      return x && x.k === itemKey;
    });
    if (!entry) return { ok: false, reason: "not_found" };
    const inShop = typeof e5 !== "undefined" && Array.isArray(e5)
      ? e5.some(function (cat) {
          return Array.isArray(cat[1]) && cat[1].includes(itemKey);
        })
      : false;
    if (entry.hide || !inShop || !(entry.knb > 0 || entry.gold > 0)) {
      return { ok: false, reason: "not_in_ktc" };
    }
    if (typeof es === "function" && !es(entry)) {
      return { ok: false, reason: "restricted" };
    }
    const want = Math.max(1, Math.min(100, Math.floor(Number(reqQty) || 1)));
    const affordable = entry.knb
      ? Math.floor((o.knb || 0) / entry.knb)
      : Math.floor((o.gold || 0) / entry.gold);
    const actualQty = Math.min(want, affordable);
    if (actualQty <= 0) {
      return { ok: false, reason: "not_enough_currency" };
    }
    if (typeof ie === "function" && !ie(entry, actualQty)) {
      return { ok: false, reason: "cannot_buy" };
    }
    window.__vlmKtcBuyBusy = true;
    try {
      if (entry.knb && typeof Ba === "function" && window.localGameAuth && window.localGameStorage) {
        const beforeQty = typeof E4 === "function" ? E4(itemKey) : 0;
        const res = await Ba(itemKey, actualQty);
        const afterQty = typeof E4 === "function" ? E4(itemKey) : beforeQty;
        const delta = Math.max(0, afterQty - beforeQty);
        return { ok: Boolean(res || delta > 0), bought: delta || (res ? actualQty : 0) };
      }
      const bought = entry.knb && typeof AB === "function" && !window.localGameAuth
        ? await AB(entry.knb * actualQty, function () {
            return u6(itemKey, actualQty, true);
          }, "KTC " + itemKey)
        : (entry.knb && typeof Ba === "function" ? await Ba(itemKey, actualQty) : u6(itemKey, actualQty, true));
      return { ok: Boolean(bought && (typeof bought !== "number" || bought > 0)), bought: typeof bought === "number" ? bought : (bought ? actualQty : 0) };
    } catch (err) {
      return { ok: false, reason: String(err && err.message ? err.message : err) };
    } finally {
      window.__vlmKtcBuyBusy = false;
    }
  }
};

window.__VLM_GAME_STATE__ = {
  getLive: function () {
    if (typeof o === "undefined" || !o || !o.fac) return null;
    const curZone = typeof DA === "function" && typeof d0 !== "undefined"
      ? DA(Math.min(o.stage || 1, d0))
      : null;
    const curAlt = curZone !== null && o.zalt ? (Number(o.zalt[curZone]) || 0) : 0;
    const safe = function (fn, fallback) {
      try {
        const res = fn();
        return res === undefined ? fallback : res;
      } catch (_) {
        return fallback;
      }
    };
    const minDtLv = typeof kA === "number" ? kA : 20;
    const hasDtClockFn = typeof localDaTauClockDay === "function";
    const dtClockDay = safe(function () { return hasDtClockFn ? (localDaTauClockDay() || "") : ""; }, "");
    const dtClockReady = !hasDtClockFn || Boolean(dtClockDay);
    const dtProg = safe(function () { return typeof nA === "function" ? nA() : (o.dt || {}); }, o.dt || {});
    const dtLimit = safe(function () { return typeof Qe === "function" ? (Number(Qe()) || 40) : 40; }, 40);
    const dtToday = dtProg && dtProg.today != null ? (Number(dtProg.today) || 0) : 0;
    const ldtCount = safe(function () { return typeof N === "function" ? (N("misc", "ldt") | 0) : 0; }, 0);
    const ldtUsed = safe(function () {
      if (typeof localDaTauTokenUses === "function") return Number(localDaTauTokenUses(dtProg)) || 0;
      const byDay = (dtProg && dtProg.ldtDay && dtProg.ldtDay === dtProg.day) ? (Number(dtProg.ldtUsed) || 0) : 0;
      const byExtra = Math.ceil((Number(dtProg && dtProg.extra) || 0) / 20);
      return Math.max(byDay, byExtra);
    }, 0);
    const dtHardCap = 140;
    const ldtCap = 100;
    const dtAuto = Boolean(dtProg && dtProg.auto !== false);
    const autoLdt = o.autoLdt !== false;
    const dtCanUseLdt = (o.lvl >= minDtLv) && (ldtCount > 0) && (ldtUsed < ldtCap) && (dtToday < dtHardCap);
    const dtRemaining = (o.lvl >= minDtLv) && ((dtToday < dtLimit) || dtCanUseLdt);
    const dthtCount = safe(function () { return typeof N === "function" ? (N("misc", "dtht") | 0) : 0; }, 0);
    const dtFinishUsed = safe(function () { return Number(dtProg && dtProg.finishUsed) || 0; }, 0);
    const dtTaskSig = safe(function () {
      const t = dtProg && (dtProg.task || dtProg.cur);
      if (!t) return "";
      return [dtProg.today | 0, t.t || "", t.zi != null ? t.zi : (t.z != null ? t.z : ""), t.za != null ? t.za : "", t.tid || "", t.need || 0, t.cost || 0].join("|");
    }, "");
    const lb = safe(function () { return typeof N === "function" ? (Number(N("misc", "lb")) || 0) : 0; }, 0);
    const serverAuthority = safe(function () {
      return typeof localEquipmentSourceActive === "function" && !!localEquipmentSourceActive();
    }, false);
    const assassinBudgetKnown = safe(function () {
      return Boolean(typeof sourceAssassinBudget !== "undefined" && sourceAssassinBudget && sourceAssassinBudget.characterId === o.characterId);
    }, false);
    const assassinRemaining = safe(function () {
      if (!assassinBudgetKnown) return -1;
      if (Date.now() >= (Number(sourceAssassinBudget.resetAt) || 0)) return 20;
      return Math.max(0, Number(sourceAssassinBudget.remaining) || 0);
    }, -1);
    const satUsed = safe(function () {
      if (typeof satUsedToday === "function") {
        const u = satUsedToday();
        if (u !== null && Number.isFinite(Number(u))) return Math.max(0, Number(u) | 0);
      }
      if (typeof localDaTauClockDay === "function" && typeof localAssassinUsage === "function") {
        const day = localDaTauClockDay();
        if (day) return Math.max(0, Number(localAssassinUsage(day)) | 0);
      }
      return 0;
    }, 0);
    const dongSon = safe(function () {
      const p = typeof Q === "function" ? Q() : null;
      const tokens = Math.max(0, Number(p && p.stat && p.stat.tokens) || 0);
      const used = (typeof localEventDailyItems === "function" && p) ? localEventDailyItems(p) : [];
      const arr = typeof mc !== "undefined" && Array.isArray(mc) ? mc : [];
      const total = arr.length || 8;
      const opened = Array.isArray(used) ? used.length : 0;
      const nextCost = (opened < total && arr[opened]) ? (Number(arr[opened][0]) || 0) : 0;
      const prices = arr.map(function (x) { return Number(x && x[0]) || 0; });
      const day = new Date(Date.now() + 7 * 3600000).toISOString().slice(0, 10);
      const knbWon = (typeof oe !== "undefined" && oe && oe.wallet && oe.wallet.dongSonKnb && oe.wallet.dongSonKnb.day === day)
        ? (Number(oe.wallet.dongSonKnb.knb) || 0) : 0;
      return { tokens: tokens, opened: opened, total: total, nextCost: nextCost, prices: prices, knbWon: knbWon };
    }, { tokens: 0, opened: 0, total: 8, nextCost: 0, prices: [], knbWon: 0 });
    const lbOk = safe(function () {
      if (o.lvl < 20) return false;
      if (serverAuthority) {
        if (assassinBudgetKnown && assassinRemaining <= 0) return false;
        return true;
      }
      if (hasDtClockFn && typeof localAssassinCanUse === "function") {
        if (!dtClockDay) return true;
        if (!localAssassinCanUse(dtClockDay, true)) return false;
      }
      return true;
    }, false);
    const boatLeft = safe(function () {
      return (typeof Xo === "function" && Xo() && typeof y0 === "function" && y0() && typeof Ve === "function") ? Ve() : 0;
    }, 0);
    const dgAvailable = safe(function () { return typeof qo === "function" && !!qo(); }, false);
    const dgRunsLeft = safe(function () {
      if (typeof l2 === "undefined" || !Array.isArray(l2) || typeof Io !== "function" || typeof So !== "function") return -1;
      let total = 0;
      for (let i = 0; i < l2.length; i++) {
        const d = l2[i];
        if (d && Io(d) && !(typeof l !== "undefined" && l && l.dgSkip && l.dgSkip[d.id])) {
          total += Math.max(0, Number(So(d)) || 0);
        }
      }
      return total;
    }, -1);
    const wb = safe(function () {
      const r = I1();
      return { tries: r.wbTries | 0, rank: r.wbRank || "", claimed: !!r.wbClaimed };
    }, null);
    const wbMax = safe(function () { return typeof qe === "number" ? qe : 3; }, 3);
    const reborn = safe(function () { return Q().stat.reborn | 0; }, 0);
    const invCount = Array.isArray(o.inv) ? o.inv.length : 0;
    const invMax = safe(function () { return typeof INV_MAX === "number" ? INV_MAX : 0; }, 0);
    const pendingTx = safe(function () { return typeof localRewardPending === "function" && !!localRewardPending(); }, false);
    const pendingUrl = safe(function () {
      const p = typeof localRewardPending === "function" ? localRewardPending() : null;
      return p ? String(p.url || "") + (p.payload && p.payload.action ? ":" + p.payload.action : "") : "";
    }, "");
    const rwLastErr = safe(function () {
      return (typeof localRewardAction === "function" && localRewardAction.lastError) ? String(localRewardAction.lastError).slice(0, 80) : "";
    }, "");
    const rwSourceHb = safe(function () {
      return Boolean(typeof localRewardAction === "function" && localRewardAction.sourceHeartbeat);
    }, false);
    const rewardBusy = safe(function () { return typeof localRewardBusy !== "undefined" && !!localRewardBusy; }, false);
    const storageFrozen = safe(function () { return !!(window.localGameStorage && window.localGameStorage.frozen); }, false);
    const storagePending = safe(function () { return Boolean(window.localGameStorage && window.localGameStorage.pending > 0); }, false);
    const aroundActive = safe(function () { return typeof localAroundEnabled === "function" && !!localAroundEnabled(); }, false);
    const enemyCount = safe(function () {
      return typeof _1 === "function"
        ? _1().filter(function (e) { return e && !e.dead && e.hp > 0; }).length
        : -1;
    }, -1);
    const rawEnemyCount = safe(function () {
      return typeof l !== "undefined" && l && Array.isArray(l.enemies) ? l.enemies.length : -1;
    }, -1);
    const inTransition = Boolean(
      (document.getElementById("sceneTransition") && !document.getElementById("sceneTransition").hidden) ||
      (window.localGameLoading && window.localGameLoading.active)
    );
    const isInVaNow = safe(function () {
      const _rawRoom = (typeof vuotAi !== "undefined" && vuotAi && typeof vuotAi.room === "function") ? vuotAi.room() : null;
      const room = (_rawRoom && _rawRoom.solo !== true) ? _rawRoom : null;
      if (room && room.phase === "active") return true;
      const b = (typeof worldBossNativeClient !== "undefined" && worldBossNativeClient && typeof worldBossNativeClient.battle === "function")
        ? worldBossNativeClient.battle() : null;
      if (b && String((b.worldBoss && b.worldBoss.eventId) || "").startsWith("vuotai-")) return true;
      const hud = document.getElementById("vuotAiHud");
      return Boolean(hud && !hud.hidden && hud.offsetParent !== null);
    }, false);
    const inWorldBossArena = Boolean(
      !isInVaNow && (
        document.querySelector(".world-boss-native-hud") ||
        (typeof worldBossNativeClient !== "undefined" && worldBossNativeClient && typeof worldBossNativeClient.active === "function" && worldBossNativeClient.active()) ||
        (typeof l !== "undefined" && l && l.worldBoss && l.worldBoss.eventId && !String(l.worldBoss.eventId).startsWith("vuotai-"))
      )
    );
    const inBoatNow = Boolean(typeof l !== "undefined" && l && l.dg && l.dg.kind === "boat");
    const jobsBusyNow = Boolean(typeof localEquipmentJobs !== "undefined" && localEquipmentJobs && localEquipmentJobs.size > 0);
    const mapAvailableNow = safe(function () {
      if (typeof MapsEngine === "undefined" || typeof MapsEngine.isMapAvailable !== "function") return true;
      if (curZone === null || typeof k0 === "undefined" || !k0[curZone]) return true;
      const z = (curAlt > 0 && typeof Un !== "undefined" && Un[curZone] && Un[curZone][curAlt - 1]) ? Un[curZone][curAlt - 1] : k0[curZone];
      return z ? MapsEngine.isMapAvailable(z.id) !== false : true;
    }, true);
    const vaLive = safe(function () {
      const _rawRoom = (typeof vuotAi !== "undefined" && vuotAi && typeof vuotAi.room === "function") ? vuotAi.room() : null;
      const room = (_rawRoom && _rawRoom.solo !== true) ? _rawRoom : null;
      const b = (typeof worldBossNativeClient !== "undefined" && worldBossNativeClient && typeof worldBossNativeClient.battle === "function")
        ? worldBossNativeClient.battle() : null;
      const wbObj = (b && b.worldBoss) ? b.worldBoss : ((typeof l !== "undefined" && l && l.worldBoss) ? l.worldBoss : null);
      const eid = String((wbObj && wbObj.eventId) || "");
      const isVaBt = eid.startsWith("vuotai-");
      const hud = Boolean(document.getElementById("vuotAiHud"));
      const phase = String((room && room.phase) || (isVaBt ? "active" : (hud ? "active" : "")));
      const inVa = Boolean((room && (room.phase === "active" || room.phase === "lobby")) || isVaBt || hud);
      const stage = Number((isVaBt && wbObj && wbObj.stage) || (room && room.stage) || 0) || 0;
      const mode = String((isVaBt && wbObj && wbObj.mode) || (room && room.mode) || "").toLowerCase();
      const code = String((room && room.code) || "");
      let vac = 0, vak = 0, ttch = 0, vacLocked = 0, ttchLocked = 0;
      if (typeof o !== "undefined" && o && Array.isArray(o.inv)) {
        for (const it of o.inv) {
          const k = it && (it.ktc ? it.ktc.k : it.k);
          const c = it && (it.ktc ? (it.ktc.c | 0) : (it.c | 0 || it.qty | 0 || 1));
          if (k === "vac") { vac += c; if (it.lock) vacLocked += c; }
          else if (k === "vak") vak += c;
          else if (k === "ttch") { ttch += c; if (it.lock) ttchLocked += c; }
        }
      }
      const holdActive = Date.now() < (Number(window.__VLM_VA_HOLD_UNTIL__) || 0);
      return { inVuotAi: inVa, vaPreparing: Boolean(inVa || phase === "lobby" || holdActive), stage: stage, mode: mode, phase: phase, code: code, chests: vac, keys: vak, souls: ttch, vacLocked: vacLocked, ttchLocked: ttchLocked };
    }, { inVuotAi: false, vaPreparing: false, stage: 0, mode: "", phase: "", code: "", chests: 0, keys: 0, souls: 0, vacLocked: 0, ttchLocked: 0 });
    const posX = safe(function () {
      return typeof v !== "undefined" && v && typeof v.x === "number" ? Math.round(v.x) : null;
    }, null);
    const posY = safe(function () {
      return typeof v !== "undefined" && v && typeof v.y === "number" ? Math.round(v.y) : null;
    }, null);
    const totalKills = safe(function () { return Number(o.totalKills) || 0; }, 0);
    const deadNow = Boolean(typeof l !== "undefined" && l && (l.deadT > 0 || l.trongThuong));
    const wbCanChallenge = safe(function () {
      return typeof d2 === "function" && !d2() &&
        !(typeof l !== "undefined" && l && (l.sat || (l.town && (l.tpCd || 0) > 0) || l.battlefield)) &&
        !isInVaNow && !inWorldBossArena && !rewardBusy &&
        (o.lvl >= 20 || (typeof Q === "function" && Q().stat && Q().stat.reborn > 0)) &&
        typeof I1 === "function" && (I1().wbTries | 0) < (typeof qe === "number" ? qe : 3);
    }, false);
    const qua = safe(function () {
      if (typeof yh !== "function") return null;
      const y = yh();
      return { login: y.login | 0, lvms: y.lvms | 0, chest: y.chest | 0 };
    }, null);
    const ldtMua = safe(function () { return typeof C4 === "function" ? (C4().n | 0) : 0; }, 0);
    const ldtMax = safe(function () { return typeof T4 === "number" ? (T4 | 0) : 100; }, 100);
    const knbBoughtToday = safe(function () {
      const localUsed = typeof Ji === "function" ? (Ji().n | 0) : 0;
      const c = window.__VLM_KNB_CACHE__;
      const day = new Date(Date.now() + 7 * 3600000).toISOString().slice(0, 10);
      if (c && c.day === day && typeof c.used === "number") return Math.max(localUsed, c.used | 0);
      return localUsed;
    }, 0);
    const knbDailyLimit = safe(function () { return typeof q7 === "number" ? (q7 | 0) : 1000; }, 1000);
    const goldNow = safe(function () { return Number(o.gold) || 0; }, 0);
    const knbNow = safe(function () { return Number(o.knb) || 0; }, 0);
    const knbkNow = safe(function () { return Number(o.knbk) || 0; }, 0);
    const uiBlocking = Boolean(
      (document.body && document.body.classList.contains("u20win")) ||
      (document.getElementById("modal") && !document.getElementById("modal").classList.contains("hidden"))
    );
    const inWbNow = Boolean(typeof l !== "undefined" && l && l.dg && l.dg.kind === "wb");
    const inBattleNow = Boolean(typeof l !== "undefined" && l && l.battlefield);
    const tpCdNow = (typeof l !== "undefined" && l && typeof l.tpCd === "number") ? l.tpCd : 0;
    const tokensCount = safe(function () {
      const p = typeof Q === "function" ? Q() : null;
      return Number(p && p.stat && p.stat.tokens) || 0;
    }, 0);
    const eventDailyUsed = safe(function () {
      const p = typeof Q === "function" ? Q() : null;
      if (typeof localEventDailyItems === "function" && p) return localEventDailyItems(p);
      const day = new Date(Date.now() + 7 * 3600000).toISOString().slice(0, 10);
      return (p && p.eventDaily && p.eventDaily.day === day && Array.isArray(p.eventDaily.items))
        ? p.eventDaily.items.slice()
        : [];
    }, []);
    const towerBest = safe(function () {
      const p = typeof Q === "function" ? Q() : null;
      return Math.max(0, Math.floor(Number(p && p.stat && p.stat.towerBest) || 0));
    }, 0);
    const towerCurFloor = safe(function () {
      return (typeof l !== "undefined" && l && l.tower && Number.isFinite(Number(l.tower.floor)))
        ? Math.max(0, Math.floor(Number(l.tower.floor)))
        : 0;
    }, 0);
    const xpNow = Number(o.xp) || 0;
    const xpNext = safe(function () {
      return (typeof S !== "undefined" && S && Array.isArray(S.exp) && o.lvl > 0)
        ? (Number(S.exp[o.lvl - 1]) || 0)
        : 0;
    }, 0);
    const charName = safe(function () {
      return String(o.name || "").trim();
    }, "");
    const sectName = safe(function () {
      if (typeof I !== "undefined" && I && I[o.fac]) {
        return String(I[o.fac].key || I[o.fac].n || "").trim();
      }
      return String(o.fac || "").trim();
    }, "");
    const mainSkill = safe(function () {
      const ms = typeof l !== "undefined" && l && l.P ? l.P.main : null;
      let raw = "";
      if (ms) {
        raw = String(
          ms.n || ms.name ||
          (ms.id != null && typeof T !== "undefined" && T && T[ms.id] && (T[ms.id].n || T[ms.id].name)) ||
          ""
        ).trim();
      }
      return raw.replace(/\s*\([^)]*\)\s*$/, "").trim();
    }, "");
    const recentlyHit = safe(function () {
      return Boolean(
        typeof l !== "undefined" && l &&
        Number(l.tgtHitT || 0) > 0 &&
        (Number(l.clock || 0) - Number(l.tgtHitT || 0)) <= 4.5
      );
    }, false);
    return {
      mode: o.mode || "farm",
      name: charName,
      lvl: Number(o.lvl) || 0,
      sectName: sectName,
      mainSkill: mainSkill,
      recentlyHit: recentlyHit,
      xp: xpNow,
      xpNext: xpNext,
      autoMap: o.autoMap !== false,
      tokens: tokensCount,
      eventDailyUsed: eventDailyUsed,
      towerBest: towerBest,
      towerCurFloor: towerCurFloor,
      towerFloor: towerCurFloor > 0 ? towerCurFloor : towerBest,
      towerEnemyHpPct: safe(function () {
        if (typeof l === "undefined" || !l || !l.tower || !Array.isArray(l.enemies)) return -1;
        let hpSum = 0, maxSum = 0;
        for (const e of l.enemies) {
          if (!e || e.dead) continue;
          const mx = Number(e.max) || Number(e.hpMax) || 0;
          if (mx > 0) {
            maxSum += mx;
            hpSum += Math.max(0, Number(e.hp) || 0);
          }
        }
        return maxSum > 0 ? Math.max(0, Math.min(100, Math.round((hpSum / maxSum) * 100))) : -1;
      }, -1),
      zone: curZone,
      alt: curAlt,
      town: Boolean(typeof l !== "undefined" && l && l.town),
      dead: deadNow,
      inDg: Boolean(typeof l !== "undefined" && l && l.dg),
      inBoat: inBoatNow,
      inWb: inWbNow,
      wbElapsed: inWbNow ? (Number(l.dg.t) || 0) : 0,
      wbLimit: inWbNow ? (Number(l.dg.limit) || 75) : 75,
      inTower: Boolean(typeof l !== "undefined" && l && l.tower),
      inSat: Boolean(typeof l !== "undefined" && l && l.sat),
      inBattlefield: inBattleNow,
      tpCd: tpCdNow,
      pendingUrl: pendingUrl,
      rwLastErr: rwLastErr,
      rwSourceHb: rwSourceHb,
      dtToday: dtToday,
      dtLimit: dtLimit,
      dtCon: Math.max(0, dtLimit - dtToday),
      dtAuto: dtAuto,
      autoLdt: autoLdt,
      dtClockReady: dtClockReady,
      dtClockDay: dtClockDay,
      dtDay: String((dtProg && dtProg.day) || ""),
      ldtCount: ldtCount,
      ldtUsed: ldtUsed,
      ldtCap: ldtCap,
      dtHardCap: dtHardCap,
      dtCanUseLdt: dtCanUseLdt,
      dtRemaining: dtRemaining,
      dthtCount: dthtCount,
      dtFinishUsed: dtFinishUsed,
      dtTaskSig: dtTaskSig,
      ldtMua: ldtMua,
      ldtMax: ldtMax,
      gold: goldNow,
      knb: knbNow,
      knbk: knbkNow,
      knbBoughtToday: knbBoughtToday,
      knbDailyLimit: knbDailyLimit,
      lvl: o.lvl | 0,
      reborn: reborn,
      lb: lb,
      lbOk: lbOk,
      satUsed: satUsed,
      tokens: dongSon.tokens,
      dongSonOpened: dongSon.opened,
      dongSonTotal: dongSon.total,
      dongSonNextCost: dongSon.nextCost,
      dongSonPrices: dongSon.prices,
      dongSonKnbWon: dongSon.knbWon,
      serverAuthority: serverAuthority,
      assassinBudgetKnown: assassinBudgetKnown,
      assassinRemaining: assassinRemaining,
      boatLeft: boatLeft,
      dgAvailable: dgAvailable,
      dgRunsLeft: dgRunsLeft,
      wb: wb,
      wbMax: wbMax,
      wbCanChallenge: wbCanChallenge,
      qua: qua,
      invCount: invCount,
      invMax: invMax,
      pendingTx: pendingTx,
      rewardBusy: rewardBusy,
      storageFrozen: storageFrozen,
      storagePending: storagePending,
      jobsBusy: jobsBusyNow,
      mapAvailable: mapAvailableNow,
      aroundActive: aroundActive,
      kps: Number(o.kps) || 0,
      goldBoss: (function () {
        var out = { known: false, active: false, kills: 0, perDay: 5, done: false, hpPct: 0, leftSec: 0, nextSpawnSec: -1, wait: "" };
        try {
          var vnDay = new Date(Date.now() + 7 * 3600000).toISOString().slice(0, 10);
          var accUid = String((window.localGameAuth && window.localGameAuth.user && window.localGameAuth.user.id) || (typeof o !== "undefined" && o && (o.characterId || o.name)) || "default");
          var lsKey = "vlm_gb_done_v1:" + accUid;
          try {
            var savedRaw = localStorage.getItem(lsKey);
            if (savedRaw) {
              var savedObj = JSON.parse(savedRaw);
              if (savedObj && savedObj.day === vnDay && savedObj.done) {
                out.known = true;
                out.perDay = Math.max(1, (savedObj.perDay | 0) || 5);
                out.kills = Math.max(out.kills, (savedObj.kills | 0) || out.perDay);
                out.done = true;
              }
            }
          } catch (_) {}
          var liveEnt = (typeof l !== "undefined" && l && Array.isArray(l.enemies))
            ? l.enemies.find(function (e) { return e && e.goldBoss && e.n !== "Thủ Khố Sứ" && !e.dead && (Number(e.hp) || 0) > 0; })
            : null;
          var raw = window.__VLM_GOLD_BOSS_RAW__;
          var cid = String((typeof o !== "undefined" && o && (o.characterId || o.name)) || "");
          if (raw && raw.info && (!raw.day || raw.day === vnDay) && (!raw.charId || !cid || raw.charId === cid)) {
            var info = raw.info;
            var elapsedMs = Math.max(0, Date.now() - (Number(raw.at) || 0));
            out.known = true;
            out.kills = Math.max(out.kills, Math.max(0, info.kills | 0));
            out.perDay = Math.max(1, (info.perDay | 0) || 5);
            out.done = out.done || (out.kills >= out.perDay);
            out.wait = String(info.wait || "");
            if (!out.done && info.boss && info.alive !== false) {
              var bMax = Math.max(1, Number(info.boss.max) || 1);
              var bHp = Math.max(1, Number(info.boss.hp) - (Number(info.boss.dps) || 0) * Math.min(12, elapsedMs / 1000));
              var bLeft = Math.max(0, Math.ceil(((Number(info.boss.leftMs) || 0) - elapsedMs) / 1000));
              out.hpPct = Math.max(1, Math.min(100, Math.ceil((bHp / bMax) * 100)));
              out.leftSec = bLeft;
              if (bLeft > 0 || liveEnt) out.active = true;
            } else if (!out.done && !out.wait && Number(info.needMs) > 0) {
              var remMs = Math.max(0, (Number(info.needMs) || 0) - (Number(info.farmMs) || 0) - Math.min(60000, elapsedMs));
              out.nextSpawnSec = Math.ceil(remMs / 1000);
            }
          }
          var chipEl = document.getElementById("goldBossChip");
          if (chipEl) {
            var txt = String(chipEl.textContent || "");
            if (!chipEl.hidden) {
              var km = txt.match(/(\d+)\s*\/\s*(\d+)/);
              if (km) {
                out.known = true;
                out.kills = Math.max(out.kills, parseInt(km[1], 10) || 0);
                out.perDay = Math.max(1, parseInt(km[2], 10) || 5);
                out.done = out.done || (out.kills >= out.perDay);
              }
              var bm = txt.match(/(\d+)%\s*máu\s*·\s*còn\s*(\d+):(\d+)/i);
              if (bm && !out.done) {
                out.known = true;
                out.active = true;
                out.hpPct = parseInt(bm[1], 10) || out.hpPct || 100;
                out.leftSec = (parseInt(bm[2], 10) || 0) * 60 + (parseInt(bm[3], 10) || 0);
              } else if (/sắp xuất hiện/i.test(txt) && !out.done) {
                out.known = true;
                out.nextSpawnSec = 0;
              } else {
                var mm = txt.match(/còn\s*(\d+)\s*phút/i);
                if (mm && !out.active && !out.done) {
                  out.known = true;
                  if (out.nextSpawnSec < 0) out.nextSpawnSec = (parseInt(mm[1], 10) || 0) * 60;
                }
              }
              if (!out.wait) {
                if (/Bãi quá thấp/i.test(txt)) out.wait = "map";
                else if (/Chưa hạ được quái/i.test(txt)) out.wait = "weak";
                else if (/đủ 3 ngày tuổi/i.test(txt)) out.wait = "new";
              }
            } else {
              var dm = txt.match(/(\d+)\s*\/\s*(\d+)/);
              if (dm) {
                var dk = parseInt(dm[1], 10) || 0;
                var dp = Math.max(1, parseInt(dm[2], 10) || 5);
                if (dk >= dp) {
                  out.known = true;
                  out.kills = Math.max(out.kills, dk);
                  out.perDay = dp;
                  out.done = true;
                }
              }
            }
          }
          if (out.done) {
            out.active = false;
            out.nextSpawnSec = -1;
            try { localStorage.setItem(lsKey, JSON.stringify({ day: vnDay, done: true, kills: out.kills, perDay: out.perDay })); } catch (_) {}
          } else if (liveEnt) {
            out.known = true;
            out.active = true;
            if (!out.hpPct) {
              var mx = Math.max(1, Number(liveEnt.max) || 1);
              out.hpPct = Math.max(1, Math.min(100, Math.ceil(((Number(liveEnt.hp) || 0) / mx) * 100)));
            }
          }
        } catch (_) {}
        return out;
      })(),
      enemyCount: enemyCount,
      rawEnemyCount: rawEnemyCount,
      inTransition: inTransition,
      inWorldBossArena: inWorldBossArena,
      inVuotAi: Boolean(vaLive && vaLive.inVuotAi),
      vaPreparing: Boolean(vaLive && vaLive.vaPreparing),
      vuotAiStage: Number(vaLive && vaLive.stage) || 0,
      vuotAiMode: String((vaLive && vaLive.mode) || ""),
      vuotAiPhase: String((vaLive && vaLive.phase) || ""),
      vuotAiCode: String((vaLive && vaLive.code) || ""),
      vuotAiChests: Number(vaLive && vaLive.chests) || 0,
      vuotAiKeys: Number(vaLive && vaLive.keys) || 0,
      vuotAiSouls: Number(vaLive && vaLive.souls) || 0,
      vacLocked: Number(vaLive && vaLive.vacLocked) || 0,
      ttchLocked: Number(vaLive && vaLive.ttchLocked) || 0,
      wbDamage: (window.__VLM_WB_LIVE__ && Date.now() - (Number(window.__VLM_WB_LIVE__.at) || 0) <= 600000) ? (Number(window.__VLM_WB_LIVE__.damage) || 0) : 0,
      wbHit1m: Boolean(window.__VLM_WB_LIVE__ && Date.now() - (Number(window.__VLM_WB_LIVE__.at) || 0) <= 600000 && window.__VLM_WB_LIVE__.hit1m),
      wbEventId: (window.__VLM_WB_LIVE__ && Date.now() - (Number(window.__VLM_WB_LIVE__.at) || 0) <= 600000) ? String(window.__VLM_WB_LIVE__.eventId || "") : "",
      towerDailyCapped: Boolean((() => {
        const __day = new Date(Date.now() + 7 * 3600000).toISOString().slice(0, 10);
        const __cid = String((typeof o !== "undefined" && o && (o.characterId || o.name)) || "default");
        let __tp = window.__VLM_TOWER_PAID__;
        if (!__tp || __tp.day !== __day || __tp.cid !== __cid) {
          try {
            const __tr = localStorage.getItem("vlm_tower_paid_v1_" + __cid);
            if (__tr) {
              const __p = JSON.parse(__tr);
              if (__p && __p.day === __day && __p.cid === __cid && Number.isSafeInteger(__p.paidToday) && __p.paidToday >= 0) {
                __tp = __p;
                window.__VLM_TOWER_PAID__ = __p;
              }
            }
          } catch {}
        }
        if (__tp && __tp.day === __day && __tp.cid === __cid && Number.isSafeInteger(__tp.paidLimit) && __tp.paidLimit > 0 && Number.isSafeInteger(__tp.paidToday) && __tp.paidToday >= 0) {
          return __tp.paidToday >= __tp.paidLimit;
        }
        if (window.__VLM_TOWER_DAILY_CAPPED__ && window.__VLM_TOWER_DAILY_CAPPED__.day === __day &&
            (!window.__VLM_TOWER_DAILY_CAPPED__.cid || window.__VLM_TOWER_DAILY_CAPPED__.cid === __cid)) return true;
        try {
          const __raw = localStorage.getItem("vlm_tower_srv_cap_v1_" + __cid);
          if (__raw) {
            const __p = JSON.parse(__raw);
            if (__p && __p.day === __day) { window.__VLM_TOWER_DAILY_CAPPED__ = __p; return true; }
          }
        } catch {}
        return false;
      })()),
      towerDailyCapCount: Number((() => {
        const __day = new Date(Date.now() + 7 * 3600000).toISOString().slice(0, 10);
        const __cid = String((typeof o !== "undefined" && o && (o.characterId || o.name)) || "default");
        if (window.__VLM_TOWER_DAILY_CAPPED__ && window.__VLM_TOWER_DAILY_CAPPED__.day === __day &&
            (!window.__VLM_TOWER_DAILY_CAPPED__.cid || window.__VLM_TOWER_DAILY_CAPPED__.cid === __cid)) {
          return Number(window.__VLM_TOWER_DAILY_CAPPED__.count) || 500;
        }
        try {
          const __raw = localStorage.getItem("vlm_tower_srv_cap_v1_" + __cid);
          if (__raw) {
            const __p = JSON.parse(__raw);
            if (__p && __p.day === __day) return Number(__p.count) || 500;
          }
        } catch {}
        const __tp = window.__VLM_TOWER_PAID__;
        if (__tp && __tp.day === __day && __tp.cid === __cid && Number.isSafeInteger(__tp.paidLimit) && __tp.paidLimit > 0 && Number.isSafeInteger(__tp.paidToday) && __tp.paidToday >= __tp.paidLimit) return __tp.paidLimit;
        return 0;
      })()),
      ...(() => {
        if (typeof window.__VLM_SYNC_TOWER_PAID__ === "function") window.__VLM_SYNC_TOWER_PAID__(false);
        const __day = new Date(Date.now() + 7 * 3600000).toISOString().slice(0, 10);
        const __cid = String((typeof o !== "undefined" && o && (o.characterId || o.name)) || "default");
        let __tp = window.__VLM_TOWER_PAID__;
        if (!__tp || __tp.day !== __day || __tp.cid !== __cid) {
          try {
            const __raw = localStorage.getItem("vlm_tower_paid_v1_" + __cid);
            if (__raw) {
              const __p = JSON.parse(__raw);
              if (__p && __p.day === __day && __p.cid === __cid && Number.isSafeInteger(__p.paidToday) && __p.paidToday >= 0) {
                __tp = __p;
                window.__VLM_TOWER_PAID__ = __p;
              }
            }
          } catch {}
        }
        const __ok = Boolean(__tp && __tp.day === __day && __tp.cid === __cid && Number.isSafeInteger(__tp.paidToday) && __tp.paidToday >= 0);
        return {
          towerPaidToday: __ok ? __tp.paidToday : -1,
          towerPaidLimit: (__ok && Number.isSafeInteger(__tp.paidLimit) && __tp.paidLimit > 0) ? __tp.paidLimit : 0,
          towerPaidBaseBest: (__ok && Number.isSafeInteger(__tp.baseBest) && __tp.baseBest >= 0) ? __tp.baseBest : 0,
          towerPaidCapBest: (__ok && Number.isSafeInteger(__tp.capBest) && __tp.capBest >= 0) ? __tp.capBest : 0
        };
      })(),
      posX: posX,
      posY: posY,
      totalKills: totalKills,
      uiBlocking: uiBlocking
    };
  }
};

window.__VLM_GAME_ACTIONS__ = {
  enterTower: function () {
    if (typeof o === "undefined" || !o || !o.fac || typeof l === "undefined" || !l) {
      return { ok: false, reason: "no_state" };
    }
    if ((typeof localRewardBusy !== "undefined" && localRewardBusy) ||
        (typeof localRewardPending === "function" && localRewardPending()) ||
        (window.localGameStorage && (window.localGameStorage.frozen || window.localGameStorage.pending > 0))) {
      return { ok: false, reason: "tx_busy" };
    }
    if (l.tower) return { ok: true, already: true, entered: true, mode: o.mode || "tower" };
    if (l.dg || l.sat || l.deadT > 0 || l.worldBoss || l.battlefield) {
      return { ok: false, reason: "busy" };
    }
    if (l.town && (l.tpCd || 0) > 0) {
      return { ok: false, reason: "tp_cd" };
    }
    try {
      if (l.town && typeof en === "function") en();
      if ((o.mode || "farm") !== "tower" && typeof rg === "function") {
        rg("tower");
      } else if (typeof A2 === "function") {
        o.mode = "tower";
        A2();
      } else {
        return { ok: false, reason: "no_fn" };
      }
      if (typeof V === "function") V();
      return { ok: true, entered: Boolean(l.tower), mode: o.mode || "tower" };
    } catch (err) {
      return { ok: false, reason: String((err && err.message) || err) };
    }
  },
  focusFieldGoldBoss: function () {
    if (typeof l === "undefined" || !l || !Array.isArray(l.enemies)) return false;
    const gb = l.enemies.find(function (e) { return e && e.goldBoss && e.n !== "Thủ Khố Sứ" && !e.dead && (Number(e.hp) || 0) > 0; });
    if (!gb) return false;
    if (l.manTgt !== gb) l.manTgt = gb;
    return true;
  },
  setGoldSetProtectKeys: function (setIds) {
    const map = {
      kim_phong: "kimphong",
      thien_hoang: "thienhoang",
      dinh_quoc: "dinhquoc",
      dong_sat: "dongsat",
      an_bang: "anbang",
      hiep_cot: "hiepcot",
      nhu_tinh: "nhutinh"
    };
    const keys = [];
    if (Array.isArray(setIds)) {
      for (const id of setIds) {
        const k = map[String(id || "").trim()];
        if (k && !keys.includes(k)) keys.push(k);
      }
    }
    window.__VLM_PROTECT_GOLD_SET_KEYS__ = keys;
    return { ok: true, keys: keys.slice() };
  },
  sellSharedGoldByGroups: async function (grpList, keepSetIds) {
    if (typeof o === "undefined" || !o || !o.fac || !Array.isArray(o.inv)) {
      return { ok: false, reason: "no_char", sold: 0, gold: 0 };
    }
    if ((typeof localRewardBusy !== "undefined" && localRewardBusy) ||
        (typeof localRewardPending === "function" && localRewardPending()) ||
        (window.localGameStorage && window.localGameStorage.frozen) ||
        (typeof localEquipmentJobs !== "undefined" && localEquipmentJobs && localEquipmentJobs.size > 0)) {
      return { ok: false, reason: "tx_busy", sold: 0, gold: 0 };
    }
    const grpSet = new Set(
      (Array.isArray(grpList) ? grpList : [])
        .map(function (g) { return Number(g) | 0; })
        .filter(function (g) { return g > 0; })
    );
    if (!grpSet.size) return { ok: true, sold: 0, gold: 0 };
    const idToKey = {
      kim_phong: "kimphong",
      thien_hoang: "thienhoang",
      dinh_quoc: "dinhquoc",
      dong_sat: "dongsat",
      an_bang: "anbang",
      hiep_cot: "hiepcot",
      nhu_tinh: "nhutinh"
    };
    let keepKeys = [];
    if (Array.isArray(keepSetIds)) {
      for (const sid of keepSetIds) {
        const k = idToKey[String(sid || "").trim()] || String(sid || "").trim();
        if (k && !keepKeys.includes(k)) keepKeys.push(k);
      }
      window.__VLM_PROTECT_GOLD_SET_KEYS__ = keepKeys.filter(function (k) {
        return ["kimphong", "thienhoang", "dinhquoc", "dongsat", "anbang", "hiepcot", "nhutinh"].includes(k);
      });
    } else if (Array.isArray(window.__VLM_PROTECT_GOLD_SET_KEYS__)) {
      keepKeys = window.__VLM_PROTECT_GOLD_SET_KEYS__.slice();
    }
    const keepKeySet = new Set(keepKeys);
    const rej = window.__VLM_GOLD_SET_REJECTED__ instanceof Set ? window.__VLM_GOLD_SET_REJECTED__ : null;
    const keptUids = new Set();
    const seenPieceKeys = new Set();
    if (keepKeySet.size > 0 && typeof goldSetOf === "function") {
      for (const it of o.inv) {
        if (!it || it.lock || (Number(it.enh) || 0) > 0) continue;
        if (typeof goldSetRefusal === "function" && goldSetRefusal(it)) continue;
        const eid = String(it.equipmentId || it.uid || "");
        if (rej && eid && rej.has(eid)) continue;
        const gs = goldSetOf(it);
        if (!gs || !keepKeySet.has(gs.key)) continue;
        const pk = gs.key + "::" + String(it.n || "");
        if (!seenPieceKeys.has(pk)) {
          seenPieceKeys.add(pk);
          keptUids.add(it.uid);
        }
      }
    }
    const candidates = o.inv.filter(function (item) {
      if (!item || !item.set || item.set.kind !== "gold") return false;
      if (keptUids.has(item.uid)) return false;
      if (item.lock || (Number(item.enh) || 0) > 0) return false;
      if (typeof lootAlwaysProtected === "function" && lootAlwaysProtected(item)) return false;
      if (typeof autoLootEquipment === "function" && !autoLootEquipment(item)) return false;
      const isCommon = typeof autoLootCommonGold === "function"
        ? autoLootCommonGold(item)
        : !(Array.isArray(item.req) && item.req.some(function (r) { return r && r[0] === 39; }));
      if (!isCommon) return false;
      return grpSet.has(Number(item.set.grp));
    });
    if (!candidates.length) return { ok: true, sold: 0, gold: 0, kept: keptUids.size };
    if (this.isTownOnlyActive() && !this.isTownReady()) {
      return { ok: false, reason: "need_town", sold: 0, gold: 0, kept: keptUids.size };
    }
    if (typeof localEquipmentAuthority === "function" && localEquipmentAuthority() &&
        typeof localEquipmentRun === "function" && typeof localEquipmentSell === "function") {
      try {
        const res = await localEquipmentRun("sell-shared-gold", function () {
          return localEquipmentSell(candidates);
        });
        return { ok: true, sold: Number(res && res.n) || 0, gold: Number(res && res.gold) || 0, kept: keptUids.size };
      } catch (err) {
        return { ok: false, reason: String(err && err.message ? err.message : err), sold: 0, gold: 0 };
      }
    }
    return { ok: false, reason: "no_sell_api", sold: 0, gold: 0 };
  },
  hasSellableSharedGold: function (grpList, keepSetIds) {
    try {
      if (typeof o === "undefined" || !o || !Array.isArray(o.inv) || !Array.isArray(grpList) || !grpList.length) return false;
      const grpSet = new Set(grpList.map(function (g) { return Number(g); }).filter(function (g) { return Number.isFinite(g) && g > 0; }));
      if (!grpSet.size) return false;
      const keptUids = new Set();
      const idToKey = { kim_phong: "kimphong", thien_hoang: "thienhoang", dinh_quoc: "dinhquoc", dong_sat: "dongsat", an_bang: "anbang", hiep_cot: "hiepcot", nhu_tinh: "nhutinh" };
      const keepKeys = (Array.isArray(keepSetIds) ? keepSetIds : []).map(function (sid) { return idToKey[String(sid || "").trim()] || String(sid || "").trim(); }).filter(Boolean);
      if (keepKeys.length && typeof GOLD_SET_EXCHANGE !== "undefined" && Array.isArray(GOLD_SET_EXCHANGE) && typeof goldSetOf === "function" && typeof goldSetPieces === "function") {
        const rej = window.__VLM_GOLD_SET_REJECTED__ instanceof Set ? window.__VLM_GOLD_SET_REJECTED__ : null;
        for (const set of GOLD_SET_EXCHANGE) {
          if (!keepKeys.includes(set.key)) continue;
          for (const piece of goldSetPieces(set)) {
            const first = o.inv.find(function (it) {
              if (!it || goldSetOf(it) !== set || it.n !== piece.n) return false;
              if (typeof goldSetRefusal === "function" && goldSetRefusal(it)) return false;
              const eid = String(it.equipmentId || it.uid || "");
              return !(rej && eid && rej.has(eid));
            });
            if (first && first.uid !== undefined) keptUids.add(first.uid);
          }
        }
      }
      return o.inv.some(function (item) {
        if (!item || !item.set || item.set.kind !== "gold") return false;
        if (keptUids.has(item.uid)) return false;
        if (item.lock || (Number(item.enh) || 0) > 0) return false;
        if (typeof lootAlwaysProtected === "function" && lootAlwaysProtected(item)) return false;
        if (typeof autoLootEquipment === "function" && !autoLootEquipment(item)) return false;
        const isCommon = typeof autoLootCommonGold === "function"
          ? autoLootCommonGold(item)
          : !(Array.isArray(item.req) && item.req.some(function (r) { return r && r[0] === 39; }));
        return isCommon && grpSet.has(Number(item.set.grp));
      });
    } catch (_) { return false; }
  },
  hasCompleteGoldSet: function (setIds) {
    try {
      if (typeof o === "undefined" || !o || !Array.isArray(o.inv) || typeof GOLD_SET_EXCHANGE === "undefined" || !Array.isArray(GOLD_SET_EXCHANGE) || typeof goldSetOf !== "function" || typeof goldSetPieces !== "function") return false;
      const quota = window.__VLM_GOLD_SET_QUOTA__;
      const dayNow = new Date(Date.now() + 7 * 3600000).toISOString().slice(0, 10);
      if (quota && quota.day === dayNow && Number.isSafeInteger(quota.used) && Number.isSafeInteger(quota.daily) && quota.daily > 0 && quota.used >= quota.daily) return false;
      const idToKey = { kim_phong: "kimphong", thien_hoang: "thienhoang", dinh_quoc: "dinhquoc", dong_sat: "dongsat", an_bang: "anbang", hiep_cot: "hiepcot", nhu_tinh: "nhutinh" };
      const enabledKeys = (Array.isArray(setIds) ? setIds : []).map(function (sid) { return idToKey[String(sid || "").trim()] || String(sid || "").trim(); }).filter(Boolean);
      if (!enabledKeys.length) return false;
      const rej = window.__VLM_GOLD_SET_REJECTED__ instanceof Set ? window.__VLM_GOLD_SET_REJECTED__ : null;
      const failCd = window.__VLM_GOLD_SET_FAIL_CD__ || null;
      const needEqId = typeof localEquipmentAuthority === "function" && localEquipmentAuthority();
      const nowCd = Date.now();
      for (const set of GOLD_SET_EXCHANGE) {
        if (!enabledKeys.includes(set.key)) continue;
        const pieces = goldSetPieces(set);
        if (!pieces.length) continue;
        const pickedIds = [];
        let complete = true;
        for (const piece of pieces) {
          const found = o.inv.find(function (it) {
            if (!it || goldSetOf(it) !== set || it.n !== piece.n) return false;
            if (typeof goldSetRefusal === "function" && goldSetRefusal(it)) return false;
            if (needEqId && !it.equipmentId) return false;
            const eid = String(it.equipmentId || it.uid || "");
            return !(rej && eid && rej.has(eid));
          });
          if (!found) { complete = false; break; }
          pickedIds.push(String(found.equipmentId || found.uid || ""));
        }
        if (complete) {
          const cdKey = set.key + ":" + pickedIds.join(",");
          if (failCd && (failCd[cdKey] || 0) > nowCd) continue;
          return true;
        }
      }
      return false;
    } catch (_) { return false; }
  },
  sellTownTrash: async function () {
    try {
      if (typeof o === "undefined" || !o || !Array.isArray(o.inv)) return { ok: false, reason: "no_char", sold: 0, gold: 0 };
      if (this.isTownOnlyActive() && !this.isTownReady()) return { ok: false, reason: "need_town", sold: 0, gold: 0 };
      if ((typeof localRewardBusy !== "undefined" && localRewardBusy) ||
          (typeof localRewardPending === "function" && localRewardPending()) ||
          (window.localGameStorage && window.localGameStorage.frozen)) {
        return { ok: false, reason: "tx_busy", sold: 0, gold: 0 };
      }
      if (typeof mA !== "function" || typeof Ja !== "function" || typeof localEquipmentCommand !== "function" || typeof Pv !== "function") {
        return { ok: false, reason: "no_sell_api", sold: 0, gold: 0 };
      }
      const list = o.inv.filter(function (a) {
        if (!a || mA(a) || Ja(a)) return false;
        if (typeof __vlmShouldKeepGoldSetPiece === "function" && __vlmShouldKeepGoldSetPiece(a)) return false;
        return true;
      });
      if (!list.length) return { ok: true, sold: 0, gold: 0 };
      const before = Number(o.gold) || 0;
      const ids = list.map(function (item) { return item.equipmentId; }).filter(Boolean);
      const res = await localEquipmentCommand("sell-many", [ids], function () { return Pv(); });
      if (!res) return { ok: false, reason: "refused", sold: 0, gold: 0 };
      return { ok: true, sold: list.length, gold: Math.max(0, (Number(o.gold) || 0) - before) };
    } catch (err) {
      return { ok: false, reason: String(err && err.message ? err.message : err), sold: 0, gold: 0 };
    }
  },
  getGoldSetStatus: async function (forceRefresh) {
    if (typeof o === "undefined" || !o || !o.fac || !Array.isArray(o.inv)) {
      return { ok: false, reason: "no_char" };
    }
    const dayNow = new Date(Date.now() + 7 * 3600000).toISOString().slice(0, 10);
    const slotNow = typeof m0 === "undefined" ? "" : String(m0);
    const dailyFallback = (typeof GOLD_SET_EXCHANGE_DAILY === "number" && GOLD_SET_EXCHANGE_DAILY > 0) ? GOLD_SET_EXCHANGE_DAILY : 10;
    let quota = window.__VLM_GOLD_SET_QUOTA__;
    if (!quota || quota.day !== dayNow || quota.slot !== slotNow) {
      quota = { used: 0, daily: dailyFallback, day: dayNow, slot: slotNow, at: 0 };
    }
    if ((forceRefresh || Date.now() - (quota.at || 0) >= 45000) &&
        window.localGameAuth && typeof localTradeApi === "function") {
      try {
        const res = await localTradeApi("/api/equipment/shard-exchange?slot=" + encodeURIComponent(slotNow));
        if (res && Number.isSafeInteger(res.goldSetUsed) && Number.isSafeInteger(res.goldSetDaily)) {
          quota = { used: res.goldSetUsed, daily: res.goldSetDaily, day: dayNow, slot: slotNow, at: Date.now() };
          window.__VLM_GOLD_SET_QUOTA__ = quota;
        }
      } catch {}
    }
    const keyToId = {
      kimphong: "kim_phong",
      thienhoang: "thien_hoang",
      dinhquoc: "dinh_quoc",
      dongsat: "dong_sat",
      anbang: "an_bang",
      hiepcot: "hiep_cot",
      nhutinh: "nhu_tinh"
    };
    const rej = window.__VLM_GOLD_SET_REJECTED__ instanceof Set ? window.__VLM_GOLD_SET_REJECTED__ : null;
    const list = [];
    if (typeof GOLD_SET_EXCHANGE !== "undefined" && Array.isArray(GOLD_SET_EXCHANGE) &&
        typeof goldSetOf === "function" && typeof goldSetPieces === "function") {
      for (const set of GOLD_SET_EXCHANGE) {
        const pieces = goldSetPieces(set);
        let have = 0;
        for (const piece of pieces) {
          const found = o.inv.find(function (it) {
            if (!it || goldSetOf(it) !== set || it.n !== piece.n) return false;
            if (typeof goldSetRefusal === "function" && goldSetRefusal(it)) return false;
            const eid = String(it.equipmentId || it.uid || "");
            if (rej && eid && rej.has(eid)) return false;
            return true;
          });
          if (found) have++;
        }
        list.push({
          id: keyToId[set.key] || set.key,
          key: set.key,
          name: set.n,
          kim: set.kim,
          have: have,
          total: pieces.length,
          complete: pieces.length > 0 && have >= pieces.length
        });
      }
    }
    return { ok: true, used: quota.used, daily: quota.daily, sets: list };
  },
  exchangeGoldSets: async function (setIds) {
    if (typeof o === "undefined" || !o || !o.fac || !Array.isArray(o.inv)) {
      return { ok: false, reason: "no_char", exchanged: 0, kim: 0 };
    }
    if (this.isTownOnlyActive() && !this.isTownReady()) {
      return { ok: false, reason: "need_town", exchanged: 0, kim: 0 };
    }
    if ((typeof localRewardBusy !== "undefined" && localRewardBusy) ||
        (typeof localRewardPending === "function" && localRewardPending()) ||
        (window.localGameStorage && window.localGameStorage.frozen) ||
        (typeof localEquipmentJobs !== "undefined" && localEquipmentJobs && localEquipmentJobs.size > 0)) {
      return { ok: false, reason: "tx_busy", exchanged: 0, kim: 0 };
    }
    if (typeof GOLD_SET_EXCHANGE === "undefined" || !Array.isArray(GOLD_SET_EXCHANGE) ||
        typeof goldSetOf !== "function" || typeof goldSetPieces !== "function" ||
        typeof goldSetCheck !== "function" || typeof localEquipmentCommand !== "function") {
      return { ok: false, reason: "no_gold_set_api", exchanged: 0, kim: 0 };
    }
    const idToKey = {
      kim_phong: "kimphong",
      thien_hoang: "thienhoang",
      dinh_quoc: "dinhquoc",
      dong_sat: "dongsat",
      an_bang: "anbang",
      hiep_cot: "hiepcot",
      nhu_tinh: "nhutinh"
    };
    const enabledKeys = [];
    if (Array.isArray(setIds)) {
      for (const sid of setIds) {
        const k = idToKey[String(sid || "").trim()] || String(sid || "").trim();
        if (k && !enabledKeys.includes(k)) enabledKeys.push(k);
      }
    }
    window.__VLM_PROTECT_GOLD_SET_KEYS__ = enabledKeys.slice();
    if (!enabledKeys.length) return { ok: true, exchanged: 0, kim: 0, sets: [] };
    if (!(window.__VLM_GOLD_SET_REJECTED__ instanceof Set)) {
      window.__VLM_GOLD_SET_REJECTED__ = new Set();
    }
    const rej = window.__VLM_GOLD_SET_REJECTED__;
    const st = await this.getGoldSetStatus(false);
    let used = st && Number.isSafeInteger(st.used) ? st.used : 0;
    const daily = st && Number.isSafeInteger(st.daily) && st.daily > 0 ? st.daily : 10;
    if (used >= daily) {
      return { ok: true, exchanged: 0, kim: 0, used: used, daily: daily, capped: true, sets: [] };
    }
    let exchanged = 0;
    let totalKim = 0;
    let unlockedCount = 0;
    const doneSets = [];
    const errors = [];
    const dayNow = new Date(Date.now() + 7 * 3600000).toISOString().slice(0, 10);
    const slotNow = typeof m0 === "undefined" ? "" : String(m0);
    const failCd = (window.__VLM_GOLD_SET_FAIL_CD__ = window.__VLM_GOLD_SET_FAIL_CD__ || {});
    const needEqId = typeof localEquipmentAuthority === "function" && localEquipmentAuthority();
    for (const set of GOLD_SET_EXCHANGE) {
      if (exchanged >= 2 || used >= daily) break;
      if (!enabledKeys.includes(set.key)) continue;
      const pieces = goldSetPieces(set);
      if (!pieces.length) continue;
      const skipIds = new Set();
      while (exchanged < 2 && used < daily) {
        const picked = [];
        let complete = true;
        for (const piece of pieces) {
          const isCandidate = function (it, allowLocked) {
            if (!it || goldSetOf(it) !== set || it.n !== piece.n) return false;
            if (!allowLocked && it.lock) return false;
            if ((Number(it.enh) || 0) > 0) return false;
            if (typeof Y2 === "function" && Y2(it, o.eq)) return false;
            if (typeof goldSetRefusal === "function") {
              const why = goldSetRefusal(it);
              if (why && !(allowLocked && why === "đang khóa")) return false;
            }
            if (needEqId && !it.equipmentId) return false;
            const eid = String(it.equipmentId || it.uid || "");
            if (eid && (rej.has(eid) || skipIds.has(eid))) return false;
            return true;
          };
          const found = o.inv.find(function (it) { return isCandidate(it, false); }) ||
            o.inv.find(function (it) { return isCandidate(it, true); });
          if (!found) { complete = false; break; }
          picked.push(found);
        }
        if (!complete) break;
        const ids = picked.map(function (it) { return it.equipmentId; });
        const cdKey = set.key + ":" + ids.join(",");
        if ((failCd[cdKey] || 0) > Date.now()) {
          for (const it of picked) {
            const eid = String(it.equipmentId || it.uid || "");
            if (eid) skipIds.add(eid);
          }
          continue;
        }
        // Only unlock locked pieces AFTER confirming a complete un-enhanced set is ready
        let unlockFailed = false;
        for (let pi = 0; pi < picked.length; pi++) {
          const it = picked[pi];
          if (!it || !it.lock) continue;
          const targetEqId = it.equipmentId;
          const targetUid = it.uid;
          if (typeof localEquipmentManaged === "function" && localEquipmentManaged(it) && typeof localEquipmentAction === "function") {
            try {
              const uRes = await localEquipmentAction("lock", it, { locked: false });
              if (!uRes) { unlockFailed = true; break; }
              await new Promise(function (r) { setTimeout(r, 180); });
              const refreshed = o.inv.find(function (x) {
                return x && ((targetEqId && x.equipmentId === targetEqId) || (targetUid != null && x.uid === targetUid));
              });
              if (!refreshed || refreshed.lock) { unlockFailed = true; break; }
              picked[pi] = refreshed;
              unlockedCount++;
            } catch (uErr) {
              errors.push(set.n + " (mở khóa): " + String((uErr && uErr.message) || uErr));
              unlockFailed = true;
              break;
            }
          } else {
            delete it.lock;
            unlockedCount++;
          }
        }
        if (unlockFailed) {
          failCd[cdKey] = Date.now() + 180000;
          for (const it of picked) {
            const eid = String((it && (it.equipmentId || it.uid)) || "");
            if (eid) skipIds.add(eid);
          }
          continue;
        }
        const chk = goldSetCheck(picked);
        if (!chk || chk.error) break;
        try {
          if (typeof localRewardAction === "function") localRewardAction.lastError = "";
          const res = await localEquipmentCommand("gold-set-exchange", [ids], function () {
            const r = typeof goldSetExchange === "function" ? goldSetExchange(picked) : { ok: false, msg: "no_fn" };
            if (r && r.ok) o.knb = (o.knb || 0) + (Number(r.kim) || set.kim || 0);
            return r;
          });
          if (res && res.ok) {
            exchanged++;
            totalKim += Number(res.kim) || set.kim || 0;
            used++;
            doneSets.push(set.n);
            delete failCd[cdKey];
            window.__VLM_GOLD_SET_QUOTA__ = { used: used, daily: daily, day: dayNow, slot: slotNow, at: Date.now() };
            if (exchanged < 2 && used < daily) await new Promise(function (r) { setTimeout(r, 350); });
          } else {
            const msg = String((res && (res.msg || res.error)) || (typeof localRewardAction === "function" && localRewardAction.lastError) || "");
            errors.push(set.n + ": " + msg);
            if (/tối đa|giới hạn|10 bộ|hôm nay/i.test(msg)) {
              used = daily;
              window.__VLM_GOLD_SET_QUOTA__ = { used: daily, daily: daily, day: dayNow, slot: slotNow, at: Date.now() };
            } else if (/giftcode|gm|quà|không nhận|không hợp lệ/i.test(msg)) {
              failCd[cdKey] = Date.now() + 900000;
            }
            break;
          }
        } catch (err) {
          const msg = String((err && err.message) || err);
          errors.push(set.n + ": " + msg);
          if (/tối đa|giới hạn|10 bộ|hôm nay/i.test(msg)) {
            used = daily;
            window.__VLM_GOLD_SET_QUOTA__ = { used: daily, daily: daily, day: dayNow, slot: slotNow, at: Date.now() };
          } else if (/giftcode|gm|quà|không nhận|không hợp lệ/i.test(msg)) {
            failCd[cdKey] = Date.now() + 900000;
          }
          break;
        }
      }
    }
    return { ok: true, exchanged: exchanged, kim: totalKim, unlocked: unlockedCount, used: used, daily: daily, sets: doneSets, errors: errors };
  },
  getGoldSetPieceSnapshot: async function () {
    if (typeof o === "undefined" || !o || !o.fac || !Array.isArray(o.inv)) {
      return { ok: false, reason: "no_char", pieces: [] };
    }
    if (typeof GOLD_SET_EXCHANGE === "undefined" || !Array.isArray(GOLD_SET_EXCHANGE) ||
        typeof goldSetOf !== "function" || typeof goldSetPieces !== "function") {
      return { ok: false, reason: "no_gold_set_api", pieces: [] };
    }
    const st = await this.getGoldSetStatus(false);
    const keyToId = {
      kimphong: "kim_phong",
      thienhoang: "thien_hoang",
      dinhquoc: "dinh_quoc",
      dongsat: "dong_sat",
      anbang: "an_bang",
      hiepcot: "hiep_cot",
      nhutinh: "nhu_tinh"
    };
    const rej = window.__VLM_GOLD_SET_REJECTED__ instanceof Set ? window.__VLM_GOLD_SET_REJECTED__ : null;
    const pieces = [];
    for (const it of o.inv) {
      if (!it) continue;
      const set = goldSetOf(it);
      if (!set) continue;
      if (typeof goldSetRefusal === "function" && goldSetRefusal(it)) continue;
      const eid = String(it.equipmentId || it.uid || "");
      if (rej && eid && rej.has(eid)) continue;
      const total = goldSetPieces(set).length;
      if (total <= 0) continue;
      pieces.push({
        uid: it.uid,
        equipmentId: String(it.equipmentId || ""),
        setKey: set.key,
        setId: keyToId[set.key] || set.key,
        setName: set.n,
        pieceName: it.n,
        kim: Number(set.kim) || 0,
        totalPieces: total
      });
    }
    const maxInv = typeof INV_MAX === "number" && INV_MAX > 0 ? INV_MAX : 60;
    return {
      ok: true,
      charName: String(o.name || ""),
      used: st && Number.isSafeInteger(st.used) ? st.used : 0,
      daily: st && Number.isSafeInteger(st.daily) && st.daily > 0 ? st.daily : 10,
      freeSlots: Math.max(0, maxInv - o.inv.length),
      pieces: pieces
    };
  },
  switchMode: function (targetMode) {
    if (typeof o === "undefined" || !o || !o.fac || typeof rg !== "function") {
      return { ok: false, reason: "no_fn" };
    }
    try {
      rg(String(targetMode || "farm"));
      if (typeof V === "function") V();
      return { ok: true, mode: o.mode || "farm" };
    } catch (err) {
      return { ok: false, reason: String(err && err.message ? err.message : err) };
    }
  },
  isTownOnlyActive: function () {
    return Boolean(typeof localTownOnlyEnabled === "function" && localTownOnlyEnabled());
  },
  isTownReady: function () {
    return typeof localTownReady === "function" ? !!localTownReady() : true;
  },
  hasTownPending: function () {
    return Boolean(typeof localTownPending !== "undefined" && localTownPending);
  },
  goTown: function (opts) {
    if (typeof o === "undefined" || !o || !o.fac || typeof nc !== "function") {
      return { ok: false, reason: "no_fn" };
    }
    if (typeof l === "undefined" || !l) return { ok: false, reason: "no_state" };
    if (l.town) return { ok: true, already: true, ready: this.isTownReady() };
    if (l.deadT > 0 || l.trongThuong) {
      return { ok: false, reason: "cooldown_or_dead" };
    }
    const allowExit = !opts || opts.allowExitTower !== false;
    const inVa = Boolean(typeof __vlmVuotAiMeta === "function" && __vlmVuotAiMeta().inVa);
    if (inVa || l.battlefield || l.__vlmVaState || (l.dg && l.dg.kind === "wb")) {
      return { ok: false, reason: "in_combat_instance" };
    }
    if (l.tower && !allowExit) return { ok: false, reason: "in_combat_instance" };
    if (l.dg && l.dg.kind !== "wb" && !allowExit) return { ok: false, reason: "in_combat_instance" };
    // Always switch mode to Luyện Công (farm) FIRST so game.js pilots / AutoPilot don't yank us back out of town
    if (typeof rg === "function" && (o.mode || "farm") !== "farm") {
      try { rg("farm"); } catch (_) {}
    }
    if (l.tower && typeof Cs === "function") {
      try { Cs(false); } catch (_) {}
    }
    if (l.dg && l.dg.kind !== "wb" && typeof Qt === "function") {
      try { Qt(); } catch (_) {}
    }
    if ((l.tpCd || 0) > 0) {
      return { ok: false, reason: "cooldown_or_dead" };
    }
    if (window.__VLM_SAVED_AUTO_MAP__ === undefined) window.__VLM_SAVED_AUTO_MAP__ = (o.autoMap !== false);
    const needForce = Boolean(l.dg || l.tower);
    try {
      const pr = nc(needForce || true);
      return { ok: true, going: true, promise: pr && typeof pr.then === "function" ? pr : null };
    } catch (err) {
      return { ok: false, reason: String(err && err.message ? err.message : err) };
    }
  },
  ensureInTownReady: async function (maxWaitMs, opts) {
    if (!this.isTownOnlyActive() || this.isTownReady()) {
      return { ok: true, ready: true };
    }
    const inVa = Boolean(typeof __vlmVuotAiMeta === "function" && __vlmVuotAiMeta().inVa);
    if (typeof l !== "undefined" && l && (inVa || l.battlefield || l.__vlmVaState || (l.dg && l.dg.kind === "wb") || l.deadT > 0 || l.trongThuong)) {
      return { ok: false, reason: "in_combat_instance" };
    }
    const allowExit = !opts || opts.allowExitTower !== false;
    if (typeof l !== "undefined" && l && (l.tower || (l.dg && l.dg.kind !== "wb"))) {
      if (!allowExit) return { ok: false, reason: "in_combat_instance" };
      if (typeof rg === "function" && (o.mode || "farm") !== "farm") {
        try { rg("farm"); } catch (_) {}
      }
      try {
        if (l.tower && typeof Cs === "function") await Promise.race([Promise.resolve(Cs(false)), new Promise(function (r) { setTimeout(r, 5000); })]);
        else if (l.dg && l.dg.kind !== "wb" && typeof Qt === "function") await Promise.race([Promise.resolve(Qt()), new Promise(function (r) { setTimeout(r, 5000); })]);
      } catch (_) {}
      const exDeadline = Date.now() + 2500;
      while (typeof l !== "undefined" && l && (l.tower || l.dg) && Date.now() < exDeadline) {
        await new Promise(function (r) { setTimeout(r, 200); });
      }
    }
    const cdDeadline = Date.now() + 5500;
    while (typeof l !== "undefined" && l && !l.town && (l.tpCd || 0) > 0 && Date.now() < cdDeadline) {
      await new Promise(function (resolve) { setTimeout(resolve, 250); });
    }
    const g = this.goTown(opts);
    if (!g || !g.ok) return { ok: false, reason: (g && g.reason) || "go_town_failed" };
    if (g.promise) {
      try { await Promise.race([g.promise, new Promise(function (r) { setTimeout(r, 7000); })]); } catch (_) {}
    }
    const deadline = Date.now() + Math.max(1000, Number(maxWaitMs) || 12000);
    while (Date.now() < deadline) {
      if (this.isTownReady()) return { ok: true, ready: true };
      await new Promise(function (resolve) { setTimeout(resolve, 350); });
    }
    return this.isTownReady() ? { ok: true, ready: true } : { ok: false, reason: "need_town" };
  },
  leaveTown: function () {
    if (typeof o === "undefined" || !o || !o.fac || typeof en !== "function") {
      return { ok: false, reason: "no_fn" };
    }
    if (typeof l === "undefined" || !l || !l.town) {
      return { ok: true, left: false, reason: "not_in_town" };
    }
    if (l.deadT > 0 || l.trongThuong || (l.tpCd || 0) > 0) {
      return { ok: false, reason: "cooldown_or_dead" };
    }
    if ((typeof localRewardBusy !== "undefined" && localRewardBusy) ||
        (typeof localRewardPending === "function" && localRewardPending()) ||
        (window.localGameStorage && window.localGameStorage.frozen)) {
      return { ok: false, reason: "busy" };
    }
    try {
      const pr = en();
      return { ok: true, left: true, promise: pr && typeof pr.then === "function" ? pr : null };
    } catch (err) {
      return { ok: false, reason: String(err && err.message ? err.message : err) };
    }
  },
  selectZone: function (zoneIdx, altIdx, allowFallbackDown) {
    if (typeof o === "undefined" || !o || !o.fac || typeof On !== "function") {
      return { ok: false, reason: "no_fn" };
    }
    if (typeof l !== "undefined" && l && (l.dg || l.tower)) {
      return { ok: false, reason: "in_instance" };
    }
    if (typeof l !== "undefined" && l && l.town &&
        typeof localEquipmentSourceActive === "function" && localEquipmentSourceActive()) {
      return { ok: false, reason: "in_town" };
    }
    if ((typeof localRewardBusy !== "undefined" && localRewardBusy) ||
        (typeof localRewardPending === "function" && localRewardPending()) ||
        (window.localGameStorage && window.localGameStorage.frozen)) {
      return { ok: false, reason: "busy" };
    }
    try {
      const zStart = Math.max(0, zoneIdx | 0);
      const aWant = Math.max(0, altIdx | 0);
      const isUnlocked = function (z) {
        return typeof Wo === "function" ? !!Wo(z) : true;
      };
      const enterZone = function (z, a, reasonMsg) {
        if (!isUnlocked(z)) return false;
        if (a > 0 && typeof Un !== "undefined" && Un[z] && Un[z][a - 1] &&
            typeof MapsEngine !== "undefined" && MapsEngine.isMapAvailable &&
            !MapsEngine.isMapAvailable(Un[z][a - 1].id)) {
          return false;
        }
        const serverAuth = typeof localEquipmentSourceActive === "function" && localEquipmentSourceActive();
        if (o.mode === "quest" || o.mode === "dg") o.mode = "farm";
        o.autoMap = false;
        if (serverAuth) {
          const res = On(z, reasonMsg, false, true, a);
          return res !== false;
        }
        (o.zalt || (o.zalt = {}))[z] = a;
        const ok = !!On(z, reasonMsg, false, true);
        if (ok) {
          if (typeof ${'$'} === "function") ${'$'}();
          if (typeof V === "function") V();
        }
        return ok;
      };
      if (allowFallbackDown) {
        for (let z = zStart; z >= 0; z--) {
          if (enterZone(z, 0, "Tự đổi map theo cấp")) {
            const zName = (typeof k0 !== "undefined" && k0[z]) ? k0[z].n : "";
            return { ok: true, zone: z, alt: 0, name: zName };
          }
        }
        return { ok: false, reason: "no_available_zone" };
      }
      if (enterZone(zStart, aWant, "Chọn bãi luyện công")) {
        return { ok: true, zone: zStart, alt: aWant };
      }
      return { ok: false, reason: "zone_locked_or_unavailable" };
    } catch (err) {
      return { ok: false, reason: String(err && err.message ? err.message : err) };
    }
  },
  setAutoMap: function (enabled) {
    if (typeof o === "undefined" || !o || !o.fac) return { ok: false, reason: "no_char" };
    if ((typeof localRewardBusy !== "undefined" && localRewardBusy) ||
        (typeof localRewardPending === "function" && localRewardPending()) ||
        (window.localGameStorage && (window.localGameStorage.frozen || window.localGameStorage.pending > 0))) {
      return { ok: false, reason: "tx_busy" };
    }
    try {
      const want = Boolean(enabled);
      if (o.autoMap !== want) {
        o.autoMap = want;
        if (want && !(typeof localEquipmentSourceActive === "function" && localEquipmentSourceActive()) && typeof Xe === "function") {
          Xe();
        }
        if (typeof ${'$'} === "function" && (!window.localGameStorage || !window.localGameStorage.frozen)) ${'$'}();
        if (typeof V === "function") V();
      }
      return { ok: true, autoMap: o.autoMap !== false };
    } catch (err) {
      return { ok: false, reason: String(err && err.message ? err.message : err) };
    }
  },
  setQuestHelpers: function (enableDt, enableLdt) {
    if (typeof o === "undefined" || !o || !o.fac) {
      return { ok: false, reason: "no_char" };
    }
    try {
      const bat = [];
      if (enableDt && typeof nA === "function") {
        const dt = nA();
        if (dt && !dt.auto) {
          dt.auto = true;
          bat.push("dt");
        }
      }
      if (enableLdt && o.autoLdt === false) {
        o.autoLdt = true;
        bat.push("ldt");
      }
      if (bat.length && typeof ${'$'} === "function") ${'$'}();
      return { ok: true, bat: bat };
    } catch (err) {
      return { ok: false, reason: String(err && err.message ? err.message : err) };
    }
  },
  exitTowerForWb: function () {
    if (typeof o === "undefined" || !o || !o.fac) {
      return { ok: false, reason: "no_char" };
    }
    if ((typeof localRewardBusy !== "undefined" && localRewardBusy) ||
        (typeof localRewardPending === "function" && localRewardPending()) ||
        (window.localGameStorage && (window.localGameStorage.frozen || window.localGameStorage.pending > 0))) {
      return { ok: false, reason: "tx_busy" };
    }
    try {
      if (o.mode === "tower" && typeof rg === "function") {
        rg("farm");
      }
      if (typeof l !== "undefined" && l && l.tower && typeof Cs === "function") {
        Cs(false);
      }
      if (typeof V === "function") V();
      return { ok: true, exited: !(typeof l !== "undefined" && l && l.tower) };
    } catch (err) {
      return { ok: false, reason: String(err && err.message ? err.message : err) };
    }
  },
  claimWeeklyBoss: function () {
    if (typeof o === "undefined" || !o || !o.fac || typeof I1 !== "function" || typeof Pu !== "function") {
      return { ok: false, reason: "no_fn" };
    }
    if ((typeof localRewardBusy !== "undefined" && localRewardBusy) ||
        (typeof localRewardPending === "function" && localRewardPending()) ||
        (window.localGameStorage && (window.localGameStorage.frozen || window.localGameStorage.pending > 0))) {
      return { ok: false, reason: "tx_busy" };
    }
    try {
      const r = I1();
      if (r && r.wbRank && !r.wbClaimed) {
        Pu();
        return { ok: true, claimed: true, rank: r.wbRank };
      }
      return { ok: true, claimed: false };
    } catch (err) {
      return { ok: false, reason: String(err && err.message ? err.message : err) };
    }
  },
  challengeWeeklyBoss: function () {
    if (typeof o === "undefined" || !o || !o.fac || typeof d2 !== "function" || typeof wu !== "function" || typeof I1 !== "function") {
      return { ok: false, reason: "no_fn" };
    }
    try {
      const r = I1();
      const cap = typeof qe === "number" ? qe : 3;
      const lvlOk = o.lvl >= 20 || (typeof Q === "function" && Q().stat && Q().stat.reborn > 0);
      const tpBlocked = Boolean(typeof l !== "undefined" && l && l.town && (l.tpCd || 0) > 0);
      const inBf = Boolean(typeof l !== "undefined" && l && (l.battlefield || l.sat));
      const inVaNow = Boolean((typeof vuotAi !== "undefined" && vuotAi && typeof vuotAi.room === "function" && (() => { const rm = vuotAi.room(); return rm && rm.phase === "active" && rm.solo !== true; })()) || (typeof worldBossNativeClient !== "undefined" && worldBossNativeClient && typeof worldBossNativeClient.battle === "function" && (() => { const b = worldBossNativeClient.battle(); return b && String((b.worldBoss && b.worldBoss.eventId) || "").startsWith("vuotai-"); })()));
      const rwBusy = Boolean(
        (typeof localRewardBusy !== "undefined" && localRewardBusy) ||
        (typeof localRewardPending === "function" && localRewardPending()) ||
        (window.localGameStorage && (window.localGameStorage.frozen || window.localGameStorage.pending > 0))
      );
      if (!d2() && !tpBlocked && !inBf && !inVaNow && !rwBusy && lvlOk && r && (r.wbTries | 0) < cap) {
        wu();
        return { ok: true, challenged: true };
      }
      return { ok: true, challenged: false };
    } catch (err) {
      return { ok: false, reason: String(err && err.message ? err.message : err) };
    }
  },
  claimGifts: async function (wantLogin, wantLvms) {
    if (typeof o === "undefined" || !o || !o.fac || typeof yh !== "function") {
      return { ok: false, reason: "no_fn" };
    }
    try {
      const y = yh();
      const claimed = [];
      if (wantLogin && (y.login | 0) > 0 && typeof Wv === "function") {
        await Wv();
        claimed.push("điểm danh");
      }
      if (wantLvms && (y.lvms | 0) > 0) {
        if (window.localGameAuth && window.localGameStorage && typeof localRewardAction === "function") {
          await localRewardAction("/api/reward-wallet/claim", { slot: m0, mode: "level", level: "all" });
          claimed.push("mốc cấp");
        } else if (typeof go === "function" && typeof gh === "function") {
          for (const [lv] of go()) gh(lv);
          if (typeof ${'$'} === "function") ${'$'}();
          claimed.push("mốc cấp");
        }
      }
      return { ok: true, claimed: claimed };
    } catch (err) {
      return { ok: false, reason: String(err && err.message ? err.message : err) };
    }
  },
  openChest: async function () {
    if (typeof o === "undefined" || !o || !o.fac || typeof yh !== "function" || typeof bh !== "function") {
      return { ok: false, reason: "no_fn" };
    }
    try {
      const y = yh();
      if ((y.chest | 0) > 0) {
        await bh();
        return { ok: true, opened: 1 };
      }
      return { ok: true, opened: 0 };
    } catch (err) {
      return { ok: false, reason: String(err && err.message ? err.message : err) };
    }
  },
  useDaTauTicketIfReady: async function (maxUses) {
    if (typeof o === "undefined" || !o || !o.fac || typeof nA !== "function" || typeof Qe !== "function" || typeof N !== "function" || typeof f2 !== "function") {
      return { ok: false, reason: "no_fn" };
    }
    try {
      if ((typeof localRewardBusy !== "undefined" && localRewardBusy) ||
          (typeof localRewardPending === "function" && localRewardPending())) {
        return { ok: false, reason: "busy" };
      }
      const minLv = typeof kA === "number" ? kA : 20;
      if ((o.lvl | 0) < minLv) return { ok: false, reason: "low_lvl" };
      const capUses = (typeof maxUses === "number" && Number.isFinite(maxUses) && maxUses > 0)
        ? Math.min(100, Math.floor(maxUses))
        : 100;
      const dt = nA();
      const ldtNow = N("misc", "ldt") | 0;
      const beforeLim = Qe();
      const beforeUsed = typeof localDaTauTokenUses === "function"
        ? (Number(localDaTauTokenUses(dt)) || 0)
        : Math.max((dt.ldtDay === dt.day ? (dt.ldtUsed | 0) : 0), Math.ceil((dt.extra || 0) / 20));
      if (beforeUsed >= capUses || beforeUsed >= 100 || (dt.today | 0) >= 140 || (dt.today | 0) < beforeLim || ldtNow <= 0) {
        return { ok: true, used: false, today: dt.today | 0, limit: beforeLim, ldt: ldtNow, ldtUsed: beforeUsed };
      }
      const res = await Promise.resolve(f2(true));
      const dtAfter = nA();
      const afterLim = Qe();
      const afterLdt = N("misc", "ldt") | 0;
      const afterUsed = typeof localDaTauTokenUses === "function"
        ? (Number(localDaTauTokenUses(dtAfter)) || 0)
        : Math.max((dtAfter.ldtDay === dtAfter.day ? (dtAfter.ldtUsed | 0) : 0), Math.ceil((dtAfter.extra || 0) / 20));
      return {
        ok: true,
        used: Boolean(res !== false && (afterLim > beforeLim || afterLdt < ldtNow)),
        today: dtAfter.today | 0,
        limit: afterLim,
        ldt: afterLdt,
        ldtUsed: afterUsed
      };
    } catch (err) {
      return { ok: false, reason: String(err && err.message ? err.message : err) };
    }
  },
  useDaTauFinishToken: async function () {
    try {
      if (typeof useDaTauCompletionToken !== "function") return { ok: false, reason: "no_fn" };
      const res = await Promise.resolve(useDaTauCompletionToken());
      return { ok: Boolean(res !== false && res != null) };
    } catch (err) {
      return { ok: false, reason: String(err && err.message ? err.message : err) };
    }
  },
  startAssassin: function () {
    if (typeof o === "undefined" || !o || !o.fac || typeof l === "undefined" || !l ||
        typeof Ou !== "function" || typeof qc !== "function" || typeof N !== "function") {
      return { ok: false, reason: "no_fn" };
    }
    if (l.sat || l.dg || l.tower || l.town || l.battlefield || l.deadT > 0) {
      return { ok: false, reason: "busy_or_town" };
    }
    if ((o.lvl | 0) < 20 || (N("misc", "lb") | 0) < 1) {
      return { ok: false, reason: "no_ticket_or_low_lvl" };
    }
    if (typeof sourceAssassinBudget !== "undefined" && sourceAssassinBudget &&
        sourceAssassinBudget.characterId === o.characterId &&
        sourceAssassinBudget.remaining <= 0 &&
        Date.now() < sourceAssassinBudget.resetAt) {
      return { ok: false, reason: "budget_exhausted" };
    }
    try {
      Ou(qc());
      return { ok: true, started: true };
    } catch (err) {
      return { ok: false, reason: String(err && err.message ? err.message : err) };
    }
  },
  startBoat: function () {
    if (typeof o === "undefined" || !o || !o.fac || typeof l === "undefined" || !l ||
        typeof nl !== "function" || typeof d2 !== "function" || typeof Xo !== "function" || typeof Ve !== "function") {
      return { ok: false, reason: "no_fn" };
    }
    if (d2() || l.sat || l.town || l.battlefield || l.deadT > 0) {
      return { ok: false, reason: "busy_or_town" };
    }
    if (!Xo() || Ve() <= 0 || (typeof y0 === "function" && !y0())) {
      return { ok: false, reason: "unavailable" };
    }
    try {
      nl();
      return { ok: true, started: true };
    } catch (err) {
      return { ok: false, reason: String(err && err.message ? err.message : err) };
    }
  },
  buyKtcItem: async function (itemKey, reqQty) {
    if (typeof o === "undefined" || !o || !o.fac || typeof J0 === "undefined" || typeof Ba !== "function") {
      return { ok: false, reason: "no_fn" };
    }
    if (window.__vlmKtcBuyBusy) return { ok: false, reason: "busy" };
    if ((typeof localRewardBusy !== "undefined" && localRewardBusy) ||
        (typeof localRewardPending === "function" && localRewardPending()) ||
        (window.localGameStorage && (window.localGameStorage.frozen || window.localGameStorage.pending > 0))) {
      return { ok: false, reason: "reward_busy" };
    }
    if (typeof localEquipmentJobs !== "undefined" && localEquipmentJobs && localEquipmentJobs.size > 0) {
      return { ok: false, reason: "equip_busy" };
    }
    const key = String(itemKey || "");
    const entry = J0.find(function (x) { return x && x.k === key; });
    if (!entry) return { ok: false, reason: "not_found" };
    const want = Math.max(1, Math.min(100, Math.floor(Number(reqQty) || 1)));
    let maxCan = want;
    if (typeof entry.kx === "number" && entry.kx > 0) {
      maxCan = Math.min(maxCan, Math.floor(entry.kx));
    }
    if (entry.knb > 0) {
      maxCan = Math.min(maxCan, Math.floor((Number(o.knb) || 0) / entry.knb));
    } else if (entry.gold > 0) {
      maxCan = Math.min(maxCan, Math.floor((Number(o.gold) || 0) / entry.gold));
    }
    if (key === "ldt" && typeof T4 === "number" && typeof C4 === "function") {
      maxCan = Math.min(maxCan, Math.max(0, (T4 | 0) - (C4().n | 0)));
    }
    if (maxCan <= 0) return { ok: false, reason: "limit_or_currency", n: 0 };
    window.__vlmKtcBuyBusy = true;
    try {
      const prevLdt = typeof N === "function" && key === "ldt" ? (N("misc", "ldt") | 0) : 0;
      const prevMua = (key === "ldt" && typeof C4 === "function") ? (C4().n | 0) : 0;
      const res = await Ba(key, maxCan);
      if (!res || res === false || res === 0) return { ok: false, reason: "rejected", n: 0 };
      const afterLdt = typeof N === "function" && key === "ldt" ? (N("misc", "ldt") | 0) : 0;
      const afterMua = (key === "ldt" && typeof C4 === "function") ? (C4().n | 0) : 0;
      const bought = typeof res === "number"
        ? res
        : (res && typeof res === "object" && typeof res.count === "number")
          ? res.count
          : (key === "ldt" ? Math.max(afterLdt - prevLdt, afterMua - prevMua, 0) : maxCan);
      return {
        ok: bought > 0,
        n: bought,
        ldt: afterLdt,
        ldtMua: afterMua
      };
    } catch (err) {
      return { ok: false, reason: String(err && err.message ? err.message : err), n: 0 };
    } finally {
      window.__vlmKtcBuyBusy = false;
    }
  },
  getKnbStatus: async function () {
    if (typeof o === "undefined" || !o || !o.fac) {
      return { ok: false, reason: "no_char" };
    }
    const price = typeof ${'$'}4 === "number" ? ${'$'}4 : 100000;
    let gold = Number(o.gold) || 0;
    let knb = Number(o.knb) || 0;
    let used = typeof Ji === "function" ? (Ji().n | 0) : 0;
    let limit = typeof q7 === "number" ? (q7 | 0) : 1000;
    if (window.localGameAuth && typeof localTradeApi === "function" && typeof m0 === "number") {
      try {
        const res = await localTradeApi("/api/gold/exchange?slot=" + m0);
        if (res && typeof res === "object") {
          if (typeof res.gold === "number") gold = res.gold;
          if (typeof res.balance === "number") knb = res.balance;
          if (typeof res.used === "number") used = res.used | 0;
          if (typeof res.limit === "number") limit = res.limit | 0;
          const day = new Date(Date.now() + 7 * 3600000).toISOString().slice(0, 10);
          window.__VLM_KNB_CACHE__ = { day: day, used: used, limit: limit };
        }
      } catch (_) {}
    }
    return { ok: true, gold: gold, knb: knb, used: used, limit: limit, price: price };
  },
  buyKnbBatch: async function (amount) {
    if (typeof o === "undefined" || !o || !o.fac || typeof Ba !== "function") {
      return { ok: false, reason: "no_fn" };
    }
    if (typeof l === "undefined" || !l || !l.town) {
      return { ok: false, reason: "need_town" };
    }
    if (window.__vlmKnbBuyBusy) return { ok: false, reason: "busy" };
    if ((typeof localRewardBusy !== "undefined" && localRewardBusy) ||
        (typeof localRewardPending === "function" && localRewardPending()) ||
        (window.localGameStorage && (window.localGameStorage.frozen || window.localGameStorage.pending > 0))) {
      return { ok: false, reason: "reward_busy" };
    }
    if (typeof localEquipmentJobs !== "undefined" && localEquipmentJobs && localEquipmentJobs.size > 0) {
      return { ok: false, reason: "equip_busy" };
    }
    const limit = typeof q7 === "number" ? (q7 | 0) : 1000;
    const amt = Math.max(1, Math.min(limit, Math.floor(Number(amount) || 0)));
    const price = typeof ${'$'}4 === "number" ? ${'$'}4 : 100000;
    if ((Number(o.gold) || 0) < amt * price) {
      return { ok: false, reason: "not_enough_gold", gold: Number(o.gold) || 0 };
    }
    window.__vlmKnbBuyBusy = true;
    try {
      const beforeUsed = typeof Ji === "function" ? (Ji().n | 0) : 0;
      const beforeKnb = Number(o.knb) || 0;
      const res = await Ba("knb", amt);
      if (!res || (typeof res === "number" && res <= 0)) {
        return { ok: false, reason: "failed", bought: 0 };
      }
      const used = (res && typeof res.used === "number") ? (res.used | 0) : (typeof Ji === "function" ? (Ji().n | 0) : (beforeUsed + amt));
      const srvLimit = (res && typeof res.limit === "number") ? (res.limit | 0) : limit;
      const gold = (res && typeof res.gold === "number") ? res.gold : (Number(o.gold) || 0);
      const knb = (res && typeof res.balance === "number") ? res.balance : (Number(o.knb) || 0);
      const bought = (res && typeof res.amount === "number") ? (res.amount | 0) : Math.max(0, Math.min(amt, used - beforeUsed || knb - beforeKnb || amt));
      if (bought > 0) {
        const day = new Date(Date.now() + 7 * 3600000).toISOString().slice(0, 10);
        window.__VLM_KNB_CACHE__ = { day: day, used: used, limit: srvLimit };
      }
      return { ok: bought > 0, bought: bought, used: used, limit: srvLimit, gold: gold, knb: knb };
    } catch (err) {
      return { ok: false, reason: String(err && err.message ? err.message : err), bought: 0 };
    } finally {
      window.__vlmKnbBuyBusy = false;
    }
  }
};

window.__VLM_WORLD_BOSS__ = {
  getLocalState: function () {
    const hud = document.querySelector(".world-boss-native-hud");
    let hudEnded = false;
    if (hud) {
      const prog = hud.querySelector("progress[data-hp]");
      const msg = (hud.querySelector("[data-message]")?.textContent || "").trim();
      const maxVal = prog ? Number(prog.max) : 0;
      const curVal = prog ? Number(prog.value) : 0;
      if ((maxVal > 0 && curVal <= 0) || /kết thúc|tiêu diệt|hết giờ/i.test(msg)) {
        hudEnded = true;
      }
    }
    const isVaClient = Boolean(
      (typeof vuotAi !== "undefined" && vuotAi && typeof vuotAi.room === "function" && (() => { const r = vuotAi.room(); return r && r.phase === "active" && r.solo !== true; })()) ||
      (typeof worldBossNativeClient !== "undefined" && worldBossNativeClient && typeof worldBossNativeClient.battle === "function" && (() => { const b = worldBossNativeClient.battle(); return b && String((b.worldBoss && b.worldBoss.eventId) || "").startsWith("vuotai-"); })()) ||
      (() => { const h = document.getElementById("vuotAiHud"); return h && !h.hidden && h.offsetParent !== null; })()
    );
    const nativeActive = Boolean(
      !isVaClient &&
      typeof worldBossNativeClient !== "undefined" &&
      worldBossNativeClient &&
      typeof worldBossNativeClient.active === "function" &&
      worldBossNativeClient.active()
    );
    const inArena = Boolean(
      !isVaClient && (
        hud ||
        document.querySelector(".world-boss-world") ||
        nativeActive ||
        (typeof l !== "undefined" && l && l.worldBoss && l.worldBoss.eventId && !String(l.worldBoss.eventId).startsWith("vuotai-"))
      )
    );
    const inTown = Boolean(typeof l !== "undefined" && l && l.town);
    const backBtn = document.getElementById("bBack");
    const hasBackBtn = Boolean(backBtn && !backBtn.hidden && backBtn.offsetParent !== null);
    return { inArena, nativeActive, hudEnded, inTown, hasBackBtn };
  },
  disarmTowerMode: function () {
    if ((typeof localRewardBusy !== "undefined" && localRewardBusy) ||
        (typeof localRewardPending === "function" && localRewardPending()) ||
        (window.localGameStorage && (window.localGameStorage.frozen || window.localGameStorage.pending > 0))) {
      return false;
    }
    if (typeof o !== "undefined" && o && o.mode === "tower") {
      o.mode = "farm";
      return true;
    }
    return false;
  },
  getStatus: async function () {
    if (typeof o === "undefined" || !o || !o.fac || typeof localTradeApi !== "function" || typeof m0 !== "number") {
      return { ok: false, reason: "not_ready" };
    }
    try {
      const native = Boolean(window.localGameConfig && window.localGameConfig.worldBossNative === true);
      const data = await localTradeApi((native ? "/api/world-boss/native/status?" : "/api/world-boss/status?") +
        new URLSearchParams({ slot: m0, characterId: o.characterId }));
      const boss = data && data.boss;
      const sched = data && data.schedule;
      const serverNow = Number(data && data.serverNow) || Date.now();
      const hp = boss && Number.isFinite(Number(boss.hp)) ? Number(boss.hp) : 0;
      const maxHp = boss && Number.isFinite(Number(boss.maxHp)) ? Number(boss.maxHp) : 0;
      const reason = boss && boss.reason ? String(boss.reason) : "";
      const eventId = String((boss && (boss.id || boss.eventId)) || "");
      const dead = Boolean(
        boss && (
          boss.phase === "ended" ||
          reason === "killed" ||
          (maxHp > 0 && hp <= 0) ||
          (Number(boss.endsAt) > 0 && serverNow >= Number(boss.endsAt))
        )
      );
      const live = Boolean(boss && boss.phase === "active" && !dead && serverNow < boss.endsAt);
      const loc = this.getLocalState();
      const refTimes = live ? boss : (sched || boss || {});
      const myDamage = Math.max(0, Number(data && data.me && data.me.damage) || 0);
      const hit1m = myDamage >= 1000000;
      window.__VLM_WB_LIVE__ = {
        eventId: eventId,
        damage: myDamage,
        hit1m: hit1m,
        phase: boss ? boss.phase : "none",
        at: Date.now()
      };
      return {
        ok: true,
        enabled: Boolean(data && data.enabled),
        native: native,
        live: live,
        dead: dead,
        hp: hp,
        maxHp: maxHp,
        reason: reason,
        continuous: Boolean(data && data.continuous),
        phase: boss ? boss.phase : "none",
        eventId: eventId,
        myDamage: myDamage,
        hit1m: hit1m,
        bossHp: hp,
        bossMaxHp: maxHp,
        serverNow: serverNow,
        startsAt: Number(refTimes && refTimes.startsAt) || 0,
        endsAt: Number(refTimes && refTimes.endsAt) || 0,
        participating: Boolean(data && data.me && data.me.participating),
        inArena: loc.inArena,
        nativeActive: loc.nativeActive,
        hudEnded: loc.hudEnded,
        inTown: loc.inTown
      };
    } catch (err) {
      return { ok: false, reason: String(err && err.message ? err.message : err) };
    }
  },
  leaveInstanceIfNeeded: async function () {
    if (typeof l === "undefined" || !l) return false;
    if ((typeof localRewardBusy !== "undefined" && localRewardBusy) ||
        (typeof localRewardPending === "function" && localRewardPending()) ||
        (window.localGameStorage && (window.localGameStorage.frozen || window.localGameStorage.pending > 0))) {
      return false;
    }
    let exited = false;
    try {
      if (l.tower && typeof Cs === "function") { await Promise.race([Promise.resolve(Cs(false)), new Promise((r) => setTimeout(r, 4000))]); exited = true; }
      if (typeof o !== "undefined" && o && o.mode === "tower") { o.mode = "farm"; }
      if (l.dg && typeof Qt === "function") { await Promise.race([Promise.resolve(Qt()), new Promise((r) => setTimeout(r, 4000))]); exited = true; }
      if (l.sat) {
        if (typeof localEquipmentSourceActive === "function" && localEquipmentSourceActive() && typeof localEquipmentSourceCommand === "function") {
          await Promise.race([Promise.resolve(localEquipmentSourceCommand("activity-leave")), new Promise((r) => setTimeout(r, 4000))]);
        } else if (typeof Qt === "function") {
          await Promise.race([Promise.resolve(Qt()), new Promise((r) => setTimeout(r, 4000))]);
        }
        exited = true;
      }
      if (exited) {
        const dl = Date.now() + 3000;
        while ((l.tower || l.dg || l.sat) && Date.now() < dl) {
          await new Promise((r) => setTimeout(r, 200));
        }
      }
    } catch (_) {}
    return exited;
  },
  openAndJoin: async function () {
    if (typeof N1 !== "function") return { ok: false, reason: "no_fn" };
    await this.leaveInstanceIfNeeded();
    N1("world-boss");
    for (let i = 0; i < 12; i++) {
      await new Promise((r) => setTimeout(r, 250));
      const joinBtn = document.getElementById("worldBossJoin");
      if (joinBtn && !joinBtn.disabled) {
        joinBtn.click();
        return { ok: true, joined: true };
      }
      const enterArenaBtn = document.getElementById("worldBossArena");
      if (enterArenaBtn && !enterArenaBtn.disabled && enterArenaBtn.offsetParent !== null) {
        enterArenaBtn.click();
        return { ok: true, joined: true, enteredArena: true };
      }
      const locNow = this.getLocalState();
      if (locNow.inArena || document.querySelector(".world-boss-native-hud")) {
        return { ok: true, alreadyIn: true };
      }
    }
    return { ok: false, reason: "join_btn_unavailable" };
  },
  closeArenaIfEnded: function () {
    try {
      if (typeof worldBossPresence !== "undefined" && worldBossPresence && typeof worldBossPresence.stop === "function") {
        worldBossPresence.stop();
      }
      if (typeof worldBossBattle !== "undefined" && worldBossBattle && typeof worldBossBattle.close === "function") {
        worldBossBattle.close();
      }
      return { ok: true };
    } catch (err) {
      return { ok: false, reason: String(err && err.message ? err.message : err) };
    }
  },
  finishAndExitArena: async function () {
    const loc = this.getLocalState();
    let synced = false;
    if ((loc.nativeActive || loc.inArena) &&
        typeof localEquipmentSourceCommand === "function" &&
        typeof localEquipmentSourceActive === "function" &&
        localEquipmentSourceActive()) {
      for (let si = 0; si < 2; si++) {
        try {
          await localEquipmentSourceCommand("sync");
          synced = true;
        } catch (_) {}
        if (typeof l !== "undefined" && l && l.town) break;
        if (si === 0) await new Promise((r) => setTimeout(r, 1000));
      }
    }
    this.closeArenaIfEnded();
    try {
      if (document.getElementById("worldBossPanel") && typeof n0 === "function") n0();
    } catch (_) {}
    let exitedTown = false;
    if (typeof l !== "undefined" && l && l.town) {
      const backBtn = document.getElementById("bBack");
      if (backBtn) {
        try { backBtn.click(); exitedTown = true; } catch (_) {}
      }
    }
    return { ok: true, synced, exitedTown };
  }
};

function __vlmVuotAiMeta() {
  try {
    const _rawRoom = (typeof vuotAi !== "undefined" && vuotAi && typeof vuotAi.room === "function") ? vuotAi.room() : null;
    const room = (_rawRoom && _rawRoom.solo !== true) ? _rawRoom : null;
    const b = (typeof worldBossNativeClient !== "undefined" && worldBossNativeClient && typeof worldBossNativeClient.battle === "function")
      ? worldBossNativeClient.battle() : null;
    const wbObj = (b && b.worldBoss) ? b.worldBoss : ((typeof l !== "undefined" && l && l.worldBoss) ? l.worldBoss : null);
    const eid = String((wbObj && wbObj.eventId) || "");
    const isVaBt = eid.startsWith("vuotai-");
    const hud = Boolean(document.getElementById("vuotAiHud"));
    const inVa = Boolean((room && room.phase === "active") || isVaBt || hud);
    const inLobby = Boolean(room && room.phase === "lobby");
    const holdActive = Date.now() < (Number(window.__VLM_VA_HOLD_UNTIL__) || 0);
    return {
      inVa: inVa,
      inLobby: inLobby,
      vaPreparing: Boolean(inVa || inLobby || holdActive),
      room: room,
      bt: isVaBt ? wbObj : null,
      stage: Number((isVaBt && wbObj && wbObj.stage) || (room && room.stage) || 0) || 0,
      mode: String((isVaBt && wbObj && wbObj.mode) || (room && room.mode) || "").toLowerCase(),
      hud: hud
    };
  } catch {
    return { inVa: false, inLobby: false, vaPreparing: false, room: null, bt: null, stage: 0, mode: "", hud: false };
  }
}

function __vlmCountEnemiesNearTarget(radiusPx) {
  try {
    if (typeof v === "undefined" || !v || typeof l === "undefined" || !l || !Array.isArray(l.enemies)) return 0;
    const alive = l.enemies.filter((e) => e && !e.dead && !e.released && Number.isFinite(e.x) && Number.isFinite(e.y));
    if (!alive.length) return 0;
    let tgt = alive[0];
    let bestD = Infinity;
    for (const e of alive) {
      const d = Math.hypot(e.x - v.x, e.y - v.y);
      if (d < bestD) { bestD = d; tgt = e; }
    }
    const lim = Math.max(40, Number(radiusPx) || 96) + 18;
    let cnt = 0;
    for (const e of alive) {
      if (Math.hypot(e.x - tgt.x, e.y - tgt.y) <= lim) cnt++;
    }
    return cnt;
  } catch {
    return 99;
  }
}

function __vlmPickReflectPlan() {
  const basicFallback = {
    id: "basic",
    name: "Đánh thường",
    tier: "basic",
    estTargets: 1,
    isPoison: false,
    hasLeech: false,
    leechRatio: 0,
    spotRadius: 0,
    dps: 0,
    isSafe1x: true,
    is1x: false,
    is3x: false
  };
  try {
    const P = (typeof l !== "undefined" && l && l.P) ? l.P : null;
    const mounted = Boolean(typeof l !== "undefined" && l && l.mounted);
    const leechVal = (P ? Number(P.leech) : 0) || 0;
    const maxHp = Math.max(1, Number((P && (P.life || P.lifeMax)) || (typeof l !== "undefined" && l && (l.maxLife || l.hpMax)) || 1000));
    const lifeRecPct = Math.max(0, Number(P && P.lifeRecoveryPct) || 0);
    const actives = (P && Array.isArray(P.actives)) ? P.actives : [];
    const SK_1X_IDS = new Set([10, 29, 34, 45, 63, 65, 80, 85, 99, 102, 119, 122, 135, 145, 153, 155, 169]);
    const SK_3X_IDS = new Set([31, 35, 37, 47, 50, 54, 64, 68, 82, 105, 113, 138, 139, 140, 158, 164, 172, 272, 317, 385]);
    const SK_150_IDS = new Set([1055, 1056, 1057, 1058, 1059, 1060, 1061, 1062, 1063, 1065, 1066, 1067, 1069, 1070, 1071, 1073, 1074, 1075, 1076, 1078, 1079, 1080, 1081]);
    const tier1xClean = [];
    const tier1xAny = [];
    const tier3xSafe = [];
    const tierSingleOther = [];
    const burstLeechCands = [];
    const burstSpotCands = [];
    const c1xAll = [];
    const c3xAll = [];
    const c150All = [];

    for (const sk of actives) {
      if (!sk || sk.id == null || sk.id === "basic") continue;
      const sid = Number(sk.id);
      const normId = Number.isFinite(sid) ? sid : sk.id;
      const meta = (typeof T !== "undefined" && T) ? T[sk.id] : null;
      const canAutoDismount = (typeof S3 === "function") ? Boolean(S3()) : (o.autoRide !== false);
      if (!canAutoDismount && meta && typeof E3 === "function" && !E3(meta, mounted)) continue;
      if (meta && typeof te === "function" && te(meta)) continue;
      const req = Number((meta && meta.req) || sk.req || 0) || 0;
      const form = (meta && meta.form != null) ? Number(meta.form) : -1;
      const is1x = SK_1X_IDS.has(sid) || (req > 0 && req <= 15);
      const is3x = !is1x && (SK_3X_IDS.has(sid) || (req >= 20 && req <= 35));
      const skLv = (typeof o !== "undefined" && o && o.sk) ? (o.sk[sid] | 0) : 1;
      const is150 = (SK_150_IDS.has(sid) || Number(meta && meta.tier) === 150 || req >= 150) && skLv >= 1;
      const geo = sk.geo || (meta && meta.geo) || null;
      const isSelfOrWall = Boolean(sk.around || form === 7 || (geo && (geo.k === "self" || geo.k === "wall")));
      const nMis = Math.max(1, Number(sk.nMis) || Number(meta && meta.childN) || 1);
      const rawTargets = Math.max(1, Number(sk.targets) || 1, nMis);
      const isSpot = Boolean(form === 6 || (geo && geo.k === "spot"));
      const spotRadius = Number((geo && (geo.r || geo.area)) || (isSpot ? 96 : 0)) || 0;
      const hasEv2 = Boolean(sk.ev);
      const isHeavyAoe = Boolean(isSelfOrWall || (!is1x && !is3x && geo && (geo.pierce || geo.k === "spot")));
      const estTargets = (is1x && !isSelfOrWall && nMis <= 1)
        ? 1
        : (is3x && isSpot ? 3 : (isHeavyAoe ? 6 : (rawTargets * (hasEv2 ? 2 : 1))));
      const isPoison = Number((sk.parts && sk.parts.poison) || (meta && meta.parts && meta.parts.poison) || 0) > 0;
      const isWpn = Boolean(sk.wpn || sk.ext || sk.basic || (meta && (meta.wpn || meta.phys)));
      const hasLeech = Boolean(isWpn && leechVal >= 3);
      const dps = Number(sk.dps) || 0;
      const rate = Math.max(0.5, Number(sk.rate) || 1.2);
      const estHitDmg = Number(sk.tot) || (dps > 0 ? (dps / rate) : 0);
      const healPerHit = (isWpn && leechVal > 0 && estHitDmg > 0)
        ? (estHitDmg * (leechVal / 100) * (1 + lifeRecPct / 100))
        : 0;
      const leechRatio = healPerHit / (maxHp * 0.10);
      const isCleanPureSingle = Boolean(!isSelfOrWall && !isSpot && nMis <= 1 && !(geo && geo.pierce) && !hasEv2);
      const name = String(sk.n || (meta && meta.n) || normId);
      const cand = {
        id: normId,
        name: name,
        tier: is150 ? "150x" : (is1x ? "1x" : (is3x ? "3x" : "other")),
        estTargets: estTargets,
        isPoison: isPoison,
        hasLeech: hasLeech,
        leechRatio: leechRatio,
        spotRadius: spotRadius,
        dps: dps,
        isSafe1x: Boolean((is1x && !isSelfOrWall && nMis <= 1) || (is3x && !isSelfOrWall && !isSpot && nMis <= 1) || (isCleanPureSingle && req <= 60 && hasLeech)),
        is1x: is1x,
        is3x: is3x,
        is150: is150
      };
      if (is1x && !isSelfOrWall && !isPoison) c1xAll.push(cand);
      if (is3x && !isSelfOrWall && !isPoison) c3xAll.push(cand);
      if (is150) c150All.push(cand);

      // Priority 1: pure single-target clean high-DPS weapon skill (e.g. NMK 88 / 385 / 85) OR 1x clean
      if ((isCleanPureSingle && req <= 60 && hasLeech && !isPoison) || (is1x && !isSelfOrWall && nMis <= 1)) {
        tier1xClean.push(cand);
      } else if (is1x && !isSelfOrWall) {
        tier1xAny.push(cand);
      } else if (is3x && !isSelfOrWall && nMis <= 2) {
        tier3xSafe.push(cand);
      } else if (!isSelfOrWall && !(geo && geo.pierce) && nMis <= 2 && estTargets <= 2 && !isPoison) {
        tierSingleOther.push(cand);
      }

      // Priority 2: high-leech weapon 3x AoE burst (e.g. VĐK 158 Kiếm Phi Kinh Thiên with leechRatio >= 0.70, no ev2)
      if (is3x && isWpn && !hasEv2 && !isSelfOrWall && !isPoison && leechVal >= 5 && leechRatio >= 0.70) {
        burstLeechCands.push(cand);
      }
      // Priority 3: controlled 3x spot AoE for internal / VĐ Khí (e.g. 164 Bác Cấp Nhi Phục)
      if (is3x && isSpot && !isWpn && !isSelfOrWall && !hasEv2 && !isPoison && spotRadius <= 130) {
        burstSpotCands.push(cand);
      }
    }

    let safe = null;
    if (tier1xClean.length) {
      tier1xClean.sort((a, b) => b.dps - a.dps);
      const top = tier1xClean[0];
      const leechPick = (top.dps > 0) ? tier1xClean.find((c) => c.hasLeech && c.dps >= top.dps * 0.6) : null;
      safe = leechPick || top;
    } else if (tier1xAny.length) {
      tier1xAny.sort((a, b) => (a.estTargets - b.estTargets) || (b.dps - a.dps));
      safe = tier1xAny[0];
    } else if (tier3xSafe.length) {
      tier3xSafe.sort((a, b) => (a.estTargets - b.estTargets) || (Number(b.hasLeech) - Number(a.hasLeech)) || (b.dps - a.dps));
      safe = tier3xSafe[0];
    } else if (tierSingleOther.length) {
      tierSingleOther.sort((a, b) => (Number(b.hasLeech) - Number(a.hasLeech)) || (b.dps - a.dps));
      safe = tierSingleOther[0];
    } else {
      const bDps = Number(P && P.basic && P.basic.dps) || 0;
      const bTot = Number(P && P.basic && P.basic.tot) || bDps;
      const bHeal = (leechVal > 0 && bTot > 0) ? (bTot * (leechVal / 100) * (1 + lifeRecPct / 100)) : 0;
      safe = Object.assign({}, basicFallback, {
        hasLeech: leechVal >= 3,
        leechRatio: bHeal / (maxHp * 0.10),
        dps: bDps
      });
    }

    let burstLeech = null;
    if (burstLeechCands.length) {
      burstLeechCands.sort((a, b) => (b.leechRatio - a.leechRatio) || (b.dps - a.dps));
      if (burstLeechCands[0].id !== safe.id && burstLeechCands[0].dps >= (safe.dps || 0) * 1.1) {
        burstLeech = burstLeechCands[0];
      }
    }

    let burstCappedAoe = null;
    if (burstSpotCands.length) {
      burstSpotCands.sort((a, b) => b.dps - a.dps);
      if (burstSpotCands[0].id !== safe.id && burstSpotCands[0].dps > (safe.dps || 0) * 1.15) {
        burstCappedAoe = burstSpotCands[0];
      }
    }

    c1xAll.sort((a, b) => (a.estTargets - b.estTargets) || (b.dps - a.dps));
    c3xAll.sort((a, b) => (b.leechRatio - a.leechRatio) || (b.dps - a.dps));
    c150All.sort((a, b) => (Number(a.isPoison) - Number(b.isPoison)) || (b.dps - a.dps));
    const best1x = c1xAll[0] || safe;
    const best3x = c3xAll[0] || best1x || safe;
    const best150 = c150All[0] || null;
    return { safe, burstLeech, burstCappedAoe, best1x, best3x, best150 };
  } catch {
    return { safe: basicFallback, burstLeech: null, burstCappedAoe: null, best1x: basicFallback, best3x: basicFallback, best150: null };
  }
}

function __vlmPickSafeReflectSkill() {
  return __vlmPickReflectPlan().safe;
}

function __vlmApplyMainSkill(skillId, st) {
  const wantId = skillId === "basic" ? "basic" : Number(skillId);
  if (wantId !== "basic" && typeof l !== "undefined" && l && l.mounted &&
      typeof T !== "undefined" && T && T[wantId] && typeof E3 === "function" && !E3(T[wantId], true) &&
      typeof Ka === "function") {
    if ((l.rideCd || 0) > 0) l.rideCd = 0;
    Ka(false, true);
  }
  const curPMainId = (typeof l !== "undefined" && l && l.P && l.P.main) ? l.P.main.id : undefined;
  const changed = o.rot !== false || o.mainLock !== true || o.main !== wantId || curPMainId !== wantId;
  o.rot = false;
  o.main = wantId;
  o.mainLock = true;
  if (changed) {
    l.dirty = true;
    if (typeof D0 === "function") D0();
    const nowMs = Date.now();
    if (st && nowMs - (st.lastSkillUiAt || 0) >= 400) {
      st.lastSkillUiAt = nowMs;
      if (typeof Zn === "function") Zn();
    }
  }
  return changed;
}

function __vlmVaOrigKey() {
  const slot = (typeof m0 === "number" ? m0 : ((typeof window !== "undefined" && window.localGameSlot) | 0));
  const cid = String((typeof o !== "undefined" && o && (o.characterId || o.id || o.name)) || "0");
  return "vlm_va_orig_v1_" + slot + "_" + cid;
}

function __vlmReadVaOrig() {
  try {
    if (typeof localStorage === "undefined" || !localStorage) return null;
    const raw = localStorage.getItem(__vlmVaOrigKey());
    if (!raw) return null;
    const obj = JSON.parse(raw);
    return (obj && typeof obj === "object") ? obj : null;
  } catch {
    return null;
  }
}

function __vlmWriteVaOrig(st) {
  try {
    if (!st || typeof localStorage === "undefined" || !localStorage) return;
    localStorage.setItem(__vlmVaOrigKey(), JSON.stringify({
      origPotHp: st.origPotHp,
      origPotOff: st.origPotOff,
      origPotBuy: st.origPotBuy,
      origAutoBuff: st.origAutoBuff,
      origMain: st.origMain,
      origMainLock: st.origMainLock,
      origRot: st.origRot,
      savedAuraOff: st.savedAuraOff || null,
      savedNmAura: st.savedNmAura || null,
      reflectSwitched: Boolean(st.reflectSwitched),
      savedAt: Date.now()
    }));
  } catch {}
}

function __vlmClearVaOrig() {
  try {
    if (typeof localStorage === "undefined" || !localStorage) return;
    localStorage.removeItem(__vlmVaOrigKey());
  } catch {}
}

function __vlmCommitSkillUi() {
  try {
    if (typeof l !== "undefined" && l) l.dirty = true;
    if (typeof D0 === "function") D0();
    if (typeof Zn === "function") Zn();
    if (typeof $ === "function") $();
  } catch {}
}

function __vlmFindBestHighTierSkill() {
  try {
    const P = (typeof l !== "undefined" && l && l.P) ? l.P : null;
    const sk = (typeof o !== "undefined" && o && o.sk) ? o.sk : {};
    const pref = [1078, 1079, 1066, 1067, 1061, 1062, 365, 368, 353, 355, 328, 380];
    const activeIds = (P && Array.isArray(P.actives)) ? new Set(P.actives.filter((a) => a && a.id != null).map((a) => Number(a.id))) : null;
    for (const id of pref) {
      if ((sk[id] | 0) > 0 && (!activeIds || activeIds.has(id))) return id;
    }
    if (P && Array.isArray(P.actives)) {
      const high = P.actives
        .filter((a) => {
          if (!a || a.id == null || a.id === "basic") return false;
          const m = (typeof T !== "undefined" && T) ? T[a.id] : null;
          return Number((m && m.req) || a.req || 0) >= 80;
        })
        .sort((a, b) => (Number(b.dps) || 0) - (Number(a.dps) || 0));
      if (high.length) return Number(high[0].id);
    }
    return 0;
  } catch {
    return 0;
  }
}

function __vlmIsLowReflectSkillId(id) {
  if (id === "basic") return true;
  const n = Number(id);
  if (!Number.isFinite(n) || n <= 0) return false;
  if (n === 153 || n === 155 || n === 158 || n === 164 || n === 63) return true;
  const meta = (typeof T !== "undefined" && T) ? T[n] : null;
  const req = Number((meta && meta.req) || 0) || 0;
  return req > 0 && req <= 35;
}

function __vlmRestoreVuotAiState(unlockBasicFallback) {
  try {
    window.__VLM_VA_BLOCK_COMPANION__ = false;
    if (typeof o === "undefined" || !o) return false;
    if ((typeof localRewardBusy !== "undefined" && localRewardBusy) ||
        (typeof localRewardPending === "function" && localRewardPending()) ||
        (window.localGameStorage && (window.localGameStorage.frozen || window.localGameStorage.pending > 0))) return false;
    const jr = window.__VLM_VA_JUST_RESTORED__;
    const memSt = (typeof l !== "undefined" && l && l.__vlmVaState) ? l.__vlmVaState : null;
    const st = memSt || __vlmReadVaOrig();
    if (st) {
      let changed = false;
      if (st.origPotHp !== undefined) o.potHp = st.origPotHp;
      if (st.origPotOff !== undefined) o.potOff = st.origPotOff;
      if (st.origPotBuy !== undefined) o.potBuy = st.origPotBuy;
      if (st.origAutoBuff !== undefined) o.autoBuff = st.origAutoBuff;
      if (o.auraOff && st.savedAuraOff) {
        for (const k of Object.keys(st.savedAuraOff)) o.auraOff[k] = st.savedAuraOff[k];
        changed = true;
      }
      if (o.auraOff && st.savedNmAura) {
        for (const k of Object.keys(st.savedNmAura)) o.auraOff[k] = st.savedNmAura[k];
        changed = true;
      }
      if (st.reflectSwitched) {
        let restoreMain = st.origMain;
        let restoreLock = st.origMainLock;
        if (__vlmIsLowReflectSkillId(restoreMain)) {
          const bh = __vlmFindBestHighTierSkill();
          if (bh > 0) { restoreMain = bh; restoreLock = false; }
        }
        o.main = restoreMain;
        o.mainLock = restoreLock;
        o.rot = st.origRot;
        window.__VLM_VA_JUST_RESTORED__ = {
          until: Date.now() + 15000,
          main: restoreMain,
          mainLock: restoreLock,
          rot: st.origRot
        };
        changed = true;
      }
      if (typeof __vlmClearOwnMoveTarget === "function") __vlmClearOwnMoveTarget();
      if (typeof l !== "undefined" && l) {
        l.__vlmVaState = null;
        l.__vlmVaReflectInfo = null;
      }
      __vlmClearVaOrig();
      if (changed) __vlmCommitSkillUi();
      return changed;
    }
    if (jr && Date.now() < jr.until && jr.main != null && o.main !== jr.main && __vlmIsLowReflectSkillId(o.main)) {
      o.main = jr.main;
      o.mainLock = jr.mainLock;
      o.rot = jr.rot;
      __vlmCommitSkillUi();
      return true;
    }
    if (jr && Date.now() >= jr.until) {
      window.__VLM_VA_JUST_RESTORED__ = null;
    }
    if (unlockBasicFallback) {
      let healed = false;
      if (o.mainLock === true && o.main === "basic") {
        o.mainLock = false;
        healed = true;
      }
      const curId = o.main === "basic" ? "basic" : Number(o.main);
      const isFallbackMain = curId === "basic" || (o.mainLock === true && __vlmIsLowReflectSkillId(curId)) || ((curId === 153 || curId === 155 || curId === 63) && o.mainLock !== true && ((o.sk && (o.sk[curId] | 0) <= 2) || false));
      if (isFallbackMain) {
        const bestHigh = __vlmFindBestHighTierSkill();
        if (bestHigh > 0 && curId !== bestHigh) {
          o.main = bestHigh;
          o.mainLock = false;
          healed = true;
        }
      }
      if ((o.fac === "wudu" || o.fac === 3) && o.sk && (o.sk[69] | 0) > 0 && o.auraOff && o.auraOff[69] === true) {
        o.auraOff[69] = false;
        healed = true;
      }
      if (healed) {
        __vlmCommitSkillUi();
        return true;
      }
    }
    return false;
  } catch {
    return false;
  }
}

function __vlmVuotAiCombatStep(dt) {
  try {
    if (typeof o === "undefined" || !o || typeof l === "undefined" || !l) return;
    if ((typeof localRewardBusy !== "undefined" && localRewardBusy) ||
        (typeof localRewardPending === "function" && localRewardPending()) ||
        (window.localGameStorage && (window.localGameStorage.frozen || window.localGameStorage.pending > 0))) return;
    const cfg = window.__VLM_VUOT_AI_CFG__ || {};
    const autoAntiReflect = cfg.autoAntiReflect !== false;
    const followLeader = cfg.followLeader !== false;
    const targetPotHp = Math.max(50, Math.min(95, Number(cfg.potHpPct) || 95));
    const meta = __vlmVuotAiMeta();
    let st = l.__vlmVaState || null;

    if (!meta.inVa) {
      __vlmRestoreVuotAiState(false);
      return;
    }

    if (!st) {
      const saved = __vlmReadVaOrig();
      st = saved ? {
        origPotHp: saved.origPotHp !== undefined ? saved.origPotHp : o.potHp,
        origPotOff: saved.origPotOff !== undefined ? saved.origPotOff : o.potOff,
        origPotBuy: saved.origPotBuy !== undefined ? saved.origPotBuy : o.potBuy,
        origAutoBuff: saved.origAutoBuff !== undefined ? saved.origAutoBuff : o.autoBuff,
        savedAuraOff: saved.savedAuraOff || null,
        savedNmAura: saved.savedNmAura || null,
        reflectSwitched: Boolean(saved.reflectSwitched),
        origMain: saved.origMain !== undefined ? saved.origMain : o.main,
        origMainLock: saved.origMainLock !== undefined ? saved.origMainLock : o.mainLock,
        origRot: saved.origRot !== undefined ? saved.origRot : o.rot,
        pickedReflect: null,
        bestSingleReflect: null,
        vaHold: false,
        vaHoldSince: 0,
        vaHoldNoRetryUntil: 0,
        moveStartedAt: 0,
        moveCooldownUntil: 0,
        lastSeenHitT: 0,
        lastSkillUiAt: 0,
        lastPulseAt: 0
      } : {
        origPotHp: o.potHp,
        origPotOff: o.potOff,
        origPotBuy: o.potBuy,
        origAutoBuff: o.autoBuff,
        savedAuraOff: null,
        savedNmAura: null,
        reflectSwitched: false,
        origMain: o.main,
        origMainLock: o.mainLock,
        origRot: o.rot,
        pickedReflect: null,
        bestSingleReflect: null,
        vaHold: false,
        vaHoldSince: 0,
        vaHoldNoRetryUntil: 0,
        moveStartedAt: 0,
        moveCooldownUntil: 0,
        lastSeenHitT: 0,
        lastSkillUiAt: 0,
        lastPulseAt: 0
      };
      if (!saved) __vlmWriteVaOrig(st);
      l.__vlmVaState = st;
    }

    // 1. Bắt buộc bơm máu Cửu Chuyển & tự buff trong Vượt Ải (game X9() giới hạn potHp <= 95%)
    o.potOff = false;
    o.potBuy = true;
    o.autoBuff = true;
    if ((Number(o.potHp) || 0) < targetPotHp) {
      o.potHp = Math.max(Number(st.origPotHp) || 0, targetPotHp);
    }

    // 2. Tự đổi aura Nga Mi (nếu chưa học [712] Bế Nguyệt Phất Trần)
    const isEmei = o.fac === 4 || o.fac === "emei" || o.fac === "nm";
    const has712 = Boolean(o.sk && (o.sk[712] | 0) > 0);
    if (isEmei && !has712 && o.sk) {
      const wantStun = meta.mode === "stun" || meta.stage === 10;
      const wantId = wantStun ? 282 : 332;
      const otherId = wantStun ? 332 : 282;
      if ((o.sk[wantId] | 0) > 0) {
        o.auraOff = o.auraOff || {};
        if (!st.savedNmAura) {
          st.savedNmAura = { 282: Boolean(o.auraOff[282]), 332: Boolean(o.auraOff[332]) };
          __vlmWriteVaOrig(st);
        }
        if (o.auraOff[wantId] || ((o.sk[otherId] | 0) > 0 && !o.auraOff[otherId])) {
          o.auraOff[wantId] = false;
          if ((o.sk[otherId] | 0) > 0) o.auraOff[otherId] = true;
          l.dirty = true;
        }
      }
    }

    const hpMax = Math.max(1, Number((l.P && (l.P.life || l.P.lifeMax)) || l.maxLife || l.hpMax || o.maxLife || 1));
    const hpNow = Number(l.life != null ? l.life : (l.hp != null ? l.hp : hpMax));
    const hpRatio = hpNow / hpMax;
    const isReflect = meta.mode === "reflect" || meta.stage === 27;
    const isPreReflect = Boolean(
      meta.stage === 26 && meta.room && Number(meta.room.stageMaxHp) > 0 &&
      (Number(meta.room.stageHp) / Number(meta.room.stageMaxHp)) <= 0.35
    );

    // 3. Theo Đội trưởng: Tách riêng Đánh Gần (áp sát tự do, KHÔNG kéo lùi) vs Đánh Xa (hình quạt có timeout)
    const nowMsAll = Date.now();
    if (typeof Y !== "undefined" && Y && Y.__vlmAutoTarget && Y.target && !st.vaHold) {
      if (st.moveStartedAt > 0 && nowMsAll - st.moveStartedAt >= 1200) {
        if (typeof __vlmClearOwnMoveTarget === "function") __vlmClearOwnMoveTarget();
        st.moveStartedAt = 0;
        st.moveCooldownUntil = nowMsAll + 1200;
      }
    }
    if (followLeader && !st.vaHold && typeof v !== "undefined" && v && !(l.deadT > 0) && !(l.stunT > 0)) {
      const userMoving = (typeof Y !== "undefined" && Y && Y.active && Y.moved) ||
        (typeof T1 !== "undefined" && T1 && T1.v && (T1.v[0] || T1.v[1]));
      const isRoomLeader = Boolean(meta.room && meta.room.leader);
      if (!userMoving && !isRoomLeader && meta.room && Array.isArray(meta.room.members) &&
          typeof vuotAi !== "undefined" && vuotAi && typeof vuotAi.mates === "function") {
        const leaderMember = meta.room.members.find((m) => m && m.leader);
        const leaderName = leaderMember ? String(leaderMember.name || "").trim() : "";
        if (leaderName) {
          const matesList = vuotAi.mates() || [];
          const leaderMate = matesList.find((mt) => {
            if (!mt || mt.dead || !Number.isFinite(mt.x) || !Number.isFinite(mt.y)) return false;
            const mn = String(mt.n || "");
            return mn.split(" · ")[0] === leaderName || mn.startsWith(leaderName + " ·");
          });
          if (leaderMate) {
            const curSkill = (l.P && l.P.main) || null;
            const skillReach = Number(curSkill && curSkill.rad) || 90;
            const isMelee = Boolean((curSkill && curSkill.melee) || skillReach <= 140);
            const enemies = Array.isArray(l.enemies) ? l.enemies.filter((e) => e && !e.dead && Number.isFinite(e.x) && Number.isFinite(e.y)) : [];
            let nearestEnemy = null;
            let nearestEnemyDist = Infinity;
            for (const e of enemies) {
              const de = Math.hypot(e.x - v.x, e.y - v.y);
              if (de < nearestEnemyDist) { nearestEnemyDist = de; nearestEnemy = e; }
            }
            const distToLeader = Math.hypot(leaderMate.x - v.x, leaderMate.y - v.y);
            const ownActive = Boolean(typeof Y !== "undefined" && Y && Y.__vlmAutoTarget && Y.target);

            if (isMelee) {
              // Đánh gần (VĐ NKHN rad=90, v.v.): tuyệt đối KHÔNG kéo lùi ra sau Đội trưởng!
              if (enemies.length > 0 && (distToLeader <= 260 || nearestEnemyDist <= 140)) {
                if (typeof __vlmClearOwnMoveTarget === "function") __vlmClearOwnMoveTarget();
              } else if (ownActive && (distToLeader <= 160 || nearestEnemyDist <= 130)) {
                if (typeof __vlmClearOwnMoveTarget === "function") __vlmClearOwnMoveTarget();
                st.moveCooldownUntil = nowMsAll + 800;
              } else if ((distToLeader > 260 || (enemies.length === 0 && distToLeader > 110)) &&
                         nowMsAll >= (st.moveCooldownUntil || 0)) {
                let gx = leaderMate.x;
                let gy = leaderMate.y;
                if (typeof X0 === "function") {
                  const cl = X0(gx, gy);
                  if (cl && Number.isFinite(cl[0]) && Number.isFinite(cl[1])) { gx = cl[0]; gy = cl[1]; }
                }
                if (typeof wt !== "function" || wt(gx, gy)) {
                  if (!ownActive) st.moveStartedAt = nowMsAll;
                  if (typeof __vlmSetAuthMoveTarget === "function") __vlmSetAuthMoveTarget(gx, gy);
                }
              }
            } else {
              // Đánh xa (VĐ Khí / 155 / NĐ / NM): hình quạt 72px quanh Đội trưởng, luôn nằm trong tầm bắn
              const nonLeaders = meta.room.members
                .filter((m) => m && !m.leader && m.name)
                .map((m) => String(m.name).trim())
                .sort();
              const myName = String(o.name || "").trim();
              let myIdx = nonLeaders.indexOf(myName);
              if (myIdx < 0) {
                let h = 0;
                for (let i = 0; i < myName.length; i++) h = (h * 31 + myName.charCodeAt(i)) | 0;
                myIdx = Math.abs(h) % 5;
              }
              const fanAngles = [-1.13, -0.56, 0, 0.56, 1.13];
              const angle = fanAngles[myIdx % fanAngles.length];
              let ux = 0, uy = 1;
              if (enemies.length > 0) {
                let sx = 0, sy = 0;
                for (const e of enemies) { sx += e.x; sy += e.y; }
                const mx = sx / enemies.length, my = sy / enemies.length;
                const dx = leaderMate.x - mx, dy = leaderMate.y - my;
                const dLen = Math.hypot(dx, dy) || 1;
                ux = dx / dLen;
                uy = dy / dLen;
              }
              const rx = ux * Math.cos(angle) - uy * Math.sin(angle);
              const ry = ux * Math.sin(angle) + uy * Math.cos(angle);
              const radius = 72;
              let gx = leaderMate.x + rx * radius;
              let gy = leaderMate.y + ry * radius;
              if (nearestEnemy) {
                const maxSafeDist = Math.max(120, skillReach - 45);
                const dGoalE = Math.hypot(gx - nearestEnemy.x, gy - nearestEnemy.y);
                if (dGoalE > maxSafeDist) {
                  const k = maxSafeDist / dGoalE;
                  gx = nearestEnemy.x + (gx - nearestEnemy.x) * k;
                  gy = nearestEnemy.y + (gy - nearestEnemy.y) * k;
                }
              }
              if (typeof X0 === "function") {
                const clamped = X0(gx, gy);
                if (clamped && Number.isFinite(clamped[0]) && Number.isFinite(clamped[1])) {
                  gx = clamped[0];
                  gy = clamped[1];
                }
              }
              if (typeof wt === "function" && !wt(gx, gy)) {
                gx = leaderMate.x;
                gy = leaderMate.y;
              }
              const distHero = Math.hypot(gx - v.x, gy - v.y);
              if (ownActive && (distHero <= 35 || nowMsAll - (st.moveStartedAt || 0) >= 1000)) {
                if (typeof __vlmClearOwnMoveTarget === "function") __vlmClearOwnMoveTarget();
                st.moveCooldownUntil = nowMsAll + 1200;
              } else if (distHero > 95 && nowMsAll >= (st.moveCooldownUntil || 0)) {
                if (!ownActive) st.moveStartedAt = nowMsAll;
                if (typeof __vlmSetAuthMoveTarget === "function") __vlmSetAuthMoveTarget(gx, gy);
              }
            }
          }
        }
      }
    }

    // 4. Chống phản dame Ải 27 (khóa Đồng hành, ưu tiên hút máu hòa vốn 3x [158], VĐ Khí linh hoạt [164]<=>[153], chống kẹt origMain)
    if (autoAntiReflect && (isReflect || isPreReflect)) {
      window.__VLM_VA_BLOCK_COMPANION__ = true;
      if (l.petPos && (Number(l.petPos.t) || 0) < 0.8) {
        l.petPos.t = 0.8;
      }

      const ynKeys = (typeof Yn !== "undefined" && Yn) ? Object.keys(Yn) : ["69"];
      for (const k of ynKeys) {
        if (o.sk && (o.sk[k] | 0) > 0) {
          o.auraOff = o.auraOff || {};
          if (!o.auraOff[k]) {
            if (!st.savedAuraOff) st.savedAuraOff = {};
            if (st.savedAuraOff[k] === undefined) {
              st.savedAuraOff[k] = false;
              __vlmWriteVaOrig(st);
            }
            o.auraOff[k] = true;
            l.dirty = true;
          }
        }
      }

      if (!st.reflectSwitched) {
        const curMainRaw = o.main === "basic" ? "basic" : Number(o.main);
        const isReflectFb = __vlmIsLowReflectSkillId(curMainRaw);
        const bestHigh = isReflectFb ? __vlmFindBestHighTierSkill() : 0;
        st.origMain = bestHigh > 0 ? bestHigh : o.main;
        st.origMainLock = bestHigh > 0 ? false : o.mainLock;
        st.origRot = o.rot;
        st.reflectPlan = __vlmPickReflectPlan();
        st.bestSingleReflect = st.reflectPlan.safe;
        st.pickedReflect = st.reflectPlan.safe;
        st.reflectSwitched = true;
        __vlmWriteVaOrig(st);
      } else if (!st.bestSingleReflect || !st.reflectPlan) {
        st.reflectPlan = __vlmPickReflectPlan();
        st.bestSingleReflect = st.reflectPlan.safe;
        st.pickedReflect = st.reflectPlan.safe;
      }

      const plan = st.reflectPlan || { safe: st.bestSingleReflect, burstLeech: null, burstCappedAoe: null, best1x: null, best3x: null, best150: null };
      const bestCand = plan.safe || { id: "basic", name: "Đánh thường", tier: "basic", estTargets: 1, hasLeech: Boolean(l.P && Number(l.P.leech) >= 3), leechRatio: 0, isSafe1x: true };
      const bestClean1x = Boolean(bestCand.isSafe1x && (Number(bestCand.estTargets) || 1) === 1);
      const vaSkillMode = String((window.__VLM_VUOT_AI_CFG__ && window.__VLM_VUOT_AI_CFG__.reflectSkillMode) || "auto");

      let chosen = bestCand;
      if (vaSkillMode === "1x") {
        chosen = plan.best1x || bestCand;
      } else if (vaSkillMode === "3x") {
        chosen = plan.best3x || plan.best1x || bestCand;
      } else if (vaSkillMode === "150x") {
        chosen = plan.best150 || plan.best3x || plan.best1x || bestCand;
      } else if (plan.burstLeech && (!isReflect || hpRatio >= 0.50 || (st.pickedReflect && st.pickedReflect.id === plan.burstLeech.id && hpRatio >= 0.45))) {
        chosen = plan.burstLeech;
      } else if (isReflect && plan.burstCappedAoe) {
        const wasBurst = Boolean(st.pickedReflect && st.pickedReflect.id === plan.burstCappedAoe.id);
        const nearCnt = __vlmCountEnemiesNearTarget(plan.burstCappedAoe.spotRadius || 96);
        const potBusy = Boolean(l.potCd && l.potCd.life > 0.05);
        if (nearCnt <= 6 && !potBusy && (hpRatio >= 0.90 || (wasBurst && hpRatio >= 0.85))) {
          chosen = plan.burstCappedAoe;
        }
      } else if (isReflect && hpRatio < 0.30 && !bestClean1x) {
        chosen = { id: "basic", name: "Đánh thường", tier: "basic", estTargets: 1, isPoison: false, hasLeech: Boolean(l.P && Number(l.P.leech) >= 3), leechRatio: 0, isSafe1x: true };
      }

      st.pickedReflect = chosen;
      __vlmApplyMainSkill(chosen.id, st);

      if (isReflect) {
        const picked = st.pickedReflect || bestCand;
        const fullLeechSustain = Boolean(Number(picked.leechRatio) >= 0.85);
        const singleClean = Boolean(picked.isSafe1x && (Number(picked.estTargets) || 1) === 1);
        const isControlledSpot3x = Boolean(plan.burstCappedAoe && picked.id === plan.burstCappedAoe.id);
        const holdBelow = fullLeechSustain ? 0.20 : (singleClean ? (picked.hasLeech ? 0.28 : 0.32) : 0.38);
        const releaseAt = fullLeechSustain ? 0.32 : (singleClean ? 0.45 : 0.52);
        const potWaiting = Boolean(
          !fullLeechSustain &&
          l.potCd && l.potCd.life > 0.05 && hpRatio < 0.32 && !picked.hasLeech &&
          (!st.vaHoldSince || nowMsAll - st.vaHoldSince < 600)
        );

        if (st.vaHold) {
          if (hpRatio >= releaseAt || (st.vaHoldSince && nowMsAll - st.vaHoldSince >= 1500)) {
            st.vaHold = false;
            st.vaHoldSince = 0;
            st.vaHoldNoRetryUntil = nowMsAll + 2500;
            if (typeof __vlmClearOwnMoveTarget === "function") __vlmClearOwnMoveTarget();
          }
        } else if (hpRatio < holdBelow && nowMsAll >= (st.vaHoldNoRetryUntil || 0)) {
          st.vaHold = true;
          st.vaHoldSince = nowMsAll;
          st.moveStartedAt = nowMsAll;
        }

        if (st.vaHold || potWaiting) {
          if (st.vaHold && !st.vaHoldSince) st.vaHoldSince = nowMsAll;
          l.atkT = Math.max(Number(l.atkT) || 0, 0.20);
          if (st.vaHold && nowMsAll - (st.vaHoldSince || nowMsAll) < 700 &&
              typeof v !== "undefined" && v && !(l.deadT > 0) && Array.isArray(l.enemies)) {
            const near = l.enemies.filter((e) => e && !e.dead && Number.isFinite(e.x) && Number.isFinite(e.y) && Math.hypot(e.x - v.x, e.y - v.y) < 115);
            if (near.length > 0 && typeof __vlmSetAuthMoveTarget === "function") {
              let sx = 0, sy = 0;
              for (const e of near) { sx += e.x; sy += e.y; }
              const dx = v.x - sx / near.length, dy = v.y - sy / near.length;
              const dLen = Math.hypot(dx, dy) || 1;
              let kx = v.x + (dx / dLen) * 110, ky = v.y + (dy / dLen) * 110;
              if (typeof X0 === "function") {
                const cl = X0(kx, ky);
                if (cl && Number.isFinite(cl[0]) && Number.isFinite(cl[1])) { kx = cl[0]; ky = cl[1]; }
              }
              if (typeof wt !== "function" || wt(kx, ky)) __vlmSetAuthMoveTarget(kx, ky);
            }
          } else if (st.vaHold && nowMsAll - (st.vaHoldSince || nowMsAll) >= 700) {
            if (typeof __vlmClearOwnMoveTarget === "function") __vlmClearOwnMoveTarget();
          }
        } else {
          // Chỉ giãn nhịp NGAY SAU KHI thực sự xuất chiêu (l.tgtHitT tăng), KHÔNG bóp l.atkT khi đang chạy áp sát (l.moveTo != null)
          const hitT = Number(l.tgtHitT) || 0;
          if (hitT > (st.lastSeenHitT || 0)) {
            st.lastSeenHitT = hitT;
            if (!l.moveTo) {
              const gapMs = fullLeechSustain
                ? 0
                : (isControlledSpot3x
                  ? 360
                  : (singleClean
                    ? (hpRatio >= 0.60 ? 0 : (picked.hasLeech ? 160 : 200))
                    : Math.min(460, Math.max(360, (Number(picked.estTargets) || 2) * 130))));
              if (gapMs > 0) {
                l.atkT = Math.max(Number(l.atkT) || 0, gapMs / 1000);
              }
            }
          }
        }
        l.__vlmVaReflectInfo = {
          id: picked.id,
          name: String(picked.name || picked.id),
          tier: String(picked.tier || "basic"),
          holding: Boolean(st.vaHold)
        };
      } else {
        l.__vlmVaReflectInfo = {
          id: chosen.id,
          name: String(chosen.name || chosen.id),
          tier: String(chosen.tier || "basic"),
          holding: false
        };
      }
    } else if (meta.stage > 0 && meta.stage !== 27 && meta.mode !== "reflect" && !isPreReflect) {
      window.__VLM_VA_BLOCK_COMPANION__ = false;
      st.vaHold = false;
      st.vaHoldSince = 0;
      st.pickedReflect = null;
      st.reflectPlan = null;
      l.__vlmVaReflectInfo = null;
      if (o.auraOff && st.savedAuraOff) {
        for (const k of Object.keys(st.savedAuraOff)) o.auraOff[k] = st.savedAuraOff[k];
        st.savedAuraOff = null;
        __vlmWriteVaOrig(st);
        __vlmCommitSkillUi();
      }
      if (st.reflectSwitched) {
        o.main = st.origMain;
        o.mainLock = st.origMainLock;
        o.rot = st.origRot;
        st.reflectSwitched = false;
        __vlmWriteVaOrig(st);
        __vlmCommitSkillUi();
      }
    }
  } catch {}
}

window.__VLM_DAILY_REPORT__ = {
  _cache: null,
  _cacheAt: 0,
  _cacheKey: "",
  _busy: null,
  _fetchHistoryToday: async function (slot, kind, vnStartMs, vnEndMs) {
    const fn = typeof localTradeApi === "function" ? localTradeApi : null;
    if (!fn) return [];
    const out = [];
    let before = null;
    for (let page = 0; page < 8; page++) {
      const qs = new URLSearchParams({ slot: String(slot), kind: String(kind) });
      if (before !== null && before !== undefined && String(before) !== "") qs.set("before", String(before));
      let data = null;
      try { data = await fn("/api/trading/history?" + qs.toString()); } catch { break; }
      const entries = data && Array.isArray(data.entries) ? data.entries : [];
      if (!entries.length) break;
      let hitOld = false;
      for (const e of entries) {
        const ts = Number(e && e.createdAt) || 0;
        if (ts >= vnStartMs && ts < vnEndMs) out.push(e);
        else if (ts > 0 && ts < vnStartMs) hitOld = true;
      }
      if (hitOld || data.nextBefore === null || data.nextBefore === undefined || data.nextBefore === before) break;
      before = data.nextBefore;
    }
    return out;
  },
  _wbSlotFromMs: function (tsMs) {
    const h = new Date(Number(tsMs) + 7 * 3600000).getUTCHours();
    if (h >= 11 && h <= 15) return "12h";
    if (h === 19 || h === 20) return "20h";
    if (h >= 21 || h <= 1) return "22h";
    return h + "h";
  },
  fetch: async function (force) {
    const hasAuth = Boolean(window.localGameAuth && window.localGameStorage && typeof o !== "undefined" && o && o.characterId);
    const slot = typeof m0 === "number" ? m0 : (window.localGameSlot | 0);
    const cid = String((typeof o !== "undefined" && o && (o.characterId || o.name)) || "default");
    const vnDate = new Date(Date.now() + 7 * 3600000).toISOString().slice(0, 10);
    const vnStartMs = Date.parse(vnDate + "T00:00:00+07:00");
    const vnEndMs = vnStartMs + 86400000;
    const key = cid + ":" + vnDate;
    if (!force && this._cache && this._cacheKey === key && (Date.now() - this._cacheAt) < 60000) {
      return this._cache;
    }
    if (this._busy && this._cacheKey === key && !force) return this._busy;
    this._cacheKey = key;
    const self = this;
    const work = (async () => {
      const spentMap = Object.create(null);
      const earnedMap = Object.create(null);
      let spentTotal = 0;
      let earnedTotal = 0;
      const shardMap = Object.create(null);
      const addShard = (name, count, note) => {
        const cleanName = String(name || "").trim();
        if (!cleanName) return;
        const cleanNote = String(note || "Khác").trim();
        const cnt = Math.max(1, Math.floor(Number(count) || 1));
        const sk = cleanName + "||" + cleanNote;
        if (!shardMap[sk]) shardMap[sk] = { name: cleanName, count: 0, note: cleanNote };
        shardMap[sk].count += cnt;
      };
      const wbMap = Object.create(null);
      const putWb = (slotLbl, rank, damage, source, at) => {
        if (!slotLbl) return;
        const prev = wbMap[slotLbl];
        const rNum = Math.max(0, Math.floor(Number(rank) || 0));
        const dNum = Math.max(0, Math.floor(Number(damage) || 0));
        if (!prev || (rNum > 0 && (!prev.rank || prev.rank <= 0)) || (rNum > 0 && rNum === prev.rank && dNum > prev.damage)) {
          wbMap[slotLbl] = { rank: rNum, damage: dNum, source: String(source || ""), at: Number(at) || Date.now() };
        }
      };

      try {
        const rawLocalShards = localStorage.getItem("vlm_daily_shards_v1_" + cid);
        if (rawLocalShards) {
          const parsedShards = JSON.parse(rawLocalShards);
          if (parsedShards && parsedShards.day === vnDate && Array.isArray(parsedShards.items)) {
            for (const it of parsedShards.items) {
              if (it && it.name) addShard(it.name, it.count || 1, it.note || "Rơi Tháp");
            }
          }
        }
      } catch {}

      try {
        const rawWb = localStorage.getItem("vlm_daily_wb_v1_" + cid);
        if (rawWb) {
          const parsedWb = JSON.parse(rawWb);
          if (parsedWb && parsedWb.day === vnDate && parsedWb.slots && typeof parsedWb.slots === "object") {
            for (const k of Object.keys(parsedWb.slots)) {
              const v = parsedWb.slots[k];
              if (v && Number(v.rank) > 0) putWb(k, v.rank, v.damage, v.source || "live", v.at);
            }
          }
        }
      } catch {}

      let kimEntries = [];
      let mailEntries = [];
      let teStatus = null;
      let wbStatus = null;
      let vaState = null;
      if (hasAuth) {
        const results = await Promise.allSettled([
          self._fetchHistoryToday(slot, "kim", vnStartMs, vnEndMs),
          self._fetchHistoryToday(slot, "mail", vnStartMs, vnEndMs),
          (typeof towerEase !== "undefined" && towerEase && typeof towerEase.load === "function")
            ? towerEase.load(Boolean(force))
            : Promise.resolve(null),
          (typeof localTradeApi === "function")
            ? localTradeApi("/api/world-boss/native/status?" + new URLSearchParams({ slot: String(slot), characterId: String(o.characterId) }))
            : Promise.resolve(null),
          (typeof localTradeApi === "function")
            ? localTradeApi("/api/vuot-ai/state?" + new URLSearchParams({ slot: String(slot) }))
            : Promise.resolve(null)
        ]);
        if (results[0].status === "fulfilled" && Array.isArray(results[0].value)) kimEntries = results[0].value;
        if (results[1].status === "fulfilled" && Array.isArray(results[1].value)) mailEntries = results[1].value;
        if (results[2].status === "fulfilled") teStatus = results[2].value;
        if (results[3].status === "fulfilled") wbStatus = results[3].value;
        if (results[4].status === "fulfilled") vaState = results[4].value;
      }

      for (const e of kimEntries) {
        const delta = Number(e && e.delta) || 0;
        if (!delta) continue;
        const src = String((e && e.source) || "Khác").trim() || "Khác";
        if (delta < 0) {
          const amt = Math.abs(delta);
          spentTotal += amt;
          spentMap[src] = (spentMap[src] || 0) + amt;
        } else {
          earnedTotal += delta;
          earnedMap[src] = (earnedMap[src] || 0) + delta;
        }
      }

      for (const m of mailEntries) {
        if (!m || (m.direction && m.direction !== "received")) continue;
        const fromName = String(m.fromName || "").trim();
        const note = String(m.note || "").trim();
        const metaTxt = fromName + " " + note;
        const items = Array.isArray(m.items) ? m.items : [];
        let shardNote = "Thư từ " + (fromName || "Người chơi");
        if (/boss\s*(thế giới|hoàng kim|tg|hk)/i.test(metaTxt)) shardNote = "Thư Boss HK";
        else if (/tháp|thông thiên/i.test(metaTxt)) shardNote = "Thư Tháp";
        else if (/hệ thống|sự kiện|event|vượt ải|hái quả|giáng sinh|gm|chợ|thưởng/i.test(metaTxt)) shardNote = "Thư " + (fromName || "Hệ thống");
        for (const it of items) {
          if (!it) continue;
          const iName = String(it.name || "").trim();
          const isShard = it.kind === "shard" || /^Mảnh\s+/i.test(iName);
          if (isShard && iName) {
            const qty = Math.max(1, Math.floor(Number(it.count || it.qty || it.amount || 1) || 1));
            addShard(iName, qty, shardNote);
          }
        }
        if (/boss\s*(thế giới|hoàng kim|tg|hk)|săn boss/i.test(metaTxt)) {
          const rm = metaTxt.match(/(?:hạng|top)\s*#?\s*(\d+)/i);
          const rankVal = rm ? Math.max(0, Number(rm[1]) || 0) : 0;
          const slotLbl = self._wbSlotFromMs(Number(m.createdAt) || Date.now());
          putWb(slotLbl, rankVal, 0, "mail", m.createdAt);
        }
      }

      if (wbStatus && wbStatus.me && Number.isSafeInteger(wbStatus.me.rank) && wbStatus.me.rank > 0) {
        const bStart = Number((wbStatus.boss && wbStatus.boss.startsAt) || (wbStatus.schedule && wbStatus.schedule.startsAt)) || 0;
        if (bStart >= vnStartMs && bStart < vnEndMs) {
          const slotLbl = self._wbSlotFromMs(bStart);
          putWb(slotLbl, wbStatus.me.rank, wbStatus.me.damage || 0, "live", bStart);
          try {
            localStorage.setItem("vlm_daily_wb_v1_" + cid, JSON.stringify({ day: vnDate, slots: wbMap }));
          } catch {}
        }
      }

      const best = Math.max(0, Number((typeof o !== "undefined" && o && o.stat && o.stat.towerBest) || (typeof Q === "function" && Q()?.stat?.towerBest) || 0) || 0);
      let towerToday = 0;
      let towerLimit = 500;
      if (teStatus && Number.isSafeInteger(teStatus.paidToday) && Number.isSafeInteger(teStatus.paidLimit)) {
        if (typeof window.__VLM_SAVE_TOWER_PAID__ === "function") {
          window.__VLM_SAVE_TOWER_PAID__(teStatus.paidToday, teStatus.paidLimit, best);
        }
        towerToday = Math.max(0, teStatus.paidToday);
        towerLimit = teStatus.paidLimit > 0 ? teStatus.paidLimit : 500;
      } else if (window.__VLM_TOWER_PAID__ && window.__VLM_TOWER_PAID__.day === vnDate && window.__VLM_TOWER_PAID__.cid === cid) {
        const tp = window.__VLM_TOWER_PAID__;
        const anchor = (tp.capBest > 0 ? tp.capBest : (tp.baseBest > 0 ? tp.baseBest : best));
        towerToday = Math.max(0, (Number(tp.paidToday) || 0) + Math.max(0, best - anchor));
        towerLimit = Number(tp.paidLimit) > 0 ? Number(tp.paidLimit) : 500;
      }

      const spentItems = Object.keys(spentMap).map((k) => ({ source: k, amount: spentMap[k] })).sort((a, b) => b.amount - a.amount);
      const earnedItems = Object.keys(earnedMap).map((k) => ({ source: k, amount: earnedMap[k] })).sort((a, b) => b.amount - a.amount);
      const shardItems = Object.keys(shardMap).map((k) => shardMap[k]).sort((a, b) => b.count - a.count || a.name.localeCompare(b.name));
      const shardTotal = shardItems.reduce((s, it) => s + (Number(it.count) || 0), 0);
      const vaRunsObj = (vaState && vaState.runs)
        ? {
            free: Math.max(0, Number(vaState.runs.free) || 0),
            freeLimit: Math.max(0, Number(vaState.runs.freeLimit ?? 2) || 2),
            paid: Math.max(0, Number(vaState.runs.paid) || 0),
            paidLimit: Math.max(0, Number(vaState.runs.paidLimit ?? 2) || 2),
            paidKim: Math.max(0, Number(vaState.runs.paidKim ?? 100) || 100),
            vnDate: vnDate
          }
        : (window.__VLM_VA_RUNS__ && window.__VLM_VA_RUNS__.vnDate === vnDate ? window.__VLM_VA_RUNS__ : null);
      if (vaRunsObj) window.__VLM_VA_RUNS__ = vaRunsObj;
      const out = {
        ok: true,
        vnDate: vnDate,
        charName: String((typeof o !== "undefined" && o && o.name) || ""),
        knbNow: Math.max(0, Number((typeof o !== "undefined" && o && o.knb) || 0) || 0),
        knbSpent: { total: spentTotal, items: spentItems },
        knbEarned: { total: earnedTotal, items: earnedItems },
        tower: { today: towerToday, limit: towerLimit, best: best },
        shards: { total: shardTotal, items: shardItems },
        worldBoss: wbMap,
        vaRuns: vaRunsObj,
        fetchedAt: Date.now()
      };
      self._cache = out;
      self._cacheAt = Date.now();
      return out;
    })();
    this._busy = work;
    try { return await work; } finally { if (self._busy === work) self._busy = null; }
  }
};

window.__VLM_SAVE_TOWER_PAID__ = function (paidToday, paidLimit, bestNow) {
  try {
    if (!Number.isSafeInteger(paidToday) || paidToday < 0) return null;
    const __lim = (Number.isSafeInteger(paidLimit) && paidLimit > 0) ? paidLimit : 0;
    const __day = new Date(Date.now() + 7 * 3600000).toISOString().slice(0, 10);
    const __cid = String((typeof o !== "undefined" && o && (o.characterId || o.name)) || "default");
    const __best = Math.max(0, Number(bestNow) || 0);
    const __prev = window.__VLM_TOWER_PAID__;
    const __same = Boolean(__prev && __prev.day === __day && __prev.cid === __cid);
    const __spent = Boolean(__lim > 0 && paidToday >= __lim);
    const __capBest = __spent ? ((__same && __prev.capBest > 0) ? Math.min(__prev.capBest, __best) : __best) : 0;
    const __rec = { cid: __cid, day: __day, paidToday: paidToday, paidLimit: __lim, baseBest: __best, capBest: __capBest, at: Date.now() };
    window.__VLM_TOWER_PAID__ = __rec;
    localStorage.setItem("vlm_tower_paid_v1_" + __cid, JSON.stringify(__rec));
    if (__spent) {
      const __capRec = { cid: __cid, count: __lim, day: __day, at: Date.now() };
      window.__VLM_TOWER_DAILY_CAPPED__ = __capRec;
      localStorage.setItem("vlm_tower_srv_cap_v1_" + __cid, JSON.stringify(__capRec));
    } else if (__lim > 0 && paidToday >= 0 && paidToday < __lim) {
      if (window.__VLM_TOWER_DAILY_CAPPED__ && (!window.__VLM_TOWER_DAILY_CAPPED__.cid || window.__VLM_TOWER_DAILY_CAPPED__.cid === __cid)) {
        window.__VLM_TOWER_DAILY_CAPPED__ = null;
      }
      try { localStorage.removeItem("vlm_tower_srv_cap_v1_" + __cid); } catch {}
    }
    return __rec;
  } catch { return null; }
};

window.__VLM_SYNC_TOWER_PAID__ = function (force) {
  try {
    if (window.__VLM_TOWER_PAID_BUSY__) return;
    if (!(window.localGameAuth && window.localGameStorage && typeof o !== "undefined" && o && o.characterId &&
          typeof towerEase !== "undefined" && towerEase && typeof towerEase.load === "function")) return;
    const __now = Date.now();
    const __day = new Date(__now + 7 * 3600000).toISOString().slice(0, 10);
    const __cid = String((typeof o !== "undefined" && o && (o.characterId || o.name)) || "default");
    const __inTower = Boolean(typeof l !== "undefined" && l && l.tower);
    const __best = Math.max(0, Number((o.stat && o.stat.towerBest) || (typeof Q === "function" && Q()?.stat?.towerBest) || 0) || 0);
    const __cur = window.__VLM_TOWER_PAID__;
    const __freshSame = Boolean(__cur && __cur.day === __day && __cur.cid === __cid);
    if (!force) {
      if (__now - (window.__VLM_TOWER_PAID_TRY_AT__ || 0) < 32000) return;
      if (__freshSame) {
        const __maxAge = __inTower ? 60000 : 180000;
        const __stepDelta = Math.abs(__best - (Number(__cur.baseBest) || 0));
        if ((__now - (Number(__cur.at) || 0) < __maxAge) && (!__inTower || __stepDelta < 5)) return;
      }
    }
    window.__VLM_TOWER_PAID_BUSY__ = true;
    window.__VLM_TOWER_PAID_TRY_AT__ = __now;
    Promise.resolve(towerEase.load(Boolean(force))).then(function (s) {
      if (s && Number.isSafeInteger(s.paidToday) && Number.isSafeInteger(s.paidLimit)) {
        const __bestAfter = Math.max(0, Number((typeof o !== "undefined" && o && o.stat && o.stat.towerBest) || (typeof Q === "function" && Q()?.stat?.towerBest) || 0) || 0);
        window.__VLM_SAVE_TOWER_PAID__(s.paidToday, s.paidLimit, __bestAfter);
      }
    }).catch(function () {}).finally(function () {
      window.__VLM_TOWER_PAID_BUSY__ = false;
    });
  } catch {}
};

window.__VLM_TOWER_EASE__ = {
  ready: function () {
    return Boolean(
      window.localGameAuth && window.localGameStorage &&
      typeof o !== "undefined" && o && o.characterId &&
      typeof towerEase !== "undefined" && towerEase && typeof towerEase.load === "function"
    );
  },
  _busy: function () {
    return Boolean(
      (typeof localRewardBusy !== "undefined" && localRewardBusy) ||
      (typeof localRewardPending === "function" && localRewardPending()) ||
      (window.localGameStorage && window.localGameStorage.frozen) ||
      (typeof localEquipmentJobs !== "undefined" && localEquipmentJobs && localEquipmentJobs.size > 0)
    );
  },
  getStatus: async function (force) {
    if (!this.ready()) return { ok: false, reason: "not_ready" };
    try {
      const s = await towerEase.load(Boolean(force));
      if (!s) return { ok: false, reason: "no_status" };
      const best = Math.max(0, Number((typeof o !== "undefined" && o && o.stat && o.stat.towerBest) || (typeof Q === "function" && Q()?.stat?.towerBest) || 0) || 0);
      const paidToday = Number.isSafeInteger(s.paidToday) ? s.paidToday : null;
      const paidLimit = Number.isSafeInteger(s.paidLimit) ? s.paidLimit : null;
      const paidSpent = Boolean(paidLimit !== null && paidLimit > 0 && paidToday !== null && paidToday >= paidLimit);
      if (paidToday !== null && paidLimit !== null && typeof window.__VLM_SAVE_TOWER_PAID__ === "function") {
        window.__VLM_SAVE_TOWER_PAID__(paidToday, paidLimit, best);
      } else if (paidSpent) {
        try {
          const __day = new Date(Date.now() + 7 * 3600000).toISOString().slice(0, 10);
          const __cid = String((typeof o !== "undefined" && o && (o.characterId || o.name)) || "default");
          const __rec = { cid: __cid, count: paidLimit, day: __day, at: Date.now() };
          window.__VLM_TOWER_DAILY_CAPPED__ = __rec;
          localStorage.setItem("vlm_tower_srv_cap_v1_" + __cid, JSON.stringify(__rec));
        } catch {}
      }
      return {
        ok: true,
        tokens: Math.max(0, Number(s.tokens) || 0),
        boughtToday: Boolean(s.boughtToday),
        usedToday: Boolean(s.usedToday),
        kim: Number(s.kim) || 50,
        floors: Number(s.floors) || 500,
        paidToday: paidToday,
        paidLimit: paidLimit,
        paidSpent: paidSpent,
        ease: s.ease || null,
        next: s.next || null,
        inTower: Boolean(typeof l !== "undefined" && l && l.tower),
        knb: Math.max(0, Number(o && o.knb) || 0),
        towerBest: best
      };
    } catch (e) {
      return { ok: false, reason: String((e && e.message) || e) };
    }
  },
  buy: async function (opts) {
    if (!this.ready()) return { ok: false, reason: "not_ready" };
    if (this._busy()) return { ok: false, reason: "busy" };
    const ignorePaidCap = Boolean(opts && opts.ignorePaidCap);
    const st = await this.getStatus(true);
    if (!st.ok) return st;
    if (!ignorePaidCap && st.paidSpent) return { ok: false, reason: "paid_cap_reached", status: st };
    if (st.boughtToday) return { ok: false, reason: "already_bought", status: st };
    if (st.knb < st.kim) return { ok: false, reason: "insufficient_knb", status: st };
    const rwFn = typeof localRewardAction === "function" ? localRewardAction : null;
    if (!rwFn) return { ok: false, reason: "no_fn" };
    const slot = typeof m0 === "number" ? m0 : (window.localGameSlot | 0);
    try {
      await rwFn("/api/tower-ease/buy", { slot: slot });
      await new Promise(function (r) { setTimeout(r, 500); });
      const after = await this.getStatus(true);
      const bought = Boolean(after.ok && (after.boughtToday || after.tokens > st.tokens));
      return { ok: bought, reason: bought ? "" : "buy_failed", status: after };
    } catch (e) {
      return { ok: false, reason: String((e && e.message) || e) };
    }
  },
  use: async function (opts) {
    if (!this.ready()) return { ok: false, reason: "not_ready" };
    if (this._busy()) return { ok: false, reason: "busy" };
    if (typeof l !== "undefined" && l && l.tower) return { ok: false, reason: "in_tower" };
    const ignorePaidCap = Boolean(opts && opts.ignorePaidCap);
    const st = await this.getStatus(true);
    if (!st.ok) return st;
    if (!ignorePaidCap && st.paidSpent) return { ok: false, reason: "paid_cap_reached", status: st };
    if (st.usedToday) return { ok: false, reason: "already_used", status: st };
    if (st.tokens <= 0) return { ok: false, reason: "no_tokens", status: st };
    if (st.ease && Number(st.ease.to) > 0 && st.towerBest < Number(st.ease.to)) {
      return { ok: false, reason: "ease_active", status: st };
    }
    const trFn = typeof localTradeApi === "function" ? localTradeApi : null;
    if (!trFn) return { ok: false, reason: "no_fn" };
    const slot = typeof m0 === "number" ? m0 : (window.localGameSlot | 0);
    const reqId = (window.crypto && typeof window.crypto.randomUUID === "function")
      ? window.crypto.randomUUID()
      : ("te-" + Date.now() + "-" + Math.random().toString(16).slice(2));
    try {
      const res = await trFn("/api/tower-ease/use", {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({
          accountId: window.localGameAuth.user.id,
          generation: window.localGameStorage.generation,
          slot: slot,
          requestId: reqId
        })
      });
      if (!res || res.ok !== true || !Number.isSafeInteger(res.from) || !Number.isSafeInteger(res.to)) {
        return { ok: false, reason: String((res && (res.error || res.message)) || "use_failed") };
      }
      try { if (typeof towerEase !== "undefined" && towerEase && typeof towerEase.load === "function") await towerEase.load(true); } catch {}
      const after = await this.getStatus(false);
      return { ok: true, from: res.from, to: res.to, floors: Number(res.floors) || 500, status: after };
    } catch (e) {
      return { ok: false, reason: String((e && e.message) || e) };
    }
  }
};

window.__VLM_VUOT_AI__ = {
  setCfg: function (cfg) {
    window.__VLM_VUOT_AI_CFG__ = Object.assign({}, window.__VLM_VUOT_AI_CFG__ || {}, cfg || {});
    return { ok: true, cfg: window.__VLM_VUOT_AI_CFG__ };
  },
  _ids: function () {
    const slot = (typeof m0 === "number" ? m0 : (window.localGameSlot | 0));
    const cid = String((typeof o !== "undefined" && o && (o.characterId || o.id || o.name)) || "");
    const accountId = String((window.localGameAuth && window.localGameAuth.user && window.localGameAuth.user.id) || "");
    const generation = String((window.localGameStorage && window.localGameStorage.generation) || "");
    return { accountId: accountId, generation: generation, slot: slot, characterId: cid };
  },
  _reqId: function () {
    try { return (typeof crypto !== "undefined" && crypto.randomUUID) ? crypto.randomUUID() : ("va-" + Date.now() + "-" + Math.random().toString(16).slice(2)); }
    catch { return "va-" + Date.now() + "-" + Math.random().toString(16).slice(2); }
  },
  refreshNative: async function () {
    try {
      if (typeof vuotAi !== "undefined" && vuotAi && typeof vuotAi.refresh === "function") {
        await vuotAi.refresh();
      }
      return { ok: true };
    } catch (err) {
      return { ok: false, error: String(err && err.message ? err.message : err) };
    }
  },
  _waitTownAndIdle: async function (maxMs, needTown) {
    const limit = Math.max(1000, Number(maxMs) || 8000);
    const requireTown = needTown !== false;
    const t0 = Date.now();
    if (requireTown) this.leaveInstances();
    let retriedPending = false;
    while (Date.now() - t0 < limit) {
      try {
        if (typeof localRewardAction === "function" && localRewardAction.inFlight) {
          await localRewardAction.inFlight.catch(() => {});
        }
      } catch (_) {}
      const hasPending = Boolean(typeof localRewardPending === "function" && localRewardPending());
      if (hasPending && !retriedPending) {
        retriedPending = true;
        try {
          if (window.__VLM_REWARDS__ && typeof window.__VLM_REWARDS__.retryPending === "function") {
            await window.__VLM_REWARDS__.retryPending().catch(() => null);
          }
        } catch (_) {}
        await new Promise((r) => setTimeout(r, 350));
        continue;
      }
      const inInst = requireTown && Boolean(typeof l !== "undefined" && l && (l.tower || l.dg));
      const ga = window.__VLM_GAME_ACTIONS__;
      const townReady = !requireTown || (
        Boolean(typeof l === "undefined" || !l || l.town) &&
        (!(ga && typeof ga.isTownOnlyActive === "function" && ga.isTownOnlyActive()) ||
          (typeof ga.isTownReady === "function" && ga.isTownReady()))
      );
      const rwBusy = Boolean(
        (typeof localRewardBusy !== "undefined" && localRewardBusy) ||
        (typeof localRewardPending === "function" && localRewardPending()) ||
        (window.localGameStorage && (window.localGameStorage.frozen || window.localGameStorage.pending > 0))
      );
      const rwPend = Boolean(typeof localRewardPending === "function" && localRewardPending());
      const stFrozen = Boolean(window.localGameStorage && window.localGameStorage.frozen);
      const eqBusy = Boolean(typeof localEquipmentJobs !== "undefined" && localEquipmentJobs && localEquipmentJobs.size > 0);
      const choresBusy = Boolean(window.__VLM_TOWN_CHORES_RUNNING__ || (window.__VLM_TOWN_RUNNER__ && window.__VLM_TOWN_RUNNER__.depth > 0));
      if (!inInst && townReady && !rwBusy && !rwPend && !stFrozen && !eqBusy && !choresBusy) break;
      await new Promise((r) => setTimeout(r, 250));
    }
    try {
      if (window.localGameStorage && typeof window.localGameStorage.flush === "function" && !window.localGameStorage.frozen) {
        await window.localGameStorage.flush().catch(() => {});
      }
    } catch (_) {}
    await new Promise((r) => setTimeout(r, 250));
  },
  _post: async function (url, body, useReward) {
    try {
      const ids = this._ids();
      const rwFn = typeof localRewardAction === "function"
        ? localRewardAction
        : (typeof window !== "undefined" && typeof window.localRewardAction === "function" ? window.localRewardAction : null);
      const trFn = typeof localTradePost === "function"
        ? localTradePost
        : (typeof window !== "undefined" && typeof window.localTradePost === "function" ? window.localTradePost : null);
      if (useReward && rwFn) {
        await this._waitTownAndIdle(8000, url === "/api/vuot-ai/open" || url === "/api/vuot-ai/join");
        rwFn.lastError = "";
        const rwPayload = Object.assign({ slot: ids.slot, characterId: ids.characterId }, body || {});
        const data = await rwFn(url, rwPayload);
        await this.refreshNative();
        const roomAfter = (typeof vuotAi !== "undefined" && vuotAi && typeof vuotAi.room === "function") ? vuotAi.room() : null;
        const codeAfter = String((data && (data.code || (data.room && data.room.code))) || (roomAfter && roomAfter.code) || "").trim();
        if (!data || data.ok === false) {
          if (roomAfter && (roomAfter.phase === "lobby" || roomAfter.phase === "active") && codeAfter) {
            return { ok: true, data: data || { ok: true, room: roomAfter, code: codeAfter }, code: codeAfter };
          }
          const toastTxt = (typeof document !== "undefined" && document.getElementById("toast")) ? String(document.getElementById("toast").textContent || "").trim() : "";
          const errMsg = String((data && (data.error || data.message)) || rwFn.lastError || toastTxt || "Giao dịch Vượt Ải (100 Kim) không thành công").trim();
          return { ok: false, error: errMsg, data: data || null };
        }
        return { ok: true, data: data, code: codeAfter };
      }
      if (!useReward && trFn) {
        if (url === "/api/vuot-ai/open" || url === "/api/vuot-ai/join") {
          await this._waitTownAndIdle(7000, true);
        }
        const trPayload = Object.assign({
          accountId: ids.accountId,
          generation: ids.generation,
          slot: ids.slot,
          requestId: this._reqId()
        }, body || {});
        const data = await trFn(url, trPayload);
        await this.refreshNative();
        const roomAfter = (typeof vuotAi !== "undefined" && vuotAi && typeof vuotAi.room === "function") ? vuotAi.room() : null;
        const codeAfter = String((data && (data.code || (data.room && data.room.code))) || (roomAfter && roomAfter.code) || "").trim();
        return { ok: true, data: data, code: codeAfter };
      }
      const fallbackPayload = Object.assign({
        accountId: ids.accountId,
        generation: ids.generation,
        slot: ids.slot,
        characterId: ids.characterId,
        requestId: this._reqId()
      }, body || {});
      const res = await fetch(url, {
        method: "POST",
        credentials: "same-origin",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify(fallbackPayload)
      });
      const json = await res.json().catch(() => ({}));
      if (res.ok) await this.refreshNative();
      const roomAfter = (typeof vuotAi !== "undefined" && vuotAi && typeof vuotAi.room === "function") ? vuotAi.room() : null;
      const codeAfter = String((json && (json.code || (json.room && json.room.code))) || (roomAfter && roomAfter.code) || "").trim();
      return { ok: res.ok, status: res.status, data: json, code: codeAfter, error: res.ok ? "" : String(json.error || json.message || res.status) };
    } catch (err) {
      return { ok: false, status: Number(err && err.status) || 0, error: String(err && err.message ? err.message : err) };
    }
  },
  getSnapshot: async function () {
    try {
      const ids = this._ids();
      const meta = __vlmVuotAiMeta();
      let vac = 0, vak = 0, ttch = 0, vacLocked = 0, ttchLocked = 0;
      if (typeof o !== "undefined" && o && Array.isArray(o.inv)) {
        for (const it of o.inv) {
          const k = it && (it.ktc ? it.ktc.k : it.k);
          const c = it && (it.ktc ? (it.ktc.c | 0) : (it.c | 0 || it.qty | 0 || 1));
          if (k === "vac") { vac += c; if (it.lock) vacLocked += c; }
          else if (k === "vak") vak += c;
          else if (k === "ttch") { ttch += c; if (it.lock) ttchLocked += c; }
        }
      }
      let srv = null;
      try {
        const qs = new URLSearchParams({ slot: String(ids.slot) }).toString();
        if (typeof localTradeApi === "function") {
          srv = await localTradeApi("/api/vuot-ai/state?" + qs);
        } else if (typeof window !== "undefined" && typeof window.localTradeApi === "function") {
          srv = await window.localTradeApi("/api/vuot-ai/state?" + qs);
        } else {
          const r = await fetch("/api/vuot-ai/state?" + qs, { credentials: "same-origin" });
          if (r.ok) srv = await r.json().catch(() => null);
        }
      } catch {}
      const _rawRoom = (srv && srv.room) || meta.room || null;
      const room = (_rawRoom && _rawRoom.solo !== true) ? _rawRoom : null;
      const runs = (srv && srv.runs) || null;
      if (runs) {
        const vnDateNow = new Date(Date.now() + 7 * 3600000).toISOString().slice(0, 10);
        window.__VLM_VA_RUNS__ = {
          free: Math.max(0, Number(runs.free) || 0),
          freeLimit: Math.max(0, Number(runs.freeLimit ?? 2) || 2),
          paid: Math.max(0, Number(runs.paid) || 0),
          paidLimit: Math.max(0, Number(runs.paidLimit ?? 2) || 2),
          paidKim: Math.max(0, Number(runs.paidKim ?? 100) || 100),
          vnDate: vnDateNow
        };
      }
      const freeLeft = runs
        ? Math.max(0, (Number(runs.freeLimit ?? 2) || 2) - (Number(runs.free) || 0))
        : (srv && typeof srv.freeLeft === "number" ? srv.freeLeft : null);
      const paidLeft = runs
        ? Math.max(0, (Number(runs.paidLimit ?? 2) || 2) - (Number(runs.paid) || 0))
        : (srv && typeof srv.paidLeft === "number" ? srv.paidLeft : null);
      const hpMax = Math.max(1, Number((typeof l !== "undefined" && l && ((l.P && (l.P.life || l.P.lifeMax)) || l.maxLife || l.hpMax)) || 1));
      const hpNow = Number((typeof l !== "undefined" && l && (l.life != null ? l.life : l.hp)) || hpMax);
      const curSkillId = ((typeof o !== "undefined" && o && o.main) || (typeof l !== "undefined" && l && l.P && l.P.main && l.P.main.id) || 0);
      const ms = (typeof T !== "undefined" && T && curSkillId && curSkillId !== "basic") ? T[curSkillId] : null;
      const pAct = (typeof l !== "undefined" && l && l.P && Array.isArray(l.P.actives))
        ? l.P.actives.find((x) => x && String(x.id) === String(curSkillId))
        : null;
      const isWpnSkill = curSkillId === "basic" || Boolean((pAct && (pAct.wpn || pAct.ext)) || (ms && (ms.wpn || ms.phys || (ms.attr && ms.attr.physicsenhance_p))));
      const leechVal = (typeof l !== "undefined" && l && l.P) ? (Number(l.P.leech) || 0) : 0;
      return {
        ok: true,
        inVuotAi: meta.inVa,
        phase: String((room && room.phase) || (meta.inVa ? "active" : "idle")),
        code: String((room && room.code) || ""),
        stage: meta.stage || Number((room && room.stage) || 0) || 0,
        mode: meta.mode || String((room && room.mode) || ""),
        members: (room && Array.isArray(room.members)) ? room.members : [],
        freeLeft: freeLeft,
        paidLeft: paidLeft,
        chests: vac,
        keys: vak,
        souls: ttch,
        vacLocked: vacLocked,
        ttchLocked: ttchLocked,
        goldVan: (typeof o !== "undefined" && o) ? Math.floor((Number(o.gold) || 0) / 10000) : 0,
        knb: (typeof o !== "undefined" && o) ? (Number(o.knb) || 0) : 0,
        level: (typeof o !== "undefined" && o) ? (Number(o.lvl) || 0) : 0,
        hpPct: Math.round((hpNow / hpMax) * 100),
        hasStrongLeech: Boolean(isWpnSkill && leechVal >= 3),
        leechPct: leechVal,
        potHpPct: (typeof o !== "undefined" && o) ? (Number(o.potHp) || 0) : 0,
        antiReflectActive: Boolean(typeof l !== "undefined" && l && l.__vlmVaState && l.__vlmVaState.reflectSwitched && (meta.mode === "reflect" || meta.stage === 27)),
        reflectSkillName: String((typeof l !== "undefined" && l && l.__vlmVaReflectInfo && l.__vlmVaReflectInfo.name) || ""),
        reflectSkillTier: String((typeof l !== "undefined" && l && l.__vlmVaReflectInfo && l.__vlmVaReflectInfo.tier) || ""),
        mainSkillNow: String(curSkillId || ""),
        inTown: Boolean(typeof l !== "undefined" && l && l.town),
        mapName: String((typeof l !== "undefined" && l && l.town) ? "Biện Kinh" : ((typeof l !== "undefined" && l && l.zone && l.zone.n) || (typeof document !== "undefined" && document.getElementById("zoneName") && document.getElementById("zoneName").textContent) || "")),
        inTower: Boolean(typeof l !== "undefined" && l && l.tower),
        inDungeon: Boolean(typeof l !== "undefined" && l && l.dg),
        isDead: Boolean(typeof l !== "undefined" && l && (l.deadT > 0 || (l.life != null && l.life <= 0))),
        roomJoined: Boolean(room && (room.phase === "lobby" || room.phase === "active")),
        inLobby: Boolean(meta.inLobby),
        vaPreparing: Boolean(meta.vaPreparing),
        memberCount: (room && Array.isArray(room.members)) ? room.members.length : 0,
        serverState: srv
      };
    } catch (err) {
      return { ok: false, error: String(err && err.message ? err.message : err) };
    }
  },
  restoreIfNeeded: function () {
    const meta = __vlmVuotAiMeta();
    if (meta.inVa) return { ok: true, restored: false, inVa: true };
    const restored = __vlmRestoreVuotAiState(true);
    return { ok: true, restored: Boolean(restored) };
  },
  clearHold: function () {
    window.__VLM_VA_HOLD_UNTIL__ = 0;
    if (!__vlmVuotAiMeta().inVa) __vlmRestoreVuotAiState(true);
    return { ok: true };
  },
  leaveInstances: function () {
    try {
      window.__VLM_VA_HOLD_UNTIL__ = Date.now() + 180000;
      if (typeof window.__VLM_WORLD_BOSS__ !== "undefined" && window.__VLM_WORLD_BOSS__.leaveInstanceIfNeeded) {
        window.__VLM_WORLD_BOSS__.leaveInstanceIfNeeded();
      }
      if (typeof l !== "undefined" && l && l.dg && l.dg.kind !== "wb" && typeof Qt === "function") Qt();
      if (typeof l !== "undefined" && l && l.tower && typeof Cs === "function") Cs(false);
      if (typeof o !== "undefined" && o && o.mode === "tower" && typeof rg === "function") rg("farm");
      if (typeof l !== "undefined" && l && !l.town && typeof nc === "function") nc(true);
      return { ok: true, inTown: Boolean(typeof l !== "undefined" && l && l.town) };
    } catch (err) {
      return { ok: false, error: String(err && err.message ? err.message : err) };
    }
  },
  _enterRoom: async function (url, baseBody, pay) {
    this.leaveInstances();
    window.__VLM_VA_HOLD_UNTIL__ = Date.now() + 180000;
    const isTxBlocked = () => Boolean(
      (typeof localRewardBusy !== "undefined" && localRewardBusy) ||
      (typeof localRewardPending === "function" && localRewardPending()) ||
      (typeof window !== "undefined" && window.localGameStorage && window.localGameStorage.frozen) ||
      (typeof document !== "undefined" && document.getElementById && document.getElementById("localRewardRetry"))
    );
    if (isTxBlocked()) {
      if (typeof setTimeout === "function") {
        const deadline = Date.now() + 6000;
        while (Date.now() < deadline && isTxBlocked()) {
          if (typeof document !== "undefined" && document.getElementById && document.getElementById("localRewardRetry")) break;
          await new Promise((r) => setTimeout(r, 250));
        }
      }
      if (isTxBlocked()) {
        return { ok: false, code: "REWARD_BUSY", error: "reward_busy" };
      }
    }
    if (!pay) {
      return this._post(url, baseBody, false);
    }
    let snap = null;
    try {
      if (typeof this.getSnapshot === "function") snap = await this.getSnapshot();
    } catch (_) {}
    const hasChar = typeof o !== "undefined" && o;
    const knbNow = (snap && typeof snap.knb === "number" && (hasChar || typeof snap.freeLeft === "number" || typeof snap.paidLeft === "number"))
      ? snap.knb
      : (hasChar && typeof o.knb === "number" ? o.knb : null);
    if (snap && typeof snap.freeLeft === "number" && snap.freeLeft > 0) {
      const freeRes = await this._post(url, baseBody, false);
      if (freeRes && freeRes.ok) return Object.assign({ usedPay: false }, freeRes);
      const freeErr = String((freeRes && freeRes.error) || "");
      const needPay = (freeRes && freeRes.status === 402) || /402|hết lượt miễn phí/i.test(freeErr);
      if (!needPay) return freeRes;
    }
    if (snap && snap.paidLeft === 0) {
      return { ok: false, code: "NO_PAID_RUNS", error: "Đã hết 2 lượt mua Kim hôm nay" };
    }
    if (typeof knbNow === "number" && knbNow < 100) {
      return { ok: false, code: "INSUFFICIENT_KNB", knb: knbNow, need: 100, error: "Thiếu KNB (" + knbNow + "/100 Kim)" };
    }
    const paidBody = Object.assign({}, baseBody, { pay: true });
    const paidRes = await this._post(url, paidBody, true);
    if (paidRes && paidRes.ok) return Object.assign({ usedPay: true }, paidRes);
    return paidRes;
  },
  openRoom: async function (isPrivate, pay) {
    return this._enterRoom("/api/vuot-ai/open", { private: Boolean(isPrivate) }, Boolean(pay));
  },
  joinRoom: async function (code, pay) {
    return this._enterRoom("/api/vuot-ai/join", { code: String(code || "").trim() }, Boolean(pay));
  },
  startRoom: async function () {
    return this._post("/api/vuot-ai/start", {}, false);
  },
  leaveRoom: async function () {
    window.__VLM_VA_HOLD_UNTIL__ = 0;
    const res = await this._post("/api/vuot-ai/leave", {}, false);
    if (!__vlmVuotAiMeta().inVa) __vlmRestoreVuotAiState(true);
    return res;
  },
  claimXp: async function () {
    try {
      const snap = await this.getSnapshot();
      const srv = snap && snap.serverState;
      if (srv && Number(srv.xpPending || 0) <= 0) {
        return { ok: true, skipped: true, reason: "no_xp_pending" };
      }
    } catch (_) {}
    return this._post("/api/vuot-ai/claim-xp", {}, true);
  },
  unlockAndCollectValuables: async function (opts) {
    const __wasInTown = Boolean(typeof l !== "undefined" && l && l.town);
    let __wentTown = false;
    try {
      const includeChests = !opts || opts.includeChests !== false;
      if (typeof o === "undefined" || !o || !Array.isArray(o.inv)) {
        return { ok: false, reason: "no_char", unlockedCount: 0, transferableUids: [], vacQty: 0, ttchQty: 0 };
      }
      const gaVa = window.__VLM_GAME_ACTIONS__;
      if (gaVa && typeof gaVa.isTownOnlyActive === "function" && gaVa.isTownOnlyActive() && !gaVa.isTownReady()) {
        const tw = await gaVa.ensureInTownReady(9500);
        if (!tw || !tw.ok) {
          return { ok: false, reason: "need_town", unlockedCount: 0, transferableUids: [], vacQty: 0, ttchQty: 0 };
        }
        if (!__wasInTown) __wentTown = true;
      }
      if ((typeof localRewardBusy !== "undefined" && localRewardBusy) ||
          (window.localGameStorage && window.localGameStorage.frozen)) {
        return { ok: false, reason: "tx_busy", unlockedCount: 0, transferableUids: [], vacQty: 0, ttchQty: 0 };
      }
      const wantedKeys = includeChests ? ["ttch", "vac"] : ["ttch"];
      let unlockedCount = 0;
      let unlockedVac = 0;
      let unlockedTtch = 0;
      if (typeof localProgressionSplitAll === "function") {
        const lockedStacks = o.inv.filter(function (it) {
          return it && it.lock && it.ktc && wantedKeys.includes(it.ktc.k);
        });
        for (const st of lockedStacks) {
          const k = st.ktc.k;
          const q = Math.max(1, Number(st.ktc.c) || 1);
          const r = await localProgressionSplitAll(st);
          if (r) {
            unlockedCount++;
            if (k === "vac") unlockedVac += q;
            else if (k === "ttch") unlockedTtch += q;
          }
        }
      }
      const transferableUids = [];
      let vacQty = 0;
      let ttchQty = 0;
      for (const it of o.inv) {
        if (!it || it.lock || !it.ktc || !wantedKeys.includes(it.ktc.k)) continue;
        if (it.uid != null) transferableUids.push(it.uid);
        const q = Math.max(1, Number(it.ktc.c) || 1);
        if (it.ktc.k === "vac") vacQty += q;
        else if (it.ktc.k === "ttch") ttchQty += q;
      }
      return {
        ok: true,
        unlockedCount: unlockedCount,
        unlockedVac: unlockedVac,
        unlockedTtch: unlockedTtch,
        transferableUids: transferableUids,
        vacQty: vacQty,
        ttchQty: ttchQty
      };
    } catch (err) {
      return { ok: false, error: String((err && err.message) || err), unlockedCount: 0, transferableUids: [], vacQty: 0, ttchQty: 0 };
    } finally {
      if (__wentTown && window.__VLM_GAME_ACTIONS__ && typeof window.__VLM_GAME_ACTIONS__.leaveTown === "function") {
        try { window.__VLM_GAME_ACTIONS__.leaveTown(); } catch (_) {}
      }
    }
  },
  openChests: async function (count, maxExpPctPerDay) {
    const qty = Math.max(1, Math.min(20, Number(count) || 1));
    const maxPct = Number.isFinite(Number(maxExpPctPerDay)) ? Math.max(0, Math.min(100, Number(maxExpPctPerDay))) : 95;
    const dayNow = new Date(Date.now() + 7 * 3600000).toISOString().slice(0, 10);
    const cid = String((typeof o !== "undefined" && o && (o.characterId || o.name)) || "default");
    const storeKey = "vlm_vac_exp_day_v1_" + cid;
    let curPct = 0;
    try {
      const raw = localStorage.getItem(storeKey);
      if (raw) {
        const parsed = JSON.parse(raw);
        if (parsed && parsed.day === dayNow) curPct = Math.max(0, Number(parsed.pct) || 0);
      }
    } catch {}
    const savePct = function (p) {
      try { localStorage.setItem(storeKey, JSON.stringify({ day: dayNow, pct: Math.round(p * 100) / 100 })); } catch {}
    };
    const countBag = function (k) {
      let n = 0;
      if (typeof o !== "undefined" && o && Array.isArray(o.inv)) {
        for (const it of o.inv) {
          if (it && it.ktc && it.ktc.k === k) n += Math.max(1, Number(it.ktc.c) || 1);
        }
      }
      return n;
    };
    let opened = 0;
    let stoppedByExpCap = false;
    let lastMsg = "";
    for (let i = 0; i < qty; i++) {
      if (maxPct > 0 && curPct >= maxPct) {
        stoppedByExpCap = true;
        break;
      }
      if (countBag("vac") <= 0 || countBag("vak") <= 0) break;
      const prevLvl = (typeof o !== "undefined" && o) ? (Number(o.lvl) || 0) : 0;
      const prevXp = (typeof o !== "undefined" && o) ? (Number(o.xp) || 0) : 0;
      const prevNext = (typeof S !== "undefined" && S && Array.isArray(S.exp) && prevLvl > 0) ? (Number(S.exp[prevLvl - 1]) || 0) : 0;
      const res = await this._post("/api/vuot-ai/open-chest", { count: 1 }, true);
      const txt = String((res && (res.error || (res.data && (res.data.message || res.data.error)))) || "");
      lastMsg = txt;
      if (!res || !res.ok) {
        if (/tối đa|giới hạn|1 cấp/i.test(txt)) {
          curPct = 100;
          savePct(curPct);
          stoppedByExpCap = true;
        }
        break;
      }
      opened++;
      const nextLvl = (typeof o !== "undefined" && o) ? (Number(o.lvl) || prevLvl) : prevLvl;
      const nextXp = (typeof o !== "undefined" && o) ? (Number(o.xp) || 0) : 0;
      let gainedPct = 0;
      if (prevNext > 0) {
        if (nextLvl > prevLvl) {
          gainedPct = Math.max(2, Math.min(20, ((prevNext - prevXp) / prevNext) * 100 + 2));
        } else if (nextXp > prevXp) {
          gainedPct = Math.max(0, Math.min(20, ((nextXp - prevXp) / prevNext) * 100));
        }
      }
      if (gainedPct <= 0) gainedPct = 6;
      curPct += gainedPct;
      savePct(curPct);
      if (/tối đa|giới hạn|1 cấp/i.test(txt)) {
        curPct = Math.max(curPct, 100);
        savePct(curPct);
        stoppedByExpCap = true;
        break;
      }
    }
    return {
      ok: true,
      opened: opened,
      stoppedByExpCap: stoppedByExpCap,
      expPctToday: Math.round(curPct * 10) / 10,
      lastMsg: lastMsg
    };
  }
};

window.__VLM_TOWN_RUNNER__ = {
  depth: 0,
  savedPrev: null,
  snapshotPrev: function () {
    const inTown = Boolean(typeof l !== "undefined" && l && l.town);
    const modeNow = (typeof o !== "undefined" && o && (o.mode === "quest" || o.mode === "dg")) ? o.mode : "farm";
    const prevMode = (typeof l !== "undefined" && l && l.tower) ? "tower" : modeNow;
    return { wasInTown: inTown, prevMode: prevMode };
  },
  releaseTownHold: async function () {
    window.__VLM_TOWN_HOLD_UNTIL__ = 0;
    const restore = this.savedPrev;
    this.savedPrev = null;
    if (restore && !restore.wasInTown) {
      try { return await this.confirmReturn(restore.prevMode, 5); } catch (_) {}
    }
    return { ok: true, returned: false };
  },
  confirmReturn: async function (prevMode, maxAttempts) {
    const attempts = Math.max(6, Number(maxAttempts) || 6);
    const targetMode = prevMode || "farm";
    const ga = window.__VLM_GAME_ACTIONS__;
    const todayKey = new Date(Date.now() + 7 * 3600000).toISOString().slice(0, 10);
    const keepAfterLimit = Boolean(window.__VLM_TOWER_KEEP_AFTER_LIMIT__);
    let capped = Boolean(window.__VLM_TOWER_DAILY_CAPPED__ && window.__VLM_TOWER_DAILY_CAPPED__.day === todayKey);
    if (!capped) {
      try {
        const __cid = String((typeof o !== "undefined" && o && (o.characterId || o.name)) || "default");
        const __raw = localStorage.getItem("vlm_tower_srv_cap_v1_" + __cid);
        if (__raw) {
          const __p = JSON.parse(__raw);
          if (__p && __p.day === todayKey) { window.__VLM_TOWER_DAILY_CAPPED__ = __p; capped = true; }
        }
      } catch (_) {}
    }
    const restoreAfterLeave = function () {
      if (window.__VLM_SAVED_AUTO_MAP__ !== undefined && typeof o !== "undefined" && o) {
        o.autoMap = Boolean(window.__VLM_SAVED_AUTO_MAP__);
        delete window.__VLM_SAVED_AUTO_MAP__;
      }
      if (targetMode === "tower" && (keepAfterLimit || !capped) && typeof l !== "undefined" && l && !l.tower) {
        if (typeof o !== "undefined" && o && o.mode !== "tower" && typeof rg === "function") try { rg("tower"); } catch (_) {}
        else if (typeof A2 === "function") try { A2(); } catch (_) {}
      } else if (targetMode === "tower" && capped && !keepAfterLimit && typeof o !== "undefined" && o && o.mode === "tower" && typeof rg === "function") {
        try { rg("farm"); } catch (_) {}
      } else if ((targetMode === "quest" || targetMode === "dg") && typeof o !== "undefined" && o && o.mode !== targetMode && typeof rg === "function") {
        try { rg(targetMode); } catch (_) {}
      }
    };
    for (let i = 0; i < attempts; i++) {
      const inVa = Boolean(typeof __vlmVuotAiMeta === "function" && __vlmVuotAiMeta().vaPreparing);
      if (inVa) return { ok: true, returned: false, reason: "va_preparing", mode: targetMode };
      if (typeof l === "undefined" || !l) return { ok: false, returned: false, reason: "no_state", mode: targetMode };
      if (!l.town) {
        restoreAfterLeave();
        return { ok: true, returned: true, mode: l.tower ? "tower" : ((typeof o !== "undefined" && o && o.mode) || targetMode) };
      }
      const waitEnd = Date.now() + 4000;
      while (Date.now() < waitEnd && l.town) {
        const bWait = Boolean((typeof localRewardBusy !== "undefined" && localRewardBusy) ||
          (typeof localRewardPending === "function" && localRewardPending()) ||
          (window.localGameStorage && (window.localGameStorage.frozen || window.localGameStorage.pending > 0)) ||
          (typeof localEquipmentJobs !== "undefined" && localEquipmentJobs && localEquipmentJobs.size > 0));
        if (!bWait && (l.tpCd || 0) <= 0) break;
        await new Promise(function (r) { setTimeout(r, 250); });
      }
      if (!l.town) {
        restoreAfterLeave();
        return { ok: true, returned: true, mode: l.tower ? "tower" : ((typeof o !== "undefined" && o && o.mode) || targetMode) };
      }
      let pr = null;
      if (ga && typeof ga.leaveTown === "function") {
        try { const lr = ga.leaveTown(); if (lr && lr.promise) pr = lr.promise; } catch (_) {}
      } else if (typeof en === "function") {
        try { pr = en(); } catch (_) {}
      }
      if (pr && typeof pr.then === "function") {
        try { await Promise.race([pr, new Promise(function (r) { setTimeout(r, 8000); })]); } catch (_) {}
      }
      if (!l.town) {
        restoreAfterLeave();
        return { ok: true, returned: true, mode: l.tower ? "tower" : ((typeof o !== "undefined" && o && o.mode) || targetMode) };
      }
      if (i >= 1) {
        try { var bk = document.getElementById("bBack"); if (bk && !bk.disabled) bk.click(); } catch (_) {}
      }
      await new Promise(function (r) { setTimeout(r, 600); });
    }
    const leftNow = Boolean(typeof l !== "undefined" && l && !l.town);
    if (leftNow) restoreAfterLeave();
    return { ok: leftNow, returned: leftNow, reason: leftNow ? "" : "still_in_town", mode: targetMode };
  },
  run: async function (fn, opts) {
    const keepInTown = Boolean(opts && opts.keepInTown);
    const requireTown = Boolean(opts && opts.requireTown);
    const maxWaitMs = Number(opts && opts.maxWaitMs) || 12000;
    const isOuter = this.depth === 0;
    if (isOuter) {
      if (!this.savedPrev) this.savedPrev = this.snapshotPrev();
      window.__VLM_TOWN_HOLD_UNTIL__ = Date.now() + 45000;
    }
    this.depth++;
    try {
      const ga = window.__VLM_GAME_ACTIONS__;
      if ((requireTown || (ga && typeof ga.isTownOnlyActive === "function" && ga.isTownOnlyActive())) && ga && !ga.isTownReady()) {
        const tw = await ga.ensureInTownReady(maxWaitMs, opts);
        if (!tw || !tw.ok) return { ok: false, reason: (tw && tw.reason) || "need_town" };
      }
      return await fn();
    } finally {
      this.depth = Math.max(0, this.depth - 1);
      if (isOuter && keepInTown) {
        window.__VLM_TOWN_HOLD_UNTIL__ = Date.now() + 35000;
      } else if (isOuter && !keepInTown) {
        if (!(opts && opts.skipChores) && typeof l !== "undefined" && l && l.town &&
            window.__VLM_EXTRAS__ && typeof window.__VLM_EXTRAS__.runTownChores === "function") {
          try { await window.__VLM_EXTRAS__.runTownChores(); } catch (_) {}
        }
        const restore = this.savedPrev;
        this.savedPrev = null;
        window.__VLM_TOWN_HOLD_UNTIL__ = 0;
        if (restore && !restore.wasInTown) {
          try { await this.confirmReturn(restore.prevMode, 5); } catch (_) {}
        }
      }
    }
  }
};

window.__VLM_EXTRAS__ = {
  ready: function () {
    const auth = window.localGameAuth;
    const storage = window.localGameStorage;
    return Boolean(auth && storage && typeof o !== "undefined" && o && o.fac && typeof m0 === "number");
  },
  busy: function () {
    const modal = document.getElementById("modal");
    const storage = window.localGameStorage;
    try {
      return Boolean(
        (typeof localRewardBusy !== "undefined" && localRewardBusy) ||
        (typeof localRewardPending === "function" && localRewardPending()) ||
        (typeof localEquipmentJobs !== "undefined" && localEquipmentJobs && localEquipmentJobs.size > 0) ||
        (storage && (storage.frozen || storage.pending > 0)) ||
        (modal && !modal.classList.contains("hidden"))
      );
    } catch (_) {
      return true;
    }
  },
  inCombatInstance: function () {
    try {
      return Boolean(typeof l !== "undefined" && l && (l.tower || l.dg || l.sat || l.battlefield));
    } catch (_) {
      return false;
    }
  },
  inHardCombat: function () {
    try {
      const va = typeof __vlmVuotAiMeta === "function" ? __vlmVuotAiMeta() : null;
      const inWbArena = Boolean(document.querySelector(".world-boss-native-hud") || document.getElementById("worldBossArena"));
      return Boolean(
        (va && (va.inVa || va.vaPreparing)) ||
        inWbArena ||
        (typeof l !== "undefined" && l && (l.dg || l.sat || l.battlefield || l.deadT > 0 || l.trongThuong))
      );
    } catch (_) {
      return false;
    }
  },
  getRewardInfo: async function () {
    if (!this.ready()) return { ok: false, reason: "not_ready" };
    try {
      if (typeof ka === "function" && typeof oe !== "undefined" && !oe.localLoading &&
          (!oe.wallet || Date.now() - (oe.t || 0) > 60000)) {
        await ka();
      }
    } catch (_) {}
    const q = typeof Q === "function" ? Q() : null;
    const w = typeof oe !== "undefined" ? oe.wallet : null;
    const limHb = w ? ((w.dailyLimits && w.dailyLimits.hb) ?? (w.dailyLimit ?? 20)) : 20;
    const limDhb = w ? ((w.dailyLimits && w.dailyLimits.dhb) ?? (w.dailyLimit ?? 20)) : 20;
    const usedHb = (w && w.dailyUsed) ? (w.dailyUsed.hb | 0) : 0;
    const usedDhb = (w && w.dailyUsed) ? (w.dailyUsed.dhb | 0) : 0;
    let achReady = 0;
    try {
      if (q && typeof localClaimableAchievements === "function") achReady = localClaimableAchievements(q).length;
    } catch (_) {}
    let levelClaimable = 0;
    try {
      if (typeof go === "function") {
        const lvArr = go();
        levelClaimable = Array.isArray(lvArr) ? lvArr.length : 0;
      }
    } catch (_) {}
    const fd = Number(q && q.fd) || 0;
    const fdCost = (typeof m1 === "number" && m1 > 0) ? m1 : 100;
    const invCount = Array.isArray(o.inv) ? o.inv.length : 0;
    const invMax = (typeof INV_MAX === "number") ? INV_MAX : 0;
    const loginClaimable = Boolean(q && q.login && !q.login.claimed);
    const chestOpenable = (fd >= fdCost) && (invMax <= 0 || invCount < invMax);
    if (!w && !q) return { ok: false, reason: "no_wallet" };
    return {
      ok: true,
      hb: w ? (w.hb | 0) : 0,
      dhb: w ? (w.dhb | 0) : 0,
      hbOpenable: Boolean(w && (w.hb | 0) > 0 && usedHb < limHb),
      dhbOpenable: Boolean(w && (w.dhb | 0) > 0 && usedDhb < limDhb),
      achReady: achReady,
      loginClaimable: loginClaimable,
      levelClaimable: levelClaimable,
      fd: fd,
      fdCost: fdCost,
      chestOpenable: chestOpenable
    };
  },
  isTownOnlyActive: function () {
    const ga = window.__VLM_GAME_ACTIONS__;
    return Boolean(ga && typeof ga.isTownOnlyActive === "function" && ga.isTownOnlyActive());
  },
  isTownReady: function () {
    const ga = window.__VLM_GAME_ACTIONS__;
    return ga && typeof ga.isTownReady === "function" ? !!ga.isTownReady() : true;
  },
  ensureTownReady: async function (maxWaitMs) {
    const ga = window.__VLM_GAME_ACTIONS__;
    if (!ga || typeof ga.ensureInTownReady !== "function") return { ok: true, ready: true };
    return await ga.ensureInTownReady(maxWaitMs || 9500);
  },
  openWallet: async function (kind) {
    if (!this.ready() || this.busy() || this.inHardCombat()) return { ok: false, reason: "busy" };
    if (typeof l === "undefined" || !l || !l.town) return { ok: false, reason: "need_town" };
    try {
      const r = await localRewardAction("/api/reward-wallet/open", { slot: m0, kind: kind, all: true });
      return { ok: Boolean(r && r.ok !== false) };
    } catch (err) {
      return { ok: false, error: String(err && err.message ? err.message : err) };
    }
  },
  claimAchievements: async function () {
    if (!this.ready() || this.busy() || this.inHardCombat()) return { ok: false, reason: "busy" };
    if (this.isTownOnlyActive() && !this.isTownReady()) return { ok: false, reason: "need_town" };
    try {
      const r = await localRewardAction("/api/reward-wallet/claim", { slot: m0, mode: "achievement" });
      return { ok: Boolean(r && r.ok !== false) };
    } catch (err) {
      return { ok: false, error: String(err && err.message ? err.message : err) };
    }
  },
  claimDailyLogin: async function () {
    if (!this.ready() || this.busy() || this.inHardCombat()) return { ok: false, reason: "busy" };
    if (this.isTownOnlyActive() && !this.isTownReady()) return { ok: false, reason: "need_town" };
    try {
      const r = await localRewardAction("/api/reward-wallet/claim", { slot: m0, mode: "login" });
      return { ok: Boolean(r && r.ok !== false) };
    } catch (err) {
      return { ok: false, error: String(err && err.message ? err.message : err) };
    }
  },
  claimLevelMilestones: async function () {
    if (!this.ready() || this.busy() || this.inHardCombat()) return { ok: false, reason: "busy" };
    if (this.isTownOnlyActive() && !this.isTownReady()) return { ok: false, reason: "need_town" };
    try {
      const r = await localRewardAction("/api/reward-wallet/claim", { slot: m0, mode: "level", level: "all" });
      return { ok: Boolean(r && r.ok !== false) };
    } catch (err) {
      return { ok: false, error: String(err && err.message ? err.message : err) };
    }
  },
  openPhucDuyenChest: async function () {
    if (!this.ready() || this.busy() || this.inHardCombat()) return { ok: false, reason: "busy" };
    if (typeof l === "undefined" || !l || !l.town) return { ok: false, reason: "need_town" };
    try {
      const r = await localRewardAction("/api/reward-wallet/claim", { slot: m0, mode: "chest", count: 1 });
      return { ok: Boolean(r && r.ok !== false) };
    } catch (err) {
      return { ok: false, error: String(err && err.message ? err.message : err) };
    }
  },
  runMailMutation: async function (url, payload, includeStorage) {
    const storage = window.localGameStorage, auth = window.localGameAuth;
    if (!storage || !auth || typeof localTradeApi !== "function" || typeof bn !== "function" || typeof y8 !== "function" || typeof t1 !== "function") {
      return { ok: false, error: "no_mail_api", reason: "no_mail_api" };
    }
    if (!window.crypto || typeof window.crypto.randomUUID !== "function") return { ok: false, error: "no_crypto", reason: "no_crypto" };
    for (let attempt = 0; attempt < 3; attempt++) {
      if (!this.ready() || this.inHardCombat()) return { ok: false, error: "busy", reason: "busy" };
      if (!this.busy() && !storage.frozen && !storage.pending) break;
      if (attempt < 2) await new Promise(function (r) { setTimeout(r, 700); });
    }
    if (this.busy() || storage.frozen) {
      const why = storage.frozen ? "frozen" : "busy";
      return { ok: false, error: why, reason: why };
    }
    const character = o, characterSlot = m0;
    let frozen = false;
    try {
      localRewardBusy = true;
      if (typeof ${'$'} === "function") ${'$'}();
      const saved = bn(character), saveKey = y8();
      if (localStorage.getItem(saveKey) !== saved) throw new Error("save_mismatch");
      await storage.flush();
      if (storage.frozen || storage.pending) throw new Error("save_pending");
      if (o !== character || m0 !== characterSlot || storage !== window.localGameStorage || auth !== window.localGameAuth || bn(character) !== saved) {
        throw new Error("character_changed");
      }
      storage.freeze();
      frozen = true;
      const reqId = window.crypto.randomUUID();
      const bodyObj = Object.assign({}, payload || {}, { slot: characterSlot, requestId: reqId }, includeStorage ? { includeStorage: true } : {});
      const result = await localTradeApi(url, {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify(bodyObj)
      });
      if (!result || result.ok !== true) {
        return { ok: false, error: (result && result.error) || "mail_rejected" };
      }
      let snapshot = Object.prototype.hasOwnProperty.call(result, "storage") ? result.storage : await localTradeApi("/api/storage");
      if (snapshot && snapshot.generation === storage.generation && snapshot.entries && typeof snapshot.entries[saveKey] === "string" &&
          snapshot.tradeVersions && result.tradeVersions &&
          Number.isSafeInteger(result.tradeVersions[saveKey]) &&
          Number.isSafeInteger(snapshot.tradeVersions[saveKey]) &&
          snapshot.tradeVersions[saveKey] >= result.tradeVersions[saveKey]) {
        const updated = t1(snapshot.entries[saveKey]);
        if (updated && updated.ok && updated.state && updated.state.name === character.name && updated.state.fac === character.fac && Array.isArray(updated.state.inv)) {
          storage.adoptTradeVersions(snapshot.tradeVersions);
          for (const key of ["jxidle", "jxidle_2", "jxidle_3"]) {
            for (const sv of [key, key + "_bak"]) {
              if (typeof snapshot.entries[sv] === "string") localStorage.setItem(sv, snapshot.entries[sv]);
              else localStorage.removeItem(sv);
            }
          }
          for (const key of Object.keys(character)) {
            if (!Object.prototype.hasOwnProperty.call(updated.state, key)) delete character[key];
          }
          for (const [key, value] of Object.entries(updated.state)) {
            if (JSON.stringify(character[key]) !== JSON.stringify(value)) character[key] = value;
          }
        }
      }
      if (typeof l !== "undefined" && l) l.dirty = true;
      if (typeof R !== "undefined") R = true;
      return { ok: true, result: result };
    } catch (err) {
      return { ok: false, error: String(err && err.message ? err.message : err) };
    } finally {
      if (frozen) {
        try { storage.unfreeze(); } catch (_) {}
      }
      localRewardBusy = false;
    }
  },
  _normHorseSpecies: function (item) {
    return String((item && item.n) || "").replace(/\s+\d+$/, "").trim().toLowerCase();
  },
  getHorseSnapshot: function () {
    try {
      if (typeof o === "undefined" || !o) return { ok: false, error: "no_char" };
      const stable = typeof R0 === "function" ? R0() : (Array.isArray(o.stable) ? o.stable : []);
      const inv = Array.isArray(o.inv) ? o.inv : [];
      const eqHorse = o.eq && o.eq.horse;
      const ownedSet = new Set();
      for (const h of stable) {
        if (!h || h.d !== 10) continue;
        const sp = this._normHorseSpecies(h);
        if (sp) ownedSet.add(sp);
      }
      if (eqHorse && eqHorse.d === 10) {
        const sp = this._normHorseSpecies(eqHorse);
        if (sp) ownedSet.add(sp);
      }
      const stats = typeof Jh === "function" ? Jh() : { n: ownedSet.size, hp: ownedSet.size, xp: 0 };
      const totalSpecies = typeof Xh === "function" ? Xh().size : 0;
      const stableCap = typeof zt === "number" ? zt : 60;
      const spares = [];
      const invSeen = new Set();
      for (const it of inv) {
        if (!it || it.d !== 10 || it.lock || it.thanma || !it.uid) continue;
        const sp = this._normHorseSpecies(it);
        if (!sp) continue;
        // Never donate the only copy of a species held solely in inventory.
        if (ownedSet.has(sp) || invSeen.has(sp)) {
          const tier = typeof st === "function" ? (Number(st(it)) || 0) : 0;
          spares.push({ uid: String(it.uid), name: String(it.n || ""), species: sp, tier: tier });
        }
        invSeen.add(sp);
      }
      spares.sort((a, b) => b.tier - a.tier);
      return {
        ok: true,
        owned: Array.from(ownedSet),
        total: Number(totalSpecies) || 0,
        hpPct: Number(stats && stats.hp) || 0,
        xpPct: Number(stats && stats.xp) || 0,
        stableCount: stable.length,
        stableCap: stableCap,
        horseChests: typeof E4 === "function" ? (Number(E4("rngua")) || 0) : 0,
        spares: spares
      };
    } catch (err) {
      return { ok: false, error: String(err && err.message ? err.message : err) };
    }
  },
  _waitHorseTxIdle: async function (maxMs) {
    const limit = Math.max(500, Number(maxMs) || 5000);
    const t0 = Date.now();
    while (Date.now() - t0 < limit) {
      try {
        if (typeof localRewardAction === "function" && localRewardAction.inFlight) {
          await localRewardAction.inFlight.catch(() => {});
        }
      } catch (_) {}
      const busy = Boolean(
        (typeof localRewardBusy !== "undefined" && localRewardBusy) ||
        (window.localGameStorage && window.localGameStorage.frozen) ||
        (typeof localEquipmentJobs !== "undefined" && localEquipmentJobs && localEquipmentJobs.size > 0)
      );
      if (!busy) return true;
      await new Promise((r) => setTimeout(r, 200));
    }
    return false;
  },
  stashNewHorses: async function (opts) {
    const self = this;
    const body = async function () {
      try {
        if (typeof o === "undefined" || !o || !Array.isArray(o.inv)) return { ok: true, stashed: 0 };
        if (self.isTownOnlyActive() && !self.isTownReady()) {
          const tw = await self.ensureTownReady(12000);
          if (!tw || !tw.ok) return { ok: false, stashed: 0, reason: "need_town" };
        }
        await self._waitHorseTxIdle(5000);
        if (typeof localEquipmentAutoStable === "function") {
          const cnt = Number(await localEquipmentAutoStable()) || 0;
          return { ok: true, stashed: cnt };
        }
        if (typeof Au !== "function" || typeof Ie !== "function") return { ok: true, stashed: 0 };
        const stableCap = typeof zt === "number" ? zt : 60;
        let stashed = 0;
        const copy = o.inv.slice();
        for (const it of copy) {
          if (!it || it.d !== 10 || it.thanma) continue;
          const stableLen = typeof R0 === "function" ? R0().length : (Array.isArray(o.stable) ? o.stable.length : 0);
          if (stableLen >= stableCap) break;
          const sp = self._normHorseSpecies(it);
          if (!sp || Ie().has(sp)) continue;
          await self._waitHorseTxIdle(4000);
          const beforeLen = typeof R0 === "function" ? R0().length : (Array.isArray(o.stable) ? o.stable.length : 0);
          const r = (typeof localEquipmentCommand === "function" && it.equipmentId)
            ? await localEquipmentCommand("stable-in", [it.equipmentId], () => Au(it))
            : Au(it);
          await self._waitHorseTxIdle(3000);
          const afterLen = typeof R0 === "function" ? R0().length : (Array.isArray(o.stable) ? o.stable.length : 0);
          if ((r && r.ok) || afterLen > beforeLen) stashed++;
        }
        return { ok: true, stashed: stashed };
      } catch (err) {
        return { ok: false, stashed: 0, error: String(err && err.message ? err.message : err) };
      }
    };
    if (window.__VLM_TOWN_RUNNER__ && typeof window.__VLM_TOWN_RUNNER__.run === "function") {
      return await window.__VLM_TOWN_RUNNER__.run(body, opts);
    }
    return await body();
  },
  openHorseChests: async function (opts) {
    const self = this;
    const body = async function () {
      try {
        if (typeof o === "undefined" || !o || !Array.isArray(o.inv) || typeof it !== "function" || typeof E4 !== "function") {
          return { ok: true, opened: 0 };
        }
        if (self.isTownOnlyActive() && !self.isTownReady()) {
          const tw = await self.ensureTownReady(12000);
          if (!tw || !tw.ok) return { ok: false, opened: 0, reason: "need_town" };
        }
        const beforeCnt = Number(E4("rngua")) || 0;
        if (beforeCnt <= 0) return { ok: true, opened: 0 };
        const maxInv = typeof INV_MAX === "number" ? INV_MAX : 60;
        if (o.inv.length >= maxInv) return { ok: true, opened: 0, reason: "bag_full" };
        await self._waitHorseTxIdle(5000);
        await it(beforeCnt, null, true);
        await self._waitHorseTxIdle(4000);
        const afterCnt = Number(E4("rngua")) || 0;
        const opened = Math.max(0, beforeCnt - afterCnt);
        if (opened > 0) {
          try { await self.stashNewHorses({ keepInTown: true }); } catch (_) {}
        }
        return { ok: true, opened: opened };
      } catch (err) {
        return { ok: false, opened: 0, error: String(err && err.message ? err.message : err) };
      }
    };
    if (window.__VLM_TOWN_RUNNER__ && typeof window.__VLM_TOWN_RUNNER__.run === "function") {
      return await window.__VLM_TOWN_RUNNER__.run(body, opts);
    }
    return await body();
  },
  sellSpareHorses: async function (uids, opts) {
    const self = this;
    const body = async function () {
      try {
        if (typeof o === "undefined" || !o || !Array.isArray(o.inv) || typeof Ef !== "function") {
          return { ok: false, sold: 0, soldNames: [], error: "no_sell_fn" };
        }
        const list = Array.isArray(uids) ? uids : [];
        if (!list.length) return { ok: true, sold: 0, soldNames: [] };
        if (self.isTownOnlyActive() && !self.isTownReady()) {
          const tw = await self.ensureTownReady(12000);
          if (!tw || !tw.ok) return { ok: false, sold: 0, soldNames: [], reason: "need_town" };
        }
        let sold = 0;
        const soldNames = [];
        for (const uid of list) {
          const item = o.inv.find((x) => x && String(x.uid) === String(uid));
          if (!item || item.d !== 10 || item.lock || item.thanma) continue;
          const itemName = String(item.n || "");
          await self._waitHorseTxIdle(4000);
          await Ef(item);
          await self._waitHorseTxIdle(3000);
          const stillThere = o.inv.some((x) => x && String(x.uid) === String(uid));
          if (!stillThere) {
            sold++;
            soldNames.push(itemName);
          }
        }
        return { ok: true, sold: sold, soldNames: soldNames };
      } catch (err) {
        return { ok: false, sold: 0, soldNames: [], error: String(err && err.message ? err.message : err) };
      }
    };
    if (window.__VLM_TOWN_RUNNER__ && typeof window.__VLM_TOWN_RUNNER__.run === "function") {
      return await window.__VLM_TOWN_RUNNER__.run(body, opts);
    }
    return await body();
  },
  claimMail: async function (mailId) {
    const opts = arguments[1];
    if (!mailId) return { ok: false, error: "missing_mail_id" };
    const res = await this.runMailMutation("/api/mail/" + encodeURIComponent(String(mailId)) + "/claim", {}, true);
    if (res && res.ok && !(opts && opts.skipStash)) {
      try { await this.stashNewHorses(); } catch (_) {}
    }
    return res;
  },
  claimAllMail: async function (opts) {
    const self = this;
    const body = async function () {
      try {
        if ((typeof self.isTownOnlyActive === "function" && self.isTownOnlyActive() ||
             typeof self.inHardCombat === "function" && self.inHardCombat()) &&
            typeof self.isTownReady === "function" && !self.isTownReady() &&
            typeof self.ensureTownReady === "function") {
          const tw = await self.ensureTownReady(12000);
          if (!tw || !tw.ok) return { ok: false, claimed: 0, failed: 1, errors: ["need_town"] };
        }
        const slot = (typeof m0 === "number" && m0 >= 0) ? m0 : (Number(localStorage.getItem("jxidle_slot") || 0) || 0);
        const maxPerCall = Math.max(1, Math.min(50, Number(opts && opts.maxPerCall) || 20));
        const box = (typeof localTradeApi === "function")
          ? await localTradeApi("/api/mail?slot=" + encodeURIComponent(slot))
          : await (await fetch("/api/mail?slot=" + encodeURIComponent(slot), { credentials: "same-origin", cache: "no-store" })).json();
        const inbox = (box && box.inbox) || box || {};
        const msgs = Array.isArray(inbox.messages) ? inbox.messages : (Array.isArray(box && box.messages) ? box.messages : []);
        let claimed = 0;
        const errors = [];
        for (let i = 0; i < msgs.length && claimed < maxPerCall; i++) {
          const msg = msgs[i];
          if (!msg || msg.claimed || msg.claimedAt || msg.status === "claimed") continue;
          const cr = await self.claimMail(msg.id, { skipStash: true });
          if (cr && cr.ok) claimed++;
          else errors.push(String((cr && (cr.error || cr.reason)) || "claim_failed"));
        }
        if (claimed > 0 && !(opts && opts.skipStash)) {
          try { await self.stashNewHorses({ keepInTown: Boolean(opts && opts.keepInTown) }); } catch (_) {}
        }
        return { ok: true, claimed: claimed, failed: errors.length, errors: errors };
      } catch (err) {
        return { ok: false, claimed: 0, failed: 1, errors: [String((err && err.message) || err)] };
      }
    };
    if (typeof window !== "undefined" && window.__VLM_TOWN_RUNNER__ && typeof window.__VLM_TOWN_RUNNER__.run === "function") {
      return await window.__VLM_TOWN_RUNNER__.run(body, Object.assign({ skipChores: true }, opts || {}));
    }
    return await body();
  },
  sendMail: async function (payload) {
    const opts = arguments[1];
    const self = this;
    const normPayload = Object.assign({}, payload || {});
    if (Array.isArray(normPayload.itemUids)) {
      normPayload.itemUids = normPayload.itemUids
        .map(function (u) { return Number(u); })
        .filter(function (n) { return Number.isSafeInteger(n) && n > 0; });
    }
    const body = async function () {
      if ((self.isTownOnlyActive() || self.inHardCombat()) && !self.isTownReady()) {
        const tw = await self.ensureTownReady(12000);
        if (!tw || !tw.ok) return { ok: false, error: "need_town", reason: "need_town" };
      }
      return await self.runMailMutation("/api/mail/send", normPayload, false);
    };
    if (window.__VLM_TOWN_RUNNER__ && typeof window.__VLM_TOWN_RUNNER__.run === "function") {
      return await window.__VLM_TOWN_RUNNER__.run(body, Object.assign({ skipChores: true }, opts || {}));
    }
    return await body();
  },
  getHkmpShardSnapshot: async function () {
    try {
      if (typeof o === "undefined" || !o || typeof NA !== "object" || !NA) {
        return { ok: false, error: "not_ready" };
      }
      const slotNow = typeof m0 === "undefined" ? "" : String(m0);
      if (window.localGameAuth && typeof localTradeApi === "function" && slotNow !== "") {
        const cached = (typeof shardExchangeAccount !== "undefined" && shardExchangeAccount && shardExchangeAccount.slot === slotNow && (Date.now() - shardExchangeAccount.at < 20000));
        if (!cached) {
          try {
            const sr = await localTradeApi("/api/equipment/shard-exchange?slot=" + encodeURIComponent(slotNow));
            if (sr && Number.isSafeInteger(sr.used) && Number.isSafeInteger(sr.day)) {
              shardExchangeAccount = {
                d: sr.day,
                n: sr.used,
                at: Date.now(),
                slot: slotNow,
                refusals: sr.refusals && typeof sr.refusals === "object" ? sr.refusals : {}
              };
            }
          } catch (_) {}
        }
      }
      const getGrp = (nm) => {
        try {
          const t = (typeof me !== "undefined" && me && typeof me.get === "function") ? me.get(nm) : null;
          return t ? (Number(t.grp) || 0) : 0;
        } catch (_) {
          return 0;
        }
      };
      const packRefused = typeof shardRefused === "function" ? String(shardRefused("pack-shards") || "") : "";
      const shards = [];
      const names = Object.keys(NA);
      for (let i = 0; i < names.length; i++) {
        const name = names[i];
        const count = typeof N === "function" ? (Number(N("shard", name)) || 0) : 0;
        if (count > 0) {
          shards.push({
            name: String(name),
            count: Math.floor(count),
            cost: Number(NA[name]) || 0,
            faction: typeof hkFactionName === "function" ? String(hkFactionName(name) || "") : "",
            grp: getGrp(name)
          });
        }
      }
      const inv = Array.isArray(o.inv) ? o.inv : [];
      const packed = [];
      for (let i = 0; i < inv.length; i++) {
        const it = inv[i];
        if (!it || !it.pack || it.pack.k !== "shard" || !it.pack.n) continue;
        const pName = String(it.pack.n);
        const pCnt = Math.max(0, Math.floor(Number(it.pack.c) || 0));
        if (pCnt <= 0) continue;
        const numUid = Number(it.uid);
        packed.push({
          uid: Number.isSafeInteger(numUid) && numUid > 0 ? numUid : it.uid,
          name: pName,
          count: pCnt,
          cost: Number(NA[pName]) || 0,
          faction: typeof hkFactionName === "function" ? String(hkFactionName(pName) || "") : "",
          grp: getGrp(pName),
          locked: Boolean(it.lock)
        });
      }
      const invUsed = inv.length;
      const invMax = typeof INV_MAX === "number" ? INV_MAX : 60;
      const facName = (typeof I === "object" && I && I[o.fac] && I[o.fac].n) ? String(I[o.fac].n) : "";
      return {
        ok: true,
        charName: String(o.name || ""),
        faction: facName,
        level: Number(o.lvl || o.lv || 0) || 0,
        shards: shards,
        packed: packed,
        invUsed: invUsed,
        invMax: invMax,
        freeSlots: Math.max(0, invMax - invUsed),
        packRefused: packRefused
      };
    } catch (err) {
      return { ok: false, error: String(err && err.message ? err.message : err) };
    }
  },
  packHkmpShards: async function (items, opts) {
    const self = this;
    const body = async function () {
      try {
        if (typeof o === "undefined" || !o || !Array.isArray(o.inv) || typeof m9 !== "function") {
          return { ok: false, error: "not_ready", packed: [], uids: [] };
        }
        if (self.isTownOnlyActive() && !self.isTownReady()) {
          const tw = await self.ensureTownReady(12000);
          if (!tw || !tw.ok) return { ok: false, error: "need_town", packed: [], uids: [] };
        }
        if (window.localGameStorage && window.localGameStorage.frozen) {
          return { ok: false, error: "frozen", packed: [], uids: [] };
        }
        if ((typeof localRewardBusy !== "undefined" && localRewardBusy) ||
            (typeof localRewardPending === "function" && localRewardPending())) {
          return { ok: false, error: "busy", packed: [], uids: [] };
        }
        const packRefused = typeof shardRefused === "function" ? String(shardRefused("pack-shards") || "") : "";
        if (packRefused) {
          return { ok: false, refused: true, error: packRefused, packed: [], uids: [] };
        }
        const list = Array.isArray(items) ? items : [];
        const maxInv = typeof INV_MAX === "number" ? INV_MAX : 60;
        const packed = [];
        const uids = [];
        let bagFull = false;
        let lastErr = "";
        for (let i = 0; i < list.length; i++) {
          const entry = list[i];
          if (!entry || !entry.name) continue;
          if (o.inv.length >= maxInv) {
            bagFull = true;
            break;
          }
          const name = String(entry.name);
          const have = typeof N === "function" ? (Number(N("shard", name)) || 0) : 0;
          const req = Math.floor(Number(entry.count) || have);
          const want = Math.min(have, 999, Math.max(0, req));
          if (want < 1) continue;
          const prevUids = new Set(o.inv.map((x) => x && String(x.uid)));
          const res = typeof localEquipmentCommand === "function"
            ? await localEquipmentCommand("pack-shards", [name, want], () => m9(name, want))
            : m9(name, want);
          if (!res || !res.ok) {
            lastErr = String((res && (res.msg || res.error)) || "pack_failed");
            break;
          }
          let found = o.inv.find((x) => x && x.pack && x.pack.k === "shard" && x.pack.n === name && !prevUids.has(String(x.uid)));
          if (!found) {
            for (let j = o.inv.length - 1; j >= 0; j--) {
              const cand = o.inv[j];
              if (cand && cand.pack && cand.pack.k === "shard" && cand.pack.n === name && !uids.includes(String(cand.uid))) {
                found = cand;
                break;
              }
            }
          }
          if (found) {
            const numUid = Number(found.uid);
            const uid = Number.isSafeInteger(numUid) && numUid > 0 ? numUid : found.uid;
            const cnt = Math.max(0, Math.floor(Number(found.pack.c) || want));
            packed.push({ uid: uid, name: name, count: cnt });
            uids.push(uid);
          }
          if (i + 1 < list.length) {
            await new Promise((r) => setTimeout(r, 120));
          }
        }
        return { ok: packed.length > 0 || !lastErr, packed: packed, uids: uids, bagFull: bagFull, error: lastErr };
      } catch (err) {
        return { ok: false, error: String(err && err.message ? err.message : err), packed: [], uids: [] };
      }
    };
    if (window.__VLM_TOWN_RUNNER__ && typeof window.__VLM_TOWN_RUNNER__.run === "function") {
      return await window.__VLM_TOWN_RUNNER__.run(body, Object.assign({ skipChores: true }, opts || {}));
    }
    return await body();
  },
  unpackHkmpShards: async function (opts) {
    const self = this;
    const body = async function () {
      try {
        if (typeof o === "undefined" || !o || !Array.isArray(o.inv) || typeof w9 !== "function") {
          return { ok: false, unpackedPacks: 0, unpackedShards: 0, items: [], error: "not_ready" };
        }
        if (self.isTownOnlyActive() && !self.isTownReady()) {
          const tw = await self.ensureTownReady(12000);
          if (!tw || !tw.ok) return { ok: false, unpackedPacks: 0, unpackedShards: 0, items: [], error: "need_town" };
        }
        if (window.localGameStorage && window.localGameStorage.frozen) {
          return { ok: false, unpackedPacks: 0, unpackedShards: 0, items: [], error: "frozen" };
        }
        if ((typeof localRewardBusy !== "undefined" && localRewardBusy) ||
            (typeof localRewardPending === "function" && localRewardPending())) {
          return { ok: false, unpackedPacks: 0, unpackedShards: 0, items: [], error: "busy" };
        }
        const uidFilter = (opts && Array.isArray(opts.uids))
          ? new Set(opts.uids.map(function (u) { return String(u); }))
          : null;
        const targets = o.inv.filter(function (x) {
          if (!x || !x.pack || x.pack.k !== "shard") return false;
          if (uidFilter && !uidFilter.has(String(x.uid))) return false;
          return true;
        });
        let unpackedPacks = 0;
        let unpackedShards = 0;
        const items = [];
        let lastErr = "";
        for (let i = 0; i < targets.length; i++) {
          const it = targets[i];
          const pName = String(it.pack.n || "");
          const pCnt = Math.max(0, Math.floor(Number(it.pack.c) || 0));
          const numUid = Number(it.uid);
          const openArg = Number.isSafeInteger(numUid) && numUid > 0 ? numUid : it.uid;
          const res = typeof localEquipmentCommand === "function"
            ? await localEquipmentCommand("open-shards", [openArg], () => w9(it))
            : w9(it);
          if (!res || !res.ok) {
            lastErr = String((res && (res.msg || res.error)) || "unpack_failed");
            break;
          }
          unpackedPacks++;
          unpackedShards += pCnt;
          items.push({ uid: openArg, name: pName, count: pCnt, wasLocked: Boolean(it.lock) });
          if (i + 1 < targets.length) {
            await new Promise((r) => setTimeout(r, 120));
          }
        }
        return {
          ok: unpackedPacks > 0 || !lastErr,
          unpackedPacks: unpackedPacks,
          unpackedShards: unpackedShards,
          items: items,
          error: lastErr
        };
      } catch (err) {
        return { ok: false, unpackedPacks: 0, unpackedShards: 0, items: [], error: String(err && err.message ? err.message : err) };
      }
    };
    if (window.__VLM_TOWN_RUNNER__ && typeof window.__VLM_TOWN_RUNNER__.run === "function") {
      return await window.__VLM_TOWN_RUNNER__.run(body, Object.assign({ skipChores: true }, opts || {}));
    }
    return await body();
  },
  runTownChores: async function (opts) {
    const self = this;
    const force = Boolean(opts && opts.force);
    if (opts && opts.skipChores) return { ok: true, skipped: true, reason: "skip_opt" };
    if (window.__VLM_TOWN_CHORES_RUNNING__) return { ok: true, skipped: true, reason: "running" };
    if (!force && (Date.now() - (window.__VLM_LAST_TOWN_CHORES_AT__ || 0) < 90000)) {
      return { ok: true, skipped: true, reason: "cooldown" };
    }
    if (typeof l === "undefined" || !l || !l.town || typeof o === "undefined" || !o || !Array.isArray(o.inv)) {
      return { ok: true, skipped: true, reason: "not_in_town" };
    }
    if (typeof self.isTownOnlyActive === "function" && self.isTownOnlyActive() &&
        typeof self.isTownReady === "function" && !self.isTownReady()) {
      return { ok: true, skipped: true, reason: "town_not_ready" };
    }
    if (typeof __vlmVuotAiMeta === "function" && __vlmVuotAiMeta().vaPreparing) {
      return { ok: true, skipped: true, reason: "va_preparing" };
    }
    if ((typeof self.busy === "function" && self.busy()) || (window.localGameStorage && window.localGameStorage.frozen)) {
      return { ok: true, skipped: true, reason: "busy" };
    }
    window.__VLM_TOWN_CHORES_RUNNING__ = true;
    const policy = (window.__VLM_TOWN_CHORES_POLICY__ && typeof window.__VLM_TOWN_CHORES_POLICY__ === "object")
      ? window.__VLM_TOWN_CHORES_POLICY__
      : {};
    const skipCats = new Set(Array.isArray(policy.skipCats) ? policy.skipCats.map(function (c) { return String(c || "").toLowerCase(); }) : []);
    const isMain = Boolean(policy.isMain);
    const out = { ok: true, merged: 0, sold: 0, unpackedPacks: 0, openedChests: 0, usedVlmt: 0, usedTtk: 0 };
    try {
      // 1. Xếp chồng
      try {
        if (typeof stackMergeSavings === "function" && !(typeof stackMergeBusy !== "undefined" && stackMergeBusy)) {
          const saving = Number(stackMergeSavings(o.inv)) || 0;
          if (saving > 0) {
            if (typeof localProgressionHoldEnabled === "function" && localProgressionHoldEnabled() && o.characterId && typeof localRewardAction === "function") {
              const mr = await localRewardAction("/api/progression/action", { slot: m0, characterId: o.characterId, action: "merge-stacks", args: [] });
              if (mr && mr.applied) out.merged = Number(mr.applied) || saving;
              if (typeof localProgressionRefresh === "function") try { localProgressionRefresh(); } catch (_) {}
            } else if (typeof stackMergeRun === "function") {
              stackMergeRun();
              out.merged = saving;
            }
          }
        }
      } catch (_) {}
      // 2. Bán đồ thừa
      try {
        const ga = window.__VLM_GAME_ACTIONS__;
        if (ga && typeof ga.sellTownTrash === "function") {
          const sr = await ga.sellTownTrash();
          if (sr && sr.ok && sr.sold > 0) out.sold = Number(sr.sold) || 0;
        }
      } catch (_) {}
      // 3. Mở gói mảnh HKMP (Main mở hết; acc phụ chỉ mở gói đúng phái của mình)
      try {
        if (policy.allowUnpackHkmp !== false && typeof w9 === "function") {
          const normFac = function (s) {
            return String(s || "").normalize("NFD").replace(/[\u0300-\u036f]/g, "").replace(/đ/g, "d").replace(/Đ/g, "D").toLowerCase().replace(/\s+/g, " ").trim();
          };
          const selfFac = normFac((typeof I === "object" && I && I[o.fac] && I[o.fac].n) ? I[o.fac].n : "");
          const uidsToOpen = [];
          for (let i = 0; i < o.inv.length; i++) {
            const it = o.inv[i];
            if (!it || !it.pack || it.pack.k !== "shard" || !it.pack.n) continue;
            if (isMain) {
              uidsToOpen.push(it.uid);
            } else if (selfFac && typeof hkFactionName === "function") {
              const pFac = normFac(hkFactionName(it.pack.n));
              if (pFac && pFac === selfFac) uidsToOpen.push(it.uid);
            }
          }
          if (uidsToOpen.length > 0) {
            const ur = await self.unpackHkmpShards({ uids: uidsToOpen, keepInTown: true, skipChores: true });
            out.unpackedPacks = Number(ur && ur.unpackedPacks) || 0;
          }
        }
      } catch (_) {}
      // 4. Mở rương ngựa (trừ khi acc phụ đang cấu hình dồn rngua về Main)
      try {
        const maxInv = typeof INV_MAX === "number" ? INV_MAX : 60;
        if (policy.allowOpenHorseChests !== false && !skipCats.has("rngua") && typeof E4 === "function" && (Number(E4("rngua")) || 0) > 0 && o.inv.length < maxInv) {
          const hr = await self.openHorseChests({ keepInTown: true, skipChores: true });
          out.openedChests = Number(hr && hr.opened) || 0;
        }
      } catch (_) {}
      // 5. Ăn Võ Lâm Mật Tịch & Tẩy Tủy Kinh (đủ cấp & chưa max; max thì bỏ qua)
      try {
        const canLevel = typeof Bt === "function" ? Boolean(Bt()) : false;
        if (canLevel && typeof O4 === "function" && typeof E4 === "function") {
          const bookKinds = ["vlmt", "ttk"];
          for (let bk = 0; bk < bookKinds.length; bk++) {
            const kind = bookKinds[bk];
            if (skipCats.has(kind)) continue;
            if (!O4(kind)) continue;
            let used = 0;
            for (let step = 0; step < 5; step++) {
              if (!O4(kind) || (Number(E4(kind)) || 0) <= 0) break;
              if (typeof localProgressionAuthority === "function" && localProgressionAuthority() && typeof localProgressionAction === "function") {
                const br = await localProgressionAction("shop-use", [kind]);
                if (!br) break;
              } else if (typeof C7 === "function") {
                C7(kind, 1);
              } else {
                break;
              }
              used++;
              await new Promise(function (r) { setTimeout(r, 150); });
            }
            if (kind === "vlmt") out.usedVlmt = used;
            else out.usedTtk = used;
          }
        }
      } catch (_) {}
      window.__VLM_LAST_TOWN_CHORES_AT__ = Date.now();
      return out;
    } finally {
      window.__VLM_TOWN_CHORES_RUNNING__ = false;
    }
  }
};

window.__VLM_REWARDS__ = {
  retryPending: async function () {
    try {
      if (typeof localRewardBusy !== "undefined" && localRewardBusy) return { ok: false, reason: "busy" };
      if (typeof localRewardPending !== "function") return { ok: false, reason: "no_fn" };
      const pending = localRewardPending();
      if (!pending) return { ok: true, none: true };
      if (typeof localRewardAction !== "function") return { ok: false, reason: "no_action" };
      const r = await localRewardAction("", {}, true);
      return { ok: Boolean(r) || !localRewardPending(), cleared: !localRewardPending() };
    } catch (err) {
      return {
        ok: false,
        cleared: typeof localRewardPending === "function" ? !localRewardPending() : false,
        error: String(err && err.message ? err.message : err)
      };
    }
  },
  openDongSonBox: async function (turn) {
    try {
      const p = typeof Q === "function" ? Q() : null;
      const used = (typeof localEventDailyItems === "function" && p) ? localEventDailyItems(p) : [];
      const arr = typeof mc !== "undefined" && Array.isArray(mc) ? mc : [];
      const t = (turn === undefined || turn === null) ? used.length : Number(turn);
      if (!Number.isInteger(t) || t < 0 || t >= arr.length || used.length !== t) {
        return { ok: false, reason: "bad_turn" };
      }
      const cost = Number(arr[t][0]) || 0;
      const tokens = Math.max(0, Number(p && p.stat && p.stat.tokens) || 0);
      if (tokens < cost) return { ok: false, reason: "not_enough_tokens" };
      if (typeof m0 !== "number") return { ok: false, reason: "no_slot" };
      if (typeof localRewardBusy !== "undefined" && localRewardBusy) return { ok: false, reason: "busy" };
      if (typeof localRewardPending === "function" && localRewardPending()) return { ok: false, reason: "pending" };
      if (typeof localEquipmentJobs !== "undefined" && localEquipmentJobs && localEquipmentJobs.size > 0) return { ok: false, reason: "equip_busy" };
      if (window.localGameStorage && window.localGameStorage.frozen) return { ok: false, reason: "frozen" };
      if (typeof localTownOnlyEnabled === "function" && localTownOnlyEnabled() && typeof localTownReady === "function" && !localTownReady()) return { ok: false, reason: "need_town" };
      if (typeof localRewardAction === "function") {
        localRewardAction.lastError = "";
        const r = await localRewardAction("/api/reward-wallet/event", { slot: m0, turn: t + 1 });
        const pAfter = typeof Q === "function" ? Q() : null;
        const usedAfter = (typeof localEventDailyItems === "function" && pAfter) ? localEventDailyItems(pAfter) : [];
        const okNow = Boolean(r) || usedAfter.length > t;
        return {
          ok: okNow,
          turn: t,
          cost: cost,
          result: r || null,
          reason: okNow ? "" : String((localRewardAction && localRewardAction.lastError) || "action_failed")
        };
      }
      return { ok: false, reason: "no_fn" };
    } catch (err) {
      return { ok: false, error: String(err && err.message ? err.message : err) };
    }
  },
  exchangeEventToken: async function (index) {
    try {
      const idx = Number(index);
      if (!Number.isInteger(idx) || idx < 0) return { ok: false, reason: "bad_index" };
      if (typeof m0 !== "number") return { ok: false, reason: "no_slot" };
      if (typeof localRewardBusy !== "undefined" && localRewardBusy) return { ok: false, reason: "busy" };
      if (typeof localRewardPending === "function" && localRewardPending()) return { ok: false, reason: "pending" };
      if (typeof localEquipmentJobs !== "undefined" && localEquipmentJobs && localEquipmentJobs.size > 0) return { ok: false, reason: "equip_busy" };
      if (window.localGameStorage && window.localGameStorage.frozen) return { ok: false, reason: "frozen" };
      if (typeof localRewardAction === "function") {
        const r = await localRewardAction("/api/reward-wallet/event", { slot: m0, item: idx });
        return { ok: Boolean(r) };
      }
      return { ok: false, reason: "no_fn" };
    } catch (err) {
      return { ok: false, error: String(err && err.message ? err.message : err) };
    }
  },
  contributeChristmasTree: async function (amount, seasonId) {
    try {
      const amt = Math.floor(Number(amount) || 0);
      if (!Number.isSafeInteger(amt) || amt < 1) return { ok: false, reason: "bad_amount" };
      const bridge = window.__VLM_CHRISTMAS__;
      if (!bridge || typeof bridge.runAction !== "function") return { ok: false, reason: "no_bridge" };
      return await bridge.runAction({ action: "contribute", amount: amt }, seasonId || "christmas-2026", false);
    } catch (err) {
      return { ok: false, error: String(err && err.message ? err.message : err) };
    }
  }
};

window.__VLM_CHRISTMAS__ = {
  getContext: function () {
    const auth = window.localGameAuth;
    const storage = window.localGameStorage;
    if (!auth || !auth.user || auth.user.id == null || !storage || typeof o === "undefined" || !o || !o.fac || typeof m0 !== "number") {
      return { ok: false, reason: "not_ready" };
    }
    if (typeof localTradeApi !== "function") {
      return { ok: false, reason: "no_api" };
    }
    const key = "vltk_christmas_pending:" + auth.user.id + ":" + storage.generation;
    const rawPending = localStorage.getItem(key);
    let pendingSlot = null;
    if (rawPending) {
      try {
        const parsed = JSON.parse(rawPending);
        if (parsed && parsed.payload && Number.isInteger(parsed.payload.slot)) {
          pendingSlot = parsed.payload.slot;
        }
      } catch (_) {}
    }
    const modal = document.getElementById("modal");
    const panelOpen = Boolean(document.getElementById("christmasPanel") && modal && !modal.classList.contains("hidden"));
    const rewardBusy = Boolean(
      (typeof localRewardBusy !== "undefined" && localRewardBusy) ||
      (typeof localRewardPending === "function" && localRewardPending()) ||
      storage.frozen
    );
    return {
      ok: true,
      slot: m0,
      accountId: auth.user.id,
      generation: storage.generation,
      pendingKey: key,
      hasPending: Boolean(rawPending),
      pendingSlot: pendingSlot,
      panelOpen: panelOpen,
      rewardBusy: rewardBusy
    };
  },
  fetchState: async function () {
    const ctx = this.getContext();
    if (!ctx.ok) return ctx;
    try {
      const data = await localTradeApi("/api/events/christmas/state");
      if (!data || data.seasonId !== "christmas-2026") {
        return { ok: false, reason: "invalid_state" };
      }
      return { ok: true, state: data, slot: ctx.slot, receivedAt: performance.now() };
    } catch (err) {
      return { ok: false, error: String(err && err.message ? err.message : err) };
    }
  },
  runAction: async function (actionPayload, seasonId, retryPendingOnly) {
    const ctx = this.getContext();
    if (!ctx.ok) return ctx;
    if (ctx.panelOpen) return { ok: false, reason: "panel_open" };
    if (ctx.rewardBusy) return { ok: false, reason: "reward_busy" };
    if (window.__vlmChristmasActionBusy) return { ok: false, reason: "busy" };
    const key = ctx.pendingKey;
    const existingRaw = localStorage.getItem(key);
    let operation = null;
    if (existingRaw) {
      if (!retryPendingOnly) return { ok: false, reason: "pending_exists" };
      try {
        operation = JSON.parse(existingRaw);
      } catch (_) {
        return { ok: false, reason: "pending_corrupt" };
      }
      if (!operation || operation.url !== "/api/events/christmas/action" || !operation.payload ||
          operation.payload.accountId !== ctx.accountId || operation.payload.generation !== ctx.generation ||
          operation.payload.slot !== ctx.slot || typeof operation.payload.requestId !== "string") {
        return { ok: false, reason: "pending_mismatch" };
      }
    } else {
      if (retryPendingOnly) return { ok: false, reason: "no_pending" };
      if (!window.crypto || typeof window.crypto.randomUUID !== "function") {
        return { ok: false, reason: "no_uuid" };
      }
      operation = {
        url: "/api/events/christmas/action",
        payload: {
          ...actionPayload,
          slot: ctx.slot,
          accountId: ctx.accountId,
          generation: ctx.generation,
          seasonId: seasonId || "christmas-2026",
          requestId: window.crypto.randomUUID()
        }
      };
      localStorage.setItem(key, JSON.stringify(operation));
    }
    window.__vlmChristmasActionBusy = true;
    let acknowledged = false;
    try {
      const result = await localTradeApi(operation.url, {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify(operation.payload)
      });
      if (!result || result.ok !== true || result.action !== operation.payload.action) {
        throw Object.assign(new Error("Máy chủ chưa xác nhận kết quả."), { uncertain: true });
      }
      acknowledged = true;
      if (localStorage.getItem(key) === JSON.stringify(operation)) {
        localStorage.removeItem(key);
      }
      return { ok: true, result: result };
    } catch (err) {
      if (!err?.uncertain && !acknowledged) {
        try {
          if (localStorage.getItem(key) === JSON.stringify(operation)) {
            localStorage.removeItem(key);
          }
        } catch (_) {}
      }
      return {
        ok: false,
        uncertain: Boolean(err?.uncertain || acknowledged),
        error: String(err && err.message ? err.message : err)
      };
    } finally {
      window.__vlmChristmasActionBusy = false;
    }
  }
};

window.__VLM_GOLDEN_HARVEST__ = {
  getContext: function () {
    const auth = window.localGameAuth;
    const storage = window.localGameStorage;
    if (!auth || !auth.user || auth.user.id == null || !storage || typeof o === "undefined" || !o || !o.characterId || typeof m0 !== "number") {
      return { ok: false, reason: "not_ready" };
    }
    if (typeof localTradeApi !== "function" || typeof localTradePost !== "function") {
      return { ok: false, reason: "no_api" };
    }
    const modal = document.getElementById("modal");
    const panelOpen = Boolean(document.getElementById("goldenHarvestPanel") && modal && !modal.classList.contains("hidden"));
    const rewardBusy = Boolean(
      (typeof localRewardBusy !== "undefined" && localRewardBusy) ||
      (typeof localRewardPending === "function" && localRewardPending()) ||
      (typeof localEquipmentJobs !== "undefined" && localEquipmentJobs && localEquipmentJobs.size > 0) ||
      storage.frozen ||
      storage.pending > 0
    );
    return {
      ok: true,
      slot: m0,
      accountId: auth.user.id,
      generation: storage.generation,
      characterId: o.characterId,
      charName: String(o.name || ""),
      knb: Math.max(0, Math.trunc(Number(o.knb) || 0)),
      panelOpen: panelOpen,
      rewardBusy: rewardBusy
    };
  },
  fetchState: async function () {
    const ctx = this.getContext();
    if (!ctx.ok) return ctx;
    try {
      const data = await localTradeApi("/api/events/golden-harvest/state");
      if (!data || typeof data.phase !== "string" || !Number.isSafeInteger(data.serverNow)) {
        return { ok: false, reason: "invalid_state" };
      }
      return { ok: true, state: data, slot: ctx.slot, characterId: ctx.characterId, knb: ctx.knb, receivedAt: Date.now() };
    } catch (err) {
      return { ok: false, error: String(err && err.message ? err.message : err) };
    }
  },
  runAction: async function (action, fields, seasonId) {
    const ctx = this.getContext();
    if (!ctx.ok) return ctx;
    if (ctx.panelOpen) return { ok: false, reason: "panel_open" };
    if (window.__vlmGhActionBusy) return { ok: false, reason: "busy" };
    window.__vlmGhActionBusy = true;
    try {
      const done = await localTradePost("/api/events/golden-harvest/action", {
        seasonId: seasonId,
        accountId: ctx.accountId,
        generation: ctx.generation,
        slot: ctx.slot,
        characterId: ctx.characterId,
        action: action,
        ...(fields || {})
      });
      return { ok: true, state: done && done.state ? done.state : null, result: done && done.result ? done.result : null };
    } catch (err) {
      return { ok: false, error: String(err && err.message ? err.message : err) };
    } finally {
      window.__vlmGhActionBusy = false;
    }
  },
  runSynced: async function (subUrl, fields, seasonId) {
    const ctx = this.getContext();
    if (!ctx.ok) return ctx;
    if (ctx.panelOpen) return { ok: false, reason: "panel_open" };
    if (typeof l === "undefined" || !l || !l.town) return { ok: false, reason: "need_town" };
    if (ctx.rewardBusy || typeof localRewardAction !== "function") return { ok: false, reason: "reward_busy" };
    if (window.__vlmGhActionBusy) return { ok: false, reason: "busy" };
    window.__vlmGhActionBusy = true;
    try {
      localRewardAction.lastError = "";
      const done = await localRewardAction("/api/events/golden-harvest/" + subUrl, {
        seasonId: seasonId,
        slot: ctx.slot,
        characterId: ctx.characterId,
        action: subUrl,
        ...(fields || {})
      });
      if (!done) {
        return { ok: false, error: String(localRewardAction.lastError || "synced_failed") };
      }
      return { ok: true, state: done.state || null, result: done.result || null };
    } catch (err) {
      return { ok: false, error: String(err && err.message ? err.message : err) };
    } finally {
      window.__vlmGhActionBusy = false;
    }
  }
};

window.__VLM_TANG_KIM_COC__ = {
  isInside: function () {
    return Boolean(typeof tangKimCoc !== "undefined" && tangKimCoc && typeof tangKimCoc.inside === "function" && tangKimCoc.inside());
  },
  getContext: function () {
    const auth = window.localGameAuth;
    const storage = window.localGameStorage;
    if (!auth || !auth.user || auth.user.id == null || !storage || typeof o === "undefined" || !o || !o.characterId || typeof m0 !== "number") {
      return { ok: false, reason: "not_ready" };
    }
    if (typeof localTradeApi !== "function") return { ok: false, reason: "no_api" };
    const rewardBusy = Boolean(
      (typeof localRewardBusy !== "undefined" && localRewardBusy) ||
      (typeof localRewardPending === "function" && localRewardPending()) ||
      (typeof localEquipmentJobs !== "undefined" && localEquipmentJobs && localEquipmentJobs.size > 0) ||
      storage.frozen ||
      storage.pending > 0
    );
    return {
      ok: true,
      slot: m0,
      accountId: auth.user.id,
      generation: storage.generation,
      characterId: o.characterId,
      knb: Math.max(0, Math.trunc(Number(o.knb) || 0)),
      lvl: Math.max(1, Math.trunc(Number(o.lvl) || 1)),
      inside: this.isInside(),
      rewardBusy: rewardBusy
    };
  },
  getStatus: async function () {
    const ctx = this.getContext();
    if (!ctx.ok) return ctx;
    try {
      const res = await localTradeApi("/api/tang-kim-coc/status", {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({ accountId: ctx.accountId, generation: ctx.generation, slot: ctx.slot })
      });
      if (!res || res.ok !== true) return { ok: false, reason: "status_failed" };
      return { ok: true, status: res, knb: ctx.knb, lvl: ctx.lvl, inside: this.isInside() };
    } catch (err) {
      return { ok: false, error: String(err && err.message ? err.message : err) };
    }
  },
  buy: async function () {
    const ctx = this.getContext();
    if (!ctx.ok) return ctx;
    if (typeof l === "undefined" || !l || !l.town) return { ok: false, reason: "need_town" };
    if (ctx.rewardBusy) return { ok: false, reason: "tx_busy" };
    if (typeof localRewardAction !== "function") return { ok: false, reason: "no_fn" };
    try {
      const r = await localRewardAction("/api/tang-kim-coc/buy", { slot: ctx.slot });
      return { ok: Boolean(r), result: r || null };
    } catch (err) {
      return { ok: false, error: String(err && err.message ? err.message : err) };
    }
  },
  enter: async function () {
    const ctx = this.getContext();
    if (!ctx.ok) return ctx;
    if (ctx.rewardBusy) return { ok: false, reason: "tx_busy" };
    try {
      const reqId = (window.crypto && typeof window.crypto.randomUUID === "function") ? window.crypto.randomUUID() : ("tkc-" + Date.now());
      await localTradeApi("/api/tang-kim-coc/enter", {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({ accountId: ctx.accountId, generation: ctx.generation, slot: ctx.slot, requestId: reqId })
      });
      if (typeof o !== "undefined" && o) o.autoMap = true;
      const away = (typeof o !== "undefined" && o && (o.mode || "farm") !== "farm") || (typeof l !== "undefined" && l && l.town);
      if (away && typeof On === "function" && typeof Ue === "function") {
        o.mode = "farm";
        await On(Ue(), "Tàng Kim Cốc");
      } else if (typeof localEquipmentSourceCommand === "function") {
        await localEquipmentSourceCommand("sync");
      }
      return { ok: true, inside: this.isInside() };
    } catch (err) {
      return { ok: false, error: String(err && err.message ? err.message : err) };
    }
  },
  leave: async function () {
    const ctx = this.getContext();
    if (!ctx.ok) return ctx;
    try {
      const reqId = (window.crypto && typeof window.crypto.randomUUID === "function") ? window.crypto.randomUUID() : ("tkc-" + Date.now());
      await localTradeApi("/api/tang-kim-coc/leave", {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({ accountId: ctx.accountId, generation: ctx.generation, slot: ctx.slot, requestId: reqId })
      });
      if (typeof localEquipmentSourceCommand === "function") await localEquipmentSourceCommand("sync");
      return { ok: true, inside: this.isInside() };
    } catch (err) {
      return { ok: false, error: String(err && err.message ? err.message : err) };
    }
  }
};

var __vlmCaptureScrolls = function (selectors) {
  const saved = [];
  for (const sel of selectors) {
    const el = document.querySelector(sel);
    if (el && el.scrollTop > 0) saved.push([el, el.scrollTop]);
  }
  return saved;
};
var __vlmRestoreScrolls = function (saved) {
  for (const [el, top] of saved) {
    if (el && el.isConnected) el.scrollTop = top;
  }
};
""".trimIndent()

        val tdCombatAnchor =
            "  l.atkT = Math.max(0, (l.atkT || 0) - A);\n" +
            "  (${'$'}1() && Ah(A),"
        val tdCombatRepl =
            "  l.atkT = Math.max(0, (l.atkT || 0) - A);\n" +
            "  __vlmTowerKiteStep(A);\n" +
            "  if (typeof __vlmVuotAiCombatStep === \"function\") __vlmVuotAiCombatStep(A);\n" +
            "  (${'$'}1() && Ah(A),"
        val rDAnchor = "var rD = function () {"

        if (patched.contains(tdCombatAnchor) && patched.contains(rDAnchor)) {
            patched = patched.replace(rDAnchor, towerKiteHelper + "\n" + buffBridgeHelper + "\n" + rDAnchor)
            patched = patched.replace(tdCombatAnchor, tdCombatRepl)
        }
        val nPMountAnchor = "  !l.mounted && !n && (v.moving || l.town) && Ka(!0, !0);"
        val nPMountRepl = "  !l.mounted && !n && (v.moving || l.town) && !__vlmBlockTowerMount() && Ka(!0, !0);"
        if (patched.contains(nPMountAnchor)) {
            patched = patched.replace(nPMountAnchor, nPMountRepl)
        }
        val oDMountAnchor = "  if (a > e.rad + 300 && S3()) Ka(!0, !0);"
        val oDMountRepl = "  if (a > e.rad + 300 && S3() && !__vlmBlockTowerMount()) Ka(!0, !0);"
        if (patched.contains(oDMountAnchor)) {
            patched = patched.replace(oDMountAnchor, oDMountRepl)
        }
        val ogDaTauAnchor =
            "  const n = nA();\n" +
            "  if (\n" +
            "    (o.lvl >= kA && n.today >= Qe() && o.autoLdt !== !1 && N(\"misc\", \"ldt\") > 0 && f2(!0),\n" +
            "    o.lvl >= kA && n.today < Qe())\n" +
            "  ) {"
        val ogDaTauRepl =
            "  const n = nA();\n" +
            "  if (\n" +
            "    !window.__VLM_BLOCK_DATAU__ &&\n" +
            "    (o.lvl >= kA && n.today >= Qe() && o.autoLdt !== !1 && N(\"misc\", \"ldt\") > 0 && f2(!0),\n" +
            "    o.lvl >= kA && n.today < Qe())\n" +
            "  ) {"
        if (patched.contains(ogDaTauAnchor)) {
            patched = patched.replace(ogDaTauAnchor, ogDaTauRepl)
        }
        val tdAuthAnchor =
            "  if (!prediction && typeof localEquipmentSourceAuthoritative === \"function\" && localEquipmentSourceAuthoritative()) {\n" +
            "    localEquipmentSourceFrame(A);\n" +
            "    return;\n" +
            "  }"
        val tdAuthRepl =
            "  if (!prediction && typeof localEquipmentSourceAuthoritative === \"function\" && localEquipmentSourceAuthoritative()) {\n" +
            "    if (typeof __vlmTowerKiteStep === \"function\") __vlmTowerKiteStep(A);\n" +
            "    localEquipmentSourceFrame(A);\n" +
            "    return;\n" +
            "  }"
        if (patched.contains(tdAuthAnchor)) {
            patched = patched.replace(tdAuthAnchor, tdAuthRepl)
        }

        val dprAnchor = "  const requested = Math.min(2, window.devicePixelRatio || 1) * ${'$'}8();"
        val dprRepl = "  const requested = Math.min(window.__VLM_DPR_CAP__ || 1.25, window.devicePixelRatio || 1) * ${'$'}8();"
        if (patched.contains(dprAnchor)) {
            patched = patched.replace(dprAnchor, dprRepl)
        }

        val drawFnAnchor = "var D_ = function (A) {"
        val drawFnRepl = "var D_ = function (A) {\n  if (window.__VLM_SKIP_DRAW__) return;"
        if (patched.contains(drawFnAnchor)) {
            patched = patched.replace(drawFnAnchor, drawFnRepl)
        }

        val rebirthAuraDefAnchor = "rebirthAura = c => {"
        val rebirthAuraDefRepl = "rebirthAura = c => {\n    if (window.__VLM_SKIP_DRAW__) return;"
        if (patched.contains(rebirthAuraDefAnchor)) {
            patched = patched.replace(rebirthAuraDefAnchor, rebirthAuraDefRepl)
        }

        val rebirthAuraCallAnchor = "typeof rebirthAura === \"function\" && rebirthAura(n);"
        val rebirthAuraCallRepl = "typeof rebirthAura === \"function\" && !window.__VLM_SKIP_DRAW__ && rebirthAura(n);"
        if (patched.contains(rebirthAuraCallAnchor)) {
            patched = patched.replace(rebirthAuraCallAnchor, rebirthAuraCallRepl)
        }

        val sourceLootAnchor =
            "  if (result.equipmentIds.length) {\n" +
            "    localEquipmentRun(\"source-loot\", async () => {\n" +
            "      await localEquipmentAutoEquip();\n" +
            "      await localEquipmentLoot(true, false, true);\n" +
            "      await localEquipmentAutoFuse(true);\n" +
            "      await localEquipmentAutoStable();\n" +
            "      await localEquipmentAutoJunk();\n" +
            "    });\n" +
            "  }"
        val sourceLootRepl =
            "  if (result.equipmentIds.length) {\n" +
            "    localEquipmentRun(\"source-loot\", async () => {\n" +
            "      window.__vlmBgLootDepth = (window.__vlmBgLootDepth || 0) + 1;\n" +
            "      try {\n" +
            "        await localEquipmentAutoEquip();\n" +
            "        await localEquipmentLoot(true, false, true);\n" +
            "        await localEquipmentAutoFuse(true);\n" +
            "        await localEquipmentAutoStable();\n" +
            "        await localEquipmentAutoJunk();\n" +
            "      } finally {\n" +
            "        window.__vlmBgLootDepth = Math.max(0, (window.__vlmBgLootDepth || 1) - 1);\n" +
            "      }\n" +
            "    });\n" +
            "  }"
        if (patched.contains(sourceLootAnchor)) {
            patched = patched.replace(sourceLootAnchor, sourceLootRepl)
        }

        val anAnchor =
            "var An = function () {\n" +
            "  renderLootInventory();\n" +
            "};"
        val anRepl =
            "var An = function () {\n" +
            "  const __s = typeof __vlmCaptureScrolls === \"function\" ? __vlmCaptureScrolls([\"#panel\", \"#u2bagw\", \"#t-inv\"]) : [];\n" +
            "  renderLootInventory();\n" +
            "  if (typeof __vlmRestoreScrolls === \"function\") __vlmRestoreScrolls(__s);\n" +
            "};"
        if (patched.contains(anAnchor)) {
            patched = patched.replace(anAnchor, anRepl)
        }

        val vAnchor =
            "var V = function () {\n" +
            "  (typeof cg == \"function\" && cg(),\n" +
            "    o.fac &&\n" +
            "      (l.dirty && D0(),\n" +
            "      { log: yv, char: Bs, skill: Zn, inv: An, forge: ll, quest: m2, more: Ao }[PA](),\n" +
            "      PA !== \"inv\" && typeof dn == \"function\" && dn() && ((R = !1), An()),\n" +
            "      qA(),\n" +
            "      _s()));\n" +
            "};"
        val vRepl =
            "var V = function () {\n" +
            "  typeof cg == \"function\" && cg();\n" +
            "  if (!o.fac) return;\n" +
            "  l.dirty && D0();\n" +
            "  const __bgLoot = (window.__vlmBgLootDepth || 0) > 0;\n" +
            "  if (__bgLoot && PA !== \"inv\" && PA !== \"char\") {\n" +
            "    if (typeof dn == \"function\" && dn()) R = !0;\n" +
            "  } else {\n" +
            "    const __s = typeof __vlmCaptureScrolls === \"function\" ? __vlmCaptureScrolls([\"#panel\", \"#t-\" + PA, \"#u2bagw\"]) : [];\n" +
            "    ({ log: yv, char: Bs, skill: Zn, inv: An, forge: ll, quest: m2, more: Ao }[PA]());\n" +
            "    PA !== \"inv\" && typeof dn == \"function\" && dn() && ((R = !1), An());\n" +
            "    if (typeof __vlmRestoreScrolls === \"function\") __vlmRestoreScrolls(__s);\n" +
            "  }\n" +
            "  qA();\n" +
            "  _s();\n" +
            "};"
        if (patched.contains(vAnchor)) {
            patched = patched.replace(vAnchor, vRepl)
        }

        val pInvAnchor = "R && (PA === \"inv\" || (typeof dn == \"function\" && dn())) && An());"
        val pInvRepl = "R && (PA === \"inv\" || (typeof dn == \"function\" && dn())) && (performance.now() - (window.__vlmLastAnAt || 0) >= 350) && ((window.__vlmLastAnAt = performance.now()), An()));"
        if (patched.contains(pInvAnchor)) {
            patched = patched.replace(pInvAnchor, pInvRepl)
        }

        val tradeApiAnchor =
            "var localTradeApi = async function (url, options) {\n" +
            "  const attempts = options && options.method === \"POST\" ? 2 : 1;\n" +
            "  for (let attempt = 0; attempt < attempts; attempt++) {\n" +
            "    let response;\n" +
            "    try {\n" +
            "      response = await fetch(url, {\n" +
            "        cache: \"no-store\",\n" +
            "        credentials: \"same-origin\",\n" +
            "        signal: AbortSignal.timeout(10000),\n" +
            "        ...options,\n" +
            "      });\n" +
            "    } catch (error) {\n" +
            "      if (attempt + 1 < attempts) continue;\n" +
            "      const message = error && error.name === \"TimeoutError\" ? \"Máy chủ phản hồi quá chậm\" : String(error && error.message || error);\n" +
            "      throw Object.assign(new Error(message), { uncertain: !!(options && options.method === \"POST\") });\n" +
            "    }\n" +
            "    let result;\n" +
            "    try {\n" +
            "      result = await response.json();\n" +
            "    } catch {\n" +
            "      throw Object.assign(new Error(\"Phản hồi máy chủ không hợp lệ.\"), { uncertain: !!(options && options.method === \"POST\") });\n" +
            "    }\n" +
            "    if (!response.ok)\n" +
            "      throw Object.assign(new Error(result.error || `HTTP ${'$'}{response.status}`), { uncertain: response.status >= 500 });\n" +
            "    return result;\n" +
            "  }\n" +
            "  throw new Error(\"Không thể kết nối máy chủ.\");\n" +
            "};"
        val tradeApiAnchorV622 = tradeApiAnchor.replace(
            "      throw Object.assign(new Error(result.error || `HTTP ${'$'}{response.status}`), { uncertain: response.status >= 500 });",
            "      throw Object.assign(new Error(result.error || `HTTP ${'$'}{response.status}`),\n        { uncertain: response.status >= 500, status: response.status });"
        )
        val tradeApiRepl =
            "var localTradeApi = async function (url, options) {\n" +
            "  const isPost = Boolean(options && options.method === \"POST\");\n" +
            "  const retryablePost = isPost && (typeof url === \"string\") && (\n" +
            "    url.indexOf(\"/api/equipment/sources\") === 0 || url.indexOf(\"/api/storage\") === 0 ||\n" +
            "    (options && typeof options.body === \"string\" && options.body.indexOf(\"\\\"requestId\\\"\") >= 0)\n" +
            "  );\n" +
            "  const attempts = isPost ? (retryablePost ? 4 : 1) : 4;\n" +
            "  for (let attempt = 0; attempt < attempts; attempt++) {\n" +
            "    let response;\n" +
            "    try {\n" +
            "      response = await fetch(url, {\n" +
            "        cache: \"no-store\",\n" +
            "        credentials: \"same-origin\",\n" +
            "        signal: AbortSignal.timeout(isPost ? 20000 : 15000),\n" +
            "        ...options,\n" +
            "      });\n" +
            "    } catch (error) {\n" +
            "      if (attempt + 1 < attempts) {\n" +
            "        await new Promise((r) => setTimeout(r, 900 * (attempt + 1)));\n" +
            "        continue;\n" +
            "      }\n" +
            "      const message = error && error.name === \"TimeoutError\" ? \"Máy chủ phản hồi quá chậm\" : String(error && error.message || error);\n" +
            "      throw Object.assign(new Error(message), { uncertain: isPost });\n" +
            "    }\n" +
            "    if ([502, 503, 504].includes(response.status) && attempt + 1 < attempts && (!isPost || retryablePost)) {\n" +
            "      await new Promise((r) => setTimeout(r, 900 * (attempt + 1)));\n" +
            "      continue;\n" +
            "    }\n" +
            "    let result;\n" +
            "    try {\n" +
            "      result = await response.json();\n" +
            "    } catch {\n" +
            "      if (attempt + 1 < attempts && (!isPost || retryablePost)) {\n" +
            "        await new Promise((r) => setTimeout(r, 900 * (attempt + 1)));\n" +
            "        continue;\n" +
            "      }\n" +
            "      throw Object.assign(new Error(\"Phản hồi máy chủ không hợp lệ.\"), { uncertain: isPost });\n" +
            "    }\n" +
            "    if (!response.ok)\n" +
            "      throw Object.assign(new Error(result.error || `HTTP ${'$'}{response.status}`), { uncertain: response.status >= 500, status: response.status });\n" +
            "    return result;\n" +
            "  }\n" +
            "  throw new Error(\"Không thể kết nối máy chủ.\");\n" +
            "};"
        if (patched.contains(tradeApiAnchorV622)) {
            patched = patched.replace(tradeApiAnchorV622, tradeApiRepl)
        } else if (patched.contains(tradeApiAnchor)) {
            patched = patched.replace(tradeApiAnchor, tradeApiRepl)
        }

        val preloadPrepareAnchor =
            "  prepare: async function () {\n" +
            "    if (!window.localGameLoading) return;\n" +
            "    await window.localGameLoading.preload(this);\n" +
            "    window.localGameLoading.finish();\n" +
            "  },"
        val preloadPrepareRepl =
            "  prepare: async function () {\n" +
            "    if (!window.localGameLoading) return;\n" +
            "    if (window.__VLM_SKIP_DRAW__) { window.localGameLoading.finish(); return; }\n" +
            "    await window.localGameLoading.preload(this);\n" +
            "    window.localGameLoading.finish();\n" +
            "  },"
        if (patched.contains(preloadPrepareAnchor)) {
            patched = patched.replace(preloadPrepareAnchor, preloadPrepareRepl)
        }

        val preloadCollectAnchor =
            "  collect: function () {\n" +
            "    const urls = new Set(Object.keys(of));"
        val preloadCollectRepl =
            "  collect: function () {\n" +
            "    if (window.__VLM_SKIP_DRAW__) return [];\n" +
            "    const urls = new Set(Object.keys(of));"
        if (patched.contains(preloadCollectAnchor)) {
            patched = patched.replace(preloadCollectAnchor, preloadCollectRepl)
        }

        val sharedGoldSellAnchor =
            "var lootSharedGoldSellable = item =>\n" +
            "  WA().autoSellSharedGold === true && autoLootEquipment(item) && !lootAlwaysProtected(item) &&\n" +
            "  autoLootCommonGold(item) && [32,33,35,36,37,38].includes(item.set.grp);"
        val sharedGoldSellRepl =
            "var __vlmShouldKeepGoldSetPiece = function (item) {\n" +
            "  try {\n" +
            "    const keys = window.__VLM_PROTECT_GOLD_SET_KEYS__;\n" +
            "    if (!Array.isArray(keys) || !keys.length) return false;\n" +
            "    if (typeof goldSetOf !== \"function\" || typeof goldSetRefusal !== \"function\") return false;\n" +
            "    const set = goldSetOf(item);\n" +
            "    if (!set || !keys.includes(set.key)) return false;\n" +
            "    if (item.lock || (Number(item.enh) || 0) > 0) return false;\n" +
            "    const rej = window.__VLM_GOLD_SET_REJECTED__;\n" +
            "    const eid = String(item.equipmentId || item.uid || \"\");\n" +
            "    if (rej && eid && rej.has(eid)) return false;\n" +
            "    const inv = Array.isArray(o && o.inv) ? o.inv : [];\n" +
            "    const validCopies = inv.filter(x => x && goldSetOf(x) === set && x.n === item.n && !goldSetRefusal(x) && !(rej && rej.has(String(x.equipmentId || x.uid || \"\"))));\n" +
            "    if (!inv.includes(item)) return validCopies.length === 0;\n" +
            "    return validCopies.length > 0 && validCopies[0] === item;\n" +
            "  } catch { return false; }\n" +
            "};\n" +
            "var lootSharedGoldSellable = item =>\n" +
            "  WA().autoSellSharedGold === true && autoLootEquipment(item) && !lootAlwaysProtected(item) &&\n" +
            "  autoLootCommonGold(item) && [32,33,35,36,37,38].includes(item.set.grp) && !__vlmShouldKeepGoldSetPiece(item);"
        if (patched.contains(sharedGoldSellAnchor)) {
            patched = patched.replace(sharedGoldSellAnchor, sharedGoldSellRepl)
        }

        val towerCapAnchor = "var towerDailyCapNotice = function (outcome) {"
        val towerCapRepl =
            "var towerDailyCapNotice = function (outcome) {\n" +
            "  try {\n" +
            "    const __msgs = outcome && Array.isArray(outcome.messages) ? outcome.messages : [];\n" +
            "    const __capMsg = __msgs.find(function (msg) { return String(msg || \"\").indexOf(\"đã nhận thưởng lần đầu đủ\") >= 0; });\n" +
            "    const __easeDoneMsg = __msgs.find(function (msg) { return String(msg || \"\").indexOf(\"🎫 Đã leo hết\") >= 0; });\n" +
            "    const __day = new Date(Date.now() + 7 * 3600000).toISOString().slice(0, 10);\n" +
            "    const __cid = String((typeof o !== \"undefined\" && o && (o.characterId || o.name)) || \"default\");\n" +
            "    if (__capMsg) {\n" +
            "      const __m = String(__capMsg).match(/đã nhận thưởng lần đầu đủ\\s*([\\d.,]+)/i);\n" +
            "      const __parsedCap = __m ? Number(__m[1].replace(/[.,]/g, \"\")) : 0;\n" +
            "      const __rec = { cid: __cid, count: (__parsedCap > 0 ? __parsedCap : 500), day: __day, at: Date.now() };\n" +
            "      window.__VLM_TOWER_DAILY_CAPPED__ = __rec;\n" +
            "      localStorage.setItem(\"vlm_tower_srv_cap_v1_\" + __cid, JSON.stringify(__rec));\n" +
            "    }\n" +
            "    if (__easeDoneMsg) {\n" +
            "      window.__VLM_TOWER_EASE_DONE__ = { cid: __cid, day: __day, at: Date.now() };\n" +
            "    }\n" +
            "    for (const __rawMsg of __msgs) {\n" +
            "      const __plain = String(__rawMsg || \"\").replace(/<[^>]+>/g, \" \").replace(/\\s+/g, \" \").trim();\n" +
            "      if (__plain.indexOf(\"Mảnh \") < 0 || /không nhận mảnh/i.test(__plain)) continue;\n" +
            "      const __sm = __plain.match(/(Mảnh\\s+[^(\\n,•·]+?)(?:\\s*\\(\\d+\\/\\d+\\)|\\s*${'$'})/i);\n" +
            "      if (__sm && __sm[1]) {\n" +
            "        const __sName = __sm[1].trim();\n" +
            "        const __sKey = \"vlm_daily_shards_v1_\" + __cid;\n" +
            "        let __list = [];\n" +
            "        try {\n" +
            "          const __old = JSON.parse(localStorage.getItem(__sKey) || \"null\");\n" +
            "          if (__old && __old.day === __day && Array.isArray(__old.items)) __list = __old.items;\n" +
            "        } catch {}\n" +
            "        const __seq = Number(outcome && outcome.sequence) || 0;\n" +
            "        const __dup = __list.some(function (it) {\n" +
            "          return (__seq > 0 && it.seq === __seq && it.name === __sName) || (it.name === __sName && Math.abs(Date.now() - (it.at || 0)) < 3000);\n" +
            "        });\n" +
            "        if (!__dup) {\n" +
            "          __list.push({ name: __sName, count: 1, note: \"Rơi Tháp\", seq: __seq, at: Date.now() });\n" +
            "          localStorage.setItem(__sKey, JSON.stringify({ day: __day, items: __list.slice(-200) }));\n" +
            "        }\n" +
            "      }\n" +
            "    }\n" +
            "  } catch {}"
        if (patched.contains(towerCapAnchor)) {
            patched = patched.replace(towerCapAnchor, towerCapRepl)
        }

        val wbTowerGuard =
            "if ((typeof worldBossNativeClient !== \"undefined\" && worldBossNativeClient && typeof worldBossNativeClient.active === \"function\" && worldBossNativeClient.active()) ||\n" +
            "    document.querySelector(\".world-boss-native-hud\") || document.querySelector(\".world-boss-world\") ||\n" +
            "    (typeof vuotAi !== \"undefined\" && vuotAi && typeof vuotAi.room === \"function\" && (function(){ var r = vuotAi.room(); return r && r.phase === \"active\"; })())) return;\n"
        val phAnchor = "var ph = function (A) {\n  if (\n    !(o.mode !== \"tower\" || !o.fac || l.tower || l.dg || l.deadT > 0 || l.sat) &&"
        if (patched.contains(phAnchor)) {
            patched = patched.replace(phAnchor, "var ph = function (A) {\n  " + wbTowerGuard + "  if (\n    !(o.mode !== \"tower\" || !o.fac || l.tower || l.dg || l.deadT > 0 || l.sat) &&")
        }
        val a2Anchor = "A2 = function () {\n  if (l.dg) {"
        if (patched.contains(a2Anchor)) {
            patched = patched.replace(a2Anchor, "A2 = function () {\n  " + wbTowerGuard + "  if (l.dg) {")
        }

        val goldBossHookJs = """
(function(){
  if (typeof localEquipmentSourceCommand === "function" && !window.__VLM_GOLD_BOSS_HOOKED__) {
    window.__VLM_GOLD_BOSS_HOOKED__ = true;
    var __origGbCmd = localEquipmentSourceCommand;
    localEquipmentSourceCommand = function () {
      return Promise.resolve(__origGbCmd.apply(this, arguments)).then(function (outcome) {
        try {
          if (outcome && outcome.goldBoss) {
            var gbDay = new Date(Date.now() + 7 * 3600000).toISOString().slice(0, 10);
            window.__VLM_GOLD_BOSS_RAW__ = {
              info: outcome.goldBoss,
              at: Date.now(),
              day: gbDay,
              charId: String((typeof o !== "undefined" && o && (o.characterId || o.name)) || "")
            };
            var gbK = Math.max(0, outcome.goldBoss.kills | 0);
            var gbP = Math.max(1, (outcome.goldBoss.perDay | 0) || 5);
            if (gbK >= gbP) {
              var accUid = String((window.localGameAuth && window.localGameAuth.user && window.localGameAuth.user.id) || (typeof o !== "undefined" && o && (o.characterId || o.name)) || "default");
              try { localStorage.setItem("vlm_gb_done_v1:" + accUid, JSON.stringify({ day: gbDay, done: true, kills: gbK, perDay: gbP })); } catch (_) {}
            }
          }
        } catch (_) {}
        return outcome;
      });
    };
  }
})();
""".trimIndent()
        val marketSellerHookJs = """
(function(){
  if (typeof marketBoard !== "undefined" && marketBoard && typeof marketBoard.link === "function" && !window.__VLM_MKT_LINK_HOOKED__) {
    window.__VLM_MKT_LINK_HOOKED__ = true;
    var __seenOrderIds = new Set();
    var __origMktLink = marketBoard.link;
    marketBoard.link = function (html) {
      var res = __origMktLink.apply(this, arguments);
      try {
        var str = String(html || "");
        var re = /\(tin mua #(\d{1,15})\)/g;
        var m;
        while ((m = re.exec(str)) !== null) {
          var oid = Number(m[1]) || 0;
          if (oid > 0 && !__seenOrderIds.has(oid)) {
            __seenOrderIds.add(oid);
            if (__seenOrderIds.size > 400) {
              var first = __seenOrderIds.values().next().value;
              __seenOrderIds.delete(first);
            }
            if (typeof window.__pcBridgeEmit === "function") {
              window.__pcBridgeEmit({ type: "marketOrderAlert", orderId: oid });
            } else if (window.AndroidBridge && typeof window.AndroidBridge.postMessage === "function") {
              window.AndroidBridge.postMessage(JSON.stringify({ type: "marketOrderAlert", orderId: oid }));
            }
          }
        }
      } catch (_) {}
      return res;
    };
  }
  window.__VLM_MARKET_SELLER__ = {
    _inRestrictedBattle: function () {
      try {
        if (typeof vuotAi !== "undefined" && vuotAi && typeof vuotAi.room === "function") {
          var r = vuotAi.room();
          if (r && (r.phase === "active" || r.phase === "lobby")) return true;
        }
        if (window.__VLM_VA_HOLD_UNTIL__ && Date.now() < window.__VLM_VA_HOLD_UNTIL__) return true;
        if (typeof worldBossNativeClient !== "undefined" && worldBossNativeClient && typeof worldBossNativeClient.active === "function" && worldBossNativeClient.active()) return true;
        if (document.querySelector(".world-boss-native-hud") || document.querySelector(".world-boss-world")) return true;
      } catch (_) {}
      return false;
    },
    fetchShardOrders: async function (orderId) {
      try {
        if (typeof localTradeApi !== "function" || typeof m0 !== "number") return { ok: false, error: "not_ready", orders: [] };
        var orders = [];
        var seen = new Set();
        var maxPages = orderId ? 1 : 5;
        for (var pg = 0; pg < maxPages; pg++) {
          var params = new URLSearchParams({ slot: String(m0), page: String(pg) });
          if (orderId) params.set("id", String(orderId));
          else params.set("kind", "shard");
          var res = await localTradeApi("/api/market/orders?" + params.toString());
          if (!res || !Array.isArray(res.orders)) break;
          for (var i = 0; i < res.orders.length; i++) {
            var ord = res.orders[i];
            if (!ord || ord.mine || ord.own) continue;
            var w = ord.want;
            if (!w || w.kind !== "shard" || !w.name) continue;
            var id = Number(ord.id) || 0;
            var cnt = Math.max(1, Math.floor(Number(w.count) || 0));
            var price = Math.max(0, Math.floor(Number(ord.price) || 0));
            if (id <= 0 || price <= 0 || seen.has(id)) continue;
            seen.add(id);
            orders.push({
              id: id,
              name: String(w.name).trim(),
              count: cnt,
              price: price,
              unitPrice: price / cnt,
              buyerName: String(ord.buyerName || ""),
              expiresAt: Number(ord.expiresAt) || 0
            });
          }
          var lastPg = Number(res.lastPage) || 0;
          if (pg >= lastPg) break;
        }
        return { ok: true, orders: orders };
      } catch (e) {
        return { ok: false, error: String((e && e.message) || e), orders: [] };
      }
    },
    getShardInventory: function () {
      try {
        if (typeof o === "undefined" || !o || !Array.isArray(o.inv) || typeof N !== "function") {
          return { ok: false, error: "not_ready", shards: {} };
        }
        var shards = {};
        var ensure = function (nm) {
          if (!shards[nm]) shards[nm] = { name: nm, loose: 0, packs: [] };
          return shards[nm];
        };
        if (o.bag && o.bag.shards && typeof o.bag.shards === "object") {
          var keys = Object.keys(o.bag.shards);
          for (var k = 0; k < keys.length; k++) {
            var nm0 = String(keys[k] || "").trim();
            if (!nm0) continue;
            var l0 = Math.max(0, Math.floor(Number(N("shard", nm0)) || 0));
            if (l0 > 0) ensure(nm0).loose = l0;
          }
        }
        if (typeof S !== "undefined" && S && Array.isArray(S.shards)) {
          for (var si = 0; si < S.shards.length; si++) {
            var sn = String((S.shards[si] && S.shards[si].n) || "").trim();
            if (!sn) continue;
            var lc = Math.max(0, Math.floor(Number(N("shard", sn)) || 0));
            if (lc > 0) ensure(sn).loose = lc;
          }
        }
        for (var i = 0; i < o.inv.length; i++) {
          var it = o.inv[i];
          if (!it || it.lock || !it.pack || it.pack.k !== "shard" || !it.pack.n) continue;
          var pName = String(it.pack.n).trim();
          var pCnt = Math.max(0, Math.floor(Number(it.pack.c) || 0));
          if (pName && pCnt > 0) {
            var entry = ensure(pName);
            entry.packs.push({ uid: Number(it.uid), count: pCnt });
            if (entry.loose === 0) {
              entry.loose = Math.max(0, Math.floor(Number(N("shard", pName)) || 0));
            }
          }
        }
        var maxInv = typeof INV_MAX === "number" ? INV_MAX : 60;
        return {
          ok: true,
          restricted: this._inRestrictedBattle(),
          frozen: Boolean(window.localGameStorage && window.localGameStorage.frozen),
          freeSlots: Math.max(0, maxInv - o.inv.length),
          shards: shards
        };
      } catch (e) {
        return { ok: false, error: String((e && e.message) || e), shards: {} };
      }
    },
    fillShardOrder: async function (order) {
      var self = this;
      if (!order || !order.id || !order.name || !order.count) return { ok: false, error: "bad_order" };
      if (self._inRestrictedBattle()) return { ok: false, error: "restricted_battle" };
      if (window.localGameStorage && window.localGameStorage.frozen) return { ok: false, error: "frozen" };
      if ((typeof localRewardBusy !== "undefined" && localRewardBusy) || (typeof localRewardPending === "function" && localRewardPending())) {
        return { ok: false, error: "reward_busy" };
      }
      if (typeof o === "undefined" || !o || !Array.isArray(o.inv) || typeof localTradePost !== "function" || typeof y8 !== "function" || typeof bn !== "function") {
        return { ok: false, error: "not_ready" };
      }

      var wantName = String(order.name).trim();
      var wantCount = Math.max(1, Math.floor(Number(order.count) || 0));
      var findExactPacks = function () {
        var fitting = o.inv.filter(function (it) {
          return it && !it.lock && it.pack && it.pack.k === "shard" && it.pack.n === wantName && Number(it.pack.c) > 0;
        });
        var sums = new Map([[0, []]]);
        for (var i = 0; i < fitting.length; i++) {
          var it = fitting[i];
          var cnt = Math.floor(Number(it.pack.c) || 0);
          var entries = Array.from(sums.entries());
          for (var j = 0; j < entries.length; j++) {
            var sum = entries[j][0];
            var used = entries[j][1];
            var tot = sum + cnt;
            if (tot <= wantCount && used.length < 10 && (!sums.has(tot) || sums.get(tot).length > used.length + 1)) {
              sums.set(tot, used.concat([Number(it.uid)]));
            }
          }
        }
        return sums.get(wantCount) || null;
      };

      var doFill = async function (itemUids) {
        var storage = window.localGameStorage;
        if (!storage || storage.frozen) return { ok: false, error: "frozen" };
        await storage.flush();
        if (storage.pending) return { ok: false, error: "storage_pending" };
        storage.freeze();
        var committed = false;
        try {
          var res = await localTradePost("/api/market/orders/" + order.id + "/fill", { slot: m0, itemUids: itemUids });
          committed = true;
          var given = new Set(((res && res.given) || itemUids).map(Number));
          var price = Number(res && res.price);
          if (!res || !res.tradeVersions || !Number.isSafeInteger(price) || price < 0) {
            throw new Error("bad_fill_response");
          }
          storage.adoptTradeVersions(res.tradeVersions);
          o.inv = o.inv.filter(function (it) { return !given.has(Number(it.uid)); });
          localStorage.setItem(y8(), bn(o));
          if (typeof $ === "function") $();
          storage.unfreeze();
          if (typeof $ === "function") $();
          await storage.flush();
          return { ok: true, id: order.id, name: wantName, count: wantCount, price: Number(order.price) || 0, notice: String((res && res.notice) || "") };
        } catch (err) {
          if (!committed) storage.unfreeze();
          else storage.freeze();
          return { ok: false, error: String((err && err.message) || err) };
        }
      };

      var directUids = findExactPacks();
      if (directUids && directUids.length > 0) {
        return await doFill(directUids);
      }

      if (typeof window.__VLM_TOWN_RUNNER__ !== "object" || typeof window.__VLM_TOWN_RUNNER__.run !== "function") {
        return { ok: false, error: "no_town_runner" };
      }
      var looseNow = typeof N === "function" ? Math.max(0, Math.floor(Number(N("shard", wantName)) || 0)) : 0;
      var packsTotal = 0;
      for (var pi = 0; pi < o.inv.length; pi++) {
        var pk = o.inv[pi];
        if (pk && !pk.lock && pk.pack && pk.pack.k === "shard" && pk.pack.n === wantName) {
          packsTotal += Math.max(0, Math.floor(Number(pk.pack.c) || 0));
        }
      }
      if (looseNow + packsTotal < wantCount) return { ok: false, error: "not_enough_shards" };

      return await window.__VLM_TOWN_RUNNER__.run(async function () {
        if (self._inRestrictedBattle()) return { ok: false, error: "restricted_battle" };
        if (window.__VLM_EXTRAS__ && window.__VLM_EXTRAS__.isTownOnlyActive() && !window.__VLM_EXTRAS__.isTownReady()) {
          var tw = await window.__VLM_EXTRAS__.ensureTownReady(12000);
          if (!tw || !tw.ok) return { ok: false, error: "need_town" };
        }
        var againDirect = findExactPacks();
        if (againDirect && againDirect.length > 0) return await doFill(againDirect);

        if (typeof localEquipmentCommand !== "function" || typeof m9 !== "function") {
          return { ok: false, error: "no_pack_api" };
        }
        var unpList = o.inv
          .filter(function (it) { return it && !it.lock && it.pack && it.pack.k === "shard" && it.pack.n === wantName; })
          .sort(function (a, b) { return Number(a.pack.c) - Number(b.pack.c); });
        for (var ui = 0; ui < unpList.length; ui++) {
          if (Number(N("shard", wantName)) >= wantCount) break;
          await localEquipmentCommand("open-shards", [unpList[ui].uid], function () { return w9(unpList[ui]); });
        }
        if (Number(N("shard", wantName)) < wantCount) return { ok: false, error: "not_enough_shards_after_open" };
        var prevUids = new Set(o.inv.map(function (it) { return Number(it.uid); }));
        var packRes = await localEquipmentCommand("pack-shards", [wantName, wantCount], function () { return m9(wantName, wantCount); });
        if (!packRes || !packRes.ok) {
          return { ok: false, error: String((packRes && (packRes.msg || packRes.error)) || "pack_failed") };
        }
        var newPack = o.inv.find(function (it) {
          return it && !it.lock && it.pack && it.pack.k === "shard" && it.pack.n === wantName && Number(it.pack.c) === wantCount && !prevUids.has(Number(it.uid));
        });
        var packUids = newPack ? [Number(newPack.uid)] : findExactPacks();
        if (!packUids || !packUids.length) return { ok: false, error: "packed_item_missing" };
        var fillRes = await doFill(packUids);
        if (!fillRes || !fillRes.ok) {
          try {
            var rbItem = o.inv.find(function (it) { return it && Number(it.uid) === Number(packUids[0]); });
            if (rbItem && typeof w9 === "function") {
              await localEquipmentCommand("open-shards", [rbItem.uid], function () { return w9(rbItem); });
            }
          } catch (_) {}
        }
        return fillRes;
      }, { requireTown: true, skipChores: true });
    }
  };
})();
        """.trimIndent()
        val gbIifeClose = patched.lastIndexOf("})();")
        patched = if (gbIifeClose >= 0) {
            patched.substring(0, gbIifeClose) + "\n" + goldBossHookJs + "\n" + marketSellerHookJs + "\n" + patched.substring(gbIifeClose)
        } else {
            patched + "\n" + goldBossHookJs + "\n" + marketSellerHookJs
        }

        return patched
    }
}
