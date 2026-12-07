package com.nishant.jarvis

import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** v1.12 Studio: a text or emoji layer the user placed on the preview. [srcT] = source ms (survives cut edits), [t] = edit ms. */
data class TextLayer(val id: Int, val text: String, val srcT: Long, val dur: Long, val x: Float, val y: Float, val size: Float,
                     val color: Int, val emoji: Boolean = false, val t: Long = 0,
                     /** v1.65 timeline text: font (poppins | anton | montserrat | bangers; "" = the v1.12 look), outline, shadow, in / out animation */
                     val font: String = "", val stroke: Boolean = true, val shadow: Boolean = true, val animIn: String = "", val animOut: String = "")

/** v1.12: YouTube subscribe end card: real channel avatar + handle, SUBSCRIBE -> SUBSCRIBED + bell. */
data class EndCard(val s: Long, val e: Long, val handle: String) {
    val tapAt: Long get() = s + (e - s) * 45 / 100
    companion object {
        /** Display name on the card: his two channels by name, else the handle without '@'. */
        fun nameFor(handle: String): String = when (handle.trim().lowercase().trim('@')) {
            "phonetocode" -> "Phone to Code"; "phone2codee", "phone2code" -> "Phone 2 Code"; else -> handle.trim().trim('@')
        }
    }
}

/**
 * v1.12 Studio edits, layered over FRIDAY's automatic plan (ProBuilder) so "Auto Edit" can run again without losing them.
 * Items are keyed by SOURCE time in 100 ms units (map.toSrc(t) / 100), so a caption fix survives a cut change elsewhere.
 * Pure Kotlin + org.json (V112StudioTest).
 */
data class StudioEdits(
    val capText: Map<Long, String> = emptyMap(),
    val capHidden: Set<Long> = emptySet(),
    val hidden: Set<String> = emptySet(),
    val addSfx: List<Pair<Long, String>> = emptyList(),
    val layers: List<TextLayer> = emptyList(),
    val moved: Map<String, Pair<Float, Float>> = emptyMap(),
    val clipGain: List<Pair<Span, Float>> = emptyList(),
    val duck: Boolean = true,
    val endCard: Boolean = true,
    val beatFill: Boolean = true,
    /** split points (source ms) the user added on the video lane; only the Studio uses them (clip boundaries). */
    val splits: List<Long> = emptyList(),
    /** v1.32: the user switched the subscribe end card on himself (Creator Reel shows it only then). */
    val endCardPicked: Boolean = false,
    /** v1.48 Edit Studio: his edits to FRIDAY's Auto Edit v2 items + his own stickers / code cards / zooms / voice level. */
    val v148: V148Edits = V148Edits(),
) {
    fun toJson(): JSONObject {
        val o = JSONObject()
        o.put("cap", JSONObject().apply { capText.forEach { (k, v) -> put(k.toString(), v) } })
        o.put("capH", JSONArray(capHidden.toList()))
        o.put("hid", JSONArray(hidden.toList()))
        o.put("sfx", JSONArray().apply { addSfx.forEach { put(JSONArray().put(it.first).put(it.second)) } })
        o.put("lay", JSONArray().apply { layers.forEach { l -> put(JSONObject().put("id", l.id).put("tx", l.text).put("s", l.srcT).put("d", l.dur).put("x", l.x.toDouble())
            .put("y", l.y.toDouble()).put("z", l.size.toDouble()).put("c", l.color).put("e", l.emoji)) } })
        o.put("mv", JSONObject().apply { moved.forEach { (k, v) -> put(k, JSONArray().put(v.first.toDouble()).put(v.second.toDouble())) } })
        o.put("gain", JSONArray().apply { clipGain.forEach { put(JSONArray().put(it.first.s).put(it.first.e).put(it.second.toDouble())) } })
        o.put("duck", duck).put("end", endCard).put("beat", beatFill).put("split", JSONArray(splits)).put("endp", endCardPicked)
        if (v148 != V148Edits()) o.put("v148", v148.toJson())
        return o
    }

    fun encode(): String = toJson().toString()
    val isEmpty: Boolean get() = this == StudioEdits()
    fun nextId() = (layers.maxOfOrNull { it.id } ?: 0) + 1

    companion object {
        fun decode(s: String?): StudioEdits = try { if (s.isNullOrBlank()) StudioEdits() else fromJson(JSONObject(s)) } catch (_: Exception) { StudioEdits() }

        fun fromJson(o: JSONObject): StudioEdits {
            val cap = HashMap<Long, String>(); o.optJSONObject("cap")?.let { c -> c.keys().forEach { k -> k.toLongOrNull()?.let { cap[it] = c.optString(k) } } }
            val capH = HashSet<Long>(); o.optJSONArray("capH")?.let { a -> for (i in 0 until a.length()) capH.add(a.optLong(i)) }
            val hid = HashSet<String>(); o.optJSONArray("hid")?.let { a -> for (i in 0 until a.length()) hid.add(a.optString(i)) }
            val sfx = ArrayList<Pair<Long, String>>(); o.optJSONArray("sfx")?.let { a -> for (i in 0 until a.length()) a.optJSONArray(i)?.let { sfx.add(it.optLong(0) to it.optString(1)) } }
            val lay = ArrayList<TextLayer>(); o.optJSONArray("lay")?.let { a -> for (i in 0 until a.length()) a.optJSONObject(i)?.let { l ->
                lay.add(TextLayer(l.optInt("id"), l.optString("tx"), l.optLong("s"), l.optLong("d", 2000), l.optDouble("x", 0.5).toFloat(), l.optDouble("y", 0.3).toFloat(),
                    l.optDouble("z", 0.09).toFloat(), l.optInt("c", -1), l.optBoolean("e"))) } }
            val mv = HashMap<String, Pair<Float, Float>>(); o.optJSONObject("mv")?.let { m -> m.keys().forEach { k -> m.optJSONArray(k)?.let { mv[k] = it.optDouble(0).toFloat() to it.optDouble(1).toFloat() } } }
            val gain = ArrayList<Pair<Span, Float>>(); o.optJSONArray("gain")?.let { a -> for (i in 0 until a.length()) a.optJSONArray(i)?.let { gain.add(Span(it.optLong(0), it.optLong(1)) to it.optDouble(2).toFloat()) } }
            val spl = ArrayList<Long>(); o.optJSONArray("split")?.let { a -> for (i in 0 until a.length()) spl.add(a.optLong(i)) }
            return StudioEdits(cap, capH, hid, sfx, lay, mv, gain, o.optBoolean("duck", true), o.optBoolean("end", true), o.optBoolean("beat", true), spl, o.optBoolean("endp", false),
                V148Edits.fromJson(o.optJSONObject("v148")))
        }
    }
}

object Studio {
    const val END_MS = 2400L
    /** The palette from his logo: teal, orange, yellows, white. */
    val PALETTE = intArrayOf(0xFFFFFFFF.toInt(), 0xFFFDE500.toInt(), 0xFFFCC565.toInt(), 0xFFFA963D.toInt(), 0xFF04717F.toInt(), 0xFF0A343F.toInt())

    fun key(map: ProMap, out: Long): Long = map.toSrc(out) / 100
    fun pageKey(map: ProMap, p: CapPage) = key(map, p.s)
    fun cardKey(map: ProMap, c: Card) = "card:" + key(map, c.t)
    fun stickerKey(map: ProMap, s: Sticker) = "sticker:" + key(map, s.t)
    fun brollKey(map: ProMap, b: BrollSlot) = "broll:" + key(map, b.t)
    fun sfxKey(map: ProMap, c: SfxCue) = "sfx:" + key(map, c.t) + ":" + c.name

    /** Replaces a caption page's words with [text], spreading the page's time over the new words by length. */
    fun retext(p: CapPage, text: String): CapPage {
        val toks = text.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (toks.isEmpty()) return p
        val emph = p.words.filter { it.emph }.map { Transcript.norm(it.text) }.toSet()
        val s0 = p.words.firstOrNull()?.s ?: p.s
        val e0 = p.words.lastOrNull()?.e ?: p.e
        val total = toks.sumOf { it.length + 2 }.toFloat()
        var acc = 0f
        val words = toks.mapIndexed { i, w ->
            val a = s0 + ((e0 - s0) * acc / total).toLong(); acc += w.length + 2
            val b = s0 + ((e0 - s0) * acc / total).toLong()
            CapWord(w, a, max(a + 40, b), Transcript.norm(w) in emph || (emph.isEmpty() && i == toks.indices.maxByOrNull { toks[it].length }))
        }
        return p.copy(words = words, bigFrom = p.bigFrom.coerceIn(0, words.size - 1))
    }

    /** Visual events (edit ms) the viewer sees change: punches, cards, B-roll, stickers, scenes, layers, transitions. */
    fun visualEvents(e: ProEdl): List<Long> {
        val ev = ArrayList<Long>()
        ev.addAll(e.punches); e.cards.forEach { ev.add(it.t) }; e.broll.forEach { ev.add(it.t); ev.add(it.t + it.dur) }
        e.stickers.forEach { ev.add(it.t) }; e.transitions.forEach { ev.add(it.t) }; e.layers.forEach { ev.add(it.t) }
        e.focus?.scenes?.forEach { ev.add(it.s) }; e.shots.forEach { ev.add(it.s) }
        e.hook?.let { ev.add(it.s); ev.add(it.e) }
        e.endCard?.let { ev.add(it.s) }
        return ev.filter { it in 0..e.mainMs }.distinct().sorted()
    }

    /** Longest stretch with no visual change (ms) — the recipe wants one every 2-4 s. */
    fun maxGap(e: ProEdl): Long { val ev = listOf(0L) + visualEvents(e) + listOf(e.mainMs); return ev.zipWithNext { a, b -> b - a }.maxOrNull() ?: e.mainMs }

    /** Adds punch-ins (snapped to a word onset) wherever nothing changes for > 4 s, so there is a beat every 2-4 s. */
    fun fillBeats(e: ProEdl): Pair<List<Long>, List<SfxCue>> {
        val punches = ArrayList(e.punches); val cues = ArrayList<SfxCue>()
        val onsets = e.pages.flatMap { p -> p.words.map { it.s } }.sorted()
        var guard = 0
        while (guard++ < 40) {
            val ev = (listOf(0L) + visualEvents(e.copy(punches = punches)) + listOf(e.mainMs)).distinct().sorted()
            var best = -1; var bestGap = 0L
            for (i in 0 until ev.size - 1) { val g = ev[i + 1] - ev[i]; if (g > bestGap) { bestGap = g; best = i } }
            if (best < 0 || bestGap <= 4000) break
            val a = ev[best]; val b = ev[best + 1]
            var t = (a + b) / 2
            onsets.minByOrNull { abs(it - t) }?.takeIf { abs(it - t) < 700 && it - a > 1200 && b - it > 1200 }?.let { t = it }
            punches.add(t); cues.add(SfxCue(max(0, t - 60), "swoosh", -17f))
        }
        return punches.sorted() to cues
    }

    /** FRIDAY's plan + the user's Studio edits = what gets painted / mixed / exported. */
    fun apply(e0: ProEdl, ed: StudioEdits, handle: String = "@phonetocode"): ProEdl {
        val map = e0.map
        var pages = e0.pages.filter { pageKey(map, it) !in ed.capHidden }.map { p -> ed.capText[pageKey(map, p)]?.let { retext(p, it) } ?: p }
        val cards0 = e0.cards.filter { cardKey(map, it) !in ed.hidden }
        val stickers = e0.stickers.filter { stickerKey(map, it) !in ed.hidden }.map { s -> ed.moved[stickerKey(map, s)]?.let { s.copy(x = it.first, y = it.second) } ?: s }
        val broll = e0.broll.filter { brollKey(map, it) !in ed.hidden }
        val sfx = ArrayList(e0.sfx.filter { sfxKey(map, it) !in ed.hidden })
        for ((src, name) in ed.addSfx) if (map.isKept(src)) sfx.add(SfxCue(map.toOut(src), name, -12f))
        val layers = ed.layers.map { it.copy(t = map.toOut(it.srcT).coerceIn(0, max(0, e0.mainMs - 300))) }
        // end card replaces the Instagram-style "Comment / Follow" CTA with his YouTube subscribe card
        var cards = cards0
        var end: EndCard? = null
        // v1.32: the Creator Reel default has no subscribe card unless he turned it on (Studio switch)
        if (ed.endCard && e0.mainMs > 6000 && (!CreatorReel.isOn(e0.opt) || ed.endCardPicked)) {
            val cta = cards0.lastOrNull { it.kind == "cta" }
            val s = cta?.t ?: max(e0.mainMs - END_MS, (e0.hook?.e ?: 0) + 1000)
            val ee = min(e0.mainMs, max(s + 1800, cta?.let { it.t + it.dur } ?: e0.mainMs))
            end = EndCard(s, ee, handle.ifBlank { "@phonetocode" })
            cards = cards0.filter { it.kind != "cta" && (it.t + it.dur <= s || it.t >= ee) }
            sfx.removeAll { it.name == "click" && it.t in s..ee }
            sfx.add(SfxCue(end.tapAt, "click", -9f)); sfx.add(SfxCue(end.tapAt + 170, "ding", -12f)); sfx.add(SfxCue(max(0, s - 80), "whoosh", -13f))
            pages = pages   // captions keep running under the card (it sits above them)
        }
        val gains = if (ed.clipGain.isEmpty()) null else FloatArray(e0.keep.size) { i -> val m = (e0.keep[i].s + e0.keep[i].e) / 2; ed.clipGain.lastOrNull { m >= it.first.s && m < it.first.e }?.second ?: 0f }
        var out = e0.copy(pages = pages, cards = cards, stickers = stickers, broll = broll, layers = layers, keepGainDb = gains, endCard = end)
        if (ed.beatFill && e0.opt.zoom > 0f && !CreatorReel.isOn(e0.opt)) { val (p, c) = fillBeats(out); sfx.addAll(c); out = out.copy(punches = p) }
        return out.copy(sfx = sfx.sortedBy { it.t })
    }

    fun forJob(e0: ProEdl): ProEdl = try { apply(e0, StudioEdits.decode(e0.opt.studio), Prefs.channelHandle) } catch (_: Throwable) { e0 }
}
