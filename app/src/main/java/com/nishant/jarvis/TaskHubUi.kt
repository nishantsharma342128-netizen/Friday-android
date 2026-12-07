package com.nishant.jarvis

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView

/**
 * v1.67 home panel "ISHA ki team": who does what (ISHA boss · JARVIS coding · FRIDAY content, both under ISHA), the teammate's
 * background job with a progress bar and ISHA's last line, and — when it is ready — "dekhoge?" with Open / Code buttons
 * ("open karo" by voice does the same). One view, fed by [TaskHub.listeners].
 */
class TeamPanel(ctx: Context) : LinearLayout(ctx) {
    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private val rows = HashMap<String, Pair<TextView, TextView>>()
    private val card = LinearLayout(ctx).apply { orientation = VERTICAL }
    private val title = TextView(ctx)
    private val bar = ProgressBar(ctx, null, android.R.attr.progressBarStyleHorizontal).apply { max = 100 }
    private val line = TextView(ctx)
    private val btns = LinearLayout(ctx).apply { orientation = HORIZONTAL }
    var job: TaskHubCore.Job? = null; private set
    var onOpen: (TaskHubCore.Job, Int) -> Unit = { j, tab -> TaskHub.openIntent(context, j, tab)?.let { Actions.launch(it) } }

    init {
        orientation = VERTICAL
        tag = "isha_team_panel"
        setPadding(dp(14), dp(10), dp(14), dp(10))
        background = GradientDrawable().apply { cornerRadius = dp(16).toFloat(); setColor(Color.argb(46, 168, 85, 247)); setStroke(dp(1), Color.argb(120, 168, 85, 247)) }
        addView(TextView(ctx).apply { text = "💜 Friday ki team"; textSize = 15f; typeface = Typeface.DEFAULT_BOLD; setTextColor(Color.rgb(216, 180, 254)) })
        for ((p, emoji, role) in listOf(Triple(Persona.EDITH, "💜", "Boss · phone, baat-cheet, Desk Buddy"), Triple(Persona.JARVIS, "🔵", "Coding · website, app, Idea Lab, hacker guard"),
                Triple(Persona.FRIDAY, "🧡", "YouTube, Insta, video, image, 3D"))) {
            val r = LinearLayout(ctx).apply { orientation = HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, dp(4), 0, 0) }
            val name = TextView(ctx).apply { text = "$emoji ${TaskHubCore.display(p)}" + if (p != Persona.EDITH) "  ↳ Friday ke under" else ""; textSize = 13.5f; typeface = Typeface.DEFAULT_BOLD
                setTextColor(when (p) { Persona.JARVIS -> Color.rgb(127, 246, 255); Persona.FRIDAY -> Color.rgb(255, 190, 130); else -> Color.rgb(216, 180, 254) }) }
            val st = TextView(ctx).apply { textSize = 12.5f; setTextColor(Color.argb(200, 230, 230, 240)); gravity = Gravity.END }
            r.addView(name, LayoutParams(0, -2, 1f)); r.addView(st, LayoutParams(-2, -2))
            addView(r)
            addView(TextView(ctx).apply { text = role; textSize = 11.5f; setTextColor(Color.argb(150, 230, 230, 240)); setPadding(dp(24), 0, 0, 0) })
            rows[p] = name to st
        }
        card.setPadding(dp(12), dp(10), dp(12), dp(10))
        card.background = GradientDrawable().apply { cornerRadius = dp(12).toFloat(); setColor(Color.argb(150, 10, 14, 28)) }
        title.textSize = 14f; title.typeface = Typeface.DEFAULT_BOLD; title.setTextColor(Color.WHITE)
        line.textSize = 13f; line.setTextColor(Color.rgb(216, 180, 254)); line.setPadding(0, dp(6), 0, 0)
        card.addView(title); card.addView(bar, LayoutParams(-1, dp(10)).apply { topMargin = dp(6) }); card.addView(line); card.addView(btns, LayoutParams(-1, -2).apply { topMargin = dp(8) })
        addView(card, LayoutParams(-1, -2).apply { topMargin = dp(10) })
        bind(null, "")
    }

    private fun pill(t: String, bg: Int, click: () -> Unit) = TextView(context).apply {
        text = t; textSize = 13.5f; typeface = Typeface.DEFAULT_BOLD; setTextColor(Color.WHITE); gravity = Gravity.CENTER
        setPadding(dp(14), dp(8), dp(14), dp(8)); background = GradientDrawable().apply { cornerRadius = dp(20).toFloat(); setColor(bg) }
        setOnClickListener { click() }
    }

    /** [say] = ISHA's last line about this job. */
    fun bind(j: TaskHubCore.Job?, say: String) {
        job = j
        for ((p, v) in rows) {
            val busy = j?.takeIf { it.owner == p && it.active }
            v.second.text = when { p == Persona.EDITH -> "aapse baat kar rahi hai"; busy != null -> "⚙️ ${busy.kind.noun} · ${busy.pct}%"; else -> "free" }
        }
        btns.removeAllViews()
        if (j == null) { card.visibility = View.GONE; return }
        card.visibility = View.VISIBLE
        val n = TaskHubCore.display(j.owner)
        when (j.state) {
            TaskHubCore.State.DONE -> {
                title.text = "✅ $n: ${j.kind.noun} ready"; bar.progress = 100
                line.text = "Friday: " + say.ifBlank { TaskHubCore.doneLine(j) }
                if (j.target.isNotBlank()) {
                    btns.addView(pill("👁 Open", Color.rgb(124, 58, 237)) { onOpen(j, 1) })
                    if (j.target.startsWith("edith:")) btns.addView(pill("</> Code", Color.rgb(14, 116, 144)) { onOpen(j, 2) }, LayoutParams(-2, -2).apply { marginStart = dp(8) })
                }
            }
            TaskHubCore.State.FAILED -> { title.text = "⚠️ $n ka kaam ruk gaya"; bar.progress = j.pct; line.text = "Friday: " + say.ifBlank { TaskHubCore.failLine(j, j.error) } }
            TaskHubCore.State.ASK -> { title.text = "❓ $n ko ek jawab chahiye"; bar.progress = j.pct; line.text = "Friday: " + say.ifBlank { TaskHubCore.askLine(j, j.ask) } }
            TaskHubCore.State.CANCELLED -> { title.text = "⏹ $n ka kaam roka"; bar.progress = j.pct; line.text = "" }
            else -> {
                title.text = "⚙️ $n background mein ${j.kind.noun} bana ${if (j.owner == Persona.JARVIS) "raha" else "rahi"} hai · ${j.pct}%"
                bar.progress = j.pct
                line.text = "Friday: " + say.ifBlank { TaskHubCore.startLine(j.kind) }
            }
        }
    }
}
