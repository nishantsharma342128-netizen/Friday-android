package com.nishant.jarvis

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import kotlin.math.abs
import kotlin.math.max

/** v1.48 a sticker / logo he added in the Edit Studio (source ms, so it survives cut changes). */
data class UStk(val icon: String, val srcT: Long, val dur: Long, val x: Float, val y: Float, val size: Float)

/** v1.48 a code card he added in the Edit Studio (drawn like FRIDAY's Auto Edit v2 code cards). */
data class UCode(val text: String, val srcT: Long, val dur: Long, val x: Float, val y: Float, val size: Float)

/**
 * v1.48 Edit Studio extras, stored inside [StudioEdits] (JSON key "v148") so undo/redo, autosave and re-running Auto Edit keep them.
 * Keys are the same source-time keys the Studio already uses ("sticker:K", "sfx:K:name") plus "v2l:K" (Auto Edit v2 code / CTA
 * card, by its source time) and "zoom:K" (a punch-in beat). Hide / move live in StudioEdits.hidden / .moved; these maps add the rest.
 */
data class V148Edits(
    val text: Map<String, String> = emptyMap(),
    val color: Map<String, Int> = emptyMap(),
    val scale: Map<String, Float> = emptyMap(),
    val stickers: List<UStk> = emptyList(),
    val codes: List<UCode> = emptyList(),
    val addZoom: List<Long> = emptyList(),
    val voiceDb: Float = 0f,
) {
    fun toJson(): JSONObject = JSONObject()
        .put("tx", JSONObject().apply { text.forEach { (k, v) -> put(k, v) } })
        .put("col", JSONObject().apply { color.forEach { (k, v) -> put(k, v) } })
        .put("sc", JSONObject().apply { scale.forEach { (k, v) -> put(k, v.toDouble()) } })
        .put("st", JSONArray().apply { stickers.forEach { put(JSONObject().put("i", it.icon).put("s", it.srcT).put("d", it.dur).put("x", it.x.toDouble()).put("y", it.y.toDouble()).put("z", it.size.toDouble())) } })
        .put("code", JSONArray().apply { codes.forEach { put(JSONObject().put("t", it.text).put("s", it.srcT).put("d", it.dur).put("x", it.x.toDouble()).put("y", it.y.toDouble()).put("z", it.size.toDouble())) } })
        .put("zoom", JSONArray(addZoom)).put("voice", voiceDb.toDouble())

    companion object {
        fun fromJson(o: JSONObject?): V148Edits {
            if (o == null) return V148Edits()
            fun <T> map(k: String, f: (JSONObject, String) -> T): Map<String, T> { val m = LinkedHashMap<String, T>(); o.optJSONObject(k)?.let { j -> j.keys().forEach { kk -> m[kk] = f(j, kk) } }; return m }
            val st = ArrayList<UStk>(); o.optJSONArray("st")?.let { a -> for (i in 0 until a.length()) a.optJSONObject(i)?.let { s ->
                st.add(UStk(s.optString("i", "star"), s.optLong("s"), s.optLong("d", 1500), s.optDouble("x", 0.8).toFloat(), s.optDouble("y", 0.4).toFloat(), s.optDouble("z", 0.15).toFloat())) } }
            val cd = ArrayList<UCode>(); o.optJSONArray("code")?.let { a -> for (i in 0 until a.length()) a.optJSONObject(i)?.let { s ->
                cd.add(UCode(s.optString("t"), s.optLong("s"), s.optLong("d", 2500), s.optDouble("x", 0.5).toFloat(), s.optDouble("y", 0.865).toFloat(), s.optDouble("z", 0.045).toFloat())) } }
            val z = ArrayList<Long>(); o.optJSONArray("zoom")?.let { a -> for (i in 0 until a.length()) z.add(a.optLong(i)) }
            return V148Edits(map("tx") { j, k -> j.optString(k) }, map("col") { j, k -> j.optInt(k) }, map("sc") { j, k -> j.optDouble(k, 1.0).toFloat() }, st, cd, z, o.optDouble("voice", 0.0).toFloat())
        }
    }
}

/**
 * v1.48 FRIDAY Edit Studio — ONE project builder for the Studio preview AND the export (his ask: "auto edit ke baad puri video
 * edit ke sath import ho"). Before v1.48 the Studio built ProBuilder + Studio.apply only, while the export also ran
 * V146AE.upgrade (no white cards + Auto Edit v2 stickers / logos / code cards / zooms / sfx), so the Studio showed a different
 * edit and the v2 overlays could not be edited. Now: ProBuilder → Studio.apply (his v1.12 edits) → V146AE.upgrade → [post]
 * (his edits to the v2 items, applied AFTER the upgrade so re-running Auto Edit keeps them). Pure Kotlin (V148ProjectTest).
 */
object V148Project {
    /** Code cards he adds get ids in the v2 card range (drawn exactly like FRIDAY's own code cards), 46400.. */
    val UCODE0 = V148CodeCard.ID0 + 500   // v1.48 merge: inside V148CodeCard's range so ProPainter draws his cards as the same dark code window (still >= LAYER_ID0 = editable v2 layer)

    fun isV2Layer(l: TextLayer) = l.id >= V146AE.LAYER_ID0
    fun layerKey(map: ProMap, l: TextLayer) = "v2l:" + Studio.key(map, l.t)
    fun zoomKey(map: ProMap, t: Long) = "zoom:" + Studio.key(map, t)

    /** The edit the Studio shows and the export renders, from the same inputs (EditRunner.planOnly, ProEngine.prepare, StudioSession). */
    fun edl(speech: List<Span>, durationMs: Long, plan: ProPlan?, face: NBox?, o: ProOptions, db: FloatArray?, ca: CutAudio?, ft: FacingTrack?): ProEdl {
        val c = V163Edit.cfg()      // v1.63 real-editor pass (tight cuts before the builder; B-roll / transitions / SFX / punches / shadow after the v2 upgrade)
        return finish(ProBuilder.build(speech, durationMs, plan, face, V163Edit.options(o, c), db, ca, ft), c)
    }

    /** FRIDAY's plan → his v1.12 Studio edits → Auto Edit v2 upgrade → his v1.48 edits on the v2 items. */
    fun finish(e0: ProEdl, v163: V163Edit.Cfg = V163Edit.OFF): ProEdl {
        val ed = StudioEdits.decode(e0.opt.studio)
        // the upgrade sees the SAME stickers / sfx / text layers whatever he deleted or moved, so its v2 placement is stable
        // (deleting one sticker must not make FRIDAY drop a new one next to it); those edits are applied after it, in [post]
        val pre = ed.copy(layers = emptyList(), hidden = ed.hidden.filterNot { it.startsWith("sticker:") || it.startsWith("sfx:") }.toSet(), moved = ed.moved.filterKeys { !it.startsWith("sticker:") })
        val e1 = try { Studio.apply(e0, pre, Prefs.channelHandle) } catch (_: Throwable) { e0 }
        val e2 = V146AE.upgrade(e1)
        val e3 = try { V163Edit.apply(e2, v163) } catch (_: Throwable) { e2 }
        // v1.64 🎬 Smart Edit (pro): the director's plan replaces FRIDAY's keyword B-roll / cards (captions, cuts, end card stay)
        // v1.64.1: v1.64 swallowed an apply() crash here (catch → null → e3) and shipped the plain v1.63 edit with no layers;
        // now the error rides the project and the export stops with it ([SmartGuard])
        val e = smartOf(e3)
        return try { post(e, ed) } catch (_: Throwable) { e }
    }

    /** The director's plan (job storage) → the smart project, or the project with [ProEdl.smartError] naming why not. */
    fun smartOf(e3: ProEdl): ProEdl {
        val raw = e3.opt.smartPlan?.takeIf { it.isNotBlank() } ?: return e3
        val p = try { V164Smart.fromJson(raw) } catch (x: Throwable) { null } ?: return e3.copy(smartError = "plan JSON padha nahi gaya")
        return try { V164Smart.apply(e3, p) } catch (x: Throwable) {
            e3.copy(smartError = "layers lagate waqt crash: ${x.javaClass.simpleName} ${ExportSupport.clean(x.message ?: "", 60)}") }
    }

    fun post(e: ProEdl, se: StudioEdits): ProEdl {
        val v = se.v148; val map = e.map
        val last = max(0L, e.mainMs - 300)
        // stickers: FRIDAY's (old planner + v2) and his own, all under the same "sticker:K" key rules
        val mine = v.stickers.filter { map.isKept(it.srcT) }.map { Sticker(map.toOut(it.srcT).coerceIn(0, last), it.dur, it.icon, it.x, it.y, it.size) }
        val stickers = (e.stickers + mine).mapNotNull { s ->
            val k = Studio.stickerKey(map, s)
            if (k in se.hidden) null else {
                var x = se.moved[k]?.let { s.copy(x = it.first, y = it.second) } ?: s
                v.scale[k]?.let { x = x.copy(size = (s.size * it).coerceIn(0.07f, 0.30f)) }
                x
            }
        }.sortedBy { it.t }
        // v2 code / CTA cards + his own code cards: hide, move, retext, recolour, resize
        val codes = v.codes.withIndex().filter { map.isKept(it.value.srcT) }.map { (i, c) ->
            val t = map.toOut(c.srcT).coerceIn(0, last)
            TextLayer(UCODE0 + i, c.text, c.srcT, c.dur, c.x, c.y, c.size, V146FEdit.YELLOW, t = t)
        }
        val own = se.layers.map { it.copy(t = map.toOut(it.srcT).coerceIn(0, last)) }   // his v1.12 text / emoji layers
        val layers = own + (e.layers.filterNot { l -> se.layers.any { it.id == l.id } } + codes).mapNotNull { l ->
            if (!isV2Layer(l)) l else {
                val k = layerKey(map, l)
                if (k in se.hidden) null else {
                    var x = l
                    se.moved[k]?.let { x = x.copy(x = it.first, y = it.second) }
                    v.text[k]?.takeIf { it.isNotBlank() }?.let { x = x.copy(text = it) }
                    v.color[k]?.let { x = x.copy(color = it) }
                    v.scale[k]?.let { x = x.copy(size = if (V148CodeCard.isCode(l)) (l.size * it).coerceIn(0.30f, 0.95f) else (l.size * it).coerceIn(0.025f, 0.12f)) }
                    x
                }
            }
        }
        // zoom beats on/off + his own
        val punches = (e.punches + v.addZoom.filter { map.isKept(it) }.map { map.toOut(it) }).filter { it in 0..e.mainMs }
            .filter { zoomKey(map, it) !in se.hidden }.distinct().sorted()
        val sfx = e.sfx.filter { Studio.sfxKey(map, it) !in se.hidden }
        val gains = if (abs(v.voiceDb) < 0.05f) e.keepGainDb else FloatArray(e.keep.size) { i -> (e.keepGainDb?.getOrNull(i) ?: 0f) + v.voiceDb }
        return e.copy(stickers = stickers, layers = layers, punches = punches, sfx = sfx, keepGainDb = gains)
    }

    // ------------------------------------------------------------------ edit helpers (pure; the Studio calls these inside change { })
    /** Delete an overlay by its timeline key: his own sticker / code card leaves the list, FRIDAY's goes to hidden. */
    fun delete(se: StudioEdits, map: ProMap, key: String): StudioEdits {
        val v = se.v148
        if (key.startsWith("sticker:")) {
            val mine = v.stickers.indexOfFirst { map.isKept(it.srcT) && "sticker:" + Studio.key(map, map.toOut(it.srcT)) == key }
            if (mine >= 0) return se.copy(v148 = v.copy(stickers = v.stickers.filterIndexed { i, _ -> i != mine }))
        }
        if (key.startsWith("v2l:")) {
            val mine = v.codes.indexOfFirst { map.isKept(it.srcT) && "v2l:" + Studio.key(map, map.toOut(it.srcT)) == key }
            if (mine >= 0) return se.copy(v148 = v.copy(codes = v.codes.filterIndexed { i, _ -> i != mine }))
        }
        if (key.startsWith("zoom:")) {
            val k = key.removePrefix("zoom:").toLongOrNull()
            val mine = v.addZoom.indexOfFirst { it / 100 == k }
            if (mine >= 0) return se.copy(v148 = v.copy(addZoom = v.addZoom.filterIndexed { i, _ -> i != mine }))
        }
        return se.copy(hidden = se.hidden + key)
    }

    /** Duplicate a sticker or code card 1 beat later (his own copy, editable like any other). */
    fun duplicate(se: StudioEdits, e: ProEdl, key: String): StudioEdits {
        val map = e.map; val v = se.v148
        e.stickers.firstOrNull { Studio.stickerKey(map, it) == key }?.let { s ->
            val src = map.toSrc(minOf(e.mainMs - 400, s.t + s.dur + 300))
            return se.copy(v148 = v.copy(stickers = v.stickers + UStk(s.icon, src, s.dur, s.x, s.y, s.size)))
        }
        e.layers.firstOrNull { isV2Layer(it) && layerKey(map, it) == key }?.let { l ->
            val src = map.toSrc(minOf(e.mainMs - 400, l.t + l.dur + 300))
            return se.copy(v148 = v.copy(codes = v.codes + UCode(l.text, src, l.dur, l.x, l.y, l.size)))
        }
        return se
    }

    /** Zoom on/off at edit time [t]: an existing beat within 600 ms is switched off, else a new one goes in. */
    fun toggleZoom(se: StudioEdits, e: ProEdl, t: Long): Pair<StudioEdits, Boolean> {
        val map = e.map
        val near = e.punches.filter { abs(it - t) < 600 }.minByOrNull { abs(it - t) }
        return if (near != null) delete(se, map, zoomKey(map, near)) to false
        else se.copy(hidden = se.hidden - zoomKey(map, t), v148 = se.v148.copy(addZoom = se.v148.addZoom + map.toSrc(t))) to true
    }

    fun scale(se: StudioEdits, key: String, f: Float): StudioEdits {
        val v = se.v148; val cur = v.scale[key] ?: 1f
        return se.copy(v148 = v.copy(scale = v.scale + (key to (cur * f).coerceIn(0.5f, 2.2f))))
    }

    /** Where a dragged sticker may land: never in the top 15 %, never on his face (pushed beside the shoulders). */
    fun stickerSpot(face: NBox?, x: Float, y: Float, size: Float): Pair<Float, Float> {
        val cx = x.coerceIn(0.06f, 0.94f); val cy = y.coerceIn(V146AE.TOP_MIN + 0.05f, 0.92f)
        val f = face?.let { V146AE.safeFace(V146AE.box(it)) } ?: return cx to cy
        val hw = size / 2; val hh = hw * ProPainter.W / ProPainter.H
        val b = V146FEdit.Box(cx - hw, cy - hh, cx + hw, cy + hh)
        if (!b.hits(f)) return cx to cy
        return V146AE.place(V146AE.box(face), cx > f.cx, size) ?: (cx to 0.87f)
    }

    // ------------------------------------------------------------------ autosave: last job + the export's own project file
    /** Writes the job back into the export's project file too, so "Edit Studio mein kholo" after leaving shows his latest edits. */
    fun saveProject(project: File?, j: AutoEditJob): Boolean {
        val f = project ?: return false
        return try {
            val meta = if (f.isFile) JSONObject(f.readText()) else return false
            val old = meta.optJSONObject("job")
            val nj = j.toJson()
            // the project's own clip/output paths win (hard-linked source next to the export)
            if (old != null) for (k in listOf("source", "output", "outputFile")) if (old.has(k)) nj.put(k, old.opt(k))
            meta.put("job", nj).put("edited", System.currentTimeMillis())
            val tmp = File(f.parentFile, f.name + ".tmp"); tmp.writeText(meta.toString())
            tmp.renameTo(f) || run { f.writeText(meta.toString()); true }
        } catch (_: Throwable) { false }
    }

    fun savedLine(at: Long, now: Long = System.currentTimeMillis()): String = when {
        at <= 0L -> "Auto-save on"
        now - at < 60_000 -> "✓ Saved"
        else -> "✓ Saved ${(now - at) / 60_000} min pehle"
    }

    // ------------------------------------------------------------------ entry points (voice tools, result screen, notification)
    const val EXTRA_ENHANCE = "v148_enhance"
    const val EXTRA_AUTO = "v148_auto"

    fun hasProject(ctx: Context): Boolean = StudioLoad.latestProject(ctx) != null || AutoEditJob.file(ctx).isFile

    /** The last auto-edit project in the Studio (enhance = Auto enhance on + 🎨 Color panel open). */
    fun openIntent(ctx: Context, enhance: Boolean = false): android.content.Intent =
        StudioLoad.intent(ctx, StudioLoad.latestProject(ctx), null).putExtra(EXTRA_ENHANCE, enhance)
}
