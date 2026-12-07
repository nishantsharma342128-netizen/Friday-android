package com.nishant.jarvis

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.SurfaceTexture
import android.media.MediaMetadataRetriever
import android.media.MediaPlayer
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.MotionEvent
import android.view.Surface
import android.view.TextureView
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import java.io.File
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** v1.12: what the Studio needs to rebuild FRIDAY's edit in ~0.1-0.3 s after every tap (decoded once). */
class StudioSession(val job: AutoEditJob, val p16: ShortArray) {
    val db: FloatArray = Silence.frameDb(p16, 16000)
    private val ca = CutAudio.of(p16)
    private val ft = FacingTrack.decode(job.facing)
    fun build(o: ProOptions): ProEdl {
        val speech = Silence.speech(db, Silence.Opts(padMs = o.padMs, minSilenceMs = o.minSilenceMs), max(job.durationMs, db.size * 20L))
        val plan = job.planRaw?.let { ProAi.parse(it) } ?: job.plan?.let { ProPlan(it) }
        // v1.48: the SAME project the export renders (Auto Edit v2 stickers / logos / code cards / zooms / sfx included, all editable)
        return V148Project.edl(speech, job.durationMs, plan, job.face, o, db, ca, ft)
    }
}

/**
 * v1.12 FRIDAY Studio — the advanced editor: live preview (video + FRIDAY's real overlay painter + punch-in camera),
 * multi-track timeline (video filmstrip + waveform, captions, text/B-roll/stickers, music, SFX), pinch-zoom, scrubbing,
 * tap-to-select tools (split / delete / trim / speed / volume, caption text + style + position + colour, text & emoji layers
 * dragged on the preview, music + ducking, SFX, grade, style presets, export settings), undo/redo, staged export progress.
 * Every edit is stored as ProOptions (+ StudioEdits JSON), so "Auto Edit (FRIDAY)" can re-plan without losing them.
 */
class StudioActivity : Activity(), TimelineView.Listener {
    companion object {
        private val EMOJI = listOf("🔥", "💯", "😱", "🚀", "✅", "❌", "💡", "👉", "🐍", "📱", "💻", "⭐", "❤️", "😂", "🤯", "👀", "🎯", "⚡")
        private val MUSIC = listOf("loop_hiphop" to "Hip-hop (Mixkit) ⭐", "loop_lofi" to "Lo-fi", "loop_upbeat" to "Upbeat")
        private const val REQ_MUSIC = 71
        private const val REQ_AVATAR = 72
        private const val REQ_VIDEO = 73
        /** v1.62: opened by voice ("is video ko cartoon mein badlo") → press "🎨 Cartoon mein badlo" once the project is loaded. */
        const val EXTRA_CARTOON = "v162_cartoon"
        val STAGES = listOf("Audio + transcript", "Cuts plan", "B-roll", "Music + SFX + voice", "Video render", "Save")
        /** v1.48 the ONE bottom bar. */
        val BAR = listOf(Triple("edit", "✂️", "Edit"), Triple("text", "💬", "Text"), Triple("sticker", "⭐", "Sticker"), Triple("audio", "🎵", "Audio"), Triple("color", "🎨", "Color"), Triple("export", "📤", "Export"))
        val LOGOS = listOf("python" to "🐍 Python", "code" to "</> Code / Java", "app" to "📱 App / Android", "web" to "🌐 Web / JS", "ai" to "🤖 AI", "youtube" to "▶️ YouTube",
            "laptop" to "💻 Laptop", "money" to "💰 Paisa / job", "rocket" to "🚀 Fast", "idea" to "💡 Idea", "check" to "✅ Sahi", "cross" to "❌ Galat", "fire" to "🔥 Fire", "bell" to "🔔 Bell")
        fun stageOf(p: Float): Int = when { p < 0.12f -> 0; p < 0.20f -> 1; p < 0.36f -> 2; p < 0.42f -> 3; p < 0.97f -> 4; else -> 5 }
    }

    private val io = Executors.newSingleThreadExecutor()
    private val thumbIo = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private var job: AutoEditJob? = null
    private var session: StudioSession? = null
    private var edl: ProEdl? = null
    private var model: TimelineModel? = null
    private val undo = ArrayDeque<String>()
    private val redo = ArrayDeque<String>()
    private var sel: TSel? = null

    private lateinit var root: FrameLayout
    private lateinit var preview: PreviewView
    private lateinit var timeline: TimelineView
    private lateinit var tools: LinearLayout
    private lateinit var timeLabel: TextView
    private lateinit var playBtn: TextView
    private lateinit var undoBtn: TextView
    private lateinit var redoBtn: TextView
    private lateinit var hint: TextView
    // v1.48 Edit Studio chrome: one bottom bar (Edit / Text / Sticker / Audio / Color / Export) + a tool sheet above it
    private lateinit var savedChip: TextView
    private lateinit var sheetTitle: TextView
    private lateinit var barRow: LinearLayout
    private var cat = "edit"
    private var projectFile: File? = null
    private var savedAt = 0L
    private var pendingEnhance = false
    private var resultPanel: View? = null
    private var loadBtn: View? = null
    private var progressPanel: View? = null
    private var stageViews: List<TextView> = emptyList()
    private var progressBar: ProgressBar? = null
    private var progressMsg: TextView? = null
    private var cartoonBtn: TextView? = null     // v1.61.2 "🎨 Cartoon mein badlo" (top of the Studio)
    private val thumbCache = HashMap<Long, Bitmap>()
    private val thumbPending = HashSet<Long>()
    private var retriever: MediaMetadataRetriever? = null

    // ------------------------------------------------------------------ lifecycle
    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        Persona.route(Persona.FRIDAY)
        // v1.15: load exactly the export the button asked for (project → last job → the exported mp4 as one clip), never silently empty
        val lr = try { StudioLoad.resolve(this, intent) } catch (t: Throwable) { StudioLoad.Result(null, "none", listOf(t.javaClass.simpleName)) }
        loadResult = lr
        job = lr.job
        if (lr.route == "project") projectFile = intent?.getStringExtra(StudioLoad.EXTRA_PROJECT)?.let { File(it) }   // v1.48 autosave target
        pendingEnhance = intent?.getBooleanExtra(V148Project.EXTRA_ENHANCE, false) == true
        if (lr.job != null && lr.route != "last") lr.job.save(this)
        if (lr.problems.isNotEmpty()) Assistant.addLog("SYS", "Studio load (${lr.route}): ${lr.problems.joinToString("; ").take(200)}")
        buildUi()
        if (Build.VERSION.SDK_INT >= 33) onBackInvokedDispatcher.registerOnBackInvokedCallback(android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT) { leave() }
        val j = job
        if (j == null) { showLoadProblem(lr); return }
        try { retriever = MediaMetadataRetriever().apply { setDataSource(j.source) } } catch (_: Throwable) {}
        preview.open(j.source)
        if (j.planRaw != null || j.plan != null || lr.route == "video") loadSession(false) else hint.text = "⚡ \"Auto Edit (FRIDAY)\" dabao — cuts, captions, B-roll, music sab timeline pe aa jayega."
        // v1.48 "from gallery": a video with no FRIDAY analysis gets it now (plan only, no export) and opens as an editable project
        if (j.planRaw == null && j.plan == null && intent?.getBooleanExtra(V148Project.EXTRA_AUTO, false) == true) main.postDelayed({ autoEdit() }, 400)
        lr.line().takeIf { it.isNotBlank() }?.let { msg -> main.postDelayed({ hint.text = msg; toast(msg.take(90)) }, 1200) }
        if (intent?.getBooleanExtra(EXTRA_CARTOON, false) == true) voiceCartoon(0)
    }

    /** v1.62: the voice "cartoon" ask waits for the project's cuts + captions (≤ 15 s), then runs the same button. */
    private fun voiceCartoon(n: Int) {
        main.postDelayed({
            if (isFinishing) return@postDelayed
            if (session != null && edl != null) cartoonNow()
            else if (n < 15) voiceCartoon(n + 1)
            else { toast("Pehle ⚡ Auto dabao (cuts + captions), phir 🎨 Cartoon mein badlo"); try { Assistant.say("Is video ka edit pehle Auto se banao, phir cartoon mein badal dungi.") } catch (_: Throwable) {} }
        }, 1000L)
    }

    /** v1.15: the load result, kept for tests and the empty-state message. */
    var loadResult: StudioLoad.Result? = null; private set

    override fun onNewIntent(i: Intent) {
        super.onNewIntent(i)
        if (i.hasExtra(StudioLoad.EXTRA_PROJECT) || i.hasExtra(StudioLoad.EXTRA_VIDEO)) { setIntent(i); recreate() }
    }

    /** v1.15: visible Hinglish reason + a picker, instead of a dead "Pehle video chuno". */
    private fun showLoadProblem(lr: StudioLoad.Result) {
        hint.text = lr.line(); hint.setTextColor(UiKit.ERR)
        toast("Video editor mein load nahi hui — 📂 Video chuno dabao")
        loadBtn = UiKit.primary(this, "📂  Video chuno") {
            @Suppress("DEPRECATION") startActivityForResult(Intent(Intent.ACTION_GET_CONTENT).setType("video/*").addCategory(Intent.CATEGORY_OPENABLE), REQ_VIDEO)
        }
        root.addView(loadBtn, FrameLayout.LayoutParams(dp(260), dp(60), Gravity.CENTER_HORIZONTAL or Gravity.TOP).apply { topMargin = dp(150) })
    }

    @Deprecated("pre-Android 13 back")
    override fun onBackPressed() = leave()

    private fun leave() { preview.release(); finish() }

    override fun onStart() { super.onStart(); if (EditRunner.busy) { EditRunner.listener = exportListener; showProgress() } }
    override fun onStop() { if (EditRunner.listener === exportListener) EditRunner.listener = null; preview.pause(); super.onStop() }
    override fun onDestroy() { preview.release(); try { retriever?.release() } catch (_: Throwable) {}; super.onDestroy() }

    // ------------------------------------------------------------------ UI
    private fun dp(v: Int) = Ui.dp(this, v)

    private fun pill(s: String, bg: Int = UiKit.SURFACE2, fg: Int = UiKit.TEXT, onClick: () -> Unit) = TextView(this).apply {
        text = s; setTextColor(fg); textSize = 14f; gravity = Gravity.CENTER; typeface = android.graphics.Typeface.DEFAULT_BOLD
        setPadding(dp(12), 0, dp(12), 0); minHeight = dp(40); background = UiKit.bg(context, bg, 20); setOnClickListener { onClick() }
    }

    private fun buildUi() {
        root = FrameLayout(this).apply { setBackgroundColor(UiKit.BG) }
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        // v1.48 top bar: back · title · saved state · gallery · ⚡ Auto Edit (everything else lives in the bottom bar)
        val bar = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dp(4), dp(4), dp(8), dp(4)) }
        bar.addView(UiKit.text(this, "←", 24f, UiKit.TEXT, bold = true).apply { gravity = Gravity.CENTER; setOnClickListener { leave() }; contentDescription = "Back" }, LinearLayout.LayoutParams(dp(48), dp(48)))
        bar.addView(UiKit.text(this, "Edit Studio", 18f, UiKit.TEXT, black = true).apply { maxLines = 1; isSingleLine = true }, LinearLayout.LayoutParams(-2, -2))
        savedChip = UiKit.text(this, V148Project.savedLine(0), 11.5f, UiKit.OK, bold = true).apply { setPadding(dp(10), dp(3), dp(10), dp(3)); background = UiKit.bg(context, UiKit.OK_BG, 12); maxLines = 1; contentDescription = "Project saved" }
        bar.addView(savedChip, LinearLayout.LayoutParams(-2, -2).apply { leftMargin = dp(8) })
        bar.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
        bar.addView(pill("📂", UiKit.SURFACE2) { pickVideo() }.also { it.contentDescription = "Gallery se video"; it.textSize = 18f }, LinearLayout.LayoutParams(dp(48), dp(44)).apply { rightMargin = dp(6) })
        bar.addView(pill("⚡ Auto", UiKit.ACCENT, UiKit.ON_ACCENT) { autoEdit() }.also { it.contentDescription = "Auto Edit (Friday)" }, LinearLayout.LayoutParams(-2, dp(44)))
        col.addView(bar)
        // v1.61.2 his ask "wo kahi chapa na ho, uper hi hona chahiye": ONE big button right under the top bar (not in a menu) —
        // his edited video → the same Cartoon Short (faceless) engine as the Video Editor chip; cuts, captions, voice stay his
        cartoonBtn = pill(CartoonShort.STUDIO_BUTTON, 0xFFFDE500.toInt(), 0xFF231200.toInt()) { cartoonNow() }.also {
            it.textSize = 17f; it.tag = CartoonShort.STUDIO_TAG; it.contentDescription = CartoonShort.STUDIO_BUTTON; it.maxLines = 1
        }
        col.addView(cartoonBtn, LinearLayout.LayoutParams(-1, dp(52)).apply { leftMargin = dp(10); rightMargin = dp(10); topMargin = dp(2); bottomMargin = dp(6) })
        refreshCartoonBtn()
        // preview (9:16)
        preview = PreviewView(this)
        col.addView(preview, LinearLayout.LayoutParams(-1, 0, 1f))
        // one thin row: play · time · undo · redo
        val tr = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dp(10), dp(4), dp(10), dp(2)) }
        playBtn = pill("▶", UiKit.PRIMARY) { togglePlay() }.also { it.contentDescription = "Play"; it.textSize = 18f }
        tr.addView(playBtn, LinearLayout.LayoutParams(dp(56), dp(44)))
        val mid = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(10), 0, dp(8), 0) }
        timeLabel = UiKit.text(this, "0:00.0 / 0:00.0", 13f, UiKit.TEXT, bold = true).apply { maxLines = 1; isSingleLine = true }
        mid.addView(timeLabel)
        hint = UiKit.text(this, "", 11f, UiKit.DIM).apply { maxLines = 1; isSingleLine = true; ellipsize = android.text.TextUtils.TruncateAt.END }
        mid.addView(hint)
        tr.addView(mid, LinearLayout.LayoutParams(0, -2, 1f))
        undoBtn = pill("↶", UiKit.SURFACE2) { undo() }.also { it.contentDescription = "Undo"; it.textSize = 20f }
        redoBtn = pill("↷", UiKit.SURFACE2) { redo() }.also { it.contentDescription = "Redo"; it.textSize = 20f }
        tr.addView(undoBtn, LinearLayout.LayoutParams(dp(52), dp(44)).apply { rightMargin = dp(6) })
        tr.addView(redoBtn, LinearLayout.LayoutParams(dp(52), dp(44)))
        col.addView(tr)
        // timeline
        timeline = TimelineView(this).apply { listener = this@StudioActivity; thumbs = { src -> thumb(src) }; compact() }   // v1.48: slimmer lanes → bigger preview
        col.addView(timeline, LinearLayout.LayoutParams(-1, -2))
        // tool sheet (3-6 big chips for the open category, or for the selected item)
        val sheet = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(0xFF04161B.toInt()); setPadding(0, dp(6), 0, dp(4)) }
        sheetTitle = UiKit.text(this, "", 13f, UiKit.DIM, bold = true).apply { setPadding(dp(14), 0, dp(14), dp(4)); maxLines = 1; isSingleLine = true; ellipsize = android.text.TextUtils.TruncateAt.END
            setOnClickListener { if (sel != null) { sel = null; timeline.selected = null; refreshTools() } } }
        sheet.addView(sheetTitle)
        val hs = HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false }
        tools = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(dp(8), 0, dp(8), dp(4)) }
        hs.addView(tools)
        sheet.addView(hs, LinearLayout.LayoutParams(-1, -2))
        col.addView(sheet, LinearLayout.LayoutParams(-1, -2))
        // ONE bottom bar
        barRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setBackgroundColor(0xFF03252D.toInt()); setPadding(dp(4), dp(4), dp(4), dp(6)) }
        for ((k, e, l) in BAR) barRow.addView(barButton(k, e, l), LinearLayout.LayoutParams(0, dp(64), 1f))
        col.addView(barRow, LinearLayout.LayoutParams(-1, -2))
        root.addView(col, FrameLayout.LayoutParams(-1, -1))
        setContentView(root)
        Perms.applyInsets(root)
        refreshTools()
        refreshUndo()
    }

    private fun barButton(key: String, emoji: String, label: String): View = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER; tag = key; contentDescription = label; isClickable = true
        addView(UiKit.text(context, emoji, 21f).apply { gravity = Gravity.CENTER })
        addView(UiKit.text(context, label, 12f, UiKit.TEXT, bold = true).apply { gravity = Gravity.CENTER; maxLines = 1 })
        setOnClickListener { onBar(key) }
    }

    /** Bottom bar tap: open that category's sheet (and for 🎨 / 📤 do the main thing straight away). */
    fun onBar(key: String) {
        cat = key; sel = null; timeline.selected = null
        refreshTools()
        when (key) { "color" -> if (session != null) openColor(); else -> {} }
    }

    private fun refreshBar() {
        if (!::barRow.isInitialized) return
        for (i in 0 until barRow.childCount) {
            val v = barRow.getChildAt(i) as? LinearLayout ?: continue
            val on = v.tag == cat && sel == null
            v.background = if (on) UiKit.bg(this, UiKit.SURFACE2, 14) else null
            (v.getChildAt(1) as? TextView)?.setTextColor(if (on) UiKit.ACCENT else UiKit.TEXT)
        }
    }

    private fun tool(emoji: String, label: String, on: Boolean = false, primary: Boolean = false, action: () -> Unit) {
        val v = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER; setPadding(dp(4), dp(6), dp(4), dp(6))
            background = UiKit.bg(context, when { primary -> UiKit.ACCENT; on -> UiKit.PRIMARY; else -> UiKit.SURFACE }, 16); setOnClickListener { action() }; contentDescription = label
        }
        v.addView(UiKit.text(this, emoji, 22f).apply { gravity = Gravity.CENTER })
        v.addView(UiKit.text(this, label, 11.5f, if (primary) UiKit.ON_ACCENT else UiKit.TEXT, bold = true).apply { gravity = Gravity.CENTER; maxLines = 1 })
        tools.addView(v, LinearLayout.LayoutParams(dp(73), dp(66)).apply { rightMargin = dp(6) })
    }

    private fun refreshTools() {
        tools.removeAllViews()
        val s = sel
        val m = model
        val item = if (s != null && m != null) m.items(s.lane).getOrNull(s.index) else null
        if (s == null || m == null || item == null) { category(cat); refreshBar(); return }
        when (s.lane) {
            TimelineModel.VIDEO -> {
                sheetTitle.text = "✂️ Clip ${s.index + 1} chuna  ·  ✕"
                tool("✂️", "Split") { split() }
                tool("🗑", "Delete") { deleteClip(s.index) }
                tool("⟷", "Trim") { toast("Clip ke orange kinaare kheencho — andar = chhota, bahar = kata hua wapas") }
                tool("🔍", "Zoom") { zoomHere() }
                tool("🔊", "Awaaz") { volumeMenu(s.index) }
                tool("⏩", "Speed") { speedMenu() }
                tool("↩", "Wapas") { restoreAround(s.index) }
            }
            TimelineModel.CAPS -> {
                sheetTitle.text = "💬 Caption: \"${item.label.take(28)}\"  ·  ✕"
                tool("✏️", "Badlo") { editCaption(s.index) }
                tool("🖍", "Colour") { captionColour() }
                tool("🔠", "Size") { captionCase() }
                tool("↕", "Position") { captionPos() }
                tool("🎨", "Style") { captionStyle() }
                tool("🗑", "Hatao") { hideCaption(s.index) }
            }
            TimelineModel.OVER -> overTools(item)
            TimelineModel.MUSIC -> {
                sheetTitle.text = "🎵 Music  ·  ✕"
                tool("🎵", "Badlo") { musicMenu() }
                tool("🔉", "Music vol") { musicLevel() }
                val ed = StudioEdits.decode(opt().studio)
                tool("🦆", if (ed.duck) "Duck ON" else "Duck OFF", ed.duck) { changeEd { e -> e.copy(duck = !e.duck) } }
                tool("🗑", "Music off") { change { o -> o.copy(music = null) } }
            }
            TimelineModel.SFX -> {
                sheetTitle.text = "🔊 Sound: ${item.label}  ·  ✕"
                tool("🗑", "Delete") { changeEd { e -> e.copy(hidden = e.hidden + item.key) }; deselect() }
                tool("➕", "Aur SFX") { addSfx() }
                tool("🎚", "Kitne SFX") { sfxDensity() }
            }
        }
        refreshBar()
    }

    private fun overTools(it: TItem) {
        val k = it.key
        when {
            k.startsWith("layer:") -> {
                val l = layerOf(k)
                sheetTitle.text = (if (l?.emoji == true) "😀 Sticker " else "🅣 Text: ") + (l?.text ?: "").take(24) + "  ·  ✕"
                tool("✏️", "Badlo") { editLayer(k) }
                tool("🖍", "Colour") { layerColour(k) }
                tool("➕", "Bada") { updateLayer(k) { x -> x.copy(size = (x.size * 1.2f).coerceAtMost(0.3f)) } }
                tool("➖", "Chhota") { updateLayer(k) { x -> x.copy(size = (x.size / 1.2f).coerceAtLeast(0.03f)) } }
                tool("⧉", "Duplicate") { dupLayer(k) }
                tool("⏱", "Kitni der") { layerDuration(k) }
                tool("🗑", "Delete") { deleteLayer(k) }
            }
            k.startsWith("v2l:") -> {
                sheetTitle.text = "💻 Card: ${it.label.removePrefix("</> ").take(24)}  ·  ✕"
                tool("✏️", "Badlo") { editV2Text(k, it.label.removePrefix("</> ")) }
                tool("🖍", "Colour") { paletteDialog("Card colour") { c -> changeEd { e -> e.copy(v148 = e.v148.copy(color = e.v148.color + (k to c))) } } }
                tool("➕", "Bada") { changeEd { e -> V148Project.scale(e, k, 1.2f) } }
                tool("➖", "Chhota") { changeEd { e -> V148Project.scale(e, k, 1 / 1.2f) } }
                tool("⧉", "Duplicate") { dupOver(k) }
                tool("🗑", "Delete") { deleteOver(k) }
                tool("✋", "Move") { toast("Preview pe ungli se kheencho") }
            }
            k.startsWith("sticker:") -> {
                sheetTitle.text = "⭐ Sticker / logo: ${it.label.removePrefix("★ ")}  ·  ✕"
                tool("➕", "Bada") { changeEd { e -> V148Project.scale(e, k, 1.2f) } }
                tool("➖", "Chhota") { changeEd { e -> V148Project.scale(e, k, 1 / 1.2f) } }
                tool("⧉", "Duplicate") { dupOver(k) }
                tool("🗑", "Delete") { deleteOver(k) }
                tool("✋", "Move") { toast("Preview pe ungli se kheencho — face pe nahi jaayega") }
            }
            k.startsWith("zoom:") -> {
                sheetTitle.text = "🔍 Zoom beat  ·  ✕"
                tool("🚫", "Zoom off") { deleteOver(k) }
                tool("🔍", "Yahan zoom") { zoomHere() }
            }
            k == "hook" -> {
                sheetTitle.text = "⚡ Hook  ·  ✕"
                tool("✏️", "Hook text") { editHook() }
                tool("🗑", "Hook off") { change { o -> o.copy(hook = false) }; deselect() }
            }
            k == "end" -> {
                sheetTitle.text = "🔔 Subscribe card  ·  ✕"
                tool("📺", "Channel") { channelMenu() }
                tool("🗑", "Card off") { changeEd { e -> e.copy(endCard = false) }; deselect() }
            }
            else -> {
                sheetTitle.text = it.label.take(30) + "  ·  ✕"
                tool("🗑", "Hatao") { changeEd { e -> e.copy(hidden = e.hidden + k) }; deselect() }
            }
        }
    }

    /** The sheet for a bottom-bar category when nothing is selected: 3-6 big chips, every old Studio tool reachable. */
    private fun category(c: String) {
        when (c) {
            "edit" -> {
                sheetTitle.text = "✂️ Edit — clip pe tap karo ya playhead pe kaam karo"
                tool("✂️", "Split") { split() }
                tool("🗑", "Delete") { model?.clipAt(timeline.playhead)?.let { deleteClip(it.index) } }
                tool("🔍", "Zoom") { zoomHere() }
                tool("⏩", "Speed") { speedMenu() }
                tool("🔊", "Awaaz") { model?.clipAt(timeline.playhead)?.let { volumeMenu(it.index) } }
                tool("🎯", "Style") { styleMenu() }
            }
            "text" -> {
                sheetTitle.text = "💬 Text — caption pe tap karke badlo"
                tool("🅣", "Text add") { addText() }
                tool("⚡", "Hook") { editHook() }
                tool("🎨", "Style") { captionStyle() }
                tool("🖍", "Colour") { captionColour() }
                tool("🔠", "Size") { captionCase() }
                tool("↕", "Position") { captionPos() }
            }
            "sticker" -> {
                sheetTitle.text = "⭐ Sticker — preview pe kheench ke jagah badlo"
                tool("😀", "Emoji") { addSticker() }
                tool("🐍", "Logo") { addLogo() }
                tool("💻", "Code card") { addCode() }
                tool("🔔", "Subscribe") { changeEd { e -> e.copy(endCard = true, endCardPicked = true) } }
                tool("📺", "Channel") { channelMenu() }
            }
            "audio" -> {
                val ed = StudioEdits.decode(opt().studio)
                sheetTitle.text = "🎵 Audio — music ${(opt().musicLevel * 100).toInt()}% · voice ${"%+.0f".format(java.util.Locale.US, ed.v148.voiceDb)} dB"
                tool("🎵", "Music") { musicMenu() }
                tool("🔉", "Music vol") { musicLevel() }
                tool("🎙", "Voice vol") { voiceLevel() }
                tool("🔊", "SFX add") { addSfx() }
                tool("🎚", "Kitne SFX") { sfxDensity() }
                tool("🦆", if (ed.duck) "Duck ON" else "Duck OFF", ed.duck) { changeEd { e -> e.copy(duck = !e.duck) } }
            }
            "color" -> {
                val s = V148Enhance.Settings.decode(opt().enhance)
                sheetTitle.text = "🎨 Color — " + V148Enhance.label(s)
                tool("🎨", "Color", primary = true) { openColor() }
                tool("✨", "Enhance", s.on && s.auto) { change { o -> o.copy(enhance = V148Enhance.AUTO.encode()) } }
                tool("⭘", "Original", !s.on) { change { o -> o.copy(enhance = V148Enhance.Settings().encode()) } }
                tool("👁", if (preview.before) "After" else "Before", preview.before) { preview.before = !preview.before; refreshTools() }
                tool("🎬", "Filter") { gradeMenu() }
            }
            "export" -> {
                sheetTitle.text = "📤 Export — 1080p (fail ho toh 720p, kabhi 480 nahi)"
                tool("📤", "Export", primary = true) { exportNow() }
                tool("📐", "Settings") { exportSettings() }
                tool("🎬", "Videos") { startActivity(Intent(this, PowerActivity::class.java).putExtra(PowerActivity.EXTRA_SCREEN, PowerActivity.S_VIDEOS)) }
                tool("📂", "Nayi video") { pickVideo() }
            }
        }
    }

    private fun deselect() { sel = null; timeline.selected = null; refreshTools() }

    @Suppress("DEPRECATION")
    private fun pickVideo() = startActivityForResult(Intent(Intent.ACTION_GET_CONTENT).setType("video/*").addCategory(Intent.CATEGORY_OPENABLE), REQ_VIDEO)

    // ------------------------------------------------------------------ v1.48 tools: v2 items, zoom, logo, code card, voice, colour
    private fun zoomHere() {
        val e = edl ?: return toast("Pehle ⚡ Auto Edit")
        var on = false
        changeEd { s -> V148Project.toggleZoom(s, e, timeline.playhead).also { on = it.second }.first }
        toast(if (on) "🔍 Zoom yahan lagaya" else "Zoom hata diya")
    }

    private fun deleteOver(key: String) { val e = edl ?: return; changeEd { s -> V148Project.delete(s, e.map, key) }; deselect(); toast("Hata diya (Undo ↶ se wapas)") }
    private fun dupOver(key: String) { val e = edl ?: return; changeEd { s -> V148Project.duplicate(s, e, key) }; toast("Copy bani — thoda aage") }

    private fun editV2Text(key: String, cur: String) {
        val f = UiKit.field(this, "Text", StudioEdits.decode(opt().studio).v148.text[key] ?: cur)
        AlertDialog.Builder(this).setTitle("Card ka text").setView(wrap(f)).setPositiveButton("Save") { _, _ ->
            val t = f.text.toString().trim(); if (t.isNotEmpty()) changeEd { e -> e.copy(v148 = e.v148.copy(text = e.v148.text + (key to t))) }
        }.setNegativeButton("Rehne do", null).show()
    }

    private fun addLogo() {
        val m = model ?: return toast("Pehle Auto Edit")
        val icons = LOGOS
        AlertDialog.Builder(this).setTitle("Logo / sticker (playhead pe, kandhe ke paas)").setItems(icons.map { it.second }.toTypedArray()) { _, w ->
            val (x, y) = V148Project.stickerSpot(edl?.face, 0.82f, 0.45f, V146AE.STICKER)
            changeEd { e -> e.copy(v148 = e.v148.copy(stickers = e.v148.stickers + UStk(icons[w].first, m.map.toSrc(timeline.playhead), 1600, x, y, V146AE.STICKER))) }
        }.setNegativeButton("Rehne do", null).show()
    }

    private fun addCode() {
        val m = model ?: return toast("Pehle Auto Edit")
        val f = UiKit.field(this, "Jaise: print(\"Hello\")", "")
        AlertDialog.Builder(this).setTitle("Code card (playhead pe, caption ke neeche)").setView(wrap(f)).setPositiveButton("Add") { _, _ ->
            val t = f.text.toString().trim().take(28); if (t.isEmpty()) return@setPositiveButton
            changeEd { e -> e.copy(v148 = e.v148.copy(codes = e.v148.codes + UCode(t, m.map.toSrc(timeline.playhead), 2500, 0.5f, 0.865f, V148CodeCard.WIDTH))) }
        }.setNegativeButton("Rehne do", null).show()
    }

    private fun voiceLevel() {
        val cur = StudioEdits.decode(opt().studio).v148.voiceDb
        val sb = SeekBar(this).apply { max = 24; progress = (cur + 12).toInt().coerceIn(0, 24) }
        val lab = UiKit.text(this, "", 14f, UiKit.TEXT, bold = true)
        fun upd() { lab.text = "Voice: ${"%+d".format(sb.progress - 12)} dB (0 = normal)" }
        upd()
        sb.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar?, p: Int, u: Boolean) = upd()
            override fun onStartTrackingTouch(s: SeekBar?) {}
            override fun onStopTrackingTouch(s: SeekBar?) {}
        })
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(20), dp(10), dp(20), 0); addView(lab); addView(sb) }
        AlertDialog.Builder(this).setTitle("🎙 Voice level (poori video)").setView(box)
            .setPositiveButton("Save") { _, _ -> changeEd { e -> e.copy(v148 = e.v148.copy(voiceDb = (sb.progress - 12).toFloat())) } }
            .setNegativeButton("Rehne do", null).show()
    }

    /** 🎨 → the Color panel (V148ColorUi, owned by the colour helper); the preview shows the same colour matrix the export uses. */
    private fun openColor() {
        if (job == null) return toast("Pehle video chuno")
        run {   // v1.48 merge: the clip under the playhead (or the selected clip) enables "Sirf ye clip" in the 🎨 panel
            val tm = model; val ph = timeline.playhead
            val clip = sel?.takeIf { it.lane == TimelineModel.VIDEO }?.let { s0 -> tm?.clips?.getOrNull(s0.index) } ?: tm?.clips?.firstOrNull { ph >= it.s && ph < it.e }
            V148ColorUi.open(this, V148Enhance.Settings.decode(opt().enhance), preview.frame(), clip?.src?.s) { s -> change { it.copy(enhance = s.encode()) } }
        }
    }

    private fun enhanceNow() {
        if (!V148Enhance.Settings.decode(opt().enhance).on) change { o -> o.copy(enhance = V148Enhance.AUTO.encode()) }
        cat = "color"; refreshTools(); openColor()
    }

    // ------------------------------------------------------------------ data
    private fun opt(): ProOptions = job?.pro ?: edl?.opt ?: ProOptions()

    private fun loadSession(fresh: Boolean) {
        val j = job ?: return
        hint.text = "Timeline bana rahi hoon…"
        io.execute {
            try {
                val p16 = session?.takeIf { !fresh }?.p16 ?: AutoEditEngine.decodeMono16k(this, Uri.fromFile(File(j.source)), j.durationMs) {}
                val ss = StudioSession(j, p16)
                val e = ss.build(j.pro)
                main.post { session = ss; setEdl(e); hint.text = hintFor(e); if (pendingEnhance) { pendingEnhance = false; enhanceNow() } }
            } catch (t: Throwable) { main.post { hint.text = "Timeline nahi bani: " + ExportSupport.clean(t.javaClass.simpleName + " " + (t.message ?: ""), 60) } }
        }
    }

    private fun hintFor(e: ProEdl): String {
        val src = (job?.durationMs ?: e.sourceMs) / 1000f
        return "%.1fs → %.1fs · %d clips · %d captions · tap karke badlo".format(java.util.Locale.US, src, e.outMs / 1000f, e.keep.size, e.pages.size)
    }

    private fun setEdl(e: ProEdl) {
        edl = e
        val m = TimelineModel(e, StudioEdits.decode(e.opt.studio).splits, session?.db)
        model = m
        val first = timeline.model == null
        timeline.model = m
        if (first) timeline.post { timeline.fitAll() }
        preview.setEdl(e)
        sel = sel?.takeIf { s -> m.items(s.lane).size > s.index }
        timeline.selected = sel
        refreshTools(); updateTime()
    }

    private fun rebuild() {
        val ss = session ?: return
        val o = opt()
        io.execute { val e = try { ss.build(o) } catch (_: Throwable) { null }; if (e != null) main.post { setEdl(e); hint.text = hintFor(e) } }
    }

    private fun change(f: (ProOptions) -> ProOptions) {
        val j = job ?: return
        undo.addLast(ProOptionsJson.toJson(j.pro).toString()); if (undo.size > 60) undo.removeFirst()
        redo.clear()
        j.pro = f(j.pro); save(j)
        refreshUndo(); rebuild()
    }

    /** v1.48 autosave: the last job AND the export's own project file (so "Edit Studio mein kholo" later shows these edits). */
    private fun save(j: AutoEditJob) {
        j.save(this)
        val pf = projectFile
        if (pf != null) io.execute { V148Project.saveProject(pf, j) }
        savedAt = System.currentTimeMillis()
        if (::savedChip.isInitialized) savedChip.text = V148Project.savedLine(savedAt)
    }

    private fun changeEd(f: (StudioEdits) -> StudioEdits) = change { o -> o.copy(studio = f(StudioEdits.decode(o.studio)).encode()) }

    private fun undo() {
        val j = job ?: return; val s = undo.removeLastOrNull() ?: return toast("Undo ke liye kuch nahi")
        redo.addLast(ProOptionsJson.toJson(j.pro).toString()); j.pro = ProOptionsJson.fromJson(org.json.JSONObject(s)); save(j); refreshUndo(); rebuild()
    }

    private fun redo() {
        val j = job ?: return; val s = redo.removeLastOrNull() ?: return toast("Redo ke liye kuch nahi")
        undo.addLast(ProOptionsJson.toJson(j.pro).toString()); j.pro = ProOptionsJson.fromJson(org.json.JSONObject(s)); save(j); refreshUndo(); rebuild()
    }

    private fun refreshUndo() { UiKit.setEnabledLook(undoBtn, undo.isNotEmpty()); UiKit.setEnabledLook(redoBtn, redo.isNotEmpty()) }

    // ------------------------------------------------------------------ timeline callbacks
    override fun onScrub(t: Long, fromUser: Boolean) { if (fromUser) { preview.seekEdit(t, scrub = true) }; updateTime() }
    override fun onSelect(sel: TSel?) { this.sel = sel; refreshTools(); preview.refreshOverlay() }

    /** v1.48: the selected sticker / card / text outlined on the preview (normalised box), so he sees what he is editing. */
    fun selectedBox(): V146FEdit.Box? {
        val s = sel ?: return null; if (s.lane != TimelineModel.OVER) return null
        val k = model?.over?.getOrNull(s.index)?.key ?: return null; val e = edl ?: return null
        return when {
            k.startsWith("sticker:") -> e.stickers.firstOrNull { Studio.stickerKey(e.map, it) == k }?.let(V146AE::stickerBox)
            k.startsWith("v2l:") -> e.layers.firstOrNull { V148Project.isV2Layer(it) && V148Project.layerKey(e.map, it) == k }?.let(V146AE::layerBox)
            k.startsWith("layer:") -> e.layers.firstOrNull { "layer:" + it.id == k }?.let(V146AE::layerBox)
            else -> null
        }
    }
    override fun onTrim(clip: TClip, start: Boolean, deltaMs: Long) {
        val src = clip.src
        change { o ->
            if (start) {
                if (deltaMs > 0) o.copy(forceCut = o.forceCut + Span(src.s, min(src.e - 200, src.s + deltaMs)))
                else o.copy(forceKeep = o.forceKeep + Span(max(0, src.s + deltaMs), src.s), forceCut = o.forceCut.filterNot { it.e > src.s + deltaMs && it.s < src.s })
            } else {
                if (deltaMs < 0) o.copy(forceCut = o.forceCut + Span(max(src.s + 200, src.e + deltaMs), src.e))
                else o.copy(forceKeep = o.forceKeep + Span(src.e, src.e + deltaMs), forceCut = o.forceCut.filterNot { it.s < src.e + deltaMs && it.e > src.e })
            }
        }
        toast(if ((start && deltaMs > 0) || (!start && deltaMs < 0)) "Clip chhota kiya" else "Kata hua hissa wapas aaya")
    }

    private fun updateTime() {
        val m = model ?: return
        timeLabel.text = "${fmt(timeline.playhead)} / ${fmt(m.duration)}"
    }

    private fun fmt(ms: Long) = "%d:%04.1f".format(java.util.Locale.US, ms / 60000, (ms % 60000) / 1000.0)

    // ------------------------------------------------------------------ tools: clips
    private fun split() {
        val m = model ?: return toast("Pehle Auto Edit")
        val src = m.map.toSrc(timeline.playhead)
        changeEd { e -> e.copy(splits = (e.splits + src).distinct().sorted()) }
        toast("Split ✂️ — ab tukda chuno aur Delete/Volume karo")
    }

    private fun deleteClip(i: Int) {
        val m = model ?: return; val c = m.clips.getOrNull(i) ?: return
        if (m.clips.size <= 1) return toast("Akela clip delete nahi hota")
        change { o -> o.copy(forceCut = o.forceCut + c.src, forceKeep = o.forceKeep.filterNot { it.s < c.src.e && it.e > c.src.s }) }
        sel = null; timeline.selected = null; toast("Clip hata diya (Undo ↶ se wapas)")
    }

    private fun restoreAround(i: Int) {
        val m = model ?: return; val c = m.clips.getOrNull(i) ?: return
        val prevEnd = m.clips.getOrNull(i - 1)?.src?.e ?: 0L
        val nextStart = m.clips.getOrNull(i + 1)?.src?.s ?: (job?.durationMs ?: c.src.e)
        val opts = ArrayList<Pair<String, Span>>()
        if (c.src.s - prevEnd > 150) opts.add("Pehle ka kata hua (${fmt(c.src.s - prevEnd)})" to Span(prevEnd, c.src.s))
        if (nextStart - c.src.e > 150) opts.add("Baad ka kata hua (${fmt(nextStart - c.src.e)})" to Span(c.src.e, nextStart))
        if (opts.isEmpty()) return toast("Is clip ke aas-paas kuch kata nahi")
        AlertDialog.Builder(this).setTitle("Kata hua wapas laao").setItems(opts.map { it.first }.toTypedArray()) { _, w ->
            val sp = opts[w].second
            change { o -> o.copy(forceKeep = o.forceKeep + sp, forceCut = o.forceCut.filterNot { it.s < sp.e && it.e > sp.s }) }
        }.setNegativeButton("Rehne do", null).show()
    }

    private fun speedMenu() {
        val sp = listOf(0.75f, 1.0f, 1.1f, 1.25f, 1.5f)
        AlertDialog.Builder(this).setTitle("Speed (poori video — tumhara style 1.0x)")
            .setSingleChoiceItems(sp.map { "${it}x" + if (it == 1.0f) "  ⭐" else "" }.toTypedArray(), sp.indexOfFirst { abs(it - opt().speed) < 0.01f }) { d, w -> d.dismiss(); change { o -> o.copy(speed = sp[w]) } }
            .setNegativeButton("Rehne do", null).show()
    }

    private fun volumeMenu(i: Int) {
        val m = model ?: return; val c = m.clips.getOrNull(i) ?: return
        val lv = listOf(-60f to "Mute 🔇", -6f to "-6 dB", -3f to "-3 dB", 0f to "Normal", 3f to "+3 dB", 6f to "+6 dB")
        AlertDialog.Builder(this).setTitle("Is clip ki awaaz").setItems(lv.map { it.second }.toTypedArray()) { _, w ->
            changeEd { e -> e.copy(clipGain = e.clipGain.filterNot { it.first == c.src } + (c.src to lv[w].first)) }
        }.setNegativeButton("Rehne do", null).show()
    }

    // ------------------------------------------------------------------ tools: captions
    private fun editCaption(i: Int) {
        val m = model ?: return; val p = m.edl.pages.getOrNull(i) ?: return
        val f = UiKit.field(this, "Caption", p.words.joinToString(" ") { it.text })
        AlertDialog.Builder(this).setTitle("Caption badlo (har word timing ke saath)").setView(wrap(f)).setPositiveButton("Save") { _, _ ->
            val t = f.text.toString().trim(); if (t.isEmpty()) return@setPositiveButton
            val k = Studio.pageKey(m.map, p)
            changeEd { e -> e.copy(capText = e.capText + (k to t)) }
        }.setNegativeButton("Rehne do", null).show()
    }

    private fun hideCaption(i: Int) {
        val m = model ?: return; val p = m.edl.pages.getOrNull(i) ?: return
        changeEd { e -> e.copy(capHidden = e.capHidden + Studio.pageKey(m.map, p)) }; sel = null
    }

    private fun captionStyle() {
        val styles = CapStyle.values().toList()
        AlertDialog.Builder(this).setTitle("Caption style preset").setSingleChoiceItems(styles.map { it.label }.toTypedArray(), styles.indexOf(opt().capStyle)) { d, w ->
            d.dismiss(); change { o -> o.copy(capStyle = styles[w], captions = true) }
        }.setNeutralButton(if (opt().captions) "Captions OFF" else "Captions ON") { _, _ -> change { o -> o.copy(captions = !o.captions) } }
            .setNegativeButton("Rehne do", null).show()
    }

    private fun captionPos() {
        val sb = SeekBar(this).apply { max = 30; progress = ((opt().capY - 0.60f) * 100).toInt().coerceIn(0, 30) }
        val lab = UiKit.text(this, "", 14f, UiKit.TEXT, bold = true)
        fun upd() { lab.text = "Height: ${60 + sb.progress}% (chest ~72-74%, face aur top kabhi nahi)" }
        upd()
        sb.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar?, p: Int, u: Boolean) { upd(); edl?.let { e -> preview.setEdl(e.copy(layout = e.layout.copy(capY = 0.60f + p / 100f))) } }
            override fun onStartTrackingTouch(s: SeekBar?) {}
            override fun onStopTrackingTouch(s: SeekBar?) {}
        })
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(20), dp(10), dp(20), 0); addView(lab); addView(sb) }
        AlertDialog.Builder(this).setTitle("Caption position").setView(box)
            .setPositiveButton("Save") { _, _ -> change { o -> o.copy(capY = 0.60f + sb.progress / 100f) } }
            .setNegativeButton("Rehne do") { _, _ -> edl?.let { preview.setEdl(it) } }.show()
    }

    private fun captionColour() = paletteDialog("Highlight colour (logo palette)") { c -> change { o -> o.copy(accent = c) } }

    private fun captionCase() {
        val cs = listOf("upper" to "BADE AKSHAR", "sentence" to "Normal sentence", "lower" to "chhote akshar")
        AlertDialog.Builder(this).setTitle("Case").setItems(cs.map { it.second }.toTypedArray()) { _, w -> change { o -> o.copy(capCase = cs[w].first) } }
            .setNeutralButton("Words/line") { _, _ ->
                val n = listOf(2, 3, 4, 5)
                AlertDialog.Builder(this).setTitle("Ek baar mein kitne words").setItems(n.map { "$it words" }.toTypedArray()) { _, w -> change { o -> o.copy(capWords = n[w]) } }.show()
            }.show()
    }

    private fun paletteDialog(title: String, pick: (Int) -> Unit) {
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(dp(16), dp(14), dp(16), dp(6)); gravity = Gravity.CENTER }
        lateinit var dlg: AlertDialog
        for (c in Studio.PALETTE) row.addView(View(this).apply { background = UiKit.bg(context, c, 22, Color.WHITE, 2f); setOnClickListener { pick(c); dlg.dismiss() } }, LinearLayout.LayoutParams(dp(42), dp(42)).apply { rightMargin = dp(8) })
        dlg = AlertDialog.Builder(this).setTitle(title).setView(row).setNegativeButton("Rehne do", null).create()
        dlg.show()
    }

    private fun wrap(v: View) = FrameLayout(this).apply { setPadding(dp(18), dp(8), dp(18), 0); addView(v) }

    // ------------------------------------------------------------------ tools: layers
    private fun addText() {
        val m = model ?: return toast("Pehle Auto Edit")
        val f = UiKit.field(this, "Jaise: 2 FREE APPS 📱", "")
        AlertDialog.Builder(this).setTitle("Text layer (playhead pe, 2 sec)").setView(wrap(f)).setPositiveButton("Add") { _, _ ->
            val t = f.text.toString().trim(); if (t.isEmpty()) return@setPositiveButton
            changeEd { e -> e.copy(layers = e.layers + TextLayer(e.nextId(), t.uppercase(), m.map.toSrc(timeline.playhead), 2000, 0.5f, 0.2f, 0.09f, ProOptions.YELLOW)) }
            toast("Preview pe kheench ke jagah badlo")
        }.setNegativeButton("Rehne do", null).show()
    }

    private fun addSticker() {
        val m = model ?: return toast("Pehle Auto Edit")
        AlertDialog.Builder(this).setTitle("Sticker (playhead pe)").setItems(EMOJI.toTypedArray()) { _, w ->
            changeEd { e -> e.copy(layers = e.layers + TextLayer(e.nextId(), EMOJI[w], m.map.toSrc(timeline.playhead), 1600, 0.78f, 0.22f, 0.16f, 0, emoji = true)) }
        }.setNegativeButton("Rehne do", null).show()
    }

    private fun layerOf(key: String): TextLayer? { val id = key.removePrefix("layer:").toIntOrNull() ?: return null; return StudioEdits.decode(opt().studio).layers.firstOrNull { it.id == id } }
    private fun updateLayer(key: String, f: (TextLayer) -> TextLayer?) {
        val id = key.removePrefix("layer:").toIntOrNull() ?: return
        changeEd { e -> e.copy(layers = e.layers.mapNotNull { if (it.id == id) f(it) else it }) }
    }
    private fun editLayer(key: String) {
        val l = layerOf(key) ?: return
        if (l.emoji) return addStickerReplace(key)
        val f = UiKit.field(this, "Text", l.text)
        AlertDialog.Builder(this).setTitle("Badlo").setView(wrap(f)).setPositiveButton("Save") { _, _ -> val t = f.text.toString().trim(); if (t.isNotEmpty()) updateLayer(key) { it.copy(text = t) } }
            .setNegativeButton("Rehne do", null).show()
    }
    private fun addStickerReplace(key: String) {
        AlertDialog.Builder(this).setTitle("Sticker badlo").setItems(EMOJI.toTypedArray()) { _, w -> updateLayer(key) { it.copy(text = EMOJI[w]) } }.show()
    }
    private fun dupLayer(key: String) {
        val l = layerOf(key) ?: return
        changeEd { e -> e.copy(layers = e.layers + l.copy(id = e.nextId(), srcT = l.srcT + l.dur, y = (l.y + 0.06f).coerceAtMost(0.6f))) }
    }
    private fun deleteLayer(key: String) { updateLayer(key) { null }; sel = null }
    private fun layerDuration(key: String) {
        val ds = listOf(1000L, 1500L, 2000L, 3000L, 4000L)
        AlertDialog.Builder(this).setTitle("Kitni der dikhe").setItems(ds.map { "${it / 1000f}s" }.toTypedArray()) { _, w -> updateLayer(key) { it.copy(dur = ds[w]) } }.show()
    }
    private fun layerColour(key: String) = paletteDialog("Text colour") { c -> updateLayer(key) { it.copy(color = c) } }
    private fun editHook() {
        val f = UiKit.field(this, "Jaise: PHONE SE PYTHON?!", opt().hookText ?: edl?.hook?.text ?: "")
        AlertDialog.Builder(this).setTitle("Hook (pehle 2 sec, chest pe)").setView(wrap(f)).setPositiveButton("Save") { _, _ ->
            change { o -> o.copy(hook = true, hookText = f.text.toString().trim().ifBlank { null }) }
        }.setNegativeButton("Rehne do", null).show()
    }

    /** Preview drag of a text/emoji layer or a sticker -> stored position. */
    fun onLayerDragged(key: String, x: Float, y: Float) {
        val cx = x.coerceIn(0.08f, 0.92f); val cy = y.coerceIn(V146AE.TOP_MIN, 0.92f)   // v1.48: never in the top 15 % (his rule)
        when {
            key.startsWith("layer:") -> updateLayer(key) { it.copy(x = cx, y = cy.coerceAtMost(0.62f)) }
            key.startsWith("sticker:") -> {
                // never on his face: a drop on the face goes beside the shoulders
                val sz = edl?.stickers?.firstOrNull { s -> edl?.let { Studio.stickerKey(it.map, s) } == key }?.size ?: V146AE.STICKER
                val p = V148Project.stickerSpot(edl?.face, x, y, sz)
                if (p != V148Project.stickerSpot(null, x, y, sz)) toast("Face pe nahi — side mein rakh diya")
                changeEd { e -> e.copy(moved = e.moved + (key to p)) }
            }
            else -> changeEd { e -> e.copy(moved = e.moved + (key to (cx to cy))) }
        }
    }

    // ------------------------------------------------------------------ tools: audio / look / export
    private fun musicMenu() {
        val labels = MUSIC.map { it.second } + listOf("📁 Phone se gaana chuno…", "🚫 Music off")
        AlertDialog.Builder(this).setTitle("Background music (free licence)").setItems(labels.toTypedArray()) { _, w ->
            when {
                w < MUSIC.size -> change { o -> o.copy(music = MUSIC[w].first) }
                w == MUSIC.size -> startActivityForResult(Intent(Intent.ACTION_GET_CONTENT).setType("audio/*").addCategory(Intent.CATEGORY_OPENABLE), REQ_MUSIC)
                else -> change { o -> o.copy(music = null) }
            }
        }.setNeutralButton("Level / Ducking") { _, _ -> musicLevel() }.show()
    }

    private fun musicLevel() {
        val sb = SeekBar(this).apply { max = 20; progress = (opt().musicLevel * 10).toInt().coerceIn(0, 20) }
        val ed = StudioEdits.decode(opt().studio)
        val sw = android.widget.Switch(this).apply { text = "Ducking (awaaz ke time music neeche)"; isChecked = ed.duck; setTextColor(UiKit.TEXT) }
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(20), dp(10), dp(20), 0); addView(UiKit.text(context, "Music vol", 14f, UiKit.TEXT, bold = true)); addView(sb); addView(sw) }
        AlertDialog.Builder(this).setTitle("Music").setView(box).setPositiveButton("Save") { _, _ ->
            change { o -> o.copy(musicLevel = sb.progress / 10f, studio = StudioEdits.decode(o.studio).copy(duck = sw.isChecked).encode()) }
        }.setNegativeButton("Rehne do", null).show()
    }

    private fun addSfx() {
        val m = model ?: return toast("Pehle Auto Edit")
        AlertDialog.Builder(this).setTitle("Sound effect (playhead pe)").setItems(Sfx.NAMES.toTypedArray()) { _, w ->
            changeEd { e -> e.copy(addSfx = e.addSfx + (m.map.toSrc(timeline.playhead) to Sfx.NAMES[w])) }
        }.setNeutralButton("Density") { _, _ -> sfxDensity() }.show()
    }

    private fun sfxDensity() {
        val d = listOf(0f to "Off", 0.6f to "Halka", 1f to "Normal ⭐", 1.5f to "Zyada")
        AlertDialog.Builder(this).setTitle("SFX kitne").setItems(d.map { it.second }.toTypedArray()) { _, w -> change { o -> o.copy(sfx = d[w].first > 0f, sfxDensity = max(0.1f, d[w].first)) } }.show()
    }

    private fun gradeMenu() {
        val g = Grades.ALL.entries.toList()
        AlertDialog.Builder(this).setTitle("Filter / colour grade").setSingleChoiceItems(g.map { it.value }.toTypedArray(), g.indexOfFirst { it.key == opt().grade }) { d, w -> d.dismiss(); change { o -> o.copy(grade = g[w].key) } }
            .setNegativeButton("Rehne do", null).show()
    }

    private fun styleMenu() {
        val names = listOf("Focused Trader ⭐ (default)", "Classic PRO", "Minimal", "🎯 Reference video jaisa…") + StylePresets.names(Prefs.stylePresets).map { "💾 $it" }
        AlertDialog.Builder(this).setTitle("Style preset").setItems(names.toTypedArray()) { _, w ->
            val d = ProOptions()
            when (w) {
                0 -> change { o -> FocusedTrader.options(o).copy(hookText = o.hookText, studio = o.studio, forceKeep = o.forceKeep, forceCut = o.forceCut) }
                1 -> change { o -> o.copy(scenes = null, capStyle = d.capStyle, capWords = d.capWords, capCase = d.capCase, capY = d.capY, accent = d.accent, hook = true, zoom = d.zoom, shake = true,
                    stickers = true, transition = d.transition, brollMode = "full", brollMax = d.brollMax, grade = d.grade, musicLevel = 1f, styleName = null) }
                2 -> change { o -> o.copy(scenes = null, capStyle = CapStyle.MINIMAL, capWords = 4, capCase = "sentence", hook = true, zoom = 0.5f, shake = false, stickers = false, cards = false,
                    broll = false, transition = "none", sfxDensity = 0.5f, grade = "clean", musicLevel = 0.8f, styleName = "Minimal") }
                3 -> { startActivity(Intent(this, AutoEditActivity::class.java).putExtra(AutoEditActivity.EXTRA_REF, true)); finish() }
                else -> {
                    val n = StylePresets.names(Prefs.stylePresets)[w - 4]
                    StylePresets.get(Prefs.stylePresets, n)?.let { p -> change { o -> StyleMapper.apply(p, o).copy(studio = o.studio, forceKeep = o.forceKeep, forceCut = o.forceCut, hookText = o.hookText) } }
                }
            }
        }.show()
    }

    private fun exportSettings() {
        val hs = listOf(0 to "Auto (video jaisa)", 720 to "720p (fast, safe)", 1080 to "1080p (HD, dheema — fail ho toh khud 720p)")
        val fps = listOf(30 to "FPS: original (30) — 24/60 fps convert M06 pe export tod deta tha, isliye band")
        val ed = StudioEdits.decode(opt().studio)
        val o = opt()
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(18), dp(6), dp(18), 0) }
        fun sw(label: String, v: Boolean) = android.widget.Switch(this).apply { text = label; isChecked = v; setTextColor(UiKit.TEXT); minHeight = dp(44) }.also { box.addView(it) }
        box.addView(UiKit.text(this, "Aspect: 9:16 (Shorts/Reels)", 14f, UiKit.DIM))
        val res = android.widget.Spinner(this).apply { adapter = android.widget.ArrayAdapter(context, android.R.layout.simple_spinner_dropdown_item, hs.map { it.second }); setSelection(hs.indexOfFirst { it.first == Prefs.exportHeight }.coerceAtLeast(0)) }
        val fr = android.widget.Spinner(this).apply { adapter = android.widget.ArrayAdapter(context, android.R.layout.simple_spinner_dropdown_item, fps.map { it.second }); setSelection(fps.indexOfFirst { it.first == Prefs.exportFps }.coerceAtLeast(0)) }
        box.addView(res); box.addView(fr)
        val sVoice = sw("Studio voice (denoise, EQ, de-ess, -14 LUFS)", Prefs.studioAudio)
        val sHook = sw("Hook title (pehle 2 sec)", o.hook)
        val sEnd = sw("Subscribe end card", ed.endCard && (!CreatorReel.isOn(o) || ed.endCardPicked))
        val sBeat = sw("Har 2-4 sec beat (auto punch-in)", ed.beatFill)
        val sThumb = sw("Thumbnail last 0.5 sec", o.thumbnail)
        AlertDialog.Builder(this).setTitle("Export settings").setView(android.widget.ScrollView(this).apply { addView(box) }).setPositiveButton("Save") { _, _ ->
            Prefs.exportHeight = hs[res.selectedItemPosition.coerceAtLeast(0)].first; Prefs.exportFps = fps[fr.selectedItemPosition.coerceAtLeast(0)].first; Prefs.studioAudio = sVoice.isChecked
            change { x -> x.copy(hook = sHook.isChecked, thumbnail = sThumb.isChecked, studio = StudioEdits.decode(x.studio).copy(endCard = sEnd.isChecked, endCardPicked = sEnd.isChecked, beatFill = sBeat.isChecked).encode()) }
        }.setNegativeButton("Rehne do", null).show()
    }

    private fun channelMenu() {
        val ch = listOf("@phonetocode (face channel)" to ("@phonetocode" to "asset:phonetocode"), "@phone2codee (Phone 2 Code)" to ("@phone2codee" to "asset:phone2codee"))
        AlertDialog.Builder(this).setTitle("Subscribe card ka channel").setItems((ch.map { it.first } + "🖼 Apni photo chuno…" + "✏️ Handle likho…").toTypedArray()) { _, w ->
            when {
                w < ch.size -> { Prefs.channelHandle = ch[w].second.first; Prefs.channelAvatar = ch[w].second.second; preview.reloadAvatar(); rebuild() }
                w == ch.size -> startActivityForResult(Intent(Intent.ACTION_GET_CONTENT).setType("image/*").addCategory(Intent.CATEGORY_OPENABLE), REQ_AVATAR)
                else -> {
                    val f = UiKit.field(this, "@handle", Prefs.channelHandle)
                    AlertDialog.Builder(this).setTitle("Channel handle").setView(wrap(f)).setPositiveButton("Save") { _, _ -> Prefs.channelHandle = f.text.toString().trim().let { if (it.startsWith("@")) it else "@$it" }; rebuild() }.show()
                }
            }
        }.show()
    }

    @Deprecated("startActivityForResult")
    override fun onActivityResult(req: Int, res: Int, data: Intent?) {
        super.onActivityResult(req, res, data)
        val u = data?.data ?: return
        if (res != RESULT_OK) return
        when (req) {
            REQ_VIDEO -> io.execute {
                try {
                    val f = File(File(filesDir, "autoedit").apply { mkdirs() }, "studio_import_${System.currentTimeMillis()}.mp4")
                    contentResolver.openInputStream(u)?.use { ins -> f.outputStream().use { ins.copyTo(it) } }
                    main.post { if (f.length() > 0) { startActivity(StudioLoad.intent(this, null, f).putExtra(V148Project.EXTRA_AUTO, true)); finish() } else toast("Video copy nahi hui") }
                } catch (e: Exception) { main.post { toast("Video nahi khuli: ${e.javaClass.simpleName}") } }
            }
            REQ_MUSIC -> { try { contentResolver.takePersistableUriPermission(u, Intent.FLAG_GRANT_READ_URI_PERMISSION) } catch (_: Exception) {}; change { o -> o.copy(music = u.toString()) } }
            REQ_AVATAR -> io.execute {
                try {
                    val f = File(filesDir, "channel_avatar.jpg")
                    contentResolver.openInputStream(u)?.use { ins -> f.outputStream().use { ins.copyTo(it) } }
                    main.post { Prefs.channelAvatar = f.absolutePath; preview.reloadAvatar(); rebuild(); toast("Channel photo set ✅") }
                } catch (_: Exception) { main.post { toast("Photo nahi khuli") } }
            }
        }
    }

    // ------------------------------------------------------------------ auto edit + export
    private fun autoEdit() {
        val j = job ?: run { startActivity(Intent(this, AutoEditActivity::class.java).putExtra(AutoEditActivity.EXTRA_PICK, true)); finish(); return }
        if (EditRunner.busy) return toast("Friday abhi kaam kar rahi hai…")
        hint.text = "⚡ Friday sun rahi hai: pauses, retakes, captions, hook, B-roll, music…"
        val ok = EditRunner.planOnly(this, j) { e, err ->
            if (e == null) { hint.text = "Auto Edit nahi hua: ${err ?: "?"}"; return@planOnly }
            job = AutoEditJob.last(this) ?: j
            loadSession(true)
            toast("Timeline taiyaar ✅ Ab kuch bhi badlo, phir Export")
        }
        if (!ok) toast("Ek edit already chal raha hai")
    }

    /** v1.61.2: the button says when this project already IS the cartoon (then 📤 Export just renders it again). */
    private fun refreshCartoonBtn() {
        val b = cartoonBtn ?: return
        val on = job?.pro?.let { CartoonShort.isOn(it) } == true
        b.text = if (on) "🎨 Cartoon project ✓" else CartoonShort.STUDIO_BUTTON
        b.alpha = if (on) 0.6f else 1f
    }

    /**
     * v1.61.2 "🎨 Cartoon mein badlo": one tap → a COPY of his current project goes through the existing Cartoon Short engine
     * (CartoonShort.fork: same cuts pinned, same captions + fixes, his voice + music choice) and the normal FRIDAY export
     * (EditRunner, same progress panel). It saves as a NEW FRIDAY_<time>.mp4 + new project; his original video and its project
     * stay as they are. When it is done the Studio opens the cartoon project with the usual result card (share / InShot / …).
     */
    fun cartoonNow() {
        val j = job ?: return toast("Pehle 📂 video chuno")
        if (CartoonShort.isOn(j.pro)) return toast("Ye video already cartoon hai ✅ — badlo, phir 📤 Export")
        if (session == null || edl == null) return toast("Pehle ⚡ Auto dabao (cuts + captions), phir 🎨 Cartoon mein badlo")
        if (EditRunner.busy) return toast("Friday abhi kaam kar rahi hai…")
        preview.pause()
        save(j)                                              // his own project keeps his latest edits, untouched by the cartoon
        val c = CartoonShort.fork(j, edl?.keep)
        if (!EditRunner.start(this, c, analyze = false)) return toast("Ek edit already chal raha hai")
        Assistant.addLog("SYS", "Edit Studio: 🎨 Cartoon mein badlo — nayi cartoon video ban rahi hai (original same rahega)")
        EditRunner.listener = exportListener
        window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        showProgress()
    }

    /** v1.61.2: a finished cartoon copy becomes the open project (its own new project file); his original is not re-saved. */
    private fun adoptCartoon(done: AutoEditJob): Boolean {
        val cur = job
        if (!CartoonShort.isOn(done.pro) || (cur != null && CartoonShort.isOn(cur.pro))) return false
        job = done
        projectFile = done.outputFile?.let { out -> VideoProjects.list(this).firstOrNull { it.privateFile?.absolutePath == out }?.project }
            ?: StudioLoad.latestProject(this)
        undo.clear(); redo.clear(); refreshUndo()
        refreshCartoonBtn()
        loadSession(false)
        return true
    }

    private fun exportNow() {
        val j = job ?: return toast("Pehle video chuno")
        if (session == null) return toast("Pehle ⚡ Auto Edit dabao")
        preview.pause()
        j.save(this)
        if (!EditRunner.start(this, j, analyze = false)) return toast("Ek edit already chal raha hai")
        EditRunner.listener = exportListener
        window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        showProgress()
    }

    private val exportListener = object : EditRunner.Listener {
        override fun onStatus(p: Float, msg: String) { setProgress(p, msg) }
        override fun onDone(job: AutoEditJob, cutSec: Long) {
            window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            progressPanel?.let { root.removeView(it) }; progressPanel = null
            val cartoon = adoptCartoon(job)
            showResult(job, if (cartoon) "🎨 Cartoon video ready — original bhi safe hai" else EditRunner.resultLine)   // v1.48: stay in the Studio — result card (share / aur edit / Meri Videos)
        }
        override fun onError(msg: String) {
            window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            progressPanel?.let { root.removeView(it) }; progressPanel = null
            AlertDialog.Builder(this@StudioActivity).setTitle("Export nahi hua").setMessage(msg)
                .setPositiveButton("📋 Report copy") { _, _ -> (getSystemService(CLIPBOARD_SERVICE) as android.content.ClipboardManager).setPrimaryClip(android.content.ClipData.newPlainText("report", EditRunner.lastExportReport(this@StudioActivity))) }
                .setNegativeButton("Theek hai", null).show()
        }
    }

    private fun showProgress() {
        if (progressPanel != null) return
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL; setBackgroundColor(0xF0041419.toInt()); setPadding(dp(26), dp(60), dp(26), dp(30)); isClickable = true
        }
        val toon = EditRunner.job?.pro?.let { CartoonShort.isOn(it) } == true && job?.pro?.let { CartoonShort.isOn(it) } != true
        panel.addView(UiKit.text(this, if (toon) "Friday cartoon bana rahi hai 🎨" else "Friday video bana rahi hai 🎬", 22f, UiKit.TEXT, black = true))
        val pb = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply { max = 1000; progressTintList = android.content.res.ColorStateList.valueOf(UiKit.ACCENT) }
        panel.addView(pb, LinearLayout.LayoutParams(-1, dp(14)).apply { topMargin = dp(22); bottomMargin = dp(10) })
        val msg = UiKit.text(this, EditRunner.status, 14f, UiKit.DIM)
        panel.addView(msg)
        val rows = STAGES.mapIndexed { i, s -> UiKit.text(this, "○  ${i + 1}. $s", 17f, UiKit.DIM, bold = true).apply { setPadding(0, dp(12), 0, 0) } }
        rows.forEach { panel.addView(it, LinearLayout.LayoutParams(-1, -2)) }
        panel.addView(UiKit.helper(this, "Screen band karo ya app chhodo — edit chalta rahega (notification mein %). Har stage fail ho toh Friday halka version banati hai aur report mein wajah likhti hai.").apply { setPadding(0, dp(22), 0, dp(16)) })
        panel.addView(pill("Cancel", UiKit.SURFACE2) { EditRunner.cancel(this); root.removeView(panel); progressPanel = null })
        root.addView(panel, FrameLayout.LayoutParams(-1, -1))
        progressPanel = panel; progressBar = pb; progressMsg = msg; stageViews = rows
        setProgress(EditRunner.progress, EditRunner.status)
    }

    fun setProgress(p: Float, msg: String) {
        progressBar?.progress = (p * 1000).toInt(); progressMsg?.text = msg
        val cur = stageOf(p)
        stageViews.forEachIndexed { i, v ->
            v.text = (if (i < cur) "✓  " else if (i == cur) "●  " else "○  ") + "${i + 1}. ${STAGES[i]}" + if (i == cur) "  ${(p * 100).toInt()}%" else ""
            v.setTextColor(if (i < cur) UiKit.OK else if (i == cur) UiKit.ACCENT else UiKit.DIM)
        }
    }

    /** v1.48 export result card over the Studio: watch, share, keep editing (the project stays open and saved). */
    fun showResult(j: AutoEditJob?, line: String) {
        resultPanel?.let { root.removeView(it) }
        val panel = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL; setBackgroundColor(0xF2041419.toInt()); setPadding(dp(24), dp(70), dp(24), dp(30)); isClickable = true }
        panel.addView(UiKit.text(this, "✅", 54f).apply { gravity = Gravity.CENTER })
        panel.addView(UiKit.text(this, "Video ready!", 28f, UiKit.TEXT, black = true).apply { gravity = Gravity.CENTER })
        panel.addView(UiKit.text(this, line.ifBlank { "1080p export" }, 15f, UiKit.OK, bold = true).apply { gravity = Gravity.CENTER; setPadding(0, dp(8), 0, dp(4)) })
        panel.addView(UiKit.helper(this, "Gallery mein save. Project bhi saved hai — kabhi bhi wapas aake badlo.").apply { gravity = Gravity.CENTER; setPadding(0, 0, 0, dp(22)) })
        val out = j?.outputFile?.let { File(it) }
        panel.addView(UiKit.primary(this, "📤  Share karo") { share(j) }, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) })
        // v1.48 merge: same InShot hand-off as the auto-edit result screen (full edit + the cuts-only clean copy when it was made)
        val full = (j?.let { V148AutoEdit.Out(it.output, it.outputFile, 0) }?.takeIf { it.exists() }) ?: V148AutoEdit.last(this, false)
        panel.addView(UiKit.secondary(this, "🎬  InShot mein kholo") { V148AutoEdit.openFrom(this, full) }, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) })
        V148AutoEdit.last(this, true)?.takeIf { it.exists() }?.let { c -> panel.addView(UiKit.secondary(this, "🧼  Clean copy InShot mein") { V148AutoEdit.openFrom(this, c) }, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) }) }
        panel.addView(UiKit.secondary(this, "▶  Video dekho") { if (out != null && out.isFile) startActivity(Intent(this, AutoEditActivity::class.java)) else toast("Video Meri Videos mein hai") }, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) })
        panel.addView(UiKit.secondary(this, "✏️  Aur edit karo") { root.removeView(panel); resultPanel = null }, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) })
        panel.addView(UiKit.secondary(this, "🎬  Meri Videos") { startActivity(Intent(this, PowerActivity::class.java).putExtra(PowerActivity.EXTRA_SCREEN, PowerActivity.S_VIDEOS)) }, LinearLayout.LayoutParams(-1, -2))
        root.addView(panel, FrameLayout.LayoutParams(-1, -1))
        resultPanel = panel
    }

    private fun share(j: AutoEditJob?) {
        val uri = j?.output?.let { Uri.parse(it) } ?: j?.outputFile?.takeIf { File(it).isFile }?.let { PowerPack.fileUri(File(it)) }
            ?: return toast("Video Meri Videos mein hai — wahan se share karo")
        try { startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("video/mp4").putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), "Share video")) } catch (_: Throwable) { toast("Share nahi khula") }
    }

    // ------------------------------------------------------------------ playback
    private fun togglePlay() {
        if (model == null) return toast("Pehle Auto Edit")
        if (preview.playing) { preview.pause(); playBtn.text = "▶" } else { preview.play(timeline.playhead); playBtn.text = "⏸" }
    }

    fun onPlayTick(t: Long, ended: Boolean) {
        timeline.setPlayhead(t); updateTime()
        if (ended) playBtn.text = "▶"
    }

    // ------------------------------------------------------------------ filmstrip thumbnails (source time, 1 per 0.5 s, 96 px)
    private fun thumb(src: Long): Bitmap? {
        val k = (src / 500) * 500
        thumbCache[k]?.let { return it }
        val r = retriever ?: return null
        if (thumbPending.add(k)) thumbIo.execute {
            val b = try { if (Build.VERSION.SDK_INT >= 27) r.getScaledFrameAtTime(k * 1000, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, 54, 96) else r.getFrameAtTime(k * 1000)?.let { Bitmap.createScaledBitmap(it, 54, 96, true) } } catch (_: Throwable) { null }
            main.post { if (b != null) { thumbCache[k] = b; timeline.invalidate() } }
        }
        return null
    }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()

    // ------------------------------------------------------------------ test / demo hook (Robolectric screenshots)
    fun demo(e: ProEdl, still: Bitmap?, db: FloatArray?, thumbs: (Long) -> Bitmap?, selLane: TSel?, at: Long) {
        loadBtn?.let { root.removeView(it) }; loadBtn = null; hint.setTextColor(UiKit.DIM)
        hint.text = hintFor(e)
        timeline.thumbs = thumbs
        edl = e; val m = TimelineModel(e, emptyList(), db); model = m
        timeline.model = m; timeline.measure(View.MeasureSpec.makeMeasureSpec(resources.displayMetrics.widthPixels, View.MeasureSpec.EXACTLY), 0)
        timeline.layout(0, 0, resources.displayMetrics.widthPixels, timeline.measuredHeight)
        timeline.fitAll(); timeline.zoom(2.2f); timeline.setPlayhead(at)
        preview.demoStill = still; preview.setEdl(e); preview.seekEdit(at, scrub = true)
        sel = selLane; timeline.selected = selLane; refreshTools(); updateTime()
    }

    fun demoProgress(p: Float, msg: String) { showProgress(); setProgress(p, msg) }
    /** v1.48 screenshots: open a bottom-bar category sheet / mark the project saved. */
    fun demoSheet(c: String, saved: Boolean = true) { cat = c; sel = null; timeline.selected = null; refreshTools(); if (saved) { savedAt = System.currentTimeMillis(); savedChip.text = V148Project.savedLine(savedAt) } }
    fun demoBefore(b: Boolean) { preview.before = b; refreshTools() }
    val demoSheetTitle: String get() = sheetTitle.text.toString()
    val demoChips: List<String> get() = (0 until tools.childCount).map { tools.getChildAt(it).contentDescription?.toString() ?: "" }

    // ================================================================== preview
    inner class PreviewView(ctx: android.content.Context) : FrameLayout(ctx), TextureView.SurfaceTextureListener {
        private val tex = TextureView(ctx)
        private val over = OverlayView(ctx)
        private var mp: MediaPlayer? = null
        private var surface: Surface? = null
        private var path: String? = null
        private var e: ProEdl? = null
        private var painter: ProPainter? = null
        private var cam: Camera? = null
        var playing = false; private set
        var t = 0L; private set
        var demoStill: Bitmap? = null
        private var still: Bitmap? = null
        private var stillFor = -1L
        private var chAvatar: Bitmap? = null
        private val fonts by lazy { ProEngine.fonts(context) }
        private val box = RectF()

        init {
            setBackgroundColor(Color.BLACK)
            addView(tex, LayoutParams(-1, -1)); addView(over, LayoutParams(-1, -1))
            tex.surfaceTextureListener = this
            chAvatar = ProEngine.channelAvatar(ctx)
        }

        override fun onLayout(changed: Boolean, l: Int, t0: Int, r: Int, b: Int) {
            // 9:16 box centred
            val w = r - l; val h = b - t0
            var bw = w; var bh = (w * 16f / 9f).toInt()
            if (bh > h) { bh = h; bw = (h * 9f / 16f).toInt() }
            val x = (w - bw) / 2; val y = (h - bh) / 2
            box.set(x.toFloat(), y.toFloat(), (x + bw).toFloat(), (y + bh).toFloat())
            tex.layout(x, y, x + bw, y + bh); over.layout(0, 0, w, h)
            applyCam()
        }
        override fun onMeasure(w: Int, h: Int) { super.onMeasure(w, h); for (i in 0 until childCount) getChildAt(i).measure(MeasureSpec.makeMeasureSpec(MeasureSpec.getSize(w), MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(MeasureSpec.getSize(h), MeasureSpec.EXACTLY)) }

        fun refreshOverlay() = over.invalidate()
        fun reloadAvatar() { chAvatar = ProEngine.channelAvatar(context); painter?.channelAvatar = chAvatar; over.invalidate() }

        // v1.48 🎨 preview: the same colour matrix the export uses (V148Enhance.colorMatrix), before/after toggle
        private var look = V148Enhance.Settings()
        private val stillPaint = Paint(Paint.FILTER_BITMAP_FLAG)
        var before = false; set(v) { field = v; applyLook() }
        private fun applyLook() {
            val f = if (look.on && !before) android.graphics.ColorMatrixColorFilter(android.graphics.ColorMatrix(V148Enhance.colorMatrix(look))) else null
            stillPaint.colorFilter = f
            try { tex.setLayerPaint(if (f == null) null else Paint().apply { colorFilter = f }) } catch (_: Throwable) {}
            over.invalidate()
        }
        /** The frame under the playhead (for the Color panel's before/after). */
        fun frame(): Bitmap? = (if (mp != null) try { tex.bitmap } catch (_: Throwable) { null } else null) ?: still ?: demoStill

        fun setEdl(x: ProEdl) {
            val lk = V148Enhance.Settings.decode(x.opt.enhance); if (lk != look) { look = lk; applyLook() }
            e = x; cam = x.camera()
            painter = ProPainter(x, fonts, null, null) { _, _ -> null }.also { it.channelAvatar = chAvatar; if (CartoonShort.isOn(x.opt)) it.presenter = CartoonShort.presenter(context, x.opt); it.shadow = V163Shadow.get(context) }
            over.dirty = true; over.invalidate(); applyCam()
        }

        fun open(p: String) { path = p; if (surface != null) prepare() }
        private fun prepare() {
            val p = path ?: return; val s = surface ?: return
            try {
                mp?.release()
                mp = MediaPlayer().apply { setDataSource(p); setSurface(s); setOnPreparedListener { seekEdit(t, scrub = true) }; setOnCompletionListener { stopPlay(true) }; prepareAsync() }
            } catch (_: Throwable) { mp = null }
        }
        override fun onSurfaceTextureAvailable(st: SurfaceTexture, w: Int, h: Int) { surface = Surface(st); prepare() }
        override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, w: Int, h: Int) { applyCam() }
        override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean { release(); return true }
        override fun onSurfaceTextureUpdated(st: SurfaceTexture) {}

        fun release() { playing = false; try { mp?.release() } catch (_: Throwable) {}; mp = null; surface?.release(); surface = null }

        fun seekEdit(edit: Long, scrub: Boolean) {
            t = edit
            val x = e ?: return
            val src = x.map.toSrc(min(edit, x.mainMs - 1))
            if (scrub && !playing) try { if (Build.VERSION.SDK_INT >= 26) mp?.seekTo(src, MediaPlayer.SEEK_CLOSEST) else mp?.seekTo(src.toInt()) } catch (_: Throwable) {}
            if (mp == null && !playing) loadStill(src)
            applyCam(); over.invalidate()
        }

        private fun loadStill(src: Long) {
            if (demoStill != null) { still = demoStill; return }
            if (abs(src - stillFor) < 200) return
            stillFor = src
            val r = retriever ?: return
            thumbIo.execute { val b = try { r.getFrameAtTime(src * 1000, MediaMetadataRetriever.OPTION_CLOSEST) } catch (_: Throwable) { null }; main.post { still = b; over.invalidate() } }
        }

        fun play(from: Long) {
            val m = mp ?: return
            val x = e ?: return
            t = if (from >= x.mainMs - 100) 0 else from
            try { m.seekTo(x.map.toSrc(t).toInt()); m.start(); playing = true; tick() } catch (_: Throwable) {}
        }
        fun pause() { try { if (playing) mp?.pause() } catch (_: Throwable) {}; playing = false }
        private fun stopPlay(ended: Boolean) { playing = false; onPlayTick(t, ended) }

        private fun tick() {
            if (!playing) return
            val m = mp ?: return; val x = e ?: return
            val src = try { m.currentPosition.toLong() } catch (_: Throwable) { return }
            if (!x.map.isKept(src)) {
                // jump over FRIDAY's cuts
                val next = x.keep.firstOrNull { it.s > src }
                if (next == null) { pause(); stopPlay(true); return }
                try { m.seekTo(next.s.toInt()) } catch (_: Throwable) {}
                t = x.map.toOut(next.s)
            } else t = x.map.toOut(src)
            if (t >= x.mainMs) { pause(); t = x.mainMs; stopPlay(true); return }
            applyCam(); over.invalidate(); onPlayTick(t, false)
            postOnAnimation { tick() }
        }

        private fun applyCam() {
            val c = cam?.at(t) ?: return
            val w = tex.width.toFloat(); val h = tex.height.toFloat(); if (w <= 0f) return
            val m = Matrix(); m.setScale(c.scale, c.scale); m.postTranslate(-c.left * w * c.scale, -c.top * h * c.scale)
            tex.setTransform(m)
        }

        inner class OverlayView(ctx: android.content.Context) : View(ctx) {
            var dirty = true
            private var bmp: Bitmap? = null
            private var lastKey: String? = null
            private val p = Paint(Paint.FILTER_BITMAP_FLAG)
            private var drag: String? = null
            private var dragX = 0f; private var dragY = 0f

            override fun onDraw(c: Canvas) {
                val x = e ?: return
                // still frame (paused, no player) with the same camera transform
                val st = if (mp == null || demoStill != null) still ?: demoStill else null
                if (st != null && !playing) {
                    val cm = cam?.at(t)
                    c.save(); c.clipRect(box)
                    val s = cm?.scale ?: 1f
                    val bw = box.width() * s; val bh = box.height() * s
                    val l = box.left - (cm?.left ?: 0f) * bw; val tp = box.top - (cm?.top ?: 0f) * bh
                    c.drawBitmap(st, null, RectF(l, tp, l + bw, tp + bh), stillPaint); c.restore()
                }
                val pt = painter ?: return
                val b = bmp ?: Bitmap.createBitmap(540, 960, Bitmap.Config.ARGB_8888).also { bmp = it }
                val k = pt.key(t)
                if (dirty || k != lastKey) { val cc = Canvas(b); cc.save(); cc.scale(0.5f, 0.5f); pt.draw(cc, t); cc.restore(); lastKey = k; dirty = false }
                c.drawBitmap(b, null, box, p)
                selectedBox()?.let { sb ->   // v1.48 selection outline
                    val q = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 3 * resources.displayMetrics.density; color = UiKit.ACCENT }
                    val pad = 4 * resources.displayMetrics.density
                    c.drawRoundRect(RectF(box.left + sb.l * box.width() - pad, box.top + sb.t * box.height() - pad, box.left + sb.r * box.width() + pad, box.top + sb.b * box.height() + pad), 14f, 14f, q)
                }
                if (drag != null) { val q = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 4f; color = UiKit.ACCENT }; c.drawCircle(box.left + dragX * box.width(), box.top + dragY * box.height(), 60f, q) }
                // safe zone guide while dragging
                if (drag != null) { val q = Paint().apply { color = 0x33FA963D }; c.drawRect(box.left, box.top + box.height() * 0.66f, box.right, box.bottom, q) }
            }

            override fun onTouchEvent(ev: MotionEvent): Boolean {
                val x = e ?: return false
                val nx = (ev.x - box.left) / box.width(); val ny = (ev.y - box.top) / box.height()
                when (ev.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        drag = null
                        x.layers.filter { t >= it.t && t < it.t + it.dur }.minByOrNull { abs(it.x - nx) + abs(it.y - ny) }?.takeIf { abs(it.x - nx) < 0.25f && abs(it.y - ny) < 0.1f }?.let { drag = if (V148Project.isV2Layer(it)) V148Project.layerKey(x.map, it) else "layer:" + it.id }
                        if (drag == null) x.stickers.filter { t >= it.t && t < it.t + it.dur }.firstOrNull { abs(it.x - nx) < 0.12f && abs(it.y - ny) < 0.08f }?.let { drag = Studio.stickerKey(x.map, it) }
                        if (drag == null) { if (playing) pause() else play(t); return true }
                        dragX = nx; dragY = ny; invalidate(); return true
                    }
                    MotionEvent.ACTION_MOVE -> { if (drag != null) { dragX = nx; dragY = ny; invalidate() }; return true }
                    MotionEvent.ACTION_UP -> { drag?.let { onLayerDragged(it, dragX, dragY) }; drag = null; invalidate(); return true }
                }
                return true
            }
        }
    }
}
