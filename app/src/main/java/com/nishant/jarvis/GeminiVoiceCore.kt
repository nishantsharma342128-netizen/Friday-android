package com.nishant.jarvis

import java.net.URLEncoder
import java.security.MessageDigest
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.Base64
import java.util.concurrent.atomic.AtomicInteger

/**
 * v1.57 "Gemini awaaz" (his Nov 1 5:13 PM: "gemini integrate kar de aur uski limit khatam ho jaye to abhi default jo voice
 * chal rahi hai phir wo chalne lage"). Pure, JVM-testable half of [GeminiVoice]:
 *  - persona → Gemini Live prebuilt voice + style (JARVIS Charon, EDITH Sulafat, FRIDAY Aoede — the three he picked)
 *  - the exact Live API JSON (setup, client turn) and the server-message parser (24 kHz 16-bit mono PCM chunks)
 *  - failure classes → how long to skip Gemini (daily quota: until the next midnight America/Los_Angeles)
 *  - [Arbiter]: exactly one voice per line (Live audio OR the old default voice, never both, never none)
 *  - cache key + least-recently-used eviction (30 MB cap)
 * No key is ever put in a log line or an error message here ([redact]).
 */
object GeminiVoiceCore {
    const val ENDPOINT = "wss://generativelanguage.googleapis.com/ws/google.ai.generativelanguage.v1beta.GenerativeService.BidiGenerateContent"
    /** Measured working on a free key Nov 1 2026: 3.8-live first audio ~0.85 s; 3.1-flash-live-preview ~0.9 s. */
    val MODELS = listOf("gemini-3.8-live", "gemini-3.1-flash-live-preview")
    const val SAMPLE_RATE = 24000
    /** No audio within this long after asking → the old default voice speaks instead. */
    const val FIRST_AUDIO_TIMEOUT_MS = 4000L
    /** Audio started but then nothing new for this long → end the line (no second voice). */
    const val STALL_MS = 8000L
    const val CACHE_CAP_BYTES = 30L * 1024 * 1024
    /** Long one-off answers are not saved (his worry: storage); short/common lines are. */
    const val CACHE_MAX_CHARS = 300
    const val PT_ZONE = "America/Los_Angeles"

    data class PVoice(val persona: String, val voice: String, val label: String, val style: String)

    /**
     * v1.63 every Gemini Live prebuilt voice (Google's published one-word descriptors) — his 4:21 PM "app ke andar voice sari integrate kar
     * de jisse ki mai khud select kar saku… aur sath mai samples bhi". Each persona has ONE pick (Prefs.geminiVoiceOf); defaults keep
     * JARVIS = Charon and FRIDAY = Aoede, and EDITH = Leda ("youthful": the youngest / brightest female voice, apart from FRIDAY's Aoede).
     */
    data class GV(val name: String, val female: Boolean, val vibe: String)
    val ALL = listOf(
        GV("Zephyr", true, "bright"), GV("Puck", false, "upbeat"), GV("Charon", false, "informative"), GV("Kore", true, "firm"),
        GV("Fenrir", false, "excitable"), GV("Leda", true, "youthful"), GV("Orus", false, "firm"), GV("Aoede", true, "breezy"),
        GV("Callirrhoe", true, "easy-going"), GV("Autonoe", true, "bright"), GV("Enceladus", false, "breathy"), GV("Iapetus", false, "clear"),
        GV("Umbriel", false, "easy-going"), GV("Algieba", false, "smooth"), GV("Despina", true, "smooth"), GV("Erinome", true, "clear"),
        GV("Algenib", false, "gravelly"), GV("Rasalgethi", false, "informative"), GV("Laomedeia", true, "upbeat"), GV("Achernar", true, "soft"),
        GV("Alnilam", false, "firm"), GV("Schedar", false, "even"), GV("Gacrux", true, "mature"), GV("Pulcherrima", true, "forward"),
        GV("Achird", false, "friendly"), GV("Zubenelgenubi", false, "casual"), GV("Vindemiatrix", true, "gentle"), GV("Sadachbia", false, "lively"),
        GV("Sadaltager", false, "knowledgeable"), GV("Sulafat", true, "warm"))
    const val EDITH_DEFAULT_VOICE = "Achernar"   // v1.68: Karen = one voice (the soft female Desk Buddy voice)
    /** v1.66 ISHA Desk Buddy has its OWN voice pick (his 1:59 PM reference: a soft, sweet, slightly breathy young Hindi girl voice).
     *  Default Achernar = the only Gemini voice Google describes as "soft" (the breathy one, Enceladus, is male). He can switch in the same picker. */
    const val DESK = "deskbuddy"
    const val DESK_DEFAULT_VOICE = "Achernar"
    val DEFAULTS = mapOf(Persona.JARVIS to "Charon", Persona.FRIDAY to "Aoede", Persona.EDITH to EDITH_DEFAULT_VOICE, DESK to DESK_DEFAULT_VOICE)
    /** EDITH's delivery style (said to Gemini Live on every EDITH line): young Indian girl, sassy, teasing, playful — fun-naughty, never romantic. */
    const val EDITH_STYLE = "a young Indian woman in her early twenties with a bright, playful, teasing voice: sassy, confident and a little naughty " +
        "in a fun, cheeky, mischievous way (never romantic, never seductive), speaking natural Hinglish with lively expression, a quick pace and a smile in her voice"
    val STYLES = mapOf(
        Persona.JARVIS to "a calm, deep, confident Indian male AI assistant speaking natural Hindi at a measured pace",
        Persona.EDITH to EDITH_STYLE,
        Persona.FRIDAY to "a cheerful, sweet, lovable young Indian woman, playful and caring, speaking natural Hinglish",
        DESK to DeskBuddyPersona.VOICE_STYLE)
    val PERSONAS = listOf(Persona.JARVIS, Persona.FRIDAY, Persona.EDITH)
    /** v1.68: the voice picker shows Karen only. */
    val VISIBLE = listOf(Persona.EDITH)

    fun known(name: String?): GV? = ALL.firstOrNull { it.name.equals(name?.trim(), true) }
    fun label(p: String) = when (p) { DESK -> "Karen Desk Buddy"; else -> "Karen" }   // v0.5.0: one visible name

    /** The persona's pick (his choice, else its default; an unknown / old name → default). JVM without Prefs → default. */
    fun choice(persona: String): String {
        val p = persona.lowercase()
        val d = DEFAULTS[p] ?: "Charon"
        val v = try { Prefs.geminiVoiceOf(p) } catch (_: Throwable) { d }
        return known(v)?.name ?: d
    }

    /** Picker order: EDITH / FRIDAY → female voices first, JARVIS → male first; the current pick on top. */
    fun ordered(persona: String, current: String = choice(persona)): List<GV> {
        val femaleFirst = persona.lowercase() != Persona.JARVIS
        return ALL.sortedWith(compareBy({ it.name != current }, { if (femaleFirst) !it.female else it.female }))
    }

    val VOICES: List<PVoice> get() = VISIBLE.map { pv(it, choice(it)) }

    fun pv(persona: String, voice: String): PVoice { val p = persona.lowercase(); return PVoice(p, known(voice)?.name ?: DEFAULTS[p] ?: "Charon", label(p), (STYLES[p] ?: STYLES.getValue(Persona.JARVIS))) }

    /** "jiska kaam wahi kare": the persona that speaks the line decides the voice. Custom AIs / unknown → null (old voice). */
    fun voiceFor(persona: String?): PVoice? { val p = persona?.lowercase()?.let { if (it in PERSONAS) Persona.EDITH else it } ?: return null   // v1.68: every owner id speaks in Karen's voice
        if (p == Persona.EDITH && DeskBuddyGate.open) return pv(DESK, choice(DESK))   // v1.66: ISHA on the Desk Buddy screen speaks in its own voice + style
        return if (p in PERSONAS || p == DESK) pv(p, choice(p)) else null }

    /** ▶ sample line in that persona's style (Hinglish), the same for every voice so he compares voices, not sentences. */
    fun sampleLine(persona: String): String = when (persona.lowercase()) {
        Persona.EDITH -> "Hi sir, main Karen. Website ban rahi hai, tab tak mujhse baat karo na?"
        DESK -> "Sir, phir se late? Main kab se aapka wait kar rahi thi… hmm. Chaliye, ab bataiye kya karna hai?"
        Persona.FRIDAY -> "Hiii! Main Karen. Chalo aaj ek mast video banate hain, kya bolte ho?"
        else -> "Namaste sir, main Karen hoon. Bataiye, aaj kya kaam karna hai?"
    }

    fun systemInstruction(v: PVoice): String =
        "You are a text-to-speech voice. Speak the user's text exactly, word for word, in the same language and script it is written in. " +
        "Do not answer it, do not translate it, do not add, skip or change any word, and say nothing else. " +
        "Voice style: ${v.style}."

    fun url(key: String): String = ENDPOINT + "?key=" + URLEncoder.encode(key.trim(), "UTF-8")

    // ------------------------------------------------------------------ JSON (built by hand: same bytes on the phone and in JVM tests)
    fun esc(s: String): String {
        val b = StringBuilder(s.length + 16)
        for (c in s) when (c) {
            '"' -> b.append("\\\""); '\\' -> b.append("\\\\"); '\n' -> b.append("\\n"); '\r' -> b.append("\\r"); '\t' -> b.append("\\t")
            '\b' -> b.append("\\b"); '\u000C' -> b.append("\\f")
            else -> if (c < ' ') b.append(String.format("\\u%04x", c.code)) else b.append(c)
        }
        return b.toString()
    }

    fun setupJson(model: String, v: PVoice): String =
        "{\"setup\":{\"model\":\"models/${esc(model)}\"," +
        "\"generationConfig\":{\"responseModalities\":[\"AUDIO\"],\"speechConfig\":{\"voiceConfig\":{\"prebuiltVoiceConfig\":{\"voiceName\":\"${esc(v.voice)}\"}}}}," +
        "\"systemInstruction\":{\"parts\":[{\"text\":\"${esc(systemInstruction(v))}\"}]}}}"

    fun turnJson(text: String): String =
        "{\"clientContent\":{\"turns\":[{\"role\":\"user\",\"parts\":[{\"text\":\"${esc(text)}\"}]}],\"turnComplete\":true}}"

    // ------------------------------------------------------------------ server messages
    sealed class Msg {
        object SetupDone : Msg()
        class Audio(val pcm: ByteArray) : Msg()
        object TurnDone : Msg()
        object Interrupted : Msg()
        object GoAway : Msg()
        data class Error(val code: Int, val message: String) : Msg()
    }

    private val DATA = Regex("\"inlineData\"\\s*:\\s*\\{[^\\{\\}]*?\"data\"\\s*:\\s*\"([A-Za-z0-9+/=_\\-]*)\"")
    private val MIME_DATA = Regex("\"data\"\\s*:\\s*\"([A-Za-z0-9+/=_\\-]*)\"[^\\{\\}]*?\"mimeType\"\\s*:\\s*\"audio")
    private val ERR_CODE = Regex("\"code\"\\s*:\\s*(\\d+)")
    private val ERR_MSG = Regex("\"message\"\\s*:\\s*\"((?:[^\"\\\\]|\\\\.)*)\"")
    private val ERR_STATUS = Regex("\"status\"\\s*:\\s*\"([A-Z_]+)\"")

    /** One server frame → what it carries, in order (a frame can hold audio and turnComplete together). */
    fun parse(json: String): List<Msg> {
        val out = ArrayList<Msg>()
        if (json.contains("\"setupComplete\"")) out.add(Msg.SetupDone)
        if (json.contains("\"error\"")) {
            val code = ERR_CODE.find(json)?.groupValues?.get(1)?.toIntOrNull() ?: 0
            val msg = (ERR_STATUS.find(json)?.groupValues?.get(1)?.let { "$it " } ?: "") + (ERR_MSG.find(json)?.groupValues?.get(1) ?: "")
            out.add(Msg.Error(code, msg.trim()))
            return out
        }
        if (json.contains("\"serverContent\"")) {
            var any = false
            for (m in DATA.findAll(json)) { decode(m.groupValues[1])?.let { if (it.isNotEmpty()) { out.add(Msg.Audio(it)); any = true } } }
            if (!any) for (m in MIME_DATA.findAll(json)) decode(m.groupValues[1])?.let { if (it.isNotEmpty()) out.add(Msg.Audio(it)) }
            if (Regex("\"interrupted\"\\s*:\\s*true").containsMatchIn(json)) out.add(Msg.Interrupted)
            if (Regex("\"turnComplete\"\\s*:\\s*true").containsMatchIn(json)) out.add(Msg.TurnDone)
        }
        if (json.contains("\"goAway\"")) out.add(Msg.GoAway)
        return out
    }

    private fun decode(b64: String): ByteArray? = try {
        if (b64.contains('-') || b64.contains('_')) Base64.getUrlDecoder().decode(b64) else Base64.getDecoder().decode(b64)
    } catch (_: Throwable) { null }

    // ------------------------------------------------------------------ failures → skip
    enum class Fail { NO_KEY, OFF, OFFLINE, QUOTA_DAY, RATE_MINUTE, BAD_KEY, TIMEOUT, SOCKET, MODEL, OTHER }

    /** [code] = HTTP status of a failed handshake, a WebSocket close code, or a JSON error code; [text] = reason / body. */
    fun classify(code: Int, text: String?): Fail {
        val t = text ?: ""
        val quota = code == 429 || t.contains("RESOURCE_EXHAUSTED", true) || t.contains("quota", true) || t.contains("exceeded your current", true) || t.contains("rate limit", true) || t.contains("Too Many Requests", true)
        return when {
            quota && GeminiErr.isPerMinute(t) -> Fail.RATE_MINUTE
            quota -> Fail.QUOTA_DAY
            code == 401 || GeminiErr.isBadKey(if (code == 1007 || code == 1008) 400 else code, t) || t.contains("API key not valid", true) || t.contains("API_KEY_INVALID", true) -> Fail.BAD_KEY
            code == 404 || t.contains("not found", true) || t.contains("not supported", true) || t.contains("is not supported for", true) -> Fail.MODEL
            else -> Fail.SOCKET
        }
    }

    /** Next midnight Pacific (the Gemini free-tier daily reset), in epoch ms. */
    fun nextResetMs(now: Long): Long {
        val z = ZoneId.of(PT_ZONE)
        val day = Instant.ofEpochMilli(now).atZone(z).toLocalDate()
        return day.plusDays(1).atStartOfDay(z).toInstant().toEpochMilli()
    }

    /** The Pacific day key, so "aaj kitni lines" resets with the quota. */
    fun ptDay(now: Long): String = Instant.ofEpochMilli(now).atZone(ZoneId.of(PT_ZONE)).toLocalDate().toString()

    /** How long a model is skipped after [f]. 0 = try again next line. */
    fun skipUntil(f: Fail, now: Long): Long = when (f) {
        Fail.QUOTA_DAY -> nextResetMs(now)
        Fail.RATE_MINUTE -> now + 65_000L
        Fail.BAD_KEY -> now + 10 * 60_000L       // a wrong key does not fix itself; saving a new key clears it ([QuotaBook.clear])
        Fail.MODEL -> now + 6 * 3600_000L        // model renamed / gone for this key → the other model meanwhile
        else -> 0L
    }

    /** Per-model skip book (each Live model has its own free quota). Serialised as "model=until;…". */
    class QuotaBook(private val map: MutableMap<String, Long> = LinkedHashMap(), private val why: MutableMap<String, Fail> = LinkedHashMap()) {
        fun note(model: String, f: Fail, now: Long) { val u = skipUntil(f, now); if (u > now) { map[model] = maxOf(map[model] ?: 0L, u); why[model] = f } }
        fun usable(model: String, now: Long) = (map[model] ?: 0L) <= now
        fun models(now: Long): List<String> = MODELS.filter { usable(it, now) }
        /** All models skipped → until when (the earliest one comes back). 0 = Gemini usable now. */
        fun blockedUntil(now: Long): Long = if (models(now).isNotEmpty()) 0L else MODELS.minOf { map[it] ?: 0L }
        fun reason(now: Long): Fail? = if (models(now).isNotEmpty()) null else MODELS.mapNotNull { why[it] }.firstOrNull()
        fun clear() { map.clear(); why.clear() }
        fun encode(): String = map.entries.joinToString(";") { "${it.key}=${it.value}=${why[it.key]?.name ?: ""}" }
        companion object {
            fun decode(s: String?): QuotaBook {
                val b = QuotaBook()
                s?.split(';')?.forEach { e -> val p = e.split('='); if (p.size >= 2) p[1].toLongOrNull()?.let { u -> b.map[p[0]] = u; p.getOrNull(2)?.let { n -> Fail.values().firstOrNull { it.name == n }?.let { b.why[p[0]] = it } } } }
                return b
            }
        }
    }

    /** Should this line go to Gemini Live at all? Null = yes; else the reason the old voice speaks it. */
    fun gate(on: Boolean, hasKey: Boolean, online: Boolean, book: QuotaBook, now: Long): Fail? = when {
        !on -> Fail.OFF
        !hasKey -> Fail.NO_KEY
        !online -> Fail.OFFLINE
        book.blockedUntil(now) > now -> book.reason(now) ?: Fail.QUOTA_DAY
        else -> null
    }

    /** Default: ON when a Gemini key exists in AI Brain (null = he never touched the switch). */
    fun isOn(saved: Boolean?, hasKey: Boolean): Boolean = (saved ?: true) && hasKey

    // ------------------------------------------------------------------ exactly one voice per line
    /** PENDING → LIVE (Gemini audio started) or → FALLBACK (old voice); whichever comes first wins, the other is refused. */
    class Arbiter {
        private val s = AtomicInteger(PENDING)
        fun startLive(): Boolean = s.compareAndSet(PENDING, LIVE)
        fun fallback(): Boolean = s.compareAndSet(PENDING, FALLBACK)
        fun cancel(): Boolean = s.getAndSet(DONE) == PENDING
        val state: Int get() = s.get()
        val liveStarted: Boolean get() = s.get() == LIVE
        companion object { const val PENDING = 0; const val LIVE = 1; const val FALLBACK = 2; const val DONE = 3 }
    }

    // ------------------------------------------------------------------ cache
    fun norm(text: String): String = text.trim().replace(Regex("\\s+"), " ")

    fun cacheKey(persona: String, voice: String, text: String): String {
        val d = MessageDigest.getInstance("SHA-256").digest("v1|${persona.lowercase()}|$voice|${norm(text)}".toByteArray(Charsets.UTF_8))
        return d.take(16).joinToString("") { "%02x".format(it) }
    }

    fun cacheable(text: String): Boolean { val n = norm(text); return n.isNotEmpty() && n.length <= CACHE_MAX_CHARS }

    data class Entry(val name: String, val bytes: Long, val lastUsed: Long)

    /** Files to delete (least-recently-used first) so the rest fits in [cap]. */
    fun evict(entries: List<Entry>, cap: Long = CACHE_CAP_BYTES): List<String> {
        var total = entries.sumOf { it.bytes }
        if (total <= cap) return emptyList()
        val out = ArrayList<String>()
        for (e in entries.sortedBy { it.lastUsed }) { if (total <= cap) break; out.add(e.name); total -= e.bytes }
        return out
    }

    fun pcmMs(bytes: Long): Long = bytes * 1000L / (SAMPLE_RATE * 2L)

    fun mb(bytes: Long): String = String.format(java.util.Locale.ENGLISH, "%.1f MB", bytes / 1048576.0)

    /** Never let a key reach a log / trace / toast. */
    fun redact(s: String?, key: String?): String {
        var t = s ?: ""
        if (!key.isNullOrBlank() && key.length >= 8) t = t.replace(key, "••••")
        return t.replace(Regex("key=[^&\\s\"]+"), "key=••••").replace(Regex("AIza[0-9A-Za-z_\\-]{20,}"), "••••")
    }

    /** Short Hinglish words for the trace / settings status. */
    fun why(f: Fail?): String = when (f) {
        null -> "Gemini"
        Fail.NO_KEY -> "Gemini key nahi (AI Brain mein daalo)"
        Fail.OFF -> "Gemini awaaz band hai"
        Fail.OFFLINE -> "internet nahi"
        Fail.QUOTA_DAY -> "aaj ki Gemini limit khatam"
        Fail.RATE_MINUTE -> "Gemini 1 minute ki limit"
        Fail.BAD_KEY -> "Gemini key galat"
        Fail.TIMEOUT -> "Gemini ne 4 sec mein awaaz nahi di"
        Fail.SOCKET -> "Gemini connection toota"
        Fail.MODEL -> "Gemini model nahi mila"
        Fail.OTHER -> "Gemini error"
    }

    /** "aaj 1:30 PM" / "kal 12:30 PM" in his time zone for a reset moment. */
    fun resetLabel(reset: Long, now: Long, zone: ZoneId = ZoneId.of("Asia/Kolkata")): String {
        val r = Instant.ofEpochMilli(reset).atZone(zone); val n = Instant.ofEpochMilli(now).atZone(zone)
        val day = if (r.toLocalDate() == n.toLocalDate()) "aaj" else if (r.toLocalDate() == n.toLocalDate().plusDays(1)) "kal" else r.toLocalDate().toString()
        return day + " " + java.time.format.DateTimeFormatter.ofPattern("h:mm a", java.util.Locale.ENGLISH).format(r)
    }

    @Suppress("unused") private fun today(z: ZoneId): LocalDate = LocalDate.now(z)
}
