package com.nishant.jarvis

import android.app.Activity
import android.app.AlarmManager
import android.app.AlertDialog
import android.app.DatePickerDialog
import android.app.KeyguardManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.TimePickerDialog
import android.content.BroadcastReceiver
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import java.io.File
import java.util.Calendar
import java.util.UUID

/** v1.29 📤 FRIDAY Post Scheduler — Android side (alarms, share intents, accessibility tap-through, notifications, screen). */
object PostScheduler {
    private const val CH = "friday_post"
    private const val CH_TAP = "friday_post_tap"
    @Volatile private var storeOverride: PostStore? = null
    fun store(ctx: Context): PostStore = storeOverride ?: PostStore(File(ctx.filesDir, "friday_posts"))
    /** Where queued videos/thumbnails are kept (served to Instagram/YouTube through AnyFileProvider: files/autoedit/…). */
    fun mediaDir(ctx: Context) = File(File(ctx.filesDir, "autoedit"), "postq").apply { mkdirs() }

    fun newId() = "p" + System.currentTimeMillis().toString(36) + UUID.randomUUID().toString().take(4)

    /** Queue (or replace) an item and arm its alarm. Returns the item. */
    fun add(ctx: Context, item: PostItem): PostItem {
        val st = store(ctx); st.prune(System.currentTimeMillis()); st.put(item); arm(ctx, item)
        try { SocialPost.onQueued(ctx, item) } catch (_: Throwable) {}   // v1.60 Autopilot: official API route + his one OK
        HomeBus.changed(); return store(ctx).get(item.id) ?: item
    }

    private fun req(id: String) = 61000 + (id.hashCode() and 0x3fff)
    private fun firePi(ctx: Context, id: String) = PendingIntent.getBroadcast(ctx, req(id), Intent(ctx, PostAlarmReceiver::class.java).setAction("post:$id").putExtra("id", id),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

    fun arm(ctx: Context, item: PostItem) {
        if (!item.open || item.platforms.none { item.statusOf(it) == PostStatus.QUEUED || item.statusOf(it) == PostStatus.SCHEDULED }) return
        val show = PendingIntent.getActivity(ctx, req(item.id), Intent(ctx, PostSchedulerActivity::class.java), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        try { Compat.alarmClock(ctx, maxOf(item.at, System.currentTimeMillis() + 3000), show, firePi(ctx, item.id)) } catch (_: Throwable) {}
    }
    fun disarm(ctx: Context, id: String) { try { ctx.getSystemService(AlarmManager::class.java).cancel(firePi(ctx, id)) } catch (_: Throwable) {} }

    /** Boot / app update / time change: re-arm every open item; ones that came due while the phone was off fire now (within 12 h) or ask for a tap. */
    fun rearmAll(ctx: Context) {
        val now = System.currentTimeMillis()
        for (it in store(ctx).all()) {
            if (!it.open) continue
            if (it.at < now - 12 * 3_600_000L && it.platforms.any { p -> it.statusOf(p) == PostStatus.QUEUED }) {
                var cur = it; it.platforms.filter { p -> it.statusOf(p) == PostStatus.QUEUED }.forEach { p -> cur = cur.with(p, PostStatus.TAP) }
                store(ctx).put(cur); notifyTap(ctx, cur, cur.platforms.first { p -> cur.statusOf(p) == PostStatus.TAP }, "Phone band tha jab time hua — ab tap karo to post karungi.")
            } else arm(ctx, it)
        }
    }

    fun cancel(ctx: Context, id: String) {
        disarm(ctx, id)
        store(ctx).get(id)?.let { if (it.statusOf(PostPlatform.YT) == PostStatus.SCHEDULED) SocialPost.cancelYt(ctx, it) }   // v1.60: keep the YouTube copy private
        store(ctx).update(id) { it.copy(status = it.platforms.associateWith { p -> if (it.statusOf(p) == PostStatus.POSTED) PostStatus.POSTED else PostStatus.CANCELLED }) }
        try { nm(ctx).cancel(req(id)) } catch (_: Throwable) {}
        HomeBus.changed()
    }

    fun mark(ctx: Context, id: String, platform: String, status: String, reason: String) {
        val it = store(ctx).update(id) { it.with(platform, status) } ?: return
        store(ctx).addLog(PostLogEntry(System.currentTimeMillis(), id, platform, status, reason, it.title.ifBlank { it.videoName }))
        HomeBus.changed()
    }

    /** Copy a picked video/thumbnail into the queue folder (the original may be moved/deleted; Instagram needs a readable uri). */
    fun importMedia(ctx: Context, src: Uri, ext: String): File {
        val f = File(mediaDir(ctx), "q_${System.currentTimeMillis()}.$ext")
        ctx.contentResolver.openInputStream(src).use { input -> requireNotNull(input) { "file nahi khuli" }; f.outputStream().use { input.copyTo(it) } }
        require(f.length() > 0) { "khaali file" }
        return f
    }
    fun importFile(ctx: Context, src: File): File { val f = File(mediaDir(ctx), "q_${System.currentTimeMillis()}_${src.name}"); src.copyTo(f, overwrite = true); return f }

    /** "ye video" = the FRIDAY edit he just made (≤ 6 h), if any. */
    fun recentEdit(ctx: Context, now: Long = System.currentTimeMillis()): File? =
        File(File(ctx.filesDir, "autoedit"), "last_edit.mp4").takeIf { it.isFile && it.length() > 0 && now - it.lastModified() < 6 * 3_600_000L }

    // ------------------------------------------------------------------ firing
    fun nm(ctx: Context) = ctx.getSystemService(NotificationManager::class.java)
    private fun channels(ctx: Context) {
        nm(ctx).createNotificationChannel(NotificationChannel(CH, "Friday posts", NotificationManager.IMPORTANCE_DEFAULT))
        nm(ctx).createNotificationChannel(NotificationChannel(CH_TAP, "Friday post: 1 tap", NotificationManager.IMPORTANCE_HIGH))
    }

    fun shareIntent(ctx: Context, item: PostItem, platform: String): Intent? {
        val f = File(item.video); if (!f.isFile) return null
        val uri = PowerPack.fileUri(f)
        val base = Intent(Intent.ACTION_SEND).setType("video/mp4").putExtra(Intent.EXTRA_STREAM, uri).putExtra(Intent.EXTRA_TEXT, item.captionText)
            .putExtra(Intent.EXTRA_TITLE, item.title).putExtra(Intent.EXTRA_SUBJECT, item.title)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        base.clipData = ClipData.newRawUri("video", uri)
        val pkg = PostPlatform.pkg(platform)
        val acts = try { ctx.packageManager.queryIntentActivities(Intent(Intent.ACTION_SEND).setType("video/mp4").setPackage(pkg), 0).map { it.activityInfo.name } } catch (_: Throwable) { emptyList() }
        val pick = PostShare.pick(platform, acts) ?: return if (isInstalled(ctx, pkg)) base.setPackage(pkg) else null
        return base.setClassName(pkg, pick)
    }
    fun isInstalled(ctx: Context, pkg: String) = try { ctx.packageManager.getPackageInfo(pkg, 0); true } catch (_: Throwable) { false }

    fun copyCaption(ctx: Context, text: String) { try { ctx.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Friday caption", text)) } catch (_: Throwable) {} }

    private val running = HashSet<String>()

    /** The alarm went off (or he tapped "Abhi post"): post every still-queued platform, one after the other. */
    fun fire(ctx: Context, id: String, onlyPlatform: String? = null, fromTap: Boolean = false) {
        val app = ctx.applicationContext
        val item = store(app).get(id) ?: return
        val todo = item.platforms.filter { (onlyPlatform == null || it == onlyPlatform) && item.statusOf(it) in setOf(PostStatus.QUEUED, PostStatus.TAP, PostStatus.FAILED, PostStatus.SCHEDULED, PostStatus.WAIT_NET) }
        if (todo.isEmpty()) return
        synchronized(running) { if (!running.add(id)) return }
        runPlatforms(app, id, todo, fromTap)
    }

    private fun runPlatforms(app: Context, id: String, todo: List<String>, fromTap: Boolean) {
        if (todo.isEmpty()) { synchronized(running) { running.remove(id) }; return }
        val p = todo.first(); val rest = todo.drop(1)
        val item = store(app).get(id) ?: run { synchronized(running) { running.remove(id) }; return }
        fun next() { Assistant.main.postDelayed({ runPlatforms(app, id, rest, fromTap) }, 4000) }
        // v1.60 Autopilot: a connected account posts through the official API (no screen, no tap)
        if (SocialPost.route(app, item, p) == AutopilotRoute.API) { SocialPost.fireApi(app, id, p); runPlatforms(app, id, rest, fromTap); return }
        if (item.statusOf(p) == PostStatus.SCHEDULED) { next(); return }
        if (item.media != PostMedia.VIDEO) { mark(app, id, p, PostStatus.FAILED, PostWhy.PHOTO_NEEDS_IG); notifyDone(app, item, p, false, PostWhy.PHOTO_NEEDS_IG); next(); return }
        if (!File(item.video).isFile) { mark(app, id, p, PostStatus.FAILED, PostWhy.NO_VIDEO); notifyDone(app, item, p, false, PostWhy.NO_VIDEO); next(); return }
        val intent = shareIntent(app, item, p)
        if (intent == null) { mark(app, id, p, PostStatus.FAILED, PostWhy.noApp(p)); notifyDone(app, item, p, false, PostWhy.noApp(p)); next(); return }
        copyCaption(app, item.captionText)
        val svc = JarvisAccessibilityService.instance
        val locked = try { app.getSystemService(KeyguardManager::class.java).isKeyguardLocked } catch (_: Throwable) { false }
        if (svc == null || (locked && !fromTap)) {
            mark(app, id, p, PostStatus.TAP, if (svc == null) PostWhy.NO_A11Y else PostWhy.LOCKED)
            notifyTap(app, store(app).get(id) ?: item, p, if (svc == null) PostWhy.NO_A11Y else PostWhy.LOCKED); next(); return
        }
        mark(app, id, p, PostStatus.POSTING, "${PostPlatform.label(p)} khol rahi hoon")
        wakeScreen(app)
        KeepAwake.markAutomation(PostFlow.TIMEOUT_MS + 5000)
        try { svc.startActivity(intent) } catch (e: Throwable) {
            try { app.startActivity(intent) } catch (e2: Throwable) {
                mark(app, id, p, PostStatus.TAP, "App khud nahi khul paya (${e2.javaClass.simpleName})"); notifyTap(app, item, p, "App khud nahi khul paya — tap karo."); next(); return
            }
        }
        PostAutomator.run(p, item.captionText, item.title) { ok, why ->
            if (ok) { mark(app, id, p, PostStatus.POSTED, why); notifyDone(app, item, p, true, why)
                try { Assistant.say("${PostPlatform.label(p)} pe post bhej di, Boss — ${item.title.ifBlank { "video" }.take(40)}.") } catch (_: Throwable) {}
            } else { mark(app, id, p, PostStatus.TAP, why); notifyTap(app, store(app).get(id) ?: item, p, "Auto-tap atka ($why). Screen ready hai — 1 tap kar de.") }
            next()
        }
    }

    @Suppress("DEPRECATION")
    private fun wakeScreen(ctx: Context) {
        try {
            val pm = ctx.getSystemService(PowerManager::class.java)
            if (!pm.isInteractive) pm.newWakeLock(PowerManager.SCREEN_BRIGHT_WAKE_LOCK or PowerManager.ACQUIRE_CAUSES_WAKEUP, "jarvis:post").acquire(60_000)
        } catch (_: Throwable) {}
    }

    fun tapIntent(ctx: Context, id: String, platform: String) = PendingIntent.getActivity(ctx, req(id) + (if (platform == PostPlatform.IG) 1 else 2),
        Intent(ctx, PostTapActivity::class.java).putExtra("id", id).putExtra("platform", platform).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    private fun actionPi(ctx: Context, id: String, platform: String, act: String, n: Int) = PendingIntent.getBroadcast(ctx, req(id) + n,
        Intent(ctx, PostActionReceiver::class.java).setAction("$act:$id:$platform").putExtra("id", id).putExtra("platform", platform).putExtra("act", act), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

    @Suppress("DEPRECATION")
    fun notifyTap(ctx: Context, item: PostItem, platform: String, why: String) {
        channels(ctx)
        val tap = tapIntent(ctx, item.id, platform)
        val b = Notification.Builder(ctx, CH_TAP).setSmallIcon(R.drawable.ic_stat_jarvis)
            .setContentTitle("👆 Friday: ${PostPlatform.label(platform)} post — 1 tap kar de").setContentText(why)
            .setStyle(Notification.BigTextStyle().bigText("${item.title.ifBlank { item.videoName }}\n$why\nCaption clipboard pe hai (long-press → Paste)."))
            .setContentIntent(tap).setAutoCancel(true).setFullScreenIntent(tap, false)
            .addAction(Notification.Action.Builder(null, "▶️ Post karo", tap).build())
            .addAction(Notification.Action.Builder(null, "✅ Ho gaya", actionPi(ctx, item.id, platform, "done", 3)).build())
            .addAction(Notification.Action.Builder(null, "⏰ 15 min", actionPi(ctx, item.id, platform, "snooze", 4)).build())
        try { nm(ctx).notify(req(item.id) + (if (platform == PostPlatform.IG) 0 else 5000), b.build()) } catch (_: SecurityException) {}
    }

    fun notifyDone(ctx: Context, item: PostItem, platform: String, ok: Boolean, why: String) {
        channels(ctx)
        val open = PendingIntent.getActivity(ctx, 61, Intent(ctx, PostSchedulerActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val n = Notification.Builder(ctx, CH).setSmallIcon(R.drawable.ic_stat_jarvis)
            .setContentTitle(if (ok) "✅ ${PostPlatform.label(platform)}: post bhej di" else "❌ ${PostPlatform.label(platform)}: post nahi hui")
            .setContentText("${item.title.ifBlank { item.videoName }.take(50)} — $why").setContentIntent(open).setAutoCancel(true).build()
        try { nm(ctx).notify(req(item.id) + (if (platform == PostPlatform.IG) 0 else 5000), n) } catch (_: SecurityException) {}
    }

    /** One chat/voice summary of the queue. */
    fun summary(ctx: Context, now: Long = System.currentTimeMillis()): String {
        val up = store(ctx).upcoming()
        val log = store(ctx).log().takeLast(5).reversed()
        val sb = StringBuilder()
        if (up.isEmpty()) sb.append("🗓️ Queue khaali hai — koi post schedule nahi.\n") else {
            sb.append("🗓️ Post queue (${up.size}):\n")
            up.take(8).forEach { sb.append("• ${PostTime.label(it.at, now)} — ${it.title.ifBlank { it.videoName }.take(40)} → ${it.platforms.joinToString(" + ") { p -> PostPlatform.emoji(p) + " " + PostStatus.label(it.statusOf(p)) }}\n") }
        }
        if (log.isNotEmpty()) { sb.append("\n📜 Aakhri log:\n"); log.forEach { sb.append("• ${PostTime.label(it.at, now)} ${PostPlatform.emoji(it.platform)} ${PostStatus.label(it.result)} — ${it.title.take(30)}${if (it.reason.isNotBlank()) " (${it.reason.take(60)})" else ""}\n") } }
        return sb.toString().trim()
    }
}

class PostAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        val id = i.getStringExtra("id") ?: return
        Prefs.init(c)
        try { PostScheduler.fire(c, id) } catch (_: Throwable) {}
    }
}

class PostActionReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        val id = i.getStringExtra("id") ?: return; val p = i.getStringExtra("platform") ?: return
        when (i.getStringExtra("act")) {
            "done" -> PostScheduler.mark(c, id, p, PostStatus.POSTED, "tumne khud post kiya (✅ dabaya)")
            "snooze" -> { PostScheduler.store(c).update(id) { it.copy(at = System.currentTimeMillis() + 15 * 60_000L).with(p, PostStatus.QUEUED) }?.let { PostScheduler.arm(c, it) } }
            "approve" -> AutoPilot.approve(c, id)
            "confirm" -> SocialPost.confirm(c, id)   // v1.60 Autopilot: his one OK
            "skip" -> AutoPilot.skip(c, id)
        }
        try { PostScheduler.nm(c).cancelAll() } catch (_: Throwable) {}
    }
}

/** Tap on "1 tap kar de": unlock if needed, then the same share + tap-through (or just open the app with the caption on the clipboard). */
class PostTapActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val id = intent.getStringExtra("id"); val p = intent.getStringExtra("platform")
        if (id == null) { finish(); return }
        if (Build.VERSION.SDK_INT >= 27) { setShowWhenLocked(true); setTurnScreenOn(true) } else @Suppress("DEPRECATION") window.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON)
        val km = getSystemService(KeyguardManager::class.java)
        val go = { PostScheduler.fire(this, id, p, fromTap = true); finish() }
        if (km != null && km.isKeyguardLocked && Build.VERSION.SDK_INT >= 26) {
            km.requestDismissKeyguard(this, object : KeyguardManager.KeyguardDismissCallback() {
                override fun onDismissSucceeded() { go() }
                override fun onDismissCancelled() { finish() }
                override fun onDismissError() { finish() }
            })
        } else go()
    }
}

/** Drives Instagram/YouTube's post screens through the accessibility service with [PostFlow]. */
object PostAutomator {
    @Volatile var lastSteps: List<String> = emptyList(); private set
    fun run(platform: String, caption: String, title: String, done: (Boolean, String) -> Unit) {
        val st = PostFlow.State(platform, caption, title, System.currentTimeMillis())
        val steps = ArrayList<String>()
        val pkg = PostPlatform.pkg(platform)
        var finished = false
        fun finish(ok: Boolean, why: String) { if (finished) return; finished = true; lastSteps = steps; done(ok, why) }
        lateinit var tick: Runnable
        tick = Runnable {
            if (finished) return@Runnable
            val svc = JarvisAccessibilityService.instance ?: run { finish(false, "accessibility band ho gayi"); return@Runnable }
            val root = try { svc.windowRoot(pkg) } catch (_: Throwable) { null }
            val flat = ArrayList<Pair<UiNode, AccessibilityNodeInfo>>()
            if (root != null) flatten(root, flat, 0)
            val act = if (root == null && System.currentTimeMillis() - st.started < PostFlow.TIMEOUT_MS) PostFlow.Act.Wait else PostFlow.next(st, flat.map { it.first }, System.currentTimeMillis())
            when (act) {
                is PostFlow.Act.Done -> { finish(act.ok, act.reason + if (steps.isNotEmpty()) " · steps: ${steps.takeLast(5).joinToString(" → ")}" else ""); return@Runnable }
                is PostFlow.Act.Fill -> { val n = flat[act.i].second; steps += act.what; if (!fill(n, act.text)) steps += "${act.what} paste fail" }
                is PostFlow.Act.Tap -> { steps += act.what; try { svc.click(flat[act.i].second) } catch (_: Throwable) {} }
                PostFlow.Act.Wait -> {}
            }
            Assistant.main.postDelayed(tick, if (act is PostFlow.Act.Wait) 800 else 1300)
        }
        Assistant.main.postDelayed(tick, 2500)
    }

    private fun fill(n: AccessibilityNodeInfo, text: String): Boolean {
        try {
            n.performAction(AccessibilityNodeInfo.ACTION_FOCUS); n.performAction(AccessibilityNodeInfo.ACTION_CLICK)
            val b = Bundle().apply { putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text) }
            if (n.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, b)) return true
            return n.performAction(AccessibilityNodeInfo.ACTION_PASTE)   // caption is already on the clipboard
        } catch (_: Throwable) { return false }
    }

    private fun flatten(n: AccessibilityNodeInfo, out: MutableList<Pair<UiNode, AccessibilityNodeInfo>>, depth: Int) {
        if (depth > 40 || out.size > 700) return
        try {
            if (n.isVisibleToUser) out += UiNode(n.text?.toString().orEmpty(), n.contentDescription?.toString().orEmpty(), n.viewIdResourceName.orEmpty(),
                (if (Build.VERSION.SDK_INT >= 26) n.hintText?.toString() else null).orEmpty(), n.className?.toString().orEmpty(), n.isEditable, n.isClickable, n.isEnabled, n.isSelected) to n
            for (i in 0 until n.childCount) n.getChild(i)?.let { flatten(it, out, depth + 1) }
        } catch (_: Throwable) {}
    }
}

/** 📤 FRIDAY Posts screen: setup checks · new post form · day-wise queue · log. */
class PostSchedulerActivity : Activity() {
    companion object { const val REQ_VIDEO = 7101; const val REQ_THUMB = 7102; const val EXTRA_WHEN = "when"; const val EXTRA_PLATFORM = "platform"
        /** v1.60: prefill from the export screen ("📅 Schedule karo"): a file path or a content uri, plus "t" title / "c" caption. */
        const val EXTRA_FILE = "file"; const val EXTRA_URI = "uri" }
    private var images: List<File> = emptyList()
    private lateinit var body: LinearLayout
    private var video: File? = null; private var thumb: File? = null
    private var at: Long = 0L
    private var platforms = mutableSetOf(PostPlatform.IG, PostPlatform.YT)
    private var titleF: EditText? = null; private var capF: EditText? = null
    private var note = ""
    private val onBus: () -> Unit = { if (!isFinishing) render() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Prefs.init(this)
        val (root, c, f) = UiKit.screen(this); setContentView(root); try { Perms.applyInsets(root) } catch (_: Throwable) {}
        body = c
        val now = System.currentTimeMillis()
        at = intent.getStringExtra(EXTRA_WHEN)?.let { PostTime.parse(it, now) } ?: PostTime.parse("aaj shaam 6 baje", now)!!.let { if (it <= now) it + 86_400_000L else it }
        intent.getStringExtra(EXTRA_PLATFORM)?.let { platforms = PostPlatform.of(it).toMutableSet() }
        if (intent.getBooleanExtra("useRecent", false)) PostScheduler.recentEdit(this)?.let { video = it }
        val pre = intent.getStringExtra(EXTRA_FILE)?.let { File(it) }?.takeIf { it.isFile }; val preUri = intent.getStringExtra(EXTRA_URI)
        if (pre != null || preUri != null) { note = "Video le rahi hoon…"; Assistant.io.execute {
            val r = try { if (pre != null) PostScheduler.importFile(this, pre) else PostScheduler.importMedia(this, Uri.parse(preUri), "mp4") } catch (_: Exception) { null }
            runOnUiThread { video = r; note = if (r == null) "❌ Video copy nahi hui" else ""; render() } } }
        f.addView(UiKit.primary(this, "📅 Schedule karo") { queue() })
        render()
    }
    override fun onResume() { super.onResume(); HomeBus.on(onBus); render() }
    override fun onPause() { super.onPause(); HomeBus.off(onBus) }

    private fun keepText() { titleF?.text?.toString()?.let { intent.putExtra("t", it) }; capF?.text?.toString()?.let { intent.putExtra("c", it) } }

    fun render() {
        keepText()
        val c = body; c.removeAllViews()
        val now = System.currentTimeMillis()
        c.addView(UiKit.appBar(this, "📅 Autopilot", { finish() }))
        c.addView(UiKit.helper(this, "Video/photo + time do. Account connect hai to Friday official tareeke se khud post karti hai (YouTube khud time pe publish karta hai). Connect nahi to time pe app kholke post karti hoon. Sirf wahi post hoga jo tum queue karoge."))
        c.addView(AutopilotUi.build(this, AutopilotUi.state(this, now), full = true) { render() })   // v1.60 connect status + "bina pooche"
        // setup (only for platforms still on the old open-the-app route)
        val needsShare = platforms.any { p -> !((p == PostPlatform.YT && SocialStore.ytConnected(this)) || (p == PostPlatform.IG && SocialStore.igConnected(this))) }
        val a11y = JarvisAccessibilityService.instance != null || !needsShare
        val exact = try { Compat.canExact(this) } catch (_: Throwable) { true }
        val batt = try { Perms.batteryExempt(this) } catch (_: Throwable) { false }
        if (!a11y || !exact || !batt) {
            val box = UiKit.box(this, warn = true)
            box.addView(UiKit.label(this, "⚙️ Auto-post ke liye ye ON karo"))
            if (!a11y) box.addView(UiKit.valueRow(this, "♿", "Friday Accessibility", "Iske bina caption/Post tap nahi hoga (sirf '1 tap' notification)", "ON karo") { try { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) } catch (_: Exception) {} })
            if (!exact) box.addView(UiKit.valueRow(this, "⏰", "Exact time alarm", "Theek time pe chalane ke liye", "Allow") { try { startActivity(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:$packageName"))) } catch (_: Exception) {} })
            if (!batt) box.addView(UiKit.valueRow(this, "🔋", "Battery: Unrestricted", "Samsung raat mein app band na kare", "Kholo") { try { @Suppress("BatteryLife") startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName"))) } catch (_: Exception) {} })
            c.addView(box)
        }
        // form
        c.addView(UiKit.section(this, "Naya post"))
        c.addView(UiKit.valueRow(this, if (images.isEmpty()) "🎬" else "🖼️", "Video ya photo", when { images.size > 1 -> "Carousel: ${images.size} photos (sirf Instagram)"; images.size == 1 -> "Photo: ${images[0].name} (sirf Instagram)"; else -> video?.name ?: "Abhi nahi chuna (2–10 photos = carousel)" },
            if (video == null && images.isEmpty()) "Chuno" else "Badlo") { pick("video/*", REQ_VIDEO) })
        PostScheduler.recentEdit(this)?.takeIf { video == null }?.let { r -> c.addView(UiKit.ghost(this, "⚡ Friday ki aakhri edit lo (${PostTime.label(r.lastModified(), now)})") { note = "Copy ho raha…"; Assistant.io.execute { val f = PostScheduler.importFile(this, r); runOnUiThread { video = f; note = ""; render() } } }) }
        titleF = UiKit.field(this, "Title (YouTube)", intent.getStringExtra("t") ?: "").also { c.addView(it) }
        capF = UiKit.field(this, "Caption + #hashtags (Instagram / description)", intent.getStringExtra("c") ?: "").apply { isSingleLine = false; minLines = 3; maxLines = 6; minHeight = UiKit.dp(this@PostSchedulerActivity, 96) }.also { c.addView(it) }
        c.addView(UiKit.ghost(this, "✨ AI se title + caption + hashtags (English)") { aiFill() })
        c.addView(UiKit.valueRow(this, "🖼️", "Thumbnail (optional)", thumb?.name ?: "Gallery mein save hogi — app mein cover chuno", if (thumb == null) "Chuno" else "Badlo") { pick("image/*", REQ_THUMB) })
        c.addView(UiKit.label(this, "Kahan post karna hai"))
        c.addView(UiKit.chips(this, listOf("both" to "📸 + ▶️ Dono", PostPlatform.IG to "📸 Instagram Reels", PostPlatform.YT to "▶️ YouTube Shorts").map { (k, l) ->
            val on = if (k == "both") platforms.size == 2 else platforms == setOf(k)
            UiKit.chip(this, (if (on) "● " else "") + l, if (on) UiKit.ChipKind.WARN else UiKit.ChipKind.NORMAL).apply { isClickable = true; setOnClickListener { platforms = PostPlatform.of(k).toMutableSet(); render() } }
        }))
        c.addView(UiKit.valueRow(this, "🗓️", "Kab", PostTime.label(at, now), "Badlo") { pickDate() })
        best?.let { b -> c.addView(UiKit.chip(this, "⏰ ${PostTime.label(BestTime.next(b, now), now)} — ${b.why}", UiKit.ChipKind.OK).apply { isClickable = true; setOnClickListener { at = BestTime.next(b, System.currentTimeMillis()); render() } }) }
        val quick = UiKit.field(this, "Ya likho: kal 6 baje / parso subah 9 baje", "")
        quick.setOnEditorActionListener { v, _, _ -> PostTime.parse(v.text.toString(), System.currentTimeMillis())?.let { at = it; render() }; true }
        c.addView(quick)
        if (note.isNotBlank()) c.addView(UiKit.text(this, note, 14f, UiKit.ACCENT, bold = true))
        // queue by day
        val up = PostScheduler.store(this).upcoming()
        c.addView(UiKit.section(this, "Queue (${up.size})"))
        if (up.isEmpty()) c.addView(UiKit.helper(this, "Koi post queue mein nahi. Bolo: \"Friday, kal 6 baje ye video Instagram pe daal\"."))
        up.groupBy { PostTime.dayLabel(it.at, now) }.forEach { (day, items) ->
            c.addView(UiKit.label(this, "📅 $day"))
            items.forEach { c.addView(card(it, now)) }
        }
        val log = PostScheduler.store(this).log().takeLast(15).reversed()
        if (log.isNotEmpty()) {
            c.addView(UiKit.section(this, "Log (posted / failed)"))
            log.forEach { e -> c.addView(UiKit.text(this, "${PostTime.label(e.at, now)} ${PostPlatform.emoji(e.platform)} ${PostStatus.label(e.result)} · ${e.title.take(28)}${if (e.reason.isNotBlank()) "\n   ${e.reason.take(110)}" else ""}", 13f,
                if (e.result == PostStatus.POSTED) UiKit.OK else if (e.result == PostStatus.FAILED || e.result == PostStatus.TAP) UiKit.ACCENT else UiKit.DIM).apply { setPadding(0, UiKit.dp(this@PostSchedulerActivity, 4), 0, 0) }) }
        }
        c.addView(UiKit.helper(this, "Sach: Instagram/YouTube app update se button badle to auto-tap atak sakta hai — tab \"1 tap kar de\" notification aayega. Time pe phone ON + net chahiye; lock ho to unlock karke tap. YouTube/Instagram ka cover (thumbnail) share se set nahi hota — thumbnail gallery mein save hoti hai, app mein chuno."))
        c.addView(UiKit.ghost(this, "🤖 Friday Auto-Pilot (Drive folder se roz)") { startActivity(Intent(this, AutoPilotActivity::class.java)) })
    }

    private fun card(it: PostItem, now: Long): View {
        val box = UiKit.box(this)
        box.addView(UiKit.text(this, "${PostTime.hm(it.at)} · ${it.title.ifBlank { it.videoName }.take(50)}", 15f, UiKit.TEXT, bold = true))
        if (it.caption.isNotBlank()) box.addView(UiKit.text(this, it.caption.take(90), 13f, UiKit.DIM))
        box.addView(UiKit.chips(this, it.platforms.map { p -> UiKit.chip(this, "${PostPlatform.emoji(p)} ${PostStatus.label(it.statusOf(p))}", if (it.statusOf(p) == PostStatus.POSTED) UiKit.ChipKind.OK else UiKit.ChipKind.NORMAL) } +
            (if (it.source == "autopilot") listOf(UiKit.chip(this, "🤖 Auto-Pilot")) else emptyList())))
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        if (it.statusOf(it.platforms.first()) == PostStatus.APPROVAL || it.platforms.any { p -> it.statusOf(p) == PostStatus.APPROVAL })
            row.addView(UiKit.chip(this, "👍 OK, post karo", UiKit.ChipKind.OK).apply { isClickable = true; setOnClickListener { _ -> if (it.source == "autopilot") AutoPilot.approve(this@PostSchedulerActivity, it.id) else SocialPost.confirm(this@PostSchedulerActivity, it.id); render() } })
        else if (it.platforms.any { p -> it.statusOf(p) in setOf(PostStatus.QUEUED, PostStatus.TAP, PostStatus.FAILED, PostStatus.WAIT_NET) }) row.addView(UiKit.chip(this, "▶️ Abhi post", UiKit.ChipKind.WARN).apply { isClickable = true; setOnClickListener { _ -> PostScheduler.fire(this@PostSchedulerActivity, it.id, fromTap = true) } })
        row.addView(UiKit.chip(this, "✖ Hatao").apply { isClickable = true; setOnClickListener { _ -> PostScheduler.cancel(this@PostSchedulerActivity, it.id); render() } })
        box.addView(row)
        return box
    }

    private fun pick(type: String, req: Int) {
        try { startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType(if (req == REQ_VIDEO) "*/*" else type)
                .apply { if (req == REQ_VIDEO) { putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("video/*", "image/*")); putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true) } }, req) } catch (_: Exception) { Toast.makeText(this, "File picker nahi khula", Toast.LENGTH_SHORT).show() }
    }
    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (resultCode != RESULT_OK) return
        // v1.60: video, one photo, or 2–10 photos (carousel)
        val uris = (data?.clipData?.let { cd -> (0 until cd.itemCount).map { cd.getItemAt(it).uri } } ?: listOfNotNull(data?.data)).take(10)
        if (requestCode == REQ_VIDEO && uris.isNotEmpty()) {
            val types = uris.map { contentResolver.getType(it).orEmpty() }
            if (types.any { it.startsWith("image/") }) {
                note = "Photos copy ho rahi…"; render()
                Assistant.io.execute {
                    val fs = uris.filterIndexed { i, _ -> types[i].startsWith("image/") }.mapNotNull { x -> try { PostScheduler.importMedia(this, x, "jpg") } catch (_: Exception) { null } }
                    runOnUiThread { images = fs; video = null; platforms = mutableSetOf(PostPlatform.IG); note = if (fs.isEmpty()) "❌ Photos copy nahi hui" else ""; render() }
                }
                return
            }
            images = emptyList()
        }
        val u = uris.firstOrNull() ?: return
        note = "Copy ho raha…"; render()
        Assistant.io.execute {
            val r = try { PostScheduler.importMedia(this, u, if (requestCode == REQ_VIDEO) "mp4" else "jpg") } catch (e: Exception) { null }
            runOnUiThread {
                if (r == null) note = "❌ File copy nahi hui (storage full?)" else { note = ""; if (requestCode == REQ_VIDEO) video = r else { thumb = r; PostThumb.saveToGallery(this, r) } }
                render()
            }
        }
    }
    private var best: BestTime.Pick? = null
    override fun onStart() { super.onStart()
        if (best == null) Assistant.io.execute { val b = try { BestTime.pick(StudioNet.signals(false).uploads) } catch (_: Throwable) { BestTime.pick(emptyList()) }; runOnUiThread { best = b; if (!isFinishing) render() } } }
    /** v1.60: AI fills English title / caption / hashtags (AI Brain → his Gemini key → offline); he can edit. */
    private fun aiFill() {
        keepText(); val name = (video ?: images.firstOrNull())?.name ?: run { note = "⚠️ Pehle video/photo chuno"; render(); return }
        note = "✨ Likh rahi hoon…"; render()
        Assistant.io.execute {
            val m = AutopilotAi.meta(this, name, intent.getStringExtra("t").orEmpty(), PostPlatform.ALL.filter { it in platforms })
            runOnUiThread { intent.putExtra("t", m.title); intent.putExtra("c", m.captionFull); intent.putExtra("d", m.description.ifBlank { m.caption }); note = if (m.ai) "" else "AI key nahi mili — simple text daala, badal lo."
                titleF = null; capF = null; render() }
        }
    }
    private fun pickDate() {
        val cal = Calendar.getInstance().apply { timeInMillis = at }
        DatePickerDialog(this, { _, y, m, d ->
            TimePickerDialog(this, { _, h, mi -> at = Calendar.getInstance().apply { set(y, m, d, h, mi, 0); set(Calendar.MILLISECOND, 0) }.timeInMillis; render() },
                cal.get(Calendar.HOUR_OF_DAY), cal.get(Calendar.MINUTE), false).show()
        }, cal.get(Calendar.YEAR), cal.get(Calendar.MONTH), cal.get(Calendar.DAY_OF_MONTH)).show()
    }
    private fun queue() {
        keepText()
        val now = System.currentTimeMillis()
        val media = when { images.size > 1 -> PostMedia.CAROUSEL; images.size == 1 -> PostMedia.IMAGE; else -> PostMedia.VIDEO }
        if (media != PostMedia.VIDEO) platforms = mutableSetOf(PostPlatform.IG)
        val v = if (media == PostMedia.VIDEO) video else images.first()
        val err = PostCheck.form(v?.isFile == true, at, now, platforms)
        if (err != null) { note = "⚠️ $err"; render(); return }
        val cap = intent.getStringExtra("c").orEmpty().trim()
        val base = PostItem(PostScheduler.newId(), v!!.absolutePath, intent.getStringExtra("t").orEmpty().trim(), cap, thumb?.absolutePath.orEmpty(),
            PostPlatform.ALL.filter { it in platforms }, at, emptyMap(), "manual", "", now, v.name,
            media = media, images = images.map { it.absolutePath }, description = intent.getStringExtra("d").orEmpty(), hashtags = PostAi.tags(cap.substringAfterLast("\n\n", "")))
        val go = { item: PostItem ->
            val q = PostScheduler.add(this, item)
            val waiting = q.platforms.any { q.statusOf(it) == PostStatus.APPROVAL }
            note = (if (waiting) "👀 OK baaki: " else "✅ Queue ho gaya: ") + "${PostTime.label(at, now)} → ${q.platforms.joinToString(" + ") { PostPlatform.label(it) }}"
            video = null; thumb = null; images = emptyList(); intent.removeExtra("t"); intent.removeExtra("c"); intent.removeExtra("d")
            render()
        }
        val pl = SocialPost.plan(this, base, now)
        if (pl.needsConfirm) AlertDialog.Builder(this).setTitle("Public post — pakka?").setMessage(AutopilotRoute.confirmLine(base, now))
            .setPositiveButton("✅ Haan, schedule karo") { _, _ -> go(base.copy(confirmed = true)) }.setNegativeButton("Ruko", null).show()
        else go(base)
    }
}

/** Form checks (pure, Hinglish). */
object PostCheck {
    fun form(hasVideo: Boolean, at: Long, now: Long, platforms: Set<String>): String? = when {
        !hasVideo -> "Pehle video chuno."
        platforms.isEmpty() -> "Instagram ya YouTube chuno."
        at < now + 30_000L -> "Time aage ka chuno (abhi ke liye 'Abhi post' dabao)."
        at > now + 60L * 86_400_000L -> "2 mahine se aage ka time nahi."
        else -> null
    }
}

/** Thumbnail → Pictures/JARVIS so he can pick it as the cover inside Instagram/YouTube (share intents can't set it). */
object PostThumb {
    fun saveToGallery(ctx: Context, f: File): Boolean = try {
        if (Build.VERSION.SDK_INT >= 29) {
            val cv = android.content.ContentValues().apply { put(android.provider.MediaStore.MediaColumns.DISPLAY_NAME, "FRIDAY_thumb_${System.currentTimeMillis()}.jpg"); put(android.provider.MediaStore.MediaColumns.MIME_TYPE, "image/jpeg")
                put(android.provider.MediaStore.MediaColumns.RELATIVE_PATH, android.os.Environment.DIRECTORY_PICTURES + "/Friday") }
            val uri = ctx.contentResolver.insert(android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI, cv)
            if (uri != null) { ctx.contentResolver.openOutputStream(uri)?.use { o -> f.inputStream().use { it.copyTo(o) } }; true } else false
        } else false
    } catch (_: Throwable) { false }
}
