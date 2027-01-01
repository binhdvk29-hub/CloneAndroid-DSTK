package com.volam.cloneandroid.ui

import android.annotation.SuppressLint
import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.HttpAuthHandler
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.webkit.ProxyConfig
import androidx.webkit.ProxyController
import androidx.webkit.WebViewFeature
import com.volam.cloneandroid.data.AutoConfig
import com.volam.cloneandroid.data.DEFAULT_GAME_URL
import com.volam.cloneandroid.inject.GamePatcher
import com.volam.cloneandroid.inject.JsScripts
import org.json.JSONObject

class InspectActivity : Activity() {

    companion object {
        const val ACTION_INSPECT_CLOSED = "com.volam.cloneandroid.dstk.ACTION_INSPECT_CLOSED"
        const val ACTION_INSPECT_BRIDGE = "com.volam.cloneandroid.dstk.ACTION_INSPECT_BRIDGE"
        const val ACTION_INSPECT_PUSH_CFG = "com.volam.cloneandroid.dstk.ACTION_INSPECT_PUSH_CFG"
        const val ACTION_INSPECT_VUOT_AI_OP = "com.volam.cloneandroid.dstk.ACTION_INSPECT_VUOT_AI_OP"
        const val ACTION_INSPECT_VUOT_AI_RESULT = "com.volam.cloneandroid.dstk.ACTION_INSPECT_VUOT_AI_RESULT"
        const val EXTRA_REQUEST_ID = "requestId"
        const val EXTRA_VUOT_AI_OP = "vuotAiOp"
        const val EXTRA_VUOT_AI_PAYLOAD = "vuotAiPayload"
        const val EXTRA_ACCOUNT_ID = "accountId"
        const val EXTRA_USERNAME = "username"
        const val EXTRA_PASSWORD = "password"
        const val EXTRA_CHAR_NAME = "charName"
        const val EXTRA_GAME_URL = "gameUrl"
        const val EXTRA_PROXY_URL = "proxyUrl"
        const val EXTRA_PROXY_USER = "proxyUser"
        const val EXTRA_PROXY_PASS = "proxyPass"
        const val EXTRA_COOKIES = "cookies"
        const val EXTRA_LOCAL_JSON = "localJson"
        const val EXTRA_SESSION_JSON = "sessionJson"
        const val EXTRA_AUTO_CONFIG_JSON = "autoConfigJson"
        const val EXTRA_TAB_INDEX = "tabIndex"
        const val EXTRA_WAS_RUNNING = "wasRunning"
        const val EXTRA_UPDATED_LOCAL_JSON = "updatedLocalJson"
        const val EXTRA_BRIDGE_PAYLOAD = "bridgePayload"
        const val EXTRA_DEVICE_SEED = "deviceSeed"
        const val EXTRA_DASHBOARD_PORT = "dashboardPort"
        const val EXTRA_SWITCH_ACCOUNTS_JSON = "switchAccountsJson"
        const val EXTRA_NEXT_ACCOUNT_ID = "nextAccountId"

        private val processKillHandler = Handler(Looper.getMainLooper())
        private var pendingKillRunnable: Runnable? = null

        fun cancelPendingProcessKill() {
            pendingKillRunnable?.let { processKillHandler.removeCallbacks(it) }
            pendingKillRunnable = null
        }

        fun scheduleSharedProcessKill(delayMs: Long = 1000L) {
            cancelPendingProcessKill()
            val r = Runnable {
                pendingKillRunnable = null
                android.os.Process.killProcess(android.os.Process.myPid())
            }
            pendingKillRunnable = r
            processKillHandler.postDelayed(r, delayMs)
        }
    }

    private val mainHandler = Handler(Looper.getMainLooper())
    private var webView: WebView? = null
    private var accountId: String = ""
    private var tabIndex: Int = 0
    private var wasRunning: Boolean = false
    private var proxyUser: String = ""
    private var proxyPass: String = ""
    private var closedNotified: Boolean = false
    private var closeFinalized: Boolean = false
    private var autoStepAttempt: Int = 0
    private var inspectLoadRetries: Int = 0
    private var autoInjected: Boolean = false
    private var storageSeeded: Boolean = false
    private var autoAdvanceRunnable: Runnable? = null
    private var autoEnabled: Boolean = true
    private var baseAutoConfig: AutoConfig = AutoConfig()
    private var autoToggleBtn: Button? = null
    private var isFullscreen: Boolean = false
    private var rootRef: LinearLayout? = null
    private var topBarRef: LinearLayout? = null
    private var fullBtnRef: Button? = null
    private var dashboardPort: Int = 8797
    private var settingsOverlay: FrameLayout? = null
    private var settingsSheet: LinearLayout? = null
    private var settingsWebHost: LinearLayout? = null
    private var settingsWebView: WebView? = null
    private var settingsWebLoaded: Boolean = false
    private var settingsBtnRef: Button? = null
    private var lastInsetTop: Int = 0
    private var lastInsetBottom: Int = 0
    private var lastInsetLeft: Int = 0
    private var lastInsetRight: Int = 0
    private var switchAccountsJson: String = "[]"
    private var pendingSwitchAccountId: String = ""

    private fun dp(v: Int): Int =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), resources.displayMetrics).toInt()

    private fun applyInsetsPadding() {
        val bar = topBarRef ?: return
        val root = rootRef ?: return
        val padH = dp(6)
        val padV = dp(4)
        bar.setPadding(padH, (if (isFullscreen) 0 else lastInsetTop) + padV, padH, padV)
        root.setPadding(
            if (isFullscreen) 0 else lastInsetLeft,
            0,
            if (isFullscreen) 0 else lastInsetRight,
            if (isFullscreen) 0 else lastInsetBottom
        )
    }

    private fun applyFullscreenBars(fullscreen: Boolean) {
        isFullscreen = fullscreen
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        if (fullscreen) {
            controller.hide(WindowInsetsCompat.Type.systemBars())
        } else {
            controller.show(WindowInsetsCompat.Type.systemBars())
        }
        fullBtnRef?.text = if (fullscreen) "🗗" else "⛶"
        applyInsetsPadding()
        dispatchViewportResize(webView)
    }

    private fun buildViewportFitScript(): String = """
        (function(){try{
          var head=document.head||document.documentElement;
          if(head){
            var vp=document.querySelector('meta[name="viewport"]');
            if(!vp){vp=document.createElement('meta');vp.name='viewport';head.appendChild(vp);}
            var want='width=device-width, initial-scale=1.0, maximum-scale=1.0, user-scalable=no';
            if(vp.getAttribute('content')!==want)vp.setAttribute('content',want);
            if(!document.getElementById('__vlm_inspect_fit_css')){
              var st=document.createElement('style');
              st.id='__vlm_inspect_fit_css';
              st.textContent='html,body{width:100%!important;height:100%!important;max-width:100vw!important;margin:0!important;padding:0!important;overflow:hidden!important;}';
              head.appendChild(st);
            }
          }
          window.dispatchEvent(new Event('resize'));
          if(typeof hm==='function')try{hm();}catch(e1){}
          if(typeof St==='function')try{St();}catch(e2){}
        }catch(e){}})();
    """.trimIndent()

    private fun dispatchViewportResize(wv: WebView?) {
        wv ?: return
        wv.post {
            try { wv.evaluateJavascript(buildViewportFitScript(), null) } catch (_: Throwable) {}
        }
    }

    private inner class InspectBridge {
        @JavascriptInterface
        fun onGameLog(tab: Int, formatted: String?) {
            val payload = JSONObject().apply {
                put("type", "gameLog")
                put("tab", tab)
                put("accountId", accountId)
                put("data", formatted ?: "")
            }.toString()
            emitBridge(payload)
        }

        @JavascriptInterface
        fun onLiveTelemetry(tab: Int, jsonStr: String?) {
            val dataObj = try {
                JSONObject(jsonStr ?: "{}")
            } catch (_: Exception) {
                JSONObject().put("raw", jsonStr ?: "")
            }
            val payload = JSONObject().apply {
                put("type", "telemetry")
                put("tab", tab)
                put("accountId", accountId)
                put("data", dataObj)
            }.toString()
            emitBridge(payload)
        }

        @JavascriptInterface
        fun onBridgeEvent(rawJson: String?) {
            if (!rawJson.isNullOrBlank()) {
                emitBridge(rawJson)
            }
        }

        @JavascriptInterface
        fun onInspectOpResult(reqId: String?, payloadJson: String?) {
            if (reqId.isNullOrBlank()) return
            try {
                sendBroadcast(Intent(ACTION_INSPECT_VUOT_AI_RESULT).setPackage(packageName).apply {
                    putExtra(EXTRA_ACCOUNT_ID, accountId)
                    putExtra(EXTRA_REQUEST_ID, reqId)
                    putExtra(EXTRA_BRIDGE_PAYLOAD, payloadJson ?: """{"ok":false,"error":"empty"}""")
                })
            } catch (_: Throwable) {}
        }
    }

    private val vuotAiOpReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action != ACTION_INSPECT_VUOT_AI_OP) return
            if (intent.getStringExtra(EXTRA_ACCOUNT_ID) != accountId) return
            val reqId = intent.getStringExtra(EXTRA_REQUEST_ID) ?: return
            val op = intent.getStringExtra(EXTRA_VUOT_AI_OP) ?: "snapshot"
            val rawPayload = intent.getStringExtra(EXTRA_VUOT_AI_PAYLOAD) ?: "{}"
            val wv = webView ?: run {
                sendBroadcast(Intent(ACTION_INSPECT_VUOT_AI_RESULT).setPackage(packageName).apply {
                    putExtra(EXTRA_ACCOUNT_ID, accountId)
                    putExtra(EXTRA_REQUEST_ID, reqId)
                    putExtra(EXTRA_BRIDGE_PAYLOAD, """{"ok":false,"error":"no_webview"}""")
                })
                return
            }
            val payloadObj = try { JSONObject(rawPayload) } catch (_: Exception) { JSONObject() }
            val jsExpr = when (op) {
                "setCfg" -> "window.__VLM_VUOT_AI__ ? window.__VLM_VUOT_AI__.setCfg($payloadObj) : {ok:false,error:'no_bridge'}"
                "leaveInstances" -> "window.__VLM_VUOT_AI__ ? window.__VLM_VUOT_AI__.leaveInstances() : {ok:false,error:'no_bridge'}"
                "clearHold" -> "window.__VLM_VUOT_AI__ && window.__VLM_VUOT_AI__.clearHold ? window.__VLM_VUOT_AI__.clearHold() : {ok:true}"
                "refreshNative" -> "window.__VLM_VUOT_AI__ ? await window.__VLM_VUOT_AI__.refreshNative() : {ok:false,error:'no_bridge'}"
                "openRoom" -> "window.__VLM_VUOT_AI__ ? await window.__VLM_VUOT_AI__.openRoom(${payloadObj.optBoolean("private", true)}, ${payloadObj.optBoolean("pay", false)}) : {ok:false,error:'no_bridge'}"
                "joinRoom" -> "window.__VLM_VUOT_AI__ ? await window.__VLM_VUOT_AI__.joinRoom(${JSONObject.quote(payloadObj.optString("code", ""))}, ${payloadObj.optBoolean("pay", false)}) : {ok:false,error:'no_bridge'}"
                "startRoom" -> "window.__VLM_VUOT_AI__ ? await window.__VLM_VUOT_AI__.startRoom() : {ok:false,error:'no_bridge'}"
                "leaveRoom" -> "window.__VLM_VUOT_AI__ ? await window.__VLM_VUOT_AI__.leaveRoom() : {ok:false,error:'no_bridge'}"
                "claimXp" -> "window.__VLM_VUOT_AI__ ? await window.__VLM_VUOT_AI__.claimXp() : {ok:false,error:'no_bridge'}"
                "openChests" -> "window.__VLM_VUOT_AI__ ? await window.__VLM_VUOT_AI__.openChests(${payloadObj.optInt("count", 1)}, ${payloadObj.optInt("maxExpPctPerDay", 95)}) : {ok:false,error:'no_bridge'}"
                "unlockAndCollectValuables" -> "window.__VLM_VUOT_AI__ && window.__VLM_VUOT_AI__.unlockAndCollectValuables ? await window.__VLM_VUOT_AI__.unlockAndCollectValuables($payloadObj) : {ok:false,unlockedCount:0,transferableUids:[],error:'no_bridge'}"
                "getGoldSetPieceSnapshot" -> "window.__VLM_GAME_ACTIONS__ && window.__VLM_GAME_ACTIONS__.getGoldSetPieceSnapshot ? await window.__VLM_GAME_ACTIONS__.getGoldSetPieceSnapshot() : {ok:false,pieces:[],error:'no_bridge'}"
                "sendItemMail" -> "window.__VLM_EXTRAS__ && window.__VLM_EXTRAS__.sendMail ? await window.__VLM_EXTRAS__.sendMail($payloadObj) : {ok:false,error:'no_bridge'}"
                "claimAllMail" -> "window.__VLM_EXTRAS__ && window.__VLM_EXTRAS__.claimAllMail ? await window.__VLM_EXTRAS__.claimAllMail() : {ok:false,error:'no_bridge'}"
                "openHorseChests" -> "window.__VLM_EXTRAS__ && window.__VLM_EXTRAS__.openHorseChests ? await window.__VLM_EXTRAS__.openHorseChests() : {ok:false,opened:0,error:'no_bridge'}"
                "sellSpareHorses" -> "window.__VLM_EXTRAS__ && window.__VLM_EXTRAS__.sellSpareHorses ? await window.__VLM_EXTRAS__.sellSpareHorses(${payloadObj.optJSONArray("uids") ?: org.json.JSONArray()}) : {ok:false,sold:0,error:'no_bridge'}"
                "horseSnapshot" -> "(async function(){if(!window.__VLM_EXTRAS__||!window.__VLM_EXTRAS__.getHorseSnapshot)return {ok:false,error:'no_bridge'};try{if(window.__VLM_EXTRAS__.stashNewHorses)await window.__VLM_EXTRAS__.stashNewHorses();}catch(_){}return window.__VLM_EXTRAS__.getHorseSnapshot();})()"
                "sendHorseMail" -> {
                    val keepInTown = payloadObj.optBoolean("keepInTown", false)
                    val cleanBody = JSONObject(payloadObj.toString()).apply { remove("keepInTown") }
                    val optsJson = JSONObject().put("keepInTown", keepInTown)
                    "window.__VLM_EXTRAS__ && window.__VLM_EXTRAS__.sendMail ? await window.__VLM_EXTRAS__.sendMail($cleanBody, $optsJson) : {ok:false,error:'no_bridge'}"
                }
                "claimHorseMail" -> "(async function(){const r=await (${com.volam.cloneandroid.inject.JsScripts.buildMainClaimMailScript(humanize = true, maxPerCall = 10)});try{if(window.__VLM_EXTRAS__&&window.__VLM_EXTRAS__.stashNewHorses)await window.__VLM_EXTRAS__.stashNewHorses();}catch(_){}return {ok:true,claim:r};})()"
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
                    "(async function(){const r=(window.__VLM_EXTRAS__&&window.__VLM_EXTRAS__.claimAllMail)?await window.__VLM_EXTRAS__.claimAllMail({maxPerCall:20,keepInTown:true,skipChores:true}):await (${com.volam.cloneandroid.inject.JsScripts.buildMainClaimMailScript(humanize = false, maxPerCall = 20)});let u={ok:true,unpackedPacks:0,unpackedShards:0,items:[]};if(!$skipUnpack){try{if(window.__VLM_EXTRAS__&&window.__VLM_EXTRAS__.unpackHkmpShards)u=await window.__VLM_EXTRAS__.unpackHkmpShards($uOpts);}catch(_){}}return {ok:true,claim:r,unpack:u};})()"
                }
                "releaseTownHold" -> "window.__VLM_TOWN_RUNNER__ && window.__VLM_TOWN_RUNNER__.releaseTownHold ? await window.__VLM_TOWN_RUNNER__.releaseTownHold() : {ok:true}"
                "exchangeGoldSets" -> "window.__VLM_GAME_ACTIONS__ && window.__VLM_GAME_ACTIONS__.exchangeGoldSets ? await window.__VLM_GAME_ACTIONS__.exchangeGoldSets(${payloadObj.optJSONArray("setIds") ?: org.json.JSONArray()}) : {ok:false,error:'no_bridge'}"
                else -> "window.__VLM_VUOT_AI__ ? await window.__VLM_VUOT_AI__.getSnapshot() : {ok:false,error:'no_bridge'}"
            }
            val qReq = JSONObject.quote(reqId)
            val js = "(async function(){var __r;try{__r=await (async function(){return $jsExpr;})();}catch(e){__r={ok:false,error:String(e)};}try{window.AndroidBridge&&window.AndroidBridge.onInspectOpResult($qReq,JSON.stringify(__r||{ok:false}));}catch(_){}})();"
            wv.post {
                try { wv.evaluateJavascript(js, null) } catch (_: Throwable) {}
            }
        }
    }

    private fun emitBridge(payload: String) {
        if (closedNotified || accountId.isEmpty()) return
        try {
            sendBroadcast(Intent(ACTION_INSPECT_BRIDGE).setPackage(packageName).apply {
                putExtra(EXTRA_ACCOUNT_ID, accountId)
                putExtra(EXTRA_BRIDGE_PAYLOAD, payload)
            })
        } catch (_: Throwable) {}
    }

    private val pushCfgReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action != ACTION_INSPECT_PUSH_CFG) return
            if (intent.getStringExtra(EXTRA_ACCOUNT_ID) != accountId) return
            val cfgStr = intent.getStringExtra(EXTRA_AUTO_CONFIG_JSON) ?: return
            try {
                baseAutoConfig = AutoConfig.fromJson(JSONObject(cfgStr))
                autoEnabled = baseAutoConfig.on
                updateAutoToggleVisual()
                val visibleCfg = baseAutoConfig.copy(on = autoEnabled, treoMayToiManHinh = false)
                val pushJs = JsScripts.buildPushAutoConfigScript(visibleCfg, immediate = true)
                webView?.evaluateJavascript(pushJs, null)
            } catch (_: Throwable) {}
        }
    }

    private fun updateAutoToggleVisual() {
        val btn = autoToggleBtn ?: return
        if (autoEnabled) {
            btn.text = "🤖 Auto"
            btn.setBackgroundColor(Color.parseColor("#14532d"))
            btn.setTextColor(Color.parseColor("#86efac"))
        } else {
            btn.text = "⏸ Tắt"
            btn.setBackgroundColor(Color.parseColor("#374151"))
            btn.setTextColor(Color.parseColor("#d1d5db"))
        }
    }

    private fun makeCompactBarButton(label: String, onClick: () -> Unit): Button =
        Button(this).apply {
            text = label
            isAllCaps = false
            maxLines = 1
            minWidth = 0
            minimumWidth = 0
            minHeight = 0
            minimumHeight = 0
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
            setPadding(dp(8), dp(4), dp(8), dp(4))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                marginStart = dp(4)
            }
            setOnClickListener { onClick() }
        }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        cancelPendingProcessKill()
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)

        accountId = intent.getStringExtra(EXTRA_ACCOUNT_ID) ?: ""
        tabIndex = intent.getIntExtra(EXTRA_TAB_INDEX, 0)
        val username = intent.getStringExtra(EXTRA_USERNAME) ?: ""
        val password = intent.getStringExtra(EXTRA_PASSWORD) ?: ""
        val charName = intent.getStringExtra(EXTRA_CHAR_NAME) ?: ""
        val gameUrl = (intent.getStringExtra(EXTRA_GAME_URL) ?: DEFAULT_GAME_URL).ifBlank { DEFAULT_GAME_URL }
        val proxyUrl = intent.getStringExtra(EXTRA_PROXY_URL) ?: ""
        proxyUser = intent.getStringExtra(EXTRA_PROXY_USER) ?: ""
        proxyPass = intent.getStringExtra(EXTRA_PROXY_PASS) ?: ""
        val cookies = intent.getStringExtra(EXTRA_COOKIES) ?: ""
        val localJson = intent.getStringExtra(EXTRA_LOCAL_JSON) ?: "{}"
        val sessionJson = intent.getStringExtra(EXTRA_SESSION_JSON) ?: "{}"
        val deviceSeed = intent.getStringExtra(EXTRA_DEVICE_SEED) ?: ""
        dashboardPort = intent.getIntExtra(EXTRA_DASHBOARD_PORT, 8797).coerceIn(1024, 65535)
        switchAccountsJson = intent.getStringExtra(EXTRA_SWITCH_ACCOUNTS_JSON) ?: "[]"
        val autoCfgStr = intent.getStringExtra(EXTRA_AUTO_CONFIG_JSON)
        baseAutoConfig = try {
            if (!autoCfgStr.isNullOrBlank()) AutoConfig.fromJson(JSONObject(autoCfgStr)) else AutoConfig()
        } catch (_: Exception) {
            AutoConfig()
        }
        autoEnabled = baseAutoConfig.on
        wasRunning = intent.getBooleanExtra(EXTRA_WAS_RUNNING, false)

        ContextCompat.registerReceiver(
            this,
            pushCfgReceiver,
            IntentFilter(ACTION_INSPECT_PUSH_CFG),
            ContextCompat.RECEIVER_NOT_EXPORTED
        )
        ContextCompat.registerReceiver(
            this,
            vuotAiOpReceiver,
            IntentFilter(ACTION_INSPECT_VUOT_AI_OP),
            ContextCompat.RECEIVER_NOT_EXPORTED
        )

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#0b101b"))
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }
        rootRef = root

        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(Color.parseColor("#111827"))
            setPadding(dp(6), dp(4), dp(6), dp(4))
        }
        topBarRef = bar

        val titleTv = TextView(this).apply {
            text = "👁 ${charName.ifBlank { username }}"
            setTextColor(Color.parseColor("#f59e0b"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }

        val toggleBtn = makeCompactBarButton("🤖 Auto") {
            autoEnabled = !autoEnabled
            updateAutoToggleVisual()
            val pushJs = JsScripts.buildPushAutoConfigScript(
                baseAutoConfig.copy(on = autoEnabled, treoMayToiManHinh = false),
                immediate = true
            )
            webView?.evaluateJavascript(pushJs, null)
        }
        autoToggleBtn = toggleBtn
        updateAutoToggleVisual()

        val settingsBtn = makeCompactBarButton("⚙") { toggleSettingsOverlay() }.apply {
            setBackgroundColor(Color.parseColor("#374151"))
            setTextColor(Color.parseColor("#e5e7eb"))
        }
        settingsBtnRef = settingsBtn

        val reloadBtn = makeCompactBarButton("🔄") { webView?.reload() }

        val fullBtn = makeCompactBarButton("⛶") { applyFullscreenBars(!isFullscreen) }
        fullBtnRef = fullBtn

        val switchBtn = makeCompactBarButton("🔀 Đổi") { showQuickSwitchDialog() }.apply {
            val count = try { org.json.JSONArray(switchAccountsJson).length() } catch (_: Throwable) { 0 }
            visibility = if (count >= 2) View.VISIBLE else View.GONE
        }

        val backBtn = makeCompactBarButton("⬅ Ẩn") { closeAndReturnToHeadless() }

        bar.addView(titleTv)
        bar.addView(switchBtn)
        bar.addView(toggleBtn)
        bar.addView(settingsBtn)
        bar.addView(reloadBtn)
        bar.addView(fullBtn)
        bar.addView(backBtn)

        val wv = WebView(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            isHorizontalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            setBackgroundColor(Color.parseColor("#0b101b"))
            addOnLayoutChangeListener { _, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom ->
                if ((right - left) != (oldRight - oldLeft) || (bottom - top) != (oldBottom - oldTop)) {
                    dispatchViewportResize(this)
                }
            }
        }
        webView = wv

        val contentFrame = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
        }
        contentFrame.addView(wv)

        val overlay = FrameLayout(this).apply {
            visibility = View.GONE
            setBackgroundColor(Color.parseColor("#99000000"))
            isClickable = true
            isFocusable = true
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            setOnClickListener { setSettingsOverlayVisible(false) }
        }
        val sheet = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#111827"))
            isClickable = true
            isFocusable = true
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
                Gravity.BOTTOM
            ).apply {
                topMargin = dp(64)
            }
        }
        val sheetHeader = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(Color.parseColor("#1f2937"))
            setPadding(dp(8), dp(6), dp(8), dp(6))
        }
        val sheetTitle = TextView(this).apply {
            text = "⚙ Cài đặt Manager · ${charName.ifBlank { username }}"
            setTextColor(Color.parseColor("#f3f4f6"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        val sheetCloseBtn = makeCompactBarButton("✕ Ẩn cài đặt") { setSettingsOverlayVisible(false) }
        sheetHeader.addView(sheetTitle)
        sheetHeader.addView(sheetCloseBtn)

        val webHost = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
        }
        sheet.addView(sheetHeader)
        sheet.addView(webHost)
        overlay.addView(sheet)
        contentFrame.addView(overlay)

        settingsOverlay = overlay
        settingsSheet = sheet
        settingsWebHost = webHost

        root.addView(bar)
        root.addView(contentFrame)
        setContentView(root)

        ViewCompat.setOnApplyWindowInsetsListener(root) { _, insets ->
            val sys = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            lastInsetTop = sys.top
            lastInsetBottom = sys.bottom
            lastInsetLeft = sys.left
            lastInsetRight = sys.right
            applyInsetsPadding()
            dispatchViewportResize(webView)
            insets
        }
        ViewCompat.requestApplyInsets(root)

        val launchGame = Runnable {
            setupAndLoadWebView(wv, gameUrl, username, password, charName, cookies, localJson, sessionJson, deviceSeed)
        }

        if (WebViewFeature.isFeatureSupported(WebViewFeature.PROXY_OVERRIDE)) {
            val ctrl = ProxyController.getInstance()
            val exec = java.util.concurrent.Executor { r -> mainHandler.post(r) }
            if (proxyUrl.isNotEmpty()) {
                val cfg = ProxyConfig.Builder()
                    .addProxyRule(proxyUrl)
                    .addBypassRule("127.0.0.1")
                    .addBypassRule("localhost")
                    .build()
                ctrl.setProxyOverride(cfg, exec, launchGame)
            } else {
                ctrl.clearProxyOverride(exec, launchGame)
            }
        } else {
            launchGame.run()
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun setupAndLoadWebView(
        wv: WebView,
        gameUrl: String,
        username: String,
        password: String,
        charName: String,
        cookies: String,
        localJson: String,
        sessionJson: String,
        deviceSeed: String
    ) {
        val chosenUa = JsScripts.pickDeviceProfile(accountId, deviceSeed).ua
        val derivedDevId = JsScripts.derivePerAccountDeviceId(deviceSeed, accountId)
        val ws = wv.settings
        ws.userAgentString = chosenUa
        ws.javaScriptEnabled = true
        ws.domStorageEnabled = true
        ws.databaseEnabled = true
        ws.loadsImagesAutomatically = true
        ws.blockNetworkImage = false
        ws.useWideViewPort = true
        ws.loadWithOverviewMode = false
        ws.setSupportZoom(false)
        ws.builtInZoomControls = false
        ws.displayZoomControls = false
        ws.textZoom = 100
        ws.cacheMode = WebSettings.LOAD_DEFAULT

        val accQuote = JSONObject.quote(accountId)
        val devIdQuote = JSONObject.quote(derivedDevId)
        val seedStorageOnceScript = """
            (function(){try{
              if (sessionStorage.getItem('__pc_inspect_seeded') === $accQuote) return;
              function isStaleSaveKey(k) {
                return /^jxidle(?:${'$'}|_[23](?:_bak)?${'$'}|_bak${'$'}|_slot${'$'}|_stash)|^vltk_reward_pending:|^volam-active-session:/.test(String(k || ''));
              }
              try { localStorage.clear(); } catch(eClrL) {}
              try { sessionStorage.clear(); } catch(eClrS) {}
              sessionStorage.setItem('__pc_inspect_seeded', $accQuote);
              var dl = $localJson;
              if (dl && typeof dl === 'object') {
                for (var k in dl) if (Object.prototype.hasOwnProperty.call(dl, k) && typeof dl[k] === 'string') {
                  if (isStaleSaveKey(k)) continue;
                  var val = dl[k];
                  if (k === 'jxidle_ui') {
                    try { var u = JSON.parse(val); if (u && typeof u === 'object') { u.black = false; val = JSON.stringify(u); } } catch(eU) {}
                  }
                  localStorage.setItem(k, val);
                }
                if (dl.__sessionStorage && typeof dl.__sessionStorage === 'object') {
                  for (var sk in dl.__sessionStorage) if (Object.prototype.hasOwnProperty.call(dl.__sessionStorage, sk) && typeof dl.__sessionStorage[sk] === 'string') {
                    sessionStorage.setItem(sk, dl.__sessionStorage[sk]);
                  }
                }
              }
              var ds = $sessionJson;
              if (ds && typeof ds === 'object') {
                for (var s in ds) if (Object.prototype.hasOwnProperty.call(ds, s)) sessionStorage.setItem(s, ds[s]);
              }
              var devId = $devIdQuote;
              if (devId) {
                var curDev = localStorage.getItem('jxDev');
                if (!curDev) {
                  localStorage.setItem('jxDev', devId);
                  curDev = devId;
                }
                document.cookie = 'jxdev=' + curDev + '; path=/; max-age=31536000; SameSite=Lax; Secure';
              }
            }catch(e){}})();
        """.trimIndent()

        val installInspectBridgeScript = """
            (function(){try{
              window.__pcVisibleInspect = true;
              window.__pcTabIndex = $tabIndex;
              window.__pcAccountId = $accQuote;
              window.__pcEmitHost = function(type, data) {
                try {
                  if (window.AndroidBridge && window.AndroidBridge.onBridgeEvent) {
                    window.AndroidBridge.onBridgeEvent(JSON.stringify({ type: type, accountId: $accQuote, data: data }));
                  }
                } catch(eEh) {}
              };
              var devId = $devIdQuote;
              if (devId) {
                var curDev = localStorage.getItem('jxDev');
                if (!curDev) {
                  localStorage.setItem('jxDev', devId);
                  curDev = devId;
                }
                document.cookie = 'jxdev=' + curDev + '; path=/; max-age=31536000; SameSite=Lax; Secure';
              }
              if (!window.__pcInspectMsgInstalled) {
                window.__pcInspectMsgInstalled = true;
                var lastStAt = 0, lastKnb = null, lastGold = null;
                window.__pcCharName = window.__pcCharName || '';
                window.addEventListener('message', function(e) {
                  try {
                    var d = e && e.data;
                    if (!d || typeof d !== 'object' || e.source !== window) return;
                    if (d.vlm === 'st' && d.st && typeof d.st === 'object' && window.AndroidBridge && window.AndroidBridge.onBridgeEvent) {
                      var nm = String(d.st.ten || d.st.name || '').trim();
                      if (nm && nm.toLowerCase() !== 'võ lâm idle' && nm !== window.__pcCharName) {
                        window.__pcCharName = nm;
                        window.AndroidBridge.onBridgeEvent(JSON.stringify({ type: 'charName', accountId: $accQuote, data: nm }));
                      }
                      var ck = typeof d.st.knb === 'number' ? d.st.knb : null;
                      var cg = typeof d.st.luong === 'number' ? d.st.luong : null;
                      var nw = Date.now();
                      if (((ck !== lastKnb || cg !== lastGold) && nw - lastStAt >= 400) || (nw - lastStAt >= 2000)) {
                        lastStAt = nw; lastKnb = ck; lastGold = cg;
                        window.AndroidBridge.onBridgeEvent(JSON.stringify({
                          type: 'gameState',
                          accountId: $accQuote,
                          data: { ten: nm || window.__pcCharName || '', knb: ck, knbk: typeof d.st.knbk === 'number' ? d.st.knbk : null, luong: cg }
                        }));
                      }
                    }
                  } catch(eMsg) {}
                });
              }
            }catch(e){}})();
        """.trimIndent()

        wv.addJavascriptInterface(InspectBridge(), "AndroidBridge")
        wv.webChromeClient = WebChromeClient()
        wv.webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(view: WebView?, request: WebResourceRequest?): WebResourceResponse? {
                GamePatcher.interceptGameJsIfMatched(request, userAgent = chosenUa, cacheDir = applicationContext.cacheDir)?.let { return it }
                return super.shouldInterceptRequest(view, request)
            }

            override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                super.onPageStarted(view, url, favicon)
                autoAdvanceRunnable?.let { mainHandler.removeCallbacks(it) }
                autoAdvanceRunnable = null
                autoInjected = false
                autoStepAttempt = 0
                if (!storageSeeded) {
                    storageSeeded = true
                    view?.evaluateJavascript(seedStorageOnceScript, null)
                }
                view?.evaluateJavascript(installInspectBridgeScript, null)
                view?.evaluateJavascript(buildViewportFitScript(), null)
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                super.onPageFinished(view, url)
                if (!storageSeeded) {
                    storageSeeded = true
                    view?.evaluateJavascript(seedStorageOnceScript, null)
                }
                view?.evaluateJavascript(installInspectBridgeScript, null)
                view?.evaluateJavascript(buildViewportFitScript(), null)
                mainHandler.postDelayed({ view?.evaluateJavascript(buildViewportFitScript(), null) }, 450L)
                view?.evaluateJavascript("(function(){try{Object.defineProperty(Navigator.prototype,'webdriver',{configurable:true,get:function(){return false;}});}catch(e){}var n=0,t=setInterval(function(){if(++n>30){clearInterval(t);return;}try{var h=document.getElementById('ssHere');if(h&&h.offsetParent!==null){h.click();return;}var f=document.getElementById('fcOk');if(f&&f.offsetParent!==null){f.click();return;}}catch(e){}},500);})();", null)
                scheduleAutoAdvance(wv, username, password, charName)
            }

            override fun onReceivedError(
                view: WebView?,
                request: WebResourceRequest?,
                error: android.webkit.WebResourceError?
            ) {
                super.onReceivedError(view, request, error)
                if (request?.isForMainFrame != true || isFinishing || closedNotified) return
                val desc = error?.description?.toString().orEmpty().ifBlank { "Lỗi kết nối mạng/proxy" }
                if (inspectLoadRetries < 1) {
                    inspectLoadRetries++
                    mainHandler.postDelayed({
                        if (!isFinishing && !closedNotified) {
                            try { view?.reload() } catch (_: Throwable) {}
                        }
                    }, 2500L)
                    return
                }
                val msg = "⚠️ Lỗi tải game: $desc — bấm tải lại hoặc kiểm tra Proxy"
                try {
                    android.widget.Toast.makeText(this@InspectActivity, msg, android.widget.Toast.LENGTH_LONG).show()
                } catch (_: Throwable) {}
                try {
                    val payload = JSONObject()
                        .put("type", "log")
                        .put("accountId", accountId)
                        .put("data", msg)
                        .toString()
                    sendBroadcast(Intent(ACTION_INSPECT_BRIDGE).apply {
                        setPackage(packageName)
                        putExtra(EXTRA_ACCOUNT_ID, accountId)
                        putExtra(EXTRA_BRIDGE_PAYLOAD, payload)
                    })
                } catch (_: Throwable) {}
            }

            override fun onRenderProcessGone(
                view: WebView?,
                detail: android.webkit.RenderProcessGoneDetail?
            ): Boolean {
                try {
                    android.widget.Toast.makeText(
                        this@InspectActivity,
                        "⚠️ Trình duyệt Xem bị hệ thống thu hồi RAM — đang đóng về chạy nền",
                        android.widget.Toast.LENGTH_SHORT
                    ).show()
                } catch (_: Throwable) {}
                closeAndReturnToHeadless()
                return true
            }

            override fun onReceivedHttpAuthRequest(
                view: WebView?,
                handler: HttpAuthHandler?,
                host: String?,
                realm: String?
            ) {
                if (handler != null && proxyUser.isNotEmpty()) {
                    handler.proceed(proxyUser, proxyPass)
                } else {
                    super.onReceivedHttpAuthRequest(view, handler, host, realm)
                }
            }
        }

        val cm = CookieManager.getInstance()
        cm.setAcceptCookie(true)
        cm.setAcceptThirdPartyCookies(wv, true)
        var loaded = false
        val proceedLoad = Runnable {
            if (loaded || isFinishing || closedNotified) return@Runnable
            loaded = true
            try {
                if (cookies.isNotBlank()) {
                    for (part in cookies.split(';')) {
                        val kv = part.trim()
                        if (kv.isNotEmpty()) cm.setCookie(gameUrl, kv)
                    }
                }
                if (derivedDevId.isNotEmpty()) {
                    cm.setCookie(gameUrl, "jxdev=$derivedDevId; path=/; max-age=31536000; SameSite=Lax; Secure")
                }
                cm.flush()
            } catch (_: Throwable) {}
            wv.loadUrl(gameUrl)
        }
        mainHandler.postDelayed(proceedLoad, 1500L)
        try {
            cm.removeAllCookies {
                mainHandler.removeCallbacks(proceedLoad)
                mainHandler.post(proceedLoad)
            }
        } catch (_: Throwable) {
            mainHandler.removeCallbacks(proceedLoad)
            mainHandler.post(proceedLoad)
        }
    }

    private fun injectAutoPilotNow(wv: WebView) {
        if (autoInjected || isFinishing || closedNotified) return
        autoInjected = true
        val visibleCfg = baseAutoConfig.copy(on = autoEnabled, treoMayToiManHinh = false)
        val apScript = JsScripts.buildAutoPilotInjectScript(
            context = this,
            tabIndex = tabIndex,
            autoConfig = visibleCfg,
            touchMs = 0L,
            immediate = true
        )
        wv.evaluateJavascript("(function(){ if(!window.__vlmAuto || !window.__vlmAuto.ver){ $apScript } })();", null)
    }

    private fun scheduleAutoAdvance(wv: WebView, username: String, password: String, charName: String) {
        autoAdvanceRunnable?.let { mainHandler.removeCallbacks(it) }
        autoAdvanceRunnable = null
        if (autoStepAttempt >= 45 || isFinishing || closedNotified) return
        autoStepAttempt++
        val r = Runnable {
            autoAdvanceRunnable = null
            if (isFinishing || closedNotified) return@Runnable
            val probe = JsScripts.buildLoginAndProbeScript(username, password, charName, baseAutoConfig.preferredServer, baseAutoConfig.characterSlot).trim().removeSuffix(";")
            val wrapped = "(function(){ Promise.resolve($probe).then(function(r){ if(r&&r.phase==='IN_GAME') window.__pcInspectInGame=true; }); })();"
            wv.evaluateJavascript(wrapped, null)
            wv.evaluateJavascript("(function(){return window.__pcInspectInGame?'1':'0';})();") { v ->
                if (v.orEmpty().contains("1")) {
                    injectAutoPilotNow(wv)
                } else {
                    scheduleAutoAdvance(wv, username, password, charName)
                }
            }
        }
        autoAdvanceRunnable = r
        mainHandler.postDelayed(r, 1500L)
    }

    override fun onPause() {
        try { webView?.onPause() } catch (_: Throwable) {}
        super.onPause()
    }

    override fun onResume() {
        super.onResume()
        try { webView?.onResume() } catch (_: Throwable) {}
    }

    private fun scheduleKillProcess(delayMs: Long = 1000L) {
        scheduleSharedProcessKill(delayMs)
    }

    private fun toggleSettingsOverlay() {
        val show = settingsOverlay?.visibility != View.VISIBLE
        setSettingsOverlayVisible(show)
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun setSettingsOverlayVisible(show: Boolean) {
        val overlay = settingsOverlay ?: return
        if (show) {
            if (!settingsWebLoaded) {
                val host = settingsWebHost ?: return
                val swv = WebView(this).apply {
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT
                    )
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    settings.cacheMode = WebSettings.LOAD_DEFAULT
                    webViewClient = WebViewClient()
                    webChromeClient = WebChromeClient()
                }
                host.removeAllViews()
                host.addView(swv)
                settingsWebView = swv
                settingsWebLoaded = true
                // Safe: 127.0.0.1 is bypassed in ProxyController so proxy traffic is untouched.
                val url = "http://127.0.0.1:$dashboardPort/?inspectAcc=${Uri.encode(accountId)}&compactSettings=1"
                swv.loadUrl(url)
            }
            overlay.visibility = View.VISIBLE
            settingsBtnRef?.setBackgroundColor(Color.parseColor("#1d4ed8"))
        } else {
            overlay.visibility = View.GONE
            settingsBtnRef?.setBackgroundColor(Color.parseColor("#374151"))
        }
    }

    private fun showQuickSwitchDialog() {
        val arr = try { org.json.JSONArray(switchAccountsJson) } catch (_: Throwable) { org.json.JSONArray() }
        if (arr.length() < 2) return
        val ids = mutableListOf<String>()
        val labels = mutableListOf<String>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val id = o.optString("id")
            val label = o.optString("label").ifBlank { id }
            if (id.isNotBlank()) {
                ids.add(id)
                labels.add(if (id == accountId) "✅ $label (đang xem)" else label)
            }
        }
        if (ids.size < 2) return
        android.app.AlertDialog.Builder(this)
            .setTitle("Chuyển nhanh tài khoản (tách Proxy)")
            .setItems(labels.toTypedArray()) { _, which ->
                val targetId = ids.getOrNull(which) ?: return@setItems
                if (targetId == accountId) return@setItems
                pendingSwitchAccountId = targetId
                closeAndReturnToHeadless()
            }
            .setNegativeButton("Đóng", null)
            .show()
    }

    private fun finishInspectClose(snap: String) {
        if (closeFinalized) return
        closeFinalized = true
        cleanupInspectStorage()
        notifyClosed(snap)
        if (pendingSwitchAccountId.isNotBlank()) {
            finish()
            scheduleKillProcess(250L)
            return
        }
        // Kéo MainActivity lên foreground trước khi finish() để tránh ROM coi removeTask() là vuốt tắt app.
        try {
            startActivity(Intent(this, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            })
        } catch (_: Throwable) {}
        finish()
        scheduleKillProcess(2500L)
    }

    private fun closeAndReturnToHeadless() {
        if (closedNotified) {
            finish()
            return
        }
        closedNotified = true
        val wv = webView
        if (wv == null) {
            finishInspectClose("{}")
            return
        }
        mainHandler.postDelayed({ finishInspectClose("{}") }, 1500L)
        wv.evaluateJavascript(
            "(function(){var o={};try{for(var i=0;i<localStorage.length;i++){var k=localStorage.key(i);if(k)o[k]=localStorage.getItem(k);}var jxIn=sessionStorage.getItem('jxidle_in');if(jxIn!==null)o.__sessionStorage={jxidle_in:jxIn};}catch(e){}return JSON.stringify(o);})();"
        ) { raw ->
            val snap = try {
                if (raw != null && raw.startsWith("\"")) JSONObject("{\"v\":$raw}").getString("v") else (raw ?: "{}")
            } catch (_: Exception) {
                "{}"
            }
            finishInspectClose(snap)
        }
    }

    private fun cleanupInspectStorage() {
        try {
            CookieManager.getInstance().removeAllCookies(null)
            CookieManager.getInstance().flush()
        } catch (_: Throwable) {}
        try {
            WebStorage.getInstance().deleteAllData()
        } catch (_: Throwable) {}
    }

    private fun notifyClosed(localJson: String) {
        sendBroadcast(Intent(ACTION_INSPECT_CLOSED).setPackage(packageName).apply {
            putExtra(EXTRA_ACCOUNT_ID, accountId)
            putExtra(EXTRA_UPDATED_LOCAL_JSON, localJson)
            putExtra(EXTRA_WAS_RUNNING, wasRunning)
            putExtra(EXTRA_NEXT_ACCOUNT_ID, pendingSwitchAccountId)
        })
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (settingsOverlay?.visibility == View.VISIBLE) {
            setSettingsOverlayVisible(false)
            return
        }
        closeAndReturnToHeadless()
    }

    override fun onDestroy() {
        if (!closedNotified) {
            closedNotified = true
            cleanupInspectStorage()
            notifyClosed("")
        }
        try { unregisterReceiver(pushCfgReceiver) } catch (_: Throwable) {}
        try { unregisterReceiver(vuotAiOpReceiver) } catch (_: Throwable) {}
        mainHandler.removeCallbacksAndMessages(null)
        settingsWebView?.let { swv ->
            try {
                swv.stopLoading()
                swv.loadUrl("about:blank")
                swv.removeAllViews()
                swv.destroy()
            } catch (_: Throwable) {}
        }
        settingsWebView = null
        settingsWebLoaded = false
        webView?.let { wv ->
            try {
                wv.removeJavascriptInterface("AndroidBridge")
                wv.stopLoading()
                wv.loadUrl("about:blank")
                wv.clearCache(false)
                wv.removeAllViews()
                wv.destroy()
            } catch (_: Throwable) {}
        }
        webView = null
        super.onDestroy()
        if (isFinishing) {
            scheduleKillProcess(2500L)
        }
    }
}
