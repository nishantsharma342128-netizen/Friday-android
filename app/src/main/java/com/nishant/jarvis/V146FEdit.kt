package com.nishant.jarvis

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import kotlin.math.max
import kotlin.math.min

/**
 * v1.46 FRIDAY Auto Edit v2 — "edit exactly the way Tab edits": the step pipeline as pure code.
 *  2 clean   : drop silences > 0.35 s, ums, false starts / repeated takes; speed 1.0; 30 ms fades at every cut
 *  3 story   : strongest line (question / number / strong word) becomes the HOOK in the first ~2 s, then the rest in order; CTA at the end
 *  4 timeline: SEGS + words (output time) + overlay events — the same shape as Tab's own tl.json
 *  5 overlays: 2–4 word phrase captions at 73 % with the keyword in his palette; stickers / logo pops / code cards BESIDE the face
 *              (face box stays clear); punch-in zoom 1.0→1.15 on emphasis; a beat every 2–4 s; whoosh on cuts, pop on stickers, ding on CTA
 * Steps 1 (words), 6 (loudness) and 7 (render) stay with the existing on-phone engine (EditRunner / ProEngine).
 */
object V146FEdit {
    data class W(val w: String, val s: Double, val e: Double)
    data class Seg(val n: String, val a: Double, val b: Double, val ts: Double, val wa: Int, val wb: Int) { val len get() = b - a }
    data class OW(val w: String, val s: Double, val e: Double, val seg: String, val i: Int)
    data class Box(val l: Float, val t: Float, val r: Float, val b: Float) {
        fun hits(o: Box) = l < o.r && o.l < r && t < o.b && o.t < b
        val cx get() = (l + r) / 2; val cy get() = (t + b) / 2
    }
    /** type: hook | caption | sticker | logo | code | zoom | cta | thumb | sfx */
    data class Ev(val t: Double, val d: Double, val type: String, val text: String = "", val key: String = "", val color: Int = 0,
                  val box: Box? = null, val sfx: String = "", val scale: Float = 1f)
    data class Timeline(val segs: List<Seg>, val words: List<OW>, val events: List<Ev>, val speechEnd: Double, val end: Double, val total: Double, val fadeMs: Int = 30) {
        fun at(t: Double, type: String? = null) = events.filter { t >= it.t && t < it.t + it.d && (type == null || it.type == type) }
        fun json(): JSONObject = JSONObject()
            .put("SEGS", JSONArray().apply { segs.forEach { put(JSONObject().put("n", it.n).put("a", r3(it.a)).put("b", r3(it.b)).put("ts", r3(it.ts)).put("wa", it.wa).put("wb", it.wb).put("fade_ms", fadeMs)) } })
            .put("words", JSONArray().apply { words.forEach { put(JSONObject().put("w", it.w).put("s", r3(it.s)).put("e", r3(it.e)).put("seg", it.seg).put("i", it.i)) } })
            .put("events", JSONArray().apply { events.forEach { e -> put(JSONObject().put("t", r3(e.t)).put("d", r3(e.d)).put("type", e.type).put("text", e.text).put("key", e.key)
                .put("sfx", e.sfx).put("scale", e.scale.toDouble()).apply { e.box?.let { b -> put("box", JSONArray().put(b.l.toDouble()).put(b.t.toDouble()).put(b.r.toDouble()).put(b.b.toDouble())) } }) } })
            .put("SPEECH_END", r3(speechEnd)).put("END", r3(end)).put("TOTAL", r3(total)).put("speed", 1.0)
    }
    private fun r3(d: Double) = Math.round(d * 1000) / 1000.0

    // his palette
    const val TEAL = 0xFF04717F.toInt(); const val ORANGE = 0xFFFA963D.toInt(); const val YELLOW = 0xFFFDE500.toInt()
    val PALETTE = intArrayOf(YELLOW, ORANGE, TEAL)
    const val CAP_Y = 0.73f
    const val GAP = 0.35
    const val ZOOM = 1.15f
    /** v1.46 AE: nothing above this (his rule: no text at the top of the frame). */
    const val TOP_MIN = 0.15f
    /** v1.46 AE: stickers that do not fit beside the shoulders go below the caption band. */
    const val BELOW_CAP = 0.84f
    /** v1.46 AE: the hook is drawn IN the caption band (bigger, yellow) for the first ~2 s, never at the top. */
    const val HOOK_Y = 0.73f

    private fun n(s: String) = s.lowercase(Locale.ROOT).trim { !it.isLetterOrDigit() }

    // ================================================================== step 2: clean
    val FILLERS = setOf("um", "umm", "ummm", "uh", "uhh", "uhm", "hmm", "hmmm", "erm", "aah", "aa", "aaa", "eh", "mm")
    /** Indices of words to drop: fillers, single-word stutters ("main main"), and the earlier take when he restarts a line (same 3 words again within 8 s). */
    fun drops(words: List<W>): Set<Int> {
        val out = HashSet<Int>()
        for ((i, w) in words.withIndex()) { val t = n(w.w); if (t.isEmpty() || t in FILLERS) out.add(i) }
        for (i in 0 until words.size - 1) if (n(words[i].w).isNotEmpty() && n(words[i].w) == n(words[i + 1].w) && words[i + 1].s - words[i].e < 0.6) out.add(i)
        var i = 0
        while (i < words.size - 2) {
            val k = (0..2).map { n(words[i + it].w) }
            var restart = -1
            for (j in i + 1..min(words.size - 3, i + 25)) {
                if (words[j].s - words[i].s > 8.0) break
                if ((0..2).all { n(words[j + it].w) == k[it] }) { restart = j; break }
            }
            if (restart > 0) { for (x in i until restart) out.add(x); i = restart } else i++
        }
        return out
    }
    /** Kept words → speech segments (split on silences > [GAP] or on a dropped stretch), padded a little and never overlapping. */
    fun clean(words: List<W>, gap: Double = GAP): List<Seg> {
        val drop = drops(words)
        val segs = ArrayList<Seg>(); var start = -1; var last = -1
        fun close() { if (start >= 0) segs.add(Seg("s${segs.size}", max(0.0, words[start].s - 0.05), words[last].e + 0.08, 0.0, start, last)) ; start = -1 }
        for ((i, w) in words.withIndex()) {
            if (i in drop) { close(); continue }
            if (start >= 0 && w.s - words[last].e > gap) close()
            if (start < 0) start = i
            last = i
        }
        close()
        for (k in 1 until segs.size) if (segs[k].a < segs[k - 1].b) { val mid = (segs[k - 1].b + segs[k].a) / 2; segs[k - 1] = segs[k - 1].copy(b = mid); segs[k] = segs[k].copy(a = mid) }
        return segs.filter { it.len >= 0.2 }
    }

    // ================================================================== step 3: story (hook first, CTA last)
    private val Q = setOf("kya", "kaise", "kyun", "kyu", "kab", "kaun", "kitna", "kitne", "how", "why", "what", "which", "kaunsa", "kaunsi")
    private val STRONG = setOf("secret", "sabse", "galti", "galtiyan", "mistake", "never", "kabhi", "truth", "sach", "best", "worst", "free", "paisa", "salary", "job", "shocking", "seriously", "important", "zaroor")
    private val NUMW = setOf("ek", "do", "teen", "char", "chaar", "paanch", "das", "sau", "hazaar", "lakh", "crore")
    fun hookScore(ws: List<W>, startFrac: Double): Double {
        if (ws.size < 3) return 0.0
        val t = ws.map { n(it.w) }
        var s = 0.0
        if (t.any { it in Q } || ws.any { it.w.contains('?') }) s += 3
        if (t.any { it.any(Char::isDigit) }) s += 3 else if (t.any { it in NUMW }) s += 1.5
        s += 1.5 * t.count { it in STRONG }
        val dur = ws.last().e - ws.first().s
        if (dur in 1.2..3.6) s += 1.5 else if (dur > 5.0) s -= 2
        if (startFrac < 0.2) s += 0.5                                     // an early line is fine, a hook from the middle is the classic move
        return s
    }
    /** Lines = segments split into ≤3.5 s runs; the best one (score ≥ 3) moves to the front as "hook". */
    fun story(words: List<W>, segs: List<Seg>): List<Seg> {
        if (segs.isEmpty()) return segs
        val total = segs.last().b
        var best: Seg? = null; var bestScore = 2.99
        for (sg in segs) {
            var a = sg.wa
            while (a <= sg.wb) {
                var b = a; while (b < sg.wb && words[b + 1].e - words[a].s <= 3.5) b++
                val sc = hookScore(words.subList(a, b + 1), words[a].s / total)
                if (sc > bestScore) { bestScore = sc; best = Seg("hook", max(0.0, words[a].s - 0.05), words[b].e + 0.08, 0.0, a, b) }
                a = b + 1
            }
        }
        val out = ArrayList<Seg>()
        best?.let { out.add(it) }
        for (sg in segs) {
            val h = best
            if (h == null || h.wb < sg.wa || h.wa > sg.wb) { out.add(sg); continue }
            if (h.wa > sg.wa) out.add(sg.copy(b = min(sg.b, h.a), wb = h.wa - 1))                   // part before the hook line
            if (h.wb < sg.wb) out.add(sg.copy(n = sg.n + "b", a = max(sg.a, h.b), wa = h.wb + 1))    // part after it
        }
        var ts = 0.0
        return out.filter { it.wb >= it.wa && it.len >= 0.2 }.map { val s = it.copy(ts = ts); ts += it.len; s }
    }

    // ================================================================== step 4–5: timeline + overlays
    data class Kw(val kind: String, val key: String, val label: String)
    val KEYWORDS: Map<String, Kw> = mapOf(
        "python" to Kw("logo", "python", "Py"), "java" to Kw("logo", "java", "Java"), "kotlin" to Kw("logo", "kotlin", "Kt"), "javascript" to Kw("logo", "js", "JS"),
        "c++" to Kw("logo", "cpp", "C++"), "html" to Kw("logo", "html", "HTML"), "youtube" to Kw("logo", "youtube", "▶"), "instagram" to Kw("logo", "instagram", "IG"),
        "coding" to Kw("code", "code", "print(\"Hello 2027\")"), "code" to Kw("code", "code", "for i in range(10):"), "program" to Kw("code", "code", "def main():"),
        "error" to Kw("code", "error", "Error: line 7 ✗"), "bug" to Kw("code", "error", "Bug fixed ✓"), "logic" to Kw("sticker", "brain", "🧠 Logic"),
        "ai" to Kw("sticker", "ai", "🤖 AI"), "app" to Kw("sticker", "app", "📱 App"), "apps" to Kw("sticker", "app", "📱 Apps"), "job" to Kw("sticker", "job", "💼 Job"),
        "paisa" to Kw("sticker", "money", "💰 Paisa"), "salary" to Kw("sticker", "money", "💰 Salary"), "money" to Kw("sticker", "money", "💰"), "simple" to Kw("sticker", "ok", "✅ Simple"),
        "improve" to Kw("sticker", "up", "📈 Improve"), "practice" to Kw("sticker", "up", "🔁 Practice"), "start" to Kw("sticker", "go", "🚀 Start"), "time" to Kw("sticker", "time", "⏰ Time"),
        "galti" to Kw("sticker", "x", "❌ Galti"), "mistake" to Kw("sticker", "x", "❌ Mistake"), "secret" to Kw("sticker", "secret", "🤫 Secret"), "laptop" to Kw("sticker", "laptop", "💻"),
        "phone" to Kw("sticker", "phone", "📱 Phone"), "game" to Kw("sticker", "game", "🎮 Game"), "website" to Kw("sticker", "web", "🌐 Website"))
    private fun kwOf(w: String): Kw? { val t = n(w); return KEYWORDS[t] ?: if (Regex("^(?:19|20)\\d\\d$").matches(t)) Kw("sticker", "year", "📅 $t") else null }

    /** Output-time words (hook first). */
    fun outWords(words: List<W>, segs: List<Seg>): List<OW> = segs.flatMap { sg -> (sg.wa..sg.wb).map { i -> val w = words[i]; OW(w.w, sg.ts + (w.s - sg.a), sg.ts + (w.e - sg.a), sg.n, i) } }

    /** 2–4 word phrases; never a single filler / dash; split on segment changes and pauses > 0.25 s. */
    fun phrases(ow: List<OW>): List<List<OW>> {
        val clean = ow.filter { n(it.w).isNotEmpty() && n(it.w) !in FILLERS }
        val out = ArrayList<MutableList<OW>>(); var cur = ArrayList<OW>()
        for (w in clean) {
            val brk = cur.isNotEmpty() && (cur.size >= 4 || w.seg != cur.last().seg || w.s - cur.last().e > 0.25 || (cur.size >= 2 && cur.last().w.endsWith(",")))
            if (brk) { out.add(cur); cur = ArrayList() }
            cur.add(w)
        }
        if (cur.isNotEmpty()) out.add(cur)
        // merge singletons into a neighbour (same segment) so no lone word shows
        val merged = ArrayList<MutableList<OW>>()
        for (p in out) { val prev = merged.lastOrNull()
            if (p.size == 1 && prev != null && prev.size < 4 && prev.last().seg == p[0].seg) prev.addAll(p) else merged.add(p) }
        for (k in merged.indices.reversed()) if (merged[k].size == 1 && k + 1 < merged.size && merged[k + 1].size < 4 && merged[k + 1][0].seg == merged[k][0].seg) { merged[k + 1].addAll(0, merged[k]); merged.removeAt(k) }
        // last resort (one-word segment): borrow a word from a neighbour, or join it across the cut
        var k = 0
        while (k < merged.size) {
            if (merged[k].size == 1) {
                val prev = merged.getOrNull(k - 1); val next = merged.getOrNull(k + 1)
                when {
                    prev != null && prev.size >= 3 -> merged[k].add(0, prev.removeAt(prev.size - 1))
                    next != null && next.size >= 3 -> merged[k].add(next.removeAt(0))
                    prev != null -> { prev.addAll(merged[k]); merged.removeAt(k); continue }
                    next != null -> { next.addAll(0, merged[k]); merged.removeAt(k); continue }
                }
            }
            k++
        }
        return merged
    }
    private val STOP = setOf("hai", "hain", "ki", "ka", "ke", "ko", "se", "me", "mein", "aur", "to", "toh", "ye", "yeh", "wo", "jo", "bhi", "the", "a", "is", "and", "of", "na", "ho", "kar", "karo", "raha", "rahe", "rahi", "main", "hum", "tum", "aap", "ek")
    fun keyword(p: List<OW>): OW? = p.firstOrNull { kwOf(it.w) != null } ?: p.filter { n(it.w) !in STOP && n(it.w).length >= 4 }.maxByOrNull { n(it.w).length }

    /** Side zones beside the shoulders (left / right of the face box, above the caption band); lower third when a side is too narrow. */
    fun slot(face: Box, right: Boolean, kind: String): Box {
        val w0 = if (kind == "code") 0.40f else if (kind == "logo") 0.20f else 0.30f
        val h = if (kind == "code") 0.11f else if (kind == "logo") 0.11f else 0.075f
        val low = min(max(face.b + 0.02f, 0.40f), CAP_Y - 0.06f - h)
        val rightRoom = 0.97f - (face.r + 0.02f); val leftRoom = (face.l - 0.02f) - 0.03f
        fun side(r: Boolean, top: Float): Box? { val room = if (r) rightRoom else leftRoom; val w = min(w0, room); if (w < w0 * 0.6f) return null
            return if (r) Box(0.97f - w, top, 0.97f, top + h) else Box(0.03f, top, 0.03f + w, top + h) }
        val tops = listOf(max(face.t + 0.04f, TOP_MIN), max(face.cy - h / 2, TOP_MIN), low)
        val cands = ArrayList<Box>()
        for (r in listOf(right, !right)) for (t in tops) side(r, t)?.let { cands.add(it) }
        cands.add(if (right) Box(0.97f - w0, low, 0.97f, low + h) else Box(0.03f, low, 0.03f + w0, low + h))
        // v1.46 AE: never a top band (his rule: no text at the top) — below the caption band instead (84–95 %)
        for (r in listOf(right, !right)) cands.add(if (r) Box(0.97f - w0, BELOW_CAP, 0.97f, BELOW_CAP + h) else Box(0.03f, BELOW_CAP, 0.03f + w0, BELOW_CAP + h))
        cands.add(Box(0.5f - w0 / 2, BELOW_CAP, 0.5f + w0 / 2, BELOW_CAP + h))
        return cands.firstOrNull { !it.hits(face) && it.t >= TOP_MIN && (it.b <= CAP_Y - 0.06f || it.t >= BELOW_CAP) } ?: cands.last()
    }

    fun plan(words: List<W>, face: Box = Box(0.28f, 0.16f, 0.72f, 0.50f), cta: String = "Follow karo, aur aise tips aayenge 🔥"): Timeline {
        val segs = story(words, clean(words))
        val ow = outWords(words, segs)
        val speechEnd = segs.lastOrNull()?.let { it.ts + it.len } ?: 0.0
        val end = speechEnd + 0.25; val total = end + 0.5
        val ev = ArrayList<Ev>()
        // hook title (first ~2 s) — the hook line's own words, upper case, max 6 words
        segs.firstOrNull { it.n == "hook" }?.let { h -> ev.add(Ev(0.0, min(2.2, h.len + 0.1), "hook", ow.filter { it.seg == "hook" }.take(6).joinToString(" ") { it.w }.uppercase(Locale.ROOT))) }
        // captions
        var ci = 0
        for (p in phrases(ow)) { val k = keyword(p); ev.add(Ev(p.first().s, max(0.4, p.last().e - p.first().s + 0.05), "caption", p.joinToString(" ") { it.w }, k?.w ?: "", PALETTE[ci++ % PALETTE.size])) }
        // keyword overlays beside the face, ≥ 1.6 s apart, alternating sides; pop / whoosh
        var lastOv = -9.0; var right = true
        for (w in ow) { val kw = kwOf(w.w) ?: continue
            if (w.s - lastOv < 1.6 || w.s < 2.0 || w.s > speechEnd - 1.0) continue
            val b = slot(face, right, kw.kind); right = !right
            ev.add(Ev(w.s, if (kw.kind == "code") 2.2 else 1.6, kw.kind, kw.label, kw.key, box = b, sfx = if (kw.kind == "code") "whoosh2" else "pop")); lastOv = w.s }
        // emphasis zooms: keywords, numbers, strong words, at least one beat every ≤ 3.5 s
        val beats = ArrayList<Double>(ev.filter { it.type in setOf("sticker", "logo", "code") }.map { it.t })
        for (w in ow) { val t = n(w.w)
            if ((kwOf(w.w) != null || t in STRONG || t.any(Char::isDigit)) && beats.none { kotlin.math.abs(it - w.s) < 1.2 } && w.s > 2.0) { ev.add(Ev(w.s, 0.7, "zoom", scale = ZOOM)); beats.add(w.s) } }
        var t = 2.0
        while (t < speechEnd - 1.0) {
            val next = beats.filter { it > t }.minOrNull() ?: Double.MAX_VALUE
            if (next - t > 3.5) { val target = t + 3.0; val w = ow.filter { it.s in (t + 1.5)..(t + 3.5) }.maxByOrNull { n(it.w).length }
                val at = w?.s ?: target; ev.add(Ev(at, 0.7, "zoom", scale = ZOOM)); beats.add(at); t = at } else t = next
        }
        // whoosh on every cut
        for (sg in segs.drop(1)) ev.add(Ev(sg.ts, 0.3, "sfx", sfx = "whoosh1"))
        // CTA + thumbnail frame
        ev.add(Ev(max(0.0, end - 2.4), 2.4, "cta", cta, sfx = "ding"))
        ev.add(Ev(end, 0.5, "thumb"))
        return Timeline(segs, ow, ev.sortedBy { it.t }, speechEnd, end, total)
    }

    // ================================================================== checks (step 7 screen data)
    fun faceCovered(tl: Timeline, face: Box): Boolean = tl.events.any { it.box?.hits(face) == true }
    fun captionsOk(tl: Timeline): Boolean = tl.events.filter { it.type == "caption" }.all { e -> val ws = e.text.split(' ').filter { it.isNotBlank() }; ws.size in 2..4 && ws.none { n(it).isEmpty() } }
    fun maxBeatGap(tl: Timeline): Double {
        val b = tl.events.filter { it.type in setOf("sticker", "logo", "code", "zoom", "hook") }.map { it.t } + tl.segs.drop(1).map { it.ts }
        val s = (b + 0.0 + tl.speechEnd).sorted(); return s.zipWithNext().maxOfOrNull { it.second - it.first } ?: 0.0
    }
    fun checks(tl: Timeline, face: Box): String = buildString {
        append("✅ Steps: clean → story → timeline → overlays\n")
        append("Cuts: ${tl.segs.size} · hook: ${if (tl.segs.firstOrNull()?.n == "hook") "haan (pehle 2 s)" else "nahi mila"} · speed 1.0 · fades ${tl.fadeMs} ms\n")
        append("Captions: ${tl.events.count { it.type == "caption" }} (2–4 words: ${if (captionsOk(tl)) "haan" else "NAHI"})\n")
        append("Overlays: ${tl.events.count { it.type in setOf("sticker", "logo", "code") }} · zooms: ${tl.events.count { it.type == "zoom" }} · max beat gap ${"%.1f".format(Locale.ROOT, maxBeatGap(tl))} s\n")
        append("Face covered? ${if (faceCovered(tl, face)) "HAAN ❌" else "nahi ✅"}")
    }

    fun wordsOf(json: String): List<W> { val a = JSONArray(json); return (0 until a.length()).map { val o = a.getJSONObject(it); W(o.getString("w"), o.getDouble("s"), o.getDouble("e")) } }
}

/** Draws the v2 overlay layer (the same events the timeline carries) over a frame — for the checks screen and the box proof. */
object V146FEditPaint {
    private fun p() = Paint(Paint.ANTI_ALIAS_FLAG)
    fun frame(src: Bitmap, w: Int, h: Int, tl: V146FEdit.Timeline, t: Double, face: V146FEdit.Box, showFace: Boolean = false): Bitmap {
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888); val c = Canvas(out)
        val z = tl.at(t, "zoom").firstOrNull()?.let { e -> val k = ((t - e.t) / e.d).toFloat().coerceIn(0f, 1f); 1f + (e.scale - 1f) * (if (k < 0.3f) k / 0.3f else 1f) } ?: 1f
        c.save(); c.scale(z, z, face.cx * w, face.cy * h)
        c.drawBitmap(src, null, RectF(0f, 0f, w.toFloat(), h.toFloat()), p().apply { isFilterBitmap = true }); c.restore()
        draw(c, w, h, tl, t)
        if (showFace) c.drawRect(face.l * w, face.t * h, face.r * w, face.b * h, p().apply { style = Paint.Style.STROKE; strokeWidth = 4f; color = Color.argb(200, 0, 255, 120); pathEffect = android.graphics.DashPathEffect(floatArrayOf(18f, 12f), 0f) })
        return out
    }
    fun draw(c: Canvas, w: Int, h: Int, tl: V146FEdit.Timeline, t: Double) {
        for (e in tl.at(t)) when (e.type) {
            "hook" -> hook(c, w, h, e)
            "caption" -> if (tl.at(t, "hook").isEmpty()) caption(c, w, h, e)
            "sticker" -> e.box?.let { b -> val r = rect(b, w, h); c.drawRoundRect(r, 26f, 26f, p().apply { color = Color.WHITE; setShadowLayer(12f, 0f, 4f, Color.argb(120, 0, 0, 0)) })
                val tp = p().apply { textSize = r.height() * 0.46f; typeface = Typeface.DEFAULT_BOLD; color = V146FEdit.TEAL }; fit(tp, e.text, r.width() * 0.88f)
                c.drawText(e.text, r.centerX() - tp.measureText(e.text) / 2, r.centerY() + tp.textSize * 0.36f, tp) }
            "logo" -> e.box?.let { b -> val r = rect(b, w, h); val rad = min(r.width(), r.height()) / 2
                c.drawCircle(r.centerX(), r.centerY(), rad, p().apply { color = when (e.key) { "python" -> Color.rgb(55, 118, 171); "java" -> Color.rgb(231, 111, 0); "kotlin" -> Color.rgb(127, 82, 255); "youtube" -> Color.RED; else -> V146FEdit.TEAL }; setShadowLayer(12f, 0f, 4f, Color.argb(120, 0, 0, 0)) })
                val tp = p().apply { textSize = rad * 0.7f; typeface = Typeface.DEFAULT_BOLD; color = if (e.key == "python") V146FEdit.YELLOW else Color.WHITE }; fit(tp, e.text, rad * 1.6f)
                c.drawText(e.text, r.centerX() - tp.measureText(e.text) / 2, r.centerY() + tp.textSize * 0.36f, tp) }
            "code" -> e.box?.let { b -> val r = rect(b, w, h); c.drawRoundRect(r, 18f, 18f, p().apply { color = Color.rgb(30, 30, 30); setShadowLayer(14f, 0f, 5f, Color.argb(140, 0, 0, 0)) })
                val bar = RectF(r.left, r.top, r.right, r.top + r.height() * 0.22f); c.drawRoundRect(bar, 18f, 18f, p().apply { color = Color.rgb(50, 50, 52) })
                listOf(Color.rgb(255, 95, 86), Color.rgb(255, 189, 46), Color.rgb(39, 201, 63)).forEachIndexed { i, col -> c.drawCircle(bar.left + 22f + i * 26f, bar.centerY(), 7f, p().apply { color = col }) }
                val tp = p().apply { typeface = Typeface.MONOSPACE; textSize = r.height() * 0.24f; color = if (e.key == "error") Color.rgb(255, 110, 110) else Color.rgb(156, 220, 254) }; fit(tp, e.text, r.width() * 0.9f)
                c.drawText(e.text, r.left + r.width() * 0.05f, r.top + r.height() * 0.66f, tp) }
            "cta" -> { val tp = p().apply { textSize = w * 0.05f; typeface = Typeface.DEFAULT_BOLD; color = Color.WHITE }; fit(tp, e.text, w * 0.84f); val tw = tp.measureText(e.text)
                val y = h * 0.885f; c.drawRoundRect(RectF((w - tw) / 2 - 30, y - tp.textSize * 1.1f, (w + tw) / 2 + 30, y + tp.textSize * 0.5f), 40f, 40f, p().apply { color = V146FEdit.ORANGE }); c.drawText(e.text, (w - tw) / 2, y, tp) }
        }
    }
    /** v1.46 AE: hook in the caption band (73 %), bigger than captions, yellow with a black outline; max 2 lines, never at the top. */
    private fun hook(c: Canvas, w: Int, h: Int, e: V146FEdit.Ev) {
        val words = e.text.split(' ').filter { it.isNotBlank() }.take(6)
        val tp = p().apply { textSize = w * 0.10f; typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD) }
        var lines = wrap(words.joinToString(" "), tp, w * 0.9f)
        while (lines.size > 2 && tp.textSize > w * 0.06f) { tp.textSize *= 0.92f; lines = wrap(words.joinToString(" "), tp, w * 0.9f) }
        val lh = tp.textSize * 1.12f
        var y = h * V146FEdit.HOOK_Y + tp.textSize * 0.35f      // first line on the caption line, a 2nd line below it
        for (l in lines.take(2)) {
            val x = (w - tp.measureText(l)) / 2
            c.drawText(l, x, y, p().apply { textSize = tp.textSize; typeface = tp.typeface; style = Paint.Style.STROKE; strokeWidth = tp.textSize * 0.16f; color = Color.BLACK; strokeJoin = Paint.Join.ROUND })
            c.drawText(l, x, y, p().apply { textSize = tp.textSize; typeface = tp.typeface; color = V146FEdit.YELLOW })
            y += lh
        }
    }
    /** Drawn box of the hook (fractions) — for the face / top checks. */
    fun hookBox(w: Int, h: Int, text: String): V146FEdit.Box {
        val tp = p().apply { textSize = w * 0.10f; typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD) }
        var lines = wrap(text.split(' ').filter { it.isNotBlank() }.take(6).joinToString(" "), tp, w * 0.9f)
        while (lines.size > 2 && tp.textSize > w * 0.06f) { tp.textSize *= 0.92f; lines = wrap(text, tp, w * 0.9f) }
        val n = min(2, lines.size); val lh = tp.textSize * 1.12f
        val mw = lines.take(2).maxOf { tp.measureText(it) }
        val top = h * V146FEdit.HOOK_Y - tp.textSize * 0.75f; val bot = top + (n - 1) * lh + tp.textSize * 1.2f
        return V146FEdit.Box((w - mw) / 2f / w, top / h, (w + mw) / 2f / w, bot / h)
    }
    private fun rect(b: V146FEdit.Box, w: Int, h: Int) = RectF(b.l * w, b.t * h, b.r * w, b.b * h)
    private fun fit(tp: Paint, s: String, maxW: Float) { while (tp.measureText(s) > maxW && tp.textSize > 10f) tp.textSize *= 0.92f }
    private fun caption(c: Canvas, w: Int, h: Int, e: V146FEdit.Ev) {
        val words = e.text.uppercase(Locale.ROOT).split(' ').map { it.trimEnd(',', '.', ';', ':') }.filter { it.isNotBlank() }
        val tp = p().apply { textSize = w * 0.085f; typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD) }
        val sp = tp.measureText(" "); fit(tp, words.joinToString(" "), w * 0.9f)
        val total = words.sumOf { tp.measureText(it).toDouble() }.toFloat() + sp * (words.size - 1)
        var x = (w - total) / 2; val y = h * V146FEdit.CAP_Y
        for (wd in words) {
            val key = wd.equals(e.key.trimEnd(',', '.', ';', ':'), true)
            val st = p().apply { textSize = tp.textSize; typeface = tp.typeface; style = Paint.Style.STROKE; strokeWidth = tp.textSize * 0.16f; color = Color.BLACK; strokeJoin = Paint.Join.ROUND }
            c.drawText(wd, x, y, st)
            c.drawText(wd, x, y, p().apply { textSize = tp.textSize; typeface = tp.typeface; color = if (key) e.color else Color.WHITE })
            x += tp.measureText(wd) + sp
        }
    }
    private fun wrap(s: String, p: Paint, maxW: Float): List<String> { val out = ArrayList<String>(); var cur = ""
        for (w in s.split(' ')) { val t = if (cur.isEmpty()) w else "$cur $w"; if (p.measureText(t) > maxW && cur.isNotEmpty()) { out.add(cur); cur = w } else cur = t }
        if (cur.isNotEmpty()) out.add(cur); return out }
}
