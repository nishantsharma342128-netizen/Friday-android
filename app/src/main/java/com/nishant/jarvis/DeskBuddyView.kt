package com.nishant.jarvis

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.view.View
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * v1.66 ISHA Desk Buddy eyes — drawn on a plain Canvas (no images): two glowing rounded eyes with lids for every mood, a mouth bar that
 * moves with ISHA's voice, "z z z" when asleep, a small info strip, the 📷 dot while the camera is on, the low-battery line.
 * Always ISHA's purple (his ask: Desk Buddy is ISHA only).
 */
object DeskBuddyPainter {
    val MAIN = Color.rgb(230, 230, 230)   // v0.8.2: plain light grey (was purple)
    val LIGHT = Color.rgb(255, 255, 255)
    val DEEP = Color.rgb(154, 154, 154)
    const val BG = Color.BLACK

    data class Hud(val info: String = "", val camera: Boolean = false, val warning: String? = null, val hint: String? = null, val glow: Float = 0f, val glowAngle: Float = 0f, val density: Float = 2.75f)

    private val eye = Paint(Paint.ANTI_ALIAS_FLAG)
    private val core = Paint(Paint.ANTI_ALIAS_FLAG)
    private val glow = Paint(Paint.ANTI_ALIAS_FLAG)
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.DEFAULT_BOLD }
    private val dot = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()
    private val path = Path()
    private val clip = Path()

    private fun scale(c: Int, f: Float): Int = Color.rgb((Color.red(c) * f).toInt().coerceIn(0, 255), (Color.green(c) * f).toInt().coerceIn(0, 255), (Color.blue(c) * f).toInt().coerceIn(0, 255))

    fun draw(c: Canvas, w: Int, h: Int, f: DeskBuddy.Frame, hud: Hud = Hud()) {
        c.drawColor(BG)
        val dim = f.dim.coerceIn(0.05f, 1f)
        val main = scale(MAIN, dim); val light = scale(LIGHT, dim)
        val mood = f.mood
        // geometry: works in landscape (desk) and portrait
        val land = w >= h
        val ew0 = if (land) min(w * 0.21f, h * 0.44f) else w * 0.3f
        val eh0 = ew0 * 1.18f
        val sizeK = when (mood) { DeskBuddy.Mood.SURPRISED -> 1.14f; DeskBuddy.Mood.LISTENING -> 1.06f + f.listen * 0.06f; else -> 1f }
        val ew = ew0 * sizeK; val eh = eh0 * sizeK
        val gap = if (land) w * 0.17f else w * 0.2f
        val cy0 = h * (if (land) 0.44f else 0.40f)
        val lx = f.lookX * (if (land) w * 0.085f else w * 0.07f)
        val ly = f.lookY * h * 0.09f
        val open = f.open.coerceIn(0f, 1f)
        for (side in intArrayOf(-1, 1)) {
            val cx = w / 2f + side * gap + lx
            val cy = cy0 + ly
            // glow
            glow.shader = RadialGradient(cx, cy, ew * 1.25f, intArrayOf(Color.argb((0 * dim).toInt(), Color.red(MAIN), Color.green(MAIN), Color.blue(MAIN)), Color.TRANSPARENT), null, Shader.TileMode.CLAMP)
            c.drawCircle(cx, cy, ew * 1.25f, glow)
            if (mood == DeskBuddy.Mood.WINK && side > 0 && open >= 0.08f) {
                // wink: this eye is a happy closed arc ( ^ )
                eye.color = main; eye.style = Paint.Style.STROKE; eye.strokeWidth = max(5f, eh * 0.09f); eye.strokeCap = Paint.Cap.ROUND
                path.reset(); path.moveTo(cx - ew * 0.45f, cy + eh * 0.08f); path.quadTo(cx, cy - eh * 0.32f, cx + ew * 0.45f, cy + eh * 0.08f)
                c.drawPath(path, eye); eye.style = Paint.Style.FILL
                continue
            }
            if (open < 0.08f) {
                // shut: a soft line (sleeping: a gentle downward curve)
                eye.color = main; eye.style = Paint.Style.STROKE; eye.strokeWidth = max(4f, eh * 0.07f); eye.strokeCap = Paint.Cap.ROUND
                path.reset(); path.moveTo(cx - ew / 2f, cy); path.quadTo(cx, cy + eh * (if (mood == DeskBuddy.Mood.SLEEPING) 0.16f else 0.06f), cx + ew / 2f, cy)
                c.drawPath(path, eye); eye.style = Paint.Style.FILL
                continue
            }
            val hh = eh * open
            rect.set(cx - ew / 2f, cy - hh / 2f, cx + ew / 2f, cy + hh / 2f)
            val r = min(ew, hh) * 0.3f
            // lids per mood are cut OUT of the eye (the glow behind shows through, no black patches)
            clip.reset()
            when (mood) {
                DeskBuddy.Mood.ANGRY -> { // inner corners pulled down
                    val inner = if (side < 0) rect.right + 4f else rect.left - 4f; val outer = if (side < 0) rect.left - 4f else rect.right + 4f
                    clip.moveTo(outer, rect.top - 4f); clip.lineTo(inner, rect.top - 4f); clip.lineTo(inner, rect.top + hh * 0.5f); clip.lineTo(outer, rect.top + hh * 0.08f); clip.close()
                }
                DeskBuddy.Mood.HAPPY -> clip.addCircle(cx, rect.bottom + hh * 0.38f, ew * 0.72f, Path.Direction.CW)   // ^ ^ : cheeks push the eyes up
                DeskBuddy.Mood.WINK -> clip.addCircle(cx, rect.bottom + hh * 0.45f, ew * 0.7f, Path.Direction.CW)   // the open eye smiles a little
                DeskBuddy.Mood.SMIRK -> if (side < 0) {   // one lid lowered and slanted, the other eye squints = "acha ji?" look
                    clip.moveTo(rect.left - 4f, rect.top - 4f); clip.lineTo(rect.right + 4f, rect.top - 4f); clip.lineTo(rect.right + 4f, rect.top + hh * 0.3f); clip.lineTo(rect.left - 4f, rect.top + hh * 0.45f); clip.close()
                } else clip.addCircle(cx, rect.bottom + hh * 0.42f, ew * 0.72f, Path.Direction.CW)
                DeskBuddy.Mood.SLEEPY -> clip.addRect(rect.left - 4f, rect.top - 4f, rect.right + 4f, rect.top + hh * 0.5f, Path.Direction.CW)
                DeskBuddy.Mood.THINKING -> if (side > 0) clip.addCircle(cx, rect.bottom + hh * 0.5f, ew * 0.78f, Path.Direction.CW)   // one eye squints (curved lower lid)
                else -> {}
            }
            c.save()
            if (!clip.isEmpty) c.clipOutPath(clip)
            eye.color = main; eye.style = Paint.Style.FILL
            c.drawRoundRect(rect, r, r, eye)
            // inner highlight (follows the look a bit more = depth)
            core.color = light
            val ix = cx + f.lookX * ew * 0.08f; val iy = cy + f.lookY * hh * 0.08f
            val pr = if (mood == DeskBuddy.Mood.SURPRISED) ew * 0.12f else ew * 0.16f
            c.drawCircle(ix + ew * 0.16f, iy - hh * 0.18f, pr * 0.55f, core)
            c.restore()
        }
        // mouth: a pill that opens with ISHA's voice; a small smile when happy; nothing otherwise (clean)
        val my = cy0 + eh0 * 0.74f
        if (mood == DeskBuddy.Mood.TALKING || f.mouth > 0.01f) {
            val mw = w * (if (land) 0.11f else 0.17f); val mh = max(eh0 * 0.05f, eh0 * 0.3f * f.mouth)
            rect.set(w / 2f - mw / 2f, my - mh / 2f, w / 2f + mw / 2f, my + mh / 2f)
            eye.color = main; c.drawRoundRect(rect, mh / 2f, mh / 2f, eye)
        } else if (mood == DeskBuddy.Mood.SMIRK) {
            eye.color = main; eye.style = Paint.Style.STROKE; eye.strokeWidth = max(4f, eh0 * 0.05f); eye.strokeCap = Paint.Cap.ROUND
            path.reset(); val mw = w * 0.05f; path.moveTo(w / 2f - mw, my); path.quadTo(w / 2f + mw * 0.3f, my + eh0 * 0.04f, w / 2f + mw * 1.1f, my - eh0 * 0.08f); c.drawPath(path, eye)
            eye.style = Paint.Style.FILL
        } else if (mood == DeskBuddy.Mood.HAPPY || mood == DeskBuddy.Mood.WINK) {
            eye.color = main; eye.style = Paint.Style.STROKE; eye.strokeWidth = max(4f, eh0 * 0.05f); eye.strokeCap = Paint.Cap.ROUND
            path.reset(); val mw = w * 0.06f; path.moveTo(w / 2f - mw, my - eh0 * 0.06f); path.quadTo(w / 2f, my + eh0 * 0.1f, w / 2f + mw, my - eh0 * 0.06f); c.drawPath(path, eye)
            eye.style = Paint.Style.FILL
        } else if (mood == DeskBuddy.Mood.SURPRISED) {
            eye.color = main; c.drawCircle(w / 2f, my, eh0 * 0.07f, eye)
        }
        // z z z
        if (mood == DeskBuddy.Mood.SLEEPING) {
            text.color = scale(LIGHT, 0.55f); text.textAlign = Paint.Align.LEFT
            for (k in 0 until 3) {
                val ph = ((f.t / 900.0 + k / 3.0) % 1.0).toFloat()
                text.textSize = h * (0.045f + 0.035f * k)
                text.alpha = (255 * (1f - ph) * 0.8f).toInt().coerceIn(0, 255)
                c.drawText("z", w / 2f + gap + ew0 * 0.5f + k * h * 0.05f, cy0 - eh0 * 0.4f - k * h * 0.07f - ph * h * 0.05f + (sin(f.t / 400.0 + k).toFloat() * 4f), text)
            }
            text.alpha = 255
        }
        // info strip
        val ts = h * (if (land) 0.042f else 0.026f)
        text.textSize = ts; text.textAlign = Paint.Align.CENTER
        if (hud.info.isNotBlank()) { text.color = scale(LIGHT, 0.75f * max(dim, 0.4f)); c.drawText(hud.info, w / 2f, h - ts * 1.1f, text) }
        if (hud.hint != null) { text.color = scale(LIGHT, 0.6f); text.textSize = ts * 0.85f; c.drawText(hud.hint, w / 2f, h - ts * 2.5f, text); text.textSize = ts }
        if (hud.warning != null) { text.color = Color.rgb(255, 170, 80); text.textAlign = Paint.Align.LEFT; c.drawText(hud.warning, ts, ts * 1.6f, text) }
        // v1.66 ISHA edge glow (same painter as the over-apps glow)
        if (hud.glow > 0.01f) IshaGlowPainter.draw(c, w, h, hud.glow, hud.glowAngle, 40f * hud.density, hud.density)
        if (hud.camera) {
            dot.color = Color.rgb(52, 211, 153); c.drawCircle(w - ts * 1.2f, ts * 1.2f, ts * 0.32f, dot)
            text.color = scale(LIGHT, 0.7f); text.textAlign = Paint.Align.RIGHT; text.textSize = ts * 0.8f; c.drawText("📷", w - ts * 1.8f, ts * 1.5f, text)
        }
    }
}

/** The full-screen eyes view: redraws at the policy's fps (60 normal, 30 low power, 15 asleep). */
class DeskBuddyView(ctx: Context) : View(ctx) {
    var frameSource: (() -> Pair<DeskBuddy.Frame, DeskBuddyPainter.Hud>)? = null
    @Volatile var frameMs: Long = 16L
    @Volatile var running = false
    private var last = 0L
    init { setBackgroundColor(Color.BLACK); keepScreenOn = false }
    fun start() { running = true; postInvalidateOnAnimation() }
    fun stop() { running = false }
    override fun onDraw(canvas: Canvas) {
        val src = frameSource
        if (src != null) { val (f, hud) = src(); DeskBuddyPainter.draw(canvas, width, height, f, hud) }
        if (!running) return
        val now = System.currentTimeMillis()
        last = now
        if (frameMs <= 17L) postInvalidateOnAnimation() else postInvalidateDelayed(frameMs)
    }
}
