package com.nishant.jarvis

/** Everything JARVIS can do locally. Anything else goes to the AI. */
sealed class Cmd {
    data class RemoteToggle(val on: Boolean) : Cmd()
    object RemoteWaSummary : Cmd()
    /** v1.19: trip planner ("Manali bike se 3 din 8000 budget") and live crypto/currency rates. */
    data class Trip(val text: String) : Cmd()
    object SelfCheck : Cmd()   // v1.20 "self check karo"
    data class Rates(val text: String) : Cmd()
    data class OpenApp(val name: String) : Cmd()
    data class Call(val name: String) : Cmd()
    data class WaCall(val name: String, val video: Boolean) : Cmd()
    data class WaMessage(val name: String, val message: String?) : Cmd()
    data class Torch(val on: Boolean?) : Cmd()
    data class Volume(val op: Level, val pct: Int? = null) : Cmd()
    data class Brightness(val op: Level, val pct: Int? = null) : Cmd()
    data class Panel(val which: PanelType) : Cmd()
    data class Global(val action: GlobalAction) : Cmd()
    object Time : Cmd()
    object Date : Cmd()
    object Battery : Cmd()
    data class Alarm(val hour: Int?, val minute: Int, val inMinutes: Int? = null) : Cmd()
    data class Timer(val seconds: Int) : Cmd()
    data class Weather(val city: String?) : Cmd()
    data class News(val topic: String?) : Cmd()
    data class YouTube(val query: String) : Cmd()
    data class WebSearch(val query: String) : Cmd()
    data class Tap(val text: String, val long: Boolean = false) : Cmd()
    data class Scroll(val down: Boolean) : Cmd()
    data class Swipe(val dir: String) : Cmd()
    data class Type(val text: String) : Cmd()
    data class ScreenSearch(val text: String) : Cmd()
    object ReadScreen : Cmd()
    /** v1.38: "Jarvis mere samne kya hai" → live camera vision (and its follow-ups while the camera is in context). */
    data class CameraLook(val text: String) : Cmd()
    data class Edit(val op: EditOp) : Cmd()
    object Stop : Cmd()
    object Sleep : Cmd()
    object ClearChat : Cmd()
    object Empty : Cmd()
    // v1.16 brain: long-term memory, local maths, device info, photo Q&A
    data class Remember(val fact: String) : Cmd()
    object Recall : Cmd()
    data class Forget(val what: String) : Cmd()
    data class Maths(val text: String) : Cmd()
    object DeviceInfo : Cmd()
    data class ImageAsk(val question: String, val camera: Boolean) : Cmd()
    data class Ai(val text: String) : Cmd()
    /** v1.1: free image generation. [via]/[to] are filled when the same sentence also says where to send it. */
    data class GenImage(val prompt: String, val via: SendVia? = null, val to: String? = null) : Cmd()
    /** v1.1: a 3D model of anything. */
    data class Gen3D(val subject: String, val via: SendVia? = null, val to: String? = null, val hq: Boolean = false) : Cmd()
    /** v1.15: a whole 3D scene (many objects + lights + sky) in the 3D Scene Studio; blank = open the studio. */
    data class SceneMake(val prompt: String) : Cmd()
    /** v1.15: reel export of the current 3D scene ("scene ka video banao"). */
    object SceneVideo : Cmd()
    /** v1.1: send the last image / 3D model. [to] null = himself (or the share sheet). */
    data class SendLast(val via: SendVia, val to: String? = null) : Cmd()
    object Gallery : Cmd()
    /** v1.2: switch the HUD between the orb and the 3D talking face. */
    data class FaceMode(val on: Boolean) : Cmd()
    /** v1.3: "isko parts mai convert kar do" outside the 3D screen: open the last 3D model in parts mode. */
    object Parts3D : Cmd()
    /** v1.3: voice settings by voice. mode natural|phone, voice = Edge voice id, speedDelta relative, speed absolute. */
    data class VoiceSet(val mode: String? = null, val voice: String? = null, val speedDelta: Float? = null,
                        val speed: Float? = null, val test: Boolean = false, val openSettings: Boolean = false) : Cmd()
    /** v1.4: switch between JARVIS and FRIDAY ("jarvis" | "friday"); [then] = the rest of the sentence to run after. */
    data class Persona(val who: String, val then: String? = null) : Cmd()
    /** v1.13: open EDITH (the AI coder) with an optional build request ("mujhe ek website chahiye ..."). */
    data class Edith(val request: String?) : Cmd()
    /** v1.14 Power Pack: dashboard, screen analysis, wallpaper, reminders, files, app-lock, HUD, character mode, music keys, DND... */
    data class Power(val op: String, val arg: String = "") : Cmd()
    /** v1.4: FRIDAY auto video editor ("shorts bana do", "video edit karo"). */
    object AutoEdit : Cmd()
    /** v1.5: "is video jaisa edit karo" (name = null → pick a reference) / "MrBeast style mein edit karo" (saved style). */
    data class AutoEditRef(val style: String?) : Cmd()
    /** v1.4: title/description/hashtags of the last edit. */
    object VideoMeta : Cmd()
    /** v1.4: placeholder for v1.5 (FRIDAY channel report). */
    object ChannelReport : Cmd()
}

enum class SendVia { WHATSAPP, EMAIL }

enum class Level { UP, DOWN, MUTE, UNMUTE, MAX, MIN, SET, AUTO }
enum class PanelType { WIFI, BLUETOOTH, INTERNET, HOTSPOT, LOCATION, AIRPLANE, SETTINGS, DISPLAY, SOUND }
enum class GlobalAction { SCREENSHOT, HOME, BACK, RECENTS, NOTIFICATIONS, QUICK_SETTINGS, LOCK, POWER }
enum class EditOp { COPY, PASTE, CUT, SELECT_ALL, CLEAR, ENTER }

object CommandParser {

    val WAKE_WORDS = listOf(
        "jarvis", "jaarvis", "jarvish", "jarwis", "jervis", "jarvees", "jarviz", "jarbis",
        "javis", "charvis", "garvis", "travis jarvis", "jarvi", "jaarvees", "jaarvish"
    )

    private val LEAD = Regex("^(?:(?:hey|hi|hello|ok|okay|oye|arey|haan|and|then|acha|achha|accha)\\s+)*")
    private val FILLER_END = Regex("(?:\\s+(?:please|plz|pls|yaar|yar|bhai|boss|na|jaldi|zara|jara|abhi|now|for me|mere liye))+$")
    private val FILLER_START = Regex("^(?:(?:please|plz|pls|zara|jara|jaldi|bhai|yaar|can you|could you|will you|would you|tum|aap)\\s+)+")

    /** Returns text after the wake word, or null when no wake word is present. */
    fun afterWakeWord(raw: String): String? {
        val t = TextUtil.normalize(raw)
        val words = t.split(" ")
        for ((i, w) in words.withIndex()) {
            if (isWakeToken(w)) {
                val rest = words.drop(i + 1).joinToString(" ").trim()
                // v1.4: "Friday ..." wakes too and hands the sentence to FRIDAY
                return if (VideoParser.isFridayToken(w)) ("friday $rest").trim() else if (EdithParser.isEdithToken(w)) ("edith $rest").trim() else rest
            }
        }
        return null
    }

    /** v1.4: which name woke us ("jarvis" / "friday"), or null. */
    fun wakeName(raw: String): String? {
        for (w in TextUtil.normalize(raw).split(" ")) {
            if (VideoParser.isFridayToken(w)) return "friday"
            if (EdithParser.isEdithToken(w)) return "edith"
            if (isWakeToken(w)) return "jarvis"
        }
        return null
    }

    fun isWakeToken(w: String): Boolean {
        if (w.length < 4) return false
        if (VideoParser.isFridayToken(w)) return true
        if (EdithParser.isEdithToken(w)) return true
        if (WAKE_WORDS.contains(w)) return true
        if (w.startsWith("jarv") || w.startsWith("jaarv")) return true
        return TextUtil.ratio(w, "jarvis") >= 0.8
    }

    fun clean(raw: String): String {
        var t = TextUtil.normalize(raw)
        val words = t.split(" ").toMutableList()
        while (words.isNotEmpty() && (isWakeToken(words[0]) || words[0] in setOf("hey", "ok", "okay", "oye", "hi", "hello"))) words.removeAt(0)
        t = words.joinToString(" ")
        t = t.replace(LEAD, "").replace(FILLER_START, "").replace(FILLER_END, "").trim()
        return t
    }

    private fun has(t: String, vararg words: String): Boolean = words.any { w ->
        Regex("(?:^|\\s)" + Regex.escape(w) + "(?:$|\\s)").containsMatchIn(t)
    }

    fun isSelfCheck(raw: String): Boolean = Regex("(?i)\\b(?:self[\\s-]*check|selfcheck|self\\s*test|diagnos\\w*|app\\s+(?:ka\\s+)?check(?:up)?\\s+(?:karo|kar|chalao)|kya\\s+kya\\s+(?:kaam\\s+)?nahi\\s+kar\\s+raha)\\b").containsMatchIn(raw)
    fun isTrip(raw: String): Boolean = TripParser.isTripRequest(raw) &&
        (Regex("(?i)\\b(?:trip|tour|road\\s*trip|trip\\s*planner|yatra|safar|ghumne|ghoomne|ghumna|ghoomna|vacation|holiday|outing)\\b").containsMatchIn(raw) || TripParser.parse(raw).req.to != null)

    private fun wc(t: String) = if (t.isBlank()) 0 else t.split(" ").size

    private const val V_DO = "(?:\\s+(?:karo|kar do|kardo|kar de|karde|kijiye|karna|kariye|karein|karen|do|de|dijiye|dena|na))*"
    /** v1.61.3: every open-an-app verb he uses ("open kar do", "kholiye", "kholna", "chalu karo", "chala do", "start karo") — one set for ANY app. */
    private const val OPEN_V = "(?:open|khol|kholo|kholiye|kholie|kholiyo|kholna|kholnaa|khol do|khol de|kholdo|khol dijiye|launch|start|chalu|chaalu|chalao|chala do|chalado|chala de|chalaao)"
    private const val POSS = "(?:(?:mera|meri|mere|apna|apni|apne|my)\\s+)"

    private val FACE_ON = Regex(
        "^(?:(?:can you |please |ab |zara |jara )?(?:show|show me|dikhao|dikha do|dikhado|dikhaiye)? ?(?:your|apna|apni|apka|apki|tumhara|tumhari|aapka|aapki|tera|teri|mujhe apna|mujhe apni|mujhe)? ?" +
        "(?:face|chehra|chehera|chehara|cheehra|chera|shakal|shakl|surat|soorat|sorat|mukh|mooh|moh|muh|munh)" +
        "(?: (?:dikhao|dikha do|dikhado|dikhaao|dikhau|dikhaiye|dikha|dikhana|dikha de|dikhade|show karo|show|mode|mode on|mode chalu karo|on karo|on|wala mode|lagao|pe ao|mein ao))?" +
        "|show (?:me )?(?:your|ur) (?:face|real face|3d face)|face mode(?: on| chalu| on karo| activate)?|activate face mode|switch to face(?: mode)?|3d face(?: mode| dikhao| on)?|hologram face(?: dikhao)?|turn into (?:a )?face)$"
    )
    private val FACE_OFF = Regex(
        "^(?:orb mode(?: on| chalu| on karo| activate)?|orb|orb dikhao|orb dikha do|orb wapas(?: lao| karo| ao)?|wapas orb(?: ban jao| mode| dikhao)?|back to orb(?: mode)?|switch to orb(?: mode)?|orb ban jao|" +
        "(?:face|chehra|chehera|chehara|chera|shakal|shakl|3d face) (?:hatao|hata do|hatado|band karo|band kar do|chhupao|chupao|off|off karo|hide karo|mode off|mode band karo)|" +
        "face mode (?:off|band|band karo|hatao)|hide (?:your )?face|apna (?:chehra|face) (?:hatao|chhupao|chupao)|apni shakal (?:hatao|chhupao|chupao))$"
    )

    /** "show your face" / "chehra dikhao" -> face on; "orb mode" / "face hatao" -> off. */
    fun faceMode(t: String): Cmd? {
        // squash doubled vowels so Devanagari transliterations ("aapkaa chehraa dikhaao") match too
        val s = t.replace(Regex("\\s+"), " ").trim().replace(Regex("([aeiou])\\1+"), "$1")
        if (FACE_OFF.matches(s)) return Cmd.FaceMode(false)
        if (FACE_ON.matches(s) && Regex("face|chehra|chehera|chehara|cheehra|chera|shakal|shakl|surat|soorat|mukh|mooh|muh").containsMatchIn(s)) {
            // a bare noun like "face" / "muh" alone is not a command
            if (Regex("^(?:face|chehra|shakal|surat|mukh|mooh|muh|shakl|chera)$").matches(s)) return null
            return Cmd.FaceMode(true)
        }
        return null
    }

    fun parse(raw0: String): Cmd {
        // v1.5: Devanagari keywords -> Roman, compound "WhatsApp kholke X ko msg bhej de ki ..." -> canonical (AppCmd.kt)
        val raw = AppCmd.preNormalize(IshaAlias.toEdith(raw0))   // v1.65.1: ISHA = the coder persona
        // v1.38: "mere samne kya hai" / "camera se dekh" / (camera open) "ye kya cheez hai", "aur batao", "kitne ka hai" → camera vision, before rates / screen reading
        if (CameraVisionParser.parse(raw0, CameraCtx.active(), CameraCtx.screenOpen) != null) return Cmd.CameraLook(raw0.trim())
        if (Regex("""(?i)\bremote\s+jarvis\s+(?:on|chalu|start)\s*(?:karo|kar do)?""").containsMatchIn(raw)) return Cmd.RemoteToggle(true)
        if (Regex("""(?i)\bremote\s+jarvis\s+(?:off|band|stop)\s*(?:karo|kar do)?""").containsMatchIn(raw)) return Cmd.RemoteToggle(false)
        if (Regex("""(?i)(?:whatsapp|wa)\s+(?:summary|summarize|ka summary|ke unread|unread chats)""").containsMatchIn(raw)) return Cmd.RemoteWaSummary
        // v1.19: "bitcoin ka rate", "dollar kitne ka hai"; trip asks need a destination or an explicit trip word
        if (isSelfCheck(raw)) return Cmd.SelfCheck
        if (MarketRates.query(raw)) return Cmd.Rates(raw)
        if (isTrip(raw)) return Cmd.Trip(raw)
        // v1.15: 3D Scene Studio ("3D scene banao desk pe laptop…", "scene ka video banao", "3d scene kholo") before 3D models / video work
        if (SceneIntent.isVideoRequest(raw)) return Cmd.SceneVideo
        SceneIntent.sceneRequest(raw)?.let { p -> return Cmd.SceneMake(p.replace(Regex("^(?:kholo|khol do|open|open karo|dikhao|studio)\\b.*"), "").trim()) }
        // v1.16: "yaad rakhna …", "kya yaad hai mere baare mein", "bhool jao …", "25 guna 4", "is photo mein kya hai", "android version"
        // v1.37: "Jarvis screen par kya hai" / "screen pe kya likha hai" / "ye kya hai" / "screen padh" → read the screen (before photo Q&A)
        if (ScreenReadParser.parse(raw0) != null || ScreenReadParser.parse(raw) != null) return Cmd.ReadScreen
        BrainParser.parse(raw)?.let { return it }
        PowerParser.parse(raw)?.let { return it }
        AppCmd.parse(raw)?.let { return it }
        // v1.13: EDITH ("EDITH ...", "mujhe ek website chahiye", "todo app bana do") before FRIDAY
        EdithParser.parse(TextUtil.normalize(raw))?.let { return it }
        // v1.4: persona switch / FRIDAY video work first (needs the name, which clean() strips)
        VideoParser.parse(TextUtil.normalize(raw))?.let { return it }
        // "JARVIS wali awaaz" = the British JARVIS voice (clean() would strip the name)
        if (Regex("^(?:hey |ok )?(?:jarvis|asli jarvis) (?:wali|wala|jaisi|ki|jaisa) (?:voice|awaaz|awaz|aawaz|aawaaz)(?: .*)?$").matches(TextUtil.normalize(raw)))
            return Cmd.VoiceSet(mode = "natural", voice = "en-GB-RyanNeural")
        // v1.62 (voice audit row 78): "friday ki awaaz badlo" = the voice picker (was: "awaaz" = volume up)
        // v1.63: "EDITH ki awaaz badlo" opens the picker on EDITH's tab (her 30 Gemini voices on top)
        Regex("\\b(jarvis|friday|edith|teri|tumhari|tera|apni|iski|uski)\\s+(?:ki\\s+|wali\\s+|ka\\s+)?(?:awaaz|awaz|aawaz|aawaaz|voice)\\s+(?:badlo|badal do|badal de|badal|change|change karo|dusri karo|nayi karo|chuno)\\b").find(TextUtil.normalize(raw))?.let { m ->
            return Cmd.Power("voices", m.groupValues[1].takeIf { it in setOf("jarvis", "friday", "edith") } ?: "") }
        val t = clean(raw)
        if (t.isBlank()) return Cmd.Empty
        // v1.61.3 (audit row 2): a bare "whatsapp" / "whatsapp business" = open it (was: SendLast → "koi image nahi banaya")
        if (Regex("^$POSS?$WA(?:\\s+business)?$").matches(t)) return Cmd.OpenApp(t.replace(Regex("^$POSS"), "").replace(Regex("^(?:whats app|watsapp|whatsap|vatsap|vhatsap|vhatsaep|whatsaap|wa)\\b"), "whatsapp"))

        // ---- stop / sleep / memory
        if (Regex("^(?:stop|ruko|ruk|ruk jao|bas|bas karo|chup|chup raho|chup ho jao|shut up|cancel|quiet|silence|be quiet|enough|rehne do|rahne do|kuch nahi|nothing|never mind|nevermind|stop talking|bolna band karo)$").matches(t)) return Cmd.Stop
        if (Regex("^(?:go to sleep|so jao|sleep|sleep mode|stop listening|band ho jao|offline|offline ho jao|deactivate|sunna band karo|aaram karo|good night jarvis)$").matches(t)) return Cmd.Sleep
        if (Regex("^(?:new chat|clear chat|clear memory|reset chat|sab bhool jao|bhool jao|forget everything)$").matches(t)) return Cmd.ClearChat

        // ---- v1.2 face / orb mode
        faceMode(t)?.let { return it }

        // ---- v1.3 voice settings + 3D parts
        voiceSet(t)?.let { return it }
        if (PartsParser.isExplode(t)) return Cmd.Parts3D

        // ---- v1.1 creations (before tap/type/whatsapp so "draw a car" or "3d car banao" are not screen commands)
        if (Regex("^(?:(?:open |show )?(?:jarvis gallery|my creations|creations|meri creations|generated images|meri images|meri banai images|banai hui images|banayi hui images|mere 3d models|my 3d models|3d models|3d gallery|image history|creation history)(?: (?:dikhao|dikha do|kholo|khol do|open karo|show|open))?)$").matches(t)) return Cmd.Gallery
        generation(t)?.let { return it }
        sendLast(t)?.let { return it }

        // ---- screen edits
        when {
            Regex("^(?:copy|copy karo|copy kar do|copy it|copy this|ye copy karo|isko copy karo)$").matches(t) -> return Cmd.Edit(EditOp.COPY)
            Regex("^(?:paste|paste karo|paste kar do|paste it|paste here|yahan paste karo)$").matches(t) -> return Cmd.Edit(EditOp.PASTE)
            Regex("^(?:cut|cut karo|cut kar do)$").matches(t) -> return Cmd.Edit(EditOp.CUT)
            Regex("^(?:select all|sab select karo|select all karo|sabko select karo)$").matches(t) -> return Cmd.Edit(EditOp.SELECT_ALL)
            Regex("^(?:clear|clear text|clear karo|text clear karo|text mitao|mitao|delete text|delete|sab mita do|erase)$").matches(t) -> return Cmd.Edit(EditOp.CLEAR)
            Regex("^(?:enter|press enter|enter dabao|enter karo|enter press karo|submit|ok dabao)$").matches(t) -> return Cmd.Edit(EditOp.ENTER)
        }

        // ---- read screen
        if ((has(t, "screen", "screenshot") && Regex("(?:read|padho|padh|batao|bata|analyse|analyze|analysis|samjhao|summary|summarise|summarize|kya hai|kya likha)").containsMatchIn(t) && !has(t, "lo", "le lo", "lelo", "take")) ||
            Regex("^(?:what(?:s| is) on (?:my |the )?screen.*|screen (?:pe|par) kya hai.*|read (?:this|the screen|screen|this screen)|ye padho|isko padho|ye kya hai|is(?:ko|e)? summari[sz]e (?:karo|kar do)|summari[sz]e (?:this|karo)|is screen (?:pe|par) kya hai.*|ispe kya likha hai)$").matches(t)
        ) return Cmd.ReadScreen

        // ---- tap / click / long press
        Regex("^(?:long press|long tap|hold|long click)\\s+(?:on\\s+)?(.+)$").matchEntire(t)?.let { return Cmd.Tap(it.groupValues[1].trim(), long = true) }
        Regex("^(.+?)\\s+(?:pe|par|ko)\\s+(?:long press|long tap|der tak dabao|hold)$V_DO$").matchEntire(t)?.let { return Cmd.Tap(it.groupValues[1].trim(), long = true) }
        val tapTarget = Regex("^(?:tap|click|press|select|touch)\\s+(?:on\\s+)?(?:the\\s+)?(.+?)(?:\\s+button)?$").matchEntire(t)?.groupValues?.get(1)
            ?: Regex("^(.+?)\\s+(?:pe|par|ko|wale button)\\s+(?:tap|click|press|touch)$V_DO$").matchEntire(t)?.groupValues?.get(1)
            ?: Regex("^(.+?)\\s+(?:button\\s+)?(?:dabao|daba do|dabaiye|dabaao|daba de|click karo|tap karo)$").matchEntire(t)?.groupValues?.get(1)
        if (tapTarget != null) {
            val target = tapTarget.trim()
            when (target) {
                "home", "home button" -> return Cmd.Global(GlobalAction.HOME)
                "back", "back button" -> return Cmd.Global(GlobalAction.BACK)
                "recent", "recents", "recent apps" -> return Cmd.Global(GlobalAction.RECENTS)
                "enter" -> return Cmd.Edit(EditOp.ENTER)
                "power", "power button" -> return Cmd.Global(GlobalAction.POWER)
            }
            return Cmd.Tap(target)
        }

        // ---- scroll / swipe
        if (has(t, "scroll") || Regex("^(?:neeche|niche|nichay|upar|oopar|ooper) (?:jao|karo|chalo|scroll karo|le jao)$").matches(t)) {
            val up = Regex("(?:up|upar|oopar|ooper|uppar|top)").containsMatchIn(t)
            return Cmd.Scroll(down = !up)
        }
        Regex("^(?:swipe)\\s+(left|right|up|down)$").matchEntire(t)?.let { return Cmd.Swipe(it.groupValues[1]) }
        Regex("^(left|right|up|down|baaye|baye|daaye|daye|bayen|dayen|upar|neeche)\\s+swipe$V_DO$").matchEntire(t)?.let {
            val d = when (it.groupValues[1]) { "baaye", "baye", "bayen" -> "left"; "daaye", "daye", "dayen" -> "right"; "upar" -> "up"; "neeche" -> "down"; else -> it.groupValues[1] }
            return Cmd.Swipe(d)
        }

        // ---- type
        // v1.61.3 (audit row 36): "hello type karo" — clean() drops the greeting in front, so nothing but "type karo" was left (typed "karo")
        if (Regex("^(?:type|likh|likho)(?:\\s+(?:karo|kar do|kardo|kar de|do|de))?$").matches(t)) {
            val pre = TextUtil.normalize(raw).split(" ").dropWhile { isWakeToken(it) }.joinToString(" ")
            Regex("^(.+?)\\s+(?:type|likh|likho)(?:\\s+(?:karo|kar do|kardo|kar de|do|de))?$").matchEntire(pre)?.let { return Cmd.Type(it.groupValues[1].trim()) }
        }
        Regex("^(?:type|write|likho|likhiye|likh do|type karo)\\s+(.+)$").matchEntire(t)?.let { return Cmd.Type(rawTail(raw, it.groupValues[1])) }
        Regex("^(.+?)\\s+(?:type karo|type kar do|type kardo|likho|likh do|likhiye|likh de)$").matchEntire(t)?.let { return Cmd.Type(it.groupValues[1]) }

        // v1.61.3 (audit row 38, advertised "screen pe price dhundo"): ON-SCREEN find, never a Google search for "screen pe price"
        Regex("^(?:is\\s+|ye\\s+)?(?:screen|page|isi screen)\\s+(?:pe|par|mein|me|main)\\s+(.+?)\\s+(?:dhundo|dhoondo|dhundho|dhoondho|khojo|search|sarch|find|dikhao|kahan hai|kaha hai)$V_DO$").matchEntire(t)?.let { return Cmd.ScreenSearch(it.groupValues[1].trim()) }
        Regex("^(?:find|search)\\s+(.+?)\\s+on\\s+(?:the\\s+)?screen$").matchEntire(t)?.let { return Cmd.ScreenSearch(it.groupValues[1].trim()) }
        // ---- youtube / google (before screen-search and open)
        youtube(t)?.let { return it }
        google(t)?.let { return it }

        // ---- search on current screen
        Regex("^search\\s+(?:for\\s+)?(.+)$").matchEntire(t)?.let { return Cmd.ScreenSearch(it.groupValues[1]) }
        Regex("^(.+?)\\s+(?:search|sarch|serch|dhundo|khojo)$V_DO$").matchEntire(t)?.let {
            // v1.62 (voice audit row 50/39): "iphone ka sasta price dhundo" / "best phone search karo" are web searches; only "screen pe X dhundo" (or a
            // bare 1-2 word "X dhundo" while an app is open) searches the screen
            val q = it.groupValues[1]
            if (!Regex("\\b(?:screen|isme|is page|page pe|yahan)\\b").containsMatchIn(t) && (q.split(" ").size >= 3 || Regex("\\b(?:price|sasta|sasti|daam|rate|kitne ka|best|review|kahan|near me|paas)\\b").containsMatchIn(q)))
                return Cmd.WebSearch(q)
            return Cmd.ScreenSearch(q) }

        // ---- whatsapp
        whatsApp(t)?.let { return it }

        // ---- torch
        if (Regex("(?:torch|tourch|torchlight|flashlight|flash light|flash|tarch|torach|light)").containsMatchIn(t) &&
            (has(t, "torch", "tourch", "torchlight", "flashlight", "flash", "tarch", "torach") || Regex("^(?:light) (?:on|off|jalao|band karo|bujhao)").containsMatchIn(t))
        ) {
            val off = Regex("(?:\\boff\\b|\\bof\\b|band|bujha|bujhao|bujhado|stop|disable|bnd)").containsMatchIn(t)
            val on = Regex("(?:\\bon\\b|\\bonn\\b|jala|jalao|jalado|chalu|start|enable|chala|chalao)").containsMatchIn(t)
            return Cmd.Torch(if (off) false else if (on) true else null)
        }

        // ---- volume
        if (Regex("(?:volume|valume|volum|awaz|aawaz|awaaz|aavaj|avaaz|avaz|aawaaz|sound|vol)").containsMatchIn(t) && wc(t) <= 8 && !has(t, "notification sound", "ringtone")) {
            return Cmd.Volume(level(t), pct(t))
                .let { if (it.op == Level.SET && it.pct == null) Cmd.Volume(Level.UP) else it }
        }
        if (Regex("^(?:mute|mute karo|mute kar do|silent|silent karo|unmute|unmute karo)$").matches(t)) {
            return Cmd.Volume(if (t.startsWith("un")) Level.UNMUTE else Level.MUTE)
        }

        // ---- brightness
        if (Regex("(?:brightness|brightnes|britness|brightnees|roshni|chamak|screen light|display light|screen ki light)").containsMatchIn(t) && wc(t) <= 8) {
            val l = level(t)
            val p = pct(t)
            if (has(t, "auto", "automatic", "adaptive")) return Cmd.Brightness(Level.AUTO)
            return if (l == Level.SET && p == null) Cmd.Brightness(Level.UP) else Cmd.Brightness(if (l == Level.MUTE) Level.MIN else l, p)
        }

        // v1.61.3 (audit rows 4, 50 + advertised "phone ki info batao"): the PHONE's settings / info (never a call to "ki info batao")
        if (Regex("^(?:$POSS)?(?:phone|mobile|android|system|fone)(?: ki| ka| ke)? (?:settings?|setting app)(?: (?:kholo|khol do|open karo|open kar do|open|dikhao|chalu karo))?$").matches(t)) return Cmd.Panel(PanelType.SETTINGS)
        if (wc(t) <= 8 && Regex("^(?:$POSS)?(?:phone|mobile|device|fone)(?: ki| ka| ke)? (?:info|information|jaankari|jankari|details?|specs?|specification|model|storage|ram)(?: (?:batao|bata do|dikhao|do|kya hai|check karo))?$").matches(t)) return Cmd.DeviceInfo
        // ---- settings panels
        if (wc(t) <= 7) {
            when {
                Regex("(?:wifi|wi fi|wi-fi|vifi|wai fai|wireless)").containsMatchIn(t) -> return Cmd.Panel(PanelType.WIFI)
                Regex("(?:bluetooth|blue tooth|bluetoot|blutooth|bluetuth)").containsMatchIn(t) -> return Cmd.Panel(PanelType.BLUETOOTH)
                Regex("(?:hotspot|hot spot)").containsMatchIn(t) -> return Cmd.Panel(PanelType.HOTSPOT)
                Regex("(?:mobile data|internet|data on|data off|data chalu|data band|net on|net off|net chalu|net band)").containsMatchIn(t) -> return Cmd.Panel(PanelType.INTERNET)
                Regex("(?:airplane|aeroplane|flight mode|aeroplane mode|airplane mode)").containsMatchIn(t) -> return Cmd.Panel(PanelType.AIRPLANE)
                Regex("(?:\\bgps\\b|location setting|location on|location off|location chalu|location band)").containsMatchIn(t) -> return Cmd.Panel(PanelType.LOCATION)
                Regex("^(?:display settings?|display setting kholo)$").matches(t) -> return Cmd.Panel(PanelType.DISPLAY)
                Regex("^(?:sound settings?)$").matches(t) -> return Cmd.Panel(PanelType.SOUND)
            }
        }

        // ---- global actions
        if (Regex("(?:screenshot|screen shot|screen capture|screenshort|\\bss\\b|screen ka photo|screen ki photo|screen ki pic|screen ka pic|screen ki tasveer)").containsMatchIn(t) && wc(t) <= 6) return Cmd.Global(GlobalAction.SCREENSHOT)
        if (has(t, "lock") && !has(t, "unlock") && wc(t) <= 6 && Regex("(?:lock (?:the )?(?:screen|phone|mobile|device)|(?:screen|phone|mobile) (?:ko )?lock|^lock(?: karo| kar do| kardo)?$)").containsMatchIn(t)) return Cmd.Global(GlobalAction.LOCK)
        if (Regex("^(?:go )?(?:to )?home(?: screen)?(?: (?:pe|par|par))?(?: (?:jao|chalo|le chalo|karo|button))?$").matches(t)) return Cmd.Global(GlobalAction.HOME)
        if (Regex("^(?:go back|back|back jao|back karo|back button|peeche|piche|pichhe|peechhe|wapas|vapas|wapis)(?: (?:jao|chalo|aao|ja|le jao|karo))?$").matches(t)) return Cmd.Global(GlobalAction.BACK)
        if (Regex("^(?:show |open )?(?:recent apps?|recents|recent|multitask|multitasking|recent apps dikhao|sab apps dikhao)(?: (?:dikhao|kholo|open karo|show))?$").matches(t)) return Cmd.Global(GlobalAction.RECENTS)
        if (Regex("^(?:open |show )?(?:notifications?|notification panel)(?: (?:kholo|dikhao|open karo|batao|dekho|show))?$").matches(t)) return Cmd.Global(GlobalAction.NOTIFICATIONS)
        if (Regex("^(?:open )?(?:quick settings?|quick panel|control panel|control centre|control center)(?: (?:kholo|dikhao|open karo))?$").matches(t)) return Cmd.Global(GlobalAction.QUICK_SETTINGS)
        if (Regex("^(?:power menu|power options?|power button|phone (?:switch off|band|off|restart)(?: karo| kar do)?|switch off(?: the phone)?|restart(?: the phone)?)$").matches(t)) return Cmd.Global(GlobalAction.POWER)

        // ---- phone call (after globals so "phone lock karo" is not a call)
        call(t)?.let { return it }

        // ---- alarm / timer (before time/date)
        if (Regex("(?:\\balarm\\b|alaram|alarm|alarum|wake me up|utha dena|jaga dena|uthana)").containsMatchIn(t)) return alarm(t)
        if (Regex("(?:timer|countdown|count down)").containsMatchIn(t)) {
            val secs = duration(t)
            if (secs > 0) return Cmd.Timer(secs)
            return Cmd.Timer(0)
        }

        // ---- time / date / battery
        if (wc(t) <= 6 && Regex("(?:\\btime\\b|kitne baje|kitna baja|kitna bja|samay|\\bwaqt\\b|\\bvakt\\b)").containsMatchIn(t) && !has(t, "zone", "table")) return Cmd.Time
        if (wc(t) <= 7 && Regex("(?:\\bdate\\b|tarikh|tareekh|tarik|aaj kya din|kaun sa din|konsa din|kya din hai|which day|what day|day today|aaj kaun sa)").containsMatchIn(t)) return Cmd.Date
        if (wc(t) <= 7 && Regex("(?:battery|baitri|betri|charging|charge kitna|kitna charge)").containsMatchIn(t)) return Cmd.Battery

        // ---- weather / news
        if (Regex("(?:weather|mausam|mosam|mausham|temperature|tapman|barish|baarish|\\brain\\b|garmi|sardi|thand)").containsMatchIn(t) && wc(t) <= 10) {
            return Cmd.Weather(leftover(t, WEATHER_STOP))
        }
        if (Regex("(?:\\bnews\\b|khabar|khabre|khabren|khabrein|samachar|headlines?|\\bnewz\\b)").containsMatchIn(t) && wc(t) <= 10) {
            return Cmd.News(leftover(t, NEWS_STOP))
        }

        // ---- open app (last local rule)
        openApp(t)?.let { return it }

        return Cmd.Ai(raw.trim())
    }

    // =============================== v1.1: image / 3D generation ===============================
    private const val GEN_V = "(?:banao|bana do|banado|bana de|banade|bnao|bna do|banaiye|banayiye|banaye|banana|banana hai|bana ke do|banake do|banake de|bana kar do|banakar do|banakar de|bana kar de|bana dena|bana sakte ho|bana|generate|generate karo|generate kar do|create|create karo|create kar do|make|draw|draw karo|paint|design|design karo|chahiye|chaiye|dikhao|dikha do)"
    private const val IMG_N = "(?:image|images|imej|imaje|photo|photos|foto|pic|pics|picture|pictures|tasveer|tasvir|taswir|painting|drawing|wallpaper|poster|sketch|artwork|art|logo|thumbnail|illustration)"
    private const val THREE_D = "(?:3d|3 d|three d|3-d|thri d|tree d|teen d|3d model|3 d model|three d model|3d models|3d object|3d image|3d photo)"
    private val SELF = setOf("mujhe", "mujh", "me", "myself", "mere ko", "khud ko", "mujhko", "apne aap ko", "self", "mere liye", "meko")
    private const val SEND_TAIL = "(?:\\s+(?:bhejo|bhej do|bhejdo|bhej de|bhejna|bhejiye|bhej dena|send karo|send kar do|send kardo|send|share karo|share kar do|share|karo|kar do|kardo|kar de|karna|kar dena|bhi))*"
    private val EMAIL_W = "(?:email|e mail|e-mail|mail|gmail|imail|emel)"

    /** Pulls "… aur Rahul ko WhatsApp pe bhejo / and email it" off the end of a creation command. */
    fun splitSend(t0: String): Triple<String, SendVia?, String?> {
        val t = t0.trim()
        val via = "($WA|$EMAIL_W)"
        val joiner = "(?:aur|and|then|phir|fir|or|n|&)"
        val obj = "(?:(?:use|usko|isko|ise|it|this|that|wo|woh|ye|yeh|mujhe|mujhko|mereko|meko)\\s+)*"
        val pats = listOf(
            // "... aur rahul ko whatsapp pe bhejo" / "... aur whatsapp pe bhej do" / "... aur email karo"
            Regex("^(.+?)\\s+$joiner\\s+$obj(?:(.+?)\\s+(?:ko|to)\\s+)?(?:(?:on|pe|par|via|se|in)\\s+)?$via(?:\\s+(?:pe|par|on|se|me|mein))?$SEND_TAIL(?:\\s+(?:it|this))?$"),
            // "... and send it to rahul on whatsapp" / "... and send it on whatsapp"
            Regex("^(.+?)\\s+$joiner\\s+(?:send|bhejo|share)\\s+$obj(?:to\\s+(.+?)\\s+)?(?:on|via|by|over|through|in)\\s+$via$"),
            // "... and email it to me"
            Regex("^(.+?)\\s+$joiner\\s+$via\\s+(?:it|this|karo|kar do)?\\s*(?:to\\s+(.+))?$")
        )
        for ((i, p) in pats.withIndex()) {
            val m = p.matchEntire(t) ?: continue
            val g = m.groupValues
            val (who, v) = if (i == 2) g[3] to g[2] else g[2] to g[3]
            val sv = if (Regex("^$WA$").matches(v)) SendVia.WHATSAPP else SendVia.EMAIL
            val to = who.trim().ifBlank { null }?.takeUnless { it in SELF }
            return Triple(g[1].trim(), sv, to)
        }
        return Triple(t, null, null)
    }

    private fun stripGen(t0: String, noun: String): String {
        var t = t0
        var prev: String
        do {
            prev = t
            t = t.replace(Regex("^(?:of|ka|ki|ke|about)\\s+"), "")
                .replace(Regex("^(?:mujhe|mere liye|mere lie|for me|ek|a|an|one|please|jarvis|zara|jara)\\s+"), "")
                .replace(Regex("^(?:can you|could you|will you|please|plz)\\s+"), "")
                .replace(Regex("^(?:generate|create|make|draw|paint|design|imagine|render|banao|bana do|bana)\\s+(?:me\\s+|for me\\s+|mujhe\\s+)?"), "")
                .replace(Regex("^(?:an?\\s+|one\\s+|ek\\s+)?$noun\\s+(?:of|for|about|showing|with|ki|ka|ke|mein|me)\\s+"), "")
                .replace(Regex("^(?:an?\\s+|one\\s+|ek\\s+)?$noun\\s+(?:$GEN_V\\s+)+"), "")
                .replace(Regex("\\s+(?:$GEN_V)(?:\\s+(?:do|de|dijiye|dena|na|please|plz|yaar|bhai|boss|mere liye|for me|mujhe))*$"), "")
                .replace(Regex("\\s+(?:ki|ka|ke|wali|wala|waali|waala|vali|vala|type ki|jaisi|jaisa)?\\s*(?:ek\\s+)?$noun$"), "")
                .replace(Regex("\\s+(?:ki|ka|ke)$"), "")
                .replace(Regex("^(?:$noun)$"), "")
                .replace(Regex("^(?:$GEN_V)(?:\\s+(?:do|de|dijiye|dena))*$"), "")
                .replace(Regex("\\s+(?:for me|mere liye|mujhe|please|plz)$"), "")
                .trim()
        } while (t != prev && t.isNotEmpty())
        return t
    }

    private fun generation(t: String): Cmd? {
        val hasVerb = Regex("(?:^|\\s)$GEN_V(?:$|\\s)").containsMatchIn(t)
        // ---- 3D (checked first: "3d image of a car" is a 3D request)
        val has3d = Regex("(?:^|\\s)(?:3d|3 d|three d|3-d|thri d|tree d|teen d)(?:$|\\s)").containsMatchIn(t)
        if (has3d && (hasVerb || has(t, "model", "object") || Regex("^(?:3d|3 d|three d)\\s+(?:model\\s+)?(?:of|ka|ki)\\s").containsMatchIn(t))) {
            if (Regex("(?:^|\\s)(?:open|kholo|khol do|chalao|play)(?:$|\\s)").containsMatchIn(t) && !hasVerb) return null
            val hqRx = Regex("(?:^|\\s)(?:hq|h q|high quality|hd|realistic|real|asli|best quality|ultra|pro)(?=$|\\s)")
            val hq = hqRx.containsMatchIn(t)
            val (body, via, to) = splitSend(hqRx.replace(t, " ").replace(Regex("\\s+"), " ").trim())
            val subject = stripGen(body.replace(Regex("(?:^|\\s)(?:3d|3 d|three d|3-d|thri d|tree d|teen d)(?:\\s+(?:model|models|object|image|photo|version|wala|wali))?(?=$|\\s)"), " ")
                .replace(Regex("\\s+"), " ").trim(), "(?:model|object|image|photo|cheez|chiz)")
            return Cmd.Gen3D(subject, via, to, hq)
        }
        // ---- image
        val hasNoun = Regex("(?:^|\\s)$IMG_N(?:$|\\s)").containsMatchIn(t)
        val drawLead = Regex("^(?:draw|paint|imagine|sketch)\\s+(?:me\\s+)?(?:an?\\s+|the\\s+)?\\S+").containsMatchIn(t)
        if ((hasNoun && hasVerb) || drawLead) {
            if (Regex("(?:screenshot|screen shot|selfie)").containsMatchIn(t)) return null
            // "photo kholo", "gallery ki photo dikhao", "photo bhejo" are not generation requests
            if (!Regex("(?:^|\\s)(?:banao|bana do|banado|bana de|banade|bnao|bna do|banaiye|banayiye|banaye|banana|bana ke do|banake do|banake de|bana kar do|banakar do|banakar de|bana kar de|bana dena|bana sakte ho|bana|generate|create|make|draw|paint|design|imagine|sketch)(?:$|\\s)").containsMatchIn(t)) return null
            val (body, via, to) = splitSend(t)
            return Cmd.GenImage(stripGen(body, IMG_N), via, to)
        }
        return null
    }

    /** "WhatsApp pe bhejo", "isko Rahul ko WhatsApp karo", "email kar do", "send it on whatsapp". */
    /** v1.3: "natural voice lagao", "phone voice", "ladki ki awaaz", "dheere bolo", "tez bolo", "voice test karo". */
    fun voiceSet(t: String): Cmd.VoiceSet? {
        val vw = "(?:voice|awaaz|awaz|aawaz|aawaaz|avaaz|aavaz)"
        val on = "(?:\\s+(?:on|on karo|lagao|laga do|karo|kar do|chalu karo|chalu kar do|use karo|set karo|mein bolo|me bolo|mai bolo|se bolo|chahiye|select karo|wapas lao))?"
        if (Regex("^(?:natural|naturally|human|insaan jaisi|insaani|real|asli|achhi|acchi|neural|online)\\s+$vw$on$").matches(t) ||
            Regex("^(?:natural|naturally|insaan ki tarah|insaan jaisa|human jaisa)\\s+(?:bolo|baat karo)$").matches(t)) return Cmd.VoiceSet(mode = "natural")
        if (Regex("^(?:phone|phone ki|phone wali|offline|robot|robot wali|purani|pehle wali|google|android|machine wali)\\s+$vw$on$").matches(t)) return Cmd.VoiceSet(mode = "phone")
        // v1.4: numbered samples + British "JARVIS" voices + new names
        Regex("^(?:$vw|voice number|awaaz number|number|sample)\\s*(?:number\\s*)?(\\d)(?:\\s+(?:wali|wala|number))?$on$|^(\\d)\\s*(?:number|no)?\\s*(?:wali|wala)?\\s*$vw$on$").find(TextUtil.wordsToDigits(t))?.let { m ->
            val n = (m.groupValues[1].ifBlank { m.groupValues[2] }).toIntOrNull()
            if (n != null && n in 1..EdgeTts.NUMBERED.size) return Cmd.VoiceSet(mode = "natural", voice = EdgeTts.NUMBERED[n - 1])
        }
        if (Regex("^(?:british|british accent|british english|uk|english british|jarvis wali|jarvis jaisi|jarvis ki|iron man wali|iron man jaisi|asli jarvis wali|ryan|ryan ki|ryan wali)\\s+$vw$on$|^(?:british|british accent) (?:mein|me|mai) bolo$").matches(t)) return Cmd.VoiceSet(mode = "natural", voice = "en-GB-RyanNeural")
        if (Regex("^(?:thomas|thomas ki|thomas wali|dusri british|doosri british|second british)\\s*$vw?$on$").matches(t)) return Cmd.VoiceSet(mode = "natural", voice = "en-GB-ThomasNeural")
        if (Regex("^(?:andrew|andrew ki|andrew wali)\\s*$vw?$on$").matches(t)) return Cmd.VoiceSet(mode = "natural", voice = "en-US-AndrewMultilingualNeural")
        if (Regex("^(?:brian|brian ki|brian wali)\\s*$vw?$on$").matches(t)) return Cmd.VoiceSet(mode = "natural", voice = "en-US-BrianMultilingualNeural")
        if (Regex("^(?:william|william ki|william wali)\\s*$vw?$on$").matches(t)) return Cmd.VoiceSet(mode = "natural", voice = "en-AU-WilliamMultilingualNeural")
        if (Regex("^(?:ava|ava ki|ava wali|friday wali|friday ki)\\s*$vw?$on$").matches(t)) return Cmd.VoiceSet(mode = "natural", voice = "en-US-AvaMultilingualNeural")
        if (Regex("^(?:ladki|ladki ki|female|lady|aurat ki|swara|swara ki|swara wali)\\s+$vw$on$").matches(t) || Regex("^swara$on$").matches(t)) return Cmd.VoiceSet(mode = "natural", voice = "hi-IN-SwaraNeural")
        if (Regex("^(?:ladka|ladke ki|ladke wali|male|mard ki|madhur|madhur ki|madhur wali|default)\\s+$vw$on$").matches(t) || Regex("^madhur$on$").matches(t)) return Cmd.VoiceSet(mode = "natural", voice = "hi-IN-MadhurNeural")
        if (Regex("^(?:english|indian english|prabhat|prabhat ki|prabhat wali)\\s+$vw$on$").matches(t)) return Cmd.VoiceSet(mode = "natural", voice = "en-IN-PrabhatNeural")
        if (Regex("^(?:neerja|neerja ki|neerja wali|english female|english ladki ki)\\s*$vw?$on$").matches(t)) return Cmd.VoiceSet(mode = "natural", voice = "en-IN-NeerjaNeural")
        if (Regex("^(?:american|american accent|us|guy|guy ki|amrika wali|american english)\\s+$vw$on$").matches(t) || Regex("^american accent mein bolo$").matches(t)) return Cmd.VoiceSet(mode = "natural", voice = "en-US-GuyNeural")
        if (Regex("^(?:thoda\\s+)?(?:dheere|dhire|dheeme|slow|slowly|aaram se|araam se|aram se)\\s+(?:bolo|bol|boliye|baat karo|speak)$").matches(t) || Regex("^(?:speak|talk)\\s+(?:more\\s+)?slow(?:ly|er)?$").matches(t)) return Cmd.VoiceSet(speedDelta = -0.1f)
        if (Regex("^(?:thoda\\s+)?(?:tez|jaldi|jaldi jaldi|fast|faster|tezi se)\\s+(?:bolo|bol|boliye|baat karo|speak)$").matches(t) || Regex("^(?:speak|talk)\\s+(?:more\\s+)?fast(?:er)?$").matches(t)) return Cmd.VoiceSet(speedDelta = 0.1f)
        if (Regex("^(?:normal|normal speed|normal speed mein|normal speed me)\\s+(?:bolo|bol|speed)$|^speed normal karo$|^normal speed$").matches(t)) return Cmd.VoiceSet(speed = 1.0f)
        if (Regex("^(?:test|check)\\s+(?:voice|awaaz|awaz)$|^$vw\\s+(?:test|check)(?:\\s+(?:karo|kar do|karke dikhao))?$").matches(t)) return Cmd.VoiceSet(test = true)
        if (Regex("^(?:change voice|voice change karo|$vw\\s+(?:badlo|badal do|change karo|change kar do)|voice settings|awaaz settings|awaz settings|$vw\\s+settings(?:\\s+kholo)?)$").matches(t)) return Cmd.VoiceSet(openSettings = true)
        return null
    }

    private fun sendLast(t: String): Cmd? {
        val hasMsgWord = Regex("(?:^|\\s)$MSG_WORD(?:$|\\s)").containsMatchIn(t)
        if (hasMsgWord && !Regex("(?:image|photo|pic|model|3d)").containsMatchIn(t)) return null
        val ref = "(?:(?:mujhe|mujhko|mereko|meko|isko|isse|ise|ye|yeh|ye wali|yeh wali|wo|woh|usko|use|it|this|that|the|meri|mera|last|pichli|abhi wali|abhi wala)\\s+)*(?:(?:image|photo|pic|picture|tasveer|model|3d model|3d|file|glb|creation)\\s+)?"
        val via = "($WA|$EMAIL_W)"
        val pats = listOf(
            Regex("^$ref(?:(.+?)\\s+(?:ko|to)\\s+)?(?:(?:on|pe|par|via|se|in)\\s+)?$via(?:\\s+(?:pe|par|on|se|me|mein))?$SEND_TAIL$"),
            Regex("^(?:send|share|bhejo|forward)\\s+$ref(?:to\\s+(.+?)\\s+)?(?:on|via|by|over|through|in|to)\\s+$via$"),
            Regex("^$via\\s+(?:it|this|karo|kar do)\\s*(?:to\\s+(.+))?$").let { r -> r }
        )
        for ((i, p) in pats.withIndex()) {
            val m = p.matchEntire(t) ?: continue
            val g = m.groupValues
            val (who, v) = if (i == 2) g[2] to g[1] else g[1] to g[2]
            val whoT = who.trim()
            // "rahul ko whatsapp karo" without a media word: let the WhatsApp-message parser decide (Actions re-routes when an image is fresh)
            if (whoT.isNotEmpty() && whoT !in SELF && !Regex("(?:image|photo|pic|picture|model|3d|file|isko|ise|ye|yeh|it|this)").containsMatchIn(t)) return null
            if (whoT.split(" ").size > 4) return null
            val sv = if (Regex("^$WA$").matches(v)) SendVia.WHATSAPP else SendVia.EMAIL
            return Cmd.SendLast(sv, whoT.ifBlank { null }?.takeUnless { it in SELF })
        }
        return null
    }

    /** Answer to "WhatsApp pe bheju ya email karu?". null = no / cancel / not understood. */
    fun sendChoice(raw: String): Pair<SendVia, String?>? {
        val t = clean(raw)
        if (t.isBlank()) return null
        if (Regex("^(?:no|nahi|nahin|na|nope|mat|mat bhejo|rehne do|rahne do|kuch nahi|nothing|cancel|skip|abhi nahi|baad mein|later|chhodo|chodo)(?:\\s.*)?$").matches(t)) return null
        (sendLast(t) as? Cmd.SendLast)?.let { return it.via to it.to }
        val hasWa = Regex("(?:^|\\s)$WA(?:$|\\s)").containsMatchIn(t)
        val hasMail = Regex("(?:^|\\s)$EMAIL_W(?:$|\\s)").containsMatchIn(t)
        val who = Regex("^(?:(?:haan|ha|yes|ok|okay)\\s+)?(.+?)\\s+(?:ko|to)(?:\\s|$)").find(t)?.groupValues?.get(1)?.trim()?.takeUnless { it in SELF || it.split(" ").size > 4 }
        return when {
            hasWa -> SendVia.WHATSAPP to who
            hasMail -> SendVia.EMAIL to who
            Regex("^(?:haan|ha|han|yes|yup|ok|okay|theek hai|bhejo|bhej do|send|send karo|kar do)$").matches(t) -> SendVia.WHATSAPP to null
            who != null -> SendVia.WHATSAPP to who
            else -> null
        }
    }

    /** Keep the user's original casing for typed text when possible. */
    private fun rawTail(raw: String, normalizedTail: String): String {
        val r = raw.trim()
        val idx = r.lowercase().indexOf(normalizedTail.split(" ").firstOrNull() ?: "")
        return if (idx >= 0 && normalizedTail.isNotEmpty() && !TextUtil.hasDevanagari(r)) r.substring(idx).trim().trimEnd('.') else normalizedTail
    }

    private val PLAY_V = "(?:play|chalao|chala do|chalado|bajao|baja do|bajado|lagao|laga do|lagado|sunao|suna do|play karo|play kar do|search karo|search|dikhao|dikha do|kholo)"

    private fun youtube(t: String): Cmd? {
        if (!Regex("(?:youtube|you tube|yt\\b|utube)").containsMatchIn(t)) {
            if (t.startsWith("play store") || t.startsWith("playstore")) return null
            Regex("^play\\s+(.+)$").matchEntire(t)?.let { return Cmd.YouTube(it.groupValues[1]) }
            Regex("^(.+?)\\s+(?:gaana|gana|song|songs|gaane|gane)\\s+$PLAY_V$").matchEntire(t)?.let { return Cmd.YouTube(it.groupValues[1] + " song") }
            Regex("^(?:gaana|gana|song)\\s+(.+?)\\s+$PLAY_V$").matchEntire(t)?.let { return Cmd.YouTube(it.groupValues[1] + " song") }
            Regex("^(.+?)\\s+(?:bajao|baja do|bajado|play karo|play kar do)$").matchEntire(t)?.let { return Cmd.YouTube(it.groupValues[1]) }
            return null
        }
        val yt = "(?:youtube|you tube|yt|utube)"
        Regex("^(?:play|search|open)\\s+(.+?)\\s+(?:on|in)\\s+$yt$").matchEntire(t)?.let { return Cmd.YouTube(it.groupValues[1]) }
        Regex("^$yt\\s+(?:pe|par|on|mein|me|main)\\s+(.+?)\\s+$PLAY_V(?:\\s+$PLAY_V)*$V_DO$").matchEntire(t)?.let { return Cmd.YouTube(it.groupValues[1]) }
        Regex("^(.+?)\\s+$yt\\s+(?:pe|par|on|mein|me|main)\\s+$PLAY_V$V_DO$").matchEntire(t)?.let { return Cmd.YouTube(it.groupValues[1]) }
        Regex("^$yt\\s+(?:pe|par|on|mein|me|main)?\\s*(?:search|play)\\s+(.+)$").matchEntire(t)?.let { return Cmd.YouTube(it.groupValues[1]) }
        Regex("^(?:search|play)\\s+(?:on\\s+)?$yt\\s+(?:for\\s+)?(.+)$").matchEntire(t)?.let { return Cmd.YouTube(it.groupValues[1]) }
        return null // plain "youtube kholo" -> open app
    }

    private fun google(t: String): Cmd? {
        if (!has(t, "google", "gugal", "googal")) return null
        val g = "(?:google|gugal|googal)"
        Regex("^$g\\s+(?:pe|par|mein|me|on)\\s+(.+?)\\s+(?:search|dhundo|khojo|dekho)$V_DO$").matchEntire(t)?.let { return Cmd.WebSearch(it.groupValues[1]) }
        Regex("^$g\\s+(?:search\\s+)?(?:karo\\s+)?(?:for\\s+)?(.+?)$").matchEntire(t)?.let {
            val q = it.groupValues[1].replace(Regex("^(?:pe|par|mein|me|on)\\s+"), "").replace(Regex("\\s+(?:search|dhundo|khojo)(?:\\s+(?:karo|kar do|kardo))?$"), "")
            if (q !in setOf("kholo", "open", "open karo", "chalao", "khol do")) return Cmd.WebSearch(q)
        }
        Regex("^(?:search|find|look up)\\s+(.+?)\\s+(?:on|in)\\s+$g$").matchEntire(t)?.let { return Cmd.WebSearch(it.groupValues[1]) }
        Regex("^(.+?)\\s+$g\\s+(?:pe|par|mein|me|main|on)?\\s*(?:search|dhundo|khojo|dekho|check)$V_DO$").matchEntire(t)?.let { return Cmd.WebSearch(it.groupValues[1]) }
        Regex("^$g\\s+(?:pe|par|mein|me)\\s+(.+?)\\s+(?:search|dhundo|khojo|dekho)$V_DO$").matchEntire(t)?.let { return Cmd.WebSearch(it.groupValues[1]) }
        return null
    }

    private val MSG_WORD = "(?:message|messages|msg|massage|mesej|messej|meseg|text|sms)"
    private val WA = "(?:whatsapp|whats app|watsapp|whatsap|vatsap|vhatsap|vhatsaep|whatsaap|wa)"
    private val SEND_V = "(?:bhejo|bhej do|bhejdo|bhej de|bhejna|bhejiye|send karo|send kar do|send kardo|send|karo|kar do|kardo|likho|likh do)"
    private val OPEN_WA by lazy { Regex("^$POSS?$WA(?:\\s+(?:business|app|application|ko))*\\s+$OPEN_V$V_DO$") }

    /** v1.61.3: "rahul ko sms bhejo ki …" / "sms rahul ki …" / "send sms to rahul" → Power("sms", "name\tmessage"): the phone's SMS composer, prefilled. */
    private fun sms(t: String): Cmd? {
        if (!Regex("(?:^|\\s)(?:sms|s m s|esemes)(?:$|\\s)").containsMatchIn(t)) return null
        val sv = "(?:bhejo|bhej do|bhejdo|bhej de|bhejna|bhejiye|send karo|send kar do|send kardo|send|karo|kar do|kardo|likho|likh do|kar de)"
        val m = Regex("^(.+?)\\s+(?:ko|ke liye)\\s+(?:ek\\s+)?(?:sms|s m s|esemes)(?:\\s+$sv)?(?:\\s+(?:ki|ke|that|saying|:))?\\s*(.*)$").matchEntire(t)
            ?: Regex("^(?:send\\s+(?:an?\\s+)?)?(?:sms|s m s)\\s+(?:to\\s+)?(.+?)(?:\\s+(?:ki|that|saying|:)\\s+(.+))?$").matchEntire(t)
            ?: return null
        val name = m.groupValues[1].trim(); if (name.isBlank() || name in setOf("ek", "mujhe", "me")) return null
        val msg = AppCmd.stripSendVerb(m.groupValues.getOrNull(2).orEmpty().trim())
        return Cmd.Power("sms", name + "\t" + msg)
    }

    private fun whatsApp(t: String): Cmd? {
        val hasWa = Regex("(?:^|\\s)$WA(?:$|\\s)").containsMatchIn(t)
        val hasMsg = Regex("(?:^|\\s)$MSG_WORD(?:$|\\s)").containsMatchIn(t)
        // v1.61.3 (audit row 2, his "WhatsApp open nahi hua"): "whatsapp open kar do / kholiye / chalu karo / app kholo / ko kholo / Business kholo"
        // is OPEN-APP, not a message to a contact called "open kar do" → leave it to openApp()
        if (hasWa && OPEN_WA.matches(t)) return null
        // v1.61.3 (audit row 13): SMS is a real SMS (prefilled composer, he presses Send), not WhatsApp
        if (!hasWa) sms(t)?.let { return it }
        // v1.61.3 (audit row 11): "Rahul ko video call karo" (no app named) = WhatsApp video call, not a phone call to "rahul ko video"
        Regex("^(.+?)\\s+(?:ko|se)\\s+video\\s+(?:call|kol|calling)(?:\\s+(?:karo|kar do|kardo|kar de|lagao|laga do|lagado|karna|kijiye|milao|mila do))*$").matchEntire(t)?.let { return Cmd.WaCall(it.groupValues[1].trim(), true) }
        Regex("^video\\s+call\\s+(?:to\\s+)?(.+?)$").matchEntire(t)?.let { if (!it.groupValues[1].contains(" ko ")) return Cmd.WaCall(it.groupValues[1].trim().removeSuffix(" ko"), true) }

        // WhatsApp voice / video call
        if (hasWa && Regex("(?:call|kol|calling|video)").containsMatchIn(t) && !hasMsg) {
            val video = has(t, "video")
            val name = leftover(t, WA_CALL_STOP)
            if (!name.isNullOrBlank()) return Cmd.WaCall(name, video)
        }

        // English
        Regex("^(?:send\\s+(?:a\\s+)?)?(?:$WA\\s+)?$MSG_WORD\\s+(?:to\\s+)?(.+?)(?:\\s+on\\s+$WA)?\\s+(?:that|saying|ki|ke)\\s+(.+)$").matchEntire(t)?.let {
            return Cmd.WaMessage(it.groupValues[1].trim(), it.groupValues[2].trim())
        }
        Regex("^(?:send\\s+(?:a\\s+)?)?$WA\\s+(?:$MSG_WORD\\s+)?(?:to\\s+)?(.+?)\\s+(?:that|saying|ki|ke)\\s+(.+)$").matchEntire(t)?.let {
            return Cmd.WaMessage(it.groupValues[1].trim(), it.groupValues[2].trim())
        }
        Regex("^send\\s+(?:a\\s+)?(?:$WA\\s+)?$MSG_WORD\\s+to\\s+(.+?)(?:\\s+on\\s+$WA)?$").matchEntire(t)?.let {
            return Cmd.WaMessage(it.groupValues[1].trim(), null)
        }
        // v1.61.3 (audit row 9): "open whatsapp and send hi to rahul" (→ "send hi to rahul on whatsapp")
        Regex("^send\\s+(.+?)\\s+to\\s+(.+?)\\s+on\\s+$WA$").matchEntire(t)?.let {
            val m = it.groupValues[1].trim()
            if (!Regex("^(?:(?:a|an)\\s+)?$MSG_WORD$").matches(m)) return Cmd.WaMessage(it.groupValues[2].trim(), m)
        }
        Regex("^(?:$MSG_WORD|$WA)\\s+(.+?)\\s+on\\s+$WA\\s+(?:that\\s+|saying\\s+)?(.+)$").matchEntire(t)?.let {
            return Cmd.WaMessage(it.groupValues[1].trim(), it.groupValues[2].trim())
        }

        // v1.61.3 (audit row 7, the known bug): "Rahul ko WhatsApp pe hello bhejo" — the message BEFORE the verb
        if (hasWa) Regex("^(.+?)\\s+ko\\s+$WA\\s+(?:pe|par|pr|se|on)\\s+(?:(?:ek|ye|yeh)\\s+)?(.+?)\\s+(?:bhejo|bhej do|bhejdo|bhej de|bhejna|bhejiye|bhej dena|send karo|send kar do|send kardo|send)$").matchEntire(t)?.let {
            val m = it.groupValues[2].trim()
            if (!Regex("^(?:$MSG_WORD|$WA)$").matches(m)) return Cmd.WaMessage(it.groupValues[1].trim(), m)
        }
        // Hinglish: "rahul ko whatsapp pe message bhejo ki main late aaunga"
        Regex("^(.+?)\\s+(?:ko|ke liye|ke pass|ke paas)\\s+(?:$WA\\s+)?(?:(?:pe|par|par|se)\\s+)?(?:(?:ek|ye|yeh|ek)\\s+)?(?:$MSG_WORD\\s+)?$SEND_V(?:\\s+(?:ki|ke|that|:))?\\s*(.*)$").matchEntire(t)?.let {
            if (hasWa || hasMsg) {
                val msg = AppCmd.stripSendVerb(it.groupValues[2].trim()).ifBlank { null }
                return Cmd.WaMessage(it.groupValues[1].trim(), msg)
            }
        }
        // v2.0.0: "Rahul ko WhatsApp pe ki main late hoon bhejo" / "rahul ko whatsapp pe ki baat ..." — the connector "ki" is never part of the text
        if (hasWa) Regex("^(.+?)\\s+ko\\s+$WA\\s+(?:pe|par|pr|se|on)\\s+(?:(?:ki|ke|that|:)\\s+)?(.+)$").matchEntire(t)?.let {
            return Cmd.WaMessage(it.groupValues[1].trim(), WaBody.clean(it.groupValues[2]))
        }
        // v1.39: "Rahul ko WhatsApp pe bol main 5 min mein aa raha" (his example; "ki" optional)
        if (hasWa) Regex("^(.+?)\\s+ko\\s+$WA\\s+(?:pe|par|se)\\s+(?:bolo|bol do|bol de|boldo|bol|bata do|batado|batao|bata|keh do|kehdo|kah do|kaho)(?:\\s+(?:ki|ke|that|:))?\\s+(.+)$").matchEntire(t)?.let {
            return Cmd.WaMessage(it.groupValues[1].trim(), it.groupValues[2].trim())
        }
        // "rahul ko bolo ki main aa raha hu" / "rahul ko bata do ki ..."
        Regex("^(.+?)\\s+ko\\s+(?:bolo|bol do|boldo|bata do|batado|batao|keh do|kehdo|kah do)\\s+(?:ki|ke|that)\\s+(.+)$").matchEntire(t)?.let {
            return Cmd.WaMessage(it.groupValues[1].trim(), it.groupValues[2].trim())
        }
        // "whatsapp rahul" / "rahul ko whatsapp karo"
        if (hasWa) {
            Regex("^(.+?)\\s+ko\\s+$WA(?:\\s+$SEND_V)?$").matchEntire(t)?.let { return Cmd.WaMessage(it.groupValues[1].trim(), null) }
            Regex("^$WA\\s+(?:to\\s+)?(.+?)$").matchEntire(t)?.let {
                val n = it.groupValues[1].trim()
                if (n !in setOf("kholo", "open", "open karo", "chalao", "khol do", "start")) return Cmd.WaMessage(n, null)
            }
        }
        return null
    }

    private val CALL_V = "(?:call|phone|fone|kol|dial|ring)"
    /** v0.9.0 (Nishant, 4:22 PM): "call kar" / "call karna hai" with no name = ask who (the name comes next, no "kya karna hai" step). */
    private val BARE_CALL = Regex("^(?:mujhe |mujhko |bhai |zara |please )?(?:call|phone|fone|dial|ring|kol)(?: (?:kar|karo|kar do|kardo|karna|karni|karna hai|karni hai|karwao|karwa do|lagao|laga do|milao))?$")
    private fun call(t: String): Cmd? {
        if (!Regex("(?:call|phone|fone|\\bkol\\b|dial|ring)").containsMatchIn(t)) return null
        if (BARE_CALL.matches(t)) return Cmd.Call("")
        // v1.61.3 (audit rows 29, 50): "phone ki info batao" / spoken "phone lok karo" are NOT calls — a bare "phone <anything>" no longer dials
        val name = Regex("^(?:call|dial|ring)\\s+(?:to\\s+)?(.+?)$").matchEntire(t)?.groupValues?.get(1)
            ?: Regex("^(.+?)\\s+(?:ko|se|ke)\\s+(?:baat\\s+)?$CALL_V(?:\\s+(?:kar|karo|kar do|kardo|kar de|karde|karna|karna hai|karni|karni hai|lagao|laga do|lagado|milao|mila do|milado|kijiye|karwao))*$").matchEntire(t)?.groupValues?.get(1)
            ?: Regex("^$CALL_V\\s+(?:kar|karo|lagao|milao|laga do)\\s+(.+?)(?:\\s+ko)?$").matchEntire(t)?.groupValues?.get(1)
            ?: Regex("^(.+?)\\s+$CALL_V\\s+(?:karo|lagao|laga do|kar do|kardo|milao)$").matchEntire(t)?.groupValues?.get(1)
            ?: Regex("^(.+?)\\s+ka\\s+(?:number\\s+)?(?:milao|lagao|dial karo)$").matchEntire(t)?.groupValues?.get(1)
        val n = name?.trim()?.removeSuffix(" ko")?.removeSuffix(" now")?.trim()
        if (n.isNullOrBlank() || n in setOf("karo", "kar do", "back", "me", "mujhe")) return null
        if (Regex("(?:lock|band|\\boff\\b|switch|restart|setting|brightness|volume|silent|charge|battery)").containsMatchIn(n)) return null
        if (Regex("(?:^|\\s)(?:lok|info|information|batao|bata|kitna|kitni|kitne|storage|memory|ram|model|version|detail|details|status|data|kya|kaisa|kaun|ki|ka|ke|mein|me|video|screen|wallpaper|ringtone|number|unlock)(?:$|\\s)").containsMatchIn(n)) return null
        if (n.split(" ").size > 4) return null
        return Cmd.Call(n)
    }

    private fun openApp(t: String): Cmd? {
        val m1 = Regex("^(?:open|launch|start|run|kholo|khol do|chalao)\\s+(?:the\\s+)?(?:app\\s+)?(.+?)(?:\\s+app)?$").matchEntire(t)
        val m2 = Regex("^(.+?)\\s+(?:app\\s+|application\\s+)?(?:ko\\s+)?(?:$OPEN_V|on)$V_DO$").matchEntire(t)   // v1.61.3: the shared open-verb set
        val name = (m1 ?: m2)?.groupValues?.get(1)?.trim() ?: return null
        if (name.isBlank()) return null
        // v1.61.3 (audit row 3): "mera whatsapp kholo" → "whatsapp"
        return Cmd.OpenApp(name.replace(Regex("^$POSS"), "").removeSuffix(" app").removeSuffix(" ko").removeSuffix(" application").removeSuffix(" app").trim())
    }

    private fun level(t0: String): Level {
        val t = TextUtil.wordsToDigits(t0)
        return when {
            Regex("(?:unmute|un mute|awaz chalu|sound on|volume on)").containsMatchIn(t) -> Level.UNMUTE
            Regex("(?:\\bmute\\b|silent|band karo|band kar do|\\bband\\b|\\bchup\\b|\\bzero\\b|\\boff\\b)").containsMatchIn(t) -> Level.MUTE
            Regex("(?:full|max|maximum|poora|pura|puri|poori|sabse (?:zyada|jyada|tez)|highest|100)").containsMatchIn(t) && !Regex("\\d{1,2}\\s*(?:%|percent)").containsMatchIn(t) -> Level.MAX
            Regex("(?:minimum|\\bmin\\b|lowest|sabse kam|bilkul kam)").containsMatchIn(t) -> Level.MIN
            Regex("(?:\\d{1,3})").containsMatchIn(t) -> Level.SET
            Regex("(?:\\bup\\b|badhao|badha|badhaa|badhado|increase|tez|zyada|jyada|raise|\\bhigh\\b|louder|loud|more|aur)").containsMatchIn(t) -> Level.UP
            Regex("(?:down|\\bkam\\b|ghatao|ghata|decrease|\\blow\\b|lower|dheere|dheema|dheemi|slow|less|halka|halki|dim)").containsMatchIn(t) -> Level.DOWN
            else -> Level.SET
        }
    }

    private fun pct(t0: String): Int? {
        val t = TextUtil.wordsToDigits(t0)
        return Regex("(\\d{1,3})\\s*(?:%|percent|pratishat|par sent)?").find(t)?.groupValues?.get(1)?.toIntOrNull()?.coerceIn(0, 100)
    }

    /** Seconds in phrases like "5 minute ka timer", "1 hour 30 minutes", "aadha ghanta". */
    fun duration(t0: String): Int {
        val t = TextUtil.wordsToDigits(t0)
        var total = 0
        Regex("(\\d{1,4})\\s*(seconds?|secs?|sekand|second|minutes?|mins?|minat|mint|ghante|ghanta|hours?|hrs?)").findAll(t).forEach {
            val n = it.groupValues[1].toInt()
            val u = it.groupValues[2]
            total += when {
                u.startsWith("s") -> n
                u.startsWith("m") -> n * 60
                else -> n * 3600
            }
        }
        if (total == 0) {
            if (Regex("aadha ghanta|aadhe ghante|half an hour|half hour").containsMatchIn(t)) total = 1800
            else if (Regex("dedh ghanta|dedh ghante").containsMatchIn(t)) total = 5400
            else if (Regex("(?:an|one) hour|ek ghanta").containsMatchIn(t)) total = 3600
            else if (Regex("(?:a|one) minute").containsMatchIn(t)) total = 60
        }
        return total
    }

    fun alarm(t0: String): Cmd {
        val t = TextUtil.wordsToDigits(t0)
        // relative: "10 minute baad alarm" / "alarm in 20 minutes"
        if (Regex("(?:baad|bad|in \\d|after)").containsMatchIn(t)) {
            val secs = duration(t)
            if (secs > 0) return Cmd.Alarm(null, 0, inMinutes = (secs + 59) / 60)
        }
        var hour: Int? = null
        var minute = 0
        val m = Regex("(\\d{1,2})(?:[:.](\\d{2}))?\\s*(am|pm|a m|p m|baje|bje|bajkar|o clock|oclock)?").find(t)
        if (m != null) {
            hour = m.groupValues[1].toInt()
            if (m.groupValues[2].isNotEmpty()) minute = m.groupValues[2].toInt()
            val ap = m.groupValues[3]
            if (Regex("(?:saade|sade|saadhe)\\s+" + hour).containsMatchIn(t)) minute = 30
            if (Regex("(?:sava|sawa)\\s+" + hour).containsMatchIn(t)) minute = 15
            if (Regex("(?:paune|pone)\\s+" + hour).containsMatchIn(t)) { minute = 45; hour = (hour + 11) % 12 }
            val pm = ap.startsWith("p") || Regex("(?:shaam|sham|evening|raat|rat|night|dopahar|dopehar|afternoon)").containsMatchIn(t)
            val am = ap.startsWith("a") || Regex("(?:subah|subha|morning|savere|sawere)").containsMatchIn(t)
            if (pm && hour < 12) hour += 12
            if (am && hour == 12) hour = 0
            if (Regex("(?:raat|night)").containsMatchIn(t) && hour == 24) hour = 0
            hour = hour.coerceIn(0, 23); minute = minute.coerceIn(0, 59)
        }
        return Cmd.Alarm(hour, minute)
    }

    private val WEATHER_STOP = setOf(
        "weather", "mausam", "mosam", "mausham", "ka", "ki", "ke", "kaisa", "kaise", "kaisi", "hai", "kya", "aaj", "today",
        "in", "of", "the", "batao", "bata", "what", "is", "how", "s", "whats", "mein", "me", "main", "temperature", "tapman", "abhi",
        "current", "kal", "tomorrow", "barish", "baarish", "rain", "hogi", "hoga", "will", "it", "there", "at", "report", "forecast",
        "kitna", "kitni", "ho", "raha", "rahi", "garmi", "sardi", "thand", "tell", "do", "de", "please", "bahar", "outside", "now",
        "like", "yahan", "yaha", "idhar", "here", "my", "city", "area", "sunao", "check", "karo", "rahega", "rahegi",
        "lagega", "chahiye", "umbrella", "chhata", "lena", "padega", "hai", "bahut", "kitne", "degree", "mere", "wahan", "us", "going", "be"
    )
    private val NEWS_STOP = setOf(
        "news", "khabar", "khabre", "khabren", "khabrein", "samachar", "headlines", "headline", "newz", "latest", "aaj", "ki", "ke",
        "ka", "today", "top", "sunao", "suna", "batao", "bata", "do", "de", "read", "tell", "me", "the", "what", "s", "is", "about",
        "on", "par", "pe", "kya", "hai", "hain", "abhi", "india", "indian", "taaza", "taza", "breaking", "padho", "mujhe", "aaj", "ki",
        "whats", "any", "some", "kuch", "give", "show", "dikhao", "sunaiye", "please", "news", "related", "wali", "wala"
    )
    private val WA_CALL_STOP = setOf(
        "whatsapp", "whats", "app", "watsapp", "whatsap", "vatsap", "vhatsap", "wa", "pe", "par", "se", "call", "kol", "calling",
        "video", "voice", "audio", "karo", "kar", "do", "kardo", "lagao", "laga", "lagado", "to", "ko", "on", "make", "a", "please", "milao", "mila", "de"
    )

    private fun leftover(t: String, stop: Set<String>): String? {
        val words = t.split(" ").filter { it.isNotBlank() && it !in stop }
        return words.joinToString(" ").trim().ifBlank { null }
    }
}
