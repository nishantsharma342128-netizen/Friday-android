package com.nishant.jarvis

import android.app.Activity
import android.app.WallpaperManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Typeface
import android.media.MediaMetadataRetriever
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.VideoView
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import kotlin.concurrent.thread

/** v1.37 downloaded loops: filesDir/wallpapers/loops, one clip per id, trimmed by [LiveVideoCache]; Commons needs our User-Agent. */
object LiveVideoStore {
    fun dir(ctx: Context) = File(WallStore.dir(ctx), "loops").apply { mkdirs() }
    fun file(ctx: Context, v: LiveVideo) = File(dir(ctx), v.fileName())
    fun cached(ctx: Context, v: LiveVideo): File? = file(ctx, v).takeIf { it.isFile && it.length() > 0 && !File(it.path + ".part").exists() }
    /** Seam for tests. Returns the finished file or throws. */
    @Volatile var fetch: (Context, LiveVideo, (Int) -> Unit) -> File = { ctx, v, progress -> download(ctx, v, progress) }

    private fun download(ctx: Context, v: LiveVideo, progress: (Int) -> Unit): File {
        val out = file(ctx, v); val part = File(out.path + ".part")
        var url = v.url; var c: HttpURLConnection? = null
        try {
            for (hop in 0 until 4) {
                c = (URL(url).openConnection() as HttpURLConnection).apply { connectTimeout = 15_000; readTimeout = 30_000; instanceFollowRedirects = true; setRequestProperty("User-Agent", LiveVideos.USER_AGENT) }
                val code = c.responseCode
                if (code in 300..399) { url = c.getHeaderField("Location") ?: break; c.disconnect(); continue }
                if (code !in 200..299) throw NetError(code, "video download $code")
                break
            }
            val conn = c ?: throw NetError(0, "no connection")
            val total = conn.contentLengthLong
            if (total > LiveVideos.MAX_BYTES) throw NetError(413, "too big")
            var got = 0L; var last = -1
            conn.inputStream.use { inp -> part.outputStream().use { o ->
                val buf = ByteArray(64 * 1024)
                while (true) { val n = inp.read(buf); if (n < 0) break; o.write(buf, 0, n); got += n
                    if (got > LiveVideos.MAX_BYTES) throw NetError(413, "too big")
                    if (total > 0) { val pc = (got * 100 / total).toInt(); if (pc != last) { last = pc; progress(pc) } } }
            } }
            if (!LiveVideoCache.complete(got, total)) throw NetError(0, "incomplete")
            if (out.exists()) out.delete(); part.renameTo(out); out.setLastModified(System.currentTimeMillis())
            trim(ctx)
            return out
        } catch (e: Exception) { part.delete(); throw e } finally { try { c?.disconnect() } catch (_: Exception) {} }
    }
    fun trim(ctx: Context) {
        val inUse = try { ctx.getSharedPreferences("jarvis_wall", Context.MODE_PRIVATE).getString("loop_in_use", null) } catch (_: Exception) { null }
        val fs = dir(ctx).listFiles().orEmpty().filter { it.isFile && !it.name.endsWith(".part") }
        LiveVideoCache.toDelete(fs.map { LiveVideoCache.F(it.name, it.length(), it.lastModified()) }, inUse).forEach { File(dir(ctx), it).delete() }
    }
    /** Copy into the video wallpaper's file and open the system "Set wallpaper" screen (or switch instantly if JARVIS Video is already set). */
    fun setAsWallpaper(ctx: Context, v: LiveVideo, f: File): String {
        ctx.getSharedPreferences("jarvis_wall", Context.MODE_PRIVATE).edit().putString("loop_in_use", f.name).apply()
        f.setLastModified(System.currentTimeMillis())
        return LiveWall.useVideo(ctx, f).replace(WallLive.label("video"), "${v.emoji} ${v.label}")
    }
}

/**
 * v1.37 live wallpaper preview: a built-in preset animating full screen, or a free-licence loop playing muted. One tap → Android's own
 * "Set wallpaper" screen (Android always asks once for a live wallpaper). Lock screen: only a still frame (stock Android / One UI don't run
 * another app's live wallpaper on the lock screen — said in-app).
 */
class LivePreviewActivity : Activity() {
    companion object { const val EXTRA_ID = "live_id"
        const val LOCK_NOTE = "ℹ️ Live (chalta hua) wallpaper Android sirf Home screen pe chalata hai. Samsung/One UI dusri apps ko lock screen pe live nahi dene deta — wahan iski photo laga sakte ho."
        const val HOW = "👉 Agli screen pe \"Set wallpaper\" dabao → \"Home screen\" chuno. Bas."
    }
    var liveId = "nebula"
    private lateinit var status: TextView
    private var video: VideoView? = null
    var presetView: PresetView? = null
    private var busy = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState); Prefs.init(this)
        liveId = intent.getStringExtra(EXTRA_ID) ?: "nebula"
        val root = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        val v = LiveVideos.of(liveId)
        if (v == null) { presetView = PresetView(this, liveId, LivePresets.fps(liveId, false)).also { root.addView(it, FrameLayout.LayoutParams(-1, -1)) } }
        else {
            val iv = ImageView(this).apply { scaleType = ImageView.ScaleType.CENTER_CROP }; root.addView(iv, FrameLayout.LayoutParams(-1, -1))
            if (WallpaperActivity.autoLoad) ReadyThumbs.load(this, v.thumb, iv) else ReadyThumbs.get(v.thumb)?.let { iv.setImageBitmap(it) }
            val vv = VideoView(this); video = vv; root.addView(vv, FrameLayout.LayoutParams(-1, -1, Gravity.CENTER)); vv.visibility = View.INVISIBLE
        }
        val top = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(UiKit.dp(context, 10), UiKit.dp(context, 10), UiKit.dp(context, 10), 0) }
        top.addView(TextView(this).apply { text = "←"; textSize = 18f; gravity = Gravity.CENTER; setTextColor(Color.WHITE); background = UiKit.bg(context, 0x99000000.toInt(), 22); setOnClickListener { finish() } }, LinearLayout.LayoutParams(UiKit.dp(this, 44), UiKit.dp(this, 44)))
        top.addView(TextView(this).apply { text = "  " + (v?.let { "${it.emoji} ${it.label}" } ?: LivePresets.of(liveId)?.chip ?: liveId); textSize = 17f; typeface = Typeface.DEFAULT_BOLD; setTextColor(Color.WHITE); setShadowLayer(6f, 0f, 0f, Color.BLACK) })
        root.addView(top, FrameLayout.LayoutParams(-1, -2, Gravity.TOP))
        val panel = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(UiKit.dp(context, 14), UiKit.dp(context, 10), UiKit.dp(context, 14), UiKit.dp(context, 14)); background = UiKit.bg(context, 0xE6051B21.toInt(), 22) }
        status = UiKit.text(this, if (v == null) "✨ Phone pe hi banta hai · internet nahi chahiye · 30 fps tak, screen band = 0 battery" else "🎬 ${v.seconds}s loop · ~${v.approxMb} MB ek baar download · awaaz band", 13f, UiKit.DIM)
        panel.addView(status)
        panel.addView(btn("✅ Home screen pe lagao (live)", true) { setHome() }, LinearLayout.LayoutParams(-1, UiKit.dp(this, 52)).apply { topMargin = UiKit.dp(this@LivePreviewActivity, 8) })
        panel.addView(btn("🔒 Lock screen pe iski photo", false) { setLockStill() }, LinearLayout.LayoutParams(-1, UiKit.dp(this, 46)).apply { topMargin = UiKit.dp(this@LivePreviewActivity, 8) })
        panel.addView(UiKit.text(this, HOW, 12f, UiKit.TEXT).apply { setPadding(0, UiKit.dp(context, 8), 0, 0) })
        panel.addView(UiKit.text(this, LOCK_NOTE, 11f, UiKit.DIM).apply { setPadding(0, UiKit.dp(context, 4), 0, 0) })
        if (v != null) panel.addView(TextView(this).apply { text = "© " + v.credit; textSize = 10f; setTextColor(0x99FFFFFF.toInt()); setPadding(0, UiKit.dp(context, 6), 0, 0); maxLines = 2 })
        root.addView(panel, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM).apply { setMargins(UiKit.dp(this@LivePreviewActivity, 8), 0, UiKit.dp(this@LivePreviewActivity, 8), UiKit.dp(this@LivePreviewActivity, 8)) })
        setContentView(root); try { Perms.applyInsets(root) } catch (_: Throwable) {}
        if (v != null && WallpaperActivity.autoLoad) startVideoPreview(v)
    }
    override fun onPause() { super.onPause(); try { video?.pause() } catch (_: Exception) {} }
    override fun onResume() { super.onResume(); try { if (video?.visibility == View.VISIBLE) video?.start() } catch (_: Exception) {} }

    private fun btn(s: String, primary: Boolean, onClick: () -> Unit) = TextView(this).apply {
        text = s; textSize = 15f; gravity = Gravity.CENTER; typeface = Typeface.DEFAULT_BOLD
        setTextColor(if (primary) UiKit.ON_ACCENT else UiKit.TEXT); background = UiKit.bg(context, if (primary) UiKit.ACCENT else UiKit.SURFACE2, 14, if (primary) 0 else UiKit.STROKE2, if (primary) 0f else 1f)
        setOnClickListener { onClick() } }
    fun setStatus(s: String) { status.text = s; status.setTextColor(if (s.startsWith("✅")) UiKit.OK else UiKit.TEXT) }

    /** Cached clip plays from disk; otherwise it streams for the preview (muted) and is only downloaded when he sets it. */
    private fun startVideoPreview(v: LiveVideo) {
        val vv = video ?: return
        try {
            val f = LiveVideoStore.cached(this, v)
            if (f != null) vv.setVideoPath(f.absolutePath) else vv.setVideoURI(android.net.Uri.parse(v.url), mapOf("User-Agent" to LiveVideos.USER_AGENT))
            vv.setOnPreparedListener { mp -> mp.isLooping = true; mp.setVolume(0f, 0f); vv.visibility = View.VISIBLE; vv.start() }
            vv.setOnErrorListener { _, _, _ -> setStatus("Preview stream nahi chala (net slow?). Photo dikh rahi hai — lagane pe download hoga."); true }
        } catch (_: Exception) {}
    }

    private fun setHome() {
        if (busy) return
        val v = LiveVideos.of(liveId)
        if (v == null) { val msg = LiveWall.set(this, liveId); setStatus(if (msg.startsWith("✅")) msg else "✅ " + msg); log(msg); return }
        busy = true
        LiveVideoStore.cached(this, v)?.let { f -> busy = false; val m = LiveVideoStore.setAsWallpaper(this, v, f); setStatus(m); log(m); return }
        setStatus("⬇️ Download ho raha hai… 0%")
        thread(name = "loop-dl") {
            val r = try { Result.success(LiveVideoStore.fetch(this, v) { pc -> runOnUiThread { setStatus("⬇️ Download ho raha hai… $pc%") } }) } catch (e: Exception) { Result.failure(e) }
            runOnUiThread {
                busy = false
                r.onSuccess { f -> val m = LiveVideoStore.setAsWallpaper(this, v, f); setStatus(m); log(m) }
                r.onFailure { e -> setStatus(if (e is NetError && e.code == 413) "Ye video bahut badi hai, koi dusri chuno." else "Download nahi hua (internet?). Dobara try karo.") }
            }
        }
    }

    private fun setLockStill() {
        if (busy) return
        busy = true; setStatus("🔒 Lock screen pe photo laga raha hoon…")
        val (w, h) = WallGen.size(this)
        thread(name = "lock-still") {
            val msg = try {
                val v = LiveVideos.of(liveId)
                val bmp: Bitmap? = if (v == null) PresetPainter.still(w, h, liveId) else LiveVideoStore.cached(this, v)?.let { f ->
                    val r = MediaMetadataRetriever(); try { r.setDataSource(f.absolutePath); r.getFrameAtTime(2_000_000) } finally { r.release() } } ?: ReadyThumbs.get(v.thumb)
                if (bmp == null) "Pehle Home pe lagao (download ho jaye), phir lock ki photo." else {
                    val crop = ReadyCrop.rect(bmp.width, bmp.height, w, h)
                    val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                    android.graphics.Canvas(out).drawBitmap(bmp, android.graphics.Rect(crop.left, crop.top, crop.right, crop.bottom), android.graphics.Rect(0, 0, w, h), android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG))
                    if (Build.VERSION.SDK_INT >= 24) WallpaperManager.getInstance(this).setBitmap(out, null, true, WallpaperManager.FLAG_LOCK) else WallpaperManager.getInstance(this).setBitmap(out)
                    "✅ Lock screen pe iski photo lag gayi."
                }
            } catch (e: Exception) { "Lock screen pe nahi laga: ${e.message?.take(40)}" }
            runOnUiThread { busy = false; setStatus(msg); log(msg) }
        }
    }
    private fun log(msg: String) { try { ActionLog.add(ActionLog.Entry(System.currentTimeMillis(), ActionSource.BUTTON, "🌀 Live wallpaper: ${WallLive.label(liveId).take(30)}", "", true, msg.take(60))) } catch (_: Throwable) {} }
}

// ------------------------------------------------------------------------------------------------ screen reading (Android glue)

/** Flattens the accessibility tree of the app on screen (not JARVIS's own overlay) into [SNode]s. Password fields keep only the flag. */
object ScreenNodes {
    data class Snap(val pkg: String, val app: String, val nodes: List<SNode>)
    fun snapshot(svc: android.accessibilityservice.AccessibilityService): Snap {
        val own = svc.packageName
        val root: AccessibilityNodeInfo? = try {
            svc.windows.filter { it.type == android.view.accessibility.AccessibilityWindowInfo.TYPE_APPLICATION }.sortedByDescending { if (it.isActive || it.isFocused) 1 else 0 }
                .mapNotNull { it.root }.firstOrNull { it.packageName?.toString() != own } ?: svc.rootInActiveWindow
        } catch (_: Exception) { svc.rootInActiveWindow }
        if (root == null) return Snap("", "", emptyList())
        val pkg = root.packageName?.toString() ?: ""
        val app = try { val pm = svc.packageManager; pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString() } catch (_: Exception) { pkg.substringAfterLast('.') }
        val out = ArrayList<SNode>(); val r = android.graphics.Rect()
        fun walk(n: AccessibilityNodeInfo?, depth: Int) {
            if (n == null || depth > 40 || out.size > 400) return
            if (n.isVisibleToUser) {
                n.getBoundsInScreen(r)
                val pw = n.isPassword
                out.add(SNode(if (pw) "" else n.text?.toString().orEmpty(), if (pw) "" else n.contentDescription?.toString().orEmpty(), n.className?.toString().orEmpty(),
                    n.viewIdResourceName.orEmpty(), r.top, r.left, n.isClickable, n.isEditable, pw, if (Build.VERSION.SDK_INT >= 28) n.isHeading else false, n.isSelected))
            }
            for (i in 0 until n.childCount) walk(try { n.getChild(i) } catch (_: Exception) { null }, depth + 1)
        }
        walk(root, 0)
        return Snap(pkg, app, out)
    }
}

/** On-device OCR (Google ML Kit text recognition through Play services: free, offline once its small model is on the phone). */
object ScreenOcr {
    @Volatile var available = true
    fun read(b: Bitmap, timeoutMs: Long = 6000): String? {
        if (!available) return null
        return try {
            val rec = com.google.mlkit.vision.text.TextRecognition.getClient(com.google.mlkit.vision.text.latin.TextRecognizerOptions.DEFAULT_OPTIONS)
            try {
                val task = rec.process(com.google.mlkit.vision.common.InputImage.fromBitmap(b, 0))
                com.google.android.gms.tasks.Tasks.await(task, timeoutMs, java.util.concurrent.TimeUnit.MILLISECONDS).text
            } finally { try { rec.close() } catch (_: Exception) {} }
        } catch (_: Throwable) { null }
    }
}

/**
 * "Jarvis screen par kya hai": hides JARVIS's own overlay, reads the screen (accessibility text → OCR → Gemini vision), shows the answer in the
 * HUD glass card and speaks it. The screenshot only lives in memory for this one answer (never saved). Secure (FLAG_SECURE) screens are refused by
 * Android's screenshot API — then nothing is read and he is told.
 */
object ScreenReader {
    private val main = Handler(Looper.getMainLooper())
    @Volatile var running = false
    fun online(ctx: Context): Boolean = try { val cm = ctx.getSystemService(ConnectivityManager::class.java); cm.getNetworkCapabilities(cm.activeNetwork)?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true } catch (_: Exception) { true }

    fun run(ctx0: Context, ask: ScreenReadParser.Ask) {
        val ctx = ctx0.applicationContext
        val trig = try { ActionTrigger.now() } catch (_: Throwable) { null }
        if (JarvisAccessibilityService.instance == null) {
            finish(ctx, ScreenReadEngine.answer(ScreenReadEngine.Input(ask, "", "", emptyList(), false, false, false, false, accessOn = false), null, null), trig, ask)
            try { ctx.startActivity(Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (_: Exception) {}
            return
        }
        if (running) return
        Assistant.say("Ek second, screen dekh raha hoon.") {
            if (Assistant.overlayActive) try { AssistOverlay.close() } catch (_: Throwable) {}
            capture(ctx, ask, hideOverlay = true) { ans -> finish(ctx, ans, trig, ask) }
        }
    }

    /** Telegram / remote: same read, no speech and no overlay; [done] runs on a background thread with the answer. */
    fun remote(ctx0: Context, ask: ScreenReadParser.Ask, done: (ScreenReadEngine.Answer) -> Unit) {
        val ctx = ctx0.applicationContext
        if (JarvisAccessibilityService.instance == null) { done(ScreenReadEngine.answer(ScreenReadEngine.Input(ask, "", "", emptyList(), false, false, false, false, accessOn = false), null, null)); return }
        main.post { capture(ctx, ask, hideOverlay = true) { ans ->
            try { ActionLog.add(ActionLog.Entry(System.currentTimeMillis(), ActionSource.TELEGRAM, "👁️ Screen padha · ${ans.source.label}", ask.question.take(60), ans.source != ScreenReadEngine.Source.BLOCKED, ans.note)) } catch (_: Throwable) {}
            thread(name = "screen-read-reply") { done(ans) } } }
    }

    /** Main thread. Hides our overlay, snapshots the a11y tree + a screenshot, then answers on a worker thread; [done] on the main thread. */
    private fun capture(ctx: Context, ask: ScreenReadParser.Ask, hideOverlay: Boolean, done: (ScreenReadEngine.Answer) -> Unit) {
        val a11y = JarvisAccessibilityService.instance ?: return
        running = true
        if (hideOverlay) JarvisHud.captureHide(true)
        main.postDelayed({
            val snap = try { ScreenNodes.snapshot(a11y) } catch (_: Exception) { ScreenNodes.Snap("", "", emptyList()) }
            try { J1Screen.keep(J1ScreenAct.fromNodes(snap.nodes.map { it.text.ifBlank { it.desc } })) } catch (_: Throwable) {}   // v1.46: "isko translate/summary/copy" follow-ups
            shot(a11y) { bmp, secure ->
                if (hideOverlay) JarvisHud.captureHide(false)
                Assistant.thinking(true)
                thread(name = "screen-read") {
                    val hasKey = Prefs.apiKey.isNotBlank(); val net = online(ctx)
                    val input = ScreenReadEngine.Input(ask, snap.app, snap.pkg, snap.nodes, secure, bmp != null, hasKey, net)
                    val ans = try {
                        ScreenReadEngine.answer(input, ocr = bmp?.let { b -> { ScreenOcr.read(b) } }, gemini = bmp?.let { b -> { prompt: String ->
                            try { PowerPack.vision(prompt, PowerPack.jpeg(b)) } catch (e: NetError) { throw ScreenReadEngine.VisionError(e.code, e.message ?: "") } } })
                    } catch (e: Exception) { ScreenReadEngine.Answer("Screen padhne mein dikkat aayi: ${e.message?.take(40)}", "⚠️ Screen read fail", ScreenReadEngine.Source.OFFLINE) }
                    try { bmp?.recycle() } catch (_: Exception) {}   // never stored: the screenshot dies here
                    main.post { Assistant.thinking(false); running = false; done(ans) }
                }
            }
        }, 450)
    }

    private fun shot(a11y: JarvisAccessibilityService, cb: (Bitmap?, Boolean) -> Unit) {
        if (Build.VERSION.SDK_INT < 30) { cb(null, false); return }
        a11y.screenshotWithReason { b, code -> cb(b, code == android.accessibilityservice.AccessibilityService.ERROR_TAKE_SCREENSHOT_SECURE_WINDOW) }
    }

    private fun finish(ctx: Context, ans: ScreenReadEngine.Answer, trig: ActionTrigger.Trigger?, ask: ScreenReadParser.Ask) {
        try { ActionLog.add(ActionLog.Entry(System.currentTimeMillis(), trig?.source ?: ActionSource.UNKNOWN, "👁️ Screen padha · ${ans.source.label}", ask.question.take(60), ans.source != ScreenReadEngine.Source.BLOCKED, ans.note)) } catch (_: Throwable) {}
        try { Assistant.addLog("SYS", ans.card) } catch (_: Throwable) {}
        try { if (JarvisHud.attached || BottomFace.hudOn()) JarvisHud.show(ctx, listen = false) } catch (_: Throwable) {}
        lastAnswer = ans
        Assistant.say(ans.spoken)
    }
    @Volatile var lastAnswer: ScreenReadEngine.Answer? = null
}
