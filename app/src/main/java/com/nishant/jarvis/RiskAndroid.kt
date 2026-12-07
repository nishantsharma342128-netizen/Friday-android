package com.nishant.jarvis

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView

/** v1.53: SharedPreferences store for [RiskPolicy] (mode + "Hamesha allow" set). Nothing secret is stored here. */
class RiskPrefs(ctx: Context) : RiskPolicy.Store {
    private val sp = ctx.applicationContext.getSharedPreferences("jarvis_risk", Context.MODE_PRIVATE)
    override fun mode(): String? = sp.getString("mode", null)
    override fun setMode(m: String) { sp.edit().putString("mode", m).apply() }
    override fun always(): Set<String> = sp.getStringSet("always", null)?.toSet() ?: emptySet()
    override fun setAlways(s: Set<String>) { sp.edit().putStringSet("always", s.toSet()).apply() }
}

/**
 * v1.53 Android glue: the result / question bar (main screen + HUD chips), the one-line ASK with Haan / Nahi / Hamesha, and the
 * Settings row "Permission: Kam / Normal / Har baar" + the remembered "Hamesha allow" list (✕ = revoke).
 */
object RiskUi {
    data class State(val line: String, val buttons: List<Pair<String, String>>, val ok: Boolean = true)
    @Volatile var mainListener: ((State?) -> Unit)? = null
    @Volatile var last: State? = null; private set
    private val h by lazy { Handler(Looper.getMainLooper()) }
    private var clearTok = 0

    fun init(ctx: Context) {
        val app = ctx.applicationContext
        RiskPolicy.useStore(RiskPrefs(app)); RiskPolicy.binder = { RiskPrefs(app) }
        RiskUndo.ui = { s -> if (s == null) { if (last?.buttons?.any { it.second == "undo" || it.second == "ruko" } == true) show(last?.copy(buttons = emptyList()), 2500) } }
    }

    /** Result line + optional Undo/Ruko chip (auto-hides a bit after the window). */
    fun result(line: String, slot: RiskUndo.Slot? = null) {
        val st = State(line, if (slot != null) listOf(RiskUndo.chipLabel(slot) to RiskUndo.chipCommand(slot)) else emptyList())
        show(st, if (slot != null) RiskUndo.WINDOW_MS + 2500 else 6000)
    }
    fun askChips(question: String, act: RiskPolicy.Act) {
        val b = mutableListOf("✅ Haan" to "haan", "❌ Nahi" to "nahi")
        if (act.alwaysOk && RiskPolicy.mode != RiskPolicy.Mode.HAR_BAAR) b.add("♾️ Hamesha" to "haan hamesha")
        show(State(question, b, ok = false), 30_000)
    }
    fun clear() = show(null, 0)

    private fun show(s: State?, hideAfter: Long) {
        last = s
        val tok = ++clearTok
        val run = {
            try { mainListener?.invoke(s) } catch (_: Throwable) {}
            try { JarvisHud.viewForTests?.let { v -> if (s != null) { v.replyText(s.line); v.setChips(s.buttons.map { HudCore.Chip(it.first, it.second) }) } else v.setChips(emptyList()) } } catch (_: Throwable) {}
        }
        try { if (Looper.myLooper() == Looper.getMainLooper()) run() else h.post { run() } } catch (_: Throwable) {}
        if (s != null && hideAfter > 0) try { h.postDelayed({ if (tok == clearTok) { last = null; try { mainListener?.invoke(null) } catch (_: Throwable) {} } }, hideAfter) } catch (_: Throwable) {}
    }

    /** The bar view: "✅ Rahul ko bhej diya: “…”   [↩️ Undo]". Tap on a button = the same words by voice. */
    fun bar(ctx: Context, s: State, onTap: (String) -> Unit = { Assistant.handleText(it, fromVoice = false, source = ActionSource.CHIP) }): View {
        val dp = { v: Int -> UiKit.dp(ctx, v) }
        val row = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(14), dp(10), dp(10), dp(10))
            background = GradientDrawable().apply { cornerRadius = UiKit.dpf(ctx, 18f); setColor(UiKit.SURFACE2); setStroke(dp(2), if (s.ok) UiKit.OK else UiKit.ACCENT) }
        }
        val stacked = s.buttons.size >= 2          // a question: words on top, Haan / Nahi / Hamesha below (big tap targets)
        val btnRow = if (stacked) LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.END; setPadding(0, dp(8), 0, 0) } else row
        if (stacked) row.orientation = LinearLayout.VERTICAL
        row.addView(UiKit.text(ctx, s.line, 15f, UiKit.TEXT, bold = true).apply { maxLines = 3 }, if (stacked) LinearLayout.LayoutParams(-1, -2) else LinearLayout.LayoutParams(0, -2, 1f))
        if (stacked) row.addView(btnRow, LinearLayout.LayoutParams(-1, -2))
        s.buttons.forEach { (label, cmd) ->
            val b = TextView(ctx).apply {
                text = label; textSize = 15f; setTextColor(if (cmd == "nahi") UiKit.TEXT else UiKit.ON_ACCENT); typeface = android.graphics.Typeface.DEFAULT_BOLD
                gravity = Gravity.CENTER; minHeight = dp(44); setPadding(dp(14), dp(6), dp(14), dp(6))
                background = GradientDrawable().apply { cornerRadius = UiKit.dpf(ctx, 22f); setColor(if (cmd == "nahi") UiKit.SURFACE else UiKit.ACCENT) }
                setOnClickListener { onTap(cmd) }
            }
            btnRow.addView(b, LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(8) })
        }
        return row
    }

    /** Settings: "🛡️ Permission: Kam / Normal / Har baar" + "Hamesha allow" list. Simple on purpose ("massy na ho"). */
    fun settingsRow(ctx: Context): View {
        val dp = { v: Int -> UiKit.dp(ctx, v) }
        val box = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(16), dp(14), dp(16), dp(14))
            background = GradientDrawable().apply { cornerRadius = UiKit.dpf(ctx, 18f); setColor(UiKit.SURFACE); setStroke(dp(1), UiKit.STROKE) } }
        fun render() {
            box.removeAllViews()
            box.addView(UiKit.text(ctx, "🛡️  Permission (kab poochhe)", 17f, UiKit.TEXT, bold = true))
            val seg = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, dp(10), 0, dp(6)) }
            RiskPolicy.Mode.values().forEach { m ->
                val on = RiskPolicy.mode == m
                seg.addView(TextView(ctx).apply {
                    text = m.label + if (on) " ✓" else ""
                    textSize = 15f; gravity = Gravity.CENTER; typeface = android.graphics.Typeface.DEFAULT_BOLD; minHeight = dp(46)
                    setTextColor(if (on) UiKit.ON_ACCENT else UiKit.TEXT)
                    background = GradientDrawable().apply { cornerRadius = UiKit.dpf(ctx, 23f); setColor(if (on) UiKit.ACCENT else UiKit.SURFACE2) }
                    setOnClickListener { RiskPolicy.mode = m; render() }
                    contentDescription = "Permission ${m.label}"
                }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = dp(6) })
            }
            box.addView(seg)
            box.addView(UiKit.helper(ctx, RiskPolicy.mode.help))
            val al = RiskPolicy.always()
            box.addView(UiKit.text(ctx, "♾️  Hamesha allow", 15f, UiKit.TEXT, bold = true).apply { setPadding(0, dp(12), 0, dp(2)) })
            if (al.isEmpty()) box.addView(UiKit.helper(ctx, "Koi nahi. Kisi sawaal pe \"haan, hamesha\" bolo — woh type phir nahi poochega."))
            else al.forEach { a ->
                box.addView(LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, dp(4), 0, dp(4))
                    addView(UiKit.text(ctx, "• " + a.label, 14f, UiKit.DIM), LinearLayout.LayoutParams(0, -2, 1f))
                    addView(TextView(ctx).apply { text = "✕ Hatao"; textSize = 14f; setTextColor(UiKit.ACCENT); setPadding(dp(10), dp(6), dp(4), dp(6))
                        contentDescription = "Hamesha allow hatao ${a.label}"; setOnClickListener { RiskPolicy.revoke(a); render() } })
                })
            }
        }
        render()
        return box
    }
}

/** v1.53: the one short question for ASK actions — voice or tap; "Hamesha" remembers the type (where allowed). */
object RiskAsk {
    /** Tests: answer instead of Assistant.ask. */
    @Volatile var askOverride: ((String, (String) -> Unit) -> Unit)? = null
    fun ask(question: String, act: RiskPolicy.Act, yes: () -> Unit, no: () -> Unit = { Assistant.say("Theek hai, nahi kiya.") }) {
        val q = question.trimEnd() + RiskPolicy.hint(act)
        try { RiskUi.askChips(q, act) } catch (_: Throwable) {}
        val cb: (String) -> Unit = { a ->
            try { RiskUi.clear() } catch (_: Throwable) {}
            val ans = RiskPolicy.answer(a)
            if (RiskPolicy.onAnswer(act, a)) {
                if (ans == RiskPolicy.Answer.YES_ALWAYS) try {
                    Assistant.addLog("SYS", if (act.alwaysOk) "♾️ \"${act.label}\" ab bina pooche — Settings → Permission mein hata sakte ho." else "🔒 \"${act.label}\" hamesha poochunga (safety).")
                } catch (_: Throwable) {}
                yes()
            } else no()
        }
        askOverride?.invoke(q, cb) ?: Assistant.ask(q, cb)
    }
}
