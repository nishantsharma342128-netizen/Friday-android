package com.nishant.jarvis

import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

/**
 * v1.28 wake word, two stages (his symptom Oct 29: "bina bole hi jag jata hai, screen off ho jati hai").
 * Root causes in v1.5–v1.27: (1) the face appeared on a PARTIAL recognizer result and a lost final still woke ("name heard, final lost");
 * (2) fuzzy matches (ratio ≥ 0.8, any "jarv…" prefix) and weak words ("service", "travis", "davis") counted like the real name;
 * (3) "hai AI" — Hindi "है" + "AI" — was the neutral wake; (4) no cooldown, no score, no log, no sensitivity.
 * Now: stage 1 = a scored spotter on the FINAL result only; stage 2 = confirm (the command in the same breath, or a short listen for one);
 * cooldown; every trigger logged with its score + reason (Wake test screen). Pure; unit-tested in V128WakeTest.
 */
object WakeGate {
    data class Score(val value: Double, val reasons: List<String>)
    enum class Verdict { ACCEPT, CONFIRM, REJECT, COOLDOWN }
    data class Decision(val verdict: Verdict, val score: Double, val reason: String)
    data class Event(val at: Long, val heard: String, val persona: String, val score: Double, val verdict: Verdict, val reason: String, val level: Float, val media: Boolean, val screenOn: Boolean) {
        fun toJson(): JSONObject = JSONObject().put("at", at).put("heard", heard.take(80)).put("p", persona).put("s", score).put("v", verdict.name).put("r", reason.take(120)).put("l", level.toDouble()).put("m", media).put("so", screenOn)
        companion object {
            fun of(o: JSONObject) = Event(o.optLong("at"), o.optString("heard"), o.optString("p"), o.optDouble("s"), try { Verdict.valueOf(o.optString("v")) } catch (_: Exception) { Verdict.REJECT },
                o.optString("r"), o.optDouble("l").toFloat(), o.optBoolean("m"), o.optBoolean("so"))
        }
    }
    data class Settings(val sensitivity: Int = DEFAULT_SENS, val confirm: Boolean = true, val strictMedia: Boolean = true, val cooldownMs: Long = 3000)

    const val DEFAULT_SENS = 3          // 1 (sabse sakht) … 10 (sabse aasaan); v1.27 behaved like ~9
    const val CONFIRM_WINDOW_MS = 4000L
    /** Stage-1 pass mark: sens 3 → 0.80 (only the clear name passes), sens 10 → 0.45. */
    fun threshold(sens: Int): Double = 0.95 - 0.05 * sens.coerceIn(1, 10)

    private val NAMES = mapOf(Persona.JARVIS to "jarvis", Persona.FRIDAY to "friday", Persona.EDITH to "edith")
    private val EXACT = setOf("jarvis", "jaarvis", "jarvish", "jarwis", "jervis", "jarviss", "friday", "fraiday", "fryday", "edith", "eedith", "idith")

    /** Stage 1. [words] = the cleaned recognizer words, [hit] = WakeWord's match in them. */
    fun score(words: List<String>, hit: WakeWord.Hit, confidence: Float? = null, media: Boolean = false, level: Float = 1f): Score {
        val r = ArrayList<String>()
        val tok = words.getOrNull(hit.index) ?: ""
        val neutral = tok == "ai" || tok == "assistant" || tok == "a"
        var v = when {
            neutral -> { r.add("\"hey AI\" (kamzor)"); 0.5 }
            tok in EXACT -> { r.add("naam saaf: \"$tok\""); 1.0 }
            WakeWord.strongName(tok) != null && (tok.startsWith("jarv") || tok.startsWith("jaarv") || tok.startsWith("jarw")) -> { r.add("naam milta-julta: \"$tok\""); 0.82 }
            WakeWord.strongName(tok) != null -> { val ratio = TextUtil.ratio(tok, NAMES[hit.persona] ?: "jarvis"); r.add(String.format(Locale.ROOT, "fuzzy \"%s\" (%.0f%%)", tok, ratio * 100)); 0.35 + (ratio - 0.8).coerceAtLeast(0.0) * 2.0 }
            else -> { r.add("kamzor shabd: \"$tok\""); 0.42 }
        }
        var lead = 0
        while (lead < words.size && words[lead] in setOf("hey", "hi", "hello", "ok", "okay", "oye", "arre", "arey", "o", "oh", "hay")) lead++
        if (hit.index == lead) { v += 0.05; r.add("shuru mein bola") } else { v -= 0.15; r.add("vaakya ke beech mein") }
        if (words.size - lead > 9) { v -= 0.15; r.add("lambi baat (${words.size} shabd)") }
        if (confidence != null && confidence >= 0f) { if (confidence < 0.5f) { v -= 0.15; r.add(String.format(Locale.ROOT, "recognizer confidence %.2f", confidence)) } else if (confidence > 0.85f) v += 0.03 }
        if (media) { v -= 0.15; r.add("phone pe gaana/video chal raha tha") }
        if (level < 0.12f) { v -= 0.1; r.add("awaaz bahut dheemi/door") }
        return Score(v.coerceIn(0.0, 1.0), r)
    }

    /** Stage 2 + cooldown. [hasCommand] = meaningful words after the name in the same utterance. */
    fun decide(s: Score, set: Settings, hasCommand: Boolean, now: Long, lastAcceptAt: Long, mediaActive: Boolean = false): Decision {
        val thr = threshold(set.sensitivity) + (if (set.strictMedia && mediaActive) 0.1 else 0.0)
        val why = s.reasons.joinToString(", ")
        if (now - lastAcceptAt < set.cooldownMs) return Decision(Verdict.COOLDOWN, s.value, "cooldown (abhi abhi jaga tha)")
        if (s.value < thr) return Decision(Verdict.REJECT, s.value, String.format(Locale.ROOT, "score %.2f < %.2f: %s", s.value, thr, why))
        if (hasCommand) return Decision(Verdict.ACCEPT, s.value, "naam + kaam ek saath: $why")
        if (!set.confirm && s.value >= thr + 0.1) return Decision(Verdict.ACCEPT, s.value, "pakka naam: $why")
        return Decision(Verdict.CONFIRM, s.value, "confirm: kaam sunne ka intezaar ($why)")
    }

    /** Stage 2 result: the confirm listen heard [text]. */
    fun confirmed(text: String?): Boolean {
        val t = text?.lowercase(Locale.ROOT)?.trim().orEmpty()
        if (t.isBlank()) return false
        val w = t.split(Regex("\\s+")).filter { it.length > 1 && it !in setOf("hmm", "hm", "haan", "ha", "ok", "the", "a", "uh", "um", "aa", "ah", "oh") }
        return w.isNotEmpty()
    }

    // ---- log (Wake test screen)
    const val MAX_EVENTS = 40
    fun add(list: List<Event>, e: Event): List<Event> = (list + e).takeLast(MAX_EVENTS)
    fun encode(list: List<Event>): String = JSONArray().apply { list.forEach { put(it.toJson()) } }.toString()
    fun decode(s: String?): List<Event> = try { val a = JSONArray(s ?: "[]"); (0 until a.length()).mapNotNull { a.optJSONObject(it)?.let { o -> Event.of(o) } } } catch (_: Exception) { emptyList() }
    fun line(e: Event, tz: java.util.TimeZone = java.util.TimeZone.getTimeZone("Asia/Kolkata")): String {
        val f = java.text.SimpleDateFormat("HH:mm:ss", Locale.ENGLISH).apply { timeZone = tz }
        if (e.persona == "VOICE") return String.format(Locale.ROOT, "%s  🎙️ %s\n   %s", f.format(java.util.Date(e.at)), e.heard.take(30), e.reason)   // v1.49.2 voice-command trace
        val icon = when (e.verdict) { Verdict.ACCEPT -> "✅ jaga"; Verdict.CONFIRM -> "⏳ confirm"; Verdict.REJECT -> "🚫 nahi jaga"; Verdict.COOLDOWN -> "⏸️ cooldown" }
        return String.format(Locale.ROOT, "%s  %s  score %.2f  · suna: \"%s\"\n   %s%s%s", f.format(java.util.Date(e.at)), icon, e.score, e.heard.take(50), e.reason, if (e.media) " · media on" else "", if (!e.screenOn) " · screen off" else "")
    }
    /** How many rejects in the last hour — the "false triggers stopped" number on the Wake test screen. */
    fun summary(list: List<Event>, now: Long): String {
        val hr = list.filter { now - it.at < 3600_000 && it.persona != "VOICE" }
        return "Pichle 1 ghante: ${hr.count { it.verdict == Verdict.ACCEPT }} baar jaga · ${hr.count { it.verdict == Verdict.REJECT || it.verdict == Verdict.COOLDOWN }} faltu awaaz roki · ${hr.count { it.verdict == Verdict.CONFIRM }} confirm"
    }

    /** Screen policy: a wake never turns a dark screen on unless he asked for it; with the screen off JARVIS answers by voice only. */
    fun showFace(screenOn: Boolean, wakeScreenOn: Boolean) = screenOn || wakeScreenOn
    /** The partial result no longer wakes anything (only the final does) unless he turned on "fast face". */
    fun partialMayWake(fastFace: Boolean, s: Double, sens: Int) = fastFace && s >= threshold(sens) + 0.15

    /** WakeWord.clean is private there; same normalisation for scoring. */
    fun words(raw: String): List<String> { val t = WakeWord.clean(raw); return if (t.isBlank()) emptyList() else t.split(" ") }
}
