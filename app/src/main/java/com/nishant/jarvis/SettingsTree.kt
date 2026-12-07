package com.nishant.jarvis

/**
 * v1.55 "Settings: 4 options" (Nishant, Nov 1 1:58 PM): tapping Settings shows exactly four cards — JARVIS, FRIDAY, EDITH, More settings.
 * A persona card lists ONLY what that AI does (from [PersonaOwner] / [FeatureHub]); More settings holds everything no AI runs
 * (awaaz, rang, character, API keys, jagana, bhasha, overlay, Android permissions, naam, backup/about).
 * Every setting / feature is in exactly ONE place (V155SettingsTest walks the whole tree). Pure: no Android views.
 */
object SettingsTree {
    enum class Kind { PAGE, DEST, INLINE }

    /** One row. [target] = a page id (PAGE), a FeatureHub / HomeRegistry id (DEST) or an inline control key (INLINE).
     *  [covers] = old Dest ids this row now answers for (old voice phrases resolve here). [tech] = small grey detail. */
    data class Row(val id: String, val emoji: String, val title: String, val help: String, val kind: Kind, val target: String,
                   val covers: List<String> = emptyList(), val tech: String = "", val keys: List<String> = emptyList())
    data class Section(val title: String, val rows: List<Row>)
    data class Page(val id: String, val emoji: String, val title: String, val help: String, val persona: String?, val sections: List<Section>) {
        val rows: List<Row> get() = sections.flatMap { it.rows }
    }

    const val TOP = "top"; const val JARVIS = "jarvis"; const val FRIDAY = "friday"; const val EDITH = "edith"; const val MORE = "more"
    const val VOICE = "voice"; const val CHARACTER = "character"; const val WAKE = "wake"; const val OVERLAY = "overlay"; const val ADVANCED = "advanced"; const val THREED = "threed"

    private fun page(id: String, e: String, t: String, h: String) = Row(id, e, t, h, Kind.PAGE, id)
    private fun dest(id: String, e: String, t: String, h: String, tech: String = "", keys: List<String> = emptyList()) = Row(id, e, t, h, Kind.DEST, id, tech = tech, keys = keys)
    private fun inline(id: String, e: String, t: String, h: String, tech: String = "", keys: List<String> = emptyList()) = Row(id, e, t, h, Kind.INLINE, id, tech = tech, keys = keys)
    private fun feature(f: FeatureHub.Feature) = Row(f.id, f.emoji, f.title, f.sub, Kind.DEST, f.id)

    /** The 5 cards (v0.7.0, Nishant Nov 12 3:28 PM): Coding, Editing, Phone Control, 3D, More settings. */
    val CARDS: List<Row> = listOf(
        Row(EDITH, "💻", "Coding", "Code Studio, App Builder, website, app aur game banao — sab Friday ke chat se", Kind.PAGE, EDITH),
        Row(FRIDAY, "🎬", "Editing", "Video editor, auto edit, captions, title/hashtag, Creator Studio, Auto-post — sab Friday ke chat se", Kind.PAGE, FRIDAY),
        Row(JARVIS, "📱", "Phone Control", "Call, WhatsApp, torch, volume, alarm, apps, screenshot, Mobile Control — sab Friday ke chat se", Kind.PAGE, JARVIS),
        Row(THREED, "🧊", "3D", "3D Scene Studio aur 3D cheezein — Friday ke chat se", Kind.PAGE, THREED),
        Row(MORE, "⚙️", "More settings", "Personality, Memory Core, Permissions, Gallery, Telegram, trip, radar, connect apps aur baaki", Kind.PAGE, MORE))

    private fun personaFeatures(s: FeatureHub.Section) = FeatureHub.section(s).map(::feature)
    private fun fe(id: String): Row? = FeatureHub.byId(id)?.let(::feature)
    private fun fes(vararg ids: String): List<Row> = ids.mapNotNull { fe(it) }

    val PAGES: List<Page> by lazy { listOf(
        Page(TOP, "⚙️", "Settings", "Kis cheez ki setting? Ek tab chuno.", null, listOf(Section("", CARDS))),
        Page(JARVIS, "📱", "Phone Control", "Phone ka saara kaam — sirf Friday ke chat se chalta hai", Persona.JARVIS, listOf(
            Section("Mobile Control: Friday phone kaise chalaye", listOf(
                inline("risk_mode", "🛡️", "Permission kitni baar poochhe", "Kam = seedha kaam, sirf badi cheez (paise, delete, post) pe poochhega", keys = listOf("permission", "kam normal har baar", "hamesha allow")),
                inline("wa_autosend", "🟢", "WhatsApp message seedha bhejo", "Bolte hi message chala jaye (saved contact ko)", keys = listOf("whatsapp auto send")),
                inline("my_contact", "📩", "Mera email / WhatsApp number", "\"Mujhe email karo / mujhe bhejo\" isi pe jayega", keys = listOf("mera email", "mera number")),
                inline("city", "🌦️", "Mera shahar", "Mausam isi shahar ka batayega", keys = listOf("city", "shahar")),
                inline("clear_context", "🧹", "Baat-cheet saaf karo", "Friday purani chat bhool jaaye (yaadein safe rahengi)", keys = listOf("chat context")))),
            Section("Mobile Control: kaun se kaam Friday kar sake", listOf(
                inline("mc_flashlight", "🔦", "Flashlight (torch)", "Torch on/off aur blink · ON = Friday torch chalayegi", keys = listOf("torch", "flashlight")),
                inline("mc_brightness", "🔆", "Brightness", "Screen brightness badhana/ghatana", keys = listOf("brightness")),
                inline("mc_volume", "🔊", "Volume", "Volume up/down/mute", keys = listOf("volume")),
                inline("mc_apps", "📂", "Apps kholna", "\"WhatsApp kholo\", \"YouTube kholo\"", keys = listOf("open app")),
                inline("mc_wa_send", "💬", "WhatsApp message bhejna", "\"Rahul ko message karo\" · ON = bhejne ki ijazat", keys = listOf("whatsapp message")),
                inline("mc_wa_call", "📞", "WhatsApp call", "\"Rahul ko WhatsApp call karo\"", keys = listOf("whatsapp call")),
                inline("mc_reminders", "⏰", "Alarm aur timer", "\"5 baje alarm\", \"10 minute timer\"", keys = listOf("alarm", "timer")))),
            Section("Phone actions (v0.8.0): kya kya ho sakta hai aur kis permission se", listOf(
                inline("phone_actions_list", "📋", "Phone actions ki list", "Har action, uski permission, aur jo Android nahi karne deta", keys = listOf("phone actions", "permission")))),
            Section("Phone ke features", fes("modes", "power", "agent", "remote")))),
        Page(FRIDAY, "🎬", "Editing", "Video, captions, Creator Studio, Auto-post — sirf Friday ke editing kaam", Persona.FRIDAY, listOf(
            Section("Editing ki settings", listOf(
                inline("editor_pro", "🎬", "Real editor (v1.63)", "B-roll, transitions + whoosh, neeche shadow, tight cuts — sab ON", tech = "Pixabay B-roll · push/whip/zoom · bottom shadow",
                    keys = listOf("b-roll", "broll", "transition", "shadow", "bottom shadow", "silence cut", "tight cut", "whoosh")),
                Row("editor_style", "🎨", "Edit ka style (preset)", "Har nayi video ka default look: Creator Reel, Viral, Cartoon, captions", Kind.DEST, "editor_style", keys = listOf("captions", "subtitle", "preset", "auto edit")),
                inline("editor_export", "📐", "Video quality", "Kitni saaf video bane (zyada = thoda dheere)", tech = "Export 720p / 1080p", keys = listOf("export quality", "1080p")))),
            Section("Editing features", fes("video_editor", "friday_studio", "video_player") + listOf(
                dest("ai_edit", "🪄", "AI photo edit", "Photo ka background hatao, rang, style — bolke"))),
            Section("YouTube Automation", fes("post_scheduler") + listOf(
                inline("youtube_key", "▶️", "YouTube API key", "YouTube Data API key yahan save hoti hai (phone pe hi, AI Brain ki tarah). Koi key file ya zip mein nahi jaati.", tech = "YouTube Data API v3", keys = listOf("youtube key", "api key", "youtube api")))))),
        Page(EDITH, "💻", "Coding", "Code, website, app, game — sirf Friday ke code kaam aur unki settings", Persona.EDITH, listOf(
            Section("Friday kaise code kare", listOf(
                inline("edith_model", "🧠", "Code likhne ka model", "Code likhne wala AI (zyada = behtar code, thoda dheere)", tech = "Gemini model", keys = listOf("isha model", "edith model")))),
            Section("Coding features", fes("code_studio", "app_builder") + listOf(
                dest("edith", "🌐", "Website / web app banao", "Friday ke projects: website, web app, Android project"),
                dest("repo_ai", "🗂️", "Repo AI (GitHub project samjho)", "Kisi bhi GitHub project se sawaal poocho"),
                dest("auto_manage", "🤖", "AutoCut App & Site Manager", "AutoCut live stats, reviews, AI code edit, backups, CodeAssist & website updates"))))),
        Page(THREED, "🧊", "3D", "3D cheezein — sirf Friday ke 3D kaam", null, listOf(
            Section("3D features", fes("scene3d")))),
        Page(MORE, "⚙️", "More settings", "App ki apni settings, aur baaki sab features", null, listOf(
            Section("Friday personality aur dikhna", listOf(
                Row(CHARACTER, "🧍", "Personality", "Friday ka look aur swabhaav (shaant, masti, strict) — ek hi jagah", Kind.PAGE, CHARACTER, covers = listOf("character", "personality")),
                Row(VOICE, "🗣️", "Awaaz aur bolne ki speed", "Friday ki Gemini awaaz, ▶ sample, phone ki awaaz", Kind.PAGE, VOICE, covers = listOf("voices")),
                Row("look", "🎨", "Rang aur theme", "Dark/light, colour, text size", Kind.DEST, "look"),
                Row(OVERLAY, "🌀", "Orb aur overlay", "Chat ka orb, uska size, floating bubble, neeche text", Kind.PAGE, OVERLAY),
                dest("greeting", "👋", "App khulte hi kya bole", "Greeting aur din ki pehli baat"))),
            Section("Memory, apps aur baaki features", fes("memory", "gallery", "designer", "idea_lab", "ai_creator", "telegram", "trip", "radar", "connect_apps")),
            Section("Aur features", fes("music", "browser", "pdf_chat", "image_ask", "live_info", "wallpaper", "voice_chat")),
            Section("Keys aur dimaag", listOf(
                dest("ai_brain", "🔑", "API keys (sab ek jagah)", "Gemini, Groq, Pixabay, HF, Telegram — saari keys yahin", tech = "AI Brain"),
                Row("mcu_hub", "🤝", "AI team: kaun kya karega", "Kaam ka batwara — kaunsa kaam kis AI ka", Kind.DEST, "mcu_hub", covers = listOf("roles")),
                inline("auto_route", "🔀", "Sahi AI khud aaye", "Friday boss + phone, code, video — sahi kaam Friday khud sambhaalti hai", tech = "Auto-route"))),
            Section("Jagana aur bhasha", listOf(
                Row(WAKE, "🎙️", "\"Friday\" bolke jagana", "Wake word, taali / phone hilana, sunne ki status", Kind.PAGE, WAKE),
                dest("bhasha", "🌐", "Bhasha", "Friday kis bhasha mein sune aur bole (Hindi, Tamil, English…)"),
                inline("speech_lang", "🔤", "Jawab ki likhawat", "Hinglish (Roman), Hindi (देवनागरी) ya English"))),
            Section("Phone aur app", listOf(
                dest("permissions", "🔐", "Permissions", "Mic, notification, screen control — kya mila, kya baaki"),
                inline("name", "🙋", "Tumhara naam", "Friday isi naam se bulayega"),
                Row(ADVANCED, "🧰", "Shortcuts aur extra", "Default assistant, home shortcut, quick tile, phone ki awaaz", Kind.PAGE, ADVANCED),
                Row("self_check", "🩺", "Self-check", "Kya chal raha hai, kya laal hai — ek tap mein", Kind.DEST, "self_check", covers = listOf("editor_test")),
                Row("about", "ℹ️", "Backup, version aur tips", "Kya naya hai, tips dobara", Kind.DEST, "about", covers = listOf("intro", "tools"), keys = listOf("backup", "version", "saare tools")))))),
                Page(VOICE, "🗣️", "Awaaz", "Teeno AI ki awaaz — pehle suno, phir chuno.", null, listOf(
            Section("", listOf(
                inline("barge_in", "✋", "Bolte waqt rok do", "Friday bol rahi ho aur aap bolna shuru karo to wo ruk jaayegi aur aapko sunegi. OFF = jawab poora bolegi", tech = "Barge-in · default ON", keys = listOf("barge in", "beech mein rok", "ruk jao", "rukna")),
                inline("live_voice", "🎙️", "Live voice (Gemini Live)", "ON = aapki awaaz seedha Gemini Live ko jaati hai, jawab bhi wahin se. OFF = phone ka recognizer", tech = "Default ON", keys = listOf("live voice", "gemini live", "mic", "awaaz sunna")),
                inline("gemini_voice", "✨", "Asli jaisi nayi awaaz", "Gemini se: Charon · Sulafat · Aoede. Limit khatam / net nahi → neeche wali awaaz khud", tech = "Gemini Live · AI Brain wali key", keys = listOf("gemini voice", "gemini awaaz", "voice cache", "cache saaf", "charon", "sulafat", "aoede")),
                inline("voice_picker", "🗣️", "Awaaz chuno", "Friday — har awaaz ke saath ▶ sample", keys = listOf("voice", "awaaz badlo")),
                inline("voice_speed", "⏩", "Bolne ki speed", "Tez ya dheere"),
                inline("voice_offline", "📴", "Phone ki awaaz (bina internet)", "Net na ho tab yahi bolegi", tech = "Android TTS"))))),
        Page(CHARACTER, "🧍", "Personality", "Friday ka look aur swabhaav chuno", null, listOf(
            Section("", listOf(
                inline("char_look", "🖼️", "Look", "Cartoon character, asli chehra ya sirf orb"),
                inline("char_tone", "🎭", "Swabhaav", "Normal, Shaant, Masti ya Strict — jawab dene ka tareeka"),
                inline("call_boss", "👔", "Mujhe \"Boss\" bulao", "OFF = naam se bulayega"))))),
        Page(WAKE, "🎙️", "Jagana", "Friday ko bina touch kiye kaise bulao", null, listOf(
            Section("", listOf(
                inline("wake_word", "🎙️", "\"Friday\" bolke jagao", "Phone lock ho tab bhi sunta rahe (battery thodi lagegi)"),
                inline("wake_status", "📶", "Sunne ki status", "Kya theek hai, kya fix karna hai"),
                dest("gestures", "👏", "Taali / phone hilana", "Do baar taali ya hila ke koi kaam (kitna tez hilana, kaunsa kaam)"),
                dest("wake_test", "🧪", "Jagne ka test", "Kyun jaga / kyun nahi — check karo, aur sunne ke extra options"),
                inline("offline_wake", "📴", "Bina internet sunna", "Phone khud sune, data kam lage"),
                inline("listen_open", "👂", "App khulte hi sunna", "Kholte hi mic chalu"),
                inline("no_beep", "🔕", "Beep band", "Sunne se pehle awaaz nahi"))))),
        Page(OVERLAY, "🌀", "Orb aur overlay", "Chat ka orb aur dusre apps ke upar Friday", null, listOf(
            Section("", listOf(
                dest("hud", "🌀", "Orb ka style + size", "Reactor, rings… tap karke dekho"),
                inline("bubble", "🫧", "Floating bubble", "Purana Friday button (ON = kinare wala dot band, ek hi dikhega)"),
                inline("assist_caption", "💬", "Bolte waqt neeche text", "Jo bol raha hai wo neeche likha dikhe"),
                inline("keep_screen", "💡", "Screen on rakho", "Baat karte waqt screen band na ho"))))),
        Page(ADVANCED, "🧰", "Shortcuts aur extra", "Kam use hone wali cheezein", null, listOf(
            Section("", listOf(
                inline("default_assistant", "🏠", "Default assistant banao", "Home button daba ke Friday"),
                inline("shortcut", "📌", "Home screen shortcut", "\"Talk to Friday\" icon"),
                inline("tile", "🔲", "Quick settings tile", "Notification panel mein Friday"),
                inline("phone_voice", "📱", "Phone engine ki awaaz", "Bina internet wali awaaz ka engine", tech = "TTS engine + voice"),
                inline("ai_model", "🧠", "Chat ka model", "Friday ki baat-cheet wala AI model", tech = "Gemini model id"))))),
    ) }

    fun page(id: String): Page? = PAGES.firstOrNull { it.id == id }
    val ALL_ROWS: List<Row> get() = PAGES.flatMap { it.rows }

    /** Old Dest ids each row answers for: own target + explicit covers + (feature row) its members. */
    fun coversOf(r: Row): Set<String> {
        val s = LinkedHashSet<String>()
        if (r.kind != Kind.INLINE) s.add(r.target)
        s.addAll(r.covers)
        // persona features fold their old sub-screens; the Settings-section features are split into finer rows here instead
        if (r.kind == Kind.DEST) FeatureHub.byId(r.target)?.takeIf { it.section != FeatureHub.Section.SETTINGS }?.let { s.addAll(it.members) }
        return s
    }

    /** Where an old id / feature id now lives (page id + row). Null = not a settings-tree thing. */
    fun locate(id0: String): Pair<Page, Row>? {
        val id = FeatureHub.REDIRECT[id0] ?: id0
        for (p in PAGES) for (r in p.rows) if (r.id == id || id in coversOf(r)) return p to r
        return null
    }

    /** The settings page an old id opens directly (voice / character / wake / overlay / settings_full); null = its own screen. */
    fun pageFor(id: String): String? = when (id) {
        "settings_full", "settings" -> TOP
        "voices", "voice_settings" -> VOICE
        "character" -> CHARACTER
        "gestures_settings", "wake_settings" -> WAKE
        "more_settings" -> MORE
        "jarvis_settings" -> JARVIS; "friday_settings" -> FRIDAY; "edith_settings" -> EDITH
        else -> null
    }

    /** Search across every row (title, helper, tech, keys, and the features' own titles). Every word must match. */
    fun search(q: String): List<Pair<Page, Row>> {
        val words = HomeText.norm(q).split(" ").filter { it.length >= 2 }
        if (words.isEmpty()) return emptyList()
        val out = ArrayList<Pair<Page, Row>>()
        for (p in PAGES) if (p.id != TOP) for (r in p.rows) {
            val hay = HomeText.norm(listOf(r.title, r.help, r.tech, p.title, r.keys.joinToString(" "), FeatureHub.byId(r.target)?.extraKeys.orEmpty().joinToString(" "), coversOf(r).mapNotNull { HomeRegistry.byId(it) }
                .joinToString(" ") { it.title + " " + it.keys.joinToString(" ") }).joinToString(" "))
            if (words.all { hay.contains(it) }) out.add(p to r)
        }
        return out
    }

    /** No-jargon check for row titles (technical words belong in the grey [Row.tech] line). */
    val JARGON = Regex("(?i)\\b(rvm|lufs|gemini|flash-lite|tts|hud|edl|fps|codec|model|token)\\b")
}
