package com.nishant.jarvis

import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToLong

/**
 * v1.65 Timeline editor ("capcut jaise editor bna de app mai timeline wala editor") — the pure-Kotlin project model.
 *
 * One project = the main track (clips from his gallery, in order, each with its own trim / speed / volume / mute / rotate /
 * fit / filter / Ken-Burns and the transition INTO the next clip) + overlay tracks in TIMELINE time (text, sticker/emoji,
 * smart layers = 3D title / code window / strip, zoom beats) + audio items (music from his phone, his voice-over) + the
 * captions Smart Edit made. Every edit is a pure function on [TlProject] (undo = the previous value), the JSON round-trips
 * exactly, and [V165Compile] turns it into the ONE render the export runs (V165RenderTest proves every item reaches it).
 */
object V165 {
    const val MIN_CLIP = 300L          // a clip never trims below 0.3 s
    const val MIN_ITEM = 200L
    val TRANSITIONS = listOf("none", "fade", "slide", "zoom", "whip")
    val FILTERS = listOf("none", "warm", "cool", "vivid", "bw", "teal")
    val FONTS = listOf("poppins", "anton", "montserrat", "bangers")
    val ANIMS = listOf("none", "pop", "slide", "typewriter")
    /** his palette */
    val COLORS = listOf(0xFFFFFFFF.toInt(), 0xFF0A343F.toInt(), 0xFF04717F.toInt(), 0xFFFA963D.toInt(), 0xFFFCC565.toInt(), 0xFFFDE500.toInt(), 0xFF000000.toInt())
    const val TRANS_MS = 350L
}

data class TlClip(
    val id: Int, val path: String, val inMs: Long, val outMs: Long, val srcMs: Long,
    val speed: Float = 1f, val volume: Float = 1f, val mute: Boolean = false,
    val rotate: Int = 0, val fit: String = "crop", val filter: String = "none", val kenBurns: Boolean = false,
    val photo: Boolean = false,
    /** transition INTO the next clip */
    val trans: String = "none",
) { val len: Long get() = ((outMs - inMs) / speed).roundToLong() }

/** every overlay item: [kind] text | sticker | title3d | code | strip | zoom; t/dur in timeline ms; x,y = centre (0..1). */
data class TlItem(
    val id: Int, val kind: String, val t: Long, val dur: Long, val text: String = "",
    val x: Float = 0.5f, val y: Float = 0.5f, val size: Float = 0.06f, val color: Int = 0xFFFFFFFF.toInt(),
    val font: String = "poppins", val stroke: Boolean = true, val shadow: Boolean = true,
    val animIn: String = "pop", val animOut: String = "none",
    /** code window */
    val code: String = "", val lang: String = "", val title: String = "",
    val colorName: String = "",
) {
    companion object {
        const val TEXT = "text"; const val STICKER = "sticker"; const val TITLE = "title3d"; const val CODE = "code"; const val STRIP = "strip"; const val ZOOM = "zoom"
        const val BROLL = "broll"
        val KINDS = listOf(TEXT, STICKER, TITLE, CODE, STRIP, ZOOM, BROLL)
        /** track (row) each kind sits on: 1 text, 2 sticker / emoji / zoom, 3 smart layers + B-roll */
        fun track(kind: String) = when (kind) { TEXT -> 1; STICKER, ZOOM -> 2; else -> 3 }
    }
}

data class TlAudio(val id: Int, val path: String, val label: String, val t: Long, val inMs: Long, val dur: Long,
                   val volume: Float = 0.6f, val fadeIn: Long = 500, val fadeOut: Long = 800, val kind: String = "music")

data class TlProject(
    val clips: List<TlClip> = emptyList(),
    val items: List<TlItem> = emptyList(),
    val audio: List<TlAudio> = emptyList(),
    /** Smart Edit's captions (timeline ms) — editable text, on/off */
    val captions: List<CapPage> = emptyList(),
    val captionsOn: Boolean = true,
    val aspect: String = "9:16",
    /** the job this came from (Smart Edit result) — its caption style / grade / shadow carry on */
    val fromJob: String = "",
    val nextId: Int = 1,
    val name: String = "",
    /** Smart Edit's person masks (3D titles behind his head), keyed by [fromJob]'s source ms */
    val maskDir: String = "",
) {
    val duration: Long get() = clips.sumOf { it.len }
    fun clipStart(i: Int): Long = clips.take(i).sumOf { it.len }
    fun clipAt(t: Long): Int { var acc = 0L; for ((i, c) in clips.withIndex()) { if (t < acc + c.len) return i; acc += c.len }; return max(0, clips.size - 1) }
    fun itemCount() = clips.size + items.size + audio.size + (if (captionsOn) captions.size else 0)
}

/** Edits: pure functions (the Studio wraps each in undo). */
object TlOps {
    private fun TlProject.withId(): Pair<Int, TlProject> = nextId to copy(nextId = nextId + 1)

    fun addClip(p: TlProject, path: String, srcMs: Long, photo: Boolean = false): TlProject {
        val (id, q) = p.withId()
        val len = if (photo) 3000L else srcMs
        return q.copy(clips = q.clips + TlClip(id, path, 0, max(V165.MIN_CLIP, len), max(len, V165.MIN_CLIP), photo = photo, kenBurns = photo))
    }

    /** Split the clip under the playhead at [t] (timeline ms); nothing when too close to an edge. */
    fun split(p: TlProject, t: Long): TlProject {
        if (p.clips.isEmpty()) return p
        val i = p.clipAt(t); val c = p.clips[i]
        val rel = t - p.clipStart(i)
        val at = c.inMs + (rel * c.speed).roundToLong()
        if (at - c.inMs < V165.MIN_CLIP || c.outMs - at < V165.MIN_CLIP) return p
        val (id, q) = p.withId()
        val a = c.copy(outMs = at, trans = "none"); val b = c.copy(id = id, inMs = at)
        return q.copy(clips = q.clips.toMutableList().apply { this[i] = a; add(i + 1, b) })
    }

    /** Drag-handle trim: new in/out in SOURCE ms, clamped to the source and the minimum. Items after it keep their timeline place. */
    fun trim(p: TlProject, id: Int, inMs: Long, outMs: Long): TlProject = p.copy(clips = p.clips.map { c ->
        if (c.id != id) c else {
            val i = inMs.coerceIn(0L, max(0L, c.srcMs - V165.MIN_CLIP))
            val o = outMs.coerceIn(i + V165.MIN_CLIP, c.srcMs)
            c.copy(inMs = i, outMs = o)
        } })

    fun deleteClip(p: TlProject, id: Int): TlProject = p.copy(clips = p.clips.filter { it.id != id })
    fun duplicateClip(p: TlProject, id: Int): TlProject {
        val i = p.clips.indexOfFirst { it.id == id }; if (i < 0) return p
        val (nid, q) = p.withId()
        return q.copy(clips = q.clips.toMutableList().apply { add(i + 1, this[i].copy(id = nid)) })
    }
    /** long-press drag reorder */
    fun move(p: TlProject, from: Int, to: Int): TlProject {
        if (from !in p.clips.indices) return p
        val l = p.clips.toMutableList(); val c = l.removeAt(from); l.add(to.coerceIn(0, l.size), c)
        return p.copy(clips = l)
    }
    fun clip(p: TlProject, id: Int, f: (TlClip) -> TlClip): TlProject = p.copy(clips = p.clips.map { if (it.id == id) f(it) else it })
    fun speed(p: TlProject, id: Int, s: Float) = clip(p, id) { it.copy(speed = s.coerceIn(0.5f, 2f)) }
    fun volume(p: TlProject, id: Int, v: Float) = clip(p, id) { it.copy(volume = v.coerceIn(0f, 2f)) }
    fun mute(p: TlProject, id: Int, m: Boolean) = clip(p, id) { it.copy(mute = m) }
    fun rotate(p: TlProject, id: Int) = clip(p, id) { it.copy(rotate = (it.rotate + 90) % 360) }
    fun fit(p: TlProject, id: Int, f: String) = clip(p, id) { it.copy(fit = if (f == "fit") "fit" else "crop") }
    fun filter(p: TlProject, id: Int, f: String) = clip(p, id) { it.copy(filter = if (f in V165.FILTERS) f else "none") }
    fun kenBurns(p: TlProject, id: Int, on: Boolean) = clip(p, id) { it.copy(kenBurns = on) }
    fun transition(p: TlProject, id: Int, k: String) = clip(p, id) { it.copy(trans = if (k in V165.TRANSITIONS) k else "none") }

    // ---------------------------------------------------------------- overlay items
    fun addItem(p: TlProject, item: TlItem): TlProject { val (id, q) = p.withId(); return q.copy(items = q.items + item.copy(id = id, dur = max(V165.MIN_ITEM, item.dur))) }
    fun addText(p: TlProject, text: String, t: Long) = addItem(p, TlItem(0, TlItem.TEXT, t, 2500, text, 0.5f, 0.45f, 0.07f, V165.COLORS[5], animIn = "pop"))
    fun addSticker(p: TlProject, emoji: String, t: Long) = addItem(p, TlItem(0, TlItem.STICKER, t, 1500, emoji, 0.78f, 0.4f, 0.11f, animIn = "pop"))
    fun item(p: TlProject, id: Int, f: (TlItem) -> TlItem): TlProject = p.copy(items = p.items.map { if (it.id == id) f(it) else it })
    /** drag on the timeline: new start (clamped inside the project) */
    fun moveItem(p: TlProject, id: Int, t: Long): TlProject = item(p, id) { it.copy(t = t.coerceIn(0L, max(0L, p.duration - it.dur))) }
    /** handle trim of an item: new start / end in timeline ms */
    fun trimItem(p: TlProject, id: Int, s: Long, e: Long): TlProject = item(p, id) { val a = s.coerceIn(0L, max(0L, p.duration - V165.MIN_ITEM)); it.copy(t = a, dur = (e.coerceAtMost(p.duration) - a).coerceAtLeast(V165.MIN_ITEM)) }
    fun deleteItem(p: TlProject, id: Int): TlProject = p.copy(items = p.items.filter { it.id != id }, audio = p.audio.filter { it.id != id })
    fun duplicateItem(p: TlProject, id: Int): TlProject {
        val it0 = p.items.firstOrNull { it.id == id } ?: return p
        return addItem(p, it0.copy(t = min(it0.t + it0.dur + 200, max(0L, p.duration - it0.dur))))
    }
    fun text(p: TlProject, id: Int, s: String) = item(p, id) { it.copy(text = s) }
    /** drag on the preview: centre position, kept on screen */
    fun position(p: TlProject, id: Int, x: Float, y: Float) = item(p, id) { it.copy(x = x.coerceIn(0.06f, 0.94f), y = y.coerceIn(0.05f, 0.95f)) }

    // ---------------------------------------------------------------- audio
    fun addAudio(p: TlProject, path: String, label: String, srcMs: Long, t: Long, kind: String = "music"): TlProject {
        val (id, q) = p.withId()
        val dur = if (kind == "music") min(srcMs, max(1000L, q.duration - t)) else srcMs
        return q.copy(audio = q.audio + TlAudio(id, path, label, t, 0, max(500L, dur), if (kind == "music") 0.35f else 1f, kind = kind))
    }
    fun audio(p: TlProject, id: Int, f: (TlAudio) -> TlAudio): TlProject = p.copy(audio = p.audio.map { if (it.id == id) f(it) else it })
}

/** Undo / Redo: whole-project snapshots (immutable values, cheap). */
class TlHistory(start: TlProject, private val max: Int = 60) {
    private val undo = ArrayDeque<TlProject>(); private val redo = ArrayDeque<TlProject>()
    var now: TlProject = start; private set
    fun apply(f: (TlProject) -> TlProject): TlProject {
        val n = f(now); if (n == now) return now
        undo.addLast(now); if (undo.size > max) undo.removeFirst(); redo.clear(); now = n; return now
    }
    fun undo(): Boolean { val p = undo.removeLastOrNull() ?: return false; redo.addLast(now); now = p; return true }
    fun redo(): Boolean { val p = redo.removeLastOrNull() ?: return false; undo.addLast(now); now = p; return true }
    val canUndo get() = undo.isNotEmpty()
    val canRedo get() = redo.isNotEmpty()
}

/** Exact JSON round trip (autosave + resume). */
object TlJson {
    fun write(p: TlProject): String {
        val o = JSONObject().put("v", 1).put("aspect", p.aspect).put("from", p.fromJob).put("next", p.nextId).put("name", p.name).put("capOn", p.captionsOn).put("mask", p.maskDir)
        o.put("clips", JSONArray().apply { p.clips.forEach { c -> put(JSONObject().put("id", c.id).put("path", c.path).put("in", c.inMs).put("out", c.outMs).put("src", c.srcMs)
            .put("speed", c.speed.toDouble()).put("vol", c.volume.toDouble()).put("mute", c.mute).put("rot", c.rotate).put("fit", c.fit).put("filter", c.filter)
            .put("kb", c.kenBurns).put("photo", c.photo).put("trans", c.trans)) } })
        o.put("items", JSONArray().apply { p.items.forEach { i -> put(JSONObject().put("id", i.id).put("kind", i.kind).put("t", i.t).put("dur", i.dur).put("text", i.text)
            .put("x", i.x.toDouble()).put("y", i.y.toDouble()).put("size", i.size.toDouble()).put("color", i.color).put("font", i.font).put("stroke", i.stroke)
            .put("shadow", i.shadow).put("in", i.animIn).put("out", i.animOut).put("code", i.code).put("lang", i.lang).put("title", i.title).put("cname", i.colorName)) } })
        o.put("audio", JSONArray().apply { p.audio.forEach { a -> put(JSONObject().put("id", a.id).put("path", a.path).put("label", a.label).put("t", a.t).put("in", a.inMs)
            .put("dur", a.dur).put("vol", a.volume.toDouble()).put("fi", a.fadeIn).put("fo", a.fadeOut).put("kind", a.kind)) } })
        o.put("caps", JSONArray().apply { p.captions.forEach { pg -> put(JSONObject().put("s", pg.s).put("e", pg.e).put("big", pg.bigFrom)
            .put("w", JSONArray().apply { pg.words.forEach { w -> put(JSONArray().put(w.text).put(w.s).put(w.e).put(w.emph)) } })) } })
        return o.toString()
    }

    fun read(s: String): TlProject {
        val o = JSONObject(s)
        fun f(j: JSONObject, k: String, d: Float) = j.optDouble(k, d.toDouble()).toFloat()
        val clips = o.optJSONArray("clips")?.let { a -> (0 until a.length()).map { k -> val c = a.getJSONObject(k)
            TlClip(c.getInt("id"), c.getString("path"), c.getLong("in"), c.getLong("out"), c.getLong("src"), f(c, "speed", 1f), f(c, "vol", 1f), c.optBoolean("mute"),
                c.optInt("rot"), c.optString("fit", "crop"), c.optString("filter", "none"), c.optBoolean("kb"), c.optBoolean("photo"), c.optString("trans", "none")) } } ?: emptyList()
        val items = o.optJSONArray("items")?.let { a -> (0 until a.length()).map { k -> val i = a.getJSONObject(k)
            TlItem(i.getInt("id"), i.getString("kind"), i.getLong("t"), i.getLong("dur"), i.optString("text"), f(i, "x", 0.5f), f(i, "y", 0.5f), f(i, "size", 0.06f),
                i.optInt("color", -1), i.optString("font", "poppins"), i.optBoolean("stroke", true), i.optBoolean("shadow", true), i.optString("in", "pop"), i.optString("out", "none"),
                i.optString("code"), i.optString("lang"), i.optString("title"), i.optString("cname")) } } ?: emptyList()
        val audio = o.optJSONArray("audio")?.let { a -> (0 until a.length()).map { k -> val x = a.getJSONObject(k)
            TlAudio(x.getInt("id"), x.getString("path"), x.optString("label"), x.getLong("t"), x.optLong("in"), x.getLong("dur"), f(x, "vol", 0.6f), x.optLong("fi", 500), x.optLong("fo", 800), x.optString("kind", "music")) } } ?: emptyList()
        val caps = o.optJSONArray("caps")?.let { a -> (0 until a.length()).map { k -> val pg = a.getJSONObject(k); val w = pg.getJSONArray("w")
            CapPage(pg.getLong("s"), pg.getLong("e"), (0 until w.length()).map { n -> val x = w.getJSONArray(n); CapWord(x.getString(0), x.getLong(1), x.getLong(2), x.getBoolean(3)) }, pg.optInt("big", -1)) } } ?: emptyList()
        return TlProject(clips, items, audio, caps, o.optBoolean("capOn", true), o.optString("aspect", "9:16"), o.optString("from"), o.optInt("next", 1), o.optString("name"), o.optString("mask"))
    }
}
