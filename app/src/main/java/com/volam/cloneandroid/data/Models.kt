package com.volam.cloneandroid.data

import org.json.JSONArray
import org.json.JSONObject
import java.net.URLDecoder
import java.text.Normalizer
import java.util.UUID

const val DEFAULT_GAME_URL = "https://volamidle.vn/"
const val MAX_ACCOUNTS_PER_IP = 2
const val MAX_WORKER_SLOTS = 8
const val DEFAULT_GITHUB_REPO = "binhdvk29-hub/CloneAndroid-DSTK"

data class AutoConfig(
    val on: Boolean = true,
    val theGiaoDich: Boolean = false,
    val theGiaoDichPendingPush: Boolean = false,
    val dt: Boolean = true,
    val ldtMua: Boolean = true,
    val k2k: Int = 0,
    val pd: Boolean = true,
    val st: Boolean = true,
    val lbMua: Int = 0,
    val knbMua: Int = 0,
    val knbGiu: Int = 0,
    val qua: Boolean = true,
    val khan: Boolean = true,
    val ttl: Boolean = true,
    val ttlMua: Boolean = false,
    val tt2: Boolean = true,
    val tt2Mua: Boolean = false,
    val pb: Boolean = true,
    val wb: Boolean = false,
    val afterDailyEnabled: Boolean = true,
    val afterDailyFarm: Boolean = true,
    val farmMap: String = "Mạc Bắc Thảo Nguyên",
    val thap: Boolean = false,
    val thapAfterMode: String = "AUTO",
    val thapNeDon: Boolean = false,
    val thapNeDonStyle: String = "AUTO",
    val thapOrbitSpeed: String = "FAST",
    val thapMainSkill: String = "",
    val qht: Boolean = false,
    val qhtMua: Boolean = false,
    val tbkTinVat: Boolean = false,
    val bangLbdt: Boolean = false,
    val bangPd: Boolean = false,
    val doiNguyenLieu: List<String> = emptyList(),
    val dungDaiHongBao: Boolean = true,
    val tbk: Boolean = true,
    val stUseMax: Int = 0,
    val onlyTowerHetAction: String = "FARM",
    val onlyTowerStMax: Int = 0,
    val afterTowerHetAction: String = "FARM",
    val afterTowerStMax: Int = 0,
    val lienDau: Boolean = false,
    val lienDauMua: Int = 0,
    val uyThacWhenOut: Boolean = false,
    val treoMayToiManHinh: Boolean = true,
    val autoApplyGamePrefs: Boolean = true,
    val autoSellJunk: Boolean = true,
    val preferredServer: String = "",
    val characterSlot: Int = 0,
    val doDailyGifts: Boolean = true,
    val doQuestHelper: Boolean = true,
    val daTauScheduleEnabled: Boolean = false,
    val daTauScheduleTime: String = "08:00",
    val doDungeon: Boolean = true,
    val doWeeklyBoss: Boolean = false,
    val doWorldBossHk: Boolean = true,
    val doFieldGoldBoss: Boolean = true,
    val doAssassinBoat: Boolean = true,
    val satDailyLimit: Int = 20,
    val autoUseLdt: Boolean = true,
    val useQtyLdt: Int = 0,
    val autoBuyLdt: Boolean = false,
    val buyQtyLdt: Int = 1,
    val autoFinishStuckDt: Boolean = false,
    val autoBuyKnbQty: Int = 0,
    val autoRewards: Boolean = true,
    val autoClaimMail: Boolean = true,
    val farmAutoByLevel: Boolean = true,
    val farmSmartMap: Boolean = false,
    val farmBenchmark: Boolean = false,
    val towerKiteMode: String = "auto",
    val towerAntiStuck: Boolean = true,
    val towerStuckCooldownMin: Int = 10,
    val towerDailyLimit: Int = 500,
    val towerAfterLimitMode: String = "farm",
    val autoTowerEase: Boolean = false,
    val autoSellMarketShards: Boolean = false,
    val autoSellTown: Boolean = false,
    val sellSharedGoldSets: List<String> = emptyList(),
    val autoExchangeGoldSets: Boolean = true,
    val exchangeGoldSets: List<String> = listOf("kim_phong", "thien_hoang", "dinh_quoc"),
    val evChristmasCheckIn: Boolean = true,
    val evChristmasEscort: Boolean = true,
    val evChristmasBoss: Boolean = true,
    val evChristmasTree: Boolean = true,
    val evChristmasTreeHonor: Boolean = true,
    val evChristmasShopItems: List<String> = emptyList(),
    val evChristmasContribute: Boolean = false,
    val evChristmasContributeTarget: Int = 0,
    val evSeasonalExchange: Boolean = false,
    val evDongSonEnabled: Boolean = false,
    val evDongSonMaxBoxes: Int = 8,
    val evGhHarvestEnabled: Boolean = false,
    val evGhAutoPlant: Boolean = false,
    val evGhHarvestMode: String = "free",
    val evGhFreeWaitFull: Boolean = false,
    val evGhKnbTiers: List<Int> = emptyList(),
    val evGhKnbShard: String = "",
    val evGhKnbFallbackFree: Boolean = true,
    val evGhAutoTasks: Boolean = false,
    val evGhAutoUpgrade: Boolean = false,
    val evGhUpgradeUseRare: Boolean = false,
    val evGhGateUnlocked: Boolean = false,
    val tkcEnabled: Boolean = false,
    val tkcAutoEnter: Boolean = true,
    val tkcAutoBuy: Boolean = false,
    val tkcMaxTicketsPerDay: Int = 1,
    val tkcMinKnbKeep: Int = 500,
    val tkcStopAfterWeekGoal: Boolean = false,
    val afterDailyMode: String = "farm",
    val farmZone: Int = 0,
    val farmAlt: Int = 0,
    val mainSkillName: String = "",
    val targetPriority: String = "near",
    val antiLagCorner: Boolean = true,
    val antiLagDelaySec: Int = 12,
    val autoUseTt: Boolean = true,
    val autoUseTtsp: Boolean = true,
    val autoUseQht: Boolean = false,
    val autoBuyTt: Boolean = false,
    val autoBuyTtsp: Boolean = false,
    val autoBuyQht: Boolean = false,
    val buyQtyTt: Int = 1,
    val buyQtyTtsp: Int = 1,
    val buyQtyQht: Int = 1,
    val ensureAutoCombat: Boolean = true,
    val autoCloseIdleSec: Int = 300,
    val autoRide: Boolean = false
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("on", on)
        put("theGiaoDich", theGiaoDich)
        put("theGiaoDichPendingPush", theGiaoDichPendingPush)
        put("dt", dt)
        put("ldtMua", ldtMua)
        put("k2k", k2k)
        put("pd", pd)
        put("st", st)
        put("lbMua", lbMua)
        put("knbMua", knbMua)
        put("knbGiu", knbGiu)
        put("qua", qua)
        put("khan", khan)
        put("ttl", ttl)
        put("ttlMua", ttlMua)
        put("tt2", tt2)
        put("tt2Mua", tt2Mua)
        put("pb", pb)
        put("wb", wb)
        put("afterDailyEnabled", afterDailyEnabled)
        put("afterDailyFarm", afterDailyFarm)
        put("farmMap", farmMap)
        put("thap", thap)
        put("thapAfterMode", thapAfterMode)
        put("thapNeDon", thapNeDon)
        put("thapNeDonStyle", thapNeDonStyle)
        put("thapOrbitSpeed", thapOrbitSpeed)
        put("thapMainSkill", thapMainSkill)
        put("qht", qht)
        put("qhtMua", qhtMua)
        put("tbkTinVat", tbkTinVat)
        put("bangLbdt", bangLbdt)
        put("bangPd", bangPd)
        put("doiNguyenLieu", JSONArray(doiNguyenLieu))
        put("dungDaiHongBao", dungDaiHongBao)
        put("tbk", tbk)
        put("stUseMax", stUseMax)
        put("onlyTowerHetAction", onlyTowerHetAction)
        put("onlyTowerStMax", onlyTowerStMax)
        put("afterTowerHetAction", afterTowerHetAction)
        put("afterTowerStMax", afterTowerStMax)
        put("lienDau", lienDau)
        put("lienDauMua", lienDauMua)
        put("uyThacWhenOut", uyThacWhenOut)
        put("treoMayToiManHinh", treoMayToiManHinh)
        put("autoApplyGamePrefs", autoApplyGamePrefs)
        put("autoSellJunk", autoSellJunk)
        put("preferredServer", preferredServer)
        put("characterSlot", characterSlot)
        put("doDailyGifts", doDailyGifts)
        put("doQuestHelper", doQuestHelper)
        put("daTauScheduleEnabled", daTauScheduleEnabled)
        put("daTauScheduleTime", daTauScheduleTime)
        put("doDungeon", doDungeon)
        put("doWeeklyBoss", doWeeklyBoss)
        put("doWorldBossHk", doWorldBossHk)
        put("doFieldGoldBoss", doFieldGoldBoss)
        put("doAssassinBoat", doAssassinBoat)
        put("satDailyLimit", if (satDailyLimit == 40) 40 else 20)
        put("autoUseLdt", autoUseLdt)
        put("useQtyLdt", useQtyLdt)
        put("autoBuyLdt", autoBuyLdt)
        put("buyQtyLdt", buyQtyLdt)
        put("autoFinishStuckDt", autoFinishStuckDt)
        put("autoBuyKnbQty", autoBuyKnbQty)
        put("autoRewards", autoRewards)
        put("autoClaimMail", autoClaimMail)
        put("farmAutoByLevel", farmAutoByLevel)
        put("farmSmartMap", farmSmartMap)
        put("farmBenchmark", farmBenchmark)
        put("towerKiteMode", towerKiteMode)
        put("towerAntiStuck", towerAntiStuck)
        put("towerStuckCooldownMin", towerStuckCooldownMin)
        put("towerDailyLimit", towerDailyLimit)
        put("towerAfterLimitMode", towerAfterLimitMode)
        put("autoSellTown", autoSellTown)
        put("sellSharedGoldSets", JSONArray(sellSharedGoldSets))
        put("autoTowerEase", autoTowerEase)
        put("autoSellMarketShards", autoSellMarketShards)
        put("autoExchangeGoldSets", autoExchangeGoldSets)
        put("exchangeGoldSets", JSONArray(exchangeGoldSets))
        put("evChristmasCheckIn", evChristmasCheckIn)
        put("evChristmasEscort", evChristmasEscort)
        put("evChristmasBoss", evChristmasBoss)
        put("evChristmasTree", evChristmasTree)
        put("evChristmasTreeHonor", evChristmasTreeHonor)
        put("evChristmasShopItems", JSONArray(evChristmasShopItems))
        put("evChristmasContribute", evChristmasContribute)
        put("evChristmasContributeTarget", evChristmasContributeTarget)
        put("evSeasonalExchange", evSeasonalExchange)
        put("evDongSonEnabled", evDongSonEnabled)
        put("evDongSonMaxBoxes", evDongSonMaxBoxes.coerceIn(1, 8))
        put("evGhHarvestEnabled", evGhHarvestEnabled)
        put("evGhAutoPlant", evGhAutoPlant)
        put("evGhHarvestMode", evGhHarvestMode)
        put("evGhFreeWaitFull", evGhFreeWaitFull)
        put("evGhKnbTiers", JSONArray(evGhKnbTiers))
        put("evGhKnbShard", evGhKnbShard)
        put("evGhKnbFallbackFree", evGhKnbFallbackFree)
        put("evGhAutoTasks", evGhAutoTasks)
        put("evGhAutoUpgrade", evGhAutoUpgrade)
        put("evGhUpgradeUseRare", evGhUpgradeUseRare)
        put("evGhGateUnlocked", evGhGateUnlocked)
        put("tkcEnabled", tkcEnabled)
        put("tkcAutoEnter", tkcAutoEnter)
        put("tkcAutoBuy", tkcAutoBuy)
        put("tkcMaxTicketsPerDay", tkcMaxTicketsPerDay.coerceIn(1, 10))
        put("tkcMinKnbKeep", tkcMinKnbKeep.coerceIn(0, 1000000))
        put("tkcStopAfterWeekGoal", tkcStopAfterWeekGoal)
        put("afterDailyMode", afterDailyMode)
        put("farmZone", farmZone)
        put("farmAlt", farmAlt)
        put("mainSkillName", mainSkillName)
        put("targetPriority", targetPriority)
        put("antiLagCorner", antiLagCorner)
        put("antiLagDelaySec", antiLagDelaySec)
        put("autoUseTt", autoUseTt)
        put("autoUseTtsp", autoUseTtsp)
        put("autoUseQht", autoUseQht)
        put("autoBuyTt", autoBuyTt)
        put("autoBuyTtsp", autoBuyTtsp)
        put("autoBuyQht", autoBuyQht)
        put("buyQtyTt", buyQtyTt)
        put("buyQtyTtsp", buyQtyTtsp)
        put("buyQtyQht", buyQtyQht)
        put("ensureAutoCombat", ensureAutoCombat)
        put("autoCloseIdleSec", autoCloseIdleSec.coerceIn(0, 3600))
        put("autoRide", autoRide)
    }

    fun mergePatch(patch: JSONObject): AutoConfig {
        val mergedDnl = if (patch.has("doiNguyenLieu")) {
            normalizeDoiNguyenLieuJson(patch.opt("doiNguyenLieu"))
        } else {
            doiNguyenLieu
        }
        val mergedOrbitSpeed = if (patch.has("thapOrbitSpeed")) {
            val s = patch.optString("thapOrbitSpeed", thapOrbitSpeed).uppercase().trim()
            if (s == "NORMAL" || s == "FAST" || s == "TURBO") s else "FAST"
        } else thapOrbitSpeed
        val hasTgd = patch.has("theGiaoDich")
        val nextTgd = if (hasTgd) patch.optBoolean("theGiaoDich", theGiaoDich) else theGiaoDich
        val fromInGameSync = patch.optBoolean("_fromInGameSync", false)
        val forcePushTgd = patch.optBoolean("_forcePushTgd", false)
        val nextTgdPending = when {
            patch.has("theGiaoDichPendingPush") -> patch.optBoolean("theGiaoDichPendingPush", theGiaoDichPendingPush)
            fromInGameSync -> false
            hasTgd && (nextTgd != theGiaoDich || forcePushTgd) -> true
            else -> theGiaoDichPendingPush
        }
        val rawFarmMap = if (patch.has("farmMap")) patch.optString("farmMap", farmMap) else farmMap
        val nextFarmSmartMap = when {
            patch.has("farmSmartMap") -> patch.optBoolean("farmSmartMap", farmSmartMap) || rawFarmMap == "__SMART__"
            patch.has("farmMap") -> rawFarmMap == "__SMART__"
            else -> farmSmartMap || rawFarmMap == "__SMART__"
        }
        val nextFarmAutoByLevel = if (nextFarmSmartMap) {
            false
        } else if (patch.has("farmAutoByLevel")) {
            patch.optBoolean("farmAutoByLevel", farmAutoByLevel)
        } else {
            farmAutoByLevel
        }
        val nextFarmMap = if (nextFarmSmartMap) "__SMART__" else rawFarmMap
        val rawDtSchedEn = if (patch.has("daTauScheduleEnabled")) patch.optBoolean("daTauScheduleEnabled", daTauScheduleEnabled) else daTauScheduleEnabled
        val rawDtSchedTime = (if (patch.has("daTauScheduleTime")) patch.optString("daTauScheduleTime", daTauScheduleTime) else daTauScheduleTime).trim()
        val nextDtSchedTime = if (Regex("^([01]\\d|2[0-3]):([0-5]\\d)$").matches(rawDtSchedTime)) rawDtSchedTime else "08:00"
        val nextDoQuestHelper = if (rawDtSchedEn) false else (if (patch.has("doQuestHelper")) patch.optBoolean("doQuestHelper", doQuestHelper) else doQuestHelper)
        val nextDt = if (rawDtSchedEn) false else (if (patch.has("dt")) patch.optBoolean("dt", dt) else dt)
        val patchAfterMode = if (patch.has("afterDailyMode")) patch.optString("afterDailyMode", afterDailyMode) else afterDailyMode
        val patchThap = if (patch.has("thap")) patch.optBoolean("thap", thap) else thap
        val explicitFarmSwitch = patch.has("afterDailyMode") && patch.optString("afterDailyMode") == "farm" && !(patch.has("thap") && patch.optBoolean("thap", false))
        val wantTowerMode = !explicitFarmSwitch && (
            (patch.has("afterDailyMode") && patch.optString("afterDailyMode") == "tower") ||
            patchAfterMode == "tower" ||
            patchThap
        )
        val nextAfterDailyMode = if (wantTowerMode) "tower" else "farm"
        val nextThap = wantTowerMode
        val nextAfterDailyFarm = !wantTowerMode
        return copy(
            on = if (patch.has("on")) patch.optBoolean("on", on) else on,
            theGiaoDich = nextTgd,
            theGiaoDichPendingPush = nextTgdPending,
            dt = nextDt,
            ldtMua = if (patch.has("ldtMua")) patch.optBoolean("ldtMua", ldtMua) else ldtMua,
            k2k = if (patch.has("k2k")) patch.optInt("k2k", k2k) else k2k,
            pd = if (patch.has("pd")) patch.optBoolean("pd", pd) else pd,
            st = if (patch.has("st")) patch.optBoolean("st", st) else st,
            lbMua = if (patch.has("lbMua")) patch.optInt("lbMua", lbMua) else lbMua,
            knbMua = if (patch.has("knbMua")) patch.optInt("knbMua", knbMua) else knbMua,
            knbGiu = if (patch.has("knbGiu")) patch.optInt("knbGiu", knbGiu) else knbGiu,
            qua = if (patch.has("qua")) patch.optBoolean("qua", qua) else qua,
            khan = if (patch.has("khan")) patch.optBoolean("khan", khan) else khan,
            ttl = if (patch.has("ttl")) patch.optBoolean("ttl", ttl) else ttl,
            ttlMua = if (patch.has("ttlMua")) patch.optBoolean("ttlMua", ttlMua) else ttlMua,
            tt2 = if (patch.has("tt2")) patch.optBoolean("tt2", tt2) else tt2,
            tt2Mua = if (patch.has("tt2Mua")) patch.optBoolean("tt2Mua", tt2Mua) else tt2Mua,
            pb = if (patch.has("pb")) patch.optBoolean("pb", pb) else pb,
            wb = if (patch.has("wb")) patch.optBoolean("wb", wb) else wb,
            afterDailyEnabled = if (patch.has("afterDailyEnabled")) patch.optBoolean("afterDailyEnabled", afterDailyEnabled) else afterDailyEnabled,
            afterDailyFarm = nextAfterDailyFarm,
            farmMap = nextFarmMap,
            thap = nextThap,
            thapAfterMode = normalizeTowerMode(if (patch.has("thapAfterMode")) patch.optString("thapAfterMode", thapAfterMode) else thapAfterMode),
            thapNeDon = if (patch.has("thapNeDon")) patch.optBoolean("thapNeDon", thapNeDon) else thapNeDon,
            thapNeDonStyle = if (patch.has("thapNeDonStyle")) patch.optString("thapNeDonStyle", thapNeDonStyle) else thapNeDonStyle,
            thapOrbitSpeed = mergedOrbitSpeed,
            thapMainSkill = if (patch.has("thapMainSkill")) patch.optString("thapMainSkill", thapMainSkill) else thapMainSkill,
            qht = if (patch.has("qht")) patch.optBoolean("qht", qht) else qht,
            qhtMua = if (patch.has("qhtMua")) patch.optBoolean("qhtMua", qhtMua) else qhtMua,
            tbkTinVat = if (patch.has("tbkTinVat")) patch.optBoolean("tbkTinVat", tbkTinVat) else tbkTinVat,
            bangLbdt = if (patch.has("bangLbdt")) patch.optBoolean("bangLbdt", bangLbdt) else bangLbdt,
            bangPd = if (patch.has("bangPd")) patch.optBoolean("bangPd", bangPd) else bangPd,
            doiNguyenLieu = mergedDnl,
            dungDaiHongBao = if (patch.has("dungDaiHongBao")) patch.optBoolean("dungDaiHongBao", dungDaiHongBao) else dungDaiHongBao,
            tbk = if (patch.has("tbk")) patch.optBoolean("tbk", tbk) else tbk,
            stUseMax = if (patch.has("stUseMax")) patch.optInt("stUseMax", stUseMax) else stUseMax,
            onlyTowerHetAction = if (patch.has("onlyTowerHetAction")) patch.optString("onlyTowerHetAction", onlyTowerHetAction) else onlyTowerHetAction,
            onlyTowerStMax = if (patch.has("onlyTowerStMax")) patch.optInt("onlyTowerStMax", onlyTowerStMax) else onlyTowerStMax,
            afterTowerHetAction = if (patch.has("afterTowerHetAction")) patch.optString("afterTowerHetAction", afterTowerHetAction) else afterTowerHetAction,
            afterTowerStMax = if (patch.has("afterTowerStMax")) patch.optInt("afterTowerStMax", afterTowerStMax) else afterTowerStMax,
            lienDau = if (patch.has("lienDau")) patch.optBoolean("lienDau", lienDau) else lienDau,
            lienDauMua = if (patch.has("lienDauMua")) patch.optInt("lienDauMua", lienDauMua).coerceIn(0, 20) else lienDauMua,
            uyThacWhenOut = if (patch.has("uyThacWhenOut")) patch.optBoolean("uyThacWhenOut", uyThacWhenOut) else uyThacWhenOut,
            treoMayToiManHinh = if (patch.has("treoMayToiManHinh")) patch.optBoolean("treoMayToiManHinh", treoMayToiManHinh) else treoMayToiManHinh,
            autoApplyGamePrefs = if (patch.has("autoApplyGamePrefs")) patch.optBoolean("autoApplyGamePrefs", autoApplyGamePrefs) else autoApplyGamePrefs,
            autoSellJunk = if (patch.has("autoSellJunk")) patch.optBoolean("autoSellJunk", autoSellJunk) else autoSellJunk,
            preferredServer = if (patch.has("preferredServer")) patch.optString("preferredServer", preferredServer).trim() else preferredServer,
            characterSlot = if (patch.has("characterSlot")) patch.optInt("characterSlot", characterSlot).coerceIn(0, 2) else characterSlot,
            doDailyGifts = if (patch.has("doDailyGifts")) patch.optBoolean("doDailyGifts", doDailyGifts) else doDailyGifts,
            doQuestHelper = nextDoQuestHelper,
            daTauScheduleEnabled = rawDtSchedEn,
            daTauScheduleTime = nextDtSchedTime,
            doDungeon = if (patch.has("doDungeon")) patch.optBoolean("doDungeon", doDungeon) else doDungeon,
            doWeeklyBoss = if (patch.has("doWeeklyBoss")) patch.optBoolean("doWeeklyBoss", doWeeklyBoss) else doWeeklyBoss,
            doWorldBossHk = if (patch.has("doWorldBossHk")) patch.optBoolean("doWorldBossHk", doWorldBossHk) else doWorldBossHk,
            doFieldGoldBoss = if (patch.has("doFieldGoldBoss")) patch.optBoolean("doFieldGoldBoss", doFieldGoldBoss) else doFieldGoldBoss,
            doAssassinBoat = if (patch.has("doAssassinBoat")) patch.optBoolean("doAssassinBoat", doAssassinBoat) else doAssassinBoat,
            satDailyLimit = if (patch.has("satDailyLimit")) (if (patch.optInt("satDailyLimit", satDailyLimit) == 40) 40 else 20) else satDailyLimit,
            autoUseLdt = if (patch.has("autoUseLdt")) patch.optBoolean("autoUseLdt", autoUseLdt) else autoUseLdt,
            useQtyLdt = if (patch.has("useQtyLdt")) patch.optInt("useQtyLdt", useQtyLdt).coerceIn(0, 100) else useQtyLdt,
            autoBuyLdt = if (patch.has("autoBuyLdt")) patch.optBoolean("autoBuyLdt", autoBuyLdt) else autoBuyLdt,
            buyQtyLdt = if (patch.has("buyQtyLdt")) patch.optInt("buyQtyLdt", buyQtyLdt).coerceIn(0, 100) else buyQtyLdt,
            autoFinishStuckDt = if (patch.has("autoFinishStuckDt")) patch.optBoolean("autoFinishStuckDt", autoFinishStuckDt) else autoFinishStuckDt,
            autoBuyKnbQty = if (patch.has("autoBuyKnbQty")) patch.optInt("autoBuyKnbQty", autoBuyKnbQty).coerceIn(0, 1000) else autoBuyKnbQty,
            autoRewards = if (patch.has("autoRewards")) patch.optBoolean("autoRewards", autoRewards) else autoRewards,
            autoClaimMail = if (patch.has("autoClaimMail")) patch.optBoolean("autoClaimMail", autoClaimMail) else autoClaimMail,
            farmAutoByLevel = nextFarmAutoByLevel,
            farmSmartMap = nextFarmSmartMap,
            farmBenchmark = if (patch.has("farmBenchmark")) patch.optBoolean("farmBenchmark", farmBenchmark) else farmBenchmark,
            towerKiteMode = if (patch.has("towerKiteMode")) patch.optString("towerKiteMode", towerKiteMode) else towerKiteMode,
            towerAntiStuck = if (patch.has("towerAntiStuck")) patch.optBoolean("towerAntiStuck", towerAntiStuck) else towerAntiStuck,
            towerStuckCooldownMin = if (patch.has("towerStuckCooldownMin")) patch.optInt("towerStuckCooldownMin", towerStuckCooldownMin).coerceIn(2, 180) else towerStuckCooldownMin,
            towerDailyLimit = if (patch.has("towerDailyLimit")) patch.optInt("towerDailyLimit", towerDailyLimit).coerceIn(0, 50000) else towerDailyLimit,
            towerAfterLimitMode = if (patch.has("towerAfterLimitMode")) (if (patch.optString("towerAfterLimitMode") == "keep") "keep" else "farm") else towerAfterLimitMode,
            autoTowerEase = if (patch.has("autoTowerEase")) patch.optBoolean("autoTowerEase", autoTowerEase) else autoTowerEase,
            autoSellMarketShards = if (patch.has("autoSellMarketShards")) patch.optBoolean("autoSellMarketShards", autoSellMarketShards) else autoSellMarketShards,
            autoSellTown = false,
            sellSharedGoldSets = emptyList(),
            autoExchangeGoldSets = if (patch.has("autoExchangeGoldSets")) patch.optBoolean("autoExchangeGoldSets", autoExchangeGoldSets) else autoExchangeGoldSets,
            exchangeGoldSets = if (patch.has("exchangeGoldSets")) {
                val valid = setOf("kim_phong", "thien_hoang", "dinh_quoc", "dong_sat", "hiep_cot", "nhu_tinh", "an_bang")
                val arr = patch.optJSONArray("exchangeGoldSets")
                if (arr != null) (0 until arr.length()).mapNotNull { arr.optString(it, "").trim().takeIf { id -> id in valid } }.distinct() else exchangeGoldSets
            } else exchangeGoldSets,
            evChristmasCheckIn = if (patch.has("evChristmasCheckIn")) patch.optBoolean("evChristmasCheckIn", evChristmasCheckIn) else evChristmasCheckIn,
            evChristmasEscort = if (patch.has("evChristmasEscort")) patch.optBoolean("evChristmasEscort", evChristmasEscort) else evChristmasEscort,
            evChristmasBoss = if (patch.has("evChristmasBoss")) patch.optBoolean("evChristmasBoss", evChristmasBoss) else evChristmasBoss,
            evChristmasTree = if (patch.has("evChristmasTree")) patch.optBoolean("evChristmasTree", evChristmasTree) else evChristmasTree,
            evChristmasTreeHonor = if (patch.has("evChristmasTreeHonor")) patch.optBoolean("evChristmasTreeHonor", evChristmasTreeHonor) else evChristmasTreeHonor,
            evChristmasShopItems = if (patch.has("evChristmasShopItems")) {
                val arr = patch.optJSONArray("evChristmasShopItems")
                if (arr != null) (0 until arr.length()).mapNotNull { arr.optString(it, "").trim().ifEmpty { null } }.distinct() else evChristmasShopItems
            } else evChristmasShopItems,
            evChristmasContribute = if (patch.has("evChristmasContribute")) patch.optBoolean("evChristmasContribute", evChristmasContribute) else evChristmasContribute,
            evChristmasContributeTarget = (if (patch.has("evChristmasContributeTarget")) patch.optInt("evChristmasContributeTarget", evChristmasContributeTarget) else evChristmasContributeTarget).coerceIn(0, 770),
            evSeasonalExchange = if (patch.has("evSeasonalExchange")) patch.optBoolean("evSeasonalExchange", evSeasonalExchange) else evSeasonalExchange,
            evDongSonEnabled = if (patch.has("evDongSonEnabled")) patch.optBoolean("evDongSonEnabled", evDongSonEnabled) else evDongSonEnabled,
            evDongSonMaxBoxes = (if (patch.has("evDongSonMaxBoxes")) patch.optInt("evDongSonMaxBoxes", evDongSonMaxBoxes) else evDongSonMaxBoxes).coerceIn(1, 8),
            evGhHarvestEnabled = if (patch.has("evGhHarvestEnabled")) patch.optBoolean("evGhHarvestEnabled", evGhHarvestEnabled) else evGhHarvestEnabled,
            evGhAutoPlant = if (patch.has("evGhAutoPlant")) patch.optBoolean("evGhAutoPlant", evGhAutoPlant) else evGhAutoPlant,
            evGhHarvestMode = if (patch.has("evGhHarvestMode")) {
                if (patch.optString("evGhHarvestMode", evGhHarvestMode) == "knb") "knb" else "free"
            } else evGhHarvestMode,
            evGhFreeWaitFull = if (patch.has("evGhFreeWaitFull")) patch.optBoolean("evGhFreeWaitFull", evGhFreeWaitFull) else evGhFreeWaitFull,
            evGhKnbTiers = if (patch.has("evGhKnbTiers")) {
                val arr = patch.optJSONArray("evGhKnbTiers")
                if (arr != null) (0 until arr.length()).mapNotNull { arr.optInt(it, 0).takeIf { v -> v > 0 } }.distinct() else evGhKnbTiers
            } else evGhKnbTiers,
            evGhKnbShard = if (patch.has("evGhKnbShard")) patch.optString("evGhKnbShard", evGhKnbShard).trim() else evGhKnbShard,
            evGhKnbFallbackFree = if (patch.has("evGhKnbFallbackFree")) patch.optBoolean("evGhKnbFallbackFree", evGhKnbFallbackFree) else evGhKnbFallbackFree,
            evGhAutoTasks = if (patch.has("evGhAutoTasks")) patch.optBoolean("evGhAutoTasks", evGhAutoTasks) else evGhAutoTasks,
            evGhAutoUpgrade = if (patch.has("evGhAutoUpgrade")) patch.optBoolean("evGhAutoUpgrade", evGhAutoUpgrade) else evGhAutoUpgrade,
            evGhUpgradeUseRare = if (patch.has("evGhUpgradeUseRare")) patch.optBoolean("evGhUpgradeUseRare", evGhUpgradeUseRare) else evGhUpgradeUseRare,
            evGhGateUnlocked = if (patch.has("evGhGateUnlocked")) patch.optBoolean("evGhGateUnlocked", evGhGateUnlocked) else evGhGateUnlocked,
            tkcEnabled = if (patch.has("tkcEnabled")) patch.optBoolean("tkcEnabled", tkcEnabled) else tkcEnabled,
            tkcAutoEnter = if (patch.has("tkcAutoEnter")) patch.optBoolean("tkcAutoEnter", tkcAutoEnter) else tkcAutoEnter,
            tkcAutoBuy = if (patch.has("tkcAutoBuy")) patch.optBoolean("tkcAutoBuy", tkcAutoBuy) else tkcAutoBuy,
            tkcMaxTicketsPerDay = (if (patch.has("tkcMaxTicketsPerDay")) patch.optInt("tkcMaxTicketsPerDay", tkcMaxTicketsPerDay) else tkcMaxTicketsPerDay).coerceIn(1, 10),
            tkcMinKnbKeep = (if (patch.has("tkcMinKnbKeep")) patch.optInt("tkcMinKnbKeep", tkcMinKnbKeep) else tkcMinKnbKeep).coerceIn(0, 1000000),
            tkcStopAfterWeekGoal = if (patch.has("tkcStopAfterWeekGoal")) patch.optBoolean("tkcStopAfterWeekGoal", tkcStopAfterWeekGoal) else tkcStopAfterWeekGoal,
            afterDailyMode = nextAfterDailyMode,
            farmZone = if (patch.has("farmZone")) patch.optInt("farmZone", farmZone).coerceAtLeast(0) else farmZone,
            farmAlt = if (patch.has("farmAlt")) patch.optInt("farmAlt", farmAlt).coerceAtLeast(0) else farmAlt,
            mainSkillName = if (patch.has("mainSkillName")) patch.optString("mainSkillName", mainSkillName).trim() else mainSkillName,
            targetPriority = if (patch.has("targetPriority")) patch.optString("targetPriority", targetPriority) else targetPriority,
            antiLagCorner = if (patch.has("antiLagCorner")) patch.optBoolean("antiLagCorner", antiLagCorner) else antiLagCorner,
            antiLagDelaySec = if (patch.has("antiLagDelaySec")) patch.optInt("antiLagDelaySec", antiLagDelaySec).coerceIn(5, 120) else antiLagDelaySec,
            autoUseTt = if (patch.has("autoUseTt")) patch.optBoolean("autoUseTt", autoUseTt) else autoUseTt,
            autoUseTtsp = if (patch.has("autoUseTtsp")) patch.optBoolean("autoUseTtsp", autoUseTtsp) else autoUseTtsp,
            autoUseQht = if (patch.has("autoUseQht")) patch.optBoolean("autoUseQht", autoUseQht) else autoUseQht,
            autoBuyTt = if (patch.has("autoBuyTt")) patch.optBoolean("autoBuyTt", autoBuyTt) else autoBuyTt,
            autoBuyTtsp = if (patch.has("autoBuyTtsp")) patch.optBoolean("autoBuyTtsp", autoBuyTtsp) else autoBuyTtsp,
            autoBuyQht = if (patch.has("autoBuyQht")) patch.optBoolean("autoBuyQht", autoBuyQht) else autoBuyQht,
            buyQtyTt = if (patch.has("buyQtyTt")) patch.optInt("buyQtyTt", buyQtyTt).coerceIn(1, 100) else buyQtyTt,
            buyQtyTtsp = if (patch.has("buyQtyTtsp")) patch.optInt("buyQtyTtsp", buyQtyTtsp).coerceIn(1, 100) else buyQtyTtsp,
            buyQtyQht = if (patch.has("buyQtyQht")) patch.optInt("buyQtyQht", buyQtyQht).coerceIn(1, 100) else buyQtyQht,
            ensureAutoCombat = if (patch.has("ensureAutoCombat")) patch.optBoolean("ensureAutoCombat", ensureAutoCombat) else ensureAutoCombat,
            autoCloseIdleSec = if (patch.has("autoCloseIdleSec")) patch.optInt("autoCloseIdleSec", autoCloseIdleSec).coerceIn(0, 3600) else autoCloseIdleSec,
            autoRide = if (patch.has("autoRide")) patch.optBoolean("autoRide", autoRide) else autoRide
        )
    }

    companion object {
        fun defaultForRole(role: String): AutoConfig {
            val isMain = role.equals("MAIN", ignoreCase = true)
            return AutoConfig(
                afterDailyEnabled = !isMain,
                afterDailyFarm = !isMain
            )
        }

        fun compactFarmPreset(): AutoConfig = AutoConfig(
            on = true,
            dt = true,
            ldtMua = true,
            pb = true,
            wb = false,
            knbMua = 1000,
            knbGiu = 0,
            k2k = 0,
            qua = true,
            khan = true,
            ttl = true,
            ttlMua = false,
            tt2 = true,
            tt2Mua = false,
            doiNguyenLieu = listOf("Đại Hồng Bao"),
            dungDaiHongBao = true,
            afterDailyEnabled = true,
            afterDailyFarm = true,
            pd = false,
            st = false,
            stUseMax = 0,
            lbMua = 0,
            tbk = false,
            tbkTinVat = false,
            thap = false,
            thapNeDon = false,
            qht = false,
            qhtMua = false,
            bangLbdt = false,
            bangPd = false,
            onlyTowerHetAction = "FARM",
            afterTowerHetAction = "FARM"
        )

        fun fromJson(obj: JSONObject?, role: String = "CLONE"): AutoConfig {
            val base = defaultForRole(role)
            return if (obj == null) base else base.mergePatch(obj)
        }
    }
}

data class TransferConfig(
    val enabled: Boolean = false,
    val mode: String = "MAIL",
    val routeMode: String = "DIRECT_MAIN",
    val captainAutoForward: Boolean = false,
    val humanizeTransfer: Boolean = true,
    val targetMainCharName: String = "",
    val keepKnb: Int = 0,
    val sendKnbThreshold: Int = 1000,
    val categories: List<String> = DEFAULT_CATEGORIES,
    val intervalMinutes: Int = 60,
    val transferAfterDaily: Boolean = false
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("enabled", enabled)
        put("mode", mode)
        put("routeMode", routeMode)
        put("captainAutoForward", captainAutoForward)
        put("humanizeTransfer", humanizeTransfer)
        put("targetMainCharName", targetMainCharName)
        put("keepKnb", keepKnb)
        put("sendKnbThreshold", sendKnbThreshold)
        put("categories", JSONArray(categories))
        put("intervalMinutes", intervalMinutes)
        put("transferAfterDaily", transferAfterDaily)
    }

    fun mergePatch(patch: JSONObject): TransferConfig {
        val cats = if (patch.has("categories")) {
            val arr = patch.optJSONArray("categories")
            if (arr != null) {
                (0 until arr.length()).mapNotNull { i -> arr.optString(i).trim().takeIf { it.isNotEmpty() } }
            } else categories
        } else categories
        val rawRoute = if (patch.has("routeMode")) patch.optString("routeMode", routeMode) else routeMode
        val nextRoute = if (rawRoute == "PROXY_CAPTAIN") "PROXY_CAPTAIN" else "DIRECT_MAIN"
        return copy(
            enabled = if (patch.has("enabled")) patch.optBoolean("enabled", enabled) else enabled,
            mode = if (patch.has("mode")) patch.optString("mode", mode) else mode,
            routeMode = nextRoute,
            captainAutoForward = if (patch.has("captainAutoForward")) patch.optBoolean("captainAutoForward", captainAutoForward) else captainAutoForward,
            humanizeTransfer = if (patch.has("humanizeTransfer")) patch.optBoolean("humanizeTransfer", humanizeTransfer) else humanizeTransfer,
            targetMainCharName = if (patch.has("targetMainCharName")) patch.optString("targetMainCharName", targetMainCharName).trim() else targetMainCharName,
            keepKnb = if (patch.has("keepKnb")) patch.optInt("keepKnb", keepKnb).coerceAtLeast(0) else keepKnb,
            sendKnbThreshold = if (patch.has("sendKnbThreshold")) patch.optInt("sendKnbThreshold", sendKnbThreshold).coerceAtLeast(0) else sendKnbThreshold,
            categories = cats,
            intervalMinutes = if (patch.has("intervalMinutes")) patch.optInt("intervalMinutes", intervalMinutes).coerceAtLeast(10) else intervalMinutes,
            transferAfterDaily = if (patch.has("transferAfterDaily")) patch.optBoolean("transferAfterDaily", transferAfterDaily) else transferAfterDaily
        )
    }

    companion object {
        val DEFAULT_CATEGORIES = listOf("knb")
        val LEGACY_DEFAULT_CATEGORIES = setOf("vlmt", "ttk", "rngua", "hkmp", "hk", "bk", "dophotim")

        fun isLegacyDefaultCategories(cats: List<String>): Boolean {
            if (cats.size != LEGACY_DEFAULT_CATEGORIES.size) return false
            val lower = cats.map { it.lowercase() }.toSet()
            return lower == LEGACY_DEFAULT_CATEGORIES
        }

        fun fromJson(obj: JSONObject?): TransferConfig {
            val base = TransferConfig()
            return if (obj == null) base else base.mergePatch(obj)
        }
    }
}

data class AccountStats(
    val totalGoldSent: Long = 0L,
    val totalKnbSent: Long = 0L,
    val totalItemsSent: Int = 0,
    val totalTransfers: Int = 0,
    val lastTransferAt: String? = null,
    val dailyDate: String = "",
    val knbSentToday: Long = 0L,
    val itemsSentToday: Int = 0,
    val transfersToday: Int = 0,
    val runDate: String = "",
    val runSecondsToday: Long = 0L,
    val totalRunSeconds: Long = 0L
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("totalGoldSent", totalGoldSent)
        put("totalKnbSent", totalKnbSent)
        put("totalItemsSent", totalItemsSent)
        put("totalTransfers", totalTransfers)
        put("lastTransferAt", lastTransferAt ?: JSONObject.NULL)
        put("dailyDate", dailyDate)
        put("knbSentToday", knbSentToday)
        put("itemsSentToday", itemsSentToday)
        put("transfersToday", transfersToday)
        put("runDate", runDate)
        put("runSecondsToday", runSecondsToday)
        put("totalRunSeconds", totalRunSeconds)
    }

    companion object {
        fun fromJson(obj: JSONObject?): AccountStats {
            if (obj == null) return AccountStats()
            return AccountStats(
                totalGoldSent = obj.optLong("totalGoldSent", 0L),
                totalKnbSent = obj.optLong("totalKnbSent", 0L),
                totalItemsSent = obj.optInt("totalItemsSent", 0),
                totalTransfers = obj.optInt("totalTransfers", 0),
                lastTransferAt = obj.optString("lastTransferAt", "").takeIf { it.isNotEmpty() && it != "null" },
                dailyDate = obj.optString("dailyDate", ""),
                knbSentToday = obj.optLong("knbSentToday", 0L).coerceAtLeast(0L),
                itemsSentToday = obj.optInt("itemsSentToday", 0).coerceAtLeast(0),
                transfersToday = obj.optInt("transfersToday", 0).coerceAtLeast(0),
                runDate = obj.optString("runDate", ""),
                runSecondsToday = obj.optLong("runSecondsToday", 0L).coerceAtLeast(0L),
                totalRunSeconds = obj.optLong("totalRunSeconds", 0L).coerceAtLeast(0L)
            )
        }
    }
}

data class RareLootEntry(
    val at: Long = System.currentTimeMillis(),
    val vnDate: String = "",
    val accountId: String = "",
    val username: String = "",
    val charName: String = "",
    val kind: String = "",
    val itemName: String = "",
    val source: String = ""
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("at", at)
        put("vnDate", vnDate)
        put("accountId", accountId)
        put("username", username)
        put("charName", charName)
        put("kind", kind)
        put("itemName", itemName)
        put("source", source)
    }

    companion object {
        fun fromJson(obj: JSONObject?): RareLootEntry? {
            if (obj == null) return null
            val name = obj.optString("itemName", "").trim()
            if (name.isEmpty()) return null
            return RareLootEntry(
                at = obj.optLong("at", System.currentTimeMillis()),
                vnDate = obj.optString("vnDate", ""),
                accountId = obj.optString("accountId", ""),
                username = obj.optString("username", ""),
                charName = obj.optString("charName", ""),
                kind = obj.optString("kind", ""),
                itemName = name,
                source = obj.optString("source", "").trim()
            )
        }
    }
}

data class DailyProgress(
    val farmDoneDate: String = "",
    val towerDoneDate: String = "",
    val towerSpeedFpm: Double = 0.0,
    val towerSpeedDate: String = "",
    val towerFirstMeasureAt: Long = 0L,
    val towerSpeedSamples: Int = 0,
    val towerFloorToday: Int = 0,
    val towerFloorDate: String = "",
    val towerStartFloorToday: Int = -1,
    val towerAbsFloor: Int = 0,
    val towerServerCappedDate: String = "",
    val towerServerCapCount: Int = 0,
    val lastUyThacAt: Long = 0L,
    val bossAvgSec: Int = 0,
    val bossLastSec: Int = 0,
    val bossSamples: Int = 0,
    val tgdUntilMs: Long = 0L,
    val tgdSmartState: String = "",
    val tgdSmartNote: String = "",
    val tgdDeferredUntilMs: Long = 0L,
    val bossHkSlotsDone: List<String> = emptyList(),
    val bossHkKillsDate: String = "",
    val bossHkKillsToday: Int = 0,
    val lbstBossHkDate: String = "",
    val lbstBossHkKillsToday: Int = 0,
    val bossHkMissReasons: Map<String, String> = emptyMap()
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("farmDoneDate", farmDoneDate)
        put("towerDoneDate", towerDoneDate)
        put("towerSpeedFpm", towerSpeedFpm)
        put("towerSpeedDate", towerSpeedDate)
        put("towerFirstMeasureAt", towerFirstMeasureAt)
        put("towerSpeedSamples", towerSpeedSamples)
        put("towerFloorToday", towerFloorToday)
        put("towerFloorDate", towerFloorDate)
        put("towerStartFloorToday", towerStartFloorToday)
        put("towerAbsFloor", towerAbsFloor)
        put("towerServerCappedDate", towerServerCappedDate)
        put("towerServerCapCount", towerServerCapCount)
        put("lastUyThacAt", lastUyThacAt)
        put("bossAvgSec", bossAvgSec)
        put("bossLastSec", bossLastSec)
        put("bossSamples", bossSamples)
        put("tgdUntilMs", tgdUntilMs)
        put("tgdSmartState", tgdSmartState)
        put("tgdSmartNote", tgdSmartNote)
        put("tgdDeferredUntilMs", tgdDeferredUntilMs)
        put("bossHkSlotsDone", JSONArray(bossHkSlotsDone))
        put("bossHkKillsDate", bossHkKillsDate)
        put("bossHkKillsToday", bossHkKillsToday)
        put("lbstBossHkDate", lbstBossHkDate)
        put("lbstBossHkKillsToday", lbstBossHkKillsToday)
        put("bossHkMissReasons", JSONObject(bossHkMissReasons))
    }

    companion object {
        fun fromJson(obj: JSONObject?): DailyProgress {
            if (obj == null) return DailyProgress()
            val arr = obj.optJSONArray("bossHkSlotsDone")
            val slots = if (arr != null) {
                (0 until arr.length()).mapNotNull { i -> arr.optString(i).trim().takeIf { it.isNotEmpty() } }
            } else emptyList()
            val missObj = obj.optJSONObject("bossHkMissReasons")
            val missMap = LinkedHashMap<String, String>()
            if (missObj != null) {
                val keys = missObj.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    val v = missObj.optString(k, "").trim()
                    if (k.isNotBlank() && v.isNotEmpty()) missMap[k] = v
                }
            }
            val rawFpm = obj.optDouble("towerSpeedFpm", 0.0)
            return DailyProgress(
                farmDoneDate = obj.optString("farmDoneDate", ""),
                towerDoneDate = obj.optString("towerDoneDate", ""),
                towerSpeedFpm = if (rawFpm.isFinite() && rawFpm > 0.0) rawFpm else 0.0,
                towerSpeedDate = obj.optString("towerSpeedDate", ""),
                towerFirstMeasureAt = obj.optLong("towerFirstMeasureAt", 0L).coerceAtLeast(0L),
                towerSpeedSamples = obj.optInt("towerSpeedSamples", 0).coerceAtLeast(0),
                towerFloorToday = obj.optInt("towerFloorToday", 0).coerceAtLeast(0),
                towerFloorDate = obj.optString("towerFloorDate", ""),
                towerStartFloorToday = if (obj.has("towerStartFloorToday") && !obj.isNull("towerStartFloorToday")) obj.optInt("towerStartFloorToday", -1) else -1,
                towerAbsFloor = obj.optInt("towerAbsFloor", 0).coerceAtLeast(0),
            towerServerCappedDate = obj.optString("towerServerCappedDate", ""),
            towerServerCapCount = obj.optInt("towerServerCapCount", 0).coerceAtLeast(0),
                lastUyThacAt = obj.optLong("lastUyThacAt", 0L).coerceAtLeast(0L),
                bossAvgSec = obj.optInt("bossAvgSec", 0).coerceAtLeast(0),
                bossLastSec = obj.optInt("bossLastSec", 0).coerceAtLeast(0),
                bossSamples = obj.optInt("bossSamples", 0).coerceAtLeast(0),
                tgdUntilMs = obj.optLong("tgdUntilMs", 0L).coerceAtLeast(0L),
                tgdSmartState = obj.optString("tgdSmartState", ""),
                tgdSmartNote = obj.optString("tgdSmartNote", ""),
                tgdDeferredUntilMs = obj.optLong("tgdDeferredUntilMs", 0L).coerceAtLeast(0L),
                bossHkSlotsDone = slots,
                bossHkKillsDate = obj.optString("bossHkKillsDate", ""),
                bossHkKillsToday = obj.optInt("bossHkKillsToday", 0).coerceAtLeast(0),
                lbstBossHkDate = obj.optString("lbstBossHkDate", ""),
                lbstBossHkKillsToday = obj.optInt("lbstBossHkKillsToday", 0).coerceAtLeast(0),
                bossHkMissReasons = missMap
            )
        }
    }
}

data class AccountRecord(
    val id: String = UUID.randomUUID().toString(),
    val username: String,
    val password: String,
    val charName: String = "",
    val sectShort: String = "",
    val sectName: String = "",
    val mainSkill: String = "",
    val role: String = "CLONE",
    val mainAccountId: String = "",
    val proxyGroupId: String = "direct",
    val shiftGroup: Int = 0,
    val keepRunningAfterDaily: Boolean = false,
    val enabled: Boolean = true,
    val notes: String = "",
    val autoConfig: AutoConfig = AutoConfig.defaultForRole(role),
    val transferConfig: TransferConfig = TransferConfig(),
    val stats: AccountStats = AccountStats(),
    val dailyProgress: DailyProgress = DailyProgress()
) {
    fun toJson(maskPassword: Boolean = false): JSONObject = JSONObject().apply {
        put("id", id)
        put("username", username)
        put("password", if (maskPassword) (if (password.isNotEmpty()) "••••••" else "") else password)
        put("hasPassword", password.isNotEmpty())
        put("charName", charName)
        put("sectShort", sectShort)
        put("sectName", sectName)
        put("mainSkill", mainSkill)
        put("role", role)
        put("mainAccountId", mainAccountId)
        put("proxyGroupId", proxyGroupId)
        put("shiftGroup", shiftGroup)
        put("keepRunningAfterDaily", keepRunningAfterDaily)
        put("enabled", enabled)
        put("notes", notes)
        put("autoConfig", autoConfig.toJson())
        put("transferConfig", transferConfig.toJson())
        put("stats", stats.toJson())
        put("dailyProgress", dailyProgress.toJson())
    }

    companion object {
        fun fromJson(obj: JSONObject, existing: AccountRecord? = null): AccountRecord {
            val rawRole = obj.optString("role", existing?.role ?: "CLONE").uppercase()
            val role = if (rawRole == "MAIN") "MAIN" else "CLONE"
            val baseAuto = existing?.autoConfig ?: AutoConfig.defaultForRole(role)
            val baseTransfer = existing?.transferConfig ?: TransferConfig()
            val acObj = obj.optJSONObject("autoConfig")
            val tcObj = obj.optJSONObject("transferConfig")
            val statsObj = obj.optJSONObject("stats")
            val dpObj = obj.optJSONObject("dailyProgress")

            val rawSectShort = obj.optString("sectShort", existing?.sectShort ?: "").trim()
            val rawSectName = obj.optString("sectName", existing?.sectName ?: "").trim()
            val rawMainSkill = obj.optString("mainSkill", existing?.mainSkill ?: "").trim()
            val normSect = normalizeSectInfo(rawSectShort, rawSectName, rawMainSkill)
            return AccountRecord(
                id = obj.optString("id", existing?.id ?: UUID.randomUUID().toString()).ifBlank { existing?.id ?: UUID.randomUUID().toString() },
                username = obj.optString("username", existing?.username ?: "").trim(),
                password = obj.optString("password", existing?.password ?: ""),
                charName = obj.optString("charName", existing?.charName ?: "").trim(),
                sectShort = normSect.first,
                sectName = normSect.second,
                mainSkill = normSect.third,
                role = role,
                mainAccountId = obj.optString("mainAccountId", existing?.mainAccountId ?: "").trim(),
                proxyGroupId = obj.optString("proxyGroupId", existing?.proxyGroupId ?: "direct").trim().ifBlank { "direct" },
                shiftGroup = if (obj.has("shiftGroup")) obj.optInt("shiftGroup", 0).coerceAtLeast(0) else (existing?.shiftGroup ?: 0),
                keepRunningAfterDaily = if (obj.has("keepRunningAfterDaily")) obj.optBoolean("keepRunningAfterDaily", false) else (existing?.keepRunningAfterDaily ?: false),
                enabled = if (obj.has("enabled")) obj.optBoolean("enabled", true) else (existing?.enabled ?: true),
                notes = obj.optString("notes", existing?.notes ?: "").trim(),
                autoConfig = if (acObj != null) baseAuto.mergePatch(acObj) else baseAuto,
                transferConfig = if (tcObj != null) baseTransfer.mergePatch(tcObj) else baseTransfer,
                stats = if (statsObj != null) AccountStats.fromJson(statsObj) else (existing?.stats ?: AccountStats()),
                dailyProgress = if (dpObj != null) DailyProgress.fromJson(dpObj) else (existing?.dailyProgress ?: DailyProgress())
            )
        }
    }
}

data class ProxyGroup(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val proxyUrl: String = "",
    val username: String = "",
    val password: String = "",
    val maxOnline: Int = MAX_ACCOUNTS_PER_IP,
    val autoPool: Boolean = false,
    val captainAccountId: String = "",
    val notes: String = "",
    val socksBridged: Boolean = false,
    val lastError: String = ""
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("name", name)
        put("proxyUrl", proxyUrl)
        put("username", username)
        put("password", password)
        put("maxOnline", maxOnline)
        put("autoPool", autoPool)
        put("captainAccountId", captainAccountId)
        put("notes", notes)
        put("socksBridged", socksBridged)
        put("lastError", lastError)
    }

    companion object {
        fun defaultDirect(): ProxyGroup = ProxyGroup(
            id = "direct",
            name = "IP Gốc (Mạng điện thoại / WiFi)",
            proxyUrl = "",
            username = "",
            password = "",
            maxOnline = MAX_ACCOUNTS_PER_IP,
            autoPool = false,
            captainAccountId = "",
            notes = "Mạng trực tiếp của máy Android (tối đa 8 acc online cùng lúc / IP)."
        )

        fun fromJson(obj: JSONObject): ProxyGroup {
            val id = obj.optString("id", UUID.randomUUID().toString()).trim().ifBlank { UUID.randomUUID().toString() }
            return ProxyGroup(
                id = id,
                name = obj.optString("name", if (id == "direct") "IP Gốc (WiFi / 4G)" else id).trim(),
                proxyUrl = obj.optString("proxyUrl", "").trim(),
                username = obj.optString("username", "").trim(),
                password = obj.optString("password", ""),
                maxOnline = obj.optInt("maxOnline", MAX_ACCOUNTS_PER_IP).coerceIn(1, MAX_ACCOUNTS_PER_IP),
                autoPool = id != "direct" && obj.optBoolean("autoPool", false),
                captainAccountId = obj.optString("captainAccountId", "").trim(),
                notes = obj.optString("notes", "").trim()
            )
        }
    }
}

data class VuotAiSettings(
    val enabled: Boolean = false,
    val scheduleMode: String = "TIME",
    val scheduleTime: String = "21:00",
    val leaderAccountId: String = "",
    val memberAccountIds: List<String> = emptyList(),
    val paidRunsLimit: Int = 0,
    val paidRequireClear29: Boolean = true,
    val potHpPct: Int = 95,
    val followLeader: Boolean = true,
    val autoAntiReflect: Boolean = true,
    val reflectSkillMode: String = "auto",
    val memberReflectSkillModes: Map<String, String> = emptyMap(),
    val autoClaimXpAndMail: Boolean = true,
    val autoOpenChests: Boolean = false,
    val autoUnlockAndFunnel: Boolean = true,
    val funnelChestsToMain: Boolean = true,
    val chestMaxExpPctPerDay: Int = 95,
    val paidBlockedTodayDate: String = "",
    val lastRunDate: String = ""
) {
    fun resolveReflectSkillMode(accountId: String): String {
        val m = memberReflectSkillModes[accountId]
        return if (m != null && m in setOf("auto", "1x", "3x", "150x")) m else reflectSkillMode
    }

    fun toJson(): JSONObject = JSONObject().apply {
        put("enabled", enabled)
        put("scheduleMode", scheduleMode)
        put("scheduleTime", scheduleTime)
        put("leaderAccountId", leaderAccountId)
        put("memberAccountIds", JSONArray(memberAccountIds))
        put("paidRunsLimit", paidRunsLimit)
        put("paidRequireClear29", paidRequireClear29)
        put("potHpPct", potHpPct)
        put("followLeader", followLeader)
        put("autoAntiReflect", autoAntiReflect)
        put("reflectSkillMode", reflectSkillMode)
        put("memberReflectSkillModes", JSONObject().apply {
            memberReflectSkillModes.forEach { (k, v) ->
                if (k.isNotBlank() && v in setOf("auto", "1x", "3x", "150x")) put(k, v)
            }
        })
        put("autoClaimXpAndMail", autoClaimXpAndMail)
        put("autoOpenChests", autoOpenChests)
        put("autoUnlockAndFunnel", autoUnlockAndFunnel)
        put("funnelChestsToMain", funnelChestsToMain)
        put("chestMaxExpPctPerDay", chestMaxExpPctPerDay)
        put("paidBlockedTodayDate", paidBlockedTodayDate)
        put("lastRunDate", lastRunDate)
    }

    fun mergePatch(patch: JSONObject): VuotAiSettings {
        val rawMode = (if (patch.has("scheduleMode")) patch.optString("scheduleMode", scheduleMode) else scheduleMode).uppercase().trim()
        val rawTime = (if (patch.has("scheduleTime")) patch.optString("scheduleTime", scheduleTime) else scheduleTime).trim()
        val nextTime = if (Regex("^([01]\\d|2[0-3]):([0-5]\\d)$").matches(rawTime)) rawTime else "21:00"
        val nextMembers = if (patch.has("memberAccountIds")) {
            val arr = patch.optJSONArray("memberAccountIds")
            if (arr != null) (0 until arr.length()).mapNotNull { arr.optString(it, "").trim().ifEmpty { null } }.distinct().take(6)
            else memberAccountIds
        } else memberAccountIds
        val nextMemberModes = if (patch.has("memberReflectSkillModes")) {
            val obj = patch.optJSONObject("memberReflectSkillModes")
            if (obj != null) {
                val map = LinkedHashMap<String, String>()
                val keys = obj.keys()
                while (keys.hasNext()) {
                    val k = keys.next().trim()
                    val v = obj.optString(k, "").trim()
                    if (k.isNotEmpty() && v in setOf("auto", "1x", "3x", "150x")) map[k] = v
                }
                map
            } else memberReflectSkillModes
        } else memberReflectSkillModes
        return copy(
            enabled = if (patch.has("enabled")) patch.optBoolean("enabled", enabled) else enabled,
            scheduleMode = if (rawMode == "MANUAL") "MANUAL" else "TIME",
            scheduleTime = nextTime,
            leaderAccountId = if (patch.has("leaderAccountId")) patch.optString("leaderAccountId", leaderAccountId).trim() else leaderAccountId,
            memberAccountIds = nextMembers,
            paidRunsLimit = (if (patch.has("paidRunsLimit")) patch.optInt("paidRunsLimit", paidRunsLimit) else paidRunsLimit).coerceIn(0, 2),
            paidRequireClear29 = if (patch.has("paidRequireClear29")) patch.optBoolean("paidRequireClear29", paidRequireClear29) else paidRequireClear29,
            potHpPct = (if (patch.has("potHpPct")) patch.optInt("potHpPct", potHpPct) else potHpPct).coerceIn(50, 99),
            followLeader = if (patch.has("followLeader")) patch.optBoolean("followLeader", followLeader) else followLeader,
            autoAntiReflect = if (patch.has("autoAntiReflect")) patch.optBoolean("autoAntiReflect", autoAntiReflect) else autoAntiReflect,
            reflectSkillMode = if (patch.has("reflectSkillMode")) {
                val m = patch.optString("reflectSkillMode", reflectSkillMode)
                if (m in setOf("auto", "1x", "3x", "150x")) m else "auto"
            } else reflectSkillMode,
            memberReflectSkillModes = nextMemberModes,
            autoClaimXpAndMail = if (patch.has("autoClaimXpAndMail")) patch.optBoolean("autoClaimXpAndMail", autoClaimXpAndMail) else autoClaimXpAndMail,
            autoOpenChests = if (patch.has("autoOpenChests")) patch.optBoolean("autoOpenChests", autoOpenChests) else autoOpenChests,
            autoUnlockAndFunnel = if (patch.has("autoUnlockAndFunnel")) patch.optBoolean("autoUnlockAndFunnel", autoUnlockAndFunnel) else autoUnlockAndFunnel,
            funnelChestsToMain = if (patch.has("funnelChestsToMain")) patch.optBoolean("funnelChestsToMain", funnelChestsToMain) else funnelChestsToMain,
            chestMaxExpPctPerDay = (if (patch.has("chestMaxExpPctPerDay")) patch.optInt("chestMaxExpPctPerDay", chestMaxExpPctPerDay) else chestMaxExpPctPerDay).coerceIn(0, 100),
            paidBlockedTodayDate = if (patch.has("paidBlockedTodayDate")) patch.optString("paidBlockedTodayDate", paidBlockedTodayDate).trim() else paidBlockedTodayDate,
            lastRunDate = if (patch.has("lastRunDate")) patch.optString("lastRunDate", lastRunDate).trim() else lastRunDate
        )
    }

    companion object {
        fun fromJson(obj: JSONObject?): VuotAiSettings {
            val base = VuotAiSettings()
            return if (obj == null) base else base.mergePatch(obj)
        }
    }
}

data class VuotAiHistoryEntry(
    val at: Long = System.currentTimeMillis(),
    val vnDate: String = "",
    val pay: Boolean = false,
    val stageReached: Int = 0,
    val cleared29: Boolean = false,
    val code: String = "",
    val members: List<String> = emptyList(),
    val status: String = "done",
    val note: String = ""
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("at", at)
        put("vnDate", vnDate)
        put("pay", pay)
        put("stageReached", stageReached)
        put("cleared29", cleared29)
        put("code", code)
        put("members", JSONArray(members))
        put("status", status)
        put("note", note)
    }

    companion object {
        fun fromJson(obj: JSONObject?): VuotAiHistoryEntry? {
            if (obj == null) return null
            val stage = obj.optInt("stageReached", 0).coerceIn(0, 29)
            val arr = obj.optJSONArray("members")
            val mem = if (arr != null) (0 until arr.length()).mapNotNull { arr.optString(it, "").trim().ifEmpty { null } }.take(6) else emptyList()
            return VuotAiHistoryEntry(
                at = obj.optLong("at", System.currentTimeMillis()),
                vnDate = obj.optString("vnDate", ""),
                pay = obj.optBoolean("pay", false),
                stageReached = stage,
                cleared29 = obj.optBoolean("cleared29", stage >= 29) || stage >= 29,
                code = obj.optString("code", ""),
                members = mem,
                status = obj.optString("status", "done").ifBlank { "done" },
                note = obj.optString("note", "").take(240)
            )
        }
    }
}

data class AppSettings(
    val port: Int = 8798,
    val gameUrl: String = DEFAULT_GAME_URL,
    val headless: Boolean = true,
    val blockHeavyAssets: Boolean = true,
    val disableCanvasRender: Boolean = true,
    val lowRamMode: Boolean = true,
    val humanMode: Boolean = false,
    val maxConcurrentTabs: Int = 4, // Optimal default for 6-8GB RAM phones (up to 8/IP)
    val fpsHeadlessMs: Int = 150,
    val staggerLoginMs: Int = 5000,
    val softReloadMinutes: Int = 240,
    val goldRebalanceEnabled: Boolean = false,
    val goldSetShareEnabled: Boolean = false,
    val horseShareEnabled: Boolean = false,
    val horseAutoOpenChests: Boolean = false,
    val horseAutoSellExcess: Boolean = false,
    val goldMinKeepVan: Int = 12000,
    val goldTargetTopupVan: Int = 18000,
    val goldDonorReserveVan: Int = 25000,
    val marketSellShardMinPrice: Int = 2000,
    val marketSellShardExcludeGrps: List<Int> = emptyList(),
    val maxAccountsPerIp: Int = MAX_ACCOUNTS_PER_IP,
    val shiftRotationEnabled: Boolean = true,
    val shiftDurationMinutes: Int = 90,
    val autoSwitchWhenDailyDone: Boolean = true,
    val schedulerMode: String = "DYNAMIC_QUEUE",
    val mainYieldSlotWhenDone: Boolean = true,
    val maxMinutesPerAccount: Int = 120,
    val bossHkSchedulerEnabled: Boolean = true,
    val bossHkMode: String = "AUTO",
    val bossHkPrepMinutes: Int = 3,
    val bossHkMaxFightMinutes: Int = 0,
    val bossHkBurstMaxTabs: Int = 8,
    val smartScale8to16: Boolean = false,
    val deviceIdSeed: String = "",
    val towerDailyLimit2000Migrated: Boolean = true,
    val towerDailyLimit500Rev2Migrated: Boolean = true,
    val githubRepo: String = DEFAULT_GITHUB_REPO,
    val githubBranch: String = "main",
    val vuotAi: VuotAiSettings = VuotAiSettings()
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("port", port)
        put("gameUrl", gameUrl)
        put("headless", headless)
        put("blockHeavyAssets", blockHeavyAssets)
        put("disableCanvasRender", disableCanvasRender)
        put("lowRamMode", lowRamMode)
        put("humanMode", humanMode)
        put("maxConcurrentTabs", maxConcurrentTabs)
        put("fpsHeadlessMs", fpsHeadlessMs)
        put("staggerLoginMs", staggerLoginMs)
        put("softReloadMinutes", softReloadMinutes)
        put("goldRebalanceEnabled", goldRebalanceEnabled)
        put("goldSetShareEnabled", goldSetShareEnabled)
        put("horseShareEnabled", horseShareEnabled)
        put("horseAutoOpenChests", horseAutoOpenChests)
        put("horseAutoSellExcess", horseAutoSellExcess)
        put("goldMinKeepVan", goldMinKeepVan)
        put("goldTargetTopupVan", goldTargetTopupVan)
        put("goldDonorReserveVan", goldDonorReserveVan)
        put("marketSellShardMinPrice", marketSellShardMinPrice)
        put("marketSellShardExcludeGrps", JSONArray(marketSellShardExcludeGrps))
        put("maxAccountsPerIp", maxAccountsPerIp)
        put("shiftRotationEnabled", shiftRotationEnabled)
        put("shiftDurationMinutes", shiftDurationMinutes)
        put("autoSwitchWhenDailyDone", autoSwitchWhenDailyDone)
        put("schedulerMode", schedulerMode)
        put("mainYieldSlotWhenDone", mainYieldSlotWhenDone)
        put("maxMinutesPerAccount", maxMinutesPerAccount)
        put("bossHkSchedulerEnabled", bossHkSchedulerEnabled)
        put("bossHkMode", bossHkMode)
        put("bossHkPrepMinutes", bossHkPrepMinutes)
        put("bossHkMaxFightMinutes", bossHkMaxFightMinutes)
        put("bossHkBurstMaxTabs", bossHkBurstMaxTabs)
        put("smartScale8to16", smartScale8to16)
        put("deviceIdSeed", deviceIdSeed)
        put("towerDailyLimit2000Migrated", towerDailyLimit2000Migrated)
        put("towerDailyLimit500Rev2Migrated", towerDailyLimit500Rev2Migrated)
        put("githubRepo", githubRepo)
        put("githubBranch", githubBranch)
        put("vuotAi", vuotAi.toJson())
    }

    fun mergePatch(patch: JSONObject): AppSettings {
        val rawMode = if (patch.has("schedulerMode")) patch.optString("schedulerMode", schedulerMode) else schedulerMode
        val rawBossMode = if (patch.has("bossHkMode")) patch.optString("bossHkMode", bossHkMode) else bossHkMode
        val nextMinKeep = (if (patch.has("goldMinKeepVan")) patch.optInt("goldMinKeepVan", goldMinKeepVan) else goldMinKeepVan).coerceIn(1000, 500000)
        val nextTargetTopup = (if (patch.has("goldTargetTopupVan")) patch.optInt("goldTargetTopupVan", goldTargetTopupVan) else goldTargetTopupVan).coerceIn(nextMinKeep + 1000, 1000000)
        val nextDonorReserve = (if (patch.has("goldDonorReserveVan")) patch.optInt("goldDonorReserveVan", goldDonorReserveVan) else goldDonorReserveVan).coerceIn(5000, 2000000)
        val nextMktMinPrice = (if (patch.has("marketSellShardMinPrice")) patch.optInt("marketSellShardMinPrice", marketSellShardMinPrice) else marketSellShardMinPrice).coerceIn(1, 50000000)
        val nextMktExcludeGrps = if (patch.has("marketSellShardExcludeGrps")) {
            val arr = patch.optJSONArray("marketSellShardExcludeGrps")
            if (arr != null) {
                (0 until arr.length()).map { arr.optInt(it, 0) }.filter { it in 1..28 }.distinct()
            } else marketSellShardExcludeGrps
        } else marketSellShardExcludeGrps
        return copy(
            port = (if (patch.has("port")) patch.optInt("port", port) else port).coerceIn(1024, 65535),
            gameUrl = (if (patch.has("gameUrl")) patch.optString("gameUrl", gameUrl) else gameUrl).trim().ifBlank { DEFAULT_GAME_URL },
            headless = if (patch.has("headless")) patch.optBoolean("headless", headless) else headless,
            blockHeavyAssets = if (patch.has("blockHeavyAssets")) patch.optBoolean("blockHeavyAssets", blockHeavyAssets) else blockHeavyAssets,
            disableCanvasRender = if (patch.has("disableCanvasRender")) patch.optBoolean("disableCanvasRender", disableCanvasRender) else disableCanvasRender,
            lowRamMode = if (patch.has("lowRamMode")) patch.optBoolean("lowRamMode", lowRamMode) else lowRamMode,
            humanMode = if (patch.has("humanMode")) patch.optBoolean("humanMode", humanMode) else humanMode,
            maxConcurrentTabs = (if (patch.has("maxConcurrentTabs")) patch.optInt("maxConcurrentTabs", maxConcurrentTabs) else maxConcurrentTabs).coerceIn(0, 24),
            fpsHeadlessMs = (if (patch.has("fpsHeadlessMs")) patch.optInt("fpsHeadlessMs", fpsHeadlessMs) else fpsHeadlessMs).coerceIn(50, 500),
            staggerLoginMs = (if (patch.has("staggerLoginMs")) patch.optInt("staggerLoginMs", staggerLoginMs) else staggerLoginMs).coerceIn(1000, 30000),
            softReloadMinutes = (if (patch.has("softReloadMinutes")) patch.optInt("softReloadMinutes", softReloadMinutes) else softReloadMinutes).coerceIn(30, 1440),
            goldRebalanceEnabled = if (patch.has("goldRebalanceEnabled")) patch.optBoolean("goldRebalanceEnabled", goldRebalanceEnabled) else goldRebalanceEnabled,
            goldSetShareEnabled = if (patch.has("goldSetShareEnabled")) patch.optBoolean("goldSetShareEnabled", goldSetShareEnabled) else goldSetShareEnabled,
            horseShareEnabled = if (patch.has("horseShareEnabled")) patch.optBoolean("horseShareEnabled", horseShareEnabled) else horseShareEnabled,
            horseAutoOpenChests = if (patch.has("horseAutoOpenChests")) patch.optBoolean("horseAutoOpenChests", horseAutoOpenChests) else horseAutoOpenChests,
            horseAutoSellExcess = if (patch.has("horseAutoSellExcess")) patch.optBoolean("horseAutoSellExcess", horseAutoSellExcess) else horseAutoSellExcess,
            goldMinKeepVan = nextMinKeep,
            goldTargetTopupVan = nextTargetTopup,
            goldDonorReserveVan = nextDonorReserve,
            marketSellShardMinPrice = nextMktMinPrice,
            marketSellShardExcludeGrps = nextMktExcludeGrps,
            maxAccountsPerIp = (if (patch.has("maxAccountsPerIp")) patch.optInt("maxAccountsPerIp", maxAccountsPerIp) else maxAccountsPerIp).coerceIn(1, MAX_ACCOUNTS_PER_IP),
            shiftRotationEnabled = if (patch.has("shiftRotationEnabled")) patch.optBoolean("shiftRotationEnabled", shiftRotationEnabled) else shiftRotationEnabled,
            shiftDurationMinutes = (if (patch.has("shiftDurationMinutes")) patch.optInt("shiftDurationMinutes", shiftDurationMinutes) else shiftDurationMinutes).coerceIn(10, 720),
            autoSwitchWhenDailyDone = if (patch.has("autoSwitchWhenDailyDone")) patch.optBoolean("autoSwitchWhenDailyDone", autoSwitchWhenDailyDone) else autoSwitchWhenDailyDone,
            schedulerMode = if (rawMode in listOf("FIXED_SHIFT", "KEEP_ALL_RUNNING")) rawMode else "DYNAMIC_QUEUE",
            mainYieldSlotWhenDone = if (patch.has("mainYieldSlotWhenDone")) patch.optBoolean("mainYieldSlotWhenDone", mainYieldSlotWhenDone) else mainYieldSlotWhenDone,
            maxMinutesPerAccount = (if (patch.has("maxMinutesPerAccount")) patch.optInt("maxMinutesPerAccount", maxMinutesPerAccount) else maxMinutesPerAccount).coerceIn(15, 720),
            bossHkSchedulerEnabled = if (patch.has("bossHkSchedulerEnabled")) patch.optBoolean("bossHkSchedulerEnabled", bossHkSchedulerEnabled) else bossHkSchedulerEnabled,
            bossHkMode = if (rawBossMode in listOf("AUTO", "RELAY_WAVE", "ALL_GROUPS_BURST")) rawBossMode else "AUTO",
            bossHkPrepMinutes = (if (patch.has("bossHkPrepMinutes")) patch.optInt("bossHkPrepMinutes", bossHkPrepMinutes) else bossHkPrepMinutes).coerceIn(1, 10),
            bossHkMaxFightMinutes = (if (patch.has("bossHkMaxFightMinutes")) patch.optInt("bossHkMaxFightMinutes", bossHkMaxFightMinutes) else bossHkMaxFightMinutes).coerceIn(0, 30),
            bossHkBurstMaxTabs = (if (patch.has("bossHkBurstMaxTabs")) patch.optInt("bossHkBurstMaxTabs", bossHkBurstMaxTabs) else bossHkBurstMaxTabs).coerceIn(2, 16),
            smartScale8to16 = if (patch.has("smartScale8to16")) patch.optBoolean("smartScale8to16", smartScale8to16) else smartScale8to16,
            deviceIdSeed = (if (patch.has("deviceIdSeed")) patch.optString("deviceIdSeed", deviceIdSeed) else deviceIdSeed).trim(),
            towerDailyLimit2000Migrated = if (patch.has("towerDailyLimit2000Migrated")) patch.optBoolean("towerDailyLimit2000Migrated", towerDailyLimit2000Migrated) else towerDailyLimit2000Migrated,
            towerDailyLimit500Rev2Migrated = if (patch.has("towerDailyLimit500Rev2Migrated")) patch.optBoolean("towerDailyLimit500Rev2Migrated", towerDailyLimit500Rev2Migrated) else towerDailyLimit500Rev2Migrated,
            githubRepo = (if (patch.has("githubRepo")) patch.optString("githubRepo", githubRepo) else githubRepo).trim().ifBlank { DEFAULT_GITHUB_REPO },
            githubBranch = (if (patch.has("githubBranch")) patch.optString("githubBranch", githubBranch) else githubBranch).trim().ifBlank { "main" },
            vuotAi = if (patch.has("vuotAi")) {
                val vo = patch.optJSONObject("vuotAi")
                if (vo != null) vuotAi.mergePatch(vo) else vuotAi
            } else vuotAi
        )
    }

    companion object {
        fun fromJson(obj: JSONObject?): AppSettings {
            val base = AppSettings()
            if (obj == null) return base
            val migrated = obj.optBoolean("towerDailyLimit2000Migrated", false)
            val migrated500Rev2 = obj.optBoolean("towerDailyLimit500Rev2Migrated", false)
            return base.mergePatch(obj).copy(towerDailyLimit2000Migrated = migrated, towerDailyLimit500Rev2Migrated = migrated500Rev2)
        }
    }
}

data class WorkerRuntimeState(
    val accountId: String,
    var slotIndex: Int = 0, // 1..8 when bound to :slotN
    var status: String = "STOPPED", // STOPPED | STARTING | LOGGING_IN | RUNNING | PAUSED_VISIBLE | TRANSFERRING | ERROR
    var phase: String = "OFFLINE",
    var error: String = "",
    var charName: String = "",
    var sectShort: String = "",
    var sectName: String = "",
    var mainSkill: String = "",
    var gold: Long = 0L,
    var knb: Long = 0L,
    var mapName: String = "",
    var actionStatus: String = "",
    var telemetry: JSONObject = JSONObject(),
    var heapMb: Double = 0.0,
    var manualPaused: Boolean = false,
    var startedAt: Long? = null,
    var lastSeenAt: Long? = null,
    var lastTransferAt: Long? = null,
    var nextTransferAt: Long = 0L,
    var horseSummary: JSONObject? = null,
    var captainRelayHoldUntil: Long = 0L,
    var lastMailClaimedAt: Long = 0L,
    var autoInstalled: Boolean = false,
    var launchGen: Int = 0,
    var mailSweepOnly: Boolean = false,
    var finishingOut: Boolean = false,
    var bossSlotStartedAt: Long = 0L,
    var bossSlotTrackedId: String = "",
    var bossSlotTimedId: String = "",
    var dhbDoneSeenAt: Long = 0L,
    var towerMeasureStartAt: Long = 0L,
    var towerMeasureStartFloor: Int = -1,
    var towerLatestFloor: Int = -1,
    var towerAbsFloor: Int = 0,
    var towerStartFloorToday: Int = -1,
    var towerLastInTowerFloor: Int = 0,
    var towerClearedToday: Int = 0,
    var towerTrackDate: String = "",
    var towerLiveFpm: Double = -1.0,
    var towerSampleReady: Boolean = false,
    var expPerHour: Long = 0L,
    var goldPerMin: Long = 0L,
    var stallAlert: String = "",
    var proxyDead: Boolean = false,
    var keepAllDoneLoggedDate: String = "",
    var lastTowerMetricPersistAt: Long = 0L,
    var lastRunMeterAt: Long = 0L,
    var effectiveProxyGroupId: String = "",
    var ipFullStreak: Int = 0,
    var kickRecoverStreak: Int = 0,
    var inspectOpenedAt: Long = 0L,
    var wasRunningBeforeInspect: Boolean = false
)

data class LogEntry(
    val id: String,
    val at: String,
    val accountId: String?,
    val tag: String,
    val level: String,
    val message: String
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("at", at)
        put("accountId", accountId ?: JSONObject.NULL)
        put("tag", tag)
        put("level", level)
        put("message", message)
    }
}

data class ParsedProxy(
    val proxyUrl: String,
    val username: String,
    val password: String
)

fun normNoAccent(s: String?): String {
    val raw = (s ?: "").trim()
    if (raw.isEmpty()) return ""
    val nfd = Normalizer.normalize(raw, Normalizer.Form.NFD)
    return nfd.replace(Regex("[\\u0300-\\u036f]"), "")
        .replace('đ', 'd')
        .replace('Đ', 'd')
        .lowercase()
        .replace(Regex("\\s+"), " ")
        .trim()
}

fun normalizeDoiNguyenLieuJson(rawVal: Any?): List<String> {
    val rawList = when (rawVal) {
        is JSONArray -> (0 until rawVal.length()).map { rawVal.optString(it) }
        is Iterable<*> -> rawVal.map { it?.toString() ?: "" }
        else -> (rawVal?.toString() ?: "").split(Regex("[,;\\r\\n]+"))
    }
    return normalizeDoiNguyenLieu(rawList)
}

fun normalizeTowerMode(rawMode: String?, fallback: String = "AUTO"): String {
    val m = (rawMode ?: "").uppercase().trim()
    return if (m in listOf("AUTO", "NORMAL", "ORBIT", "CORNER")) m else fallback
}

private val SECT_ALIAS_LIST = listOf(
    Triple("TL", "Thiếu Lâm", listOf("thieu lam", "shaolin", "sl")),
    Triple("TV", "Thiên Vương", listOf("thien vuong", "tianwang", "tw")),
    Triple("ĐM", "Đường Môn", listOf("duong mon", "tangmen", "tm", "dm")),
    Triple("NĐ", "Ngũ Độc", listOf("ngu doc", "wudu", "nd")),
    Triple("NM", "Nga Mi", listOf("nga mi", "nga my", "emei", "em", "nm")),
    Triple("TY", "Thúy Yên", listOf("thuy yen", "cuiyan", "cy", "ty")),
    Triple("CB", "Cái Bang", listOf("cai bang", "gaibang", "gb", "cb")),
    Triple("TN", "Thiên Nhẫn", listOf("thien nhan", "tianren", "tr", "tn")),
    Triple("VĐ", "Võ Đang", listOf("vo dang", "wudang", "wd", "vd")),
    Triple("CL", "Côn Lôn", listOf("con lon", "con luan", "kunlun", "kl", "cl")),
    Triple("HS", "Hoa Sơn", listOf("hoa son", "huashan", "hs"))
)

fun normalizeSectInfo(sectShort: String = "", sectName: String = "", mainSkill: String = ""): Triple<String, String, String> {
    val cleanShort = sectShort.trim()
    val cleanSect = sectName.trim()
    val cleanSkill = mainSkill.trim()
    val fName = normNoAccent(cleanSect).replace(Regex("[^a-z0-9\\s]"), " ").replace(Regex("\\s+"), " ").trim()
    var matched = SECT_ALIAS_LIST.firstOrNull { (_, _, keys) ->
        fName.isNotEmpty() && keys.any { k -> fName == k || (k.length >= 4 && fName.contains(k)) }
    }
    val fShortLeft = normNoAccent(cleanShort.substringBefore('-')).replace(Regex("[^a-z0-9\\s]"), " ").trim()
    if (matched == null && fShortLeft.isNotEmpty()) {
        matched = SECT_ALIAS_LIST.firstOrNull { (_, _, keys) -> keys.any { k -> fShortLeft == k } }
    }
    val finalSect = matched?.second ?: cleanSect
    val finalShort = if (matched != null) {
        val skPart = if (cleanShort.contains('-')) cleanShort.substringAfter('-').trim() else ""
        if (skPart.isNotEmpty()) "${matched.first}-$skPart" else matched.first
    } else cleanShort
    return Triple(finalShort, finalSect, cleanSkill)
}

fun normalizeDoiNguyenLieu(list: List<String>): List<String> {
    val seen = HashSet<String>()
    val out = ArrayList<String>(list.size)

    for (entry in list) {
        val label = entry.trim()
        if (label.isEmpty() || label == "*" || label == "__ALL_OTHERS__") continue
        val rawKey = normNoAccent(label)
        val key = if (rawKey == "tieu hong bao") "hong bao" else rawKey
        if (key.isEmpty() || seen.contains(key)) continue
        seen.add(key)
        out.add(if (rawKey == "tieu hong bao") "Hồng Bao" else label)
    }
    return out
}

fun parseProxyInput(raw: String?, schemeHint: String = "http"): ParsedProxy {
    val s = (raw ?: "").trim()
    if (s.isEmpty()) return ParsedProxy("", "", "")
    val defScheme = when (schemeHint.trim().lowercase()) {
        "socks5" -> "socks5"
        "socks4" -> "socks4"
        "https" -> "https"
        else -> "http"
    }

    if (!s.contains("://")) {
        val parts = s.split(':')
        if (parts.size >= 4 && parts[1].trim().matches(Regex("^\\d+$"))) {
            return ParsedProxy(
                proxyUrl = "$defScheme://${parts[0].trim()}:${parts[1].trim()}",
                username = parts[2].trim(),
                password = parts.drop(3).joinToString(":").trim()
            )
        }
        if (parts.size == 2 && parts[1].trim().matches(Regex("^\\d+$"))) {
            return ParsedProxy("$defScheme://${parts[0].trim()}:${parts[1].trim()}", "", "")
        }
    }

    val withScheme = if (s.contains("://")) s else "$defScheme://$s"
    val uri = try {
        java.net.URI(withScheme)
    } catch (err: Exception) {
        throw IllegalArgumentException("Proxy không hợp lệ \"$s\": ${err.message}")
    }
    val scheme = (uri.scheme ?: "").lowercase()
    if (scheme !in listOf("http", "https", "socks4", "socks5")) {
        throw IllegalArgumentException("Proxy không hỗ trợ giao thức: $scheme")
    }
    val host = uri.host ?: ""
    val port = uri.port
    if (host.isBlank() || port <= 0) {
        throw IllegalArgumentException("Proxy thiếu IP hoặc port")
    }
    val userInfo = uri.rawUserInfo ?: ""
    val uiParts = if (userInfo.isNotEmpty()) userInfo.split(':', limit = 2) else emptyList()
    val user = if (uiParts.isNotEmpty()) URLDecoder.decode(uiParts[0], "UTF-8") else ""
    val pass = if (uiParts.size > 1) URLDecoder.decode(uiParts[1], "UTF-8") else ""
    return ParsedProxy("$scheme://$host:$port", user, pass)
}

data class ParsedBulkRow(
    val account: AccountRecord,
    val hasKeepRunningFlag: Boolean
)

private fun parseKeepRunningFlag(raw: String?): Boolean? {
    val s = (raw ?: "").trim().lowercase()
    return when {
        s in listOf("1", "true", "yes", "y", "keep", "giu", "on") -> true
        s in listOf("0", "false", "no", "n", "off", "khong") -> false
        else -> null
    }
}

fun parseBulkAccountRows(
    text: String,
    defaultRole: String = "CLONE",
    defaultProxyGroupId: String = "direct",
    defaultMainAccountId: String = ""
): List<ParsedBulkRow> {
    val rawStr = text.trim()
    if (rawStr.isEmpty()) return emptyList()
    val out = ArrayList<ParsedBulkRow>()
    if (rawStr.startsWith("[") || rawStr.startsWith("{")) {
        try {
            val arr = if (rawStr.startsWith("[")) {
                JSONArray(rawStr)
            } else {
                JSONObject(rawStr).optJSONArray("accounts")
            }
            if (arr != null) {
                for (i in 0 until arr.length()) {
                    val item = arr.optJSONObject(i) ?: continue
                    val username = item.optString("username", "").trim()
                    val password = item.optString("password", "").trim()
                    if (username.isEmpty() || password.isEmpty()) continue
                    val roleRaw = item.optString("role", defaultRole).trim().ifEmpty { defaultRole }.uppercase()
                    val role = if (roleRaw == "MAIN") "MAIN" else "CLONE"
                    val proxyGroupId = item.optString("proxyGroupId", defaultProxyGroupId).trim().ifEmpty { defaultProxyGroupId }
                    val charName = item.optString("charName", "").trim()
                    val hasKeep = item.has("keepRunningAfterDaily") || item.has("keepRunning")
                    val keepFlag = when {
                        item.has("keepRunningAfterDaily") -> item.optBoolean("keepRunningAfterDaily", false)
                        item.has("keepRunning") -> item.optBoolean("keepRunning", false)
                        else -> false
                    }
                    out.add(
                        ParsedBulkRow(
                            account = AccountRecord(
                                username = username,
                                password = password,
                                role = role,
                                proxyGroupId = proxyGroupId,
                                charName = charName,
                                mainAccountId = item.optString("mainAccountId", defaultMainAccountId),
                                keepRunningAfterDaily = keepFlag,
                                autoConfig = AutoConfig.defaultForRole(role)
                            ),
                            hasKeepRunningFlag = hasKeep
                        )
                    )
                }
                return out
            }
        } catch (_: Throwable) {}
    }

    for (rawLine in rawStr.split(Regex("\\r?\\n"))) {
        val line = rawLine.trim()
        if (line.isEmpty() || line.startsWith("#") || line.startsWith("//")) continue
        val sep = when {
            line.contains('|') -> '|'
            line.contains('\t') -> '\t'
            line.contains(';') -> ';'
            line.contains(',') -> ','
            else -> ':'
        }
        val parts = line.split(sep)
        val username = parts.getOrNull(0)?.trim() ?: ""
        val password = parts.getOrNull(1)?.trim() ?: ""
        if (username.isEmpty() || password.isEmpty()) continue
        val roleRaw = (parts.getOrNull(2)?.trim()?.takeIf { it.isNotEmpty() } ?: defaultRole).uppercase()
        val role = if (roleRaw == "MAIN") "MAIN" else "CLONE"
        val proxyGroupId = parts.getOrNull(3)?.trim()?.takeIf { it.isNotEmpty() } ?: defaultProxyGroupId
        val charName = parts.getOrNull(4)?.trim() ?: ""
        val keepParsed = parseKeepRunningFlag(parts.getOrNull(5))
        out.add(
            ParsedBulkRow(
                account = AccountRecord(
                    username = username,
                    password = password,
                    role = role,
                    proxyGroupId = proxyGroupId,
                    charName = charName,
                    mainAccountId = defaultMainAccountId,
                    keepRunningAfterDaily = (keepParsed == true),
                    autoConfig = AutoConfig.defaultForRole(role)
                ),
                hasKeepRunningFlag = (keepParsed != null)
            )
        )
    }
    return out
}

fun parseBulkAccounts(
    text: String,
    defaultRole: String = "CLONE",
    defaultProxyGroupId: String = "direct",
    defaultMainAccountId: String = ""
): List<AccountRecord> =
    parseBulkAccountRows(text, defaultRole, defaultProxyGroupId, defaultMainAccountId).map { it.account }
