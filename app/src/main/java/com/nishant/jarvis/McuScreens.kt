package com.nishant.jarvis

import android.app.Activity
import android.app.AlertDialog
import android.app.TimePickerDialog
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast

/** v1.21 screens: MCU hub, Kaam ka batwara, Mere baare mein, Video reminder, Voice chat, multi-step checklist. */
internal object McuUi {
    fun color(p: String): Int = when (p) { Persona.FRIDAY -> Color.rgb(255, 138, 61); Persona.EDITH -> Color.rgb(168, 85, 247); else -> Color.rgb(0, 229, 255) }
    fun personaChip(a: Activity, p: String, selected: Boolean, onClick: (() -> Unit)?): TextView = UiKit.text(a, McuStyle.display(p), 14f, if (selected) Color.BLACK else color(p), bold = true).apply {
        setPadding(UiKit.dp(a, 14), UiKit.dp(a, 8), UiKit.dp(a, 14), UiKit.dp(a, 8))
        background = UiKit.bg(a, if (selected) color(p) else UiKit.SURFACE2, 20, color(p), 1.5f)
        gravity = Gravity.CENTER
        if (onClick != null) { isClickable = true; setOnClickListener { onClick() } }
        contentDescription = McuStyle.display(p)
    }
    fun honesty(a: Activity) = UiKit.helper(a, "Sach: Friday aur Friday AI hain, zinda ya sentient nahi. Jo seekhte hain wo sirf is phone pe rehta hai; Gemini ko sirf wahi jaata hai jo aap khud poochte ho.")
    fun row(a: Activity, views: List<View>, gapDp: Int = 8) = LinearLayout(a).apply {
        orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; layoutParams = UiKit.lp(a, 8)
        views.forEachIndexed { i, v -> addView(v, LinearLayout.LayoutParams(-2, -2).apply { if (i > 0) marginStart = UiKit.dp(a, gapDp) }) }
    }
    fun init(a: Activity) { Prefs.init(a); McuStore.init(a) }
}

class McuHubActivity : Activity() {
    lateinit var body: LinearLayout; private set
    override fun onCreate(b: Bundle?) {
        super.onCreate(b); McuUi.init(this)
        val (root, c, _) = UiKit.screen(this); setContentView(root); Perms.applyInsets(root)
        c.addView(UiKit.appBar(this, "🤖 MCU Team", { finish() }))
        body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }; c.addView(body)
    }
    override fun onResume() { super.onResume(); render() }
    fun render() {
        val c = body; c.removeAllViews()
        c.addView(UiKit.helper(this, "Friday = boss: phone + daily life + baat-cheet. Friday = coding, Friday = YouTube/Insta/video — dono Friday ke under. Jiska kaam wahi kare; Friday kaam deti hai aur update batati hai."))
        c.addView(McuUi.row(this, listOf(Persona.JARVIS, Persona.FRIDAY, Persona.EDITH).map { p -> McuUi.personaChip(this, p, Prefs.persona == p) { Persona.set(p); render() } }))
        c.addView(UiKit.section(this, "Team"))
        // v1.33: voice chat, Mere baare mein, video reminder, multi-step, FRIDAY Studio and AI Creator were repeated here — each has ONE home entry now
        c.addView(UiKit.valueRow(this, "🧩", "Kaam ka batwara", RoleBook.describe(McuStore.roles), "Badlo") { startActivity(Intent(this, RolesActivity::class.java)) })
        c.addView(UiKit.section(this, "Rules"))
        c.addView(UiKit.toggleRow(this, "🛡️", "Sirf apna kaam (strict roles)", "Kisi aur ka kaam aaye to bolke handoff karega", McuStore.strict) { McuStore.strict = it })
        c.addView(UiKit.toggleRow(this, "🧠", "Mujhe seekho", "Chat, apps, video topics, active time — sirf phone pe", McuStore.learning) { McuStore.learning = it })
        c.addView(UiKit.toggleRow(this, "🗣️", "Alag awaaz (pitch/speed)", "Phone voice mein teeno ki apni awaaz", McuStore.mcuVoices) { McuStore.mcuVoices = it })
        c.addView(UiKit.section(this, "Khud se batana (proactive)"))
        val cfg = McuStore.proactive
        c.addView(UiKit.toggleRow(this, "🔋", "Battery kam (${cfg.batteryAt}%)", "Friday bata dega", cfg.battery) { McuStore.proactive = McuStore.proactive.copy(battery = it) })
        c.addView(UiKit.toggleRow(this, "🌅", "Subah ka brief (${VideoNudge.hm(cfg.morningMin)})", "Mausam, aaj ka video, cricket match ho to", cfg.morning) { McuStore.proactive = McuStore.proactive.copy(morning = it) })
        c.addView(UiKit.toggleRow(this, "💡", "Interest wale tips", "Din mein ek, aapki pasand ke hisaab se", cfg.tips) { McuStore.proactive = McuStore.proactive.copy(tips = it) })
        c.addView(UiKit.toggleRow(this, "📊", "Hafte ka summary (Ravivar shaam)", "\"is hafte 3 Python videos…\"", cfg.weekly) { McuStore.proactive = McuStore.proactive.copy(weekly = it) })
        c.addView(UiKit.toggleRow(this, "🔊", "Notification bol ke bhi sunao", "Quiet hours mein kabhi nahi", McuStore.spoken) { McuStore.spoken = it })
        c.addView(UiKit.valueRow(this, "🌙", "Quiet hours", "Is time koi notification/awaaz nahi", "${Prefs.quietStart}:00–${Prefs.quietEnd}:00") { quietDialog() })
        c.addView(UiKit.helper(this, "Din mein max 5 notification, beech mein 45 min ka gap. Android battery saver/Doze kabhi kabhi thoda late kar sakta hai.").apply { layoutParams = UiKit.lp(this@McuHubActivity, 10) })
        c.addView(McuUi.honesty(this).apply { layoutParams = UiKit.lp(this@McuHubActivity, 10) })
    }
    private fun quietDialog() {
        val f = EditText(this).apply { setText("${Prefs.quietStart}-${Prefs.quietEnd}"); hint = "23-7" }
        AlertDialog.Builder(this).setTitle("Quiet hours (ghante, jaise 23-7)").setView(f).setPositiveButton("Save") { _, _ ->
            val p = f.text.toString().split('-', ' ', ':').mapNotNull { it.trim().toIntOrNull() }.filter { it in 0..23 }
            if (p.size >= 2) { Prefs.quietStart = p[0]; Prefs.quietEnd = p[1]; render() } else Toast.makeText(this, "Aise likho: 23-7", Toast.LENGTH_SHORT).show()
        }.setNegativeButton("Cancel", null).show()
    }
}

class RolesActivity : Activity() {
    lateinit var body: LinearLayout; private set
    override fun onCreate(b: Bundle?) {
        super.onCreate(b); McuUi.init(this)
        val (root, c, foot) = UiKit.screen(this); setContentView(root); Perms.applyInsets(root)
        c.addView(UiKit.appBar(this, "🧩 Kaam ka batwara", { finish() }))
        c.addView(UiKit.helper(this, "Kaun sa kaam kaun karega, aap decide karo. Jiska kaam nahi, wo khud nahi karega — bolega \"Ye Friday ka kaam hai sir, usse de raha hoon\" aur de dega."))
        body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }; c.addView(body)
        foot.addView(UiKit.secondary(this, "↩️ Default pe wapas") { McuStore.roles = RoleBook.DEFAULTS; render() })
        render()
    }
    fun render() {
        body.removeAllViews()
        val m = McuStore.roles
        for (cat in RoleBook.ALLOTTABLE) {
            val box = UiKit.box(this)
            box.addView(UiKit.label(this, "${cat.emoji} ${cat.label}"))
            box.addView(UiKit.helper(this, cat.helper))
            box.addView(McuUi.row(this, listOf(Persona.JARVIS, Persona.FRIDAY, Persona.EDITH).map { p ->
                McuUi.personaChip(this, p, m[cat] == p) { McuStore.roles = McuStore.roles + (cat to p); render() }
            }))
            body.addView(box)
        }
        body.addView(UiKit.box(this).apply {
            addView(UiKit.label(this@RolesActivity, "💬 Baat-cheet"))
            addView(UiKit.helper(this@RolesActivity, "Hi/hello, thanks, settings — jisse baat kar rahe ho wahi jawab dega."))
        })
        body.addView(UiKit.section(this, "Abhi ka batwara"))
        body.addView(UiKit.text(this, RoleBook.describe(m).replace(" | ", "\n"), 15f, UiKit.TEXT))
        body.addView(UiKit.toggleRow(this, "🛡️", "Strict roles ON", "OFF = purana auto-router (koi bhi sawaal jiska chat khula ho)", McuStore.strict) { McuStore.strict = it })
    }
}

class ProfileActivity : Activity() {
    lateinit var body: LinearLayout; private set
    override fun onCreate(b: Bundle?) {
        super.onCreate(b); McuUi.init(this)
        val (root, c, foot) = UiKit.screen(this); setContentView(root); Perms.applyInsets(root)
        c.addView(UiKit.appBar(this, "🧠 Mere baare mein", { finish() }))
        c.addView(UiKit.secondary(this, "📝 Jo maine yaad rakhne ko bola (memory) →") { startActivity(Intent(this, MemoryActivity::class.java)) }.apply { layoutParams = UiKit.lp(this@ProfileActivity, 6) })   // v1.33 Yaadein & profile
        body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }; c.addView(body)
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        row.addView(UiKit.primary(this, "🔊 Summary suno") { Assistant.say(McuStyle.line(Prefs.persona, McuStyle.Ev.SUMMARY, McuStore.profile().weeklySummary(System.currentTimeMillis()) + ".")) }.apply { layoutParams = LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = UiKit.dp(this@ProfileActivity, 6) } })
        row.addView(UiKit.secondary(this, "🗑️ Sab bhool jao") {
            AlertDialog.Builder(this).setTitle("Sab bhool jaun?").setMessage("Interests, apps, active time, video log aur team log phone se mit jayega. (Purani chat history alag hai: Settings › Memory.)")
                .setPositiveButton("Haan, bhool jao") { _, _ -> McuStore.forgetAll(); render() }.setNegativeButton("Nahi", null).show()
        }.apply { layoutParams = LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = UiKit.dp(this@ProfileActivity, 6) } })
        foot.addView(row)
    }
    override fun onResume() { super.onResume(); render() }
    fun render() {
        val c = body; c.removeAllViews()
        val now = System.currentTimeMillis(); val p = McuStore.profile()
        c.addView(UiKit.helper(this, "Ye sab aapki baaton, Friday se khole gaye apps, video topics aur aapke active time se seekha hai. Sab sirf is phone pe hai. ✕ dabake koi bhi cheez bhool jao."))
        c.addView(UiKit.box(this, ok = !p.isEmpty()).apply {
            addView(UiKit.label(this@ProfileActivity, "📋 Is hafte"))
            addView(UiKit.text(this@ProfileActivity, if (p.isEmpty()) "Abhi kuch nahi seekha. Friday se baat karte raho." else p.weeklySummary(now).replaceFirstChar { it.uppercase() } + ".", 15f, UiKit.TEXT))
        })
        c.addView(UiKit.section(this, "Pasand / interests"))
        val ints = p.interests(now, 10); val rising = p.rising(now).toSet()
        if (ints.isEmpty()) c.addView(UiKit.helper(this, "Abhi koi interest nahi."))
        val maxS = ints.maxOfOrNull { it.second } ?: 1.0
        ints.forEach { (t, s) ->
            val r = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; layoutParams = UiKit.lp(this@ProfileActivity, 6) }
            r.addView(UiKit.text(this, t + if (t in rising) " 📈" else "", 15f, UiKit.TEXT, bold = true), LinearLayout.LayoutParams(UiKit.dp(this, 130), -2))
            val bar = View(this).apply { background = GradientDrawable().apply { setColor(UiKit.ACCENT); cornerRadius = UiKit.dpf(this@ProfileActivity, 5f) } }
            r.addView(bar, LinearLayout.LayoutParams(0, UiKit.dp(this, 10), (s / maxS).toFloat().coerceIn(0.08f, 1f)))
            r.addView(View(this), LinearLayout.LayoutParams(0, 1, (1f - (s / maxS).toFloat()).coerceIn(0f, 0.92f)))
            r.addView(UiKit.text(this, "  ✕", 18f, UiKit.DIM, bold = true).apply { isClickable = true; contentDescription = "$t bhool jao"; setOnClickListener { p.forgetTopic(t); McuStore.saveProfile(); render() } })
            c.addView(r)
        }
        c.addView(UiKit.section(this, "Active time"))
        c.addView(UiKit.text(this, p.activeHours(3).joinToString(", ") { p.hourLabel(it) }.ifBlank { "—" }, 15f, UiKit.TEXT))
        c.addView(UiKit.section(this, "Apps (Friday se khole)"))
        val apps = p.topApps(6)
        if (apps.isEmpty()) c.addView(UiKit.helper(this, "—"))
        else c.addView(UiKit.chips(this, apps.map { a -> UiKit.chip(this, "$a ✕").apply { isClickable = true; setOnClickListener { p.forgetApp(a); McuStore.saveProfile(); render() } } }))
        c.addView(UiKit.section(this, "Videos (last 7 din)"))
        val v = p.videosInLast(now, 7)
        c.addView(UiKit.text(this, if (v.isEmpty()) "Koi video mark nahi hua (bolo \"aaj ka video ho gaya\")" else v.groupingBy { it.second }.eachCount().entries.joinToString(", ") { "${it.key}: ${it.value}" }, 15f, UiKit.TEXT))
        c.addView(UiKit.section(this, "Team log (kisne kya kiya)"))
        c.addView(UiKit.text(this, McuStore.team.takeLast(6).reversed().joinToString("\n") { "${McuStyle.display(it.who)} ${TeamLog.hhmm(it.at)} · ${it.what}" }.ifBlank { "—" }, 14f, UiKit.DIM))
        c.addView(UiKit.toggleRow(this, "🧠", "Seekhna ON", "OFF = naya kuch nahi seekhega", McuStore.learning) { McuStore.learning = it })
        c.addView(McuUi.honesty(this).apply { layoutParams = UiKit.lp(this@ProfileActivity, 10) })
    }
}

class VideoReminderActivity : Activity() {
    lateinit var body: LinearLayout; private set
    override fun onCreate(b: Bundle?) {
        super.onCreate(b); McuUi.init(this)
        val (root, c, foot) = UiKit.screen(this); setContentView(root); Perms.applyInsets(root)
        c.addView(UiKit.appBar(this, "🎬 Video reminder", { finish() }))
        body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }; c.addView(body)
        foot.addView(UiKit.primary(this, "✅ Aaj ka video ho gaya") { McuStore.markVideoDone(); Toast.makeText(this, "Mark ho gaya, aaj ka reminder band", Toast.LENGTH_SHORT).show(); render() })
        try { McuEco.schedule(this) } catch (_: Exception) {}
    }
    override fun onResume() { super.onResume(); render() }
    fun render() {
        val c = body; c.removeAllViews()
        val st = McuStore.nudge; val now = System.currentTimeMillis()
        c.addView(UiKit.helper(this, "Friday yaad dilayegi: time pe video mark nahi hua to notification + 3 topic ideas. Late hua to 2 aur 4 ghante baad dheere se dobara. Kai din video nahi aaya to bhi bolegi."))
        c.addView(UiKit.toggleRow(this, "🔔", "Reminder ON", VideoNudge.describe(st), st.enabled) { McuStore.nudge = McuStore.nudge.copy(enabled = it); render() })
        c.addView(UiKit.section(this, "Kis din"))
        val names = listOf("", "Ravi", "Som", "Mangal", "Budh", "Guru", "Shukra", "Shani")
        c.addView(UiKit.chips(this, (1..7).map { d ->
            UiKit.chip(this, names[d], if (d in st.days) UiKit.ChipKind.OK else UiKit.ChipKind.NORMAL).apply { isClickable = true; setOnClickListener {
                val ds = McuStore.nudge.days.toMutableSet(); if (!ds.remove(d)) ds.add(d); if (ds.isNotEmpty()) McuStore.nudge = McuStore.nudge.copy(days = ds); render() } }
        }))
        c.addView(UiKit.valueRow(this, "⏰", "Video ka time", "Is time tak video mark nahi hua to Friday bolegi", VideoNudge.hm(st.atMin)) {
            TimePickerDialog(this, { _, h, m -> McuStore.nudge = McuStore.nudge.copy(atMin = h * 60 + m); render() }, st.atMin / 60, st.atMin % 60, false).show()
        })
        c.addView(UiKit.valueRow(this, "🎯", "Din mein kitne video", "Itne mark hone pe us din ka reminder band", "${st.perDay}") { McuStore.nudge = McuStore.nudge.copy(perDay = st.perDay % 3 + 1); render() })
        c.addView(UiKit.valueRow(this, "📈", "Bhool gaya alert", "Itne din video na aaye to Friday bolegi", "${st.gapDays} din") { McuStore.nudge = McuStore.nudge.copy(gapDays = if (st.gapDays >= 7) 2 else st.gapDays + 1); render() })
        val prof = McuStore.profile()
        c.addView(UiKit.valueRow(this, "🧠", "Mere uploads se time seekho", "${prof.uploads.size} video mark hue hain (3+ chahiye)", "Seekho") {
            val inf = VideoNudge.infer(prof.uploads, McuStore.tz)
            if (inf == null) Toast.makeText(this, "Kam se kam 3 video \"ho gaya\" mark karo, phir main pattern samjhunga", Toast.LENGTH_LONG).show()
            else { McuStore.nudge = inf; Toast.makeText(this, "Set: " + VideoNudge.describe(inf), Toast.LENGTH_LONG).show(); render() }
        })
        c.addView(UiKit.section(this, "Aaj"))
        val k = VideoNudge.dayKey(now, McuStore.tz); val s = McuStore.nudgeState
        val doneToday = s.done[k] ?: 0
        c.addView(UiKit.box(this, ok = doneToday >= st.perDay).apply {
            addView(UiKit.label(this@VideoReminderActivity, if (doneToday >= st.perDay) "✅ Aaj ka video ho gaya ($doneToday)" else "⏳ Aaj ka video baaki ($doneToday/${st.perDay})"))
            if (s.snoozeUntil > now) addView(UiKit.helper(this@VideoReminderActivity, "Snooze: ${TeamLog.hhmm(s.snoozeUntil)} tak"))
            addView(UiKit.helper(this@VideoReminderActivity, "Topic ideas: " + IdeaBank.ideas(prof.interests(now, 4).map { it.first }, 3, (now / 86_400_000L).toInt()).joinToString(" · ")))
        })
        c.addView(UiKit.helper(this, "Quiet hours ${Prefs.quietStart}:00–${Prefs.quietEnd}:00 mein koi reminder nahi. Notification pe \"⏰ 1 ghante baad\" = snooze. Bolke bhi: \"aaj ka video ho gaya\".").apply { layoutParams = UiKit.lp(this@VideoReminderActivity, 10) })
        if (!McuEco.canNotify(this)) c.addView(UiKit.box(this, warn = true).apply { addView(UiKit.label(this@VideoReminderActivity, "❌ Notification permission band hai")); addView(UiKit.helper(this@VideoReminderActivity, "Settings › 🩺 Self-check se allow karo, warna reminder dikhega nahi.")) })
    }
}

class VoiceChatActivity : Activity(), Assistant.ConvoHook {
    val loop = VoiceLoop()
    lateinit var status: TextView; private set
    lateinit var talk: TextView; private set
    lateinit var lastYou: TextView; private set
    lateinit var lastAi: TextView; private set
    private lateinit var chips: LinearLayout
    private val main = Handler(Looper.getMainLooper())
    private var idleCheck: Runnable? = null
    private val stateL: (JState) -> Unit = { s -> onAssistantState(s) }
    private val logL: (LogEntry) -> Unit = { e -> if (e.who == "YOU") lastYou.text = "🗣️ " + e.text else if (e.who != "SYS") { lastAi.text = "🤖 ${e.who}: " + e.text.take(240); loop.noteReply(e.text) } }
    /** v1.33: one-line status override ("net slow", "mic retry") shown under the button until the next state change. */
    private var note: String? = null
    private val thinkTick = object : Runnable { override fun run() { if (loop.state == VoiceLoop.S.THINKING) { act(loop.on(VoiceLoop.Ev.Tick(System.currentTimeMillis()))); main.postDelayed(this, 1000) } } }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b); McuUi.init(this)
        val (root, c, foot) = UiKit.screen(this); setContentView(root); Perms.applyInsets(root)
        c.addView(UiKit.appBar(this, "🎙️ Bol ke baat", { finish() }))
        c.addView(UiKit.helper(this, "Ek baar tap karo, phir bas bolte raho — jawab ke baad wo khud sunega. Naam lo: \"Friday, aaj ka hook likho\" / \"Friday, python loop samjhao\". \"Bas\" ya \"bye\" bolo to band."))
        chips = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }; c.addView(chips)
        talk = UiKit.text(this, "🎙️", 64f, Color.BLACK, bold = true).apply {
            gravity = Gravity.CENTER; isClickable = true; contentDescription = "Talk button"
            setOnClickListener { act(loop.on(VoiceLoop.Ev.Tap)) }
        }
        val wrap = LinearLayout(this).apply { gravity = Gravity.CENTER; layoutParams = UiKit.lp(this@VoiceChatActivity, 24) }
        wrap.addView(talk, LinearLayout.LayoutParams(UiKit.dp(this, 200), UiKit.dp(this, 200)))
        c.addView(wrap)
        status = UiKit.text(this, "", 20f, UiKit.TEXT, bold = true).apply { gravity = Gravity.CENTER; layoutParams = UiKit.lp(this@VoiceChatActivity, 16) }
        c.addView(status)
        lastYou = UiKit.text(this, "", 15f, UiKit.DIM).apply { layoutParams = UiKit.lp(this@VoiceChatActivity, 16) }
        lastAi = UiKit.text(this, "", 16f, UiKit.TEXT).apply { layoutParams = UiKit.lp(this@VoiceChatActivity, 8) }
        c.addView(lastYou); c.addView(lastAi)
        c.addView(UiKit.helper(this, "Beech mein rokna (barge-in): bolte waqt bade button pe tap karo, wo turant chup hoke sunega. Android mic aur speaker ek saath reliably nahi chala sakta, isliye awaaz se beech mein rokna tap se hota hai.").apply { layoutParams = UiKit.lp(this@VoiceChatActivity, 18) })
        c.addView(UiKit.helper(this, "\"Hey Friday\" wake word Settings › Wake word mein pehle se hai (phone ka free recognizer, battery thodi zyada). Hindi/English dono samajhta hai (hi-IN / en-IN, Settings › language)."))
        foot.addView(UiKit.secondary(this, "⏹️ Band karo") { act(loop.on(VoiceLoop.Ev.Stop)); finish() })
        renderChips(); render()
    }
    private fun renderChips() {
        chips.removeAllViews()
        listOf(Persona.JARVIS, Persona.FRIDAY, Persona.EDITH).forEachIndexed { i, p ->
            chips.addView(McuUi.personaChip(this, p, Prefs.persona == p) { Persona.set(p); renderChips(); render() }, LinearLayout.LayoutParams(-2, -2).apply { if (i > 0) marginStart = UiKit.dp(this@VoiceChatActivity, 8); topMargin = UiKit.dp(this@VoiceChatActivity, 10) })
        }
    }
    override fun onStart() { super.onStart(); Assistant.onState(stateL); Assistant.onLog(logL); Assistant.convoHook = this; Assistant.pauseWake(true) }
    override fun onStop() {
        super.onStop(); Assistant.offState(stateL); Assistant.offLog(logL)
        if (Assistant.convoHook === this) Assistant.convoHook = null
        if (loop.state == VoiceLoop.S.LISTENING) Assistant.stopAllListening()
        loop.on(VoiceLoop.Ev.Stop); main.removeCallbacks(thinkTick); Assistant.pauseWake(false)
    }
    /** v1.22: the custom AI he is talking to (AI Creator), if any. */
    private fun customAi(): AiCreator.Ai? = try { AiStore.init(this); AiStore.activeAi() } catch (_: Exception) { null }
    /** Public for tests. */
    fun render() {
        val p = Prefs.persona
        val ca = customAi()
        if (ca != null) {
            talk.background = UiKit.bg(this, ca.color, 100, Color.WHITE, if (loop.state == VoiceLoop.S.LISTENING) 6f else 0f)
            talk.text = when (loop.state) { VoiceLoop.S.LISTENING -> "👂"; VoiceLoop.S.THINKING -> "💭"; VoiceLoop.S.SPEAKING -> "🔊"; else -> ca.emoji }
            status.text = when (loop.state) { VoiceLoop.S.OFF -> "Tap karke ${ca.name} se baat karo"; VoiceLoop.S.PAUSED -> "Ruka hua — tap karke phir bolo"
                else -> "🧪 ${ca.name} · " + when (loop.state) { VoiceLoop.S.LISTENING -> "sun raha/rahi hai… bolo"; VoiceLoop.S.THINKING -> "soch raha/rahi hai…"; else -> "bol raha/rahi hai (tap = rok ke bolo)" } }
            return
        }
        talk.background = UiKit.bg(this, McuUi.color(p), 100, Color.WHITE, if (loop.state == VoiceLoop.S.LISTENING) 6f else 0f)
        talk.text = when (loop.state) { VoiceLoop.S.LISTENING -> "👂"; VoiceLoop.S.THINKING -> "💭"; VoiceLoop.S.SPEAKING -> "🔊"; else -> "🎙️" }
        val ra = if (p == Persona.FRIDAY || p == Persona.EDITH) "rahi" else "raha"   // FRIDAY/EDITH: female verb forms
        status.text = when (loop.state) {
            VoiceLoop.S.OFF -> "Tap karke ${McuStyle.display(p)} se baat karo"
            VoiceLoop.S.LISTENING -> "${McuStyle.display(p)} sun $ra hai… bolo"
            VoiceLoop.S.THINKING -> "${McuStyle.display(p)} soch $ra hai…"
            VoiceLoop.S.SPEAKING -> "${McuStyle.display(p)} bol $ra hai (tap = rok ke bolo)"
            VoiceLoop.S.PAUSED -> "Ruka hua — tap karke phir bolo"
        }
        note?.let { status.text = it }
    }
    private fun act(acts: List<VoiceLoop.Act>) {
        for (a in acts) when (a) {
            VoiceLoop.Act.LISTEN -> Assistant.listenNow(withChirp = true)
            VoiceLoop.Act.STOP_LISTEN -> Assistant.stopAllListening()
            VoiceLoop.Act.STOP_TTS -> Assistant.stopSpeaking()
            VoiceLoop.Act.HANDLE -> { note = null; Assistant.handleText(loop.lastHeard, fromVoice = true); armIdle(); main.removeCallbacks(thinkTick); main.postDelayed(thinkTick, 1000) }
            VoiceLoop.Act.NUDGE -> { note = "👂 Bolo, main sun raha hoon…"; Assistant.listenNow(withChirp = true) }
            VoiceLoop.Act.RETRY_LISTEN -> { note = "🎙️ Mic phir se chalu kar raha hoon…"; val n = loop.errors; main.postDelayed({ if (loop.state == VoiceLoop.S.LISTENING) Assistant.listenNow(withChirp = false) }, VoiceLoop.backoffMs(n, lastErrNet)) }
            VoiceLoop.Act.SHOW_SLOW -> note = "📶 Net slow hai… jawab aa raha hai (tap = rok ke phir bolo)"
            VoiceLoop.Act.SAY_TIMEOUT -> { note = null; Assistant.say("Net bahut slow hai, jawab nahi aaya. Phir se bolo.") }
            VoiceLoop.Act.SAY_MIC_TROUBLE -> { note = null; Assistant.say("Mic baar baar atak raha hai. Button dabake phir bolo.") }
            VoiceLoop.Act.SAY_BYE -> { val ca = customAi(); if (ca != null) { AiStore.active = ""; Assistant.say(if (ca.language == "English") "Bye!" else "Theek hai, bye!", ca.name, ca.voice) } else Assistant.say(McuStyle.line(Prefs.persona, McuStyle.Ev.BYE)) }
            VoiceLoop.Act.SAY_PAUSE -> Assistant.say(McuStyle.line(Prefs.persona, McuStyle.Ev.LISTEN) + " Main yahin hoon, button dabake bolna.")
        }
        renderChips(); render()
    }
    /** A command that speaks nothing (e.g. opened an app) still returns to listening. */
    private fun armIdle() {
        idleCheck?.let { main.removeCallbacks(it) }
        val r = Runnable { if (loop.state == VoiceLoop.S.THINKING && Assistant.state == JState.IDLE && Assistant.pendingFollowUp == null) act(loop.on(VoiceLoop.Ev.Idle)) }
        idleCheck = r; main.postDelayed(r, 4000)
    }
    private fun onAssistantState(s: JState) {
        when (s) {
            JState.SPEAKING -> loop.on(VoiceLoop.Ev.ReplyStarted)
            JState.IDLE -> if (loop.state == VoiceLoop.S.SPEAKING) main.postDelayed({ loop.markReplyEnd(System.currentTimeMillis()); note = null; if (Assistant.state == JState.IDLE && loop.state == VoiceLoop.S.SPEAKING) act(loop.on(VoiceLoop.Ev.ReplyDone)) }, 300)
            else -> {}
        }
        render()
    }
    // Assistant.ConvoHook
    override fun onHeard(text: String): Boolean {
        if (loop.state == VoiceLoop.S.OFF) return false
        if (Assistant.pendingFollowUp != null && !VoiceLoop.isStop(text)) { loop.on(VoiceLoop.Ev.Heard(text)); armIdle(); render(); return false }   // answer to a question goes the normal way
        act(loop.on(VoiceLoop.Ev.Heard(text, System.currentTimeMillis())))
        return true
    }
    override fun onMiss() { act(loop.on(VoiceLoop.Ev.Miss)) }
    private var lastErrNet = false
    override fun onError(code: Int): Boolean {
        if (loop.state != VoiceLoop.S.LISTENING) return false
        lastErrNet = code == android.speech.SpeechRecognizer.ERROR_NETWORK || code == android.speech.SpeechRecognizer.ERROR_NETWORK_TIMEOUT || code == android.speech.SpeechRecognizer.ERROR_SERVER
        act(loop.on(VoiceLoop.Ev.Error(code, lastErrNet))); return true
    }
}

class AgentActivity : Activity() {
    lateinit var body: LinearLayout; private set
    override fun onCreate(b: Bundle?) {
        super.onCreate(b); McuUi.init(this)
        val (root, c, foot) = UiKit.screen(this); setContentView(root); Perms.applyInsets(root)
        c.addView(UiKit.appBar(this, "✅ Multi-step checklist", { finish() }))
        c.addView(UiKit.helper(this, "Ek sentence mein kai kaam bolo — har step sahi AI ko jaata hai. Message bhejna / share jaise bahar jaane wale kaam pehle aapse poochte hain; \"draft\" bolo to sirf likh ke rakhega, bhejega nahi."))
        body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }; c.addView(body)
        foot.addView(UiKit.secondary(this, "⏹️ Baaki steps roko") { McuAgent.stop(); render() })
    }
    override fun onResume() { super.onResume(); McuAgent.listener = { render() }; render() }
    override fun onPause() { super.onPause(); McuAgent.listener = null }
    fun render(steps: List<AgentPlanner.Step> = McuAgent.steps, running: Boolean = McuAgent.running) {
        val c = body; c.removeAllViews()
        if (steps.isEmpty()) {
            c.addView(UiKit.box(this).apply {
                addView(UiKit.label(this@AgentActivity, "Abhi koi multi-step kaam nahi"))
                addView(UiKit.helper(this@AgentActivity, "Bolke dekho:\n• \"Manali trip plan kar bike se, kal 6 baje alarm laga aur mummy ko message draft kar\"\n• \"Friday reel ka hook likh aur Friday python code likh\"\n• \"Torch on kar aur volume full kar\""))
            })
            return
        }
        val done = steps.count { it.status == AgentPlanner.Status.DONE }
        c.addView(UiKit.text(this, if (running) "⏳ Chal raha hai… $done/${steps.size}" else "Khatam: $done/${steps.size} ho gaye", 17f, UiKit.TEXT, bold = true).apply { layoutParams = UiKit.lp(this@AgentActivity, 8) })
        steps.forEach { s ->
            val box = UiKit.box(this, ok = s.status == AgentPlanner.Status.DONE, warn = s.status == AgentPlanner.Status.ASK || s.status == AgentPlanner.Status.FAIL)
            val head = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
            head.addView(UiKit.text(this, AgentPlanner.icon(s.status), 22f), LinearLayout.LayoutParams(UiKit.dp(this, 36), -2))
            head.addView(UiKit.label(this, "${s.index + 1}. ${s.text}"), LinearLayout.LayoutParams(0, -2, 1f))
            box.addView(head)
            val tags = mutableListOf<View>(McuUi.personaChip(this, s.persona, true, null), UiKit.chip(this, s.cat.emoji + " " + s.cat.label))
            if (s.confirm) tags.add(UiKit.chip(this, "🔒 pehle poochega", UiKit.ChipKind.WARN))
            if (s.draft) tags.add(UiKit.chip(this, "📝 sirf draft"))
            box.addView(UiKit.chips(this, tags))
            if (s.note.isNotBlank()) box.addView(UiKit.helper(this, s.note))
            c.addView(box)
        }
    }
}
