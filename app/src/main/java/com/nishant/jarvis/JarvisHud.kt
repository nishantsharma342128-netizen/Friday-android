package com.nishant.jarvis

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.text.TextUtils
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.LinearLayout
import android.widget.TextView
import java.util.Calendar
import kotlin.math.abs
import kotlin.math.sin

/**
 * v1.34 JARVIS HUD: the floating overlay that replaces the old bottom face/character as the wake overlay (old look: Settings → Overlay → Classic).
 * Expanded = a dark glass panel: arc-reactor orb + persona name + status, live transcript, the reply appearing word by word, 3–4 smart chips.
 * After the reply it shrinks to a small glowing dot on the screen edge (draggable, snaps left/right; tap = listen, long-press = app, fling = hide).
 */
class HudView(ctx: Context) : FrameLayout(ctx) {
    private val d = ctx.resources.displayMetrics.density
    /** set by JarvisHud: lets chip taps through until the finger really drags */
    var interceptor: ((MotionEvent) -> Boolean)? = null
    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean = interceptor?.invoke(ev) ?: false
    private fun dp(v: Float) = (v * d).toInt()

    val orb = ArcReactorView(ctx)
    val dotOrb = ArcReactorView(ctx).apply { small = true }
    val title = TextView(ctx)
    val status = TextView(ctx)
    val you = TextView(ctx)
    val reply = TextView(ctx)
    /** v1.50 chat card: the last few turns of this overlay session (his words + JARVIS), small and dim above the live line. */
    val history = TextView(ctx)
    /** v1.50: a finished image / 3D model shows here instead of opening the app (tap = open it big). */
    val preview = ImageView(ctx)
    var onPreview: (() -> Unit)? = null
    /** v1.50: type to JARVIS right on the overlay (mic button + text box + send). */
    val inputRow = LinearLayout(ctx)
    val input = EditText(ctx)
    val micBtn = TextView(ctx)
    val sendBtn = TextView(ctx)
    var onSend: (String) -> Unit = {}
    var onMic: () -> Unit = {}
    var onInputFocus: (Boolean) -> Unit = {}
    /** v1.50: "⚙️ 3D model bana raha hoon…" while a job runs (null = the normal status). */
    var statusOverride: () -> String? = { null }
    /** v1.50: a job runs (image / 3D / AI): the orb shows "thinking" and the badge "⚙ KAAM", never "SLEEP". */
    var workingSource: () -> Boolean = { OverlaySession.m.working }
    val chipRow = LinearLayout(ctx)
    val panel = LinearLayout(ctx)
    private val glassBg = HudGlass(ctx.resources.displayMetrics.density)
    val badge = TextView(ctx)
    var dotMode = false
        private set
    /** v0.9.0 (Nishant, 4:12 PM): the overlay shows only the ORB, nothing else. The orb row is the only thing left on the card. */
    var orbOnly = true
    private var rowRef: LinearLayout? = null
    private fun enforceOrbOnly() {
        if (!orbOnly) return
        panel.background = null
        panel.setPadding(0, 0, 0, 0)
        panel.gravity = Gravity.CENTER_HORIZONTAL
        val r = rowRef
        r?.gravity = Gravity.CENTER
        for (i in 0 until panel.childCount) { val v = panel.getChildAt(i); v.visibility = if (v === r) VISIBLE else GONE }
        if (r != null) for (i in 0 until r.childCount) { val v = r.getChildAt(i); v.visibility = if (v === orb) VISIBLE else GONE }
    }

    // ---- inputs (replaceable for offscreen renders)
    var stateSource: () -> JState = { Assistant.state }
    var rmsSource: () -> Float = { Assistant.rms }
    var clock: () -> Long = { SystemClock.uptimeMillis() }
    var persona: String = Persona.JARVIS
        private set
    var flashUntil = 0L
    var doneUntil = 0L
    var greetUntil = 0L
    var greeting = ""
    private var replyFull = ""
    private var replyAt = 0L
    private var timeline: List<Pair<Char, Int>> = emptyList()
    private var timelineAt = 0L
    var onChip: (HudCore.Chip) -> Unit = {}
    var mode = HudCore.Mode.SLEEP
        private set

    init {
        clipChildren = false; clipToPadding = false
        panel.orientation = LinearLayout.VERTICAL
        panel.setPadding(dp(14f), dp(10f), dp(14f), dp(14f))
        panel.background = glassBg
        // top row: orb + name/status
        val row = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; clipChildren = false; clipToPadding = false }
        rowRef = row
        panel.clipChildren = false; panel.clipToPadding = false
        row.addView(orb, LinearLayout.LayoutParams(dp(112f), dp(112f)))
        val col = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(10f), 0, 0, 0) }
        title.apply { textSize = 12f; typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD); letterSpacing = 0.18f }
        status.apply { textSize = 15.5f; setTextColor(Color.WHITE); typeface = Typeface.DEFAULT_BOLD; maxLines = 2; ellipsize = TextUtils.TruncateAt.END }
        col.addView(title); col.addView(status)
        row.addView(col, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        // mic badge: "● LIVE" only while the mic really takes a command; otherwise the sleep sign — he can SEE when it listens
        badge.apply { textSize = 11f; typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD); letterSpacing = 0.08f; setPadding(dp(8f), dp(3f), dp(8f), dp(3f)) }
        row.addView(badge, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginStart = dp(6f) })
        panel.addView(row)
        you.apply { textSize = 13.5f; setTextColor(0xFFC8C8C8.toInt()); setTypeface(typeface, Typeface.ITALIC); maxLines = 2; ellipsize = TextUtils.TruncateAt.END; setPadding(dp(4f), dp(8f), dp(4f), 0) }
        reply.apply { textSize = 16.5f; setTextColor(Color.WHITE); maxLines = 6; ellipsize = TextUtils.TruncateAt.END; setLineSpacing(0f, 1.12f); setPadding(dp(4f), dp(6f), dp(4f), 0) }
        history.apply { textSize = 12f; setTextColor(0xFFA0A0A0.toInt()); maxLines = 5; ellipsize = TextUtils.TruncateAt.START; setLineSpacing(0f, 1.08f); setPadding(dp(4f), dp(8f), dp(4f), 0); visibility = GONE }
        panel.addView(history)
        panel.addView(you); panel.addView(reply)
        preview.apply { scaleType = ImageView.ScaleType.CENTER_CROP; visibility = GONE; clipToOutline = true
            background = GradientDrawable().apply { cornerRadius = dp(16f).toFloat(); setColor(0x33000000) }
            setOnClickListener { onPreview?.invoke() }; contentDescription = "overlay preview" }
        panel.addView(preview, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(150f)).apply { topMargin = dp(8f) })
        chipRow.orientation = LinearLayout.HORIZONTAL
        panel.addView(chipRow, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(12f) })
        // v1.50 input row: 🎤 | type here… | ➤
        inputRow.orientation = LinearLayout.HORIZONTAL; inputRow.gravity = Gravity.CENTER_VERTICAL
        fun roundBtn(tv: TextView, label: String, desc: String) = tv.apply { text = label; textSize = 16f; gravity = Gravity.CENTER; setTextColor(Color.WHITE); contentDescription = desc
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(0x55303030); setStroke(dp(1f), 0x99BDBDBD.toInt()) } }
        roundBtn(micBtn, "🎤", "overlay mic"); roundBtn(sendBtn, "➤", "overlay send")
        micBtn.setOnClickListener { onMic() }
        sendBtn.setOnClickListener { submit() }
        input.apply { hint = "Type karo…"; textSize = 14f; setTextColor(Color.WHITE); setHintTextColor(0x99A0A0A0.toInt()); maxLines = 3; imeOptions = EditorInfo.IME_ACTION_SEND
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            setPadding(dp(12f), dp(8f), dp(12f), dp(8f))
            background = GradientDrawable().apply { cornerRadius = dp(18f).toFloat(); setColor(0x33202020); setStroke(dp(1f), 0x55BDBDBD) }
            setOnEditorActionListener { _, id, _ -> if (id == EditorInfo.IME_ACTION_SEND) { submit(); true } else false }
            setOnFocusChangeListener { _, f -> onInputFocus(f) }
            setOnTouchListener { _, ev -> if (ev.actionMasked == MotionEvent.ACTION_UP && !hasFocus()) onInputFocus(true); false }
            contentDescription = "overlay text box" }
        inputRow.addView(micBtn, LinearLayout.LayoutParams(dp(38f), dp(38f)))
        inputRow.addView(input, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(8f); marginEnd = dp(8f) })
        inputRow.addView(sendBtn, LinearLayout.LayoutParams(dp(38f), dp(38f)))
        panel.addView(inputRow, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(10f) })
        addView(panel, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        addView(dotOrb, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        dotOrb.visibility = GONE
        applyPersona(Persona.JARVIS)
        enforceOrbOnly()
    }

    fun setDot(on: Boolean) { dotMode = on; if (on) { dotOrb.mode = HudCore.Mode.SLEEP; orb.mode = HudCore.Mode.SLEEP; flashUntil = 0L; doneUntil = 0L }; panel.visibility = if (on) GONE else VISIBLE; dotOrb.visibility = if (on) VISIBLE else GONE; orb.animate = !on; dotOrb.animate = on; invalidateAll() }
    private fun invalidateAll() { orb.invalidate(); dotOrb.invalidate() }

    fun applyPersona(p: String) {
        persona = p
        val t = HudCore.tint(p)
        orb.tint = t; dotOrb.tint = t
        title.text = t.label; title.setTextColor(t.glow)
        glassBg.rimColor = t.glow
        chipRow.children().forEach { (it.background as? GradientDrawable)?.setStroke(dp(1f), Color.argb(0x99, Color.red(t.glow), Color.green(t.glow), Color.blue(t.glow))) }
    }
    private fun LinearLayout.children() = (0 until childCount).map { getChildAt(it) }

    /** v1.36: when the chips appeared + where the finger went down (chip taps right after the overlay pops up are ignored). */
    var chipsShownAt = 0L
        private set
    private var chipDownAt = -1L
    fun setChips(list: List<HudCore.Chip>) {
        chipRow.removeAllViews()
        chipsShownAt = clock()
        val t = HudCore.tint(persona)
        for (c in list) {
            val tv = TextView(context).apply {
                text = c.label; textSize = 11.5f; setTextColor(Color.WHITE); typeface = Typeface.DEFAULT_BOLD; maxLines = 1; ellipsize = TextUtils.TruncateAt.END; gravity = Gravity.CENTER
                setPadding(dp(4f), dp(7f), dp(4f), dp(7f))
                background = GradientDrawable().apply { cornerRadius = dp(18f).toFloat(); setColor(0x55303030); setStroke(dp(1f), Color.argb(0x99, Color.red(t.glow), Color.green(t.glow), Color.blue(t.glow))) }
                setOnTouchListener { _, ev -> if (ev.actionMasked == MotionEvent.ACTION_DOWN) chipDownAt = ev.eventTime; false }
                setOnClickListener {
                    val down = if (chipDownAt >= 0) chipDownAt else clock()
                    if (HudCore.chipTapOk(down, chipsShownAt)) onChip(c) else Assistant.addLog("SYS", "👆 Button overlay khulte hi dab gaya — ignore kiya")
                }
                contentDescription = "chip ${c.command}"
            }
            // equal widths: all chips always fit the card (720 px M06), never a cut-off 4th chip
            chipRow.addView(tv, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { if (chipRow.childCount > 0) marginStart = dp(6f) })
        }
        chipRow.visibility = if (list.isEmpty()) GONE else VISIBLE
    }

    fun clearTexts() { you.text = ""; you.visibility = GONE; replyFull = ""; reply.text = ""; reply.visibility = GONE; history.text = ""; history.visibility = GONE; preview.setImageDrawable(null); preview.visibility = GONE; onPreview = null }

    /** v1.50: earlier turns of this session (the current one stays in you/reply). */
    fun setHistory(turns: List<OverlaySession.Turn>) {
        val t = HudChat.history(turns)
        history.text = t; history.visibility = if (t.isEmpty()) GONE else VISIBLE
    }
    fun showPreview(bmp: android.graphics.Bitmap?, onTap: (() -> Unit)?) {
        if (bmp == null) { preview.visibility = GONE; onPreview = null; return }
        preview.setImageBitmap(bmp); preview.visibility = VISIBLE; onPreview = onTap
    }
    private fun submit() {
        val t = input.text?.toString()?.trim().orEmpty()
        if (t.isEmpty()) return
        input.setText(""); onSend(t)
    }
    fun heard(text: String) { if (text.isBlank()) return; you.visibility = VISIBLE; you.text = "“${text.trim()}”" }
    fun replyText(text: String, now: Long = clock()) { replyFull = text.trim(); replyAt = now; reply.visibility = if (replyFull.isEmpty()) GONE else VISIBLE }
    fun greet(text: String, now: Long = clock(), ms: Long = 2200) { greeting = text; greetUntil = now + ms }
    fun lipWords(json: String, now: Long = clock()) { timeline = HudCore.parseTimeline(json); timelineAt = now }
    fun lipStop() { timeline = emptyList() }
    fun wakeFlash(now: Long = clock()) { flashUntil = now + HudCore.WAKE_FLASH_MS; orb.flashStart = now; dotOrb.flashStart = now }
    fun done(now: Long = clock()) { doneUntil = now + HudCore.DONE_MS }

    /** One frame of state → views (called ~60×/s while expanded; the offscreen demo calls it with its own clock). */
    fun tick(now: Long = clock()) {
        val js = stateSource()
        mode = HudCore.mode(js, flashUntil, doneUntil, now).let { if (it == HudCore.Mode.SLEEP && workingSource()) HudCore.Mode.THINKING else it }
        orb.mode = mode; dotOrb.mode = mode
        orb.level = rmsSource()
        orb.speak = if (mode == HudCore.Mode.SPEAKING) HudCore.envelope(timeline, now - timelineAt).let { if (timeline.isEmpty()) 0.45f + 0.35f * sin(now / 90f) else it } else 0f
        status.text = if (now < greetUntil && (mode == HudCore.Mode.WAKE || mode == HudCore.Mode.LISTENING)) greeting else (if (mode == HudCore.Mode.SLEEP || mode == HudCore.Mode.THINKING) statusOverride() else null) ?: HudCore.status(mode, persona)
        val live = mode == HudCore.Mode.LISTENING || mode == HudCore.Mode.WAKE
        val bt = if (live) "● LIVE" else if (mode == HudCore.Mode.THINKING && workingSource()) "⚙ KAAM" else if (mode == HudCore.Mode.SLEEP) (ModesAndroid.chipCache() ?: "◌ SLEEP") else "◉ MIC OFF"   // v1.56: "💻 CODING MODE" while a mode is on
        if (badge.text.toString() != bt) {
            badge.text = bt
            badge.setTextColor(if (live) HudCore.OVL_WHITE else 0xFFA0A0A0.toInt())
            badge.background = GradientDrawable().apply { cornerRadius = dp(10f).toFloat(); setColor(if (live) 0x33FFFFFF else 0x22FFFFFF); setStroke(dp(1f), if (live) 0x99FFFFFF.toInt() else 0x55BDBDBD) }
        }
        if (replyFull.isNotEmpty()) { val r = HudCore.reveal(replyFull, now - replyAt); if (reply.text.toString() != r) reply.text = r }
        enforceOrbOnly()
        if (!orb.animate) orb.invalidate()
        if (!dotOrb.animate) dotOrb.invalidate()
    }
}

/** v1.34 dark glass card: deep-teal gradient, tinted rim, Iron-Man style HUD corner brackets, soft top shine. */
class HudGlass(private val density: Float) : android.graphics.drawable.Drawable() {
    var rimColor: Int = HudCore.OVL_GREY; set(v) { field = v; invalidateSelf() }
    private val fill = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
    private val rim = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { style = android.graphics.Paint.Style.STROKE }
    private val shine = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
    private val rect = android.graphics.RectF()
    override fun draw(c: android.graphics.Canvas) {
        val b = bounds; if (b.isEmpty) return
        val r = 26 * density
        rect.set(b.left + density, b.top + density, b.right - density, b.bottom - density)
        fill.shader = android.graphics.LinearGradient(0f, b.top.toFloat(), 0f, b.bottom.toFloat(), intArrayOf(HudCore.OVL_PANEL_TOP, HudCore.OVL_PANEL_BOTTOM), null, android.graphics.Shader.TileMode.CLAMP)
        c.drawRoundRect(rect, r, r, fill)
        shine.shader = android.graphics.LinearGradient(0f, b.top.toFloat(), 0f, b.top + 60 * density, intArrayOf(0x1FFFFFFF, 0x00FFFFFF), null, android.graphics.Shader.TileMode.CLAMP)
        c.drawRoundRect(rect, r, r, shine)
        rim.strokeWidth = 1.3f * density; rim.color = Color.argb(0x70, Color.red(rimColor), Color.green(rimColor), Color.blue(rimColor))
        c.drawRoundRect(rect, r, r, rim)
        // corner brackets
        rim.strokeWidth = 2.4f * density; rim.color = rimColor; rim.strokeCap = android.graphics.Paint.Cap.ROUND
        val L = 18 * density; val o = 9 * density
        val l = rect.left + o; val t = rect.top + o; val rr = rect.right - o; val bb = rect.bottom - o
        c.drawLine(l, t + L, l, t + 6 * density, rim); c.drawLine(l + 6 * density, t, l + L, t, rim)
        c.drawLine(rr, t + L, rr, t + 6 * density, rim); c.drawLine(rr - 6 * density, t, rr - L, t, rim)
        c.drawLine(l, bb - L, l, bb - 6 * density, rim); c.drawLine(l + 6 * density, bb, l + L, bb, rim)
        c.drawLine(rr, bb - L, rr, bb - 6 * density, rim); c.drawLine(rr - 6 * density, bb, rr - L, bb, rim)
    }
    override fun setAlpha(alpha: Int) {}
    override fun setColorFilter(cf: android.graphics.ColorFilter?) {}
    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}

/** Short synthesized cues (no asset files): wake chime (two rising notes) and a done tick. Off with Settings → Overlay → Sounds. */
object HudSound {
    private fun tone(notes: List<Pair<Double, Int>>, vol: Float): ShortArray {
        val sr = 22050
        val total = notes.sumOf { it.second } * sr / 1000
        val out = ShortArray(total)
        var i = 0
        for ((hz, ms) in notes) {
            val n = ms * sr / 1000
            for (k in 0 until n) {
                val env = minOf(1.0, k / (sr * 0.006)) * Math.exp(-3.2 * k / n)
                val s = Math.sin(2 * Math.PI * hz * k / sr) * 0.7 + Math.sin(4 * Math.PI * hz * k / sr) * 0.2
                if (i < total) out[i++] = (s * env * vol * Short.MAX_VALUE).toInt().toShort()
            }
        }
        return out
    }
    val CHIME: ShortArray by lazy { tone(listOf(987.8 to 90, 1479.98 to 150), 0.35f) }
    val TICK: ShortArray by lazy { tone(listOf(2093.0 to 45), 0.25f) }
    fun play(pcm: ShortArray) {
        if (!Prefs.hudSounds) return
        Assistant.lastOwnSoundAt = System.currentTimeMillis() + pcm.size * 1000L / 22050   // v1.36: the clap detector ignores our own chime / tick
        try {
            val t = AudioTrack.Builder()
                .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
                .setAudioFormat(AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(22050).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                .setTransferMode(AudioTrack.MODE_STATIC).setBufferSizeInBytes(pcm.size * 2).build()
            t.write(pcm, 0, pcm.size); t.play()
            Handler(Looper.getMainLooper()).postDelayed({ try { t.release() } catch (_: Exception) {} }, pcm.size * 1000L / 22050 + 300)
        } catch (_: Throwable) {}
    }
    fun chime() = play(CHIME)
    fun tick() = play(TICK)
    fun haptic(ctx: Context) {
        if (!Prefs.hudHaptic) return
        try {
            val v = ctx.getSystemService(Vibrator::class.java) ?: return
            if (Build.VERSION.SDK_INT >= 29) v.vibrate(VibrationEffect.createPredefined(VibrationEffect.EFFECT_TICK)) else v.vibrate(VibrationEffect.createOneShot(18, 120))
        } catch (_: Throwable) {}
    }
}

/** The overlay window + its binding to the brain. All calls on the main thread. */
object JarvisHud : Assistant.Lips {
    /** v0.9.2 (Nishant, 5:16 PM): the HUD card, its chips and its edge dot are not drawn. The code stays but nothing opens it. */
    const val ENABLED = false
    private val main = Handler(Looper.getMainLooper())
    private var view: HudView? = null
    private var lp: WindowManager.LayoutParams? = null
    @Volatile var expanded = false
        private set
    val attached: Boolean get() = view != null
    /** v1.45.1: the small edge orb is what's on screen (service on, nothing happening). */
    val dotShowing: Boolean get() = view?.dotMode == true && !expanded
    internal val viewForTests: HudView? get() = view
    /** v1.57.2: a short "Sun raha hu…" on the status line — called only when real mic audio is arriving (rms > 0). */
    fun micLive() { main.post { try { if (Assistant.partial.isBlank()) view?.greet(MicGate.LIVE_TEXT, ms = 1500) } catch (_: Throwable) {} } }
    private var bound = false
    private var prevLips: Assistant.Lips? = null
    private var prevPersona: ((String) -> Unit)? = null
    private var recent: List<String> = emptyList()
    private var screenW = 720; private var screenH = 1600; private var topInset = 0; private var navInset = 0
    var hiddenByUser = false

    private fun wm(ctx: Context) = ctx.applicationContext.getSystemService(Context.WINDOW_SERVICE) as WindowManager

    /** v1.45.1: the HUD drawn INSIDE a host window (assist session over the lock screen / no overlay permission) instead of an overlay. */
    private var embeddedParent: ViewGroup? = null
    private var embeddedClose: (() -> Unit)? = null
    private var dotAfterEmbed = false
    val embedded: Boolean get() = embeddedParent != null

    /**
     * v1.45.1 (his 3:35 PM screenshot): the assist gesture / side key over the lock screen, or without "Display over other apps",
     * shows the SAME HUD panel inside its own window (never the old character). [onClose] hides that window (session / activity).
     */
    fun showEmbedded(parent: ViewGroup, listen: Boolean, onClose: () -> Unit): HudView? {
        if (!ENABLED) return null   // v0.9.2: the HUD card is retired from the overlay
        val ctx = parent.context
        embeddedParent?.let { p -> if (p === parent && view != null) { embeddedClose = onClose; if (listen) Assistant.listenNow(withChirp = true); return view } }
        if (view != null) { dotAfterEmbed = !embedded; removeQuiet() }
        val dm = ctx.resources.displayMetrics
        screenW = dm.widthPixels; screenH = dm.heightPixels; topInset = (28 * dm.density).toInt(); navInset = 0
        val v = HudView(ctx)
        v.onChip = { c -> if (!OverlayJobs.open(c.command)) { recent = HudCore.pushRecent(recent, c.command); Assistant.handleText(c.command, fromVoice = false, source = ActionSource.CHIP) } }
        val p = WindowManager.LayoutParams()   // never added to the window manager: drags are no-ops here
        installTouch(v, p, dm.density)
        val margin = (10 * dm.density).toInt()
        val flp = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM).apply { leftMargin = margin; rightMargin = margin; bottomMargin = (18 * dm.density).toInt() }
        try { parent.addView(v, flp) } catch (e: Exception) { Assistant.addLog("SYS", "HUD nahi dikha: ${e.message?.take(60)}"); return null }
        view = v; lp = null; embeddedParent = parent; embeddedClose = onClose; hiddenByUser = false
        bind(v)
        v.setDot(false)
        expanded = true
        Assistant.overlayActive = true
        v.applyPersona(Persona.name.lowercase(java.util.Locale.ROOT))
        v.setChips(HudCore.chips(HudCore.ChipCtx(Calendar.getInstance().get(Calendar.HOUR_OF_DAY), v.persona, recent = recent)))
        v.alpha = 0f; v.translationY = 40 * dm.density
        v.animate().alpha(1f).translationY(0f).setDuration(200).start()
        startTicking()
        if (listen) Assistant.listenNow(withChirp = true)
        return v
    }

    /** The host window is going away (session hidden / activity finished): drop the embedded HUD, bring the edge dot back. */
    fun embeddedHostGone(ctx: Context) {
        if (!embedded) return
        val back = dotAfterEmbed || Prefs.hudDot
        removeQuiet()
        if (back && BottomFace.hudOn()) try { showDot(ctx) } catch (_: Throwable) {}
    }

    private fun removeQuiet() {
        val v = view ?: return
        stopTicking(); unbind()
        val parent = embeddedParent
        view = null; lp = null; expanded = false; embeddedParent = null; embeddedClose = null; dotAfterEmbed = false
        if (!(AssistOverlay.current != null)) Assistant.overlayActive = false
        try { if (parent != null) parent.removeView(v) else wm(v.context).removeView(v) } catch (_: Exception) {}
    }

    /** Expand (create if needed). listen = start a command listen now (mic button / shake / notification). */
    fun show(ctx: Context, listen: Boolean): Boolean {
        if (!ENABLED) return false   // v0.9.2: the HUD card is retired from the overlay
        if (embedded && view != null) { if (listen) Assistant.listenNow(withChirp = true); return true }
        if (!BottomFace.canOverlay(ctx)) {
            WakeWord.overlayFailures++
            Assistant.addLog("SYS", "Overlay ke liye \"Display over other apps\" permission chahiye (Settings → Wake word test).")
            if (listen) Assistant.listenNow(withChirp = true)
            return false
        }
        hiddenByUser = false
        if (expanded && view != null) { if (listen) Assistant.listenNow(withChirp = true); return true }   // already up: no re-animation flicker
        val v = ensure(ctx) ?: run { if (listen) Assistant.listenNow(withChirp = true); return false }
        expand(v)
        if (listen) Assistant.listenNow(withChirp = true)
        return true
    }

    /** v1.37: hide the HUD (and the classic face) for the instant of a screen-read screenshot, so JARVIS doesn't read itself. */
    fun captureHide(hide: Boolean) {
        main.post { try { view?.visibility = if (hide) View.INVISIBLE else View.VISIBLE } catch (_: Exception) {} }
        try { BottomFace.captureHide(hide) } catch (_: Throwable) {}
    }

    /** The sleeping edge dot (service on, nothing happening). */
    fun showDot(ctx: Context) {
        if (!Prefs.hudDot || hiddenByUser || embedded || !BottomFace.canOverlay(ctx)) return
        val v = ensure(ctx) ?: return
        if (!expanded) collapseToDot(v)
    }

    private fun ensure(ctx: Context): HudView? {
        view?.let { return it }
        val app = ctx.applicationContext
        val w = wm(app)
        val dm = app.resources.displayMetrics
        val (sw, sh) = if (Build.VERSION.SDK_INT >= 30) w.currentWindowMetrics.bounds.let { it.width() to it.height() } else dm.widthPixels to dm.heightPixels
        screenW = sw; screenH = sh; navInset = BottomFace.navBarPx(app, w); topInset = (28 * dm.density).toInt()
        val v = HudView(app)
        v.onChip = { c -> if (!OverlayJobs.open(c.command)) { recent = HudCore.pushRecent(recent, c.command); Assistant.handleText(c.command, fromVoice = false, source = ActionSource.CHIP) } }
        val p = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
            PixelFormat.TRANSLUCENT
        )
        p.gravity = Gravity.TOP or Gravity.START
        p.title = "Friday HUD"
        p.windowAnimations = 0
        installTouch(v, p, dm.density)
        return try {
            w.addView(v, p); view = v; lp = p; bind(v); v
        } catch (e: Exception) {
            WakeWord.overlayFailures++
            Assistant.addLog("SYS", "HUD overlay nahi dikha: ${e.message?.take(60)}")
            null
        }
    }

    private fun expand(v: HudView) {
        val p = lp ?: return
        val d = v.resources.displayMetrics.density
        val margin = (10 * d).toInt()
        v.setDot(false)
        p.width = screenW - 2 * margin; p.height = WindowManager.LayoutParams.WRAP_CONTENT
        p.x = margin
        val est = if (v.orbOnly) (130 * d).toInt() else (330 * d).toInt()   // v1.50: + chat lines + input row (orb-only: just the orb)
        p.y = (screenH - navInset - est - (18 * d).toInt()).coerceAtLeast(topInset)
        p.flags = KeepAwake.flags(p.flags, Prefs.keepScreenOn)
        try { wm(v.context).updateViewLayout(v, p) } catch (_: Exception) {}
        expanded = true
        Assistant.overlayActive = true
        v.applyPersona(Persona.name.lowercase(java.util.Locale.ROOT))
        v.setChips(HudCore.chips(HudCore.ChipCtx(Calendar.getInstance().get(Calendar.HOUR_OF_DAY), v.persona, recent = recent)))
        v.alpha = 0f; v.translationY = 40 * d
        v.animate().alpha(1f).translationY(0f).setDuration(200).start()
        startTicking()
    }

    private fun collapseToDot(v: HudView) {
        val p = lp ?: return
        val d = v.resources.displayMetrics.density
        expanded = false
        if (!(AssistOverlay.current != null)) Assistant.overlayActive = false
        v.setDot(true); v.clearTexts()
        val size = (56 * d).toInt()
        p.width = size; p.height = size
        val pos = HudCore.snap(if (Prefs.hudDotRight) screenW else 0, (Prefs.hudDotY * screenH).toInt(), size, size, screenW, screenH, topInset, navInset, -(size / 4))
        p.x = pos.x; p.y = pos.y
        p.flags = p.flags and WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON.inv()
        try { wm(v.context).updateViewLayout(v, p) } catch (_: Exception) {}
        v.alpha = 1f; v.translationY = 0f; v.translationX = 0f
        stopTicking()
    }

    /** After the reply / a silent timeout: shrink to the dot (or go away when the dot is off). */
    fun collapse(byUser: Boolean = false) {
        val v = view ?: return
        if (embedded) {
            if (byUser) { Assistant.overlayClosedByUser(); Assistant.stopSpeaking(); Assistant.stopAllListening(); Assistant.resumeWake(400) }
            val close = embeddedClose; removeQuiet(); try { close?.invoke() } catch (_: Throwable) {}
            return
        }
        setTyping(false)
        if (byUser) { Assistant.overlayClosedByUser(); Assistant.stopSpeaking(); Assistant.stopAllListening(); Assistant.resumeWake(400) }
        if (Prefs.hudDot && !hiddenByUser) collapseToDot(v) else remove()
    }

    fun remove() {
        val v = view ?: return
        if (embedded) { val close = embeddedClose; removeQuiet(); try { close?.invoke() } catch (_: Throwable) {}; return }
        stopTicking(); unbind()
        view = null; lp = null; expanded = false
        if (!(AssistOverlay.current != null)) Assistant.overlayActive = false
        try { wm(v.context).removeView(v) } catch (_: Exception) {}
    }

    // ---- frame loop (only while expanded; the dot animates itself at ~12 fps)
    private var ticking = false
    private var lastActive = 0L
    private val frame = object : Runnable {
        override fun run() {
            val v = view ?: run { ticking = false; return }
            if (!ticking) return
            val now = SystemClock.uptimeMillis()
            v.tick(now)
            if (v.mode != HudCore.Mode.SLEEP || Assistant.pendingFollowUp != null || Assistant.awaitingReply() || OverlaySession.awake || typing) lastActive = now   // v1.49.2 + v1.50: awake until the task is done and he stops talking
            else if (now - lastActive > HudCore.COLLAPSE_AFTER_MS && expanded) { collapse(); return }
            main.postDelayed(this, 33)
        }
    }
    private fun startTicking() { lastActive = SystemClock.uptimeMillis(); if (!ticking) { ticking = true; main.post(frame) } }
    private fun stopTicking() { ticking = false; main.removeCallbacks(frame) }

    // ---- brain binding
    private val stateL: (JState) -> Unit = { s -> main.post { if (s == JState.LISTENING || s == JState.THINKING || s == JState.SPEAKING) lastActive = SystemClock.uptimeMillis() } }
    private val partialL: (String) -> Unit = { p -> main.post { if (p.isNotBlank()) view?.heard(p) } }
    private val logL: (LogEntry) -> Unit = { e -> main.post {
        val v = view ?: return@post
        when (e.who) {
            "YOU" -> { v.heard(e.text); v.setHistory(OverlaySession.m.turns); if (HudCore.rememberable(e.text)) recent = HudCore.pushRecent(recent, e.text) }
            "SYS" -> VoiceMiss.fromLog(e.who, e.text)?.let { v.replyText(it); lastActive = SystemClock.uptimeMillis() - HudCore.COLLAPSE_AFTER_MS + 4000 }   // v1.49.1 "Kuch suna nahi — dobara bolo"
            else -> v.replyText(MdRender.plain(e.text).substringBefore("\n\n🔎").let { if (it.length > 300) it.take(299) + "…" else it })
        }
    } }
    private val flowL: (String) -> Unit = { ev -> main.post {
        val v = view
        when (ev) {
            "wake", "manual" -> {
                if (v != null) { v.clearTexts(); v.wakeFlash(); v.greet(HudCore.greeting(Calendar.getInstance().get(Calendar.HOUR_OF_DAY), Prefs.userName)) }
            }
            "done" -> { v?.done(); HudSound.tick() }
            "sleep" -> { lastActive = SystemClock.uptimeMillis() - HudCore.COLLAPSE_AFTER_MS + 900 }
        }
    } }
    private val personaL: (String) -> Unit = { p -> main.post { view?.applyPersona(p); prevPersona?.invoke(p) } }

    // ---- v1.50 overlay chat: typing, mic button, preview card, job status
    @Volatile var typing = false
        private set
    private fun setTyping(on: Boolean) {
        val v = view ?: return
        if (typing == on) return
        typing = on
        val p = lp
        if (p != null && !embedded) {
            p.flags = if (on) p.flags and WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE.inv() else p.flags or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
            p.softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_PAN or WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE
            try { wm(v.context).updateViewLayout(v, p) } catch (_: Exception) {}
        }
        val imm = v.context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
        if (on) { v.input.requestFocus(); main.postDelayed({ try { imm?.showSoftInput(v.input, InputMethodManager.SHOW_IMPLICIT) } catch (_: Exception) {} }, 120) }
        else { try { imm?.hideSoftInputFromWindow(v.input.windowToken, 0) } catch (_: Exception) {}; v.input.clearFocus() }
    }
    private fun wireChat(v: HudView) {
        v.onSend = { t -> setTyping(false); Assistant.overlayTyped(t) }
        v.onMic = { setTyping(false); if (Assistant.state == JState.SPEAKING) Assistant.stopSpeaking(); Assistant.listenNow(withChirp = true) }
        v.onInputFocus = { f -> if (f) { if (Assistant.state == JState.LISTENING) Assistant.stopAllListening(); setTyping(true) } }
        v.statusOverride = { OverlaySession.m.jobLabel()?.let { "⚙️ $it…" } ?: if (OverlaySession.m.state == OverlaySession.S.FOLLOWUP) "Aur kuch, sir?" else null }
    }
    /** v1.50: a finished image / 3D preview on the card (tap = open it big). */
    fun showPreview(bmp: android.graphics.Bitmap?, onTap: (() -> Unit)?) { main.post {
        val v = view ?: return@post
        val had = v.preview.visibility == View.VISIBLE
        v.showPreview(bmp, onTap); lastActive = SystemClock.uptimeMillis()
        val p = lp
        if (bmp != null && !had && p != null && !embedded && expanded) { p.y = (p.y - (160 * v.resources.displayMetrics.density).toInt()).coerceAtLeast(topInset); try { wm(v.context).updateViewLayout(v, p) } catch (_: Exception) {} }
    } }
    /** v1.50: result buttons on the card ("🧊 3D dekho", "🖼️ Kholo"). */
    fun resultChips(list: List<HudCore.Chip>) { main.post { view?.setChips(list) } }

    private fun bind(v: HudView) {
        if (bound) return
        bound = true
        wireChat(v)
        Assistant.onState(stateL); Assistant.onPartial(partialL); Assistant.onLog(logL)
        Assistant.flowListener = flowL
        prevLips = Assistant.lips.takeIf { it !== this }; Assistant.lips = this
        prevPersona = Persona.listener.takeIf { it !== personaL }; Persona.listener = personaL
        v.tick()
    }
    private fun unbind() {
        if (!bound) return
        bound = false
        Assistant.offState(stateL); Assistant.offPartial(partialL); Assistant.offLog(logL)
        if (Assistant.flowListener === flowL) Assistant.flowListener = null
        if (Assistant.lips === this) Assistant.lips = prevLips
        if (Persona.listener === personaL) Persona.listener = prevPersona
        prevLips = null; prevPersona = null
    }
    override fun lipStart() { prevLips?.lipStart() }
    override fun lipWords(json: String, replace: Boolean) { view?.lipWords(json); prevLips?.lipWords(json, replace) }
    override fun lipStop() { view?.lipStop(); prevLips?.lipStop() }

    // ---- gestures: tap = listen again, long-press = full app, fling = dismiss, drag = move (the dot snaps to an edge)
    @SuppressLint("ClickableViewAccessibility")
    private fun installTouch(v: HudView, p: WindowManager.LayoutParams, density: Float) {
        val slop = ViewConfiguration.get(v.context).scaledTouchSlop
        var downX = 0f; var downY = 0f; var downT = 0L; var startX = 0; var startY = 0; var moved = false; var longFired = false
        val longPress = Runnable { longFired = true; openApp(v.context) }
        val handler: (MotionEvent) -> Boolean = handler@{ ev ->
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> { downX = ev.rawX; downY = ev.rawY; downT = ev.eventTime; startX = p.x; startY = p.y; moved = false; longFired = false; main.postDelayed(longPress, 550) }
                MotionEvent.ACTION_MOVE -> {
                    val dx = ev.rawX - downX; val dy = ev.rawY - downY
                    if (!moved && (abs(dx) > slop || abs(dy) > slop)) { moved = true; main.removeCallbacks(longPress) }
                    if (moved) {
                        if (v.dotMode) { p.x = startX + dx.toInt(); p.y = startY + dy.toInt() } else { p.y = (startY + dy.toInt()).coerceIn(topInset, screenH - navInset - v.height); v.translationX = dx * 0.6f; v.alpha = (1f - abs(dx) / (screenW * 0.7f)).coerceIn(0.3f, 1f) }
                        try { wm(v.context).updateViewLayout(v, p) } catch (_: Exception) {}
                    }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    main.removeCallbacks(longPress)
                    if (longFired) return@handler true
                    val g = HudCore.gesture(ev.rawX - downX, ev.rawY - downY, ev.eventTime - downT, density, moved)
                    when {
                        ev.actionMasked == MotionEvent.ACTION_CANCEL -> {}
                        g == HudCore.Gesture.TAP -> { if (v.dotMode) show(v.context, listen = true) else { if (Assistant.state == JState.SPEAKING) Assistant.stopSpeaking(); Assistant.listenNow(withChirp = true) } }
                        g == HudCore.Gesture.SWIPE_AWAY -> {
                            if (v.dotMode) { hiddenByUser = true; remove() }
                            else { v.animate().translationX(if (ev.rawX >= downX) screenW.toFloat() else -screenW.toFloat()).alpha(0f).setDuration(160).withEndAction { v.translationX = 0f; collapse(byUser = true) }.start() }
                        }
                        v.dotMode -> {
                            val pos = HudCore.snap(p.x, p.y, p.width, p.height, screenW, screenH, topInset, navInset, -(p.width / 4))
                            p.x = pos.x; p.y = pos.y; Prefs.hudDotRight = pos.right; Prefs.hudDotY = pos.y / screenH.toFloat()
                            try { wm(v.context).updateViewLayout(v, p) } catch (_: Exception) {}
                        }
                        else -> v.animate().translationX(0f).alpha(1f).setDuration(150).start()
                    }
                }
            }
            true
        }
        // chips keep their own taps: the panel only takes over once the finger really moves
        v.setOnTouchListener { _, ev -> handler(ev) }
        v.interceptor = { ev -> if (ev.actionMasked == MotionEvent.ACTION_DOWN) { handler(ev); false } else if (ev.actionMasked == MotionEvent.ACTION_MOVE) { val m = abs(ev.rawX - downX) > slop || abs(ev.rawY - downY) > slop; if (m) main.removeCallbacks(longPress); m } else { main.removeCallbacks(longPress); false } }
    }

    private fun openApp(ctx: Context) {
        try { ctx.startActivity(Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)) } catch (_: Exception) {}
        HudSound.haptic(ctx)
        collapse()
    }
}
