package com.volam.cloneandroid.ui

import android.annotation.SuppressLint
import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.graphics.Color
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.Gravity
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
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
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
    private var killRunnable: Runnable? = null
    private var autoStepAttempt: Int = 0
    private var autoInjected: Boolean = false
    private var autoEnabled: Boolean = true
    private var baseAutoConfig: AutoConfig = AutoConfig()
    private var autoToggleBtn: Button? = null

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
            btn.text = "🤖 Auto: BẬT"
            btn.setBackgroundColor(Color.parseColor("#14532d"))
            btn.setTextColor(Color.parseColor("#86efac"))
        } else {
            btn.text = "⏸ Auto: TẮT"
            btn.setBackgroundColor(Color.parseColor("#374151"))
            btn.setTextColor(Color.parseColor("#d1d5db"))
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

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

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#0b101b"))
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }

        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(Color.parseColor("#111827"))
            setPadding(24, 16, 24, 16)
        }

        val titleTv = TextView(this).apply {
            text = "👁 ${charName.ifBlank { username }}"
            setTextColor(Color.parseColor("#f59e0b"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }

        val toggleBtn = Button(this).apply {
            setOnClickListener {
                autoEnabled = !autoEnabled
                updateAutoToggleVisual()
                val pushJs = JsScripts.buildPushAutoConfigScript(
                    baseAutoConfig.copy(on = autoEnabled, treoMayToiManHinh = false),
                    immediate = true
                )
                webView?.evaluateJavascript(pushJs, null)
            }
        }
        autoToggleBtn = toggleBtn
        updateAutoToggleVisual()

        val reloadBtn = Button(this).apply {
            text = "🔄 Tải lại"
            setOnClickListener { webView?.reload() }
        }

        val backBtn = Button(this).apply {
            text = "⬅ Chạy ẩn"
            setOnClickListener { closeAndReturnToHeadless() }
        }

        bar.addView(titleTv)
        bar.addView(toggleBtn)
        bar.addView(reloadBtn)
        bar.addView(backBtn)

        val wv = WebView(this).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
        }
        webView = wv

        root.addView(bar)
        root.addView(wv)
        setContentView(root)

        val launchGame = Runnable {
            setupAndLoadWebView(wv, gameUrl, username, password, charName, cookies, localJson, sessionJson)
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
        sessionJson: String
    ) {
        val ws = wv.settings
        ws.userAgentString = JsScripts.pickDeviceProfile(accountId).ua
        ws.javaScriptEnabled = true
        ws.domStorageEnabled = true
        ws.databaseEnabled = true
        ws.loadsImagesAutomatically = true
        ws.blockNetworkImage = false
        ws.useWideViewPort = true
        ws.loadWithOverviewMode = true
        ws.cacheMode = WebSettings.LOAD_DEFAULT

        val cm = CookieManager.getInstance()
        cm.setAcceptCookie(true)
        cm.setAcceptThirdPartyCookies(wv, true)
        cm.removeAllCookies(null)
        if (cookies.isNotBlank()) {
            for (part in cookies.split(';')) {
                val kv = part.trim()
                if (kv.isNotEmpty()) cm.setCookie(gameUrl, kv)
            }
        }
        cm.flush()

        val accQuote = JSONObject.quote(accountId)
        val injectStorageScript = """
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
              var dl = $localJson;
              if (dl && typeof dl === 'object') {
                for (var k in dl) if (Object.prototype.hasOwnProperty.call(dl, k) && typeof dl[k] === 'string') {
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
                GamePatcher.interceptGameJsIfMatched(request)?.let { return it }
                return super.shouldInterceptRequest(view, request)
            }

            override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                super.onPageStarted(view, url, favicon)
                autoInjected = false
                autoStepAttempt = 0
                view?.evaluateJavascript(injectStorageScript, null)
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                super.onPageFinished(view, url)
                view?.evaluateJavascript(injectStorageScript, null)
                view?.evaluateJavascript("(function(){try{Object.defineProperty(Navigator.prototype,'webdriver',{configurable:true,get:function(){return false;}});}catch(e){}var n=0,t=setInterval(function(){if(++n>30){clearInterval(t);return;}try{var h=document.getElementById('ssHere');if(h&&h.offsetParent!==null){h.click();return;}var f=document.getElementById('fcOk');if(f&&f.offsetParent!==null){f.click();return;}}catch(e){}},500);})();", null)
                scheduleAutoAdvance(wv, username, password, charName)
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

        wv.loadUrl(gameUrl)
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
        if (autoStepAttempt >= 45 || isFinishing || closedNotified) return
        autoStepAttempt++
        mainHandler.postDelayed({
            if (isFinishing || closedNotified) return@postDelayed
            val probe = JsScripts.buildLoginAndProbeScript(username, password, charName, baseAutoConfig.preferredServer).trim().removeSuffix(";")
            val wrapped = "(function(){ Promise.resolve($probe).then(function(r){ if(r&&r.phase==='IN_GAME') window.__pcInspectInGame=true; }); })();"
            wv.evaluateJavascript(wrapped, null)
            wv.evaluateJavascript("(function(){return window.__pcInspectInGame?'1':'0';})();") { v ->
                if (v.orEmpty().contains("1")) {
                    injectAutoPilotNow(wv)
                } else {
                    scheduleAutoAdvance(wv, username, password, charName)
                }
            }
        }, 1200L)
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
        killRunnable?.let { mainHandler.removeCallbacks(it) }
        val r = Runnable { android.os.Process.killProcess(android.os.Process.myPid()) }
        killRunnable = r
        mainHandler.postDelayed(r, delayMs)
    }

    private fun finishInspectClose(snap: String) {
        if (closeFinalized) return
        closeFinalized = true
        cleanupInspectStorage()
        notifyClosed(snap)
        finish()
        scheduleKillProcess(1000L)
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
            "(function(){var o={};try{for(var i=0;i<localStorage.length;i++){var k=localStorage.key(i);if(k)o[k]=localStorage.getItem(k);}}catch(e){}return JSON.stringify(o);})();"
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
        })
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        closeAndReturnToHeadless()
    }

    override fun onDestroy() {
        if (!closedNotified) {
            closedNotified = true
            cleanupInspectStorage()
            notifyClosed("")
        }
        try { unregisterReceiver(pushCfgReceiver) } catch (_: Throwable) {}
        mainHandler.removeCallbacksAndMessages(null)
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
            scheduleKillProcess(1000L)
        }
    }
}
