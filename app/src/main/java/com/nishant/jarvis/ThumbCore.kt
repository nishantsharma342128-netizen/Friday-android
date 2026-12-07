package com.nishant.jarvis

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * v1.47 🖼️ Thumbnail Studio Pro — the pure half (no Android): frame scoring, hook words, text fit, face-safe layout,
 * CTR checklist. ThumbPainter draws what ThumbLayout plans; ThumbStudio feeds it frames from his video.
 * Rules from Nishant: big 2-4 word text, his palette, NOTHING over his face, no white filler cards, no template look.
 */
data class TBox(val l: Float, val t: Float, val r: Float, val b: Float) {
    val w get() = r - l
    val h get() = b - t
    val cx get() = (l + r) / 2f
    val cy get() = (t + b) / 2f
    val area get() = max(0f, w) * max(0f, h)
    fun intersects(o: TBox) = l < o.r && o.l < r && t < o.b && o.t < b
    fun grow(m: Float) = TBox(l - m, t - m, r + m, b + m)
    fun inside(o: TBox, eps: Float = 0.5f) = l >= o.l - eps && t >= o.t - eps && r <= o.r + eps && b <= o.b + eps
    fun scale(sx: Float, sy: Float = sx) = TBox(l * sx, t * sy, r * sx, b * sy)
}

enum class ThumbSize(val id: String, val w: Int, val h: Int, val label: String) {
    YOUTUBE("youtube", 1280, 720, "YouTube 16:9"), SHORT("short", 1080, 1920, "Shorts/Reel 9:16"), INSTA("insta", 1080, 1350, "Insta 4:5");
    val landscape get() = w > h
    companion object {
        fun of(s: String?): ThumbSize {
            val t = (s ?: "").lowercase()
            return when {
                Regex("\\b(?:insta post|instagram post|post|4:5|feed|square)\\b").containsMatchIn(t) -> INSTA
                Regex("\\b(?:short|shorts|reel|reels|story|9:16|vertical|cover)\\b").containsMatchIn(t) -> SHORT
                Regex("\\b(?:insta|instagram)\\b").containsMatchIn(t) -> INSTA
                else -> YOUTUBE
            }
        }
    }
}

/** His palette (Oct 31 brief). */
object ThumbPalette {
    const val TEAL_DARK = 0xFF0A343F.toInt()
    const val TEAL = 0xFF04717F.toInt()
    const val ORANGE = 0xFFFA963D.toInt()
    const val YELLOW_SOFT = 0xFFFCC565.toInt()
    const val YELLOW = 0xFFFDE500.toInt()
    const val WHITE = 0xFFFFFFFF.toInt()
    const val INK = 0xFF061E25.toInt()
}

// ---------------------------------------------------------------- frame picker
/** What the phone measured on one sampled frame (face from android.media.FaceDetector; the rest from pixels). */
data class FrameStats(
    val ms: Long,
    val face: TBox?,            // normalised 0..1 in the frame
    val faceConf: Float = 0f,   // FaceDetector confidence (0..1)
    val sharp: Float = 0f,      // variance of Laplacian on the face (or whole frame without a face)
    val eyes: Float = 0.5f,     // 0 closed .. 1 clearly open (EyeCheck)
    val bright: Float = 0.5f,   // mean luma 0..1 of the face
    val contrast: Float = 0.2f, // luma std 0..1 of the frame
)

data class FramePick(val stats: FrameStats, val score: Float, val why: String)

object FrameScore {
    /** 0..1 — face present + big enough, sharp (relative to this video's sharpest), eyes open, well exposed, not at the edge. */
    fun score(f: FrameStats, maxSharp: Float): Float {
        val sharpN = if (maxSharp <= 0f) 0.5f else (f.sharp / maxSharp).coerceIn(0f, 1f)
        val expo = 1f - (abs(f.bright - 0.55f) / 0.45f).coerceIn(0f, 1f)
        val face = f.face ?: return 0.15f * sharpN + 0.1f * expo     // no face → only if nothing better exists
        val area = face.area
        val size = when { area < 0.012f -> 0.2f; area < 0.03f -> 0.6f; area <= 0.30f -> 1f; else -> 0.7f }
        val edge = min(min(face.l, 1f - face.r), min(face.t, 1f - face.b))
        val center = if (edge < 0.01f) 0.3f else 1f
        val conf = f.faceConf.coerceIn(0f, 1f)
        return 0.30f + 0.18f * conf * size + 0.27f * sharpN + 0.15f * f.eyes.coerceIn(0f, 1f) + 0.06f * expo + 0.04f * center
    }

    /** Best [n] frames, at least [gapMs] apart (three really different moments, not three copies). */
    fun top(frames: List<FrameStats>, n: Int = 3, gapMs: Long = 1500, faceArea: Boolean = false): List<FramePick> {
        if (frames.isEmpty()) return emptyList()
        val maxSharp = frames.maxOf { it.sharp }
        val scored = frames.map { FramePick(it, score(it, maxSharp) + (if (faceArea) areaBonus(it) else 0f), why(it, maxSharp)) }.sortedByDescending { it.score }
        val out = ArrayList<FramePick>()
        for (p in scored) { if (out.none { abs(it.stats.ms - p.stats.ms) < gapMs }) out.add(p); if (out.size == n) break }
        if (out.size < n) for (p in scored) { if (p !in out) out.add(p); if (out.size == n) break }
        return out
    }

    /** v1.48.1: the bigger the (sharp) face, the fewer pixels get stretched — up to +0.15 at ≥ 6% of the frame. */
    fun areaBonus(f: FrameStats): Float = f.face?.let { 0.15f * (it.area / 0.06f).coerceIn(0f, 1f) } ?: 0f

    fun why(f: FrameStats, maxSharp: Float): String = buildString {
        if (f.face == null) { append("face nahi mila"); return@buildString }
        append("face ✓")
        append(if (maxSharp > 0 && f.sharp >= 0.7f * maxSharp) ", sharp ✓" else ", thoda blur")
        append(if (f.eyes >= 0.35f) ", aankhen khuli ✓" else ", aankh shayad band")
    }
}

/** Pixel measures on a luma array (0..255) — the same code runs on the phone and in the tests. */
object Pix {
    fun luma(argb: Int): Int = ((argb shr 16 and 255) * 299 + (argb shr 8 and 255) * 587 + (argb and 255) * 114) / 1000
    fun lumaOf(px: IntArray): IntArray = IntArray(px.size) { luma(px[it]) }

    /** Variance of the 4-neighbour Laplacian inside [box] (pixels) — the classic focus measure. */
    fun laplacianVar(y: IntArray, w: Int, h: Int, box: TBox? = null): Float {
        val x0 = max(1, (box?.l ?: 0f).toInt()); val y0 = max(1, (box?.t ?: 0f).toInt())
        val x1 = min(w - 2, (box?.r ?: w.toFloat()).toInt()); val y1 = min(h - 2, (box?.b ?: h.toFloat()).toInt())
        var n = 0; var s = 0.0; var s2 = 0.0
        for (yy in y0..y1) for (xx in x0..x1) {
            val i = yy * w + xx
            val l = (y[i - 1] + y[i + 1] + y[i - w] + y[i + w] - 4 * y[i]).toDouble()
            s += l; s2 += l * l; n++
        }
        if (n == 0) return 0f
        val m = s / n
        return (s2 / n - m * m).toFloat()
    }

    fun meanStd(y: IntArray, w: Int, h: Int, box: TBox? = null): Pair<Float, Float> {
        val x0 = max(0, (box?.l ?: 0f).toInt()); val y0 = max(0, (box?.t ?: 0f).toInt())
        val x1 = min(w - 1, (box?.r ?: w.toFloat()).toInt()); val y1 = min(h - 1, (box?.b ?: h.toFloat()).toInt())
        var n = 0; var s = 0.0; var s2 = 0.0
        for (yy in y0..y1) for (xx in x0..x1) { val v = y[yy * w + xx].toDouble(); s += v; s2 += v * v; n++ }
        if (n == 0) return 0f to 0f
        val m = s / n
        return (m / 255).toFloat() to (sqrt(max(0.0, s2 / n - m * m)) / 255).toFloat()
    }
}

/**
 * Eyes open? FaceDetector gives the eye midpoint + eye distance; an open eye is a dark iris on white sclera (high
 * contrast in a thin band), a closed eye is skin with one lash line. Score = eye-band contrast vs cheek contrast.
 */
object EyeCheck {
    /**
     * Open eye = a dark iris several rows tall + some white sclera brighter than the cheek; closed eye = skin with a
     * 1-2 row lash line and no sclera. Patches sit on the eye line (below the brows). 0 closed .. 1 open.
     */
    fun openness(y: IntArray, w: Int, h: Int, midX: Float, midY: Float, eyeDist: Float): Float {
        if (eyeDist < 6f) return 0.5f
        val cheek = Pix.meanStd(y, w, h, TBox(midX - eyeDist * 0.5f, midY + eyeDist * 0.55f, midX + eyeDist * 0.5f, midY + eyeDist * 0.8f)).first * 255f
        var sum = 0f
        for (ex in listOf(midX - eyeDist / 2, midX + eyeDist / 2)) {
            val x0 = (ex - eyeDist * 0.25f).toInt().coerceIn(0, w - 1); val x1 = (ex + eyeDist * 0.25f).toInt().coerceIn(0, w - 1)
            val y0 = (midY - eyeDist * 0.15f).toInt().coerceIn(0, h - 1); val y1 = (midY + eyeDist * 0.15f).toInt().coerceIn(0, h - 1)
            var darkRows = 0; var rows = 0; var bright = 0; var n = 0
            for (yy in y0..y1) {
                var mn = 255
                for (xx in x0..x1) { val v = y[yy * w + xx]; if (v < mn) mn = v; if (v > cheek + 22f) bright++; n++ }
                if (mn < cheek - 60f) darkRows++; rows++
            }
            if (rows == 0 || n == 0) return 0.5f
            val dr = darkRows.toFloat() / rows; val br = bright.toFloat() / n
            sum += 0.6f * ((dr - 0.15f) / 0.4f).coerceIn(0f, 1f) + 0.4f * (br / 0.08f).coerceIn(0f, 1f)
        }
        return (sum / 2f).coerceIn(0f, 1f)
    }
}

/** android.media.FaceDetector gives eye midpoint + eye distance; this is the face box we use everywhere (forehead → chin). */
object FaceGeom {
    fun fromEyes(mx: Float, my: Float, e: Float) = TBox(mx - 1.2f * e, my - 0.95f * e, mx + 1.2f * e, my + 1.45f * e)
    /** Inverse (for a box from another detector): eye midpoint x, y and eye distance. */
    fun eyes(f: TBox): Triple<Float, Float, Float> = Triple(f.cx, f.t + f.h * 0.396f, f.w / 2.4f)
}

// ---------------------------------------------------------------- hook words
data class ThumbHook(val words: List<String>, val key: Int) {
    val text get() = words.joinToString(" ")
}

object HookWords {
    private val STOP = setOf("mere", "meri", "mera", "ek", "ne", "apne", "apni", "apna", "kar", "diye", "diya", "hai", "hain", "ho", "ka", "ki", "ke", "ko",
        "se", "me", "mein", "aur", "toh", "to", "ye", "yeh", "wo", "woh", "is", "us", "iss", "bhi", "hi", "na", "jo", "main", "hum", "tum", "aap",
        "aapko", "the", "a", "an", "and", "of", "in", "my", "your", "i", "you", "dosto", "doston", "bhai", "guys", "video", "thumbnail", "text", "likho", "likh", "do", "karo", "kar", "lagao")
    private val POWER = setOf("FREE", "SECRET", "AI", "BEST", "NEVER", "STOP", "WOW", "APP", "JARVIS", "HACK", "TRICK", "PRO", "FAST", "NEW", "ZERO",
        "VIRAL", "FAIL", "WIN", "RICH", "PAISA", "PAISE", "KAMAO", "SIRF", "PHONE", "CODE", "CODING", "PYTHON", "MAGIC", "SHOCK", "REAL", "FAKE", "MONEY")
    const val DEFAULT = "YE DEKHO!"

    /** 2-4 strong words, CAPS; the keyword gets the accent colour (a number, a power word, else the longest word). */
    fun pick(raw: String?, fallback: String = DEFAULT): ThumbHook {
        val src = (raw ?: "").replace(Regex("[\"“”'‘’]"), " ").trim().ifBlank { fallback }
        var ws = src.split(Regex("\\s+")).map { it.replace(Regex("[^\\p{L}\\p{N}\\p{M}₹%!?+#.]"), "") }.filter { it.isNotBlank() && it != "." }
        if (ws.size > 4) ws = ws.filter { it.lowercase().trimEnd('!', '?', '.') !in STOP }.ifEmpty { ws }
        // long sentence: keep the densest 4-word run (numbers and power words count double)
        if (ws.size > 4) {
            var best = 0; var bestSc = -1
            for (i in 0..ws.size - 4) { val sc = ws.subList(i, i + 4).sumOf { weight(it) }; if (sc > bestSc) { best = i; bestSc = sc } }
            ws = ws.subList(best, best + 4)
        }
        while (ws.joinToString(" ").length > 26 && ws.size > 2) ws = ws.dropLast(1)
        val up = ws.map { it.uppercase() }.ifEmpty { listOf("YE", "DEKHO!") }
        val single = if (up.size == 1 && up[0].length <= 6) listOf(up[0]) else up
        return ThumbHook(single, keyIndex(single))
    }

    private fun weight(w: String): Int = when { w.any { it.isDigit() } || w.contains('₹') -> 3; w.uppercase().trimEnd('!', '?') in POWER -> 2; w.length >= 5 -> 1; else -> 0 }
    fun keyIndex(ws: List<String>): Int {
        ws.indexOfFirst { it.any { c -> c.isDigit() } || it.contains('₹') }.takeIf { it >= 0 }?.let { return it }
        ws.indexOfFirst { it.trimEnd('!', '?', '.') in POWER }.takeIf { it >= 0 }?.let { return it }
        return ws.indices.maxByOrNull { ws[it].trimEnd('!', '?').length } ?: 0
    }
    /** "ab text 'AI SE KAMAO' kar do" / "text badal ke 3 din me app" → the new words. */
    fun fromCommand(heard: String): String? {
        Regex("[\"“'‘]([^\"”'’]{2,40})[\"”'’]").find(heard)?.let { return it.groupValues[1].trim() }
        val t = heard.trim()
        Regex("(?i)(?:text|likha|likhawat|title)\\s*(?:ko|me|mein|mai)?\\s*(?:badal|badlo|change|kar|karo|rakho|likho|daalo)\\w*\\s*(?:ke|kar|do|de)?\\s*[:\\-]?\\s*(.{2,40})$").find(t)?.let { m ->
            val v = m.groupValues[1].trim().removeSuffix(" kar do").removeSuffix(" karo").removeSuffix(" rakho").removeSuffix(" likho").trim()
            if (v.isNotBlank() && !Regex("(?i)^(?:do|de|karo|kar do|please)$").matches(v)) return v
        }
        Regex("(?i)(?:text|likho|likh do|rakho)\\s*[:\\-]\\s*(.{2,40})$").find(t)?.let { return it.groupValues[1].trim() }
        Regex("(?i)^(.{2,40}?)\\s+(?:likh do|likho|likh de|text kar do|text rakho|kar do text)$").find(t)?.let { m -> return m.groupValues[1].replace(Regex("(?i)^(?:thumbnail\\s+(?:me|mein|mai|pe|par)\\s+)?"), "").trim() }
        return null
    }
}

// ---------------------------------------------------------------- text fit
data class TextFitResult(val lines: List<List<Int>>, val size: Float, val lineH: Float, val width: Float, val height: Float)

object TextFit {
    const val LINE = 0.98f
    /**
     * Biggest single size for [words] inside [boxW]x[boxH]: tries every 1-3 line split; [measure](text, size) = width.
     * Returns null when even [minSize] does not fit (the caller drops a word or shrinks the subject).
     */
    fun fit(words: List<String>, boxW: Float, boxH: Float, minSize: Float, maxSize: Float, measure: (String, Float) -> Float): TextFitResult? {
        if (words.isEmpty() || boxW <= 0 || boxH <= 0) return null
        var best: TextFitResult? = null
        for (split in splits(words.size, min(3, words.size))) {
            val lines = split.map { r -> r.joinToString(" ") { words[it] } }
            val w1 = lines.maxOf { measure(it, 100f) } / 100f
            val sz = min(maxSize, min(boxW / max(0.01f, w1), boxH / (split.size * LINE)))
            // prefer fewer lines unless more lines buy 12% more size (big + balanced like a designer, not 3 thin lines)
            val bonus = if (split.size == 1) 1.0f else if (split.size == 2) 1.04f else 0.9f
            if (best == null || sz * bonus > best.size * (if (best.lines.size == 2) 1.04f else if (best.lines.size == 1) 1f else 0.9f))
                best = TextFitResult(split, sz, sz * LINE, w1 * sz, split.size * sz * LINE)
        }
        return best?.takeIf { it.size >= minSize }
    }
    /** All ways to cut n words into k contiguous non-empty lines, for k in 1..maxLines. */
    fun splits(n: Int, maxLines: Int): List<List<List<Int>>> {
        val out = ArrayList<List<List<Int>>>()
        fun rec(start: Int, left: Int, acc: List<List<Int>>) {
            if (start == n) { out.add(acc); return }
            if (left == 0) return
            for (end in start + 1..n) rec(end, left - 1, acc + listOf((start until end).toList()))
        }
        rec(0, maxLines, emptyList())
        return out
    }
}

// ---------------------------------------------------------------- face-safe layout
enum class ThumbVariant(val id: String, val label: String) {
    A("A", "Hero + arrow"), B("B", "Keyword pill"), C("C", "Code card");
}

data class ThumbSticker(val kind: String, val box: TBox, val from: TBox? = null, val text: String = "")

/** Where everything goes on one W x H canvas. [subject] = where the source frame is drawn (cutout or panel). */
data class ThumbPlan(
    val size: ThumbSize, val variant: ThumbVariant,
    val subject: TBox, val face: TBox?, val faceSafe: TBox?,
    val textBox: TBox, val fit: TextFitResult, val hook: ThumbHook, val align: String,
    val stickers: List<ThumbSticker>, val subjectSide: String,
)

object ThumbLayout {
    /** Pixels around the face nothing may enter (hair, ears, chin): 9% of the face height + 1.5% of the short side. */
    fun safe(face: TBox, W: Int, H: Int) = face.grow(face.h * 0.09f + min(W, H) * 0.015f)

    fun minText(size: ThumbSize) = if (size.landscape) size.h * 0.115f else size.w * 0.105f
    fun maxText(size: ThumbSize) = if (size.landscape) size.h * 0.30f else size.w * 0.24f

    /**
     * [frameW]x[frameH] source frame, [face] normalised in it (null = no face: subject panel, text anywhere).
     * Plans the subject placement, the text block and the stickers; text and stickers never touch [ThumbPlan.faceSafe].
     */
    fun plan(size: ThumbSize, variant: ThumbVariant, frameW: Int, frameH: Int, face: TBox?, hook: ThumbHook, measure: (String, Float) -> Float, maxUpscale: Float = 0f): ThumbPlan {
        var faceScale = when (variant) { ThumbVariant.A -> 1f; ThumbVariant.B -> 0.92f; ThumbVariant.C -> 0.86f }
        // v1.48.1: never stretch his frame past [maxUpscale]x (0 = off) — a small face gets a smaller subject, not a pixelated one
        if (maxUpscale > 0f) faceScale = min(faceScale, faceScaleCap(size, frameW, frameH, face, maxUpscale))
        var h = hook
        for (attempt in 0 until 12) {
            val p = tryPlan(size, variant, frameW, frameH, face, h, measure, faceScale)
            if (p != null) return p
            if (attempt % 2 == 0 && h.words.size > 2) { h = ThumbHook(h.words.dropLast(1), min(h.key, h.words.size - 2)) } else faceScale *= 0.88f
        }
        // last resort: smallest readable text in the biggest free band (still never on the face)
        return tryPlan(size, variant, frameW, frameH, face, h, measure, 0.45f, force = true)!!
    }

    /** The faceScale at which the frame is drawn exactly [maxUp]x (the subject must also cover the canvas height). */
    fun faceScaleCap(size: ThumbSize, fw: Int, fh: Int, face: TBox?, maxUp: Float): Float {
        val faceN = face ?: TBox(0.35f, 0.25f, 0.65f, 0.45f)
        val base = when (size) { ThumbSize.YOUTUBE -> 0.44f * size.h; ThumbSize.SHORT -> 0.235f * size.h; ThumbSize.INSTA -> 0.30f * size.h }
        val sAt1 = base / max(1f, faceN.h * fh)          // frame scale at faceScale = 1
        return (maxUp / max(1e-4f, sAt1)).coerceAtMost(1f)
    }

    private fun tryPlan(size: ThumbSize, v: ThumbVariant, fw: Int, fh: Int, face0: TBox?, hook: ThumbHook, measure: (String, Float) -> Float, faceScale: Float, force: Boolean = false): ThumbPlan? {
        val W = size.w.toFloat(); val H = size.h.toFloat()
        val pad = min(W, H) * 0.05f
        val side = when { !size.landscape -> "center"; v == ThumbVariant.B -> "left"; else -> "right" }
        // 1) subject: scale so the face has the target height, then put the face at the target point
        val faceN = face0 ?: TBox(0.35f, 0.25f, 0.65f, 0.45f)
        val targetFaceH = faceScale * when (size) { ThumbSize.YOUTUBE -> 0.44f * H; ThumbSize.SHORT -> 0.235f * H; ThumbSize.INSTA -> 0.30f * H }
        val s = targetFaceH / max(1f, faceN.h * fh)
        val fcx = when { side == "left" -> 0.27f * W; side == "right" -> 0.73f * W; v == ThumbVariant.C -> 0.37f * W; else -> 0.5f * W }
        val fcy = when (size) { ThumbSize.YOUTUBE -> 0.43f * H; ThumbSize.SHORT -> 0.57f * H; ThumbSize.INSTA -> 0.61f * H }
        var ox = fcx - faceN.cx * fw * s; var oy = fcy - faceN.cy * fh * s
        // keep the bottom of the frame at/below the canvas bottom (no floating torso), never higher than the top
        if (oy + fh * s < H) oy = H - fh * s
        val subject = TBox(ox, oy, ox + fw * s, oy + fh * s)
        val face = face0?.let { TBox(ox + it.l * fw * s, oy + it.t * fh * s, ox + it.r * fw * s, oy + it.b * fh * s) }
        val fs = face?.let { safe(it, size.w, size.h) }
        // 2) text region = the free side of the face
        val canvas = TBox(pad, pad, W - pad, H - pad)
        val safeBand = if (size == ThumbSize.SHORT) TBox(pad, H * 0.14f, W - pad, H * 0.86f) else canvas   // Shorts: inside the grid crop
        val regions = ArrayList<Pair<String, TBox>>()
        if (size.landscape) {
            val gap = W * 0.015f
            val fsL = fs?.l ?: (W * 0.52f); val fsR = fs?.r ?: (W * 0.48f)
            if (side == "right") regions.add("left" to TBox(canvas.l, canvas.t, min(fsL - gap, W * 0.60f), canvas.b))
            else regions.add("right" to TBox(max(fsR + gap, W * 0.40f), canvas.t, canvas.r, canvas.b))
        } else {
            val gap = H * 0.012f
            val fsT = fs?.t ?: (H * 0.40f); val fsB = fs?.b ?: (H * 0.60f)
            regions.add("top" to TBox(safeBand.l, safeBand.t, safeBand.r, fsT - gap))
            regions.add("bottom" to TBox(safeBand.l, fsB + gap, safeBand.r, safeBand.b))
        }
        val minS = if (force) minText(size) * 0.8f else minText(size)
        var chosen: Triple<String, TBox, TextFitResult>? = null
        for ((name, r0) in regions) {
            if (r0.w < W * 0.22f || r0.h < minS) continue
            // C keeps the lower part of its column for the code card
            val r = when {
                v == ThumbVariant.C && size.landscape -> TBox(r0.l, r0.t, r0.r, r0.t + r0.h * 0.56f)
                v == ThumbVariant.A && size.landscape -> TBox(r0.l, r0.t, r0.r, r0.t + r0.h * 0.74f)
                else -> r0
            }
            val f = TextFit.fit(hook.words, r.w, r.h, minS, maxText(size), measure) ?: continue
            if (chosen == null || f.size > chosen.third.size * 1.15f) chosen = Triple(name, r, f)
        }
        val (rname, region, fit) = chosen ?: return null
        // 3) text block placed inside its region: landscape = vertically centred on the face line, portrait = near the face
        val bw = fit.width; val bh = fit.height
        val bx = when { !size.landscape -> (W - bw) / 2f; rname == "left" -> region.l + (region.w - bw) * 0.2f; else -> region.r - bw - (region.w - bw) * 0.2f }
        val by = when {
            size.landscape && v == ThumbVariant.C -> region.t + (region.h - bh) * 0.3f
            size.landscape && v == ThumbVariant.A -> region.t + (region.h - bh) * 0.35f
            size.landscape -> (fcy - bh / 2f).coerceIn(region.t, region.b - bh)
            rname == "top" -> region.b - bh - (region.h - bh) * 0.25f
            else -> region.t + (region.h - bh) * 0.25f
        }
        val text = TBox(bx, by, bx + bw, by + bh)
        val align = if (size.landscape) (if (rname == "left") "left" else "right") else "center"
        // 4) stickers in what is left (each checked against the face and the text)
        val stickers = ArrayList<ThumbSticker>()
        fun ok(b: TBox) = b.inside(TBox(0f, 0f, W, H)) && (fs == null || !b.intersects(fs)) && !b.intersects(text.grow(min(W, H) * 0.01f))
        val u = min(W, H)
        when (v) {
            ThumbVariant.A -> {
                // curved arrow from the text towards the subject (stops before the face)
                val tipX = if (fs != null) (if (side == "right") fs.l - u * 0.03f else fs.r + u * 0.03f) else W / 2
                val box = if (size.landscape) {
                    val y0 = min(H - pad - u * 0.2f, text.b + u * 0.02f)
                    if (side == "right") TBox(text.l + text.w * 0.35f, y0, tipX, min(H - pad, y0 + u * 0.24f)) else TBox(tipX, y0, text.r - text.w * 0.35f, min(H - pad, y0 + u * 0.24f))
                } else {
                    val y0 = text.b + u * 0.02f; val cx = W * 0.5f
                    TBox(cx + u * 0.12f, y0, cx + u * 0.34f, min((fs?.t ?: H) - u * 0.01f, y0 + u * 0.22f))
                }
                if (box.w > u * 0.08f && box.h > u * 0.06f && ok(box)) stickers.add(ThumbSticker("arrow", box, text))
                emojiSlot(W, H, fs, text, subject, side, size)?.takeIf { ok(it) }?.let { stickers.add(ThumbSticker("emoji", it, text = "🔥")) }
            }
            ThumbVariant.B -> {
                emojiSlot(W, H, fs, text, subject, side, size)?.takeIf { ok(it) }?.let { stickers.add(ThumbSticker("emoji", it, text = "🤯")) }
            }
            ThumbVariant.C -> {
                val card = if (size.landscape) {
                    val cw = min(region.w * 0.92f, W * 0.40f); val ch = cw * 0.52f
                    val cx0 = if (side == "right") region.l + u * 0.01f else region.r - cw - u * 0.01f
                    TBox(cx0, min(H - pad - ch, text.b + u * 0.05f), cx0 + cw, min(H - pad, text.b + u * 0.05f + ch))
                } else {
                    // portrait: him a little left, the code card beside his face on the right
                    val x0 = (fs?.r ?: (W * 0.55f)) + u * 0.035f   // + room for the card's -4° tilt
                    val cw = min(W - pad - x0, W * 0.5f); val ch = cw * 0.56f
                    val y0 = ((fs?.let { it.t + it.h * 0.45f }) ?: (H * 0.55f)).coerceAtMost(H - pad - ch)
                    if (cw < W * 0.3f) TBox(-1f, -1f, -1f, -1f) else TBox(x0, y0, x0 + cw, y0 + ch)
                }
                if (ok(card)) {
                    stickers.add(ThumbSticker("code", card))
                    val ring = TBox(card.l - u * 0.01f, card.t + card.h * 0.45f, card.r + u * 0.01f, card.b + u * 0.03f)   // ring around the last code line (painter)
                    if (ok(ring)) stickers.add(ThumbSticker("circle", ring))
                }
            }
        }
        return ThumbPlan(size, v, subject, face, fs, text, fit, hook, align, stickers, side)
    }

    /** A free corner near the head for one emoji (beside the face, never on it). */
    private fun emojiSlot(W: Float, H: Float, fs: TBox?, text: TBox, subject: TBox, side: String, size: ThumbSize): TBox? {
        val e = min(W, H) * (if (size.landscape) 0.17f else 0.15f)
        val f = fs ?: return null
        val cands = if (size.landscape) {
            if (side == "right") listOf(TBox(f.r + e * 0.1f, f.t, f.r + e * 1.1f, f.t + e), TBox(f.l - e * 1.05f, f.t - e * 0.2f, f.l - e * 0.05f, f.t + e * 0.8f))
            else listOf(TBox(f.l - e * 1.1f, f.t, f.l - e * 0.1f, f.t + e), TBox(f.r + e * 0.05f, f.t - e * 0.2f, f.r + e * 1.05f, f.t + e * 0.8f))
        } else listOf(TBox(f.r + e * 0.05f, f.t + e * 0.1f, f.r + e * 1.05f, f.t + e * 1.1f), TBox(f.l - e * 1.05f, f.t + e * 0.1f, f.l - e * 0.05f, f.t + e * 1.1f))
        return cands.firstOrNull { it.l >= W * 0.02f && it.r <= W * 0.98f && it.t >= H * 0.02f && it.b <= H * 0.98f && !it.intersects(text) }
    }
}

// ---------------------------------------------------------------- CTR checklist
data class CheckItem(val name: String, val ok: Boolean, val tip: String, val weight: Int)
data class Checklist(val items: List<CheckItem>) {
    val score: Int get() = (items.filter { it.ok }.sumOf { it.weight } * 100 / max(1, items.sumOf { it.weight }))
    fun line(): String = "$score/100 · " + items.joinToString(" ") { (if (it.ok) "✓" else "✗") + it.name }
    fun tips(): List<String> = items.filter { !it.ok }.map { it.tip }
}

object CtrCheck {
    /** WCAG relative luminance + contrast ratio. */
    fun lum(c: Int): Double {
        fun ch(v: Int): Double { val s = v / 255.0; return if (s <= 0.03928) s / 12.92 else ((s + 0.055) / 1.055).pow(2.4) }
        return 0.2126 * ch(c shr 16 and 255) + 0.7152 * ch(c shr 8 and 255) + 0.0722 * ch(c and 255)
    }
    fun contrast(a: Int, b: Int): Double { val x = lum(a); val y = lum(b); return (max(x, y) + 0.05) / (min(x, y) + 0.05) }

    /** [bgUnderText] = average colour behind the text block (the painter samples it); [frameSharpN] 0..1 of this video's best. */
    fun check(p: ThumbPlan, bgUnderText: Int, frameSharpN: Float = 1f, faceBright: Float = 0.55f): Checklist {
        val W = p.size.w.toFloat(); val H = p.size.h.toFloat()
        // readable in the feed: YouTube shows ~168 px wide on a phone; the letters must stay >= 9 px tall there
        val previewW = if (p.size.landscape) 168f else 110f
        val capPx = p.fit.size * 0.80f * previewW / W
        val words = p.hook.words.size
        val ratio = max(contrast(ThumbPalette.WHITE, bgUnderText), contrast(ThumbPalette.YELLOW, bgUnderText))
        val faceFrac = p.face?.let { it.intersectArea(TBox(0f, 0f, W, H)) / (W * H) } ?: 0f
        val faceFree = p.faceSafe == null || (!p.textBox.intersects(p.faceSafe) && p.stickers.none { it.box.intersects(p.faceSafe) })
        return Checklist(listOf(
            CheckItem("text", capPx >= 9f, "Text chhota hai — 2-3 word rakho", 25),
            CheckItem("words", words in 1..4, "4 se zyada word mat rakho", 10),
            CheckItem("contrast", ratio >= 4.5, "Text background se mil raha hai — dark/teal patti", 20),
            CheckItem("face", p.face != null && faceFrac >= 0.05f, "Face bada dikhao (close-up frame)", 20),
            CheckItem("face-clear", faceFree, "Kuch face ke upar aa raha hai", 15),
            CheckItem("sharp", frameSharpN >= 0.6f && faceBright in 0.25f..0.9f, "Frame blur/dark hai — dusra frame chuno", 10),
        ))
    }
    private fun TBox.intersectArea(o: TBox): Float = max(0f, min(r, o.r) - max(l, o.l)) * max(0f, min(b, o.b) - max(t, o.t))
}
