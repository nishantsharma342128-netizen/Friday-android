package com.nishant.jarvis

import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import kotlin.math.ln

// ===================================================================== offline router (0 AI calls)
object HfRouter {
    data class Route(val tool: String, val args: Map<String, String> = emptyMap(), val via: String, val conf: Double = 0.9)
    data class Ctx(val persona: String = Persona.JARVIS, val hasLast: Boolean = false)

    private val LANGS = "english|angrezi|hindi|tamil|telugu|marathi|bengali|bangla|gujarati|punjabi|kannada|malayalam|urdu|odia|spanish|french|german|japanese|chinese|korean|arabic|russian|nepali|bhojpuri"
    private val SET_LANG = Regex("^(?:ab |abse |aaj se )?($LANGS) (?:mein|me|main|mai) (?:baat|bolo|bol|reply|jawab|baatein)\\b|^(?:talk|speak|reply) (?:to me )?in ($LANGS)\\b")
    private val TRANSLATE = Regex("\\btranslate\\b|\\banuvad\\b|\\banuvaad\\b|\\b(?:$LANGS) (?:mein|me|main|mai) (?:kya|kaise) (?:kehte|bolte|kahte|hoga|kahenge|bolenge|bolu|kahu)\\b|\\b(?:ka|ki|ke) (?:$LANGS) (?:kya|batao|bata)\\b|\\bin (?:$LANGS)\\b.*\\b(?:say|translate)\\b|\\bhow (?:do you|to) say\\b")
    private val REMIND = Regex("\\byaad (?:dila|dilana|dilaana|dilao|dila do|dila dena|karana|kara dena|kara do)\\b|\\bremind(?:er)?\\b|\\balert kar\\b")
    private val HEALTH = Regex("\\b(?:paani|pani|water|aankh|aankhon|eye|eyes|posture)\\b")
    private val REM_LIST = Regex("\\b(?:mere|saare|sare|kaun kaun se|kon kon se|kitne|kya kya|all|my)\\s+reminders?\\b|\\breminders?\\s+(?:dikhao|batao|list|padho|sunao|kya hai|kya hain|show)\\b|\\bkya kya yaad dilana\\b")
    private val REM_CANCEL2 = Regex("\\b(?:cancel|delete|hatao|hata do|hata de|mitao|mita do|remove|band kar do)\\b")
    private val REM_CANCEL = Regex("\\breminders?\\s+(?:cancel|hatao|hata do|hata de|delete|mitao|mita do|remove|band kar|band karo|nikal)|\\b(?:cancel|delete|hatao|hata do)\\s+(?:wala |the |my )?reminders?\\b|\\breminder\\s+(?:wala )?(?:mat|nahi) (?:dilana|chahiye)")
    private val NOTE_SAVE = Regex("^(?:ek |a )?note (?:karo|kar lo|kar le|kar do|likho|likh lo|bana|banao|save karo|daalo|add karo|kar)\\b|\\bnote (?:kar lo|kar le|karo|likh lo)\\b|^(?:likh lo|likh le|write down|take a note|note down)\\b")
    private val NOTES_LIST = Regex("\\b(?:mere|saare|sare|my|all)\\s+notes\\b|\\bnotes\\s+(?:padho|dikhao|batao|sunao|kya hai|show|read)\\b|\\bkya kya note kiya\\b")
    private val CLIP_READ = Regex("\\bclipboard\\b|\\bkya copy kiya\\b|\\bcopied (?:text|cheez)\\b|\\bjo copy kiya\\b")
    private val COPY = Regex("\\b(?:copy|kopi|कॉपी)\\s*(?:karo|kar lo|kar do|kar de|kardo|kar le|kr do|kr lo|karna)?\\b")
    private val SHARE = Regex("\\bshare\\b|\\bशेयर\\b")
    private val PRON = Regex("\\b(?:ye|yeh|ise|isse|isko|iss|is|wo|woh|usko|use|usse|result|jawab|answer|last|pichla|upar wala|title|link|ye wala)\\b")
    private val LAST = Regex("\\b(?:dobara|dubara|phir se|fir se|ek baar aur|ek baar phir|repeat)\\s+(?:bolo|bol|bata|batao|sunao|suna|kaho)\\b|\\bkya bola tha\\b|\\blast result\\b|\\bpichla jawab\\b|\\bsay (?:that|it) again\\b|\\bwo dobara\\b")
    private val YT = Regex("\\b(?:youtube|yt|you tube|यूट्यूब)\\b")
    private val SEARCHW = Regex("\\b(?:dhundo|dhoondo|dhundho|dhundh|dhoondh|dhundhna|search|khojo|find|look up|dikhao videos|videos dikhao|ki videos|ke videos|videos batao|list)\\b")
    private val PLAYW = Regex("\\b(?:chalao|chala|chala do|play|laga|lagao|bajao|baja|sunao|chalu)\\b")
    private val CODEQ = Regex("\\b(?:\\w+ (?:ka|ki|ke) code|code (?:do|de|dikhao|copy|batao|chahiye|bhejo|daalo|daal do|likh ke do)|snippet|code library|code lib)\\b")
    private val NOT_SNIP = Regex("\\b(?:(?:is|mere|meri|apne|app) (?:app|website|game|project) ka code|app ka code|error|samjhao|explain)\\b")
    private val PACKW = Regex("\\b(?:title|titles|hashtag|hashtags|description|desc|tags|hook|seo|caption|captions|video pack|script)\\b")
    private val INSTAW = Regex("\\b(?:insta|instagram|ig|carousel|insta pack)\\b")
    private val VIDW = Regex("\\b(?:video|vlog|short|shorts|youtube|reel|channel|upload)\\b")
    private val ASKW = Regex("\\b(?:do|de|dena|likho|likh do|banao|bana do|batao|bata|chahiye|suggest|generate|sujhao|bhejo|give|write|make|need)\\b")
    private val DEFAULT_ASSIST = Regex("\\bdefault (?:assistant|digital assistant)\\b|\\bdigital assistant\\b|\\bassistant (?:banao|bana do|set karo|set kar)\\b")
    private val APPWORD = Regex("\\b(?:app|apps|application|apk)\\b")

    /** Null → not a command (chat / AI decides). */
    /** v1.71: a builder tool (website / app builder) only for a clear creation ask (BuildIntent); "WhatsApp app kholo" never builds. */
    fun route(text0: String, ctx: Ctx = Ctx()): Route? = buildGate(route0(text0, ctx), text0)
    fun buildGate(r: Route?, text: String): Route? = if (r != null && r.tool in BuildIntent.BUILDER_TOOLS && BuildIntent.blocksBuilder(text)) null else r
    private fun route0(text0: String, ctx: Ctx): Route? {
        val base = HfTyped.fix(text0)          // romanised + typo-fixed + normalised
        val t = HfText.strip(base)
        if (t.isBlank()) return null
        native(t, text0)?.let { return it }
        if (SET_LANG.containsMatchIn(t)) return Route("set_language", via = "bhasha")
        HfTyped.priority(base)?.let { return it }
        val changed = base != HfText.norm(text0)
        legacy(if (changed) base else text0, ctx)?.let { r -> return filter(r, t)?.let { if (changed) it.copy(args = it.args + ("_phrase" to base), via = it.via + " (typo/hindi fixed)") else it } }
        HfTyped.route(base)?.let { return it }
        return null
    }

    /** The v1.45 intents (checked in Assistant.handleText before the old chain). */
    fun native(t: String, raw: String = t): Route? = buildGate(native0(t, raw), raw)
    private fun native0(t: String, raw: String): Route? {
        if (DEFAULT_ASSIST.containsMatchIn(t)) return Route("default_assistant", via = "v1.45")
        V146.route(t, raw)?.let { return it }
        if (REM_LIST.containsMatchIn(t) && !HEALTH.containsMatchIn(t)) return Route("reminders_list", via = "v1.45 reminders")
        if ((REM_CANCEL.containsMatchIn(t) || REM_CANCEL2.containsMatchIn(t) && Regex("\\breminders?\\b").containsMatchIn(t)) && !HEALTH.containsMatchIn(t)) return Route("reminder_cancel", mapOf("which" to t), "v1.45 reminders")
        if ((REMIND.containsMatchIn(t) || Regex("\\b(?:bolna|bata dena|batana|bol dena) ki\\b").containsMatchIn(t) && HfWhen.parse(t, System.currentTimeMillis()) != null) && !(HEALTH.containsMatchIn(t) && Regex("\\b(?:har|every)\\b").containsMatchIn(t)) && !Regex("\\bvideo reminder\\b").containsMatchIn(t))
            return Route("remind_at", mapOf("time" to t, "text" to HfWhen.what(raw)), "v1.45 reminders")
        if (LAST.containsMatchIn(t)) return Route("last_result", via = "v1.45")
        if (NOTES_LIST.containsMatchIn(t)) return Route("notes_list", via = "v1.45")
        if (NOTE_SAVE.containsMatchIn(t)) return Route("note_save", mapOf("text" to NOTE_SAVE.replace(t, " ").replace(Regex("\\s+"), " ").trim().removePrefix("ki ").removePrefix("ke ")), "v1.45")
        if (CLIP_READ.containsMatchIn(t) && !COPY.containsMatchIn(t.replace("kya copy kiya", ""))) return Route("clipboard_read", via = "v1.45")
        if (SET_LANG.containsMatchIn(t)) return null   // v1.39 Bhasha takes it
        if (TRANSLATE.containsMatchIn(t)) return Route("translate", via = "v1.45")
        if (CODEQ.containsMatchIn(t) && !NOT_SNIP.containsMatchIn(t)) return Route("code_snippet", mapOf("query" to t) + (if (Regex("\\b(?:app|project) (?:mein|me|mai) (?:daal|daalo|add|jod)").containsMatchIn(t)) mapOf("action" to "add_to_project") else emptyMap()), "v1.45 code library")
        if (Mixer.wants(t) && (APPWORD.containsMatchIn(t) || Regex("\\bmixer\\b").containsMatchIn(t))) return Route("app_mix", mapOf("blocks" to t), "v1.45 mixer")
        if (SHARE.containsMatchIn(t) && !Regex("\\bscreen share\\b|\\bshare market\\b|\\bshare price\\b|\\bshares?\\b.*\\b(?:price|bhav|rate)\\b").containsMatchIn(t)
            && (PRON.containsMatchIn(t) || t.split(" ").size <= 3) && !ToolRouter.URL.containsMatchIn(raw)) return Route("share_text", via = "v1.45")
        if (COPY.containsMatchIn(t) && !Regex("\\b(?:code|snippet)\\b").containsMatchIn(t) && (PRON.containsMatchIn(t) || t.split(" ").size <= 3)) return Route("clipboard_copy", via = "v1.45")
        if (YT.containsMatchIn(t) && SEARCHW.containsMatchIn(t) && !PLAYW.containsMatchIn(t) && !Regex("\\b(?:mera|meri|mere) (?:latest|channel|video)\\b").containsMatchIn(t))
            return Route("youtube_search", mapOf("query" to ytQuery(t)), "v1.45 youtube search")
        // "is video ka summary / points / caption / script / style" → the link tools on the link he shared last (ToolExec keeps it 30 min)
        if (Regex("\\b(?:is|iss|ise|isko|ye|yeh|this|us|wo)\\s+(?:video|reel|link|short|post|clip)\\b").containsMatchIn(t)) {
            when {
                Regex("\\b(?:style|reference|refrence|aisa edit|isi tarah edit|editing style)\\b").containsMatchIn(t) -> return Route("link_reference", via = "v1.45 link")
                Regex("\\b(?:script|hook)\\b").containsMatchIn(t) -> return Route("link_script", via = "v1.45 link")
                Regex("\\b(?:points|timestamps?|key points)\\b").containsMatchIn(t) -> return Route("link_points", via = "v1.45 link")
                Regex("\\b(?:summary|saransh|kya bataya|kya hai is)\\b").containsMatchIn(t) -> return Route("link_summary", via = "v1.45 link")
                Regex("\\b(?:caption|title|description|channel|details)\\b").containsMatchIn(t) && Regex("\\b(?:kya|batao|bata|what)\\b").containsMatchIn(t) -> return Route("link_caption", via = "v1.45 link")
            }
        }
        if (!ToolRouter.URL.containsMatchIn(raw) && PACKW.containsMatchIn(t) && ASKW.containsMatchIn(t) && !Regex("\\b(?:comment|reply|jump cut|laga do|lagao|edit)\\b").containsMatchIn(t)) {
            if (INSTAW.containsMatchIn(t)) return Route("insta_pack", mapOf("topic" to packTopic(t)), "v1.45 pack")
            if (VIDW.containsMatchIn(t) || Regex("\\b(?:title|hashtags?|description|seo)\\b").containsMatchIn(t)) return Route("video_pack", mapOf("topic" to packTopic(t)), "v1.45 pack")
        }
        if (INSTAW.containsMatchIn(t) && Regex("\\binsta pack\\b|\\bcarousel\\b").containsMatchIn(t)) return Route("insta_pack", mapOf("topic" to packTopic(t)), "v1.45 pack")
        return null
    }

    fun ytQuery(t: String): String = t.replace(YT, " ").replace(SEARCHW, " ").replace(Regex("\\b(?:pe|par|mein|me|mai|se|karo|kar|do|ke|ki|ka|videos?|wala|wali|mujhe|ek|koi|for|on)\\b"), " ").replace(Regex("\\s+"), " ").trim()
    fun packTopic(t: String): String = t.replace(PACKW, " ").replace(INSTAW, " ").replace(ASKW, " ").replace(Regex("\\b(?:aur|and|ke liye|ka|ki|ke|mere|mera|meri|video|ek|wala|wali|liye|post|reel|youtube|for|my|ko|best|acche|achhe|accha|achha|kuch)\\b"), " ").replace(Regex("\\s+"), " ").trim()

    /** The existing parsers, in Assistant.handleText's order → registry tool. */
    fun legacy(text: String, ctx: Ctx = Ctx()): Route? {
        try { CameraVisionParser.parse(text)?.let { return Route("camera_look", via = "camera vision") } } catch (_: Throwable) {}
        try { ForgeParser.parse(text, ForgeParser.Ctx(active = APPWORD.containsMatchIn(HfText.norm(text)), hasProjects = APPWORD.containsMatchIn(HfText.norm(text))))?.let { a -> return Route(forgeTool(a, text), mapOf("request" to a.idea.ifBlank { text }), "app builder") } } catch (_: Throwable) {}
        try { ConnectParser.parse(text)?.let { a -> return Route(connectTool(a), via = "connect apps") } } catch (_: Throwable) {}
        try { ScreenReadParser.parse(text)?.let { return Route("read_screen", via = "screen reading") } } catch (_: Throwable) {}
        try { ToolRouter.early(text, ToolRouter.Ctx(persona = ctx.persona))?.let { c -> return Route(HfTools.toolForBook(bookTool(c)), c.args, "tool layer") } } catch (_: Throwable) {}
        try { HomeCmds.parse(text)?.let { h -> return Route(homeTool(h), via = "home registry") } } catch (_: Throwable) {}
        try {
            val d = PersonaRouter.decide(text, ctx.persona, false) { CommandParser.parse(it) }
            val tool = HfTools.toolForCmd(d.cmd)
            if (tool != "chat") return Route(tool, via = "command parser")
        } catch (_: Throwable) {}
        return null
    }
    /** The old home registry hears "sunao" as music ("mujhe ek kahani sunao" is a story, not a song). */
    private val MUSICW = Regex("\\b(?:gaana|gaane|gana|song|songs|music|bajao|baja|playlist|album|lofi|bhajan|track|radio|singer|arijit|honey singh|kesariya|qawwali|ghazal)\\b")
    private fun filter(r: Route, t: String): Route? = when {
        r.tool == "music_play" && !MUSICW.containsMatchIn(t) && Regex("\\b(?:kahani|story|joke|jokes|chutkula|shayari|kavita|poem|baat|kissa)\\b").containsMatchIn(t) -> null
        else -> r
    }
    private fun bookTool(c: ToolRouter.Call): String = if (c.tool == "phone_command") "open_app" else c.tool
    val UI_POLISH = Regex("(?i)\\b(?:ui|design|look|dikhawat)\\b.*\\b(?:sudhaar|sudhar|acha|achha|accha|better|improve|polish|premium|sundar|modern|badhiya)|\\bui sudhaar|\\bsudhaaro\\b")
    fun forgeTool(a: ForgeParser.Ask, text: String): String = when (a.kind) {
        ForgeParser.Kind.BUILD -> if (Mixer.wants(text)) "app_mix" else if (UI_POLISH.containsMatchIn(text)) "ui_polish" else "app_build"
        ForgeParser.Kind.EDIT -> if (UI_POLISH.containsMatchIn(text)) "ui_polish" else "app_edit"
        ForgeParser.Kind.FIX -> "app_fix"; ForgeParser.Kind.LIST -> "app_list"; ForgeParser.Kind.EXPLAIN -> "app_explain"; ForgeParser.Kind.UNDO -> "app_undo"
        ForgeParser.Kind.SEND, ForgeParser.Kind.CONNECT -> "app_send"; ForgeParser.Kind.TEMPLATES -> "app_templates"; ForgeParser.Kind.TAB -> "tab_build"; ForgeParser.Kind.STACK -> "app_build"
    }
    fun connectTool(a: ConnectParser.Ask): String = when (a) {
        is ConnectParser.Ask.ReadNotifs -> "read_notifications"; is ConnectParser.Ask.DriveSave -> "drive_save"; is ConnectParser.Ask.CalDay -> "calendar_today"
        is ConnectParser.Ask.CalAdd -> "calendar_add"; is ConnectParser.Ask.YtLatest -> "yt_latest"; is ConnectParser.Ask.MailCompose -> "mail_compose"
        is ConnectParser.Ask.ShareTo -> "share_text"; is ConnectParser.Ask.Play -> "music_play"; else -> "connect_apps"
    }
    fun homeTool(h: HomeCmds.Cmd): String = when (h) {
        is HomeCmds.Cmd.Open -> HfTools.toolForDest(h.dest.id)
        is HomeCmds.Cmd.Music -> when (h.cmd) { is MusicCmd.Cmd.Play, is MusicCmd.Cmd.Favourites, is MusicCmd.Cmd.Mix, is MusicCmd.Cmd.Recommend -> "music_play"; else -> "music_control" }
        is HomeCmds.Cmd.Radar -> "radar"
        is HomeCmds.Cmd.Design -> if (h.cmd is DesignCmd.Cmd.Create || h.cmd is DesignCmd.Cmd.Modify) "design" else "design_picker"
        is HomeCmds.Cmd.Switch -> "persona_switch"; is HomeCmds.Cmd.Theme -> "look"; is HomeCmds.Cmd.Settings -> "settings"; is HomeCmds.Cmd.ClearChat -> "clear_chat"
        is HomeCmds.Cmd.Help -> "help"; is HomeCmds.Cmd.OpenLastVideo -> "my_videos"; is HomeCmds.Cmd.Change3D -> "scene3d"
    }
}

// ===================================================================== prefilter (BM25 over the registry)
object HfPrefilter {
    private data class Doc(val id: String, val tf: Map<String, Int>, val len: Int)
    private val docs: List<Doc> by lazy {
        HfTools.ALL.map { t ->
            val words = HfText.tokens(t.id.replace('_', ' ') + " " + t.title + " " + t.desc + " " + (t.keys + t.keys + t.examples).joinToString(" "))
            Doc(t.id, words.groupingBy { it }.eachCount(), words.size)
        }
    }
    private val df: Map<String, Int> by lazy { HashMap<String, Int>().also { m -> docs.forEach { d -> d.tf.keys.forEach { m[it] = (m[it] ?: 0) + 1 } } } }
    private val avg: Double by lazy { docs.map { it.len }.average() }
    private val STOP = setOf("karo", "kar", "ko", "ka", "ki", "ke", "hai", "pe", "par", "mein", "me", "se", "do", "de", "aur", "the", "to", "is", "ye", "jarvis", "please", "mujhe", "mera", "meri", "mere")
    fun score(q: String): List<Pair<String, Double>> {
        val qs = HfText.tokens(q).filter { it !in STOP }.distinct()
        val n = docs.size.toDouble()
        return docs.map { d ->
            var s = 0.0
            for (w in qs) {
                val f = d.tf[w] ?: continue
                val idf = ln(1 + (n - (df[w] ?: 0) + 0.5) / ((df[w] ?: 0) + 0.5))
                s += idf * (f * 2.2) / (f + 1.2 * (0.25 + 0.75 * d.len / avg))
            }
            d.id to s
        }.sortedByDescending { it.second }
    }
    /** Top [k] tools for this request: offline guess + BM25 + the chaining helpers when the words ask for them; always open_screen as last resort. */
    fun pick(q: String, k: Int = 12, offline: String? = null): List<HfTools.T> {
        val ids = LinkedHashSet<String>()
        offline?.let { if (it != "chat") ids.add(it) }
        val t = HfText.norm(q)
        if (Regex("\\b(?:copy|kopi)\\b").containsMatchIn(t)) ids.add("clipboard_copy")
        if (Regex("\\bshare\\b").containsMatchIn(t)) ids.add("share_text")
        if (Regex("\\b(?:youtube|yt)\\b").containsMatchIn(t)) { ids.add("youtube_search"); ids.add("youtube_play") }
        for ((id, s) in score(q)) { if (ids.size >= k - 1) break; if (s > 0 && id != "chat") ids.add(id) }
        ids.add("open_screen")
        return ids.take(k).mapNotNull { HfTools.byId(it) }
    }
}

// ===================================================================== AI tool calling on every provider
object HfBrain {
    enum class Mode { NATIVE, JSON }
    data class Call(val tool: String, val args: Map<String, String>, val raw: String = "")
    data class Decision(val calls: List<Call>, val say: String?, val prov: String, val provName: String, val model: String, val mode: Mode, val attempts: List<FreeAi.Attempt>, val tokensOut: Int = 0)

    /** Providers/models that answered "tools not supported" → JSON-intent from then on (per app run; persisted by the app). */
    val jsonOnly: MutableSet<String> = java.util.Collections.synchronizedSet(HashSet())
    fun modeFor(p: FreeAi.Prov, model: String): Mode = when {
        p.keyless -> Mode.JSON
        jsonOnly.contains(p.id + "|" + model) || jsonOnly.contains(p.id) -> Mode.JSON
        p.id == "openrouter" && model == "openrouter/free" -> Mode.JSON   // a random free model behind the alias: tools not guaranteed
        else -> Mode.NATIVE
    }

    fun system(persona: String, last: HfResults.R?): String = buildString {
        append("You are Karen, Nishant's phone assistant (he speaks Hinglish). You can run the app's features with the given tools. ")
        append("If his words ask for an action, CALL the right tool(s) with arguments in his words; for several actions in one sentence call them all IN ORDER. ")
        append("A later step can use an earlier step's output: write {{s1.title}}, {{s1.url}}, {{s1.text}} (s1 = first call, s2 = second…). ")
        append("Never invent phone numbers, payments or passwords. If no tool fits, answer him directly in short friendly Hinglish (max 2 sentences).")
        append(" Never say an action is done ('ho gaya', 'bhej diya', 'kar diya', 'done') without calling its tool — if you cannot, say so honestly with the reason.")   // v1.67.1
        if (last != null) append(" Last result (for 'ye/isko/wo'): tool=${last.tool}; " + last.data.entries.take(4).joinToString("; ") { it.key + "=" + it.value.take(80) } + "; text=" + last.text.take(120))
    }
    fun jsonCatalog(tools: List<HfTools.T>): String = tools.joinToString("\n") { t ->
        "- ${t.id}(" + t.params.joinToString(", ") { p -> p.name + (if (p.required) "*" else "") + (if (p.enum.isNotEmpty()) "=" + p.enum.joinToString("|") else "") } + "): " + t.desc.take(110)
    }
    fun jsonSystem(persona: String, last: HfResults.R?, tools: List<HfTools.T>): String = system(persona, last) +
        "\n\nTOOLS (* = required):\n" + jsonCatalog(tools) +
        "\n\nReply with ONLY one JSON object, no other text:\n{\"tool\":\"<id>\",\"args\":{...}}  — one action\n{\"steps\":[{\"tool\":\"<id>\",\"args\":{...}}, ...]}  — several actions in order\n{\"say\":\"<short Hinglish answer>\"}  — no tool fits"

    fun geminiBody(system: String, user: String, tools: List<HfTools.T>, maxTok: Int = 600): String = JSONObject()
        .put("system_instruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", system))))
        .put("contents", JSONArray().put(JSONObject().put("role", "user").put("parts", JSONArray().put(JSONObject().put("text", user)))))
        .put("tools", JSONArray().put(JSONObject().put("functionDeclarations", JSONArray().apply { tools.forEach { t -> put(JSONObject().put("name", t.id).put("description", HfTools.llmDesc(t)).put("parameters", HfTools.geminiSchema(t))) } })))
        .put("toolConfig", JSONObject().put("functionCallingConfig", JSONObject().put("mode", "AUTO")))
        .put("generationConfig", JSONObject().put("maxOutputTokens", maxTok).put("temperature", 0.2)).toString()

    fun openAiBody(model: String, system: String, user: String, tools: List<HfTools.T>, maxTok: Int = 600): String = JSONObject().put("model", model)
        .put("messages", JSONArray().put(JSONObject().put("role", "system").put("content", system)).put(JSONObject().put("role", "user").put("content", user)))
        .put("tools", JSONArray().apply { tools.forEach { t -> put(JSONObject().put("type", "function").put("function", JSONObject().put("name", t.id).put("description", HfTools.llmDesc(t)).put("parameters", HfTools.schema(t)))) } })
        .put("tool_choice", "auto").put("temperature", 0.2).put("max_tokens", maxTok).put("stream", false).toString()

    fun jsonBody(p: FreeAi.Prov, model: String, system: String, user: String, maxTok: Int = 600): String = FreeAi.requestBody(p, model, system, user, maxTok)

    private fun argsOf(o: Any?): Map<String, String> {
        val j = when (o) { is JSONObject -> o; is String -> JsonFix.obj(o) ?: JSONObject(); else -> JSONObject() }
        val m = LinkedHashMap<String, String>(); j.keys().forEach { k -> val v = j.opt(k); m[k] = if (v is JSONArray) (0 until v.length()).joinToString(", ") { v.opt(it).toString() } else v?.toString().orEmpty() }
        return m
    }
    /** Gemini generateContent → (calls, text). */
    fun parseGemini(body: String): Pair<List<Call>, String?> {
        val parts = JsonFix.obj(body)?.optJSONArray("candidates")?.optJSONObject(0)?.optJSONObject("content")?.optJSONArray("parts") ?: return emptyList<Call>() to null
        val calls = ArrayList<Call>(); val sb = StringBuilder()
        for (i in 0 until parts.length()) { val p = parts.optJSONObject(i) ?: continue
            p.optJSONObject("functionCall")?.let { fc -> calls.add(Call(fc.optString("name"), argsOf(fc.optJSONObject("args")), fc.toString())) }
            if (!p.optBoolean("thought", false)) sb.append(p.optString("text", "")) }
        return calls to sb.toString().trim().ifBlank { null }
    }
    /** OpenAI chat/completions → (calls, text). Arguments arrive as a JSON STRING (sometimes broken → JsonFix). */
    fun parseOpenAi(body: String): Pair<List<Call>, String?> {
        val msg = JsonFix.obj(body)?.optJSONArray("choices")?.optJSONObject(0)?.optJSONObject("message") ?: return emptyList<Call>() to null
        val calls = ArrayList<Call>()
        msg.optJSONArray("tool_calls")?.let { a -> for (i in 0 until a.length()) { val f = a.optJSONObject(i)?.optJSONObject("function") ?: continue; calls.add(Call(f.optString("name"), argsOf(f.opt("arguments")), f.toString())) } }
        msg.optJSONObject("function_call")?.let { f -> calls.add(Call(f.optString("name"), argsOf(f.opt("arguments")), f.toString())) }
        val c = msg.opt("content")
        val text = when (c) { is String -> c; is JSONArray -> (0 until c.length()).joinToString("") { c.optJSONObject(it)?.optString("text", "") ?: "" }; else -> "" }.trim()
        if (calls.isEmpty() && text.isNotBlank()) { val j = parseJsonIntent(text); if (j.first.isNotEmpty()) return j }   // some models answer a tool call as JSON text
        return calls to text.ifBlank { null }
    }
    /** JSON-intent text → (calls, say). Accepts {"tool","args"}, {"steps":[…]}, {"say"}, a bare [..] list, or JSON inside ``` fences / prose. */
    fun parseJsonIntent(text: String): Pair<List<Call>, String?> {
        val any = JsonFix.parse(text) ?: return emptyList<Call>() to null
        fun one(o: JSONObject?): Call? { o ?: return null; val id = o.optString("tool", o.optString("name", o.optString("action", ""))); if (id.isBlank()) return null
            return Call(id, argsOf(o.opt("args") ?: o.opt("arguments") ?: o.opt("parameters")), o.toString()) }
        return when (any) {
            is JSONArray -> (0 until any.length()).mapNotNull { one(any.optJSONObject(it)) } to null
            is JSONObject -> {
                val steps = any.optJSONArray("steps") ?: any.optJSONArray("calls")
                when {
                    steps != null -> (0 until steps.length()).mapNotNull { one(steps.optJSONObject(it)) } to any.optString("say").ifBlank { null }
                    one(any) != null -> listOf(one(any)!!) to null
                    else -> emptyList<Call>() to (any.optString("say", any.optString("answer", any.optString("text", ""))).ifBlank { null })
                }
            }
            else -> emptyList<Call>() to null
        }
    }
    private val NO_TOOLS = Regex("(?i)(?:tool|function)[^\\n]{0,60}(?:not supported|unsupported|not available|is not enabled|does not support)|does not support (?:tools|function)|tool_choice|tool use is not|\"tools\" is not|unknown (?:field|parameter).{0,20}tools")
    fun toolsUnsupported(r: FreeAi.Resp): Boolean = r.code in setOf(400, 404, 422) && NO_TOOLS.containsMatchIn(r.body)

    data class Checked(val calls: List<Call>, val problems: List<String>)
    /** Unknown tools dropped, args type-checked; problems listed for one repair round. */
    fun check(calls: List<Call>): Checked {
        val ok = ArrayList<Call>(); val bad = ArrayList<String>()
        for (c in calls.take(6)) {
            val t = HfTools.byId(c.tool)
            if (t == null) { bad.add("unknown tool '${c.tool}'"); continue }
            if (t.id == "chat") continue
            val (a, prob) = HfTools.validate(t, c.args.mapValues { (_, v) -> v })
            // {{s1.x}} references are filled at run time, so they count as present
            val refs = c.args.filter { it.value.contains("{{") }
            if (prob != null && t.params.filter { it.required }.any { p -> a[p.name].isNullOrBlank() && refs[p.name] == null }) bad.add("${t.id}: $prob")
            ok.add(Call(t.id, a + refs, c.raw))
        }
        return Checked(ok, bad)
    }

    /**
     * One request: offline-prefiltered tools → first working provider (his order; Gemini/Groq/OpenRouter/Mistral/Cerebras/Custom, keyless last).
     * NATIVE tool calling where the provider has it, JSON-intent where not (or after a "tools not supported" answer, same provider at once).
     * Broken / unknown calls → ONE repair round. Throws FreeAi.AllFailed when no provider answered.
     */
    fun decide(http: FreeAi.Http, slots: List<FreeAi.Slot>, text: String, persona: String, tools: List<HfTools.T>, last: HfResults.R? = null,
               clock: () -> Long = { System.currentTimeMillis() }, timeoutMs: Int = 25_000, keylessWaitOk: Long = 0L): Decision {
        val attempts = ArrayList<FreeAi.Attempt>()
        val ready = slots.filter { (it.key.isNotBlank() || it.prov.keyless) && it.base.isNotBlank() && it.model.isNotBlank() }
        for (s in ready) {
            if (s.prov.keyless && FreeAi.keylessLast + 31_000L - clock() > keylessWaitOk) { attempts.add(FreeAi.Attempt(s.prov.id, s.model, FreeAi.Outcome.RATE, 429, 0)); continue }
            val models = if (s.prov.kind == FreeAi.Kind.GEMINI && s.model == "auto") s.prov.fallbackModels.take(2) else listOf(s.model)
            var mi = 0
            while (mi < models.size) {
                val model = models[mi]; mi++
                var mode = modeFor(s.prov, model)
                var tries = 0
                while (tries < 3) {
                    tries++
                    val t0 = clock()
                    val sys = if (mode == Mode.JSON) jsonSystem(persona, last, tools) else system(persona, last)
                    val body = when {
                        mode == Mode.JSON -> jsonBody(s.prov, model, sys, text)
                        s.prov.kind == FreeAi.Kind.GEMINI -> geminiBody(sys, text, tools)
                        else -> openAiBody(model, sys, text, tools)
                    }
                    if (s.prov.keyless) FreeAi.keylessLast = clock()
                    val r = try { http.post(FreeAi.chatUrl(s.prov, s.base, model), FreeAi.headersFor(s.prov, s.key), body, timeoutMs) } catch (e: Exception) { FreeAi.Resp(0, e.javaClass.simpleName) }
                    if (mode == Mode.NATIVE && toolsUnsupported(r)) {
                        jsonOnly.add(s.prov.id + "|" + model); attempts.add(FreeAi.Attempt(s.prov.id, model, FreeAi.Outcome.REJECTED, r.code, clock() - t0)); mode = Mode.JSON; continue
                    }
                    var o = FreeAi.classify(r)
                    if (s.prov.keyless && o == FreeAi.Outcome.CREDITS) o = FreeAi.Outcome.RATE
                    if (o != FreeAi.Outcome.OK) {
                        attempts.add(FreeAi.Attempt(s.prov.id, model, o, r.code, clock() - t0))
                        if (o == FreeAi.Outcome.NO_MODEL || o == FreeAi.Outcome.RATE && s.prov.kind == FreeAi.Kind.GEMINI) break   // next Gemini model
                        mi = models.size; break   // next provider
                    }
                    val (calls0, say) = when {
                        mode == Mode.JSON -> FreeAi.parseAnswer(s.prov, r.body)?.first?.let { parseJsonIntent(it).let { (c, sy) -> c to (sy ?: if (c.isEmpty()) it.trim().take(600) else null) } } ?: (emptyList<Call>() to null)
                        s.prov.kind == FreeAi.Kind.GEMINI -> parseGemini(r.body)
                        else -> parseOpenAi(r.body)
                    }
                    val ck = check(calls0)
                    if (calls0.isEmpty() && say.isNullOrBlank()) { attempts.add(FreeAi.Attempt(s.prov.id, model, FreeAi.Outcome.BAD_JSON, r.code, clock() - t0)); if (tries < 2 && mode == Mode.NATIVE) { mode = Mode.JSON; continue }; mi = models.size; break }
                    if (ck.problems.isNotEmpty() && tries < 3 && !s.prov.keyless) {
                        attempts.add(FreeAi.Attempt(s.prov.id, model, FreeAi.Outcome.REJECTED, r.code, clock() - t0))
                        // repair round: same provider, JSON mode, told exactly what was wrong
                        val fix = jsonSystem(persona, last, tools) + "\n\nYour previous answer had problems: " + ck.problems.joinToString("; ") + ". Use only the listed tool ids and fill required args."
                        val r2 = try { http.post(FreeAi.chatUrl(s.prov, s.base, model), FreeAi.headersFor(s.prov, s.key), jsonBody(s.prov, model, fix, text), timeoutMs) } catch (e: Exception) { FreeAi.Resp(0, "") }
                        val t2 = if (FreeAi.classify(r2) == FreeAi.Outcome.OK) FreeAi.parseAnswer(s.prov, r2.body)?.first else null
                        val (c2, say2) = t2?.let { parseJsonIntent(it) } ?: (emptyList<Call>() to null)
                        val ck2 = check(c2)
                        attempts.add(FreeAi.Attempt(s.prov.id, model, if (ck2.calls.isNotEmpty() && ck2.problems.isEmpty()) FreeAi.Outcome.OK else FreeAi.Outcome.REJECTED, r2.code, clock() - t0))
                        if (ck2.calls.isNotEmpty() && ck2.problems.isEmpty()) return Decision(ck2.calls, say2, s.prov.id, s.name, model, Mode.JSON, attempts)
                        if (ck.calls.isNotEmpty()) return Decision(ck.calls, null, s.prov.id, s.name, model, mode, attempts)
                        return Decision(emptyList(), say2 ?: say, s.prov.id, s.name, model, mode, attempts)
                    }
                    attempts.add(FreeAi.Attempt(s.prov.id, model, FreeAi.Outcome.OK, r.code, clock() - t0))
                    return Decision(ck.calls, if (ck.calls.isEmpty()) say else null, s.prov.id, s.name, model, mode, attempts)
                }
            }
        }
        throw FreeAi.AllFailed(attempts, FreeAi.failText(attempts))
    }

    /** Rough size of the tool schemas sent (≈ chars/4) — the Groq free 8K tokens/min budget. */
    fun schemaTokens(tools: List<HfTools.T>, gemini: Boolean): Int = (if (gemini) JSONArray().apply { tools.forEach { t -> put(JSONObject().put("name", t.id).put("description", HfTools.llmDesc(t)).put("parameters", HfTools.geminiSchema(t))) } }
        else JSONArray().apply { tools.forEach { t -> put(JSONObject().put("type", "function").put("function", JSONObject().put("name", t.id).put("description", HfTools.llmDesc(t)).put("parameters", HfTools.schema(t)))) } }).toString().length / 4
}

// ===================================================================== chains with data passing
object HfChain {
    data class Step(val id: String, val tool: String, val args: Map<String, String>, val text: String = "")
    val REF = Regex("\\{\\{\\s*(s\\d+|prev|last)\\.([A-Za-z_0-9.]+)\\s*\\}\\}")
    fun fromCalls(calls: List<HfBrain.Call>): List<Step> = calls.take(6).mapIndexed { i, c -> Step("s${i + 1}", c.tool, c.args) }

    /** Fills {{s1.title}} / {{prev.url}} / {{last.text}} from earlier results. Unknown refs → "" (the step then asks or fails clearly). */
    fun resolve(args: Map<String, String>, done: Map<String, HfResults.R>, prev: HfResults.R?, last: HfResults.R? = HfResults.last()): Map<String, String> =
        args.mapValues { (_, v) -> REF.replace(v) { m ->
            val src = when (val w = m.groupValues[1]) { "prev" -> prev; "last" -> last; else -> done[w] }
            src?.field(m.groupValues[2]) ?: "" } }

    private val SPLIT = Regex("\\s*(?:,\\s*(?:aur |phir |fir |then |and )?|\\s+(?:aur phir|aur fir|phir|fir|uske baad|iske baad|then|and then|uske bad|baad mein)\\s+|\\s+aur\\s+(?=(?:us|is|wo|ye|uska|iska|usko|isko|title|link|edith|friday|jarvis)\\b))")
    fun split(text: String): List<String> = HfText.roman(text).lowercase(Locale.ROOT).replace(Regex("[?!।.\"]+"), " ").replace(Regex("^\\s*(?:hey |ok |oye |arre )?(?:jarvis|friday|edith)\\s*,?\\s+"), "")
        .split(SPLIT).map { HfText.norm(it) }.filter { it.isNotBlank() }

    private val NEEDS_DATA = Regex("\\b(?:title|link|url|naam|isko|usko|ise|use|iska|uska|isse|usse|ye wala|wo wala|copy|share)\\b")
    /**
     * Offline plan (0 AI calls) for sentences that pass data between steps ("YouTube pe video dhundo, title copy karo, EDITH se app banao").
     * Only when ≥2 parts each route to a real tool AND a later part needs an earlier result, else null (the old chain runner keeps the rest).
     */
    fun offlinePlan(text: String, route: (String) -> HfRouter.Route?): List<Step>? {
        val parts = split(text)
        if (parts.size < 2 || parts.size > 6) return null
        val routes = parts.map { p -> route(p) ?: return null }
        if (routes.any { it.tool == "chat" }) return null
        if (parts.drop(1).none { NEEDS_DATA.containsMatchIn(it) }) return null
        return routes.mapIndexed { i, r -> fill(Step("s${i + 1}", r.tool, r.args, parts[i]), i) }
    }
    /** Pronouns → references to the previous step ("title copy karo" → text={{s1.title}}; "EDITH se app banao" → request += {{s1.title}}). */
    fun fill(s: Step, idx: Int): Step {
        if (idx == 0) return s
        val p = "s$idx"   // previous step's id
        val t = HfText.norm(s.text)
        val field = when { Regex("\\b(?:link|url)\\b").containsMatchIn(t) -> "url"; Regex("\\b(?:title|naam|name)\\b").containsMatchIn(t) -> "title"; else -> "text" }
        val a = LinkedHashMap(s.args)
        when (s.tool) {
            "clipboard_copy", "share_text" -> a["text"] = "{{$p.$field}}"
            "app_build", "edith_code" -> a["request"] = (s.args["request"].orEmpty().ifBlank { s.text } + " — idea: {{$p.title}}").trim()
            "app_mix" -> {}
            "image_gen" -> a["prompt"] = (s.text + " {{$p.title}}").trim()
            "video_pack", "insta_pack" -> a["topic"] = "{{$p.title}}"
            "wa_message" -> a["text"] = "{{$p.$field}}"
            "web_search", "youtube_play" -> a["query"] = "{{$p.title}}"
            "link_summary", "link_points", "link_caption", "link_script" -> a["url"] = "{{$p.url}}"
            "translate" -> a["text"] = "{{$p.text}}"
            "note_save" -> a["text"] = "{{$p.$field}}"
        }
        return s.copy(args = a)
    }
}

// ===================================================================== typo-tolerant typed intents (after the old parsers; canonical phrase → old chain)
object HfTyped {
    private val TYPO = linkedMapOf("whtsapp" to "whatsapp", "whatsap" to "whatsapp", "watsapp" to "whatsapp", "whatsaap" to "whatsapp", "watsap" to "whatsapp", "whatapp" to "whatsapp", "wp" to "whatsapp",
        "cal" to "call", "kol" to "call", "alram" to "alarm", "alaram" to "alarm", "alarum" to "alarm", "timar" to "timer", "taimar" to "timer", "batry" to "battery", "battry" to "battery", "betri" to "battery", "baitri" to "battery", "bettery" to "battery",
        "screnshot" to "screenshot", "screenshoot" to "screenshot", "skrinshot" to "screenshot", "yad" to "yaad", "gana" to "gaana", "gane" to "gaane", "imag" to "image", "imgae" to "image", "translet" to "translate", "tranlate" to "translate",
        "delet" to "delete", "percnt" to "percent", "prcnt" to "percent", "percant" to "percent", "minut" to "minute", "mint" to "minute", "minat" to "minute", "youtub" to "youtube", "utube" to "youtube", "youtbe" to "youtube",
        "wifai" to "wifi", "wify" to "wifi", "mumy" to "mummy", "mumma" to "mummy", "mummi" to "mummy", "msg" to "message", "mesage" to "message", "notifcation" to "notification", "notifications" to "notifications",
        "brightnes" to "brightness", "brightnees" to "brightness", "volum" to "volume", "tarch" to "torch", "torcch" to "torch", "kro" to "karo", "krdo" to "kardo", "h" to "hai", "hy" to "hai", "subha" to "subah", "sham" to "shaam",
        "photu" to "photo", "fotu" to "photo", "bajao" to "bajao", "chlao" to "chalao", "chala" to "chala", "lgao" to "lagao", "lga" to "laga", "dikha" to "dikha", "settin" to "settings", "setting" to "settings", "blutooth" to "bluetooth", "bluetuth" to "bluetooth")
    fun fix(t0: String): String = HfText.norm(HfText.roman(t0)).split(" ").joinToString(" ") { TYPO[it] ?: it }


    /** High-precision rules the old parsers get wrong (checked before them). */
    fun priority(base: String): HfRouter.Route? {
        val t = HfText.strip(base)
        fun r(id: String, a: Map<String, String> = emptyMap()) = HfRouter.Route(id, a, "typed", 0.85)
        Regex("\\b(friday|edith|jarvis)\\b.*\\b(?:pe switch|par switch|switch karo|switch kar|pe jao)\\b|\\bswitch (?:to |karo )?(friday|edith|jarvis)\\b").find(base)?.let { return r("persona_switch", mapOf("who" to it.groupValues[1].ifBlank { it.groupValues[2] })) }
        if (Regex("\\b(?:jarvis|app) (?:ki|ke) settings\\b").containsMatchIn(base)) return r("settings")
        if (Regex("\\b(?:agla|agle|next|pichla|previous|pehle wala) (?:gaana|song)\\b|^(?:agla|pichla) gaana$|\\b(?:gaana|song|music) (?:fir se|phir se|resume|pause|roko|rok do)\\b").containsMatchIn(t))
            return r("music_control", mapOf("action" to when { Regex("\\b(?:agla|agle|next)\\b").containsMatchIn(t) -> "next"; Regex("\\b(?:pichla|previous|pehle wala)\\b").containsMatchIn(t) -> "previous"; Regex("\\b(?:fir se|phir se|resume)\\b").containsMatchIn(t) -> "play"; else -> "pause" }))
        if (Regex("\\b(?:\\d+|saari|kai|sab) (?:photos|clips|videos|photo|clip|pics)\\b.*\\b(?:reel|jod|mila)").containsMatchIn(t)) return r("edit_anything")
        if (Regex("\\b(?:captions?|jump cuts?|subtitles?|auto edit)\\b").containsMatchIn(t) && Regex("\\b(?:video|reel|clip)\\b").containsMatchIn(t) && !Regex("\\b(?:likho|likh do|suggest|batao|kya hai)\\b").containsMatchIn(t)) return r("auto_edit")
        if (Regex("\\b(?:post queue|scheduled posts?|kaun kaun si post|kaunsi post|kya kya post)\\b|\\bpost\\b.*\\bschedule(?:d)? (?:hai|hain)\\b").containsMatchIn(t)) return r("post_queue")
        if (Regex("\\bauto ?pilot\\b").containsMatchIn(t)) return r("autopilot")
        if (Regex("\\b(?:post|upload)\\b").containsMatchIn(t) && Regex("\\bschedule\\b").containsMatchIn(t) && Regex("\\b(?:reel|short|shorts|video|instagram|youtube|insta)\\b").containsMatchIn(t)) return r("post_schedule", mapOf("when" to t))
        if (Regex("\\bmessage schedule\\b|\\bschedule (?:a |ek )?message\\b").containsMatchIn(t)) return r("remote_schedule")
        if (Regex("\\bgoogle\\b").containsMatchIn(t) && Regex("\\b(?:search|dhundo|dhoondo|khojo|for|karo)\\b").containsMatchIn(t)) return r("web_search", mapOf("query" to t.replace(Regex("\\b(?:google|search|pe|par|mein|karo|dhundo|dhoondo|khojo|for)\\b"), " ").replace(Regex("\\s+"), " ").trim()))
        if (Regex("\\b(?:files|downloads|documents|pdf files|pdfs)\\b").containsMatchIn(t) && Regex("\\b(?:dikhao|dikha|kholo|dhundo|dhundh|dhoondo|search|find|mein)\\b").containsMatchIn(t) && !Regex("\\b(?:se poocho|summary|chat)\\b").containsMatchIn(t)) return r("files", mapOf("query" to t))
        if (Regex("\\btelegram\\b").containsMatchIn(t)) return r("telegram")
        if (Regex("\\b(?:purane|saved|pichle|mere) trips?\\b").containsMatchIn(t) && !Regex("\\b(?:plan|banao)\\b").containsMatchIn(t)) return r("trips_list")
        if (Regex("\\b3d model\\b").containsMatchIn(t)) return r("model3d", mapOf("subject" to t.replace(Regex("\\b(?:3d model|ka|ki|ke|banao|bana do|bana|ek|of|make)\\b"), " ").replace(Regex("\\s+"), " ").trim()))
        if (Regex("\\b(?:posting plan|content calendar|content plan|post plan)\\b").containsMatchIn(t)) return r("content_calendar")
        if (Regex("\\b(?:website|site)\\b.*\\b(?:live|publish)\\b").containsMatchIn(t)) return r("site_publish")
        if (Regex("\\bswipe\\b").containsMatchIn(t)) return r("swipe", mapOf("direction" to (Regex("\\b(left|right|up|down)\\b").find(t)?.value ?: if (Regex("\\bnext\\b").containsMatchIn(t)) "left" else "left")))
        if (Regex("\\b(?:video|vlog|short|reel)\\b").containsMatchIn(t) && Regex("\\b(?:banane ka|upload ka|post karne ka) reminder\\b").containsMatchIn(t)) return r("video_reminder")
        if (Regex("\\b(?:\\d{1,3})\\s*(?:minute|min|mins)\\b.*\\btimer\\b").containsMatchIn(t)) return route(base)
        if (Regex("\\balarm\\b").containsMatchIn(t) && Regex("\\d").containsMatchIn(t)) return route(base)
        return null
    }
    private val NAME = "([\\p{L}\\p{N}]+(?: [\\p{L}\\p{N}]+)?)"
    fun route(text: String): HfRouter.Route? {
        val t = HfText.strip(fix(text))
        fun r(id: String, a: Map<String, String> = emptyMap()) = HfRouter.Route(id, a, "typed", 0.8)
        // WhatsApp call / message / phone call
        Regex("^$NAME ko (?:whatsapp|wa) (?:pe |par )?(video )?call").find(t)?.let { return r("wa_call", mapOf("contact" to it.groupValues[1], "video" to (it.groupValues[2].isNotBlank()).toString())) }
        Regex("^$NAME ko (?:whatsapp (?:pe |par )?)?(?:message|likh|bol|bata|bhej|karo ki|kar ki)\\w*(?: (?:do|de|karo|kar|ki))*\\s+(.+)$").find(t)?.let { if (Regex("\\b(?:whatsapp|message|likh|bhej)").containsMatchIn(t)) return r("wa_message", mapOf("contact" to it.groupValues[1], "text" to it.groupValues[2])) }
        Regex("^$NAME ko whatsapp (?:pe |par )?(?:likh|bol|bhej)\\w* (?:do |de )?(?:ki )?(.+)$").find(t)?.let { return r("wa_message", mapOf("contact" to it.groupValues[1], "text" to it.groupValues[2])) }
        Regex("^$NAME ko (?:call|phone)(?: lagao| laga| karo| kar| kar do| kardo| lga| milao)?\\b").find(t)?.let { if (!Regex("\\b(?:whatsapp|video)\\b").containsMatchIn(t)) return r("call", mapOf("contact" to it.groupValues[1])) }
        Regex("^(?:call|phone) (?:karo |kar |lagao )?$NAME$").find(t)?.let { return r("call", mapOf("contact" to it.groupValues[1])) }
        // alarm / timer / reminders handled natively before
        if (Regex("\\balarm\\b").containsMatchIn(t) && Regex("\\d").containsMatchIn(t)) return r("alarm", mapOf("time" to t.replace(Regex("\\b(?:ka|ki|ke|alarm|laga|lagao|laga do|set|karo|kar|do|de|mera|mujhe|ek)\\b"), " ").replace(Regex("\\s+"), " ").trim()))
        Regex("\\b(\\d{1,3})\\s*(?:minute|min|mins|second|sec)\\b.*\\btimer\\b|\\btimer\\b.*?\\b(\\d{1,3})\\s*(?:minute|min)").find(t)?.let { return r("timer", mapOf("minutes" to it.groupValues[1].ifBlank { it.groupValues[2] })) }
        if (Regex("\\bbattery\\b").containsMatchIn(t) && !Regex("\\b(?:saver|wallpaper)\\b").containsMatchIn(t)) return r("battery")
        if (Regex("\\b(?:kitne baje|time kya|samay kya|what time|time kitna|time batao|time hua|time ho gaya)\\b").containsMatchIn(t)) return r("time_now")
        if (Regex("\\b(?:date kya|kya date|tareekh|tarikh|kaun sa din|kaunsa din|kya din hai|what.{0,10}date|aaj kya hai din)\\b").containsMatchIn(t)) return r("date_today")
        if (Regex("\\bnotifications?\\b.*\\b(?:padho|padh|read|sunao|batao)|\\bread\\b.*\\bnotifications?\\b|\\bkiska message aaya\\b|\\bnaye message\\b").containsMatchIn(t)) return r("read_notifications")
        if (Regex("^(?:chup|chup ho ja|chup ho jao|ruk ja|ruko|ruk jao|bas karo|bas kar|shut up|stop|band ho ja|so ja|so jao|be quiet)\\b").containsMatchIn(t)) return r("listen_stop")
        if (Regex("\\bscreenshot\\b|\\bss le\\b").containsMatchIn(t)) return r("phone_nav", mapOf("action" to "screenshot"))
        if (Regex("\\bphone lock\\b|\\bscreen lock\\b|\\block kar(?:o|do)? phone\\b").containsMatchIn(t)) return r("phone_nav", mapOf("action" to "lock"))
        Regex("\\b(wifi|bluetooth|hotspot|mobile data|data|location|gps|airplane|flight mode|nfc)\\b").find(t)?.let { m -> if (Regex("\\b(?:on|off|band|chalu|khol|kholo|kar|karo|enable|disable|turn)\\b").containsMatchIn(t) && !Regex("\\bdata (?:use|kitna|usage)").containsMatchIn(t))
            return r("settings_panel", mapOf("which" to when (m.value) { "gps" -> "location"; "flight mode" -> "airplane"; "mobile data", "data" -> "internet"; else -> m.value })) }
        if (Regex("\\b(?:torch|flashlight|flash light)\\b").containsMatchIn(t)) return r("torch", mapOf("on" to (!Regex("\\b(?:band|off|bujha|bujhao|hatao)\\b").containsMatchIn(t)).toString()))
        if (Regex("\\b(?:agla|agle|next|pichla|previous|pehle wala) (?:gaana|song)|\\b(?:gaana|song|music) (?:pause|roko|rok|band|ruko|resume|fir se|phir se|stop|next|chalu)").containsMatchIn(t))
            return r("music_control", mapOf("action" to when { Regex("\\b(?:agla|agle|next)\\b").containsMatchIn(t) -> "next"; Regex("\\b(?:pichla|previous|pehle wala)\\b").containsMatchIn(t) -> "previous"; Regex("\\b(?:resume|fir se|phir se|chalu)\\b").containsMatchIn(t) -> "play"; else -> "pause" }))
        if (Regex("\\b(?:youtube)\\b").containsMatchIn(t) && Regex("\\b(?:chalao|chala|play|lagao|laga|bajao|chalu)\\b").containsMatchIn(t)) return r("youtube_play", mapOf("query" to HfRouter.ytQuery(t).replace(Regex("\\b(?:chalao|chala|play|lagao|laga|bajao)\\b"), "").trim()))
        if (Regex("\\b(?:gaana|gaane|song|songs|music|bhajan|lofi)\\b").containsMatchIn(t) && Regex("\\b(?:bajao|baja|chalao|chala|sunao|suna|laga|lagao|play|chalu)\\b").containsMatchIn(t)) return r("music_play", mapOf("query" to t.replace(Regex("\\b(?:gaana|gaane|song|songs|music|bajao|baja|chalao|chala|do|de|sunao|suna|laga|lagao|play|koi|ek|karo|chalu|ke liye)\\b"), " ").replace(Regex("\\s+"), " ").trim().ifBlank { "gaane" }))
        if (Regex("\\b(?:image|photo|tasveer|picture|drawing|logo|poster|painting|sketch)\\b").containsMatchIn(t) && Regex("\\b(?:banao|bana|bana do|generate|create|draw|make)\\b").containsMatchIn(t) && !Regex("\\b(?:3d|wallpaper|app|reel)\\b").containsMatchIn(t))
            return r("image_gen", mapOf("prompt" to t))
        if (Regex("\\b(?:volume|awaaz|aawaz|sound)\\b").containsMatchIn(t) && Regex("\\b(?:badha|badhao|kam|full|max|mute|band|percent|tez|dheere|up|down|zyada|thoda)\\b").containsMatchIn(t) && !Regex("\\b(?:awaaz badlo|voice)\\b").containsMatchIn(t))
            return r("volume", mapOf("op" to when { Regex("\\bmute|band\\b").containsMatchIn(t) -> "mute"; Regex("\\bpercent\\b").containsMatchIn(t) -> "set"; Regex("\\b(?:full|max)\\b").containsMatchIn(t) -> "max"; Regex("\\b(?:kam|dheere|down)\\b").containsMatchIn(t) -> "down"; else -> "up" }) + (Regex("(\\d{1,3})").find(t)?.let { mapOf("percent" to it.value) } ?: emptyMap()))
        if (Regex("\\b(?:brightness|roshni|screen light)\\b").containsMatchIn(t)) return r("brightness", mapOf("op" to when { Regex("\\bpercent\\b").containsMatchIn(t) -> "set"; Regex("\\b(?:full|max)\\b").containsMatchIn(t) -> "max"; Regex("\\bauto\\b").containsMatchIn(t) -> "auto"; Regex("\\b(?:kam|down|dim)\\b").containsMatchIn(t) -> "down"; else -> "up" }) + (Regex("(\\d{1,3})").find(t)?.let { mapOf("percent" to it.value) } ?: emptyMap()))
        if (Regex("\\d").containsMatchIn(t) && Regex("\\b(?:guna|plus|minus|divide|percent|into|times|square|varg|vargh|cube|jod|ghata|bhag|kitna hota|kitne hote|ka \\d+%)\\b|[+*/x×÷]").containsMatchIn(t) && !Regex("\\b(?:baje|minute|ghante|alarm|timer|reminder)\\b").containsMatchIn(t)) return r("calculate", mapOf("expression" to t))
        if (Regex("\\b(?:storage|ram kitni|android version|phone ki info|phone info|phone ki details|kitni storage|space bacha)\\b").containsMatchIn(t)) return r("device_info")
        if (Regex("\\byaad rakh(?:na|o|iyo|e)?\\b|\\bremember that\\b").containsMatchIn(t)) return r("memory_remember", mapOf("fact" to t))
        if (Regex("\\b(?:bhool ja|bhool jao|bhul ja|bhul jao|forget)\\b").containsMatchIn(t)) return r("memory_forget", mapOf("what" to t))
        if (Regex("\\b(?:kya yaad hai|yaad hai na|yaad hai kya|what do you remember|mere baare mein kya pata)\\b").containsMatchIn(t)) return r("memory_recall")
        if (Regex("\\bgoogle\\b").containsMatchIn(t) && Regex("\\b(?:search|dhundo|dhoondo|karo|khojo|for)\\b").containsMatchIn(t)) return r("web_search", mapOf("query" to t.replace(Regex("\\b(?:google|search|pe|par|mein|karo|dhundo|dhoondo|khojo|for)\\b"), " ").replace(Regex("\\s+"), " ").trim()))
        if (Regex("\\b(?:self check|sab (?:features )?check karo|sab theek hai kya|sab kaam kar raha)\\b").containsMatchIn(t)) return r("self_check")
        if (Regex("\\b(?:kya kya kar sakte|kya kar sakte ho|what can you do|tum kya kar sakte|help)\\b").containsMatchIn(t)) return r("help")
        Regex("\\b(friday|edith|jarvis)\\b.*\\b(?:switch|baat karo|bulao|aao|pe jao|ko bulao)\\b|\\b(?:switch)\\b.*\\b(friday|edith|jarvis)\\b").find(t)?.let { return r("persona_switch", mapOf("who" to it.groupValues[1].ifBlank { it.groupValues[2] })) }
        Regex("\\bbhasha\\b.*\\b(english|hindi|tamil|telugu|marathi|bengali|gujarati|punjabi|kannada|malayalam|urdu)\\b|\\b(english|hindi|tamil|telugu|marathi|bengali|gujarati|punjabi|kannada|malayalam|urdu)\\b.*\\bbhasha\\b").find(t)?.let { return r("set_language", mapOf("lang" to it.groupValues[1].ifBlank { it.groupValues[2] })) }
        if (Regex("\\b(?:files|file|downloads|documents|pdf files|pdfs)\\b").containsMatchIn(t) && Regex("\\b(?:dikhao|dikha|kholo|khol|dhundo|dhundh|dhoondo|search|find|mein)\\b").containsMatchIn(t)) return r("files", mapOf("query" to t))
        if (Regex("\\b(?:kal|aaj|purani|pichli) (?:wali|ki|ke)? ?(?:photos|photo|pics|images)\\b").containsMatchIn(t)) return r("files", mapOf("query" to t))
        if (Regex("\\b(?:post queue|scheduled posts?|kaun kaun si post|kaunsi post|kya kya post|post list)\\b|\\bpost\\b.*\\bschedule(?:d)? hai\\b").containsMatchIn(t)) return r("post_queue")
        if (Regex("\\bauto ?pilot\\b").containsMatchIn(t)) return r("autopilot")
        if (Regex("\\b(?:posting plan|content calendar|content plan|post plan)\\b").containsMatchIn(t)) return r("content_calendar")
        if (Regex("\\b(?:post|upload)\\b").containsMatchIn(t) && Regex("\\b(?:schedule|baje|kal|reel|shorts|instagram|youtube)\\b").containsMatchIn(t)) return r("post_schedule", mapOf("when" to t))
        if (Regex("\\b(?:meri|mere|my) (?:banai|banayi|banayi hui|edited|edit ki|saari)? ?videos?\\b").containsMatchIn(t) && Regex("\\b(?:dikhao|dikha|kholo|list|show)\\b").containsMatchIn(t)) return r("my_videos")
        if (Regex("\\b(?:\\d+|saari|kai|sab|10) (?:photos|clips|videos|photo|clip)\\b.*\\b(?:reel|jod|mila)").containsMatchIn(t)) return r("edit_anything")
        if (Regex("\\b(?:captions?|jump cut|subtitles?)\\b").containsMatchIn(t) && Regex("\\b(?:video|reel|clip)\\b").containsMatchIn(t)) return r("auto_edit")
        if (Regex("\\b3d model\\b").containsMatchIn(t)) return r("model3d", mapOf("subject" to t.replace(Regex("\\b(?:3d model|ka|ki|ke|banao|bana do|bana|ek|of|make)\\b"), " ").replace(Regex("\\s+"), " ").trim()))
        if (Regex("\\btab se\\b.*\\bbanwa").containsMatchIn(t)) return r("tab_build", mapOf("idea" to t))
        if (Regex("\\bmessage schedule\\b|\\bschedule.{0,20}message\\b").containsMatchIn(t)) return r("remote_schedule")
        if (Regex("\\b(?:dusre|doosre) phone se\\b|\\bremote (?:control|jarvis|setup)\\b").containsMatchIn(t)) return r("remote")
        if (Regex("\\btelegram\\b").containsMatchIn(t)) return r("telegram")
        if (Regex("\\b(?:purane|saved|mere) trips?\\b").containsMatchIn(t)) return r("trips_list")
        if (Regex("\\b(?:taali|clap|gesture)\\b").containsMatchIn(t)) return r("gestures")
        if (Regex("\\bdata (?:use|kitna|usage)|\\busage\\b|\\bdashboard\\b").containsMatchIn(t)) return r("dashboard")
        if (Regex("\\b(?:mera naam|my name)\\b.*\\b(?:badlo|change|rakho)\\b").containsMatchIn(t)) return r("profile")
        if (Regex("\\bpermissions?\\b").containsMatchIn(t)) return r("permissions")
        if (Regex("\\bcamera se\\b").containsMatchIn(t)) return r("camera_look", mapOf("question" to t))
        if (Regex("\\b(?:video|vlog|short|reel)\\b").containsMatchIn(t) && Regex("\\b(?:banane ka|ka) reminder\\b").containsMatchIn(t)) return r("video_reminder")
        if (Regex("\\b(?:paani|pani|water)\\b").containsMatchIn(t) && Regex("\\b(?:reminder|yaad|remind)\\b").containsMatchIn(t)) return r("health_reminder", mapOf("kind" to "water"))
        // app builder follow-ups ("app ka error theek karo", "app mein button add karo", "app ka ui sudhaaro")
        if (Regex("\\b(?:app|apps)\\b").containsMatchIn(t)) {
            if (Regex("\\b(?:ui|design|look)\\b").containsMatchIn(t) && Regex("\\b(?:sudhaar|sudhar|sudhaaro|sudharo|acha|achha|accha|better|improve|premium|polish)\\w*").containsMatchIn(t)) return r("ui_polish")
            if (Regex("\\berror\\b|\\bfix\\b|\\bbuild fail").containsMatchIn(t)) return r("app_fix")
            if (Regex("\\bundo\\b|\\bpichla version\\b|\\blast change\\b").containsMatchIn(t)) return r("app_undo")
            if (Regex("\\bcode samjhao\\b|\\bexplain\\b|\\bkaise kaam karta\\b").containsMatchIn(t)) return r("app_explain")
            if (Regex("\\bcodeassist\\b|\\bcode assist\\b").containsMatchIn(t)) return r("app_send")
            if (Regex("\\b(?:mein|me) (?:ek )?.*\\b(?:add|daalo|daal do|jodo|lagao)\\b").containsMatchIn(t)) return r("app_edit", mapOf("change" to t))
            if (Regex("\\b(?:banao|bana do|bana|bnao|create|make|build)\\b").containsMatchIn(t)) return r("app_build", mapOf("request" to t))
        }
        Regex("^(.{2,30}?) (?:kholo|khol do|open karo|open kar|open|chalu karo|launch karo)$").find(t)?.let { return r("open_app", mapOf("name" to it.groupValues[1])) }
        return null
    }
}
