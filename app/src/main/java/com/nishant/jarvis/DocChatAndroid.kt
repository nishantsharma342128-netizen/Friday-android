package com.nishant.jarvis

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import android.speech.RecognizerIntent
import android.view.Gravity
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.io.File
import java.util.Locale
import java.util.UUID

/** v1.30 "PDF se baat": storage under filesDir/docchat/<id>/ (meta.json, chunks.json, doc.pdf, emb.bin). */
object DocStore {
    fun root(ctx: Context) = File(ctx.filesDir, "docchat").apply { mkdirs() }
    fun dir(ctx: Context, id: String) = File(root(ctx), id.replace(Regex("[^A-Za-z0-9_-]"), ""))
    fun list(ctx: Context): List<DocMeta> = (root(ctx).listFiles() ?: emptyArray()).mapNotNull { d -> try { DocMeta.parse(File(d, "meta.json").readText()) } catch (_: Exception) { null } }.sortedByDescending { it.created }
    fun meta(ctx: Context, id: String): DocMeta? = try { DocMeta.parse(File(dir(ctx, id), "meta.json").readText()) } catch (_: Exception) { null }
    fun chunks(ctx: Context, id: String): List<DocChunks.Chunk> = try { DocChunks.fromJson(File(dir(ctx, id), "chunks.json").readText()) } catch (_: Exception) { emptyList() }
    /** Page vectors (page number → vector); pages.json lists which page each row is (partial = quota ran out, resumed next time). */
    fun vecs(ctx: Context, id: String): Map<Int, FloatArray>? = try {
        val v = DocVec.unpack(File(dir(ctx, id), "emb.bin").readBytes())
        val p = org.json.JSONArray(File(dir(ctx, id), "emb_pages.json").readText())
        if (v.size != p.length() || v.isEmpty()) null else (0 until p.length()).associate { p.getInt(it) to v[it] }
    } catch (_: Exception) { null }
    fun pdf(ctx: Context, id: String): File? = File(dir(ctx, id), "doc.pdf").takeIf { it.exists() }
    fun delete(ctx: Context, id: String) { dir(ctx, id).deleteRecursively(); if (last(ctx) == id) setLast(ctx, "") }
    private fun sp(ctx: Context) = ctx.getSharedPreferences("jarvis_v130", Context.MODE_PRIVATE)
    fun last(ctx: Context): String = sp(ctx).getString("doc_last", "") ?: ""
    fun setLast(ctx: Context, id: String) { sp(ctx).edit().putString("doc_last", id).apply() }

    fun save(ctx: Context, title: String, kind: String, pages: List<DocText.Page>, source: String, pdfBytes: File? = null): DocMeta {
        val chunks = DocChunks.chunk(pages)
        if (chunks.isEmpty()) throw IllegalStateException(if (kind == "pdf") "Is PDF mein padhne layak text nahi mila (shayad scan/photo wali PDF hai)" else "Is file mein text nahi mila")
        val id = UUID.randomUUID().toString().take(12)
        val d = dir(ctx, id).apply { mkdirs() }
        File(d, "chunks.json").writeText(DocChunks.toJson(chunks))
        pdfBytes?.copyTo(File(d, "doc.pdf"), overwrite = true)
        val m = DocMeta(id, title.take(80), kind, pages.maxOfOrNull { it.n } ?: pages.size, chunks.size, pages.sumOf { it.text.length }, System.currentTimeMillis(), DocText.scannedPages(pages), source)
        File(d, "meta.json").writeText(m.toJson()); setLast(ctx, id)
        return m
    }
    fun saveVecs(ctx: Context, m: DocMeta, vecs: Map<Int, FloatArray>, complete: Boolean) {
        val keys = vecs.keys.sorted()
        File(dir(ctx, m.id), "emb.bin").writeBytes(DocVec.pack(keys.map { vecs.getValue(it) }))
        File(dir(ctx, m.id), "emb_pages.json").writeText(org.json.JSONArray(keys).toString())
        if (complete) File(dir(ctx, m.id), "meta.json").writeText(m.copy(embedded = true).toJson())
    }
}

/** Reading files into pages. PDF text = PDFBox-Android (pure Java; PdfRenderer only draws pixels). */
object DocImport {
    fun nameOf(ctx: Context, uri: Uri): String = try {
        ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
    } catch (_: Exception) { null } ?: (uri.lastPathSegment?.substringAfterLast('/') ?: "document")

    fun kindOf(name: String, mime: String?): String {
        val n = name.lowercase(Locale.ROOT); val m = (mime ?: "").lowercase(Locale.ROOT)
        return when {
            n.endsWith(".pdf") || m == "application/pdf" -> "pdf"
            n.endsWith(".docx") || m.contains("wordprocessingml") -> "docx"
            n.endsWith(".html") || n.endsWith(".htm") || m == "text/html" -> "html"
            n.endsWith(".txt") || n.endsWith(".md") || n.endsWith(".csv") || m.startsWith("text/") -> "text"
            else -> "pdf"
        }
    }

    /** Copy → extract → chunk → save. [progress] gets "page 40/402". Blocking: call off the main thread. */
    fun import(ctx: Context, uri: Uri, mime: String?, progress: (String) -> Unit): DocMeta {
        val name = nameOf(ctx, uri)
        val tmp = File(ctx.cacheDir, "docchat_in_" + System.nanoTime())
        try {
            ctx.contentResolver.openInputStream(uri)?.use { i -> tmp.outputStream().use { o -> i.copyTo(o) } } ?: throw IllegalStateException("File khul nahi payi")
            return importFile(ctx, tmp, name, kindOf(name, mime), uri.toString(), progress)
        } finally { tmp.delete() }
    }

    fun importFile(ctx: Context, f: File, name: String, kind: String, source: String, progress: (String) -> Unit): DocMeta {
        val title = name.substringBeforeLast('.').replace('_', ' ').trim().ifBlank { "Document" }
        return when (kind) {
            "pdf" -> { val pages = pdfPages(ctx, f, progress); progress("Tukde bana raha hoon…"); DocStore.save(ctx, title, "pdf", pages, source, f) }
            "docx" -> DocStore.save(ctx, title, "docx", DocText.fromDocx(f.readBytes()), source)
            "html" -> { val h = f.readText(); DocStore.save(ctx, DocText.title(h) ?: title, "web", DocText.fromHtml(h), source) }
            else -> DocStore.save(ctx, title, "text", DocText.fromPlain(f.readText()), source)
        }
    }

    fun pdfPages(ctx: Context, f: File, progress: (String) -> Unit): List<DocText.Page> {
        com.tom_roush.pdfbox.android.PDFBoxResourceLoader.init(ctx.applicationContext)
        val doc = try { com.tom_roush.pdfbox.pdmodel.PDDocument.load(f) } catch (e: com.tom_roush.pdfbox.pdmodel.encryption.InvalidPasswordException) {
            throw IllegalStateException("Ye PDF password wali hai — pehle bina password wali copy save karo")
        }
        doc.use { d ->
            val n = d.numberOfPages
            val st = com.tom_roush.pdfbox.text.PDFTextStripper().apply { sortByPosition = true; addMoreFormatting = false }
            val out = ArrayList<DocText.Page>(n)
            for (p in 1..n) {
                if (p == 1 || p % 10 == 0) progress("Padh raha hoon: page $p/$n")
                st.startPage = p; st.endPage = p
                val t = try { st.getText(d) } catch (_: Throwable) { "" }
                out.add(DocText.Page(p, DocText.clean(t)))
            }
            return out
        }
    }
}

/** Embeddings (his own key) + answering. */
object DocEngine {
    @Volatile var post: (String, org.json.JSONObject) -> String = { url, body -> Net.postJson(url, body, mapOf("x-goog-api-key" to Prefs.apiKey), timeoutMs = 60_000) }
    @Volatile var ask: (String, String) -> String = { sys, user -> com.nishant.jarvis.os.KarenAi.raw("docchatandroid", sys, user, listOf(Prefs.model) + Prefs.FALLBACK_MODELS, maxTokens = 1200, temperature = 0.2, thinking = null) }
    private const val URL = "https://generativelanguage.googleapis.com/v1beta/models/${DocVec.MODEL}:batchEmbedContents"
    private val qcache = HashMap<String, FloatArray>()

    /** Embeds the pages not yet in [have] (90 per call); on quota/network error returns what it got so far (saved, resumed later). */
    fun embedPages(pages: List<Pair<Int, String>>, have: Map<Int, FloatArray>, progress: (Map<Int, FloatArray>) -> Unit = {}): Pair<Map<Int, FloatArray>, Exception?> {
        val out = LinkedHashMap(have)
        val todo = pages.filter { it.first !in out }
        for (b in todo.chunked(90)) {
            try { DocVec.parseBatch(post(URL, DocVec.batchBody(b.map { it.second }, query = false))).forEachIndexed { i, v -> out[b[i].first] = v }; progress(out) }
            catch (e: Exception) { return out to e }
        }
        return out to null
    }
    fun embedQuery(q: String): FloatArray? = synchronized(qcache) { qcache[q] } ?: try { DocVec.parseBatch(post(URL, DocVec.batchBody(listOf(q), query = true))).firstOrNull()?.also { synchronized(qcache) { qcache[q] = it } } } catch (_: Exception) { null }

    data class Reply(val text: String, val pages: List<Int>, val hits: List<DocSearch.Hit>, val ai: Boolean, val unverified: List<Int> = emptyList())

    fun answer(m: DocMeta, chunks: List<DocChunks.Chunk>, bm: Bm25, vecs: Map<Int, FloatArray>?, q: String, hasKey: Boolean): Reply {
        val qv = if (hasKey && !vecs.isNullOrEmpty()) embedQuery(q) else null
        val hits = DocSearch.search(q, bm, vecs, qv, 6)
        if (!hasKey) return Reply(DocAnswer.offline(q, hits, "AI key nahi hai, offline search"), hits.map { it.chunk.page }.distinct(), hits, false)
        if (hits.isEmpty()) return Reply(DocAnswer.offline(q, hits, ""), emptyList(), hits, false)
        return try {
            val a = ask(DocAnswer.system(m.title, m.pages), DocAnswer.user(q, DocSearch.expand(hits, chunks))).trim()
            val bad = DocAnswer.unknownCites(a, DocSearch.expand(hits, chunks))
            Reply(a, DocAnswer.citedPages(a).filter { it !in bad }.ifEmpty { hits.map { it.chunk.page }.distinct().take(3) }, hits, true, bad)
        } catch (e: NetError) {
            val why = when { e.code == 429 -> "Gemini ka aaj ka free quota khatam, offline search"; e.code == 401 -> "Gemini key galat lag rahi hai, offline search"; else -> "Internet/AI nahi mila, offline search" }
            Reply(DocAnswer.offline(q, hits, why), hits.map { it.chunk.page }.distinct(), hits, false)
        } catch (e: Exception) { Reply(DocAnswer.offline(q, hits, "AI nahi mila, offline search"), hits.map { it.chunk.page }.distinct(), hits, false) }
    }
}

class DocChatActivity : Activity() {
    companion object {
        const val EXTRA_DOC = "doc"; const val EXTRA_Q = "q"; const val EXTRA_URI = "uri"; const val EXTRA_MIME = "mime"
        private const val REQ_PICK = 7301; private const val REQ_VOICE = 7302
        @Volatile var current: DocChatActivity? = null
    }
    private lateinit var body: LinearLayout
    private lateinit var footer: LinearLayout
    private var scroll: ScrollView? = null
    private var meta: DocMeta? = null
    private var chunks: List<DocChunks.Chunk> = emptyList()
    private var bm: Bm25? = null
    private var vecs: Map<Int, FloatArray>? = null
    private val chat = ArrayList<Triple<String, String, List<Int>>>()      // who, text, pages
    private var busy: String? = null
    private var input: EditText? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Prefs.init(this)
        val (root, c, f) = UiKit.screen(this); setContentView(root); try { Perms.applyInsets(root) } catch (_: Throwable) {}
        body = c; footer = f
        scroll = (root.getChildAt(0) as? ScrollView)
        handle(intent)
    }
    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); setIntent(intent); handle(intent) }
    override fun onResume() { super.onResume(); current = this }
    override fun onPause() { super.onPause(); if (current === this) current = null }

    private fun handle(i: Intent) {
        i.getStringExtra(EXTRA_URI)?.let { u -> importUri(Uri.parse(u), i.getStringExtra(EXTRA_MIME)); return }
        val id = i.getStringExtra(EXTRA_DOC) ?: if (i.getStringExtra(EXTRA_Q)?.isNotBlank() == true) DocStore.last(this) else null
        if (!id.isNullOrBlank() && DocStore.meta(this, id) != null) openDoc(id, i.getStringExtra(EXTRA_Q)) else renderLibrary()
    }

    // ------------------------------------------------------------ library
    fun renderLibrary() {
        meta = null
        val c = body; c.removeAllViews(); footer.removeAllViews()
        c.addView(UiKit.appBar(this, "📄 PDF se baat", { finish() }))
        c.addView(UiKit.helper(this, "Koi bhi PDF, notes (.txt/.md), Word (.docx) ya web page daalo — phir sawaal poocho. Karen sirf sahi pages padh ke jawab dega, page number ke saath (\"page 12 pe\")."))
        busy?.let { c.addView(UiKit.box(this).apply { addView(UiKit.label(this@DocChatActivity, "⏳ $it")) }) }
        val docs = DocStore.list(this)
        c.addView(UiKit.section(this, if (docs.isEmpty()) "Abhi koi document nahi" else "Mere documents (${docs.size})"))
        docs.forEach { m ->
            c.addView(UiKit.bigCard(this, if (m.kind == "pdf") "📕" else if (m.kind == "web") "🌐" else "📝", m.title, m.label + (if (m.scanned.isNotEmpty()) " · ${m.scanned.size} scan pages" else "")) { openDoc(m.id, null) }.apply {
                setOnLongClickListener { AlertDialog.Builder(this@DocChatActivity).setTitle(m.title).setItems(arrayOf("🗑️ Hatao")) { _, _ -> DocStore.delete(this@DocChatActivity, m.id); renderLibrary() }.show(); true }
                layoutParams = UiKit.lp(this@DocChatActivity, 8)
            })
        }
        c.addView(UiKit.section(this, "Kaise kaam karta hai"))
        c.addView(UiKit.helper(this, "1. File ke pages padh ke chhote tukde (har tukde pe page number)\n2. Tumhare sawaal se milte 6 tukde dhoondhe (offline search hamesha; Gemini key ho to AI search bhi)\n3. Gemini sirf un tukdon se jawab likhe, page number ke saath\nKey/internet nahi? Sabse milte hisse page number ke saath dikha dega.\nShare → \"Karen: PDF se baat\" se bhi daal sakte ho."))
        footer.addView(UiKit.primary(this, "📂 PDF / file chuno") { pick() })
    }

    private fun pick() {
        try {
            startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*")
                .putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("application/pdf", "text/plain", "text/markdown", "text/html", "text/csv", "application/vnd.openxmlformats-officedocument.wordprocessingml.document")), REQ_PICK)
        } catch (_: Exception) { toast("File picker nahi khula") }
    }

    private fun importUri(uri: Uri, mime: String?) {
        busy = "File padh raha hoon…"; renderLibrary()
        Thread {
            try {
                val m = DocImport.import(this, uri, mime ?: contentResolver.getType(uri)) { p -> runOnUiThread { busy = p; if (meta == null) renderLibrary() } }
                runOnUiThread { busy = null; openDoc(m.id, null) }
            } catch (e: Throwable) { runOnUiThread { busy = null; renderLibrary(); AlertDialog.Builder(this).setTitle("File nahi padh paya").setMessage(e.message ?: e.javaClass.simpleName).setPositiveButton("OK", null).show() } }
        }.start()
    }

    // ------------------------------------------------------------ chat
    fun openDoc(id: String, q: String?) {
        val m = DocStore.meta(this, id) ?: return renderLibrary()
        if (meta?.id != id) {
            meta = m; chunks = DocStore.chunks(this, id); bm = Bm25(chunks); vecs = DocStore.vecs(this, id); chat.clear(); DocStore.setLast(this, id)
            chat.add(Triple("jarvis", "📄 \"${m.title}\" ready: ${m.label}.\nKuch bhi poochho — jawab page number ke saath aayega." +
                (if (m.scanned.isNotEmpty()) "\n⚠️ ${m.scanned.size} pages scan/photo jaise hain (text nahi nikla): ${m.scanned.take(8).joinToString(", ")}${if (m.scanned.size > 8) "…" else ""}." else ""), emptyList()))
            if (!m.embedded && Prefs.apiKey.isNotBlank() && busy == null) embed(m)
        }
        renderChat()
        if (!q.isNullOrBlank()) ask(q)
    }

    private fun embed(m: DocMeta) {
        busy = "🧠 AI search bana raha hoon (ek baar)…"
        val pages = DocSearch.pageTexts(chunks)
        Thread {
            val (got, err) = DocEngine.embedPages(pages, vecs ?: emptyMap()) { part -> runOnUiThread { busy = "🧠 AI search: ${part.size}/${pages.size} pages"; if (meta?.id == m.id) renderStatus() } }
            val complete = got.size >= pages.size
            try { if (got.isNotEmpty()) DocStore.saveVecs(this, m, got, complete) } catch (_: Exception) {}
            runOnUiThread {
                busy = null
                if (meta?.id == m.id) {
                    vecs = got.ifEmpty { null }; if (complete) meta = m.copy(embedded = true)
                    if (err != null) chat.add(Triple("jarvis", "⚡ AI search ${got.size}/${pages.size} pages tak bana (${if ((err as? NetError)?.code == 429) "aaj ka free Gemini quota" else "internet/AI nahi mila"}). Baaki ke liye offline search chalega; agli baar khologe to aage se banega.", emptyList()))
                    renderChat()
                }
            }
        }.start()
    }

    private var statusView: TextView? = null
    private fun renderStatus() { statusView?.text = (meta?.let { (if (vecs != null) "🧠 AI + offline search" else "⚡ offline search") + " · ${it.pages} pages · ${chunks.size} tukde" } ?: "") + (busy?.let { "\n⏳ $it" } ?: "") }

    fun renderChat() {
        val m = meta ?: return renderLibrary()
        val c = body; c.removeAllViews(); footer.removeAllViews()
        c.addView(UiKit.appBar(this, "📄 ${m.title.take(28)}", { renderLibrary() }))
        statusView = UiKit.helper(this, ""); c.addView(statusView); renderStatus()
        chat.forEach { (who, text, pages) -> c.addView(bubble(who, text, pages)) }
        if (chat.size <= 1) c.addView(UiKit.chips(this, listOf("Is PDF ka summary", "Main points kya hain", "Page 1 pe kya hai").map { s -> UiKit.chip(this, s).apply { setOnClickListener { ask(s) } } }))
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        input = UiKit.field(this, "Sawaal poochho… (jaise: Article 21 kya kehta hai?)", "").apply {
            imeOptions = EditorInfo.IME_ACTION_SEND; setSingleLine(false); maxLines = 3
            setOnEditorActionListener { _, a, _ -> if (a == EditorInfo.IME_ACTION_SEND) { send(); true } else false }
        }
        row.addView(input, LinearLayout.LayoutParams(0, -2, 1f))
        row.addView(UiKit.chip(this, "🎤").apply { setOnClickListener { voice() } })
        row.addView(UiKit.chip(this, "➤").apply { setOnClickListener { send() } })
        footer.addView(row)
        scroll?.post { scroll?.fullScroll(View.FOCUS_DOWN) }
    }

    private fun bubble(who: String, text: String, pages: List<Int>): View = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        val me = who == "you"
        setPadding(UiKit.dp(context, 12), UiKit.dp(context, 10), UiKit.dp(context, 12), UiKit.dp(context, 10))
        background = UiKit.bg(context, if (me) UiKit.SURFACE2 else UiKit.SURFACE, 14)
        addView(UiKit.text(context, (if (me) "Tum" else "Karen"), 12f, if (me) UiKit.DIM else UiKit.ACCENT, bold = true))
        addView(UiKit.text(context, text, 15f).apply { setTextIsSelectable(true) })
        if (pages.isNotEmpty()) addView(UiKit.chips(context, pages.take(8).map { p -> UiKit.chip(context, "📄 page $p").apply { setOnClickListener { showPage(p) } } }))
        layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = UiKit.dp(context, 8); if (me) marginStart = UiKit.dp(context, 40) else marginEnd = UiKit.dp(context, 20) }
    }

    private fun send() { val t = input?.text?.toString()?.trim().orEmpty(); if (t.isNotEmpty()) { input?.setText(""); ask(t) } }

    fun ask(q: String) {
        val m = meta ?: return; val b = bm ?: return
        chat.add(Triple("you", q, emptyList())); chat.add(Triple("jarvis", "…", emptyList())); renderChat()
        val v = vecs
        Thread {
            val r = DocEngine.answer(m, chunks, b, v, q, Prefs.apiKey.isNotBlank())
            val text = r.text + (if (r.unverified.isNotEmpty()) "\n\n⚠️ Page ${r.unverified.joinToString(", ")} maine jo hisse padhe unme nahi tha — khud check karna." else "")
            runOnUiThread {
                if (chat.isNotEmpty() && chat.last().second == "…") chat.removeAt(chat.size - 1)
                chat.add(Triple("jarvis", text, r.pages)); renderChat()
                try { Assistant.say(SpeakShort.of(text.replace(Regex("\\(page[^)]*\\)"), "")), log = false) } catch (_: Throwable) {}
            }
        }.start()
    }

    /** Tap "📄 page 12" → that page (PDF: rendered with PdfRenderer; text docs: the text). */
    private fun showPage(p: Int) {
        val m = meta ?: return
        val pdf = DocStore.pdf(this, m.id)
        val v: View = if (pdf != null) {
            val bmp = try { renderPage(pdf, p) } catch (_: Throwable) { null }
            if (bmp != null) ScrollView(this).apply { addView(ImageView(this@DocChatActivity).apply { setImageBitmap(bmp); adjustViewBounds = true }) } else pageText(p)
        } else pageText(p)
        AlertDialog.Builder(this).setTitle("📄 page $p").setView(v).setPositiveButton("OK", null).setNeutralButton("Ye page samjhao") { _, _ -> ask("page $p ko simple mein samjhao") }.show()
    }
    private fun pageText(p: Int) = ScrollView(this).apply { addView(UiKit.text(this@DocChatActivity, chunks.filter { it.page == p }.joinToString("\n\n") { it.text }.ifBlank { "Is page pe text nahi hai." }, 14f).apply { setPadding(UiKit.dp(context, 16), 8, UiKit.dp(context, 16), 8); setTextIsSelectable(true) }) }

    private fun renderPage(f: File, p: Int): Bitmap? {
        ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY).use { fd ->
            PdfRenderer(fd).use { r ->
                if (p < 1 || p > r.pageCount) return null
                r.openPage(p - 1).use { pg ->
                    val w = 1080; val h = (w.toFloat() * pg.height / pg.width).toInt().coerceAtMost(4000)
                    val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888); b.eraseColor(0xFFFFFFFF.toInt())
                    pg.render(b, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY); return b
                }
            }
        }
    }

    private fun voice() {
        try { startActivityForResult(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE, "hi-IN").putExtra(RecognizerIntent.EXTRA_PROMPT, "Document se kya poochna hai?"), REQ_VOICE) } catch (_: Exception) { toast("Voice input nahi mila — type karo") }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION") super.onActivityResult(requestCode, resultCode, data)
        if (resultCode != RESULT_OK || data == null) return
        if (requestCode == REQ_PICK) data.data?.let { u -> try { contentResolver.takePersistableUriPermission(u, Intent.FLAG_GRANT_READ_URI_PERMISSION) } catch (_: Exception) {}; importUri(u, contentResolver.getType(u)) }
        if (requestCode == REQ_VOICE) data.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.let { if (meta != null) ask(it) }
    }
    @Deprecated("Deprecated in Java")
    override fun onBackPressed() { if (meta != null) renderLibrary() else @Suppress("DEPRECATION") super.onBackPressed() }
    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()
}

/** Share → "JARVIS: PDF se baat" and "Open with JARVIS" for PDFs / docs. */
class DocShareActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        @Suppress("DEPRECATION")
        val uri: Uri? = IntentGuard.data(intent) ?: IntentGuard.stream(intent)   // v1.68: content:// only
        if (uri != null) startActivity(Intent(this, DocChatActivity::class.java).setDataAndType(uri, intent.type).putExtra(DocChatActivity.EXTRA_URI, uri.toString()).putExtra(DocChatActivity.EXTRA_MIME, intent.type)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK))
        else Toast.makeText(this, "Koi file nahi mili", Toast.LENGTH_SHORT).show()
        finish()
    }
}
