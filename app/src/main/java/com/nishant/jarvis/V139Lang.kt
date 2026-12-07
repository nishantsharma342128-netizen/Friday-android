package com.nishant.jarvis

import java.util.Locale

/**
 * v1.39 "Bhasha" — 30+ languages (Nishant, Oct 31 6:20 AM: "kam se kam 30 language supported ho, kisi bhi language mai baat kar sake").
 * Pure Kotlin (unit-tested in V139Test): the language registry, the switch phrases ("Jarvis Tamil mein baat karo", "speak in Spanish",
 * "हिंदी में बोलो", "habla español"…), an offline script/word detector (Auto mode; ML Kit language-id refines it on the phone), the reply
 * instruction for Gemini, the voice plan (free neural voice → phone voice → honest note) and an offline word list that turns core commands
 * said in other languages into the Hinglish commands the old parser already knows. The wake word stays "Jarvis".
 */
data class Lang(
    val code: String,          // BCP-47 primary tag ("ta", "es"); "hinglish" / "auto" are special
    val name: String,          // English name
    val native: String,        // own-script name
    val hinglishName: String,  // what the picker / Hinglish replies call it
    val speech: String,        // SpeechRecognizer EXTRA_LANGUAGE (BCP-47 with region)
    val tts: String,           // phone TTS locale (BCP-47)
    val voice: String?,        // free neural voice (null = phone voice only)
    val script: String,        // script name told to Gemini
    val ok: String,            // spoken confirmation in that language
    val aliases: List<String>, // how people name it (Roman + native forms, lowercase)
    val translateOk: Boolean = true
) {
    val isSpecial get() = code == "hinglish" || code == "auto"
    fun locale(): Locale = Locale.forLanguageTag(tts)
}

object Langs {
    const val HINGLISH = "hinglish"
    const val AUTO = "auto"

    val ALL: List<Lang> = listOf(
        Lang(HINGLISH, "Hinglish", "Hinglish", "Hinglish (default)", "en-IN", "hi-IN", null, "Roman (Latin)", "Theek hai Boss, ab Hinglish mein baat karte hain.",
            listOf("hinglish", "normal", "pehle jaisa", "pehle jaisi", "default")),
        Lang(AUTO, "Auto", "Auto", "Auto (jis bhasha mein bolo)", "en-IN", "hi-IN", null, "same as the user", "Auto mode on. Jis bhasha mein bologe, usi mein jawab dunga.",
            listOf("auto", "automatic", "apne aap", "khud se", "any language", "kisi bhi bhasha", "kisi bhi language")),
        Lang("hi", "Hindi", "हिन्दी", "Hindi", "hi-IN", "hi-IN", "hi-IN-MadhurNeural", "Devanagari", "ठीक है बॉस, अब मैं हिंदी में बात करूँगा।",
            listOf("hindi", "हिंदी", "हिन्दी", "हिंदीमें", "shuddh hindi")),
        Lang("en", "English", "English", "English", "en-IN", "en-IN", null, "Latin", "Sure Boss, I'll speak English from now on.",
            listOf("english", "angrezi", "angreji", "इंग्लिश", "अंग्रेजी", "अंग्रेज़ी", "inglés", "ingles", "anglais", "englisch")),
        Lang("bn", "Bengali", "বাংলা", "Bangla", "bn-IN", "bn-IN", "bn-IN-BashkarNeural", "Bengali", "ঠিক আছে বস, এখন থেকে আমি বাংলায় কথা বলব।",
            listOf("bengali", "bangla", "bangali", "bengoli", "বাংলা", "বাংলায়", "बंगाली", "बांग्ला")),
        Lang("ta", "Tamil", "தமிழ்", "Tamil", "ta-IN", "ta-IN", "ta-IN-ValluvarNeural", "Tamil", "சரி பாஸ், இனி நான் தமிழில் பேசுவேன்.",
            listOf("tamil", "tamizh", "thamizh", "தமிழ்", "தமிழில்", "तमिल")),
        Lang("te", "Telugu", "తెలుగు", "Telugu", "te-IN", "te-IN", "te-IN-MohanNeural", "Telugu", "సరే బాస్, ఇకపై నేను తెలుగులో మాట్లాడతాను.",
            listOf("telugu", "telgu", "తెలుగు", "తెలుగులో", "तेलुगु")),
        Lang("mr", "Marathi", "मराठी", "Marathi", "mr-IN", "mr-IN", "mr-IN-ManoharNeural", "Devanagari", "ठीक आहे बॉस, आता मी मराठीत बोलेन.",
            listOf("marathi", "मराठी", "मराठीत", "मराठीमध्ये")),
        Lang("gu", "Gujarati", "ગુજરાતી", "Gujarati", "gu-IN", "gu-IN", "gu-IN-NiranjanNeural", "Gujarati", "બરાબર બોસ, હવે હું ગુજરાતીમાં વાત કરીશ.",
            listOf("gujarati", "gujrati", "ગુજરાતી", "ગુજરાતીમાં", "गुजराती")),
        Lang("kn", "Kannada", "ಕನ್ನಡ", "Kannada", "kn-IN", "kn-IN", "kn-IN-GaganNeural", "Kannada", "ಸರಿ ಬಾಸ್, ಇನ್ನು ಮುಂದೆ ನಾನು ಕನ್ನಡದಲ್ಲಿ ಮಾತನಾಡುತ್ತೇನೆ.",
            listOf("kannada", "kanada", "ಕನ್ನಡ", "ಕನ್ನಡದಲ್ಲಿ", "कन्नड़")),
        Lang("ml", "Malayalam", "മലയാളം", "Malayalam", "ml-IN", "ml-IN", "ml-IN-MidhunNeural", "Malayalam", "ശരി ബോസ്, ഇനി ഞാൻ മലയാളത്തിൽ സംസാരിക്കാം.",
            listOf("malayalam", "malyalam", "മലയാളം", "മലയാളത്തിൽ", "मलयालम")),
        Lang("pa", "Punjabi", "ਪੰਜਾਬੀ", "Punjabi", "pa-IN", "pa-IN", null, "Gurmukhi", "ਠੀਕ ਹੈ ਬੌਸ, ਹੁਣ ਮੈਂ ਪੰਜਾਬੀ ਵਿੱਚ ਗੱਲ ਕਰਾਂਗਾ।",
            listOf("punjabi", "panjabi", "ਪੰਜਾਬੀ", "पंजाबी")),
        Lang("or", "Odia", "ଓଡ଼ିଆ", "Odia", "or-IN", "or-IN", null, "Odia", "ଠିକ ଅଛି ବସ୍, ଏବେ ମୁଁ ଓଡ଼ିଆରେ କଥା ହେବି।",
            listOf("odia", "oriya", "ଓଡ଼ିଆ", "ଓଡିଆ", "उड़िया", "ओड़िया"), translateOk = false),
        Lang("ur", "Urdu", "اردو", "Urdu", "ur-IN", "ur-IN", "ur-IN-SalmanNeural", "Urdu (Nastaliq/Arabic)", "ٹھیک ہے باس، اب میں اردو میں بات کروں گا۔",
            listOf("urdu", "اردو", "उर्दू")),
        Lang("as", "Assamese", "অসমীয়া", "Assamese", "as-IN", "as-IN", null, "Bengali-Assamese", "ঠিক আছে বছ, এতিয়াৰ পৰা মই অসমীয়াত কথা ক'ম।",
            listOf("assamese", "asamiya", "axomiya", "অসমীয়া", "असमिया"), translateOk = false),
        Lang("ne", "Nepali", "नेपाली", "Nepali", "ne-NP", "ne-NP", "ne-NP-SagarNeural", "Devanagari", "हुन्छ बस, अब म नेपालीमा कुरा गर्छु।",
            listOf("nepali", "नेपाली", "नेपालीमा")),
        Lang("ar", "Arabic", "العربية", "Arabic", "ar-SA", "ar-SA", "ar-SA-HamedNeural", "Arabic", "حسنًا يا رئيس، سأتحدث بالعربية من الآن.",
            listOf("arabic", "arbi", "arabi", "العربية", "بالعربية", "عربي", "अरबी")),
        Lang("es", "Spanish", "Español", "Spanish", "es-ES", "es-ES", "es-ES-AlvaroNeural", "Latin", "Claro, jefe. Ahora hablaré en español.",
            listOf("spanish", "español", "espanol", "castellano", "स्पेनिश", "spenish")),
        Lang("fr", "French", "Français", "French", "fr-FR", "fr-FR", "fr-FR-HenriNeural", "Latin", "D'accord, patron. Je parle français maintenant.",
            listOf("french", "français", "francais", "फ्रेंच", "फ्रेंच")),
        Lang("de", "German", "Deutsch", "German", "de-DE", "de-DE", "de-DE-ConradNeural", "Latin", "Alles klar, Chef. Ab jetzt spreche ich Deutsch.",
            listOf("german", "deutsch", "जर्मन")),
        Lang("pt", "Portuguese", "Português", "Portuguese", "pt-BR", "pt-BR", "pt-BR-AntonioNeural", "Latin", "Certo, chefe. Agora vou falar em português.",
            listOf("portuguese", "português", "portugues", "पुर्तगाली")),
        Lang("ru", "Russian", "Русский", "Russian", "ru-RU", "ru-RU", "ru-RU-DmitryNeural", "Cyrillic", "Хорошо, босс. Теперь я говорю по-русски.",
            listOf("russian", "русский", "по-русски", "рус", "रूसी", "rusi")),
        Lang("ja", "Japanese", "日本語", "Japanese", "ja-JP", "ja-JP", "ja-JP-KeitaNeural", "Japanese (kana + kanji)", "わかりました、ボス。これから日本語で話します。",
            listOf("japanese", "japani", "日本語", "にほんご", "जापानी")),
        Lang("ko", "Korean", "한국어", "Korean", "ko-KR", "ko-KR", "ko-KR-InJoonNeural", "Hangul", "알겠습니다, 보스. 이제 한국어로 말할게요.",
            listOf("korean", "koriyan", "한국어", "한국말", "कोरियन")),
        Lang("zh", "Chinese", "中文", "Chinese", "zh-CN", "zh-CN", "zh-CN-YunxiNeural", "Simplified Chinese", "好的，老板。我现在用中文说话。",
            listOf("chinese", "mandarin", "chini", "中文", "汉语", "普通话", "चीनी")),
        Lang("id", "Indonesian", "Bahasa Indonesia", "Indonesian", "id-ID", "id-ID", "id-ID-ArdiNeural", "Latin", "Baik, bos. Sekarang saya bicara bahasa Indonesia.",
            listOf("indonesian", "bahasa indonesia", "indonesia")),
        Lang("tr", "Turkish", "Türkçe", "Turkish", "tr-TR", "tr-TR", "tr-TR-AhmetNeural", "Latin", "Tamam patron, artık Türkçe konuşuyorum.",
            listOf("turkish", "türkçe", "turkce", "तुर्की")),
        Lang("it", "Italian", "Italiano", "Italian", "it-IT", "it-IT", "it-IT-DiegoNeural", "Latin", "Va bene, capo. Ora parlo italiano.",
            listOf("italian", "italiano", "इटालियन")),
        Lang("th", "Thai", "ไทย", "Thai", "th-TH", "th-TH", "th-TH-NiwatNeural", "Thai", "ได้เลยครับบอส ต่อไปนี้ผมจะพูดภาษาไทย",
            listOf("thai", "ไทย", "ภาษาไทย", "थाई")),
        Lang("vi", "Vietnamese", "Tiếng Việt", "Vietnamese", "vi-VN", "vi-VN", "vi-VN-NamMinhNeural", "Latin (Vietnamese)", "Vâng sếp, bây giờ tôi sẽ nói tiếng Việt.",
            listOf("vietnamese", "tiếng việt", "tieng viet")),
        Lang("fa", "Persian", "فارسی", "Persian (Farsi)", "fa-IR", "fa-IR", "fa-IR-FaridNeural", "Persian (Arabic script)", "باشه رئیس، از حالا فارسی صحبت می‌کنم.",
            listOf("persian", "farsi", "فارسی", "फ़ारसी", "फारसी")),
        Lang("ms", "Malay", "Bahasa Melayu", "Malay", "ms-MY", "ms-MY", "ms-MY-OsmanNeural", "Latin", "Baik bos, sekarang saya bercakap bahasa Melayu.",
            listOf("malay", "melayu", "bahasa melayu")),
        Lang("sw", "Swahili", "Kiswahili", "Swahili", "sw-KE", "sw-KE", "sw-KE-RafikiNeural", "Latin", "Sawa bosi, sasa nitazungumza Kiswahili.",
            listOf("swahili", "kiswahili")),
        Lang("uk", "Ukrainian", "Українська", "Ukrainian", "uk-UA", "uk-UA", "uk-UA-OstapNeural", "Cyrillic", "Добре, босе. Тепер я розмовляю українською.",
            listOf("ukrainian", "українська", "українською")),
        Lang("pl", "Polish", "Polski", "Polish", "pl-PL", "pl-PL", "pl-PL-MarekNeural", "Latin", "Dobrze, szefie. Teraz mówię po polsku.",
            listOf("polish", "polski", "po polsku")),
        Lang("nl", "Dutch", "Nederlands", "Dutch", "nl-NL", "nl-NL", "nl-NL-MaartenNeural", "Latin", "Oké baas, ik spreek nu Nederlands.",
            listOf("dutch", "nederlands")),
        Lang("fil", "Filipino", "Filipino", "Filipino (Tagalog)", "fil-PH", "fil-PH", "fil-PH-AngeloNeural", "Latin", "Sige boss, magsasalita na ako ng Filipino.",
            listOf("filipino", "tagalog")),
    )

    /** Real languages (without the Hinglish / Auto modes). */
    val REAL: List<Lang> get() = ALL.filter { !it.isSpecial }

    fun byCode(c: String?): Lang? = ALL.firstOrNull { it.code == c }
    fun of(c: String?): Lang = byCode(c) ?: ALL[0]

    /** ML Kit language-id tags → our codes ("hi-Latn" is romanised Hindi = Hinglish). */
    fun fromMlKit(tag: String?): String? {
        val t = (tag ?: return null).trim()
        if (t.isEmpty() || t == "und") return null
        if (t.equals("hi-Latn", true)) return HINGLISH
        val p = t.substringBefore('-').lowercase(Locale.ROOT).let { if (it == "tl") "fil" else if (it == "iw") "he" else it }
        return byCode(p)?.code
    }
}

/** "Jarvis Tamil mein baat karo" / "speak in Spanish" / "हिंदी में बोलो" / "habla español" / "auto language" → a language. */
object LangSwitch {
    data class Hit(val code: String)
    private val VERBS = listOf(
        // Hinglish / Hindi
        "baat", "bolo", "bol", "bolna", "bolega", "boliye", "jawab", "reply", "samjhao", "sunao", "baatein", "bhasha", "language", "lang",
        "बात", "बोलो", "बोल", "बोलिए", "जवाब", "भाषा",
        // English
        "speak", "talk", "switch", "respond", "answer", "change",
        // others
        "habla", "hablar", "háblame", "hablame", "parle", "parler", "parlez", "sprich", "sprechen", "fale", "falar", "parla", "parlare",
        "говори", "говорить", "話して", "話す", "で話", "말해", "말해줘", "말하기", "说", "讲", "用", "konuş", "konus", "bicara", "berbicara", "cakap",
        "พูด", "nói", "تكلم", "تحدث", "بات", "بولو", "بولیں", "صحبت", "பேசு", "பேசுங்கள்", "మాట్లాడు", "మాట్లాడండి", "কথা", "বলো", "বলুন", "બોલો", "બોલ", "વાત", "ಮಾತನಾಡಿ",
        "बोल", "ਬੋਲੋ", "ਗੱਲ", "ಮಾತನಾಡು", "ಮಾತಾಡು", "സംസാരി", "സംസാരിക്കൂ", "ବୋଲ", "କୁହ", "ক'বা", "কোৱা", "बोल्नुहोस्", "बोल्नु", "zungumza", "mówić", "mów", "spreek", "magsalita",
        "розмовляй", "говори", "bolein"
    )
    private val NEG = Regex("(?i)\\b(?:translate|anuvad|anuvaad|matlab|meaning|kya kehte|kaise kehte|kaise bolte|gaana|gana|song|songs|music|news|movie|film|video|naam|word|words|spelling|sentence|shabd|alphabet|seekhna|seekhni|sikhao|padhai|class|tuition)\\b|अनुवाद|मतलब")

    fun norm(s: String) = s.lowercase(Locale.ROOT).replace(Regex("[\"'“”‘’!?.,।؟、。！？：:;]"), " ").replace(Regex("\\s+"), " ").trim()
        .replace(Regex("^(?:hey |ok |okay |hi )?(?:jarvis|जार्विस|ज़ार्विस)\\s*"), "")

    fun parse(raw: String): Hit? {
        val t = norm(raw)
        if (t.isEmpty() || NEG.containsMatchIn(t)) return null
        val words = t.split(' ')
        val cjk = t.count { Character.UnicodeScript.of(it.code) in setOf(Character.UnicodeScript.HAN, Character.UnicodeScript.HIRAGANA, Character.UnicodeScript.KATAKANA, Character.UnicodeScript.HANGUL, Character.UnicodeScript.THAI) }
        if (words.size > 9 && cjk < 4) return null
        if (cjk >= 4 && t.length > 26) return null
        if (Regex("\\b\\w+ ko \\w").containsMatchIn(t) && !t.contains("language ko") && !t.contains("bhasha ko")) return null   // "Rahul ko Tamil mein bol…" is a message
        // the language word
        var best: Lang? = null; var bestLen = 0
        for (l in Langs.ALL) for (a in l.aliases) {
            val hit = if (a.all { it.code < 0x2E80 } && a.any { it in 'a'..'z' }) Regex("(?<![a-z])" + Regex.escape(a) + "(?![a-z])").containsMatchIn(t) else t.contains(a)
            if (hit && a.length > bestLen) { best = l; bestLen = a.length }
        }
        val l = best ?: return null
        // "normal"/"default" only count with "language/bhasha" next to them
        if (l.code == Langs.HINGLISH && Regex("\\b(?:normal|default|pehle jaisa|pehle jaisi)\\b").containsMatchIn(t) && !Regex("language|bhasha|भाषा|hinglish").containsMatchIn(t)) return null
        // a verb of speaking/switching in any language, or the bare "<lang> mein"/"in <lang>"/"<lang> please" (≤3 words)
        val verb = VERBS.any { v -> if (v.all { it.code < 0x250 }) Regex("(?<![\\p{L}])" + Regex.escape(v) + "(?![\\p{L}])").containsMatchIn(t) else t.contains(v) }
        val bare = words.size <= 3 && Regex("(?:\\bmein\\b|\\bme\\b|\\bmai\\b|\\bmain\\b|\\bin\\b|में|\\bplease\\b|\\bpls\\b|\\ben\\b|\\bauf\\b)").containsMatchIn(t)
        val onlyName = words.size <= 2 && (t.endsWith(" language") || t.endsWith(" bhasha") || t.startsWith("language ") || t.startsWith("bhasha "))
        if (!verb && !bare && !onlyName) return null
        // "aaj kya bolna hai" style chat without a language noun is already excluded (a language alias is required)
        return Hit(l.code)
    }

    /** "kaunsi bhasha mein ho" / "which language" / "kitni bhasha aati hai". */
    fun isQuery(raw: String): Boolean {
        val t = norm(raw)
        return Regex("(?:kaun ?si|konsi|kaunsi|kitni|which|what|kya|kis) (?:bhasha|bhashayen|bhashaein|language|languages)|(?:bhasha|language)s? (?:kaunsi|konsi|kitni) |kitni (?:bhasha|language)|languages? (?:list|supported)|कौन सी भाषा|कितनी भाषा").containsMatchIn(t)
    }
}

/** Offline script + word detector (Auto mode). ML Kit language-id (on the phone) overrides it for Latin text when it is sure. */
object LangDetect {
    data class Guess(val code: String, val sure: Boolean)

    private val HINGLISH_W = setOf("hai", "hain", "kya", "kar", "karo", "kardo", "mein", "mai", "main", "nahi", "nhi", "bhai", "kaise", "kaisa", "ko", "ka", "ki", "ke", "aur", "bata", "batao",
        "mujhe", "mera", "meri", "tum", "tera", "teri", "yaar", "acha", "accha", "theek", "thik", "haan", "kal", "aaj", "kab", "kahan", "kyun", "chalo", "khol", "kholo", "bol", "bolo", "dekh", "sun", "hoga", "raha", "rahi", "wala", "wali", "abhi", "jaldi", "lagao", "band", "chalu", "bhej", "bhejo")
    private val W = mapOf(
        "es" to setOf("el", "los", "las", "que", "por", "para", "cómo", "como", "qué", "está", "estás", "hola", "gracias", "necesito", "quiero", "dónde", "donde", "es", "una", "muy", "hoy", "mañana", "pantalla", "abre", "llama", "enciende", "apaga", "linterna", "hora", "tiempo", "puedes", "tengo"),
        "fr" to setOf("le", "les", "est", "je", "vous", "bonjour", "merci", "comment", "pourquoi", "avec", "pas", "une", "c'est", "suis", "quoi", "aujourd'hui", "ouvre", "appelle", "allume", "éteins", "écran", "heure", "il", "elle", "nous"),
        "de" to setOf("der", "die", "das", "und", "ist", "ich", "nicht", "wie", "was", "hallo", "danke", "bitte", "heute", "öffne", "mach", "rufe", "ruf", "an", "aus", "taschenlampe", "bildschirm", "uhr", "spät", "du", "mir", "ein", "eine"),
        "pt" to setOf("você", "voce", "não", "nao", "olá", "ola", "obrigado", "obrigada", "como", "está", "hoje", "abra", "ligue", "ligar", "lanterna", "tela", "que", "uma", "meu", "minha", "isso", "fazer"),
        "it" to setOf("il", "che", "sono", "ciao", "grazie", "perché", "come", "stai", "oggi", "apri", "chiama", "accendi", "spegni", "torcia", "schermo", "ora", "una", "della", "questo"),
        "id" to setOf("saya", "apa", "tidak", "terima", "kasih", "bagaimana", "kamu", "anda", "ini", "itu", "buka", "telepon", "nyalakan", "matikan", "senter", "layar", "jam", "berapa", "hari", "bisa", "tolong", "selamat"),
        "ms" to setOf("awak", "tak", "boleh", "saya", "apa", "terima", "kasih", "bagaimana", "hendak", "nak", "buka", "lampu", "suluh", "skrin"),
        "tr" to setOf("merhaba", "nasıl", "nasılsın", "değil", "bir", "ve", "bu", "ne", "teşekkür", "ederim", "aç", "kapat", "ara", "fener", "ekran", "saat", "kaç", "bugün", "lütfen", "benim"),
        "vi" to setOf("không", "của", "là", "và", "tôi", "bạn", "xin", "chào", "cảm", "ơn", "mở", "gọi", "bật", "tắt", "đèn", "màn", "hình", "mấy", "giờ", "hôm", "nay"),
        "pl" to setOf("jest", "nie", "cześć", "dziękuję", "jak", "się", "masz", "co", "to", "otwórz", "zadzwoń", "włącz", "wyłącz", "latarka", "ekran", "która", "godzina"),
        "nl" to setOf("het", "een", "niet", "ik", "hoe", "gaat", "dank", "je", "wel", "hallo", "open", "bel", "zet", "zaklamp", "scherm", "hoe laat", "vandaag", "is"),
        "sw" to setOf("habari", "wewe", "nini", "asante", "ni", "na", "sana", "mimi", "fungua", "piga", "simu", "washa", "zima", "tochi", "saa", "ngapi", "leo"),
        "fil" to setOf("ako", "ikaw", "salamat", "kumusta", "ang", "ng", "mga", "sa", "buksan", "tawagan", "ilaw", "anong", "oras", "ngayon", "po", "naman"),
        "en" to setOf("the", "is", "are", "what", "how", "please", "open", "call", "turn", "on", "off", "my", "me", "you", "your", "can", "tell", "about", "today", "weather", "time", "and", "of", "to", "for", "with", "this", "that", "i", "it", "a")
    )

    fun detect(raw: String): Guess {
        val s = raw.trim()
        if (s.isEmpty()) return Guess(Langs.HINGLISH, false)
        val counts = HashMap<Character.UnicodeScript, Int>()
        for (ch in s) { if (!Character.isLetter(ch)) continue; val sc = Character.UnicodeScript.of(ch.code); counts[sc] = (counts[sc] ?: 0) + 1 }
        val total = counts.values.sum().coerceAtLeast(1)
        fun share(sc: Character.UnicodeScript) = (counts[sc] ?: 0).toFloat() / total
        val kana = share(Character.UnicodeScript.HIRAGANA) + share(Character.UnicodeScript.KATAKANA)
        val top = counts.entries.maxByOrNull { it.value }?.key ?: return Guess(Langs.HINGLISH, false)
        val sure = (counts[top] ?: 0) >= 2
        when {
            kana > 0.05f -> return Guess("ja", true)
            top == Character.UnicodeScript.HAN -> return Guess("zh", sure)
            top == Character.UnicodeScript.HANGUL -> return Guess("ko", sure)
            top == Character.UnicodeScript.THAI -> return Guess("th", sure)
            top == Character.UnicodeScript.TAMIL -> return Guess("ta", sure)
            top == Character.UnicodeScript.TELUGU -> return Guess("te", sure)
            top == Character.UnicodeScript.KANNADA -> return Guess("kn", sure)
            top == Character.UnicodeScript.MALAYALAM -> return Guess("ml", sure)
            top == Character.UnicodeScript.GUJARATI -> return Guess("gu", sure)
            top == Character.UnicodeScript.GURMUKHI -> return Guess("pa", sure)
            top == Character.UnicodeScript.ORIYA -> return Guess("or", sure)
            top == Character.UnicodeScript.BENGALI -> return Guess(if (s.contains('ৰ') || s.contains('ৱ')) "as" else "bn", sure)
            top == Character.UnicodeScript.CYRILLIC -> return Guess(if (Regex("[іїєґІЇЄҐ]").containsMatchIn(s)) "uk" else "ru", sure)
            top == Character.UnicodeScript.ARABIC -> {
                val urdu = Regex("[ٹڈڑںےۓھ]").containsMatchIn(s) || Regex("(?:^|\\s)(?:میں|ہے|کیا|اور|کو|نہیں|آپ)(?:\\s|$)").containsMatchIn(s)
                val persian = !urdu && (Regex("[پچژگ]").containsMatchIn(s) || Regex("(?:^|\\s)(?:است|می|این|چه|من|را)(?:\\s|$)").containsMatchIn(s))
                return Guess(if (urdu) "ur" else if (persian) "fa" else "ar", sure)
            }
            top == Character.UnicodeScript.DEVANAGARI -> {
                val w = s.split(Regex("[\\s,.!?।]+")).toSet()
                val mr = listOf("आहे", "नाही", "काय", "मला", "तुला", "आणि", "करा", "कसा", "कसे", "आहेत", "मराठीत", "बोल", "उघड").count { it in w }
                val ne = listOf("छ", "छु", "हो", "गर्नु", "गर्छु", "मलाई", "तपाईं", "तिमी", "के", "छैन", "हुन्छ", "भयो", "नेपालीमा").count { it in w }
                val hi = listOf("है", "हैं", "क्या", "नहीं", "मुझे", "और", "करो", "कैसे", "में", "का", "की", "को").count { it in w }
                return Guess(when { mr > hi && mr >= ne -> "mr"; ne > hi && ne > mr -> "ne"; else -> "hi" }, sure)
            }
        }
        // Latin: words + letters
        val words = s.lowercase(Locale.ROOT).split(Regex("[^\\p{L}']+")).filter { it.isNotEmpty() }
        if (Regex("[ơưăđạảấầẩẫậắằẳẵặẹẻẽếềểễệỉịọỏốồổỗộớờởỡợụủứừửữựỳỵỷỹ]").containsMatchIn(s.lowercase(Locale.ROOT))) return Guess("vi", true)
        if (Regex("[ğışİ]").containsMatchIn(s)) return Guess("tr", true)
        if (Regex("[ąęłśżźćń]").containsMatchIn(s.lowercase(Locale.ROOT))) return Guess("pl", true)
        if (Regex("[ñ¿¡]").containsMatchIn(s)) return Guess("es", true)
        if (Regex("[ãõ]").containsMatchIn(s.lowercase(Locale.ROOT))) return Guess("pt", true)
        if (Regex("[ß]").containsMatchIn(s)) return Guess("de", true)
        val hing = words.count { it in HINGLISH_W }
        var bestC = "en"; var bestN = 0
        for ((c, set) in W) { val n = words.count { it in set }; if (n > bestN || (n == bestN && c == "en" && n > 0)) { bestC = c; bestN = n } }
        if (hing >= 1 && hing >= bestN) return Guess(Langs.HINGLISH, hing >= 2)
        if (bestN == 0) return Guess(Langs.HINGLISH, false)
        if (bestC == "ms" && words.any { it in W["id"]!! } && words.none { it in setOf("awak", "tak", "nak", "boleh", "skrin", "suluh") }) bestC = "id"
        return Guess(bestC, bestN >= 2)
    }
}

/** Which language this turn replies in, the line Gemini gets, and how it is spoken. */
object LangPolicy {
    /** [mode] = his setting (hinglish / auto / code); [guess] = what the words look like; [last] = the last Auto language. */
    fun effective(mode: String, guess: LangDetect.Guess?, last: String?): String = when (mode) {
        Langs.AUTO -> when {
            guess == null -> last ?: Langs.HINGLISH
            guess.sure -> guess.code
            guess.code != Langs.HINGLISH -> guess.code
            else -> last ?: Langs.HINGLISH
        }
        else -> Langs.byCode(mode)?.code ?: Langs.HINGLISH
    }

    /** Gemini system line, or null = keep the old Hinglish/Hindi/English style setting. */
    fun instruction(code: String, mode: String): String? {
        if (mode == Langs.AUTO && (code == Langs.HINGLISH)) return "The user may speak or type in ANY language. Reply in the same language and script as his latest message (Hinglish in Roman script if he mixes Hindi and English)."
        val l = Langs.byCode(code) ?: return null
        if (l.isSpecial) return null
        val auto = if (mode == Langs.AUTO) " (Auto mode: always answer in the language of his latest message.)" else ""
        return when (l.code) {
            "hi" -> "Reply only in simple spoken Hindi written in Devanagari script (English tech words may stay in English).$auto"
            "en" -> "Reply only in clear, casual Indian English.$auto"
            else -> "Reply ONLY in ${l.name} (${l.native}), written in ${l.script} script, in a natural spoken style, short and clear. Keep app names, brand names and numbers as they are. Do not add an English translation.$auto"
        }
    }

    enum class Engine { NATURAL, PHONE, NONE }
    data class Speak(val engine: Engine, val voice: String?, val locale: String?, val note: String?)

    /**
     * How a reply in [code] is spoken. [userVoice] = his chosen natural voice; [naturalOk] = free neural voice usable (net);
     * [phoneHas] = the phone TTS has this locale installed.
     */
    fun speak(code: String, userVoice: String, naturalOk: Boolean, phoneHas: (String) -> Boolean): Speak {
        val l = Langs.byCode(code)
        if (l == null || l.code == Langs.HINGLISH || l.code == Langs.AUTO) return Speak(if (naturalOk) Engine.NATURAL else Engine.PHONE, if (naturalOk) userVoice else null, null, null)
        if (l.code == "en" || l.code == "hi") {
            // his own voice keeps speaking Hindi/English (multilingual ones do both); English-only voices are fine for English
            val v = if (l.code == "hi" && EdgeVoiceRules.englishOnlyId(userVoice)) l.voice else userVoice
            return if (naturalOk) Speak(Engine.NATURAL, v, null, null) else Speak(Engine.PHONE, null, l.tts, null)
        }
        if (naturalOk && l.voice != null) return Speak(Engine.NATURAL, l.voice, l.tts, null)
        if (phoneHas(l.tts)) return Speak(Engine.PHONE, null, l.tts, null)
        if (l.code == "as" && phoneHas("bn-IN")) return Speak(Engine.PHONE, null, "bn-IN", "Assamese awaaz phone mein nahi hai, Bangla awaaz se padh raha hoon.")
        return Speak(Engine.NONE, null, l.tts,
            "${l.hinglishName} ki awaaz phone mein download nahi hai" + (if (l.voice != null) " aur internet bhi nahi hai" else "") +
                ". Jawab screen pe likha hai. Settings → Text-to-speech → Google → ${l.name} voice install kar lo.")
    }
}

/** English-only neural voice ids (British JARVIS etc.) without touching Android code. */
object EdgeVoiceRules {
    fun englishOnlyId(v: String): Boolean = try { VoiceCatalog.englishOnly(v) } catch (_: Throwable) { v.startsWith("en-GB-") || v == "en-US-GuyNeural" }
}

/**
 * Offline: the core actions said in other languages → the Hinglish command the old parser knows.
 * Not a translator — only the everyday phone actions; everything else goes to Gemini (with his key) in that language.
 */
object LangCmd {
    /** Latin words match whole words only ("pin" must not hit "pintar"); other scripts match inside words (suffixes stick: டார்ச்சை). */
    private fun rx(vararg w: String) = Regex("(?iu)(?:" + w.map { it.trim() }.filter { it.isNotEmpty() }.joinToString("|") {
        if (it.all { c -> c.code < 0x250 || c == ' ' || c == '\'' }) "(?<![\\p{L}])" + Regex.escape(it) + "(?![\\p{L}])" else Regex.escape(it) } + ")")

    private val TORCH = rx("linterna", "lampe torche", "lampe de poche", "torche", "taschenlampe", "lanterna", "torcia", "фонарик", "фонарь", "ライト", "懐中電灯", "손전등", "플래시", "手电筒", "闪光灯",
        "senter", "lampu suluh", "fener", "đèn pin", "latarka", "zaklamp", "tochi", "flashlight", "टॉर्च", "टार्च", "டார்ச்", "டார்ச்சை", "టార్చ్", "টর্চ", "ટોર્ચ", "ಟಾರ್ಚ್", "ടോർച്ച്", "ਟਾਰਚ", "ଟର୍ଚ୍ଚ", "ٹارچ", "مصباح", "الكشاف", "ไฟฉาย", "چراغ قوه", "ліхтарик", "flash")
    private val ON = rx("enciende", "prende", "activa", "allume", "mach an", "einschalten", " an", "ligue", "acenda", "accendi", "включи", "つけて", "点けて", "켜", "打开", "开", "nyalakan", "hidupkan", "aç", "bật", "włącz", "zet aan", "aan", "washa",
        "buksan", "on", "chalu", "jalao", "चालू", "जलाओ", "ऑन", "சுவிட்ச் ஆன்", "ஆன்", "ஆன் செய்", "ఆన్", "অন", "চালু", "ચાલુ", "ಆನ್", "ഓൺ", "ਚਾਲੂ", "ਔਨ", "ଚାଲୁ", "آن", "شغل", "เปิด", "روشن", "увімкни", "تشغيل")
    private val OFF = rx("apaga", "desactiva", "éteins", "eteins", "mach aus", "ausschalten", " aus", "desligue", "apague", "spegni", "выключи", "消して", "꺼", "关", "matikan", "kapat", "tắt", "wyłącz", "zet uit", "uit", "zima",
        "patayin", "off", "band", "bujhao", "बंद", "ऑफ", "ஆஃப்", "அணை", "ఆఫ్", "বন্ধ", "অফ", "બંધ", "ಆಫ್", "ഓഫ്", "ਬੰਦ", "ବନ୍ଦ", "بند", "أطفئ", "اطفئ", "ปิด", "خاموش", "вимкни")
    private val OPEN = rx("abre", "abrir", "ouvre", "ouvrir", "öffne", "öffnen", "abra", "apri", "открой", "открыть", "開いて", "開く", "を開", "열어", "열기", "打开", "開啟", "buka", "aç", "mở", "otwórz", "open", "fungua", "buksan",
        "खोलो", "खोल", "उघड", "उघडा", "खोल्नुहोस्", "திற", "திறக்க", "தెరువు", "తెరువు", "తెరవండి", "খোলো", "খুলুন", "ખોલો", "ತೆರೆ", "ತೆಗೆ", "തുറക്കൂ", "തുറക്കുക", "ਖੋਲ੍ਹੋ", "ଖୋଲ", "کھولو", "کھولیں", "افتح", "เปิดแอป", "เปิด", "باز کن", "відкрий")
    private val CALL = rx("llama a", "llamar a", "llama", "appelle", "ruf", "anrufen", "ligue para", "ligar para", "chiama", "позвони", "звонок", "に電話", "電話して", "에게 전화", "전화해", "打电话给", "打电话", "給", "telepon", "hubungi",
        "ara", "gọi cho", "gọi", "zadzwoń do", "zadzwoń", "bel", "piga simu", "tawagan", "call", "फोन करो", "फोन कर", "कॉल करो", "कॉल कर", "फोन लाव", "கால் பண்ணு", "அழை", "கால் செய்", "కాల్ చెయ్యి", "కాల్ చేయి", "ফোন করো", "কল করো", "ફોન કર", "કૉલ કર", "ಕರೆ ಮಾಡು", "ಕಾಲ್ ಮಾಡು",
        "വിളിക്കൂ", "വിളിക്കുക", "ਫ਼ੋਨ ਕਰੋ", "ਕਾਲ ਕਰੋ", "କଲ୍ କର", "کال کرو", "فون کرو", "اتصل ب", "اتصل", "โทรหา", "โทร", "زنگ بزن", "подзвони")
    private val CAMERA = rx("cámara", "camara", "caméra", "kamera", "câmera", "fotocamera", "камера", "カメラ", "카메라", "相机", "相機", "máy ảnh", "aparat", "camera", "कैमरा", "कॅमेरा", "கேமரா", "కెమెరా", "ক্যামেরা", "કેમેરા", "ಕ್ಯಾಮೆರಾ", "ക്യാമറ", "ਕੈਮਰਾ", "କ୍ୟାମେରା", "کیمرہ", "الكاميرا", "كاميرا", "กล้อง", "دوربین")
    private val SCREEN = rx("pantalla", "écran", "ecran", "bildschirm", "tela", "schermo", "экран", "画面", "화면", "屏幕", "layar", "ekran", "màn hình", "scherm", "skrini", "screen", "स्क्रीन", "स्क्रिन", "திரை", "ஸ்கிரீன்", "స్క్రీన్", "স্ক্রিন", "સ્ક્રીન", "ಸ್ಕ್ರೀನ್", "സ്ക്രീൻ", "ਸਕਰੀਨ", "ସ୍କ୍ରିନ", "سکرین", "اسکرین", "الشاشة", "شاشة", "หน้าจอ", "صفحه")
    private val WHAT = rx("qué hay", "que hay", "qu'est-ce", "quoi", "was ist", "was steht", "o que", "cosa c'è", "cosa", "что на", "что", "何が", "何", "뭐가", "뭐", "什么", "apa", "ne var", "có gì", "gì", "co jest", "wat", "nini", "ano", "what", "क्या", "काय", "என்ன", "ఏముంది", "ఏమి", "কী", "কি", "શું", "ಏನಿದೆ", "ಏನು", "എന്താണ്", "എന്ത്", "ਕੀ", "କଣ", "کیا", "ماذا", "ما", "อะไร", "چی", "چه", "що")
    private val FRONT = rx("delante de mí", "frente a mí", "devant moi", "vor mir", "na minha frente", "davanti a me", "передо мной", "目の前", "내 앞에", "我面前", "di depan saya", "önümde", "trước mặt tôi", "przede mną", "voor me", "mbele yangu", "sa harap ko",
        "in front of me", "मेरे सामने", "माझ्यासमोर", "माझ्या समोर", "मेरो अगाडि", "என் முன்", "எனக்கு முன்", "నా ముందు", "আমার সামনে", "મારી સામે", "ನನ್ನ ಮುಂದೆ", "എന്റെ മുന്നിൽ", "ਮੇਰੇ ਸਾਹਮਣੇ", "ମୋ ସାମ୍ନାରେ", "میرے سامنے", "أمامي", "ข้างหน้าฉัน", "جلوی من")
    private val ALARM = rx("alarma", "despertador", "réveil", "reveil", "alarme", "wecker", "sveglia", "будильник", "アラーム", "알람", "闹钟", "鬧鐘", "alarm", "báo thức", "budzik", "wekker", "kengele", "अलार्म", "அலாரம்", "అలారం", "অ্যালার্ম", "এলার্ম", "એલાર્મ", "ಅಲಾರಂ", "അലാറം", "ਅਲਾਰਮ", "ଆଲାର୍ମ", "الارم", "منبه", "المنبه", "นาฬิกาปลุก", "زنگ هشدار", "будильник")
    private val WALL = rx("fondo de pantalla", "fond d'écran", "hintergrundbild", "hintergrund", "papel de parede", "sfondo", "обои", "壁紙", "배경화면", "壁纸", "桌布", "wallpaper", "duvar kağıdı", "hình nền", "tapeta", "achtergrond", "वॉलपेपर", "வால்பேப்பர்", "వాల్‌పేపర్", "ওয়ালপেপার", "વૉલપેપર", "ವಾಲ್‌ಪೇಪರ್", "വാൾപേപ്പർ", "ਵਾਲਪੇਪਰ", "وال پیپر", "خلفية", "วอลเปเปอร์", "والپیپر")
    private val TIME = rx("qué hora", "que hora", "quelle heure", "wie spät", "wie viel uhr", "que horas", "che ore", "который час", "何時", "몇 시", "几点", "jam berapa", "saat kaç", "mấy giờ", "która godzina", "hoe laat", "saa ngapi", "anong oras", "what time",
        "कितने बजे", "किती वाजले", "कति बज्यो", "மணி என்ன", "என்ன நேரம்", "టైం ఎంత", "సమయం ఎంత", "কটা বাজে", "ক'টা বাজে", "કેટલા વાગ્યા", "ಎಷ್ಟು ಗಂಟೆ", "സമയം എത്ര", "ਕਿੰਨੇ ਵਜੇ", "କେତେ ବାଜିଲା", "کتنے بجے", "كم الساعة", "กี่โมง", "ساعت چنده", "котра година")
    private val BATTERY = rx("batería", "bateria", "batterie", "batteria", "батарея", "заряд", "バッテリー", "배터리", "电池", "電池", "baterai", "pil", "pin", "betri", "battery", "बैटरी", "बॅटरी", "பேட்டரி", "బ్యాటరీ", "ব্যাটারি", "બેટરી", "ಬ್ಯಾಟರಿ", "ബാറ്ററി", "ਬੈਟਰੀ", "ବ୍ୟାଟେରୀ", "بیٹری", "البطارية", "แบตเตอรี่", "باتری")
    private val UP = rx("sube", "más alto", "plus fort", "monte", "lauter", "aumenta", "alza", "громче", "上げて", "올려", "调高", "大声", "naikkan", "aç", "tăng", "głośniej", "harder", "ongeza", "lakasan", "up", "badhao", "बढ़ा", "बढा", "वाढव", "அதிகம்", "పెంచు", "বাড়াও", "વધાર", "ಹೆಚ್ಚಿಸು", "കൂട്ടൂ", "ਵਧਾਓ", "ବଢାଅ", "بڑھاؤ", "ارفع", "เพิ่ม", "زیاد")
    private val DOWN = rx("baja", "más bajo", "moins fort", "baisse", "leiser", "diminui", "abbassa", "тише", "下げて", "내려", "调低", "小声", "turunkan", "kıs", "giảm", "ciszej", "zachter", "punguza", "hinaan", "down", "kam karo", "कम", "कमी", "குறை", "తగ్గించు", "কমাও", "ઘટાડ", "ಕಡಿಮೆ", "കുറയ്ക്കൂ", "ਘਟਾਓ", "କମାଅ", "کم کرو", "اخفض", "ลด", "کم کن")
    private val VOLUME = rx("volumen", "volume", "lautstärke", "громкость", "音量", "볼륨", "ses", "âm lượng", "głośność", "sauti", "lakas", "आवाज़", "आवाज", "ध्वनी", "சத்தம்", "வால்யூம்", "వాల్యూమ్", "ভলিউম", "અવાજ", "ವಾಲ್ಯೂಮ್", "ശബ്ദം", "ਆਵਾਜ਼", "ଭଲ୍ୟୁମ", "آواز", "الصوت", "เสียง", "صدا")
    private val FILLER = Regex("(?i)\\b(?:la|el|los|las|le|les|l'|die|der|das|den|o|a|il|lo|por favor|please|s'il te plaît|bitte|per favore|tolong|lütfen|aplicación|aplicacion|app|l'application|application|anwendung|aplicativo|applicazione|aplikasi|uygulamasını|uygulama|ứng dụng|aplikację|aplikasi|programu|kwa|ng|ang|po|de|uma|um|una|un|jarvis)\\b")

    private val NUM = Regex("(\\d{1,2})(?:[:.h](\\d{2}))?")

    /** null = not a core action this list knows. */
    fun toHinglish(raw: String): String? {
        val t = " " + raw.trim().replace(Regex("[!?¿¡.,。！？،؟।]"), " ").replace(Regex("\\s+"), " ") + " "
        if (t.isBlank()) return null
        val front = FRONT.containsMatchIn(t)
        if (front) return "mere samne kya hai"
        if (CAMERA.containsMatchIn(t) && WHAT.containsMatchIn(t)) return "mere samne kya hai"
        if (SCREEN.containsMatchIn(t) && WHAT.containsMatchIn(t) && !WALL.containsMatchIn(t)) return "screen par kya hai"
        if (TORCH.containsMatchIn(t)) {
            return when { OFF.containsMatchIn(t) -> "torch band karo"; else -> "torch on karo" }
        }
        if (TIME.containsMatchIn(t)) return "time kya hua hai"
        if (BATTERY.containsMatchIn(t)) return "battery kitni hai"
        if (ALARM.containsMatchIn(t)) {
            val m = NUM.find(t) ?: return "alarm kholo"
            val h = m.groupValues[1].toInt(); val mm = m.groupValues[2].ifEmpty { null }
            if (h !in 0..23) return null
            return "alarm " + h + (if (mm != null) ":" + mm else "") + " baje lagao"
        }
        if (WALL.containsMatchIn(t)) return "wallpaper badlo"
        if (VOLUME.containsMatchIn(t)) return when { DOWN.containsMatchIn(t) -> "volume kam karo"; UP.containsMatchIn(t) -> "volume badhao"; else -> null }
        if (CAMERA.containsMatchIn(t) && (OPEN.containsMatchIn(t) || t.trim().split(' ').size <= 2)) return "camera kholo"
        val call = CALL.find(t)
        if (call != null) {
            val name = clean(t.replace(CALL, " "))
            if (name.isNotBlank() && name.split(' ').size <= 3) return "$name ko call karo"
        }
        val open = OPEN.find(t)
        if (open != null) {
            val name = clean(t.replace(OPEN, " "))
            if (name.isNotBlank() && name.split(' ').size <= 3) return "$name kholo"
        }
        return null
    }

    private fun clean(s: String): String = s.replace(FILLER, " ").replace(Regex("[\"'“”]"), " ")
        .replace(Regex("\\s(?:を|に|에게|을|를|给|ko|को|கு|ને|ಗೆ|ക്ക്|নে|কে|ਨੂੰ|کو|ل)\\s"), " ").replace(Regex("\\s+"), " ").trim()
}

/** Gemini command translation (with his key): returns a Hinglish command or CHAT. */
object LangTranslate {
    const val SYSTEM = "You convert one voice/typed request for an Android assistant app (Friday) from ANY language into the short Hinglish phone command the app understands. " +
        "Known command shapes: '<app> kholo', '<name> ko call karo', '<name> ko WhatsApp pe bolo <message>', 'torch on karo', 'torch band karo', 'alarm 6:30 baje lagao', " +
        "'timer 5 minute', 'volume badhao', 'volume kam karo', 'brightness badhao', 'screenshot lo', 'screen par kya hai', 'mere samne kya hai', 'wallpaper badlo', " +
        "'<song> gaana bajao', 'YouTube pe <query> chalao', 'mausam batao', 'news sunao', 'time kya hua hai', 'battery kitni hai', 'selfie lo', 'photo kheecho', " +
        "'kal ka schedule batao', 'meeting 5 baje add karo', 'Drive mein save karo', 'mera latest video kaunsa hai', 'WhatsApp pe kya aaya', 'kaunse apps connected hain'. " +
        "Keep names, app names and message text exactly as said (do not translate a message he wants to SEND). " +
        "If the input is a question, chat, or anything that is not a phone action, output exactly CHAT. Output only the command or CHAT, nothing else."

    fun user(text: String, langName: String) = "Language: $langName\nInput: $text"

    /** Model reply → command, or null for CHAT / junk. */
    fun clean(reply: String?): String? {
        var r = (reply ?: return null).trim().lines().firstOrNull { it.isNotBlank() }?.trim() ?: return null
        r = r.trim('"', '\'', '`', '“', '”', ' ').removePrefix("Command:").removePrefix("Output:").trim()
        if (r.isEmpty() || r.equals("CHAT", true) || r.length > 160) return null
        return r
    }
}
