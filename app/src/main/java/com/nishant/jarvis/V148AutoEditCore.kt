package com.nishant.jarvis

import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/*
 * v1.48 FRIDAY Auto Edit improvements — the pure parts (unit-tested on the JVM / Robolectric):
 *  [V148Cuts]   Auto Edit v2's cuts (V146FEdit.drops: ums, "main main" stutters, restarted lines) turned into SAFE
 *               source cuts for SmartCut: never inside a word the transcript keeps, padded like the filler cutter,
 *               Hindi doubles ("jaldi jaldi") kept, restarts only with real content words, only on well-aligned words.
 *               SmartCut still applies its 10 % filler cap and the 60 % speech safety floor on top.
 *  [V148Layout] one layout pass over every auto overlay (caption band, hook, stickers / logos, code card, CTA):
 *               no two shown at the same time may overlap, none may touch his face, nothing above 15 %.
 *               Movable items are moved to another free slot, trimmed in time, or dropped (never drawn on top).
 *  [V148Steps]  "Step 4/5: Video encode… 63%" for the export notification, from the runner's real progress.
 */
object V148Cuts {
    /** Hindi / English words that are MEANT to be said twice. */
    val REDUP = setOf("jaldi", "dhire", "dheere", "kabhi", "saath", "alag", "baar", "bar", "thoda", "thodi", "chhota", "chote", "chhote", "bade", "bada",
        "ghar", "pyaar", "sach", "haan", "nahi", "na", "very", "so", "bye", "dhan", "khoob", "garam", "theek", "kya", "kaun", "kahan", "kitne", "kaise",
        "do", "ek", "teen", "char", "paanch", "aur", "aage", "peeche", "upar", "neeche", "andar", "bahar", "hello", "hi", "no", "yes", "ha", "hmm", "wah", "chalo", "sun")
    private val STOP = setOf("hai", "hain", "ki", "ka", "ke", "ko", "se", "me", "mein", "aur", "to", "toh", "ye", "yeh", "wo", "jo", "bhi", "the", "a", "is", "and",
        "of", "na", "ho", "kar", "main", "hum", "tum", "aap", "ek", "i", "you", "it", "we")
    const val PAD = 60L                 // like Fillers.find (20 ms) + CutPolish word pads: a little air, never into a word
    const val WORD_GAP = 30L            // minimum gap left before / after a kept word
    const val MAX_FILLER = 1_500L
    const val MAX_RESTART = 6_000L
    const val MAX_SHARE = 0.15f         // of the spoken span; above this only fillers + stutters are used

    data class Cut(val span: Span, val kind: String, val words: String)

    private fun n(s: String) = s.lowercase(Locale.ROOT).trim { !it.isLetterOrDigit() }

    /** True when the word timings look like a real alignment (monotonic, sane durations). */
    fun aligned(words: List<Word>): Boolean {
        if (words.size < 6) return false
        var ok = 0
        for ((i, w) in words.withIndex()) {
            val d = w.e - w.s
            val mono = i == 0 || w.s >= words[i - 1].s - 50
            if (d in 20..2_500 && mono) ok++
        }
        return ok >= words.size * 0.9f
    }

    fun plan(words: List<Word>): List<Cut> {
        if (!aligned(words)) return emptyList()
        val ws = words.map { V146FEdit.W(it.text, it.s / 1000.0, it.e / 1000.0) }
        val drop = V146FEdit.drops(ws).toSortedSet()
        if (drop.isEmpty()) return emptyList()
        // group into runs of consecutive dropped words
        val runs = ArrayList<IntRange>()
        var a = -1; var b = -1
        for (i in drop) { if (a >= 0 && i == b + 1) b = i else { if (a >= 0) runs.add(a..b); a = i; b = i } }
        if (a >= 0) runs.add(a..b)
        val out = ArrayList<Cut>()
        for (r in runs) {
            // fillers inside a run are cut with it, but the run is judged by its real words
            val core = r.filter { n(words[it].text).let { t -> t.isNotEmpty() && t !in V146FEdit.FILLERS } }
            val toks = core.map { n(words[it].text) }
            val kind = when {
                core.isEmpty() -> "filler"
                core.size == 1 && core[0] == r.last && r.last + 1 < words.size && toks[0] == n(words[r.last + 1].text) -> "stutter"
                else -> "restart"
            }
            when (kind) {
                "stutter" -> if (toks[0] in REDUP || toks[0].any(Char::isDigit) || toks[0].length < 2) { fillersOnly(words, r, out); continue }
                "restart" -> if (!realRestart(words, core, toks)) { fillersOnly(words, r, out); continue }
            }
            cutOf(words, r, kind)?.let { c ->
                val max = if (kind == "restart") MAX_RESTART else MAX_FILLER
                if (c.span.len <= max) out.add(c) else fillersOnly(words, r, out)
            }
        }
        val spoken = max(1L, words.last().e - words.first().s)
        if (out.sumOf { it.span.len } > spoken * MAX_SHARE) return out.filter { it.kind != "restart" }.takeIf { l -> l.sumOf { it.span.len } <= spoken * MAX_SHARE } ?: emptyList()
        return out
    }

    /** An abandoned first take: short (3-6 words, <= 4 s), real content words, no sentence end inside it.
     *  ("lekin aapse sabhi | lekin aapse sabhi log…" yes; "karna chahte ho. jaise ki aap app development | karna chahte ho" no). */
    fun realRestart(words: List<Word>, core: List<Int>, toks: List<String>): Boolean {
        if (core.size !in 3..6) return false
        if (words[core.last()].e - words[core.first()].s > 4_000) return false
        if (core.dropLast(1).any { words[it].text.trimEnd().let { t -> t.endsWith(".") || t.endsWith("?") || t.endsWith("!") || t.endsWith("।") } }) return false
        return toks.count { it.length >= 3 && it !in STOP } >= 2
    }
    private fun fillersOnly(words: List<Word>, r: IntRange, out: MutableList<Cut>) {
        for (i in r) if (n(words[i].text) in V146FEdit.FILLERS) cutOf(words, i..i, "filler")?.let { if (it.span.len <= MAX_FILLER) out.add(it) }
    }

    /** Source span for dropped words [r]: padded, but never into the kept words on either side. */
    fun cutOf(words: List<Word>, r: IntRange, kind: String): Cut? {
        val first = words[r.first]; val last = words[r.last]
        var s = first.s - PAD; var e = last.e + PAD
        if (r.first > 0) s = max(s, words[r.first - 1].e + WORD_GAP)
        if (r.last + 1 < words.size) e = min(e, words[r.last + 1].s - WORD_GAP)
        s = max(0L, s)
        // the dropped words themselves must be inside the cut (else the cut would leave half a word)
        if (s > first.s || e < last.e || e - s < 80) return null
        return Cut(Span(s, e), kind, r.joinToString(" ") { words[it].text })
    }

    fun safe(words: List<Word>): List<Span> = plan(words).map { it.span }

    /** True when [cuts] never touch a word that is not dropped (for tests / the report). */
    fun wordSafe(words: List<Word>, cuts: List<Span>): Boolean {
        val dropped = plan(words).flatMap { c -> words.filter { it.s >= c.span.s && it.e <= c.span.e } }.toSet()
        return words.filter { it !in dropped }.none { w -> cuts.any { it.s < w.e && w.s < it.e } }
    }
}

object V148Steps {
    val NAMES = listOf("Video sun rahi hoon", "Captions + plan", "Stickers + overlays", "Video encode", "Save")
    /** 1..5 from the runner's real progress (0..1) and its message (the export probe runs at 0.40 and belongs to encode). */
    fun step(p: Float, msg: String): Int {
        val m = msg.lowercase(Locale.ROOT)
        return when {
            m.contains("clean copy") || m.contains("save") || m.contains("jod rahi") || p >= 0.99f -> 5
            m.contains("video check") || m.contains("video bana") || m.contains("audio master") || p >= 0.42f -> 4
            p >= 0.30f || m.contains("b-roll") || m.contains("music") || m.contains("clip ") -> 3
            p >= 0.13f || m.contains("caption") || m.contains("chehra check") -> 2
            else -> 1
        }
    }
    /** "Step 4/5: Video encode… 63%" */
    fun title(pct: Int, msg: String, etaSec: Int = -1): String {
        val s = step(pct / 100f, msg)
        return "Step $s/5: ${NAMES[s - 1]}… ${pct.coerceIn(0, 100)}%" +
            (if (etaSec > 0) "  •  ~${if (etaSec >= 90) "${(etaSec + 30) / 60} min" else "${etaSec}s"} baaki" else "")
    }
}

object V148Layout {
    data class Item(val key: String, val t: Long, val d: Long, val box: V146FEdit.Box, val prio: Int) {
        fun live(at: Long) = at >= t && at < t + d
        fun overlapsTime(o: Item) = t < o.t + o.d && o.t < t + d
    }
    const val CTA_ID = V146AE.LAYER_ID0 + 500
    const val MIN_MS = 900L
    @Volatile var lastNote = ""

    fun isAuto(l: TextLayer) = l.id >= V146AE.LAYER_ID0
    fun isCta(l: TextLayer) = l.id == CTA_ID

    private fun pad(b: V146FEdit.Box, p: Float = 0.006f) = V146FEdit.Box(b.l - p, b.t - p, b.r + p, b.b + p)
    fun capBand(e: ProEdl) = V146FEdit.Box(0.04f, e.layout.capY - ProLayout.CAP_H / 2, 0.96f, e.layout.capY + ProLayout.CAP_H / 2)
    fun hookBand(e: ProEdl) = V146FEdit.Box(0.04f, e.layout.hookY - ProLayout.HOOK_H / 2, 0.96f, e.layout.hookY + ProLayout.HOOK_H / 2)

    /** Fixed things nothing may cover: caption band while a caption page shows, the hook, his own Studio layers. */
    fun obstacles(e: ProEdl): List<Item> {
        val out = ArrayList<Item>()
        val cap = capBand(e)
        val hookEnd = e.hook?.e ?: 0L
        for (pg in e.pages) { val s = max(pg.s, hookEnd); if (pg.e > s) out.add(Item("cap@${pg.s}", s, pg.e - s, cap, 100)) }
        e.hook?.let { out.add(Item("hook", 0, it.e, hookBand(e), 100)) }
        for (l in e.layers) if (!isAuto(l)) out.add(Item("user${l.id}", l.t, l.dur, V146AE.layerBox(l), 100))
        return out
    }

    fun okBox(b: V146FEdit.Box, face: V146FEdit.Box) = !b.hits(face) && b.t >= V146AE.TOP_MIN && b.b <= 0.985f && b.l >= 0f && b.r <= 1f

    private fun clashes(it: Item, placed: List<Item>) = placed.filter { p -> p.overlapsTime(it) && pad(p.box).hits(it.box) }

    /** Other places a box of this size may go: beside the shoulders, then the band under the captions (84–95 %). */
    fun slots(e: ProEdl, face: V146FEdit.Box, w: Float, h: Float, preferRight: Boolean): List<Pair<Float, Float>> {
        val cap = capBand(e)
        val out = ArrayList<Pair<Float, Float>>()
        val xs = if (preferRight) listOf(0.97f - w / 2, 0.03f + w / 2) else listOf(0.03f + w / 2, 0.97f - w / 2)
        for (y in listOf(face.cy, face.b, max(V146AE.TOP_MIN + h / 2, face.t + h / 2))) for (x in xs) out.add(x to y)
        val below = cap.b + 0.012f + h / 2
        for (y in listOf(below, (below + 0.97f - h / 2) / 2, 0.97f - h / 2)) { out.add(0.5f to y); for (x in xs) out.add(x to y) }
        return out.filter { (_, y) -> y - h / 2 >= V146AE.TOP_MIN }
    }

    fun resolve(e: ProEdl, face: V146FEdit.Box): ProEdl {
        val bad = V146AE.safeFace(face)
        val placed = ArrayList(obstacles(e))
        var moved = 0; var trimmed = 0; var dropped = 0
        // priority: CTA, code cards, other auto text, stickers / logos (earlier first inside a class)
        data class M(val prio: Int, val t: Long, val layer: TextLayer?, val st: Sticker?)
        val ms = e.layers.filter(::isAuto).map { M(if (isCta(it)) 0 else if (V148CodeCard.isCode(it)) 1 else 2, it.t, it, null) } +
            e.stickers.map { M(3, it.t, null, it) }
        val outLayers = e.layers.filterNot(::isAuto).toMutableList()
        val outSt = ArrayList<Sticker>()
        for (m in ms.sortedWith(compareBy({ it.prio }, { it.t }))) {
            val l = m.layer; val s = m.st
            fun boxAt(x: Float, y: Float): V146FEdit.Box = if (l != null) V146AE.layerBox(l.copy(x = x, y = y)) else V146AE.stickerBox(s!!.copy(x = x, y = y))
            val t0 = l?.t ?: s!!.t; val d0 = l?.dur ?: s!!.dur
            val x0 = l?.x ?: s!!.x; val y0 = l?.y ?: s!!.y
            val key = if (l != null) "layer${l.id}" else "st${s!!.t}"
            fun fits(x: Float, y: Float, t: Long, d: Long): Item? {
                val b = boxAt(x, y); if (!okBox(b, if (l != null && !isCta(l)) bad else face)) return null
                if (b.hits(bad) && (s != null)) return null
                val it = Item(key, t, d, b, m.prio); return if (clashes(it, placed).isEmpty()) it else null
            }
            var got: Triple<Float, Float, Pair<Long, Long>>? = null
            if (fits(x0, y0, t0, d0) != null) got = Triple(x0, y0, t0 to d0)
            if (got == null && !(l != null && isCta(l))) {
                val b0 = boxAt(x0, y0)
                for ((x, y) in slots(e, face, b0.r - b0.l, b0.b - b0.t, x0 >= face.cx)) if (fits(x, y, t0, d0) != null) { got = Triple(x, y, t0 to d0); moved++; break }
            }
            if (got == null) {
                // trim in time at the original place: end before the first clash starts, or start after the clashes end
                val probe = Item(key, t0, d0, boxAt(x0, y0), m.prio)
                val cl = clashes(probe, placed)
                if (okBox(probe.box, face) && cl.isNotEmpty()) {
                    val firstStart = cl.minOf { it.t }
                    val lastEnd = cl.maxOf { it.t + it.d }
                    if (firstStart - 80 - t0 >= MIN_MS && fits(x0, y0, t0, firstStart - 80 - t0) != null) { got = Triple(x0, y0, t0 to (firstStart - 80 - t0)); trimmed++ }
                    else if (t0 + d0 - (lastEnd + 80) >= MIN_MS && fits(x0, y0, lastEnd + 80, t0 + d0 - lastEnd - 80) != null) { got = Triple(x0, y0, (lastEnd + 80) to (t0 + d0 - lastEnd - 80)); trimmed++ }
                }
            }
            val g = got
            if (g == null) { dropped++; continue }
            val (x, y, td) = g
            val it = Item(key, td.first, td.second, boxAt(x, y), m.prio)
            placed.add(it)
            if (l != null) outLayers.add(l.copy(x = x, y = y, t = td.first, dur = td.second)) else outSt.add(s!!.copy(x = x, y = y, t = td.first, dur = td.second))
        }
        lastNote = "layout: $moved moved, $trimmed trimmed, $dropped dropped"
        return e.copy(layers = outLayers.sortedBy { it.t }, stickers = outSt.sortedBy { it.t })
    }

    /** Every 40 ms: pairs of shown overlays that overlap, or anything on his face / above 15 % (empty = clean). */
    fun problems(e: ProEdl, face: V146FEdit.Box, stepMs: Long = 40): List<String> {
        val items = obstacles(e).filter { !it.key.startsWith("user") } +
            e.layers.filter(::isAuto).map { Item("layer${it.id}:${it.text.take(12)}", it.t, it.dur, V146AE.layerBox(it), 1) } +
            e.stickers.map { Item("st${it.t}:${it.icon}", it.t, it.dur, V146AE.stickerBox(it), 3) }
        val out = LinkedHashSet<String>()
        var t = 0L
        while (t < e.outMs) {
            val live = items.filter { it.live(t) }
            for (i in live.indices) {
                val a = live[i]
                if (a.prio < 100 && (a.box.hits(face) || a.box.t < V146AE.TOP_MIN)) out.add("${a.key} on face/top")
                for (j in i + 1 until live.size) { val b = live[j]; if (a.prio == 100 && b.prio == 100) continue; if (a.box.hits(b.box)) out.add("${a.key} x ${b.key}") }
            }
            t += stepMs
        }
        return out.toList()
    }
}
