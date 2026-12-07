package com.nishant.jarvis

import kotlin.math.PI
import kotlin.math.atan
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

/**
 * v1.15 camera moves for the reel export AND the in-app preview: one source of truth. Kotlin computes every frame's pose and
 * hands the list to scene3d.html, which only applies it (so the preview, the exported mp4 and the box demo use identical math).
 */
object SceneCamera {
    val MOVES = listOf("orbit", "push", "fly", "top")
    val LABELS = mapOf("orbit" to "🔄 Orbit 360°", "push" to "🎯 Slow push-in", "fly" to "🕊 Fly-through", "top" to "⬇ Top-down reveal")

    class Pose(val pos: DoubleArray, val target: DoubleArray, val fov: Double) {
        fun flat(): DoubleArray = doubleArrayOf(pos[0], pos[1], pos[2], target[0], target[1], target[2], fov)
    }

    /** Export settings for a vertical reel. quality "high" = 1080x1920, "fast" = 720x1280 (budget phones / long clips). */
    data class Params(val width: Int, val height: Int, val fps: Int, val seconds: Double, val bitrate: Int) {
        val frames: Int get() = (fps * seconds).toInt()
        fun ptsUs(i: Int): Long = i * 1_000_000L / fps
        val aspect: Double get() = width.toDouble() / height
    }
    fun params(seconds: Double, quality: String = "high"): Params {
        val s = if (seconds.isNaN()) 8.0 else seconds.coerceIn(6.0, 12.0)
        return if (quality == "fast") Params(720, 1280, 30, s, 5_000_000) else Params(1080, 1920, 30, s, 10_000_000)
    }

    /** Distance at which a sphere of radius r fills a frame with vertical fov (deg) and aspect w/h (narrow side decides). */
    fun fitDistance(r: Double, vfovDeg: Double, aspect: Double, margin: Double = 1.12): Double {
        val v = Math.toRadians(vfovDeg) / 2; val h = atan(tan(v) * aspect)
        return r * margin / sin(min(v, h))
    }

    fun smooth(t: Double): Double { val x = t.coerceIn(0.0, 1.0); return x * x * (3 - 2 * x) }
    fun smoother(t: Double): Double { val x = t.coerceIn(0.0, 1.0); return x * x * x * (x * (x * 6 - 15) + 10) }
    private fun lerp(a: Double, b: Double, t: Double) = a + (b - a) * t
    private fun lerp3(a: DoubleArray, b: DoubleArray, t: Double) = DoubleArray(3) { lerp(a[it], b[it], t) }

    /** Centripetal-ish Catmull-Rom through points (uniform), t in 0..1 over the whole path. */
    fun catmull(pts: List<DoubleArray>, t: Double): DoubleArray {
        val n = pts.size - 1; val f = (t.coerceIn(0.0, 1.0) * n); val i = min(f.toInt(), n - 1); val u = f - i
        val p0 = pts[max(i - 1, 0)]; val p1 = pts[i]; val p2 = pts[i + 1]; val p3 = pts[min(i + 2, n)]
        return DoubleArray(3) { k -> 0.5 * ((2 * p1[k]) + (-p0[k] + p2[k]) * u + (2 * p0[k] - 5 * p1[k] + 4 * p2[k] - p3[k]) * u * u + (-p0[k] + 3 * p1[k] - 3 * p2[k] + p3[k]) * u * u * u) }
    }

    /**
     * Pose at t in 0..1. [b] = scene bounds [minx,miny,minz,maxx,maxy,maxz] of the main objects, [fov] vertical degrees,
     * [aspect] = w/h (9/16 for reels), [room] = (w,d,h) when walls exist (the camera stays inside).
     */
    fun pose(move: String, t: Double, b: DoubleArray, fov: Double = 50.0, aspect: Double = 9.0 / 16.0, room: DoubleArray? = null, arc: Boolean = room != null): Pose {
        val c = doubleArrayOf((b[0] + b[3]) / 2, (b[1] + b[4]) / 2, (b[2] + b[5]) / 2)
        val r = max(20.0, 0.5 * sqrt((b[3] - b[0]).let { it * it } + (b[4] - b[1]).let { it * it } + (b[5] - b[2]).let { it * it }))
        var d = fitDistance(r, fov, aspect)
        val tgt = doubleArrayOf(c[0], b[1] + (b[4] - b[1]) * 0.42, c[2])
        // inside a room the camera works in front of the subject (walls behind it): the distance is bounded by the front space
        if (room != null) d = min(d, (room[1] / 2 - 20.0 - tgt[2]) / 0.92).coerceAtLeast(r * 0.8)
        val pose = when (move) {
            "push" -> { // slow dolly-in from far to near with a gentle sideways drift
                val e = smoother(t); val dist = lerp(d * 1.25, d * 0.62, e); val a = Math.toRadians(lerp(-14.0, 8.0, e)); val el = Math.toRadians(lerp(20.0, 12.0, e))
                Pose(doubleArrayOf(tgt[0] + sin(a) * cos(el) * dist, tgt[1] + sin(el) * dist, tgt[2] + cos(a) * cos(el) * dist), tgt, fov) }
            "fly" -> { // a low glide across the front of the scene, from far-left to near-right, always looking at the subject
                val pts = listOf(doubleArrayOf(-1.0, 0.32, 1.15), doubleArrayOf(-0.55, 0.22, 0.8), doubleArrayOf(-0.05, 0.16, 0.6), doubleArrayOf(0.45, 0.2, 0.62), doubleArrayOf(0.85, 0.3, 0.85))
                    .map { doubleArrayOf(tgt[0] + it[0] * d, tgt[1] + it[1] * d, tgt[2] + it[2] * d) }
                val e = smooth(t); val p = catmull(pts, e)
                val look = doubleArrayOf(tgt[0] + lerp(-0.12, 0.1, e) * r, tgt[1] - 0.05 * r, tgt[2])
                Pose(p, look, fov + 4 * sin(PI * t)) }
            "top" -> { // straight overhead looking down, spiralling down to a 3/4 hero view
                val e = smoother(t); val el = Math.toRadians(lerp(88.0, 18.0, e)); val a = Math.toRadians(lerp(-90.0, 25.0, e)); val dist = lerp(d * 1.15, d * 0.95, e)
                Pose(doubleArrayOf(tgt[0] + sin(a) * cos(el) * dist, tgt[1] + sin(el) * dist, tgt[2] + cos(a) * cos(el) * dist), tgt, fov) }
            else -> if (arc) { // a room has walls behind the subject (and text reads backwards from behind): a smooth 150° arc in front instead of a full turn
                val sweep = if (room != null) 75.0 else 50.0; val e = smoother(t); val a = Math.toRadians(lerp(-sweep, sweep, e)); val el = Math.toRadians(20.0 + 4 * sin(PI * t))
                Pose(doubleArrayOf(tgt[0] + sin(a) * cos(el) * d, tgt[1] + sin(el) * d, tgt[2] + cos(a) * cos(el) * d), tgt, fov)
            } else { // orbit 360: one full turn, slight bob, loops seamlessly
                val a = 2 * PI * t + Math.toRadians(20.0); val el = Math.toRadians(20.0 + 5 * sin(2 * PI * t))
                Pose(doubleArrayOf(tgt[0] + sin(a) * cos(el) * d, tgt[1] + sin(el) * d, tgt[2] + cos(a) * cos(el) * d), tgt, fov) }
        }
        if (room != null) { pose.pos[0] = pose.pos[0].coerceIn(-room[0] / 2 + 15, room[0] / 2 - 15); pose.pos[2] = pose.pos[2].coerceIn(-room[1] / 2 + 15, room[1] / 2 - 15)
            pose.pos[1] = pose.pos[1].coerceIn(25.0, room[2] - 15) }
        else pose.pos[1] = max(pose.pos[1], 8.0)
        return pose
    }

    /** t for frame i: an orbit loops (last frame ≠ first), other moves end exactly on t = 1. */
    fun tFor(move: String, i: Int, frames: Int, arc: Boolean = false): Double = if (frames <= 1) 0.0 else if (move == "orbit" && !arc) i.toDouble() / frames else i.toDouble() / (frames - 1)

    /** Every frame's pose, flattened [px,py,pz,tx,ty,tz,fov] * frames, for scene3d.html. */
    fun path(move: String, frames: Int, b: DoubleArray, fov: Double, aspect: Double, room: DoubleArray?, arc: Boolean = room != null): DoubleArray {
        val out = DoubleArray(frames * 7)
        for (i in 0 until frames) pose(move, tFor(move, i, frames, arc), b, fov, aspect, room, arc).flat().copyInto(out, i * 7)
        return out
    }

    fun forScene(s: Scene3D.Scene, frames: Int, aspect: Double = 9.0 / 16.0, move: String = s.camera.move): DoubleArray {
        val b = Scene3D.bounds(s, skipBackdrop = s.objects.any { it.name !in Scene3D.BACKDROP })
        val room = if (s.room.walls) doubleArrayOf(s.room.w, s.room.d, s.room.h) else null
        val hero = s.objects.any { it.kind == "logo" || it.kind == "text" }
        return path(move, frames, b, if (room != null) max(s.camera.fov, 58.0) else s.camera.fov, aspect, room, room != null || hero)
    }

    /** Max angular speed (deg/frame) of the look direction — a jerk check used by the tests. */
    fun maxTurnPerFrame(flat: DoubleArray): Double {
        var worst = 0.0; val n = flat.size / 7
        for (i in 1 until n) { val a = dir(flat, i - 1); val b = dir(flat, i)
            val dot = (a[0] * b[0] + a[1] * b[1] + a[2] * b[2]).coerceIn(-1.0, 1.0); worst = max(worst, Math.toDegrees(kotlin.math.acos(dot))) }
        return worst
    }
    private fun dir(f: DoubleArray, i: Int): DoubleArray { val o = i * 7; val x = f[o + 3] - f[o]; val y = f[o + 4] - f[o + 1]; val z = f[o + 5] - f[o + 2]; val l = sqrt(x * x + y * y + z * z).coerceAtLeast(1e-9); return doubleArrayOf(x / l, y / l, z / l) }
}

/** v1.15 pure helpers for the on-device encoder (unit-tested). */
object SceneVideoMath {
    /** Presentation time of each frame in µs (frame-exact, no drift). */
    fun frameTimesUs(fps: Int, n: Int): LongArray = LongArray(n) { it * 1_000_000L / fps }
    /** How many times a music clip of [musicMs] must loop to cover [videoMs]; 0 when there is no usable music. */
    fun loops(musicMs: Long, videoMs: Long): Int = if (musicMs <= 300 || videoMs <= 0) 0 else ((videoMs + musicMs - 1) / musicMs).toInt()
    /** Output file name for a scene video: JARVIS_Scene_<slug>_<stamp>.mp4 (safe for MediaStore). */
    fun fileName(title: String, stamp: Long): String {
        val slug = title.lowercase().replace(Regex("[^a-z0-9]+"), "_").trim('_').take(24).ifBlank { "scene" }
        return "JARVIS_Scene_${slug}_$stamp.mp4"
    }
}
