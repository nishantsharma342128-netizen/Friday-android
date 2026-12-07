package com.nishant.jarvis

import android.app.Activity
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.Toast

/**
 * v1.63 ONE builder for "this AI's Gemini Live voice" (his 4:21 PM: "voice sari integrate kar de jisse ki mai khud select kar saku… aur sath
 * mai samples bhi"). It sits on top of the two voice pickers that already exist (Settings › Awaaz chuno and the "awaaz badlo" voice screen),
 * so there is no new screen and ONE setting per persona (Prefs.geminiVoiceOf). ▶ = the persona's sample line in that voice through the app's
 * own Gemini Live connection + his key; the clip is saved on the phone after the first play (GeminiVoice cache), so replay is instant / offline.
 */
object V163VoicePicker {
    private const val FIRST = 6

    fun build(a: Activity, persona: String): View {
        val p = persona.lowercase()
        val wrap = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL; tag = "gemini_picker:$p" }
        wrap.addView(UiKit.section(a, "✨ ${GeminiVoiceCore.label(p)} ki Gemini awaaz (live, har jawab)"))
        if (!GeminiVoice.hasKey()) wrap.addView(UiKit.helper(a, "🔑 Gemini key chahiye (Settings › AI Brain) — ▶ sample bhi isi se bante hain.").apply { tag = "gemini_picker_nokey" })
        val list = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL }
        var all = false
        fun render() {
            list.removeAllViews()
            val cur = GeminiVoiceCore.choice(p)
            val vs = GeminiVoiceCore.ordered(p, cur)
            for (v in if (all) vs else vs.take(FIRST)) list.addView(row(a, p, v, v.name == cur) { render() })
            if (!all) list.addView(UiKit.ghost(a, "Saari ${vs.size} Gemini awaazein dekho ▾") { all = true; render() }.apply { tag = "gemini_picker_all" })
        }
        render()
        wrap.addView(list)
        wrap.addView(UiKit.helper(a, "▶ pehli baar Gemini se banta hai (net + tumhari key), phir phone mein save — dobara turant, bina net. 👩 = ladki, 👨 = ladka."))
        return wrap
    }

    private fun toast(a: Activity, s: String) = Toast.makeText(a, s, Toast.LENGTH_SHORT).show()

    private fun row(a: Activity, p: String, v: GeminiVoiceCore.GV, sel: Boolean, changed: () -> Unit): View {
        fun dp(x: Int) = (x * a.resources.displayMetrics.density).toInt()
        val title = (if (v.female) "👩 " else "👨 ") + v.name
        val row = LinearLayout(a).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; minimumHeight = dp(58)
            setPadding(dp(12), dp(6), dp(8), dp(6)); background = UiKit.bg(a, UiKit.SURFACE, 16, if (sel) UiKit.ACCENT else UiKit.STROKE, if (sel) 2.5f else 1f)
            layoutParams = UiKit.lp(a, 8); contentDescription = title; tag = "gvoice:${v.name}"
        }
        row.addView(UiKit.text(a, "▶", 18f, UiKit.ON_ACCENT, bold = true).apply {
            gravity = Gravity.CENTER; background = UiKit.bg(a, UiKit.ACCENT, 24); contentDescription = "Sample suno: ${v.name}"; tag = "gplay"
            setOnClickListener {
                if (!GeminiVoice.hasKey()) { toast(a, "Pehle AI Brain mein Gemini key daalo"); return@setOnClickListener }
                Assistant.stopSpeaking(); toast(a, "▶ ${v.name}…")
                GeminiVoice.preview(a.applicationContext, p, v.name) { why -> a.runOnUiThread { if (why.isNotBlank()) toast(a, "Sample nahi bana: $why (net / Gemini limit check karo)") } }
            } }, LinearLayout.LayoutParams(dp(48), dp(48)).apply { marginEnd = dp(10) })
        val t = UiKit.text(a, (if (sel) "✓ " else "") + title, 16f, if (sel) UiKit.ACCENT else UiKit.TEXT, bold = true)
        t.append("\n"); t.append(android.text.SpannableString(v.vibe + (if (v.name == GeminiVoiceCore.DEFAULTS[p]) " · default" else "")).apply {
            setSpan(android.text.style.ForegroundColorSpan(UiKit.DIM), 0, length, 0); setSpan(android.text.style.RelativeSizeSpan(0.85f), 0, length, 0) })
        row.addView(t, LinearLayout.LayoutParams(0, -2, 1f))
        row.addView(UiKit.text(a, if (sel) "Lagi hai" else "Chuno", 14f, if (sel) UiKit.DIM else UiKit.ACCENT, bold = true).apply {
            gravity = Gravity.CENTER; minWidth = dp(76); minHeight = dp(44); background = UiKit.bg(a, UiKit.SURFACE2, 14); tag = "gchoose"
            contentDescription = "Chuno: ${v.name}"
            if (!sel) setOnClickListener {
                Prefs.setGeminiVoice(p, v.name); Assistant.stopSpeaking()
                toast(a, "✓ ${GeminiVoiceCore.label(p)} ki awaaz: ${v.name}" + if (GeminiVoice.switchValue(a)) "" else " (Gemini awaaz switch OFF hai — Settings › Gemini awaaz)")
                changed()
            } })
        return row
    }
}
