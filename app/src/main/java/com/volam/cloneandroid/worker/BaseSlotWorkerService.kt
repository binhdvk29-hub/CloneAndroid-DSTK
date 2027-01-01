package com.volam.cloneandroid.worker

import android.annotation.SuppressLint
import android.app.Service
import android.content.ComponentCallbacks2
import android.content.Intent
import android.graphics.Bitmap
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.os.Process
import android.util.Base64
import android.view.MotionEvent
import android.view.View
import android.webkit.CookieManager
import android.webkit.HttpAuthHandler
import android.webkit.JavascriptInterface
import android.webkit.JsResult
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.webkit.Profile
import androidx.webkit.ProxyConfig
import androidx.webkit.ProxyController
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import com.volam.cloneandroid.data.AutoConfig
import com.volam.cloneandroid.data.DEFAULT_GAME_URL
import com.volam.cloneandroid.data.TransferConfig
import com.volam.cloneandroid.inject.GamePatcher
import com.volam.cloneandroid.inject.JsScripts
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.File
import java.lang.ref.WeakReference
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

private class KeepAliveWebView(context: android.content.Context) : WebView(context) {
    @Volatile
    var keepAliveInBackground: Boolean = true

    override fun dispatchWindowVisibilityChanged(visibility: Int) {
        super.dispatchWindowVisibilityChanged(if (keepAliveInBackground && visibility != View.VISIBLE) View.VISIBLE else visibility)
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(if (keepAliveInBackground && visibility != View.VISIBLE) View.VISIBLE else visibility)
    }

    override fun onVisibilityChanged(changedView: View, visibility: Int) {
        super.onVisibilityChanged(changedView, if (keepAliveInBackground && visibility != View.VISIBLE) View.VISIBLE else visibility)
    }

    override fun onWindowFocusChanged(hasWindowFocus: Boolean) {
        super.onWindowFocusChanged(if (keepAliveInBackground) true else hasWindowFocus)
    }
}

open class BaseSlotWorkerService : Service() {

    companion object {
        private val TRANSPARENT_PNG = Base64.decode(
            "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAACklEQVR4nGMAAQAABQABDQottAAAAABJRU5ErkJggg==",
            Base64.DEFAULT
        )
        private val EMPTY_BYTES = ByteArray(0)
        private val IMAGE_EXT_REGEX = Regex(".*\\.(png|jpe?g|gif|webp|avif|ico|bmp|svg)(\\?.*)?$", RegexOption.IGNORE_CASE)
        private val MEDIA_FONT_EXT_REGEX = Regex(".*\\.(mp3|ogg|wav|m4a|aac|mp4|webm|woff2?|ttf|otf)(\\?.*)?$", RegexOption.IGNORE_CASE)
    }

    private inner class AccountSession(val accountId: String) {
        var username: String = ""
        var password: String = ""
        var charName: String = ""
        var role: String = "CLONE"
        var gameUrl: String = DEFAULT_GAME_URL
        var useMultiProfile: Boolean = true
        var autoConfig: AutoConfig = AutoConfig()
        var allowOpenHorseChests: Boolean = false
        var sessionSnapshot: JSONObject? = null
        var snapshotPath: String = ""
        var renderCrashAttempts: Int = 0
        var tabIndex: Int = 0
        var fpsMs: Int = 150
        var blockAssets: Boolean = true
        var lightCanvas: Boolean = true
        var softReloadMin: Int = 60
        var deviceSeed: String = ""
        var proxyUser: String = ""
        var proxyPass: String = ""

        var webView: WebView? = null
        var profile: Profile? = null
        var activeVisible: Boolean = false
        var surfaceHost: Any? = null
        var surfaceContainer: android.widget.FrameLayout? = null
        var surfaceHostToken: IBinder? = null
        var lastAttachedSurface: Bundle? = null
        var lastSurfaceW: Int = 0
        var lastSurfaceH: Int = 0
        var lastSurfaceGen: Int = 0
        var pendingSurface: Bundle? = null

        var currentStatus: String = "STOPPED"
        var currentPhase: String = "OFFLINE"
        var autoInstalled: Boolean = false
        var lastAutoPushAt: Long = 0L
        var lastReloadAt: Long = 0L
        var softReloadOffsetMs: Long = 0L
        var lastSnapshotAt: Long = 0L
        var loadingSince: Long = 0L
        var lastLoadingAction: String = ""
        var retryingSince: Long = 0L
        var evalFailStreak: Int = 0
        var lastTelemetryAt: Long = 0L
        var lastStuckReloadAt: Long = 0L
        var startedAt: Long = 0L
        var progressSig: String = ""
        var progressChangedAt: Long = 0L
        var stallSoftFixedAt: Long = 0L
        var lastStallReloadAt: Long = 0L
        var stallAlert: String = ""
        var inVuotAi: Boolean = false
        var vaPreparing: Boolean = false
        var inWorldBossArena: Boolean = false
        var loadingReloadStreak: Int = 0
        var retryingReloadStreak: Int = 0
        var transientErrStreak: Int = 0
        var inTowerMidBoss: Boolean = false
        var softReloadDeferredUntil: Long = 0L
        var proxyFailStreak: Int = 0
        var lastProxyErrAt: Long = 0L
        var lastTransientErrAt: Long = 0L
        var proxyDead: Boolean = false
        var activeProxyUrl: String = ""
        var isActive: Boolean = false
        var pollBusy: Boolean = false
        var transferBusy: Boolean = false
        @Volatile
        var protectedUntil: Long = 0L

        fun isInBossHkWindow(nowMs: Long = System.currentTimeMillis()): Boolean {
            val cal = java.util.Calendar.getInstance(java.util.TimeZone.getTimeZone("Asia/Ho_Chi_Minh"))
            cal.timeInMillis = nowMs
            val mins = cal.get(java.util.Calendar.HOUR_OF_DAY) * 60 + cal.get(java.util.Calendar.MINUTE)
            return (mins in (11 * 60 + 57)..(12 * 60 + 25)) ||
                (mins in (19 * 60 + 57)..(20 * 60 + 25)) ||
                (mins in (21 * 60 + 57)..(22 * 60 + 25))
        }

        fun isProtectedBattle(nowMs: Long = System.currentTimeMillis()): Boolean =
            inVuotAi || vaPreparing || inWorldBossArena || nowMs < protectedUntil || isInBossHkWindow(nowMs)

        val pollRunnable: Runnable = object : Runnable {
            override fun run() {
                if (!isActive) return
                runPollStep(this@AccountSession)
                val nextDelay = if (!activeVisible && currentPhase == "IN_GAME") (if (isProtectedBattle()) 4000L else 5000L) else 2500L
                mainHandler.postDelayed(this, nextDelay)
            }
        }

        fun cookieManager(): CookieManager = profile?.cookieManager ?: CookieManager.getInstance()
        fun webStorage(): WebStorage = profile?.webStorage ?: WebStorage.getInstance()
    }

    private fun sendBridgeLog(session: AccountSession, msg: String) {
        try {
            val payload = JSONObject().put("type", "gameLog").put("data", msg).toString()
            sendEvent(SlotProtocol.EVT_BRIDGE_MSG, Bundle().apply {
                putString(SlotProtocol.KEY_ACCOUNT_ID, session.accountId)
                putString(SlotProtocol.KEY_PAYLOAD, payload)
            })
        } catch (_: Throwable) {}
    }

    private inner class AndroidHostBridge(private val session: AccountSession) {
        @JavascriptInterface
        fun emit(payloadJson: String) {
            if (payloadJson.contains("\"telemetry\"") || payloadJson.contains("\"gameLog\"")) {
                session.lastTelemetryAt = System.currentTimeMillis()
            }
            if (payloadJson.contains("\"telemetry\"")) {
                try {
                    val obj = JSONObject(payloadJson)
                    if (obj.optString("type") == "telemetry") {
                        val d = obj.optJSONObject("data")
                        if (d != null) {
                            val wasProtected = session.isProtectedBattle()
                            session.inVuotAi = d.optBoolean("inVuotAi", false)
                            session.vaPreparing = d.optBoolean("vaPreparing", false)
                            session.inWorldBossArena = d.optBoolean("inWorldBossArena", false)
                            if (session.isProtectedBattle() != wasProtected) {
                                mainHandler.post {
                                    if (session.isActive) {
                                        session.webView?.let { wv -> applyRendererPriority(session, wv) }
                                        applyRenderMode(session, session.activeVisible, session.fpsMs, session.lightCanvas, 0)
                                    }
                                }
                            }
                            val inTowerTel = d.optBoolean("inTower", false)
                            val tFloorTel = d.optInt("towerFloor", 0)
                            val tHpTel = d.optInt("towerEnemyHpPct", -1)
                            session.inTowerMidBoss = inTowerTel && tFloorTel >= 1000 && tHpTel in 1..85
                            val towerHpBucket = if (inTowerTel && tHpTel >= 0) (tHpTel / 2).toString() else ""
                            val sig = listOf(
                                d.opt("level")?.toString() ?: "",
                                d.opt("xp")?.toString() ?: "",
                                d.opt("goldNow")?.toString() ?: "",
                                d.opt("towerFloor")?.toString() ?: "",
                                towerHpBucket,
                                d.optString("daTauQuest", ""),
                                d.optString("pbSummary", "")
                            ).joinToString("|")
                            if (sig != session.progressSig) {
                                session.progressSig = sig
                                session.progressChangedAt = System.currentTimeMillis()
                                session.stallSoftFixedAt = 0L
                                session.stallAlert = ""
                            }
                        }
                    }
                } catch (_: Throwable) {}
            }
            mainHandler.post {
                if (!session.isActive) return@post
                sendEvent(SlotProtocol.EVT_BRIDGE_MSG, Bundle().apply {
                    putString(SlotProtocol.KEY_ACCOUNT_ID, session.accountId)
                    putString(SlotProtocol.KEY_PAYLOAD, payloadJson)
                })
            }
        }

        @JavascriptInterface
        fun onAsyncResult(cbId: Int, jsonStr: String) {
            val cb = pendingAsync.remove(cbId) ?: return
            mainHandler.post { cb(jsonStr) }
        }
    }

    private class IncomingHandler(service: BaseSlotWorkerService) : Handler(Looper.getMainLooper()) {
        private val ref = WeakReference(service)
        override fun handleMessage(msg: Message) {
            ref.get()?.handleCommand(msg)
        }
    }

    private val mainHandler = Handler(Looper.getMainLooper())
    private val ioExecutor = Executors.newSingleThreadExecutor()
    private val asyncCounter = AtomicInteger(1)
    private val pendingAsync = ConcurrentHashMap<Int, (String) -> Unit>()
    private val sessions = ConcurrentHashMap<String, AccountSession>()
    private val incomingMessenger = Messenger(IncomingHandler(this))

    private var replyTo: Messenger? = null
    private var appliedProxyUrl: String? = null
    private var proxyUser: String = ""
    private var proxyPass: String = ""

    override fun onBind(intent: Intent?): IBinder = incomingMessenger.binder

    private fun resolveSession(accountId: String): AccountSession? {
        if (accountId.isNotEmpty()) return sessions[accountId]
        return sessions.values.firstOrNull()
    }

    private fun handleCommand(msg: Message) {
        if (msg.replyTo != null) {
            replyTo = msg.replyTo
        }
        val b = msg.data
        val accId = b.getString(SlotProtocol.KEY_ACCOUNT_ID, "")
        when (msg.what) {
            SlotProtocol.CMD_REGISTER_CLIENT -> {}
            SlotProtocol.CMD_START -> startSession(b)
            SlotProtocol.CMD_STOP -> stopSession(
                session = resolveSession(accId),
                gracefulLogout = b.getBoolean(SlotProtocol.KEY_GRACEFUL_LOGOUT, false),
                enableUyThac = b.getBoolean(SlotProtocol.KEY_ENABLE_UY_THAC, true),
                requestId = b.getString(SlotProtocol.KEY_REQUEST_ID, ""),
                fallbackAccountId = accId
            )
            SlotProtocol.CMD_PUSH_AUTO -> {
                val sess = resolveSession(accId) ?: return
                val acStr = b.getString(SlotProtocol.KEY_AUTO_CONFIG, "")
                val imm = b.getBoolean(SlotProtocol.KEY_IMMEDIATE, true)
                if (acStr.isNotEmpty()) {
                    try {
                        val acJson = JSONObject(acStr)
                        sess.allowOpenHorseChests = acJson.optBoolean("_allowOpenHorseChests", false)
                        sess.autoConfig = AutoConfig.fromJson(acJson, sess.role)
                    } catch (_: Exception) {}
                }
                pushAutoToPage(sess, imm)
            }
            SlotProtocol.CMD_RUN_TRANSFER -> runTransfer(resolveSession(accId), b)
            SlotProtocol.CMD_RUN_CLAIM_MAIL -> runClaimMail(resolveSession(accId), accId, b.getString(SlotProtocol.KEY_REQUEST_ID, ""))
            SlotProtocol.CMD_VUOT_AI_ACTION -> runVuotAiAction(resolveSession(accId), accId, b)
            SlotProtocol.CMD_SCAN_CHAR_NAME -> runScanCharName(resolveSession(accId), accId, b.getString(SlotProtocol.KEY_REQUEST_ID, ""))
            SlotProtocol.CMD_FREE_RAM -> freeRamNow(accId, b.getBoolean(SlotProtocol.KEY_CLEAR_CACHE, true))
            SlotProtocol.CMD_EXPORT_INSPECT_SESSION -> exportInspectSession(resolveSession(accId), accId, b.getString(SlotProtocol.KEY_REQUEST_ID, ""))
            SlotProtocol.CMD_ATTACH_SURFACE -> attachSurface(resolveSession(accId), b)
            SlotProtocol.CMD_TOUCH_EVENT -> dispatchTouch(resolveSession(accId), b)
            SlotProtocol.CMD_COMMIT_INPUT -> commitInputText(resolveSession(accId), b)
            SlotProtocol.CMD_DETACH_SURFACE -> {
                val sess = resolveSession(accId)
                sess?.lastAttachedSurface = null
                detachSurface(sess)
            }
            SlotProtocol.CMD_SET_RENDER_MODE -> {
                val sess = resolveSession(accId) ?: return
                applyRenderMode(
                    sess = sess,
                    activeVisible = b.getBoolean(SlotProtocol.KEY_ACTIVE_VISIBLE, false),
                    fpsMs = b.getInt(SlotProtocol.KEY_FPS_MS, 220),
                    lightCanvas = b.getBoolean(SlotProtocol.KEY_LIGHT_CANVAS, true),
                    paneWidthDp = b.getInt(SlotProtocol.KEY_PANE_WIDTH_DP, 0)
                )
            }
            SlotProtocol.CMD_RELOAD -> {
                val sess = resolveSession(accId) ?: return
                val now = System.currentTimeMillis()
                sess.autoInstalled = false
                sess.loadingSince = now
                sess.lastReloadAt = now
                val wv = sess.webView
                if (wv != null) {
                    val reloaded = java.util.concurrent.atomic.AtomicBoolean(false)
                    val doReload = Runnable {
                        if (reloaded.compareAndSet(false, true) && sess.isActive && sess.webView === wv) {
                            try { wv.reload() } catch (_: Throwable) {}
                        }
                    }
                    mainHandler.postDelayed(doReload, 450L)
                    try {
                        wv.evaluateJavascript(
                            "(function(){try{var b=document.getElementById('localRewardRetry')||((document.body&&document.body.innerText)||'').indexOf('Giao dịch chưa xác nhận')>=0||(window.localGameStorage&&window.localGameStorage.frozen);if(b){var ks=[];for(var i=0;i<localStorage.length;i++){var k=localStorage.key(i);if(k&&(k.indexOf('vltk_reward_pending:')===0||k.indexOf('vltk_christmas_pending:')===0))ks.push(k);}for(var j=0;j<ks.length;j++)localStorage.removeItem(ks[j]);}}catch(e){}return 1;})();"
                        ) {
                            mainHandler.removeCallbacks(doReload)
                            doReload.run()
                        }
                    } catch (_: Throwable) {
                        mainHandler.removeCallbacks(doReload)
                        doReload.run()
                    }
                }
                sendBridgeLog(sess, "🔄 [${sess.username}] Đã tải lại tab theo yêu cầu")
            }
            SlotProtocol.CMD_SEND_GOLD_MAIL -> {
                val sess = resolveSession(accId) ?: return
                val toName = b.getString(SlotProtocol.KEY_TARGET_MAIN_CHAR, "").trim()
                val goldLuong = b.getLong(SlotProtocol.KEY_GOLD, 0L)
                val note = b.getString(SlotProtocol.KEY_MAIL_NOTE, "gui it bac")
                if (toName.isNotEmpty() && goldLuong >= 100_000L && sess.webView != null) {
                    val payloadStr = JSONObject()
                        .put("toName", toName)
                        .put("itemUids", org.json.JSONArray())
                        .put("gold", goldLuong)
                        .put("knb", 0)
                        .put("note", note)
                        .toString()
                    val js = "(async function(){try{if(!window.__VLM_EXTRAS__||!window.__VLM_EXTRAS__.sendMail)return {ok:false,error:'no_bridge'};return await window.__VLM_EXTRAS__.sendMail($payloadStr);}catch(e){return {ok:false,error:String(e)};}})();"
                    evalAsyncJs(sess, js, 20_000L) { wrap ->
                        val res = wrap?.optJSONObject("result")
                        val ok = res?.optBoolean("ok", false) == true
                        val van = goldLuong / 10_000L
                        if (ok) {
                            sendBridgeLog(sess, "💰 [Luân chuyển Vạn] Đã gửi +$van vạn tới $toName")
                        } else {
                            sendBridgeLog(sess, "⚠️ [Luân chuyển Vạn] Gửi tới $toName thất bại: ${res?.optString("error") ?: "unknown"}")
                        }
                    }
                }
            }
            SlotProtocol.CMD_KILL_PROCESS -> {
                mainHandler.removeCallbacksAndMessages(null)
                pendingAsync.clear()
                sessions.values.toList().forEach { sess ->
                    sess.isActive = false
                    destroyWebView(sess)
                }
                sessions.clear()
                ioExecutor.shutdownNow()
                stopSelf()
                Process.killProcess(Process.myPid())
            }
        }
    }

    private fun startSession(b: Bundle) {
        val accId = b.getString(SlotProtocol.KEY_ACCOUNT_ID, "")
        if (accId.isBlank()) return

        val sess = sessions.computeIfAbsent(accId) { AccountSession(it) }
        sess.isActive = true
        sess.autoInstalled = false
        sess.pollBusy = false
        sess.transferBusy = false
        mainHandler.removeCallbacks(sess.pollRunnable)

        sess.username = b.getString(SlotProtocol.KEY_USERNAME, "")
        sess.password = b.getString(SlotProtocol.KEY_PASSWORD, "")
        sess.charName = b.getString(SlotProtocol.KEY_CHAR_NAME, "")
        sess.role = b.getString(SlotProtocol.KEY_ROLE, "CLONE")
        sess.gameUrl = b.getString(SlotProtocol.KEY_GAME_URL, DEFAULT_GAME_URL).ifBlank { DEFAULT_GAME_URL }
        sess.useMultiProfile = b.getBoolean(SlotProtocol.KEY_USE_MULTI_PROFILE, true)
        sess.tabIndex = b.getInt(SlotProtocol.KEY_TAB_INDEX, 0)
        sess.fpsMs = b.getInt(SlotProtocol.KEY_FPS_MS, 150)
        sess.blockAssets = b.getBoolean(SlotProtocol.KEY_BLOCK_ASSETS, true)
        sess.lightCanvas = b.getBoolean(SlotProtocol.KEY_LIGHT_CANVAS, true)
        sess.softReloadMin = b.getInt(SlotProtocol.KEY_SOFT_RELOAD_MIN, 60).coerceIn(30, 1440)
        sess.deviceSeed = b.getString(SlotProtocol.KEY_DEVICE_SEED, "") ?: ""

        val targetProxyUrl = b.getString(SlotProtocol.KEY_PROXY_URL, "")
        sess.proxyUser = b.getString(SlotProtocol.KEY_PROXY_USER, "")
        sess.proxyPass = b.getString(SlotProtocol.KEY_PROXY_PASS, "")
        proxyUser = sess.proxyUser
        proxyPass = sess.proxyPass

        val acStr = b.getString(SlotProtocol.KEY_AUTO_CONFIG, "")
        sess.autoConfig = try {
            if (acStr.isNotEmpty()) {
                val acJson = JSONObject(acStr)
                sess.allowOpenHorseChests = acJson.optBoolean("_allowOpenHorseChests", false)
                AutoConfig.fromJson(acJson, sess.role)
            } else AutoConfig.defaultForRole(sess.role)
        } catch (_: Exception) {
            AutoConfig.defaultForRole(sess.role)
        }

        sess.snapshotPath = b.getString(SlotProtocol.KEY_SNAPSHOT_PATH, "") ?: ""
        sess.renderCrashAttempts = 0
        sess.sessionSnapshot = try {
            if (sess.snapshotPath.isNotEmpty()) {
                val f = File(sess.snapshotPath)
                if (f.exists()) {
                    stripVolatileKeys(JSONObject(f.readText(Charsets.UTF_8)))
                } else null
            } else {
                val snapStr = b.getString(SlotProtocol.KEY_SNAPSHOT, "")
                if (snapStr.isNotEmpty()) stripVolatileKeys(JSONObject(snapStr)) else null
            }
        } catch (_: Exception) {
            null
        }

        sess.currentStatus = "LOGGING_IN"
        sess.currentPhase = "NAVIGATING"
        sess.lastReloadAt = System.currentTimeMillis()
        sess.lastSnapshotAt = System.currentTimeMillis()
        sess.loadingSince = System.currentTimeMillis()
        sess.lastLoadingAction = ""
        sess.retryingSince = 0L
        sess.evalFailStreak = 0
        sess.lastTelemetryAt = 0L
        sess.lastStuckReloadAt = 0L

        applyProxyAndLaunch(sess, targetProxyUrl)
    }

    private fun applyProxyAndLaunch(sess: AccountSession, targetProxyUrl: String) {
        sess.activeProxyUrl = targetProxyUrl
        sess.proxyFailStreak = 0
        sess.proxyDead = false
        sess.startedAt = System.currentTimeMillis()
        val afterProxy = Runnable {
            appliedProxyUrl = targetProxyUrl
            if (!sess.isActive) return@Runnable
            createAndLoadWebView(sess)
            mainHandler.removeCallbacks(sess.pollRunnable)
            mainHandler.postDelayed(sess.pollRunnable, 1800L)
        }

        if (appliedProxyUrl == targetProxyUrl) {
            afterProxy.run()
            return
        }

        if (WebViewFeature.isFeatureSupported(WebViewFeature.PROXY_OVERRIDE)) {
            val ctrl = ProxyController.getInstance()
            val exec = java.util.concurrent.Executor { r -> mainHandler.post(r) }
            if (targetProxyUrl.isNotEmpty()) {
                val cfg = ProxyConfig.Builder()
                    .addProxyRule(targetProxyUrl)
                    .addBypassRule("127.0.0.1")
                    .addBypassRule("localhost")
                    .build()
                ctrl.setProxyOverride(cfg, exec, afterProxy)
            } else {
                ctrl.clearProxyOverride(exec, afterProxy)
            }
        } else {
            afterProxy.run()
        }
    }

    private fun stripVolatileKeys(src: JSONObject): JSONObject {
        src.remove("h5_ipdu")
        val stale = mutableListOf<String>()
        val it = src.keys()
        while (it.hasNext()) {
            val k = it.next()
            if (k.startsWith("vltk_reward_pending:")) stale.add(k)
        }
        stale.forEach { src.remove(it) }
        return src
    }

    private fun applyRendererPriority(sess: AccountSession, wv: WebView) {
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
            try {
                if (sess.activeVisible || sess.isProtectedBattle() || sess.currentStatus == "RUNNING") {
                    wv.setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_IMPORTANT, false)
                } else {
                    wv.setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_BOUND, false)
                }
            } catch (_: Throwable) {}
        }
    }

    private fun isNetworkConnected(): Boolean {
        return try {
            val cm = getSystemService(android.content.Context.CONNECTIVITY_SERVICE) as? android.net.ConnectivityManager ?: return true
            val net = cm.activeNetwork ?: return false
            val caps = cm.getNetworkCapabilities(net) ?: return false
            caps.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET)
        } catch (_: Throwable) {
            true
        }
    }

    private fun themedCtx(): android.content.Context =
        android.view.ContextThemeWrapper(applicationContext, com.volam.cloneandroid.R.style.Theme_CloneAndroid)

    @SuppressLint("SetJavaScriptEnabled")
    private fun createAndLoadWebView(sess: AccountSession) {
        destroyWebView(sess)

        val wv = KeepAliveWebView(themedCtx()).apply {
            keepAliveInBackground = !sess.activeVisible
        }
        if (sess.useMultiProfile && WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) {
            try {
                val safeId = sess.accountId.replace(Regex("[^a-zA-Z0-9_-]"), "_").take(48)
                WebViewCompat.setProfile(wv, "acc_$safeId")
                sess.profile = WebViewCompat.getProfile(wv)
            } catch (_: Throwable) {
                sess.profile = null
            }
        } else {
            sess.profile = null
        }

        // Prevent two accounts from sharing the default CookieManager/WebStorage if Multi-Profile fails
        if (sess.useMultiProfile && sess.profile == null && sessions.size > 1) {
            sendBridgeLog(sess, "⚠️ [${sess.username}] Multi-Profile không khả dụng — yêu cầu tách process riêng")
            sess.isActive = false
            destroyWebView(sess)
            sessions.remove(sess.accountId)
            sendEvent(SlotProtocol.EVT_STATUS, Bundle().apply {
                putString(SlotProtocol.KEY_ACCOUNT_ID, sess.accountId)
                putString(SlotProtocol.KEY_STATUS, "ERROR")
                putString(SlotProtocol.KEY_PHASE, "OFFLINE")
                putString(SlotProtocol.KEY_ERROR, "Multi-Profile fallback")
                putBoolean(SlotProtocol.KEY_PROFILE_FALLBACK, true)
            })
            return
        }

        // Fit-to-container scaling & matching dark background prevents black borders and clipped HUD
        wv.setLayerType(View.LAYER_TYPE_NONE, null)
        wv.setInitialScale(0)
        wv.setBackgroundColor(android.graphics.Color.parseColor("#0d1117"))
        wv.isVerticalScrollBarEnabled = false
        wv.isHorizontalScrollBarEnabled = false
        wv.isFocusable = true
        wv.isFocusableInTouchMode = true
        wv.overScrollMode = View.OVER_SCROLL_NEVER
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
            wv.importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
        }
        applyRendererPriority(sess, wv)

        val chosenUa = JsScripts.pickDeviceProfile(sess.accountId, sess.deviceSeed).ua
        val ws = wv.settings
        ws.userAgentString = chosenUa
        ws.javaScriptEnabled = true
        ws.domStorageEnabled = true
        ws.databaseEnabled = false
        ws.mediaPlaybackRequiresUserGesture = true
        ws.setSupportZoom(false)
        ws.builtInZoomControls = false
        ws.displayZoomControls = false
        ws.setGeolocationEnabled(false)
        ws.allowFileAccess = false
        ws.allowContentAccess = false
        ws.useWideViewPort = true
        ws.loadWithOverviewMode = true
        ws.cacheMode = WebSettings.LOAD_DEFAULT
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.M) {
            ws.offscreenPreRaster = false
        }
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
            ws.safeBrowsingEnabled = false
        }
        // Keep image loading enabled so volamidle.vn loading.js can decode 1x1 TRANSPARENT_PNG from shouldInterceptRequest
        ws.loadsImagesAutomatically = true
        ws.blockNetworkImage = false

        val cm = sess.cookieManager()
        cm.setAcceptCookie(true)
        cm.setAcceptThirdPartyCookies(wv, true)

        wv.addJavascriptInterface(AndroidHostBridge(sess), "__androidHost")
        wv.webChromeClient = object : WebChromeClient() {
            override fun onJsAlert(view: WebView?, url: String?, message: String?, result: JsResult?): Boolean {
                result?.confirm()
                return true
            }

            override fun onJsConfirm(view: WebView?, url: String?, message: String?, result: JsResult?): Boolean {
                result?.confirm()
                return true
            }

            override fun onJsPrompt(
                view: WebView?,
                url: String?,
                message: String?,
                defaultValue: String?,
                result: android.webkit.JsPromptResult?
            ): Boolean {
                result?.cancel()
                return true
            }

            override fun onJsBeforeUnload(
                view: WebView?,
                url: String?,
                message: String?,
                result: JsResult?
            ): Boolean {
                result?.confirm()
                return true
            }
        }

        wv.webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(view: WebView?, request: WebResourceRequest?): WebResourceResponse? {
                GamePatcher.interceptGameJsIfMatched(request, userAgent = chosenUa, cacheDir = applicationContext.cacheDir)?.let { return it }
                if (sess.activeVisible || !sess.blockAssets || request == null) return super.shouldInterceptRequest(view, request)
                val urlStr = request.url?.toString() ?: return null
                if (urlStr.startsWith("data:") || urlStr.startsWith("blob:")) return null
                // Never stub images with TRANSPARENT_PNG: Chromium caches blank sprites when tab becomes visible
                if (MEDIA_FONT_EXT_REGEX.matches(urlStr)) {
                    return WebResourceResponse("application/octet-stream", "binary", ByteArrayInputStream(EMPTY_BYTES))
                }
                return super.shouldInterceptRequest(view, request)
            }

            override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                super.onPageStarted(view, url, favicon)
                val preload = JsScripts.buildPreloadScript(
                    tabIndex = sess.tabIndex,
                    accountId = sess.accountId,
                    fpsHeadlessMs = sess.fpsMs,
                    disableCanvasRender = sess.lightCanvas,
                    sessionSnapshot = sess.sessionSnapshot,
                    deviceIdSeed = sess.deviceSeed
                )
                view?.evaluateJavascript(preload, null)
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                super.onPageFinished(view, url)
                sess.proxyFailStreak = 0
                val preload = JsScripts.buildPreloadScript(
                    tabIndex = sess.tabIndex,
                    accountId = sess.accountId,
                    fpsHeadlessMs = sess.fpsMs,
                    disableCanvasRender = sess.lightCanvas,
                    sessionSnapshot = sess.sessionSnapshot,
                    deviceIdSeed = sess.deviceSeed
                )
                view?.evaluateJavascript(preload, null)
            }

            override fun onReceivedError(
                view: WebView?,
                request: WebResourceRequest?,
                error: WebResourceError?
            ) {
                super.onReceivedError(view, request, error)
                val desc = error?.description?.toString().orEmpty()
                val errCode = error?.errorCode ?: 0
                val isProxyErr = errCode == ERROR_PROXY_AUTHENTICATION ||
                    Regex("ERR_PROXY_|ERR_TUNNEL_CONNECTION_FAILED|ERR_SOCKS_CONNECTION_FAILED", RegexOption.IGNORE_CASE).containsMatchIn(desc)
                val reqUrl = request?.url?.toString().orEmpty()
                val relevant = request?.isForMainFrame == true || reqUrl.contains("volamidle.vn")
                if (isProxyErr && relevant && sess.activeProxyUrl.isNotBlank() && sess.isActive) {
                    val nowErr = System.currentTimeMillis()
                    val isAuth = errCode == ERROR_PROXY_AUTHENTICATION || desc.contains("ERR_PROXY_AUTH", ignoreCase = true)
                    if (!isAuth && sess.lastProxyErrAt > 0L && nowErr - sess.lastProxyErrAt > 60_000L) {
                        sess.proxyFailStreak = 0
                    }
                    if (!isAuth && nowErr - sess.lastProxyErrAt < 3000L) return
                    sess.lastProxyErrAt = nowErr
                    sess.proxyFailStreak += if (isAuth) 3 else 1
                    val isMainDoc = request?.isForMainFrame == true
                    if (!isAuth && isMainDoc && sess.proxyFailStreak == 1) {
                        sendBridgeLog(sess, "⚠️ [${sess.username}] Lỗi proxy main-frame ($desc) — thử kiểm tra lại 1 nhịp...")
                        mainHandler.postDelayed({ if (sess.isActive) try { view?.reload() } catch (_: Throwable) {} }, 2500L)
                        return
                    }
                    if (sess.proxyFailStreak >= (if (isAuth) 3 else 5)) {
                        val errMsg = "🚫 Proxy lỗi ($desc) — đã dừng để không rơi IP gốc"
                        sess.proxyDead = true
                        sess.isActive = false
                        sess.currentStatus = "ERROR"
                        try { view?.stopLoading() } catch (_: Throwable) {}
                        sendBridgeLog(sess, "[${sess.username}] $errMsg")
                        sendEvent(SlotProtocol.EVT_STATUS, Bundle().apply {
                            putString(SlotProtocol.KEY_ACCOUNT_ID, sess.accountId)
                            putString(SlotProtocol.KEY_STATUS, "ERROR")
                            putString(SlotProtocol.KEY_PHASE, "OFFLINE")
                            putString(SlotProtocol.KEY_ERROR, errMsg)
                            putBoolean(SlotProtocol.KEY_PROXY_DEAD, true)
                        })
                    }
                } else if (!isProxyErr && request?.isForMainFrame == true && sess.isActive) {
                    val isTransient = Regex(
                        "ERR_INTERNET_DISCONNECTED|ERR_NETWORK_CHANGED|ERR_TIMED_OUT|ERR_CONNECTION_RESET|ERR_CONNECTION_ABORTED|ERR_NAME_NOT_RESOLVED",
                        RegexOption.IGNORE_CASE
                    ).containsMatchIn(desc)
                    if (isTransient) {
                        val nowErr = System.currentTimeMillis()
                        if (sess.isProtectedBattle(nowErr) && sess.currentPhase == "IN_GAME") {
                            sendBridgeLog(sess, "🛡️ [${sess.username}] Mạng dao động ($desc) khi đang VA/Boss HK — giữ tab không reload mù")
                            return
                        }
                        if (!isNetworkConnected()) {
                            if (nowErr - sess.lastTransientErrAt >= 20_000L) {
                                sess.lastTransientErrAt = nowErr
                                sendBridgeLog(sess, "📶 [${sess.username}] Đang mất kết nối Internet ($desc) — chờ có mạng lại thay vì reload lặp...")
                            }
                            return
                        }
                        val backoffs = longArrayOf(6_000L, 15_000L, 30_000L, 60_000L)
                        val delayMs = backoffs[sess.transientErrStreak.coerceAtMost(3)] + sess.tabIndex * 1500L
                        if (nowErr - sess.lastTransientErrAt >= delayMs.coerceAtLeast(15_000L)) {
                            sess.lastTransientErrAt = nowErr
                            sess.transientErrStreak++
                            sess.autoInstalled = false
                            sendBridgeLog(sess, "🔌 [${sess.username}] Rớt mạng tạm thời ($desc) — tự tải lại sau ${delayMs / 1000}s (lần ${sess.transientErrStreak})...")
                            mainHandler.postDelayed({
                                if (sess.isActive && sess.webView === view && isNetworkConnected() && !(sess.isProtectedBattle() && sess.currentPhase == "IN_GAME")) {
                                    try { view?.reload() } catch (_: Throwable) {}
                                }
                            }, delayMs)
                        }
                    }
                }
            }

            override fun onRenderProcessGone(
                view: WebView?,
                detail: android.webkit.RenderProcessGoneDetail?
            ): Boolean {
                if (sess.webView !== view) return true
                val savedSurf = sess.lastAttachedSurface?.let { Bundle(it) }
                detachSurface(sess)
                sess.pendingSurface = savedSurf
                sess.webView = null
                sess.autoInstalled = false
                try { view?.destroy() } catch (_: Throwable) {}
                if (!sess.isActive) return true
                // Preserve protectedUntil across renderer crash recovery so recreated WebView stays high priority
                val preservedProtect = sess.protectedUntil
                sess.renderCrashAttempts++
                val delayMs = (1500L + (sess.renderCrashAttempts - 1) * 1200L + sess.tabIndex * 350L).coerceAtMost(10_000L)
                sendBridgeLog(sess, "⚠️ [${sess.username}] Renderer bị thu hồi RAM (lần ${sess.renderCrashAttempts}) — tự phục hồi tab sau ${delayMs / 1000.0}s...")
                mainHandler.postDelayed({
                    if (sess.isActive && sess.webView == null) {
                        sess.protectedUntil = maxOf(sess.protectedUntil, preservedProtect)
                        createAndLoadWebView(sess)
                    }
                }, delayMs)
                return true
            }

            override fun onReceivedHttpAuthRequest(
                view: WebView?,
                handler: HttpAuthHandler?,
                host: String?,
                realm: String?
            ) {
                val u = sess.proxyUser.ifEmpty { proxyUser }
                val p = sess.proxyPass.ifEmpty { proxyPass }
                if (handler != null && u.isNotEmpty()) {
                    handler.proceed(u, p)
                } else {
                    super.onReceivedHttpAuthRequest(view, handler, host, realm)
                }
            }
        }

        sess.webView = wv
        val pending = sess.pendingSurface
        if (pending != null) {
            attachSurface(sess, pending)
        } else {
            // Detached WebViews default to 0x0, breaking isVis() checks and stalling loading.js Image.decode()
            wv.measure(
                View.MeasureSpec.makeMeasureSpec(360, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(640, View.MeasureSpec.EXACTLY)
            )
            wv.layout(0, 0, 360, 640)
        }
        val loadNow = Runnable {
            if (!sess.isActive || sess.webView !== wv) return@Runnable
            val nowStart = System.currentTimeMillis()
            sess.lastReloadAt = nowStart
            sess.softReloadOffsetMs = (sess.tabIndex % 6) * 7 * 60_000L
            sess.loadingSince = nowStart
            wv.loadUrl(sess.gameUrl)
        }
        // Only clear default storage when NOT using an isolated per-account Multi-Profile
        if (sess.profile == null) {
            clearBrowserDataAsync(sess) { loadNow.run() }
        } else {
            loadNow.run()
        }
    }

    private fun evalAsyncJs(sess: AccountSession, script: String, timeoutMs: Long = 10_000L, onDone: (JSONObject?) -> Unit) {
        val wv = sess.webView
        if (wv == null || !sess.isActive) {
            onDone(null)
            return
        }
        val cbId = asyncCounter.getAndIncrement()
        val timeoutRun = Runnable {
            val removed = pendingAsync.remove(cbId)
            if (removed != null) onDone(null)
        }
        pendingAsync[cbId] = { rawJson ->
            mainHandler.removeCallbacks(timeoutRun)
            val parsed = try {
                val wrap = JSONObject(rawJson)
                if (wrap.optBoolean("ok", false)) wrap else null
            } catch (_: Exception) {
                null
            }
            onDone(parsed)
        }
        mainHandler.postDelayed(timeoutRun, timeoutMs)

        val trimmed = script.trim().removeSuffix(";")
        val wrapper = """
(function(){
  var __id = $cbId;
  try {
    Promise.resolve($trimmed).then(
      function(r){ try { window.__androidHost && window.__androidHost.onAsyncResult(__id, JSON.stringify({ok:true,result:r})); } catch(e){} },
      function(err){ try { window.__androidHost && window.__androidHost.onAsyncResult(__id, JSON.stringify({ok:false,error:(err&&err.message)?err.message:String(err)})); } catch(e){} }
    );
  } catch (eSync) {
    try { window.__androidHost && window.__androidHost.onAsyncResult(__id, JSON.stringify({ok:false,error:eSync.message})); } catch(e2){}
  }
})();
        """.trimIndent()
        wv.evaluateJavascript(wrapper, null)
    }

    private fun runPollStep(sess: AccountSession) {
        val wv = sess.webView ?: return
        if (!sess.isActive || sess.pollBusy) return
        sess.pollBusy = true

        val probeScript = JsScripts.buildLoginAndProbeScript(sess.username, sess.password, sess.charName, sess.autoConfig.preferredServer, sess.autoConfig.characterSlot)
        val probeTimeoutMs = if (sess.activeVisible) 10_000L else 15_000L
        evalAsyncJs(sess, probeScript, probeTimeoutMs) { wrap ->
            try {
                if (!sess.isActive) return@evalAsyncJs
                val nowErr = System.currentTimeMillis()
                val probe = wrap?.optJSONObject("result")
                if (probe == null) {
                    val protectedBattle = sess.isProtectedBattle(nowErr)
                    val telemetryFresh = sess.lastTelemetryAt > 0L && (nowErr - sess.lastTelemetryAt) < 90_000L
                    if (protectedBattle || telemetryFresh) {
                        if (telemetryFresh) sess.evalFailStreak = 0
                        return@evalAsyncJs
                    }
                    val elapsedSinceLoad = nowErr - sess.lastReloadAt
                    if (elapsedSinceLoad >= 60_000L) {
                        sess.evalFailStreak++
                        if (sess.evalFailStreak >= 12 && nowErr - sess.lastStuckReloadAt >= 120_000L) {
                            sess.lastStuckReloadAt = nowErr
                            sess.lastReloadAt = nowErr
                            sess.evalFailStreak = 0
                            sess.autoInstalled = false
                            sendBridgeLog(sess, "🔄 [${sess.username}] WebView treo JS & mất telemetry (${sess.tabIndex}) -> tự tải lại cửa sổ acc để khôi phục!")
                            wv.reload()
                        }
                    }
                    return@evalAsyncJs
                }
                sess.evalFailStreak = 0
                val phase = probe.optString("phase", "")
                val action = probe.optString("action", "")
                val loginErr = probe.optString("loginError", "")
                val detChar = probe.optString("charName", "")
                if (detChar.isNotEmpty()) sess.charName = detChar
                val gold = if (!probe.isNull("gold")) probe.optLong("gold", -1L) else -1L
                val knb = if (!probe.isNull("knb")) probe.optLong("knb", -1L) else -1L
                val mapName = probe.optString("mapName", "")
                val autoState = probe.opt("autoState")

                val now = System.currentTimeMillis()
                if (phase == "IN_GAME") {
                    sess.currentStatus = "RUNNING"
                    sess.currentPhase = "IN_GAME"
                    sess.renderCrashAttempts = 0
                    sess.loadingSince = 0L
                    sess.lastLoadingAction = ""
                    sess.retryingSince = 0L
                    sess.loadingReloadStreak = 0
                    sess.retryingReloadStreak = 0
                    sess.transientErrStreak = 0
                    sess.proxyFailStreak = 0
                    sess.proxyDead = false
                    if (sess.lastTelemetryAt == 0L) sess.lastTelemetryAt = now

                    // Progress Stall Watchdog: 10p không tăng EXP/Vạn/Tầng -> gỡ kẹt nhẹ; +3p nữa -> reload
                    if (!sess.isProtectedBattle(now) && sess.startedAt > 0L && now - sess.startedAt >= 10 * 60_000L && sess.progressChangedAt > 0L) {
                        val stalledFor = now - sess.progressChangedAt
                        if (stalledFor >= 10 * 60_000L) {
                            if (sess.stallSoftFixedAt == 0L) {
                                sess.stallSoftFixedAt = now
                                sess.stallAlert = "Đứng tiến trình 10p — đã thử gỡ kẹt"
                                wv.evaluateJavascript("window.__VLM_PC_BRIDGE__&&window.__VLM_PC_BRIDGE__.triggerQuickAction('unstuck')", null)
                                sendBridgeLog(sess, "⚠️ [${sess.username}] 10p không tăng EXP/Vạn/Tầng → thử gỡ kẹt tự động")
                            } else if (now - sess.stallSoftFixedAt >= 180_000L && now - sess.lastStuckReloadAt >= 15 * 60_000L) {
                                sess.lastStuckReloadAt = now
                                sess.progressChangedAt = now
                                sess.stallSoftFixedAt = 0L
                                sess.stallAlert = "Vừa tự Reload do đứng tiến trình"
                                sess.autoInstalled = false
                                sendBridgeLog(sess, "🔄 [${sess.username}] Vẫn đứng tiến trình sau gỡ kẹt (+3p) → tự tải lại tab!")
                                evalAsyncJs(sess, "window.__pcQueryGame ? window.__pcQueryGame('luu', null, 3000) : null", 3500L) {
                                    wv.reload()
                                }
                                return@evalAsyncJs
                            }
                        }
                    }

                    val wantsTower = sess.autoConfig.thapNeDon || (sess.autoConfig.afterDailyEnabled && sess.autoConfig.thap && !sess.autoConfig.afterDailyFarm)
                    if (!sess.isProtectedBattle(now) && !sess.transferBusy && wantsTower && sess.lastTelemetryAt > 0L &&
                        now - sess.lastTelemetryAt >= 180_000L &&
                        now - sess.lastStuckReloadAt >= 180_000L
                    ) {
                        sess.lastStuckReloadAt = now
                        sess.lastTelemetryAt = now
                        sess.lastReloadAt = now
                        sess.autoInstalled = false
                        sendBridgeLog(sess, "🔄 [${sess.username}] Phát hiện lag/treo khi Leo Tháp (>90s không phản hồi) -> tự tải lại cửa sổ acc!")
                        evalAsyncJs(sess, "window.__pcQueryGame ? window.__pcQueryGame('luu', null, 3000) : null", 3500L) {
                            wv.reload()
                        }
                        return@evalAsyncJs
                    }

                    val verOk = autoState != null && autoState != JSONObject.NULL
                    if (!sess.autoInstalled || !verOk) {
                        val policyJson = JSONObject()
                            .put("isMain", sess.role == "MAIN")
                            .put("allowUnpackHkmp", true)
                            .put("allowOpenHorseChests", sess.allowOpenHorseChests)
                            .put("skipCats", org.json.JSONArray())
                        wv.evaluateJavascript("window.__VLM_TOWN_CHORES_POLICY__=$policyJson;", null)
                        val autoScript = JsScripts.buildAutoPilotInjectScript(
                            context = applicationContext,
                            tabIndex = sess.tabIndex,
                            autoConfig = sess.autoConfig,
                            touchMs = 0L,
                            immediate = true
                        )
                        wv.evaluateJavascript(autoScript, null)
                        sess.autoInstalled = true
                        sess.lastAutoPushAt = now
                    } else if (now - sess.lastAutoPushAt > 45_000L) {
                        pushAutoToPage(sess, false)
                    }

                    if (now - sess.lastSnapshotAt >= 55_000L) {
                        sess.lastSnapshotAt = now
                        wv.evaluateJavascript("(function(){return window.__pcSnapshotStorage?window.__pcSnapshotStorage():null;})();") { raw ->
                            saveSnapshotFromEval(sess, raw)
                        }
                    }
                } else {
                    if (sess.currentStatus == "RUNNING") {
                        sess.currentStatus = "LOGGING_IN"
                        sess.autoInstalled = false
                    }
                    sess.currentPhase = phase.ifBlank { sess.currentPhase }
                    if (phase == "LOADING") {
                        sess.retryingSince = 0L
                        if (sess.loadingSince == 0L || (action.isNotBlank() && action != sess.lastLoadingAction)) {
                            sess.loadingSince = now
                            if (action.isNotBlank()) sess.lastLoadingAction = action
                        }
                        val loadBackoffs = longArrayOf(105_000L, 180_000L, 300_000L)
                        val loadWaitMs = loadBackoffs[sess.loadingReloadStreak.coerceAtMost(2)] + sess.tabIndex * 5_000L
                        if (!sess.isProtectedBattle(now) && now - sess.loadingSince >= loadWaitMs && now - sess.lastStuckReloadAt >= 90_000L) {
                            sess.lastStuckReloadAt = now
                            sess.loadingSince = now
                            sess.loadingReloadStreak++
                            sess.autoInstalled = false
                            sendBridgeLog(sess, "🔄 [${sess.username}] Tab kẹt LOADING > ${loadWaitMs / 1000}s (lần ${sess.loadingReloadStreak}) -> tự tải lại cửa sổ acc")
                            wv.reload()
                        }
                    } else if (phase == "RETRYING") {
                        sess.loadingSince = 0L
                        sess.lastLoadingAction = ""
                        if (sess.retryingSince == 0L) sess.retryingSince = now
                        val isRateOrRestart = Regex("429|quá nhanh|quá nhiều|serverRestartNotice|khởi động lại", RegexOption.IGNORE_CASE)
                            .containsMatchIn("$action $loginErr")
                        val retryBaseMs = 90_000L
                        val retryMult = longArrayOf(1L, 2L, 4L)[sess.retryingReloadStreak.coerceAtMost(2)]
                        val retryWaitMs = (retryBaseMs * retryMult).coerceAtMost(300_000L) + sess.tabIndex * 4_000L
                        val retryCooldownMs = 90_000L
                        if (!sess.isProtectedBattle(now) && now - sess.retryingSince >= retryWaitMs && now - sess.lastStuckReloadAt >= retryCooldownMs) {
                            sess.lastStuckReloadAt = now
                            sess.retryingSince = now
                            sess.retryingReloadStreak++
                            sess.autoInstalled = false
                            sendBridgeLog(sess, "🔌 [${sess.username}] Mất kết nối máy chủ (#h5lost / #sfRe > ${retryWaitMs / 1000}s, lần ${sess.retryingReloadStreak}) -> tự tải lại cửa sổ acc")
                            wv.reload()
                        }
                    } else {
                        sess.loadingSince = 0L
                        sess.lastLoadingAction = ""
                        sess.retryingSince = 0L
                    }
                }

                // Read JS heap estimate
                wv.evaluateJavascript(
                    "(function(){try{var p=window.performance&&performance.memory;return p?Math.round((p.usedJSHeapSize/1048576)*10)/10:0;}catch(e){return 0;}})();"
                ) { heapStr ->
                    val jsHeap = heapStr?.trim()?.toDoubleOrNull() ?: 0.0
                    val heapFinal = if (jsHeap > 0) jsHeap else {
                        val rt = Runtime.getRuntime()
                        ((rt.totalMemory() - rt.freeMemory()) / (1024.0 * 1024.0) * 10).toLong() / 10.0
                    }

                    sendEvent(SlotProtocol.EVT_STATUS, Bundle().apply {
                        putString(SlotProtocol.KEY_ACCOUNT_ID, sess.accountId)
                        putString(SlotProtocol.KEY_STATUS, sess.currentStatus)
                        putString(SlotProtocol.KEY_PHASE, sess.currentPhase)
                        putString(SlotProtocol.KEY_ERROR, if (phase == "IN_GAME") "" else loginErr)
                        putString(SlotProtocol.KEY_CHAR_NAME, detChar)
                        putLong(SlotProtocol.KEY_GOLD, gold)
                        putLong(SlotProtocol.KEY_KNB, knb)
                        putString(SlotProtocol.KEY_MAP_NAME, mapName)
                        if (phase != "IN_GAME" && action.isNotEmpty()) {
                            putString(SlotProtocol.KEY_ACTION_STATUS, action)
                        }
                        putBoolean(SlotProtocol.KEY_PROXY_DEAD, sess.proxyDead)
                        putString(SlotProtocol.KEY_STALL_ALERT, sess.stallAlert)
                        putDouble(SlotProtocol.KEY_HEAP_MB, heapFinal)
                        putBoolean(SlotProtocol.KEY_AUTO_INSTALLED, sess.autoInstalled)
                    })
                }

                // Soft reload guard: prefer non-disruptive in-place DOM GC when JS heap < 180 MB
                val reloadMs = sess.softReloadMin * 60_000L
                if (!sess.isProtectedBattle(now) && !sess.transferBusy && sess.lastReloadAt > 0L && (now - sess.lastReloadAt) >= (reloadMs + sess.softReloadOffsetMs)) {
                    val elapsedReload = now - sess.lastReloadAt
                    wv.evaluateJavascript("(function(){try{var p=window.performance&&performance.memory;return p?(p.usedJSHeapSize/1048576):0;}catch(e){return 0;}})();") { hStr ->
                        val curHeap = hStr?.trim()?.toDoubleOrNull() ?: 0.0
                        if (curHeap < 220.0) {
                            sess.lastReloadAt = System.currentTimeMillis()
                            try {
                                wv.evaluateJavascript("(function(){try{['chatLog','log','msgLog'].forEach(function(id){var el=document.getElementById(id);if(el&&el.children&&el.children.length>80){while(el.children.length>40)el.removeChild(el.firstChild);}});}catch(e){}})();", null)
                            } catch (_: Throwable) {}
                            return@evaluateJavascript
                        }
                        val deferCap = if (sess.softReloadDeferredUntil > 0L) sess.softReloadDeferredUntil else (now + 15 * 60_000L)
                        if (sess.inTowerMidBoss && now < deferCap) {
                            if (sess.softReloadDeferredUntil == 0L) sess.softReloadDeferredUntil = now + 15 * 60_000L
                            sess.lastReloadAt = now - (reloadMs - 2 * 60_000L).coerceAtLeast(0L)
                            return@evaluateJavascript
                        }
                        sess.softReloadDeferredUntil = 0L
                        evalAsyncJs(sess, "window.__pcQueryGame ? window.__pcQueryGame('f5', null, 3000) : null", 4000L) { f5Wrap ->
                            val f5Obj = f5Wrap?.optJSONObject("result")
                            if (f5Obj != null && !f5Obj.optBoolean("ok", true)) {
                                sess.lastReloadAt = System.currentTimeMillis() - (reloadMs - 5 * 60_000L).coerceAtLeast(0L)
                            } else {
                                sess.lastReloadAt = System.currentTimeMillis()
                                evalAsyncJs(sess, "window.__pcQueryGame ? window.__pcQueryGame('luu', null, 3000) : null", 4000L) {
                                    wv.evaluateJavascript("(function(){return window.__pcSnapshotStorage?window.__pcSnapshotStorage():null;})();") { raw ->
                                        saveSnapshotFromEval(sess, raw)
                                        sess.autoInstalled = false
                                        wv.reload()
                                    }
                                }
                            }
                        }
                    }
                }
            } finally {
                sess.pollBusy = false
            }
        }
    }

    private fun saveSnapshotFromEval(sess: AccountSession, raw: String?) {
        val clean = raw?.trim() ?: return
        if (clean.isEmpty() || clean == "null" || clean == "undefined") return
        val path = sess.snapshotPath
        if (path.isNotBlank()) {
            ioExecutor.submit {
                try {
                    val obj = stripVolatileKeys(JSONObject(clean))
                    sess.sessionSnapshot = obj
                    val f = File(path)
                    f.parentFile?.mkdirs()
                    val tmp = File(f.parentFile, "${f.name}.tmp")
                    tmp.writeText(obj.toString(), Charsets.UTF_8)
                    if (!tmp.renameTo(f)) {
                        f.writeText(obj.toString(), Charsets.UTF_8)
                        tmp.delete()
                    }
                } catch (_: Exception) {}
            }
            return
        }
        try {
            val obj = stripVolatileKeys(JSONObject(clean))
            sess.sessionSnapshot = obj
            val encoded = obj.toString()
            if (encoded.length < 131_072) {
                sendEvent(SlotProtocol.EVT_SNAPSHOT, Bundle().apply {
                    putString(SlotProtocol.KEY_ACCOUNT_ID, sess.accountId)
                    putString(SlotProtocol.KEY_SNAPSHOT, encoded)
                })
            }
        } catch (_: Exception) {}
    }

    private fun pushAutoToPage(sess: AccountSession, immediate: Boolean) {
        val wv = sess.webView ?: return
        if (!sess.isActive || sess.currentStatus != "RUNNING") return
        val policyJson = JSONObject()
            .put("isMain", sess.role == "MAIN")
            .put("allowUnpackHkmp", true)
            .put("allowOpenHorseChests", sess.allowOpenHorseChests)
            .put("skipCats", org.json.JSONArray())
        wv.evaluateJavascript("window.__VLM_TOWN_CHORES_POLICY__=$policyJson;", null)
        val script = JsScripts.buildPushAutoConfigScript(sess.autoConfig, 0L, immediate)
        wv.evaluateJavascript(script, null)
        sess.lastAutoPushAt = System.currentTimeMillis()
    }

    private fun runTransfer(sess: AccountSession?, b: Bundle) {
        val reqId = b.getString(SlotProtocol.KEY_REQUEST_ID, "")
        val targetMainChar = b.getString(SlotProtocol.KEY_TARGET_MAIN_CHAR, "")
        val tcStr = b.getString(SlotProtocol.KEY_TRANSFER_CONFIG, "")
        val isManual = b.getBoolean(SlotProtocol.KEY_MANUAL, false)
        val fallbackAccId = b.getString(SlotProtocol.KEY_ACCOUNT_ID, "")
        val tc = try {
            if (tcStr.isNotEmpty()) TransferConfig.fromJson(JSONObject(tcStr)) else TransferConfig()
        } catch (_: Exception) {
            TransferConfig()
        }
        val isAutoHuman = !isManual && tc.humanizeTransfer

        if (sess == null || !sess.isActive || sess.webView == null || sess.currentStatus != "RUNNING") {
            sendEvent(SlotProtocol.EVT_TRANSFER_RESULT, Bundle().apply {
                putString(SlotProtocol.KEY_REQUEST_ID, reqId)
                putString(SlotProtocol.KEY_ACCOUNT_ID, sess?.accountId ?: fallbackAccId)
                putString(SlotProtocol.KEY_PAYLOAD, JSONObject().apply {
                    put("ok", false)
                    put("error", "Tài khoản chưa sẵn sàng trong game")
                }.toString())
            })
            return
        }
        if (sess.transferBusy) {
            sendEvent(SlotProtocol.EVT_TRANSFER_RESULT, Bundle().apply {
                putString(SlotProtocol.KEY_REQUEST_ID, reqId)
                putString(SlotProtocol.KEY_ACCOUNT_ID, sess.accountId)
                putString(SlotProtocol.KEY_PAYLOAD, JSONObject().apply {
                    put("ok", false)
                    put("error", "Đang thực hiện dồn thư trên tab này...")
                }.toString())
            })
            return
        }
        sess.transferBusy = true

        val isMain = sess.role == "MAIN"
        if (isMain) {
            evalAsyncJs(sess, JsScripts.buildMainClaimMailScript(humanize = tc.humanizeTransfer), 35_000L) { claimWrap ->
                val claimRes = claimWrap?.optJSONObject("result")
                val claimed = claimRes?.optInt("claimed", 0) ?: 0
                if (targetMainChar.isEmpty()) {
                    sess.transferBusy = false
                    sendEvent(SlotProtocol.EVT_TRANSFER_RESULT, Bundle().apply {
                        putString(SlotProtocol.KEY_REQUEST_ID, reqId)
                        putString(SlotProtocol.KEY_ACCOUNT_ID, sess.accountId)
                        putString(SlotProtocol.KEY_PAYLOAD, JSONObject().apply {
                            put("ok", true)
                            put("claimed", claimed)
                            put("sentKnb", 0)
                            put("sentItems", 0)
                            put("note", "Main chỉ nhận thư")
                        }.toString())
                    })
                    return@evalAsyncJs
                }
                val pauseMs = if (isAutoHuman) (1500L + (Math.random() * 2500.0).toLong()) else 800L
                mainHandler.postDelayed({
                    runSendMailBatchLoop(sess, reqId, targetMainChar, tc, isAutoHuman, claimed, 0, 0L, 0, -1L, null)
                }, pauseMs)
            }
        } else {
            runSendMailBatchLoop(sess, reqId, targetMainChar, tc, isAutoHuman, 0, 0, 0L, 0, -1L, null)
        }
    }

    private fun runSendMailBatchLoop(
        sess: AccountSession,
        reqId: String,
        targetChar: String,
        tc: TransferConfig,
        isAutoHuman: Boolean,
        claimed: Int,
        batchIdx: Int,
        accKnb: Long,
        accItems: Int,
        knbAfter: Long,
        lastErr: String?
    ) {
        val maxBatches = if (isAutoHuman) 2 else 5
        if (!sess.isActive || batchIdx >= maxBatches) {
            sess.transferBusy = false
            sendTransferFinal(sess.accountId, reqId, claimed, accKnb, accItems, knbAfter, lastErr)
            return
        }
        val batchMaxItems = if (isAutoHuman) (3 + (Math.random() * 5.0).toInt()) else 10
        val script = JsScripts.buildCloneSendMailScript(
            targetMainCharName = targetChar,
            keepKnb = tc.keepKnb,
            sendKnbThreshold = tc.sendKnbThreshold,
            categories = tc.categories,
            note = JsScripts.pickHumanMailNote(),
            humanize = isAutoHuman,
            maxItems = batchMaxItems
        )
        evalAsyncJs(sess, script, 35_000L) { wrap ->
            val res = wrap?.optJSONObject("result")
            if (res == null || !res.optBoolean("ok", false)) {
                sess.transferBusy = false
                val err = res?.optString("error", "") ?: wrap?.optString("error", "") ?: "Gửi thư thất bại"
                sendTransferFinal(sess.accountId, reqId, claimed, accKnb, accItems, knbAfter, err)
                return@evalAsyncJs
            }
            if (res.optBoolean("skipped", false)) {
                sess.transferBusy = false
                val ka = if (res.has("knbAfter")) res.optLong("knbAfter", knbAfter) else knbAfter
                sendTransferFinal(sess.accountId, reqId, claimed, accKnb, accItems, ka, null)
                return@evalAsyncJs
            }
            val sKnb = res.optLong("sentKnb", 0L)
            val sItems = res.optInt("sentItems", 0)
            val ka = if (res.has("knbAfter")) res.optLong("knbAfter", knbAfter) else knbAfter
            val newKnb = accKnb + sKnb
            val newItems = accItems + sItems
            if (sItems < batchMaxItems) {
                sess.transferBusy = false
                sendTransferFinal(sess.accountId, reqId, claimed, newKnb, newItems, ka, null)
            } else {
                val delayMs = if (isAutoHuman) (4000L + (Math.random() * 7000.0).toLong()) else 800L
                mainHandler.postDelayed({
                    runSendMailBatchLoop(sess, reqId, targetChar, tc, isAutoHuman, claimed, batchIdx + 1, newKnb, newItems, ka, null)
                }, delayMs)
            }
        }
    }

    private fun sendTransferFinal(
        accountId: String,
        reqId: String,
        claimed: Int,
        totalKnb: Long,
        totalItems: Int,
        knbAfter: Long,
        errorMsg: String?
    ) {
        val ok = totalKnb > 0 || totalItems > 0 || errorMsg.isNullOrBlank()
        val payload = JSONObject().apply {
            put("ok", ok)
            put("claimed", claimed)
            put("sentKnb", totalKnb)
            put("sentItems", totalItems)
            put("knbAfter", knbAfter)
            if (!errorMsg.isNullOrBlank()) put("error", errorMsg)
        }
        sendEvent(SlotProtocol.EVT_TRANSFER_RESULT, Bundle().apply {
            putString(SlotProtocol.KEY_REQUEST_ID, reqId)
            putString(SlotProtocol.KEY_ACCOUNT_ID, accountId)
            putString(SlotProtocol.KEY_PAYLOAD, payload.toString())
        })
    }

    private fun runClaimMail(sess: AccountSession?, fallbackAccId: String, reqId: String) {
        if (sess == null || !sess.isActive || sess.webView == null || sess.currentStatus != "RUNNING") {
            sendEvent(SlotProtocol.EVT_CLAIM_RESULT, Bundle().apply {
                putString(SlotProtocol.KEY_REQUEST_ID, reqId)
                putString(SlotProtocol.KEY_ACCOUNT_ID, sess?.accountId ?: fallbackAccId)
                putString(SlotProtocol.KEY_PAYLOAD, """{"ok":false,"claimed":0}""")
            })
            return
        }
        evalAsyncJs(sess, JsScripts.buildMainClaimMailScript(), 25_000L) { wrap ->
            val res = wrap?.optJSONObject("result") ?: JSONObject("""{"ok":false,"claimed":0}""")
            sendEvent(SlotProtocol.EVT_CLAIM_RESULT, Bundle().apply {
                putString(SlotProtocol.KEY_REQUEST_ID, reqId)
                putString(SlotProtocol.KEY_ACCOUNT_ID, sess.accountId)
                putString(SlotProtocol.KEY_PAYLOAD, res.toString())
            })
        }
    }

    private fun runVuotAiAction(sess: AccountSession?, fallbackAccId: String, b: Bundle) {
        val reqId = b.getString(SlotProtocol.KEY_REQUEST_ID, "")
        val op = b.getString(SlotProtocol.KEY_VUOT_AI_OP, "snapshot")
        val rawPayload = b.getString(SlotProtocol.KEY_VUOT_AI_PAYLOAD, "{}")
        if (sess == null || !sess.isActive || sess.webView == null || sess.currentStatus != "RUNNING") {
            sendEvent(SlotProtocol.EVT_VUOT_AI_RESULT, Bundle().apply {
                putString(SlotProtocol.KEY_REQUEST_ID, reqId)
                putString(SlotProtocol.KEY_ACCOUNT_ID, sess?.accountId ?: fallbackAccId)
                putString(SlotProtocol.KEY_PAYLOAD, """{"ok":false,"error":"offline"}""")
            })
            return
        }
        if (op in setOf("openRoom", "joinRoom", "leaveInstances", "setCfg")) {
            sess.protectedUntil = maxOf(sess.protectedUntil, System.currentTimeMillis() + 5 * 60_000L)
            sess.webView?.let { applyRendererPriority(sess, it) }
        }
        val payloadObj = try { JSONObject(rawPayload) } catch (_: Exception) { JSONObject() }
        val jsExpr = when (op) {
            "setCfg" -> "window.__VLM_VUOT_AI__ ? window.__VLM_VUOT_AI__.setCfg(${payloadObj}) : {ok:false,error:'no_bridge'}"
            "leaveInstances" -> "window.__VLM_VUOT_AI__ ? window.__VLM_VUOT_AI__.leaveInstances() : {ok:false,error:'no_bridge'}"
            "clearHold" -> "window.__VLM_VUOT_AI__ && window.__VLM_VUOT_AI__.clearHold ? window.__VLM_VUOT_AI__.clearHold() : {ok:true}"
            "refreshNative" -> "window.__VLM_VUOT_AI__ ? await window.__VLM_VUOT_AI__.refreshNative() : {ok:false,error:'no_bridge'}"
            "dailyReport" -> "window.__VLM_DAILY_REPORT__ ? await window.__VLM_DAILY_REPORT__.fetch(${payloadObj.optBoolean("force", false)}) : {ok:false,error:'no_bridge'}"
            "openRoom" -> "window.__VLM_VUOT_AI__ ? await window.__VLM_VUOT_AI__.openRoom(${payloadObj.optBoolean("private", true)}, ${payloadObj.optBoolean("pay", false)}) : {ok:false,error:'no_bridge'}"
            "joinRoom" -> "window.__VLM_VUOT_AI__ ? await window.__VLM_VUOT_AI__.joinRoom(${JSONObject.quote(payloadObj.optString("code", ""))}, ${payloadObj.optBoolean("pay", false)}) : {ok:false,error:'no_bridge'}"
            "startRoom" -> "window.__VLM_VUOT_AI__ ? await window.__VLM_VUOT_AI__.startRoom() : {ok:false,error:'no_bridge'}"
            "leaveRoom" -> "window.__VLM_VUOT_AI__ ? await window.__VLM_VUOT_AI__.leaveRoom() : {ok:false,error:'no_bridge'}"
            "claimXp" -> "window.__VLM_VUOT_AI__ ? await window.__VLM_VUOT_AI__.claimXp() : {ok:false,error:'no_bridge'}"
            "openChests" -> "window.__VLM_VUOT_AI__ ? await window.__VLM_VUOT_AI__.openChests(${payloadObj.optInt("count", 1)}, ${payloadObj.optInt("maxExpPctPerDay", 95)}) : {ok:false,error:'no_bridge'}"
            "unlockAndCollectValuables" -> "window.__VLM_VUOT_AI__ && window.__VLM_VUOT_AI__.unlockAndCollectValuables ? await window.__VLM_VUOT_AI__.unlockAndCollectValuables(${payloadObj}) : {ok:false,unlockedCount:0,transferableUids:[],error:'no_bridge'}"
            "getGoldSetPieceSnapshot" -> "window.__VLM_GAME_ACTIONS__ && window.__VLM_GAME_ACTIONS__.getGoldSetPieceSnapshot ? await window.__VLM_GAME_ACTIONS__.getGoldSetPieceSnapshot() : {ok:false,pieces:[],error:'no_bridge'}"
            "sendItemMail" -> "window.__VLM_EXTRAS__ && window.__VLM_EXTRAS__.sendMail ? await window.__VLM_EXTRAS__.sendMail(${payloadObj}) : {ok:false,error:'no_bridge'}"
            "claimAllMail" -> {
                val keepInTown = payloadObj.optBoolean("keepInTown", false)
                val optsJson = JSONObject().put("keepInTown", keepInTown)
                "window.__VLM_EXTRAS__ && window.__VLM_EXTRAS__.claimAllMail ? await window.__VLM_EXTRAS__.claimAllMail($optsJson) : {ok:false,error:'no_bridge'}"
            }
            "openHorseChests" -> "window.__VLM_EXTRAS__ && window.__VLM_EXTRAS__.openHorseChests ? await window.__VLM_EXTRAS__.openHorseChests() : {ok:false,opened:0,error:'no_bridge'}"
            "sellSpareHorses" -> "window.__VLM_EXTRAS__ && window.__VLM_EXTRAS__.sellSpareHorses ? await window.__VLM_EXTRAS__.sellSpareHorses(${payloadObj.optJSONArray("uids") ?: org.json.JSONArray()}) : {ok:false,sold:0,error:'no_bridge'}"
            "horseSnapshot" -> "(async function(){if(!window.__VLM_EXTRAS__||!window.__VLM_EXTRAS__.getHorseSnapshot)return {ok:false,error:'no_bridge'};try{if(window.__VLM_EXTRAS__.stashNewHorses)await window.__VLM_EXTRAS__.stashNewHorses();}catch(_){}return window.__VLM_EXTRAS__.getHorseSnapshot();})()"
            "sendHorseMail" -> {
                val keepInTown = payloadObj.optBoolean("keepInTown", false)
                val cleanBody = JSONObject(payloadObj.toString()).apply { remove("keepInTown") }
                val optsJson = JSONObject().put("keepInTown", keepInTown)
                "window.__VLM_EXTRAS__ && window.__VLM_EXTRAS__.sendMail ? await window.__VLM_EXTRAS__.sendMail($cleanBody, $optsJson) : {ok:false,error:'no_bridge'}"
            }
            "claimHorseMail" -> "(async function(){const r=await (${JsScripts.buildMainClaimMailScript(humanize = true, maxPerCall = 10)});try{if(window.__VLM_EXTRAS__&&window.__VLM_EXTRAS__.stashNewHorses)await window.__VLM_EXTRAS__.stashNewHorses();}catch(_){}return {ok:true,claim:r};})()"
            "hkmpSnapshot" -> "window.__VLM_EXTRAS__ && window.__VLM_EXTRAS__.getHkmpShardSnapshot ? await window.__VLM_EXTRAS__.getHkmpShardSnapshot() : {ok:false,error:'no_bridge'}"
            "packHkmpShards" -> {
                val optsJson = JSONObject().put("keepInTown", payloadObj.optBoolean("keepInTown", true))
                "window.__VLM_EXTRAS__ && window.__VLM_EXTRAS__.packHkmpShards ? await window.__VLM_EXTRAS__.packHkmpShards(${payloadObj.optJSONArray("items") ?: org.json.JSONArray()}, $optsJson) : {ok:false,error:'no_bridge',packed:[],uids:[]}"
            }
            "unpackHkmpShards" -> {
                val optsJson = JSONObject().apply {
                    if (payloadObj.has("uids")) put("uids", payloadObj.optJSONArray("uids"))
                    if (payloadObj.has("keepInTown")) put("keepInTown", payloadObj.optBoolean("keepInTown", false))
                    put("skipChores", true)
                }
                "window.__VLM_EXTRAS__ && window.__VLM_EXTRAS__.unpackHkmpShards ? await window.__VLM_EXTRAS__.unpackHkmpShards($optsJson) : {ok:false,unpackedPacks:0,unpackedShards:0,items:[],error:'no_bridge'}"
            }
            "claimMainHkmpMail" -> {
                val skipUnpack = payloadObj.optBoolean("skipUnpack", false)
                val uOpts = JSONObject().apply {
                    if (payloadObj.has("uids")) put("uids", payloadObj.optJSONArray("uids"))
                    put("keepInTown", false)
                    put("skipChores", true)
                }
                "(async function(){const r=(window.__VLM_EXTRAS__&&window.__VLM_EXTRAS__.claimAllMail)?await window.__VLM_EXTRAS__.claimAllMail({maxPerCall:20,keepInTown:true,skipChores:true}):await (${JsScripts.buildMainClaimMailScript(humanize = false, maxPerCall = 20)});let u={ok:true,unpackedPacks:0,unpackedShards:0,items:[]};if(!$skipUnpack){try{if(window.__VLM_EXTRAS__&&window.__VLM_EXTRAS__.unpackHkmpShards)u=await window.__VLM_EXTRAS__.unpackHkmpShards($uOpts);}catch(_){}}return {ok:true,claim:r,unpack:u};})()"
            }
            "releaseTownHold" -> "window.__VLM_TOWN_RUNNER__ && window.__VLM_TOWN_RUNNER__.releaseTownHold ? await window.__VLM_TOWN_RUNNER__.releaseTownHold() : {ok:true}"
            "exchangeGoldSets" -> {
                val setArr = payloadObj.optJSONArray("setIds") ?: org.json.JSONArray()
                "(async function(){const a=window.__VLM_GAME_ACTIONS__;if(!a||!a.exchangeGoldSets)return {ok:false,error:'no_bridge'};const work=()=>a.exchangeGoldSets($setArr);if(window.__VLM_TOWN_RUNNER__&&typeof window.__VLM_TOWN_RUNNER__.run==='function')return await window.__VLM_TOWN_RUNNER__.run(work,{maxWaitMs:12000});return await work();})()"
            }
            else -> "window.__VLM_VUOT_AI__ ? await window.__VLM_VUOT_AI__.getSnapshot() : {ok:false,error:'no_bridge'}"
        }
        val js = "(async function(){try{return $jsExpr;}catch(e){return {ok:false,error:String(e)};}})();"
        val opTimeoutMs = if (op == "openRoom" || op == "joinRoom") 32_000L else 25_000L
        evalAsyncJs(sess, js, opTimeoutMs) { wrap ->
            val res = wrap?.optJSONObject("result") ?: JSONObject("""{"ok":false,"error":"timeout"}""")
            sendEvent(SlotProtocol.EVT_VUOT_AI_RESULT, Bundle().apply {
                putString(SlotProtocol.KEY_REQUEST_ID, reqId)
                putString(SlotProtocol.KEY_ACCOUNT_ID, sess.accountId)
                putString(SlotProtocol.KEY_PAYLOAD, res.toString())
            })
        }
    }

    private fun runScanCharName(sess: AccountSession?, fallbackAccId: String, reqId: String) {
        if (sess == null || !sess.isActive || sess.webView == null || sess.currentStatus != "RUNNING") {
            sendEvent(SlotProtocol.EVT_SCAN_NAME_RESULT, Bundle().apply {
                putString(SlotProtocol.KEY_REQUEST_ID, reqId)
                putString(SlotProtocol.KEY_ACCOUNT_ID, sess?.accountId ?: fallbackAccId)
                putString(SlotProtocol.KEY_CHAR_NAME, "")
            })
            return
        }
        evalAsyncJs(sess, JsScripts.buildScanCharNameScript(), 10_000L) { wrap ->
            val found = wrap?.optJSONObject("result")?.optString("charName", "") ?: ""
            sendEvent(SlotProtocol.EVT_SCAN_NAME_RESULT, Bundle().apply {
                putString(SlotProtocol.KEY_REQUEST_ID, reqId)
                putString(SlotProtocol.KEY_ACCOUNT_ID, sess.accountId)
                putString(SlotProtocol.KEY_CHAR_NAME, found)
            })
        }
    }

    private fun exportInspectSession(sess: AccountSession?, fallbackAccId: String, reqId: String) {
        if (sess == null) {
            sendEvent(SlotProtocol.EVT_INSPECT_SESSION, Bundle().apply {
                putString(SlotProtocol.KEY_REQUEST_ID, reqId)
                putString(SlotProtocol.KEY_ACCOUNT_ID, fallbackAccId)
                putString(SlotProtocol.KEY_COOKIES, "")
                putString(SlotProtocol.KEY_LOCAL_JSON, "{}")
                putString(SlotProtocol.KEY_SESSION_JSON, "{}")
            })
            return
        }
        val wv = sess.webView
        val cookies = try {
            sess.cookieManager().getCookie(sess.gameUrl) ?: ""
        } catch (_: Exception) {
            ""
        }
        if (wv == null || !sess.isActive) {
            sendEvent(SlotProtocol.EVT_INSPECT_SESSION, Bundle().apply {
                putString(SlotProtocol.KEY_REQUEST_ID, reqId)
                putString(SlotProtocol.KEY_ACCOUNT_ID, sess.accountId)
                putString(SlotProtocol.KEY_COOKIES, cookies)
                putString(SlotProtocol.KEY_LOCAL_JSON, sess.sessionSnapshot?.toString() ?: "{}")
                putString(SlotProtocol.KEY_SESSION_JSON, "{}")
            })
            return
        }
        wv.evaluateJavascript(
            "(function(){var l={},s={};try{for(var i=0;i<localStorage.length;i++){var k=localStorage.key(i);if(k)l[k]=localStorage.getItem(k);}}catch(e){}try{for(var j=0;j<sessionStorage.length;j++){var sk=sessionStorage.key(j);if(sk)s[sk]=sessionStorage.getItem(sk);}}catch(e2){}return JSON.stringify({l:l,s:s});})();"
        ) { raw ->
            var localJson = sess.sessionSnapshot?.toString() ?: "{}"
            var sessJson = "{}"
            try {
                val decodedStr = if (raw != null && raw.startsWith("\"")) JSONObject("{\"v\":$raw}").getString("v") else raw
                if (!decodedStr.isNullOrBlank()) {
                    val obj = JSONObject(decodedStr)
                    obj.optJSONObject("l")?.let { localJson = it.toString() }
                    obj.optJSONObject("s")?.let { sessJson = it.toString() }
                }
            } catch (_: Exception) {}
            sendEvent(SlotProtocol.EVT_INSPECT_SESSION, Bundle().apply {
                putString(SlotProtocol.KEY_REQUEST_ID, reqId)
                putString(SlotProtocol.KEY_ACCOUNT_ID, sess.accountId)
                putString(SlotProtocol.KEY_COOKIES, cookies)
                putString(SlotProtocol.KEY_LOCAL_JSON, localJson)
                putString(SlotProtocol.KEY_SESSION_JSON, sessJson)
            })
        }
    }

    private fun freeRamNow(accountId: String = "", clearCache: Boolean = true) {
        val targets = if (accountId.isNotEmpty()) {
            listOfNotNull(sessions[accountId])
        } else {
            sessions.values.toList()
        }
        for (sess in targets) {
            sess.webView?.let { wv ->
                if (clearCache && sess.currentPhase == "IN_GAME") {
                    wv.clearCache(false)
                }
                wv.evaluateJavascript(
                    "(function(){try{if(window.__pcTrimDom)window.__pcTrimDom();if(window.gc)window.gc();}catch(e){}})();",
                    null
                )
            }
        }
        System.gc()
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW) {
            val aggressive = level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL ||
                level == ComponentCallbacks2.TRIM_MEMORY_COMPLETE
            freeRamNow("", clearCache = aggressive)
        }
    }

    private fun stopSession(
        session: AccountSession?,
        gracefulLogout: Boolean,
        enableUyThac: Boolean,
        requestId: String,
        fallbackAccountId: String
    ) {
        if (session == null) {
            sendEvent(SlotProtocol.EVT_STOPPED, Bundle().apply {
                putString(SlotProtocol.KEY_REQUEST_ID, requestId)
                putString(SlotProtocol.KEY_ACCOUNT_ID, fallbackAccountId)
                putBoolean(SlotProtocol.KEY_GRACEFUL_LOGOUT, gracefulLogout)
                putBoolean(SlotProtocol.KEY_UY_THAC_STARTED, false)
            })
            return
        }
        val wv = session.webView
        if (wv == null) {
            finishStop(session, gracefulLogout, false, requestId)
            return
        }
        evalAsyncJs(session, "window.__pcQueryGame ? window.__pcQueryGame('luu', null, 2500) : null", 3000L) {
            wv.evaluateJavascript("(function(){return window.__pcSnapshotStorage?window.__pcSnapshotStorage():null;})();") { raw ->
                saveSnapshotFromEval(session, raw)
                if (gracefulLogout) {
                    evalAsyncJs(session, JsScripts.buildCleanLogoutScript(enableUyThac), 5500L) { resJson ->
                        val uyStarted = resJson?.optBoolean("uyThac", false) == true
                        finishStop(session, true, uyStarted, requestId)
                    }
                } else {
                    finishStop(session, false, false, requestId)
                }
            }
        }
    }

    private fun finishStop(sess: AccountSession, gracefulLogout: Boolean, uyThacStarted: Boolean, requestId: String) {
        sess.isActive = false
        sess.pollBusy = false
        sess.transferBusy = false
        sess.autoInstalled = false
        sess.currentStatus = "STOPPED"
        sess.currentPhase = "OFFLINE"
        mainHandler.removeCallbacks(sess.pollRunnable)
        destroyWebView(sess)
        clearBrowserDataAsync(sess) {}
        sessions.remove(sess.accountId)
        System.gc()
        sendEvent(SlotProtocol.EVT_STOPPED, Bundle().apply {
            putString(SlotProtocol.KEY_REQUEST_ID, requestId)
            putString(SlotProtocol.KEY_ACCOUNT_ID, sess.accountId)
            putBoolean(SlotProtocol.KEY_GRACEFUL_LOGOUT, gracefulLogout)
            putBoolean(SlotProtocol.KEY_UY_THAC_STARTED, uyThacStarted)
        })
    }

    private fun applyRenderMode(sess: AccountSession, activeVisible: Boolean, fpsMs: Int, lightCanvas: Boolean, paneWidthDp: Int = 0) {
        sess.activeVisible = activeVisible
        sess.fpsMs = fpsMs.coerceIn(16, 500)
        sess.lightCanvas = lightCanvas
        val wv = sess.webView ?: return
        (wv as? KeepAliveWebView)?.keepAliveInBackground = !activeVisible
        try {
            applyRendererPriority(sess, wv)
            if (activeVisible) wv.onResume()
            val effectiveFpsMs = if (!activeVisible && sess.isProtectedBattle()) minOf(sess.fpsMs, 100) else sess.fpsMs
            wv.evaluateJavascript(
                "try{window.__pcSetRenderMode&&window.__pcSetRenderMode($activeVisible,$effectiveFpsMs,$lightCanvas,$paneWidthDp);}catch(e){}",
                null
            )
        } catch (_: Throwable) {}
    }

    private fun attachSurface(sess: AccountSession?, b: Bundle) {
        if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.R) return
        if (sess == null) return
        val wv = sess.webView
        val hostToken = b.getBinder(SlotProtocol.KEY_HOST_TOKEN) ?: return
        val displayId = b.getInt(SlotProtocol.KEY_DISPLAY_ID, android.view.Display.DEFAULT_DISPLAY)
        val w = b.getInt(SlotProtocol.KEY_WIDTH, 1080).coerceAtLeast(180)
        val h = b.getInt(SlotProtocol.KEY_HEIGHT, 1600).coerceAtLeast(180)
        val fpsMs = b.getInt(SlotProtocol.KEY_FPS_MS, 33).coerceIn(16, 500)
        val lightCanvas = b.getBoolean(SlotProtocol.KEY_LIGHT_CANVAS, false)
        val paneWidthDp = b.getInt(SlotProtocol.KEY_PANE_WIDTH_DP, 0)
        val surfaceGen = b.getInt(SlotProtocol.KEY_SURFACE_GEN, 0)
        val viewMode = b.getInt(SlotProtocol.KEY_VIEW_MODE, 1)
        sess.lastAttachedSurface = Bundle(b)
        if (wv == null) {
            sess.pendingSurface = Bundle(b)
            return
        }
        try {
            val density = resources.displayMetrics.density.coerceAtLeast(1f)
            val scale = if (viewMode == 1) {
                1f
            } else {
                val minWpx = 390f * density
                val minHpx = 660f * density
                minOf(1f, w.toFloat() / minWpx, h.toFloat() / minHpx).coerceIn(0.28f, 1f)
            }
            val maxGameWpx = kotlin.math.round(520f * density).toInt()
            val vw = if (scale >= 0.999f) w else kotlin.math.round(w / scale).toInt().coerceAtMost(maxOf(w, maxGameWpx)).coerceAtLeast(180)
            val vh = if (scale >= 0.999f) h else kotlin.math.round(h / scale).toInt().coerceAtLeast(h)
            val tx = if (scale >= 0.999f) 0f else ((w - vw * scale) / 2f).coerceAtLeast(0f)

            val existingHost = sess.surfaceHost as? android.view.SurfaceControlViewHost
            val existingContainer = sess.surfaceContainer
            if (existingHost != null && existingContainer != null && sess.surfaceHostToken === hostToken && surfaceGen > 0 && sess.lastSurfaceGen == surfaceGen) {
                wv.pivotX = 0f
                wv.pivotY = 0f
                wv.scaleX = scale
                wv.scaleY = scale
                wv.translationX = tx
                if (sess.lastSurfaceW != w || sess.lastSurfaceH != h || wv.width != vw || wv.height != vh) {
                    existingContainer.layoutParams = android.widget.FrameLayout.LayoutParams(w, h)
                    wv.layoutParams = android.widget.FrameLayout.LayoutParams(vw, vh)
                    existingHost.relayout(w, h)
                    existingContainer.requestLayout()
                    wv.requestLayout()
                    sess.lastSurfaceW = w
                    sess.lastSurfaceH = h
                }
                applyRenderMode(sess, true, fpsMs, lightCanvas, paneWidthDp)
                val pkg = existingHost.surfacePackage ?: return
                sendEvent(SlotProtocol.EVT_SURFACE_PACKAGE, Bundle().apply {
                    putString(SlotProtocol.KEY_ACCOUNT_ID, sess.accountId)
                    putParcelable(SlotProtocol.KEY_SURFACE_PACKAGE, pkg)
                    putInt(SlotProtocol.KEY_WIDTH, w)
                    putInt(SlotProtocol.KEY_HEIGHT, h)
                })
                return
            }

            // Detach from any previous SurfaceControlViewHost without destroying WebView
            (wv.parent as? android.view.ViewGroup)?.removeView(wv)
            existingHost?.release()
            sess.surfaceHost = null
            sess.surfaceContainer = null
            sess.surfaceHostToken = null

            val dm = getSystemService(android.content.Context.DISPLAY_SERVICE) as android.hardware.display.DisplayManager
            val display = dm.getDisplay(displayId) ?: dm.getDisplay(android.view.Display.DEFAULT_DISPLAY) ?: return
            val hostCtx = android.view.ContextThemeWrapper(
                applicationContext.createDisplayContext(display),
                com.volam.cloneandroid.R.style.Theme_CloneAndroid
            )
            val host = android.view.SurfaceControlViewHost(hostCtx, display, hostToken)
            val container = android.widget.FrameLayout(hostCtx).apply {
                clipChildren = true
                clipToPadding = true
                setBackgroundColor(android.graphics.Color.parseColor("#0d1117"))
                layoutParams = android.widget.FrameLayout.LayoutParams(w, h)
            }
            wv.pivotX = 0f
            wv.pivotY = 0f
            wv.scaleX = scale
            wv.scaleY = scale
            wv.translationX = tx
            wv.layoutParams = android.widget.FrameLayout.LayoutParams(vw, vh)
            container.addView(wv)
            container.measure(
                View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY)
            )
            container.layout(0, 0, w, h)
            host.setView(container, w, h)
            sess.surfaceHost = host
            sess.surfaceContainer = container
            sess.surfaceHostToken = hostToken
            sess.lastSurfaceW = w
            sess.lastSurfaceH = h
            sess.lastSurfaceGen = surfaceGen
            sess.pendingSurface = null
            applyRenderMode(sess, true, fpsMs, lightCanvas, paneWidthDp)
            val pkg = host.surfacePackage ?: return
            sendEvent(SlotProtocol.EVT_SURFACE_PACKAGE, Bundle().apply {
                putString(SlotProtocol.KEY_ACCOUNT_ID, sess.accountId)
                putParcelable(SlotProtocol.KEY_SURFACE_PACKAGE, pkg)
                putInt(SlotProtocol.KEY_WIDTH, w)
                putInt(SlotProtocol.KEY_HEIGHT, h)
            })
        } catch (err: Throwable) {
            sendBridgeLog(sess, "⚠️ [${sess.username}] Lỗi gắn Surface trực tiếp: ${err.message}")
        }
    }

    private fun dispatchTouch(sess: AccountSession?, b: Bundle) {
        val ev: MotionEvent? = try {
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
                b.getParcelable(SlotProtocol.KEY_MOTION_EVENT, MotionEvent::class.java)
            } else {
                @Suppress("DEPRECATION")
                b.getParcelable(SlotProtocol.KEY_MOTION_EVENT)
            }
        } catch (_: Throwable) {
            null
        }
        if (ev == null) return
        try {
            (sess?.surfaceContainer ?: sess?.webView)?.dispatchTouchEvent(ev)
        } catch (_: Throwable) {
        } finally {
            try { ev.recycle() } catch (_: Throwable) {}
        }
    }

    private fun commitInputText(sess: AccountSession?, b: Bundle) {
        val wv = sess?.webView ?: return
        val text = b.getString(SlotProtocol.KEY_INPUT_TEXT, "") ?: ""
        val submit = b.getBoolean(SlotProtocol.KEY_INPUT_SUBMIT, false)
        val qText = JSONObject.quote(text)
        val js = """
            (function(){
              try {
                var el = window.__vlmActiveInput;
                if (!el || !el.isConnected) return false;
                var val = $qText;
                var tag = String(el.tagName || '').toUpperCase();
                var proto = tag === 'TEXTAREA'
                  ? (window.HTMLTextAreaElement && HTMLTextAreaElement.prototype)
                  : (window.HTMLInputElement && HTMLInputElement.prototype);
                var desc = proto ? Object.getOwnPropertyDescriptor(proto, 'value') : null;
                if (desc && desc.set) desc.set.call(el, val);
                else el.value = val;
                el.dispatchEvent(new Event('input', { bubbles: true }));
                el.dispatchEvent(new Event('change', { bubbles: true }));
                if ($submit) {
                  var kd = { key: 'Enter', code: 'Enter', keyCode: 13, which: 13, bubbles: true, cancelable: true };
                  el.dispatchEvent(new KeyboardEvent('keydown', kd));
                  el.dispatchEvent(new KeyboardEvent('keypress', kd));
                  el.dispatchEvent(new KeyboardEvent('keyup', kd));
                  if (el.form && typeof el.form.requestSubmit === 'function') el.form.requestSubmit();
                  else if (el.form) el.form.dispatchEvent(new Event('submit', { bubbles: true, cancelable: true }));
                }
                return true;
              } catch (e) { return false; }
            })();
        """.trimIndent()
        try {
            wv.evaluateJavascript(js, null)
        } catch (_: Throwable) {}
    }

    private fun detachSurface(sess: AccountSession?) {
        if (sess == null) return
        if (sess.surfaceHost == null && !sess.activeVisible) return
        try {
            sess.webView?.let { wv ->
                wv.scaleX = 1f
                wv.scaleY = 1f
                wv.translationX = 0f
                (wv.parent as? android.view.ViewGroup)?.removeView(wv)
            }
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R) {
                (sess.surfaceHost as? android.view.SurfaceControlViewHost)?.release()
            }
        } catch (_: Throwable) {}
        sess.surfaceHost = null
        sess.surfaceContainer = null
        sess.surfaceHostToken = null
        sess.lastSurfaceW = 0
        sess.lastSurfaceH = 0
        sess.lastSurfaceGen = 0
        sess.pendingSurface = null
        sess.webView?.let { wv ->
            try {
                wv.onResume()
                wv.resumeTimers()
                if (wv.width == 0 || wv.height == 0) {
                    val wSpec = android.view.View.MeasureSpec.makeMeasureSpec(360, android.view.View.MeasureSpec.EXACTLY)
                    val hSpec = android.view.View.MeasureSpec.makeMeasureSpec(640, android.view.View.MeasureSpec.EXACTLY)
                    wv.measure(wSpec, hSpec)
                    wv.layout(0, 0, 360, 640)
                }
            } catch (_: Throwable) {}
        }
        applyRenderMode(sess, false, 450, true, 0)
    }

    private fun destroyWebView(sess: AccountSession) {
        detachSurface(sess)
        sess.webView?.let { wv ->
            try {
                wv.evaluateJavascript("try{window.localGameStorage&&window.localGameStorage.flush&&window.localGameStorage.flush();}catch(e){}", null)
                wv.stopLoading()
                wv.loadUrl("about:blank")
                wv.clearHistory()
                wv.removeAllViews()
                wv.destroy()
            } catch (_: Throwable) {}
        }
        sess.webView = null
    }

    private fun clearBrowserDataAsync(sess: AccountSession, onDone: () -> Unit) {
        // Avoid wiping shared default CookieManager/WebStorage if multi-profile failed and another session shares this process
        if (sess.profile == null && sessions.size > 1) {
            onDone()
            return
        }
        try {
            sess.webStorage().deleteAllData()
        } catch (_: Throwable) {}
        var fired = false
        val finishOnce = Runnable {
            if (fired) return@Runnable
            fired = true
            try { sess.cookieManager().flush() } catch (_: Throwable) {}
            onDone()
        }
        mainHandler.postDelayed(finishOnce, 1500L)
        try {
            val cm = sess.cookieManager()
            cm.removeAllCookies {
                mainHandler.removeCallbacks(finishOnce)
                mainHandler.post(finishOnce)
            }
        } catch (_: Throwable) {
            mainHandler.removeCallbacks(finishOnce)
            mainHandler.post(finishOnce)
        }
    }

    private fun sendEvent(what: Int, data: Bundle) {
        val target = replyTo ?: return
        try {
            val m = Message.obtain(null, what)
            m.data = data
            target.send(m)
        } catch (_: Throwable) {}
    }

    override fun onDestroy() {
        mainHandler.removeCallbacksAndMessages(null)
        pendingAsync.clear()
        sessions.values.toList().forEach { sess ->
            sess.isActive = false
            destroyWebView(sess)
        }
        sessions.clear()
        ioExecutor.shutdownNow()
        super.onDestroy()
    }
}
