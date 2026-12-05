package com.pcmonitor.usb

import android.app.AlertDialog
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ActivityInfo
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.ImageDecoder
import android.graphics.Outline
import android.graphics.drawable.AnimatedImageDrawable
import android.graphics.drawable.GradientDrawable
import android.os.BatteryManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.LayoutInflater
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.GridLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.recyclerview.widget.RecyclerView
import androidx.viewpager2.widget.ViewPager2
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONObject
import java.nio.ByteBuffer
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlin.math.roundToInt

class MainActivity : AppCompatActivity() {

    private val wsUrl = "ws://127.0.0.1:8765/ws"
    private val mediaUrl = "http://127.0.0.1:8765/api/media"
    private val mediaArtUrl = "http://127.0.0.1:8765/api/media/art"
    private val macroUrl = "http://127.0.0.1:8765/api/macro"
    private val obsUrl = "http://127.0.0.1:8765/api/obs"
    private val wallpaperUrl = "http://127.0.0.1:8765/api/wallpaper"
    private val updateApkUrl = "http://127.0.0.1:8765/api/update-apk"
    private val presetUrl = "http://127.0.0.1:8765/api/preset"
    private val ocUrl = "http://127.0.0.1:8765/api/oc"
    private val audioUrl = "http://127.0.0.1:8765/api/audio"
    private val killProcUrl = "http://127.0.0.1:8765/api/process/kill"
    private val micUrl = "http://127.0.0.1:8765/api/mic"
    private val audioDeviceUrl = "http://127.0.0.1:8765/api/audio-device"
    private val keyBlockerUrl = "http://127.0.0.1:8765/api/keyblocker"
    private val touchpadUrl = "http://127.0.0.1:8765/api/touchpad"
    private val clipboardUrl = "http://127.0.0.1:8765/api/clipboard"
    private val timerUrl = "http://127.0.0.1:8765/api/timer"
    private val gameBoostUrl = "http://127.0.0.1:8765/api/gameboost"
    private val overlayUrl = "http://127.0.0.1:8765/api/overlay"

    private val client = OkHttpClient.Builder()
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .pingInterval(10, TimeUnit.SECONDS)
        .build()

    private val mainHandler = Handler(Looper.getMainLooper())
    private var webSocket: WebSocket? = null
    private var isDestroyedFlag = false
    private var isDimmed = false
    private var orientationMode = 0
    private var lastArtVersion = -1
    private var lastWallpaperVersion = -1
    private var hasCustomWallpaper = false
    private var currentAlbumBmp: Bitmap? = null
    private var alertPulseToggle = false
    private var pixelShiftStep = 0

    private var currentTheme = "midnight"
    private var currentFontScale = 1.0f
    private var mediaAccentColor = Color.parseColor("#38BDF8")

    private data class ThemeColors(val bgTop: Int, val bgBot: Int, val card: Int, val border: Int, val accent: Int)
    private val themes = mapOf(
        "midnight" to ThemeColors(Color.parseColor("#13283F"), Color.parseColor("#070B12"), Color.parseColor("#121A26"), Color.parseColor("#2A3A4F"), Color.parseColor("#38BDF8")),
        "amoled"   to ThemeColors(Color.parseColor("#000000"), Color.parseColor("#000000"), Color.parseColor("#0A0A0A"), Color.parseColor("#1F242C"), Color.parseColor("#00E676")),
        "spide"    to ThemeColors(Color.parseColor("#291A14"), Color.parseColor("#0E0A08"), Color.parseColor("#1D1512"), Color.parseColor("#423027"), Color.parseColor("#FF8A50")),
        "cyber"    to ThemeColors(Color.parseColor("#22103B"), Color.parseColor("#08050F"), Color.parseColor("#160E26"), Color.parseColor("#3D2566"), Color.parseColor("#D946EF")),
        "pulse"    to ThemeColors(Color.parseColor("#0E0E10"), Color.parseColor("#09090B"), Color.parseColor("#161619"), Color.parseColor("#2A2A30"), Color.parseColor("#F06A2E"))
    )

    private data class BentoBlock(val id: String, val type: String, val x: Int, val y: Int, val w: Int, val h: Int, val colorHex: String, val style: String = "spark")
    private var layoutCols = 4
    private var layoutRows = 3
    private var layoutBlocks: List<BentoBlock> = listOf(
        BentoBlock("b1", "clock_weather", 0, 0, 2, 2, "#38BDF8"),
        BentoBlock("b2", "media_player",  2, 0, 2, 2, "#38BDF8"),
        BentoBlock("b3", "cpu",           0, 2, 1, 1, "#22D3EE"),
        BentoBlock("b4", "gpu",           1, 2, 1, 1, "#84CC16"),
        BentoBlock("b5", "ram",           2, 2, 1, 1, "#A78BFA"),
        BentoBlock("b6", "network",       3, 2, 1, 1, "#FB923C")
    )
    private var lastLayoutSignature = ""
    private val smartTapModes = mutableMapOf<String, Int>()
    private val blockViews = mutableMapOf<String, View>()
    private var lastPayload: JSONObject? = null
    private var lastProcSig = ""
    private var lastAudioSig = ""
    private var lastObsSig = ""

    private lateinit var rootContainer: View
    private lateinit var rootLayout: View
    private lateinit var ivCustomBg: ImageView
    private lateinit var customBgScrim: View
    private lateinit var tvStatus: TextView
    private lateinit var tvGameName: TextView
    private lateinit var btnUpdateApp: TextView
    private lateinit var btnPreset: TextView
    private lateinit var viewPager: ViewPager2
    private lateinit var dotsContainer: LinearLayout
    private lateinit var radialMenu: RadialMenuView

    // 6 Swipeable Page Containers
    private lateinit var page1BentoGrid: GridLayout
    private lateinit var page2GraphsGrid: GridLayout
    private lateinit var page3ProcHeader: TextView
    private lateinit var page3ProcGrid: GridLayout
    private lateinit var page4ObsRow: LinearLayout
    private lateinit var page4ShortcutsGrid: GridLayout
    private lateinit var page5Art: ImageView
    private lateinit var page5Title: TextView
    private lateinit var page5Artist: TextView
    private lateinit var page5Progress: ProgressBar
    private lateinit var page5PlayBtn: ImageView
    private lateinit var page5Clock: TextView
    private lateinit var page5Date: TextView
    private lateinit var page5ForecastRow: LinearLayout
    private lateinit var page6OcView: View
    private lateinit var page6MixerList: LinearLayout
    private lateinit var btnP7Mic: TextView
    private lateinit var btnP7AudioOut: TextView
    private lateinit var btnP7KeyBlock: TextView
    private lateinit var btnP7Boost: TextView
    private lateinit var btnP7Overlay: TextView
    private lateinit var tvP7Peripherals: TextView
    private lateinit var tvP7Timer: TextView
    private lateinit var tvP7ClipPreview: TextView
    private var lastTouchSendMs = 0L

    // Page 2 Detailed Graph Views
    private val detailSparks = mutableMapOf<String, SparklineView>()
    private val detailVals = mutableMapOf<String, TextView>()
    private val detailSubs = mutableMapOf<String, TextView>()

    private val timeFmt = SimpleDateFormat("HH:mm", Locale.getDefault())
    private val secFmt = SimpleDateFormat("ss", Locale.getDefault())
    private val dateFmt = SimpleDateFormat("EEEE, d MMMM", Locale("ru"))

    private val clockRunnable = object : Runnable {
        override fun run() {
            if (isDestroyedFlag) return
            val now = Date()
            val hhmm = timeFmt.format(now)
            val ss = secFmt.format(now)
            val dStr = dateFmt.format(now)

            layoutBlocks.filter { it.type == "clock_weather" }.forEach { b ->
                val v = blockViews[b.id] ?: return@forEach
                v.findViewById<TextView>(R.id.tvBlockTime)?.text = hhmm
                v.findViewById<TextView>(R.id.tvBlockSec)?.text = ss
                v.findViewById<TextView>(R.id.tvBlockDate)?.text = dStr
            }
            if (::page5Clock.isInitialized) {
                page5Clock.text = "$hhmm:$ss"
                page5Date.text = dStr.replaceFirstChar { it.uppercase() }
            }

            pixelShiftStep = (pixelShiftStep + 1) % 120
            if (pixelShiftStep == 0) {
                val offsets = listOf(-3f to -2f, 3f to -2f, 3f to 2f, -3f to 2f, 0f to 0f)
                val (dx, dy) = offsets[(System.currentTimeMillis() / 120_000L % offsets.size).toInt()]
                rootLayout.animate().translationX(dx).translationY(dy).setDuration(600).start()
            }
            mainHandler.postDelayed(this, 1000L)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setContentView(R.layout.activity_main)

        rootContainer = findViewById(R.id.rootContainer)
        rootLayout = findViewById(R.id.rootLayout)
        ivCustomBg = findViewById(R.id.ivCustomBg)
        customBgScrim = findViewById(R.id.customBgScrim)
        tvStatus = findViewById(R.id.tvStatus)
        tvGameName = findViewById(R.id.tvGameName)
        btnUpdateApp = findViewById(R.id.btnUpdateApp)
        btnPreset = findViewById(R.id.btnPreset)
        viewPager = findViewById(R.id.viewPager)
        dotsContainer = findViewById(R.id.dotsContainer)
        radialMenu = findViewById(R.id.radialMenu)

        val pages = buildAllSixPages()
        viewPager.adapter = SimplePagesAdapter(pages)
        viewPager.offscreenPageLimit = 6
        renderDots(0)
        viewPager.registerOnPageChangeCallback(object : ViewPager2.OnPageChangeCallback() {
            override fun onPageSelected(position: Int) {
                renderDots(position)
            }
        })

        findViewById<View>(R.id.btnDim).setOnClickListener { toggleDim() }
        findViewById<View>(R.id.btnRotate).setOnClickListener { cycleOrientation() }
        btnUpdateApp.setOnClickListener { triggerUsbSelfUpdate() }

        btnPreset.setOnClickListener { v ->
            v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
            viewPager.currentItem = 0
            sendPost(presetUrl, JSONObject().put("preset", "next"))
        }
        btnPreset.setOnLongClickListener {
            val names = arrayOf("✨ Главный (4×3)", "🌀 Кольца (4×3)", "🎮 Игровой (3×2)", "📺 Стример (5×3)", "🔥 Разгон (4×3)")
            val ids = arrayOf("tiktok", "gauges", "gamer", "streamer", "oc")
            AlertDialog.Builder(this).setTitle("Режим главной страницы").setItems(names) { _, w ->
                viewPager.currentItem = 0
                sendPost(presetUrl, JSONObject().put("preset", ids[w]))
            }.show()
            true
        }

        findViewById<View>(R.id.btnRadialMenu).setOnClickListener { toggleRadialMenu(true) }
        radialMenu.onDismiss = { toggleRadialMenu(false) }
        radialMenu.onSectorSelected = { id ->
            toggleRadialMenu(false)
            when (id) {
                "preset_tiktok"   -> { viewPager.currentItem = 0; sendPost(presetUrl, JSONObject().put("preset", "tiktok")) }
                "preset_gauges"   -> { viewPager.currentItem = 0; sendPost(presetUrl, JSONObject().put("preset", "gauges")) }
                "preset_gamer"    -> { viewPager.currentItem = 0; sendPost(presetUrl, JSONObject().put("preset", "gamer")) }
                "preset_streamer" -> { viewPager.currentItem = 0; sendPost(presetUrl, JSONObject().put("preset", "streamer")) }
                "preset_oc"       -> { viewPager.currentItem = 5 }
                "open_mixer"      -> { viewPager.currentItem = 5 }
                "open_macros"     -> { viewPager.currentItem = 3 }
                "open_media"      -> { viewPager.currentItem = 4 }
            }
        }

        rebuildBentoGrid()
        applyTheme()
        applyImmersiveMode()
        mainHandler.post(clockRunnable)
        connectWebSocket()
    }

    private fun buildAllSixPages(): List<View> {
        val pad = 16
        // PAGE 1: Custom Bento Dashboard
        page1BentoGrid = GridLayout(this).apply {
            layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            setPadding(pad, 6, pad, 6)
        }

        // PAGE 2: Detailed 2x2 Large Hardware Graphs (Video 00:11)
        page2GraphsGrid = GridLayout(this).apply {
            layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            columnCount = 2; rowCount = 2; setPadding(pad, 6, pad, 6)
        }
        val graphDefs = listOf(
            Triple("cpu", "ПРОЦЕССОР", "#22D3EE"),
            Triple("gpu", "ВИДЕОКАРТА", "#84CC16"),
            Triple("ram", "ПАМЯТЬ (ОЗУ)", "#A78BFA"),
            Triple("net", "СЕТЬ / FPS", "#FB923C")
        )
        graphDefs.forEachIndexed { idx, (key, title, hex) ->
            val col = Color.parseColor(hex)
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                background = makeGlassBlockBg(col)
                setPadding(24, 18, 24, 14)
                layoutParams = GridLayout.LayoutParams(GridLayout.spec(idx / 2, 1f), GridLayout.spec(idx % 2, 1f)).apply {
                    width = 0; height = 0; setMargins(10, 10, 10, 10)
                }
            }
            val top = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
            val tvTitle = TextView(this).apply { text = title; setTextColor(col); setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f); paint.isFakeBoldText = true; layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f) }
            val tvSub = TextView(this).apply { text = ""; setTextColor(Color.parseColor("#94A3B8")); setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f) }
            top.addView(tvTitle); top.addView(tvSub)
            val tvVal = TextView(this).apply { text = "--"; setTextColor(Color.WHITE); setTextSize(TypedValue.COMPLEX_UNIT_SP, 28f); paint.isFakeBoldText = true }
            val sp = SparklineView(this).apply { layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f).apply { topMargin = 8 } }
            card.addView(top); card.addView(tvVal); card.addView(sp)
            detailSparks[key] = sp; detailVals[key] = tvVal; detailSubs[key] = tvSub
            page2GraphsGrid.addView(card)
        }

        // PAGE 3: Live Windows Processes Manager (Video 00:13)
        val page3 = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setPadding(pad, 6, pad, 6)
            layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        }
        page3ProcHeader = TextView(this).apply {
            text = "ПРОЦЕССЫ · нажми на процесс, чтобы завершить"
            setTextColor(Color.parseColor("#F85149")); setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f); paint.isFakeBoldText = true
            setPadding(8, 2, 8, 8)
        }
        val procScroll = ScrollView(this).apply { layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f) }
        page3ProcGrid = GridLayout(this).apply { columnCount = 2; layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT) }
        procScroll.addView(page3ProcGrid)
        page3.addView(page3ProcHeader); page3.addView(procScroll)

        // PAGE 4: 4x3 Quick Windows Shortcuts Launcher + OBS Bar (Video 00:18)
        val page4 = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setPadding(pad, 6, pad, 6)
            layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        }
        page4ObsRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            visibility = View.GONE; setPadding(4, 0, 4, 8)
        }
        page4ShortcutsGrid = GridLayout(this).apply {
            columnCount = 4; rowCount = 3
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
        }
        val shortcuts = listOf(
            Triple("💻", "Терминал",   "sys:terminal" to "#22C55E"),
            Triple("📁", "Файлы",      "sys:files"    to "#F59E0B"),
            Triple("🌐", "Браузер",    "sys:browser"  to "#38BDF8"),
            Triple("⚙",  "Настройки",  "sys:settings" to "#60A5FA"),
            Triple("🧮", "Калькулятор","sys:calc"     to "#A78BFA"),
            Triple("📊", "Диспетчер",  "sys:taskmgr"  to "#10B981"),
            Triple("✂",  "Ножницы",    "sys:snip"     to "#F43F5E"),
            Triple("🧹", "Очист. ОЗУ", "sys:clean_ram" to "#2DD4BF"),
            Triple("🔇", "Мут звука",  "vol_mute"     to "#FB923C"),
            Triple("📸", "Скриншот",   "Win+PrintScreen" to "#34D399"),
            Triple("🌙", "Выкл. экран","sys:screen_off" to "#6366F1"),
            Triple("🔒", "Блокировка", "sys:lock"     to "#EF4444")
        )
        shortcuts.forEachIndexed { idx, (icon, label, pair) ->
            val (cmd, hex) = pair
            val col = Color.parseColor(hex)
            val tile = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER
                background = makeGlassBlockBg(col)
                setPadding(10, 10, 10, 10)
                layoutParams = GridLayout.LayoutParams(GridLayout.spec(idx / 4, 1f), GridLayout.spec(idx % 4, 1f)).apply {
                    width = 0; height = 0; setMargins(8, 8, 8, 8)
                }
                setOnClickListener { v ->
                    v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                    v.animate().scaleX(0.92f).scaleY(0.92f).setDuration(75).withEndAction {
                        v.animate().scaleX(1f).scaleY(1f).setDuration(100).start()
                    }.start()
                    sendPost(macroUrl, JSONObject().put("hotkey", cmd))
                }
            }
            val tvI = TextView(this).apply { text = icon; setTextSize(TypedValue.COMPLEX_UNIT_SP, 24f); gravity = Gravity.CENTER }
            val tvL = TextView(this).apply { text = label; setTextColor(Color.WHITE); setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f); paint.isFakeBoldText = true; gravity = Gravity.CENTER; setPadding(0, 6, 0, 0) }
            tile.addView(tvI); tile.addView(tvL)
            page4ShortcutsGrid.addView(tile)
        }
        page4.addView(page4ObsRow); page4.addView(page4ShortcutsGrid)

        // PAGE 5: Fullscreen Media Player + 5-Day Weather Forecast (Video 00:36)
        val page5 = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; setPadding(pad, 10, pad, 10); gravity = Gravity.CENTER_VERTICAL
            layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        }
        val p5Left = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; background = makeGlassBlockBg(Color.parseColor("#38BDF8"))
            setPadding(24, 20, 24, 20)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1.15f).apply { marginEnd = 14 }
        }
        val p5Top = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        page5Art = ImageView(this).apply {
            layoutParams = LinearLayout.LayoutParams(160, 160).apply { marginEnd = 20 }
            scaleType = ImageView.ScaleType.CENTER_CROP; background = makeGlassBlockBg(Color.parseColor("#38BDF8"))
            clipToOutline = true; outlineProvider = roundOutline(28f)
        }
        val p5Meta = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f) }
        page5Title = TextView(this).apply { text = "Ничего не играет"; setTextColor(Color.WHITE); setTextSize(TypedValue.COMPLEX_UNIT_SP, 19f); paint.isFakeBoldText = true; maxLines = 2 }
        page5Artist = TextView(this).apply { text = "Включи музыку на ПК"; setTextColor(Color.parseColor("#94A3B8")); setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f); maxLines = 1 }
        p5Meta.addView(page5Title); p5Meta.addView(page5Artist)
        p5Top.addView(page5Art); p5Top.addView(p5Meta)

        page5Progress = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 1000; layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 12).apply { topMargin = 20; bottomMargin = 20 }
            progressTintList = ColorStateList.valueOf(Color.parseColor("#38BDF8"))
        }
        val p5Ctrls = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        fun mkIconBtn(resId: Int, sz: Int, action: String) = ImageView(this).apply {
            setImageResource(resId); layoutParams = LinearLayout.LayoutParams(sz, sz).apply { marginEnd = 18 }
            setPadding(16, 16, 16, 16); background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Color.parseColor("#26FFFFFF")) }
            setOnClickListener { v -> v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY); sendPost(mediaUrl, JSONObject().put("action", action)) }
        }
        page5PlayBtn = mkIconBtn(R.drawable.ic_play, 112, "play_pause").apply {
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Color.parseColor("#38BDF8")) }
        }
        p5Ctrls.addView(mkIconBtn(R.drawable.ic_prev, 88, "prev"))
        p5Ctrls.addView(page5PlayBtn)
        p5Ctrls.addView(mkIconBtn(R.drawable.ic_next, 88, "next"))
        p5Ctrls.addView(mkIconBtn(R.drawable.ic_vol_down, 76, "vol_down"))
        p5Ctrls.addView(mkIconBtn(R.drawable.ic_vol_up, 76, "vol_up"))
        p5Left.addView(p5Top); p5Left.addView(page5Progress); p5Left.addView(p5Ctrls)

        val p5Right = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL
            background = makeGlassBlockBg(Color.parseColor("#22D3EE")); setPadding(20, 20, 20, 20)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f)
        }
        page5Clock = TextView(this).apply { text = "12:00:00"; setTextColor(Color.WHITE); setTextSize(TypedValue.COMPLEX_UNIT_SP, 42f); fontFeatureSettings = "tnum" }
        page5Date = TextView(this).apply { text = ""; setTextColor(Color.parseColor("#94A3B8")); setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f); setPadding(0, 0, 0, 18) }
        page5ForecastRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
        }
        p5Right.addView(page5Clock); p5Right.addView(page5Date); p5Right.addView(page5ForecastRow)
        page5.addView(p5Left); page5.addView(p5Right)

        // PAGE 6: NVAPI GPU Overclock + Per-App Volume Mixer
        val page6 = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; setPadding(pad, 10, pad, 10)
            layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        }
        page6OcView = LayoutInflater.from(this).inflate(R.layout.block_oc_controls, page6, false).apply {
            background = makeGlassBlockBg(Color.parseColor("#F97316"))
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f).apply { marginEnd = 12 }
        }
        fun wireOcBtn(id: Int, prof: String) {
            page6OcView.findViewById<View>(id).setOnClickListener { btn ->
                btn.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                sendPost(ocUrl, JSONObject().put("profile", prof))
            }
        }
        wireOcBtn(R.id.btnOcStock, "stock"); wireOcBtn(R.id.btnOcMild, "mild")
        wireOcBtn(R.id.btnOcStandard, "standard"); wireOcBtn(R.id.btnOcExtreme, "extreme")

        val p6Right = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; background = makeGlassBlockBg(Color.parseColor("#38BDF8")); setPadding(18, 14, 18, 14)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1.15f)
        }
        p6Right.addView(TextView(this).apply { text = "🎚 МИКШЕР ГРОМКОСТИ WINDOWS"; setTextColor(Color.parseColor("#38BDF8")); setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f); paint.isFakeBoldText = true; setPadding(0, 0, 0, 10) })
        val mixScroll = ScrollView(this).apply { layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f) }
        page6MixerList = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        mixScroll.addView(page6MixerList); p6Right.addView(mixScroll)
        page6.addView(page6OcView); page6.addView(p6Right)

                // PAGE 7: Touchpad + Super Remote (Mic Mute, Audio Switch, Key Blocker, Game Boost, Timer, Clipboard)
        val page7 = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; setPadding(10, 6, 10, 6)
        }
        val p7Left = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1.15f).apply { marginEnd = 10 }
        }
        val padArea = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f).apply { bottomMargin = 8 }
            background = makeGlassBlockBg(Color.parseColor("#F06A2E"))
        }
        val padHint = TextView(this).apply {
            text = "ТАЧПАД ПК\n1 палец — курсор · тап — ЛКМ"
            gravity = Gravity.CENTER
            setTextColor(Color.parseColor("#6E7681"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            layoutParams = FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT)
        }
        padArea.addView(padHint)
        var downX = 0f; var downY = 0f; var lastX = 0f; var lastY = 0f; var movedDist = 0f
        var accDx = 0f; var accDy = 0f
        padArea.setOnTouchListener { v, ev ->
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    v.parent?.requestDisallowInterceptTouchEvent(true)
                    downX = ev.x; downY = ev.y; lastX = ev.x; lastY = ev.y; movedDist = 0f; accDx = 0f; accDy = 0f
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    v.parent?.requestDisallowInterceptTouchEvent(true)
                    val dx = (ev.x - lastX) * 1.9f
                    val dy = (ev.y - lastY) * 1.9f
                    lastX = ev.x; lastY = ev.y
                    movedDist += abs(dx) + abs(dy)
                    accDx += dx; accDy += dy
                    val now = System.currentTimeMillis()
                    if (now - lastTouchSendMs >= 28 && (abs(accDx) >= 1f || abs(accDy) >= 1f)) {
                        lastTouchSendMs = now
                        val sdx = accDx.roundToInt(); val sdy = accDy.roundToInt()
                        accDx = 0f; accDy = 0f
                        sendPost(touchpadUrl, JSONObject().put("action", "move").put("dx", sdx).put("dy", sdy))
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    v.parent?.requestDisallowInterceptTouchEvent(false)
                    if (movedDist < 16f) {
                        v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                        sendPost(touchpadUrl, JSONObject().put("action", "click").put("button", "left"))
                    }
                    true
                }
                MotionEvent.ACTION_CANCEL -> { v.parent?.requestDisallowInterceptTouchEvent(false); false }
                else -> false
            }
        }
        p7Left.addView(padArea)

        val padBtnRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 66)
        }
        fun makePadBtn(label: String, onTap: () -> Unit): TextView = TextView(this).apply {
            text = label; gravity = Gravity.CENTER; setTextColor(Color.WHITE); setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            typeface = Typeface.DEFAULT_BOLD
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f).apply { setMargins(3, 0, 3, 0) }
            background = makeGlassBlockBg(Color.parseColor("#38BDF8"))
            setOnClickListener { it.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY); onTap() }
        }
        padBtnRow.addView(makePadBtn("ЛКМ") { sendPost(touchpadUrl, JSONObject().put("action", "click").put("button", "left")) })
        padBtnRow.addView(makePadBtn("ПКМ") { sendPost(touchpadUrl, JSONObject().put("action", "click").put("button", "right")) })
        padBtnRow.addView(makePadBtn("↑") { sendPost(touchpadUrl, JSONObject().put("action", "scroll").put("delta", 240)) })
        padBtnRow.addView(makePadBtn("↓") { sendPost(touchpadUrl, JSONObject().put("action", "scroll").put("delta", -240)) })
        p7Left.addView(padBtnRow)

        val p7RightScroll = ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 0.95f)
        }
        val p7Right = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

        fun makeCtrlTile(textInit: String, accentHex: String, onTap: () -> Unit): TextView = TextView(this).apply {
            text = textInit; gravity = Gravity.CENTER_VERTICAL
            setTextColor(Color.WHITE); setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f); typeface = Typeface.DEFAULT_BOLD
            setPadding(20, 14, 20, 14)
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { bottomMargin = 8 }
            background = makeGlassBlockBg(Color.parseColor(accentHex))
            setOnClickListener { it.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY); onTap() }
        }

        btnP7Mic = makeCtrlTile("🎙 Микрофон: ВКЛ", "#22C55E") { sendPost(micUrl, JSONObject()) }
        btnP7AudioOut = makeCtrlTile("🔊 Звук: переключить выход", "#38BDF8") { sendPost(audioDeviceUrl, JSONObject().put("id", "next")) }
        btnP7KeyBlock = makeCtrlTile("⌨ Блок клавиш: ВЫКЛ", "#F06A2E") { sendPost(keyBlockerUrl, JSONObject().put("mode", "cycle")) }
        btnP7Boost = makeCtrlTile("🚀 Перед игрой (RAM + Произв.)", "#A855F7") {
            btnP7Boost.text = "🚀 Оптимизация..."
            sendPost(gameBoostUrl, JSONObject())
            mainHandler.postDelayed({ btnP7Boost.text = "🚀 Перед игрой (Готово ✓)" }, 900)
        }
        btnP7Overlay = makeCtrlTile("🖥 Оверлей ПК: ВЫКЛ", "#38BDF8") { sendPost(overlayUrl, JSONObject()) }
        tvP7Peripherals = TextView(this).apply {
            text = "🔋 Периферия BT: не обнаружено"; setTextColor(Color.parseColor("#CBD5E1")); setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            setPadding(6, 2, 6, 6)
        }
        p7Right.addView(btnP7Mic); p7Right.addView(btnP7AudioOut); p7Right.addView(btnP7KeyBlock); p7Right.addView(btnP7Overlay); p7Right.addView(btnP7Boost); p7Right.addView(tvP7Peripherals)

        // Power Timer Row
        tvP7Timer = TextView(this).apply {
            text = "⏱ Таймер ПК: выкл"; setTextColor(Color.parseColor("#CBD5E1")); setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            setPadding(6, 4, 6, 4)
        }
        p7Right.addView(tvP7Timer)
        val timerRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 56).apply { bottomMargin = 8 }
        }
        timerRow.addView(makePadBtn("30м") { sendPost(timerUrl, JSONObject().put("minutes", 30).put("action", "shutdown")) })
        timerRow.addView(makePadBtn("60м") { sendPost(timerUrl, JSONObject().put("minutes", 60).put("action", "shutdown")) })
        timerRow.addView(makePadBtn("Сон 30м") { sendPost(timerUrl, JSONObject().put("minutes", 30).put("action", "sleep")) })
        timerRow.addView(makePadBtn("Стоп") { sendPost(timerUrl, JSONObject().put("minutes", 0)) })
        p7Right.addView(timerRow)

        // Shared Clipboard Card
        tvP7ClipPreview = TextView(this).apply {
            text = "📋 Буфер ПК: пусто"; maxLines = 2; setTextColor(Color.parseColor("#94A3B8")); setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f)
            setPadding(6, 2, 6, 4)
        }
        p7Right.addView(tvP7ClipPreview)
        val clipRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 56)
        }
        clipRow.addView(makePadBtn("⬇ С ПК") {
            client.newCall(Request.Builder().url(clipboardUrl).build()).enqueue(object : okhttp3.Callback {
                override fun onFailure(call: okhttp3.Call, e: java.io.IOException) {}
                override fun onResponse(call: okhttp3.Call, response: Response) {
                    response.use { res ->
                        val body = res.body?.string() ?: return
                        val txt = try { JSONObject(body).optString("text", "") } catch (_: Exception) { "" }
                        if (txt.isNotEmpty()) mainHandler.post {
                            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            cm.setPrimaryClip(ClipData.newPlainText("BentoRig", txt))
                            tvP7ClipPreview.text = "✓ Скопировано на телефон!"
                        }
                    }
                }
            })
        })
        clipRow.addView(makePadBtn("⬆ На ПК") {
            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            val txt = cm.primaryClip?.getItemAt(0)?.coerceToText(this)?.toString() ?: ""
            if (txt.isNotEmpty()) {
                sendPost(clipboardUrl, JSONObject().put("text", txt))
                tvP7ClipPreview.text = "✓ Отправлено в буфер ПК!"
            }
        })
        p7Right.addView(clipRow)
        p7RightScroll.addView(p7Right)
        page7.addView(p7Left); page7.addView(p7RightScroll)

        return listOf(page1BentoGrid, page2GraphsGrid, page3, page4, page5, page6, page7)
    }

    private fun renderDots(activeIdx: Int) {
        dotsContainer.removeAllViews()
        if (currentTheme == "pulse") {
            val labels = listOf("Главная", "Графики", "Процессы", "Пульт", "Плеер", "Разгон", "Тачпад")
            for (i in labels.indices) {
                val active = i == activeIdx
                val pill = TextView(this).apply {
                    text = if (active) "• ${labels[i]}" else labels[i]
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f)
                    typeface = Typeface.create(Typeface.DEFAULT, if (active) Typeface.BOLD else Typeface.NORMAL)
                    setTextColor(if (active) Color.parseColor("#F5F5F7") else Color.parseColor("#8B8B94"))
                    setPadding(18, 6, 18, 6)
                    layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                        setMargins(5, 0, 5, 0)
                    }
                    background = GradientDrawable().apply {
                        cornerRadius = 16f
                        setColor(if (active) Color.parseColor("#201C1A") else Color.parseColor("#141417"))
                        setStroke(2, if (active) Color.parseColor("#F06A2E") else Color.parseColor("#26262C"))
                    }
                    setOnClickListener {
                        it.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                        viewPager.setCurrentItem(i, true)
                    }
                }
                dotsContainer.addView(pill)
            }
            return
        }
        for (i in 0 until 7) {
            val active = i == activeIdx
            val dot = View(this).apply {
                layoutParams = LinearLayout.LayoutParams(if (active) 28 else 10, 10).apply { setMargins(6, 0, 6, 0) }
                background = GradientDrawable().apply {
                    cornerRadius = 10f
                    setColor(if (active) Color.WHITE else Color.parseColor("#4DFFFFFF"))
                }
            }
            dotsContainer.addView(dot)
        }
    }

    private class SimplePagesAdapter(private val pages: List<View>) : RecyclerView.Adapter<SimplePagesAdapter.VH>() {
        class VH(val container: FrameLayout) : RecyclerView.ViewHolder(container)
        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
            val fl = FrameLayout(parent.context).apply {
                layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            }
            return VH(fl)
        }
        override fun onBindViewHolder(holder: VH, position: Int) {
            holder.container.removeAllViews()
            val p = pages[position]
            (p.parent as? ViewGroup)?.removeView(p)
            holder.container.addView(p)
        }
        override fun getItemCount() = pages.size
    }

    private fun toggleRadialMenu(show: Boolean) {
        if (show) {
            radialMenu.alpha = 0f; radialMenu.scaleX = 0.85f; radialMenu.scaleY = 0.85f
            radialMenu.visibility = View.VISIBLE
            radialMenu.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(180).start()
        } else {
            radialMenu.animate().alpha(0f).scaleX(0.88f).scaleY(0.88f).setDuration(150).withEndAction { radialMenu.visibility = View.GONE }.start()
        }
    }

    private fun roundOutline(radius: Float) = object : ViewOutlineProvider() {
        override fun getOutline(view: View, outline: Outline) { outline.setRoundRect(0, 0, view.width, view.height, radius) }
    }

    private fun parseColorSafe(hex: String, fallback: Int): Int = try { Color.parseColor(hex) } catch (_: Exception) { fallback }

    private fun getBatteryText(): String {
        val intent = registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)) ?: return ""
        val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
        val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
        val charging = status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL
        if (level < 0) return ""
        return " · 🔋 ${(level * 100f / scale.coerceAtLeast(1)).roundToInt()}%" + if (charging) " ⚡" else ""
    }

    private fun makeGlassBlockBg(accent: Int, criticalPulse: Boolean = false): GradientDrawable {
        val th = themes[currentTheme] ?: themes["midnight"]!!
        if (currentTheme == "pulse") {
            val alpha = if (hasCustomWallpaper) 195 else 245
            if (criticalPulse) {
                return GradientDrawable().apply {
                    setColor(Color.argb(alpha, 92, 26, 20))
                    setStroke(3, Color.parseColor("#E0523A"))
                    cornerRadius = 20f
                }
            }
            return GradientDrawable().apply {
                setColor(Color.argb(alpha, Color.red(th.card), Color.green(th.card), Color.blue(th.card)))
                setStroke(2, th.border)
                cornerRadius = 20f
            }
        }
        if (criticalPulse) return GradientDrawable().apply { setColor(Color.argb(215, 78, 16, 20)); setStroke(4, Color.parseColor("#F85149")); cornerRadius = 32f }
        val alpha = if (hasCustomWallpaper) 175 else 210
        val topCol = Color.argb(alpha, (Color.red(th.card) * 4 + Color.red(accent)) / 5, (Color.green(th.card) * 4 + Color.green(accent)) / 5, (Color.blue(th.card) * 4 + Color.blue(accent)) / 5)
        val botCol = Color.argb(alpha, Color.red(th.card), Color.green(th.card), Color.blue(th.card))
        return GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(topCol, botCol)).apply {
            cornerRadius = 32f; setStroke(2, Color.argb(85, Color.red(accent), Color.green(accent), Color.blue(accent)))
        }
    }

    private fun rebuildBentoGrid() {
        page1BentoGrid.removeAllViews()
        blockViews.clear()
        page1BentoGrid.columnCount = layoutCols.coerceIn(2, 6)
        page1BentoGrid.rowCount = layoutRows.coerceIn(2, 5)

        val inflater = LayoutInflater.from(this)
        val th = themes[currentTheme] ?: themes["midnight"]!!

        layoutBlocks.forEach { b ->
            val accent = parseColorSafe(b.colorHex, th.accent)
            val view = when (b.type) {
                "clock_weather" -> inflater.inflate(R.layout.block_clock_weather, page1BentoGrid, false)
                "oc_controls" -> {
                    val v = inflater.inflate(R.layout.block_oc_controls, page1BentoGrid, false)
                    fun wire(id: Int, p: String) { v.findViewById<View>(id).setOnClickListener { btn -> btn.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY); sendPost(ocUrl, JSONObject().put("profile", p)) } }
                    wire(R.id.btnOcStock, "stock"); wire(R.id.btnOcMild, "mild"); wire(R.id.btnOcStandard, "standard"); wire(R.id.btnOcExtreme, "extreme")
                    v
                }
                "media_player" -> {
                    val v = inflater.inflate(R.layout.block_media_player, page1BentoGrid, false)
                    val art = v.findViewById<ImageView>(R.id.ivBlkArt)
                    art.clipToOutline = true; art.outlineProvider = roundOutline(24f)
                    currentAlbumBmp?.let { art.setImageBitmap(it) }
                    fun wBtn(id: Int, act: String) { v.findViewById<View>(id).setOnClickListener { it.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY); sendPost(mediaUrl, JSONObject().put("action", act)) } }
                    wBtn(R.id.btnBlkPrev, "prev"); wBtn(R.id.btnBlkPlay, "play_pause"); wBtn(R.id.btnBlkNext, "next"); wBtn(R.id.btnBlkVolDown, "vol_down"); wBtn(R.id.btnBlkVolUp, "vol_up")
                    v
                }
                else -> {
                    val v = inflater.inflate(R.layout.block_metric, page1BentoGrid, false)
                    v.findViewById<TextView>(R.id.tvBlkLabel).setTextColor(accent)
                    v.findViewById<TextView>(R.id.tvBlkVal).setTextSize(TypedValue.COMPLEX_UNIT_SP, 25f * currentFontScale)
                    val useGauge = b.style == "gauge"
                    v.findViewById<View>(R.id.blkSpark).visibility = if (useGauge) View.GONE else View.VISIBLE
                    v.findViewById<View>(R.id.blkGauge).visibility = if (useGauge) View.VISIBLE else View.GONE
                    v.setOnClickListener {
                        it.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                        smartTapModes[b.id] = ((smartTapModes[b.id] ?: 0) + 1) % 3
                        lastPayload?.let { pl -> updateUi(pl) }
                    }
                    v
                }
            }
            view.background = if (b.type == "clock_weather") null else makeGlassBlockBg(accent)
            val cx = b.x.coerceIn(0, layoutCols - 1); val cy = b.y.coerceIn(0, layoutRows - 1)
            val cw = b.w.coerceIn(1, layoutCols - cx); val ch = b.h.coerceIn(1, layoutRows - cy)
            view.layoutParams = GridLayout.LayoutParams(GridLayout.spec(cy, ch, ch.toFloat()), GridLayout.spec(cx, cw, cw.toFloat())).apply {
                width = 0; height = 0; setMargins(7, 7, 7, 7)
            }
            blockViews[b.id] = view
            page1BentoGrid.addView(view)
        }
    }

    private fun applyTheme() {
        val th = themes[currentTheme] ?: themes["midnight"]!!
        rootContainer.background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(th.bgTop, th.bgBot))
        layoutBlocks.forEach { b ->
            val v = blockViews[b.id] ?: return@forEach
            val accent = parseColorSafe(b.colorHex, th.accent)
            if (b.type != "clock_weather") v.background = makeGlassBlockBg(accent)
        }
        if (::viewPager.isInitialized) renderDots(viewPager.currentItem)
    }

    private fun fetchCustomWallpaper() {
        client.newCall(Request.Builder().url(wallpaperUrl).build()).enqueue(object : okhttp3.Callback {
            override fun onFailure(call: okhttp3.Call, e: java.io.IOException) { mainHandler.post { clearCustomWallpaper() } }
            override fun onResponse(call: okhttp3.Call, response: Response) {
                response.use { res ->
                    if (res.code == 200) {
                        val bytes = res.body?.bytes()
                        if (bytes != null && bytes.isNotEmpty()) {
                            val isGif = bytes.size > 6 && bytes[0] == 0x47.toByte() && bytes[1] == 0x49.toByte() && bytes[2] == 0x46.toByte()
                            if (isGif && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                                try {
                                    val drw = ImageDecoder.decodeDrawable(ImageDecoder.createSource(ByteBuffer.wrap(bytes)))
                                    mainHandler.post {
                                        hasCustomWallpaper = true; ivCustomBg.setImageDrawable(drw)
                                        if (drw is AnimatedImageDrawable) drw.start()
                                        ivCustomBg.visibility = View.VISIBLE; customBgScrim.visibility = View.VISIBLE; applyTheme()
                                    }
                                    return
                                } catch (_: Exception) {}
                            }
                            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.let { bmp ->
                                mainHandler.post {
                                    hasCustomWallpaper = true; ivCustomBg.setImageBitmap(bmp)
                                    ivCustomBg.visibility = View.VISIBLE; customBgScrim.visibility = View.VISIBLE; applyTheme()
                                }
                                return
                            }
                        }
                    }
                    mainHandler.post { clearCustomWallpaper() }
                }
            }
        })
    }

    private fun clearCustomWallpaper() {
        hasCustomWallpaper = false; ivCustomBg.setImageBitmap(null); ivCustomBg.visibility = View.GONE; customBgScrim.visibility = View.GONE; applyTheme()
    }

    private fun fetchAlbumArt() {
        client.newCall(Request.Builder().url(mediaArtUrl).build()).enqueue(object : okhttp3.Callback {
            override fun onFailure(call: okhttp3.Call, e: java.io.IOException) {}
            override fun onResponse(call: okhttp3.Call, response: Response) {
                response.use { res ->
                    if (res.code == 200) {
                        val bytes = res.body?.bytes()
                        if (bytes != null && bytes.isNotEmpty()) {
                            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.let { bmp ->
                                mainHandler.post {
                                    currentAlbumBmp = bmp
                                    page5Art.setImageBitmap(bmp)
                                    layoutBlocks.filter { it.type == "media_player" }.forEach { b ->
                                        blockViews[b.id]?.findViewById<ImageView>(R.id.ivBlkArt)?.setImageBitmap(bmp)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        })
    }

    private fun triggerUsbSelfUpdate() {
        btnUpdateApp.text = "⏳ ..."; btnUpdateApp.isEnabled = false
        val req = Request.Builder().url(updateApkUrl).post("{}".toRequestBody("application/json; charset=utf-8".toMediaType())).build()
        client.newCall(req).enqueue(object : okhttp3.Callback {
            override fun onFailure(call: okhttp3.Call, e: java.io.IOException) { mainHandler.post { btnUpdateApp.text = "⬇ Обновить"; btnUpdateApp.isEnabled = true } }
            override fun onResponse(call: okhttp3.Call, response: Response) {
                val txt = response.body?.string() ?: ""; response.close()
                mainHandler.post { btnUpdateApp.text = "⬇ Обновить"; btnUpdateApp.isEnabled = true; Toast.makeText(this@MainActivity, if (txt.contains("\"ok\":true")) "Обновлено!" else "Ошибка APK", Toast.LENGTH_SHORT).show() }
            }
        })
    }

    private fun sendPost(url: String, json: JSONObject) {
        val req = Request.Builder().url(url).post(json.toString().toRequestBody("application/json; charset=utf-8".toMediaType())).build()
        client.newCall(req).enqueue(object : okhttp3.Callback {
            override fun onFailure(call: okhttp3.Call, e: java.io.IOException) {}
            override fun onResponse(call: okhttp3.Call, response: Response) { response.close() }
        })
    }

    private fun connectWebSocket() {
        if (isDestroyedFlag) return
        webSocket = client.newWebSocket(Request.Builder().url(wsUrl).build(), object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                mainHandler.post { tvStatus.text = "● USB"; tvStatus.setTextColor(Color.parseColor("#3FB950")) }
            }
            override fun onMessage(webSocket: WebSocket, text: String) {
                try { val json = JSONObject(text); lastPayload = json; mainHandler.post { updateUi(json) } } catch (_: Exception) {}
            }
            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) = scheduleReconnect()
            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) = scheduleReconnect()
        })
    }

    private fun scheduleReconnect() {
        if (isDestroyedFlag) return
        mainHandler.post { tvStatus.text = "○ USB..."; tvStatus.setTextColor(Color.parseColor("#D29922")) }
        mainHandler.postDelayed({ connectWebSocket() }, 2000)
    }

    private fun updateUi(d: JSONObject) {
        alertPulseToggle = !alertPulseToggle
        btnUpdateApp.visibility = if (d.optBoolean("pcApkAvailable", false)) View.VISIBLE else View.GONE
        btnPreset.text = when (d.optString("activePreset", "tiktok")) {
            "gauges" -> "🌀 Кольца"; "gamer" -> "🎮 Игра"; "streamer" -> "📺 Стрим"; "oc" -> "🔥 Разгон"; else -> "✨ Главный"
        }

        val wpVer = d.optInt("wallpaperVersion", 0)
        if (wpVer != lastWallpaperVersion) { lastWallpaperVersion = wpVer; if (wpVer > 0) fetchCustomWallpaper() else clearCustomWallpaper() }

        val rCols = d.optInt("layoutCols", layoutCols).coerceIn(2, 6)
        val rRows = d.optInt("layoutRows", layoutRows).coerceIn(2, 5)
        val rBlocksArr = d.optJSONArray("layoutBlocks")
        if (rBlocksArr != null && rBlocksArr.length() > 0) {
            val sig = "$rCols:$rRows:$rBlocksArr"
            if (sig != lastLayoutSignature) {
                lastLayoutSignature = sig; layoutCols = rCols; layoutRows = rRows
                val list = mutableListOf<BentoBlock>()
                for (i in 0 until rBlocksArr.length()) {
                    val o = rBlocksArr.optJSONObject(i) ?: continue
                    list.add(BentoBlock(o.optString("id", "b$i"), o.optString("type", "cpu"), o.optInt("x", 0), o.optInt("y", 0), o.optInt("w", 1), o.optInt("h", 1), o.optString("color", "#38BDF8"), o.optString("style", "spark")))
                }
                if (list.isNotEmpty()) { layoutBlocks = list; rebuildBentoGrid() }
            }
        }

        val rTheme = d.optString("theme", currentTheme)
        val rScale = d.optDouble("fontScale", currentFontScale.toDouble()).toFloat().coerceIn(0.75f, 1.45f)
        if (rTheme != currentTheme || abs(rScale - currentFontScale) > 0.01f) {
            currentTheme = if (rTheme in themes) rTheme else "midnight"; currentFontScale = rScale; applyTheme()
        }

        val game = d.optString("activeGame", "")
        val pt = if (d.isNull("gamePlaytime")) "" else d.optString("gamePlaytime", "")
        tvGameName.text = if (game.isNotEmpty() && game != "null") (if (pt.isNotEmpty()) "$game · $pt" else game) else ""

        // Media & Art
        val mTitle = if (d.isNull("mediaTitle")) "" else d.optString("mediaTitle", "")
        val mArtist = if (d.isNull("mediaArtist")) "" else d.optString("mediaArtist", "")
        val mPlaying = d.optBoolean("mediaPlaying", false)
        val artVer = d.optInt("mediaArtVersion", 0)
        val posSec = optD(d, "mediaPosSec"); val durSec = optD(d, "mediaDurSec")
        val progVal = if (posSec != null && durSec != null && durSec > 0) ((posSec / durSec) * 1000.0).roundToInt().coerceIn(0, 1000) else 0
        if (artVer != lastArtVersion) { lastArtVersion = artVer; if (mTitle.isNotEmpty()) fetchAlbumArt() }

        page5Title.text = if (mTitle.isNotEmpty()) mTitle else "Ничего не играет"
        page5Artist.text = if (mArtist.isNotEmpty()) mArtist else "Включи музыку на ПК"
        page5Progress.progress = progVal
        page5PlayBtn.setImageResource(if (mPlaying) R.drawable.ic_pause else R.drawable.ic_play)

        // Update Page 1 Bento Blocks
        val th = themes[currentTheme] ?: themes["midnight"]!!
        val pcName = d.optString("pcName", "PC")
        val wObj = d.optJSONObject("weather")
        layoutBlocks.forEach { b ->
            val v = blockViews[b.id] ?: return@forEach
            val accent = parseColorSafe(b.colorHex, th.accent)
            when (b.type) {
                "clock_weather" -> {
                    v.findViewById<TextView>(R.id.tvBlockPcStatus)?.text = "● $pcName · USB${getBatteryText()}"
                    if (wObj != null && !wObj.isNull("tempC")) {
                        v.findViewById<TextView>(R.id.tvWeatherIcon)?.text = wObj.optString("icon", "⛅")
                        v.findViewById<TextView>(R.id.tvWeatherTemp)?.text = "${wObj.optDouble("tempC").roundToInt()}°"
                        val desc = wObj.optString("desc", ""); val city = wObj.optString("city", "")
                        v.findViewById<TextView>(R.id.tvWeatherDesc)?.text = if (city.isNotEmpty()) "$desc · $city" else desc
                        val mx = if (wObj.isNull("maxC")) "?" else "${wObj.optDouble("maxC").roundToInt()}°"
                        val mn = if (wObj.isNull("minC")) "?" else "${wObj.optDouble("minC").roundToInt()}°"
                        val fl = if (wObj.isNull("feelsLikeC")) "?" else "${wObj.optDouble("feelsLikeC").roundToInt()}°"
                        v.findViewById<TextView>(R.id.tvWeatherSub)?.text = "↑$mx ↓$mn · Ощущается как $fl"
                    }
                }
                "media_player" -> {
                    v.findViewById<TextView>(R.id.tvBlkMediaTitle)?.text = if (mTitle.isNotEmpty()) mTitle else "Ничего не играет"
                    v.findViewById<TextView>(R.id.tvBlkMediaArtist)?.text = if (mArtist.isNotEmpty()) mArtist else "Нажмите ▶ для продолжения"
                    v.findViewById<ImageView>(R.id.btnBlkPlay)?.setImageResource(if (mPlaying) R.drawable.ic_pause else R.drawable.ic_play)
                    v.findViewById<ProgressBar>(R.id.pbBlkMedia)?.progress = progVal
                }
                "oc_controls" -> updateOcBlock(v, d)
                else -> bindMetricBlock(v, b, d, accent)
            }
        }

        // Update Page 2 Large Graphs
        optD(d, "cpuLoad")?.let { v -> detailVals["cpu"]?.text = "${v.roundToInt()}%"; detailSparks["cpu"]?.addPoint((v/100).toFloat(), Color.parseColor("#22D3EE")); detailSubs["cpu"]?.text = "${optD(d,"cpuTemp")?.roundToInt() ?: "--"}°C · ${d.optString("cpuName","")}" }
        optD(d, "gpuLoad")?.let { v -> detailVals["gpu"]?.text = "${v.roundToInt()}%"; detailSparks["gpu"]?.addPoint((v/100).toFloat(), Color.parseColor("#84CC16")); detailSubs["gpu"]?.text = "${optD(d,"gpuTemp")?.roundToInt() ?: "--"}°C · ${optD(d,"gpuClock")?.roundToInt() ?: "--"} МГц" }
        optD(d, "ramLoad")?.let { v -> detailVals["ram"]?.text = "${String.format("%.1f", optD(d,"ramUsedGb") ?: 0.0)} ГБ"; detailSparks["ram"]?.addPoint((v/100).toFloat(), Color.parseColor("#A78BFA")); detailSubs["ram"]?.text = "${v.roundToInt()}% из ${optD(d,"ramTotalGb")?.roundToInt() ?: 16} ГБ" }
        val fpsV = if (d.isNull("fps")) null else d.optInt("fps")
        val upV = optD(d, "netUpMbps")
        if (fpsV != null) { detailVals["net"]?.text = "$fpsV FPS"; detailSparks["net"]?.addPoint(fpsV/165f, Color.parseColor("#FB923C")); detailSubs["net"]?.text = "↑${String.format("%.1f", upV ?: 0.0)} Мбит · Ping ${if (d.isNull("pingMs")) "--" else d.optInt("pingMs")} мс" }
        else if (upV != null) { detailVals["net"]?.text = "↑${String.format("%.1f", upV)} Мбит"; detailSparks["net"]?.addPoint((upV/50).toFloat(), Color.parseColor("#FB923C")); detailSubs["net"]?.text = "↓${String.format("%.1f", optD(d,"netDownMbps") ?: 0.0)} Мбит · Ping ${if (d.isNull("pingMs")) "--" else d.optInt("pingMs")} мс" }

        // Update Page 3 Processes, Page 4 OBS, Page 5 5-Day Forecast, Page 6 OC + Mixer
        updateProcessesPage(d)
        updateObsRow(d)
        updateForecastRow(wObj)
        updateOcBlock(page6OcView, d)
        updateAudioMixer(d)
    }

    private fun updateOcBlock(v: View, d: JSONObject) {
        val prof = d.optString("ocProfile", "stock")
        v.findViewById<TextView>(R.id.tvOcStatus)?.text = d.optString("ocStatus", "Сток (0 / 0 МГц)")
        fun style(id: Int, on: Boolean, hex: String) {
            val tv = v.findViewById<TextView>(id) ?: return
            val c = Color.parseColor(hex)
            tv.background = GradientDrawable().apply { cornerRadius = 22f; setColor(if (on) Color.argb(95, Color.red(c), Color.green(c), Color.blue(c)) else Color.parseColor("#18202C")); setStroke(if (on) 3 else 1, if (on) c else Color.parseColor("#30363D")) }
        }
        style(R.id.btnOcStock, prof == "stock", "#94A3B8"); style(R.id.btnOcMild, prof == "mild", "#38BDF8")
        style(R.id.btnOcStandard, prof == "standard", "#F59E0B"); style(R.id.btnOcExtreme, prof == "extreme", "#F85149")
    }

    private fun updateProcessesPage(d: JSONObject) {
        val arr = d.optJSONArray("topProcesses") ?: return
        val sig = arr.toString()
        if (sig == lastProcSig) return
        lastProcSig = sig
        val used = optD(d, "ramUsedGb"); val total = optD(d, "ramTotalGb")
        page3ProcHeader.text = "ПРОЦЕССЫ · ОЗУ ${String.format("%.1f", used ?: 0.0)} / ${total?.roundToInt() ?: 16} ГБ · нажми для завершения"
        page3ProcGrid.removeAllViews()
        val colors = listOf("#F43F5E", "#FB923C", "#F59E0B", "#84CC16", "#22D3EE", "#38BDF8", "#A78BFA")
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val name = o.optString("name", "")
            val mb = o.optInt("ramMb", 0)
            val col = Color.parseColor(colors[i % colors.size])
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                background = makeGlassBlockBg(col); setPadding(20, 14, 20, 14)
                layoutParams = GridLayout.LayoutParams(GridLayout.spec(i / 2), GridLayout.spec(i % 2, 1f)).apply { width = 0; setMargins(8, 6, 8, 6) }
                setOnClickListener {
                    AlertDialog.Builder(this@MainActivity).setTitle("Завершить $name?").setMessage("Процесс занимает $mb МБ ОЗУ.")
                        .setPositiveButton("Завершить") { _, _ -> sendPost(killProcUrl, JSONObject().put("name", name)) }
                        .setNegativeButton("Отмена", null).show()
                }
            }
            val tvN = TextView(this).apply { text = name; setTextColor(Color.WHITE); setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f); paint.isFakeBoldText = true; layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f); maxLines = 1 }
            val tvM = TextView(this).apply { text = if (mb >= 1024) "${String.format("%.1f", mb / 1024.0)} ГБ" else "$mb МБ"; setTextColor(col); setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f); paint.isFakeBoldText = true }
            row.addView(tvN); row.addView(tvM)
            page3ProcGrid.addView(row)
        }
    }

    private fun updateObsRow(d: JSONObject) {
        val conn = d.optBoolean("obsConnected", false)
        page4ObsRow.visibility = if (conn) View.VISIBLE else View.GONE
        if (!conn) return
        val live = d.optBoolean("obsStreaming", false); val rec = d.optBoolean("obsRecording", false)
        val cur = d.optString("obsCurrentScene", ""); val arr = d.optJSONArray("obsScenes")
        val sig = "$live|$rec|$cur|$arr"
        if (sig == lastObsSig) return
        lastObsSig = sig
        page4ObsRow.removeAllViews()
        fun pill(txt: String, active: Boolean, act: String, scene: String? = null) = TextView(this).apply {
            text = txt; setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f); setPadding(20, 10, 20, 10)
            setTextColor(if (active) Color.parseColor("#090C10") else Color.WHITE)
            background = GradientDrawable().apply { cornerRadius = 24f; setColor(if (active) Color.parseColor("#F85149") else Color.parseColor("#1E293B")) }
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { marginEnd = 10 }
            setOnClickListener { sendPost(obsUrl, JSONObject().put("action", act).apply { if (scene != null) put("sceneName", scene) }) }
        }
        page4ObsRow.addView(pill(if (live) "🔴 LIVE" else "○ Стрим", live, "toggle_stream"))
        page4ObsRow.addView(pill(if (rec) "🔴 Запись" else "⏺ Запись", rec, "toggle_record"))
        if (arr != null) for (i in 0 until arr.length()) {
            val s = arr.optString(i)
            page4ObsRow.addView(pill(s, s == cur, "switch_scene", s))
        }
    }

    private fun updateForecastRow(wObj: JSONObject?) {
        val arr = wObj?.optJSONArray("forecast") ?: return
        if (page5ForecastRow.childCount == arr.length()) return
        page5ForecastRow.removeAllViews()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val col = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
            col.addView(TextView(this).apply { text = o.optString("day", ""); setTextColor(Color.parseColor("#94A3B8")); setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f); gravity = Gravity.CENTER })
            col.addView(TextView(this).apply { text = o.optString("icon", "⛅"); setTextSize(TypedValue.COMPLEX_UNIT_SP, 22f); gravity = Gravity.CENTER; setPadding(0, 6, 0, 6) })
            col.addView(TextView(this).apply { text = "${o.optInt("maxC")}°"; setTextColor(Color.WHITE); setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f); paint.isFakeBoldText = true; gravity = Gravity.CENTER })
            col.addView(TextView(this).apply { text = "${o.optInt("minC")}°"; setTextColor(Color.parseColor("#64748B")); setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f); gravity = Gravity.CENTER })
            page5ForecastRow.addView(col)
        }
    }

    private fun updateAudioMixer(d: JSONObject) {
        val arr = d.optJSONArray("audioSessions") ?: return
        val sig = arr.toString()
        if (sig == lastAudioSig) return
        lastAudioSig = sig
        page6MixerList.removeAllViews()
        val th = themes[currentTheme] ?: themes["midnight"]!!
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val pid = o.optInt("pid"); val name = o.optString("name", "App"); val vol = o.optInt("volume", 100); val muted = o.optBoolean("muted", false)
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(6, 10, 6, 10) }
            val tvN = TextView(this).apply { text = name; setTextColor(Color.WHITE); setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f); layoutParams = LinearLayout.LayoutParams(170, LinearLayout.LayoutParams.WRAP_CONTENT); maxLines = 1 }
            val tvP = TextView(this).apply { text = if (muted) "MUTE" else "$vol%"; setTextColor(if (muted) Color.parseColor("#F85149") else th.accent); setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f); layoutParams = LinearLayout.LayoutParams(82, LinearLayout.LayoutParams.WRAP_CONTENT) }
            val sb = SeekBar(this).apply {
                max = 100; progress = vol; progressTintList = ColorStateList.valueOf(th.accent); thumbTintList = ColorStateList.valueOf(th.accent)
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(s: SeekBar?, p: Int, u: Boolean) { if (u) tvP.text = "$p%" }
                    override fun onStartTrackingTouch(s: SeekBar?) {}
                    override fun onStopTrackingTouch(s: SeekBar?) { sendPost(audioUrl, JSONObject().put("pid", pid).put("volume", s?.progress ?: 100).put("muted", false)) }
                })
            }
            val btnM = TextView(this).apply { text = if (muted) "🔇" else "🔊"; setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f); setPadding(10, 4, 4, 4); setOnClickListener { sendPost(audioUrl, JSONObject().put("pid", pid).put("muted", !muted)) } }
            row.addView(tvN); row.addView(sb); row.addView(tvP); row.addView(btnM)
            page6MixerList.addView(row)
        }
        updatePage7(d)
    }

    private fun updatePage7(d: JSONObject) {
        if (!::btnP7Mic.isInitialized) return
        val micMuted = d.optBoolean("micMuted", false)
        btnP7Mic.text = if (micMuted) "🔇 Микрофон: ВЫКЛ (МУТ)" else "🎙 Микрофон: ВКЛ"
        btnP7Mic.background = makeGlassBlockBg(if (micMuted) Color.parseColor("#E0523A") else Color.parseColor("#22C55E"), micMuted)

        val dev = d.optString("activeAudioDevice", "")
        btnP7AudioOut.text = if (dev.isNotEmpty()) "🔊 ${dev.take(26)}" else "🔊 Выход звука (сменить)"

        val kbMode = d.optString("keyBlockerMode", "off")
        val kbAct = d.optBoolean("keyBlockerActive", false)
        btnP7KeyBlock.text = when (kbMode) {
            "auto_game" -> if (kbAct) "⌨ Блок клавиш: АКТИВЕН (игра)" else "⌨ Блок клавиш: АВТО В ИГРЕ"
            "always" -> "⌨ Блок клавиш: ВСЕГДА ВКЛ"
            else -> "⌨ Блок клавиш: ВЫКЛ"
        }
        btnP7KeyBlock.background = makeGlassBlockBg(Color.parseColor("#F06A2E"), kbAct)

        val rem = d.optInt("shutdownRemainingSec", 0)
        val tAct = d.optString("shutdownAction", "")
        tvP7Timer.text = if (rem > 0) {
            val m = rem / 60; val s = rem % 60
            val lbl = if (tAct == "sleep") "Сон" else "Выкл"
            "⏱ $lbl ПК через %02d:%02d".format(m, s)
        } else "⏱ Таймер ПК: выкл"

        val ovOn = d.optBoolean("overlayEnabled", false)
        btnP7Overlay.text = if (ovOn) "🖥 Оверлей ПК: ВКЛ" else "🖥 Оверлей ПК: ВЫКЛ"
        btnP7Overlay.background = makeGlassBlockBg(if (ovOn) Color.parseColor("#F06A2E") else Color.parseColor("#38BDF8"), ovOn)

        val btArr = d.optJSONArray("peripheralBatteries")
        if (btArr != null && btArr.length() > 0) {
            val sb = StringBuilder("🔋 ")
            for (i in 0 until btArr.length()) {
                val it = btArr.optJSONObject(i) ?: continue
                if (i > 0) sb.append(" · ")
                sb.append("${it.optString("icon", "🔋")} ${it.optString("name", "").take(12)} ${it.optInt("percent", 0)}%")
            }
            tvP7Peripherals.text = sb.toString()
        } else tvP7Peripherals.text = "🔋 Периферия BT: не подключена"

        val clip = d.optString("pcClipboardPreview", "")
        if (clip.isNotEmpty()) tvP7ClipPreview.text = "📋 ПК: $clip"
    }

    private fun bindMetricBlock(v: View, b: BentoBlock, d: JSONObject, accent: Int) {
        val tvLbl = v.findViewById<TextView>(R.id.tvBlkLabel) ?: return
        val tvVal = v.findViewById<TextView>(R.id.tvBlkVal) ?: return
        val tvUnit = v.findViewById<TextView>(R.id.tvBlkUnit) ?: return
        val tvSub = v.findViewById<TextView>(R.id.tvBlkSub) ?: return
        val spark = v.findViewById<SparklineView>(R.id.blkSpark) ?: return
        val gauge = v.findViewById<GaugeView>(R.id.blkGauge)
        val tapMode = smartTapModes[b.id] ?: 0

        var lbl = b.type.uppercase(); var valStr = "--"; var unit = ""; var sub = ""
        var norm: Float? = null; var critical = false

        when (b.type) {
            "cpu" -> {
                val l = optD(d, "cpuLoad"); val t = optD(d, "cpuTemp")
                if (tapMode % 2 == 1 && t != null) { lbl = "CPU TEMP"; valStr = t.roundToInt().toString(); unit = "°C"; norm = (t/100).toFloat(); sub = "Загрузка ${l?.roundToInt() ?: 0}%" }
                else { lbl = "CPU"; if (l != null) { valStr = l.roundToInt().toString(); unit = "%"; norm = (l/100).toFloat() }; sub = (if (t != null) "${t.roundToInt()}°C · " else "") + d.optString("cpuName","") }
                critical = t != null && t >= 86.0
            }
            "gpu" -> {
                val l = optD(d, "gpuLoad"); val t = optD(d, "gpuTemp"); val vu = optD(d, "gpuVramUsedGb"); val vt = optD(d, "gpuVramTotalGb")
                lbl = "GPU"; if (l != null) { valStr = l.roundToInt().toString(); unit = "%"; norm = (l/100).toFloat() }
                sub = listOfNotNull(t?.let { "${it.roundToInt()}°C" }, if (vu != null && vt != null) "${String.format("%.1f", vu)}/${vt.roundToInt()} ГБ" else null).joinToString(" · ")
                critical = (t != null && t >= 84.0) || (vu != null && vt != null && vt > 0 && vu / vt >= 0.95)
            }
            "ram" -> {
                val p = optD(d, "ramLoad"); val u = optD(d, "ramUsedGb"); val tot = optD(d, "ramTotalGb")
                lbl = if (p != null) "RAM (${p.roundToInt()}%)" else "RAM"
                if (tapMode % 2 == 1 && p != null) { valStr = p.roundToInt().toString(); unit = "%" } else if (u != null) { valStr = String.format("%.1f", u); unit = "ГБ" }
                if (p != null) norm = (p/100).toFloat(); if (u != null && tot != null) sub = "${String.format("%.1f", u)} / ${tot.roundToInt()} ГБ"; critical = p != null && p >= 94.0
            }
            "fps" -> {
                val f = if (d.isNull("fps")) null else d.optInt("fps"); val low = if (d.isNull("fps1Low")) null else d.optInt("fps1Low")
                lbl = "FPS"; if (f != null) { valStr = f.toString(); unit = "FPS"; norm = f/165f; sub = if (low != null) "1% low: $low" else d.optString("activeGame","") } else sub = "Нет игры"
            }
            "network" -> {
                val up = optD(d, "netUpMbps"); val dn = optD(d, "netDownMbps"); lbl = "NETWORK"
                if (up != null) { valStr = if (tapMode % 2 == 1) "↑${(up*125).roundToInt()}" else "↑${String.format("%.1f", up)}"; unit = if (tapMode % 2 == 1) "КБ/с" else "Мбит"; norm = (up/50).toFloat() }
                if (dn != null) sub = if (tapMode % 2 == 1) "↓${(dn*125).roundToInt()} КБ/с" else "↓${String.format("%.1f", dn)} Мбит/с"
            }
            "cpu_temp" -> { optD(d, "cpuTemp")?.let { valStr = it.roundToInt().toString(); unit = "°C"; norm = (it/100).toFloat(); critical = it >= 86.0 }; lbl = "CPU TEMP" }
            "gpu_temp" -> { optD(d, "gpuTemp")?.let { valStr = it.roundToInt().toString(); unit = "°C"; norm = (it/100).toFloat(); critical = it >= 84.0 }; lbl = "GPU TEMP" }
            "gpu_vram" -> { val u = optD(d, "gpuVramUsedGb"); val t = optD(d, "gpuVramTotalGb"); lbl = "VRAM"; if (u != null) { valStr = String.format("%.1f", u); unit = "ГБ"; if (t != null && t > 0) { norm = (u/t).toFloat(); sub = "из ${t.roundToInt()} ГБ" } } }
            "gpu_fan" -> { optD(d, "gpuFanPct")?.let { valStr = it.roundToInt().toString(); unit = "%"; norm = (it/100).toFloat() }; optD(d, "gpuFanRpm")?.let { sub = "${it.roundToInt()} RPM" }; lbl = "GPU FAN" }
            "gpu_hotspot" -> { optD(d, "gpuHotspot")?.let { valStr = it.roundToInt().toString(); unit = "°C"; norm = (it/105).toFloat(); critical = it >= 95.0 }; lbl = "HOTSPOT" }
            "ssd_temp" -> { optD(d, "ssdTemp")?.let { valStr = it.roundToInt().toString(); unit = "°C"; norm = (it/80).toFloat(); critical = it >= 70.0 }; lbl = "SSD TEMP" }
            "ping" -> { val pm = if (d.isNull("pingMs")) null else d.optInt("pingMs"); lbl = "PING"; if (pm != null) { valStr = pm.toString(); unit = "мс"; norm = pm/150f }; sub = if (!d.isNull("jitterMs")) "±${d.optInt("jitterMs")} мс" else "" }
            "cpu_power" -> { optD(d, "cpuPower")?.let { valStr = it.roundToInt().toString(); unit = "Вт"; norm = (it/120).toFloat() }; lbl = "CPU PWR" }
            "gpu_power" -> { optD(d, "gpuPower")?.let { valStr = it.roundToInt().toString(); unit = "Вт"; norm = (it/200).toFloat() }; lbl = "GPU PWR" }
            "cpu_clock" -> { optD(d, "cpuClock")?.let { valStr = it.roundToInt().toString(); unit = "МГц"; norm = (it/5000).toFloat() }; lbl = "CPU CLK" }
            "gpu_clock" -> { optD(d, "gpuClock")?.let { valStr = it.roundToInt().toString(); unit = "МГц"; norm = (it/3000).toFloat() }; lbl = "GPU CLK" }
            "obs_live" -> { lbl = "OBS"; val live = d.optBoolean("obsStreaming", false); valStr = if (live) "LIVE" else if (d.optBoolean("obsConnected", false)) "READY" else "OFF"; sub = d.optString("obsStreamTime", ""); critical = live }
            "peripherals" -> {
                lbl = "BT ЗАРЯД"
                val bt = d.optJSONArray("peripheralBatteries")
                if (bt != null && bt.length() > 0) {
                    val f = bt.optJSONObject(0)
                    val pct = f?.optInt("percent", 0) ?: 0
                    valStr = pct.toString(); unit = "%"; norm = pct / 100f
                    sub = "${f?.optString("icon", "🔋")} ${f?.optString("name", "")}"
                    critical = pct in 1..15
                } else { valStr = "--"; sub = "Нет BT устройств" }
            }
            "top_procs" -> { lbl = "ТОП ОЗУ"; val a = d.optJSONArray("topProcesses"); if (a != null && a.length() > 0) { valStr = a.optJSONObject(0)?.optString("name", "--") ?: "--"; sub = "${String.format("%.1f", a.optJSONObject(0)?.optDouble("ramGb") ?: 0.0)} ГБ" } }
        }
        tvLbl.text = lbl; tvLbl.setTextColor(accent); tvVal.text = valStr; tvUnit.text = unit; tvSub.text = sub
        norm?.let { n -> spark.addPoint(n, accent); gauge?.setGauge(n, accent) }
        v.background = makeGlassBlockBg(accent, critical && alertPulseToggle)
    }

    private fun optD(d: JSONObject, k: String): Double? {
        if (!d.has(k) || d.isNull(k)) return null
        val v = d.optDouble(k, Double.NaN)
        return if (v.isNaN()) null else v
    }

    private fun cycleOrientation() {
        orientationMode = (orientationMode + 1) % 3
        requestedOrientation = when (orientationMode) { 1 -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE; 2 -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT; else -> ActivityInfo.SCREEN_ORIENTATION_SENSOR }
    }

    private fun toggleDim() {
        isDimmed = !isDimmed
        val lp = window.attributes; lp.screenBrightness = if (isDimmed) 0.08f else WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE; window.attributes = lp
    }

    override fun onResume() { super.onResume(); applyImmersiveMode() }
    override fun onDestroy() { isDestroyedFlag = true; mainHandler.removeCallbacks(clockRunnable); webSocket?.close(1000, "Destroyed"); client.dispatcher.executorService.shutdown(); super.onDestroy() }

    @Suppress("DEPRECATION")
    private fun applyImmersiveMode() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            WindowCompat.setDecorFitsSystemWindows(window, false)
            WindowInsetsControllerCompat(window, window.decorView).let { it.hide(WindowInsetsCompat.Type.systemBars()); it.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE }
        } else {
            window.decorView.systemUiVisibility = (View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_LAYOUT_STABLE or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN)
        }
    }
}
