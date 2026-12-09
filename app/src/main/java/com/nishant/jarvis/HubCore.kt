package com.nishant.jarvis

import java.util.Locale

/**
 * v1.33 "Sab ek jagah" (Nishant, Oct 30 1:11 PM: "bhot sare to app mai do do baar repeat ho rahe hai").
 *
 * Pure (no Android views), unit-tested in V133HubTest. The v1.24 [HomeRegistry] (58 old destinations, every spoken key, the CapabilityTest ids)
 * stays exactly as it was so voice/chat keep working; this file folds those 58 rows into 29 home entries under the three personas + Settings.
 *  - every old id is a member of exactly ONE [Feature]; the feature's first member (or [Feature.open]) is what its home row opens
 *  - an old id that was a sub-screen ("app_lock", "remote_lost") still opens that exact sub-screen from voice / search
 *  - superseded screens ([REDIRECT]) are hidden; their ids open the merged screen instead
 */
object FeatureHub {
    enum class Section(val label: String, val emoji: String, val sub: String) {
        JARVIS("Karen (boss) · phone, music & daily", "💜", "Phone control, baat-cheet, info, wallpaper, Desk Buddy"),
        FRIDAY("Karen · YouTube, Insta & video", "🧡", "Editing, ideas, posts"),
        EDITH("Karen · coding", "🔵", "Code, website, app, gadgets, Idea Lab, hacker guard"),
        SETTINGS("Settings", "⚙️", "Jagana, awaaz, look, key")
    }

    /** One home entry. [members] = the old v1.24 [HomeRegistry] ids folded into it (first = default screen unless [open] is set). */
    data class Feature(val id: String, val section: Section, val emoji: String, val title: String, val sub: String, val members: List<String>, val open: String? = null,
                       val extraKeys: List<String> = emptyList())

    val ALL: List<Feature> = listOf(
        // ---- JARVIS
        Feature("modes", Section.JARVIS, "🎛️", "Modes", "Coding · Chill · Work · Shoot · Sleep · Game — ek tap mein poora phone us mood mein", listOf("modes"),   // v1.56
            extraKeys = listOf("mode", "modes", "coding mode", "chill mode", "work mode", "shoot mode", "sleep mode", "game mode")),
        Feature("voice_chat", Section.JARVIS, "🗣️", "Bol ke baat (voice chat)", "Hands-free baat, jawab ke baad khud sunta hai", listOf("voice_chat")),
        Feature("pdf_chat", Section.JARVIS, "📄", "PDF se baat", "PDF / notes do, sawaal poocho — page number ke saath", listOf("pdf_chat")),
        Feature("browser", Section.JARVIS, "🌐", "Karen Browser", "Tabs, downloads + AI agent (Flipkart/Amazon dhoondh)", listOf("browser")),
        Feature("image_ask", Section.JARVIS, "📷", "Photo se poocho", "Photo dikhao, sawaal poocho", listOf("image_ask")),
        Feature("watch_later", Section.JARVIS, "🍿", "Movies · Watch later", "Bolo \"Jawan movie chalao\" · baad mein dekhne wali list", listOf("watch_later")),   // v1.68
        Feature("music", Section.JARVIS, "🎵", "Karen Music", "Gaane chalao · favourites · history", listOf("music")),
        Feature("live_info", Section.JARVIS, "📡", "Live: cricket · news · mausam · rates", "Ek tap mein aaj ka haal", listOf("cricket", "news", "weather", "rates"), open = "live_info",
            extraKeys = listOf("live info", "aaj ka haal", "live updates")),
        Feature("wallpaper", Section.JARVIS, "🖌️", "Wallpaper (Ready + AI + Live + 3D)", "Ready HD gallery · jo bolo wahi banega · live · 3D", listOf("wallpaper")),
        Feature("power", Section.JARVIS, "⚡", "Phone power", "Dashboard · app lock · files · health reminders", listOf("power", "dashboard", "app_lock", "files", "reminders")),   // v1.55: clap/shake → Settings › More › Jagana
        Feature("agent", Section.JARVIS, "✅", "Multi-step kaam", "Ek line mein kai kaam, checklist ke saath", listOf("agent")),
        Feature("remote", Section.JARVIS, "📡", "Remote Karen", "Dusre phone se control · scheduled messages · phone kho gaya", listOf("remote", "remote_schedule", "remote_lost")),
        Feature("connect_apps", Section.JARVIS, "🔗", "Connect apps", "WhatsApp · Drive · Calendar · Gmail · YouTube · Canva · koi bhi app", listOf("connect_apps", "yt_connect")),
        Feature("telegram", Section.JARVIS, "✈️", "Telegram bot", "Telegram pe Karen se chat — sirf tumhara account", listOf("telegram")),
        Feature("trip", Section.JARVIS, "🧭", "Trip planner", "Route, kharcha, din-wise plan · purane trips", listOf("trip", "trips")),
        Feature("radar", Section.JARVIS, "🌍", "Orbital Radar (globe)", "ISS, bhukamp, mausam, flights, live cams", listOf("radar")),
        Feature("memory", Section.JARVIS, "🧠", "Memory Core", "Yaadein & profile: jo yaad rakhne ko bola + jo Karen ne seekha", listOf("memory", "profile")),
        Feature("gallery", Section.FRIDAY, "🖼️", "Gallery (images, 3D models)", "Banaye hue images aur 3D models", listOf("gallery")),
        // ---- FRIDAY
        Feature("video_editor", Section.FRIDAY, "🎬", "Video Editor", "1 video = Creator Reel · 2–10 = Edit Anything · Cartoon Short · Meri Videos · timeline",
            listOf("auto_edit", "edit_anything", "studio", "videos", "video_hub"), open = "video_editor", extraKeys = listOf("video editor", "editor", "editing", "video edit")),
        Feature("friday_studio", Section.FRIDAY, "💡", "Karen Creator Studio", "Ideas · YouTube pack · Insta pack · calendar + reminder · comment reply",
            listOf("friday_studio", "video_pack", "insta_pack", "calendar", "video_reminder", "comment_reply", "creator_desk", "ai_edit")),
        Feature("post_scheduler", Section.FRIDAY, "📤", "Auto-post", "Insta/YouTube pe time pe post · Drive se Auto-Pilot", listOf("post_scheduler", "autopilot")),
        Feature("scene3d", Section.FRIDAY, "🧊", "3D Scene Studio", "Bolke 3D scene, ghumao, reel video", listOf("scene3d")),
        // ---- EDITH
        Feature("video_player", Section.FRIDAY, "▶️", "Video player (MX jaisa)", "Phone ki videos · MP4, MKV, WebM · speed, audio track, subtitles (SRT/VTT)", listOf("video_player")),   // v0.9.0
        Feature("code_studio", Section.EDITH, "💻", "Karen Code Studio", "Har language: run, input, auto-fix, ZIP, website live · purane projects bhi", listOf("code_studio", "edith", "code_library")),
        Feature("app_builder", Section.EDITH, "📱", "App Builder (CodeAssist)", "Bolke Android app · 11 ready apps · CodeAssist mein ▶ Run · error theek karo", listOf("app_builder")),   // v1.40
        Feature("designer", Section.EDITH, "🤖", "Gadget / Robot Designer", "AI design, 3D, wiring, code, parts, STL", listOf("designer")),
        Feature("idea_lab", Section.EDITH, "💡", "Idea Lab", "App/product idea → plan → test page → code", listOf("idea_lab")),   // v1.62: own voice/home entry (was Settings-only)
        Feature("ai_creator", Section.EDITH, "🧪", "AI Creator (apni AI)", "Apni AI banao + AI web apps (chatbot, quiz…)", listOf("ai_creator", "edith_ai_apps")),
        // ---- Settings
        Feature("wake_test", Section.SETTINGS, "🎙️", "Wake word (“Karen” bolke jagao)", "ON/OFF + test · taali / phone hilana", listOf("wake_test", "gestures")),
        Feature("voices", Section.SETTINGS, "🗣️", "Awaaz, bhasha & greeting", "36 voices · 🌐 35 bhashayein (Tamil, Spanish…) · app kholte hi kya bole", listOf("voices", "greeting", "bhasha")),
        Feature("look", Section.SETTINGS, "🎨", "Look", "Dark/light, colour, text · HUD style · character", listOf("look", "hud", "character")),
        Feature("mcu_hub", Section.SETTINGS, "🤝", "AI team", "Kaam ka batwara · rules · khud se batana", listOf("mcu_hub", "karen_os")),
        Feature("ai_brain", Section.SETTINGS, "🧠", "AI Brain — saari API keys", "Gemini · Groq · OpenRouter · Pixabay · HF · Telegram · Kaggle — sab keys ek jagah", listOf("ai_brain"),   // v1.41; v1.53 all keys
            extraKeys = listOf("api key", "api keys", "gemini key", "pixabay key", "stock key", "b-roll key", "broll key", "hf token", "telegram token", "kaggle code", "keys")),
        Feature("settings_full", Section.SETTINGS, "⚙️", "Saari settings", "Naam, awaaz, permission (kam/normal/har baar), advanced", listOf("settings_full", "permissions")),
        Feature("self_check", Section.SETTINGS, "🩺", "Self-check", "Kya kaam kar raha hai, kya laal hai · editor test", listOf("self_check", "editor_test")),
        Feature("about", Section.SETTINGS, "ℹ️", "About & tips", "Version, kya naya hai, tips dobara", listOf("about", "intro", "tools")),
    )

    /** Superseded screens: their old id opens the merged destination instead of the old screen (old code kept, hidden). */
    val REDIRECT: Map<String, String> = mapOf("creator_desk" to "friday_studio", "edith_ai_apps" to "ai_creator")

    /** Live-info pills: label → chat command (same commands the old 4 rows ran). */
    val LIVE: List<Pair<String, String>> = listOf("🏏 Cricket" to "cricket score batao", "📰 News" to "news sunao", "🌦️ Mausam" to "aaj ka mausam batao", "💰 Rates" to "aaj ke rates batao")

    /** Friday build (v0.3.0): the menu shows the Friday boss section and Settings only. The FRIDAY and EDITH persona sections are
     *  hidden from the menu and from recents; their code stays, and voice and search still reach every entry. */
    val HIDDEN_SECTIONS: Set<Section> = emptySet()   // v0.5.0: all AI sections back on the menu (Friday is the only persona the user sees)

    fun byId(id: String): Feature? = ALL.firstOrNull { it.id == id }
    /** The ONE feature an old (or new) id belongs to. */
    fun featureOf(id: String): Feature? = byId(id) ?: ALL.firstOrNull { id in it.members }
    fun section(s: Section): List<Feature> = ALL.filter { it.section == s }

    /** What an id opens: a redirect target, else itself. A feature id opens [Feature.open] or its first member. */
    fun target(id: String): String {
        REDIRECT[id]?.let { return target(it) }
        val f = byId(id)
        if (f != null) return f.open ?: f.members.first()
        return id
    }

    private fun norm(s: String) = HomeText.norm(s)

    /** Search hit: a feature, and (when the words named a sub-screen) the member to open directly. */
    data class Hit(val feature: Feature, val member: HomeRegistry.Dest?)

    /** Every word must hit the feature (title, helper, section, its members' titles/keys). Sub-screen named → shown as its own row. */
    fun search(q: String): List<Hit> {
        val words = norm(q).split(" ").filter { it.length >= 2 }
        if (words.isEmpty()) return ALL.map { Hit(it, null) }
        val out = ArrayList<Hit>()
        for (f in ALL) {
            val own = norm(f.title + " " + f.sub + " " + f.section.label + " " + f.extraKeys.joinToString(" "))
            val mem = f.members.mapNotNull { HomeRegistry.byId(it) }
            val hay = own + " " + mem.joinToString(" ") { norm(it.title + " " + it.sub + " " + it.keys.joinToString(" ")) }
            if (!words.all { hay.contains(it) }) continue
            out.add(Hit(f, null))
            val ownHit = words.all { own.contains(it) }
            mem.filter { m -> m.id != target(f.id) && m.id !in REDIRECT &&
                    (words.all { norm(m.title).contains(it) } || (!ownHit && words.all { norm(m.title + " " + m.sub + " " + m.keys.joinToString(" ")).contains(it) })) }
                .forEach { out.add(Hit(f, it)) }
        }
        return out
    }

    // ---- recent ("Haal hi mein khola"): newest first, feature ids, max 4
    fun pushRecent(list: List<String>, id: String, max: Int = 4): List<String> {
        val f = featureOf(id)?.id ?: return list
        return (listOf(f) + list.filter { it != f && byId(it) != null }).take(max)
    }
    fun decodeRecent(s: String?): List<String> = (s ?: "").split(',').map { it.trim() }.filter { byId(it) != null }.distinct().take(4)
    fun encodeRecent(l: List<String>): String = l.joinToString(",")

    /** Stats for the audit / About: old rows vs new entries. */
    fun summary(): String = "${HomeRegistry.ALL.size} purane rows → ${ALL.size} entries (${Section.values().joinToString(" · ") { s -> "${s.name} ${section(s).size}" }})"
    fun lower(s: String) = s.lowercase(Locale.ROOT)
}
