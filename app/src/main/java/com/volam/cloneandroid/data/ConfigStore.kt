package com.volam.cloneandroid.data

import com.volam.cloneandroid.core.normalizeSlotId
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.time.Instant

class ConfigStore(private val dataDir: File) {
    private val lock = Any()
    private val dbFile = File(dataDir, "db.json")
    private val secretBox = SecretBox(dataDir)
    val sessionsDir = File(dataDir, "sessions")

    private var settings: AppSettings = AppSettings()
    private var lastStatsVnDate: String = currentVnDate()
    private val proxyGroups: MutableList<ProxyGroup> = mutableListOf(ProxyGroup.defaultDirect())
    private val accounts: MutableList<AccountRecord> = mutableListOf()
    private val rareLootHistory: MutableList<RareLootEntry> = mutableListOf()
    private val vuotAiHistory: MutableList<VuotAiHistoryEntry> = mutableListOf()
    private var knbLedger: JSONObject = JSONObject().put("vnDate", currentVnDate()).put("byAccount", JSONObject())

    fun ensureDirs() {
        if (!dataDir.exists()) dataDir.mkdirs()
        if (!sessionsDir.exists()) sessionsDir.mkdirs()
    }

    fun load() = synchronized(lock) {
        ensureDirs()
        if (!dbFile.exists()) {
            settings = settings.copy(deviceIdSeed = settings.deviceIdSeed.ifBlank { java.util.UUID.randomUUID().toString().replace("-", "").take(16) })
            saveLocked()
            return@synchronized
        }
        try {
            val parsed = JSONObject(dbFile.readText(Charsets.UTF_8))
            lastStatsVnDate = parsed.optString("lastStatsVnDate", "").trim().ifBlank { currentVnDate() }
            var loadedSettings = AppSettings.fromJson(parsed.optJSONObject("settings"))
            var migrated = false
            if (loadedSettings.deviceIdSeed.isBlank()) {
                loadedSettings = loadedSettings.copy(deviceIdSeed = java.util.UUID.randomUUID().toString().replace("-", "").take(16))
                migrated = true
            }
            val needTower2000Migrate = !loadedSettings.towerDailyLimit2000Migrated
            if (needTower2000Migrate) {
                loadedSettings = loadedSettings.copy(towerDailyLimit2000Migrated = true)
                migrated = true
            }
            val needTower500Rev2Migrate = !loadedSettings.towerDailyLimit500Rev2Migrated
            if (needTower500Rev2Migrate) {
                loadedSettings = loadedSettings.copy(towerDailyLimit500Rev2Migrated = true)
                migrated = true
            }
            settings = loadedSettings

            val pgArr = parsed.optJSONArray("proxyGroups")
            val loadedGroups = mutableListOf<ProxyGroup>()
            if (pgArr != null) {
                for (i in 0 until pgArr.length()) {
                    pgArr.optJSONObject(i)?.let { rawPg ->
                        val rawPwd = rawPg.optString("password", "")
                        if (rawPwd.isNotEmpty() && !secretBox.isEncrypted(rawPwd)) migrated = true
                        if (rawPwd.isNotEmpty()) rawPg.put("password", secretBox.decrypt(rawPwd))
                        loadedGroups.add(ProxyGroup.fromJson(rawPg))
                    }
                }
            }
            if (loadedGroups.none { it.id == "direct" }) {
                loadedGroups.add(0, ProxyGroup.defaultDirect())
            }
            proxyGroups.clear()
            proxyGroups.addAll(loadedGroups)

            val accArr = parsed.optJSONArray("accounts")
            accounts.clear()
            if (accArr != null) {
                for (i in 0 until accArr.length()) {
                    accArr.optJSONObject(i)?.let { rawObj ->
                        val rawPwd = rawObj.optString("password", "")
                        if (rawPwd.isNotEmpty() && !secretBox.isEncrypted(rawPwd)) migrated = true
                        if (rawPwd.isNotEmpty()) rawObj.put("password", secretBox.decrypt(rawPwd))
                        var acc = AccountRecord.fromJson(rawObj)
                        if (needTower2000Migrate && acc.autoConfig.towerDailyLimit == 500) {
                            acc = acc.copy(autoConfig = acc.autoConfig.copy(towerDailyLimit = 2000))
                            migrated = true
                        }
                        if (needTower500Rev2Migrate && acc.autoConfig.towerDailyLimit == 2000) {
                            acc = acc.copy(autoConfig = acc.autoConfig.copy(towerDailyLimit = 500))
                            migrated = true
                        }
                        if (TransferConfig.isLegacyDefaultCategories(acc.transferConfig.categories)) {
                            accounts.add(acc.copy(transferConfig = acc.transferConfig.copy(categories = TransferConfig.DEFAULT_CATEGORIES)))
                            migrated = true
                        } else {
                            accounts.add(acc)
                        }
                    }
                }
            }
            val lootArr = parsed.optJSONArray("rareLootHistory")
            rareLootHistory.clear()
            if (lootArr != null) {
                for (i in 0 until lootArr.length().coerceAtMost(120)) {
                    RareLootEntry.fromJson(lootArr.optJSONObject(i))?.let { rareLootHistory.add(it) }
                }
            }
            val vaArr = parsed.optJSONArray("vuotAiHistory")
            vuotAiHistory.clear()
            if (vaArr != null) {
                for (i in 0 until vaArr.length().coerceAtMost(30)) {
                    VuotAiHistoryEntry.fromJson(vaArr.optJSONObject(i))?.let { vuotAiHistory.add(it) }
                }
            }
            val ldgObj = parsed.optJSONObject("knbLedger")
            knbLedger = if (ldgObj != null && ldgObj.optJSONObject("byAccount") != null) {
                JSONObject()
                    .put("vnDate", ldgObj.optString("vnDate", currentVnDate()))
                    .put("byAccount", ldgObj.optJSONObject("byAccount") ?: JSONObject())
            } else {
                JSONObject().put("vnDate", currentVnDate()).put("byAccount", JSONObject())
            }
            if (migrated) saveLocked()
        } catch (_: Exception) {
            saveLocked()
        }
    }

    private fun saveLocked() {
        ensureDirs()
        val root = JSONObject().apply {
            put("version", 1)
            put("lastStatsVnDate", lastStatsVnDate)
            put("settings", settings.toJson())
            put("proxyGroups", JSONArray().apply {
                proxyGroups.forEach { pg ->
                    val obj = pg.toJson()
                    if (pg.password.isNotEmpty()) obj.put("password", secretBox.encrypt(pg.password))
                    put(obj)
                }
            })
            put("accounts", JSONArray().apply {
                accounts.forEach { acc ->
                    val obj = acc.toJson(maskPassword = false)
                    if (acc.password.isNotEmpty()) obj.put("password", secretBox.encrypt(acc.password))
                    put(obj)
                }
            })
            put("rareLootHistory", JSONArray().apply { rareLootHistory.forEach { put(it.toJson()) } })
            put("vuotAiHistory", JSONArray().apply { vuotAiHistory.forEach { put(it.toJson()) } })
            put("knbLedger", knbLedger)
        }
        val tmp = File(dataDir, "db.json.tmp")
        tmp.writeText(root.toString(2), Charsets.UTF_8)
        if (!tmp.renameTo(dbFile)) {
            dbFile.writeText(root.toString(2), Charsets.UTF_8)
            tmp.delete()
        }
    }

    fun getSettings(): AppSettings = synchronized(lock) { settings }

    fun updateSettings(patch: JSONObject): AppSettings = synchronized(lock) {
        settings = settings.mergePatch(patch)
        saveLocked()
        settings
    }

    fun listProxyGroups(): List<ProxyGroup> = synchronized(lock) { proxyGroups.toList() }

    fun upsertProxyGroup(input: JSONObject): ProxyGroup = synchronized(lock) {
        val rawId = input.optString("id", "").trim()
        val id = rawId.ifBlank { java.util.UUID.randomUUID().toString() }
        val existing = proxyGroups.find { it.id == id }
        val isDirect = id == "direct"
        val schemeHint = input.optString("scheme", "http").trim().ifBlank { "http" }
        val hasRawProxyInput = input.has("proxyUrl") || input.has("rawProxy")
        val parsed = when {
            isDirect -> ParsedProxy("", "", "")
            hasRawProxyInput -> {
                val rawPx = input.optString("proxyUrl", "").ifBlank { input.optString("rawProxy", "") }
                parseProxyInput(rawPx, schemeHint)
            }
            existing != null -> ParsedProxy(existing.proxyUrl, existing.username, existing.password)
            else -> throw IllegalArgumentException("Thiếu địa chỉ proxy")
        }
        val maxOnline = if (input.has("maxOnline")) {
            input.optInt("maxOnline", existing?.maxOnline ?: MAX_ACCOUNTS_PER_IP).coerceIn(1, MAX_ACCOUNTS_PER_IP)
        } else {
            existing?.maxOnline ?: MAX_ACCOUNTS_PER_IP
        }
        val autoPool = if (isDirect) {
            false
        } else if (input.has("autoPool")) {
            input.optBoolean("autoPool", true)
        } else {
            existing?.autoPool ?: true
        }
        val captainAccountId = if (input.has("captainAccountId")) {
            input.optString("captainAccountId", "").trim()
        } else {
            existing?.captainAccountId ?: ""
        }
        val record = ProxyGroup(
            id = id,
            name = if (input.has("name")) input.optString("name", "").trim().ifBlank { existing?.name ?: parsed.proxyUrl.ifBlank { id } }
                else (existing?.name ?: if (isDirect) "IP Gốc (WiFi / 4G)" else parsed.proxyUrl.ifBlank { id }),
            proxyUrl = parsed.proxyUrl,
            username = if (input.has("username")) input.optString("username", "").trim() else parsed.username,
            password = if (input.has("password")) input.optString("password", "") else parsed.password,
            maxOnline = maxOnline,
            autoPool = autoPool,
            captainAccountId = captainAccountId,
            notes = if (input.has("notes")) input.optString("notes", "").trim() else (existing?.notes ?: "")
        )
        val idx = proxyGroups.indexOfFirst { it.id == id }
        if (idx >= 0) proxyGroups[idx] = record else proxyGroups.add(record)
        saveLocked()
        record
    }

    fun deleteProxyGroup(id: String) = synchronized(lock) {
        if (id == "direct") throw IllegalArgumentException("Không thể xóa nhóm IP Gốc (direct)")
        proxyGroups.removeAll { it.id == id }
        for (i in accounts.indices) {
            if (accounts[i].proxyGroupId == id) {
                accounts[i] = accounts[i].copy(proxyGroupId = "direct")
            }
        }
        saveLocked()
    }

    fun importProxyMappingFromPc(payload: JSONObject): JSONObject = synchronized(lock) {
        val pgArr = payload.optJSONArray("proxyGroups")
            ?: throw IllegalArgumentException("File đồng bộ không có danh sách proxyGroups hợp lệ")
        if (pgArr.length() == 0) {
            throw IllegalArgumentException("File đồng bộ không có danh sách proxyGroups hợp lệ")
        }
        val newGroups = mutableListOf<ProxyGroup>()
        for (i in 0 until pgArr.length()) {
            val obj = pgArr.optJSONObject(i) ?: continue
            val pg = ProxyGroup.fromJson(obj)
            newGroups.add(pg)
        }
        if (newGroups.isEmpty()) {
            throw IllegalArgumentException("File đồng bộ không có danh sách proxyGroups hợp lệ")
        }
        if (newGroups.none { it.id == "direct" }) {
            newGroups.add(0, ProxyGroup.defaultDirect())
        }
        proxyGroups.clear()
        proxyGroups.addAll(newGroups)

        val validIds = newGroups.map { it.id }.toSet()
        val nameById = newGroups.associate { it.id to it.name }
        val accMap = payload.optJSONObject("accountProxyMap")
        var updatedAccounts = 0
        val details = JSONArray()
        for (i in accounts.indices) {
            val acc = accounts[i]
            val key = acc.username.trim().lowercase()
            val targetPgId = accMap?.optString(key, "")?.trim() ?: ""
            if (targetPgId.isNotEmpty() && targetPgId in validIds) {
                accounts[i] = acc.copy(proxyGroupId = targetPgId)
                updatedAccounts++
                details.put("${acc.username} → ${nameById[targetPgId] ?: targetPgId}")
            }
        }
        saveLocked()
        JSONObject()
            .put("ok", true)
            .put("proxyGroupCount", newGroups.size)
            .put("updatedAccounts", updatedAccounts)
            .put("details", details)
    }

    fun listAccounts(): List<AccountRecord> = synchronized(lock) { accounts.toList() }

    fun getAccount(id: String): AccountRecord? = synchronized(lock) { accounts.find { it.id == id } }

    private fun didEnableNewDailyActivity(prevAc: AutoConfig, nextAc: AutoConfig): Boolean {
        if ((!prevAc.dt && nextAc.dt) ||
            (!prevAc.pb && nextAc.pb) ||
            (!prevAc.tbk && nextAc.tbk) ||
            (!prevAc.st && nextAc.st) ||
            (!prevAc.lienDau && nextAc.lienDau)
        ) {
            return true
        }
        if (nextAc.knbMua > prevAc.knbMua) return true
        val fold = { s: String ->
            java.text.Normalizer.normalize(s, java.text.Normalizer.Form.NFD)
                .replace(Regex("[\\u0300-\\u036f]"), "")
                .replace('đ', 'd').replace('Đ', 'D')
                .lowercase()
        }
        val prevSet = prevAc.doiNguyenLieu.map { fold(it) }.filter { it.isNotEmpty() }.toSet()
        return nextAc.doiNguyenLieu.any { s ->
            val k = fold(s)
            k.isNotEmpty() && !prevSet.contains(k)
        }
    }

    fun upsertAccount(input: JSONObject): AccountRecord = synchronized(lock) {
        val reqId = input.optString("id", "").trim()
        val existingIdx = if (reqId.isNotEmpty()) accounts.indexOfFirst { it.id == reqId } else -1
        val existing = if (existingIdx >= 0) accounts[existingIdx] else null

        val patched = JSONObject(input.toString())
        if (existing != null) {
            val pw = patched.optString("password", "")
            if (pw.isEmpty() || pw == "••••••") {
                patched.put("password", existing.password)
            }
        }
        var acc = AccountRecord.fromJson(patched, existing)
        if (acc.username.isBlank()) throw IllegalArgumentException("Tên tài khoản không được để trống")
        val acPatch = patched.optJSONObject("autoConfig")
        if (acPatch != null && acPatch.has("theGiaoDich")) {
            val nextPending = when {
                acPatch.optBoolean("_fromInGameSync", false) -> false
                existing != null && existing.autoConfig.theGiaoDich != acc.autoConfig.theGiaoDich -> true
                existing == null && acc.autoConfig.theGiaoDich -> true
                else -> acc.autoConfig.theGiaoDichPendingPush
            }
            if (nextPending != acc.autoConfig.theGiaoDichPendingPush) {
                acc = acc.copy(autoConfig = acc.autoConfig.copy(theGiaoDichPendingPush = nextPending))
            }
        }

        if (existingIdx >= 0) {
            if (existing != null && existing.dailyProgress.farmDoneDate.isNotEmpty() && didEnableNewDailyActivity(existing.autoConfig, acc.autoConfig)) {
                acc = acc.copy(dailyProgress = acc.dailyProgress.copy(farmDoneDate = ""))
            }
            accounts[existingIdx] = acc
        } else {
            if (accounts.any { it.username.equals(acc.username, ignoreCase = true) }) {
                throw IllegalArgumentException("Tài khoản \"${acc.username}\" đã tồn tại")
            }
            accounts.add(acc)
        }
        saveLocked()
        acc
    }

    fun updateAccountSect(accountId: String, sectShort: String = "", sectName: String = "", mainSkill: String = ""): Boolean = synchronized(lock) {
        val idx = accounts.indexOfFirst { it.id == accountId }
        if (idx < 0) return@synchronized false
        val cur = accounts[idx]
        val (nextShort, nextSect, nextSkill) = normalizeSectInfo(sectShort, sectName, mainSkill)
        if (nextShort.isEmpty() && nextSect.isEmpty() && nextSkill.isEmpty()) return@synchronized false
        val updated = cur.copy(
            sectShort = if (nextShort.isNotEmpty()) nextShort else cur.sectShort,
            sectName = if (nextSect.isNotEmpty()) nextSect else cur.sectName,
            mainSkill = if (nextSkill.isNotEmpty()) nextSkill else cur.mainSkill
        )
        if (updated == cur) return@synchronized false
        accounts[idx] = updated
        saveLocked()
        true
    }

    data class BulkImportResult(
        val added: List<AccountRecord>,
        val skipped: List<String>,
        val updated: List<AccountRecord> = emptyList()
    )

    fun exportAccountsText(): String = synchronized(lock) {
        val sb = StringBuilder()
        sb.appendLine("# Clone PC / Android DSTK - File luu danh sach tai khoan")
        sb.appendLine("# Dinh dang: username|password|role(MAIN/CLONE)|proxyGroupId|charName|keepRunning(1/0)")
        for (acc in accounts) {
            sb.append(acc.username).append('|')
                .append(acc.password).append('|')
                .append(acc.role).append('|')
                .append(acc.proxyGroupId.ifBlank { "direct" }).append('|')
                .append(acc.charName).append('|')
                .append(if (acc.keepRunningAfterDaily) "1" else "0")
                .append('\n')
        }
        sb.toString()
    }

    fun bulkImportAccounts(
        text: String,
        defaultRole: String = "CLONE",
        defaultProxyGroupId: String = "direct",
        defaultMainAccountId: String = "",
        updateExisting: Boolean = false
    ): BulkImportResult = synchronized(lock) {
        val parsedRows = parseBulkAccountRows(text, defaultRole, defaultProxyGroupId, defaultMainAccountId)
        val added = ArrayList<AccountRecord>()
        val updated = ArrayList<AccountRecord>()
        val skipped = ArrayList<String>()
        for (row in parsedRows) {
            val acc = row.account
            val validProxy = if (proxyGroups.any { it.id == acc.proxyGroupId }) acc.proxyGroupId else "direct"
            val idx = accounts.indexOfFirst { it.username.equals(acc.username, ignoreCase = true) }
            if (idx >= 0) {
                if (!updateExisting) {
                    skipped.add(acc.username)
                    continue
                }
                val existing = accounts[idx]
                val nextAcc = existing.copy(
                    password = if (acc.password.isNotEmpty() && acc.password != "••••••") acc.password else existing.password,
                    role = acc.role,
                    proxyGroupId = validProxy,
                    charName = acc.charName.ifEmpty { existing.charName },
                    keepRunningAfterDaily = if (row.hasKeepRunningFlag) acc.keepRunningAfterDaily else existing.keepRunningAfterDaily
                )
                accounts[idx] = nextAcc
                updated.add(nextAcc)
                continue
            }
            val fixed = if (validProxy != acc.proxyGroupId) acc.copy(proxyGroupId = validProxy) else acc
            accounts.add(fixed)
            added.add(fixed)
        }
        if (added.isNotEmpty() || updated.isNotEmpty()) saveLocked()
        BulkImportResult(added = added, skipped = skipped, updated = updated)
    }

    fun deleteAccount(id: String) = synchronized(lock) {
        accounts.removeAll { it.id == id }
        for (i in proxyGroups.indices) {
            if (proxyGroups[i].captainAccountId == id) {
                proxyGroups[i] = proxyGroups[i].copy(captainAccountId = "")
            }
        }
        val snap = sessionFile(id)
        if (snap.exists()) snap.delete()
        saveLocked()
    }

    fun reorderAccounts(
        orderedIds: List<String>? = null,
        accountId: String = "",
        direction: String = "",
        targetIndex: Int? = null,
        sortBy: String = ""
    ): List<AccountRecord> = synchronized(lock) {
        if (accounts.size <= 1) return@synchronized accounts.toList()
        val prevIds = accounts.map { it.id }
        var next: MutableList<AccountRecord> = accounts.toMutableList()

        if (!orderedIds.isNullOrEmpty()) {
            val byId = accounts.associateBy { it.id }
            val seen = HashSet<String>()
            val reordered = ArrayList<AccountRecord>(accounts.size)
            for (rawId in orderedIds) {
                val id = rawId.trim()
                if (id.isNotEmpty() && !seen.contains(id) && byId.containsKey(id)) {
                    seen.add(id)
                    reordered.add(byId[id]!!)
                }
            }
            for (acc in accounts) {
                if (!seen.contains(acc.id)) reordered.add(acc)
            }
            next = reordered
        } else if (sortBy.isNotBlank()) {
            val key = sortBy.trim().lowercase()
            next = accounts.withIndex().sortedWith { a, b ->
                when (key) {
                    "role_keep" -> {
                        val rA = when {
                            a.value.role == "MAIN" -> 0
                            a.value.keepRunningAfterDaily -> 1
                            else -> 2
                        }
                        val rB = when {
                            b.value.role == "MAIN" -> 0
                            b.value.keepRunningAfterDaily -> 1
                            else -> 2
                        }
                        if (rA != rB) rA - rB else a.index - b.index
                    }
                    "username" -> {
                        val uDiff = a.value.username.lowercase().compareTo(b.value.username.lowercase())
                        if (uDiff != 0) uDiff else a.index - b.index
                    }
                    "proxy" -> {
                        val pa = a.value.proxyGroupId.ifBlank { "direct" }
                        val pb = b.value.proxyGroupId.ifBlank { "direct" }
                        val rA = if (pa == "direct") 0 else 1
                        val rB = if (pb == "direct") 0 else 1
                        when {
                            rA != rB -> rA - rB
                            pa != pb -> pa.compareTo(pb)
                            else -> a.index - b.index
                        }
                    }
                    else -> a.index - b.index
                }
            }.map { it.value }.toMutableList()
        } else if (accountId.isNotBlank()) {
            val idx = accounts.indexOfFirst { it.id == accountId }
            if (idx >= 0) {
                val toIdx = if (targetIndex != null) {
                    targetIndex.coerceIn(0, accounts.size - 1)
                } else {
                    when (direction.trim().lowercase()) {
                        "up" -> (idx - 1).coerceAtLeast(0)
                        "down" -> (idx + 1).coerceAtMost(accounts.size - 1)
                        "top" -> 0
                        "bottom" -> accounts.size - 1
                        else -> idx
                    }
                }
                if (toIdx != idx) {
                    val moved = next.removeAt(idx)
                    next.add(toIdx, moved)
                }
            }
        }

        val changed = next.size == prevIds.size && next.indices.any { next[it].id != prevIds[it] }
        if (changed) {
            accounts.clear()
            accounts.addAll(next)
            saveLocked()
        }
        accounts.toList()
    }

    fun applyPreset(
        autoPatch: JSONObject?,
        transferPatch: JSONObject? = null,
        accountIds: List<String>? = null,
        scope: String = "CLONE"
    ): Int = synchronized(lock) {
        val applyAll = scope.equals("ALL", ignoreCase = true)
        var count = 0
        for (i in accounts.indices) {
            val acc = accounts[i]
            val match = when {
                applyAll -> true
                !accountIds.isNullOrEmpty() -> accountIds.contains(acc.id)
                else -> acc.role == "CLONE"
            }
            if (!match) continue
            val nextAuto = if (autoPatch != null) acc.autoConfig.mergePatch(autoPatch) else acc.autoConfig
            val nextTr = if (transferPatch != null && (!applyAll || acc.role == "CLONE")) {
                acc.transferConfig.mergePatch(transferPatch)
            } else acc.transferConfig
            val nextDp = if (acc.dailyProgress.farmDoneDate.isNotEmpty() && didEnableNewDailyActivity(acc.autoConfig, nextAuto)) {
                acc.dailyProgress.copy(farmDoneDate = "")
            } else acc.dailyProgress
            accounts[i] = acc.copy(autoConfig = nextAuto, transferConfig = nextTr, dailyProgress = nextDp)
            count++
        }
        if (count > 0) saveLocked()
        count
    }

    fun applyAutoToAllAccounts(autoPatch: JSONObject): Int =
        applyPreset(autoPatch = autoPatch, transferPatch = null, scope = "ALL")

    fun syncInGameAutoTgd(accId: String, enabled: Boolean, clearPendingPush: Boolean = false): Boolean = synchronized(lock) {
        val idx = accounts.indexOfFirst { it.id == accId }
        if (idx < 0) return@synchronized false
        val acc = accounts[idx]
        val curTgd = acc.autoConfig.theGiaoDich
        val curPending = acc.autoConfig.theGiaoDichPendingPush
        val nextPending = if (clearPendingPush) false else curPending
        val changed = (curTgd != enabled) || (curPending != nextPending)
        if (changed) {
            accounts[idx] = acc.copy(
                autoConfig = acc.autoConfig.copy(
                    theGiaoDich = enabled,
                    theGiaoDichPendingPush = nextPending
                )
            )
            saveLocked()
        }
        changed
    }

    fun applyTransferCategoriesToAll(categories: List<String> = TransferConfig.DEFAULT_CATEGORIES): Int = synchronized(lock) {
        val clean = categories.map { it.trim() }.filter { it.isNotEmpty() }
        var count = 0
        for (i in accounts.indices) {
            val acc = accounts[i]
            accounts[i] = acc.copy(transferConfig = acc.transferConfig.copy(categories = clean))
            count++
        }
        if (count > 0) saveLocked()
        count
    }

    private fun currentVnDate(): String {
        val cal = java.util.Calendar.getInstance(java.util.TimeZone.getTimeZone("GMT+7"))
        val y = cal.get(java.util.Calendar.YEAR)
        val m = cal.get(java.util.Calendar.MONTH) + 1
        val d = cal.get(java.util.Calendar.DAY_OF_MONTH)
        return "$y-$m-$d"
    }

    fun recordTransferStats(accId: String, gold: Long = 0L, knb: Long = 0L, items: Int = 0, vnDate: String = "") = synchronized(lock) {
        val idx = accounts.indexOfFirst { it.id == accId }
        if (idx < 0) return@synchronized
        val acc = accounts[idx]
        val st = acc.stats
        val d = vnDate.ifBlank { currentVnDate() }
        val knbAdd = knb.coerceAtLeast(0L)
        val itemsAdd = items.coerceAtLeast(0)
        val sameDay = st.dailyDate == d
        accounts[idx] = acc.copy(
            stats = st.copy(
                totalGoldSent = st.totalGoldSent + gold.coerceAtLeast(0L),
                totalKnbSent = st.totalKnbSent + knbAdd,
                totalItemsSent = st.totalItemsSent + itemsAdd,
                totalTransfers = st.totalTransfers + 1,
                lastTransferAt = Instant.now().toString(),
                dailyDate = d,
                knbSentToday = (if (sameDay) st.knbSentToday else 0L) + knbAdd,
                itemsSentToday = (if (sameDay) st.itemsSentToday else 0) + itemsAdd,
                transfersToday = (if (sameDay) st.transfersToday else 0) + 1
            )
        )
        saveLocked()
    }

    fun resetAllTransferStats(): Int = synchronized(lock) {
        for (i in accounts.indices) {
            accounts[i] = accounts[i].copy(stats = AccountStats())
        }
        saveLocked()
        accounts.size
    }

    fun markAccountFarmDone(accId: String, vnDate: String): Boolean = synchronized(lock) {
        val idx = accounts.indexOfFirst { it.id == accId }
        if (idx < 0) return@synchronized false
        val acc = accounts[idx]
        if (acc.dailyProgress.farmDoneDate == vnDate) return@synchronized true
        accounts[idx] = acc.copy(dailyProgress = acc.dailyProgress.copy(farmDoneDate = vnDate))
        saveLocked()
        true
    }

    fun clearAccountFarmDone(accId: String): Boolean = synchronized(lock) {
        val idx = accounts.indexOfFirst { it.id == accId }
        if (idx < 0) return@synchronized false
        val acc = accounts[idx]
        if (acc.dailyProgress.farmDoneDate.isEmpty()) return@synchronized false
        accounts[idx] = acc.copy(dailyProgress = acc.dailyProgress.copy(farmDoneDate = ""))
        saveLocked()
        true
    }

    fun markAccountTowerDone(accId: String, vnDate: String): Boolean = synchronized(lock) {
        val idx = accounts.indexOfFirst { it.id == accId }
        if (idx < 0) return@synchronized false
        val acc = accounts[idx]
        var cur = acc.dailyProgress
        var changed = false
        if (cur.towerDoneDate != vnDate) {
            cur = cur.copy(towerDoneDate = vnDate)
            changed = true
        }
        if (acc.autoConfig.thapNeDon && cur.farmDoneDate != vnDate) {
            cur = cur.copy(farmDoneDate = vnDate)
            changed = true
        }
        if (changed) {
            accounts[idx] = acc.copy(dailyProgress = cur)
            saveLocked()
        }
        true
    }

    fun clearAccountTowerDone(accId: String, floorToday: Int? = null, absFloor: Int? = null): Boolean = synchronized(lock) {
        val idx = accounts.indexOfFirst { it.id == accId }
        if (idx < 0) return@synchronized false
        val acc = accounts[idx]
        var cur = acc.dailyProgress
        var changed = false
        if (cur.towerDoneDate.isNotEmpty()) {
            cur = cur.copy(towerDoneDate = "")
            changed = true
        }
        if (cur.towerServerCappedDate.isNotEmpty() || cur.towerServerCapCount != 0) {
            cur = cur.copy(towerServerCappedDate = "", towerServerCapCount = 0)
            changed = true
        }
        if (acc.autoConfig.thapNeDon && cur.farmDoneDate.isNotEmpty()) {
            cur = cur.copy(farmDoneDate = "")
            changed = true
        }
        if (floorToday != null && floorToday >= 0) {
            val nextFloor = floorToday
            if (cur.towerFloorToday != nextFloor) {
                cur = cur.copy(towerFloorToday = nextFloor)
                changed = true
            }
        }
        if (absFloor != null && absFloor > 0 && cur.towerAbsFloor != absFloor) {
            cur = cur.copy(towerAbsFloor = absFloor)
            changed = true
        }
        if (changed) {
            accounts[idx] = acc.copy(dailyProgress = cur)
            saveLocked()
        }
        changed
    }

    fun markAccountUyThac(accId: String, ts: Long = System.currentTimeMillis()): Boolean = synchronized(lock) {
        val idx = accounts.indexOfFirst { it.id == accId }
        if (idx < 0) return@synchronized false
        val acc = accounts[idx]
        accounts[idx] = acc.copy(dailyProgress = acc.dailyProgress.copy(lastUyThacAt = ts.coerceAtLeast(0L)))
        saveLocked()
        true
    }

    fun updateAccountTowerMetrics(
        accId: String,
        speedFpm: Double? = null,
        speedDate: String = "",
        floorToday: Int? = null,
        absFloor: Int? = null,
        startFloorToday: Int? = null,
        floorDate: String = "",
        serverCappedDate: String = "",
        serverCapCount: Int? = null,
        nowMs: Long = System.currentTimeMillis()
    ): Boolean = synchronized(lock) {
        val idx = accounts.indexOfFirst { it.id == accId }
        if (idx < 0) return@synchronized false
        val acc = accounts[idx]
        var cur = acc.dailyProgress
        var changed = false
        if (speedFpm != null && speedFpm.isFinite() && speedFpm >= 0.0) {
            val clean = (kotlin.math.round(speedFpm * 100.0) / 100.0).coerceAtMost(120.0)
            val prev = cur.towerSpeedFpm.coerceAtLeast(0.0)
            if (clean > 0.0) {
                if (cur.towerFirstMeasureAt <= 0L) {
                    cur = cur.copy(towerFirstMeasureAt = nowMs)
                    changed = true
                }
                cur = cur.copy(towerSpeedSamples = cur.towerSpeedSamples + 1)
                changed = true
                val smoothed = if (prev > 0.0) {
                    kotlin.math.round((0.65 * prev + 0.35 * clean) * 100.0) / 100.0
                } else {
                    clean
                }
                if (cur.towerSpeedFpm != smoothed) {
                    cur = cur.copy(towerSpeedFpm = smoothed)
                    changed = true
                }
            }
            if (speedDate.isNotEmpty() && cur.towerSpeedDate != speedDate) {
                cur = cur.copy(towerSpeedDate = speedDate)
                changed = true
            }
        }
        if (floorToday != null && floorToday >= 0) {
            val nextFloor = floorToday
            if (nextFloor != cur.towerFloorToday) {
                cur = cur.copy(towerFloorToday = nextFloor)
                changed = true
            }
        }
        if (floorDate.isNotEmpty() && cur.towerFloorDate != floorDate) {
            cur = cur.copy(towerFloorDate = floorDate)
            changed = true
        }
        if (startFloorToday != null && startFloorToday >= 0 && cur.towerStartFloorToday != startFloorToday) {
            cur = cur.copy(towerStartFloorToday = startFloorToday)
            changed = true
        }
        if (absFloor != null && absFloor > 0) {
            if (absFloor != cur.towerAbsFloor) {
                cur = cur.copy(towerAbsFloor = absFloor)
                changed = true
            }
        }
        if (serverCappedDate.isNotBlank() && cur.towerServerCappedDate != serverCappedDate) {
            cur = cur.copy(towerServerCappedDate = serverCappedDate)
            changed = true
        }
        if (serverCapCount != null && serverCapCount > 0 && cur.towerServerCapCount != serverCapCount) {
            cur = cur.copy(towerServerCapCount = serverCapCount)
            changed = true
        }
        if (changed) {
            accounts[idx] = acc.copy(dailyProgress = cur)
            saveLocked()
        }
        changed
    }

    fun markAccountBossSlotDone(accId: String, slotId: String, vnDate: String): Boolean = synchronized(lock) {
        val idx = accounts.indexOfFirst { it.id == accId }
        if (idx < 0 || slotId.isBlank()) return@synchronized false
        val normSlot = normalizeSlotId(slotId)
        val acc = accounts[idx]
        val cur = acc.dailyProgress
        val baseSlots = if (cur.bossHkKillsDate == vnDate) cur.bossHkSlotsDone else emptyList()
        if (baseSlots.contains(normSlot)) return@synchronized true
        val updatedSlots = baseSlots + normSlot
        val cleanedMisses = cur.bossHkMissReasons.toMutableMap().apply { remove(normSlot) }
        accounts[idx] = acc.copy(
            dailyProgress = cur.copy(
                bossHkSlotsDone = updatedSlots,
                bossHkKillsDate = vnDate,
                bossHkKillsToday = updatedSlots.size,
                bossHkMissReasons = cleanedMisses
            )
        )
        saveLocked()
        true
    }

    fun recordAccountLbstBossKill(accId: String, vnDate: String, killsCount: Int): Boolean = synchronized(lock) {
        val idx = accounts.indexOfFirst { it.id == accId }
        if (idx < 0 || killsCount <= 0) return@synchronized false
        val acc = accounts[idx]
        val cur = acc.dailyProgress
        val prevCount = if (cur.lbstBossHkDate == vnDate) cur.lbstBossHkKillsToday else 0
        val nextCount = maxOf(prevCount, killsCount)
        if (cur.lbstBossHkDate == vnDate && prevCount == nextCount) return@synchronized false
        accounts[idx] = acc.copy(
            dailyProgress = cur.copy(
                lbstBossHkDate = vnDate,
                lbstBossHkKillsToday = nextCount
            )
        )
        saveLocked()
        true
    }

    fun markAccountBossSlotMissed(accId: String, slotId: String, vnDate: String, reason: String): Boolean = synchronized(lock) {
        val idx = accounts.indexOfFirst { it.id == accId }
        if (idx < 0 || slotId.isBlank() || reason.isBlank()) return@synchronized false
        val normSlot = normalizeSlotId(slotId)
        val acc = accounts[idx]
        val cur = acc.dailyProgress
        if (cur.bossHkKillsDate == vnDate && cur.bossHkSlotsDone.any { normalizeSlotId(it) == normSlot }) {
            return@synchronized false
        }
        val nextMisses = LinkedHashMap<String, String>()
        for ((k, v) in cur.bossHkMissReasons) {
            if (k.startsWith("${vnDate}_")) nextMisses[k] = v
        }
        if (nextMisses[normSlot] == reason) return@synchronized false
        nextMisses[normSlot] = reason
        accounts[idx] = acc.copy(dailyProgress = cur.copy(bossHkMissReasons = nextMisses))
        saveLocked()
        true
    }

    fun recordAccountBossDuration(accId: String, durSec: Int): Boolean = synchronized(lock) {
        val idx = accounts.indexOfFirst { it.id == accId }
        if (idx < 0 || durSec <= 0) return@synchronized false
        val clean = durSec.coerceIn(1, 1800)
        val acc = accounts[idx]
        val cur = acc.dailyProgress
        val nextAvg = if (cur.bossAvgSec > 0) kotlin.math.round(0.6 * cur.bossAvgSec + 0.4 * clean).toInt() else clean
        accounts[idx] = acc.copy(
            dailyProgress = cur.copy(
                bossLastSec = clean,
                bossSamples = cur.bossSamples + 1,
                bossAvgSec = nextAvg
            )
        )
        saveLocked()
        true
    }

    fun addAccountRunSeconds(accId: String, deltaSec: Long, vnDate: String = "", persist: Boolean = true): Boolean = synchronized(lock) {
        val idx = accounts.indexOfFirst { it.id == accId }
        if (idx < 0 || deltaSec <= 0L) return@synchronized false
        val acc = accounts[idx]
        val d = vnDate.ifBlank { currentVnDate() }
        val st = acc.stats
        val prevToday = if (st.runDate == d) st.runSecondsToday else 0L
        accounts[idx] = acc.copy(
            stats = st.copy(
                runDate = d,
                runSecondsToday = prevToday + deltaSec,
                totalRunSeconds = st.totalRunSeconds + deltaSec
            )
        )
        if (persist) saveLocked()
        true
    }

    fun updateAccountSmartTgd(
        accId: String,
        tgdUntilMs: Long? = null,
        smartTgdState: String? = null,
        smartTgdNote: String? = null,
        deferredUntilMs: Long? = null
    ): Boolean = synchronized(lock) {
        val idx = accounts.indexOfFirst { it.id == accId }
        if (idx < 0) return@synchronized false
        val acc = accounts[idx]
        var cur = acc.dailyProgress
        var changed = false
        if (tgdUntilMs != null && tgdUntilMs >= 0L && cur.tgdUntilMs != tgdUntilMs) {
            cur = cur.copy(tgdUntilMs = tgdUntilMs)
            changed = true
        }
        if (smartTgdState != null && cur.tgdSmartState != smartTgdState.trim()) {
            cur = cur.copy(tgdSmartState = smartTgdState.trim())
            changed = true
        }
        if (smartTgdNote != null && cur.tgdSmartNote != smartTgdNote.trim()) {
            cur = cur.copy(tgdSmartNote = smartTgdNote.trim())
            changed = true
        }
        if (deferredUntilMs != null && deferredUntilMs >= 0L && cur.tgdDeferredUntilMs != deferredUntilMs) {
            cur = cur.copy(tgdDeferredUntilMs = deferredUntilMs)
            changed = true
        }
        if (changed) {
            accounts[idx] = acc.copy(dailyProgress = cur)
            saveLocked()
        }
        changed
    }

    fun addRareLootEntry(
        accountId: String,
        username: String,
        charName: String,
        kind: String,
        itemName: String,
        source: String = "",
        vnDate: String = "",
        at: Long = System.currentTimeMillis()
    ): Boolean = synchronized(lock) {
        val cleanName = itemName.trim()
        val cleanKind = kind.trim()
        if (cleanName.isEmpty()) return@synchronized false
        if (cleanKind == "Trang Bị Hoàng Kim") return@synchronized false
        val cleanSrc = source.trim()
        val dupIdx = rareLootHistory.indexOfFirst {
            it.accountId == accountId &&
                it.itemName.equals(cleanName, ignoreCase = true) &&
                kotlin.math.abs(at - it.at) <= 15_000L
        }
        if (dupIdx >= 0) {
            if (cleanSrc.isNotEmpty() && rareLootHistory[dupIdx].source.isEmpty()) {
                rareLootHistory[dupIdx] = rareLootHistory[dupIdx].copy(source = cleanSrc)
                saveLocked()
            }
            return@synchronized false
        }
        rareLootHistory.add(
            0,
            RareLootEntry(
                at = at,
                vnDate = vnDate.ifBlank { currentVnDate() },
                accountId = accountId,
                username = username,
                charName = charName,
                kind = cleanKind,
                itemName = cleanName,
                source = cleanSrc
            )
        )
        while (rareLootHistory.size > 120) rareLootHistory.removeAt(rareLootHistory.lastIndex)
        saveLocked()
        true
    }

    fun listRareLootHistory(): List<RareLootEntry> = synchronized(lock) {
        rareLootHistory.filter { it.kind != "Trang Bị Hoàng Kim" }
    }

    fun rolloverDailyStatsIfNeeded(vnDate: String = ""): Boolean = synchronized(lock) {
        val d = vnDate.ifBlank { currentVnDate() }.trim()
        if (d.isEmpty() || lastStatsVnDate == d) return@synchronized false
        lastStatsVnDate = d
        knbLedger = JSONObject().put("vnDate", d).put("byAccount", JSONObject())
        for (i in accounts.indices) {
            val acc = accounts[i]
            accounts[i] = acc.copy(
                stats = acc.stats.copy(
                    dailyDate = d,
                    knbSentToday = 0L,
                    itemsSentToday = 0,
                    transfersToday = 0,
                    runDate = d,
                    runSecondsToday = 0L
                ),
                dailyProgress = acc.dailyProgress.copy(
                    farmDoneDate = "",
                    towerDoneDate = "",
                    towerFloorToday = 0,
                    towerFloorDate = d,
                    towerStartFloorToday = if (acc.dailyProgress.towerAbsFloor > 0) acc.dailyProgress.towerAbsFloor else -1,
                    towerServerCappedDate = "",
                    towerServerCapCount = 0,
                    bossHkSlotsDone = emptyList(),
                    bossHkKillsDate = d,
                    bossHkKillsToday = 0,
                    lbstBossHkDate = d,
                    lbstBossHkKillsToday = 0,
                    bossHkMissReasons = emptyMap()
                )
            )
        }
        saveLocked()
        true
    }

    fun clearRareLootHistory(): Int = synchronized(lock) {
        val n = rareLootHistory.size
        rareLootHistory.clear()
        if (n > 0) saveLocked()
        n
    }

    fun addVuotAiHistory(entry: VuotAiHistoryEntry): VuotAiHistoryEntry = synchronized(lock) {
        val clean = entry.copy(
            vnDate = entry.vnDate.ifBlank { currentVnDate() },
            stageReached = entry.stageReached.coerceIn(0, 29),
            cleared29 = entry.cleared29 || entry.stageReached >= 29
        )
        vuotAiHistory.add(0, clean)
        while (vuotAiHistory.size > 30) vuotAiHistory.removeAt(vuotAiHistory.lastIndex)
        saveLocked()
        clean
    }

    fun listVuotAiHistory(): List<VuotAiHistoryEntry> = synchronized(lock) {
        vuotAiHistory.take(30)
    }

    private fun ensureKnbLedgerLocked(vnDate: String): JSONObject {
        val d = vnDate.ifBlank { lastStatsVnDate.ifBlank { currentVnDate() } }.trim()
        if (knbLedger.optString("vnDate", "") != d || knbLedger.optJSONObject("byAccount") == null) {
            knbLedger = JSONObject().put("vnDate", d).put("byAccount", JSONObject())
        }
        return knbLedger
    }

    fun recordKnbLedger(accId: String, vnDate: String = "", patch: JSONObject) = synchronized(lock) {
        val id = accId.trim()
        if (id.isEmpty()) return@synchronized
        val ldg = ensureKnbLedgerLocked(vnDate)
        val byAcc = ldg.optJSONObject("byAccount") ?: JSONObject().also { ldg.put("byAccount", it) }
        val cur = byAcc.optJSONObject(id) ?: JSONObject().apply {
            put("ktcBought", 0)
            put("goldSetKim", 0)
            put("goldSetCount", 0)
            put("wbDamage", 0L)
            put("wbHit1mSlots", JSONArray())
            put("wbKimEst", 0)
            put("vaPaidSpent", 0)
            put("vaChestsOpened", 0)
            put("vaFunneledVac", 0)
            put("vaFunneledTtch", 0)
            put("mailSentKnb", 0L)
        }
        var dirty = false
        if (patch.has("ktcBought")) {
            val v = patch.optInt("ktcBought", 0)
            if (v > cur.optInt("ktcBought", 0)) { cur.put("ktcBought", v); dirty = true }
        }
        if (patch.has("goldSetKim")) {
            val v = patch.optInt("goldSetKim", 0)
            if (v > 0) { cur.put("goldSetKim", cur.optInt("goldSetKim", 0) + v); dirty = true }
        }
        if (patch.has("goldSetCount")) {
            val v = patch.optInt("goldSetCount", 0)
            if (v > 0) { cur.put("goldSetCount", cur.optInt("goldSetCount", 0) + v); dirty = true }
        }
        if (patch.has("wbDamage")) {
            val v = patch.optLong("wbDamage", 0L)
            if (v > cur.optLong("wbDamage", 0L)) { cur.put("wbDamage", v); dirty = true }
        }
        val slotKey = patch.optString("wbHit1mSlot", "").trim()
        if (slotKey.isNotEmpty()) {
            val arr = cur.optJSONArray("wbHit1mSlots") ?: JSONArray().also { cur.put("wbHit1mSlots", it) }
            var found = false
            for (i in 0 until arr.length()) if (arr.optString(i) == slotKey) found = true
            if (!found) {
                arr.put(slotKey)
                cur.put("wbKimEst", cur.optInt("wbKimEst", 0) + 50)
                dirty = true
            }
        }
        for (k in listOf("vaPaidSpent", "vaChestsOpened", "vaFunneledVac", "vaFunneledTtch")) {
            val v = patch.optInt(k, 0)
            if (v > 0) { cur.put(k, cur.optInt(k, 0) + v); dirty = true }
        }
        val mailKnb = patch.optLong("mailSentKnb", 0L)
        if (mailKnb > 0L) { cur.put("mailSentKnb", cur.optLong("mailSentKnb", 0L) + mailKnb); dirty = true }
        if (dirty) {
            byAcc.put(id, cur)
            saveLocked()
        }
    }

    fun getKnbLedgerJson(vnDate: String = ""): JSONObject = synchronized(lock) {
        val ldg = ensureKnbLedgerLocked(vnDate)
        val byAcc = ldg.optJSONObject("byAccount") ?: JSONObject()
        var ktc = 0; var gsKim = 0; var gsCnt = 0; var wbKim = 0; var wbCnt = 0
        var vaPaid = 0; var vaOpened = 0; var fVac = 0; var fTtch = 0; var mailKnb = 0L
        val outByAcc = JSONObject()
        val keys = byAcc.keys()
        while (keys.hasNext()) {
            val id = keys.next()
            val rec = byAcc.optJSONObject(id) ?: continue
            val copy = JSONObject(rec.toString())
            outByAcc.put(id, copy)
            ktc += copy.optInt("ktcBought", 0)
            gsKim += copy.optInt("goldSetKim", 0)
            gsCnt += copy.optInt("goldSetCount", 0)
            wbKim += copy.optInt("wbKimEst", 0)
            wbCnt += (copy.optJSONArray("wbHit1mSlots")?.length() ?: 0)
            vaPaid += copy.optInt("vaPaidSpent", 0)
            vaOpened += copy.optInt("vaChestsOpened", 0)
            fVac += copy.optInt("vaFunneledVac", 0)
            fTtch += copy.optInt("vaFunneledTtch", 0)
            mailKnb += copy.optLong("mailSentKnb", 0L)
        }
        val totals = JSONObject().apply {
            put("ktcBought", ktc)
            put("goldSetKim", gsKim)
            put("goldSetCount", gsCnt)
            put("wbKimEst", wbKim)
            put("wbHit1mCount", wbCnt)
            put("vaPaidSpent", vaPaid)
            put("vaChestsOpened", vaOpened)
            put("vaFunneledVac", fVac)
            put("vaFunneledTtch", fTtch)
            put("mailSentKnb", mailKnb)
            put("netKnbEst", ktc + gsKim + wbKim - vaPaid - vaOpened * 25)
        }
        JSONObject()
            .put("vnDate", ldg.optString("vnDate", currentVnDate()))
            .put("byAccount", outByAcc)
            .put("totals", totals)
    }

    fun resetDailyProgress(accId: String? = null): Int = synchronized(lock) {
        var count = 0
        for (i in accounts.indices) {
            if (accId != null && accounts[i].id != accId) continue
            val prev = accounts[i].dailyProgress
            accounts[i] = accounts[i].copy(
                dailyProgress = DailyProgress(
                    towerSpeedFpm = prev.towerSpeedFpm.coerceAtLeast(0.0),
                    towerSpeedDate = prev.towerSpeedDate,
                    towerFirstMeasureAt = prev.towerFirstMeasureAt.coerceAtLeast(0L),
                    towerSpeedSamples = prev.towerSpeedSamples.coerceAtLeast(0),
                    towerStartFloorToday = if (prev.towerAbsFloor > 0) prev.towerAbsFloor else -1,
                    towerAbsFloor = prev.towerAbsFloor.coerceAtLeast(0),
                    lastUyThacAt = prev.lastUyThacAt.coerceAtLeast(0L),
                    bossAvgSec = prev.bossAvgSec.coerceAtLeast(0),
                    bossLastSec = prev.bossLastSec.coerceAtLeast(0),
                    bossSamples = prev.bossSamples.coerceAtLeast(0),
                    tgdUntilMs = prev.tgdUntilMs.coerceAtLeast(0L)
                )
            )
            count++
        }
        if (count > 0) saveLocked()
        count
    }

    private fun sessionFile(accId: String): File {
        val safe = accId.replace(Regex("[^a-zA-Z0-9_-]"), "_")
        return File(sessionsDir, "$safe.json")
    }

    private fun stripVolatileSessionKeys(src: JSONObject): JSONObject {
        val clean = JSONObject(src.toString())
        clean.remove("h5_ipdu")
        val stale = mutableListOf<String>()
        val it = clean.keys()
        while (it.hasNext()) {
            val k = it.next()
            if (k.startsWith("vltk_reward_pending:")) stale.add(k)
        }
        stale.forEach { clean.remove(it) }
        return clean
    }

    fun loadSessionSnapshot(accId: String): JSONObject? = synchronized(lock) {
        val f = sessionFile(accId)
        if (!f.exists()) return@synchronized null
        try {
            stripVolatileSessionKeys(JSONObject(f.readText(Charsets.UTF_8)))
        } catch (_: Exception) {
            null
        }
    }

    fun getSessionSnapshotPath(accId: String): String = synchronized(lock) {
        ensureDirs()
        sessionFile(accId).absolutePath
    }

    fun prepareCleanSessionSnapshotFile(accId: String): String = synchronized(lock) {
        ensureDirs()
        val f = sessionFile(accId)
        if (f.exists()) {
            try {
                val rawObj = JSONObject(f.readText(Charsets.UTF_8))
                var changed = rawObj.has("h5_ipdu")
                if (!changed) {
                    val it = rawObj.keys()
                    while (it.hasNext()) {
                        if (it.next().startsWith("vltk_reward_pending:")) {
                            changed = true
                            break
                        }
                    }
                }
                if (changed) {
                    val clean = stripVolatileSessionKeys(rawObj)
                    val tmp = File(f.parentFile, "${f.name}.tmp")
                    tmp.writeText(clean.toString(), Charsets.UTF_8)
                    if (!tmp.renameTo(f)) {
                        f.writeText(clean.toString(), Charsets.UTF_8)
                        tmp.delete()
                    }
                }
            } catch (_: Exception) {}
        }
        f.absolutePath
    }

    fun saveSessionSnapshot(accId: String, snapshot: JSONObject?) = synchronized(lock) {
        if (snapshot == null) return@synchronized
        ensureDirs()
        val clean = stripVolatileSessionKeys(snapshot)
        val f = sessionFile(accId)
        val tmp = File(f.parentFile, "${f.name}.tmp")
        tmp.writeText(clean.toString(), Charsets.UTF_8)
        if (!tmp.renameTo(f)) {
            f.writeText(clean.toString(), Charsets.UTF_8)
            tmp.delete()
        }
    }
}
