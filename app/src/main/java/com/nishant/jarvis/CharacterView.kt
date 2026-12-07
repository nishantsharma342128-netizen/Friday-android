package com.nishant.jarvis

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.os.SystemClock
import android.view.View
import org.json.JSONObject
import kotlin.math.min

/**
 * v1.14: full-body 2D cartoon characters (his reel ask: a full-body assistant standing in the HUD, talking + gesturing).
 * assets/chars/<jarvis|friday|edith>/: base + wave/point/think poses (head pixel-identical to base), small mouth_* and blink
 * patches pasted at the rects in meta.json. Mouth frames follow the same LipSync viseme timeline as the realistic faces;
 * idle breathing/sway/blink and the gestures come from [CharacterAnim].
 */
object Characters {
    data class Meta(val w: Int, val h: Int, val mouth: Rect, val eyes: Rect)
    private val cache = HashMap<String, Bitmap?>()
    private val metas = HashMap<String, Meta?>()
    fun dir(persona: String) = FaceSprites.dir(persona)

    fun meta(ctx: Context, persona: String): Meta? = synchronized(metas) {
        val d = dir(persona)
        if (metas.containsKey(d)) return metas[d]
        val m = try {
            val j = JSONObject(ctx.assets.open("chars/$d/meta.json").bufferedReader().use { it.readText() })
            fun r(k: String): Rect { val o = j.getJSONObject(k); val x = o.getInt("x"); val y = o.getInt("y"); return Rect(x, y, x + o.getInt("w"), y + o.getInt("h")) }
            Meta(j.optInt("w", 480), j.optInt("h", 960), r("mouth"), r("eyes"))
        } catch (_: Exception) { null }
        metas[d] = m; m
    }

    fun bitmap(ctx: Context, persona: String, name: String): Bitmap? = synchronized(cache) {
        val key = dir(persona) + "/" + name
        if (cache.containsKey(key)) return cache[key]
        val b = try { ctx.assets.open("chars/$key.webp").use { BitmapFactory.decodeStream(it) } } catch (_: Exception) { null }
        cache[key] = b; b
    }
    fun available(ctx: Context, persona: String) = meta(ctx, persona) != null && bitmap(ctx, persona, "base") != null
    /** Free the other personas' bitmaps (budget phone memory). */
    fun keepOnly(persona: String) = synchronized(cache) { val d = dir(persona) + "/"; cache.keys.filter { !it.startsWith(d) }.forEach { cache.remove(it) } }
}

class CharacterView(ctx: Context) : View(ctx) {
    var persona: String = Persona.JARVIS
        set(v) { if (field != v) Characters.keepOnly(v); field = v; invalidate() }
    var jstate: JState = JState.IDLE
        set(v) { field = v; anim.onState(v, now()); invalidate() }
    /** For renders/tests: a fixed clock instead of uptime. */
    var clock: (() -> Long)? = null
    val anim = CharacterAnim()
    private var seq: List<Pair<Char, Int>> = emptyList()
    private var seqStart = 0L
    private var speaking = false
    private val born = SystemClock.uptimeMillis()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val glow = Paint(Paint.ANTI_ALIAS_FLAG)
    private val src = Rect(); private val dst = RectF()

    init { contentDescription = "Friday character" }

    private fun now() = clock?.invoke() ?: (SystemClock.uptimeMillis() - born)

    fun startSpeech() { speaking = true; invalidate() }
    fun speak(json: String, replace: Boolean) {
        val s = FaceSprites.parse(json)
        val n = now()
        if (replace || FaceSprites.at(seq, n - seqStart) == null) { seq = s; seqStart = n } else seq = seq + s
        speaking = true; invalidate()
    }
    /** For renders: drive the mouth straight from a viseme timeline starting at [startMs]. */
    fun setTimeline(s: List<Pair<Char, Int>>, startMs: Long) { seq = s; seqStart = startMs; speaking = true }
    fun stop() { speaking = false; seq = emptyList(); invalidate() }
    fun gesture(p: CharacterAnim.Pose) { anim.gesture(p, now()); invalidate() }

    fun viseme(n: Long = now()): Char? = if (speaking) FaceSprites.at(seq, n - seqStart) else null

    override fun onDraw(c: Canvas) {
        val n = now()
        val meta = Characters.meta(context, persona)
        val f = anim.frame(n, viseme(n))
        val accent = when (persona) { Persona.FRIDAY -> Color.rgb(255, 138, 61); Persona.EDITH -> Color.rgb(168, 85, 247); else -> Color.rgb(0, 229, 255) }
        val h = height * 0.97f
        val w = h * (meta?.w ?: 480) / (meta?.h ?: 960).toFloat()
        val scaleFit = min(1f, width * 0.95f / w)
        val ch = h * scaleFit; val cw = w * scaleFit
        val left = (width - cw) / 2f
        val bottom = height * 0.995f
        // holographic floor disc
        val live = jstate == JState.SPEAKING || jstate == JState.LISTENING
        glow.shader = RadialGradient(width / 2f, bottom - ch * 0.02f, cw * 0.55f, intArrayOf(Color.argb(if (live) 170 else 110, Color.red(accent), Color.green(accent), Color.blue(accent)), Color.TRANSPARENT), null, Shader.TileMode.CLAMP)
        c.save(); c.scale(1f, 0.22f, width / 2f, bottom - ch * 0.02f); c.drawCircle(width / 2f, bottom - ch * 0.02f, cw * 0.55f, glow); c.restore()
        glow.shader = null
        if (meta == null) return
        val bmp = Characters.bitmap(context, persona, f.pose.asset) ?: Characters.bitmap(context, persona, "base") ?: return
        c.save()
        c.rotate(f.swayDeg, width / 2f, bottom)
        c.scale(1f, f.breathe, width / 2f, bottom)
        c.translate(0f, -f.bobPx * scaleFit)
        val k = ch / meta.h
        src.set(0, 0, bmp.width, bmp.height)
        dst.set(left, bottom - ch, left + cw, bottom)
        c.drawBitmap(bmp, src, dst, paint)
        fun patch(name: String, r: Rect) {
            val p = Characters.bitmap(context, persona, name) ?: return
            src.set(0, 0, p.width, p.height)
            dst.set(left + r.left * k, bottom - ch + r.top * k, left + r.right * k, bottom - ch + r.bottom * k)
            c.drawBitmap(p, src, dst, paint)
        }
        if (f.mouth.isNotEmpty()) patch(f.mouth, meta.mouth)
        if (f.blink) patch("blink", meta.eyes)
        c.restore()
        if (clock == null && isAttachedToWindow && visibility == VISIBLE) postInvalidateOnAnimation()
    }
}
