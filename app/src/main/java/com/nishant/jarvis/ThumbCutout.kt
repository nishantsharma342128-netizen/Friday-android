package com.nishant.jarvis

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * v1.47 subject cutout without a new library (ML Kit selfie segmentation is NOT a dependency of JARVIS; adding it
 * would cost ~+4.5 MB, so this is the on-device fallback): a GrabCut-style pass on a ~200 px copy of the frame —
 * head + torso prior from the face box → colour+texture k-means models for him vs the background → 3 refinement
 * rounds → largest blob touching the face, holes filled, soft 0..255 alpha. Works well on a wall/room behind him;
 * returns null when the shape does not look like a person (the painter then uses a feathered photo panel instead).
 */
object ThumbCutout {
    class Mask(val w: Int, val h: Int, val a: ByteArray) {
        fun at(x: Int, y: Int): Int = a[y * w + x].toInt() and 255
        val coverage: Float get() { var n = 0; for (v in a) if ((v.toInt() and 255) > 127) n++; return n.toFloat() / a.size }
    }

    /** [px] ARGB of a small frame [w]x[h]; [face] in pixels of that frame. */
    fun cut(px: IntArray, w: Int, h: Int, face: TBox, k: Int = 5, rounds: Int = 3): Mask? {
        val n = w * h
        val fw = face.w; val fh = face.h; val cx = face.cx; val cy = face.cy
        if (fw < 8 || fh < 8) return null
        val lum = FloatArray(n) { Pix.luma(px[it]).toFloat() }
        val m = box(lum, w, h, 2); val m2 = box(FloatArray(n) { lum[it] * lum[it] }, w, h, 2)
        val tex = FloatArray(n) { sqrt(max(0f, m2[it] - m[it] * m[it])) }
        // prior: head ellipse (hair included) + neck + torso widening downwards
        val head = FloatArray(n); val prior = FloatArray(n); val halfw = FloatArray(h)
        val neckY = face.b + fh * 0.05f
        for (y in 0 until h) halfw[y] = if (y < neckY) 0f else min(fw * 0.42f + (y - neckY) * 1.1f, fw * 1.9f)
        for (y in 0 until h) for (x in 0 until w) {
            val i = y * w + x
            val dx = (x - cx) / (fw * 0.6f); val dy = (y - (cy - fh * 0.14f)) / (fh * 0.78f)
            head[i] = dx * dx + dy * dy
            var p = (1.3f - head[i]).coerceIn(0f, 1f)
            if (y >= neckY - fh * 0.05f) p = max(p, (1f - (abs(x - cx) - halfw[y]) / (fw * 0.25f)).coerceIn(0f, 1f))
            prior[i] = p
        }
        val feat = Array(n) { i -> val c = px[i]; floatArrayOf((c shr 16 and 255).toFloat(), (c shr 8 and 255).toFloat(), (c and 255).toFloat(), tex[i] * 3f) }
        var fg = BooleanArray(n) { prior[it] > 0.95f }; var bg = BooleanArray(n) { prior[it] < 0.02f }
        var post = FloatArray(n)
        repeat(rounds) {
            val cf = kmeans(feat, fg, k) ?: return null; val cb = kmeans(feat, bg, k) ?: return null
            for (i in 0 until n) {
                val df = nearest(feat[i], cf); val db = nearest(feat[i], cb)
                val like = 1f / (1f + exp(-(db - df) / 12f))
                val pr = 0.25f + 0.75f * prior[i]
                post[i] = like * pr / (like * pr + (1 - like) * (1 - 0.75f * prior[i]))
            }
            post = box(post, w, h, 1)
            fg = BooleanArray(n) { post[it] > 0.85f && prior[it] > 0.3f }; bg = BooleanArray(n) { post[it] < 0.2f || prior[it] < 0.02f }
        }
        var mk = BooleanArray(n)
        for (y in 0 until h) for (x in 0 until w) {
            val i = y * w + x
            val core = head[i] < 0.55f || (abs(x - cx) < fw * 0.28f && y > face.b - fh * 0.15f && y < face.b + fh * 0.5f) || (abs(x - cx) < halfw[y] * 0.55f && y > neckY + fh * 0.3f)
            mk[i] = (post[i] > 0.55f && prior[i] > 0.12f) || core
        }
        mk = keepBlob(mk, w, h, cx.toInt().coerceIn(0, w - 1), cy.toInt().coerceIn(0, h - 1))
        mk = fillHoles(mk, w, h)
        mk = dilate(erode(erode(mk, w, h), w, h), w, h).let { dilate(it, w, h) }       // opening x2 (spill strands)
        mk = erode(dilate(dilate(mk, w, h), w, h), w, h).let { erode(it, w, h) }       // closing x2 (notches)
        mk = fillHoles(keepBlob(mk, w, h, cx.toInt().coerceIn(0, w - 1), cy.toInt().coerceIn(0, h - 1)), w, h)
        // sanity: covers the face, and is person-sized (not the whole frame, not a sliver)
        var faceIn = 0; var faceN = 0; var area = 0; var priorArea = 0
        for (i in 0 until n) { if (head[i] < 0.6f) { faceN++; if (mk[i]) faceIn++ }; if (mk[i]) area++; if (prior[i] > 0.5f) priorArea++ }
        if (faceN == 0 || faceIn < faceN * 0.85f) return null
        val rel = area.toFloat() / max(1, priorArea)
        if (rel < 0.45f || rel > 1.7f || area > n * 0.85f) return null
        // soft edge: 3x3 box blur twice on the hard mask
        var soft = FloatArray(n) { if (mk[it]) 255f else 0f }
        soft = box(box(box(soft, w, h, 1), w, h, 1), w, h, 1)
        return Mask(w, h, ByteArray(n) { soft[it].toInt().coerceIn(0, 255).toByte() })
    }

    private fun nearest(f: FloatArray, c: Array<FloatArray>): Float {
        var best = Float.MAX_VALUE
        for (cc in c) { var d = 0f; for (j in f.indices) { val e = f[j] - cc[j]; d += e * e }; if (d < best) best = d }
        return sqrt(best)
    }

    private fun kmeans(feat: Array<FloatArray>, sel: BooleanArray, k: Int): Array<FloatArray>? {
        val idx = sel.indices.filter { sel[it] }
        if (idx.size < k * 4) return null
        val step = max(1, idx.size / 4000)
        val pts = idx.filterIndexed { i, _ -> i % step == 0 }.map { feat[it] }
        val dims = pts[0].size
        val c = Array(k) { pts[(it * pts.size / k + pts.size / (2 * k)).coerceIn(0, pts.size - 1)].copyOf() }
        repeat(8) {
            val sum = Array(k) { FloatArray(dims) }; val cnt = IntArray(k)
            for (p in pts) {
                var bi = 0; var bd = Float.MAX_VALUE
                for (q in 0 until k) { var d = 0f; for (j in 0 until dims) { val e = p[j] - c[q][j]; d += e * e }; if (d < bd) { bd = d; bi = q } }
                cnt[bi]++; for (j in 0 until dims) sum[bi][j] += p[j]
            }
            for (q in 0 until k) if (cnt[q] > 0) for (j in 0 until dims) c[q][j] = sum[q][j] / cnt[q]
        }
        return c
    }

    /** Separable box filter of radius [r]. */
    fun box(src: FloatArray, w: Int, h: Int, r: Int): FloatArray {
        val tmp = FloatArray(src.size); val out = FloatArray(src.size)
        for (y in 0 until h) for (x in 0 until w) { var s = 0f; var c = 0; for (d in -r..r) { val xx = x + d; if (xx in 0 until w) { s += src[y * w + xx]; c++ } }; tmp[y * w + x] = s / c }
        for (y in 0 until h) for (x in 0 until w) { var s = 0f; var c = 0; for (d in -r..r) { val yy = y + d; if (yy in 0 until h) { s += tmp[yy * w + x]; c++ } }; out[y * w + x] = s / c }
        return out
    }

    fun keepBlob(mk: BooleanArray, w: Int, h: Int, sx: Int, sy: Int): BooleanArray {
        val out = BooleanArray(mk.size)
        var start = sy * w + sx
        if (!mk[start]) { start = mk.indices.filter { mk[it] }.minByOrNull { val x = it % w - sx; val y = it / w - sy; x * x + y * y } ?: return out }
        val q = IntArray(mk.size); var qh = 0; var qt = 0
        q[qt++] = start; out[start] = true
        while (qh < qt) {
            val i = q[qh++]; val x = i % w; val y = i / w
            if (x > 0 && mk[i - 1] && !out[i - 1]) { out[i - 1] = true; q[qt++] = i - 1 }
            if (x < w - 1 && mk[i + 1] && !out[i + 1]) { out[i + 1] = true; q[qt++] = i + 1 }
            if (y > 0 && mk[i - w] && !out[i - w]) { out[i - w] = true; q[qt++] = i - w }
            if (y < h - 1 && mk[i + w] && !out[i + w]) { out[i + w] = true; q[qt++] = i + w }
        }
        return out
    }

    fun fillHoles(mk: BooleanArray, w: Int, h: Int): BooleanArray {
        // background reachable from any border stays background; enclosed gaps (dark collar, glasses) become him
        val outside = BooleanArray(mk.size); val q = IntArray(mk.size); var qh = 0; var qt = 0
        fun seed(i: Int) { if (!mk[i] && !outside[i]) { outside[i] = true; q[qt++] = i } }
        for (x in 0 until w) { seed(x); seed((h - 1) * w + x) }
        for (y in 0 until h) { seed(y * w); seed(y * w + w - 1) }
        while (qh < qt) {
            val i = q[qh++]; val x = i % w; val y = i / w
            if (x > 0) seed(i - 1); if (x < w - 1) seed(i + 1); if (y > 0) seed(i - w); if (y < h - 1) seed(i + w)
        }
        return BooleanArray(mk.size) { mk[it] || !outside[it] }
    }

    fun erode(mk: BooleanArray, w: Int, h: Int) = BooleanArray(mk.size) { i -> val x = i % w; val y = i / w
        mk[i] && (x == 0 || mk[i - 1]) && (x == w - 1 || mk[i + 1]) && (y == 0 || mk[i - w]) && (y == h - 1 || mk[i + w]) }
    fun dilate(mk: BooleanArray, w: Int, h: Int) = BooleanArray(mk.size) { i -> val x = i % w; val y = i / w
        mk[i] || (x > 0 && mk[i - 1]) || (x < w - 1 && mk[i + 1]) || (y > 0 && mk[i - w]) || (y < h - 1 && mk[i + w]) }
}
