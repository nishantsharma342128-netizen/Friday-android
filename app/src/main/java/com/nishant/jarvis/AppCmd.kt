package com.nishant.jarvis

import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale

/** v1.5: "Spotify / YT Music pe <song> bajao", "Instagram pe reels kholo". */
data class MediaPlay(val app: String, val query: String) : Cmd()
data class AppSection(val app: String, val section: String) : Cmd()

/**
 * v1.5 command pre-processing (pure, unit-tested): Hindi-script recognizer output -> Roman Hinglish keywords, and
 * compound phrasings ("WhatsApp kholke Rahul ko msg bhej de ki …") -> the canonical forms CommandParser routes.
 * Root cause found 2026-10-26: "WhatsApp kholke Rahul ko msg bhej de ki …" parsed as a message to a contact named
 * "kholke rahul ko msg bhej de" (not found), and every Devanagari command fell through to the AI chat (no action).
 */
object AppCmd {
    // longest first; whole words only (Devanagari has no case)
    private val DEV_WORDS = linkedMapOf(
        "व्हाट्सएप" to "whatsapp", "व्हाट्सऐप" to "whatsapp", "वॉट्सऐप" to "whatsapp", "वाट्सएप" to "whatsapp", "व्हाट्सअप" to "whatsapp", "व्हाट्सप्प" to "whatsapp", "वॉट्सएप" to "whatsapp",
        "यूट्यूब" to "youtube", "यूटुब" to "youtube", "यू ट्यूब" to "youtube", "स्पॉटिफाई" to "spotify", "स्पोटिफाई" to "spotify",
        "इंस्टाग्राम" to "instagram", "इन्स्टाग्राम" to "instagram", "इंस्टा" to "insta", "रील्स" to "reels", "रील" to "reel",
        "मैसेज" to "message", "मेसेज" to "message", "मैसेज़" to "message", "संदेश" to "message", "एमएसजी" to "msg",
        "भेज" to "bhej", "भेजो" to "bhejo", "भेज दो" to "bhej do", "भेज दे" to "bhej de", "भेजना" to "bhejna", "भेजिए" to "bhejiye", "भेजें" to "bhejo",
        "खोलकर" to "kholkar", "खोल कर" to "khol kar", "खोलके" to "kholke", "खोल के" to "khol ke", "खोलो" to "kholo", "खोल दो" to "khol do", "खोलें" to "kholo",
        "चलाओ" to "chalao", "चला दो" to "chala do", "चलादो" to "chala do", "लगाओ" to "lagao", "लगा दो" to "laga do", "बजाओ" to "bajao", "बजा दो" to "baja do", "प्ले करो" to "play karo",
        "गाना" to "gana", "गाने" to "gane", "सॉन्ग" to "song", "वीडियो" to "video",
        "बोलो" to "bolo", "बोल दो" to "bol do", "बता दो" to "bata do", "कहो" to "kaho", "कह दो" to "keh do",
        "को" to "ko", "कि" to "ki", "की" to "ki", "पर" to "par", "पे" to "pe", "में" to "mein", "और" to "aur", "का" to "ka", "के" to "ke",
        "मैं" to "main", "मै" to "main", "बजे" to "baje", "आऊंगा" to "aaunga", "आऊँगा" to "aaunga", "आ रहा हूं" to "aa raha hun", "आ रहा हूँ" to "aa raha hun",
        "मम्मी" to "mummy", "पापा" to "papa", "भाई" to "bhai", "दीदी" to "didi",
        // v1.61.1: what a hi-IN recogniser writes for his phone-control words (the letter-by-letter guess gave "sarch" / "taip" / "skreenshot")
        "जार्विस" to "jarvis", "जारविस" to "jarvis", "जर्विस" to "jarvis", "फ्राइडे" to "friday", "एडिथ" to "edith", "सर्च" to "search", "सर्च बार" to "search bar", "टैप" to "tap",
        "टेप" to "tap", "क्लिक" to "click", "प्रेस" to "press", "दबाओ" to "dabao", "दबा दो" to "daba do", "स्क्रीनशॉट" to "screenshot", "स्क्रीन शॉट" to "screenshot", "स्क्रॉल" to "scroll",
        "टाइप" to "type", "बटन" to "button", "ओपन" to "open", "क्लोज़" to "close", "क्लोज" to "close", "बैक" to "back", "होम" to "home", "वापस" to "wapas",
        "पीछे" to "peeche", "नीचे" to "neeche", "ऊपर" to "upar", "आगे" to "aage", "ऑन" to "on", "ऑफ" to "off", "ऑफ़" to "off", "कर दो" to "kar do",
        "करदो" to "kardo", "कर दे" to "kar de", "करें" to "karo", "कीजिए" to "kijiye", "लो" to "lo", "ले लो" to "le lo", "लेलो" to "lelo", "फिर" to "phir",
        "उसके बाद" to "uske baad", "इसके बाद" to "iske baad", "पहले" to "pehle", "बढ़ा दो" to "badha do", "घटाओ" to "ghatao", "ज़्यादा" to "zyada", "ज्यादा" to "zyada", "फुल" to "full",
        "ढूंढो" to "dhundho", "ढूँढो" to "dhundho", "जाओ" to "jao", "फ्लैशलाइट" to "flashlight", "वॉल्यूम" to "volume", "वॉल्युम" to "volume", "वाई फाई" to "wifi", "हॉटस्पॉट" to "hotspot",
        "लोकेशन" to "location", "नोटिफिकेशन" to "notification", "सेटिंग्स" to "settings", "सेटिंग" to "settings", "फ़ोटो" to "photo", "गैलरी" to "gallery", "फोन" to "phone", "फ़ोन" to "phone",
        "कॉन्टैक्ट" to "contact", "गूगल" to "google", "क्रोम" to "chrome", "प्ले स्टोर" to "play store", "जीमेल" to "gmail", "मैप्स" to "maps", "मैप" to "map", "कैलकुलेटर" to "calculator",
        "घड़ी" to "clock", "फेसबुक" to "facebook", "स्नैपचैट" to "snapchat", "टेलीग्राम" to "telegram", "ट्विटर" to "twitter", "अमेज़न" to "amazon", "अमेजन" to "amazon", "फ्लिपकार्ट" to "flipkart",
        "नेटफ्लिक्स" to "netflix", "शॉर्ट्स" to "shorts", "सब्सक्राइब" to "subscribe", "लाइक" to "like", "कमेंट" to "comment", "प्रोफाइल" to "profile", "चैट" to "chat", "स्टेटस" to "status",
        "सेंड" to "send", "प्ले" to "play", "पॉज़" to "pause", "पॉज" to "pause", "नेक्स्ट" to "next", "म्यूजिक" to "music", "म्यूज़िक" to "music", "डाउनलोड" to "download",
        "पेज" to "page",
        // v1.61.3 (audit rows 2, 16, 22, 26, 29, 50, 58): lock / mobile data / DND / silent … were spelled letter-by-letter ("lok karo" → a CALL, "mobaail daataa")
        "लॉक" to "lock", "लोक" to "lock", "अनलॉक" to "unlock", "मोबाइल" to "mobile", "मोबाईल" to "mobile", "डाटा" to "data", "डेटा" to "data", "इंटरनेट" to "internet",
        "डीएनडी" to "dnd", "डू नॉट डिस्टर्ब" to "do not disturb", "डिस्टर्ब" to "disturb", "ब्लूटूथ" to "bluetooth", "वाईफाई" to "wifi", "वाई-फाई" to "wifi", "वायफाय" to "wifi",
        "एयरप्लेन" to "airplane", "एरोप्लेन" to "aeroplane", "फ्लाइट" to "flight", "मोड" to "mode", "साइलेंट" to "silent", "सायलेंट" to "silent", "वाइब्रेट" to "vibrate",
        "वाइब्रेशन" to "vibration", "रिंगर" to "ringer", "नॉर्मल" to "normal", "सेल्फी" to "selfie", "फोटो" to "photo", "खींचो" to "khincho", "खींच लो" to "khinch lo", "कैमरा" to "camera",
        "इन्फो" to "info", "इंफो" to "info", "इनफार्मेशन" to "information", "बताओ" to "batao", "एसएमएस" to "sms", "चालू" to "chalu", "बंद" to "band", "खोलिए" to "kholiye",
        "खोलिये" to "kholiye", "खोलना" to "kholna", "स्टार्ट" to "start", "बिज़नेस" to "business", "बिजनेस" to "business", "ऐप" to "app", "एप" to "app", "एप्प" to "app",
        "ऑटो रोटेट" to "auto rotate", "रोटेट" to "rotate", "बैटरी सेवर" to "battery saver", "पावर सेविंग" to "power saving", "बैटरी" to "battery", "स्क्रीन" to "screen",
        "हेलो" to "hello", "हैलो" to "hello", "हाय" to "hi", "वीडियो कॉल" to "video call", "कॉल" to "call", "शेड्यूल" to "schedule", "हटाओ" to "hatao", "मेरा" to "mera",
        "रिज्यूम" to "resume", "रोको" to "roko", "म्यूट" to "mute", "पेज पे" to "page pe",
        // v1.62 (voice audit §5: 17/35 Devanagari phrases worked): places, trip words and the loanwords the letter-by-letter guess misspells
        "गोवा" to "goa", "जयपुर" to "jaipur", "दिल्ली" to "delhi", "मनाली" to "manali", "उदयपुर" to "udaipur", "शिमला" to "shimla", "मुंबई" to "mumbai", "आगरा" to "agra",
        "ऋषिकेश" to "rishikesh", "केदारनाथ" to "kedarnath", "लद्दाख" to "ladakh", "लेह" to "leh", "नैनीताल" to "nainital", "मसूरी" to "mussoorie", "जैसलमेर" to "jaisalmer",
        "ट्रिप" to "trip", "टूर" to "tour", "यात्रा" to "yatra", "सफर" to "safar", "सफ़र" to "safar", "प्लान" to "plan", "प्लानर" to "planner", "रास्ता" to "rasta", "रास्ते" to "raste",
        "जाना" to "jana", "जाना है" to "jana hai", "घूमने" to "ghumne", "घूमना" to "ghumna", "चलना" to "chalna", "दिन" to "din", "बाइक" to "bike", "कार" to "car", "गाड़ी" to "gaadi",
        "नक्शा" to "naksha", "नक्शे" to "naksha", "3डी" to "3d", "थ्रीडी" to "3d", "थ्री डी" to "3d",
        "आइडिया" to "idea", "आईडिया" to "idea", "डिज़ाइन" to "design", "डिजाइन" to "design", "क्यू" to "queue", "सेव" to "save", "गेम" to "game", "कोड" to "code", "स्टूडियो" to "studio",
        "थंबनेल" to "thumbnail", "चैनल" to "channel", "रिपोर्ट" to "report", "वेबसाइट" to "website", "ऑटोपायलट" to "autopilot", "ऑटो पायलट" to "autopilot", "पीडीएफ" to "pdf",
        "कार्टून" to "cartoon", "मॉडल" to "model", "सेल्फ" to "self", "चेक" to "check", "ट्रांसलेट" to "translate", "थैंक यू" to "thank you", "पैक" to "pack", "स्क्रिप्ट" to "script",
        "पोस्ट" to "post", "फॉलोअर" to "follower", "रोबोट" to "robot", "लाइन" to "line", "पुराने" to "purane", "पुरानी" to "purani", "एडिट" to "edit", "ड्रॉअर" to "drawer",
        "फेसलेस" to "faceless", "सिक्योरिटी" to "security", "हैकर" to "hacker", "टूल्स" to "tools", "टूल" to "tool", "हब" to "hub", "लैब" to "lab", "रील्स" to "reels",
        "बैकग्राउंड" to "background", "वॉलपेपर" to "wallpaper", "ब्राउज़र" to "browser", "ब्राउजर" to "browser", "रिमाइंडर" to "reminder", "अलार्म" to "alarm", "टाइमर" to "timer",
        "मीटिंग" to "meeting", "नोट" to "note", "नोट्स" to "notes", "फाइल" to "file", "फ़ाइल" to "file", "गुणा" to "guna"
    )

    /** v1.62: the app's own command words (tool keys/examples, home screens, places) — a misspelled transliteration snaps to one of these. */
    private val VOCAB: Map<String, List<String>> by lazy {
        val words = HashSet<String>()
        fun addAll(s: String) = Regex("[a-z][a-z]{2,}").findAll(s.lowercase(Locale.ROOT)).forEach { words.add(it.value) }
        try { HfTools.ALL.forEach { t -> t.keys.forEach(::addAll); t.examples.forEach(::addAll); addAll(t.id.replace('_', ' ')) } } catch (_: Throwable) {}
        try { HomeRegistry.ALL.forEach { d -> d.keys.forEach(::addAll); addAll(d.title) } } catch (_: Throwable) {}
        try { EarthIntent.PLACES.forEach(::addAll) } catch (_: Throwable) {}
        (DEV_WORDS.values + (try { HfText.DEV.values } catch (_: Throwable) { emptyList() })).forEach(::addAll)
        words.filter { it.length >= 3 }.groupBy { skeleton(it) }
    }
    /** Consonant skeleton: vowels/y/h-aspiration dropped, look-alike sounds merged (ph=f, v=w, c/q=k, z=j, n before b/p = m), doubles collapsed. */
    fun skeleton(w0: String): String {
        var w = w0.lowercase(Locale.ROOT).replace("ph", "f").replace("ck", "k").replace("ch", "C").replace("sh", "s").replace("th", "T").replace("dh", "D")
            .replace("kh", "K").replace("gh", "G").replace("bh", "b").replace(Regex("n(?=[bp])"), "m")
        w = w.map { c -> when (c) { 'v' -> 'w'; 'c', 'q' -> 'k'; 'z' -> 'j'; 'x' -> 'k'; else -> c } }.joinToString("")
        w = w.replace(Regex("[aeiouyh]"), "")
        return w.replace(Regex("(.)\\1+"), "$1")
    }
    private fun vowelFold(w: String) = w.replace("aa", "a").replace("ee", "i").replace("ii", "i").replace("oo", "u").replace("uu", "u")
    private fun dist(a: String, b: String): Int {
        val d = IntArray(b.length + 1) { it }
        for (i in 1..a.length) { var prev = d[0]; d[0] = i
            for (j in 1..b.length) { val t = d[j]; d[j] = minOf(d[j] + 1, d[j - 1] + 1, prev + if (a[i - 1] == b[j - 1]) 0 else 1); prev = t } }
        return d[b.length]
    }
    /** One transliterated word → the app's own spelling when the sounds match ("plaan" → plan, "thnbanel" → thumbnail, "vebsaait" → website). */
    fun snapWord(w: String): String {
        if (w.length < 4 || !w.all { it in 'a'..'z' } || w in KEEP) return w
        val sk = skeleton(w)
        val list = VOCAB[sk]
        if (list != null && w in list) return w
        if (list == null || sk.length < 2) return w
        val folded = vowelFold(w)
        val best = list.minByOrNull { dist(folded, it) } ?: return w
        val d = dist(folded, best)
        if (best.length < w.length - 1) return w          // "aapka" must not become "apk"
        return if ((sk.length >= 3 && d <= maxOf(3, (best.length * 0.6).toInt())) || d <= 1) best else w
    }
    /** Everyday Hindi words that are already right — never snapped to an app word. */
    private val KEEP = setOf("aapka", "aapki", "aapke", "apka", "apki", "apke", "apna", "apni", "apne", "mera", "meri", "mere", "tera", "teri", "tere",
        "tumhara", "tumhari", "tumhare", "hamara", "hamari", "humara", "kaise", "kaisa", "kaisi", "kitna", "kitne", "kitni", "yahan", "wahan", "abhi", "pehle",
        "wala", "wali", "wale", "karna", "karo", "kholo", "dikhao", "batao", "chehra", "shakal", "surat", "chalao", "banao", "bhejo", "sunao", "lagao", "hatao",
        "badlo", "jaana", "jana", "chahiye", "kuch", "sabse", "bahut", "accha", "achha", "theek", "nahi", "haan", "zara", "please", "kripya", "dobara", "phir")

    /**
     * v1.61.1: ONE normaliser for a spoken command (hi-IN recogniser / mixed script / recogniser punctuation) → the Hinglish the router
     * already understands when typed: "यूट्यूब खोलो और सर्च पे टैप करो" → "youtube kholo aur search pe tap karo". Pure.
     * [voice] also drops the recogniser's sentence punctuation ("YouTube kholo, aur Search pe tap karo." keeps its comma as a step break).
     */
    fun voiceText(raw: String, voice: Boolean = true): String {
        var t = devToRoman(raw)
        if (voice) t = t.replace(Regex("[!?¿¡।॥\u201C\u201D\"]"), " ").replace(Regex("(?<![0-9])\\.(?![0-9])"), " ").replace(Regex("\\s*,\\s*"), ", ").replace(Regex("^[,\\s]+|[,\\s]+$"), "")
        return t.replace(Regex("\\s+"), " ").trim()
    }

    private fun devToRoman(raw: String): String {
        if (!TextUtil.hasDevanagari(raw)) return raw
        var t = " " + raw.replace("।", " ").replace(",", " , ") + " "
        for ((d, r) in (HfText.DEV + DEV_WORDS).entries.sortedByDescending { it.key.length }) {   // v1.61.1: + the v1.45 hands-free word table (one normaliser)
            t = t.replace(Regex("(?<=\\s)" + Regex.escape(d) + "(?=\\s)"), r)
        }
        // v1.62: transliterate word by word; only the guessed (Devanagari) words are snapped to the app's own vocabulary
        return t.split(Regex("\\s+")).filter { it.isNotEmpty() }.joinToString(" ") { w ->
            if (TextUtil.hasDevanagari(w)) TextUtil.transliterate(w).trim().split(" ").joinToString(" ") { snapWord(it.lowercase(Locale.ROOT)) } else w
        }.replace(Regex("\\s+"), " ").trim()
    }

    private const val WA = "(?:whatsapp|whats app|watsapp|whatsap|wp|wa)"
    private const val OPEN = "(?:kholke|khol ke|kholkar|khol kar|kholo aur|khol do aur|kholo phir|open karke|open kar ke|open karo aur|open kar|open|kholo|khol)"
    private val COMPOUND_WA = Regex("^(?:(?:pehle|zara|jaldi)\\s+)?$WA\\s+$OPEN\\s+(?:(?:aur|and|phir|then)\\s+)?(.+)$")
    private val EN_OPEN_WA = Regex("^open\\s+$WA\\s+(?:and|then)\\s+(.+)$")
    private val WA_PE_X_KO = Regex("^$WA\\s+(?:pe|par|pr|on|mein|me)\\s+(.+?)\\s+ko\\s+(.+)$")
    private val MSG_LIKE = Regex("\\b(?:msg|message|massage|mesej|text|bhej|bhejo|bhejna|send|bolo|bol do|bata do|keh do|kaho|likh|whatsapp)\\b")

    /** Canonical command text, or the input unchanged. */
    fun preNormalize(raw: String): String {
        var t = devToRoman(raw).trim()
        val low = t.lowercase(Locale.ROOT).replace(Regex("[,!?।]"), " ").replace(Regex("\\s+"), " ").trim()
        var s = low
        // strip the wake name in front so "jarvis whatsapp kholke …" is handled too
        val words = s.split(" ")
        if (words.size > 1 && WakeWord.strongName(words[0]) != null && words[0] != "friday") s = words.drop(1).joinToString(" ")
        COMPOUND_WA.matchEntire(s)?.let { m ->
            val rest = m.groupValues[1].trim()
            if (MSG_LIKE.containsMatchIn(rest) && Regex("\\bko\\b|\\bto\\b").containsMatchIn(rest)) return canonicalWa(rest)
        }
        EN_OPEN_WA.matchEntire(s)?.let { m -> val rest = m.groupValues[1]; if (MSG_LIKE.containsMatchIn(rest)) return "$rest on whatsapp".replace(" on whatsapp on whatsapp", " on whatsapp") }
        WA_PE_X_KO.matchEntire(s)?.let { m -> return canonicalWa(m.groupValues[1] + " ko " + m.groupValues[2]) }
        return if (t != raw.trim()) low else raw
    }

    /** "rahul ko msg bhej de ki X" -> "rahul ko whatsapp pe message bhejo ki X". */
    fun canonicalWa(rest: String): String {
        val m = Regex("^(.+?)\\s+ko\\s+(?:$WA\\s+(?:pe|par)\\s+)?(?:(?:ek|ye|yeh)\\s+)?(?:msg|message|massage|mesej|text|$WA)?\\s*(?:bhej(?:o|do|de|na|dena|dijiye|iye)?|bhej\\s+(?:do|de|dena)|send\\s+kar(?:o|do|de)?|kar(?:o|do|de)|bol(?:o|do|de|na)?|bol\\s+(?:do|de)|bata\\s+(?:do|de)|batao|keh\\s+(?:do|de)|kaho|likh(?:o|do|de)?)?(?:\\s+(?:do|de|dena))?(?:\\s+(?:ki|ke|that|saying|:))?\\s*(.*)$").matchEntire(rest.trim())
            ?: return rest
        val name = m.groupValues[1].trim()
        // v1.61.3 (audit row 8): "rahul ko hi bhejo" — the send verb is the command, not part of the message
        val msg = stripSendVerb(m.groupValues[2].trim())
        return if (msg.isBlank()) "$name ko whatsapp pe message bhejo" else "$name ko whatsapp pe message bhejo ki $msg"
    }

    /** v1.61.3: "hi bhejo" → "hi", "hello bolo" → "hello" (a trailing send / say verb is never message text). */
    fun stripSendVerb(m: String): String = m.replace(Regex("(?:\\s+|^)(?:bhej(?:o|do|de|na|dena|iye|dijiye)?|bhej\\s+(?:do|de|dena|dijiye)|send(?:\\s+kar(?:o|do|de)?)?|bol(?:o|do|de)?|bol\\s+(?:do|de)|kaho|keh\\s+do|bata\\s+do)(?:\\s+(?:do|de|dena|na))?$"), "").trim()

    private const val PLAY = "(?:chalao|chala do|chalado|chala de|chalana|lagao|laga do|lagado|bajao|baja do|bajado|play karo|play kar do|play|sunao|suna do)"

    /** Spotify / YT Music / Instagram sections (YouTube itself stays in CommandParser). */
    fun parse(raw: String): Cmd? {
        val t = TextUtil.normalize(raw)
        Regex("^(?:spotify)\\s+(?:pe|par|on|mein|me)\\s+(.+?)\\s+$PLAY$").matchEntire(t)?.let { return MediaPlay("spotify", it.groupValues[1].removeSuffix(" song").removeSuffix(" gana").trim()) }
        Regex("^(?:play\\s+)?(.+?)\\s+(?:on|in)\\s+spotify$").matchEntire(t)?.let { return MediaPlay("spotify", it.groupValues[1]) }
        Regex("^(?:youtube music|yt music|you tube music|yt musik)\\s+(?:pe|par|on|mein|me)\\s+(.+?)\\s+$PLAY$").matchEntire(t)?.let { return MediaPlay("ytmusic", it.groupValues[1].removeSuffix(" song").removeSuffix(" gana").trim()) }
        Regex("^(?:play\\s+)?(.+?)\\s+(?:on|in)\\s+(?:youtube music|yt music)$").matchEntire(t)?.let { return MediaPlay("ytmusic", it.groupValues[1]) }
        Regex("^(?:instagram|insta|ig)\\s+(?:pe|par|on|mein|me|ki|ka|ke)?\\s*(reels?|feed|messages?|dm|dms|search|explore|profile|stories|story)\\s*(?:kholo|khol do|kholdo|dikhao|chalao|open karo|open|dekho|dekhna hai)?$").matchEntire(t)?.let {
            val sec = it.groupValues[1].let { s -> when { s.startsWith("reel") -> "reels"; s.startsWith("mess") || s.startsWith("dm") -> "inbox"; s.startsWith("stor") -> "feed"; else -> s } }
            return AppSection("instagram", sec)
        }
        Regex("^(?:open\\s+)?(?:instagram|insta)\\s+(reels?)$").matchEntire(t)?.let { return AppSection("instagram", "reels") }
        return null
    }

    /** First real video (not an ad / Shorts shelf) on a YouTube search page; null if none. Pure. */
    fun firstVideoId(html: String): String? =
        Regex("\"videoRenderer\":\\{\"videoId\":\"([\\w-]{11})\"").find(html)?.groupValues?.get(1)

    fun searchUrl(q: String) = "https://www.youtube.com/results?search_query=" + URLEncoder.encode(q, "UTF-8") + "&hl=en"
    fun watchUrl(id: String) = "https://www.youtube.com/watch?v=$id"
    fun ytMusicUrl(id: String) = "https://music.youtube.com/watch?v=$id"
    fun spotifySearchUri(q: String) = "spotify:search:" + URLEncoder.encode(q, "UTF-8").replace("+", "%20")

    /** Network: resolves the first result's id (desktop page carries ytInitialData). Call off the main thread. */
    fun resolveFirstVideo(q: String): String? = try {
        val c = URL(searchUrl(q)).openConnection() as HttpURLConnection
        c.connectTimeout = 6000; c.readTimeout = 8000
        c.setRequestProperty("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0 Safari/537.36")
        c.setRequestProperty("Accept-Language", "en-IN,en;q=0.9,hi;q=0.8")
        c.setRequestProperty("Cookie", "CONSENT=YES+1")
        try { if (c.responseCode in 200..299) firstVideoId(c.inputStream.bufferedReader().use { it.readText() }) else null } finally { c.disconnect() }
    } catch (_: Exception) { null }
}


/** v1.5 actions for [MediaPlay] / [AppSection] / YouTube play. Never silent: every path speaks what happened. */
object AppActions {
    private const val YT = "com.google.android.youtube"
    private const val YTM = "com.google.android.apps.youtube.music"
    private const val SPOTIFY = "com.spotify.music"
    private const val IG = "com.instagram.android"

    private fun say(s: String) = Assistant.say(s)
    private fun view(url: String, pkg: String? = null) = android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(url)).also { if (pkg != null) it.setPackage(pkg) }
    private fun installed(pkg: String) = try { Assistant.app.packageManager.getPackageInfo(pkg, 0); true } catch (_: Exception) { false }

    fun youtube(q: String) {
        Assistant.thinking(true)
        Assistant.io.execute {
            val id = AppCmd.resolveFirstVideo(q)
            Assistant.post {
                Assistant.thinking(false)
                if (id != null && (Actions.launch(view(AppCmd.watchUrl(id), YT)) || Actions.launch(view(AppCmd.watchUrl(id))))) {
                    say("YouTube pe $q chala diya.")
                } else {
                    // offline / page changed: open the search and let Screen Control tap the first video
                    val a11y = JarvisAccessibilityService.instance
                    if (a11y != null) JarvisAccessibilityService.armYouTubeFirstResult()
                    Actions.youtubeSearchOnly(q)
                }
            }
        }
    }

    fun mediaPlay(c: MediaPlay) {
        when (c.app) {
            "spotify" -> {
                if (!installed(SPOTIFY)) { say("Spotify phone mein nahi mila, YouTube pe chala deta hoon."); youtube(c.query); return }
                if (Actions.launch(view(AppCmd.spotifySearchUri(c.query), SPOTIFY))) say("Spotify pe ${c.query} search kar diya, pehla gaana tap karo.")
                else say("Spotify khul nahi paya.")
            }
            else -> {   // YT Music: play the first match directly
                Assistant.io.execute {
                    val id = AppCmd.resolveFirstVideo(c.query + " song")
                    Assistant.post {
                        val ok = if (id != null) (installed(YTM) && Actions.launch(view(AppCmd.ytMusicUrl(id), YTM))) || Actions.launch(view(AppCmd.watchUrl(id), YT))
                                 else Actions.launch(view("https://music.youtube.com/search?q=" + java.net.URLEncoder.encode(c.query, "UTF-8"), if (installed(YTM)) YTM else null))
                        say(if (ok) "${c.query} chala diya." else "YouTube Music khul nahi paya.")
                    }
                }
            }
        }
    }

    fun section(c: AppSection) {
        if (c.app == "instagram") {
            val url = when (c.section) { "reels" -> "https://www.instagram.com/reels/"; "inbox" -> "https://www.instagram.com/direct/inbox/"; "explore", "search" -> "https://www.instagram.com/explore/"; else -> "https://www.instagram.com/" }
            val ok = (installed(IG) && Actions.launch(view(url, IG))) || Actions.launch(view(url))
            say(if (ok) "Instagram ${if (c.section == "reels") "reels" else c.section} khol diya." else "Instagram khul nahi paya.")
        }
    }
}
