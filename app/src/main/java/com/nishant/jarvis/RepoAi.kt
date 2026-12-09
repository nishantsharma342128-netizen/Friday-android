package com.nishant.jarvis

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

class RepoErr(msg: String, val limited: Boolean = false) : Exception(msg)

/** v1.49 GitHub REST (unauthenticated, 60 req/h) — 3 API calls per repo (meta, tree, releases); README + key files via raw.githubusercontent.com (not counted). Cached 6 h. */
object RepoNet {
    data class Resp(val code: Int, val body: String, val headers: Map<String, String>)
    const val TTL_MS = 6 * 3_600_000L
    @Volatile var http: (String) -> Resp = { u -> realGet(u) }
    @Volatile var now: () -> Long = { System.currentTimeMillis() }
    @Volatile var calls = 0

    fun realGet(url: String, max: Int = 400_000): Resp {
        val c = URL(url).openConnection() as HttpURLConnection
        try {
            c.connectTimeout = 15000; c.readTimeout = 25000; c.instanceFollowRedirects = true
            c.setRequestProperty("User-Agent", "Karen-Android-RepoAI/1.49")
            if (url.contains("api.github.com")) { c.setRequestProperty("Accept", "application/vnd.github+json"); c.setRequestProperty("X-GitHub-Api-Version", "2022-11-28") }
            val code = c.responseCode
            val h = HashMap<String, String>(); c.headerFields.forEach { (k, v) -> if (k != null && v != null && v.isNotEmpty()) h[k.lowercase()] = v.first() }
            val s = (if (code in 200..299) c.inputStream else c.errorStream)
            val bytes = s?.use { st -> val out = java.io.ByteArrayOutputStream(); val buf = ByteArray(16384); var n = 0; var tot = 0; while (tot < max && st.read(buf).also { n = it } > 0) { out.write(buf, 0, n); tot += n }; out.toByteArray() } ?: ByteArray(0)
            return Resp(code, String(bytes, Charsets.UTF_8), h)
        } finally { c.disconnect() }
    }

    private fun dir(ctx: Context) = File(ctx.filesDir, "repoai").apply { mkdirs() }
    private fun cacheFile(ctx: Context, r: RepoRef) = File(dir(ctx), r.key.replace('/', '~').replace(Regex("[^a-z0-9~._-]"), "_") + ".json")

    private fun api(path: String): Resp { calls++; return http("https://api.github.com$path") }
    private fun raw(r: RepoRef, branch: String, path: String): String? = try {
        val x = http("https://raw.githubusercontent.com/${r.owner}/${r.repo}/$branch/" + path.split('/').joinToString("/") { Uri.encode(it) })
        if (x.code in 200..299) x.body else null
    } catch (_: Exception) { null }

    fun fromCache(ctx: Context, r: RepoRef): Pair<RepoData, Long>? = try {
        val o = JSONObject(cacheFile(ctx, r).readText())
        build(r, o, o.optLong("t")) to o.optLong("t")
    } catch (_: Exception) { null }

    private fun build(r: RepoRef, o: JSONObject, t: Long, fromCache: Boolean = true, note: String? = null): RepoData {
        val meta = RepoParse.meta(o.getString("meta"))
        val (tree, trunc) = o.optString("tree").takeIf { it.isNotBlank() }?.let { RepoParse.tree(it) } ?: (emptyList<RepoFile>() to false)
        val rel = o.optString("releases").takeIf { it.isNotBlank() }?.let { try { RepoParse.releases(it) } catch (_: Exception) { null } } ?: emptyList()
        val files = LinkedHashMap<String, String>(); o.optJSONObject("files")?.let { f -> f.keys().forEach { k -> files[k] = f.optString(k) } }
        return RepoData(RepoRef(meta.full.substringBefore('/').ifBlank { r.owner }, meta.full.substringAfter('/').ifBlank { r.repo }), meta, tree, trunc, o.optString("readme"),
            o.optString("readmePath").takeIf { it.isNotBlank() }, rel, files, t, fromCache, note)
    }

    /** Full fetch (or cache). Throws RepoErr with a Hinglish message: 404, rate limit (stale cache returned instead when there is one), offline. */
    fun load(ctx: Context, r: RepoRef, force: Boolean = false): RepoData {
        val cached = fromCache(ctx, r)
        if (!force && cached != null && now() - cached.second < TTL_MS) return cached.first
        val m = try { api("/repos/${r.owner}/${r.repo}") } catch (e: Exception) {
            if (cached != null) return cached.first.copy(note = "Internet nahi mila: pichla saved data (${RepoVerdict.ago(cached.second, now())})")
            throw RepoErr("Internet nahi mila. Net on karke dobara try karo.")
        }
        if (RepoLimit.isLimited(m.code, m.headers)) {
            if (cached != null) return cached.first.copy(note = RepoLimit.message(m.headers, now(), true))
            throw RepoErr(RepoLimit.message(m.headers, now(), false), limited = true)
        }
        if (m.code == 404) throw RepoErr("Repo nahi mila: ${r.full}. Private hai ya link galat hai.")
        if (m.code !in 200..299) throw RepoErr("GitHub ne error diya (${m.code}). Thodi der baad try karo.")
        val meta = RepoParse.meta(m.body)
        val ref = RepoRef(meta.full.substringBefore('/'), meta.full.substringAfter('/'))
        val o = JSONObject().put("meta", m.body)
        var note: String? = null
        try { val t = api("/repos/${ref.owner}/${ref.repo}/git/trees/${Uri.encode(meta.defaultBranch)}?recursive=1"); if (t.code in 200..299) o.put("tree", t.body) else if (RepoLimit.isLimited(t.code, t.headers)) note = "File list nahi aayi (GitHub limit)." } catch (_: Exception) {}
        try { val rl = api("/repos/${ref.owner}/${ref.repo}/releases?per_page=5"); if (rl.code in 200..299) o.put("releases", rl.body) } catch (_: Exception) {}
        val tree = o.optString("tree").takeIf { it.isNotBlank() }?.let { RepoParse.tree(it).first } ?: emptyList()
        val rp = RepoParse.readmePath(tree) ?: "README.md"
        raw(ref, meta.defaultBranch, rp)?.let { o.put("readme", it.take(200_000)); o.put("readmePath", rp) }
        val files = JSONObject()
        for (p in RepoParse.keyFiles(tree, ref.repo)) raw(ref, meta.defaultBranch, p)?.let { files.put(p, it.take(60_000)) }
        o.put("files", files)
        val t = now(); o.put("t", t)
        try { cacheFile(ctx, ref).writeText(o.toString()); if (ref.key != r.key) cacheFile(ctx, r).writeText(o.toString()) } catch (_: Exception) {}
        return build(ref, o, t, false, note)
    }

    /** GitHub search (for an Instagram caption that names a project but has no link). 1 API call. */
    fun search(q: String): List<Pair<RepoRef, String>> {
        val x = api("/search/repositories?per_page=3&sort=stars&q=" + Uri.encode(q))
        if (RepoLimit.isLimited(x.code, x.headers)) throw RepoErr(RepoLimit.message(x.headers, now(), false), true)
        if (x.code !in 200..299) return emptyList()
        val a = JSONObject(x.body).optJSONArray("items") ?: JSONArray()
        return (0 until a.length()).mapNotNull { a.optJSONObject(it) }.map { RepoRef(it.optJSONObject("owner")?.optString("login") ?: "", it.optString("name")) to "⭐ ${RepoVerdict.k(it.optInt("stargazers_count"))} · ${it.optString("description").take(70)}" }.filter { it.first.owner.isNotBlank() }
    }

    /** Downloads a release APK into the app's share-able cache (cap 150 MB). */
    @Volatile var apkForTests: ((RepoAsset, File) -> Unit)? = null
    fun downloadApk(ctx: Context, a: RepoAsset, progress: (Int) -> Unit = {}): File {
        val d = File(ctx.cacheDir, "autoedit/repoai").apply { mkdirs() }
        apkForTests?.let { t -> val f = File(d, a.name.replace(Regex("[^A-Za-z0-9._-]"), "_")); t(a, f); progress(100); return f }
        val f = File(d, a.name.replace(Regex("[^A-Za-z0-9._-]"), "_").ifBlank { "app.apk" })
        if (f.exists() && a.size > 0 && f.length() == a.size) return f
        val c = URL(a.url).openConnection() as HttpURLConnection
        try {
            c.instanceFollowRedirects = true; c.connectTimeout = 15000; c.readTimeout = 60000; c.setRequestProperty("User-Agent", "Karen-Android-RepoAI/1.49")
            if (c.responseCode !in 200..299) throw RepoErr("APK download fail (${c.responseCode})")
            val total = c.contentLengthLong.takeIf { it > 0 } ?: a.size
            if (total > 150L * 1_048_576) throw RepoErr("APK bahut bada hai (${total / 1_048_576} MB)")
            c.inputStream.use { i -> f.outputStream().use { o -> val buf = ByteArray(65536); var n: Int; var got = 0L; var last = -1
                while (i.read(buf).also { n = it } > 0) { o.write(buf, 0, n); got += n; val pc = if (total > 0) (got * 100 / total).toInt() else 0; if (pc != last) { last = pc; progress(pc) } } } }
            return f
        } finally { c.disconnect() }
    }
}

/** Where a shared/pasted text points: a repo, several, or (Instagram caption without a link) search candidates. */
object RepoFind {
    sealed class R { data class One(val ref: RepoRef) : R(); data class Many(val refs: List<Pair<RepoRef, String>>, val why: String) : R(); data class None(val why: String) : R() }
    @Volatile var page: (String) -> String = { u -> ToolExec.get(u) }
    private val STOP = setOf("the", "and", "for", "with", "this", "that", "you", "your", "from", "best", "free", "top", "new", "github", "repo", "repository", "link", "bio", "comment",
        "follow", "save", "share", "like", "reels", "reel", "instagram", "check", "out", "here", "open", "source", "opensource", "project", "projects", "tool", "tools", "ai", "app",
        "hai", "ka", "ki", "ke", "ko", "se", "me", "mein", "aur", "ye", "yeh", "bhi", "kar", "karo", "kya", "nahi", "ek", "isko", "dekho", "use", "how", "what", "why", "will", "can", "dm")
    /** Words most likely to be a project's name in a caption: Capitalized / CamelCase / with digits or dashes; hashtags count. */
    fun searchQuery(caption: String): String? {
        val t = caption.replace(Regex("https?://\\S+"), " ").replace(Regex("@\\w+"), " ")
        val words = Regex("#?[A-Za-z][A-Za-z0-9.+-]{2,30}").findAll(t).map { it.value.trimStart('#').trimEnd('.', '-') }.filter { it.lowercase() !in STOP }.toList()
        val named = words.filter { w -> w.any { it.isUpperCase() } && w != w.uppercase() || w.any { it.isDigit() } || w.contains('-') }
        val pick = (if (named.size >= 2) named else named + words).distinct().take(3)
        return pick.joinToString(" ").takeIf { it.isNotBlank() }
    }
    fun resolve(text: String, allowNet: Boolean = true): R {
        val refs = RepoLink.findAll(text)
        if (refs.size == 1) return R.One(refs[0])
        if (refs.size > 1) return R.Many(refs.map { it to it.url }, "Is text mein ${refs.size} repos hain, kaunsa?")
        val ig = ToolRouter.urlIn(text)?.takeIf { RepoLink.isInstagram(it) }
        if (ig != null && allowNet) {
            val cap = try { LinkTools.fetch(ig, page).let { it.title + "\n" + it.body } } catch (_: Exception) { "" }
            if (cap.isBlank() || cap.trim() == "Instagram") return R.None("Instagram ne caption nahi dikhaya (login wall). Reel ke caption mein jo GitHub link/naam hai wo copy karke yahan paste karo.")
            RepoLink.findAll(cap).let { if (it.size == 1) return R.One(it[0]); if (it.size > 1) return R.Many(it.map { r -> r to r.url }, "Caption mein ${it.size} repos mile") }
            val q = searchQuery(cap) ?: return R.None("Caption mein GitHub link nahi mila. Repo ka naam ya link paste karo.")
            val hits = try { RepoNet.search(q) } catch (e: RepoErr) { return R.None(e.message ?: "") } catch (_: Exception) { emptyList() }
            return if (hits.isEmpty()) R.None("Caption mein link nahi tha, \"$q\" search pe bhi kuch nahi mila.") else R.Many(hits, "Caption mein link nahi tha. \"$q\" search kiya, inme se koi?")
        }
        return R.None("GitHub link nahi mila. github.com/owner/repo jaisa link paste karo.")
    }
}

/** v1.49 EDITH Repo AI screen. Simple: link → cards. */
class RepoAiActivity : Activity() {
    companion object {
        const val EXTRA_Q = "repo_q"
        @Volatile var syncForTests = false
        @Volatile var aiForTests: ((String, String) -> String)? = null
        private fun sp(ctx: Context) = ctx.getSharedPreferences("jarvis_v149", Context.MODE_PRIVATE)
        fun lastRepo(ctx: Context): String? = sp(ctx).getString("repo_last", null)
        fun setLast(ctx: Context, r: RepoRef) = sp(ctx).edit().putString("repo_last", r.url).apply()
        fun open(ctx: Context, q: String?) = try { ctx.startActivity(Intent(ctx, RepoAiActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).apply { if (!q.isNullOrBlank()) putExtra(EXTRA_Q, q) }) } catch (_: Throwable) {}
        fun ai(sys: String, user: String): String = aiForTests?.invoke(sys, user) ?: com.nishant.jarvis.os.KarenAi.raw("repoai", sys, user, listOf(Prefs.model) + Prefs.FALLBACK_MODELS, maxTokens = 900, temperature = 0.3, thinking = null)
        fun hasKey(): Boolean = aiForTests != null || try { Prefs.apiKey.isNotBlank() } catch (_: Throwable) { false }
    }
    private val ui = Handler(Looper.getMainLooper())
    private lateinit var body: LinearLayout
    private lateinit var footer: LinearLayout
    private lateinit var linkF: EditText
    private lateinit var out: LinearLayout
    var data: RepoData? = null; private set
    var kinds: List<RepoKind> = emptyList(); private set
    var verdict: Verdict? = null; private set
    private val apkScans = HashMap<String, ApkInfo>()
    private var chatBox: LinearLayout? = null
    private var chunks: List<RepoChat.Chunk> = emptyList()

    /** Work off the main thread; the result (or the Throwable it threw) comes back on the main thread. */
    private fun bg(work: () -> Any?, done: (Any?) -> Unit) {
        if (syncForTests) { done(try { work() } catch (e: Throwable) { e }); return }
        Thread { val r = try { work() } catch (e: Throwable) { e }; ui.post { if (!isFinishing) done(r) } }.start()
    }
    private fun toast(s: String) = try { Toast.makeText(this, s, Toast.LENGTH_SHORT).show() } catch (_: Throwable) {}
    private fun copy(s: String) { try { (getSystemService(CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("cmd", s)); toast("Copy ho gaya 📋") } catch (_: Throwable) {} }
    private fun openUrl(u: String) = try { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(u)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (_: Throwable) { toast("Link nahi khula") }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        val (root, b0, f0) = UiKit.screen(this); body = b0; footer = f0
        body.addView(UiKit.appBar(this, "🔎 Repo AI (Karen)", { finish() }))
        body.addView(UiKit.helper(this, "GitHub repo ka link do: kya hai, kaam ka ya hype, safe hai ya nahi, phone pe kaise chalega."))
        linkF = UiKit.field(this, "github.com/owner/repo (ya Insta reel link)", "").apply { isSingleLine = false; maxLines = 3 }
        body.addView(linkF, UiKit.lp(this, 8))
        out = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        body.addView(out)
        footer.addView(UiKit.primary(this, "🔎  Samjho") { go(linkF.text.toString()) })
        setContentView(root)
        handle(intent)
    }
    override fun onNewIntent(i: Intent) { super.onNewIntent(i); setIntent(i); handle(i) }

    private fun handle(i: Intent?) {
        val q = i?.getStringExtra(EXTRA_Q) ?: i?.takeIf { it.action == Intent.ACTION_SEND }?.let { IntentGuard.text(it) }
        if (!q.isNullOrBlank()) { linkF.setText(q.trim()); go(q); return }
        // paste-free: a GitHub link on the clipboard pre-fills the field
        try { (getSystemService(CLIPBOARD_SERVICE) as ClipboardManager).primaryClip?.getItemAt(0)?.text?.toString()?.takeIf { RepoLink.isRepoLink(it) }?.let { linkF.setText(it) } } catch (_: Throwable) {}
        if (linkF.text.isNullOrBlank()) lastRepo(this)?.let { linkF.setHint("Pichla: $it") }
    }

    private fun status(s: String, warn: Boolean = false) { out.removeAllViews(); out.addView(UiKit.box(this, warn = warn).apply { addView(UiKit.text(this@RepoAiActivity, s, 15f)) }, UiKit.lp(this, 12)) }

    fun go(text: String) {
        val t = text.trim().ifBlank { lastRepo(this) ?: "" }
        if (t.isBlank()) { toast("Pehle GitHub link paste karo"); return }
        status("⏳ Repo dhoondh rahi hoon…")
        bg({ RepoFind.resolve(t) }) { r ->
            when (r) {
                is RepoFind.R.One -> load(r.ref, false)
                is RepoFind.R.Many -> { out.removeAllViews(); val bx = UiKit.box(this); bx.addView(UiKit.label(this, r.why))
                    for ((ref, sub) in r.refs) bx.addView(UiKit.valueRow(this, "📦", ref.full, sub, "Kholo") { linkF.setText(ref.url); load(ref, false) })
                    out.addView(bx, UiKit.lp(this, 12)) }
                is RepoFind.R.None -> status("🤷 " + r.why, true)
                else -> status("❌ " + ((r as? Throwable)?.message ?: "Kuch gadbad"), true)
            }
        }
    }

    fun load(ref: RepoRef, force: Boolean) {
        status("⏳ ${ref.full} padh rahi hoon (README, files, releases)…")
        bg({ RepoNet.load(this, ref, force) }) { r ->
            when (r) {
                is RepoData -> show(r)
                is RepoErr -> status((if (r.limited) "⏳ " else "❌ ") + r.message, true)
                is Throwable -> status("❌ Repo load nahi hua: " + (r.message ?: r.javaClass.simpleName).take(100), true)
            }
        }
    }

    fun show(d: RepoData) {
        data = d; setLast(this, d.ref)
        val k = RepoKinds.classify(d); kinds = k
        val apkHigh = apkScans.values.maxOfOrNull { ApkRisk.high(it) } ?: 0
        val v = RepoVerdict.judge(d, RepoNet.now(), apkHigh); verdict = v
        chunks = RepoChat.chunks(d)
        out.removeAllViews()
        // header
        val h = UiKit.box(this)
        h.addView(UiKit.text(this, d.meta.full, 20f, UiKit.TEXT, black = true))
        if (d.meta.description.isNotBlank()) h.addView(UiKit.helper(this, d.meta.description))
        h.addView(UiKit.chips(this, listOfNotNull("⭐ ${RepoVerdict.k(d.meta.stars)}", "🍴 ${RepoVerdict.k(d.meta.forks)}", "🕒 ${RepoVerdict.ago(d.meta.pushedAt, RepoNet.now())}",
            "📜 ${d.meta.license ?: "no license"}", d.meta.language?.let { "💻 $it" }).map { UiKit.chip(this, it) } + UiKit.chip(this, "${k.first().emoji} ${k.first().label}", UiKit.ChipKind.OK)))
        d.note?.let { h.addView(UiKit.helper(this, "ℹ️ $it")) }
        h.addView(UiKit.chips(this, listOf(UiKit.chip(this, "🌐 GitHub pe kholo").apply { setOnClickListener { openUrl(d.ref.url) } }, UiKit.chip(this, "🔄 Refresh").apply { setOnClickListener { load(d.ref, true) } })))
        out.addView(h, UiKit.lp(this, 12))
        // ye kya hai (AI or offline)
        val what = card("🤔 Ye kya hai")
        val whatBody = UiKit.text(this, RepoAiText.offline(d, k, v).let { "${it.what}\n\n${it.can}" }, 15f)
        val whatTag = UiKit.helper(this, if (hasKey()) "⏳ AI se Hinglish mein samjha rahi hoon…" else "📴 Offline summary (README + details se). Gemini key daaloge to AI explain karegi.")
        what.addView(whatBody); what.addView(whatTag)
        if (hasKey()) bg({ try { RepoAiText.sections(ai(RepoAiText.SYSTEM, RepoAiText.user(d, k, v))) ?: RepoErr("AI ka jawab samajh nahi aaya") } catch (e: Throwable) { e } }) { r ->
            when (r) {
                is RepoAiText.Sections -> { whatBody.text = r.what + (if (r.can.isNotBlank()) "\n\n" + r.can else "") + (if (r.phone.isNotBlank()) "\n\n📱 " + r.phone else ""); whatTag.text = "🤖 AI: " + r.hype.ifBlank { v.level.label } }
                is NetError -> whatTag.text = when (r.code) { 429 -> "📴 Gemini ka free quota khatam: offline summary"; 401 -> "📴 Gemini key galat: offline summary"; else -> "📴 AI nahi mila: offline summary" }
                else -> whatTag.text = "📴 AI nahi mila: offline summary"
            }
        }
        // verdict
        val vc = card("⚖️ Kaam ka ya hype")
        vc.addView(UiKit.text(this, v.level.label, 20f, if (v.level == Verdict.Level.KAAM_KA) UiKit.OK else UiKit.ACCENT, black = true))
        for (p in v.points) vc.addView(UiKit.text(this, p, 14.5f))
        // safety
        safety(d, v)
        // run on phone
        val rc = card("📱 Phone pe kaise chalayein")
        for (s in RepoRun.plan(d, k)) {
            rc.addView(UiKit.label(this, s.title).apply { setPadding(0, UiKit.dp(this@RepoAiActivity, 10), 0, 0) })
            s.note?.let { rc.addView(UiKit.helper(this, it)) }
            for (c in s.commands) rc.addView(cmdRow(c))
            val link = s.link
            if (link != null) rc.addView(UiKit.secondary(this, s.linkLabel ?: "Kholo") { if (link.endsWith(".apk", true)) { toast("Pehle Safety card mein scan karo 👇"); scrollToSafety() } else openUrl(link) }, UiKit.lp(this, 6))
        }
        // chat
        val cc = card("💬 Repo se poocho")
        val qf = UiKit.field(this, "Jaise: ye kaise chalega? isme kya features hain?", "")
        cc.addView(qf)
        cc.addView(UiKit.chips(this, listOf("Ye kaise chalega?", "Isme kya features hain?", "Phone pe chalega?", "License kya hai?").map { s -> UiKit.chip(this, s).apply { setOnClickListener { ask(s) } } }))
        cc.addView(UiKit.secondary(this, "💬 Poocho") { val s = qf.text.toString().trim(); if (s.isNotBlank()) { ask(s); qf.setText("") } }, UiKit.lp(this, 6))
        chatBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }; cc.addView(chatBox)
        // add to JARVIS
        val ac = card("➕ Karen mein add karo")
        ac.addView(UiKit.helper(this, "Is repo ka kaunsa kaam Karen mein chahiye? Tab bana ke naya version bhejega."))
        val ff = UiKit.field(this, "Jaise: offline commands samajhna", "")
        ac.addView(ff)
        ac.addView(UiKit.secondary(this, "📲 Tab ko bhejo (WhatsApp)") { openUrl(RepoHandoff.url(d.ref, ff.text.toString(), k.firstOrNull())) }, UiKit.lp(this, 6))
        footer.removeAllViews()
        footer.addView(UiKit.primary(this, "🔎  Doosra repo") { out.removeAllViews(); linkF.setText(""); linkF.requestFocus(); footer.removeAllViews(); footer.addView(UiKit.primary(this, "🔎  Samjho") { go(linkF.text.toString()) }); (body.parent as? ScrollView)?.scrollTo(0, 0) })
    }

    private var safetyCard: LinearLayout? = null
    private fun scrollToSafety() { safetyCard?.let { c -> (body.parent as? ScrollView)?.smoothScrollTo(0, c.top + out.top) } }
    private fun card(title: String): LinearLayout { val c = UiKit.box(this); c.addView(UiKit.label(this, title).apply { textSize = 17f }); out.addView(c, UiKit.lp(this, 12)); return c }
    private fun cmdRow(c: String): View = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(UiKit.dp(context, 10), UiKit.dp(context, 6), UiKit.dp(context, 6), UiKit.dp(context, 6))
        background = UiKit.bg(context, 0xFF02161B.toInt(), 10)
        addView(UiKit.text(context, c, 13.5f, 0xFFB9F6CA.toInt()).apply { typeface = android.graphics.Typeface.MONOSPACE; setTextIsSelectable(true) }, LinearLayout.LayoutParams(0, -2, 1f))
        addView(UiKit.chip(context, "📋").apply { contentDescription = "Copy"; setOnClickListener { copy(c.substringBefore("   # ⚠️")) } })
        layoutParams = UiKit.lp(context, 6)
    }

    private fun safety(d: RepoData, v: Verdict) {
        val sc = card("🛡️ Safety"); safetyCard = sc
        if (v.redFlags.isNotEmpty()) sc.addView(UiKit.text(this, "❌ Red flags: " + v.redFlags.joinToString(", ") + ". Aise repo ka code/APK mat chalao.", 14.5f, UiKit.ACCENT, bold = true))
        val apks = RepoKinds.apks(d)
        if (apks.isEmpty()) { sc.addView(UiKit.helper(this, if (v.redFlags.isEmpty()) "Release mein koi APK nahi. Code chalane se pehle README padho, unknown script ko phone ki files/permissions mat do." else "")); return }
        sc.addView(UiKit.helper(this, "Install se PEHLE Karen APK ki permissions padhta hai (APK download karke uska manifest)."))
        val sameRel = apks.count { it.first.tag == apks.first().first.tag }
        if (sameRel > 1) sc.addView(UiKit.helper(this, "Tere phone (arm64) wala APK chuna. Is release mein ${sameRel - 1} aur APK bhi hain (GitHub pe)."))
        for ((r, a) in apks.take(1)) {
            val row = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            row.addView(UiKit.label(this, "📦 ${a.name}  ·  ${String.format(java.util.Locale.ROOT, "%.1f", a.size / 1_048_576.0)} MB  ·  ${r.tag}"))
            val res = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            row.addView(res)
            apkScans[a.url]?.let { showScan(res, a, it) } ?: res.addView(UiKit.secondary(this, "🔍 Permissions scan (download ${a.size / 1_048_576} MB)") { scan(a, res) }, UiKit.lp(this, 6))
            sc.addView(row, UiKit.lp(this, 10))
        }
    }

    private fun scan(a: RepoAsset, res: LinearLayout) {
        res.removeAllViews(); val st = UiKit.helper(this, "⏳ Download ho raha hai… 0%"); res.addView(st)
        bg({ val f = RepoNet.downloadApk(this, a) { pc -> ui.post { st.text = "⏳ Download ho raha hai… $pc%" } }; f to Axml.fromApk(f) }) { r ->
            @Suppress("UNCHECKED_CAST") val p = r as? Pair<File, ApkInfo>
            if (p == null) { st.text = "❌ Scan nahi hua: " + ((r as? Throwable)?.message ?: "").take(90); return@bg }
            apkScans[a.url] = p.second; res.removeAllViews(); showScan(res, a, p.second, p.first)
        }
    }
    private fun showScan(res: LinearLayout, a: RepoAsset, info: ApkInfo, file: File? = null) {
        res.addView(UiKit.text(this, ApkRisk.summary(info), 15f, UiKit.TEXT, bold = true))
        info.pkg?.let { res.addView(UiKit.helper(this, "Package: $it" + (info.versionName?.let { v -> "  ·  v$v" } ?: "") + (info.targetSdk?.let { t -> "  ·  target SDK $t" } ?: ""))) }
        val r = ApkRisk.rate(info)
        for (p in r.filter { it.lvl != ApkRisk.Lvl.LOW }.take(10)) res.addView(UiKit.text(this, "${p.lvl.tag} ${p.name}: ${p.say}", 14f))
        val low = r.count { it.lvl == ApkRisk.Lvl.LOW }; if (low > 0) res.addView(UiKit.helper(this, "🟢 $low normal permissions (internet, notifications…)"))
        val f = file ?: File(File(cacheDir, "autoedit/repoai"), a.name.replace(Regex("[^A-Za-z0-9._-]"), "_"))
        res.addView(UiKit.secondary(this, if (ApkRisk.high(info) > 0) "⚠️ Phir bhi install karo" else "⬇️ Install karo") { install(f) }, UiKit.lp(this, 6))
        data?.let { d -> verdict = RepoVerdict.judge(d, RepoNet.now(), apkScans.values.maxOfOrNull { ApkRisk.high(it) } ?: 0) }
    }
    private fun install(f: File) {
        if (!f.exists()) { toast("APK nahi mila, dobara scan karo"); return }
        try {
            val uri = Uri.parse("content://${AnyFileProvider.AUTHORITY}/" + Uri.encode(f.canonicalPath, "/"))
            startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e: Throwable) { toast("Installer nahi khula: Settings › Apps › Karen › Install unknown apps allow karo") }
    }

    fun ask(q: String) {
        val d = data ?: return
        val box = chatBox ?: return
        box.addView(UiKit.text(this, "🙋 $q", 14.5f, UiKit.ACCENT, bold = true).apply { setPadding(0, UiKit.dp(this@RepoAiActivity, 10), 0, 0) })
        val a = UiKit.text(this, "⏳ …", 14.5f); box.addView(a)
        val hits = RepoChat.search(chunks, q)
        if (!hasKey()) { a.text = RepoChat.offline(q, hits); return }
        bg({ ai(RepoChat.SYSTEM, RepoChat.user(d, q, hits)).trim().ifBlank { RepoChat.offline(q, hits) } }) { r -> a.text = (r as? String) ?: RepoChat.offline(q, hits) }
    }
}

/** v1.49 voice: repo_ai (EDITH) — "is repo ko samjhao", "github repo check karo", a GitHub link said/typed. Placed first; only GitHub/repo + an explain/check verb (or a repo link) is taken. */
object V149Repo : V146.Slice {
    const val ID = "repo_ai"
    @Volatile var enabled = true
    override val TOOLS: List<HfTools.T> = listOf(
        HfTools.T(ID, V146T.E, "🔎 Repo AI", "Karen Repo AI: explains a GitHub repo in Hinglish (what it is, type, worth it or hype from stars/age/updates/license, APK permission safety scan, how to run on the phone with Termux/Colab/APK, chat with the repo, send to Tab to add into Karen). Uses the link in the command, the last shared GitHub link, or the last repo.",
            listOf(V146T.s("url", "GitHub repo link or owner/repo (optional)")), V146T.S, V146T.H, false, "n:$ID",
            V146T.k("github repo", "repo samjhao", "repo check", "repo ai", "github link samjha", "repository explain"),
            V146T.k("is repo ko samjhao", "github repo check karo"), listOf("opened")),
    )
    override val OVERRIDES: List<HfTools.T> get() = emptyList()
    private val REPO = Regex("(?:^|[^\\p{L}\\p{N}])(?:github|git hub|githab|gitub|repo|repos|repository|repositery|रिपो|गिटहब|गिट हब)(?:$|[^\\p{L}\\p{N}])")
    private val VERB = Regex("(?:^|[^\\p{L}\\p{N}])(?:samjhao|samjha|samjhado|samjha do|samjha de|samjhaao|samjhna|samajh|explain|check|chek|check karo|batao|bata|bta|kya hai|kya karta|kaisa hai|kaisi hai|kaam ka|hype|safe hai|safe|analyse|analyze|review|scan|padh|padho|dekh|dekho|ai|summary|समझाओ|बताओ|चेक)(?:$|[^\\p{L}\\p{N}])")
    private val NOT = Regex("(?:^|[^\\p{L}\\p{N}])(?:push|publish|upload|commit|deploy|daalo|dalo|daal do|create|banao|bana do|banado|login|sign in|account|kholo app|app kholo|clone karo)(?:$|[^\\p{L}\\p{N}])")

    override fun route(t: String, raw: String): HfRouter.Route? {
        if (!enabled) return null
        val s = " ${t.lowercase()} "
        val ref = RepoLink.parse(raw) ?: RepoLink.parse(t)
        if (ref != null && RepoLink.isRepoLink(raw.ifBlank { t }) && !Regex("\\b(?:push|publish|upload|deploy|commit)\\b").containsMatchIn(s)) return V146T.r(ID, mapOf("url" to ref.url), "v1.49 repo link")
        if (Regex("(?:^|\\s)repo ai(?:\\s|$)").containsMatchIn(s)) return V146T.r(ID, emptyMap(), "v1.49 repo ai")
        if (!REPO.containsMatchIn(s) || !VERB.containsMatchIn(s) || NOT.containsMatchIn(s)) return null
        return V146T.r(ID, emptyMap(), "v1.49 repo explain")
    }

    /** What "is repo" means: the link said, else a GitHub link shared in the last 30 min, else the last repo opened. */
    fun target(ctx: Context, a: Map<String, String>): String? = a["url"]?.takeIf { it.isNotBlank() }
        ?: ToolExec.lastUrl?.takeIf { RepoLink.isRepoLink(it) && System.currentTimeMillis() - ToolExec.lastUrlAt < 30 * 60_000L }
        ?: RepoAiActivity.lastRepo(ctx)

    override fun native(ctx: Context, name: String, a: Map<String, String>, heard: String): HfResults.R? {
        if (name != ID) return null
        val q = target(ctx, a)
        RepoAiActivity.open(ctx, q)
        val r = q?.let { RepoLink.parse(it) }
        return HandsFree.show(ID, if (r != null) "🔎 ${r.full} samjha rahi hoon: Repo AI khol diya." else "🔎 Repo AI khol diya. GitHub link paste karo.",
            if (r != null) "${r.repo} repo samjha rahi hoon." else "Repo AI khol diya, link paste karo.", mapOf("opened" to "true"))
    }
}
