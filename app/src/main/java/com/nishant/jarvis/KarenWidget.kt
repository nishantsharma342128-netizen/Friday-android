package com.nishant.jarvis

import android.Manifest
import android.app.Activity
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.CheckBox
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.RemoteViews
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast

// ===================================================================== v1.72 widget: per-widget settings + last answer
object KarenWidgetPrefs {
    private const val FILE = "karen_widget"
    private fun sp(ctx: Context) = ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    fun load(ctx: Context, id: Int): KarenWidgetCore.Config = try {
        @Suppress("UNCHECKED_CAST") val all = sp(ctx).all.mapValues { it.value?.toString() }
        KarenWidgetCore.fromMap(id, all)
    } catch (e: Throwable) { Err.log("KarenWidget", e); KarenWidgetCore.Config() }

    fun save(ctx: Context, id: Int, c: KarenWidgetCore.Config) {
        val e = sp(ctx).edit(); KarenWidgetCore.toMap(id, c).forEach { (k, v) -> e.putString(k, v) }; e.apply()
    }

    fun delete(ctx: Context, id: Int) {
        val p = "w_${id}_"; val e = sp(ctx).edit(); sp(ctx).all.keys.filter { it.startsWith(p) }.forEach { e.remove(it) }; e.apply()
    }

    fun lastAnswer(ctx: Context): String = sp(ctx).getString("last_answer", "") ?: ""
    fun lastAsk(ctx: Context): String = sp(ctx).getString("last_ask", "") ?: ""
    fun info(ctx: Context, kind: String): String = sp(ctx).getString("info_$kind", "") ?: ""
    fun setAnswer(ctx: Context, ask: String?, answer: String, kind: KarenWidgetCore.Kind) {
        val e = sp(ctx).edit().putString("last_answer", KarenWidgetCore.widgetText(answer)).putLong("last_at", System.currentTimeMillis())
        if (!ask.isNullOrBlank()) e.putString("last_ask", ask.take(80))
        when (kind) { KarenWidgetCore.Kind.WEATHER -> e.putString("info_weather", answer); KarenWidgetCore.Kind.NEWS -> e.putString("info_news", answer); else -> {} }
        e.apply()
    }
    var micAsked: Boolean
        get() = try { sp(AppCtx.ctx!!).getBoolean("mic_asked", false) } catch (_: Throwable) { false }
        set(v) { try { sp(AppCtx.ctx!!).edit().putBoolean("mic_asked", v).apply() } catch (_: Throwable) {} }
}

// ===================================================================== widget session: catches the answer of a command started from the widget
object KarenWidgetSession {
    @Volatile var startedAt = 0L; private set
    @Volatile var ask: String? = null; private set
    @Volatile var answered = false; private set
    @Volatile var kind = KarenWidgetCore.Kind.OTHER; private set
    @Volatile var appCtx: Context? = null
    /** The open card (if any) gets each answer line too. */
    @Volatile var listener: ((String) -> Unit)? = null

    fun active(now: Long = System.currentTimeMillis()) = startedAt > 0 && now - startedAt < KarenWidgetCore.SESSION_MS
    fun begin(ctx: Context, text: String?) {
        appCtx = ctx.applicationContext; startedAt = System.currentTimeMillis(); answered = false; ask = text
        kind = text?.let { KarenWidgetCore.kindOf(it) } ?: KarenWidgetCore.Kind.OTHER
    }
    fun end() { startedAt = 0L; listener = null }

    /** Movie rule: while a widget command runs, a movie play only opens the official OTT app / site. */
    fun ottOnly(): Boolean = active()

    /** Hook from [Assistant.addLog]. */
    fun onLog(who: String, text: String) {
        if (!active()) return
        val c = appCtx ?: return
        if (who == "YOU") { ask = text; kind = KarenWidgetCore.kindOf(text); return }
        if (!KarenWidgetCore.isAnswer(who, text)) return
        answered = true
        try { KarenWidgetPrefs.setAnswer(c, ask, text, kind); HfWidget.updateAll(c) } catch (e: Throwable) { Err.log("KarenWidget", e) }
        try { listener?.invoke(text) } catch (e: Throwable) { Err.log("KarenWidget", e) }
    }
}

// ===================================================================== RemoteViews for every size / theme / transparency
object KarenWidgetViews {
    private val CHIP_IDS = intArrayOf(R.id.hf_chip1, R.id.hf_chip2, R.id.hf_chip3, R.id.hf_chip4)

    fun bgRes(radius: Int) = when (radius) { 0 -> R.drawable.karen_wbg_r0; 12 -> R.drawable.karen_wbg_r12; 20 -> R.drawable.karen_wbg_r20; else -> R.drawable.karen_wbg_r28 }

    fun build(ctx: Context, widgetId: Int, mini: Boolean, minW: Int = 0, minH: Int = 0): RemoteViews {
        val c = if (widgetId > 0) KarenWidgetPrefs.load(ctx, widgetId) else KarenWidgetCore.Config()
        val size = if (mini) KarenWidgetCore.Size.MINI else KarenWidgetCore.sizeOf(minW, minH).let { if (it == KarenWidgetCore.Size.MINI) KarenWidgetCore.Size.ROW else it }
        val layout = when (size) { KarenWidgetCore.Size.MINI -> R.layout.hf_widget_mini; KarenWidgetCore.Size.ROW -> R.layout.hf_widget_row; KarenWidgetCore.Size.FULL -> R.layout.hf_widget }
        val v = RemoteViews(ctx.packageName, layout)
        val fl = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        // transparency + theme: a white shape tinted with the theme colour, faded with setImageAlpha (plain ImageView methods —
        // they work on every launcher incl. Samsung One UI, unlike background tint lists)
        v.setImageViewResource(R.id.hf_bg, bgRes(c.radiusDp))
        v.setInt(R.id.hf_bg, "setColorFilter", c.theme.rgb or 0xFF000000.toInt())
        v.setInt(R.id.hf_bg, "setImageAlpha", KarenWidgetCore.alphaFor(c.transparency))
        v.setViewVisibility(R.id.hf_bg, if (c.transparency >= 100) View.INVISIBLE else View.VISIBLE)
        v.setOnClickPendingIntent(R.id.hf_mic, PendingIntent.getActivity(ctx, 6000 + widgetId.coerceAtLeast(0) * 10, KarenWidgetVoiceActivity.micIntent(ctx, widgetId), fl))
        if (size == KarenWidgetCore.Size.MINI) return v
        v.setOnClickPendingIntent(R.id.hf_cfg, PendingIntent.getActivity(ctx, 6001 + widgetId.coerceAtLeast(0) * 10, KarenWidgetConfigActivity.intent(ctx, widgetId), fl))
        v.setTextColor(R.id.hf_cfg, c.theme.sub)
        val chipText = if (c.theme == KarenWidgetCore.Theme.LIGHT) 0xFF0B3D91.toInt() else 0xFFE6FBFF.toInt()
        val slots = KarenWidgetCore.quickSlots(size, minW)
        val chosen = c.quick.mapNotNull { KarenWidgetCore.quick(it) }.take(slots)
        CHIP_IDS.forEachIndexed { i, id ->
            val q = chosen.getOrNull(i)
            if (q == null || !c.showQuick) { v.setViewVisibility(id, View.GONE); return@forEachIndexed }
            v.setViewVisibility(id, View.VISIBLE); v.setTextViewText(id, q.label); v.setTextColor(id, chipText)
            v.setOnClickPendingIntent(id, PendingIntent.getActivity(ctx, 6002 + i + widgetId.coerceAtLeast(0) * 10, KarenWidgetVoiceActivity.textIntent(ctx, widgetId, q), fl))
        }
        v.setTextColor(R.id.hf_type, chipText)
        v.setOnClickPendingIntent(R.id.hf_type, PendingIntent.getActivity(ctx, 6008 + widgetId.coerceAtLeast(0) * 10, Intent(ctx, HfListenActivity::class.java).setAction(HfListenActivity.ACTION_TYPE).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), fl))
        if (size == KarenWidgetCore.Size.ROW) { if (!c.showQuick) v.setViewVisibility(R.id.hf_type, View.GONE); return v }
        v.setViewVisibility(R.id.hf_quick_row, if (c.showQuick) View.VISIBLE else View.GONE)
        val last = KarenWidgetPrefs.lastAnswer(ctx)
        v.setViewVisibility(R.id.hf_answer, if (c.showAnswer) View.VISIBLE else View.GONE)
        v.setTextViewText(R.id.hf_answer, last.ifBlank { ctx.getString(R.string.karen_widget_hint) })
        v.setTextColor(R.id.hf_answer, c.theme.text)
        v.setTextViewTextSize(R.id.hf_answer, TypedValue.COMPLEX_UNIT_SP, KarenWidgetCore.textSp(c))
        v.setViewVisibility(R.id.hf_info, if (c.showInfo) View.VISIBLE else View.GONE)
        v.setTextViewText(R.id.hf_info, KarenWidgetCore.infoLine(KarenWidgetPrefs.info(ctx, "weather"), KarenWidgetPrefs.info(ctx, "news")))
        v.setTextColor(R.id.hf_info, c.theme.sub)
        v.setTextViewTextSize(R.id.hf_info, TypedValue.COMPLEX_UNIT_SP, KarenWidgetCore.textSp(c) - 3f)
        // tapping the answer = ask again by voice
        v.setOnClickPendingIntent(R.id.hf_answer_col, PendingIntent.getActivity(ctx, 6009 + widgetId.coerceAtLeast(0) * 10, KarenWidgetVoiceActivity.micIntent(ctx, widgetId), fl))
        return v
    }
}

// ===================================================================== the small voice card (mic / quick buttons) — never the full app
/**
 * Started by a tap on the widget (a user tap → a visible activity: Android 14's microphone while-in-use rule is met because a Karen
 * screen is on top while the recognizer runs). Listens at once through the normal [Assistant] recognizer (v1.71 warm one), shows
 * the live words, runs the command through the same router as the app (BuildIntent, RiskPolicy, approvals…), the answer is spoken by
 * Karen's TTS and written back into the widget by [KarenWidgetSession]; then the card closes itself.
 */
class KarenWidgetVoiceActivity : Activity() {
    companion object {
        const val EXTRA_TEXT = "karen_widget_text"
        const val EXTRA_ID = AppWidgetManager.EXTRA_APPWIDGET_ID
        private const val REQ_MIC = 172
        fun micIntent(ctx: Context, id: Int): Intent = Intent(ctx, KarenWidgetVoiceActivity::class.java)
            .setData(Uri.parse("karen-widget://$id/mic")).putExtra(EXTRA_ID, id)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION or Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS)
        fun textIntent(ctx: Context, id: Int, q: KarenWidgetCore.Quick): Intent = Intent(ctx, KarenWidgetVoiceActivity::class.java)
            .setData(Uri.parse("karen-widget://$id/${q.id}")).putExtra(EXTRA_ID, id).putExtra(EXTRA_TEXT, q.command)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION or Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS)
        @Volatile var lastStarted: String? = null
    }

    private val h = Handler(Looper.getMainLooper())
    private lateinit var status: TextView
    private lateinit var heard: TextView
    private lateinit var answer: TextView
    private var started = false
    private var sawListening = false
    private var listenEnded = false
    private var heardAny = false
    private var finished = false
    private val closeCheck = Runnable { maybeClose() }
    private val hardStop = Runnable { close() }

    private val stateL: (JState) -> Unit = { s ->
        when (s) {
            JState.LISTENING -> { sawListening = true; status.text = "🎙 Sun rahi hoon… bolo"; h.removeCallbacks(closeCheck) }
            JState.THINKING -> { listenEnded = true; status.text = "🤔 Soch rahi hoon…"; h.removeCallbacks(closeCheck) }
            JState.SPEAKING -> { listenEnded = true; status.text = "🔊 Bol rahi hoon…"; h.removeCallbacks(closeCheck) }
            else -> { if (sawListening) listenEnded = true; h.removeCallbacks(closeCheck); h.postDelayed(closeCheck, if (KarenWidgetSession.answered) KarenWidgetCore.CLOSE_AFTER_IDLE_MS else 1_200L) }
        }
    }
    private val partialL: (String) -> Unit = { p -> if (p.isNotBlank()) { heardAny = true; heard.text = "“$p”" } }
    private val logL: (LogEntry) -> Unit = { e -> if (e.who == "YOU") { heardAny = true; heard.text = "“${e.text}”" } }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        try { Prefs.init(applicationContext); AppCtx.ctx = applicationContext } catch (e: Throwable) { Err.log("KarenWidget", e) }
        try { HfHooks.install(this) } catch (e: Throwable) { Err.log("KarenWidget", e) }
        window.setBackgroundDrawableResource(android.R.color.transparent)
        window.setGravity(Gravity.BOTTOM)
        window.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND); window.setDimAmount(0.25f)
        setContentView(card())
        setFinishOnTouchOutside(true)
        val text = intent?.getStringExtra(EXTRA_TEXT)
        KarenWidgetSession.begin(this, text)
        KarenWidgetSession.listener = { a -> h.post { answer.visibility = View.VISIBLE; answer.text = KarenWidgetCore.widgetText(a, 400); h.removeCallbacks(closeCheck); if (Assistant.state == JState.IDLE || Assistant.state == JState.WAKE) h.postDelayed(closeCheck, KarenWidgetCore.CLOSE_AFTER_IDLE_MS) } }
        Assistant.onState(stateL); Assistant.onPartial(partialL); Assistant.onLog(logL)
        h.postDelayed(hardStop, KarenWidgetCore.SESSION_MS)
    }

    override fun onResume() {
        super.onResume()
        if (started) return
        started = true
        val text = intent?.getStringExtra(EXTRA_TEXT)
        if (!text.isNullOrBlank()) { lastStarted = "text"; runText(text) } else { lastStarted = "mic"; listen() }
    }

    private fun runText(text: String) {
        heardAny = true; heard.text = "“$text”"; status.text = "🤔 Soch rahi hoon…"; listenEnded = true
        try { Assistant.handleText(text, fromVoice = false, source = ActionSource.TYPED) } catch (e: Throwable) { Err.log("KarenWidget", e); status.text = "Kuch gadbad hui"; h.postDelayed({ close() }, 2_000) }
    }

    private fun listen() {
        val granted = checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        val can = try { shouldShowRequestPermissionRationale(Manifest.permission.RECORD_AUDIO) } catch (_: Throwable) { false }
        when (KarenWidgetCore.micStep(granted, KarenWidgetPrefs.micAsked, can)) {
            KarenWidgetCore.MicStep.LISTEN -> {
                status.text = "🎙 Sun rahi hoon… bolo"
                try { Assistant.prewarmMic() } catch (_: Throwable) {}
                try { Assistant.listenNow(withChirp = true, origin = "widget") } catch (e: Throwable) { Err.log("KarenWidget", e); status.text = "Mic shuru nahi hua"; h.postDelayed({ close() }, 2_000) }
            }
            KarenWidgetCore.MicStep.ASK -> { KarenWidgetPrefs.micAsked = true; status.text = "🎙 Mic ki permission do (sirf bolne ke liye)"; requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), REQ_MIC) }
            KarenWidgetCore.MicStep.SETTINGS -> {
                status.text = "Mic permission band hai — Settings › Permissions › Microphone › Allow"
                try { startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (e: Throwable) { Err.log("KarenWidget", e) }
                h.postDelayed({ close() }, 400)
            }
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, results: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, results)
        if (requestCode != REQ_MIC) return
        if (results.firstOrNull() == PackageManager.PERMISSION_GRANTED) listen()
        else { status.text = "Mic ke bina main sun nahi sakti. Buttons (Mausam, News…) phir bhi chalenge."; h.postDelayed({ close() }, 2_500) }
    }

    private fun maybeClose() {
        val idle = Assistant.state == JState.IDLE || Assistant.state == JState.WAKE
        if (KarenWidgetCore.shouldClose(idle, KarenWidgetSession.answered, listenEnded, heardAny)) {
            if (!KarenWidgetSession.answered) { status.text = "Kuch suna nahi — mic dobara dabao"; h.postDelayed({ close() }, KarenWidgetCore.CLOSE_AFTER_MISS_MS) } else close()
        }
    }

    private fun close() {
        if (finished) return
        finished = true
        try { if (Assistant.state == JState.LISTENING) Assistant.stopAllListening() } catch (_: Throwable) {}
        try { finish() } catch (_: Throwable) {}
    }

    override fun onDestroy() {
        h.removeCallbacksAndMessages(null)
        try { Assistant.offState(stateL); Assistant.offPartial(partialL); Assistant.offLog(logL) } catch (_: Throwable) {}
        KarenWidgetSession.listener = null   // the session itself keeps catching the answer (e.g. after an OTT / music app opened)
        super.onDestroy()
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun card(): View {
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setPadding(dp(20), dp(16), dp(20), dp(20))
            background = GradientDrawable().apply { setColor(0xF00A1626.toInt()); cornerRadii = floatArrayOf(dp(24).toFloat(), dp(24).toFloat(), dp(24).toFloat(), dp(24).toFloat(), 0f, 0f, 0f, 0f) }
        }
        val top = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        status = TextView(this).apply { text = "🎙 Karen"; setTextColor(0xFF00E5FF.toInt()); textSize = 15f; typeface = Typeface.DEFAULT_BOLD; tag = "kw_status" }
        top.addView(status, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        top.addView(TextView(this).apply { text = "✕"; setTextColor(Color.WHITE); textSize = 18f; setPadding(dp(12), dp(4), dp(4), dp(4)); setOnClickListener { close() }; contentDescription = "Band karo" })
        col.addView(top)
        heard = TextView(this).apply { setTextColor(0xCCFFFFFF.toInt()); textSize = 16f; setPadding(0, dp(10), 0, 0); tag = "kw_heard" }
        col.addView(heard)
        answer = TextView(this).apply { setTextColor(Color.WHITE); textSize = 17f; setPadding(0, dp(10), 0, 0); visibility = View.GONE; tag = "kw_answer"; maxLines = 8 }
        col.addView(answer)
        return col
    }
}

// ===================================================================== widget settings (long-press → Settings, or the ⚙ on the widget)
class KarenWidgetConfigActivity : Activity() {
    companion object {
        fun intent(ctx: Context, id: Int): Intent = Intent(ctx, KarenWidgetConfigActivity::class.java)
            .setAction(AppWidgetManager.ACTION_APPWIDGET_CONFIGURE).setData(Uri.parse("karen-widget://$id/config"))
            .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    var widgetId = AppWidgetManager.INVALID_APPWIDGET_ID; private set
    var cfg = KarenWidgetCore.Config(); private set
    private lateinit var preview: FrameLayout
    private lateinit var alphaLabel: TextView
    private val quickBoxes = LinkedHashMap<String, CheckBox>()

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        widgetId = intent?.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID) ?: AppWidgetManager.INVALID_APPWIDGET_ID
        // back / cancel keeps the widget with its current (or default) look — never removes a widget he just placed
        setResult(RESULT_OK, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId))
        if (widgetId == AppWidgetManager.INVALID_APPWIDGET_ID) { finish(); return }
        cfg = KarenWidgetPrefs.load(this, widgetId)
        setContentView(ui())
        refreshPreview()
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun h(t: String) = TextView(this).apply { text = t; textSize = 15f; typeface = Typeface.DEFAULT_BOLD; setPadding(0, dp(18), 0, dp(6)) }

    private fun ui(): View {
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(20), dp(20), dp(20), dp(28)) }
        col.addView(TextView(this).apply { text = "Karen widget settings"; textSize = 20f; typeface = Typeface.DEFAULT_BOLD })
        preview = FrameLayout(this).apply { setBackgroundColor(0xFF33506E.toInt()); setPadding(dp(10), dp(10), dp(10), dp(10)) }
        col.addView(preview, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(150)).apply { topMargin = dp(12) })

        alphaLabel = h("Transparency: ${cfg.transparency}%")
        col.addView(alphaLabel)
        col.addView(SeekBar(this).apply { max = 100; progress = cfg.transparency; tag = "kw_alpha"
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar?, p: Int, fromUser: Boolean) { set(cfg.copy(transparency = p)); alphaLabel.text = "Transparency: $p%" }
                override fun onStartTrackingTouch(s: SeekBar?) {}
                override fun onStopTrackingTouch(s: SeekBar?) {}
            }) })

        col.addView(h("Theme"))
        col.addView(radios(KarenWidgetCore.Theme.values().map { it.label to it.id }, cfg.theme.id) { id -> set(cfg.copy(theme = KarenWidgetCore.Theme.of(id))) })
        col.addView(h("Kone (corner)"))
        col.addView(radios(KarenWidgetCore.RADII.map { (if (it == 0) "Seedha" else "${it}dp") to it.toString() }, cfg.radiusDp.toString()) { id -> set(cfg.copy(radiusDp = id.toInt())) })
        col.addView(h("Text size"))
        col.addView(radios(listOf("Chhota" to "small", "Normal" to "medium", "Bada" to "large"), cfg.textSize) { id -> set(cfg.copy(textSize = id)) })

        col.addView(h("Kya dikhe"))
        col.addView(check("Last jawab", cfg.showAnswer) { set(cfg.copy(showAnswer = it)) })
        col.addView(check("Quick buttons", cfg.showQuick) { set(cfg.copy(showQuick = it)) })
        col.addView(check("Mausam / news line", cfg.showInfo) { set(cfg.copy(showInfo = it)) })

        col.addView(h("Quick buttons (max ${KarenWidgetCore.MAX_QUICK})"))
        KarenWidgetCore.QUICK.forEach { q ->
            val box = check(q.label, q.id in cfg.quick) { on ->
                val now = cfg.quick.toMutableList()
                if (on && q.id !in now) { if (now.size >= KarenWidgetCore.MAX_QUICK) { quickBoxes[q.id]?.isChecked = false; Toast.makeText(this, "Sirf ${KarenWidgetCore.MAX_QUICK} buttons aate hain", Toast.LENGTH_SHORT).show(); return@check }; now.add(q.id) }
                if (!on) now.remove(q.id)
                set(cfg.copy(quick = now))
            }
            quickBoxes[q.id] = box; col.addView(box)
        }
        col.addView(TextView(this).apply { text = "💾 Save"; tag = "kw_save"; gravity = Gravity.CENTER; textSize = 16f; setTextColor(Color.WHITE); setPadding(0, dp(14), 0, dp(14))
            background = GradientDrawable().apply { setColor(0xFF2979FF.toInt()); cornerRadius = dp(24).toFloat() }
            setOnClickListener { saveAndClose() } }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(22) })
        return ScrollView(this).apply { addView(col) }
    }

    private fun radios(items: List<Pair<String, String>>, sel: String, on: (String) -> Unit): RadioGroup = RadioGroup(this).apply {
        orientation = RadioGroup.HORIZONTAL
        items.forEach { (label, key) -> addView(RadioButton(this@KarenWidgetConfigActivity).apply { text = label; tag = "kw_opt_$key"; id = View.generateViewId(); isChecked = key == sel; setOnCheckedChangeListener { _, c -> if (c) on(key) } }) }
    }
    private fun check(label: String, on: Boolean, cb: (Boolean) -> Unit) = CheckBox(this).apply { text = label; isChecked = on; setOnCheckedChangeListener { _, c -> cb(c) } }

    fun set(c: KarenWidgetCore.Config) { cfg = c.copy(transparency = c.transparency.coerceIn(0, 100)); refreshPreview() }

    private fun refreshPreview() {
        try {
            KarenWidgetPrefs.save(this, widgetId, cfg)   // live: the real widget follows while he slides
            preview.removeAllViews()
            preview.addView(KarenWidgetViews.build(this, widgetId, isMini()).apply(this, preview))
            HfWidget.updateAll(this)
        } catch (e: Throwable) { Err.log("KarenWidget", e) }
    }

    private fun isMini(): Boolean = try { AppWidgetManager.getInstance(this).getAppWidgetInfo(widgetId)?.provider?.className == HfWidgetMini::class.java.name } catch (_: Throwable) { false }

    fun saveAndClose() {
        KarenWidgetPrefs.save(this, widgetId, cfg.normalized())
        HfWidget.updateAll(this)
        setResult(RESULT_OK, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId))
        Toast.makeText(this, "Widget update ho gaya ✓", Toast.LENGTH_SHORT).show()
        finish()
    }
}
