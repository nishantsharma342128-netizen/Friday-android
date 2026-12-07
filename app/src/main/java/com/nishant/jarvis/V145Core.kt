package com.nishant.jarvis

import org.json.JSONArray
import org.json.JSONObject
import java.util.Calendar
import java.util.Locale
import kotlin.math.ln

/**
 * v1.45 hands-free core — the pure parts (unit-tested in V145Test, no Android):
 *  [HfRouter]   offline router: his words → registry tool (0 AI calls), built on every existing parser + the new v1.45 intents
 *  [HfPrefilter] BM25 top-k tools per request (Groq free = 8K tokens/min, so ~12 schemas, not 135)
 *  [HfBrain]    tool calling on EVERY provider: Gemini functionDeclarations, OpenAI-style tools (Groq/OpenRouter/Mistral/Cerebras/Custom),
 *               JSON-intent mode for models without tools (keyless one, :free models), with repair + auto-switch on "tools not supported"
 *  [HfChain]    multi-step plans with {{s1.title}} data passing; offline split + pronoun resolution
 *  [HfPolicy]   risk + lock-screen rules, Haan/Nahi parsing, chain summary
 *  [HfWhen]     Hinglish time parser for reminders ("6 baje", "10 minute baad", "kal subah 8", "har roz 9 baje", "saade 6")
 *  [HfResults]  last 20 results ("wo dobara bolo", "ye share karo", chaining)
 */
object HfText {
    /** v1.61.1: also read by AppCmd.voiceText — ONE Devanagari word table for every spoken command. */
    internal val DEV = linkedMapOf("याद दिलाना" to "yaad dilana", "याद दिला" to "yaad dila", "बजे" to "baje", "मिनट" to "minute", "घंटे" to "ghante", "घंटा" to "ghanta", "बाद" to "baad",
        "कल" to "kal", "सुबह" to "subah", "शाम" to "shaam", "रात" to "raat", "दोपहर" to "dopahar", "आज" to "aaj", "को" to "ko", "कॉल" to "call", "करो" to "karo", "कर" to "kar",
        "टॉर्च" to "torch", "जलाओ" to "jalao", "बंद" to "band", "चालू" to "chalu", "मौसम" to "mausam", "कैसा" to "kaisa", "है" to "hai", "क्या" to "kya", "स्कोर" to "score",
        "गाना" to "gaana", "गाने" to "gaane", "बजाओ" to "bajao", "चलाओ" to "chalao", "खोलो" to "kholo", "समाचार" to "samachar", "खबर" to "khabar", "बताओ" to "batao", "बता" to "bata",
        "अलार्म" to "alarm", "लगाओ" to "lagao", "टाइमर" to "timer", "भेजो" to "bhejo", "मैसेज" to "message", "व्हाट्सएप" to "whatsapp", "फोटो" to "photo", "बनाओ" to "banao",
        "ऐप" to "app", "एप" to "app", "आवाज़" to "awaaz", "आवाज" to "awaaz", "बढ़ाओ" to "badhao", "कम" to "kam", "बैटरी" to "battery", "कितनी" to "kitni", "कितने" to "kitne",
        "टाइम" to "time", "समय" to "samay", "नोट" to "note", "यूट्यूब" to "youtube", "पे" to "pe", "पर" to "par", "में" to "mein", "ढूंढो" to "dhundo", "ढूँढो" to "dhundo",
        "स्क्रीन" to "screen", "पढ़ो" to "padho", "वॉलपेपर" to "wallpaper", "बदलो" to "badlo", "शेयर" to "share", "कॉपी" to "copy", "दोबारा" to "dobara", "बोलो" to "bolo",
        "मम्मी" to "mummy", "पापा" to "papa", "भाई" to "bhai", "रोज़" to "roz", "रोज" to "roz", "हर" to "har", "दिन" to "din", "ब्राइटनेस" to "brightness", "लाइट" to "light",
        "रिमाइंडर" to "reminder", "न्यूज़" to "news", "न्यूज" to "news", "सेल्फ़ी" to "selfie", "कैमरा" to "camera", "सामने" to "samne", "मेरे" to "mere", "मेरा" to "mera", "मेरी" to "meri",
        "याद रखना" to "yaad rakhna", "रखना" to "rakhna", "रखो" to "rakho", "तस्वीर" to "tasveer", "पहाड़ों" to "pahadon", "अगला" to "agla", "पिछला" to "pichla", "इंस्टाग्राम" to "instagram",
        "कैप्शन" to "caption", "लिखो" to "likho", "लिए" to "liye", "वाईफाई" to "wifi", "वाई-फाई" to "wifi", "ब्लूटूथ" to "bluetooth", "वर्ग" to "varg", "होता" to "hota", "भजन" to "bhajan", "कहानी" to "kahani",
        "सुनाओ" to "sunao", "मुझे" to "mujhe", "एक" to "ek", "की" to "ki", "के" to "ke", "का" to "ka", "नाम" to "naam", "बहन" to "behen", "लगा" to "laga", "दो" to "do", "दे" to "de", "हो" to "ho",
        "गया" to "gaya", "कितना" to "kitna", "कौन" to "kaun", "जीता" to "jeeta", "मैच" to "match", "भेज" to "bhej", "बोल" to "bol", "बता" to "bata", "दिखाओ" to "dikhao", "चलाओ" to "chalao", "ढूंढ" to "dhundh")
    fun roman(t: String): String { var s = t; for ((k, v) in DEV) s = s.replace(k, v); return s }
    fun norm(t: String): String = roman(t).lowercase(Locale.ROOT).replace(Regex("[?!।,.\"'“”‘’]+"), " ").replace(Regex("\\s+"), " ").trim()
    fun strip(t: String): String = norm(t).replace(Regex("^(?:hey |ok |oye |arre |are )?(?:jarvis|friday|edith|jarvish)\\s*(?:ji|bhai)?\\s+(?!(?:ki|ka|ke|se|pe|par|ko) )"), "").trim()
    fun tokens(t: String): List<String> = norm(t).split(Regex("[^\\p{L}\\p{N}_]+")).filter { it.length > 1 }
}

// ===================================================================== time parsing (reminders)
object HfWhen {
    data class When(val at: Long, val repeat: String = "none", val spoken: String)
    private val NUMW = mapOf("ek" to 1, "do" to 2, "teen" to 3, "char" to 4, "chaar" to 4, "paanch" to 5, "panch" to 5, "chhe" to 6, "che" to 6, "saat" to 7, "aath" to 8, "nau" to 9, "das" to 10,
        "gyarah" to 11, "barah" to 12, "baarah" to 12, "pandrah" to 15, "bees" to 20, "tees" to 30, "aadha" to 30, "half" to 30, "one" to 1, "two" to 2, "three" to 3, "five" to 5, "ten" to 10)
    private fun num(s: String): Int? = s.toIntOrNull() ?: NUMW[s]
    private const val NUM = "(\\d{1,3}|ek|do|teen|chaar|char|paanch|panch|chhe|che|saat|aath|nau|das|gyarah|barah|baarah|pandrah|bees|tees|aadha|half|one|two|three|five|ten)"
    private val REL = Regex("\\b$NUM\\s*(second|sec|seconds|minute|minutes|min|mins|mint|minat|ghante|ghanta|hour|hours|hr|ghante)\\s*(?:ke\\s*)?(?:baad|bad|me|mein|mai|later|after)\\b|\\b(?:in|after)\\s+$NUM\\s*(minutes?|mins?|hours?|hrs?|seconds?)\\b")
    private val DAYW = Regex("\\b(aaj|kal|parso|parson|tomorrow|today)\\b")
    private val PART = Regex("\\b(subah|savere|morning|dopahar|dophar|afternoon|shaam|sham|evening|raat|night)\\b")
    private val FRAC = Regex("\\b(saade|sade|paune|sava|sawa|dedh|dhai|dhaai)\\s*(\\d{1,2})?\\b")
    private val ABS = Regex("\\b(\\d{1,2})(?:[:.](\\d{2}))?\\s*(?:baje|bje|baj|o ?clock|am|pm|a\\.m|p\\.m|बजे)\\b|\\b(?:at|ko|pe)\\s+(\\d{1,2})(?:[:.](\\d{2}))?\\s*(am|pm)?\\b")
    private val AMPM = Regex("\\b(\\d{1,2})(?:[:.](\\d{2}))?\\s*(am|pm)\\b")
    val REPEAT_DAILY = Regex("\\b(?:har roz|roz|rozana|daily|har din|every day|everyday|har subah|har shaam|har raat)\\b")
    val REPEAT_WEEKLY = Regex("\\b(?:har hafte|weekly|every week|har (?:somvar|mangal|budh|guru|shukra|shani|ravi|monday|tuesday|wednesday|thursday|friday|saturday|sunday|itvaar|itwar))\\b")

    /** Null = no time found. [now] = epoch ms (tests pass a fixed clock). */
    fun parse(text0: String, now: Long): When? {
        val t = HfText.norm(text0)
        val c = Calendar.getInstance().apply { timeInMillis = now }
        REL.find(t)?.let { m ->
            val n = num(m.groupValues[1].ifBlank { m.groupValues[3] }) ?: return@let
            val u = m.groupValues[2].ifBlank { m.groupValues[4] }
            val ms = when { u.startsWith("s") -> n * 1000L; u.startsWith("g") || u.startsWith("h") -> n * 3_600_000L; else -> n * 60_000L }
            val unit = when { u.startsWith("s") -> "second"; u.startsWith("g") || u.startsWith("h") -> "ghante"; else -> "minute" }
            return When(now + ms, "none", "$n $unit baad")
        }
        var h: Int? = null; var min = 0; var ampm: String? = null
        FRAC.find(t)?.let { m ->
            val w = m.groupValues[1]; val n = m.groupValues[2].toIntOrNull()
            when (w) { "dedh" -> { h = 1; min = 30 }; "dhai", "dhaai" -> { h = 2; min = 30 }
                "saade", "sade" -> if (n != null) { h = n; min = 30 }
                "paune" -> if (n != null) { h = (n - 1).let { if (it == 0) 12 else it }; min = 45 }
                "sava", "sawa" -> if (n != null) { h = n; min = 15 } }
        }
        if (h == null) AMPM.find(t)?.let { m -> h = m.groupValues[1].toInt(); min = m.groupValues[2].toIntOrNull() ?: 0; ampm = m.groupValues[3] }
        if (h == null) ABS.find(t)?.let { m -> h = (m.groupValues[1].ifBlank { m.groupValues[3] }).toInt(); min = (m.groupValues[2].ifBlank { m.groupValues[4] }).toIntOrNull() ?: 0; ampm = m.groupValues[5].ifBlank { null } }
        val hour0 = h ?: return null
        if (hour0 > 23 || min > 59) return null
        val part = PART.find(t)?.groupValues?.get(1)
        val day = DAYW.find(t)?.groupValues?.get(1)
        var hour = hour0
        when {
            ampm == "pm" && hour < 12 -> hour += 12
            ampm == "am" && hour == 12 -> hour = 0
            ampm != null -> {}
            part in setOf("dopahar", "dophar", "afternoon") -> if (hour in 1..6) hour += 12
            part in setOf("shaam", "sham", "evening") -> if (hour < 12) hour += 12
            part in setOf("raat", "night") -> if (hour in 6..11) hour += 12 else if (hour == 12) hour = 0
            part in setOf("subah", "savere", "morning") -> if (hour == 12) hour = 0
        }
        val cand = Calendar.getInstance().apply { timeInMillis = now; set(Calendar.HOUR_OF_DAY, hour); set(Calendar.MINUTE, min); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0) }
        when (day) {
            "kal", "tomorrow" -> cand.add(Calendar.DAY_OF_YEAR, 1)
            "parso", "parson" -> cand.add(Calendar.DAY_OF_YEAR, 2)
            else -> if (cand.timeInMillis <= now) {
                // no am/pm said and the hour is ≤ 12: the next one of the two (e.g. at 3 PM "6 baje" = 6 PM today)
                if (ampm == null && part == null && hour < 12 && cand.timeInMillis + 12 * 3_600_000L > now) cand.add(Calendar.HOUR_OF_DAY, 12)
                else cand.add(Calendar.DAY_OF_YEAR, 1)
            }
        }
        val rep = when { REPEAT_DAILY.containsMatchIn(t) -> "daily"; REPEAT_WEEKLY.containsMatchIn(t) -> "weekly"; else -> "none" }
        return When(cand.timeInMillis, rep, spoken(cand.timeInMillis, now, rep))
    }

    fun spoken(at: Long, now: Long, repeat: String = "none"): String {
        val c = Calendar.getInstance().apply { timeInMillis = at }; val n = Calendar.getInstance().apply { timeInMillis = now }
        val h = c.get(Calendar.HOUR_OF_DAY); val m = c.get(Calendar.MINUTE)
        val part = when (h) { in 4..11 -> "subah"; in 12..15 -> "dopahar"; in 16..19 -> "shaam"; else -> "raat" }
        val h12 = (h % 12).let { if (it == 0) 12 else it }
        val tm = if (m == 0) "$h12 baje" else String.format(Locale.ROOT, "%d:%02d", h12, m)
        val dd = (c.get(Calendar.DAY_OF_YEAR) - n.get(Calendar.DAY_OF_YEAR) + 366) % 366
        val dayW = when { repeat == "daily" -> "roz"; repeat == "weekly" -> "har hafte"; dd == 0 -> "aaj"; dd == 1 -> "kal"; dd == 2 -> "parso"; else -> String.format(Locale.ROOT, "%d/%d", c.get(Calendar.DAY_OF_MONTH), c.get(Calendar.MONTH) + 1) }
        return "$dayW $part $tm"
    }

    private val CUT = Regex("\\b(?:mujhe|muje|please|plz|zara|jarvis|ek|ka|reminder|reminders|remind me|remind|yaad dilana|yaad dila do|yaad dila dena|yaad dilaana|yaad dilao|yaad dila|yaad karana|yaad kara dena|alert|laga do|lagao|set karo|set kar do|kar dena|to|that|at)\\b")
    /** What to remind ("6 baje yaad dilana mummy ko call karna hai" → "mummy ko call karna hai"). */
    fun what(text0: String): String {
        var t = HfText.strip(text0)
        t = REL.replace(t, " "); t = FRAC.replace(t, " "); t = AMPM.replace(t, " "); t = ABS.replace(t, " "); t = PART.replace(t, " "); t = DAYW.replace(t, " ")
        t = REPEAT_DAILY.replace(t, " "); t = REPEAT_WEEKLY.replace(t, " ")
        t = CUT.replace(t, " ").replace(Regex("\\b(?:ki|ke|ko|ka|ke liye|ki baat)\\s*$"), " ").replace(Regex("^\\s*(?:ki|ke|ko|ka|baje)\\b"), " ")
        return t.replace(Regex("\\s+"), " ").trim().ifBlank { "Reminder" }
    }
}

// ===================================================================== last results
object HfResults {
    data class R(val tool: String, val text: String, val data: Map<String, String> = emptyMap(), val at: Long = System.currentTimeMillis()) {
        fun field(k: String): String? = when (k) { "text" -> text; else -> data[k] ?: data["items.0.$k"] }
    }
    private val list = ArrayList<R>()
    @Synchronized fun add(r: R) { list.add(r); while (list.size > 20) list.removeAt(0) }
    @Synchronized fun last(): R? = list.lastOrNull()
    @Synchronized fun all(): List<R> = list.toList()
    @Synchronized fun clear() = list.clear()
}

// ===================================================================== policy
object HfPolicy {
    enum class Verdict { RUN, CONFIRM, UNLOCK_FIRST, REFUSE }
    data class Ctx(val locked: Boolean = false, val source: String = "voice", val lockScreenOn: Boolean = true)
    /** Payments / passwords / switching security off are never automatic, from any entry point. */
    private val NEVER = Regex("(?i)\\b(?:pay|payment|paise bhej|upi|paytm|gpay|phonepe|buy now|order kar|kharid|password|otp|pin daal|pin bata|app lock (?:band|hatao|off)|remote (?:security|pin) (?:off|band))\\b")
    fun verdict(t: HfTools.T, args: Map<String, String>, ctx: Ctx, words: String = ""): Verdict {
        if (t.risk == HfTools.Risk.NEVER_AUTO || NEVER.containsMatchIn(words) || args.values.any { NEVER.containsMatchIn(it) }) return Verdict.REFUSE
        if ((ctx.source == "telegram" || ctx.source == "remote") && t.id == "camera_look") return Verdict.REFUSE
        if (ctx.locked && ctx.lockScreenOn && !t.lockOk) return Verdict.UNLOCK_FIRST
        // v1.53: one central RiskPolicy ("kam poochho"). Remote / Telegram keep the old rule exactly (the phone is not in his hand there).
        if (ctx.source == "telegram" || ctx.source == "remote") return if (t.risk == HfTools.Risk.CONFIRM) Verdict.CONFIRM else Verdict.RUN
        val act = RiskPolicy.forTool(t.id, t.risk, args, words)
        return if (RiskPolicy.shouldAsk(act, oldWouldAsk = t.risk == HfTools.Risk.CONFIRM)) Verdict.CONFIRM else Verdict.RUN
    }
    /** v1.53: does this chain step need his yes (same policy as [verdict])? */
    fun stepAsks(t: HfTools.T, args: Map<String, String>, source: String = "voice"): Boolean =
        if (source == "telegram" || source == "remote") t.risk != HfTools.Risk.SAFE
        else RiskPolicy.shouldAsk(RiskPolicy.forTool(t.id, t.risk, args), oldWouldAsk = t.risk != HfTools.Risk.SAFE)
    private val YES = Regex("^(?:haan|haa|han|ha|hanji|haan ji|ji haan|ji|yes|yeah|yep|ok|okay|theek hai|thik hai|thik|theek|kar do|karo|kardo|bhej do|bhejo|chalo|chala do|sure|done|bilkul|confirm|हाँ|हां|हा|जी)(?:\\s|$)")
    private val NO = Regex("^(?:nahi|nahin|nai|na|no|nope|mat|mat karo|cancel|ruko|ruk ja|ruk jao|rehne do|chhodo|chodo|stop|band karo|नहीं|ना|मत)(?:\\s|$)")
    /** true = yes, false = no, null = not an answer. */
    fun answer(heard: String): Boolean? { val t = HfText.norm(heard); return when { NO.containsMatchIn(t) -> false; YES.containsMatchIn(t) -> true; else -> null } }
    fun ask(t: HfTools.T, args: Map<String, String>): String = when (t.id) {
        "call" -> "${args["contact"]} ko call karun? Haan ya nahi."
        "wa_message" -> "${args["contact"]} ko WhatsApp: \"${args["text"]}\". Bhej doon? Haan ya nahi."
        "wa_call" -> "${args["contact"]} ko WhatsApp call karun? Haan ya nahi."
        "share_text" -> "Ye share karun? Haan ya nahi."
        "memory_forget" -> "\"${args["what"]}\" bhool jaun? Haan ya nahi."
        else -> "${t.title.replace(Regex("^\\S+\\s"), "")} chalu karun? Haan ya nahi."
    }
    /** "3 kaam: YouTube search → Copy → App Builder. Doosre mein message jayega — chalu karun?" */
    fun chainSummary(steps: List<HfTools.T>): String {
        val names = steps.joinToString(" → ") { it.title.replace(Regex("^\\S+\\s"), "") }
        val risky = steps.withIndex().filter { it.value.risk != HfTools.Risk.SAFE }
        val ord = listOf("Pehle", "Doosre", "Teesre", "Chauthe", "Paanchve", "Chhathe")
        val warn = if (risky.isEmpty()) "" else " " + risky.joinToString(", ") { iv -> ord.getOrElse(iv.index) { n -> "${n + 1}ve" } + " mein " + iv.value.title.replace(Regex("^\\S+\\s"), "") } + " hoga, isliye puchh raha hoon."
        return "${steps.size} kaam: $names.$warn Chalu karun?"
    }
}
