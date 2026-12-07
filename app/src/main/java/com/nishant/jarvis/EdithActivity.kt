package com.nishant.jarvis

import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.Icon
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.speech.RecognizerIntent
import android.text.SpannableString
import android.text.Spanned
import android.text.InputType
import android.text.style.BackgroundColorSpan
import android.text.style.ForegroundColorSpan
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** EDITH palette: electric purple + cyan on deep violet-navy (distinct from JARVIS cyan and FRIDAY orange). */
object EdithUi {
    const val BG = 0xFF0C0A1D.toInt()
    const val SURFACE = 0xFF17132E.toInt()
    const val SURFACE2 = 0xFF221B42.toInt()
    const val STROKE = 0xFF3A2C6E.toInt()
    const val PURPLE = 0xFFA855F7.toInt()
    const val CYAN = 0xFF22D3EE.toInt()
    const val TEXT = 0xFFF5F3FF.toInt()
    const val DIM = 0xFFB9B2D9.toInt()
    const val OK = 0xFF34D399.toInt()
    const val WARN = 0xFFFBBF24.toInt()
    const val ERR = 0xFFF87171.toInt()
    const val CODE_BG = 0xFF0A0817.toInt()

    fun bg(color: Int, r: Float, stroke: Int = 0, sw: Int = 0) = GradientDrawable().apply { setColor(color); cornerRadius = r; if (stroke != 0) setStroke(sw, stroke) }
    fun grad(r: Float) = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(0xFF7C3AED.toInt(), 0xFF0E7490.toInt())).apply { cornerRadius = r }
}

/**
 * v1.13 EDITH — AI coder: chat (voice or text, Hinglish) → full website / web app via his free Gemini key, live preview
 * (mobile/desktop), code viewer + editor, version history with undo, projects, ZIP / share / Android Studio project / home-screen app.
 */
class EdithActivity : Activity(), Assistant.EdithTarget {
    companion object {
        const val EXTRA_REQUEST = "request"
        const val EXTRA_PROJECT = "project"
        const val EXTRA_TAB = "tab"
        const val EXTRA_TEMPLATE = "template"   // v1.22: open straight into a starter (AI web apps from AI Creator)
        private const val REQ_VOICE = 7101
        val TABS = listOf("💬 Chat", "👁 Preview", "</> Code", "📁 Projects")
    }

    private var project: Edith.Project? = null
    private var tab = 0
    @Volatile private var busy = false
    @Volatile private var cancel = false
    private var retry: (() -> Unit)? = null

    private lateinit var root: LinearLayout
    private lateinit var subtitle: TextView
    private lateinit var tabRow: LinearLayout
    private lateinit var pages: FrameLayout
    private lateinit var inputBar: LinearLayout
    private lateinit var input: EditText
    // chat
    private lateinit var chatScroll: ScrollView
    private lateinit var chatList: LinearLayout
    private var progressCard: LinearLayout? = null
    private var progressText: TextView? = null
    private var progressBar: ProgressBar? = null
    // preview
    private lateinit var previewPage: LinearLayout
    lateinit var web: EdithWebView
    private lateinit var errBtn: TextView
    private lateinit var modeBtn: TextView
    // code
    private lateinit var codePage: LinearLayout
    private lateinit var fileRow: LinearLayout
    private lateinit var codeView: TextView
    private lateinit var lineNums: TextView
    private lateinit var codeEdit: EditText
    private lateinit var codeScroll: ScrollView
    private lateinit var searchBox: EditText
    private lateinit var searchInfo: TextView
    private lateinit var editBtn: TextView
    private lateinit var changeInfo: TextView
    private var curFile = "index.html"
    private var editing = false
    private var matchIdx = 0
    // projects
    private lateinit var projPage: ScrollView
    private lateinit var projList: LinearLayout

    private val d get() = resources.displayMetrics.density
    private fun dp(v: Int) = (v * d).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = EdithUi.BG
        window.navigationBarColor = EdithUi.BG
        try { Persona.route(Persona.EDITH) } catch (_: Exception) {}
        val pid = intent.getStringExtra(EXTRA_PROJECT) ?: try { Prefs.edithProject } catch (_: Exception) { "" }
        project = if (pid.isNotBlank()) EdithStore.load(this, pid) else null
        build()
        tab = intent.getIntExtra(EXTRA_TAB, 0)
        showTab(tab)
        refreshAll()
        intent.getStringExtra(EXTRA_REQUEST)?.takeIf { it.isNotBlank() }?.let { req -> root.post { send(req, forceNew = project?.files?.isNotEmpty() == true && !looksEdit(req)) } }
        intent.getStringExtra(EXTRA_TEMPLATE)?.let { id -> EdithTemplates.byId(id)?.let { t -> root.post { startTemplate(t) } } }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        intent.getStringExtra(EXTRA_PROJECT)?.let { id -> EdithStore.load(this, id)?.let { open(it) } }
        intent.getStringExtra(EXTRA_REQUEST)?.takeIf { it.isNotBlank() }?.let { send(it, forceNew = project?.files?.isNotEmpty() == true && !looksEdit(it)) }
        intent.getStringExtra(EXTRA_TEMPLATE)?.let { id -> EdithTemplates.byId(id)?.let { startTemplate(it) } }
    }

    override fun onResume() {
        super.onResume(); Assistant.edithTarget = this
        if (Build.VERSION.SDK_INT >= 33 && backCb == null) {
            val cb = android.window.OnBackInvokedCallback { handleBack() }
            backCb = cb; onBackInvokedDispatcher.registerOnBackInvokedCallback(android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT, cb)
        }
    }
    override fun onPause() { super.onPause(); if (Assistant.edithTarget === this) Assistant.edithTarget = null }
    override fun onDestroy() { cancel = true; try { web.destroy() } catch (_: Exception) {}; super.onDestroy() }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() { handleBack() }

    /** Back: Code edit → save prompt-free close, other tabs → Chat, Chat → leave. (Android 13+ uses OnBackInvokedCallback.) */
    private fun handleBack() {
        when {
            editing -> toggleEdit(saveFirst = true)
            tab != 0 -> showTab(0)
            else -> finish()
        }
    }
    private var backCb: android.window.OnBackInvokedCallback? = null

    /** A handed-off request (from JARVIS/FRIDAY voice) is a NEW project unless it clearly talks about the open one. */
    private fun looksEdit(t: String) = Regex("(?i)\\b(isme|is me|ismein|is website|is app|is page|isko|iska|iski|badlo|badal do|change|kar do blue|colou?r|button|font|dark mode|add karo|add kar do|hatao|remove|theek karo|fix)\\b").containsMatchIn(t) && !looksNew(t)

    /** A request for something brand new while a project is open ("naya", "ek aur website", "new project"). */
    private fun looksNew(t: String) = Regex("(?i)\\b(naya|nayi|new|ek aur|dusri|doosri|alag)\\b.{0,30}\\b(website|app|project|page|game)").containsMatchIn(t)

    // ------------------------------------------------------------------ voice routed from the wake loop
    override fun handleEdithText(text: String): Boolean {
        val c = CommandParser.parse(text)
        if (c is Cmd.Stop || c is Cmd.Sleep || c is Cmd.AutoEdit || (c is Cmd.Persona && c.who != Persona.EDITH)) return false
        val t = (c as? Cmd.Edith)?.request ?: text
        runOnUiThread { send(t) }
        return true
    }

    // ------------------------------------------------------------------ layout
    private fun build() {
        root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(EdithUi.BG) }
        // top bar
        val bar = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dp(6), dp(8), dp(10), dp(6)) }
        bar.addView(txt("‹", 30f, EdithUi.TEXT, true).apply { setPadding(dp(10), 0, dp(10), dp(4)); setOnClickListener { finish() }; contentDescription = "Back" })
        bar.addView(avatar(), LinearLayout.LayoutParams(dp(44), dp(44)).apply { marginEnd = dp(10) })
        val tcol = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        tcol.addView(txt("Friday", 19f, EdithUi.PURPLE, true).apply { letterSpacing = 0.12f; setShadowLayer(12f, 0f, 0f, EdithUi.PURPLE) })
        subtitle = txt("AI coder · websites & apps", 13f, EdithUi.DIM).apply { maxLines = 1; isSingleLine = true }
        tcol.addView(subtitle)
        bar.addView(tcol, LinearLayout.LayoutParams(0, -2, 1f))
        bar.addView(pill("＋ New", EdithUi.SURFACE2, EdithUi.TEXT) { newProjectDialog() })
        bar.addView(txt("⋮", 26f, EdithUi.TEXT, true).apply { setPadding(dp(12), 0, dp(4), 0); setOnClickListener { menu() }; contentDescription = "Menu" })
        root.addView(bar)
        // tabs
        tabRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(dp(8), 0, dp(8), dp(6)) }
        TABS.forEachIndexed { i, t ->
            tabRow.addView(TextView(this).apply {
                text = t; textSize = 13.5f; gravity = Gravity.CENTER; typeface = Typeface.DEFAULT_BOLD; setPadding(0, dp(9), 0, dp(9))
                setOnClickListener { showTab(i) }
            }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(3); marginEnd = dp(3) })
        }
        root.addView(tabRow)
        pages = FrameLayout(this)
        root.addView(pages, LinearLayout.LayoutParams(-1, 0, 1f))
        pages.addView(buildChat()); pages.addView(buildPreview()); pages.addView(buildCode()); pages.addView(buildProjects())
        // input
        inputBar = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dp(10), dp(8), dp(10), dp(10)); setBackgroundColor(EdithUi.SURFACE) }
        input = EditText(this).apply {
            hint = "Bolo ya likho: \"ek gym ki website bana do\""; setHintTextColor(0xFF7D74A8.toInt()); setTextColor(EdithUi.TEXT); textSize = 16f
            background = EdithUi.bg(EdithUi.BG, dp(22).toFloat(), EdithUi.STROKE, dp(1)); setPadding(dp(16), dp(10), dp(16), dp(10)); maxLines = 4
            imeOptions = EditorInfo.IME_ACTION_SEND; inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES or InputType.TYPE_TEXT_FLAG_MULTI_LINE
            setOnEditorActionListener { _, a, _ -> if (a == EditorInfo.IME_ACTION_SEND) { sendTyped(); true } else false }
        }
        inputBar.addView(input, LinearLayout.LayoutParams(0, -2, 1f))
        inputBar.addView(round("🎤", EdithUi.SURFACE2) { voice() }.apply { contentDescription = "Bolo" }, LinearLayout.LayoutParams(dp(48), dp(48)).apply { marginStart = dp(8) })
        inputBar.addView(round("➤", EdithUi.PURPLE) { sendTyped() }.apply { contentDescription = "Send" }, LinearLayout.LayoutParams(dp(48), dp(48)).apply { marginStart = dp(8) })
        root.addView(inputBar)
        setContentView(root)
    }

    private fun avatar(): View {
        val iv = ImageView(this)
        val bmp = try { FaceSprites.bitmap(this, Persona.EDITH, "base") } catch (_: Exception) { null }
        if (bmp != null) {
            iv.setImageBitmap(bmp); iv.scaleType = ImageView.ScaleType.CENTER_CROP
            iv.background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setStroke(dp(2), EdithUi.PURPLE) }
            iv.clipToOutline = true
            iv.outlineProvider = object : android.view.ViewOutlineProvider() { override fun getOutline(v: View, o: android.graphics.Outline) { o.setOval(0, 0, v.width, v.height) } }
            return iv
        }
        return TextView(this).apply {
            text = "E"; gravity = Gravity.CENTER; textSize = 20f; setTextColor(Color.WHITE); typeface = Typeface.DEFAULT_BOLD
            background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(EdithUi.PURPLE, EdithUi.CYAN)).apply { shape = GradientDrawable.OVAL }
        }
    }

    private fun showTab(i: Int) {
        tab = i
        for (k in 0 until pages.childCount) pages.getChildAt(k).visibility = if (k == i) View.VISIBLE else if (k == 1) View.INVISIBLE else View.GONE
        for (k in 0 until tabRow.childCount) (tabRow.getChildAt(k) as TextView).apply {
            setTextColor(if (k == i) Color.WHITE else EdithUi.DIM)
            background = if (k == i) EdithUi.grad(dp(14).toFloat()) else EdithUi.bg(EdithUi.SURFACE, dp(14).toFloat(), EdithUi.STROKE, dp(1))
        }
        inputBar.visibility = if (i <= 1) View.VISIBLE else View.GONE
        when (i) { 2 -> renderCode(); 3 -> renderProjects() }
    }

    private fun refreshAll() {
        val p = project
        subtitle.text = if (p == null) "AI coder · websites & apps" else "${p.name} · ${p.files.size} files" + (p.versions.lastOrNull()?.let { " · v${it.n}" } ?: "")
        renderChat()
        loadPreview()
        if (tab == 2) renderCode()
        if (tab == 3) renderProjects()
    }

    // ------------------------------------------------------------------ chat
    private fun buildChat(): View {
        chatScroll = ScrollView(this).apply { isFillViewport = true }
        chatList = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(12), dp(4), dp(12), dp(16)) }
        chatScroll.addView(chatList)
        return chatScroll
    }

    private fun renderChat() {
        chatList.removeAllViews()
        val p = project
        if (p == null || p.chat.isEmpty()) {
            val hero = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; background = EdithUi.grad(dp(20).toFloat()); setPadding(dp(18), dp(16), dp(18), dp(16)) }
            hero.addView(txt("Hi ${try { Prefs.userName.ifBlank { "Nishant" } } catch (_: Exception) { "Nishant" }}, main Friday hoon 👩‍💻", 20f, Color.WHITE, true))
            hero.addView(txt("Bolo kya banana hai — website, web app, game, tool. Main poora code likhti hoon, preview yahin dikhta hai, phir chat se badalte jao.", 14.5f, 0xFFEDE9FE.toInt()).apply { setPadding(0, dp(6), 0, 0) })
            hero.addView(txt("\"mujhe ek coaching class ki website chahiye\"  ·  \"todo app bana do\"", 13f, 0xFFCFFAFE.toInt()).apply { setPadding(0, dp(8), 0, 0) })
            chatList.addView(hero, lp(0))
            chatList.addView(section("⚡ Quick start — ek tap"))
            val grid = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            EdithTemplates.ALL.chunked(2).forEach { pair ->
                val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
                pair.forEach { t -> row.addView(templateCard(t), LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(4); marginEnd = dp(4); topMargin = dp(8) }) }
                if (pair.size == 1) row.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
                grid.addView(row)
            }
            chatList.addView(grid)
            // v1.22: AI wale web apps (the user of the app brings their own free Gemini key; preview uses a safe bridge)
            chatList.addView(section("🤖 AI wale apps — app ke andar AI"))
            val aiGrid = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            EdithAiApps.ALL.chunked(2).forEach { pair ->
                val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
                pair.forEach { t -> row.addView(templateCard(t), LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(4); marginEnd = dp(4); topMargin = dp(8) }) }
                if (pair.size == 1) row.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
                aiGrid.addView(row)
            }
            chatList.addView(aiGrid)
            chatList.addView(txt("App use karne wala apni free Gemini key 🔑 daalega (uske phone mein save). Tumhari key code/ZIP mein kabhi nahi jaati; preview mein Friday ki safe bridge chalti hai.", 12.5f, EdithUi.DIM).apply { setPadding(dp(4), dp(8), dp(4), 0) })
            chatList.addView(pill("🧪 Apni AI banao (AI Creator)", EdithUi.SURFACE2, EdithUi.TEXT) { startActivity(Intent(this, AiCreatorActivity::class.java)) }.apply { layoutParams = lp(10) })
            chatList.addView(pill("🔎 Repo AI: GitHub repo samjho", EdithUi.SURFACE2, EdithUi.TEXT) { RepoAiActivity.open(this, null) }.apply { layoutParams = lp(10) })   // v1.49
            val n = EdithStore.all(this).size
            if (n > 0) chatList.addView(pill("📁 Mere projects ($n)", EdithUi.SURFACE2, EdithUi.TEXT) { showTab(3) }.apply { layoutParams = lp(14) })
        } else {
            val versions = p.versions.associateBy { it.label }
            for ((who, text) in p.chat) chatList.addView(bubble(who, text, if (who == "edith") null else null))
            p.versions.lastOrNull()?.let { v -> chatList.addView(changesCard(p, v)) }
            if (versions.isEmpty()) Unit
        }
        progressCard?.let { (it.parent as? ViewGroup)?.removeView(it); chatList.addView(it) }
        chatScroll.post { chatScroll.fullScroll(View.FOCUS_DOWN) }
    }

    private fun templateCard(t: EdithTemplates.T) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL; setPadding(dp(12), dp(12), dp(12), dp(12)); minimumHeight = dp(96)
        background = EdithUi.bg(EdithUi.SURFACE, dp(16).toFloat(), EdithUi.STROKE, dp(1))
        addView(txt(t.emoji, 24f, Color.WHITE))
        addView(txt(t.name, 15.5f, EdithUi.TEXT, true))
        addView(txt(t.helper, 12.5f, EdithUi.DIM).apply { maxLines = 2 })
        isClickable = true; contentDescription = t.name
        setOnClickListener { startTemplate(t) }
    }

    private fun bubble(who: String, text: String, extra: View?): View {
        val me = who == "you"
        val wrap = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = if (me) Gravity.END else Gravity.START }
        if (!me) wrap.addView(txt("Friday", 11.5f, EdithUi.PURPLE, true).apply { setPadding(dp(6), 0, 0, dp(2)) })
        val tv = txt(text, 15f, if (me) Color.WHITE else EdithUi.TEXT).apply {
            setPadding(dp(14), dp(10), dp(14), dp(10)); setTextIsSelectable(true)
            background = if (me) EdithUi.bg(0xFF6D28D9.toInt(), dp(18).toFloat()) else EdithUi.bg(EdithUi.SURFACE, dp(18).toFloat(), EdithUi.STROKE, dp(1))
        }
        wrap.addView(tv, LinearLayout.LayoutParams(-2, -2).apply { if (me) marginStart = dp(48) else marginEnd = dp(36) })
        extra?.let { wrap.addView(it) }
        wrap.layoutParams = lp(10)
        return wrap
    }

    /** "v3 · 2 files changed" + chips (tap → Code) + Undo / Preview. */
    private fun changesCard(p: Edith.Project, v: Edith.Version): View {
        val card = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(14), dp(12), dp(14), dp(12)); background = EdithUi.bg(0xFF120F26.toInt(), dp(16).toFloat(), 0xFF2B6F80.toInt(), dp(1)) }
        val prev = p.versions.getOrNull(p.versions.size - 2)
        card.addView(txt("v${v.n} · ${v.changes.size} file${if (v.changes.size == 1) "" else "s"} badli · ${time(v.at)}", 13f, EdithUi.CYAN, true))
        val chips = UiKit.FlowRow(this)
        for (c in v.changes) {
            val (add, del) = Edith.lineStats(prev?.files?.get(c.path), v.files[c.path])
            val sign = when (c.kind) { "added" -> "＋"; "deleted" -> "🗑"; else -> "✎" }
            chips.addView(chip("$sign ${c.path}  +$add −$del") { curFile = c.path; showTab(2) })
        }
        card.addView(chips)
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, dp(8), 0, 0) }
        row.addView(pill("👁 Preview", EdithUi.PURPLE, Color.WHITE) { showTab(1) })
        if (p.versions.size >= 2) row.addView(pill("↩ Undo", EdithUi.SURFACE2, EdithUi.TEXT) { undo() }.apply { (layoutParams as? LinearLayout.LayoutParams)?.marginStart = dp(8) })
        card.addView(row)
        card.layoutParams = lp(10)
        return card
    }

    private fun showProgress(stage: String) {
        if (progressCard == null) {
            val c = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(16), dp(14), dp(16), dp(14)); background = EdithUi.bg(EdithUi.SURFACE, dp(18).toFloat(), EdithUi.PURPLE, dp(2)) }
            progressText = txt(stage, 15f, EdithUi.TEXT, true)
            c.addView(progressText)
            progressBar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply { isIndeterminate = true; max = 100 }
            c.addView(progressBar, LinearLayout.LayoutParams(-1, dp(10)).apply { topMargin = dp(10) })
            c.addView(pill("✕ Ruko", EdithUi.SURFACE2, EdithUi.TEXT) { cancel = true; progressText?.text = "Rok rahi hoon…" }.apply { layoutParams = lp(10) })
            c.layoutParams = lp(12)
            progressCard = c
            chatList.addView(c)
        }
        progressText?.text = stage
        chatScroll.post { chatScroll.fullScroll(View.FOCUS_DOWN) }
    }

    private fun onProgress(pr: EdithGen.Progress) = runOnUiThread {
        val files = if (pr.filesTotal > 0) " ${pr.filesDone}/${pr.filesTotal} files" else ""
        val cur = pr.current?.let { " · $it" } ?: ""
        val who = if (pr.stage == "repair") "Friday code theek kar raha hai…" else if (pr.chars < 80) "Friday soch raha hai…" else "Friday likh raha hai…"
        showProgress("$who$files$cur\n${pr.chars / 1000}k characters · ${pr.model}")
        progressBar?.let { b -> if (pr.filesTotal > 0) { b.isIndeterminate = false; b.progress = (100 * (pr.filesDone + 0.5f) / pr.filesTotal).toInt().coerceIn(3, 98) } }
    }

    private fun hideProgress() { progressCard?.let { (it.parent as? ViewGroup)?.removeView(it) }; progressCard = null }

    private fun errorCard(msg: String, canRetry: Boolean) {
        val c = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(16), dp(14), dp(16), dp(14)); background = EdithUi.bg(0xFF2A1220.toInt(), dp(18).toFloat(), EdithUi.ERR, dp(1)) }
        c.addView(txt("⚠️ $msg", 14.5f, EdithUi.TEXT))
        if (canRetry && retry != null) c.addView(pill("🔁 Retry", EdithUi.PURPLE, Color.WHITE) { (c.parent as? ViewGroup)?.removeView(c); retry?.invoke() }.apply { layoutParams = lp(10) })
        c.layoutParams = lp(12)
        chatList.addView(c)
        chatScroll.post { chatScroll.fullScroll(View.FOCUS_DOWN) }
    }

    // ------------------------------------------------------------------ actions
    private fun sendTyped() {
        val t = input.text.toString().trim()
        if (t.isEmpty()) return
        input.setText("")
        send(t)
    }

    fun send(text: String, forceNew: Boolean = false) {
        if (busy) { toast("Boss, kaam ho raha hai…"); return }
        val p0 = project
        val newBuild = forceNew || p0 == null || p0.files.isEmpty()
        val p = if (newBuild) EdithStore.create(this, Edith.nameFrom(text), if (Edith.wantsNativeApp(text)) "android" else "web") else p0!!
        open(p.copy(chat = p.chat + ("you" to text)), save = true)
        run(if (newBuild) EdithPipeline.Mode.BUILD else EdithPipeline.Mode.EDIT, text)
    }

    private fun run(mode: EdithPipeline.Mode, text: String, errors: List<String> = emptyList()) {
        val p = project ?: return
        busy = true; cancel = false
        retry = { run(mode, text, errors) }
        showTab(0)
        showProgress(if (mode == EdithPipeline.Mode.FIX) "Friday errors dekh raha hai…" else "Friday soch raha hai…")
        Thread {
            try {
                val dir = if (mode == EdithPipeline.Mode.BUILD) EdithDeal.next(this, text) else null   // v1.59 dealt design direction
                val r = EdithPipeline.run(p, text, mode, errors, direction = dir, ownKey = EdithAiApps.ownKey()) { prompt, stage ->
                    if (stage == "guard") runOnUiThread { showProgress("Friday design + hacker check kar raha hai…") }
                    EdithGen.call(Edith.SYSTEM, prompt, { onProgress(it) }, { cancel }, stage) }
                runOnUiThread {
                    busy = false; hideProgress()
                    val built = r.ask == null && r.changes.isNotEmpty() && mode != EdithPipeline.Mode.FIX
                    val sayLine = if (built) Masti.maybeFor(Persona.EDITH, r.say, Masti.Ev.BUILD_DONE) else r.say   // v1.14.1 EDITH masti
                    val msg = r.ask ?: (sayLine + (if (r.notes.isNotEmpty()) "\n\n(" + r.notes.joinToString("; ") + ")" else "") +
                        (r.check?.takeIf { r.changes.isNotEmpty() }?.let { "\n" + it.line() } ?: ""))   // v1.59 one tiny line
                    val next = r.project.copy(chat = (r.project.chat + ("edith" to msg)).takeLast(60))
                    open(next, save = true)
                    if (r.ask == null && r.changes.isNotEmpty() && mode != EdithPipeline.Mode.FIX) web.postDelayed({ checkErrorsAfterBuild() }, 3500)
                    if (try { Prefs.edithSpeak } catch (_: Exception) { false }) try { Assistant.say(r.ask ?: (r.say.substringBefore("\n\n").take(220) + if (sayLine != r.say) " " + sayLine.removePrefix(r.say).trim() else "")) } catch (_: Exception) {}
                }
            } catch (e: EdithGen.Cancelled) {
                runOnUiThread { busy = false; hideProgress(); addChat("edith", Masti.lineFor(Persona.EDITH, Masti.Ev.CANCEL, "Theek hai, ruk gayi. Kuch nahi badla.")) }
            } catch (e: NetError) {
                runOnUiThread { busy = false; hideProgress(); errorCard(Edith.errorText(e.code, e.message), true) }
            } catch (e: EdithPipeline.Failed) {
                runOnUiThread { busy = false; hideProgress(); errorCard(e.message ?: "Code adhoora aaya", true) }
            } catch (e: Throwable) {      // v1.65: Throwable — an Error in parse/guard must not kill EDITH silently
                runOnUiThread { busy = false; hideProgress(); errorCard("Friday ke andar bug: " + EdithGuard.reason(e) + ". Ye net ki galti nahi hai. 🔁 Retry dabao.", true) }
            }
        }.start()
    }

    private fun checkErrorsAfterBuild() {
        if (isFinishing || busy) return
        val errs = web.errors.toList()
        if (errs.isEmpty()) return
        val c = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(16), dp(12), dp(16), dp(12)); background = EdithUi.bg(0xFF2A2210.toInt(), dp(16).toFloat(), EdithUi.WARN, dp(1)) }
        c.addView(txt("⚠️ Preview mein ${errs.size} error${if (errs.size == 1) "" else "s"}:\n" + errs.take(3).joinToString("\n") { "• " + it.take(120) }, 13.5f, EdithUi.TEXT))
        c.addView(pill("🛠 Auto-fix errors", EdithUi.PURPLE, Color.WHITE) { (c.parent as? ViewGroup)?.removeView(c); autoFix() }.apply { layoutParams = lp(8) })
        c.layoutParams = lp(10)
        chatList.addView(c); chatScroll.post { chatScroll.fullScroll(View.FOCUS_DOWN) }
    }

    private fun autoFix() {
        val errs = web.errors.toList()
        if (errs.isEmpty()) { toast("Koi error nahi mila ✅"); return }
        addChat("you", "🛠 Auto-fix: ${errs.size} error${if (errs.size == 1) "" else "s"} theek karo")
        run(EdithPipeline.Mode.FIX, "auto-fix", errs)
    }

    private fun startTemplate(t: EdithTemplates.T) {
        if (busy) return
        val starter = EdithStore.starter(this, t.id)
        if (starter != null) {
            val p = EdithStore.create(this, t.name, if (t.app) "android" else "web")
            val now = System.currentTimeMillis()
            val next = Edith.commit(p, starter, "⚡ ${t.name} starter", now).copy(chat = listOf("you" to "⚡ ${t.name}", "edith" to
                "${t.name} ready hai! Preview dekho 👁 — ab bolo kya badalna hai: naam, colours, content, naye sections. Main sirf wahi files badlungi."))
            open(next, save = true); showTab(1)
        } else {
            project = null
            send(t.prompt)
        }
    }

    private fun undo() {
        val p = project ?: return
        val u = Edith.undo(p, System.currentTimeMillis()) ?: return toast("Pehle ka version nahi hai")
        open(u.copy(chat = u.chat + ("edith" to "↩ Undo kar diya — wapas v${p.versions[p.versions.size - 2].n} jaisa.")), save = true)
    }

    private fun addChat(who: String, text: String) { project?.let { open(it.copy(chat = (it.chat + (who to text)).takeLast(60)), save = true) } }

    private fun open(p: Edith.Project, save: Boolean = false) {
        project = p
        if (save) EdithStore.save(this, p)
        try { Prefs.edithProject = p.id } catch (_: Exception) {}
        if (!p.files.containsKey(curFile)) curFile = p.entry
        refreshAll()
    }

    private fun voice() {
        try {
            startActivityForResult(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE, "hi-IN").putExtra(RecognizerIntent.EXTRA_PROMPT, "Friday sun raha hai — kya banana hai?"), REQ_VOICE)
        } catch (_: Exception) { toast("Is phone pe voice input nahi mila — type karo") }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION") super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQ_VOICE && resultCode == RESULT_OK) data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.let { send(it) }
    }

    // ------------------------------------------------------------------ preview
    private fun buildPreview(): View {
        previewPage = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val tools = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dp(8), dp(2), dp(8), dp(6)) }
        modeBtn = pill("📱 Mobile", EdithUi.SURFACE2, EdithUi.TEXT) { web.desktop = !web.desktop; modeBtn.text = if (web.desktop) "🖥 Desktop" else "📱 Mobile" }
        tools.addView(modeBtn)
        tools.addView(pill("🔄", EdithUi.SURFACE2, EdithUi.TEXT) { web.reloadSite() }.apply { contentDescription = "Reload" }, gap())
        tools.addView(pill("🌐 Browser", EdithUi.SURFACE2, EdithUi.TEXT) { openInBrowser() }, gap())
        errBtn = pill("✅ 0", EdithUi.SURFACE2, EdithUi.OK) { autoFix() }.apply { contentDescription = "Errors / Auto-fix" }
        tools.addView(errBtn, gap())
        tools.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
        tools.addView(pill("↩", EdithUi.SURFACE2, EdithUi.TEXT) { undo() }.apply { contentDescription = "Undo" })
        previewPage.addView(tools)
        val frame = FrameLayout(this).apply { setPadding(dp(8), 0, dp(8), dp(8)) }
        web = EdithWebView(this, allowAi = true)
        web.onErrors = { errs -> runOnUiThread { renderErrBtn(errs) } }
        frame.addView(web, FrameLayout.LayoutParams(-1, -1))
        previewPage.addView(frame, LinearLayout.LayoutParams(-1, 0, 1f))
        return previewPage
    }

    private fun renderErrBtn(errs: List<String>) {
        errBtn.text = if (errs.isEmpty()) "✅ 0" else "⚠ ${errs.size} · Fix"
        errBtn.setTextColor(if (errs.isEmpty()) EdithUi.OK else EdithUi.WARN)
    }

    /** v1.65.1: always the CURRENT project — 0 files shows "abhi koi file nahi bani", never the previous site. */
    private fun loadPreview() {
        val p = project
        if (p == null || p.files.isEmpty()) { web.show(emptyMap(), projectId = p?.id); return }
        web.show(p.files, EdithStore.icons(p), p.entry, p.id)
    }

    private fun openInBrowser() {
        val p = project ?: return toast("Pehle kuch banao")
        try {
            val id = p.id
            val port = EdithServer.start { (EdithStore.load(this, id) ?: p).let { EdithStore.webBundle(it) } }
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("http://127.0.0.1:$port/")))
            toast("Chrome mein khul raha hai. ⋮ › 'Install app' / 'Add to Home screen' bhi try kar sakte ho")
        } catch (e: Exception) { toast("Browser nahi khula: ${e.message?.take(60)}") }
    }

    // ------------------------------------------------------------------ code
    private fun buildCode(): View {
        codePage = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(8), 0, dp(8), dp(8)) }
        fileRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        codePage.addView(HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(fileRow) })
        changeInfo = txt("", 12.5f, EdithUi.CYAN).apply { setPadding(dp(4), dp(4), 0, dp(2)) }
        codePage.addView(changeInfo)
        val tools = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, dp(4), 0, dp(6)) }
        searchBox = EditText(this).apply {
            hint = "🔍 Search"; setHintTextColor(0xFF7D74A8.toInt()); setTextColor(EdithUi.TEXT); textSize = 14f; isSingleLine = true
            background = EdithUi.bg(EdithUi.SURFACE, dp(14).toFloat(), EdithUi.STROKE, dp(1)); setPadding(dp(12), dp(6), dp(12), dp(6))
            imeOptions = EditorInfo.IME_ACTION_SEARCH
            setOnEditorActionListener { _, _, _ -> matchIdx = 0; renderCode(); true }
        }
        tools.addView(searchBox, LinearLayout.LayoutParams(0, dp(40), 1f))
        searchInfo = txt("", 12.5f, EdithUi.DIM).apply { setPadding(dp(6), 0, dp(2), 0); setOnClickListener { matchIdx++; renderCode() } }
        tools.addView(searchInfo)
        editBtn = pill("✏️ Edit", EdithUi.SURFACE2, EdithUi.TEXT) { toggleEdit() }
        tools.addView(editBtn, gap())
        tools.addView(pill("📋", EdithUi.SURFACE2, EdithUi.TEXT) { copyCode() }.apply { contentDescription = "Copy code" }, gap())
        codePage.addView(tools)
        val box = FrameLayout(this).apply { background = EdithUi.bg(EdithUi.CODE_BG, dp(12).toFloat(), EdithUi.STROKE, dp(1)) }
        codeScroll = ScrollView(this)
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, dp(8), dp(8), dp(8)) }
        lineNums = mono("").apply { setTextColor(0xFF5B5480.toInt()); gravity = Gravity.END; setPadding(dp(8), 0, dp(8), 0) }
        codeView = mono("").apply { setTextColor(0xFFE4E1F5.toInt()); setTextIsSelectable(true) }
        row.addView(lineNums)
        row.addView(HorizontalScrollView(this).apply { addView(codeView) }, LinearLayout.LayoutParams(0, -2, 1f))
        codeScroll.addView(row)
        box.addView(codeScroll, FrameLayout.LayoutParams(-1, -1))
        codeEdit = EditText(this).apply {
            typeface = Typeface.MONOSPACE; textSize = 12.5f; setTextColor(0xFFE4E1F5.toInt()); setBackgroundColor(Color.TRANSPARENT); gravity = Gravity.TOP
            setPadding(dp(10), dp(8), dp(10), dp(8)); inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            setHorizontallyScrolling(true); visibility = View.GONE
        }
        box.addView(codeEdit, FrameLayout.LayoutParams(-1, -1))
        codePage.addView(box, LinearLayout.LayoutParams(-1, 0, 1f))
        return codePage
    }

    private fun renderCode() {
        val p = project
        fileRow.removeAllViews()
        if (p == null || p.files.isEmpty()) { codeView.text = "Abhi koi code nahi. Chat mein bolo kya banana hai."; lineNums.text = ""; changeInfo.text = ""; return }
        if (!p.files.containsKey(curFile)) curFile = p.entry
        val last = p.versions.lastOrNull()
        val changed = last?.changes?.map { it.path }?.toSet() ?: emptySet()
        for (path in Edith.sortedPaths(p.files.keys)) {
            val on = path == curFile
            fileRow.addView(TextView(this).apply {
                text = (if (path in changed) "● " else "") + fileIcon(path) + " " + path; textSize = 13f; typeface = Typeface.DEFAULT_BOLD
                setTextColor(if (on) Color.WHITE else if (path in changed) EdithUi.CYAN else EdithUi.DIM); setPadding(dp(12), dp(8), dp(12), dp(8))
                background = if (on) EdithUi.grad(dp(12).toFloat()) else EdithUi.bg(EdithUi.SURFACE, dp(12).toFloat(), EdithUi.STROKE, dp(1))
                setOnClickListener { if (editing) toggleEdit(saveFirst = true); curFile = path; matchIdx = 0; renderCode() }
            }, LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(6); topMargin = dp(2) })
        }
        changeInfo.text = if (last == null) "" else "v${last.n}: " + last.label.take(50) + if (last.changes.isNotEmpty()) "  ·  badli: " + last.changes.joinToString { it.path } else ""
        val code = p.files[curFile] ?: ""
        val lines = code.count { it == '\n' } + 1
        lineNums.text = (1..lines).joinToString("\n")
        val sp = SpannableString(if (code.length > 120_000) code.substring(0, 120_000) + "\n… (baaki file Edit mein)" else code)
        for (s in Edith.highlight(curFile, code)) {
            if (s.end > sp.length) continue
            sp.setSpan(ForegroundColorSpan(when (s.tok) {
                Edith.Tok.TAG -> 0xFFF472B6.toInt(); Edith.Tok.ATTR -> 0xFF67E8F9.toInt(); Edith.Tok.STRING -> 0xFFA3E635.toInt()
                Edith.Tok.COMMENT -> 0xFF6B7280.toInt(); Edith.Tok.KEYWORD -> 0xFFC084FC.toInt(); Edith.Tok.NUMBER -> 0xFFFBBF24.toInt(); Edith.Tok.PROP -> 0xFF67E8F9.toInt()
            }), s.start, s.end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        val q = searchBox.text.toString()
        val hits = Edith.search(code, q).filter { it + q.length <= sp.length }
        hits.forEachIndexed { i, h -> sp.setSpan(BackgroundColorSpan(if (i == matchIdx % maxOf(1, hits.size)) 0xFFF59E0B.toInt() else 0x66A855F7), h, h + q.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE) }
        codeView.text = sp
        searchInfo.text = if (q.isBlank()) "" else if (hits.isEmpty()) "0" else "${matchIdx % hits.size + 1}/${hits.size} ▾"
        if (hits.isNotEmpty()) {
            val line = code.substring(0, hits[matchIdx % hits.size]).count { it == '\n' }
            codeScroll.post { codeScroll.scrollTo(0, (line * codeView.lineHeight - dp(80)).coerceAtLeast(0)) }
        }
    }

    private fun fileIcon(p: String) = when { p.endsWith(".html") -> "🌐"; p.endsWith(".css") -> "🎨"; p.endsWith(".js") -> "⚙️"; p.endsWith(".json") -> "🧾"; p.endsWith(".svg") -> "🖼"; else -> "📄" }

    private fun toggleEdit(saveFirst: Boolean = true) {
        val p = project ?: return
        if (!editing) {
            editing = true; codeEdit.setText(p.files[curFile] ?: ""); codeEdit.visibility = View.VISIBLE; codeScroll.visibility = View.GONE; editBtn.text = "💾 Save"
        } else {
            editing = false; codeEdit.visibility = View.GONE; codeScroll.visibility = View.VISIBLE; editBtn.text = "✏️ Edit"
            val newText = codeEdit.text.toString()
            if (saveFirst && newText != p.files[curFile]) {
                val next = Edith.commit(p, p.files + (curFile to newText), "✏️ Manual edit: $curFile", System.currentTimeMillis())
                open(next.copy(chat = next.chat + ("edith" to "Tumhara edit save ho gaya ($curFile) — v${next.versions.last().n}. Undo bhi kar sakte ho.")), save = true)
                toast("Saved ✅")
            } else renderCode()
        }
    }

    private fun copyCode() {
        val code = project?.files?.get(curFile) ?: return
        (getSystemService(CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText(curFile, code))
        toast("$curFile copy ho gaya 📋")
    }

    // ------------------------------------------------------------------ projects + export
    private fun buildProjects(): View {
        projPage = ScrollView(this)
        projList = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(12), 0, dp(12), dp(20)) }
        projPage.addView(projList)
        return projPage
    }

    private fun renderProjects() {
        projList.removeAllViews()
        val p = project
        if (p != null && p.files.isNotEmpty()) {
            projList.addView(section("📤 ${p.name} — bhejo / install karo"))
            val acts = listOf(
                Triple("📦", "ZIP → Downloads", "Download/Friday mein website ZIP (PWA files ke saath)") to { exportZip(false, share = false) },
                Triple("📤", "Share ZIP", "WhatsApp / Drive / Telegram pe bhejo") to { exportZip(false, share = true) },
                Triple("📲", "Home screen pe lagao", "Phone pe app ki tarah icon — offline chalega") to { pinShortcut() },
                Triple("🌐", "Browser mein kholo", "Chrome mein chalao, wahan se 'Install app' bhi") to { openInBrowser() },
                Triple("🤖", "Android Studio project", "Kotlin + Compose ZIP + GitHub Actions (free APK)") to { exportZip(true, share = true) },
                Triple("🚀", "Publish kaise karein?", "Netlify Drop / GitHub Pages — free, Hinglish steps") to { publishHelp() })
            for ((t, a) in acts) projList.addView(actionRow(t.first, t.second, t.third, a))
            projList.addView(section("🕘 History (undo / restore)"))
            for (v in p.versions.reversed().take(12)) projList.addView(versionRow(p, v))
        }
        projList.addView(section("📁 Mere projects"))
        val all = EdithStore.all(this)
        if (all.isEmpty()) projList.addView(txt("Abhi koi project nahi. Chat mein bolo kya banana hai, ya Quick start chuno.", 14f, EdithUi.DIM).apply { setPadding(dp(4), dp(6), 0, 0) })
        for (q in all) projList.addView(projectRow(q, q.id == p?.id))
    }

    private fun actionRow(emoji: String, title: String, helper: String, onClick: () -> Unit) = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dp(12), dp(10), dp(12), dp(10))
        background = EdithUi.bg(EdithUi.SURFACE, dp(14).toFloat(), EdithUi.STROKE, dp(1))
        addView(txt(emoji, 22f, Color.WHITE).apply { gravity = Gravity.CENTER }, LinearLayout.LayoutParams(dp(40), dp(40)).apply { marginEnd = dp(10) })
        val col = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        col.addView(txt(title, 15.5f, EdithUi.TEXT, true)); col.addView(txt(helper, 12.5f, EdithUi.DIM))
        addView(col, LinearLayout.LayoutParams(0, -2, 1f))
        addView(txt("›", 24f, EdithUi.PURPLE, true))
        isClickable = true; contentDescription = title; setOnClickListener { onClick() }
        layoutParams = lp(8)
    }

    private fun versionRow(p: Edith.Project, v: Edith.Version) = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dp(12), dp(8), dp(8), dp(8))
        background = EdithUi.bg(0xFF120F26.toInt(), dp(12).toFloat())
        val col = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        col.addView(txt("v${v.n} · ${v.label}", 14f, if (v == p.versions.last()) EdithUi.CYAN else EdithUi.TEXT, true).apply { maxLines = 1 })
        col.addView(txt(time(v.at) + " · " + v.changes.joinToString { it.path }.ifBlank { "—" }, 12f, EdithUi.DIM).apply { maxLines = 1 })
        addView(col, LinearLayout.LayoutParams(0, -2, 1f))
        if (v != p.versions.last() && v.files.isNotEmpty()) addView(pill("⟲ Restore", EdithUi.SURFACE2, EdithUi.TEXT) {
            Edith.restore(p, v.n, System.currentTimeMillis())?.let { open(it.copy(chat = it.chat + ("edith" to "⟲ v${v.n} wapas laga diya.")), save = true); toast("v${v.n} restore ✅") }
        })
        layoutParams = lp(6)
    }

    private fun projectRow(q: Edith.Project, current: Boolean) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL; setPadding(dp(14), dp(12), dp(14), dp(10))
        background = EdithUi.bg(if (current) EdithUi.SURFACE2 else EdithUi.SURFACE, dp(16).toFloat(), if (current) EdithUi.PURPLE else EdithUi.STROKE, dp(if (current) 2 else 1))
        addView(txt((if (q.kind == "android") "📱 " else "🌐 ") + q.name + (if (current) "  · open" else ""), 16f, EdithUi.TEXT, true))
        addView(txt("${q.files.size} files · v${q.versions.lastOrNull()?.n ?: 0} · ${time(q.updated)}", 12.5f, EdithUi.DIM))
        val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, dp(8), 0, 0) }
        row.addView(pill("Open", EdithUi.PURPLE, Color.WHITE) { open(q); showTab(1) })
        row.addView(pill("✎ Naam", EdithUi.SURFACE2, EdithUi.TEXT) { rename(q) }, gap())
        row.addView(pill("⧉ Copy", EdithUi.SURFACE2, EdithUi.TEXT) { val c = EdithStore.duplicate(this@EdithActivity, q); toast("${c.name} bana diya"); renderProjects() }, gap())
        row.addView(pill("🗑", EdithUi.SURFACE2, EdithUi.ERR) { delete(q) }.apply { contentDescription = "Delete" }, gap())
        addView(HorizontalScrollView(context).apply { isHorizontalScrollBarEnabled = false; addView(row) })
        layoutParams = lp(8)
    }

    private fun rename(q: Edith.Project) {
        val f = EditText(this).apply { setText(q.name); setSelection(q.name.length) }
        AlertDialog.Builder(this).setTitle("Project ka naam").setView(f).setPositiveButton("Save") { _, _ ->
            val n = f.text.toString().trim().take(40)
            if (n.isNotEmpty()) { val r = q.copy(name = n); EdithStore.save(this, r); if (project?.id == q.id) open(r) else renderProjects() }
        }.setNegativeButton("Cancel", null).show()
    }

    private fun delete(q: Edith.Project) {
        AlertDialog.Builder(this).setTitle("Delete \"${q.name}\"?").setMessage("Ye project aur uski history hat jayegi.").setPositiveButton("Delete") { _, _ ->
            EdithStore.delete(this, q.id)
            if (project?.id == q.id) { project = null; try { Prefs.edithProject = "" } catch (_: Exception) {}; refreshAll() }
            renderProjects()
        }.setNegativeButton("Cancel", null).show()
    }

    private fun newProjectDialog() {
        val f = EditText(this).apply { hint = "Kya banana hai? (e.g. coaching class website)" }
        AlertDialog.Builder(this).setTitle("＋ Naya project").setView(f).setPositiveButton("Banao") { _, _ ->
            val t = f.text.toString().trim()
            if (t.isNotEmpty()) send(t, forceNew = true) else { project = null; refreshAll(); showTab(0) }
        }.setNeutralButton("Quick start") { _, _ -> project = null; try { Prefs.edithProject = "" } catch (_: Exception) {}; refreshAll(); showTab(0) }
            .setNegativeButton("Cancel", null).show()
    }

    private fun exportZip(android: Boolean, share: Boolean) {
        val p = project ?: return
        Thread {
            try {
                val f = EdithStore.exportZip(this, p, android)
                val saved = PublicFiles.saveDownload(this, f, f.name, "application/zip")
                runOnUiThread {
                    if (share) {
                        val i = Intent(Intent.ACTION_SEND).setType("application/zip").putExtra(Intent.EXTRA_STREAM, ShareProvider.uri(f))
                            .putExtra(Intent.EXTRA_TEXT, if (android) "${p.name} — Android Studio project (Friday)" else "${p.name} — website (Friday)")
                            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        try { startActivity(Intent.createChooser(i, "ZIP bhejo")) } catch (_: Exception) { toast("Share nahi ho paya") }
                    }
                    toast(if (saved) "✅ Download/Friday/${f.name}" else "ZIP bana, Downloads mein save nahi hua")
                    if (android) addChat("edith", "🤖 Android Studio project ZIP ready: ${f.name}. GitHub pe upload karo → Actions tab → 'Build APK' → Artifacts se APK. Steps ZIP ke README mein hain.")
                }
            } catch (e: Exception) { runOnUiThread { toast("ZIP nahi bana: ${e.message?.take(60)}") } }
        }.start()
    }

    private fun pinShortcut() {
        val p = project ?: return
        if (Build.VERSION.SDK_INT < 26) return toast("Is Android pe nahi hota")
        val sm = getSystemService(ShortcutManager::class.java)
        if (sm == null || !sm.isRequestPinShortcutSupported) return toast("Launcher shortcut allow nahi karta")
        val png = EdithStore.iconPng(p.name, Edith.themeColor(p), 192)
        val info = ShortcutInfo.Builder(this, "edith-" + p.id).setShortLabel(p.name.take(20)).setLongLabel(p.name)
            .setIcon(Icon.createWithBitmap(BitmapFactory.decodeByteArray(png, 0, png.size)))
            .setIntent(Intent(this, EdithRunActivity::class.java).setAction(Intent.ACTION_VIEW).putExtra(EdithRunActivity.EXTRA_ID, p.id)).build()
        sm.requestPinShortcut(info, null)
        toast("'Add' dabao — ${p.name} home screen pe aa jayega 📲")
    }

    private fun publishHelp() {
        // v1.30: one tap → JARVIS Browser opens Netlify Drop and drops this site's ZIP itself (no key; he logs in on Netlify's page once to keep it forever)
        val p = project
        AlertDialog.Builder(this).setTitle("🚀 Website free mein live karo").setMessage(SitePublish.GUIDE).setPositiveButton("🚀 Publish karo") { _, _ ->
            if (p == null || p.files.isEmpty()) toast("Pehle website banao") else SitePublish.start(this, p.name, p.files, "edith:" + p.id)
        }.setNeutralButton("Sirf ZIP") { _, _ -> exportZip(false, share = true) }.setNegativeButton("Baad mein", null).show()
    }

    private fun menu() {
        val items = arrayOf("🧠 Model: " + (try { Prefs.edithModel } catch (_: Exception) { "auto" }), "🔊 Friday bole: " + (if (try { Prefs.edithSpeak } catch (_: Exception) { true }) "ON" else "OFF"),
            "🚀 Publish help", "🔑 Gemini key (Settings)", "↩ Undo last change")
        AlertDialog.Builder(this).setItems(items) { _, w ->
            when (w) {
                0 -> AlertDialog.Builder(this).setTitle("Friday ka Gemini model").setItems(EdithGen.CHOICES.map { it.second }.toTypedArray()) { _, k -> Prefs.edithModel = EdithGen.CHOICES[k].first; toast("Model: " + EdithGen.CHOICES[k].first) }.show()
                1 -> { Prefs.edithSpeak = !Prefs.edithSpeak; toast("Friday bole: " + if (Prefs.edithSpeak) "ON" else "OFF") }
                2 -> publishHelp()
                3 -> KeyHome.open(this, "gemini")
                4 -> undo()
            }
        }.show()
    }

    // ------------------------------------------------------------------ small views
    private fun txt(s: CharSequence, sp: Float, color: Int, bold: Boolean = false) = TextView(this).apply { text = s; textSize = sp; setTextColor(color); if (bold) typeface = Typeface.DEFAULT_BOLD }
    private fun mono(s: String) = TextView(this).apply { text = s; typeface = Typeface.MONOSPACE; textSize = 12.5f; setLineSpacing(0f, 1.15f) }
    private fun section(s: String) = txt(s, 13.5f, EdithUi.CYAN, true).apply { letterSpacing = 0.05f; setPadding(dp(4), dp(18), 0, dp(4)) }
    private fun lp(top: Int) = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(top) }
    private fun gap() = LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(6) }
    private fun pill(s: String, bg: Int, fg: Int, onClick: () -> Unit) = TextView(this).apply {
        text = s; textSize = 13.5f; setTextColor(fg); typeface = Typeface.DEFAULT_BOLD; gravity = Gravity.CENTER
        setPadding(dp(14), dp(9), dp(14), dp(9)); background = EdithUi.bg(bg, dp(20).toFloat(), if (bg == EdithUi.SURFACE2) EdithUi.STROKE else 0, dp(1))
        isClickable = true; setOnClickListener { onClick() }
    }
    private fun chip(s: String, onClick: () -> Unit) = TextView(this).apply {
        text = s; textSize = 12.5f; setTextColor(EdithUi.TEXT); setPadding(dp(10), dp(6), dp(10), dp(6))
        background = EdithUi.bg(EdithUi.SURFACE2, dp(12).toFloat(), EdithUi.STROKE, dp(1)); setOnClickListener { onClick() }
    }
    private fun round(s: String, bg: Int, onClick: () -> Unit) = TextView(this).apply {
        text = s; textSize = 19f; gravity = Gravity.CENTER; setTextColor(Color.WHITE)
        background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(bg) }; setOnClickListener { onClick() }
    }
    private fun time(t: Long) = if (t <= 0) "" else SimpleDateFormat("d MMM, h:mm a", Locale.ENGLISH).format(Date(t))
    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()
}

const val PUBLISH_HELP = """Website ko internet pe live karna (free, laptop nahi chahiye):

1️⃣ Netlify Drop (sabse aasaan)
• JARVIS › Projects › 📦 ZIP → Downloads
• Chrome mein app.netlify.com/drop kholo
• "browse to upload" dabao → Download/JARVIS se ZIP chuno
• Link turant milta hai (xyz.netlify.app). Free account banaoge to link hamesha rahega, warna ~1 ghante mein hat jata hai.

2️⃣ GitHub Pages (hamesha ke liye free)
• github.com pe repo banao (Chrome › Desktop site on)
• Add file › Upload files → ZIP ke andar ki files daalo (index.html sabse upar wale folder mein)
• Settings › Pages › Branch: main › Save
• 1-2 min mein: tumhara-naam.github.io/repo-naam

📲 Install as app: live link Chrome mein kholo › ⋮ › "Install app" / "Add to Home screen". JARVIS manifest + service worker khud daal deta hai, isliye offline bhi chalega.

Sirf apne phone ke liye: Projects › 📲 Home screen pe lagao (bina internet ke chalta hai)."""
