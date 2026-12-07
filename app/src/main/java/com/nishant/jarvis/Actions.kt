package com.nishant.jarvis

import android.Manifest
import android.accessibilityservice.AccessibilityService
import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.location.Location
import android.location.LocationManager
import android.media.AudioManager
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.provider.AlarmClock
import android.provider.ContactsContract
import android.provider.Settings
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

object Actions {
    private val ctx: Context get() = Assistant.app
    private fun say(s: String, then: (() -> Unit)? = null) = Assistant.say(s, then = then)
    private val name get() = Prefs.addressName

    private fun granted(p: String) = ctx.checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED

    /** Start an activity from anywhere. Uses the accessibility service context when on (allowed to start
     *  activities from the background), else the app context. */
    fun launch(intent: Intent): Boolean {
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        // v1.50: the overlay session keeps running over the screen; the Wake test log says which screen and why it was needed
        intent.component?.takeIf { it.packageName == ctx.packageName }?.shortClassName?.substringAfterLast('.')?.let { n ->
            if (OverlaySession.awake) Assistant.trace("📱 app screen", n + " · " + (OverlayAudit.SCREENS[n]?.why ?: "screen chahiye")) }
        // v1.4: a full screen is opening, so the floating assistant card steps aside
        if (Assistant.overlayActive) AssistOverlay.close()
        val a11y = JarvisAccessibilityService.instance
        return try {
            // v1.66: ISHA Desk Buddy open → another app opens in a pop-up window and the buddy comes back after (DeskBuddyRunner / DeskBuddyTasks table)
            if (DeskBuddyRunner.wants(ctx, intent)) return DeskBuddyRunner.launch(ctx, intent) { i, o -> if (a11y != null) a11y.startActivity(i, o) else ctx.startActivity(i, o) }
            if (a11y != null) a11y.startActivity(intent) else ctx.startActivity(intent)
            true
        } catch (e: ActivityNotFoundException) {
            false
        } catch (e: SecurityException) {
            Assistant.addLog("SYS", "Launch blocked: ${e.message?.take(80)}")
            false
        } catch (e: Exception) {
            Assistant.addLog("SYS", "Launch error: ${e.message?.take(80)}")
            false
        }
    }

    /** v1.61.3: true when Android (10+) will silently block our startActivity: no Screen Control, JARVIS not on screen, no overlay window. */
    @Volatile var bgOverride: Boolean? = null
    fun bgLaunchBlocked(): Boolean = bgOverride ?: (Build.VERSION.SDK_INT >= 29 && JarvisAccessibilityService.instance == null &&
        !(try { PowerPack.isAppForeground() } catch (_: Throwable) { true }) && !Assistant.overlayActive && !(try { OverlaySession.awake } catch (_: Throwable) { false }) &&
        !(try { android.provider.Settings.canDrawOverlays(ctx) && Build.VERSION.SDK_INT < 35 } catch (_: Throwable) { false }))   // 10–14: the overlay grant is a BAL exemption; 15 needs a visible window

    private fun needA11y(): JarvisAccessibilityService? {
        val s = JarvisAccessibilityService.instance
        if (s == null) say("$name, iske liye Friday Screen Control on karna padega. Settings, Accessibility, Installed apps mein Friday on kar do.")
        return s
    }

    /** v1.54: every command runs as its OWNER persona (PersonaOwner map, via PersonaGate) — never refused, one handoff line. */
    /** v1.54: "raha"/"rahi" for whoever (owner) is speaking. */
    private fun rh(): String = if (Persona.isFemale) "rahi" else "raha"
    fun execute(cmd: Cmd, raw: String) {
        try { RouteProbe.hit("cmd", cmd.javaClass.simpleName); RouteProbe.hit("tool", HfTools.toolForCmd(cmd)) } catch (_: Throwable) {}   // v1.62 replay probe
        PersonaGate.ensureCmd(cmd, raw) { executeOwned(cmd, raw) }
    }
    private fun executeOwned(cmd: Cmd, raw: String) {
        // v0.8.0 Mobile Control switches (Phone Control tab): a switched-off action says so and does nothing
        PhoneV08.blockedBy(cmd)?.let { say(it); Assistant.resumeWake(); return }
        // v1.36: every action is logged with WHO triggered it (Wake test → "Last action"); torch ON only on an explicit ask
        val trig = ActionTrigger.now()
        if (cmd is Cmd.Torch) {
            val d = ActionGuard.torch(trig, cmd.on, raw)
            try { ActionLog.add(ActionLog.Entry(System.currentTimeMillis(), trig.source, ActionLog.describe(cmd), trig.text.ifBlank { raw }, d.allowed, d.why)) } catch (_: Throwable) {}
            if (!d.allowed) { Assistant.addLog("SYS", "🔦 Torch nahi jalayi: ${d.why}"); Assistant.resumeWake(); return }
        } else if (cmd !is Cmd.Empty && cmd !is Cmd.Ai) {
            try { ActionLog.add(ActionLog.Entry(System.currentTimeMillis(), trig.source, ActionLog.describe(cmd), trig.text.ifBlank { raw })) } catch (_: Throwable) {}
        }
        when (cmd) {
            is Cmd.Empty -> Assistant.resumeWake()
            is Cmd.Stop -> { Assistant.stopSpeaking(); Assistant.addLog("SYS", "Stopped."); Assistant.resumeWake(); if (Assistant.overlayActive) AssistOverlay.close() }
            is Cmd.Sleep -> say("Theek hai $name, main so raha hoon. Mic button dabao ya app kholo toh wapas aa jaunga.") { Assistant.sleep() }
            is Cmd.ClearChat -> { Gemini.clear(); say("Chat memory clear kar di.") }
            is Cmd.SelfCheck -> { say("Self-check khol raha hoon. Jo laal hai uska button dabao, ya report copy karke bhej do."); launch(Intent(ctx, SelfCheckActivity::class.java)) }
            is Cmd.Trip -> {
                // v1.62: one trip path — defaults instead of a form, spoken questions, plan → spoken summary → own 3D map (TripVoice)
                val blocked = bgLaunchBlocked() || (try { HandsFree.locked(ctx) } catch (_: Throwable) { false })
                TripVoice.start(ctx, cmd.text, blocked)
            }
            is Cmd.Rates -> {
                Assistant.thinking(true)
                Assistant.io.execute {
                    val r = try { MarketRates.answer(cmd.text) } catch (_: Exception) { null }
                    Assistant.thinking(false)
                    if (r != null) { Assistant.addLog("Friday", r); say(r.lines().first().replace(Regex("[₿Ξ◎💵💶💷💴💱🐕🐶🟡✕₳💲]"), "").trim()) }
                    else say("Rate abhi nahi mila, internet check karo.")
                }
            }
            is Cmd.RemoteWaSummary -> {
                val chats = JarvisNotifListener.recent().filter { it.pkg == "com.whatsapp" || it.pkg == "com.whatsapp.w4b" }.take(8)
                say(if (chats.isEmpty()) "WhatsApp ke naye notifications nahi dikh rahe. Notification access check karo." else
                    "WhatsApp par ${chats.size} recent chats: " + chats.joinToString("; ") { it.title.take(20) + ": " + it.text.take(55) })
            }
            is Cmd.RemoteToggle -> {
                if (!RemoteState.ready(ctx)) { say("Pehle Settings mein Remote Friday ka secret PIN set karo."); try { ctx.startActivity(Intent(ctx, RemoteActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (_: Exception) {} }
                else { RemoteState.setOn(ctx, cmd.on); say(if (cmd.on) "Remote Friday ON. Dost ke WhatsApp se PIN ke saath command bhejo." else "Remote Friday OFF.") }
            }
            is Cmd.OpenApp -> openApp(cmd.name)
            is Cmd.Call -> call(cmd.name)
            is Cmd.WaCall -> waCall(cmd.name, cmd.video)
            is Cmd.WaMessage -> waMessage(cmd.name, cmd.message)
            is Cmd.Torch -> torch(cmd.on)
            is Cmd.Volume -> volume(cmd.op, cmd.pct)
            is Cmd.Brightness -> brightness(cmd.op, cmd.pct)
            is Cmd.Panel -> panel(cmd.which, raw)
            is Cmd.Global -> global(cmd.action)
            is Cmd.Time -> say("Abhi " + SimpleDateFormat("h:mm a", Locale.ENGLISH).format(Date()) + " ho rahe hain.")
            is Cmd.Date -> say("Aaj " + SimpleDateFormat("EEEE, d MMMM yyyy", Locale.ENGLISH).format(Date()) + " hai.")
            is Cmd.Battery -> battery()
            is Cmd.Alarm -> alarm(cmd)
            is Cmd.Timer -> timer(cmd.seconds)
            is Cmd.Weather -> weather(cmd.city)
            is Cmd.News -> news(cmd.topic)
            is Cmd.YouTube -> youtube(cmd.query)
            is Cmd.WebSearch -> web(cmd.query)
            is Cmd.Tap -> needA11y()?.let { s ->
                // v1.61: smart hands — verify after the tap, retry once, element → fuzzy → scroll → bounds → screenshot; says what blocked it
                SmartHands.tap(s, cmd.text, cmd.long) { o ->
                    if (o.ok) { Assistant.addLog("Friday", (if (cmd.long) "Long press: " else "Tap: ") + cmd.text + SmartHands.note(o)); Assistant.resumeWake() }
                    else if (SmartHands.inChain) Assistant.addLog("SYS", "✗ Tap: ${cmd.text} — ${o.line ?: ""}")
                    else say(o.line ?: "Screen pe \"${cmd.text}\" nahi mila.")
                }
            }
            is Cmd.Scroll -> needA11y()?.let { s ->
                if (s.scroll(cmd.down)) { Assistant.addLog("Friday", if (cmd.down) "Scrolled down" else "Scrolled up"); Assistant.resumeWake() }
                else say("Yahan scroll nahi ho pa raha.")
            }
            is Cmd.Swipe -> needA11y()?.let { s -> s.swipe(cmd.dir); Assistant.addLog("Friday", "Swipe ${cmd.dir}"); Assistant.resumeWake() }
            is Cmd.Type -> needA11y()?.let { s ->
                SmartHands.type(s, cmd.text) { o ->   // v1.61: checks the text really landed in the box, retries once
                    if (o.ok) { Assistant.addLog("Friday", "Typed: ${cmd.text}"); Assistant.resumeWake() }
                    else if (SmartHands.inChain) Assistant.addLog("SYS", "✗ Type — ${o.line ?: ""}")
                    else say(o.line ?: "Koi text box nahi mila. Pehle text box pe tap karo.")
                }
            }
            is Cmd.ScreenSearch -> {
                val s = JarvisAccessibilityService.instance
                if (s != null && s.searchOnScreen(cmd.text)) { Assistant.addLog("Friday", "Searching: ${cmd.text}"); Assistant.resumeWake() }
                // v1.61.3 (audit row 38): "screen pe X dhundo" is an ON-SCREEN find — never a Google search
                else if (Regex("(?i)\\b(?:screen|page)\\b").containsMatchIn(raw) || Regex("(?:स्क्रीन|पेज)").containsMatchIn(raw)) {
                    if (s == null) needA11y() else say("Screen pe \"${cmd.text}\" nahi mila, $name.")
                }
                else web(cmd.text)
            }
            is Cmd.ReadScreen -> readScreen()
            is Cmd.CameraLook -> CameraVision.handle(ctx, CameraVision.parse(cmd.text) ?: CameraVisionParser.Ask(CameraVisionParser.Kind.LOOK, cmd.text))
            is Cmd.Edit -> needA11y()?.let { s ->
                if (s.edit(cmd.op)) { Assistant.addLog("Friday", "Done: ${cmd.op.name.lowercase()}"); Assistant.resumeWake() }
                else say("Ye yahan nahi ho paya. Pehle text box select karo.")
            }
            is Cmd.Ai -> BrainEngine.ask(ctx, cmd.text)          // v1.16: every persona answers anything (context + memory + live info)
            is Cmd.Remember -> BrainEngine.remember(cmd.fact)
            is Cmd.Recall -> BrainEngine.recall()
            is Cmd.Forget -> BrainEngine.forget(cmd.what)
            is Cmd.Maths -> BrainEngine.maths(cmd.text)
            is Cmd.DeviceInfo -> say(BrainEngine.deviceInfo(ctx))
            is Cmd.ImageAsk -> BrainEngine.imageAsk(ctx, cmd.question, cmd.camera)
            is Cmd.GenImage -> genImage(cmd.prompt, cmd.via, cmd.to)
            is Cmd.Gen3D -> gen3D(cmd.subject, cmd.via, cmd.to, cmd.hq)
            is Cmd.SceneMake -> scene3D(cmd.prompt)
            is Cmd.SceneVideo -> { say("Scene ki reel ke liye camera move chuno, $name."); if (!launch(Intent(ctx, SceneActivity::class.java).putExtra(SceneActivity.EXTRA_VIDEO, true))) say("3D Scene screen khul nahi payi.") }
            is Cmd.SendLast -> sendLast(cmd.via, cmd.to)
            is Cmd.FaceMode -> faceMode(cmd.on)
            is Cmd.Parts3D -> parts3D()
            is Cmd.VoiceSet -> voiceSet(cmd)
            is Cmd.Persona -> persona(cmd)
            is Cmd.Edith -> edith(cmd)
            is Cmd.Power -> PowerPack.execute(cmd)
            // v1.64.1: "video edit karo" = 🎬 Smart Edit (the one editor)
            is Cmd.AutoEdit -> asFriday { if (launch(Intent(ctx, AutoEditActivity::class.java).putExtra(AutoEditActivity.EXTRA_PICK, true).putExtra(AutoEditActivity.EXTRA_STYLE, SmartEntry.STYLE))) say(smartLine()) else say("Editor khul nahi paya.") }
            is Cmd.AutoEditRef -> if (cmd.style == VideoParser.TIMELINE_STYLE) asFriday {      // v1.65 "timeline kholo"
                if (launch(Intent(ctx, V165EditorActivity::class.java))) say("Timeline editor khol diya, $name. Neeche ➕ Clip se video jodo, ya Smart Edit ka result kholo.") else say("Editor khul nahi paya.")
            } else asFriday {
                val i = Intent(ctx, AutoEditActivity::class.java).putExtra(AutoEditActivity.EXTRA_PICK, true)
                if (cmd.style == null) i.putExtra(AutoEditActivity.EXTRA_REF, true) else i.putExtra(AutoEditActivity.EXTRA_STYLE, cmd.style)
                if (!launch(i)) say("Editor khul nahi paya.")
                else if (cmd.style == null) say("Pehle apna raw video chuno, $name, phir reference video. Main uski style copy kar dungi.")
                else if (cmd.style == SmartEntry.STYLE) say(smartLine())
                else say("Theek hai, ${cmd.style} style mein edit karungi. Raw video chuno.")
            }
            is Cmd.VideoMeta -> asFriday { videoMeta() }
            is Cmd.ChannelReport -> asFriday {
                if (launch(Intent(ctx, FridayManagerActivity::class.java))) say("Creator desk khol diya. Wahan fresh search clues, drafts aur local daily report dekh sakte ho. Private analytics ke liye YouTube Studio kholo.")
                else say("Creator desk abhi khul nahi paya.")
            }
            is Cmd.Gallery -> { if (launch(Intent(ctx, GalleryActivity::class.java))) say("Ye rahi aapki creations.") else say("Gallery khul nahi payi.") }
            is MediaPlay -> AppActions.mediaPlay(cmd)      // v1.5 (AppCmd.kt)
            is AppSection -> AppActions.section(cmd)
        }
    }

    /** v1.64.1: the Smart Edit voice line (was "30 se 40 minute"). */
    fun smartLine(): String = "Smart Edit, $name. Raw video chuno: Gemini poori video dekhega, phir sahi B-roll, sir ke peeche 3D text, code aur emoji khud lagayega. 10 se 25 minute lag sakte hain, quality pehle."

    // ------------------------------------------------------------------ apps
    data class AppInfo(val label: String, val pkg: String, val cls: String)
    private var appCache: List<AppInfo> = emptyList()
    private var appCacheAt = 0L
    /** v1.61.3: a fresh launcher query on the next lookup (tests, and after an app is installed). */
    fun clearAppCache() { appCache = emptyList(); appCacheAt = 0L }

    fun apps(): List<AppInfo> {
        if (System.currentTimeMillis() - appCacheAt < 60_000 && appCache.isNotEmpty()) return appCache
        val pm = ctx.packageManager
        val i = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        appCache = try {
            pm.queryIntentActivities(i, 0).map {
                AppInfo(it.loadLabel(pm).toString(), it.activityInfo.packageName, it.activityInfo.name)
            }
        } catch (_: Exception) { emptyList() }
        appCacheAt = System.currentTimeMillis()
        return appCache
    }

    private val appAliases = mapOf(
        "insta" to "instagram", "ig" to "instagram", "yt" to "youtube", "fb" to "facebook", "wp" to "whatsapp",
        "whats app" to "whatsapp", "watsapp" to "whatsapp", "you tube" to "youtube", "play store" to "play store",
        "playstore" to "play store", "gallery" to "gallery", "photos" to "gallery", "camera" to "camera",
        "setting" to "settings", "calculator" to "calculator", "calendar" to "calendar", "clock" to "clock",
        "phone" to "phone", "dialer" to "phone", "contacts" to "contacts", "message" to "messages", "messages" to "messages",
        "sms" to "messages", "chrome" to "chrome", "browser" to "chrome", "gmail" to "gmail", "maps" to "maps", "map" to "maps",
        "spotify" to "spotify", "files" to "my files", "file manager" to "my files", "notes" to "samsung notes",
        "snapchat" to "snapchat", "telegram" to "telegram", "paytm" to "paytm", "phonepe" to "phonepe", "phone pe" to "phonepe",
        "gpay" to "google pay", "google pay" to "google pay", "g pay" to "google pay", "jio" to "myjio", "netflix" to "netflix",
        "hotstar" to "hotstar", "jio hotstar" to "jiohotstar", "amazon" to "amazon", "flipkart" to "flipkart", "zomato" to "zomato",
        "swiggy" to "swiggy", "chatgpt" to "chatgpt", "chat gpt" to "chatgpt", "gemini" to "gemini", "linkedin" to "linkedin",
        "twitter" to "x", "x" to "x", "vs code" to "code", "github" to "github", "kinemaster" to "kinemaster", "capcut" to "capcut"
    )

    fun findApp(spoken: String): AppInfo? {
        val q0 = TextUtil.plain(spoken)
        val q = appAliases[q0] ?: q0
        var best: AppInfo? = null
        var bestScore = 0.0
        for (a in apps()) {
            if (a.pkg == ctx.packageName) continue
            val sc = maxOf(TextUtil.matchScore(q, a.label), TextUtil.matchScore(q0, a.label))
            if (sc > bestScore) { bestScore = sc; best = a }
        }
        return if (bestScore >= 0.72) best else null
    }

    /** v1.62 (voice audit fix 4): "idea lab kholo", "autopilot on karo", "baat cheet mode on karo", "taali se jagna on karo",
     *  "resume wali file kholo" — no installed app has that name, so the app's own screen / feature / file is opened (owner persona does it). */
    fun ownFeature(spoken: String): Boolean {
        val t = HomeText.norm(spoken)
        if (Regex("\\b(?:file|files|pdf|document|documents|doc|resume)\\b").containsMatchIn(t)) {
            val tool = HfTools.byId("files") ?: return false
            HandsFree.run(ctx, tool, mapOf("query" to t.replace(Regex("\\b(?:wali|wala|wale|file|kholo|khol do|open)\\b"), " ").replace(Regex("\\s+"), " ").trim(), "action" to "open"), spoken)
            return true
        }
        val d = HomeRegistry.find(t) ?: return false
        if (d.id in setOf("trip", "trips") && t.split(" ").size > 2) return false
        PersonaGate.ensureTool(HfTools.toolForDest(d.id), spoken) { if (HomeNav.open(ctx, d)) say("${d.title} khol ${rh()} hoon.") }
        return true
    }

    private fun openApp(spoken: String) {
        val a = findApp(spoken)
        if (a == null) {
            when (TextUtil.plain(spoken)) {
                "settings", "setting" -> { if (launch(Intent(Settings.ACTION_SETTINGS))) say("Settings khol diya."); return }
                "camera" -> { if (launch(Intent("android.media.action.STILL_IMAGE_CAMERA"))) say("Camera on."); return }
                "jarvis" -> { launch(Intent(ctx, MainActivity::class.java)); return }
            }
            if (ownFeature(spoken)) return   // v1.62: no app by that name → JARVIS's own screen / file with that name
            say("\"$spoken\" naam ka app nahi mila, $name.")
            HomeHooks.suggestFor(spoken)   // v1.24: "ye try karo" card from the command registry
            return
        }
        val i = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            .setComponent(ComponentName(a.pkg, a.cls))
            .addFlags(Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
        // v1.61.3 (fix 9): Android 10+ blocks an app launch from the background unless Screen Control is on / JARVIS is on screen — say so, not "khol raha hoon"
        if (bgLaunchBlocked()) { launch(i); say("${a.label} kholne ki koshish ki, par Friday background mein hai aur Screen Control off hai, isliye Android rok sakta hai. Screen Control on karo, phir har baar khulega."); return }
        if (launch(i)) say(if (Masti.active) (if (Persona.isFemale) "${a.label} khol rahi hoon." else "${a.label} khol raha hoon.").let { Masti.maybe(it, Masti.Ev.APP_OPEN) } else "${a.label} khol raha hoon.")
        else say("${a.label} khul nahi paya. Display over other apps ya Screen Control permission on karo.")
    }

    // ------------------------------------------------------------------ contacts
    data class Contact(val name: String, val number: String, val id: Long)

    fun findContact(spoken: String): Contact? {
        if (!granted(Manifest.permission.READ_CONTACTS)) return null
        val q = TextUtil.plain(spoken).removeSuffix(" ji").removeSuffix(" bhai").trim()
        var best: Contact? = null
        var bestScore = 0.0
        try {
            ctx.contentResolver.query(
                ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                arrayOf(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME, ContactsContract.CommonDataKinds.Phone.NUMBER, ContactsContract.CommonDataKinds.Phone.CONTACT_ID),
                null, null, null
            )?.use { c ->
                while (c.moveToNext()) {
                    val n = c.getString(0) ?: continue
                    val num = c.getString(1) ?: continue
                    val sc = TextUtil.matchScore(q, n)
                    if (sc > bestScore) { bestScore = sc; best = Contact(n, num, c.getLong(2)) }
                }
            }
        } catch (e: Exception) {
            Assistant.addLog("SYS", "Contacts read error: ${e.message?.take(60)}")
        }
        return if (bestScore >= 0.7) best else null
    }

    private fun contactOrSay(spoken: String): Contact? {
        if (!granted(Manifest.permission.READ_CONTACTS)) { say("$name, contacts ki permission chahiye. Setup screen se allow karo."); return null }
        val c = findContact(spoken)
        if (c == null) say("Contacts mein \"$spoken\" nahi mila.")
        return c
    }

    private fun call(spoken: String) {
        if (spoken.isBlank()) { CallFollowUp.arm(); say("Kisko call karun?"); return }   // v0.9.0: the name comes next, one question only
        val digits = spoken.replace(" ", "")
        if (digits.length >= 3 && digits.all { it.isDigit() || it == '+' }) {
            // v1.53: a number he spoke = dial straight away; emergency numbers (112 / 100 / 108…) ask once
            val act = RiskPolicy.forCall(digits, saved = false)
            if (digits.length < 6 && act != RiskPolicy.Act.CALL_EMERGENCY) { /* short non-emergency digits: fall through to contacts */ }
            else { if (RiskPolicy.shouldAsk(act, act == RiskPolicy.Act.CALL_EMERGENCY)) RiskAsk.ask("$digits pe emergency call karun?", act, { dial(digits, digits) }, { say("Theek hai, call nahi kiya.") }) else dial(digits, digits); return }
        }
        if (!granted(Manifest.permission.READ_CONTACTS)) { contactOrSay(spoken); return }
        // v1.53: two different people match ("Rahul Sharma" / "Rahul Verma") → "kaun sa?" (a clarification, not a permission)
        val cands = candidates(spoken)
        val amb = ContactPick.ambiguous(cands)
        if (amb.size >= 2) { clarify(amb) { c -> PowerPack.confirmCall(c.name, whatsapp = false, video = false) { dial(c.number, c.name) } }; return }
        val c = contactOrSay(spoken) ?: return
        PowerPack.confirmCall(c.name, whatsapp = false, video = false) { dial(c.number, c.name) }
    }

    /** v1.53: every saved contact that fits what he said (score ≥ 0.7), best first. */
    fun candidates(spoken: String): List<ContactPick.Cand> {
        if (!granted(Manifest.permission.READ_CONTACTS)) return emptyList()
        val q = TextUtil.plain(spoken).removeSuffix(" ji").removeSuffix(" bhai").trim()
        val out = ArrayList<ContactPick.Cand>()
        try {
            ctx.contentResolver.query(ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                arrayOf(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME, ContactsContract.CommonDataKinds.Phone.NUMBER), null, null, null)?.use { c ->
                while (c.moveToNext()) {
                    val n = c.getString(0) ?: continue; val num = c.getString(1) ?: continue
                    val sc = TextUtil.matchScore(q, n); if (sc >= 0.7) out.add(ContactPick.Cand(n, num, sc))
                }
            }
        } catch (_: Exception) {}
        return out.sortedByDescending { it.score }
    }

    /** "Kaun sa — Rahul Sharma ya Rahul Verma?" → [go] with the one he picks (voice or chip tap). */
    private fun clarify(choices: List<ContactPick.Cand>, go: (Contact) -> Unit) {
        val names = choices.map { it.name }
        val q = RiskPolicy.whichOne(names)
        try { J1Hud.choices(names) } catch (_: Throwable) {}
        try { RiskUi.result("❓ $q", null) } catch (_: Throwable) {}
        Assistant.ask(q) { a ->
            try { J1Hud.choices(emptyList()) } catch (_: Throwable) {}
            when (val i = ContactAnswer.pick(a, names)) {
                null -> say("Samjha nahi, naam dobara bolo.")
                -1 -> say("Theek hai, chhod diya.")
                else -> choices[i].let { go(Contact(it.name, it.number, 0)) }
            }
        }
    }

    private fun dial(number: String, label: String) {
        val uri = Uri.parse("tel:" + Uri.encode(number))
        if (granted(Manifest.permission.CALL_PHONE)) {
            // v1.53: no question for a saved contact — a short "✋ Ruko" window while JARVIS says it, then the call goes
            val slot = RiskUndo.hold("$label ko call") { Assistant.stopSpeaking(); say("Theek hai, call nahi kiya.") }
            try { RiskUi.result("📞 $label ko call kar raha hoon…", slot) } catch (_: Throwable) {}
            val t0 = System.currentTimeMillis()
            say("${label} ko call kar raha hoon.") {
                Assistant.main.postDelayed({
                    if (RiskUndo.proceed(slot)) { if (!launch(Intent(Intent.ACTION_CALL, uri))) launch(Intent(Intent.ACTION_DIAL, uri)) }
                }, (GRACE_MS - (System.currentTimeMillis() - t0)).coerceIn(0L, GRACE_MS))
            }
        } else {
            launch(Intent(Intent.ACTION_DIAL, uri))
            say("Phone permission nahi hai, isliye dialer khol diya. Call button dabao.")
        }
    }

    // ------------------------------------------------------------------ WhatsApp
    private fun waPackage(): String? {
        val pm = ctx.packageManager
        for (p in listOf("com.whatsapp", "com.whatsapp.w4b")) {
            try { pm.getPackageInfo(p, 0); return p } catch (_: Exception) {}
        }
        return null
    }

    fun waNumber(raw: String): String {
        var d = raw.filter { it.isDigit() || it == '+' }
        if (d.startsWith("+")) return d.drop(1)
        d = d.trimStart('0')
        if (d.length == 10) d = "91$d"
        return d
    }

    private fun waMessage(spoken: String, message0: String?) {
        val message = WaBody.clean(message0)   // v2.0.0: connector words ("pe", "ki") and send verbs never go into the text
        // v1.1: "Rahul ko WhatsApp pe bhejo" right after making an image / 3D model = send that creation
        if (message.isNullOrBlank() && Creations.recent(15 * 60_000L) != null && Regex("(?:bhej|send|share|forward)").containsMatchIn(Assistant.lastHeard.lowercase())) { sendLast(SendVia.WHATSAPP, spoken); return }
        if (!RiskPolicy.looksLikeNumber(spoken) && !granted(Manifest.permission.READ_CONTACTS)) { contactOrSay(spoken); return }
        // v1.53 "kam poochho": saved contact + clear match = send on the first command (✋ Ruko window, then "✅ bhej diya: …").
        // Asks only for big things (new number, group, OTP/password/bank text, location…); unclear contact = "kaun sa — A ya B?" (clarification).
        // Old rules (v1.5 unsure match, v1.39 per-contact confirm) are what "Har baar" mode keeps.
        val cands = if (RiskPolicy.looksLikeNumber(spoken)) emptyList() else candidates(spoken)
        val must = cands.firstOrNull()?.let { try { ConnectStore.mustConfirm(it.name) } catch (_: Throwable) { false } } ?: false
        when (val p = MsgFlow.message(spoken, message, cands, must)) {
            is MsgFlow.Plan.NotFound -> say("Contacts mein \"$spoken\" nahi mila.")
            is MsgFlow.Plan.NeedText -> Assistant.ask("${p.name} ko kya message bhejna hai?") { m -> waMessage(if (RiskPolicy.looksLikeNumber(spoken)) spoken else p.name, m) }
            is MsgFlow.Plan.Clarify -> clarify(p.choices) { c -> sendWa(c, message.orEmpty()) }
            is MsgFlow.Plan.Ask -> RiskAsk.ask("${p.name} ko \"${message.orEmpty().take(80)}\" bhejun?", p.act, { sendWa(Contact(p.name, p.number, 0), message.orEmpty()) }, { say("Theek hai, nahi bheja.") })
            is MsgFlow.Plan.Send -> sendWa(Contact(p.name, p.number, 0), message.orEmpty())
        }
    }

    /** v1.21 multi-step "mummy ko message draft kar": opens the chat with the text typed, NEVER auto-sends (he taps send). */
    fun waDraft(spoken: String, message: String?) {
        val c = contactOrSay(spoken) ?: return
        if (message.isNullOrBlank()) { Assistant.ask("${c.name} ko kya likhna hai? Main sirf draft karunga, bhejunga nahi.") { m -> openDraft(c, m) }; return }
        openDraft(c, message)
    }
    private fun openDraft(c: Contact, message: String) {
        val pkg = waPackage() ?: run { say("Phone mein WhatsApp nahi mila."); return }
        if (!launch(Intent(Intent.ACTION_VIEW, Uri.parse(WaSend.chatUrl(c.number, message))).setPackage(pkg))) { say("WhatsApp khul nahi paya."); return }
        say("${c.name} ka draft ready hai. Bhejna ho to send khud dabana.")
    }

    private fun sendWa(c: Contact, message: String) {
        val pkg = waPackage()
        if (pkg == null) { say("Phone mein WhatsApp nahi mila."); return }
        val url = WaSend.chatUrl(c.number, message)   // v1.5: %20 not '+' (some WhatsApp builds showed literal pluses)
        val i = Intent(Intent.ACTION_VIEW, Uri.parse(url)).setPackage(pkg)
        val a11y = JarvisAccessibilityService.instance
        val auto = a11y != null && Prefs.autoSendWhatsApp
        if (auto) {
            // v1.53: no "bhejun?" for a saved contact — "📤 bhej raha hoon … [✋ Ruko]" for a moment, then it goes; result "✅ … ko bhej diya: …"
            val slot = RiskUndo.hold("${c.name} ko message") { Assistant.stopSpeaking(); say("Ruk gaya, ${c.name} ko nahi bheja.") }
            try { RiskUi.result("📤 ${c.name} ko bhej raha hoon: “${message.take(80)}”", slot) } catch (_: Throwable) {}
            val t0 = System.currentTimeMillis()
            say("${c.name} ko bhej raha hoon.") {
                Assistant.main.postDelayed({
                    if (!RiskUndo.proceed(slot)) return@postDelayed
                    lastWaName = c.name; lastWaText = message
                    JarvisAccessibilityService.armWhatsAppSend(pkg)
                    if (!launch(i)) { say("WhatsApp khul nahi paya."); return@postDelayed }
                    Assistant.addLog("Friday", "WhatsApp → ${c.name}: $message")
                }, (GRACE_MS - (System.currentTimeMillis() - t0)).coerceIn(0L, GRACE_MS))
            }
            return
        }
        if (!launch(i)) { say("WhatsApp khul nahi paya."); return }
        say("${c.name} ki chat mein message likh diya, Send dabao. Auto-send ke liye Screen Control on karo: Settings, Apps, Friday, teen dot, Allow restricted settings, phir Accessibility mein Friday Screen Control on.")
    }

    /** Called by the accessibility service after it pressed Send (or gave up). */
    fun onWhatsAppSent(ok: Boolean) {
        val who = lastWaName; val txt = lastWaText; lastWaName = null; lastWaText = null
        val buddy = try { DeskBuddyRunner.signal(DeskBuddyTasks.Kind.WA_SEND, ok) } catch (_: Throwable) { false }   // v1.66: Desk Buddy says "Bhej diya sir 😌" and comes back
        if (ok && who != null && txt != null) {
            val line = RiskUndo.sentLine(who, txt)
            try { RiskUi.result(line, null) } catch (_: Throwable) {}
            Assistant.addLog("Friday", line); if (!buddy) Assistant.say("Bhej diya, $name.", log = false)
        } else if (buddy) return
        else if (ok) say("Message bhej diya, $name.") else say("Send button nahi mila, khud Send dabao.")
    }
    /** v1.53: the "✋ Ruko" window before a message / call leaves (also how long JARVIS speaks "bhej raha hoon"). */
    const val GRACE_MS = 2500L
    @Volatile private var lastWaName: String? = null
    @Volatile private var lastWaText: String? = null

    private fun waCall(spoken: String, video: Boolean) {
        if (!granted(Manifest.permission.READ_CONTACTS)) { say("Contacts ki permission chahiye."); return }
        val q = TextUtil.plain(spoken)
        val mime = if (video) "vnd.android.cursor.item/vnd.com.whatsapp.video.call" else "vnd.android.cursor.item/vnd.com.whatsapp.voip.call"
        var bestId = -1L
        var bestName = ""
        var bestScore = 0.0
        try {
            ctx.contentResolver.query(
                ContactsContract.Data.CONTENT_URI,
                arrayOf(ContactsContract.Data._ID, ContactsContract.Data.DISPLAY_NAME),
                ContactsContract.Data.MIMETYPE + "=?", arrayOf(mime), null
            )?.use { c ->
                while (c.moveToNext()) {
                    val n = c.getString(1) ?: continue
                    val sc = TextUtil.matchScore(q, n)
                    if (sc > bestScore) { bestScore = sc; bestId = c.getLong(0); bestName = n }
                }
            }
        } catch (_: Exception) {}
        val pkg = waPackage()
        if (bestId >= 0 && bestScore >= 0.7 && pkg != null) {
            val i = Intent(Intent.ACTION_VIEW)
                .setDataAndType(Uri.parse("content://com.android.contacts/data/$bestId"), mime)
                .setPackage(pkg)
            PowerPack.confirmCall(bestName, whatsapp = true, video = video) {
                say("$bestName ko WhatsApp ${if (video) "video " else ""}call kar raha hoon.") {
                    if (!launch(i)) waCallViaChat(bestName, findContact(bestName)?.number, pkg, video)
                }
            }
            return
        }
        // fallback (v1.14): open the chat and let Screen Control tap the call button
        val c = findContact(spoken)
        if (c != null && pkg != null) PowerPack.confirmCall(c.name, whatsapp = true, video = video) { waCallViaChat(c.name, c.number, pkg, video) }
        else say("\"$spoken\" WhatsApp contacts mein nahi mila.")
    }

    /** Opens the WhatsApp chat; with Screen Control on, taps its voice/video call button. */
    private fun waCallViaChat(name: String, number: String?, pkg: String, video: Boolean) {
        if (number == null) { say("$name ka number nahi mila."); return }
        val a11y = JarvisAccessibilityService.instance
        if (a11y != null) JarvisAccessibilityService.armWaCall(pkg, video)
        launch(Intent(Intent.ACTION_VIEW, Uri.parse("https://api.whatsapp.com/send?phone=${waNumber(number)}")).setPackage(pkg))
        if (a11y != null) Assistant.addLog("Friday", "WhatsApp → $name: call button dhund raha hoon…")
        else say("$name ki WhatsApp chat khol di, call button dabao. Auto call ke liye Screen Control on karo.")
    }

    // ------------------------------------------------------------------ torch
    private var torchOn = false
    private var torchCallbackSet = false

    private fun torch(on: Boolean?) {
        val cm = ctx.getSystemService(Context.CAMERA_SERVICE) as CameraManager
        try {
            if (!torchCallbackSet) {
                cm.registerTorchCallback(object : CameraManager.TorchCallback() {
                    override fun onTorchModeChanged(cameraId: String, enabled: Boolean) { torchOn = enabled }
                }, Assistant.main)
                torchCallbackSet = true
            }
            val id = cm.cameraIdList.firstOrNull { cm.getCameraCharacteristics(it).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true }
            if (id == null) { say("Is phone mein flash nahi mila."); return }
            val target = on ?: !torchOn
            cm.setTorchMode(id, target)
            torchOn = target
            say(if (target) Masti.maybe("Torch on.", Masti.Ev.TORCH) else "Torch off.")
            // v1.53: AUTO + 4 s Undo
            try { RiskUi.result(if (target) "✅ Torch ON" else "✅ Torch OFF", RiskUndo.offer("Torch") { torch(!target) }) } catch (_: Throwable) {}
        } catch (e: Exception) {
            say("Torch abhi use nahi ho sakti, shayad camera chal raha hai.")
        }
    }

    // ------------------------------------------------------------------ volume / brightness
    private fun volume(op: Level, pct: Int?) {
        val am = ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val st = AudioManager.STREAM_MUSIC
        val max = am.getStreamMaxVolume(st)
        val before = try { am.getStreamVolume(st) } catch (_: Throwable) { -1 }
        try {
            when (op) {
                Level.UP -> repeat(2) { am.adjustStreamVolume(st, AudioManager.ADJUST_RAISE, if (it == 1) AudioManager.FLAG_SHOW_UI else 0) }
                Level.DOWN -> repeat(2) { am.adjustStreamVolume(st, AudioManager.ADJUST_LOWER, if (it == 1) AudioManager.FLAG_SHOW_UI else 0) }
                Level.MUTE -> am.adjustStreamVolume(st, AudioManager.ADJUST_MUTE, AudioManager.FLAG_SHOW_UI)
                Level.UNMUTE -> am.adjustStreamVolume(st, AudioManager.ADJUST_UNMUTE, AudioManager.FLAG_SHOW_UI)
                Level.MAX -> am.setStreamVolume(st, max, AudioManager.FLAG_SHOW_UI)
                Level.MIN -> am.setStreamVolume(st, 1, AudioManager.FLAG_SHOW_UI)
                Level.SET, Level.AUTO -> am.setStreamVolume(st, Math.round((pct ?: 50) / 100f * max), AudioManager.FLAG_SHOW_UI)
            }
            val now = Math.round(am.getStreamVolume(st) * 100f / max)
            if (before >= 0) try { RiskUi.result("✅ Volume $now%", RiskUndo.offer("Volume") {
                try { if (op == Level.MUTE) am.adjustStreamVolume(st, AudioManager.ADJUST_UNMUTE, 0); am.setStreamVolume(st, before, AudioManager.FLAG_SHOW_UI) } catch (_: Throwable) {} }) } catch (_: Throwable) {}
            if (op == Level.MUTE) Assistant.addLog("Friday", "Volume muted").also { Assistant.resumeWake() }
            else say("Volume $now percent.")
        } catch (e: SecurityException) {
            say("Do Not Disturb on hai, isliye volume change nahi hua.")
        }
    }

    private fun brightness(op: Level, pct: Int?) {
        if (!Settings.System.canWrite(ctx)) {
            say("Brightness ke liye 'Modify system settings' permission chahiye. Khol raha hoon, Friday ko allow karo.") {
                launch(Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:" + ctx.packageName)))
            }
            return
        }
        val cr = ctx.contentResolver
        try {
            if (op == Level.AUTO) {
                Settings.System.putInt(cr, Settings.System.SCREEN_BRIGHTNESS_MODE, Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC)
                say("Auto brightness on.")
                return
            }
            Settings.System.putInt(cr, Settings.System.SCREEN_BRIGHTNESS_MODE, Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL)
            val cur = Settings.System.getInt(cr, Settings.System.SCREEN_BRIGHTNESS, 128)
            val curPct = Math.round(cur * 100f / 255f)
            val newPct = when (op) {
                Level.UP -> (curPct + 25).coerceAtMost(100)
                Level.DOWN -> (curPct - 25).coerceAtLeast(5)
                Level.MAX -> 100
                Level.MIN, Level.MUTE -> 5
                else -> (pct ?: 50).coerceIn(1, 100)
            }
            Settings.System.putInt(cr, Settings.System.SCREEN_BRIGHTNESS, Math.round(newPct / 100f * 255f).coerceIn(1, 255))
            say("Brightness $newPct percent.")
        } catch (e: Exception) {
            say("Brightness change nahi ho payi.")
        }
    }

    // ------------------------------------------------------------------ settings panels
    private fun panel(p: PanelType, raw: String = "") {
        // v1.61.3 (fix 8): "wifi / bluetooth / data / hotspot / airplane on|off karo" — with Screen Control: Quick Settings → tap the tile (only if needed)
        val want = PhoneToggles.wantOn(raw)
        val names = PhoneToggles.TILES[p]
        val s = JarvisAccessibilityService.instance
        if (s != null && want != null && names != null) {
            val lbl = when (p) { PanelType.WIFI -> "WiFi"; PanelType.BLUETOOTH -> "Bluetooth"; PanelType.INTERNET -> "Mobile data"; PanelType.HOTSPOT -> "Hotspot"; PanelType.AIRPLANE -> "Airplane mode"; else -> "Location" }
            PhoneToggles.tile(s, names, want, lbl) { ok -> if (!ok) panelOpen(p, true) }
            return
        }
        panelOpen(p, want != null && names != null)
    }
    private fun panelOpen(p: PanelType, asked: Boolean) {
        val (intent, label) = when (p) {
            PanelType.WIFI -> (if (Build.VERSION.SDK_INT >= 29) Intent(Settings.Panel.ACTION_WIFI) else Intent(Settings.ACTION_WIFI_SETTINGS)) to "WiFi"
            PanelType.BLUETOOTH -> Intent(Settings.ACTION_BLUETOOTH_SETTINGS) to "Bluetooth"
            PanelType.INTERNET -> (if (Build.VERSION.SDK_INT >= 29) Intent(Settings.Panel.ACTION_INTERNET_CONNECTIVITY) else Intent(Settings.ACTION_DATA_ROAMING_SETTINGS)) to "Internet"
            PanelType.HOTSPOT -> Intent().setComponent(ComponentName("com.android.settings", "com.android.settings.TetherSettings")) to "Hotspot"
            PanelType.LOCATION -> Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS) to "Location"
            PanelType.AIRPLANE -> Intent(Settings.ACTION_AIRPLANE_MODE_SETTINGS) to "Airplane mode"
            PanelType.SETTINGS -> Intent(Settings.ACTION_SETTINGS) to "Settings"
            PanelType.DISPLAY -> Intent(Settings.ACTION_DISPLAY_SETTINGS) to "Display"
            PanelType.SOUND -> Intent(Settings.ACTION_SOUND_SETTINGS) to "Sound"
        }
        val ok = launch(intent) || (p == PanelType.HOTSPOT && launch(Intent(Settings.ACTION_WIRELESS_SETTINGS)))
        // v1.61.3: an app can't flip these on Android 10+ — say it once, and how JARVIS can do it himself
        if (ok && p == PanelType.SETTINGS) { say("Phone ki Settings khol di."); return }
        if (ok) say(if (asked) "$label settings khol di, yahan switch dabao. Main khud on/off karun, iske liye Screen Control on karo." else "$label settings khol di, yahan se on ya off karo.") else say("$label settings nahi khuli.")
    }

    // ------------------------------------------------------------------ global actions
    private fun global(g: GlobalAction) {
        val s = needA11y() ?: return
        val action = when (g) {
            GlobalAction.SCREENSHOT -> if (Build.VERSION.SDK_INT >= 28) AccessibilityService.GLOBAL_ACTION_TAKE_SCREENSHOT else -1
            GlobalAction.HOME -> AccessibilityService.GLOBAL_ACTION_HOME
            GlobalAction.BACK -> AccessibilityService.GLOBAL_ACTION_BACK
            GlobalAction.RECENTS -> AccessibilityService.GLOBAL_ACTION_RECENTS
            GlobalAction.NOTIFICATIONS -> AccessibilityService.GLOBAL_ACTION_NOTIFICATIONS
            GlobalAction.QUICK_SETTINGS -> AccessibilityService.GLOBAL_ACTION_QUICK_SETTINGS
            GlobalAction.LOCK -> if (Build.VERSION.SDK_INT >= 28) AccessibilityService.GLOBAL_ACTION_LOCK_SCREEN else -1
            GlobalAction.POWER -> AccessibilityService.GLOBAL_ACTION_POWER_DIALOG
        }
        if (action < 0) { say("Ye is Android version pe nahi hota."); return }
        val run = { s.global(action) }
        when (g) {
            // speak first, then act (screenshot without our HUD text, lock after the voice)
            GlobalAction.SCREENSHOT -> { Assistant.addLog("Friday", "Screenshot le liya."); Assistant.main.postDelayed({ run(); Assistant.resumeWake() }, 700) }
            GlobalAction.LOCK -> say("Screen lock kar raha hoon.") { run() }
            else -> { if (!run()) say("Ye action nahi ho paya.") else Assistant.resumeWake() }
        }
    }

    // ------------------------------------------------------------------ info
    private fun battery() {
        val bm = ctx.getSystemService(Context.BATTERY_SERVICE) as BatteryManager
        var pct = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
        if (pct !in 0..100) {
            val i = ctx.registerReceiver(null, android.content.IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            pct = if (i != null) i.getIntExtra(BatteryManager.EXTRA_LEVEL, 0) * 100 / i.getIntExtra(BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1) else 0
        }
        val charging = bm.isCharging
        say("Battery $pct percent hai" + if (charging) ", aur charging chal rahi hai." else ".")
    }

    private fun alarm(a: Cmd.Alarm) {
        var h = a.hour
        var m = a.minute
        if (a.inMinutes != null) {
            val c = Calendar.getInstance().apply { add(Calendar.MINUTE, a.inMinutes) }
            h = c.get(Calendar.HOUR_OF_DAY); m = c.get(Calendar.MINUTE)
        }
        if (h == null) {
            Assistant.ask("Kitne baje ka alarm lagaun?") { ans ->
                val c = CommandParser.alarm(TextUtil.normalize(ans))
                if (c is Cmd.Alarm && (c.hour != null || c.inMinutes != null)) alarm(c) else say("Time samajh nahi aaya.")
            }
            return
        }
        val i = Intent(AlarmClock.ACTION_SET_ALARM)
            .putExtra(AlarmClock.EXTRA_HOUR, h)
            .putExtra(AlarmClock.EXTRA_MINUTES, m)
            .putExtra(AlarmClock.EXTRA_MESSAGE, "Friday")
            .putExtra(AlarmClock.EXTRA_SKIP_UI, true)
        val label = String.format(Locale.ENGLISH, "%d:%02d %s", if (h % 12 == 0) 12 else h % 12, m, if (h < 12) "AM" else "PM")
        if (launch(i)) say("$label ka alarm laga diya.") else say("Clock app nahi mila, alarm nahi laga.")
    }

    private fun timer(seconds: Int) {
        if (seconds <= 0) {
            Assistant.ask("Kitne minute ka timer?") { ans ->
                val s = CommandParser.duration(TextUtil.normalize(ans)).let { if (it == 0) (TextUtil.firstInt(TextUtil.wordsToDigits(TextUtil.normalize(ans))) ?: 0) * 60 else it }
                if (s > 0) timer(s) else say("Samajh nahi aaya.")
            }
            return
        }
        val i = Intent(AlarmClock.ACTION_SET_TIMER)
            .putExtra(AlarmClock.EXTRA_LENGTH, seconds)
            .putExtra(AlarmClock.EXTRA_MESSAGE, "Friday")
            .putExtra(AlarmClock.EXTRA_SKIP_UI, true)
        val label = when {
            seconds % 3600 == 0 -> "${seconds / 3600} ghante"
            seconds >= 60 && seconds % 60 == 0 -> "${seconds / 60} minute"
            seconds > 60 -> "${seconds / 60} minute ${seconds % 60} second"
            else -> "$seconds second"
        }
        if (launch(i)) say("$label ka timer start.") else say("Clock app nahi mila, timer nahi laga.")
    }

    @SuppressLint("MissingPermission") // checked on the next line
    fun cacheLocation() {
        if (!granted(Manifest.permission.ACCESS_COARSE_LOCATION)) return
        try {
            val lm = ctx.getSystemService(Context.LOCATION_SERVICE) as LocationManager
            var best: Location? = null
            for (p in lm.getProviders(true)) {
                val l = try { lm.getLastKnownLocation(p) } catch (_: SecurityException) { null } ?: continue
                if (best == null || l.time > best.time) best = l
            }
            if (best != null) { Prefs.lastLat = best.latitude; Prefs.lastLon = best.longitude; return }
            if (Build.VERSION.SDK_INT >= 30) {
                val prov = if (lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER)) LocationManager.NETWORK_PROVIDER else LocationManager.GPS_PROVIDER
                lm.getCurrentLocation(prov, null, ctx.mainExecutor) { l -> if (l != null) { Prefs.lastLat = l.latitude; Prefs.lastLon = l.longitude } }
            }
        } catch (_: Exception) {}
    }

    private fun weather(city: String?) {
        Assistant.thinking(true)
        val askedCity = city?.takeIf { it.length > 1 }
        Assistant.io.execute {
            try {
                cacheLocationOnMain()
                val target: Triple<Double, Double, String>? = when {
                    askedCity != null -> Weather.geocode(askedCity)
                        ?: if (!Prefs.lastLat.isNaN()) Triple(Prefs.lastLat, Prefs.lastLon, "aapke area") else Prefs.city.takeIf { it.isNotBlank() }?.let { Weather.geocode(it) }
                    !Prefs.lastLat.isNaN() -> Triple(Prefs.lastLat, Prefs.lastLon, if (Prefs.city.isNotBlank()) Prefs.city else "aapke area")
                    Prefs.city.isNotBlank() -> Weather.geocode(Prefs.city)
                    else -> null
                }
                if (target == null) {
                    Assistant.thinking(false)
                    say(if (askedCity != null) "$askedCity ka mausam nahi mila." else "Location nahi mili. Location permission do ya Settings mein apna city likh do.")
                    return@execute
                }
                val r = Weather.fetch(target.first, target.second, target.third)
                Assistant.thinking(false)
                say(Weather.speak(r))
            } catch (e: Exception) {
                Assistant.thinking(false)
                say("Weather nahi la paya, internet check karo.")
            }
        }
    }

    private fun cacheLocationOnMain() {
        if (Prefs.lastLat.isNaN()) Assistant.main.post { cacheLocation() }
    }

    private fun news(topic: String?) {
        Assistant.thinking(true)
        Assistant.io.execute {
            try {
                val hindi = Prefs.replyStyle == "hindi"
                val items = News.headlines(topic, hindi)
                Assistant.thinking(false)
                if (items.isEmpty()) { say("Abhi koi news nahi mili."); return@execute }
                val intro = if (topic.isNullOrBlank()) "Aaj ki top headlines:" else "$topic ki latest news:"
                Assistant.addLog("Friday", intro + "\n" + items.mapIndexed { i, s -> "${i + 1}. $s" }.joinToString("\n"))
                Assistant.say(intro + " " + items.joinToString(". ") { it } + ".", log = false)
            } catch (e: Exception) {
                Assistant.thinking(false)
                say("News nahi la paya, internet check karo.")
            }
        }
    }

    private fun youtube(q: String) {
        AppActions.youtube(q)   // v1.5: resolves the first video and PLAYS it (old search-only path below = fallback)
    }

    fun youtubeSearchOnly(q: String) {
        val url = "https://www.youtube.com/results?search_query=" + Net.enc(q)
        val i = Intent(Intent.ACTION_SEARCH).setPackage("com.google.android.youtube").putExtra("query", q)
        if (launch(i) || launch(Intent(Intent.ACTION_VIEW, Uri.parse(url)))) say("YouTube pe $q laga raha hoon.")
        else say("YouTube nahi khula.")
    }

    private fun web(q: String) {
        val i = Intent(Intent.ACTION_WEB_SEARCH).putExtra("query", q)
        if (launch(i) || launch(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com/search?q=" + Net.enc(q))))) say("Google pe $q search kar raha hoon.")
        else say("Browser nahi khula.")
    }

    private fun readScreen() {
        // v1.37: Screen Control on → the full reader (screen text + OCR + Gemini vision, secure screens refused) with the HUD card
        if (JarvisAccessibilityService.instance != null || AssistOverlay.freshScreen() == null) { PowerPack.analyzeScreen(Assistant.lastHeard.ifBlank { "Screen pe kya hai" }); return }
        // v1.4: when invoked as the default assistant, the system hands us the screen's text (no Screen Control needed)
        val text = AssistOverlay.freshScreen() ?: (needA11y() ?: return).screenText()
        if (text.isBlank()) { say("Screen pe padhne layak text nahi mila."); return }
        if (Prefs.apiKey.isBlank()) { say("Screen pe likha hai: " + text.take(400)); return }
        ai("Here is the text currently visible on my phone screen. Briefly tell me what is on it and anything important (2-3 sentences):\n\n" + text.take(3500), remember = false, display = "Screen analysis")
    }

    // ------------------------------------------------------------------ v1.1 creations
    @Volatile private var busyCreating = false

    private fun genImage(prompt: String, via: SendVia?, to: String?) {
        if (prompt.isBlank()) { Assistant.ask("Kis cheez ki image banau, $name?") { a -> genImage(CommandParser.clean(a), via, to) }; return }
        if (IshaBoss.active() && via == null && !OverlayJobs.inOverlay()) { TaskHub.delegate(ctx, TaskHubCore.Kind.IMAGE, prompt); return }   // v1.67: FRIDAY draws in the background
        if (busyCreating) { say("Ek cheez already ban rahi hai, thoda ruko."); return }
        busyCreating = true
        say("Bana ${rh()} hoon $name, 15 se 30 second lagenge.")
        Assistant.thinking(true)
        Assistant.io.execute {
            try {
                val c = ImageGen.make(prompt) { p -> say(p) }
                Assistant.post {
                    busyCreating = false
                    Assistant.thinking(false)
                    if (OverlayJobs.inOverlay()) { OverlayJobs.showImage(c); afterCreated(c, via, to, "Sir, task done. Image ready hai, overlay pe dekh lo") }   // v1.50: no app screen
                    else { launch(Intent(ctx, ImageActivity::class.java).putExtra(ImageActivity.EXTRA_ID, c.id))
                    afterCreated(c, via, to, "Image ready hai $name") }
                }
            } catch (e: Exception) {
                Assistant.post {
                    busyCreating = false
                    Assistant.thinking(false)
                    Assistant.addLog("SYS", "Image error: ${e.message?.take(100)}")
                    say("Image nahi ban payi, free server abhi busy hai ya internet slow hai. Ek minute baad dobara bolo.")
                }
            }
        }
    }

    /** v1.15: open the 3D Scene Studio, building [prompt] if given (Gemini one call, offline composer otherwise). */
    private fun scene3D(prompt: String) {
        val i = Intent(ctx, SceneActivity::class.java); if (prompt.isNotBlank()) i.putExtra(SceneActivity.EXTRA_PROMPT, prompt)
        say(if (prompt.isBlank()) "3D Scene Studio khol ${rh()} hoon, $name. Bolo kaisa scene chahiye." else "Poora 3D scene bana ${rh()} hoon, $name. Kuch second.")
        if (!launch(i)) say("3D Scene screen khul nahi payi. Friday app khol ke dobara bolo.")
    }

    private fun gen3D(subject: String, via: SendVia?, to: String?, hq: Boolean = false) {
        if (subject.isBlank()) { Assistant.ask("Kis cheez ka 3D model banau, $name?") { a -> gen3D(CommandParser.clean(a), via, to, hq) }; return }
        if (busyCreating) { say("Ek cheez already ban rahi hai, thoda ruko."); return }
        if (via == null && !hq && OverlayJobs.inOverlay()) { OverlayJobs.model3D(subject); return }   // v1.50: from the overlay = background + "🧊 3D dekho" on the card
        val c = Creations.new(Creation.KIND_MODEL, subject, subject)
        pendingSend[c.id] = via to to
        val note = if (Prefs.apiKey.isBlank() && !hq) " Gemini key nahi hai, isliye basic quality banega. Settings mein key daalo toh best banega." else ""
        say(if (hq) "HQ 3D model bana ${rh()} hoon $name, pehle photo banegi phir usse 3D, 1 se 2 minute lagenge." else "3D model bana ${rh()} hoon $name, 20 se 40 second lagenge.$note")
        if (!launch(Intent(ctx, Model3DActivity::class.java).putExtra(Model3DActivity.EXTRA_ID, c.id).putExtra(Model3DActivity.EXTRA_HQ, hq))) {
            say("3D screen khul nahi payi. Friday app khol ke dobara bolo.")
        }
    }

    /** id -> (via, to) the user asked for in the same sentence ("... aur WhatsApp pe bhejo"). */
    val pendingSend = HashMap<String, Pair<SendVia?, String?>>()

    /** Called by Model3DActivity once the model is built and exported. */
    fun on3DReady(c: Creation) {
        val (via, to) = pendingSend.remove(c.id) ?: return
        afterCreated(c, via, to, "3D model ready hai $name, ungli se ghuma ke dekho")
    }

    fun on3DFailed(c: Creation, why: String) {
        pendingSend.remove(c.id)
        Assistant.addLog("SYS", "3D error: ${why.take(120)}")
        say(when {
            why.contains("bad key") -> "Gemini key galat lag rahi hai, Settings mein check karo."
            why.contains("quota") || why.contains("429") || why.contains("402") -> "Free AI limit abhi khatam hai, thodi der baad 3D model try karo."
            else -> "3D model nahi ban paya, $name. Thoda simple naam se dobara bolo, jaise 3D car ya 3D chair."
        })
    }

    private fun afterCreated(c: Creation, via: SendVia?, to: String?, ready: String) {
        if (via != null) {
            say("$ready. ${if (via == SendVia.WHATSAPP) "WhatsApp" else "Email"} pe bhej raha hoon.") { Sender.send(c, via, to) }
            return
        }
        Assistant.ask("$ready. WhatsApp pe bheju ya email karu?") { a ->
            val ch = CommandParser.sendChoice(a)
            if (ch == null) say("Theek hai, gallery mein save hai. Baad mein bolo WhatsApp pe bhejo.")
            else Sender.send(c, ch.first, ch.second)
        }
    }

    // ------------------------------------------------------------------ v1.3
    private fun parts3D() {
        val m = Creations.all().firstOrNull { it.isModel && (it.glb.exists() || it.code.exists()) }
        if (m == null) { say("Pehle koi 3D model banao $name, jaise bolo 3D car banao. Phir bolna parts mai convert kar do."); return }
        if (launch(Intent(ctx, Model3DActivity::class.java).putExtra(Model3DActivity.EXTRA_ID, m.id).putExtra(Model3DActivity.EXTRA_PARTS, true)))
            say("Ye lo, ${m.title} ke saare parts. Kisi bhi part pe tap karo ya bolo, wheel select karo.")
        else say("3D screen khul nahi payi. Friday app khol ke dobara bolo.")
    }

    private fun voiceSet(c: Cmd.VoiceSet) {
        if (c.openSettings) { launch(SettingsActivity.page(ctx, SettingsTree.VOICE)); say("Voice settings khol di, wahan voice choose karke test kar lo."); return }
        c.mode?.let { Prefs.voiceMode = it }
        c.voice?.let { if (Persona.isFriday) Prefs.fridayVoice = it else if (Persona.isEdith) Prefs.edithVoice = it else Prefs.naturalVoice = it }
        if (c.speedDelta != null || c.speed != null) {
            val natural = Prefs.voiceMode == "natural"
            val cur = if (natural) Prefs.naturalSpeed else Prefs.speechRate
            val nv = (c.speed ?: (cur + (c.speedDelta ?: 0f))).coerceIn(if (natural) 0.7f else 0.5f, if (natural) 1.4f else 1.8f)
            if (natural) Prefs.naturalSpeed = nv else Prefs.speechRate = nv
            say(if ((c.speedDelta ?: 0f) < 0) "Theek hai, ab thoda dheere bolunga." else if ((c.speedDelta ?: 0f) > 0) "Okay, ab thoda tez bolunga." else "Normal speed pe aa gaya.")
            return
        }
        when {
            c.test -> say("Haan $name, ye meri awaaz hai. Sab theek sunai de raha hai na?")
            c.mode == "phone" -> say("Theek hai, ab phone ki apni awaaz use karunga. Internet ke bina bhi chalegi.")
            c.voice != null -> say(when {
                EdgeTts.englishOnly(c.voice) -> "Done boss. This is my British voice. Hindi words may sound a bit English in this one."
                Persona.isFemale -> "Ho gaya $name, ab main is nayi awaaz mein bolungi."
                else -> "Ho gaya $name, ab main is nayi awaaz mein bolunga."
            })
            else -> say(if (NaturalVoice.online(ctx)) "Natural voice on hai $name. Ab main zyada insaan jaisa bolunga." else "Natural voice on kar di, par abhi internet nahi hai, isliye phone voice bolegi.")
        }
    }

    // ------------------------------------------------------------------ v1.4 FRIDAY
    /** Video work belongs to FRIDAY: if JARVIS is active, hand over out loud first. */
    private fun asFriday(work: () -> Unit) {
        if (Persona.isFriday) { work(); return }
        if (IshaBoss.active()) { if (IshaBoss.recentlyHanded()) work() else IshaBoss.hand(Persona.FRIDAY, false) { work() }; return }   // v1.67: FRIDAY works under ISHA
        say(PersonaRouter.handoffLine(Persona.FRIDAY, name, Prefs.persona, Masti.active, plain = "Ye kaam Friday karegi, $name.")) {
            Persona.set(Persona.FRIDAY)
            Assistant.say(Masti.line(Masti.Ev.HANDOFF_IN, "Haan boss, Friday here.")) { work() }
        }
    }

    private fun persona(c: Cmd.Persona) {
        val then = c.then?.takeIf { it.isNotBlank() }
        if (IshaBoss.active() && c.who != Persona.EDITH) {   // v1.67: "JARVIS!" / "Friday ko bulao" → ISHA answers for her team (boss logic)
            if (then != null) { Assistant.handleText(then, fromVoice = false, langDone = true); return }
            RouteProbe.hit("tool", "isha_status")
            say(TaskHubCore.statusLine(TaskHub.jobs(ctx), c.who))
            return
        }
        if (c.who == Persona.FRIDAY) {
            val was = Persona.isFriday
            Persona.set(Persona.FRIDAY)
            if (then != null) {
                val next = CommandParser.parse(then)
                if (!was) Assistant.say(Masti.line(Masti.Ev.HANDOFF_IN, "Haan boss, Friday here.")) { execute(next, then) } else execute(next, then)
            } else say(if (was) Masti.line(Masti.Ev.WAKE, "Haan boss, bolo. Friday sun rahi hai.")
                else if (Masti.active) Masti.line(Masti.Ev.HANDOFF_IN, "Haan boss, Friday here.") + " Video edit karna ho toh bolo: shorts bana do."
                else "Haan boss, Friday here. Video edit karna ho toh bolo: shorts bana do.")
        } else if (c.who == Persona.EDITH) {
            val was = Persona.isEdith
            Persona.set(Persona.EDITH)
            if (then != null) execute(CommandParser.parse(then), then)
            else say(if (was) Masti.line(Masti.Ev.WAKE, "Haan $name, Friday sun rahi hai. Batao kya banana hai.")
                else Masti.line(Masti.Ev.HANDOFF_IN, "Hi $name, Friday here.") + " Bolo kaisi website ya app chahiye, main code karke bana dungi.") {
                if (!MainActivityVisible.visible) launch(Intent(ctx, EdithActivity::class.java))   // v1.24: on the JARVIS home control switches in place
            }
        } else {
            val was = Persona.name == "JARVIS"
            Persona.set(Persona.JARVIS)
            if (then != null) execute(CommandParser.parse(then), then)
            else say(if (was) Masti.line(Masti.Ev.WAKE, "Friday yahin hai, $name.")
                else Masti.line(Masti.Ev.HANDOFF_IN, "Friday wapas online, $name.") + " Friday ya Friday ko bulana ho toh naam lo.")
        }
    }

    /** v1.13: JARVIS/FRIDAY hand website/app/code work to EDITH out loud, then open her screen with the request. */
    private fun edith(c: Cmd.Edith) {
        if (IshaBoss.active()) {   // v1.67: ISHA hands the build to JARVIS (background); she stays on screen and keeps talking
            val req = c.request?.trim().orEmpty()
            if (req.isEmpty()) {
                IshaBoss.noteHand()
                if (!launch(Intent(ctx, EdithActivity::class.java))) say("Friday ka builder khul nahi paya, sir.")
                else say("Website aur app builder khol diya, boss. Bolo kya banana hai, main khud karungi.")
                return
            }
            val running = TaskHub.running(ctx).lastOrNull { it.owner == Persona.JARVIS }
            if (running != null) { say("Boss, kaam ho raha hai: ${running.kind.noun} bana rahi hoon. Khatam hote hi agla kaam le lungi."); return }
            TaskHub.delegate(ctx, TaskHubCore.kindFor(req, Edith.wantsNativeApp(req)), req)
            return
        }
        val i = Intent(ctx, EdithActivity::class.java)
        c.request?.let { i.putExtra(EdithActivity.EXTRA_REQUEST, it) }
        val open = {
            if (!launch(i)) say("Friday ki screen khul nahi payi.")
            else if (c.request != null) say(Masti.maybeFor(Persona.EDITH, "Theek hai $name, bana rahi hoon. Preview screen pe dikhega.", Masti.Ev.BUILD_START))
            else say("Bolo $name, kya banana hai? Website, web app, ya koi tool.")
        }
        if (Persona.isEdith) { open(); return }
        say(PersonaRouter.handoffLine(Persona.EDITH, name, Prefs.persona, Masti.active, plain = "Ye kaam Friday karegi, $name.")) {
            Persona.set(Persona.EDITH)
            Assistant.say(Masti.lineFor(Persona.EDITH, Masti.Ev.HANDOFF_IN, "Hi, Friday here.")) { open() }
        }
    }

    private fun videoMeta() {
        val plan = AutoEditJob.last(ctx)?.plan
        if (plan == null || plan.title.isBlank()) { say("Pehle ek video edit karte hain, $name. Bolo: shorts bana do. Title, description aur hashtags main saath mein likh dungi."); return }
        launch(Intent(ctx, AutoEditActivity::class.java))
        say("Title hai: ${plan.title}. Description aur hashtags screen pe hain, copy button daba do.")
    }

    private fun sendLast(via: SendVia, to: String?) {
        val c = Creations.last()
        if (c == null) { say("Abhi tak koi image ya 3D model nahi banaya, $name. Bolo: ek sher ki image banao."); return }
        Sender.send(c, via, to)
    }

    // ------------------------------------------------------------------ AI
    private fun ai(text: String, remember: Boolean = true, display: String? = null) {
        if (Prefs.apiKey.isBlank()) {
            say("$name, AI jawab ke liye Gemini API key chahiye. Settings mein key daalo: aistudio.google.com par Get API key, Create, phir copy karke paste.")
            return
        }
        if (display != null) Assistant.addLog("SYS", display)
        Assistant.thinking(true)
        val battery = try { (ctx.getSystemService(Context.BATTERY_SERVICE) as BatteryManager).getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) } catch (_: Exception) { -1 }
        Assistant.io.execute {
            try {
                val reply = Gemini.ask(text, "Phone battery: $battery%.", remember)
                Assistant.thinking(false)
                say(reply)
            } catch (e: NetError) {
                Assistant.thinking(false)
                say(GeminiErr.hinglish(e))
            } catch (e: Exception) {
                Assistant.thinking(false)
                say("Internet nahi chal raha lagta, AI se connect nahi ho paya.")
            }
        }
    }

    // ---- v1.2 face mode
    private fun faceMode(on: Boolean) {
        val was = Prefs.faceMode
        Prefs.faceMode = on
        val l = Assistant.faceModeListener
        if (l != null) l(on)
        else if (on) launch(Intent(ctx, MainActivity::class.java))
        if (on) say(if (was) "Main yahin hoon $name, ye raha mera chehra." else "Ye raha mera chehra, $name.")
        else say(if (was) "Theek hai, wapas orb mode." else "Main pehle se orb mode mein hoon.")
    }
}
