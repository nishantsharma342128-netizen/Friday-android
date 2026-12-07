package com.nishant.jarvis

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * v1.53 caption sync (his 12:42 PM: "Bro caption aage piche hai bhot jayada").
 * Root cause, measured on his v1.52 export (FRIDAY_20261101_123336, WhatsApp copy) against a local word-timed transcript of the
 * same file: every caption page appeared 0.5–1.6 s BEFORE he said it (e.g. "YAHI BOL BOL" at 2.8 s, spoken 3.6 s; "SAATH TUMHE
 * BATATA" at 6.4 s, spoken 7.9 s; "KO SUBSCRIBE ZAROOR" at 38.6 s, spoken 39.8 s). The cut map was right (speech starts at out 0.0
 * exactly where the report's cut list says): the WORD times were wrong — Gemini's phrase timestamps run early by up to ~1.5 s inside
 * the take, and WordAlign could only move a boundary ±110 ms. The same wrong times also placed the reel's repeat cuts ("tumne
 * hataya" 8.0-8.1 / 20.9-23.8 / 27.3-28.0) inside words → the "mid-word 3" in his Cut check.
 *
 * Fix: before anything uses the transcript, its timeline is warped onto the real audio. Dynamic time warping between the speech
 * activity the transcript predicts (1 inside its words) and the speech activity in the audio (energy over the word threshold), in
 * 40 ms frames, a ±3 s band, monotonic; then every word start that still sits in silence moves to the next onset (≤ 250 ms) and an end
 * in silence pulls back. Pure, unit-tested (V153Test) — on his raw Nov 1 take the transcript's onsets land within 150 ms of the audio.
 */
object SpeechAlign {
    const val F = 40              // ms per DTW frame
    const val BAND_MS = 3000L
    const val ONSET_MS = 250L
    private const val STEP_PENALTY = 0.35f

    data class Result(val words: List<Word>, val avgShiftMs: Long, val maxShiftMs: Long, val applied: Boolean)

    /** Audio speech activity per 40 ms frame (fraction of its 20 ms frames above the word threshold). */
    fun activity(db: FloatArray, thr: Float = CutPolish.wordThreshold(db)): FloatArray {
        val n = (db.size * 20 + F - 1) / F
        return FloatArray(n) { i -> val a = 2 * i; var c = 0; var k = 0; for (j in a until min(a + 2, db.size)) { k++; if (db[j] >= thr) c++ }; if (k == 0) 0f else c.toFloat() / k }
    }
    /** What the transcript says: 1 inside its words (gaps < 120 ms between words count as speech). */
    fun predicted(words: List<Word>, n: Int): FloatArray {
        val p = FloatArray(n)
        val ws = words.sortedBy { it.s }
        for ((i, w) in ws.withIndex()) {
            val e = if (i + 1 < ws.size && ws[i + 1].s - w.e in 0..120) ws[i + 1].s else w.e
            for (f in (w.s / F).toInt() until min(n, ((e + F - 1) / F).toInt())) if (f >= 0) p[f] = 1f
        }
        return p
    }

    /** Monotonic warp: for each transcript frame i, the audio frame it belongs to (band ±[BAND_MS]). */
    fun warp(p: FloatArray, a: FloatArray): IntArray {
        val n = p.size; val m = a.size
        if (n == 0 || m == 0) return IntArray(n) { it }
        val b = (BAND_MS / F).toInt()
        val w = 2 * b + 1
        val inf = Float.MAX_VALUE / 4
        val cost = Array(n) { FloatArray(w) { inf } }      // cost[i][j - i + b]
        val from = Array(n) { ByteArray(w) }                // 0 diag, 1 from (i, j-1), 2 from (i-1, j)
        fun c(i: Int, j: Int) = abs(p[i] - a[j])
        for (i in 0 until n) {
            val jLo = max(0, i - b); val jHi = min(m - 1, i + b)
            for (j in jLo..jHi) {
                val k = j - i + b
                if (i == 0 && j == jLo) { cost[i][k] = c(i, j) + (j * STEP_PENALTY); continue }
                var best = inf; var dir: Byte = 0
                if (i > 0 && j > 0) { val kk = j - 1 - (i - 1) + b; if (kk in 0 until w && cost[i - 1][kk] < best) { best = cost[i - 1][kk]; dir = 0 } }
                if (j > 0) { val kk = k - 1; if (kk in 0 until w && cost[i][kk] + STEP_PENALTY < best) { best = cost[i][kk] + STEP_PENALTY; dir = 1 } }
                if (i > 0) { val kk = k + 1; if (kk in 0 until w && cost[i - 1][kk] + STEP_PENALTY < best) { best = cost[i - 1][kk] + STEP_PENALTY; dir = 2 } }
                if (best >= inf) continue
                cost[i][k] = best + c(i, j); from[i][k] = dir
            }
        }
        // end: last transcript frame, best audio frame in band
        var i = n - 1
        var j = (max(0, i - b)..min(m - 1, i + b)).minByOrNull { cost[i][it - i + b] + abs(it - i) * 0.01f } ?: min(m - 1, i)
        val sum = LongArray(n); val cnt = IntArray(n)
        while (true) {
            sum[i] += j.toLong(); cnt[i]++
            if (i == 0) break
            val k = j - i + b
            when (if (k in 0 until w) from[i][k].toInt() else 0) {
                0 -> { i--; j = max(0, j - 1) }
                1 -> j = max(0, j - 1)
                else -> i--
            }
        }
        val out = IntArray(n) { k -> if (cnt[k] > 0) (sum[k] / cnt[k]).toInt() else -1 }
        // fill gaps, keep monotonic
        var last = 0
        for (k in 0 until n) { if (out[k] < 0) out[k] = last; if (out[k] < last) out[k] = last; last = out[k] }
        return out
    }

    private fun loud(db: FloatArray, thr: Float, ms: Long): Boolean { val f = (ms / 20).toInt(); return f in db.indices && db[f] >= thr }

    /** The transcript's words on the real audio timeline. Unchanged when there is no audio level track. */
    fun align(words: List<Word>, db: FloatArray, totalMs: Long = db.size * 20L): Result {
        if (words.size < 2 || db.size < 50) return Result(words, 0, 0, false)
        val thr = CutPolish.wordThreshold(db)
        val a = activity(db, thr)
        val p = predicted(words, a.size)
        if (p.sum() < 5f || a.sum() < 5f) return Result(words, 0, 0, false)
        val map = warp(p, a)
        fun mapT(t: Long): Long {
            if (t <= 0) return 0
            val fi = t.toDouble() / F; val i0 = fi.toInt().coerceIn(0, map.size - 1); val i1 = (i0 + 1).coerceAtMost(map.size - 1)
            val fr = (fi - i0).coerceIn(0.0, 1.0)
            return ((map[i0] + (map[i1] - map[i0]) * fr) * F).toLong().coerceIn(0, totalMs)
        }
        val out = ArrayList<Word>(words.size)
        var lastS = -1L
        for (w in words) {
            var s = mapT(w.s); var e = max(s + 60, mapT(w.e))
            // a start in silence moves to the next onset (≤ 250 ms); an end in silence pulls back to the last loud frame (≥ 60 ms long)
            if (!loud(db, thr, s)) { var t = s; while (t < s + ONSET_MS && !loud(db, thr, t)) t += 20; if (loud(db, thr, t)) { e += t - s; s = t } }
            if (!loud(db, thr, e - 20)) { var t = e; while (t > s + 80 && !loud(db, thr, t - 20)) t -= 20; e = max(s + 60, t) }
            if (s < lastS) s = lastS
            if (e <= s) e = s + 60
            out.add(w.copy(s = s, e = e)); lastS = s
        }
        val shifts = words.indices.map { abs(out[it].s - words[it].s) }
        return Result(out, shifts.average().toLong(), shifts.maxOrNull() ?: 0, true)
    }

    /** Onsets (quiet → loud) in ms. */
    fun onsets(db: FloatArray, thr: Float = CutPolish.wordThreshold(db)): List<Long> {
        val o = ArrayList<Long>()
        for (i in 1 until db.size) if (db[i] >= thr && db[i - 1] < thr) o.add(i * 20L)
        return o
    }

    /** The last alignment ProBuilder ran (report line). */
    @Volatile var last: Result? = null

    data class Sync(val pages: Int, val onVoice: Int, val early: Int, val late: Int, val worstEarlyMs: Long, val worstLateMs: Long)
    /**
     * Each caption page start (output time → its source time) checked against the voice: EARLY = it starts in silence and the
     * voice comes > 150 ms later; LATE = the voice it shows started > 150 ms before it with no earlier page covering that voice.
     */
    fun sync(pages: List<CapPage>, map: ProMap, db: FloatArray): Sync {
        val thr = CutPolish.wordThreshold(db)
        var on = 0; var early = 0; var late = 0; var we = 0L; var wl = 0L
        var prevEndSrc = -1L
        for (p in pages) {
            val src = map.toSrc(p.s)
            if (!loud(db, thr, src)) {
                var t = src; while (t < src + 1500 && !loud(db, thr, t)) t += 20
                val gap = t - src
                if (gap > 150 && loud(db, thr, t)) { early++; we = max(we, gap) } else on++
            } else {
                // voice already running: when did this run start?
                var t = src; while (t > src - 1500 && loud(db, thr, t - 20)) t -= 20
                val lead = src - t
                if (lead > 150 && t > prevEndSrc + 40) { late++; wl = max(wl, lead) } else on++
            }
            prevEndSrc = map.toSrc(max(p.s, p.e - 1))
        }
        return Sync(pages.size, on, early, late, we, wl)
    }
    /** "48/50 pages on the voice (±150 ms), early 1 (worst 220 ms), late 1 (worst 180 ms) · transcript moved avg 640 ms onto the audio". */
    fun syncLine(pages: List<CapPage>, map: ProMap, db: FloatArray?): String {
        if (db == null || db.isEmpty() || pages.isEmpty()) return "n/a"
        val y = sync(pages, map, db)
        val moved = last?.takeIf { it.applied }?.let { " · transcript moved avg ${it.avgShiftMs} ms (max ${it.maxShiftMs}) onto the audio" } ?: ""
        return "${y.onVoice}/${y.pages} pages on the voice (±150 ms), early ${y.early}" + (if (y.early > 0) " (worst ${y.worstEarlyMs} ms)" else "") +
            ", late ${y.late}" + (if (y.late > 0) " (worst ${y.worstLateMs} ms)" else "") + moved
    }
}
