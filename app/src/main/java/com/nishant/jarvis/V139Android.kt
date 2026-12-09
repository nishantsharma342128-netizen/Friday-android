package com.nishant.jarvis

import android.Manifest
import android.app.Activity
import android.content.ComponentName
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.database.Cursor
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.CalendarContract
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.provider.Settings
import android.speech.tts.TextToSpeech
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import java.io.File
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.TimeUnit

/**
 * v1.39 Android glue: the language layer (Auto / chosen language for hearing, Gemini replies and voice; ML Kit on-device
 * language-id; Gemini or offline word-list command translation) and the Connect-apps hub (cards, voice handlers, SAF folder,
 * calendar, notifications, YouTube RSS, share intents). Nothing leaves the phone except the Gemini call (his key) and the public RSS feed.
 */
object LangRuntime {
    private val main = Handler(Looper.getMainLooper())
    @Volatile private var app: Context? = null
    private fun sp() = app!!.getSharedPreferences("jarvis_v139", Context.MODE_PRIVATE)
    fun init(ctx: Context) { app = ctx.applicationContext }

    var mode: String
        get() = try { sp().getString("lang_mode", Langs.HINGLISH) ?: Langs.HINGLISH } catch (_: Throwable) { Langs.HINGLISH }
        set(v) { sp().edit().putString("lang_mode", v).apply(); turnLang = if (v == Langs.AUTO) (lastAuto ?: Langs.HINGLISH) else v; micFallback = false }
    var lastAuto: String?
        get() = try { sp().getString("lang_last_auto", null) } catch (_: Throwable) { null }
        set(v) { try { sp().edit().putString("lang_last_auto", v).apply() } catch (_: Throwable) {} }
    /** The language of the turn being answered (what Gemini replies in and how it is spoken). */
    @Volatile var turnLang: String = Langs.HINGLISH
    /** The phone's recognizer refused this language (error 12/13) → listen in en-IN this session, still reply in the language. */
    @Volatile var micFallback = false
    @Volatile var lastSource = ""

    fun active(): Boolean = mode != Langs.HINGLISH
    fun current(): Lang = Langs.of(if (mode == Langs.AUTO) turnLang else mode)

    // ------------------------------------------------------------------ detection
    /** Google's free on-device language-id (model via Play services). null when unavailable / unsure / slow. */
    fun mlKit(text: String, waitMs: Long = 900): String? = try {
        val client = com.google.mlkit.nl.languageid.LanguageIdentification.getClient()
        val tag = com.google.android.gms.tasks.Tasks.await(client.identifyLanguage(text), waitMs, TimeUnit.MILLISECONDS)
        Langs.fromMlKit(tag)
    } catch (_: Throwable) { null }

    /** Works out (and remembers) the language of [text]; blocking only when [allowMlKit] (never on the main thread). */
    fun noteTurn(text: String, allowMlKit: Boolean): String {
        val m = mode
        if (m != Langs.AUTO) { turnLang = Langs.byCode(m)?.code ?: Langs.HINGLISH; return turnLang }
        var g = LangDetect.detect(text)
        val latin = text.any { it in 'a'..'z' || it in 'A'..'Z' } && g.code in setOf(Langs.HINGLISH, "en", "es", "fr", "de", "pt", "it", "id", "ms", "tr", "vi", "pl", "nl", "sw", "fil")
        if (allowMlKit && latin && !g.sure) mlKit(text)?.let { g = LangDetect.Guess(it, true); lastSource = "ML Kit" } ?: run { lastSource = "offline" }
        val eff = LangPolicy.effective(m, g, lastAuto)
        turnLang = eff; lastAuto = eff
        return eff
    }

    // ------------------------------------------------------------------ hearing
    fun speechTag(): String {
        if (micFallback) return "en-IN"
        return when (val m = mode) {
            Langs.HINGLISH -> Prefs.speechLang
            Langs.AUTO -> Langs.byCode(lastAuto)?.takeIf { !it.isSpecial }?.speech ?: Prefs.speechLang
            else -> Langs.byCode(m)?.speech ?: Prefs.speechLang
        }
    }
    fun extraLangs(): Array<String> = (listOf("hi-IN", "en-IN") + (if (mode == Langs.AUTO) Langs.byCode(lastAuto)?.takeIf { !it.isSpecial }?.speech else null)).filterNotNull().distinct().filter { it != speechTag() }.toTypedArray()

    /** Recognizer error 12/13 for this language. Returns the line to log. */
    fun recognizerMissing(): String? {
        if (!active() || micFallback) return null
        micFallback = true
        val l = current()
        return "Phone ka mic ${l.hinglishName} abhi nahi samajhta (Google app → Settings → Voice → Languages mein ${l.name} add karo). Tab tak Hinglish/English mein bolo — jawab ${l.hinglishName} mein hi aayega."
    }

    // ------------------------------------------------------------------ Gemini line
    fun instruction(): String? = if (!active()) null else LangPolicy.instruction(turnLang, mode)

    // ------------------------------------------------------------------ voice
    /** Which language [text] should be spoken in, or null = the old Hinglish voice path. */
    fun speakLang(text: String): Lang? {
        if (!active()) return null
        val g = LangDetect.detect(text)
        val byText = Langs.byCode(g.code)?.takeIf { !it.isSpecial && it.code != "hi" && it.code != "en" }
        if (byText != null && (g.sure || byText.code == turnLang)) return byText
        val turn = Langs.byCode(turnLang)?.takeIf { !it.isSpecial && it.code != "hi" && it.code != "en" } ?: return null
        if (g.code == Langs.HINGLISH && g.sure) return null    // a Hinglish confirmation ("Torch on kar diya") keeps the Hinglish voice
        if (g.code == "en" && g.sure && turn.script != "Latin") return null
        return turn
    }

    fun phoneHas(tts: TextToSpeech?, tag: String): Boolean = try {
        val loc = Locale.forLanguageTag(tag)
        val r = tts?.isLanguageAvailable(loc) ?: TextToSpeech.LANG_NOT_SUPPORTED
        r >= TextToSpeech.LANG_AVAILABLE && (tts?.voices?.any { it.locale.language == loc.language && !it.features.contains(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED) } ?: true)
    } catch (_: Throwable) { false }

    private val asked = HashSet<String>()
    /** Opens the phone's "install voice data" screen once per language per run. */
    fun askInstall(code: String) {
        val ctx = app ?: return
        if (!asked.add(code)) return
        try { ctx.startActivity(Intent(TextToSpeech.Engine.ACTION_INSTALL_TTS_DATA).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (_: Exception) {
            try { ctx.startActivity(Intent("com.android.settings.TTS_SETTINGS").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (_: Exception) {}
        }
    }

    // ------------------------------------------------------------------ switching
    fun switchTo(code: String): Lang {
        val l = Langs.of(code)
        mode = l.code
        if (!l.isSpecial) turnLang = l.code
        if (l.code == Langs.AUTO) turnLang = Langs.HINGLISH
        if (l.code == Langs.HINGLISH) turnLang = Langs.HINGLISH
        try { ActionLog.add(ActionLog.Entry(System.currentTimeMillis(), ActionTrigger.now().source, "🌐 Bhasha: ${l.hinglishName}", l.name)) } catch (_: Throwable) {}
        return l
    }

    fun queryLine(): String = "Main ${Langs.REAL.size} bhashaon mein baat kar sakta hoon: " + Langs.REAL.joinToString(", ") { it.hinglishName.substringBefore(" (") } +
        ". Abhi: ${Langs.of(mode).hinglishName}. Badalne ke liye bolo jaise \"Tamil mein baat karo\" ya \"Auto language\"."

    /**
     * Voice / typed entry, before any router. true = taken ([cont] gets the text to route — translated when needed — on the main thread).
     */
    fun preprocess(text: String, cont: (String) -> Unit): Boolean {
        LangSwitch.parse(text)?.let { h ->
            val l = switchTo(h.code)
            Assistant.say(l.ok + (if (!l.isSpecial && l.voice == null) " (" + (LangPolicy.speak(l.code, Prefs.naturalVoice, false) { false }.note ?: "") + ")" else ""))
            return true
        }
        if (LangSwitch.isQuery(text)) { Assistant.say(queryLine()); return true }
        if (!active()) { turnLang = Langs.HINGLISH; return false }
        Thread {
            val code = noteTurn(text, allowMlKit = true)
            val routed = route(text, code)
            main.post { cont(routed) }
        }.start()
        return true
    }

    /** Text for the old routers: unchanged for Hinglish/Hindi/English; core actions via the offline list, else Gemini (his key). */
    fun route(text: String, code: String): String {
        if (code == Langs.HINGLISH || code == "hi" || code == "en") return text
        val l = Langs.of(code)
        // Already a Hinglish command inside the sentence? ("Jarvis torch on karo" while in Tamil mode)
        if (LangDetect.detect(text).let { it.code == Langs.HINGLISH && it.sure }) return text
        LangCmd.toHinglish(text)?.let { t -> log("${l.hinglishName} → \"$t\" (offline)"); return t }
        if (Prefs.apiKey.isBlank() || text.split(Regex("\\s+")).size > 16) return text
        return try {
            val r = LangTranslate.clean(com.nishant.jarvis.os.KarenAi.raw("v139android", LangTranslate.SYSTEM, LangTranslate.user(text, l.name), Gemini.CODE_MODELS, 120, 0.1, null))
            if (r != null) { log("${l.hinglishName} → \"$r\" (Gemini)"); r } else text
        } catch (_: Throwable) { text }
    }

    private fun log(s: String) { main.post { try { Assistant.addLog("SYS", "🌐 $s") } catch (_: Throwable) {} } }

    /** Telegram: switch / query lines (reply text) or null; also notes the turn language for the Gemini reply. */
    fun telegram(text: String): String? {
        LangSwitch.parse(text)?.let { h -> val l = switchTo(h.code); return "🌐 " + l.ok }
        if (LangSwitch.isQuery(text)) return "🌐 " + queryLine()
        noteTurn(text, allowMlKit = Looper.myLooper() != Looper.getMainLooper())
        return null
    }
}

/** Stored connector state (on-device only). */
object ConnectStore {
    private fun sp(ctx: Context) = ctx.getSharedPreferences("jarvis_v139", Context.MODE_PRIVATE)
    fun linked(ctx: Context): Set<String> = sp(ctx).getStringSet("linked", null)?.toSet() ?: setOf("youtube")
    fun link(ctx: Context, id: String, on: Boolean) { val s = linked(ctx).toMutableSet(); if (on) s.add(id) else s.remove(id); sp(ctx).edit().putStringSet("linked", s).apply() }
    fun folder(ctx: Context): FolderLink.Saved? = FolderLink.decode(sp(ctx).getString("drive_folder", null))
    fun setFolder(ctx: Context, f: FolderLink.Saved?) { sp(ctx).edit().putString("drive_folder", f?.let { FolderLink.encode(it) }).apply() }
    fun channels(ctx: Context): List<Pair<String, String>> {
        val raw = sp(ctx).getString("yt_channels", null) ?: return YtFeed.DEFAULTS
        return raw.split('\n').mapNotNull { l -> val p = l.split('\t'); if (p.size == 2 && p[1].startsWith("UC")) p[0] to p[1] else null }
    }
    fun setChannels(ctx: Context, l: List<Pair<String, String>>) { sp(ctx).edit().putString("yt_channels", l.joinToString("\n") { it.first + "\t" + it.second }).apply() }
    fun custom(ctx: Context): List<String> = (sp(ctx).getString("custom_apps", "") ?: "").split(',').map { it.trim() }.filter { it.isNotEmpty() }
    fun setCustom(ctx: Context, l: List<String>) { sp(ctx).edit().putString("custom_apps", l.distinct().joinToString(",")).apply() }
    var waConfirm: Boolean
        get() = AppCtx.get()?.let { sp(it).getBoolean("wa_confirm", true) } ?: true
        set(v) { AppCtx.get()?.let { sp(it).edit().putBoolean("wa_confirm", v).apply() } }
    fun autoSend(ctx: Context): Set<String> = sp(ctx).getStringSet("wa_auto", null)?.toSet() ?: emptySet()
    fun setAutoSend(ctx: Context, s: Set<String>) { sp(ctx).edit().putStringSet("wa_auto", s).apply() }
    /** Should JARVIS ask "bhejun?" before sending to [name]? (default yes, unless he turned auto-send on for that contact) */
    fun mustConfirm(name: String): Boolean {
        val ctx = AppCtx.get() ?: return true
        if (!waConfirm) return false
        val n = name.lowercase(Locale.ROOT).trim()
        return autoSend(ctx).none { val a = it.lowercase(Locale.ROOT).trim(); a.isNotEmpty() && (n == a || n.startsWith("$a ")) }
    }
}

/** Application context holder for code paths that don't get one. */
object AppCtx { @Volatile var ctx: Context? = null; fun get(): Context? = ctx }

object ConnectHub {
    private val main = Handler(Looper.getMainLooper())
    private fun say(s: String) = Assistant.say(s)
    /** Desktop UA: YouTube answers the mobile one with an empty page (checked on the box Oct 31). */
    @Volatile var fetchText: (String) -> String = { url -> Net.getUa(url, "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0 Safari/537.36") }

    /** RSS first; when YouTube's feed answers 404/500 (it does for his channels some days), the channel's public /videos + /shorts pages. */
    fun ytFeed(handle: String, id: String): YtFeed.Feed? {
        val rss = try { YtFeed.parse(fetchText(YtFeed.feedUrl(id)))?.takeIf { it.videos.isNotEmpty() } } catch (_: Exception) { null }
        if (rss != null) return rss
        val base = "https://www.youtube.com/" + (if (handle.startsWith("@")) handle else "channel/$id")
        val v = try { fetchText("$base/videos") } catch (_: Exception) { null }
        val s = try { fetchText("$base/shorts") } catch (_: Exception) { null }
        return YtPage.feed(v, s, handle, id)
    }

    fun installed(ctx: Context, pkg: String): Boolean = try { ctx.packageManager.getPackageInfo(pkg, 0); true } catch (_: Exception) { false }
    fun granted(ctx: Context, p: String) = ctx.checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED
    fun a11yOn(ctx: Context): Boolean = (Settings.Secure.getString(ctx.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: "").contains(ctx.packageName)

    fun env(ctx: Context): Connectors.Env = Connectors.Env(
        installed = Connectors.ALL.flatMap { it.pkgs }.filter { installed(ctx, it) }.toSet(),
        notif = try { JarvisNotifListener.enabled(ctx) } catch (_: Throwable) { false }, a11y = a11yOn(ctx), folder = ConnectStore.folder(ctx) != null,
        calendarPerm = granted(ctx, Manifest.permission.READ_CALENDAR), contactsPerm = granted(ctx, Manifest.permission.READ_CONTACTS),
        channels = ConnectStore.channels(ctx).size, linked = ConnectStore.linked(ctx), autopilot = AutopilotConnect.labels(ctx))

    private fun logAct(what: String, heard: String, ok: Boolean = true, why: String = "") {
        try { ActionLog.add(ActionLog.Entry(System.currentTimeMillis(), ActionTrigger.now().source, "🔗 $what", heard.take(60), ok, why)) } catch (_: Throwable) {}
    }
    private fun open(ctx: Context, i: Intent): Boolean = try { ctx.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); true } catch (_: Exception) { false }
    fun openHub(ctx: Context, action: String? = null, arg: String? = null) =
        open(ctx, Intent(ctx, ConnectionsActivity::class.java).apply { if (action != null) putExtra(ConnectionsActivity.EXTRA_ACTION, action); if (arg != null) putExtra(ConnectionsActivity.EXTRA_ARG, arg) })

    /** Voice / typed entry. */
    fun handle(ctx0: Context, ask: ConnectParser.Ask, heard: String) {
        val ctx = ctx0.applicationContext ?: ctx0
        when (ask) {
            is ConnectParser.Ask.OpenHub -> { openHub(ctx); say("Connect apps khol raha hoon. Jo app jodna hai uspe Connect dabao.") }
            is ConnectParser.Ask.ListConnected -> say(Connectors.summary(env(ctx), ConnectStore.custom(ctx).map { appLabel(ctx, it) }))
            is ConnectParser.Ask.Connect -> connect(ctx, ask.id)
            is ConnectParser.Ask.Disconnect -> { disconnect(ctx, ask.id); say("${Connectors.byId(ask.id)?.name ?: ask.id} disconnect kar diya. Phone pe kuch delete nahi hua.") }
            is ConnectParser.Ask.ReadNotifs -> say(readNotifs(ctx, ask.id))
            is ConnectParser.Ask.DriveSave -> driveSave(ctx, ask.what)
            is ConnectParser.Ask.DriveOpen -> driveOpen(ctx, ask.name)
            is ConnectParser.Ask.DriveList -> Thread { val s = driveList(ctx); main.post { say(s) } }.start()
            is ConnectParser.Ask.CalDay -> say(calDay(ctx, ask.offset, ask.label))
            is ConnectParser.Ask.CalAdd -> calAdd(ctx, ask)
            is ConnectParser.Ask.YtLatest -> Thread { val s = ytLatest(ctx, ask.which); main.post { say(s) } }.start()
            is ConnectParser.Ask.YtAdd -> Thread { val s = ytAdd(ctx, ask.handle); main.post { say(s) } }.start()
            is ConnectParser.Ask.YtStudio -> say(if (open(ctx, ctx.packageManager.getLaunchIntentForPackage("com.google.android.apps.youtube.creator") ?: Intent(Intent.ACTION_VIEW, Uri.parse("https://studio.youtube.com")))) "YouTube Studio khol diya." else "YouTube Studio nahi khula.")
            is ConnectParser.Ask.MailCompose -> mail(ctx, ask)
            is ConnectParser.Ask.ShareTo -> shareTo(ctx, ask)
            is ConnectParser.Ask.Play -> { val s = ShareSpec.search(ask.id, ask.query); val ok = open(ctx, Intent(s.action, Uri.parse(s.data)).setPackage(s.pkg)) || open(ctx, Intent(s.action, Uri.parse(s.data)))
                say(if (ok) "${Connectors.byId(ask.id)?.name} pe \"${ask.query}\" khol diya." else "${Connectors.byId(ask.id)?.name} nahi khula.") }
        }
        logAct(ask.javaClass.simpleName, heard)
    }

    /** Telegram: read-only asks get a text answer; actions say "phone pe bolo / app se karo". */
    fun telegram(ctx: Context, text: String): String? {
        val a = ConnectParser.parse(text) ?: return null
        return when (a) {
            is ConnectParser.Ask.ListConnected, is ConnectParser.Ask.OpenHub -> "🔗 " + Connectors.summary(env(ctx), ConnectStore.custom(ctx).map { appLabel(ctx, it) })
            is ConnectParser.Ask.ReadNotifs -> "🔔 " + readNotifs(ctx, a.id)
            is ConnectParser.Ask.CalDay -> "📅 " + calDay(ctx, a.offset, a.label)
            is ConnectParser.Ask.YtLatest -> "▶️ " + ytLatest(ctx, a.which, links = true)
            is ConnectParser.Ask.DriveList -> "📁 " + driveList(ctx)
            else -> "🔗 Ye kaam phone pe hota hai (picker / confirm). Karen app mein bolo: \"${text.take(80)}\""
        }
    }

    // ------------------------------------------------------------------ connect / disconnect
    fun connect(ctx: Context, id: String) {
        val c = Connectors.byId(id) ?: return
        if (c.advanced) { say("Google login wala Advanced connection abhi band hai. ${c.honest}"); openHub(ctx); return }
        if (ConnectUnify.isAutopilot(id)) { connectAutopilot(ctx, id); return }   // v1.60.1: one login — the Autopilot one
        ConnectStore.link(ctx, id, true)
        val v = Connectors.status(c, env(ctx))
        if (id == "codeassist") {   // v1.40: the App Builder's CodeAssist tab (install / folder / steps)
            try { ForgeHub.open(ctx, AppForgeActivity.ACT_CA) } catch (_: Throwable) {}
            say(if (v.missing.contains(Connectors.Need.APP)) "CodeAssist install nahi hai — Play Store ka button screen pe hai. Phir bolo: Karen, ek calculator app bana (Karen banayega)." else "CodeAssist connected ✅. Bolo: Karen ek calculator app bana.")
            return
        }
        when {
            id == "drive" && ConnectStore.folder(ctx) == null -> { openHub(ctx, ConnectionsActivity.ACT_PICK_FOLDER); say("Drive jod raha hoon. Picker mein Drive ka folder chuno jahan Karen save kare. Agar Drive wahan na dikhe to Back dabao — tab upload Drive ke share se hoga.") }
            id == "calendar" && !granted(ctx, Manifest.permission.READ_CALENDAR) -> { openHub(ctx, ConnectionsActivity.ACT_PERM, Manifest.permission.READ_CALENDAR); say("Calendar padhne ki permission do, phir \"kal ka schedule batao\" bolo.") }
            id == "contacts" && !granted(ctx, Manifest.permission.READ_CONTACTS) -> { openHub(ctx, ConnectionsActivity.ACT_PERM, Manifest.permission.READ_CONTACTS); say("Contacts permission do.") }
            v.status == Connectors.Status.NEEDS_SETUP -> { openHub(ctx); say("${c.name} jod diya, par ${v.missing.joinToString(", ") { it.label }} chahiye. Screen pe button hai.") }
            v.missing.contains(Connectors.Need.NOTIF) -> { openHub(ctx); say("${c.name} connected. Naye messages padhne ke liye Notification access ON kar do — screen pe button hai.") }
            else -> say("${c.name} connected ✅. " + c.can.first().substringBefore(" —").replace("\"", "") + " jaisa bolo.")
        }
    }

    /** v1.60.1: YouTube → the Autopilot Google sign-in; Instagram → the Autopilot token dialog (opened on the hub screen). Same stored accounts. */
    fun connectAutopilot(ctx: Context, id: String) {
        val label = AutopilotConnect.labels(ctx)[id]
        when (ConnectUnify.action(id)) {
            ConnectUnify.Action.YtSignIn -> { open(ctx, Intent(ctx, YtConnectActivity::class.java)); say(if (label != null) "YouTube pehle se connected hai: $label. Channel badalna ho to Gmail chuno." else "YouTube ke liye Google login khol raha hoon — Gmail aur channel chuno.") }
            ConnectUnify.Action.IgTokenDialog -> { openHub(ctx, ConnectionsActivity.ACT_IG_TOKEN); say(if (label != null) "Instagram pehle se connected hai: $label." else "Instagram connect: Meta dashboard ka token paste karo — steps screen pe hain.") }
            ConnectUnify.Action.Hub -> openHub(ctx)
        }
    }

    fun disconnect(ctx: Context, id: String) {
        if (ConnectUnify.isAutopilot(id)) AutopilotConnect.disconnect(ctx, id)   // v1.60.1: the Autopilot account itself (one source of truth)
        ConnectStore.link(ctx, id, false)
        if (id == "drive") ConnectStore.folder(ctx)?.let { f -> try { ctx.contentResolver.releasePersistableUriPermission(Uri.parse(f.uri), Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION) } catch (_: Exception) {}; ConnectStore.setFolder(ctx, null) }
        if (id == "whatsapp") ConnectStore.setAutoSend(ctx, emptySet())
        if (id.startsWith("app:")) ConnectStore.setCustom(ctx, ConnectStore.custom(ctx) - id.removePrefix("app:"))
    }

    fun appLabel(ctx: Context, pkg: String): String = try { ctx.packageManager.getApplicationLabel(ctx.packageManager.getApplicationInfo(pkg, 0)).toString() } catch (_: Exception) { pkg }

    // ------------------------------------------------------------------ notifications
    fun readNotifs(ctx: Context, id: String): String {
        val c = Connectors.byId(id)
        val pkgs = c?.pkgs ?: listOf(id.removePrefix("app:"))
        val name = c?.name ?: appLabel(ctx, pkgs.first())
        val on = try { JarvisNotifListener.enabled(ctx) } catch (_: Throwable) { false }
        if (!on) return "$name ke messages padhne ke liye Notification access chahiye. Connect apps → $name → \"Notification access\" dabao."
        val items = try { JarvisNotifListener.recent() } catch (_: Throwable) { emptyList() }.filter { it.pkg in pkgs && it.title.isNotBlank() }
        if (items.isEmpty()) return "$name pe abhi koi naya message nahi dikha."
        val lines = items.take(5).joinToString(". ") { n -> "${n.title}: ${n.text.take(90)}" }
        return "$name pe ${items.size} naye: $lines."
    }

    // ------------------------------------------------------------------ Drive
    private fun latestMedia(ctx: Context, what: String): Pair<Uri, String>? {
        val video = what == "video"
        val coll = if (video) MediaStore.Video.Media.EXTERNAL_CONTENT_URI else MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        val proj = arrayOf(MediaStore.MediaColumns._ID, MediaStore.MediaColumns.DISPLAY_NAME, MediaStore.MediaColumns.RELATIVE_PATH, MediaStore.MediaColumns.MIME_TYPE)
        return try {
            ctx.contentResolver.query(coll, proj, null, null, MediaStore.MediaColumns.DATE_ADDED + " DESC")?.use { cur ->
                var first: Pair<Uri, String>? = null; var n = 0
                while (cur.moveToNext() && n < 40) {
                    n++
                    val uri = ContentUris.withAppendedId(coll, cur.getLong(0)); val name = cur.getString(1) ?: "file"; val rel = (cur.getString(2) ?: "").lowercase(Locale.ROOT)
                    val mime = cur.getString(3) ?: (if (video) "video/mp4" else "image/jpeg")
                    if (first == null) first = uri to mime
                    // JARVIS outputs first (edited videos, posters, wallpapers)
                    if (rel.contains("jarvis") || name.lowercase(Locale.ROOT).contains("jarvis")) return@use uri to mime
                }
                first
            }
        } catch (_: Exception) { null }
    }

    /** Android 13+: photos/videos need their own permission (unless "All files" is on). true = asked. */
    fun askMedia(ctx: Context): Boolean {
        if (Build.VERSION.SDK_INT < 33 || granted(ctx, Manifest.permission.READ_MEDIA_IMAGES)) return false
        if (Build.VERSION.SDK_INT >= 30 && android.os.Environment.isExternalStorageManager()) return false
        openHub(ctx, ConnectionsActivity.ACT_PERM, Manifest.permission.READ_MEDIA_IMAGES + "," + Manifest.permission.READ_MEDIA_VIDEO); say("Photos aur videos ki permission do, phir dobara bolo."); return true
    }

    fun driveSave(ctx: Context, what: String) {
        if (askMedia(ctx)) return
        val media = latestMedia(ctx, if (what == "video") "video" else "photo") ?: run { say("Save karne ke liye koi ${if (what == "video") "video" else "photo"} nahi mili (Storage permission?)."); return }
        val folder = ConnectStore.folder(ctx)
        if (folder != null) {
            Thread {
                val r = copyInto(ctx, media.first, media.second, Uri.parse(folder.uri))
                main.post { say(if (r != null) "Ho gaya — \"$r\" ${folder.label} folder mein save kar di." else "Folder mein save nahi hua (permission gayi?). Drive ke share se bhej raha hoon."); if (r == null) driveShare(ctx, media) }
            }.start()
            return
        }
        driveShare(ctx, media)
    }

    private fun driveShare(ctx: Context, media: Pair<Uri, String>) {
        val i = Intent(Intent.ACTION_SEND).setType(media.second).putExtra(Intent.EXTRA_STREAM, media.first).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION).setPackage("com.google.android.apps.docs")
        say(if (open(ctx, i)) "Drive ka upload khul gaya — folder chuno aur Save dabao." else "Phone mein Google Drive app nahi mila.")
    }

    fun copyInto(ctx: Context, src: Uri, mime: String, tree: Uri): String? = try {
        val dir = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
        val name = "JARVIS_" + java.text.SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(java.util.Date()) + (if (mime.startsWith("video")) ".mp4" else ".jpg")
        val dst = DocumentsContract.createDocument(ctx.contentResolver, dir, mime, name)!!
        ctx.contentResolver.openInputStream(src)!!.use { i -> ctx.contentResolver.openOutputStream(dst)!!.use { o -> i.copyTo(o) } }
        name
    } catch (_: Exception) { null }

    fun folderFiles(ctx: Context, tree: Uri): List<Pair<String, Uri>> = try {
        val kids = DocumentsContract.buildChildDocumentsUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
        ctx.contentResolver.query(kids, arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME), null, null, null)?.use { c: Cursor ->
            val out = ArrayList<Pair<String, Uri>>(); while (c.moveToNext() && out.size < 200) out.add(c.getString(1) to DocumentsContract.buildDocumentUriUsingTree(tree, c.getString(0))); out
        } ?: emptyList()
    } catch (_: Exception) { emptyList() }

    fun driveList(ctx: Context): String {
        val f = ConnectStore.folder(ctx) ?: return "Drive folder abhi chuna nahi hai. \"Drive connect karo\" bolo. (Agar Drive picker mein folder select nahi hota, to file \"Drive se <naam> khol\" bolke picker se khol sakte ho.)"
        val files = folderFiles(ctx, Uri.parse(f.uri))
        if (files.isEmpty()) return "${f.label} folder khaali hai ya permission chali gayi."
        return "${f.label} mein ${files.size} files: " + files.take(8).joinToString(", ") { it.first } + if (files.size > 8) "…" else "."
    }

    fun driveOpen(ctx: Context, name: String) {
        val f = ConnectStore.folder(ctx)
        if (f != null) {
            Thread {
                val files = folderFiles(ctx, Uri.parse(f.uri))
                val hit = FolderLink.match(name, files.map { it.first })?.let { n -> files.first { it.first == n } }
                main.post {
                    if (hit != null && open(ctx, Intent(Intent.ACTION_VIEW).setDataAndType(hit.second, FolderLink.mimeFor(hit.first)).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))) say("\"${hit.first}\" khol diya.")
                    else { openHub(ctx, ConnectionsActivity.ACT_OPEN_DOC, name); say("Folder mein \"$name\" nahi mili — picker khol raha hoon, Drive se chun lo.") }
                }
            }.start()
            return
        }
        openHub(ctx, ConnectionsActivity.ACT_OPEN_DOC, name)
        say(if (name.isNotBlank()) "Picker khol raha hoon — upar search mein \"$name\" likho, Drive se chun lo." else "Picker khol raha hoon, Drive se file chun lo.")
    }

    // ------------------------------------------------------------------ Calendar
    fun calDay(ctx: Context, offset: Int, label: String): String {
        if (!granted(ctx, Manifest.permission.READ_CALENDAR)) { openHub(ctx, ConnectionsActivity.ACT_PERM, Manifest.permission.READ_CALENDAR); return "Calendar padhne ki permission chahiye. Allow karo, phir dobara poocho." }
        val tz = TimeZone.getDefault()
        val r = CalPlan.day(offset, System.currentTimeMillis(), tz)
        val uri = Uri.withAppendedPath(CalendarContract.CONTENT_URI, CalPlan.instancesPath(r))
        val evs = ArrayList<CalPlan.Ev>()
        try {
            ctx.contentResolver.query(uri, arrayOf(CalendarContract.Instances.TITLE, CalendarContract.Instances.BEGIN, CalendarContract.Instances.END, CalendarContract.Instances.ALL_DAY), null, null, CalendarContract.Instances.BEGIN + " ASC")?.use { c ->
                while (c.moveToNext()) evs.add(CalPlan.Ev(c.getString(0) ?: "", c.getLong(1), c.getLong(2), c.getInt(3) == 1))
            }
        } catch (e: Exception) { return "Calendar nahi padh paaya: ${e.message?.take(40)}" }
        return CalPlan.speak(label, evs, tz)
    }

    private fun calAdd(ctx: Context, a: ConnectParser.Ask.CalAdd) {
        val start = CalPlan.start(a.offset, a.hour, a.minute, System.currentTimeMillis(), TimeZone.getDefault())
        val i = Intent(Intent.ACTION_INSERT, CalendarContract.Events.CONTENT_URI).putExtra(CalendarContract.Events.TITLE, a.title)
            .putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, start).putExtra(CalendarContract.EXTRA_EVENT_END_TIME, start + 60 * 60_000L)
        val when_ = java.text.SimpleDateFormat("EEE h:mm a", Locale.ENGLISH).format(java.util.Date(start))
        say(if (open(ctx, i)) "\"${a.title}\" $when_ ke liye calendar mein bhar diya — Save dabao." else "Calendar app nahi khula.")
    }

    // ------------------------------------------------------------------ YouTube
    fun ytLatest(ctx: Context, which: String?, links: Boolean = false): String {
        val chans = ConnectStore.channels(ctx).filter { which == null || it.first.equals(which, true) }.ifEmpty { ConnectStore.channels(ctx) }
        val now = System.currentTimeMillis()
        val out = ArrayList<String>()
        for ((h, id) in chans.take(4)) {
            val f = ytFeed(h, id)
            if (f == null) { out.add("$h ke videos nahi khule (net?)"); continue }
            out.add(YtFeed.speak(f, now) + (if (links) "\n" + (f.videos.firstOrNull()?.url ?: "") else ""))
        }
        return out.joinToString(if (links) "\n\n" else " ")
    }

    fun ytAdd(ctx: Context, input: String): String {
        val id = when (val r = YtFeed.ref(input)) {
            is YtFeed.Ref.Id -> r.id
            is YtFeed.Ref.Page -> try { YtFeed.channelIdFromPage(fetchText(r.url)) } catch (_: Exception) { null }
            null -> null
        } ?: return "\"$input\" ka channel nahi mila. @handle ya channel link do."
        val handle = Regex("@[\\w.\\-]+").find(input)?.value ?: id
        val feed = ytFeed(handle, id)
        val l = ConnectStore.channels(ctx).filter { it.second != id } + (handle to id)
        ConnectStore.setChannels(ctx, l); ConnectStore.link(ctx, "youtube", true)
        return "Latest-videos list mein channel jod diya: ${feed?.channel ?: handle} (public feed; post karne ka login Studio › 📅 Autopilot mein). " + (feed?.let { YtFeed.speak(it, System.currentTimeMillis()) } ?: "")
    }

    // ------------------------------------------------------------------ Gmail / share
    private fun mail(ctx: Context, a: ConnectParser.Ask.MailCompose) {
        var to = a.to
        if (to.isNotBlank() && !to.contains('@')) to = contactEmail(ctx, to) ?: to
        val s = ShareSpec.mail(to, if (a.body.isNotBlank()) a.body.take(40) else "", a.body)
        val i = Intent(s.action, Uri.parse(s.data)).apply { s.extras.forEach { (k, v) -> putExtra(k, v) }; if (to.contains('@')) putExtra(Intent.EXTRA_EMAIL, arrayOf(to)) }
        val ok = open(ctx, Intent(i).setPackage("com.google.android.gm")) || open(ctx, i)
        say(if (!ok) "Mail app nahi khula." else if (a.to.isNotBlank() && !to.contains('@')) "Mail tayaar hai, par ${a.to} ka email contacts mein nahi mila — 'To' mein daal ke Send dabao." else "Mail tayaar hai — check karke Send dabao.")
    }

    private fun contactEmail(ctx: Context, name: String): String? = try {
        if (!granted(ctx, Manifest.permission.READ_CONTACTS)) null else
            ctx.contentResolver.query(android.provider.ContactsContract.CommonDataKinds.Email.CONTENT_URI, arrayOf(android.provider.ContactsContract.Contacts.DISPLAY_NAME, android.provider.ContactsContract.CommonDataKinds.Email.ADDRESS), null, null, null)?.use { c ->
            var best: String? = null; var score = 0.0
            while (c.moveToNext()) { val s = TextUtil.matchScore(name, c.getString(0) ?: ""); if (s > score) { score = s; best = c.getString(1) } }
            if (score >= 0.7) best else null
        }
    } catch (_: Exception) { null }

    private fun shareTo(ctx: Context, a: ConnectParser.Ask.ShareTo) {
        val c = Connectors.byId(a.id) ?: return
        if (Creations.recent(60 * 60_000L) == null && askMedia(ctx)) return
        val media = (if (a.what != "video") try { Creations.recent(60 * 60_000L)?.takeIf { !it.isModel && it.image.isFile }?.let { cr -> ShareProvider.uri(cr.image) } } catch (_: Throwable) { null } else null)?.let { it to "image/jpeg" }
            ?: latestMedia(ctx, if (a.what == "video") "video" else "photo") ?: run { say("Bhejne ke liye koi ${a.what} nahi mili."); return }
        val s = ShareSpec.file(a.id, media.second, a.story)
        val i = Intent(s.action).setPackage(s.pkg).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        if (a.story) i.setDataAndType(media.first, media.second) else i.setType(media.second).putExtra(Intent.EXTRA_STREAM, media.first)
        say(if (open(ctx, i)) "${c.name} mein bhej diya — wahan aage badhao." else "${c.name} nahi khula (install hai?).")
    }
}

/** "Connect apps" — one card per tool with honest status, what it can do, Connect / Disconnect. */
class ConnectionsActivity : Activity() {
    companion object {
        const val EXTRA_ACTION = "v139_action"; const val EXTRA_ARG = "v139_arg"
        const val ACT_PICK_FOLDER = "pick_folder"; const val ACT_OPEN_DOC = "open_doc"; const val ACT_PERM = "perm"
        const val ACT_IG_TOKEN = "ig_token"   // v1.60.1: voice "insta connect karo" → the Autopilot token dialog
        private const val RQ_TREE = 3901; private const val RQ_DOC = 3902; private const val RQ_PERM = 3903; private const val RQ_APP = 3904
        /** Tests: fake phone facts. */
        @Volatile var envOverride: Connectors.Env? = null
        /** Latest-video cache per channel handle + thumbnails (memory only). */
        val ytFeeds = java.util.concurrent.ConcurrentHashMap<String, YtFeed.Feed>()
        val thumbs = java.util.concurrent.ConcurrentHashMap<String, android.graphics.Bitmap>()
        @Volatile var autoLoad = true
        private val loading = java.util.Collections.synchronizedSet(HashSet<String>())
        fun thumbUrl(id: String) = "https://i.ytimg.com/vi/$id/mqdefault.jpg"
        @Volatile var folderLabelOverride: String? = null
        @Volatile var caLinkedOverride: Boolean? = null   // v1.40 tests
    }
    lateinit var body: LinearLayout
    private lateinit var root: View

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        AppCtx.ctx = applicationContext
        val (r, bd, _) = UiKit.screen(this); root = r; body = bd
        setContentView(r)
        render()
        when (intent.getStringExtra(EXTRA_ACTION)) {
            ACT_PICK_FOLDER -> pickFolder()
            ACT_OPEN_DOC -> openDoc()
            ACT_PERM -> intent.getStringExtra(EXTRA_ARG)?.let { requestPermissions(it.split(',').toTypedArray(), RQ_PERM) }
            ACT_IG_TOKEN -> AutopilotConnect.open(this, "instagram") { render() }
        }
    }
    override fun onResume() { super.onResume(); render() }

    private fun env() = envOverride ?: ConnectHub.env(this)

    fun render() {
        body.removeAllViews()
        body.addView(UiKit.appBar(this, "🔗 Connect apps", { finish() }))
        body.addView(UiKit.helper(this, "ChatGPT ke connectors jaisa — par sab tumhare phone pe. Koi password nahi: Android ke picker, permission aur share se judta hai. Har card pe Disconnect."))
        val e = env()
        val order = Connectors.ALL.sortedBy { c -> when (Connectors.status(c, e).status) { Connectors.Status.CONNECTED -> 0; Connectors.Status.NEEDS_SETUP -> 1; Connectors.Status.NOT_CONNECTED -> 2; else -> 3 } }
        val on = order.count { Connectors.status(it, e).status == Connectors.Status.CONNECTED }
        body.addView(UiKit.chips(this, listOf(UiKit.chip(this, "✅ $on connected", UiKit.ChipKind.OK), UiKit.chip(this, "🎙️ \"kaunse apps connected hain\""), UiKit.chip(this, "🔒 sab on-device"))))
        for (c in order) body.addView(card(c, e), UiKit.lp(this, 10))
        body.addView(UiKit.section(this, "Koi bhi app jodo"))
        ConnectStore.custom(this).forEach { pkg -> body.addView(customCard(pkg, e), UiKit.lp(this, 8)) }
        body.addView(UiKit.secondary(this, "➕ Installed app chuno") { pickApp() }, UiKit.lp(this, 8))
        body.addView(UiKit.helper(this, "Jodne ke baad: \"<app> kholo\", \"ye photo <app> mein bhejo\", \"<app> pe kya aaya\" (Notification access ke saath), aur Accessibility ON ho to \"screen par kya hai\"."))
    }

    private fun statusChip(v: Connectors.View): View = UiKit.chip(this, v.status.emoji + " " + v.status.label, when (v.status) { Connectors.Status.CONNECTED -> UiKit.ChipKind.OK; Connectors.Status.NEEDS_SETUP -> UiKit.ChipKind.WARN; else -> UiKit.ChipKind.NORMAL })

    private fun card(c: Connectors.C, e: Connectors.Env): View {
        val v = Connectors.status(c, e)
        val box = UiKit.box(this, ok = v.status == Connectors.Status.CONNECTED)
        val head = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        head.addView(UiKit.text(this, c.emoji + "  " + c.name, 17f, bold = true), LinearLayout.LayoutParams(0, -2, 1f))
        head.addView(statusChip(v))
        box.addView(head)
        c.can.forEach { box.addView(UiKit.text(this, "• " + it, 13.5f, UiKit.DIM)) }
        if (c.id == "drive") (folderLabelOverride ?: ConnectStore.folder(this)?.label)?.let { box.addView(UiKit.text(this, "📂 Folder: $it", 14f, UiKit.OK, bold = true)) }
        if (c.id == "youtube") {
            box.addView(UiKit.text(this, "Channels: " + ConnectStore.channels(this).joinToString(", ") { it.first }, 14f, UiKit.TEXT, bold = true))
            // v1.60.1: latest videos come from the public feed (no login) — shown always, never presented as a separate "Connected"
            for ((h, id) in ConnectStore.channels(this)) box.addView(latestRow(h, id), UiKit.lp(this, 6))
        }
        if (c.id == "codeassist") {   // v1.40: folder permission + how it works
            val lk = caLinkedOverride ?: try { ForgeCa.linked(this) } catch (_: Throwable) { false }
            box.addView(UiKit.text(this, "📂 Folder permission: " + (if (lk) "✅ judi hai" else "⚪ nahi (App Builder → CodeAssist folder jodo)"), 13.5f, if (lk) UiKit.OK else UiKit.TEXT, bold = true))
            box.addView(UiKit.text(this, "How it works: 1) bolo \"Karen ek todo app bana\"  2) CodeAssist khulega → ▶ Run  3) error aaye → \"error theek karo\"", 12.5f, UiKit.DIM))
            if (v.missing.contains(Connectors.Need.APP) || v.status == Connectors.Status.NOT_CONNECTED) box.addView(UiKit.text(this, "Play Store: ${Forge.CA_PLAY}", 12f, UiKit.DIM))
        }
        if (v.status != Connectors.Status.NOT_CONNECTED || c.advanced) box.addView(UiKit.text(this, v.line, 13f, if (v.status == Connectors.Status.NEEDS_SETUP) UiKit.ACCENT else UiKit.DIM))
        if (c.honest.isNotBlank() && !c.advanced) box.addView(UiKit.text(this, "ℹ️ " + c.honest, 12.5f, UiKit.DIM))
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        fun btn(s: String, primary: Boolean, f: () -> Unit) = row.addView(if (primary) UiKit.primary(this, s, f) else UiKit.secondary(this, s, f), LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = UiKit.dp(this@ConnectionsActivity, 6) })
        when {
            c.advanced -> box.addView(UiKit.ghost(this, "🔒 Abhi band (developer setup chahiye)") {}.also { UiKit.setEnabledLook(it, false) })
            ConnectUnify.isAutopilot(c.id) -> {   // v1.60.1: same sign-in / token dialog / accounts as Studio › 📅 Autopilot
                if (v.status == Connectors.Status.CONNECTED && v.missing.contains(Connectors.Need.NOTIF)) btn("Notification access", false) { try { startActivity(Intent("android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS")) } catch (_: Exception) {} }
                btn(if (v.status == Connectors.Status.CONNECTED) "Badlo" else "Connect", v.status != Connectors.Status.CONNECTED) { AutopilotConnect.open(this, c.id) { render() } }
                if (v.status == Connectors.Status.CONNECTED) btn("Disconnect", false) { ConnectHub.disconnect(this, c.id); render() }
            }
            v.status == Connectors.Status.NOT_CONNECTED -> btn("Connect", true) { ConnectHub.connect(this, c.id); render() }
            else -> {
                when {
                    v.missing.contains(Connectors.Need.NOTIF) -> btn("Notification access", false) { try { startActivity(Intent("android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS")) } catch (_: Exception) {} }
                    v.missing.contains(Connectors.Need.CALENDAR) -> btn("Permission do", false) { requestPermissions(arrayOf(Manifest.permission.READ_CALENDAR), RQ_PERM) }
                    v.missing.contains(Connectors.Need.CONTACTS) -> btn("Contacts permission", false) { requestPermissions(arrayOf(Manifest.permission.READ_CONTACTS), RQ_PERM) }
                    v.missing.contains(Connectors.Need.APP) -> btn("Install karo", false) { try { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=" + c.pkgs.first()))) } catch (_: Exception) {} }
                    c.id == "drive" -> btn(if (ConnectStore.folder(this) == null) "Folder chuno" else "Folder badlo", false) { pickFolder() }
                    c.id == "codeassist" -> btn("📱 App Builder", false) { ForgeHub.open(this, AppForgeActivity.ACT_CA) }
                    else -> {}
                }
                btn("Disconnect", false) { ConnectHub.disconnect(this, c.id); render() }
            }
        }
        if (row.childCount > 0) box.addView(row, UiKit.lp(this, 8))
        if (c.id == "whatsapp" && v.status != Connectors.Status.NOT_CONNECTED) {
            box.addView(UiKit.toggleRow(this, "✋", "Bhejne se pehle poochho", "Sirf Settings → Permission \"Har baar\" mein (Kam = saved contact ko seedha)", ConnectStore.waConfirm) { ConnectStore.waConfirm = it })
            val auto = ConnectStore.autoSend(this)
            box.addView(UiKit.valueRow(this, "⚡", "Auto-send contacts", "In logon ko bina pooche", if (auto.isEmpty()) "koi nahi" else auto.joinToString(", ")) { editAuto() })
        }
        return box
    }

    /** "Latest video" row: thumbnail + title + views/age, from the public feed / channel page. Tap = open on YouTube. */
    private fun latestRow(handle: String, id: String): View {
        val f = ytFeeds[handle]
        val row = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(UiKit.dp(this@ConnectionsActivity, 10), UiKit.dp(this@ConnectionsActivity, 8), UiKit.dp(this@ConnectionsActivity, 10), UiKit.dp(this@ConnectionsActivity, 8)); background = UiKit.bg(this@ConnectionsActivity, UiKit.BG, 12, UiKit.STROKE, 1f) }
        if (f == null) {
            row.addView(UiKit.text(this, "$handle · latest video load ho raha hai…", 13f, UiKit.DIM))
            if (autoLoad && loading.add(handle)) Thread {
                val feed = ConnectHub.ytFeed(handle, id)
                if (feed != null) { ytFeeds[handle] = feed; feed.videos.take(2).forEach { vv -> try { val b = Net.getBytes(thumbUrl(vv.id), 15000); if (b.code == 200) android.graphics.BitmapFactory.decodeByteArray(b.body, 0, b.body.size)?.let { thumbs[vv.id] = it } } catch (_: Exception) {} } }
                loading.remove(handle); runOnUiThread { if (!isFinishing) render() }
            }.start()
            return row
        }
        row.addView(UiKit.text(this, f.channel.ifBlank { handle } + " · " + handle, 13f, UiKit.ACCENT, bold = true))
        val now = System.currentTimeMillis()
        val pick = listOfNotNull(f.videos.firstOrNull { !it.short }, f.videos.firstOrNull { it.short })
        for (vv in pick) {
            val line = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, UiKit.dp(this@ConnectionsActivity, 6), 0, 0)
                setOnClickListener { try { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(vv.url))) } catch (_: Exception) {} } }
            val img = android.widget.ImageView(this).apply { scaleType = android.widget.ImageView.ScaleType.CENTER_CROP; background = UiKit.bg(this@ConnectionsActivity, UiKit.SURFACE, 8) }
            thumbs[vv.id]?.let { img.setImageBitmap(it) }
            line.addView(img, LinearLayout.LayoutParams(UiKit.dp(this, 112), UiKit.dp(this, 63)).apply { marginEnd = UiKit.dp(this@ConnectionsActivity, 10) })
            val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            col.addView(UiKit.text(this, (if (vv.short) "SHORT · " else "VIDEO · ") + YtFeed.cleanTitle(vv.title), 13.5f, UiKit.TEXT, bold = true).apply { maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END })
            val age = if (vv.published.isNotBlank()) YtFeed.ago(vv.published, now) else YtPage.agoHinglish(vv.agoText)
            col.addView(UiKit.text(this, listOf(vv.views?.let { "$it views" } ?: "", age).filter { it.isNotBlank() }.joinToString(" · "), 12.5f, UiKit.DIM))
            line.addView(col, LinearLayout.LayoutParams(0, -2, 1f))
            row.addView(line)
        }
        return row
    }

    private fun customCard(pkg: String, e: Connectors.Env): View {
        val box = UiKit.box(this, ok = true)
        val head = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        head.addView(UiKit.text(this, "📱  " + ConnectHub.appLabel(this, pkg), 17f, bold = true), LinearLayout.LayoutParams(0, -2, 1f))
        head.addView(UiKit.chip(this, "✅ Connected", UiKit.ChipKind.OK))
        box.addView(head)
        box.addView(UiKit.text(this, "• Kholna · file/text bhejna · " + (if (e.notif) "notifications padhna" else "notifications (Notification access chahiye)") + (if (e.a11y) " · screen padhna" else ""), 13.5f, UiKit.DIM))
        box.addView(UiKit.secondary(this, "Disconnect") { ConnectHub.disconnect(this, "app:$pkg"); render() }, UiKit.lp(this, 8))
        return box
    }

    private fun editAuto() {
        val f = UiKit.field(this, "Naam, comma se (jaise: Mummy, Rahul)", ConnectStore.autoSend(this).joinToString(", "))
        android.app.AlertDialog.Builder(this).setTitle("Auto-send contacts").setView(f)
            .setPositiveButton("Save") { _, _ -> ConnectStore.setAutoSend(this, f.text.toString().split(',').map { it.trim() }.filter { it.isNotEmpty() }.toSet()); render() }
            .setNegativeButton("Cancel", null).show()
    }

    private fun pickFolder() {
        try { startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).addFlags(Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION or Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION), RQ_TREE) }
        catch (_: Exception) { Assistant.say("Folder picker nahi khula.") }
    }
    private fun openDoc() {
        try { startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), RQ_DOC) } catch (_: Exception) { Assistant.say("File picker nahi khula.") }
    }
    private fun pickApp() {
        val pm = packageManager
        val apps = pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
            .map { it.activityInfo.packageName to it.loadLabel(pm).toString() }.filter { it.first != packageName }.distinctBy { it.first }.sortedBy { it.second.lowercase(Locale.ROOT) }
        if (apps.isEmpty()) return
        android.app.AlertDialog.Builder(this).setTitle("Kaunsa app jodna hai?").setItems(apps.map { it.second }.toTypedArray()) { _, i ->
            ConnectStore.setCustom(this, ConnectStore.custom(this) + apps[i].first); Assistant.say("${apps[i].second} jod diya."); render()
        }.show()
    }

    @Deprecated("platform API") override fun onActivityResult(rq: Int, rc: Int, data: Intent?) {
        super.onActivityResult(rq, rc, data)
        val uri = data?.data
        if (rq == RQ_TREE) {
            if (rc != RESULT_OK || uri == null) { Assistant.say("Folder nahi chuna. Drive ka save share se chalega (1 tap)."); return }
            try { contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION) } catch (_: Exception) {}
            val label = try { DocumentsContract.getTreeDocumentId(uri).substringAfterLast(':').substringAfterLast('/').ifBlank { "Drive" } } catch (_: Exception) { "Folder" }
            ConnectStore.setFolder(this, FolderLink.Saved(uri.toString(), label, uri.authority ?: ""))
            ConnectStore.link(this, "drive", true)
            Assistant.say(if (FolderLink.isDrive(uri.authority ?: "")) "Drive folder \"$label\" jud gaya ✅. Ab bolo \"Drive mein meri video save kar\"." else "Folder \"$label\" jud gaya (ye phone ka folder hai, Drive ka nahi). Drive ke liye picker mein Drive chuno.")
            render()
        }
        if (rq == RQ_DOC && rc == RESULT_OK && uri != null) {
            try { startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, contentResolver.getType(uri) ?: "*/*").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)) } catch (_: Exception) { Assistant.say("Ye file kholne wala app nahi mila.") }
        }
    }
    override fun onRequestPermissionsResult(rq: Int, p: Array<out String>, r: IntArray) { super.onRequestPermissionsResult(rq, p, r); render() }
}

/** "Bhasha" picker — 30+ languages, Auto, Hinglish; shows which voice will speak each one. */
class BhashaActivity : Activity() {
    lateinit var body: LinearLayout
    @Volatile var ttsCheck: ((String) -> Boolean)? = null
    private var tts: TextToSpeech? = null
    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        LangRuntime.init(this)
        val (r, bd, _) = UiKit.screen(this); body = bd; setContentView(r)
        try { tts = TextToSpeech(this) { render() } } catch (_: Throwable) {}
        render()
    }
    override fun onDestroy() { try { tts?.shutdown() } catch (_: Throwable) {}; super.onDestroy() }

    fun render() {
        body.removeAllViews()
        body.addView(UiKit.appBar(this, "🌐 Bhasha · ${Langs.REAL.size} languages", { finish() }))
        body.addView(UiKit.helper(this, "Jis bhasha mein bolo, usi mein sunega aur jawab dega. Wake word \"Karen\" hi rahega. Bol ke bhi badlo: \"Tamil mein baat karo\", \"speak in Spanish\", \"हिंदी में बोलो\"."))
        val cur = LangRuntime.mode
        body.addView(UiKit.chips(this, listOf(UiKit.chip(this, "Abhi: " + Langs.of(cur).hinglishName, UiKit.ChipKind.OK), UiKit.chip(this, "🔊 natural = free AI awaaz (net)"), UiKit.chip(this, "📱 phone awaaz"))))
        val has = ttsCheck ?: { tag: String -> LangRuntime.phoneHas(tts, tag) }
        for (l in Langs.ALL) {
            val sel = l.code == cur
            val voice = when { l.isSpecial || l.code == "en" -> "tumhari chuni hui awaaz"; l.voice != null -> "🔊 natural" + (if (has(l.tts)) " · 📱 phone" else ""); has(l.tts) -> "📱 phone awaaz"; else -> "⚠️ awaaz download karni hogi" }
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                setPadding(UiKit.dp(this@BhashaActivity, 14), UiKit.dp(this@BhashaActivity, 10), UiKit.dp(this@BhashaActivity, 14), UiKit.dp(this@BhashaActivity, 10))
                background = UiKit.bg(this@BhashaActivity, if (sel) UiKit.OK_BG else UiKit.SURFACE, 14, if (sel) UiKit.OK else UiKit.STROKE, 1.5f)
                setOnClickListener { pick(l) }
            }
            val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            col.addView(UiKit.text(this, (if (sel) "✅ " else "") + l.hinglishName + if (l.native != l.name && !l.isSpecial) "  ·  " + l.native else "", 16f, bold = true))
            col.addView(UiKit.text(this, (if (l.isSpecial) "" else l.speech + " · ") + voice + (if (!l.isSpecial && !l.translateOk) " · commands: Gemini/Hinglish" else ""), 12.5f, UiKit.DIM))
            row.addView(col, LinearLayout.LayoutParams(0, -2, 1f))
            body.addView(row, UiKit.lp(this, 6))
        }
        body.addView(UiKit.section(this, "Kaise kaam karta hai"))
        body.addView(UiKit.helper(this, "• Baat-cheet: Gemini (tumhari key) usi bhasha mein jawab deta hai.\n• Commands (app kholo, call, torch, alarm, camera, screen padho, wallpaper, volume, time, battery) har bhasha mein bina net bhi samajhta hai; baaki commands Gemini se Hinglish mein badal ke chalte hain.\n• Chhote confirm (\"Torch on kar diya\") Hinglish mein hi aate hain.\n• Auto: Google ka on-device language detector (free) pehchaanta hai kaunsi bhasha hai.\n• Awaaz na ho to: Settings → Text-to-speech → Google → language download."))
    }

    private fun pick(l: Lang) {
        LangRuntime.switchTo(l.code)
        render()
        Assistant.say(l.ok)
        if (!l.isSpecial && l.voice == null && !LangRuntime.phoneHas(tts, l.tts)) LangRuntime.askInstall(l.code)
    }
}
