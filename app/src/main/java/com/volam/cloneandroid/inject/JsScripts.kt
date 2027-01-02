package com.volam.cloneandroid.inject

import android.content.Context
import com.volam.cloneandroid.BuildConfig
import com.volam.cloneandroid.data.AutoConfig
import com.volam.cloneandroid.data.TransferConfig
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest

object JsScripts {
    const val SCRIPT_VER = "vlmauto-dstk-101"

    @Volatile
    private var cachedTemplate: String? = null

    @Volatile
    private var overrideCheckedForVersion: Int = -1

    fun invalidateTemplateCache() {
        cachedTemplate = null
    }

    fun clearStaleOverrideIfApkUpgraded(context: Context) {
        if (overrideCheckedForVersion == BuildConfig.VERSION_CODE) return
        synchronized(this) {
            if (overrideCheckedForVersion == BuildConfig.VERSION_CODE) return
            val overrideDir = File(context.filesDir, "js-override")
            val overrideFile = File(overrideDir, "autopilot-template.js")
            val metaFile = File(overrideDir, "meta.json")
            val curApkCode = BuildConfig.VERSION_CODE
            val curVer = BuildConfig.VERSION_NAME
            var prevApkCode = 0
            if (metaFile.exists()) {
                try {
                    prevApkCode = JSONObject(metaFile.readText(Charsets.UTF_8)).optInt("apkVersionCode", 0)
                } catch (_: Exception) {}
            }
            if (prevApkCode < curApkCode) {
                if (overrideFile.exists()) {
                    try { overrideFile.delete() } catch (_: Exception) {}
                }
                overrideDir.mkdirs()
                val resetMeta = JSONObject().apply {
                    put("apkVersionCode", curApkCode)
                    put("releaseTag", "v$curVer")
                    put("jsBuildId", curVer)
                    put("commitSha", "")
                }
                try { metaFile.writeText(resetMeta.toString(2), Charsets.UTF_8) } catch (_: Exception) {}
                cachedTemplate = null
            }
            overrideCheckedForVersion = curApkCode
        }
    }

    fun getTemplate(context: Context): String {
        clearStaleOverrideIfApkUpgraded(context)
        val overrideFile = File(context.filesDir, "js-override/autopilot-template.js")
        if (overrideFile.exists() && overrideFile.length() > 10_000L) {
            return overrideFile.readText(Charsets.UTF_8)
        }
        val cur = cachedTemplate
        if (cur != null) return cur
        val loaded = context.assets.open("js/autopilot-template.js").bufferedReader(Charsets.UTF_8).use { it.readText() }
        cachedTemplate = loaded
        return loaded
    }

    fun buildAutoPilotInjectScript(
        context: Context,
        tabIndex: Int = 0,
        autoConfig: AutoConfig = AutoConfig(),
        touchMs: Long = 0L,
        immediate: Boolean = true,
        deviceOpt: String = "mobile_tablet"
    ): String {
        val cfgJson = autoConfig.toJson().toString()
        return getTemplate(context)
            .replace("__TAB__", tabIndex.toString())
            .replace("__CFG__", cfgJson)
            .replace("__TOUCH__", touchMs.coerceAtLeast(0L).toString())
            .replace("__IMMEDIATE__", if (immediate) "true" else "false")
            .replace("__VER__", SCRIPT_VER)
            .replace("__DEVICE_OPT__", deviceOpt)
    }

    fun buildPushAutoConfigScript(
        autoConfig: AutoConfig,
        touchMs: Long = 0L,
        immediate: Boolean = false
    ): String {
        val cfgJson = autoConfig.toJson().toString()
        val imm = if (immediate) "if(a.orbitTick)try{a.orbitTick();}catch(_eo){}" else ""
        return "(function(){try{var a=window.__vlmAuto;if(a&&a.ver==='$SCRIPT_VER'){a.setCfg($cfgJson,${touchMs.coerceAtLeast(0L)},$immediate);${imm}if(a.tick)a.tick();return 'pushed';}return 'missing';}catch(e){return 'error:'+e.message;}})();"
    }

    fun derivePerAccountDeviceId(seed: String, accountId: String): String {
        val cleanSeed = if (Regex("^[a-zA-Z0-9-]{8,64}$").matches(seed)) seed else ""
        val cleanAcc = accountId.trim()
        if (cleanAcc.isEmpty()) return cleanSeed
        val input = "${cleanSeed.ifEmpty { "dstk" }}:$cleanAcc"
        val digest = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
        val h = digest.joinToString("") { "%02x".format(it) }
        return "${h.substring(0, 8)}-${h.substring(8, 12)}-4${h.substring(13, 16)}-a${h.substring(17, 20)}-${h.substring(20, 32)}"
    }

    data class DeviceProfile(
        val id: String,
        val brand: String,
        val model: String,
        val osVersion: String,
        val chromeMajor: String,
        val chromeFull: String,
        val ua: String,
        val platform: String,
        val width: Int,
        val height: Int,
        val cores: Int,
        val memory: Int,
        val webglVendor: String,
        val webglRenderer: String
    ) {
        fun toJson(): JSONObject = JSONObject().apply {
            put("id", id)
            put("brand", brand)
            put("model", model)
            put("osVersion", osVersion)
            put("chromeMajor", chromeMajor)
            put("chromeFull", chromeFull)
            put("ua", ua)
            put("platform", platform)
            put("width", width)
            put("height", height)
            put("cores", cores)
            put("memory", memory)
            put("webglVendor", webglVendor)
            put("webglRenderer", webglRenderer)
        }
    }

    private val REAL_DEVICE_PROFILES = listOf(
        DeviceProfile("galaxy-s23", "Samsung", "SM-S911B", "14.0.0", "131", "131.0.6778.135", "Mozilla/5.0 (Linux; Android 14; SM-S911B) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.6778.135 Mobile Safari/537.36", "Linux armv8l", 360, 780, 8, 8, "Qualcomm", "Adreno (TM) 740"),
        DeviceProfile("galaxy-a54", "Samsung", "SM-A546E", "14.0.0", "130", "130.0.6723.107", "Mozilla/5.0 (Linux; Android 14; SM-A546E) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/130.0.6723.107 Mobile Safari/537.36", "Linux armv8l", 384, 854, 8, 8, "ARM", "Mali-G68"),
        DeviceProfile("xiaomi-13", "Xiaomi", "2211133G", "14.0.0", "131", "131.0.6778.104", "Mozilla/5.0 (Linux; Android 14; 2211133G) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.6778.104 Mobile Safari/537.36", "Linux armv8l", 393, 873, 8, 8, "Qualcomm", "Adreno (TM) 740"),
        DeviceProfile("redmi-note-13-pro", "Redmi", "2312DRA50G", "13.0.0", "129", "129.0.6668.100", "Mozilla/5.0 (Linux; Android 13; 2312DRA50G) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/129.0.6668.100 Mobile Safari/537.36", "Linux armv8l", 393, 873, 8, 8, "Qualcomm", "Adreno (TM) 710"),
        DeviceProfile("oppo-reno10", "OPPO", "CPH2531", "14.0.0", "130", "130.0.6723.86", "Mozilla/5.0 (Linux; Android 14; CPH2531) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/130.0.6723.86 Mobile Safari/537.36", "Linux armv8l", 360, 804, 8, 8, "ARM", "Mali-G68 MC4"),
        DeviceProfile("vivo-v29", "vivo", "V2250", "13.0.0", "129", "129.0.6668.81", "Mozilla/5.0 (Linux; Android 13; V2250) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/129.0.6668.81 Mobile Safari/537.36", "Linux armv8l", 360, 800, 8, 12, "Qualcomm", "Adreno (TM) 642L"),
        DeviceProfile("pixel-7", "Google", "Pixel 7", "14.0.0", "131", "131.0.6778.135", "Mozilla/5.0 (Linux; Android 14; Pixel 7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.6778.135 Mobile Safari/537.36", "Linux armv8l", 412, 915, 8, 8, "ARM", "Mali-G710"),
        DeviceProfile("oneplus-11", "OnePlus", "CPH2449", "14.0.0", "130", "130.0.6723.107", "Mozilla/5.0 (Linux; Android 14; CPH2449) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/130.0.6723.107 Mobile Safari/537.36", "Linux armv8l", 412, 919, 8, 12, "Qualcomm", "Adreno (TM) 740")
    )

    fun pickDeviceProfile(accountId: String, seed: String = ""): DeviceProfile {
        val key = "${seed.ifBlank { "dstk" }}:${accountId.ifBlank { "default" }}"
        val digest = MessageDigest.getInstance("SHA-256").digest(key.toByteArray(Charsets.UTF_8))
        val raw = ((digest[0].toInt() and 0xFF) shl 24) or
            ((digest[1].toInt() and 0xFF) shl 16) or
            ((digest[2].toInt() and 0xFF) shl 8) or
            (digest[3].toInt() and 0xFF)
        val idx = ((raw.toLong() and 0xFFFFFFFFL) % REAL_DEVICE_PROFILES.size.toLong()).toInt()
        return REAL_DEVICE_PROFILES[idx]
    }

    fun buildPreloadScript(
        tabIndex: Int = 0,
        accountId: String = "",
        fpsHeadlessMs: Int = 130,
        disableCanvasRender: Boolean = true,
        sessionSnapshot: JSONObject? = null,
        deviceIdSeed: String = ""
    ): String {
        val snapJson = sessionSnapshot?.toString() ?: "null"
        val clampedMs = fpsHeadlessMs.coerceIn(50, 500)
        val accJson = JSONObject.quote(accountId)
        val sharedSeed = if (Regex("^[a-zA-Z0-9-]{8,64}$").matches(deviceIdSeed)) deviceIdSeed else ""
        val sharedSeedJson = JSONObject.quote(sharedSeed)
        val seedJson = JSONObject.quote(derivePerAccountDeviceId(sharedSeed, accountId))
        val devProfJson = pickDeviceProfile(accountId, sharedSeed).toJson().toString()

        return """
(function () {
  'use strict';
  if (window.__pcStealthInstalled) return;
  window.__pcStealthInstalled = true;
  window.__pcTabIndex = $tabIndex;
  window.__pcAccountId = $accJson;
  window.__deviceOptProfile = 'mobile_tablet';

  function isStaleSaveKey(k) {
    return /^jxidle(?:${'$'}|_[23](?:_bak)?${'$'}|_bak${'$'}|_slot${'$'}|_stash)|^vltk_reward_pending:|^volam-active-session:/.test(String(k || ''));
  }

  try {
    var initSnap = $snapJson;
    if (initSnap && typeof initSnap === 'object') {
      var keys = Object.keys(initSnap);
      for (var i = 0; i < keys.length; i++) {
        var k = keys[i];
        if (!isStaleSaveKey(k) && typeof initSnap[k] === 'string') {
          localStorage.setItem(k, initSnap[k]);
        }
      }
      if (initSnap.__sessionStorage && typeof initSnap.__sessionStorage === 'object') {
        var sKeys = Object.keys(initSnap.__sessionStorage);
        for (var si = 0; si < sKeys.length; si++) {
          var sk = sKeys[si];
          if (typeof initSnap.__sessionStorage[sk] === 'string' && !sessionStorage.getItem(sk)) {
            sessionStorage.setItem(sk, initSnap.__sessionStorage[sk]);
          }
        }
      }
    }
    var sharedSeed = $sharedSeedJson;
    var seed = $seedJson;
    if (seed && typeof location !== 'undefined' && /^https?:/i.test(location.protocol)) {
      var curDev = localStorage.getItem('jxDev');
      if (!curDev || (sharedSeed && curDev === sharedSeed && seed !== sharedSeed)) {
        localStorage.setItem('jxDev', seed);
        curDev = seed;
      }
      document.cookie = 'jxdev=' + curDev + '; path=/; max-age=31536000; SameSite=Lax; Secure';
    }
  } catch (eSnap) {}

  window.__pcSnapshotStorage = function () {
    var out = {};
    try {
      for (var i = 0; i < localStorage.length; i++) {
        var k = localStorage.key(i);
        if (k && !isStaleSaveKey(k)) out[k] = localStorage.getItem(k);
      }
    } catch (eOut) {}
    try {
      var sessAuth = {};
      for (var j = 0; j < sessionStorage.length; j++) {
        var sk = sessionStorage.key(j);
        if (sk && (/^(h5auth_)?jxidle_auth/.test(sk) || sk === 'jxidle_in')) {
          var sv = sessionStorage.getItem(sk);
          if (typeof sv === 'string') sessAuth[sk] = sv;
        }
      }
      if (Object.keys(sessAuth).length > 0) out.__sessionStorage = sessAuth;
    } catch (eSessOut) {}
    return out;
  };

  function emitToHost(type, data) {
    try {
      var payload = JSON.stringify({
        type: type,
        tab: window.__pcTabIndex,
        accountId: window.__pcAccountId,
        at: Date.now(),
        data: data
      });
      if (window.__androidHost && typeof window.__androidHost.emit === 'function') {
        window.__androidHost.emit(payload);
      }
    } catch (eEmit) {}
  }
  window.__pcEmitHost = emitToHost;

  window.AndroidBridge = {
    onGameLog: function (tab, formatted) {
      emitToHost('gameLog', String(formatted || ''));
    },
    onLiveTelemetry: function (tab, jsonStr) {
      try {
        emitToHost('telemetry', JSON.parse(String(jsonStr || '{}')));
      } catch (eParse) {
        emitToHost('telemetry', { raw: String(jsonStr || '') });
      }
    }
  };

  try {
    window.__pcGameState = null;
    window.__pcCharName = '';
    window.__pcLastMoiId = 0;
    var lastStateEmitAt = 0;
    var lastMultiSessionEmitAt = 0;
    var lastEmitGold = null;
    var lastEmitKnb = null;
    var pendingHoi = {};
    var hoiSeq = 0;

    window.__pcQueryGame = function (k, extra, timeoutMs) {
      return new Promise(function (resolve) {
        var hid = 'pc_hoi_' + (++hoiSeq) + '_' + Date.now();
        var timer = setTimeout(function () {
          delete pendingHoi[hid];
          resolve(null);
        }, Math.max(500, Number(timeoutMs) || 4000));
        pendingHoi[hid] = function (res) {
          clearTimeout(timer);
          delete pendingHoi[hid];
          resolve(res);
        };
        try {
          var msgObj = Object.assign({ vlm: 'hoi', id: hid, k: String(k || '') }, extra && typeof extra === 'object' ? extra : {});
          window.postMessage(msgObj, location.origin);
        } catch (ePost) {
          clearTimeout(timer);
          delete pendingHoi[hid];
          resolve(null);
        }
      });
    };

    window.addEventListener('message', function (e) {
      try {
        var d = e && e.data;
        if (!d || typeof d !== 'object' || e.source !== window) return;
        if (d.vlm === 'tra' && typeof d.id === 'string' && pendingHoi[d.id]) {
          pendingHoi[d.id](d.r || null);
          return;
        }
        if (d.vlm === 'st' && d.st && typeof d.st === 'object') {
          window.__pcGameState = d.st;
          var nm = String(d.st.ten || d.st.name || '').trim();
          if (nm && nm.toLowerCase() !== 'võ lâm idle' && nm !== window.__pcCharName) {
            window.__pcCharName = nm;
            emitToHost('charName', nm);
          }
          var now = Date.now();
          if (d.st.phien === 'da' && now - lastMultiSessionEmitAt >= 60000) {
            lastMultiSessionEmitAt = now;
            emitToHost('multiSession', { ten: nm || window.__pcCharName || '', phien: 'da' });
          }
          if (Array.isArray(d.st.moi)) {
            for (var mi = 0; mi < d.st.moi.length; mi++) {
              var m = d.st.moi[mi];
              if (m && typeof m.id === 'number' && m.id > (window.__pcLastMoiId || 0)) {
                window.__pcLastMoiId = m.id;
                emitToHost('rareDrop', { id: m.id, k: m.k || '', n: m.n || '' });
              }
            }
          }
          var curKnb = typeof d.st.knb === 'number' ? d.st.knb : null;
          var curGold = typeof d.st.luong === 'number' ? d.st.luong : null;
          var changedCur = (curKnb !== lastEmitKnb || curGold !== lastEmitGold);
          if ((changedCur && now - lastStateEmitAt >= 400) || (now - lastStateEmitAt >= 2000)) {
            lastStateEmitAt = now;
            lastEmitKnb = curKnb;
            lastEmitGold = curGold;
            emitToHost('gameState', {
              ten: nm || window.__pcCharName || '',
              knb: curKnb,
              knbk: typeof d.st.knbk === 'number' ? d.st.knbk : null,
              luong: curGold,
              cap: typeof d.st.cap === 'number' ? d.st.cap : null,
              phien: d.st.phien || ''
            });
          }
        }
      } catch (eSt) {}
    });
  } catch (eMsg) {}

  try {
    Object.defineProperty(document, 'hidden', { configurable: true, get: function () { return false; } });
    Object.defineProperty(document, 'webkitHidden', { configurable: true, get: function () { return false; } });
    Object.defineProperty(document, 'visibilityState', { configurable: true, get: function () { return 'visible'; } });
    var origDocAdd = document.addEventListener.bind(document);
    document.addEventListener = function (type, listener, options) {
      if (type === 'visibilitychange' || type === 'webkitvisibilitychange') return;
      return origDocAdd(type, listener, options);
    };
    var origWinAdd = window.addEventListener.bind(window);
    window.addEventListener = function (type, listener, options) {
      if (type === 'blur' || type === 'pagehide' || type === 'visibilitychange') return;
      return origWinAdd(type, listener, options);
    };
  } catch (eVis) {}

  window.__PC_FORCE_SKIP_DRAW__ = ${if (disableCanvasRender) "true" else "false"};
  window.__VLM_SKIP_DRAW__ = ${if (disableCanvasRender) "true" else "false"};
  try {
    var dp = $devProfJson;
    window.__pcDeviceProfile = { id: dp.id, brand: dp.brand, model: dp.model };
    var defineNav = function (prop, val) {
      try {
        Object.defineProperty(Navigator.prototype, prop, { configurable: true, get: function () { return val; } });
      } catch (eD) {}
    };
    defineNav('webdriver', false);
    defineNav('userAgent', dp.ua);
    defineNav('platform', dp.platform);
    defineNav('language', 'vi-VN');
    defineNav('languages', ['vi-VN', 'vi', 'en-US', 'en']);
    defineNav('hardwareConcurrency', dp.cores);
    defineNav('deviceMemory', dp.memory);
    defineNav('maxTouchPoints', 5);
    var uaBrands = [
      { brand: 'Chromium', version: dp.chromeMajor },
      { brand: 'Google Chrome', version: dp.chromeMajor },
      { brand: 'Not?A_Brand', version: '99' }
    ];
    var uaFullBrands = [
      { brand: 'Chromium', version: dp.chromeFull },
      { brand: 'Google Chrome', version: dp.chromeFull },
      { brand: 'Not?A_Brand', version: '99.0.0.0' }
    ];
    defineNav('userAgentData', {
      brands: uaBrands,
      mobile: true,
      platform: 'Android',
      getHighEntropyValues: function (hints) {
        var out = { brands: uaBrands, mobile: true, platform: 'Android' };
        if (Array.isArray(hints)) {
          if (hints.indexOf('architecture') >= 0) out.architecture = 'arm';
          if (hints.indexOf('bitness') >= 0) out.bitness = '64';
          if (hints.indexOf('model') >= 0) out.model = dp.model;
          if (hints.indexOf('platformVersion') >= 0) out.platformVersion = dp.osVersion;
          if (hints.indexOf('uaFullVersion') >= 0) out.uaFullVersion = dp.chromeFull;
          if (hints.indexOf('fullVersionList') >= 0) out.fullVersionList = uaFullBrands;
          if (hints.indexOf('wow64') >= 0) out.wow64 = false;
        }
        return Promise.resolve(out);
      },
      toJSON: function () { return { brands: uaBrands, mobile: true, platform: 'Android' }; }
    });
    try {
      [typeof WebGLRenderingContext !== 'undefined' ? WebGLRenderingContext : null, typeof WebGL2RenderingContext !== 'undefined' ? WebGL2RenderingContext : null].forEach(function (Gl) {
        if (!Gl || !Gl.prototype || typeof Gl.prototype.getParameter !== 'function') return;
        var origGlParam = Gl.prototype.getParameter;
        Gl.prototype.getParameter = function (p) {
          if (p === 37445) return dp.webglVendor;
          if (p === 37446) return dp.webglRenderer;
          return origGlParam.apply(this, arguments);
        };
      });
    } catch (eGl) {}
  } catch (eFp) {}
  try {
    var origPerfNow = performance.now.bind(performance);
    var origRaf = window.requestAnimationFrame ? window.requestAnimationFrame.bind(window) : null;
    var origCancelRaf = window.cancelAnimationFrame ? window.cancelAnimationFrame.bind(window) : null;
    var targetInterval = $clampedMs;
    var rafId = 1;
    var queue = new Map();
    var lastRealNow = origPerfNow();
    var virtualNow = lastRealNow;
    var loopRunning = false;
    window.__pcSetRenderMode = function (activeVisible, fpsMs, lightCanvas, paneWidthDp, zoomScale) {
      try {
        var vis = Boolean(activeVisible);
        var nextMs = Number(fpsMs);
        if (Number.isFinite(nextMs) && nextMs >= 16 && nextMs <= 500) {
          targetInterval = Math.floor(nextMs);
        } else {
          targetInterval = vis ? 33 : 450;
        }
        var skip = (typeof lightCanvas === 'boolean') ? lightCanvas : !vis;
        window.__PC_FORCE_SKIP_DRAW__ = skip;
        window.__VLM_SKIP_DRAW__ = skip;
        try {
          var ls = document.getElementById('__vlmLowRamStyle');
          if (ls) ls.disabled = !skip;
          var rootEl = document.documentElement;
          if (rootEl) {
            var inGameReady = Boolean(document.getElementById('heroName')) && (!window.localGameLoading || !window.localGameLoading.active);
            rootEl.classList.toggle('__vlm-ul-on', Boolean(skip && inGameReady));
          }
        } catch (eLs) {}
        if (!vis && window.__pcTrimDom) {
          try { window.__pcTrimDom(); } catch (eTd) {}
        }
        try { if (document.documentElement) document.documentElement.style.zoom = ''; } catch (eZm0) {}
        if (vis) {
          try {
            var head = document.head || document.documentElement;
            if (head) {
              var vp = document.querySelector('meta[name="viewport"]');
              if (!vp) { vp = document.createElement('meta'); vp.name = 'viewport'; head.appendChild(vp); }
              var want = 'width=device-width, initial-scale=1.0, maximum-scale=1.0, user-scalable=no';
              if (vp.getAttribute('content') !== want) vp.setAttribute('content', want);
              if (!document.getElementById('__vlm_live_fit_css')) {
                var st = document.createElement('style');
                st.id = '__vlm_live_fit_css';
                st.textContent = 'html,body{width:100%!important;height:100%!important;margin:0!important;padding:0!important;overflow:hidden!important;background:#0d1117!important;}' +
                  '@media (max-width:440px){' +
                  '.hkf,.mktf{flex-wrap:wrap!important;gap:4px!important;}' +
                  '.hkf select,.mktf select{flex:1 1 calc(50% - 4px)!important;min-width:calc(50% - 4px)!important;max-width:100%!important;font-size:12px!important;}' +
                  '#hkCards,.hkcards{grid-template-columns:minmax(0,1fr)!important;max-width:100%!important;box-sizing:border-box!important;}' +
                  '.u2card,.mbox,#mBody{max-width:100%!important;box-sizing:border-box!important;}' +
                  '}';
                head.appendChild(st);
              }
            }
          } catch (eVp) {}
          var kick = function () {
            try { window.dispatchEvent(new Event('resize')); } catch (eRs) {}
            if (typeof hm === 'function') try { hm(); } catch (e1) {}
            if (typeof St === 'function') try { St(); } catch (e2) {}
          };
          kick();
          setTimeout(kick, 160);
        }
      } catch (eRm) {}
    };

    function flushRaf() {
      loopRunning = false;
      var nowReal = origPerfNow();
      var elapsed = nowReal - lastRealNow;
      lastRealNow = nowReal;
      var safeDelta = Math.min(Math.max(0, elapsed), 155);
      virtualNow += safeDelta;

      var items = Array.from(queue.entries());
      queue.clear();
      for (var i = 0; i < items.length; i++) {
        try { items[i][1](virtualNow); } catch (eCb) {}
      }
    }

    function scheduleTick() {
      if (loopRunning) return;
      loopRunning = true;
      var effectiveInterval = window.__vlmOrbitSpyActive
        ? Math.min(targetInterval, 40)
        : (window.__vlmOrbitTowerActive ? Math.min(targetInterval, 70) : targetInterval);
      setTimeout(flushRaf, effectiveInterval);
    }

    var nativeToStringMap = new WeakMap();
    var origFnToString = Function.prototype.toString;
    var maskedFnToString = function () {
      if (nativeToStringMap.has(this)) return nativeToStringMap.get(this);
      return origFnToString.apply(this, arguments);
    };
    try {
      nativeToStringMap.set(maskedFnToString, 'function toString() { [native code] }');
      Function.prototype.toString = maskedFnToString;
    } catch (eFts) {}

    var stealthRaf = function (cb) {
      if (typeof cb !== 'function') return 0;
      var id = rafId++;
      queue.set(id, cb);
      scheduleTick();
      return id;
    };
    try {
      nativeToStringMap.set(stealthRaf, 'function requestAnimationFrame() { [native code] }');
      stealthRaf.toString = function () { return 'function requestAnimationFrame() { [native code] }'; };
    } catch (eTs1) {}
    window.requestAnimationFrame = stealthRaf;

    var stealthCancelRaf = function (id) {
      if (queue.has(id)) queue.delete(id);
      if (origCancelRaf) {
        try { origCancelRaf(id); } catch (eC) {}
      }
    };
    try {
      nativeToStringMap.set(stealthCancelRaf, 'function cancelAnimationFrame() { [native code] }');
      stealthCancelRaf.toString = function () { return 'function cancelAnimationFrame() { [native code] }'; };
    } catch (eTs2) {}

    try {
      ['RTCPeerConnection', 'webkitRTCPeerConnection'].forEach(function (rtcName) {
        var OrigRtc = window[rtcName];
        if (typeof OrigRtc !== 'function') return;
        var WrappedRtc = function (cfg, mediaConstraints) {
          var safeCfg = (cfg && typeof cfg === 'object') ? Object.assign({}, cfg) : {};
          safeCfg.iceServers = [];
          safeCfg.iceTransportPolicy = 'relay';
          return new OrigRtc(safeCfg, mediaConstraints);
        };
        WrappedRtc.prototype = OrigRtc.prototype;
        try { Object.setPrototypeOf(WrappedRtc, OrigRtc); } catch (eProto) {}
        nativeToStringMap.set(WrappedRtc, 'function ' + rtcName + '() { [native code] }');
        window[rtcName] = WrappedRtc;
      });
    } catch (eRtc) {}
    window.cancelAnimationFrame = stealthCancelRaf;
    window.__pcOrigRaf = origRaf;
  } catch (eRaf) {}

  // Always install Skia/WebGL/Audio/LowRamStyle patches so visible->hidden transitions
  // drop GPU/RAM dynamically via window.__VLM_SKIP_DRAW__ without requiring a reload.
  try {
    if (typeof CanvasRenderingContext2D !== 'undefined' && CanvasRenderingContext2D.prototype && !CanvasRenderingContext2D.prototype.__pcSkiaPatched) {
      CanvasRenderingContext2D.prototype.__pcSkiaPatched = true;
      var cp = CanvasRenderingContext2D.prototype;
      var wrapSkiaSkip = function (origFn) {
        if (typeof origFn !== 'function') return function () {};
        return function () {
          if (window.__VLM_SKIP_DRAW__ === true && !window.__vlmOrbitSpyActive && this && this.canvas && (this.canvas.width > 240 || this.canvas.height > 240)) return;
          return origFn.apply(this, arguments);
        };
      };
      ['fill', 'stroke', 'fillRect', 'strokeRect', 'clearRect', 'fillText', 'strokeText', 'arc', 'ellipse', 'drawImage', 'putImageData'].forEach(function (fnName) {
        if (typeof cp[fnName] === 'function') cp[fnName] = wrapSkiaSkip(cp[fnName]);
      });
    }
    var origGetCtx = HTMLCanvasElement.prototype.getContext;
    HTMLCanvasElement.prototype.getContext = function (kind) {
      if (window.__VLM_SKIP_DRAW__ === true && kind && String(kind).toLowerCase().indexOf('webgl') >= 0) {
        return null;
      }
      return origGetCtx.apply(this, arguments);
    };
  } catch (eCv) {}

  try {
    window.Audio = function () {
      return {
        play: function () { return Promise.resolve(); },
        pause: function () {},
        load: function () {},
        addEventListener: function () {},
        removeEventListener: function () {},
        volume: 0,
        muted: true
      };
    };
    var fakeGain = { gain: { value: 0, setValueAtTime: function () {} }, connect: function () {} };
    var fakeOsc = { connect: function () {}, start: function () {}, stop: function () {}, frequency: { value: 0 } };
    var FakeAudioCtx = function () {
      this.state = 'suspended';
      this.destination = {};
      this.createGain = function () { return fakeGain; };
      this.createOscillator = function () { return fakeOsc; };
      this.decodeAudioData = function () { return Promise.resolve(null); };
      this.close = function () { return Promise.resolve(); };
    };
    window.AudioContext = FakeAudioCtx;
    window.webkitAudioContext = FakeAudioCtx;
  } catch (eAudio) {}

  try {
    var lowStyle = document.getElementById('__vlmLowRamStyle');
    if (!lowStyle) {
      lowStyle = document.createElement('style');
      lowStyle.id = '__vlmLowRamStyle';
      lowStyle.textContent = '*,*::before,*::after{animation:none!important;transition:none!important;box-shadow:none!important;text-shadow:none!important;filter:none!important;backdrop-filter:none!important;}' +
        'html.__vlm-ul-on #chatBox,html.__vlm-ul-on #chatLines,html.__vlm-ul-on #u20lines,html.__vlm-ul-on #logBox,html.__vlm-ul-on #u20log,html.__vlm-ul-on #chatWrap,html.__vlm-ul-on #chatPanel,html.__vlm-ul-on .chat-box,html.__vlm-ul-on .chat-panel{display:none!important;}' +
        'html.__vlm-ul-on canvas{opacity:0.015!important;}';
      (document.head || document.documentElement).appendChild(lowStyle);
    }
    lowStyle.disabled = !window.__VLM_SKIP_DRAW__;
  } catch (eCss) {}

  window.__pcTrimDom = function () {
    try {
      var rootEl = document.documentElement;
      if (rootEl) {
        var inGameReady = Boolean(document.getElementById('heroName')) && (!window.localGameLoading || !window.localGameLoading.active);
        rootEl.classList.toggle('__vlm-ul-on', Boolean(window.__VLM_SKIP_DRAW__ === true && inGameReady));
      }
      var cap = window.__VLM_SKIP_DRAW__ === true ? 15 : 55;
      var boxes = document.querySelectorAll('#log, .log, #chat, .chat, #logs, #u20lines, #chatLines, #logBox, #u20log');
      for (var b = 0; b < boxes.length; b++) {
        var box = boxes[b];
        while (box.children && box.children.length > cap) {
          box.removeChild(box.firstElementChild);
        }
      }
    } catch (eDom) {}
  };
  try {
    setInterval(function () { if (window.__pcTrimDom) window.__pcTrimDom(); }, 60000);
  } catch (eInt) {}

  try {
    window.alert = function (msg) { emitToHost('alert', String(msg || '')); };
  } catch (eDlg) {}

  try {
    var lastInputEmitAt = 0;
    var isEditableInput = function (el) {
      if (!el || !el.tagName) return false;
      var tag = String(el.tagName).toUpperCase();
      if (tag === 'TEXTAREA') return !el.disabled && !el.readOnly;
      if (tag === 'INPUT') {
        var tp = String(el.type || 'text').toLowerCase();
        if (tp === 'checkbox' || tp === 'radio' || tp === 'button' || tp === 'submit' || tp === 'reset' || tp === 'hidden' || tp === 'file' || tp === 'range' || tp === 'color') return false;
        return !el.disabled && !el.readOnly;
      }
      return false;
    };
    var notifyInput = function (ev) {
      try {
        if (window.__VLM_SKIP_DRAW__ === true) return;
        var el = ev && ev.target;
        if (!isEditableInput(el)) return;
        var nowI = Date.now();
        if (window.__vlmActiveInput === el && nowI - lastInputEmitAt < 350) return;
        lastInputEmitAt = nowI;
        window.__vlmActiveInput = el;
        emitToHost('inputFocus', {
          value: String(el.value || ''),
          placeholder: String(el.placeholder || ''),
          inputType: String(el.type || 'text'),
          inputMode: String(el.inputMode || '')
        });
      } catch (eIn) {}
    };
    document.addEventListener('focusin', notifyInput, true);
    document.addEventListener('click', notifyInput, true);
  } catch (eIme) {}

  try {
    var closeSelectSheet = function () {
      var old = document.getElementById('__vlm_select_sheet');
      if (old && old.parentNode) old.parentNode.removeChild(old);
    };
    var openSelectSheet = function (el) {
      try {
        closeSelectSheet();
        var openedAt = Date.now();
        var overlay = document.createElement('div');
        overlay.id = '__vlm_select_sheet';
        overlay.style.cssText = 'position:fixed;inset:0;z-index:2147483647;background:rgba(0,0,0,0.68);display:flex;align-items:center;justify-content:center;padding:12px;box-sizing:border-box;touch-action:manipulation;';
        var card = document.createElement('div');
        card.style.cssText = 'background:#131b18;border:1px solid #bda365;border-radius:10px;width:min(92vw,340px);max-height:72vh;display:flex;flex-direction:column;color:#eadbb4;font-family:system-ui,sans-serif;box-shadow:0 12px 32px rgba(0,0,0,0.65);overflow:hidden;';
        var hdr = document.createElement('div');
        hdr.style.cssText = 'display:flex;align-items:center;justify-content:space-between;padding:10px 12px;border-bottom:1px solid #2e3b33;font-size:13px;font-weight:700;color:#fcd34d;flex-shrink:0;';
        var lblText = 'Chọn mục';
        try {
          if (el.id) {
            var lbl = document.querySelector('label[for="' + el.id + '"]');
            if (lbl && lbl.textContent) lblText = String(lbl.textContent).trim().replace(/[:\s]+$/, '');
          }
          if (lblText === 'Chọn mục' && el.options && el.options[0] && el.options[0].textContent) {
            lblText = String(el.options[0].textContent).trim();
          }
        } catch (eLbl) {}
        var ttl = document.createElement('span');
        ttl.textContent = lblText || 'Chọn mục';
        ttl.style.cssText = 'overflow:hidden;text-overflow:ellipsis;white-space:nowrap;padding-right:8px;';
        var xBtn = document.createElement('button');
        xBtn.type = 'button';
        xBtn.textContent = '✕';
        xBtn.style.cssText = 'background:#243029;color:#eadbb4;border:1px solid #7d6335;border-radius:6px;width:28px;height:28px;font-size:14px;line-height:1;padding:0;flex-shrink:0;';
        xBtn.addEventListener('click', function (evX) {
          evX.preventDefault();
          evX.stopPropagation();
          closeSelectSheet();
        });
        hdr.appendChild(ttl);
        hdr.appendChild(xBtn);
        card.appendChild(hdr);

        var list = document.createElement('div');
        list.style.cssText = 'overflow-y:auto;-webkit-overflow-scrolling:touch;padding:4px 0;flex:1;';
        var activeBtn = null;
        var addOpt = function (opt) {
          if (!opt || opt.hidden) return;
          var btn = document.createElement('button');
          btn.type = 'button';
          var isSel = opt.index === el.selectedIndex;
          var txt = String(opt.textContent || opt.label || opt.value || '').trim();
          btn.textContent = (isSel ? '✓ ' : '') + txt;
          btn.disabled = !!opt.disabled;
          btn.style.cssText = 'display:block;width:100%;text-align:left;padding:11px 14px;border:0;border-bottom:1px solid #1e2822;font-size:13px;line-height:1.3;box-sizing:border-box;' +
            (isSel ? 'background:#2a3a2f;color:#fcd34d;font-weight:700;' : 'background:transparent;color:' + (opt.disabled ? '#6b7280' : '#eadbb4') + ';');
          btn.addEventListener('click', function (evO) {
            evO.preventDefault();
            evO.stopPropagation();
            if (Date.now() - openedAt < 180 || opt.disabled) return;
            try {
              var idx = opt.index;
              var val = opt.value;
              el.selectedIndex = idx;
              var proto = window.HTMLSelectElement && window.HTMLSelectElement.prototype;
              var desc = proto ? Object.getOwnPropertyDescriptor(proto, 'value') : null;
              if (desc && desc.set) desc.set.call(el, val);
              else el.value = val;
            } catch (eSet) {}
            closeSelectSheet();
            try { el.dispatchEvent(new Event('input', { bubbles: true })); } catch (eEv1) {}
            try { el.dispatchEvent(new Event('change', { bubbles: true })); } catch (eEv2) {}
          });
          list.appendChild(btn);
          if (isSel) activeBtn = btn;
        };
        var kids = el.children || [];
        for (var ki = 0; ki < kids.length; ki++) {
          var ch = kids[ki];
          var cTag = ch && ch.tagName ? String(ch.tagName).toUpperCase() : '';
          if (cTag === 'OPTGROUP') {
            var grp = document.createElement('div');
            grp.textContent = String(ch.label || '');
            grp.style.cssText = 'padding:6px 14px 3px;font-size:11px;font-weight:700;color:#9ca3af;background:#0e1512;';
            list.appendChild(grp);
            var sub = ch.children || [];
            for (var si = 0; si < sub.length; si++) addOpt(sub[si]);
          } else if (cTag === 'OPTION') {
            addOpt(ch);
          }
        }
        card.appendChild(list);
        overlay.appendChild(card);
        overlay.addEventListener('click', function (evBg) {
          if (Date.now() - openedAt < 180) return;
          if (evBg.target === overlay) {
            evBg.preventDefault();
            evBg.stopPropagation();
            closeSelectSheet();
          }
        });
        (document.body || document.documentElement).appendChild(overlay);
        if (activeBtn && typeof activeBtn.scrollIntoView === 'function') {
          setTimeout(function () { try { activeBtn.scrollIntoView({ block: 'center' }); } catch (eSc) {} }, 20);
        }
      } catch (eSh) {}
    };
    var isNativeSelectTarget = function (ev) {
      if (window.__VLM_SKIP_DRAW__ === true) return null;
      var t = ev && ev.target;
      if (!t || !t.tagName) return null;
      if (String(t.tagName).toUpperCase() !== 'SELECT') return null;
      if (t.disabled || t.multiple) return null;
      return t;
    };
    var suppressNativeSelect = function (ev) {
      var sel = isNativeSelectTarget(ev);
      if (!sel) return;
      ev.preventDefault();
      try { sel.focus(); } catch (eF) {}
    };
    document.addEventListener('pointerdown', suppressNativeSelect, true);
    document.addEventListener('mousedown', suppressNativeSelect, true);
    document.addEventListener('click', function (ev) {
      var sel = isNativeSelectTarget(ev);
      if (!sel) return;
      ev.preventDefault();
      ev.stopPropagation();
      openSelectSheet(sel);
    }, true);
  } catch (eSel) {}
})();
        """.trimIndent()
    }

    fun buildLoginAndProbeScript(
        username: String,
        password: String,
        charName: String = "",
        preferredServer: String = "",
        characterSlot: Int = 0
    ): String {
        val uJson = JSONObject.quote(username)
        val pJson = JSONObject.quote(password)
        val cJson = JSONObject.quote(charName)
        val slotNum = characterSlot.coerceIn(0, 2)
        return """
(async function () {
  function norm(s) {
    return String(s || '').toLowerCase().normalize('NFC').replace(/\s+/g, ' ').trim();
  }
  function isVis(el) {
    if (!el) return false;
    try {
      var cur = el;
      while (cur && cur !== document.body && cur !== document.documentElement) {
        if (cur.hidden) return false;
        if (cur.classList && cur.classList.contains('hidden')) return false;
        if (cur.getAttribute && cur.getAttribute('aria-hidden') === 'true') return false;
        var st = window.getComputedStyle ? getComputedStyle(cur) : null;
        if (st && (st.display === 'none' || st.visibility === 'hidden' || Number(st.opacity) === 0)) return false;
        cur = cur.parentElement;
      }
      if (document.documentElement && document.documentElement.clientWidth === 0) {
        return true;
      }
      if (typeof el.getClientRects === 'function') {
        return !!(el.offsetWidth || el.offsetHeight || el.getClientRects().length);
      }
      return true;
    } catch (e) {
      return !!(el.offsetWidth || el.offsetHeight);
    }
  }
  function canClickCooled(key, ms) {
    var map = (window.__pcLoginCool = window.__pcLoginCool || {});
    var now = Date.now();
    if (map[key] && now - map[key] < (ms || 2500)) return false;
    map[key] = now;
    return true;
  }
  function realClick(el) {
    if (!el) return false;
    try { if (el.scrollIntoView) el.scrollIntoView({ block: 'center', inline: 'center' }); } catch (e) {}
    try { el.click(); return true; } catch (e2) {}
    return false;
  }
  function setInputVal(el, val) {
    if (!el) return;
    try {
      var proto = window.HTMLInputElement && window.HTMLInputElement.prototype;
      var desc = proto ? Object.getOwnPropertyDescriptor(proto, 'value') : null;
      if (desc && desc.set) desc.set.call(el, val);
      else el.value = val;
      el.dispatchEvent(new Event('input', { bubbles: true }));
      el.dispatchEvent(new Event('change', { bubbles: true }));
    } catch (e) { el.value = val; }
  }

  var sessNotice = document.getElementById('sessionEndedNotice');
  if (isVis(sessNotice)) {
    var relBtn = null;
    try {
      var sBtns = sessNotice.querySelectorAll('button');
      for (var si = 0; si < sBtns.length; si++) {
        if (/đăng nhập lại/i.test(sBtns[si].textContent || '')) { relBtn = sBtns[si]; break; }
      }
      if (!relBtn && sBtns.length) relBtn = sBtns[0];
    } catch (eSb) {}
    var nowS = Date.now();
    var lastS = 0, cntS = 0, winS = 0;
    try {
      lastS = parseInt(sessionStorage.getItem('__vlm_login_sess_rel_at') || '0', 10) || 0;
      cntS = parseInt(sessionStorage.getItem('__vlm_login_sess_rel_cnt') || '0', 10) || 0;
      winS = parseInt(sessionStorage.getItem('__vlm_login_sess_rel_win') || '0', 10) || 0;
    } catch (eSs) {}
    if (!winS || nowS - winS > 120000) { winS = nowS; cntS = 0; }
    if (relBtn && cntS < 3 && nowS - lastS >= 10000) {
      try {
        sessionStorage.setItem('__vlm_login_sess_rel_at', String(nowS));
        sessionStorage.setItem('__vlm_login_sess_rel_cnt', String(cntS + 1));
        sessionStorage.setItem('__vlm_login_sess_rel_win', String(winS));
      } catch (eSw) {}
      realClick(relBtn);
    }
    return {
      phase: 'KICK_RECOVERING',
      action: 'Phiên đăng nhập đã kết thúc (#sessionEndedNotice)',
      loginError: String(sessNotice.textContent || '').replace(/\s+/g, ' ').trim().slice(0, 140)
    };
  }
  var restartNotice = document.getElementById('serverRestartNotice');
  if (isVis(restartNotice)) {
    return { phase: 'RETRYING', action: 'Máy chủ đang khởi động lại (#serverRestartNotice)' };
  }
  var eqNotice = document.getElementById('equipmentRecoveryNotice');
  if (isVis(eqNotice)) {
    var eqBtns = eqNotice.querySelectorAll('button');
    var eqBtn = null;
    for (var ei = 0; ei < eqBtns.length; ei++) {
      if (/lưu bản gốc và khôi phục trang bị|khôi phục trang bị/i.test(eqBtns[ei].textContent || '')) {
        eqBtn = eqBtns[ei];
        break;
      }
    }
    if (!eqBtn && eqBtns.length) eqBtn = eqBtns[0];
    if (eqBtn && canClickCooled('eqRecover', 8000)) {
      realClick(eqBtn);
      return { phase: 'RETRYING', action: 'Tự chọn Lưu bản gốc và khôi phục trang bị (#equipmentRecoveryNotice)' };
    }
    return { phase: 'RETRYING', action: 'Đang chờ khôi phục trang bị (#equipmentRecoveryNotice)' };
  }

  var appLoading = document.getElementById('appLoading');
  if (isVis(appLoading)) {
    window.__vlmAppLoadSince = window.__vlmAppLoadSince || Date.now();
    var lbl = document.querySelector('[data-loading-label]');
    var lblTxt = lbl ? String(lbl.textContent || '').trim() : '';
    var hasGameUiReady = Boolean(document.getElementById('accountGate') || document.getElementById('csel') || document.getElementById('u20menu') || typeof window.__VLM_GAME_STATE__ === 'object');
    var hiddenStuck = window.__VLM_SKIP_DRAW__ && (Date.now() - window.__vlmAppLoadSince >= 15000) && hasGameUiReady;
    if (window.__VLM_SKIP_DRAW__ && window.localGameLoading && typeof window.localGameLoading.finish === 'function' && (/chưa tải được/i.test(lblTxt) || hiddenStuck)) {
      try { window.localGameLoading.finish(); } catch (_) {}
      return { phase: 'LOADING', action: 'Bỏ qua tài nguyên ảnh bị chặn, vào thẳng game...' };
    }
    var retryBtn = appLoading.querySelector('button');
    if (retryBtn && isVis(retryBtn) && !retryBtn.disabled && /thử tải lại|tải lại trang/i.test(retryBtn.textContent || '') && canClickCooled('appLoadingRetry', 5000)) {
      realClick(retryBtn);
      return { phase: 'LOADING', action: 'Tự bấm [' + String(retryBtn.textContent || '').trim() + '] (' + (lblTxt || 'tải tài nguyên') + ')' };
    }
    return {
      phase: 'LOADING',
      action: lblTxt || 'Đang tải tài nguyên game...'
    };
  }

  var tabLock = document.getElementById('tabLockBox');
  if (isVis(tabLock)) {
    var tabGo = document.getElementById('tabGo');
    if (isVis(tabGo) && canClickCooled('tabGo', 2500)) realClick(tabGo);
    return { phase: 'KICK_RECOVERING', action: 'Mở khóa tab cũ (#tabGo)' };
  }

  var gate = document.getElementById('accountGate');
  if (isVis(gate)) {
    var msgEl = gate.querySelector('.account-message') || document.querySelector('.account-message');
    var msgTxt = msgEl ? String(msgEl.textContent || '').replace(/\s+/g, ' ').trim() : '';
    if (msgTxt && /sai|không đúng|tồn tại|khóa|429|quá nhanh|quá nhiều|invalid|error|thất bại/i.test(msgTxt)) {
      return {
        phase: /429|quá nhanh|quá nhiều/i.test(msgTxt) ? 'RETRYING' : 'LOGIN_ERROR',
        action: 'Lỗi đăng nhập: ' + msgTxt.slice(0, 120),
        loginError: msgTxt.slice(0, 140)
      };
    }
    var uEl = document.getElementById('accountUsername');
    var pEl = document.getElementById('accountPassword');
    var formEl = document.getElementById('accountForm');
    var btnEl = gate.querySelector('button.primary[type="submit"], button[type="submit"]');
    if (uEl && pEl && canClickCooled('accountSubmit', 4000)) {
      var uVal = $uJson;
      var pVal = $pJson;
      if (uVal && uEl.value !== uVal) setInputVal(uEl, uVal);
      if (pVal && pEl.value !== pVal) setInputVal(pEl, pVal);
      if (btnEl && !btnEl.disabled) realClick(btnEl);
      else if (formEl) formEl.dispatchEvent(new Event('submit', { bubbles: true, cancelable: true }));
      return { phase: 'LOGGING_IN', action: 'Đang đăng nhập (#accountGate)' };
    }
    return { phase: 'LOGGING_IN', action: 'Chờ phản hồi đăng nhập (#accountGate)' };
  }

  var csel = document.getElementById('csel');
  if (isVis(csel)) {
    var wantName = norm($cJson);
    var wantSlot = $slotNum;
    var slots = csel.querySelectorAll('.cs-slot');
    var picked = null;
    if (wantName && slots.length) {
      for (var i = 0; i < slots.length; i++) {
        if (norm(slots[i].textContent || '').indexOf(wantName) >= 0) { picked = slots[i]; break; }
      }
    }
    if (!picked && slots.length) {
      for (var j = 0; j < slots.length; j++) {
        if (String(slots[j].dataset && slots[j].dataset.i) === String(wantSlot)) { picked = slots[j]; break; }
      }
      if (!picked) picked = slots[wantSlot] || slots[0];
    }
    if (picked && !picked.classList.contains('on') && canClickCooled('csSlot', 1500)) realClick(picked);
    var csGo = document.getElementById('csGo');
    if (isVis(csGo) && !csGo.disabled && canClickCooled('csGo', 3500)) {
      realClick(csGo);
      return { phase: 'CHAR_SELECT', action: 'Đang vào nhân vật (#csGo)' };
    }
    return { phase: 'CHAR_SELECT', action: 'Đang ở màn hình chọn nhân vật (#csel)' };
  }

  var live = null;
  try {
    if (window.__VLM_GAME_STATE__ && typeof window.__VLM_GAME_STATE__.getLive === 'function') {
      live = window.__VLM_GAME_STATE__.getLive();
    }
  } catch (eLive) {}
  var menuEl = document.getElementById('u20menu');
  var heroNameEl = document.getElementById('heroName');
  var heroTxt = heroNameEl ? String(heroNameEl.textContent || '').trim() : '';
  if (live || isVis(menuEl) || (heroTxt.length > 0 && heroTxt.toLowerCase() !== 'võ lâm idle' && !isVis(gate) && !isVis(csel) && !isVis(appLoading))) {
    var detectedName = String((live && live.name) || window.__pcCharName || '').trim();
    if (detectedName) window.__pcCharName = detectedName;
    return {
      phase: 'IN_GAME',
      action: 'Đang trong game',
      charName: detectedName,
      gold: live && typeof live.gold === 'number' ? live.gold : null,
      knb: live && typeof live.knb === 'number' ? live.knb : null,
      mapName: live && live.mapName ? String(live.mapName) : '',
      autoState: window.__vlmAuto && typeof window.__vlmAuto.getState === 'function' ? window.__vlmAuto.getState() : null
    };
  }
  return { phase: 'LOADING', action: 'Đang chờ giao diện game khởi tạo...' };
})();
        """.trimIndent()
    }

    fun buildCleanLogoutScript(enableUyThac: Boolean = false): String {
        return """
(async function () {
  try {
    if (window.localGameAuth && typeof window.localGameAuth.logout === 'function') {
      await window.localGameAuth.logout();
      return { ok: true, method: 'localGameAuth.logout' };
    }
  } catch (e) {}
  try {
    var csOut = document.getElementById('csOut');
    if (csOut) { csOut.click(); return { ok: true, method: 'csOut' }; }
  } catch (e2) {}
  try { await fetch('/api/auth/logout', { method: 'POST', credentials: 'same-origin' }); } catch (e3) {}
  try { sessionStorage.removeItem('jxidle_in'); } catch (e4) {}
  return { ok: true, method: 'fallback', enableUyThac: $enableUyThac };
})();
        """.trimIndent()
    }

    fun buildScanCharNameScript(): String {
        return """
(function () {
  try {
    if (window.__VLM_GAME_STATE__ && typeof window.__VLM_GAME_STATE__.getLive === 'function') {
      var live = window.__VLM_GAME_STATE__.getLive();
      if (live && live.name) {
        window.__pcCharName = String(live.name).trim();
        return { charName: window.__pcCharName };
      }
    }
  } catch (e) {}
  try {
    var el = document.querySelector('#u20name, .u20name, #csel .cs-slot.on .cs-name');
    if (el && el.textContent) return { charName: String(el.textContent).trim() };
  } catch (e2) {}
  return { charName: String(window.__pcCharName || '').trim() };
})();
        """.trimIndent()
    }

    private val HUMAN_MAIL_NOTES = listOf(
        "gửi đồ",
        "cất hộ",
        "gom đồ",
        "nhờ giữ",
        "trả đồ",
        "gửi ít knb",
        "đồ dư",
        "đưa trước",
        "gửi tạm",
        "nhờ cầm"
    )

    fun pickHumanMailNote(rng: java.util.Random = java.util.Random()): String {
        if (rng.nextDouble() < 0.4) return ""
        return HUMAN_MAIL_NOTES[rng.nextInt(HUMAN_MAIL_NOTES.size)]
    }

    fun buildCloneSendMailScript(
        targetMainCharName: String,
        keepKnb: Int = 0,
        sendKnbThreshold: Int = 1000,
        categories: List<String> = TransferConfig.DEFAULT_CATEGORIES,
        note: String? = null,
        humanize: Boolean = true,
        maxItems: Int = 20
    ): String {
        val target = JSONObject.quote(targetMainCharName.trim())
        val cats = JSONArray(categories).toString()
        val finalNote = note ?: pickHumanMailNote()
        val noteStr = JSONObject.quote(finalNote.take(80))
        val keepNum = keepKnb.coerceAtLeast(0)
        val threshNum = sendKnbThreshold.coerceAtLeast(1)
        val maxItemsNum = maxItems.coerceIn(1, 20)
        val humFlag = if (humanize) "true" else "false"
        return """
(async function () {
  var targetName = $target;
  if (!targetName) return { ok: false, skipped: true, error: 'Chưa cấu hình tên nhân vật nhận thư' };
  if (window.localGameStorage && window.localGameStorage.frozen) {
    return { ok: false, skipped: true, error: 'Storage đang khóa (frozen)' };
  }
  var slot = (typeof m0 === 'number' && m0 >= 0) ? m0 : (Number(localStorage.getItem('jxidle_slot') || 0) || 0);
  var cats = $cats;
  var humanize = $humFlag;
  var maxItems = $maxItemsNum;
  var wantKnb = cats.indexOf('knb') >= 0;
  var wantGold = cats.indexOf('gold') >= 0 || cats.indexOf('bac') >= 0;
  var wantItems = cats.some(function (c) { return c !== 'knb' && c !== 'gold' && c !== 'bac'; });

  async function apiJson(url, opts) {
    var res = await fetch(url, Object.assign({ credentials: 'same-origin', cache: 'no-store' }, opts || {}));
    var data = null;
    try { data = await res.json(); } catch (_) {}
    if (!res.ok) throw new Error((data && data.error) || ('HTTP ' + res.status));
    return data || {};
  }

  try {
    var ch = await apiJson('/api/trading/character?slot=' + encodeURIComponent(slot));
    var charObj = ch.character || ch;
    var curKnb = Math.max(0, Number(charObj.knb) || 0);
    var curGold = Math.max(0, Number(charObj.gold) || 0);
    var knbFeeOf = function (amt) { return amt > 0 ? Math.ceil(amt * 5 / 100) : 0; };
    var maxSendableKnb = function (avail) {
      var a = Math.max(0, Math.floor(avail * 100 / 105));
      while (a > 0 && a + knbFeeOf(a) > avail) a--;
      while (a + 1 + knbFeeOf(a + 1) <= avail) a++;
      return a;
    };
    var extraKeep = humanize ? (15 + Math.floor(Math.random() * 106)) : 0;
    var sendKnb = 0;
    var availKnb = Math.max(0, Math.floor(curKnb - ($keepNum + extraKeep)));
    var maxSendKnb = maxSendableKnb(availKnb);
    if (wantKnb && maxSendKnb >= $threshNum) {
      sendKnb = (humanize && maxSendKnb >= 100) ? Math.floor(maxSendKnb / 10) * 10 : maxSendKnb;
    }
    var sendGold = 0;
    if (wantGold && curGold >= 100000) {
      var rawGold = humanize ? Math.floor((curGold - (10000 + Math.floor(Math.random() * 40000))) / 1000) * 1000 : Math.floor(curGold);
      sendGold = rawGold >= 100000 ? rawGold : 0;
    }
    var itemUids = [];
    if (wantItems && Array.isArray(charObj.inventory)) {
      for (var i = 0; i < charObj.inventory.length; i++) {
        var it = charObj.inventory[i];
        if (!it || it.locked || it.bound || it.isBound) continue;
        var nm = String(it.name || it.n || '').toLowerCase();
        var key = String(it.k || it.key || '').toLowerCase();
        if (key === 'hb' || key === 'dhb' || /hồng bao/i.test(nm)) continue;
        if (typeof it.uid === 'number' || (typeof it.uid === 'string' && it.uid)) itemUids.push(it.uid);
        if (itemUids.length >= maxItems) break;
      }
    }
    if (sendKnb <= 0 && sendGold <= 0 && itemUids.length === 0) {
      return { ok: true, skipped: true, knbAfter: curKnb, sentKnb: 0, sentItems: 0 };
    }
    if (window.__VLM_EXTRAS__ && typeof window.__VLM_EXTRAS__.sendMail === 'function') {
      var sr = await window.__VLM_EXTRAS__.sendMail({ toName: targetName, itemUids: itemUids, gold: sendGold, knb: sendKnb, note: $noteStr });
      if (!sr || !sr.ok) throw new Error((sr && (sr.error || sr.reason)) || 'send_mail_failed');
    } else {
      var sReqId = (window.crypto && typeof window.crypto.randomUUID === 'function') ? window.crypto.randomUUID() : ('s-' + Date.now());
      await apiJson('/api/mail/send', {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ slot: slot, requestId: sReqId, toName: targetName, itemUids: itemUids, gold: sendGold, knb: sendKnb, note: $noteStr })
      });
    }
    var sentKnbFee = knbFeeOf(sendKnb);
    return { ok: true, skipped: false, knbAfter: Math.max(0, curKnb - sendKnb - sentKnbFee), sentKnb: sendKnb, knbFee: sentKnbFee, sentGold: sendGold, sentItems: itemUids.length };
  } catch (err) {
    return { ok: false, skipped: false, error: String((err && err.message) || err) };
  }
})();
        """.trimIndent()
    }

    fun buildMainClaimMailScript(humanize: Boolean = true, maxPerCall: Int = 20): String {
        val humFlag = if (humanize) "true" else "false"
        val maxNum = maxPerCall.coerceIn(1, 50)
        return """
(async function () {
  var slot = (typeof m0 === 'number' && m0 >= 0) ? m0 : (Number(localStorage.getItem('jxidle_slot') || 0) || 0);
  var humanize = $humFlag;
  var maxPerCall = $maxNum;
  async function apiJson(url, opts) {
    var res = await fetch(url, Object.assign({ credentials: 'same-origin', cache: 'no-store' }, opts || {}));
    var data = null;
    try { data = await res.json(); } catch (_) {}
    if (!res.ok) throw new Error((data && data.error) || ('HTTP ' + res.status));
    return data || {};
  }
  function sleep(ms) { return new Promise(function (r) { setTimeout(r, ms); }); }
  try {
    var box = await apiJson('/api/mail?slot=' + encodeURIComponent(slot));
    var inbox = box.inbox || box;
    var msgs = Array.isArray(inbox.messages) ? inbox.messages : (Array.isArray(box.messages) ? box.messages : []);
    var claimed = 0;
    var errors = [];
    for (var i = 0; i < msgs.length && claimed < maxPerCall; i++) {
      var m = msgs[i];
      if (!m || m.claimed || m.claimedAt || m.status === 'claimed') continue;
      if (humanize && claimed > 0) {
        await sleep(1200 + Math.floor(Math.random() * 2300));
      }
      try {
        if (window.__VLM_EXTRAS__ && typeof window.__VLM_EXTRAS__.claimMail === 'function') {
          var cr = await window.__VLM_EXTRAS__.claimMail(m.id);
          if (cr && cr.ok) claimed++;
          else errors.push(String((cr && (cr.error || cr.reason)) || 'claim_failed'));
        } else {
          var cReqId = (window.crypto && typeof window.crypto.randomUUID === 'function') ? window.crypto.randomUUID() : ('c-' + Date.now() + '-' + i);
          await apiJson('/api/mail/' + encodeURIComponent(m.id) + '/claim', {
            method: 'POST',
            headers: { 'Content-Type': 'application/json' },
            body: JSON.stringify({ slot: slot, requestId: cReqId, includeStorage: true })
          });
          claimed++;
        }
      } catch (eClaim) {
        errors.push(String((eClaim && eClaim.message) || eClaim));
      }
    }
    return { ok: true, claimed: claimed, failed: errors.length, errors: errors };
  } catch (err) {
    return { ok: false, claimed: 0, error: String((err && err.message) || err) };
  }
})();
        """.trimIndent()
    }
}
