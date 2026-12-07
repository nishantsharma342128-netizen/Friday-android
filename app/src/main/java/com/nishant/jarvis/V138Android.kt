package com.nishant.jarvis

import android.Manifest
import android.app.Activity
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import java.util.concurrent.Executors

/**
 * v1.38 "Jarvis mere samne kya hai" — in-app live camera (CameraX, back camera, JARVIS HUD). Auto-captures once the view is steady ~1.2 s
 * (or 📸 tap), sends the frame to Gemini vision with his key (what it is, brand, use, facts, India price, safety, label) or, offline / 429 /
 * no key, ML Kit on-device image labels + the v1.37 OCR. Follow-ups on the same frame ("aur batao", "kitne ka hai", "kahan milega").
 * Live mode: describes each new steady object, max 1 Gemini call / 4 s, stops after 60 s with nothing new. The camera is released on
 * pause/exit; frames live only in memory (dropped 60 s after the screen closes) unless he says "save kar" → Pictures/JARVIS.
 */
object CameraVision {
    val rate = VisionRate(4000L)
    @Volatile var lastJpeg: ByteArray? = null
    @Volatile var lastCard: String = ""
    @Volatile var lastAt = 0L
    @Volatile var pendingAsk: CameraVisionParser.Ask? = null

    fun online(ctx: Context) = ScreenReader.online(ctx)

    /** Parser seam for Assistant / Actions / Telegram. */
    fun parse(text: String): CameraVisionParser.Ask? = CameraVisionParser.parse(text, CameraCtx.active(), CameraCtx.screenOpen)

    /** Voice / typed entry point. */
    fun handle(ctx0: Context, ask: CameraVisionParser.Ask) {
        val ctx = ctx0.applicationContext ?: ctx0
        val act = CameraVisionActivity.instance
        if (act != null) { Handler(Looper.getMainLooper()).post { act.onAsk(ask) }; return }
        when (ask.kind) {
            CameraVisionParser.Kind.CLOSE, CameraVisionParser.Kind.LIVE_OFF -> { Assistant.say("Camera pehle se band hai."); return }
            CameraVisionParser.Kind.SAVE -> { val j = freshJpeg(); if (j == null) Assistant.say("Save karne ke liye abhi koi photo nahi hai. 'Mere samne kya hai' bolo, phir 'save kar'.") else Assistant.say(saveJpeg(ctx, j)); return }
            CameraVisionParser.Kind.MORE, CameraVisionParser.Kind.PRICE, CameraVisionParser.Kind.WHERE, CameraVisionParser.Kind.ASK -> {
                val j = freshJpeg()
                if (j != null) { Thread { val a = followUpOffScreen(ctx, ask, j); finishLog(ActionTrigger.now().source, ask, a); Assistant.say(a.spoken) }.start(); return }
            }
            else -> {}
        }
        open(ctx, ask)
    }

    fun open(ctx: Context, ask: CameraVisionParser.Ask) {
        pendingAsk = ask
        val src = ActionTrigger.now().source
        try {
            ctx.startActivity(Intent(ctx, CameraVisionActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                .putExtra(CameraVisionActivity.EXTRA_Q, ask.question).putExtra(CameraVisionActivity.EXTRA_SRC, src.name))
        } catch (e: Exception) { Assistant.say("Camera screen nahi khul paayi: ${e.message?.take(40)}") }
    }

    fun freshJpeg(): ByteArray? { val j = lastJpeg ?: return null; if (CameraVisionActivity.instance == null && System.currentTimeMillis() - lastAt > CameraCtx.WINDOW_MS) { lastJpeg = null; return null }; return j }

    private fun followUpOffScreen(ctx: Context, ask: CameraVisionParser.Ask, jpg: ByteArray): CameraEngine.Answer {
        val hasKey = V146J2Cam.hasKey(ctx); val net = online(ctx)
        return CameraEngine.answer(CameraEngine.Input(ask, hasKey, net, previous = lastCard), null, null, gemini(jpg)).also { CameraCtx.lastAnswerAt = System.currentTimeMillis() }
    }

    /** Gemini seam with the camera prompt; waits out the 4 s gate for user-initiated asks. */
    fun gemini(jpg: ByteArray, wait: Boolean = true): (String) -> String = { prompt ->
        val now = System.currentTimeMillis()
        if (wait) { val w = rate.waitMs(now); if (w > 0) try { Thread.sleep(w) } catch (_: InterruptedException) {} }
        rate.mark(System.currentTimeMillis())
        try { V146J2Cam.ask(prompt, jpg) } catch (e: NetError) { throw CameraEngine.VisionError(e.code, e.message ?: "") }   // v1.46: Gemini → Groq → OpenRouter
    }

    fun finishLog(src: ActionSource, ask: CameraVisionParser.Ask, a: CameraEngine.Answer) {
        try { ActionLog.add(ActionLog.Entry(System.currentTimeMillis(), src, "📷 Camera se dekha · ${a.source.label}", ask.question.take(60),
            a.source != CameraEngine.Source.NOTHING && a.source != CameraEngine.Source.DARK, a.note)) } catch (_: Throwable) {}
        try { Assistant.addLog("SYS", a.card) } catch (_: Throwable) {}
    }

    /** Only on his word ("save kar" / 💾). Pictures/JARVIS. */
    fun saveJpeg(ctx: Context, jpg: ByteArray): String = try {
        val name = "JARVIS_" + java.text.SimpleDateFormat("yyyyMMdd_HHmmss", java.util.Locale.US).format(java.util.Date()) + ".jpg"
        val v = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, name); put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
            if (Build.VERSION.SDK_INT >= 29) put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/Friday")
        }
        val uri = ctx.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, v) ?: throw IllegalStateException("no uri")
        ctx.contentResolver.openOutputStream(uri)?.use { it.write(jpg) } ?: throw IllegalStateException("no stream")
        "Photo save ho gayi, Pictures / Friday mein."
    } catch (e: Exception) { "Photo save nahi hui: ${e.message?.take(40)}" }

    /** Telegram: the camera never opens remotely (privacy + Android blocks background camera). */
    const val TELEGRAM_REPLY = "📷 Camera sirf phone pe khulta hai. Phone pe bolo \"Jarvis mere samne kya hai\". Privacy ke liye Telegram se camera on nahi hota."
}

/** JARVIS HUD camera screen: preview slot + reticle + glass answer card + chips + controls. Built separately so tests can render it. */
class CameraHud(val ctx: Context) {
    private fun dp(v: Int) = Ui.dp(ctx, v)
    val root = FrameLayout(ctx).apply { setBackgroundColor(Color.BLACK) }
    val previewSlot = FrameLayout(ctx)
    val reticle = ReticleView(ctx)
    val status: TextView
    val card: TextView
    val cardBox: LinearLayout
    val chips: LinearLayout
    val btnClose: TextView; val btnFlip: TextView; val btnLive: TextView; val btnShot: TextView; val btnSave: TextView
    val chipMore: TextView; val chipPrice: TextView; val chipWhere: TextView

    private fun round(s: String, sizeDp: Int, bg: Int, stroke: Int, sp: Float) = TextView(ctx).apply {
        text = s; textSize = sp; gravity = Gravity.CENTER; setTextColor(Color.WHITE)
        background = UiKit.bg(ctx, bg, sizeDp / 2, stroke, 1.5f); layoutParams = LinearLayout.LayoutParams(dp(sizeDp), dp(sizeDp))
    }
    private fun chip(s: String) = TextView(ctx).apply {
        text = s; textSize = 14f; setTextColor(Color.WHITE); typeface = Typeface.DEFAULT_BOLD; setPadding(dp(14), dp(8), dp(14), dp(8))
        background = UiKit.bg(ctx, 0x6604717F, 18, 0xFF2FD3E0.toInt(), 1f)
        layoutParams = LinearLayout.LayoutParams(-2, -2).apply { rightMargin = dp(8) }
    }

    init {
        root.addView(previewSlot, FrameLayout.LayoutParams(-1, -1))
        root.addView(reticle, FrameLayout.LayoutParams(-1, -1))
        // top bar
        val top = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dp(14), dp(34), dp(14), dp(22))
            background = android.graphics.drawable.GradientDrawable(android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(0xE6000000.toInt(), 0x99000000.toInt(), 0x00000000)) }
        btnClose = round("✕", 44, 0x99051B21.toInt(), 0xFF2FD3E0.toInt(), 18f)
        val title = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL }
        title.addView(TextView(ctx).apply { text = "Friday · CAMERA VISION"; textSize = 14f; letterSpacing = 0.12f; setTextColor(0xFF7FF3FF.toInt()); typeface = Typeface.DEFAULT_BOLD; gravity = Gravity.CENTER })
        status = TextView(ctx).apply { text = "● Cheez ko frame mein rakho, hilao mat…"; textSize = 13f; setTextColor(0xFFFCC565.toInt()); gravity = Gravity.CENTER; setPadding(0, dp(2), 0, 0) }
        title.addView(status)
        btnFlip = round("🔄", 44, 0x99051B21.toInt(), 0xFF2FD3E0.toInt(), 18f)
        top.addView(btnClose); top.addView(title, LinearLayout.LayoutParams(0, -2, 1f)); top.addView(btnFlip)
        root.addView(top, FrameLayout.LayoutParams(-1, -2, Gravity.TOP))
        // bottom: glass card + chips + controls
        val bottom = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(12), dp(28), dp(12), dp(18))
            background = android.graphics.drawable.GradientDrawable(android.graphics.drawable.GradientDrawable.Orientation.BOTTOM_TOP, intArrayOf(0xCC000000.toInt(), 0x66000000, 0x00000000)) }
        cardBox = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(16), dp(12), dp(16), dp(12)); background = UiKit.bg(ctx, 0xD90A343F.toInt(), 22, 0xFF2FD3E0.toInt(), 1.2f) }
        cardBox.addView(TextView(ctx).apply { text = "Friday"; textSize = 11f; letterSpacing = 0.2f; setTextColor(0xFF7FF3FF.toInt()); typeface = Typeface.DEFAULT_BOLD })
        card = TextView(ctx).apply { text = "Steady rakho, main khud dekh lunga. Ya 📸 dabao."; textSize = 16f; setTextColor(Color.WHITE); setLineSpacing(0f, 1.15f) }
        val sc = object : ScrollView(ctx) {
            override fun onMeasure(w: Int, h: Int) { super.onMeasure(w, View.MeasureSpec.makeMeasureSpec(dp(250), View.MeasureSpec.AT_MOST)) }
        }
        sc.addView(card); cardBox.addView(sc)
        chips = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, dp(10), 0, 0) }
        chipMore = chip("➕ Aur batao"); chipPrice = chip("💰 Kitne ka?"); chipWhere = chip("🛒 Kahan milega?")
        chips.addView(chipMore); chips.addView(chipPrice); chips.addView(chipWhere)
        cardBox.addView(HorizontalScrollView(ctx).apply { isHorizontalScrollBarEnabled = false; addView(chips) })
        bottom.addView(cardBox, LinearLayout.LayoutParams(-1, -2))
        val ctr = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER; setPadding(0, dp(14), 0, 0) }
        btnLive = TextView(ctx).apply { text = "LIVE  OFF"; textSize = 13f; setTextColor(Color.WHITE); typeface = Typeface.DEFAULT_BOLD; gravity = Gravity.CENTER
            background = UiKit.bg(ctx, 0x99051B21.toInt(), 22, 0xFF2FD3E0.toInt(), 1.2f); layoutParams = LinearLayout.LayoutParams(dp(96), dp(44)) }
        btnShot = TextView(ctx).apply { text = "📸"; textSize = 26f; gravity = Gravity.CENTER; background = UiKit.bg(ctx, 0xFFFA963D.toInt(), 38, Color.WHITE, 4f)
            layoutParams = LinearLayout.LayoutParams(dp(76), dp(76)).apply { leftMargin = dp(26); rightMargin = dp(26) } }
        btnSave = TextView(ctx).apply { text = "💾 Save"; textSize = 13f; setTextColor(Color.WHITE); typeface = Typeface.DEFAULT_BOLD; gravity = Gravity.CENTER
            background = UiKit.bg(ctx, 0x99051B21.toInt(), 22, 0xFF2FD3E0.toInt(), 1.2f); layoutParams = LinearLayout.LayoutParams(dp(96), dp(44)) }
        ctr.addView(btnLive); ctr.addView(btnShot); ctr.addView(btnSave)
        bottom.addView(ctr)
        root.addView(bottom, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))
        showChips(false)
    }
    fun showChips(on: Boolean) { chips.visibility = if (on) View.VISIBLE else View.GONE }
    fun setLive(on: Boolean) {
        btnLive.text = if (on) "🔴 LIVE ON" else "LIVE  OFF"
        btnLive.background = UiKit.bg(ctx, if (on) 0xCCB3261E.toInt() else 0x99051B21.toInt(), 22, if (on) 0xFFFF7A6B.toInt() else 0xFF2FD3E0.toInt(), 1.2f)
        reticle.live = on; reticle.invalidate()
    }
}

/** Corner brackets + scan line + tiny HUD ticks (Iron-Man style), drawn over the preview. */
class ReticleView(ctx: Context) : View(ctx) {
    var live = false
    var scanning = true
    var clock: () -> Long = { System.currentTimeMillis() }
    var animate = true
    private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val f = Paint(Paint.ANTI_ALIAS_FLAG)
    override fun onDraw(c: Canvas) {
        val w = width.toFloat(); val h = height.toFloat(); if (w <= 0f) return
        val d = resources.displayMetrics.density
        val bw = w * 0.74f; val bh = bw * 1.05f; val l = (w - bw) / 2; val t = h * 0.36f - bh / 2
        val r = RectF(l, t, l + bw, t + bh)
        val col = if (live) 0xFFFF7A6B.toInt() else 0xFF2FD3E0.toInt()
        p.color = col; p.strokeWidth = 3.5f * d; val k = 34f * d
        c.drawLine(r.left, r.top, r.left + k, r.top, p); c.drawLine(r.left, r.top, r.left, r.top + k, p)
        c.drawLine(r.right, r.top, r.right - k, r.top, p); c.drawLine(r.right, r.top, r.right, r.top + k, p)
        c.drawLine(r.left, r.bottom, r.left + k, r.bottom, p); c.drawLine(r.left, r.bottom, r.left, r.bottom - k, p)
        c.drawLine(r.right, r.bottom, r.right - k, r.bottom, p); c.drawLine(r.right, r.bottom, r.right, r.bottom - k, p)
        p.strokeWidth = 1f * d; p.color = (col and 0x00FFFFFF) or 0x55000000
        c.drawCircle(r.centerX(), r.centerY(), 10f * d, p)
        c.drawLine(r.centerX() - 22f * d, r.centerY(), r.centerX() - 14f * d, r.centerY(), p); c.drawLine(r.centerX() + 14f * d, r.centerY(), r.centerX() + 22f * d, r.centerY(), p)
        if (scanning) {
            val ph = ((clock() % 2400L) / 2400f); val y = r.top + bh * (if (ph < 0.5f) ph * 2 else 2 - ph * 2)
            f.shader = android.graphics.LinearGradient(r.left, y, r.right, y, intArrayOf(0x002FD3E0, (col and 0x00FFFFFF) or 0xCC000000.toInt(), 0x002FD3E0), null, android.graphics.Shader.TileMode.CLAMP)
            c.drawRect(r.left, y - 1.5f * d, r.right, y + 1.5f * d, f); f.shader = null
            if (animate) postInvalidateDelayed(33)
        }
        f.color = (col and 0x00FFFFFF) or 0xAA000000.toInt(); f.textSize = 10f * d; f.typeface = Typeface.MONOSPACE
        c.drawText(if (live) "LIVE · NEW OBJECTS" else "LOCK · STEADY 1.2s", r.left, r.bottom + 16f * d, f)
    }
}

class CameraVisionActivity : Activity(), LifecycleOwner {
    companion object {
        const val EXTRA_Q = "q"; const val EXTRA_SRC = "src"; private const val REQ = 4138
        @Volatile var instance: CameraVisionActivity? = null
        /** Tiny luma signature (16x12) of a Y plane. */
        fun signature(y: java.nio.ByteBuffer, w: Int, h: Int, rowStride: Int, pixStride: Int): IntArray {
            val out = IntArray(16 * 12); var i = 0
            for (gy in 0 until 12) for (gx in 0 until 16) {
                val x = (gx * 2 + 1) * w / 32; val yy = (gy * 2 + 1) * h / 24
                val idx = yy * rowStride + x * pixStride
                out[i++] = if (idx < y.limit()) (y.get(idx).toInt() and 0xFF) else 0
            }
            return out
        }
    }
    private val registry = LifecycleRegistry(this)
    override fun getLifecycle(): Lifecycle = registry
    lateinit var hud: CameraHud
    private var preview: androidx.camera.view.PreviewView? = null
    private var provider: androidx.camera.lifecycle.ProcessCameraProvider? = null
    private val analysisExec = Executors.newSingleThreadExecutor()
    private val work = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private val meter = SteadyMeter()
    private val live = LiveIdle(60_000L)
    @Volatile private var busy = false
    @Volatile private var firstDone = false
    @Volatile private var lastSig: IntArray? = null
    @Volatile private var lastMean = 128
    private var back = true
    private var question = "Mere samne kya hai"
    private var openSrc = ActionSource.VOICE
    private var lastBitmap: Bitmap? = null
    private var prevCard = ""

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        registry.currentState = Lifecycle.State.CREATED
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        instance = this
        question = intent.getStringExtra(EXTRA_Q)?.takeIf { it.isNotBlank() } ?: question
        openSrc = try { ActionSource.valueOf(intent.getStringExtra(EXTRA_SRC) ?: "VOICE") } catch (_: Exception) { ActionSource.VOICE }
        hud = CameraHud(this)
        setContentView(hud.root)
        hud.btnClose.setOnClickListener { finish() }
        hud.btnFlip.setOnClickListener { flip() }
        hud.btnShot.setOnClickListener { capture(CameraVisionParser.Ask(CameraVisionParser.Kind.AGAIN, "Ye kya hai"), ActionSource.BUTTON, user = true) }
        hud.btnLive.setOnClickListener { setLive(!live.on, ActionSource.BUTTON) }
        hud.btnSave.setOnClickListener { save() }
        hud.chipMore.setOnClickListener { follow(CameraVisionParser.Ask(CameraVisionParser.Kind.MORE, "Aur batao"), ActionSource.BUTTON) }
        hud.chipPrice.setOnClickListener { follow(CameraVisionParser.Ask(CameraVisionParser.Kind.PRICE, "Ye kitne ka hai"), ActionSource.BUTTON) }
        hud.chipWhere.setOnClickListener { follow(CameraVisionParser.Ask(CameraVisionParser.Kind.WHERE, "Ye kahan milega"), ActionSource.BUTTON) }
        if (!granted()) askPermission()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        intent.getStringExtra(EXTRA_Q)?.takeIf { it.isNotBlank() }?.let { q -> question = q; if (firstDone) capture(CameraVisionParser.Ask(CameraVisionParser.Kind.LOOK, q), openSrc, user = true) }
    }

    private fun granted() = Build.VERSION.SDK_INT < 23 || checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED

    private fun askPermission() {
        hud.status.text = "Camera permission chahiye"
        hud.card.text = "📷 Camera permission\nFriday ko aapke samne ki cheez dekhne ke liye camera chahiye. Photo sirf jawab ke liye phone ki memory mein rehti hai — kahin save nahi hoti, jab tak aap \"save kar\" na bolo."
        Assistant.say("Samne ki cheez dekhne ke liye camera ki permission do. Photo kahin save nahi hogi.")
        if (Build.VERSION.SDK_INT >= 23) requestPermissions(arrayOf(Manifest.permission.CAMERA), REQ)
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode != REQ) return
        if (grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED) { if (registry.currentState.isAtLeast(Lifecycle.State.RESUMED)) startCamera() }
        else {
            hud.status.text = "Camera permission nahi mili"
            hud.card.text = "🔒 Camera permission nahi mili\nSettings → Apps → Friday → Permissions → Camera → Allow. Phir \"Friday mere samne kya hai\" bolo."
            Assistant.say("Camera permission nahi mili. Settings mein Friday ko camera allow karo.")
        }
    }

    override fun onResume() {
        super.onResume()
        registry.currentState = Lifecycle.State.RESUMED
        CameraCtx.screenOpen = true
        if (granted()) startCamera()
    }

    override fun onPause() {
        super.onPause()
        CameraCtx.screenOpen = false
        CameraCtx.lastAnswerAt = if (prevCard.isNotBlank()) System.currentTimeMillis() else CameraCtx.lastAnswerAt
        CameraVision.lastAt = System.currentTimeMillis()
        if (live.on) setLive(false, null, quiet = true)
        releaseCamera()
        registry.currentState = Lifecycle.State.CREATED
    }

    override fun onDestroy() {
        releaseCamera()
        registry.currentState = Lifecycle.State.DESTROYED
        if (instance === this) instance = null
        try { analysisExec.shutdownNow(); work.shutdown() } catch (_: Exception) {}
        Offline.close()
        lastBitmap?.let { b -> main.postDelayed({ try { b.recycle() } catch (_: Exception) {} }, 2000) }
        lastBitmap = null
        super.onDestroy()
    }

    private fun releaseCamera() { try { provider?.unbindAll() } catch (_: Exception) {} }

    private fun startCamera() {
        if (preview == null) {
            preview = androidx.camera.view.PreviewView(this).apply { implementationMode = androidx.camera.view.PreviewView.ImplementationMode.COMPATIBLE; scaleType = androidx.camera.view.PreviewView.ScaleType.FILL_CENTER }
            hud.previewSlot.addView(preview, FrameLayout.LayoutParams(-1, -1))
        }
        val f = try { androidx.camera.lifecycle.ProcessCameraProvider.getInstance(this) } catch (e: Exception) { fail(e); return }
        f.addListener({
            try {
                val p = f.get(); provider = p
                if (!registry.currentState.isAtLeast(Lifecycle.State.RESUMED)) return@addListener
                val pv = androidx.camera.core.Preview.Builder().build().also { it.setSurfaceProvider(preview!!.surfaceProvider) }
                val an = androidx.camera.core.ImageAnalysis.Builder().setBackpressureStrategy(androidx.camera.core.ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST).build()
                an.setAnalyzer(analysisExec) { img -> try { onFrame(img) } catch (_: Throwable) {} finally { img.close() } }
                var sel = if (back) androidx.camera.core.CameraSelector.DEFAULT_BACK_CAMERA else androidx.camera.core.CameraSelector.DEFAULT_FRONT_CAMERA
                if (!p.hasCamera(sel)) { back = !back; sel = if (back) androidx.camera.core.CameraSelector.DEFAULT_BACK_CAMERA else androidx.camera.core.CameraSelector.DEFAULT_FRONT_CAMERA }
                p.unbindAll()
                p.bindToLifecycle(this, sel, pv, an)
                meter.reset()
                hud.status.text = if (firstDone) (if (live.on) "🔴 Live: nayi cheez dikhao" else "📸 dabao ya bolo \"ab ye?\"") else "● Cheez ko frame mein rakho, hilao mat…"
            } catch (e: Exception) { fail(e) }
        }, mainExec())
    }
    private fun mainExec(): java.util.concurrent.Executor = if (Build.VERSION.SDK_INT >= 28) mainExecutor else java.util.concurrent.Executor { main.post(it) }

    private fun fail(e: Exception) {
        hud.status.text = "Camera nahi khula"
        hud.card.text = "⚠️ Camera nahi khul paaya: ${e.message?.take(60) ?: e.javaClass.simpleName}\nKoi aur app camera use kar rahi ho to band karo, phir dobara bolo."
    }

    private fun flip() { back = !back; meter.reset(); releaseCamera(); startCamera(); hud.status.text = if (back) "Back camera" else "Front camera" }

    private fun onFrame(img: androidx.camera.core.ImageProxy) {
        val pl = img.planes.firstOrNull() ?: return
        val sig = signature(pl.buffer, img.width, img.height, pl.rowStride, pl.pixelStride)
        lastSig = sig; lastMean = SteadyMeter.mean(sig)
        val now = System.currentTimeMillis()
        if (live.tick(now)) main.post { setLive(false, null, idle = true) }
        if (busy) return
        val steady = meter.feed(sig, now)
        if (!steady) return
        if (!firstDone) { main.post { if (!busy && !firstDone) capture(CameraVisionParser.Ask(CameraVisionParser.Kind.LOOK, question), openSrc, user = true) }; return }
        if (live.on && meter.isNew(sig) && CameraVision.rate.allow(now) && lastMean >= 18) main.post { if (!busy && live.on) capture(CameraVisionParser.Ask(CameraVisionParser.Kind.AGAIN, "Ab ye?"), ActionSource.BUTTON, user = false) }
    }

    /** Voice follow-ups while the screen is open. */
    fun onAsk(ask: CameraVisionParser.Ask) {
        val src = ActionTrigger.now().source.let { if (it == ActionSource.UNKNOWN) ActionSource.VOICE else it }
        when (ask.kind) {
            CameraVisionParser.Kind.CLOSE -> { Assistant.say("Camera band."); finish() }
            CameraVisionParser.Kind.FLIP -> flip()
            CameraVisionParser.Kind.SAVE -> save()
            CameraVisionParser.Kind.LIVE_ON -> setLive(true, src)
            CameraVisionParser.Kind.LIVE_OFF -> setLive(false, src)
            CameraVisionParser.Kind.MORE, CameraVisionParser.Kind.PRICE, CameraVisionParser.Kind.WHERE, CameraVisionParser.Kind.ASK -> follow(ask, src)
            CameraVisionParser.Kind.LOOK, CameraVisionParser.Kind.AGAIN -> capture(ask, src, user = true)
        }
    }

    private fun setLive(on: Boolean, src: ActionSource?, idle: Boolean = false, quiet: Boolean = false) {
        if (on) { live.start(System.currentTimeMillis()); lastSig?.let { meter.described(it) } } else live.stop()
        hud.setLive(on)
        hud.status.text = when { on -> "🔴 Live: nayi cheez dikhao, main batata rahunga"; idle -> "Live band (1 min se kuch naya nahi)"; else -> "Live band" }
        if (!quiet) Assistant.say(when { on -> "Live mode on. Nayi cheez dikhao, main batata rahunga."; idle -> "Ek minute se kuch naya nahi dikha, live mode band kar diya."; else -> "Live mode band." })
        if (src != null) try { ActionLog.add(ActionLog.Entry(System.currentTimeMillis(), src, if (on) "📷 Camera live ON" else "📷 Camera live OFF", "", true, "")) } catch (_: Throwable) {}
    }

    private fun save() {
        val b = lastBitmap
        val j = if (b != null && !b.isRecycled) PowerPack.jpeg(b, 2048) else CameraVision.lastJpeg
        if (j == null) { Assistant.say("Pehle kuch dekhne do, phir save karunga."); return }
        work.execute { val msg = CameraVision.saveJpeg(this, j); main.post { hud.status.text = "💾 " + msg }; Assistant.say(msg)
            try { ActionLog.add(ActionLog.Entry(System.currentTimeMillis(), ActionSource.BUTTON, "📷 Camera photo save", "", msg.startsWith("Photo save ho"), msg.take(60))) } catch (_: Throwable) {} }
    }

    private fun grab(): Bitmap? = try { preview?.bitmap } catch (_: Exception) { null }

    private fun capture(ask: CameraVisionParser.Ask, src: ActionSource, user: Boolean) {
        if (busy) return
        val bmp = grab()
        if (bmp == null) { if (user && firstDone) Assistant.say("Abhi camera se photo nahi mili, ek second ruk ke phir bolo."); return }
        busy = true; firstDone = true
        val sig = lastSig; if (sig != null) meter.described(sig)
        if (live.on) live.sawNew(System.currentTimeMillis())
        lastBitmap?.let { old -> if (old !== bmp) try { old.recycle() } catch (_: Exception) {} }
        lastBitmap = bmp
        hud.status.text = "🔎 Dekh raha hoon…"; hud.reticle.scanning = true; hud.reticle.invalidate()
        val dark = lastMean < 18
        work.execute {
            val jpg = PowerPack.jpeg(bmp, 1024)
            CameraVision.lastJpeg = jpg; CameraVision.lastAt = System.currentTimeMillis()
            val hasKey = V146J2Cam.hasKey(this); val net = CameraVision.online(this)
            val now = System.currentTimeMillis()
            val rateOk = user || CameraVision.rate.allow(now)
            val a = try {
                CameraEngine.answer(CameraEngine.Input(ask.copy(kind = CameraVisionParser.Kind.LOOK), hasKey, net, rateOk, dark = dark),
                    seen = { Offline.seen(bmp) }, ocr = { ScreenOcr.read(bmp) }, gemini = CameraVision.gemini(jpg, wait = user))
            } catch (e: Exception) { CameraEngine.Answer("Dekhne mein dikkat aayi: ${e.message?.take(40)}", "⚠️ Camera vision fail", CameraEngine.Source.NOTHING) }
            show(ask, a, src, live = !user)
        }
    }

    private fun follow(ask: CameraVisionParser.Ask, src: ActionSource) {
        val jpg = CameraVision.lastJpeg
        if (jpg == null || prevCard.isBlank()) { capture(CameraVisionParser.Ask(CameraVisionParser.Kind.LOOK, ask.question), src, user = true); return }
        if (busy) return
        busy = true; hud.status.text = "🔎 Soch raha hoon…"
        work.execute {
            val a = try {
                CameraEngine.answer(CameraEngine.Input(ask, V146J2Cam.hasKey(this), CameraVision.online(this), previous = prevCard), null, null, CameraVision.gemini(jpg))
            } catch (e: Exception) { CameraEngine.Answer("Jawab nahi mila: ${e.message?.take(40)}", "⚠️ Follow-up fail", CameraEngine.Source.NOTHING) }
            show(ask, a, src, live = false, followUp = true)
        }
    }

    private fun show(ask: CameraVisionParser.Ask, a: CameraEngine.Answer, src: ActionSource, live: Boolean, followUp: Boolean = false) {
        CameraVision.finishLog(src, ask, a)
        CameraCtx.lastAnswerAt = System.currentTimeMillis()
        main.post {
            busy = false
            if (!followUp) { prevCard = a.card; CameraVision.lastCard = a.card }
            hud.card.text = if (followUp) a.card + "\n\n— pehle —\n" + prevCard else (if (live) "🔴 Ab: " else "") + a.card
            (hud.card.parent as? ScrollView)?.scrollTo(0, 0)
            hud.showChips(a.source == CameraEngine.Source.GEMINI || prevCard.isNotBlank())
            hud.reticle.scanning = this.live.on
            hud.status.text = when {
                this.live.on -> "🔴 Live: nayi cheez dikhao"
                a.source == CameraEngine.Source.GEMINI -> "✅ Gemini · bolo \"aur batao\""
                else -> "✅ Offline andaza · 📸 dobara ya \"ab ye?\""
            }
            Assistant.say((if (live) "Ab ye: " else "") + a.spoken)
        }
    }

    /** ML Kit on-device image labeling (Play services model, ~0 APK cost; offline once Play services has it). */
    object Offline {
        private var labeler: com.google.mlkit.vision.label.ImageLabeler? = null
        fun seen(b: Bitmap): CameraEngine.Seen {
            val img = com.google.mlkit.vision.common.InputImage.fromBitmap(b, 0)
            val labels = try {
                val l = labeler ?: com.google.mlkit.vision.label.ImageLabeling.getClient(com.google.mlkit.vision.label.defaults.ImageLabelerOptions.DEFAULT_OPTIONS).also { labeler = it }
                com.google.android.gms.tasks.Tasks.await(l.process(img), 6, java.util.concurrent.TimeUnit.SECONDS).map { it.text to it.confidence }
            } catch (_: Throwable) { emptyList() }
            // ML Kit object detection was tried and dropped: its bundled native pipeline added ~43 MB to the APK (58 MB total); labels + OCR cover it
            return CameraEngine.Seen(labels, emptyList())
        }
        fun close() { try { labeler?.close() } catch (_: Throwable) {}; labeler = null }
    }
}
