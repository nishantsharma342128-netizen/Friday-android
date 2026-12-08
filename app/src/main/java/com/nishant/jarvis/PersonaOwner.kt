package com.nishant.jarvis

/**
 * v1.54 "jiska jo kaam hai wo hi kare" (his ask, Nov 1 1:08 PM): ONE central owner map — every tool id / router intent /
 * home screen / command has exactly one owner persona. The router, Hands-free tools, the overlay (same handleText),
 * the voice (Persona.voice() of the owner) and the HUD colour (Persona.set → listeners) all read it through [PersonaGate].
 *   JARVIS = phone control (apps, calls, WhatsApp/SMS, toggles, alarms, reminders, notes, maps, memory, general chat, Remote)
 *   FRIDAY = YouTube / Instagram / video (edit, export, reels, thumbnails, captions, posts, content ideas, channel stats, images/3D)
 *   EDITH  = coding (code, projects, app builder, Repo AI, build, site publish, tab_build, gadget designer, app Idea Lab)
 * Kaam ka batwara (RoleBook) can still re-allot whole categories; this map says which category each tool is.
 * Pure + unit-tested (V154Test).
 */
object PersonaOwner {
    private const val J = Persona.JARVIS
    private const val F = Persona.FRIDAY
    private const val E = Persona.EDITH
    val ALL_PERSONAS = listOf(J, F, E)

    /** FRIDAY: YouTube / Instagram / video / visual content. */
    val FRIDAY_TOOLS: Set<String> = setOf(
        "auto_edit", "edit_anything", "studio", "studio_open", "studio_enhance", "my_videos", "video_pack", "insta_pack", "comment_reply",
        "content_calendar", "post_schedule", "post_queue", "post_cancel", "autopilot", "channel_report", "link_caption", "link_script", "link_reference",
        "friday_today_reel", "friday_creator_reel", "friday_plan_reminders", "link_reel_text", "link_to_reel", "thumb_make", "thumb_text",
        "thumb_options", "thumb_chatgpt", "thumb_ai_edit", "inshot_open", "kaggle_status",
        // v1.54 moved to FRIDAY (were JARVIS): his channel's latest video / stats, the daily-video reminder, AI images / 3D (+ their gallery)
        "yt_latest", "video_reminder", "image_gen", "image", "model3d", "scene3d", "gallery",
        "watch_later")   // v1.68 movies list (a Creator tile)

    /** EDITH: code, projects, builders, publishing. */
    val EDITH_TOOLS: Set<String> = setOf(
        "edith_code", "code_studio", "site_publish", "design", "design_picker", "design_buy", "design_pdf", "design_pdf_share",
        "app_build", "app_mix", "app_edit", "app_fix", "app_list", "app_send", "app_undo", "app_explain", "app_templates", "ui_polish",
        "code_snippet", "edith_ai_apps", "tab_build", "code_run", "link_to_app", "repo_ai",
        "idea_plan", "idea_best", "idea_test_page", "idea_validate", "idea_pdf_share", "edith_guard")

    /** Talk / settings: answered by whoever he is talking to (no handoff). Owner shown as JARVIS. */
    val CHAT_TOOLS: Set<String> = setOf(
        "chat", "persona_switch", "listen_stop", "clear_chat", "help", "voice_settings", "settings", "ai_brain", "look", "hud", "character",
        "set_language", "self_check", "wake_test", "default_assistant", "short_answers", "last_result", "gestures", "mcu_hub", "profile",
        "permissions", "headset_wake")

    /** Knowledge from a document / photo / page (JARVIS by default; every persona may answer when roles are not strict). */
    val GENERAL_TOOLS: Set<String> = setOf(
        "image_ask", "vision_ask", "pdf_chat", "pdf_ask", "pdf_flashcards", "pdf_quiz", "link_summary", "link_points", "page_summary", "device_info")

    /** Daily life: info, time, alarms, reminders, notes, memory, maps, trips, translation. */
    val DAILY_TOOLS: Set<String> = setOf(
        "cricket_score", "news", "weather", "rates", "time_now", "date_today", "battery", "calculate", "trip", "trips_list", "radar",
        "web_search", "translate", "translator_mode", "screen_translate", "ocr_translate", "alarm", "timer", "calendar_today", "calendar_add",
        "memory_remember", "memory_recall", "memory_forget", "memory_when", "remind_at", "reminders_list", "reminder_cancel", "health_reminder",
        "note_save", "notes_list", "briefing_now", "briefing_schedule", "cricket_alert", "trip_reminders", "trip_pdf", "earth_open",
        "earth_search", "earth_route", "earth_layer", "shop_compare", "price_watch", "price_watch_list", "price_watch_stop", "bill_total",
        "music_sleep_timer")

    /** v1.16 "dimaag": with strict roles OFF, these stay with whoever he asked (memory, maths, device, photo questions, trip, rates). */
    val DIMAAG: Set<String> = setOf("memory_remember", "memory_recall", "memory_forget", "memory_when", "calculate", "device_info",
        "image_ask", "vision_ask", "trip", "rates")

    /** ToolBook (v1.28) ids → the registry id they mean. */
    fun norm(tool: String): String = when (tool) { "phone_command" -> "open_app"; "music" -> "music_play"; "image" -> "image_gen"; else -> tool }

    /** Which kind of work a tool is. Unknown ids are phone control (JARVIS). */
    fun catOf(tool0: String): RoleBook.Cat {
        val tool = norm(tool0)
        return when {
            tool in FRIDAY_TOOLS || tool0 in FRIDAY_TOOLS -> RoleBook.Cat.CONTENT
            tool in EDITH_TOOLS -> RoleBook.Cat.CODING
            tool in CHAT_TOOLS -> RoleBook.Cat.CHAT
            tool in GENERAL_TOOLS -> RoleBook.Cat.GENERAL
            tool in DAILY_TOOLS -> RoleBook.Cat.DAILY
            else -> RoleBook.Cat.PHONE
        }
    }

    /** THE owner of a tool (exactly one). CHAT tools show JARVIS as owner but never cause a handoff. */
    fun ownerOf(tool: String, allot: Map<RoleBook.Cat, String> = RoleBook.DEFAULTS): String =
        RoleBook.owner(catOf(tool), allot) ?: J

    /** Who should do [tool] when he asked [addressed]; null = [addressed] does it (talk, settings, or v1.16 shared brain). */
    fun target(tool: String, addressed: String, strict: Boolean, allot: Map<RoleBook.Cat, String> = RoleBook.DEFAULTS): String? {
        val cat = catOf(tool)
        if (cat == RoleBook.Cat.CHAT) return null
        if (!strict && (cat == RoleBook.Cat.GENERAL || norm(tool) in DIMAAG)) return null
        val owner = RoleBook.owner(cat, if (strict) allot else RoleBook.DEFAULTS) ?: return null
        return owner
    }

    /** The tool a parsed command is (Ai / Type / Empty → null: the router's own keyword logic decides those). */
    fun toolOf(cmd: Cmd): String? = when (cmd) {
        is Cmd.Ai, is Cmd.Type, is Cmd.Empty, is Cmd.Persona -> null
        else -> try { HfTools.toolForCmd(cmd) } catch (_: Throwable) { null }
    }
    /** Owner of a parsed command (null = no fixed owner: chat / talk / settings). */
    fun ofCmd(cmd: Cmd, allot: Map<RoleBook.Cat, String> = RoleBook.DEFAULTS): String? {
        val t = toolOf(cmd) ?: return null
        return if (catOf(t) == RoleBook.Cat.CHAT) null else ownerOf(t, allot)
    }

    // ------------------------------------------------------------------ the gate decision
    /** [owner] does [text] (name stripped); [addressed] = who he spoke to; [line] = the one handoff line ("" = switch silently). */
    data class Hand(val owner: String, val addressed: String, val current: String, val text: String, val tool: String, val line: String, val named: Boolean) {
        val wrongName: Boolean get() = addressed != owner
    }

    /**
     * Pure gate: who must do [text] now. Null = nothing to change (the right persona is already active and was the one addressed,
     * or it is talk / a general question / a chain — those keep their own logic).
     * [route] = the registry router (HfRouter.route(..).tool).
     */
    fun resolve(text: String, current: String, strict: Boolean, allot: Map<RoleBook.Cat, String>, boss: String = "Boss", mapName: (String) -> String = { it }, route: (String) -> String?): Hand? {
        val named = try { PersonaRouter.explicit(text)?.let { mapName(it.first) to it.second } } catch (_: Throwable) { null }
        val addressed = named?.first ?: current
        val body = named?.second ?: text
        if (body.isBlank()) return null
        val tool = try { route(body) } catch (_: Throwable) { null } ?: return null
        // v1.62 (voice audit §3): "roz 6 baje video banane ka reminder" is FRIDAY's (her daily-video reminder) — the reminder itself still fires
        val ownerTool = if (tool == "remind_at" && Regex("(?i)\\b(?:video|reel|short|shorts)\\b.*\\b(?:banane|banana|bana|post|upload|daalne|edit)\\b|\\b(?:banane|post|upload)\\b.*\\b(?:video|reel)\\b").containsMatchIn(body)) "video_reminder" else tool
        val owner = target(ownerTool, addressed, strict, allot) ?: return null
        if (owner == current && owner == addressed) return null
        val line = if (owner != addressed) handoffLine(owner, tool, boss) else ""
        return Hand(owner, addressed, current, body, norm(tool), line, named != null)
    }

    // ------------------------------------------------------------------ words
    fun display(p: String) = "Karen"   // v2.1: one assistant; internal owner labels still exist, the name the person hears is ISHA
    private val SEND = setOf("wa_message", "share_text", "file_share", "mail_compose", "remote_schedule", "drive_save", "drive_save_result", "app_send", "idea_pdf_share", "design_pdf_share", "trip_pdf")
    private val CALL = setOf("call", "wa_call")
    private val OPEN = Regex("^(?:open_|.*_open$|.*_list$|settings_panel|dashboard|files|gallery|my_videos|studio|post_queue|browser|code_studio)")
    private val MAKE = Regex("^(?:image_gen|model3d|scene3d|thumb_|app_build|app_mix|edith_code|code_snippet|design|idea_|friday_.*reel|link_to_|tab_build|site_publish|video_pack|insta_pack)")
    private val EDIT = Regex("^(?:auto_edit|edit_anything|studio_enhance|app_edit|app_fix|ui_polish)")

    /** "Ye JARVIS ka kaam hai — JARVIS bhej raha hai" (FRIDAY/EDITH: "… kar rahi hai"). */
    fun handoffLine(owner: String, tool: String, boss: String = "Boss"): String {
        val t = norm(tool); val f = owner != J; val n = display(owner)
        val rh = if (f) "rahi" else "raha"
        val verb = when {
            t in SEND -> "bhej $rh hai"
            t == "call" -> "contact dhoond $rh hai"   // v2.3.1: a name is only looked up here; the call happens (or not) after
            t == "wa_call" -> "WhatsApp call laga $rh hai"
            t in CALL -> "call laga $rh hai"
            EDIT.containsMatchIn(t) -> "edit kar $rh hai"
            MAKE.containsMatchIn(t) -> "bana $rh hai"
            OPEN.containsMatchIn(t) -> "khol $rh hai"
            else -> "kar $rh hai"
        }
        return "Ye $n ka kaam hai — $n $verb."
    }

    // ------------------------------------------------------------------ the table (whats new / persona card / self-check)
    data class Row(val tool: String, val owner: String, val cat: RoleBook.Cat)
    fun table(ids: Collection<String>): List<Row> = ids.distinct().map { Row(it, ownerOf(it), catOf(it)) }
}
