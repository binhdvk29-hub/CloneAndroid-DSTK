package com.volam.cloneandroid.core

import com.volam.cloneandroid.data.AccountRecord
import com.volam.cloneandroid.data.AppSettings
import com.volam.cloneandroid.data.AutoConfig
import com.volam.cloneandroid.data.MAX_ACCOUNTS_PER_IP
import com.volam.cloneandroid.data.ProxyGroup
import com.volam.cloneandroid.data.WorkerRuntimeState
import com.volam.cloneandroid.data.normNoAccent
import org.json.JSONArray
import org.json.JSONObject
import java.util.Calendar
import java.util.TimeZone

val BOSS_HK_SLOTS_MIN = intArrayOf(12 * 60, 22 * 60)
const val BOSS_HK_DURATION_MIN = 30
const val TOWER_SAMPLE_MS = 3 * 60_000L

fun getTowerSampleMs(absFloor: Int = 0): Long = when {
    absFloor >= 3000 -> 10 * 60_000L
    absFloor >= 1000 -> 6 * 60_000L
    else -> TOWER_SAMPLE_MS
}
const val TOWER_EVAL_MIN_AGE_MS = 24 * 60 * 60 * 1000L
const val TOWER_MIN_SPEED_GAIN_RATIO = 1.15
const val TOWER_MIN_SPEED_GAIN_ABS = 0.5
const val TOWER_PROTECT_FLOOR = 900
const val TOWER_SLOW_COOLDOWN_MS = 10 * 60_000L

fun accountWantsTower(account: AccountRecord?): Boolean {
    val ac = account?.autoConfig ?: return false
    return ac.thapNeDon || ac.afterDailyMode == "tower" || (ac.afterDailyEnabled && ac.thap && !ac.afterDailyFarm)
}

fun accountNeedsPhase1Daily(account: AccountRecord?, vnDate: String): Boolean {
    if (account == null || !account.enabled) return false
    if (account.autoConfig.thapNeDon) return false
    return account.dailyProgress.farmDoneDate != vnDate
}

data class VnClock(
    val vnDate: String,
    val curMin: Int,
    val hour: Int,
    val minute: Int
)

data class BossHkWindow(
    val active: Boolean,
    val phase: String, // PREP | FIGHT | IDLE
    val slotMin: Int = 0,
    val slotId: String = "",
    val label: String = "",
    val minutesRemaining: Int = 0,
    val nextSlotMin: Int = 0,
    val nextLabel: String = "",
    val minutesUntilNext: Int = 0
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("active", active)
        put("phase", phase)
        put("slotMin", slotMin)
        put("slotId", slotId)
        put("label", label)
        put("minutesRemaining", minutesRemaining)
        put("nextSlotMin", nextSlotMin)
        put("nextLabel", nextLabel)
        put("minutesUntilNext", minutesUntilNext)
    }
}

data class IpGuardResult(
    val allowed: Boolean,
    val current: Int,
    val cap: Int,
    val reason: String = ""
)

data class GroupShiftPlan(
    val groupId: String,
    val groupName: String,
    val proxyUrl: String,
    val cap: Int,
    val totalAccounts: Int,
    val needsRotation: Boolean,
    val rotationEnabled: Boolean,
    val shifts: List<List<AccountRecord>>,
    val pinnedMains: List<AccountRecord>,
    val overflowCount: Int = 0
)

data class FarmDoneEval(
    val done: Boolean,
    val phase1Done: Boolean = false,
    val reason: String,
    val waitingFor: List<String> = emptyList()
)

data class TowerSpeedEvalEntry(
    val fpm: Double,
    val rank: Int,
    val totalRanked: Int,
    val tier: String,
    val label: String
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("fpm", fpm)
        put("rank", rank)
        put("totalRanked", totalRanked)
        put("tier", tier)
        put("label", label)
    }
}

data class TowerSpeedEvaluation(
    val evalReady: Boolean,
    val earliestMeasureAt: Long,
    val hoursUntilReady: Int,
    val measuredCount: Int,
    val byAccountId: Map<String, TowerSpeedEvalEntry>
)

data class BossSpeedEvalEntry(
    val avgSec: Int,
    val rank: Int,
    val totalRanked: Int,
    val tier: String,
    val label: String
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("avgSec", avgSec)
        put("rank", rank)
        put("totalRanked", totalRanked)
        put("tier", tier)
        put("label", label)
    }
}

data class BossSpeedEvaluation(
    val evalReady: Boolean,
    val measuredCount: Int,
    val byAccountId: Map<String, BossSpeedEvalEntry>
)

fun computeBossSpeedEvaluation(accounts: List<AccountRecord>): BossSpeedEvaluation {
    val enabled = accounts.filter { it.enabled }
    val ranked = mutableListOf<Pair<AccountRecord, Int>>()
    for (acc in enabled) {
        val avg = acc.dailyProgress.bossAvgSec.coerceAtLeast(0)
        if (avg > 0) ranked.add(acc to avg)
    }
    ranked.sortBy { it.second }
    val totalRanked = ranked.size
    val byId = LinkedHashMap<String, BossSpeedEvalEntry>()
    val fastCut = if (totalRanked <= 2) 1 else maxOf(1, kotlin.math.round(totalRanked / 3.0).toInt())
    val slowCut = if (totalRanked <= 1) 0 else if (totalRanked == 2) 1 else maxOf(1, kotlin.math.round(totalRanked / 3.0).toInt())

    for (i in ranked.indices) {
        val (acc, avgSec) = ranked[i]
        val rank = i + 1
        val tier: String
        val prefix: String
        if (rank <= fastCut) {
            tier = "FAST"; prefix = "🚀 Nhanh"
        } else if (slowCut > 0 && rank > totalRanked - slowCut) {
            tier = "SLOW"; prefix = "🐢 Chậm"
        } else {
            tier = "MEDIUM"; prefix = "⚡ TB"
        }
        val pinMark = if (acc.keepRunningAfterDaily) "📌 " else ""
        byId[acc.id] = BossSpeedEvalEntry(
            avgSec = avgSec,
            rank = rank,
            totalRanked = totalRanked,
            tier = tier,
            label = "$pinMark$prefix #$rank (~${avgSec}s)"
        )
    }
    return BossSpeedEvaluation(evalReady = totalRanked > 0, measuredCount = totalRanked, byAccountId = byId)
}

fun computeTowerSpeedEvaluation(
    accounts: List<AccountRecord>,
    vnDate: String,
    nowMs: Long = System.currentTimeMillis()
): TowerSpeedEvaluation {
    val towerAccounts = accounts.filter { it.enabled && accountWantsTower(it) }
    var earliestMeasureAt = 0L
    val ranked = mutableListOf<Pair<AccountRecord, Double>>()

    for (acc in towerAccounts) {
        val dp = acc.dailyProgress
        val fpm = dp.towerSpeedFpm.coerceAtLeast(0.0)
        val firstAt = dp.towerFirstMeasureAt.coerceAtLeast(0L)
        if (firstAt > 0L && (earliestMeasureAt == 0L || firstAt < earliestMeasureAt)) {
            earliestMeasureAt = firstAt
        }
        if (fpm > 0.0) {
            ranked.add(acc to fpm)
        }
    }

    val evalReady = ranked.isNotEmpty()
    ranked.sortByDescending { it.second }
    val totalRanked = ranked.size
    val byId = LinkedHashMap<String, TowerSpeedEvalEntry>()
    val fastCut = if (totalRanked <= 2) 1 else maxOf(1, kotlin.math.round(totalRanked / 3.0).toInt())
    val slowCut = if (totalRanked <= 1) 0 else if (totalRanked == 2) 1 else maxOf(1, kotlin.math.round(totalRanked / 3.0).toInt())

    for (i in ranked.indices) {
        val (acc, fpm) = ranked[i]
        val rank = i + 1
        val tier: String
        val prefix: String
        if (rank <= fastCut) {
            tier = "FAST"; prefix = "🚀 Nhanh"
        } else if (slowCut > 0 && rank > totalRanked - slowCut) {
            tier = "SLOW"; prefix = "🐢 Chậm"
        } else {
            tier = "MEDIUM"; prefix = "⚡ TB"
        }
        val pinMark = if (acc.keepRunningAfterDaily) "📌 " else ""
        byId[acc.id] = TowerSpeedEvalEntry(fpm = fpm, rank = rank, totalRanked = totalRanked, tier = tier, label = "$pinMark$prefix #$rank (${fpm}t/p)")
    }

    return TowerSpeedEvaluation(
        evalReady = evalReady,
        earliestMeasureAt = earliestMeasureAt,
        hoursUntilReady = 0,
        measuredCount = totalRanked,
        byAccountId = byId
    )
}

data class QueuedStartItem(
    val account: AccountRecord,
    val mailSweepOnly: Boolean
)

data class DynamicQueuePlan(
    val toStart: List<QueuedStartItem>,
    val remainingTodayCount: Int,
    val inTowerPhase: Boolean = false
)

data class TowerSwapItem(
    val stopAccount: AccountRecord,
    val startAccount: AccountRecord,
    val stopFpm: Double,
    val startFpm: Double,
    val isProbe: Boolean
)

data class TowerSwapPlan(
    val swaps: List<TowerSwapItem>
)

data class BossWavePlan(
    val effectiveMode: String,
    val globalBossCap: Int,
    val doneCount: Int,
    val pendingCount: Int,
    val totalEnabled: Int,
    val pendingQueueIds: List<String> = emptyList(),
    val toStop: List<AccountRecord>,
    val toStart: List<AccountRecord>
)

private fun formatHHMM(totalMin: Int): String {
    val m = ((totalMin % (24 * 60)) + (24 * 60)) % (24 * 60)
    val hh = (m / 60).toString().padStart(2, '0')
    val mm = (m % 60).toString().padStart(2, '0')
    return "$hh:$mm"
}

fun getVnClock(nowMs: Long = System.currentTimeMillis()): VnClock {
    val cal = Calendar.getInstance(TimeZone.getTimeZone("UTC"))
    cal.timeInMillis = nowMs + 7L * 3600_000L
    val year = cal.get(Calendar.YEAR)
    val month = cal.get(Calendar.MONTH) + 1
    val day = cal.get(Calendar.DAY_OF_MONTH)
    val hour = cal.get(Calendar.HOUR_OF_DAY)
    val minute = cal.get(Calendar.MINUTE)
    return VnClock(
        vnDate = "$year-$month-$day",
        curMin = hour * 60 + minute,
        hour = hour,
        minute = minute
    )
}

fun normalizeSlotId(slotId: String?): String {
    val raw = (slotId ?: "").trim()
    if (raw.isEmpty()) return ""
    val parts = raw.split('_')
    if (parts.size != 2) return raw
    val segs = parts[0].split('-').map { it.toIntOrNull() }
    val minVal = parts[1].toIntOrNull()
    if (segs.size == 3 && segs.all { it != null } && minVal != null) {
        return "${segs[0]}-${segs[1]}-${segs[2]}_$minVal"
    }
    return raw
}

fun getBossHkWindow(
    nowMs: Long = System.currentTimeMillis(),
    prepMinutes: Int = 3,
    durationMinutes: Int = BOSS_HK_DURATION_MIN
): BossHkWindow {
    val prep = prepMinutes.coerceAtLeast(0)
    val dur = durationMinutes.coerceAtLeast(1)
    val clk = getVnClock(nowMs)

    for (slotMin in BOSS_HK_SLOTS_MIN) {
        val prepStart = slotMin - prep
        val end = slotMin + dur
        if (clk.curMin in prepStart until end) {
            return BossHkWindow(
                active = true,
                phase = if (clk.curMin < slotMin) "PREP" else "FIGHT",
                slotMin = slotMin,
                slotId = "${clk.vnDate}_$slotMin",
                label = formatHHMM(slotMin),
                minutesRemaining = end - clk.curMin
            )
        }
    }

    val nextToday = BOSS_HK_SLOTS_MIN.firstOrNull { it > clk.curMin }
    val nextSlotMin = nextToday ?: BOSS_HK_SLOTS_MIN[0]
    val untilMin = if (nextToday != null) (nextToday - clk.curMin) else ((24 * 60 - clk.curMin) + BOSS_HK_SLOTS_MIN[0])
    return BossHkWindow(
        active = false,
        phase = "IDLE",
        nextSlotMin = nextSlotMin,
        nextLabel = formatHHMM(nextSlotMin),
        minutesUntilNext = untilMin
    )
}

fun buildShiftPlan(
    accounts: List<AccountRecord>,
    proxyGroups: List<ProxyGroup>,
    settings: AppSettings
): Map<String, GroupShiftPlan> {
    val globalCap = settings.maxAccountsPerIp.coerceIn(1, MAX_ACCOUNTS_PER_IP)
    val rotationEnabled = settings.shiftRotationEnabled
    val groupsById = proxyGroups.associateBy { it.id }

    val byProxy = LinkedHashMap<String, MutableList<AccountRecord>>()
    for (g in proxyGroups) byProxy[g.id] = mutableListOf()
    for (acc in accounts) {
        if (!acc.enabled) continue
        val pid = if (groupsById.containsKey(acc.proxyGroupId)) acc.proxyGroupId else "direct"
        byProxy.getOrPut(pid) { mutableListOf() }.add(acc)
    }

    val plan = LinkedHashMap<String, GroupShiftPlan>()
    for ((groupId, list) in byProxy.entries) {
        val g = groupsById[groupId]
        val gName = g?.name ?: groupId
        val gUrl = g?.proxyUrl ?: ""
        val cap = (g?.maxOnline ?: globalCap).coerceAtMost(globalCap).coerceIn(1, MAX_ACCOUNTS_PER_IP)
        val mains = list.filter { it.role == "MAIN" }
        val clones = list.filter { it.role != "MAIN" }

        if (list.size <= cap) {
            plan[groupId] = GroupShiftPlan(
                groupId = groupId,
                groupName = gName,
                proxyUrl = gUrl,
                cap = cap,
                totalAccounts = list.size,
                needsRotation = false,
                rotationEnabled = rotationEnabled,
                shifts = if (list.isNotEmpty()) listOf(list) else emptyList(),
                pinnedMains = mains
            )
            continue
        }

        val keepClones = clones.filter { it.keepRunningAfterDaily }
        val normalClones = clones.filter { !it.keepRunningAfterDaily }
        val pinCandidates = mains + keepClones
        val pinnedMains = if (normalClones.isNotEmpty()) pinCandidates.take((cap - 1).coerceAtLeast(0)) else pinCandidates.take(cap)
        val rotatable = normalClones + pinCandidates.drop(pinnedMains.size)
        val slotPerShift = (cap - pinnedMains.size).coerceAtLeast(1)

        if (!rotationEnabled) {
            val single = pinnedMains + rotatable.take(slotPerShift)
            plan[groupId] = GroupShiftPlan(
                groupId = groupId,
                groupName = gName,
                proxyUrl = gUrl,
                cap = cap,
                totalAccounts = list.size,
                needsRotation = true,
                rotationEnabled = false,
                shifts = listOf(single),
                pinnedMains = pinnedMains,
                overflowCount = list.size - single.size
            )
            continue
        }

        val bucketMap = sortedMapOf<Int, MutableList<AccountRecord>>()
        val autoQueue = mutableListOf<AccountRecord>()
        for (acc in rotatable) {
            if (acc.shiftGroup > 0) {
                val b = bucketMap.getOrPut(acc.shiftGroup) { mutableListOf() }
                if (b.size < slotPerShift) b.add(acc) else autoQueue.add(acc)
            } else {
                autoQueue.add(acc)
            }
        }
        val rawBatches = bucketMap.values.toMutableList()
        for (batch in autoQueue.chunked(slotPerShift)) {
            rawBatches.add(batch.toMutableList())
        }
        val shifts = rawBatches.map { pinnedMains + it }
        plan[groupId] = GroupShiftPlan(
            groupId = groupId,
            groupName = gName,
            proxyUrl = gUrl,
            cap = cap,
            totalAccounts = list.size,
            needsRotation = true,
            rotationEnabled = true,
            shifts = shifts,
            pinnedMains = pinnedMains
        )
    }
    return plan
}

fun canStartAccountOnIp(
    targetAccount: AccountRecord,
    runningAccounts: List<AccountRecord>,
    proxyGroups: List<ProxyGroup>,
    settings: AppSettings
): IpGuardResult {
    val globalCap = settings.maxAccountsPerIp.coerceIn(1, MAX_ACCOUNTS_PER_IP)
    val pid = targetAccount.proxyGroupId.ifBlank { "direct" }
    val g = proxyGroups.find { it.id == pid }
    val cap = (g?.maxOnline ?: globalCap).coerceAtMost(globalCap).coerceIn(1, MAX_ACCOUNTS_PER_IP)
    val onlineSameIp = runningAccounts.count {
        it.id != targetAccount.id && it.proxyGroupId.ifBlank { "direct" } == pid
    }
    if (onlineSameIp >= cap) {
        return IpGuardResult(
            allowed = false,
            current = onlineSameIp,
            cap = cap,
            reason = "Nhóm IP \"${g?.name ?: pid}\" đã đủ $onlineSameIp/$cap acc online (giới hạn game <= 2 acc/IP)."
        )
    }
    return IpGuardResult(allowed = true, current = onlineSameIp, cap = cap)
}

fun isDaTauRequiredNow(ac: AutoConfig, nowMs: Long = System.currentTimeMillis()): Boolean {
    if (ac.daTauScheduleEnabled) {
        val m = Regex("^([01]\\d|2[0-3]):([0-5]\\d)$").matchEntire(ac.daTauScheduleTime.trim())
        val targetMin = if (m != null) {
            m.groupValues[1].toInt() * 60 + m.groupValues[2].toInt()
        } else {
            8 * 60
        }
        val cal = java.util.Calendar.getInstance(java.util.TimeZone.getTimeZone("GMT+7")).apply {
            timeInMillis = nowMs
        }
        val curMin = cal.get(java.util.Calendar.HOUR_OF_DAY) * 60 + cal.get(java.util.Calendar.MINUTE)
        return curMin >= targetMin
    }
    return ac.dt
}

fun evaluateAccountFarmDone(
    account: AccountRecord,
    runtime: WorkerRuntimeState?,
    settings: AppSettings,
    vnDate: String,
    nowMs: Long = System.currentTimeMillis(),
    deferTower: Boolean = false
): FarmDoneEval {
    val wantsTower = accountWantsTower(account)
    val onlyTower = account.autoConfig.thapNeDon
    val afterTower = !onlyTower && (account.autoConfig.afterDailyMode == "tower" || (account.autoConfig.afterDailyEnabled && account.autoConfig.thap && !account.autoConfig.afterDailyFarm))
    val towerDonePersisted = account.dailyProgress.towerDoneDate == vnDate

    if (account.dailyProgress.farmDoneDate.isNotEmpty() && account.dailyProgress.farmDoneDate == vnDate) {
        if (!wantsTower || towerDonePersisted || deferTower) {
            return FarmDoneEval(done = true, phase1Done = true, reason = "ALREADY_DONE", waitingFor = emptyList())
        }
        if (runtime == null || runtime.status != "RUNNING" || !runtime.autoInstalled) {
            return FarmDoneEval(done = false, phase1Done = true, reason = "NOT_READY")
        }
        val startedAtTower = runtime.startedAt ?: return FarmDoneEval(done = false, phase1Done = true, reason = "SETTLING")
        val maxMsTower = settings.maxMinutesPerAccount.coerceAtLeast(15) * 60_000L
        if ((nowMs - startedAtTower) >= maxMsTower) {
            return FarmDoneEval(done = true, phase1Done = true, reason = "TIMEOUT", waitingFor = emptyList())
        }
        val telTower = runtime.telemetry
        if ((nowMs - startedAtTower) < 60_000L || !telTower.has("dtDone")) {
            return FarmDoneEval(done = false, phase1Done = true, reason = "SETTLING")
        }
        return if (telTower.optBoolean("towerDone", false)) {
            FarmDoneEval(done = true, phase1Done = true, reason = "TOWER_COMPLETE", waitingFor = emptyList())
        } else {
            FarmDoneEval(done = false, phase1Done = true, reason = "TOWER_CLIMBING", waitingFor = listOf("Leo Tháp"))
        }
    }
    if (runtime == null || runtime.status != "RUNNING" || !runtime.autoInstalled) {
        return FarmDoneEval(done = false, phase1Done = false, reason = "NOT_READY")
    }

    val startedAt = runtime.startedAt ?: return FarmDoneEval(done = false, phase1Done = false, reason = "SETTLING")
    val maxMs = settings.maxMinutesPerAccount.coerceAtLeast(15) * 60_000L
    if ((nowMs - startedAt) >= maxMs) {
        return FarmDoneEval(done = true, phase1Done = false, reason = "TIMEOUT", waitingFor = emptyList())
    }

    val tel = runtime.telemetry
    if ((nowMs - startedAt) < 60_000L || !tel.has("dtDone")) {
        return FarmDoneEval(done = false, phase1Done = false, reason = "SETTLING")
    }

    if (deferTower && onlyTower) {
        return FarmDoneEval(done = true, phase1Done = true, reason = "DEFER_ONLY_TOWER", waitingFor = emptyList())
    }

    val ac = account.autoConfig
    val needsTower = onlyTower || afterTower

    val levelVal = if (tel.has("level") && !tel.isNull("level")) tel.optInt("level", 0) else 0
    val lowLevel = levelVal in 1 until 20

    val dtOk = onlyTower || !isDaTauRequiredNow(ac, nowMs) || lowLevel || tel.optBoolean("dtDone", false) || tel.optString("daTauQuest", "").contains("(Xong)")
    val pbServerConfirmed = tel.optBoolean("pbServerConfirmed", false)
    val pbRem = tel.optInt("pbRem", 0)
    val pbOk = onlyTower || !ac.pb || lowLevel || (
        if (pbServerConfirmed) (tel.optBoolean("pbDone", false) && pbRem <= 0)
        else tel.optBoolean("pbDone", false)
    )

    val knbCap = ac.knbMua.coerceIn(0, 1000)
    val knbServerConfirmed = tel.optBoolean("knbServerConfirmed", false)
    val knbRemNull = !tel.has("knbRem") || tel.isNull("knbRem")
    val knbRemZero = !knbRemNull && tel.optInt("knbRem", 1) == 0
    val hasAffordableField = tel.has("knbAffordable") && !tel.isNull("knbAffordable")
    val settledForAffordable = knbServerConfirmed || tel.optBoolean("knbSynced", false) || (nowMs - startedAt) >= 120_000L
    val cantAffordSynced = if (hasAffordableField) {
        tel.optInt("knbAffordable", 0) <= 0 && settledForAffordable
    } else {
        settledForAffordable && tel.has("goldNow") && !tel.isNull("goldNow") && tel.optLong("goldNow", Long.MAX_VALUE) < 10_000L
    }
    val smartTgdState = tel.optString("smartTgdState", "")
    val tgdHeldNextCycle = ac.theGiaoDich && smartTgdState == "HOLD_NEXT_CYCLE"
    val tgdWaitNoon = ac.theGiaoDich && smartTgdState == "WAIT_NOON"
    val knbOk = if (knbServerConfirmed) {
        onlyTower ||
            knbCap == 0 ||
            lowLevel ||
            tgdHeldNextCycle ||
            tel.optInt("knbDone", 0) >= knbCap ||
            knbRemZero ||
            (hasAffordableField && tel.optInt("knbAffordable", 0) <= 0)
    } else {
        onlyTower ||
            knbCap == 0 ||
            lowLevel ||
            tgdHeldNextCycle ||
            tel.optBoolean("knbFlagDone", false) ||
            tel.optInt("knbDone", 0) >= knbCap ||
            knbRemZero ||
            cantAffordSynced
    }

    val needsDhb = !onlyTower && ac.doiNguyenLieu.any { normNoAccent(it).contains("dai hong bao") }
    val evServerConfirmed = tel.optBoolean("evServerConfirmed", false)
    val dhbExchangedOk = if (evServerConfirmed) {
        !needsDhb ||
            !tel.optBoolean("evActive", true) ||
            tel.optInt("dhbDone", 0) >= 1 ||
            tel.optBoolean("evAllDone", false) ||
            tel.optString("daiHongBao", "").startsWith("1/")
    } else {
        !needsDhb ||
            tel.optInt("dhbDone", 0) >= 1 ||
            tel.optBoolean("evAllDone", false) ||
            tel.optBoolean("dhbUnavailable", false) ||
            tel.optString("daiHongBao", "").startsWith("1/")
    }
    val dhbInBag = tel.optInt("dhbInBag", 0)
    val dhbOpenedOk = onlyTower || !ac.dungDaiHongBao || dhbInBag == 0
    val ldOk = onlyTower || !ac.lienDau || lowLevel || tel.optBoolean("lienDauDone", false)
    val tbkOk = onlyTower || !ac.tbk || lowLevel || tel.optBoolean("tbkDone", false)
    val stOk = onlyTower || !ac.st || lowLevel || tel.optBoolean("stDone", false)
    val quaOk = onlyTower || !ac.qua || (!tel.has("quaDone") || tel.optBoolean("quaDone", true))
    val khanOk = onlyTower || !ac.khan || lowLevel || (!tel.has("khanDone") || tel.optBoolean("khanDone", true))

    val phase1Done = dtOk && pbOk && knbOk && dhbExchangedOk && dhbOpenedOk && ldOk && tbkOk && stOk && quaOk && khanOk
    val effectiveNeedTower = needsTower && !deferTower
    val towerOk = !effectiveNeedTower || towerDonePersisted || tel.optBoolean("towerDone", false)

    if (tgdWaitNoon && dtOk && pbOk && dhbExchangedOk && ldOk && tbkOk && stOk && quaOk && khanOk) {
        return FarmDoneEval(done = true, phase1Done = false, reason = "DEFER_TGD_12H", waitingFor = listOf("Chờ TGD 12:00"))
    }

    val tbkRemMin = tel.optInt("tbkRemMin", 0)
    val stLb = tel.optInt("stLb", 0)
    val waitingFor = mutableListOf<String>()
    if (!dtOk) waitingFor.add("DT")
    if (!pbOk) waitingFor.add(if (pbRem > 0) "PB (còn $pbRem)" else "PB")
    if (!knbOk) waitingFor.add("KNB")
    if (!dhbExchangedOk) waitingFor.add("ĐHB")
    if (!dhbOpenedOk) waitingFor.add(if (dhbInBag > 0) "Mở ĐHB ($dhbInBag)" else "Mở ĐHB")
    if (!ldOk) waitingFor.add("Liên Đấu")
    if (!tbkOk) waitingFor.add(if (tbkRemMin > 0) "TBK (${tbkRemMin}p)" else "TBK")
    if (!stOk) waitingFor.add(if (stLb > 0) "Sát Thủ ($stLb LB)" else "Sát Thủ")
    if (!quaOk) waitingFor.add("Quà")
    if (!khanOk) waitingFor.add("Khấn")
    if (!towerOk) waitingFor.add("Leo Tháp")

    return if (waitingFor.isEmpty()) {
        val completeReason = when {
            deferTower && afterTower -> "DAILY_COMPLETE_DEFER_TOWER"
            needsTower -> "TOWER_COMPLETE"
            else -> "COMPLETE"
        }
        FarmDoneEval(done = true, phase1Done = phase1Done, reason = completeReason, waitingFor = emptyList())
    } else {
        val reason = if (phase1Done && afterTower && !towerOk && !deferTower) "TOWER_CLIMBING" else "IN_PROGRESS"
        FarmDoneEval(done = false, phase1Done = phase1Done, reason = reason, waitingFor = waitingFor)
    }
}

fun hasIncompleteServerConfirmedDaily(account: AccountRecord, tel: JSONObject, nowMs: Long = System.currentTimeMillis()): List<String> {
    if (!tel.has("dtDone")) return emptyList()
    val ac = account.autoConfig
    if (ac.thapNeDon) return emptyList()
    val levelVal = if (tel.has("level") && !tel.isNull("level")) tel.optInt("level", 0) else 0
    val lowLevel = levelVal in 1 until 20
    val reasons = mutableListOf<String>()

    if (isDaTauRequiredNow(ac, nowMs) && !lowLevel && !tel.optBoolean("dtDone", true) && !tel.optString("daTauQuest", "").contains("(Xong)")) {
        reasons.add("DT (${tel.optString("daTauQuest", "")})")
    }
    val pbRem = tel.optInt("pbRem", 0)
    if (ac.pb && !lowLevel && tel.optBoolean("pbServerConfirmed", false) && (!tel.optBoolean("pbDone", false) || pbRem > 0)) {
        reasons.add(if (pbRem > 0) "PB (còn $pbRem)" else "PB")
    }
    val knbCap = ac.knbMua.coerceIn(0, 1000)
    val knbDone = tel.optInt("knbDone", 0)
    val knbRem = if (tel.has("knbRem") && !tel.isNull("knbRem")) tel.optInt("knbRem", 1) else 1
    val knbAffOk = !tel.has("knbAffordable") || tel.isNull("knbAffordable") || tel.optInt("knbAffordable", 1) > 0
    if (knbCap > 0 && !lowLevel && tel.optBoolean("knbServerConfirmed", false) && knbDone < knbCap && knbRem > 0 && knbAffOk) {
        reasons.add("KNB ($knbDone/$knbCap)")
    }
    val needsDhb = ac.doiNguyenLieu.any { normNoAccent(it).contains("dai hong bao") }
    if (needsDhb && tel.optBoolean("evServerConfirmed", false) && tel.optBoolean("evActive", false) &&
        tel.optInt("dhbDone", 0) < 1 && !tel.optBoolean("evAllDone", false)) {
        reasons.add("ĐHB (0/1)")
    }
    val dhbInBag = tel.optInt("dhbInBag", 0)
    if (ac.dungDaiHongBao && tel.optBoolean("dhbBagServerConfirmed", false) && dhbInBag > 0) {
        reasons.add("Mở ĐHB ($dhbInBag)")
    }
    if (ac.tbk && !lowLevel && tel.optBoolean("tbkServerConfirmed", false) && !tel.optBoolean("tbkDone", false)) {
        val tbkRemMin = tel.optInt("tbkRemMin", 0)
        reasons.add(if (tbkRemMin > 0) "TBK (${tbkRemMin}p)" else "TBK")
    }
    if (ac.st && !lowLevel && !tel.optBoolean("stDone", false) && tel.optInt("stLb", 0) > 0) {
        reasons.add("Sát Thủ (${tel.optInt("stLb", 0)} LB)")
    }
    if (ac.lienDau && !lowLevel && !tel.optBoolean("lienDauDone", false) && tel.optInt("lienDauRem", 0) > 0) {
        reasons.add("Liên Đấu (${tel.optInt("lienDauRem", 0)})")
    }
    return reasons
}

data class EffectiveTopology(
    val accounts: List<AccountRecord>,
    val proxyGroups: List<ProxyGroup>,
    val effectiveGroupByAccountId: Map<String, String>,
    val effectiveProxyNameByAccountId: Map<String, String>
)

fun buildEffectiveTopology(
    accounts: List<AccountRecord>,
    proxyGroups: List<ProxyGroup>,
    runningEffectiveGroupById: Map<String, String> = emptyMap(),
    settings: AppSettings = AppSettings()
): EffectiveTopology {
    val capPerIp = settings.maxAccountsPerIp.coerceIn(1, MAX_ACCOUNTS_PER_IP)
    fun getPoolCap(g: ProxyGroup?): Int = (g?.maxOnline ?: capPerIp).coerceIn(0, capPerIp)

    val byId = proxyGroups.associateBy { it.id }
    val extraPools = proxyGroups.filter { it.id != "direct" && it.autoPool && it.proxyUrl.isNotBlank() && getPoolCap(it) > 0 }
    val poolIds = listOf("direct") + extraPools.map { it.id }
    val poolCapById = poolIds.associateWith { id -> getPoolCap(byId[id]) }

    val effectiveGroupByAccountId = HashMap<String, String>()
    val effectiveProxyNameByAccountId = HashMap<String, String>()
    val poolCount = poolIds.associateWith { 0 }.toMutableMap()
    val unassignedDirect = ArrayList<AccountRecord>()

    for (acc in accounts) {
        val rawPid = acc.proxyGroupId.ifBlank { "direct" }
        val isDirectOrMissing = rawPid == "direct" || !byId.containsKey(rawPid)
        if (!isDirectOrMissing) {
            effectiveGroupByAccountId[acc.id] = rawPid
            effectiveProxyNameByAccountId[acc.id] = byId[rawPid]?.name ?: rawPid
            continue
        }
        val stickyId = runningEffectiveGroupById[acc.id]
        if (!stickyId.isNullOrBlank() && byId.containsKey(stickyId) && (poolCapById[stickyId] ?: 0) > 0) {
            effectiveGroupByAccountId[acc.id] = stickyId
            effectiveProxyNameByAccountId[acc.id] = byId[stickyId]?.name ?: stickyId
            if (acc.enabled) poolCount[stickyId] = (poolCount[stickyId] ?: 0) + 1
            continue
        }
        if (!acc.enabled || extraPools.isEmpty()) {
            effectiveGroupByAccountId[acc.id] = "direct"
            effectiveProxyNameByAccountId[acc.id] = byId["direct"]?.name ?: "IP Gốc"
            if (acc.enabled) poolCount["direct"] = (poolCount["direct"] ?: 0) + 1
            continue
        }
        unassignedDirect.add(acc)
    }

    if (unassignedDirect.isNotEmpty()) {
        val ordered = unassignedDirect.withIndex().sortedWith(
            compareBy<IndexedValue<AccountRecord>>(
                { if (it.value.role == "MAIN") 0 else if (it.value.keepRunningAfterDaily) 1 else 2 },
                { it.index }
            )
        ).map { it.value }

        val eligibleOverflowPools = poolIds.filter { (poolCapById[it] ?: 0) > 0 }
        for (acc in ordered) {
            var chosen = ""
            for (pid in eligibleOverflowPools) {
                if ((poolCount[pid] ?: 0) < (poolCapById[pid] ?: 0)) {
                    chosen = pid
                    break
                }
            }
            if (chosen.isEmpty()) {
                chosen = eligibleOverflowPools.minByOrNull { pid ->
                    (poolCount[pid] ?: 0).toDouble() / (poolCapById[pid] ?: 1).coerceAtLeast(1).toDouble()
                } ?: "direct"
            }
            poolCount[chosen] = (poolCount[chosen] ?: 0) + 1
            effectiveGroupByAccountId[acc.id] = chosen
            effectiveProxyNameByAccountId[acc.id] = byId[chosen]?.name ?: chosen
        }
    }

    val effectiveAccounts = accounts.map { acc ->
        val effId = effectiveGroupByAccountId[acc.id] ?: "direct"
        if (effId == acc.proxyGroupId) acc else acc.copy(proxyGroupId = effId)
    }
    return EffectiveTopology(
        accounts = effectiveAccounts,
        proxyGroups = proxyGroups,
        effectiveGroupByAccountId = effectiveGroupByAccountId,
        effectiveProxyNameByAccountId = effectiveProxyNameByAccountId
    )
}

fun selectNextAccountsForDynamicQueue(
    accounts: List<AccountRecord>,
    runningIds: Set<String>,
    pausedIds: Set<String> = emptySet(),
    proxyGroups: List<ProxyGroup>,
    settings: AppSettings,
    vnDate: String,
    pendingMainMailSweep: Boolean = false,
    towerSlowCooldownUntil: Map<String, Long> = emptyMap(),
    ipCooldownUntil: Map<String, Long> = emptyMap(),
    nowMs: Long = System.currentTimeMillis(),
    ignoreGroupCap: Boolean = false,
    manualPausedIds: Set<String> = emptySet()
): DynamicQueuePlan {
    val globalMaxPerIp = settings.maxAccountsPerIp.coerceIn(1, MAX_ACCOUNTS_PER_IP)
    val globalCap = if (settings.maxConcurrentTabs > 0) settings.maxConcurrentTabs else Int.MAX_VALUE
    val groupsById = proxyGroups.associateBy { it.id }

    val activeIds = runningIds + pausedIds
    val onlineByGroup = mutableMapOf<String, Int>()
    var totalOnline = 0
    for (acc in accounts) {
        if (!activeIds.contains(acc.id)) continue
        totalOnline++
        val pid = if (groupsById.containsKey(acc.proxyGroupId)) acc.proxyGroupId else "direct"
        onlineByGroup[pid] = (onlineByGroup[pid] ?: 0) + 1
    }

    val remainingTodayCount = accounts.count { !manualPausedIds.contains(it.id) && accountNeedsPhase1Daily(it, vnDate) }
    val evalInfo = computeTowerSpeedEvaluation(accounts, vnDate, nowMs)
    val inTowerPhase = remainingTodayCount == 0
    val isKeepAll = settings.schedulerMode == "KEEP_ALL_RUNNING"
    val vnClock = getVnClock(nowMs)
    val eligibleIdle = accounts.filter {
        if (!it.enabled || activeIds.contains(it.id) || manualPausedIds.contains(it.id)) return@filter false
        if ((ipCooldownUntil[it.id] ?: 0L) > nowMs) return@filter false
        val defUntil = it.dailyProgress.tgdDeferredUntilMs
        if (!isKeepAll && !it.keepRunningAfterDaily && defUntil > nowMs) return@filter false
        true
    }
    val seen = HashSet<String>()
    val ordered = mutableListOf<QueuedStartItem>()

    // 1. MAIN missing charName & not done today first
    for (acc in eligibleIdle) {
        if (acc.role == "MAIN" && acc.charName.isEmpty() && acc.dailyProgress.farmDoneDate != vnDate) {
            seen.add(acc.id)
            ordered.add(QueuedStartItem(acc, mailSweepOnly = false))
        }
    }
    // 2. Option 1: Keep-running accounts reopen FIRST
    for (acc in eligibleIdle) {
        if (seen.contains(acc.id)) continue
        if (acc.keepRunningAfterDaily) {
            seen.add(acc.id)
            ordered.add(QueuedStartItem(acc, mailSweepOnly = false))
        }
    }
    // 3. Phase 1: Any enabled account not yet farmDone today (excluding Only-Tower)
    // Trước 12:00 trưa: ưu tiên acc đang có Thẻ GD còn hạn của hôm trước chạy trước
    val phase1Pool = eligibleIdle.withIndex()
        .filter { (_, acc) -> !seen.contains(acc.id) && accountNeedsPhase1Daily(acc, vnDate) }
    val sortedPhase1 = if (vnClock.curMin < 720) {
        phase1Pool.sortedWith(
            compareBy<IndexedValue<AccountRecord>>(
                { if (it.value.dailyProgress.tgdUntilMs > nowMs + 120_000L) 0 else 1 },
                { it.index }
            )
        )
    } else phase1Pool
    for (item in sortedPhase1) {
        seen.add(item.value.id)
        ordered.add(QueuedStartItem(item.value, mailSweepOnly = false))
    }
    // 4. Pending MAIN mail sweep
    if (pendingMainMailSweep) {
        for (acc in eligibleIdle) {
            if (seen.contains(acc.id)) continue
            if (acc.role == "MAIN") {
                seen.add(acc.id)
                ordered.add(QueuedStartItem(acc, mailSweepOnly = true))
            }
        }
    }
    // 5. Phase 2 (Cuốn chiếu liên tục): nạp thẳng acc Leo Tháp vào slot trống không cần chờ các acc khác xong Pha 1
    fun towerRankScore(acc: AccountRecord): Double {
        val fpm = acc.dailyProgress.towerSpeedFpm
        val measuredDate = acc.dailyProgress.towerSpeedDate
        return when {
            fpm > 0.0 -> fpm
            measuredDate.isEmpty() -> Double.POSITIVE_INFINITY
            else -> 0.0
        }
    }
    val towerCandidates = eligibleIdle.withIndex()
        .filter { (_, acc) -> !seen.contains(acc.id) && accountWantsTower(acc) && acc.dailyProgress.towerDoneDate != vnDate }
        .sortedWith { a, b ->
            val coolA = if ((towerSlowCooldownUntil[a.value.id] ?: 0L) > nowMs) 1 else 0
            val coolB = if ((towerSlowCooldownUntil[b.value.id] ?: 0L) > nowMs) 1 else 0
            if (coolA != coolB) return@sortedWith coolA - coolB
            if (evalInfo.evalReady) {
                val sA = towerRankScore(a.value)
                val sB = towerRankScore(b.value)
                if (sA != sB) return@sortedWith sB.compareTo(sA)
            }
            a.index - b.index
        }
    for (item in towerCandidates) {
        seen.add(item.value.id)
        ordered.add(QueuedStartItem(item.value, mailSweepOnly = false))
    }
    // 6. KEEP_ALL_RUNNING: lấp đầy toàn bộ các acc đang bật còn lại (trừ manualPausedIds) tới trần IP & tab máy
    if (isKeepAll) {
        for (acc in eligibleIdle) {
            if (seen.contains(acc.id)) continue
            seen.add(acc.id)
            ordered.add(QueuedStartItem(acc, mailSweepOnly = false))
        }
    }

    val toStart = mutableListOf<QueuedStartItem>()
    for (item in ordered) {
        if (totalOnline >= globalCap) break
        val pid = if (groupsById.containsKey(item.account.proxyGroupId)) item.account.proxyGroupId else "direct"
        val groupCap = (groupsById[pid]?.maxOnline ?: globalMaxPerIp).coerceAtMost(globalMaxPerIp).coerceIn(1, MAX_ACCOUNTS_PER_IP)
        val cur = onlineByGroup[pid] ?: 0
        if (!ignoreGroupCap && cur >= groupCap) continue
        toStart.add(item)
        totalOnline++
        onlineByGroup[pid] = cur + 1
    }

    return DynamicQueuePlan(toStart = toStart, remainingTodayCount = remainingTodayCount, inTowerPhase = inTowerPhase)
}

fun selectTowerSpeedSwapPlan(
    accounts: List<AccountRecord>,
    runningAccounts: List<AccountRecord>,
    runtimesById: Map<String, WorkerRuntimeState>,
    pausedIds: Set<String> = emptySet(),
    proxyGroups: List<ProxyGroup>,
    settings: AppSettings,
    vnDate: String,
    towerSlowCooldownUntil: Map<String, Long> = emptyMap(),
    nowMs: Long = System.currentTimeMillis()
): TowerSwapPlan {
    if (settings.schedulerMode == "KEEP_ALL_RUNNING") {
        return TowerSwapPlan(emptyList())
    }
    val evalInfo = computeTowerSpeedEvaluation(accounts, vnDate, nowMs)
    if (!evalInfo.evalReady) {
        return TowerSwapPlan(emptyList())
    }

    val globalMaxPerIp = settings.maxAccountsPerIp.coerceIn(1, MAX_ACCOUNTS_PER_IP)
    val groupsById = proxyGroups.associateBy { it.id }
    val runningIds = runningAccounts.map { it.id }.toSet()
    val activeIds = runningIds + pausedIds

    val onlineByGroup = mutableMapOf<String, Int>()
    for (acc in accounts) {
        if (!activeIds.contains(acc.id)) continue
        val pid = if (groupsById.containsKey(acc.proxyGroupId)) acc.proxyGroupId else "direct"
        onlineByGroup[pid] = (onlineByGroup[pid] ?: 0) + 1
    }

    data class ChalCandidate(val acc: AccountRecord, val idx: Int, val fpm: Double, val isUnmeasured: Boolean)
    val waitingChallengers = accounts.withIndex()
        .filter { (_, acc) ->
            acc.enabled &&
                !activeIds.contains(acc.id) &&
                accountWantsTower(acc) &&
                acc.dailyProgress.towerDoneDate != vnDate &&
                (towerSlowCooldownUntil[acc.id] ?: 0L) <= nowMs
        }
        .map { (idx, acc) ->
            val fpm = acc.dailyProgress.towerSpeedFpm
            val isUnmeasured = fpm <= 0.0 && acc.dailyProgress.towerSpeedDate.isEmpty()
            ChalCandidate(acc, idx, fpm, isUnmeasured)
        }
        .filter { it.fpm > 0.0 || it.isUnmeasured }
        .sortedWith { a, b ->
            if (a.isUnmeasured != b.isUnmeasured) return@sortedWith if (a.isUnmeasured) -1 else 1
            if (a.fpm != b.fpm) return@sortedWith b.fpm.compareTo(a.fpm)
            a.idx - b.idx
        }

    if (waitingChallengers.isEmpty()) return TowerSwapPlan(emptyList())

    data class SlowRunner(val acc: AccountRecord, val rt: WorkerRuntimeState, val fpm: Double, val pid: String)
    val slowRunning = mutableListOf<SlowRunner>()
    for (acc in runningAccounts) {
        if (pausedIds.contains(acc.id) || acc.keepRunningAfterDaily) continue
        if (!accountWantsTower(acc) || acc.dailyProgress.towerDoneDate == vnDate) continue
        val rt = runtimesById[acc.id] ?: continue
        if (rt.status != "RUNNING" || rt.finishingOut) continue
        if (!rt.towerSampleReady || rt.towerLiveFpm < 0.0) continue
        if (rt.towerLatestFloor >= TOWER_PROTECT_FLOOR) continue
        val tFloor = rt.telemetry.optInt("towerFloor", rt.towerAbsFloor).coerceAtLeast(rt.towerAbsFloor)
        val tHpPct = rt.telemetry.optInt("towerEnemyHpPct", -1)
        if (rt.telemetry.optBoolean("inTower", false) && tFloor >= 1000 && tHpPct in 1..79) continue
        val pid = if (groupsById.containsKey(acc.proxyGroupId)) acc.proxyGroupId else "direct"
        slowRunning.add(SlowRunner(acc, rt, rt.towerLiveFpm, pid))
    }

    if (slowRunning.isEmpty()) return TowerSwapPlan(emptyList())
    slowRunning.sortBy { it.fpm }

    val swaps = mutableListOf<TowerSwapItem>()
    val usedSlowIds = HashSet<String>()
    var probeUsed = false

    for (chal in waitingChallengers) {
        val chalPid = if (groupsById.containsKey(chal.acc.proxyGroupId)) chal.acc.proxyGroupId else "direct"
        val chalCap = (groupsById[chalPid]?.maxOnline ?: globalMaxPerIp).coerceAtMost(globalMaxPerIp).coerceIn(1, MAX_ACCOUNTS_PER_IP)
        val chalGroupHasSpace = (onlineByGroup[chalPid] ?: 0) < chalCap

        val matchSlow = slowRunning.firstOrNull { s ->
            if (usedSlowIds.contains(s.acc.id)) return@firstOrNull false
            if (s.pid != chalPid && !chalGroupHasSpace) return@firstOrNull false
            if (chal.isUnmeasured) {
                if (probeUsed) return@firstOrNull false
                val elapsedMs = if (s.rt.towerMeasureStartAt > 0L) (nowMs - s.rt.towerMeasureStartAt) else 0L
                elapsedMs >= 5 * 60_000L || s.fpm < 2.0
            } else {
                chal.fpm >= s.fpm * TOWER_MIN_SPEED_GAIN_RATIO && (chal.fpm - s.fpm) >= TOWER_MIN_SPEED_GAIN_ABS
            }
        } ?: continue

        usedSlowIds.add(matchSlow.acc.id)
        if (chal.isUnmeasured) probeUsed = true
        onlineByGroup[matchSlow.pid] = ((onlineByGroup[matchSlow.pid] ?: 1) - 1).coerceAtLeast(0)
        onlineByGroup[chalPid] = (onlineByGroup[chalPid] ?: 0) + 1
        swaps.add(
            TowerSwapItem(
                stopAccount = matchSlow.acc,
                startAccount = chal.acc,
                stopFpm = matchSlow.fpm,
                startFpm = chal.fpm,
                isProbe = chal.isUnmeasured
            )
        )
    }

    return TowerSwapPlan(swaps)
}

fun selectBossHkWavePlan(
    accounts: List<AccountRecord>,
    runningAccounts: List<AccountRecord>,
    pausedIds: Set<String> = emptySet(),
    proxyGroups: List<ProxyGroup>,
    settings: AppSettings,
    bossWindow: BossHkWindow,
    vnDate: String,
    timedOutIds: Set<String> = emptySet(),
    manualPausedIds: Set<String> = emptySet()
): BossWavePlan {
    val groupsById = proxyGroups.associateBy { it.id }
    val enabled = accounts.filter { it.enabled && !manualPausedIds.contains(it.id) }
    val activeGroupsCount = enabled.map { if (groupsById.containsKey(it.proxyGroupId)) it.proxyGroupId else "direct" }.toSet().size

    val effectiveMode = when (settings.bossHkMode) {
        "AUTO" -> if (activeGroupsCount > 1) "ALL_GROUPS_BURST" else "RELAY_WAVE"
        "RELAY_WAVE", "ALL_GROUPS_BURST" -> settings.bossHkMode
        else -> "RELAY_WAVE"
    }

    val baseMaxTabs = settings.maxConcurrentTabs
    val burstMax = settings.bossHkBurstMaxTabs.coerceAtLeast(4)
    val globalBossCap = if (effectiveMode == "ALL_GROUPS_BURST" || settings.smartScale8to16) {
        maxOf(if (baseMaxTabs > 0) baseMaxTabs else MAX_ACCOUNTS_PER_IP, burstMax)
    } else {
        if (baseMaxTabs > 0) baseMaxTabs else MAX_ACCOUNTS_PER_IP
    }

    val targetSlot = normalizeSlotId(bossWindow.slotId)
    fun hasClearedSlot(acc: AccountRecord): Boolean {
        if (targetSlot.isEmpty() || acc.dailyProgress.bossHkKillsDate != vnDate) return false
        return acc.dailyProgress.bossHkSlotsDone.any { normalizeSlotId(it) == targetSlot }
    }
    fun killsToday(acc: AccountRecord): Int =
        if (acc.dailyProgress.bossHkKillsDate == vnDate) acc.dailyProgress.bossHkKillsToday else 0

    var doneCount = 0
    var pendingCount = 0
    for (acc in enabled) {
        if (hasClearedSlot(acc)) doneCount++ else pendingCount++
    }

    val runningIds = runningAccounts.map { it.id }.toSet()
    val activeIds = runningIds + pausedIds

    val pendingIdle = enabled.withIndex()
        .filter { (_, acc) -> !activeIds.contains(acc.id) && !hasClearedSlot(acc) }
        .sortedWith { a, b ->
            val tDiff = (if (timedOutIds.contains(a.value.id)) 1 else 0) - (if (timedOutIds.contains(b.value.id)) 1 else 0)
            if (tDiff != 0) return@sortedWith tDiff
            val kDiff = killsToday(a.value) - killsToday(b.value)
            if (kDiff != 0) return@sortedWith kDiff
            val pinA = if (a.value.keepRunningAfterDaily) 0 else 1
            val pinB = if (b.value.keepRunningAfterDaily) 0 else 1
            if (pinA != pinB) return@sortedWith pinA - pinB
            if (!a.value.keepRunningAfterDaily && !b.value.keepRunningAfterDaily) {
                val sA = a.value.dailyProgress.bossAvgSec.coerceAtLeast(0)
                val sB = b.value.dailyProgress.bossAvgSec.coerceAtLeast(0)
                if (sA != sB) return@sortedWith sA - sB
            }
            a.index - b.index
        }
        .map { it.value }

    val pendingGroupsNeedSlot = pendingIdle.map {
        if (groupsById.containsKey(it.proxyGroupId)) it.proxyGroupId else "direct"
    }.toSet()

    val totalCurrentOnline = runningAccounts.size + accounts.count { !runningIds.contains(it.id) && pausedIds.contains(it.id) }
    val globalNeedSlots = pendingIdle.isNotEmpty() && totalCurrentOnline >= globalBossCap

    val toStop = mutableListOf<AccountRecord>()
    if (pendingIdle.isNotEmpty()) {
        val doneRunning = runningAccounts
            .filter { !pausedIds.contains(it.id) && hasClearedSlot(it) }
            .sortedBy { if (it.keepRunningAfterDaily) 1 else 0 }
        for (rAcc in doneRunning) {
            val pid = if (groupsById.containsKey(rAcc.proxyGroupId)) rAcc.proxyGroupId else "direct"
            if (pendingGroupsNeedSlot.contains(pid) || globalNeedSlots) {
                toStop.add(rAcc)
            }
        }
    }

    val stopIds = toStop.map { it.id }.toSet()
    val simulatedOnline = accounts.filter {
        !stopIds.contains(it.id) && (runningIds.contains(it.id) || pausedIds.contains(it.id))
    }.toMutableList()

    val toStart = mutableListOf<AccountRecord>()
    for (acc in pendingIdle) {
        if (simulatedOnline.size >= globalBossCap) break
        val guard = canStartAccountOnIp(acc, simulatedOnline, proxyGroups, settings)
        if (!guard.allowed) continue
        toStart.add(acc)
        simulatedOnline.add(acc)
    }

    return BossWavePlan(
        effectiveMode = effectiveMode,
        globalBossCap = globalBossCap,
        doneCount = doneCount,
        pendingCount = pendingCount,
        totalEnabled = enabled.size,
        pendingQueueIds = pendingIdle.map { it.id },
        toStop = toStop,
        toStart = toStart
    )
}

fun computeQueueOrderPreviewJson(
    accounts: List<AccountRecord>,
    runningIds: Set<String>,
    pausedIds: Set<String> = emptySet(),
    timedOutIds: Set<String> = emptySet(),
    proxyGroups: List<ProxyGroup>,
    settings: AppSettings,
    bossWindow: BossHkWindow,
    vnDate: String,
    pendingMainMailSweep: Boolean = false,
    towerSlowCooldownUntil: Map<String, Long> = emptyMap(),
    nowMs: Long = System.currentTimeMillis(),
    manualPausedIds: Set<String> = emptySet()
): JSONObject {
    val towerEval = computeTowerSpeedEvaluation(accounts, vnDate, nowMs)
    val bossEval = computeBossSpeedEvaluation(accounts)
    val dynPlan = selectNextAccountsForDynamicQueue(
        accounts = accounts,
        runningIds = runningIds,
        pausedIds = pausedIds,
        manualPausedIds = manualPausedIds,
        proxyGroups = proxyGroups,
        settings = settings.copy(maxConcurrentTabs = 0),
        vnDate = vnDate,
        pendingMainMailSweep = pendingMainMailSweep,
        towerSlowCooldownUntil = towerSlowCooldownUntil,
        nowMs = nowMs,
        ignoreGroupCap = true
    )
    val dailyQueue = JSONArray()
    for (item in dynPlan.toStart) {
        val a = item.account
        val isPhase2Tower = !a.keepRunningAfterDaily && !accountNeedsPhase1Daily(a, vnDate) && accountWantsTower(a)
        val groupTag = when {
            a.role == "MAIN" && item.mailSweepOnly -> "MAIN_MAIL"
            a.keepRunningAfterDaily -> "PINNED"
            isPhase2Tower -> "TOWER"
            settings.schedulerMode == "KEEP_ALL_RUNNING" && !accountNeedsPhase1Daily(a, vnDate) -> "KEEP_ALL"
            else -> "DAILY"
        }
        dailyQueue.put(JSONObject().apply {
            put("id", a.id)
            put("username", a.username)
            put("charName", a.charName)
            put("sectShort", a.sectShort)
            put("role", a.role)
            put("keepRunning", a.keepRunningAfterDaily)
            put("groupTag", groupTag)
            put("towerTier", towerEval.byAccountId[a.id]?.toJson() ?: JSONObject.NULL)
        })
    }

    val runningAccs = accounts.filter { runningIds.contains(it.id) && !pausedIds.contains(it.id) }
    val bossPlan = selectBossHkWavePlan(
        accounts = accounts,
        runningAccounts = runningAccs,
        pausedIds = pausedIds,
        manualPausedIds = manualPausedIds,
        proxyGroups = proxyGroups,
        settings = settings,
        bossWindow = bossWindow,
        vnDate = vnDate,
        timedOutIds = timedOutIds
    )
    val accMap = accounts.associateBy { it.id }
    val bossQueue = JSONArray()
    for (id in bossPlan.pendingQueueIds) {
        val a = accMap[id] ?: continue
        bossQueue.put(JSONObject().apply {
            put("id", a.id)
            put("username", a.username)
            put("charName", a.charName)
            put("sectShort", a.sectShort)
            put("role", a.role)
            put("keepRunning", a.keepRunningAfterDaily)
            put("bossTier", bossEval.byAccountId[a.id]?.toJson() ?: JSONObject.NULL)
        })
    }

    return JSONObject().apply {
        put("dailyQueue", dailyQueue)
        put("bossQueue", bossQueue)
    }
}
