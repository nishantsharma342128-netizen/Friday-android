package com.nishant.jarvis

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID
import kotlin.concurrent.thread

/** v1.22 AI Creator — Android glue: on-device store (files/ai_creator), Gemini brain with the persona prompt, voice/chat hooks. */
object AiStore {
    private var sp: SharedPreferences? = null
    private var dir: File? = null
    fun init(ctx: Context) { if (sp != null) return; sp = ctx.applicationContext.getSharedPreferences("ai_creator", Context.MODE_PRIVATE); dir = File(ctx.applicationContext.filesDir, "ai_creator").apply { mkdirs() } }
    fun reinit(ctx: Context) { sp = null; init(ctx) }

    private fun file() = dir?.let { File(it, "ais.json") }
    @Synchronized fun all(): List<AiCreator.Ai> = try { file()?.takeIf { it.exists() }?.readText()?.let { AiCreator.decode(it) } ?: emptyList() } catch (_: Exception) { emptyList() }
    @Synchronized private fun write(l: List<AiCreator.Ai>) { try { file()?.writeText(AiCreator.encode(l)) } catch (_: Exception) {} }
    fun newId() = "ai_" + UUID.randomUUID().toString().take(8)
    fun get(id: String) = all().firstOrNull { it.id == id }
    /** Add or update; returns an Hinglish error or null. */
    fun save(ai: AiCreator.Ai): String? { val (l, err) = AiCreator.add(all(), ai); if (err == null) write(l); return err }
    fun delete(id: String) { write(all().filterNot { it.id == id }); chatFile(id)?.delete(); if (active == id) active = "" }
    fun import(json: String): String { val (l, _, msg) = AiCreator.importJson(all(), json, System.currentTimeMillis()) { newId() }; write(l); return msg }

    /** The custom AI he is chatting with right now (sticky: name-less texts go to it until "bas"). */
    var active: String
        get() = sp?.getString("active", "") ?: ""
        set(v) { sp?.edit()?.putString("active", v)?.apply() }
    fun activeAi(): AiCreator.Ai? = active.takeIf { it.isNotBlank() }?.let { get(it) }

    // ---- per-AI chat history (last 30 turns)
    private fun chatFile(id: String) = dir?.let { File(it, "chat_${id.replace(Regex("[^A-Za-z0-9_]"), "")}.json") }
    fun chat(id: String): List<Pair<String, String>> = try {
        val a = JSONArray(chatFile(id)?.takeIf { it.exists() }?.readText() ?: "[]")
        (0 until a.length()).map { a.getJSONObject(it).let { o -> o.getString("w") to o.getString("t") } }
    } catch (_: Exception) { emptyList() }
    fun addChat(id: String, who: String, text: String) {
        val l = (chat(id) + (who to text.take(2000))).takeLast(60)
        try { chatFile(id)?.writeText(JSONArray().apply { l.forEach { put(JSONObject().put("w", it.first).put("t", it.second)) } }.toString()) } catch (_: Exception) {}
    }
    fun clearChat(id: String) { chatFile(id)?.delete() }
}

/** Gemini brain for a custom AI (his key, his persona prompt, short history). Blocking — call off the main thread. */
object AiBrain {
    fun history(chat: List<Pair<String, String>>): List<ConvoMemory.Turn> {
        val out = ArrayList<ConvoMemory.Turn>(); var u: String? = null
        for ((w, t) in chat.takeLast(16)) { if (w == "you") u = t else if (u != null) { out.add(ConvoMemory.Turn(u, t, 0L)); u = null } }
        return out.takeLast(6)
    }
    fun reply(ai: AiCreator.Ai, text: String, chat: List<Pair<String, String>>, key: String = Prefs.apiKey, models: List<String> = Gemini.CHAT_MODELS,
              post: (String, JSONObject) -> String = { url, body -> Net.postJson(url, body, mapOf("x-goog-api-key" to key), timeoutMs = 45_000) }): String {
        if (key.isBlank()) throw NetError(-1, "no key")
        val profile = if (ai.sharedMemory) try { McuStore.profile().promptLine(System.currentTimeMillis()) } catch (_: Exception) { "" } else ""
        val system = AiCreator.systemPrompt(ai, try { Prefs.userName } catch (_: Exception) { "" }, profile)
        var last: NetError? = null; var quota = false
        for (m in models.distinct()) {
            try {
                val resp = post("https://generativelanguage.googleapis.com/v1beta/models/$m:generateContent", Gemini.chatBody(system, history(chat), text, m, false, true))
                val t = JSONObject(resp).optJSONArray("candidates")?.optJSONObject(0)?.optJSONObject("content")?.optJSONArray("parts")
                    ?.let { p -> (0 until p.length()).joinToString("") { p.optJSONObject(it)?.optString("text") ?: "" } }?.trim() ?: ""
                if (t.isNotBlank()) return t
                last = NetError(0, "empty")
            } catch (e: NetError) {
                last = e
                if (e.code == 401 || e.code == 403 || GeminiErr.isBadKey(e.code, e.message)) throw NetError(401, "bad key")
                if (e.code == 429) quota = true
            }
        }
        if (quota) throw NetError(429, last?.message ?: "quota")
        throw last ?: NetError(0, "failed")
    }
}

/** Voice / chat hooks (called from Assistant.handleText before the MCU router). Every call is safe if a store is not ready. */
object AiHooks {
    private val main = Handler(Looper.getMainLooper())
    private fun open(ctx: Context, c: Class<*>, extra: (Intent) -> Unit = {}) { try { ctx.startActivity(Intent(ctx, c).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).also(extra)) } catch (_: Exception) {} }

    /** True when it took the text. */
    fun handle(ctx: Context, text: String): Boolean {
        AiStore.init(ctx); StudioStore.init(ctx)
        val named = PersonaRouter.explicit(text)
        val addressed = named?.first ?: Prefs.persona
        val list = AiStore.all()
        // 1. custom AI creation ("EDITH, ek AI bana jiska naam ROCKY ho, gym trainer, Hindi mein bole") — EDITH's (coding owner's) job
        if (AiCreator.isCreate(text)) {
            val owner = RoleBook.owner(RoleBook.Cat.CODING, McuStore.roles) ?: Persona.EDITH
            val d = AiCreator.parseCreate(text)
            val work = {
                Persona.route(owner)
                if (d == null) { Assistant.say("Bilkul! AI ka naam kya rakhein? Form khol rahi hoon — naam, kaam aur awaaz bhar do."); open(ctx, AiFormActivity::class.java) { it.putExtra("draft_text", text) } }
                else {
                    val ai = AiCreator.fromDraft(d, AiStore.newId(), System.currentTimeMillis(), list.size)
                    val err = AiStore.save(ai)
                    if (err != null) Assistant.say(err)
                    else {
                        McuStore.log(owner, "nayi AI banayi: ${ai.name} (${ai.role})")
                        Assistant.say("${ai.name} ready hai ${ai.emoji} Kaam: ${ai.role}, bhasha: ${ai.language}. Bolo \"${ai.name}, ...\" ya \"${ai.name} se baat karo\". Form mein awaaz aur rules badal sakte ho.")
                        open(ctx, AiFormActivity::class.java) { it.putExtra("id", ai.id) }
                    }
                }
            }
            if (McuStore.strict && McuStyle.display(addressed) != McuStyle.display(owner)) { Assistant.say(McuStyle.line(addressed, McuStyle.Ev.HANDOFF_OUT, McuStyle.display(owner))) { work() } } else work()
            return true
        }
        if (Regex("(?i)^(?:(?:edith|jarvis|friday)[ ,]+)?(?:ai creator|meri ai|meri custom ai|custom ai|apni ai|my ai)(?: kholo| dikhao| list)?$").matches(text.trim())) { open(ctx, AiCreatorActivity::class.java); return true }
        // 2. sticky chat start / stop
        AiCreator.startChat(text, list)?.let { ai -> AiStore.active = ai.id; speak(ai, ai.greeting); McuStore.log(Persona.EDITH, "${ai.name} se baat shuru"); return true }
        val act = AiStore.activeAi()
        if (act != null && named == null && AiCreator.isStop(text)) { AiStore.active = ""; speak(act, if (act.language == "English") "Bye! Call me anytime." else "Theek hai, bye! Jab chahiye \"${act.name}\" bol dena."); return true }
        // 3. called by name, or the active one (only when he did not name JARVIS/FRIDAY/EDITH)
        val phoneJob: (String) -> Boolean = { t -> try { CommandParser.parse(t).let { c -> c !is Cmd.Ai && c !is Cmd.Type && c !is Cmd.Empty } } catch (_: Exception) { false } }
        val afterWake = text.trim().replace(Regex("^(?i)(?:(?:hey|ok|oye)\\s+)?(?:jarvis|friday|edith)[\\s,:!.-]+"), "")   // "Friday, ROCKY se poocho …"
        val hit = AiCreator.addressed(text, list, phoneJob) ?: (if (afterWake != text.trim()) AiCreator.addressed(afterWake, list, phoneJob) else null)
            ?: if (named == null && act != null) act to text else null
        if (hit != null) { ask(ctx, hit.first, hit.second); return true }
        // 4. FRIDAY Creator Studio voice commands
        return studio(ctx, text, named?.first)
    }

    private fun speak(ai: AiCreator.Ai, line: String, then: (() -> Unit)? = null) {
        Assistant.say(line, ai.name, ai.voice, then)
    }

    /** Ask [ai]; out-of-scope requests are handed off visibly to the MCU owner (his strict-roles rule applies to custom AIs too). */
    fun ask(ctx: Context, ai: AiCreator.Ai, body: String, onReply: ((String) -> Unit)? = null, speakOut: Boolean = true) {
        val cmd = try { CommandParser.parse(body) } catch (_: Exception) { Cmd.Ai(body) }
        val cat = try { RoleBook.categorize(body, cmd) } catch (_: Exception) { RoleBook.Cat.GENERAL }
        val phoneJob = cmd !is Cmd.Ai && cmd !is Cmd.Type && cat != RoleBook.Cat.CHAT
        if (phoneJob || !AiCreator.inScope(ai, body, cat)) {
            val owner = RoleBook.owner(if (cat == RoleBook.Cat.CHAT) RoleBook.Cat.GENERAL else cat, McuStore.roles) ?: Persona.JARVIS
            val line = AiCreator.handoffLine(ai, owner)
            AiStore.addChat(ai.id, "you", body); AiStore.addChat(ai.id, "ai", line)
            onReply?.invoke(line)
            Assistant.addLog("SYS", "🔀 ${ai.name} → ${McuStyle.display(owner)} (custom AI ka kaam nahi)")
            speak(ai, line) {
                AiStore.active = ""; Persona.route(owner); McuStore.handoffNote = "${ai.name} (custom AI) ne ye kaam ${McuStyle.display(owner)} ko diya: \"${body.take(140)}\""
                if (!(try { McuHooks.handle(ctx, body) } catch (_: Exception) { false }) && !PowerPack.tryRoute(body)) Actions.execute(cmd, body)
            }
            return
        }
        AiStore.addChat(ai.id, "you", body)
        Assistant.addLog("SYS", "🧪 ${ai.name} soch ${if (ai.female) "rahi" else "raha"} hai…")
        if (speakOut) Assistant.markThinking()
        thread(name = "custom-ai") {
            val ans = try { AiBrain.reply(ai, body, AiStore.chat(ai.id).dropLast(1)) } catch (e: NetError) { AiCreator.offlineLine(ai, GeminiErr.hinglish(e)) } catch (e: Exception) { AiCreator.offlineLine(ai, "internet check karo") }
            AiStore.addChat(ai.id, "ai", ans)
            main.post { onReply?.invoke(ans); if (speakOut) speak(ai, ans) }
        }
    }

    // ------------------------------------------------------------------ FRIDAY Creator Studio commands (CONTENT owner)
    private fun studio(ctx: Context, text: String, named: String?): Boolean {
        val op = StudioCommands.match(text) ?: return false
        val owner = RoleBook.owner(RoleBook.Cat.CONTENT, McuStore.roles) ?: Persona.FRIDAY
        val addressed = named ?: Prefs.persona
        val work = {
            Persona.route(owner)
            McuStore.log(owner, "Creator Studio: ${text.take(60)}")
            when (op) {
                is StudioCommands.Op.Home -> open(ctx, FridayStudioActivity::class.java)
                is StudioCommands.Op.Calendar -> open(ctx, ContentCalendarActivity::class.java)
                is StudioCommands.Op.Pack -> { open(ctx, VideoPackActivity::class.java) { it.putExtra("topic", op.topic) }; if (op.topic.isNotBlank()) Assistant.say(McuStyle.line(owner, McuStyle.Ev.DONE) + " \"${op.topic}\" ka video pack ready, screen pe dekho.") }
                is StudioCommands.Op.Insta -> { open(ctx, InstaPackActivity::class.java) { it.putExtra("topic", op.topic); it.putExtra("carousel", op.carousel && op.topic.isNotBlank()) }
                    Assistant.say(if (op.topic.isBlank()) "Topic likho, carousel turant banati hoon." else if (op.carousel) "\"${op.topic}\" ka carousel ban raha hai — slides Gallery mein save hongi, share button screen pe." else "\"${op.topic}\" ka Insta pack + carousel ready.") }
                is StudioCommands.Op.Trends -> {   // v1.59 trend radar
                    Assistant.say(McuStyle.line(owner, McuStyle.Ev.LISTEN) + " Coding aur AI ke trends dekh rahi hoon…")
                    thread(name = "trend-radar") {
                        val r = try { TrendNet.items(ctx) } catch (_: Exception) { null }
                        main.post { Assistant.say(TrendRadar.spoken(r?.items ?: emptyList())); open(ctx, FridayStudioActivity::class.java) { it.putExtra("section", "trends") } }
                    }
                }
                is StudioCommands.Op.Reply -> { open(ctx, CommentReplyActivity::class.java) { it.putExtra("comment", op.comment) }; Assistant.say(if (op.comment.isBlank()) "Comment paste karo, 3 reply drafts deti hoon." else "3 reply drafts screen pe hain.") }
                is StudioCommands.Op.Ideas -> {
                    Assistant.say(McuStyle.line(owner, McuStyle.Ev.LISTEN) + " Ideas dhoondh rahi hoon…")
                    thread(name = "studio-ideas") {
                        val reel = try { ReelIdeaNet.today(ctx) } catch (_: Exception) { emptyList() }   // v1.59 idea engine: 5 reel ideas (hook + angle)
                        val ideas = if (reel.isNotEmpty()) emptyList() else try { StudioNet.ideas(ctx).first } catch (_: Exception) { StudioIdeas.ideas(emptyList(), emptyList()) }
                        main.post { Assistant.say(if (reel.isNotEmpty()) ReelIdeas.spoken(reel) else McuStyle.line(owner, McuStyle.Ev.TIP, ideas.take(3).joinToString(" · ") { it.topic })); open(ctx, FridayStudioActivity::class.java) }
                    }
                }
            }
        }
        if (McuStore.strict && McuStyle.display(addressed) != McuStyle.display(owner)) Assistant.say(McuStyle.line(addressed, McuStyle.Ev.HANDOFF_OUT, McuStyle.display(owner))) { work() } else work()
        return true
    }
}
