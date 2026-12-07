package com.nishant.jarvis

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Bundle
import android.provider.MediaStore
import android.widget.ImageView
import android.widget.LinearLayout
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream

/**
 * v1.47 ✨ AI Photo Edit — Android half: picks the photo (asked photo → Thumbnail Studio's best frame → newest camera photo),
 * routes Gemini → free HF Space → offline grade, fits the result back to the same frame, and feeds it into
 * Thumbnail Studio (A/B/C re-rendered with the edited photo; the original session is kept for before/after + undo).
 */
object AiEdit {
    @Volatile var online: ((Context) -> Boolean)? = null
    @Volatile var syncForTests = false

    fun dir(ctx: Context) = File(ThumbStudio.dir(ctx), "ai").apply { mkdirs() }
    private fun isOnline(ctx: Context) = online?.invoke(ctx) ?: try { ScreenReader.online(ctx) } catch (_: Throwable) { true }

    class Result(val before: File, val after: File, val via: AiProv, val ask: AiAsk, val ms: Long, val note: String, val made: ThumbStudio.Made?)

    /** The photo to edit + its face box. */
    class Src(val file: File, val face: TBox?, val session: ThumbStudio.Session?)

    fun source(ctx: Context, photo: String?): Src? {
        photo?.takeIf { it.isNotBlank() }?.let { p ->
            val bm = decode(ctx, p) ?: return@let
            val f = File(dir(ctx), "src_${System.currentTimeMillis()}.jpg"); save(bm, f)
            return Src(f, ThumbStudio.measure(bm, 0).face, null)
        }
        ThumbStudio.Session.load(ctx)?.let { s -> return Src(s.frames[0], s.stats[0].face, s) }
        newestPhoto(ctx)?.let { u -> decode(ctx, u.toString())?.let { bm -> val f = File(dir(ctx), "src_${System.currentTimeMillis()}.jpg"); save(bm, f); return Src(f, ThumbStudio.measure(bm, 0).face, null) } }
        return null
    }

    fun newestPhoto(ctx: Context): Uri? = try {
        ctx.contentResolver.query(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, arrayOf(MediaStore.Images.Media._ID),
            "${MediaStore.Images.Media.RELATIVE_PATH} LIKE ?", arrayOf("DCIM/Camera%"), "${MediaStore.Images.Media.DATE_ADDED} DESC")?.use { c ->
            if (c.moveToFirst()) android.content.ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, c.getLong(0)) else null }
    } catch (_: Throwable) { null }

    private fun decode(ctx: Context, p: String): Bitmap? = try {
        if (p.startsWith("content:") || p.startsWith("file:")) ctx.contentResolver.openInputStream(Uri.parse(p))?.use { BitmapFactory.decodeStream(it) } else BitmapFactory.decodeFile(p)
    } catch (_: Throwable) { null }?.let { b -> val m = maxOf(b.width, b.height); if (m > 1600) Bitmap.createScaledBitmap(b, b.width * 1600 / m, b.height * 1600 / m, true) else b }

    private fun save(b: Bitmap, f: File) { FileOutputStream(f).use { b.compress(Bitmap.CompressFormat.JPEG, 93, it) } }

    /** Upload copy: long side ≤ 1280, JPEG 90 (Gemini / Spaces resize to ~1K anyway). */
    fun jpegFor(b: Bitmap): ByteArray {
        val m = maxOf(b.width, b.height)
        val s = if (m > 1280) Bitmap.createScaledBitmap(b, b.width * 1280 / m, b.height * 1280 / m, true) else b
        return ByteArrayOutputStream().also { s.compress(Bitmap.CompressFormat.JPEG, 90, it) }.toByteArray()
    }

    /** AI output → exactly the source frame (centre-crop to its aspect, then scale) so the face box and layout stay valid. */
    fun fitTo(out: Bitmap, w: Int, h: Int): Bitmap {
        val ra = w.toFloat() / h; val ro = out.width.toFloat() / out.height
        val crop = if (kotlin.math.abs(ra - ro) / ra < 0.01f) out
            else if (ro > ra) { val cw = (out.height * ra).toInt(); Bitmap.createBitmap(out, (out.width - cw) / 2, 0, cw, out.height) }
            else { val ch = (out.width / ra).toInt(); Bitmap.createBitmap(out, 0, (out.height - ch) / 2, out.width, ch) }
        // v1.48.1: never UPscale (a 1024 px AI result stretched to his 1920 px frame = the pixelated face); smaller stays native
        return if (crop.width == w && crop.height == h) crop else if (crop.width < w) crop else Bitmap.createScaledBitmap(crop, w, h, true)
    }

    fun offline(ctx: Context, b: Bitmap, face: TBox?): Bitmap {
        val lut = try { ctx.assets.open("lut/clean.lut").use { AiEditLocal.Lut.of(it.readBytes()) } } catch (_: Throwable) { null }
        val px = IntArray(b.width * b.height); b.getPixels(px, 0, b.width, 0, 0, b.width, b.height)
        val o = AiEditLocal.relight(px, b.width, b.height, face, lut)
        return Bitmap.createBitmap(o, b.width, b.height, Bitmap.Config.ARGB_8888)
    }

    /** Synchronous (call from a background thread). */
    fun run(ctx: Context, ask: AiAsk, photo: String? = null, forced: AiProv? = null): Result? {
        val t0 = System.currentTimeMillis()
        val src = source(ctx, photo) ?: return null
        val bm = BitmapFactory.decodeFile(src.file.absolutePath) ?: return null
        val prompt = AiPrompt.build(ask)
        val onl = isOnline(ctx)
        val plan = KaggleEdit.plan(ctx, AiEditPlan.of(ask, onl, Prefs.apiKey.isNotBlank(), if (forced == AiProv.KAGGLE) null else forced), onl, forced)   // v1.48 Kaggle
        var out: Bitmap? = null; var via = AiProv.OFFLINE; val notes = ArrayList<String>()
        val jpeg by lazy { jpegFor(bm) }
        for (p in plan) {
            when (p) {
                AiProv.KAGGLE -> { val o = KaggleEdit.edit(ctx, jpeg, prompt, forced == AiProv.KAGGLE)   // v1.48
                    if (o.jpeg != null) { out = BitmapFactory.decodeByteArray(o.jpeg, 0, o.jpeg.size); via = p } else if (o.why.isNotBlank()) notes += o.why }
                AiProv.GEMINI -> { val o = AiEditNet.gemini(jpeg, prompt, AiEditPlan.aspect(bm.width, bm.height), Prefs.apiKey)
                    if (o.jpeg != null) { out = BitmapFactory.decodeByteArray(o.jpeg, 0, o.jpeg.size); via = p } else notes += if (o.quota) AiEditSay.GEMINI_PAID else "Gemini: ${o.why}" }
                AiProv.HF -> { val o = AiEditNet.hf(jpeg, prompt, Prefs.hfToken)
                    if (o.jpeg != null) { out = BitmapFactory.decodeByteArray(o.jpeg, 0, o.jpeg.size); via = p } else notes += if (o.quota) AiEditSay.hfQuota(Prefs.hfToken.isNotBlank()) else "HF: ${o.why}" }
                AiProv.OFFLINE -> { out = offline(ctx, bm, src.face); via = p }
            }
            if (out != null) break
        }
        val after = fitTo(out ?: offline(ctx, bm, src.face), bm.width, bm.height)
        val af = File(dir(ctx), "after_${System.currentTimeMillis()}.jpg"); save(after, af)
        val bf = File(dir(ctx), "before.jpg"); src.file.copyTo(bf, overwrite = true)
        val made = try { feedThumb(ctx, src, af, after) } catch (_: Throwable) { null }
        try { PublicFiles.saveImage(ctx, af, "JARVIS_aiedit_${System.currentTimeMillis() / 1000}.jpg") } catch (_: Throwable) {}
        val note = when {
            via == AiProv.OFFLINE && ask.needsInternet && !plan.contains(AiProv.HF) -> AiEditSay.OFFLINE_NEEDS
            via == AiProv.OFFLINE && ask.needsInternet -> AiEditSay.ALL_FAILED + (notes.firstOrNull { it.length > 30 }?.let { " $it" } ?: "")
            else -> notes.firstOrNull { it == AiEditSay.GEMINI_PAID } ?: notes.firstOrNull { it.startsWith("☁️") } ?: ""
        }
        JSONObject().put("before", bf.absolutePath).put("after", af.absolutePath).put("via", via.name).put("label", ask.label).put("note", note).put("orig_session", src.session != null)
            .let { File(dir(ctx), "last.json").writeText(it.toString()) }
        return Result(bf, af, via, ask, System.currentTimeMillis() - t0, note, made)
    }

    /** Edited photo → Thumbnail Studio session (A/B/C all use it); the previous session is kept as session_before.json. */
    fun feedThumb(ctx: Context, src: Src, af: File, after: Bitmap): ThumbStudio.Made {
        val td = ThumbStudio.dir(ctx)
        val cur = File(td, "session.json"); val keep = File(dir(ctx), "session_before.json")
        if (cur.exists() && src.session != null && !(src.session.frames.size == 1 && src.session.frames[0].name.startsWith("after_"))) cur.copyTo(keep, overwrite = true)
        val m = ThumbStudio.measure(after, src.session?.stats?.get(0)?.ms ?: 0)
        val face = m.face ?: src.face
        val st = m.copy(face = face, faceConf = if (m.face != null) m.faceConf else (src.session?.stats?.get(0)?.faceConf ?: 0.5f))
        // v1.48.1: headline only from his words / the title (ask if none); the edited photo is a full photo → no second cutout
        val hook = src.session?.hook?.takeIf { it.isNotBlank() } ?: ThumbStudio.headline(ctx, src.session?.video ?: "", null) ?: ""
        val s = ThumbStudio.Session(src.session?.video ?: af.absolutePath, listOf(af), listOf(st), hook, src.session?.size ?: ThumbSize.YOUTUBE, src.session?.code ?: ThumbPainter.DEFAULT_CODE, photo = true)
        s.save(ctx)
        return ThumbStudio.render(ctx, s)
    }

    /** "original wapas": the Thumbnail Studio session from before the AI edit. */
    fun undo(ctx: Context): Boolean {
        val keep = File(dir(ctx), "session_before.json"); if (!keep.exists()) return false
        keep.copyTo(File(ThumbStudio.dir(ctx), "session.json"), overwrite = true)
        ThumbStudio.Session.load(ctx)?.let { ThumbStudio.render(ctx, it) }
        return true
    }

    fun open(ctx: Context) = try { ctx.startActivity(Intent(ctx, AiEditActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (_: Throwable) {}
}

/** Hands-free handler for thumb_ai_edit. */
object AiEditExec {
    const val ID = "thumb_ai_edit"
    private fun bg(work: () -> Unit) { if (AiEdit.syncForTests || HandsFree.syncForTests) work() else Thread { try { work() } catch (_: Throwable) {} }.start() }

    fun run(ctx: Context, a: Map<String, String>, heard: String): HfResults.R {
        val ask = AiParse.ask(heard, a["look"], a["colour"], a["text"])
        if (ask.looks.isEmpty()) { AiEdit.open(ctx); return HandsFree.show(ID, "✨ " + AiEditSay.NOTHING, "Kya badlun? Shocked, smile, suit, hoodie ya pro light bolo.") }
        val first = HandsFree.show(ID, "✨ AI photo edit: ${ask.label} — face tera hi rahega, ~30-60 sec…", "Photo edit kar rahi hoon, ${ask.looks.size} change, thoda time lagega.")
        var done: HfResults.R? = null
        bg {
            val r = AiEdit.run(ctx, ask, a["photo"], KaggleCore.forced(a["provider"]))
            done = if (r == null) HandsFree.show(ID, AiEditSay.NO_PHOTO, "Koi photo nahi mili.")
            else HandsFree.show(ID, AiEditSay.done(r.ask, r.via, r.ms).let { if (r.made?.needsText == true) it.replace("Thumbnail A/B/C mein laga diya", "Edited photo gallery mein save. Thumbnail ke liye 2-5 words likho (Thumbnail Studio)") else it } + (if (r.note.isNotBlank()) "\n" + r.note else ""),
                if (r.via == AiProv.OFFLINE && r.ask.needsInternet) "Expression aur kapde ke liye internet aur AI chahiye, abhi sirf light theek ki." else "Photo edit ho gaya, thumbnail mein laga diya.",
                mapOf("file" to r.after.absolutePath, "via" to r.via.name)).also { AiEdit.open(ctx) }
        }
        return done ?: first
    }
}

/** ✨ AI Photo Edit screen: chips + free text, before/after toggle, "Thumbnail Studio mein dekho", undo. */
class AiEditActivity : Activity() {
    private lateinit var body: LinearLayout
    private var showBefore = false
    private var busy = false
    companion object { const val PICK = 4701 }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        val (root, body0, footer) = UiKit.screen(this); body = body0
        body.addView(UiKit.appBar(this, "✨ AI Photo Edit", { finish() }))
        fill()
        footer.addView(UiKit.primary(this, "🖼️  Thumbnail Studio mein dekho") { ThumbStudio.openStudio(this) })
        setContentView(root)
    }

    private fun last(): JSONObject? = try { JSONObject(File(AiEdit.dir(this), "last.json").readText()) } catch (_: Throwable) { null }

    fun fill() {
        while (body.childCount > 1) body.removeViewAt(1)
        val l = last()
        body.addView(UiKit.helper(this, "Face tera hi rahega, pose + frame same. Expression/kapde ke liye internet + Gemini key (paid) ya free HF chahiye; offline sirf pro light."))
        KaggleUi.statusChip(this, body)   // v1.48
        if (l != null) {
            val f = File(if (showBefore) l.optString("before") else l.optString("after"))
            BitmapFactory.decodeFile(f.absolutePath)?.let { bm ->
                body.addView(UiKit.section(this, (if (showBefore) "⬅️ BEFORE" else "✨ AFTER") + " · " + l.optString("label") + " · " + l.optString("via").lowercase()))
                body.addView(ImageView(this).apply { setImageBitmap(bm); adjustViewBounds = true; setOnClickListener { showBefore = !showBefore; fill() } }, LinearLayout.LayoutParams(-1, -2))
            }
            body.addView(UiKit.chips(this, listOf(
                UiKit.chip(this, if (showBefore) "● Before" else "Before", if (showBefore) UiKit.ChipKind.OK else UiKit.ChipKind.NORMAL).apply { setOnClickListener { showBefore = true; fill() } },
                UiKit.chip(this, if (!showBefore) "● After" else "After", if (!showBefore) UiKit.ChipKind.OK else UiKit.ChipKind.NORMAL).apply { setOnClickListener { showBefore = false; fill() } },
                UiKit.chip(this, "↩️ Original wapas", UiKit.ChipKind.NORMAL).apply { setOnClickListener { if (AiEdit.undo(this@AiEditActivity)) toast("Thumbnail original photo pe wapas") } })))
            l.optString("note").takeIf { it.isNotBlank() }?.let { body.addView(UiKit.helper(this, it)) }
        } else body.addView(UiKit.helper(this, "Pehle thumbnail banao ya gallery se photo chuno, fir neeche se look chuno."))
        body.addView(UiKit.section(this, "Look chuno"))
        val colour = UiKit.field(this, "T-shirt colour (laal, kala, neela…)", "black")
        body.addView(UiKit.chips(this, AiLook.CHIPS.map { lk -> UiKit.chip(this, lk.chip, UiKit.ChipKind.NORMAL).apply { setOnClickListener { go(AiAsk(listOf(lk), if (lk == AiLook.TSHIRT) (AiParse.colour(" " + colour.text + " ") ?: colour.text.toString().ifBlank { "black" }) else null)) } } }))
        body.addView(colour)
        body.addView(UiKit.section(this, "Apna text"))
        val free = UiKit.field(this, "Jaise: chashma laga do, background office", "")
        body.addView(free)
        body.addView(UiKit.secondary(this, "✨  Ye edit karo") { val t = free.text.toString(); if (t.isNotBlank()) go(AiParse.ask(t, free = t).let { a -> if (a.looks.size > 1) a.copy(looks = a.looks.filter { it != AiLook.FREE } + AiLook.FREE) else a }) })
        body.addView(UiKit.secondary(this, "📷  Gallery se photo chuno") { try { startActivityForResult(Intent(Intent.ACTION_GET_CONTENT).setType("image/*"), PICK) } catch (_: Throwable) {} })
    }

    private fun toast(m: String) = android.widget.Toast.makeText(this, m, android.widget.Toast.LENGTH_SHORT).show()
    private var picked: String? = null
    @Deprecated("Activity API") override fun onActivityResult(req: Int, res: Int, data: Intent?) {
        super.onActivityResult(req, res, data)
        if (req == PICK && res == RESULT_OK) data?.data?.let { picked = it.toString(); toast("Photo li — ab look chuno") }
    }

    private fun go(ask: AiAsk) {
        if (busy) return; busy = true
        toast("✨ ${ask.label} — ~30-60 sec…")
        val ph = picked
        Thread {
            val r = try { AiEdit.run(this, ask, ph) } catch (_: Throwable) { null }
            runOnUiThread { busy = false; picked = null; showBefore = false; if (r == null) toast(AiEditSay.NO_PHOTO); fill() }
        }.start()
    }
}
