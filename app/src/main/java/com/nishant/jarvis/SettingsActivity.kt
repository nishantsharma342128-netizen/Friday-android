package com.nishant.jarvis

import android.app.Activity
import android.app.AlertDialog
import android.app.StatusBarManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.Icon
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.speech.tts.TextToSpeech
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast

/**
 * v1.55 Settings (his Nov 1 1:58 PM redesign): every entry point opens the TOP page — exactly 4 big cards: JARVIS, FRIDAY, EDITH,
 * More settings. A persona card opens only that AI's settings + features; More settings holds everything no AI runs. One page per
 * screen (back = previous page). The tree itself is [SettingsTree] (pure, tested: nothing appears twice).
 */
class SettingsActivity : Activity() {
    companion object {
        const val EXTRA_PAGE = "page"
        fun page(ctx: Context, id: String): Intent = Intent(ctx, SettingsActivity::class.java).putExtra(EXTRA_PAGE, id)
    }

    private lateinit var body: LinearLayout
    private var pageId = SettingsTree.TOP
    private var nameF: EditText? = null
    private var modelF: EditText? = null
    private var cityF: EditText? = null
    private var emailF: EditText? = null
    private var waF: EditText? = null
    private var wakeBox: LinearLayout? = null
    private var wakeSig = ""
    private val statusTick = object : Runnable {
        override fun run() { renderWakeStatus(); wakeBox?.postDelayed(this, 1500) }
    }
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var voiceFor = Persona.JARVIS
    private var voiceList: LinearLayout? = null
    private var results: LinearLayout? = null
    private var cardsBox: LinearLayout? = null

    private fun dp(v: Int) = UiKit.dp(this, v)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // old focus=key entry: the Gemini key is in AI Brain (v1.53)
        if (intent.getStringExtra("focus") == "key") { KeyHome.open(this, "gemini"); finish(); return }
        pageId = SettingsTree.pageFor(intent.getStringExtra(EXTRA_PAGE) ?: "")
            ?: intent.getStringExtra(EXTRA_PAGE)?.takeIf { SettingsTree.page(it) != null } ?: SettingsTree.TOP
        val (root, c, _) = UiKit.screen(this)
        body = c
        setContentView(root)
        Perms.applyInsets(root)
        val p = SettingsTree.page(pageId)!!
        c.addView(UiKit.appBar(this, (if (p.id == SettingsTree.TOP) "" else p.emoji + " ") + p.title, { finish() }))
        if (p.help.isNotBlank()) c.addView(UiKit.helper(this, p.help).apply { setPadding(dp(2), 0, 0, dp(6)) })
        if (p.id == SettingsTree.TOP) renderTop() else renderPage(p)
    }

    // ------------------------------------------------------------------ top: 4 cards + search
    private fun personaColor(id: String): Int = when (id) {
        SettingsTree.JARVIS -> Persona.customColor(Persona.JARVIS) ?: Color.rgb(0, 229, 255)
        SettingsTree.FRIDAY -> Persona.customColor(Persona.FRIDAY) ?: Color.rgb(255, 138, 61)
        SettingsTree.EDITH -> Persona.customColor(Persona.EDITH) ?: Color.rgb(168, 85, 247)
        else -> UiKit.DIM
    }

    private fun renderTop() {
        val search = UiKit.field(this, "🔍 Dhoondo: awaaz, key, alarm, captions…", "")
        body.addView(search)
        results = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        cardsBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        for (r in SettingsTree.CARDS) cardsBox!!.addView(card(r))
        // "Haal hi mein khola" (was on the old Saare features list): small chips under the 4 cards, only when there are some
        val recent = HubRecent.get(this).mapNotNull { FeatureHub.byId(it) }.filter { it.section != FeatureHub.Section.SETTINGS }
        if (recent.isNotEmpty()) cardsBox!!.addView(LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; layoutParams = UiKit.lp(context, 4)
            addView(UiKit.helper(context, "🕘 Haal hi mein khola"))
            addView(UiKit.chips(context, recent.map { f -> UiKit.chip(context, f.emoji + " " + f.title).apply { minHeight = dp(44); contentDescription = "recent:" + f.id; setOnClickListener { HomeNav.openFeature(this@SettingsActivity, f) } } as View })) })
        body.addView(cardsBox); body.addView(results)
        search.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: Editable?) { renderSearch(s?.toString().orEmpty()) }
        })
        body.addView(UiKit.helper(this, "\nJARVIS v" + (try { packageManager.getPackageInfo(packageName, 0).versionName } catch (_: Exception) { "1" }) + " • made for ${Prefs.userName}").apply { gravity = Gravity.CENTER })
    }

    private fun card(r: SettingsTree.Row): View {
        val col = personaColor(r.id)
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; minimumHeight = dp(104)
            setPadding(dp(16), dp(14), dp(14), dp(14)); background = UiKit.bg(context, UiKit.SURFACE, 22, col, 2f)
            isClickable = true; contentDescription = r.title; layoutParams = UiKit.lp(context, 12)
            setOnClickListener { open(r) }
        }
        box.addView(UiKit.text(this, r.emoji, 34f).apply { gravity = Gravity.CENTER }, LinearLayout.LayoutParams(dp(56), dp(56)))
        val t = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(12), 0, dp(6), 0) }
        t.addView(UiKit.text(this, r.title, 22f, if (r.id == SettingsTree.MORE) UiKit.TEXT else col, black = true))
        t.addView(UiKit.text(this, r.help, 14f, UiKit.DIM))
        box.addView(t, LinearLayout.LayoutParams(0, -2, 1f))
        box.addView(UiKit.text(this, "›", 28f, col, bold = true))
        return box
    }

    private fun renderSearch(q: String) {
        val res = results ?: return
        res.removeAllViews()
        val hits = SettingsTree.search(q)
        cardsBox?.visibility = if (q.isBlank()) View.VISIBLE else View.GONE
        if (q.isBlank()) return
        if (hits.isEmpty()) { res.addView(UiKit.helper(this, "Kuch nahi mila. Upar ke 4 cards mein dekho.").apply { setPadding(0, dp(12), 0, 0) }); return }
        for ((p, r) in hits.take(12)) res.addView(navRow(r, "${p.emoji} ${p.title}") { if (r.kind == SettingsTree.Kind.INLINE) startActivity(page(this, p.id)) else open(r) })
    }

    // ------------------------------------------------------------------ a page
    private fun renderPage(p: SettingsTree.Page) {
        for (s in p.sections) {
            if (s.title.isNotBlank()) body.addView(UiKit.section(this, s.title))
            for (r in s.rows) body.addView(if (r.kind == SettingsTree.Kind.INLINE) inline(r) else navRow(r, r.tech.takeIf { it.isNotBlank() }) { open(r) })
        }
        if (p.id == SettingsTree.MORE) body.addView(UiKit.helper(this, "Coding, Editing, Phone Control aur 3D ke features apne apne tab mein hain (Settings ke upar).").apply { setPadding(0, dp(14), 0, 0) })
    }

    /** Big plain row: emoji · title · one-line helper (+ small grey technical line) · ›. */
    private fun navRow(r: SettingsTree.Row, small: String?, onClick: () -> Unit): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; minimumHeight = dp(68)
            setPadding(dp(14), dp(10), dp(12), dp(10)); background = UiKit.bg(context, UiKit.SURFACE, 18, UiKit.STROKE, 1f)
            isClickable = true; contentDescription = r.title; layoutParams = UiKit.lp(context, 8)
            setOnClickListener { onClick() }
        }
        row.addView(UiKit.text(this, r.emoji, 22f).apply { gravity = Gravity.CENTER }, LinearLayout.LayoutParams(dp(40), -2))
        val t = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(8), 0, dp(6), 0) }
        t.addView(UiKit.text(this, r.title, 17f, UiKit.TEXT, bold = true))
        t.addView(UiKit.text(this, r.help, 14f, UiKit.DIM))
        if (!small.isNullOrBlank()) t.addView(UiKit.text(this, small, 12f, Color.rgb(120, 128, 140)))
        row.addView(t, LinearLayout.LayoutParams(0, -2, 1f))
        row.addView(UiKit.text(this, "›", 24f, UiKit.ACCENT, bold = true))
        return row
    }

    private fun open(r: SettingsTree.Row) {
        try {
            when (r.kind) {
                SettingsTree.Kind.PAGE -> startActivity(page(this, r.target))
                SettingsTree.Kind.DEST -> when (r.target) {
                    "editor_style" -> startActivity(Intent(this, AutoEditActivity::class.java))
                    "repo_ai" -> startActivity(Intent(this, RepoAiActivity::class.java))
                    "auto_manage" -> startActivity(Intent(this, AutoManageActivity::class.java))
                    "idea_lab" -> startActivity(Intent(this, IdeaPlanActivity::class.java))
                    else -> {
                        val f = FeatureHub.byId(r.target)
                        val ok = if (f != null && f.section != FeatureHub.Section.SETTINGS) HomeNav.openFeature(this, f)
                            else HomeNav.intent(this, r.target)?.let { startActivity(it); true } ?: false
                        if (!ok) toast("Ye screen abhi nahi khuli")
                    }
                }
                SettingsTree.Kind.INLINE -> {}
            }
        } catch (e: Exception) { toast("Nahi khula: ${e.message?.take(40)}") }
    }

    // ------------------------------------------------------------------ inline controls (each lives ONLY here)
    private fun inline(r: SettingsTree.Row): View = when (r.id) {
        "risk_mode" -> LinearLayout(this).apply { orientation = LinearLayout.VERTICAL
            addView(RiskUi.settingsRow(this@SettingsActivity), LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
            addView(UiKit.toggleRow(this@SettingsActivity, "📞", "\"Har baar\" mein call se pehle poocho", "Sirf Har baar mode mein chalta hai (Kam = seedha call)", Prefs.confirmCalls) { Prefs.confirmCalls = it }) }
        "wa_autosend" -> UiKit.toggleRow(this, r.emoji, r.title, r.help + " (Screen control chahiye)", Prefs.autoSendWhatsApp) { Prefs.autoSendWhatsApp = it }
        "my_contact" -> group(r, Prefs.myEmail.ifBlank { "Nahi daala" }) { box ->
            emailF = UiKit.field(this, "aapka@gmail.com", Prefs.myEmail).apply { inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS }
            waF = UiKit.field(this, "98XXXXXXXX", Prefs.myWhatsApp).apply { inputType = android.text.InputType.TYPE_CLASS_PHONE }
            box.addView(emailF); box.addView(waF) }
        "city" -> group(r, Prefs.city.ifBlank { "Nahi daala" }) { box -> cityF = UiKit.field(this, "e.g. Lucknow", Prefs.city); box.addView(cityF) }
        "web_search" -> UiKit.toggleRow(this, r.emoji, r.title, r.help, Prefs.webSearch) { Prefs.webSearch = it }
        "clear_context" -> UiKit.valueRow(this, r.emoji, r.title, r.help, "Saaf karo") { Gemini.clear(); toast("Chat saaf ✓ (yaadein safe hain)") }
        "editor_pro" -> group(r, listOf(Prefs.v163Broll, Prefs.v163Trans, Prefs.v163Shadow, Prefs.v163Tight).count { it }.let { "$it/4 ON" }) { box ->
            // v1.63: the four real-editor switches in ONE place (FRIDAY › Editing); B-roll needs his Pixabay key (AI Brain)
            box.addView(UiKit.toggleRow(this, "🎞️", "Auto B-roll (Pixabay)", if (Prefs.pixabayKey.isBlank()) "Pixabay key nahi — AI Brain mein daalo (free)" else "Jo bologe us word ki 1–2.5 sec clip, awaaz chalti rahegi", Prefs.v163Broll) { Prefs.v163Broll = it })
            if (Prefs.pixabayKey.isBlank()) box.addView(UiKit.ghost(this, "🔑 Pixabay key daalo") { KeyHome.open(this, "pixabay") }.apply { tag = "v163_pixabay_key" })
            box.addView(UiKit.toggleRow(this, "🔀", "Transitions + whoosh", "Push / whip / zoom — har cut pe nahi, sirf jahan jachta hai", Prefs.v163Trans) { Prefs.v163Trans = it })
            box.addView(UiKit.toggleRow(this, "🌑", "Neeche shadow", "Tumhari bottom shadow, captions ke neeche (har edit mein)", Prefs.v163Shadow) { Prefs.v163Shadow = it })
            box.addView(UiKit.toggleRow(this, "✂️", "Tight cuts", "Chhoti khamoshi (¼ sec+) aur umm/aaa bhi kaato", Prefs.v163Tight) { Prefs.v163Tight = it })
        }
        "editor_export" -> UiKit.valueRow(this, r.emoji, r.title, r.help, exportLabel(Prefs.exportHeight)) {
            val opts = listOf(0, 720, 1080)
            AlertDialog.Builder(this).setTitle(r.title).setItems(opts.map { exportLabel(it) }.toTypedArray()) { _, k -> Prefs.exportHeight = opts[k]; recreate() }.show() }
        "edith_model" -> UiKit.valueRow(this, r.emoji, r.title, r.help + "\n" + r.tech + ": " + Prefs.edithModel, if (Prefs.edithModel == "auto") "Auto" else "Badla") {
            AlertDialog.Builder(this).setTitle("Friday ka dimaag").setItems(EdithGen.CHOICES.map { it.second }.toTypedArray()) { _, k -> Prefs.edithModel = EdithGen.CHOICES[k].first; recreate() }.show() }
        "auto_route" -> UiKit.toggleRow(this, r.emoji, r.title, r.help, Prefs.autoRoute) { Prefs.autoRoute = it }
        "speech_lang" -> UiKit.valueRow(this, r.emoji, r.title, r.help, when (Prefs.replyStyle) { "hindi" -> "हिंदी"; "english" -> "English"; else -> "Hinglish" }) {
            val o = listOf("hinglish" to "Hinglish (Roman)", "hindi" to "Hindi (देवनागरी)", "english" to "English")
            AlertDialog.Builder(this).setTitle(r.title).setItems(o.map { it.second }.toTypedArray()) { _, k ->
                Prefs.replyStyle = o[k].first; Prefs.speechLang = if (o[k].first == "english") "en-US" else if (o[k].first == "hindi") "hi-IN" else "en-IN"
                Assistant.reloadVoice(); recreate() }.show() }
        "name" -> group(r, Prefs.userName) { box -> nameF = UiKit.field(this, "Nishant", Prefs.userName); box.addView(nameF) }
        // ---- voice page
        "gemini_voice" -> geminiVoiceBlock(r)
        // v0.8.0: barge-in (Friday stops talking when he starts speaking)
        "barge_in" -> UiKit.toggleRow(this, r.emoji, r.title, r.help, Prefs.bargeIn) { Prefs.bargeIn = it; toast(if (it) "✋ Bolte waqt rukegi" else "Poora bolegi") }
        // v0.8.0: Gemini Live voice input on/off (default ON; OFF = phone recognizer only)
        "live_voice" -> UiKit.toggleRow(this, r.emoji, r.title, r.help + if (Prefs.apiKey.isBlank()) " (Gemini key chahiye: AI Brain)" else "", GeminiLiveInput.isOn(this)) { GeminiLiveInput.setOn(this, it); toast(if (it) "🎙️ Live voice ON" else "Live voice OFF — phone recognizer") }
        // v0.8.0: Mobile Control switches (Phone Control)
        "mc_flashlight", "mc_brightness", "mc_volume", "mc_apps", "mc_wa_send", "mc_wa_call", "mc_reminders" -> {
            val k = r.id.removePrefix("mc_")
            UiKit.toggleRow(this, r.emoji, r.title, r.help, Prefs.mcOn(k)) { Prefs.setMc(k, it) } }
        // v0.8.0: YouTube Data API key box (stored in the phone's private prefs, same as the other keys)
        "youtube_key" -> youtubeKeyBox(r)
        "phone_actions_list" -> LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; layoutParams = UiKit.lp(context, 10)
            addView(UiKit.label(context, "${r.emoji}  ${r.title}")); for (line in PhoneV08.LIST_LINES) addView(UiKit.helper(context, line)) }
        "voice_picker" -> voicePicker()
        "voice_speed" -> LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; layoutParams = UiKit.lp(context, 10)
            addView(UiKit.label(context, "${r.emoji}  ${r.title}")); addView(seek("Speed", Prefs.naturalSpeed, 0.7f, 1.4f) { Prefs.naturalSpeed = it }) }
        "voice_offline" -> offlineVoices(r)
        // ---- character page
        "char_look" -> characterBlock(look = true)
        "char_tone" -> characterBlock(look = false)
        "call_boss" -> UiKit.toggleRow(this, r.emoji, r.title, r.help, Prefs.callBoss) { Prefs.callBoss = it }
        // ---- wake page
        "wake_word" -> UiKit.toggleRow(this, r.emoji, r.title, r.help, Prefs.wakeWord) { Prefs.wakeWord = it; JarvisService.refresh(this) }
        "wake_status" -> LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; layoutParams = UiKit.lp(context, 10)
            addView(UiKit.label(context, "${r.emoji}  ${r.title}")); addView(UiKit.helper(context, r.help))
            wakeBox = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }; addView(wakeBox) }
        "offline_wake" -> UiKit.toggleRow(this, r.emoji, r.title, r.help, Prefs.onDeviceWake) { Prefs.onDeviceWake = it }
        "listen_open" -> UiKit.toggleRow(this, r.emoji, r.title, r.help, Prefs.listenOnOpen) { Prefs.listenOnOpen = it }
        "no_beep" -> UiKit.toggleRow(this, r.emoji, r.title, r.help, Prefs.noBeep) { Prefs.noBeep = it }
        // ---- overlay page
        "bubble" -> UiKit.toggleRow(this, r.emoji, r.title, r.help, Prefs.bubble) {
            Prefs.bubble = it
            if (it) Prefs.hudDot = false   // v1.57.3: only ONE JARVIS button — the bubble replaces the edge dot
            if (it && !Settings.canDrawOverlays(this)) startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
            JarvisService.refresh(this) }
        "assist_caption" -> UiKit.toggleRow(this, r.emoji, r.title, r.help, Prefs.assistCaption) { Prefs.assistCaption = it }
        "keep_screen" -> UiKit.toggleRow(this, r.emoji, r.title, r.help, Prefs.keepScreenOn) { Prefs.keepScreenOn = it }
        // ---- advanced page
        "default_assistant" -> UiKit.valueRow(this, r.emoji, r.title, r.help, "Kholo") { openAssistantSettings() }
        "shortcut" -> UiKit.valueRow(this, r.emoji, r.title, r.help, "Lagao") { pinShortcut() }
        "tile" -> UiKit.valueRow(this, r.emoji, r.title, r.help, "Lagao") { addTile() }
        "phone_voice" -> group(r, Prefs.voiceName.ifBlank { "Auto" }) { box ->
            box.addView(UiKit.ghost(this, "Engine: " + (Assistant.engines().firstOrNull { it.first == Prefs.ttsEngine }?.second ?: "Phone default")) { chooseEngine() })
            box.addView(seek("Phone awaaz ki speed", Prefs.speechRate, 0.5f, 1.8f) { Prefs.speechRate = it })
            box.addView(seek("Pitch (kam = bhaari)", Prefs.pitch, 0.5f, 1.5f) { Prefs.pitch = it }) }
        "ai_model" -> group(r, Prefs.model.ifBlank { "Default" }) { box ->
            box.addView(UiKit.helper(this, r.tech + " (khaali = default ${Prefs.DEFAULT_MODEL}, fail ho to agla khud)"))
            modelF = UiKit.field(this, Prefs.DEFAULT_MODEL, Prefs.model); box.addView(modelF) }
        else -> UiKit.helper(this, r.title)
    }

    private fun exportLabel(h: Int) = when (h) { 720 -> "720p (tez)"; 1080 -> "1080p (saaf)"; else -> "Auto" }

    /** A row that opens its small form below it (fields are saved on leaving the page). */
    private fun group(r: SettingsTree.Row, value: String, build: (LinearLayout) -> Unit): View {
        val wrap = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val inner = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; visibility = View.GONE; setPadding(dp(6), 0, dp(6), dp(8)) }
        build(inner)
        wrap.addView(UiKit.valueRow(this, r.emoji, r.title, r.help, value.take(18)) { inner.visibility = if (inner.visibility == View.VISIBLE) View.GONE else View.VISIBLE })
        wrap.addView(inner)
        return wrap
    }

    // ------------------------------------------------------------------ v0.8.0 YouTube Automation: API key box (saved in Prefs.youtubeKey, shown masked)
    private fun youtubeKeyBox(r: SettingsTree.Row): View {
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; layoutParams = UiKit.lp(context, 10); tag = "youtube_key_box"
            background = UiKit.bg(context, UiKit.SURFACE, 18, UiKit.ACCENT, 1.5f); setPadding(dp(10), dp(8), dp(10), dp(10)) }
        val cur = Prefs.youtubeKey
        box.addView(UiKit.label(this, "${r.emoji}  ${r.title}"))
        box.addView(UiKit.helper(this, r.help))
        box.addView(UiKit.helper(this, if (cur.isBlank()) "Status: key khaali hai" else "Status: key saved ✓ (" + KeyHome.mask(cur) + ")").apply { tag = "youtube_key_status" })
        val f = UiKit.field(this, "YouTube API key yahan paste karo", "", password = true).apply { tag = "youtube_key_field" }
        box.addView(f, UiKit.lp(this, 6))
        box.addView(UiKit.primary(this, "Save key") {
            val v = f.text.toString().trim()
            if (v.isBlank()) { toast("Key khaali hai"); return@primary }
            Prefs.youtubeKey = v; f.setText(""); toast("YouTube key saved ✓"); recreate() })
        return box
    }

    // ------------------------------------------------------------------ v1.57 Gemini awaaz: switch + ▶ per persona + status + cache saaf (all in ONE place)
    private fun geminiVoiceBlock(r: SettingsTree.Row): View {
        val wrap = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; tag = "gemini_voice_block"; layoutParams = UiKit.lp(context, 10)
            background = UiKit.bg(context, UiKit.SURFACE, 18, UiKit.ACCENT, 1.5f); setPadding(dp(10), dp(8), dp(10), dp(10)) }
        val hasKey = GeminiVoice.hasKey()
        wrap.addView(UiKit.toggleRow(this, r.emoji, r.title, r.help, GeminiVoice.switchValue(this) && hasKey) { on ->
            if (on && !GeminiVoice.hasKey()) { toast("Pehle AI Brain mein Gemini key daalo"); recreate(); return@toggleRow }
            GeminiVoice.setOn(this, on); Assistant.stopSpeaking(); toast(if (on) "✨ Gemini awaaz ON" else "Purani awaaz ON") }.apply { tag = "gemini_switch" })
        if (!hasKey) wrap.addView(UiKit.text(this, "🔑 Gemini key nahi hai — More settings › API keys (AI Brain) mein daalo, phir ye apne aap ON", 14f, UiKit.ACCENT).apply { tag = "gemini_nokey" })
        val status = UiKit.helper(this, GeminiVoice.status(this)).apply { tag = "gemini_status" }
        wrap.addView(status)
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, dp(8), 0, dp(4)) }
        for (pv in GeminiVoiceCore.VOICES) {
            val col = personaColor(pv.persona)
            row.addView(UiKit.text(this, "▶ ${pv.label}\n${pv.voice}", 14f, col, bold = true).apply {
                gravity = Gravity.CENTER; minHeight = dp(56); background = UiKit.bg(context, UiKit.SURFACE, 18, col, 1.5f); tag = "gemini_play:${pv.persona}"
                contentDescription = "${pv.label} ki Gemini awaaz suno (${pv.voice})"
                setOnClickListener {
                    if (!GeminiVoice.hasKey()) { toast("Pehle AI Brain mein Gemini key daalo"); return@setOnClickListener }
                    toast("▶ ${pv.label} · ${pv.voice}…")
                    GeminiVoice.preview(this@SettingsActivity, pv.persona) { why -> runOnUiThread { if (why.isNotBlank()) toast("Gemini awaaz nahi chali: $why") else status.text = GeminiVoice.status(this@SettingsActivity) } }
                }
            }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = dp(6) })
        }
        wrap.addView(row)
        // v1.63: each AI's Gemini voice is picked in ONE place (Awaaz chuno, below — 30 Gemini voices with ▶ samples)
        wrap.addView(UiKit.helper(this, "Har AI ki Gemini awaaz badlo: neeche \"Awaaz chuno\" › Friday › ✨ Gemini awaazein (30, ▶ sample)."))
        wrap.addView(UiKit.ghost(this, "🧹 Voice cache saaf karo") {
            val n = GeminiVoice.clearCache(this); status.text = GeminiVoice.status(this)
            toast("Voice cache saaf ✓ (${GeminiVoiceCore.mb(n)} khaali)") }.apply { tag = "gemini_cache_clear" })
        wrap.addView(UiKit.helper(this, "Har nayi line pehli baar Gemini se (~1 sec), phir phone mein save (max 30 MB, purani khud hatengi). Gemini limit khatam / net nahi / 4 sec mein awaaz nahi → neeche chuni hui purani awaaz. Custom AI aur dusri bhasha pehle jaisi."))
        return wrap
    }

    // ------------------------------------------------------------------ voice picker: ▶ = only listen, "Chuno" = select
    private fun selectedVoice(p: String) = when (p) { Persona.FRIDAY -> Prefs.fridayVoice; Persona.EDITH -> Prefs.edithVoice; else -> Prefs.naturalVoice }

    private fun voicePicker(): View {
        val wrap = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        wrap.addView(UiKit.toggleRow(this, "✨", "Online natural awaaz", "OFF = hamesha phone ki awaaz (bina internet)", Prefs.voiceMode == "natural") { Prefs.voiceMode = if (it) "natural" else "phone"; Assistant.stopSpeaking() })
        val tabs = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, dp(10), 0, dp(4)) }
        voiceList = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        fun tabsRender() {
            tabs.removeAllViews()
            for ((p, label) in listOf(Persona.JARVIS to "Friday")) {
                val sel = voiceFor == p; val col = personaColor(p)
                tabs.addView(UiKit.text(this, label, 15f, if (sel) Color.BLACK else col, bold = true).apply {
                    gravity = Gravity.CENTER; minHeight = dp(48); background = UiKit.bg(context, if (sel) col else UiKit.SURFACE, 24, col, 1.5f)
                    contentDescription = "$label ki awaaz"; setOnClickListener { voiceFor = p; tabsRender(); renderVoices() }
                }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = dp(6) })
            }
        }
        tabsRender()
        wrap.addView(tabs)
        wrap.addView(UiKit.helper(this, "▶ = sirf suno (kuch nahi badlega) · \"Chuno\" = ye awaaz lag jaayegi. Online awaazein free hain, bas internet chahiye."))
        wrap.addView(voiceList)
        renderVoices()
        return wrap
    }

    private fun renderVoices() {
        val l = voiceList ?: return
        l.removeAllViews()
        l.addView(V163VoicePicker.build(this, voiceFor))      // v1.63: the persona's live Gemini voice (30, ▶ samples) on top
        l.addView(UiKit.section(this, "🌐 Backup awaaz (Gemini na chale to)"))
        val cur = selectedVoice(voiceFor)
        for (g in VoiceCatalog.GROUPS) {
            val vs = VoiceCatalog.ALL.filter { it.group == g }
            if (vs.isEmpty()) continue
            l.addView(UiKit.section(this, g))
            for (v in vs) l.addView(voiceRow(v.id, (if (v.male) "👨 " else "👩 ") + v.name, v.note, v.id == cur, cloud = true,
                play = { playCloud(v.id) }, choose = { chooseVoice(v.id) }))
        }
    }

    private fun voiceRow(id: String, title: String, note: String, sel: Boolean, cloud: Boolean, play: () -> Unit, choose: () -> Unit): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; minimumHeight = dp(64)
            setPadding(dp(12), dp(6), dp(8), dp(6)); background = UiKit.bg(context, UiKit.SURFACE, 16, if (sel) UiKit.ACCENT else UiKit.STROKE, if (sel) 2.5f else 1f)
            layoutParams = UiKit.lp(context, 8); contentDescription = title; tag = "voice:$id"
        }
        row.addView(UiKit.text(this, "▶", 18f, UiKit.ON_ACCENT, bold = true).apply {
            gravity = Gravity.CENTER; background = UiKit.bg(context, UiKit.ACCENT, 24); contentDescription = "Sample suno: $title"; tag = "play"
            setOnClickListener { play() } }, LinearLayout.LayoutParams(dp(48), dp(48)).apply { marginEnd = dp(10) })
        val t = UiKit.text(this, (if (sel) "✓ " else "") + title, 16f, if (sel) UiKit.ACCENT else UiKit.TEXT, bold = true)
        t.append("\n"); t.append(android.text.SpannableString(note + if (cloud) "" else " · bina internet").apply {
            setSpan(android.text.style.ForegroundColorSpan(UiKit.DIM), 0, length, 0); setSpan(android.text.style.RelativeSizeSpan(0.85f), 0, length, 0) })
        row.addView(t, LinearLayout.LayoutParams(0, -2, 1f))
        row.addView(UiKit.text(this, if (sel) "Lagi hai" else "Chuno", 14f, if (sel) UiKit.DIM else UiKit.ACCENT, bold = true).apply {
            gravity = Gravity.CENTER; minWidth = dp(76); minHeight = dp(44); background = UiKit.bg(context, UiKit.SURFACE2, 14); tag = "choose"
            contentDescription = "Chuno: $title"; if (!sel) setOnClickListener { choose() } })
        return row
    }

    private fun boss() = if (Prefs.callBoss) "Boss" else Prefs.userName.ifBlank { "Boss" }

    /** ▶ for an online voice: speaks this AI's sample line in that voice; the selected voice is NOT changed. */
    private fun playCloud(voice: String) {
        Assistant.stopSpeaking(); NaturalVoice.stop(); try { tts?.stop() } catch (_: Throwable) {}
        VoiceSamples.blocked(cloud = true, online = NaturalVoice.online(this))?.let { toast(it); return }
        NaturalVoice.speak(this, "sample", VoiceSamples.line(voiceFor, VoiceCatalog.englishOnly(voice), boss()), object : NaturalVoice.Listener {
            override fun onStart(id: String) {}
            override fun onChunk(id: String, timelineJson: String) {}
            override fun onDone(id: String) {}
            override fun onFail(id: String, unspoken: String) { runOnUiThread { toast("Ye awaaz abhi nahi chali, internet check karo") } }
        }, voice = voice)
    }

    private fun chooseVoice(voice: String) {
        when (voiceFor) { Persona.FRIDAY -> Prefs.fridayVoice = voice; Persona.EDITH -> Prefs.edithVoice = voice; else -> Prefs.naturalVoice = voice }
        Prefs.voiceMode = "natural"
        toast("✓ Awaaz lag gayi")
        renderVoices()
    }

    /** Phone (on-device) voices: ▶ plays offline through a private TTS, "Chuno" sets the phone voice. */
    private fun offlineVoices(r: SettingsTree.Row): View {
        val wrap = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        wrap.addView(UiKit.section(this, r.emoji + " " + r.title))
        wrap.addView(UiKit.helper(this, r.help + " (" + r.tech + ")"))
        val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        wrap.addView(list)
        fun render() {
            list.removeAllViews()
            val vs = try { Assistant.allVoices().filter { !it.isNetworkConnectionRequired }.sortedByDescending { it.locale.language == "hi" }.take(12) } catch (_: Throwable) { emptyList() }
            if (vs.isEmpty()) { list.addView(UiKit.helper(this, "Phone ki awaazein abhi load nahi hui.")); return }
            for (v in vs) list.addView(voiceRow("phone:" + v.name, (if (Assistant.looksMale(v)) "👨 " else "") + v.locale.displayName, v.name, Prefs.voiceName == v.name, cloud = false,
                play = { playOffline(v) }, choose = { Prefs.voiceName = v.name; Assistant.reloadVoice(); toast("✓ Phone awaaz lag gayi"); render() }))
        }
        render()
        return wrap
    }

    private fun playOffline(v: android.speech.tts.Voice) {
        Assistant.stopSpeaking(); NaturalVoice.stop()
        val line = VoiceSamples.line(voiceFor, v.locale.language == "en" && v.locale.country != "IN", boss())
        val t = tts
        if (t != null && ttsReady) { try { t.voice = v; t.speak(line, TextToSpeech.QUEUE_FLUSH, null, "sample") } catch (_: Throwable) { toast("Ye awaaz nahi chali") }; return }
        tts = TextToSpeech(this) { st -> ttsReady = st == TextToSpeech.SUCCESS; if (ttsReady) runOnUiThread { playOffline(v) } else runOnUiThread { toast("Phone ki awaaz nahi mili") } }
    }

    // ------------------------------------------------------------------ character: per AI look + swabhaav
    private fun characterBlock(look: Boolean): View {
        val wrap = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; layoutParams = UiKit.lp(context, 6) }
        wrap.addView(UiKit.section(this, if (look) "🖼️ Look" else "🎭 Swabhaav"))
        wrap.addView(UiKit.helper(this, if (look) "Jab wo AI bolega tab ye dikhega." else "Jawab dene ka tareeka. Kaam wahi rahega."))
        // v0.7.0: ONE Friday personality, in one place. The look / swabhaav is set for all of Friday's modes together.
        run {
            val p = Persona.JARVIS
            val name = "Friday"
            val col = personaColor(p)
            wrap.addView(UiKit.text(this, name, 15f, col, bold = true).apply { setPadding(dp(4), dp(10), 0, dp(4)) })
            val opts = if (look) CharacterStore.LOOKS else CharacterStore.TONES
            val cur = if (look) CharacterStore.look(p) else CharacterStore.tone(p)
            val chips = opts.map { o ->
                UiKit.text(this, o.emoji + " " + o.label, 14f, if (o.id == cur) Color.BLACK else UiKit.TEXT, bold = true).apply {
                    setPadding(dp(14), dp(10), dp(14), dp(10)); minHeight = dp(44)
                    background = UiKit.bg(context, if (o.id == cur) col else UiKit.SURFACE, 22, if (o.id == cur) col else UiKit.STROKE, 1.5f)
                    contentDescription = "$name: ${o.label} — ${o.help}"
                    setOnClickListener {
                        for (q in listOf(Persona.JARVIS, Persona.FRIDAY, Persona.EDITH)) { if (look) CharacterStore.setLook(q, o.id) else CharacterStore.setTone(q, o.id) }
                        toast("$name: ${o.label} ✓ — ${o.help}"); recreate()
                    }
                } as View
            }
            wrap.addView(UiKit.chips(this, chips))
        }
        if (look) wrap.addView(UiKit.ghost(this, "▶ Abhi dikhao (test)") { try { BottomFace.show(this) } catch (_: Throwable) { toast("Overlay permission chahiye") } })
        return wrap
    }

    // ------------------------------------------------------------------ lifecycle
    override fun onResume() {
        super.onResume()
        wakeBox?.let { it.removeCallbacks(statusTick); it.post(statusTick) }
    }

    override fun onPause() {
        wakeBox?.removeCallbacks(statusTick)
        super.onPause()
        save()
        try { NaturalVoice.stop(); tts?.stop() } catch (_: Throwable) {}
    }

    override fun onDestroy() { try { tts?.shutdown() } catch (_: Throwable) {}; tts = null; super.onDestroy() }

    /** Only the fields this page showed are written back (keys are never here — they live in AI Brain). */
    private fun save() {
        nameF?.let { Prefs.userName = it.text.toString().trim().ifBlank { "Nishant" } }
        modelF?.let { Prefs.model = it.text.toString() }
        cityF?.let { Prefs.city = it.text.toString() }
        emailF?.let { Prefs.myEmail = it.text.toString() }
        waF?.let { Prefs.myWhatsApp = it.text.toString() }
    }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()

    /** v1.5: live wake-word status lines, each with its fix-it button. */
    private fun renderWakeStatus() {
        val box = wakeBox ?: return
        val lines = WakeStatus.lines(WakeStatus.collect(this))
        val sig = lines.joinToString("|") { it.text.substringBefore(" (") + it.ok }
        if (sig == wakeSig) return
        wakeSig = sig
        box.removeAllViews()
        for (l in lines) {
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
            val tv = Ui.body(this, l.text, size = 13f)
            tv.setTextColor(if (l.ok) 0xFF7CFFB2.toInt() else 0xFFFF8A80.toInt())
            row.addView(tv, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            if (l.fix != WakeStatus.Fix.NONE) row.addView(Ui.button(this, l.fixLabel) { fixWake(l.fix) })
            box.addView(row)
        }
    }

    private fun fixWake(f: WakeStatus.Fix) {
        try {
            when (f) {
                WakeStatus.Fix.MIC -> requestPermissions(arrayOf(android.Manifest.permission.RECORD_AUDIO), 41)
                WakeStatus.Fix.NOTIFS -> if (Build.VERSION.SDK_INT >= 33) requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 42)
                WakeStatus.Fix.START -> { Prefs.wakeWord = true; if (!JarvisService.start(this)) toast("Pehle mic permission do") else Assistant.wakeUpLoop() }
                WakeStatus.Fix.RETRY -> { Assistant.wakeUpLoop(); JarvisService.refresh(this); toast("Wake loop restart") }
                WakeStatus.Fix.OVERLAY -> startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
                WakeStatus.Fix.BATTERY -> {
                    AlertDialog.Builder(this).setTitle("Battery: Unrestricted").setMessage(WakeStatus.SAMSUNG_BATTERY_STEPS)
                        .setPositiveButton("Kholo") { _, _ ->
                            @Suppress("BatteryLife")
                            try { startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName"))) } catch (_: Exception) { startActivity(Perms.appDetails(this)) }
                        }.setNegativeButton("App info") { _, _ -> startActivity(Perms.appDetails(this)) }.show()
                }
                WakeStatus.Fix.A11Y -> AlertDialog.Builder(this).setTitle("Screen control").setMessage(WakeStatus.A11Y_STEPS)
                    .setPositiveButton("Accessibility kholo") { _, _ -> startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
                    .setNegativeButton("App info") { _, _ -> startActivity(Perms.appDetails(this)) }.show()
                WakeStatus.Fix.RECOGNIZER -> startActivity(Intent(Settings.ACTION_VOICE_INPUT_SETTINGS))
                WakeStatus.Fix.NONE -> {}
            }
        } catch (e: Exception) { toast("Settings nahi khula: ${e.message?.take(40)}") }
        wakeSig = ""
    }

    private fun seek(label: String, value: Float, min: Float, max: Float, onChange: (Float) -> Unit): LinearLayout {
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(0, dp(8), 0, 0) }
        val tv = Ui.body(this, "", size = 13f)
        fun lbl(v: Float) { tv.text = String.format(java.util.Locale.ENGLISH, "%s: %.2f", label, v) }
        lbl(value)
        val sb = SeekBar(this).apply {
            this.max = 100
            progress = (((value - min) / (max - min)) * 100).toInt().coerceIn(0, 100)
            progressTintList = android.content.res.ColorStateList.valueOf(getColor(R.color.cyan))
            thumbTintList = android.content.res.ColorStateList.valueOf(getColor(R.color.cyan))
            minimumHeight = dp(44)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar?, p: Int, fromUser: Boolean) { val v = min + (max - min) * p / 100f; lbl(v); if (fromUser) onChange(v) }
                override fun onStartTrackingTouch(s: SeekBar?) {}
                override fun onStopTrackingTouch(s: SeekBar?) {}
            })
        }
        box.addView(tv); box.addView(sb)
        return box
    }

    private fun chooseEngine() {
        val engines = Assistant.engines()
        if (engines.isEmpty()) { toast("Koi TTS engine nahi mila"); return }
        val labels = (listOf("Phone default") + engines.map { it.second }).toTypedArray()
        AlertDialog.Builder(this).setTitle("Phone awaaz ka engine").setItems(labels) { _, which ->
            Prefs.ttsEngine = if (which == 0) "" else engines[which - 1].first
            Prefs.voiceName = ""
            Assistant.initTts()
        }.show()
    }

    private fun openAssistantSettings() {
        for (a in listOf(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS, Settings.ACTION_VOICE_INPUT_SETTINGS, Settings.ACTION_SETTINGS)) {
            try { startActivity(Intent(a)); toast("\"Digital assistant app\" → Friday chuno"); return } catch (_: Exception) {}
        }
    }

    private fun pinShortcut() {
        val sm = getSystemService(ShortcutManager::class.java)
        if (sm == null || !sm.isRequestPinShortcutSupported) { toast("Launcher shortcut support nahi karta. App icon long-press karo → \"Talk to Friday\"."); return }
        val info = ShortcutInfo.Builder(this, "listen_pin")
            .setShortLabel(getString(R.string.shortcut_listen_short))
            .setLongLabel(getString(R.string.shortcut_listen_long))
            .setIcon(Icon.createWithResource(this, R.mipmap.ic_launcher))
            .setIntent(Intent(this, MainActivity::class.java).setAction(MainActivity.ACTION_LISTEN))
            .build()
        sm.requestPinShortcut(info, null)
    }

    private fun addTile() {
        if (Build.VERSION.SDK_INT >= 33) {
            val sbm = getSystemService(StatusBarManager::class.java)
            sbm?.requestAddTileService(ComponentName(this, JarvisTileService::class.java), "Friday",
                Icon.createWithResource(this, R.drawable.ic_stat_jarvis), mainExecutor) { }
        } else {
            toast("Notification panel neeche kheencho → ✏️ edit → Friday tile add karo")
        }
    }
}
