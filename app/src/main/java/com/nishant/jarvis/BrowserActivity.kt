package com.nishant.jarvis

import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlertDialog
import android.app.DownloadManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.speech.RecognizerIntent
import android.view.Gravity
import android.view.View
import android.view.inputmethod.EditorInfo
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.URLUtil
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** v1.30 EDITH website publish: site ZIP → Netlify Drop inside the JARVIS Browser (he logs in on Netlify's own page, once; no key). */
object SitePublish {
    const val DROP = "https://app.netlify.com/drop"
    private val WEB_EXT = setOf("html", "htm", "css", "js", "mjs", "jsx", "json", "svg", "txt", "md", "webmanifest", "xml", "ico")
    /** Only what a static host should get (no .env, no server code); index.html must be at the ZIP root for Netlify. */
    fun webFiles(files: Map<String, String>): Map<String, String> = files.filterKeys { k -> k.substringAfterLast('.').lowercase() in WEB_EXT && !k.startsWith(".") && !k.contains("/.") }
    fun zipFlat(files: Map<String, String>): ByteArray {
        val bos = java.io.ByteArrayOutputStream()
        ZipOutputStream(bos).use { z -> webFiles(files).toSortedMap().forEach { (p, t) -> z.putNextEntry(ZipEntry(p)); z.write(t.toByteArray(Charsets.UTF_8)); z.closeEntry() } }
        return bos.toByteArray()
    }
    fun canPublish(files: Map<String, String>): String? = when {
        webFiles(files).keys.none { it.endsWith(".html") } -> "Isme koi .html page nahi hai — website hi publish hoti hai."
        "index.html" !in files -> "index.html nahi hai — Netlify ko pehla page index.html naam se chahiye."
        else -> null
    }
    data class Status(val url: String, val anon: Boolean, val password: String)
    fun parseStatus(json: String): Status = try { val j = JSONObject(json); Status(j.optString("url"), j.optBoolean("anon"), j.optString("password")) } catch (_: Exception) { Status("", false, "") }

    fun liveText(s: Status): String = "✅ Website live hai: ${s.url}" + if (s.anon)
        "\n⚠️ Abhi ye 1 ghante ka link hai" + (if (s.password.isNotBlank()) " aur password \"${s.password}\" se khulta hai" else "") +
        ". Hamesha ke liye: neeche \"Claim this site\" dabao → free Netlify account (Google/GitHub/email, unke hi page pe) → link hamesha live, bina password. Ek baar login ke baad agli baar seedha tumhare account mein publish hoga."
    else "\nTumhare Netlify account mein save hai — hamesha live."

    val GUIDE = """🚀 Website free mein live (Karen Browser se):
1. Karen/Code Studio mein 🚀 Publish dabao — Karen Browser mein Netlify Drop khulega aur site ki ZIP khud daal dega.
2. 5-10 sec mein https://….netlify.app link aa jayega.
3. Pehli baar: link 1 ghante ka + password wala hota hai. "Claim this site" dabao → Netlify pe free account (Google se 1 tap) → hamesha live.
4. Uske baad Karen Browser mein login yaad rahega — har publish seedha tumhare account mein.
Koi API key nahi, password Karen kabhi nahi dekhta (wo Netlify ke page pe hi daloge)."""

    fun start(ctx: Context, name: String, files: Map<String, String>, ref: String) {
        canPublish(files)?.let { Toast.makeText(ctx, it, Toast.LENGTH_LONG).show(); return }
        PublishGuard.run(ctx, name, files, ref) { safe -> startChecked(ctx, name, safe, ref) }   // v1.59 hacker check first
    }
    private fun startChecked(ctx: Context, name: String, files: Map<String, String>, ref: String) {
        val f = File(File(ctx.filesDir, "publish").apply { mkdirs() }, Edith.safeName(name) + ".zip")
        f.writeBytes(zipFlat(files))
        ctx.startActivity(Intent(ctx, BrowserActivity::class.java).putExtra(BrowserActivity.EXTRA_URL, DROP).putExtra(BrowserActivity.EXTRA_PUBLISH_ZIP, f.absolutePath)
            .putExtra(BrowserActivity.EXTRA_PUBLISH_REF, ref).putExtra(BrowserActivity.EXTRA_PUBLISH_NAME, name).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    fun record(ctx: Context, ref: String, name: String, s: Status) {
        val sp = ctx.getSharedPreferences("jarvis_v130", 0)
        val a = try { JSONArray(sp.getString("published", "[]")) } catch (_: Exception) { JSONArray() }
        a.put(JSONObject().put("ref", ref).put("name", name).put("url", s.url).put("anon", s.anon).put("at", System.currentTimeMillis()))
        sp.edit().putString("published", a.toString()).apply()
        if (ref.startsWith("code:")) CodeStore.load(ctx, ref.removePrefix("code:"))?.let { CodeStore.save(ctx, it.copy(publishedUrl = s.url)) }
    }
    fun last(ctx: Context): JSONObject? = try { JSONArray(ctx.getSharedPreferences("jarvis_v130", 0).getString("published", "[]")).let { if (it.length() > 0) it.getJSONObject(it.length() - 1) else null } } catch (_: Exception) { null }
}

/** JS → app for the publish step only (answers on Netlify's own pages while a publish is running; nothing for other sites). */
class BrowserBridge(private val zip: () -> File?, private val host: () -> String) {
    @JavascriptInterface fun zipB64(): String { val h = host(); if (!(h == "netlify.com" || h.endsWith(".netlify.com"))) return ""; return zip()?.let { android.util.Base64.encodeToString(it.readBytes(), android.util.Base64.NO_WRAP) } ?: "" }
    @JavascriptInterface fun zipName(): String = zip()?.name ?: "site.zip"
}

object BrowserStore {
    private fun sp(ctx: Context) = ctx.getSharedPreferences("jarvis_browser", 0)
    data class Item(val title: String, val url: String, val at: Long)
    fun list(ctx: Context, key: String): List<Item> = try { val a = JSONArray(sp(ctx).getString(key, "[]")); (0 until a.length()).map { a.getJSONObject(it).let { o -> Item(o.optString("t"), o.optString("u"), o.optLong("at")) } } } catch (_: Exception) { emptyList() }
    private fun put(ctx: Context, key: String, items: List<Item>) { sp(ctx).edit().putString(key, JSONArray().apply { items.forEach { put(JSONObject().put("t", it.title).put("u", it.url).put("at", it.at)) } }.toString()).apply() }
    fun addHistory(ctx: Context, title: String, url: String) { if (url.startsWith("http")) put(ctx, "history", (listOf(Item(title, url, System.currentTimeMillis())) + list(ctx, "history").filter { it.url != url }).take(200)) }
    fun toggleBookmark(ctx: Context, title: String, url: String): Boolean { val b = list(ctx, "bookmarks"); val has = b.any { it.url == url }
        put(ctx, "bookmarks", if (has) b.filter { it.url != url } else listOf(Item(title, url, System.currentTimeMillis())) + b); return !has }
    fun addDownload(ctx: Context, name: String, url: String) = put(ctx, "downloads", (listOf(Item(name, url, System.currentTimeMillis())) + list(ctx, "downloads")).take(100))
    fun clearHistory(ctx: Context) = put(ctx, "history", emptyList())
    var desktop: Boolean = false
}

class BrowserActivity : Activity() {
    companion object {
        const val EXTRA_URL = "url"; const val EXTRA_TASK = "task"; const val EXTRA_ACTION = "action"
        const val EXTRA_PUBLISH_ZIP = "pubzip"; const val EXTRA_PUBLISH_REF = "pubref"; const val EXTRA_PUBLISH_NAME = "pubname"
        const val HOME = "https://www.google.com/"
        private const val REQ_VOICE = 7501; private const val REQ_FILE = 7502
        const val DESKTOP_UA = "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/129.0 Safari/537.36"
        @Volatile var current: BrowserActivity? = null
    }
    private class Tab(val web: WebView) { var title = "Naya tab" }
    private val tabs = ArrayList<Tab>()
    private var active = 0
    private lateinit var webHolder: FrameLayout
    private lateinit var address: EditText
    private lateinit var tabBtn: TextView
    private lateinit var stepsBox: LinearLayout
    private lateinit var stepsScroll: ScrollView
    private var agentInput: EditText? = null
    private val ui = Handler(Looper.getMainLooper())
    @Volatile private var host: String = ""
    private var agentJs: String = ""
    private var fileCb: ValueCallback<Array<Uri>>? = null

    // publish state
    private var pubZip: File? = null; private var pubRef = ""; private var pubName = ""; private var pubTries = 0; private var pubInjected = false

    // agent state
    private var task: String? = null
    private var goal: BrowserAgent.Goal? = null
    private var step = 0
    private val history = ArrayList<String>()
    private var waitingLoad = false
    private var scrolls = 0
    private var allowRiskyOnce = false

    private fun dp(v: Int) = UiKit.dp(this, v)

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Prefs.init(this)
        agentJs = try { assets.open("browser/agent.js").bufferedReader().readText() } catch (_: Exception) { "" }
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(UiKit.BG) }
        setContentView(col); try { Perms.applyInsets(col) } catch (_: Throwable) {}
        // top bar
        val top = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dp(6), dp(6), dp(6), dp(4)) }
        address = UiKit.field(this, "Search ya website likho", "").apply { setSingleLine(true); imeOptions = EditorInfo.IME_ACTION_GO; textSize = 14f
            setOnEditorActionListener { _, a, _ -> if (a == EditorInfo.IME_ACTION_GO) { go(text.toString()); true } else false } }
        top.addView(UiKit.chip(this, "✕").apply { setOnClickListener { finish() } })
        top.addView(address, LinearLayout.LayoutParams(0, -2, 1f))
        tabBtn = UiKit.chip(this, "1").apply { setOnClickListener { tabsDialog() } }
        top.addView(tabBtn)
        top.addView(UiKit.chip(this, "⋮").apply { setOnClickListener { menu() } })
        col.addView(top)
        val nav = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(dp(6), 0, dp(6), dp(2)) }
        listOf("◀" to { web()?.let { if (it.canGoBack()) it.goBack() } }, "▶" to { web()?.let { if (it.canGoForward()) it.goForward() } }, "⟳" to { web()?.reload() },
            "⭐" to { bookmark() }, "📰 Summary" to { summary() }, "📄 PDF/Page se baat" to { pageChat() }, "⬇️" to { downloadsDialog() }).forEach { (l, f) -> nav.addView(UiKit.chip(this, l).apply { setOnClickListener { f() } }) }
        col.addView(HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(nav) })
        webHolder = FrameLayout(this)
        col.addView(webHolder, LinearLayout.LayoutParams(-1, 0, 1f))
        // agent steps + input
        stepsBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(10), dp(4), dp(10), dp(4)) }
        stepsScroll = ScrollView(this).apply { setBackgroundColor(0xFF06121A.toInt()); addView(stepsBox); visibility = View.GONE }
        col.addView(stepsScroll, LinearLayout.LayoutParams(-1, dp(210)))
        val ag = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dp(6), dp(4), dp(6), dp(6)) }
        agentInput = UiKit.field(this, "🕹️ Karen ko bolo: Flipkart pe 500 ke andar earphones dhoondh", "").apply { setSingleLine(true); imeOptions = EditorInfo.IME_ACTION_GO; textSize = 14f
            setOnEditorActionListener { _, a, _ -> if (a == EditorInfo.IME_ACTION_GO) { startTask(text.toString()); setText(""); true } else false } }
        ag.addView(agentInput, LinearLayout.LayoutParams(0, -2, 1f))
        ag.addView(UiKit.chip(this, "🎤").apply { setOnClickListener { voice() } })
        ag.addView(UiKit.chip(this, "▶", UiKit.ChipKind.WARN).apply { setOnClickListener { agentInput?.text?.toString()?.let { startTask(it) }; agentInput?.setText("") } })
        col.addView(ag)
        CookieManager.getInstance().setAcceptCookie(true)
        handle(intent, first = true)
    }
    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); setIntent(intent); handle(intent, first = false) }
    override fun onResume() { super.onResume(); current = this; tabs.forEach { it.web.onResume() } }
    override fun onPause() { super.onPause(); if (current === this) current = null; CookieManager.getInstance().flush(); tabs.forEach { it.web.onPause() } }
    override fun onDestroy() { tabs.forEach { try { it.web.destroy() } catch (_: Exception) {} }; super.onDestroy() }

    private fun handle(i: Intent, first: Boolean) {
        i.getStringExtra(EXTRA_PUBLISH_ZIP)?.let { z -> pubZip = File(z); pubRef = i.getStringExtra(EXTRA_PUBLISH_REF) ?: ""; pubName = i.getStringExtra(EXTRA_PUBLISH_NAME) ?: "site"; pubTries = 0; pubInjected = false
            log("🚀 \"$pubName\" publish: Netlify Drop khol raha hoon, ZIP khud daalunga…") }
        val url = i.getStringExtra(EXTRA_URL)
        val t = i.getStringExtra(EXTRA_TASK)
        if (tabs.isEmpty() || (url != null && !first)) newTab(if (t != null) null else url ?: HOME) else if (url != null) load(url)
        if (t != null) startTask(t)
        when (i.getStringExtra(EXTRA_ACTION)) { "summary" -> ui.postDelayed({ summary() }, 1500); "pdf" -> ui.postDelayed({ pageChat() }, 1500) }
    }

    private fun web(): WebView? = tabs.getOrNull(active)?.web

    @SuppressLint("SetJavaScriptEnabled")
    private fun newTab(url: String?) {
        val wv = WebView(this)
        with(wv.settings) { javaScriptEnabled = true; domStorageEnabled = true; databaseEnabled = true; setSupportMultipleWindows(false); builtInZoomControls = true; displayZoomControls = false
            loadWithOverviewMode = true; useWideViewPort = true; mediaPlaybackRequiresUserGesture = true; allowFileAccess = false
            if (BrowserStore.desktop) userAgentString = DESKTOP_UA }
        CookieManager.getInstance().setAcceptThirdPartyCookies(wv, true)
        wv.addJavascriptInterface(BrowserBridge({ pubZip }, { host }), "JBrowser")
        val tab = Tab(wv)
        wv.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, req: WebResourceRequest): Boolean {
                val u = req.url.toString()
                if (u.startsWith("http")) { if (BrowserAgent.looksPdf(u)) { offerPdf(u); return true }; return false }
                try { startActivity(Intent(Intent.ACTION_VIEW, req.url)) } catch (_: Exception) {}   // upi:, intent:, tel:, whatsapp: → the phone's app
                return true
            }
            override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) { if (view === web()) { address.setText(url); host = Uri.parse(url).host ?: "" } }
            override fun onPageFinished(view: WebView, url: String) {
                tab.title = view.title ?: url
                if (view !== web()) return
                address.setText(url); host = Uri.parse(url).host ?: ""
                BrowserStore.addHistory(this@BrowserActivity, tab.title, url)
                inject(view)
                if (pubZip != null && host.endsWith("netlify.com")) ui.postDelayed({ publishStep() }, 2500)
                if (waitingLoad) { waitingLoad = false; ui.postDelayed({ continueTask() }, 2200) }
            }
        }
        wv.webChromeClient = object : WebChromeClient() {
            override fun onShowFileChooser(v: WebView, cb: ValueCallback<Array<Uri>>, p: FileChooserParams): Boolean {
                fileCb?.onReceiveValue(null); fileCb = cb
                return try { @Suppress("DEPRECATION") startActivityForResult(p.createIntent(), REQ_FILE); true } catch (_: Exception) { fileCb = null; false }
            }
            override fun onReceivedTitle(view: WebView, title: String?) { tab.title = title ?: tab.title }
        }
        wv.setDownloadListener { u, ua, cd, mime, _ ->
            val name = URLUtil.guessFileName(u, cd, mime)
            if (BrowserAgent.looksPdf(u, mime)) { offerPdf(u, name); return@setDownloadListener }
            download(u, ua, cd, mime)
        }
        tabs.add(tab); active = tabs.size - 1; show()
        if (url != null) load(url)
    }
    private fun show() { webHolder.removeAllViews(); web()?.let { webHolder.addView(it, FrameLayout.LayoutParams(-1, -1)); address.setText(it.url ?: "") }; tabBtn.text = tabs.size.toString() }
    fun load(u: String) { web()?.loadUrl(u) ?: newTab(u) }
    private fun go(t: String) {
        val s = t.trim(); if (s.isEmpty()) return
        val url = when { Regex("^https?://").containsMatchIn(s) -> s; Regex("^[\\w-]+(\\.[\\w-]+)+(/.*)?$").matches(s) -> "https://$s"; else -> "https://www.google.com/search?q=" + Uri.encode(s) }
        load(url)
    }
    private fun inject(v: WebView) { if (agentJs.isNotEmpty()) v.evaluateJavascript(agentJs, null) }
    private fun js(code: String, cb: (String) -> Unit) {
        val v = web() ?: return cb("")
        v.evaluateJavascript(agentJs) { v.evaluateJavascript(code) { r -> cb(unquote(r)) } }
    }
    private fun unquote(r: String?): String = try { if (r == null || r == "null") "" else org.json.JSONTokener(r).nextValue().toString() } catch (_: Exception) { r ?: "" }

    // ------------------------------------------------------------------ steps panel
    internal fun log(s: String, color: Int = UiKit.TEXT) {
        stepsScroll.visibility = View.VISIBLE
        stepsBox.addView(UiKit.text(this, s, 13f, color))
        while (stepsBox.childCount > 60) stepsBox.removeViewAt(0)
        stepsScroll.post { stepsScroll.fullScroll(View.FOCUS_DOWN) }
    }
    private fun say(s: String) { try { Assistant.say(SpeakShort.of(s), log = false) } catch (_: Throwable) {} }

    // ------------------------------------------------------------------ agent
    fun startTask(text: String) {
        val t = text.trim(); if (t.isEmpty()) return
        if (BrowserIntent.isPageSummary(HomeText.norm(t))) { summary(); return }
        if (BrowserIntent.isPagePdf(HomeText.norm(t))) { pageChat(); return }
        task = t; step = 0; history.clear(); scrolls = 0; allowRiskyOnce = false
        stepsBox.removeAllViews(); log("🕹️ Kaam: $t", UiKit.ACCENT)
        val g = BrowserAgent.parseGoal(t); goal = g
        val url = BrowserAgent.startUrl(g)
        if (BrowserAgent.isSearchTask(g) && url != null) {
            log("1️⃣ ${g.site!!.label} khol ke \"${g.query}\" dhoondh raha hoon" + (g.max?.let { " (₹$it tak)" } ?: "") + (g.min?.let { " (₹$it se upar)" } ?: ""))
            if (tabs.isEmpty()) newTab(null)
            waitingLoad = true; load(url)
        } else if (Prefs.apiKey.isNotBlank()) {
            if (tabs.isEmpty()) newTab(HOME)
            continueTask()
        } else {
            log("ℹ️ Is kaam ke liye AI (Gemini key) chahiye. Bina key: \"<site> pe <cheez> dhoondh\" jaise search main kar deta hoon. Google pe dhoondh raha hoon…", UiKit.DIM)
            task = null; go(t)
        }
    }

    private fun continueTask() {
        val t = task ?: return; val g = goal
        if (step++ > 14) { log("⏹️ 14 steps ho gaye, yahin ruk raha hoon.", UiKit.DIM); task = null; return }
        js("JA.snapshot(${step > 1 && Prefs.apiKey.isNotBlank()})") { raw ->
            val s = try { BrowserAgent.parseSnap(raw) } catch (_: Exception) { null }
            if (s == null) { log("⚠️ Page padh nahi paya, phir try…", UiKit.DIM); ui.postDelayed({ if (step < 4) continueTask() }, 2000); return@js }
            if (s.captcha) { log("🧩 CAPTCHA aaya — tum khud solve karo, phir \"Aage badho\" dabao.", UiKit.ACCENT); say("Captcha aaya hai, aap solve karo"); resumeChip(); return@js }
            if (g != null && BrowserAgent.isSearchTask(g) && history.isEmpty()) {
                val found = BrowserAgent.filter(s.products, g)
                if (found.size < 3 && scrolls < 2) { scrolls++; log("↓ scroll karke aur products dekh raha hoon…", UiKit.DIM); js("JA.scroll('down')") { ui.postDelayed({ step--; continueTask() }, 1800) }; return@js }
                showSearch(g, s); return@js
            }
            if (Prefs.apiKey.isBlank()) { task = null; return@js }
            Thread {
                val a = try { BrowserAgent.parseAction(com.nishant.jarvis.os.KarenAi.raw("browseractivity", BrowserAgent.system(), BrowserAgent.prompt(t, s, history), listOf(Prefs.model) + Prefs.FALLBACK_MODELS, maxTokens = 500, temperature = 0.2, thinking = null)) }
                    catch (e: NetError) { runOnUiThread { log("❌ " + GeminiErr.hinglish(e, BrainEngine.meter.resetIst()), UiKit.ERR) }; null } catch (_: Exception) { null }
                runOnUiThread { if (a == null) { log("⚠️ AI ka jawab samajh nahi aaya, ruk raha hoon.", UiKit.DIM); task = null } else act(a, s) }
            }.start()
        }
    }

    /** The deterministic search plan's result: report + tappable top 5. */
    fun showSearch(g: BrowserAgent.Goal, s: BrowserAgent.Snap) {
        val found = BrowserAgent.filter(s.products, g)
        log("2️⃣ Page padha: ${s.products.size} products mile, ${found.size} tumhari range mein", UiKit.DIM)
        val rep = BrowserAgent.report(g, found, g.site?.label ?: "Page")
        log(rep, UiKit.OK); say(rep.lineSequence().first())
        found.take(5).forEachIndexed { k, p -> stepsBox.addView(UiKit.chip(this, "${k + 1}. ₹${p.price?.toInt()} · ${p.title.take(28)}…").apply { setOnClickListener { js("JA.highlight('${p.i}','👆 ${k + 1}')") {}; ui.postDelayed({ load(p.link) }, 900) } }) }
        history.add("searched ${g.site?.label}: ${found.size} results"); task = null
    }

    private fun act(a: BrowserAgent.Action, s: BrowserAgent.Snap) {
        if (a.say.isNotBlank() && a.kind != "done") log("💬 ${a.say}", UiKit.DIM)
        when (val gd = if (allowRiskyOnce) BrowserAgent.Guard.Ok else BrowserAgent.guard(a, s)) {
            is BrowserAgent.Guard.Block -> { log("🛑 ${gd.why}", UiKit.ACCENT); say(gd.why); resumeChip(); return }
            is BrowserAgent.Guard.Confirm -> {
                js("JA.highlight('${a.i}','❓')") {}
                AlertDialog.Builder(this).setTitle("Pakka?").setMessage(gd.why + "\n\n(Karen bina tumhare OK ke kuch kharidta/bhejta nahi.)")
                    .setPositiveButton("Haan, dabao") { _, _ -> allowRiskyOnce = true; act(a, s) }.setNegativeButton("Nahi") { _, _ -> log("✋ Ruk gaya (tumne mana kiya).", UiKit.DIM); task = null }.show()
                return
            }
            else -> {}
        }
        val risky = allowRiskyOnce; allowRiskyOnce = false
        val el = s.elements.firstOrNull { it.i == a.i }
        when (a.kind) {
            "click" -> { log("👆 Click: \"${el?.text?.take(40) ?: a.i}\""); history.add("clicked [${a.i}] ${el?.text?.take(40)}"); waitingLoad = true
                js("JA.click('${a.i}',$risky)") { ui.postDelayed({ if (waitingLoad) { waitingLoad = false; continueTask() } }, 3500) } }
            "type" -> { log("⌨️ Type: \"${a.text.take(40)}\"" + if (a.submit) " + Enter" else ""); history.add("typed '${a.text.take(40)}' in [${a.i}]"); waitingLoad = a.submit
                js("JA.type('${a.i}',${JSONObject.quote(a.text)},${a.submit})") { r -> if (r.contains("\"secret\":true")) { log("🛑 Password/OTP Karen nahi bharti — tum khud bharo.", UiKit.ACCENT); task = null } else ui.postDelayed({ if (waitingLoad) { waitingLoad = false }; continueTask() }, if (a.submit) 3500 else 900) } }
            "scroll" -> { log("↕️ Scroll"); history.add("scrolled"); js("JA.scroll('${if (a.text == "up") "up" else "down"}')") { ui.postDelayed({ continueTask() }, 1200) } }
            "open" -> { log("🌐 Khol raha hoon: ${a.url.take(60)}"); history.add("opened ${a.url.take(80)}"); waitingLoad = true; load(a.url) }
            "back" -> { log("◀ Wapas"); history.add("went back"); waitingLoad = true; web()?.goBack() }
            "read" -> { history.add("read the page"); continueTask() }
            "ask_user" -> { log("🙋 ${a.say.ifBlank { "Ye step tum karo, phir Aage badho dabao." }}", UiKit.ACCENT); say(a.say); resumeChip() }
            "done" -> { log("✅ ${a.say.ifBlank { "Ho gaya." }}", UiKit.OK); say(a.say); task = null }
        }
    }
    private fun resumeChip() { stepsBox.addView(UiKit.chip(this, "▶ Aage badho", UiKit.ChipKind.WARN).apply { setOnClickListener { if (task != null) { log("▶ Aage…"); continueTask() } } }) }

    // ------------------------------------------------------------------ summary / page chat / pdf
    fun summary() {
        log("📰 Page padh raha hoon…", UiKit.DIM)
        js("JA.text()") { raw ->
            val j = try { JSONObject(raw) } catch (_: Exception) { JSONObject() }
            val title = j.optString("title"); val text = j.optString("text")
            if (Prefs.apiKey.isBlank() || text.length < 200) { val s = BrowserAgent.offlineSummary(title, text); log(s); return@js }
            Thread {
                val out = try { com.nishant.jarvis.os.KarenAi.raw("browseractivity", "Summarise this web page for an Indian student in simple Hinglish: 5-7 bullet points, key numbers/names exact, then one line 'Matlab:'. Never invent.", "TITLE: $title\nURL: ${j.optString("url")}\n\n${text.take(9000)}",
                    listOf(Prefs.model) + Prefs.FALLBACK_MODELS, maxTokens = 700, temperature = 0.3) } catch (e: NetError) { GeminiErr.hinglish(e, BrainEngine.meter.resetIst()) + "\n\n" + BrowserAgent.offlineSummary(title, text) } catch (e: Exception) { BrowserAgent.offlineSummary(title, text) }
                runOnUiThread { log("📰 $title\n$out"); say(out) }
            }.start()
        }
    }

    /** "ye PDF padh" (PDF link/page → PDF se baat) or "is page se baat" (the page text → PDF se baat as a web doc). */
    fun pageChat() {
        val u = web()?.url ?: return
        if (BrowserAgent.looksPdf(u)) { offerPdf(u); return }
        log("📄 Ye page \"PDF se baat\" mein daal raha hoon…", UiKit.DIM)
        web()?.evaluateJavascript("document.documentElement.outerHTML") { raw ->
            val html = unquote(raw); val title = web()?.title ?: "Web page"
            Thread {
                try { val m = DocStore.save(this, title, "web", DocText.fromHtml(html), u)
                    runOnUiThread { startActivity(Intent(this, DocChatActivity::class.java).putExtra(DocChatActivity.EXTRA_DOC, m.id)) } }
                catch (e: Exception) { runOnUiThread { log("❌ Page ka text nahi mila: ${e.message?.take(60)}", UiKit.ERR) } }
            }.start()
        }
    }

    private fun offerPdf(url: String, name: String? = null) {
        AlertDialog.Builder(this).setTitle("📄 PDF mili").setMessage(name ?: url.substringAfterLast('/').substringBefore('?').take(60))
            .setPositiveButton("PDF se baat") { _, _ -> pdfToChat(url, name) }
            .setNeutralButton("Download") { _, _ -> download(url, web()?.settings?.userAgentString ?: "", null, "application/pdf") }
            .setNegativeButton("Cancel", null).show()
    }
    private fun pdfToChat(url: String, name: String?) {
        log("⬇️ PDF la raha hoon…", UiKit.DIM)
        val ua = web()?.settings?.userAgentString ?: ""
        Thread {
            val f = File(cacheDir, "browser_pdf_" + System.nanoTime() + ".pdf")
            try {
                val c = URL(url).openConnection() as HttpURLConnection
                c.setRequestProperty("User-Agent", ua); CookieManager.getInstance().getCookie(url)?.let { c.setRequestProperty("Cookie", it) }
                c.connectTimeout = 20000; c.readTimeout = 60000; c.instanceFollowRedirects = true
                if (c.responseCode !in 200..299) throw IllegalStateException("HTTP ${c.responseCode}")
                c.inputStream.use { i -> f.outputStream().use { o -> i.copyTo(o) } }
                val m = DocImport.importFile(this, f, name ?: url.substringAfterLast('/').substringBefore('?').ifBlank { "web.pdf" }, "pdf", url) { p -> runOnUiThread { log("⏳ $p", UiKit.DIM) } }
                runOnUiThread { log("✅ \"${m.title}\" ready (${m.pages} pages)", UiKit.OK); startActivity(Intent(this, DocChatActivity::class.java).putExtra(DocChatActivity.EXTRA_DOC, m.id)) }
            } catch (e: Exception) { runOnUiThread { log("❌ PDF nahi padh paya: ${e.message?.take(80)}", UiKit.ERR) } } finally { f.delete() }
        }.start()
    }

    private fun download(u: String, ua: String, cd: String?, mime: String?) {
        try {
            val name = URLUtil.guessFileName(u, cd, mime)
            val r = DownloadManager.Request(Uri.parse(u)).setMimeType(mime).addRequestHeader("User-Agent", ua)
                .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED).setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, "Karen/$name")
            CookieManager.getInstance().getCookie(u)?.let { r.addRequestHeader("Cookie", it) }
            (getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager).enqueue(r)
            BrowserStore.addDownload(this, name, u); toast("⬇️ Download: $name")
        } catch (e: Exception) { toast("Download nahi hua: ${e.message?.take(60)}") }
    }

    // ------------------------------------------------------------------ publish (Netlify Drop)
    private fun publishStep() {
        val z = pubZip ?: return
        if (!pubInjected) {
            js("JA.publish()") { r ->
                if (r.contains("\"ok\":true")) { pubInjected = true; log("📦 ZIP daal di (${z.length() / 1024} KB) — Netlify upload kar raha hai…", UiKit.DIM); ui.postDelayed({ publishStep() }, 3000) }
                else if (pubTries++ < 6) ui.postDelayed({ publishStep() }, 2500)
                else { log("⚠️ Netlify ka drop box nahi mila. Neeche \"browse to upload\" pe tap karke Download/Karen se ZIP chuno.", UiKit.ACCENT); PublicFiles.saveDownload(this, z, z.name, "application/zip") }
            }
            return
        }
        js("JA.published()") { r ->
            val s = SitePublish.parseStatus(r)
            if (s.url.isNotBlank()) showPublished(s)
            else if (pubTries++ < 30) ui.postDelayed({ publishStep() }, 2000)
            else log("⚠️ Link abhi nahi dikha — page pe dekho; error ho to ⋮ › Publish guide.", UiKit.ACCENT)
        }
    }

    fun showPublished(s: SitePublish.Status) {
                SitePublish.record(this, pubRef, pubName, s); pubZip = null
                CodeStudioActivity.current?.onPublished(s.url)
                val msg = SitePublish.liveText(s); log(msg, UiKit.OK); say("Website live ho gayi.")
                AlertDialog.Builder(this).setTitle("🚀 Live!").setMessage(msg)
                    .setPositiveButton("Copy link") { _, _ -> (getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("site", s.url)); toast("Copied") }
                    .setNeutralButton("Share") { _, _ -> try { startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, s.url), "Link bhejo")) } catch (_: Exception) {} }
                    .setNegativeButton("Kholo") { _, _ -> newTab(s.url) }.show()
    }

    // ------------------------------------------------------------------ menus
    private fun bookmark() { val w = web() ?: return; val on = BrowserStore.toggleBookmark(this, w.title ?: "", w.url ?: return); toast(if (on) "⭐ Bookmark ho gaya" else "Bookmark hata diya") }
    private fun listDialog(title: String, items: List<BrowserStore.Item>, empty: String) {
        if (items.isEmpty()) { toast(empty); return }
        AlertDialog.Builder(this).setTitle(title).setItems(items.map { (it.title.ifBlank { it.url }).take(50) }.toTypedArray()) { _, w -> load(items[w].url) }.show()
    }
    private fun downloadsDialog() {
        val d = BrowserStore.list(this, "downloads")
        AlertDialog.Builder(this).setTitle("⬇️ Downloads (Download/Karen)").setItems((d.map { it.title } + "📂 Saare downloads kholo").toTypedArray()) { _, w ->
            try { startActivity(Intent(DownloadManager.ACTION_VIEW_DOWNLOADS)) } catch (_: Exception) {}
        }.show()
    }
    private fun tabsDialog() {
        val names = tabs.mapIndexed { k, t -> (if (k == active) "● " else "") + t.title.take(40) } + "➕ Naya tab"
        AlertDialog.Builder(this).setTitle("Tabs").setItems(names.toTypedArray()) { _, w -> if (w == tabs.size) newTab(HOME) else { active = w; show() } }
            .setNeutralButton("Ye tab band karo") { _, _ -> if (tabs.size > 1) { tabs.removeAt(active).web.destroy(); active = (active - 1).coerceAtLeast(0); show() } }.show()
    }
    private fun menu() {
        val items = arrayOf("➕ Naya tab", "⭐ Bookmarks", "🕘 History", "⬇️ Downloads", (if (BrowserStore.desktop) "📱 Mobile site" else "🖥️ Desktop site"), "📰 Is page ka summary", "📄 Is page/PDF se baat",
            "🔗 Link share", "🚀 Publish guide", "🧹 History saaf")
        AlertDialog.Builder(this).setItems(items) { _, w ->
            when (w) {
                0 -> newTab(HOME); 1 -> listDialog("⭐ Bookmarks", BrowserStore.list(this, "bookmarks"), "Koi bookmark nahi"); 2 -> listDialog("🕘 History", BrowserStore.list(this, "history").take(60), "History khaali")
                3 -> downloadsDialog()
                4 -> { BrowserStore.desktop = !BrowserStore.desktop; tabs.forEach { t -> t.web.settings.userAgentString = if (BrowserStore.desktop) DESKTOP_UA else null }; web()?.reload(); toast(if (BrowserStore.desktop) "🖥️ Desktop mode" else "📱 Mobile mode") }
                5 -> summary(); 6 -> pageChat()
                7 -> try { startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, web()?.url), "Link bhejo")) } catch (_: Exception) {}
                8 -> AlertDialog.Builder(this).setTitle("🚀 Publish").setMessage(SitePublish.GUIDE).setPositiveButton("OK", null).show()
                9 -> { BrowserStore.clearHistory(this); toast("History saaf") }
            }
        }.show()
    }

    private fun voice() {
        try { @Suppress("DEPRECATION") startActivityForResult(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE, "hi-IN").putExtra(RecognizerIntent.EXTRA_PROMPT, "Browser mein kya karna hai?"), REQ_VOICE) } catch (_: Exception) { toast("Voice input nahi mila") }
    }
    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION") super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQ_FILE) { fileCb?.onReceiveValue(WebChromeClient.FileChooserParams.parseResult(resultCode, data)); fileCb = null }
        if (requestCode == REQ_VOICE && resultCode == RESULT_OK) data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.let { startTask(it) }
    }
    @Deprecated("Deprecated in Java")
    override fun onBackPressed() { val w = web(); if (w != null && w.canGoBack()) w.goBack() else @Suppress("DEPRECATION") super.onBackPressed() }
    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()
}
