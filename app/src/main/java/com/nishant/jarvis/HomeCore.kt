package com.nishant.jarvis

import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

/**
 * v1.24 "Simple JARVIS-first UI" (Nishant, Oct 28 7:19 PM: "app open hote hi jarvis aana chaiye … niche chat … edith ya friday kaha hai
 * aur control uske pas chala jaye … baki sari chijen uper kone mai settings … har chij ke liye command").
 *
 * Pure logic (no Android views), unit-tested:
 *  - [HomeRegistry]  one list of every screen/feature (single source of truth) used by the ⚙️ screen, its search, chat and voice.
 *  - [PersonaSwitch] "EDITH kaha hai" / "FRIDAY ko bulao" / "ROCKY se baat karni hai" / "JARVIS wapas aao" → who has control.
 *  - [ThemeCmd]      "app dark kar de", "theme orange kar", "text bada kar", "JARVIS ka colour badal", "animations band kar".
 *  - [HomeCmds]      the whole home command parser (persona → theme → open-last-video / 3D change → open screen → help).
 *  - [ChatLog]       on-device chat history items + result cards (video, 3D scene, video pack, web app, trip…).
 */
object HomeText {
    fun norm(s: String): String = s.lowercase(Locale.ROOT)
        .replace(Regex("[\"“”‘’'`]"), "")
        .replace(Regex("[,!.?;:।|()\\[\\]\\{\\}]+"), " ")
        .replace(Regex("\\s+"), " ").trim()
        .replace(Regex("^(?:(?:hey|hi|ok|okay|oye|arre|are|acha|accha|achha|haan|yaar|yrr|bhai)\\s+)+"), "")
}

// =============================================================================== registry
object HomeRegistry {
    enum class Group(val label: String, val emoji: String) {
        AI_TEAM("AI team", "🤖"), MUSIC("Music", "🎵"), CREATOR("Creator", "🎬"), CODING("Coding", "👩‍💻"), PHONE("Phone & Remote", "📱"),
        TRAVEL("Travel / Info", "🧭"), REMIND("Reminders & profile", "⏰"), VOICE("Voice & look", "🎙️"), CHECK("Self-check", "🩺"), ABOUT("About", "ℹ️")
    }

    /** One destination. [keys] are Hinglish/English phrases he may say for it (normalised, lowercase). [say] = a chat command it runs instead of a screen. */
    data class Dest(val id: String, val group: Group, val emoji: String, val title: String, val sub: String, val keys: List<String>, val say: String? = null)

    val ALL: List<Dest> = listOf(
        // ---- AI team
        Dest("mcu_hub", Group.AI_TEAM, "🤖", "MCU Team", "Karen ek jagah", listOf("mcu team", "mcu hub", "ai team", "team screen", "mcu")),
        Dest("roles", Group.AI_TEAM, "🔀", "Kaam ka batwara", "Kaunsa kaam kis AI ka (re-allot)", listOf("kaam ka batwara", "batwara", "roles", "role settings", "kaam allot", "kaam ka bantwara")),
        Dest("ai_creator", Group.AI_TEAM, "🧪", "AI Creator (meri AI)", "Apni AI banao: naam, kaam, awaaz", listOf("ai creator", "meri ai", "custom ai", "apni ai", "my ai", "ai banane wala")),
        Dest("voice_chat", Group.AI_TEAM, "🗣️", "Voice chat (bol ke baat)", "Hands-free baat, har jawab ke baad khud sunega", listOf("voice chat", "bol ke baat", "bolke baat", "baat cheet mode", "conversation mode")),
        Dest("modes", Group.PHONE, "🎛️", "Modes", "Coding, chill, work, shoot, sleep, game + apne modes", listOf("modes", "mode screen", "modes kholo", "saare modes", "mode settings")),   // v1.56
        Dest("agent", Group.AI_TEAM, "✅", "Multi-step kaam", "Ek line mein kai kaam, checklist", listOf("multi step", "agent", "checklist", "kai kaam")),
        Dest("pdf_chat", Group.AI_TEAM, "📄", "PDF se baat", "PDF / notes / Word do, sawaal poocho — page number ke saath jawab", listOf("pdf se baat", "pdf chat", "pdf reader", "document chat", "notes se poocho", "meri pdf", "pdf wala")),
        Dest("browser", Group.AI_TEAM, "🌐", "Karen Browser", "Apna browser: tabs, bookmarks, downloads + AI agent", listOf("jarvis browser", "apna browser", "browser", "web browser", "internet browser")),
        Dest("memory", Group.AI_TEAM, "🧠", "Karen memory (yaad)", "Jo yaad rakhne ko bola", listOf("memory", "yaadein", "yaad wali list", "brain memory", "jarvis memory")),
        // ---- Music (v1.25)
        Dest("music", Group.MUSIC, "🎵", "Karen Music", "Gaane online chalao · favourites · history · app choose karo", listOf("jarvis music", "music settings", "music player", "gaane ki settings", "song settings", "meri music", "music history", "gaano ki list", "favourite gaane list", "music")),
        // ---- Creator
        Dest("friday_studio", Group.CREATOR, "🎬", "Karen Creator Studio", "Video ideas, video pack, insta pack, calendar", listOf("friday studio", "creator studio", "friday creator studio", "friday ka studio", "content studio")),
        Dest("edit_anything", Group.CREATOR, "🎞️", "Edit Anything (10 videos)", "Best scenes khud, reference jaisa style", listOf("edit anything", "multi edit", "10 videos", "das videos", "editing studio", "video editor", "editor", "edit studio", "multi clip")),
        Dest("studio", Group.CREATOR, "🎛️", "Studio (timeline editor)", "Purana advanced editor, re-edit", listOf("studio editor", "timeline editor", "timeline", "advanced editor", "purana editor", "pro editor", "studio")),
        Dest("auto_edit", Group.CREATOR, "✂️", "Auto edit (ek video)", "Raw video do, Karen edit kare", listOf("auto edit", "autoedit", "shorts editor", "ek video edit")),
        Dest("watch_later", Group.CREATOR, "🍿", "Watch later (movies)", "Baad mein dekhne wali movies · tap = chalao (legal, free pehle)", listOf("watch later", "watch later list", "watchlist screen", "movie list", "meri movie list")),
        Dest("videos", Group.CREATOR, "📼", "Meri Videos", "Karen ki bani videos: play, share, re-edit", listOf("meri videos", "my videos", "videos list", "bani hui videos", "edited videos", "video library")),
        Dest("video_pack", Group.CREATOR, "📦", "Video pack", "Hook, script, title, tags, thumbnail text", listOf("video pack", "yt pack", "youtube pack")),
        Dest("insta_pack", Group.CREATOR, "📸", "Insta pack / carousel", "Reel script, caption, hashtags, slides", listOf("insta pack", "instagram pack", "carousel", "insta carousel")),
        Dest("calendar", Group.CREATOR, "📅", "Content calendar", "Hafte ka plan + reminder", listOf("content calendar", "calendar", "video calendar", "posting calendar")),
        Dest("post_scheduler", Group.CREATOR, "📤", "Karen Posts (scheduler)", "Video ko Insta/YouTube pe time pe auto-post", listOf("post scheduler", "friday posts", "post queue", "schedule post", "posting queue", "auto post")),
        Dest("autopilot", Group.CREATOR, "🤖", "Karen Auto-Pilot", "Drive folder se roz ek video edit + post", listOf("auto pilot", "autopilot", "friday autopilot", "drive autopilot", "roz post")),
        Dest("comment_reply", Group.CREATOR, "💬", "Comment reply helper", "Comment ka 3 reply draft", listOf("comment reply", "comment ka reply", "reply helper")),
        Dest("creator_desk", Group.CREATOR, "🗂️", "Creator desk (purana Karen)", "Drafts, SEO, reports", listOf("creator desk", "friday manager", "friday desk", "drafts")),
        Dest("scene3d", Group.CREATOR, "🧊", "3D Scene Studio", "Bolke 3D scene, ghumao, reel video", listOf("3d scene", "3d studio", "scene studio", "3d scene studio", "teen d scene", "3d scene banao")),   // v1.62: bare "3d" no longer (route/map "3D mein dikhao" is JARVIS Earth)
        Dest("gallery", Group.CREATOR, "🖼️", "Gallery (images, 3D models)", "Banaye hue images aur 3D models", listOf("gallery", "images", "3d models", "purane models", "photos jo banaye")),
        Dest("image_ask", Group.CREATOR, "📷", "Photo se poocho", "Photo dikhao, sawaal poocho", listOf("photo se poocho", "photo ask", "image ask", "photo dikha ke poocho")),
        // ---- Coding
        Dest("edith", Group.CODING, "👨‍💻", "Karen projects", "Website / web app / Android project (Karen banata hai)", listOf("jarvis projects", "jarvis ke projects", "isha projects", "isha project", "isha screen", "isha studio", "edith projects", "edith project", "edith screen", "edith studio", "website projects", "mere projects", "web apps")),
        Dest("designer", Group.CODING, "🤖", "Karen Robot/Gadget Designer", "Koi bhi gadget: AI design, 3D, wiring, code, parts, STL", listOf("robot designer", "gadget designer", "isha designer", "edith designer", "designer", "robot design", "hardware projects")),
        Dest("app_builder", Group.CODING, "📱", "Karen App Builder (CodeAssist)", "Bolke Android app: calculator, todo, notes… → CodeAssist mein ▶ Run · error theek karo", listOf("app builder", "app maker", "android app banao", "codeassist", "code assist", "apk banao", "app banane wala")),   // v1.40
        Dest("code_studio", Group.CODING, "💻", "Karen Code Studio (har language)", "Python, AI/ML, C/C++, Java, Go, Rust, SQL, Node, Flask, React, Android — run + ZIP", listOf("code studio", "coding studio", "code editor", "compiler", "har language", "python editor", "programming")),
        Dest("edith_ai_apps", Group.CODING, "🤖", "Karen ke AI apps", "Chatbot, quiz, caption, image maker…", listOf("ai apps", "ai wale apps", "ai web apps", "ai templates")),
        // ---- Phone & Remote
        Dest("connect_apps", Group.PHONE, "🔗", "Connect apps (WhatsApp, Drive, Calendar…)", "ChatGPT jaisa: WhatsApp, Drive, Calendar, Gmail, YouTube, Canva, koi bhi app", listOf("connect apps", "connect app", "connected apps", "connections", "connectors", "apps connect", "apps jodo", "tools connect")),
        Dest("telegram", Group.PHONE, "🤖", "Telegram bot", "Telegram pe Karen se chat — sirf tumhara account", listOf("telegram bot", "telegram", "telegram setup", "telegram bot screen")),
        Dest("remote", Group.PHONE, "📡", "Remote Karen", "Dusre phone se SMS/WhatsApp se control", listOf("remote jarvis", "remote", "remote control")),
        Dest("remote_schedule", Group.PHONE, "🕒", "Scheduled messages", "Time pe WhatsApp/SMS", listOf("scheduled messages", "schedule message", "message schedule")),
        Dest("remote_lost", Group.PHONE, "🆘", "Phone kho gaya mode", "Lost phone: location, alarm", listOf("lost mode", "phone kho gaya", "lost phone")),
        Dest("power", Group.PHONE, "⚡", "Power Pack", "HUD, character, gestures, app lock, dashboard", listOf("power pack", "power")),
        Dest("app_lock", Group.PHONE, "🔒", "App lock", "Apps pe Karen ka lock", listOf("app lock", "applock", "lock apps")),
        Dest("dashboard", Group.PHONE, "📊", "Dashboard", "Phone ka haal ek nazar mein", listOf("dashboard", "phone ka haal", "phone ki report")),
        Dest("files", Group.PHONE, "📁", "Files", "Phone ki files dhoondo", listOf("files", "file manager", "meri files")),
        Dest("permissions", Group.PHONE, "🔐", "Permissions setup", "Jo permission baaki hai", listOf("permissions", "permission setup", "setup")),
        // ---- Travel / Info
        Dest("trip", Group.TRAVEL, "🧭", "Trip planner", "Route, kharcha, din-wise plan", listOf("trip planner", "trip plan screen", "trip")),
        Dest("radar", Group.TRAVEL, "🌍", "Orbital Radar (globe)", "3D globe: ISS, bhukamp, mausam, flights, live cams", listOf("orbital radar", "radar", "globe", "3d globe", "iss tracker", "earthquake radar", "bhukamp radar")),
        Dest("trips", Group.TRAVEL, "🗺️", "Purane trips", "Save kiye trip plans", listOf("purane trips", "saved trips", "mere trips", "trip list")),
        Dest("rates", Group.TRAVEL, "💰", "Rates (gold, petrol, dollar)", "Aaj ke rates", listOf("rates", "gold rate", "petrol rate", "market rates"), say = "aaj ke rates batao"),
        Dest("cricket", Group.TRAVEL, "🏏", "Cricket score", "Live match ka haal", listOf("cricket", "cricket score", "match score"), say = "cricket score batao"),
        Dest("weather", Group.TRAVEL, "🌦️", "Mausam", "Aaj ka weather", listOf("weather", "mausam"), say = "aaj ka mausam batao"),
        Dest("news", Group.TRAVEL, "📰", "News", "Aaj ki khabrein", listOf("news", "khabar", "khabrein"), say = "news sunao"),
        // ---- Reminders & profile
        Dest("video_reminder", Group.REMIND, "⏰", "Video reminder", "Roz ka video yaad dilana", listOf("video reminder", "reminder settings", "video ka reminder")),
        Dest("reminders", Group.REMIND, "💧", "Reminders (paani, break…)", "Chhote reminders", listOf("reminders", "paani reminder", "water reminder")),
        Dest("profile", Group.REMIND, "🙋", "Mere baare mein", "Jo Karen ne tumhare baare mein seekha", listOf("mere baare mein", "mere bare mein", "profile", "meri profile", "about me")),
        Dest("greeting", Group.REMIND, "👋", "Greeting", "App kholte hi kya bole", listOf("greeting", "greeting settings")),
        // ---- Voice & look
        Dest("bhasha", Group.VOICE, "🌐", "Bhasha (30+ languages)", "Tamil, Bangla, Spanish, Arabic… ya Auto", listOf("bhasha", "bhasha badlo", "language badlo", "language settings", "bhasha settings", "languages", "language change")),
        Dest("ai_brain", Group.VOICE, "🧠", "AI Brain — saari API keys", "Gemini · Groq · OpenRouter · Pixabay · HF · Telegram · Kaggle — sab keys yahin", listOf("ai brain", "free ai", "ai keys", "ai providers", "groq", "openrouter", "mistral", "coding ai", "ai badlo",
            "gemini key", "api key", "api keys", "key settings", "pixabay key", "pixabay", "stock key", "stock clips key", "b-roll key", "broll key", "hf token", "hugging face token", "telegram token", "bot token", "kaggle code")),   // v1.41; v1.53 every key here
        Dest("settings_full", Group.VOICE, "⚙️", "Saari settings", "Naam, awaaz, permission (kam/normal/har baar), wake word, advanced", listOf("saari settings", "all settings", "purani settings", "advanced settings", "permission mode", "kam poochho")),
        Dest("voices", Group.VOICE, "🎙️", "Awaaz (36 voices)", "Karen ki awaaz", listOf("voices", "awaaz", "voice settings", "awaaz badlo screen")),
        Dest("character", Group.VOICE, "🧍", "Character / chehra", "Cartoon Karen", listOf("character", "character mode", "chehra settings")),
        Dest("hud", Group.VOICE, "🌀", "HUD style", "Orb / reactor look", listOf("hud", "hud style")),
        Dest("gestures", Group.VOICE, "👏", "Gestures (clap, shake)", "Taali ya hila ke jagao", listOf("gestures", "clap", "taali", "shake settings")),
        Dest("wallpaper", Group.VOICE, "🖌️", "Wallpaper (Ready + AI + Live + 3D)", "Ready HD gallery, jo bolo wahi banega, live, 3D", listOf("wallpaper", "wallpaper screen", "ready wallpaper", "wallpaper gallery", "live wallpaper screen", "3d wallpaper screen")),
        Dest("look", Group.VOICE, "🎨", "Look & theme", "Dark/light, colour, text size, animations", listOf("theme settings", "look settings", "theme", "look", "app ka look")),
        // ---- Self-check
        Dest("wake_test", Group.CHECK, "🎙️", "Wake test", "Kyun jaga / kyun nahi — har trigger, sensitivity", listOf("wake test", "wake word test", "wake word", "wake word settings", "jagne ka test")),
        Dest("self_check", Group.CHECK, "🩺", "Self-check", "Kya kaam kar raha hai, kya laal hai", listOf("self check", "selfcheck", "self-check", "check up", "health check", "khud ko check")),
        Dest("editor_test", Group.CHECK, "🎞️", "Editor test", "3 sec video bana ke encoder check", listOf("editor test", "encoder test")),
        // ---- v1.62 (voice audit fix 4): screens that had no voice / home entry
        Dest("idea_lab", Group.CODING, "💡", "Idea Lab (Karen)", "Idea → plan, best idea, test page, validate, PDF", listOf("idea lab", "ideas lab", "idea plan", "idea wala", "idea screen")),
        Dest("ai_edit", Group.CREATOR, "🪄", "AI photo edit", "Photo ka background hatao, rang, style — bolke", listOf("ai edit", "ai photo edit", "photo edit", "ai photo editor", "photo editor")),
        Dest("code_library", Group.CODING, "📚", "Code library", "Saved code snippets", listOf("code library", "saved code", "mera code", "mere saved code", "code ki library")),
        Dest("video_hub", Group.CREATOR, "🎬", "Video hub (editor)", "Creator reel, Edit Anything, cartoon, meri videos", listOf("video hub", "video editor", "editor hub")),
        Dest("tools", Group.ABOUT, "🧰", "Saare tools", "Karen ke saare kaam ek list mein", listOf("tools list", "saare tools", "sare tools", "all tools", "tool list", "tools")),
        Dest("yt_connect", Group.CREATOR, "▶️", "YouTube connect", "Apna channel jodo (stats, report)", listOf("youtube connect", "channel connect", "yt connect")),
        // ---- About
        Dest("intro", Group.ABOUT, "💡", "Tips / intro dobara", "3 chhote tips", listOf("tips", "intro", "tutorial", "help screen")),
        Dest("about", Group.ABOUT, "ℹ️", "About Karen", "Version, kya naya hai", listOf("about", "version", "kya naya hai", "whats new")),
    )

    fun byId(id: String): Dest? = ALL.firstOrNull { it.id == id }
    fun grouped(list: List<Dest> = ALL): List<Pair<Group, List<Dest>>> = Group.values().map { g -> g to list.filter { it.group == g } }.filter { it.second.isNotEmpty() }

    private fun has(t: String, k: String) = Regex("(?:^|\\s)" + Regex.escape(k) + "(?:\\s|$)").containsMatchIn(t)

    /** The settings search box: every word must hit the title, helper, group or a key. */
    fun search(q: String): List<Dest> {
        val words = HomeText.norm(q).split(" ").filter { it.length >= 2 }
        if (words.isEmpty()) return ALL
        return ALL.filter { d ->
            val hay = HomeText.norm(d.title + " " + d.sub + " " + d.group.label + " " + d.keys.joinToString(" "))
            words.all { hay.contains(it) }
        }
    }

    /** Best destination named in [t] (normalised), longest key wins. */
    fun find(t: String): Dest? {
        var best: Dest? = null; var bestLen = 0
        for (d in ALL) for (k in d.keys) if (k.length > bestLen && has(t, k)) { best = d; bestLen = k.length }
        return best
    }

    /** Up to [n] destinations that share words with [text] (else the most-used ones) — the "ye try karo" list. */
    fun suggest(text: String, n: Int = 5): List<Dest> {
        val words = HomeText.norm(text).split(" ").filter { it.length >= 3 && it !in STOP }
        val scored = ALL.map { d -> val hay = HomeText.norm(d.title + " " + d.keys.joinToString(" ")); d to words.count { hay.contains(it) } }
            .filter { it.second > 0 }.sortedByDescending { it.second }.map { it.first }
        return (scored + POPULAR.mapNotNull { byId(it) }).distinct().take(n)
    }
    private val STOP = setOf("kholo", "khol", "open", "karo", "kar", "dikhao", "mein", "wala", "wali", "screen", "chalao", "please", "jarvis")
    val POPULAR = listOf("friday_studio", "edit_anything", "scene3d", "edith", "trip", "self_check", "ai_creator", "videos")
}

// =============================================================================== persona switch
object PersonaSwitch {
    /** Who should get control. [core] = jarvis/friday/edith, or [customId] for a custom AI (v1.22). [back] = "JARVIS wapas aao". */
    data class Target(val core: String?, val customId: String?, val name: String, val back: Boolean = false)

    private val CORE = linkedMapOf("karen" to Persona.JARVIS, "kareen" to Persona.JARVIS, "caren" to Persona.JARVIS, "कैरन" to Persona.JARVIS, "कैरेन" to Persona.JARVIS,   // v1.68: Karen = "back to the main AI"
        "jarvis" to Persona.JARVIS, "jarvees" to Persona.JARVIS, "jarvish" to Persona.JARVIS, "जार्विस" to Persona.JARVIS,
        "friday" to Persona.FRIDAY, "fryday" to Persona.FRIDAY, "फ्राइडे" to Persona.FRIDAY,
        "edith" to Persona.EDITH, "edeeth" to Persona.EDITH, "idith" to Persona.EDITH, "editha" to Persona.EDITH, "एडिथ" to Persona.EDITH)

    private const val WHERE = "(?:kaha|kahan|kaha pe|kahan pe|kidhar|kidar|where)(?: (?:hai|ho|hain|hai tu|ho tum|gayi|gaya|gai|chali gayi|chala gaya|is|are you))?(?: (?:yaar|bhai|re))?"
    private const val CALL = "(?:ko )?(?:bulao|bula do|bula lo|bulaao|bula|bulana|bulaiye|lao|le aao|call karo)(?: na| please| zara)?"
    private const val CALL_K = "(?:ko )?(?:bulao|bula do|bula lo|bulaao|bula|bulana|bulaiye)(?: na| please| zara)?"
    private const val TALK = "(?:se|ke saath|ke sath) (?:baat|baatein|bat|chat) (?:karni hai|karna hai|karo|karao|kara do|karwao|karunga|karni h|karni)"
    private const val COME = "(?:aao|aa jao|aaja|aa ja|wapas aao|wapas aa jao|vapas aao|wapis aao|wapas|vapas|come back|online aao|online)"
    private const val CONTROL = "(?:ko control do|ko control de do|control lo|ko de do control|takeover|take over)"
    private const val MODE = "(?:mode|mode on|mode chalu)"

    /** v1.68: "Karen kaha hai" / "Karen wapas aao" / "hey Karen, aa jao" = control back to Karen (from a custom AI). Read on the RAW text,
     *  before IshaAlias.toEdith strips the address. Null when it is not that. */
    fun karenBack(raw: String): Target? {
        val rest = KarenName.stripAddress(raw)?.let { HomeText.norm(it) } ?: return null
        if (rest.isBlank()) return null
        return if (Regex("^(?:$WHERE|$COME|$CONTROL|$MODE)$").matches(rest)) Target(Persona.JARVIS, null, KarenName.NAME, back = true) else null
    }

    /** [customs] = (id, name) of his custom AIs. Returns null when [text] is not a "give control to X" sentence. */
    fun parse(text: String, customs: List<Pair<String, String>> = emptyList()): Target? {
        karenBack(text)?.let { return it }
        val text = IshaAlias.toEdith(text)   // v1.65.1: "Friday" = the coder persona
        var t = HomeText.norm(text)
        // "JARVIS, EDITH ko bulao" / "jarvis edith kaha hai" → the second name wins
        val names = (CORE.keys.map { it to (CORE.getValue(it) to null as String?) } +
            customs.map { (id, n) -> HomeText.norm(n) to (null as String? to id) }).sortedByDescending { it.first.length }
        val lead = Regex("^(?:jarvis|friday|edith)\\s+(?=\\S)").find(t)
        if (lead != null) { val rest = t.substring(lead.range.last + 1); if (names.any { rest.startsWith(it.first + " ") || rest == it.first }) t = rest }
        for ((n, who) in names) {
            if (n.isBlank()) continue
            val e = Regex.escape(n)
            val call = if (KarenName.isKaren(n)) CALL_K else CALL   // v1.68: "Karen ko call karo" = a contact named Karen, not a switch
            val hit = Regex("^(?:$e (?:$WHERE|$call|$TALK|$COME|$CONTROL|$MODE)|(?:switch to|talk to|${if (call == CALL_K) "" else "call|"}go to|connect to|baat karao|baat karwao|control do) $e|$e\\?)$").matches(t) ||
                Regex("^(?:mujhe |muje |mere ko |main |mai )?$e $TALK$").matches(t) ||
                Regex("^(?:mujhe |muje |mere ko )$e (?:se baat karni hai|chahiye)$").matches(t)
            if (!hit) continue
            val core = who.first; val cid = who.second
            if (core != null) return Target(core, null, McuStyle.display(core), back = core == Persona.JARVIS)
            val name = customs.firstOrNull { it.first == cid }?.second ?: n
            return Target(null, cid, name)
        }
        if (Regex("^(?:wapas karen|vapas karen|back to karen|karen pe wapas|wapas jarvis|vapas jarvis|back to jarvis|jarvis pe wapas|wapas friday|vapas friday|back to friday|friday pe wapas|main ai wapas)$").matches(t)) return Target(Persona.JARVIS, null, "Karen", back = true)
        return null
    }

    /** Persisted state (Prefs.persona + AiStore.active on the phone). */
    interface Store { var core: String; var custom: String }

    data class Active(val core: String, val custom: String) { val key get() = if (custom.isNotBlank()) "custom:$custom" else core }

    /** The state machine: apply [t] to [s]; returns (before, after). Control stays with the chosen AI until the next switch. */
    fun apply(s: Store, t: Target): Pair<Active, Active> {
        val before = Active(s.core, s.custom)
        if (t.customId != null) { s.custom = t.customId; if (s.core.isBlank()) s.core = Persona.JARVIS }
        else { s.core = t.core ?: Persona.JARVIS; s.custom = "" }
        return before to Active(s.core, s.custom)
    }

    /** What the incoming AI says (Hinglish, MCU tone). */
    fun line(t: Target, already: Boolean, user: String = "Sir"): String = when {
        t.customId != null -> if (already) "${t.name} yahin hai, bolo!" else "${t.name} ko control de diya. Ab seedha ${t.name} se baat karo. \"Karen wapas aao\" bolna, main laut aaunga."
        t.core == Persona.FRIDAY -> if (already) "Haan boss, Karen yahin hai. Bolo kya banana hai?" else "Haan boss, Karen here! Control mere paas. Video, reel, YouTube, Insta — bolo kya karna hai."
        t.core == Persona.EDITH -> if (already) "Karen online, $user. Batao kya code karna hai." else "Karen online, $user. Control mere paas hai. Website, app ya code — bolo, main bana dungi."
        else -> if (already) "Ji $user, Karen haazir hai." else "Karen wapas online, $user. Kya karna hai?"
    }
}

// =============================================================================== theme
object ThemeCmd {
    /** Persisted look. Defaults = his palette (teal #0A343F/#04717F, orange #FA963D, yellow #FCC565). */
    data class Look(val dark: Boolean = true, val accent: Int = ORANGE, val textScale: Float = 1f, val animations: Boolean = true,
                    val jarvisColor: Int = 0, val fridayColor: Int = 0, val edithColor: Int = 0) {
        fun toJson(): JSONObject = JSONObject().put("dark", dark).put("accent", accent).put("text", textScale.toDouble()).put("anim", animations)
            .put("jc", jarvisColor).put("fc", fridayColor).put("ec", edithColor)
        fun personaColor(p: String): Int = when (p) { Persona.FRIDAY -> fridayColor; Persona.EDITH -> edithColor; else -> jarvisColor }
        companion object {
            fun fromJson(s: String?): Look = try { val o = JSONObject(s ?: "{}")
                Look(o.optBoolean("dark", true), o.optInt("accent", ORANGE), o.optDouble("text", 1.0).toFloat().coerceIn(MIN_TEXT, MAX_TEXT), o.optBoolean("anim", true),
                    o.optInt("jc", 0), o.optInt("fc", 0), o.optInt("ec", 0)) } catch (_: Exception) { Look() }
        }
    }

    const val ORANGE = 0xFFFA963D.toInt()
    const val MIN_TEXT = 0.85f
    const val MAX_TEXT = 1.45f
    /** Bright enough for the dark text that sits on primary buttons. */
    val COLORS: LinkedHashMap<String, Pair<String, Int>> = linkedMapOf(
        "orange" to ("Orange" to ORANGE), "narangi" to ("Orange" to ORANGE), "santri" to ("Orange" to ORANGE),
        "yellow" to ("Yellow" to 0xFFFCC565.toInt()), "peela" to ("Yellow" to 0xFFFCC565.toInt()), "pila" to ("Yellow" to 0xFFFCC565.toInt()), "golden" to ("Golden" to 0xFFFFC94D.toInt()),
        "teal" to ("Teal" to 0xFF2EC4B6.toInt()), "cyan" to ("Cyan" to 0xFF22D3EE.toInt()), "aasmani" to ("Cyan" to 0xFF22D3EE.toInt()),
        "blue" to ("Blue" to 0xFF4DA3FF.toInt()), "neela" to ("Blue" to 0xFF4DA3FF.toInt()), "nila" to ("Blue" to 0xFF4DA3FF.toInt()), "neeli" to ("Blue" to 0xFF4DA3FF.toInt()),
        "green" to ("Green" to 0xFF3DDC97.toInt()), "hara" to ("Green" to 0xFF3DDC97.toInt()), "hari" to ("Green" to 0xFF3DDC97.toInt()),
        "red" to ("Red" to 0xFFFF6B6B.toInt()), "laal" to ("Red" to 0xFFFF6B6B.toInt()), "lal" to ("Red" to 0xFFFF6B6B.toInt()),
        "pink" to ("Pink" to 0xFFFF6FB5.toInt()), "gulabi" to ("Pink" to 0xFFFF6FB5.toInt()),
        "purple" to ("Purple" to 0xFFB794FF.toInt()), "baingani" to ("Purple" to 0xFFB794FF.toInt()), "jamuni" to ("Purple" to 0xFFB794FF.toInt()), "violet" to ("Purple" to 0xFFB794FF.toInt()),
        "white" to ("White" to 0xFFE8F1F2.toInt()), "safed" to ("White" to 0xFFE8F1F2.toInt()))
    /** "JARVIS ka colour badal" with no colour named → next in this cycle. */
    val CYCLE = listOf(0xFF22D3EE.toInt(), 0xFF3DDC97.toInt(), ORANGE, 0xFFFCC565.toInt(), 0xFFB794FF.toInt(), 0xFFFF6FB5.toInt(), 0xFF4DA3FF.toInt())

    sealed class Change {
        data class Dark(val on: Boolean) : Change()
        data class Accent(val name: String, val color: Int) : Change()
        data class Text(val step: Int) : Change()          // +1 bada, -1 chhota, 0 normal
        data class Anim(val on: Boolean) : Change()
        data class PersonaColor(val persona: String, val name: String?, val color: Int?) : Change()
        object Reset : Change()
    }

    private const val UI = "(?:app|theme|ui|screen|interface|look|jarvis app|display)"
    private const val DO = "(?:kar|karo|kar do|kar de|kardo|karde|kar dena|karna|kijiye|krdo|krde|kr do|kr de|banao|bana do|bana de|chahiye|lagao|laga do|on|on karo|chalu|chalu karo|please)"

    fun colorIn(t: String): Pair<String, Int>? {
        for ((k, v) in COLORS) if (Regex("(?:^|\\s)$k(?:\\s|$)").containsMatchIn(t)) return v
        Regex("#([0-9a-f]{6})").find(t)?.let { return ("#" + it.groupValues[1].uppercase(Locale.ROOT)) to (0xFF000000.toInt() or it.groupValues[1].toInt(16)) }
        return null
    }

    fun parse(text: String): Change? {
        val t = HomeText.norm(text).replace(Regex("^(?:jarvis|friday|edith)\\s+(?=(?:app|theme|ui|text|font|animation|dark|light|screen))"), "")
        // persona colour: "JARVIS ka colour badal", "FRIDAY ka rang pink kar"
        Regex("^(?:(?:mere |apna |apne )?)(jarvis|friday|edith)(?: ka| ki)? (?:colou?r|rang|colour theme|orb ka colou?r)(.*)$").find(t)?.let { m ->
            val p = when (m.groupValues[1]) { "friday" -> Persona.FRIDAY; "edith" -> Persona.EDITH; else -> Persona.JARVIS }
            val rest = m.groupValues[2]
            if (rest.isBlank() || Regex("\\b(?:badal|badlo|change|kar|karo|do|de)\\b").containsMatchIn(rest) || colorIn(rest) != null) {
                val c = colorIn(rest); return Change.PersonaColor(p, c?.first, c?.second)
            }
        }
        if (Regex("^(?:theme|look|app ka theme|app ka look|colou?rs?) (?:reset|default|normal|purana)(?: $DO)?$|^(?:default|purana|original) (?:theme|look|colou?r)(?: $DO| wapas)?(?: $DO)?$").matches(t)) return Change.Reset
        // animations
        if (Regex("\\banimations?\\b|\\banimation wala\\b").containsMatchIn(t)) {
            if (Regex("\\b(?:band|off|bandh|hata|hatao|hata do|mat|nahi|disable|stop|kam)\\b").containsMatchIn(t)) return Change.Anim(false)
            if (Regex("\\b(?:on|chalu|shuru|wapas|enable|lagao|start|kar do|karo)\\b").containsMatchIn(t)) return Change.Anim(true)
        }
        // text size
        if (Regex("\\b(?:text|font|akshar|letters|likhawat|writing|font size|text size)\\b").containsMatchIn(t) && !Regex("\\b(?:video|reel|caption|captions|thumbnail|slide)\\b").containsMatchIn(t)) {
            if (Regex("\\b(?:bada|bade|badi|big|bigger|large|zyada bada|aur bada|badha|badhao|increase)\\b").containsMatchIn(t)) return Change.Text(+1)
            if (Regex("\\b(?:chhota|chota|chhote|chote|small|smaller|kam|ghatao|decrease)\\b").containsMatchIn(t)) return Change.Text(-1)
            if (Regex("\\b(?:normal|default|theek|reset)\\b").containsMatchIn(t)) return Change.Text(0)
        }
        // dark / light
        val uiWord = Regex("\\b$UI\\b").containsMatchIn(t)
        val darkW = Regex("\\b(?:dark|kaala|kala|andhera|black|night)\\b").containsMatchIn(t)
        val lightW = Regex("\\b(?:light|white|safed|ujala|bright|day)\\b").containsMatchIn(t)
        val modeW = Regex("\\b(?:mode|theme)\\b").containsMatchIn(t)
        if ((darkW || lightW) && (uiWord || modeW) && !Regex("\\b(?:video|reel|website|web app|scene|3d|photo|image)\\b").containsMatchIn(t)) {
            if (lightW && !darkW) return Change.Dark(false)
            if (darkW) return Change.Dark(true)
        }
        // accent: "theme orange kar", "app ka colour blue kar", "app ko green kar de"
        if (uiWord && !Regex("\\b(?:video|reel|website|scene|3d|photo|image|button|background)\\b").containsMatchIn(t)) {
            val c = colorIn(t)
            if (c != null && (Regex("\\b(?:theme|colou?r|rang|accent)\\b").containsMatchIn(t) || Regex("\\b$DO\\b").containsMatchIn(t))) return Change.Accent(c.first, c.second)
        }
        return null
    }

    /** Apply and say what changed (Hinglish). */
    fun apply(l: Look, c: Change, current: String = Persona.JARVIS): Pair<Look, String> = when (c) {
        is Change.Dark -> l.copy(dark = c.on) to (if (c.on) "Dark mode on 🌙" else "Light mode on ☀️ (naye Karen screen aur ⚙️ settings pe; purani screens dark rahengi)")
        is Change.Accent -> l.copy(accent = c.color) to "Theme colour ${c.name} kar diya 🎨"
        is Change.Text -> {
            val ns = when { c.step > 0 -> (l.textScale + 0.15f).coerceAtMost(MAX_TEXT); c.step < 0 -> (l.textScale - 0.15f).coerceAtLeast(MIN_TEXT); else -> 1f }
            val r = Math.round(ns * 100f) / 100f
            l.copy(textScale = r) to when { c.step > 0 && r == l.textScale -> "Text pehle se sabse bada hai."; c.step < 0 && r == l.textScale -> "Text pehle se sabse chhota hai."
                c.step == 0 -> "Text normal size pe."; else -> "Text ${if (c.step > 0) "bada" else "chhota"} kar diya (${(r * 100).toInt()}%)." }
        }
        is Change.Anim -> l.copy(animations = c.on) to (if (c.on) "Animations wapas on ✨" else "Animations band — app ab shaant aur tez chalega.")
        is Change.PersonaColor -> {
            val cur = l.personaColor(c.persona)
            val col = c.color ?: CYCLE[(CYCLE.indexOf(cur) + 1).mod(CYCLE.size)]
            val name = c.name ?: COLORS.values.firstOrNull { it.second == col }?.first ?: "naya"
            val nl = when (c.persona) { Persona.FRIDAY -> l.copy(fridayColor = col); Persona.EDITH -> l.copy(edithColor = col); else -> l.copy(jarvisColor = col) }
            nl to "${McuStyle.display(c.persona)} ka colour ab $name 🎨"
        }
        Change.Reset -> Look() to "Theme wapas default (teal + orange)."
    }
}

// =============================================================================== chat history + cards
object ChatLog {
    enum class Kind(val id: String, val emoji: String, val label: String) {
        VIDEO("video", "🎞️", "Video"), SCENE("scene", "🧊", "3D scene"), PACK("pack", "📦", "Video pack"), WEBAPP("webapp", "👩‍💻", "Web app"),
        TRIP("trip", "🧭", "Trip plan"), INSTA("insta", "📸", "Insta pack"), HELP("help", "💡", "Ye try karo"), AI("ai", "🧪", "Custom AI"),
        MUSIC("music", "🎵", "Gaana"), RADAR("radar", "🌍", "Orbital Radar"), DESIGN("design", "🤖", "Robot / gadget design");
        companion object { fun of(s: String) = values().firstOrNull { it.id == s } ?: HELP }
    }

    /** A tappable result. [ref] = file path / uri / id the open action needs; [actions] = button labels → action ids. */
    data class Card(val kind: Kind, val key: String, val title: String, val sub: String, val ref: String, val extra: String = "") {
        fun toJson(): JSONObject = JSONObject().put("kind", kind.id).put("key", key).put("title", title).put("sub", sub).put("ref", ref).put("extra", extra)
        /** (label, action id) buttons. */
        fun actions(): List<Pair<String, String>> = when (kind) {
            Kind.VIDEO -> listOf("▶️ Dekho" to "play", "✂️ Editing studio" to "edit") + (if (extra.startsWith("multi|")) listOf("🎞️ Re-edit" to "multi") else emptyList())
            Kind.SCENE -> listOf("🧊 Kholo" to "open", "✏️ Change karo" to "change")
            Kind.PACK -> listOf("📦 Kholo" to "open")
            Kind.WEBAPP -> listOf("👩‍💻 Kholo" to "open", "▶️ Chalao" to "run")
            Kind.TRIP -> listOf("🧭 Kholo" to "open")
            Kind.RADAR -> listOf("🌍 Kholo" to "open")
            Kind.DESIGN -> listOf("🧊 3D" to "open", "🔌 Wiring" to "wiring", "💻 Code" to "code", "🧾 Parts" to "parts", "📦 STL" to "stl")
            Kind.INSTA -> listOf("📸 Kholo" to "open")
            Kind.AI -> listOf("💬 Baat karo" to "open")
            Kind.MUSIC -> when {
                ref.startsWith("mix:") -> listOf("🎧 Chalao" to "mix")
                ref == "sugg" -> listOf("▶️ Chalao" to "sugg")
                else -> listOf("⏮" to "prev", "⏯" to "toggle", "⏭" to "next", "❤️" to "fav")
            }
            Kind.HELP -> emptyList()
        }
        companion object { fun of(o: JSONObject) = Card(Kind.of(o.optString("kind")), o.optString("key"), o.optString("title"), o.optString("sub"), o.optString("ref"), o.optString("extra")) }
    }

    data class Item(val who: String, val text: String, val time: Long, val card: Card? = null) {
        fun toJson(): JSONObject = JSONObject().put("who", who).put("text", text).put("time", time).also { o -> card?.let { o.put("card", it.toJson()) } }
        companion object { fun of(o: JSONObject) = Item(o.optString("who"), o.optString("text"), o.optLong("time"), o.optJSONObject("card")?.let { Card.of(it) }) }
    }

    const val MAX = 300

    /** Append; very noisy system lines are kept out of his chat. */
    fun add(list: List<Item>, it: Item, max: Int = MAX): List<Item> {
        if (it.card == null && it.text.isBlank()) return list
        if (it.card == null && it.who == "SYS" && !keepSys(it.text)) return list
        val last = list.lastOrNull()
        if (last != null && last.card == null && it.card == null && last.who == it.who && last.text == it.text && it.time - last.time < 3000) return list
        return (list + it).takeLast(max)
    }
    /** Handoffs ("🔀 …"), AI switches, results and warnings stay; status chatter ("Face mode ON.") does not. */
    fun keepSys(t: String) = t.startsWith("🔀") || t.startsWith("🎨") || t.startsWith("⚠") || t.startsWith("✅") || t.startsWith("❌") || t.startsWith("🧭") || t.startsWith("🤖") || t.contains("→")

    /** A card replaces any earlier card with the same key (an edited 3D scene / web app updates in place, moved to the end). */
    fun upsert(list: List<Item>, card: Card, time: Long, who: String = "Karen", text: String = "", max: Int = MAX): List<Item> =
        (list.filterNot { it.card?.key == card.key } + Item(who, text, time, card)).takeLast(max)

    fun lastCard(list: List<Item>, kind: Kind): Card? = list.lastOrNull { it.card?.kind == kind }?.card

    fun encode(list: List<Item>): String = JSONArray().apply { list.forEach { put(it.toJson()) } }.toString()
    fun decode(s: String?): List<Item> = try { val a = JSONArray(s ?: "[]"); (0 until a.length()).mapNotNull { i -> a.optJSONObject(i)?.let { Item.of(it) } } } catch (_: Exception) { emptyList() }
}

// =============================================================================== the home command parser
object HomeCmds {
    sealed class Cmd {
        data class Switch(val target: PersonaSwitch.Target) : Cmd()
        data class Theme(val change: ThemeCmd.Change) : Cmd()
        /** [where] = "edit" (Edit Anything / editing studio), "studio" (timeline Studio) or "play". */
        data class OpenLastVideo(val where: String) : Cmd()
        /** Re-generate / modify the last 3D scene; [edit] blank = just open it for changes. */
        data class Change3D(val edit: String) : Cmd()
        data class Open(val dest: HomeRegistry.Dest) : Cmd()
        object Settings : Cmd()
        object ClearChat : Cmd()
        data class Help(val suggestions: List<HomeRegistry.Dest>) : Cmd()
        /** v1.25 JARVIS Music: play / control / favourites (see [MusicCmd]). */
        data class Music(val cmd: MusicCmd.Cmd) : Cmd()
        /** v1.26 🌍 Orbital Radar (see [RadarCmd]). */
        data class Radar(val cmd: RadarCmd.Cmd) : Cmd()
        /** v1.26 🤖 EDITH Robot/Gadget Designer (see [DesignCmd]). */
        data class Design(val cmd: DesignCmd.Cmd) : Cmd()
    }

    private const val OPEN = "(?:khol|kholo|khol do|khol de|kholna|kholiye|khole|open|open karo|open kar|open kar do|open kar de|dikhao|dikha do|dikha de|dikha|chalao|chala do|chalu karo|le chalo|le chal|pe le chalo|par le chalo|pe jao|par jao|mein jao|me jao|launch|launch karo|start karo|lao)"
    private val OPEN_RE = Regex("(?:^|\\s)$OPEN(?:\\s|$)")
    private val DO_RE = Regex("\\s(?:on karo|on kar do|on kardo|chalu karo|chalu kar do|start karo|shuru karo|karo|kar do|kardo|kar de|chalao|chala do)$")
    private val DO_SKIP = setOf("trip", "trips", "music", "reminders", "wallpaper", "look", "hud", "rates", "cricket", "weather", "news", "video_reminder", "memory", "modes", "settings_full", "self_check")   // self check karo = CP runs the check itself
    private val VIDEO_REF = Regex("\\b(?:is|ise|isko|iss|ye|yeh|ys|wo|woh|usko|use|last|pichli|pichhli|aakhri|akhri|latest|nayi|abhi wali|abhi ki|jo bani|edited|edit ki|banayi|banai)\\b.*\\b(?:video|reel|edit|clip)\\b|\\b(?:video|reel)\\b.*\\b(?:jo bani|jo banayi|jo edit ki|abhi bani)\\b")
    private val THREE_D = Regex("\\b(?:3d|3 d|teen d|three d)\\s*(?:scene|seen|model|studio)\\b")

    /** Parse one sentence. [customs] = his custom AIs (id, name); [recent] = the newest result card kind in his chat (lets a bare
     *  "scene ka background badal" mean the 3D scene he just made). Null → not a home command (the normal brain/router takes it). */
    fun parse(text: String, customs: List<Pair<String, String>> = emptyList(), recent: ChatLog.Kind? = null, music: MusicCmd.Ctx = MusicCmd.Ctx(), radarOpen: Boolean = false, designOpen: Boolean = false): Cmd? {
        PersonaSwitch.karenBack(text)?.let { return Cmd.Switch(it) }   // v1.68: before the address strip
        val text = IshaAlias.toEdith(text)   // v1.65.1: "Friday" = the coder persona
        val t0 = HomeText.norm(text)
        if (t0.isBlank()) return null
        // v1.26: before the persona switch ("EDITH, robotic arm design kar" is a design, not just "switch to EDITH") and before music ("radar chala")
        DesignCmd.parse(text, designOpen || recent == ChatLog.Kind.DESIGN)?.let { return Cmd.Design(it) }
        RadarCmd.parse(text, radarOpen || recent == ChatLog.Kind.RADAR)?.let { return Cmd.Radar(it) }
        PersonaSwitch.parse(text, customs)?.let { return Cmd.Switch(it) }
        ThemeCmd.parse(t0)?.let { return Cmd.Theme(it) }
        // "JARVIS, settings kholo" → strip a leading name for the rest (but "FRIDAY studio khol" is looked up whole first)
        val t = t0.replace(Regex("^(?:jarvis|friday|edith)\\s+"), "")
        if (music.active && Regex("^history(?: ko)? (?:saaf|clear|delete|mita|mitao)(?: (?:kar|karo|kar do|kar de|do))?$").matches(t)) return Cmd.Music(MusicCmd.Cmd.ClearHistory)
        if (Regex("^(?:chat|chats|chat history|history|baatein|purani baatein|conversation)(?: ko)? (?:clear|saaf|delete|mita|mitao|hata|hatao)(?: kar| karo| kar do| kar de| do)?$|^(?:clear|delete) (?:chat|history)$").matches(t)) return Cmd.ClearChat
        // open the last video in an editor: "is video ko editing studio mein khol", "last video studio mein kholo"
        val wantsEditor = Regex("\\b(?:editing studio|edit studio|editor|edit anything|editing|re edit|reedit|dobara edit)\\b").containsMatchIn(t)
        val wantsStudio = Regex("\\b(?:studio|timeline)\\b").containsMatchIn(t) && !Regex("\\b(?:friday studio|creator studio|3d studio|scene studio|editing studio|edit studio)\\b").containsMatchIn(t)
        if (VIDEO_REF.containsMatchIn(t) && (OPEN_RE.containsMatchIn(t) || Regex("\\b(?:mein daal|me daal|mai daal|mein le|me le|import|play|chalao|dekhna|dikhao)\\b").containsMatchIn(t))) {
            if (wantsEditor) return Cmd.OpenLastVideo("edit")
            if (wantsStudio) return Cmd.OpenLastVideo("studio")
            if (Regex("\\b(?:play|chalao|dekhna|dikhao|dikha)\\b").containsMatchIn(t)) return Cmd.OpenLastVideo("play")
        }
        // 3D: "3D scene mein background badal ke blue kar", "3D scene ko change kar", "last 3d scene kholo"
        val has3d = THREE_D.containsMatchIn(t)
        val bareScene = !has3d && recent == ChatLog.Kind.SCENE && Regex("\\b(?:scene|seen)\\b").containsMatchIn(t)
        if (has3d || bareScene) {
            val changeW = Regex("\\b(?:change|badal|badlo|badla|badle|modify|edit|update|hata|hatao|hata do|add|daal|daalo|dalo|laga|lagao|rang|colou?r|bada|chhota|ghuma|ghumao|move|left|right|upar|neeche|aur|background|sky|aasman|aasmaan)\\b").containsMatchIn(t) || ThemeCmd.colorIn(t) != null
            val createW = Regex("\\b(?:banao|bana do|bana de|bana|generate|naya|nayi|new|create)\\b").containsMatchIn(t)
            val openW = OPEN_RE.containsMatchIn(t)
            val strongChange = Regex("\\b(?:change|badal|badlo|badla|badle|modify|update|hata|hatao)\\b").containsMatchIn(t)
            if (createW && !strongChange) return null                  // "3D scene banao … blue sky wala" stays with the scene generator
            if (openW && !changeW) {
                if (Regex("\\bstudio\\b").containsMatchIn(t) && !Regex("\\b(?:last|pichla|pichhla|pichli|aakhri|wala|wo|woh|ye|is|purana|mera)\\b").containsMatchIn(t)) return Cmd.Open(HomeRegistry.byId("scene3d")!!)
                return Cmd.Change3D("")
            }
            if (changeW) {
                val edit = t.replace(Regex("^.*?\\b(?:(?:3d|3 d|teen d|three d)\\s*)?(?:scene|seen|model)\\b\\s*(?:(?:mein|me|mai|ko|ka|ki|ke|wale|wala)\\b\\s*)?"), "").trim()
                val generic = edit.isBlank() || Regex("^(?:change|badal|badlo|modify|edit|update)(?: (?:kar|karo|kar do|kar de|do|de|dena))?$").matches(edit)
                return Cmd.Change3D(if (generic) "" else edit)
            }
        }
        // v1.25 music: "Tum Hi Ho chala", "Arijit ke gaane", "agla gaana" (edit-context song/music words stay with FRIDAY's editor — MusicCmd guards them)
        if (!Regex("\\b(?:music settings|music player|jarvis music|music history|gaane ki settings|song settings)\\b").containsMatchIn(t) || !OPEN_RE.containsMatchIn(t)) {
            val mctx = music.copy(isOther = { s -> HomeRegistry.find(s)?.let { d -> d.id != "music" } == true || music.isOther(s) })
            MusicCmd.parse(text, mctx)?.let { return Cmd.Music(it) }
        }
        // settings: "settings khol", "settings" — but "phone ki settings" stays the phone's
        if (!Regex("\\b(?:phone|mobile|wifi|wi fi|bluetooth|android|system|display settings|sound settings)\\b").containsMatchIn(t) &&
            Regex("^(?:(?:jarvis |app |apni |app ki |jarvis ki )?(?:settings?|setting|tools|menu|options)(?: screen| page)?)(?: $OPEN)?$|^$OPEN (?:settings?|tools|menu)$").matches(t)) return Cmd.Settings
        // help
        if (Regex("^(?:help|madad|commands|command list|kya kya kar sakte ho|kya kya kar sakta hai|kya kya kar sakti ho|tum kya kar sakte ho|kya karu|what can you do|options batao)$").matches(t)) return Cmd.Help(HomeRegistry.suggest("", 6))
        // open a screen: needs an "open" verb (so "trip plan kar Manali" / "self check karo" keep their normal commands) or the exact name
        val dest = HomeRegistry.find(t0) ?: HomeRegistry.find(t)
        if (dest != null) {
            val exact = dest.keys.any { it == t || it == t0 } || HomeText.norm(dest.title) == t
            if (OPEN_RE.containsMatchIn(t) || exact) {
                // "FRIDAY studio khol" vs "studio khol": find() picks the longest key already
                return Cmd.Open(dest)
            }
            // v1.62 (voice audit fix 9): "editor test karo", "autopilot on karo", "baat cheet mode on karo" — the name + a do-verb opens it too
            val m = DO_RE.find(t)
            // v1.65.1: a phone toggle ("power saving on karo", "battery saver on karo") is the phone's, not the Power Pack screen
            if (m != null && dest.id !in DO_SKIP && (try { PowerParser.parse(text) } catch (_: Throwable) { null }) == null) {
                val rest = t.substring(0, m.range.first).trim()
                val key = dest.keys.filter { k -> Regex("(?:^|\\s)" + Regex.escape(k) + "(?:\\s|$)").containsMatchIn(rest) }.maxByOrNull { it.length }
                if (key != null && rest.replace(key, " ").trim().split(Regex("\\s+")).filter { it.isNotBlank() && it !in setOf("mera", "meri", "mere", "jarvis", "ka", "ki", "ko", "wala", "wali", "se") }.size <= 2) return Cmd.Open(dest)
            }
        }
        return null
    }
}

/** v1.24: "background badal ke blue kar" / "aasmaan pink kar do" on a 3D scene → sky gradient (top, bottom) hex. */
object SceneBg {
    fun parse(text: String): Pair<String, String>? {
        val t = HomeText.norm(text)
        if (!Regex("\\b(?:background|bg|back ground|sky|aasman|aasmaan|asman|aakash|piche ka|peeche ka|backdrop|wall ka colou?r|deewar)\\b").containsMatchIn(t)) return null
        val c = ThemeCmd.colorIn(t) ?: return null
        val hex = String.format(Locale.ROOT, "#%06X", c.second and 0xFFFFFF)
        return shade(c.second) to hex
    }
    /** A darker top for the gradient. */
    fun shade(c: Int): String { val r = ((c shr 16) and 255) * 35 / 100; val g = ((c shr 8) and 255) * 35 / 100; val b = (c and 255) * 35 / 100
        return String.format(Locale.ROOT, "#%02X%02X%02X", r, g, b) }
}
