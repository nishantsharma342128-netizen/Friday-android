package com.nishant.jarvis

import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.util.Locale
import java.util.zip.ZipInputStream
import kotlin.math.ln
import kotlin.math.sqrt

/**
 * v1.30 "PDF se baat" core (pure, unit-tested in V130DocTest). A document becomes pages → chunks (never crossing a page, so every
 * answer can say "page 12 pe") → BM25 index (offline, always) + Gemini embeddings (only with his own key, cached on disk) → the
 * top chunks go to Gemini with a "cite page numbers, use only these passages" prompt. No key / no quota → the best passages are
 * shown as they are, with page numbers ([DocAnswer.offline]).
 */
object DocText {
    data class Page(val n: Int, val text: String)

    /** Clean extracted text: join hyphenated line breaks, drop page-furniture whitespace, keep paragraph breaks. */
    fun clean(s: String): String = s.replace("\r", "")
        .replace(Regex("(\\p{L})-\\n(\\p{Ll})"), "$1$2")
        .replace(Regex("[ \\t\\u00A0]+"), " ")
        .replace(Regex(" *\\n *"), "\n")
        .replace(Regex("\\n{3,}"), "\n\n")
        .trim()

    /** Plain text / markdown: form feeds are pages; otherwise ~[perPage] chars per "page" on paragraph boundaries. */
    fun fromPlain(text: String, perPage: Int = 3000): List<Page> {
        val t = text.replace("\r", "")
        if (t.contains('\u000C')) return t.split('\u000C').mapIndexed { i, p -> Page(i + 1, clean(p)) }.filter { it.text.isNotBlank() }
        val out = ArrayList<Page>(); val sb = StringBuilder()
        for (para in t.split(Regex("\\n\\s*\\n"))) {
            if (sb.length + para.length > perPage && sb.isNotEmpty()) { out.add(Page(out.size + 1, clean(sb.toString()))); sb.setLength(0) }
            if (para.length > perPage * 2) { para.chunked(perPage).forEach { c -> if (sb.isNotEmpty()) { out.add(Page(out.size + 1, clean(sb.toString()))); sb.setLength(0) }; sb.append(c) } }
            else sb.append(para).append("\n\n")
        }
        if (sb.isNotBlank()) out.add(Page(out.size + 1, clean(sb.toString())))
        return out
    }

    /** .docx = zip with word/document.xml; paragraphs → lines, explicit page breaks → pages (else ~3000 chars per page). */
    fun fromDocx(bytes: ByteArray): List<Page> {
        var xml: String? = null
        ZipInputStream(ByteArrayInputStream(bytes)).use { z ->
            while (true) { val e = z.nextEntry ?: break; if (e.name == "word/document.xml") { xml = z.readBytes().toString(Charsets.UTF_8); break } }
        }
        val x = xml ?: throw IllegalArgumentException("docx mein text nahi mila")
        val marked = x.replace(Regex("<w:br [^>]*w:type=\"page\"[^>]*/>|<w:lastRenderedPageBreak/>"), "\u000C")
            .replace(Regex("</w:p>"), "\n").replace(Regex("<w:tab/>"), " ")
        val sb = StringBuilder()
        Regex("<w:t(?: [^>]*)?>([^<]*)</w:t>|\\n|\\u000C").findAll(marked).forEach { m -> sb.append(if (m.groups[1] != null) unxml(m.groupValues[1]) else m.value) }
        val text = sb.toString()
        return if (text.count { it == '\u000C' } >= 1 && text.length / (text.count { it == '\u000C' } + 1) < 8000) fromPlain(text) else fromPlain(text.replace("\u000C", "\n"))
    }

    /** A web page (from the JARVIS Browser or a shared .html). */
    fun fromHtml(html: String): List<Page> {
        val body = html.replace(Regex("(?is)<(script|style|noscript|svg|nav|footer|header)[^>]*>.*?</\\1>"), " ")
            .replace(Regex("(?i)<br\\s*/?>|</(p|div|li|h[1-6]|tr|section|article)>"), "\n").replace(Regex("<[^>]+>"), " ")
        return fromPlain(unxml(body).replace(Regex("[ \\t]+"), " ").replace(Regex("\\n\\s*\\n+"), "\n\n"))
    }

    fun unxml(s: String) = s.replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&apos;", "'").replace("&#39;", "'").replace("&nbsp;", " ").replace("&amp;", "&")

    fun title(html: String): String? = Regex("(?is)<title[^>]*>(.*?)</title>").find(html)?.groupValues?.get(1)?.let { unxml(it).trim() }?.takeIf { it.isNotBlank() }

    /** Pages with almost no text = scanned images (needs OCR). */
    fun scannedPages(pages: List<Page>): List<Int> = pages.filter { it.text.replace(Regex("\\s"), "").length < 25 }.map { it.n }
}

object DocChunks {
    data class Chunk(val id: Int, val page: Int, val text: String)

    /** ~[target] chars per chunk on sentence boundaries, [overlap] chars carried over, never across pages. */
    fun chunk(pages: List<DocText.Page>, target: Int = 900, overlap: Int = 150): List<Chunk> {
        val out = ArrayList<Chunk>()
        for (p in pages) {
            val t = p.text.trim(); if (t.length < 3) continue
            if (t.length <= target * 1.3) { out.add(Chunk(out.size, p.n, t)); continue }
            val sents = t.split(Regex("(?<=[.!?।])\\s+|\\n+")).filter { it.isNotBlank() }.map { "$it " }
            val sb = StringBuilder()
            for (s in sents) {
                if (sb.length + s.length > target && sb.length > target / 3) {
                    out.add(Chunk(out.size, p.n, sb.toString().trim()))
                    val tail = sb.takeLast(overlap).toString(); sb.setLength(0)
                    sb.append(tail.substring((tail.indexOf(' ').takeIf { it in 0..40 } ?: -1) + 1))
                }
                if (s.length > target * 2) s.chunked(target).forEach { c -> sb.append(c); if (sb.length > target) { out.add(Chunk(out.size, p.n, sb.toString().trim())); sb.setLength(0) } }
                else sb.append(s)
            }
            if (sb.isNotBlank() && sb.trim().length > 20) out.add(Chunk(out.size, p.n, sb.toString().trim()))
            else if (sb.isNotBlank() && out.isNotEmpty() && out.last().page == p.n) out[out.size - 1] = out.last().copy(text = out.last().text + " " + sb.toString().trim())
        }
        return out
    }

    fun toJson(c: List<Chunk>): String = JSONArray().apply { c.forEach { put(JSONArray().put(it.page).put(it.text)) } }.toString()
    fun fromJson(s: String): List<Chunk> { val a = JSONArray(s); return (0 until a.length()).map { val r = a.getJSONArray(it); Chunk(it, r.getInt(0), r.getString(1)) } }
}

/** Offline BM25 (k1 1.4, b 0.75) with Hinglish question words dropped and a small Hinglish→English bridge. */
class Bm25(val chunks: List<DocChunks.Chunk>, private val k1: Double = 1.4, private val b: Double = 0.75) {
    private val tf: List<Map<String, Int>> = chunks.map { c -> Bm25.tokens(c.text).groupingBy { it }.eachCount() }
    private val len = tf.map { m -> m.values.sum() }
    private val avg = if (len.isEmpty()) 1.0 else len.average().coerceAtLeast(1.0)
    private val df = HashMap<String, Int>().apply { tf.forEach { m -> m.keys.forEach { k -> this[k] = (this[k] ?: 0) + 1 } } }
    private val n = chunks.size

    fun idf(t: String): Double { val d = df[t] ?: 0; return ln(1 + (n - d + 0.5) / (d + 0.5)) }

    /** (chunk index, score) best first; only chunks sharing at least one query term. */
    fun search(query: String, k: Int = 8): List<Pair<Int, Double>> {
        val q = queryTerms(query); if (q.isEmpty()) return emptyList()
        val scores = DoubleArray(n)
        for (t in q) {
            val w = idf(t)
            for (i in 0 until n) {
                val f = tf[i][t] ?: continue
                scores[i] += w * f * (k1 + 1) / (f + k1 * (1 - b + b * len[i] / avg))
            }
        }
        // phrase bonus: "article 21", "section 80c" — adjacent query terms that appear together
        val ql = query.lowercase(Locale.ROOT)
        Regex("\\b(article|section|rule|chapter|part|schedule|clause|para|page|unit|lesson|adhyay)\\s+([0-9]+[a-z]?)\\b").findAll(ql).forEach { m ->
            val ph = Regex("\\b" + Regex.escape(m.groupValues[1]) + "\\s+" + Regex.escape(m.groupValues[2]) + "\\b", RegexOption.IGNORE_CASE)
            // law books / textbooks write the heading as "21. Protection of life…" or "Section 80C." — boost the chunk that starts that numbered item
            val head = Regex("(?<![0-9A-Za-z])" + Regex.escape(m.groupValues[2]) + "\\.\\s*\\(?[A-Z][a-z]")
            val num = m.groupValues[2].toIntOrNull()
            val prev = num?.let { Regex("(?<![0-9A-Za-z])" + (it - 1) + "\\.\\s*\\(?[A-Z][a-z]") }
            val listing = Regex("(?<![0-9A-Za-z])\\d{1,3}[A-Z]?\\.\\s+[A-Z][a-z]")
            for (i in 0 until n) {
                if (scores[i] <= 0) continue
                val tx = chunks[i].text
                if (ph.containsMatchIn(tx)) scores[i] *= 1.8
                if (head.containsMatchIn(tx)) {
                    scores[i] *= 2.5
                    if (prev != null && prev.containsMatchIn(tx)) scores[i] *= 1.6          // "20. …" then "21. …" = the numbered body, not a stray "21."
                    if (listing.findAll(tx).count() >= 6) scores[i] *= 0.4                  // a contents/index page lists every heading
                }
            }
        }
        return scores.withIndex().filter { it.value > 0 }.sortedByDescending { it.value }.take(k).map { it.index to it.value }
    }

    fun queryTerms(q: String): List<String> {
        val ql = q.lowercase(Locale.ROOT)
        val raw = tokens(PHRASES.entries.fold(ql) { acc, (k, v) -> if (acc.contains(k)) acc.replace(k, v) else acc })
        val out = LinkedHashSet<String>()
        for (t in raw) { out.add(t); BRIDGE[t]?.let { out.addAll(it.split(' ')) } }
        return out.toList()
    }

    companion object {
        private val STOP = ("a an the of to in on at for by with and or is are was were be been it this that these those as from into about what which who whom whose when where why how " +
            "do does did can could should would will shall may might i me my we our you your he she they them his her their its not no yes any all some than then there here also " +
            "kya kyaa kya-kya hai hain tha thi the ho hota hoti hote ka ki ke ko se me mein mai main par pe pr aur ya bhi to toh ye yeh wo woh isme ismein usme uska uski uske iska iski iske is us " +
            "batao bata btao bataye bataiye samjhao samjha samjhaiye bolo kaho kehta kehti kahta likha likhi likhe diya gaya gayi gaye hua hui hue kar karo kare karta karti karte " +
            "kaun kon kab kaha kahan kaise kyun kyu kitna kitni kitne konsa kaunsa kis kisko kise jo jab tab ab abhi please plz bhai yaar sir pdf document doc file page pages padh padho " +
            "mujhe mera meri mere hum ham aap tum tera teri tere kuch sab saare sare wala wali wale chahiye de do dena").split(' ').toSet()
        /** Indian names for things the English text calls something else. */
        val PHRASES = mapOf("lok sabha" to "house of the people", "rajya sabha" to "council of states", "vidhan sabha" to "legislative assembly", "vidhan parishad" to "legislative council",
            "supreme court" to "supreme court", "high court" to "high court", "maulik adhikar" to "fundamental rights", "maulik kartavya" to "fundamental duties", "pm " to "prime minister ",
            "cm " to "chief minister ", "income tax" to "income tax", "gst" to "goods and services tax")
        /** Hinglish words → the English the document probably uses (offline only; embeddings handle the rest). */
        val BRIDGE = mapOf("maximum" to "maximum more consist", "zyada" to "more maximum", "minimum" to "minimum less", "sadasya" to "members member", "umar" to "age", "umr" to "age", "adhikar" to "rights right", "adhikaar" to "rights right", "kanoon" to "law", "kanun" to "law", "naukri" to "employment job", "rozgar" to "employment",
            "shiksha" to "education", "padhai" to "education study", "paisa" to "money amount", "paise" to "money amount", "fees" to "fee fees", "shulk" to "fee", "kar" to "tax",
            "tax" to "tax taxes", "chunav" to "election", "sarkar" to "government", "sarkaar" to "government", "rashtrapati" to "president", "pradhanmantri" to "prime minister",
            "sansad" to "parliament", "nyayalay" to "court", "adalat" to "court", "dharm" to "religion religious", "dharma" to "religion", "bhasha" to "language", "rajya" to "state states",
            "naagrik" to "citizen citizens citizenship", "nagrik" to "citizen citizens citizenship", "nagrikta" to "citizenship", "samanta" to "equality", "azadi" to "freedom liberty",
            "aazadi" to "freedom liberty", "jeevan" to "life", "jivan" to "life", "mrityu" to "death", "saza" to "punishment penalty", "jurmana" to "fine penalty", "shadi" to "marriage married",
            "shaadi" to "marriage married", "bachche" to "child children", "bacche" to "child children", "aurat" to "women woman", "mahila" to "women woman", "ghar" to "home house",
            "zameen" to "land property", "sampatti" to "property", "aay" to "income", "kamai" to "income earnings", "kharcha" to "expense expenses", "chhoot" to "exemption deduction",
            "chhut" to "exemption deduction", "taarikh" to "date", "tarikh" to "date", "samay" to "time", "din" to "day days", "saal" to "year years", "mahina" to "month", "mahine" to "months",
            "niyam" to "rule rules", "dand" to "penalty punishment", "mantri" to "minister", "rajyapal" to "governor", "faisla" to "decision judgment", "sawal" to "question", "jawab" to "answer",
            "parichay" to "introduction", "saransh" to "summary", "nishkarsh" to "conclusion", "udaharan" to "example", "paribhasha" to "definition", "matlab" to "meaning definition", "umar" to "age", "umr" to "age", "umra" to "age", "kartavya" to "duties duty", "kartavy" to "duties duty",
            "maulik" to "fundamental", "sadasya" to "members member", "chhuachhut" to "untouchability", "chhuachhoot" to "untouchability", "garib" to "poor", "kisan" to "farmer farmers agriculture", "vidhan" to "legislative legislature",
            "maximum" to "exceed maximum", "zyada" to "more exceed", "jyada" to "more exceed", "kam" to "less minimum", "minimum" to "minimum least")
        private fun stem(w: String): String = when {
            w.length > 5 && w.endsWith("ies") -> w.dropLast(3) + "y"
            w.length > 4 && w.endsWith("es") && (w.endsWith("sses") || w.endsWith("ches") || w.endsWith("shes") || w.endsWith("xes")) -> w.dropLast(2)
            w.length > 3 && w.endsWith("s") && !w.endsWith("ss") && !w.endsWith("us") && !w.endsWith("is") -> w.dropLast(1)
            else -> w
        }
        fun tokens(s: String): List<String> = Regex("[\\p{L}\\p{N}]+").findAll(s.lowercase(Locale.ROOT)).map { it.value }
            .filter { it.length > 1 || it[0].isDigit() }.filter { it !in STOP }.map { stem(it) }.toList()
    }
}

/** Embedding math + disk format (float32, little-endian, [n][dim]). */
object DocVec {
    const val MODEL = "gemini-embedding-001"
    const val DIM = 256
    fun norm(v: FloatArray): FloatArray { var s = 0.0; for (x in v) s += x * x; val r = if (s > 0) (1.0 / sqrt(s)).toFloat() else 0f; return FloatArray(v.size) { v[it] * r } }
    fun dot(a: FloatArray, b: FloatArray): Float { var s = 0f; for (i in 0 until minOf(a.size, b.size)) s += a[i] * b[i]; return s }
    fun pack(vs: List<FloatArray>): ByteArray {
        val dim = vs.firstOrNull()?.size ?: 0
        val bb = java.nio.ByteBuffer.allocate(8 + vs.size * dim * 4).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        bb.putInt(vs.size).putInt(dim); vs.forEach { v -> v.forEach { bb.putFloat(it) } }; return bb.array()
    }
    fun unpack(b: ByteArray): List<FloatArray> {
        if (b.size < 8) return emptyList()
        val bb = java.nio.ByteBuffer.wrap(b).order(java.nio.ByteOrder.LITTLE_ENDIAN); val n = bb.int; val dim = bb.int
        if (n < 0 || dim <= 0 || b.size < 8 + n.toLong() * dim * 4) return emptyList()
        return List(n) { FloatArray(dim) { bb.float } }
    }
    /** Gemini batchEmbedContents body (RETRIEVAL_DOCUMENT for chunks, RETRIEVAL_QUERY for his question). */
    fun batchBody(texts: List<String>, query: Boolean): JSONObject = JSONObject().put("requests", JSONArray().apply {
        texts.forEach { t -> put(JSONObject().put("model", "models/$MODEL").put("content", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", t.take(6000)))))
            .put("taskType", if (query) "RETRIEVAL_QUERY" else "RETRIEVAL_DOCUMENT").put("outputDimensionality", DIM)) }
    })
    fun parseBatch(resp: String): List<FloatArray> {
        val a = JSONObject(resp).getJSONArray("embeddings")
        return (0 until a.length()).map { i -> val v = a.getJSONObject(i).getJSONArray("values"); norm(FloatArray(v.length()) { v.getDouble(it).toFloat() }) }
    }
}

/** Retrieval: BM25 always, + embeddings when present, fused with reciprocal-rank fusion. */
object DocSearch {
    data class Hit(val chunk: DocChunks.Chunk, val score: Double, val via: String)

    fun pageAsked(q: String): Int? = Regex("(?i)\\b(?:page|pg|panna|prishth|pej|p\\.)\\s*(?:no\\.?|number|num)?\\s*(\\d{1,4})\\b|\\b(\\d{1,4})\\s*(?:wa|we|th|nd|rd|st)?\\s*(?:page|panna)\\b").find(q)?.let { m -> (m.groups[1] ?: m.groups[2])?.value?.toIntOrNull() }
    fun wantsSummary(q: String) = Regex("(?i)\\b(summary|summarise|summarize|saar|saransh|overview|kis baare|kiske baare|kya hai ye|ye kya hai|main points|key points|mukhya|important points|short mein)\\b").containsMatchIn(q)

    /**
     * [pageVecs] = one embedding per PAGE (page number → vector). Per page, not per chunk, because the free Gemini key allows ~1000
     * embedding requests a day (measured: 429 "embed_content_free_tier_requests, limit: 1000") — a 400-page PDF fits in one day, chunks wouldn't.
     * The semantic list = chunks of the closest pages (best lexical chunk of each page first); fused with BM25 by reciprocal rank.
     */
    fun search(q: String, bm: Bm25, pageVecs: Map<Int, FloatArray>?, qvec: FloatArray?, k: Int = 6): List<Hit> {
        val chunks = bm.chunks; if (chunks.isEmpty()) return emptyList()
        pageAsked(q)?.let { p -> val onPage = chunks.filter { it.page == p }; if (onPage.isNotEmpty()) return onPage.take(k).map { Hit(it, 1.0, "page $p") } }
        if (wantsSummary(q) && bm.search(q.replace(Regex("(?i)summary|summarise|summarize|saar|saransh|overview|main points|key points|important points|short mein"), " "), 1).isEmpty()) return spread(chunks, k + 2)
        val lex = bm.search(q, 30)
        val lexScore = lex.toMap()
        val sem = ArrayList<Int>()
        if (!pageVecs.isNullOrEmpty() && qvec != null) {
            val pages = pageVecs.entries.map { it.key to DocVec.dot(it.value, qvec) }.sortedByDescending { it.second }.take(8)
            val byPage = chunks.indices.groupBy { chunks[it].page }
            pages.forEach { (p, _) -> (byPage[p] ?: emptyList()).sortedByDescending { lexScore[it] ?: 0.0 }.take(2).forEach { sem.add(it) } }
        }
        if (sem.isEmpty()) return lex.take(k).map { Hit(chunks[it.first], it.second, "bm25") }
        val fused = HashMap<Int, Double>(); val via = HashMap<Int, String>()
        lex.forEachIndexed { r, (i, _) -> fused[i] = (fused[i] ?: 0.0) + 1.0 / (60 + r); via[i] = "bm25" }
        sem.forEachIndexed { r, i -> fused[i] = (fused[i] ?: 0.0) + 1.0 / (60 + r); via[i] = if (via[i] == "bm25") "both" else "ai" }
        return fused.entries.sortedByDescending { it.value }.take(k).map { Hit(chunks[it.key], it.value, via[it.key] ?: "") }
    }

    /** Page texts to embed, in page order (chunks joined back per page, capped for the embedding model's input). */
    fun pageTexts(chunks: List<DocChunks.Chunk>): List<Pair<Int, String>> = chunks.groupBy { it.page }.entries.sortedBy { it.key }.map { (p, cs) -> p to ("page $p: " + cs.joinToString(" ") { it.text }).take(6000) }

    /** Neighbour expansion: a passage cut mid-sentence ("(a) not more th…") brings the next chunk along, so the AI sees the whole clause. */
    fun expand(hits: List<Hit>, chunks: List<DocChunks.Chunk>, top: Int = 3, max: Int = 12): List<Hit> {
        val out = ArrayList(hits); val have = hits.map { it.chunk.id }.toHashSet()
        for (h in hits.take(top)) for (d in listOf(1, -1)) {
            if (out.size >= max) break
            val nb = chunks.getOrNull(h.chunk.id + d) ?: continue
            if (nb.id !in have && kotlin.math.abs(nb.page - h.chunk.page) <= 1) { out.add(Hit(nb, h.score * 0.9, h.via + if (d > 0) "+next" else "+prev")); have.add(nb.id) }
        }
        return out
    }

    /** Evenly spread sample for "is PDF ka summary". */
    fun spread(chunks: List<DocChunks.Chunk>, k: Int): List<Hit> {
        if (chunks.size <= k) return chunks.map { Hit(it, 1.0, "spread") }
        return (0 until k).map { i -> chunks[(i.toLong() * (chunks.size - 1) / (k - 1)).toInt()] }.distinct().map { Hit(it, 1.0, "spread") }
    }
}

object DocAnswer {
    fun system(title: String, pages: Int) = """You are Friday, answering questions about ONE document the user gave you: "$title" ($pages pages).
Rules:
- Use ONLY the numbered passages given. Each passage starts with its page number like [page 12].
- After each fact write the page in brackets like (page 12). Several pages: (page 12, 14).
- If the passages do not contain the answer, say clearly "Ye is document mein nahi mila" and name the closest pages. Never invent facts, numbers or page numbers.
- Reply in simple Hinglish (Roman Hindi + English words) unless the user wrote in pure English or Hindi script; then use that.
- Short: at most 8 lines; bullet points for lists. Quote exact numbers/dates/names from the passages."""

    fun user(question: String, hits: List<DocSearch.Hit>): String = buildString {
        append("PASSAGES:\n")
        hits.sortedBy { it.chunk.page }.forEach { h -> append("[page ${h.chunk.page}] ").append(h.chunk.text.take(1600)).append("\n\n") }
        append("QUESTION: ").append(question.trim())
    }

    /** Pages the answer cites, and any it cites that were NOT in the passages (shown as "check karo"). */
    fun citedPages(answer: String): List<Int> = Regex("(?i)\\b(?:page|pg|p\\.|pej|panna|prishth)\\s*(\\d{1,4}(?:\\s*(?:,|-|–|aur|and|&)\\s*\\d{1,4})*)").findAll(answer)
        .flatMap { m -> Regex("\\d{1,4}").findAll(m.groupValues[1]).map { it.value.toInt() } }.distinct().toList()
    fun unknownCites(answer: String, hits: List<DocSearch.Hit>): List<Int> { val ok = hits.map { it.chunk.page }.toSet(); return citedPages(answer).filter { it !in ok } }

    /** No key / quota / offline: the best passages as they are, with the sentence that matches most. */
    fun offline(question: String, hits: List<DocSearch.Hit>, why: String): String {
        if (hits.isEmpty()) return "🔎 Is sawaal ke shabd document mein nahi mile. Dusre shabd try karo (jaise English term), ya \"page 5 pe kya hai\" poochho." + (if (why.isNotBlank()) "\n($why)" else "")
        val q = Bm25.tokens(question).toSet()
        return buildString {
            append("🔎 ").append(why.ifBlank { "Offline search" }).append(" — ye hisse sabse milte hain:\n")
            hits.distinctBy { it.chunk.page }.take(3).forEach { h -> append("\n📄 page ${h.chunk.page}: “").append(bestSnippet(h.chunk.text, q)).append("”\n") }
        }.trim()
    }

    fun bestSnippet(text: String, q: Set<String>, max: Int = 260): String {
        val sents = text.split(Regex("(?<=[\\p{Ll})\\]][.!?।])\\s+(?=[\\p{Lu}(0-9])|\\n+")).map { it.trim() }.filter { it.length > 15 }.ifEmpty { listOf(text) }
        val best = sents.maxByOrNull { s -> Bm25.tokens(s).count { it in q } * 10 - s.length / 200 } ?: text
        val i = sents.indexOf(best)
        val joined = (best + (sents.getOrNull(i + 1)?.let { " $it" } ?: "")).trim()
        return if (joined.length > max) joined.take(max).substringBeforeLast(' ') + "…" else joined
    }
}

/** Document metadata saved beside its chunks. */
data class DocMeta(val id: String, val title: String, val kind: String, val pages: Int, val chunks: Int, val chars: Int, val created: Long,
                   val scanned: List<Int> = emptyList(), val source: String = "", val embedded: Boolean = false) {
    fun toJson(): String = JSONObject().put("id", id).put("title", title).put("kind", kind).put("pages", pages).put("chunks", chunks).put("chars", chars)
        .put("created", created).put("scanned", JSONArray(scanned)).put("source", source).put("embedded", embedded).toString()
    companion object {
        fun parse(s: String): DocMeta { val j = JSONObject(s); val sc = j.optJSONArray("scanned")
            return DocMeta(j.getString("id"), j.getString("title"), j.optString("kind", "pdf"), j.optInt("pages"), j.optInt("chunks"), j.optInt("chars"), j.optLong("created"),
                if (sc == null) emptyList() else (0 until sc.length()).map { sc.getInt(it) }, j.optString("source"), j.optBoolean("embedded")) }
    }
    val label: String get() = "$pages ${if (kind == "pdf") "pages" else "hisse"} · $chunks tukde" + (if (embedded) " · 🧠 AI search" else " · ⚡ offline search")
}

/** "PDF se baat" voice/chat intent (tool layer). */
object DocIntent {
    private val DOC = Regex("\\b(?:pdf|pdfs|document|documents|doc|docx|notes|ebook|e-book|kitab|kitaab|book|chapter|syllabus|textbook)\\b")
    private val ACT = Regex("\\b(?:se baat|se poocho|se pucho|se puchho|padh|padho|padhke|padh ke|samjha|samjhao|summary|saar|khol|kholo|chat|sawal|sawaal|question|poochna|puchna|answer|jawab|dhoondh|dhundh|search|daal|upload|load)\\b")
    /** v1.33: "meri PDF mein Article 21 kya kehta hai" — a question ABOUT what is inside his document (no "padh/poocho" verb needed). */
    private val INSIDE = Regex("\\b(?:pdf|pdfs|document|doc|docx|notes|ebook|e-book|kitab|kitaab|book|chapter|syllabus|textbook)(?:\\s+(?:no\\.?\\s*)?\\d{1,3})?\\s+(?:mein|me|mai|main|ke andar|ke hisaab se|ke hisab se|ke according|ke anusar|in)\\b")
    private val ASKS = Regex("\\b(?:kya|kaun|kaunsa|konsa|kaunsi|konsi|kitne|kitna|kitni|kaise|kahan|kaha|kab|kyun|kyu|kisne|kisko|batao|bata|btao|likha|likhi|likhe|bolta|bolti|kehta|kehti|kahta|kahti|keh raha|bataya|define|definition|explain|meaning|matlab|arth|what|which|who|how|why|when|where|mention)\\b|\\?")
    private val NOT_DOC = Regex("\\b(?:pdf bana|pdf banao|pdf mein badal|pdf convert|pdf export|pdf me save|pdf mein save|notes bana|notes likh)\\b")
    private val WRITE_OR_SEND = Regex("\\b(?:(?:notes|pdf|doc|document) (?:mein|me|mai) (?:likh|likho|add|save|daal|jod)|bhej|share kar|whatsapp|email)\\b")
    fun matches(t: String): Boolean = DOC.containsMatchIn(t) && !NOT_DOC.containsMatchIn(t) &&
        (ACT.containsMatchIn(t) || (INSIDE.containsMatchIn(t) && ASKS.containsMatchIn(t) && !WRITE_OR_SEND.containsMatchIn(t)))
    /** The question inside "meri PDF mein Article 21 kya kehta hai" → "Article 21 kya kehta hai". */
    fun question(t: String): String = t.replace(Regex("(?i)^(?:is|iss|meri|mere|apni|wali|ye|yeh|us|last|pichli)?\\s*(?:pdf|document|doc|notes|kitab|kitaab|book)\\s*(?:se|mein|me|ke andar|par|pe)?\\s*(?:baat kar|baat karo|poocho|pucho|batao|bata)?\\s*"), "").trim()
        .takeIf { it.split(' ').size >= 2 && !Regex("^(?:khol|kholo|padh|padho|chat|baat|se baat|samjha)\\b").containsMatchIn(it) } ?: ""
}
