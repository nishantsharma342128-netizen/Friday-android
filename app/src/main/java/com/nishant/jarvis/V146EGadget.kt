package com.nishant.jarvis

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import java.io.File
import java.io.FileOutputStream
import java.net.URLEncoder
import java.util.Locale

// =============================================================================== v1.46 EDITH Gadget/Robot Designer: shopping links + PDF build sheet
/**
 * "is gadget ke parts kahan milenge" → every part of the current design (EDITH Robot/Gadget Designer, v1.26/v1.29) with Robu.in,
 * Amazon.in and Flipkart SEARCH links (no affiliate, no scraping — the shop's own search page) + the price estimate already in the design.
 * "build sheet PDF bana" → android.graphics.pdf.PdfDocument (no new dependency): title + board + total, parts table (qty, ₹ estimate),
 * wiring, build steps, safety, full code — saved to Download/JARVIS and opened; "PDF share karo" opens the share sheet (CONFIRM).
 */
object GadgetShop {
    data class Link(val shop: String, val url: String)
    fun query(p: DPart): String = p.buy.ifBlank { p.name.substringBefore(" (").substringBefore(" —").substringBefore(" + ") }.trim()
    fun links(p: DPart): List<Link> {
        val q = URLEncoder.encode(query(p), "UTF-8")
        return listOf(Link("Robu.in", "https://robu.in/?s=$q&post_type=product"), Link("Amazon.in", "https://www.amazon.in/s?k=$q"), Link("Flipkart", "https://www.flipkart.com/search?q=$q"))
    }
    /** Parts that are bought (3D-printed parts get a "print the STL" line instead of shops, kit-included parts are skipped). */
    fun buyable(d: Design): List<DPart> = d.parts.filter { it.inrMax > 0 }
    fun text(d: Design): String = buildString {
        append("🛒 ${d.title} — parts kahan milenge (${d.board})\n")
        buyable(d).forEachIndexed { i, p ->
            append("\n${i + 1}. ${p.name}${if (p.qty > 1) " ×${p.qty}" else ""} — ${DesignText.rupees(p.inrMin * p.qty)}–${DesignText.rupees(p.inrMax * p.qty)}\n")
            if (p.printable) append("   🖨️ 3D print kar sakte ho (\"STL bana\" bolo) — ya kit:\n")
            links(p).forEach { append("   ${it.shop}: ${it.url}\n") }
        }
        append("\nKul (estimate): ${DesignText.rupees(d.totalMin)}–${DesignText.rupees(d.totalMax)}. Daam dukaan ke hisaab se badlenge.")
    }
    fun spoken(d: Design): String {
        val top = buyable(d).maxByOrNull { it.inrMax * it.qty }
        return "${buyable(d).size} parts, lagbhag ${d.totalMin} se ${d.totalMax} rupaye. Sabse mehenga ${top?.name?.substringBefore(" (")?.take(40) ?: "board"}. Robu, Amazon aur Flipkart ke links screen pe hain, copy bhi kar diye."
    }
}

/** PDF build sheet. Drawing is one function over a Canvas per page, so the same pages render to a PDF and to a bitmap (screenshot test). */
object BuildSheet {
    const val W = 595; const val H = 842; const val M = 40      // A4 in points
    data class Block(val kind: String, val text: String, val cells: List<String> = emptyList())   // h1 | h2 | p | mono | row | head

    fun blocks(d: Design): List<Block> {
        val b = ArrayList<Block>()
        b += Block("h1", "${d.title}")
        b += Block("p", "Friday Build Sheet · ${d.board} · ${d.parts.size} parts · ${DesignText.rupees(d.totalMin)}–${DesignText.rupees(d.totalMax)} (approx)")
        b += Block("h2", "1. Parts list")
        b += Block("head", "", listOf("#", "Part", "Qty", "Price (₹, approx)", "Kaam"))
        d.parts.forEachIndexed { i, p -> b += Block("row", "", listOf("${i + 1}", p.name, "${p.qty}", if (p.inrMax == 0) "kit mein" else "${p.inrMin * p.qty}–${p.inrMax * p.qty}", p.role)) }
        b += Block("p", "Kul (estimate): ${DesignText.rupees(d.totalMin)}–${DesignText.rupees(d.totalMax)}. Kharidne ke links: Robu.in / Amazon.in / Flipkart pe part ka naam search karo (Friday: \"parts kahan milenge\").")
        b += Block("h2", "2. Wiring")
        DesignText.wiringList(d).lines().filter { it.isNotBlank() }.forEach { b += Block("p", it) }
        b += Block("h2", "3. Build steps")
        d.guide.forEachIndexed { i, s -> b += Block("p", "${i + 1}. $s") }
        if (d.safety.isNotEmpty()) { b += Block("h2", "⚠ Safety"); d.safety.forEach { b += Block("p", "• $it") } }
        if (d.libs.isNotEmpty()) { b += Block("h2", "Libraries"); d.libs.forEach { b += Block("p", "• $it") } }
        b += Block("h2", "4. Code (${if (d.board == "UNO") "Arduino Uno" else "ESP32"})")
        d.code.lines().forEach { b += Block("mono", it) }
        if (d.notes.isNotEmpty()) { b += Block("h2", "Notes"); d.notes.forEach { b += Block("p", "ℹ $it") } }
        return b
    }

    private fun paint(size: Float, bold: Boolean = false, mono: Boolean = false, color: Int = Color.rgb(20, 24, 36)) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = size; this.color = color; typeface = when { mono -> Typeface.MONOSPACE; bold -> Typeface.DEFAULT_BOLD; else -> Typeface.DEFAULT } }

    fun wrap(text: String, p: Paint, width: Float): List<String> {
        if (text.isEmpty()) return listOf("")
        val out = ArrayList<String>(); var line = StringBuilder()
        for (word in text.split(' ')) {
            val cand = if (line.isEmpty()) word else "$line $word"
            if (p.measureText(cand) <= width) { line = StringBuilder(cand); continue }
            if (line.isNotEmpty()) out += line.toString()
            var w = word
            while (p.measureText(w) > width && w.length > 1) { var n = w.length; while (n > 1 && p.measureText(w, 0, n) > width) n--; out += w.substring(0, n); w = w.substring(n) }
            line = StringBuilder(w)
        }
        if (line.isNotEmpty()) out += line.toString()
        return out
    }

    private val COLS = floatArrayOf(0.06f, 0.44f, 0.08f, 0.17f, 0.25f)

    /** Lays out [blocks] into pages; [page] is called for each new page and returns the Canvas to draw on. Returns the page count. */
    fun draw(blocks: List<Block>, title: String, page: (Int) -> Canvas): Int {
        val h1 = paint(20f, bold = true, color = Color.rgb(13, 110, 253)); val h2 = paint(13.5f, bold = true, color = Color.rgb(13, 80, 160))
        val body = paint(9.5f); val mono = paint(7.6f, mono = true, color = Color.rgb(30, 30, 30)); val headP = paint(9f, bold = true, color = Color.WHITE)
        val foot = paint(7.5f, color = Color.GRAY); val line = Paint().apply { color = Color.rgb(220, 226, 236); strokeWidth = 0.6f }
        val fill = Paint().apply { color = Color.rgb(13, 80, 160) }; val zebra = Paint().apply { color = Color.rgb(244, 247, 252) }
        val width = (W - 2 * M).toFloat()
        var n = 0; var c: Canvas = page(n); var y = M.toFloat()
        fun newPage() { n++; c = page(n); y = M.toFloat() }
        fun footer() = c.drawText("Friday · Friday — $title · page ${n + 1}", M.toFloat(), (H - 18).toFloat(), foot)
        fun need(h: Float) { if (y + h > H - M) { footer(); newPage() } }
        var rowI = 0
        for (b in blocks) when (b.kind) {
            "h1" -> { val ls = wrap(b.text, h1, width); need(ls.size * 24f + 6); ls.forEach { y += 22f; c.drawText(it, M.toFloat(), y, h1) }; y += 8f }
            "h2" -> { need(30f); y += 14f; c.drawText(b.text, M.toFloat(), y + 10f, h2); y += 16f; c.drawLine(M.toFloat(), y, (W - M).toFloat(), y, line); y += 4f }
            "p" -> { val ls = wrap(b.text, body, width); for (l in ls) { need(13f); y += 12.5f; c.drawText(l, M.toFloat(), y, body) }; y += 2f }
            "mono" -> { val ls = wrap(b.text.replace("\t", "    "), mono, width); for (l in ls) { need(10f); y += 9.4f; c.drawText(l, M.toFloat(), y, mono) } }
            "head", "row" -> {
                val p = if (b.kind == "head") headP else body
                val cells = b.cells.mapIndexed { i, s -> wrap(s, p, COLS[i] * width - 6f) }
                val h = cells.maxOf { it.size } * 11.5f + 6f
                need(h)
                if (b.kind == "head") { c.drawRect(M.toFloat(), y, (W - M).toFloat(), y + h, fill); rowI = 0 } else if (rowI++ % 2 == 1) c.drawRect(M.toFloat(), y, (W - M).toFloat(), y + h, zebra)
                var x = M.toFloat()
                cells.forEachIndexed { i, ls -> ls.forEachIndexed { k, s -> c.drawText(s, x + 3f, y + 11.5f * (k + 1), p) }; x += COLS[i] * width }
                y += h
            }
        }
        footer()
        return n + 1
    }

    fun slug(d: Design) = Forge.folderName(d.title).take(24) + "_" + d.board.lowercase(Locale.ROOT)

    /** Writes the PDF (app storage that the share/open provider serves). Returns the file and page count. */
    fun write(ctx: Context, d: Design): Pair<File, Int> = writeBlocks(ctx, blocks(d), d.title, slug(d) + "_build_sheet.pdf")

    /** Vector PDF through android.graphics.pdf.PdfDocument; where that is unavailable (JVM tests) the same pages are rasterised into a minimal PDF. */
    fun writeBlocks(ctx: Context, blocks: List<Block>, title: String, fileName: String): Pair<File, Int> {
        val dir = File(ctx.filesDir, "autoedit/edith").apply { mkdirs() }
        val f = File(dir, fileName.replace(Regex("[^A-Za-z0-9._-]"), "_"))
        val n = try { vector(blocks, title, f) } catch (_: Throwable) { raster(blocks, title, f) }
        return f to n
    }
    private fun vector(blocks: List<Block>, title: String, f: File): Int {
        val doc = PdfDocument()
        try {
            var cur: PdfDocument.Page? = null
            val pages = draw(blocks, title) { i -> cur?.let { doc.finishPage(it) }; val pg = doc.startPage(PdfDocument.PageInfo.Builder(W, H, i + 1).create()); cur = pg; pg.canvas.drawColor(Color.WHITE); pg.canvas }
            cur?.let { doc.finishPage(it) }
            FileOutputStream(f).use { doc.writeTo(it) }
            return pages
        } finally { try { doc.close() } catch (_: Throwable) {} }
    }
    private fun raster(blocks: List<Block>, title: String, f: File): Int {
        val bmps = ArrayList<android.graphics.Bitmap>()
        draw(blocks, title) { _ -> android.graphics.Bitmap.createBitmap(W * 2, H * 2, android.graphics.Bitmap.Config.ARGB_8888).also { bmps += it }.let { Canvas(it).apply { drawColor(Color.WHITE); scale(2f, 2f) } } }
        val jpgs = bmps.map { b -> java.io.ByteArrayOutputStream().also { b.compress(android.graphics.Bitmap.CompressFormat.JPEG, 88, it) }.toByteArray() to (b.width to b.height) }
        f.writeBytes(MiniPdf.images(jpgs, W, H))
        return bmps.size
    }
}

/** Smallest valid PDF: one full-page JPEG per page (DCTDecode). */
object MiniPdf {
    fun images(pages: List<Pair<ByteArray, Pair<Int, Int>>>, w: Int, h: Int): ByteArray {
        val out = java.io.ByteArrayOutputStream(); val offs = ArrayList<Int>()
        fun s(x: String) = out.write(x.toByteArray(Charsets.ISO_8859_1))
        fun obj(body: () -> Unit) { offs += out.size(); s("${offs.size} 0 obj\n"); body(); s("\nendobj\n") }
        s("%PDF-1.4\n%\u00e2\u00e3\u00cf\u00d3\n")
        val n = pages.size
        obj { s("<< /Type /Catalog /Pages 2 0 R >>") }
        obj { s("<< /Type /Pages /Count $n /Kids [" + (0 until n).joinToString(" ") { "${3 + it * 3} 0 R" } + "] >>") }
        pages.forEachIndexed { i, (jpg, wh) ->
            val pg = 3 + i * 3
            obj { s("<< /Type /Page /Parent 2 0 R /MediaBox [0 0 $w $h] /Resources << /XObject << /Im$i ${pg + 2} 0 R >> >> /Contents ${pg + 1} 0 R >>") }
            val cs = "q $w 0 0 $h 0 0 cm /Im$i Do Q"
            obj { s("<< /Length ${cs.length} >>\nstream\n$cs\nendstream") }
            obj { s("<< /Type /XObject /Subtype /Image /Width ${wh.first} /Height ${wh.second} /ColorSpace /DeviceRGB /BitsPerComponent 8 /Filter /DCTDecode /Length ${jpg.size} >>\nstream\n"); out.write(jpg); s("\nendstream") }
        }
        val xref = out.size()
        s("xref\n0 ${offs.size + 1}\n0000000000 65535 f \n"); offs.forEach { s(String.format(Locale.ROOT, "%010d 00000 n \n", it)) }
        s("trailer\n<< /Size ${offs.size + 1} /Root 1 0 R >>\nstartxref\n$xref\n%%EOF\n")
        return out.toByteArray()
    }
}

object EdithGadget {
    /** The design the voice means: an explicitly named ready template, else the current design on the Designer. */
    fun design(ctx: Context, idea: String?): Design? {
        val tpl = idea?.takeIf { it.isNotBlank() }?.let { try { DesignAi.templateFor(it) } catch (_: Throwable) { null } }
        if (tpl != null) return DesignTemplates.build(tpl)
        return DesignStore.current(ctx)
    }
    private fun copy(ctx: Context, s: String) = try { android.os.Handler(android.os.Looper.getMainLooper()).post { try { (ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("Friday parts", s)) } catch (_: Throwable) {} } } catch (_: Throwable) {}
    private const val NONE = "🤖 Abhi koi gadget design nahi hai. Pehle bolo jaise \"smart dustbin design karo\" ya \"line follower robot banao\", phir \"iske parts kahan milenge\"."

    fun shop(ctx: Context, idea: String?): HfResults.R {
        val d = design(ctx, idea) ?: return HandsFree.show("design_buy", NONE, "Pehle koi gadget design karo.")
        val t = GadgetShop.text(d)
        copy(ctx, t)
        return HandsFree.show("design_buy", t, GadgetShop.spoken(d), mapOf("title" to d.title, "text" to t, "url" to (GadgetShop.buyable(d).firstOrNull()?.let { GadgetShop.links(it)[0].url } ?: "")))
    }

    fun pdf(ctx: Context, idea: String?, share: Boolean): HfResults.R {
        val d = design(ctx, idea) ?: return HandsFree.show(if (share) "design_pdf_share" else "design_pdf", NONE, "Pehle koi gadget design karo.")
        val (f, pages) = BuildSheet.write(ctx, d)
        val saved = try { PublicFiles.saveDownload(ctx, f, f.name, "application/pdf") } catch (_: Throwable) { false }
        if (share) try { PowerPack.shareFile(ctx, f) } catch (_: Throwable) {} else try { PowerPack.openFile(ctx, f) } catch (_: Throwable) {}
        val where = if (saved) "Download/Friday/${f.name}" else f.name
        return HandsFree.show(if (share) "design_pdf_share" else "design_pdf", "📄 ${d.title} — build sheet PDF ($pages page): parts table + daam, wiring, steps, code.\n💾 $where" + if (share) "\n📤 Share sheet khula — app chuno." else "\n📤 Bhejna ho to bolo \"build sheet share karo\".",
            if (share) "Build sheet PDF ready, share sheet khol diya." else "Build sheet PDF ban gayi, $pages page. Download Friday folder mein hai.", mapOf("title" to d.title, "file" to f.absolutePath, "pages" to pages.toString()))
    }
}
