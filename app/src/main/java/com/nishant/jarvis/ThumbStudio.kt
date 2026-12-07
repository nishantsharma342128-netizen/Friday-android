package com.nishant.jarvis

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Typeface
import android.media.FaceDetector
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.widget.ImageView
import android.widget.LinearLayout
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import kotlin.math.max

/**
 * v1.47 🖼️ Thumbnail Studio Pro — the Android half: samples his video (MediaMetadataRetriever), finds his face with
 * android.media.FaceDetector (built in, offline, same as FRIDAY since v1.10), scores sharpness/eyes/exposure, keeps
 * the best 3 frames, cuts him out, renders A/B/C at the asked size, saves them to Pictures and opens the studio.
 */
object ThumbStudio {
    /** Tests plug fixtures in here (no video decoding / face detection in Robolectric). */
    @Volatile var sampler: ((Context, Uri) -> List<Pair<Bitmap, FrameStats>>)? = null
    @Volatile var syncForTests = false
    /** v1.48.1: the on-device cutout (200 px GrabCut mask) looked rough on his real frames → off by default; the feathered photo panel is used. */
    @Volatile var useCutout = false
    /** null = 1.5x on the phone, off for the tiny fixtures; tests can force it. */
    @Volatile var maxUpOverride: Float? = null

    fun dir(ctx: Context) = File(ctx.filesDir, "thumb").apply { mkdirs() }
    fun fonts(ctx: Context) = ThumbPainter.Fonts(try { Typeface.createFromAsset(ctx.assets, "fonts/Anton-Regular.ttf") } catch (_: Throwable) { Typeface.DEFAULT_BOLD }, Typeface.MONOSPACE)

    // ---------------------------------------------------------------- session (so "text badal" / "teen options" reuse the frames)
    /** [photo] = an AI-edited full photo (no second cutout). Hooks saved from v1.48.1 on are clean ("hook_ok"); older ones are re-checked. */
    class Session(val video: String, val frames: List<File>, val stats: List<FrameStats>, var hook: String, var size: ThumbSize, var code: List<String>, var photo: Boolean = false) {
        fun save(ctx: Context) {
            val j = JSONObject().put("video", video).put("hook", hook).put("hook_ok", true).put("photo", photo).put("size", size.id).put("code", JSONArray(code))
                .put("frames", JSONArray(frames.map { it.absolutePath }))
                .put("stats", JSONArray(stats.map { s -> JSONObject().put("ms", s.ms).put("conf", s.faceConf.toDouble()).put("sharp", s.sharp.toDouble()).put("eyes", s.eyes.toDouble()).put("bright", s.bright.toDouble())
                    .apply { s.face?.let { put("face", JSONArray(listOf(it.l, it.t, it.r, it.b).map { v -> v.toDouble() })) } } }))
            File(dir(ctx), "session.json").writeText(j.toString())
        }
        companion object {
            fun load(ctx: Context): Session? = try {
                val j = JSONObject(File(dir(ctx), "session.json").readText())
                val fr = j.getJSONArray("frames").let { a -> (0 until a.length()).map { File(a.getString(it)) } }.filter { it.exists() }
                val st = j.getJSONArray("stats").let { a -> (0 until a.length()).map { i -> val o = a.getJSONObject(i)
                    FrameStats(o.getLong("ms"), o.optJSONArray("face")?.let { f -> TBox(f.getDouble(0).toFloat(), f.getDouble(1).toFloat(), f.getDouble(2).toFloat(), f.getDouble(3).toFloat()) },
                        o.optDouble("conf", 0.0).toFloat(), o.optDouble("sharp", 0.0).toFloat(), o.optDouble("eyes", 0.5).toFloat(), o.optDouble("bright", 0.5).toFloat()) } }
                if (fr.isEmpty() || fr.size != st.size) null
                else Session(j.optString("video"), fr, st,
                    // a v1.48 session may carry transcript garbage as its hook → keep it only if it is the title's words, else ask
                    if (j.optBoolean("hook_ok", false)) j.optString("hook") else (ThumbStudio.headline(ctx, j.optString("video"), null, j.optString("hook")) ?: ""),
                    ThumbSize.of(j.optString("size")), j.optJSONArray("code")?.let { a -> (0 until a.length()).map { a.getString(it) } } ?: ThumbPainter.DEFAULT_CODE, j.optBoolean("photo", false))
            } catch (_: Throwable) { null }
        }
    }

    // ---------------------------------------------------------------- video → best frames
    /** Newest video: his camera recordings first (raw, no burnt captions), else any video. */
    fun newestVideo(ctx: Context): Uri? {
        fun q(sel: String?, args: Array<String>?): Uri? = try {
            ctx.contentResolver.query(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, arrayOf(MediaStore.Video.Media._ID), sel, args, MediaStore.Video.Media.DATE_ADDED + " DESC")?.use { c ->
                if (c.moveToFirst()) android.content.ContentUris.withAppendedId(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, c.getLong(0)) else null }
        } catch (_: Throwable) { null }
        return (if (Build.VERSION.SDK_INT >= 29) q(MediaStore.Video.Media.RELATIVE_PATH + " LIKE ?", arrayOf("DCIM/Camera%")) else null) ?: q(null, null)
    }

    /** ~24 frames across the video (3%..97%), each measured; at most [budgetMs] so a slow phone never hangs. */
    fun sample(ctx: Context, uri: Uri, n: Int = 24, budgetMs: Long = 20_000): List<Pair<Bitmap, FrameStats>> {
        sampler?.let { return it(ctx, uri) }
        val out = ArrayList<Pair<Bitmap, FrameStats>>()
        val t0 = System.currentTimeMillis()
        val r = MediaMetadataRetriever()
        try {
            r.setDataSource(ctx, uri)
            val dur = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: return out
            for (k in 0 until n) {
                if (System.currentTimeMillis() - t0 > budgetMs) break
                val ms = (dur * (0.03 + 0.94 * k / max(1, n - 1))).toLong()
                val b = AutoEditEngine.frameAt(ctx, uri, ms, 360) ?: continue
                out.add(b to measure(b, ms))
            }
        } catch (_: Throwable) { } finally { try { r.release() } catch (_: Throwable) {} }
        return out
    }

    fun measure(b: Bitmap, ms: Long): FrameStats {
        val w = b.width and 1.inv(); val h = b.height
        val px = IntArray(w * h); b.getPixels(px, 0, b.width, 0, 0, w, h)
        val y = Pix.lumaOf(px)
        var face: TBox? = null; var conf = 0f; var eyes = 0.5f
        try {
            val b565 = Bitmap.createScaledBitmap(b, w, h, true).copy(Bitmap.Config.RGB_565, false)
            val faces = arrayOfNulls<FaceDetector.Face>(2)
            val nf = FaceDetector(w, h, 2).findFaces(b565, faces)
            val f = (0 until nf).mapNotNull { faces[it] }.filter { it.confidence() >= 0.3f }.maxByOrNull { it.eyesDistance() }
            if (f != null) {
                val p = android.graphics.PointF(); f.getMidPoint(p); val e = f.eyesDistance()
                face = FaceGeom.fromEyes(p.x, p.y, e).let { TBox(it.l / w, it.t / h, it.r / w, it.b / h) }
                conf = f.confidence(); eyes = EyeCheck.openness(y, w, h, p.x, p.y, e)
            }
        } catch (_: Throwable) {}
        val box = face?.scale(w.toFloat(), h.toFloat())
        val (bright, _) = Pix.meanStd(y, w, h, box)
        val (_, contrast) = Pix.meanStd(y, w, h, null)
        return FrameStats(ms, face, conf, Pix.laplacianVar(y, w, h, box), eyes, bright, contrast)
    }

    /** Small copy → cutout mask (null = not person-shaped → photo panel). */
    fun cutout(frame: Bitmap, faceN: TBox?): ThumbCutout.Mask? {
        val f = faceN ?: return null
        return try {
            val sw = 200; val sh = (frame.height * sw / frame.width.toFloat()).toInt()
            val s = Bitmap.createScaledBitmap(frame, sw, sh, true)
            val px = IntArray(sw * sh); s.getPixels(px, 0, sw, 0, 0, sw, sh)
            ThumbCutout.cut(px, sw, sh, f.scale(sw.toFloat(), sh.toFloat()))
        } catch (_: Throwable) { null }
    }

    // ---------------------------------------------------------------- make / re-render
    class Made(val files: List<File>, val checks: List<Checklist>, val hook: ThumbHook, val size: ThumbSize, val cutouts: Int, val needsText: Boolean = false)
    /** v1.48.1: frames are ready but no clean headline (no typed text, no title) → he types 2-5 words in the studio. */
    const val ASK_TEXT = "✏️ Thumbnail pe kya likhna hai? Video ka title ya 2-5 words likho (jaise: FIRST CODING LANGUAGE?). Transcript se ulta-seedha text nahi daalungi."

    fun make(ctx: Context, uri: Uri, hookRaw: String?, size: ThumbSize): Made? {
        val frames = sample(ctx, uri)
        if (frames.isEmpty()) return null
        val top = FrameScore.top(frames.map { it.second }, 3, faceArea = true)
        val keep = top.mapIndexed { i, p ->
            val small = frames.first { it.second === p.stats }.first
            // re-grab the chosen moment at full size for the render (fixtures: the sample itself)
            val big = if (sampler == null) AutoEditEngine.frameAt(ctx, uri, p.stats.ms, 1920) ?: small else small   // v1.48.1: full res (1080 shrank landscape frames)
            val f = File(dir(ctx), "frame_$i.jpg"); FileOutputStream(f).use { big.compress(Bitmap.CompressFormat.JPEG, 94, it) }
            f to p.stats
        }
        // v1.48.1: words only from what he typed or the video's title — never raw transcript / OCR ("YAWN TO FIRSE TOGUN")
        val hook = headline(ctx, uri.toString(), hookRaw)
        val s = Session(uri.toString(), keep.map { it.first }, keep.map { it.second }, hook ?: "", size, ThumbPainter.DEFAULT_CODE)
        s.save(ctx)
        if (hook == null) return Made(emptyList(), emptyList(), ThumbHook(emptyList(), 0), size, 0, needsText = true)
        return render(ctx, s)
    }

    /** Variant A = best frame, B/C = the 2nd/3rd best when they are nearly as good (different expression), else the best. */
    fun render(ctx: Context, s: Session, sizes: List<ThumbSize> = listOf(s.size)): Made {
        if (s.hook.isBlank()) return Made(emptyList(), emptyList(), ThumbHook(emptyList(), 0), s.size, 0, needsText = true)   // v1.48.1: ask, never "YE DEKHO"/garbage
        val fonts = fonts(ctx)
        val maxSharp = s.stats.maxOf { it.sharp }
        val scores = s.stats.map { FrameScore.score(it, maxSharp) }
        val files = ArrayList<File>(); val checks = ArrayList<Checklist>(); var cut = 0
        val hook = HookWords.pick(s.hook)
        val maxUp = maxUpOverride ?: if (sampler == null) 1.5f else 0f   // v1.48.1: no frame stretched past 1.5x on the phone (fixtures are tiny on purpose)
        val cache = HashMap<Int, Pair<Bitmap, ThumbCutout.Mask?>>()
        for (size in sizes) for (v in ThumbVariant.values()) {
            val idx = v.ordinal.takeIf { it < s.frames.size && scores[it] >= scores[0] * 0.85f } ?: 0
            val (frame, mask) = cache.getOrPut(idx) { val b = BitmapFactory.decodeFile(s.frames[idx].absolutePath); b to (if (s.photo || !useCutout) null else cutout(b, s.stats[idx].face)) }
            val r = ThumbPainter.render(frame, s.stats[idx].face, mask, hook, size, v, fonts, s.code, if (maxSharp > 0) s.stats[idx].sharp / maxSharp else 1f, s.stats[idx].bright, maxUp)
            val f = File(dir(ctx), "thumb_${size.id}_${v.id}.jpg")
            FileOutputStream(f).use { r.bitmap.compress(Bitmap.CompressFormat.JPEG, 93, it) }
            try { PublicFiles.saveImage(ctx, f, "JARVIS_thumb_${size.id}_${v.id}_${System.currentTimeMillis() / 1000}.jpg") } catch (_: Throwable) {}
            files.add(f); checks.add(r.check); if (r.cutout) cut++
        }
        return Made(files, checks, hook, sizes.first(), cut)
    }

    /** Typed text → his last FRIDAY edit's typed hook / title for this video → the auto hook only if it is the title's words. null = ask him. */
    fun headline(ctx: Context, video: String, typed: String?, oldAuto: String? = null): String? {
        val j = try { AutoEditJob.last(ctx)?.takeIf { it.source == video } } catch (_: Throwable) { null }
        return HeadlineGuard.pick(typed?.takeIf { it.isNotBlank() } ?: j?.options?.hookText, j?.plan?.title, listOf(oldAuto, j?.plan?.hook))
    }

    fun openStudio(ctx: Context) = try {
        ctx.startActivity(Intent(ctx, ThumbStudioActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (_: Throwable) {}
}

/** Hands-free handlers for the 3 tools (V147Thumb slice). */
object ThumbExec {
    val IDS = setOf("thumb_make", "thumb_text", "thumb_options")

    fun run(ctx: Context, name: String, a: Map<String, String>, heard: String): HfResults.R = when (name) {
        "thumb_make" -> make(ctx, a, heard)
        "thumb_text" -> text(ctx, a, heard)
        "thumb_options" -> options(ctx, a, heard)
        else -> HandsFree.show(name, "❌ $name abhi nahi")
    }

    private fun bg(work: () -> Unit) { if (ThumbStudio.syncForTests || HandsFree.syncForTests) work() else Thread { try { work() } catch (_: Throwable) {} }.start() }
    private fun sizeOf(a: Map<String, String>, heard: String) = a["size"]?.takeIf { it.isNotBlank() }?.let { ThumbSize.of(it) } ?: ThumbSize.of(heard)

    private fun video(ctx: Context, a: Map<String, String>, heard: String): Uri? {
        a["video"]?.takeIf { it.isNotBlank() }?.let { return Uri.parse(it) }
        // "is video" right after a FRIDAY edit = that edit's raw source
        if (Regex("\\b(?:is|iss|isi|iski|iska|edit|abhi wali|wahi)\\b").containsMatchIn(heard.lowercase()))
            try { AutoEditJob.last(ctx)?.source?.takeIf { it.isNotBlank() }?.let { return Uri.parse(it) } } catch (_: Throwable) {}
        return ThumbStudio.newestVideo(ctx)
    }

    private fun say(m: ThumbStudio.Made, lead: String): String {
        val best = m.checks.withIndex().maxByOrNull { it.value.score }!!
        val tip = best.value.tips().firstOrNull()?.let { " Tip: $it." } ?: ""
        return "$lead \"${m.hook.text}\" · ${m.size.label}. A/B/C ready, best ${"ABC"[best.index % 3]} (${best.value.score}/100).$tip Gallery mein save + studio khula."
    }

    fun make(ctx: Context, a: Map<String, String>, heard: String): HfResults.R {
        val uri = video(ctx, a, heard) ?: return HandsFree.show("thumb_make", "🎬 Koi video nahi mili. Gallery mein video rakho ya video share karke bolo \"is video ka thumbnail bana\".", "Koi video nahi mili.")
        val size = sizeOf(a, heard); val hook = a["text"]?.takeIf { it.isNotBlank() } ?: HookWords.fromCommand(heard)
        val first = HandsFree.show("thumb_make", "🖼️ Thumbnail bana rahi hoon — best frame chun rahi hoon (face, sharp, aankhen khuli), 3 options aa rahe hain…", "Thumbnail bana rahi hoon, best frame chun rahi hoon.")
        var done: HfResults.R? = null
        bg {
            val m = ThumbStudio.make(ctx, uri, hook, size)
            done = if (m == null) HandsFree.show("thumb_make", "❌ Video se frame nahi nikal paaye. Dusri video try karo.", "Video se frame nahi nikal paaye.")
            else if (m.needsText) HandsFree.show("thumb_make", ThumbStudio.ASK_TEXT, "Thumbnail pe kya likhna hai? Do se paanch words bolo ya likho.", mapOf("ask" to "text")).also { ThumbStudio.openStudio(ctx) }
            else HandsFree.show("thumb_make", say(m, "✅ Thumbnail ready:"), "Teen thumbnail ready, studio khol diya.", mapOf("file" to m.files.first().absolutePath, "score" to m.checks.first().score.toString()))
                .also { ThumbStudio.openStudio(ctx) }
        }
        return done ?: first
    }

    fun text(ctx: Context, a: Map<String, String>, heard: String): HfResults.R {
        val s = ThumbStudio.Session.load(ctx) ?: return HandsFree.show("thumb_text", "Pehle thumbnail banao: \"is video ka thumbnail bana\".", "Pehle thumbnail banao.")
        val t = a["text"]?.takeIf { it.isNotBlank() } ?: HookWords.fromCommand(heard)
            ?: return HandsFree.show("thumb_text", "Naya text bolo, jaise: thumbnail me text \"5 MIN ME APP\" kar do.", "Naya text bolo.")
        s.hook = t; a["size"]?.takeIf { it.isNotBlank() }?.let { s.size = ThumbSize.of(it) }; s.save(ctx)
        var done: HfResults.R? = null
        bg { val m = ThumbStudio.render(ctx, s); done = HandsFree.show("thumb_text", say(m, "✏️ Text badal diya:"), "Text badal diya, teeno naye bana diye.", mapOf("file" to m.files.first().absolutePath)).also { ThumbStudio.openStudio(ctx) } }
        return done ?: HandsFree.show("thumb_text", "✏️ Text \"${HookWords.pick(t).text}\" laga rahi hoon…", "Text badal rahi hoon.")
    }

    fun options(ctx: Context, a: Map<String, String>, heard: String): HfResults.R {
        val s = ThumbStudio.Session.load(ctx)
        if (s == null || a["video"]?.isNotBlank() == true) return make(ctx, a, heard)
        if (s.hook.isBlank()) { ThumbStudio.openStudio(ctx); return HandsFree.show("thumb_options", ThumbStudio.ASK_TEXT, "Pehle thumbnail ka text batao.", mapOf("ask" to "text")) }
        sizeOf(a, heard).let { if (a["size"]?.isNotBlank() == true || Regex("\\b(?:short|shorts|reel|insta|instagram|youtube|story)\\b").containsMatchIn(heard.lowercase())) s.size = it }
        s.save(ctx)
        var done: HfResults.R? = null
        bg { val m = ThumbStudio.render(ctx, s); done = HandsFree.show("thumb_options", say(m, "🅰️🅱️©️ Teen options:"), "Teen options ready, studio khol diya.", mapOf("file" to m.files.first().absolutePath)).also { ThumbStudio.openStudio(ctx) } }
        return done ?: HandsFree.show("thumb_options", "🖼️ Teen options bana rahi hoon…", "Teen options bana rahi hoon.")
    }
}

/** The studio: A/B/C side by side with their CTR score, size switch, new text, phone-size preview. */
class ThumbStudioActivity : Activity() {
    private lateinit var body: LinearLayout
    var size: ThumbSize = ThumbSize.YOUTUBE

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        val (root, body0, footer) = UiKit.screen(this); body = body0
        body.addView(UiKit.appBar(this, "🖼️ Thumbnail Studio Pro", { finish() }))
        ThumbStudio.Session.load(this)?.let { size = it.size }
        fill()
        footer.addView(UiKit.primary(this, "📤  Best wala share karo") { best()?.let { try { PowerPack.shareFile(this, it) } catch (_: Throwable) {} } })
        setContentView(root)
    }

    private fun best(): File? = ThumbVariant.values().map { File(ThumbStudio.dir(this), "thumb_${size.id}_${it.id}.jpg") }.firstOrNull { it.exists() }

    fun fill() {
        while (body.childCount > 1) body.removeViewAt(1)
        body.addView(UiKit.secondary(this, "✨  ChatGPT se banwao (best quality)") { GptThumbActivity.open(this) })   // v1.48.1
        val s = ThumbStudio.Session.load(this)
        if (s == null) { body.addView(UiKit.helper(this, "Abhi koi thumbnail nahi. Bolo: \"is video ka thumbnail bana\".")); return }
        if (s.hook.isBlank()) {
            body.addView(UiKit.box(this, warn = true).apply { addView(UiKit.label(this@ThumbStudioActivity, ThumbStudio.ASK_TEXT)) })
            val f0 = UiKit.field(this, "2-5 words (jaise: FIRST CODING LANGUAGE?)", "")
            body.addView(f0)
            body.addView(UiKit.primary(this, "✏️  Ye text lagao") { val t = HeadlineGuard.clean(f0.text.toString()); if (t != null) { s.hook = t; s.save(this); ThumbStudio.render(this, s); fill() } })
            return
        }
        body.addView(UiKit.chips(this, ThumbSize.values().map { z -> UiKit.chip(this, (if (z == size) "● " else "") + z.label, if (z == size) UiKit.ChipKind.OK else UiKit.ChipKind.NORMAL).apply {
            setOnClickListener { s.size = z; s.save(this@ThumbStudioActivity); size = z; ThumbStudio.render(this@ThumbStudioActivity, s); fill() } } }))
        body.addView(UiKit.helper(this, "Text: \"${HookWords.pick(s.hook).text}\" · face kabhi cover nahi · palette teal/orange/yellow"))
        for (v in ThumbVariant.values()) {
            val f = File(ThumbStudio.dir(this), "thumb_${size.id}_${v.id}.jpg")
            if (!f.exists()) continue
            body.addView(UiKit.section(this, "${v.id} · ${v.label}"))
            val bm = BitmapFactory.decodeFile(f.absolutePath) ?: continue
            body.addView(ImageView(this).apply { setImageBitmap(bm); adjustViewBounds = true; setOnClickListener { try { PowerPack.shareFile(this@ThumbStudioActivity, f) } catch (_: Throwable) {} } },
                LinearLayout.LayoutParams(-1, -2))
            if (v == ThumbVariant.A) body.addView(ImageView(this).apply { setImageBitmap(ThumbPainter.feedPreview(bm, HookWords.pick(s.hook).text.lowercase().replaceFirstChar { it.uppercase() } + " | JARVIS")); adjustViewBounds = true },
                LinearLayout.LayoutParams(-1, -2).apply { topMargin = UiKit.dp(this@ThumbStudioActivity, 6) })
        }
        val field = UiKit.field(this, "Naya text (2-4 word)", s.hook)
        body.addView(UiKit.section(this, "Text badlo"))
        body.addView(field)
        body.addView(UiKit.secondary(this, "✏️  Text lagao") { s.hook = field.text.toString(); s.save(this); ThumbStudio.render(this, s); fill() })
    }
}
