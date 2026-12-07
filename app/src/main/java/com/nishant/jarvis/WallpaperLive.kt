package com.nishant.jarvis

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.Shader
import android.graphics.Typeface
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.media.MediaPlayer
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLSurface
import android.opengl.GLES20
import android.opengl.Matrix
import android.os.Handler
import android.os.HandlerThread
import android.service.wallpaper.WallpaperService
import android.view.SurfaceHolder
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.nio.ShortBuffer
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.cos
import kotlin.math.sin

/**
 * v1.31 JARVIS live wallpaper: one service, many modes ([WallStore.liveMode]): hud, particles, clock, matrix (Canvas), video (MediaPlayer, muted,
 * looped), parallax (3 depth layers + tilt), reactor / planet (OpenGL ES 2 with tilt; Canvas 3D fallback if GL fails).
 * Battery: nothing draws and no sensor runs while the wallpaper is not visible (screen off / app on top); low-power = fewer fps + slower sensor.
 */
open class JarvisLiveWallpaper : WallpaperService() {
    /** Which renderer family this service owns: a surface that was drawn with Canvas can't later be handed to MediaPlayer or EGL, so each family is its own wallpaper service. */
    open val family: String = "canvas"
    override fun onCreateEngine(): Engine = LiveEngine()

    inner class LiveEngine : Engine(), SensorEventListener {
        private val handler = Handler(mainLooper)
        private var visible = false
        private var mode = "hud"; private var ver = -1
        private var w = 720; private var h = 1600
        private val state = LivePainter.State()
        private var player: MediaPlayer? = null
        private var gl: GlScene? = null
        private val tilt = TiltFilter()
        private var sensorOn = false
        private val drawRunner = Runnable { frame() }

        override fun onCreate(surfaceHolder: SurfaceHolder) { super.onCreate(surfaceHolder); setTouchEventsEnabled(false); try { Prefs.init(applicationContext) } catch (_: Throwable) {} }
        override fun onSurfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) { super.onSurfaceChanged(holder, format, width, height); w = width; h = height; gl?.resize(width, height); state.layers = null; if (visible) restart() }
        override fun onVisibilityChanged(v: Boolean) { visible = v; if (v) restart() else pause() }
        override fun onSurfaceDestroyed(holder: SurfaceHolder) { visible = false; pause(); gl?.release(); gl = null; super.onSurfaceDestroyed(holder) }
        override fun onDestroy() { pause(); gl?.release(); gl = null; super.onDestroy() }

        private fun ctx(): Context = applicationContext
        private fun restart() {
            val m = WallStore.liveMode(ctx()).let { if (WallLive.family(it) == family) it else WallLive.defaultOf(family) }; val v = WallStore.version(ctx())
            if (m != mode || v != ver) { stopVideo(); if (m != "reactor" && m != "planet") { gl?.release(); gl = null }; state.layers = null }
            mode = m; ver = v
            sensors(WallLive.usesSensor(mode))
            when (mode) {
                "video" -> startVideo()
                "reactor", "planet" -> { if (gl == null) gl = try { GlScene(surfaceHolder, mode).also { it.resize(w, h) } } catch (_: Throwable) { null }; schedule(0) }
                else -> schedule(0)
            }
        }
        private fun pause() { handler.removeCallbacks(drawRunner); sensors(false); try { player?.pause() } catch (_: Exception) {} }
        private fun schedule(delay: Long) { handler.removeCallbacks(drawRunner); if (visible) handler.postDelayed(drawRunner, delay) }

        private fun frame() {
            if (!visible) return
            val fps = WallLive.fps(mode, WallStore.lowPower(ctx())).coerceAtLeast(1)
            state.t = System.currentTimeMillis(); state.tiltX = tilt.x; state.tiltY = tilt.y
            val g = gl
            if ((mode == "reactor" || mode == "planet") && g != null && g.ok) g.draw(state.t, tilt.x / 40f, tilt.y / 40f)
            else {
                if (mode == "parallax" && state.layers == null) state.layers = LivePainter.loadLayers(ctx(), w, h)
                val holder = surfaceHolder; var c: Canvas? = null
                try { c = holder.lockCanvas(); if (c != null) LivePainter.draw(c, w, h, mode, state) } catch (_: Exception) {} finally { try { if (c != null) holder.unlockCanvasAndPost(c) } catch (_: Exception) {} }
            }
            schedule(1000L / fps)
        }

        private fun startVideo() {
            val f = WallStore.videoFile(ctx())
            if (!f.isFile) { return }
            try {
                val p = player ?: MediaPlayer().also { mp -> mp.setSurface(surfaceHolder.surface); mp.setDataSource(f.absolutePath); mp.isLooping = true; mp.setVolume(0f, 0f)
                    mp.setVideoScalingMode(MediaPlayer.VIDEO_SCALING_MODE_SCALE_TO_FIT_WITH_CROPPING); mp.prepare(); player = mp }
                p.start()
            } catch (_: Exception) { stopVideo() }
        }
        private fun stopVideo() { try { player?.release() } catch (_: Exception) {}; player = null }

        private fun sensors(on: Boolean) {
            val sm = getSystemService(SensorManager::class.java) ?: return
            if (on && !sensorOn) {
                // gravity (fused, cheap) → accelerometer; budget phones often have no gyroscope, tilt from gravity works everywhere
                val s = sm.getDefaultSensor(Sensor.TYPE_GRAVITY) ?: sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) ?: return
                sm.registerListener(this, s, if (WallStore.lowPower(ctx())) SensorManager.SENSOR_DELAY_UI else SensorManager.SENSOR_DELAY_GAME); sensorOn = true
            } else if (!on && sensorOn) { sm.unregisterListener(this); sensorOn = false }
        }
        override fun onSensorChanged(e: SensorEvent) { tilt.push(e.values[0], e.values[1]) }
        override fun onAccuracyChanged(s: Sensor?, a: Int) {}
    }
}

/** Video family: his clip / a FRIDAY render, looped and muted (MediaPlayer owns this surface). */
class JarvisVideoWallpaper : JarvisLiveWallpaper() { override val family: String = "video" }
/** OpenGL family: 3D arc reactor / planet (EGL owns this surface; Canvas fallback only if EGL never connected). */
class Jarvis3DWallpaper : JarvisLiveWallpaper() { override val family: String = "gl" }

/** Canvas drawing for every non-GL mode (also used by the screen previews and Robolectric renders). */
object LivePainter {
    class Layers(val bg: Bitmap?, val mid: Bitmap?, val fg: Bitmap?)
    class State {
        var t = 0L; var tiltX = 0f; var tiltY = 0f; var layers: Layers? = null
        val drops = FloatArray(40) { -1f }
        val parts = ArrayList<FloatArray>()
    }
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val accent get() = try { Persona.accent } catch (_: Throwable) { 0xFF00E5FF.toInt() }

    fun loadLayers(ctx: Context, w: Int, h: Int): Layers {
        val d = WallStore.depthDir(ctx)
        fun l(n: String) = File(d, n).takeIf { it.isFile }?.let { BitmapFactory.decodeFile(it.absolutePath) }
        return Layers(l("bg.jpg"), l("mid.jpg"), l("fg.png"))
    }

    fun draw(c: Canvas, w: Int, h: Int, mode: String, s: State) {
        when (mode) {
            "particles" -> particles(c, w, h, s)
            "clock" -> clock(c, w, h, s)
            "matrix" -> matrix(c, w, h, s)
            "parallax" -> parallax(c, w, h, s)
            "reactor", "planet" -> soft3d(c, w, h, s, mode)
            // v1.37: the 12 new built-in presets (nebula, rain on glass, aurora, …)
            else -> if (LivePresets.isPreset(mode) && mode != "hud") PresetPainter.draw(c, w, h, mode, s.t) else hud(c, w, h, s)
        }
    }

    private fun bg(c: Canvas, w: Int, h: Int, top: Int = Color.rgb(2, 10, 18)) { p.shader = android.graphics.LinearGradient(0f, 0f, 0f, h.toFloat(), top, Color.rgb(1, 2, 6), Shader.TileMode.CLAMP); c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p); p.shader = null }

    fun hud(c: Canvas, w: Int, h: Int, s: State) {
        bg(c, w, h); val a = accent; val cx = w / 2f; val cy = h * 0.42f; val t = (s.t % 600_000L) / 1000f
        p.style = Paint.Style.STROKE; p.strokeCap = Paint.Cap.ROUND
        for (k in 0 until 7) { val r = w * (0.1f + k * 0.06f); p.strokeWidth = w * (if (k % 2 == 0) 0.006f else 0.003f)
            p.color = Color.argb(90 + k * 18, Color.red(a), Color.green(a), Color.blue(a))
            val sp = (if (k % 2 == 0) 1 else -1) * (12f + k * 7f)
            c.drawArc(cx - r, cy - r, cx + r, cy + r, t * sp, 70f + k * 25f, false, p); c.drawArc(cx - r, cy - r, cx + r, cy + r, t * sp + 180f, 40f + k * 10f, false, p) }
        p.style = Paint.Style.FILL
        val pulse = 0.85f + 0.15f * sin(t * 2.2f)
        p.shader = RadialGradient(cx, cy, w * 0.13f * pulse, intArrayOf(Color.WHITE, a, Color.TRANSPARENT), floatArrayOf(0f, 0.4f, 1f), Shader.TileMode.CLAMP); c.drawCircle(cx, cy, w * 0.13f * pulse, p); p.shader = null
        p.color = Color.argb(150, Color.red(a), Color.green(a), Color.blue(a)); p.textSize = w * 0.035f; p.typeface = Typeface.MONOSPACE; p.textAlign = Paint.Align.CENTER
        c.drawText("Friday  ONLINE", cx, h * 0.72f, p)
        c.drawText(SimpleDateFormat("HH:mm", Locale.ENGLISH).format(Date(s.t.coerceAtLeast(1))), cx, h * 0.76f, p); p.textAlign = Paint.Align.LEFT
    }
    fun particles(c: Canvas, w: Int, h: Int, s: State) {
        bg(c, w, h, Color.rgb(6, 4, 20)); val a = accent
        if (s.parts.isEmpty()) { val r = java.util.Random(7); repeat(70) { s.parts.add(floatArrayOf(r.nextFloat() * w, r.nextFloat() * h, (r.nextFloat() - 0.5f) * 1.2f, -0.3f - r.nextFloat() * 1.1f, 1.5f + r.nextFloat() * 4f)) } }
        for (q in s.parts) { q[0] += q[2]; q[1] += q[3]; if (q[1] < -10) { q[1] = h + 10f; q[0] = (q[0] * 7919 % w + w) % w }; if (q[0] < 0) q[0] += w; if (q[0] > w) q[0] -= w }
        p.strokeWidth = 1.2f
        for (i in s.parts.indices) for (j in i + 1 until s.parts.size) { val A = s.parts[i]; val B = s.parts[j]; val dx = A[0] - B[0]; val dy = A[1] - B[1]; val d2 = dx * dx + dy * dy
            if (d2 < (w * 0.16f) * (w * 0.16f)) { p.color = Color.argb((60 * (1 - d2 / ((w * 0.16f) * (w * 0.16f)))).toInt(), Color.red(a), Color.green(a), Color.blue(a)); c.drawLine(A[0], A[1], B[0], B[1], p) } }
        for (q in s.parts) { p.color = Color.argb(200, Color.red(a), Color.green(a), Color.blue(a)); c.drawCircle(q[0], q[1], q[4], p) }
    }
    fun clock(c: Canvas, w: Int, h: Int, s: State) {
        bg(c, w, h); val a = accent; val d = Date(s.t.coerceAtLeast(1))
        p.typeface = Typeface.create("sans-serif-thin", Typeface.NORMAL); p.textAlign = Paint.Align.CENTER; p.color = Color.WHITE; p.textSize = w * 0.26f
        c.drawText(SimpleDateFormat("HH:mm", Locale.ENGLISH).format(d), w / 2f, h * 0.42f, p)
        p.textSize = w * 0.05f; p.color = a; c.drawText(SimpleDateFormat("EEEE, d MMMM", Locale.ENGLISH).format(d).uppercase(Locale.ROOT), w / 2f, h * 0.48f, p)
        val sec = (s.t / 1000 % 60).toInt(); p.style = Paint.Style.STROKE; p.strokeWidth = w * 0.008f; p.strokeCap = Paint.Cap.ROUND
        p.color = Color.argb(60, 255, 255, 255); c.drawCircle(w / 2f, h * 0.39f, w * 0.42f, p)
        p.color = a; c.drawArc(w / 2f - w * 0.42f, h * 0.39f - w * 0.42f, w / 2f + w * 0.42f, h * 0.39f + w * 0.42f, -90f, sec * 6f, false, p)
        p.style = Paint.Style.FILL; p.textAlign = Paint.Align.LEFT; p.typeface = Typeface.DEFAULT
    }
    fun matrix(c: Canvas, w: Int, h: Int, s: State) {
        c.drawColor(Color.rgb(0, 4, 0)); val cols = s.drops.size; val fs = w / cols.toFloat(); p.textSize = fs; p.typeface = Typeface.MONOSPACE
        val r = java.util.Random(s.t / 120)
        for (i in 0 until cols) { if (s.drops[i] < 0) s.drops[i] = (i * 37 % 23).toFloat()
            val y = s.drops[i]; for (k in 0 until 18) { val yy = (y - k) * fs; if (yy < 0) break
                p.color = if (k == 0) Color.rgb(200, 255, 200) else Color.argb(255 - k * 13, 0, 230, 90); c.drawText(((0x30A0 + r.nextInt(96)).toChar()).toString(), i * fs, yy, p) }
            s.drops[i] = if (y * fs > h + 18 * fs) 0f else y + 0.5f + (i % 3) * 0.25f }
    }
    fun parallax(c: Canvas, w: Int, h: Int, s: State) {
        val L = s.layers
        if (L?.bg == null) { hud(c, w, h, s); return }
        val dst = Rect(); val paint = Paint(Paint.FILTER_BITMAP_FLAG)
        fun layer(b: Bitmap?, depth: Float, over: Float) { if (b == null) return
            val ox = s.tiltX * depth; val oy = s.tiltY * depth; val ew = w * over; val eh = h * over
            dst.set((-(ew - w) / 2 + ox).toInt(), (-(eh - h) / 2 + oy).toInt(), ((w + (ew - w) / 2) + ox).toInt(), ((h + (eh - h) / 2) + oy).toInt()); c.drawBitmap(b, null, dst, paint) }
        layer(L.bg, -0.6f, 1.14f); layer(L.mid, -0.2f, 1.08f); layer(L.fg, 0.9f, 1.06f)
    }
    /** Software 3D (fallback when OpenGL is not available, and for previews). */
    fun soft3d(c: Canvas, w: Int, h: Int, s: State, mode: String) {
        bg(c, w, h, if (mode == "planet") Color.rgb(2, 4, 16) else Color.rgb(2, 10, 18))
        val r = java.util.Random(3); p.color = Color.argb(150, 255, 255, 255); repeat(140) { c.drawCircle(r.nextFloat() * w + s.tiltX * 0.3f, r.nextFloat() * h + s.tiltY * 0.3f, r.nextFloat() * 1.8f + 0.3f, p) }
        val t = (s.t % 3_600_000L) / 1000f; val yaw = t * 0.5f + s.tiltX / 40f; val pitch = 0.5f + s.tiltY / 60f
        val cx = w / 2f; val cy = h * 0.45f; val sc = w * 0.32f; val a = if (mode == "planet") Color.rgb(64, 160, 255) else accent
        val mesh = if (mode == "planet") sphereMesh else torusMesh
        val pts = ArrayList<FloatArray>(mesh.vertexCount)
        for (i in 0 until mesh.vertexCount) { val o = i * 6; val q = Mesh3D.project(mesh.data[o], mesh.data[o + 1], mesh.data[o + 2], yaw, pitch, cx, cy, sc)
            val n = Mesh3D.project(mesh.data[o + 3], mesh.data[o + 4], mesh.data[o + 5], yaw, pitch, 0f, 0f, 1f, 1000f); pts.add(floatArrayOf(q[0], q[1], q[2], -n[1] * 0.5f + 0.5f - n[2] * 0.5f)) }
        pts.sortByDescending { it[2] }
        for (q in pts) { if (q[2] > 0.6f && mode == "planet") continue; val lit = q[3].coerceIn(0.1f, 1f)
            p.color = Color.argb(220, (Color.red(a) * lit).toInt(), (Color.green(a) * lit).toInt(), (Color.blue(a) * lit).toInt()); c.drawCircle(q[0], q[1], w * 0.006f, p) }
        p.shader = RadialGradient(cx, cy, sc * 0.5f, intArrayOf(if (mode == "planet") Color.argb(60, 120, 200, 255) else Color.WHITE, Color.TRANSPARENT), null, Shader.TileMode.CLAMP); c.drawCircle(cx, cy, sc * 0.5f, p); p.shader = null
    }
    private val sphereMesh by lazy { Mesh3D.sphere(18, 28) }
    private val torusMesh by lazy { Mesh3D.torus(1f, 0.22f, 40, 12) }
}

/** OpenGL ES 2 scene on the wallpaper surface (own EGL context, drawn from the engine's handler). */
class GlScene(private val holder: SurfaceHolder, private val mode: String) {
    var ok = false; private set
    private var dpy: EGLDisplay = EGL14.EGL_NO_DISPLAY; private var ctx: EGLContext = EGL14.EGL_NO_CONTEXT; private var surf: EGLSurface = EGL14.EGL_NO_SURFACE
    private var prog = 0; private var w = 1; private var h = 1
    private val meshes = ArrayList<Triple<FloatBuffer, ShortBuffer, Int>>()
    private val proj = FloatArray(16); private val view = FloatArray(16); private val model = FloatArray(16); private val mvp = FloatArray(16); private val tmp = FloatArray(16)

    init {
        dpy = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
        val ver = IntArray(2); check(EGL14.eglInitialize(dpy, ver, 0, ver, 1))
        val cfgs = arrayOfNulls<EGLConfig>(1); val n = IntArray(1)
        EGL14.eglChooseConfig(dpy, intArrayOf(EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8, EGL14.EGL_DEPTH_SIZE, 16, EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT, EGL14.EGL_NONE), 0, cfgs, 0, 1, n, 0)
        check(n[0] > 0)
        ctx = EGL14.eglCreateContext(dpy, cfgs[0], EGL14.EGL_NO_CONTEXT, intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE), 0)
        surf = EGL14.eglCreateWindowSurface(dpy, cfgs[0], holder.surface, intArrayOf(EGL14.EGL_NONE), 0)
        check(surf != EGL14.EGL_NO_SURFACE && EGL14.eglMakeCurrent(dpy, surf, surf, ctx))
        prog = program(VS, FS)
        if (mode == "planet") { add(Mesh3D.sphere(32, 48, 1f)); add(Mesh3D.torus(1.7f, 0.04f, 96, 6)) }
        else { add(Mesh3D.torus(1f, 0.16f, 64, 16)); add(Mesh3D.torus(0.62f, 0.07f, 48, 12)); add(Mesh3D.sphere(16, 24, 0.34f)) }
        GLES20.glEnable(GLES20.GL_DEPTH_TEST)
        ok = true
    }
    private fun add(m: Mesh3D.Mesh) {
        val vb = ByteBuffer.allocateDirect(m.data.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer().apply { put(m.data); position(0) }
        val ib = ByteBuffer.allocateDirect(m.index.size * 2).order(ByteOrder.nativeOrder()).asShortBuffer().apply { put(m.index); position(0) }
        meshes.add(Triple(vb, ib, m.index.size))
    }
    fun resize(width: Int, height: Int) { w = width.coerceAtLeast(1); h = height.coerceAtLeast(1); if (!ok) return; EGL14.eglMakeCurrent(dpy, surf, surf, ctx); GLES20.glViewport(0, 0, w, h)
        Matrix.perspectiveM(proj, 0, 40f, w / h.toFloat(), 0.5f, 20f) }
    fun draw(t: Long, tx: Float, ty: Float) {
        if (!ok) return
        EGL14.eglMakeCurrent(dpy, surf, surf, ctx)
        GLES20.glClearColor(0.01f, 0.03f, 0.07f, 1f); GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT or GLES20.GL_DEPTH_BUFFER_BIT)
        GLES20.glUseProgram(prog)
        Matrix.setLookAtM(view, 0, tx * 1.2f, -ty * 1.2f, 6.5f, 0f, 0f, 0f, 0f, 1f, 0f)
        val sec = (t % 3_600_000L) / 1000f
        val colors = if (mode == "planet") listOf(floatArrayOf(0.25f, 0.55f, 1f), floatArrayOf(0.9f, 0.8f, 0.6f)) else listOf(floatArrayOf(0.2f, 0.85f, 1f), floatArrayOf(0.4f, 0.95f, 1f), floatArrayOf(0.85f, 1f, 1f))
        meshes.forEachIndexed { i, (vb, ib, count) ->
            Matrix.setIdentityM(model, 0)
            if (mode == "planet") { if (i == 1) Matrix.rotateM(model, 0, 72f, 1f, 0f, 0f); Matrix.rotateM(model, 0, sec * 12f, 0f, 1f, 0f) }
            else { Matrix.rotateM(model, 0, 20f + ty * 20f, 1f, 0f, 0f); Matrix.rotateM(model, 0, sec * (if (i == 1) -40f else 25f) + tx * 30f, 0f, 0f, 1f) }
            Matrix.multiplyMM(tmp, 0, view, 0, model, 0); Matrix.multiplyMM(mvp, 0, proj, 0, tmp, 0)
            GLES20.glUniformMatrix4fv(GLES20.glGetUniformLocation(prog, "uMvp"), 1, false, mvp, 0)
            GLES20.glUniformMatrix4fv(GLES20.glGetUniformLocation(prog, "uModel"), 1, false, model, 0)
            val col = colors[i % colors.size]; GLES20.glUniform3f(GLES20.glGetUniformLocation(prog, "uColor"), col[0], col[1], col[2])
            GLES20.glUniform1f(GLES20.glGetUniformLocation(prog, "uGlow"), if (mode != "planet" && i == 2) 1f else 0.25f)
            val aPos = GLES20.glGetAttribLocation(prog, "aPos"); val aNor = GLES20.glGetAttribLocation(prog, "aNor")
            vb.position(0); GLES20.glVertexAttribPointer(aPos, 3, GLES20.GL_FLOAT, false, 24, vb); GLES20.glEnableVertexAttribArray(aPos)
            vb.position(3); GLES20.glVertexAttribPointer(aNor, 3, GLES20.GL_FLOAT, false, 24, vb); GLES20.glEnableVertexAttribArray(aNor)
            ib.position(0); GLES20.glDrawElements(GLES20.GL_TRIANGLES, count, GLES20.GL_UNSIGNED_SHORT, ib)
        }
        EGL14.eglSwapBuffers(dpy, surf)
    }
    fun release() {
        if (dpy == EGL14.EGL_NO_DISPLAY) return
        try { EGL14.eglMakeCurrent(dpy, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT); EGL14.eglDestroySurface(dpy, surf); EGL14.eglDestroyContext(dpy, ctx); EGL14.eglTerminate(dpy) } catch (_: Throwable) {}
        dpy = EGL14.EGL_NO_DISPLAY; ok = false
    }
    private fun shader(type: Int, src: String): Int { val s = GLES20.glCreateShader(type); GLES20.glShaderSource(s, src); GLES20.glCompileShader(s); return s }
    private fun program(v: String, f: String): Int { val p = GLES20.glCreateProgram(); GLES20.glAttachShader(p, shader(GLES20.GL_VERTEX_SHADER, v)); GLES20.glAttachShader(p, shader(GLES20.GL_FRAGMENT_SHADER, f)); GLES20.glLinkProgram(p); return p }
    companion object {
        const val VS = "uniform mat4 uMvp; uniform mat4 uModel; attribute vec3 aPos; attribute vec3 aNor; varying vec3 vN; void main(){ vN = mat3(uModel) * aNor; gl_Position = uMvp * vec4(aPos,1.0); }"
        const val FS = "precision mediump float; uniform vec3 uColor; uniform float uGlow; varying vec3 vN; void main(){ vec3 n = normalize(vN); float d = max(dot(n, normalize(vec3(0.4,0.6,0.8))), 0.0); float rim = pow(1.0 - abs(n.z), 2.0); vec3 c = uColor * (0.18 + 0.82*d) + uColor * rim * 0.6 + vec3(uGlow*0.5); gl_FragColor = vec4(c, 1.0); }"
    }
}
