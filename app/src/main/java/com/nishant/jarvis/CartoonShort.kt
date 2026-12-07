package com.nishant.jarvis

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * v1.32 "Cartoon Short" — the faceless-channel (Phone 2 Code) editor, after the desktop Oct 25 cartoon recipe:
 * his real face never appears (the picture is replaced every frame by the cartoon presenter, keyword icon scenes and the
 * clips/screen recordings he picks; his video is used for its voice only), no top text, bold Roman-Hinglish captions on the
 * chest band below the presenter's face, logo palette, ducked music, last 0.5 s thumbnail.
 *
 * Honest limit: real AI lip-sync is not possible free on the phone, so the presenter "talks" by an audio-driven jaw
 * stretch + head bob (voice loudness -> mouth open / scale bounce), not true lip-sync.
 */
object CartoonShort {
    const val ID = "cartoon"
    const val NAME = "Cartoon Short (faceless)"
    const val ASSET = "presenter/nishant_cartoon.jpg"
    const val ICON = "icon:"
    const val CLIP_MODE = "cclip"
    const val ICON_MODE = "icon"

    /** Bundled presenter (his cartoon logo, 1080 square): face incl. hair + chin, and the mouth (image fractions). */
    val FACE_IMG = NBox(0.30f, 0.05f, 0.76f, 0.69f)
    const val MOUTH_X = 0.51f
    const val MOUTH_Y = 0.545f
    /** Presenter circle in the output: centre (fraction of W / H) and diameter (fraction of W). */
    const val PX = 0.5f
    const val PY = 0.385f
    const val PD = 0.94f
    const val CAP_Y = 0.745f

    fun isOn(o: ProOptions) = o.scenes == ID

    fun options(base: ProOptions = ProOptions()): ProOptions = base.copy(
        scenes = ID, styleName = NAME, capStyle = CapStyle.REEL, capWords = 3, capCase = "upper", capY = CAP_Y,
        cards = false, broll = false, stockOptIn = false, brollMode = "full", stickers = false, transition = "none",
        zoom = 0f, shake = false, sfx = true, sfxDensity = 0.6f, music = base.music ?: "loop_hiphop", musicLevel = 1.1f,
        grade = "none", autoBalance = false, smoothSkin = false, hook = false, hookText = null,
        thumbnail = true, speed = 1f, removeRetakes = true, romanCaps = true, upscale1080 = true, progressBar = false,
        accent = 0xFFFDE500.toInt(), accent2 = 0xFFFA963D.toInt())

    /** The presenter's face (incl. hair/chin) in output coordinates at framing scale [s] (zoom about the face centre). */
    fun faceOut(s: Float = 1f): NBox {
        val dW = PD; val dH = PD * 1080f / 1920f
        val l = PX + (FACE_IMG.l - 0.5f) * dW; val r = PX + (FACE_IMG.r - 0.5f) * dW
        val t = PY + (FACE_IMG.t - 0.5f) * dH; val b = PY + (FACE_IMG.b - 0.5f) * dH
        if (s == 1f) return NBox(l, t, r, b)
        val cx = (l + r) / 2; val cy = ZOOM_Y
        return NBox(cx + (l - cx) * s, cy + (t - cy) * s, cx + (r - cx) * s, cy + (b - cy) * s)
    }
    /** close-up framing: zoom 1.15 about this height (keeps the chin above the caption band) */
    const val ZOOM_Y = 0.30f
    const val CLOSE = 1.15f

    /** Jaw weight of a presenter-image point: 0 above the mouth line, 1 on the lower lip / chin, back to 0 at the neck. */
    fun jaw(u: Float, v: Float): Float {
        val wx = 1f - ((u - MOUTH_X - 0.01f) / 0.17f).let { it * it }
        if (wx <= 0f) return 0f
        val y0 = MOUTH_Y; val y1 = y0 + 0.05f; val y2 = y0 + 0.22f
        val wy = when { v <= y0 -> 0f; v < y1 -> (v - y0) / (y1 - y0); v < y2 -> 1f - (v - y1) / (y2 - y1); else -> 0f }
        return wx * wy
    }

    /** Voice loudness (dBFS of a 20 ms frame) -> mouth opening 0..1. */
    fun amp(db: Float): Float = ((db + 46f) / 26f).coerceIn(0f, 1f)

    /**
     * Picture plan on top of the presenter: his clips (full screen, ~3 s, spread out) and keyword icon scenes
     * (1.6-2.6 s on a content word that has an icon, >= 3.5 s of presenter between scenes, <= 40 % of the video).
     * Everything else is the presenter talking. Pure.
     */
    fun scenes(pages: List<CapPage>, main: Long, nClips: Int, speed: Float = 1f): List<BrollSlot> {
        val out = ArrayList<BrollSlot>()
        out.addAll(CreatorReel.clipSlots(pages, 1500L, main, nClips, speed).map { it.copy(mode = CLIP_MODE) })
        var used = out.sumOf { it.dur }
        var lastEnd = 2500L - 3500L
        for (p in pages) {
            if (p.s < 2500 || p.s > main - 2600) continue
            if (used > main * 0.40f) break
            val w = p.words.firstOrNull { Stopwords.isContent(it.text) && Icons.forWord(it.text) != null } ?: continue
            val d = (p.e - p.s + 500).coerceIn(1600L, 2600L)
            val s = p.s
            if (s - lastEnd < 3500) continue
            if (out.any { s < it.t + it.dur + 1500 && it.t < s + d + 1500 }) continue
            out.add(BrollSlot(s, d, ICON + Icons.forWord(w.text), ICON_MODE)); used += d; lastEnd = s + d
        }
        return out.sortedBy { it.t }
    }

    /** Presenter framing for output time [t]: alternates wide / close-up on every presenter stretch (after each scene). */
    fun framing(broll: List<BrollSlot>, t: Long): Float {
        val k = broll.count { it.t + it.dur <= t }
        return if (k % 2 == 1) CLOSE else 1f
    }

    /** Builder hook: same cuts / captions as the Creator Reel, the picture replaced by the presenter plan. */
    fun finish(e: ProEdl, db: FloatArray?): ProEdl {
        val sc = scenes(e.pages, e.mainMs, e.opt.myClips.size, e.speed)
        val sfx = ArrayList<SfxCue>()
        if (e.opt.sfx) {
            for (b in sc) sfx.add(SfxCue(max(0L, b.t - 80), "whoosh", -16f))
            if (e.tail != null) sfx.add(SfxCue(e.mainMs, "click", -16f))
        }
        val lay = ProLayout(CAP_Y, CAP_Y, CAP_Y - 0.12f, CAP_Y - 0.06f)
        return e.copy(broll = sc, stickers = emptyList(), cards = emptyList(), punches = emptyList(), transitions = emptyList(), hook = null,
            sfx = sfx.sortedBy { it.t }, layout = lay, face = null, voiceDb = db, endCard = null)
    }

    // ------------------------------------------------------------------ v1.61.2 Edit Studio "🎨 Cartoon mein badlo"
    /**
     * v1.61.2 (his Nov 2 ask: "mene apni video jarvis se edit karai aur mai usi video ko cartoon mai … convert kar saku … uper hi
     * hona chahiye — Edit Studio mai"). The SAME Cartoon Short engine as the Video Editor chip, fed his Edit Studio project:
     * [options] for the cartoon look, but his cuts stay (speed / retake removal / trim / restored+removed spans are his, and when the
     * project was not a reel its kept spans are pinned so the reel's extra lead-in / repeat cuts cannot change them), his captions
     * stay (same words, his caption fixes + Studio edits), his voice level and his music choice stay (no music stays no music).
     * Only the picture becomes the cartoon presenter + icon scenes. Pure (V1612CartoonTest).
     */
    const val STUDIO_BUTTON = "🎨 Cartoon mein badlo"
    const val STUDIO_TAG = "v1612Cartoon"

    fun fromEdit(base: ProOptions, keep: List<Span>? = null): ProOptions {
        val pins = if (keep != null && !CreatorReel.isOn(base) && !isOn(base)) keep else emptyList()
        return options(base).copy(speed = base.speed, removeRetakes = base.removeRetakes, music = base.music, musicLevel = base.musicLevel,
            thumbUri = base.thumbUri, forceKeep = mergeSpans(base.forceKeep + pins), viral = null)
    }

    /** A copy of his project as a Cartoon Short (new export, new project — his original video and project are never touched). */
    fun fork(j: AutoEditJob, keep: List<Span>? = null): AutoEditJob {
        val c = AutoEditJob.fromJson(j.toJson())
        c.pro = fromEdit(j.pro, keep)
        c.output = null; c.outputFile = null; c.thumbFile = null; c.exportNote = ""
        c.styleNote = "Style: $NAME (Edit Studio se — tumhare cuts, captions, awaaz same)"
        return c
    }

    fun mergeSpans(spans: List<Span>): List<Span> {
        val out = ArrayList<Span>()
        for (sp in spans.filter { it.e > it.s }.sortedBy { it.s }) {
            if (out.isNotEmpty() && sp.s <= out.last().e) out[out.size - 1] = Span(out.last().s, max(out.last().e, sp.e)) else out.add(sp)
        }
        return out
    }

    // ------------------------------------------------------------------ presenter image
    @Volatile private var cached: Pair<String, Bitmap>? = null
    /** His picked presenter image, else the bundled cartoon logo. */
    fun presenter(ctx: Context, o: ProOptions): Bitmap? {
        val key = o.presenter ?: ASSET
        cached?.let { if (it.first == key) return it.second }
        val b = try {
            o.presenter?.let { BitmapFactory.decodeFile(it) } ?: ctx.assets.open(ASSET).use { BitmapFactory.decodeStream(it) }
        } catch (_: Exception) { null } ?: return null
        val sq = min(b.width, b.height)
        val c = Bitmap.createBitmap(b, (b.width - sq) / 2, (b.height - sq) / 2, sq, sq)
        val s = if (sq > 1080) Bitmap.createScaledBitmap(c, 1080, 1080, true) else c
        cached = key to s
        return s
    }

    /** The painted presenter frame (no captions) — the base of the auto thumbnail; never a frame of his real video. */
    fun thumbBase(ctx: Context, e: ProEdl, fonts: ProFonts): Bitmap {
        val p = ProPainter(e.copy(pages = emptyList(), broll = emptyList(), voiceDb = null, tail = null), fonts, null, null) { _, _ -> null }
        p.presenter = presenter(ctx, e.opt)
        val b = Bitmap.createBitmap(ProPainter.W, ProPainter.H, Bitmap.Config.ARGB_8888)
        p.draw(android.graphics.Canvas(b), 1000L)
        return b
    }
}
