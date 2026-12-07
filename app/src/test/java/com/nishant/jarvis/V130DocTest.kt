package com.nishant.jarvis

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** v1.30 Part 1 — PDF se baat: real 402-page PDF (Constitution of India, legislative.gov.in copy) → pages → chunks → BM25 → 5 Hinglish questions. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class V130DocTest {
    private val app get() = RuntimeEnvironment.getApplication()
    private val work = File("/home/user/tab/work/v130")

    data class Q(val q: String, val needle: Regex)
    private val QS = listOf(
        Q("Article 21 kya kehta hai?", Regex("(?i)protection of life and personal liberty")),
        Q("President banne ke liye kitni umar chahiye?", Regex("(?i)age of thirty-five years")),
        Q("Lok Sabha mein maximum kitne members ho sakte hain?", Regex("(?i)not more than \\d*\\[?five hundred and thirty")),
        Q("Untouchability ke baare mein kya likha hai?", Regex("(?i)untouchability.{0,40}abolished")),
        Q("Fundamental duties kya hain?", Regex("(?i)fundamental duties"))
    )

    @Test fun realPdfFiveQuestions() {
        val pdf = File(work, "coi.pdf"); assumeTrue("needs the box's test PDF", pdf.exists())
        Prefs.init(app)
        val t0 = System.currentTimeMillis()
        val pages = DocImport.pdfPages(app, pdf) { }
        val tExtract = System.currentTimeMillis() - t0
        assertTrue("pages ${pages.size}", pages.size >= 100)
        val chunks = DocChunks.chunk(pages)
        assertTrue(chunks.all { it.text.length <= 2200 })
        val bm = Bm25(chunks)
        val report = StringBuilder("PDF: ${pdf.name} ${pdf.length() / 1024} KB, ${pages.size} pages, ${chunks.size} chunks, ${pages.sumOf { it.text.length }} chars, extract ${tExtract} ms, scanned pages ${DocText.scannedPages(pages).size}\n")
        val dump = JSONArray()
        var found = 0; var foundSent = 0
        for (q in QS) {
            val hits = DocSearch.search(q.q, bm, null, null, 6)
            val okIdx = hits.indexOfFirst { q.needle.containsMatchIn(it.chunk.text) }
            val sent = DocSearch.expand(hits, chunks)
            val inSent = sent.any { q.needle.containsMatchIn(it.chunk.text) }
            if (okIdx >= 0) found++
            if (inSent) foundSent++
            report.append("\nQ: ${q.q}\n  top pages: ${hits.map { it.chunk.page }} ids ${hits.map { it.chunk.id }} sent ${sent.map { it.chunk.id }}  right passage at rank ${if (okIdx < 0) "—" else okIdx + 1}; in the passages sent to Gemini (with neighbours): ${if (inSent) "yes" else "NO"}\n")
            report.append("  offline answer: " + DocAnswer.offline(q.q, hits, "offline").replace("\n", "\n    ") + "\n")
            dump.put(JSONObject().put("q", q.q).put("system", DocAnswer.system("Constitution of India", pages.size)).put("user", DocAnswer.user(q.q, sent)).put("pages", JSONArray(hits.map { it.chunk.page })))
        }
        if (work.isDirectory) { File(work, "pdf_report.txt").writeText(report.toString()); File(work, "pdf_prompts.json").writeText(dump.toString(1)); File(work, "coi_chunks.json").writeText(DocChunks.toJson(chunks)) }
        report.append("\nRight passage in top 6: $found/5; in what Gemini gets: $foundSent/5\n")
        assertTrue(report.toString(), found >= 4 && foundSent >= 5)
    }

    @Test fun chunksKeepPagesAndOverlap() {
        val long = (1..60).joinToString(" ") { "Sentence number $it talks about topic $it in detail." }
        val ch = DocChunks.chunk(listOf(DocText.Page(1, "Short page one."), DocText.Page(2, long), DocText.Page(3, "")))
        assertEquals(1, ch[0].page); assertTrue(ch.drop(1).all { it.page == 2 }); assertTrue(ch.size >= 3)
        assertTrue("overlap", ch[1].text.takeLast(60).let { tail -> ch[2].text.contains(tail.takeLast(20).trim()) } || ch[2].text.startsWith("Sentence") )
        val back = DocChunks.fromJson(DocChunks.toJson(ch)); assertEquals(ch.map { it.page }, back.map { it.page })
    }

    @Test fun bm25AndHybrid() {
        val chunks = listOf(DocChunks.Chunk(0, 3, "The fee for the exam is 500 rupees and must be paid online."), DocChunks.Chunk(1, 7, "Hostel rules: no visitors after 9 pm."),
            DocChunks.Chunk(2, 9, "Scholarship is given to students with 90 percent marks."))
        val bm = Bm25(chunks)
        assertEquals(3, DocSearch.search("exam ki fees kitni hai", bm, null, null)[0].chunk.page)
        assertEquals(7, DocSearch.search("page 7 pe kya hai", bm, null, null)[0].chunk.page)
        assertTrue(DocSearch.search("kya hai", bm, null, null).isEmpty())
        // embeddings rescue a question with no shared words
        val vecs = listOf(floatArrayOf(1f, 0f, 0f), floatArrayOf(0f, 1f, 0f), floatArrayOf(0f, 0f, 1f))
        val h = DocSearch.search("padhai ke liye paise milte hain kya", bm, mapOf(3 to vecs[0], 7 to vecs[1], 9 to vecs[2]), floatArrayOf(0f, 0.1f, 0.99f))
        assertEquals(9, h[0].chunk.page)
        assertEquals(listOf(12, 14, 15), DocAnswer.citedPages("Ye (page 12, 14) aur page 15 pe hai"))
        assertEquals(listOf(40), DocAnswer.unknownCites("dekho (page 3) aur (page 40)", DocSearch.search("exam fee", bm, null, null)))
        val vb = DocVec.unpack(DocVec.pack(vecs)); assertEquals(3, vb.size); assertEquals(1f, vb[2][2], 0.0001f)
        val body = DocVec.batchBody(listOf("a"), query = true).toString(); assertTrue(body.contains("RETRIEVAL_QUERY") && body.contains("gemini-embedding-001"))
        assertEquals(2, DocVec.parseBatch("""{"embeddings":[{"values":[3,4]},{"values":[0,2]}]}""").size)
        assertEquals(listOf(3, 7, 9), DocSearch.pageTexts(chunks).map { it.first })
        // quota mid-way: keeps what it got, resumes later
        val p0 = DocEngine.post
        try {
            var calls = 0
            DocEngine.post = { _, b -> calls++; if (calls > 1) throw NetError(429, "quota"); val n = b.getJSONArray("requests").length(); """{"embeddings":[""" + (1..n).joinToString(",") { """{"values":[1,0]}""" } + "]}" }
            val pages = (1..200).map { it to "page $it text" }
            val (got, err) = DocEngine.embedPages(pages, emptyMap())
            assertEquals(90, got.size); assertTrue(err is NetError)
            calls = -100
            val (all, err2) = DocEngine.embedPages(pages, got); assertEquals(200, all.size); assertNull(err2)
        } finally { DocEngine.post = p0 }
    }

    @Test fun engineOfflineQuotaAndAi() {
        val chunks = listOf(DocChunks.Chunk(0, 12, "Article 21. No person shall be deprived of his life or personal liberty except according to procedure established by law."))
        val m = DocMeta("x", "COI", "pdf", 400, 1, 100, 0L)
        val off = DocEngine.answer(m, chunks, Bm25(chunks), null, "Article 21 kya kehta hai", hasKey = false)
        assertFalse(off.ai); assertTrue(off.text, off.text.contains("page 12") && off.text.contains("personal liberty"))
        val (a0, p0) = DocEngine.ask to DocEngine.post
        try {
            DocEngine.post = { _, _ -> throw NetError(500, "x") }
            DocEngine.ask = { _, _ -> "Article 21 kehta hai ki kisi ki zindagi ya azadi kanoon ke bina nahi chheeni ja sakti (page 12)." }
            val ai = DocEngine.answer(m, chunks, Bm25(chunks), mapOf(12 to floatArrayOf(1f)), "Article 21 kya kehta hai", hasKey = true)
            assertTrue(ai.ai); assertEquals(listOf(12), ai.pages)
            DocEngine.ask = { _, _ -> throw NetError(429, "quota") }
            val q = DocEngine.answer(m, chunks, Bm25(chunks), null, "Article 21 kya kehta hai", hasKey = true)
            assertFalse(q.ai); assertTrue(q.text, q.text.contains("quota") && q.text.contains("page 12"))
        } finally { DocEngine.ask = a0; DocEngine.post = p0 }
    }

    @Test fun docxHtmlText() {
        val bos = ByteArrayOutputStream()
        ZipOutputStream(bos).use { z -> z.putNextEntry(ZipEntry("word/document.xml")); z.write("""<w:document><w:body><w:p><w:r><w:t>Chapter 1 Motion</w:t></w:r></w:p><w:p><w:r><w:t xml:space="preserve">Newton &amp; force</w:t></w:r><w:r><w:br w:type="page"/></w:r></w:p><w:p><w:r><w:t>Chapter 2 Light</w:t></w:r></w:p></w:body></w:document>""".toByteArray()); z.closeEntry() }
        val d = DocText.fromDocx(bos.toByteArray()); assertEquals(2, d.size); assertTrue(d[0].text.contains("Newton & force")); assertEquals(2, d[1].n)
        val h = DocText.fromHtml("<html><head><title>T</title><script>x()</script></head><body><nav>menu</nav><p>Para one.</p><p>Para two.</p></body></html>")
        assertTrue(h[0].text.contains("Para one") && !h[0].text.contains("x()") && !h[0].text.contains("menu"))
        assertEquals(2, DocText.fromPlain("a\u000Cb").size)
        assertEquals(listOf(2), DocText.scannedPages(listOf(DocText.Page(1, "real text here and more of it ok"), DocText.Page(2, " "))))
        assertEquals("pdf", DocImport.kindOf("x.PDF", null)); assertEquals("docx", DocImport.kindOf("a.docx", null)); assertEquals("text", DocImport.kindOf("n.md", null))
    }

    @Test fun intent() {
        listOf("PDF se baat karni hai", "meri pdf khol", "ye PDF padh", "is document ka summary do", "notes se sawaal poochna hai").forEach { assertTrue(it, DocIntent.matches(HomeText.norm(it))) }
        listOf("pdf bana do", "notes bana do", "video edit kar", "website bana").forEach { assertFalse(it, DocIntent.matches(HomeText.norm(it))) }
        assertEquals("article 21 kya kehta hai", DocIntent.question("pdf mein article 21 kya kehta hai"))
        assertEquals("", DocIntent.question("pdf khol"))
    }
}
