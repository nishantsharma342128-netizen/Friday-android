package com.nishant.jarvis

/**
 * v2.4 (P1): ISHA's tool registry — the 21 tools of JARVIS v1.8.7 with the same names and parameters, in clean Kotlin.
 *
 * Pure (no Android imports) so it is unit-tested on the JVM. The phone side lives in [IshaToolBackend]: it supplies one
 * [Handler] per tool name, and this file decides everything around the act:
 *  - required parameters are checked before anything runs;
 *  - a tool marked [Spec.confirm] (WhatsApp send, WhatsApp call) does NOT run until the call says confirmed=true; the caller
 *    gets the question to put to him instead ("Rahul ko ... bhejun? Haan bolo.");
 *  - plan -> act -> verify: a handler reports whether it dispatched the action and, when it can see the result, whether the
 *    result is there. A dispatch that did not happen, or a verified=false, is retried up to [Spec.attempts] times with a
 *    short back-off; after that the tool's [Spec.fallback] (another registry tool) is tried once;
 *  - a tool with no handler on this build answers NOT_BUILT (said plainly, never pretended).
 */
object IshaToolRegistry {

    /** A declared parameter. [type] is the Gemini schema type: STRING, INTEGER, BOOLEAN or ARRAY (of strings). */
    data class Param(val name: String, val type: String, val desc: String, val required: Boolean = false)

    data class Spec(
        val name: String,
        val description: String,
        val params: List<Param> = emptyList(),
        /** True: runs only with confirmed=true. Used by send_whatsapp_message and whatsapp_call. */
        val confirm: Boolean = false,
        /** Plan -> act -> verify tries before the fallback. */
        val attempts: Int = 2,
        /** Another registry tool tried once when every attempt failed (e.g. YouTube play -> YouTube search page). */
        val fallback: String? = null,
    )

    enum class Status { DONE, NEEDS_CONFIRM, MISSING_ARG, UNKNOWN_TOOL, FAILED, NOT_BUILT }

    /** Result of one attempt by a handler. [say] blank = the handler already spoke (the old ISHA action does its own talking). */
    data class Attempt(val dispatched: Boolean, val say: String = "", val verified: Boolean? = null)

    data class Result(val tool: String, val status: Status, val say: String, val attempts: Int = 0, val via: String? = null)

    /** Arguments as the model sent them: values are Strings (ToolRouter.Call) or native types (tests, direct calls). */
    class Args(private val raw: Map<String, Any?>) {
        fun has(k: String) = raw[k] != null && raw[k].toString().isNotBlank()
        fun str(k: String): String? = raw[k]?.toString()?.trim()?.takeIf { it.isNotEmpty() && it != "null" }
        fun int(k: String): Int? = when (val v = raw[k]) {
            is Number -> v.toInt()
            is String -> v.trim().toIntOrNull() ?: v.trim().toDoubleOrNull()?.toInt()
            else -> null
        }
        fun bool(k: String): Boolean? = when (val v = raw[k]) {
            is Boolean -> v
            is String -> when (v.trim().lowercase()) { "true", "yes", "haan", "1" -> true; "false", "no", "nahi", "0" -> false; else -> null }
            else -> null
        }
        fun list(k: String): List<String> = when (val v = raw[k]) {
            null -> emptyList()
            is Collection<*> -> v.mapNotNull { it?.toString()?.trim()?.takeIf { s -> s.isNotEmpty() } }
            else -> parseStringList(v.toString())
        }
    }

    /** Pulls the quoted strings out of a JSON-ish array ["a", "b"]; a bare string is one item. Hand-rolled: no org.json here. */
    fun parseStringList(s: String): List<String> {
        val t = s.trim()
        if (!t.startsWith("[")) return if (t.isBlank() || t == "null") emptyList() else listOf(t.trim('"'))
        return Regex("\"((?:[^\"\\\\]|\\\\.)*)\"").findAll(t).map { it.groupValues[1] }.filter { it.isNotBlank() }.toList()
    }


    private val SEND_FIELDS = listOf(Param("recipient_name", "STRING", "Name of the contact as spoken by the user (e.g. \"Rahul\", \"Priya\", \"Dad\").", true))

    val SPECS: List<Spec> = listOf(
        Spec("open_app", "Opens an app installed on the user's phone, e.g. YouTube, WhatsApp, Camera, Settings. If multiple instances exist, app_number specifies 1 or 2.",
            listOf(Param("app_name", "STRING", "The name of the app to open (e.g. \"YouTube\", \"WhatsApp\", \"Instagram\").", true),
                Param("app_number", "INTEGER", "Optional 1-based index (1 or 2) when opening a dual/cloned app instance."))),
        Spec("open_website", "Opens one or more websites/URLs in Google Chrome tabs, each in its own tab. Use whenever the user asks to open a website or visit a URL.",
            listOf(Param("urls", "ARRAY", "Array of website URLs or domain names to open, each in its own tab (e.g. [\"github.com\", \"names21st.dev\"]).", true),
                Param("query", "STRING", "Optional string containing the website URL(s) or query."))),
        Spec("search_in_chrome", "Opens Chrome and searches for a topic/question, or opens a website URL in a tab (e.g. \"search xyz in Chrome\", \"google xyz\").",
            listOf(Param("query", "STRING", "Query or topic to search in Chrome, or website URL.", true)), fallback = "builtin_chrome_search"),
        Spec("search_and_play_youtube", "Searches YouTube and IMMEDIATELY OPENS AND PLAYS the requested video or song. Use when the user says PLAY. Never for casual conversation.",
            listOf(Param("query", "STRING", "What video/song to search for and immediately play, e.g. \"Tum Hi Ho Arijit Singh\".", true)), fallback = "search_youtube"),
        Spec("search_youtube", "Opens YouTube and searches for a topic, showing the SEARCH RESULTS only, without auto-playing. Use ONLY when the user asks to SEARCH on YouTube without asking to play.",
            listOf(Param("query", "STRING", "The query/topic to search on YouTube, e.g. \"Python tutorial\".", true))),
        Spec("youtube_accessibility_action", "Performs an in-app YouTube action with accessibility: skip an ad ('skip_ad'), like ('like'), subscribe ('subscribe'), open the channel ('open_channel'), toggle fullscreen ('fullscreen').",
            listOf(Param("action", "STRING", "One of: skip_ad, like, subscribe, open_channel, fullscreen.", true))),
        Spec("media_playback_control", "Controls whatever video/audio is currently playing: play, pause, next, previous, stop.",
            listOf(Param("action", "STRING", "One of: play, pause, next, previous, stop.", true))),
        Spec("send_whatsapp_message", "Sends a WhatsApp message hands-free to a contact by name (e.g. \"message Rahul that I will be late\"). Asks the user to confirm first: call again with confirmed=true only after he said yes.",
            SEND_FIELDS + listOf(Param("message", "STRING", "The text message content to send to the recipient.", true),
                Param("app_number", "INTEGER", "Optional 1-based index (1 or 2) if dual WhatsApp is installed."),
                Param("confirmed", "BOOLEAN", "True only if the user already confirmed sending.")), confirm = true),
        Spec("whatsapp_call", "Starts a WhatsApp voice or video call to a contact (e.g. \"WhatsApp call Mom\", \"WhatsApp video call Rahul\"). Confirm first, as for messages.",
            SEND_FIELDS + listOf(Param("call_type", "STRING", "\"voice\" for a voice call or \"video\" for a video call."),
                Param("app_number", "INTEGER", "Optional 1-based index (1 or 2) if dual WhatsApp is installed."),
                Param("confirmed", "BOOLEAN", "True only if the user already confirmed calling.")), confirm = true),
        Spec("call_contact", "Places a phone call to a saved contact by spoken name, e.g. \"call mom\", \"phone Dad\".",
            listOf(Param("contact_name", "STRING", "The contact's name as the user said it, e.g. \"mom\", \"Rahul\".", true))),
        Spec("set_volume", "Adjusts media volume. Relative ('increase', 'decrease') or exact ('set' with percentage).",
            listOf(Param("action", "STRING", "Action to perform: 'increase', 'decrease', or 'set'.", true),
                Param("percentage", "INTEGER", "Target percentage level from 0 to 100 if specified."))),
        Spec("set_brightness", "Adjusts screen brightness. Relative ('increase', 'decrease') or exact ('set' with percentage).",
            listOf(Param("action", "STRING", "Action to perform: 'increase', 'decrease', or 'set'.", true),
                Param("percentage", "INTEGER", "Target percentage level from 0 to 100 if specified."))),
        Spec("builtin_chrome_search", "Background web research with no browser UI: use for a question, a topic, news, weather or live information the assistant does not know off-hand.",
            listOf(Param("query", "STRING", "Search query or topic to look up on the web.", true))),
        Spec("go_to_background", "Sends Friday to the background and minimizes the app to the home screen. Use for 'go to background', 'minimize', 'background me jao', 'go to home screen'.", emptyList()),
        Spec("set_flashlight", "Turns the phone's torch on or off.",
            listOf(Param("enabled", "BOOLEAN", "True to turn the torch on, false to turn it off.", true))),
        Spec("click_ui_element", "Clicks or toggles a specific button, chat, contact, switch, link, icon, tab or menu item visible on screen. Look at the screen first; do not search if the item is already visible.",
            listOf(Param("target_name", "STRING", "Label, text, icon name or description of the UI element to click.", true),
                Param("element_id", "INTEGER", "Optional 1-based element ID from the screen summary."),
                Param("is_toggle", "BOOLEAN", "True to flip a toggle switch or checkbox."),
                Param("description", "STRING", "Extra visual context, e.g. 'switch on the right side of Developer options'."))),
        Spec("type_text", "Types text into a search bar, message box or form field on screen. Use only when the field is confirmed to be on screen.",
            listOf(Param("text", "STRING", "The exact text to type.", true),
                Param("target_input_name", "STRING", "Optional name or hint of the input field, e.g. 'Search', 'Message'."),
                Param("submit", "BOOLEAN", "Whether to submit the search or press enter after typing."))),
        Spec("scroll_screen", "Scrolls the active screen in a direction to reveal off-screen elements.",
            listOf(Param("direction", "STRING", "Direction: 'down', 'up', 'left' or 'right'.", true),
                Param("distance", "STRING", "Optional: 'small' (default), 'medium' (half screen), or 'large' (full page)."))),
        Spec("press_key", "Performs a system navigation gesture: 'back', 'home' or 'recents'.",
            listOf(Param("key", "STRING", "The system action: 'back', 'home' or 'recents'.", true))),
        Spec("task_completed", "Call ONLY when the user's whole requested task is finished. Marks the task done; no device action.",
            listOf(Param("summary", "STRING", "Brief summary of what was completed."))),
        Spec("inspect_screen", "Reads the current phone screen: foreground app, screen title, and the visible text, buttons and lists. Call this before a multi-step task or when he asks what is on his screen.", emptyList()),
    )

    val NAMES: Set<String> = SPECS.map { it.name }.toSet()

    fun spec(name: String): Spec? = SPECS.firstOrNull { it.name == name }
    fun has(name: String) = name in NAMES

    /** Confirmation question for a tool that needs a yes first. Hinglish, as ISHA speaks. */
    fun confirmQuestion(name: String, a: Args): String {
        val who = a.str("recipient_name") ?: "usko"
        return when (name) {
            "send_whatsapp_message" -> "$who ko WhatsApp pe \"${a.str("message").orEmpty().take(80)}\" bhejun? Haan bolo."
            "whatsapp_call" -> "$who ko WhatsApp ${if (a.str("call_type") == "video") "video" else "voice"} call karun? Haan bolo."
            else -> "Pakka karun? Haan bolo."
        }
    }

    /**
     * Runs one registry call. [handlers] maps tool name -> handler (the phone side). [sleep] is the back-off between tries
     * (tests pass a no-op). Never throws: a handler that throws is a failed attempt.
     */
    class Dispatcher(private val handlers: Map<String, IshaHandler>, private val sleep: (Long) -> Unit = {}) {

        fun invoke(name: String, raw: Map<String, Any?>, viaFallback: String? = null): Result {
            val spec = spec(name) ?: return Result(name, Status.UNKNOWN_TOOL, "Ye kaam Friday ke paas abhi nahi hai.")
            val a = Args(raw)
            val missing = spec.params.firstOrNull { it.required && !a.has(it.name) }
            if (missing != null) return Result(name, Status.MISSING_ARG, "${missing.name.replace('_', ' ')} batao.", via = viaFallback)
            if (spec.confirm && a.bool("confirmed") != true) {
                return Result(name, Status.NEEDS_CONFIRM, confirmQuestion(name, a), via = viaFallback)
            }
            val handler = handlers[name] ?: return Result(name, Status.NOT_BUILT, "${name.replace('_', ' ')} abhi Friday mein nahi bana.", via = viaFallback)

            var last: Attempt? = null
            for (i in 1..spec.attempts.coerceAtLeast(1)) {
                val at = try { handler(a) } catch (_: Throwable) { Attempt(dispatched = false) }
                last = at
                if (at.dispatched && at.verified != false) {
                    return Result(name, Status.DONE, at.say, attempts = i, via = viaFallback)
                }
                if (i < spec.attempts) sleep(BACKOFF_MS * i)
            }
            val fb = spec.fallback
            if (fb != null && viaFallback == null && handlers.containsKey(fb)) {
                val r = invoke(fb, raw, viaFallback = name)
                if (r.status == Status.DONE) return r.copy(attempts = spec.attempts + r.attempts)
            }
            return Result(name, Status.FAILED, last?.say?.takeIf { it.isNotBlank() } ?: "${name.replace('_', ' ')} nahi ho paya.",
                attempts = spec.attempts, via = viaFallback)
        }
    }

    const val BACKOFF_MS = 600L
}

/** Acts on the phone. One per tool name; absent = NOT_BUILT on this build. */
typealias IshaHandler = (IshaToolRegistry.Args) -> IshaToolRegistry.Attempt
