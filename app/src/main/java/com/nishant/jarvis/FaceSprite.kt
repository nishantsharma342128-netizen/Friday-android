package com.nishant.jarvis

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.os.SystemClock
import android.view.View
import kotlin.math.min
import kotlin.math.sin

/**
 * v1.11: realistic avatar faces (his 12:28 IST ask: JARVIS = a young guy, FRIDAY = a girl, instead of the "too AI" hologram).
 * Sprite frames per persona in assets/faces/<jarvis|friday>/ (base, m_slight, m_a, m_e, m_o + a blink_eyes overlay), switched by the
 * same viseme timeline the hologram used ([LipSync]: Edge word boundaries or the phone-voice estimate), plus blinks and
 * a subtle idle bob. The hologram stays available (Settings › Advanced › "Hologram chehra").
 */
object FaceSprites {
    val FRAMES = listOf("base", "m_slight", "m_a", "m_e", "m_o", "blink_eyes")

    /** LipSync viseme -> sprite frame. Closed lips (M, rest X) show the base frame. */
    fun frameFor(v: Char): String = when (v) {
        'A' -> "m_a"; 'E', 'I' -> "m_e"; 'O', 'U' -> "m_o"; 'F', 'R' -> "m_slight"; else -> "base"
    }

    fun dir(persona: String) = when (persona) { Persona.FRIDAY -> "friday"; Persona.EDITH -> "edith"; else -> "jarvis" }

    /** Parses LipSync.toJson ([["A",120],...]). */
    fun parse(json: String): List<Pair<Char, Int>> = Regex("\\[\"(.)\",(\\d+)]").findAll(json).map { it.groupValues[1][0] to it.groupValues[2].toInt() }.toList()

    /** The viseme at [ms] into [seq], or null after its end. */
    fun at(seq: List<Pair<Char, Int>>, ms: Long): Char? {
        var t = 0L
        for ((v, d) in seq) { t += d; if (ms < t) return v }
        return null
    }

    /** Blink schedule: a 140 ms blink every 2.8-5.2 s (deterministic per cycle so tests can check it). */
    fun blinking(ms: Long): Boolean {
        var t = 0L; var k = 0
        while (true) {
            val gap = 2800L + ((k * 7919L) % 2400L)
            if (ms < t + gap) return false
            if (ms < t + gap + 140) return true
            t += gap + 140; k++
        }
    }

    private val cache = HashMap<String, Bitmap>()
    fun bitmap(ctx: Context, persona: String, frame: String): Bitmap? = synchronized(cache) {
        val key = dir(persona) + "/" + frame
        cache[key] ?: try { ctx.assets.open("faces/$key.webp").use { BitmapFactory.decodeStream(it) } } catch (_: Exception) { null }?.also { cache[key] = it }
    }

    fun available(ctx: Context, persona: String) = bitmap(ctx, persona, "base") != null
}

class SpriteFaceView(ctx: Context) : View(ctx) {
    var persona: String = Persona.JARVIS
        set(v) { field = v; invalidate() }
    var jstate: JState = JState.IDLE
        set(v) { field = v; invalidate() }
    private var seq: List<Pair<Char, Int>> = emptyList()
    private var seqStart = 0L
    private var speaking = false
    private val born = SystemClock.uptimeMillis()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val clip = Path()
    private val src = Rect(); private val dst = RectF()

    init { contentDescription = "Friday face" }

    fun startSpeech() { speaking = true; invalidate() }
    fun speak(json: String, replace: Boolean) {
        val s = FaceSprites.parse(json)
        val now = SystemClock.uptimeMillis()
        if (replace || FaceSprites.at(seq, now - seqStart) == null) { seq = s; seqStart = now } else seq = seq + s
        speaking = true; invalidate()
    }
    fun stop() { speaking = false; seq = emptyList(); invalidate() }

    /** The mouth frame on screen right now (also used by the tests). Blinks are an eyes-only overlay on any frame. */
    fun currentFrame(now: Long = SystemClock.uptimeMillis()): String {
        val v = if (speaking) FaceSprites.at(seq, now - seqStart) else null
        return if (v != null) FaceSprites.frameFor(v) else "base"
    }

    override fun onDraw(c: Canvas) {
        val now = SystemClock.uptimeMillis()
        val t = (now - born) / 1000f
        val size = min(width, height) * 0.92f
        if (size <= 0f) return
        val cx = width / 2f
        val bob = sin(t * 1.4f) * size * 0.006f
        val cy = height / 2f + bob
        val r = size / 2f
        val accent = when (persona) { Persona.FRIDAY -> Color.rgb(255, 150, 70); Persona.EDITH -> Color.rgb(168, 85, 247); else -> Color.rgb(0, 229, 255) }
        // soft glow behind, stronger while listening / speaking
        val live = jstate == JState.LISTENING || jstate == JState.SPEAKING || speaking
        val glowA = if (live) (110 + 50 * sin(t * 5f)).toInt() else 60
        paint.shader = RadialGradient(cx, cy, r * 1.12f, intArrayOf(Color.argb(glowA, Color.red(accent), Color.green(accent), Color.blue(accent)), Color.TRANSPARENT), floatArrayOf(0.78f, 1f), Shader.TileMode.CLAMP)
        c.drawCircle(cx, cy, r * 1.12f, paint); paint.shader = null
        val bmp = FaceSprites.bitmap(context, persona, currentFrame(now)) ?: FaceSprites.bitmap(context, persona, "base")
        if (bmp != null) {
            val breathe = 1f + 0.006f * sin(t * 1.1f)
            clip.reset(); clip.addCircle(cx, cy, r, Path.Direction.CW)
            c.save(); c.clipPath(clip)
            src.set(0, 0, bmp.width, bmp.height)
            dst.set(cx - r * breathe, cy - r * breathe, cx + r * breathe, cy + r * breathe)
            c.drawBitmap(bmp, src, dst, paint)
            if (FaceSprites.blinking(now - born)) FaceSprites.bitmap(context, persona, "blink_eyes")?.let { e ->
                src.set(0, 0, e.width, e.height); c.drawBitmap(e, src, dst, paint) }
            c.restore()
        }
        ring.color = accent; ring.alpha = if (live) 230 else 140; ring.strokeWidth = size * 0.018f
        c.drawCircle(cx, cy, r, ring)
        if (isAttachedToWindow && visibility == VISIBLE) postInvalidateOnAnimation()
    }
}
