package com.volam.cloneandroid

import com.volam.cloneandroid.core.BOSS_HK_SLOTS_MIN
import com.volam.cloneandroid.core.CoordinatorService
import com.volam.cloneandroid.core.TOWER_EVAL_MIN_AGE_MS
import com.volam.cloneandroid.core.TOWER_PROTECT_FLOOR
import com.volam.cloneandroid.core.buildShiftPlan
import com.volam.cloneandroid.core.canStartAccountOnIp
import com.volam.cloneandroid.core.computeTowerSpeedEvaluation
import com.volam.cloneandroid.core.evaluateAccountFarmDone
import com.volam.cloneandroid.core.hasIncompleteServerConfirmedDaily
import com.volam.cloneandroid.core.getBossHkWindow
import com.volam.cloneandroid.core.normalizeSlotId
import com.volam.cloneandroid.core.selectBossHkWavePlan
import com.volam.cloneandroid.core.selectNextAccountsForDynamicQueue
import com.volam.cloneandroid.core.selectTowerSpeedSwapPlan
import com.volam.cloneandroid.core.GitHubUpdater
import com.volam.cloneandroid.ui.InspectActivity
import com.volam.cloneandroid.data.AccountRecord
import com.volam.cloneandroid.data.AutoConfig
import com.volam.cloneandroid.data.ConfigStore
import com.volam.cloneandroid.data.DailyProgress
import com.volam.cloneandroid.data.ProxyGroup
import com.volam.cloneandroid.data.TransferConfig
import com.volam.cloneandroid.data.WorkerRuntimeState
import com.volam.cloneandroid.data.normalizeDoiNguyenLieu
import com.volam.cloneandroid.data.parseBulkAccounts
import com.volam.cloneandroid.data.parseProxyInput
import com.volam.cloneandroid.inject.JsScripts
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.Calendar
import java.util.TimeZone

class ShiftSchedulerAndStoreTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun vnTimeMs(hour: Int, minute: Int, year: Int = 2026, month: Int = 12, day: Int = 10): Long {
        val cal = Calendar.getInstance(TimeZone.getTimeZone("GMT+7"))
        cal.set(Calendar.YEAR, year)
        cal.set(Calendar.MONTH, month - 1)
        cal.set(Calendar.DAY_OF_MONTH, day)
        cal.set(Calendar.HOUR_OF_DAY, hour)
        cal.set(Calendar.MINUTE, minute)
        cal.set(Calendar.SECOND, 0)
        cal.set(Calendar.MILLISECOND, 0)
        return cal.timeInMillis
    }

    @Test
    fun compactPresetAndHelpers_workAsExpected() {
        val preset = AutoConfig.compactFarmPreset()
        assertTrue(preset.dt)
        assertTrue(preset.pb)
        assertEquals(listOf("Đại Hồng Bao"), preset.doiNguyenLieu)
        assertTrue(preset.dungDaiHongBao)
        assertFalse(preset.pd)
        assertFalse(preset.st)
        assertFalse(preset.tbk)
        assertFalse(preset.thap)
        assertTrue(preset.afterDailyEnabled)

        val normalized = normalizeDoiNguyenLieu(listOf("Bạc", "Đại Hồng Bao", "Đại Hồng Bao", "Kinh Nghiệm"))
        assertEquals(listOf("Bạc", "Đại Hồng Bao", "Kinh Nghiệm"), normalized)
        assertEquals(normalized.distinct().size, normalized.size)

        val parsed = parseProxyInput("user1:pass1@103.1.2.3:8080")
        assertEquals("http://103.1.2.3:8080", parsed.proxyUrl)
        assertEquals("user1", parsed.username)
        assertEquals("pass1", parsed.password)

        val bulk = parseBulkAccounts(
            """
            main01|passM|MAIN|direct
            clone01|pass1|CLONE|direct
            clone02|pass2
            """.trimIndent(),
            defaultMainAccountId = "main_id"
        )
        assertEquals(3, bulk.size)
        assertEquals("MAIN", bulk[0].role)
        assertEquals("CLONE", bulk[1].role)
        assertEquals("main_id", bulk[1].mainAccountId)
    }

    @Test
    fun configStore_persistsAccountsTransfersDailyProgressAndPresets() {
        val storeDir: File = tempFolder.newFolder("store")
        val store = ConfigStore(storeDir)
        store.load()

        // Mobile 6-8GB defaults: maxConcurrentTabs = 4
        assertEquals(4, store.getSettings().maxConcurrentTabs)

        val mainAcc = store.upsertAccount(
            JSONObject()
                .put("id", "main_1")
                .put("username", "mainuser")
                .put("password", "secret")
                .put("role", "MAIN")
                .put("charName", "DaiCaMain")
        )
        val (imported, warnings) = store.bulkImportAccounts(
            "clone_a|p1|CLONE|direct\nclone_b|p2|CLONE|direct",
            defaultRole = "CLONE",
            defaultProxyGroupId = "direct",
            defaultMainAccountId = mainAcc.id
        )
        assertEquals(2, imported.size)
        assertTrue(warnings.isEmpty())

        store.recordTransferStats(imported[0].id, gold = 5000L, knb = 120L, items = 3)
        val updatedClone = store.getAccount(imported[0].id)!!
        assertEquals(120L, updatedClone.stats.totalKnbSent)
        assertEquals(3, updatedClone.stats.totalItemsSent)

        assertTrue(store.markAccountFarmDone(imported[0].id, "2026-12-10"))
        assertTrue(store.markAccountBossSlotDone(imported[0].id, "12:00", "2026-12-10"))
        val reloaded = ConfigStore(storeDir)
        reloaded.load()
        val afterReload = reloaded.getAccount(imported[0].id)!!
        assertEquals("2026-12-10", afterReload.dailyProgress.farmDoneDate)
        assertTrue(afterReload.dailyProgress.bossHkSlotsDone.contains("12:00"))

        val updatedCount = reloaded.applyAutoToAllAccounts(JSONObject().put("dt", true).put("pb", false))
        assertEquals(3, updatedCount)
        assertFalse(reloaded.getAccount(mainAcc.id)!!.autoConfig.pb)

        assertEquals(3, reloaded.resetAllTransferStats())
        assertEquals(0L, reloaded.getAccount(imported[0].id)!!.stats.totalKnbSent)
        assertEquals(3, reloaded.resetDailyProgress(null))
        assertEquals("", reloaded.getAccount(imported[0].id)!!.dailyProgress.farmDoneDate)
    }

    @Test
    fun bossHkWindow_coversAllFourVnSlots() {
        assertEquals(2, BOSS_HK_SLOTS_MIN.size)
        assertEquals("2026-12-5_720", normalizeSlotId("2026-12-05_720"))
        assertEquals("2026-1-10_1200", normalizeSlotId("2026-01-10_1200"))

        val prep = getBossHkWindow(vnTimeMs(11, 58), prepMinutes = 3, durationMinutes = 30)
        assertTrue(prep.active)
        assertEquals("PREP", prep.phase)
        assertEquals("2026-12-10_720", prep.slotId)
        assertEquals("12:00", prep.label)

        val live2200 = getBossHkWindow(vnTimeMs(22, 25), prepMinutes = 3)
        assertTrue(live2200.active)
        assertEquals("FIGHT", live2200.phase)
        assertEquals("2026-12-10_1320", live2200.slotId)
        assertEquals("22:00", live2200.label)
        assertEquals(5, live2200.minutesRemaining)

        val idle = getBossHkWindow(vnTimeMs(12, 30), prepMinutes = 3)
        assertFalse(idle.active)
        assertEquals("IDLE", idle.phase)
        assertEquals("22:00", idle.nextLabel)
    }

    @Test
    fun evaluateAccountFarmDone_handlesSettlingTasksDhbAndKnb() {
        val store = ConfigStore(tempFolder.newFolder("eval"))
        store.load()
        val settings = store.getSettings()
        val acc = store.upsertAccount(
            JSONObject()
                .put("id", "c1")
                .put("username", "c1")
                .put("role", "CLONE")
                .put(
                    "autoConfig",
                    AutoConfig.compactFarmPreset().toJson().put("knbMua", 1000)
                )
        )
        val now = 1_765_350_000_000L

        // Settling guard (< 60s since startedAt)
        val earlyRt = WorkerRuntimeState(
            accountId = acc.id,
            status = "RUNNING",
            autoInstalled = true,
            startedAt = now - 30_000L,
            telemetry = JSONObject()
                .put("dtDone", true)
                .put("pbDone", true)
                .put("dhbInBag", 0)
                .put("dhbDone", 1)
                .put("knbRem", 0)
        )
        val evalEarly = evaluateAccountFarmDone(acc, earlyRt, settings, "2026-12-10", now)
        assertFalse(evalEarly.done)

        // Waiting for PB + KNB + ĐHB + Mở ĐHB
        val busyRt = WorkerRuntimeState(
            accountId = acc.id,
            status = "RUNNING",
            autoInstalled = true,
            startedAt = now - 180_000L,
            telemetry = JSONObject()
                .put("dtDone", true)
                .put("pbDone", false)
                .put("knbDone", 0)
                .put("knbRem", 500)
                .put("goldNow", 500_000L)
                .put("dhbDone", 0)
                .put("dhbInBag", 2)
        )
        val evalBusy = evaluateAccountFarmDone(acc, busyRt, settings, "2026-12-10", now)
        assertFalse(evalBusy.done)
        assertTrue(evalBusy.waitingFor.contains("PB"))
        assertTrue(evalBusy.waitingFor.contains("KNB"))
        assertTrue(evalBusy.waitingFor.contains("ĐHB"))
        assertTrue(evalBusy.waitingFor.any { it.startsWith("Mở ĐHB") })

        // Complete when DT + PB done, KNB done/low gold, DHB done & DHB opened (dhbInBag == 0)
        val doneRt = WorkerRuntimeState(
            accountId = acc.id,
            status = "RUNNING",
            autoInstalled = true,
            startedAt = now - 200_000L,
            telemetry = JSONObject()
                .put("dtDone", true)
                .put("pbDone", true)
                .put("knbDone", 1000)
                .put("knbRem", 0)
                .put("goldNow", 500L)
                .put("dhbDone", 1)
                .put("dhbInBag", 0)
        )
        val evalDone = evaluateAccountFarmDone(acc, doneRt, settings, "2026-12-10", now)
        assertTrue(evalDone.done)
        assertEquals("COMPLETE", evalDone.reason)

        // Manual/other-app completion flags (knbFlagDone + evAllDone)
        val manualRt = WorkerRuntimeState(
            accountId = acc.id,
            status = "RUNNING",
            autoInstalled = true,
            startedAt = now - 70_000L,
            telemetry = JSONObject()
                .put("dtDone", true)
                .put("pbDone", true)
                .put("knbDone", 0)
                .put("knbFlagDone", true)
                .put("dhbDone", 0)
                .put("evAllDone", true)
                .put("dhbInBag", 0)
        )
        assertTrue(evaluateAccountFarmDone(acc, manualRt, settings, "2026-12-10", now).done)

        // knbAffordable > 0 stays IN_PROGRESS; knbAffordable == 0 waits for knbSynced before 120s
        val canAffordRt = manualRt.copy(
            telemetry = JSONObject()
                .put("dtDone", true)
                .put("pbDone", true)
                .put("knbDone", 0)
                .put("knbAffordable", 50)
                .put("knbSynced", false)
                .put("dhbDone", 1)
                .put("dhbInBag", 0)
        )
        assertFalse(evaluateAccountFarmDone(acc, canAffordRt, settings, "2026-12-10", now).done)

        val unsyncedCantAfford = canAffordRt.copy(
            telemetry = JSONObject(canAffordRt.telemetry.toString()).put("knbAffordable", 0).put("knbSynced", false)
        )
        assertFalse(evaluateAccountFarmDone(acc, unsyncedCantAfford, settings, "2026-12-10", now).done)

        val syncedCantAfford = canAffordRt.copy(
            telemetry = JSONObject()
                .put("dtDone", true)
                .put("pbDone", true)
                .put("knbDone", 0)
                .put("knbAffordable", 0)
                .put("knbSynced", true)
                .put("dhbDone", 0)
                .put("dhbUnavailable", true)
                .put("dhbInBag", 0)
        )
        assertTrue(evaluateAccountFarmDone(acc, syncedCantAfford, settings, "2026-12-10", now).done)

        // Level < 20 exempts DT & KNB
        val lowLevelRt = manualRt.copy(
            telemetry = JSONObject()
                .put("level", 15)
                .put("dtDone", false)
                .put("pbDone", true)
                .put("knbDone", 0)
                .put("knbAffordable", 10)
                .put("dhbDone", 1)
                .put("dhbInBag", 0)
        )
        assertTrue(evaluateAccountFarmDone(acc, lowLevelRt, settings, "2026-12-10", now).done)

        // Chỉ Leo Tháp (thapNeDon = true, thapAfterMode = ORBIT) waits solely for towerDone
        val accOnlyTower = store.upsertAccount(
            JSONObject()
                .put("id", "t_only")
                .put("username", "t_only")
                .put(
                    "autoConfig",
                    AutoConfig.compactFarmPreset().toJson()
                        .put("thapNeDon", true)
                        .put("thapAfterMode", "ORBIT")
                        .put("thapNeDonStyle", "RANGED")
                )
        )
        val towerWaitRt = lowLevelRt.copy(
            accountId = accOnlyTower.id,
            telemetry = JSONObject().put("dtDone", false).put("pbDone", false).put("towerDone", false)
        )
        val evalOnlyWait = evaluateAccountFarmDone(accOnlyTower, towerWaitRt, settings, "2026-12-10", now)
        assertFalse(evalOnlyWait.done)
        assertEquals(listOf("Leo Tháp"), evalOnlyWait.waitingFor)

        val towerDoneRt = towerWaitRt.copy(
            telemetry = JSONObject().put("dtDone", false).put("pbDone", false).put("towerDone", true)
        )
        assertTrue(evaluateAccountFarmDone(accOnlyTower, towerDoneRt, settings, "2026-12-10", now).done)

        // Xong hoạt động -> Leo Tháp (afterDailyEnabled = true, thap = true, afterDailyFarm = false)
        val accAfterTower = store.upsertAccount(
            JSONObject()
                .put("id", "t_after")
                .put("username", "t_after")
                .put(
                    "autoConfig",
                    AutoConfig.compactFarmPreset().toJson()
                        .put("afterDailyEnabled", true)
                        .put("afterDailyFarm", false)
                        .put("thap", true)
                        .put("thapAfterMode", "ORBIT")
                )
        )
        val afterWaitRt = doneRt.copy(
            accountId = accAfterTower.id,
            telemetry = JSONObject(doneRt.telemetry.toString()).put("towerDone", false)
        )
        val evalAfterWait = evaluateAccountFarmDone(accAfterTower, afterWaitRt, settings, "2026-12-10", now)
        assertFalse(evalAfterWait.done)
        assertEquals(listOf("Leo Tháp"), evalAfterWait.waitingFor)

        val afterDoneRt = afterWaitRt.copy(
            telemetry = JSONObject(doneRt.telemetry.toString()).put("towerDone", true)
        )
        assertTrue(evaluateAccountFarmDone(accAfterTower, afterDoneRt, settings, "2026-12-10", now).done)

        // Timeout fallback
        val timeoutRt = busyRt.copy(startedAt = now - (settings.maxMinutesPerAccount * 60_000L + 10_000L))
        val evalTimeout = evaluateAccountFarmDone(acc, timeoutRt, settings, "2026-12-10", now)
        assertTrue(evalTimeout.done)
        assertEquals("TIMEOUT", evalTimeout.reason)
    }

    @Test
    fun dynamicQueueAndIpCap_respectDefault4TabsAndYieldMain() {
        val store = ConfigStore(tempFolder.newFolder("queue"))
        store.load()
        store.updateSettings(JSONObject().put("maxConcurrentTabs", 4))
        val main = store.upsertAccount(JSONObject().put("id", "m1").put("username", "main").put("role", "MAIN"))
        val clones = (1..9).map { i ->
            store.upsertAccount(JSONObject().put("id", "c$i").put("username", "clone$i").put("role", "CLONE"))
        }
        val accounts = store.listAccounts()
        val settings = store.getSettings()
        val groups = listOf(ProxyGroup(id = "direct", name = "Direct IP"))

        // Empty running -> pick at most 2 (server 2 acc/IP limit)
        val plan = selectNextAccountsForDynamicQueue(
            accounts = accounts,
            runningIds = emptySet(),
            proxyGroups = groups,
            settings = settings,
            vnDate = "2026-12-10"
        )
        assertEquals(2, plan.toStart.size)

        // Even if user sets maxConcurrentTabs = 12, IP guard enforces <= 2 per IP
        store.updateSettings(JSONObject().put("maxConcurrentTabs", 12))
        val settings12 = store.getSettings()
        val running8 = clones.take(8)
        val ipCheck = canStartAccountOnIp(clones[8], running8, groups, settings12)
        assertFalse(ipCheck.allowed)
        assertEquals(2, ipCheck.cap)

        // Main already done today, no clones left, pendingMainMailSweep = true -> wake Main in mailSweepOnly mode
        store.markAccountFarmDone(main.id, "2026-12-10")
        clones.forEach { store.markAccountFarmDone(it.id, "2026-12-10") }
        val wakePlan = selectNextAccountsForDynamicQueue(
            accounts = store.listAccounts(),
            runningIds = emptySet(),
            proxyGroups = groups,
            settings = settings,
            vnDate = "2026-12-10",
            pendingMainMailSweep = true
        )
        assertEquals(1, wakePlan.toStart.size)
        assertEquals(main.id, wakePlan.toStart.first().account.id)
        assertTrue(wakePlan.toStart.first().mailSweepOnly)

        val shiftPlan = buildShiftPlan(store.listAccounts(), groups, settings)
        assertNotNull(shiftPlan["direct"])
    }

    @Test
    fun bossHkWavePlan_supportsMethodAAndMethodB() {
        val store = ConfigStore(tempFolder.newFolder("boss"))
        store.load()
        store.updateSettings(JSONObject().put("maxConcurrentTabs", 4).put("bossHkMode", "RELAY_WAVE"))
        val accs = (1..6).map { i ->
            store.upsertAccount(JSONObject().put("id", "b$i").put("username", "boss$i").put("role", "CLONE"))
        }
        val groups = listOf(ProxyGroup(id = "direct", name = "Direct"))
        val win = getBossHkWindow(vnTimeMs(12, 2), prepMinutes = 3, durationMinutes = 20)
        assertTrue(win.active)

        // Mark accs[0] done for boss 12:00 while it is running -> Method A stops done acc and starts pending one
        store.markAccountBossSlotDone(accs[0].id, win.slotId, "2026-12-10")
        val allAccs = store.listAccounts()
        val waveA = selectBossHkWavePlan(
            accounts = allAccs,
            runningAccounts = listOf(allAccs[0], allAccs[1]),
            proxyGroups = groups,
            settings = store.getSettings(),
            bossWindow = win,
            vnDate = "2026-12-10"
        )
        assertEquals("RELAY_WAVE", waveA.effectiveMode)
        assertEquals(1, waveA.toStop.size)
        assertEquals(accs[0].id, waveA.toStop.first().id)
        assertEquals(1, waveA.toStart.size) // cap=2, 1 remaining running (accs[1]) -> 1 new start

        // Method B: ALL_GROUPS_BURST (raises global cap to 8, still capped at 2 acc/IP per group)
        store.updateSettings(JSONObject().put("bossHkMode", "ALL_GROUPS_BURST"))
        val waveB = selectBossHkWavePlan(
            accounts = allAccs,
            runningAccounts = emptyList(),
            proxyGroups = groups,
            settings = store.getSettings(),
            bossWindow = win,
            vnDate = "2026-12-10"
        )
        assertEquals("ALL_GROUPS_BURST", waveB.effectiveMode)
        assertEquals(8, waveB.globalBossCap)
        assertEquals(2, waveB.toStart.size)
    }

    @Test
    fun transferCategories_defaultStrictlyToDoPhoAndMigrateLegacy() {
        assertEquals(listOf("knb"), TransferConfig().categories)
        assertEquals(listOf("knb"), TransferConfig.DEFAULT_CATEGORIES)

        val dir = tempFolder.newFolder("migrate")
        val dbFile = File(dir, "db.json")
        dbFile.writeText(
            JSONObject()
                .put("version", 1)
                .put(
                    "accounts",
                    JSONArray()
                        .put(
                            JSONObject()
                                .put("id", "legacy1")
                                .put("username", "legacy")
                                .put(
                                    "transferConfig",
                                    JSONObject().put(
                                        "categories",
                                        JSONArray(listOf("vlmt", "ttk", "rngua", "hkmp", "hk", "bk", "dophotim"))
                                    )
                                )
                        )
                        .put(
                            JSONObject()
                                .put("id", "custom1")
                                .put("username", "custom")
                                .put(
                                    "transferConfig",
                                    JSONObject().put("categories", JSONArray(listOf("dophotim", "vlmt")))
                                )
                        )
                        .put(
                            JSONObject()
                                .put("id", "knb1")
                                .put("username", "knbonly")
                                .put(
                                    "transferConfig",
                                    JSONObject().put("categories", JSONArray())
                                )
                        )
                )
                .toString(2)
        )

        val store = ConfigStore(dir)
        store.load()
        assertEquals(listOf("knb"), store.getAccount("legacy1")!!.transferConfig.categories)
        assertEquals(listOf("dophotim", "vlmt"), store.getAccount("custom1")!!.transferConfig.categories)
        assertEquals(emptyList<String>(), store.getAccount("knb1")!!.transferConfig.categories)

        // Ensure JsScripts honors explicit empty list (no fallback) and uses /api/mail/send
        val scriptEmpty = JsScripts.buildCloneSendMailScript(targetMainCharName = "Main", categories = emptyList())
        assertTrue(scriptEmpty.contains("var cats = [];"))
        assertTrue(scriptEmpty.contains("/api/mail/send"))
    }

    @Test
    fun keepRunningAfterDaily_persistsPinsInShiftsAndKeepsEligibleInDynamicQueue() {
        val dir = tempFolder.newFolder("keep_running")
        val store = ConfigStore(dir)
        store.load()
        val vnDate = "2026-12-10"
        val groups = listOf(ProxyGroup(id = "direct", name = "Direct IP", maxOnline = 2))

        val c1 = store.upsertAccount(
            JSONObject().put("id", "c1").put("username", "c1").put("role", "CLONE").put("keepRunningAfterDaily", true)
        )
        store.markAccountFarmDone(c1.id, vnDate)
        val c2 = store.upsertAccount(JSONObject().put("id", "c2").put("username", "c2").put("role", "CLONE"))
        val c3 = store.upsertAccount(JSONObject().put("id", "c3").put("username", "c3").put("role", "CLONE"))
        val c4 = store.upsertAccount(JSONObject().put("id", "c4").put("username", "c4").put("role", "CLONE"))
        val c5 = store.upsertAccount(JSONObject().put("id", "c5").put("username", "c5").put("role", "CLONE"))

        // Partial toggle preserves username and sets keepRunningAfterDaily
        store.upsertAccount(JSONObject().put("id", c2.id).put("keepRunningAfterDaily", true))
        val reloaded = ConfigStore(dir).apply { load() }
        assertTrue(reloaded.getAccount(c2.id)!!.keepRunningAfterDaily)
        assertEquals("c2", reloaded.getAccount(c2.id)!!.username)
        store.upsertAccount(JSONObject().put("id", c2.id).put("keepRunningAfterDaily", false))

        val accounts = store.listAccounts()
        val settings = store.getSettings()
        val shiftPlan = buildShiftPlan(accounts, groups, settings)
        assertEquals(listOf("c1"), shiftPlan["direct"]!!.pinnedMains.map { it.id })

        // Option 1: keepRunningAfterDaily (c1) reopens FIRST (with 1 running -> 1 slot left under 2 acc/IP)
        val q1 = selectNextAccountsForDynamicQueue(
            accounts = accounts,
            runningIds = setOf(c2.id),
            proxyGroups = groups,
            settings = settings,
            vnDate = vnDate
        )
        assertEquals(listOf(c1.id), q1.toStart.map { it.account.id })

        listOf(c2, c3, c4, c5).forEach { store.markAccountFarmDone(it.id, vnDate) }
        val q2 = selectNextAccountsForDynamicQueue(
            accounts = store.listAccounts(),
            runningIds = emptySet(),
            proxyGroups = groups,
            settings = settings,
            vnDate = vnDate
        )
        assertEquals(listOf(c1.id), q2.toStart.map { it.account.id })
    }

    @Test
    fun lowRamOptimization_presetsAndPreloadScriptStripHeavyGraphicsKeep1xSpeed() {
        val dir = tempFolder.newFolder("low_ram")
        val store = ConfigStore(dir)
        store.load()
        val settings = store.getSettings()
        assertTrue(settings.lowRamMode)
        assertEquals(150, settings.fpsHeadlessMs)
        assertEquals(240, settings.softReloadMinutes)

        val preload = JsScripts.buildPreloadScript(
            tabIndex = 0,
            accountId = "acc_1",
            fpsHeadlessMs = settings.fpsHeadlessMs,
            disableCanvasRender = true,
            sessionSnapshot = null
        )
        assertTrue(preload.contains("window.__VLM_SKIP_DRAW__ === true && !window.__vlmOrbitSpyActive"))
        assertTrue(preload.contains("indexOf('webgl') >= 0"))
        assertTrue(preload.contains("window.Audio = function"))
        assertTrue(preload.contains("__vlmLowRamStyle"))
        assertTrue(preload.contains("window.__pcTrimDom"))
        // Must preserve 1.0x speed delta clamp (<= 155ms) and [native code] signature
        assertTrue(preload.contains("__VLM_SKIP_DRAW__"))
        assertTrue(preload.contains("Math.min(Math.max(0, elapsed), 155)"))
        assertTrue(preload.contains("[native code]"))
        assertTrue(preload.contains("this.canvas.width > 240"))
        assertFalse(preload.contains("ctx.fillText = noop;"))

        // AutoConfig defaults to FAST and persists TURBO cleanly
        assertEquals("FAST", AutoConfig().thapOrbitSpeed)
        store.upsertAccount(JSONObject().put("id", "c1").put("username", "c1").put("role", "CLONE"))
        store.applyAutoToAllAccounts(JSONObject().put("thapOrbitSpeed", "TURBO"))
        val reloaded = ConfigStore(dir).apply { load() }
        assertEquals("TURBO", reloaded.getAccount("c1")!!.autoConfig.thapOrbitSpeed)
    }

    @Test
    fun exportAndImportAccounts_roundTripsCrossPlatformAndPreservesUnlimitedBossFight() {
        val dir = tempFolder.newFolder("export_import")
        val store = ConfigStore(dir)
        store.load()
        assertEquals(0, store.getSettings().bossHkMaxFightMinutes)
        val savedSet = store.updateSettings(JSONObject().put("bossHkMaxFightMinutes", 0))
        assertEquals(0, savedSet.bossHkMaxFightMinutes)

        store.upsertProxyGroup(JSONObject().put("id", "px1").put("name", "Proxy 1").put("rawProxy", "10.1.1.2:8080:u:p"))
        val first = store.bulkImportAccounts("u1|p1|CLONE|direct|Ten1|0\nu2|p2|MAIN|px1|DaiCa|1")
        assertEquals(2, first.added.size)
        val id1 = first.added[0].id
        store.markAccountFarmDone(id1, "2026-12-11")

        val exported = store.exportAccountsText()
        assertTrue(exported.contains("u1|p1|CLONE|direct|Ten1|0"))
        assertTrue(exported.contains("u2|p2|MAIN|px1|DaiCa|1"))

        val res = store.bulkImportAccounts(
            text = "u1|p1New|MAIN|px1|TenMoi|1\nu3|p3|CLONE|direct||1",
            updateExisting = true
        )
        assertEquals(1, res.added.size)
        assertEquals(1, res.updated.size)

        val reloaded = ConfigStore(dir).apply { load() }
        val u1 = reloaded.getAccount(id1)!!
        assertEquals("p1New", u1.password)
        assertEquals("MAIN", u1.role)
        assertEquals("px1", u1.proxyGroupId)
        assertEquals("TenMoi", u1.charName)
        assertTrue(u1.keepRunningAfterDaily)
        assertEquals("2026-12-11", u1.dailyProgress.farmDoneDate)

        // Reorder accounts by direction, sortBy, and orderedIds
        reloaded.reorderAccounts(accountId = id1, direction = "down")
        assertEquals(listOf("u2", "u1", "u3"), reloaded.listAccounts().map { it.username })
        reloaded.reorderAccounts(sortBy = "username")
        assertEquals(listOf("u1", "u2", "u3"), reloaded.listAccounts().map { it.username })
        val curIds = reloaded.listAccounts().map { it.id }
        reloaded.reorderAccounts(orderedIds = listOf(curIds[2], curIds[0], curIds[1]))
        val afterReorder = ConfigStore(dir).apply { load() }
        assertEquals(listOf("u3", "u1", "u2"), afterReorder.listAccounts().map { it.username })
    }

    @Test
    fun rollingPhase2_evalAfter24h_lienDauGate_andUyThacScriptsWork() {
        val dir = tempFolder.newFolder("tower_speed")
        val store = ConfigStore(dir)
        store.load()
        val vnDate = "2026-12-11"
        val now = 1_765_440_000_000L

        val emaAcc = store.upsertAccount(
            JSONObject().put("username", "t_ema").put("password", "123")
                .put("autoConfig", AutoConfig(thapNeDon = true, lienDau = true, lienDauMua = 2).toJson())
        )
        assertTrue(emaAcc.autoConfig.lienDau)
        assertEquals(2, emaAcc.autoConfig.lienDauMua)
        assertFalse(emaAcc.autoConfig.uyThacWhenOut)
        assertTrue(emaAcc.autoConfig.treoMayToiManHinh)

        store.updateAccountTowerMetrics(emaAcc.id, speedFpm = 10.0, speedDate = vnDate, floorToday = 300, absFloor = 4300, nowMs = now)
        store.updateAccountTowerMetrics(emaAcc.id, speedFpm = 20.0, speedDate = vnDate, floorToday = 500, absFloor = 4500, nowMs = now + 60_000L)
        assertEquals(13.5, store.getAccount(emaAcc.id)!!.dailyProgress.towerSpeedFpm, 0.01)
        assertEquals(500, store.getAccount(emaAcc.id)!!.dailyProgress.towerFloorToday)
        assertEquals(4500, store.getAccount(emaAcc.id)!!.dailyProgress.towerAbsFloor)
        assertEquals(now, store.getAccount(emaAcc.id)!!.dailyProgress.towerFirstMeasureAt)
        store.markAccountTowerDone(emaAcc.id, vnDate)
        assertEquals(vnDate, store.getAccount(emaAcc.id)!!.dailyProgress.towerDoneDate)
        assertEquals(vnDate, store.getAccount(emaAcc.id)!!.dailyProgress.farmDoneDate)
        store.clearAccountTowerDone(emaAcc.id, floorToday = 0, absFloor = 31003)
        assertEquals("", store.getAccount(emaAcc.id)!!.dailyProgress.towerDoneDate)
        assertEquals("", store.getAccount(emaAcc.id)!!.dailyProgress.farmDoneDate)
        assertEquals(0, store.getAccount(emaAcc.id)!!.dailyProgress.towerFloorToday)
        assertEquals(31003, store.getAccount(emaAcc.id)!!.dailyProgress.towerAbsFloor)
        store.markAccountTowerDone(emaAcc.id, vnDate)
        assertEquals(vnDate, store.getAccount(emaAcc.id)!!.dailyProgress.towerDoneDate)
        store.markAccountUyThac(emaAcc.id, now + 120_000L)
        assertEquals(now + 120_000L, store.getAccount(emaAcc.id)!!.dailyProgress.lastUyThacAt)
        store.resetDailyProgress(emaAcc.id)
        assertEquals("", store.getAccount(emaAcc.id)!!.dailyProgress.towerDoneDate)
        assertEquals(0, store.getAccount(emaAcc.id)!!.dailyProgress.towerFloorToday)
        assertEquals(13.5, store.getAccount(emaAcc.id)!!.dailyProgress.towerSpeedFpm, 0.01)
        assertEquals(now, store.getAccount(emaAcc.id)!!.dailyProgress.towerFirstMeasureAt)

        // Lien Dau daily gate + rolling Phase 2 without yielding
        val ldTowerAcc = AccountRecord(
            id = "c_ld",
            username = "c_ld",
            password = "123",
            autoConfig = AutoConfig.compactFarmPreset().copy(lienDau = true, lienDauMua = 2, thap = true, afterDailyEnabled = true, afterDailyFarm = false),
            dailyProgress = DailyProgress()
        )
        val rtPendingLd = WorkerRuntimeState(
            accountId = "c_ld",
            status = "RUNNING",
            autoInstalled = true,
            startedAt = now - 180_000L,
            telemetry = JSONObject()
                .put("dtDone", true).put("pbDone", true).put("knbDone", 1000).put("knbRem", 0)
                .put("dhbDone", 1).put("dhbInBag", 0).put("lienDauDone", false).put("towerDone", false)
        )
        val pendingLdRes = evaluateAccountFarmDone(ldTowerAcc, rtPendingLd, store.getSettings(), vnDate, now, deferTower = false)
        assertFalse(pendingLdRes.done)
        assertFalse(pendingLdRes.phase1Done)
        assertEquals(listOf("Liên Đấu", "Leo Tháp"), pendingLdRes.waitingFor)

        val rtDailyDone = rtPendingLd.copy(
            telemetry = JSONObject(rtPendingLd.telemetry.toString()).put("lienDauDone", true)
        )
        val rollingRes = evaluateAccountFarmDone(ldTowerAcc, rtDailyDone, store.getSettings(), vnDate, now, deferTower = false)
        assertFalse(rollingRes.done)
        assertTrue(rollingRes.phase1Done)
        assertEquals("TOWER_CLIMBING", rollingRes.reason)
        assertEquals(listOf("Leo Tháp"), rollingRes.waitingFor)

        // Rolling queue starts Phase 1 daily + fills leftover slots with Phase 2 Tower
        val groups = listOf(ProxyGroup(id = "direct", name = "IP Gốc", maxOnline = 4))
        val settings2 = store.getSettings().copy(maxAccountsPerIp = 4, maxConcurrentTabs = 2)
        val onlyT = AccountRecord(id = "onlyT", username = "onlyT", password = "1", role = "CLONE", proxyGroupId = "direct", enabled = true, autoConfig = AutoConfig(thapNeDon = true))
        val dailyAcc = AccountRecord(id = "d1", username = "d1", password = "1", role = "CLONE", proxyGroupId = "direct", enabled = true, autoConfig = AutoConfig(dt = true, thapNeDon = false))
        val qRoll = selectNextAccountsForDynamicQueue(listOf(onlyT, dailyAcc), emptySet(), emptySet(), groups, settings2, vnDate, nowMs = now)
        assertEquals(listOf("d1", "onlyT"), qRoll.toStart.map { it.account.id })

        // Immediate speed evaluation without waiting 24h: tiers FAST / MEDIUM / SLOW & immediate swaps
        val firstAt = now - 600_000L
        val slow1 = AccountRecord(id = "slow1", username = "slow1", password = "1", role = "CLONE", proxyGroupId = "direct", enabled = true, autoConfig = AutoConfig(thapNeDon = true), dailyProgress = DailyProgress(farmDoneDate = vnDate, towerSpeedFpm = 4.0, towerSpeedDate = vnDate, towerFirstMeasureAt = firstAt))
        val mid1 = AccountRecord(id = "mid1", username = "mid1", password = "1", role = "CLONE", proxyGroupId = "direct", enabled = true, autoConfig = AutoConfig(thapNeDon = true), dailyProgress = DailyProgress(farmDoneDate = vnDate, towerSpeedFpm = 7.0, towerSpeedDate = vnDate, towerFirstMeasureAt = firstAt))
        val fast1 = AccountRecord(id = "fast1", username = "fast1", password = "1", role = "CLONE", proxyGroupId = "direct", enabled = true, autoConfig = AutoConfig(thapNeDon = true), dailyProgress = DailyProgress(farmDoneDate = vnDate, towerSpeedFpm = 12.5, towerSpeedDate = vnDate, towerFirstMeasureAt = firstAt))
        val evalDay1 = computeTowerSpeedEvaluation(listOf(slow1, mid1, fast1), vnDate, now)
        assertTrue(evalDay1.evalReady)
        assertEquals("FAST", evalDay1.byAccountId["fast1"]?.tier)
        assertEquals("MEDIUM", evalDay1.byAccountId["mid1"]?.tier)
        assertEquals("SLOW", evalDay1.byAccountId["slow1"]?.tier)

        val rtsDay1 = mapOf("slow1" to WorkerRuntimeState(accountId = "slow1", status = "RUNNING", towerSampleReady = true, towerLiveFpm = 4.0, towerLatestFloor = 250, towerMeasureStartAt = now - 240_000L))
        val swapDay1 = selectTowerSpeedSwapPlan(listOf(slow1, mid1, fast1), listOf(slow1), rtsDay1, emptySet(), groups, settings2, vnDate, emptyMap(), now)
        assertEquals(1, swapDay1.swaps.size)
        assertEquals("slow1", swapDay1.swaps[0].stopAccount.id)
        assertEquals("fast1", swapDay1.swaps[0].startAccount.id)

        // Pinned account (keepRunningAfterDaily) gets PINNED tier & protected from swaps
        val after24h = firstAt + TOWER_EVAL_MIN_AGE_MS + 60_000L
        val keepSlow = AccountRecord(id = "keepSlow", username = "keepSlow", password = "1", role = "CLONE", proxyGroupId = "direct", enabled = true, keepRunningAfterDaily = true, autoConfig = AutoConfig(thapNeDon = true), dailyProgress = DailyProgress(farmDoneDate = vnDate, towerSpeedFpm = 2.0, towerSpeedDate = vnDate, towerFirstMeasureAt = firstAt))
        val nearTop = AccountRecord(id = "nearTop", username = "nearTop", password = "1", role = "CLONE", proxyGroupId = "direct", enabled = true, autoConfig = AutoConfig(thapNeDon = true), dailyProgress = DailyProgress(farmDoneDate = vnDate, towerSpeedFpm = 3.0, towerSpeedDate = vnDate, towerFirstMeasureAt = firstAt))
        val evalReady3 = computeTowerSpeedEvaluation(listOf(slow1, mid1, fast1, keepSlow, nearTop), vnDate, after24h)
        assertTrue(evalReady3.evalReady)
        assertEquals("FAST", evalReady3.byAccountId["fast1"]?.tier)
        assertEquals("FAST", evalReady3.byAccountId["mid1"]?.tier)
        assertEquals("MEDIUM", evalReady3.byAccountId["slow1"]?.tier)
        assertEquals("SLOW", evalReady3.byAccountId["nearTop"]?.tier)
        assertEquals("SLOW", evalReady3.byAccountId["keepSlow"]?.tier)
        assertTrue(evalReady3.byAccountId["keepSlow"]?.label?.startsWith("📌 ") == true)
        val settings3 = store.getSettings().copy(maxAccountsPerIp = 4, maxConcurrentTabs = 3)
        val rts = mapOf(
            "slow1" to WorkerRuntimeState(accountId = "slow1", status = "RUNNING", towerSampleReady = true, towerLiveFpm = 4.0, towerLatestFloor = 250, towerMeasureStartAt = after24h - 240_000L),
            "keepSlow" to WorkerRuntimeState(accountId = "keepSlow", status = "RUNNING", towerSampleReady = true, towerLiveFpm = 2.0, towerLatestFloor = 150, towerMeasureStartAt = after24h - 240_000L),
            "nearTop" to WorkerRuntimeState(accountId = "nearTop", status = "RUNNING", towerSampleReady = true, towerLiveFpm = 3.0, towerLatestFloor = TOWER_PROTECT_FLOOR + 10, towerMeasureStartAt = after24h - 240_000L)
        )
        val swapRes = selectTowerSpeedSwapPlan(
            accounts = listOf(slow1, fast1, keepSlow, nearTop),
            runningAccounts = listOf(slow1, keepSlow, nearTop),
            runtimesById = rts,
            proxyGroups = groups,
            settings = settings3,
            vnDate = vnDate,
            nowMs = after24h
        )
        assertEquals(1, swapRes.swaps.size)
        assertEquals("slow1", swapRes.swaps[0].stopAccount.id)
        assertEquals("fast1", swapRes.swaps[0].startAccount.id)

        // Verify login & logout scripts for volamidle.vn
        assertTrue(JsScripts.buildLoginAndProbeScript("u", "p", "").contains("#accountGate"))
        assertTrue(JsScripts.buildCleanLogoutScript(enableUyThac = true).contains("localGameAuth.logout"))
    }

    @Test
    fun serverTruthDailyGates_andFarmDoneSelfHealing_workNativelyOnAndroid() {
        val storeDir = tempFolder.newFolder("srv-truth")
        val store = ConfigStore(storeDir)
        store.load()
        val vnDate = "2026-12-11"
        val now = vnTimeMs(10, 0, day = 11)

        val acc = store.upsertAccount(
            JSONObject()
                .put("username", "android_srv_truth")
                .put("password", "123")
                .put("role", "CLONE")
                .put(
                    "autoConfig",
                    AutoConfig.compactFarmPreset().copy(
                        tbk = true,
                        st = true,
                        lienDau = true,
                        qua = true,
                        khan = true
                    ).toJson()
                )
        )

        val telInc = JSONObject()
            .put("level", 150)
            .put("dtDone", false)
            .put("daTauQuest", "120/200")
            .put("pbDone", false)
            .put("pbRem", 4)
            .put("pbServerConfirmed", true)
            .put("knbDone", 200)
            .put("knbRem", 800)
            .put("knbAffordable", 500)
            .put("knbServerConfirmed", true)
            .put("dhbDone", 0)
            .put("dhbInBag", 2)
            .put("dhbBagServerConfirmed", true)
            .put("evActive", true)
            .put("evServerConfirmed", true)
            .put("tbkDone", false)
            .put("tbkRemMin", 25)
            .put("tbkServerConfirmed", true)
            .put("stDone", false)
            .put("stLb", 3)
            .put("lienDauDone", false)
            .put("lienDauRem", 5)
            .put("quaDone", false)
            .put("khanDone", false)

        val rtInc = WorkerRuntimeState(
            accountId = acc.id,
            status = "RUNNING",
            autoInstalled = true,
            startedAt = now - 180_000L,
            telemetry = telInc
        )
        val resInc = evaluateAccountFarmDone(acc, rtInc, store.getSettings(), vnDate, now)
        assertFalse(resInc.done)
        assertFalse(resInc.phase1Done)
        assertEquals(
            listOf("DT", "PB (còn 4)", "KNB", "ĐHB", "Mở ĐHB (2)", "Liên Đấu", "TBK (25p)", "Sát Thủ (3 LB)", "Quà", "Khấn"),
            resInc.waitingFor
        )

        store.markAccountFarmDone(acc.id, vnDate)
        val incReasons = hasIncompleteServerConfirmedDaily(store.getAccount(acc.id)!!, telInc)
        assertTrue(incReasons.contains("PB (còn 4)"))
        assertTrue(incReasons.contains("Mở ĐHB (2)"))
        assertTrue(incReasons.contains("TBK (25p)"))
        assertTrue(store.clearAccountFarmDone(acc.id))
        assertEquals("", store.getAccount(acc.id)!!.dailyProgress.farmDoneDate)

        // Enabling tbk again clears farmDoneDate automatically
        store.markAccountFarmDone(acc.id, vnDate)
        store.upsertAccount(JSONObject().put("id", acc.id).put("username", acc.username).put("autoConfig", JSONObject().put("tbk", false)))
        assertEquals(vnDate, store.getAccount(acc.id)!!.dailyProgress.farmDoneDate)
        store.upsertAccount(JSONObject().put("id", acc.id).put("username", acc.username).put("autoConfig", JSONObject().put("tbk", true)))
        assertEquals("", store.getAccount(acc.id)!!.dailyProgress.farmDoneDate)

        val telDone = JSONObject()
            .put("level", 150)
            .put("dtDone", true)
            .put("daTauQuest", "200/200 (Xong)")
            .put("pbDone", true)
            .put("pbRem", 0)
            .put("pbServerConfirmed", true)
            .put("knbDone", 1000)
            .put("knbRem", 0)
            .put("knbAffordable", 500)
            .put("knbServerConfirmed", true)
            .put("dhbDone", 0)
            .put("dhbInBag", 0)
            .put("dhbBagServerConfirmed", true)
            .put("evActive", false)
            .put("evServerConfirmed", true)
            .put("tbkDone", true)
            .put("tbkRemMin", 0)
            .put("tbkServerConfirmed", true)
            .put("stDone", true)
            .put("stLb", 0)
            .put("lienDauDone", true)
            .put("lienDauRem", 0)
            .put("quaDone", true)
            .put("khanDone", true)
        val rtDone = rtInc.copy(telemetry = telDone)
        val resDone = evaluateAccountFarmDone(store.getAccount(acc.id)!!, rtDone, store.getSettings(), vnDate, now)
        assertTrue(resDone.done)
        assertTrue(resDone.phase1Done)
        assertEquals("COMPLETE", resDone.reason)
        assertTrue(resDone.waitingFor.isEmpty())
    }

    @Test
    fun inspectActivityBridgeConstantsAndLienDauKnbkPriorityExist() {
        assertEquals("com.volam.cloneandroid.dstk.ACTION_INSPECT_BRIDGE", InspectActivity.ACTION_INSPECT_BRIDGE)
        assertEquals("com.volam.cloneandroid.dstk.ACTION_INSPECT_PUSH_CFG", InspectActivity.ACTION_INSPECT_PUSH_CFG)
        assertEquals("autoConfigJson", InspectActivity.EXTRA_AUTO_CONFIG_JSON)
        assertEquals("tabIndex", InspectActivity.EXTRA_TAB_INDEX)

        val assetFile = listOf(
            File("app/src/main/assets/js/autopilot-template.js"),
            File("src/main/assets/js/autopilot-template.js")
        ).firstOrNull { it.exists() }
        assertNotNull(assetFile)
        val tpl = assetFile!!.readText(Charsets.UTF_8)
        assertTrue(tpl.contains("__VLM_PC_BRIDGE__"))
        assertTrue(tpl.contains("evDongSonEnabled"))
        assertTrue(tpl.contains("openDongSonBox"))
    }

    @Test
    fun githubUpdater_semverComparisonPreventsFalseAndDowngradeAlerts() {
        assertEquals(0, GitHubUpdater.compareSemver("v1.2.2", "1.2.2"))
        assertEquals(-1, GitHubUpdater.compareSemver("v1.2.1", "1.2.2"))
        assertEquals(1, GitHubUpdater.compareSemver("v1.2.3", "1.2.2"))
        assertEquals(1, GitHubUpdater.compareSemver("v1.10.0", "1.2.2"))
        assertEquals(null, GitHubUpdater.compareSemver("v20261211-234944", "1.2.2"))

        // Same version -> no update
        assertFalse(GitHubUpdater.evaluateReleaseUpdate("v1.2.2", "1.2.2", "v1.2.2"))
        // Older remote release -> no downgrade alert
        assertFalse(GitHubUpdater.evaluateReleaseUpdate("v1.2.1", "1.2.2", "v1.2.2"))
        // Newer remote release -> update available
        assertTrue(GitHubUpdater.evaluateReleaseUpdate("v1.2.3", "1.2.2", "v1.2.2"))
        assertTrue(GitHubUpdater.evaluateReleaseUpdate("v1.10.0", "1.2.2", "v1.2.2"))
    }

    @Test
    fun androidOptimizations_smartScaleDailyStatsLbstMissesAndScripts() {
        val dir = tempFolder.newFolder("android_opt")
        val store = ConfigStore(dir)
        store.load()
        assertFalse(store.getSettings().smartScale8to16)
        assertTrue(store.getSettings().deviceIdSeed.isNotBlank())

        val sUpd = store.updateSettings(JSONObject().put("smartScale8to16", true).put("bossHkBurstMaxTabs", 16))
        assertTrue(sUpd.smartScale8to16)

        val acc = store.upsertAccount(
            JSONObject()
                .put("username", "and1")
                .put("password", "p1")
                .put("role", "CLONE")
                .put("autoConfig", JSONObject().put("preferredServer", "Bạch Kim"))
        )
        assertTrue(acc.autoConfig.autoApplyGamePrefs)
        assertTrue(acc.autoConfig.autoSellJunk)
        assertEquals("Bạch Kim", acc.autoConfig.preferredServer)

        store.recordTransferStats(acc.id, gold = 0L, knb = 420L, items = 2, vnDate = "2026-12-14")
        store.recordAccountLbstBossKill(acc.id, "2026-12-14", 3)
        store.markAccountBossSlotMissed(acc.id, "2026-12-14_720", "2026-12-14", "Kẹt đăng nhập")

        val reloaded = ConfigStore(dir).apply { load() }
        val rAcc = reloaded.getAccount(acc.id)!!
        assertEquals("2026-12-14", rAcc.stats.dailyDate)
        assertEquals(420L, rAcc.stats.knbSentToday)
        assertEquals(2, rAcc.stats.itemsSentToday)
        assertEquals(3, rAcc.dailyProgress.lbstBossHkKillsToday)
        assertEquals("Kẹt đăng nhập", rAcc.dailyProgress.bossHkMissReasons["2026-12-14_720"])

        val waveSmart = selectBossHkWavePlan(
            accounts = listOf(rAcc),
            runningAccounts = emptyList(),
            proxyGroups = reloaded.listProxyGroups(),
            settings = sUpd.copy(bossHkMode = "RELAY_WAVE", maxConcurrentTabs = 4),
            bossWindow = com.volam.cloneandroid.core.BossHkWindow(active = true, phase = "FIGHT", slotId = "2026-12-14_720"),
            vnDate = "2026-12-14"
        )
        assertEquals(16, waveSmart.globalBossCap)

        val preload = JsScripts.buildPreloadScript(0, acc.id, 130, true, null, "seed-xyz")
        assertTrue(preload.contains("seed-xyz"))
        assertTrue(preload.contains("__VLM_SKIP_DRAW__"))
        assertTrue(preload.contains("strokeRect"))

        val login = JsScripts.buildLoginAndProbeScript("u", "p", "", "Bạch Kim")
        assertTrue(login.contains("#accountGate"))
        assertTrue(login.contains("#csGo"))

        val assetFile = listOf(
            File("app/src/main/assets/js/autopilot-template.js"),
            File("src/main/assets/js/autopilot-template.js")
        ).firstOrNull { it.exists() }
        assertNotNull(assetFile)
        val tpl = assetFile!!.readText(Charsets.UTF_8)
        assertTrue(tpl.contains("world-boss-native-hud"))
        assertTrue(tpl.contains("evDongSonEnabled"))
        assertTrue(tpl.contains("openDongSonBox"))
        assertTrue(tpl.contains("checkRewardsAuto"))
    }

    @Test
    fun androidParity_tgdTwoWaySyncSessionStorageIpFullAndClassicDesktopUi() {
        val dir = tempFolder.newFolder("android_parity")
        val store = ConfigStore(dir)
        store.load()
        val acc = store.upsertAccount(
            JSONObject()
                .put("username", "tgd1")
                .put("password", "p1")
                .put("role", "CLONE")
        )
        assertFalse(acc.autoConfig.theGiaoDich)
        assertFalse(acc.autoConfig.theGiaoDichPendingPush)

        val upd = store.upsertAccount(
            JSONObject()
                .put("id", acc.id)
                .put("autoConfig", JSONObject().put("theGiaoDich", true))
        )
        assertTrue(upd.autoConfig.theGiaoDich)
        assertTrue(upd.autoConfig.theGiaoDichPendingPush)

        assertTrue(store.syncInGameAutoTgd(acc.id, enabled = false, clearPendingPush = true))
        val afterSync = store.getAccount(acc.id)!!
        assertFalse(afterSync.autoConfig.theGiaoDich)
        assertFalse(afterSync.autoConfig.theGiaoDichPendingPush)

        store.saveSessionSnapshot(acc.id, JSONObject().put("jxidle_slot", "1").put("h5_ipdu", "999999999"))
        val snapLoaded = store.loadSessionSnapshot(acc.id)!!
        assertEquals("1", snapLoaded.optString("jxidle_slot"))
        assertFalse(snapLoaded.has("h5_ipdu"))

        val preload = JsScripts.buildPreloadScript(0, acc.id, 130, true, null, "seed-tgd")
        assertTrue(preload.contains("__sessionStorage"))
        assertTrue(preload.contains("__pcQueryGame"))
        assertTrue(preload.contains("multiSession"))
        assertTrue(preload.contains("rareDrop"))

        val login = JsScripts.buildLoginAndProbeScript("u", "p", "", "")
        assertTrue(login.contains("sessionEndedNotice"))
        assertTrue(login.contains("tabLockBox"))
        assertTrue(login.contains("heroName"))
        assertTrue(login.contains("equipmentRecoveryNotice"))
        assertTrue(login.contains("lưu bản gốc và khôi phục trang bị"))

        val uiHtmlFile = listOf(File("app/src/main/assets/ui/index.html"), File("src/main/assets/ui/index.html")).first { it.exists() }
        val uiJsFile = listOf(File("app/src/main/assets/ui/app.js"), File("src/main/assets/ui/app.js")).first { it.exists() }
        val uiHtml = uiHtmlFile.readText(Charsets.UTF_8)
        val uiJs = uiJsFile.readText(Charsets.UTF_8)
        assertFalse(uiHtml.contains("👁 Xem"))
        assertFalse(uiJs.contains("👁 Xem"))
        assertFalse(uiHtml.contains("WireGuard"))
        assertTrue(uiJs.contains("addEventListener('dblclick'"))
        assertTrue(uiJs.contains("/visible"))
        assertTrue(uiJs.contains("id=\"aEvDongSon\""))
        assertTrue(uiJs.contains("['basic', 'Cơ bản']"))
        assertTrue(uiJs.contains("['android', 'Cài đặt Android']"))
        assertTrue(uiJs.contains("id=\"setSmartScale8to16\""))
        assertTrue(uiJs.contains("id=\"aEnsureCombat\""))
        assertFalse(uiJs.contains("id=\"aSellJunk\""))
        assertTrue(uiJs.contains("aSatDailyLimit"))
        assertTrue(uiJs.contains("aEvDongSonMaxBoxes"))
        assertTrue(uiJs.contains("id=\"setHumanMode\""))
        assertTrue(uiHtml.contains("id=\"btnClearWebData\""))
        assertTrue(uiJs.contains("id=\"aMainSkill\""))
        assertTrue(uiJs.contains("KNB dồn 1 ngày"))
    }

    @Test
    fun sectAbbreviation_andResizableDraggableUiHooks() {
        val dir = tempFolder.newFolder("android_sect_ui")
        val store = ConfigStore(dir)
        store.load()
        val acc = store.upsertAccount(
            JSONObject()
                .put("username", "tn_and1")
                .put("password", "123")
                .put("role", "CLONE")
        )
        assertTrue(store.updateAccountSect(acc.id, sectShort = "TN-VLK", sectName = "Thiên Nhẫn", mainSkill = "Vân Long Kích"))
        val reloaded = ConfigStore(dir).apply { load() }
        val rAcc = reloaded.getAccount(acc.id)!!
        assertEquals("TN-VLK", rAcc.sectShort)
        assertEquals("Thiên Nhẫn", rAcc.sectName)
        assertEquals("Vân Long Kích", rAcc.mainSkill)
        assertEquals("TN-VLK", rAcc.toJson(maskPassword = true).optString("sectShort"))

        val tplFile = listOf(File("app/src/main/assets/js/autopilot-template.js"), File("src/main/assets/js/autopilot-template.js")).first { it.exists() }
        val uiHtmlFile = listOf(File("app/src/main/assets/ui/index.html"), File("src/main/assets/ui/index.html")).first { it.exists() }
        val uiJsFile = listOf(File("app/src/main/assets/ui/app.js"), File("src/main/assets/ui/app.js")).first { it.exists() }
        val tpl = tplFile.readText(Charsets.UTF_8)
        val uiHtml = uiHtmlFile.readText(Charsets.UTF_8)
        val uiJs = uiJsFile.readText(Charsets.UTF_8)
        assertTrue(tpl.contains("VLM_GAME_DATA"))
        assertTrue(tpl.contains("resolveCombatRange"))
        assertTrue(uiHtml.contains("class=\"col-resizer\""))
        assertTrue(uiHtml.contains("id=\"splitBar\""))
        assertTrue(uiHtml.contains(".tag-sect"))
        assertTrue(uiJs.contains("vlm_col_widths_v1"))
        assertTrue(uiJs.contains("vlm_split_top_ratio_v1"))
        assertTrue(uiJs.contains("initRowPointerReorder"))
    }

    @Test
    fun androidSmartTgd_bossSpeedTiers_peasantAudit_andRareLootWorkNatively() {
        val dir = tempFolder.newFolder("android_smart_tgd")
        val store = ConfigStore(dir)
        store.load()
        val vnDate = "2026-12-14"
        val acc = store.upsertAccount(JSONObject().put("username", "aud_and").put("password", "1").put("role", "CLONE"))
        store.recordAccountBossDuration(acc.id, 48)
        store.addAccountRunSeconds(acc.id, 1800L, vnDate)
        store.recordTransferStats(acc.id, gold = 0L, knb = 1000L, items = 1, vnDate = vnDate)
        store.updateAccountSmartTgd(acc.id, tgdUntilMs = 1765700000000L, smartTgdState = "HOLD_NEXT_CYCLE", smartTgdNote = "Giữ KNB sau 12h")
        store.addRareLootEntry(acc.id, acc.username, "AudChar", "Đồ Phổ", "Đồ Phổ Vũ Khí", vnDate)

        val reloaded = ConfigStore(dir).apply { load() }
        val rAcc = reloaded.getAccount(acc.id)!!
        assertEquals(48, rAcc.dailyProgress.bossAvgSec)
        assertEquals(1800L, rAcc.stats.runSecondsToday)
        assertEquals("HOLD_NEXT_CYCLE", rAcc.dailyProgress.tgdSmartState)
        assertEquals(1, reloaded.listRareLootHistory().size)
        assertEquals(1, reloaded.clearRareLootHistory())
        assertTrue(reloaded.listRareLootHistory().isEmpty())

        val bossSlow = AccountRecord(id = "bs", username = "bs", password = "1", role = "CLONE", dailyProgress = DailyProgress(bossAvgSec = 400))
        val bossFast = AccountRecord(id = "bf", username = "bf", password = "1", role = "CLONE", dailyProgress = DailyProgress(bossAvgSec = 40))
        val bossPin = AccountRecord(id = "bp", username = "bp", password = "1", role = "CLONE", keepRunningAfterDaily = true, dailyProgress = DailyProgress(bossAvgSec = 600))
        val bossEval = com.volam.cloneandroid.core.computeBossSpeedEvaluation(listOf(bossSlow, bossFast, bossPin))
        assertEquals("FAST", bossEval.byAccountId["bf"]?.tier)
        assertEquals("MEDIUM", bossEval.byAccountId["bs"]?.tier)
        assertEquals("SLOW", bossEval.byAccountId["bp"]?.tier)
        assertTrue(bossEval.byAccountId["bp"]?.label?.startsWith("📌 ") == true)

        val groups = listOf(ProxyGroup(id = "direct", name = "IP Gốc"))
        val bossPlan = selectBossHkWavePlan(listOf(bossSlow, bossFast, bossPin), emptyList(), emptySet(), groups, reloaded.getSettings(), com.volam.cloneandroid.core.BossHkWindow(true, "FIGHT", 720, "${vnDate}_720"), vnDate)
        assertEquals(listOf("bp", "bf"), bossPlan.toStart.map { it.id })

        val uiJs = listOf(File("app/src/main/assets/ui/app.js"), File("src/main/assets/ui/app.js")).first { it.exists() }.readText(Charsets.UTF_8)
        val tpl = listOf(File("app/src/main/assets/js/autopilot-template.js"), File("src/main/assets/js/autopilot-template.js")).first { it.exists() }.readText(Charsets.UTF_8)
        assertTrue(uiJs.contains("DSTK_FARM_MAPS"))
        assertTrue(uiJs.contains("Sổ Kiểm Toán Nông Dân"))
        assertTrue(uiJs.contains("auditTableWrap"))
        assertTrue(uiJs.contains("auditResizer"))
        assertTrue(uiJs.contains("vlm_audit_box_h_v1"))
        assertTrue(uiJs.contains("toggle-audit-expand"))
        assertTrue(tpl.contains("evDongSonEnabled"))
        assertTrue(tpl.contains("satUnderLimit"))
        assertTrue(uiJs.contains("aWb"))
        assertTrue(tpl.contains("runWeeklyBoss"))
        assertTrue(tpl.contains("runDungeon"))
        assertTrue(tpl.contains("checkRewardsAuto"))

        assertTrue(tpl.contains("towerKiteMode"))
        assertTrue(tpl.contains("FARM_MAPS"))

        val dynManual = selectNextAccountsForDynamicQueue(
            accounts = listOf(bossSlow, bossFast),
            runningIds = emptySet(),
            pausedIds = emptySet(),
            proxyGroups = groups,
            settings = reloaded.getSettings(),
            vnDate = vnDate,
            manualPausedIds = setOf("bs")
        )
        assertEquals(listOf("bf"), dynManual.toStart.map { it.account.id })

        val bossManual = selectBossHkWavePlan(
            accounts = listOf(bossSlow, bossFast),
            runningAccounts = emptyList(),
            pausedIds = emptySet(),
            proxyGroups = groups,
            settings = reloaded.getSettings(),
            bossWindow = com.volam.cloneandroid.core.BossHkWindow(true, "FIGHT", 720, "${vnDate}_720"),
            vnDate = vnDate,
            manualPausedIds = setOf("bs")
        )
        assertEquals(listOf("bf"), bossManual.toStart.map { it.id })
        assertEquals(1, bossManual.totalEnabled)

        // VN sect normalization, 4-mode Tower & Christmas 2026 event
        assertTrue(tpl.contains("towerKiteMode === 'corner'"))
        assertTrue(tpl.contains("evDongSonEnabled"))
        assertTrue(tpl.contains("satUnderLimit"))
        assertTrue(uiJs.contains("DSTK_ATTACK_SKILLS"))
        assertTrue(uiJs.contains("SECT_ABBR_VN"))
        val normTn = com.volam.cloneandroid.data.normalizeSectInfo("T-VLK", "tianren", "Vân Long Kích")
        assertEquals("TN-VLK", normTn.first)
        assertEquals("Thiên Nhẫn", normTn.second)
        assertEquals(listOf("Hồng Bao", "Đại Hồng Bao", "Tiên Thảo Lộ"), com.volam.cloneandroid.data.normalizeDoiNguyenLieu(listOf("__ALL_OTHERS__", "Tiểu Hồng Bao", "Đại Hồng Bao", "Tiên Thảo Lộ")))
        assertEquals("CORNER", com.volam.cloneandroid.data.normalizeTowerMode("corner"))

        val uiHtml = listOf(File("app/src/main/assets/ui/index.html"), File("src/main/assets/ui/index.html")).first { it.exists() }.readText(Charsets.UTF_8)
        assertTrue(uiHtml.contains(".st-b") && uiHtml.contains(".dot.b"))
        assertTrue(uiHtml.contains(".st-p") && uiHtml.contains(".dot.p"))
        assertTrue(uiJs.contains("dot: 'b', cls: 'st-b'") && uiJs.contains("dot: 'r', cls: 'st-r', label: 'Vào…'") && uiJs.contains("fullLabel: 'Đang vào game…'"))
        assertTrue(uiJs.contains("function abbrSkillName(") && uiJs.contains("function formatShortAction(") && uiJs.contains("ok-dot"))
        assertTrue(uiHtml.contains("id=\"cellPopover\"") && uiHtml.contains(".cell-popover"))
        assertTrue(tpl.contains("sectName: (live && live.sectName)") && tpl.contains("mainSkill: (live && live.mainSkill)"))
        assertTrue(tpl.contains("checkRewardsAuto"))
        assertTrue(tpl.contains("checkAntiLagCorner"))
        val gpFile = listOf(
            File("app/src/main/java/com/volam/cloneandroid/inject/GamePatcher.kt"),
            File("src/main/java/com/volam/cloneandroid/inject/GamePatcher.kt")
        ).first { it.exists() }.readText(Charsets.UTF_8)
        assertTrue(gpFile.contains("const recentlyHit = safe(") && gpFile.contains("recentlyHit: recentlyHit"))
        assertTrue(gpFile.contains("PATCHER_CACHE_VER = \"p82\"") && gpFile.contains("I[o.fac].key || I[o.fac].n") && gpFile.contains("T[ms.id].n || T[ms.id].name") && gpFile.contains("name: charName") && gpFile.contains("lvl: Number(o.lvl) || 0"))
        assertTrue(tpl.contains("live?.inWorldBossArena") && tpl.contains("live?.inBattlefield") && tpl.contains("inBossDom") && tpl.contains("if (live?.recentlyHit)"))
        assertTrue(tpl.contains("st && st.mainSkillName") && !tpl.contains("state.config.autopilot.mainSkillName"))
        assertTrue(uiJs.contains("function isBogusSectCharName(") && uiJs.contains("phai|giao|bang|mon"))
        assertTrue(!uiHtml.contains("id=\"btnApply\""))
        assertTrue(uiHtml.contains("id=\"btnApplyAll\""))
        assertTrue(uiHtml.contains(".acc-char-link:hover"))
        assertTrue(uiJs.contains("setMaxPerIp") && uiJs.contains("persistCurrentDraftNow") && uiJs.contains("acc-char-link"))

        // SOCKS5 auth bridge + Auto-Pool topology + ipCooldownUntil + fast mail script checks
        val pSocks = parseProxyInput("192.0.2.10:1080:u1:p1", "socks5")
        assertEquals("socks5://192.0.2.10:1080", pSocks.proxyUrl)
        assertEquals("u1", pSocks.username)
        assertEquals("p1", pSocks.password)

        val autoPools = listOf(
            ProxyGroup(id = "direct", name = "IP Gốc", maxOnline = 4, autoPool = false),
            ProxyGroup(id = "px1", name = "PX1", proxyUrl = "socks5://1.1.1.1:1080", maxOnline = 4, autoPool = true),
            ProxyGroup(id = "px2", name = "PX2", proxyUrl = "socks5://2.2.2.2:1080", maxOnline = 4, autoPool = true)
        )
        val manyAccs = (1..24).map { idx ->
            AccountRecord(
                id = "a$idx",
                username = "u$idx",
                password = "p",
                role = if (idx == 1) "MAIN" else "CLONE",
                enabled = true,
                proxyGroupId = "direct"
            )
        }
        val topo = com.volam.cloneandroid.core.buildEffectiveTopology(
            accounts = manyAccs,
            proxyGroups = autoPools,
            settings = com.volam.cloneandroid.data.AppSettings(maxAccountsPerIp = 4, maxConcurrentTabs = 24)
        )
        assertEquals(8, topo.accounts.count { it.proxyGroupId == "direct" })
        assertEquals(8, topo.accounts.count { it.proxyGroupId == "px1" })
        assertEquals(8, topo.accounts.count { it.proxyGroupId == "px2" })

        val nowCool = 1_765_600_000_000L
        val cooledPlan = selectNextAccountsForDynamicQueue(
            accounts = listOf(bossSlow, bossFast),
            runningIds = emptySet(),
            pausedIds = emptySet(),
            proxyGroups = groups,
            settings = reloaded.getSettings(),
            vnDate = vnDate,
            ipCooldownUntil = mapOf("bf" to (nowCool + 60_000L)),
            nowMs = nowCool
        )
        assertEquals(listOf("bs"), cooledPlan.toStart.map { it.account.id })

        val mailJs = com.volam.cloneandroid.inject.JsScripts.buildCloneSendMailScript("MainHero")
        assertTrue(mailJs.contains("/api/trading/character"))
        assertTrue(mailJs.contains("/api/mail/send"))
        assertTrue(uiHtml.contains("pxScheme") && uiHtml.contains("pxAutoPool"))
        assertTrue(uiJs.contains("data-test-px"))

        // Local Socks5BridgeManager RFC 1929 forwarding loopback smoke test
        val mockUpstream = java.net.ServerSocket(0, 8, java.net.InetAddress.getByName("127.0.0.1"))
        val echoServer = java.net.ServerSocket(0, 8, java.net.InetAddress.getByName("127.0.0.1"))
        val bridgeMgr = com.volam.cloneandroid.core.Socks5BridgeManager()
        try {
            val tUp = Thread {
                mockUpstream.accept().use { s ->
                    val inp = s.getInputStream()
                    val out = s.getOutputStream()
                    val gr = ByteArray(4); inp.read(gr)
                    out.write(byteArrayOf(0x05, 0x02)); out.flush()
                    val v = inp.read(); val ul = inp.read(); val ub = ByteArray(ul); inp.read(ub)
                    val pl = inp.read(); val pb = ByteArray(pl); inp.read(pb)
                    val okAuth = (String(ub) == "myu" && String(pb) == "myp")
                    out.write(byteArrayOf(0x01, if (okAuth) 0x00 else 0x01)); out.flush()
                    val req = ByteArray(10); inp.read(req)
                    val dstPort = ((req[8].toInt() and 0xFF) shl 8) or (req[9].toInt() and 0xFF)
                    java.net.Socket("127.0.0.1", dstPort).use { target ->
                        out.write(byteArrayOf(0x05, 0x00, 0x00, 0x01, 127, 0, 0, 1, (dstPort shr 8).toByte(), dstPort.toByte()))
                        out.flush()
                        val b = ByteArray(4); val n = inp.read(b)
                        target.getOutputStream().write(b, 0, n); target.getOutputStream().flush()
                        val eb = ByteArray(4); val en = target.getInputStream().read(eb)
                        out.write(eb, 0, en); out.flush()
                    }
                }
            }.apply { isDaemon = true; start() }
            val tEcho = Thread {
                echoServer.accept().use { e ->
                    val buf = ByteArray(4); val n = e.getInputStream().read(buf)
                    e.getOutputStream().write(buf, 0, n); e.getOutputStream().flush()
                }
            }.apply { isDaemon = true; start() }

            val pxGroup = ProxyGroup(id = "test-s5", name = "T", proxyUrl = "socks5://127.0.0.1:${mockUpstream.localPort}", username = "myu", password = "myp")
            val bridgedUrl = bridgeMgr.ensureBridge(pxGroup)
            val bridgePort = java.net.URI(bridgedUrl).port
            java.net.Socket("127.0.0.1", bridgePort).use { c ->
                c.soTimeout = 5000
                val cin = c.getInputStream(); val cout = c.getOutputStream()
                cout.write(byteArrayOf(0x05, 0x01, 0x00)); cout.flush()
                val g = ByteArray(2); cin.read(g)
                assertEquals(0x00, g[1].toInt())
                val ep = echoServer.localPort
                cout.write(byteArrayOf(0x05, 0x01, 0x00, 0x01, 127, 0, 0, 1, ((ep shr 8) and 0xFF).toByte(), (ep and 0xFF).toByte()))
                cout.flush()
                val rep = ByteArray(10); cin.read(rep)
                assertEquals(0x00, rep[1].toInt())
                cout.write("PING".toByteArray()); cout.flush()
                val pong = ByteArray(4); val pn = cin.read(pong)
                assertEquals("PING", String(pong, 0, pn))
            }
            tUp.join(2000); tEcho.join(2000)
        } finally {
            bridgeMgr.stopAll()
            try { mockUpstream.close() } catch (_: Throwable) {}
            try { echoServer.close() } catch (_: Throwable) {}
        }
    }

    @Test
    fun keepAllRunningRespectsCapsAndManualPauseAndBossOverflow() {
        val dir = java.nio.file.Files.createTempDirectory("clone-android-keepall-").toFile()
        try {
            val store = ConfigStore(dir)
            store.load()
            val updated = store.updateSettings(org.json.JSONObject().put("schedulerMode", "KEEP_ALL_RUNNING"))
            assertEquals("KEEP_ALL_RUNNING", updated.schedulerMode)

            val vnDate = "2026-12-15"
            val futureNoon = System.currentTimeMillis() + 3_600_000L
            val accounts = listOf(
                AccountRecord(id = "m1", username = "main1", password = "1", role = "MAIN", enabled = true, proxyGroupId = "direct", dailyProgress = DailyProgress(farmDoneDate = vnDate)),
                AccountRecord(id = "c1", username = "c1", password = "1", role = "CLONE", enabled = true, proxyGroupId = "direct", dailyProgress = DailyProgress(farmDoneDate = vnDate, tgdDeferredUntilMs = futureNoon)),
                AccountRecord(id = "c2", username = "c2", password = "1", role = "CLONE", enabled = true, proxyGroupId = "direct", dailyProgress = DailyProgress(farmDoneDate = vnDate)),
                AccountRecord(id = "c3_paused", username = "c3_paused", password = "1", role = "CLONE", enabled = true, proxyGroupId = "direct")
            )

            val planCap2 = selectNextAccountsForDynamicQueue(
                accounts = accounts,
                runningIds = emptySet(),
                pausedIds = emptySet(),
                proxyGroups = emptyList(),
                settings = updated.copy(maxAccountsPerIp = 4, maxConcurrentTabs = 2),
                vnDate = vnDate,
                manualPausedIds = setOf("c3_paused")
            )
            assertEquals(listOf("m1", "c1"), planCap2.toStart.map { it.account.id })

            val planAll = selectNextAccountsForDynamicQueue(
                accounts = accounts,
                runningIds = emptySet(),
                pausedIds = emptySet(),
                proxyGroups = emptyList(),
                settings = updated.copy(maxAccountsPerIp = 4, maxConcurrentTabs = 8),
                vnDate = vnDate,
                manualPausedIds = setOf("c3_paused")
            )
            assertEquals(listOf("m1", "c1"), planAll.toStart.map { it.account.id })

            val swapPlan = selectTowerSpeedSwapPlan(
                accounts = listOf(
                    AccountRecord(id = "t1", username = "t1", password = "1", enabled = true, autoConfig = AutoConfig(thap = true, afterDailyEnabled = true), dailyProgress = DailyProgress(farmDoneDate = vnDate, towerSpeedFpm = 5.0, towerSpeedDate = vnDate, towerFirstMeasureAt = 1L)),
                    AccountRecord(id = "t2", username = "t2", password = "1", enabled = true, autoConfig = AutoConfig(thap = true, afterDailyEnabled = true), dailyProgress = DailyProgress(farmDoneDate = vnDate, towerSpeedFpm = 25.0, towerSpeedDate = vnDate, towerFirstMeasureAt = 1L))
                ),
                runningAccounts = listOf(AccountRecord(id = "t1", username = "t1", password = "1", enabled = true, autoConfig = AutoConfig(thap = true, afterDailyEnabled = true))),
                runtimesById = mapOf("t1" to WorkerRuntimeState(accountId = "t1", status = "RUNNING", towerSampleReady = true, towerLiveFpm = 5.0, towerLatestFloor = 100)),
                proxyGroups = emptyList(),
                settings = updated,
                vnDate = vnDate,
                nowMs = 2L * 24L * 3_600_000L
            )
            assertTrue(swapPlan.swaps.isEmpty())

            val bossAllOnline = selectBossHkWavePlan(
                accounts = listOf(
                    AccountRecord(id = "b1", username = "b1", password = "1", enabled = true, dailyProgress = DailyProgress(bossHkKillsDate = vnDate, bossHkSlotsDone = listOf("2026-12-15_720"))),
                    AccountRecord(id = "b2", username = "b2", password = "1", enabled = true)
                ),
                runningAccounts = listOf(
                    AccountRecord(id = "b1", username = "b1", password = "1", enabled = true),
                    AccountRecord(id = "b2", username = "b2", password = "1", enabled = true)
                ),
                proxyGroups = emptyList(),
                settings = updated.copy(maxAccountsPerIp = 4),
                bossWindow = com.volam.cloneandroid.core.BossHkWindow(true, "FIGHT", 720, "2026-12-15_720"),
                vnDate = vnDate
            )
            assertTrue(bossAllOnline.pendingQueueIds.isEmpty())
            assertTrue(bossAllOnline.toStop.isEmpty())

            // GitHubUpdater web fallback parsing (HTTP 403 bypass)
            val parsedTag = com.volam.cloneandroid.core.GitHubUpdater.extractTagFromLocation(
                "https://github.com/binhdvk29-hub/CloneAndroid-DSTK/releases/tag/v1.2.16"
            )
            assertEquals("v1.2.16", parsedTag)
            assertTrue(com.volam.cloneandroid.core.GitHubUpdater.evaluateReleaseUpdate("v1.2.16", "1.2.15", "v1.2.15"))
            val parsedAssets = com.volam.cloneandroid.core.GitHubUpdater.extractWebReleaseAssets(
                "<a href=\"/binhdvk29-hub/CloneAndroid-DSTK/releases/download/v1.2.16/CloneAndroid-v1.2.16.apk\">APK</a>" +
                    "<a href=\"/binhdvk29-hub/CloneAndroid-DSTK/releases/download/v1.2.16/js-bundle.zip\">JS</a>",
                "binhdvk29-hub/CloneAndroid-DSTK",
                "v1.2.16"
            )
            assertEquals("https://github.com/binhdvk29-hub/CloneAndroid-DSTK/releases/download/v1.2.16/CloneAndroid-v1.2.16.apk", parsedAssets["apkUrl"])
            assertEquals("CloneAndroid-v1.2.16.apk", parsedAssets["apkName"])
            assertEquals("js-bundle.zip", parsedAssets["jsName"])

            // RareLoot source + generic gold filter + midnight rollover test
            val acc = store.upsertAccount(org.json.JSONObject().put("username", "clone_rare").put("password", "1").put("role", "CLONE"))
            assertFalse(store.addRareLootEntry(acc.id, "clone_rare", "NV", "Trang Bị Hoàng Kim", "HK chung"))
            val tBase = 1_765_800_000_000L
            assertTrue(store.addRareLootEntry(acc.id, "clone_rare", "NV", "Đồ Phổ", "Đồ Phổ Vũ Khí", "", "2026-12-15", tBase))
            assertFalse(store.addRareLootEntry(acc.id, "clone_rare", "NV", "Đồ Phổ", "Đồ Phổ Vũ Khí", "Boss HK (LBST)", "2026-12-15", tBase + 2000L))
            assertTrue(store.addRareLootEntry(acc.id, "clone_rare", "NV", "Đồ HKMP", "Định Quốc Kiếm", "Boss HK (giờ)", "2026-12-15", tBase + 20000L))
            assertTrue(store.addRareLootEntry(acc.id, "clone_rare", "NV", "Nhẫn +Kỹ năng", "Vô Danh Chỉ (+1 Tất cả KN)", "Dã Tẩu", "2026-12-15", tBase + 40000L))
            assertEquals("Boss HK (LBST)", store.listRareLootHistory().last().source)

            store.recordTransferStats(acc.id, 0L, 4000L, 3, "2026-12-15")
            store.markAccountBossSlotDone(acc.id, "2026-12-15_720", "2026-12-15")
            store.recordAccountLbstBossKill(acc.id, "2026-12-15", 2)
            assertTrue(store.rolloverDailyStatsIfNeeded("2099-01-02"))
            assertFalse(store.rolloverDailyStatsIfNeeded("2099-01-02"))
            val accAfterRoll = store.getAccount(acc.id)!!
            assertEquals(0L, accAfterRoll.stats.knbSentToday)
            assertEquals(4000L, accAfterRoll.stats.totalKnbSent)
            assertEquals(0, accAfterRoll.dailyProgress.bossHkKillsToday)
            assertEquals(0, accAfterRoll.dailyProgress.lbstBossHkKillsToday)
            val uiJsText = listOf(File("app/src/main/assets/ui/app.js"), File("src/main/assets/ui/app.js")).first { it.exists() }.readText(Charsets.UTF_8)
            assertTrue(uiJsText.contains("scheduleSseRender") && uiJsText.contains("pointerDownActive"))
            val apJsText = listOf(File("app/src/main/assets/js/autopilot-template.js"), File("src/main/assets/js/autopilot-template.js")).first { it.exists() }.readText(Charsets.UTF_8)
            assertTrue(apJsText.contains("live?.inTower && ap.towerKiteMode !== 'off'"))
            assertTrue(apJsText.contains("window.__VLM_BLOCK_DATAU__ = dtWaitingSchedule;"))
            assertTrue(apJsText.contains("if (!dtWaitingSchedule && dtEnabledNow)"))
            assertFalse(apJsText.contains("(dtEnabledNow || ap.doQuestHelper || ap.daTauScheduleEnabled) && ap.doAssassinBoat !== false"))
            assertTrue(apJsText.contains("body.u2m:not(.mob) #app"))
            assertFalse(apJsText.contains("body.u2m #app"))

            // GamePatcher disk + RAM cache roundtrip & no-cookie guard
            val patchCacheUrl = "https://volamidle.vn/client/game.js?v=test999"
            com.volam.cloneandroid.inject.GamePatcher.clearCache(dir)
            assertNull(com.volam.cloneandroid.inject.GamePatcher.readCachedPatchedBytes(patchCacheUrl, dir))
            val sampleBytes = "/* patched-game-js */".repeat(120).toByteArray(Charsets.UTF_8)
            com.volam.cloneandroid.inject.GamePatcher.writeCachedPatchedBytes(patchCacheUrl, sampleBytes, dir)
            assertEquals(sampleBytes.size, com.volam.cloneandroid.inject.GamePatcher.readCachedPatchedBytes(patchCacheUrl, dir)?.size)
            com.volam.cloneandroid.inject.GamePatcher.clearCache(null)
            // Disk cache still serves fresh process after RAM clear
            assertEquals(sampleBytes.size, com.volam.cloneandroid.inject.GamePatcher.readCachedPatchedBytes(patchCacheUrl, dir)?.size)
            com.volam.cloneandroid.inject.GamePatcher.clearCache(dir)
            assertNull(com.volam.cloneandroid.inject.GamePatcher.readCachedPatchedBytes(patchCacheUrl, dir))

            val inspectSrc = listOf(
                File("app/src/main/java/com/volam/cloneandroid/ui/InspectActivity.kt"),
                File("src/main/java/com/volam/cloneandroid/ui/InspectActivity.kt")
            ).first { it.exists() }.readText(Charsets.UTF_8)
            assertTrue(inspectSrc.contains("cancelPendingProcessKill()"))
            assertTrue(inspectSrc.contains("cm.removeAllCookies {"))
            assertTrue(inspectSrc.contains("localStorage.clear()"))
            assertTrue(inspectSrc.contains("EXTRA_DEVICE_SEED"))

            val workerSrc = listOf(
                File("app/src/main/java/com/volam/cloneandroid/worker/BaseSlotWorkerService.kt"),
                File("src/main/java/com/volam/cloneandroid/worker/BaseSlotWorkerService.kt")
            ).first { it.exists() }.readText(Charsets.UTF_8)
            assertTrue(workerSrc.contains("clearBrowserDataAsync(sess)"))
            assertTrue(workerSrc.contains("elapsedSinceLoad >= 60_000L"))
            assertTrue(workerSrc.contains("sess.evalFailStreak >= 12"))
            assertTrue(workerSrc.contains("fun isProtectedBattle("))
            assertTrue(workerSrc.contains("if (protectedBattle || telemetryFresh)"))
            assertTrue(workerSrc.contains("session.vaPreparing = d.optBoolean(\"vaPreparing\", false)"))
            assertTrue(workerSrc.contains("session.inWorldBossArena = d.optBoolean(\"inWorldBossArena\", false)"))
            assertTrue(workerSrc.contains("if (sess.activeVisible || sess.isProtectedBattle() || sess.currentStatus == \"RUNNING\")"))
            assertTrue(workerSrc.contains("if (op == \"openRoom\" || op == \"joinRoom\") 32_000L else 25_000L"))

            val gpSrc = listOf(
                File("app/src/main/java/com/volam/cloneandroid/inject/GamePatcher.kt"),
                File("src/main/java/com/volam/cloneandroid/inject/GamePatcher.kt")
            ).first { it.exists() }.readText(Charsets.UTF_8)
            assertTrue(gpSrc.contains("PATCHER_CACHE_VER = \"p82\""))
            assertTrue(gpSrc.contains("localTownCombatTokens.has(itemKey)"))
            assertTrue(gpSrc.contains("localEquipmentJobs.size > 0"))
            assertTrue(gpSrc.contains("document.getElementById(\"bBack\")"))
            assertFalse(gpSrc.contains("Q().stat.knb"))
            assertTrue(gpSrc.contains("knb: (typeof o !== \"undefined\" && o) ? (Number(o.knb) || 0) : 0"))
            assertTrue(gpSrc.contains("const rwFn = typeof localRewardAction === \"function\""))
            assertTrue(gpSrc.contains("const trFn = typeof localTradePost === \"function\""))
            assertTrue(gpSrc.contains("_enterRoom: async function"))
            assertTrue(gpSrc.contains("INSUFFICIENT_KNB") && gpSrc.contains("NO_PAID_RUNS"))

            // Auto mail claim, Proxy Captain 2-tier routing, and humanized notes
            assertTrue(apJsText.contains("async function checkAutoClaimMail()"))
            assertTrue(apJsText.contains("autoClaimMail: true"))
            assertFalse(workerSrc.contains("Android Funnel"))
            val noteRng = java.util.Random(42L)
            val noteSamples = (0..49).map { JsScripts.pickHumanMailNote(noteRng) }
            assertTrue(noteSamples.all { !it.contains("Funnel", ignoreCase = true) && !it.contains("Android", ignoreCase = true) })
            assertTrue(noteSamples.any { it.isEmpty() } && noteSamples.any { it.isNotEmpty() })

            val pxCap = store.upsertProxyGroup(org.json.JSONObject().put("name", "PX-Cap").put("rawProxy", "socks5://1.2.3.4:1080"))
            val capAcc = store.upsertAccount(org.json.JSONObject().put("username", "cap_user").put("password", "1").put("role", "CLONE").put("proxyGroupId", pxCap.id).put("charName", "CapHero"))
            assertTrue(capAcc.autoConfig.autoClaimMail)
            assertEquals("DIRECT_MAIN", capAcc.transferConfig.routeMode)
            assertFalse(capAcc.transferConfig.captainAutoForward)
            assertTrue(capAcc.transferConfig.humanizeTransfer)
            store.upsertProxyGroup(org.json.JSONObject().put("id", pxCap.id).put("captainAccountId", capAcc.id))
            val reloadedPx = store.listProxyGroups().first { it.id == pxCap.id }
            assertEquals(capAcc.id, reloadedPx.captainAccountId)
            assertEquals("socks5://1.2.3.4:1080", reloadedPx.proxyUrl)
            store.deleteAccount(capAcc.id)
            assertEquals("", store.listProxyGroups().first { it.id == pxCap.id }.captainAccountId)

            // LBDT fix + Reload buttons + Mail tab autoClaimMail checkbox
            val gpKtSrc = listOf(File("app/src/main/java/com/volam/cloneandroid/inject/GamePatcher.kt"), File("src/main/java/com/volam/cloneandroid/inject/GamePatcher.kt")).first { it.exists() }.readText(Charsets.UTF_8)
            assertFalse(gpKtSrc.contains("auto_ldt_off"))
            assertTrue(apJsText.contains("if (typeof c.autoUseLdt === 'boolean') out.autoUseLdt = c.autoUseLdt;"))
            assertTrue(apJsText.contains("const needMoreLdt = Boolean("))
            val uiHtmlSrc = listOf(File("app/src/main/assets/ui/index.html"), File("src/main/assets/ui/index.html")).first { it.exists() }.readText(Charsets.UTF_8)
            assertTrue(uiHtmlSrc.contains("id=\"btnRowReload\"") && uiHtmlSrc.contains("id=\"btnReloadApp\""))
            assertTrue(uiJsText.contains("id=\"tAutoClaimMail\"") && uiJsText.contains("data-act=\"reload-acc\""))
            assertEquals(11, com.volam.cloneandroid.worker.SlotProtocol.CMD_RELOAD)

            // v1.0.29: EXP/h, Tower anti-stuck 10m, Auto-Benchmark, Stall Watchdog & Proxy Dead Guard
            assertTrue(gpKtSrc.contains("xp: xpNow") && gpKtSrc.contains("xpNext: xpNext"))
            assertTrue(apJsText.contains("towerAntiStuck: true") && apJsText.contains("towerStuckCooldownMin: 10"))
            assertTrue(apJsText.contains("farmBenchmark: false") && apJsText.contains("function updatePerfMetrics(live, now)"))
            assertTrue(apJsText.contains("actionName === 'unstuck'"))
            assertTrue(uiJsText.contains("id=\"aFarmBenchmark\"") && uiJsText.contains("id=\"aTowerAntiStuck\"") && uiJsText.contains("id=\"aTowerStuckCooldown\""))
            assertTrue(workerSrc.contains("ERROR_PROXY_AUTHENTICATION") && workerSrc.contains("triggerQuickAction('unstuck')"))
            val defAc = AutoConfig()
            assertTrue(defAc.towerAntiStuck)
            assertEquals(10, defAc.towerStuckCooldownMin)
            assertFalse(defAc.farmBenchmark)
            val clampedAc = defAc.mergePatch(org.json.JSONObject().put("towerStuckCooldownMin", 1).put("farmBenchmark", true))
            assertEquals(2, clampedAc.towerStuckCooldownMin)
            assertTrue(clampedAc.farmBenchmark)

            // v1.0.30: InspectActivity reload-loop regression guard (must not clear sessionStorage jxidle_in on reload)
            val inspSrc = listOf(
                File("app/src/main/java/com/volam/cloneandroid/ui/InspectActivity.kt"),
                File("src/main/java/com/volam/cloneandroid/ui/InspectActivity.kt")
            ).first { it.exists() }.readText(Charsets.UTF_8)
            assertFalse(inspSrc.contains("__pcInspectStoragePrimed"))
            assertTrue(inspSrc.contains("storageSeeded"))
            assertTrue(inspSrc.contains("__pc_inspect_seeded"))
            assertTrue(inspSrc.contains("autoAdvanceRunnable"))
            assertTrue(inspSrc.contains("baseAutoConfig.characterSlot"))

            // v1.0.31: 1000 KNB single-shot buy, direct reward/mail APIs, KEEP_ALL spam fix & Gold Rebalancer
            assertTrue(gpKtSrc.contains("inHardCombat: function ()"))
            assertTrue(gpKtSrc.contains("claimMail: async function (mailId)"))
            assertTrue(gpKtSrc.contains("sendMail: async function (payload)"))
            assertTrue(gpKtSrc.contains("claimDailyLogin: async function ()"))
            assertTrue(apJsText.contains("const batch = Math.min(remain, canAfford);"))
            assertFalse(apJsText.contains("Math.min(remain, canAfford, 20)"))
            assertTrue(apJsText.contains("bridge.claimMail(unclaimed[i].id)"))
            assertTrue(uiJsText.contains("id=\"setGoldRebalOn\"") && uiJsText.contains("id=\"setGoldMinKeep\""))
            assertEquals(12, com.volam.cloneandroid.worker.SlotProtocol.CMD_SEND_GOLD_MAIL)
            val sDef = com.volam.cloneandroid.data.AppSettings()
            assertFalse(sDef.goldRebalanceEnabled)
            assertEquals(12000, sDef.goldMinKeepVan)
            assertEquals(18000, sDef.goldTargetTopupVan)
            assertEquals(25000, sDef.goldDonorReserveVan)
            val sUpd = sDef.mergePatch(org.json.JSONObject().put("goldRebalanceEnabled", true).put("goldMinKeepVan", 15000).put("goldTargetTopupVan", 14000))
            assertTrue(sUpd.goldRebalanceEnabled)
            assertEquals(16000, sUpd.goldTargetTopupVan)

            val schedAc = AutoConfig(dt = false, daTauScheduleEnabled = true, daTauScheduleTime = "20:00")
            val beforeMs = java.time.Instant.parse("2026-12-20T12:59:00Z").toEpochMilli() // 19:59 VN
            val afterMs = java.time.Instant.parse("2026-12-20T13:00:00Z").toEpochMilli()  // 20:00 VN
            assertFalse(com.volam.cloneandroid.core.isDaTauRequiredNow(schedAc, beforeMs))
            assertTrue(com.volam.cloneandroid.core.isDaTauRequiredNow(schedAc, afterMs))
            val schedAcc = AccountRecord(id = "dt1", username = "dt1", password = "1", autoConfig = schedAc)
            val dtTel = org.json.JSONObject().put("level", 60).put("dtDone", false).put("daTauQuest", "0/40")
            assertTrue(com.volam.cloneandroid.core.hasIncompleteServerConfirmedDaily(schedAcc, dtTel, beforeMs).isEmpty())
            assertTrue(com.volam.cloneandroid.core.hasIncompleteServerConfirmedDaily(schedAcc, dtTel, afterMs).isNotEmpty())

            val realGameFile = File("D:/src vlidle/New folder/client/client/game.js")
            if (realGameFile.exists()) {
                val patchedGame = com.volam.cloneandroid.inject.GamePatcher.patchGameScriptSource(realGameFile.readText(Charsets.UTF_8))
                assertTrue(patchedGame.contains("__vlmGetTowerArena"))
                assertTrue(patchedGame.contains("__vlmBlockTowerMount"))
                assertTrue(patchedGame.contains("__vlmOrbitTowerActive"))
                assertTrue(patchedGame.contains("!__vlmBlockTowerMount() && Ka(!0, !0)"))
                assertTrue(patchedGame.contains("S3() && !__vlmBlockTowerMount()"))
                assertTrue(patchedGame.contains("__vlmTowerKiteStep(A);\n  if (typeof __vlmVuotAiCombatStep === \"function\") __vlmVuotAiCombatStep(A);\n  (\$1() && Ah(A),"))
                assertTrue(patchedGame.contains("typeof \$5 === \"function\" && !\$5(v.x, v.y, tx, ty)"))
                assertTrue(patchedGame.contains("!window.__VLM_BLOCK_DATAU__ &&"))
                assertTrue(patchedGame.contains("var __vlmDoingSatThu = () => !!l.sat &&"))
                assertTrue(patchedGame.contains("startAssassin: function ()"))
                assertTrue(patchedGame.contains("startBoat: function ()"))
                assertFalse(patchedGame.contains("\${'\$'}"))
            }

            // v1.0.35 Vuot Ai defaults, history cap, protocol, patcher hooks & UI tab
            val vaDef = com.volam.cloneandroid.data.VuotAiSettings()
            assertTrue(vaDef.autoAntiReflect)
            assertEquals(95, vaDef.potHpPct)
            assertTrue(vaDef.paidRequireClear29)
            val vaUpd = vaDef.mergePatch(
                org.json.JSONObject()
                    .put("enabled", true)
                    .put("scheduleTime", "bad")
                    .put("potHpPct", 120)
                    .put("memberAccountIds", org.json.JSONArray().put("a").put("b").put("a"))
            )
            assertTrue(vaUpd.enabled)
            assertEquals("21:00", vaUpd.scheduleTime)
            assertEquals(99, vaUpd.potHpPct)
            assertEquals(listOf("a", "b"), vaUpd.memberAccountIds)
            assertEquals(13, com.volam.cloneandroid.worker.SlotProtocol.CMD_VUOT_AI_ACTION)
            assertEquals(109, com.volam.cloneandroid.worker.SlotProtocol.EVT_VUOT_AI_RESULT)
            val vaStore = ConfigStore(dir)
            vaStore.load()
            for (i in 0 until 35) {
                vaStore.addVuotAiHistory(com.volam.cloneandroid.data.VuotAiHistoryEntry(stageReached = i % 30, note = "run $i"))
            }
            assertEquals(30, vaStore.listVuotAiHistory().size)
            assertTrue(gpKtSrc.contains("function __vlmVuotAiCombatStep"))
            assertTrue(gpKtSrc.contains("function __vlmPickSafeReflectSkill"))
            assertTrue(gpKtSrc.contains("window.__VLM_VUOT_AI__"))
            assertTrue(gpKtSrc.contains("PATCHER_CACHE_VER = \"p82\""))
            assertTrue(gpKtSrc.contains("__VLM_VA_JUST_RESTORED__") && gpKtSrc.contains("__VLM_TOWN_RUNNER__") && gpKtSrc.contains("claimAllMail: async function"))
            assertTrue(gpKtSrc.contains("canAutoDismount") && gpKtSrc.contains("Ka(false, true)"))
            assertFalse(gpKtSrc.contains("if (!meta.inLobby) window.__VLM_VA_HOLD_UNTIL__ = 0;"))
            assertTrue(gpKtSrc.contains("const paidBody = Object.assign({}, baseBody, { pay: true });"))
            assertTrue(apJsText.contains("if (state.townTrip) state.townTrip = null;"))
            assertTrue(gpKtSrc.contains("function __vlmPickReflectPlan") && gpKtSrc.contains("function __vlmCountEnemiesNearTarget") && gpKtSrc.contains("__VLM_VA_BLOCK_COMPANION__") && gpKtSrc.contains("burstLeech") && gpKtSrc.contains("burstCappedAoe") && gpKtSrc.contains("isWpnSkill && leechVal >= 3"))
        assertTrue(gpKtSrc.contains("sellSharedGoldByGroups: async function"))
        assertTrue(gpKtSrc.contains("exchangeGoldSets: async function"))
        assertTrue(gpKtSrc.contains("var __vlmShouldKeepGoldSetPiece = function"))
        assertTrue(gpKtSrc.contains("window.__VLM_TOWER_DAILY_CAPPED__"))
            assertFalse(gpKtSrc.contains("Promise.allSettled(Array.from(localEquipmentJobs"))
            assertTrue(gpKtSrc.contains("retryPending: async function"))
            assertTrue(gpKtSrc.contains("getHkmpShardSnapshot") && gpKtSrc.contains("packHkmpShards") && gpKtSrc.contains("unpackHkmpShards"))
            assertTrue(gpKtSrc.contains("tradeApiAnchorV622") && gpKtSrc.contains("status: response.status"))
            assertTrue(gpKtSrc.contains("nc(true)") && gpKtSrc.contains("inTown:") && gpKtSrc.contains("__VLM_VA_HOLD_UNTIL__") && gpKtSrc.contains("fanAngles") && gpKtSrc.contains("<= 0.35") && gpKtSrc.contains("SK_1X_IDS") && gpKtSrc.contains("SK_3X_IDS") && gpKtSrc.contains("isSafe1x") && gpKtSrc.contains("vaHoldSince") && gpKtSrc.contains("__vlmApplyMainSkill"))
        assertTrue(gpKtSrc.contains("__vlmRestoreVuotAiState") && gpKtSrc.contains("vlm_va_orig_v1_") && gpKtSrc.contains("restoreIfNeeded"))
            assertTrue(apJsText.contains("restoreIfNeeded()"))

        // v2.0.0 3-phase assertions: SurfaceControlViewHost + 3-IP pooling + live tabs + OLED + self-heal
        assertEquals(14, com.volam.cloneandroid.worker.SlotProtocol.CMD_ATTACH_SURFACE)
        assertEquals(15, com.volam.cloneandroid.worker.SlotProtocol.CMD_DETACH_SURFACE)
        assertEquals(16, com.volam.cloneandroid.worker.SlotProtocol.CMD_SET_RENDER_MODE)
        assertEquals(110, com.volam.cloneandroid.worker.SlotProtocol.EVT_SURFACE_PACKAGE)
        val preloadJs = com.volam.cloneandroid.inject.JsScripts.buildPreloadScript()
        assertTrue(preloadJs.contains("window.__pcSetRenderMode"))
        val workerV2Src = listOf(
            File("app/src/main/java/com/volam/cloneandroid/worker/BaseSlotWorkerService.kt"),
            File("src/main/java/com/volam/cloneandroid/worker/BaseSlotWorkerService.kt")
        ).first { it.exists() }.readText(Charsets.UTF_8)
        assertTrue(workerV2Src.contains("SurfaceControlViewHost") && workerV2Src.contains("onRenderProcessGone") && workerV2Src.contains("applyRenderMode"))
        val mainActSrc = listOf(
            File("app/src/main/java/com/volam/cloneandroid/ui/MainActivity.kt"),
            File("src/main/java/com/volam/cloneandroid/ui/MainActivity.kt")
        ).first { it.exists() }.readText(Charsets.UTF_8)
        assertTrue(mainActSrc.contains("setChildSurfacePackage") && mainActSrc.contains("oledOverlay") && mainActSrc.contains("drawerPanel"))
            assertTrue(apJsText.contains("live.vaPreparing") && apJsText.contains("vlm_tower_daily_v1"))
            assertEquals(500, com.volam.cloneandroid.data.AutoConfig().towerDailyLimit)
            assertEquals("farm", com.volam.cloneandroid.data.AutoConfig().towerAfterLimitMode)
            assertTrue(gpKtSrc.contains("getHorseSnapshot") && gpKtSrc.contains("stashNewHorses") && gpKtSrc.contains("openHorseChests") && gpKtSrc.contains("sellSpareHorses"))
            assertFalse(com.volam.cloneandroid.data.AppSettings().horseShareEnabled)
            assertFalse(com.volam.cloneandroid.data.AppSettings().horseAutoOpenChests)
            assertFalse(com.volam.cloneandroid.data.AppSettings().horseAutoSellExcess)
            assertTrue(gpKtSrc.contains("window.__VLM_KNB_CACHE__"))
            assertFalse(apJsText.contains("Rời Tháp để đổi"))
            assertTrue(apJsText.contains("state.knbDoneDate"))
            assertTrue(apJsText.contains("function clearStaleRewardPendingKeys()"))
            assertFalse(apJsText.contains("Khóa giao dịch lặp 3 lần — tạm dừng tự reload"))
            vaStore.saveSessionSnapshot(
                "snap_tx",
                org.json.JSONObject()
                    .put("ok_key", "1")
                    .put("h5_ipdu", "drop")
                    .put("vltk_reward_pending:u123", "{}")
            )
            val snapLoaded = vaStore.loadSessionSnapshot("snap_tx")!!
            assertEquals("1", snapLoaded.optString("ok_key"))
            assertFalse(snapLoaded.has("h5_ipdu"))
            assertFalse(snapLoaded.has("vltk_reward_pending:u123"))
            assertTrue(gpKtSrc.contains("towerEnemyHpPct:"))
            assertEquals(3 * 60_000L, com.volam.cloneandroid.core.getTowerSampleMs(500))
            assertEquals(6 * 60_000L, com.volam.cloneandroid.core.getTowerSampleMs(1500))
            assertEquals(10 * 60_000L, com.volam.cloneandroid.core.getTowerSampleMs(4000))
            assertTrue(apJsText.contains("curFl !== state.towerStuckFloor"))
            assertTrue(apJsText.contains("curFl >= 6000 ? 35 : (curFl >= 3000 ? 25 : (curFl >= 1000 ? 15 : 8))"))
            assertTrue(gpKtSrc.contains("isPreReflect"))
            assertTrue(gpKtSrc.contains("l.petPos.t = 0.8"))
            assertTrue(gpKtSrc.contains("if (!l.__vlmVaState) __vlmClearOwnMoveTarget();"))
            assertTrue(gpKtSrc.contains("localTradeApi(\"/api/vuot-ai/state?\""))
            assertTrue(gpKtSrc.contains("o.rot = false;"))
            assertTrue(gpKtSrc.contains("vuotAi.mates()"))
            assertTrue(vaDef.followLeader)
            assertTrue(uiJsText.contains("id=\"vaFollowLeader\""))
            assertTrue(uiJsText.contains("['vuotai', '⛩️ Vượt Ải']"))
            assertTrue(uiJsText.contains("function renderVuotAiTab(body)"))
            assertFalse(uiJsText.contains("loadState("))
            assertTrue(apJsText.contains("live.inVuotAi"))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun secretBoxEncryptsAtRestAndMigratesLegacyPlaintext() {
        val dir = kotlin.io.path.createTempDirectory("dstk-secbox-").toFile()
        try {
            val dbFile = File(dir, "db.json")
            dbFile.writeText(
                """
                {
                  "version": 1,
                  "settings": {},
                  "proxyGroups": [
                    { "id": "direct", "name": "Direct", "type": "direct", "maxOnline": 2 },
                    { "id": "p1", "name": "P1", "type": "proxy", "proxyUrl": "http://192.0.2.88:8080", "username": "u", "password": "LegacyProxyPassword" }
                  ],
                  "accounts": [
                    { "id": "a1", "username": "u1", "password": "LegacyAccountPassword", "role": "CLONE", "proxyGroupId": "p1", "enabled": true }
                  ]
                }
                """.trimIndent(),
                Charsets.UTF_8
            )
            val store = ConfigStore(dir)
            store.load()
            assertEquals("LegacyAccountPassword", store.listAccounts().first().password)
            assertEquals("LegacyProxyPassword", store.listProxyGroups().first { it.id == "p1" }.password)

            val rawAfter = dbFile.readText(Charsets.UTF_8)
            assertFalse(rawAfter.contains("LegacyAccountPassword"))
            assertFalse(rawAfter.contains("LegacyProxyPassword"))
            assertTrue(rawAfter.contains("enc:v1:"))

            val reloaded = ConfigStore(dir)
            reloaded.load()
            assertEquals("LegacyAccountPassword", reloaded.listAccounts().first().password)
            assertEquals("LegacyProxyPassword", reloaded.listProxyGroups().first { it.id == "p1" }.password)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun importProxyMappingFromPcSyncsNamesAndAssignmentsAndEncryptsPasswords() {
        val dir = kotlin.io.path.createTempDirectory("dstk-sync-pc-").toFile()
        try {
            val store = ConfigStore(dir)
            store.load()
            store.upsertAccount(org.json.JSONObject().put("username", "Binhdvk29").put("password", "AccPass29").put("role", "MAIN"))
            store.upsertAccount(org.json.JSONObject().put("username", "binhdvk30").put("password", "AccPass30").put("role", "CLONE"))
            store.upsertAccount(org.json.JSONObject().put("username", "knbno1").put("password", "AccPassK1").put("role", "CLONE"))

            val payload = org.json.JSONObject(
                """
                {
                  "version": 1,
                  "proxyGroups": [
                    { "id": "direct", "name": "IP Gốc (Mạng nhà)", "proxyUrl": "", "username": "", "password": "", "maxOnline": 2 },
                    { "id": "pg-3k", "name": "3KEV30", "proxyUrl": "socks5://192.0.2.30:1080", "username": "u3k", "password": "ProxySecret3K!", "maxOnline": 2 },
                    { "id": "pg-knb", "name": "KnbNo", "proxyUrl": "http://192.0.2.40:8080", "username": "uknb", "password": "ProxySecretKnb!", "maxOnline": 2 }
                  ],
                  "accountProxyMap": {
                    "binhdvk29": "direct",
                    "binhdvk30": "pg-3k",
                    "knbno1": "pg-knb"
                  }
                }
                """.trimIndent()
            )
            val res = store.importProxyMappingFromPc(payload)
            assertTrue(res.optBoolean("ok"))
            assertEquals(3, res.optInt("proxyGroupCount"))
            assertEquals(3, res.optInt("updatedAccounts"))

            val pgs = store.listProxyGroups().associateBy { it.id }
            assertEquals("IP Gốc (Mạng nhà)", pgs["direct"]?.name)
            assertEquals("3KEV30", pgs["pg-3k"]?.name)
            assertEquals("KnbNo", pgs["pg-knb"]?.name)
            assertEquals("ProxySecret3K!", pgs["pg-3k"]?.password)

            val accs = store.listAccounts().associateBy { it.username.lowercase() }
            assertEquals("direct", accs["binhdvk29"]?.proxyGroupId)
            assertEquals("pg-3k", accs["binhdvk30"]?.proxyGroupId)
            assertEquals("pg-knb", accs["knbno1"]?.proxyGroupId)
            assertEquals("AccPass30", accs["binhdvk30"]?.password)

            val rawDb = File(dir, "db.json").readText(Charsets.UTF_8)
            assertFalse(rawDb.contains("ProxySecret3K!"))
            assertFalse(rawDb.contains("ProxySecretKnb!"))
            assertTrue(rawDb.contains("enc:v1:"))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun inspectActivitySupportsSeparateWindowAndToggleableManagerSettings() {
        val base = listOf(File("app/src/main"), File("src/main")).first { it.exists() }
        val manifest = File(base, "AndroidManifest.xml").readText(Charsets.UTF_8)
        val inspectKt = File(base, "java/com/volam/cloneandroid/ui/InspectActivity.kt").readText(Charsets.UTF_8)
        val coordKt = File(base, "java/com/volam/cloneandroid/core/CoordinatorService.kt").readText(Charsets.UTF_8)
        val uiHtml = File(base, "assets/ui/index.html").readText(Charsets.UTF_8)
        val uiJs = File(base, "assets/ui/app.js").readText(Charsets.UTF_8)

        assertTrue(manifest.contains("android:taskAffinity=\":inspect\""))
        assertTrue(coordKt.contains("Intent.FLAG_ACTIVITY_NEW_DOCUMENT"))
        assertTrue(coordKt.contains("InspectActivity.EXTRA_DASHBOARD_PORT"))
        assertTrue(inspectKt.contains("const val EXTRA_DASHBOARD_PORT"))
        assertTrue(inspectKt.contains("fun toggleSettingsOverlay()"))
        assertFalse(inspectKt.contains("finishAndRemoveTask()"))
        assertTrue(inspectKt.contains("FLAG_ACTIVITY_REORDER_TO_FRONT"))
        assertTrue(manifest.contains("android:autoRemoveFromRecents=\"true\""))
        assertTrue(manifest.contains("android:stopWithTask=\"false\""))
        assertTrue(coordKt.contains("override fun onTaskRemoved("))
        assertTrue(coordKt.contains("Context.BIND_ABOVE_CLIENT"))
        assertTrue(inspectKt.contains("compactSettings=1"))
        assertTrue(inspectKt.contains("ACTION_INSPECT_VUOT_AI_OP") && inspectKt.contains("ACTION_INSPECT_VUOT_AI_RESULT"))
        assertTrue(coordKt.contains("fun isVuotAiOnline") && coordKt.contains("fun joinVuotAiByCode") && coordKt.contains("fun prepareVuotAiRoom") && coordKt.contains("fun beginVuotAiBattle") && coordKt.contains("fun recallMissingVuotAiMembers") && coordKt.contains("serverInRoom") && coordKt.contains("vuotAiJoinErrors"))
        val srvKt = File(base, "java/com/volam/cloneandroid/server/LocalDashboardServer.kt").readText(Charsets.UTF_8)
        assertTrue(srvKt.contains("/api/vuotai/recall"))
        assertTrue(uiHtml.contains("body.compact-settings #listWrap"))
        assertTrue(uiJs.contains("compactSettings") && uiJs.contains("inspectAcc") && uiJs.contains("vaBtnJoinCode") && uiJs.contains("vaBtnBegin") && uiJs.contains("vaBtnRecall") && uiJs.contains("Chưa vào phòng") && uiJs.contains("aTowerDailyLimit") && !uiJs.contains("rt.mapName"))
    }

    @Test
    fun v2LiveGridAndDisplayHardeningChecks() {
        val base = listOf(File("app/src/main"), File("src/main")).first { it.exists() }
        val protoKt = File(base, "java/com/volam/cloneandroid/worker/SlotProtocol.kt").readText(Charsets.UTF_8)
        val jsKt = File(base, "java/com/volam/cloneandroid/inject/JsScripts.kt").readText(Charsets.UTF_8)
        val workerKt = File(base, "java/com/volam/cloneandroid/worker/BaseSlotWorkerService.kt").readText(Charsets.UTF_8)
        val coordKt = File(base, "java/com/volam/cloneandroid/core/CoordinatorService.kt").readText(Charsets.UTF_8)
        val mainKt = File(base, "java/com/volam/cloneandroid/ui/MainActivity.kt").readText(Charsets.UTF_8)
        val uiJs = File(base, "assets/ui/app.js").readText(Charsets.UTF_8)

        assertTrue(protoKt.contains("KEY_PANE_WIDTH_DP") && protoKt.contains("KEY_PROFILE_FALLBACK"))
        assertTrue(jsKt.contains("window.__VLM_SKIP_DRAW__ === true && !window.__vlmOrbitSpyActive"))
        assertTrue(jsKt.contains("paneWidthDp") && jsKt.contains("__vlm_live_fit_css"))
        assertFalse(jsKt.contains("createLinearGradient = function ()"))
        assertFalse(jsKt.contains("Object.defineProperty(window, 'devicePixelRatio'"))
        assertTrue(workerKt.contains("ContextThemeWrapper") && workerKt.contains("relayout(w, h)"))
        assertTrue(workerKt.contains("lastAttachedSurface") && workerKt.contains("KEY_PROFILE_FALLBACK"))
        assertFalse(workerKt.contains("if (IMAGE_EXT_REGEX.matches(urlStr))"))
        assertTrue(coordKt.contains("fun syncLiveTabSurfaces") && coordKt.contains("fun detachAllLiveTabSurfaces"))
        assertTrue(coordKt.contains("SurfacePackage)?.release()") && coordKt.contains("lastWakeRenewAt"))
        assertTrue(mainKt.contains("listOf(1, 2, 6)") && mainKt.contains("activeIpGroupId"))
        assertTrue(mainKt.contains("setSystemGestureExclusionRects") && mainKt.contains("__selectAccountFromNative"))
        assertTrue(mainKt.contains("sp.release()") && mainKt.contains("Android 10"))
        assertTrue(uiJs.contains("window.__selectAccountFromNative = function"))
    }

    @Test
    fun v202SlotStabilityAndSmoothnessChecks() {
        val dir = kotlin.io.path.createTempDirectory("dstk-snap-path-").toFile()
        try {
            val store = ConfigStore(dir)
            store.load()
            val bigVal = "x".repeat(1_100_000)
            val rawSnap = JSONObject()
                .put("keep_big", bigVal)
                .put("h5_ipdu", "drop_me")
                .put("vltk_reward_pending:u9", "{}")
            val rawPath = store.getSessionSnapshotPath("acc_big")
            File(rawPath).writeText(rawSnap.toString(), Charsets.UTF_8)

            val cleanPath = store.prepareCleanSessionSnapshotFile("acc_big")
            assertEquals(rawPath, cleanPath)
            val parsed = JSONObject(File(cleanPath).readText(Charsets.UTF_8))
            assertEquals(1_100_000, parsed.getString("keep_big").length)
            assertFalse(parsed.has("h5_ipdu"))
            assertFalse(parsed.has("vltk_reward_pending:u9"))
        } finally {
            dir.deleteRecursively()
        }

        val base = listOf(File("app/src/main"), File("src/main")).first { it.exists() }
        val protoKt = File(base, "java/com/volam/cloneandroid/worker/SlotProtocol.kt").readText(Charsets.UTF_8)
        val coordKt = File(base, "java/com/volam/cloneandroid/core/CoordinatorService.kt").readText(Charsets.UTF_8)
        val workerKt = File(base, "java/com/volam/cloneandroid/worker/BaseSlotWorkerService.kt").readText(Charsets.UTF_8)
        val mainKt = File(base, "java/com/volam/cloneandroid/ui/MainActivity.kt").readText(Charsets.UTF_8)
        val srvKt = File(base, "java/com/volam/cloneandroid/server/LocalDashboardServer.kt").readText(Charsets.UTF_8)
        val uiJs = File(base, "assets/ui/app.js").readText(Charsets.UTF_8)

        assertTrue(protoKt.contains("KEY_SNAPSHOT_PATH"))
        assertTrue(coordKt.contains("HandlerThread(\"dstk-ipc\")"))
        assertTrue(coordKt.contains("override fun onBindingDied(") && coordKt.contains("override fun onNullBinding("))
        assertTrue(coordKt.contains("slotDeadUntil") && coordKt.contains("slotRetryCooldownUntil"))
        assertTrue(coordKt.contains("SLOT_ERROR") && coordKt.contains("KEY_SNAPSHOT_PATH"))
        assertTrue(coordKt.contains("fun getLiveChromeSummary()") && coordKt.contains("cachedAppPssMb"))
        assertTrue(workerKt.contains("class KeepAliveWebView") && workerKt.contains("setRendererPriorityPolicy"))
        assertTrue(workerKt.contains("offscreenPreRaster = false") && workerKt.contains("KEY_SNAPSHOT_PATH"))
        assertTrue(srvKt.contains("executor.submit {"))
        assertTrue(protoKt.contains("KEY_SURFACE_GEN"))
        assertTrue(coordKt.contains("fun setVisiblePanesFps("))
        assertTrue(workerKt.contains("isFocusableInTouchMode = true") && workerKt.contains("lastSurfaceGen"))
        assertTrue(mainKt.contains("surfaceGenCounter") && mainKt.contains("setVisiblePanesFps") && mainKt.contains("drawerWebView?.onPause()"))
        assertTrue(mainKt.contains("coord.getLiveChromeSummary()"))
        val gpKt = File(base, "java/com/volam/cloneandroid/inject/GamePatcher.kt").readText(Charsets.UTF_8)
        val apJs = File(base, "assets/js/autopilot-template.js").readText(Charsets.UTF_8)
        assertTrue(gpKt.contains("sellTownTrash") && gpKt.contains("hasSellableSharedGold") && gpKt.contains("hasCompleteGoldSet") && gpKt.contains("isTownOnlyActive") && gpKt.contains("ensureInTownReady"))
        assertTrue(apJs.contains("stepTownTrip") && apJs.contains("startTownTrip") && apJs.contains("maybeRequestTownErrand") && apJs.contains("isTownOnlyBlocked"))
        assertTrue(uiJs.contains("prevScrollLeft") && uiJs.contains("lastTbodyHtml"))
    }

    @Test
    fun socks5Bridge_andTouchForwarding_andNetworkRecovery() {
        val bridge = com.volam.cloneandroid.core.Socks5BridgeManager()
        bridge.resetActiveTunnels()
        assertFalse(bridge.probeTcpReachable("", 1080, 300))
        assertFalse(bridge.probeTcpReachable("127.0.0.1", 0, 300))
        assertFalse(bridge.probeTcpReachable("127.0.0.1", 1, 300))

        val base = File("src/main")
        val protoKt = File(base, "java/com/volam/cloneandroid/worker/SlotProtocol.kt").readText(Charsets.UTF_8)
        val coordKt = File(base, "java/com/volam/cloneandroid/core/CoordinatorService.kt").readText(Charsets.UTF_8)
        val workerKt = File(base, "java/com/volam/cloneandroid/worker/BaseSlotWorkerService.kt").readText(Charsets.UTF_8)
        val mainKt = File(base, "java/com/volam/cloneandroid/ui/MainActivity.kt").readText(Charsets.UTF_8)
        val bridgeKt = File(base, "java/com/volam/cloneandroid/core/Socks5BridgeManager.kt").readText(Charsets.UTF_8)

        assertTrue(protoKt.contains("CMD_TOUCH_EVENT") && protoKt.contains("KEY_MOTION_EVENT"))
        assertTrue(coordKt.contains("fun dispatchLiveTabTouch(") && coordKt.contains("NetworkCallback") && coordKt.contains("maybeAutoRecoverProxyDead"))
        assertTrue(workerKt.contains("fun dispatchTouch(") && workerKt.contains("createDisplayContext(display)") && workerKt.contains("ERR_INTERNET_DISCONNECTED"))
        assertTrue(mainKt.contains("dispatchLiveTabTouch(accId") && mainKt.contains("isFocusableInTouchMode = false"))
        assertTrue(bridgeKt.contains("keepAlive = true") && bridgeKt.contains("soTimeout = 0") && bridgeKt.contains("resetActiveTunnels()"))
    }

    @Test
    fun ultraLightHiddenTabs_autoOled_andOvernightStability() {
        val preloadVisible = JsScripts.buildPreloadScript(
            tabIndex = 0,
            accountId = "acc_test",
            fpsHeadlessMs = 33,
            disableCanvasRender = false
        )
        assertTrue(preloadVisible.contains("__pcSkiaPatched"))
        assertTrue(preloadVisible.contains("__vlmLowRamStyle"))
        assertTrue(preloadVisible.contains("__vlm-ul-on") && preloadVisible.contains("opacity:0.015!important;") && preloadVisible.contains("display:none!important;"))
        assertFalse(preloadVisible.contains("canvas{visibility:hidden!important;}"))

        val base = File("src/main")
        val protoKt = File(base, "java/com/volam/cloneandroid/worker/SlotProtocol.kt").readText(Charsets.UTF_8)
        val workerKt = File(base, "java/com/volam/cloneandroid/worker/BaseSlotWorkerService.kt").readText(Charsets.UTF_8)
        val mainKt = File(base, "java/com/volam/cloneandroid/ui/MainActivity.kt").readText(Charsets.UTF_8)
        val coordKt = File(base, "java/com/volam/cloneandroid/core/CoordinatorService.kt").readText(Charsets.UTF_8)

        assertTrue(protoKt.contains("KEY_CLEAR_CACHE"))
        assertTrue(workerKt.contains("sess.lastReloadAt = nowStart") && workerKt.contains("softReloadOffsetMs"))
        assertFalse(workerKt.contains("wv.layout(0, 0, 1, 1)"))
        assertFalse(workerKt.contains("if (IMAGE_EXT_REGEX.matches(urlStr))"))
        assertTrue(workerKt.contains("5000L") && workerKt.contains("KEY_CLEAR_CACHE"))
        assertTrue(coordKt.contains("hadNetworkLost") && coordKt.contains("lastActiveNetKey"))
        assertTrue(coordKt.contains("FOREGROUND_SERVICE_TYPE_SPECIAL_USE") && coordKt.contains("forceRenew"))
        assertTrue(coordKt.contains("15 * 60_000L") && coordKt.contains("domGcCursor") && coordKt.contains("lostRestartSeq"))
        assertTrue(coordKt.contains("persistRuntimeState(runningScheduler = schedulerRunning)"))
        assertTrue(mainKt.contains("AUTO_OLED_IDLE_MS") && mainKt.contains("syncKeepScreenOn") && mainKt.contains("onUserInteraction"))
        assertTrue(mainKt.contains("screenWakeReceiver") && mainKt.contains("ACTION_SCREEN_ON") && mainKt.contains("lastOledTapAt"))
    }

    @Test
    fun v2012_loadingLayout_hkmpFactionRouting_andNativeKeyboard() {
        val snaps = listOf(
            JSONObject().put("accountId", "a1").put("username", "u1").put("charName", "VDLow").put("faction", "Võ Đang").put("level", 112).put("role", "CLONE").put("online", true),
            JSONObject().put("accountId", "a2").put("username", "u2").put("charName", "VDHigh").put("faction", "Võ Đang").put("level", 150).put("role", "MAIN").put("online", true),
            JSONObject().put("accountId", "a3").put("username", "u3").put("charName", "NMOne").put("faction", "Nga My").put("level", 129).put("role", "CLONE").put("online", true),
            JSONObject().put("accountId", "a4").put("username", "u4").put("charName", "NDOne").put("faction", "Ngũ Độc").put("level", 119).put("role", "CLONE").put("online", true),
            JSONObject().put("accountId", "a5").put("username", "u5").put("charName", "NMLow").put("faction", "Nga My").put("level", 105).put("role", "CLONE").put("online", true)
        )
        val map = com.volam.cloneandroid.core.CoordinatorService.resolveHkmpFactionTargets(snaps)
        assertEquals("VDHigh", map["vo dang"]?.optString("targetName"))
        assertEquals("NMOne", map["nga my"]?.optString("targetName"))
        assertEquals("NDOne", map["ngu doc"]?.optString("targetName"))

        val base = File("src/main")
        val manifest = File(base, "AndroidManifest.xml").readText(Charsets.UTF_8)
        val protoKt = File(base, "java/com/volam/cloneandroid/worker/SlotProtocol.kt").readText(Charsets.UTF_8)
        val workerKt = File(base, "java/com/volam/cloneandroid/worker/BaseSlotWorkerService.kt").readText(Charsets.UTF_8)
        val jsKt = File(base, "java/com/volam/cloneandroid/inject/JsScripts.kt").readText(Charsets.UTF_8)
        val gpKt = File(base, "java/com/volam/cloneandroid/inject/GamePatcher.kt").readText(Charsets.UTF_8)
        val mainKt = File(base, "java/com/volam/cloneandroid/ui/MainActivity.kt").readText(Charsets.UTF_8)

        assertTrue(manifest.contains("windowSoftInputMode=\"adjustResize\""))
        assertTrue(protoKt.contains("CMD_COMMIT_INPUT") && protoKt.contains("KEY_INPUT_TEXT"))
        assertTrue(workerKt.contains("wv.layout(0, 0, 360, 640)") && workerKt.contains("fun commitInputText("))
        assertTrue(jsKt.contains("clientWidth === 0") && jsKt.contains("emitToHost('inputFocus'"))
        assertTrue(gpKt.contains("PATCHER_CACHE_VER = \"p82\"") && gpKt.contains("level: Number(o.lvl || o.lv || 0)"))
        assertTrue(mainKt.contains("WindowInsetsCompat.Type.ime()") && mainKt.contains("showNativeInputDialog"))
    }

    @Test
    fun v2013_hkmpLockedRepack_townChores_tabColors_andStability() {
        val fMap = com.volam.cloneandroid.core.CoordinatorService.resolveHkmpFactionTargets(listOf(
            JSONObject().put("accountId", "main").put("charName", "VDMain").put("faction", "Võ Đang").put("level", 150).put("role", "MAIN").put("online", true),
            JSONObject().put("accountId", "nm").put("charName", "NMHigh").put("faction", "Nga My").put("level", 130).put("role", "CLONE").put("online", true)
        ))
        val snap = JSONObject().apply {
            put("accountId", "nm")
            put("role", "CLONE")
            put("packRefused", "")
            put("packed", JSONArray().apply {
                put(JSONObject().put("uid", 1).put("name", "NM Khoa").put("faction", "Nga My").put("count", 3).put("locked", true))
                put(JSONObject().put("uid", 2).put("name", "VD Mo").put("faction", "Võ Đang").put("count", 4).put("locked", false))
                put(JSONObject().put("uid", 3).put("name", "VD Khoa").put("faction", "Võ Đang").put("count", 5).put("locked", true))
            })
        }
        val cls = com.volam.cloneandroid.core.CoordinatorService.classifyHkmpBagPacks(snap, "BY_FACTION", "main", "VDMain", fMap)
        assertEquals(1, cls.getJSONArray("toUnpackSelf").length())
        assertEquals(1, cls.getJSONArray("toSendDirect").length())
        assertEquals(1, cls.getJSONArray("toUnlockRepack").length())
        assertEquals(0, cls.getJSONArray("blockedLocked").length())

        val clsBlocked = com.volam.cloneandroid.core.CoordinatorService.classifyHkmpBagPacks(JSONObject(snap.toString()).put("packRefused", "refused"), "BY_FACTION", "main", "VDMain", fMap)
        assertEquals(0, clsBlocked.getJSONArray("toUnlockRepack").length())
        assertEquals(1, clsBlocked.getJSONArray("blockedLocked").length())

        // Bottom tab bar 3-color status mapping
        assertEquals("🟢", com.volam.cloneandroid.ui.MainActivity.resolveTabStatusDot(JSONObject().put("status", "RUNNING").put("actionStatus", "LT")))
        assertEquals("🔵", com.volam.cloneandroid.ui.MainActivity.resolveTabStatusDot(JSONObject().put("status", "TRANSFERRING").put("actionStatus", "Đang dồn thư")))
        assertEquals("🔵", com.volam.cloneandroid.ui.MainActivity.resolveTabStatusDot(JSONObject().put("status", "RUNNING").put("actionStatus", "Đang gom HKMP")))
        assertEquals("🔴", com.volam.cloneandroid.ui.MainActivity.resolveTabStatusDot(JSONObject().put("status", "LOGGING_IN").put("actionStatus", "Đang tải...")))
        assertEquals("🔴", com.volam.cloneandroid.ui.MainActivity.resolveTabStatusDot(JSONObject().put("status", "RUNNING").put("actionStatus", "Mất kết nối")))
        assertEquals("⚫", com.volam.cloneandroid.ui.MainActivity.resolveTabStatusDot(JSONObject().put("status", "STOPPED")))

        val base = File("src/main")
        val workerKt = File(base, "java/com/volam/cloneandroid/worker/BaseSlotWorkerService.kt").readText(Charsets.UTF_8)
        val gpKt = File(base, "java/com/volam/cloneandroid/inject/GamePatcher.kt").readText(Charsets.UTF_8)
        val uiJs = File(base, "assets/ui/app.js").readText(Charsets.UTF_8)
        // Only manual freeRamNow may keep wv.clearCache(false) (1 occurrence total)
        assertEquals(1, workerKt.split("wv.clearCache(false)").size - 1)
        assertTrue(workerKt.contains("90_000L") && workerKt.contains("220.0"))
        assertTrue(gpKt.contains("runTownChores: async function") && gpKt.contains("locked: Boolean(it.lock)"))
        val idxOn = uiJs.indexOf("id=\"aOn\"")
        val idxEnsure = uiJs.indexOf("id=\"aEnsureCombat\"")
        assertTrue(idxOn > 0 && idxEnsure > idxOn && (idxEnsure - idxOn) < 200)
        assertTrue(uiJs.contains("Gói sẵn trong rương:"))
    }

    @Test
    fun v2014_townFarmFirst_townHold_andHkmpServerLimitAutoUnpack() {
        assertTrue(com.volam.cloneandroid.core.CoordinatorService.isServerMailLimitError("Mỗi tài khoản chỉ nhận quà từ tối đa 5 tài khoản khác mỗi ngày"))
        assertTrue(com.volam.cloneandroid.core.CoordinatorService.isServerMailLimitError("Gửi vật phẩm cần nhân vật cấp 90"))
        assertTrue(com.volam.cloneandroid.core.CoordinatorService.isServerMailLimitError("recipient_limit"))
        assertFalse(com.volam.cloneandroid.core.CoordinatorService.isServerMailLimitError("network timeout"))

        val base = File("src/main")
        val gpKt = File(base, "java/com/volam/cloneandroid/inject/GamePatcher.kt").readText(Charsets.UTF_8)
        val tplJs = File(base, "assets/js/autopilot-template.js").readText(Charsets.UTF_8)
        val workerKt = File(base, "java/com/volam/cloneandroid/worker/BaseSlotWorkerService.kt").readText(Charsets.UTF_8)
        val coordKt = File(base, "java/com/volam/cloneandroid/core/CoordinatorService.kt").readText(Charsets.UTF_8)

        assertTrue(gpKt.contains("PATCHER_CACHE_VER = \"p82\""))
        assertTrue(tplJs.contains("const runTownTx = async") && tplJs.contains("trip.leavingSince"))
        assertTrue(gpKt.contains("rg(\"farm\")") && gpKt.contains("savedPrev: null") && gpKt.contains("releaseTownHold: async function"))
        assertTrue(gpKt.contains("__VLM_TOWN_HOLD_UNTIL__"))
        assertTrue(tplJs.contains("__VLM_TOWN_HOLD_UNTIL__") && tplJs.contains("__townRunnerBusy"))
        assertTrue(workerKt.contains("\"releaseTownHold\""))
        assertTrue(coordKt.contains("unpackToFreeBag") && coordKt.contains("cappedTargets"))
        assertTrue(gpKt.contains("wbTowerGuard") && gpKt.contains("disarmTowerMode") && gpKt.contains("__VLM_GOLD_SET_FAIL_CD__"))
        assertTrue(tplJs.contains("isStaleStopped") && tplJs.contains("if (inActiveBoss) {"))
        val mainKtSrc = File(base, "java/com/volam/cloneandroid/ui/MainActivity.kt").readText(Charsets.UTF_8)
        assertTrue(mainKtSrc.contains("minHeight = dp(42)") && mainKtSrc.contains("WindowInsetsCompat.Type.systemGestures()"))
        val uiAppJs = File(base, "assets/ui/app.js").readText(Charsets.UTF_8)
        assertTrue(uiAppJs.contains("function patchVuotAiLiveOnly(body)") && uiAppJs.contains("vaBtnSelectAll") && uiAppJs.contains("vaBtnSelectOnline") && uiAppJs.contains("body.querySelectorAll('.va-member-chk').forEach((chk) =>"))
    }

    @Test
    fun v2015_sequentialTransferLock_andHkmpCraftPrioritySorting() {
        val combined = mapOf(
            "Sparse" to (1 to 12),
            "Near" to (5 to 6),
            "ExtraSet" to (9 to 6),
            "CraftGap3" to (6 to 6),
            "CraftGap1" to (6 to 6)
        )
        val targetHave = mapOf(
            "Sparse" to 0,
            "Near" to 4,
            "ExtraSet" to 6,
            "CraftGap3" to 3,
            "CraftGap1" to 5
        )
        val items = listOf(
            JSONObject().put("name", "Sparse").put("count", 1).put("cost", 12),
            JSONObject().put("name", "Near").put("count", 1).put("cost", 6),
            JSONObject().put("name", "ExtraSet").put("count", 3).put("cost", 6),
            JSONObject().put("name", "CraftGap3").put("count", 3).put("cost", 6),
            JSONObject().put("name", "CraftGap1").put("count", 1).put("cost", 6)
        )
        val sorted = com.volam.cloneandroid.core.CoordinatorService.sortHkmpItemsByPriority(items, combined, targetHave)
        assertEquals(
            listOf("CraftGap1", "CraftGap3", "ExtraSet", "Near", "Sparse"),
            sorted.map { it.optString("name") }
        )

        val coordKt = File("src/main/java/com/volam/cloneandroid/core/CoordinatorService.kt").readText(Charsets.UTF_8)
        assertTrue(coordKt.contains("interAccountTransferBusy"))
        assertTrue(coordKt.contains("orderedSnaps"))
        assertTrue(coordKt.contains("delay(2500L)") && coordKt.contains("delay(1800L)") && coordKt.contains("delay(3000L)"))
    }

    @Test
    fun v2020_liveTestFixes_buffBatch_rewardsGuard_inVuotAi_curSkillIdFallback() {
        val tplJs = File("src/main/assets/js/autopilot-template.js").readText(Charsets.UTF_8)
        val gpKt = File("src/main/java/com/volam/cloneandroid/inject/GamePatcher.kt").readText(Charsets.UTF_8)
        assertFalse(tplJs.contains("checkBuffsAuto("))
        assertTrue(tplJs.contains("await checkAutoUseBuffs({ inTownBatch: true });"))
        assertFalse(tplJs.contains("live.inVa"))
        assertTrue(tplJs.contains("!live.inWorldBossArena && !live.inVuotAi && !live.vaPreparing"))
        assertTrue(tplJs.contains("state.rewardsNeedsTown = hasClaimable;"))
        assertFalse(tplJs.contains("wantGiftTown"))
        assertTrue(tplJs.contains("[12 * 60, 20 * 60, 22 * 60].some((m) => Math.abs(startMins - m) <= 5)"))
        assertTrue(gpKt.contains("l.P && l.P.main && l.P.main.id"))
    }

    @Test
    fun v2021_towerDailyLimit500Rev2Migration_andLatentBugFixes() {
        val dir = createTempDir(prefix = "dstk-tower-500-")
        try {
            val dbFile = File(dir, "db.json")
            dbFile.writeText(
                JSONObject()
                    .put("settings", JSONObject().put("port", 8798).put("towerDailyLimit2000Migrated", true))
                    .put(
                        "accounts",
                        org.json.JSONArray()
                            .put(JSONObject().put("id", "a1").put("username", "u1").put("autoConfig", JSONObject().put("towerDailyLimit", 2000)))
                            .put(JSONObject().put("id", "a2").put("username", "u2").put("autoConfig", JSONObject().put("towerDailyLimit", 0)))
                            .put(JSONObject().put("id", "a3").put("username", "u3").put("autoConfig", JSONObject().put("towerDailyLimit", 1234)))
                    )
                    .toString(),
                Charsets.UTF_8
            )
            val store = ConfigStore(dir)
            store.load()
            assertTrue(store.getSettings().towerDailyLimit500Rev2Migrated)
            assertEquals(500, store.getAccount("a1")!!.autoConfig.towerDailyLimit)
            assertEquals(0, store.getAccount("a2")!!.autoConfig.towerDailyLimit)
            assertEquals(1234, store.getAccount("a3")!!.autoConfig.towerDailyLimit)
        } finally {
            dir.deleteRecursively()
        }
        val gpKt = File("src/main/java/com/volam/cloneandroid/inject/GamePatcher.kt").readText(Charsets.UTF_8)
        assertTrue(gpKt.contains("var towerDailyCapNotice = function (outcome) {"))
        assertTrue(gpKt.contains("🎫 Đã leo hết"))
        assertTrue(gpKt.contains("window.__VLM_TOWER_KEEP_AFTER_LIMIT__"))
        assertTrue(gpKt.contains("match(/đã nhận thưởng lần đầu đủ"))
    }

    @Test
    fun v2022_vaReflect150x_andAutoTowerEase() {
        assertEquals(false, com.volam.cloneandroid.data.AutoConfig().autoTowerEase)
        assertEquals("auto", com.volam.cloneandroid.data.VuotAiSettings().reflectSkillMode)
        val merged = com.volam.cloneandroid.data.VuotAiSettings().mergePatch(JSONObject().put("reflectSkillMode", "150x"))
        assertEquals("150x", merged.reflectSkillMode)
        val bad = com.volam.cloneandroid.data.VuotAiSettings().mergePatch(JSONObject().put("reflectSkillMode", "999x"))
        assertEquals("auto", bad.reflectSkillMode)
        val gpKt = File("src/main/java/com/volam/cloneandroid/inject/GamePatcher.kt").readText(Charsets.UTF_8)
        assertTrue(gpKt.contains("PATCHER_CACHE_VER = \"p82\""))
        assertTrue(gpKt.contains("window.__VLM_TOWER_EASE__"))
        assertTrue(gpKt.contains("window.__VLM_DAILY_REPORT__") && gpKt.contains("vlm_daily_shards_v1_"))
        val srvKt = File("src/main/java/com/volam/cloneandroid/server/LocalDashboardServer.kt").readText(Charsets.UTF_8)
        assertTrue(srvKt.contains("/api/daily-report"))
        val wKt = File("src/main/java/com/volam/cloneandroid/worker/BaseSlotWorkerService.kt").readText(Charsets.UTF_8)
        assertTrue(wKt.contains("\"dailyReport\""))
        val uiJs = File("src/main/assets/ui/app.js").readText(Charsets.UTF_8)
        assertTrue(uiJs.contains("dailyReportBox") && uiJs.contains("refresh-report"))
        assertTrue(gpKt.contains("window.__VLM_SYNC_TOWER_PAID__") && gpKt.contains("towerPaidToday"))
        assertTrue(gpKt.contains("SK_150_IDS") && gpKt.contains("best150"))
        val tplJs = File("src/main/assets/js/autopilot-template.js").readText(Charsets.UTF_8)
        assertTrue(tplJs.contains("checkAutoTowerEase(") && tplJs.contains("autoTowerEase"))
        assertTrue(tplJs.contains("towerServerConfirmed") && tplJs.contains("towerPaidToday"))
        val coordKt = File("src/main/java/com/volam/cloneandroid/core/CoordinatorService.kt").readText(Charsets.UTF_8)
        assertFalse(coordKt.contains("rt.towerClearedToday = rt.towerClearedToday + step"))
        val actKt = File("src/main/java/com/volam/cloneandroid/ui/MainActivity.kt").readText(Charsets.UTF_8)
        assertTrue(actKt.contains("text = \"🌙 Treo\""))
        assertTrue(actKt.contains("bottomTabsScroll?.visibility = View.VISIBLE"))
        assertFalse(actKt.contains("bottomTabsScroll?.visibility = if (viewMode == 1)"))
    }

    @Test
    fun v2025_vuotAiTxSafetyGuards() {
        val gpKt = File("src/main/java/com/volam/cloneandroid/inject/GamePatcher.kt").readText(Charsets.UTF_8)
        assertTrue(gpKt.contains("PATCHER_CACHE_VER = \"p82\""))
        assertTrue(gpKt.contains("(va && (va.inVa || va.vaPreparing))"))
        assertTrue(gpKt.contains("window.localGameStorage.flush"))
        assertTrue(gpKt.contains("retryPending()"))
        assertTrue(gpKt.contains("no_xp_pending"))
        assertTrue(gpKt.contains("localRewardBusy") && gpKt.contains("__vlmVuotAiCombatStep"))

        val tplJs = File("src/main/assets/js/autopilot-template.js").readText(Charsets.UTF_8)
        assertTrue(tplJs.contains("if (__vaBuff?.inVuotAi || __vaBuff?.vaPreparing) return;"))
        assertTrue(tplJs.contains("if (__vaEv?.inVuotAi || __vaEv?.vaPreparing) return;"))
        assertTrue(tplJs.contains("if (__vaRw?.inVuotAi || __vaRw?.vaPreparing) return;"))
        assertTrue(tplJs.contains("if (__vaMail?.inVuotAi || __vaMail?.vaPreparing) return;"))
        assertTrue(tplJs.contains("live.inVuotAi || live.vaPreparing || live.inWorldBossArena"))
        assertTrue(tplJs.contains("live?.inVuotAi || live?.vaPreparing || live?.inWorldBossArena"))
        assertTrue(tplJs.contains("!live.inVuotAi && !live.vaPreparing"))
        assertTrue(tplJs.contains("!live?.inVuotAi && !live?.vaPreparing && !live?.inWorldBossArena"))

        val coordKt = File("src/main/java/com/volam/cloneandroid/core/CoordinatorService.kt").readText(Charsets.UTF_8)
        assertTrue(coordKt.contains("private var vuotAiPreparing: Boolean = false"))
        assertTrue(coordKt.contains("vuotAiRunning || vuotAiPreparing"))
        assertTrue(coordKt.contains("delay(2500L)"))
    }

    @Test
    fun v2026_logsTabSelectedAccountScopeAndNoSelectedIdBug() {
        val uiJs = File("src/main/assets/ui/app.js").readText(Charsets.UTF_8)
        assertTrue(uiJs.contains("let logFilter = 'SELECTED';"))
        assertFalse(uiJs.contains("selectedId"))
        assertTrue(uiJs.contains("function getActiveDailyReportScope()"))
        assertTrue(uiJs.contains("dailyReportReqSeq"))
        assertTrue(uiJs.contains("const dailyReportCache = new Map();"))
        val reportIdx = uiJs.indexOf("📊 Thống kê ngày")
        val selBtnIdx = uiJs.indexOf("data-log-act=\"filter-sel\"")
        val boxIdx = uiJs.indexOf("id=\"dailyReportBox\"")
        assertTrue(reportIdx in 0 until selBtnIdx && selBtnIdx < boxIdx)
    }

    @Test
    fun v2027_customSelectPickerAndPortraitForgeLayoutFix() {
        val jsKt = File("src/main/java/com/volam/cloneandroid/inject/JsScripts.kt").readText(Charsets.UTF_8)
        assertTrue(jsKt.contains("__vlm_select_sheet"))
        assertTrue(jsKt.contains("HTMLSelectElement"))
        assertTrue(jsKt.contains("new Event('change', { bubbles: true })"))
        assertTrue(jsKt.contains("Date.now() - openedAt < 180"))
        assertTrue(jsKt.contains(".hkf,.mktf{flex-wrap:wrap!important"))
        assertTrue(jsKt.contains("#hkCards,.hkcards{grid-template-columns:minmax(0,1fr)!important"))

        val workerKt = File("src/main/java/com/volam/cloneandroid/worker/BaseSlotWorkerService.kt").readText(Charsets.UTF_8)
        assertTrue(workerKt.contains("override fun onJsPrompt("))
        assertTrue(workerKt.contains("override fun onJsBeforeUnload("))
    }

    @Test
    fun v2029_horseSystemTxSafetyAndPolicyGuards() {
        val gpKt = File("src/main/java/com/volam/cloneandroid/inject/GamePatcher.kt").readText(Charsets.UTF_8)
        assertTrue(gpKt.contains("PATCHER_CACHE_VER = \"p82\""))
        assertTrue(gpKt.contains("_waitHorseTxIdle: async function"))
        assertTrue(gpKt.contains("localEquipmentAutoStable"))
        assertTrue(gpKt.contains("Math.max(0, beforeCnt - afterCnt)"))
        assertTrue(gpKt.contains("const stillThere = o.inv.some"))
        assertTrue(gpKt.contains("policy.allowOpenHorseChests !== false"))

        val coordKt = File("src/main/java/com/volam/cloneandroid/core/CoordinatorService.kt").readText(Charsets.UTF_8)
        assertTrue(coordKt.contains("obj.put(\"_allowOpenHorseChests\", store.getSettings().horseAutoOpenChests)"))
        val horseStart = coordKt.indexOf("suspend fun maybeRunHorseShare(")
        val horseEnd = coordKt.indexOf("private suspend fun collectHkmpShardSnapshots", horseStart)
        val horseFn = coordKt.substring(horseStart, horseEnd)
        assertFalse(horseFn.contains("scope.launch"))
        assertTrue(horseFn.contains("sendVuotAiOp(recId, \"claimHorseMail\""))

        val workerKt = File("src/main/java/com/volam/cloneandroid/worker/BaseSlotWorkerService.kt").readText(Charsets.UTF_8)
        assertTrue(workerKt.contains("allowOpenHorseChests"))
    }

    @Test
    fun v2030_autoCloseIdle300AndHkcAutoUnlock() {
        val ac = AutoConfig()
        assertEquals(300, ac.autoCloseIdleSec)
        val patchedOff = ac.mergePatch(JSONObject().put("autoCloseIdleSec", 0))
        assertEquals(0, patchedOff.autoCloseIdleSec)
        val json = patchedOff.toJson()
        assertEquals(0, json.getInt("autoCloseIdleSec"))
        val reloaded = AutoConfig.fromJson(JSONObject().put("autoCloseIdleSec", 420))
        assertEquals(420, reloaded.autoCloseIdleSec)

        val tplJs = File("src/main/assets/js/autopilot-template.js").readText(Charsets.UTF_8)
        assertTrue(tplJs.contains("autoCloseIdleSec: 300"))
        assertFalse(tplJs.contains("autoCloseIdleSec: 12"))
        assertTrue(tplJs.contains("Number.isFinite(rawIdle)"))

        val appJs = File("src/main/assets/ui/app.js").readText(Charsets.UTF_8)
        assertTrue(appJs.contains("id=\"aAutoCloseIdle\""))
        assertTrue(appJs.contains("id=\"aAutoCloseIdleSec\""))

        val gpKt = File("src/main/java/com/volam/cloneandroid/inject/GamePatcher.kt").readText(Charsets.UTF_8)
        assertTrue(gpKt.contains("localEquipmentAction(\"lock\", it, { locked: false })"))
        assertTrue(gpKt.contains("unlocked: unlockedCount"))
    }

    @Test
    fun v2031_goldBossDonePersistenceAndTowerEntry() {
        val gpKt = File("src/main/java/com/volam/cloneandroid/inject/GamePatcher.kt").readText(Charsets.UTF_8)
        assertTrue(gpKt.contains("vlm_gb_done_v1:"))
        assertTrue(gpKt.contains("if (!out.done && info.boss && info.alive !== false)"))
        assertTrue(gpKt.contains("if (outcome && outcome.goldBoss)"))
        assertTrue(gpKt.contains("var dm = txt.match(/(\\d+)\\s*\\/\\s*(\\d+)/);"))
        assertTrue(gpKt.contains("enterTower: function () {"))

        val tplJs = File("src/main/assets/js/autopilot-template.js").readText(Charsets.UTF_8)
        assertTrue(tplJs.contains("const needEnterTower = currentMode !== 'tower'"))
        assertTrue(tplJs.contains("actionsTower.enterTower()"))
    }

    @Test
    fun v2035_hkmpFactionSetFunnelingAnd10ItemWaves() {
        assertEquals(10, CoordinatorService.MAX_HKMP_ITEMS_PER_MAIL)
        assertEquals(10, CoordinatorService.HKMP_FACTION_GRPS.size)
        val allGrps = CoordinatorService.HKMP_FACTION_GRPS.values.flatten().sorted()
        assertEquals((1..28).toList(), allGrps)

        assertEquals(24, CoordinatorService.resolveHkmpSetGrp(JSONObject().put("name", "Lăng Nhạc Thái Cực Kiếm").put("grp", 24)))
        assertEquals(10, CoordinatorService.resolveHkmpSetGrp(JSONObject().put("name", "Thê Hoàng Băng Tuy Cẩm Uyển")))
        assertEquals(12, CoordinatorService.resolveHkmpSetGrp(JSONObject().put("name", "Ô Lung Xích Hạt Bí Trang")))
        assertEquals(4, CoordinatorService.resolveHkmpSetGrp(JSONObject().put("name", "Hãm Thiên Thừa Long Chiến Ngoa")))
        assertEquals(14, CoordinatorService.resolveHkmpSetGrp(JSONObject().put("name", "Chú Phọc Phá Giáp Đầu Hoàn")))
        assertEquals(28, CoordinatorService.resolveHkmpSetGrp(JSONObject().put("name", "Vụ Hoan Tùng Phong Tuyết ảnh Ngoa")))

        assertTrue(CoordinatorService.matchesHkmpFilter(
            JSONObject().put("name", "Lăng Nhạc Thái Cực Kiếm").put("faction", "Võ Đang phái").put("grp", 24),
            filterFaction = "Võ Đang phái"
        ))
        assertFalse(CoordinatorService.matchesHkmpFilter(
            JSONObject().put("name", "Cập Phong Chân Vũ Kiếm").put("faction", "Võ Đang phái").put("grp", 25),
            filterGrps = setOf(24)
        ))

        val snap = JSONObject().put("accountId", "c1").put("role", "CLONE").put("packed", JSONArray().apply {
            put(JSONObject().put("uid", 1).put("name", "Lăng Nhạc Thái Cực Kiếm").put("faction", "Võ Đang phái").put("grp", 24).put("count", 3).put("locked", false))
            put(JSONObject().put("uid", 2).put("name", "Cập Phong Chân Vũ Kiếm").put("faction", "Võ Đang phái").put("grp", 25).put("count", 2).put("locked", true))
        })
        val cls = CoordinatorService.classifyHkmpBagPacks(snap, "TO_MAIN", "m1", "MainChar", emptyMap(), filterGrps = setOf(24))
        assertEquals(1, cls.getJSONArray("toSendDirect").length())
        assertEquals(0, cls.getJSONArray("toUnlockRepack").length())
        assertEquals(0, cls.getJSONArray("toUnpackSelf").length())

        val ready3 = (1..3).map { JSONObject().put("uid", it).put("name", "P$it").put("count", 1) }
        val loose12 = (1..12).map { JSONObject().put("name", "L$it").put("count", 1) }
        val plan = CoordinatorService.planHkmpConsolidatedWaves(ready3, loose12, freeSlots = 20, reserveSlots = 2)
        assertEquals(2, plan.waves.size)
        assertEquals(10, plan.waves[0].existing.size + plan.waves[0].pack.size)
        assertEquals(5, plan.waves[1].existing.size + plan.waves[1].pack.size)
    }

    @Test
    fun v2036_perMemberReflectSkillMode() {
        val va = com.volam.cloneandroid.data.VuotAiSettings().mergePatch(
            JSONObject()
                .put("reflectSkillMode", "1x")
                .put(
                    "memberReflectSkillModes",
                    JSONObject().put("a1", "150x").put("a2", "3x").put("bad", "hack")
                )
        )
        assertEquals("150x", va.resolveReflectSkillMode("a1"))
        assertEquals("3x", va.resolveReflectSkillMode("a2"))
        assertEquals("1x", va.resolveReflectSkillMode("bad"))
        assertEquals("1x", va.resolveReflectSkillMode("other"))
        val roundTrip = com.volam.cloneandroid.data.VuotAiSettings.fromJson(va.toJson())
        assertEquals("150x", roundTrip.resolveReflectSkillMode("a1"))

        val coordKt = File("src/main/java/com/volam/cloneandroid/core/CoordinatorService.kt").readText(Charsets.UTF_8)
        assertTrue(coordKt.contains("buildVuotAiCfgJson(cfg, id)"))
        val appJs = File("src/main/assets/ui/app.js").readText(Charsets.UTF_8)
        assertTrue(appJs.contains("va-member-reflect-skill"))
    }

    @Test
    fun v2039_stabilitySoloRoomAndTowerEaseGuards() {
        val gpKt = File("src/main/java/com/volam/cloneandroid/inject/GamePatcher.kt").readText(Charsets.UTF_8)
        assertTrue(gpKt.contains("PATCHER_CACHE_VER = \"p82\""))
        assertTrue(gpKt.contains("const room = (_rawRoom && _rawRoom.solo !== true) ? _rawRoom : null;"))
        assertTrue(gpKt.contains("setTimeout(r, 500)"))
        assertTrue(gpKt.contains("await towerEase.load(true)"))
        assertTrue(gpKt.contains("rebirthAura = c => {\\n    if (window.__VLM_SKIP_DRAW__) return;"))
        assertTrue(gpKt.contains("!window.__VLM_SKIP_DRAW__ && rebirthAura(n);"))

        val workerKt = File("src/main/java/com/volam/cloneandroid/worker/BaseSlotWorkerService.kt").readText(Charsets.UTF_8)
        assertTrue(workerKt.contains("sess.currentStatus == \"RUNNING\""))
        assertTrue(workerKt.contains("RENDERER_PRIORITY_IMPORTANT"))
        assertTrue(workerKt.contains("protectedUntil"))

        val appKt = File("src/main/java/com/volam/cloneandroid/CloneAndroidApp.kt").readText(Charsets.UTF_8)
        assertTrue(appKt.contains("setDefaultUncaughtExceptionHandler"))
        assertTrue(appKt.contains("crash.log"))

        val coordKt = File("src/main/java/com/volam/cloneandroid/core/CoordinatorService.kt").readText(Charsets.UTF_8)
        assertTrue(coordKt.contains("lastErrorRecoveryAt"))
        assertTrue(coordKt.contains("vaLastAutoRejoinAt"))
        assertTrue(coordKt.contains("consecutiveIdle >= 4"))
        assertTrue(coordKt.contains("vltk_reward_pending:") || workerKt.contains("vltk_reward_pending:"))
        assertTrue(workerKt.contains("minOf(sess.fpsMs, 100)"))

        val apTpl = File("src/main/assets/js/autopilot-template.js").readText(Charsets.UTF_8)
        assertTrue(apTpl.contains("if (protectedBattle && state.rewardRetryClicks >= 3 && elapsed >= 25000"))
        assertTrue(gpKt.contains("REWARD_BUSY"))
        assertTrue(coordKt.contains("18_000L"))
        assertTrue(coordKt.contains("preSnap"))
    }

    @Test
    fun v2050_phase1PrewarmSleepWakeAndQuickSwitch() {
        val cacheDir = tempFolder.newFolder("gp_cache")
        val url = "https://volamidle.vn/app/game.js?v=622"
        val sample = "console.log('ok');".toByteArray(Charsets.UTF_8)
        com.volam.cloneandroid.inject.GamePatcher.writeCachedPatchedBytes(url, sample, cacheDir, etag = "\"e1\"", lastModified = "Wed, 01 Jan 2027 00:00:00 GMT")
        val readBack = com.volam.cloneandroid.inject.GamePatcher.readCachedPatchedBytes(url, cacheDir)
        assertNotNull(readBack)
        assertEquals("console.log('ok');", readBack!!.toString(Charsets.UTF_8))

        val effects = com.volam.cloneandroid.ui.SleepWakeController.buildWakeSuppressVisualEffects(
            existingEffects = 0,
            sdkInt = android.os.Build.VERSION_CODES.P
        )
        assertTrue(effects != 0)

        assertEquals("switchAccountsJson", InspectActivity.EXTRA_SWITCH_ACCOUNTS_JSON)
        assertEquals("nextAccountId", InspectActivity.EXTRA_NEXT_ACCOUNT_ID)
    }
}
