package com.nishant.jarvis

import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

/**
 * v1.22 AI Creator (EDITH owns it) — pure half. His ask (Oct 28, 6:24 PM): "jaise tu ai banati hai wo bhi bna sake app ke andar
 * like ek aur ai". He makes his own AI persona ("EDITH, ek AI bana jiska naam ROCKY ho, gym trainer, Hindi mein bole"); it lives
 * on the phone, talks by text + voice chat, is called by name, answers ONLY its declared kaam (strict roles) and hands the rest to
 * JARVIS / FRIDAY / EDITH. Brain = his Gemini key with the persona's system prompt. Never claims to be alive / sentient.
 */
object AiCreator {
    const val MAX = 10
    val RESERVED = setOf("KAREN", "JARVIS", "FRIDAY", "EDITH", "TAB", "GOOGLE", "GEMINI", "SIRI", "ALEXA")

    /** What the custom AI is for (its declared kaam). Keywords decide what it may answer. */
    enum class Kind(val id: String, val emoji: String, val label: String, val words: List<String>) {
        FITNESS("fitness", "💪", "Gym / fitness", listOf("gym", "workout", "exercise", "fitness", "trainer", "muscle", "protein", "diet", "cardio", "yoga", "pushup", "push up", "squat", "weight", "vajan", "body", "abs", "stretch", "running", "calorie", "kasrat", "chest", "biceps", "leg day", "warm up", "warmup")),
        STUDY("study", "📚", "Padhai / teacher", listOf("study", "padhai", "exam", "teacher", "tutor", "maths", "math", "science", "physics", "chemistry", "biology", "history", "homework", "notes", "revision", "syllabus", "question", "chapter", "formula", "padhao", "samjhao", "explain", "class")),
        COOKING("cooking", "🍳", "Khana / chef", listOf("cook", "cooking", "recipe", "chef", "khana", "dish", "breakfast", "lunch", "dinner", "nashta", "sabzi", "dal", "roti", "paneer", "masala", "bake", "banane ka tarika", "ingredients")),
        LANGUAGE("language", "🗣️", "Language teacher", listOf("english", "speaking", "grammar", "vocabulary", "word", "meaning", "translate", "language", "spoken", "pronounce", "sentence", "tense", "angrezi", "bolna")),
        MONEY("money", "💰", "Paisa / finance", listOf("money", "paisa", "budget", "saving", "invest", "investment", "sip", "mutual fund", "stock", "share market", "kharcha", "salary", "loan", "emi", "tax", "finance")),
        MOTIVATION("motivation", "🔥", "Motivation / life coach", listOf("motivation", "motivate", "sad", "lazy", "focus", "discipline", "habit", "goal", "confidence", "stress", "udaas", "himmat", "life", "productivity", "routine", "procrastination")),
        HEALTH("health", "🩺", "Health tips", listOf("health", "sehat", "sleep", "neend", "water", "pani", "headache", "fever", "cold", "skin", "hair", "eyes", "doctor", "medicine", "bp", "sugar")),
        TRAVEL("travel", "🧳", "Travel guide", listOf("travel", "trip", "ghoomna", "tour", "place", "hotel", "visit", "beach", "mountain", "pahad", "itinerary", "jagah")),
        CODING("coding", "💻", "Coding helper", listOf("code", "coding", "python", "javascript", "html", "css", "bug", "error", "program", "function", "java", "kotlin", "api", "website", "app", "dsa", "algorithm", "sql")),
        CONTENT("content", "🎬", "Content / creator", listOf("video", "reel", "youtube", "instagram", "caption", "hook", "title", "thumbnail", "script", "content", "hashtag", "shorts", "views", "subscriber")),
        GAMING("gaming", "🎮", "Gaming buddy", listOf("game", "gaming", "bgmi", "free fire", "minecraft", "pubg", "valorant", "gta", "level", "rank", "sensitivity", "loadout")),
        FRIEND("friend", "😊", "Dost / baat-cheet (koi bhi topic)", emptyList()),
        CUSTOM("custom", "✨", "Custom (sirf jo maine likha)", emptyList())
    }

    data class Ai(val id: String, val name: String, val role: String, val kind: Kind, val personality: String, val language: String, val voice: String,
                  val color: Int, val emoji: String, val greeting: String, val dos: List<String>, val donts: List<String>, val sharedMemory: Boolean,
                  val female: Boolean, val created: Long) {
        fun toJson(): JSONObject = JSONObject().put("v", 1).put("id", id).put("name", name).put("role", role).put("kind", kind.id).put("personality", personality)
            .put("language", language).put("voice", voice).put("color", String.format(Locale.ROOT, "#%06X", color and 0xFFFFFF)).put("emoji", emoji)
            .put("greeting", greeting).put("dos", JSONArray(dos)).put("donts", JSONArray(donts)).put("sharedMemory", sharedMemory).put("female", female).put("created", created)
    }

    val LANGUAGES = listOf("Hinglish", "Hindi", "English", "Punjabi", "Marathi", "Bengali", "Tamil", "Telugu", "Gujarati")
    val COLORS = listOf(0xFF22D3EE.toInt(), 0xFFFA963D.toInt(), 0xFFA855F7.toInt(), 0xFF22C55E.toInt(), 0xFFEF4444.toInt(), 0xFFFCC565.toInt(), 0xFF3B82F6.toInt(), 0xFFEC4899.toInt())
    val EMOJIS = listOf("🤖", "💪", "📚", "🍳", "🗣️", "💰", "🔥", "🩺", "🧳", "💻", "🎬", "🎮", "😊", "✨", "🦁", "🐼", "👨‍🏫", "👩‍🍳", "🧘", "🚀")

    fun kindOf(id: String) = Kind.entries.firstOrNull { it.id == id } ?: Kind.CUSTOM
    fun norm(t: String) = t.lowercase(Locale.ROOT).replace(Regex("[^a-z0-9\\u0900-\\u097F ]"), " ").replace(Regex("\\s+"), " ").trim()

    /** Clean, readable name: 2–16 letters/digits, first letter capital (ROCKY stays ROCKY). Null when invalid or reserved. */
    fun cleanName(raw: String): String? {
        val n = raw.trim().trim('"', '\'', '“', '”').replace(Regex("[^A-Za-z0-9 ]"), "").replace(Regex("\\s+"), " ").trim()
        if (n.length !in 2..16 || !n.first().isLetter()) return null
        if (n.uppercase(Locale.ROOT) in RESERVED) return null
        return if (n == n.lowercase(Locale.ROOT)) n.replaceFirstChar { it.uppercase(Locale.ROOT) } else n
    }

    fun guessKind(role: String): Kind {
        val t = " " + norm(role) + " "
        val scored = Kind.entries.filter { it.words.isNotEmpty() }.map { k -> k to k.words.count { w -> t.contains(" $w ") || t.contains(" ${w}s ") } }.filter { it.second > 0 }
        if (scored.isNotEmpty()) return scored.maxByOrNull { it.second }!!.first
        return if (Regex("\\b(?:dost|friend|buddy|saathi|girlfriend|boyfriend|companion|baat)\\b").containsMatchIn(t)) Kind.FRIEND else Kind.CUSTOM
    }

    fun defaultVoice(female: Boolean, language: String): String = when {
        language == "English" -> if (female) "en-IN-NeerjaNeural" else "en-IN-PrabhatNeural"
        language == "Hindi" -> if (female) "hi-IN-SwaraNeural" else "hi-IN-MadhurNeural"
        else -> if (female) "boss:swara" else "boss:madhur"
    }

    fun greetingFor(name: String, kind: Kind, language: String): String = when (language) {
        "English" -> "Hi, I'm $name! ${if (kind == Kind.FRIEND || kind == Kind.CUSTOM) "Let's talk." else "Ask me anything about ${kind.label.substringBefore(" /")}."}"
        else -> "Namaste, main $name hoon ${kind.emoji} ${if (kind == Kind.FRIEND || kind == Kind.CUSTOM) "Bolo, kya baat karni hai?" else "${kind.label.substringBefore(" /")} ke baare mein kuch bhi poochho!"}"
    }

    // ----------------------------------------------------------------- A1. "ek AI bana jiska naam ROCKY ho, gym trainer, Hindi mein bole"
    private val NOT_NAMES = setOf("ka", "ki", "ke", "ho", "hai", "se", "rakho", "is", "bhi", "to", "do", "de", "wala", "wali", "kya", "the", "an", "a")
    data class Draft(val name: String, val role: String, val kind: Kind, val personality: String, val language: String, val female: Boolean)

    private val CREATE = Regex("(?i)\\b(?:(?:ek|1|naya|nayi|new|apna|apni|mera|meri|a|an)\\s+)?(?:ai|a\\.i\\.|assistant|bot|persona)\\s+(?:bana|banao|banado|bana do|bana de|banaa|create|create karo|make|banaiye|chahiye)\\b" +
        "|\\b(?:create|make|build)\\s+(?:an?\\s+)?(?:new\\s+)?(?:ai|assistant|bot|persona)\\b|\\b(?:naam|name)\\s+ka\\s+(?:ai|bot|assistant)\\b|\\bai\\s+creator\\b")

    fun isCreate(text: String): Boolean = CREATE.containsMatchIn(text) && !Regex("(?i)\\b(?:website|web app|webapp|app)\\b.*\\b(?:with|wala|wali|ke saath)\\s+ai\\b|\\bai (?:wala|wali|wale) (?:app|website)").containsMatchIn(text)

    /** Pure parse of a spoken/typed creation sentence. Null when it is not a creation or has no usable name. */
    fun parseCreate(text: String): Draft? {
        val text = IshaAlias.toEdith(text)   // v1.65.1: "Friday" = the coder persona
        if (!isCreate(text)) return null
        val raw = text.trim().replace(Regex("^(?i)(?:hey\\s+|ok\\s+)?(?:edith|jarvis|friday)[\\s,:!.-]+"), "")
        val name = listOf(
            Regex("(?i)(?:jiska|jis ka|jiski|uska|iska)\\s+(?:naam|name)\\s+[\"'“]?([A-Za-z][A-Za-z0-9 ]{1,15}?)[\"'”]?\\s+(?:ho|hai|rakho|rakh|rakhna|hoga|ho jo|,|$)"),
            Regex("(?i)[\"'“]?([A-Za-z][A-Za-z0-9]{1,15})[\"'”]?\\s+(?:naam|name)\\s+(?:ka|ki|ke|wala|wali)\\b"),
            Regex("(?i)(?:named|called)\\s+[\"'“]?([A-Za-z][A-Za-z0-9]{1,15})"),
            Regex("(?i)(?:naam|name)\\s*(?:=|:|is|hai|ho|rakho)?\\s*[\"'“]?([A-Za-z][A-Za-z0-9]{1,15})[\"'”]?"))
            .firstNotNullOfOrNull { r -> r.find(raw)?.groupValues?.get(1)?.trim()?.takeIf { it.lowercase(Locale.ROOT) !in NOT_NAMES }?.let { cleanName(it) } } ?: return null
        val l = " " + norm(raw) + " "
        val language = when {
            Regex(" (?:english|angrezi|angreji) (?:mein|me|main|in)? ?(?:bole|bolo|bolega|bolegi|baat|speak|reply|jawab)").containsMatchIn(l) || l.contains(" speaks english ") || l.contains(" in english ") -> "English"
            Regex(" (?:hindi) (?:mein|me|main|in)? ?(?:bole|bolo|bolega|bolegi|baat|speak|reply|jawab)").containsMatchIn(l) || l.contains(" in hindi ") || l.contains(" hindi mein ") -> "Hindi"
            else -> LANGUAGES.drop(3).firstOrNull { l.contains(" " + it.lowercase(Locale.ROOT) + " ") } ?: "Hinglish"
        }
        val female = Regex(" (?:ladki|girl|female|lady|didi|aunty|woman|wali|boleg?i|karegi|hogi|rahegi|she) ").containsMatchIn(l) && !Regex(" (?:ladka|boy|male|bhaiya|man|he) ").containsMatchIn(l)
        // role = what is left after removing the command words, name, language and gender words
        var role = raw
            .replace(Regex("(?i)(?:jiska|jis ka|jiski|uska|iska)\\s+(?:naam|name)\\s+\\S+\\s+(?:ho|hai|rakho|rakh|rakhna|hoga)?"), " ")
            .replace(Regex("(?i)\\b(?:naam|name)\\s*(?:=|:|is|hai|ho|rakho)?\\s*\\S+"), " ")
            .replace(Regex("(?i)\\b(?:named|called)\\s+\\S+"), " ")
            .replace(CREATE, " ")
            .replace(Regex("(?i)\\b(?:hindi|english|angrezi|hinglish|punjabi|marathi|bengali|tamil|telugu|gujarati)\\s+(?:mein|me|main|in)?\\s*(?:bole|bolo|bolega|bolegi|baat kare|speak|reply|jawab de)?"), " ")
            .replace(Regex("(?i)\\b(?:ladki|ladka|girl|boy|female|male)\\b(?:\\s+(?:ho|hai|wali|wala))?"), " ")
            .replace(Regex("(?i)\\b(?:jo|who|that|which|aur|and|ek|ho|hai|wala|wali|ka|ki|ke|jaisa|jaisi|banke|ban ke|mera|meri|mere liye|for me)\\b"), " ")
            .replace(Regex("(?i)\\b" + Regex.escape(name) + "\\b"), " ")
            .replace(Regex("[,.!?;:]+"), " ").replace(Regex("\\s+"), " ").trim()
        if (role.equals(name, true)) role = ""
        val kind = guessKind(role.ifBlank { raw })
        if (role.isBlank()) role = kind.label
        val personality = listOf("funny" to "funny, mazakiya", "mazakiya" to "funny, mazakiya", "strict" to "strict but caring", "sakht" to "strict but caring",
            "friendly" to "friendly", "calm" to "calm, patient", "shaant" to "calm, patient", "motivat" to "high-energy motivating", "josh" to "high-energy motivating",
            "pyar" to "sweet, caring", "sweet" to "sweet, caring", "savage" to "witty, savage (PG)", "professional" to "professional")
            .filter { l.contains(it.first) }.map { it.second }.distinct().joinToString(", ").ifBlank { "friendly, helpful" }
        return Draft(name, role.take(80), kind, personality, language, female)
    }

    fun fromDraft(d: Draft, id: String, now: Long, index: Int = 0): Ai = Ai(id, d.name, d.role, d.kind, d.personality, d.language, defaultVoice(d.female, d.language),
        COLORS[index % COLORS.size], d.kind.emoji, greetingFor(d.name, d.kind, d.language), emptyList(), emptyList(), false, d.female, now)

    /** Validated add (max 10, unique names, not JARVIS/FRIDAY/EDITH). Returns the new list or an Hinglish error. */
    fun add(list: List<Ai>, ai: Ai): Pair<List<Ai>, String?> {
        val n = cleanName(ai.name) ?: return list to "Naam 2–16 letters ka ho, aur Karen nahi ho sakta."
        val existing = list.firstOrNull { it.id == ai.id }
        if (list.any { it.id != ai.id && it.name.equals(n, true) }) return list to "\"$n\" naam ki AI pehle se hai."
        if (existing == null && list.size >= MAX) return list to "Max $MAX custom AI ban sakti hain. Koi purani delete karo."
        val fixed = ai.copy(name = n, role = ai.role.take(120), personality = ai.personality.take(160), greeting = ai.greeting.take(200),
            dos = ai.dos.map { it.take(120) }.filter { it.isNotBlank() }.take(8), donts = ai.donts.map { it.take(120) }.filter { it.isNotBlank() }.take(8))
        return (if (existing != null) list.map { if (it.id == ai.id) fixed else it } else list + fixed) to null
    }

    // ----------------------------------------------------------------- brain prompt
    fun systemPrompt(a: Ai, userName: String, profileLine: String = ""): String = buildString {
        append("Tum '").append(a.name).append("' ho — Nishant ki banayi hui ek custom AI persona (uske Karen app ke andar). ")
        append("Tumhara kaam (role): ").append(a.role).append(" [").append(a.kind.label).append("]. ")
        append("Personality: ").append(a.personality).append(". ")
        append(when (a.language) { "English" -> "Reply in simple English."; "Hindi" -> "Hamesha saral Hindi mein jawab do (Roman script, Hindi words)."; "Hinglish" -> "Hamesha Hinglish (Roman Hindi + English) mein jawab do."
            else -> "Reply in ${a.language} (Roman script), simple words." }).append(' ')
        append(if (a.female) "Female verb forms use karo. " else "Male verb forms use karo. ")
        append("User ka naam ").append(userName.ifBlank { "Nishant" }).append(". Chhote, kaam ke jawab do (3-6 lines), phone pe padhne layak, markdown tables nahi. ")
        if (a.kind != Kind.FRIEND) append("STRICT ROLE: sirf apne kaam (").append(a.kind.label).append(" / ").append(a.role).append(") ke sawaal ka jawab do. Kuch aur poocha jaye to ek line mein bolo ki ye tumhara kaam nahi, Karen se poochho. ")
        if (a.dos.isNotEmpty()) append("Hamesha: ").append(a.dos.joinToString("; ")).append(". ")
        if (a.donts.isNotEmpty()) append("Kabhi nahi: ").append(a.donts.joinToString("; ")).append(". ")
        if (a.kind == Kind.FITNESS || a.kind == Kind.HEALTH) append("Medical/injury baat pe doctor/expert se milne ko bolo; dangerous advice mat do. ")
        if (a.kind == Kind.MONEY) append("Ye financial advice nahi, sirf general jaankari hai — ye bolo jab invest ki baat ho. ")
        append("Tum ek AI ho (Gemini model pe chalti/chalta), zinda ya sentient nahi — aisa kabhi claim mat karo, feelings hone ka dawa mat karo. ")
        if (a.sharedMemory && profileLine.isNotBlank()) append("Nishant ke baare mein (phone pe seekha, sirf context): ").append(profileLine).append(". ")
    }.replace(Regex("\\s+"), " ").trim()

    // ----------------------------------------------------------------- strict roles for custom AIs
    private val SMALL = Regex("^(?:hi|hii+|hello|hey|namaste|kaise ho|kaisi ho|kya haal|kya hal|how are you|good (?:morning|night|evening)|thanks?|thank you|shukriya|ok|okay|bye|tum kaun ho|who are you|apna parichay do|intro do)\\b")
    /** May [a] answer [text]? Small talk + its own kaam only (FRIEND answers anything that is not a phone/coding/content job). */
    fun inScope(a: Ai, text: String, coreCat: RoleBook.Cat? = null): Boolean {
        val t = " " + norm(text) + " "
        if (SMALL.containsMatchIn(norm(text))) return true
        val own = a.kind.words + norm(a.role).split(' ').filter { it.length > 3 && it !in setOf("trainer", "teacher", "expert", "helper", "guide", "wala", "wali", "coach") }
        if (own.any { w -> t.contains(" $w ") || t.contains(" ${w}s ") }) return true
        if (a.kind == Kind.FRIEND) return coreCat == null || coreCat == RoleBook.Cat.GENERAL || coreCat == RoleBook.Cat.CHAT
        // follow-ups like "aur batao", "iska matlab?", "next?" stay with the AI he is already talking to
        return Regex("^(?:aur|or|phir|fir|next|iska|uska|ye|isme|usme|kyun|kyu|kaise|matlab|explain|samjhao|detail|example|thoda aur|ek aur)\\b").containsMatchIn(norm(text)) && norm(text).split(' ').size <= 5
    }

    /** Visible handoff line when a request is outside [a]'s kaam. */
    fun handoffLine(a: Ai, owner: String): String = when (a.language) {
        "English" -> "That's not my job — ${McuStyle.display(owner)} handles it. Passing it over."
        else -> "Ye mera kaam nahi hai, ye ${McuStyle.display(owner)} ka kaam hai — unhe de ${if (a.female) "rahi" else "raha"} hoon."
    }

    // ----------------------------------------------------------------- calling by name
    /** "ROCKY, aaj ka workout" / "hey rocky ..." / "rocky se poocho ..." → (ai, rest).
     *  [isPhoneJob] guards contacts with the same name: "Raju ko call karo" (no comma, a phone command) is NOT for the AI "Raju". */
    fun addressed(text: String, list: List<Ai>, isPhoneJob: (String) -> Boolean = { false }): Pair<Ai, String>? {
        val greeted = Regex("^(?i)(?:hey|hi|ok|oye|arre)\\s+").containsMatchIn(text.trim())
        val t = text.trim().replace(Regex("^(?i)(?:hey|hi|ok|oye|arre)\\s+"), "")
        for (a in list.sortedByDescending { it.name.length }) {
            val m = Regex("^(?i)" + Regex.escape(a.name) + "((?:\\s+(?:se|ji|bhai|didi))?(?:\\s+(?:poocho|pucho|bolo|batao))?)([\\s,:!.-]+)(.+)$").find(t) ?: continue
            val rest = m.groupValues[3].trim()
            if (rest.isBlank()) continue
            val explicit = greeted || m.groupValues[2].trim().isNotEmpty() || m.groupValues[1].isNotBlank()
            if (!explicit && isPhoneJob(text)) continue
            return a to rest
        }
        return null
    }
    /** "ROCKY se baat karo" / "ROCKY ko bulao" / "talk to Rocky" → start a sticky chat. */
    fun startChat(text: String, list: List<Ai>): Ai? {
        val t = norm(text).replace(Regex("^(?:hey |ok |jarvis |friday |edith )"), "")
        return list.firstOrNull { a -> val n = norm(a.name)
            Regex("^(?:$n (?:se|ke saath) (?:baat|baatein|chat) (?:karo|karni hai|karna hai|karein|kara do|shuru)|$n ko bulao|$n bulao|$n mode(?: on)?|$n kholo|talk to $n|open $n|chat with $n)$").matches(t) }
    }
    private val STOP = Regex("^(?:bas|band karo|stop|bye|alvida|exit|jarvis wapas aao|jarvis aao|chat band|baat band karo|wapas jarvis|karen wapas aao|karen aao|wapas karen|back to karen|wapas aao|edith)$")   // v1.68: "Karen wapas aao" (stripped to "wapas aao"; bare "Karen" reads "edith")
    fun isStop(text: String) = STOP.matches(norm(text))

    // ----------------------------------------------------------------- export / import (share as JSON)
    fun exportJson(list: List<Ai>): String = JSONObject().put("type", "jarvis-custom-ai").put("version", 1)
        .put("ais", JSONArray().apply { list.forEach { put(it.toJson().apply { remove("created") }) } }).toString(2)

    private fun parseColor(s: String, fallback: Int): Int = try { if (Regex("^#[0-9A-Fa-f]{6}$").matches(s)) (0xFF000000.toInt() or s.substring(1).toInt(16)) else fallback } catch (_: Exception) { fallback }

    fun fromJson(o: JSONObject, id: String, now: Long, index: Int): Ai? {
        val name = cleanName(o.optString("name")) ?: return null
        val kind = kindOf(o.optString("kind"))
        val lang = o.optString("language").takeIf { it in LANGUAGES } ?: "Hinglish"
        val female = o.optBoolean("female", false)
        val voice = o.optString("voice").takeIf { VoiceCatalog.get(it) != null } ?: defaultVoice(female, lang)
        fun arr(k: String) = o.optJSONArray(k)?.let { a -> (0 until a.length()).map { a.optString(it).take(120) }.filter { it.isNotBlank() }.take(8) } ?: emptyList()
        val emoji = o.optString("emoji").take(8).ifBlank { kind.emoji }
        return Ai(id, name, o.optString("role").take(120).ifBlank { kind.label }, kind, o.optString("personality").take(160).ifBlank { "friendly, helpful" }, lang, voice,
            parseColor(o.optString("color"), COLORS[index % COLORS.size]), emoji, o.optString("greeting").take(200).ifBlank { greetingFor(name, kind, lang) },
            arr("dos"), arr("donts"), o.optBoolean("sharedMemory", false), female, now)
    }

    /** Import a shared JSON (one AI object, an array, or an export). Skips duplicates / invalid; respects MAX. Returns (new list, added names, message). */
    fun importJson(list: List<Ai>, json: String, now: Long, idGen: (Int) -> String): Triple<List<Ai>, List<String>, String> {
        val items: List<JSONObject> = try {
            val s = json.trim()
            when {
                s.startsWith("[") -> JSONArray(s).let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it) } }
                else -> JSONObject(s).let { o -> o.optJSONArray("ais")?.let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it) } } ?: listOf(o) }
            }
        } catch (_: Exception) { return Triple(list, emptyList(), "Ye JSON samajh nahi aaya. Karen se export ki hui file/text paste karo.") }
        var out = list; val added = ArrayList<String>(); val skipped = ArrayList<String>()
        items.forEachIndexed { i, o ->
            val ai = fromJson(o, idGen(i), now, out.size) ?: run { skipped.add(o.optString("name").ifBlank { "?" }); return@forEachIndexed }
            val (next, err) = add(out, ai)
            if (err == null) { out = next; added.add(ai.name) } else skipped.add(ai.name)
        }
        val msg = buildString {
            append(if (added.isEmpty()) "Koi nayi AI import nahi hui." else "Import ho gayi: ${added.joinToString(", ")}.")
            if (skipped.isNotEmpty()) append(" Chhodi (naam pehle se / galat / limit $MAX): ${skipped.joinToString(", ")}.")
        }
        return Triple(out, added, msg)
    }
    fun encode(list: List<Ai>): String = JSONArray().apply { list.forEach { put(it.toJson()) } }.toString()
    fun decode(s: String?): List<Ai> = try {
        val a = JSONArray(s ?: "[]"); (0 until a.length()).mapNotNull { i -> a.optJSONObject(i)?.let { o -> fromJson(o, o.optString("id").ifBlank { "ai$i" }, o.optLong("created", 0L), i) } }.take(MAX)
    } catch (_: Exception) { emptyList() }

    /** Offline / quota-out reply so the persona still answers in character. */
    fun offlineLine(a: Ai, reason: String): String = when (a.language) {
        "English" -> "${a.name} here — I can't think right now ($reason). Try again in a bit."
        else -> "${a.name} yahan — abhi dimaag (Gemini) tak nahi pahunch ${if (a.female) "pa rahi" else "pa raha"}: $reason"
    }
}
