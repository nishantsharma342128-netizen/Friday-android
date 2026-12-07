package com.nishant.jarvis

import android.content.Context
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File

/** v1.4: FRIDAY's Gemini call: Hinglish (Roman) transcript with timings + hook, emphasis, beats, title, description, tags. */
object FridayAi {
    const val SYS = """You are Friday, Nishant's YouTube Shorts editor. Nishant makes Hinglish coding-tips Shorts (talking head). You get the raw audio of one video. Reply with ONLY one JSON object, no markdown:
{"segments":[{"s":0.52,"e":1.84,"t":"Aaj main aapko"}],"hook":"","emphasis":[""],"beats":[{"t":3.2,"word":"","emoji":""}],"title":"","description":"","hashtags":["#shorts"]}
Rules:
- segments: transcribe EVERYTHING he says, in order, in Hinglish ROMAN script (Hindi words in Latin letters, e.g. "aaj main aapko batata hoon"; English/tech words in English). NEVER use Devanagari. Each segment is a short phrase of 1-6 words with its start s and end e in seconds from the start of the audio (2 decimals). Times must be accurate to the speech.
- hook: a punchy curiosity hook title for the first 3 seconds, max 6 words, Hinglish Roman, e.g. "YE APP FREE HAI?!" or "Coding ka SECRET trick".
- emphasis: 5-15 key words copied exactly from the segments (tech names, numbers, strong words).
- beats: one every 2-4 seconds of speech; t = time in seconds when that key word is spoken; word = the word; emoji = ONE relevant emoji.
- title: YouTube Shorts title, max 70 characters, Hinglish, 1-2 emojis. description: 2-3 short lines Hinglish + a follow call to action. hashtags: 5-8 tags including #shorts."""

    /** Audio-capable models, best first; each has its own free-tier quota. */
    val MODELS: List<String> get() = listOf("gemini-3.5-flash", "gemini-3.8-flash", "gemini-flash-latest", "gemini-3.5-flash-lite", Prefs.model) + Prefs.FALLBACK_MODELS

    /** Blocking. Throws NetError(-1) without a key, NetError(429) when every model is out of quota. */
    fun plan(wav: ByteArray): AiPlan {
        val key = Prefs.apiKey
        if (key.isBlank()) throw NetError(-1, "no key")
        val b64 = Base64.encodeToString(wav, Base64.NO_WRAP)
        var last: Exception? = null
        var quota = false
        for (model in LinkedHashSet(MODELS)) {
            for (attempt in 0..1) {
                try {
                    val gen = JSONObject().put("temperature", 0.2).put("maxOutputTokens", 8192).put("responseMimeType", "application/json")
                    if (attempt == 0 && model.startsWith("gemini-3")) gen.put("thinkingConfig", JSONObject().put("thinkingLevel", "low"))
                    val body = JSONObject()
                        .put("system_instruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", SYS))))
                        .put("contents", JSONArray().put(JSONObject().put("role", "user").put("parts", JSONArray()
                            .put(JSONObject().put("inline_data", JSONObject().put("mime_type", "audio/wav").put("data", b64)))
                            .put(JSONObject().put("text", "Transcribe and plan the edit. JSON only.")))))
                        .put("generationConfig", gen)
                    val url = "https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent"
                    val resp = Net.postJson(url, body, mapOf("x-goog-api-key" to key), timeoutMs = 180_000)
                    val text = textOf(resp)
                    val p = parsePlan(text)
                    if (p.words.isEmpty()) throw NetError(0, "empty transcript")
                    return p
                } catch (e: NetError) {
                    last = e
                    when {
                        e.code == 401 || e.code == 403 -> throw NetError(401, "bad key")
                        e.code == 429 -> { quota = true; break }
                        e.code == 404 -> break
                        else -> if (attempt == 0) continue else break
                    }
                } catch (e: Exception) { last = e; if (attempt == 1) break }
            }
        }
        if (quota) throw NetError(429, "quota")
        throw last ?: NetError(0, "failed")
    }

    private fun textOf(resp: String): String {
        val o = JSONObject(resp)
        val parts = o.optJSONArray("candidates")?.optJSONObject(0)?.optJSONObject("content")?.optJSONArray("parts") ?: return ""
        val sb = StringBuilder()
        for (i in 0 until parts.length()) { val p = parts.optJSONObject(i); if (p != null && !p.optBoolean("thought")) sb.append(p.optString("text")) }
        return sb.toString()
    }

    /** Tolerant parser (code fences, numbers as strings, "mm:ss" times). Unit-tested. */
    fun parsePlan(raw: String): AiPlan {
        var t = raw.trim().removePrefix("```json").removePrefix("```").removeSuffix("```").trim()
        val a = t.indexOf('{'); val b = t.lastIndexOf('}')
        if (a < 0 || b <= a) return AiPlan()
        t = t.substring(a, b + 1)
        val o = JSONObject(t)
        fun sec(v: Any?): Long? = when (v) {
            is Number -> (v.toDouble() * 1000).toLong()
            is String -> v.trim().let { s ->
                if (s.contains(':')) { val p = s.split(':'); (p.dropLast(1).fold(0.0) { acc, x -> acc * 60 + (x.toDoubleOrNull() ?: 0.0) } * 60 + (p.last().toDoubleOrNull() ?: 0.0)).times(1000).toLong() }
                else s.removeSuffix("s").toDoubleOrNull()?.times(1000)?.toLong()
            }
            else -> null
        }
        val phrases = ArrayList<Triple<String, Long, Long>>()
        val segs = o.optJSONArray("segments") ?: JSONArray()
        for (i in 0 until segs.length()) {
            val s = segs.optJSONObject(i) ?: continue
            val txt = s.optString("t", s.optString("text")).trim()
            val st = sec(s.opt("s") ?: s.opt("start")) ?: continue
            val en = sec(s.opt("e") ?: s.opt("end")) ?: (st + 600)
            if (txt.isNotEmpty() && en >= st) phrases.add(Triple(txt, st, en))
        }
        val emph = LinkedHashSet<String>()
        o.optJSONArray("emphasis")?.let { for (i in 0 until it.length()) it.optString(i).takeIf { s -> s.isNotBlank() }?.let(emph::add) }
        val beats = ArrayList<AiBeat>()
        o.optJSONArray("beats")?.let {
            for (i in 0 until it.length()) {
                val x = it.optJSONObject(i) ?: continue
                val tm = sec(x.opt("t")) ?: continue
                beats.add(AiBeat(tm, x.optString("word"), x.optString("emoji")))
            }
        }
        val tags = ArrayList<String>()
        o.optJSONArray("hashtags")?.let { for (i in 0 until it.length()) it.optString(i).trim().takeIf { s -> s.isNotEmpty() }?.let { s -> tags.add(if (s.startsWith("#")) s else "#$s") } }
        return AiPlan(Transcript.wordsFromPhrases(phrases), o.optString("hook").trim(), emph, beats,
            o.optString("title").trim(), o.optString("description").trim(), tags)
    }

    fun planToJson(p: AiPlan): JSONObject {
        val words = JSONArray(); p.words.forEach { words.put(JSONObject().put("w", it.text).put("s", it.s).put("e", it.e)) }
        val beats = JSONArray(); p.beats.forEach { beats.put(JSONObject().put("t", it.tMs).put("word", it.word).put("emoji", it.emoji)) }
        return JSONObject().put("words", words).put("hook", p.hook).put("emphasis", JSONArray(p.emphasis.toList())).put("beats", beats)
            .put("title", p.title).put("description", p.description).put("hashtags", JSONArray(p.hashtags))
    }

    fun planFromJson(o: JSONObject): AiPlan {
        val w = o.optJSONArray("words") ?: JSONArray()
        val words = (0 until w.length()).mapNotNull { w.optJSONObject(it) }.map { Word(it.optString("w"), it.optLong("s"), it.optLong("e")) }
        val b = o.optJSONArray("beats") ?: JSONArray()
        val beats = (0 until b.length()).mapNotNull { b.optJSONObject(it) }.map { AiBeat(it.optLong("t"), it.optString("word"), it.optString("emoji")) }
        val e = o.optJSONArray("emphasis") ?: JSONArray()
        val h = o.optJSONArray("hashtags") ?: JSONArray()
        return AiPlan(words, o.optString("hook"), (0 until e.length()).map { e.optString(it) }.toSet(), beats, o.optString("title"),
            o.optString("description"), (0 until h.length()).map { h.optString(it) })
    }

    /** 16 kHz mono 16-bit WAV. */
    fun wav(pcm: ShortArray, rate: Int = 16000): ByteArray {
        val data = pcm.size * 2
        val out = ByteArrayOutputStream(44 + data)
        fun i32(v: Int) { out.write(v and 255); out.write(v shr 8 and 255); out.write(v shr 16 and 255); out.write(v shr 24 and 255) }
        fun i16(v: Int) { out.write(v and 255); out.write(v shr 8 and 255) }
        out.write("RIFF".toByteArray()); i32(36 + data); out.write("WAVEfmt ".toByteArray()); i32(16); i16(1); i16(1); i32(rate); i32(rate * 2); i16(2); i16(16)
        out.write("data".toByteArray()); i32(data)
        val buf = ByteArray(data)
        for (i in pcm.indices) { buf[2 * i] = (pcm[i].toInt() and 255).toByte(); buf[2 * i + 1] = (pcm[i].toInt() shr 8 and 255).toByte() }
        out.write(buf)
        return out.toByteArray()
    }
}

/** v1.4: one auto-edit job (source + analysis + AI plan + options + last output), persisted so follow-up edits re-export. */
class AutoEditJob(
    val source: String,
    var durationMs: Long = 0,
    var speech: List<Span> = emptyList(),
    var face: NBox? = null,
    var plan: AiPlan? = null,
    var options: EditOptions = EditOptions(),
    var output: String? = null,       // MediaStore uri of the last export
    var outputFile: String? = null,   // private copy (preview)
    var thumbFile: String? = null,    // the auto/picked thumbnail image
    var aiNote: String = "",          // why captions were skipped, if they were
    var pro: ProOptions = ProOptions(),   // v1.5 PRO engine options
    var planRaw: String? = null,          // v1.5 raw Gemini plan (re-parsed with ProAi.parse)
    var styleNote: String = "",           // v1.5 "Style matched: …"
    var exportNote: String = "",          // v1.7 what the phone could not render (named degradations)
    var captionSource: String = "",       // v1.8 "Gemini" | "phone speech (offline)" | "" (none) — shown in summary + report
    var summary: String = "",             // v1.8 "64s → 47s · 12 pauses · 2 retake · captions ✓ · B-roll 3/4"
    var facing: String? = null,           // v1.10 face-to-camera samples (FacingTrack.encode), null = not scanned yet
) {
    fun toJson(): JSONObject {
        val o = options
        return JSONObject().put("source", source).put("durationMs", durationMs)
            .put("speech", JSONArray().apply { speech.forEach { put(JSONArray().put(it.s).put(it.e)) } })
            .put("face", face?.let { JSONArray().put(it.l.toDouble()).put(it.t.toDouble()).put(it.r.toDouble()).put(it.b.toDouble()) })
            .put("plan", plan?.let { FridayAi.planToJson(it) })
            .put("opt", JSONObject().put("cut", o.cutPauses).put("cap", o.captions).put("grade", o.grade).put("hook", o.hook).put("hookText", o.hookText)
                .put("beats", o.beats).put("music", o.music).put("musicVol", o.musicVolume.toDouble()).put("thumb", o.thumbnail).put("thumbUri", o.thumbUri)
                .put("trimS", o.trimStartMs).put("trimE", o.trimEndMs))
            .put("output", output).put("outputFile", outputFile).put("thumbFile", thumbFile).put("aiNote", aiNote)
            .put("pro", ProOptionsJson.toJson(pro)).put("planRaw", planRaw).put("styleNote", styleNote).put("exportNote", exportNote)
            .put("capSrc", captionSource).put("summary", summary).put("facing", facing)
    }

    fun save(ctx: Context) { try { file(ctx).writeText(toJson().toString()) } catch (_: Exception) {} }

    companion object {
        fun file(ctx: Context) = File(File(ctx.filesDir, "autoedit").apply { mkdirs() }, "last.json")

        fun last(ctx: Context): AutoEditJob? = try { fromJson(JSONObject(file(ctx).readText())) } catch (_: Exception) { null }

        fun fromJson(j: JSONObject): AutoEditJob {
            val sp = j.optJSONArray("speech") ?: JSONArray()
            val f = j.optJSONArray("face")
            val o = j.optJSONObject("opt") ?: JSONObject()
            fun optS(k: String): String? = if (o.isNull(k)) null else o.optString(k).ifBlank { null }
            return AutoEditJob(
                j.optString("source"), j.optLong("durationMs"),
                (0 until sp.length()).mapNotNull { sp.optJSONArray(it) }.map { Span(it.optLong(0), it.optLong(1)) },
                f?.let { NBox(it.optDouble(0).toFloat(), it.optDouble(1).toFloat(), it.optDouble(2).toFloat(), it.optDouble(3).toFloat()) },
                j.optJSONObject("plan")?.let { FridayAi.planFromJson(it) },
                EditOptions(o.optBoolean("cut", true), o.optBoolean("cap", true), o.optString("grade", "cine"), o.optBoolean("hook", true), optS("hookText"),
                    o.optBoolean("beats", true), optS("music"), o.optDouble("musicVol", 0.12).toFloat(), o.optBoolean("thumb", true), optS("thumbUri"),
                    o.optLong("trimS"), o.optLong("trimE")),
                if (j.isNull("output")) null else j.optString("output"), if (j.isNull("outputFile")) null else j.optString("outputFile"),
                if (j.isNull("thumbFile")) null else j.optString("thumbFile"), j.optString("aiNote"),
                j.optJSONObject("pro")?.let { ProOptionsJson.fromJson(it) } ?: ProOptions(),
                if (j.isNull("planRaw")) null else j.optString("planRaw").ifBlank { null }, j.optString("styleNote"), j.optString("exportNote")).also { it.captionSource = j.optString("capSrc"); it.summary = j.optString("summary"); it.facing = if (j.isNull("facing")) null else j.optString("facing").ifBlank { null } }
        }
    }
}
