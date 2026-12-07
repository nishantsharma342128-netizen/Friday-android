package com.nishant.jarvis

import org.json.JSONObject
import java.util.Locale

/**
 * v1.38 "Jarvis mere samne kya hai" — CAMERA VISION (pure parts, unit-tested in V138Test).
 *  - [CameraVisionParser]: Hinglish / English / Devanagari phrases → open the live camera, or (while the camera is in context) a follow-up
 *    ("aur batao", "ye kitne ka hai", "kahan milega", "ab ye?", "save kar", "live on"). Never takes screen reading, selfie / photo-click, torch.
 *  - [CameraCtx]: "camera context" = camera screen open, or the last camera answer < 60 s ago.
 *  - [CameraPrompt] / [CameraReply]: the Hinglish Gemini prompt and its tolerant JSON reader.
 *  - [CameraEngine]: fallback order Gemini vision (his key) → on-device labels + objects + OCR (offline), with an honest note.
 *  - [SteadyMeter] (auto-capture after ~1.2 s steady, "new object" for live mode), [VisionRate] (max 1 Gemini call / 4 s), [LiveIdle] (60 s).
 */
object CameraVisionParser {
    enum class Kind { LOOK, MORE, PRICE, WHERE, AGAIN, SAVE, LIVE_ON, LIVE_OFF, FLIP, CLOSE, ASK }
    data class Ask(val kind: Kind, val question: String)

    private val DEV = listOf("सामने" to "samne", "सामनें" to "samne", "कैमरा" to "camera", "कैमरे" to "camere", "चीज़" to "cheez", "चीज" to "cheez",
        "पहचानो" to "pehchano", "पहचान" to "pehchan", "देखो" to "dekho", "देख" to "dekh", "खोलो" to "kholo", "खोल" to "khol", "करके" to "karke", "कर" to "kar",
        "कितने" to "kitne", "कितना" to "kitna", "का" to "ka", "की" to "ki", "के" to "ke", "कहाँ" to "kahan", "कहां" to "kahan", "मिलेगा" to "milega", "मिलेगी" to "milegi",
        "और" to "aur", "बताओ" to "batao", "बता" to "bata", "सेव" to "save", "मेरे" to "mere", "मेरी" to "meri", "क्या" to "kya", "है" to "hai", "ये" to "ye", "यह" to "yeh",
        "इसको" to "isko", "इसे" to "ise", "से" to "se", "पर" to "par", "पे" to "pe", "अब" to "ab", "ऑन" to "on", "चालू" to "chalu", "बंद" to "band", "लाइव" to "live",
        "रहा" to "raha", "रही" to "rahi", "हूँ" to "hun", "हूं" to "hun", "में" to "mein", "आगे" to "aage", "सामान" to "samaan", "दाम" to "daam", "कीमत" to "keemat")

    fun norm(t0: String): String {
        var t = " " + t0.lowercase(Locale.ROOT) + " "
        for ((d, r) in DEV) t = t.replace(d, " $r ")
        return t.replace(Regex("[^a-z0-9 ]"), " ").replace(Regex("\\s+"), " ").trim()
            .replace(Regex("^(?:(?:hey|ok|okay|arre|are|oye|jarvis|jarvish|jervis|please|zara|jara|bhai|yaar|sir|boss)\\s+)+"), "")
            .replace(Regex("(?:\\s+(?:jarvis|please|bhai|yaar|zara|jaldi|boss))+$"), "")
    }

    private const val CAM = "(?:camera|camere|kamera|cam)"
    private const val HAI = "(?:hai|he|h|hain)"
    private const val TELL = "(?:batao|bata|bta|btao|bolo|bata do|batado|samjhao|bata de)"
    /** Explicit "look with the camera" — works from anywhere. */
    private val LOOK_RX = listOf(
        Regex("\\b(?:mere|mera|meri|apne|hamare) (?:samne|saamne|samane|samnay|aage) (?:kya|kaun si cheez|konsi cheez|kya cheez) $HAI\\b"),
        Regex("\\b(?:samne|saamne) (?:kya|kya cheez) $HAI\\b"),
        Regex("\\b(?:samne|saamne) (?:wali|wala|ki|ka) (?:cheez|chiz|samaan|object)\\b.*\\b(?:kya|batao|pehchano|dekh)"),
        Regex("\\b$CAM (?:se|me|mein|mai) (?:dekh|dekho|dekhke|dekh ke|dekhkar|dekh kar|dekhna)\\b"),
        Regex("\\b$CAM (?:se|me|mein) (?:pehchano|pahchano|pehchan|batao|bata|identify)\\b"),
        Regex("\\b$CAM (?:on|chalu|khol|kholo|open) (?:karke|kar ke|karo aur|kar aur|kar|karo|kr ke|krke|ke|kar k) (?:$TELL|dekh|dekho|pehchano)\\b"),
        Regex("\\b$CAM (?:on|chalu) (?:karke|kar ke|krke)\\b.*\\bkya $HAI\\b"),
        Regex("\\b$CAM (?:vision|lens|scan karo|se scan)\\b"),
        Regex("\\bwhat(?: s| is) (?:in )?front of me\\b"),
        Regex("\\bwhat am i (?:looking at|holding)\\b"),
        Regex("\\b(?:look|see) (?:through|with) (?:the |my )?camera\\b"),
        Regex("\\bidentify (?:this|it)? ?(?:with|using|from) (?:the |my )?camera\\b"),
        Regex("\\b(?:ye|yeh|is|iss) (?:cheez|chiz|object|samaan) (?:ko )?(?:pehchano|pahchano|pehchan|identify)\\b"),
        Regex("^(?:isko|isse|ise|iss ko|is ko|ye) (?:pehchano|pahchano|pehchan lo|pehchaan|identify karo|identify kar)\\b"),
        Regex("\\b(?:mere|mera) haath (?:me|mein|mai) kya $HAI\\b")
    )
    /** Words that mean another command; they never open camera vision. */
    private val NOT = Regex("\\b(?:selfie|photo (?:lo|le|khicho|khincho|kheencho|kheecho|kheech|khich|click)|photo khinch|click (?:a )?(?:photo|pic|picture)|take (?:a )?(?:photo|picture|pic)|pic (?:lo|le)|torch|flash|flashlight|screen|screenshot|video call|video record|video banao|recording|qr|barcode scan|camera app|wallpaper|camera kholo$|camera khol do$|camera open karo$|open camera$)")

    /** Only while the camera is in context (camera screen open or a camera answer < 60 s ago). */
    private val MORE = Regex("^(?:aur|or|aur bhi|aur kuch|thoda aur|detail mein|details?|aur detail)(?: (?:batao|bata|bta|bolo|bata do|info|jaankari|do))?(?: (?:iske|is) (?:bare|baare) (?:me|mein|mai))?$|^(?:iske|is ke|is) (?:bare|baare) (?:me|mein|mai) (?:aur )?(?:batao|bata|bta|bolo)$|^tell me more$|^more$")
    private val PRICE = Regex("\\b(?:kitne|kitna|kitni) (?:ka|ki|ke|ka hoga|ki hogi|rupay|rupaye|paise)\\b|\\b(?:price|daam|dam|keemat|kimat|cost|rate)\\b|how much")
    private val WHERE = Regex("\\b(?:kahan|kaha|kidhar|kaise) (?:milega|milegi|milta|milti|se (?:lu|lun|le|kharidu|milega)|kharidu|kharide|buy)\\b|\\bwhere (?:can i |to )?(?:buy|get)\\b|\\bkahan (?:se )?(?:kharid|buy)")
    private val AGAIN = Regex("^(?:ab|aur ab|ab ye|ab yeh|ye|yeh|ab isko|ab ise|ab ye wala|ab ye kya|ab yeh kya|dobara|phir se|fir se|ek baar aur|again)(?: (?:kya|dekho|dekh|batao|bata|dekh ke batao))?(?: $HAI)?(?: (?:cheez|chiz))?(?: $HAI)?$|^(?:ye|yeh|ya|ee) (?:kya|kia) (?:cheez|chiz|object|samaan)? ?$HAI(?: (?:$TELL))?$|^(?:what s|what is) (?:this|that)(?: now)?$|^(?:isko|ise|ye) (?:pehchano|pahchano|pehchan lo|identify karo)$|^(?:batao|bata) (?:ye|yeh) kya $HAI$")
    private val SAVE = Regex("^(?:(?:isko|ise|ye|yeh|photo|pic|is photo ko|isko photo)\\s+)?(?:save|sev|seve)(?: (?:kar|karo|kar do|kardo|kr|krdo|kar de|it|this))?$|^(?:save (?:this|it|photo|the photo))$|^(?:photo|pic) (?:save|rakh lo|rakh le)(?: (?:kar|karo|kar do))?$")
    private val LIVE_ON = Regex("^(?:live|live mode|lagatar|continuous)(?: (?:mode))? (?:on|chalu|start)(?: (?:karo|kar|kar do|kardo))?$|^(?:live dekhte raho|dekhte raho|lagatar batate raho|batate raho|keep (?:looking|describing))$")
    private val LIVE_OFF = Regex("^(?:live|live mode|lagatar)(?: (?:mode))? (?:off|band|stop)(?: (?:karo|kar|kar do|kardo))?$")
    private val FLIP = Regex("^(?:camera )?(?:flip|palto|palat|ulta|switch|ghuma)(?: (?:karo|kar|kar do|camera|do))?$|^(?:front|back|peeche|aage|selfie) (?:wala )?camera(?: (?:karo|kar|lagao|on karo))?$")
    private val CLOSE = Regex("^(?:camera )?(?:band|close|bas|ruk|ruko|stop|hatao)(?: (?:karo|kar|kar do|kardo|camera))?$")

    private val SCREEN_ONLY = setOf(Kind.CLOSE, Kind.LIVE_ON, Kind.LIVE_OFF, Kind.FLIP)
    fun inContextOnly(t: String): Ask? = when {
        CLOSE.matches(t) -> Kind.CLOSE
        LIVE_OFF.matches(t) -> Kind.LIVE_OFF
        LIVE_ON.matches(t) -> Kind.LIVE_ON
        SAVE.matches(t) -> Kind.SAVE
        FLIP.matches(t) -> Kind.FLIP
        WHERE.containsMatchIn(t) -> Kind.WHERE
        PRICE.containsMatchIn(t) && t.split(' ').size <= 9 -> Kind.PRICE
        MORE.matches(t) -> Kind.MORE
        AGAIN.matches(t) -> Kind.AGAIN
        else -> null
    }?.let { Ask(it, t) }

    /**
     * @param cameraContext the camera screen is open, or a camera answer is < 60 s old ([CameraCtx.active]).
     * Returns null for everything else (screen reading, selfie / photo click, torch …).
     */
    fun parse(raw: String, cameraContext: Boolean = false, screenOpen: Boolean = cameraContext): Ask? {
        val t = norm(raw)
        if (t.isBlank() || t.split(" ").size > 14) return null
        if (cameraContext) inContextOnly(t)?.let { a ->
            // close / live / flip only mean something while the camera screen is actually open
            if (!screenOpen && a.kind in SCREEN_ONLY) return null
            return a.copy(question = raw.trim())
        }
        if (NOT.containsMatchIn(t)) return null
        if (LOOK_RX.any { it.containsMatchIn(t) }) return Ask(Kind.LOOK, raw.trim())
        // with the camera open, any other short question about "ye/isko" is a question about the frame
        if (cameraContext && Regex("\\b(?:ye|yeh|isko|iske|iska|iski|is|ise|this|it)\\b").containsMatchIn(t) && t.split(' ').size <= 10 &&
            Regex("\\b(?:kya|kaise|kab|kitna|kitne|kaun|konsa|kis|kyu|kyun|safe|kha sakte|kha skte|use|asli|nakli|fake|real|what|how|is it)\\b").containsMatchIn(t))
            return Ask(Kind.ASK, raw.trim())
        return null
    }
}

/** "Camera context" for the follow-ups: the camera screen is open, or a camera answer is < 60 s old. */
object CameraCtx {
    const val WINDOW_MS = 60_000L
    @Volatile var screenOpen = false
    @Volatile var lastAnswerAt = 0L
    var clock: () -> Long = { System.currentTimeMillis() }
    fun active(): Boolean = screenOpen || (lastAnswerAt > 0 && clock() - lastAnswerAt in 0..WINDOW_MS)
    fun reset() { screenOpen = false; lastAnswerAt = 0L }
}

/** The Hinglish Gemini prompt for one camera frame (first look) and for follow-ups on the same frame. */
object CameraPrompt {
    const val SYSTEM = "Tum Friday ho, ek Hinglish phone assistant. User ne apne phone ke back camera se samne rakhi cheez ki photo li hai (ye screenshot nahi hai). " +
        "Sach bolo: jo photo mein dikh raha hai wahi batao, andaza ho to 'shayad' bolo, brand/model sirf tab jab logo/likha hua dikh raha ho. Markdown mat use karo."
    fun first(question: String, ocrHint: String = "", labelsHint: List<String> = emptyList()): String {
        val hints = (if (ocrHint.isNotBlank()) "\nPhoto pe padha gaya text (on-device OCR, galat ho sakta hai): " + ocrHint.take(400) else "") +
            (if (labelsHint.isNotEmpty()) "\nOn-device labels: " + labelsHint.take(5).joinToString(", ") else "")
        return "User ne poocha: \"${question.take(120)}\". Photo mein mukhya cheez pehchano aur SIRF ek JSON object do (koi aur text nahi), Hinglish (Roman) mein:\n" +
            "{\"naam\": \"ye kya hai (2-5 shabd)\", \"brand\": \"brand/model agar dikh raha ho, warna khali\", \"kaam\": \"kis kaam aata hai (1 line)\", " +
            "\"khaas\": [\"2-4 kaam ki baatein\"], \"daam\": \"agar product hai to India mein approx price range rupees mein (jaise ₹20-₹30), warna khali\", " +
            "\"savdhani\": \"khana/dawai/paudha/janwar/chemical/bijli ho to safety baat (dawai ki dose kabhi mat batao, doctor bolo), warna khali\", " +
            "\"label\": \"label/packet pe jo zaroori likha hai (naam, quantity, expiry, MRP) warna khali\", \"bol\": \"2-3 chhote sentences jo Friday bolega\"}" + hints
    }
    fun followUp(kind: CameraVisionParser.Kind, question: String, previous: String): String {
        val focus = when (kind) {
            CameraVisionParser.Kind.PRICE -> "Is cheez ka India mein approx daam batao (range, ₹ mein; online vs dukaan; variant/size ka farq). Pakka MRP tabhi bolo jab photo mein likha ho."
            CameraVisionParser.Kind.WHERE -> "Ye India mein kahan milega: kis type ki dukaan, online (Amazon/Flipkart/BigBasket/1mg jaisi jagah jo is cheez ke liye sahi ho). Koi link ya pata mat banao."
            CameraVisionParser.Kind.MORE -> "Is cheez ke baare mein aur kaam ki jaankari do (features, kaise use karein, tips, kuch interesting) jo pehle nahi bataya."
            else -> "Isi photo ke baare mein user ke sawal ka seedha jawab do."
        }
        return "Pehle tumne is photo ke baare mein bataya tha: \"${previous.take(600)}\". Ab user pooch raha hai: \"${question.take(120)}\". $focus " +
            "2-4 chhote sentences, Hinglish (Roman), JSON ya markdown nahi."
    }
}

/** Tolerant reader for the JSON Gemini returns (```json fences, extra words, plain text all handled). */
object CameraReply {
    data class Info(val naam: String = "", val brand: String = "", val kaam: String = "", val khaas: List<String> = emptyList(), val daam: String = "",
                    val savdhani: String = "", val label: String = "", val bol: String = "")
    private fun clean(s: String?) = (s ?: "").trim().let { if (Regex("^(?:-|n/?a|none|null|khali|nahi|nahin|kuch nahi|unknown|pata nahi)\\.?$", RegexOption.IGNORE_CASE).matches(it)) "" else it }
    fun parse(raw: String): Info? {
        val s = raw.trim().removePrefix("```json").removePrefix("```").removeSuffix("```").trim()
        val a = s.indexOf('{'); val b = s.lastIndexOf('}')
        if (a < 0 || b <= a) return null
        return try {
            val o = JSONObject(s.substring(a, b + 1))
            val k = o.optJSONArray("khaas")
            val khaas = if (k != null) (0 until k.length()).map { clean(k.optString(it)) }.filter { it.isNotBlank() } else listOfNotNull(clean(o.optString("khaas")).ifBlank { null })
            Info(clean(o.optString("naam")), clean(o.optString("brand")), clean(o.optString("kaam")), khaas.take(4), clean(o.optString("daam")),
                clean(o.optString("savdhani")), clean(o.optString("label")), clean(o.optString("bol"))).takeIf { it.naam.isNotBlank() || it.bol.isNotBlank() }
        } catch (_: Exception) { null }
    }
    fun card(i: Info): String = buildString {
        append("📷 ").append(i.naam.ifBlank { "Ye cheez" })
        if (i.brand.isNotBlank()) append("\n🏷️ ").append(i.brand)
        if (i.kaam.isNotBlank()) append("\n🛠️ ").append(i.kaam)
        i.khaas.forEach { append("\n• ").append(it) }
        if (i.daam.isNotBlank()) append("\n💰 India mein approx: ").append(i.daam)
        if (i.savdhani.isNotBlank()) append("\n⚠️ ").append(i.savdhani)
        if (i.label.isNotBlank()) append("\n🔤 Label: ").append(i.label)
    }
    fun spoken(i: Info): String = i.bol.ifBlank {
        listOf("Ye ${i.naam} hai" + (if (i.brand.isNotBlank()) ", ${i.brand}" else "") + ".", i.kaam, if (i.daam.isNotBlank()) "Daam approx ${i.daam}." else "", i.savdhani)
            .filter { it.isNotBlank() }.joinToString(" ")
    }
}

/** Offline names: ML Kit default labels / object classes → words he'd say. */
object CameraLabels {
    private val HI = mapOf("food" to "khaane ki cheez", "plant" to "paudha", "flower" to "phool", "dog" to "kutta", "cat" to "billi", "bird" to "chidiya",
        "fruit" to "phal", "vegetable" to "sabzi", "bottle" to "bottle", "cup" to "cup", "mobile phone" to "mobile phone", "computer" to "computer",
        "laptop" to "laptop", "car" to "car", "bicycle" to "cycle", "shoe" to "joota", "watch" to "ghadi", "glasses" to "chashma", "sunglasses" to "dhoop ka chashma",
        "book" to "kitaab", "paper" to "kagaz", "bag" to "bag", "handbag" to "handbag", "chair" to "kursi", "table" to "table", "bed" to "bed", "toy" to "khilona",
        "home good" to "ghar ka samaan", "fashion good" to "pehenne ka samaan", "place" to "jagah", "jewellery" to "gehna", "jewelry" to "gehna",
        "insect" to "keeda", "tree" to "ped", "cake" to "cake", "bread" to "bread", "money" to "paise / note", "musical instrument" to "baaja", "television" to "TV",
        "keyboard" to "keyboard", "headphones" to "headphone", "pillow" to "takiya", "sink" to "sink", "lamp" to "lamp", "clock" to "ghadi", "umbrella" to "chhata",
        "medicine" to "dawai", "pill" to "dawai ki goli", "pen" to "pen", "pencil" to "pencil", "scissors" to "kainchi", "hand" to "haath", "person" to "insaan",
        "selfie" to "chehra", "smile" to "muskaan", "packaged goods" to "packet wala samaan", "bowl" to "katori", "spoon" to "chammach", "flowerpot" to "gamla")
    /** ML Kit labels that are about the scene, not the thing (skipped when better labels exist). */
    private val VAGUE = setOf("room", "event", "metal", "pattern", "sky", "font", "darkness", "screenshot", "superhero", "nail", "hand", "flesh", "skin", "selfie", "smile", "person")
    fun hi(label: String): String = HI[label.lowercase(Locale.ROOT)] ?: label.lowercase(Locale.ROOT)
    fun rank(labels: List<Pair<String, Float>>): List<Pair<String, Float>> {
        val sorted = labels.filter { it.second >= 0.5f }.sortedByDescending { it.second }
        val good = sorted.filter { it.first.lowercase(Locale.ROOT) !in VAGUE }
        return if (good.isNotEmpty()) good else sorted
    }
    private val CAREFUL = Regex("food|fruit|vegetable|plant|flower|tree|mushroom|medicine|pill|drug|dog|cat|bird|insect|snake|spider|animal|chemical|battery|cake|bread|meal")
    fun careful(names: List<String>): Boolean = names.any { CAREFUL.containsMatchIn(it.lowercase(Locale.ROOT)) }
}

object CameraEngine {
    enum class Source(val label: String) { GEMINI("Gemini vision"), OFFLINE("on-device labels + OCR (offline)"), OFFLINE_OCR("on-device OCR only (offline)"), NOTHING("kuch pehchana nahi"), DARK("bahut andhera") }
    data class Input(val ask: CameraVisionParser.Ask, val hasKey: Boolean, val online: Boolean, val rateOk: Boolean = true, val previous: String = "",
                     val dark: Boolean = false, val labelerReady: Boolean = true)
    data class Answer(val spoken: String, val card: String, val source: Source, val note: String = "", val info: CameraReply.Info? = null)
    /** Thrown by the gemini seam: 429 = quota, 401/403 = key, 0 = no net. */
    class VisionError(val code: Int, msg: String) : Exception(msg)
    data class Seen(val labels: List<Pair<String, Float>> = emptyList(), val objects: List<String> = emptyList())

    private fun label(text: String): String = text.lines().map { it.trim() }.filter { it.length >= 2 && Regex("[A-Za-z0-9\\u0900-\\u097F]").containsMatchIn(it) }
        .sortedByDescending { it.length.coerceAtMost(30) }.take(3).joinToString(" · ").take(90)

    /**
     * Fallback order: Gemini vision (key + net + rate gate) → on-device labels / objects + OCR. [seen] and [ocr] run only when needed
     * (offline path) or as hints for Gemini when cheap; every failure is turned into a short honest note.
     */
    fun answer(i: Input, seen: (() -> Seen)?, ocr: (() -> String?)?, gemini: ((String) -> String)?): Answer {
        if (i.dark) return Answer("Bahut andhera hai, kuch dikh nahi raha. Thodi light karo ya cheez ko roshni mein lao.", "🌑 Bahut andhera — kuch nahi dikha", Source.DARK)
        val follow = i.ask.kind in setOf(CameraVisionParser.Kind.MORE, CameraVisionParser.Kind.PRICE, CameraVisionParser.Kind.WHERE, CameraVisionParser.Kind.ASK) && i.previous.isNotBlank()
        var note = ""
        val ocrText: String? by lazy { if (ocr != null) try { ocr() } catch (_: Exception) { null } else null }
        if (gemini != null && i.hasKey && i.online && i.rateOk) {
            try {
                val raw = gemini(if (follow) CameraPrompt.followUp(i.ask.kind, i.ask.question, i.previous) else CameraPrompt.first(i.ask.question)).trim()
                if (follow && raw.isNotBlank()) { val t = raw.replace(Regex("[*#`]"), "").trim(); return Answer(t, "📷 " + t, Source.GEMINI) }
                val info = CameraReply.parse(raw)
                if (info != null) return Answer(CameraReply.spoken(info), CameraReply.card(info), Source.GEMINI, info = info)
                if (raw.isNotBlank()) { val t = raw.replace(Regex("[*#`\\{\\}\"]"), "").trim(); return Answer(t, "📷 " + t, Source.GEMINI) }
                note = "Gemini ne khali jawab diya"
            } catch (e: VisionError) {
                note = when (e.code) { 429 -> "Aaj ka free Gemini quota khatam"; 401, 403 -> "Gemini key kaam nahi kar rahi"; 0 -> "Internet nahi mila"; else -> "Gemini se jawab nahi aaya (${e.code})" }
            } catch (e: Exception) { note = "Internet/Gemini nahi mila" }
        } else note = when { !i.hasKey -> "Gemini key nahi hai"; !i.online -> "Internet nahi hai"; !i.rateOk -> "Abhi abhi poocha tha (4 sec ruk ke Gemini)"; else -> "" }

        // ---- offline
        if (follow) {
            val why = when (i.ask.kind) { CameraVisionParser.Kind.PRICE -> "Daam"; CameraVisionParser.Kind.WHERE -> "Kahan milega ye"; else -> "Aur jaankari" }
            return Answer("$why batane ke liye internet aur Gemini key chahiye ($note). Abhi bas itna pata hai: ${i.previous.take(160)}", "📷 $why: internet + Gemini key chahiye\nℹ️ $note", Source.OFFLINE, note)
        }
        val s = if (seen != null && i.labelerReady) try { seen() } catch (_: Exception) { Seen() } else Seen()
        val ranked = CameraLabels.rank(s.labels)
        val names = (ranked.map { it.first } + s.objects).distinctBy { it.lowercase(Locale.ROOT) }
        val lbl = ocrText?.let { label(it) }.orEmpty()
        val honest = "Poori info (brand, daam, kaam) ke liye internet + Gemini key chahiye" + (if (note.isNotBlank() && note != "Gemini key nahi hai" && note != "Internet nahi hai") " — $note" else "") + "."
        val what = when {
            ranked.isEmpty() && s.objects.isEmpty() -> ""
            ranked.isNotEmpty() && ranked[0].second >= 0.7f -> "Mujhe lagta hai ye ${CameraLabels.hi(ranked[0].first)} hai"
            names.size >= 2 -> "Pakka nahi, shayad ${CameraLabels.hi(names[0])} ya ${CameraLabels.hi(names[1])} hai"
            else -> "Shayad ye ${CameraLabels.hi(names[0])} hai"
        }
        val careful = CameraLabels.careful(names)
        val safe = if (careful) " Khane, chhoone ya dawai lene se pehle pakka kar lena." else ""
        if (what.isBlank() && lbl.isBlank())
            return Answer("Main pakka nahi pehchan paaya. Cheez ko thoda paas aur roshni mein rakho. $honest", "📷 Pehchan nahi paaya\nℹ️ ${note.ifBlank { "offline" }} → on-device try kiya", Source.NOTHING, note)
        val spoken = when {
            what.isNotBlank() && lbl.isNotBlank() -> "$what, label pe '$lbl' likha hai."
            what.isNotBlank() -> "$what."
            else -> "Pehchan to pakki nahi, par is pe '$lbl' likha hai."
        } + safe + " " + honest
        val card = buildString {
            append("📷 ").append(if (what.isNotBlank()) what.removePrefix("Mujhe lagta hai ye ").removeSuffix(" hai").replaceFirstChar { it.uppercase() } else "Pakka nahi")
            if (ranked.isNotEmpty()) append("\n🔎 ").append(ranked.take(4).joinToString(" · ") { "${CameraLabels.hi(it.first)} ${(it.second * 100).toInt()}%" })
            if (lbl.isNotBlank()) append("\n🔤 Label: ").append(lbl)
            if (careful) append("\n⚠️ Khane/chhoone/dawai se pehle pakka kar lena")
            append("\nℹ️ Offline andaza · ").append(note.ifBlank { "on-device" }).append(" → poori info ke liye net + key")
        }
        return Answer(spoken.trim(), card, if (ranked.isEmpty() && s.objects.isEmpty()) Source.OFFLINE_OCR else Source.OFFLINE, note)
    }
}

/** Steady-frame detector on tiny luma signatures (16x12 = 192 samples, 0..255). */
class SteadyMeter(val holdMs: Long = 1200L, val still: Int = 8, val change: Int = 22) {
    private var last: IntArray? = null
    private var steadySince = -1L
    var lastDescribed: IntArray? = null
    companion object {
        fun diff(a: IntArray, b: IntArray): Int { if (a.size != b.size || a.isEmpty()) return 255; var s = 0L; for (k in a.indices) s += kotlin.math.abs(a[k] - b[k]); return (s / a.size).toInt() }
        fun mean(a: IntArray): Int = if (a.isEmpty()) 0 else a.sum() / a.size
    }
    /** Feed one frame; true once the view has been still for [holdMs]. */
    fun feed(sig: IntArray, now: Long): Boolean {
        val p = last; last = sig
        if (p == null || diff(p, sig) > still) { steadySince = now; return false }
        if (steadySince < 0) steadySince = now
        return now - steadySince >= holdMs
    }
    /** Live mode: steady AND clearly different from the last frame we described ("ab ye?"). */
    fun isNew(sig: IntArray): Boolean { val d = lastDescribed ?: return true; return diff(d, sig) >= change }
    fun described(sig: IntArray) { lastDescribed = sig.copyOf(); steadySince = -1L; last = null }
    fun reset() { last = null; steadySince = -1L }
}

/** Max one Gemini call per [gapMs] (live mode). */
class VisionRate(val gapMs: Long = 4000L) {
    private var lastAt = Long.MIN_VALUE / 2
    fun allow(now: Long): Boolean = now - lastAt >= gapMs
    fun mark(now: Long) { lastAt = now }
    fun waitMs(now: Long): Long = (gapMs - (now - lastAt)).coerceAtLeast(0)
}

/** Live mode stops itself after [idleMs] with nothing new described. */
class LiveIdle(val idleMs: Long = 60_000L) {
    var on = false; private set
    private var lastNewAt = 0L
    fun start(now: Long) { on = true; lastNewAt = now }
    fun stop() { on = false }
    fun sawNew(now: Long) { lastNewAt = now }
    /** True exactly once when the idle window has passed (and turns live off). */
    fun tick(now: Long): Boolean { if (on && now - lastNewAt >= idleMs) { on = false; return true }; return false }
}
