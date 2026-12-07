package com.nishant.jarvis

import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.util.Locale
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * v1.31 Wallpaper (pure, unit-tested in V131WallTest).
 *
 * Root cause of "main bolta kuch hun, wallpaper koi aur lagta hai" (v1.14–v1.30): "wallpaper laga/badlo …" went to PowerPack.parse →
 * Cmd.Power("wallpaper","random") → a random picsum.photos stock photo. His words were thrown away (only "hud/jarvis" switched to the offline
 * gradient). Now: his Hinglish → a precise English prompt ([WallPrompt]) → a fresh AI image with a random seed (Pollinations flux + AI Horde,
 * both keyless) → 2–4 previews → he picks → Home / Lock / Dono. Offline = on-device art in his colours ([OfflineArtSpec]), never a stock photo.
 */
data class WallSpec(
    val source: String,
    val subject: String,
    val styles: List<String>,
    val colors: List<String>,
    val mood: String?,
    val prompt: String,
    val negative: String,
    /** WallTarget.HOME / LOCK / BOTH, or null = ask with buttons. */
    val target: Int?,
    val surprise: Boolean = false
)

object WallTarget {
    const val HOME = 1; const val LOCK = 2; const val BOTH = 3
    fun label(t: Int) = when (t) { HOME -> "🏠 Home"; LOCK -> "🔒 Lock"; else -> "📱 Dono" }
    fun of(t: String): Int? = when {
        Regex("\\b(?:dono|both|donon|dono jagah|home aur lock|lock aur home)\\b").containsMatchIn(t) -> BOTH
        Regex("\\block ?screen\\b|\\block\\b|\\blockscreen\\b").containsMatchIn(t) -> LOCK
        Regex("\\bhome ?screen\\b|\\bhome\\b").containsMatchIn(t) -> HOME
        else -> null
    }
}

object WallPrompt {
    /** Hindi / Hinglish (and a few Devanagari) words → English, for subject, colours and mood. */
    val DICT: Map<String, String> = mapOf(
        // colours
        "laal" to "red", "lal" to "red", "neela" to "blue", "nila" to "blue", "neeli" to "blue", "neele" to "blue", "hara" to "green", "hari" to "green", "hare" to "green",
        "kaala" to "black", "kala" to "black", "kaali" to "black", "kali" to "black", "kale" to "black", "safed" to "white", "safaid" to "white", "peela" to "yellow", "pila" to "yellow", "peeli" to "yellow",
        "gulabi" to "pink", "baingani" to "purple", "jamuni" to "purple", "narangi" to "orange", "kesariya" to "saffron", "bhagwa" to "saffron", "sunehra" to "golden", "sunehri" to "golden", "sona" to "golden",
        "chandi" to "silver", "aasmani" to "sky blue", "bhura" to "brown", "dhoosar" to "grey",
        // nature / places
        "aasmaan" to "sky", "aasman" to "sky", "asman" to "sky", "samundar" to "ocean", "samandar" to "ocean", "sagar" to "ocean", "pahad" to "mountains", "pahaad" to "mountains", "parvat" to "mountains",
        "barish" to "rain", "baarish" to "rain", "raat" to "night", "chand" to "moon", "chaand" to "moon", "suraj" to "sun", "sooraj" to "sun", "taare" to "stars", "tare" to "stars", "sitare" to "stars",
        "phool" to "flowers", "ful" to "flowers", "ped" to "trees", "jungle" to "forest", "jangal" to "forest", "nadi" to "river", "jheel" to "lake", "jharna" to "waterfall", "registan" to "desert", "baadal" to "clouds",
        "bijli" to "lightning", "toofan" to "storm", "barf" to "snow", "shehar" to "city", "sheher" to "city", "gaon" to "village", "sadak" to "road", "mandir" to "temple", "kila" to "fort",
        "subah" to "sunrise", "shaam" to "sunset", "sham" to "sunset", "dhoop" to "sunlight", "aag" to "fire", "paani" to "water", "pani" to "water", "dharti" to "earth", "brahmand" to "universe", "antariksh" to "outer space",
        "galaxy" to "galaxy", "grah" to "planets", "graha" to "planets",
        // animals / things
        "sher" to "lion", "baagh" to "tiger", "bagh" to "tiger", "cheetah" to "cheetah", "haathi" to "elephant", "hathi" to "elephant", "ghoda" to "horse", "mor" to "peacock", "titli" to "butterfly", "billi" to "cat",
        "kutta" to "dog", "bhediya" to "wolf", "cheel" to "eagle", "baaz" to "hawk", "machli" to "fish", "saanp" to "snake", "ullu" to "owl", "chidiya" to "bird", "panchhi" to "birds", "gaadi" to "car", "gadi" to "car",
        "gaadiyan" to "cars", "jahaz" to "ship", "hawai jahaz" to "airplane", "rocket" to "rocket", "talwar" to "sword", "mukut" to "crown", "baansuri" to "flute", "bansuri" to "flute", "dil" to "heart",
        "ladka" to "boy", "ladki" to "girl", "insaan" to "man", "aadmi" to "man", "yoddha" to "warrior", "sipahi" to "soldier", "raja" to "king", "rani" to "queen", "kitaab" to "books", "kitab" to "books",
        // mood / quality words
        "andhera" to "dark", "andheri" to "dark", "andhere" to "dark", "shaant" to "calm", "shant" to "calm", "khatarnak" to "fierce", "khatarnaak" to "fierce", "pyaara" to "cute", "pyara" to "cute", "pyari" to "cute",
        "udaas" to "sad", "khush" to "happy", "chamakta" to "glowing", "chamakdar" to "glowing", "chamakti" to "glowing", "jalta" to "burning", "udta" to "flying", "udti" to "flying", "bada" to "giant", "chhota" to "tiny",
        "purana" to "ancient", "puraana" to "ancient", "aur" to "and", "saath" to "with", "sath" to "with", "mein" to "in", "upar" to "above", "neeche" to "below",
        // Devanagari
        "कृष्ण" to "krishna", "कृष्णा" to "krishna", "शिव" to "shiva", "महादेव" to "shiva", "गणेश" to "ganesha", "हनुमान" to "hanuman", "राम" to "rama", "आसमान" to "sky", "चाँद" to "moon", "चांद" to "moon",
        "पहाड़" to "mountains", "समुद्र" to "ocean", "शेर" to "lion", "फूल" to "flowers", "बारिश" to "rain", "रात" to "night", "नीला" to "blue", "लाल" to "red", "काला" to "black"
    )
    /** Entities he says a lot → a richer English description (keeps the subject exact). */
    private val ENTITY: List<Pair<Regex, String>> = listOf(
        Regex("\\biron ?man helmet\\b") to "Iron Man helmet (Marvel), red and gold armor mask, glowing eyes",
        Regex("\\biron ?man\\b") to "Iron Man (Marvel) in red and gold armor",
        Regex("\\barc ?reactor\\b") to "close-up of a glowing arc reactor, circular sci-fi energy core with concentric metal rings and a bright triangle centre, no person",
        Regex("\\bjarvis\\b") to "Friday AI holographic HUD interface",
        Regex("\\breactor\\b") to "close-up of a glowing arc reactor energy core, no person",
        Regex("\\bspider ?man\\b") to "Spider-Man (Marvel)", Regex("\\bbat ?man\\b") to "Batman (DC)", Regex("\\bcaptain america\\b") to "Captain America (Marvel) shield",
        Regex("\\bthor\\b") to "Thor (Marvel) with lightning hammer", Regex("\\bhulk\\b") to "Hulk (Marvel)", Regex("\\bthanos\\b") to "Thanos (Marvel)",
        Regex("\\b(?:shri |shree |lord )?krishna\\b|\\b(?:shri |shree )?krishn\\b|\\bkanha\\b|\\bkanhaiya\\b") to "Lord Krishna, the Hindu god with blue skin, peacock feather crown, playing a bansuri flute",
        Regex("\\b(?:lord )?shiva\\b|\\bshiv(?: ji)?\\b|\\bmahadev\\b|\\bbholenath\\b") to "Lord Shiva (Mahadev) with trishul and crescent moon",
        Regex("\\bganesha?\\b|\\bganpati\\b|\\bganapati\\b") to "Lord Ganesha", Regex("\\bhanuman(?: ji)?\\b|\\bbajrangbali\\b") to "Lord Hanuman",
        Regex("\\b(?:shri |shree )?ram(?:a)?(?: ji)?\\b") to "Lord Rama with bow", Regex("\\bbuddha\\b") to "Buddha in meditation",
        Regex("\\bgoku\\b") to "Goku (Dragon Ball)", Regex("\\bnaruto\\b") to "Naruto Uzumaki", Regex("\\bluffy\\b") to "Monkey D. Luffy",
        Regex("\\bplanets?\\b") to "planets", Regex("\\bsaturn\\b") to "Saturn with rings", Regex("\\bblack ?hole\\b") to "black hole with glowing accretion disk",
        Regex("\\bbike\\b") to "sports motorbike", Regex("\\blambo(?:rghini)?\\b") to "Lamborghini supercar", Regex("\\bferrari\\b") to "Ferrari supercar",
        Regex("\\bcricket\\b") to "cricket stadium", Regex("\\bcoding\\b|\\bcoder\\b|\\bprogrammer\\b") to "programmer desk setup with code screens"
    )
    /** Style words → descriptors put first (so "neon" really becomes neon). */
    val STYLES: List<Pair<Regex, String>> = listOf(
        Regex("\\bneon\\b") to "glowing neon lights, vivid neon glow, synthwave",
        Regex("\\bcyber ?punk\\b") to "cyberpunk, neon signs, futuristic, blade runner mood",
        Regex("\\bminimal(?:ist|istic)?\\b|\\bsimple\\b|\\bsaaf\\b") to "minimalist flat vector art, clean simple shapes, lots of negative space",
        Regex("\\banime\\b|\\bmanga\\b") to "anime illustration, studio quality, cel shading",
        Regex("\\bcartoon\\b") to "cartoon illustration, bold outlines",
        Regex("\\b(?:realistic|real|photo ?realistic|asli)\\b") to "photorealistic, ultra realistic photo, DSLR",
        Regex("\\b3d\\b|\\b3 d\\b") to "3D render, octane render, depth",
        Regex("\\bwater ?colou?r\\b") to "watercolor painting, soft paper texture",
        Regex("\\boil painting\\b|\\bpainting\\b") to "oil painting, rich brush strokes",
        Regex("\\bpixel(?: art)?\\b") to "pixel art, retro 16-bit",
        Regex("\\bamoled\\b|\\bpure black\\b") to "pure black AMOLED background, high contrast",
        Regex("\\babstract\\b") to "abstract art, flowing shapes",
        Regex("\\bsketch\\b|\\bpencil\\b") to "pencil sketch, detailed line drawing",
        Regex("\\bline art\\b") to "elegant line art",
        Regex("\\b(?:vaporwave|synthwave|retro)\\b") to "retro synthwave, 80s aesthetic, grid horizon",
        Regex("\\baesthetic\\b") to "aesthetic, dreamy, soft lighting",
        Regex("\\bfantasy\\b") to "epic fantasy art", Regex("\\blo ?fi\\b") to "lofi illustration, cozy",
        Regex("\\bhud\\b|\\bholo(?:gram|graphic)?\\b") to "holographic HUD, sci-fi interface lines",
        Regex("\\bgradient\\b") to "smooth colour gradient",
        Regex("\\bmarvel\\b") to "Marvel cinematic style", Regex("\\bgod\\b|\\bdivine\\b|\\bbhagwan\\b") to "divine glow, spiritual"
    )
    private val LEAD: List<Pair<Regex, String>> = listOf(Regex("\\bneon\\b") to "neon glowing", Regex("\\bcyber ?punk\\b") to "cyberpunk", Regex("\\bminimal(?:ist|istic)?\\b") to "minimalist",
        Regex("\\banime\\b") to "anime style", Regex("\\b3d\\b") to "3D rendered", Regex("\\bwater ?colou?r\\b") to "watercolor", Regex("\\bpixel\\b") to "pixel art", Regex("\\bsketch\\b|\\bpencil\\b") to "pencil sketch of",
        Regex("\\bcartoon\\b") to "cartoon", Regex("\\b(?:realistic|photo ?realistic)\\b") to "photorealistic")
    val COLORS = listOf("red", "blue", "green", "black", "white", "yellow", "pink", "purple", "orange", "saffron", "golden", "gold", "silver", "sky blue", "brown", "grey", "gray", "cyan", "teal", "violet", "maroon", "navy")
    private val MOODS = mapOf("dark" to "dark moody atmosphere", "calm" to "calm peaceful mood", "fierce" to "fierce powerful mood", "epic" to "epic cinematic mood", "cute" to "cute adorable mood",
        "sad" to "melancholic mood", "happy" to "joyful bright mood", "romantic" to "romantic mood", "spooky" to "spooky eerie mood", "night" to "night time", "glowing" to "glowing light")
    /** Command / filler words that are not part of what he wants to see. */
    private val STOP = setOf("wallpaper", "wallpapers", "walpaper", "wall", "paper", "background", "laga", "lagao", "lagado", "lagade", "lagaa", "lgao", "lga", "lagana", "lagaana", "bana", "banao", "banado", "banade", "bnao",
        "set", "kar", "karo", "kardo", "kar do", "karde", "de", "do", "dena", "dedo", "mera", "mere", "meri", "phone", "mobile", "ka", "ke", "ki", "ko", "liye", "par", "pe", "ek", "koi", "acha", "accha", "achha",
        "sa", "si", "se", "wala", "wali", "wale", "please", "plz", "zara", "yaar", "bhai", "boss", "screen", "home", "lock", "dono", "jagah", "chahiye", "chaiye", "chahie", "naya", "nayi", "naye", "new", "badlo", "badal",
        "change", "dikha", "dikhao", "hd", "4k", "8k", "sundar", "mast", "unique", "hai", "ho", "hona", "jo", "ye", "yeh", "is", "us", "sabse", "bahut", "best", "nice", "cool", "awesome", "wallpaper ko", "the", "a", "an",
        "of", "for", "my", "to", "make", "create", "generate", "apply", "on", "it", "image", "photo", "pic", "picture", "tasveer", "style", "type", "jaisa", "jaisi", "jaise", "kuch", "aisa", "aisi", "lage", "lagta", "dikhe",
        "badiya", "badhiya", "zabardast", "op", "lit", "op wala", "theme", "thoda", "jyada", "zyada", "bilkul", "abhi", "turant", "jaldi", "now", "ab")
    const val NEGATIVE = "text, letters, words, watermark, logo, signature, blurry, low quality, deformed, extra limbs, cropped subject, frame, border"
    private val SURPRISE = listOf(
        "Iron Man arc reactor glowing in darkness, cinematic", "Friday AI holographic HUD interface over a night city", "lone astronaut on a cliff watching a giant ringed planet",
        "misty Himalayan mountains at sunrise", "neon cyberpunk street in the rain at night", "minimal gradient mountains under a starry sky",
        "glowing jellyfish in a deep blue ocean", "Lord Krishna silhouette with flute under a full moon, minimal", "futuristic supercar in a neon tunnel",
        "aurora borealis over a frozen lake", "Saturn rising over a desert dune at night", "ancient Indian temple at golden hour")

    fun norm(t: String): String = t.lowercase(Locale.ROOT).replace(Regex("[^a-z0-9\\u0900-\\u097F ]"), " ").replace(Regex("\\s+"), " ").trim()

    /** "JARVIS, neon Iron Man wallpaper laga" → a precise English prompt for a 9:20 portrait wallpaper. [seed] only picks a surprise theme. */
    fun build(text: String, seed: Int = 0): WallSpec {
        val raw = norm(ToolRouter.stripName(norm(text)))
        val target = WallTarget.of(raw)
        // translate phrases word by word, keeping order
        var words = raw.split(' ').filter { it.isNotBlank() }.map { DICT[it] ?: it }
        val joined = words.joinToString(" ")
        val styles = STYLES.filter { it.first.containsMatchIn(joined) }.map { it.second }.distinct()
        val colors = COLORS.filter { Regex("\\b${Regex.escape(it)}\\b").containsMatchIn(joined) }.map { if (it == "gold") "golden" else it }.distinct()
        val mood = MOODS.keys.firstOrNull { Regex("\\b$it\\b").containsMatchIn(joined) }
        // subject = what is left after commands, styles, target words and colours (colours stay in the subject when they describe it, e.g. "blue arc reactor")
        val styleWords = Regex("\\b(?:neon|cyber ?punk|minimal(?:ist|istic)?|simple|saaf|anime|manga|cartoon|realistic|real|photo ?realistic|asli|3d|water ?colou?r|oil|painting|pixel|art|amoled|pure|abstract|sketch|pencil|line|vaporwave|synthwave|retro|aesthetic|fantasy|lo ?fi|hud|holo(?:gram|graphic)?|gradient|marvel|style|wallpaper)\\b")
        words = words.filter { it !in STOP }
        val colorWords = Regex("\\b(?:" + COLORS.joinToString("|") { Regex.escape(it) } + ")\\b")
        var subj = words.joinToString(" ").replace(styleWords, " ").replace(colorWords, " ").replace(Regex("\\b(?:lock ?screen|home ?screen|live|moving|animated|depth|parallax)\\b"), " ").replace(Regex("\\s+"), " ").trim()
        // keep "and/with/in" only between real words
        subj = subj.replace(Regex("^(?:and|with|in|above|below)\\b\\s*|\\s*\\b(?:and|with|in|above|below)$"), "").trim()
        var entityText = subj
        for ((re, desc) in ENTITY) if (re.containsMatchIn(entityText)) { entityText = re.replace(entityText, desc); break }
        val surprise = subj.isBlank()
        if (surprise) entityText = SURPRISE[abs(seed) % SURPRISE.size]
        val parts = ArrayList<String>()
        val stylePrefix = styles.take(3)
        // the strongest style word also goes IN FRONT of the subject (models weigh the first words most): "neon glowing Iron Man helmet…"
        val lead = LEAD.firstOrNull { it.first.containsMatchIn(joined) }?.second
        parts.add(if (lead != null && !surprise) "$lead $entityText" else entityText)
        parts.addAll(stylePrefix)
        if (colors.isNotEmpty()) parts.add("dominant colours " + colors.joinToString(" and ") + ", " + colors.joinToString(" and ") + " colour palette")
        mood?.let { MOODS[it] }?.let { if (!entityText.contains(it)) parts.add(it) }
        parts.add("vertical phone wallpaper, portrait 9:20 composition, subject centered")
        parts.add(if (styles.any { it.startsWith("minimalist") }) "clean, crisp" else "highly detailed, sharp focus, beautiful lighting")
        parts.add("no text, no letters, no watermark")
        val prompt = parts.joinToString(", ").replace(Regex("\\s+"), " ").take(480)
        return WallSpec(text.trim(), if (surprise) "" else entityText, styles, colors, mood, prompt, NEGATIVE, target, surprise)
    }

    /** Optional AI polish (his own Gemini key): asks for strict JSON {"prompt": "..."}; falls back to [build] on any problem. */
    fun aiSystem(): String = "You turn a Hinglish phone-wallpaper request into ONE precise English prompt for an image model. Keep EXACTLY the subject he asked for " +
        "(never swap it for something else), add his style, colours and mood, portrait 9:20 phone wallpaper, centered subject, no text. " +
        "Reply ONLY with JSON: {\"prompt\":\"...\"} (max 60 words)."
    fun aiParse(reply: String, fallback: WallSpec): WallSpec {
        val p = try { JSONObject(Regex("\\{[\\s\\S]*\\}").find(reply)?.value ?: return fallback).optString("prompt").trim() } catch (_: Exception) { "" }
        if (p.length < 12) return fallback
        // the AI must keep his subject: at least one subject word survives, else keep the rule-based prompt
        val key = fallback.subject.lowercase(Locale.ROOT).split(Regex("[^a-z]+")).filter { it.length >= 4 }
        if (key.isNotEmpty() && key.none { p.lowercase(Locale.ROOT).contains(it) }) return fallback
        val full = (p.trimEnd('.') + ", vertical phone wallpaper, no text, no watermark").take(480)
        return fallback.copy(prompt = full)
    }
}

/** Parses wallpaper commands (chat / voice / Telegram). Needs the word wallpaper so "3D scene background blue kar" stays with the 3D studio. */
object WallCmd {
    sealed class Cmd {
        data class Generate(val spec: WallSpec) : Cmd()
        data class Live(val style: String) : Cmd()
        data class ThreeD(val style: String, val spec: WallSpec?) : Cmd()
        object Previous : Cmd()
        data class Offline(val spec: WallSpec) : Cmd()
        object Open : Cmd()
        /** v1.35: a READY gallery wallpaper (category id from [ReadyCats], fav = favourites) applied straight away. */
        data class Ready(val category: String, val target: Int?) : Cmd()
    }
    private val WALL = Regex("\\b(?:wallpaper|wallpapers|walpaper|wal paper|wall paper|वॉलपेपर|वालपेपर)\\b")
    private val VERB = Regex("\\b(?:laga|lagao|lagado|laga do|lagade|lga|lgao|lagana|bana|banao|banado|bana de|bnao|set|badal|badlo|change|chahiye|chaiye|chahie|do|de|dedo|dikha|dikhao|kar|karo|generate|create|make|apply|want|naya|nayi|new)\\b")
    fun isWall(t: String) = WALL.containsMatchIn(WallPrompt.norm(t))
    fun parse(text: String): Cmd? {
        val t = WallPrompt.norm(ToolRouter.stripName(WallPrompt.norm(text)))
        if (!WALL.containsMatchIn(t)) return null
        if (Regex("\\b(?:pichla|pichle|pichhla|purana|purane|puraana|pehle wala|pehla wala|previous|undo|wapas|vapas|wapis|back|last wala)\\b").containsMatchIn(t)) return Cmd.Previous
        if (Regex("\\b(?:screen|settings?|setting|section)\\b").containsMatchIn(t) && Regex("\\b(?:khol|kholo|open|dikha|dikhao)\\b").containsMatchIn(t) && !Regex("\\b(?:lock ?screen|home ?screen)\\b").containsMatchIn(t)) return Cmd.Open
        if (Regex("\\blive\\b|\\bmoving\\b|\\banimated\\b|\\banimation\\b|\\bchalta\\b|\\bchalti\\b|\\bhilta\\b|\\bvideo wallpaper\\b|\\bvideo\\b").containsMatchIn(t) && !Regex("\\b3d\\b|\\b3 d\\b").containsMatchIn(t)) {
            val style = when {
                Regex("\\bfriday\\b|\\brender\\b|\\bedit ki\\b|\\bedited\\b").containsMatchIn(t) -> "friday"
                Regex("\\bvideo\\b|\\bclip\\b").containsMatchIn(t) -> "video"
                Regex("\\bmatrix\\b|\\bcode rain\\b|\\bcode wala\\b").containsMatchIn(t) -> "matrix"
                Regex("\\bclock\\b|\\bghadi\\b|\\bghari\\b|\\btime\\b|\\bsamay\\b").containsMatchIn(t) -> "clock"
                Regex("\\bparticles?\\b|\\btaare\\b|\\bstars\\b|\\bdots\\b").containsMatchIn(t) -> "particles"
                LivePresets.fromWords(t) != null -> LivePresets.fromWords(t)!!
                Regex("\\bhud\\b|\\bjarvis\\b|\\breactor\\b").containsMatchIn(t) -> "hud"
                else -> ""
            }
            return Cmd.Live(style)
        }
        if (Regex("\\b3d\\b|\\b3 d\\b|\\bdepth\\b|\\bparallax\\b|\\bteen ?d\\b").containsMatchIn(t)) {
            // v1.37: "ready 3D wallpaper", "4K 3D wallpaper dikhao" → the Ready 3D gallery
            if (Regex("\\b(?:ready|readymade|ready made|gallery|4k|4 k|uhd|dikhao|dikha|collection)\\b").containsMatchIn(t) && !Regex("\\b(?:reactor|planet|photo|image|depth|parallax|bana|banao)\\b").containsMatchIn(t)) return Cmd.ThreeD("ready", null)
            val style = when {
                Regex("\\b(?:arc )?reactor\\b").containsMatchIn(t) && !Regex("\\b(?:photo|image|ai)\\b").containsMatchIn(t) -> "reactor"
                Regex("\\b(?:planet|grah|earth|dharti|globe)\\b").containsMatchIn(t) && !Regex("\\bplanets\\b").containsMatchIn(t) -> "planet"
                else -> "parallax"
            }
            val spec = WallPrompt.build(t.replace(Regex("\\b3d\\b|\\b3 d\\b|\\bdepth\\b|\\bparallax\\b|\\bteen ?d\\b"), " "))
            return Cmd.ThreeD(style, if (style == "parallax" && !spec.surprise) spec else null)
        }
        if (Regex("\\b(?:offline|bina internet|internet ke bina|without internet)\\b").containsMatchIn(t)) return Cmd.Offline(WallPrompt.build(t))
        ReadyVoice.parse(t)?.let { return Cmd.Ready(it.category, it.target) }
        val rest = t.replace(WALL, " ").trim()
        if (rest.isBlank()) return Cmd.Open
        if (!VERB.containsMatchIn(t) && rest.split(' ').size < 2) return Cmd.Open
        return Cmd.Generate(WallPrompt.build(text))
    }
}

/** Keyless generators: URL / body builders and response parsers (network lives in WallGen). */
object WallSources {
    /** Pollinations returns ≈515×1144 for 720×1600 (anonymous) and puts a small mark in the bottom-right corner → ask 5% taller and crop it off. */
    const val POLL_EXTRA = 1.06f
    /** Anonymous Pollinations: 1 image every 45 s per IP (measured on the box 2026-10-30, HTTP 402 FREE_LIMIT). */
    const val POLL_GAP_MS = 46_000L
    fun enc(s: String): String = URLEncoder.encode(s, "UTF-8").replace("+", "%20")
    fun pollinations(prompt: String, seed: Int, w: Int = 720, h: Int = 1600): String =
        "https://image.pollinations.ai/prompt/" + enc(prompt.take(480)) + "?width=$w&height=${Math.round(h * POLL_EXTRA)}&seed=$seed&nologo=true&private=true&model=flux"
    fun pollLimited(code: Int, body: String) = code == 402 || code == 429 || body.contains("FREE_LIMIT") || body.contains("rate limit", true)
    /** AI Horde (crowd-sourced Stable Diffusion; the anonymous key 0000000000 is public and free). */
    const val HORDE = "https://aihorde.net/api/v2/generate/"
    const val HORDE_ANON = "0000000000"
    fun hordeBody(prompt: String, negative: String, n: Int = 2, w: Int = 576, h: Int = 1024): JSONObject = JSONObject()
        .put("prompt", "${prompt.take(450)} ### $negative")
        .put("params", JSONObject().put("width", w).put("height", h).put("steps", 22).put("n", n).put("sampler_name", "k_euler_a").put("karras", true).put("cfg_scale", 7))
        .put("nsfw", false).put("censor_nsfw", true).put("r2", true).put("shared", false).put("trusted_workers", false)
    fun hordeId(resp: String): String? = try { JSONObject(resp).optString("id").takeIf { it.isNotBlank() } } catch (_: Exception) { null }
    data class HordeCheck(val done: Boolean, val faulted: Boolean, val wait: Int, val possible: Boolean)
    fun hordeCheck(resp: String): HordeCheck = try { JSONObject(resp).let { HordeCheck(it.optBoolean("done"), it.optBoolean("faulted"), it.optInt("wait_time", 0), it.optBoolean("is_possible", true)) } } catch (_: Exception) { HordeCheck(false, true, 0, false) }
    fun hordeImages(resp: String): List<String> = try {
        val a = JSONObject(resp).optJSONArray("generations") ?: JSONArray()
        (0 until a.length()).map { a.getJSONObject(it) }.filter { !it.optBoolean("censored") }.map { it.optString("img") }.filter { it.startsWith("http") }
    } catch (_: Exception) { emptyList() }
}

/** Saved wallpaper history ("pichla wallpaper wapas"). */
data class WallEntry(val path: String, val prompt: String, val target: Int, val kind: String, val time: Long) {
    fun json(): JSONObject = JSONObject().put("path", path).put("prompt", prompt).put("target", target).put("kind", kind).put("time", time)
    companion object { fun from(o: JSONObject) = WallEntry(o.optString("path"), o.optString("prompt"), o.optInt("target", WallTarget.BOTH), o.optString("kind", "image"), o.optLong("time")) }
}
object WallHistory {
    const val MAX = 20
    fun parse(s: String?): List<WallEntry> = try { JSONArray(s ?: "[]").let { a -> (0 until a.length()).map { WallEntry.from(a.getJSONObject(it)) } } } catch (_: Exception) { emptyList() }
    fun dump(l: List<WallEntry>): String = JSONArray(l.takeLast(MAX).map { it.json() }).toString()
    fun add(l: List<WallEntry>, e: WallEntry): List<WallEntry> = (l.filter { it.path != e.path || it.target != e.target } + e).takeLast(MAX)
    /** The one before the current one (for [target]); null when there is nothing older. */
    fun previous(l: List<WallEntry>, target: Int? = null): WallEntry? {
        val f = if (target == null) l else l.filter { it.target == target || it.target == WallTarget.BOTH || target == WallTarget.BOTH }
        return if (f.size >= 2) f[f.size - 2] else null
    }
    fun dropLast(l: List<WallEntry>): List<WallEntry> = if (l.isEmpty()) l else l.dropLast(1)
}

/** Offline art: palette + pattern from his words, drawn on-device (never a stock photo). */
data class OfflineArtSpec(val pattern: String, val colors: List<Int>, val seed: Long)
object OfflineArt {
    val PATTERNS = listOf("hud", "waves", "space", "geometric", "gradient", "matrix")
    private val NAMED = mapOf("red" to 0xFFE53935.toInt(), "blue" to 0xFF1E88E5.toInt(), "green" to 0xFF43A047.toInt(), "black" to 0xFF0A0A0A.toInt(), "white" to 0xFFF5F5F5.toInt(),
        "yellow" to 0xFFFDD835.toInt(), "pink" to 0xFFEC407A.toInt(), "purple" to 0xFF8E24AA.toInt(), "orange" to 0xFFFB8C00.toInt(), "saffron" to 0xFFFF9933.toInt(), "golden" to 0xFFFFC107.toInt(),
        "silver" to 0xFFB0BEC5.toInt(), "sky blue" to 0xFF4FC3F7.toInt(), "brown" to 0xFF6D4C41.toInt(), "grey" to 0xFF757575.toInt(), "gray" to 0xFF757575.toInt(), "cyan" to 0xFF00E5FF.toInt(),
        "teal" to 0xFF00897B.toInt(), "violet" to 0xFF7C4DFF.toInt(), "maroon" to 0xFF880E4F.toInt(), "navy" to 0xFF1A237E.toInt())
    fun color(name: String): Int? = NAMED[name]
    fun spec(s: WallSpec, seed: Long): OfflineArtSpec {
        val t = (s.source + " " + s.subject).lowercase(Locale.ROOT)
        val pattern = when {
            Regex("\\b(?:space|planet|galaxy|stars|taare|antariksh|universe|moon|chand)").containsMatchIn(t) -> "space"
            Regex("\\b(?:matrix|code|hacker|coding)\\b").containsMatchIn(t) -> "matrix"
            Regex("\\b(?:jarvis|hud|reactor|iron|tech|sci)").containsMatchIn(t) -> "hud"
            Regex("\\b(?:ocean|samundar|sea|wave|water|paani|river)").containsMatchIn(t) -> "waves"
            Regex("\\b(?:geometric|shapes|polygon|abstract)\\b").containsMatchIn(t) -> "geometric"
            Regex("\\b(?:minimal|simple|gradient)\\b").containsMatchIn(t) -> "gradient"
            else -> PATTERNS[(abs(seed) % PATTERNS.size).toInt()]
        }
        val cols = s.colors.mapNotNull { NAMED[it] }.ifEmpty {
            when (pattern) { "hud" -> listOf(0xFF00E5FF.toInt(), 0xFF0A2540.toInt()); "space" -> listOf(0xFF7C4DFF.toInt(), 0xFF00B0FF.toInt()); "matrix" -> listOf(0xFF00E676.toInt())
                "waves" -> listOf(0xFF00B8D4.toInt(), 0xFF1A237E.toInt()); else -> listOf(0xFFFF6D00.toInt(), 0xFF6200EA.toInt()) }
        }
        return OfflineArtSpec(pattern, cols, seed)
    }
}

/** Live wallpaper styles (the WallpaperService reads [WallLive.mode]). */
object WallLive {
    val STYLES = listOf("hud" to "🌀 Friday HUD", "particles" to "✨ Particles", "clock" to "🕒 Digital clock", "matrix" to "🟩 Matrix rain", "video" to "🎬 Meri video", "friday" to "🎞️ Friday render")
    val THREE_D = listOf("parallax" to "🪟 3D depth (photo)", "reactor" to "⚛️ 3D arc reactor", "planet" to "🪐 3D planet")
    fun label(mode: String) = (STYLES + THREE_D).firstOrNull { it.first == mode }?.second ?: LivePresets.of(mode)?.chip ?: LiveVideos.of(mode)?.let { "${it.emoji} ${it.label}" } ?: mode
    fun fps(mode: String, lowPower: Boolean): Int = if (LivePresets.isPreset(mode) && mode !in setOf("clock", "hud", "particles", "matrix")) LivePresets.fps(mode, lowPower) else when (mode) { "clock" -> if (lowPower) 1 else 2; "video" -> 0; "parallax" -> if (lowPower) 20 else 40; else -> if (lowPower) 15 else 30 }
    fun usesSensor(mode: String) = mode in setOf("parallax", "reactor", "planet")
    fun family(mode: String) = when (mode) { "video", "friday" -> "video"; "reactor", "planet" -> "gl"; else -> "canvas" }
    fun defaultOf(family: String) = when (family) { "video" -> "video"; "gl" -> "reactor"; else -> "hud" }
}

/** Gentle tilt → parallax offset (low-pass filtered, clamped). Pure so it's tested. */
class TiltFilter(private val alpha: Float = 0.12f, private val maxPx: Float = 40f) {
    var x = 0f; private set
    var y = 0f; private set
    /** gx, gy = gravity m/s² (phone flat ≈ 0,0). Returns the smoothed offset in px for the nearest layer. */
    fun push(gx: Float, gy: Float): Pair<Float, Float> {
        val tx = (-gx / 9.81f).coerceIn(-1f, 1f) * maxPx; val ty = ((gy - 6.5f) / 9.81f).coerceIn(-1f, 1f) * maxPx
        x += (tx - x) * alpha; y += (ty - y) * alpha
        return x to y
    }
}

/** Depth split: per-pixel "subject" weight from a centre prior × difference to the border colour (no ML, honest). Pure (IntArray ARGB). */
object DepthMask {
    fun compute(px: IntArray, w: Int, h: Int): FloatArray {
        // border mean colour = background estimate
        var br = 0.0; var bg = 0.0; var bb = 0.0; var n = 0
        val step = maxOf(1, minOf(w, h) / 64)
        fun addPix(p: Int) { br += (p shr 16 and 255); bg += (p shr 8 and 255); bb += (p and 255); n++ }
        for (x in 0 until w step step) { addPix(px[x]); addPix(px[(h - 1) * w + x]) }
        for (y in 0 until h step step) { addPix(px[y * w]); addPix(px[y * w + w - 1]) }
        br /= n; bg /= n; bb /= n
        val out = FloatArray(w * h)
        val cx = w / 2f; val cy = h * 0.48f; val rx = w * 0.42f; val ry = h * 0.36f
        var maxD = 1f
        val d = FloatArray(w * h)
        for (y in 0 until h) for (x in 0 until w) {
            val p = px[y * w + x]
            val dr = (p shr 16 and 255) - br; val dg = (p shr 8 and 255) - bg; val db = (p and 255) - bb
            val v = sqrt((dr * dr + dg * dg + db * db).toFloat()); d[y * w + x] = v; if (v > maxD) maxD = v
        }
        for (y in 0 until h) for (x in 0 until w) {
            val ex = (x - cx) / rx; val ey = (y - cy) / ry
            val prior = (1f - (ex * ex + ey * ey) * 0.6f).coerceIn(0f, 1f)
            val c = (d[y * w + x] / maxD)
            out[y * w + x] = smooth(((c * 1.6f) * prior - 0.25f) / 0.45f)
        }
        return out
    }
    private fun smooth(v: Float): Float { val t = v.coerceIn(0f, 1f); return t * t * (3 - 2 * t) }
    /** Fraction of pixels in the foreground (sanity: a good split is neither empty nor everything). */
    fun coverage(m: FloatArray): Float = m.count { it > 0.5f }.toFloat() / m.size.coerceAtLeast(1)
}

/** Meshes for the 3D wallpapers (used by the OpenGL renderer and the Canvas fallback). Interleaved x,y,z,nx,ny,nz. */
object Mesh3D {
    class Mesh(val data: FloatArray, val index: ShortArray) { val vertexCount get() = data.size / 6 }
    fun sphere(stacks: Int = 24, slices: Int = 32, r: Float = 1f): Mesh {
        val v = ArrayList<Float>(); val idx = ArrayList<Short>()
        for (i in 0..stacks) { val phi = Math.PI * i / stacks
            for (j in 0..slices) { val th = 2 * Math.PI * j / slices
                val x = (sin(phi) * cos(th)).toFloat(); val y = cos(phi).toFloat(); val z = (sin(phi) * sin(th)).toFloat()
                v.addAll(listOf(x * r, y * r, z * r, x, y, z)) } }
        for (i in 0 until stacks) for (j in 0 until slices) { val a = i * (slices + 1) + j; val b = a + slices + 1
            idx.addAll(listOf(a.toShort(), b.toShort(), (a + 1).toShort(), b.toShort(), (b + 1).toShort(), (a + 1).toShort())) }
        return Mesh(v.toFloatArray(), idx.toShortArray())
    }
    fun torus(R: Float = 1f, r: Float = 0.18f, seg: Int = 48, side: Int = 16): Mesh {
        val v = ArrayList<Float>(); val idx = ArrayList<Short>()
        for (i in 0..seg) { val u = 2 * Math.PI * i / seg
            for (j in 0..side) { val w = 2 * Math.PI * j / side
                val nx = (cos(w) * cos(u)).toFloat(); val ny = (cos(w) * sin(u)).toFloat(); val nz = sin(w).toFloat()
                val x = ((R + r * cos(w)) * cos(u)).toFloat(); val y = ((R + r * cos(w)) * sin(u)).toFloat(); val z = (r * sin(w)).toFloat()
                v.addAll(listOf(x, y, z, nx, ny, nz)) } }
        for (i in 0 until seg) for (j in 0 until side) { val a = i * (side + 1) + j; val b = a + side + 1
            idx.addAll(listOf(a.toShort(), b.toShort(), (a + 1).toShort(), b.toShort(), (b + 1).toShort(), (a + 1).toShort())) }
        return Mesh(v.toFloatArray(), idx.toShortArray())
    }
    /** Rotate (yaw, pitch) then perspective-project to screen (software fallback). Returns x, y, depth. */
    fun project(x: Float, y: Float, z: Float, yaw: Float, pitch: Float, cx: Float, cy: Float, scale: Float, dist: Float = 4f): FloatArray {
        val cyw = cos(yaw); val syw = sin(yaw); val cp = cos(pitch); val sp = sin(pitch)
        val x1 = x * cyw + z * syw; val z1 = -x * syw + z * cyw
        val y2 = y * cp - z1 * sp; val z2 = y * sp + z1 * cp
        val f = dist / (dist + z2)
        return floatArrayOf(cx + x1 * scale * f, cy - y2 * scale * f, z2)
    }
}
