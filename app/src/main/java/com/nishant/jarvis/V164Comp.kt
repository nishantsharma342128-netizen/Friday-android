package com.nishant.jarvis

import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * v1.64 segmentation compositor (pure, V164SmartTest): puts a 3D title BEHIND his head.
 * The person mask (source frame, 0 = background, 255 = person) comes from the on-device selfie segmenter ([V164Seg]) or, when that
 * is not available, from [template] (head ellipse + neck + shoulders built from his face box). The overlay is drawn in OUTPUT pixels,
 * so each output pixel is mapped back through the camera crop (scale, left, top — the same maths as Camera.faceOut) into the mask.
 */
object V164Comp {
    class Mask(val w: Int, val h: Int, val a: ByteArray) {
        fun at(x: Int, y: Int): Int = if (x < 0 || y < 0 || x >= w || y >= h) 0 else a[y * w + x].toInt() and 0xFF
        /** bilinear sample at normalised source coords */
        fun sample(u: Float, v: Float): Int {
            val fx = u * w - 0.5f; val fy = v * h - 0.5f
            val x0 = kotlin.math.floor(fx).toInt(); val y0 = kotlin.math.floor(fy).toInt()
            val dx = fx - x0; val dy = fy - y0
            val a00 = at(x0, y0); val a10 = at(x0 + 1, y0); val a01 = at(x0, y0 + 1); val a11 = at(x0 + 1, y0 + 1)
            return ((a00 * (1 - dx) + a10 * dx) * (1 - dy) + (a01 * (1 - dx) + a11 * dx) * dy).toInt()
        }
        fun coverage(): Float = a.count { (it.toInt() and 0xFF) > 127 } / a.size.toFloat()
    }

    /**
     * Cuts the person out of an overlay region: [argb] = the overlay pixels of a [rw]×[rh] region whose top-left is ([x0], [y0]) in a
     * [outW]×[outH] frame; [cam] = the camera crop at that instant. Alpha (and premultiplied colour) drop by the mask value.
     * Returns how many pixels were (partly) hidden.
     */
    fun cutOut(argb: IntArray, rw: Int, rh: Int, x0: Int, y0: Int, outW: Int, outH: Int, mask: Mask, cam: Cam): Int {
        var hidden = 0
        val s = max(1e-3f, cam.scale)
        for (y in 0 until rh) {
            val v = ((y0 + y + 0.5f) / outH) / s + cam.top
            val row = y * rw
            for (x in 0 until rw) {
                val i = row + x
                val px = argb[i]
                val a = px ushr 24
                if (a == 0) continue
                val u = ((x0 + x + 0.5f) / outW) / s + cam.left
                val m = mask.sample(u, v)
                if (m <= 8) continue
                val keep = 255 - m
                val na = a * keep / 255
                hidden++
                if (na == 0) { argb[i] = 0; continue }
                // Android bitmaps are premultiplied when drawn; getPixels() gives un-premultiplied colour, so only alpha changes
                argb[i] = (na shl 24) or (px and 0xFFFFFF)
            }
        }
        return hidden
    }

    /** A person silhouette from his face box (source-normalised): head ellipse, neck, shoulders + body down to the bottom edge. */
    fun template(face: NBox, w: Int = 144, h: Int = 256): Mask {
        val a = ByteArray(w * h)
        val cx = (face.l + face.r) / 2f; val fw = face.r - face.l; val fh = face.b - face.t
        val hcx = cx; val hcy = face.t + fh * 0.42f
        val rx = fw * 0.62f; val ry = fh * 0.78f        // hair + ears around the detected face
        val neckT = face.b - fh * 0.05f; val neckW = fw * 0.36f
        val shT = face.b + fh * 0.32f; val shW = fw * 1.55f   // shoulders, widening to the bottom
        for (y in 0 until h) {
            val v = (y + 0.5f) / h
            for (x in 0 until w) {
                val u = (x + 0.5f) / w
                var m = 0f
                val ex = (u - hcx) / rx; val ey = (v - hcy) / ry
                val d = sqrt(ex * ex + ey * ey)
                m = max(m, edge(1f - d, 0.08f))
                if (v >= neckT && v <= shT + 0.02f) m = max(m, edge((neckW - kotlin.math.abs(u - cx)) / fw, 0.08f))
                if (v >= shT) {
                    val k = min(1f, (v - shT) / (fh * 0.6f))
                    val half = neckW + (shW - neckW) * sqrt(k)
                    m = max(m, edge((half - kotlin.math.abs(u - cx)) / fw, 0.08f))
                }
                a[y * w + x] = (m.coerceIn(0f, 1f) * 255).toInt().toByte()
            }
        }
        return Mask(w, h, a)
    }
    private fun edge(x: Float, soft: Float) = ((x + soft / 2) / soft).coerceIn(0f, 1f)

    /** Model output (confidence 0..1, [mw]×[mh], row-major) → a soft 8-bit mask; [lo]/[hi] = the soft edge. */
    fun fromConfidence(conf: FloatArray, mw: Int, mh: Int, lo: Float = 0.35f, hi: Float = 0.75f): Mask {
        val a = ByteArray(mw * mh)
        for (i in 0 until mw * mh) a[i] = (((conf[i] - lo) / (hi - lo)).coerceIn(0f, 1f) * 255).toInt().toByte()
        return Mask(mw, mh, a)
    }

    /** Nearest stored mask to [srcMs] within [maxGap] (masks are segmented every ~100 ms inside each title window). */
    fun nearest(times: LongArray, srcMs: Long, maxGap: Long = 220L): Int {
        if (times.isEmpty()) return -1
        var best = -1; var bd = Long.MAX_VALUE
        for (i in times.indices) { val d = kotlin.math.abs(times[i] - srcMs); if (d < bd) { bd = d; best = i } }
        return if (bd <= maxGap) best else -1
    }

    /** Source instants to segment for the given windows (every [stepMs], de-duplicated, capped). */
    fun sampleTimes(windows: List<Span>, stepMs: Long = 100L, cap: Int = 400): LongArray {
        val s = java.util.TreeSet<Long>()
        for (w in windows) { var t = w.s - 100; while (t <= w.e + 100) { if (t >= 0) s.add((t / 50) * 50); t += stepMs } }
        val l = s.toList()
        return (if (l.size <= cap) l else V164Smart.thin(l, cap)).toLongArray()
    }
}
