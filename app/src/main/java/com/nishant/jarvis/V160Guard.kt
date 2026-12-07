package com.nishant.jarvis

import java.util.Calendar

/*
 * v1.60 EDITH guard additions (owed from the v1.59 sample site): layout grid, invented offers/prices, stale © year.
 * Pure Kotlin, called from SlopLint.check / SlopLint.fix; JVM-tested in V160GuardTest.
 */

/** A tiny HTML element tree — enough to count a grid's direct children. Scripts/styles/comments are skipped. */
object MiniDom {
    class El(val tag: String, val classes: Set<String>, val id: String, val parent: El?) {
        val children = ArrayList<El>()
        var attrs: String = ""
    }
    private val VOID = setOf("area", "base", "br", "col", "embed", "hr", "img", "input", "link", "meta", "source", "track", "wbr")
    private val SKIP = setOf("script", "style", "template", "noscript")

    fun parse(html: String): El {
        val root = El("#root", emptySet(), "", null)
        val clean = html.replace(Regex("(?s)<!--.*?-->"), "").replace(Regex("(?is)<(script|style|template|noscript)\\b[^>]*>.*?</\\1>"), "")
        var cur = root
        for (m in Regex("<(/?)([a-zA-Z][a-zA-Z0-9-]*)((?:[^>\"']|\"[^\"]*\"|'[^']*')*)>").findAll(clean)) {
            val close = m.groupValues[1] == "/"; val tag = m.groupValues[2].lowercase(); val attrs = m.groupValues[3]
            if (tag in SKIP) continue
            if (close) {
                var e: El? = cur
                while (e != null && e.tag != tag) e = e.parent
                if (e?.parent != null) cur = e.parent!!
                continue
            }
            val cls = Regex("(?i)\\bclass\\s*=\\s*[\"']([^\"']*)[\"']").find(attrs)?.groupValues?.get(1)?.split(Regex("\\s+"))?.filter { it.isNotBlank() }?.toSet() ?: emptySet()
            val id = Regex("(?i)\\bid\\s*=\\s*[\"']([^\"']*)[\"']").find(attrs)?.groupValues?.get(1).orEmpty()
            val el = El(tag, cls, id, cur).also { it.attrs = attrs }
            cur.children.add(el)
            if (tag !in VOID && !attrs.trimEnd().endsWith("/")) cur = el
        }
        return root
    }
    fun walk(e: El, f: (El) -> Unit) { f(e); e.children.forEach { walk(it, f) } }

    /** Matches the last compound of a simple selector (".a", "#b", "main", "section.a.b"). Anything fancier → no match. */
    fun matches(e: El, compound: String): Boolean {
        val m = Regex("^([a-zA-Z][a-zA-Z0-9-]*)?((?:[.#][a-zA-Z0-9_-]+)*)$").find(compound) ?: return false
        if (m.groupValues[1].isNotEmpty() && m.groupValues[1].lowercase() != e.tag) return false
        for (p in Regex("[.#][a-zA-Z0-9_-]+").findAll(m.groupValues[2]).map { it.value }) {
            if (p[0] == '.' && p.substring(1) !in e.classes) return false
            if (p[0] == '#' && p.substring(1) != e.id) return false
        }
        return m.groupValues[1].isNotEmpty() || m.groupValues[2].isNotEmpty()
    }
    fun lastCompound(sel: String): String = sel.trim().split(Regex("\\s*[>+~]\\s*|\\s+")).lastOrNull { it.isNotBlank() }.orEmpty().replace(Regex("::?[a-z-]+(\\([^)]*\\))?$"), "")
}

/** CSS rules with their @media context (one level of nesting is all generated sites use). */
object MiniCss {
    data class Rule(val media: String, val selectors: List<String>, val body: String)
    fun rules(css: String): List<Rule> {
        val out = ArrayList<Rule>()
        val c = css.replace(Regex("(?s)/\\*.*?\\*/"), "")
        var i = 0; val stack = ArrayList<String>(); val sb = StringBuilder()
        while (i < c.length) {
            val ch = c[i]
            when (ch) {
                '{' -> {
                    val prelude = sb.toString().trim(); sb.setLength(0)
                    if (prelude.startsWith("@")) { stack.add(prelude) }
                    else {
                        val end = c.indexOf('}', i + 1).let { if (it < 0) c.length else it }
                        val media = stack.lastOrNull { it.startsWith("@media") }.orEmpty()
                        if (stack.none { it.startsWith("@keyframes") || it.startsWith("@font-face") })
                            out.add(Rule(media, prelude.split(',').map { it.trim() }.filter { it.isNotEmpty() }, c.substring(i + 1, end)))
                        i = end
                    }
                }
                '}' -> { if (stack.isNotEmpty()) stack.removeAt(stack.size - 1); sb.setLength(0) }
                ';' -> if (stack.isEmpty() || sb.trim().startsWith("@")) sb.setLength(0) else sb.append(ch)
                else -> sb.append(ch)
            }
            i++
        }
        return out
    }
    fun prop(body: String, name: String): String? = Regex("(?i)(?:^|;)\\s*" + Regex.escape(name) + "\\s*:\\s*([^;]+)").findAll(body).lastOrNull()?.groupValues?.get(1)?.replace("!important", "")?.trim()

    /** (count, equal) of grid-template-columns; count null when it is auto-fit/auto-fill or unknown. */
    fun tracks(v: String): Pair<Int?, Boolean> {
        val t = v.trim()
        if (Regex("(?i)auto-(?:fit|fill)").containsMatchIn(t)) return null to true
        Regex("(?i)^repeat\\(\\s*(\\d+)\\s*,(.*)\\)$").find(t)?.let { return it.groupValues[1].toInt() to true }
        val toks = ArrayList<String>(); var depth = 0; val sb = StringBuilder()
        for (ch in t) { if (ch == '(') depth++; if (ch == ')') depth--; if (ch.isWhitespace() && depth == 0) { if (sb.isNotEmpty()) toks.add(sb.toString()); sb.setLength(0) } else sb.append(ch) }
        if (sb.isNotEmpty()) toks.add(sb.toString())
        val real = toks.filter { !it.startsWith("[") }
        if (real.isEmpty()) return null to true
        val norm = real.map { it.lowercase().replace("minmax(0,1fr)", "1fr").replace(" ", "") }
        return real.size to (norm.toSet().size == 1)
    }
}

object LayoutLint {
    data class Finding(val kind: String, val selector: String, val media: String, val cols: Int, val count: Int, val child: String = "")
    private const val MARK = "/* edith: grid */"

    private fun countable(e: MiniDom.El) = e.children.filter { it.tag !in setOf("br", "hr", "script", "style", "template") }

    /** Problems in the CSS-grid layout: orphan last card, empty columns, unequal columns, per-card max-width/auto margins in a grid. */
    fun findings(files: Map<String, String>): List<Finding> {
        val htmls = files.filterKeys { GuardText.isHtml(it) }.values.toList()
        if (htmls.isEmpty()) return emptyList()
        val doms = htmls.map { MiniDom.parse(it) }
        val rules = MiniCss.rules(GuardText.allCss(files))
        val out = ArrayList<Finding>()
        // effective grid-template-columns per (selector, media): last rule wins
        val eff = LinkedHashMap<Pair<String, String>, String>()
        for (r in rules) { val v = MiniCss.prop(r.body, "grid-template-columns") ?: continue; for (s in r.selectors) eff[s to r.media] = v }
        for ((key, v) in eff) {
            val (sel, media) = key
            if (sel.contains(':')) continue
            val (n, equal) = MiniCss.tracks(v)
            if (n == null || n < 2) continue
            val comp = MiniDom.lastCompound(sel)
            val els = ArrayList<MiniDom.El>(); doms.forEach { d -> MiniDom.walk(d) { if (MiniDom.matches(it, comp)) els.add(it) } }
            for (e in els) {
                val kids = countable(e); val c = kids.size
                if (c == 0) continue
                if (!equal) out.add(Finding("uneven_cols", sel, media, n, c))
                if (c in 1 until n) out.add(Finding("empty_cols", sel, media, n, c))
                else if (c > 1 && c % n == 1 && !orphanHandled(rules, sel, media, n)) out.add(Finding("orphan", sel, media, n, c))
                // children narrowed inside the grid (max-width + auto margin) → uneven widths/offsets
                for (k in kids) for (cls in k.classes) {
                    val narrowed = rules.filter { r -> r.selectors.any { MiniDom.lastCompound(it) == ".$cls" && !it.contains(':') } }.any { r ->
                        val mw = MiniCss.prop(r.body, "max-width"); val ml = MiniCss.prop(r.body, "margin-left") ?: MiniCss.prop(r.body, "margin-inline") ?: MiniCss.prop(r.body, "margin-right") ?: MiniCss.prop(r.body, "margin")
                        mw != null && !mw.matches(Regex("(?i)none|100%|initial|unset")) && (ml?.contains("auto") == true)
                    }
                    val undone = rules.any { r -> r.selectors.any { it.replace(" ", "") == "$sel>.$cls".replace(" ", "") } && MiniCss.prop(r.body, "max-width") == "none" }
                    if (narrowed && !undone && out.none { it.kind == "uneven_cells" && it.child == ".$cls" }) out.add(Finding("uneven_cells", sel, media, n, c, ".$cls"))
                }
                break
            }
        }
        // Tailwind grids: grid-cols-N classes on an element, counted against its children
        doms.forEach { d -> MiniDom.walk(d) { e ->
            val multi = e.classes.mapNotNull { Regex("^((?:[a-z0-9]+:)*)grid-cols-(\\d+)$").find(it)?.let { m -> m.groupValues[1] to m.groupValues[2].toInt() } }.filter { it.second >= 2 }
            if (multi.size != 1) return@walk
            val (pre, n) = multi[0]; val kids = countable(e); val c = kids.size
            val last = kids.lastOrNull() ?: return@walk
            if (c > 1 && c % n == 1 && last.classes.none { it.startsWith("${pre}col-span-") }) out.add(Finding("orphan_tw", e.classes.joinToString(" "), pre, n, c))
        } }
        return out
    }

    private fun orphanHandled(rules: List<MiniCss.Rule>, sel: String, media: String, n: Int) = rules.any { r ->
        r.media == media && r.selectors.any { it.replace(" ", "").startsWith(sel.replace(" ", "") + ">:last-child") } && (MiniCss.prop(r.body, "grid-column")?.replace(" ", "") == "1/-1")
    }

    /** Deterministic repair: appended CSS (same @media) or a col-span class on the Tailwind orphan. */
    fun fix(files: Map<String, String>): Pair<Map<String, String>, Boolean> {
        val fs = findings(files)
        if (fs.isEmpty()) return files to false
        val out = LinkedHashMap(files)
        val css = StringBuilder()
        fun wrap(media: String, body: String) { css.append(if (media.isBlank()) body else "$media { $body }").append('\n') }
        for (f in fs) when (f.kind) {
            "orphan" -> wrap(f.media, "${f.selector} > :last-child:nth-child(${f.cols}n+1) { grid-column: 1 / -1; }")
            "uneven_cols" -> wrap(f.media, "${f.selector} { grid-template-columns: repeat(${f.cols}, minmax(0, 1fr)) !important; }")
            "empty_cols" -> wrap(f.media, "${f.selector} { grid-template-columns: repeat(${f.count}, minmax(0, 1fr)) !important; }")
            "uneven_cells" -> css.append("${f.selector} > ${f.child} { max-width: none; margin-left: 0; margin-right: 0; justify-self: stretch; }\n")
        }
        // Tailwind orphan: give the last child the matching col-span
        for (f in fs.filter { it.kind == "orphan_tw" }) for ((p, t) in out.entries.toList()) {
            if (!GuardText.isHtml(p)) continue
            out[p] = spanLastTw(t, f.selector, f.media, f.cols)
        }
        if (css.isNotEmpty()) SlopLint.appendCss(out, "\n$MARK\n$css")
        return out to true
    }

    /** Adds "<pre>col-span-N" to the last element child of the first element whose class attr equals [classAttr]. */
    private fun spanLastTw(html: String, classAttr: String, pre: String, n: Int): String {
        val want = classAttr.split(' ').toSet()
        val open = Regex("<([a-zA-Z][a-zA-Z0-9-]*)\\b[^>]*\\bclass\\s*=\\s*[\"']([^\"']*)[\"'][^>]*>").findAll(html).firstOrNull { it.groupValues[2].split(Regex("\\s+")).filter { s -> s.isNotBlank() }.toSet() == want } ?: return html
        // walk forward to find the direct children of that element
        var depth = 0; var lastChildStart = -1; var i = open.range.last + 1
        val tagRe = Regex("<(/?)([a-zA-Z][a-zA-Z0-9-]*)((?:[^>\"']|\"[^\"]*\"|'[^']*')*)>")
        val void = setOf("area", "base", "br", "col", "embed", "hr", "img", "input", "link", "meta", "source", "track", "wbr")
        while (true) {
            val m = tagRe.find(html, i) ?: break
            val close = m.groupValues[1] == "/"; val tag = m.groupValues[2].lowercase()
            if (close) { if (depth == 0) break; depth-- }
            else { if (depth == 0) lastChildStart = m.range.first; if (tag !in void && !m.groupValues[3].trimEnd().endsWith("/")) depth++ }
            i = m.range.last + 1
        }
        if (lastChildStart < 0) return html
        val tagEnd = html.indexOf('>', lastChildStart)
        val head = html.substring(lastChildStart, tagEnd)
        val cls = Regex("\\bclass\\s*=\\s*([\"'])([^\"']*)\\1").find(head)
        val newHead = if (cls != null) head.replaceRange(cls.range, "class=${cls.groupValues[1]}${cls.groupValues[2]} ${pre}col-span-$n${cls.groupValues[1]}")
            else head.replaceFirst(Regex("^<([a-zA-Z][a-zA-Z0-9-]*)"), "<$1 class=\"${pre}col-span-$n\"")
        return html.substring(0, lastChildStart) + newHead + html.substring(tagEnd)
    }
}

object FactLint {
    private val MONEY = Regex("(?i)(?:₹|\\brs\\.?|\\binr|\\$|\\busd|€|£)\\s?\\d[\\d,]*(?:\\.\\d+)?(?:\\s?/-)?|\\b\\d[\\d,]*(?:\\.\\d+)?\\s?(?:/-|rupees?|rupaye|dollars?|\\binr\\b|\\busd\\b)")
    private val OFFER = Regex("(?i)\\b\\d{1,2}\\s?%\\s?(?:off|discount|chhoot)\\b|\\bfree\\s+(?:first\\s+)?(?:trial|week|month|demo|class|lesson)s?\\b|\\b(?:first|1st)\\s+(?:week|month|class|lesson)\\s+free\\b|\\bmoney[- ]back\\b|\\blimited[- ]time\\b|\\bearly[- ]bird\\b|\\bpehli\\s+\\w+\\s+free\\b")
    fun currentYear(): Int = Calendar.getInstance().get(Calendar.YEAR)

    private fun nums(s: String) = Regex("\\d[\\d,]*(?:\\.\\d+)?").findAll(s).map { it.value.replace(",", "").trimEnd('.') }.toSet()

    /** Prices/offers in the page's visible text that the request never mentioned. */
    fun invented(html: String, request: String): List<String> {
        val vis = GuardText.visible(html).replace(Regex("<[^>]+>"), " ").replace("&#8377;", "₹").replace("&nbsp;", " ")
        val rq = request.lowercase(); val rn = nums(request)
        val out = ArrayList<String>()
        for (m in MONEY.findAll(vis)) if (nums(m.value).none { it in rn }) out.add(m.value.trim())
        for (m in OFFER.findAll(vis)) {
            val v = m.value.lowercase()
            val given = rq.contains(v) || (v.contains("free") && rq.contains("free")) || (v.contains("%") && nums(v).all { it in rn }) ||
                (v.contains("limited") && rq.contains("limited")) || (v.contains("early") && rq.contains("early")) || (v.contains("money") && rq.contains("money"))
            if (!given) out.add(m.value.trim())
        }
        return out.distinct()
    }

    /** Drops whole sentences (inside one text run) that carry an invented price/offer. Elements left empty stay (harmless). */
    fun stripInvented(html: String, request: String): String {
        val bad = invented(html, request); if (bad.isEmpty()) return html
        val keep = Regex("(?is)(<(script|style)[^>]*>.*?</\\2>)")
        val parts = keep.split(html); val kept = keep.findAll(html).map { it.value }.toList()
        val sb = StringBuilder()
        for ((i, part) in parts.withIndex()) {
            sb.append(Regex(">([^<]+)<").replace(part) { m ->
                val text = m.groupValues[1]
                if (bad.none { text.contains(it) }) m.value else {
                    val lead = text.takeWhile { it.isWhitespace() }; val trail = text.takeLastWhile { it.isWhitespace() }
                    val sentences = text.trim().split(Regex("(?<=[.!?।])\\s+"))
                    val left = sentences.filter { s -> bad.none { s.contains(it) } }.joinToString(" ")
                    ">" + lead + left + trail + "<"
                }
            })
            if (i < kept.size) sb.append(kept[i])
        }
        return sb.toString()
    }

    private val COPY = Regex("(?i)(©|&copy;|&#169;|\\(c\\)|copyright)(\\s*)((?:19|20)\\d{2})(\\s*[-–—]\\s*((?:19|20)\\d{2}))?")
    /** A hard-coded © year that isn't this year (a range's end year counts). */
    fun staleYear(html: String, year: Int = currentYear()): Boolean = COPY.findAll(GuardText.visible(html)).any { m ->
        val end = m.groups[5]?.value ?: m.groupValues[3]; end.toInt() != year
    }
    fun fixYear(html: String, year: Int = currentYear()): String {
        val keep = Regex("(?is)(<(script|style)[^>]*>.*?</\\2>)")
        val parts = keep.split(html); val kept = keep.findAll(html).map { it.value }.toList()
        val sb = StringBuilder()
        for ((i, part) in parts.withIndex()) {
            sb.append(COPY.replace(part) { m ->
                val start = m.groupValues[3].toInt()
                if (m.groups[5] != null) { if (start >= year) "${m.groupValues[1]}${m.groupValues[2]}$year" else "${m.groupValues[1]}${m.groupValues[2]}$start–$year" }
                else "${m.groupValues[1]}${m.groupValues[2]}$year"
            })
            if (i < kept.size) sb.append(kept[i])
        }
        return sb.toString()
    }
}
