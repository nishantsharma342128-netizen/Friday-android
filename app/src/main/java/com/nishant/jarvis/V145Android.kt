package com.nishant.jarvis

import android.app.Activity
import android.app.AlarmManager
import android.app.AlertDialog
import android.app.KeyguardManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.role.RoleManager
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.BroadcastReceiver
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.text.InputType
import android.widget.EditText
import android.widget.RemoteViews
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.Executors

/**
 * v1.45 "Hands-free core" — the app side: runs any registry tool (headless where possible, spoken + shown in the HUD/chat),
 * policy (Haan/Nahi, lock screen, never-auto), chains with data passing, AI tool calls through every provider, reminders, notes,
 * clipboard/share, and the no-UI entry points (tile/shortcut trampoline, widget, notification typing, default-assistant card).
 */
object HandsFree {
    private val bg = Executors.newSingleThreadExecutor { r -> Thread(r, "hands-free").apply { isDaemon = true } }
    /** Tests: fixed lock state / AI decision / no real speech. */
    @Volatile var lockOverride: Boolean? = null
    @Volatile var aiOverride: ((String, String) -> HfBrain.Decision?)? = null
    @Volatile var syncForTests = false
    /** A phrase JARVIS itself is running through the old chain: BrainEngine must not send it back to the AI tools (no loops). */
    @Volatile var noAiFor: String? = null
    /** Steps the old chain already confirms itself (call / WhatsApp have their own Haan/Nahi; posting/mail/Tab need his tap anyway). */
    val SELF_CONFIRMS = setOf("call", "wa_message", "wa_call", "post_schedule", "mail_compose", "tab_build", "share_text")
    @Volatile var pendingUnlock: (() -> Unit)? = null
    @Volatile private var pendingUnlockAt = 0L
    @Volatile var lastPick: List<Track> = emptyList()

    private fun later(r: () -> Unit) { if (syncForTests) r() else bg.execute { try { r() } catch (e: Throwable) { Err.log("HandsFree", e) } } }
    private fun ui(r: () -> Unit) { if (syncForTests) r() else Assistant.post(r) }
    private fun who() = try { Persona.name } catch (_: Throwable) { "Karen" }

    /** Shows [text] in the chat/HUD, speaks [spoken], keeps it as the last result. */
    fun show(tool: String, text: String, spoken: String = SpeakShort.of(text), data: Map<String, String> = emptyMap()): HfResults.R {
        val r = HfResults.R(tool, text, data)
        HfResults.add(r)
        ui { try { Assistant.addLog(who(), text); Assistant.say(J1Voice.spoken(spoken), log = false) } catch (e: Throwable) { Err.log("HandsFree", e) }; try { J1Card.onResult(r) } catch (e: Throwable) { Err.log("HandsFree", e) } }
        HfNotif.answered(text)
        return r
    }
    private fun sys(s: String) = ui { try { Assistant.addLog("SYS", s) } catch (e: Throwable) { Err.log("HandsFree", e) } }

    fun locked(ctx: Context): Boolean = lockOverride ?: try { (ctx.getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager).isKeyguardLocked } catch (_: Throwable) { false }
    fun source(): String = try { ActionTrigger.now().source.name.lowercase() } catch (_: Throwable) { "voice" }
    private fun lockRule(ctx: Context) = ctx.getSharedPreferences("hands_free", Context.MODE_PRIVATE).getBoolean("lock_rule", true)

    // ------------------------------------------------------------------ entry from Assistant.handleText (main thread)
    fun handle(ctx: Context, text: String): Boolean {
        if (text == noAiFor) return false
        val plan = try { HfChain.offlinePlan(text) { HfRouter.route(it) } } catch (_: Throwable) { null }
        if (plan != null) { try { Assistant.routeStage = "chain"; Assistant.trace("2 route", "offline chain") } catch (e: Throwable) { Err.log("HandsFree", e) }; runChain(ctx, plan, text); return true }
        // v1.61.3 (audit row 63, his "do action ek sath nahi ho raha"): a sentence the chain splitter breaks into 2+ steps is NOT one tool —
        // leave it to the chain / team plan (was: "instagram kholo aur screenshot lo" ran only the screenshot). Same check as PersonaGate.check.
        if (multiStep(text)) return false
        val r = try { HfRouter.native(HfText.strip(text), text) } catch (_: Throwable) { null }
            ?: typedFallback(text) ?: return false
        val t = HfTools.byId(r.tool) ?: return false
        try { Assistant.routeStage = "tool ${t.id}"; Assistant.trace("2 route", "tool ${t.id} · via ${r.via}") } catch (e: Throwable) { Err.log("HandsFree", e) }   // v1.49.2 trace
        run(ctx, t, r.args, text)
        return true
    }

    fun multiStep(text: String): Boolean = try { (MultiStep.split(text) { t -> PersonaRouter.chainParse(t) { CommandParser.parse(it) } }?.size ?: 0) >= 2 } catch (_: Throwable) { false }

    /** Typos / phrasings the old parsers miss ("mumy ko cal kar do", "2 minut ka timar laga") — only when the old chain would not take the words. */
    private fun typedFallback(text: String): HfRouter.Route? {
        val r = try { HfRouter.route(text) } catch (_: Throwable) { null } ?: return null
        if (r.via != "typed" && !r.via.contains("typo")) return null
        val old = try { HfRouter.legacy(text)?.tool } catch (_: Throwable) { return null }
        return r.takeIf { it.tool != old }          // the old chain already does the same thing → let it
    }

    /** One tool with the policy in front (Haan/Nahi, unlock first, never-auto). */
    fun run(ctx: Context, t: HfTools.T, args0: Map<String, String>, heard: String, confirmed: Boolean = false, done: ((HfResults.R?) -> Unit)? = null) {
        // v1.71: an AI-chosen builder tool runs only on a clear creation ask; a need without a verb gets one Haan/Nahi; open / search /
        // question words go back to the normal chain without AI tools (never the builder)
        if (!confirmed && t.id in BuildIntent.BUILDER_TOOLS && BuildIntent.mentionsObject(heard)) when (BuildIntent.classify(heard)) {
            BuildIntent.V.NOT_CREATE -> { legacy(ctx, heard); done?.invoke(null); return }
            BuildIntent.V.AMBIGUOUS -> { ui { try { Assistant.ask(BuildIntent.CONFIRM_Q) { a -> if (BuildIntent.answer(a) == true) run(ctx, t, args0, heard, true, done) else { BuildIntent.bypassOnce(heard); show("policy", "Theek hai, builder nahi khola."); done?.invoke(null) } } } catch (e: Throwable) { Err.log("HandsFree", e) } }; return }
            BuildIntent.V.CREATE -> {}
        }
        RouteProbe.hit("tool", t.id)   // v1.62 replay probe
        // v1.54: an AI-brain / tool call is done by the tool's OWNER persona (PersonaOwner map) — handoff line, its voice, its HUD
        PersonaGate.ensureTool(t.id, heard) { runOwned(ctx, t, args0, heard, confirmed, done) }
    }
    private fun runOwned(ctx: Context, t: HfTools.T, args0: Map<String, String>, heard: String, confirmed: Boolean, done: ((HfResults.R?) -> Unit)?) {
        val (args, _) = HfTools.validate(t, args0)
        val v = HfPolicy.verdict(t, args, HfPolicy.Ctx(locked(ctx), source(), lockRule(ctx)), heard)
        when {
            v == HfPolicy.Verdict.REFUSE -> { show("policy", "🔒 Paise, password ya security wale kaam main khud nahi karta, Boss. Ye apne haath se karo."); done?.invoke(null) }
            v == HfPolicy.Verdict.UNLOCK_FIRST -> {
                pendingUnlock = { run(ctx, t, args, heard, confirmed, done) }; pendingUnlockAt = System.currentTimeMillis()
                show("policy", "🔐 Pehle phone unlock karo — phir \"${t.title.replace(Regex("^\\S+\\s"), "")}\" khud kar dunga.")
            }
            v == HfPolicy.Verdict.CONFIRM && !confirmed && t.id !in SELF_CONFIRMS -> ui {
                // v1.53: one short Haan / Nahi (+ "Hamesha" remembers this type) — RiskPolicy decided this one is big enough to ask
                RiskAsk.ask(HfPolicy.ask(t, args).removeSuffix(" Haan ya nahi."), RiskPolicy.forTool(t.id, t.risk, args, heard),
                    yes = { later { done?.invoke(exec(ctx, t, args, heard)) } },
                    no = { show("policy", "Theek hai, nahi kiya."); done?.invoke(null) })
            }
            else -> later { val r = exec(ctx, t, args, heard); done?.invoke(r) }
        }
    }

    /** USER_PRESENT (phone unlocked) → the step that waited for it, if < 2 min old. */
    fun onUnlocked() { val p = pendingUnlock ?: return; pendingUnlock = null; if (System.currentTimeMillis() - pendingUnlockAt < 120_000L) p() }

    /** Runs one tool (background thread for natives). Returns what it produced (for chains). */
    fun exec(ctx: Context, t: HfTools.T, args: Map<String, String>, heard: String): HfResults.R? {
        val kind = t.exec.substringBefore(':'); val what = t.exec.substringAfter(':')
        sys("🛠️ ${t.title}")
        return when (kind) {
            "n" -> try { native(ctx, what, args, heard) } catch (e: Throwable) { show(t.id, "❌ ${t.title}: abhi nahi ho paya (${e.message?.take(60)})") }
            "tb" -> { ui { try { ToolExec.run(ctx, ToolRouter.Call(what, args, "v1.45", heard)) } catch (e: Throwable) { Err.log("HandsFree", e) } }; HfResults.R(t.id, t.title).also { HfResults.add(it) } }
            "open" -> { ui { HomeRegistry.byId(what)?.let { HomeNav.open(ctx, it) } ?: legacy(ctx, heard) }; HfResults.R(t.id, t.title) }
            else -> {
                val tpl = what
                val phrase = when {
                    args.containsKey("_phrase") -> args["_phrase"]!!
                    !tpl.contains('{') -> tpl                                      // fixed phrase the old chain knows ("battery kitni hai")
                    args.keys.none { !it.startsWith("_") } && heard.isNotBlank() -> heard
                    else -> HfTools.fill(t, args).ifBlank { heard }
                }
                legacy(ctx, phrase, t.id != "set_language"); HfResults.R(t.id, phrase) }
        }
    }
    /** Through the old command chain exactly as if he had said it (no AI tools for this phrase → no loop). */
    fun legacy(ctx: Context, phrase: String, langDone: Boolean = true) { noAiFor = phrase; ui { try { Assistant.handleText(phrase, fromVoice = false, source = ActionTrigger.now().source, langDone = langDone) } catch (e: Throwable) { Err.log("HandsFree", e) } } }

    // ------------------------------------------------------------------ chains
    fun runChain(ctx: Context, steps: List<HfChain.Step>, heard: String) {
        RouteProbe.hit("chain", steps.joinToString("+") { it.tool })   // v1.62 replay probe
        val tools = steps.mapNotNull { HfTools.byId(it.tool) }
        if (tools.size != steps.size || tools.isEmpty()) { show("chain", "❌ Ye kaam samajh nahi aaya, ek-ek karke bolo."); return }
        val go = { later { chainNow(ctx, steps, tools, heard) } }
        val src = source()
        if (steps.indices.any { i -> HfPolicy.stepAsks(tools[i], steps[i].args, src) }) ui { Assistant.ask(HfPolicy.chainSummary(tools)) { a -> if (HfPolicy.answer(a) == true) go() else show("chain", "Theek hai, kuch nahi kiya.") } }
        else { sys("🔗 " + HfPolicy.chainSummary(tools).substringBefore(" Chalu karun?")); go() }
    }
    private fun chainNow(ctx: Context, steps: List<HfChain.Step>, tools: List<HfTools.T>, heard: String) {
        val done = LinkedHashMap<String, HfResults.R>(); var prev: HfResults.R? = null
        for ((i, s) in steps.withIndex()) {
            val t = tools[i]
            val args = HfChain.resolve(s.args, done, prev)
            val v = HfPolicy.verdict(t, args, HfPolicy.Ctx(locked(ctx), source(), lockRule(ctx)), heard)
            if (v == HfPolicy.Verdict.REFUSE || v == HfPolicy.Verdict.UNLOCK_FIRST) { show("chain", "⏸️ Step ${i + 1} (${t.title}) ruk gaya: " + (if (v == HfPolicy.Verdict.REFUSE) "ye main khud nahi karta." else "pehle phone unlock karo.")); return }
            sys("▶️ ${i + 1}/${steps.size} ${t.title}")
            ui { PersonaGate.stepTo(t.id) }   // v1.54: each step is done by its owner (silent switch; voice + HUD follow)
            val r = exec(ctx, t, args, s.text.ifBlank { heard })
            if (r == null || r.text.startsWith("❌")) { show("chain", "❌ Step ${i + 1} (${t.title}) nahi hua, isliye aage nahi badha."); return }
            done[s.id] = r; prev = r
            if (!t.exec.startsWith("n:") && i < steps.size - 1 && !syncForTests) Thread.sleep(1500)
        }
        sys("✅ ${steps.size}/${steps.size} kaam ho gaye")
    }

    // ------------------------------------------------------------------ AI on every provider
    fun slots(ctx: Context): List<FreeAi.Slot> = try { AiBrainRuntime.slots(ctx, FreeAi.Role.CHAT) } catch (_: Throwable) { emptyList() }
    fun decideAi(ctx: Context, q: String, persona: String): HfBrain.Decision? {
        aiOverride?.let { return it(q, persona) }
        val s = try { AiBrainRuntime.slots(ctx, FreeAi.Role.CHAT, GroqRoute.allowFor(q)) } catch (_: Throwable) { emptyList() }   // v0.9.4: Groq not picked for plain chat
        if (s.isEmpty()) return null
        val off = try { HfRouter.route(q)?.tool } catch (_: Throwable) { null }
        val tools = HfPrefilter.pick(q, 12, off)
        HfBrainStore.load(ctx)
        return try { HfBrain.decide(AiBrainRuntime.http, s, q, persona, tools, HfResults.last()) } catch (_: Throwable) { null } finally { HfBrainStore.save(ctx) }
    }
    /** The AI chose: run its call(s) (one → policy; several → chain), or speak its answer. */
    fun runDecision(ctx: Context, d: HfBrain.Decision, heard: String) {
        if (d.calls.isEmpty()) { d.say?.let { show("chat", it) }; return }
        sys("🔀 ${d.provName} ne chuna: " + d.calls.joinToString(" → ") { HfTools.byId(it.tool)?.title ?: it.tool })
        if (d.calls.size == 1 && d.calls[0].args.values.none { it.contains("{{") }) { val c = d.calls[0]; run(ctx, HfTools.byId(c.tool)!!, c.args, heard) }
        else runChain(ctx, HfChain.fromCalls(d.calls).map { it.copy(text = heard) }, heard)
    }
    /** Plain chat with no Gemini key: the free router (Groq / OpenRouter / Mistral / …). */
    fun freeChat(ctx: Context, system: String, user: String): Pair<String, String>? {
        if (slots(ctx).isEmpty()) return null
        return try { val a = AiBrainRuntime.call(ctx, FreeAi.Role.CHAT, system, user, 900); a.text.trim() to a.by() } catch (_: Throwable) { null }
    }

    // ------------------------------------------------------------------ native tools (blocking; called on the hands-free thread)
    fun native(ctx: Context, name: String, a: Map<String, String>, heard: String): HfResults.R = when (name) {
        "remind_at" -> HfReminders.addFromWords(ctx, a["time"].orEmpty().ifBlank { heard }, a["text"].orEmpty(), a["repeat"])
        "reminders_list" -> show("reminders_list", HfReminders.listText(ctx))
        "reminder_cancel" -> show("reminder_cancel", HfReminders.cancel(ctx, a["which"].orEmpty().ifBlank { heard }))
        "note_save" -> HfNotes.add(ctx, a["text"].orEmpty().ifBlank { HfRouter.native(HfText.strip(heard), heard)?.args?.get("text").orEmpty() }).let { n -> show("note_save", "📝 Note save: \"$n\"", "Note kar liya.", mapOf("text" to n)) }
        "notes_list" -> HfNotes.all(ctx).let { l -> show("notes_list", if (l.isEmpty()) "📝 Abhi koi note nahi. Bolo: \"note karo kal doodh lana hai\"" else "📝 Tumhare notes:\n" + l.takeLast(10).reversed().mapIndexed { i, n -> "${i + 1}. $n" }.joinToString("\n"), if (l.isEmpty()) "Abhi koi note nahi hai." else "${l.size} notes hain. Sabse naya: ${l.last()}") }
        "clipboard_copy" -> { val txt = a["text"].orEmpty().ifBlank { HfResults.last()?.let { it.data["title"] ?: it.text }.orEmpty() }
            if (txt.isBlank()) show("clipboard_copy", "📋 Copy karne ko kuch nahi mila — pehle kuch dhundo ya bolo kya copy karun.")
            else { copy(ctx, txt); show("clipboard_copy", "📋 Copy ho gaya: ${txt.take(140)}", "Copy kar diya.", mapOf("text" to txt, "title" to txt)) } }
        "clipboard_read" -> { val c = readClip(ctx); show("clipboard_read", if (c.isBlank()) "📋 Clipboard khaali hai (ya Android ne background mein padhne nahi diya — Karen khula ho tab bolo)." else "📋 Copied: $c", if (c.isBlank()) "Clipboard khaali hai." else c.take(200), mapOf("text" to c)) }
        "share_text" -> { val txt = a["text"].orEmpty().ifBlank { HfResults.all().lastOrNull { it.tool !in setOf("policy", "share_text", "chain") }?.let { shareable(it) }.orEmpty() }
            if (txt.isBlank()) show("share_text", "📤 Share karne ko abhi kuch nahi hai. Pehle kuch puchho, phir bolo \"ye share karo\".") else { share(ctx, txt, a["app"]); show("share_text", "📤 Share khol diya — app chuno.", "Share khol diya.", mapOf("text" to txt)) } }
        "last_result" -> { val l = HfResults.all().lastOrNull { it.tool !in setOf("last_result", "policy") }
            if (l == null) show("last_result", "🔁 Abhi tak koi jawab nahi diya.") else show("last_result", l.text, SpeakShort.of(l.text), l.data) }
        "translate" -> translate(ctx, a["text"].orEmpty().ifBlank { heard }, a["lang"].orEmpty())
        "youtube_search" -> ytSearch(ctx, a["query"].orEmpty().ifBlank { HfRouter.ytQuery(HfText.strip(heard)) }, a["count"]?.toIntOrNull() ?: 3)
        "video_pack" -> { val topic = a["topic"].orEmpty().ifBlank { HfRouter.packTopic(HfText.strip(heard)) }.ifBlank { "mera video" }
            val p = StudioPacks.videoPack(topic, StudioChannels.DEFAULTS.first()); val all = p.allText(true); copy(ctx, all)
            show("video_pack", "🧾 Video pack: $topic\n\n" + all + "\n\n📋 Poora pack copy ho gaya.", "Title: ${p.titles.first()}. Hook: ${p.hook}. Poora pack copy kar diya.", mapOf("title" to p.titles.first(), "text" to all)) }
        "insta_pack" -> { val topic = a["topic"].orEmpty().ifBlank { HfRouter.packTopic(HfText.strip(heard)) }.ifBlank { "meri post" }
            val p = StudioPacks.instaPack(topic, StudioChannels.DEFAULTS.firstOrNull { it.platform == StudioChannels.Platform.INSTAGRAM } ?: StudioChannels.DEFAULTS.first()); val all = p.allText(); copy(ctx, all)
            show("insta_pack", "📸 Insta pack: $topic\n\n" + all + "\n\n📋 Copy ho gaya.", "Caption: ${p.caption.take(140)}. Poora pack copy kar diya.", mapOf("title" to p.caption.take(80), "text" to all)) }
        "post_queue" -> { val txt = try { PostScheduler.summary(ctx) } catch (_: Throwable) { "" }; show("post_queue", txt.ifBlank { "🗓️ Queue khaali hai." }) }
        "code_snippet" -> snippet(ctx, a["query"].orEmpty().ifBlank { heard }, a["lang"], a["action"], heard)
        "app_mix" -> mix(ctx, a["blocks"].orEmpty().ifBlank { heard }, a["stack"], a["name"])
        "default_assistant" -> { ui { HfReady.openAssistantSettings(ctx) }
            show("default_assistant", "🟣 Settings khol raha hoon: Digital assistant app → Karen chuno. Fayda: bina app khole home button lamba dabao / kone se swipe karo, aur phone restart ya Samsung ke band karne ke baad bhi \"Karen\" sunna khud chalu ho jayega.", "Digital assistant mein Karen chuno. Phir bina app khole kaam hoga.") }
        "chat" -> { val q = a["query"].orEmpty().ifBlank { heard }; noAiFor = q; ui { BrainEngine.ask(ctx, q) }; HfResults.R("chat", q) }
        else -> V146.native(ctx, name, a, heard) ?: show(name, "❌ $name abhi nahi")
    }

    fun copy(ctx: Context, text: String) = ui { try { (ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("Karen", text)) } catch (e: Throwable) { Err.log("HandsFree", e) } }
    private fun readClip(ctx: Context): String = try { (ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).primaryClip?.getItemAt(0)?.coerceToText(ctx)?.toString().orEmpty() } catch (_: Throwable) { "" }
    /** What "ye share karo" sends: the content, not JARVIS's sentence about it (copied text, first search hit + link, pack text …). */
    fun shareable(r: HfResults.R): String = r.data["text"]?.takeIf { it.isNotBlank() }
        ?: r.data["url"]?.takeIf { it.isNotBlank() }?.let { u -> (r.data["title"]?.let { "$it\n" } ?: "") + u }
        ?: r.text.replace(Regex("^\\S+ [^:\\n]{0,40}: "), "").trim()
    fun share(ctx: Context, text: String, app: String?) = ui {
        val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
        if (app != null && Regex("(?i)whats").containsMatchIn(app)) send.setPackage("com.whatsapp")
        val ch = Intent.createChooser(send, "Karen — share").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try { ctx.startActivity(ch) } catch (_: Throwable) { try { ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), "Share").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (e: Throwable) { Err.log("HandsFree", e) } }
        // Android blocks screens from the background unless the HUD is on screen → also a tap-able notification
        HfNotif.post(ctx, 31, "📤 Share karo", text.take(120), PendingIntent.getActivity(ctx, 31, ch, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
    }

    private fun translate(ctx: Context, text0: String, lang0: String): HfResults.R {
        val lang = lang0.ifBlank { Regex("(?i)\\b(english|angrezi|hindi|tamil|telugu|marathi|bengali|bangla|gujarati|punjabi|kannada|malayalam|urdu|spanish|french|german|japanese|chinese|korean|arabic|russian|nepali)\\b").find(text0)?.value ?: "English" }
        val text = text0.replace(Regex("(?i)\\b(?:translate|anuvad|anuvaad)\\b.*?\\b(?:karo|kar do|kardo)\\b"), "").replace(Regex("(?i)\\b(?:ko|ka|ki|ke)?\\s*$lang\\s*(?:mein|me|main|mai)?\\s*(?:translate|anuvad)?\\s*(?:karo|kar do|kya hoga|kya kehte hain|kaise bolte hain|batao|bolo)?\\s*$"), "").trim().ifBlank { text0 }
        val sys = "Translate the user's text into $lang. Reply with ONLY the translation in the native script, then a new line with its pronunciation in Roman letters if the script is not Latin."
        val ans = try { if (Prefs.apiKey.isNotBlank()) Gemini.chat(text, sys, emptyList(), false, BrainEngine.meter).text.trim() else null } catch (_: Throwable) { null }
            ?: freeChat(ctx, sys, text)?.first
        return if (ans.isNullOrBlank()) show("translate", "🌐 Translate ke liye AI chahiye (Gemini ya Groq key, AI Brain mein). Bina key ke abhi nahi ho paya.")
        else show("translate", "🌐 $lang: $ans", ans.lineSequence().first(), mapOf("text" to ans.lineSequence().first(), "title" to ans.lineSequence().first()))
    }

    @Volatile var ytFetch: ((String) -> String?)? = null
    private fun ytSearch(ctx: Context, q: String, n: Int): HfResults.R {
        if (q.isBlank()) return show("youtube_search", "🔎 Kya dhundun YouTube pe? Bolo: \"YouTube pe python tutorial dhundo\".")
        val html = (ytFetch ?: { u -> try { Net.getUa(u, ToolExec.UA) } catch (_: Throwable) { null } })("https://www.youtube.com/results?search_query=" + java.net.URLEncoder.encode(q, "UTF-8"))
        val list = html?.let { MusicParse.webResults(it) }.orEmpty().filter { it.id.isNotBlank() }.take(n.coerceIn(1, 5))
        if (list.isEmpty()) return show("youtube_search", "🔎 YouTube pe \"$q\" ka kuch nahi mila (net check karo).")
        lastPick = list
        val items = JSONArray().apply { list.forEach { put(JSONObject().put("title", it.title).put("url", "https://youtu.be/" + it.id).put("channel", it.artist)) } }
        val txt = "🔎 YouTube: $q\n" + list.mapIndexed { i, t -> "${i + 1}. ${t.title}" + (if (t.artist.isNotBlank()) " — ${t.artist}" else "") + "\n   https://youtu.be/${t.id}" }.joinToString("\n") +
            "\n\nBolo: \"pehla chalao\" / \"doosra copy karo\" / \"teesra share karo\""
        val r = show("youtube_search", txt, "Mile: " + list.mapIndexed { i, t -> "${i + 1}. ${t.title.take(60)}" }.joinToString(". ") + ". Kaunsa?",
            mapOf("title" to list[0].title, "url" to "https://youtu.be/" + list[0].id, "channel" to list[0].artist, "items" to items.toString(), "count" to list.size.toString()))
        ui { Assistant.pendingFollowUp = { ans -> pick(ctx, ans) } }
        return r
    }
    /** v1.61.3 (audit §0.3): the ORDINAL must lead the answer ("doosra chalao", "2", "second wala") — "torch on kar do" / "whatsapp khol do" is not item 2. Pure. */
    fun pickIndex(t0: String): Int {
        val t = t0.lowercase().trim().replace(Regex("^(?:(?:ok|haan|han|acha|achha|jarvis|bhai)\\s+)+"), "")
        return when {
            Regex("^(?:pehla|pehle|pahla|pahila|first|1|1st|one|number 1|no 1)(?:\\s|$)").containsMatchIn(t) -> 0
            Regex("^(?:doosra|dusra|doosre|dusre|second|2|2nd|two|number 2|no 2)(?:\\s|$)").containsMatchIn(t) -> 1
            Regex("^(?:teesra|tisra|teesre|third|3|3rd|teen|three|number 3|no 3)(?:\\s|$)").containsMatchIn(t) -> 2
            else -> -1
        }
    }
    /** "pehla chalao" / "doosra copy karo" / "teesra share karo" after a YouTube list. */
    fun pick(ctx: Context, ans: String) {
        val t = HfText.norm(ans)
        val i = pickIndex(t)
        val tr = lastPick.getOrNull(i)
        if (tr == null) { Assistant.handleText(ans, fromVoice = true); return }
        val url = "https://youtu.be/" + tr.id
        HfResults.add(HfResults.R("youtube_search", tr.title, mapOf("title" to tr.title, "url" to url, "channel" to tr.artist)))
        when {
            Regex("\\bcopy\\b").containsMatchIn(t) -> later { native(ctx, "clipboard_copy", mapOf("text" to tr.title + " " + url), ans) }
            Regex("\\bshare\\b").containsMatchIn(t) -> later { native(ctx, "share_text", mapOf("text" to tr.title + " " + url), ans) }
            else -> { try { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (e: Throwable) { Err.log("HandsFree", e) }; Assistant.say("Chala raha hoon: ${tr.title.take(60)}") }
        }
    }

    private fun snippet(ctx: Context, q0: String, lang0: String?, action0: String?, heard: String): HfResults.R {
        val all = MixerAssets.snippets(ctx)
        val t = HfText.norm(q0)
        val lang = lang0 ?: Regex("\\b(java|kotlin|compose|xml)\\b").find(t)?.value
        val q = t.replace(Regex("\\b(?:java|kotlin|compose|xml|jetpack|mein|me|ka|ki|ke|code|snippet|do|de|dikhao|copy|karo|batao|chahiye|bhejo|daalo|daal|project|app|library|edith|ek|mujhe|likh)\\b"), " ").replace(Regex("\\s+"), " ").trim()
        val hit = CodeLib.search(all, q, lang).firstOrNull() ?: CodeLib.search(all, q).firstOrNull()
            ?: return show("code_snippet", "📚 \"$q\" ka snippet library mein nahi mila. Bolo jaise: \"Kotlin mein toast ka code\", \"recyclerview ka code\".")
        val code = MixerAssets.code(ctx, hit)
        val add = action0 == "add_to_project" || Regex("\\b(?:project|app) (?:mein|me|mai) (?:daal|daalo|add|jodo)").containsMatchIn(HfText.norm(heard))
        if (add) {
            val p = ForgeStore.current(ctx) ?: return show("code_snippet", "📚 ${hit.title}: pehle koi app banao (App Builder / Mixer), phir \"project mein daalo\" bolo.")
            val (np, msg) = CodeLib.addTo(p, hit, code, System.currentTimeMillis())
            if (np != null) ForgeStore.save(ctx, np)
            return show("code_snippet", "📚 $msg", msg, mapOf("title" to hit.title, "code" to code))
        }
        copy(ctx, code)
        return show("code_snippet", "📚 ${hit.title} (${CodeLib.langLabel(hit.lang)})\n${hit.hi}\n\n$code\n\n📋 Code copy ho gaya. \"Project mein daalo\" bolo to app mein jod dungi.",
            "${hit.title}: ${hit.hi}. Code copy kar diya.", mapOf("title" to hit.title, "code" to code, "text" to code))
    }

    private fun mix(ctx: Context, words: String, stack0: String?, name0: String?): HfResults.R {
        val blocks = MixerAssets.blocks(ctx)
        val ids = Mixer.parse(words, blocks).toMutableSet()
        if (ids.none { id -> blocks.any { it.id == id && it.screen } }) ids.addAll(listOf("notes", "timer", "settings"))
        val st = stack0?.let { s -> Mixer.STACKS.firstOrNull { it.id == s.lowercase() } } ?: Stacks.spoken(words)?.takeIf { it != Stacks.AUTO }?.let { AppStack.of(it) } ?: AppStack.JAVA_XML
        val name = name0?.takeIf { it.isNotBlank() } ?: Mixer.defaultName(ids, blocks)
        val (p, msg) = MixerAssets.make(ctx, Mixer.Choice(name, st, Mixer.COLORS[0], ids), deliver = false)
        val open = PendingIntent.getActivity(ctx, 41, Intent(ctx, AppForgeActivity::class.java).putExtra(AppForgeActivity.EXTRA_ACTION, AppForgeActivity.ACT_PROJECTS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        HfNotif.post(ctx, 41, "🧩 \"$name\" app ready", "${ids.size} features · ${st.label}. Tap → CodeAssist mein bhejo", open)
        return show("app_mix", "🧩 $msg\n\n📲 Notification se kholo, ya bolo \"app codeassist mein bhejo\".", "$name app bina AI ke ready hai, ${ids.size} features ke saath. Notification se CodeAssist mein bhejo.", mapOf("project" to p.name, "title" to p.name))
    }
}

/** Persisted "this provider/model can't do tools" answers. */
object HfBrainStore {
    fun load(ctx: Context) { try { ctx.getSharedPreferences("hands_free", Context.MODE_PRIVATE).getStringSet("json_only", emptySet())?.let { HfBrain.jsonOnly.addAll(it) } } catch (e: Throwable) { Err.log("HandsFree", e) } }
    fun save(ctx: Context) { try { ctx.getSharedPreferences("hands_free", Context.MODE_PRIVATE).edit().putStringSet("json_only", HashSet(HfBrain.jsonOnly)).apply() } catch (e: Throwable) { Err.log("HandsFree", e) } }
}

// ===================================================================== reminders by voice
object HfReminders {
    data class Rem(val id: Int, val at: Long, val text: String, val repeat: String)
    private fun sp(ctx: Context) = ctx.getSharedPreferences("hands_free", Context.MODE_PRIVATE)
    @Volatile var clock: () -> Long = { System.currentTimeMillis() }
    fun all(ctx: Context): List<Rem> = try { JSONArray(sp(ctx).getString("reminders", "[]")).let { a -> (0 until a.length()).map { a.getJSONObject(it).let { o -> Rem(o.getInt("id"), o.getLong("at"), o.getString("text"), o.optString("repeat", "none")) } } } } catch (_: Throwable) { emptyList() }
    private fun save(ctx: Context, l: List<Rem>) = sp(ctx).edit().putString("reminders", JSONArray().apply { l.forEach { put(JSONObject().put("id", it.id).put("at", it.at).put("text", it.text).put("repeat", it.repeat)) } }.toString()).apply()

    fun addFromWords(ctx: Context, words: String, text0: String, repeat0: String?): HfResults.R {
        val now = clock()
        val w = HfWhen.parse(words, now)
        val text = text0.ifBlank { HfWhen.what(words) }
        if (w == null) {
            Assistant.post { Assistant.ask("Kab yaad dilaun? Jaise \"6 baje\" ya \"10 minute baad\".") { ans -> HandsFree.run(ctx, HfTools.byId("remind_at")!!, mapOf("time" to ans, "text" to text), ans) } }
            return HfResults.R("remind_at", "⏰ Kab?")
        }
        val rep = repeat0?.takeIf { it != "none" && it.isNotBlank() } ?: w.repeat
        val r = add(ctx, w.at, text, rep)
        return HandsFree.show("remind_at", "⏰ Reminder lag gaya: ${w.spoken} — \"$text\"" + (if (rep != "none") " (${if (rep == "daily") "roz" else "har hafte"})" else ""),
            "Theek hai, ${w.spoken} yaad dila dunga: $text.", mapOf("when" to w.spoken, "text" to text, "id" to r.id.toString()))
    }
    fun add(ctx: Context, at: Long, text: String, repeat: String): Rem {
        val l = all(ctx).toMutableList(); val id = (l.maxOfOrNull { it.id } ?: 900) + 1
        val r = Rem(id, at, text, repeat); l.add(r); save(ctx, l); schedule(ctx, r); return r
    }
    fun listText(ctx: Context): String {
        val l = all(ctx).sortedBy { it.at }; val now = clock()
        return if (l.isEmpty()) "⏰ Koi reminder nahi laga. Bolo: \"6 baje yaad dilana mummy ko call karna hai\""
        else "⏰ Tumhare reminders:\n" + l.mapIndexed { i, r -> "${i + 1}. ${HfWhen.spoken(r.at, now, r.repeat)} — ${r.text}" }.joinToString("\n")
    }
    fun cancel(ctx: Context, words: String): String {
        val l = all(ctx); if (l.isEmpty()) return "⏰ Koi reminder laga hi nahi hai."
        val t = HfText.norm(words)
        val gone = if (Regex("\\b(?:saare|sare|sab|all|sabhi)\\b").containsMatchIn(t)) l else {
            val words2 = HfText.tokens(t).filter { it.length > 2 && it !in setOf("reminder", "reminders", "cancel", "hatao", "wala", "wali", "delete", "band", "karo", "mitao") }
            l.filter { r -> words2.any { r.text.lowercase().contains(it) } }.ifEmpty { listOf(l.maxBy { it.id }) }
        }
        gone.forEach { unschedule(ctx, it.id) }
        save(ctx, l.filter { r -> gone.none { it.id == r.id } })
        return "🗑️ Hata diya: " + gone.joinToString(", ") { "\"${it.text}\"" }
    }
    private fun pi(ctx: Context, id: Int): PendingIntent = PendingIntent.getBroadcast(ctx, id, Intent(ctx, HfReminderReceiver::class.java).setAction("com.nishant.jarvis.HF_REMIND").putExtra("id", id), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    fun schedule(ctx: Context, r: Rem) {
        val am = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        try { if (Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms()) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, r.at, pi(ctx, r.id)) else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, r.at, pi(ctx, r.id)) }
        catch (_: Throwable) { try { am.set(AlarmManager.RTC_WAKEUP, r.at, pi(ctx, r.id)) } catch (e: Throwable) { Err.log("HandsFree", e) } }
    }
    fun unschedule(ctx: Context, id: Int) { try { (ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager).cancel(pi(ctx, id)) } catch (e: Throwable) { Err.log("HandsFree", e) } }
    fun rescheduleAll(ctx: Context) { val now = clock(); all(ctx).forEach { if (it.at > now || it.repeat != "none") schedule(ctx, if (it.at > now) it else it.copy(at = next(it, now))) } }
    fun next(r: Rem, now: Long): Long { if (r.repeat == "yearly") return J1Memory.nextYearlyFrom(r.at, now); var t = r.at; val step = if (r.repeat == "weekly") 7 * 86_400_000L else 86_400_000L; while (t <= now) t += step; return t }
    /** Fired: notification (+ spoken when JARVIS is up), repeat re-armed, one-shot removed. */
    fun fire(ctx: Context, id: Int) {
        val l = all(ctx); val r = l.firstOrNull { it.id == id } ?: return
        val snooze = PendingIntent.getBroadcast(ctx, 7000 + id, Intent(ctx, HfReminderReceiver::class.java).setAction("com.nishant.jarvis.HF_SNOOZE").putExtra("id", id).putExtra("text", r.text), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        try {
            val nm = ctx.getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(NotificationChannel("jarvis_remind", "Karen reminders", NotificationManager.IMPORTANCE_HIGH))
            nm.notify(5000 + id, Notification.Builder(ctx, "jarvis_remind").setSmallIcon(R.drawable.ic_stat_jarvis).setContentTitle("⏰ Yaad hai? ${r.text}").setContentText("Karen reminder")
                .setVisibility(Notification.VISIBILITY_PUBLIC).setCategory(Notification.CATEGORY_REMINDER).setAutoCancel(true)
                .addAction(Notification.Action.Builder(null, "⏰ 10 min baad", snooze).build()).build())
        } catch (e: Throwable) { Err.log("HandsFree", e) }
        try { Assistant.say("Boss, yaad dila raha hoon: ${r.text}") } catch (e: Throwable) { Err.log("HandsFree", e) }
        if (r.repeat != "none") { val n = r.copy(at = next(r, clock())); save(ctx, l.map { if (it.id == id) n else it }); schedule(ctx, n) } else save(ctx, l.filter { it.id != id })
    }
    fun snooze(ctx: Context, id: Int, text: String? = null) {
        val t = text ?: "Reminder"; add(ctx, clock() + 10 * 60_000L, t, "none")
        try { ctx.getSystemService(NotificationManager::class.java).cancel(5000 + id) } catch (e: Throwable) { Err.log("HandsFree", e) }
    }
}

class HfReminderReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, i: Intent) {
        try { Prefs.init(ctx.applicationContext) } catch (e: Throwable) { Err.log("HandsFree", e) }
        when (i.action) {
            "com.nishant.jarvis.HF_REMIND" -> HfReminders.fire(ctx, i.getIntExtra("id", -1))
            "com.nishant.jarvis.HF_SNOOZE" -> HfReminders.snooze(ctx, i.getIntExtra("id", -1), i.getStringExtra("text"))
            Intent.ACTION_BOOT_COMPLETED, "android.intent.action.MY_PACKAGE_REPLACED" -> HfReminders.rescheduleAll(ctx)
            Intent.ACTION_USER_PRESENT -> HandsFree.onUnlocked()
        }
    }
}

object HfNotes {
    private fun sp(ctx: Context) = ctx.getSharedPreferences("hands_free", Context.MODE_PRIVATE)
    fun all(ctx: Context): List<String> = try { JSONArray(sp(ctx).getString("notes", "[]")).let { a -> (0 until a.length()).map { a.getString(it) } } } catch (_: Throwable) { emptyList() }
    fun add(ctx: Context, text: String): String { val n = text.trim().ifBlank { "(khaali note)" }; sp(ctx).edit().putString("notes", JSONArray(all(ctx) + n).toString()).apply(); return n }
}

// ===================================================================== notifications (answers, typing from the notification)
object HfNotif {
    const val KEY_TEXT = "hf_text"
    @Volatile var awaitingAt = 0L
    @Volatile var appCtx: Context? = null
    fun post(ctx: Context, id: Int, title: String, text: String, pi: PendingIntent?) {
        try {
            val nm = ctx.getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(NotificationChannel("jarvis_hf", "Karen answers", NotificationManager.IMPORTANCE_DEFAULT))
            nm.notify(id, Notification.Builder(ctx, "jarvis_hf").setSmallIcon(R.drawable.ic_stat_jarvis).setContentTitle(title).setContentText(text)
                .setStyle(Notification.BigTextStyle().bigText(text)).setAutoCancel(true).apply { if (pi != null) setContentIntent(pi) }.build())
        } catch (e: Throwable) { Err.log("HandsFree", e) }
    }
    /** Typed from the notification ("⌨️ Likho"): run it headless; the next answer updates the notification. */
    fun typed(ctx: Context, text: String) {
        appCtx = ctx.applicationContext; awaitingAt = System.currentTimeMillis()
        post(ctx, 32, "⌨️ $text", "Karen soch raha hai…", null)
        Assistant.handleText(text, fromVoice = false, source = ActionSource.TYPED)
    }
    /** Hook from Assistant logs: the first JARVIS/FRIDAY/EDITH line after a typed command becomes the notification text. */
    fun onLog(who: String, text: String) { if (who != "SYS" && who != "YOU") answered(text) }
    fun answered(text: String) {
        val c = appCtx ?: return
        if (System.currentTimeMillis() - awaitingAt > 90_000L) return
        awaitingAt = 0L
        post(c, 32, "🤖 Karen", text.take(1500), PendingIntent.getActivity(c, 32, Intent(c, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_IMMUTABLE))
    }
}

// ===================================================================== hands-free readiness (Self-check) + default assistant
object HfReady {
    data class Check(val id: String, val title: String, val ok: Boolean, val why: String, val fix: String)
    /** Pure: the score (0-100) from the checks. */
    fun score(c: List<Check>): Int = if (c.isEmpty()) 0 else (c.count { it.ok } * 100 + c.size / 2) / c.size
    @Volatile var override: List<Check>? = null
    fun assistantHeld(ctx: Context): Boolean = try { if (Build.VERSION.SDK_INT >= 29) ctx.getSystemService(RoleManager::class.java).isRoleHeld(RoleManager.ROLE_ASSISTANT) else false } catch (_: Throwable) { false }
    fun checks(ctx: Context): List<Check> = override ?: listOf(
        Check("assistant", "Default assistant = Karen", assistantHeld(ctx), "Home button lamba dabao / kone se swipe → Karen, bina app khole. Phone restart ya Samsung band kare to bhi wake word khud wapas chalu.", "Set karo"),
        Check("mic", "Mic permission", Assistant.hasMic(), "Bolke kaam ke liye zaroori", "Allow"),
        Check("overlay", "Screen ke upar dikhna (HUD)", Settings.canDrawOverlays(ctx), "Jawab bina app khole screen pe; Android 15+ background mein screen kholne ke liye bhi chahiye", "Allow"),
        Check("a11y", "Accessibility (WhatsApp/YouTube chalana)", try { JarvisAccessibilityService.instance != null } catch (_: Throwable) { false }, "Message bhejna, tap, scroll, screen padhna", "On karo"),
        Check("battery", "Battery: Unrestricted", try { (ctx.getSystemService(Context.POWER_SERVICE) as PowerManager).isIgnoringBatteryOptimizations(ctx.packageName) } catch (_: Throwable) { false }, "Samsung Karen ko band na kare (Never sleeping apps mein bhi daalo)", "Fix"),
        Check("service", "Karen sun raha hai (service)", JarvisService.running, "\"Karen\" bolne pe jaagna", "Start"),
        Check("ai", "AI tools (koi bhi free key)", Prefs.apiKey.isNotBlank() || HandsFree.slots(ctx).isNotEmpty(), "Mushkil baatein AI se: Gemini ya Groq/OpenRouter ki free key (AI Brain)", "Key daalo"))
    fun openAssistantSettings(ctx: Context) {
        val tries = listOf(Intent(Settings.ACTION_VOICE_INPUT_SETTINGS), Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS), Intent(Settings.ACTION_SETTINGS))
        for (i in tries) try { ctx.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); return } catch (e: Throwable) { Err.log("HandsFree", e) }
    }
    fun fix(a: Activity, id: String) {
        try { when (id) {
            "assistant" -> openAssistantSettings(a)
            "mic" -> a.requestPermissions(arrayOf(android.Manifest.permission.RECORD_AUDIO), 121)
            "overlay" -> a.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + a.packageName)))
            "a11y" -> a.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            "battery" -> a.startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:" + a.packageName)))
            "service" -> JarvisService.start(a)
            "ai" -> a.startActivity(Intent(a, SettingsActivity::class.java))
        } } catch (_: Throwable) { try { a.startActivity(Perms.appDetails(a)) } catch (e: Throwable) { Err.log("HandsFree", e) } }
    }
    /** Self-check rows (optional: they never turn the old "sab theek" summary red). */
    fun items(ctx: Context): List<SelfCheck.Item> { val c = checks(ctx); val s = score(c)
        return listOf(SelfCheck.Item("🎙️ Hands-free ($s%)", "Hands-free readiness: $s% (${c.count { it.ok }}/${c.size})", s == 100, "Jitna zyada %, utna kam app kholna padega", optional = true)) +
            c.map { k -> SelfCheck.Item("🎙️ Hands-free ($s%)", k.title, k.ok, k.why, k.fix, optional = true, fix = { a -> fix(a, k.id) }) } }
}

// ===================================================================== entry points without the app UI
/** Tile / launcher shortcut / widget mic: no screen of its own — wakes the HUD listener and finishes at once. */
class HfListenActivity : Activity() {
    companion object { const val ACTION_LAST = "com.nishant.jarvis.HF_LAST"; const val ACTION_TYPE = "com.nishant.jarvis.HF_TYPE"
        @Volatile var lastStarted: String? = null }
    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        try { Prefs.init(applicationContext) } catch (e: Throwable) { Err.log("HandsFree", e) }
        when (intent?.action) {
            ACTION_LAST -> { lastStarted = "last"; HandsFree.native(this, "last_result", emptyMap(), "") }
            ACTION_TYPE -> { lastStarted = "type"; startActivity(Intent(this, HfTypeActivity::class.java)) }
            else -> {
                lastStarted = "listen"
                val ok = Settings.canDrawOverlays(this) && Assistant.hasMic()
                if (ok) try { if (!JarvisService.running) JarvisService.start(this); startForegroundService(Intent(this, JarvisService::class.java).setAction(JarvisService.ACTION_LISTEN)) } catch (_: Throwable) { fallback() }
                else fallback()
            }
        }
        finish()
    }
    private fun fallback() { try { startActivity(Intent(this, MainActivity::class.java).setAction(MainActivity.ACTION_LISTEN).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (e: Throwable) { Err.log("HandsFree", e) } }
}

/** "⌨️ Command likho" — a small box over whatever is on screen; the answer is spoken + shown in the HUD/notification. */
class HfTypeActivity : Activity() {
    var dialog: AlertDialog? = null
    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        val input = EditText(this).apply { hint = "jaise: 6 baje yaad dilana, torch on, youtube pe lofi dhundo"; inputType = InputType.TYPE_CLASS_TEXT; tag = "hf_type_input" }
        dialog = AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert).setTitle("⌨️ Karen ko likho").setView(input)
            .setPositiveButton("Bhejo") { _, _ -> val t = input.text.toString().trim(); if (t.isNotBlank()) HfNotif.typed(this, t); finish() }
            .setNegativeButton("Cancel") { _, _ -> finish() }.setOnCancelListener { finish() }.show()
    }
}

/**
 * Home-screen widget (v1.45 4x1, v1.72 advanced): mic → [KarenWidgetVoiceActivity] (small card, answers here, never the full app),
 * configurable quick buttons, last answer + mausam/news line, per-widget transparency / theme / corners / text size
 * ([KarenWidgetConfigActivity], long-press → Settings). Resizable: 1 row ↔ 4x2+ (layout picked from the launcher's size options).
 */
open class HfWidget : AppWidgetProvider() {
    companion object {
        const val ACTION_TEXT = "com.nishant.jarvis.HF_TEXT"
        /** The default quick buttons (label to command); he can pick others in the widget settings. */
        val CHIPS: List<Pair<String, String>> get() = KarenWidgetCore.DEFAULT_QUICK.mapNotNull { KarenWidgetCore.quick(it) }.map { it.label to it.command }
        fun views(ctx: Context, mini: Boolean, widgetId: Int = 0, minW: Int = 0, minH: Int = 0): RemoteViews = KarenWidgetViews.build(ctx, widgetId, mini, minW, minH)
        fun render(ctx: Context, mgr: AppWidgetManager, id: Int, mini: Boolean) {
            try {
                val o = try { mgr.getAppWidgetOptions(id) } catch (_: Throwable) { null }
                mgr.updateAppWidget(id, views(ctx, mini, id, o?.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH) ?: 0, o?.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT) ?: 0))
            } catch (e: Throwable) { Err.log("HandsFree", e) }
        }
        /** Re-draws every placed Karen widget (new answer, new settings). */
        fun updateAll(ctx: Context) {
            try {
                val mgr = AppWidgetManager.getInstance(ctx) ?: return
                for (id in mgr.getAppWidgetIds(ComponentName(ctx, HfWidget::class.java))) render(ctx, mgr, id, false)
                for (id in mgr.getAppWidgetIds(ComponentName(ctx, HfWidgetMini::class.java))) render(ctx, mgr, id, true)
            } catch (e: Throwable) { Err.log("HandsFree", e) }
        }
    }
    open val mini = false
    override fun onUpdate(ctx: Context, mgr: AppWidgetManager, ids: IntArray) { for (id in ids) render(ctx, mgr, id, mini) }
    override fun onAppWidgetOptionsChanged(ctx: Context, mgr: AppWidgetManager, id: Int, newOptions: Bundle?) { render(ctx, mgr, id, mini) }
    override fun onDeleted(ctx: Context, ids: IntArray) { for (id in ids) KarenWidgetPrefs.delete(ctx, id) }
}
class HfWidgetMini : HfWidget() { override val mini = true }

/** Wires the v1.45 brain into the old chat path (only in the app; unit tests keep v1.28 behaviour unless they install it). */
object HfHooks {
    @Volatile private var done = false
    /** Unit tests (Robolectric) keep the v1.28 brain unless a test asks for v1.45 with force = true (BrainEngine's hooks are global). */
    fun install(ctx: Context, force: Boolean = false) {
        if (!force && Build.FINGERPRINT == "robolectric") return
        if (done) return; done = true
        val app = ctx.applicationContext
        HfNotif.appCtx = app
        if (BrainEngine.hfTools == null) BrainEngine.hfTools = { q, p -> HandsFree.decideAi(app, q, p) }
        BrainEngine.groqFirst = { GroqBrain.on(app) }   // v1.57: Groq key saved → Groq is the brain, Gemini text only the fallback
        if (BrainEngine.freeChat == null) BrainEngine.freeChat = { q, extra ->
            val who = try { Persona.name } catch (_: Throwable) { "Karen" }
            HandsFree.freeChat(app, "You are $who, Nishant's friendly phone assistant. Reply in short natural Hinglish (Roman script), 1-4 sentences, no markdown tables. Be honest when you don't know today's live facts. ${HonestGuard.RULE}\n$extra", q)
        }
    }
    fun uninstall() { done = false; BrainEngine.hfTools = null; BrainEngine.freeChat = null }
}
