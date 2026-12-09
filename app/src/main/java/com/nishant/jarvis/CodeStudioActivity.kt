package com.nishant.jarvis

import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.graphics.Typeface
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognizerIntent
import android.text.Editable
import android.text.Spannable
import android.text.TextWatcher
import android.text.style.ForegroundColorSpan
import android.util.Base64
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.File

/** v1.30 Code Studio projects on disk: filesDir/code_studio/<id>.json (one JSON per project, small). */
object CodeStore {
    private fun dir(ctx: Context) = File(ctx.filesDir, "code_studio").apply { mkdirs() }
    fun list(ctx: Context): List<CodeProject> = (dir(ctx).listFiles() ?: emptyArray()).filter { it.name.endsWith(".json") }.mapNotNull { try { CodeProject.parse(it.readText()) } catch (_: Exception) { null } }.sortedByDescending { it.updated }
    fun load(ctx: Context, id: String): CodeProject? = try { CodeProject.parse(File(dir(ctx), id.replace(Regex("[^A-Za-z0-9_-]"), "") + ".json").readText()) } catch (_: Exception) { null }
    fun save(ctx: Context, p: CodeProject) { File(dir(ctx), p.id + ".json").writeText(p.toJson()); ctx.getSharedPreferences("jarvis_v130", 0).edit().putString("code_last", p.id).apply() }
    fun delete(ctx: Context, id: String) { File(dir(ctx), "$id.json").delete() }
    fun last(ctx: Context): CodeProject? = ctx.getSharedPreferences("jarvis_v130", 0).getString("code_last", null)?.let { load(ctx, it) }
    fun exportZip(ctx: Context, p: CodeProject): File {
        val out = File(File(ctx.filesDir, "edith_export").apply { mkdirs() }, Edith.safeName(p.name) + "-" + p.kind + ".zip")
        out.writeBytes(CodeFiles.zip(p)); return out
    }
}

/** HTTP side of the online runners (Judge0 CE → Wandbox), swappable in tests. */
object CodeRunner {
    @Volatile var post: (String, JSONObject) -> String = { url, body -> Net.postJson(url, body, timeoutMs = 45_000) }
    fun run(p: CodeProject, stdin: String = ""): CodeRunCore.Result {
        val lang = p.lang
        val server = lang.run == CodeLang.Run.SERVER
        val src = if (server) CodeRunCore.serverCheckSource(p) else p.files[p.mainFile] ?: ""
        val tried = ArrayList<String>()
        for (svc in CodeRunCore.plan(p)) {
            try {
                return if (svc == "judge0") CodeRunCore.parseJudge0(post(CodeRunCore.JUDGE0, CodeRunCore.judge0Body(lang, src, stdin)))
                else CodeRunCore.parseWandbox(post(CodeRunCore.WANDBOX, if (server) CodeRunCore.wandboxBody(lang, "check", mapOf("check" to src), stdin) else CodeRunCore.wandboxBody(lang, p.mainFile, p.files, stdin)))
            } catch (e: Exception) { tried.add("$svc: ${e.message?.take(60)}") }
        }
        return CodeRunCore.Result(false, "", "", "", "offline", "—", "").copy(stderr = "Online runner nahi mila (internet?). Try kiya: " + tried.joinToString("; "))
    }
}

/** Pyodide page → app (Python AI/ML runs in the phone's WebView). */
class CodeRunBridge(private val code: String, private val onDone: (String) -> Unit, private val onLog: (String) -> Unit) {
    @JavascriptInterface fun code(): String = code
    @JavascriptInterface fun log(s: String) = onLog(s)
    @JavascriptInterface fun done(json: String) = onDone(json)
}

class CodeStudioActivity : Activity() {
    companion object {
        const val EXTRA_KIND = "kind"; const val EXTRA_ASK = "ask"; const val EXTRA_ID = "id"
        private const val REQ_VOICE = 7401
        @Volatile var current: CodeStudioActivity? = null
        val TOK_COLORS = mapOf(Edith.Tok.KEYWORD to 0xFFC792EA.toInt(), Edith.Tok.STRING to 0xFFC3E88D.toInt(), Edith.Tok.COMMENT to 0xFF6A7F8A.toInt(),
            Edith.Tok.NUMBER to 0xFFF78C6C.toInt(), Edith.Tok.TAG to 0xFF82AAFF.toInt(), Edith.Tok.ATTR to 0xFFFFCB6B.toInt(), Edith.Tok.PROP to 0xFF89DDFF.toInt())
    }
    private var project: CodeProject? = null
    private lateinit var root: FrameLayout
    private var editor: EditText? = null
    private var output: LinearLayout? = null
    private var outScroll: ScrollView? = null
    private var showTree = false
    private var busy: String? = null
    private val ui = Handler(Looper.getMainLooper())
    private var hlPending: Runnable? = null
    private var runWeb: WebView? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Prefs.init(this)
        root = FrameLayout(this).apply { setBackgroundColor(UiKit.BG) }
        setContentView(root); try { Perms.applyInsets(root) } catch (_: Throwable) {}
        handle(intent)
    }
    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); setIntent(intent); handle(intent) }
    override fun onResume() { super.onResume(); current = this }
    override fun onPause() { super.onPause(); saveEditor(); if (current === this) current = null }
    override fun onDestroy() { try { runWeb?.destroy() } catch (_: Exception) {}; super.onDestroy() }

    private fun handle(i: Intent) {
        val kind = i.getStringExtra(EXTRA_KIND); val ask = i.getStringExtra(EXTRA_ASK)
        i.getStringExtra(EXTRA_ID)?.let { id -> CodeStore.load(this, id)?.let { project = it } }
        if (kind != null) {
            val cur = project ?: CodeStore.last(this)
            if (cur != null && cur.kind == kind && ask != null && looksEdit(ask)) project = cur
            else { project = CodeTemplates.newProject(kind, nameFor(ask, kind), System.currentTimeMillis()).also { CodeStore.save(this, it) } }
        } else if (project == null) project = CodeStore.last(this)?.takeIf { ask != null }
        render()
        if (!ask.isNullOrBlank() && project != null && (kind == null || ask.split(' ').size > 3)) edith(ask)
    }
    private fun looksEdit(t: String) = Regex("(?i)\\b(isme|is me|ismein|is project|isko|iska|jod|jodo|add|hata|hatao|badal|change|fix|theek)\\b").containsMatchIn(t)
    private fun nameFor(ask: String?, kind: String): String {
        val a = (ask ?: "").replace(Regex("(?i)\\b(edith|python|py|c\\+\\+|cpp|java|kotlin|golang|go|rust|sql|react|node|express|flask|fastapi|backend|mein|me|ek|bana|banao|bana do|likh|likho|code|program|project|app|ka|ki|ke|do|de|chahiye|please|machine learning|ml|model)\\b"), " ").replace(Regex("\\s+"), " ").trim()
        return a.split(' ').take(4).joinToString(" ").replaceFirstChar { it.uppercase() }.ifBlank { CodeLang.byId(kind).label }
    }

    // ------------------------------------------------------------------ screens
    fun render() { val p = project; if (p == null) renderHome() else renderProject(p) }

    private fun renderHome() {
        val (scr, body, foot) = UiKit.screen(this)
        root.removeAllViews(); root.addView(scr)
        body.addView(UiKit.appBar(this, "💻 Karen Code Studio", { finish() }))
        body.addView(UiKit.helper(this, "Har language: project chuno ya bolo \"Karen, python mein quiz game bana\". File tree, tabs, colourful code, ▶ Run, ZIP export."))
        body.addView(UiKit.section(this, "Naya project"))
        body.addView(UiKit.chips(this, CodeLang.ALL.map { l -> UiKit.chip(this, "${l.emoji} ${l.label}").apply { setOnClickListener { newProject(l.id) } } }))
        val list = CodeStore.list(this)
        if (list.isNotEmpty()) {
            body.addView(UiKit.section(this, "Mere code projects (${list.size})"))
            list.take(30).forEach { q -> body.addView(UiKit.bigCard(this, q.lang.emoji, q.name, "${q.lang.label} · ${q.files.size} files") { project = q; render() }.apply { layoutParams = UiKit.lp(this@CodeStudioActivity, 8) }) }
        }
        // v1.33: EDITH's older web/app projects (v1.13) open from here — one coding entry on the home
        body.addView(UiKit.bigCard(this, "📁", "Purane Karen projects (website / app)", "Jo Karen ne pehle banaye: chat, preview, code") { startActivity(Intent(this, EdithActivity::class.java).putExtra(EdithActivity.EXTRA_TAB, 3)) }.apply { layoutParams = UiKit.lp(this@CodeStudioActivity, 10) })
        body.addView(UiKit.section(this, "Kaise chalta hai"))
        body.addView(UiKit.helper(this, "🌐 HTML/React: app ke andar live preview (offline; React ko pehli baar internet)\n🐍 Python, C, C++, Java, Kotlin, Go, Rust, SQL, JS: free online runner pe chalta hai (internet chahiye, koi key nahi)\n🧠 AI/ML (pandas, scikit-learn, graphs): phone ke andar Pyodide (pehli baar ~30 MB download)\n🧪 Flask / Express backend: code check + free live karne ke steps\n🤖 Android: ZIP → GitHub Actions se APK"))
        foot.addView(UiKit.primary(this, "🎤 Karen ko bolo kya banana hai") { voice() })
    }

    private fun newProject(kind: String) {
        val f = UiKit.field(this, "Project ka naam", CodeLang.byId(kind).label)
        AlertDialog.Builder(this).setTitle("${CodeLang.byId(kind).emoji} Naya project").setView(f).setPositiveButton("Banao") { _, _ ->
            val p = CodeTemplates.newProject(kind, f.text.toString().trim().ifBlank { CodeLang.byId(kind).label }, System.currentTimeMillis())
            CodeStore.save(this, p); project = p; render()
        }.setNegativeButton("Cancel", null).show()
    }

    private fun dp(v: Int) = UiKit.dp(this, v)

    private fun renderProject(p: CodeProject) {
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.removeAllViews(); root.addView(col, FrameLayout.LayoutParams(-1, -1))
        val menuBtn = UiKit.chip(this, "⋮").apply { setOnClickListener { menu() } }
        col.addView(UiKit.appBar(this, "${p.lang.emoji} ${p.name.take(22)}", { saveEditor(); project = null; render() }, menuBtn).apply { setPadding(dp(12), paddingTop, dp(12), paddingBottom) })
        // tabs
        val tabs = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(dp(8), 0, dp(8), dp(4)) }
        tabs.addView(UiKit.chip(this, if (showTree) "📂 Files" else "📁 ${p.files.size}").apply { setOnClickListener { saveEditor(); showTree = !showTree; render() } })
        val open = (p.tabs.ifEmpty { listOf(p.mainFile) } + p.active).distinct().filter { it in p.files }
        open.forEach { f -> tabs.addView(UiKit.chip(this, (if (f == p.active) "● " else "") + f.substringAfterLast('/'), if (f == p.active) UiKit.ChipKind.WARN else UiKit.ChipKind.NORMAL).apply {
            setOnClickListener { switchTo(f) }; setOnLongClickListener { closeTab(f); true } }) }
        col.addView(HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(tabs) })
        // tree or editor
        if (showTree) {
            val sv = ScrollView(this); val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(14), dp(4), dp(14), dp(10)) }
            CodeFiles.tree(p.files.keys).forEach { (d, label, path) ->
                list.addView(UiKit.text(this, "  ".repeat(d) + (if (path == null) "📂 " else fileIcon(label) + " ") + label, 15f, if (path == p.active) UiKit.ACCENT else UiKit.TEXT, bold = path == null).apply {
                    setPadding(dp(4), dp(9), dp(4), dp(9)); if (path != null) { setOnClickListener { showTree = false; switchTo(path) }; setOnLongClickListener { fileMenu(path); true } } })
            }
            list.addView(UiKit.chip(this, "➕ Nayi file").apply { setOnClickListener { addFile() } })
            sv.addView(list); col.addView(sv, LinearLayout.LayoutParams(-1, 0, 1f))
        } else {
            val ed = EditText(this).apply {
                typeface = Typeface.MONOSPACE; textSize = 13f; setTextColor(0xFFE6EDF3.toInt()); setBackgroundColor(0xFF0B1320.toInt())
                gravity = Gravity.TOP or Gravity.START; setHorizontallyScrolling(true); setPadding(dp(10), dp(8), dp(10), dp(8))
                inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE or android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
                setText(p.files[p.active] ?: "")
            }
            editor = ed; colorize(ed, p.active)
            ed.addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun afterTextChanged(s: Editable?) { hlPending?.let { ui.removeCallbacks(it) }; hlPending = Runnable { colorize(ed, project?.active ?: "") }.also { ui.postDelayed(it, 600) } }
            })
            col.addView(ed, LinearLayout.LayoutParams(-1, 0, 1f))
        }
        // output
        val outBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(12), dp(6), dp(12), dp(6)); setBackgroundColor(0xFF06121A.toInt()) }
        output = outBox
        outScroll = ScrollView(this).apply { addView(outBox) }
        busy?.let { outBox.addView(UiKit.text(this, "⏳ $it", 13f, UiKit.DIM)) }
        p.chat.lastOrNull()?.let { (who, t) -> if (busy == null) outBox.addView(UiKit.text(this, (if (who == "edith") "Karen: " else "Tum: ") + t.take(400), 13f, UiKit.DIM)) }
        col.addView(outScroll, LinearLayout.LayoutParams(-1, dp(130)))
        // v1.33: ⌨️ stdin for programs that read input (input()/scanf/cin/Scanner…) — was always empty → EOFError
        stdinBox = null
        if (p.lang.run == CodeLang.Run.ONLINE && (CodeInput.needs(p.files) || savedStdin(p.id).isNotBlank())) {
            val n = CodeInput.reads(p.files)
            val box = EditText(this).apply { hint = "⌨️ Input: program ${if (n > 0) "$n baar" else ""} poochega — har line mein ek jawab"; setText(savedStdin(p.id)); textSize = 13f; typeface = Typeface.MONOSPACE
                setTextColor(0xFFE6EDF3.toInt()); setHintTextColor(0xFF7D8B99.toInt()); setBackgroundColor(0xFF10202C.toInt()); setPadding(dp(10), dp(6), dp(10), dp(6)); minLines = 1; maxLines = 4
                inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE or android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
                contentDescription = "Program input" }
            box.addTextChangedListener(object : TextWatcher { override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}; override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun afterTextChanged(s: Editable?) { saveStdin(p.id, s?.toString() ?: "") } })
            stdinBox = box
            col.addView(box, LinearLayout.LayoutParams(-1, -2).apply { setMargins(dp(8), dp(4), dp(8), 0) })
        }
        // actions
        val actions = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(dp(8), dp(6), dp(8), dp(4)); gravity = Gravity.CENTER_VERTICAL }
        val runLabel = when (p.lang.run) { CodeLang.Run.WEB -> "👁 Preview"; CodeLang.Run.PYODIDE -> "▶ Run (phone)"; CodeLang.Run.SERVER -> "✔ Check"; CodeLang.Run.ANDROID -> "📦 APK steps"; else -> "▶ Run" }
        actions.addView(UiKit.chip(this, runLabel, UiKit.ChipKind.WARN).apply { setOnClickListener { run() } })
        if (p.lang.run == CodeLang.Run.WEB) actions.addView(UiKit.chip(this, "🚀 Publish").apply { setOnClickListener { publish() } })
        actions.addView(UiKit.chip(this, "📦 ZIP").apply { setOnClickListener { export(share = true) } })
        col.addView(HorizontalScrollView(this).apply { addView(actions) })
        val ask = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(dp(8), 0, dp(8), dp(8)); gravity = Gravity.CENTER_VERTICAL }
        val f = UiKit.field(this, "Karen: \"isme login page jod\"", "")
        ask.addView(f, LinearLayout.LayoutParams(0, -2, 1f))
        ask.addView(UiKit.chip(this, "🎤").apply { setOnClickListener { voice() } })
        ask.addView(UiKit.chip(this, "➤").apply { setOnClickListener { val t = f.text.toString().trim(); if (t.isNotEmpty()) { f.setText(""); edith(t) } } })
        col.addView(ask)
    }

    private fun fileIcon(n: String) = when (n.substringAfterLast('.').lowercase()) { "html", "htm" -> "🌐"; "css" -> "🎨"; "js", "jsx", "ts", "mjs" -> "⚙️"; "py" -> "🐍"; "java" -> "☕"; "kt", "kts" -> "🟪"; "c", "h", "cpp", "hpp", "cc" -> "🔧"
        "go" -> "🐹"; "rs" -> "🦀"; "sql" -> "🗄️"; "json" -> "🧾"; "md" -> "📝"; "xml" -> "📐"; "gradle" -> "🐘"; "yml", "yaml" -> "⚙️"; else -> "📄" }

    private fun colorize(ed: EditText, path: String) {
        val t = ed.text ?: return
        t.getSpans(0, t.length, ForegroundColorSpan::class.java).forEach { t.removeSpan(it) }
        try { CodeLang.highlight(path, t.toString()).forEach { s -> TOK_COLORS[s.tok]?.let { c -> if (s.end <= t.length) t.setSpan(ForegroundColorSpan(c), s.start, s.end, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE) } } } catch (_: Exception) {}
    }

    private fun saveEditor() {
        val p = project ?: return; val ed = editor ?: return
        if (showTree) return
        val txt = ed.text?.toString() ?: return
        if (p.files[p.active] != txt && p.active in p.files) { project = p.copy(files = p.files + (p.active to txt), updated = System.currentTimeMillis()); CodeStore.save(this, project!!) }
    }
    private fun switchTo(f: String) { saveEditor(); project = project?.let { it.copy(active = f, tabs = (it.tabs + f).distinct().takeLast(6)) }; project?.let { CodeStore.save(this, it) }; render() }
    private fun closeTab(f: String) { saveEditor(); project = project?.let { p -> val tabs = p.tabs - f; p.copy(tabs = tabs, active = if (p.active == f) tabs.lastOrNull() ?: p.mainFile else p.active) }; render() }
    private fun addFile() {
        val e = UiKit.field(this, "path, jaise utils.py ya pages/login.html", "")
        AlertDialog.Builder(this).setTitle("➕ Nayi file").setView(e).setPositiveButton("Banao") { _, _ ->
            val path = CodeFiles.clean(e.text.toString()) ?: return@setPositiveButton toast("Ye naam nahi chalega")
            project = project?.let { it.copy(files = it.files + (path to ""), active = path, tabs = (it.tabs + path).distinct()) }; project?.let { CodeStore.save(this, it) }; showTree = false; render()
        }.setNegativeButton("Cancel", null).show()
    }
    private fun fileMenu(path: String) {
        AlertDialog.Builder(this).setTitle(path).setItems(arrayOf("🗑️ Delete", "📋 Copy code")) { _, w ->
            when (w) {
                0 -> { project = project?.let { p -> p.copy(files = p.files - path, tabs = p.tabs - path, active = if (p.active == path) p.mainFile else p.active) }; project?.let { CodeStore.save(this, it) }; render() }
                1 -> { (getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager).setPrimaryClip(android.content.ClipData.newPlainText(path, project?.files?.get(path) ?: "")); toast("Copied") }
            }
        }.show()
    }

    private fun out(text: String, color: Int = UiKit.TEXT, clear: Boolean = false) {
        val o = output ?: return
        if (clear) o.removeAllViews()
        o.addView(UiKit.text(this, text, 13f, color).apply { typeface = Typeface.MONOSPACE; setTextIsSelectable(true) })
        outScroll?.post { outScroll?.fullScroll(View.FOCUS_DOWN) }
    }

    // ------------------------------------------------------------------ run
    fun run() {
        saveEditor(); val p = project ?: return
        when (p.lang.run) {
            CodeLang.Run.WEB -> preview(p)
            CodeLang.Run.ANDROID -> { out(CodeTemplates.readme(p) + "\n" + (p.files["README.md"] ?: ""), UiKit.TEXT, clear = true); export(share = true) }
            CodeLang.Run.PYODIDE -> runPyodide(p)
            else -> {
                out("⏳ ${if (p.lang.run == CodeLang.Run.SERVER) "Code check" else "Run"} — free online runner pe (internet chahiye)…", UiKit.DIM, clear = true)
                val stdin = CodeInput.normalize(stdinBox?.text?.toString() ?: savedStdin(p.id))
                if (stdin.isBlank() && CodeInput.needs(p.files)) out("⌨️ Ye program input maangega — neeche Input box mein jawab likh do, warna EOF error aayega.", UiKit.ACCENT)
                Thread {
                    val r = CodeRunner.run(p, stdin)
                    runOnUiThread { showResult(p, r) }
                }.start()
            }
        }
    }

    private fun showResult(p: CodeProject, r: CodeRunCore.Result) {
        output?.removeAllViews()
        out("${if (r.ok) "✅" else "❌"} ${r.status} · ${r.service}${if (r.timeSec.isNotBlank()) " · ${r.timeSec}s" else ""}", if (r.ok) UiKit.OK else UiKit.ERR)
        if (r.stdout.isNotBlank()) out(r.stdout.take(6000))
        if (r.ok && r.error.isNotBlank()) out("⚠️ warnings:\n" + r.error.take(1500), UiKit.DIM)
        if (!r.ok && r.error.isNotBlank()) {
            out(r.error.take(4000), UiKit.ERR)
            CodeRunCore.hint(r.error)?.let { out("💡 $it", UiKit.ACCENT) }
            if (!CodeInput.isEof(r.error)) output?.addView(UiKit.chip(this, "🛠 Karen theek kar").apply { setOnClickListener { edith("Run karne pe ye error aaya, theek karo", r.error) } })   // v1.33: EOF = needs input, not a code bug
        }
        // v1.33 auto-fix loop: EDITH fixes + runs again by herself (max 2 rounds), stops on success or when the program needs his input
        if (autoLeft >= 0) {
            when (AutoFix.next(r.ok, r.error, autoLeft)) {
                AutoFix.Step.DONE -> { out("✅ Auto-fix: ${AutoFix.MAX_ROUNDS - autoLeft} round mein chal gaya", UiKit.OK); autoLeft = -1 }
                AutoFix.Step.FIX_AGAIN -> { val round = AutoFix.MAX_ROUNDS - autoLeft + 1; autoLeft--; edith(AutoFix.ask(round), r.error) }
                AutoFix.Step.NEED_INPUT -> { out("⌨️ Auto-fix ruka: program ko input chahiye — Input box mein likho aur ▶ Run.", UiKit.ACCENT); autoLeft = -1; if (stdinBox == null) render() }
                AutoFix.Step.STOP -> { out("Auto-fix ruka (${AutoFix.MAX_ROUNDS} round ho gaye ya internet nahi). Error upar hai.", UiKit.DIM); autoLeft = -1 }
            }
        } else if (!r.ok && r.error.isNotBlank() && !CodeInput.isEof(r.error) && p.lang.run == CodeLang.Run.ONLINE && r.status != "offline")
            output?.addView(UiKit.chip(this, "⚡ Auto-fix: Karen theek kare + khud chalaye (max ${AutoFix.MAX_ROUNDS})").apply { setOnClickListener { autoLeft = AutoFix.MAX_ROUNDS - 1; edith(AutoFix.ask(1), r.error) } })
        if (p.lang.run == CodeLang.Run.SERVER && r.ok) out("ℹ️ Server online runner pe chal nahi sakta (wo port nahi kholta). Code sahi hai. Free live: ⋮ › ZIP → README ke Render.com steps.", UiKit.DIM)
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun runPyodide(p: CodeProject) {
        out("⏳ Python (Pyodide) phone pe chal raha hai — pehli baar ~30 MB download, 20-60 sec…", UiKit.DIM, clear = true)
        val code = p.files[p.mainFile] ?: ""
        try { runWeb?.destroy() } catch (_: Exception) {}
        val wv = WebView(this); runWeb = wv
        wv.settings.javaScriptEnabled = true; wv.settings.domStorageEnabled = true
        wv.addJavascriptInterface(CodeRunBridge(code, { json -> runOnUiThread { pyDone(p, json) } }, { s -> runOnUiThread { out(s, UiKit.DIM) } }), "JCode")
        val html = try { assets.open("code/pyrun.html").bufferedReader().readText() } catch (_: Exception) { "" }
        wv.loadDataWithBaseURL("https://edith.run/", html, "text/html", "utf-8", null)
    }
    private fun pyDone(p: CodeProject, json: String) {
        val j = try { JSONObject(json) } catch (_: Exception) { JSONObject().put("error", json) }
        output?.removeAllViews()
        val err = j.optString("error", "")
        out("${if (err.isBlank()) "✅" else "❌"} Pyodide (phone pe) · ${j.optInt("ms") / 1000.0}s", if (err.isBlank()) UiKit.OK else UiKit.ERR)
        j.optString("stdout").takeIf { it.isNotBlank() }?.let { out(it.take(6000)) }
        j.optJSONArray("images")?.let { a -> for (i in 0 until a.length()) try {
            val b = Base64.decode(a.getString(i), Base64.DEFAULT); val bmp = BitmapFactory.decodeByteArray(b, 0, b.size)
            output?.addView(ImageView(this).apply { setImageBitmap(bmp); adjustViewBounds = true }, LinearLayout.LayoutParams(-1, -2))
        } catch (_: Exception) {} }
        if (err.isNotBlank()) {
            out(err.take(3000), UiKit.ERR); CodeRunCore.hint(err)?.let { out("💡 $it", UiKit.ACCENT) }
            if (err.contains("torch", true) || err.contains("tensorflow", true)) out("ℹ️ PyTorch/TensorFlow phone pe nahi chalta. ⋮ › ZIP → Google Colab mein chalao (free GPU).", UiKit.DIM)
            output?.addView(UiKit.chip(this, "🛠 Karen theek kar").apply { setOnClickListener { edith("Run karne pe ye error aaya, theek karo", err) } })
        }
        try { runWeb?.destroy() } catch (_: Exception) {}; runWeb = null
    }

    /** HTML/React live preview: project files served from https://edith.preview/ (no file:// limits; relative links + XHR work). */
    @SuppressLint("SetJavaScriptEnabled")
    private fun preview(p: CodeProject) {
        val wv = WebView(this)
        wv.settings.javaScriptEnabled = true; wv.settings.domStorageEnabled = true
        wv.settings.cacheMode = android.webkit.WebSettings.LOAD_NO_CACHE; wv.clearCache(true)   // v1.65.1: never an old cached page
        wv.webViewClient = PreviewClient(p.files)
        wv.loadUrl("https://edith.preview/" + (if ("index.html" in p.files) "index.html" else p.files.keys.firstOrNull { it.endsWith(".html") } ?: "index.html") + "?v=" + System.currentTimeMillis())
        val frame = FrameLayout(this)
        frame.addView(wv, FrameLayout.LayoutParams(-1, -1))
        frame.addView(UiKit.chip(this, "✕ Band karo", UiKit.ChipKind.WARN).apply { setOnClickListener { root.removeView(frame); wv.destroy() } }, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.END).apply { setMargins(0, dp(8), dp(8), 0) })
        root.addView(frame, FrameLayout.LayoutParams(-1, -1))
    }
    class PreviewClient(private val files: Map<String, String>) : WebViewClient() {
        override fun shouldInterceptRequest(view: WebView, req: WebResourceRequest): WebResourceResponse? {
            val u = req.url; if (u.host != "edith.preview") return null
            val path = (u.path ?: "/").trimStart('/').ifBlank { "index.html" }
            val body = files[path] ?: return WebResourceResponse("text/plain", "utf-8", 404, "Not found", emptyMap(), ByteArrayInputStream("404 $path".toByteArray()))
            return WebResourceResponse(PreviewMime.of(path), "utf-8", ByteArrayInputStream(body.toByteArray(Charsets.UTF_8)))
        }
    }

    // ------------------------------------------------------------------ EDITH
    fun edith(ask: String, error: String? = null) {
        saveEditor()
        val p = project ?: CodeTemplates.newProject(CodeLang.detect(ask) ?: "python", nameFor(ask, CodeLang.detect(ask) ?: "python"), System.currentTimeMillis()).also { project = it }
        if (Prefs.apiKey.isBlank()) { autoLeft = -1; project = p.copy(chat = p.chat + ("you" to ask) + ("edith" to "Code likhne ke liye Settings mein apni free Gemini key daalo. Tab tak template se shuru karo aur ▶ Run.")); render(); return }
        busy = "Karen likh raha hai: \"${ask.take(50)}\"…"; project = p.copy(chat = p.chat + ("you" to ask)); render()
        Thread {
            val res = try {
                val txt = com.nishant.jarvis.os.KarenAi.raw("codestudioactivity", CodeGen.system(p.lang), CodeGen.user(p, ask, error), Gemini.CODE_MODELS, maxTokens = 16000, temperature = 0.3)
                val r = CodeGen.parse(txt)
                if (r.files.isEmpty() && r.deleted.isEmpty()) Triple(p, "Karen: " + r.summary.ifBlank { "Koi file nahi badli." }, false)
                else Triple(CodeGen.apply(p, r, System.currentTimeMillis()), r.summary.ifBlank { "Ho gaya." } + "\n✏️ " + (r.files.keys.map { (if (it in p.files) "~ " else "+ ") + it } + r.deleted.map { "− $it" }).joinToString(", ") +
                    (if (r.rejected.isNotEmpty()) "\n⚠️ Ye files nahi li (naam galat): " + r.rejected.joinToString(", ") else ""), true)
            } catch (e: NetError) { Triple(p, GeminiErr.hinglish(e, BrainEngine.meter.resetIst()), false) } catch (e: Exception) { Triple(p, "Abhi nahi ho paya: ${e.message?.take(80)}", false) }
            runOnUiThread {
                busy = null
                val np = res.first.copy(chat = res.first.chat.ifEmpty { p.chat } + ("you" to ask) + ("edith" to res.second))
                project = np; CodeStore.save(this, np); render()
                if (autoLeft >= 0) { if (res.third) run() else { out("Auto-fix: Karen koi file nahi badal payi — error dekh ke khud batao.", UiKit.DIM); autoLeft = -1 } }
                try { Assistant.say(SpeakShort.of(res.second.lineSequence().first()), log = false) } catch (_: Throwable) {}
            }
        }.start()
    }

    // ------------------------------------------------------------------ menu / export / publish
    private fun menu() {
        val p = project ?: return
        val items = mutableListOf("📦 ZIP save + share", "🆕 Naya project", "📁 Saare projects", "✏️ Naam badlo", "🗑️ Project delete")
        if (p.lang.run == CodeLang.Run.WEB) items.add(0, "🚀 Publish (live link)")
        if (p.publishedUrl.isNotBlank()) items.add(0, "🔗 Live: ${p.publishedUrl}")
        AlertDialog.Builder(this).setItems(items.toTypedArray()) { _, w ->
            when (items[w].substringBefore(' ')) {
                "🚀" -> publish(); "📦" -> export(share = true); "🆕", "📁" -> { saveEditor(); project = null; render() }
                "🔗" -> try { startActivity(Intent(this, BrowserActivity::class.java).putExtra(BrowserActivity.EXTRA_URL, p.publishedUrl)) } catch (_: Exception) {}
                "✏️" -> { val f = UiKit.field(this, "Naam", p.name); AlertDialog.Builder(this).setView(f).setPositiveButton("OK") { _, _ -> project = p.copy(name = f.text.toString().ifBlank { p.name }); CodeStore.save(this, project!!); render() }.show() }
                "🗑️" -> AlertDialog.Builder(this).setMessage("\"${p.name}\" delete karein?").setPositiveButton("Delete") { _, _ -> CodeStore.delete(this, p.id); project = null; render() }.setNegativeButton("Nahi", null).show()
            }
        }.show()
    }

    private fun export(share: Boolean) {
        saveEditor(); val p = project ?: return
        Thread {
            try {
                val f = CodeStore.exportZip(this, p)
                val saved = PublicFiles.saveDownload(this, f, f.name, "application/zip")
                runOnUiThread {
                    toast(if (saved) "✅ Download/Karen/${f.name}" else "ZIP bana: ${f.name}")
                    if (share) try { startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("application/zip").putExtra(Intent.EXTRA_STREAM, ShareProvider.uri(f))
                        .putExtra(Intent.EXTRA_TEXT, "${p.name} — ${p.lang.label} (Karen)").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), "ZIP bhejo")) } catch (_: Exception) {}
                }
            } catch (e: Exception) { runOnUiThread { toast("ZIP nahi bana: ${e.message?.take(60)}") } }
        }.start()
    }

    private fun publish() {
        saveEditor(); val p = project ?: return
        SitePublish.start(this, p.name, p.files, "code:" + p.id)
    }
    fun onPublished(url: String) { project = project?.copy(publishedUrl = url)?.also { CodeStore.save(this, it) }; render() }

    private fun voice() {
        try { startActivityForResult(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE, "hi-IN").putExtra(RecognizerIntent.EXTRA_PROMPT, "Karen sun raha hai — kya banana/badalna hai?"), REQ_VOICE) } catch (_: Exception) { toast("Voice input nahi mila") }
    }
    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION") super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQ_VOICE && resultCode == RESULT_OK) data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.let { t ->
            if (project == null) { val k = CodeLang.detect(t) ?: "python"; project = CodeTemplates.newProject(k, nameFor(t, k), System.currentTimeMillis()).also { CodeStore.save(this, it) }; render() }
            edith(t)
        }
    }
    @Deprecated("Deprecated in Java")
    override fun onBackPressed() { if (project != null) { saveEditor(); project = null; render() } else @Suppress("DEPRECATION") super.onBackPressed() }
    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()
    // v1.33 stdin + auto-fix state
    private var stdinBox: EditText? = null
    /** rounds still allowed in the running auto-fix loop; -1 = not running */
    private var autoLeft = -1
    private fun savedStdin(id: String): String = getSharedPreferences("jarvis_v133", 0).getString("stdin_$id", "") ?: ""
    private fun saveStdin(id: String, s: String) { getSharedPreferences("jarvis_v133", 0).edit().putString("stdin_$id", s).apply() }
}

object PreviewMime {
    fun of(path: String): String = when (path.substringAfterLast('.').lowercase()) {
        "html", "htm" -> "text/html"; "css" -> "text/css"; "js", "mjs" -> "application/javascript"; "jsx" -> "text/babel"; "json" -> "application/json"; "svg" -> "image/svg+xml"
        "txt", "md" -> "text/plain"; else -> "text/plain"
    }
}
