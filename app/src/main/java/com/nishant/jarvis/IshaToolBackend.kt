package com.nishant.jarvis

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.view.KeyEvent
import org.json.JSONArray
import org.json.JSONObject

/**
 * v2.4 (P1): the phone side of [IshaToolRegistry]. One handler per JARVIS tool name, each one a call into ISHA's own
 * features (Actions / PowerPack / JarvisAccessibilityService) — old commands keep their code path, nothing is copied from
 * the other app. Also: the Gemini function declarations for the 21 tools, and the one-word confirm ("haan" / "nahi") that
 * finishes a send or call the registry asked about.
 */
object IshaToolBackend {

    /** A confirm the registry asked for and is waiting on. Two minutes, then it is gone. */
    private data class Pending(val tool: String, val args: Map<String, Any?>, val at: Long)
    @Volatile private var pending: Pending? = null
    private const val PENDING_TTL_MS = 120_000L
    private val YES = Regex("^(?:haan|haa|ha|hn|yes|yeah|yep|ok|okay|bhej do|bhej de|kar do|kar de|karo|theek hai|sure|confirm|call karo|bhejo)\\b", RegexOption.IGNORE_CASE)
    private val NO = Regex("^(?:nahi|nahin|no|cancel|mat|rehne do|ruk ja|band karo)\\b", RegexOption.IGNORE_CASE)

    /** Gemini / Assistant entry: a registry tool the model chose (ToolRouter.Call from fromGemini). */
    fun run(ctx: Context, call: ToolRouter.Call) {
        val raw: Map<String, Any?> = call.args
        execute(ctx, call.tool, raw)
    }

    fun execute(ctx: Context, tool: String, raw: Map<String, Any?>) {
        val r = IshaToolRegistry.Dispatcher(handlers(ctx)).invoke(tool, raw)
        when (r.status) {
            IshaToolRegistry.Status.NEEDS_CONFIRM -> {
                pending = Pending(tool, raw, System.currentTimeMillis())
                Assistant.say(r.say)
            }
            else -> if (r.say.isNotBlank()) Assistant.say(r.say)
        }
        try { Assistant.addLog("SYS", "🧰 ${tool}: ${r.status.name.lowercase()}" + (r.via?.let { " (via $it)" } ?: "")) } catch (_: Throwable) {}
    }

    /**
     * Called first in the typed/voice text path. True when the text answered a pending confirm (yes runs it with
     * confirmed=true; no drops it). False for everything else, so ordinary "haan" with nothing pending goes on as before.
     */
    fun tryConfirm(text: String, ctx: Context = Assistant.app): Boolean {
        val p = pending ?: return false
        if (System.currentTimeMillis() - p.at > PENDING_TTL_MS) { pending = null; return false }
        val t = text.trim()
        return when {
            YES.containsMatchIn(t) -> {
                pending = null
                execute(ctx, p.tool, p.args + ("confirmed" to true))
                true
            }
            NO.containsMatchIn(t) -> { pending = null; Assistant.say("Theek hai, nahi bheja."); true }
            else -> false
        }
    }

    /** The 21 declarations for Gemini functionDeclarations, JARVIS names and parameters. */
    fun appendDeclarations(into: JSONArray) {
        for (s in IshaToolRegistry.SPECS) {
            val props = JSONObject()
            val required = JSONArray()
            for (p in s.params) {
                val prop = JSONObject().put("type", p.type).put("description", p.desc)
                if (p.type == "ARRAY") prop.put("items", JSONObject().put("type", "STRING"))
                props.put(p.name, prop)
                if (p.required) required.put(p.name)
            }
            val params = JSONObject().put("type", "OBJECT").put("properties", props)
            if (required.length() > 0) params.put("required", required)
            into.put(JSONObject().put("name", s.name).put("description", s.description).put("parameters", params))
        }
    }

    private fun act(cmd: Cmd, raw: String = ""): IshaToolRegistry.Attempt = try {
        Actions.execute(cmd, raw); IshaToolRegistry.Attempt(dispatched = true)
    } catch (_: Throwable) { IshaToolRegistry.Attempt(dispatched = false) }

    private fun level(s: String?): Level? = when (s?.lowercase()) {
        "increase", "up" -> Level.UP; "decrease", "down" -> Level.DOWN; "set" -> Level.SET; else -> null
    }

    private fun mediaCode(a: String?): Int? = when (a?.lowercase()) {
        "play" -> KeyEvent.KEYCODE_MEDIA_PLAY; "pause" -> KeyEvent.KEYCODE_MEDIA_PAUSE
        "next" -> KeyEvent.KEYCODE_MEDIA_NEXT; "previous", "prev" -> KeyEvent.KEYCODE_MEDIA_PREVIOUS
        "stop" -> KeyEvent.KEYCODE_MEDIA_STOP; else -> null
    }

    private fun a11y() = JarvisAccessibilityService.instance

    /** Types the handler lambdas so the parameter is an Args (not an inferred Any). */
    private fun h(f: IshaHandler): IshaHandler = f

    /** The handler table. Tools missing here answer NOT_BUILT (see the parity table in ISHA_v2.4.1_TEST_REPORT.md). */
    fun handlers(ctx: Context): Map<String, IshaHandler> = mapOf(
        "open_app" to h { a -> act(Cmd.OpenApp(a.str("app_name").orEmpty())) },   // app_number: not used yet (single instance only)
        "open_website" to h { a ->
            val urls = a.list("urls").ifEmpty { listOfNotNull(a.str("query")) }
            var ok = 0
            for (u0 in urls) {
                val u = if (u0.startsWith("http")) u0 else "https://$u0"
                val uri = Uri.parse(u)
                if (Actions.launch(Intent(Intent.ACTION_VIEW, uri).setPackage("com.android.chrome")) || Actions.launch(Intent(Intent.ACTION_VIEW, uri))) ok++
            }
            IshaToolRegistry.Attempt(dispatched = ok > 0, verified = if (ok > 0) true else null, say = if (ok == 0) "Website nahi khuli." else "")
        },
        "search_in_chrome" to h { a -> act(Cmd.WebSearch(a.str("query").orEmpty())) },
        "search_and_play_youtube" to h { a -> act(Cmd.YouTube(a.str("query").orEmpty())) },
        "search_youtube" to h { a ->
            try { Actions.youtubeSearchOnly(a.str("query").orEmpty()); IshaToolRegistry.Attempt(dispatched = true) }
            catch (_: Throwable) { IshaToolRegistry.Attempt(dispatched = false) }
        },
        "media_playback_control" to h { a ->
            val code = mediaCode(a.str("action"))
            if (code == null) IshaToolRegistry.Attempt(false, "Play, pause, next, previous ya stop bolo.")
            else try { PowerPack.mediaKey(ctx, code); IshaToolRegistry.Attempt(dispatched = true) } catch (_: Throwable) { IshaToolRegistry.Attempt(false) }
        },
        "send_whatsapp_message" to h { a -> act(Cmd.WaMessage(a.str("recipient_name").orEmpty(), a.str("message"))) },
        "whatsapp_call" to h { a -> act(Cmd.WaCall(a.str("recipient_name").orEmpty(), video = a.str("call_type")?.lowercase() == "video")) },
        "call_contact" to h { a -> act(Cmd.Call(a.str("contact_name").orEmpty())) },
        "set_volume" to h { a -> val op = level(a.str("action")); if (op == null) IshaToolRegistry.Attempt(false, "Volume badhana, ghatana ya set karna?") else act(Cmd.Volume(op, a.int("percentage"))) },
        "set_brightness" to h { a -> val op = level(a.str("action")); if (op == null) IshaToolRegistry.Attempt(false, "Brightness badhana, ghatana ya set karna?") else act(Cmd.Brightness(op, a.int("percentage"))) },
        "builtin_chrome_search" to h { a -> act(Cmd.Ai(a.str("query").orEmpty())) },   // answered by ISHA's grounded search chat, no browser UI
        "go_to_background" to h { _ -> act(Cmd.Global(GlobalAction.HOME)) },
        "set_flashlight" to h { a -> val on = a.bool("enabled"); if (on == null) IshaToolRegistry.Attempt(false, "Torch on karun ya off?") else act(Cmd.Torch(on)) },
        "click_ui_element" to h { a -> act(Cmd.Tap(a.str("target_name").orEmpty(), long = false)) },   // is_toggle / element_id: not used yet
        "type_text" to h { a ->
            val s = a11y()
            if (s == null) IshaToolRegistry.Attempt(false, "Type karne ke liye Screen Control on karna padega.")
            else IshaToolRegistry.Attempt(dispatched = s.typeText(a.str("text").orEmpty(), replace = false))   // submit: not used yet
        },
        "scroll_screen" to h { a ->
            val s = a11y()
            val dir = a.str("direction")?.lowercase()
            when {
                s == null -> IshaToolRegistry.Attempt(false, "Scroll ke liye Screen Control on karna padega.")
                dir == "down" || dir == "up" -> IshaToolRegistry.Attempt(dispatched = s.scroll(dir == "down"))   // distance: not used yet
                else -> IshaToolRegistry.Attempt(false, "Abhi sirf upar ya neeche scroll hota hai.")
            }
        },
        "press_key" to h { a ->
            when (a.str("key")?.lowercase()) {
                "back" -> act(Cmd.Global(GlobalAction.BACK))
                "home" -> act(Cmd.Global(GlobalAction.HOME))
                "recents" -> act(Cmd.Global(GlobalAction.RECENTS))
                else -> IshaToolRegistry.Attempt(false, "Back, home ya recents bolo.")
            }
        },
        "task_completed" to h { _ -> IshaToolRegistry.Attempt(dispatched = true) },   // no device action; the summary is not spoken
        "inspect_screen" to h { _ ->
            val s = a11y()
            if (s == null) IshaToolRegistry.Attempt(false, "Screen padhne ke liye Screen Control on karna padega.")
            else {
                val t = try { s.screenText() } catch (_: Throwable) { "" }
                IshaToolRegistry.Attempt(dispatched = true, say = if (t.isBlank()) "Screen pe padhne layak text nahi mila." else "Screen pe ye dikh raha hai: " + t.take(400))
            }
        },
        // youtube_accessibility_action: not built on this version (skip_ad / like / subscribe / channel / fullscreen).
    )
}
