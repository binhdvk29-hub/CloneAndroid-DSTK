package com.volam.cloneandroid.ui

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import android.text.TextUtils
import android.util.TypedValue
import android.view.Display
import android.view.Gravity
import android.view.MotionEvent
import android.view.SurfaceControlViewHost
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.webkit.JavascriptInterface
import android.webkit.JsPromptResult
import android.webkit.JsResult
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.volam.cloneandroid.core.CoordinatorService
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : Activity() {

    companion object {
        private const val REQ_OPEN_FILE = 201
        private const val REQ_SAVE_FILE = 202
        private const val AUTO_OLED_IDLE_MS = 3 * 60_000L
        @Volatile
        var activeInstance: java.lang.ref.WeakReference<MainActivity>? = null

        fun resolveTabStatusDot(rt: JSONObject?): String {
            val st = rt?.optString("status", "STOPPED") ?: "STOPPED"
            val err = rt?.optString("error", "").orEmpty().trim()
            val stall = rt?.optString("stallAlert", "").orEmpty().trim()
            val act = rt?.optString("actionStatus", "").orEmpty().lowercase()
            val phase = rt?.optString("phase", "").orEmpty().uppercase()
            val proxyDead = rt?.optBoolean("proxyDead", false) == true
            val transferring = st == "TRANSFERRING" || rt?.optBoolean("transferInProgress", false) == true

            if (st == "STOPPED" && err.isEmpty() && !proxyDead) return "⚫"
            val isRed = st in listOf("ERROR", "STARTING", "LOGGING_IN") ||
                proxyDead || err.isNotEmpty() || stall.isNotEmpty() ||
                phase in listOf("LOADING", "RETRYING", "KICK_RECOVERING", "DISCONNECTED", "ERROR") ||
                listOf("tải lại", "reload", "mất kết nối", "kẹt", "tranh phiên", "lỗi", "đang tải", "chờ mạng", "offline", "disconnected").any { act.contains(it) }
            if (isRed) return "🔴"

            val isBlue = transferring ||
                listOf("dồn thư", "gửi thư", "nhận thư", "hkmp", "chia ngựa", "mở gói", "đổi bộ", "bán đồ", "biện kinh", "vượt ải", "xếp chồng").any { act.contains(it) }
            if (isBlue) return "🔵"

            if (st in listOf("RUNNING", "PAUSED_VISIBLE")) return "🟢"
            return "⚫"
        }
    }

    private class PaneHolder(
        val accountId: String,
        val container: LinearLayout,
        val surfaceView: SurfaceView,
        val touchShield: View,
        val headerTitle: TextView,
        val btnAuto: Button,
        val btnZoom: Button,
        val placeholderBox: LinearLayout,
        val placeholderTitle: TextView,
        val placeholderSub: TextView,
        val placeholderRunBtn: Button,
        val placeholderFallbackBtn: Button,
        var surfaceReady: Boolean = false,
        var surfaceW: Int = 360,
        var surfaceH: Int = 480,
        var surfaceGen: Int = 0,
        var hasLivePackage: Boolean = false,
        var lastTapAt: Long = 0L
    )

    private val mainHandler = Handler(Looper.getMainLooper())
    private var rootFrame: FrameLayout? = null
    private var mainColumn: LinearLayout? = null
    private var modeBtns = HashMap<Int, Button>()
    private var ipGroupScroll: HorizontalScrollView? = null
    private var ipGroupRow: LinearLayout? = null
    private var statusBadge: TextView? = null
    private var knbBadge: TextView? = null
    private var panesHost: LinearLayout? = null
    private var bottomTabsScroll: HorizontalScrollView? = null
    private var bottomTabsRow: LinearLayout? = null
    private var edgeHandle: TextView? = null
    private var drawerPanel: LinearLayout? = null
    private var drawerHeader: LinearLayout? = null
    private var drawerTitle: TextView? = null
    private var drawerBackdrop: View? = null
    private var drawerWebView: WebView? = null
    private var drawerWebLoaded: Boolean = false
    private var pendingDrawerAccId: String = ""
    private var oledOverlay: FrameLayout? = null
    private var oledClockTxt: TextView? = null
    private var oledStatusTxt: TextView? = null
    private var oledDndStatusBtn: TextView? = null
    private var oledAutoBtn: Button? = null
    private lateinit var sleepWakeController: SleepWakeController
    private var autoOledEnabled: Boolean = true
    private var lastUserTouchAt: Long = System.currentTimeMillis()
    private var hasAnyRunningAccount: Boolean = false
    private var lastOledTapAt: Long = 0L
    private var inputDialogShowing: Boolean = false

    private val screenWakeReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (!oledOpen) return
            when (intent?.action) {
                Intent.ACTION_SCREEN_ON, Intent.ACTION_USER_PRESENT -> applyScreenDim(true)
            }
        }
    }

    private val panes = LinkedHashMap<String, PaneHolder>()
    private var surfaceGenCounter: Int = 1
    private var viewMode: Int = 2 // 1 | 2 (same IP pair) | 6
    private var activeIpGroupId: String = ""
    private var selectedAccountId: String = ""
    private var drawerOpen: Boolean = false
    private var oledOpen: Boolean = false
    private var activityResumed: Boolean = false
    private var lastGridSig: String = ""
    private var lastIpRowSig: String = ""
    private var lastBottomTabsSig: String = ""
    private var fileChooserCallback: ValueCallback<Array<Uri>>? = null
    private var pendingExportContent: String? = null
    private var bgReleaseRunnable: Runnable? = null
    private var syncSurfacesRunnable: Runnable? = null

    private val exitReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == CoordinatorService.ACTION_EXIT_UI) {
                finishAndRemoveTask()
            }
        }
    }

    private val uiRefreshRunnable = object : Runnable {
        override fun run() {
            if (!isFinishing && !isDestroyed) {
                refreshLiveChrome()
                mainHandler.postDelayed(this, 1500L)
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
            runOnUiThread { setOledOverlayVisible(enabled) }
            return true
        }
    }

    private fun dp(v: Int): Int =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), resources.displayMetrics).toInt()

    private fun pxToDp(px: Int): Int {
        val d = resources.displayMetrics.density.coerceAtLeast(1f)
        return (px / d).toInt()
    }

    private fun roundedBg(fillHex: String, strokeHex: String? = null, strokeDp: Int = 1, radiusDp: Int = 8): GradientDrawable =
        GradientDrawable().apply {
            setColor(Color.parseColor(fillHex))
            cornerRadius = dp(radiusDp).toFloat()
            if (strokeHex != null) setStroke(dp(strokeDp), Color.parseColor(strokeHex))
        }

    private fun isLandscapeWide(): Boolean =
        resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE ||
            resources.configuration.smallestScreenWidthDp >= 600

    private fun applyScreenDim(enabled: Boolean) {
        try {
            val lp = window.attributes
            lp.screenBrightness = if (enabled) 0.01f else WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
            window.attributes = lp
            syncKeepScreenOn()
        } catch (_: Throwable) {}
    }

    private fun syncKeepScreenOn() {
        try {
            if (oledOpen || hasAnyRunningAccount) {
                window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            } else {
                window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            }
        } catch (_: Throwable) {}
    }

    override fun onUserInteraction() {
        super.onUserInteraction()
        lastUserTouchAt = System.currentTimeMillis()
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        sleepWakeController = SleepWakeController(applicationContext)
        sleepWakeController.restoreIfOrphaned()

        ContextCompat.registerReceiver(
            this,
            exitReceiver,
            IntentFilter(CoordinatorService.ACTION_EXIT_UI),
            ContextCompat.RECEIVER_NOT_EXPORTED
        )
        runCatching {
            val wakeFilter = IntentFilter().apply {
                addAction(Intent.ACTION_SCREEN_ON)
                addAction(Intent.ACTION_USER_PRESENT)
            }
            ContextCompat.registerReceiver(
                this,
                screenWakeReceiver,
                wakeFilter,
                ContextCompat.RECEIVER_EXPORTED
            )
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 101)
            }
        }

        try {
            ContextCompat.startForegroundService(this, Intent(this, CoordinatorService::class.java))
        } catch (_: Throwable) {}
        buildShellUi()
        bindCoordinatorCallbacks()
        refreshLiveChrome()

        mainHandler.postDelayed({
            val cnt = CoordinatorService.instance?.store?.listAccounts()?.size ?: 0
            if (cnt == 0 && !drawerOpen && !isFinishing) {
                setDrawerVisible(true)
            }
        }, 650L)
    }

    private fun buildShellUi() {
        val root = FrameLayout(this).apply {
            setBackgroundColor(Color.parseColor("#0d1117"))
        }
        rootFrame = root

        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }
        mainColumn = col

        // 1. Ultra-slim Top Bar (~38dp): ☰ | [1][2][6] + IP pairs | ON | KNB | 🌑
        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(Color.parseColor("#161b22"))
            setPadding(dp(6), dp(4), dp(6), dp(4))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }

        val btnMenu = Button(this).apply {
            text = "☰"
            textSize = 14f
            isAllCaps = false
            setTextColor(Color.WHITE)
            background = roundedBg("#1f6feb", "#388bfd", 1, 6)
            setPadding(dp(9), dp(2), dp(9), dp(2))
            minHeight = dp(30)
            minimumHeight = dp(30)
            minWidth = dp(32)
            minimumWidth = dp(32)
            setOnClickListener { openDrawerFor(selectedAccountId) }
        }
        topBar.addView(btnMenu)

        // Segmented 1 - 2 - 6 selector
        val segWrap = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = roundedBg("#0d1117", "#30363d", 1, 6)
            setPadding(dp(2), dp(2), dp(2), dp(2))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { leftMargin = dp(6) }
        }
        listOf(1, 2, 6).forEach { mode ->
            val b = Button(this).apply {
                text = mode.toString()
                textSize = 11.5f
                isAllCaps = false
                setTypeface(null, Typeface.BOLD)
                setPadding(dp(10), dp(2), dp(10), dp(2))
                minHeight = dp(26)
                minimumHeight = dp(26)
                minWidth = dp(30)
                minimumWidth = dp(30)
                setOnClickListener { switchViewMode(mode) }
            }
            modeBtns[mode] = b
            segWrap.addView(b)
        }
        topBar.addView(segWrap)

        // Dynamic IP-group selector (visible only when viewMode == 2)
        val ipScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                leftMargin = dp(6)
                rightMargin = dp(4)
            }
        }
        val ipRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        ipScroll.addView(ipRow)
        ipGroupScroll = ipScroll
        ipGroupRow = ipRow
        topBar.addView(ipScroll)

        val statusTxt = TextView(this).apply {
            text = "0/0"
            setTextColor(Color.parseColor("#e6edf3"))
            textSize = 11f
            setTypeface(null, Typeface.BOLD)
            setPadding(dp(4), 0, dp(6), 0)
        }
        statusBadge = statusTxt
        val knbTxt = TextView(this).apply {
            text = "+0"
            setTextColor(Color.parseColor("#3fb950"))
            textSize = 11f
            setTypeface(Typeface.MONOSPACE, Typeface.BOLD)
            setPadding(0, 0, dp(6), 0)
        }
        knbBadge = knbTxt
        val btnOled = Button(this).apply {
            text = "🌙 Treo"
            textSize = 11.5f
            isAllCaps = false
            setSingleLine(true)
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor("#fef9c3"))
            background = roundedBg("#78350f", "#fbbf24", 1, 6)
            setPadding(dp(9), dp(3), dp(9), dp(3))
            minHeight = dp(30)
            minimumHeight = dp(30)
            minWidth = dp(58)
            minimumWidth = dp(58)
            visibility = View.VISIBLE
            setOnClickListener { setOledOverlayVisible(true) }
        }
        topBar.addView(statusTxt)
        topBar.addView(knbTxt)
        topBar.addView(btnOled)
        col.addView(topBar)

        // Subtle divider
        col.addView(View(this).apply {
            setBackgroundColor(Color.parseColor("#30363d"))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1))
        })

        // 2. Full-Space Live Game Grid Host (1 / 2 / 6 panes)
        val gridHost = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#0d1117"))
            setPadding(dp(2), dp(2), dp(2), dp(2))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
        }
        panesHost = gridHost
        col.addView(gridHost)

        // 3. Bottom Tab Switcher (VISIBLE in ALL modes 1 / 2 / 6, raised well above Android swipe gesture area)
        val bScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            visibility = View.VISIBLE
            setBackgroundColor(Color.parseColor("#0f141a"))
            setPadding(dp(8), dp(8), dp(8), dp(12))
            minimumHeight = dp(56)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }
        val bRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        bScroll.addView(bRow)
        bottomTabsScroll = bScroll
        bottomTabsRow = bRow
        col.addView(bScroll)

        root.addView(col)

        // 4. Left-Edge Visible Handle Pill (❯) with System Gesture Exclusion (never fights Android Back!)
        val handle = TextView(this).apply {
            text = "❯"
            textSize = 14f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#E61f6feb"))
                cornerRadii = floatArrayOf(0f, 0f, dp(12).toFloat(), dp(12).toFloat(), dp(12).toFloat(), dp(12).toFloat(), 0f, 0f)
                setStroke(dp(1), Color.parseColor("#388bfd"))
            }
            elevation = dp(12).toFloat()
            translationZ = dp(12).toFloat()
            layoutParams = FrameLayout.LayoutParams(dp(22), dp(92), Gravity.START or Gravity.CENTER_VERTICAL)
            addOnLayoutChangeListener { v, _, _, _, _, _, _, _, _ ->
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && v.width > 0 && v.height > 0) {
                    ViewCompat.setSystemGestureExclusionRects(v, listOf(Rect(0, 0, v.width, v.height)))
                }
            }
            var downX = 0f
            var swiped = false
            setOnTouchListener { v, ev ->
                when (ev.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        downX = ev.rawX
                        swiped = false
                        true
                    }
                    MotionEvent.ACTION_MOVE -> {
                        if (!swiped && ev.rawX - downX > dp(24)) {
                            swiped = true
                            openDrawerFor(selectedAccountId)
                        }
                        true
                    }
                    MotionEvent.ACTION_UP -> {
                        if (!swiped) {
                            v.performClick()
                            openDrawerFor(selectedAccountId)
                        }
                        true
                    }
                    else -> false
                }
            }
        }
        edgeHandle = handle
        root.addView(handle)

        // 5. Left Slide-Over Drawer Backdrop & Drawer (elevated above SurfaceViews!)
        val backdrop = View(this).apply {
            setBackgroundColor(Color.parseColor("#88000000"))
            visibility = View.GONE
            elevation = dp(14).toFloat()
            translationZ = dp(14).toFloat()
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            setOnClickListener { setDrawerVisible(false) }
        }
        drawerBackdrop = backdrop
        root.addView(backdrop)

        val drawer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            setBackgroundColor(Color.parseColor("#161b22"))
            elevation = dp(16).toFloat()
            translationZ = dp(16).toFloat()
            layoutParams = FrameLayout.LayoutParams(
                computeDrawerWidthPx(),
                ViewGroup.LayoutParams.MATCH_PARENT,
                Gravity.START
            )
        }
        val dHeader = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(Color.parseColor("#0f141a"))
            setPadding(dp(10), dp(7), dp(8), dp(7))
            var dDownX = 0f
            setOnTouchListener { _, ev ->
                when (ev.actionMasked) {
                    MotionEvent.ACTION_DOWN -> { dDownX = ev.rawX; false }
                    MotionEvent.ACTION_MOVE -> {
                        if (dDownX - ev.rawX > dp(36)) {
                            setDrawerVisible(false)
                            true
                        } else false
                    }
                    else -> false
                }
            }
        }
        val dTitle = TextView(this).apply {
            text = "⚙ Setting · Tất cả 9 Tab"
            setTextColor(Color.parseColor("#e6edf3"))
            textSize = 12f
            setTypeface(null, Typeface.BOLD)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        val btnClose = Button(this).apply {
            text = "❮ Đóng"
            textSize = 11f
            isAllCaps = false
            setTextColor(Color.parseColor("#e6edf3"))
            background = roundedBg("#21262d", "#30363d", 1, 6)
            setPadding(dp(9), dp(3), dp(9), dp(3))
            minHeight = dp(30)
            minimumHeight = dp(30)
            minWidth = 0
            minimumWidth = 0
            setOnClickListener { setDrawerVisible(false) }
        }
        drawerHeader = dHeader
        drawerTitle = dTitle
        dHeader.addView(dTitle)
        dHeader.addView(btnClose)
        drawer.addView(dHeader)
        drawer.addView(View(this).apply {
            setBackgroundColor(Color.parseColor("#1f6feb"))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(2))
        })
        drawerPanel = drawer
        root.addView(drawer)

        // 6. Native OLED Black Screen Overlay (stops GPU rendering of all panes while active!)
        val oled = FrameLayout(this).apply {
            setBackgroundColor(Color.BLACK)
            visibility = View.GONE
            isClickable = true
            isFocusable = true
            elevation = dp(24).toFloat()
            translationZ = dp(24).toFloat()
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            setOnClickListener {
                val now = System.currentTimeMillis()
                if (now - lastOledTapAt <= 450L) {
                    lastOledTapAt = 0L
                    setOledOverlayVisible(false)
                } else {
                    lastOledTapAt = now
                    Toast.makeText(this@MainActivity, "Chạm đúp 2 lần để mở khóa OLED", Toast.LENGTH_SHORT).show()
                }
            }
        }
        val oledInner = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(24), dp(24), dp(24), dp(24))
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER
            )
        }
        val oClock = TextView(this).apply {
            text = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date())
            setTextColor(Color.parseColor("#a3b18a"))
            textSize = 42f
            setTypeface(Typeface.MONOSPACE, Typeface.NORMAL)
            gravity = Gravity.CENTER
        }
        val oSub = TextView(this).apply {
            text = "Chế độ OLED chống burn-in · 6 tab vẫn chạy Auto & Proxy"
            setTextColor(Color.parseColor("#6e7681"))
            textSize = 12f
            gravity = Gravity.CENTER
            setPadding(0, dp(8), 0, dp(16))
        }
        val oStatus = TextView(this).apply {
            text = ""
            setTextColor(Color.parseColor("#8b949e"))
            textSize = 12f
            typeface = Typeface.MONOSPACE
            gravity = Gravity.CENTER
        }
        val oWake = TextView(this).apply {
            text = "👉 Chạm đúp 2 lần để mở khóa & làm sáng màn hình"
            setTextColor(Color.parseColor("#484f58"))
            textSize = 12f
            gravity = Gravity.CENTER
            setPadding(0, dp(22), 0, 0)
        }
        val oDndBtn = TextView(this).apply {
            textSize = 11f
            gravity = Gravity.CENTER
            setPadding(dp(12), dp(6), dp(12), dp(6))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(12) }
            setOnClickListener {
                if (!sleepWakeController.hasDndPolicyAccess()) {
                    try {
                        startActivity(SleepWakeController.dndPolicySettingsIntent())
                    } catch (_: Throwable) {}
                }
            }
        }
        val oAutoBtn = Button(this).apply {
            text = "🌙 Tự đen màn hình sau 3p: BẬT"
            textSize = 11f
            isAllCaps = false
            setTextColor(Color.parseColor("#8b949e"))
            background = roundedBg("#161b22", "#30363d", 1, 6)
            setPadding(dp(10), dp(4), dp(10), dp(4))
            minHeight = dp(30)
            minimumHeight = dp(30)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(16) }
            setOnClickListener {
                autoOledEnabled = !autoOledEnabled
                lastUserTouchAt = System.currentTimeMillis()
                text = if (autoOledEnabled) "🌙 Tự đen màn hình sau 3p: BẬT" else "🌙 Tự đen màn hình sau 3p: TẮT"
                Toast.makeText(
                    this@MainActivity,
                    if (autoOledEnabled) "Đã BẬT tự đen OLED sau 3 phút không chạm" else "Đã TẮT tự đen OLED (vẫn giữ sáng màn hình)",
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
        oledClockTxt = oClock
        oledStatusTxt = oStatus
        oledDndStatusBtn = oDndBtn
        oledAutoBtn = oAutoBtn
        oledInner.addView(oClock)
        oledInner.addView(oSub)
        oledInner.addView(oStatus)
        oledInner.addView(oWake)
        oledInner.addView(oDndBtn)
        oledInner.addView(oAutoBtn)
        oled.addView(oledInner)
        oledOverlay = oled
        root.addView(oled)

        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val sys = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or
                    WindowInsetsCompat.Type.displayCutout()
            )
            val gestures = insets.getInsets(WindowInsetsCompat.Type.systemGestures())
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
            val bottomPad = maxOf(sys.bottom, gestures.bottom, ime.bottom, dp(12))
            v.setPadding(sys.left, sys.top, sys.right, bottomPad)
            insets
        }
        setContentView(root)
        ViewCompat.requestApplyInsets(root)
        updateModeButtonStyles()
    }

    private fun computeDrawerWidthPx(): Int =
        minOf(dp(440), (resources.displayMetrics.widthPixels * 0.90f).toInt().coerceAtLeast(dp(280)))

    private fun updateModeButtonStyles() {
        modeBtns.forEach { (m, btn) ->
            val active = m == viewMode
            btn.setTextColor(Color.parseColor(if (active) "#ffffff" else "#8b949e"))
            btn.background = if (active) roundedBg("#1f6feb", null, 0, 5) else null
        }
        ipGroupScroll?.visibility = if (viewMode == 2) View.VISIBLE else View.INVISIBLE
        bottomTabsScroll?.visibility = View.VISIBLE
    }

    private fun switchViewMode(mode: Int) {
        if (mode !in listOf(1, 2, 6)) return
        viewMode = mode
        if (mode == 2) {
            val acc = CoordinatorService.instance?.store?.getAccount(selectedAccountId)
            if (acc != null && acc.proxyGroupId.isNotBlank()) {
                activeIpGroupId = acc.proxyGroupId
            }
        }
        lastGridSig = ""
        lastIpRowSig = ""
        updateModeButtonStyles()
        refreshLiveChrome()
        scheduleSurfaceSync(immediate = false)
    }

    private fun openDrawerFor(accId: String) {
        if (accId.isNotBlank()) {
            selectedAccountId = accId
            pendingDrawerAccId = accId
        }
        setDrawerVisible(true)
        syncDrawerSelectedAccount(selectedAccountId)
    }

    private fun syncDrawerSelectedAccount(accId: String) {
        if (accId.isBlank()) return
        val acc = CoordinatorService.instance?.store?.getAccount(accId)
        drawerTitle?.text = "⚙ Setting · ${acc?.charName?.ifBlank { acc.username } ?: "Clone"}"
        val wv = drawerWebView ?: return
        val quoted = JSONObject.quote(accId)
        wv.post {
            try {
                wv.evaluateJavascript("try{window.__selectAccountFromNative&&window.__selectAccountFromNative($quoted);}catch(e){}", null)
            } catch (_: Throwable) {}
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun ensureDrawerWebViewLoaded() {
        if (drawerWebLoaded && drawerWebView != null) return
        val drawer = drawerPanel ?: return
        val wv = WebView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.databaseEnabled = false
            settings.cacheMode = WebSettings.LOAD_NO_CACHE
            settings.useWideViewPort = true
            settings.loadWithOverviewMode = true
            isFocusable = true
            isFocusableInTouchMode = true
            overScrollMode = View.OVER_SCROLL_NEVER
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                settings.offscreenPreRaster = false
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                settings.safeBrowsingEnabled = false
                importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
            }
            addJavascriptInterface(NativeUiBridge(), "__androidNativeUi")
            webViewClient = object : WebViewClient() {
                override fun onPageFinished(view: WebView?, url: String?) {
                    super.onPageFinished(view, url)
                    val id = pendingDrawerAccId.ifBlank { selectedAccountId }
                    if (id.isNotBlank()) {
                        mainHandler.postDelayed({ syncDrawerSelectedAccount(id) }, 220L)
                    }
                }
            }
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
                    view: WebView?, url: String?, message: String?, defaultValue: String?, result: JsPromptResult?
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
        drawer.addView(wv)
        drawerWebView = wv
        drawerWebLoaded = true
        val port = CoordinatorService.instance?.store?.getSettings()?.port ?: 8798
        wv.postDelayed({ wv.loadUrl("http://127.0.0.1:$port") }, 120L)
    }

    private fun releaseDrawerWebView() {
        val wv = drawerWebView ?: return
        drawerWebView = null
        drawerWebLoaded = false
        try {
            wv.evaluateJavascript("(function(){try{if(window.__es)window.__es.close();}catch(e){}})();", null)
            wv.stopLoading()
            wv.loadUrl("about:blank")
            wv.clearCache(false)
            (wv.parent as? ViewGroup)?.removeView(wv)
            wv.removeAllViews()
            wv.destroy()
        } catch (_: Throwable) {}
    }

    private fun setDrawerVisible(show: Boolean) {
        if (drawerOpen == show && (drawerPanel?.visibility == View.VISIBLE) == show) return
        drawerOpen = show
        val panel = drawerPanel ?: return
        val backdrop = drawerBackdrop ?: return
        val w = computeDrawerWidthPx()
        panel.layoutParams = (panel.layoutParams as? FrameLayout.LayoutParams)?.apply {
            width = w
        }
        panel.animate().cancel()
        backdrop.animate().cancel()
        if (show) {
            ensureDrawerWebViewLoaded()
            try { drawerWebView?.onResume() } catch (_: Throwable) {}
            backdrop.isClickable = true
            panel.isClickable = true
            edgeHandle?.visibility = View.GONE
            if (panel.visibility != View.VISIBLE) {
                panel.translationX = -w.toFloat()
                panel.visibility = View.VISIBLE
            }
            if (backdrop.visibility != View.VISIBLE) {
                backdrop.alpha = 0f
                backdrop.visibility = View.VISIBLE
            }
            panel.animate()
                .translationX(0f)
                .setDuration(180L)
                .setInterpolator(DecelerateInterpolator())
                .start()
            backdrop.animate().alpha(1f).setDuration(180L).start()
            CoordinatorService.instance?.setVisiblePanesFps(220)
        } else {
            backdrop.isClickable = false
            panel.isClickable = false
            edgeHandle?.visibility = View.VISIBLE
            panel.animate()
                .translationX(-w.toFloat())
                .setDuration(150L)
                .setInterpolator(DecelerateInterpolator())
                .withEndAction {
                    if (!drawerOpen) {
                        panel.visibility = View.GONE
                        panel.translationX = 0f
                        try { drawerWebView?.onPause() } catch (_: Throwable) {}
                    }
                }
                .start()
            backdrop.animate()
                .alpha(0f)
                .setDuration(150L)
                .withEndAction {
                    if (!drawerOpen) backdrop.visibility = View.GONE
                }
                .start()
            CoordinatorService.instance?.setVisiblePanesFps(currentGridFpsMs())
        }
    }

    private fun updateOledDndStatus() {
        val btn = oledDndStatusBtn ?: return
        if (sleepWakeController.isNotificationWakeSuppressed()) {
            btn.text = "🔕 Đã chặn tự sáng thông báo (tự khôi phục khi mở)"
            btn.setTextColor(Color.parseColor("#58a6ff"))
            btn.background = null
            btn.isClickable = false
        } else if (!sleepWakeController.hasDndPolicyAccess()) {
            btn.text = "⚙️ Chưa chặn tự sáng thông báo · Chạm để cấp quyền"
            btn.setTextColor(Color.parseColor("#6e7681"))
            btn.background = roundedBg("#0d1117", "#30363d", 1, 6)
            btn.isClickable = true
        } else {
            btn.text = ""
            btn.background = null
            btn.isClickable = false
        }
    }

    private fun setOledOverlayVisible(show: Boolean) {
        oledOpen = show
        oledOverlay?.visibility = if (show) View.VISIBLE else View.GONE
        oledAutoBtn?.text = if (autoOledEnabled) "🌙 Tự đen màn hình sau 3p: BẬT" else "🌙 Tự đen màn hình sau 3p: TẮT"
        applyScreenDim(show)
        if (show) {
            sleepWakeController.pauseAutoScreenWake()
            updateOledDndStatus()
            updateOledOverlayText()
            // Immediately pause GPU rendering of all live panes while OLED is on
            CoordinatorService.instance?.detachAllLiveTabSurfaces()
            panes.values.forEach { it.hasLivePackage = false }
        } else {
            sleepWakeController.restoreAutoScreenWake()
            lastUserTouchAt = System.currentTimeMillis()
            scheduleSurfaceSync(immediate = true)
        }
    }

    private fun updateOledOverlayText() {
        oledClockTxt?.text = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date())
        val snap = try { CoordinatorService.instance?.getLiveChromeSummary() } catch (_: Throwable) { null } ?: return
        val accs = snap.optJSONArray("accounts") ?: JSONArray()
        val lines = mutableListOf<String>()
        for (i in 0 until accs.length()) {
            val a = accs.optJSONObject(i) ?: continue
            val rt = a.optJSONObject("runtime")
            val name = a.optString("charName").ifBlank { a.optString("username") }
            val st = rt?.optString("status") ?: "STOPPED"
            val act = rt?.optString("actionStatus").orEmpty().take(24)
            val dot = if (st == "RUNNING") "●" else if (st == "LOGGING_IN") "◐" else "○"
            lines.add("$dot $name: ${act.ifBlank { st }}")
        }
        oledStatusTxt?.text = lines.joinToString("\n")
    }

    private fun bindCoordinatorCallbacks() {
        val coord = CoordinatorService.instance ?: return
        coord.onFocusLiveTabRequested = { accId ->
            setDrawerVisible(false)
            selectedAccountId = accId
            val acc = coord.store.getAccount(accId)
            if (viewMode == 2 && acc != null && acc.proxyGroupId.isNotBlank()) {
                activeIpGroupId = acc.proxyGroupId
            }
            lastGridSig = ""
            refreshLiveChrome()
            scheduleSurfaceSync(immediate = false)
        }
        coord.onSurfacePackageReady = { accId, pkg, _, _ ->
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val sp = pkg as? SurfaceControlViewHost.SurfacePackage
                val holder = panes[accId]
                if (holder != null && holder.surfaceReady && !oledOpen && sp != null) {
                    try {
                        holder.surfaceView.setChildSurfacePackage(sp)
                        holder.hasLivePackage = true
                        holder.placeholderBox.visibility = View.GONE
                    } catch (_: Throwable) {
                        try { sp.release() } catch (_: Throwable) {}
                    }
                } else if (sp != null) {
                    try { sp.release() } catch (_: Throwable) {}
                }
            }
        }
        coord.onInputFocusRequested = { accId, value, placeholder, inputType, inputMode ->
            if (!drawerOpen && !oledOpen && activityResumed && !inputDialogShowing && !isFinishing && !isDestroyed) {
                showNativeInputDialog(accId, value, placeholder, inputType, inputMode)
            }
        }
    }

    private fun showNativeInputDialog(
        accId: String,
        initialValue: String,
        placeholder: String,
        inputType: String,
        inputMode: String
    ) {
        inputDialogShowing = true
        val isNumeric = inputType.equals("number", ignoreCase = true) ||
            inputMode.equals("numeric", ignoreCase = true) ||
            inputMode.equals("decimal", ignoreCase = true)
        val edit = android.widget.EditText(this).apply {
            setText(initialValue)
            setSelection(text.length)
            hint = placeholder.ifBlank { if (isNumeric) "Nhập số..." else "Nhập nội dung..." }
            isSingleLine = true
            setInputType(
                if (isNumeric) {
                    android.text.InputType.TYPE_CLASS_NUMBER or android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL
                } else {
                    android.text.InputType.TYPE_CLASS_TEXT
                }
            )
            setPadding(dp(16), dp(12), dp(16), dp(12))
        }
        val dlg = android.app.AlertDialog.Builder(this)
            .setTitle(if (isNumeric) "Nhập số liệu" else "Nhập nội dung / Chat")
            .setView(edit)
            .setPositiveButton(if (isNumeric) "Nhập" else "Gửi / Enter") { _, _ ->
                CoordinatorService.instance?.commitLiveTabInput(accId, edit.text.toString(), submit = !isNumeric)
            }
            .setNeutralButton(if (isNumeric) "Enter" else "Chỉ nhập") { _, _ ->
                CoordinatorService.instance?.commitLiveTabInput(accId, edit.text.toString(), submit = isNumeric)
            }
            .setNegativeButton("Hủy", null)
            .setOnDismissListener { inputDialogShowing = false }
            .create()
        dlg.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE)
        dlg.show()
        edit.requestFocus()
    }

    private fun scheduleSurfaceSync(immediate: Boolean = false) {
        syncSurfacesRunnable?.let { mainHandler.removeCallbacks(it) }
        val r = Runnable { performSurfaceSyncNow() }
        syncSurfacesRunnable = r
        if (immediate) mainHandler.post(r) else mainHandler.postDelayed(r, 80L)
    }

    private fun currentGridFpsMs(): Int = when (viewMode) {
        1 -> 33
        2 -> 45
        else -> 80
    }

    private fun performSurfaceSyncNow() {
        val coord = CoordinatorService.instance ?: return
        if (oledOpen || !activityResumed || Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
        val specs = mutableListOf<CoordinatorService.SurfaceAttachSpec>()
        for ((accId, holder) in panes) {
            if (!holder.surfaceReady || holder.surfaceGen <= 0) continue
            val token = holder.surfaceView.hostToken ?: continue
            val dispId = holder.surfaceView.display?.displayId ?: Display.DEFAULT_DISPLAY
            val w = holder.surfaceW.coerceAtLeast(180)
            val h = holder.surfaceH.coerceAtLeast(180)
            specs.add(CoordinatorService.SurfaceAttachSpec(accId, token, dispId, w, h, pxToDp(w), holder.surfaceGen, viewMode))
        }
        val fpsMs = if (drawerOpen) 220 else currentGridFpsMs()
        coord.syncLiveTabSurfaces(specs, fpsMs, lightCanvas = false)
    }

    private fun pickVisibleAccounts(accs: JSONArray): List<JSONObject> {
        val all = mutableListOf<JSONObject>()
        for (i in 0 until accs.length()) accs.optJSONObject(i)?.let { all.add(it) }
        if (all.isEmpty()) return emptyList()
        return when (viewMode) {
            1 -> listOf(all.find { it.optString("id") == selectedAccountId } ?: all.first())
            2 -> {
                val pair = all.filter { it.optString("proxyGroupId", "direct").ifBlank { "direct" } == activeIpGroupId }.take(2)
                if (pair.isNotEmpty()) pair else all.take(2)
            }
            else -> all.take(6)
        }
    }

    private fun createPaneHolder(accId: String): PaneHolder {
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = roundedBg("#0d1117", "#30363d", 1, 6)
        }

        // Dedicated top bar per pane (never overlaps the game's top HUD bar)
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(Color.parseColor("#161b22"))
            setPadding(dp(6), dp(2), dp(4), dp(2))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }
        val hTitle = TextView(this).apply {
            text = ""
            setTextColor(Color.parseColor("#e6edf3"))
            textSize = 10.5f
            setTypeface(null, Typeface.BOLD)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        val bAuto = Button(this).apply {
            text = "🤖"
            textSize = 10.5f
            isAllCaps = false
            background = roundedBg("#21262d", "#30363d", 1, 5)
            setPadding(dp(5), dp(1), dp(5), dp(1))
            minHeight = dp(24)
            minimumHeight = dp(24)
            minWidth = 0
            minimumWidth = 0
            setOnClickListener {
                val on = CoordinatorService.instance?.quickToggleAccountAuto(accId) ?: false
                Toast.makeText(this@MainActivity, if (on) "🤖 Bật Auto" else "⏸ Tạm tắt Auto", Toast.LENGTH_SHORT).show()
                refreshLiveChrome()
            }
        }
        val bCfg = Button(this).apply {
            text = "⚙"
            textSize = 11f
            isAllCaps = false
            setTextColor(Color.parseColor("#e6edf3"))
            background = roundedBg("#21262d", "#30363d", 1, 5)
            setPadding(dp(5), dp(1), dp(5), dp(1))
            minHeight = dp(24)
            minimumHeight = dp(24)
            minWidth = 0
            minimumWidth = 0
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { leftMargin = dp(3) }
            setOnClickListener { openDrawerFor(accId) }
        }
        val bZoom = Button(this).apply {
            text = if (viewMode == 1) "⊞" else "⛶"
            textSize = 11f
            isAllCaps = false
            setTextColor(Color.parseColor("#e6edf3"))
            background = roundedBg("#21262d", "#30363d", 1, 5)
            setPadding(dp(5), dp(1), dp(5), dp(1))
            minHeight = dp(24)
            minimumHeight = dp(24)
            minWidth = 0
            minimumWidth = 0
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { leftMargin = dp(3) }
            setOnClickListener {
                selectedAccountId = accId
                switchViewMode(if (viewMode == 1) 2 else 1)
            }
        }
        bar.addView(hTitle)
        bar.addView(bAuto)
        bar.addView(bCfg)
        bar.addView(bZoom)
        container.addView(bar)

        val surfaceWrap = FrameLayout(this).apply {
            clipChildren = true
            clipToPadding = true
            setBackgroundColor(Color.parseColor("#0d1117"))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
        }
        val sv = SurfaceView(this).apply {
            setZOrderOnTop(false)
            setZOrderMediaOverlay(false)
            isFocusable = false
            isFocusableInTouchMode = false
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }
        surfaceWrap.addOnLayoutChangeListener { v, _, _, _, _, _, _, _, _ ->
            val paneW = v.width
            val paneH = v.height
            if (paneW <= 0 || paneH <= 0) return@addOnLayoutChangeListener
            val vw: Int
            val vh: Int
            val scale: Float
            val tx: Float
            if (viewMode == 1) {
                vw = paneW
                vh = paneH
                scale = 1f
                tx = 0f
            } else {
                val density = resources.displayMetrics.density.coerceAtLeast(1f)
                scale = minOf(1f, paneW.toFloat() / (385f * density), paneH.toFloat() / (650f * density)).coerceIn(0.28f, 1f)
                val maxGameWpx = kotlin.math.round(520f * density).toInt()
                vw = kotlin.math.round(paneW / scale).toInt().coerceAtMost(maxOf(paneW, maxGameWpx)).coerceAtLeast(paneW)
                vh = kotlin.math.round(paneH / scale).toInt().coerceAtLeast(paneH)
                tx = ((paneW - vw * scale) / 2f).coerceAtLeast(0f)
            }
            sv.pivotX = 0f
            sv.pivotY = 0f
            sv.scaleX = scale
            sv.scaleY = scale
            sv.translationX = tx
            val lp = sv.layoutParams
            if (lp.width != vw || lp.height != vh) {
                sv.layoutParams = FrameLayout.LayoutParams(vw, vh)
            }
        }
        surfaceWrap.addView(sv)

        // Placeholder overlay while loading / stopped / API < 30
        val ph = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setBackgroundColor(Color.parseColor("#0d1117"))
            setPadding(dp(8), dp(16), dp(8), dp(8))
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }
        val phTitle = TextView(this).apply {
            text = "Đang chờ..."
            setTextColor(Color.parseColor("#e6edf3"))
            textSize = 12f
            setTypeface(null, Typeface.BOLD)
            gravity = Gravity.CENTER
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        val phSub = TextView(this).apply {
            text = ""
            setTextColor(Color.parseColor("#8b949e"))
            textSize = 10.5f
            gravity = Gravity.CENTER
            setPadding(0, dp(4), 0, dp(8))
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
        }
        val phRun = Button(this).apply {
            text = "▶ Chạy"
            textSize = 11f
            isAllCaps = false
            setTextColor(Color.WHITE)
            background = roundedBg("#238636", "#2ea043", 1, 6)
            setPadding(dp(10), dp(4), dp(10), dp(4))
            minHeight = dp(30)
            minimumHeight = dp(30)
            minWidth = 0
            minimumWidth = 0
            setOnClickListener {
                try {
                    CoordinatorService.instance?.startAccount(accId, bypassStagger = true)
                    scheduleSurfaceSync(immediate = false)
                } catch (e: Throwable) {
                    Toast.makeText(this@MainActivity, e.message ?: "Không thể chạy", Toast.LENGTH_SHORT).show()
                }
            }
        }
        val phFallback = Button(this).apply {
            text = "👁 Xem (Android 10)"
            textSize = 11f
            isAllCaps = false
            setTextColor(Color.WHITE)
            background = roundedBg("#1f6feb", "#388bfd", 1, 6)
            setPadding(dp(10), dp(4), dp(10), dp(4))
            minHeight = dp(30)
            minimumHeight = dp(30)
            minWidth = 0
            minimumWidth = 0
            visibility = if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) View.VISIBLE else View.GONE
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(6) }
            setOnClickListener {
                Thread {
                    try {
                        kotlinx.coroutines.runBlocking {
                            CoordinatorService.instance?.openVisibleInspector(accId)
                        }
                    } catch (_: Throwable) {}
                }.start()
            }
        }
        ph.addView(phTitle)
        ph.addView(phSub)
        ph.addView(phRun)
        ph.addView(phFallback)
        surfaceWrap.addView(ph)

        // Touch shield used in 6-pane mode: single tap selects, double tap zooms to mode 1
        val shield = View(this).apply {
            visibility = if (viewMode == 6) View.VISIBLE else View.GONE
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }
        surfaceWrap.addView(shield)
        container.addView(surfaceWrap)

        val holder = PaneHolder(accId, container, sv, shield, hTitle, bAuto, bZoom, ph, phTitle, phSub, phRun, phFallback)
        shield.setOnClickListener {
            val now = System.currentTimeMillis()
            if (now - holder.lastTapAt < 350L) {
                holder.lastTapAt = 0L
                selectedAccountId = accId
                switchViewMode(1)
            } else {
                holder.lastTapAt = now
                selectedAccountId = accId
                updatePaneSelectionBorders()
            }
        }
        shield.isClickable = (viewMode == 6)
        sv.setOnTouchListener { v, ev ->
            if (viewMode == 6 || !holder.hasLivePackage || drawerOpen || oledOpen) {
                return@setOnTouchListener false
            }
            if (ev.actionMasked == MotionEvent.ACTION_DOWN && selectedAccountId != accId) {
                selectedAccountId = accId
                updatePaneSelectionBorders()
            }
            val vw = v.width
            val vh = v.height
            val sw = holder.surfaceW
            val sh = holder.surfaceH
            if (vw > 0 && vh > 0 && sw > 0 && sh > 0 && (vw != sw || vh != sh)) {
                val scaled = MotionEvent.obtain(ev)
                val sx = sw.toFloat() / vw.toFloat()
                val sy = sh.toFloat() / vh.toFloat()
                val mat = android.graphics.Matrix().apply { setScale(sx, sy) }
                scaled.transform(mat)
                CoordinatorService.instance?.dispatchLiveTabTouch(accId, scaled)
                scaled.recycle()
            } else {
                CoordinatorService.instance?.dispatchLiveTabTouch(accId, ev)
            }
            true
        }
        sv.holder.addCallback(object : SurfaceHolder.Callback {
            override fun surfaceCreated(surfaceHolder: SurfaceHolder) {
                holder.surfaceGen = surfaceGenCounter++
                holder.surfaceReady = true
                holder.hasLivePackage = false
                holder.surfaceW = sv.width.coerceAtLeast(180)
                holder.surfaceH = sv.height.coerceAtLeast(180)
                scheduleSurfaceSync(immediate = false)
            }

            override fun surfaceChanged(surfaceHolder: SurfaceHolder, format: Int, width: Int, height: Int) {
                if (holder.surfaceGen == 0) holder.surfaceGen = surfaceGenCounter++
                holder.surfaceReady = true
                holder.surfaceW = width.coerceAtLeast(180)
                holder.surfaceH = height.coerceAtLeast(180)
                scheduleSurfaceSync(immediate = false)
            }

            override fun surfaceDestroyed(surfaceHolder: SurfaceHolder) {
                holder.surfaceReady = false
                holder.hasLivePackage = false
            }
        })
        return holder
    }

    private fun updatePaneSelectionBorders() {
        panes.forEach { (id, h) ->
            val sel = id == selectedAccountId
            h.container.background = roundedBg("#0d1117", if (sel) "#388bfd" else "#30363d", if (sel) 2 else 1, 6)
        }
    }

    private fun rebuildGrid(visible: List<JSONObject>) {
        val host = panesHost ?: return
        host.removeAllViews()
        panes.clear()
        if (visible.isEmpty()) {
            val emptyTxt = TextView(this).apply {
                text = "Chưa có tài khoản nào.\nBấm ☰ hoặc vuốt cạnh trái để thêm tài khoản."
                setTextColor(Color.parseColor("#8b949e"))
                textSize = 13f
                gravity = Gravity.CENTER
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
            }
            host.addView(emptyTxt)
            return
        }

        val land = isLandscapeWide()
        val holders = visible.map { obj ->
            val id = obj.optString("id")
            createPaneHolder(id).also { panes[id] = it }
        }
        val addRow = { rowItems: List<PaneHolder> ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    0,
                    1f
                ).apply { bottomMargin = dp(2) }
            }
            rowItems.forEachIndexed { idx, h ->
                h.container.layoutParams = LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.MATCH_PARENT, 1f
                ).apply {
                    if (idx < rowItems.size - 1) rightMargin = dp(2)
                }
                row.addView(h.container)
            }
            host.addView(row)
        }

        when {
            viewMode == 1 || holders.size == 1 -> addRow(listOf(holders.first()))
            viewMode == 2 -> {
                if (land) {
                    addRow(holders.take(2))
                } else {
                    holders.take(2).forEach { addRow(listOf(it)) }
                }
            }
            else -> {
                val perRow = if (land) 3 else 2
                holders.chunked(perRow).forEach { addRow(it) }
            }
        }
        updatePaneSelectionBorders()
        scheduleSurfaceSync(immediate = false)
    }

    private fun refreshLiveChrome() {
        val coord = CoordinatorService.instance
        if (coord == null) {
            statusBadge?.text = "..."
            return
        }
        bindCoordinatorCallbacks()
        val snap = try { coord.getLiveChromeSummary() } catch (_: Throwable) { return }
        val accs = snap.optJSONArray("accounts") ?: JSONArray()
        val pgs = snap.optJSONArray("proxyGroups") ?: JSONArray()
        val online = snap.optInt("onlinePlayingCount", 0)
        val total = accs.length()
        val netKnb = snap.optInt("netKnbEst", 0)
        val anyActive = online > 0 || (0 until total).any { idx ->
            val st = accs.optJSONObject(idx)?.optJSONObject("runtime")?.optString("status")
            st in listOf("STARTING", "LOGGING_IN", "RUNNING", "TRANSFERRING")
        }
        hasAnyRunningAccount = anyActive
        syncKeepScreenOn()
        if (autoOledEnabled && hasAnyRunningAccount && activityResumed && !oledOpen && !drawerOpen &&
            (System.currentTimeMillis() - lastUserTouchAt) >= AUTO_OLED_IDLE_MS
        ) {
            setOledOverlayVisible(true)
            return
        }

        if (selectedAccountId.isEmpty() && total > 0) {
            selectedAccountId = accs.optJSONObject(0)?.optString("id").orEmpty()
        }
        if (activeIpGroupId.isEmpty() && total > 0) {
            activeIpGroupId = accs.optJSONObject(0)?.optString("proxyGroupId", "direct")?.ifBlank { "direct" } ?: "direct"
        }

        val nextStatusTxt = "$online/$total"
        if (statusBadge?.text?.toString() != nextStatusTxt) statusBadge?.text = nextStatusTxt
        val nextKnbTxt = "${if (netKnb >= 0) "+" else ""}$netKnb"
        if (knbBadge?.text?.toString() != nextKnbTxt) knbBadge?.text = nextKnbTxt
        knbBadge?.setTextColor(Color.parseColor(if (netKnb >= 0) "#3fb950" else "#f85149"))

        // Update IP group selector buttons in mode 2
        if (viewMode == 2) {
            val ipSigBuilder = StringBuilder(activeIpGroupId).append('|')
            for (i in 0 until pgs.length()) {
                val g = pgs.optJSONObject(i) ?: continue
                ipSigBuilder.append(g.optString("id")).append(':').append(g.optString("name")).append('|')
            }
            val ipSig = ipSigBuilder.toString()
            if (ipSig != lastIpRowSig) {
                lastIpRowSig = ipSig
                val row = ipGroupRow
                row?.removeAllViews()
                for (i in 0 until pgs.length()) {
                    val g = pgs.optJSONObject(i) ?: continue
                    val gid = g.optString("id")
                    val cnt = (0 until total).count { accs.optJSONObject(it)?.optString("proxyGroupId", "direct")?.ifBlank { "direct" } == gid }
                    if (cnt == 0 && pgs.length() > 3) continue
                    val active = gid == activeIpGroupId
                    val btn = Button(this).apply {
                        text = g.optString("name").substringBefore(" (").take(10)
                        textSize = 10.5f
                        isAllCaps = false
                        setTextColor(Color.parseColor(if (active) "#ffffff" else "#8b949e"))
                        background = roundedBg(if (active) "#1f6feb" else "#21262d", if (active) "#388bfd" else "#30363d", 1, 5)
                        setPadding(dp(7), dp(2), dp(7), dp(2))
                        minHeight = dp(24)
                        minimumHeight = dp(24)
                        minWidth = 0
                        minimumWidth = 0
                        layoutParams = LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.WRAP_CONTENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT
                        ).apply { rightMargin = dp(4) }
                        setOnClickListener {
                            activeIpGroupId = gid
                            val firstInGroup = (0 until total).mapNotNull { accs.optJSONObject(it) }
                                .firstOrNull { it.optString("proxyGroupId", "direct").ifBlank { "direct" } == gid }
                            if (firstInGroup != null) selectedAccountId = firstInGroup.optString("id")
                            lastIpRowSig = ""
                            lastGridSig = ""
                            refreshLiveChrome()
                            scheduleSurfaceSync(immediate = false)
                        }
                    }
                    row?.addView(btn)
                }
            }
        }

        // Build/update visible panes
        val visible = pickVisibleAccounts(accs)
        val gridSig = "$viewMode|${isLandscapeWide()}|${visible.joinToString(",") { it.optString("id") }}"
        if (gridSig != lastGridSig) {
            lastGridSig = gridSig
            rebuildGrid(visible)
        }

        for (obj in visible) {
            val id = obj.optString("id")
            val h = panes[id] ?: continue
            val rt = obj.optJSONObject("runtime")
            val st = rt?.optString("status") ?: "STOPPED"
            val nm = obj.optString("charName").ifBlank { rt?.optString("charName").orEmpty() }.ifBlank { obj.optString("username") }
            val sect = obj.optString("sectShort").ifBlank { rt?.optString("sectShort").orEmpty() }
            val lv = rt?.optInt("lvl", 0) ?: 0
            val act = rt?.optString("actionStatus").orEmpty().take(if (viewMode == 6) 8 else 18)
            val dot = resolveTabStatusDot(rt)
            val meta = listOfNotNull(sect.ifBlank { null }?.plus(if (lv > 0) lv else ""), act.ifBlank { null }).joinToString("·")
            val nextHTitle = if (meta.isNotEmpty() && viewMode != 6) "$dot $nm ($meta)" else "$dot $nm"
            if (h.headerTitle.text?.toString() != nextHTitle) h.headerTitle.text = nextHTitle
            val autoOn = obj.optJSONObject("autoConfig")?.optBoolean("on", true) != false
            h.btnAuto.setTextColor(Color.parseColor(if (autoOn) "#3fb950" else "#d29922"))
            val nextZoom = if (viewMode == 1) "⊞" else "⛶"
            if (h.btnZoom.text?.toString() != nextZoom) h.btnZoom.text = nextZoom

            val runningNow = st in listOf("RUNNING", "LOGGING_IN", "TRANSFERRING")
            if (runningNow && h.hasLivePackage && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                if (h.placeholderBox.visibility != View.GONE) h.placeholderBox.visibility = View.GONE
            } else {
                if (h.placeholderBox.visibility != View.VISIBLE) h.placeholderBox.visibility = View.VISIBLE
                val nextPhTitle = "$nm · $st"
                if (h.placeholderTitle.text?.toString() != nextPhTitle) h.placeholderTitle.text = nextPhTitle
                val nextPhSub = if (runningNow) {
                    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) "Android 10: bấm nút Xem để mở cửa sổ game."
                    else rt?.optString("actionStatus").orEmpty().ifBlank { "Đang kết nối màn hình game..." }
                } else {
                    "Tài khoản đang tắt"
                }
                if (h.placeholderSub.text?.toString() != nextPhSub) h.placeholderSub.text = nextPhSub
                val nextRunVis = if (runningNow) View.GONE else View.VISIBLE
                if (h.placeholderRunBtn.visibility != nextRunVis) h.placeholderRunBtn.visibility = nextRunVis
            }
        }

        // Bottom tab bar visible in ALL view modes (1 / 2 / 6)
        val visibleIds = visible.map { it.optString("id") }.toSet()
        val bSig = "$viewMode|${visibleIds.sorted().joinToString(",")}|" + (0 until total).joinToString("|") {
            val a = accs.optJSONObject(it) ?: return@joinToString ""
            val rt = a.optJSONObject("runtime")
            val nm = a.optString("charName").ifBlank { a.optString("username") }
            "${a.optString("id")}:$nm:${resolveTabStatusDot(rt)}:${a.optString("id") == selectedAccountId}"
        }
        if (bSig != lastBottomTabsSig) {
            lastBottomTabsSig = bSig
            val brow = bottomTabsRow
            brow?.removeAllViews()
            for (i in 0 until total) {
                val a = accs.optJSONObject(i) ?: continue
                val id = a.optString("id")
                val pgId = a.optString("proxyGroupId", "direct").ifBlank { "direct" }
                val rt = a.optJSONObject("runtime")
                val nm = a.optString("charName").ifBlank { a.optString("username") }
                val dot = resolveTabStatusDot(rt)
                val isSelected = id == selectedAccountId
                val isVisibleInPane = visibleIds.contains(id)
                val bgHex = when {
                    isSelected -> "#1f6feb"
                    isVisibleInPane && viewMode == 2 -> "#1c2d42"
                    else -> "#161b22"
                }
                val bdHex = when {
                    isSelected -> "#388bfd"
                    isVisibleInPane && viewMode == 2 -> "#3b82f6"
                    else -> "#30363d"
                }
                val btn = Button(this).apply {
                    text = "$dot $nm"
                    textSize = 12.5f
                    isAllCaps = false
                    setTextColor(Color.parseColor(if (isSelected) "#ffffff" else "#c9d1d9"))
                    background = roundedBg(bgHex, bdHex, 1, 8)
                    setPadding(dp(12), dp(8), dp(12), dp(8))
                    minHeight = dp(42)
                    minimumHeight = dp(42)
                    minWidth = 0
                    minimumWidth = 0
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                    ).apply { rightMargin = dp(6) }
                    setOnClickListener {
                        selectedAccountId = id
                        when (viewMode) {
                            2 -> {
                                activeIpGroupId = pgId
                                lastIpRowSig = ""
                                lastGridSig = ""
                                lastBottomTabsSig = ""
                                refreshLiveChrome()
                                scheduleSurfaceSync(immediate = false)
                            }
                            6 -> {
                                lastBottomTabsSig = ""
                                switchViewMode(1)
                            }
                            else -> {
                                lastGridSig = ""
                                lastBottomTabsSig = ""
                                refreshLiveChrome()
                                scheduleSurfaceSync(immediate = false)
                            }
                        }
                    }
                }
                brow?.addView(btn)
            }
        }

        if (oledOpen) updateOledOverlayText()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        drawerPanel?.layoutParams = (drawerPanel?.layoutParams as? FrameLayout.LayoutParams)?.apply {
            width = computeDrawerWidthPx()
        }
        lastGridSig = ""
        refreshLiveChrome()
        scheduleSurfaceSync(immediate = false)
    }

    override fun onStart() {
        super.onStart()
        bgReleaseRunnable?.let { mainHandler.removeCallbacks(it) }
        bgReleaseRunnable = null
        if (CoordinatorService.instance == null) {
            try {
                ContextCompat.startForegroundService(this, Intent(this, CoordinatorService::class.java))
            } catch (_: Throwable) {}
        }
        mainHandler.removeCallbacks(uiRefreshRunnable)
        mainHandler.post(uiRefreshRunnable)
    }

    override fun onResume() {
        super.onResume()
        activityResumed = true
        lastUserTouchAt = System.currentTimeMillis()
        activeInstance = java.lang.ref.WeakReference(this)
        bindCoordinatorCallbacks()
        syncKeepScreenOn()
        if (!oledOpen) scheduleSurfaceSync(immediate = true)
    }

    override fun onPause() {
        activityResumed = false
        if (activeInstance?.get() === this) activeInstance = null
        if (oledOpen) {
            try {
                val lp = window.attributes
                lp.screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
                window.attributes = lp
            } catch (_: Throwable) {}
        }
        super.onPause()
    }

    override fun onStop() {
        super.onStop()
        mainHandler.removeCallbacks(uiRefreshRunnable)
        syncSurfacesRunnable?.let { mainHandler.removeCallbacks(it) }
        // Pause GPU rendering of all panes when app is backgrounded (AutoPilot keeps running 1.0x!)
        CoordinatorService.instance?.detachAllLiveTabSurfaces()
        panes.values.forEach { it.hasLivePackage = false }
        if (!isChangingConfigurations) {
            bgReleaseRunnable?.let { mainHandler.removeCallbacks(it) }
            val r = Runnable { if (!drawerOpen) releaseDrawerWebView() }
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
        when {
            oledOpen -> setOledOverlayVisible(false)
            drawerOpen -> setDrawerVisible(false)
            else -> moveTaskToBack(true)
        }
    }

    override fun onDestroy() {
        if (activeInstance?.get() === this) activeInstance = null
        mainHandler.removeCallbacks(uiRefreshRunnable)
        bgReleaseRunnable?.let { mainHandler.removeCallbacks(it) }
        syncSurfacesRunnable?.let { mainHandler.removeCallbacks(it) }
        CoordinatorService.instance?.let {
            it.detachAllLiveTabSurfaces()
            if (it.onFocusLiveTabRequested != null) it.onFocusLiveTabRequested = null
            if (it.onSurfacePackageReady != null) it.onSurfacePackageReady = null
            if (it.onInputFocusRequested != null) it.onInputFocusRequested = null
        }
        if (oledOpen) {
            applyScreenDim(false)
            sleepWakeController.restoreAutoScreenWake()
        }
        try { unregisterReceiver(exitReceiver) } catch (_: Throwable) {}
        try { unregisterReceiver(screenWakeReceiver) } catch (_: Throwable) {}
        panes.clear()
        releaseDrawerWebView()
        super.onDestroy()
    }
}
