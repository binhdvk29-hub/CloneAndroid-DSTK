package com.volam.cloneandroid.ui

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import android.view.ViewGroup
import android.view.WindowManager
import android.webkit.JavascriptInterface
import android.webkit.JsPromptResult
import android.webkit.JsResult
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.core.content.ContextCompat
import com.volam.cloneandroid.core.CoordinatorService

class MainActivity : Activity() {

    companion object {
        private const val REQ_OPEN_FILE = 201
        private const val REQ_SAVE_FILE = 202
        @Volatile
        var activeInstance: java.lang.ref.WeakReference<MainActivity>? = null
    }

    private val mainHandler = Handler(Looper.getMainLooper())
    private var webView: WebView? = null
    private var bgReleaseRunnable: Runnable? = null
    private var fileChooserCallback: ValueCallback<Array<Uri>>? = null
    private var pendingExportContent: String? = null

    private val exitReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == CoordinatorService.ACTION_EXIT_UI) {
                finishAndRemoveTask()
            }
        }
    }

    private inner class NativeUiBridge {
        @JavascriptInterface
        fun requestBatteryOptExemption(): Boolean {
            return try {
                val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
                if (!pm.isIgnoringBatteryOptimizations(packageName)) {
                    val i = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                        data = Uri.parse("package:$packageName")
                    }
                    startActivity(i)
                }
                true
            } catch (_: Throwable) {
                false
            }
        }

        @JavascriptInterface
        fun isIgnoringBatteryOpt(): Boolean {
            return try {
                val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
                pm.isIgnoringBatteryOptimizations(packageName)
            } catch (_: Throwable) {
                false
            }
        }

        @JavascriptInterface
        fun exportAccountsFile(filename: String, content: String): Boolean {
            return try {
                pendingExportContent = content
                val safeName = filename.ifBlank { "volam-accounts.txt" }
                val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                    addCategory(Intent.CATEGORY_OPENABLE)
                    type = "text/plain"
                    putExtra(Intent.EXTRA_TITLE, safeName)
                }
                startActivityForResult(intent, REQ_SAVE_FILE)
                true
            } catch (_: Throwable) {
                pendingExportContent = null
                false
            }
        }

        @JavascriptInterface
        fun setScreenDimMode(enabled: Boolean): Boolean {
            runOnUiThread {
                applyScreenDim(enabled)
            }
            return true
        }
    }

    private fun applyScreenDim(enabled: Boolean) {
        try {
            val lp = window.attributes
            if (enabled) {
                lp.screenBrightness = 0.01f
                window.attributes = lp
                window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            } else {
                lp.screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
                window.attributes = lp
                window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            }
        } catch (_: Throwable) {}
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        ContextCompat.registerReceiver(
            this,
            exitReceiver,
            IntentFilter(CoordinatorService.ACTION_EXIT_UI),
            ContextCompat.RECEIVER_NOT_EXPORTED
        )

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 101)
            }
        }

        ContextCompat.startForegroundService(this, Intent(this, CoordinatorService::class.java))
        attachDashboardWebView()
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun attachDashboardWebView() {
        if (webView != null) return
        val wv = WebView(this).apply {
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.databaseEnabled = false
            settings.cacheMode = WebSettings.LOAD_NO_CACHE
            settings.useWideViewPort = true
            settings.loadWithOverviewMode = true
            addJavascriptInterface(NativeUiBridge(), "__androidNativeUi")
            webViewClient = WebViewClient()
            webChromeClient = object : WebChromeClient() {
                override fun onJsAlert(view: WebView?, url: String?, message: String?, result: JsResult?): Boolean {
                    android.app.AlertDialog.Builder(this@MainActivity)
                        .setMessage(message)
                        .setPositiveButton("OK") { _, _ -> result?.confirm() }
                        .setOnCancelListener { result?.cancel() }
                        .show()
                    return true
                }

                override fun onJsConfirm(view: WebView?, url: String?, message: String?, result: JsResult?): Boolean {
                    android.app.AlertDialog.Builder(this@MainActivity)
                        .setMessage(message)
                        .setPositiveButton("Đồng ý") { _, _ -> result?.confirm() }
                        .setNegativeButton("Hủy") { _, _ -> result?.cancel() }
                        .setOnCancelListener { result?.cancel() }
                        .show()
                    return true
                }

                override fun onJsPrompt(
                    view: WebView?,
                    url: String?,
                    message: String?,
                    defaultValue: String?,
                    result: JsPromptResult?
                ): Boolean {
                    result?.cancel()
                    return true
                }

                override fun onShowFileChooser(
                    webView: WebView?,
                    filePathCallback: ValueCallback<Array<Uri>>?,
                    fileChooserParams: FileChooserParams?
                ): Boolean {
                    fileChooserCallback?.onReceiveValue(null)
                    fileChooserCallback = filePathCallback
                    return try {
                        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                            addCategory(Intent.CATEGORY_OPENABLE)
                            type = "*/*"
                            putExtra(
                                Intent.EXTRA_MIME_TYPES,
                                arrayOf("text/plain", "text/csv", "application/json", "application/octet-stream")
                            )
                        }
                        startActivityForResult(intent, REQ_OPEN_FILE)
                        true
                    } catch (_: Throwable) {
                        fileChooserCallback = null
                        filePathCallback?.onReceiveValue(null)
                        false
                    }
                }
            }
        }

        setContentView(wv)
        webView = wv

        val port = CoordinatorService.instance?.store?.getSettings()?.port ?: 8798
        wv.postDelayed({ wv.loadUrl("http://127.0.0.1:$port") }, 300L)
    }

    private fun releaseDashboardWebView() {
        val wv = webView ?: return
        webView = null
        try {
            wv.evaluateJavascript("(function(){try{if(window.__es)window.__es.close();}catch(e){}})();", null)
            wv.stopLoading()
            wv.loadUrl("about:blank")
            wv.clearCache(false)
            (wv.parent as? ViewGroup)?.removeView(wv)
            wv.removeAllViews()
            wv.destroy()
        } catch (_: Throwable) {}
        System.gc()
    }

    override fun onStart() {
        super.onStart()
        bgReleaseRunnable?.let { mainHandler.removeCallbacks(it) }
        bgReleaseRunnable = null
        if (CoordinatorService.instance == null) {
            ContextCompat.startForegroundService(this, Intent(this, CoordinatorService::class.java))
        }
        if (webView == null) {
            attachDashboardWebView()
        }
    }

    override fun onResume() {
        super.onResume()
        activeInstance = java.lang.ref.WeakReference(this)
    }

    override fun onPause() {
        if (activeInstance?.get() === this) activeInstance = null
        applyScreenDim(false)
        super.onPause()
    }

    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations) {
            bgReleaseRunnable?.let { mainHandler.removeCallbacks(it) }
            val r = Runnable { releaseDashboardWebView() }
            bgReleaseRunnable = r
            mainHandler.postDelayed(r, 45_000L)
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        if (requestCode == REQ_OPEN_FILE) {
            val cb = fileChooserCallback
            fileChooserCallback = null
            if (cb != null) {
                val uri = if (resultCode == RESULT_OK) data?.data else null
                cb.onReceiveValue(if (uri != null) arrayOf(uri) else null)
            }
            return
        }
        if (requestCode == REQ_SAVE_FILE) {
            val content = pendingExportContent
            pendingExportContent = null
            val uri = if (resultCode == RESULT_OK) data?.data else null
            if (uri != null && content != null) {
                try {
                    contentResolver.openOutputStream(uri)?.use { os ->
                        os.write(content.toByteArray(Charsets.UTF_8))
                        os.flush()
                    }
                    Toast.makeText(this, "Đã xuất file danh sách tài khoản!", Toast.LENGTH_SHORT).show()
                } catch (err: Throwable) {
                    Toast.makeText(this, "Lỗi ghi file: ${err.message}", Toast.LENGTH_LONG).show()
                }
            }
            return
        }
        super.onActivityResult(requestCode, resultCode, data)
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        moveTaskToBack(true)
    }

    override fun onDestroy() {
        if (activeInstance?.get() === this) activeInstance = null
        applyScreenDim(false)
        bgReleaseRunnable?.let { mainHandler.removeCallbacks(it) }
        bgReleaseRunnable = null
        try { unregisterReceiver(exitReceiver) } catch (_: Throwable) {}
        releaseDashboardWebView()
        super.onDestroy()
    }
}
