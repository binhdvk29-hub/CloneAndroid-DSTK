package com.volam.cloneandroid.core

import android.app.ActivityManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.ComponentCallbacks2
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.ServiceConnection
import android.net.ConnectivityManager
import android.net.Network
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.os.PowerManager
import android.os.Process
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.webkit.WebViewFeature
import com.volam.cloneandroid.BuildConfig
import com.volam.cloneandroid.data.AccountRecord
import com.volam.cloneandroid.data.AppSettings
import com.volam.cloneandroid.data.AutoConfig
import com.volam.cloneandroid.data.ConfigStore
import com.volam.cloneandroid.data.LogEntry
import com.volam.cloneandroid.data.MAX_ACCOUNTS_PER_IP
import com.volam.cloneandroid.data.MAX_WORKER_SLOTS
import com.volam.cloneandroid.data.ProxyGroup
import com.volam.cloneandroid.data.TransferConfig
import com.volam.cloneandroid.data.VuotAiHistoryEntry
import com.volam.cloneandroid.data.VuotAiSettings
import com.volam.cloneandroid.data.WorkerRuntimeState
import com.volam.cloneandroid.data.normNoAccent
import com.volam.cloneandroid.data.normalizeSectInfo
import com.volam.cloneandroid.server.LocalDashboardServer
import com.volam.cloneandroid.ui.InspectActivity
import com.volam.cloneandroid.ui.MainActivity
import com.volam.cloneandroid.worker.SlotProtocol
import com.volam.cloneandroid.worker.slotServiceClassForIndex
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.lang.ref.WeakReference
import java.text.Normalizer
import java.time.Instant
import java.util.Collections
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean

class CoordinatorService : Service() {

    companion object {
        const val CHANNEL_ID = "dstk_clone_bg"
        const val NOTIF_ID = 2001
        const val ACTION_EXIT_UI = "com.volam.cloneandroid.dstk.ACTION_EXIT_UI"

        @Volatile
        var instance: CoordinatorService? = null
            private set

        fun resolveHkmpFactionTargets(snaps: List<JSONObject>): LinkedHashMap<String, JSONObject> {
            val targets = LinkedHashMap<String, JSONObject>()
            for (s in snaps) {
                val fac = s.optString("faction", "").trim()
                if (fac.isEmpty()) continue
                val key = normNoAccent(fac).trim()
                if (key.isEmpty()) continue
                val charName = s.optString("charName", "").trim()
                if (charName.isEmpty()) continue
                val lvl = s.optInt("level", 0)
                val role = s.optString("role", "CLONE")
                val online = s.optBoolean("online", false)
                val cand = JSONObject().apply {
                    put("faction", fac)
                    put("targetAccountId", s.optString("accountId"))
                    put("targetName", charName)
                    put("targetLevel", lvl)
                    put("targetRole", role)
                    put("targetOnline", online)
                }
                val prev = targets[key]
                if (prev == null) {
                    targets[key] = cand
                    continue
                }
                val prevLvl = prev.optInt("targetLevel", 0)
                val prevRole = prev.optString("targetRole", "CLONE")
                val prevOnline = prev.optBoolean("targetOnline", false)
                val better = lvl > prevLvl ||
                    (lvl == prevLvl && role == "MAIN" && prevRole != "MAIN") ||
                    (lvl == prevLvl && role == prevRole && online && !prevOnline)
                if (better) targets[key] = cand
            }
            return targets
        }

        fun scoreHkmpShardPriority(count: Int, cost: Int, targetHave: Int, combinedTotal: Int): Double {
            val c = cost.coerceAtLeast(0)
            val th = targetHave.coerceAtLeast(0)
            val ct = maxOf(th, combinedTotal.coerceAtLeast(0))
            val cnt = count.coerceAtLeast(0)
            if (c > 0 && ct >= c && th < c) {
                val gap = (c - th).coerceAtLeast(1)
                return 3_000_000.0 + (100_000 - gap * 1_000).coerceAtLeast(0) + ((ct.toDouble() / c) * 100.0).toInt().coerceAtMost(999) + cnt.coerceAtMost(99) / 100.0
            }
            if (c > 0 && ct >= c && th >= c) {
                val nextPct = (((ct % c).toDouble() / c) * 100.0).toInt().coerceAtMost(99)
                return 2_000_000.0 + nextPct * 1_000 + cnt.coerceAtMost(999)
            }
            if (c > 0 && ct < c) {
                val pct = ((ct.toDouble() / c) * 1000.0).toInt().coerceAtMost(999)
                val rem = (c - ct).coerceAtLeast(0).coerceAtMost(999)
                return 1_000_000.0 + pct * 1_000 + (999 - rem) + cnt.coerceAtMost(99) / 100.0
            }
            return cnt.coerceAtMost(999_999).toDouble()
        }

        fun sortHkmpItemsByPriority(
            items: List<JSONObject>,
            combinedTotals: Map<String, Pair<Int, Int>>,
            targetHaveMap: Map<String, Int>
        ): List<JSONObject> {
            return items.sortedWith(compareByDescending<JSONObject> { it ->
                val nm = it.optString("name", "").trim()
                val info = combinedTotals[nm]
                val cost = maxOf(it.optInt("cost", 0), info?.second ?: 0)
                val ct = info?.first ?: it.optInt("count", 0)
                val th = targetHaveMap[nm] ?: 0
                scoreHkmpShardPriority(it.optInt("count", 0), cost, th, ct)
            }.thenByDescending { it.optInt("count", 0) }
             .thenBy { it.optString("name", "") })
        }

        fun isServerMailLimitError(errStr: String?): Boolean {
            val norm = normNoAccent(errStr ?: "").lowercase().trim()
            if (norm.isEmpty()) return false
            val markers = listOf(
                "toi da", "5 tai khoan", "gioi han", "hom nay", "cap 90", "level 90",
                "tu choi", "refused", "limit", "quota", "daily", "qua luot", "han che",
                "khong the gui", "chua the gui", "cansend", "khong du cap", "hop thu day",
                "hanh trang day", "bag_full", "mail_full", "mail_rejected", "recipient_limit"
            )
            return markers.any { norm.contains(it) }
        }

        const val MAX_HKMP_ITEMS_PER_MAIL = 10

        val HKMP_FACTION_GRPS: Map<String, Set<Int>> = mapOf(
            "thieu lam" to setOf(1, 2, 3),
            "thien vuong" to setOf(4, 5, 6),
            "nga my" to setOf(7, 8, 9),
            "thuy yen" to setOf(10, 11),
            "ngu doc" to setOf(12, 13, 14),
            "duong mon" to setOf(15, 16, 17, 18),
            "cai bang" to setOf(19, 20),
            "thien nhan" to setOf(21, 22, 23),
            "vo dang" to setOf(24, 25),
            "con lon" to setOf(26, 27, 28)
        )

        private val HKMP_SET_PREFIX_GRPS: List<Pair<String, Int>> = listOf(
            "mong long" to 1, "phuc ma" to 2, "tu khong" to 3,
            "ham thien" to 4, "ke nghiep" to 5, "tuc nghiep" to 5, "bon loi" to 5, "ngu long" to 6, "luong ngan" to 6,
            "vo gian" to 7, "vo ma" to 8, "vo yem" to 8, "tay tuong" to 8, "vo tran" to 9,
            "te hoang" to 10, "the hoang" to 10, "bich hai" to 11,
            "u lung" to 12, "o lung" to 12, "minh ao" to 13, "minh hoan" to 13, "chu phuoc" to 14, "chu phoc" to 14,
            "bang han" to 15, "thien quang" to 16, "thien ngoa" to 16, "hoa vu" to 16, "sam hoang" to 17, "phi tinh" to 17, "dia phach" to 18,
            "dong cuu" to 19, "dich khai" to 20, "luc ngoc" to 20,
            "ma sat" to 21, "u minh" to 21, "ma hoang" to 22, "ma thi" to 23,
            "lang nhac" to 24, "cap phong" to 25, "chan vu" to 25,
            "suong tinh" to 26, "thien nien" to 26, "loi khung" to 27, "vu ao" to 28, "vu hoan" to 28
        )

        fun normHkmpBaseFaction(name: String?): String {
            return normNoAccent(name ?: "").lowercase()
                .replace(Regex("\\s+"), " ")
                .trim()
                .replace(Regex("\\s+(phai|bang|giao|mon)$"), "")
                .trim()
        }

        fun resolveHkmpSetGrp(item: JSONObject?): Int {
            if (item == null) return 0
            val g = item.optInt("grp", 0)
            if (g in 1..28) return g
            val nm = normNoAccent(item.optString("name", "")).lowercase().replace(Regex("\\s+"), " ").trim()
            if (nm.isEmpty()) return 0
            for ((prefix, grp) in HKMP_SET_PREFIX_GRPS) {
                if (nm.startsWith(prefix) || nm.contains(" $prefix ")) return grp
            }
            return 0
        }

        fun matchesHkmpFilter(item: JSONObject?, filterFaction: String = "", filterGrps: Set<Int> = emptySet()): Boolean {
            val fFac = normHkmpBaseFaction(filterFaction)
            val validGrps = filterGrps.filter { it > 0 }.toSet()
            if (fFac.isEmpty() && validGrps.isEmpty()) return true
            if (item == null) return false
            val grp = resolveHkmpSetGrp(item)
            if (validGrps.isNotEmpty()) return grp > 0 && validGrps.contains(grp)
            val itemFac = normHkmpBaseFaction(item.optString("faction", ""))
            if (itemFac.isNotEmpty() && (itemFac == fFac || itemFac.startsWith(fFac) || fFac.startsWith(itemFac))) return true
            val facGrps = HKMP_FACTION_GRPS[fFac]
            return facGrps != null && grp > 0 && facGrps.contains(grp)
        }

        data class HkmpWave(val existing: List<JSONObject>, val pack: List<JSONObject>)
        data class HkmpWavePlan(val waves: List<HkmpWave>, val blockedReason: String)

        fun mergeHkmpShardsByName(shards: List<JSONObject>): List<JSONObject> {
            val merged = LinkedHashMap<String, JSONObject>()
            for (s in shards) {
                val nm = s.optString("name", "").trim()
                val cnt = s.optInt("count", 0).coerceAtLeast(0)
                if (nm.isEmpty() || cnt <= 0) continue
                val prev = merged[nm]
                if (prev != null) {
                    prev.put("count", prev.optInt("count", 0) + cnt)
                    if (prev.optInt("cost", 0) <= 0 && s.optInt("cost", 0) > 0) prev.put("cost", s.optInt("cost", 0))
                    if (prev.optString("faction", "").isEmpty() && s.optString("faction", "").isNotEmpty()) prev.put("faction", s.optString("faction", ""))
                    if (prev.optInt("grp", 0) <= 0 && s.optInt("grp", 0) > 0) prev.put("grp", s.optInt("grp", 0))
                } else {
                    merged[nm] = JSONObject().apply {
                        put("name", nm)
                        put("count", cnt)
                        put("cost", s.optInt("cost", 0).coerceAtLeast(0))
                        put("faction", s.optString("faction", ""))
                        put("grp", s.optInt("grp", 0).coerceAtLeast(0))
                    }
                }
            }
            return merged.values.toList()
        }

        fun planHkmpConsolidatedWaves(
            readyPacked: List<JSONObject>,
            shards: List<JSONObject>,
            freeSlots: Int,
            reserveSlots: Int = 2,
            maxItemsPerMail: Int = MAX_HKMP_ITEMS_PER_MAIL,
            packRefused: Boolean = false
        ): HkmpWavePlan {
            val maxMail = maxItemsPerMail.coerceIn(1, MAX_HKMP_ITEMS_PER_MAIL)
            val reserve = reserveSlots.coerceAtLeast(0)
            val packedQueue = readyPacked.filter { it.optInt("count", 0) > 0 && it.opt("uid") != null && it.opt("uid") != JSONObject.NULL }
            val shardQueue = ArrayList<JSONObject>()
            for (s in mergeHkmpShardsByName(shards)) {
                val nm = s.optString("name", "")
                var rem = s.optInt("count", 0).coerceAtLeast(0)
                while (rem > 0) {
                    val take = minOf(999, rem)
                    shardQueue.add(JSONObject().apply {
                        put("name", nm)
                        put("count", take)
                        put("cost", s.optInt("cost", 0))
                        put("faction", s.optString("faction", ""))
                        put("grp", s.optInt("grp", 0))
                    })
                    rem -= take
                }
            }
            val waves = ArrayList<HkmpWave>()
            var curFree = freeSlots.coerceAtLeast(0)
            var pi = 0
            var si = 0
            var blockedReason = ""
            while (pi < packedQueue.size || si < shardQueue.size) {
                val pEnd = minOf(pi + maxMail, packedQueue.size)
                val existing = packedQueue.subList(pi, pEnd)
                pi = pEnd
                val remCap = maxMail - existing.size
                var pack: List<JSONObject> = emptyList()
                if (remCap > 0 && si < shardQueue.size) {
                    if (packRefused) {
                        blockedReason = "pack_refused"
                    } else {
                        var canPack = minOf(remCap, (curFree - reserve).coerceAtLeast(0))
                        if (canPack == 0 && existing.isEmpty() && curFree >= 1) canPack = 1
                        if (canPack > 0) {
                            val sEnd = minOf(si + canPack, shardQueue.size)
                            pack = shardQueue.subList(si, sEnd)
                            si = sEnd
                        } else if (existing.isEmpty()) {
                            blockedReason = "bag_full"
                        }
                    }
                }
                if (existing.isEmpty() && pack.isEmpty()) break
                waves.add(HkmpWave(existing, pack))
                curFree = (curFree + existing.size).coerceAtLeast(0)
            }
            return HkmpWavePlan(waves, blockedReason)
        }

        fun isSenderMailLimitError(errStr: String?): Boolean {
            val norm = normNoAccent(errStr ?: "").lowercase().trim()
            if (norm.isEmpty()) return false
            return listOf("cap 90", "level 90", "khong du cap", "chua the gui", "cansend").any { norm.contains(it) }
        }

        fun classifyHkmpBagPacks(
            snap: JSONObject,
            mode: String = "TO_MAIN",
            mainAccountId: String = "",
            mainCharName: String = "",
            factionTargetMap: Map<String, JSONObject> = emptyMap(),
            filterFaction: String = "",
            filterGrps: Set<Int> = emptySet()
        ): JSONObject {
            val transferMode = if (mode.equals("BY_FACTION", ignoreCase = true)) "BY_FACTION" else "TO_MAIN"
            val packed = snap.optJSONArray("packed") ?: JSONArray()
            val packRefused = snap.optString("packRefused", "")
            val accId = snap.optString("accountId", "")
            val role = snap.optString("role", "CLONE")

            val toUnpackSelf = JSONArray()
            val toSendDirect = JSONArray()
            val toUnlockRepack = JSONArray()
            val blockedLocked = JSONArray()

            fun pickTarget(itemFaction: String): JSONObject? {
                if (transferMode == "BY_FACTION") {
                    val fk = normNoAccent(itemFaction).trim()
                    val ft = if (fk.isNotEmpty()) factionTargetMap[fk] else null
                    if (ft != null) {
                        val tid = ft.optString("targetAccountId", "")
                        val tName = ft.optString("targetName", "")
                        if (tid == accId) return null
                        if (tName.isNotEmpty()) {
                            return JSONObject().put("accountId", tid).put("charName", tName).put("faction", ft.optString("faction", ""))
                        }
                    }
                }
                if ((mainAccountId.isNotEmpty() && accId == mainAccountId) || role == "MAIN") return null
                if (mainCharName.isEmpty()) return null
                return JSONObject().put("accountId", mainAccountId).put("charName", mainCharName).put("faction", "")
            }

            for (i in 0 until packed.length()) {
                val p = packed.optJSONObject(i) ?: continue
                if (p.optInt("count", 0) <= 0) continue
                val uidVal = p.opt("uid")
                if (uidVal == null || uidVal == JSONObject.NULL || uidVal.toString().isBlank()) continue
                if (!matchesHkmpFilter(p, filterFaction, filterGrps)) continue
                val target = pickTarget(p.optString("faction", ""))
                if (target == null) {
                    toUnpackSelf.put(p)
                } else if (!p.optBoolean("locked", false)) {
                    toSendDirect.put(JSONObject().put("target", target).put("item", p))
                } else if (packRefused.isEmpty()) {
                    toUnlockRepack.put(JSONObject().put("target", target).put("item", p))
                } else {
                    blockedLocked.put(JSONObject().put("target", target).put("item", p).put("reason", packRefused))
                }
            }
            return JSONObject().apply {
                put("toUnpackSelf", toUnpackSelf)
                put("toSendDirect", toSendDirect)
                put("toUnlockRepack", toUnlockRepack)
                put("blockedLocked", blockedLocked)
            }
        }
    }

    private data class SlotConn(
        val slotIndex: Int,
        var serviceMessenger: Messenger? = null,
        var connection: ServiceConnection? = null,
        val boundAccountIds: MutableSet<String> = Collections.synchronizedSet(HashSet()),
        var proxyGroupId: String = "",
        var idleKillRunnable: Runnable? = null,
        var bindReadyDeferred: CompletableDeferred<Messenger>? = null
    )

    private val coroutineErrHandler = kotlinx.coroutines.CoroutineExceptionHandler { _, throwable ->
        try {
            logMsg(null, "⚠️ Lỗi tác vụ nền (đã cô lập): ${throwable.message ?: throwable.javaClass.simpleName}", "warn")
        } catch (_: Throwable) {}
    }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default + coroutineErrHandler)
    private val mainHandler = Handler(Looper.getMainLooper())
    private val slotLock = Any()

    lateinit var store: ConfigStore
        private set
    lateinit var updater: GitHubUpdater
        private set
    val socksBridge = Socks5BridgeManager()
    private var server: LocalDashboardServer? = null

    private val workers = ConcurrentHashMap<String, WorkerRuntimeState>()
    private val slotConns = ConcurrentHashMap<Int, SlotConn>()
    private val pendingReplies = ConcurrentHashMap<String, CompletableDeferred<Bundle>>()
    private val shiftState = ConcurrentHashMap<String, Pair<Int, Long>>()
    private val logs = CopyOnWriteArrayList<LogEntry>()
    private val listeners = CopyOnWriteArrayList<(String, JSONObject) -> Unit>()

    @Volatile
    var schedulerRunning: Boolean = false
        private set

    @Volatile
    private var pendingMainMailSweep: Boolean = false

    @Volatile
    private var lastBossSlotId: String = ""

    @Volatile
    private var lastBossMode: String = ""

    @Volatile
    private var completedBossSlotId: String = ""

    @Volatile
    private var bossTimedOutSlotId: String = ""

    private val bossTimedOutIds = Collections.synchronizedSet(HashSet<String>())
    private val manualPausedIds = Collections.synchronizedSet(HashSet<String>())
    private val openingInspectIds = Collections.synchronizedSet(HashSet<String>())
    @Volatile var activeVisibleAccountId: String = ""
    @Volatile var onSurfacePackageReady: ((accountId: String, pkg: android.os.Parcelable, width: Int, height: Int) -> Unit)? = null
    @Volatile var onFocusLiveTabRequested: ((accountId: String) -> Unit)? = null
    @Volatile var onInputFocusRequested: ((accountId: String, value: String, placeholder: String, inputType: String, inputMode: String) -> Unit)? = null
    private val visibleSurfaceRequests = ConcurrentHashMap<String, PendingSurfaceRequest>()
    private val forceIsolatedAccountIds = Collections.synchronizedSet(HashSet<String>())
    @Volatile private var lastWakeRenewAt: Long = 0L
    @Volatile private var lastDomGcAt: Long = 0L
    private var domGcCursor: Int = 0
    private val lostRestartSeq = java.util.concurrent.atomic.AtomicInteger(0)
    @Volatile private var serviceCreatedAt: Long = 0L
    private var networkCallback: ConnectivityManager.NetworkCallback? = null
    private var netRecoverRunnable: Runnable? = null
    @Volatile private var lastActiveNetKey: String = ""
    @Volatile private var hadNetworkLost: Boolean = false
    private val proxyDeadRetryAt = ConcurrentHashMap<String, Long>()
    private val proxyDeadRetryCount = ConcurrentHashMap<String, Int>()

    data class SurfaceAttachSpec(
        val accountId: String,
        val hostToken: IBinder,
        val displayId: Int,
        val width: Int,
        val height: Int,
        val paneWidthDp: Int = 0,
        val surfaceGen: Int = 0,
        val viewMode: Int = 1
    )

    private class PendingSurfaceRequest(
        val accountId: String,
        val hostToken: IBinder,
        val displayId: Int,
        val width: Int,
        val height: Int,
        val fpsMs: Int = 33,
        val lightCanvas: Boolean = false,
        val paneWidthDp: Int = 0,
        val surfaceGen: Int = 0,
        val viewMode: Int = 1
    )
    private val recordedMissSlotIds = Collections.synchronizedSet(HashSet<String>())
    private var bossStatsDate: String = ""
    private var bossStatsSlotId: String = ""
    private val bossSlotDurationsSec = ArrayList<Int>()
    private val bossTodayDurationsSec = ArrayList<Int>()
    private var bossStepDebounceJob: Job? = null
    private val towerSlowCooldownUntil = ConcurrentHashMap<String, Long>()
    @Volatile private var vuotAiRunning: Boolean = false
    @Volatile private var vuotAiPreparing: Boolean = false
    @Volatile private var vuotAiPhase: String = "idle"
    @Volatile private var vuotAiCode: String = ""
    @Volatile private var vuotAiStage: Int = 0
    @Volatile private var vuotAiMode: String = ""
    @Volatile private var vuotAiPay: Boolean = false
    @Volatile private var vuotAiLeaderId: String = ""
    @Volatile private var vuotAiMemberIds: List<String> = emptyList()
    @Volatile private var vuotAiLastRefreshAt: Long = 0L
    @Volatile private var vuotAiStartedAt: Long = 0L
    @Volatile private var vuotAiLastError: String = ""
    @Volatile private var vuotAiStepText: String = ""
    @Volatile private var vuotAiReadyToStart: Boolean = false
    @Volatile private var vuotAiReadyCount: Int = 0
    @Volatile private var vuotAiExpectedCount: Int = 0
    @Volatile private var vuotAiMissingCount: Int = 0
    @Volatile private var vuotAiReadyNotifiedCode: String = ""
    private val vuotAiSnapshots = ConcurrentHashMap<String, JSONObject>()
    private val vuotAiJoinErrors = ConcurrentHashMap<String, String>()
    private var vuotAiMonitorJob: Job? = null
    private val ipCooldownUntil = ConcurrentHashMap<String, Long>()
    private val slotDeadUntil = ConcurrentHashMap<Int, Long>()
    private val slotRetryCooldownUntil = ConcurrentHashMap<String, Long>()
    private val slotFailStreakByAcc = ConcurrentHashMap<String, Int>()
    private val lastFailedSlotByAcc = ConcurrentHashMap<String, Int>()
    @Volatile private var cachedAppPssMb: Int = 0
    @Volatile private var cachedSysMetrics: JSONObject? = null
    @Volatile private var lastSysMetricsAt: Long = 0L
    private val sysMetricsUpdating = AtomicBoolean(false)
    private val stateEmitPending = AtomicBoolean(false)
    @Volatile private var lastEmitStateAt: Long = 0L
    private val lastKickAlertAt = ConcurrentHashMap<String, Long>()
    private val goldRebalanceRecvAt = ConcurrentHashMap<String, Long>()
    private val goldRebalanceSentAt = ConcurrentHashMap<String, Long>()
    private val goldSetShareSentAt = ConcurrentHashMap<String, Long>()
    private var lastGoldSetShareAt: Long = 0L
    @Volatile
    private var goldSetShareBusy: Boolean = false
    private val horseShareSentAt = ConcurrentHashMap<String, Long>()
    private val claimedMarketOrderIds = ConcurrentHashMap<Long, Long>()
    @Volatile
    private var lastMarketSellAt: Long = 0L
    @Volatile
    private var marketSellBusy: Boolean = false

    @Volatile
    private var lastGoldRebalanceAt: Long = 0L

    @Volatile
    private var lastHorseShareAt: Long = 0L

    @Volatile
    private var horseShareBusy: Boolean = false
    private var hkmpShardReport: JSONObject? = null
    @Volatile
    private var latestGhMeta: JSONObject? = null
    @Volatile
    private var hkmpShardBusy: Boolean = false
    @Volatile
    private var interAccountTransferBusy: Boolean = false

    @Volatile
    private var sharedDirectCapHint: Pair<Int, Long>? = null

    @Volatile
    private var lastPhaseBanner: String = ""

    @Volatile
    private var watchdogBusy: Boolean = false

    @Volatile
    private var launchGen: Int = 0

    @Volatile
    private var tabCounter: Int = 0

    private val staggerLastByGroup = ConcurrentHashMap<String, Long>()
    private val recipientLastMailAt = ConcurrentHashMap<String, Pair<Long, Long>>()
    private val errorRetryCount = ConcurrentHashMap<String, Int>()
    private val errorNextRetryAt = ConcurrentHashMap<String, Long>()
    private val runningSinceAt = ConcurrentHashMap<String, Long>()
    private val vaLastAutoRejoinAt = ConcurrentHashMap<String, Long>()
    private var lastErrorRecoveryAt: Long = 0L
    private var lastGlobalStaggerAt: Long = 0L
    private val staggerMutex = Any()

    private var wakeLock: PowerManager.WakeLock? = null
    private var wifiLock: WifiManager.WifiLock? = null
    private var lastNotifUpdateAt: Long = 0L
    private var lastTrimAt: Long = 0L

    private val ipcThread = HandlerThread("dstk-ipc").apply { start() }

    private class IncomingHandler(service: CoordinatorService, looper: Looper) : Handler(looper) {
        private val ref = WeakReference(service)
        override fun handleMessage(msg: Message) {
            ref.get()?.handleWorkerEvent(msg)
        }
    }

    private val serviceMessenger = Messenger(IncomingHandler(this, ipcThread.looper))

    private val schedulerRunnable = object : Runnable {
        override fun run() {
            val self = this
            scope.launch {
                try {
                    runWatchdogCycle()
                } finally {
                    mainHandler.postDelayed(self, 2500L)
                }
            }
        }
    }

    private val inspectClosedReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            val action = intent?.action ?: return
            if (action == InspectActivity.ACTION_INSPECT_CLOSED) {
                val accId = intent.getStringExtra(InspectActivity.EXTRA_ACCOUNT_ID) ?: return
                val localJson = intent.getStringExtra(InspectActivity.EXTRA_UPDATED_LOCAL_JSON)
                val wasRunning = intent.getBooleanExtra(InspectActivity.EXTRA_WAS_RUNNING, false)
                val nextAccId = intent.getStringExtra(InspectActivity.EXTRA_NEXT_ACCOUNT_ID).orEmpty()
                onInspectClosed(accId, localJson, wasRunning, nextAccId)
            } else if (action == InspectActivity.ACTION_INSPECT_BRIDGE) {
                val accId = intent.getStringExtra(InspectActivity.EXTRA_ACCOUNT_ID) ?: return
                val payload = intent.getStringExtra(InspectActivity.EXTRA_BRIDGE_PAYLOAD) ?: return
                handlePageBridge(accId, payload)
            } else if (action == InspectActivity.ACTION_INSPECT_VUOT_AI_RESULT) {
                val reqId = intent.getStringExtra(InspectActivity.EXTRA_REQUEST_ID) ?: return
                val payload = intent.getStringExtra(InspectActivity.EXTRA_BRIDGE_PAYLOAD) ?: """{"ok":false,"error":"empty"}"""
                pendingReplies.remove(reqId)?.complete(Bundle().apply {
                    putString(SlotProtocol.KEY_PAYLOAD, payload)
                })
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        instance = this
        serviceCreatedAt = System.currentTimeMillis()

        val inspectFilter = IntentFilter().apply {
            addAction(InspectActivity.ACTION_INSPECT_CLOSED)
            addAction(InspectActivity.ACTION_INSPECT_BRIDGE)
            addAction(InspectActivity.ACTION_INSPECT_VUOT_AI_RESULT)
        }
        ContextCompat.registerReceiver(
            this,
            inspectClosedReceiver,
            inspectFilter,
            ContextCompat.RECEIVER_NOT_EXPORTED
        )

        val dataDir = File(filesDir, "data")
        store = ConfigStore(dataDir)
        store.load()

        updater = GitHubUpdater(
            context = applicationContext,
            repoGetter = { store.getSettings().githubRepo },
            branchGetter = { store.getSettings().githubBranch }
        )

        ensureForegroundNotification()

        val listenPort = store.getSettings().port
        server = LocalDashboardServer(applicationContext, this, listenPort).also {
            it.start()
        }

        mainHandler.postDelayed(schedulerRunnable, 2500L)
        registerNetworkCallback()
        restoreRuntimeStateIfNeeded()
        scope.launch(Dispatchers.IO) {
            while (true) {
                try {
                    val gameUrl = store.getSettings().gameUrl
                    com.volam.cloneandroid.inject.GamePatcher.prewarmGameJsCache(
                        gameUrl = gameUrl,
                        cacheDir = applicationContext.cacheDir,
                        forceCheck = false
                    )
                } catch (_: Throwable) {}
                delay(4 * 60 * 60_000L)
            }
        }
    }

    private fun registerNetworkCallback() {
        try {
            val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
            val cb = object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    val key = network.toString()
                    val prev = lastActiveNetKey
                    lastActiveNetKey = key
                    if (prev.isEmpty()) return
                    val genuinelyChanged = hadNetworkLost || prev != key
                    val wasLost = hadNetworkLost
                    hadNetworkLost = false
                    if (genuinelyChanged) scheduleNetworkRecovery(wasLost)
                }

                override fun onLost(network: Network) {
                    hadNetworkLost = true
                }
            }
            cm.registerDefaultNetworkCallback(cb)
            networkCallback = cb
        } catch (_: Throwable) {}
    }

    private fun unregisterNetworkCallback() {
        val cb = networkCallback ?: return
        networkCallback = null
        netRecoverRunnable?.let { mainHandler.removeCallbacks(it) }
        netRecoverRunnable = null
        try {
            val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            cm?.unregisterNetworkCallback(cb)
        } catch (_: Throwable) {}
    }

    private fun isWorkerProtected(rt: WorkerRuntimeState): Boolean =
        vuotAiRunning ||
            vuotAiPreparing ||
            rt.telemetry.optBoolean("inVuotAi", false) ||
            rt.telemetry.optBoolean("vaPreparing", false) ||
            rt.telemetry.optBoolean("inWorldBossArena", false)

    private fun scheduleNetworkRecovery(wasLost: Boolean = false) {
        if (System.currentTimeMillis() - serviceCreatedAt < 4000L) return
        netRecoverRunnable?.let { mainHandler.removeCallbacks(it) }
        val r = Runnable {
            scope.launch(Dispatchers.IO) {
                try {
                    val now = System.currentTimeMillis()
                    val anyProtectedOrFresh = workers.values.any { rt ->
                        rt.status == "RUNNING" && (isWorkerProtected(rt) || (rt.lastSeenAt != null && (now - rt.lastSeenAt!!) < 20_000L))
                    }
                    if (!wasLost && anyProtectedOrFresh) {
                        delay(5_000L)
                    }
                    val hasHealthyRunning = workers.values.any { rt ->
                        rt.status == "RUNNING" && rt.phase == "IN_GAME"
                    }
                    val needTunnelReset = wasLost || !hasHealthyRunning
                    if (needTunnelReset) {
                        socksBridge.resetActiveTunnels()
                        proxyDeadRetryAt.clear()
                        logMsg(null, "🌐 Phát hiện đổi mạng (WiFi/5G) — đã làm mới kết nối proxy & kiểm tra các tab...", "warn")
                    } else {
                        logMsg(null, "🌐 Mạng dao động nhẹ nhưng các tab vẫn sống — giữ nguyên kết nối proxy đang hoạt động.", "info")
                    }
                    for ((id, rt) in workers.entries) {
                        if (rt.slotIndex !in 1..MAX_WORKER_SLOTS) continue
                        if (isWorkerProtected(rt)) continue
                        if (rt.status in listOf("LOGGING_IN", "RUNNING") && rt.phase in listOf("RETRYING", "LOADING")) {
                            val m = slotConns[rt.slotIndex]?.serviceMessenger ?: continue
                            if (!m.binder.isBinderAlive) continue
                            try {
                                m.send(Message.obtain(null, SlotProtocol.CMD_RELOAD).apply {
                                    replyTo = serviceMessenger
                                    data = Bundle().apply { putString(SlotProtocol.KEY_ACCOUNT_ID, id) }
                                })
                            } catch (_: Throwable) {}
                        }
                    }
                } catch (_: Throwable) {}
            }
        }
        netRecoverRunnable = r
        mainHandler.postDelayed(r, 2000L)
    }

    private fun runtimeStateFile(): File = File(filesDir, "data/runtime-state.json")

    private fun persistRuntimeState(runningScheduler: Boolean = schedulerRunning, extraActiveIds: Collection<String> = emptyList(), removeId: String? = null) {
        try {
            val activeIds = LinkedHashSet<String>()
            for ((id, rt) in workers) {
                if (rt.status in listOf("STARTING", "LOGGING_IN", "RUNNING", "TRANSFERRING", "PAUSED_VISIBLE") && !rt.manualPaused && !manualPausedIds.contains(id)) {
                    activeIds.add(id)
                }
            }
            activeIds.addAll(extraActiveIds)
            if (!removeId.isNullOrEmpty()) activeIds.remove(removeId)
            val obj = JSONObject().apply {
                put("schedulerRunning", runningScheduler)
                put("activeAccountIds", JSONArray(activeIds.toList()))
                put("updatedAt", System.currentTimeMillis())
            }
            val file = runtimeStateFile()
            file.parentFile?.mkdirs()
            val tmp = File(file.parentFile, "${file.name}.tmp")
            tmp.writeText(obj.toString(), Charsets.UTF_8)
            if (!tmp.renameTo(file)) {
                file.writeText(obj.toString(), Charsets.UTF_8)
                tmp.delete()
            }
        } catch (_: Throwable) {}
    }

    private fun restoreRuntimeStateIfNeeded() {
        val file = runtimeStateFile()
        if (!file.exists()) return
        try {
            val obj = JSONObject(file.readText(Charsets.UTF_8))
            val wantScheduler = obj.optBoolean("schedulerRunning", false)
            val arr = obj.optJSONArray("activeAccountIds")
            val savedIds = ArrayList<String>()
            if (arr != null) {
                for (i in 0 until arr.length()) {
                    val id = arr.optString(i, "")
                    if (id.isNotBlank()) savedIds.add(id)
                }
            }
            if (wantScheduler) {
                mainHandler.postDelayed({
                    if (!schedulerRunning) {
                        logMsg(null, "🔄 Đã tự khôi phục phiên chạy sau khi hệ thống tạm giải phóng nền", "warn")
                        startAllWithShiftPlan()
                    }
                }, 1500L)
            } else if (savedIds.isNotEmpty()) {
                mainHandler.postDelayed({
                    val validIds = savedIds.filter { store.getAccount(it) != null }
                    if (validIds.isNotEmpty()) {
                        logMsg(null, "🔄 Đã tự khôi phục ${validIds.size} tài khoản đang chạy sau khi hệ thống tạm giải phóng nền", "warn")
                        for (accId in validIds) {
                            try { startAccount(accId, bypassStagger = true) } catch (_: Exception) {}
                        }
                    }
                }, 1500L)
            }
        } catch (_: Throwable) {}
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        try {
            persistRuntimeState(runningScheduler = schedulerRunning)
            logMsg(null, "⚠️ Android yêu cầu tạm dừng dịch vụ nền (timeout FGS) — đã lưu phiên để tự khôi phục", "warn")
            stopSelf(startId)
        } catch (_: Throwable) {}
    }

    private fun ensureForegroundNotification() {
        try {
            createNotificationChannel()
            val initNotif = buildNotification("Sẵn sàng • Đang chờ lệnh")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(
                    NOTIF_ID,
                    initNotif,
                    android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
                )
            } else {
                startForeground(NOTIF_ID, initNotif)
            }
        } catch (_: Throwable) {}
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        ensureForegroundNotification()
        return START_STICKY
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        // Giữ nguyên dịch vụ nền & toàn bộ worker slot khi 1 cửa sổ UI đóng/rời khỏi đa nhiệm.
        logMsg(null, "ℹ️ Cửa sổ UI đã đóng — giữ nguyên dịch vụ nền & toàn bộ tab đang chạy.", "info")
    }

    override fun onBind(intent: Intent?): IBinder? = null

    fun addEventListener(cb: (String, JSONObject) -> Unit): () -> Unit {
        listeners.add(cb)
        return { listeners.remove(cb) }
    }

    private fun emitEvent(event: String, payload: JSONObject) {
        for (cb in listeners) {
            try {
                cb(event, payload)
            } catch (_: Throwable) {}
        }
    }

    private fun emitState() {
        if (!stateEmitPending.compareAndSet(false, true)) return
        scope.launch {
            try {
                val waitMs = (350L - (System.currentTimeMillis() - lastEmitStateAt)).coerceAtLeast(0L)
                if (waitMs > 0L) delay(waitMs)
                stateEmitPending.set(false)
                lastEmitStateAt = System.currentTimeMillis()
                emitEvent("state", getDashboardSnapshot())
                val now = System.currentTimeMillis()
                if (now - lastNotifUpdateAt >= 4000L) {
                    lastNotifUpdateAt = now
                    updateNotification()
                }
            } catch (_: Throwable) {
                stateEmitPending.set(false)
            }
        }
    }

    fun logMsg(accountId: String?, message: String, level: String = "info") {
        val acc = accountId?.let { store.getAccount(it) }
        val tag = acc?.let { it.charName.ifBlank { it.username } } ?: "HỆ THỐNG"
        val entry = LogEntry(
            id = "${System.currentTimeMillis()}-${UUID.randomUUID().toString().take(4)}",
            at = Instant.now().toString(),
            accountId = accountId,
            tag = tag,
            level = level,
            message = message
        )
        logs.add(entry)
        while (logs.size > 250) {
            try {
                logs.removeAt(0)
            } catch (_: Exception) {
                break
            }
        }
        emitEvent("log", entry.toJson())
    }

    private fun runtimeFor(accountId: String): WorkerRuntimeState =
        workers.computeIfAbsent(accountId) { WorkerRuntimeState(accountId = it) }

    fun syncProxies() {
        socksBridge.syncAll(store.listProxyGroups())
    }

    fun testProxyGroup(groupId: String): ProxyTestResult {
        val g = store.listProxyGroups().find { it.id == groupId }
            ?: throw IllegalArgumentException("Không tìm thấy cấu hình Proxy cho nhóm này.")
        val hostIp = socksBridge.fetchHostDirectIp()
        val res = socksBridge.testProxyGroup(g, store.getSettings().gameUrl, hostIp)
        val distinctTag = if (res.distinctFromHost) "(khác IP Gốc ✅)" else "(TRÙNG IP Gốc ⚠️)"
        logMsg(null, "🧪 Kiểm tra ${res.protocol} [${g.name}]: Exit IP ${res.exitIp}${if (res.colo.isNotEmpty()) " (${res.colo})" else ""} (${res.latencyMs}ms) $distinctTag", if (res.distinctFromHost) "success" else "warn")
        return res
    }

    private fun getMergedProxyGroups(): List<ProxyGroup> {
        val now = System.currentTimeMillis()
        val hint = sharedDirectCapHint
        return store.listProxyGroups().map { g ->
            if (g.id == "direct") {
                if (hint != null && now < hint.second) {
                    val hintCap = hint.first.coerceIn(1, g.maxOnline.coerceIn(1, MAX_ACCOUNTS_PER_IP))
                    if (hintCap < g.maxOnline) {
                        g.copy(maxOnline = hintCap, lastError = "IP dùng chung thiết bị khác (tạm chia sẻ $hintCap/$MAX_ACCOUNTS_PER_IP)")
                    } else g
                } else g
            } else {
                socksBridge.getEffectiveProxyGroup(g)
            }
        }
    }

    private fun getEffectiveTopology(): EffectiveTopology {
        val accounts = store.listAccounts()
        val groups = getMergedProxyGroups()
        val settings = store.getSettings()
        val runningEff = HashMap<String, String>()
        val activeStatuses = setOf("STARTING", "LOGGING_IN", "RUNNING", "TRANSFERRING", "PAUSED_VISIBLE")
        for ((id, rt) in workers) {
            if (rt.effectiveProxyGroupId.isNotEmpty() && rt.status in activeStatuses) {
                runningEff[id] = rt.effectiveProxyGroupId
            }
        }
        return buildEffectiveTopology(accounts, groups, runningEff, settings)
    }

    fun getRunningAccountsList(): List<AccountRecord> {
        val activeStatuses = setOf("STARTING", "LOGGING_IN", "RUNNING", "TRANSFERRING", "PAUSED_VISIBLE")
        return getEffectiveTopology().accounts.filter { acc ->
            workers[acc.id]?.status in activeStatuses
        }.map { acc ->
            val eff = workers[acc.id]?.effectiveProxyGroupId ?: ""
            if (eff.isNotEmpty() && eff != acc.proxyGroupId) acc.copy(proxyGroupId = eff) else acc
        }
    }

    private fun getPausedIdsSet(): Set<String> =
        workers.values.filter { it.status == "PAUSED_VISIBLE" }.map { it.accountId }.toSet()

    private fun getManualPausedIdsSet(): Set<String> {
        val res = synchronized(manualPausedIds) { manualPausedIds.toMutableSet() }
        for ((id, rt) in workers) {
            if (rt.manualPaused) res.add(id)
        }
        return res
    }

    private fun acquireWakeLocks(forceRenew: Boolean = false) {
        try {
            if (wakeLock == null) {
                val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
                wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "CloneAndroid::WakeLock").apply {
                    setReferenceCounted(false)
                }
            }
            if (forceRenew || wakeLock?.isHeld == false) {
                wakeLock?.acquire(12 * 3600_000L)
            }
            if (wifiLock == null) {
                val wm = applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
                @Suppress("DEPRECATION")
                val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) WifiManager.WIFI_MODE_FULL_LOW_LATENCY else WifiManager.WIFI_MODE_FULL_HIGH_PERF
                wifiLock = wm.createWifiLock(mode, "CloneAndroid::WifiLock").apply {
                    setReferenceCounted(false)
                }
            }
            if (forceRenew || wifiLock?.isHeld == false) {
                wifiLock?.acquire()
            }
        } catch (_: Throwable) {}
    }

    private fun releaseWakeLocks() {
        try {
            if (wakeLock?.isHeld == true) wakeLock?.release()
        } catch (_: Throwable) {}
        try {
            if (wifiLock?.isHeld == true) wifiLock?.release()
        } catch (_: Throwable) {}
    }

    private fun isMultiProfileEnabled(settings: AppSettings = store.getSettings()): Boolean {
        if (!settings.lowRamMode) return false
        return try {
            WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)
        } catch (_: Throwable) {
            false
        }
    }

    private fun cancelIdleKill(sc: SlotConn) {
        sc.idleKillRunnable?.let { mainHandler.removeCallbacks(it) }
        sc.idleKillRunnable = null
    }

    private fun killSlotProcess(slotIndex: Int) {
        val sc = synchronized(slotLock) {
            val s = slotConns[slotIndex] ?: return
            cancelIdleKill(s)
            if (s.boundAccountIds.isNotEmpty()) return
            slotDeadUntil[slotIndex] = System.currentTimeMillis() + 3000L
            slotConns.remove(slotIndex)
            s
        }
        try {
            sc.serviceMessenger?.send(Message.obtain(null, SlotProtocol.CMD_KILL_PROCESS))
        } catch (_: Throwable) {}
        sc.connection?.let { c ->
            try { unbindService(c) } catch (_: Throwable) {}
        }
        sc.serviceMessenger = null
        sc.connection = null
        sc.bindReadyDeferred = null
        sc.proxyGroupId = ""
    }

    private fun scheduleIdleKill(sc: SlotConn, delayMs: Long = 5000L) {
        if (sc.boundAccountIds.isNotEmpty()) return
        cancelIdleKill(sc)
        val r = Runnable {
            if (sc.boundAccountIds.isEmpty()) {
                killSlotProcess(sc.slotIndex)
            }
        }
        sc.idleKillRunnable = r
        mainHandler.postDelayed(r, delayMs)
    }

    private suspend fun bindSlotMessenger(slotIndex: Int): Messenger {
        var isCreator = false
        var createdDef: CompletableDeferred<Messenger>? = null
        var createdConn: ServiceConnection? = null
        var waitDef: CompletableDeferred<Messenger>? = null

        val fast = synchronized(slotLock) {
            val sc = slotConns.computeIfAbsent(slotIndex) { SlotConn(it) }
            cancelIdleKill(sc)
            val alive = sc.serviceMessenger?.takeIf { it.binder.isBinderAlive }
            if (alive != null) return@synchronized Pair(sc, alive)
            val existingDef = sc.bindReadyDeferred
            if (existingDef != null && !existingDef.isCompleted) {
                waitDef = existingDef
                return@synchronized Pair(sc, null)
            }
            val def = CompletableDeferred<Messenger>()
            sc.bindReadyDeferred = def
            createdDef = def
            waitDef = def
            isCreator = true
            Pair(sc, null)
        }
        if (fast.second != null) return fast.second!!
        val sc = fast.first

        if (!isCreator) {
            val targetDef = waitDef ?: throw IllegalStateException("Timeout chờ kết nối tiến trình slot $slotIndex")
            return withTimeoutOrNull(15_000L) { targetDef.await() }
                ?: throw IllegalStateException("Timeout chờ kết nối tiến trình slot $slotIndex")
        }

        val def = createdDef!!
        val handleLostAccounts = { reason: String ->
            val lostIds = synchronized(sc.boundAccountIds) {
                val copy = sc.boundAccountIds.toList()
                sc.boundAccountIds.clear()
                copy
            }
            for (lostAccId in lostIds) {
                val rt = workers[lostAccId]
                if (rt != null && rt.status !in listOf("STOPPED", "PAUSED_VISIBLE")) {
                    val wasActiveRun = rt.status in listOf("LOGGING_IN", "RUNNING", "STARTING")
                    rt.status = "ERROR"
                    rt.phase = "SLOT_ERROR"
                    rt.error = reason
                    rt.slotIndex = 0
                    emitState()
                    if (wasActiveRun && !rt.manualPaused && !rt.finishingOut && !manualPausedIds.contains(lostAccId)) {
                        val seq = lostRestartSeq.getAndIncrement() % 6
                        val delayMs = 6000L + seq * 5000L
                        logMsg(lostAccId, "⚠️ $reason -> tự khởi động lại acc sau ${delayMs / 1000.0}s (chống OOM storm)", "warn")
                        mainHandler.postDelayed({
                            val cur = workers[lostAccId]
                            if (cur != null && !cur.manualPaused && !manualPausedIds.contains(lostAccId) && cur.status !in listOf("STOPPED", "PAUSED_VISIBLE")) {
                                try { startAccount(lostAccId, bypassStagger = true) } catch (_: Exception) {}
                            }
                        }, delayMs)
                    }
                }
            }
        }

        val conn = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
                val m = Messenger(service)
                synchronized(slotLock) {
                    sc.serviceMessenger = m
                    if (sc.bindReadyDeferred === def) sc.bindReadyDeferred = null
                }
                try {
                    val reg = Message.obtain(null, SlotProtocol.CMD_REGISTER_CLIENT)
                    reg.replyTo = serviceMessenger
                    m.send(reg)
                } catch (_: Throwable) {}
                def.complete(m)
            }

            override fun onServiceDisconnected(name: ComponentName?) {
                val staleConn = synchronized(slotLock) {
                    sc.serviceMessenger = null
                    if (sc.bindReadyDeferred === def) sc.bindReadyDeferred = null
                    val c = sc.connection
                    sc.connection = null
                    if (sc.boundAccountIds.isEmpty()) slotConns.remove(slotIndex, sc)
                    c
                }
                if (staleConn != null) {
                    try { unbindService(staleConn) } catch (_: Throwable) {}
                }
                slotDeadUntil[slotIndex] = System.currentTimeMillis() + 3000L
                handleLostAccounts("Tiến trình slot $slotIndex đã bị ngắt")
            }

            override fun onBindingDied(name: ComponentName?) {
                val staleConn = synchronized(slotLock) {
                    sc.serviceMessenger = null
                    if (sc.bindReadyDeferred === def) sc.bindReadyDeferred = null
                    val c = sc.connection
                    sc.connection = null
                    if (sc.boundAccountIds.isEmpty()) slotConns.remove(slotIndex, sc)
                    c
                }
                if (staleConn != null) {
                    try { unbindService(staleConn) } catch (_: Throwable) {}
                }
                slotDeadUntil[slotIndex] = System.currentTimeMillis() + 3000L
                if (!def.isCompleted) {
                    def.completeExceptionally(IllegalStateException("Binding :slot$slotIndex đã chết (onBindingDied)"))
                }
                handleLostAccounts("Binding :slot$slotIndex đã ngắt đột ngột")
            }

            override fun onNullBinding(name: ComponentName?) {
                val staleConn = synchronized(slotLock) {
                    sc.serviceMessenger = null
                    if (sc.bindReadyDeferred === def) sc.bindReadyDeferred = null
                    val c = sc.connection
                    sc.connection = null
                    if (sc.boundAccountIds.isEmpty()) slotConns.remove(slotIndex, sc)
                    c
                }
                if (staleConn != null) {
                    try { unbindService(staleConn) } catch (_: Throwable) {}
                }
                slotDeadUntil[slotIndex] = System.currentTimeMillis() + 3000L
                if (!def.isCompleted) {
                    def.completeExceptionally(IllegalStateException("Dịch vụ :slot$slotIndex trả về null binding"))
                }
            }
        }
        createdConn = conn
        synchronized(slotLock) {
            sc.connection = conn
        }
        val intent = Intent(this, slotServiceClassForIndex(slotIndex))
        var bindFlags = Context.BIND_AUTO_CREATE or Context.BIND_IMPORTANT or Context.BIND_ABOVE_CLIENT
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            bindFlags = bindFlags or Context.BIND_INCLUDE_CAPABILITIES
        }
        val cleanupFailedBind = {
            synchronized(slotLock) {
                if (sc.bindReadyDeferred === def) sc.bindReadyDeferred = null
                if (sc.connection === createdConn) sc.connection = null
                sc.serviceMessenger = null
                slotDeadUntil[slotIndex] = System.currentTimeMillis() + 3000L
                if (sc.boundAccountIds.isEmpty()) slotConns.remove(slotIndex, sc)
            }
            try { unbindService(conn) } catch (_: Throwable) {}
        }
        try {
            val ok = bindService(intent, conn, bindFlags)
            if (!ok) {
                cleanupFailedBind()
                throw IllegalStateException("Không thể khởi tạo dịch vụ WebView :slot$slotIndex")
            }
            val result = withTimeoutOrNull(15_000L) { def.await() }
            if (result == null) {
                cleanupFailedBind()
                throw IllegalStateException("Không phản hồi từ tiến trình :slot$slotIndex")
            }
            return result
        } catch (err: Throwable) {
            cleanupFailedBind()
            throw err
        }
    }

    private fun allocateSlotForAccount(
        accountId: String,
        proxyGroupId: String,
        useMultiProfile: Boolean,
        avoidSlotIndex: Int = 0
    ): Int = synchronized(slotLock) {
        val pid = proxyGroupId.ifBlank { "direct" }
        val now = System.currentTimeMillis()
        val isCooling = { idx: Int -> (slotDeadUntil[idx] ?: 0L) > now }
        // v2: Group up to MAX_ACCOUNTS_PER_IP (2) accounts of the SAME IP group into 1 process (:slot1..:slot3)
        // via isolated WebViewProfile -> 6 accounts run in only 3 OS processes!
        if (useMultiProfile) {
            val sameIp = slotConns.values.firstOrNull { sc ->
                sc.slotIndex != avoidSlotIndex && !isCooling(sc.slotIndex) &&
                    sc.proxyGroupId == pid && sc.boundAccountIds.isNotEmpty() && sc.boundAccountIds.size < MAX_ACCOUNTS_PER_IP
            }
            if (sameIp != null) {
                cancelIdleKill(sameIp)
                sameIp.boundAccountIds.add(accountId)
                return@synchronized sameIp.slotIndex
            }
        }
        // Otherwise prefer an already-alive empty process
        val warmEmpty = slotConns.values.firstOrNull {
            it.slotIndex != avoidSlotIndex && !isCooling(it.slotIndex) && it.boundAccountIds.isEmpty()
        }
        if (warmEmpty != null) {
            cancelIdleKill(warmEmpty)
            warmEmpty.proxyGroupId = pid
            warmEmpty.boundAccountIds.add(accountId)
            return@synchronized warmEmpty.slotIndex
        }
        // Otherwise allocate a fresh dedicated OS process (:slot1..:slot8)
        val used = slotConns.values.mapNotNull { sc ->
            if (sc.boundAccountIds.isNotEmpty()) sc.slotIndex else null
        }.toSet()
        for (pass in 0..1) {
            for (i in 1..MAX_WORKER_SLOTS) {
                if (used.contains(i)) continue
                if (pass == 0 && (i == avoidSlotIndex || isCooling(i))) continue
                val sc = slotConns.computeIfAbsent(i) { SlotConn(it) }
                cancelIdleKill(sc)
                sc.proxyGroupId = pid
                sc.boundAccountIds.add(accountId)
                return@synchronized i
            }
        }
        throw IllegalStateException("Tất cả $MAX_WORKER_SLOTS slot WebView đều đang bận.")
    }

    private fun handleWorkerEvent(msg: Message) {
        val b = msg.data
        when (msg.what) {
            SlotProtocol.EVT_STATUS -> {
                val accId = b.getString(SlotProtocol.KEY_ACCOUNT_ID, "")
                val rt = workers[accId] ?: return
                if (rt.status in listOf("STOPPED", "PAUSED_VISIBLE")) return
                rt.lastSeenAt = System.currentTimeMillis()
                if (b.getBoolean(SlotProtocol.KEY_PROFILE_FALLBACK, false)) {
                    forceIsolatedAccountIds.add(accId)
                    slotConns[rt.slotIndex]?.let { sc ->
                        sc.boundAccountIds.remove(accId)
                        if (sc.boundAccountIds.isEmpty()) scheduleIdleKill(sc)
                    }
                    rt.slotIndex = 0
                    rt.status = "STOPPED"
                    rt.phase = "OFFLINE"
                    rt.error = ""
                    logMsg(accId, "⚠️ Multi-Profile không khả dụng cho acc — tự tách sang process riêng", "warn")
                    emitState()
                    mainHandler.postDelayed({
                        try { startAccount(accId, bypassStagger = true) } catch (_: Exception) {}
                    }, 600L)
                    return
                }
                val newStatus = b.getString(SlotProtocol.KEY_STATUS, rt.status)
                if (rt.status != "TRANSFERRING") {
                    rt.status = newStatus
                }
                rt.phase = b.getString(SlotProtocol.KEY_PHASE, rt.phase)
                val nextPhase = rt.phase
                val err = b.getString(SlotProtocol.KEY_ERROR, "")
                if (newStatus == "RUNNING") {
                    rt.error = ""
                    rt.ipFullStreak = 0
                    rt.kickRecoverStreak = 0
                    rt.proxyDead = false
                } else if (nextPhase != "IP_FULL" && err.isEmpty()) {
                    rt.error = ""
                } else if (err.isNotEmpty()) {
                    rt.error = err
                }
                if (b.containsKey(SlotProtocol.KEY_PROXY_DEAD)) {
                    rt.proxyDead = b.getBoolean(SlotProtocol.KEY_PROXY_DEAD, rt.proxyDead)
                }
                if (b.containsKey(SlotProtocol.KEY_STALL_ALERT)) {
                    rt.stallAlert = b.getString(SlotProtocol.KEY_STALL_ALERT, rt.stallAlert)
                }
                if (nextPhase != "IP_FULL") {
                    rt.ipFullStreak = 0
                }
                if (nextPhase == "KICK_RECOVERING") {
                    rt.kickRecoverStreak++
                    if (rt.kickRecoverStreak >= 6) {
                        rt.actionStatus = "Tranh phiên (#ssHere · thiết bị/cửa sổ khác đang mở acc này)"
                        val nowK = System.currentTimeMillis()
                        val lastK = lastKickAlertAt[accId] ?: 0L
                        if (nowK - lastK >= 60_000L) {
                            lastKickAlertAt[accId] = nowK
                            val uName = store.getAccount(accId)?.username ?: accId
                            logMsg(accId, "⚠️ [$uName] Liên tục bị tranh phiên (#ssHere > 15s) — kiểm tra PC hoặc tab khác đang đăng nhập acc này!", "warn")
                        }
                    }
                } else {
                    rt.kickRecoverStreak = 0
                }
                val ch = b.getString(SlotProtocol.KEY_CHAR_NAME, "")
                if (ch.isNotEmpty()) onCharNameDetected(accId, ch)
                val gold = b.getLong(SlotProtocol.KEY_GOLD, -1L)
                if (gold >= 0L) rt.gold = kotlin.math.floor(gold / 10000.0).toLong()
                val knb = b.getLong(SlotProtocol.KEY_KNB, -1L)
                if (knb >= 0L) rt.knb = knb
                val map = b.getString(SlotProtocol.KEY_MAP_NAME, "")
                if (map.isNotEmpty()) rt.mapName = map
                val act = b.getString(SlotProtocol.KEY_ACTION_STATUS, "")
                if (newStatus != "RUNNING" && rt.kickRecoverStreak < 6 && act.isNotEmpty()) rt.actionStatus = act
                rt.heapMb = b.getDouble(SlotProtocol.KEY_HEAP_MB, rt.heapMb)
                rt.autoInstalled = b.getBoolean(SlotProtocol.KEY_AUTO_INSTALLED, rt.autoInstalled)
                if (nextPhase == "IP_FULL" && schedulerRunning && !rt.finishingOut) {
                    rt.ipFullStreak++
                    if (rt.ipFullStreak >= 2) {
                        rt.finishingOut = true
                        val accObj = store.getAccount(accId)
                        val curGrp = rt.effectiveProxyGroupId.ifBlank { accObj?.proxyGroupId ?: "direct" }
                        val runningList = getRunningAccountsList()
                        val confirmedInGame = runningList.count { other ->
                            other.id != accId && other.proxyGroupId.ifBlank { "direct" } == curGrp &&
                                workers[other.id]?.status in listOf("RUNNING", "TRANSFERRING")
                        }
                        val grpObj = getMergedProxyGroups().find { it.id == curGrp }
                        val maxCap = (grpObj?.maxOnline ?: MAX_ACCOUNTS_PER_IP).coerceIn(1, MAX_ACCOUNTS_PER_IP)
                        if (curGrp == "direct" && confirmedInGame in 1 until maxCap) {
                            sharedDirectCapHint = confirmedInGame to (System.currentTimeMillis() + 10 * 60_000L)
                        }
                        ipCooldownUntil[accId] = System.currentTimeMillis() + 90_000L
                        val waitErr = "Tạm chờ 90s do IP đủ $MAX_ACCOUNTS_PER_IP phiên (máy này: $confirmedInGame/$maxCap)"
                        val uName = accObj?.username ?: accId
                        logMsg(accId, "⚠️ [$uName] Nhóm \"${grpObj?.name ?: curGrp}\" báo đủ $MAX_ACCOUNTS_PER_IP phiên (ip_du · máy này đang $confirmedInGame/$maxCap) → tạm nghỉ 90s tiết kiệm pin/RAM!", "warn")
                        scope.launch {
                            try {
                                stopAccount(accId, gracefulLogout = false)
                                rt.status = "ERROR"
                                rt.error = waitErr
                                emitState()
                                runSchedulerStep()
                            } finally {
                                rt.finishingOut = false
                            }
                        }
                        return
                    }
                }
                emitState()
            }

            SlotProtocol.EVT_BRIDGE_MSG -> {
                val accId = b.getString(SlotProtocol.KEY_ACCOUNT_ID, "")
                val raw = b.getString(SlotProtocol.KEY_PAYLOAD, "")
                handlePageBridge(accId, raw)
            }

            SlotProtocol.EVT_SNAPSHOT -> {
                val accId = b.getString(SlotProtocol.KEY_ACCOUNT_ID, "")
                val snapStr = b.getString(SlotProtocol.KEY_SNAPSHOT, "")
                if (accId.isNotEmpty() && snapStr.isNotEmpty()) {
                    try {
                        store.saveSessionSnapshot(accId, JSONObject(snapStr))
                    } catch (_: Exception) {}
                }
            }

            SlotProtocol.EVT_SURFACE_PACKAGE -> {
                val accId = b.getString(SlotProtocol.KEY_ACCOUNT_ID, "")
                val pkg = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
                    b.getParcelable(SlotProtocol.KEY_SURFACE_PACKAGE, android.os.Parcelable::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    b.getParcelable(SlotProtocol.KEY_SURFACE_PACKAGE)
                }
                if (pkg != null) {
                    if (accId.isNotEmpty() && visibleSurfaceRequests.containsKey(accId) && onSurfacePackageReady != null) {
                        val w = b.getInt(SlotProtocol.KEY_WIDTH, 1080)
                        val h = b.getInt(SlotProtocol.KEY_HEIGHT, 1600)
                        mainHandler.post {
                            val cb = onSurfacePackageReady
                            if (cb != null && visibleSurfaceRequests.containsKey(accId)) {
                                cb.invoke(accId, pkg, w, h)
                            } else if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R) {
                                try { (pkg as? android.view.SurfaceControlViewHost.SurfacePackage)?.release() } catch (_: Throwable) {}
                            }
                        }
                    } else if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R) {
                        try { (pkg as? android.view.SurfaceControlViewHost.SurfacePackage)?.release() } catch (_: Throwable) {}
                    }
                }
            }

            SlotProtocol.EVT_TRANSFER_RESULT,
            SlotProtocol.EVT_CLAIM_RESULT,
            SlotProtocol.EVT_SCAN_NAME_RESULT,
            SlotProtocol.EVT_INSPECT_SESSION,
            SlotProtocol.EVT_STOPPED,
            SlotProtocol.EVT_VUOT_AI_RESULT -> {
                val reqId = b.getString(SlotProtocol.KEY_REQUEST_ID, "")
                if (reqId.isNotEmpty()) {
                    pendingReplies.remove(reqId)?.complete(b)
                }
            }
        }
    }

    private fun handlePageBridge(accountId: String, rawPayload: String) {
        val msg = try {
            JSONObject(rawPayload)
        } catch (_: Exception) {
            return
        }
        val rt = runtimeFor(accountId)
        rt.lastSeenAt = System.currentTimeMillis()
        when (msg.optString("type")) {
            "gameLog" -> logMsg(accountId, msg.optString("data", ""))
            "charName" -> onCharNameDetected(accountId, msg.optString("data", ""))
            "marketOrderAlert" -> {
                val oid = msg.optLong("orderId", 0L)
                if (oid > 0L) scope.launch { runMarketShardSellScan(orderId = oid, manual = false) }
            }
            "inputFocus" -> {
                val d = msg.optJSONObject("data") ?: return
                val value = d.optString("value", "")
                val placeholder = d.optString("placeholder", "")
                val inputType = d.optString("inputType", "text")
                val inputMode = d.optString("inputMode", "")
                mainHandler.post {
                    onInputFocusRequested?.invoke(accountId, value, placeholder, inputType, inputMode)
                }
            }
            "mailClaimed" -> {
                val claimed = msg.optJSONObject("data")?.optInt("claimed", 0) ?: 0
                if (claimed > 0) {
                    val nowMs = System.currentTimeMillis()
                    rt.lastMailClaimedAt = nowMs
                    val accMail = store.getAccount(accountId)
                    if (findCaptainProxyGroup(accMail) != null) {
                        val holdMin = 15 + java.util.Random().nextInt(31)
                        rt.captainRelayHoldUntil = nowMs + holdMin * 60_000L
                        logMsg(accountId, "👑 Đội trưởng đã tự nhận $claimed thư — giữ đồ/KNB tối thiểu ${holdMin}p trước khi chuyển tiếp")
                    } else {
                        logMsg(accountId, "📬 Tự động nhận $claimed thư")
                    }
                }
            }
            "gameState" -> {
                val d = msg.optJSONObject("data") ?: return
                if (d.has("luong") && !d.isNull("luong")) {
                    val g = d.optLong("luong", 0L)
                    if (g > 0L) rt.gold = g
                }
                if (d.has("knb") && !d.isNull("knb")) {
                    val k = d.optLong("knb", -1L)
                    if (k >= 0L) rt.knb = k
                }
                val ten = d.optString("ten", "")
                if (ten.isNotEmpty()) onCharNameDetected(accountId, ten)
            }
            "multiSession" -> {
                val nowMs = System.currentTimeMillis()
                if (rt.lastSeenAt != null && nowMs - (rt.lastSeenAt ?: 0L) >= 0L) {
                    logMsg(accountId, "⚠️ Game báo trùng phiên đăng nhập ở thiết bị/cửa sổ khác!", "warn")
                }
            }
            "rareDrop" -> {
                val d = msg.optJSONObject("data") ?: return
                val name = d.optString("n", "")
                if (name.isNotEmpty() && d.optString("k") == "dp") {
                    val accRare = store.getAccount(accountId)
                    val vnClock = getVnClock()
                    val bossWinNow = getBossHkWindow(prepMinutes = 3, durationMinutes = BOSS_HK_DURATION_MIN)
                    val curAct = (rt.telemetry.optString("actionStatus").ifBlank { rt.telemetry.optString("actualMode") }).lowercase()
                    val dpSource = when {
                        curAct.contains("lbst") || curAct.contains("sát thủ") -> "Boss HK (LBST)"
                        bossWinNow.active -> "Boss HK (giờ)"
                        curAct.contains("dã tẩu") || curAct.contains("quest") || curAct.contains("dt") -> "Dã Tẩu"
                        else -> "Nhặt được"
                    }
                    val added = store.addRareLootEntry(
                        accountId = accountId,
                        username = accRare?.username ?: "",
                        charName = rt.charName.ifBlank { accRare?.charName ?: "" },
                        kind = "Đồ Phổ",
                        itemName = name,
                        source = dpSource,
                        vnDate = vnClock.vnDate
                    )
                    if (added) {
                        logMsg(accountId, "🎁 [$dpSource] Đồ Phổ: $name!", "success")
                    }
                }
            }
            "inGameAutoTgd" -> {
                val d = msg.optJSONObject("data") ?: return
                if (d.has("autoTgd") && !d.isNull("autoTgd")) {
                    store.syncInGameAutoTgd(
                        accId = accountId,
                        enabled = d.optBoolean("autoTgd", false),
                        clearPendingPush = d.optBoolean("clearPendingPush", false)
                    )
                }
            }
            "telemetry" -> {
                val d = msg.optJSONObject("data") ?: return
                rt.telemetry = d
                d.optJSONObject("ghSummary")?.let { gs ->
                    val sp = gs.optJSONArray("specials")
                    val sh = gs.optJSONArray("choicesShards")
                    if ((sp != null && sp.length() > 0) || (sh != null && sh.length() > 0)) {
                        latestGhMeta = JSONObject().apply {
                            put("specials", sp ?: JSONArray())
                            put("choicesShards", sh ?: JSONArray())
                            put("phase", gs.optString("phase", ""))
                        }
                    }
                }
                if (d.optBoolean("ghGateUnlocked", false)) {
                    val curGateAcc = store.getAccount(accountId)
                    if (curGateAcc != null && !curGateAcc.autoConfig.evGhGateUnlocked) {
                        store.upsertAccount(JSONObject().put("id", accountId).put("autoConfig", JSONObject().put("evGhGateUnlocked", true)))
                    }
                }
                if (d.has("expPerHour") && !d.isNull("expPerHour")) {
                    rt.expPerHour = d.optLong("expPerHour", 0L).coerceAtLeast(0L)
                }
                if (d.has("goldPerMin") && !d.isNull("goldPerMin")) {
                    rt.goldPerMin = d.optLong("goldPerMin", 0L).coerceAtLeast(0L)
                }
                val act = d.optString("actionStatus", "")
                if (act.isNotEmpty()) rt.actionStatus = act
                val telChar = d.optString("charName", "").trim()
                if (telChar.isNotEmpty()) onCharNameDetected(accountId, telChar)
                if (d.has("goldNow") && !d.isNull("goldNow")) {
                    val gNow = d.optLong("goldNow", -1L)
                    if (gNow >= 0L) rt.gold = kotlin.math.round(gNow / 10000.0).toLong()
                }
                if (d.has("knb") && !d.isNull("knb")) {
                    val kNow = d.optLong("knb", -1L)
                    if (kNow >= 0L) rt.knb = kNow
                }
                if (d.optInt("dhbDone", 0) >= 1 && rt.dhbDoneSeenAt == 0L) {
                    rt.dhbDoneSeenAt = System.currentTimeMillis()
                }
                val cleared = d.optString("bossHkClearedSlot", "")
                if (cleared.isNotEmpty()) {
                    val vnDate = getVnClock().vnDate
                    store.markAccountBossSlotDone(accountId, cleared, vnDate)
                    recordBossKillDuration(cleared, rt, vnDate)
                    triggerImmediateSchedulerStep()
                }
                val lbstKills = d.optInt("lbstBossHkKills", 0)
                if (lbstKills > 0) {
                    val vnDate = getVnClock().vnDate
                    store.recordAccountLbstBossKill(accountId, vnDate, lbstKills)
                }
                val ldgDate = getVnClock().vnDate
                val ldgPatch = JSONObject()
                val ktcBought = d.optInt("knbBoughtToday", 0)
                if (ktcBought > 0) ldgPatch.put("ktcBought", ktcBought)
                val wbDmg = d.optLong("wbDamage", 0L)
                if (wbDmg > 0L) {
                    ldgPatch.put("wbDamage", wbDmg)
                    if (wbDmg >= 1_000_000L || d.optBoolean("wbHit1m", false)) {
                        ldgPatch.put("wbHit1mSlot", d.optString("wbEventId", "").ifBlank { "$ldgDate-wb" })
                    }
                }
                if (ldgPatch.length() > 0) store.recordKnbLedger(accountId, ldgDate, ldgPatch)
                val gsEvs = d.optJSONArray("goldSetLedgerEvents")
                if (gsEvs != null && gsEvs.length() > 0) {
                    for (gi in 0 until gsEvs.length()) {
                        val ev = gsEvs.optJSONObject(gi) ?: continue
                        val ek = ev.optInt("kim", 0)
                        val ec = ev.optInt("exchanged", 0)
                        if (ek > 0 || ec > 0) {
                            store.recordKnbLedger(accountId, ldgDate, JSONObject().put("goldSetKim", ek).put("goldSetCount", ec))
                        }
                    }
                }
                val newRareArr = d.optJSONArray("newRareLoots")
                if (newRareArr != null && newRareArr.length() > 0) {
                    val vnNow = getVnClock().vnDate
                    val accRare = store.getAccount(accountId)
                    for (ri in 0 until newRareArr.length()) {
                        val rl = newRareArr.optJSONObject(ri) ?: continue
                        val rName = rl.optString("itemName", "")
                        val rKind = rl.optString("kind", "")
                        if (rName.isBlank() || rKind.isBlank()) continue
                        val rSrc = rl.optString("source", "")
                        val added = store.addRareLootEntry(
                            accountId = accountId,
                            username = accRare?.username ?: "",
                            charName = rt.charName.ifBlank { accRare?.charName ?: "" },
                            kind = rKind,
                            itemName = rName,
                            source = rSrc,
                            vnDate = vnNow
                        )
                        if (added) {
                            val srcTxt = if (rSrc.isNotBlank()) " [$rSrc]" else ""
                            logMsg(accountId, "🎁$srcTxt $rKind: $rName!", "success")
                        }
                    }
                }
                val accTel = store.getAccount(accountId)
                val vnDateTel = getVnClock().vnDate
                if (accTel != null && accTel.dailyProgress.farmDoneDate == vnDateTel && !accTel.autoConfig.thapNeDon) {
                    val incReasons = hasIncompleteServerConfirmedDaily(accTel, d)
                    if (incReasons.isNotEmpty()) {
                        store.clearAccountFarmDone(accountId)
                        logMsg(accountId, "🔧 [${accTel.username}] Đồng bộ lại HĐ ngày từ server: còn [${incReasons.joinToString(", ")}] (gỡ Xong ngày ảo)!", "warn")
                    }
                }
                val rawShort = d.optString("sectShort", "").trim()
                val rawSect = d.optString("sectName", "").trim()
                val rawSkill = d.optString("mainSkill", "").trim()
                if (rawShort.isNotEmpty() || rawSect.isNotEmpty() || rawSkill.isNotEmpty()) {
                    val (nextShort, nextSect, nextSkill) = normalizeSectInfo(rawShort, rawSect, rawSkill)
                    if (nextShort.isNotEmpty()) rt.sectShort = nextShort
                    if (nextSect.isNotEmpty()) rt.sectName = nextSect
                    if (nextSkill.isNotEmpty()) rt.mainSkill = nextSkill
                    store.updateAccountSect(accountId, nextShort, nextSect, nextSkill)
                }
                val smartTgdState = d.optString("smartTgdState", "").trim()
                if (smartTgdState.isNotEmpty()) {
                    val tgdUntil = if (d.has("tgdUntilMs") && !d.isNull("tgdUntilMs")) d.optLong("tgdUntilMs", -1L).takeIf { it >= 0L } else null
                    val clearDefer = if (smartTgdState == "ACTIVE" || smartTgdState == "BUY_NOW") 0L else null
                    store.updateAccountSmartTgd(
                        accId = accountId,
                        tgdUntilMs = tgdUntil,
                        smartTgdState = smartTgdState,
                        smartTgdNote = d.optString("smartTgdNote", ""),
                        deferredUntilMs = clearDefer
                    )
                }
                flushRunMeter(accountId, rt, vnDateTel, false)
                if (accTel != null && d.has("inGameAutoTgd") && !d.isNull("inGameAutoTgd") && !accTel.autoConfig.theGiaoDichPendingPush) {
                    store.syncInGameAutoTgd(accountId, d.optBoolean("inGameAutoTgd", false))
                }
                updateTowerSpeedTracker(accountId, rt, d)
            }
        }
        emitState()
    }

    private fun updateTowerSpeedTracker(accountId: String, rt: WorkerRuntimeState, tel: JSONObject) {
        val vnDate = getVnClock().vnDate
        val now = System.currentTimeMillis()
        val rawBest = if (tel.has("towerBest") && !tel.isNull("towerBest")) tel.optInt("towerBest", 0).coerceAtLeast(0) else 0
        val rawCur = if (tel.has("towerCurFloor") && !tel.isNull("towerCurFloor")) tel.optInt("towerCurFloor", 0).coerceAtLeast(0) else 0
        val rawLegacyFloor = if (tel.has("towerFloor") && !tel.isNull("towerFloor")) tel.optInt("towerFloor", 0).coerceAtLeast(0) else 0
        val rawAbs = if (rawBest > 0) rawBest else if (rawCur > 1) rawCur - 1 else rawLegacyFloor

        val acc = store.getAccount(accountId)
        if (rt.towerTrackDate.isNotEmpty() && rt.towerTrackDate != vnDate) {
            val nextStart = if (rawAbs > 0) rawAbs else (if (rt.towerAbsFloor > 0) rt.towerAbsFloor else (acc?.dailyProgress?.towerAbsFloor ?: 0))
            rt.towerLatestFloor = 0
            rt.towerStartFloorToday = if (nextStart > 0) nextStart else -1
            rt.towerLastInTowerFloor = 0
            rt.towerClearedToday = 0
            rt.towerMeasureStartAt = 0L
            rt.towerMeasureStartFloor = -1
            rt.towerLiveFpm = -1.0
            rt.towerSampleReady = false
            rt.lastTowerMetricPersistAt = now
            store.updateAccountTowerMetrics(
                accId = accountId,
                floorToday = 0,
                absFloor = if (rawAbs > 0) rawAbs else null,
                startFloorToday = if (rt.towerStartFloorToday >= 0) rt.towerStartFloorToday else null,
                floorDate = vnDate,
                nowMs = now
            )
        } else if (rt.towerTrackDate.isEmpty() && acc != null) {
            if (acc.dailyProgress.towerFloorDate == vnDate) {
                if (acc.dailyProgress.towerStartFloorToday >= 0) {
                    rt.towerStartFloorToday = acc.dailyProgress.towerStartFloorToday
                }
                if (acc.dailyProgress.towerFloorToday > 0) {
                    rt.towerClearedToday = acc.dailyProgress.towerFloorToday
                    rt.towerLatestFloor = acc.dailyProgress.towerFloorToday
                }
            } else {
                val baseline = if (rawAbs > 0) rawAbs else acc.dailyProgress.towerAbsFloor
                rt.towerStartFloorToday = if (baseline > 0) baseline else -1
                rt.towerClearedToday = 0
                rt.towerLatestFloor = 0
            }
        }
        rt.towerTrackDate = vnDate

        val serverConfirmed = tel.optBoolean("towerServerConfirmed", false)
        val paidLimit = if (tel.has("towerPaidLimit") && !tel.isNull("towerPaidLimit") && tel.optInt("towerPaidLimit", 0) > 0) {
            tel.optInt("towerPaidLimit", 0)
        } else 0
        val cfgLimit = (acc?.autoConfig?.towerDailyLimit ?: 0).coerceAtLeast(0)
        val effectiveCap = when {
            cfgLimit > 0 -> cfgLimit
            paidLimit > 0 -> paidLimit
            else -> 500
        }
        val keepAfterLimit = acc?.autoConfig?.towerAfterLimitMode == "keep"
        val rawToday = if (tel.has("towerToday") && !tel.isNull("towerToday") && tel.optInt("towerToday", -1) >= 0) {
            tel.optInt("towerToday", -1)
        } else -1
        if (rawAbs > 0) {
            rt.towerAbsFloor = rawAbs
            if (rt.towerStartFloorToday < 0) {
                rt.towerStartFloorToday = rawAbs
            }
        }

        // Không cộng dồn rawCur vì mỗi lần vào lại Tháp game bắt đầu ở towerBest - 4 (gây cộng ảo +4 tầng).
        val inTowerNow = tel.optBoolean("inTower", false)
        if (inTowerNow && rawCur > 0) {
            rt.towerLastInTowerFloor = rawCur
        } else if (!inTowerNow) {
            rt.towerLastInTowerFloor = 0
        }

        val paidTodaySrv = if (tel.has("towerPaidToday") && !tel.isNull("towerPaidToday")) tel.optInt("towerPaidToday", -1) else -1
        val effectiveServerToday = if (rawToday >= 0) rawToday else paidTodaySrv
        val serverExplicitlyUnderLimit = serverConfirmed && paidTodaySrv >= 0 && paidLimit > 0 && paidTodaySrv < paidLimit
        if (serverConfirmed && effectiveServerToday in 0 until effectiveCap) {
            if (acc != null && (acc.dailyProgress.towerDoneDate == vnDate || acc.dailyProgress.towerServerCappedDate == vnDate)) {
                store.clearAccountTowerDone(
                    accId = accountId,
                    floorToday = effectiveServerToday,
                    absFloor = if (rawAbs > 0) rawAbs else null
                )
                logMsg(accountId, "🔧 [${acc.username}] Đồng bộ lại bộ đếm Tháp từ server: $effectiveServerToday/$effectiveCap tầng (gỡ trạng thái đủ/khóa Tháp ảo)!", "warn")
                pushAutoConfigToRunning(accountId, immediate = true)
            }
        }

        if (tel.optBoolean("towerDailyCapped", false) && !serverExplicitlyUnderLimit) {
            val rawCap = tel.optInt("towerDailyCapCount", 0)
            val capCnt = if (rawCap > 0) rawCap else if (paidLimit > 0) paidLimit else 500
            if (acc == null || acc.dailyProgress.towerServerCappedDate != vnDate || acc.dailyProgress.towerServerCapCount < capCnt) {
                store.updateAccountTowerMetrics(
                    accId = accountId,
                    serverCappedDate = vnDate,
                    serverCapCount = capCnt,
                    nowMs = now
                )
            }
        }

        val deltaFromStart = if (rawAbs > 0 && rt.towerStartFloorToday >= 0) {
            (rawAbs - rt.towerStartFloorToday).coerceAtLeast(0)
        } else 0
        val effectiveToday = when {
            serverConfirmed && rawToday >= 0 -> rawToday
            rawToday >= 0 -> rawToday
            else -> deltaFromStart
        }
        rt.towerClearedToday = effectiveToday

        if (serverConfirmed && !keepAfterLimit && rawToday >= effectiveCap) {
            rt.towerLatestFloor = effectiveToday
            store.updateAccountTowerMetrics(
                accId = accountId,
                floorToday = effectiveToday,
                absFloor = if (rawAbs > 0) rawAbs else null,
                startFloorToday = if (rt.towerStartFloorToday >= 0) rt.towerStartFloorToday else null,
                floorDate = vnDate,
                nowMs = now
            )
            store.markAccountTowerDone(accountId, vnDate)
            return
        }

        rt.towerLatestFloor = effectiveToday
        val needPersistImmediate = acc == null ||
            (rawAbs > 0 && acc.dailyProgress.towerAbsFloor != rawAbs) ||
            (acc.dailyProgress.towerFloorDate != vnDate) ||
            (acc.dailyProgress.towerFloorToday != effectiveToday)
        if (needPersistImmediate && (!inTowerNow || rt.lastTowerMetricPersistAt == 0L || (now - rt.lastTowerMetricPersistAt) >= 10_000L || effectiveToday > (acc?.dailyProgress?.towerFloorToday ?: 0))) {
            rt.lastTowerMetricPersistAt = now
            store.updateAccountTowerMetrics(
                accId = accountId,
                floorToday = effectiveToday,
                absFloor = if (rawAbs > 0) rawAbs else null,
                startFloorToday = if (rt.towerStartFloorToday >= 0) rt.towerStartFloorToday else null,
                floorDate = vnDate,
                nowMs = now
            )
        }

        if (!inTowerNow) return

        if (rt.towerMeasureStartAt == 0L || effectiveToday < rt.towerMeasureStartFloor) {
            rt.towerMeasureStartAt = now
            rt.towerMeasureStartFloor = effectiveToday
            rt.towerLiveFpm = -1.0
            rt.towerSampleReady = false
            store.updateAccountTowerMetrics(
                accId = accountId,
                floorToday = effectiveToday,
                absFloor = if (rawAbs > 0) rawAbs else null,
                startFloorToday = if (rt.towerStartFloorToday >= 0) rt.towerStartFloorToday else null,
                floorDate = vnDate,
                nowMs = now
            )
            return
        }

        val elapsedMs = now - rt.towerMeasureStartAt
        val gained = (effectiveToday - rt.towerMeasureStartFloor.coerceAtLeast(0)).coerceAtLeast(0)
        val sampleMs = getTowerSampleMs(rawAbs)
        if (elapsedMs >= sampleMs || (gained >= 1 && elapsedMs >= TOWER_SAMPLE_MS)) {
            val fpm = (kotlin.math.round((gained.toDouble() / (elapsedMs.toDouble() / 60_000.0)) * 100.0) / 100.0).coerceAtMost(120.0)
            rt.towerLiveFpm = fpm
            rt.towerSampleReady = true
            if (rt.lastTowerMetricPersistAt == 0L || (now - rt.lastTowerMetricPersistAt) >= 60_000L) {
                rt.lastTowerMetricPersistAt = now
                store.updateAccountTowerMetrics(
                    accId = accountId,
                    speedFpm = fpm,
                    speedDate = vnDate,
                    floorToday = effectiveToday,
                    absFloor = if (rawAbs > 0) rawAbs else null,
                    startFloorToday = if (rt.towerStartFloorToday >= 0) rt.towerStartFloorToday else null,
                    floorDate = vnDate,
                    nowMs = now
                )
            }
        }
    }

    private fun recordBossKillDuration(slotId: String, rt: WorkerRuntimeState?, vnDate: String) {
        val normSlot = normalizeSlotId(slotId)
        if (normSlot.isEmpty()) return
        synchronized(bossSlotDurationsSec) {
            if (bossStatsDate != vnDate) {
                bossStatsDate = vnDate
                bossTodayDurationsSec.clear()
                bossStatsSlotId = ""
                bossSlotDurationsSec.clear()
            }
            if (bossStatsSlotId != normSlot) {
                bossStatsSlotId = normSlot
                bossSlotDurationsSec.clear()
            }
            if (rt != null && rt.bossSlotTimedId == normSlot) return
            if (rt != null) rt.bossSlotTimedId = normSlot
            val baseAt = when {
                rt != null && rt.bossSlotStartedAt > 0L -> rt.bossSlotStartedAt
                rt?.startedAt != null && rt.startedAt!! > 0L -> rt.startedAt!!
                else -> 0L
            }
            if (baseAt <= 0L) return
            val durSec = ((System.currentTimeMillis() - baseAt) / 1000L).toInt().coerceIn(1, 1800)
            rt?.accountId?.takeIf { it.isNotEmpty() }?.let { store.recordAccountBossDuration(it, durSec) }
            bossSlotDurationsSec.add(durSec)
            if (bossSlotDurationsSec.size > 500) bossSlotDurationsSec.removeAt(0)
            bossTodayDurationsSec.add(durSec)
            if (bossTodayDurationsSec.size > 500) bossTodayDurationsSec.removeAt(0)
        }
    }

    private fun flushRunMeter(accountId: String, rt: WorkerRuntimeState?, vnDate: String, forcePersist: Boolean = false) {
        if (rt == null) return
        val now = System.currentTimeMillis()
        if (rt.status !in listOf("RUNNING", "TRANSFERRING")) {
            rt.lastRunMeterAt = 0L
            return
        }
        if (rt.lastRunMeterAt <= 0L) {
            rt.lastRunMeterAt = if (rt.startedAt != null && rt.startedAt!! > 0L) maxOf(rt.startedAt!!, now - 60_000L) else now
            return
        }
        val elapsedSec = ((now - rt.lastRunMeterAt) / 1000L)
        if (elapsedSec <= 0L) return
        if (!forcePersist && elapsedSec < 60L) return
        rt.lastRunMeterAt = now
        store.addAccountRunSeconds(accountId, elapsedSec.coerceAtMost(3600L), vnDate, persist = forcePersist || elapsedSec >= 120L)
    }

    private fun nextNoonVnMs(nowMs: Long = System.currentTimeMillis()): Long {
        val cal = java.util.Calendar.getInstance(java.util.TimeZone.getTimeZone("GMT+7")).apply {
            timeInMillis = nowMs
            set(java.util.Calendar.HOUR_OF_DAY, 12)
            set(java.util.Calendar.MINUTE, 0)
            set(java.util.Calendar.SECOND, 0)
            set(java.util.Calendar.MILLISECOND, 0)
        }
        if (cal.timeInMillis <= nowMs) cal.add(java.util.Calendar.DAY_OF_MONTH, 1)
        return cal.timeInMillis
    }

    private fun triggerImmediateSchedulerStep() {
        if (!schedulerRunning) return
        if (bossStepDebounceJob?.isActive == true) return
        bossStepDebounceJob = scope.launch {
            delay(300L)
            if (schedulerRunning && !watchdogBusy) {
                try { runSchedulerStep() } catch (_: Throwable) {}
            }
        }
    }

    private fun onCharNameDetected(accountId: String, rawName: String): Boolean {
        val name = rawName.trim()
        val folded = java.text.Normalizer.normalize(name, java.text.Normalizer.Form.NFD)
            .replace(Regex("[\\u0300-\\u036f]"), "")
            .replace("đ", "d").replace("Đ", "d")
            .lowercase()
            .replace(Regex("\\s+"), " ").trim()
        val bogusNames = setOf(
            "vo lam idle", "thieu lam phai", "thieu lam", "thien vuong bang", "thien vuong",
            "duong mon", "ngu doc giao", "ngu doc", "nga mi phai", "nga mi",
            "thuy yen mon", "thuy yen", "cai bang", "thien nhan giao", "thien nhan",
            "vo dang phai", "vo dang", "con lon phai", "con lon"
        )
        if (name.isEmpty() || folded in bogusNames) return false
        val acc = store.getAccount(accountId) ?: return false
        val rt = runtimeFor(accountId)
        val isNew = acc.charName != name
        rt.charName = name
        if (isNew) {
            store.upsertAccount(JSONObject().apply {
                put("id", acc.id)
                put("charName", name)
            })
        }
        if (acc.role == "MAIN") {
            syncMainCharNameToClones(acc.id, name, isNew)
        }
        emitState()
        return true
    }

    fun syncMainCharNameToClones(mainAccId: String, charName: String, forceLog: Boolean = false): Int {
        val name = charName.trim()
        if (name.isEmpty() || name.equals("võ lâm idle", ignoreCase = true)) return 0
        val accounts = store.listAccounts()
        val firstMain = accounts.find { it.role == "MAIN" }
        val isPrimaryMain = firstMain?.id == mainAccId
        var syncedCount = 0
        for (acc in accounts) {
            if (acc.role != "CLONE") continue
            val linked = acc.mainAccountId == mainAccId || (isPrimaryMain && acc.mainAccountId.isEmpty())
            if (!linked) continue
            if (acc.transferConfig.targetMainCharName != name) {
                store.upsertAccount(JSONObject().apply {
                    put("id", acc.id)
                    put("transferConfig", acc.transferConfig.copy(targetMainCharName = name).toJson())
                })
                syncedCount++
            }
        }
        if (forceLog || syncedCount > 0) {
            val extra = if (syncedCount > 0) " — tự đồng bộ dồn Thư cho $syncedCount Clone" else ""
            logMsg(mainAccId, "👑 Đã xác định tên Nick Chính (Main): [$name]$extra", "success")
            emitState()
        }
        return syncedCount
    }

    private fun normNameKey(s: String): String =
        Normalizer.normalize(s.trim(), Normalizer.Form.NFD)
            .replace(Regex("[\\u0300-\\u036f]"), "")
            .replace('đ', 'd')
            .replace('Đ', 'd')
            .lowercase()
            .replace(Regex("\\s+"), " ")
            .trim()

    private fun findCaptainProxyGroup(acc: AccountRecord?): ProxyGroup? {
        if (acc == null || acc.id.isBlank()) return null
        return store.listProxyGroups().firstOrNull { it.captainAccountId.isNotEmpty() && it.captainAccountId == acc.id }
    }

    private fun resolveTargetMainCharName(acc: AccountRecord): String {
        val selfName = acc.charName.ifBlank { workers[acc.id]?.charName ?: "" }
        val captainOf = findCaptainProxyGroup(acc)
        if (acc.role == "MAIN") {
            val target = acc.transferConfig.targetMainCharName.trim()
            if (target.isEmpty()) return ""
            if (selfName.isNotEmpty() && normNameKey(target) == normNameKey(selfName)) return ""
            return target
        }
        val accounts = store.listAccounts()
        if (captainOf == null && acc.transferConfig.routeMode == "PROXY_CAPTAIN") {
            val effGroupId = (workers[acc.id]?.effectiveProxyGroupId ?: "").ifBlank { acc.proxyGroupId.ifBlank { "direct" } }
            val pg = store.listProxyGroups().find { it.id == effGroupId }
            if (pg != null && pg.captainAccountId.isNotEmpty() && pg.captainAccountId != acc.id) {
                val capAcc = accounts.find { it.id == pg.captainAccountId }
                val capName = capAcc?.let { it.charName.ifBlank { workers[it.id]?.charName ?: "" } } ?: ""
                if (capName.isNotEmpty() && (selfName.isEmpty() || normNameKey(capName) != normNameKey(selfName))) {
                    return capName
                }
            }
        }
        if (acc.transferConfig.targetMainCharName.isNotEmpty()) {
            val explicit = acc.transferConfig.targetMainCharName.trim()
            if (selfName.isNotEmpty() && normNameKey(explicit) == normNameKey(selfName)) return ""
            return explicit
        }
        if (acc.mainAccountId.isNotEmpty()) {
            val m = accounts.find { it.id == acc.mainAccountId }
            val mName = m?.let { it.charName.ifBlank { workers[it.id]?.charName ?: "" } } ?: ""
            if (mName.isNotEmpty() && (selfName.isEmpty() || normNameKey(mName) != normNameKey(selfName))) return mName
        }
        val firstMain = accounts.find { it.role == "MAIN" }
        if (firstMain != null) {
            val fmName = firstMain.charName.ifBlank { workers[firstMain.id]?.charName ?: "" }
            if (fmName.isNotEmpty() && (selfName.isEmpty() || normNameKey(fmName) != normNameKey(selfName))) return fmName
        }
        return ""
    }

    fun startAccount(
        accountId: String,
        bypassStagger: Boolean = false,
        maxTabsOverride: Int? = null,
        mailSweepOnly: Boolean = false
    ) {
        val topoInit = getEffectiveTopology()
        val acc = topoInit.accounts.find { it.id == accountId } ?: throw IllegalArgumentException("Không tìm thấy tài khoản")
        val rt = runtimeFor(accountId)
        rt.manualPaused = false
        manualPausedIds.remove(accountId)
        ipCooldownUntil.remove(accountId)
        if (bypassStagger) {
            slotRetryCooldownUntil.remove(accountId)
        }
        rt.ipFullStreak = 0
        rt.kickRecoverStreak = 0
        if (rt.status in listOf("STARTING", "LOGGING_IN", "RUNNING", "TRANSFERRING")) return

        val settings = store.getSettings()
        val guard = canStartAccountOnIp(acc, getRunningAccountsList(), topoInit.proxyGroups, settings)
        if (!guard.allowed) {
            rt.status = "ERROR"
            rt.error = guard.reason
            logMsg(accountId, guard.reason, "warn")
            emitState()
            throw IllegalStateException(guard.reason)
        }

        val maxTabs = maxTabsOverride ?: settings.maxConcurrentTabs
        if (maxTabs > 0) {
            val activeOthers = getRunningAccountsList().count { it.id != accountId }
            if (activeOthers >= maxTabs) {
                val msg = "Đã đạt giới hạn tiết kiệm RAM ($maxTabs tab đồng thời). Tăng trong Cài Đặt Android nếu muốn."
                rt.status = "ERROR"
                rt.error = msg
                logMsg(accountId, msg, "warn")
                emitState()
                throw IllegalStateException(msg)
            }
        }

        acquireWakeLocks()
        val globalGen = launchGen
        val accGen = rt.launchGen + 1
        rt.launchGen = accGen
        rt.status = "STARTING"
        rt.phase = "QUEUED"
        rt.error = ""
        rt.effectiveProxyGroupId = acc.proxyGroupId.ifBlank { "direct" }
        rt.finishingOut = false
        rt.mailSweepOnly = mailSweepOnly
        rt.dhbDoneSeenAt = 0L
        rt.bossSlotStartedAt = 0L
        rt.bossSlotTrackedId = ""
        rt.towerMeasureStartAt = 0L
        rt.towerMeasureStartFloor = -1
        rt.towerLatestFloor = -1
        rt.towerAbsFloor = 0
        rt.towerTrackDate = ""
        rt.towerLiveFpm = -1.0
        rt.towerSampleReady = false
        rt.lastTowerMetricPersistAt = 0L
        emitState()
        persistRuntimeState(runningScheduler = schedulerRunning, extraActiveIds = listOf(accountId))

        val initialGroupKey = acc.proxyGroupId.ifBlank { "direct" }
        scope.launch {
            if (!bypassStagger) {
                val waitMs: Long
                val delayStep = settings.staggerLoginMs.toLong().coerceAtLeast(1000L)
                synchronized(staggerMutex) {
                    val now = System.currentTimeMillis()
                    val prevAt = staggerLastByGroup[initialGroupKey] ?: 0L
                    val groupScheduled = maxOf(now, prevAt + delayStep)
                    val globalScheduled = maxOf(now, lastGlobalStaggerAt + 2500L)
                    val scheduled = maxOf(groupScheduled, globalScheduled)
                    waitMs = (scheduled - now).coerceAtLeast(0L)
                    staggerLastByGroup[initialGroupKey] = scheduled
                    lastGlobalStaggerAt = scheduled
                }
                if (waitMs > 0L) delay(waitMs)
            }

            if (launchGen != globalGen || rt.launchGen != accGen || rt.status != "STARTING") {
                return@launch
            }

            val topoNow = getEffectiveTopology()
            val freshAcc = topoNow.accounts.find { it.id == accountId } ?: return@launch
            val freshSettings = store.getSettings()
            val reGuard = canStartAccountOnIp(
                freshAcc,
                getRunningAccountsList().filter { it.id != accountId },
                topoNow.proxyGroups,
                freshSettings
            )
            if (!reGuard.allowed || (maxTabs > 0 && getRunningAccountsList().count { it.id != accountId } >= maxTabs)) {
                rt.status = "STOPPED"
                rt.phase = "OFFLINE"
                rt.effectiveProxyGroupId = ""
                emitState()
                return@launch
            }

            val useMultiProfile = isMultiProfileEnabled(freshSettings) && !forceIsolatedAccountIds.contains(accountId)
            val rawPg = store.listProxyGroups().find { it.id == freshAcc.proxyGroupId }
            if (rawPg != null && rawPg.id != "direct" && rawPg.proxyUrl.isNotBlank()) {
                try {
                    socksBridge.ensureBridge(rawPg)
                } catch (_: Throwable) {}
            }
            val pg = rawPg?.let { socksBridge.getEffectiveProxyGroup(it) }
            val proxyGrpId = pg?.id ?: freshAcc.proxyGroupId.ifBlank { "direct" }
            rt.effectiveProxyGroupId = proxyGrpId

            val avoidSlot = lastFailedSlotByAcc[accountId] ?: 0
            val slotIdx = try {
                if (rt.slotIndex in 1..MAX_WORKER_SLOTS && rt.slotIndex != avoidSlot) {
                    val existingConn = slotConns[rt.slotIndex]
                    if (existingConn != null && (!useMultiProfile || existingConn.proxyGroupId == proxyGrpId || existingConn.boundAccountIds.isEmpty())) {
                        existingConn.proxyGroupId = proxyGrpId
                        cancelIdleKill(existingConn)
                        rt.slotIndex
                    } else {
                        allocateSlotForAccount(accountId, proxyGrpId, useMultiProfile, avoidSlot)
                    }
                } else {
                    allocateSlotForAccount(accountId, proxyGrpId, useMultiProfile, avoidSlot)
                }
            } catch (err: Exception) {
                rt.status = "ERROR"
                rt.phase = "SLOT_ERROR"
                rt.error = err.message ?: "Hết slot"
                emitState()
                return@launch
            }

            rt.slotIndex = slotIdx
            rt.phase = "LAUNCHING_SLOT"
            rt.startedAt = System.currentTimeMillis()
            rt.autoInstalled = false
            val sc = slotConns.computeIfAbsent(slotIdx) { SlotConn(it) }
            sc.proxyGroupId = proxyGrpId
            sc.boundAccountIds.add(accountId)
            cancelIdleKill(sc)
            emitState()

            try {
                val messenger = bindSlotMessenger(slotIdx)
                if (launchGen != globalGen || rt.launchGen != accGen || rt.status != "STARTING") {
                    sc.boundAccountIds.remove(accountId)
                    if (sc.boundAccountIds.isEmpty()) scheduleIdleKill(sc)
                    rt.slotIndex = 0
                    return@launch
                }

                val snapPath = store.prepareCleanSessionSnapshotFile(accountId)

                val b = Bundle().apply {
                    putString(SlotProtocol.KEY_ACCOUNT_ID, freshAcc.id)
                    putString(SlotProtocol.KEY_USERNAME, freshAcc.username)
                    putString(SlotProtocol.KEY_PASSWORD, freshAcc.password)
                    putString(SlotProtocol.KEY_CHAR_NAME, freshAcc.charName)
                    putString(SlotProtocol.KEY_ROLE, freshAcc.role)
                    putString(SlotProtocol.KEY_GAME_URL, freshSettings.gameUrl)
                    putString(SlotProtocol.KEY_PROXY_URL, pg?.proxyUrl ?: "")
                    putString(SlotProtocol.KEY_PROXY_USER, pg?.username ?: "")
                    putString(SlotProtocol.KEY_PROXY_PASS, pg?.password ?: "")
                    putString(SlotProtocol.KEY_AUTO_CONFIG, buildAutoConfigJson(freshAcc, workers[freshAcc.id]).toString())
                    putString(SlotProtocol.KEY_SNAPSHOT_PATH, snapPath)
                    putInt(SlotProtocol.KEY_TAB_INDEX, tabCounter++)
                    putInt(SlotProtocol.KEY_FPS_MS, freshSettings.fpsHeadlessMs)
                    putBoolean(SlotProtocol.KEY_BLOCK_ASSETS, freshSettings.blockHeavyAssets)
                    putBoolean(SlotProtocol.KEY_LIGHT_CANVAS, freshSettings.disableCanvasRender)
                    putInt(SlotProtocol.KEY_SOFT_RELOAD_MIN, freshSettings.softReloadMinutes)
                    putBoolean(SlotProtocol.KEY_USE_MULTI_PROFILE, useMultiProfile)
                    putString(SlotProtocol.KEY_DEVICE_SEED, freshSettings.deviceIdSeed)
                }
                val m = Message.obtain(null, SlotProtocol.CMD_START).apply {
                    replyTo = serviceMessenger
                    data = b
                }
                messenger.send(m)
                slotFailStreakByAcc.remove(accountId)
                lastFailedSlotByAcc.remove(accountId)
                slotRetryCooldownUntil.remove(accountId)
                rt.status = "LOGGING_IN"
                rt.phase = "NAVIGATING"
                val shareTag = if (useMultiProfile) "dùng chung nhân :slot$slotIdx" else ":slot$slotIdx"
                logMsg(accountId, "Đã mở tab live ($shareTag • ${pg?.name ?: "direct"})")
                val pendingSurf = visibleSurfaceRequests[accountId]
                if (pendingSurf != null) {
                    mainHandler.postDelayed({
                        val cur = visibleSurfaceRequests[accountId]
                        if (cur != null) {
                            sendSurfaceAttachToWorker(
                                accountId, slotIdx, cur.hostToken, cur.displayId,
                                cur.width, cur.height, cur.fpsMs, cur.lightCanvas, cur.paneWidthDp, cur.surfaceGen, cur.viewMode
                            )
                        }
                    }, 150L)
                }
                emitState()
            } catch (err: Exception) {
                slotConns[slotIdx]?.let { c ->
                    c.boundAccountIds.remove(accountId)
                    if (c.boundAccountIds.isEmpty()) scheduleIdleKill(c)
                }
                lastFailedSlotByAcc[accountId] = slotIdx
                val streak = (slotFailStreakByAcc[accountId] ?: 0) + 1
                slotFailStreakByAcc[accountId] = streak
                if (useMultiProfile && streak >= 2) {
                    forceIsolatedAccountIds.add(accountId)
                    logMsg(accountId, "⚠️ Lỗi slot #$slotIdx lặp lại ($streak lần) -> tự tách sang tiến trình riêng ở lần thử sau", "warn")
                }
                val backoffMs = when (streak) {
                    1 -> 5_000L
                    2 -> 12_000L
                    else -> 25_000L
                }
                slotRetryCooldownUntil[accountId] = System.currentTimeMillis() + backoffMs
                rt.slotIndex = 0
                rt.status = "ERROR"
                rt.phase = "SLOT_ERROR"
                rt.error = err.message ?: "Lỗi khởi động slot"
                rt.actionStatus = "Lỗi slot #$slotIdx (tự thử lại sau ${backoffMs / 1000L}s)"
                logMsg(accountId, "Lỗi khởi chạy :slot$slotIdx: ${rt.error} (thử lại sau ${backoffMs / 1000L}s)", "error")
                emitState()
            }
        }
    }

    fun reloadAccount(accountId: String) {
        val acc = store.getAccount(accountId) ?: throw IllegalArgumentException("Không tìm thấy tài khoản")
        val rt = runtimeFor(accountId)
        if (rt.slotIndex in 1..MAX_WORKER_SLOTS && rt.status in listOf("RUNNING", "LOGGING_IN", "TRANSFERRING")) {
            val messenger = slotConns[rt.slotIndex]?.serviceMessenger
            if (messenger != null && messenger.binder.isBinderAlive) {
                try {
                    val m = Message.obtain(null, SlotProtocol.CMD_RELOAD).apply {
                        replyTo = serviceMessenger
                        data = Bundle().apply { putString(SlotProtocol.KEY_ACCOUNT_ID, accountId) }
                    }
                    messenger.send(m)
                    rt.autoInstalled = false
                    logMsg(accountId, "🔄 Đã gửi lệnh tải lại tab [${acc.charName.ifBlank { acc.username }}]")
                    emitState()
                    return
                } catch (_: Throwable) {}
            }
        }
        startAccount(accountId, bypassStagger = true)
    }

    suspend fun stopAccount(
        accountId: String,
        gracefulLogout: Boolean = false,
        allowUyThac: Boolean = true,
        manualPause: Boolean = false,
        preserveVisiblePaused: Boolean = false
    ) {
        val acc = store.getAccount(accountId)
        val rt = runtimeFor(accountId)
        if (manualPause) {
            rt.manualPaused = true
            manualPausedIds.add(accountId)
        }
        flushRunMeter(accountId, rt, getVnClock().vnDate, forcePersist = true)
        rt.launchGen++
        val slotIdx = rt.slotIndex
        var uyThacStarted = false
        val enableUyThac = allowUyThac && (acc?.autoConfig?.uyThacWhenOut == true)
        if (slotIdx in 1..MAX_WORKER_SLOTS) {
            val sc = slotConns[slotIdx]
            val messenger = sc?.serviceMessenger
            if (messenger != null && messenger.binder.isBinderAlive) {
                val reqId = UUID.randomUUID().toString()
                val def = CompletableDeferred<Bundle>()
                pendingReplies[reqId] = def
                try {
                    val m = Message.obtain(null, SlotProtocol.CMD_STOP).apply {
                        replyTo = serviceMessenger
                        data = Bundle().apply {
                            putString(SlotProtocol.KEY_REQUEST_ID, reqId)
                            putString(SlotProtocol.KEY_ACCOUNT_ID, accountId)
                            putBoolean(SlotProtocol.KEY_GRACEFUL_LOGOUT, gracefulLogout)
                            putBoolean(SlotProtocol.KEY_ENABLE_UY_THAC, enableUyThac)
                        }
                    }
                    messenger.send(m)
                    val replyBundle = withTimeoutOrNull(8000L) { def.await() }
                    if (replyBundle?.getBoolean(SlotProtocol.KEY_UY_THAC_STARTED, false) == true) {
                        uyThacStarted = true
                        store.markAccountUyThac(accountId, System.currentTimeMillis())
                    }
                } catch (_: Throwable) {
                    pendingReplies.remove(reqId)
                }
            }
            sc?.let { c ->
                c.boundAccountIds.remove(accountId)
                if (c.boundAccountIds.isEmpty()) scheduleIdleKill(c)
            }
        }

        rt.slotIndex = 0
        rt.status = if (preserveVisiblePaused) "PAUSED_VISIBLE" else "STOPPED"
        rt.phase = if (preserveVisiblePaused) "VISIBLE_INSPECT" else "OFFLINE"
        if (!preserveVisiblePaused) {
            rt.effectiveProxyGroupId = ""
        }
        rt.ipFullStreak = 0
        rt.kickRecoverStreak = 0
        rt.autoInstalled = false
        rt.heapMb = 0.0
        if (!preserveVisiblePaused) {
            val stopLog = when {
                manualPause -> "⏸ [${acc?.username ?: accountId}] Đã dừng thủ công → giữ ngoại tuyến, không tự đăng nhập lại cho tới khi bấm Chạy / Chạy tất cả"
                !gracefulLogout -> "Đã dừng tài khoản"
                uyThacStarted -> "🌙 Đã bật Ủy Thác (Treo máy offline) & tắt tab nhường slot"
                else -> "Đã đăng xuất sạch & tắt tab (đổi ca)"
            }
            logMsg(accountId, stopLog)
        }
        if (manualPause) {
            persistRuntimeState(runningScheduler = schedulerRunning, removeId = accountId)
        }
        emitState()
    }

    private fun sendSurfaceAttachToWorker(
        accountId: String,
        slotIdx: Int,
        hostToken: IBinder,
        displayId: Int,
        width: Int,
        height: Int,
        fpsMs: Int = 33,
        lightCanvas: Boolean = false,
        paneWidthDp: Int = 0,
        surfaceGen: Int = 0,
        viewMode: Int = 1
    ) {
        val messenger = slotConns[slotIdx]?.serviceMessenger ?: return
        if (!messenger.binder.isBinderAlive) return
        try {
            messenger.send(Message.obtain(null, SlotProtocol.CMD_ATTACH_SURFACE).apply {
                replyTo = serviceMessenger
                data = Bundle().apply {
                    putString(SlotProtocol.KEY_ACCOUNT_ID, accountId)
                    putBinder(SlotProtocol.KEY_HOST_TOKEN, hostToken)
                    putInt(SlotProtocol.KEY_DISPLAY_ID, displayId)
                    putInt(SlotProtocol.KEY_WIDTH, width)
                    putInt(SlotProtocol.KEY_HEIGHT, height)
                    putInt(SlotProtocol.KEY_FPS_MS, fpsMs)
                    putBoolean(SlotProtocol.KEY_LIGHT_CANVAS, lightCanvas)
                    putInt(SlotProtocol.KEY_PANE_WIDTH_DP, paneWidthDp)
                    putInt(SlotProtocol.KEY_SURFACE_GEN, surfaceGen)
                    putInt(SlotProtocol.KEY_VIEW_MODE, viewMode)
                }
            })
        } catch (_: Throwable) {}
    }

    fun setVisiblePanesFps(fpsMs: Int) {
        val safeFps = fpsMs.coerceIn(16, 500)
        for (req in visibleSurfaceRequests.values) {
            val rt = workers[req.accountId] ?: continue
            if (rt.slotIndex !in 1..MAX_WORKER_SLOTS) continue
            val m = slotConns[rt.slotIndex]?.serviceMessenger ?: continue
            if (!m.binder.isBinderAlive) continue
            try {
                m.send(Message.obtain(null, SlotProtocol.CMD_SET_RENDER_MODE).apply {
                    replyTo = serviceMessenger
                    data = Bundle().apply {
                        putString(SlotProtocol.KEY_ACCOUNT_ID, req.accountId)
                        putBoolean(SlotProtocol.KEY_ACTIVE_VISIBLE, true)
                        putInt(SlotProtocol.KEY_FPS_MS, safeFps)
                        putBoolean(SlotProtocol.KEY_LIGHT_CANVAS, false)
                        putInt(SlotProtocol.KEY_PANE_WIDTH_DP, req.paneWidthDp)
                    }
                })
            } catch (_: Throwable) {}
        }
    }

    fun syncLiveTabSurfaces(specs: List<SurfaceAttachSpec>, fpsMs: Int, lightCanvas: Boolean = false) {
        val nextIds = specs.map { it.accountId }.toSet()
        activeVisibleAccountId = specs.firstOrNull()?.accountId.orEmpty()
        for (existingId in visibleSurfaceRequests.keys.toList()) {
            if (!nextIds.contains(existingId)) visibleSurfaceRequests.remove(existingId)
        }
        // Detach & throttle every running account not in the active 1/2/6 grid (zero reload!)
        for ((id, otherRt) in workers.entries) {
            if (nextIds.contains(id) || otherRt.slotIndex !in 1..MAX_WORKER_SLOTS) continue
            val m = slotConns[otherRt.slotIndex]?.serviceMessenger ?: continue
            if (!m.binder.isBinderAlive) continue
            try {
                m.send(Message.obtain(null, SlotProtocol.CMD_DETACH_SURFACE).apply {
                    replyTo = serviceMessenger
                    data = Bundle().apply { putString(SlotProtocol.KEY_ACCOUNT_ID, id) }
                })
            } catch (_: Throwable) {}
        }
        for (spec in specs) {
            val req = PendingSurfaceRequest(
                spec.accountId, spec.hostToken, spec.displayId,
                spec.width, spec.height, fpsMs, lightCanvas, spec.paneWidthDp, spec.surfaceGen, spec.viewMode
            )
            visibleSurfaceRequests[spec.accountId] = req
            val rt = workers[spec.accountId]
            if (rt != null && rt.slotIndex in 1..MAX_WORKER_SLOTS && rt.status in listOf("LOGGING_IN", "RUNNING", "TRANSFERRING")) {
                sendSurfaceAttachToWorker(
                    spec.accountId, rt.slotIndex, spec.hostToken, spec.displayId,
                    spec.width, spec.height, fpsMs, lightCanvas, spec.paneWidthDp, spec.surfaceGen, spec.viewMode
                )
            }
        }
    }

    fun detachAllLiveTabSurfaces() {
        syncLiveTabSurfaces(emptyList(), 220, true)
    }

    fun attachLiveTabSurface(accountId: String, hostToken: IBinder, displayId: Int, width: Int, height: Int) {
        syncLiveTabSurfaces(listOf(SurfaceAttachSpec(accountId, hostToken, displayId, width, height, 0)), 33, false)
    }

    fun detachLiveTabSurface(accountId: String) {
        if (accountId.isBlank()) return
        val rt = workers[accountId] ?: return
        if (rt.slotIndex !in 1..MAX_WORKER_SLOTS) return
        val m = slotConns[rt.slotIndex]?.serviceMessenger ?: return
        if (!m.binder.isBinderAlive) return
        try {
            m.send(Message.obtain(null, SlotProtocol.CMD_DETACH_SURFACE).apply {
                replyTo = serviceMessenger
                data = Bundle().apply { putString(SlotProtocol.KEY_ACCOUNT_ID, accountId) }
            })
        } catch (_: Throwable) {}
    }

    fun dispatchLiveTabTouch(accountId: String, ev: android.view.MotionEvent) {
        if (accountId.isBlank()) return
        val rt = workers[accountId] ?: return
        if (rt.slotIndex !in 1..MAX_WORKER_SLOTS) return
        val m = slotConns[rt.slotIndex]?.serviceMessenger ?: return
        if (!m.binder.isBinderAlive) return
        val copy = android.view.MotionEvent.obtain(ev)
        try {
            m.send(Message.obtain(null, SlotProtocol.CMD_TOUCH_EVENT).apply {
                data = Bundle().apply {
                    putString(SlotProtocol.KEY_ACCOUNT_ID, accountId)
                    putParcelable(SlotProtocol.KEY_MOTION_EVENT, copy)
                }
            })
        } catch (_: Throwable) {
        } finally {
            try { copy.recycle() } catch (_: Throwable) {}
        }
    }

    fun commitLiveTabInput(accountId: String, text: String, submit: Boolean) {
        if (accountId.isBlank()) return
        val rt = workers[accountId] ?: return
        if (rt.slotIndex !in 1..MAX_WORKER_SLOTS) return
        val m = slotConns[rt.slotIndex]?.serviceMessenger ?: return
        if (!m.binder.isBinderAlive) return
        try {
            m.send(Message.obtain(null, SlotProtocol.CMD_COMMIT_INPUT).apply {
                data = Bundle().apply {
                    putString(SlotProtocol.KEY_ACCOUNT_ID, accountId)
                    putString(SlotProtocol.KEY_INPUT_TEXT, text)
                    putBoolean(SlotProtocol.KEY_INPUT_SUBMIT, submit)
                }
            })
        } catch (_: Throwable) {}
    }

    fun quickToggleAccountAuto(accountId: String): Boolean {
        val acc = store.getAccount(accountId) ?: return false
        val nextOn = !acc.autoConfig.on
        store.upsertAccount(JSONObject().put("id", accountId).put("autoConfig", JSONObject().put("on", nextOn)))
        val rt = workers[accountId]
        if (rt != null && rt.slotIndex in 1..MAX_WORKER_SLOTS && rt.status in listOf("RUNNING", "LOGGING_IN", "TRANSFERRING")) {
            val m = slotConns[rt.slotIndex]?.serviceMessenger
            if (m != null && m.binder.isBinderAlive) {
                try {
                    val freshAcc = store.getAccount(accountId) ?: acc
                    m.send(Message.obtain(null, SlotProtocol.CMD_PUSH_AUTO).apply {
                        replyTo = serviceMessenger
                        data = Bundle().apply {
                            putString(SlotProtocol.KEY_ACCOUNT_ID, accountId)
                            putString(SlotProtocol.KEY_AUTO_CONFIG, buildAutoConfigJson(freshAcc, rt).toString())
                            putBoolean(SlotProtocol.KEY_IMMEDIATE, true)
                        }
                    })
                } catch (_: Throwable) {}
            }
        }
        emitState()
        return nextOn
    }

    suspend fun openVisibleInspector(accountId: String) {
        val acc = store.getAccount(accountId) ?: throw IllegalArgumentException("Không tìm thấy tài khoản")
        // v2: On Android 11+ switch straight to live embedded tab inside MainActivity (0 reload, no :inspect process!)
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R && onFocusLiveTabRequested != null) {
            mainHandler.post { onFocusLiveTabRequested?.invoke(accountId) }
            logMsg(accountId, "⚡ Chuyển trực tiếp sang Tab [${acc.charName.ifBlank { acc.username }}] (0 reload)")
            return
        }
        if (!openingInspectIds.add(accountId)) return
        val rt = runtimeFor(accountId)
        var wasRunning = false
        try {
            if (rt.status == "PAUSED_VISIBLE" && rt.slotIndex == 0 && workers[accountId]?.phase == "VISIBLE_INSPECT") {
                logMsg(accountId, "Màn hình Xem đang mở sẵn — tránh mở trùng 2 phiên đăng nhập.", "warn")
                return
            }
            wasRunning = rt.status in listOf("LOGGING_IN", "RUNNING", "TRANSFERRING")
            val prevEffectiveGroupId = rt.effectiveProxyGroupId

            rt.launchGen++
            rt.status = "PAUSED_VISIBLE"
            rt.phase = "VISIBLE_INSPECT"
            rt.error = ""
            rt.inspectOpenedAt = System.currentTimeMillis()
            rt.wasRunningBeforeInspect = wasRunning

            var cookies = ""
            var localJson = store.loadSessionSnapshot(accountId)?.toString() ?: "{}"
            var sessionJson = "{}"

            if (rt.slotIndex in 1..MAX_WORKER_SLOTS) {
                val messenger = slotConns[rt.slotIndex]?.serviceMessenger
                if (messenger != null && messenger.binder.isBinderAlive) {
                    val reqId = UUID.randomUUID().toString()
                    val def = CompletableDeferred<Bundle>()
                    pendingReplies[reqId] = def
                    try {
                        val m = Message.obtain(null, SlotProtocol.CMD_EXPORT_INSPECT_SESSION).apply {
                            replyTo = serviceMessenger
                            data = Bundle().apply {
                                putString(SlotProtocol.KEY_REQUEST_ID, reqId)
                                putString(SlotProtocol.KEY_ACCOUNT_ID, accountId)
                            }
                        }
                        messenger.send(m)
                        val res = withTimeoutOrNull(4000L) { def.await() }
                        if (res != null) {
                            cookies = res.getString(SlotProtocol.KEY_COOKIES, "")
                            localJson = res.getString(SlotProtocol.KEY_LOCAL_JSON, localJson)
                            sessionJson = res.getString(SlotProtocol.KEY_SESSION_JSON, "{}")
                        }
                    } catch (_: Throwable) {
                        pendingReplies.remove(reqId)
                    }
                }
                stopAccount(accountId, gracefulLogout = false, preserveVisiblePaused = true)
                delay(700L)
            }

            rt.status = "PAUSED_VISIBLE"
            rt.phase = "VISIBLE_INSPECT"
            rt.error = ""
            emitState()

            val settings = store.getSettings()
            val topoInspect = getEffectiveTopology()
            val effInspectAcc = topoInspect.accounts.find { it.id == accountId } ?: acc
            val chosenGroupId = prevEffectiveGroupId.ifBlank { effInspectAcc.proxyGroupId.ifBlank { "direct" } }
            val rawPg = store.listProxyGroups().find { it.id == chosenGroupId }
            if (rawPg != null && rawPg.id != "direct" && rawPg.proxyUrl.isNotBlank()) {
                try { socksBridge.ensureBridge(rawPg) } catch (_: Throwable) {}
            }
            val pg = rawPg?.let { socksBridge.getEffectiveProxyGroup(it) }
            rt.effectiveProxyGroupId = pg?.id ?: chosenGroupId
            emitState()

            val hostAct = com.volam.cloneandroid.ui.MainActivity.activeInstance?.get()
                ?.takeIf { !it.isFinishing && !it.isDestroyed }
            val intent = Intent(this, InspectActivity::class.java).apply {
                if (hostAct == null) {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NEW_DOCUMENT)
                }
                putExtra(InspectActivity.EXTRA_ACCOUNT_ID, acc.id)
                putExtra(InspectActivity.EXTRA_DASHBOARD_PORT, settings.port)
                putExtra(InspectActivity.EXTRA_USERNAME, acc.username)
                putExtra(InspectActivity.EXTRA_PASSWORD, acc.password)
                putExtra(InspectActivity.EXTRA_CHAR_NAME, acc.charName)
                putExtra(InspectActivity.EXTRA_GAME_URL, settings.gameUrl)
                putExtra(InspectActivity.EXTRA_PROXY_URL, pg?.proxyUrl ?: "")
                putExtra(InspectActivity.EXTRA_PROXY_USER, pg?.username ?: "")
                putExtra(InspectActivity.EXTRA_PROXY_PASS, pg?.password ?: "")
                putExtra(InspectActivity.EXTRA_COOKIES, cookies)
                putExtra(InspectActivity.EXTRA_LOCAL_JSON, localJson)
                putExtra(InspectActivity.EXTRA_SESSION_JSON, sessionJson)
                putExtra(InspectActivity.EXTRA_AUTO_CONFIG_JSON, buildAutoConfigJson(acc, rt).toString())
                putExtra(InspectActivity.EXTRA_TAB_INDEX, 0)
                putExtra(InspectActivity.EXTRA_WAS_RUNNING, wasRunning)
                putExtra(InspectActivity.EXTRA_DEVICE_SEED, settings.deviceIdSeed)
                val switchList = JSONArray().apply {
                    for (item in store.listAccounts()) {
                        put(JSONObject().apply {
                            put("id", item.id)
                            put("label", item.charName.ifBlank { item.username })
                        })
                    }
                }.toString()
                putExtra(InspectActivity.EXTRA_SWITCH_ACCOUNTS_JSON, switchList)
            }
            if (hostAct != null) {
                hostAct.runOnUiThread {
                    try {
                        hostAct.startActivity(intent)
                    } catch (_: Throwable) {
                        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NEW_DOCUMENT)
                        startActivity(intent)
                    }
                }
            } else {
                startActivity(intent)
            }
            logMsg(accountId, "Đã mở màn hình Xem trực tiếp — AutoPilot vẫn đang điều khiển & đồng bộ realtime")
        } catch (err: Throwable) {
            rt.inspectOpenedAt = 0L
            rt.wasRunningBeforeInspect = false
            if (rt.status == "PAUSED_VISIBLE") {
                rt.status = "STOPPED"
                rt.phase = "OFFLINE"
                rt.error = err.message ?: "Lỗi mở màn hình Xem"
                if (!wasRunning) rt.effectiveProxyGroupId = ""
                logMsg(accountId, "⚠️ Không thể mở màn hình Xem: ${rt.error}", "error")
                emitState()
                if (wasRunning && !manualPausedIds.contains(accountId)) {
                    mainHandler.postDelayed({
                        val cur = workers[accountId]
                        if (cur != null && !manualPausedIds.contains(accountId) && cur.status == "STOPPED") {
                            try { startAccount(accountId, bypassStagger = true) } catch (_: Exception) {}
                        }
                    }, 1200L)
                }
            }
            throw err
        } finally {
            openingInspectIds.remove(accountId)
        }
    }

    fun onInspectClosed(accountId: String, updatedLocalJson: String?, wasRunning: Boolean, nextAccountId: String = "") {
        if (!updatedLocalJson.isNullOrBlank()) {
            try {
                store.saveSessionSnapshot(accountId, JSONObject(updatedLocalJson))
            } catch (_: Exception) {}
        }
        val rt = workers[accountId]
        if (rt != null) {
            rt.inspectOpenedAt = 0L
            rt.wasRunningBeforeInspect = false
            if (rt.status == "PAUSED_VISIBLE") {
                rt.status = "STOPPED"
                rt.phase = "OFFLINE"
                if (wasRunning) {
                    logMsg(accountId, "Đóng màn hình Xem -> tự động chạy lại chế độ ngầm")
                    emitState()
                    mainHandler.postDelayed({
                        val cur = workers[accountId]
                        if (cur != null && !manualPausedIds.contains(accountId) && cur.status == "STOPPED") {
                            try {
                                startAccount(accountId, bypassStagger = true)
                            } catch (_: Exception) {}
                        }
                    }, 900L)
                } else {
                    rt.effectiveProxyGroupId = ""
                    logMsg(accountId, "Đã đóng màn hình Xem")
                    emitState()
                }
            }
        }
        if (nextAccountId.isNotBlank() && nextAccountId != accountId) {
            mainHandler.postDelayed({
                scope.launch {
                    try {
                        openVisibleInspector(nextAccountId)
                    } catch (_: Throwable) {}
                }
            }, 900L)
        }
    }

    suspend fun scanMainCharName(accountId: String): JSONObject {
        val acc = store.getAccount(accountId) ?: throw IllegalArgumentException("Không tìm thấy tài khoản")
        val rt = runtimeFor(accountId)
        if (acc.charName.isNotEmpty() && !acc.charName.equals("võ lâm idle", ignoreCase = true)) {
            syncMainCharNameToClones(acc.id, acc.charName, true)
            return JSONObject().put("charName", acc.charName).put("synced", true)
        }
        if (rt.status == "RUNNING" && rt.slotIndex in 1..MAX_WORKER_SLOTS) {
            val messenger = slotConns[rt.slotIndex]?.serviceMessenger
            if (messenger != null) {
                val reqId = UUID.randomUUID().toString()
                val def = CompletableDeferred<Bundle>()
                pendingReplies[reqId] = def
                val m = Message.obtain(null, SlotProtocol.CMD_SCAN_CHAR_NAME).apply {
                    replyTo = serviceMessenger
                    data = Bundle().apply {
                        putString(SlotProtocol.KEY_REQUEST_ID, reqId)
                        putString(SlotProtocol.KEY_ACCOUNT_ID, acc.id)
                    }
                }
                try {
                    messenger.send(m)
                } catch (_: Throwable) {
                    pendingReplies.remove(reqId)
                    return JSONObject().put("charName", acc.charName).put("synced", false)
                }
                val res = withTimeoutOrNull(11_000L) { def.await() }
                val found = res?.getString(SlotProtocol.KEY_CHAR_NAME, "") ?: ""
                if (found.isNotEmpty()) {
                    onCharNameDetected(acc.id, found)
                    return JSONObject().put("charName", found).put("synced", true)
                }
            }
        }
        if (rt.status in listOf("STOPPED", "ERROR")) {
            val topoScan = getEffectiveTopology()
            val effScanAcc = topoScan.accounts.find { it.id == acc.id } ?: acc
            val guard = canStartAccountOnIp(effScanAcc, getRunningAccountsList(), topoScan.proxyGroups, store.getSettings())
            if (!guard.allowed) {
                return JSONObject().put("blocked", true).put("reason", guard.reason)
            }
            startAccount(acc.id, bypassStagger = true)
            logMsg(acc.id, "Đang đăng nhập nhanh Nick Chính để quét tên nhân vật & đồng bộ cho các Clone...")
            return JSONObject().put("started", true).put("charName", "")
        }
        return JSONObject().put("pending", true).put("charName", acc.charName)
    }

    suspend fun runTransferForAccount(accountId: String, manual: Boolean = false): JSONObject {
        val acc = store.getAccount(accountId) ?: return JSONObject().put("ok", false).put("error", "Không tìm thấy tài khoản")
        val rt = runtimeFor(accountId)
        if (rt.status != "RUNNING" || rt.slotIndex !in 1..MAX_WORKER_SLOTS) {
            return JSONObject().put("ok", false).put("error", "Tài khoản chưa sẵn sàng trong game")
        }
        val smartState = rt.telemetry.optString("smartTgdState", "")
        if (!manual && acc.role != "MAIN" && acc.autoConfig.theGiaoDich && smartState in listOf("WAIT_NOON", "HOLD_NEXT_CYCLE")) {
            val skipMsg = rt.telemetry.optString("smartTgdNote", "").ifBlank { "Thẻ GD thông minh đang giữ KNB sang lượt mới" }
            logMsg(accountId, "🛡️ [${acc.username}] $skipMsg — giữ KNB trên acc, chưa gửi Thư.", "info")
            rt.lastTransferAt = System.currentTimeMillis()
            return JSONObject().put("ok", true).put("skipped", true).put("reason", skipMsg).put("sentKnb", 0).put("sentItems", 0)
        }
        val isMain = acc.role == "MAIN"
        val captainOf = findCaptainProxyGroup(acc)
        val humanize = acc.transferConfig.humanizeTransfer
        val isAutoHuman = !manual && humanize
        if (!manual && captainOf != null) {
            if (!acc.transferConfig.captainAutoForward) {
                rt.lastTransferAt = System.currentTimeMillis()
                return JSONObject().put("ok", true).put("skipped", true).put("reason", "captain_manual_only").put("sentKnb", 0).put("sentItems", 0)
            }
            if (rt.captainRelayHoldUntil > System.currentTimeMillis()) {
                return JSONObject().put("ok", true).put("skipped", true).put("reason", "captain_relay_hold").put("sentKnb", 0).put("sentItems", 0)
            }
        }
        val targetChar = resolveTargetMainCharName(acc)
        if (!isMain && targetChar.isEmpty()) {
            return JSONObject().put("ok", false).put("error", "Chưa xác định được tên nhân vật nhận Thư (Main / Đội trưởng)")
        }
        if (isAutoHuman && targetChar.isNotEmpty()) {
            val normRecip = normNameKey(targetChar)
            val prevRecip = recipientLastMailAt[normRecip]
            if (prevRecip != null && (System.currentTimeMillis() - prevRecip.first) < prevRecip.second) {
                return JSONObject().put("ok", true).put("skipped", true).put("reason", "recipient_human_spacing").put("sentKnb", 0).put("sentItems", 0)
            }
        }

        val messenger = slotConns[rt.slotIndex]?.serviceMessenger
            ?: return JSONObject().put("ok", false).put("error", "Mất kết nối tới slot worker")

        rt.status = "TRANSFERRING"
        emitState()
        try {
            val reqId = UUID.randomUUID().toString()
            val def = CompletableDeferred<Bundle>()
            pendingReplies[reqId] = def
            val m = Message.obtain(null, SlotProtocol.CMD_RUN_TRANSFER).apply {
                replyTo = serviceMessenger
                data = Bundle().apply {
                    putString(SlotProtocol.KEY_REQUEST_ID, reqId)
                    putString(SlotProtocol.KEY_ACCOUNT_ID, accountId)
                    putString(SlotProtocol.KEY_TARGET_MAIN_CHAR, targetChar)
                    putString(SlotProtocol.KEY_TRANSFER_CONFIG, acc.transferConfig.toJson().toString())
                    putBoolean(SlotProtocol.KEY_MANUAL, manual)
                }
            }
            messenger.send(m)
            val resBundle = withTimeoutOrNull(45_000L) { def.await() }
            val resJson = try {
                JSONObject(resBundle?.getString(SlotProtocol.KEY_PAYLOAD, "{}") ?: "{}")
            } catch (_: Exception) {
                JSONObject().put("ok", false).put("error", "Quá thời gian chờ gửi Thư")
            }

            val ok = resJson.optBoolean("ok", false)
            val claimed = resJson.optInt("claimed", 0)
            val sentKnb = resJson.optLong("sentKnb", 0L)
            val sentItems = resJson.optInt("sentItems", 0)
            val ka = resJson.optLong("knbAfter", -1L)
            if (ka >= 0L) rt.knb = ka
            if (claimed > 0) {
                logMsg(accountId, "📬 Nick Chính đã nhận $claimed thư tài nguyên từ Clone!", "success")
            }

            val intervalMs = acc.transferConfig.intervalMinutes.coerceAtLeast(10) * 60_000L
            val jitterMult = if (humanize) (0.7 + Math.random() * 0.6) else 1.0
            if (!ok && sentKnb == 0L && sentItems == 0) {
                rt.lastTransferAt = System.currentTimeMillis() - (intervalMs - 300_000L).coerceAtLeast(0L)
                rt.nextTransferAt = System.currentTimeMillis() + 300_000L
                logMsg(accountId, "⚠️ Dồn Thư thất bại: ${resJson.optString("error", "không rõ")}", "warn")
            } else {
                val nowDone = System.currentTimeMillis()
                rt.lastTransferAt = nowDone
                rt.nextTransferAt = nowDone + (intervalMs * jitterMult).toLong()
                if (sentKnb > 0L || sentItems > 0) {
                    val gapMs = (180 + java.util.Random().nextInt(300)) * 1000L
                    recipientLastMailAt[normNameKey(targetChar)] = nowDone to gapMs
                    val targetAcc = store.listAccounts().find {
                        val nm = it.charName.ifBlank { workers[it.id]?.charName ?: "" }
                        nm.isNotEmpty() && normNameKey(nm) == normNameKey(targetChar)
                    }
                    if (targetAcc != null && findCaptainProxyGroup(targetAcc) != null) {
                        val holdMin = 15 + java.util.Random().nextInt(31)
                        runtimeFor(targetAcc.id).captainRelayHoldUntil = nowDone + holdMin * 60_000L
                    }
                    store.recordTransferStats(accountId, knb = sentKnb, items = sentItems, vnDate = getVnClock().vnDate)
                    if (sentKnb > 0L) {
                        store.recordKnbLedger(accountId, getVnClock().vnDate, JSONObject().put("mailSentKnb", sentKnb))
                    }
                    if (isMain) {
                        logMsg(accountId, "📦 Nick Chính đã dồn Thư đi [$targetChar]: $sentKnb KNB + $sentItems vật phẩm", "success")
                    } else {
                        logMsg(accountId, "📦 Đã gửi Thư về [$targetChar]: $sentKnb KNB không khóa + $sentItems vật phẩm", "success")
                        if (!isAutoHuman) {
                            val hasRunningMain = store.listAccounts().any {
                                it.role == "MAIN" && workers[it.id]?.status == "RUNNING"
                            }
                            if (hasRunningMain) {
                                claimAllOnMains()
                            } else {
                                pendingMainMailSweep = true
                            }
                        }
                    }
                } else if (claimed == 0) {
                    logMsg(accountId, "Kiểm tra dồn tài nguyên: chưa đủ ngưỡng KNB / không có đồ cần gửi")
                }
            }
            return resJson
        } finally {
            if (rt.status == "TRANSFERRING") rt.status = "RUNNING"
            emitState()
        }
    }

    suspend fun claimAllOnMains(): JSONArray {
        val results = JSONArray()
        for (main in store.listAccounts().filter { it.role == "MAIN" }) {
            val rt = workers[main.id] ?: continue
            if (!isVuotAiOnline(rt)) continue
            val reqId = UUID.randomUUID().toString()
            val def = CompletableDeferred<Bundle>()
            pendingReplies[reqId] = def
            try {
                val r = if (rt.status == "PAUSED_VISIBLE") {
                    pendingReplies.remove(reqId)
                    sendVuotAiOp(main.id, "claimAllMail", JSONObject(), 20_000L)
                } else {
                    val messenger = slotConns[rt.slotIndex]?.serviceMessenger ?: run {
                        pendingReplies.remove(reqId)
                        continue
                    }
                    val m = Message.obtain(null, SlotProtocol.CMD_RUN_CLAIM_MAIL).apply {
                        replyTo = serviceMessenger
                        data = Bundle().apply {
                            putString(SlotProtocol.KEY_REQUEST_ID, reqId)
                            putString(SlotProtocol.KEY_ACCOUNT_ID, main.id)
                        }
                    }
                    messenger.send(m)
                    val b = withTimeoutOrNull(14_000L) { def.await() }
                    try {
                        JSONObject(b?.getString(SlotProtocol.KEY_PAYLOAD, "{}") ?: "{}")
                    } catch (_: Exception) {
                        JSONObject()
                    }
                }
                val claimed = r.optInt("claimed", 0)
                if (claimed > 0) {
                    logMsg(main.id, "📬 Nick Chính đã nhận $claimed thư tài nguyên từ Clone!", "success")
                }
                val unpackRes = sendVuotAiOp(main.id, "unpackHkmpShards", JSONObject(), 25_000L)
                val uPacks = unpackRes.optInt("unpackedPacks", 0)
                val uShards = unpackRes.optInt("unpackedShards", 0)
                if (uPacks > 0) {
                    logMsg(main.id, "📂 [Mảnh HKMP] Main (${rt.charName.ifBlank { main.charName.ifBlank { main.username } }}) tự mở $uPacks gói (+$uShards mảnh)", "success")
                }
                r.put("unpackedPacks", uPacks)
                r.put("unpackedShards", uShards)
                r.put("accountId", main.id)
                results.put(r)
            } catch (_: Throwable) {
                pendingReplies.remove(reqId)
            }
        }
        return results
    }

    private fun buildAutoConfigJson(acc: AccountRecord, rt: WorkerRuntimeState?): JSONObject {
        val obj = acc.autoConfig.toJson()
        obj.put("_allowOpenHorseChests", store.getSettings().horseAutoOpenChests)
        val vnDate = getVnClock().vnDate
        val startFloor = when {
            rt != null && rt.towerTrackDate == vnDate && rt.towerStartFloorToday > 0 -> rt.towerStartFloorToday
            acc.dailyProgress.towerFloorDate == vnDate && acc.dailyProgress.towerStartFloorToday > 0 -> acc.dailyProgress.towerStartFloorToday
            else -> 0
        }
        if (startFloor > 0) {
            obj.put("_towerStartFloorToday", startFloor)
            obj.put("_towerFloorDate", vnDate)
        }
        if (acc.dailyProgress.towerServerCappedDate == vnDate) {
            obj.put("_towerServerCappedDate", vnDate)
            val rawSrvCap = acc.dailyProgress.towerServerCapCount
            obj.put("_towerServerCapCount", if (rawSrvCap > 0) rawSrvCap else 500)
        }
        return obj
    }

    fun pushAutoConfigToRunning(accountId: String, immediate: Boolean = true) {
        val acc = store.getAccount(accountId) ?: return
        val rt = workers[accountId] ?: return
        if (rt.status == "PAUSED_VISIBLE") {
            try {
                sendBroadcast(Intent(InspectActivity.ACTION_INSPECT_PUSH_CFG).setPackage(packageName).apply {
                    putExtra(InspectActivity.EXTRA_ACCOUNT_ID, accountId)
                    putExtra(InspectActivity.EXTRA_AUTO_CONFIG_JSON, buildAutoConfigJson(acc, rt).toString())
                })
                logMsg(accountId, "Đã cập nhật cấu hình Auto tức thì vào màn hình Xem")
            } catch (_: Throwable) {}
            return
        }
        if (rt.status != "RUNNING" || rt.slotIndex !in 1..MAX_WORKER_SLOTS) return
        val messenger = slotConns[rt.slotIndex]?.serviceMessenger ?: return
        try {
            val m = Message.obtain(null, SlotProtocol.CMD_PUSH_AUTO).apply {
                replyTo = serviceMessenger
                data = Bundle().apply {
                    putString(SlotProtocol.KEY_ACCOUNT_ID, accountId)
                    putString(SlotProtocol.KEY_AUTO_CONFIG, buildAutoConfigJson(acc, rt).toString())
                    putBoolean(SlotProtocol.KEY_IMMEDIATE, immediate)
                }
            }
            messenger.send(m)
            logMsg(accountId, "Đã cập nhật cấu hình Auto tức thì")
        } catch (_: Throwable) {}
    }

    fun startAllWithShiftPlan() {
        manualPausedIds.clear()
        slotRetryCooldownUntil.clear()
        slotFailStreakByAcc.clear()
        for (rt in workers.values) {
            rt.manualPaused = false
        }
        schedulerRunning = true
        persistRuntimeState(runningScheduler = true)
        acquireWakeLocks()
        socksBridge.syncAll(store.listProxyGroups())
        val settings = store.getSettings()
        if (settings.schedulerMode == "FIXED_SHIFT") {
            val topoPlan = getEffectiveTopology()
            val plan = buildShiftPlan(topoPlan.accounts, topoPlan.proxyGroups, settings)
            for ((groupId, gp) in plan.entries) {
                if (gp.shifts.isEmpty()) continue
                val st = shiftState.computeIfAbsent(groupId) { 0 to System.currentTimeMillis() }
                val activeShift = gp.shifts[st.first % gp.shifts.size]
                for (acc in activeShift.filter { it.role == "MAIN" }) {
                    try { startAccount(acc.id, bypassStagger = true) } catch (_: Exception) {}
                }
                for (acc in activeShift.filter { it.role != "MAIN" }) {
                    try { startAccount(acc.id) } catch (_: Exception) {}
                }
            }
            logMsg(null, "Đã khởi động điều phối Xoay Ca cố định (<= 2 acc/IP)")
            emitState()
            return
        }
        scope.launch {
            runSchedulerStep()
        }
        val modeDesc = if (settings.schedulerMode == "KEEP_ALL_RUNNING") {
            "Đã khởi động điều phối Duy trì chạy tất cả các acc (tôn trọng trần IP & tab)"
        } else {
            "Đã khởi động điều phối Cuốn Chiếu + Boss HK (<= 2 acc/IP)"
        }
        logMsg(null, modeDesc)
        emitState()
    }

    suspend fun rotateProxyGroupShift(groupId: String) {
        val settings = store.getSettings()
        val topoRot = getEffectiveTopology()
        val plan = buildShiftPlan(topoRot.accounts, topoRot.proxyGroups, settings)
        val gp = plan[groupId] ?: throw IllegalArgumentException("Không tìm thấy nhóm IP")
        if (gp.shifts.size <= 1) throw IllegalArgumentException("Nhóm IP này chỉ có 1 ca, không cần xoay ca.")

        val cur = shiftState[groupId] ?: (0 to System.currentTimeMillis())
        val prevShift = gp.shifts[cur.first % gp.shifts.size]
        val nextIdx = (cur.first + 1) % gp.shifts.size
        val nextShift = gp.shifts[nextIdx]
        val nextIds = nextShift.map { it.id }.toSet()

        for (acc in prevShift) {
            if (nextIds.contains(acc.id)) continue
            val rt = workers[acc.id]
            if (rt != null && rt.status == "RUNNING") {
                if (acc.role == "CLONE" && acc.transferConfig.transferAfterDaily) {
                    runTransferForAccount(acc.id)
                }
                stopAccount(acc.id, gracefulLogout = true)
            }
        }
        shiftState[groupId] = nextIdx to System.currentTimeMillis()
        logMsg(null, "🔄 Nhóm \"${gp.groupName}\" chuyển sang Ca ${nextIdx + 1}/${gp.shifts.size}")
        for (acc in nextShift) {
            if (manualPausedIds.contains(acc.id)) continue
            val st = workers[acc.id]?.status ?: "STOPPED"
            if (st == "STOPPED" || st == "ERROR") {
                try { startAccount(acc.id) } catch (_: Exception) {}
            }
        }
        emitState()
    }

    suspend fun stopAll() {
        schedulerRunning = false
        launchGen++
        val ids = workers.keys.toList()
        for (id in ids) {
            stopAccount(id, gracefulLogout = false)
        }
        persistRuntimeState(runningScheduler = false, extraActiveIds = emptyList())
        // Kill every bound slot process to reclaim 100% WebView memory immediately
        for (sc in slotConns.values.toList()) {
            cancelIdleKill(sc)
            sc.boundAccountIds.clear()
            killSlotProcess(sc.slotIndex)
        }
        slotConns.clear()
        ipCooldownUntil.clear()
        staggerLastByGroup.clear()
        lastGlobalStaggerAt = 0L
        sharedDirectCapHint = null
        socksBridge.stopAll()
        releaseWakeLocks()
        System.gc()
        emitState()
    }

    private suspend fun runWatchdogCycle() {
        if (watchdogBusy) return
        watchdogBusy = true
        try {
            // Non-blocking periodic mail transfer so a single mail scan never stalls scheduler/login polling
            val now = System.currentTimeMillis()
            if (now - lastWakeRenewAt >= 15 * 60_000L &&
                workers.values.any { it.status in listOf("RUNNING", "LOGGING_IN", "TRANSFERRING") }
            ) {
                lastWakeRenewAt = now
                acquireWakeLocks(forceRenew = true)
            }
            // Rotating 1-tab-at-a-time DOM GC (matching Main Android ĐSTK; never wipes disk cache routinely)
            if (lastDomGcAt == 0L) lastDomGcAt = now
            if (now - lastDomGcAt >= 60_000L && !vuotAiRunning && !vuotAiPreparing) {
                val runningWorkers = workers.values
                    .filter { it.status == "RUNNING" && it.slotIndex in 1..MAX_WORKER_SLOTS }
                    .sortedBy { it.accountId }
                if (runningWorkers.isNotEmpty()) {
                    lastDomGcAt = now
                    val pick = runningWorkers[domGcCursor % runningWorkers.size]
                    domGcCursor = (domGcCursor + 1) % runningWorkers.size
                    val m = slotConns[pick.slotIndex]?.serviceMessenger
                    if (m != null && m.binder.isBinderAlive) {
                        try {
                            m.send(Message.obtain(null, SlotProtocol.CMD_FREE_RAM).apply {
                                data = Bundle().apply {
                                    putString(SlotProtocol.KEY_ACCOUNT_ID, pick.accountId)
                                    putBoolean(SlotProtocol.KEY_CLEAR_CACHE, false)
                                }
                            })
                        } catch (_: Throwable) {}
                    }
                }
            }
            // Recover accounts stuck in PAUSED_VISIBLE if OS killed :inspect process while backgrounded
            val pausedVis = workers.values.filter {
                it.status == "PAUSED_VISIBLE" && it.inspectOpenedAt > 0L && (now - it.inspectOpenedAt) >= 8000L
            }
            if (pausedVis.isNotEmpty()) {
                val inspectAlive = try {
                    val am = getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
                    am.runningAppProcesses?.any { it.processName?.endsWith(":inspect") == true } == true
                } catch (_: Throwable) {
                    true
                }
                if (!inspectAlive) {
                    for (rt in pausedVis) {
                        logMsg(rt.accountId, "⚠️ Màn hình Xem bị hệ thống đóng khi ẩn app → tự động khôi phục chế độ ngầm!", "warn")
                        onInspectClosed(rt.accountId, null, rt.wasRunningBeforeInspect)
                    }
                }
            }
            // Persistent 15s recovery watchdog for enabled accounts stuck in ERROR / SLOT_ERROR
            if (now - lastErrorRecoveryAt >= 15_000L) {
                lastErrorRecoveryAt = now
                var restartedThisTick = 0
                for (acc in store.listAccounts()) {
                    if (!acc.enabled) continue
                    val rt = workers[acc.id] ?: continue
                    if (rt.status == "RUNNING") {
                        val rSince = runningSinceAt.getOrPut(acc.id) { now }
                        if (now - rSince > 60_000L) {
                            errorRetryCount.remove(acc.id)
                            errorNextRetryAt.remove(acc.id)
                        }
                        continue
                    }
                    runningSinceAt.remove(acc.id)
                    if (rt.status != "ERROR") continue
                    if (rt.manualPaused || manualPausedIds.contains(acc.id) || rt.finishingOut) continue
                    if (restartedThisTick >= 2) continue
                    val nextAt = errorNextRetryAt[acc.id] ?: 0L
                    if (now < nextAt) continue
                    val attempt = (errorRetryCount[acc.id] ?: 0) + 1
                    val backoffMs = when {
                        attempt <= 1 -> 10_000L
                        attempt == 2 -> 20_000L
                        else -> 40_000L
                    }
                    errorRetryCount[acc.id] = attempt
                    errorNextRetryAt[acc.id] = now + backoffMs
                    restartedThisTick++
                    logMsg(acc.id, "🔄 Watchdog tự phục hồi acc lỗi (${rt.phase}, lần $attempt, backoff ${backoffMs / 1000}s)...", "warn")
                    try {
                        startAccount(acc.id, bypassStagger = true)
                    } catch (_: Throwable) {}
                }
            }
            for (acc in store.listAccounts()) {
                val rt = workers[acc.id] ?: continue
                if (rt.status != "RUNNING" || rt.finishingOut) continue
                val canSendPeriodic = acc.role == "CLONE" || (acc.role == "MAIN" && resolveTargetMainCharName(acc).isNotEmpty())
                if (canSendPeriodic && acc.transferConfig.enabled && rt.startedAt != null && (now - rt.startedAt!!) >= 30_000L) {
                    val intervalMs = acc.transferConfig.intervalMinutes.coerceAtLeast(10) * 60_000L
                    val humanize = acc.transferConfig.humanizeTransfer
                    val due = if (rt.nextTransferAt > 0L) {
                        now >= rt.nextTransferAt
                    } else {
                        rt.lastTransferAt == null || (now - rt.lastTransferAt!!) >= intervalMs
                    }
                    if (due) {
                        if (isWorkerProtected(rt)) {
                            rt.nextTransferAt = now + 180_000L
                        } else {
                            rt.nextTransferAt = now + (intervalMs * (if (humanize) (0.7 + Math.random() * 0.6) else 1.0)).toLong()
                            scope.launch {
                                try { runTransferForAccount(acc.id) } catch (_: Throwable) {}
                            }
                        }
                    }
                }
            }

            if (schedulerRunning) {
                runSchedulerStep()
            }
            maybeAutoRecoverProxyDead(now)
        } finally {
            watchdogBusy = false
        }
    }

    private fun maybeAutoRecoverProxyDead(now: Long) {
        val backoffs = longArrayOf(45_000L, 60_000L, 90_000L, 120_000L, 180_000L)
        for (acc in store.listAccounts()) {
            if (!acc.enabled) continue
            val rt = workers[acc.id] ?: continue
            if (rt.status != "ERROR" || !rt.proxyDead || rt.manualPaused || manualPausedIds.contains(acc.id)) {
                if (rt.status == "RUNNING") {
                    proxyDeadRetryCount.remove(acc.id)
                    proxyDeadRetryAt.remove(acc.id)
                }
                continue
            }
            val nextAt = proxyDeadRetryAt[acc.id] ?: 0L
            if (now < nextAt) continue
            val attempt = proxyDeadRetryCount[acc.id] ?: 0
            val waitMs = backoffs[attempt.coerceAtMost(backoffs.lastIndex)]
            proxyDeadRetryAt[acc.id] = now + waitMs
            proxyDeadRetryCount[acc.id] = attempt + 1

            val pgId = acc.proxyGroupId.ifBlank { "direct" }
            if (pgId == "direct") continue
            val pg = store.listProxyGroups().find { it.id == pgId } ?: continue
            val rawUrl = pg.proxyUrl.trim()
            if (rawUrl.isBlank()) continue
            scope.launch(Dispatchers.IO) {
                val reachable = try {
                    val u = java.net.URI(rawUrl)
                    val host = u.host.orEmpty()
                    val port = if (u.port > 0) u.port else if (u.scheme.equals("socks5", true)) 1080 else if (u.scheme.equals("https", true)) 443 else 80
                    socksBridge.probeTcpReachable(host, port, 3500)
                } catch (_: Throwable) {
                    false
                }
                if (reachable) {
                    mainHandler.post {
                        val cur = workers[acc.id]
                        if (cur != null && cur.status == "ERROR" && cur.proxyDead && !cur.manualPaused && !manualPausedIds.contains(acc.id)) {
                            proxyDeadRetryCount.remove(acc.id)
                            proxyDeadRetryAt.remove(acc.id)
                            logMsg(acc.id, "✅ [${acc.username}] Proxy đã kết nối lại — tự động khởi động lại tài khoản!", "success")
                            try { startAccount(acc.id, bypassStagger = true) } catch (_: Throwable) {}
                        }
                    }
                }
            }
        }
    }

    private fun hasClearedBossSlot(acc: AccountRecord, rt: WorkerRuntimeState?, bossWin: BossHkWindow, vnDate: String): Boolean {
        val targetSlot = normalizeSlotId(bossWin.slotId)
        if (targetSlot.isEmpty()) return false
        val dbHit = acc.dailyProgress.bossHkKillsDate == vnDate &&
            acc.dailyProgress.bossHkSlotsDone.any { normalizeSlotId(it) == targetSlot }
        val liveHit = normalizeSlotId(rt?.telemetry?.optString("bossHkClearedSlot", "")) == targetSlot
        return dbHit || liveHit
    }

    private fun checkVnMidnightRollover(vnDate: String) {
        if (!store.rolloverDailyStatsIfNeeded(vnDate)) return
        recordedMissSlotIds.clear()
        synchronized(bossTimedOutIds) { bossTimedOutIds.clear() }
        bossTimedOutSlotId = ""
        completedBossSlotId = ""
        synchronized(bossSlotDurationsSec) {
            bossSlotDurationsSec.clear()
            bossTodayDurationsSec.clear()
            bossStatsSlotId = ""
            bossStatsDate = vnDate
        }
        towerSlowCooldownUntil.clear()
        for (rt in workers.values) {
            rt.towerTrackDate = vnDate
            rt.towerLatestFloor = -1
            rt.towerMeasureStartFloor = -1
            rt.keepAllDoneLoggedDate = ""
        }
        logMsg(null, "🌅 Sang ngày mới ($vnDate · 00:00 VN) — Đã tự động reset toàn bộ thống kê ngày, KNB dồn ngày & Boss HK!", "success")
        emitState()
    }

    private fun maybeRunGoldRebalance(settings: AppSettings) {
        if (!settings.goldRebalanceEnabled || interAccountTransferBusy) return
        if (vuotAiRunning || vuotAiPreparing) {
            lastGoldRebalanceAt = System.currentTimeMillis() + 120_000L
            return
        }
        val now = System.currentTimeMillis()
        if (now < lastGoldRebalanceAt) return
        val nextGapMs = (20 + kotlin.random.Random.nextInt(16)) * 60_000L
        lastGoldRebalanceAt = now + nextGapMs

        val minKeep = settings.goldMinKeepVan.coerceAtLeast(1000).toLong()
        val targetTopup = settings.goldTargetTopupVan.coerceAtLeast((minKeep + 1000L).toInt()).toLong()
        val donorReserve = settings.goldDonorReserveVan.coerceAtLeast(5000).toLong()

        val running = store.listAccounts()
            .filter { it.enabled }
            .mapNotNull { acc ->
                val rt = workers[acc.id]
                val name = rt?.charName?.ifBlank { acc.charName } ?: acc.charName
                if (rt != null && rt.status == "RUNNING" && rt.slotIndex > 0 && rt.gold > 0L && name.isNotBlank()) {
                    Triple(acc, rt, name.trim())
                } else null
            }
        if (running.size < 2) return

        val recipientInfo = running.map { entry ->
            val (acc, rt, _) = entry
            val bought = rt.telemetry?.optInt("knbBoughtToday", 0) ?: 0
            val limit = (rt.telemetry?.optInt("knbDailyLimit", 1000) ?: 1000).coerceAtLeast(1)
            val knbRem = (limit - bought).coerceAtLeast(0)
            val knbNeedVan = if (knbRem > 0) knbRem.toLong() * 10L + 2000L else 0L
            val effMin = maxOf(minKeep, minOf(12000L, knbNeedVan))
            val effTarget = maxOf(targetTopup, knbNeedVan + 2000L)
            Pair(entry, Triple(rt.gold < effMin, knbRem, maxOf(0L, effTarget - rt.gold)))
        }.filter { (entry, info) ->
            info.first && now - (goldRebalanceRecvAt[entry.first.id] ?: 0L) >= 4 * 3600_000L
        }.sortedWith(
            compareByDescending<Pair<Triple<AccountRecord, WorkerRuntimeState, String>, Triple<Boolean, Int, Long>>> {
                if (it.second.second > 0) 1 else 0
            }.thenByDescending { it.second.third }
        ).firstOrNull() ?: return
        val recipient = recipientInfo.first
        val recGroup = recipient.second.effectiveProxyGroupId.ifBlank { recipient.first.proxyGroupId.ifBlank { "direct" } }

        val donorInfo = running
            .map { entry ->
                val (_, rt, _) = entry
                val bought = rt.telemetry?.optInt("knbBoughtToday", 0) ?: 0
                val limit = (rt.telemetry?.optInt("knbDailyLimit", 1000) ?: 1000).coerceAtLeast(1)
                val dRem = (limit - bought).coerceAtLeast(0)
                val safeRes = maxOf(donorReserve, dRem.toLong() * 10L + 3000L)
                Pair(entry, safeRes)
            }
            .filter { (entry, safeRes) ->
                entry.first.id != recipient.first.id &&
                    entry.second.status != "TRANSFERRING" &&
                    entry.second.gold > safeRes &&
                    now - (goldRebalanceSentAt[entry.first.id] ?: 0L) >= 3600_000L
            }
            .sortedWith(
                compareByDescending<Pair<Triple<AccountRecord, WorkerRuntimeState, String>, Long>> {
                    if (it.first.second.effectiveProxyGroupId.ifBlank { it.first.first.proxyGroupId.ifBlank { "direct" } } == recGroup) 1 else 0
                }.thenByDescending { it.first.second.gold - it.second }
            )
            .firstOrNull() ?: return
        val donor = donorInfo.first

        val rawNeed = maxOf(1000L, recipientInfo.second.third)
        val avail = maxOf(0L, donor.second.gold - donorInfo.second)
        var sendVan = (minOf(rawNeed, avail) / 500L) * 500L
        if (sendVan < 1000L) sendVan = minOf(rawNeed, avail)
        if (sendVan < 1000L) return

        val notes = listOf("gui it bac", "mua mau nhe", "cam tam it van", "do knb di")
        val note = notes[kotlin.random.Random.nextInt(notes.size)]
        val msg = Message.obtain(null, SlotProtocol.CMD_SEND_GOLD_MAIL).apply {
            data = Bundle().apply {
                putString(SlotProtocol.KEY_ACCOUNT_ID, donor.first.id)
                putString(SlotProtocol.KEY_TARGET_MAIN_CHAR, recipient.third)
                putLong(SlotProtocol.KEY_GOLD, sendVan * 10_000L)
                putString(SlotProtocol.KEY_MAIL_NOTE, note)
            }
        }
        try {
            val conn = slotConns[donor.second.slotIndex]?.serviceMessenger
            if (conn != null) {
                conn.send(msg)
                goldRebalanceRecvAt[recipient.first.id] = now
                goldRebalanceSentAt[donor.first.id] = now
                logMsg(donor.first.id, "💰 [Luân chuyển Vạn] ${donor.first.username} → ${recipient.first.username} (${recipient.third}): +$sendVan vạn", "success")
            }
        } catch (_: Throwable) {}
    }

    suspend fun maybeRunGoldSetShare(settings: AppSettings = store.getSettings(), manual: Boolean = false): JSONObject {
        if (goldSetShareBusy || interAccountTransferBusy) return JSONObject().put("ok", false).put("sent", 0).put("exchanged", 0).put("kim", 0).put("reason", "busy")
        if (!manual && !settings.goldSetShareEnabled) return JSONObject().put("ok", true).put("sent", 0).put("exchanged", 0).put("kim", 0).put("reason", "disabled")
        if (!manual && (vuotAiRunning || vuotAiPreparing)) {
            lastGoldSetShareAt = System.currentTimeMillis() + 120_000L
            return JSONObject().put("ok", true).put("sent", 0).put("exchanged", 0).put("kim", 0).put("reason", "va_active")
        }
        val now = System.currentTimeMillis()
        if (!manual && now < lastGoldSetShareAt) return JSONObject().put("ok", true).put("sent", 0).put("exchanged", 0).put("kim", 0).put("reason", "cooldown")
        if (!manual) lastGoldSetShareAt = now + (20 + kotlin.random.Random.nextInt(11)) * 60_000L

        val running = store.listAccounts()
            .filter { it.enabled }
            .mapNotNull { acc ->
                val rt = workers[acc.id]
                val name = rt?.charName?.ifBlank { acc.charName } ?: acc.charName
                if (isVuotAiOnline(rt) && name.isNotBlank()) Pair(acc, rt!!) else null
            }
        if (running.size < 2) return JSONObject().put("ok", true).put("sent", 0).put("exchanged", 0).put("kim", 0).put("reason", "need_2_running")

        goldSetShareBusy = true
        interAccountTransferBusy = true
        try {
            data class GsPiece(val accId: String, val uid: String, val setId: String, val setName: String, val pieceName: String, val kim: Int, val total: Int)
            class GsAcc(val accId: String, val username: String, val charName: String, val role: String, var used: Int, val daily: Int, var freeSlots: Int, val busy: Boolean, val pieces: List<GsPiece>)
            val enabledSets = mutableSetOf<String>()
            val snaps = mutableListOf<GsAcc>()
            var mailGoldFee = 0
            for ((acc, rt) in running) {
                val cfgList = if (acc.autoConfig.autoExchangeGoldSets) acc.autoConfig.exchangeGoldSets else emptyList()
                enabledSets.addAll(cfgList.ifEmpty { listOf("kim_phong", "thien_hoang", "dinh_quoc") })
                val r = sendVuotAiOp(acc.id, "getGoldSetPieceSnapshot", JSONObject(), 15_000L)
                if (!r.optBoolean("ok", false)) continue
                if (mailGoldFee == 0) mailGoldFee = r.optInt("mailGoldFee", 0).coerceAtLeast(0)
                val arr = r.optJSONArray("pieces") ?: JSONArray()
                val plist = mutableListOf<GsPiece>()
                for (i in 0 until arr.length()) {
                    val p = arr.optJSONObject(i) ?: continue
                    val uid = p.optString("uid", "")
                    val setId = p.optString("setId", "")
                    val pieceName = p.optString("pieceName", "")
                    if (uid.isNotBlank() && setId.isNotBlank() && pieceName.isNotBlank()) {
                        plist.add(GsPiece(acc.id, uid, setId, p.optString("setName", setId), pieceName, p.optInt("kim", 0), p.optInt("totalPieces", 0)))
                    }
                }
                snaps.add(GsAcc(acc.id, acc.username, r.optString("charName", rt.charName.ifBlank { acc.charName }), acc.role, r.optInt("used", 0), r.optInt("daily", 10).coerceAtLeast(1), r.optInt("freeSlots", 0), rt.status == "TRANSFERRING", plist))
            }
            if (snaps.size < 2 || enabledSets.isEmpty()) {
                return JSONObject().put("ok", true).put("sent", 0).put("exchanged", 0).put("kim", 0).put("reason", "no_pieces")
            }

            val priority = listOf("an_bang", "hiep_cot", "nhu_tinh", "dong_sat", "dinh_quoc", "thien_hoang", "kim_phong")
            val namesBySet = mutableMapOf<String, MutableSet<String>>()
            val totalBySet = mutableMapOf<String, Int>()
            for (a in snaps) for (p in a.pieces) {
                if (p.setId !in enabledSets) continue
                namesBySet.getOrPut(p.setId) { mutableSetOf() }.add(p.pieceName)
                totalBySet[p.setId] = maxOf(totalBySet[p.setId] ?: 0, p.total)
            }
            val usedUids = mutableSetOf<String>()
            data class GsMove(val fromId: String, val fromUser: String, val toId: String, val toChar: String, val toUser: String, val setName: String, val uid: String, val pieceName: String)
            val moves = mutableListOf<GsMove>()

            fun ownedMap(acc: GsAcc, setId: String): Map<String, List<GsPiece>> =
                acc.pieces.filter { it.setId == setId && "${acc.accId}:${it.uid}" !in usedUids }.groupBy { it.pieceName }

            for (setId in priority) {
                if (setId !in enabledSets) continue
                val allNames = namesBySet[setId]?.toList() ?: continue
                val req = totalBySet[setId] ?: 0
                if (req <= 0 || allNames.size < req) continue
                for (a in snaps) {
                    while (a.used < a.daily) {
                        val own = ownedMap(a, setId)
                        if (own.size < req) break
                        for (nm in allNames) own[nm]?.firstOrNull()?.let { usedUids.add("${a.accId}:${it.uid}") }
                        a.used++
                    }
                }
                var guard = 15
                while (guard-- > 0 && moves.size < if (manual) 20 else 6) {
                    val global = allNames.associateWith { nm ->
                        snaps.flatMap { a -> a.pieces.filter { it.setId == setId && it.pieceName == nm && "${a.accId}:${it.uid}" !in usedUids }.map { Pair(a, it) } }
                    }
                    if (allNames.any { global[it].isNullOrEmpty() }) break
                    val chosen = snaps
                        .filter { it.charName.isNotBlank() && it.used < it.daily }
                        .map { it to allNames.filter { nm -> !ownedMap(it, setId).containsKey(nm) } }
                        .filter { (a, miss) -> miss.isNotEmpty() && a.freeSlots >= miss.size + 2 }
                        .sortedWith(compareBy<Pair<GsAcc, List<String>>> { it.second.size }.thenByDescending { it.first.daily - it.first.used }.thenByDescending { if (it.first.role == "MAIN") 1 else 0 })
                        .firstOrNull() ?: break
                    val rec = chosen.first
                    val missing = chosen.second
                    val temp = mutableSetOf<String>()
                    val picks = mutableListOf<Pair<GsAcc, GsPiece>>()
                    var ok = true
                    for (nm in missing) {
                        val donor = global[nm].orEmpty()
                            .filter { (a, p) -> a.accId != rec.accId && !a.busy && (manual || now - (goldSetShareSentAt[a.accId] ?: 0L) >= 15 * 60_000L) && "${a.accId}:${p.uid}" !in temp }
                            .sortedWith(compareByDescending<Pair<GsAcc, GsPiece>> { if ((ownedMap(it.first, setId)[nm]?.size ?: 0) >= 2) 1 else 0 }.thenByDescending { if (it.first.used >= it.first.daily) 1 else 0 })
                            .firstOrNull()
                        if (donor == null) { ok = false; break }
                        temp.add("${donor.first.accId}:${donor.second.uid}")
                        picks.add(donor)
                    }
                    if (!ok) break
                    val setKim = picks.firstOrNull()?.second?.kim ?: 0
                    if (mailGoldFee > 0 && setKim > 0 && picks.size * mailGoldFee >= setKim) break
                    val recOwn = ownedMap(rec, setId)
                    for (nm in allNames) recOwn[nm]?.firstOrNull()?.let { usedUids.add("${rec.accId}:${it.uid}") }
                    for ((dAcc, dPiece) in picks) {
                        usedUids.add("${dAcc.accId}:${dPiece.uid}")
                        moves.add(GsMove(dAcc.accId, dAcc.username, rec.accId, rec.charName, rec.username, dPiece.setName, dPiece.uid, dPiece.pieceName))
                        if (!manual) goldSetShareSentAt[dAcc.accId] = now
                    }
                    rec.freeSlots -= picks.size
                    rec.used++
                }
            }
            if (moves.isEmpty()) return JSONObject().put("ok", true).put("sent", 0).put("exchanged", 0).put("kim", 0).put("reason", "no_complete_set")

            var sent = 0
            val receivers = mutableSetOf<String>()
            val grouped = moves.groupBy { "${it.fromId}->${it.toId}" }
            for ((_, group) in grouped) {
                val first = group.first()
                val uidArr = JSONArray()
                group.take(10).forEach { uidArr.put(it.uid) }
                val payload = JSONObject().put("toName", first.toChar).put("itemUids", uidArr).put("gold", 0).put("knb", 0).put("note", "ghep bo hk")
                val sr = sendVuotAiOp(first.fromId, "sendItemMail", payload, 20_000L)
                if (sr.optBoolean("ok", false)) {
                    sent += uidArr.length()
                    receivers.add(first.toId)
                    logMsg(first.fromId, "🟡 [Ghép HKC] ${first.fromUser} → ${first.toUser} (${first.setName}): gửi ${uidArr.length()} món", "success")
                }
            }
            var exchanged = 0
            var kim = 0
            if (receivers.isNotEmpty()) {
                delay(1500L)
                val vnDate = getVnClock().vnDate
                val setIdsArr = JSONArray(enabledSets.toList())
                for (rid in receivers) {
                    sendVuotAiOp(rid, "claimAllMail", JSONObject().put("keepInTown", true), 20_000L)
                    val ex = sendVuotAiOp(rid, "exchangeGoldSets", JSONObject().put("setIds", setIdsArr), 30_000L)
                    val exCnt = ex.optInt("exchanged", 0)
                    val exKim = ex.optInt("kim", 0)
                    if (exCnt > 0) {
                        exchanged += exCnt
                        kim += exKim
                        store.recordKnbLedger(rid, vnDate, JSONObject().put("goldSetKim", exKim).put("goldSetCount", exCnt))
                        logMsg(rid, "👑 [Ghép HKC] Đã đổi $exCnt bộ → +$exKim KNB qua Thư", "success")
                    }
                }
            }
            return JSONObject().put("ok", true).put("sent", sent).put("exchanged", exchanged).put("kim", kim)
        } finally {
            goldSetShareBusy = false
            interAccountTransferBusy = false
        }
    }

    suspend fun maybeRunHorseShare(settings: AppSettings = store.getSettings(), manual: Boolean = false): JSONObject {
        if (horseShareBusy || interAccountTransferBusy) return JSONObject().put("ok", false).put("sent", 0).put("opened", 0).put("sold", 0).put("reason", "busy")
        if (!manual && !settings.horseShareEnabled) return JSONObject().put("ok", true).put("sent", 0).put("opened", 0).put("sold", 0).put("reason", "disabled")
        if (!manual && (vuotAiRunning || vuotAiPreparing)) {
            lastHorseShareAt = System.currentTimeMillis() + 120_000L
            return JSONObject().put("ok", true).put("sent", 0).put("opened", 0).put("sold", 0).put("reason", "va_active")
        }
        val now = System.currentTimeMillis()
        if (!manual && now < lastHorseShareAt) return JSONObject().put("ok", true).put("sent", 0).put("opened", 0).put("sold", 0).put("reason", "cooldown")
        if (!manual) {
            val nextGapMs = (15 + kotlin.random.Random.nextInt(11)) * 60_000L
            lastHorseShareAt = now + nextGapMs
        }
        val enabledAccounts = store.listAccounts().filter { it.enabled }
        val running = enabledAccounts
            .mapNotNull { acc ->
                val rt = workers[acc.id]
                val name = rt?.charName?.ifBlank { acc.charName } ?: acc.charName
                if (isVuotAiOnline(rt) && name.isNotBlank()) {
                    Triple(acc, rt!!, name.trim())
                } else null
            }
        if (running.isEmpty()) return JSONObject().put("ok", true).put("sent", 0).put("opened", 0).put("sold", 0).put("reason", "none_running")
        if (running.size < 2 && !settings.horseAutoOpenChests) return JSONObject().put("ok", true).put("sent", 0).put("opened", 0).put("sold", 0).put("reason", "need_2_running")

        horseShareBusy = true
        interAccountTransferBusy = true
        try {
            data class HorseItem(val uid: String, val name: String, val species: String, val tier: Int)
            data class AccSnap(
                val acc: AccountRecord,
                val rt: WorkerRuntimeState,
                val charName: String,
                val owned: MutableSet<String>,
                var stableCount: Int,
                val stableCap: Int,
                val spares: MutableList<HorseItem>
            )
            var opened = 0
            val snaps = mutableListOf<AccSnap>()
            for ((acc, rt, charName) in running) {
                if (settings.horseAutoOpenChests) {
                    val openRes = sendVuotAiOp(acc.id, "openHorseChests", JSONObject(), 25_000L)
                    val got = openRes.optInt("opened", 0)
                    if (got > 0) {
                        opened += got
                        logMsg(acc.id, "🎁 [Chia Ngựa] ${acc.username}: mở $got Rương Ngựa", "success")
                    }
                    delay(2000L)
                }
                val snap = sendVuotAiOp(acc.id, "horseSnapshot", JSONObject(), 18_000L)
                if (!snap.optBoolean("ok", false)) continue
                val ownedArr = snap.optJSONArray("owned") ?: JSONArray()
                val ownedSet = mutableSetOf<String>()
                for (i in 0 until ownedArr.length()) {
                    val sp = ownedArr.optString(i, "")
                    if (sp.isNotEmpty()) ownedSet.add(sp)
                }
                val spareArr = snap.optJSONArray("spares") ?: JSONArray()
                val spares = mutableListOf<HorseItem>()
                for (i in 0 until spareArr.length()) {
                    val obj = spareArr.optJSONObject(i) ?: continue
                    val uid = obj.optString("uid", "")
                    val sp = obj.optString("species", "")
                    if (uid.isNotEmpty() && sp.isNotEmpty()) {
                        spares.add(HorseItem(uid, obj.optString("name", ""), sp, obj.optInt("tier", 0)))
                    }
                }
                spares.sortByDescending { it.tier }
                rt.horseSummary = JSONObject().apply {
                    put("owned", ownedSet.size)
                    put("total", snap.optInt("total", 0))
                    put("hpPct", snap.optInt("hpPct", 0))
                    put("xpPct", snap.optInt("xpPct", 0))
                    put("spareCount", spares.size)
                    put("chests", snap.optInt("horseChests", 0))
                }
                snaps.add(AccSnap(acc, rt, charName, ownedSet, snap.optInt("stableCount", 0), snap.optInt("stableCap", 60), spares))
            }

            val recipients = snaps
                .filter { it.stableCount < it.stableCap }
                .sortedWith(compareByDescending<AccSnap> { if (it.acc.role == "MAIN") 1 else 0 }.thenBy { it.owned.size })
            val maxTransfers = if (manual) 6 else 1
            val cooldownMs = 10 * 60_000L
            val usedUids = mutableSetOf<String>()
            val notes = listOf("gui con ngua", "bo sung ma truong", "tang con ngua ne")
            var sent = 0
            val claimIds = mutableSetOf<String>()

            for (rec in recipients) {
                if (sent >= maxTransfers) break
                var bestDonor: AccSnap? = null
                var bestHorse: HorseItem? = null
                for (donor in snaps) {
                    if (donor.acc.id == rec.acc.id) continue
                    if (donor.rt.status == "TRANSFERRING") continue
                    if (!manual && now - (horseShareSentAt[donor.acc.id] ?: 0L) < cooldownMs) continue
                    val cand = donor.spares.firstOrNull { it.uid !in usedUids && it.species !in rec.owned } ?: continue
                    if (bestHorse == null || cand.tier > bestHorse.tier) {
                        bestDonor = donor
                        bestHorse = cand
                    }
                }
                if (bestDonor == null || bestHorse == null) continue
                val note = notes[kotlin.random.Random.nextInt(notes.size)]
                val payload = JSONObject()
                    .put("toName", rec.charName)
                    .put("itemUids", JSONArray().put(bestHorse.uid))
                    .put("gold", 0)
                    .put("knb", 0)
                    .put("note", note)
                val res = sendVuotAiOp(bestDonor.acc.id, "sendHorseMail", payload, 20_000L)
                if (res.optBoolean("ok", false)) {
                    sent += 1
                    usedUids.add(bestHorse.uid)
                    bestDonor.spares.removeAll { it.uid == bestHorse.uid }
                    rec.owned.add(bestHorse.species)
                    rec.stableCount += 1
                    horseShareSentAt[bestDonor.acc.id] = now
                    claimIds.add(rec.acc.id)
                    logMsg(bestDonor.acc.id, "🐎 [Chia Ngựa] ${bestDonor.acc.username} → ${rec.acc.username} (${rec.charName}): ${bestHorse.name}", "success")
                } else {
                    logMsg(bestDonor.acc.id, "⚠️ [Chia Ngựa] ${bestDonor.acc.username} → ${rec.acc.username} thất bại: ${res.optString("error", "unknown")}", "warn")
                }
                delay(2200L)
            }

            if (claimIds.isNotEmpty()) {
                delay(2_500L)
                for (recId in claimIds) {
                    val recAcc = store.getAccount(recId)
                    if (!manual && recAcc?.autoConfig?.autoClaimMail == false) continue
                    sendVuotAiOp(recId, "claimHorseMail", JSONObject(), 30_000L)
                }
            }

            var sold = 0
            if (settings.horseAutoSellExcess && snaps.isNotEmpty() && snaps.size >= enabledAccounts.size) {
                for (donor in snaps) {
                    val uids = JSONArray()
                    val names = mutableListOf<String>()
                    for (h in donor.spares) {
                        if (h.uid in usedUids) continue
                        val everyoneHasOrFull = snaps.all { it.stableCount >= it.stableCap || h.species in it.owned }
                        if (everyoneHasOrFull) {
                            uids.put(h.uid)
                            names.add(h.name.ifBlank { h.species })
                        }
                    }
                    if (uids.length() > 0) {
                        val sellRes = sendVuotAiOp(donor.acc.id, "sellSpareHorses", JSONObject().put("uids", uids), 25_000L)
                        val cnt = sellRes.optInt("sold", 0)
                        if (cnt > 0) {
                            sold += cnt
                            logMsg(donor.acc.id, "🪙 [Chia Ngựa] ${donor.acc.username}: bán $cnt ngựa dư (toàn dàn đã đủ): ${names.joinToString(", ")}", "success")
                        }
                        delay(2000L)
                    }
                }
            }

            if (manual && opened == 0 && sent == 0 && sold == 0) {
                logMsg(null, "🐎 [Chia Ngựa] Không có rương ngựa/ngựa dư phù hợp để xử lý.")
            }
            emitState()
            return JSONObject().put("ok", true).put("sent", sent).put("opened", opened).put("sold", sold)
        } finally {
            horseShareBusy = false
            interAccountTransferBusy = false
        }
    }

    private suspend fun collectHkmpShardSnapshots(): List<JSONObject> {
        val accounts = store.listAccounts()
        val list = mutableListOf<JSONObject>()
        for (acc in accounts) {
            val rt = workers[acc.id]
            val base = JSONObject().apply {
                put("accountId", acc.id)
                put("username", acc.username)
                put("charName", (rt?.charName?.ifBlank { acc.charName } ?: acc.charName).trim())
                put("role", acc.role)
                put("online", false)
                put("faction", "")
                put("level", rt?.telemetry?.optInt("lvl", 0) ?: 0)
                put("shards", JSONArray())
                put("packed", JSONArray())
                put("invUsed", 0)
                put("invMax", 60)
                put("freeSlots", 0)
                put("packRefused", "")
            }
            if (!isVuotAiOnline(rt)) {
                list.add(base)
                continue
            }
            val snap = sendVuotAiOp(acc.id, "hkmpSnapshot", JSONObject(), 18_000L)
            if (snap.optBoolean("ok", false)) {
                base.put("online", true)
                val nm = snap.optString("charName", "").trim()
                if (nm.isNotEmpty()) base.put("charName", nm)
                base.put("faction", snap.optString("faction", ""))
                val snapLvl = snap.optInt("level", 0)
                if (snapLvl > 0) base.put("level", snapLvl)
                base.put("shards", snap.optJSONArray("shards") ?: JSONArray())
                base.put("packed", snap.optJSONArray("packed") ?: JSONArray())
                base.put("invUsed", snap.optInt("invUsed", 0))
                base.put("invMax", snap.optInt("invMax", 60))
                base.put("freeSlots", snap.optInt("freeSlots", 0))
                base.put("packRefused", snap.optString("packRefused", ""))
            }
            list.add(base)
        }
        return list
    }

    private fun aggregateHkmpShards(snaps: List<JSONObject>): JSONObject {
        data class MainItem(
            val name: String,
            var faction: String,
            var cost: Int,
            var rawCount: Int = 0,
            var packedCount: Int = 0
        )
        data class Holder(
            val accountId: String,
            val username: String,
            val charName: String,
            val rawCount: Int,
            val packedCount: Int,
            val totalCount: Int,
            val packRefused: String
        )
        data class CloneItem(
            val name: String,
            var faction: String,
            var cost: Int,
            var cloneTotal: Int = 0,
            val holders: MutableList<Holder> = mutableListOf()
        )

        val mainSnap = snaps.firstOrNull { it.optString("role") == "MAIN" }
        val mainMap = linkedMapOf<String, MainItem>()
        val cloneMap = linkedMapOf<String, CloneItem>()
        val accOut = JSONArray()
        var mainShardsTotal = 0
        var cloneShardsTotal = 0
        var onlineCount = 0

        for (s in snaps) {
            val isOnline = s.optBoolean("online", false)
            if (isOnline) onlineCount++
            val rawArr = s.optJSONArray("shards") ?: JSONArray()
            val packArr = s.optJSONArray("packed") ?: JSONArray()
            var rawTotal = 0
            var packedTotal = 0
            var packedLockedCount = 0
            for (i in 0 until rawArr.length()) rawTotal += rawArr.optJSONObject(i)?.optInt("count", 0)?.coerceAtLeast(0) ?: 0
            for (i in 0 until packArr.length()) {
                val po = packArr.optJSONObject(i) ?: continue
                packedTotal += po.optInt("count", 0).coerceAtLeast(0)
                if (po.optBoolean("locked", false)) packedLockedCount++
            }

            accOut.put(JSONObject().apply {
                put("accountId", s.optString("accountId"))
                put("username", s.optString("username"))
                put("charName", s.optString("charName"))
                put("role", s.optString("role"))
                put("online", isOnline)
                put("faction", s.optString("faction"))
                put("rawTotal", rawTotal)
                put("packedTotal", packedTotal)
                put("packedPacksCount", packArr.length())
                put("packedLockedCount", packedLockedCount)
                put("freeSlots", s.optInt("freeSlots", 0))
                put("invUsed", s.optInt("invUsed", 0))
                put("invMax", s.optInt("invMax", 60))
                put("packRefused", s.optString("packRefused", ""))
            })

            if (!isOnline) continue
            val isMain = if (mainSnap != null) s.optString("accountId") == mainSnap.optString("accountId") else s.optString("role") == "MAIN"
            if (isMain) {
                for (i in 0 until rawArr.length()) {
                    val r = rawArr.optJSONObject(i) ?: continue
                    val nm = r.optString("name", "").trim()
                    val cnt = r.optInt("count", 0).coerceAtLeast(0)
                    if (nm.isEmpty() || cnt <= 0) continue
                    val cur = mainMap.getOrPut(nm) { MainItem(nm, r.optString("faction", ""), r.optInt("cost", 0).coerceAtLeast(0)) }
                    if (cur.faction.isEmpty()) cur.faction = r.optString("faction", "")
                    if (cur.cost <= 0) cur.cost = r.optInt("cost", 0).coerceAtLeast(0)
                    cur.rawCount += cnt
                    mainShardsTotal += cnt
                }
                for (i in 0 until packArr.length()) {
                    val p = packArr.optJSONObject(i) ?: continue
                    val nm = p.optString("name", "").trim()
                    val cnt = p.optInt("count", 0).coerceAtLeast(0)
                    if (nm.isEmpty() || cnt <= 0) continue
                    val cur = mainMap.getOrPut(nm) { MainItem(nm, p.optString("faction", ""), p.optInt("cost", 0).coerceAtLeast(0)) }
                    if (cur.faction.isEmpty()) cur.faction = p.optString("faction", "")
                    if (cur.cost <= 0) cur.cost = p.optInt("cost", 0).coerceAtLeast(0)
                    cur.packedCount += cnt
                    mainShardsTotal += cnt
                }
            } else {
                val perAcc = linkedMapOf<String, MainItem>()
                for (i in 0 until rawArr.length()) {
                    val r = rawArr.optJSONObject(i) ?: continue
                    val nm = r.optString("name", "").trim()
                    val cnt = r.optInt("count", 0).coerceAtLeast(0)
                    if (nm.isEmpty() || cnt <= 0) continue
                    val cur = perAcc.getOrPut(nm) { MainItem(nm, r.optString("faction", ""), r.optInt("cost", 0).coerceAtLeast(0)) }
                    if (cur.faction.isEmpty()) cur.faction = r.optString("faction", "")
                    if (cur.cost <= 0) cur.cost = r.optInt("cost", 0).coerceAtLeast(0)
                    cur.rawCount += cnt
                }
                for (i in 0 until packArr.length()) {
                    val p = packArr.optJSONObject(i) ?: continue
                    val nm = p.optString("name", "").trim()
                    val cnt = p.optInt("count", 0).coerceAtLeast(0)
                    if (nm.isEmpty() || cnt <= 0) continue
                    val cur = perAcc.getOrPut(nm) { MainItem(nm, p.optString("faction", ""), p.optInt("cost", 0).coerceAtLeast(0)) }
                    if (cur.faction.isEmpty()) cur.faction = p.optString("faction", "")
                    if (cur.cost <= 0) cur.cost = p.optInt("cost", 0).coerceAtLeast(0)
                    cur.packedCount += cnt
                }
                for ((nm, entry) in perAcc) {
                    val tot = entry.rawCount + entry.packedCount
                    if (tot <= 0) continue
                    val cur = cloneMap.getOrPut(nm) { CloneItem(nm, entry.faction, entry.cost) }
                    if (cur.faction.isEmpty()) cur.faction = entry.faction
                    if (cur.cost <= 0) cur.cost = entry.cost
                    cur.cloneTotal += tot
                    cur.holders.add(Holder(s.optString("accountId"), s.optString("username"), s.optString("charName"), entry.rawCount, entry.packedCount, tot, s.optString("packRefused", "")))
                    cloneShardsTotal += tot
                }
            }
        }

        val mainRows = mainMap.values.map { m ->
            val tot = m.rawCount + m.packedCount
            val cloneCnt = cloneMap[m.name]?.cloneTotal ?: 0
            val comb = tot + cloneCnt
            val craftable = m.cost > 0 && tot >= m.cost
            JSONObject().apply {
                put("name", m.name)
                put("faction", m.faction)
                put("cost", m.cost)
                put("rawCount", m.rawCount)
                put("packedCount", m.packedCount)
                put("totalCount", tot)
                put("craftable", craftable)
                put("craftableSets", if (m.cost > 0) tot / m.cost else 0)
                put("cloneCount", cloneCnt)
                put("combinedTotal", comb)
                put("combinedCraftable", m.cost > 0 && comb >= m.cost)
            }
        }.sortedWith(compareByDescending<JSONObject> { if (it.optBoolean("craftable")) 1 else 0 }
            .thenByDescending { val c = it.optInt("cost", 0); if (c > 0) it.optInt("totalCount", 0).toDouble() / c else 0.0 }
            .thenByDescending { it.optInt("totalCount", 0) }
            .thenBy { it.optString("name", "") })

        val cloneRows = cloneMap.values.map { c ->
            val mTot = mainMap[c.name]?.let { it.rawCount + it.packedCount } ?: 0
            val comb = mTot + c.cloneTotal
            val hArr = JSONArray()
            for (h in c.holders) {
                hArr.put(JSONObject().apply {
                    put("accountId", h.accountId)
                    put("username", h.username)
                    put("charName", h.charName)
                    put("rawCount", h.rawCount)
                    put("packedCount", h.packedCount)
                    put("totalCount", h.totalCount)
                    put("packRefused", h.packRefused)
                })
            }
            JSONObject().apply {
                put("name", c.name)
                put("faction", c.faction)
                put("cost", c.cost)
                put("cloneTotal", c.cloneTotal)
                put("mainTotal", mTot)
                put("combinedTotal", comb)
                put("combinedCraftable", c.cost > 0 && comb >= c.cost)
                put("holders", hArr)
            }
        }.sortedWith(compareByDescending<JSONObject> { if (it.optBoolean("combinedCraftable")) 1 else 0 }
            .thenByDescending { it.optInt("cloneTotal", 0) }
            .thenBy { it.optString("name", "") })

        val allNames = mutableSetOf<String>()
        allNames.addAll(mainMap.keys)
        allNames.addAll(cloneMap.keys)
        var combinedCraftableCount = 0
        for (nm in allNames) {
            val m = mainMap[nm]
            val c = cloneMap[nm]
            val cost = m?.cost?.takeIf { it > 0 } ?: c?.cost ?: 0
            val tot = (m?.let { it.rawCount + it.packedCount } ?: 0) + (c?.cloneTotal ?: 0)
            if (cost > 0 && tot >= cost) combinedCraftableCount++
        }

        val mainArr = JSONArray().apply { mainRows.forEach { put(it) } }
        val cloneArr = JSONArray().apply { cloneRows.forEach { put(it) } }
        val mainCraftableCount = mainRows.count { it.optBoolean("craftable") }
        val factionRouteMap = resolveHkmpFactionTargets(snaps)
        val factionRoutesArr = JSONArray().apply {
            for (r in factionRouteMap.values) put(r)
        }

        return JSONObject().apply {
            put("ok", true)
            put("scannedAt", System.currentTimeMillis())
            if (mainSnap != null) {
                put("mainAccount", JSONObject().apply {
                    put("accountId", mainSnap.optString("accountId"))
                    put("username", mainSnap.optString("username"))
                    put("charName", mainSnap.optString("charName"))
                    put("online", mainSnap.optBoolean("online"))
                    put("faction", mainSnap.optString("faction"))
                })
            } else {
                put("mainAccount", JSONObject.NULL)
            }
            put("factionRoutes", factionRoutesArr)
            put("mainShards", mainArr)
            put("cloneShards", cloneArr)
            put("accounts", accOut)
            put("totals", JSONObject().apply {
                put("mainShardsTotal", mainShardsTotal)
                put("mainUniqueCount", mainRows.size)
                put("mainCraftableCount", mainCraftableCount)
                put("cloneShardsTotal", cloneShardsTotal)
                put("cloneUniqueCount", cloneRows.size)
                put("combinedShardsTotal", mainShardsTotal + cloneShardsTotal)
                put("combinedCraftableCount", combinedCraftableCount)
                put("onlineCount", onlineCount)
                put("totalCount", snaps.size)
            })
        }
    }

    suspend fun exchangeGoldSetsForAccount(accountId: String): JSONObject {
        val acc = store.getAccount(accountId)
            ?: return JSONObject().put("ok", false).put("error", "Không tìm thấy tài khoản.")
        val rt = workers[accountId]
        if (!isVuotAiOnline(rt)) {
            return JSONObject().put("ok", false).put("error", "Tài khoản chưa online.")
        }
        val payload = JSONObject().put("setIds", JSONArray(acc.autoConfig.exchangeGoldSets))
        val res = sendVuotAiOp(accountId, "exchangeGoldSets", payload, 35_000L)
        if (res.optInt("exchanged", 0) > 0) {
            val setsArr = res.optJSONArray("sets")
            val setsStr = if (setsArr != null) (0 until setsArr.length()).joinToString(", ") { setsArr.optString(it) } else ""
            logMsg(accountId, "👑 [Thu Hồi Sứ] ${acc.charName.ifBlank { acc.username }}: đổi ${res.optInt("exchanged")} bộ ($setsStr) → +${res.optInt("kim")} KNB qua Thư (${res.optInt("used")}/${res.optInt("daily")})", "success")
        } else {
            val errsArr = res.optJSONArray("errors")
            val errStr = if (errsArr != null && errsArr.length() > 0) {
                (0 until errsArr.length()).joinToString("; ") { errsArr.optString(it) }
            } else {
                res.optString("reason").ifBlank { res.optString("error") }
            }
            if (errStr.isNotBlank()) {
                logMsg(accountId, "⚠️ [Thu Hồi Sứ] ${acc.charName.ifBlank { acc.username }}: chưa đổi được bộ ($errStr)", "warn")
            }
        }
        return res
    }

    suspend fun scanHkmpShards(): JSONObject {
        val snaps = collectHkmpShardSnapshots()
        val report = aggregateHkmpShards(snaps)
        hkmpShardReport = report
        emitState()
        return report
    }

    suspend fun unpackMainHkmpShards(): JSONObject {
        if (hkmpShardBusy || interAccountTransferBusy) {
            return JSONObject().put("ok", false).put("error", "Đang xử lý luân chuyển tài nguyên liên tài khoản, vui lòng chờ lượt hiện tại hoàn tất...")
        }
        hkmpShardBusy = true
        interAccountTransferBusy = true
        try {
            val allAccounts = store.listAccounts()
            val snaps = collectHkmpShardSnapshots()
            val mainAcc = allAccounts.firstOrNull { it.role == "MAIN" }
            val mainRt = mainAcc?.let { workers[it.id] }
            val mainCharName = (mainRt?.charName?.ifBlank { mainAcc.charName } ?: mainAcc?.charName ?: "").trim()
            val factionRouteMap = resolveHkmpFactionTargets(snaps)
            var claimed = 0
            var unpackedPacks = 0
            var unpackedShards = 0
            for (acc in allAccounts) {
                val rt = workers[acc.id] ?: continue
                if (!isVuotAiOnline(rt)) continue
                try {
                    for (round in 0 until 3) {
                        val r = sendVuotAiOp(acc.id, "claimMainHkmpMail", JSONObject().put("skipUnpack", true), 40_000L)
                        val got = r.optJSONObject("claim")?.optInt("claimed", 0) ?: 0
                        claimed += got
                        if (got < 20) break
                    }
                    if (acc.role == "MAIN") {
                        val ur = sendVuotAiOp(acc.id, "unpackHkmpShards", JSONObject().put("keepInTown", false), 30_000L)
                        unpackedPacks += ur.optInt("unpackedPacks", 0)
                        unpackedShards += ur.optInt("unpackedShards", 0)
                    } else {
                        val fresh = sendVuotAiOp(acc.id, "hkmpSnapshot", JSONObject(), 15_000L)
                        if (fresh.optBoolean("ok", false)) {
                            fresh.put("accountId", acc.id).put("role", acc.role)
                            val cls = classifyHkmpBagPacks(fresh, "BY_FACTION", mainAcc?.id ?: "", mainCharName, factionRouteMap)
                            val selfArr = cls.optJSONArray("toUnpackSelf") ?: JSONArray()
                            if (selfArr.length() > 0) {
                                val uids = JSONArray()
                                for (k in 0 until selfArr.length()) {
                                    val u = selfArr.optJSONObject(k)?.opt("uid")
                                    if (u != null && u != JSONObject.NULL) uids.put(u)
                                }
                                if (uids.length() > 0) {
                                    val ur = sendVuotAiOp(acc.id, "unpackHkmpShards", JSONObject().put("uids", uids).put("keepInTown", false), 30_000L)
                                    unpackedPacks += ur.optInt("unpackedPacks", 0)
                                    unpackedShards += ur.optInt("unpackedShards", 0)
                                }
                            }
                        }
                    }
                } finally {
                    try { sendVuotAiOp(acc.id, "releaseTownHold", JSONObject(), 10_000L) } catch (_: Throwable) {}
                }
                delay(2000L)
            }
            if (claimed > 0 || unpackedPacks > 0) {
                logMsg(null, "📂 [Mảnh HKMP] Đã nhận $claimed thư & mở $unpackedPacks gói (+$unpackedShards mảnh)", "success")
            }
            val report = scanHkmpShards()
            return JSONObject().apply {
                put("ok", true)
                put("claimed", claimed)
                put("unpackedPacks", unpackedPacks)
                put("unpackedShards", unpackedShards)
                put("report", report)
            }
        } finally {
            hkmpShardBusy = false
            interAccountTransferBusy = false
        }
    }

    suspend fun runHkmpShardTransfer(
        mode: String = "TO_MAIN",
        filterFaction: String = "",
        filterGrps: Set<Int> = emptySet(),
        filterLabel: String = ""
    ): JSONObject {
        if (hkmpShardBusy || interAccountTransferBusy) return JSONObject().put("ok", false).put("error", "Đang xử lý luân chuyển tài nguyên liên tài khoản, vui lòng chờ lượt hiện tại hoàn tất...")
        val transferMode = if (mode.equals("BY_FACTION", ignoreCase = true)) "BY_FACTION" else "TO_MAIN"
        val fFac = filterFaction.trim()
        val fGrps = filterGrps.filter { it > 0 }.toSet()
        val hasFilter = fFac.isNotEmpty() || fGrps.isNotEmpty()
        val allAccounts = store.listAccounts()
        val mainAcc = allAccounts.firstOrNull { it.role == "MAIN" }
        val mainRt = mainAcc?.let { workers[it.id] }
        var mainCharName = (mainRt?.charName?.ifBlank { mainAcc.charName } ?: mainAcc?.charName ?: "").trim()
        if (mainCharName.isEmpty()) {
            mainCharName = allAccounts.firstOrNull { it.role != "MAIN" && it.transferConfig.targetMainCharName.isNotBlank() }
                ?.transferConfig?.targetMainCharName?.trim() ?: ""
        }
        if (transferMode == "TO_MAIN" && mainCharName.isEmpty()) {
            return JSONObject().put("ok", false).put("error", "Chưa xác định được tên nhân vật acc Main")
        }
        val scopeLabel = when {
            hasFilter && filterLabel.isNotBlank() -> filterLabel.trim()
            hasFilter && fFac.isNotEmpty() -> fFac
            hasFilter -> "Bộ #${fGrps.joinToString(",")}"
            transferMode == "BY_FACTION" -> "theo phái"
            else -> "toàn bộ"
        }

        hkmpShardBusy = true
        interAccountTransferBusy = true
        try {
            when {
                hasFilter -> logMsg(null, "🎯 [Dồn HKMP] Bắt đầu quét & dồn $scopeLabel về $mainCharName (tối đa $MAX_HKMP_ITEMS_PER_MAIL món/thư)...", "info")
                transferMode == "BY_FACTION" -> logMsg(null, "🔀 [Dồn HKMP] Bắt đầu quét & luân chuyển mảnh HKMP theo phái (tối đa $MAX_HKMP_ITEMS_PER_MAIL món/thư)...", "info")
                else -> logMsg(null, "📦 [Dồn HKMP] Bắt đầu quét & dồn toàn bộ mảnh HKMP về $mainCharName (tối đa $MAX_HKMP_ITEMS_PER_MAIL món/thư)...", "info")
            }

            val snaps = collectHkmpShardSnapshots()
            val factionRouteMap = resolveHkmpFactionTargets(snaps)
            val onlineCount = snaps.count { it.optBoolean("online", false) }
            val combinedTotals = HashMap<String, Pair<Int, Int>>()
            val targetHaveByChar = HashMap<String, HashMap<String, Int>>()
            for (s in snaps) {
                if (!s.optBoolean("online", false)) continue
                val cName = s.optString("charName", "").trim()
                val haveMap = if (cName.isNotEmpty()) targetHaveByChar.getOrPut(cName) { HashMap() } else null
                for (arrKey in listOf("shards", "packed")) {
                    val arr = s.optJSONArray(arrKey) ?: continue
                    for (i in 0 until arr.length()) {
                        val it = arr.optJSONObject(i) ?: continue
                        val nm = it.optString("name", "").trim()
                        val cnt = it.optInt("count", 0).coerceAtLeast(0)
                        val cost = it.optInt("cost", 0).coerceAtLeast(0)
                        if (nm.isEmpty() || cnt <= 0) continue
                        val prev = combinedTotals[nm]
                        combinedTotals[nm] = (prev?.first ?: 0) + cnt to maxOf(prev?.second ?: 0, cost)
                        if (haveMap != null) haveMap[nm] = (haveMap[nm] ?: 0) + cnt
                    }
                }
            }

            fun pickTarget(senderId: String, senderRole: String, itemFaction: String): Pair<String, String>? {
                if (transferMode == "BY_FACTION") {
                    val fk = normNoAccent(itemFaction).trim()
                    val t = if (fk.isNotEmpty()) factionRouteMap[fk] else null
                    if (t != null) {
                        val tid = t.optString("targetAccountId")
                        val tName = t.optString("targetName")
                        if (tid == senderId) return null
                        if (tName.isNotEmpty()) return tid to tName
                    }
                }
                if (mainAcc != null && senderId == mainAcc.id) return null
                if (senderRole == "MAIN") return null
                if (mainCharName.isEmpty()) return null
                return (mainAcc?.id ?: "") to mainCharName
            }

            // Scan summary for matching outgoing items
            var matchLooseShards = 0
            val matchLooseKindsSet = HashSet<String>()
            var matchReadyPacks = 0
            var matchReadyShards = 0
            var matchAccCount = 0
            for (s in snaps) {
                if (!s.optBoolean("online", false)) continue
                val sId = s.optString("accountId", "")
                val sRole = s.optString("role", "CLONE")
                var hasMatch = false
                val rawArr = s.optJSONArray("shards") ?: JSONArray()
                for (i in 0 until rawArr.length()) {
                    val it = rawArr.optJSONObject(i) ?: continue
                    if (!matchesHkmpFilter(it, fFac, fGrps)) continue
                    if (pickTarget(sId, sRole, it.optString("faction", "")) == null) continue
                    val cnt = it.optInt("count", 0).coerceAtLeast(0)
                    if (cnt > 0) {
                        matchLooseShards += cnt
                        matchLooseKindsSet.add(it.optString("name", ""))
                        hasMatch = true
                    }
                }
                val packArr = s.optJSONArray("packed") ?: JSONArray()
                for (i in 0 until packArr.length()) {
                    val p = packArr.optJSONObject(i) ?: continue
                    if (!matchesHkmpFilter(p, fFac, fGrps)) continue
                    if (pickTarget(sId, sRole, p.optString("faction", "")) == null) continue
                    val cnt = p.optInt("count", 0).coerceAtLeast(0)
                    if (cnt > 0) {
                        matchReadyPacks++
                        matchReadyShards += cnt
                        hasMatch = true
                    }
                }
                if (hasMatch) matchAccCount++
            }
            logMsg(null, "🔍 [Dồn HKMP] Quét $onlineCount/${snaps.size} acc online: tìm thấy $matchLooseShards mảnh rời (${matchLooseKindsSet.size} loại) + $matchReadyPacks gói sẵn ($matchReadyShards mảnh) trên $matchAccCount acc phụ.", "info")

            if (matchLooseShards == 0 && matchReadyPacks == 0) {
                val report = scanHkmpShards()
                logMsg(null, "ℹ️ [Dồn HKMP] Không có mảnh HKMP ($scopeLabel) nào cần gửi trên các acc online.", "info")
                return JSONObject().apply {
                    put("ok", true)
                    put("mode", transferMode)
                    put("scopeLabel", scopeLabel)
                    put("targetMain", mainCharName)
                    put("sentPacks", 0)
                    put("sentShards", 0)
                    put("sentMails", 0)
                    put("unpackedPacks", 0)
                    put("unpackedShards", 0)
                    put("skipped", JSONArray())
                    put("report", report)
                }
            }

            var sentPacks = 0
            var sentShards = 0
            var sentMails = 0
            var unpackedPacks = 0
            var unpackedShards = 0
            val skipped = JSONArray()
            val recipientIds = LinkedHashSet<String>()
            val cappedTargets = HashSet<String>()
            val cappedSenders = HashSet<String>()

            suspend fun unpackToFreeBag(accId: String, username: String, uids: JSONArray, keepInTown: Boolean, targetName: String, reasonStr: String) {
                if (uids.length() == 0) return
                val ur = sendVuotAiOp(accId, "unpackHkmpShards", JSONObject().apply {
                    put("uids", uids)
                    put("keepInTown", keepInTown)
                }, 30_000L)
                val up = ur.optInt("unpackedPacks", 0)
                val us = ur.optInt("unpackedShards", 0)
                unpackedPacks += up
                unpackedShards += us
                if (up > 0) {
                    logMsg(accId, "🔓 [Dồn HKMP] $username → $targetName: đạt giới hạn server ($reasonStr) → tự mở lại $up gói (+$us mảnh) để giải phóng rương, hôm sau gửi tiếp!", "warn")
                }
            }

            fun scoreListTop(items: List<JSONObject>, toName: String): Double {
                var best = 0.0
                val thMap = targetHaveByChar[toName] ?: emptyMap()
                for (it in items) {
                    val nm = it.optString("name", "").trim()
                    val info = combinedTotals[nm]
                    val sc = scoreHkmpShardPriority(it.optInt("count", 0), maxOf(it.optInt("cost", 0), info?.second ?: 0), thMap[nm] ?: 0, info?.first ?: 0)
                    if (sc > best) best = sc
                }
                return best
            }

            fun scoreOutgoingSnap(s: JSONObject): Double {
                if (!s.optBoolean("online", false)) return -1.0
                val sId = s.optString("accountId", "")
                val sRole = s.optString("role", "CLONE")
                var best = 0.0
                for (arrKey in listOf("shards", "packed")) {
                    val arr = s.optJSONArray(arrKey) ?: continue
                    for (i in 0 until arr.length()) {
                        val it = arr.optJSONObject(i) ?: continue
                        if (!matchesHkmpFilter(it, fFac, fGrps)) continue
                        val t = pickTarget(sId, sRole, it.optString("faction", "")) ?: continue
                        val sc = scoreListTop(listOf(it), t.second)
                        if (sc > best) best = sc
                    }
                }
                return best
            }
            val orderedSnaps = snaps.sortedByDescending { scoreOutgoingSnap(it) }

            for (snap in orderedSnaps) {
                if (!snap.optBoolean("online", false)) continue
                val accId = snap.optString("accountId")
                val username = snap.optString("username")
                val role = snap.optString("role", "CLONE")
                val rawArr = snap.optJSONArray("shards") ?: JSONArray()
                val packArr = snap.optJSONArray("packed") ?: JSONArray()
                if (rawArr.length() == 0 && packArr.length() == 0) continue

                val cls = classifyHkmpBagPacks(snap, transferMode, mainAcc?.id ?: "", mainCharName, factionRouteMap, if (hasFilter) fFac else "", if (hasFilter) fGrps else emptySet())
                val toUnpackSelf = cls.optJSONArray("toUnpackSelf") ?: JSONArray()
                val toSendDirect = cls.optJSONArray("toSendDirect") ?: JSONArray()
                val toUnlockRepack = cls.optJSONArray("toUnlockRepack") ?: JSONArray()
                val blockedLocked = cls.optJSONArray("blockedLocked") ?: JSONArray()

                for (bi in 0 until blockedLocked.length()) {
                    val b = blockedLocked.optJSONObject(bi) ?: continue
                    val rsn = b.optString("reason", "refused")
                    skipped.put(JSONObject().put("username", username).put("reason", "locked_pack:$rsn"))
                    logMsg(accId, "⚠️ [Dồn HKMP] $username: gói khóa ${b.optJSONObject("item")?.optString("name")} không thể mở để gói lại ($rsn)", "warn")
                }

                class TargetBucket(val targetAccId: String, val toName: String) {
                    val readyPacked = mutableListOf<JSONObject>()
                    val rawShards = mutableListOf<JSONObject>()
                }
                val allTargetsMap = LinkedHashMap<String, TargetBucket>()
                fun ensureBucket(tId: String, tName: String): TargetBucket {
                    return allTargetsMap.getOrPut(tName) { TargetBucket(tId, tName) }
                }
                for (i in 0 until toSendDirect.length()) {
                    val entry = toSendDirect.optJSONObject(i) ?: continue
                    val t = entry.optJSONObject("target") ?: continue
                    val it = entry.optJSONObject("item") ?: continue
                    val tName = t.optString("charName", "")
                    if (tName.isEmpty()) continue
                    ensureBucket(t.optString("accountId", ""), tName).readyPacked.add(it)
                }
                var skippedSmallLoose = 0
                for (i in 0 until rawArr.length()) {
                    val it = rawArr.optJSONObject(i) ?: continue
                    if (!matchesHkmpFilter(it, fFac, fGrps)) continue
                    val target = pickTarget(accId, role, it.optString("faction", "")) ?: continue
                    if (!hasFilter) {
                        val nm = it.optString("name", "").trim()
                        val cnt = it.optInt("count", 0).coerceAtLeast(0)
                        val info = combinedTotals[nm]
                        val cost = maxOf(it.optInt("cost", 0), info?.second ?: 0)
                        val canCraftNow = cost > 0 && (info?.first ?: cnt) >= cost
                        if (!canCraftNow && cnt < 5) {
                            skippedSmallLoose++
                            continue
                        }
                    }
                    ensureBucket(target.first, target.second).rawShards.add(it)
                }
                if (skippedSmallLoose > 0) {
                    logMsg(accId, "💡 [Dồn HKMP] $username: giữ lại $skippedSmallLoose loại mảnh rời (<5 mảnh, chưa đủ ghép) để tiết kiệm phí gửi gói.", "info")
                }
                if (toUnpackSelf.length() == 0 && toUnlockRepack.length() == 0 && allTargetsMap.isEmpty()) continue

                val rt = workers[accId] ?: continue
                if (!isVuotAiOnline(rt)) continue
                if (rt.status == "TRANSFERRING") {
                    skipped.put(JSONObject().put("username", username).put("reason", "busy_transfer"))
                    continue
                }

                var accSentMails = 0
                var accSentPacks = 0
                var accSentShards = 0
                var freedByUnpack = 0
                val sentTargets = LinkedHashSet<String>()
                val sentItemCounts = LinkedHashMap<String, Int>()
                fun recordSent(nm: String, cnt: Int) {
                    val clean = nm.trim()
                    if (clean.isEmpty() || cnt <= 0) return
                    sentItemCounts[clean] = (sentItemCounts[clean] ?: 0) + cnt
                }

                try {
                    val preUnpackUids = JSONArray()
                    for (i in 0 until toUnpackSelf.length()) {
                        val u = toUnpackSelf.optJSONObject(i)?.opt("uid")
                        if (u != null && u != JSONObject.NULL) preUnpackUids.put(u)
                    }
                    for (i in 0 until toUnlockRepack.length()) {
                        val u = toUnlockRepack.optJSONObject(i)?.optJSONObject("item")?.opt("uid")
                        if (u != null && u != JSONObject.NULL) preUnpackUids.put(u)
                    }
                    val willSendAfterPre = allTargetsMap.isNotEmpty() || toUnlockRepack.length() > 0
                    if (preUnpackUids.length() > 0) {
                        val ur = sendVuotAiOp(accId, "unpackHkmpShards", JSONObject().apply {
                            put("uids", preUnpackUids)
                            put("keepInTown", willSendAfterPre)
                        }, 30_000L)
                        val openedArr = ur.optJSONArray("items") ?: JSONArray()
                        val openedUidSet = HashSet<String>()
                        for (k in 0 until openedArr.length()) {
                            val uStr = openedArr.optJSONObject(k)?.opt("uid")?.toString().orEmpty()
                            if (uStr.isNotEmpty()) openedUidSet.add(uStr)
                        }
                        freedByUnpack = openedArr.length()
                        for (i in 0 until toUnpackSelf.length()) {
                            val p = toUnpackSelf.optJSONObject(i) ?: continue
                            if (openedUidSet.contains(p.opt("uid")?.toString().orEmpty())) {
                                unpackedPacks++
                                unpackedShards += p.optInt("count", 0).coerceAtLeast(0)
                            }
                        }
                        for (i in 0 until toUnlockRepack.length()) {
                            val entry = toUnlockRepack.optJSONObject(i) ?: continue
                            val t = entry.optJSONObject("target") ?: continue
                            val it = entry.optJSONObject("item") ?: continue
                            if (!openedUidSet.contains(it.opt("uid")?.toString().orEmpty())) continue
                            val tName = t.optString("charName", "")
                            if (tName.isEmpty()) continue
                            ensureBucket(t.optString("accountId", ""), tName).rawShards.add(JSONObject().apply {
                                put("name", it.optString("name", ""))
                                put("count", it.optInt("count", 0).coerceAtLeast(0))
                                put("cost", it.optInt("cost", 0).coerceAtLeast(0))
                                put("faction", it.optString("faction", ""))
                                put("grp", it.optInt("grp", 0).coerceAtLeast(0))
                            })
                        }
                        if (toUnlockRepack.length() > 0 && freedByUnpack > 0) {
                            logMsg(accId, "🔓 [Dồn HKMP] $username: đã mở ${toUnlockRepack.length()} gói khóa để gói lại gửi đi (hết khóa)", "info")
                        }
                    }

                    var curFreeSlots = snap.optInt("freeSlots", 0).coerceAtLeast(0) + freedByUnpack
                    val packRefused = snap.optString("packRefused", "")
                    val orderedTargets = allTargetsMap.values.map { b ->
                        val thMap = targetHaveByChar[b.toName] ?: emptyMap()
                        Triple(
                            b,
                            sortHkmpItemsByPriority(b.readyPacked, combinedTotals, thMap),
                            sortHkmpItemsByPriority(mergeHkmpShardsByName(b.rawShards), combinedTotals, thMap)
                        )
                    }.sortedByDescending { (b, ready, raw) ->
                        scoreListTop(ready + raw, b.toName)
                    }

                    for ((ti, triple) in orderedTargets.withIndex()) {
                        val (bucket, readyPacked, rawShards) = triple
                        val toName = bucket.toName
                        val targetAccId = bucket.targetAccId
                        val tKey = normNoAccent(toName).lowercase().trim()
                        val isLastTarget = ti == orderedTargets.lastIndex
                        if (cappedTargets.contains(tKey) || cappedSenders.contains(accId)) {
                            val allUids = JSONArray()
                            for (it in readyPacked) {
                                val u = it.opt("uid")
                                if (u != null && u != JSONObject.NULL) allUids.put(u)
                            }
                            if (allUids.length() > 0) {
                                unpackToFreeBag(accId, username, allUids, !isLastTarget, toName, "server_limit")
                                curFreeSlots += allUids.length()
                            }
                            continue
                        }

                        val plan = planHkmpConsolidatedWaves(
                            readyPacked = readyPacked,
                            shards = rawShards,
                            freeSlots = curFreeSlots,
                            reserveSlots = 2,
                            maxItemsPerMail = MAX_HKMP_ITEMS_PER_MAIL,
                            packRefused = packRefused.isNotEmpty()
                        )
                        val packedUsed = plan.waves.sumOf { it.existing.size }
                        val leftoverReady = if (packedUsed < readyPacked.size) readyPacked.subList(packedUsed, readyPacked.size) else emptyList()

                        if (plan.blockedReason == "pack_refused") {
                            skipped.put(JSONObject().put("username", username).put("reason", packRefused))
                            logMsg(accId, "⚠️ [Dồn HKMP] $username bị server từ chối đóng gói: $packRefused", "warn")
                        } else if (plan.blockedReason == "bag_full") {
                            skipped.put(JSONObject().put("username", username).put("reason", "bag_full"))
                            logMsg(accId, "⚠️ [Dồn HKMP] $username hành trang đầy, không thể đóng gói thêm", "warn")
                        }

                        var targetAborted = false
                        for ((wi, wave) in plan.waves.withIndex()) {
                            val isFinalAction = isLastTarget && wi == plan.waves.lastIndex
                            val newUids = mutableListOf<Long>()
                            val newPackedList = mutableListOf<JSONObject>()
                            if (wave.pack.isNotEmpty()) {
                                val batchArr = JSONArray()
                                for (it in wave.pack) batchArr.put(it)
                                val packRes = sendVuotAiOp(accId, "packHkmpShards", JSONObject().apply {
                                    put("items", batchArr)
                                    put("keepInTown", true)
                                }, 30_000L)
                                val rawUids = packRes.optJSONArray("uids") ?: JSONArray()
                                for (ui in 0 until rawUids.length()) {
                                    val n = rawUids.optString(ui, "").toLongOrNull() ?: rawUids.optLong(ui, 0L)
                                    if (n > 0L) newUids.add(n)
                                }
                                val pArr = packRes.optJSONArray("packed") ?: JSONArray()
                                for (k in 0 until pArr.length()) {
                                    pArr.optJSONObject(k)?.let { newPackedList.add(it) }
                                }
                                val pErr = packRes.optString("error", "")
                                if (pErr.isNotEmpty()) {
                                    logMsg(accId, "⚠️ [Dồn HKMP] $username: dừng đóng gói ($pErr)", "warn")
                                    skipped.put(JSONObject().put("username", username).put("reason", pErr))
                                    targetAborted = true
                                }
                            }

                            val existingUids = wave.existing.mapNotNull {
                                val n = it.optString("uid", "").toLongOrNull() ?: it.optLong("uid", 0L)
                                if (n > 0L) n else null
                            }
                            val combinedUids = (existingUids + newUids).take(MAX_HKMP_ITEMS_PER_MAIL)
                            if (combinedUids.isNotEmpty()) {
                                val sendUidsJson = JSONArray()
                                combinedUids.forEach { sendUidsJson.put(it) }
                                val mailRes = sendVuotAiOp(accId, "sendHorseMail", JSONObject().apply {
                                    put("toName", toName)
                                    put("itemUids", sendUidsJson)
                                    put("gold", 0)
                                    put("knb", 0)
                                    put("note", "gui manh hkmp")
                                    put("keepInTown", !(isFinalAction && !targetAborted))
                                }, 30_000L)
                                if (mailRes.optBoolean("ok", false)) {
                                    sentMails++
                                    accSentMails++
                                    accSentPacks += combinedUids.size
                                    var waveShards = 0
                                    for (x in wave.existing) {
                                        val c = x.optInt("count", 0).coerceAtLeast(0)
                                        waveShards += c
                                        recordSent(x.optString("name", ""), c)
                                    }
                                    for (x in newPackedList) {
                                        val c = x.optInt("count", 0).coerceAtLeast(0)
                                        waveShards += c
                                        recordSent(x.optString("name", ""), c)
                                    }
                                    accSentShards += waveShards
                                    curFreeSlots += existingUids.size
                                    sentTargets.add(toName)
                                    if (targetAccId.isNotEmpty()) recipientIds.add(targetAccId)
                                } else {
                                    val errStr = mailRes.optString("error").ifBlank { mailRes.optString("reason", "send_failed") }
                                    logMsg(accId, "⚠️ [Dồn HKMP] $username → $toName: gửi thư thất bại ($errStr)", "warn")
                                    skipped.put(JSONObject().put("username", username).put("reason", errStr))
                                    if (isServerMailLimitError(errStr)) {
                                        cappedTargets.add(tKey)
                                        if (isSenderMailLimitError(errStr)) cappedSenders.add(accId)
                                        val unsentUids = JSONArray()
                                        combinedUids.forEach { unsentUids.put(it) }
                                        for (remIdx in wi + 1 until plan.waves.size) {
                                            for (x in plan.waves[remIdx].existing) {
                                                val u = x.opt("uid")
                                                if (u != null && u != JSONObject.NULL) unsentUids.put(u)
                                            }
                                        }
                                        for (x in leftoverReady) {
                                            val u = x.opt("uid")
                                            if (u != null && u != JSONObject.NULL) unsentUids.put(u)
                                        }
                                        unpackToFreeBag(accId, username, unsentUids, !isLastTarget, toName, errStr)
                                        curFreeSlots += unsentUids.length()
                                    }
                                    break
                                }
                            }
                            if (targetAborted) break
                            if (!isFinalAction) delay(1800L)
                        }
                    }
                } finally {
                    try { sendVuotAiOp(accId, "releaseTownHold", JSONObject(), 10_000L) } catch (_: Throwable) {}
                }

                if (accSentPacks > 0) {
                    sentPacks += accSentPacks
                    sentShards += accSentShards
                    val destStr = if (sentTargets.isNotEmpty()) sentTargets.joinToString(", ") else mainCharName
                    val sortedDetails = sentItemCounts.entries.sortedByDescending { it.value }
                    val detailParts = sortedDetails.take(6).map { "${it.key}×${it.value}" }
                    val moreSuffix = if (sortedDetails.size > 6) ", +${sortedDetails.size - 6} loại khác" else ""
                    val detailStr = if (detailParts.isNotEmpty()) ": ${detailParts.joinToString(", ")}$moreSuffix" else ""
                    logMsg(accId, "👑 [Dồn HKMP] $username → $destStr: gửi $accSentMails thư · $accSentPacks gói ($accSentShards mảnh$detailStr)", "success")
                }
                delay(2500L)
            }

            if (recipientIds.isNotEmpty()) {
                if (sentMails > 0) delay(3000L)
                for (recId in recipientIds) {
                    val recAcc = allAccounts.firstOrNull { it.id == recId } ?: continue
                    val recRt = workers[recId] ?: continue
                    if (!isVuotAiOnline(recRt)) continue
                    var recClaimed = 0
                    var recUnpackedPacks = 0
                    var recUnpackedShards = 0
                    try {
                        for (round in 0 until 3) {
                            val r = sendVuotAiOp(recId, "claimMainHkmpMail", JSONObject().put("skipUnpack", true), 40_000L)
                            val got = r.optJSONObject("claim")?.optInt("claimed", 0) ?: 0
                            recClaimed += got
                            if (got < 20) break
                        }
                        val recSnap = sendVuotAiOp(recId, "hkmpSnapshot", JSONObject(), 15_000L)
                        if (recSnap.optBoolean("ok", false)) {
                            recSnap.put("accountId", recId).put("role", recAcc.role)
                            val rCls = classifyHkmpBagPacks(recSnap, transferMode, mainAcc?.id ?: "", mainCharName, factionRouteMap)
                            val selfArr = rCls.optJSONArray("toUnpackSelf") ?: JSONArray()
                            if (selfArr.length() > 0) {
                                val uids = JSONArray()
                                for (k in 0 until selfArr.length()) {
                                    val u = selfArr.optJSONObject(k)?.opt("uid")
                                    if (u != null && u != JSONObject.NULL) uids.put(u)
                                }
                                if (uids.length() > 0) {
                                    val ur = sendVuotAiOp(recId, "unpackHkmpShards", JSONObject().put("uids", uids).put("keepInTown", false), 30_000L)
                                    recUnpackedPacks = ur.optInt("unpackedPacks", 0)
                                    recUnpackedShards = ur.optInt("unpackedShards", 0)
                                    unpackedPacks += recUnpackedPacks
                                    unpackedShards += recUnpackedShards
                                }
                            }
                        }
                    } finally {
                        try { sendVuotAiOp(recId, "releaseTownHold", JSONObject(), 10_000L) } catch (_: Throwable) {}
                    }
                    val recName = recRt.charName.ifBlank { recAcc.charName.ifBlank { recAcc.username } }
                    logMsg(recId, "📬 [Dồn HKMP] $recName: đã nhận $recClaimed thư & mở $recUnpackedPacks gói (+$recUnpackedShards mảnh vào kho)", if (recClaimed > 0 || recUnpackedPacks > 0) "success" else "info")
                    delay(2000L)
                }
            }

            logMsg(null, "✅ [Dồn HKMP] Hoàn tất $scopeLabel: $sentMails thư · $sentPacks gói ($sentShards mảnh gửi) · mở $unpackedPacks gói (+$unpackedShards mảnh).", if (sentPacks > 0 || unpackedPacks > 0) "success" else "info")

            val report = scanHkmpShards()
            return JSONObject().apply {
                put("ok", true)
                put("mode", transferMode)
                put("scopeLabel", scopeLabel)
                put("targetMain", mainCharName)
                put("sentPacks", sentPacks)
                put("sentShards", sentShards)
                put("sentMails", sentMails)
                put("unpackedPacks", unpackedPacks)
                put("unpackedShards", unpackedShards)
                put("skipped", skipped)
                put("report", report)
            }
        } finally {
            hkmpShardBusy = false
            interAccountTransferBusy = false
        }
    }

    private suspend fun runSchedulerStep() {
        val vnClock = getVnClock()
        checkVnMidnightRollover(vnClock.vnDate)
        val settings = store.getSettings()
        maybeRunGoldRebalance(settings)
        maybeRunGoldSetShare(settings, manual = false)
        maybeRunHorseShare(settings, manual = false)
        val nowMkt = System.currentTimeMillis()
        if (nowMkt - lastMarketSellAt >= 22_000L) {
            lastMarketSellAt = nowMkt
            scope.launch { runMarketShardSellScan(orderId = null, manual = false) }
        }
        val topo = getEffectiveTopology()
        val accounts = topo.accounts
        val proxyGroups = topo.proxyGroups
        val bossWin = if (settings.bossHkSchedulerEnabled) {
            getBossHkWindow(prepMinutes = settings.bossHkPrepMinutes, durationMinutes = BOSS_HK_DURATION_MIN)
        } else {
            BossHkWindow(active = false, phase = "IDLE")
        }

        if (!bossWin.active && completedBossSlotId.isNotEmpty()) {
            completedBossSlotId = ""
        }

        val useBossWindow = bossWin.active && completedBossSlotId != bossWin.slotId
        if (!useBossWindow) {
            maybeTriggerVuotAiSchedule(vnClock)
        }

        // Branch 1: Boss Hoàng Kim Preemption (30m relay, Auto Party Farm, Methods A & B)
        if (useBossWindow) {
            if (bossTimedOutSlotId != bossWin.slotId) {
                bossTimedOutSlotId = bossWin.slotId
                bossTimedOutIds.clear()
            }
            var pausedIds = getPausedIdsSet()
            val manualPausedNow = getManualPausedIdsSet()
            var activeNonPaused = getRunningAccountsList().filter { !pausedIds.contains(it.id) }
            val timedOutCopy = synchronized(bossTimedOutIds) { bossTimedOutIds.toSet() }
            var wavePlan = selectBossHkWavePlan(accounts, activeNonPaused, pausedIds, proxyGroups, settings, bossWin, vnClock.vnDate, timedOutCopy, manualPausedNow)

            if (wavePlan.totalEnabled > 0 && wavePlan.pendingCount == 0) {
                completedBossSlotId = bossWin.slotId
                logMsg(null, "🏆 Hoàn thành Boss HK ${bossWin.label} cho 100% tài khoản (${wavePlan.doneCount}/${wavePlan.totalEnabled}) sớm → chuyển ngay sang quét nhật ký & chạy lại!")
            } else {
                if (lastBossSlotId != bossWin.slotId || lastBossMode != wavePlan.effectiveMode) {
                    lastBossSlotId = bossWin.slotId
                    lastBossMode = wavePlan.effectiveMode
                    val modeDesc = if (wavePlan.effectiveMode == "ALL_GROUPS_BURST") "Phương án B: Bung đa Proxy" else "Phương án A: Tiếp sức từng đợt"
                    logMsg(null, "👹 Khung giờ Boss Hoàng Kim ${bossWin.label} (30p · Luyện công tổ đội · $modeDesc) — ${wavePlan.doneCount}/${wavePlan.totalEnabled} acc đã xong")
                }

                val maxFightMin = settings.bossHkMaxFightMinutes.coerceAtLeast(0)
                val maxFightMs = maxFightMin * 60_000L
                val stopIds = wavePlan.toStop.map { it.id }.toSet()
                val hasOfflineWaiting = wavePlan.pendingQueueIds.isNotEmpty()

                for (acc in activeNonPaused) {
                    val rt = runtimeFor(acc.id)
                    if (rt.bossSlotTrackedId != bossWin.slotId) {
                        rt.bossSlotTrackedId = bossWin.slotId
                        rt.bossSlotStartedAt = 0L
                    }
                    if (bossWin.phase == "FIGHT" && rt.status == "RUNNING" && rt.bossSlotStartedAt == 0L) {
                        rt.bossSlotStartedAt = System.currentTimeMillis()
                    }
                    if (rt.finishingOut || rt.status != "RUNNING") continue

                    val clearedDb = hasClearedBossSlot(acc, rt, bossWin, vnClock.vnDate)
                    if (clearedDb) {
                        store.markAccountBossSlotDone(acc.id, bossWin.slotId, vnClock.vnDate)
                        recordBossKillDuration(bossWin.slotId, rt, vnClock.vnDate)
                    }
                    val timedOutFight = maxFightMin > 0 && hasOfflineWaiting && bossWin.phase == "FIGHT" && wavePlan.pendingCount > 0 &&
                        rt.bossSlotStartedAt > 0L && (System.currentTimeMillis() - rt.bossSlotStartedAt) >= maxFightMs
                    if (timedOutFight) {
                        bossTimedOutIds.add(acc.id)
                    }
                    if ((clearedDb || timedOutFight || stopIds.contains(acc.id)) && hasOfflineWaiting) {
                        // Trong 30p Boss HK: xong Boss là out ngay nhường slot (kể cả Giữ chạy & MAIN), KHÔNG gửi Thư làm trễ slot
                        rt.finishingOut = true
                        stopAccount(acc.id, gracefulLogout = true, allowUyThac = false)
                        val msg = if (timedOutFight && !clearedDb) {
                            "⏱ [${acc.username}] Đánh Boss HK ${bossWin.label} quá ${maxFightMin}p → tạm đẩy cuối hàng chờ nhường slot!"
                        } else {
                            "👹 [${acc.username}] Đã hạ Boss HK ${bossWin.label} → out ngay nhường slot (${wavePlan.doneCount}/${wavePlan.totalEnabled})!"
                        }
                        logMsg(acc.id, msg)
                    }
                }

                pausedIds = getPausedIdsSet()
                activeNonPaused = getRunningAccountsList().filter { !pausedIds.contains(it.id) }
                val timedOutNext = synchronized(bossTimedOutIds) { bossTimedOutIds.toSet() }
                wavePlan = selectBossHkWavePlan(store.listAccounts(), activeNonPaused, pausedIds, proxyGroups, settings, bossWin, vnClock.vnDate, timedOutNext, getManualPausedIdsSet())
                for (acc in wavePlan.toStart) {
                    try {
                        startAccount(acc.id, maxTabsOverride = wavePlan.globalBossCap)
                    } catch (_: Exception) {}
                }
                return
            }
        }

        // Branch 2: Normal Hours (outside Boss HK window or 100% completed early)
        for (slotMin in BOSS_HK_SLOTS_MIN) {
            if (vnClock.curMin >= slotMin + BOSS_HK_DURATION_MIN) {
                val pastSlotId = "${vnClock.vnDate}_$slotMin"
                if (recordedMissSlotIds.add(pastSlotId)) {
                    recordMissedBossSlots(pastSlotId, vnClock, accounts, proxyGroups)
                }
            }
        }

        val justExitedBoss = lastBossSlotId.isNotEmpty()
        if (justExitedBoss) {
            lastBossSlotId = ""
            lastBossMode = ""
            bossTimedOutIds.clear()
            bossTimedOutSlotId = ""
            logMsg(null, "✅ Kết thúc khung giờ Boss HK → quét lại nhật ký ngày, mở lại acc Giữ chạy & các acc chưa xong việc ngày")
            if (settings.schedulerMode == "DYNAMIC_QUEUE" || (settings.schedulerMode == "FIXED_SHIFT" && settings.smartScale8to16)) {
                val pausedNow = getPausedIdsSet()
                for (acc in store.listAccounts()) {
                    if (pausedNow.contains(acc.id)) continue
                    val rt = workers[acc.id] ?: continue
                    if (rt.status !in listOf("STARTING", "LOGGING_IN", "RUNNING") || rt.finishingOut) continue
                    val isDoneToday = acc.dailyProgress.farmDoneDate == vnClock.vnDate && (!accountWantsTower(acc) || acc.dailyProgress.towerDoneDate == vnClock.vnDate)
                    val keepPinned = acc.keepRunningAfterDaily || (acc.role == "MAIN" && !settings.mainYieldSlotWhenDone)
                    if (isDoneToday && !keepPinned) {
                        rt.finishingOut = true
                        if (rt.status == "RUNNING" && acc.transferConfig.enabled && rt.startedAt != null && (System.currentTimeMillis() - rt.startedAt!!) >= 30_000L) {
                            runTransferForAccount(acc.id)
                        }
                        stopAccount(acc.id, gracefulLogout = true)
                        logMsg(acc.id, "🔄 [Hậu Boss] [${acc.username}] Đã xong HĐ ngày (không Giữ chạy) → nhường slot / co tab tiết kiệm RAM")
                    }
                }
            }
        }

        if (settings.schedulerMode == "FIXED_SHIFT") {
            if (settings.smartScale8to16) {
                val pausedScale = getPausedIdsSet()
                for (acc in accounts) {
                    if (pausedScale.contains(acc.id)) continue
                    val rt = workers[acc.id] ?: continue
                    if (rt.status != "RUNNING" || rt.finishingOut) continue
                    if (acc.keepRunningAfterDaily || (acc.role == "MAIN" && !settings.mainYieldSlotWhenDone)) continue
                    val fullDoneToday = acc.dailyProgress.farmDoneDate == vnClock.vnDate && (!accountWantsTower(acc) || acc.dailyProgress.towerDoneDate == vnClock.vnDate)
                    if (fullDoneToday) {
                        rt.finishingOut = true
                        if (acc.transferConfig.enabled && rt.startedAt != null && (System.currentTimeMillis() - rt.startedAt!!) >= 30_000L) {
                            runTransferForAccount(acc.id)
                        }
                        stopAccount(acc.id, gracefulLogout = true)
                        logMsg(acc.id, "📉 [4 <-> 8] [${acc.username}] Đã xong việc ngày → tự thoát giảm RAM/CPU")
                    }
                }
            }
            if (settings.shiftRotationEnabled) {
                val shiftMs = settings.shiftDurationMinutes * 60_000L
                val plan = buildShiftPlan(accounts, proxyGroups, settings)
                for ((groupId, gp) in plan.entries) {
                    if (!gp.needsRotation || gp.shifts.size <= 1) continue
                    val st = shiftState[groupId] ?: continue
                    val timeUp = System.currentTimeMillis() - st.second >= shiftMs
                    val curBatch = gp.shifts[st.first % gp.shifts.size]
                    val clonesInBatch = curBatch.filter { it.role == "CLONE" }
                    val allDailyDone = settings.autoSwitchWhenDailyDone && clonesInBatch.isNotEmpty() && clonesInBatch.all { c ->
                        val rt = workers[c.id]
                        rt?.status == "RUNNING" && rt.telemetry.optString("daTauQuest", "").contains("(Xong)")
                    }
                    if (timeUp || allDailyDone) rotateProxyGroupShift(groupId)
                }
            }
            return
        }

        // DYNAMIC_QUEUE & KEEP_ALL_RUNNING
        val isKeepAllMode = settings.schedulerMode == "KEEP_ALL_RUNNING"
        val maxTabs = settings.maxConcurrentTabs
        if (maxTabs > 0) {
            val runningAll = getRunningAccountsList()
            if (runningAll.size > maxTabs) {
                var excess = runningAll.size - maxTabs
                val trimSorted = runningAll.sortedWith(
                    compareBy<AccountRecord>(
                        { if (it.keepRunningAfterDaily) 1 else 0 },
                        { if (it.dailyProgress.farmDoneDate == vnClock.vnDate) 0 else 1 }
                    )
                )
                for (acc in trimSorted) {
                    if (excess <= 0) break
                    val rt = runtimeFor(acc.id)
                    if (rt.status == "PAUSED_VISIBLE" || rt.finishingOut) continue
                    if (rt.status == "RUNNING" && acc.transferConfig.enabled && rt.startedAt != null && (System.currentTimeMillis() - rt.startedAt!!) >= 30_000L) {
                        rt.finishingOut = true
                        runTransferForAccount(acc.id)
                    }
                    stopAccount(acc.id, gracefulLogout = true)
                    excess--
                }
            }
        }

        val latestList = store.listAccounts()
        val pendingDailyCount = latestList.count { accountNeedsPhase1Daily(it, vnClock.vnDate) }
        val deferTower = false
        val nextPhaseTag = if (pendingDailyCount > 0) "DAILY" else "TOWER"
        if (lastPhaseBanner.isNotEmpty() && lastPhaseBanner != nextPhaseTag) {
            val phaseMsg = if (nextPhaseTag == "TOWER") {
                "🗼 Pha 1 (HĐ ngày) đã xong 100% → chạy cuốn chiếu & đánh giá tốc độ Leo Tháp!"
            } else {
                "📋 Pha 1: Đang chạy $pendingDailyCount tài khoản HĐ ngày (xong acc nào vào tiếp Pha 2 cuốn chiếu ngay)"
            }
            logMsg(null, phaseMsg, "success")
        }
        lastPhaseBanner = nextPhaseTag

        for (acc in latestList) {
            val rt = workers[acc.id] ?: continue
            if (rt.status != "RUNNING" || rt.finishingOut) continue

            if (rt.mailSweepOnly) {
                if (rt.startedAt != null && (System.currentTimeMillis() - rt.startedAt!!) >= 20_000L) {
                    rt.finishingOut = true
                    runTransferForAccount(acc.id)
                    pendingMainMailSweep = false
                    logMsg(acc.id, "📬 Nick Chính đã thu & chuyển xong Thư → tự đăng xuất nhường slot", "success")
                    stopAccount(acc.id, gracefulLogout = true)
                }
                continue
            }

            if (acc.role == "MAIN" && (isKeepAllMode || !settings.mainYieldSlotWhenDone)) continue
            if ((isKeepAllMode || acc.keepRunningAfterDaily) && acc.dailyProgress.farmDoneDate == vnClock.vnDate && (!accountWantsTower(acc) || acc.dailyProgress.towerDoneDate == vnClock.vnDate)) continue

            val evalRes = evaluateAccountFarmDone(acc, rt, settings, vnClock.vnDate, deferTower = deferTower)
            val dhbSettled = rt.dhbDoneSeenAt == 0L || (System.currentTimeMillis() - rt.dhbDoneSeenAt) >= 15_000L
            if (!evalRes.done && evalRes.phase1Done && acc.dailyProgress.farmDoneDate != vnClock.vnDate && dhbSettled) {
                rt.finishingOut = true
                try {
                    if (acc.transferConfig.enabled) runTransferForAccount(acc.id)
                    store.markAccountFarmDone(acc.id, vnClock.vnDate)
                    logMsg(acc.id, "✅ [${acc.username}] Xong Pha 1 & đã dồn Thư → chạy tiếp luôn Pha 2 Leo Tháp (cuốn chiếu)!", "success")
                } finally {
                    rt.finishingOut = false
                }
                continue
            }
            if (evalRes.done && dhbSettled) {
                when (evalRes.reason) {
                    "DAILY_COMPLETE_DEFER_TOWER" -> {
                        if (isKeepAllMode || acc.keepRunningAfterDaily) {
                            if (rt.keepAllDoneLoggedDate == vnClock.vnDate) continue
                            rt.keepAllDoneLoggedDate = vnClock.vnDate
                            rt.finishingOut = true
                            try {
                                if (acc.transferConfig.enabled) runTransferForAccount(acc.id)
                                store.markAccountFarmDone(acc.id, vnClock.vnDate)
                                val kMsg = if (isKeepAllMode) "DUY TRÌ CHẠY tất cả!" else "GIỮ CHẠY tiếp!"
                                logMsg(acc.id, "📌 [${acc.username}] Đã xong HĐ ngày & dồn Thư → $kMsg", "success")
                            } finally {
                                rt.finishingOut = false
                            }
                            continue
                        }
                        rt.finishingOut = true
                        if (acc.transferConfig.enabled) runTransferForAccount(acc.id)
                        store.markAccountFarmDone(acc.id, vnClock.vnDate)
                        logMsg(acc.id, "✅ [${acc.username}] Xong HĐ ngày → nhường slot cho $pendingDailyCount acc còn HĐ ngày (sẽ Leo Tháp ở Pha 2)!", "success")
                        stopAccount(acc.id, gracefulLogout = true)
                    }
                    "DEFER_TGD_12H" -> {
                        if (isKeepAllMode || acc.keepRunningAfterDaily) continue
                        rt.finishingOut = true
                        val nextNoon = nextNoonVnMs(System.currentTimeMillis())
                        store.updateAccountSmartTgd(
                            accId = acc.id,
                            smartTgdState = "WAIT_NOON",
                            smartTgdNote = rt.telemetry.optString("smartTgdNote", "").ifBlank { "Chờ mốc 12:00 mua Thẻ GD & đổi KNB" },
                            deferredUntilMs = nextNoon
                        )
                        logMsg(acc.id, "⏳ [${acc.username}] Đã xong việc buổi sáng → tạm nhường slot chờ mốc 12:00 mua Thẻ GD & đổi KNB!")
                        stopAccount(acc.id, gracefulLogout = true)
                    }
                    "DEFER_ONLY_TOWER" -> {
                        if (isKeepAllMode || acc.keepRunningAfterDaily) continue
                        rt.finishingOut = true
                        logMsg(acc.id, "⏸ [${acc.username}] Chỉ Leo Tháp → tạm nhường slot cho Pha 1 (HĐ ngày)!")
                        stopAccount(acc.id, gracefulLogout = true)
                    }
                    "TOWER_COMPLETE" -> {
                        store.markAccountTowerDone(acc.id, vnClock.vnDate)
                        if (isKeepAllMode || acc.keepRunningAfterDaily) {
                            if (rt.keepAllDoneLoggedDate == vnClock.vnDate) continue
                            rt.keepAllDoneLoggedDate = vnClock.vnDate
                            rt.finishingOut = true
                            try {
                                if (acc.transferConfig.enabled) runTransferForAccount(acc.id)
                                store.markAccountFarmDone(acc.id, vnClock.vnDate)
                                val kMsg = if (isKeepAllMode) "DUY TRÌ CHẠY tất cả!" else "GIỮ CHẠY tiếp!"
                                logMsg(acc.id, "🏆 [${acc.username}] Hoàn thành 1000 tầng Tháp → $kMsg", "success")
                            } finally {
                                rt.finishingOut = false
                            }
                            continue
                        }
                        rt.finishingOut = true
                        if (acc.transferConfig.enabled) runTransferForAccount(acc.id)
                        store.markAccountFarmDone(acc.id, vnClock.vnDate)
                        val fpmTxt = if (rt.towerLiveFpm >= 0.0) " (${rt.towerLiveFpm} tầng/p)" else ""
                        logMsg(acc.id, "🏆 [${acc.username}] Đạt 1000 tầng Tháp$fpmTxt → tự đăng xuất nhường slot!", "success")
                        stopAccount(acc.id, gracefulLogout = true)
                    }
                    else -> {
                        if (isKeepAllMode || acc.keepRunningAfterDaily) {
                            if (rt.keepAllDoneLoggedDate == vnClock.vnDate) continue
                            rt.keepAllDoneLoggedDate = vnClock.vnDate
                            rt.finishingOut = true
                            try {
                                if (acc.transferConfig.enabled) runTransferForAccount(acc.id)
                                store.markAccountFarmDone(acc.id, vnClock.vnDate)
                                val kMsg = if (isKeepAllMode) "DUY TRÌ CHẠY tất cả (không out)!" else "GIỮ CHẠY tiếp (không out)!"
                                logMsg(acc.id, "📌 [${acc.username}] Hoàn tất tất cả hoạt động ngày (${evalRes.reason}) & đã dồn Thư → $kMsg", "success")
                            } finally {
                                rt.finishingOut = false
                            }
                            continue
                        }
                        rt.finishingOut = true
                        if (acc.transferConfig.enabled) runTransferForAccount(acc.id)
                        store.markAccountFarmDone(acc.id, vnClock.vnDate)
                        logMsg(acc.id, "✅ [${acc.username}] Hoàn tất Farm Gọn (${evalRes.reason}) & đã dồn Thư → tự đăng xuất nhường slot!", "success")
                        stopAccount(acc.id, gracefulLogout = true)
                    }
                }
            }
        }

        if (!deferTower && !isKeepAllMode) {
            val pausedSwap = getPausedIdsSet()
            val runningSwap = getRunningAccountsList().filter { !pausedSwap.contains(it.id) }
            val swapPlan = selectTowerSpeedSwapPlan(
                accounts = store.listAccounts(),
                runningAccounts = runningSwap,
                runtimesById = workers,
                pausedIds = pausedSwap,
                proxyGroups = proxyGroups,
                settings = settings,
                vnDate = vnClock.vnDate,
                towerSlowCooldownUntil = towerSlowCooldownUntil
            )
            for (sw in swapPlan.swaps) {
                val rtSlow = workers[sw.stopAccount.id] ?: continue
                if (rtSlow.finishingOut) continue
                rtSlow.finishingOut = true
                towerSlowCooldownUntil[sw.stopAccount.id] = System.currentTimeMillis() + TOWER_SLOW_COOLDOWN_MS
                store.updateAccountTowerMetrics(
                    accId = sw.stopAccount.id,
                    speedFpm = sw.stopFpm,
                    speedDate = vnClock.vnDate,
                    floorToday = if (rtSlow.towerLatestFloor >= 0) rtSlow.towerLatestFloor else null
                )
                if (sw.stopAccount.transferConfig.enabled && rtSlow.startedAt != null && (System.currentTimeMillis() - rtSlow.startedAt!!) >= 30_000L) {
                    runTransferForAccount(sw.stopAccount.id)
                }
                stopAccount(sw.stopAccount.id, gracefulLogout = true)
                val targetDesc = if (sw.isProbe) "đo tốc độ mới" else "${sw.startFpm} tầng/p"
                logMsg(sw.stopAccount.id, "🐢 [${sw.stopAccount.username}] Leo Tháp chậm (${sw.stopFpm} tầng/p) → nhường slot cho [${sw.startAccount.username}] ($targetDesc)!")
            }
        }

                val pausedIdsNow = getPausedIdsSet()
        val runningIdsNow = getRunningAccountsList().filter { !pausedIdsNow.contains(it.id) }.map { it.id }.toSet()
        val topoNext = getEffectiveTopology()
        val mergedCooldowns = HashMap<String, Long>(ipCooldownUntil)
        for ((k, v) in slotRetryCooldownUntil) {
            val prev = mergedCooldowns[k] ?: 0L
            if (v > prev) mergedCooldowns[k] = v
        }
        val nextPlan = selectNextAccountsForDynamicQueue(
            accounts = topoNext.accounts,
            runningIds = runningIdsNow,
            pausedIds = pausedIdsNow,
            manualPausedIds = getManualPausedIdsSet(),
            proxyGroups = topoNext.proxyGroups,
            settings = settings,
            vnDate = vnClock.vnDate,
            pendingMainMailSweep = pendingMainMailSweep,
            towerSlowCooldownUntil = towerSlowCooldownUntil,
            ipCooldownUntil = mergedCooldowns
        )
        for (item in nextPlan.toStart) {
            if (item.mailSweepOnly) pendingMainMailSweep = false
            try {
                startAccount(item.account.id, mailSweepOnly = item.mailSweepOnly)
            } catch (_: Exception) {}
        }
    }

    fun applyCompactFarmPresetAll(): JSONObject {
        val updatedCount = store.applyAutoToAllAccounts(AutoConfig.compactFarmPreset().toJson())
        store.applyTransferCategoriesToAll(TransferConfig.DEFAULT_CATEGORIES)
        store.updateSettings(JSONObject().apply {
            put("schedulerMode", "DYNAMIC_QUEUE")
            put("mainYieldSlotWhenDone", true)
            put("bossHkSchedulerEnabled", true)
        })
        var pushed = 0
        for (acc in store.listAccounts()) {
            if (workers[acc.id]?.status == "RUNNING") {
                pushAutoConfigToRunning(acc.id, immediate = true)
                pushed++
            }
        }
        logMsg(null, "⚡ Đã áp dụng Preset Farm Gọn KNB cho $updatedCount acc ($pushed đang chạy) & bật Cuốn Chiếu + Boss HK", "success")
        emitState()
        return JSONObject().put("updatedCount", updatedCount).put("pushedRunningCount", pushed)
    }

    fun resetDailyQueue(accountId: String? = null): Int {
        val count = store.resetDailyProgress(accountId)
        if (accountId != null) towerSlowCooldownUntil.remove(accountId) else towerSlowCooldownUntil.clear()
        pendingMainMailSweep = false
        logMsg(null, "🔄 Đã đặt lại hàng chờ ngày hôm nay cho $count tài khoản")
        emitState()
        return count
    }

    fun resetTransferStats(): Int {
        val count = store.resetAllTransferStats()
        logMsg(null, "🗑 Đã đặt lại thống kê dồn Thư về 0 ($count tài khoản)")
        emitState()
        return count
    }

    fun freeRamAll(clearCache: Boolean = true): JSONObject {
        var cleaned = 0
        var killedIdle = 0
        for (sc in slotConns.values.toList()) {
            if (sc.boundAccountIds.isEmpty()) {
                killSlotProcess(sc.slotIndex)
                killedIdle++
                continue
            }
            val m = sc.serviceMessenger ?: continue
            if (!m.binder.isBinderAlive) continue
            try {
                m.send(Message.obtain(null, SlotProtocol.CMD_FREE_RAM).apply {
                    data = Bundle().apply { putBoolean(SlotProtocol.KEY_CLEAR_CACHE, clearCache) }
                })
                cleaned++
            } catch (_: Throwable) {}
        }
        System.gc()
        val sys = getSystemMetrics()
        logMsg(null, "🧹 Đã dọn RAM trên $cleaned nhân WebView (diệt $killedIdle nhân rảnh) — App PSS: ${sys.optInt("appPssMb")} MB • Máy: ${sys.optDouble("usedRamGb")}/${sys.optDouble("totalRamGb")} GB", "success")
        emitState()
        return JSONObject().put("ok", true).put("tabsCleaned", cleaned).put("killedIdle", killedIdle).put("system", sys)
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW) {
            val now = System.currentTimeMillis()
            if (now - lastTrimAt >= 30_000L) {
                lastTrimAt = now
                val aggressive = level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL ||
                    level == ComponentCallbacks2.TRIM_MEMORY_COMPLETE
                mainHandler.post { freeRamAll(clearCache = aggressive) }
            }
        }
    }

    private fun refreshSystemMetricsAsync() {
        if (!sysMetricsUpdating.compareAndSet(false, true)) return
        scope.launch(Dispatchers.IO) {
            try {
                val am = getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
                val mi = ActivityManager.MemoryInfo()
                am.getMemoryInfo(mi)
                val totalGb = Math.round((mi.totalMem / (1024.0 * 1024.0 * 1024.0)) * 10.0) / 10.0
                val freeGb = Math.round((mi.availMem / (1024.0 * 1024.0 * 1024.0)) * 10.0) / 10.0
                val usedGb = Math.round(((mi.totalMem - mi.availMem).coerceAtLeast(0L) / (1024.0 * 1024.0 * 1024.0)) * 10.0) / 10.0
                val pct = if (mi.totalMem > 0) ((mi.totalMem - mi.availMem) * 100 / mi.totalMem).toInt() else 0

                val appPssMb = try {
                    val myUid = Process.myUid()
                    val pids = am.runningAppProcesses
                        ?.filter { it.uid == myUid }
                        ?.map { it.pid }
                        ?.toIntArray()
                        ?: intArrayOf(Process.myPid())
                    val memInfos = am.getProcessMemoryInfo(pids)
                    val totalKb = memInfos.sumOf { it.totalPss }
                    Math.round(totalKb / 1024.0).toInt()
                } catch (_: Throwable) {
                    cachedAppPssMb
                }
                cachedAppPssMb = appPssMb
                cachedSysMetrics = JSONObject().apply {
                    put("totalRamGb", totalGb)
                    put("usedRamGb", usedGb)
                    put("freeRamGb", freeGb)
                    put("ramPercent", pct)
                    put("lowMemory", mi.lowMemory)
                    put("appPssMb", appPssMb)
                }
                lastSysMetricsAt = System.currentTimeMillis()
            } catch (_: Throwable) {
            } finally {
                sysMetricsUpdating.set(false)
            }
        }
    }

    fun getSystemMetrics(): JSONObject {
        val now = System.currentTimeMillis()
        if (cachedSysMetrics == null || now - lastSysMetricsAt >= 5000L) {
            refreshSystemMetricsAsync()
        }
        val base = cachedSysMetrics?.let { JSONObject(it.toString()) } ?: JSONObject().apply {
            put("totalRamGb", 0.0)
            put("usedRamGb", 0.0)
            put("freeRamGb", 0.0)
            put("ramPercent", 0)
            put("lowMemory", false)
            put("appPssMb", cachedAppPssMb)
        }
        val runningWorkers = workers.values.filter { it.status in listOf("STARTING", "LOGGING_IN", "RUNNING", "TRANSFERRING") }
        val totalHeapMb = Math.round(runningWorkers.sumOf { it.heapMb } * 10.0) / 10.0
        val activeSlots = runningWorkers.size
        val workerProcessCount = slotConns.values.count { it.boundAccountIds.isNotEmpty() }
        val multiProfileActive = isMultiProfileEnabled()
        return base.apply {
            put("activeEngine", if (multiProfileActive) "webview-multiprofile-shared" else "android-webview-multiprocess")
            put("activeSlots", activeSlots)
            put("workerProcessCount", workerProcessCount)
            put("multiProfileActive", multiProfileActive)
            put("totalHeapMb", totalHeapMb)
            put("appVersion", BuildConfig.VERSION_NAME)
        }
    }

    fun getLiveChromeSummary(): JSONObject {
        val accounts = store.listAccounts()
        val pgs = store.listProxyGroups()
        val accArr = JSONArray()
        var onlineCount = 0
        for (a in accounts) {
            val rt = workers[a.id]
            val st = rt?.status ?: "STOPPED"
            if (st in listOf("RUNNING", "TRANSFERRING")) onlineCount++
            val lvl = rt?.telemetry?.optInt("level", 0) ?: 0
            accArr.put(JSONObject().apply {
                put("id", a.id)
                put("username", a.username)
                put("charName", a.charName)
                put("sectShort", a.sectShort)
                put("proxyGroupId", a.proxyGroupId.ifBlank { "direct" })
                put("autoConfig", JSONObject().put("on", a.autoConfig.on))
                put("runtime", JSONObject().apply {
                    put("status", st)
                    put("phase", rt?.phase ?: "OFFLINE")
                    put("error", rt?.error ?: "")
                    put("charName", rt?.charName?.ifBlank { a.charName } ?: a.charName)
                    put("sectShort", rt?.sectShort?.ifBlank { a.sectShort } ?: a.sectShort)
                    put("lvl", lvl)
                    put("actionStatus", rt?.actionStatus ?: "")
                })
            })
        }
        val pgArr = JSONArray()
        for (g in pgs) {
            pgArr.put(JSONObject().put("id", g.id).put("name", g.name))
        }
        val netKnb = try {
            store.getKnbLedgerJson().optJSONObject("totals")?.optInt("netKnbEst", 0) ?: 0
        } catch (_: Throwable) {
            0
        }
        return JSONObject().apply {
            put("accounts", accArr)
            put("proxyGroups", pgArr)
            put("onlinePlayingCount", onlineCount)
            put("netKnbEst", netKnb)
        }
    }

    fun getDashboardSnapshot(): JSONObject {
        val rawAccounts = store.listAccounts()
        val topo = getEffectiveTopology()
        val accounts = topo.accounts
        val proxyGroups = topo.proxyGroups
        val settings = store.getSettings()
        val plan = buildShiftPlan(accounts, proxyGroups, settings)
        val vnClock = getVnClock()
        val pendingDailySnapCount = accounts.count { accountNeedsPhase1Daily(it, vnClock.vnDate) }
        val deferTowerSnap = false
        val nowSnapMs = System.currentTimeMillis()
        val towerEval = computeTowerSpeedEvaluation(accounts, vnClock.vnDate, nowSnapMs)
        val bossEval = computeBossSpeedEvaluation(accounts)

        val enrichedAccs = JSONArray()
        for (rawAcc in rawAccounts) {
            val acc = accounts.find { it.id == rawAcc.id } ?: rawAcc
            val rt = runtimeFor(rawAcc.id)
            val effGroupId = rt.effectiveProxyGroupId.ifBlank { topo.effectiveGroupByAccountId[rawAcc.id] ?: acc.proxyGroupId.ifBlank { "direct" } }
            val effGroupObj = proxyGroups.find { it.id == effGroupId }
            val effProxyName = effGroupObj?.name ?: topo.effectiveProxyNameByAccountId[rawAcc.id] ?: ""
            val waitingFor = if (rt.status == "RUNNING") {
                evaluateAccountFarmDone(acc, rt, settings, vnClock.vnDate, deferTower = deferTowerSnap).waitingFor
            } else {
                emptyList()
            }
            val knbTodayAcc = if (acc.stats.dailyDate == vnClock.vnDate) acc.stats.knbSentToday else 0L
            val liveDeltaSec = if (rt.status in listOf("RUNNING", "TRANSFERRING") && rt.lastRunMeterAt > 0L) {
                ((nowSnapMs - rt.lastRunMeterAt) / 1000L).coerceAtLeast(0L)
            } else 0L
            val runSecToday = (if (acc.stats.runDate == vnClock.vnDate) acc.stats.runSecondsToday else 0L) + liveDeltaSec
            val knbPerHour = if (runSecToday >= 60L) {
                kotlin.math.round((knbTodayAcc * 3600.0 / runSecToday) * 10.0) / 10.0
            } else knbTodayAcc.toDouble()
            val tgdState = rt.telemetry.optString("smartTgdState", "").ifBlank { acc.dailyProgress.tgdSmartState }
            val knbRem = rt.telemetry.optInt("knbRem", 0)
            val hasAff = rt.telemetry.has("knbAffordable") && !rt.telemetry.isNull("knbAffordable")
            val bottleneck = when {
                acc.keepRunningAfterDaily -> "📌 Ghim giữ chạy (không phân tốp)"
                rt.manualPaused && rt.status == "STOPPED" -> "⏸ Đã dừng thủ công (chờ Chạy tất cả)"
                tgdState == "WAIT_NOON" -> "⏳ Chờ mốc 12:00 mua Thẻ GD"
                tgdState == "HOLD_NEXT_CYCLE" -> "🛡️ Giữ KNB sau 12h sang lượt mới"
                tgdState == "WAIT_KNBK" -> "⚠️ Thiếu 200 KNB khóa mua Thẻ GD"
                hasAff && rt.telemetry.optInt("knbAffordable", 0) <= 0 && knbRem > 0 -> "⚠️ Hết Bạc (còn $knbRem KNB ngày)"
                rt.error.isNotBlank() -> "❌ ${rt.error}"
                else -> ""
            }
            val accJson = rawAcc.toJson(maskPassword = true)
            accJson.put("effectiveProxyGroupId", effGroupId)
            accJson.put("effectiveProxyName", effProxyName)
            accJson.put("towerSpeedEval", towerEval.byAccountId[acc.id]?.toJson() ?: JSONObject.NULL)
            accJson.put("bossSpeedEval", bossEval.byAccountId[acc.id]?.toJson() ?: JSONObject.NULL)
            accJson.put("auditMetrics", JSONObject().apply {
                put("knbSentToday", knbTodayAcc)
                put("runMinutesToday", kotlin.math.round(runSecToday / 60.0).toInt())
                put("knbPerHour", knbPerHour)
                put("bottleneck", bottleneck)
            })
            accJson.put("runtime", JSONObject().apply {
                put("status", rt.status)
                put("phase", rt.phase)
                put("error", rt.error)
                put("manualPaused", rt.manualPaused)
                put("slotIndex", rt.slotIndex)
                put("charName", rt.charName.ifBlank { acc.charName })
                put("sectShort", rt.sectShort.ifBlank { acc.sectShort })
                put("sectName", rt.sectName.ifBlank { acc.sectName })
                put("mainSkill", rt.mainSkill.ifBlank { acc.mainSkill })
                put("gold", rt.gold)
                put("knb", rt.knb)
                put("mapName", rt.mapName)
                put("actionStatus", rt.actionStatus)
                put("telemetry", rt.telemetry)
                put("waitingFor", JSONArray(waitingFor))
                put("towerLiveFpm", rt.towerLiveFpm)
                put("towerLatestFloor", rt.towerLatestFloor)
                put("towerAbsFloor", rt.towerAbsFloor)
                put("towerStartFloorToday", rt.towerStartFloorToday)
                put("towerSampleReady", rt.towerSampleReady)
                put("expPerHour", rt.expPerHour)
                put("goldPerMin", rt.goldPerMin)
                put("stallAlert", rt.stallAlert)
                put("proxyDead", rt.proxyDead)
                put("heapMb", rt.heapMb)
                put("startedAt", rt.startedAt ?: JSONObject.NULL)
                put("lastSeenAt", rt.lastSeenAt ?: JSONObject.NULL)
                put("lastTransferAt", rt.lastTransferAt ?: JSONObject.NULL)
                put("horseSummary", rt.horseSummary ?: JSONObject.NULL)
            })
            enrichedAccs.put(accJson)
        }

        val shiftSummary = JSONArray()
        for ((groupId, gp) in plan.entries) {
            val st = shiftState[groupId] ?: (0 to null)
            val onlineCount = accounts.count { a ->
                val curRt = workers[a.id]
                val curPid = curRt?.effectiveProxyGroupId?.ifBlank { null } ?: a.proxyGroupId.ifBlank { "direct" }
                curPid == groupId && curRt?.status in listOf("STARTING", "LOGGING_IN", "RUNNING", "TRANSFERRING", "PAUSED_VISIBLE")
            }
            shiftSummary.put(JSONObject().apply {
                put("groupId", groupId)
                put("groupName", gp.groupName)
                put("proxyUrl", gp.proxyUrl)
                put("cap", gp.cap)
                put("onlineCount", onlineCount)
                put("totalAccounts", gp.totalAccounts)
                put("needsRotation", gp.needsRotation)
                put("totalShifts", gp.shifts.size)
                put("currentShiftIdx", st.first % gp.shifts.size.coerceAtLeast(1))
                put("shiftStartedAt", st.second ?: JSONObject.NULL)
            })
        }

        val enabledAccounts = accounts.filter { it.enabled }
        val farmDoneCount = enabledAccounts.count { it.dailyProgress.farmDoneDate == vnClock.vnDate }
        val dailyEligible = enabledAccounts.filter { !it.autoConfig.thapNeDon }
        val dailyDoneCount = dailyEligible.count { it.dailyProgress.farmDoneDate == vnClock.vnDate }
        val towerAccounts = enabledAccounts.filter { accountWantsTower(it) }
        val towerDoneCount = towerAccounts.count { it.dailyProgress.towerDoneDate == vnClock.vnDate }
        val topTowerFpm = towerAccounts.maxOfOrNull { acc ->
            val rt = workers[acc.id]
            maxOf(acc.dailyProgress.towerSpeedFpm, if (rt != null && rt.towerLiveFpm >= 0.0) rt.towerLiveFpm else 0.0)
        } ?: 0.0
        val queuePhase = when {
            pendingDailySnapCount > 0 -> "DAILY"
            towerAccounts.isNotEmpty() && towerDoneCount < towerAccounts.size -> "TOWER"
            else -> "IDLE"
        }
        val bossWin = getBossHkWindow(prepMinutes = settings.bossHkPrepMinutes, durationMinutes = BOSS_HK_DURATION_MIN)
        val paused = getPausedIdsSet()
        val nonPausedRunning = getRunningAccountsList().filter { !paused.contains(it.id) }
        val timedOutSnap = synchronized(bossTimedOutIds) { bossTimedOutIds.toSet() }
        val bossPlan = selectBossHkWavePlan(accounts, nonPausedRunning, paused, proxyGroups, settings, bossWin, vnClock.vnDate, timedOutSnap, getManualPausedIdsSet())
        val totalKillsToday = enabledAccounts.sumOf {
            if (it.dailyProgress.bossHkKillsDate == vnClock.vnDate) it.dailyProgress.bossHkKillsToday else 0
        }
        val lbstKillsToday = enabledAccounts.sumOf {
            if (it.dailyProgress.lbstBossHkDate == vnClock.vnDate) it.dailyProgress.lbstBossHkKillsToday else 0
        }
        val bossHkTotalKillsToday = totalKillsToday + lbstKillsToday
        val onlinePlayingCount = accounts.count { (workers[it.id]?.status) in listOf("RUNNING", "TRANSFERRING") }
        val loggingInCount = accounts.count { (workers[it.id]?.status) in listOf("STARTING", "LOGGING_IN") }
        val pausedVisibleCount = accounts.count { workers[it.id]?.status == "PAUSED_VISIBLE" }
        val cloneAccountsForFunnel = accounts.filter { it.role != "MAIN" }
        val funnelPool = cloneAccountsForFunnel.ifEmpty { accounts }
        val knbSentToday = funnelPool.sumOf { if (it.stats.dailyDate == vnClock.vnDate) it.stats.knbSentToday else 0L }
        val itemsSentToday = funnelPool.sumOf { if (it.stats.dailyDate == vnClock.vnDate) it.stats.itemsSentToday else 0 }
        val missesArr = JSONArray()
        for (a in enabledAccounts) {
            for ((slotKey, reason) in a.dailyProgress.bossHkMissReasons) {
                if (!slotKey.startsWith("${vnClock.vnDate}_")) continue
                val mMin = slotKey.substringAfter("_", "0").toIntOrNull() ?: 0
                val hh = (mMin / 60).toString().padStart(2, '0')
                val mm = (mMin % 60).toString().padStart(2, '0')
                missesArr.put(JSONObject().apply {
                    put("accountId", a.id)
                    put("username", a.username)
                    put("charName", a.charName)
                    put("slotId", slotKey)
                    put("slotLabel", "$hh:$mm")
                    put("reason", reason)
                })
            }
        }
        val avgKillSec = synchronized(bossSlotDurationsSec) {
            val samples = when {
                bossWin.active && bossStatsSlotId == bossWin.slotId && bossSlotDurationsSec.isNotEmpty() -> bossSlotDurationsSec
                bossStatsDate == vnClock.vnDate && bossTodayDurationsSec.isNotEmpty() -> bossTodayDurationsSec
                else -> emptyList()
            }
            if (samples.isNotEmpty()) (samples.sum().toDouble() / samples.size).toInt() else 0
        }

        val logsArr = JSONArray()
        logs.takeLast(100).forEach { logsArr.put(it.toJson()) }

        val pgArr = JSONArray()
        proxyGroups.forEach { pgArr.put(it.toJson()) }

        val activeRunIds = nonPausedRunning.map { it.id }.toSet()
        val cooledCopy = synchronized(towerSlowCooldownUntil) { towerSlowCooldownUntil.toMap() }
        val queuePreviewJson = computeQueueOrderPreviewJson(
            accounts = accounts,
            runningIds = activeRunIds,
            pausedIds = paused,
            manualPausedIds = getManualPausedIdsSet(),
            timedOutIds = timedOutSnap,
            proxyGroups = proxyGroups,
            settings = settings,
            bossWindow = bossWin,
            vnDate = vnClock.vnDate,
            pendingMainMailSweep = pendingMainMailSweep,
            towerSlowCooldownUntil = cooledCopy,
            nowMs = nowSnapMs
        )
        val rareArr = JSONArray().apply { store.listRareLootHistory().forEach { put(it.toJson()) } }
        val vaHistArr = JSONArray().apply { store.listVuotAiHistory().forEach { put(it.toJson()) } }

        return JSONObject().apply {
            put("schedulerRunning", schedulerRunning)
            put("system", getSystemMetrics())
            put("settings", settings.toJson())
            put("proxyGroups", pgArr)
            put("accounts", enrichedAccs)
            put("shifts", shiftSummary)
            put("queuePreview", queuePreviewJson)
            put("rareLootHistory", rareArr)
            put("vuotAi", getVuotAiPublicState())
            if (hkmpShardReport != null) put("hkmpShards", hkmpShardReport)
            put("latestGhMeta", latestGhMeta ?: JSONObject().put("specials", JSONArray()).put("choicesShards", JSONArray()))
            put("vuotAiHistory", vaHistArr)
            put("queueSummary", JSONObject().apply {
                put("vnDate", vnClock.vnDate)
                put("schedulerMode", settings.schedulerMode)
                put("phase", queuePhase)
                put("smartScaleActive", settings.smartScale8to16)
                put("onlinePlayingCount", onlinePlayingCount)
                put("loggingInCount", loggingInCount)
                put("pausedVisibleCount", pausedVisibleCount)
                put("knbSentToday", knbSentToday)
                put("itemsSentToday", itemsSentToday)
                put("knbLedger", store.getKnbLedgerJson())
                put("farmDoneCount", farmDoneCount)
                put("totalEnabled", enabledAccounts.size)
                put("dailyDoneCount", dailyDoneCount)
                put("dailyTotalCount", dailyEligible.size)
                put("towerDoneCount", towerDoneCount)
                put("towerTotalCount", towerAccounts.size)
                put("topTowerFpm", kotlin.math.round(topTowerFpm * 100.0) / 100.0)
                put("towerEvalReady", towerEval.evalReady)
                put("towerEvalHoursLeft", towerEval.hoursUntilReady)
                put("towerMeasuredCount", towerEval.measuredCount)
                put("pendingMainMailSweep", pendingMainMailSweep)
                put("bossHk", bossWin.toJson().apply {
                    put("enabled", settings.bossHkSchedulerEnabled)
                    put("effectiveMode", bossPlan.effectiveMode)
                    put("doneCount", bossPlan.doneCount)
                    put("pendingCount", bossPlan.pendingCount)
                    put("totalEnabled", bossPlan.totalEnabled)
                    put("totalKillsToday", totalKillsToday)
                    put("lbstKillsToday", lbstKillsToday)
                    put("bossHkTotalKillsToday", bossHkTotalKillsToday)
                    put("missesToday", missesArr)
                    put("avgKillSec", avgKillSec)
                    put("completedEarly", bossWin.active && completedBossSlotId == bossWin.slotId)
                    put("maxFightMinutes", settings.bossHkMaxFightMinutes)
                })
            })
            put("logs", logsArr)
        }
    }

    private fun recordMissedBossSlots(
        slotId: String,
        vnClock: VnClock,
        accounts: List<AccountRecord>,
        proxyGroups: List<ProxyGroup>
    ) {
        val targetNorm = normalizeSlotId(slotId)
        if (targetNorm.isEmpty()) return
        val groupsMap = proxyGroups.associateBy { it.id }
        val timedCopy = synchronized(bossTimedOutIds) { bossTimedOutIds.toSet() }
        for (acc in accounts) {
            if (!acc.enabled) continue
            val doneAlready = acc.dailyProgress.bossHkKillsDate == vnClock.vnDate &&
                acc.dailyProgress.bossHkSlotsDone.any { normalizeSlotId(it) == targetNorm }
            if (doneAlready) continue
            if (acc.dailyProgress.bossHkMissReasons.containsKey(targetNorm)) continue

            val rt = workers[acc.id]
            val reason = when {
                !schedulerRunning -> "Chưa bật chạy hệ thống (Scheduler dừng)"
                rt != null && rt.status == "ERROR" -> "Lỗi tab/mạng (${rt.error.ifBlank { "mất kết nối" }})"
                rt != null && rt.status in listOf("STARTING", "LOGGING_IN") -> "Kẹt ở bước đăng nhập (${rt.phase.ifBlank { rt.status }})"
                (rt != null && rt.bossSlotTrackedId == targetNorm && rt.bossSlotStartedAt > 0L) || timedCopy.contains(acc.id) ->
                    "Vào đánh nhưng chưa hạ kịp trong 30p (hết giờ Boss)"
                (groupsMap[acc.proxyGroupId.ifBlank { "direct" }]?.maxOnline ?: 8) <= 0 ->
                    "Nhóm Proxy đang ngoại tuyến"
                else -> "Chưa kịp đến lượt xoay ca 30p Boss HK (giới hạn 2 acc/IP)"
            }
            store.markAccountBossSlotMissed(acc.id, targetNorm, vnClock.vnDate, reason)
        }
    }

    fun exitApp() {
        scope.launch {
            stopAll()
            server?.stop()
            server = null
            mainHandler.removeCallbacksAndMessages(null)
            releaseWakeLocks()
            sendBroadcast(Intent(ACTION_EXIT_UI).setPackage(packageName))
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
    }

    private fun createNotificationChannel() {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (nm.getNotificationChannel(CHANNEL_ID) == null) {
            val ch = NotificationChannel(
                CHANNEL_ID,
                "Chạy nền Clone Android",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Giữ tiến trình treo acc 24/7 ổn định"
            }
            nm.createNotificationChannel(ch)
        }
    }

    private fun buildNotification(text: String): Notification {
        val launchIntent = Intent(this, MainActivity::class.java)
        val pi = PendingIntent.getActivity(
            this,
            0,
            launchIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("Clone Android • ${BuildConfig.VERSION_NAME}")
            .setContentText(text)
            .setSmallIcon(android.R.drawable.stat_notify_sync)
            .setOngoing(true)
            .setContentIntent(pi)
            .build()
    }

    private fun updateNotification() {
        val running = getRunningAccountsList().count { workers[it.id]?.status in listOf("STARTING", "LOGGING_IN", "RUNNING", "TRANSFERRING") }
        val settings = store.getSettings()
        val cap = if (settings.maxConcurrentTabs > 0) settings.maxConcurrentTabs else settings.maxAccountsPerIp
        val vn = getVnClock()
        val enabled = store.listAccounts().filter { it.enabled }
        val done = enabled.count { it.dailyProgress.farmDoneDate == vn.vnDate }
        val sys = getSystemMetrics()
        val msg = "$running/$cap đang chạy | Xong ngày: $done/${enabled.size} | RAM trống: ${sys.optDouble("freeRamGb")}GB"
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.notify(NOTIF_ID, buildNotification(msg))
    }

    private fun notifyVuotAiReady(code: String, readyCount: Int, total: Int) {
        try {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val launchIntent = Intent(this, com.volam.cloneandroid.ui.MainActivity::class.java)
            val pi = PendingIntent.getActivity(
                this,
                2002,
                launchIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val notif = NotificationCompat.Builder(this, CHANNEL_ID)
                .setContentTitle("🔔 Vượt Ải sẵn sàng ($readyCount/$total)")
                .setContentText("Phòng #$code đủ $readyCount/$total acc — bấm [2. Bắt đầu Vượt Ải] ngay!")
                .setSmallIcon(android.R.drawable.stat_notify_more)
                .setAutoCancel(true)
                .setContentIntent(pi)
                .build()
            nm.notify(2002, notif)
        } catch (_: Throwable) {}
    }

    private fun getVuotAiTeam(cfg: VuotAiSettings = store.getSettings().vuotAi): Pair<String, List<String>> {
        val validIds = store.listAccounts().filter { it.enabled }.map { it.id }.toSet()
        var members = cfg.memberAccountIds.filter { validIds.contains(it) }.distinct().take(6).toMutableList()
        var leaderId = if (cfg.leaderAccountId.isNotEmpty() && validIds.contains(cfg.leaderAccountId)) cfg.leaderAccountId else ""
        if (leaderId.isNotEmpty() && !members.contains(leaderId)) {
            members = (listOf(leaderId) + members).take(6).toMutableList()
        }
        if (leaderId.isEmpty() && members.isNotEmpty()) leaderId = members[0]
        return leaderId to members
    }

    private fun isVuotAiOnline(rt: WorkerRuntimeState?): Boolean =
        rt != null && (rt.status == "RUNNING" || rt.status == "PAUSED_VISIBLE")

    fun checkVuotAiPreflight(pay: Boolean = false, nowMs: Long = System.currentTimeMillis(), manual: Boolean = false): JSONObject {
        val vn = getVnClock(nowMs)
        val cfg = store.getSettings().vuotAi
        val (leaderId, memberIds) = getVuotAiTeam(cfg)
        val issues = JSONArray()
        val warnings = JSONArray()

        if ((vn.curMin in (11 * 60 + 55)..(12 * 60 + 15)) || (vn.curMin in (19 * 60 + 55)..(20 * 60 + 15))) {
            issues.put("Đang trong khung giờ Boss Hoàng Kim (11:55–12:15 hoặc 19:55–20:15 VN).")
        }
        if (pay && !manual && cfg.paidRequireClear29 && cfg.paidBlockedTodayDate == vn.vnDate) {
            issues.put("Hôm nay đã khóa lượt mua 100 Kim vì lượt trước chưa qua Ải 29.")
        }
        if (leaderId.isEmpty() || memberIds.isEmpty()) {
            issues.put("Chưa chọn Đội trưởng và thành viên Vượt Ải.")
        }
        for (id in memberIds) {
            val acc = store.getAccount(id) ?: continue
            val rt = workers[id]
            val label = rt?.charName?.ifBlank { acc.charName.ifBlank { acc.username } } ?: acc.username
            if (!isVuotAiOnline(rt)) {
                issues.put("$label: chưa online (RUNNING / Xem trực tiếp).")
                continue
            }
            if (rt!!.proxyDead) issues.put("$label: Proxy mất kết nối.")
            if (rt.stallAlert.contains("Khóa giao dịch")) issues.put("$label: đang bị khóa giao dịch (${rt.stallAlert}).")
            if (rt.gold in 0L..499L) issues.put("$label: thiếu Vạn (${rt.gold}v < 500v để mua Cửu Chuyển Ải 27).")
            if (pay && !manual && rt.knb < 100L) issues.put("$label: thiếu KNB (${rt.knb} < 100) cho lượt mua.")
            if (rt.telemetry.optBoolean("inWorldBossArena", false)) warnings.put("$label: đang trong Boss Thế Giới.")
        }
        return JSONObject().apply {
            put("ok", issues.length() == 0)
            put("issues", issues)
            put("warnings", warnings)
            put("leaderId", leaderId)
            put("memberIds", JSONArray(memberIds))
            put("vnDate", vn.vnDate)
        }
    }

    fun getVuotAiPublicState(): JSONObject {
        val cfg = store.getSettings().vuotAi
        val (leaderId, memberIds) = getVuotAiTeam(cfg)
        val pf = checkVuotAiPreflight(pay = false)
        val snaps = JSONObject()
        for ((k, v) in vuotAiSnapshots) snaps.put(k, v)
        return JSONObject().apply {
            put("running", vuotAiRunning)
            put("phase", vuotAiPhase)
            put("code", vuotAiCode)
            put("stage", vuotAiStage)
            put("mode", vuotAiMode)
            put("pay", vuotAiPay)
            put("leaderId", vuotAiLeaderId.ifBlank { leaderId })
            put("memberIds", JSONArray(if (vuotAiMemberIds.isNotEmpty()) vuotAiMemberIds else memberIds))
            put("lastRefreshAt", vuotAiLastRefreshAt)
            put("startedAt", vuotAiStartedAt)
            put("lastError", vuotAiLastError)
            put("stepText", vuotAiStepText)
            put("readyToStart", vuotAiReadyToStart)
            put("readyCount", vuotAiReadyCount)
            put("expectedCount", vuotAiExpectedCount)
            put("missingCount", vuotAiMissingCount)
            put("snapshots", snaps)
            put("preflight", pf)
            put("preflightIssues", pf.optJSONArray("issues") ?: JSONArray())
        }
    }

    private suspend fun sendVuotAiOp(accountId: String, op: String, payload: JSONObject = JSONObject(), timeoutMs: Long = 22_000L): JSONObject {
        val rt = workers[accountId] ?: return JSONObject("""{"ok":false,"error":"offline"}""")
        if (!isVuotAiOnline(rt)) {
            return JSONObject("""{"ok":false,"error":"offline"}""")
        }
        if (rt.status == "PAUSED_VISIBLE") {
            val reqId = UUID.randomUUID().toString()
            val def = CompletableDeferred<Bundle>()
            pendingReplies[reqId] = def
            return try {
                sendBroadcast(Intent(InspectActivity.ACTION_INSPECT_VUOT_AI_OP).setPackage(packageName).apply {
                    putExtra(InspectActivity.EXTRA_ACCOUNT_ID, accountId)
                    putExtra(InspectActivity.EXTRA_REQUEST_ID, reqId)
                    putExtra(InspectActivity.EXTRA_VUOT_AI_OP, op)
                    putExtra(InspectActivity.EXTRA_VUOT_AI_PAYLOAD, payload.toString())
                })
                val b = withTimeoutOrNull(timeoutMs) { def.await() }
                try { JSONObject(b?.getString(SlotProtocol.KEY_PAYLOAD, "{}") ?: """{"ok":false,"error":"timeout"}""") }
                catch (_: Exception) { JSONObject("""{"ok":false,"error":"parse"}""") }
            } catch (e: Exception) {
                pendingReplies.remove(reqId)
                JSONObject().put("ok", false).put("error", e.message ?: "broadcast_failed")
            }
        }
        if (rt.slotIndex !in 1..MAX_WORKER_SLOTS) {
            return JSONObject("""{"ok":false,"error":"offline"}""")
        }
        val messenger = slotConns[rt.slotIndex]?.serviceMessenger ?: return JSONObject("""{"ok":false,"error":"no_worker"}""")
        val reqId = UUID.randomUUID().toString()
        val def = CompletableDeferred<Bundle>()
        pendingReplies[reqId] = def
        return try {
            val m = Message.obtain(null, SlotProtocol.CMD_VUOT_AI_ACTION).apply {
                replyTo = serviceMessenger
                data = Bundle().apply {
                    putString(SlotProtocol.KEY_REQUEST_ID, reqId)
                    putString(SlotProtocol.KEY_ACCOUNT_ID, accountId)
                    putString(SlotProtocol.KEY_VUOT_AI_OP, op)
                    putString(SlotProtocol.KEY_VUOT_AI_PAYLOAD, payload.toString())
                }
            }
            messenger.send(m)
            val b = withTimeoutOrNull(timeoutMs) { def.await() }
            try { JSONObject(b?.getString(SlotProtocol.KEY_PAYLOAD, "{}") ?: """{"ok":false,"error":"timeout"}""") }
            catch (_: Exception) { JSONObject("""{"ok":false,"error":"parse"}""") }
        } catch (e: Exception) {
            pendingReplies.remove(reqId)
            JSONObject().put("ok", false).put("error", e.message ?: "send_failed")
        }
    }

    private fun normVaName(name: String): String =
        name.substringBefore(" · ").trim().lowercase()

    private fun isMemberInRoom(sn: JSONObject?, code: String = ""): Boolean {
        if (sn == null) return false
        val hit = sn.optBoolean("inRoom", false) ||
            sn.optBoolean("roomJoined", false) ||
            sn.optString("phase") == "lobby" ||
            sn.optBoolean("inVuotAi", false) ||
            sn.optBoolean("serverInRoom", false)
        if (!hit) return false
        val snCode = sn.optString("code", "")
        return code.isEmpty() || snCode.isEmpty() || snCode == code
    }

    private fun isMemberReady(sn: JSONObject?, code: String = ""): Boolean =
        isMemberInRoom(sn, code) && !sn!!.optBoolean("inTower", false) && !sn.optBoolean("inDungeon", false)

    suspend fun unlockEvSeedGate(accountId: String = ""): JSONObject {
        val targets = if (accountId.isNotBlank()) {
            listOfNotNull(store.getAccount(accountId))
        } else {
            store.listAccounts()
        }
        for (acc in targets) {
            store.upsertAccount(JSONObject().put("id", acc.id).put("autoConfig", JSONObject().put("evGhGateUnlocked", true)))
            val rt = workers[acc.id]
            val tel = rt?.telemetry
            if (tel != null) tel.put("evGateLocked", false)
            pushAutoConfigToRunning(acc.id, true)
            logMsg(acc.id, "🔓 Đã mở khóa thủ công EV Hái Quả Hoàng Kim (bỏ qua chờ 8h Gieo cây).", "info")
        }
        return JSONObject().put("ok", true).put("count", targets.size)
    }

    suspend fun getDailyReport(accountId: String = "ALL", force: Boolean = false): JSONObject {
        val vnDate = getVnClock().vnDate
        val allAccs = store.listAccounts()
        val targets = if (accountId.isBlank() || accountId == "ALL") allAccs else allAccs.filter { it.id == accountId }
        val results = coroutineScope {
            targets.map { acc ->
                async {
                    val rt = workers[acc.id]
                    if (!isVuotAiOnline(rt)) {
                        JSONObject().put("accountId", acc.id).put("username", acc.username)
                            .put("charName", acc.charName.ifBlank { rt?.charName.orEmpty() }.ifBlank { acc.username })
                            .put("online", false).put("ok", false).put("error", "offline")
                    } else {
                        val res = sendVuotAiOp(acc.id, "dailyReport", JSONObject().put("force", force), 20_000L)
                        res.put("accountId", acc.id).put("username", acc.username).put("online", true)
                        if (res.optString("charName").isBlank()) {
                            res.put("charName", acc.charName.ifBlank { rt?.charName.orEmpty() }.ifBlank { acc.username })
                        }
                        res
                    }
                }
            }.awaitAll()
        }
        val spentMap = LinkedHashMap<String, Long>()
        val earnedMap = LinkedHashMap<String, Long>()
        val shardMap = LinkedHashMap<String, JSONObject>()
        var spentTotal = 0L
        var earnedTotal = 0L
        var shardTotal = 0L
        var towerToday = 0L
        var towerLimit = 0L
        var towerBest = 0L
        var vaFree = 0L
        var vaFreeLimit = 0L
        var vaPaid = 0L
        var vaPaidLimit = 0L
        var vaRunsCount = 0
        val bossEntries = JSONArray()
        var onlineCnt = 0
        val accArr = JSONArray()
        for (r in results) {
            accArr.put(r)
            if (!r.optBoolean("ok", false)) continue
            onlineCnt++
            r.optJSONObject("vaRuns")?.let { vr ->
                vaFree += vr.optLong("free", 0L)
                vaFreeLimit += vr.optLong("freeLimit", 0L)
                vaPaid += vr.optLong("paid", 0L)
                vaPaidLimit += vr.optLong("paidLimit", 0L)
                vaRunsCount++
            }
            val sp = r.optJSONObject("knbSpent")
            spentTotal += sp?.optLong("total", 0L) ?: 0L
            sp?.optJSONArray("items")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val it = arr.optJSONObject(i) ?: continue
                    val src = it.optString("source", "Khác")
                    spentMap[src] = (spentMap[src] ?: 0L) + it.optLong("amount", 0L)
                }
            }
            val ea = r.optJSONObject("knbEarned")
            earnedTotal += ea?.optLong("total", 0L) ?: 0L
            ea?.optJSONArray("items")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val it = arr.optJSONObject(i) ?: continue
                    val src = it.optString("source", "Khác")
                    earnedMap[src] = (earnedMap[src] ?: 0L) + it.optLong("amount", 0L)
                }
            }
            r.optJSONObject("shards")?.optJSONArray("items")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val it = arr.optJSONObject(i) ?: continue
                    val nm = it.optString("name")
                    val nt = it.optString("note", "Khác")
                    val c = it.optLong("count", 0L)
                    val k = "$nm||$nt"
                    val prev = shardMap[k] ?: JSONObject().put("name", nm).put("count", 0L).put("note", nt)
                    prev.put("count", prev.optLong("count", 0L) + c)
                    shardMap[k] = prev
                    shardTotal += c
                }
            }
            r.optJSONObject("tower")?.let { tw ->
                towerToday += tw.optLong("today", 0L)
                towerLimit = maxOf(towerLimit, tw.optLong("limit", 500L))
                towerBest = maxOf(towerBest, tw.optLong("best", 0L))
            }
            r.optJSONObject("worldBoss")?.let { wb ->
                if (wb.length() > 0) {
                    bossEntries.put(JSONObject().put("charName", r.optString("charName")).put("slots", wb))
                }
            }
        }
        val spentItems = JSONArray()
        spentMap.entries.sortedByDescending { it.value }.forEach { (k, v) -> spentItems.put(JSONObject().put("source", k).put("amount", v)) }
        val earnedItems = JSONArray()
        earnedMap.entries.sortedByDescending { it.value }.forEach { (k, v) -> earnedItems.put(JSONObject().put("source", k).put("amount", v)) }
        val shardItems = JSONArray()
        shardMap.values.sortedByDescending { it.optLong("count", 0L) }.forEach { shardItems.put(it) }
        return JSONObject().apply {
            put("ok", true)
            put("scope", if (accountId.isBlank() || accountId == "ALL") "ALL" else accountId)
            put("vnDate", vnDate)
            put("accounts", accArr)
            put("aggregate", JSONObject().apply {
                put("onlineCount", onlineCnt)
                put("totalCount", results.size)
                put("knbSpent", JSONObject().put("total", spentTotal).put("items", spentItems))
                put("knbEarned", JSONObject().put("total", earnedTotal).put("items", earnedItems))
                put("tower", JSONObject().put("today", towerToday).put("limit", if (towerLimit > 0L) towerLimit else 500L).put("best", towerBest))
                if (vaRunsCount > 0) {
                    put("vaRuns", JSONObject().put("free", vaFree).put("freeLimit", vaFreeLimit).put("paid", vaPaid).put("paidLimit", vaPaidLimit).put("count", vaRunsCount))
                }
                put("shards", JSONObject().put("total", shardTotal).put("items", shardItems))
                put("worldBoss", bossEntries)
            })
        }
    }

    private fun buildVuotAiCfgJson(cfg: com.volam.cloneandroid.data.VuotAiSettings, accountId: String): JSONObject {
        return JSONObject()
            .put("followLeader", cfg.followLeader)
            .put("autoAntiReflect", cfg.autoAntiReflect)
            .put("reflectSkillMode", cfg.resolveReflectSkillMode(accountId))
            .put("potHpPct", cfg.potHpPct.coerceAtMost(95))
    }

    suspend fun refreshVuotAiState(): JSONObject {
        val cfg = store.getSettings().vuotAi
        val (leaderId, memberIds) = getVuotAiTeam(cfg)
        val enabledIds = store.listAccounts().filter { it.enabled }.map { it.id }
        val scanIds = (memberIds + enabledIds).distinct()
        val memberSet = memberIds.toSet()

        coroutineScope {
            scanIds.map { id ->
                async {
                    val rt = workers[id]
                    if (isVuotAiOnline(rt)) {
                        sendVuotAiOp(id, "setCfg", buildVuotAiCfgJson(cfg, id), 5_000L)
                        val snap = sendVuotAiOp(id, "snapshot", JSONObject(), 15_000L)
                        if (snap.optBoolean("ok", false) && snap.has("knb") && !snap.isNull("knb")) {
                            rt?.knb = snap.optLong("knb", rt?.knb ?: 0L)
                        }
                        vuotAiSnapshots[id] = snap
                    } else {
                        vuotAiSnapshots[id] = JSONObject("""{"ok":false,"error":"offline"}""")
                    }
                }
            }.awaitAll()
        }

        var maxStage = vuotAiStage
        var activeMode = ""
        var activePhase = "idle"
        var roomCode = ""
        val serverMemberNames = HashSet<String>()

        for (id in scanIds) {
            val snap = vuotAiSnapshots[id] ?: continue
            if (!snap.optBoolean("ok", false)) continue
            if (memberSet.contains(id)) {
                val ph = snap.optString("phase", "idle")
                if (snap.optBoolean("inVuotAi", false) || ph == "active" || ph == "lobby") {
                    val normPh = if (ph.isBlank()) "active" else ph
                    if (normPh == "active" || activePhase == "idle") activePhase = normPh
                    val c = snap.optString("code", "")
                    if (c.isNotEmpty() && roomCode.isEmpty()) roomCode = c
                    val st = snap.optInt("stage", 0)
                    if (st >= maxStage) {
                        maxStage = st
                        activeMode = snap.optString("mode", "")
                    }
                }
                val memArr = snap.optJSONArray("members")
                if (memArr != null) {
                    for (i in 0 until memArr.length()) {
                        val m = memArr.optJSONObject(i) ?: continue
                        val nm = normVaName(m.optString("name", m.optString("n", "")))
                        if (nm.isNotEmpty()) serverMemberNames.add(nm)
                    }
                }
            }
        }

        val nextCode = if (roomCode.isNotEmpty()) roomCode else if (activePhase == "idle") "" else vuotAiCode

        for (id in scanIds) {
            val sn = vuotAiSnapshots[id] ?: JSONObject()
            val acc = store.getAccount(id)
            val rt = workers[id]
            val candNames = listOfNotNull(acc?.charName, rt?.charName, acc?.username)
                .map { normVaName(it) }
                .filter { it.isNotEmpty() }
            val serverInRoom = nextCode.isNotEmpty() && candNames.any { serverMemberNames.contains(it) }
            sn.put("serverInRoom", serverInRoom)
            if (serverInRoom && sn.optString("code", "").isEmpty()) sn.put("code", nextCode)
            val snCode = sn.optString("code", "")
            val inRoom = (sn.optBoolean("roomJoined", false) ||
                sn.optString("phase") == "lobby" ||
                sn.optBoolean("inVuotAi", false) ||
                serverInRoom) && (nextCode.isEmpty() || snCode.isEmpty() || snCode == nextCode)
            sn.put("inRoom", inRoom)
            sn.put("ready", inRoom && !sn.optBoolean("inTower", false) && !sn.optBoolean("inDungeon", false))
            if (inRoom) vuotAiJoinErrors.remove(id)
            sn.put("joinError", vuotAiJoinErrors[id] ?: "")
            vuotAiSnapshots[id] = sn
        }

        var readyCount = 0
        for (id in memberIds) {
            if (vuotAiSnapshots[id]?.optBoolean("ready", false) == true) readyCount++
        }
        val expectedCount = memberIds.size
        val missingCount = (expectedCount - readyCount).coerceAtLeast(0)
        val readyToStart = activePhase == "lobby" && expectedCount > 0 && readyCount >= expectedCount
        if (readyToStart && nextCode.isNotEmpty() && vuotAiReadyNotifiedCode != nextCode) {
            vuotAiReadyNotifiedCode = nextCode
            vuotAiStepText = "✅ ĐỦ $readyCount/$expectedCount ACC SẴN SÀNG TRONG PHÒNG #$nextCode — Bấm [⚔️ 2. Bắt đầu Vượt Ải] ngay!"
            logMsg(leaderId.ifBlank { null }, "🔔 [Vượt Ải] ĐỦ $readyCount/$expectedCount ACC SẴN SÀNG trong phòng #$nextCode — Sẵn sàng bấm Bắt đầu!", "success")
            notifyVuotAiReady(nextCode, readyCount, expectedCount)
        } else if (activePhase == "lobby" && !readyToStart && nextCode.isNotEmpty()) {
            vuotAiStepText = "⏳ Phòng #$nextCode: $readyCount/$expectedCount acc đã sẵn sàng trong phòng..."
        } else if (activePhase == "active" && nextCode.isNotEmpty()) {
            vuotAiStepText = "⚔️ Đang Vượt Ải · Ải $maxStage/29 (Phòng #$nextCode)"
        }
        vuotAiLeaderId = leaderId
        vuotAiMemberIds = memberIds
        vuotAiLastRefreshAt = System.currentTimeMillis()
        vuotAiPhase = activePhase
        vuotAiCode = nextCode
        vuotAiStage = if (activePhase == "idle") 0 else maxStage
        vuotAiMode = activeMode
        vuotAiReadyCount = readyCount
        vuotAiExpectedCount = expectedCount
        vuotAiMissingCount = missingCount
        vuotAiReadyToStart = readyToStart
        emitState()
        return getVuotAiPublicState()
    }

    private fun startVuotAiMonitor() {
        vuotAiMonitorJob?.cancel()
        val startedAt = if (vuotAiStartedAt > 0L) vuotAiStartedAt else System.currentTimeMillis()
        vuotAiMonitorJob = scope.launch {
            var sawLobby = vuotAiPhase == "lobby"
            var sawActive = vuotAiPhase == "active"
            var peakStage = 0
            var consecutiveIdle = 0
            while (vuotAiRunning) {
                delay(3500L)
                if (!vuotAiRunning) break
                val st = try { refreshVuotAiState() } catch (_: Exception) { null }
                val ph = st?.optString("phase", "idle") ?: "idle"
                val anyTelInVa = vuotAiMemberIds.any { id ->
                    workers[id]?.telemetry?.optBoolean("inVuotAi", false) == true
                }
                if (ph == "lobby") {
                    sawLobby = true
                    consecutiveIdle = 0
                    val codeNow = vuotAiCode
                    if (codeNow.isNotEmpty()) {
                        val nowRejoin = System.currentTimeMillis()
                        val payNow = vuotAiPay
                        for (id in vuotAiMemberIds) {
                            val rt = workers[id] ?: continue
                            if (rt.status != "RUNNING") continue
                            val sn = vuotAiSnapshots[id]
                            if (isMemberInRoom(sn, codeNow)) continue
                            val lastAt = vaLastAutoRejoinAt[id] ?: 0L
                            if (nowRejoin - lastAt < 12_000L) continue
                            vaLastAutoRejoinAt[id] = nowRejoin
                            logMsg(id, "🔁 Tự gọi lại vào phòng VA #$codeNow sau khi phục hồi kết nối...", "info")
                            try {
                                sendVuotAiOp(id, "joinRoom", JSONObject().put("code", codeNow).put("pay", payNow), 20_000L)
                            } catch (_: Throwable) {}
                        }
                    }
                } else if (ph == "active" || anyTelInVa) {
                    sawActive = true
                    consecutiveIdle = 0
                    peakStage = maxOf(peakStage, st?.optInt("stage", 0) ?: 0)
                } else {
                    consecutiveIdle++
                }
                if (!sawActive && sawLobby && ph == "idle" && !anyTelInVa && consecutiveIdle >= 4) {
                    val oldMemberIds = vuotAiMemberIds
                    for (id in oldMemberIds) sendVuotAiOp(id, "clearHold", JSONObject(), 5_000L)
                    vuotAiRunning = false
                    vuotAiPhase = "idle"
                    vuotAiCode = ""
                    vuotAiStage = 0
                    vuotAiReadyToStart = false
                    vuotAiReadyCount = 0
                    vuotAiMissingCount = 0
                    vuotAiReadyNotifiedCode = ""
                    vuotAiStepText = ""
                    vuotAiJoinErrors.clear()
                    logMsg(null, "ℹ️ Phòng chờ Vượt Ải đã đóng/giải tán trước khi bắt đầu — đã mở khóa AutoPilot.", "info")
                    emitState()
                    break
                }
                if ((sawActive && ph == "idle" && !anyTelInVa && consecutiveIdle >= 4) || System.currentTimeMillis() - startedAt > 18 * 60_000L) {
                    finishVuotAiRun(peakStage)
                    break
                }
            }
        }
    }

    private suspend fun finishVuotAiRun(peakStage: Int) {
        vuotAiPreparing = true
        try {
            val cfg = store.getSettings().vuotAi
            val vnDate = getVnClock().vnDate
            val cleared29 = peakStage >= 29
            val pay = vuotAiPay
            val oldCode = vuotAiCode
            val oldMemberIds = vuotAiMemberIds
            val memLabels = oldMemberIds.map { id ->
                val a = store.getAccount(id)
                a?.charName?.ifBlank { a.username } ?: id
            }
            vuotAiRunning = false
            vuotAiPhase = "idle"
            vuotAiStage = 0
            vuotAiCode = ""
            vuotAiReadyToStart = false
            vuotAiReadyCount = 0
            vuotAiMissingCount = 0
            vuotAiReadyNotifiedCode = ""
            vuotAiStepText = ""
            vuotAiJoinErrors.clear()
            delay(2500L)
            for (id in oldMemberIds) sendVuotAiOp(id, "clearHold", JSONObject(), 5_000L)
            if (!cleared29 && cfg.paidRequireClear29) {
                store.updateSettings(JSONObject().put("vuotAi", cfg.toJson().put("paidBlockedTodayDate", vnDate)))
            }
            store.addVuotAiHistory(
                VuotAiHistoryEntry(
                    at = System.currentTimeMillis(),
                    vnDate = vnDate,
                    pay = pay,
                    stageReached = peakStage,
                    cleared29 = cleared29,
                    code = oldCode,
                    members = memLabels,
                    status = if (cleared29) "clear29" else if (peakStage > 0) "partial" else "ended",
                    note = if (cleared29) "Hoàn thành 29/29 ải!" else "Dừng ở ải $peakStage/29"
                )
            )
            logMsg(null, "⛩️ Vượt Ải kết thúc: đạt ải $peakStage/29 (${if (pay) "lượt 100 Kim" else "miễn phí"})", if (cleared29) "success" else "warn")
            if (cfg.autoClaimXpAndMail) claimVuotAiXp()
            if (cfg.autoUnlockAndFunnel) {
                delay(1500L)
                unlockAndFunnelVuotAiLoot(cfg.funnelChestsToMain)
            }
            if (cfg.autoOpenChests) openVuotAiChests(1)
            emitState()
        } finally {
            vuotAiPreparing = false
        }
    }

    private fun isNonRetryableVaJoinError(res: JSONObject?): Boolean {
        if (res == null) return false
        val code = res.optString("code", "").trim()
        if (code == "INSUFFICIENT_KNB" || code == "NO_PAID_RUNS") return true
        val err = res.optString("error", res.optJSONObject("data")?.optString("error", "") ?: "")
        return Regex("Thiếu KNB|hết lượt|Hết 2 lượt|không đủ|INSUFFICIENT_KNB|NO_PAID_RUNS", RegexOption.IGNORE_CASE).containsMatchIn(err)
    }

    private fun checkVaPaidQuota(sn: JSONObject?, label: String): String {
        if (sn == null || !sn.optBoolean("ok", false)) return ""
        val freeLeft = if (sn.has("freeLeft") && !sn.isNull("freeLeft")) sn.optInt("freeLeft", -1) else -1
        val paidLeft = if (sn.has("paidLeft") && !sn.isNull("paidLeft")) sn.optInt("paidLeft", -1) else -1
        if (freeLeft == 0 && paidLeft == 0) {
            return "$label: hết lượt mua (0/2 Kim)"
        }
        val needsKim = freeLeft == 0 || freeLeft < 0
        if (needsKim && sn.has("knb") && !sn.isNull("knb")) {
            val knb = sn.optLong("knb", 0L)
            if (knb < 100L) return "$label ($knb/100 Kim)"
        }
        return ""
    }

    suspend fun prepareVuotAiRoom(pay: Boolean = false, force: Boolean = false, manual: Boolean = false): JSONObject {
        if (vuotAiRunning && vuotAiPhase == "active") {
            return JSONObject().put("ok", false).put("error", "Đang có lượt Vượt Ải đang chiến đấu.")
        }
        vuotAiPreparing = true
        try {
        val cfg = store.getSettings().vuotAi
        val pf = checkVuotAiPreflight(pay = pay, manual = manual)
        if (!force && !pf.optBoolean("ok", false)) {
            val issues = pf.optJSONArray("issues") ?: JSONArray()
            vuotAiLastError = issues.optString(0, "Không đạt pre-flight")
            logMsg(pf.optString("leaderId").ifBlank { null }, "⚠️ Chưa tạo được phòng Vượt Ải: $vuotAiLastError", "warn")
            emitState()
            return JSONObject().put("ok", false).put("issues", issues).put("error", vuotAiLastError)
        }
        val leaderId = pf.optString("leaderId", "")
        val memArr = pf.optJSONArray("memberIds") ?: JSONArray()
        val memberIds = (0 until memArr.length()).map { memArr.optString(it) }.filter { it.isNotEmpty() }
        if (leaderId.isEmpty() || memberIds.isEmpty()) {
            return JSONObject().put("ok", false).put("error", "Chưa cấu hình Đội trưởng/Thành viên Vượt Ải.")
        }
        vuotAiStepText = "1/3 Đang khóa AutoPilot & đưa ${memberIds.size} acc về Biện Kinh..."
        vuotAiReadyToStart = false
        vuotAiReadyCount = 0
        vuotAiExpectedCount = memberIds.size
        vuotAiMissingCount = memberIds.size
        vuotAiReadyNotifiedCode = ""
        vuotAiJoinErrors.clear()
        emitState()

        var stuckNames = mutableListOf<String>()
        val liveSnaps = mutableMapOf<String, JSONObject>()
        for (attempt in 1..3) {
            for (id in memberIds) {
                sendVuotAiOp(id, "setCfg", buildVuotAiCfgJson(cfg, id), 5_000L)
                sendVuotAiOp(id, "leaveInstances", JSONObject(), 8_000L)
            }
            delay(1200L)
            stuckNames = mutableListOf()
            for (id in memberIds) {
                val sn = sendVuotAiOp(id, "snapshot", JSONObject(), 8_000L)
                liveSnaps[id] = sn
                if (sn.optBoolean("ok", false) && sn.has("knb") && !sn.isNull("knb")) {
                    workers[id]?.knb = sn.optLong("knb", workers[id]?.knb ?: 0L)
                }
                if (sn.optBoolean("inTower", false) || sn.optBoolean("inDungeon", false)) {
                    val acc = store.getAccount(id)
                    stuckNames.add(acc?.charName?.ifBlank { acc.username } ?: id)
                }
            }
            if (stuckNames.isEmpty()) break
        }
        if (stuckNames.isNotEmpty()) {
            for (id in memberIds) sendVuotAiOp(id, "clearHold", JSONObject(), 5_000L)
            vuotAiLastError = "Chưa mở phòng vì còn acc kẹt trong Tháp/PB: ${stuckNames.joinToString(", ")}"
            vuotAiStepText = ""
            logMsg(leaderId, "⚠️ $vuotAiLastError", "warn")
            emitState()
            return JSONObject().put("ok", false).put("error", vuotAiLastError)
        }

        if (pay && !force) {
            val shortageList = mutableListOf<String>()
            for (id in memberIds) {
                val acc = store.getAccount(id)
                val rt = workers[id]
                val label = rt?.charName?.ifBlank { acc?.charName ?: acc?.username ?: id } ?: acc?.charName?.ifBlank { acc.username } ?: id
                val sn = liveSnaps[id]
                val problem = checkVaPaidQuota(sn, label)
                if (problem.isNotEmpty()) {
                    shortageList.add(problem)
                    vuotAiJoinErrors[id] = if (problem.contains("hết lượt")) "Hết lượt mua Kim hôm nay" else "Thiếu KNB (${sn?.optLong("knb", 0L) ?: 0L}/100 Kim)"
                }
            }
            if (shortageList.isNotEmpty()) {
                for (id in memberIds) sendVuotAiOp(id, "clearHold", JSONObject(), 5_000L)
                val errMsg = "Thiếu KNB / hết lượt cho VA (+100 Kim): ${shortageList.joinToString(", ")}"
                vuotAiLastError = errMsg
                vuotAiStepText = ""
                logMsg(leaderId, "⚠️ $errMsg", "warn")
                emitState()
                return JSONObject().put("ok", false).put("error", errMsg).put("missingKnb", JSONArray(shortageList))
            }
        }

        vuotAiStepText = "2/3 Đội trưởng đang mở phòng riêng tư (mã 6 số)..."
        emitState()
        val openRes = sendVuotAiOp(leaderId, "openRoom", JSONObject().put("private", true).put("pay", pay), 35_000L)
        val dataObj = openRes.optJSONObject("data")
        val code = (dataObj?.optString("code", "")?.ifBlank { dataObj.optJSONObject("room")?.optString("code", "") ?: "" }
            ?: openRes.optString("code", "")).trim()
        if (!openRes.optBoolean("ok", false) || !Regex("^\\d{6}$").matches(code)) {
            for (id in memberIds) sendVuotAiOp(id, "clearHold", JSONObject(), 5_000L)
            vuotAiLastError = openRes.optString("error", dataObj?.optString("error") ?: "Không mở được phòng Vượt Ải.")
            vuotAiStepText = ""
            logMsg(leaderId, "⚠️ Mở phòng Vượt Ải thất bại: $vuotAiLastError", "warn")
            emitState()
            return JSONObject().put("ok", false).put("error", vuotAiLastError)
        }
        var anyUsedPay = openRes.optBoolean("usedPay", false)
        vuotAiRunning = true
        vuotAiPhase = "lobby"
        vuotAiCode = code
        vuotAiStage = 0
        vuotAiMode = ""
        vuotAiPay = anyUsedPay
        vuotAiLeaderId = leaderId
        vuotAiMemberIds = memberIds
        vuotAiStartedAt = System.currentTimeMillis()
        vuotAiLastError = ""
        vuotAiReadyToStart = false
        vuotAiReadyCount = 1
        vuotAiExpectedCount = memberIds.size
        vuotAiReadyNotifiedCode = ""
        val others = memberIds.filter { it != leaderId }
        vuotAiStepText = "3/3 Mã phòng $code — đang cho ${others.size} acc phụ tự điền mã vào phòng..."
        logMsg(leaderId, "⛩️ Đã mở phòng chờ Vượt Ải mã $code (${memberIds.size} thành viên, ${if (anyUsedPay) "100 Kim" else "miễn phí"})")
        emitState()

        val failed = JSONArray()
        for (id in others) {
            var joined = false
            var lastErr = "unknown"
            for (attempt in 1..2) {
                if (attempt > 1) {
                    val preSnap = try { sendVuotAiOp(id, "snapshot", JSONObject(), 6_000L) } catch (_: Throwable) { null }
                    if (isMemberInRoom(preSnap, code)) {
                        joined = true
                        break
                    }
                }
                delay(if (attempt == 1) 1200L + kotlin.random.Random.nextLong(300L) else 1500L)
                val jr = sendVuotAiOp(id, "joinRoom", JSONObject().put("code", code).put("pay", pay), 18_000L)
                val errStr = jr.optString("error", jr.optJSONObject("data")?.optString("error", "") ?: "")
                if (jr.optBoolean("ok", false) || Regex("already|đã ở trong phòng|already_in_room", RegexOption.IGNORE_CASE).containsMatchIn(errStr)) {
                    if (jr.optBoolean("usedPay", false)) anyUsedPay = true
                    joined = true
                    break
                }
                lastErr = errStr.ifBlank { "unknown" }
                if (isNonRetryableVaJoinError(jr)) break
            }
            if (joined) {
                vuotAiJoinErrors.remove(id)
            } else {
                val acc = store.getAccount(id)
                val name = acc?.charName?.ifBlank { acc.username } ?: id
                vuotAiJoinErrors[id] = lastErr
                failed.put(JSONObject().put("id", id).put("name", name).put("error", lastErr))
                logMsg(id, "⚠️ Vào phòng $code thất bại: $lastErr", "warn")
            }
        }
        vuotAiPay = anyUsedPay
        val st = refreshVuotAiState()
        startVuotAiMonitor()
        return JSONObject().put("ok", true).put("code", code).put("pay", anyUsedPay)
            .put("failed", failed)
            .put("readyCount", st.optInt("readyCount", 0))
            .put("expectedCount", st.optInt("expectedCount", memberIds.size))
            .put("readyToStart", st.optBoolean("readyToStart", false))
        } finally {
            vuotAiPreparing = false
        }
    }

    suspend fun beginVuotAiBattle(force: Boolean = false): JSONObject {
        val st = refreshVuotAiState()
        if (st.optString("phase", "idle") != "lobby") {
            return JSONObject().put("ok", false).put("error", "Chưa có phòng chờ Vượt Ải đang mở.")
        }
        if (!force && !st.optBoolean("readyToStart", false)) {
            vuotAiLastError = "Chưa đủ thành viên sẵn sàng trong phòng (${st.optInt("readyCount", 0)}/${st.optInt("expectedCount", 0)})."
            emitState()
            return JSONObject().put("ok", false).put("error", vuotAiLastError)
        }
        val leaderId = vuotAiLeaderId.ifBlank { st.optString("leaderId", "") }
        val memberIds = vuotAiMemberIds
        val code = vuotAiCode.ifBlank { st.optString("code", "") }
        vuotAiStepText = "⚔️ Đội trưởng đang bấm Bắt đầu trận..."
        emitState()
        val startRes = sendVuotAiOp(leaderId, "startRoom", JSONObject(), 15_000L)
        if (!startRes.optBoolean("ok", false)) {
            vuotAiLastError = startRes.optString("error", "Không thể bắt đầu Vượt Ải.")
            emitState()
            return JSONObject().put("ok", false).put("error", vuotAiLastError)
        }
        vuotAiPhase = "active"
        vuotAiStartedAt = System.currentTimeMillis()
        vuotAiReadyToStart = false
        vuotAiStepText = "⚔️ Đang Vượt Ải (Mã phòng $code)"
        if (vuotAiPay) {
            val vaDate = getVnClock().vnDate
            for (id in memberIds) {
                store.recordKnbLedger(id, vaDate, JSONObject().put("vaPaidSpent", 100))
            }
        }
        for (id in memberIds) {
            sendVuotAiOp(id, "refreshNative", JSONObject(), 10_000L)
        }
        startVuotAiMonitor()
        emitState()
        return JSONObject().put("ok", true).put("code", code)
    }

    suspend fun startVuotAiRun(pay: Boolean = false, force: Boolean = false): JSONObject {
        val prep = prepareVuotAiRoom(pay = pay, force = force)
        if (!prep.optBoolean("ok", false)) return prep
        val deadline = System.currentTimeMillis() + 35_000L
        while (System.currentTimeMillis() < deadline) {
            if (!vuotAiRunning) {
                return JSONObject().put("ok", false).put("error", "Phòng chờ Vượt Ải đã bị hủy.")
            }
            val st = refreshVuotAiState()
            if (st.optBoolean("readyToStart", false)) {
                return beginVuotAiBattle(force = force)
            }
            delay(2000L)
        }
        leaveVuotAiRun()
        val errMsg = "Quá 35s vẫn chưa đủ 100% thành viên vào phòng — đã tự hủy phòng để hoàn lượt/Kim."
        vuotAiLastError = errMsg
        logMsg(null, "⚠️ [Vượt Ải] $errMsg", "warn")
        emitState()
        return JSONObject().put("ok", false).put("error", errMsg)
    }

    suspend fun recallMissingVuotAiMembers(payOverride: Boolean? = null): JSONObject {
        vuotAiPreparing = true
        try {
        val cur = refreshVuotAiState()
        val code = cur.optString("code", vuotAiCode).trim()
        if (cur.optString("phase", "idle") != "lobby" || !Regex("^\\d{6}$").matches(code)) {
            return JSONObject().put("ok", false).put("error", "Chưa có phòng chờ Vượt Ải đang mở để gọi lại.")
        }
        val usePay = payOverride ?: vuotAiPay
        val cfg = store.getSettings().vuotAi
        val memArr = cur.optJSONArray("memberIds")
        val memberIds = if (memArr != null && memArr.length() > 0) {
            (0 until memArr.length()).map { memArr.optString(it) }.filter { it.isNotEmpty() }
        } else {
            getVuotAiTeam(cfg).second
        }
        val skippedInRoom = mutableListOf<String>()
        val needSyncOnly = mutableListOf<String>()
        val missingIds = mutableListOf<String>()
        for (id in memberIds) {
            val sn = vuotAiSnapshots[id]
            when {
                isMemberReady(sn, code) -> skippedInRoom.add(id)
                isMemberInRoom(sn, code) -> needSyncOnly.add(id)
                else -> missingIds.add(id)
            }
        }
        if (needSyncOnly.isEmpty() && missingIds.isEmpty()) {
            return JSONObject().put("ok", true).put("code", code)
                .put("skipped", skippedInRoom.size).put("recalled", 0).put("failed", JSONArray())
                .put("readyCount", cur.optInt("readyCount", 0))
                .put("expectedCount", cur.optInt("expectedCount", memberIds.size))
                .put("readyToStart", cur.optBoolean("readyToStart", false))
                .put("message", "Tất cả thành viên đã ở trong phòng.")
        }
        vuotAiStepText = "📢 Đang gọi lại ${missingIds.size + needSyncOnly.size} acc chưa sẵn sàng vào phòng #$code (bỏ qua ${skippedInRoom.size} acc đã trong phòng)..."
        emitState()

        var recalled = 0
        val failed = JSONArray()
        for (id in needSyncOnly) {
            val rt = workers[id]
            if (isVuotAiOnline(rt)) {
                val sn = vuotAiSnapshots[id]
                sendVuotAiOp(id, "setCfg", buildVuotAiCfgJson(cfg, id), 5_000L)
                if (sn?.optBoolean("inTower", false) == true || sn?.optBoolean("inDungeon", false) == true) {
                    sendVuotAiOp(id, "leaveInstances", JSONObject(), 8_000L)
                }
                sendVuotAiOp(id, "refreshNative", JSONObject(), 10_000L)
                vuotAiJoinErrors.remove(id)
                recalled++
            } else {
                val acc = store.getAccount(id)
                vuotAiJoinErrors[id] = "offline"
                failed.put(JSONObject().put("id", id).put("name", acc?.charName?.ifBlank { acc.username } ?: id).put("error", "offline"))
            }
        }
        for (id in missingIds) {
            val acc = store.getAccount(id)
            val name = acc?.charName?.ifBlank { acc.username } ?: id
            val rt = workers[id]
            if (!isVuotAiOnline(rt)) {
                vuotAiJoinErrors[id] = "offline"
                failed.put(JSONObject().put("id", id).put("name", name).put("error", "offline"))
                continue
            }
            var stillStuck = false
            var lastSn: JSONObject? = null
            for (attempt in 1..3) {
                sendVuotAiOp(id, "setCfg", buildVuotAiCfgJson(cfg, id), 5_000L)
                sendVuotAiOp(id, "leaveInstances", JSONObject(), 8_000L)
                delay(1200L)
                val sn = sendVuotAiOp(id, "snapshot", JSONObject(), 8_000L)
                lastSn = sn
                if (sn.optBoolean("ok", false) && sn.has("knb") && !sn.isNull("knb")) {
                    rt?.knb = sn.optLong("knb", rt?.knb ?: 0L)
                }
                stillStuck = sn.optBoolean("inTower", false) || sn.optBoolean("inDungeon", false)
                if (!stillStuck) break
            }
            if (stillStuck) {
                val errTxt = "Còn kẹt trong Tháp/PB"
                vuotAiJoinErrors[id] = errTxt
                failed.put(JSONObject().put("id", id).put("name", name).put("error", errTxt))
                logMsg(id, "⚠️ Gọi lại phòng $code chưa xong: $errTxt", "warn")
                continue
            }
            if (usePay) {
                val quotaErr = checkVaPaidQuota(lastSn, name)
                if (quotaErr.isNotEmpty()) {
                    val shortErr = if (quotaErr.contains("hết lượt")) "Hết lượt mua Kim hôm nay" else "Thiếu KNB (${lastSn?.optLong("knb", 0L) ?: 0L}/100 Kim)"
                    vuotAiJoinErrors[id] = shortErr
                    failed.put(JSONObject().put("id", id).put("name", name).put("error", shortErr))
                    logMsg(id, "⚠️ Gọi lại phòng $code bỏ qua: $shortErr", "warn")
                    continue
                }
            }
            var ok = false
            var usedPayThis = false
            var lastErr = "unknown"
            for (attempt in 1..3) {
                delay(if (attempt == 1) 400L + kotlin.random.Random.nextLong(300L) else 900L)
                val jr = sendVuotAiOp(id, "joinRoom", JSONObject().put("code", code).put("pay", usePay), 35_000L)
                val errStr = jr.optString("error", jr.optJSONObject("data")?.optString("error", "") ?: "")
                if (jr.optBoolean("ok", false) || Regex("already|đã ở trong phòng|already_in_room", RegexOption.IGNORE_CASE).containsMatchIn(errStr)) {
                    sendVuotAiOp(id, "refreshNative", JSONObject(), 10_000L)
                    usedPayThis = jr.optBoolean("usedPay", false)
                    ok = true
                    break
                }
                lastErr = errStr.ifBlank { "unknown" }
                if (isNonRetryableVaJoinError(jr)) break
            }
            if (ok) {
                if (usePay && usedPayThis) vuotAiPay = true
                vuotAiJoinErrors.remove(id)
                recalled++
            } else {
                vuotAiJoinErrors[id] = lastErr
                failed.put(JSONObject().put("id", id).put("name", name).put("error", lastErr))
                logMsg(id, "⚠️ Gọi lại phòng $code thất bại: $lastErr", "warn")
            }
        }
        val after = refreshVuotAiState()
        startVuotAiMonitor()
        logMsg(null, "📢 [Vượt Ải] Gọi lại phòng #$code: bỏ qua ${skippedInRoom.size} acc đã trong phòng, gọi thêm $recalled/${missingIds.size + needSyncOnly.size} acc (sẵn sàng ${after.optInt("readyCount", 0)}/${after.optInt("expectedCount", 0)}).")
        emitState()
        return JSONObject().put("ok", true).put("code", code)
            .put("skipped", skippedInRoom.size).put("recalled", recalled).put("failed", failed)
            .put("readyCount", after.optInt("readyCount", 0))
            .put("expectedCount", after.optInt("expectedCount", memberIds.size))
            .put("readyToStart", after.optBoolean("readyToStart", false))
        } finally {
            vuotAiPreparing = false
        }
    }

    suspend fun joinVuotAiByCode(rawCode: String, pay: Boolean = false): JSONObject {
        val code = rawCode.trim()
        if (!Regex("^\\d{6}$").matches(code)) {
            return JSONObject().put("ok", false).put("error", "Mã phòng (mật khẩu) phải gồm đúng 6 chữ số.")
        }
        vuotAiPreparing = true
        try {
        val cfg = store.getSettings().vuotAi
        val (_, memberIds) = getVuotAiTeam(cfg)
        val onlineIds = memberIds.filter { isVuotAiOnline(workers[it]) }
        if (onlineIds.isEmpty()) {
            return JSONObject().put("ok", false).put("error", "Không có tài khoản nào đang online trong đội hình Vượt Ải.")
        }
        refreshVuotAiState()
        val alreadyIn = mutableListOf<String>()
        val toJoin = mutableListOf<String>()
        for (id in onlineIds) {
            if (isMemberReady(vuotAiSnapshots[id], code)) alreadyIn.add(id)
            else toJoin.add(id)
        }
        if (toJoin.isNotEmpty()) {
            vuotAiStepText = "Đang đưa ${toJoin.size} acc về Biện Kinh & nhập mã $code (bỏ qua ${alreadyIn.size} acc đã trong phòng)..."
            emitState()
            for (id in toJoin) {
                sendVuotAiOp(id, "setCfg", buildVuotAiCfgJson(cfg, id), 5_000L)
                sendVuotAiOp(id, "leaveInstances", JSONObject(), 8_000L)
            }
            delay(800L)
        }
        var newlyJoined = 0
        var anyUsedPay = false
        val failed = JSONArray()
        for (id in toJoin) {
            val acc = store.getAccount(id)
            val name = acc?.charName?.ifBlank { acc.username } ?: id
            val sn = vuotAiSnapshots[id]
            if (pay) {
                val quotaErr = checkVaPaidQuota(sn, name)
                if (quotaErr.isNotEmpty()) {
                    val shortErr = if (quotaErr.contains("hết lượt")) "Hết lượt mua Kim hôm nay" else "Thiếu KNB (${sn?.optLong("knb", 0L) ?: 0L}/100 Kim)"
                    vuotAiJoinErrors[id] = shortErr
                    failed.put(JSONObject().put("id", id).put("name", name).put("error", shortErr))
                    logMsg(id, "⚠️ Vào phòng $code bỏ qua: $shortErr", "warn")
                    continue
                }
            }
            var ok = false
            var lastErr = "unknown"
            for (attempt in 1..3) {
                delay(if (attempt == 1) 400L + kotlin.random.Random.nextLong(300L) else 900L)
                val jr = sendVuotAiOp(id, "joinRoom", JSONObject().put("code", code).put("pay", pay), 35_000L)
                val errStr = jr.optString("error", jr.optJSONObject("data")?.optString("error", "") ?: "")
                if (jr.optBoolean("ok", false) || Regex("already|đã ở trong phòng|already_in_room", RegexOption.IGNORE_CASE).containsMatchIn(errStr)) {
                    if (jr.optBoolean("usedPay", false)) anyUsedPay = true
                    ok = true
                    break
                }
                lastErr = errStr.ifBlank { "unknown" }
                if (isNonRetryableVaJoinError(jr)) break
            }
            if (ok) {
                vuotAiJoinErrors.remove(id)
                newlyJoined++
            } else {
                vuotAiJoinErrors[id] = lastErr
                failed.put(JSONObject().put("id", id).put("name", name).put("error", lastErr))
                logMsg(id, "⚠️ Vào phòng $code thất bại: $lastErr", "warn")
            }
        }
        val joined = alreadyIn.size + newlyJoined
        vuotAiCode = code
        if (joined > 0) {
            vuotAiPhase = "lobby"
            if (anyUsedPay) vuotAiPay = true
        }
        vuotAiStepText = "Đã vào phòng $code: $joined/${onlineIds.size} acc"
        vuotAiRunning = joined > 0
        logMsg(null, "🚪 [Vượt Ải] Đã nhập mã $code cho đội: $joined/${onlineIds.size} acc (bỏ qua ${alreadyIn.size} acc đã trong phòng).")
        refreshVuotAiState()
        if (joined > 0) startVuotAiMonitor()
        emitState()
        return JSONObject().put("ok", joined > 0).put("code", code).put("pay", anyUsedPay).put("joined", joined).put("skipped", alreadyIn.size).put("total", onlineIds.size).put("failed", failed)
        } finally {
            vuotAiPreparing = false
        }
    }

    suspend fun leaveVuotAiRun(): JSONObject {
        vuotAiMonitorJob?.cancel()
        vuotAiMonitorJob = null
        val (_, memberIds) = getVuotAiTeam()
        for (id in memberIds) {
            sendVuotAiOp(id, "leaveRoom", JSONObject(), 10_000L)
            sendVuotAiOp(id, "clearHold", JSONObject(), 5_000L)
        }
        vuotAiRunning = false
        vuotAiPhase = "idle"
        vuotAiCode = ""
        vuotAiStage = 0
        vuotAiReadyToStart = false
        vuotAiReadyCount = 0
        vuotAiMissingCount = 0
        vuotAiReadyNotifiedCode = ""
        vuotAiStepText = ""
        vuotAiJoinErrors.clear()
        logMsg(null, "⛩️ Đã rời/hủy phòng Vượt Ải cho toàn đội.")
        emitState()
        return JSONObject().put("ok", true)
    }

    suspend fun claimVuotAiXp(): JSONObject {
        val (_, memberIds) = getVuotAiTeam()
        val results = JSONArray()
        for (id in memberIds) {
            val r = sendVuotAiOp(id, "claimXp", JSONObject(), 15_000L)
            results.put(r.put("accountId", id))
        }
        logMsg(null, "⛩️ Đã gửi lệnh nhận EXP Vượt Ải cho ${results.length()} acc.")
        return JSONObject().put("ok", true).put("results", results)
    }

    suspend fun openVuotAiChests(count: Int = 1): JSONObject {
        val cfg = store.getSettings().vuotAi
        val (_, memberIds) = getVuotAiTeam()
        val qty = count.coerceIn(1, 20)
        val maxExpPct = cfg.chestMaxExpPctPerDay.coerceIn(0, 100)
        val vnDate = getVnClock().vnDate
        val results = JSONArray()
        var totalOpened = 0
        var cappedCount = 0
        for (id in memberIds) {
            val snap = vuotAiSnapshots[id]
            if (snap != null && (snap.optInt("chests", 0) <= 0 || snap.optInt("keys", 0) <= 0)) continue
            val r = sendVuotAiOp(id, "openChests", JSONObject().put("count", qty).put("maxExpPctPerDay", maxExpPct), 25_000L)
            val opened = r.optInt("opened", 0)
            totalOpened += opened
            if (r.optBoolean("stoppedByExpCap", false)) cappedCount++
            if (opened > 0) store.recordKnbLedger(id, vnDate, JSONObject().put("vaChestsOpened", opened))
            results.put(r.put("accountId", id))
        }
        val capNote = if (cappedCount > 0) " · $cappedCount acc dừng tại trần EXP ngày ($maxExpPct%)" else ""
        logMsg(null, "⛩️ Mở Rương Vượt Ải: đã mở $totalOpened rương trên ${results.length()} acc$capNote.")
        return JSONObject().put("ok", true).put("opened", totalOpened).put("cappedCount", cappedCount).put("results", results)
    }

    suspend fun unlockAndFunnelVuotAiLoot(includeChests: Boolean? = null): JSONObject {
        val cfg = store.getSettings().vuotAi
        val wantChests = includeChests ?: cfg.funnelChestsToMain
        val allEnabled = store.listAccounts().filter { it.enabled }
        val mainAcc = allEnabled.firstOrNull { it.role == "MAIN" }
        val mainName = (mainAcc?.let { workers[it.id]?.charName?.ifBlank { it.charName } ?: it.charName } ?: "").trim()
        val online = allEnabled.mapNotNull { acc ->
            val rt = workers[acc.id]
            if (isVuotAiOnline(rt)) Pair(acc, rt!!) else null
        }
        if (online.isEmpty()) return JSONObject().put("ok", true).put("unlocked", 0).put("sentVac", 0).put("sentTtch", 0).put("reason", "none_running")
        val vnDate = getVnClock().vnDate
        var unlocked = 0
        var sentVac = 0
        var sentTtch = 0
        for ((acc, rt) in online) {
            if (rt.status == "TRANSFERRING") continue
            sendVuotAiOp(acc.id, "claimAllMail", JSONObject(), 20_000L)
            val uRes = sendVuotAiOp(acc.id, "unlockAndCollectValuables", JSONObject().put("includeChests", wantChests), 20_000L)
            if (uRes.optBoolean("ok", false)) {
                unlocked += uRes.optInt("unlockedCount", 0)
                val uids = uRes.optJSONArray("transferableUids") ?: JSONArray()
                if (acc.role != "MAIN" && mainAcc != null && mainName.isNotBlank() && uids.length() > 0) {
                    val sendArr = JSONArray()
                    for (i in 0 until uids.length().coerceAtMost(10)) sendArr.put(uids.get(i))
                    val payload = JSONObject().put("toName", mainName).put("itemUids", sendArr).put("gold", 0).put("knb", 0).put("note", "do va")
                    val sr = sendVuotAiOp(acc.id, "sendItemMail", payload, 20_000L)
                    if (sr.optBoolean("ok", false)) {
                        val vq = uRes.optInt("vacQty", 0)
                        val tq = uRes.optInt("ttchQty", 0)
                        sentVac += vq
                        sentTtch += tq
                        store.recordKnbLedger(acc.id, vnDate, JSONObject().put("vaFunneledVac", vq).put("vaFunneledTtch", tq))
                        logMsg(acc.id, "🔓 [VA Loot] ${acc.username} → $mainName: tách khóa & gửi $vq Rương + $tq Hồn", "success")
                    }
                }
            }
        }
        if (mainAcc != null && (sentVac > 0 || sentTtch > 0)) {
            delay(1200L)
            claimAllOnMains()
        }
        logMsg(null, "🔓 [VA Loot] Đã tách khóa $unlocked chồng · gom về Main $sentVac Rương + $sentTtch Thiên Tứ Chi Hồn.")
        return JSONObject().put("ok", true).put("unlocked", unlocked).put("sentVac", sentVac).put("sentTtch", sentTtch)
    }

    private fun maybeTriggerVuotAiSchedule(vnClock: VnClock) {
        val cfg = store.getSettings().vuotAi
        if (!cfg.enabled || cfg.scheduleMode != "TIME" || vuotAiRunning || cfg.lastRunDate == vnClock.vnDate) return
        val m = Regex("^([01]\\d|2[0-3]):([0-5]\\d)$").matchEntire(cfg.scheduleTime.trim()) ?: return
        val tMins = m.groupValues[1].toInt() * 60 + m.groupValues[2].toInt()
        if (vnClock.curMin !in tMins..(tMins + 2)) return
        val pf = checkVuotAiPreflight(pay = false)
        if (!pf.optBoolean("ok", false)) return
        store.updateSettings(JSONObject().put("vuotAi", cfg.toJson().put("lastRunDate", vnClock.vnDate)))
        logMsg(null, "⏰ Đến giờ hẹn Vượt Ải (${cfg.scheduleTime} VN) — tự động lập phòng & xuất trận!")
        scope.launch { startVuotAiRun(pay = false) }
    }

    suspend fun runMarketShardSellScan(orderId: Long? = null, manual: Boolean = false): JSONObject {
        if (marketSellBusy) return JSONObject().put("ok", true).put("sold", 0).put("skipped", "busy")
        val allAccounts = store.listAccounts()
        val settings = store.getSettings()
        val minPrice = settings.marketSellShardMinPrice.coerceAtLeast(1)
        val exSet = settings.marketSellShardExcludeGrps.filter { it in 1..28 }.toSet()

        val candidates = allAccounts.mapNotNull { acc ->
            val rt = workers[acc.id]
            val tel = rt?.telemetry
            val inRestricted = tel != null && (tel.optBoolean("inVuotAi", false) || tel.optBoolean("vaPreparing", false) || tel.optBoolean("inWorldBossArena", false))
            if (acc.enabled && acc.autoConfig.autoSellMarketShards && rt != null && isVuotAiOnline(rt) && rt.status != "TRANSFERRING" && !inRestricted) {
                Pair(acc, rt)
            } else null
        }
        if (candidates.isEmpty()) {
            return JSONObject().put("ok", true).put("sold", 0).put("ordersFound", 0).put("reason", if (manual) "no_enabled_accounts" else "none")
        }

        marketSellBusy = true
        try {
            val now = System.currentTimeMillis()
            for ((k, exp) in claimedMarketOrderIds.entries) {
                if (exp <= now) claimedMarketOrderIds.remove(k)
            }

            var rawOrders = JSONArray()
            for ((acc, _) in candidates) {
                val payload = JSONObject().apply { if (orderId != null && orderId > 0L) put("orderId", orderId) }
                val res = sendVuotAiOp(acc.id, "marketFetchShardOrders", payload, 12_000L)
                if (res.optBoolean("ok", false)) {
                    rawOrders = res.optJSONArray("orders") ?: JSONArray()
                    break
                }
            }

            data class MktOrder(val id: Long, val name: String, val count: Int, val price: Int, val unitPrice: Double, val buyerName: String)
            val validOrders = mutableListOf<MktOrder>()
            for (i in 0 until rawOrders.length()) {
                val ord = rawOrders.optJSONObject(i) ?: continue
                val id = ord.optLong("id", 0L)
                val name = ord.optString("name", "").trim()
                val count = ord.optInt("count", 0).coerceAtLeast(1)
                val price = ord.optInt("price", 0)
                if (id <= 0L || name.isEmpty() || price <= 0) continue
                val unitPrice = price.toDouble() / count.toDouble()
                if (unitPrice < minPrice.toDouble()) continue
                if ((claimedMarketOrderIds[id] ?: 0L) > now) continue
                val grp = resolveHkmpSetGrp(JSONObject().put("name", name))
                if (grp <= 0 || grp in exSet) continue
                validOrders.add(MktOrder(id, name, count, price, unitPrice, ord.optString("buyerName", "")))
            }
            validOrders.sortWith(compareByDescending<MktOrder> { it.unitPrice }.thenByDescending { it.price }.thenBy { it.id })

            if (validOrders.isEmpty()) {
                if (manual) logMsg(null, "🛒 [Bán mảnh Chợ] Quét ${rawOrders.length()} đơn — không có đơn nào đạt ≥ ${minPrice} KNB/mảnh & ngoài danh sách ngoại trừ.", "info")
                return JSONObject().put("ok", true).put("sold", 0).put("ordersFound", rawOrders.length()).put("validOrders", 0)
            }

            val invMap = LinkedHashMap<String, Pair<AccountRecord, JSONObject>>()
            for ((acc, _) in candidates) {
                val inv = sendVuotAiOp(acc.id, "marketGetShardInv", JSONObject(), 8_000L)
                if (inv.optBoolean("ok", false) && !inv.optBoolean("restricted", false) && !inv.optBoolean("frozen", false)) {
                    invMap[acc.id] = Pair(acc, inv)
                }
            }

            var sold = 0
            var earnedNet = 0
            for (ord in validOrders) {
                var bestAcc: AccountRecord? = null
                var bestScore = -1
                for ((accId, pair) in invMap) {
                    val rt = workers[accId]
                    if (rt?.status == "TRANSFERRING") continue
                    val info = pair.second.optJSONObject("shards")?.optJSONObject(ord.name) ?: continue
                    val loose = info.optInt("loose", 0).coerceAtLeast(0)
                    val packs = info.optJSONArray("packs") ?: JSONArray()
                    var packSum = 0
                    var hasExact = false
                    for (pi in 0 until packs.length()) {
                        val c = packs.optJSONObject(pi)?.optInt("count", 0) ?: 0
                        packSum += c.coerceAtLeast(0)
                        if (c == ord.count) hasExact = true
                    }
                    val totalHave = loose + packSum
                    if (totalHave < ord.count) continue
                    val score = (if (hasExact) 1_000_000 else 0) + totalHave
                    if (score > bestScore) {
                        bestScore = score
                        bestAcc = pair.first
                    }
                }
                val chosenAcc = bestAcc ?: continue
                claimedMarketOrderIds[ord.id] = System.currentTimeMillis() + 90_000L
                val fillPayload = JSONObject()
                    .put("id", ord.id)
                    .put("name", ord.name)
                    .put("count", ord.count)
                    .put("price", ord.price)
                val fillRes = sendVuotAiOp(chosenAcc.id, "marketFillShardOrder", fillPayload, 35_000L)
                if (fillRes.optBoolean("ok", false)) {
                    sold++
                    val fee = kotlin.math.ceil(ord.price * 3.0 / 100.0).toInt()
                    val net = ord.price - fee
                    earnedNet += net
                    val cname = chosenAcc.charName.ifBlank { chosenAcc.username }
                    logMsg(chosenAcc.id, "💰 [Bán mảnh Chợ] $cname bán ${ord.count}× ${ord.name} cho ${ord.buyerName.ifBlank { "người mua" }} → +$net KNB (sau phí 3%)", "success")
                    invMap.remove(chosenAcc.id)
                } else {
                    val errMsg = fillRes.optString("error", "fill_failed")
                    logMsg(chosenAcc.id, "⚠️ [Bán mảnh Chợ] Không bán được đơn #${ord.id} (${ord.name} ×${ord.count}): $errMsg", "warn")
                }
            }
            return JSONObject().put("ok", true).put("sold", sold).put("earnedNet", earnedNet).put("ordersFound", rawOrders.length()).put("validOrders", validOrders.size)
        } finally {
            marketSellBusy = false
        }
    }

    override fun onDestroy() {
        instance = null
        vuotAiMonitorJob?.cancel()
        unregisterNetworkCallback()
        try { unregisterReceiver(inspectClosedReceiver) } catch (_: Throwable) {}
        mainHandler.removeCallbacksAndMessages(null)
        socksBridge.stopAll()
        server?.stop()
        server = null
        releaseWakeLocks()
        scope.cancel()
        try { ipcThread.quitSafely() } catch (_: Throwable) {}
        super.onDestroy()
    }
}
