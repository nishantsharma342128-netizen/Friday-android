package com.nishant.jarvis

import android.app.Activity
import android.app.AlertDialog
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.io.File
import java.io.FileOutputStream
import kotlin.math.max
import kotlin.math.min

/** v1.48.1 ✨ ChatGPT se banwao — Android glue: remembered fields + face photo, the ChatGPT share, the Kaggle backup. */
object GptThumb {
    const val EXTRA_FORMAT = "format"; const val EXTRA_FACE = "face"; const val EXTRA_KAGGLE = "kaggle"
    @Volatile var syncForTests = false
    private fun sp(ctx: Context) = ctx.getSharedPreferences("jarvis_gptthumb", Context.MODE_PRIVATE)
    fun dir(ctx: Context) = File(File(ctx.filesDir, "autoedit"), "gptthumb").apply { mkdirs() }   // inside AnyFileProvider's roots → shareable
    fun faceFile(ctx: Context) = File(dir(ctx), "face.jpg")
    fun hasFace(ctx: Context) = faceFile(ctx).let { it.isFile && it.length() > 1000 }
    fun faceSource(ctx: Context): String = sp(ctx).getString("face_src", "") ?: ""

    /** Title to pre-fill: his last FRIDAY edit's title / typed hook → Idea Lab idea → last thumbnail text he typed. Never raw transcript. */
    fun defaultTitle(ctx: Context): String {
        sp(ctx).getString("title", null)?.takeIf { it.isNotBlank() }?.let { return it }
        try { AutoEditJob.last(ctx)?.let { j -> HeadlineGuard.clean(j.plan?.title)?.let { return it }; HeadlineGuard.clean(j.options.hookText)?.let { return it } } } catch (_: Throwable) {}
        try { IdeaStore.last(ctx)?.let { p -> HeadlineGuard.clean(p.title)?.let { return it } } } catch (_: Throwable) {}
        return ""
    }

    fun load(ctx: Context): GptThumbReq {
        val s = sp(ctx)
        fun <E : Enum<E>> en(k: String, vs: Array<E>, d: E) = vs.firstOrNull { it.name == s.getString(k, null) } ?: d
        val emo = (s.getString("emotions", null) ?: "CURIOSITY").split(',').mapNotNull { n -> GEmotion.values().firstOrNull { it.name == n } }.toSet()
        return GptThumbReq(defaultTitle(ctx), s.getString("audience", null)?.takeIf { it.isNotBlank() } ?: GptPrompt.DEFAULT_AUDIENCE,
            en("content", GContent.values(), GContent.EDU), emo.ifEmpty { setOf(GEmotion.CURIOSITY) }, en("style", GStyle.values(), GStyle.PROFESSIONAL),
            en("format", GFormat.values(), GFormat.REEL), s.getBoolean("face", true))
    }
    fun save(ctx: Context, r: GptThumbReq) {
        sp(ctx).edit().putString("title", r.title).putString("audience", r.audience).putString("content", r.content.name)
            .putString("emotions", r.emotions.joinToString(",") { it.name }).putString("style", r.style.name).putString("format", r.format.name).putBoolean("face", r.face).apply()
    }

    /** Copies + shrinks a picked photo (max 1600 px) to the remembered face file. */
    fun setFace(ctx: Context, b: Bitmap, source: String): Boolean = try {
        val s = min(1f, 1600f / max(b.width, b.height))
        val bb = if (s < 1f) Bitmap.createScaledBitmap(b, (b.width * s).toInt(), (b.height * s).toInt(), true) else b
        FileOutputStream(faceFile(ctx)).use { bb.compress(Bitmap.CompressFormat.JPEG, 93, it) }
        sp(ctx).edit().putString("face_src", source).apply(); true
    } catch (_: Throwable) { false }
    fun setFaceFromUri(ctx: Context, uri: Uri): Boolean = try {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, o) }
        var ss = 1; while (max(o.outWidth, o.outHeight) / (ss * 2) >= 1600) ss *= 2
        val b = ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = ss }) }
        b != null && setFace(ctx, b, "gallery")
    } catch (_: Throwable) { false }

    /** Best frame of his current video (sharpest + biggest face), re-grabbed at full resolution. */
    fun faceFromVideo(ctx: Context): String {
        val uri = try { AutoEditJob.last(ctx)?.source?.takeIf { it.isNotBlank() }?.let { Uri.parse(it) } } catch (_: Throwable) { null } ?: ThumbStudio.newestVideo(ctx)
            ?: return "🎬 Koi video nahi mili. Gallery se photo chuno."
        val frames = ThumbStudio.sample(ctx, uri)
        val best = FrameScore.top(frames.map { it.second }, 1, faceArea = true).firstOrNull() ?: return "🎬 Video se frame nahi nikla. Gallery se photo chuno."
        if (best.stats.face == null) return "🙂 Video mein clear face nahi mila. Gallery se apni photo chuno."
        val big = (if (ThumbStudio.sampler == null) AutoEditEngine.frameAt(ctx, uri, best.stats.ms, 1920) else null) ?: frames.first { it.second === best.stats }.first
        return if (setFace(ctx, big, "video")) "✅ Video ka best frame le liya (${best.why})" else "❌ Frame save nahi hua."
    }

    fun copy(ctx: Context, text: String) = try {
        (ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("Friday thumbnail prompt", text)); true
    } catch (_: Throwable) { false }

    fun chatGptInstalled(ctx: Context): Boolean = try { ctx.packageManager.getLaunchIntentForPackage(GptPrompt.CHATGPT_PKG) != null } catch (_: Throwable) { false }

    /** ACTION_SEND straight to ChatGPT: prompt as EXTRA_TEXT, his photo as EXTRA_STREAM (read grant) when face = yes. */
    fun sendIntent(ctx: Context, r: GptThumbReq, pkg: String? = GptPrompt.CHATGPT_PKG): Intent {
        val prompt = GptPrompt.build(r)
        val i = Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_TEXT, prompt)
        if (r.face && hasFace(ctx)) {
            val u = PowerPack.fileUri(faceFile(ctx))
            i.type = "image/*"; i.putExtra(Intent.EXTRA_STREAM, u); i.clipData = ClipData.newUri(ctx.contentResolver, "face", u)
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        } else i.type = "text/plain"
        if (pkg != null) i.setPackage(pkg)
        return i
    }

    fun playStore(ctx: Context) {
        val id = GptPrompt.CHATGPT_PKG
        try { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=$id")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        catch (_: ActivityNotFoundException) { try { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://play.google.com/store/apps/details?id=$id")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (_: Throwable) {} }
    }
    fun shareAnywhere(ctx: Context, r: GptThumbReq) = try {
        ctx.startActivity(Intent.createChooser(sendIntent(ctx, r, null), "Prompt kahan bhejna hai?").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (_: Throwable) {}

    /** "ChatGPT kholo": always copies the prompt first (ChatGPT may drop EXTRA_TEXT when a photo comes along). false = not installed. */
    fun open(ctx: Context, r: GptThumbReq): Boolean {
        copy(ctx, GptPrompt.build(r))
        if (!chatGptInstalled(ctx)) return false
        return try { ctx.startActivity(sendIntent(ctx, r).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); true }
        catch (_: Throwable) { try { ctx.packageManager.getLaunchIntentForPackage(GptPrompt.CHATGPT_PKG)?.let { ctx.startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }; true } catch (_: Throwable) { false } }
    }

    // ---------------------------------------------------------------- Kaggle backup
    class KOut(val file: File?, val say: String)
    /** Test seam: replaces the network edit (photo jpeg, prompt) → edited jpeg or null + why. */
    @Volatile var kaggleEdit: ((Context, ByteArray, String) -> Pair<ByteArray?, String>)? = null

    fun kaggle(ctx: Context, r: GptThumbReq, pointsRaw: String?): KOut {
        val words = GptPrompt.localHeadline(r.title)
        if (words.isEmpty()) return KOut(null, "✏️ Pehle title likho (2-5 words), wahi thumbnail pe aayega.")
        if (!hasFace(ctx)) return KOut(null, "🖼️ Pehle apni face photo chuno (Gallery ya video ka best frame).")
        val src = BitmapFactory.decodeFile(faceFile(ctx).absolutePath) ?: return KOut(null, "❌ Face photo khul nahi rahi, dobara chuno.")
        val sc = min(1f, 1024f / max(src.width, src.height))
        val small = if (sc < 1f) Bitmap.createScaledBitmap(src, (src.width * sc).toInt(), (src.height * sc).toInt(), true) else src
        val jpeg = java.io.ByteArrayOutputStream().also { small.compress(Bitmap.CompressFormat.JPEG, 92, it) }.toByteArray()
        val prompt = GptPrompt.kaggle(r)
        val (out, why) = kaggleEdit?.invoke(ctx, jpeg, prompt) ?: run {
            val k = KaggleNet.live(KaggleEdit.code(ctx), fresh = true) ?: return KOut(null, "☁️ Kaggle abhi band hai. Kaggle chalu karo: " + KaggleSay.HOW)
            val o = KaggleNet.edit(k.url, jpeg, prompt); o.jpeg to o.why
        }
        val photo = out?.let { BitmapFactory.decodeByteArray(it, 0, it.size) } ?: return KOut(null, "☁️ Kaggle se photo nahi bani ($why). Kaggle chalu karo / thodi der baad try karo.")
        val bm = GptOverlay.render(photo, words, GptPrompt.points(pointsRaw), r.format, GptOverlay.fonts(ctx))
        val f = File(dir(ctx), "kaggle_${r.format.name.lowercase()}_${System.currentTimeMillis() / 1000}.jpg")
        FileOutputStream(f).use { bm.compress(Bitmap.CompressFormat.JPEG, 93, it) }
        val saved = try { PublicFiles.saveImage(ctx, f, "JARVIS_cover_${System.currentTimeMillis() / 1000}.jpg") } catch (_: Throwable) { false }
        return KOut(f, "✅ Kaggle thumbnail ready" + (if (saved) ", gallery mein save" else "") + ". Tap karke share karo.")
    }
}

/** Headline drawn by JARVIS on the Kaggle photo with bundled fonts — reference style: huge white + yellow words, red strip, ✅ points. */
object GptOverlay {
    class Fonts(val head: Typeface, val body: Typeface)
    fun fonts(ctx: Context): Fonts {
        fun tf(n: String, d: Typeface) = try { Typeface.createFromAsset(ctx.assets, "fonts/$n") } catch (_: Throwable) { d }
        return Fonts(tf("Anton-Regular.ttf", Typeface.DEFAULT_BOLD), tf("Poppins-Black.ttf", Typeface.DEFAULT_BOLD))
    }
    const val WHITE = 0xFFFFFFFF.toInt(); const val YELLOW = 0xFFFDE500.toInt(); const val RED = 0xFFE53935.toInt(); const val INK = 0xFF0B0B0B.toInt()

    /** Lines of ≤ 2-3 words, balanced. */
    fun lines(words: List<String>): List<List<String>> = when (words.size) {
        0 -> emptyList(); 1 -> listOf(words); 2 -> listOf(words.take(1), words.drop(1)); 3 -> listOf(words.take(1), words.drop(1))
        4 -> listOf(words.take(2), words.drop(2)); else -> listOf(words.take(2), words.subList(2, 3), words.drop(3))
    }

    fun render(photo: Bitmap, words: List<String>, points: List<String>, format: GFormat, fonts: Fonts): Bitmap {
        val W = format.w; val H = format.h; val land = W > H
        val out = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888); val c = Canvas(out)
        // photo, cover-fit (subject to the right on 16:9 so the text owns the left)
        val s = max(W / photo.width.toFloat(), H / photo.height.toFloat())
        val dw = photo.width * s; val dh = photo.height * s
        val left = if (land) W - dw else (W - dw) / 2f; val top = if (land) (H - dh) / 2f else H - dh
        c.drawBitmap(photo, null, RectF(left, top, left + dw, top + dh), Paint(Paint.FILTER_BITMAP_FLAG))
        val g = Paint()
        g.shader = if (land) LinearGradient(0f, 0f, W * 0.65f, 0f, intArrayOf(0xE6000000.toInt(), 0x99000000.toInt(), 0x00000000), floatArrayOf(0f, 0.6f, 1f), Shader.TileMode.CLAMP)
                   else LinearGradient(0f, 0f, 0f, H * 0.5f, intArrayOf(0xE0000000.toInt(), 0x80000000.toInt(), 0x00000000), floatArrayOf(0f, 0.6f, 1f), Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, W.toFloat(), H.toFloat(), g)
        if (points.isNotEmpty() && !land) { g.shader = LinearGradient(0f, H * 0.62f, 0f, H.toFloat(), 0x00000000, 0xD0000000.toInt(), Shader.TileMode.CLAMP); c.drawRect(0f, H * 0.62f, W.toFloat(), H.toFloat(), g) }
        // headline
        val ls = lines(words)
        val boxW = if (land) W * 0.52f else W * 0.88f
        val x0 = if (land) W * 0.05f else W * 0.06f
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = fonts.head }
        p.textSize = 100f
        val widest = ls.maxOfOrNull { l -> p.measureText(l.joinToString(" ")) } ?: 1f
        val maxSize = if (land) H * 0.20f else W * 0.19f
        val size = min(maxSize, 100f * boxW / max(1f, widest))
        p.textSize = size
        var y = if (land) H * 0.12f else H * 0.075f
        for ((i, l) in ls.withIndex()) {
            val t = l.joinToString(" "); val tw = p.measureText(t)
            val last = i == ls.size - 1 && ls.size > 1
            val x = if (land) x0 else (W - tw) / 2f
            val base = y + size * 0.92f
            if (last) {
                val r = RectF(x - size * 0.16f, y + size * 0.02f, x + tw + size * 0.16f, y + size * 1.10f)
                c.drawRoundRect(RectF(r.left + 8f, r.top + 10f, r.right + 8f, r.bottom + 10f), size * 0.12f, size * 0.12f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x88000000.toInt() })
                c.drawRoundRect(r, size * 0.12f, size * 0.12f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = RED })
                c.drawRect(r.left, r.bottom - size * 0.08f, r.right, r.bottom, Paint().apply { color = YELLOW })
                drawWord(c, t, x, base, p, WHITE, size, outline = false)
                y += size * 1.24f
            } else {
                drawWord(c, t, x, base, p, if (i % 2 == 0) WHITE else YELLOW, size, outline = true)
                y += size * 1.04f
            }
        }
        // ✅ points
        if (points.isNotEmpty()) {
            val ps = if (land) H * 0.06f else W * 0.058f
            val bp = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = fonts.body; textSize = ps; color = WHITE }
            var py = if (land) max(y + ps, H - (points.size * ps * 1.55f) - H * 0.06f) else H - points.size * ps * 1.6f - H * 0.06f
            for (pt in points) {
                val bx = x0; val box = RectF(bx, py - ps * 0.95f, bx + ps * 1.05f, py + ps * 0.10f)
                c.drawRoundRect(box, ps * 0.2f, ps * 0.2f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF2EB82E.toInt() })
                val ck = Path().apply { moveTo(box.left + box.width() * 0.22f, box.centerY()); lineTo(box.left + box.width() * 0.43f, box.bottom - box.height() * 0.22f); lineTo(box.right - box.width() * 0.18f, box.top + box.height() * 0.24f) }
                c.drawPath(ck, Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = ps * 0.16f; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND; color = WHITE })
                val sh = Paint(bp).apply { color = 0xAA000000.toInt(); try { maskFilter = BlurMaskFilter(ps * 0.12f, BlurMaskFilter.Blur.NORMAL) } catch (_: Throwable) {} }
                c.drawText(pt, bx + ps * 1.4f + 3f, py + 4f, sh); c.drawText(pt, bx + ps * 1.4f, py, bp)
                py += ps * 1.55f
            }
        }
        return out
    }

    private fun drawWord(c: Canvas, t: String, x: Float, base: Float, p: Paint, color: Int, size: Float, outline: Boolean) {
        val sh = Paint(p).apply { this.color = 0x99000000.toInt(); style = Paint.Style.FILL_AND_STROKE; strokeWidth = size * 0.08f; try { maskFilter = BlurMaskFilter(size * 0.06f, BlurMaskFilter.Blur.NORMAL) } catch (_: Throwable) {} }
        c.drawText(t, x + size * 0.03f, base + size * 0.05f, sh)
        if (outline) c.drawText(t, x, base, Paint(p).apply { style = Paint.Style.STROKE; strokeWidth = size * 0.09f; strokeJoin = Paint.Join.ROUND; this.color = INK })
        c.drawText(t, x, base, Paint(p).apply { style = Paint.Style.FILL; this.color = color })
    }
}

/** The small sheet: title, audience, chips, format, face — then "ChatGPT kholo" (+ copy / preview) and the Kaggle backup. */
class GptThumbActivity : Activity() {
    private lateinit var body: LinearLayout
    lateinit var req: GptThumbReq
    private lateinit var titleF: EditText; private lateinit var audF: EditText; private lateinit var pointsF: EditText
    private val ui = Handler(Looper.getMainLooper())
    private var status: TextView? = null; private var result: ImageView? = null; private var resultFile: File? = null
    private var faceImg: ImageView? = null; private var faceNote: TextView? = null

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        req = GptThumb.load(this)
        intent?.getStringExtra(GptThumb.EXTRA_FORMAT)?.let { f -> GFormat.values().firstOrNull { it.name == f }?.let { req = req.copy(format = it) } }
        if (intent?.hasExtra(GptThumb.EXTRA_FACE) == true) req = req.copy(face = intent.getBooleanExtra(GptThumb.EXTRA_FACE, true))
        val (root, body0, footer) = UiKit.screen(this); body = body0
        body.addView(UiKit.appBar(this, "✨ ChatGPT se banwao", { finish() }))
        body.addView(UiKit.helper(this, "Tera hi prompt + teri photo → ChatGPT app. Wahan bas Send dabana."))
        body.addView(UiKit.section(this, "Title"))
        titleF = UiKit.field(this, "Video ka title (jaise: how to choose first coding language)", req.title).apply { isSingleLine = false; maxLines = 3 }
        body.addView(titleF)
        body.addView(UiKit.section(this, "Audience"))
        audF = UiKit.field(this, "Kiske liye", req.audience).apply { isSingleLine = false; maxLines = 2 }; body.addView(audF)
        chipsHolder = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        body.addView(chipsHolder); drawChips()
        body.addView(UiKit.section(this, "Meri photo"))
        val fr = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        faceImg = ImageView(this).apply { scaleType = ImageView.ScaleType.CENTER_CROP; background = UiKit.bg(this@GptThumbActivity, UiKit.SURFACE, 14) ; clipToOutline = true }
        fr.addView(faceImg, LinearLayout.LayoutParams(UiKit.dp(this, 72), UiKit.dp(this, 72)).apply { marginEnd = UiKit.dp(this@GptThumbActivity, 12) })
        val fc = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        faceNote = UiKit.helper(this, ""); fc.addView(faceNote)
        fc.addView(UiKit.chips(this, listOf(
            UiKit.chip(this, "🖼️ Gallery se").apply { setOnClickListener { pickFace() } },
            UiKit.chip(this, "🎬 Video ka best frame").apply { setOnClickListener { faceFromVideo() } })))
        fr.addView(fc, LinearLayout.LayoutParams(0, -2, 1f)); body.addView(fr); showFace()
        body.addView(UiKit.chips(this, listOf(
            UiKit.chip(this, "👁️ Preview prompt").apply { setOnClickListener { preview() } },
            UiKit.chip(this, "📋 Copy prompt").apply { setOnClickListener { read(); GptThumb.copy(this@GptThumbActivity, GptPrompt.build(req)); toast(GptPrompt.TOAST) } })).apply { setPadding(0, UiKit.dp(this@GptThumbActivity, 14), 0, 0) })
        // Kaggle backup
        val k = UiKit.box(this)
        k.addView(UiKit.label(this, "☁️ ChatGPT limit khatam? Kaggle se banao"))
        k.addView(UiKit.helper(this, "Teri photo Kaggle GPU pe edit hogi (bina text), headline Friday khud lagayega, spelling 100% sahi."))
        pointsF = UiKit.field(this, "✅ Points (optional, comma se)", ""); k.addView(pointsF)
        k.addView(UiKit.secondary(this, "☁️  Kaggle se banao") { kaggle() })
        status = UiKit.helper(this, "").apply { visibility = View.GONE }; k.addView(status)
        result = ImageView(this).apply { adjustViewBounds = true; visibility = View.GONE; setOnClickListener { resultFile?.let { f -> try { PowerPack.shareFile(this@GptThumbActivity, f) } catch (_: Throwable) {} } } }
        k.addView(result, LinearLayout.LayoutParams(-1, -2))
        body.addView(k)
        footer.addView(UiKit.primary(this, "🚀  ChatGPT kholo") { openGpt() })
        setContentView(root)
        if (intent?.getBooleanExtra(GptThumb.EXTRA_KAGGLE, false) == true) ui.post { (body.parent as? ScrollView)?.fullScroll(View.FOCUS_DOWN) }
    }

    private lateinit var chipsHolder: LinearLayout
    private fun sel(label: String, on: Boolean, click: () -> Unit) = UiKit.chip(this, (if (on) "✓ " else "") + label, if (on) UiKit.ChipKind.OK else UiKit.ChipKind.NORMAL).apply { setOnClickListener { read(); click(); drawChips() } }
    fun drawChips() {
        chipsHolder.removeAllViews()
        chipsHolder.addView(UiKit.section(this, "Content type"))
        chipsHolder.addView(UiKit.chips(this, GContent.values().map { v -> sel(v.label, req.content == v) { req = req.copy(content = v) } }))
        chipsHolder.addView(UiKit.section(this, "Emotion (ek se zyada chalega)"))
        chipsHolder.addView(UiKit.chips(this, GEmotion.values().map { v -> sel(v.label, v in req.emotions) { req = req.copy(emotions = if (v in req.emotions) req.emotions - v else req.emotions + v) } }))
        chipsHolder.addView(UiKit.section(this, "Style"))
        chipsHolder.addView(UiKit.chips(this, GStyle.values().map { v -> sel(v.label, req.style == v) { req = req.copy(style = v) } }))
        chipsHolder.addView(UiKit.section(this, "Format"))
        chipsHolder.addView(UiKit.chips(this, GFormat.values().map { v -> sel(v.label, req.format == v) { req = req.copy(format = v) } }))
        chipsHolder.addView(UiKit.section(this, "Mera face daalo?"))
        chipsHolder.addView(UiKit.chips(this, listOf(sel("Haan (Yes)", req.face) { req = req.copy(face = true) }, sel("Nahi (No)", !req.face) { req = req.copy(face = false) })))
    }

    fun read() {
        req = req.copy(title = titleF.text.toString().trim(), audience = audF.text.toString().trim().ifBlank { GptPrompt.DEFAULT_AUDIENCE })
        GptThumb.save(this, req)
    }
    private fun toast(s: String) = try { Toast.makeText(this, s, Toast.LENGTH_LONG).show() } catch (_: Throwable) {}

    fun showFace() {
        val has = GptThumb.hasFace(this)
        faceImg?.setImageBitmap(if (has) BitmapFactory.decodeFile(GptThumb.faceFile(this).absolutePath, BitmapFactory.Options().apply { inSampleSize = 4 }) else null)
        faceNote?.text = when { !has -> "Abhi koi photo nahi. Ek baar chuno, Friday yaad rakhegi."; GptThumb.faceSource(this) == "video" -> "✓ Video ka best frame (yaad rahega)"; else -> "✓ Teri photo (yaad rahegi)" }
    }
    private fun pickFace() = try { startActivityForResult(Intent(Intent.ACTION_GET_CONTENT).setType("image/*").addCategory(Intent.CATEGORY_OPENABLE), REQ_FACE) } catch (_: Throwable) { toast("Gallery nahi khuli") }
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        val u = data?.data
        if (requestCode == REQ_FACE && resultCode == RESULT_OK && u != null) bg({ GptThumb.setFaceFromUri(this, u) }) { ok -> showFace(); if (!ok) toast("Photo nahi khuli, dusri chuno") }
    }
    private fun faceFromVideo() { faceNote?.text = "🎬 Best frame dhoondh rahi hoon…"; bg({ GptThumb.faceFromVideo(this) }) { msg -> showFace(); toast(msg) } }
    private fun <T> bg(work: () -> T, done: (T) -> Unit) {
        if (GptThumb.syncForTests) { done(work()); return }
        Thread { val r = try { work() } catch (_: Throwable) { null }; ui.post { @Suppress("UNCHECKED_CAST") try { done(r as T) } catch (_: Throwable) {} } }.start()
    }

    fun preview() {
        read()
        val tv = TextView(this).apply { text = GptPrompt.build(req); setTextColor(UiKit.TEXT); textSize = 14f; setTextIsSelectable(true); setPadding(UiKit.dp(this@GptThumbActivity, 20), UiKit.dp(this@GptThumbActivity, 12), UiKit.dp(this@GptThumbActivity, 20), 0) }
        try { AlertDialog.Builder(this).setTitle("ChatGPT ko ye jayega").setView(ScrollView(this).apply { addView(tv) })
            .setPositiveButton("📋 Copy") { _, _ -> GptThumb.copy(this, GptPrompt.build(req)); toast(GptPrompt.TOAST) }.setNegativeButton("Theek hai", null).show() } catch (_: Throwable) {}
    }

    fun openGpt() {
        read()
        if (req.title.isBlank()) { toast("Pehle title likho"); titleF.requestFocus(); return }
        if (req.face && !GptThumb.hasFace(this)) { toast("Photo nahi chuni — bina photo bhej rahi hoon. Photo ke liye 'Gallery se' dabao.") }
        if (GptThumb.open(this, req)) { toast(GptPrompt.TOAST); return }
        try { AlertDialog.Builder(this).setTitle("ChatGPT app nahi mila").setMessage("Prompt copy ho gaya hai. ChatGPT install karo (free), ya kisi aur app mein bhejo.")
            .setPositiveButton("Play Store") { _, _ -> GptThumb.playStore(this) }.setNegativeButton("Share se bhejo") { _, _ -> GptThumb.shareAnywhere(this, req) }.show() }
        catch (_: Throwable) { GptThumb.playStore(this) }
    }

    fun kaggle() {
        read()
        status?.visibility = View.VISIBLE; status?.text = "☁️ Kaggle pe photo ban rahi hai… (1-2 min)"
        bg({ GptThumb.kaggle(this, req, pointsF.text.toString()) }) { o ->
            status?.text = o.say
            o.file?.let { f -> resultFile = f; result?.setImageBitmap(BitmapFactory.decodeFile(f.absolutePath)); result?.visibility = View.VISIBLE }
        }
    }

    companion object { const val REQ_FACE = 4811
        fun open(ctx: Context, format: GFormat? = null, face: Boolean? = null, kaggle: Boolean = false) = try {
            ctx.startActivity(Intent(ctx, GptThumbActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).apply {
                format?.let { putExtra(GptThumb.EXTRA_FORMAT, it.name) }; face?.let { putExtra(GptThumb.EXTRA_FACE, it) }; if (kaggle) putExtra(GptThumb.EXTRA_KAGGLE, true) })
        } catch (_: Throwable) {}
    }
}

/**
 * v1.48.1 voice: thumb_chatgpt — "chatgpt se thumbnail banao" opens the sheet (title pre-filled). Only phrases that name ChatGPT/GPT
 * AND a thumbnail/cover are taken; placed first so the generic thumbnail / open-app rules never see them.
 */
object V1481Gpt : V146.Slice {
    const val ID = "thumb_chatgpt"
    @Volatile var enabled = true
    override val TOOLS: List<HfTools.T> = listOf(
        HfTools.T(ID, V146T.F, "✨ ChatGPT se thumbnail", "Opens the 'ChatGPT se banwao' sheet: his own thumbnail prompt filled with the video title, audience, content type, emotion, style, Reel 9:16 or YouTube 16:9 and his face photo, then shares it to the ChatGPT app (prompt also copied). Has a Kaggle backup button.",
            listOf(V146T.e("format", "reel (9:16) or youtube (16:9)", "reel", "youtube"), V146T.e("face", "include his face", "yes", "no"), V146T.e("backup", "kaggle = scroll to the Kaggle backup", "kaggle")),
            V146T.S, V146T.H, false, "n:$ID",
            V146T.k("chatgpt se thumbnail", "chat gpt se thumbnail", "chatgpt thumbnail", "gpt se thumbnail", "chatgpt se cover", "thumbnail prompt chatgpt"),
            V146T.k("chatgpt se thumbnail banao", "chat gpt se reel cover bana do"), listOf("opened")),
    )
    override val OVERRIDES: List<HfTools.T> get() = emptyList()
    private val GPT = Regex("(?:^|[^\\p{L}\\p{N}])(?:chatgpt|chat gpt|chat-gpt|chatgtp|chat gtp|chatjpt|chat jpt|gpt|चैटजीपीटी|चैट जीपीटी)(?:$|[^\\p{L}\\p{N}])")
    private val THUMB = Regex("(?:^|[^\\p{L}\\p{N}])(?:thumbnail|thumbnails|thumbnel|thambnail|thumnail|thumb|cover|reel cover|थंबनेल)(?:$|[^\\p{L}\\p{N}])")
    private val ASK = Regex("(?:^|[^\\p{L}\\p{N}])(?:kya hai|kya hota|kaise kaam|kyun|what is)(?:$|[^\\p{L}\\p{N}])")

    override fun route(t: String, raw: String): HfRouter.Route? {
        if (!enabled) return null
        val s = " ${t.lowercase()} "
        if (!GPT.containsMatchIn(s) || !THUMB.containsMatchIn(s) || ASK.containsMatchIn(s)) return null
        val a = LinkedHashMap<String, String>()
        if (Regex("\\b(?:youtube|yt|16:9|landscape)\\b").containsMatchIn(s)) a["format"] = "youtube" else if (Regex("\\b(?:reel|reels|short|shorts|insta|instagram|story|9:16)\\b").containsMatchIn(s)) a["format"] = "reel"
        if (Regex("\\b(?:bina face|face ke bina|bina chehre|no face|without face|face mat|face nahi)\\b").containsMatchIn(s)) a["face"] = "no"
        if (Regex("\\b(?:kaggle|kagle|limit|khatam)\\b").containsMatchIn(s)) a["backup"] = "kaggle"
        return V146T.r(ID, a, "v1.48.1 chatgpt thumbnail")
    }

    override fun native(ctx: Context, name: String, a: Map<String, String>, heard: String): HfResults.R? {
        if (name != ID) return null
        val fmt = when (a["format"]) { "youtube" -> GFormat.YOUTUBE; "reel" -> GFormat.REEL; else -> null }
        val face = when (a["face"]) { "no" -> false; "yes" -> true; else -> null }
        GptThumbActivity.open(ctx, fmt, face, a["backup"] == "kaggle")
        return HandsFree.show(ID, "✨ ChatGPT wala sheet khol diya. Title check karo, chips chuno, phir \"🚀 ChatGPT kholo\" — prompt copy bhi ho jayega.",
            "ChatGPT thumbnail sheet khol diya. Title check karke ChatGPT kholo dabao.", mapOf("opened" to "true"))
    }
}
