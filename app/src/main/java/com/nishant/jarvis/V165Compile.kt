package com.nishant.jarvis

import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToLong

/**
 * v1.65 Timeline → the ONE render (same Media3 / ProPainter / AudioMaster path Smart Edit uses):
 *  1. [segments]: the main track for the bake (each clip: source, trim, speed, volume/mute, rotate, fit, filter, Ken-Burns,
 *     transition in / out) → [V165Bake] joins them into one 1080x1920 (or 1920x1080) file.
 *  2. [edl]: every overlay item → the FRIDAY project ([ProEdl]) on that joined file (timeline ms == its ms): text → TextLayer
 *     (font / stroke / shadow / animation), sticker → emoji layer, 3D title / code / strip → [V164Smart.Edit], zoom → punch,
 *     B-roll → pre-downloaded insert, captions → pages. [ProEngine.prepare] / EditRunner export it like any edit.
 *  3. [audit]: every timeline item must be found again in what the renderer gets — the export fails loud otherwise
 *     (the v1.64 class of bug, "planned but never painted", cannot ship silently).
 */
object V165Compile {
    data class Seg(val clipId: Int, val path: String, val inMs: Long, val outMs: Long, val speed: Float, val volume: Float, val mute: Boolean,
                   val rotate: Int, val fit: String, val filter: String, val kenBurns: Boolean, val photo: Boolean,
                   val transIn: String, val transOut: String, val t: Long, val len: Long)

    fun segments(p: TlProject): List<Seg> {
        var t = 0L
        return p.clips.mapIndexed { i, c ->
            val prev = if (i > 0) p.clips[i - 1].trans else "none"
            val out = if (i < p.clips.size - 1) c.trans else "none"
            Seg(c.id, c.path, c.inMs, c.outMs, c.speed, if (c.mute) 0f else c.volume, c.mute, c.rotate, c.fit, c.filter, c.kenBurns, c.photo, prev, out, t, c.len).also { t += c.len }
        }
    }

    /** The clip + its source ms playing at timeline [t] (null outside). */
    fun srcAt(p: TlProject, t: Long): Pair<TlClip, Long>? {
        if (p.clips.isEmpty()) return null
        val i = p.clipAt(t); val c = p.clips[i]
        return c to (c.inMs + ((t - p.clipStart(i)) * c.speed).roundToLong()).coerceIn(c.inMs, c.outMs)
    }

    // ------------------------------------------------------------------ transitions + Ken-Burns (one function: bake AND preview)
    /** Camera of a clip at [rel] ms into it (length [len]): scale, dx, dy (fraction of the frame), alpha (dip to black). */
    data class Look(val scale: Float, val dx: Float, val dy: Float, val alpha: Float)
    fun look(s: Seg, rel: Long): Look {
        var sc = 1f; var dx = 0f; var dy = 0f; var a = 1f
        if (s.kenBurns && s.len > 0) sc *= 1f + 0.12f * (rel.toFloat() / s.len).coerceIn(0f, 1f)
        val tm = min(V165.TRANS_MS, s.len / 3)
        fun ease(x: Float): Float { val c = x.coerceIn(0f, 1f); return c * c * (3 - 2 * c) }
        if (tm > 0 && rel < tm && s.transIn != "none") {
            val u = 1f - ease(rel.toFloat() / tm)   // 1 → 0 at the start of the clip
            when (s.transIn) { "fade" -> a *= 1f - u; "slide" -> dx += u; "zoom" -> sc *= 1f + 0.35f * u; "whip" -> dx += 0.6f * u * u }
        }
        val left = s.len - rel
        if (tm > 0 && left < tm && s.transOut != "none") {
            val u = 1f - ease(left.toFloat() / tm)   // 0 → 1 at the end
            when (s.transOut) { "fade" -> a *= 1f - u; "slide" -> dx -= u; "zoom" -> sc *= 1f + 0.35f * u; "whip" -> dx -= 0.6f * u * u }
        }
        return Look(sc, dx, dy, a)
    }

    /** colour matrix (4x5, Android ColorMatrix layout) of a filter preset — preview AND bake use this. */
    fun filterMatrix(f: String): FloatArray? = when (f) {
        "warm" -> floatArrayOf(1.10f, 0f, 0f, 0f, 8f, 0f, 1.02f, 0f, 0f, 0f, 0f, 0f, 0.88f, 0f, -6f, 0f, 0f, 0f, 1f, 0f)
        "cool" -> floatArrayOf(0.92f, 0f, 0f, 0f, -4f, 0f, 1.0f, 0f, 0f, 2f, 0f, 0f, 1.12f, 0f, 10f, 0f, 0f, 0f, 1f, 0f)
        "vivid" -> { val s = 1.35f; val lr = 0.2126f * (1 - s); val lg = 0.7152f * (1 - s); val lb = 0.0722f * (1 - s)
            floatArrayOf(lr + s, lg, lb, 0f, 0f, lr, lg + s, lb, 0f, 0f, lr, lg, lb + s, 0f, 0f, 0f, 0f, 0f, 1f, 0f) }
        "bw" -> floatArrayOf(0.2126f, 0.7152f, 0.0722f, 0f, 0f, 0.2126f, 0.7152f, 0.0722f, 0f, 0f, 0.2126f, 0.7152f, 0.0722f, 0f, 0f, 0f, 0f, 0f, 1f, 0f)
        "teal" -> floatArrayOf(1.08f, 0f, 0f, 0f, 6f, 0f, 1.0f, 0.06f, 0f, 0f, 0f, 0.10f, 1.02f, 0f, 4f, 0f, 0f, 0f, 1f, 0f)   // teal & orange
        else -> null
    }

    // ------------------------------------------------------------------ overlay project
    const val SMART_ID0 = 0   // smart items keep their timeline id in Title / Code / Strip text keys via [keyOf]

    fun textLayer(i: TlItem): TextLayer = TextLayer(i.id, i.text, i.t, i.dur, i.x, i.y, i.size, i.color, emoji = i.kind == TlItem.STICKER, t = i.t,
        font = if (i.kind == TlItem.STICKER) "" else i.font, stroke = i.stroke, shadow = i.shadow, animIn = i.animIn, animOut = i.animOut)

    /**
     * The FRIDAY project for the joined main track. [o] = the look (caption style, colours, grade, shadow) — from the Smart Edit
     * job the project came from, else Creator Reel. [masks] = his person mask for 3D titles, by TIMELINE ms (remapped to the source).
     */
    fun edl(p: TlProject, o0: ProOptions, face: NBox?, maskDir: String = "", maskSrc: List<LongArray> = emptyList(), shadowOn: Boolean = false): ProEdl {
        val dur = max(1L, p.duration)
        val o = o0.copy(speed = 1f, smartPro = false, smartPlan = null, studio = null, hookText = null, timeline = o0.timeline)
        val keep = listOf(Span(0, dur))
        val map = ProMap(keep, 1f)
        val layout = ProBuilder.layout(face, o)
        val texts = p.items.filter { it.kind == TlItem.TEXT || it.kind == TlItem.STICKER }.map { textLayer(it) }
        val titles = p.items.filter { it.kind == TlItem.TITLE }.map { V164Smart.Title(it.t, it.dur, it.text, it.colorName.ifBlank { "yellow" }) }
        val codes = p.items.filter { it.kind == TlItem.CODE }.map { V164Smart.CodeWin(it.t, it.dur, it.title, it.lang, it.code, V164Smart.Place.code(face, layout.capY, it.code.lines().size)) }
        val strips = p.items.filter { it.kind == TlItem.STRIP }.map { V164Smart.Strip(it.t, it.dur, it.text, it.colorName.ifBlank { "teal" }, V164Smart.Place.strip(face, layout.capY)) }
        val smart = if (titles.isEmpty() && codes.isEmpty() && strips.isEmpty()) null
            else V164Smart.Edit(titles, codes, strips, emptyList(), null, V164Smart.Place.title(face), maskDir = maskDir, maskSrc = maskSrc)
        val broll = p.items.filter { it.kind == BROLL }.map { BrollSlot(it.t, it.dur, V164Smart.PREFIX + it.text, "full") }
        val punches = p.items.filter { it.kind == TlItem.ZOOM }.map { it.t }.sorted()
        val pages = if (p.captionsOn) p.captions.filter { it.s < dur } else emptyList()
        val sfx = p.items.filter { it.kind == TlItem.TITLE || it.kind == TlItem.STICKER }.map { SfxCue(it.t, "pop", -14f) } +
            segments(p).filter { it.transIn != "none" }.map { SfxCue(max(0L, it.t - 120), if (it.transIn == "whip") "whip" else "whoosh", -12f) }
        return ProEdl(dur, keep, 1f, dur, null, dur, pages, null, listOf(Shot(0, dur, 1f)), punches, emptyList(), emptyList(), broll,
            emptyList(), if (o.sfx) sfx.sortedBy { it.t } else emptyList(), layout, face, o, null, layers = texts, shadow = shadowOn, smart = smart)
    }
    const val BROLL = TlItem.BROLL

    /** maps a TIMELINE ms to the source ms of the person-mask files (only clips cut from [source]); -1 = no mask there. */
    fun maskSrc(p: TlProject, source: String): List<LongArray> {
        val out = ArrayList<LongArray>()
        for (s in segments(p)) if (s.path == source && !s.photo) out.add(longArrayOf(s.t, s.t + s.len, s.inMs, (s.speed * 1000).toLong()))
        return out
    }
    fun maskTime(m: List<LongArray>, t: Long): Long { for (r in m) if (t >= r[0] && t < r[1]) return r[2] + (t - r[0]) * r[3] / 1000; return -1 }

    // ------------------------------------------------------------------ audit: nothing planned is lost on the way
    fun audit(p: TlProject, segs: List<Seg>, e: ProEdl, mixed: Set<Int>): List<String> {
        val miss = ArrayList<String>()
        for (c in p.clips) if (segs.none { it.clipId == c.id && it.inMs == c.inMs && it.outMs == c.outMs }) miss.add("clip ${c.id}")
        val sm = e.smart
        for (i in p.items) {
            val ok = when (i.kind) {
                TlItem.TEXT, TlItem.STICKER -> e.layers.any { it.id == i.id && it.t == i.t && it.dur == i.dur && it.text == i.text }
                TlItem.TITLE -> sm?.titles?.any { it.t == i.t && it.dur == i.dur && it.text == i.text } == true
                TlItem.CODE -> sm?.codes?.any { it.t == i.t && it.dur == i.dur && it.code == i.code } == true
                TlItem.STRIP -> sm?.strips?.any { it.t == i.t && it.dur == i.dur && it.text == i.text } == true
                TlItem.ZOOM -> i.t in e.punches
                BROLL -> e.broll.any { it.t == i.t && it.dur == i.dur && it.query == V164Smart.PREFIX + i.text }
                else -> false
            }
            if (!ok) miss.add("${i.kind} ${i.id}")
        }
        for (a in p.audio) if (a.id !in mixed) miss.add("audio ${a.id}")
        if (p.captionsOn && p.captions.count { it.s < max(1L, p.duration) } != e.pages.size) miss.add("captions")
        return miss
    }

    /** Smart Edit result → a timeline project (each kept span = a main clip; every smart layer = an item he can move / trim / delete / edit). */
    fun fromEdit(source: String, e: ProEdl): TlProject {
        var id = 1
        val clips = e.keep.map { k -> TlClip(id++, source, k.s, k.e, max(e.sourceMs, k.e), speed = e.speed) }
        val items = ArrayList<TlItem>()
        e.smart?.let { s ->
            s.titles.forEach { items.add(TlItem(id++, TlItem.TITLE, it.t, it.dur, it.text, colorName = it.color)) }
            s.codes.forEach { items.add(TlItem(id++, TlItem.CODE, it.t, it.dur, it.title, code = it.code, lang = it.lang, title = it.title)) }
            s.strips.forEach { items.add(TlItem(id++, TlItem.STRIP, it.t, it.dur, it.text, colorName = it.color)) }
            s.emojis.forEach { items.add(TlItem(id++, TlItem.STICKER, it.t, V164Smart.EMOJI_MS, it.emoji, it.x, it.y, 0.10f)) }
        }
        e.stickers.forEach { items.add(TlItem(id++, TlItem.STICKER, it.t, it.dur, it.icon, it.x, it.y, it.size)) }
        e.layers.filter { !V148CodeCard.isCode(it) }.forEach { items.add(TlItem(id++, if (it.emoji) TlItem.STICKER else TlItem.TEXT, it.t, it.dur, it.text, it.x, it.y, it.size, if (it.color == 0) -1 else it.color)) }
        e.hook?.let { h -> items.add(TlItem(id++, TlItem.TEXT, h.s, h.e - h.s, h.text, 0.5f, e.layout.hookY, 0.075f, V165.COLORS[5], font = "anton")) }
        e.punches.forEach { items.add(TlItem(id++, TlItem.ZOOM, it, 450, "🔍")) }
        e.broll.filter { it.query.startsWith(V164Smart.PREFIX) }.forEach { items.add(TlItem(id++, BROLL, it.t, it.dur, it.query.removePrefix(V164Smart.PREFIX))) }
        return TlProject(clips, items.sortedBy { it.t }, emptyList(), e.pages, true, "9:16", source, id, "Smart Edit", e.smart?.maskDir ?: "")
    }
}
