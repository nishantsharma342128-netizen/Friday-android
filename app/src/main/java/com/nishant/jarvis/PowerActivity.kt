package com.nishant.jarvis

import android.app.Activity
import android.app.AlertDialog
import android.app.WallpaperManager
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.StatFs
import android.provider.Settings
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.CheckBox
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.concurrent.thread

/** v1.14 "⚡ JARVIS Power Pack": one hub + the screens for every new feature (voices, HUD styles, character, gestures, app-lock,
 *  dashboard, reminders, files, wallpaper, greeting, multi-step). Opened from Home, Settings, or by voice. */
class PowerActivity : Activity() {
    companion object {
        const val EXTRA_SCREEN = "screen"; const val EXTRA_ARG = "arg"
        const val S_HUB = "hub"; const val S_VOICES = "voices"; const val S_HUD = "hud"; const val S_CHAR = "char"; const val S_GEST = "gest"
        const val S_LOCK = "lock"; const val S_DASH = "dash"; const val S_REMIND = "remind"; const val S_FILES = "files"; const val S_WALL = "wall"
        const val S_GREET = "greet"; const val S_CHAIN = "chain"; const val S_VIDEOS = "videos"
        val HUB = listOf(
            Triple(S_VIDEOS, "🎬", "Meri Videos" to "Friday ki saari edited videos: play, share, YouTube, re-edit"),
            Triple(S_CHAIN, "⛓️", "Multi-step commands" to "\"Instagram kholo aur screenshot lo\" — ek baar mein kai kaam"),
            Triple(S_CHAR, "🧍", "Character mode" to "Full-body Friday, lip-sync + gestures"),
            Triple(S_VOICES, "🗣️", "36 voices" to "Hindi, Hinglish, Boss, Deep, Cute… ▶ sun ke chuno"),
            Triple(S_GREET, "👋", "Wake-up greeting" to "\"Good morning Boss…\" apne words mein"),
            Triple(S_HUD, "🌀", "16 HUD styles" to "Arc reactor, radar, galaxy, code rain… size + position"),
            Triple(S_GEST, "👏", "Clap + shake actions" to "Double clap / shake → torch, screenshot, app, call… (39 actions)"),
            Triple(S_DASH, "📊", "Live dashboard" to "RAM, storage, battery, temp, network, notifications, quick toggles"),
            Triple(S_LOCK, "🔒", "Voice app-lock" to "Apps ko passphrase / PIN / fingerprint se lock karo"),
            Triple(S_REMIND, "💧", "Health reminders" to "Paani, eye break, posture, custom"),
            Triple(S_FILES, "📁", "Files by voice" to "Downloads, search, open, share, delete"),
            Triple(S_WALL, "🖼️", "Wallpaper" to "AI unique, live, 3D ya Friday HUD"),
        )
        /** v1.33: the hub shows only phone-power cards; the rest have ONE home entry each now (voices/greeting → Awaaz, HUD/character → Look, …). */
        val HUB_SHOWN = setOf(S_DASH, S_LOCK, S_FILES, S_REMIND)   // v1.55: gestures → Settings › More › Jagana
        /** v1.33: superseded Power screens → the merged screen (old v1.14 wallpaper → v1.31 Wallpaper, chain preview → Multi-step kaam). */
        val REDIRECT = mapOf(S_WALL to "wallpaper", S_CHAIN to "agent")
    }
    private lateinit var body: LinearLayout
    private lateinit var foot: LinearLayout
    private var screen = S_HUB
    private val ticks = ArrayList<Runnable>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Prefs.init(this); PowerPack.init(this)
        val (root, c, f) = UiKit.screen(this)
        body = c; foot = f
        setContentView(root); Perms.applyInsets(root)
        show(intent.getStringExtra(EXTRA_SCREEN) ?: S_HUB, intent.getStringExtra(EXTRA_ARG) ?: "")
    }

    override fun onNewIntent(i: Intent) { super.onNewIntent(i); show(i.getStringExtra(EXTRA_SCREEN) ?: S_HUB, i.getStringExtra(EXTRA_ARG) ?: "") }

    @Deprecated("hub back") override fun onBackPressed() { if (screen != S_HUB && intent.getStringExtra(EXTRA_SCREEN).let { it == null || it == S_HUB }) show(S_HUB, "") else super.onBackPressed() }

    private var shownOnce = false
    fun show(s: String, arg: String = "") {
        REDIRECT[s]?.let { id -> HomeNav.intent(this, id)?.let { try { startActivity(it) } catch (_: Exception) {} }; if (!shownOnce) { finish(); return }; show(S_HUB); return }
        shownOnce = true
        screen = s
        ticks.forEach { body.removeCallbacks(it) }; ticks.clear()
        JarvisNotifListener.listener = null
        body.removeAllViews(); foot.removeAllViews()
        val title = HUB.firstOrNull { it.first == s }?.let { it.second + "  " + it.third.first } ?: "⚡ Friday Power Pack"
        body.addView(UiKit.appBar(this, title, { onBackPressed() }))
        when (s) {
            S_VOICES -> { if (arg in GeminiVoiceCore.PERSONAS) voiceFor = arg; voices() }; S_HUD -> hud(); S_CHAR -> character(); S_GEST -> gestures(); S_LOCK -> lock(arg); S_DASH -> dashboard()
            S_REMIND -> reminders(); S_FILES -> files(arg); S_WALL -> wallpaper(); S_GREET -> greeting(); S_CHAIN -> chain(); S_VIDEOS -> videos()
            else -> hub()
        }
        // v1.33 merged pairs: Awaaz ↔ Greeting, HUD ↔ Character
        val pair = mapOf(S_VOICES to (S_GREET to "👋 Greeting: app kholte hi kya bole"), S_GREET to (S_VOICES to "🗣️ 36 voices: awaaz chuno"), S_HUD to (S_CHAR to "🧍 Character mode"), S_CHAR to (S_HUD to "🌀 HUD style"))[s]
        if (pair != null) body.addView(UiKit.secondary(this, pair.second) { show(pair.first) }.apply { layoutParams = UiKit.lp(this@PowerActivity, 14) })
        (body.parent as? android.widget.ScrollView)?.scrollTo(0, 0)
    }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()
    private fun dp(v: Int) = UiKit.dp(this, v)
    private fun every(ms: Long, r: () -> Unit) { val rr = object : Runnable { override fun run() { r(); body.postDelayed(this, ms) } }; ticks.add(rr); body.post(rr) }
    override fun onDestroy() { ticks.forEach { body.removeCallbacks(it) }; JarvisNotifListener.listener = null; super.onDestroy() }

    private fun chips(options: List<Pair<String, String>>, selected: String, onPick: (String) -> Unit): View {
        val views = options.map { (id, label) ->
            UiKit.chip(this, (if (id == selected) "✓ " else "") + label, if (id == selected) UiKit.ChipKind.OK else UiKit.ChipKind.NORMAL).apply { isClickable = true; setOnClickListener { onPick(id) } }
        }
        return UiKit.chips(this, views)
    }
    private fun seek(label: String, value: Float, min: Float, max: Float, onChange: (Float) -> Unit): View {
        val wrap = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; layoutParams = UiKit.lp(this@PowerActivity, 8) }
        val t = UiKit.helper(this, "$label: ${"%.2f".format(value)}")
        wrap.addView(t)
        wrap.addView(SeekBar(this).apply {
            this.max = 100; progress = (((value - min) / (max - min)) * 100).toInt()
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar, p: Int, u: Boolean) { val v = min + (max - min) * p / 100f; t.text = "$label: ${"%.2f".format(v)}"; if (u) onChange(v) }
                override fun onStartTrackingTouch(sb: SeekBar) {}
                override fun onStopTrackingTouch(sb: SeekBar) {}
            })
        })
        return wrap
    }

    // =========================================================== hub
    private fun hub() {
        body.addView(UiKit.helper(this, "Phone ke power tools. Bolke bhi khulte hain: \"dashboard dikhao\", \"app lock khol\", \"downloads dikhao\", \"screen dekh ke batao\"."))
        for ((id, emoji, t) in HUB) if (id in HUB_SHOWN) body.addView(UiKit.bigCard(this, emoji, t.first, t.second) { show(id) })
        body.addView(UiKit.helper(this, "3D Scene, Trip, Remote, Wallpaper, Meri Videos: Settings › Friday. Awaaz, character, taali/hilana: Settings › More settings (ek hi jagah).").apply { setPadding(0, dp(14), 0, 0) })
        body.addView(UiKit.helper(this, "👁 Screen analysis: kisi bhi app mein bolo \"Friday, screen dekh ke batao\" (Screen Control on hona chahiye).").apply { setPadding(0, dp(14), 0, 0) })
        body.addView(UiKit.helper(this, "🟢 WhatsApp call: \"Rahul ko WhatsApp call karo\" — Friday pehle poochega, phir call."))
        body.addView(UiKit.helper(this, "⚙️ Settings ab 5 tab mein: Coding · Editing · Phone Control · 3D · More settings.").apply { setPadding(0, dp(14), 0, 0) })
    }

    // =========================================================== voices
    private var voiceFor = Persona.JARVIS
    private fun voices() {
        body.addView(UiKit.helper(this, "36 free neural awaazein (internet chahiye). ▶ dabake suno, naam pe tap = us persona ki awaaz."))
        body.addView(chips(listOf(Persona.JARVIS to "Friday"), voiceFor) { voiceFor = it; show(S_VOICES) })
        body.addView(V163VoicePicker.build(this, voiceFor))   // v1.63: this AI's live Gemini voice — 30 voices, ▶ sample (cached after the first play)
        body.addView(UiKit.section(this, "🌐 Backup awaaz (Gemini na chale to)"))
        body.addView(MastiUi.personaRow(this, voiceFor))   // v1.14.1: + rate +5% / pitch +5 Hz when ON
        val cur = when (voiceFor) { Persona.FRIDAY -> Prefs.fridayVoice; Persona.EDITH -> Prefs.edithVoice; else -> Prefs.naturalVoice }
        for (g in VoiceCatalog.GROUPS) {
            body.addView(UiKit.section(this, g))
            for (v in VoiceCatalog.ALL.filter { it.group == g }) body.addView(voiceRow(v, v.id == cur))
        }
    }
    private fun voiceRow(v: VoiceCatalog.V, sel: Boolean): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; minimumHeight = dp(58)
            setPadding(dp(12), dp(6), dp(8), dp(6)); background = UiKit.bg(context, UiKit.SURFACE, 16, if (sel) UiKit.ACCENT else UiKit.STROKE, if (sel) 2.5f else 1f)
            isClickable = true; contentDescription = v.name; layoutParams = UiKit.lp(context, 8)
            setOnClickListener {
                when (voiceFor) { Persona.FRIDAY -> Prefs.fridayVoice = v.id; Persona.EDITH -> Prefs.edithVoice = v.id; else -> { Prefs.naturalVoice = v.id } }
                Prefs.voiceMode = "natural"; show(S_VOICES); sample(v.id)
            }
        }
        val t = UiKit.text(this, (if (sel) "✓ " else "") + (if (v.male) "👨 " else "👩 ") + v.name, 16f, if (sel) UiKit.ACCENT else UiKit.TEXT, bold = true)
        t.append("\n"); t.append(android.text.SpannableString(v.note).apply { setSpan(android.text.style.ForegroundColorSpan(UiKit.DIM), 0, length, 0); setSpan(android.text.style.RelativeSizeSpan(0.85f), 0, length, 0) })
        row.addView(t, LinearLayout.LayoutParams(0, -2, 1f))
        row.addView(UiKit.text(this, "▶", 18f, UiKit.ON_ACCENT, bold = true).apply { gravity = Gravity.CENTER; background = UiKit.bg(context, UiKit.ACCENT, 22); contentDescription = "Suno ${v.name}"; setOnClickListener { sample(v.id) } },
            LinearLayout.LayoutParams(dp(46), dp(46)))
        return row
    }
    private fun sample(voice: String) {
        Assistant.stopSpeaking(); NaturalVoice.stop()
        if (!NaturalVoice.online(this)) { toast("Internet nahi hai"); return }
        val line = if (VoiceCatalog.englishOnly(voice)) "Good evening Boss. All systems are online. How can I help?" else PowerPack.greetingText()
        NaturalVoice.speak(this, "sample", line, object : NaturalVoice.Listener {
            override fun onStart(id: String) {}
            override fun onChunk(id: String, timelineJson: String) {}
            override fun onDone(id: String) {}
            override fun onFail(id: String, unspoken: String) { runOnUiThread { toast("Ye awaaz abhi nahi chali") } }
        }, voice = voice)
    }

    // =========================================================== HUD styles
    private fun hud() {
        body.addView(UiKit.helper(this, "Chat screen ka orb. Tap = select. Budget phone pe bhi smooth (simple lines, no blur)."))
        val cols = 2
        var row: LinearLayout? = null
        for ((i, st) in HudStyles.ALL.withIndex()) {
            if (i % cols == 0) { row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; layoutParams = UiKit.lp(this@PowerActivity, 10) }; body.addView(row) }
            val sel = Prefs.hudStyle == st.id
            val tile = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL; setPadding(dp(6), dp(8), dp(6), dp(8))
                background = UiKit.bg(context, Color.rgb(3, 10, 16), 18, if (sel) UiKit.ACCENT else UiKit.STROKE, if (sel) 3f else 1f)
                isClickable = true; contentDescription = st.name
                setOnClickListener { Prefs.hudStyle = st.id; show(S_HUD) }
            }
            tile.addView(OrbView(this).apply { styleOverride = st.id; isClickable = false }, LinearLayout.LayoutParams(-1, dp(140)))
            tile.addView(UiKit.text(this, (if (sel) "✓ " else "") + st.emoji + " " + st.name, 14f, if (sel) UiKit.ACCENT else UiKit.TEXT, bold = true).apply { gravity = Gravity.CENTER })
            row!!.addView(tile, LinearLayout.LayoutParams(0, -2, 1f).apply { if (i % cols == 0) marginEnd = dp(5) else marginStart = dp(5) })
        }
        body.addView(UiKit.section(this, "Orb size + position"))
        body.addView(seek("Size", Prefs.orbSize, 0.55f, 1.25f) { Prefs.orbSize = it })
        body.addView(chips(HudStyles.POSITIONS, Prefs.orbPosition) { Prefs.orbPosition = it; show(S_HUD) })
        body.addView(UiKit.helper(this, "Voice se: \"HUD badlo\" (agla style)."))
    }

    // =========================================================== character mode
    private fun character() {
        body.addView(UiKit.toggleRow(this, "🧍", "Overlay look: Character", "App + naam lene wala overlay: poora cartoon character. OFF = purana face", Prefs.characterMode) {
            Prefs.characterMode = it; if (it) { Prefs.faceMode = true; Prefs.assistOrb = false }; PowerPack.faceRefresh?.invoke() })
        body.addView(UiKit.helper(this, "Off = realistic chehra (pehle jaisa). Voice: \"character mode on/off\"."))
        val have = listOf(Persona.JARVIS, Persona.FRIDAY, Persona.EDITH).filter { Characters.available(this, it) }
        if (have.isEmpty()) { body.addView(UiKit.box(this, warn = true).apply { addView(UiKit.text(context, "Character art is build mein nahi mila.", 15f)) }); return }
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; layoutParams = UiKit.lp(this@PowerActivity, 12) }
        val views = ArrayList<CharacterView>()
        for (p in listOf(Persona.JARVIS, Persona.FRIDAY, Persona.EDITH)) {
            val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL
                background = UiKit.bg(context, Color.rgb(3, 10, 16), 18, if (Prefs.persona == p) UiKit.ACCENT else UiKit.STROKE, 1.5f); setPadding(dp(4), dp(6), dp(4), dp(6)) }
            val frame = FrameLayout(this)
            frame.addView(OrbView(this).apply { styleOverride = "rings"; alpha = 0.5f; isClickable = false }, FrameLayout.LayoutParams(-1, -1))
            val cv = CharacterView(this).apply { persona = p }
            frame.addView(cv, FrameLayout.LayoutParams(-1, -1)); views.add(cv)
            col.addView(frame, LinearLayout.LayoutParams(-1, dp(250)))
            col.addView(UiKit.text(this, "Friday", 15f, UiKit.TEXT, bold = true).apply { gravity = Gravity.CENTER })
            row.addView(col, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = dp(4) })
        }
        body.addView(row)
        body.addView(UiKit.section(this, "Gesture test"))
        body.addView(chips(listOf("wave" to "👋 Wave", "point" to "👉 Point", "think" to "🤔 Thinking"), "") { g ->
            val pose = when (g) { "wave" -> CharacterAnim.Pose.WAVE; "point" -> CharacterAnim.Pose.POINT; else -> CharacterAnim.Pose.THINK }
            views.forEach { it.gesture(pose) } })
        body.addView(UiKit.helper(this, "Bolte waqt munh awaaz ke saath hilta hai (lip-sync), saans/sway + palkein jhapakti hain. Lambi baat pe HUD ki taraf point karta hai, sochte waqt 🤔 pose."))
        foot.addView(UiKit.primary(this, "▶  Bolke dikhao") { views.forEach { it.gesture(CharacterAnim.Pose.WAVE) }; Assistant.say(PowerPack.greetingText()) })
    }

    // =========================================================== gestures
    private fun gestures() {
        body.addView(UiKit.section(this, "👏 Double clap"))
        body.addView(UiKit.toggleRow(this, "👏", "Do baar taali = action", "Sirf jab Friday service chal rahi ho", Prefs.clap) { Prefs.clap = it; JarvisService.refresh(this) })
        body.addView(UiKit.valueRow(this, "🎯", "Clap action", null, GestureActions.summary(Prefs.clapAction, Prefs.clapArg)) { pickAction(true) })
        body.addView(seek("Clap sensitivity", Prefs.clapSensitivity, 0.5f, 2f) { Prefs.clapSensitivity = it })
        body.addView(UiKit.helper(this, "Note: mic ek time pe ek hi kaam ache se karta hai. Clap ON + \"Friday\" wake word ON dono saath kuch phones pe ek-dusre ko kamzor kar sakte hain. Clap sirf tab sunta hai jab Friday khud sun/bol nahi raha."))
        body.addView(UiKit.section(this, "📳 Shake"))
        body.addView(UiKit.toggleRow(this, "📳", "Phone hilao = action", null, Prefs.shake) { Prefs.shake = it; JarvisService.refresh(this) })
        body.addView(UiKit.valueRow(this, "🎯", "Shake action", null, GestureActions.summary(Prefs.shakeAction, Prefs.shakeArg)) { pickAction(false) })
        body.addView(seek("Shake strength (zyada = zor se hilana)", Prefs.shakeSensitivity, 1.6f, 4f) { Prefs.shakeSensitivity = it })
        foot.addView(UiKit.secondary(this, "▶  Clap action abhi test karo") { PowerPack.runGesture(this, Prefs.clapAction, Prefs.clapArg, "Test") })
    }
    private fun pickAction(clap: Boolean) {
        val all = GestureActions.ALL
        AlertDialog.Builder(this).setTitle(if (clap) "Double clap pe kya ho?" else "Shake pe kya ho?")
            .setItems(all.map { it.emoji + "  " + it.label }.toTypedArray()) { _, k ->
                val a = all[k]
                fun save(arg: String) { if (clap) { Prefs.clapAction = a.id; Prefs.clapArg = arg } else { Prefs.shakeAction = a.id; Prefs.shakeArg = arg }; show(S_GEST) }
                when (a.arg) {
                    GestureActions.Arg.NONE -> save("")
                    GestureActions.Arg.APP -> { val apps = try { Actions.apps() } catch (_: Exception) { emptyList() }
                        AlertDialog.Builder(this).setTitle("Kaunsa app?").setItems(apps.map { it.label }.toTypedArray()) { _, j -> save(apps[j].label) }.show() }
                    GestureActions.Arg.CONTACT -> askText("Contact ka naam", "Rahul") { save(it) }
                    GestureActions.Arg.CONTACT_TEXT -> askText("Contact ka naam", "Mummy") { who -> askText("Message", "Main aa raha hoon") { msg -> save("$who|$msg") } }
                }
            }.show()
    }
    private fun askText(title: String, hint: String, done: (String) -> Unit) {
        val f = UiKit.field(this, hint, "")
        val wrap = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(20), dp(8), dp(20), 0); addView(f) }
        AlertDialog.Builder(this).setTitle(title).setView(wrap).setPositiveButton("OK") { _, _ -> val t = f.text.toString().trim(); if (t.isNotEmpty()) done(t) }.setNegativeButton("Cancel", null).show()
    }

    // =========================================================== app lock
    private fun lock(arg: String) {
        body.addView(UiKit.box(this, warn = true).apply {
            addView(UiKit.text(context, "Sach: ye convenience lock hai — doston/bachchon se apps bachane ke liye. Bank-grade security nahi (koi tech-savvy banda Screen Control band karke bypass kar sakta hai). Phone ka screen-lock voice se nahi khulega — wo security ke liye jaan-boojh ke nahi banaya.", 14f)) })
        val a11y = JarvisAccessibilityService.instance != null
        if (!a11y) body.addView(UiKit.valueRow(this, "⚠️", "Screen Control off hai", "App-lock ke liye zaroori", "On karo") { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) })
        body.addView(UiKit.toggleRow(this, "🔒", "App-lock ON", null, Prefs.lockEnabled) { on ->
            if (on && Prefs.lockPhrase.isBlank() && Prefs.lockPinHash.isBlank()) { toast("Pehle passphrase ya PIN set karo"); show(S_LOCK); return@toggleRow }
            Prefs.lockEnabled = on; if (!on) AppLockState.lockAll() })
        body.addView(UiKit.section(this, "Passphrase (bolke kholna)"))
        val ph = UiKit.field(this, "jaise: open sesame friday", Prefs.lockPhrase)
        body.addView(ph)
        body.addView(UiKit.secondary(this, "Passphrase save karo") { val t = ph.text.toString().trim(); if (t.replace(" ", "").length < 6) toast("Kam se kam 6 letters, 2-3 words best") else { Prefs.lockPhrase = t; toast("Saved ✓") } })
        body.addView(UiKit.section(this, "PIN (backup)"))
        val pin = UiKit.field(this, if (Prefs.lockPinHash.isBlank()) "4-8 digit PIN" else "PIN set hai ✓ (naya daalo to badlega)", "").apply { inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD }
        body.addView(pin)
        body.addView(UiKit.secondary(this, "PIN save karo") { val t = pin.text.toString(); if (!AppLockCore.validPin(t)) toast("4-8 digit") else { Prefs.lockPinHash = AppLockCore.pinHash(t); pin.setText(""); toast("PIN saved ✓") } })
        body.addView(UiKit.toggleRow(this, "👆", "Fingerprint / face bhi chalega", null, Prefs.lockBiometric) { Prefs.lockBiometric = it })
        // v1.61.3 (audit row 55): the daily lock schedules ("raat 10 se subah 7 tak Instagram") are listed here with a remove button
        val sched = try { J1LockAct.rules(this) } catch (_: Throwable) { emptyList() }
        if (sched.isNotEmpty()) {
            body.addView(UiKit.section(this, "⏰ Lock schedules"))
            for (s in sched) body.addView(UiKit.valueRow(this, "⏰", s.label.ifBlank { s.pkg }, "roz ${J1Lock.hhmm(s.fromMin)} se ${J1Lock.hhmm(s.toMin)} tak", "Hatao") {
                J1LockAct.unschedule(this, s.label.ifBlank { s.pkg }); toast("${s.label} ka schedule hata diya ✓"); show(S_LOCK) })
        }
        body.addView(UiKit.section(this, "Kaunse apps lock karne hain"))
        val q = arg.lowercase(Locale.ROOT)
        val apps = try { Actions.apps() } catch (_: Exception) { emptyList() }
        val locked = Prefs.lockedApps.toMutableSet()
        if (q.isNotBlank()) apps.firstOrNull { it.label.lowercase(Locale.ROOT).contains(q) }?.let { if (locked.add(it.pkg)) { Prefs.lockedApps = locked; toast("${it.label} lock list mein ✓") } }
        val sorted = apps.filter { it.pkg !in AppLockCore.NEVER }.sortedWith(compareBy({ it.pkg !in locked }, { it.label.lowercase(Locale.ROOT) }))
        for (a in sorted) body.addView(CheckBox(this).apply {
            text = a.label; setTextColor(UiKit.TEXT); textSize = 16f; isChecked = a.pkg in locked; minHeight = dp(48)
            setOnCheckedChangeListener { _, b -> val s = Prefs.lockedApps.toMutableSet(); if (b) s.add(a.pkg) else s.remove(a.pkg); Prefs.lockedApps = s }
        })
        if (sorted.isEmpty()) body.addView(UiKit.helper(this, "Apps list nahi mili."))
    }

    // =========================================================== dashboard
    class Gauge(ctx: android.content.Context) : View(ctx) {
        var frac = 0f; set(v) { field = v.coerceIn(0f, 1f); invalidate() }
        var color = UiKit.ACCENT
        private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
        private val r = RectF()
        override fun onDraw(c: Canvas) {
            val s = minOf(width, height).toFloat(); val w = s * 0.12f
            r.set((width - s) / 2 + w, (height - s) / 2 + w, (width + s) / 2 - w, (height + s) / 2 - w)
            p.strokeWidth = w; p.color = UiKit.SURFACE2; c.drawArc(r, 135f, 270f, false, p)
            p.color = color; c.drawArc(r, 135f, 270f * frac, false, p)
        }
    }
    data class Stats(val ramUsed: Long, val ramTotal: Long, val romUsed: Long, val romTotal: Long, val battery: Int, val charging: Boolean, val tempC: Float,
                     val net: String, val downKbps: Int, val cores: Int, val freqMhz: Int, val maxMhz: Int, val uptimeH: Float)
    fun stats(): Stats {
        val am = getSystemService(android.app.ActivityManager::class.java)
        val mi = android.app.ActivityManager.MemoryInfo().also { am?.getMemoryInfo(it) }
        val st = StatFs(Environment.getDataDirectory().path)
        val bi = registerReceiver(null, android.content.IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val lvl = bi?.let { it.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) * 100 / it.getIntExtra(BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1) } ?: -1
        val stt = bi?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        val temp = (bi?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) ?: 0) / 10f
        val cm = getSystemService(ConnectivityManager::class.java)
        val caps = try { cm?.getNetworkCapabilities(cm.activeNetwork) } catch (_: Exception) { null }
        val net = when { caps == null -> "Offline"; caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "WiFi"; caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "Mobile data"; else -> "Online" }
        val cores = Runtime.getRuntime().availableProcessors()
        fun rd(p: String) = try { File(p).readText().trim().toInt() / 1000 } catch (_: Exception) { 0 }
        val freqs = (0 until cores).map { rd("/sys/devices/system/cpu/cpu$it/cpufreq/scaling_cur_freq") }
        val maxf = (0 until cores).maxOfOrNull { rd("/sys/devices/system/cpu/cpu$it/cpufreq/cpuinfo_max_freq") } ?: 0
        return Stats(mi.totalMem - mi.availMem, mi.totalMem, st.totalBytes - st.availableBytes, st.totalBytes, lvl,
            stt == BatteryManager.BATTERY_STATUS_CHARGING || stt == BatteryManager.BATTERY_STATUS_FULL, temp, net, caps?.linkDownstreamBandwidthKbps ?: 0,
            cores, if (freqs.any { it > 0 }) freqs.filter { it > 0 }.average().toInt() else 0, maxf, android.os.SystemClock.elapsedRealtime() / 3_600_000f)
    }

    private fun dashboard() {
        val grid = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        body.addView(grid)
        data class Cell(val g: Gauge, val big: TextView, val small: TextView)
        val cells = ArrayList<Cell>()
        val names = listOf("🧠 RAM", "💾 Storage", "🔋 Battery", "🌡️ Temp", "📶 Network", "⚙️ CPU")
        var row: LinearLayout? = null
        for ((i, n) in names.withIndex()) {
            if (i % 2 == 0) { row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; layoutParams = UiKit.lp(this@PowerActivity, 10) }; grid.addView(row) }
            val card = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dp(10), dp(10), dp(10), dp(10)); background = UiKit.bg(context, UiKit.SURFACE, 18, UiKit.STROKE, 1f) }
            val g = Gauge(this); card.addView(g, LinearLayout.LayoutParams(dp(58), dp(58)))
            val tx = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(8), 0, 0, 0) }
            tx.addView(UiKit.text(this, n, 13f, UiKit.DIM, bold = true))
            val big = UiKit.text(this, "…", 19f, UiKit.TEXT, black = true); tx.addView(big)
            val small = UiKit.text(this, "", 13f, UiKit.DIM); tx.addView(small)
            card.addView(tx, LinearLayout.LayoutParams(0, -2, 1f))
            row!!.addView(card, LinearLayout.LayoutParams(0, -2, 1f).apply { if (i % 2 == 0) marginEnd = dp(5) else marginStart = dp(5) })
            cells.add(Cell(g, big, small))
        }
        fun gb(b: Long) = "%.1f GB".format(b / 1073741824.0)
        every(2000) {
            val s = try { stats() } catch (_: Exception) { return@every }
            cells[0].g.frac = s.ramUsed.toFloat() / s.ramTotal.coerceAtLeast(1); cells[0].big.text = "${(cells[0].g.frac * 100).toInt()}%"; cells[0].small.text = "${gb(s.ramUsed)} / ${gb(s.ramTotal)}"
            cells[1].g.frac = s.romUsed.toFloat() / s.romTotal.coerceAtLeast(1); cells[1].big.text = "${(cells[1].g.frac * 100).toInt()}%"; cells[1].small.text = "${gb(s.romTotal - s.romUsed)} free"
            cells[2].g.frac = s.battery / 100f; cells[2].big.text = "${s.battery}%" + if (s.charging) " ⚡" else ""; cells[2].small.text = if (s.charging) "charging" else "battery"
            cells[2].g.color = if (s.battery < 20) Color.rgb(255, 99, 99) else UiKit.OK
            cells[3].g.frac = (s.tempC - 20f) / 30f; cells[3].big.text = "%.1f°C".format(s.tempC); cells[3].small.text = if (s.tempC > 42) "garam hai!" else "battery temp"
            cells[3].g.color = if (s.tempC > 42) Color.rgb(255, 99, 99) else UiKit.ACCENT
            cells[4].g.frac = (s.downKbps / 50_000f); cells[4].big.text = s.net; cells[4].small.text = if (s.downKbps > 0) "~${s.downKbps / 1000} Mbps link" else ""
            cells[5].g.frac = if (s.maxMhz > 0) s.freqMhz.toFloat() / s.maxMhz else 0f; cells[5].big.text = "${s.cores} cores"
            cells[5].small.text = if (s.freqMhz > 0) "${s.freqMhz} MHz avg" else "up ${"%.1f".format(s.uptimeH)} h"
            cells.forEach { it.g.invalidate() }
        }
        body.addView(UiKit.section(this, "Quick toggles"))
        val qt = listOf("🔦 Torch" to { Actions.execute(Cmd.Torch(null), "torch") }, "📶 WiFi" to { Actions.execute(Cmd.Panel(PanelType.WIFI), "wifi") },
            "🦷 Bluetooth" to { Actions.execute(Cmd.Panel(PanelType.BLUETOOTH), "bt") }, "🌙 DND" to { PowerPack.toggleDnd(this) },
            "🔇 Mute" to { Actions.execute(Cmd.Volume(Level.MUTE), "mute") }, "🔊 Vol +" to { Actions.execute(Cmd.Volume(Level.UP), "vol") },
            "🔆 Bright +" to { Actions.execute(Cmd.Brightness(Level.UP), "b") }, "📸 Screenshot" to { Actions.execute(Cmd.Global(GlobalAction.SCREENSHOT), "ss") },
            "✈️ Airplane" to { Actions.execute(Cmd.Panel(PanelType.AIRPLANE), "air") }, "📍 Location" to { Actions.execute(Cmd.Panel(PanelType.LOCATION), "loc") })
        var r2: LinearLayout? = null
        for ((i, q) in qt.withIndex()) {
            if (i % 3 == 0) { r2 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; layoutParams = UiKit.lp(this@PowerActivity, 8) }; body.addView(r2) }
            r2!!.addView(UiKit.text(this, q.first, 14f, UiKit.TEXT, bold = true).apply { gravity = Gravity.CENTER; minHeight = dp(56); background = UiKit.bg(context, UiKit.SURFACE2, 14, UiKit.STROKE, 1f); isClickable = true; setOnClickListener { ActionTrigger.begin(ActionSource.BUTTON, q.first); q.second() } },
                LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = dp(6) })
        }
        body.addView(UiKit.section(this, "Notifications"))
        val feed = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        body.addView(feed)
        fun renderFeed() {
            feed.removeAllViews()
            if (!JarvisNotifListener.enabled(this)) { feed.addView(UiKit.valueRow(this, "🔔", "Notification access do", "Feed + \"notifications padho\" ke liye", "Allow") { startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }); return }
            val list = JarvisNotifListener.recent().take(12)
            if (list.isEmpty()) feed.addView(UiKit.helper(this, "Abhi koi notification nahi."))
            val tf = SimpleDateFormat("h:mm a", Locale.ENGLISH)
            for (n in list) feed.addView(LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL; setPadding(dp(12), dp(8), dp(12), dp(8)); background = UiKit.bg(context, UiKit.SURFACE, 14, UiKit.STROKE, 1f); layoutParams = UiKit.lp(context, 6)
                addView(UiKit.text(context, "${n.app} · ${tf.format(Date(n.time))}", 12f, UiKit.ACCENT, bold = true))
                addView(UiKit.text(context, n.title, 15f, UiKit.TEXT, bold = true))
                if (n.text.isNotBlank()) addView(UiKit.text(context, n.text.take(140), 14f, UiKit.DIM))
            })
        }
        renderFeed()
        JarvisNotifListener.listener = { renderFeed() }
        foot.addView(UiKit.secondary(this, "🔔  Notifications padh ke sunao") { PowerPack.readNotifications() })
    }

    // =========================================================== reminders
    private fun reminders() {
        val opts = listOf(0, 20, 30, 45, 60, 90, 120)
        for ((kind, label) in listOf("water" to "💧 Paani", "eyes" to "👀 Eye break (20-20-20)", "posture" to "🧘 Posture", "custom" to "⏰ Custom")) {
            body.addView(UiKit.section(this, label))
            if (kind == "custom") { val f = UiKit.field(this, "jaise: Dawai le lo", Prefs.remindCustom); body.addView(f)
                body.addView(UiKit.ghost(this, "Text save karo") { Prefs.remindCustom = f.text.toString().trim(); toast("Saved ✓") }) }
            body.addView(chips(opts.map { it.toString() to if (it == 0) "Off" else if (it < 60) "$it min" else "${it / 60}${if (it % 60 != 0) ".5" else ""} ghanta" }, PowerPack.minutesFor(kind).toString()) { v ->
                PowerPack.setMinutes(kind, v.toInt()); PowerPack.scheduleReminders(this); show(S_REMIND) })
        }
        body.addView(UiKit.toggleRow(this, "🔊", "Bolke bhi yaad dilao", "Friday service chal rahi ho to awaaz mein", Prefs.remindSpeak) { Prefs.remindSpeak = it })
        body.addView(UiKit.helper(this, "Raat ${Prefs.quietStart}:00 se subah ${Prefs.quietEnd}:00 tak chup (quiet hours). Android battery saver kabhi-kabhi reminder thoda late kar sakta hai."))
        foot.addView(UiKit.secondary(this, "▶  Test reminder") { PowerPack.postReminder(this, "water") })
    }

    // =========================================================== files
    private fun files(arg: String) {
        if (!PowerPack.allFilesAccess()) body.addView(UiKit.valueRow(this, "📂", "All files access do", "Downloads/PDF dikhane ke liye ek baar", "Allow") {
            try { startActivity(Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:$packageName"))) } catch (_: Exception) { startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)) } })
        val q = UiKit.field(this, "Search: resume, pdf, video…", arg)
        body.addView(q)
        val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        fun load(query: String) {
            list.removeAllViews(); list.addView(UiKit.helper(this, "Dhund raha hoon…"))
            thread {
                val items = if (query.isBlank()) PowerPack.recentDownloads() else PowerPack.search(query)
                runOnUiThread { renderFiles(list, items, query) }
            }
        }
        body.addView(chips(listOf("" to "⬇️ Downloads", "pdf" to "📄 PDF", "photo" to "🖼️ Photos", "video" to "🎬 Videos", "apk" to "📦 APK"), arg) { q.setText(it); load(it) })
        body.addView(UiKit.secondary(this, "🔍  Search") { load(q.text.toString().trim()) })
        body.addView(list)
        load(arg)
        body.addView(UiKit.helper(this, "Voice: \"downloads dikhao\", \"resume pdf dhundo\", \"latest download kholo\". Delete hamesha poochke hota hai."))
    }
    private fun renderFiles(list: LinearLayout, items: List<PowerPack.FileItem>, query: String) {
        list.removeAllViews()
        if (items.isEmpty()) { list.addView(UiKit.helper(this, if (PowerPack.allFilesAccess()) "Kuch nahi mila${if (query.isNotBlank()) " \"$query\" ke liye" else ""}." else "Permission ke bina files nahi dikhti.")); return }
        val tf = SimpleDateFormat("d MMM, h:mm a", Locale.ENGLISH)
        for (it in items) list.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dp(12), dp(8), dp(8), dp(8)); minimumHeight = dp(58)
            background = UiKit.bg(context, UiKit.SURFACE, 14, UiKit.STROKE, 1f); layoutParams = UiKit.lp(context, 6); isClickable = true
            val n = it.file.name.lowercase(Locale.ROOT)
            val em = when { n.endsWith(".pdf") -> "📄"; n.endsWith(".apk") -> "📦"; Regex("\\.(jpg|jpeg|png|webp)$").containsMatchIn(n) -> "🖼️"; Regex("\\.(mp4|mkv|mov)$").containsMatchIn(n) -> "🎬"; Regex("\\.(mp3|m4a|wav)$").containsMatchIn(n) -> "🎵"; else -> "📃" }
            addView(UiKit.text(context, em, 22f), LinearLayout.LayoutParams(dp(36), -2))
            val tx = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
            tx.addView(UiKit.text(context, it.file.name, 15f, UiKit.TEXT, bold = true).apply { maxLines = 2 })
            tx.addView(UiKit.text(context, PowerPack.size(it.size) + " · " + tf.format(Date(it.modified)) + " · " + (it.file.parentFile?.name ?: ""), 12f, UiKit.DIM))
            addView(tx, LinearLayout.LayoutParams(0, -2, 1f))
            addView(UiKit.text(context, "⋮", 22f, UiKit.ACCENT, bold = true).apply { setPadding(dp(10), 0, dp(6), 0); setOnClickListener { _ -> fileMenu(it.file) } })
            setOnClickListener { _ -> if (!PowerPack.openFile(context, it.file)) toast("Isse kholne wala app nahi mila") }
        })
    }
    private fun fileMenu(f: File) {
        AlertDialog.Builder(this).setTitle(f.name).setItems(arrayOf("Kholo", "Share karo", "Delete karo")) { _, k ->
            when (k) {
                0 -> PowerPack.openFile(this, f)
                1 -> PowerPack.shareFile(this, f)
                else -> AlertDialog.Builder(this).setTitle("Pakka delete karun?").setMessage("${f.name}\n\nYe wapas nahi aayegi.")
                    .setPositiveButton("Haan, delete") { _, _ -> if (f.delete()) { toast("Delete ho gayi"); show(S_FILES) } else toast("Delete nahi ho payi") }.setNegativeButton("Nahi", null).show()
            }
        }.show()
    }

    // =========================================================== wallpaper
    private var wallTarget = WallpaperManager.FLAG_SYSTEM
    private fun wallpaper() {
        body.addView(UiKit.helper(this, "Naya wallpaper: tumhare words se AI unique wallpaper (2-3 option), live aur 3D bhi. Ya bina internet Friday HUD style."))
        body.addView(chips(listOf(WallpaperManager.FLAG_SYSTEM.toString() to "🏠 Home", WallpaperManager.FLAG_LOCK.toString() to "🔒 Lock", (WallpaperManager.FLAG_SYSTEM or WallpaperManager.FLAG_LOCK).toString() to "Dono"), wallTarget.toString()) { wallTarget = it.toInt(); show(S_WALL) })
        val prev = android.widget.ImageView(this).apply { scaleType = android.widget.ImageView.ScaleType.CENTER_CROP; setImageBitmap(PowerPack.gradientWallpaper(360, 720, 42)) }
        body.addView(prev, LinearLayout.LayoutParams(-1, dp(300)).apply { topMargin = dp(10) })
        body.addView(UiKit.helper(this, "Upar: HUD wallpaper ka ek sample (har baar naye rang)."))
        foot.addView(UiKit.primary(this, "✨  AI wallpaper (jo bolo wahi) + Live + 3D") { startActivity(Intent(this, WallpaperActivity::class.java)) })
        foot.addView(UiKit.secondary(this, "🌀  Friday HUD wallpaper (offline)") { PowerPack.wallpaper(this, "gradient", wallTarget) { ok, m -> toast(m) } })
    }

    // =========================================================== greeting
    private fun greeting() {
        body.addView(UiKit.toggleRow(this, "👋", "App khulte hi greeting", null, Prefs.greeting) { Prefs.greeting = it })
        body.addView(UiKit.toggleRow(this, "🗣️", "Din ke pehle \"Friday\" pe bhi greeting", "Subah pehli baar wake word bolo to", Prefs.greetOnWake) { Prefs.greetOnWake = it })
        body.addView(UiKit.section(this, "Apne words"))
        val f = UiKit.field(this, Greeting.DEFAULT_TEMPLATE, Prefs.greetText).apply { isSingleLine = false; minLines = 2 }
        body.addView(f)
        body.addView(UiKit.helper(this, "Tags: {greet} = Good morning/afternoon/evening, {boss}, {name}, {persona}, {time}, {day}"))
        val prev = UiKit.text(this, "", 16f, UiKit.ACCENT, bold = true).apply { setPadding(0, dp(10), 0, 0) }
        body.addView(prev)
        fun upd() { Prefs.greetText = f.text.toString(); prev.text = "“" + PowerPack.greetingText() + "”" }
        upd()
        body.addView(chips(listOf("a" to "Default", "b" to "Filmy", "c" to "Short", "d" to "Info"), "") { k ->
            f.setText(when (k) { "b" -> "{greet} {boss}! Main {persona}, aapki seva mein hazir. Hukum kijiye."; "c" -> "{greet} {boss}!"; "d" -> "{greet} {boss}! Abhi {time} ho rahe hain, aaj {day} hai. Kya plan hai?"; else -> Greeting.DEFAULT_TEMPLATE }); upd() })
        foot.addView(UiKit.primary(this, "▶  Save + suno") { upd(); Assistant.say(PowerPack.greetingText()) })
    }


    // =========================================================== Meri Videos (his 7:07 PM ask)
    private fun videos() {
        body.addView(UiKit.helper(this, "Friday ki edit ki hui saari videos. Gallery: Movies/Friday (ya Download/Friday). \"Sirf app mein\" wali ko ek tap mein Gallery mein save karo."))
        val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        body.addView(list)
        list.addView(UiKit.helper(this, "Videos dhund raha hoon…"))
        thread {
            val items = try { VideoLibrary.all(this) } catch (_: Exception) { emptyList() }
            val thumbs = items.take(30).map { it to thumb(it) }
            runOnUiThread { renderVideos(list, thumbs) }
        }
        foot.addView(UiKit.secondary(this, "✂️  Nayi video edit karo") { startActivity(Intent(this, AutoEditActivity::class.java).putExtra(AutoEditActivity.EXTRA_PICK, true)) })
    }
    private fun thumb(it: VideoLibrary.Item): android.graphics.Bitmap? = try {
        if (it.uri != null && it.uri.scheme == "content" && Build.VERSION.SDK_INT >= 29) contentResolver.loadThumbnail(it.uri, android.util.Size(240, 426), null)
        else it.file?.let { f -> if (Build.VERSION.SDK_INT >= 29) android.media.ThumbnailUtils.createVideoThumbnail(f, android.util.Size(240, 426), null) else null }
    } catch (_: Throwable) { null }
    private fun renderVideos(list: LinearLayout, items: List<Pair<VideoLibrary.Item, android.graphics.Bitmap?>>) {
        list.removeAllViews()
        if (items.isEmpty()) { list.addView(UiKit.box(this).apply { addView(UiKit.text(context, "Abhi koi edited video nahi mili. \"Video Edit karo\" se pehli video banao — yahan dikhegi.", 15f)) }); return }
        val tf = SimpleDateFormat("d MMM, h:mm a", Locale.ENGLISH)
        for ((it, bmp) in items) {
            val card = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(10), dp(10), dp(10), dp(10)); background = UiKit.bg(context, UiKit.SURFACE, 18, if (it.inGallery) UiKit.STROKE else UiKit.ACCENT, 1.5f); layoutParams = UiKit.lp(context, 10) }
            val top = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
            top.addView(android.widget.ImageView(this).apply { scaleType = android.widget.ImageView.ScaleType.CENTER_CROP; setBackgroundColor(Color.BLACK); if (bmp != null) setImageBitmap(bmp) else setImageResource(android.R.drawable.ic_media_play)
                setOnClickListener { _ -> VideoLibrary.playIntent(it)?.let { i -> try { startActivity(i) } catch (_: Exception) { toast("Player nahi mila") } } } }, LinearLayout.LayoutParams(dp(72), dp(118)).apply { marginEnd = dp(12) })
            val tx = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            tx.addView(UiKit.text(this, it.title, 16f, UiKit.TEXT, bold = true).apply { maxLines = 2 })
            val dur = if (it.durationMs > 0) "%d:%02d".format(it.durationMs / 60000, (it.durationMs / 1000) % 60) + " · " else ""
            tx.addView(UiKit.text(this, dur + PowerPack.size(it.size) + " · " + tf.format(Date(it.time)), 13f, UiKit.DIM))
            tx.addView(UiKit.chip(this, if (it.inGallery) "✓ ${it.where}" else "⚠ ${it.where}", if (it.inGallery) UiKit.ChipKind.OK else UiKit.ChipKind.WARN))
            top.addView(tx, LinearLayout.LayoutParams(0, -2, 1f))
            card.addView(top)
            val acts = ArrayList<Pair<String, () -> Unit>>()
            acts.add("▶ Play" to { VideoLibrary.playIntent(it)?.let { i -> try { startActivity(i) } catch (_: Exception) { toast("Player nahi mila") } } ?: toast("File nahi mili") })
            if (!it.inGallery && it.file != null) acts.add("💾 Gallery mein save" to { thread { val r = VideoLibrary.saveToGallery(this, it); runOnUiThread { toast(if (r.ok) "Save ho gayi: ${r.target?.label}" else "Save fail: ${r.error.take(80)}"); show(S_VIDEOS) } } })
            acts.add("📤 Share" to { VideoLibrary.shareIntent(it, false)?.let { i -> startActivity(i) } })
            acts.add("▶️ YouTube" to { VideoLibrary.shareIntent(it, true)?.let { i -> try { startActivity(i) } catch (_: Exception) { toast("YouTube app nahi mila") } } })
            acts.add("✏️ Studio mein re-edit" to { if (!VideoProjects.reedit(this, it.project, it.file ?: copyForEdit(it))) toast("Is video ka project/file nahi mila") })
            acts.add("🔁 Friday se dobara edit" to { val f = it.file ?: copyForEdit(it); if (f == null) toast("File nahi mili") else { AutoEditJob(f.absolutePath).save(this); startActivity(Intent(this, AutoEditActivity::class.java)) } })
            acts.add("🗑 Delete" to { AlertDialog.Builder(this).setTitle("Ye video delete karun?").setMessage(it.title + "\n\nWapas nahi aayegi.").setPositiveButton("Haan, delete") { _, _ -> toast(if (VideoLibrary.delete(this, it)) "Delete ho gayi" else "Delete nahi hui"); show(S_VIDEOS) }.setNegativeButton("Nahi", null).show() })
            card.addView(UiKit.chips(this, acts.map { (l, a) -> UiKit.chip(this, l).apply { isClickable = true; setOnClickListener { a() } } }))
            list.addView(card)
        }
    }
    /** Gallery-only video → a private copy FRIDAY/Studio can open. */
    private fun copyForEdit(it: VideoLibrary.Item): File? = try {
        val u = it.uri ?: return null
        val f = File(File(filesDir, "autoedit").apply { mkdirs() }, "reedit_${System.currentTimeMillis()}.mp4")
        contentResolver.openInputStream(u)!!.use { i -> f.outputStream().use { i.copyTo(it) } }; f
    } catch (_: Exception) { null }

    // =========================================================== multi-step
    private fun chain() {
        body.addView(UiKit.helper(this, "Ek line mein kai kaam bolo: \"aur\", \"phir\", \"then\" ya comma se jodo. Friday steps dikhata hai aur ek-ek karke karta hai (app khulne ka wait karke)."))
        for (ex in listOf("Instagram kholo aur screenshot lo", "Torch on karo phir volume full", "WiFi kholo, phir time batao", "YouTube kholo aur volume badhao"))
            body.addView(UiKit.text(this, "💬 \"$ex\"", 15f, UiKit.TEXT).apply { setPadding(0, dp(6), 0, 0) })
        body.addView(UiKit.section(this, "Try karo (pehle sirf steps dekho)"))
        val f = UiKit.field(this, "Command likho…", "Instagram kholo aur screenshot lo")
        body.addView(f)
        val out = UiKit.text(this, "", 16f, UiKit.ACCENT, bold = true).apply { setPadding(0, dp(10), 0, 0) }
        body.addView(out)
        fun preview() {
            val st = MultiStep.split(f.text.toString()) { CommandParser.parse(it) }
            out.text = if (st == null) "Ye ek hi command lagti hai (ya local parser ko samajh nahi aayi — chalane pe Gemini se split karwayega)." else st.mapIndexed { i, s -> "${i + 1}. ${s.text}   →  ${stepLabel(s.cmd)}" }.joinToString("\n")
        }
        preview()
        body.addView(UiKit.secondary(this, "👀  Steps dikhao") { preview() })
        foot.addView(UiKit.primary(this, "▶  Chalao") { Assistant.handleText(f.text.toString(), false); toast("Chal raha hai — chat mein steps dikhenge") })
    }
    fun stepLabel(c: Cmd): String = when (c) {
        is Cmd.OpenApp -> "📱 ${c.name} kholna"; is Cmd.Global -> when (c.action) { GlobalAction.SCREENSHOT -> "📸 screenshot"; else -> "⚙️ ${c.action.name.lowercase()}" }
        is Cmd.Torch -> "🔦 torch ${if (c.on == false) "off" else "on"}"; is Cmd.Volume -> "🔊 volume ${c.op.name.lowercase()}"; is Cmd.Brightness -> "🔆 brightness ${c.op.name.lowercase()}"
        is Cmd.Time -> "🕐 time"; is Cmd.Panel -> "⚙️ ${c.which.name.lowercase()} panel"; is Cmd.WaMessage -> "💬 WhatsApp ${c.name}"; is Cmd.Call -> "📞 call ${c.name}"
        is Cmd.YouTube -> "▶️ YouTube: ${c.query}"; is Cmd.Power -> "⚡ ${c.op}"; else -> c.javaClass.simpleName
    }
}
