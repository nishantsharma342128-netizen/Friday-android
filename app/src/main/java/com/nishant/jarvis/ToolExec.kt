package com.nishant.jarvis

import android.content.Context
import android.content.Intent

/** v1.28: runs a [ToolRouter.Call] — new live tools directly, old features through the exact command they always used. */
object ToolExec {
    const val UA = "Mozilla/5.0 (Linux; Android 14; SM-M065F) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/129.0 Mobile Safari/537.36"
    /** Browser-like GET for public pages/feeds (some sites serve a stub to unknown agents). */
    fun get(url: String): String = Net.getUa(url, UA)

    @Volatile var last: ToolRouter.Call? = null
    /** v1.28: the last link he shared/pasted — "isse reference le ke edit kar" without pasting it again (30 min). */
    @Volatile var lastUrl: String? = null
    @Volatile var lastUrlAt = 0L
    fun recentUrl(now: Long = System.currentTimeMillis()) = lastUrl?.takeIf { now - lastUrlAt < 30 * 60_000L }
    private fun who() = try { Persona.name } catch (_: Throwable) { "Friday" }
    private fun show(text: String, spoken: String) { Assistant.addLog(who(), text); Assistant.say(spoken, log = false) }

    /** Assistant.handleText hook (before the home registry). True = handled. */
    fun handle(ctx: Context, text: String): Boolean {
        val call = try {
            ToolRouter.early(text, ToolRouter.Ctx(designOpen = DesignActivity.open() != null, editorOpen = Assistant.editorTarget != null || Assistant.edithTarget != null || Assistant.sceneTarget != null, persona = Prefs.persona, lastUrl = recentUrl(), browserOpen = BrowserActivity.current != null, docOpen = DocChatActivity.current != null))
        } catch (_: Exception) { null } ?: return false
        run(ctx, call)
        return true
    }

    fun run(ctx: Context, call: ToolRouter.Call) {
        RouteProbe.hit("tool", call.tool)   // v1.62 replay probe
        if (IshaToolRegistry.has(call.tool)) { IshaToolBackend.run(ctx, call); return }   // v2.4: JARVIS-parity tools (registry)
        // v1.54: the tool's owner runs it (its voice + colour) — PersonaOwner map, never refused
        PersonaGate.ensureTool(call.tool, call.text) { runOwned(ctx, call) }
    }
    private fun runOwned(ctx: Context, call: ToolRouter.Call) {
        last = call
        val tool = ToolBook.byId(call.tool)
        val cur = try { Prefs.persona } catch (_: Throwable) { Persona.JARVIS }
        if (tool != null && tool.persona != cur && PersonaOwner.target(call.tool, cur, PersonaGate.strict(), PersonaGate.allot()) != null) Assistant.addLog("SYS", "🔀 ${McuStyle.display(cur)} → ${tool.title} (${McuStyle.display(tool.persona)} ka tool)")
        when (call.tool) {
            "cricket_score" -> bg("Score la raha hoon…") { val r = CricketLive.fetch(call.arg("query").ifBlank { call.text }, ::get); show(r.text, r.spoken) }
            "news" -> bg(null) {
                val hindi = try { Prefs.replyStyle == "hindi" } catch (_: Throwable) { false }
                val r = NewsLive.fetch(call.arg("topic").ifBlank { null }, hindi, ::get); show(r.text, r.spoken)
            }
            "rates" -> Actions.execute(Cmd.Rates(call.arg("query").ifBlank { call.text }), call.text)
            "weather" -> Actions.execute(Cmd.Weather(call.arg("city").ifBlank { null }), call.text)
            "trip" -> Actions.execute(Cmd.Trip(call.arg("query").ifBlank { call.text }), call.text)
            "phone_command", "music", "scene3d", "image", "radar" -> legacy(ctx, call.arg("query").ifBlank { call.arg("name") }.ifBlank { call.text })
            "open_screen" -> legacy(ctx, call.arg("name") + " khol")
            "wake_test" -> { ctx.startActivity(Intent(ctx, WakeTestActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); Assistant.say("Wake test khol raha hoon. \"Friday\" bolke dekho, har baar dikhega kyun jaga.") }
            "video_pack" -> {
                val topic = call.arg("topic")
                ctx.startActivity(Intent(ctx, VideoPackActivity::class.java).putExtra("topic", topic).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                Assistant.say(if (topic.isNotBlank()) "\"$topic\" ka title, description aur hashtags wala video pack khol rahi hoon, Boss." else "Video pack khol rahi hoon, Boss — topic likho, title aur hashtags ban jayenge.")
            }
            "post_schedule" -> postSchedule(ctx, call)
            "post_queue" -> {
                val txt = PostScheduler.summary(ctx); val n = PostScheduler.store(ctx).upcoming().size
                show(txt, if (n == 0) "Queue khaali hai, Boss. Bolo: kal 6 baje ye video Instagram pe daal." else "Queue mein $n post hain, screen pe dikha rahi hoon.")
                try { ctx.startActivity(Intent(ctx, PostSchedulerActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (_: Exception) {}
            }
            "autopilot" -> autopilot(ctx, call)
            "lost_phone", "remote", "self_check", "auto_edit", "edit_anything", "comment_reply", "content_calendar" -> legacy(ctx, tool?.phrase ?: call.text)
            "design_picker" -> designPicker(ctx)
            "design" -> design(ctx, call.arg("idea").ifBlank { call.text }, call.text)
            "edith_code" -> Actions.execute(Cmd.Edith(call.arg("request").ifBlank { call.text }), call.text)
            "link_summary", "link_points", "link_caption", "link_script", "link_reference" -> link(ctx, call)
            "pdf_chat" -> pdfChat(ctx, call)
            "code_studio" -> codeStudio(ctx, call)
            "site_publish" -> publish(ctx)
            "browser" -> { open(ctx, Intent(ctx, BrowserActivity::class.java).apply { call.arg("url").takeIf { it.isNotBlank() }?.let { putExtra(BrowserActivity.EXTRA_URL, it) } }); Assistant.say("Friday Browser khol raha hoon. Bolo kya dhoondhna hai.") }
            "browser_agent" -> { val t = call.arg("task").ifBlank { call.text }
                open(ctx, Intent(ctx, BrowserActivity::class.java).putExtra(BrowserActivity.EXTRA_TASK, t))
                val g = BrowserAgent.parseGoal(t); Assistant.say(if (BrowserAgent.isSearchTask(g)) "${g.site!!.label} pe ${g.query} dhoondh raha hoon" + (g.max?.let { ", $it rupaye ke andar" } ?: "") + ". Har step screen pe dikhega." else "Browser mein kar raha hoon, har step dikhega. Kharidne se pehle aapse puchunga.") }
            "wallpaper", "live_wallpaper", "wallpaper_3d", "wallpaper_undo" -> wallpaper(ctx, call)
            "telegram" -> open(ctx, Intent(ctx, TelegramActivity::class.java)).also { Assistant.say(if (TgVault.has(ctx)) "Telegram bot ki screen khol raha hoon." else "Telegram bot setup khol raha hoon. BotFather se token lo, 2 minute ka kaam hai, steps screen pe hain.") }
            "page_summary" -> { if (BrowserActivity.current != null) BrowserActivity.current?.summary() else { open(ctx, Intent(ctx, BrowserActivity::class.java).putExtra(BrowserActivity.EXTRA_ACTION, "summary")) }; Assistant.say("Page padh raha hoon.", log = false) }
            else -> legacy(ctx, call.text)
        }
    }

    // ---------------------------------------------------------------- v1.31 wallpaper
    private fun wallpaper(ctx: Context, call: ToolRouter.Call) {
        val cmd = WallCmd.parse(call.text) ?: when (call.tool) {
            "live_wallpaper" -> WallCmd.Cmd.Live(call.arg("style"))
            "wallpaper_3d" -> WallCmd.Cmd.ThreeD(call.arg("style").ifBlank { "parallax" }, call.arg("prompt").takeIf { it.isNotBlank() }?.let { WallPrompt.build(it) })
            "wallpaper_undo" -> WallCmd.Cmd.Previous
            else -> if (call.arg("ready").isNotBlank()) WallCmd.Cmd.Ready(call.arg("ready").lowercase().let { r -> ReadyCats.of(r)?.id ?: ReadyCats.fromWords(r)?.id ?: ReadyCats.TRENDING }, ReadyTarget.parse(call.arg("target")))
                else if (call.arg("open") == "1") WallCmd.Cmd.Open else WallCmd.Cmd.Generate(WallPrompt.build(call.arg("prompt").ifBlank { call.text }).let { s ->
                s.copy(target = s.target ?: when (call.arg("target").lowercase()) { "home", "1" -> WallTarget.HOME; "lock", "2" -> WallTarget.LOCK; "both", "3" -> WallTarget.BOTH; else -> null }) })
        }
        WallExec.run(ctx, cmd) { Assistant.say(it) }
    }

    // ---------------------------------------------------------------- v1.30
    private fun open(ctx: Context, i: Intent) { try { ctx.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)) } catch (_: Exception) {} }
    private fun pdfChat(ctx: Context, call: ToolRouter.Call) {
        val url = call.arg("url"); val q = call.arg("question")
        if (url.isNotBlank()) { open(ctx, Intent(ctx, BrowserActivity::class.java).putExtra(BrowserActivity.EXTRA_URL, url).putExtra(BrowserActivity.EXTRA_ACTION, "pdf")); Assistant.say("PDF khol raha hoon, phir sawaal poochho."); return }
        if (call.arg("from") == "browser") { BrowserActivity.current?.pageChat(); return }
        val docs = DocStore.list(ctx)
        val last = DocStore.last(ctx).takeIf { id -> docs.any { it.id == id } }
        val i = Intent(ctx, DocChatActivity::class.java)
        if (last != null && q.isNotBlank()) i.putExtra(DocChatActivity.EXTRA_DOC, last).putExtra(DocChatActivity.EXTRA_Q, q)
        open(ctx, i)
        Assistant.say(when { docs.isEmpty() -> "PDF se baat khol raha hoon. PDF chuno, phir kuch bhi poochho, page number ke saath jawab dunga."
            last != null && q.isNotBlank() -> "Aapki PDF mein dekh raha hoon."; else -> "PDF se baat khol raha hoon." })
    }
    private fun codeStudio(ctx: Context, call: ToolRouter.Call) {
        val kind = call.arg("language").ifBlank { CodeLang.detect(call.text) ?: "" }
        val req = call.arg("request").ifBlank { call.text }
        val i = Intent(ctx, CodeStudioActivity::class.java)
        val justOpen = Regex("\\b(?:code studio|coding studio|code editor|compiler|ide)\\b").containsMatchIn(HomeText.norm(req)) && req.split(' ').size <= 4
        if (kind.isNotBlank() && CodeLang.ALL.any { it.id == kind }) i.putExtra(CodeStudioActivity.EXTRA_KIND, kind)
        if (!justOpen) i.putExtra(CodeStudioActivity.EXTRA_ASK, req)
        open(ctx, i)
        val l = CodeLang.byId(kind)
        Assistant.say(if (justOpen || kind.isBlank()) "Code Studio khol rahi hoon, Boss. Language chuno ya bolo kya banana hai." else "${l.label} project bana rahi hoon, Boss." + if (Prefs.apiKey.isBlank()) " Code likhne ke liye apni free Gemini key daalo, tab tak template ready hai." else "")
    }
    private fun publish(ctx: Context) {
        val code = CodeStore.last(ctx)?.takeIf { it.lang.run == CodeLang.Run.WEB }
        val edith = try { EdithStore.all(ctx).firstOrNull { it.files.isNotEmpty() } } catch (_: Exception) { null }
        val pick: Triple<String, Map<String, String>, String>? = listOfNotNull(code?.let { Triple(it.name, it.files, "code:" + it.id) to it.updated }, edith?.let { Triple(it.name, it.files, "edith:" + it.id) to it.updated })
            .maxByOrNull { it.second }?.first
        if (pick == null) { Assistant.say("Abhi koi website project nahi hai. Pehle Friday se website banwao, phir publish bolo."); return }
        SitePublish.canPublish(pick.second)?.let { Assistant.say(it); return }
        Assistant.addLog(McuStyle.display(Persona.EDITH), "🚀 \"${pick.first}\" publish kar rahi hoon — Friday Browser mein Netlify Drop khulega aur link aa jayega.")
        Assistant.say("${pick.first} publish kar rahi hoon. Pehli baar Netlify pe free login karoge to link hamesha live rahega.", log = false)
        SitePublish.start(ctx, pick.first, pick.second, pick.third)
    }

    // ---------------------------------------------------------------- v1.29 FRIDAY Post Scheduler + Auto-Pilot
    private fun postSchedule(ctx: Context, call: ToolRouter.Call) {
        val now = System.currentTimeMillis()
        val whenText = call.arg("when").ifBlank { call.text }
        val plat = call.arg("platform").ifBlank { ToolRouter.platformOf(HomeText.norm(call.text)) }
        val at = PostTime.parse(whenText, now)
        val recent = PostScheduler.recentEdit(ctx, now)
        val open = { extra: String -> try { ctx.startActivity(Intent(ctx, PostSchedulerActivity::class.java).putExtra(PostSchedulerActivity.EXTRA_WHEN, whenText).putExtra(PostSchedulerActivity.EXTRA_PLATFORM, plat)
            .putExtra("useRecent", recent != null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (_: Exception) {}; extra }
        if (at == null || at < now + 30_000L) { val l = open("Time samajh nahi aaya — screen pe time chuno (jaise \"kal 6 baje\")."); show("📤 $l", l); return }
        if (recent == null) {
            val l = open("Kaunsi video? Friday ki koi taaza edit nahi mili. Screen pe video chuno — time (${PostTime.label(at, now)}) aur ${PostPlatform.of(plat).joinToString(" + ") { PostPlatform.label(it) }} maine bhar diya.")
            show("📤 $l", l); return
        }
        bg(null) {
            val f = PostScheduler.importFile(ctx, recent)
            val meta = PostAi.meta(recent.name, "", AutoPilot.config(ctx).hashtags, PostPlatform.of(plat))
            val item = PostScheduler.add(ctx, PostItem(PostScheduler.newId(), f.absolutePath, meta.title, meta.captionFull, "", PostPlatform.of(plat), at, emptyMap(), "voice", "", now, "Friday edit ${PostTime.label(recent.lastModified(), now)}"))
            val where = item.platforms.joinToString(" + ") { PostPlatform.label(it) }
            show("📤 Queue ho gaya: Friday ki aakhri edit → $where, ${PostTime.label(at, now)}.\nTitle: ${item.title}\n(Badalna/hatana ho to \"post queue dikha\")",
                "Ho gaya Boss, ${PostTime.spoken(at, now)} $where pe post karungi. Caption badalna ho to queue screen kholo.")
        }
    }

    private fun autopilot(ctx: Context, call: ToolRouter.Call) {
        val t = HomeText.norm(call.text)
        val approve = when { Regex("\\b(?:pehle mujhe dikha|mujhe dikha|puch ke|pooch ke|approve|mere ok|mera ok)\\b").containsMatchIn(t) -> true; Regex("\\b(?:seedha|sidha|bina puche|direct)\\b").containsMatchIn(t) -> false; else -> null }
        val c = try { AutoPilot.configure(ctx, call.arg("url").ifBlank { call.text }, call.arg("when").ifBlank { call.text }, ToolRouter.platformOf(t), approve) } catch (e: Exception) { show("🤖 ${e.message}", e.message ?: ""); return }
        val line = "🤖 Friday Auto-Pilot ON: roz ${c.timeLabel} → ${c.platforms.joinToString(" + ") { PostPlatform.label(it) }}" + (if (c.approve) " (pehle tujhe dikhaungi, tere 👍 pe post)" else " (seedha post)") + ". Folder check kar rahi hoon…"
        show(line, "Auto-Pilot on, roz ${c.timeLabel} pe. Folder check kar rahi hoon.")
        try { ctx.startActivity(Intent(ctx, AutoPilotActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (_: Exception) {}
        bg(null) {
            val r = try { val files = AutoPilot.list(c); val v = files.filter { it.isVideo }; val nx = DriveFolder.pickNext(files, AutoPilot.done(ctx))
                if (v.isEmpty()) AutoPilotErr.NO_VIDEOS else "✅ Folder mein ${v.size} videos. Pehli: ${nx?.name ?: "—"}" } catch (e: Throwable) { "❌ " + AutoPilotErr.of(e) }
            show(r, if (r.startsWith("✅")) "Folder mil gaya, ${r.substringAfter("mein ").substringBefore(" videos")} videos hain." else r.removePrefix("❌ "))
        }
    }

    private fun bg(wait: String?, work: () -> Unit) {
        Assistant.thinking(true)
        Assistant.io.execute {
            try { work() } catch (e: Exception) { show("❌ Abhi nahi ho paya: ${e.message?.take(80)}", "Abhi nahi ho paya, internet check karo.") }
            finally { Assistant.thinking(false) }
        }
    }

    /** Old features: the same path the old command chain used, minus this tool layer (no loops). */
    fun legacy(ctx: Context, phrase: String) {
        if (try { HomeHooks.handle(ctx, phrase) } catch (_: Exception) { false }) return
        Actions.execute(CommandParser.parse(phrase), phrase)
    }

    private fun design(ctx: Context, idea: String, text: String) {
        // v1.29: a ready template only when the words name it exactly ("robotic hand" is NOT the arm); everything else → EDITH AI / recipe book
        val tpl = DesignAi.templateFor(idea)
        if (tpl != null) { DesignHooks.run(ctx, DesignCmd.Cmd.Create(tpl, if (Regex("\\b(?:arduino|uno)\\b").containsMatchIn(HomeText.norm(text))) "UNO" else null)); return }
        Assistant.addLog(McuStyle.display(Persona.EDITH), "🤖 \"$idea\" design kar rahi hoon…")
        DesignHooks.createIdea(ctx, idea)
    }

    private fun designPicker(ctx: Context, speak: Boolean = true) {
        val list = DesignTemplates.IDS.map { DesignTemplates.build(it) }.map { "${it.emoji} ${it.title}" } + DesignAi.RECIPES.map { "${it.spec.emoji} ${it.spec.title}" }
        Assistant.addLog(McuStyle.display(Persona.EDITH), "🗂️ Saare designs (${list.size}) — screen pe tap karo, ya koi bhi naya idea bolo:\n" + list.joinToString("\n") { "• $it" })
        try { ctx.startActivity(Intent(ctx, DesignActivity::class.java).putExtra(DesignActivity.EXTRA_TAB, "pick").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)) } catch (_: Exception) {}
        if (speak) Assistant.say("Saare designs screen pe hain. Tap karo, ya bolo jo banana hai.", log = false)
    }

    // ---------------------------------------------------------------- Part 5: links
    private fun link(ctx: Context, call: ToolRouter.Call) {
        val url = call.arg("url"); val instr = call.arg("instruction")
        lastUrl = url; lastUrlAt = System.currentTimeMillis()
        bg(null) {
            val tried = ArrayList<String>()
            val m = LinkTools.fetch(url, ::get, tried)
            if (!m.ok) { show("🔗 $url\n❌ ${m.label}. (Try kiya: ${tried.joinToString("; ")})", m.label + ". Isliye main iske baare mein andaza nahi lagaunga."); return@bg }
            Assistant.addLog(who(), LinkTools.header(m))
            if (call.tool == "link_reference") {
                val notes = LinkTools.styleNotes(m.yt, m.segs, m.page)
                RefStore.save(ctx, notes, LinkTools.cutStrengthFor(notes), m.title)
                show("🎬 Reference save ho gaya (Friday ke agle edit pe lagega):\n$notes", "Reference save kar liya. Ab bolo, Friday meri video edit kar, isi style mein karungi.")
                if (Prefs.apiKey.isBlank()) return@bg
            }
            if (call.tool == "link_caption" && Prefs.apiKey.isBlank()) { show("Title: ${m.title}\n${m.body.take(900)}", "Details screen pe hain."); return@bg }
            if (Prefs.apiKey.isBlank()) {
                show("Maine ye padha (${m.label}):\n${m.body.take(700)}\n\nSummary/points ke liye Settings mein apni free Gemini key daalo.", "Link padh liya, details screen pe hain. AI summary ke liye apni free Gemini key daalo.")
                return@bg
            }
            val text = try { Gemini.chat(LinkTools.prompt(call.tool, m, instr), "", emptyList(), false, BrainEngine.meter).text.trim() } catch (e: NetError) { GeminiErr.hinglish(e, BrainEngine.meter.resetIst()) }
            show(text, SpeakShort.of(text))
        }
    }
}

/** v1.28: the last "reference for edit" notes from a link; the FRIDAY editor reads them for 24 h. */
object RefStore {
    private fun sp(ctx: Context) = ctx.getSharedPreferences("jarvis_v128", Context.MODE_PRIVATE)
    fun save(ctx: Context, notes: String, strength: String, title: String) { sp(ctx).edit().putString("ref_notes", notes).putString("ref_strength", strength).putString("ref_title", title).putLong("ref_at", System.currentTimeMillis()).apply() }
    fun fresh(ctx: Context, now: Long = System.currentTimeMillis()): Pair<String, String>? {
        val s = sp(ctx); val at = s.getLong("ref_at", 0L)
        if (at == 0L || now - at > 24 * 3600_000L) return null
        return (s.getString("ref_notes", "") ?: "") to (s.getString("ref_strength", "NORMAL") ?: "NORMAL")
    }
}
