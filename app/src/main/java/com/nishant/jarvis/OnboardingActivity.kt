package com.nishant.jarvis

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/** Walks through every permission one by one. */
class OnboardingActivity : Activity() {
    private var idx = 0
    private lateinit var box: LinearLayout
    private lateinit var progress: TextView
    private lateinit var stepTitle: TextView
    private lateinit var why: TextView
    private lateinit var note: TextView
    private lateinit var stateView: TextView
    private lateinit var allowBtn: Button
    private lateinit var infoBtn: Button
    private lateinit var nextBtn: Button
    private lateinit var listView: TextView
    private var askedRuntime = HashSet<Int>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // v1.11: 3-slide intro once for new users (before the permission checklist); "Tips dobara dekho" forces it
        val force = intent.getBooleanExtra("forceIntro", false)
        if (savedInstanceState == null && (force || (!Prefs.introSeen && !Prefs.onboarded && !intent.getBooleanExtra("skipIntro", false)))) { showIntro(0, force); return }
        showChecklist()
    }

    private val SLIDES = listOf(
        Triple("🤖", "App khulte hi Friday", "Ye tumhari main AI aur boss hai. Jo bhi kaam bolo, wo khud sahi AI ko degi: code Friday ko, video Friday ko."),
        Triple("🎤", "Bas bol ya likh", "Neeche chat + mic. “Ek website bana” bolo — Friday Friday ko de degi, ready hote hi batayegi, “open karo” bolo."),
        Triple("⚙️", "Baaki sab ek jagah", "Upar kone ka ⚙️: saare features aur settings. Ya bolo: “Friday studio khol”, “app dark kar de”."),
    )

    private fun showIntro(i: Int, force: Boolean) {
        val (root, c, foot) = UiKit.screen(this)
        setContentView(root); Perms.applyInsets(root)
        fun done() { Prefs.introSeen = true; Prefs.v124IntroSeen = true; if (force) finish() else showChecklist() }
        val top = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = android.view.Gravity.END; minimumHeight = Ui.dp(context, 56) }
        top.addView(UiKit.ghost(this, "Skip") { done() }.apply { layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, Ui.dp(context, 52)) })
        c.addView(top)
        val s = SLIDES[i]
        c.addView(UiKit.text(this, s.first, 96f).apply { gravity = android.view.Gravity.CENTER; background = UiKit.bg(context, UiKit.SURFACE, 28, UiKit.STROKE, 1.5f) },
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, Ui.dp(this, 260)).apply { topMargin = Ui.dp(this@OnboardingActivity, 12) })
        c.addView(UiKit.text(this, "TIP ${i + 1} / 3", 13f, UiKit.ACCENT, bold = true).apply { setPadding(0, Ui.dp(context, 22), 0, 0); letterSpacing = 0.1f })
        c.addView(UiKit.text(this, s.second, 26f, UiKit.TEXT, black = true))
        c.addView(UiKit.text(this, s.third, 16f, UiKit.DIM).apply { setPadding(0, Ui.dp(context, 8), 0, 0) })
        c.addView(UiKit.text(this, (0 until 3).joinToString("  ") { if (it == i) "●" else "○" }, 18f, UiKit.ACCENT).apply { gravity = android.view.Gravity.CENTER; setPadding(0, Ui.dp(context, 24), 0, 0) })
        foot.addView(UiKit.primary(this, if (i < 2) "Aage →" else "Shuru karo 🚀") { if (i < 2) showIntro(i + 1, force) else done() })
    }

    private fun showChecklist() {
        val scroll = ScrollView(this)
        scroll.setBackgroundResource(R.drawable.bg_hud)
        box = Ui.column(this, 20)
        scroll.addView(box)
        setContentView(scroll)
        Perms.applyInsets(scroll)

        box.addView(Ui.title(this, "Friday SETUP", 26f))
        box.addView(Ui.body(this, "Namaste ${Prefs.userName}! Friday ko poori power dene ke liye ye permissions ek-ek karke allow karo. Har step pe batata hoon kyun chahiye.", dim = true))
        progress = Ui.section(this, "")
        box.addView(progress)
        stepTitle = Ui.title(this, "", 20f)
        box.addView(stepTitle)
        why = Ui.body(this, "")
        box.addView(why)
        note = Ui.body(this, "", dim = true, size = 13f)
        box.addView(note)
        stateView = Ui.body(this, "")
        box.addView(stateView)
        allowBtn = Ui.button(this, "Allow") { allow() }
        box.addView(allowBtn)
        infoBtn = Ui.button(this, "App info (Allow restricted settings)") { startActivity(Perms.appDetails(this)) }
        box.addView(infoBtn)
        nextBtn = Ui.button(this, "Next ›") { next() }
        box.addView(nextBtn)
        box.addView(Ui.section(this, "Checklist"))
        listView = Ui.body(this, "", size = 13f)
        box.addView(listView)
        box.addView(Ui.button(this, "Finish setup") { finishSetup() })

        // start at the first step that isn't done
        idx = Perms.steps.indexOfFirst { !it.isDone(this) }.let { if (it < 0) Perms.steps.size - 1 else it }
    }

    override fun onResume() {
        super.onResume()
        render()
    }

    private fun render() {
        if (!::progress.isInitialized) return      // v1.11: the intro slides are showing
        val steps = Perms.steps
        val s = steps[idx]
        val done = s.isDone(this)
        progress.text = "STEP ${idx + 1} / ${steps.size}" + if (s.required) "  •  ZAROORI" else "  •  OPTIONAL"
        stepTitle.text = s.title
        why.text = s.why
        note.text = s.extraNote ?: ""
        note.visibility = if (s.extraNote != null) View.VISIBLE else View.GONE
        stateView.text = if (done) "✅ Ho gaya" else "⏳ Abhi allow nahi hai"
        stateView.setTextColor(getColor(if (done) R.color.ok else R.color.warn))
        allowBtn.text = if (s.runtime != null) "Allow" else "Open settings"
        allowBtn.visibility = if (done) View.GONE else View.VISIBLE
        infoBtn.visibility = if (s.title.startsWith("Accessibility") && !done) View.VISIBLE else View.GONE
        nextBtn.text = if (idx == steps.size - 1) "Done ✓" else if (done) "Next ›" else "Skip ›"
        listView.text = steps.joinToString("\n") { (if (it.isDone(this)) "✅ " else if (it.required) "⚠️ " else "▫️ ") + it.title }
    }

    private fun allow() {
        val s = Perms.steps[idx]
        val rt = s.runtime
        if (rt != null) {
            // If the user already denied twice, Android won't show the dialog again -> open app settings.
            if (askedRuntime.contains(idx) && rt.any { !shouldShowRequestPermissionRationale(it) } && !s.isDone(this)) {
                startActivity(Perms.appDetails(this))
            } else {
                askedRuntime.add(idx)
                requestPermissions(rt, 100 + idx)
            }
        } else {
            try { startActivity(s.intent!!(this).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            catch (e: Exception) { startActivity(Perms.appDetails(this)) }
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        render()
        if (Perms.steps[idx].isDone(this)) next()
    }

    private fun next() {
        if (idx >= Perms.steps.size - 1) { finishSetup(); return }
        idx++
        render()
    }

    private fun finishSetup() {
        Prefs.onboarded = true
        if (Assistant.hasMic() && !JarvisService.running) {
            Prefs.wakeWord = true
            JarvisService.start(this)
        }
        val missing = Perms.missingRequired(this)
        Assistant.say(if (missing == 0) "Setup complete. Main ready hoon, ${Prefs.userName}. Bas bolo Friday." else "Setup save ho gaya. $missing zaroori permission abhi baaki hai, SETUP button se kabhi bhi kar lena.")
        finish()
    }
}
