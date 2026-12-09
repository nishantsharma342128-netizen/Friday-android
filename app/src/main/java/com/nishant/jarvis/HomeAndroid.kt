package com.nishant.jarvis

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import java.io.File

/** v1.24: the look (dark/light, accent, text size, animations, per-AI colours), persisted in Prefs as JSON. */
object HomeLook {
    private val listeners = LinkedHashSet<() -> Unit>()
    @Volatile private var cached: ThemeCmd.Look? = null
    var look: ThemeCmd.Look
        get() = cached ?: try { ThemeCmd.Look.fromJson(Prefs.lookJson).also { cached = it } } catch (_: Throwable) { ThemeCmd.Look() }
        set(v) { cached = v; try { Prefs.lookJson = v.toJson().toString() } catch (_: Throwable) {}; listeners.toList().forEach { try { it() } catch (_: Exception) {} } }
    fun reload() { cached = null }
    /** "animations band kar" → false (the orb draws one still frame per change instead of looping). */
    fun animate(): Boolean = try { look.animations } catch (_: Throwable) { true }
    fun on(l: () -> Unit) { listeners.add(l) }
    fun off(l: () -> Unit) { listeners.remove(l) }

    // ---- palette for the new JARVIS home + ⚙️ screen (light mode lives here; older screens keep their dark look)
    val bg get() = if (look.dark) UiKit.BG else 0xFFF3F7F7.toInt()
    val surface get() = if (look.dark) UiKit.SURFACE else 0xFFFFFFFF.toInt()
    val surface2 get() = if (look.dark) UiKit.SURFACE2 else 0xFFE3EEF0.toInt()
    val text get() = if (look.dark) UiKit.TEXT else 0xFF0A343F.toInt()
    val dim get() = if (look.dark) UiKit.DIM else 0xFF4A6B70.toInt()
    val stroke get() = if (look.dark) UiKit.STROKE else 0xFFCFE0E3.toInt()
    val accent get() = look.accent
    val youBubble get() = if (look.dark) 0xFF0E4552.toInt() else 0xFFD6ECEF.toInt()
    fun sp(v: Float) = v * look.textScale
}

/** v1.24: on-device JARVIS chat history (messages + result cards), clearable. File: files/home_chat/chat.json. */
object ChatStore {
    private val main = Handler(Looper.getMainLooper())
    private var file: File? = null
    private var items: List<ChatLog.Item> = emptyList()
    private val listeners = LinkedHashSet<() -> Unit>()
    private val logL: (LogEntry) -> Unit = { e -> add(e.who, e.text, e.time) }

    @Synchronized fun init(ctx: Context) {
        if (file != null) return
        file = File(File(ctx.filesDir, "home_chat").apply { mkdirs() }, "chat.json")
        items = try { ChatLog.decode(file?.takeIf { it.exists() }?.readText()) } catch (_: Exception) { emptyList() }
        try { Assistant.onLog(logL) } catch (_: Throwable) {}
    }
    @Synchronized fun reinit(ctx: Context) { try { Assistant.offLog(logL) } catch (_: Throwable) {}; file = null; items = emptyList(); init(ctx) }
    @Synchronized fun all(): List<ChatLog.Item> = items
    fun on(l: () -> Unit) { listeners.add(l) }
    fun off(l: () -> Unit) { listeners.remove(l) }

    private fun changed() { val f = file; val snap = items
        try { if (f != null) { val tmp = File(f.path + ".tmp"); tmp.writeText(ChatLog.encode(snap)); if (!tmp.renameTo(f)) { f.delete(); tmp.renameTo(f) } } } catch (_: Exception) {}
        main.post { listeners.toList().forEach { try { it() } catch (_: Exception) {} } } }

    fun add(who: String, text: String, time: Long = System.currentTimeMillis()) {
        synchronized(this) { val n = ChatLog.add(items, ChatLog.Item(who, text, time)); if (n === items) return; items = n }
        changed()
    }
    /** A result card (dedup by key). [line] = optional words above it. */
    fun card(c: ChatLog.Card, who: String = "Karen", line: String = "") {
        synchronized(this) { items = ChatLog.upsert(items, c, System.currentTimeMillis(), who, line) }
        changed()
    }
    fun clear() { synchronized(this) { items = emptyList() }; changed() }
    fun lastCard(k: ChatLog.Kind): ChatLog.Card? = synchronized(this) { ChatLog.lastCard(items, k) }
    fun recentKind(): ChatLog.Kind? = synchronized(this) { items.lastOrNull { val k = it.card?.kind; k == ChatLog.Kind.VIDEO || k == ChatLog.Kind.SCENE }?.card?.kind }
}

/** v1.24: places that make results post a card into the JARVIS chat (best effort, never throws). */
object HomeCards {
    fun video(title: String, uriOrPath: String, project: String = "", fromMulti: Boolean = false, who: String = Persona.FRIDAY) = safe {
        ChatStore.card(ChatLog.Card(ChatLog.Kind.VIDEO, "video:$uriOrPath", title.ifBlank { "Nayi video" }, if (fromMulti) "Edit Anything · Movies/Karen" else "Karen edit · Meri Videos",
            uriOrPath, (if (fromMulti) "multi|" else "|") + project), McuStyle.display(who), "Video ready 🎬") }
    fun scene(id: String, name: String, objects: Int) = safe {
        ChatStore.card(ChatLog.Card(ChatLog.Kind.SCENE, "scene:$id", name.ifBlank { "3D scene" }, "$objects cheezein · bolo \"3D scene mein … badal\"", id), "Karen") }
    fun webApp(id: String, name: String) = safe {
        ChatStore.card(ChatLog.Card(ChatLog.Kind.WEBAPP, "web:$id", name.ifBlank { "Web app" }, "Karen ka project · preview + code", id), "Karen") }
    fun pack(topic: String, channel: String) = safe {
        ChatStore.card(ChatLog.Card(ChatLog.Kind.PACK, "pack:${topic.lowercase()}", topic, "Hook, script, titles, tags, thumbnail text", topic, channel), "Karen") }
    fun insta(topic: String) = safe {
        ChatStore.card(ChatLog.Card(ChatLog.Kind.INSTA, "insta:${topic.lowercase()}", topic, "Reel script, caption, hashtags, carousel", topic), "Karen") }
    fun trip(id: String, title: String, sub: String) = safe {
        ChatStore.card(ChatLog.Card(ChatLog.Kind.TRIP, "trip:$id", title, sub, id), "Karen") }
    fun help(text: String, list: List<HomeRegistry.Dest>, line: String) = safe {
        ChatStore.card(ChatLog.Card(ChatLog.Kind.HELP, "help:${System.currentTimeMillis()}", line, "", list.joinToString(",") { it.id }, text), "Karen") }
    private inline fun safe(f: () -> Unit) { try { f() } catch (_: Throwable) {} }
}

/** v1.24 "say JARVIS to activate" ON/OFF (the hotword service). [on] persists in Prefs.serviceWanted (+ Prefs.wakeWord). */
object WakeToggle {
    fun isOn(): Boolean = try { Prefs.serviceWanted && Prefs.wakeWord } catch (_: Throwable) { false }
    /** Returns false when the mic permission is missing (caller asks for it). */
    fun set(ctx: Context, on: Boolean): Boolean {
        if (on) {
            if (!Assistant.hasMic()) return false
            Prefs.wakeWord = true; Prefs.serviceWanted = true
            try { JarvisService.start(ctx) } catch (_: Throwable) {}
            Assistant.addLog("SYS", "✅ \"Karen\" bolke jagana ON")
        } else {
            Prefs.serviceWanted = false
            try { JarvisService.stop(ctx) } catch (_: Throwable) {}
            Prefs.serviceWanted = false
            Assistant.addLog("SYS", "❌ \"Karen\" bolke jagana OFF (mic button se baat karo)")
        }
        return true
    }
}

/** Phone-side persona store for [PersonaSwitch]. */
object PhonePersonaStore : PersonaSwitch.Store {
    override var core: String get() = Prefs.persona; set(v) { Persona.set(v) }
    override var custom: String get() = try { AiStore.active } catch (_: Throwable) { "" }; set(v) { try { AiStore.active = v } catch (_: Throwable) {}; HomeBus.changed() }
}

/** Header refresh when control moves to a custom AI (Persona.listener covers JARVIS/FRIDAY/EDITH). */
object HomeBus {
    private val listeners = LinkedHashSet<() -> Unit>()
    fun on(l: () -> Unit) { listeners.add(l) }
    fun off(l: () -> Unit) { listeners.remove(l) }
    fun changed() { Handler(Looper.getMainLooper()).post { listeners.toList().forEach { try { it() } catch (_: Exception) {} } } }
}

/** v1.33: "Haal hi mein khola" on the home list (feature ids, newest first). */
object HubRecent {
    private const val KEY = "hub_recent"
    fun get(ctx: Context): List<String> = try { FeatureHub.decodeRecent(ctx.getSharedPreferences("jarvis_v133", 0).getString(KEY, "")) } catch (_: Throwable) { emptyList() }
    fun add(ctx: Context, id: String) { try { val l = FeatureHub.pushRecent(get(ctx), id); ctx.getSharedPreferences("jarvis_v133", 0).edit().putString(KEY, FeatureHub.encodeRecent(l)).apply() } catch (_: Throwable) {} }
}

/** v1.24: every registry destination → its screen (one map, tested so no destination is a dead end). */
object HomeNav {
    fun intent(ctx: Context, id: String): Intent? {
        fun i(c: Class<*>) = Intent(ctx, c)
        fun power(s: String) = Intent(ctx, PowerActivity::class.java).putExtra(PowerActivity.EXTRA_SCREEN, s)
        FeatureHub.REDIRECT[id]?.let { return intent(ctx, it) }   // v1.33: superseded screens open the merged one
        return when (id) {
            "video_editor" -> i(VideoHubActivity::class.java)   // v1.33 one editor entry
            "live_info" -> i(ToolsActivity::class.java).putExtra(ToolsActivity.EXTRA_SECTION, "live")
            "mcu_hub" -> i(McuHubActivity::class.java)
            "karen_os" -> i(com.nishant.jarvis.os.OsHomeActivity::class.java)   // v1.69
            "music" -> i(MusicSettingsActivity::class.java)
            "ai_creator", "edith_ai_apps" -> i(AiCreatorActivity::class.java)
            "voice_chat" -> i(VoiceChatActivity::class.java)
            "agent" -> i(AgentActivity::class.java)
            "modes" -> i(ModesActivity::class.java)   // v1.56
            "watch_later" -> i(WatchLaterActivity::class.java)   // v1.68
            "desk_buddy" -> i(DeskBuddyActivity::class.java)   // v1.66 ISHA Desk Buddy
            "memory" -> i(MemoryActivity::class.java)
            "friday_studio" -> i(FridayStudioActivity::class.java)
            "edit_anything" -> i(MultiEditActivity::class.java)
            "studio" -> i(V165EditorActivity::class.java)      // v1.65: the timeline editor is THE manual editor
            "auto_edit" -> i(AutoEditActivity::class.java)
            "videos" -> power(PowerActivity.S_VIDEOS)
            "video_pack" -> i(VideoPackActivity::class.java)
            "insta_pack" -> i(InstaPackActivity::class.java)
            "calendar" -> i(ContentCalendarActivity::class.java)
            "comment_reply" -> i(CommentReplyActivity::class.java)
            "creator_desk" -> i(FridayManagerActivity::class.java)
            "scene3d" -> i(SceneActivity::class.java)
            "gallery" -> i(GalleryActivity::class.java)
            "image_ask" -> i(ImageAskActivity::class.java).putExtra(ImageAskActivity.EXTRA_SOURCE, "gallery")
            "edith" -> i(EdithActivity::class.java).putExtra(EdithActivity.EXTRA_TAB, 3)
            "remote" -> i(RemoteActivity::class.java)
            "remote_schedule" -> i(RemoteScheduleActivity::class.java)
            "remote_lost" -> i(RemoteLostActivity::class.java)
            "power" -> power(PowerActivity.S_HUB)
            "app_lock" -> power(PowerActivity.S_LOCK)
            "dashboard" -> power(PowerActivity.S_DASH)
            "files" -> power(PowerActivity.S_FILES)
            "permissions" -> i(OnboardingActivity::class.java).putExtra("skipIntro", true)
            "trip" -> i(TripActivity::class.java)
            "radar" -> i(EarthActivity::class.java)   // v1.47: JARVIS Earth (holo globe inside)
            "wake_test" -> i(WakeTestActivity::class.java)   // v1.28
            "post_scheduler" -> i(PostSchedulerActivity::class.java)   // v1.29
            "autopilot" -> i(AutoPilotActivity::class.java)
            "designer" -> i(DesignActivity::class.java)
            "pdf_chat" -> i(DocChatActivity::class.java)   // v1.30
            "code_studio" -> i(CodeStudioActivity::class.java)
            "app_builder" -> i(AppForgeActivity::class.java)   // v1.40
            "ai_brain" -> i(AiBrainActivity::class.java)   // v1.41
            "browser" -> i(BrowserActivity::class.java)
            "trips" -> i(TripListActivity::class.java)
            "video_reminder" -> i(VideoReminderActivity::class.java)
            "reminders" -> power(PowerActivity.S_REMIND)
            "profile" -> i(ProfileActivity::class.java)
            "greeting" -> power(PowerActivity.S_GREET)
            "settings_full" -> SettingsActivity.page(ctx, SettingsTree.TOP)
            "voices" -> SettingsActivity.page(ctx, SettingsTree.VOICE)          // v1.55: one voice picker (▶ samples)
            "character" -> SettingsActivity.page(ctx, SettingsTree.CHARACTER)  // v1.55: per-AI look + swabhaav
            "hud" -> power(PowerActivity.S_HUD)
            "gestures" -> power(PowerActivity.S_GEST)
            "wallpaper" -> i(WallpaperActivity::class.java)   // v1.31
            "telegram" -> i(TelegramActivity::class.java)
            "connect_apps" -> i(ConnectionsActivity::class.java)   // v1.39
            "bhasha" -> i(BhashaActivity::class.java)
            "look", "about" -> i(ToolsActivity::class.java).putExtra(ToolsActivity.EXTRA_SECTION, id)
            "self_check", "editor_test" -> i(SelfCheckActivity::class.java)
            "video_player" -> i(VideoPlayerActivity::class.java)   // v0.9.0 Friday video player (MX jaisa)
            "intro" -> i(OnboardingActivity::class.java).putExtra("forceIntro", true)
            // v1.62 new voice/home entries
            "idea_lab" -> i(IdeaPlanActivity::class.java)
            "ai_edit" -> i(AiEditActivity::class.java)
            "code_library" -> i(CodeLibraryActivity::class.java)
            "video_hub" -> i(VideoHubActivity::class.java)
            "tools" -> i(ToolsActivity::class.java)
            "yt_connect" -> i(YtConnectActivity::class.java)
            else -> null
        }
    }

    private fun start(ctx: Context, i: Intent): Boolean = try { if (ctx !is Activity) i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK); ctx.startActivity(i); true } catch (_: Exception) { false }

    /** Open [d]; "say" destinations (rates, cricket, weather, news) run as a chat command instead. */
    fun open(ctx: Context, d: HomeRegistry.Dest): Boolean {
        RouteProbe.hit("dest", d.id)   // v1.62 replay probe
        HubRecent.add(ctx, d.id)
        d.say?.let { Assistant.handleText(it, fromVoice = false); return true }
        return intent(ctx, d.id)?.let { start(ctx, it) } ?: false
    }

    /** v1.33: a home entry → its one destination (merged screen or first member). */
    fun openFeature(ctx: Context, f: FeatureHub.Feature): Boolean {
        HubRecent.add(ctx, f.id)
        return intent(ctx, FeatureHub.target(f.id))?.let { start(ctx, it) } ?: false
    }

    /** Newest video: the chat's last video card, else Meri Videos' newest. (uri-or-path, project path, fromMulti) */
    fun lastVideo(ctx: Context): Triple<String, String, Boolean>? {
        ChatStore.lastCard(ChatLog.Kind.VIDEO)?.let { c -> val ex = c.extra.split("|", limit = 2); return Triple(c.ref, ex.getOrElse(1) { "" }, ex[0] == "multi") }
        val it = try { VideoLibrary.all(ctx).firstOrNull() } catch (_: Exception) { null } ?: return null
        val ref = it.file?.takeIf { f -> f.isFile }?.absolutePath ?: it.uri?.toString() ?: return null
        return Triple(ref, it.project?.project?.absolutePath ?: "", false)
    }

    /** A local file for [ref] (content:// is copied once so Studio can open it as one clip). */
    fun localFile(ctx: Context, ref: String): File? {
        if (!ref.startsWith("content:")) return File(if (ref.startsWith("file:")) Uri.parse(ref).path ?: ref else ref).takeIf { it.isFile }
        return try { val out = File(File(ctx.cacheDir, "home_open").apply { mkdirs() }, "open_${ref.hashCode().toUInt()}.mp4")
            if (!out.isFile || out.length() == 0L) ctx.contentResolver.openInputStream(Uri.parse(ref))?.use { inp -> out.outputStream().use { inp.copyTo(it) } }
            out.takeIf { it.isFile && it.length() > 0 } } catch (_: Exception) { null }
    }

    /** "is video ko editing studio mein khol" → the timeline Studio with that video (project when there is one). [where] = edit|studio|play|multi. */
    fun openVideo(ctx: Context, ref: String, project: String, fromMulti: Boolean, where: String): String {
        if (where == "play") {
            val u = if (ref.startsWith("content:") || ref.startsWith("file:")) Uri.parse(ref) else null
            val i = if (u != null && u.scheme == "content") Intent(Intent.ACTION_VIEW).setDataAndType(u, "video/*").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                else localFile(ctx, ref)?.let { f -> try { Intent(Intent.ACTION_VIEW).setDataAndType(PowerPack.fileUriPrivate(f), "video/*").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION) } catch (_: Throwable) { null } }
            return if (i != null && start(ctx, i)) "Video chala raha hoon ▶️" else "Video play nahi hui. Meri Videos mein dekho."
        }
        if (where == "multi") { start(ctx, Intent(ctx, MultiEditActivity::class.java)); return "Edit Anything khol diya — ab bolo \"slow motion daal\", \"music badal\"…" }
        val pf = project.takeIf { it.isNotBlank() }?.let { File(it) }?.takeIf { it.isFile }
        Assistant.io.execute {
            val f = localFile(ctx, ref)
            Assistant.main.post {
                if (pf == null && f == null) { Assistant.say("Ye video phone pe nahi mili. Meri Videos se kholo.") ; return@post }
                try { StudioLoad.resolve(pf, null, f, null, StudioLoad::probeMs).job?.save(ctx) } catch (_: Exception) {}
                start(ctx, StudioLoad.intent(ctx, pf, f).apply { if (where == "cartoon") putExtra(StudioActivity.EXTRA_CARTOON, true) })   // v1.62 voice cartoon
            }
        }
        return "Video editing studio mein khol raha hoon ✂️ Wahan bolke edit karo: \"captions hatao\", \"music lagao\"."
    }

    /** "3D scene ko change kar" / "3D scene mein background badal ke blue kar" → last scene in the 3D studio (+ the change). */
    fun change3D(ctx: Context, edit: String): String {
        val id = ChatStore.lastCard(ChatLog.Kind.SCENE)?.ref?.takeIf { File(SceneStore.dir(ctx), "$it.json").exists() } ?: SceneStore.lastId(ctx)
            ?: return "Abhi koi 3D scene nahi bana. Bolo \"3D scene banao: desk pe laptop, raat wala room\"."
        val i = Intent(ctx, SceneActivity::class.java).putExtra(SceneActivity.EXTRA_ID, id)
        if (edit.isNotBlank()) i.putExtra(SceneActivity.EXTRA_EDIT, edit)
        start(ctx, i)
        return if (edit.isBlank()) "Pichla 3D scene khol diya. Ab bolo kya badalna hai: \"lamp left karo\", \"background blue kar\"." else "3D scene khol ke badal raha hoon: \"$edit\" 🧊"
    }

    /** A chat card button. */
    fun cardAction(ctx: Context, c: ChatLog.Card, action: String) {
        when (c.kind) {
            ChatLog.Kind.VIDEO -> { val ex = c.extra.split("|", limit = 2); val msg = openVideo(ctx, c.ref, ex.getOrElse(1) { "" }, ex[0] == "multi", if (action == "edit" || action == "studio") "edit" else if (action == "multi") "multi" else "play"); if (action != "play") Assistant.addLog("SYS", "🎞️ $msg") }
            ChatLog.Kind.SCENE -> if (action == "change") { start(ctx, Intent(ctx, SceneActivity::class.java).putExtra(SceneActivity.EXTRA_ID, c.ref)); Assistant.say("Scene khul gaya. Bolo kya badalna hai, jaise \"background blue kar\" ya \"lamp hata do\".") }
                else start(ctx, Intent(ctx, SceneActivity::class.java).putExtra(SceneActivity.EXTRA_ID, c.ref))
            ChatLog.Kind.WEBAPP -> if (action == "run") start(ctx, Intent(ctx, EdithRunActivity::class.java).putExtra(EdithRunActivity.EXTRA_ID, c.ref)) else start(ctx, Intent(ctx, EdithActivity::class.java).putExtra(EdithActivity.EXTRA_PROJECT, c.ref))
            ChatLog.Kind.PACK -> start(ctx, Intent(ctx, VideoPackActivity::class.java).putExtra("topic", c.ref).putExtra("channel", c.extra))
            ChatLog.Kind.INSTA -> start(ctx, Intent(ctx, InstaPackActivity::class.java).putExtra("topic", c.ref))
            ChatLog.Kind.TRIP -> start(ctx, Intent(ctx, TripActivity::class.java).putExtra(TripActivity.EXTRA_TRIP, c.ref))
            ChatLog.Kind.AI -> start(ctx, Intent(ctx, AiChatActivity::class.java).putExtra("id", c.ref))
            ChatLog.Kind.HELP -> HomeRegistry.byId(action)?.let { open(ctx, it) }
            ChatLog.Kind.MUSIC -> MusicHooks.cardAction(ctx, c, action)
            ChatLog.Kind.RADAR -> start(ctx, Intent(ctx, RadarActivity::class.java).putExtra(RadarActivity.EXTRA_SPEAK, false))
            ChatLog.Kind.DESIGN -> { DesignStore.decode(c.ref)?.let { DesignStore.save(ctx, it) }; start(ctx, Intent(ctx, DesignActivity::class.java).putExtra(DesignActivity.EXTRA_TAB, if (action == "open") "3d" else action)) }
        }
    }
}

/** v1.24 home commands, first in line in Assistant.handleText (after a pending question). True when it took the text. */
object HomeHooks {
    /** An editor/scene/EDITH screen in front keeps its own commands. */
    fun screenBusy(): Boolean = Assistant.editorTarget != null || Assistant.edithTarget != null || Assistant.sceneTarget != null || Assistant.partsTarget != null ||
        (try { MultiEditHooks.resumed && MultiEditHooks.screen?.get() != null } catch (_: Throwable) { false })

    fun customs(): List<Pair<String, String>> = try { AiStore.all().map { it.id to it.name } } catch (_: Throwable) { emptyList() }

    fun handle(ctx: Context, text: String): Boolean {
        // v1.61.3 (audit rows 4, 46): "youtube pe lofi music chalao" is YouTube (not JARVIS Music); "phone ki settings" is the PHONE's settings
        val vt = try { AppCmd.voiceText(text).lowercase() } catch (_: Throwable) { text.lowercase() }
        if (Regex("\\b(?:youtube|you tube|yt|utube)\\b").containsMatchIn(vt) && Regex("\\b(?:chalao|chala do|chalado|bajao|baja do|play|lagao|laga do|sunao|search|dhundo|dikhao)\\b").containsMatchIn(vt)) return false
        if (Regex("\\b(?:phone|mobile|android|system)(?: ki| ka| ke)? settings?\\b").containsMatchIn(vt)) return false
        val mctx = try { MusicHooks.ctx(ctx) } catch (_: Throwable) { MusicCmd.Ctx() }
        val cmd = try { HomeCmds.parse(text, customs(), ChatStore.recentKind(), mctx, RadarActivity.open() != null, DesignActivity.open() != null) } catch (_: Exception) { null } ?: return false
        if (screenBusy() && cmd !is HomeCmds.Cmd.Switch && cmd !is HomeCmds.Cmd.Theme) return false
        try { RouteProbe.hit("home", cmd.javaClass.simpleName); RouteProbe.hit("tool", HfRouter.homeTool(cmd)) } catch (_: Throwable) {}   // v1.62 replay probe
        when (cmd) {
            is HomeCmds.Cmd.Switch -> switch(cmd.target)
            is HomeCmds.Cmd.Theme -> { val (nl, line) = ThemeCmd.apply(HomeLook.look, cmd.change); HomeLook.look = nl; Assistant.addLog("SYS", "🎨 $line"); Assistant.say(line) }
            is HomeCmds.Cmd.OpenLastVideo -> {
                val v = HomeNav.lastVideo(ctx)
                if (v == null) Assistant.say("Abhi koi edited video nahi mili. Pehle bolo \"Karen, in videos se reel bana\".")
                else Assistant.say(HomeNav.openVideo(ctx, v.first, v.second, v.third, cmd.where))
            }
            is HomeCmds.Cmd.Change3D -> Assistant.say(HomeNav.change3D(ctx, cmd.edit))
            is HomeCmds.Cmd.Open -> { val ok = HomeNav.open(ctx, cmd.dest); if (cmd.dest.say == null) Assistant.say(if (ok) "${cmd.dest.title} khol raha hoon." else "${cmd.dest.title} abhi khul nahi paya.") }
            is HomeCmds.Cmd.Settings -> { ctx.startActivity(SettingsActivity.page(ctx, SettingsTree.TOP).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); Assistant.say("Settings khol raha hoon ⚙️") }   // v1.55: the 4-card Settings
            is HomeCmds.Cmd.ClearChat -> { ChatStore.clear(); try { Gemini.clear() } catch (_: Throwable) {}; Assistant.say("Chat saaf kar di.") }
            is HomeCmds.Cmd.Music -> MusicHooks.run(ctx, cmd.cmd)
            is HomeCmds.Cmd.Radar -> RadarHooks.run(ctx, cmd.cmd)
            is HomeCmds.Cmd.Design -> DesignHooks.run(ctx, cmd.cmd)
            is HomeCmds.Cmd.Help -> { HomeCards.help(text, cmd.suggestions, "Ye bol ke ya likh ke try karo 👇"); Assistant.say("Neeche kuch cheezein di hain — tap karo ya bol do. Pura list ⚙️ mein hai.") }
        }
        return true
    }

    /** Control → [t] on the same screen (avatar, colour, voice and header change). */
    fun switch(t: PersonaSwitch.Target) {
        val before = PersonaSwitch.Active(PhonePersonaStore.core, PhonePersonaStore.custom)
        val user = if (t.core == Persona.FRIDAY) "Boss" else "Sir"
        val already = if (t.customId != null) before.custom == t.customId else (before.custom.isBlank() && before.core == t.core)
        if (!already && before.key != PersonaSwitch.Active(t.core ?: before.core, t.customId ?: "").key)
            Assistant.addLog("SYS", "🔀 Control → ${t.name}")
        PersonaSwitch.apply(PhonePersonaStore, t)
        HomeBus.changed()
        val line = PersonaSwitch.line(t, already, user)
        if (t.customId != null) { val ai = try { AiStore.get(t.customId) } catch (_: Throwable) { null }
            Assistant.say(if (!already && ai != null && ai.greeting.isNotBlank()) ai.greeting + " (\"Karen wapas aao\" bolke laut sakte ho)" else line, t.name, ai?.voice) }
        else Assistant.say(line)
    }

    /** Text when an "X kholo" found nothing: a card of things that do exist. */
    fun suggestFor(text: String) { HomeCards.help(text, HomeRegistry.suggest(text, 5), "Shayad aap ye kholna chahte the 👇") }
}


/** v1.26 🌍 Orbital Radar commands → screen + chat card (🌍 Kholo). JARVIS speaks the summary once the live data is in (RadarActivity). */
object RadarHooks {
    fun run(ctx: Context, cmd: RadarCmd.Cmd) {
        when (cmd) {
            is RadarCmd.Cmd.Close -> { val r = RadarActivity.open(); r?.finish(); Assistant.say(if (r != null) "Radar band kar diya." else "Radar khula hi nahi tha.") }
            is RadarCmd.Cmd.Explain -> { val r = RadarActivity.open(); if (r != null) r.explainSelected() else Assistant.say("Pehle radar kholo, phir kisi cheez pe tap karke poocho.") }
            is RadarCmd.Cmd.Layer -> { val r = RadarActivity.open()
                if (r != null) r.setLayer(cmd.name, cmd.on, speak = true)
                else try { ctx.startActivity(Intent(ctx, RadarActivity::class.java).putExtra(RadarActivity.EXTRA_LAYER, cmd.name).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)) } catch (_: Throwable) {} }
            is RadarCmd.Cmd.Pass -> { val r = RadarActivity.open()
                if (r != null) r.speakPass(true)
                else try { ctx.startActivity(Intent(ctx, RadarActivity::class.java).putExtra(RadarActivity.EXTRA_FOCUS, "ISS").putExtra(RadarActivity.EXTRA_PASS, true).putExtra(RadarActivity.EXTRA_SPEAK, false).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)) } catch (_: Throwable) {}
                try { Assistant.addLog("Karen", "🛰️ ISS ka agla pass nikaal raha hoon (CelesTrak TLE se)…") } catch (_: Throwable) {} }
            is RadarCmd.Cmd.Open -> {
                val open = RadarActivity.open()
                if (open != null && cmd.place != null) { open.focusPlace(cmd.place); Assistant.say(if (cmd.place == "me") "Aapka shahar dikha raha hoon 📍" else "${cmd.place.replaceFirstChar { it.uppercase() }} dikha raha hoon 🌍"); return }
                val i = Intent(ctx, RadarActivity::class.java).putExtra(RadarActivity.EXTRA_FOCUS, cmd.focus.name).putExtra(RadarActivity.EXTRA_WEEK, cmd.week)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                cmd.place?.let { i.putExtra(RadarActivity.EXTRA_PLACE, it) }
                try { ChatStore.card(ChatLog.Card(ChatLog.Kind.RADAR, "radar:${System.currentTimeMillis()}", "🌍 Orbital Radar", when (cmd.focus) { RadarCmd.Focus.ISS -> "ISS live track"; RadarCmd.Focus.QUAKES -> "Bhukamp M4.5+ (${if (cmd.week) "7 din" else "24 ghante"})"; else -> "Live ISS + duniya ke bhukamp" }, "radar", ""), "Karen") } catch (_: Throwable) {}
                try { ctx.startActivity(i) } catch (_: Throwable) {}
                try { Assistant.addLog("Karen", "🌍 Radar khol raha hoon, live data la raha hoon…") } catch (_: Throwable) {}
            }
        }
    }
}

/** v1.26 🤖 EDITH Designer commands → design + chat card (🧊 3D · 🔌 Wiring · 💻 Code · 🧾 Parts · 📦 STL). */
object DesignHooks {
    private fun open(ctx: Context, tab: String) { try { ctx.startActivity(Intent(ctx, DesignActivity::class.java).putExtra(DesignActivity.EXTRA_TAB, tab).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)) } catch (_: Throwable) {} }
    private fun card(d: Design) { try { ChatStore.card(ChatLog.Card(ChatLog.Kind.DESIGN, "design:${System.currentTimeMillis()}", "${d.emoji} ${d.title}", DesignText.sub(d), DesignStore.encode(d), ""), "Karen") } catch (_: Throwable) {} }
    /** v1.29: any idea → template / recipe / AI spec / parts → nearest (honest). Network → background. */
    fun createIdea(ctx: Context, idea: String) {
        Assistant.thinking(true)
        Assistant.io.execute {
            val r = try { DesignAi.create(idea) } catch (e: Throwable) { null }
            Assistant.main.post {
                Assistant.thinking(false)
                if (r == null) { Assistant.say("Design nahi ban paya, dobara bolo.", "Karen", null); return@post }
                DesignStore.save(ctx, r.design); card(r.design)
                val line = DesignText.say(r.design) + (if (r.design.template == "ai") " (${r.how})" else if (r.how.startsWith("sabse paas")) " Dhyan do: \"$idea\" ka exact design nahi bana — ${r.how}." else "")
                Assistant.say(line, "Karen", null)
                DesignActivity.open()?.refresh(r.design) ?: open(ctx, "3d")
            }
        }
    }
    fun run(ctx: Context, cmd: DesignCmd.Cmd) {
        when (cmd) {
            is DesignCmd.Cmd.Create -> {
                val d = DesignTemplates.build(cmd.template, cmd.board)
                DesignStore.save(ctx, d); card(d)
                Assistant.say(DesignText.say(d), "Karen", null)
                DesignActivity.open()?.refresh(d) ?: open(ctx, "3d")
            }
            is DesignCmd.Cmd.Modify -> {
                val cur = DesignStore.current(ctx) ?: run { Assistant.say("Pehle bolo kya banana hai, jaise \"Karen, robotic arm design kar\".", "Karen", null); return }
                val r = DesignMods.apply(cur, cmd.text) ?: DesignAi.edit(cur, cmd.text)   // v1.29: any library part on any design
                if (r == null) { Assistant.say(if (cur.template == "drone") "Drone ready FC + Betaflight wala build plan hai — isme parts jodna/hatana nahi hota. Koi aur gadget bolo." else "Kaunsa part? Jaise: \"isme buzzer jod\", \"ultrasonic hata\", \"2 LED laga\", \"OLED jod\".", "Karen", null); return }
                DesignStore.save(ctx, r.first); if (r.first != cur) card(r.first)
                Assistant.say(r.second, "Karen", null)
                DesignActivity.open()?.refresh(r.first) ?: open(ctx, "3d")
            }
            is DesignCmd.Cmd.Show -> {
                if (DesignStore.current(ctx) == null && cmd.tab != "3d" && cmd.tab != "pick") { Assistant.say("Pehle bolo kya banana hai, jaise \"Karen, robot car design kar\".", "Karen", null); return }
                val a = DesignActivity.open()
                if (a != null) a.show(cmd.tab) else open(ctx, cmd.tab)
                Assistant.say(when (cmd.tab) { "wiring" -> "Wiring diagram khol diya 🔌"; "code" -> "Ye raha code. Copy ya share kar sakte ho 💻"; "parts" -> "Parts list aur approx daam 🧾"; "stl" -> "STL file Download/Karen mein save kar rahi hoon 📦"; "guide" -> "Step by step guide 📖"; "assemble" -> "Assemble karke dikha rahi hoon 🔧"; "pick" -> "Saare designs screen pe hain — tap karo ya apna idea likho 🗂️"; else -> "Karen Designer khol diya 🤖" }, "Karen", null)
            }
        }
    }
}
