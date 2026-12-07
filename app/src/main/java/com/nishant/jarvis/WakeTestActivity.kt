package com.nishant.jarvis

import android.app.Activity
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Paint
import android.os.Bundle
import android.view.View
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView

/**
 * v1.28 🎙️ Wake test: live mic level, what the recognizer is hearing, every trigger with its score + reason (jaga / nahi jaga / confirm / cooldown),
 * sensitivity slider (default 3 = strict), 2-step confirm, TV/music strict mode, screen behaviour. Voice: "wake word test khol".
 */
class WakeTestActivity : Activity() {
    private lateinit var level: LevelBar
    private lateinit var live: TextView
    private lateinit var summary: TextView
    private lateinit var list: LinearLayout
    private lateinit var sensLabel: TextView
    private lateinit var ignored: TextView
    private lateinit var lastAction: TextView
    private lateinit var actions: LinearLayout
    private val tick = object : Runnable {
        override fun run() {
            level.v = if (Assistant.state == JState.WAKE || Assistant.state == JState.LISTENING) Assistant.rms else 0f
            val p = Assistant.wakePartial
            live.text = (if (!Prefs.wakeWord) "⚠️ Wake word OFF hai (upar wala switch ON karo)" else if (Assistant.state == JState.WAKE) "👂 Sun raha hoon…" else "Status: ${Assistant.state.name.lowercase()}") +
                (if (p.isNotBlank()) "\nSuna (adhoora): \"${p.take(60)}\"" else "") + (if (WakeWord.lastHeard.isNotBlank()) "\nAakhri suna: \"${WakeWord.lastHeard.take(60)}\"" else "")
            level.postDelayed(this, 120)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Prefs.init(this)
        val (root, c, f) = UiKit.screen(this); setContentView(root); try { Perms.applyInsets(root) } catch (_: Throwable) {}
        c.addView(UiKit.appBar(this, "🎙️ Wake test", { finish() }))
        // v1.33: the ON/OFF switch lives here too (was only in ⚙️) — one "Wake word" place
        c.addView(UiKit.toggleRow(this, "🎙️", "“Friday” bolke jagao", "ON = bina button ke sunta hai · OFF = mic button se", WakeToggle.isOn()) { on ->
            if (on && !Assistant.hasMic()) Perms.request(this, arrayOf(android.Manifest.permission.RECORD_AUDIO), 41) else WakeToggle.set(this, on) })
        c.addView(UiKit.helper(this, "\"Friday\" bolo (ya \"Hey Friday\"). Har baar neeche dikhega jaga ya nahi, aur kyun. Baat \"Friday\" se shuru ho tabhi jaagta hai (\"Friday torch on\" turant, akela \"Friday\" = chime, phir 6 sec mein kaam bolo). Baaki sab chupchaap ignore."))
        level = LevelBar(this); c.addView(level, UiKit.lp(this, 10, 22))
        live = UiKit.text(this, "", 14f); c.addView(live, UiKit.lp(this, 6))

        // v1.36 (his bug "jarvis bolte hi torch on"): what ran, and WHO triggered it
        c.addView(UiKit.section(this, "Last action — kisne chalaya (v1.36)"))
        lastAction = UiKit.text(this, "", 15f, UiKit.TEXT, bold = true); c.addView(lastAction, UiKit.lp(this, 4))
        actions = UiKit.column(this, 0, 2); c.addView(actions)
        c.addView(UiKit.helper(this, "🎙️ awaaz · 👏 do baar taali · 📳 hilaya · 👆 button · 📡 remote · ✈️ telegram. Torch ab sirf \"torch/flash\" bolne, button dabane ya aapke ON kiye gesture se jalti hai. Kuch galat chale to iska screenshot bhej do."))
        // v1.55: taali / hilana live in ONE place (Settings › More › Jagana › Taali / phone hilana)
        c.addView(UiKit.valueRow(this, "👏", "Taali / phone hilana", "Ek hi jagah: Settings › More › Jagana", "Kholo") { HomeNav.intent(this, "gestures")?.let { startActivity(it) } })


        // v1.34: "sirf JARVIS bolne pe" — the strict gate + what wakes it besides his voice
        c.addView(UiKit.section(this, "Kab jaage (v1.34)"))
        ignored = UiKit.label(this, ""); c.addView(ignored)
        c.addView(UiKit.toggleRow(this, "🎯", "Sirf \"Friday\" naam se jaago", "ON (default): sirf jab baat \"Friday…\" se shuru ho ya akela \"Friday\". Friday ke liye: \"Friday ko bolo…\"", WakeV134Prefs.jarvisOnly) { WakeV134Prefs.jarvisOnly = it })
        c.addView(UiKit.toggleRow(this, "💜", "Friday boss mode", "ON (default): \"Friday\" / \"Hey Friday\" se jaago, Friday phone ka kaam karti hai aur coding Friday ko, video Friday ko deti hai (background mein)", Prefs.bossMode) { Prefs.bossMode = it; if (it) Persona.set(Persona.EDITH) })
        c.addView(UiKit.toggleRow(this, "🔵", "Friday naam se bhi jagao", "OFF (default): sirf Friday naam se jaagta hai. ON: \"Hey Friday\" / \"Friday\" se bhi jaagega, phir bhi kaam Friday hi baantegi", Prefs.wakeOthers) { Prefs.wakeOthers = it })
        // v2.2: wake-word chips — ISHA (always on) and "Hey Google" (toggle, default ON)
        c.addView(UiKit.section(this, "Wake words (v2.2)"))
        c.addView(wakeChipsRow())
        c.addView(UiKit.helper(this, WakeChips.CHIPS.first { it.id == WakeChips.HEY_GOOGLE }.helper))
        c.addView(UiKit.toggleRow(this, "💬", "Follow-up mode", "OFF (default): jawab ke baad wapas so jaata hai. ON: jawab ke baad 5 sec bina naam ke ek aur baat sunta hai", WakeV134Prefs.followUp) { WakeV134Prefs.followUp = it })

        c.addView(UiKit.section(this, "Overlay (v1.34)"))
        c.addView(UiKit.toggleRow(this, "🌀", "Naya Friday HUD overlay", "ON: arc reactor orb + glass card + quick buttons. OFF: purana character / face", BottomFace.hudOn()) { Prefs.pickOverlayStyle(if (it) "hud" else "classic"); JarvisService.refresh(this) })
        c.addView(UiKit.toggleRow(this, "🔵", "Kinare pe chhota dot", "Jawab ke baad overlay chhota glowing dot ban jaata hai (tap = bolo, daba ke rakho = app). Dot ko side mein fenk do to chhup jaata", Prefs.hudDot) { Prefs.hudDot = it; if (it) Prefs.bubble = false; JarvisHud.hiddenByUser = false; JarvisService.refresh(this) /* v1.57.3: one JARVIS button */ })
        c.addView(UiKit.toggleRow(this, "🔔", "Awaaz (chime / tick)", "Jagne pe chhoti chime, kaam hone pe tick", Prefs.hudSounds) { Prefs.hudSounds = it })
        c.addView(UiKit.toggleRow(this, "📳", "Vibration on wake", "\"Friday\" sunte hi halki vibration", Prefs.hudHaptic) { Prefs.hudHaptic = it })

        c.addView(UiKit.section(this, "Sensitivity"))
        sensLabel = UiKit.label(this, ""); c.addView(sensLabel)
        val sb = SeekBar(this).apply { max = 9; progress = WakeLog.sensitivity - 1 }
        sb.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar?, v: Int, fromUser: Boolean) { if (fromUser) WakeLog.sensitivity = v + 1; showSens() }
            override fun onStartTrackingTouch(s: SeekBar?) {}
            override fun onStopTrackingTouch(s: SeekBar?) {}
        })
        c.addView(sb, UiKit.lp(this, 4)); showSens()
        c.addView(UiKit.helper(this, "Kam = sirf saaf \"Friday\" pe jagega (faltu trigger band). Zyada = door/dheeme bolne pe bhi, par galti se jagne ka chance."))

        c.addView(UiKit.section(this, "Settings"))
        c.addView(UiKit.toggleRow(this, "✅", "2-step confirm", "Sirf \"Friday\" bola → beep, phir kaam suna tabhi jagega. \"Friday torch on\" ek saath bolo to turant.", WakeLog.confirm) { WakeLog.confirm = it })
        c.addView(UiKit.toggleRow(this, "📺", "TV/gaana chalte waqt sakht", "Phone pe video/gaana chal raha ho to aur saaf naam chahiye", WakeLog.strictMedia) { WakeLog.strictMedia = it })
        c.addView(UiKit.toggleRow(this, "🌙", "Screen off pe bhi suno", "Screen band hone pe bhi wake word chalu rahe (thodi battery)", WakeLog.screenOffListen) { WakeLog.screenOffListen = it })
        c.addView(UiKit.toggleRow(this, "💡", "Jagne pe screen on karo", "OFF (default): screen band ho to Friday sirf awaaz se jawab dega, screen nahi chhedega", WakeLog.wakeScreenOn) { WakeLog.wakeScreenOn = it })
        c.addView(UiKit.toggleRow(this, "⚡", "Fast face (adhoore shabd pe)", "OFF rakho — yahi purana faltu trigger tha", WakeLog.fastFace) { WakeLog.fastFace = it })

        c.addView(UiKit.section(this, "Har trigger (naya upar)"))
        summary = UiKit.label(this, ""); c.addView(summary)
        list = UiKit.column(this, 0, 4); c.addView(list)
        f.addView(UiKit.secondary(this, "🗑️ Log saaf karo") { WakeLog.clear(); render() })
        f.addView(UiKit.ghost(this, "Purana wake word test (permissions, battery)") { try { startActivity(Intent(this, SettingsActivity::class.java)) } catch (_: Exception) {} })
        render()
    }

    private fun showSens() {
        val s = WakeLog.sensitivity
        sensLabel.text = "Level $s / 10  " + (if (s <= 3) "(sakht — recommended)" else if (s <= 6) "(normal)" else "(aasaan — galti se jag sakta hai)") + String.format(java.util.Locale.ROOT, " · pass mark %.2f", WakeGate.threshold(s))
    }

    fun render() {
        val ev = WakeLog.events().reversed()
        summary.text = WakeGate.summary(ev, System.currentTimeMillis())
        ignored.text = "🤫 Bina \"Friday\" wali baatein chupchaap ignore: ${WakeV134Prefs.ignored} (shabd save nahi hote)"
        list.removeAllViews()
        if (ev.isEmpty()) list.addView(UiKit.helper(this, "Abhi koi trigger nahi. \"Friday\" bolke dekho."))
        renderActions()
        ev.take(45).forEach { e -> list.addView(UiKit.text(this, WakeGate.line(e), 13f, if (e.verdict == WakeGate.Verdict.ACCEPT) UiKit.OK else UiKit.TEXT).apply { setPadding(0, UiKit.dp(this@WakeTestActivity, 6), 0, UiKit.dp(this@WakeTestActivity, 6)) }) }
    }

    fun renderActions() {
        val all = ActionLog.entries().reversed()
        lastAction.text = all.firstOrNull()?.let { "Aakhri: " + ActionLog.line(it) } ?: "Aakhri: abhi tak koi action nahi"
        actions.removeAllViews()
        all.drop(1).take(6).forEach { e -> actions.addView(UiKit.text(this, ActionLog.line(e), 13f, if (e.allowed) UiKit.TEXT else UiKit.ERR)) }
    }

    override fun onResume() { super.onResume(); WakeLog.listener = { runOnUiThread { render() } }; ActionLog.listener = { runOnUiThread { renderActions() } }; level.post(tick) }
    override fun onPause() { super.onPause(); WakeLog.listener = null; ActionLog.listener = null; level.removeCallbacks(tick) }

    class LevelBar(ctx: android.content.Context) : View(ctx) {
        var v = 0f; set(x) { field = x.coerceIn(0f, 1f); invalidate() }
        private val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = UiKit.SURFACE2 }
        private val fg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = UiKit.ACCENT }
        override fun onDraw(c: Canvas) {
            val r = height / 2f
            c.drawRoundRect(0f, 0f, width.toFloat(), height.toFloat(), r, r, bg)
            if (v > 0.01f) c.drawRoundRect(0f, 0f, width * v, height.toFloat(), r, r, fg)
        }
    }

    /** v2.2 chip row: tap a chip to switch it. ISHA is locked on. */
    private fun wakeChipsRow(): View {
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val dp = resources.displayMetrics.density
        val views = ArrayList<Pair<WakeChips.Chip, TextView>>()
        fun paint(c: WakeChips.Chip, tv: TextView) {
            val on = c.locked || c.id in WakeChips.enabled()
            tv.text = (if (on) "✓ " else "+ ") + c.label
            tv.background = android.graphics.drawable.GradientDrawable().apply {
                cornerRadius = 40 * dp
                setColor(if (on) 0xFF7C3AED.toInt() else 0xFF2A2A3A.toInt())
            }
        }
        for (c in WakeChips.CHIPS) {
            val tv = TextView(this).apply {
                textSize = 15f; setTextColor(0xFFFFFFFF.toInt())
                setPadding((16 * dp).toInt(), (10 * dp).toInt(), (16 * dp).toInt(), (10 * dp).toInt())
            }
            paint(c, tv)
            if (!c.locked) tv.setOnClickListener {
                WakeChips.setEnabled(c.id, c.id !in WakeChips.enabled())
                views.forEach { (cc, v) -> paint(cc, v) }
            }
            views.add(c to tv)
            row.addView(tv, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { setMargins(0, 0, (8 * dp).toInt(), 0) })
        }
        return row
    }
}
