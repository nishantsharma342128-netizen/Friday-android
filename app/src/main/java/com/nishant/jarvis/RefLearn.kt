package com.nishant.jarvis

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/*
 * v1.9 "Reference add karo": learns a reel's editing style LOCALLY on the phone (no key needed). Frames come from
 * MediaMetadataRetriever (72x128, 5 fps), audio from the app's 16 kHz decoder. Measures:
 *   cut rhythm (frame-difference events), punch-in / zoom count (zoom-match test on each event), caption placement and
 *   size (text-like edge bands, best effort), loudness (EBU R128-style LUFS), music bed presence and SFX density.
 * Gemini video analysis stays an optional upgrade when his key works (StyleRef.gemini).
 */
data class RefReport(
    val name: String,
    val durationSec: Float,
    val changes: Int,              // visual changes (cuts + punch-ins + layout changes)
    val avgShotSec: Float,
    val punchIns: Int,
    val capY: Float,               // caption centre, fraction of height
    val capHeightFrac: Float,      // caption text block height, fraction of height (0 = not found)
    val capWords: Int,
    val textFrac: Float,
    val lufs: Float,
    val music: String,             // none | low | medium | high
    val musicUnderDb: Float,       // bed level under the voice (dB); 99 = no audio
    val sfxPerMin: Float,
    val profile: StyleProfile,
) {
    /** Caption font size estimate at 1080x1920. */
    val capPx: Int get() = (capHeightFrac * 1920f / 0.78f).roundToInt()

    fun placeWord(): String = when {
        textFrac < 0.15f -> "captions kam/nahi"
        capY < 0.33f -> "captions upar"
        capY < 0.55f -> "captions beech mein"
        capY < 0.80f -> "captions chest pe"
        else -> "captions neeche"
    }

    /** Plain Hinglish, e.g. "cuts har 2.3s, 6 punch-ins, captions chest pe, music low". */
    fun hinglish(): String {
        val parts = ArrayList<String>()
        parts.add("cuts har %.1fs".format(avgShotSec))
        parts.add(if (punchIns == 1) "1 punch-in" else "$punchIns punch-ins")
        parts.add(placeWord() + (if (textFrac >= 0.15f) " (${(capY * 100).roundToInt()}%)" else ""))
        if (textFrac >= 0.15f && capHeightFrac > 0f) parts.add(if (capPx >= 95) "bade captions (~${capPx}px)" else if (capPx >= 60) "medium captions (~${capPx}px)" else "chhote captions (~${capPx}px)")
        parts.add("music " + music)
        parts.add(if (sfxPerMin < 4f) "SFX kam" else "SFX/hits har ~%.0fs (andaza)".format(60f / sfxPerMin))
        if (lufs > -60f) parts.add("loudness %.0f LUFS".format(lufs))
        return parts.joinToString(", ")
    }
}

object RefLearn {
    private fun luma(c: Int) = 0.299f * (c shr 16 and 255) + 0.587f * (c shr 8 and 255) + 0.114f * (c and 255)

    private fun lumaPlane(f: StyleAnalyzer.Frame): FloatArray = FloatArray(f.w * f.h) { luma(f.argb[it]) }

    /** Mean |a-b| on the upper 60 % (face/scene area; captions in the lower part change every second). */
    private fun diff(a: FloatArray, b: FloatArray, w: Int, h: Int): Float {
        var s = 0f; var k = 0
        val y1 = (h * 0.60f).toInt()
        for (y in (h * 0.06f).toInt() until y1) for (x in 0 until w) { s += abs(a[y * w + x] - b[y * w + x]); k++ }
        return s / max(1, k)
    }

    /** Best mean |zoom(a, s) - b| over a few zoom factors / centres (a zoomed in by s about (cx, cy)). */
    private fun zoomDiff(a: FloatArray, b: FloatArray, w: Int, h: Int): Float {
        var best = Float.MAX_VALUE
        val y1 = (h * 0.60f).toInt()
        for (s in floatArrayOf(1.2f, 1.35f, 1.5f, 1.7f, 2.0f)) for (cyF in floatArrayOf(0.30f, 0.40f, 0.50f)) for (cxF in floatArrayOf(0.42f, 0.5f, 0.58f)) {
            val cx = w * cxF; val cy = h * cyF
            var sum = 0f; var k = 0
            var y = (h * 0.06f).toInt()
            while (y < y1) {
                val sy = (cy + (y - cy) / s).toInt()
                if (sy in 0 until h) { var x = 0; while (x < w) { val sx = (cx + (x - cx) / s).toInt(); if (sx in 0 until w) { sum += abs(a[sy * w + sx] - b[y * w + x]); k++ }; x++ } }
                y++
            }
            if (k > 0) best = min(best, sum / k)
        }
        return best
    }

    data class Events(val changes: Int, val punchIns: Int, val snapsWide: Int)

    /** Frame-difference events at [fps] (consecutive samples = one event); each event is classified by a zoom-match test:
     *  next frame == previous zoomed in -> punch-in; previous == next zoomed in -> snap wide. A punch-in + snap pair = 1 punch. */
    fun events(frames: List<StyleAnalyzer.Frame>, fps: Float): Events {
        if (frames.size < 3) return Events(0, 0, 0)
        val w = frames[0].w; val h = frames[0].h
        val lp = frames.map { lumaPlane(it) }
        val d = FloatArray(frames.size - 1) { diff(lp[it], lp[it + 1], w, h) }
        val med = d.sorted()[d.size / 2]
        val thr = max(9f, med * 3.0f)
        var changes = 0; var ins = 0; var outs = 0
        var i = 0
        while (i < d.size) {
            if (d[i] < thr) { i++; continue }
            var j = i; while (j + 1 < d.size && d[j + 1] >= thr) j++
            changes++
            var bestIn = 9f; var bestOut = 9f
            for (k in i..j) {
                val plain = max(1f, d[k])
                val zin = zoomDiff(lp[k], lp[k + 1], w, h); val zout = zoomDiff(lp[k + 1], lp[k], w, h)
                if (zin < 25f) bestIn = min(bestIn, zin / plain)
                if (zout < 25f) bestOut = min(bestOut, zout / plain)
            }
            if (min(bestIn, bestOut) < 0.65f) { if (bestIn <= bestOut) ins++ else outs++ }
            i = j + 1
        }
        return Events(changes, ins, outs)
    }

    /** dB under the speech level of the quiet frames between words: ~17-22 dB = a low music bed; >= 32 dB = true silence. */
    fun musicUnderDb(pcm: ShortArray): Float {
        if (pcm.size < 16000) return 99f
        val db = Silence.frameDb(pcm, 16000)
        return Silence.percentile(db, 0.90f) - Silence.percentile(db, 0.10f)
    }

    /** High-frequency onsets per minute (whoosh / pop / hit candidates; speech consonants inflate it, so it is an estimate). */
    fun hitsPerMin(pcm: ShortArray, rate: Int = 16000): Float {
        val fl = rate / 50
        val n = (pcm.size - 1) / fl
        if (n < 50) return 0f
        val hdb = FloatArray(n) { f -> var s = 0.0; for (k in 0 until fl) { val i = f * fl + k; val v = (pcm[i + 1] - pcm[i]).toDouble(); s += v * v }; (10 * kotlin.math.log10(s / fl / (32768.0 * 32768.0) + 1e-12)).toFloat() }
        val p98 = hdb.sorted()[(n * 0.98f).toInt().coerceAtMost(n - 1)]
        var cnt = 0; var last = -1000
        for (i in 8 until n) {
            var mn = Float.MAX_VALUE; for (k in i - 8 until i) mn = min(mn, hdb[k])
            if (hdb[i] - mn > 18f && hdb[i] > p98 - 3f && i - last >= 60) { cnt++; last = i }
        }
        return cnt / (n * 0.02f / 60f)
    }

    /** Caption text block height (fraction of frame height) around [band], from rows with strong bright edges. */
    fun captionHeight(frames: List<StyleAnalyzer.Frame>, capY: Float): Float {
        val hs = ArrayList<Float>()
        for (f in frames) {
            val cy = (capY * f.h).toInt()
            val rows = BooleanArray(f.h)
            for (y in max(1, cy - f.h / 6) until min(f.h - 1, cy + f.h / 6)) {
                var e = 0
                for (x in 1 until f.w - 1) { val l = luma(f.argb[y * f.w + x]); val l2 = luma(f.argb[y * f.w + x + 1]); if (abs(l - l2) > 70 && max(l, l2) > 170) e++ }
                rows[y] = e >= max(3, f.w / 18)
            }
            // longest run of text rows touching the caption centre region
            var best = 0; var run = 0
            for (y in 0 until f.h) { if (rows[y]) { run++; best = max(best, run) } else run = 0 }
            if (best >= 2) hs.add(best / f.h.toFloat())
        }
        if (hs.size < 3) return 0f
        return hs.sorted()[hs.size / 2]
    }

    fun analyze(frames: List<StyleAnalyzer.Frame>, fps: Float, pcm: ShortArray, durMs: Long, name: String = "Reference"): RefReport {
        val (prof0, st) = StyleAnalyzer.analyze(frames, fps, pcm, durMs)
        val ev = events(frames, fps)
        val secs = max(1f, durMs / 1000f)
        val avgShot = secs / (ev.changes + 1)
        val capH = if (st.textFrac >= 0.15f) captionHeight(frames, st.capBand) else 0f
        // mono 16 kHz decode; +3 dB = the stereo-programme equivalent of identical channels (approximate)
        val lufs = if (pcm.size > 16000) Loud.lufs(pcm, 16000) + 3.01f else -70f
        val under = musicUnderDb(pcm)
        val music = when { under >= 32f -> "none"; under >= 15f -> "low"; under >= 9f -> "medium"; else -> "high" }
        val hits = hitsPerMin(pcm)
        val punches = max(ev.punchIns, ev.snapsWide)
        val punchPerMin = punches / (secs / 60f)
        val prof = prof0.copy(
            name = name, source = "local", avgShotSec = avgShot, zoomPerMin = punchPerMin, musicEnergy = music,
            capStyle = if (st.textFrac >= 0.15f && prof0.capWords <= 2) CapStyle.KEYWORD else prof0.capStyle,
            sfxDensity = (hits / 20f).coerceIn(0.3f, 1.6f),
            notes = "punch-ins ${ev.punchIns}, snaps ${ev.snapsWide}, changes ${ev.changes}, capH ${"%.3f".format(capH)}, lufs ${"%.1f".format(lufs)}, bed ${"%.0f".format(under)} dB under")
        return RefReport(name, secs, ev.changes, avgShot, punches, st.capBand, capH, prof.capWords, st.textFrac, lufs, music, under, hits, prof)
    }

    /** ProOptions for an edit that follows a learned reference: the Focused Trader scene engine, paced like the reference. */
    fun options(r: RefReport, base: ProOptions): ProOptions {
        val mapped = StyleMapper.apply(r.profile, base)
        return FocusedTrader.options(base).copy(
            capY = r.capY.coerceIn(0.62f, 0.80f), capStyle = if (r.textFrac < 0.15f) CapStyle.MINIMAL else CapStyle.KEYWORD,
            music = if (r.music == "none") null else (base.music ?: "loop_hiphop"), musicLevel = when (r.music) { "high" -> 1.2f; "medium" -> 1f; else -> 0.8f },
            sfx = r.sfxPerMin >= 4f, sfxDensity = (r.sfxPerMin / 30f).coerceIn(0.4f, 1.6f), grade = mapped.grade, styleName = r.name)
            .let { V163Edit.refLook(it).copy(capY = 0.73f) }   // v1.63: his reel's captions (73 %, big bold, yellow / orange, teal outline) + B-roll
    }
}
