package com.nishant.jarvis

import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/*
 * v1.5 reference-based editing: the STYLE PROFILE (from Gemini video understanding, or the local analyser),
 * mapping a profile onto ProOptions, saved named presets, and the Gemini plan extras parser.
 */

data class StyleProfile(
    val name: String = "",
    val source: String = "local",          // gemini | local | preset
    val avgShotSec: Float = 2.5f,
    val speed: Float = 1.0f,
    val capStyle: CapStyle = CapStyle.CREATOR,
    val capWords: Int = 3,
    val capCase: String = "upper",
    val capY: Float = 0.70f,
    val capColor: Int = 0xFFFFFFFF.toInt(),
    val accent: Int = ProOptions.YELLOW,
    val capAnim: String = "pop",
    val zoomPerMin: Float = 12f,
    val zoomIntensity: Float = 0.5f,       // 0..1
    val transition: String = "leak",
    val sfxDensity: Float = 1f,            // 0..2
    val sfxTypes: List<String> = emptyList(),
    val musicEnergy: String = "medium",    // none | low | medium | high
    val brollPerMin: Float = 3f,
    val brollMode: String = "full",
    val hookStyle: String = "pop",
    val colorLook: String = "cine",
    val stickers: Boolean = true,
    val cards: Boolean = true,
    val progressBar: Boolean = false,
    val energy: Float = 0.6f,              // 0..1
    val notes: String = "",
) {
    fun toJson(): JSONObject = JSONObject().put("name", name).put("source", source).put("avg_shot_sec", avgShotSec.toDouble()).put("speed", speed.toDouble())
        .put("caption_style", capStyle.id).put("words_per_caption", capWords).put("caption_case", capCase).put("caption_y", capY.toDouble())
        .put("caption_color", hex(capColor)).put("accent_color", hex(accent)).put("caption_animation", capAnim)
        .put("zooms_per_min", zoomPerMin.toDouble()).put("zoom_intensity", zoomIntensity.toDouble()).put("transition", transition)
        .put("sfx_density", sfxDensity.toDouble()).put("sfx_types", JSONArray(sfxTypes)).put("music_energy", musicEnergy)
        .put("broll_per_min", brollPerMin.toDouble()).put("broll_mode", brollMode).put("hook_style", hookStyle).put("color_look", colorLook)
        .put("stickers", stickers).put("keyword_cards", cards).put("progress_bar", progressBar).put("energy", energy.toDouble()).put("notes", notes)

    companion object {
        fun hex(c: Int) = String.format("#%06X", c and 0xFFFFFF)
        fun color(s: String?, def: Int): Int {
            val t = s?.trim()?.lowercase() ?: return def
            NAMED[t]?.let { return it }
            for ((k, v) in NAMED) if (t.contains(k)) return v
            val h = t.removePrefix("#")
            return if (Regex("^[0-9a-f]{6}$").matches(h)) (0xFF000000.toInt() or h.toInt(16)) else def
        }
        private val NAMED = linkedMapOf("yellow" to ProOptions.YELLOW, "orange" to ProOptions.ORANGE, "green" to 0xFF3DFF6E.toInt(),
            "red" to 0xFFFF3B3B.toInt(), "cyan" to 0xFF35E8FF.toInt(), "blue" to 0xFF3D8BFF.toInt(), "pink" to 0xFFFF4FD8.toInt(),
            "purple" to 0xFFA35CFF.toInt(), "white" to 0xFFFFFFFF.toInt(), "black" to 0xFF000000.toInt())

        /** Tolerant parse (Gemini JSON, saved presets). Numbers may arrive as strings. */
        fun fromJson(raw: String, source: String = "gemini"): StyleProfile {
            var t = raw.trim().removePrefix("```json").removePrefix("```").removeSuffix("```").trim()
            val a = t.indexOf('{'); val b = t.lastIndexOf('}')
            if (a < 0 || b <= a) return StyleProfile(source = source)
            t = t.substring(a, b + 1)
            val o = JSONObject(t)
            fun f(k: String, d: Float): Float = o.opt(k)?.let { v -> when (v) { is Number -> v.toFloat(); is String -> v.filter { it.isDigit() || it == '.' }.toFloatOrNull(); else -> null } } ?: d
            fun s(k: String, d: String) = o.optString(k, d).ifBlank { d }
            fun bool(k: String, d: Boolean) = o.opt(k)?.let { v -> when (v) { is Boolean -> v; is String -> v.lowercase() in setOf("true", "yes", "1"); is Number -> v.toInt() != 0; else -> null } } ?: d
            val types = ArrayList<String>()
            o.optJSONArray("sfx_types")?.let { for (i in 0 until it.length()) it.optString(i).lowercase().trim().takeIf { x -> x.isNotEmpty() }?.let(types::add) }
            var capY = f("caption_y", 0.70f)
            if (capY > 1.5f) capY /= 100f
            return StyleProfile(
                name = s("name", ""), source = s("source", source),
                avgShotSec = f("avg_shot_sec", 2.5f).coerceIn(0.3f, 20f), speed = f("speed", 1.0f).coerceIn(0.8f, 1.5f),
                capStyle = CapStyle.of(s("caption_style", "creator")), capWords = f("words_per_caption", 3f).roundToInt().coerceIn(1, 6),
                capCase = s("caption_case", "upper").lowercase().let { if (it.startsWith("low")) "lower" else if (it.startsWith("sen") || it.startsWith("mix") || it.startsWith("norm")) "sentence" else "upper" },
                capY = capY.coerceIn(0f, 1f), capColor = color(o.optString("caption_color"), 0xFFFFFFFF.toInt()),
                accent = color(o.optString("accent_color"), ProOptions.YELLOW), capAnim = s("caption_animation", "pop").lowercase(),
                zoomPerMin = f("zooms_per_min", 12f).coerceIn(0f, 80f), zoomIntensity = f("zoom_intensity", 0.5f).let { if (it > 1.5f) it / 10f else it }.coerceIn(0f, 1f),
                transition = s("transition", "leak").lowercase(), sfxDensity = f("sfx_density", 1f).let { if (it > 2.5f) it / 5f else it }.coerceIn(0f, 2f),
                sfxTypes = types, musicEnergy = s("music_energy", "medium").lowercase(), brollPerMin = f("broll_per_min", 3f).coerceIn(0f, 30f),
                brollMode = if (s("broll_mode", "full").lowercase().contains("pip") || s("broll_mode", "full").lowercase().contains("picture")) "pip" else "full",
                hookStyle = s("hook_style", "pop").lowercase(), colorLook = Grades.of(s("color_look", "cine")),
                stickers = bool("stickers", true), cards = bool("keyword_cards", true), progressBar = bool("progress_bar", false),
                energy = f("energy", 0.6f).let { if (it > 1.5f) it / 10f else it }.coerceIn(0f, 1f), notes = s("notes", ""))
        }
    }
}

object StyleMapper {
    /** Maps a reference profile onto the engine's knobs. Placement safety still wins (never top, never over the face). */
    fun apply(p: StyleProfile, base: ProOptions = ProOptions()): ProOptions {
        val fast = p.avgShotSec < 1.8f
        val music = when (p.musicEnergy) { "none" -> null; "low" -> "loop_hiphop"; "high" -> "loop_upbeat"; else -> if (p.energy > 0.6f) "loop_upbeat" else "loop_lofi" }
        val zoom = when { p.zoomPerMin < 2f -> 0.3f; else -> (0.6f + p.zoomIntensity * 1.0f + (p.zoomPerMin / 30f).coerceAtMost(0.4f)).coerceIn(0.3f, 2f) }
        val trans = when { p.transition.contains("glitch") -> "glitch"; p.transition.contains("leak") || p.transition.contains("light") -> "leak";
            p.transition.contains("cut") || p.transition.contains("none") -> "none"; else -> "flash" }
        return base.copy(
            speed = (if (p.speed > 1.01f) p.speed else if (fast && p.energy > 0.65f) 1.15f else if (p.energy < 0.35f) 1.0f else base.speed).coerceIn(1.0f, 1.3f),
            padMs = if (fast) 100 else 130, minSilenceMs = if (fast) 240 else 300,
            capStyle = p.capStyle, capWords = p.capWords, capCase = p.capCase, capY = p.capY.coerceIn(0.62f, 0.82f), accent = p.accent,
            hookStyle = if (p.hookStyle.contains("slide")) "slide" else if (p.hookStyle.contains("type")) "type" else "pop",
            progressBar = p.progressBar, zoom = zoom, shake = p.energy > 0.45f,
            sfx = p.sfxDensity > 0.05f, sfxDensity = p.sfxDensity, music = music, musicLevel = if (p.musicEnergy == "high") 1.25f else 1f,
            stickers = p.stickers, cards = p.cards, transition = trans,
            broll = p.brollPerMin >= 0.5f, brollMode = p.brollMode, brollMax = (p.brollPerMin * 0.75f).roundToInt().coerceIn(if (p.brollPerMin >= 0.5f) 1 else 0, 5),
            grade = p.colorLook, styleName = p.name.ifBlank { null }).let { if (p.source != "preset") V163Edit.refLookSoft(it) else it }   // v1.63: a reel he taught ("is video jaisa"): 73 % captions, teal outline, B-roll (its own style + colour kept)
    }

    /** "Style matched: …" in short Hinglish-friendly English. */
    fun summary(p: StyleProfile, o: ProOptions): String {
        val parts = ArrayList<String>()
        parts.add(if (p.avgShotSec < 1.5f) "fast cuts (~${"%.1f".format(p.avgShotSec)} s/shot)" else if (p.avgShotSec < 3f) "medium cuts (~${"%.1f".format(p.avgShotSec)} s/shot)" else "slow cuts")
        if (o.speed > 1.01f) parts.add("${"%.2f".format(o.speed).trimEnd('0').trimEnd('.')}x speed")
        parts.add("${o.capStyle.label} captions, ${o.capWords} word${if (o.capWords > 1) "s" else ""}, ${o.capCase}, ${colorName(o.accent)} highlight")
        parts.add(if (o.zoom >= 1.3f) "strong zooms" else if (o.zoom >= 0.7f) "zoom punches" else "few zooms")
        parts.add(if (!o.sfx) "no SFX" else if (o.sfxDensity >= 1.3f) "lots of SFX" else if (o.sfxDensity >= 0.7f) "SFX on beats" else "light SFX")
        parts.add(if (o.music == null) "no music" else if (o.music == "loop_upbeat") "upbeat music" else "chill music")
        if (o.broll) parts.add("B-roll ${if (o.brollMode == "pip") "picture-in-picture" else "cutaways"}")
        if (o.transition != "none") parts.add("${o.transition} transitions")
        parts.add(Grades.ALL[o.grade] ?: o.grade)
        val src = if (p.source == "gemini") "Gemini" else if (p.source == "preset") "preset" else "local analysis"
        return "Style matched ($src): " + parts.joinToString(", ")
    }

    fun colorName(c: Int): String = when (c and 0xFFFFFF) {
        0xFDE500 -> "yellow"; 0xFA963D -> "orange"; 0x3DFF6E -> "green"; 0xFF3B3B -> "red"; 0x35E8FF -> "cyan"; 0xFFFFFF -> "white"
        else -> StyleProfile.hex(c)
    }
}

/** Named style presets ("isko MrBeast style naam se save karo"). Storage is a JSON object string (Prefs on device). */
object StylePresets {
    fun put(store: String, name: String, p: StyleProfile): String {
        val o = try { JSONObject(store.ifBlank { "{}" }) } catch (_: Exception) { JSONObject() }
        o.put(key(name), p.copy(name = name.trim(), source = "preset").toJson().put("source_was", p.source))
        return o.toString()
    }
    fun get(store: String, name: String): StyleProfile? {
        val o = try { JSONObject(store.ifBlank { "{}" }) } catch (_: Exception) { return null }
        val k = key(name)
        val hit = o.optJSONObject(k) ?: o.keys().asSequence().firstOrNull { it.contains(k) || k.contains(it) }?.let { o.optJSONObject(it) } ?: return null
        return StyleProfile.fromJson(hit.toString(), "preset").let { if (hit.optString("source_was") in setOf("local", "gemini")) it.copy(source = "ref") else it }   // v1.63: a saved reference keeps the reference look
    }
    fun names(store: String): List<String> = try { val o = JSONObject(store.ifBlank { "{}" }); o.keys().asSequence().map { o.optJSONObject(it)?.optString("name") ?: it }.toList() } catch (_: Exception) { emptyList() }
    fun key(n: String) = n.lowercase().replace(Regex("\\b(style|wala|wali|waala)\\b"), "").replace(Regex("[^a-z0-9]"), "")
}

/** Gemini prompts for v1.5 (plan extras + reference style), and the extras parser. */
object ProAi {
    const val PLAN_SYS = """You are Friday, Nishant's professional YouTube Shorts editor. Nishant makes Hinglish coding-tips Shorts (talking head). You get the raw audio of one video. Reply with ONLY one JSON object, no markdown:
{"segments":[{"s":0.52,"e":1.84,"t":"Aaj main aapko"}],"hook":"","emphasis":[""],"beats":[{"t":3.2,"word":"","emoji":""}],"icons":[{"t":3.2,"icon":"code"}],"cards":[{"t":9.1,"text":"STEP 1","sub":""}],"broll":[{"t":12.4,"dur":2.0,"query":""}],"fillers":[{"s":4.1,"e":4.5}],"title":"","description":"","hashtags":["#shorts"]}
Rules:
- segments: transcribe EVERYTHING he says, in order, in Hinglish ROMAN script (Hindi words in Latin letters, e.g. "aaj main aapko batata hoon"; English/tech words in English). NEVER use Devanagari. Each segment is a short phrase of 1-6 words with its start s and end e as plain JSON NUMBERS in SECONDS from the start of the audio (2 decimals, e.g. 63.40): never "mm:ss" strings, never milliseconds or frames. Every time must be between 0 and the audio duration given in the user message; the last segment ends where his last word ends. Times must be accurate to the speech. Include filler sounds (umm, aa, matlab used as filler) as their own segments.
- hook: a punchy curiosity hook title for the first 3 seconds, max 5 words, Hinglish Roman, e.g. "4 SAAL BARBAAD?!" or "Coding ka SECRET trick".
- emphasis: 6-15 key words copied exactly from the segments (tech names, numbers, strong words).
- beats: one every 2-4 seconds of speech; t = time in seconds (number, same clock as segments) when that key word is spoken; word = the word; emoji = ONE relevant emoji.
- icons: 3-8 moments where a tech/topic icon should pop; icon is one of: code, ai, python, app, web, phone, laptop, money, time, calendar, target, brain, rocket, idea, check, cross, warning, fire, chart, book, youtube, bell, lock, bug, star.
- cards: 0-4 keyword cards for structure (e.g. "STEP 1", "MISTAKE", "SOLUTION", "TIP 2"), at the moment that section starts; sub = 1-4 word subtitle.
- broll: 2-4 stock-footage cutaways, each 1.5-2.5 s, at moments where a visual helps (never in the first 3 seconds); query = 2-4 simple ENGLISH stock-video search words (e.g. "hourglass time", "programmer laptop night", "stressed student").
- fillers: start/end of filler sounds and false starts to cut (empty if none).
- title: YouTube Shorts title, max 70 characters, Hinglish, 1-2 emojis. description: 2-3 short lines Hinglish + a follow call to action. hashtags: 5-8 tags including #shorts."""

    const val STYLE_SYS = """You are a senior short-form video editor. Watch the reference video and describe its EDITING STYLE (not its topic) so another editor can copy it. Reply with ONLY one JSON object, no markdown, with exactly these keys:
{"avg_shot_sec":1.6,"speed":1.1,"caption_style":"hormozi|mrbeast|minimal|neon|creator","words_per_caption":2,"caption_case":"upper|lower|sentence","caption_y":0.7,"caption_color":"#FFFFFF","accent_color":"#FDE500","caption_animation":"pop|karaoke|fade|typewriter|none","zooms_per_min":20,"zoom_intensity":0.6,"transition":"cut|flash|leak|glitch|whip","sfx_density":1.2,"sfx_types":["whoosh","pop"],"music_energy":"none|low|medium|high","broll_per_min":4,"broll_mode":"full|pip","hook_style":"pop|slide|type","color_look":"cine|clean|moody|warm|none","stickers":true,"keyword_cards":false,"progress_bar":false,"energy":0.8,"notes":"one line"}
Definitions: avg_shot_sec = average seconds between visible cuts or reframes. speed = playback speed feel (1.0 natural, 1.2 sped up). caption_style: hormozi = bold uppercase words with the spoken word highlighted; mrbeast = huge 1-2 word comic-style pop captions with thick outline; minimal = small clean sentence captions; neon = glowing captions; creator = small lead words plus a big highlighted keyword line. caption_y = vertical centre of captions as a fraction of the height (0 top, 1 bottom). zooms_per_min = punch-ins/zoom moves per minute; zoom_intensity 0..1. sfx_density 0 (none) .. 2 (sound on almost every beat). broll_per_min = cutaways to other footage per minute. color_look: cine = contrasty cinematic, clean = bright neutral, moody = teal-orange dark, warm = warm natural. energy 0..1."""

    fun parseExtras(raw: String, base: AiPlan): ProPlan {
        var t = raw.trim().removePrefix("```json").removePrefix("```").removeSuffix("```").trim()
        val a = t.indexOf('{'); val b = t.lastIndexOf('}')
        if (a < 0 || b <= a) return ProPlan(base)
        t = t.substring(a, b + 1)
        val o = try { JSONObject(t) } catch (_: Exception) { return ProPlan(base) }
        fun ms(v: Any?): Long? = when (v) { is Number -> (v.toDouble() * 1000).toLong(); is String -> v.trim().removeSuffix("s").toDoubleOrNull()?.times(1000)?.toLong(); else -> null }
        val icons = ArrayList<AiIcon>(); val cards = ArrayList<AiCard>(); val broll = ArrayList<AiBroll>(); val fillers = ArrayList<Span>()
        o.optJSONArray("icons")?.let { for (i in 0 until it.length()) { val x = it.optJSONObject(i) ?: continue; val tm = ms(x.opt("t")) ?: continue; icons.add(AiIcon(tm, x.optString("icon"))) } }
        o.optJSONArray("cards")?.let { for (i in 0 until it.length()) { val x = it.optJSONObject(i) ?: continue; val tm = ms(x.opt("t")) ?: continue; val tx = x.optString("text").trim(); if (tx.isNotEmpty()) cards.add(AiCard(tm, tx, x.optString("sub").trim())) } }
        o.optJSONArray("broll")?.let { for (i in 0 until it.length()) { val x = it.optJSONObject(i) ?: continue; val tm = ms(x.opt("t")) ?: continue; broll.add(AiBroll(tm, ms(x.opt("dur")) ?: 2000, x.optString("query").trim())) } }
        o.optJSONArray("fillers")?.let { for (i in 0 until it.length()) { val x = it.optJSONObject(i) ?: continue; val s = ms(x.opt("s")) ?: continue; val e = ms(x.opt("e")) ?: continue; if (e > s && e - s < 2500) fillers.add(Span(s, e)) } }
        return ProPlan(base, icons, cards, broll, fillers)
    }

    fun parse(raw: String): ProPlan = parseExtras(raw, FridayAi.parsePlan(raw))
}

/**
 * Local (offline) reference analysis: scene cuts / reframes from small frames, caption band + colour from text-like
 * edges, colour look, music presence and transient density from the audio. Approximate by design (labelled so).
 */
object StyleAnalyzer {
    class Frame(val w: Int, val h: Int, val argb: IntArray)

    data class Stats(val cuts: Int, val reframes: Int, val away: Int, val capBand: Float, val capChange: Float, val accent: Int, val luma: Float,
                     val contrast: Float, val sat: Float, val warmth: Float, val shadowTint: Float, val musicPresence: Float, val transientsPerMin: Float,
                     val textFrac: Float, val hookText: Boolean)

    private fun hist(f: Frame): FloatArray {
        val h = FloatArray(64)
        for (c in f.argb) { val r = (c shr 16 and 255) shr 6; val g = (c shr 8 and 255) shr 6; val b = (c and 255) shr 6; h[r * 16 + g * 4 + b] += 1f }
        val n = f.argb.size.toFloat(); for (i in h.indices) h[i] /= n
        return h
    }
    private fun l1(a: FloatArray, b: FloatArray): Float { var s = 0f; for (i in a.indices) s += abs(a[i] - b[i]); return s }
    private fun luma(c: Int) = 0.299f * (c shr 16 and 255) + 0.587f * (c shr 8 and 255) + 0.114f * (c and 255)

    /** [frames] sampled at [fps]; [pcm] 16 kHz mono (may be empty). */
    fun analyze(frames: List<Frame>, fps: Float, pcm: ShortArray, durMs: Long): Pair<StyleProfile, Stats> {
        val n = frames.size
        val hs = frames.map { hist(it) }
        // pixel difference on a coarse luma grid
        val diffs = FloatArray(max(0, n - 1))
        val hdiffs = FloatArray(max(0, n - 1))
        for (i in 1 until n) {
            val a = frames[i - 1]; val b = frames[i]
            var s = 0f; var k = 0
            var y = 0
            while (y < a.h) { var x = 0; while (x < a.w) { s += abs(luma(a.argb[y * a.w + x]) - luma(b.argb[y * b.w + x])); k++; x += 2 }; y += 2 }
            diffs[i - 1] = s / max(1, k); hdiffs[i - 1] = l1(hs[i - 1], hs[i])
        }
        val med = if (diffs.isEmpty()) 0f else diffs.sorted()[diffs.size / 2]
        // "away" frames = not the dominant scene (B-roll / cards)
        val mean = FloatArray(64); hs.forEach { h -> for (i in 0 until 64) mean[i] += h[i] / max(1, n) }
        val isAway = BooleanArray(n) { l1(hs[it], mean) > 0.9f }
        var away = 0
        for (i in 0 until n) if (isAway[i] && (i == 0 || !isAway[i - 1])) away++
        // big frame changes: next to an away frame = a cut to other footage; inside the main scene = a jump cut / reframe / punch-in
        var cuts = 0; var reframes = 0
        for (i in diffs.indices) {
            val big = diffs[i] > max(14f, med * 3.2f)
            if (!big) continue
            if (i > 0 && diffs[i - 1] > max(14f, med * 3.2f)) continue      // one event, not two
            if (isAway[i] || isAway[i + 1]) cuts++ else reframes++
        }
        // text-like bands: rows with many strong horizontal edges and bright pixels
        val bands = 20
        val bandScore = FloatArray(bands)
        val bandChange = FloatArray(bands)
        var yellow = 0; var green = 0; var orange = 0; var white = 0; var cyan = 0
        var prevSig: FloatArray? = null
        var textFrames = 0; var hookTextFrames = 0; var earlyFrames = 0
        for ((fi, f) in frames.withIndex()) {
            val sig = FloatArray(bands)
            for (y in 1 until f.h - 1) {
                val band = y * bands / f.h
                var e = 0
                for (x in 1 until f.w - 1) {
                    val c = f.argb[y * f.w + x]
                    val l = luma(c); val l2 = luma(f.argb[y * f.w + x + 1]); val l3 = luma(f.argb[(y + 1) * f.w + x])
                    if (abs(l - l2) > 70 || abs(l - l3) > 70) {
                        e++
                        if (l > 170) {
                            val r = c shr 16 and 255; val g = c shr 8 and 255; val b = c and 255
                            when { r > 200 && g > 190 && b < 110 -> yellow++; r > 210 && g in 100..190 && b < 100 -> orange++; g > 200 && r < 150 && b < 150 -> green++
                                b > 200 && g > 200 && r < 140 -> cyan++; r > 215 && g > 215 && b > 215 -> white++ }
                        }
                    }
                }
                sig[band] += e / f.w.toFloat()
            }
            var anyText = false
            for (b in 0 until bands) { val v = sig[b] / (f.h / bands.toFloat()); bandScore[b] += v; if (v > 0.12f) anyText = true }
            if (anyText) textFrames++
            if (fi / fps < 3f) { earlyFrames++; if ((bands / 3 until bands * 3 / 4).any { sig[it] / (f.h / bands.toFloat()) > 0.16f }) hookTextFrames++ }
            prevSig?.let { p -> for (b in 0 until bands) bandChange[b] += abs(sig[b] - p[b]) }
            prevSig = sig
        }
        // caption band: strongest text band in the lower 3/4 (subtract the static average edge level)
        val avg = bandScore.average().toFloat()
        var best = (bands * 0.7f).toInt(); var bv = -1f
        for (b in bands / 5 until bands - 1) { val v = bandScore[b] - avg + bandChange[b] * 0.5f; if (v > bv) { bv = v; best = b } }
        val capBand = (best + 0.5f) / bands
        // horizontal extent of the caption text (median over frames that show text there) -> words per caption
        val widths = ArrayList<Float>()
        for (f in frames) {
            val y0 = ((best - 0.5f) * f.h / bands).toInt().coerceIn(1, f.h - 2); val y1 = ((best + 1.5f) * f.h / bands).toInt().coerceIn(y0 + 1, f.h - 1)
            var lx = f.w; var rx = -1; var hits = 0
            for (y in y0 until y1) for (x in 1 until f.w - 1) {
                val l = luma(f.argb[y * f.w + x]); val l2 = luma(f.argb[y * f.w + x + 1])
                if (abs(l - l2) > 70 && max(l, l2) > 170) { hits++; if (x < lx) lx = x; if (x > rx) rx = x }
            }
            if (hits >= 6 && rx > lx) widths.add((rx - lx).toFloat() / f.w)
        }
        val capWidth = if (widths.isEmpty()) 0f else widths.sorted()[widths.size / 2]
        val capChange = bandChange[best] / max(1, n) / max(0.01f, bandScore[best] / max(1, n))   // relative change per frame
        val accent = listOf(yellow to ProOptions.YELLOW, orange to ProOptions.ORANGE, green to 0xFF3DFF6E.toInt(), cyan to 0xFF35E8FF.toInt())
            .maxByOrNull { it.first }?.let { if (it.first > white * 0.08f && it.first > 30) it.second else ProOptions.YELLOW } ?: ProOptions.YELLOW
        // colour look
        var ls = 0.0; var ls2 = 0.0; var sat = 0.0; var warm = 0.0; var sh = 0.0; var shn = 0; var cnt = 0
        for (f in frames) { var i = 0; while (i < f.argb.size) { val c = f.argb[i]; val r = c shr 16 and 255; val g = c shr 8 and 255; val b = c and 255
            val l = luma(c); ls += l; ls2 += l * l; val mx = maxOf(r, g, b); val mn = minOf(r, g, b); sat += if (mx == 0) 0.0 else (mx - mn) / mx.toDouble()
            warm += (r - b); if (l < 70) { sh += (b - r); shn++ }; cnt++; i += 3 } }
        val lm = (ls / max(1, cnt)).toFloat(); val contrast = sqrt(max(0.0, ls2 / max(1, cnt) - (ls / max(1, cnt)) * (ls / max(1, cnt)))).toFloat()
        val satM = (sat / max(1, cnt)).toFloat(); val warmth = (warm / max(1, cnt)).toFloat(); val shadowTint = if (shn > 0) (sh / shn).toFloat() else 0f
        // audio: music presence (no true silence between words) + transient density (SFX-ish)
        var music = 0f; var trans = 0f
        if (pcm.size > 16000) {
            val db = Silence.frameDb(pcm, 16000)
            val p10 = Silence.percentile(db, 0.10f); val p90 = Silence.percentile(db, 0.90f)
            music = ((p10 - (p90 - 38f)) / 18f).coerceIn(0f, 1f)
            var t = 0
            for (i in 3 until db.size) if (db[i] - db[i - 3] > 16f && db[i] > p90 - 8f) { t++ }
            trans = t / (durMs / 60000f)
        }
        val mins = max(0.1f, durMs / 60000f)
        val st = Stats(cuts, reframes, away, capBand, capChange, accent, lm, contrast, satM, warmth, shadowTint, music, trans, textFrames / max(1f, n.toFloat()), hookTextFrames > earlyFrames / 3)
        val shotCount = cuts + reframes + 1
        val avgShot = (durMs / 1000f) / shotCount
        val changesPerSec = capChange * fps
        val words = when { st.textFrac < 0.2f || capWidth == 0f -> 3; capWidth < 0.30f -> 1; capWidth < 0.48f -> 2; capWidth < 0.70f -> 3; else -> 4 }
        val look = when {
            shadowTint > 6f && warmth > 4f && lm < 115f -> "moody"
            lm > 135f && contrast < 60f -> "clean"
            warmth > 18f -> "warm"
            else -> "cine"
        }
        val sfxD = (trans / 40f).coerceIn(0.3f, 1.6f)
        val energy = ((3f / max(0.6f, avgShot)) * 0.45f + sfxD * 0.25f + music * 0.2f).coerceIn(0.1f, 1f)
        val capStyle = when { st.textFrac < 0.2f -> CapStyle.MINIMAL; words <= 1 -> CapStyle.MRBEAST; words == 2 -> CapStyle.HORMOZI; else -> CapStyle.CREATOR }
        val p = StyleProfile(
            source = "local", avgShotSec = avgShot, speed = if (avgShot < 1.4f) 1.15f else if (avgShot < 2.5f) 1.1f else 1.0f,
            capStyle = capStyle, capWords = words, capCase = "upper", capY = capBand, accent = accent, capAnim = "pop",
            zoomPerMin = reframes / mins, zoomIntensity = (reframes / mins / 30f).coerceIn(0.2f, 1f), transition = if (away > 0) "flash" else "none",
            sfxDensity = sfxD, musicEnergy = if (music < 0.25f) "none" else if (energy > 0.6f) "high" else "medium",
            brollPerMin = away / mins, brollMode = "full", hookStyle = if (st.hookText) "pop" else "slide", colorLook = look,
            stickers = away > 0 || st.textFrac > 0.3f, cards = away > 1, progressBar = false, energy = energy,
            notes = "local: caption width ${"%.2f".format(capWidth)}, ${cuts} cuts + ${reframes} reframes in ${"%.1f".format(durMs / 1000f)} s, text in ${(st.textFrac * 100).roundToInt()}% of frames at y≈${"%.2f".format(capBand)}")
        return p to st
    }
}

object ProOptionsJson {
    fun toJson(o: ProOptions): JSONObject = JSONObject().put("cut", o.cutPauses).put("pad", o.padMs).put("minSil", o.minSilenceMs).put("retakes", o.removeRetakes)
        .put("fillers", o.removeFillers).put("speed", o.speed.toDouble()).put("cap", o.captions).put("capStyle", o.capStyle.id).put("capWords", o.capWords)
        .put("capCase", o.capCase).put("capY", o.capY.toDouble()).put("accent", o.accent).put("accent2", o.accent2).put("hook", o.hook).put("hookText", o.hookText)
        .put("hookStyle", o.hookStyle).put("progress", o.progressBar).put("zoom", o.zoom.toDouble()).put("shake", o.shake).put("sfx", o.sfx)
        .put("sfxDensity", o.sfxDensity.toDouble()).put("music", o.music ?: "none").put("musicLevel", o.musicLevel.toDouble()).put("stickers", o.stickers)
        .put("cards", o.cards).put("transition", o.transition).put("broll", o.broll).put("brollMode", o.brollMode).put("brollMax", o.brollMax)
        .put("grade", o.grade).put("autoBalance", o.autoBalance).put("smooth", o.smoothSkin).put("thumb", o.thumbnail).put("thumbUri", o.thumbUri)
        .put("trimS", o.trimStartMs).put("trimE", o.trimEndMs).put("styleName", o.styleName)
        .put("fKeep", spans(o.forceKeep)).put("fCut", spans(o.forceCut)).put("deep", o.deepCut).put("scenes", o.scenes ?: "none").put("studio", o.studio ?: "")
        .put("cutStr", o.cutStrength).put("stock", o.stockOptIn).put("autoBroll", o.autoBroll).put("roman", o.romanCaps).put("up1080", o.upscale1080).put("capFix", CaptionFix.toJson(o.capFix))
        .put("myClips", org.json.JSONArray(o.myClips)).put("presenter", o.presenter).put("enh", o.enhance ?: "").put("viral", o.viral ?: "")
        .put("smart", o.smartEdit).put("dplan", o.directorPlan ?: "").put("vtype", o.videoType ?: "").put("vroi", o.videoRoi ?: "").put("vwhy", o.videoWhy ?: "")
        .put("spro", o.smartPro).put("splan", o.smartPlan ?: "").put("tl", o.timeline ?: "")

    private fun spans(l: List<Span>) = org.json.JSONArray().apply { l.forEach { put(org.json.JSONArray().put(it.s).put(it.e)) } }
    private fun spansOf(a: org.json.JSONArray?): List<Span> { if (a == null) return emptyList(); val out = ArrayList<Span>(); for (i in 0 until a.length()) { val x = a.optJSONArray(i) ?: continue; out.add(Span(x.optLong(0), x.optLong(1))) }; return out }

    fun fromJson(j: JSONObject): ProOptions {
        val d = ProOptions()
        fun s(k: String): String? = if (j.isNull(k) || !j.has(k)) null else j.optString(k).ifBlank { null }
        fun f(k: String, v: Float) = if (j.has(k)) j.optDouble(k, v.toDouble()).toFloat() else v
        return ProOptions(j.optBoolean("cut", d.cutPauses), j.optInt("pad", d.padMs).let { if (it < 90) d.padMs else it }, j.optInt("minSil", d.minSilenceMs).let { if (it < 220 || (it == 250 && j.optInt("pad", 0) == 75)) d.minSilenceMs else it }, j.optBoolean("retakes", true),
            j.optBoolean("fillers", true), f("speed", d.speed), j.optBoolean("cap", true), CapStyle.of(s("capStyle")), j.optInt("capWords", d.capWords),
            s("capCase") ?: d.capCase, f("capY", d.capY).let { if (it in 0.66f..0.715f) d.capY else it }, j.optInt("accent", d.accent), j.optInt("accent2", d.accent2), j.optBoolean("hook", true), s("hookText"),
            s("hookStyle") ?: d.hookStyle, j.optBoolean("progress", false), f("zoom", d.zoom), j.optBoolean("shake", true), j.optBoolean("sfx", true),
            f("sfxDensity", d.sfxDensity), if (j.has("music")) s("music")?.takeIf { it != "none" } else d.music, f("musicLevel", 1f), j.optBoolean("stickers", true), j.optBoolean("cards", true),
            s("transition") ?: d.transition, j.optBoolean("broll", true), s("brollMode") ?: "full", j.optInt("brollMax", d.brollMax), Grades.of(s("grade")),
            j.optBoolean("autoBalance", true), j.optBoolean("smooth", false), j.optBoolean("thumb", true), s("thumbUri"), j.optLong("trimS"), j.optLong("trimE"), s("styleName"),
            spansOf(j.optJSONArray("fKeep")), spansOf(j.optJSONArray("fCut")), j.optBoolean("deep", false),
            scenes = s("scenes")?.takeIf { it != "none" }, studio = s("studio"),
            cutStrength = CutStrength.of(s("cutStr")).id, stockOptIn = j.optBoolean("stock", false), autoBroll = j.optBoolean("autoBroll", true), romanCaps = j.optBoolean("roman", true),
            upscale1080 = j.optBoolean("up1080", false), capFix = CaptionFix.fromJson(j.optJSONObject("capFix")),
            presenter = s("presenter"), enhance = s("enh"), viral = s("viral"),
            smartEdit = j.optBoolean("smart", true), directorPlan = s("dplan"), videoType = s("vtype"), videoRoi = s("vroi"), videoWhy = s("vwhy"),
            smartPro = j.optBoolean("spro", false), smartPlan = s("splan"), timeline = s("tl"),
            myClips = j.optJSONArray("myClips")?.let { a -> (0 until a.length()).mapNotNull { a.optString(it).ifBlank { null } } } ?: emptyList())
    }
}
