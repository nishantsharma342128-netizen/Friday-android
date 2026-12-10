package com.nishant.jarvis

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.graphics.Typeface
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/**
 * v1.24 ⚙️ "Settings & Tools": the ONE place for everything that is not the JARVIS chat (his ask: "baki sari chijen uper kone mai settings ka
 * icon hoga jisme sari settings hongi"). Built from [HomeRegistry] (the same list chat/voice commands use), grouped, searchable, big rows,
 * Hinglish labels; "Look" (dark/light, colour, text size, animations, AI colours) and the wake ON/OFF on top.
 */
class ToolsActivity : Activity() {
    companion object { const val EXTRA_SECTION = "section" }
    private lateinit var list: LinearLayout
    private lateinit var search: EditText
    private lateinit var root: LinearLayout
    private val lookL: () -> Unit = { runOnUiThread { rebuild() } }

    private fun dp(v: Int) = UiKit.dp(this, v)
    private fun sp(v: Float) = HomeLook.sp(v)

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        // v1.55: "Saare features" is now the 4-card Settings (JARVIS · FRIDAY · EDITH · More) — one list, no second copy here.
        // Only its own sub-pages (live info pills, look, about) still open in this screen.
        if (intent?.getStringExtra(EXTRA_SECTION) == null) { startActivity(SettingsActivity.page(this, SettingsTree.TOP)); finish(); return }
        root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        setContentView(root); Perms.applyInsets(root)
        when (val sec = intent?.getStringExtra(EXTRA_SECTION)) { "look", "live" -> page = sec }
        rebuild()
        if (intent?.getStringExtra(EXTRA_SECTION) == "about") root.post { about() }
    }
    override fun onResume() { super.onResume(); HomeLook.on(lookL); if (::list.isInitialized) render(search.text.toString()) }
    override fun onPause() { HomeLook.off(lookL); super.onPause() }

    private fun rebuild() {
        val q = if (::search.isInitialized) search.text.toString() else ""
        root.removeAllViews(); root.setBackgroundColor(HomeLook.bg); window?.decorView?.setBackgroundColor(HomeLook.bg)
        val bar = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; minimumHeight = dp(60); setPadding(dp(12), dp(6), dp(12), 0) }
        bar.addView(TextView(this).apply { text = "‹"; textSize = 26f; setTextColor(HomeLook.text); gravity = Gravity.CENTER; background = UiKit.bg(context, HomeLook.surface, 24); contentDescription = "Peeche"; setOnClickListener { if (page != null && intent?.getStringExtra(EXTRA_SECTION) == null) { page = null; render(search.text.toString()) } else finish() } },
            LinearLayout.LayoutParams(dp(48), dp(48)).apply { marginEnd = dp(12) })
        bar.addView(TextView(this).apply { text = "🧩 Saare features"; textSize = sp(22f); setTextColor(HomeLook.text); typeface = Typeface.DEFAULT_BOLD }, LinearLayout.LayoutParams(0, -2, 1f))
        root.addView(bar)
        search = EditText(this).apply { hint = "🔍 Dhoondo: editor, wallpaper, PDF, awaaz…"; setText(q); textSize = sp(16f); setTextColor(HomeLook.text); setHintTextColor(HomeLook.dim)
            isSingleLine = true; background = UiKit.bg(context, HomeLook.surface, 24, HomeLook.stroke, 1f); setPadding(dp(16), 0, dp(16), 0)
            addTextChangedListener(object : TextWatcher { override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}; override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun afterTextChanged(s: Editable?) { render(s?.toString() ?: "") } }) }
        root.addView(search, LinearLayout.LayoutParams(-1, dp(50)).apply { setMargins(dp(14), dp(6), dp(14), dp(6)) })
        val sv = ScrollView(this)
        list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(14), 0, dp(14), dp(24)) }
        sv.addView(list); root.addView(sv, LinearLayout.LayoutParams(-1, 0, 1f))
        render(q)
    }

    private fun section(t: String) = TextView(this).apply { text = t.uppercase(); textSize = sp(13f); setTextColor(UiKit.ACCENT); typeface = Typeface.DEFAULT_BOLD; letterSpacing = 0.08f; setPadding(dp(4), dp(18), 0, dp(6)) }

    private fun row(emoji: String, title: String, sub: String, right: String = "›", onClick: () -> Unit): View {
        val r = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; minimumHeight = dp(64); setPadding(dp(12), dp(8), dp(12), dp(8))
            background = UiKit.bg(context, HomeLook.surface, 16, HomeLook.stroke, 1f); isClickable = true; isFocusable = true; contentDescription = title; setOnClickListener { onClick() } }
        r.addView(TextView(this).apply { text = emoji; textSize = 22f; gravity = Gravity.CENTER }, LinearLayout.LayoutParams(dp(40), -2))
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(6), 0, dp(6), 0) }
        col.addView(TextView(this).apply { text = title; textSize = sp(16f); setTextColor(HomeLook.text); typeface = Typeface.DEFAULT_BOLD })
        if (sub.isNotBlank()) col.addView(TextView(this).apply { text = sub; textSize = sp(13f); setTextColor(HomeLook.dim) })
        r.addView(col, LinearLayout.LayoutParams(0, -2, 1f))
        r.addView(TextView(this).apply { text = right; textSize = if (right == "›") 26f else sp(14f); setTextColor(if (right == "›") HomeLook.dim else UiKit.ACCENT); typeface = Typeface.DEFAULT_BOLD })
        return r.also { it.layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6) } }
    }

    private fun pill(label: String, on: Boolean, color: Int = UiKit.ACCENT, click: () -> Unit) = TextView(this).apply {
        text = label; textSize = sp(14f); typeface = Typeface.DEFAULT_BOLD; gravity = Gravity.CENTER; setPadding(dp(14), 0, dp(14), 0); minHeight = dp(42)
        setTextColor(if (on) UiKit.ON_ACCENT else HomeLook.text); background = UiKit.bg(context, if (on) color else HomeLook.surface2, 21, if (on) color else HomeLook.stroke, 1.5f)
        setOnClickListener { click() } }

    private fun hscroll(vararg v: View) = HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false
        addView(LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; v.forEach { addView(it, LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(8) }) } }) }

    private fun setLook(c: ThemeCmd.Change) { val (nl, line) = ThemeCmd.apply(HomeLook.look, c); HomeLook.look = nl; Assistant.addLog("SYS", "🎨 $line") }

    /** v1.33 sub-page of this screen: "look" (theme + HUD + character) or "live" (cricket/news/mausam/rates); null = the home list. */
    private var page: String? = null

    private fun lookBlock() {
        val l = HomeLook.look
        list.addView(hscroll(pill("🌙 Dark", l.dark) { setLook(ThemeCmd.Change.Dark(true)) }, pill("☀️ Light", !l.dark) { setLook(ThemeCmd.Change.Dark(false)) },
            pill("✨ Animations ${if (l.animations) "ON" else "OFF"}", l.animations) { setLook(ThemeCmd.Change.Anim(!l.animations)) }).apply { setPadding(0, dp(8), 0, 0) })
        if (page != "look") return
        val colors = listOf("Orange", "Yellow", "Teal", "Blue", "Green", "Pink", "Purple").map { n -> val c = ThemeCmd.COLORS.values.first { it.first == n }.second
            pill(n, l.accent == c, c) { setLook(ThemeCmd.Change.Accent(n, c)) } }
        list.addView(hscroll(*colors.toTypedArray()).apply { setPadding(0, dp(8), 0, 0) })
        list.addView(hscroll(pill("A−", false) { setLook(ThemeCmd.Change.Text(-1)) }, pill("Text ${(l.textScale * 100).toInt()}%", l.textScale == 1f) { setLook(ThemeCmd.Change.Text(0)) }, pill("A+", false) { setLook(ThemeCmd.Change.Text(+1)) },
            pill("Karen colour", l.jarvisColor != 0, if (l.jarvisColor != 0) l.jarvisColor else 0xFF22D3EE.toInt()) { setLook(ThemeCmd.Change.PersonaColor(Persona.JARVIS, null, null)) },
            pill("↺ Default", false) { setLook(ThemeCmd.Change.Reset) }).apply { setPadding(0, dp(8), 0, 0) })
        list.addView(TextView(this).apply { text = "Bolke bhi: “app dark kar de”, “theme blue kar”, “text bada kar”, “Karen ka colour badal”, “animations band kar”"; textSize = sp(13f); setTextColor(HomeLook.dim); setPadding(dp(4), dp(8), 0, 0) })
        // v1.55: Orb/HUD and Character are their own rows in Settings › More (not repeated here)
    }

    private fun livePills(): View = hscroll(*FeatureHub.LIVE.map { (label, cmd) -> pill(label, false) { HubRecent.add(this, "live_info"); Assistant.handleText(cmd, fromVoice = false); finish() } }.toTypedArray()).apply { setPadding(0, dp(6), 0, 0) }

    private fun wakeRow(f: FeatureHub.Feature): View {
        val on = WakeToggle.isOn()
        return row(f.emoji, f.title, (if (on) "ON — bina button ke sunta hai" else "OFF — mic button se baat karo") + " · tap = test", if (on) "ON ●" else "OFF ○") { openFeature(f) }.also { r ->
            (r as LinearLayout).getChildAt(r.childCount - 1).apply { contentDescription = "Wake ON/OFF"; setPadding(dp(14), dp(10), dp(4), dp(10)); setOnClickListener {
                if (!on && !Assistant.hasMic()) { Perms.request(this@ToolsActivity, arrayOf(android.Manifest.permission.RECORD_AUDIO), 41); return@setOnClickListener }
                WakeToggle.set(this@ToolsActivity, !on); render(search.text.toString()) } }
        }
    }

    private fun featureRow(f: FeatureHub.Feature) {
        when (f.id) {
            "wake_test" -> list.addView(wakeRow(f))
            "look" -> { list.addView(row(f.emoji, f.title, f.sub) { page = "look"; search.setText(""); render("") }); lookBlock() }
            "live_info" -> { list.addView(row(f.emoji, f.title, f.sub) { page = "live"; search.setText(""); render("") }); list.addView(livePills()) }
            else -> list.addView(row(f.emoji, f.title, f.sub) { openFeature(f) })
        }
    }

    fun render(q: String) {
        list.removeAllViews()
        if (page == "look" && q.isBlank()) { list.addView(section("🎨 Look")); lookBlock(); list.addView(row("‹", "Wapas", "Settings pe", "") { finish() }); return }
        if (page == "live" && q.isBlank()) {
            list.addView(section("📡 Live — ek tap"))
            FeatureHub.LIVE.forEach { (label, cmd) -> list.addView(row(label.take(2), label.drop(2).trim(), "Karen chat mein: “$cmd”", "") { HubRecent.add(this, "live_info"); Assistant.handleText(cmd, fromVoice = false); finish() }) }
            list.addView(row("‹", "Wapas", "Settings pe", "") { finish() }); return
        }
        if (q.isBlank()) {
            val recent = HubRecent.get(this).mapNotNull { FeatureHub.byId(it) }.filter { it.section !in FeatureHub.HIDDEN_SECTIONS }
            if (recent.isNotEmpty()) {
                list.addView(section("🕘 Haal hi mein khola"))
                list.addView(hscroll(*recent.map { f -> pill("${f.emoji} ${f.title.substringBefore(" (").take(22)}", false) { openFeature(f) } }.toTypedArray()))
            }
            for (sec in FeatureHub.Section.values()) {
                if (sec in FeatureHub.HIDDEN_SECTIONS) continue
                list.addView(section("${sec.emoji} ${sec.label}"))
                FeatureHub.section(sec).forEach { featureRow(it) }
            }
            list.addView(section("🧹 Chat"))
            list.addView(row("🧹", "Karen chat saaf karo", "Phone pe save hui baatein aur cards hata do (sirf is phone pe thi)", "") {
                AlertDialog.Builder(this).setTitle("Chat saaf karein?").setMessage("Saari purani baatein aur cards hat jayenge.").setPositiveButton("Haan, saaf karo") { _, _ -> ChatStore.clear(); try { Gemini.clear() } catch (_: Throwable) {} }.setNegativeButton("Rehne do", null).show() })
            list.addView(TextView(this).apply { text = "Har cheez bolke bhi khulti hai: “wallpaper laga”, “meri video edit kar”, “Karen python mein game bana”, “app lock khol”"; textSize = sp(13f); setTextColor(HomeLook.dim); setPadding(dp(4), dp(14), 0, 0) })
            return
        }
        val hits = FeatureHub.search(q)
        if (hits.isEmpty()) { list.addView(TextView(this).apply { text = "“$q” nahi mila. Jaise: editor, wallpaper, PDF, Karen, trip, awaaz"; textSize = sp(15f); setTextColor(HomeLook.dim); setPadding(dp(4), dp(18), 0, 0) }); return }
        var lastSec: FeatureHub.Section? = null
        for (h in hits) {
            if (h.feature.section != lastSec) { lastSec = h.feature.section; list.addView(section("${lastSec.emoji} ${lastSec.label}")) }
            val m = h.member
            if (m == null) featureRow(h.feature) else list.addView(row("↳", "${m.emoji} ${m.title}", "${h.feature.title} ke andar") { openId(m.id) })
        }
    }

    private fun openFeature(f: FeatureHub.Feature) {
        when (f.id) {
            "about" -> { HubRecent.add(this, f.id); about() }
            else -> if (!HomeNav.openFeature(this, f)) android.widget.Toast.makeText(this, "${f.title} khul nahi paya", android.widget.Toast.LENGTH_SHORT).show()
        }
    }
    private fun openId(id: String) {
        val d = HomeRegistry.byId(id) ?: return
        when (d.id) {
            "look" -> { page = "look"; search.setText(""); render("") }
            "about" -> about()
            else -> if (d.say != null) { HomeNav.open(this, d); finish() } else if (!HomeNav.open(this, d)) android.widget.Toast.makeText(this, "${d.title} khul nahi paya", android.widget.Toast.LENGTH_SHORT).show()
        }
    }

    private fun about() {
        AlertDialog.Builder(this).setTitle("Karen ${AppVersion.NAME}")
            .setMessage("v1.33: saare features ek jagah — ${FeatureHub.summary()}\n\nNaya simple Karen:\n• App khulte hi Karen, neeche chat + mic\n• “Karen kaha hai” / “Karen kaha hai” → control us AI ke paas\n• “Karen wapas aao” → wapas\n• ⚙️ mein saare features\n• Bolke: “is video ko editing studio mein khol”, “3D scene ko change kar”, “app dark kar de”\n\nSab kuch phone pe; AI jawab aapki free Gemini key se.\n\n" + com.nishant.jarvis.os.KarenApis.CREDITS)
            .setPositiveButton("Theek hai", null).setNeutralButton("Tips dobara") { _, _ -> startActivity(Intent(this, OnboardingActivity::class.java).putExtra("forceIntro", true)) }.show()
    }
}
