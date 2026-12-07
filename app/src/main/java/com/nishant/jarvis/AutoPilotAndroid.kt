package com.nishant.jarvis

import android.app.Activity
import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.app.TimePickerDialog
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import android.os.StatFs
import android.widget.LinearLayout
import org.json.JSONArray
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** v1.29 🤖 FRIDAY Auto-Pilot — Android side: config, daily alarm, download → edit → meta → Post Scheduler. */
object AutoPilot {
    private const val CH = "friday_autopilot"
    private const val NID = 6301
    private fun sp(ctx: Context) = ctx.getSharedPreferences("friday_autopilot", Context.MODE_PRIVATE)
    fun config(ctx: Context) = AutoPilotConfig.from(sp(ctx).getString("config", null))
    fun save(ctx: Context, c: AutoPilotConfig) { sp(ctx).edit().putString("config", c.json().toString()).apply(); schedule(ctx); HomeBus.changed() }
    fun done(ctx: Context): Set<String> = sp(ctx).getStringSet("done", emptySet()) ?: emptySet()
    fun addDone(ctx: Context, id: String) { sp(ctx).edit().putStringSet("done", done(ctx) + id).apply() }
    fun resetDone(ctx: Context) { sp(ctx).edit().remove("done").apply(); HomeBus.changed() }
    fun days(ctx: Context): List<AutoPilotDay> = try { JSONArray(sp(ctx).getString("days", "[]")).let { a -> (0 until a.length()).map { AutoPilotDay.from(a.getJSONObject(it)) } } } catch (_: Exception) { emptyList() }
    fun addDay(ctx: Context, d: AutoPilotDay) { sp(ctx).edit().putString("days", JSONArray((days(ctx) + d).takeLast(30).map { it.json() }).toString()).apply(); HomeBus.changed() }
    @Volatile var status: String = ""; private set
    @Volatile var running = false; private set
    private fun setStatus(ctx: Context, s: String) { status = s; HomeBus.changed(); try { nm(ctx).notify(NID, progress(ctx, s)) } catch (_: Throwable) {} }

    /** From chat/voice: "<drive folder link> roz 6 baje post kar (pehle mujhe dikha)". */
    fun configure(ctx: Context, url: String, whenText: String, platformText: String, approveWords: Boolean?): AutoPilotConfig {
        val id = DriveFolder.id(url) ?: throw IllegalArgumentException(AutoPilotErr.BAD_LINK)
        val now = System.currentTimeMillis()
        val cur = config(ctx)
        val min = PostTime.parse(whenText, now)?.let { at -> Calendar.getInstance().apply { timeInMillis = at }.let { it.get(Calendar.HOUR_OF_DAY) * 60 + it.get(Calendar.MINUTE) } } ?: cur.minuteOfDay
        val c = cur.copy(url = url.trim(), folderId = id, minuteOfDay = min, platforms = PostPlatform.of(platformText), approve = approveWords ?: cur.approve, enabled = true)
        save(ctx, c); return c
    }

    // ------------------------------------------------------------------ schedule
    fun nextRun(c: AutoPilotConfig, now: Long, lastRunDay: String?): Long {
        val cal = Calendar.getInstance().apply { timeInMillis = now; set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0); set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0) }
        cal.add(Calendar.MINUTE, c.minuteOfDay - c.leadMin)
        val today = dayKey(now)
        if (cal.timeInMillis <= now) { if (lastRunDay == today) cal.add(Calendar.DAY_OF_MONTH, 1) else if (now - cal.timeInMillis > c.leadMin * 60_000L) cal.add(Calendar.DAY_OF_MONTH, 1) else return now + 5_000L }
        return cal.timeInMillis
    }
    fun dayKey(t: Long): String = SimpleDateFormat("yyyy-MM-dd", Locale.ENGLISH).format(Date(t))
    private fun pi(ctx: Context) = PendingIntent.getBroadcast(ctx, 6300, Intent(ctx, AutoPilotReceiver::class.java), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    fun schedule(ctx: Context) {
        val c = config(ctx)
        val am = ctx.getSystemService(AlarmManager::class.java)
        if (!c.enabled || c.folderId.isBlank()) { try { am.cancel(pi(ctx)) } catch (_: Throwable) {}; return }
        val at = nextRun(c, System.currentTimeMillis(), sp(ctx).getString("lastRun", null))
        sp(ctx).edit().putLong("nextAt", at).apply()
        val show = PendingIntent.getActivity(ctx, 6300, Intent(ctx, AutoPilotActivity::class.java), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        try { Compat.alarmClock(ctx, at, show, pi(ctx)) } catch (_: Throwable) {}
    }
    fun nextAt(ctx: Context) = sp(ctx).getLong("nextAt", 0L)
    fun retryIn(ctx: Context, min: Int) {
        val at = System.currentTimeMillis() + min * 60_000L; sp(ctx).edit().putLong("nextAt", at).apply()
        val show = PendingIntent.getActivity(ctx, 6300, Intent(ctx, AutoPilotActivity::class.java), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        try { Compat.alarmClock(ctx, at, show, pi(ctx)) } catch (_: Throwable) {}
    }

    // ------------------------------------------------------------------ listing / download
    fun list(c: AutoPilotConfig): List<DriveFile> {
        val conn = URL(DriveFolder.listUrl(c.folderId)).openConnection() as HttpURLConnection
        conn.connectTimeout = 20_000; conn.readTimeout = 30_000; conn.setRequestProperty("User-Agent", ToolExec.UA)
        try {
            val code = conn.responseCode
            val html = (if (code in 200..299) conn.inputStream else conn.errorStream)?.bufferedReader()?.use { it.readText() } ?: ""
            if (DriveFolder.looksPrivate(code, html)) throw IllegalStateException("ERR:" + AutoPilotErr.NOT_PUBLIC)
            return DriveFolder.parse(html)
        } finally { conn.disconnect() }
    }

    /** Streams a public Drive file to [out]; answers the large-file confirm page once. */
    fun download(f: DriveFile, out: File, onPct: (Int) -> Unit) {
        var url = DriveFolder.downloadUrl(f.id)
        for (attempt in 0..2) {
            val conn = URL(url).openConnection() as HttpURLConnection
            conn.connectTimeout = 20_000; conn.readTimeout = 60_000; conn.instanceFollowRedirects = true; conn.setRequestProperty("User-Agent", ToolExec.UA)
            try {
                val code = conn.responseCode; val type = conn.contentType ?: ""
                if (code == 403 || code == 429) throw IllegalStateException("ERR:" + AutoPilotErr.QUOTA)
                if (code == 404) throw IllegalStateException("ERR:" + AutoPilotErr.NOT_PUBLIC)
                if (code !in 200..299) throw IllegalStateException("ERR:Drive ne download nahi diya (code $code).")
                if (type.contains("text/html")) {
                    val html = conn.inputStream.bufferedReader().use { it.readText() }
                    if (DriveFolder.quotaHit(html)) throw IllegalStateException("ERR:" + AutoPilotErr.QUOTA)
                    url = DriveFolder.confirmUrl(html) ?: throw IllegalStateException("ERR:" + if (html.contains("accounts.google.com")) AutoPilotErr.NOT_PUBLIC else "Drive ka download page samajh nahi aaya.")
                    continue
                }
                val len = conn.contentLengthLong
                if (len > 700L * 1024 * 1024) throw IllegalStateException("ERR:" + AutoPilotErr.TOO_BIG)
                out.parentFile?.mkdirs()
                var got = 0L; var lastPct = -1
                conn.inputStream.use { input -> out.outputStream().use { o ->
                    val buf = ByteArray(64 * 1024)
                    while (true) { val n = input.read(buf); if (n < 0) break; o.write(buf, 0, n); got += n
                        if (got > 700L * 1024 * 1024) throw IllegalStateException("ERR:" + AutoPilotErr.TOO_BIG)
                        if (len > 0) { val p = (got * 100 / len).toInt(); if (p != lastPct) { lastPct = p; onPct(p) } } }
                } }
                if (got < 10_000) throw IllegalStateException("ERR:Download adhoora/khaali aaya.")
                return
            } finally { conn.disconnect() }
        }
        throw IllegalStateException("ERR:Drive ka bada-file page baar baar aaya — kal phir try.")
    }

    private fun freeBytes(dir: File) = try { StatFs(dir.absolutePath).availableBytes } catch (_: Throwable) { Long.MAX_VALUE }

    // ------------------------------------------------------------------ the daily run
    /** Blocking — call from AutoPilotService's worker thread. */
    fun runOnce(ctx: Context, manual: Boolean) {
        if (running) return
        running = true
        val c = config(ctx)
        val today = dayKey(System.currentTimeMillis())
        sp(ctx).edit().putString("lastRun", today).apply()
        var fileName = ""
        try {
            if (c.folderId.isBlank()) throw IllegalStateException("ERR:" + AutoPilotErr.BAD_LINK)
            setStatus(ctx, "📂 Drive folder dekh rahi hoon…")
            val files = list(c)
            if (files.none { it.isVideo }) throw IllegalStateException("ERR:" + AutoPilotErr.NO_VIDEOS)
            val next = DriveFolder.pickNext(files, done(ctx)) ?: throw IllegalStateException("ERR:" + AutoPilotErr.ALL_DONE)
            fileName = next.name
            val dir = File(File(ctx.filesDir, "autoedit"), "autopilot").apply { mkdirs() }
            if (freeBytes(dir) < 1024L * 1024 * 1024) throw IllegalStateException("ERR:" + AutoPilotErr.NO_SPACE)
            val raw = File(dir, "raw_${next.id}.mp4")
            setStatus(ctx, "⬇️ ${next.name.take(30)} download ho rahi…")
            download(next, raw) { p -> if (p % 5 == 0) setStatus(ctx, "⬇️ ${next.name.take(30)} — $p%") }
            // edit with FRIDAY (his saved PRO defaults: JumpCut + captions + zooms; reference style if any)
            if (EditRunner.busy) { retryIn(ctx, 20); throw IllegalStateException("ERR:" + AutoPilotErr.BUSY) }
            setStatus(ctx, "✂️ Friday edit kar rahi hai (cuts, captions, zoom)…")
            val job = AutoEditJob(raw.absolutePath, pro = AutoEditActivity.defaultPro().copy(captions = true, thumbnail = true))
            val latch = CountDownLatch(1); var edited: AutoEditJob? = null; var editErr: String? = null
            EditRunner.onFinished = { j, err -> edited = j; editErr = err; latch.countDown() }
            var startedEdit = false
            Assistant.main.post { startedEdit = EditRunner.start(ctx, job, analyze = true); if (!startedEdit) { EditRunner.onFinished = null; editErr = AutoPilotErr.BUSY; latch.countDown() } }
            if (!latch.await(120, TimeUnit.MINUTES)) { editErr = "Edit 2 ghante mein khatam nahi hua." }
            val ej = edited
            val outFile = ej?.outputFile?.let { File(it) }?.takeIf { it.isFile }
            val video = PostScheduler.importFile(ctx, outFile ?: raw)
            try { raw.delete() } catch (_: Throwable) {}
            setStatus(ctx, "✍️ Title, caption, hashtags…")
            val spoken = ej?.plan?.words?.joinToString(" ") { it.text }.orEmpty()
            val plan = ej?.plan
            val meta = if (plan != null && plan.title.isNotBlank()) PostAi.Meta(plan.title.take(90), plan.description.ifBlank { plan.hook }, (plan.hashtags.map { if (it.startsWith("#")) it else "#$it" } + PostAi.tags(c.hashtags)).distinct().take(8), true)
                else PostAi.meta(next.name, spoken, c.hashtags, c.platforms)
            val thumb = ej?.thumbFile?.takeIf { File(it).isFile } ?: frameThumb(ctx, video)
            val now = System.currentTimeMillis()
            val postAt = Calendar.getInstance().apply { timeInMillis = now; set(Calendar.HOUR_OF_DAY, c.minuteOfDay / 60); set(Calendar.MINUTE, c.minuteOfDay % 60); set(Calendar.SECOND, 0) }.timeInMillis
                .let { if (it < now + 60_000L) now + 60_000L else it }
            val approve = c.approve || outFile == null   // edit failed → never post the raw video without his OK
            val item = PostItem(PostScheduler.newId(), video.absolutePath, meta.title, meta.captionFull, thumb.orEmpty(), c.platforms, postAt,
                c.platforms.associateWith { if (approve) PostStatus.APPROVAL else PostStatus.QUEUED }, "autopilot",
                if (outFile == null) "Edit nahi hua (${editErr ?: "?"}) — original video" else "", now, next.name)
            PostScheduler.add(ctx, item)
            addDone(ctx, next.id)
            val txt = (if (outFile == null) "⚠️ Edit nahi hua (${editErr?.take(60)}), original video taiyaar. " else "✅ Edit + caption ready. ") +
                (if (approve) "Tera OK chahiye (notification) — phir ${PostTime.hm(postAt)} pe post." else "${PostTime.hm(postAt)} pe ${c.platforms.joinToString(" + ") { PostPlatform.label(it) }} pe post hogi.")
            addDay(ctx, AutoPilotDay(today, now, next.name, outFile != null, txt + if (!meta.ai) " (Caption offline bana — Gemini key nahi/quota khatam)" else ""))
            if (approve) notifyApprove(ctx, item) else notify(ctx, "🤖 Auto-Pilot: aaj ki video ready", "${meta.title.take(50)} — ${PostTime.hm(postAt)} pe post")
            status = txt
        } catch (e: Throwable) {
            val why = AutoPilotErr.of(e)
            addDay(ctx, AutoPilotDay(today, System.currentTimeMillis(), fileName, false, "❌ $why"))
            notify(ctx, "🤖 Auto-Pilot: aaj nahi hua", why)
            if (why == AutoPilotErr.NET) retryIn(ctx, 20)
            status = "❌ $why"
        } finally {
            running = false
            try { nm(ctx).cancel(NID) } catch (_: Throwable) {}
            if (!manual && nextAt(ctx) <= System.currentTimeMillis()) schedule(ctx) else if (manual) schedule(ctx)
            HomeBus.changed()
        }
    }

    private fun frameThumb(ctx: Context, video: File): String? = try {
        val b = AutoEditEngine.frameAt(ctx, Uri.fromFile(video), 1500, 1080)
        if (b == null) null else { val f = File(PostScheduler.mediaDir(ctx), "thumb_${System.currentTimeMillis()}.jpg"); f.outputStream().use { b.compress(android.graphics.Bitmap.CompressFormat.JPEG, 90, it) }
            PostThumb.saveToGallery(ctx, f); f.absolutePath }
    } catch (_: Throwable) { null }

    fun approve(ctx: Context, id: String) {
        val it = PostScheduler.store(ctx).update(id) { it.copy(status = it.platforms.associateWith { p -> if (it.statusOf(p) == PostStatus.APPROVAL) PostStatus.QUEUED else it.statusOf(p) }) } ?: return
        PostScheduler.store(ctx).addLog(PostLogEntry(System.currentTimeMillis(), id, it.platforms.first(), "approved", "tumne OK kiya", it.title))
        if (it.at <= System.currentTimeMillis() + 30_000L) PostScheduler.fire(ctx, id, fromTap = true) else PostScheduler.arm(ctx, it)
        HomeBus.changed()
    }
    fun skip(ctx: Context, id: String) { PostScheduler.cancel(ctx, id); PostScheduler.store(ctx).get(id)?.let { PostScheduler.store(ctx).addLog(PostLogEntry(System.currentTimeMillis(), id, it.platforms.first(), PostStatus.CANCELLED, "tumne skip kiya", it.title)) } }

    // ------------------------------------------------------------------ notifications
    fun nm(ctx: Context) = ctx.getSystemService(NotificationManager::class.java)
    private fun channels(ctx: Context) {
        nm(ctx).createNotificationChannel(NotificationChannel(CH, "Friday Auto-Pilot", NotificationManager.IMPORTANCE_HIGH))
        nm(ctx).createNotificationChannel(NotificationChannel("${CH}_run", "Auto-Pilot progress", NotificationManager.IMPORTANCE_LOW))
    }
    fun progress(ctx: Context, s: String): Notification { channels(ctx)
        return Notification.Builder(ctx, "${CH}_run").setSmallIcon(R.drawable.ic_stat_jarvis).setContentTitle("🤖 Friday Auto-Pilot").setContentText(s).setOngoing(true).setOnlyAlertOnce(true)
            .setContentIntent(PendingIntent.getActivity(ctx, 6302, Intent(ctx, AutoPilotActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)).build() }
    fun notify(ctx: Context, title: String, text: String) { channels(ctx)
        val n = Notification.Builder(ctx, CH).setSmallIcon(R.drawable.ic_stat_jarvis).setContentTitle(title).setContentText(text).setStyle(Notification.BigTextStyle().bigText(text)).setAutoCancel(true)
            .setContentIntent(PendingIntent.getActivity(ctx, 6303, Intent(ctx, AutoPilotActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)).build()
        try { nm(ctx).notify(NID + 1, n) } catch (_: SecurityException) {} }
    @Suppress("DEPRECATION")
    fun notifyApprove(ctx: Context, item: PostItem) { channels(ctx)
        fun act(a: String, n: Int) = PendingIntent.getBroadcast(ctx, 6310 + n, Intent(ctx, PostActionReceiver::class.java).setAction("$a:${item.id}").putExtra("id", item.id).putExtra("platform", item.platforms.first()).putExtra("act", a),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val open = PendingIntent.getActivity(ctx, 6304, Intent(ctx, PostSchedulerActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val b = Notification.Builder(ctx, CH).setSmallIcon(R.drawable.ic_stat_jarvis).setContentTitle("👀 Auto-Pilot: pehle tu dekh le").setContentText("${item.title.take(60)} · ${PostTime.hm(item.at)} pe post hogi tere OK pe")
            .setContentIntent(open).setAutoCancel(true)
            .addAction(Notification.Action.Builder(null, "👍 Post karo", act("approve", 1)).build()).addAction(Notification.Action.Builder(null, "⏭️ Skip", act("skip", 2)).build())
        val bmp = try { BitmapFactory.decodeFile(item.thumb) } catch (_: Throwable) { null }
        if (bmp != null) b.setLargeIcon(bmp).setStyle(Notification.BigPictureStyle().bigPicture(bmp).setSummaryText(item.captionText.take(120)))
        else b.setStyle(Notification.BigTextStyle().bigText("${item.title}\n\n${item.captionText.take(300)}"))
        try { nm(ctx).notify(NID + 2, b.build()) } catch (_: SecurityException) {} }
}

class AutoPilotReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) { Prefs.init(c); AutoPilotService.start(c, false) }
}

/** Keeps the process alive (foreground, dataSync) for the download; the edit itself runs under EditExportService. */
class AutoPilotService : Service() {
    companion object {
        fun start(ctx: Context, manual: Boolean) {
            val i = Intent(ctx, AutoPilotService::class.java).putExtra("manual", manual)
            try { if (Build.VERSION.SDK_INT >= 26) ctx.startForegroundService(i) else ctx.startService(i) } catch (_: Throwable) { Thread { AutoPilot.runOnce(ctx.applicationContext, manual) }.start() }
        }
    }
    override fun onBind(intent: Intent?): IBinder? = null
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val n = AutoPilot.progress(this, "Shuru ho raha…")
        try { if (Build.VERSION.SDK_INT >= 29) startForeground(6301, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC) else startForeground(6301, n) } catch (_: Throwable) {}
        val manual = intent?.getBooleanExtra("manual", false) ?: false
        Thread { try { AutoPilot.runOnce(applicationContext, manual) } finally { try { stopForegroundCompat() } catch (_: Throwable) {}; stopSelf(startId) } }.start()
        return START_NOT_STICKY
    }
    @Suppress("DEPRECATION") private fun stopForegroundCompat() { if (Build.VERSION.SDK_INT >= 24) stopForeground(STOP_FOREGROUND_REMOVE) else stopForeground(true) }
    override fun onTimeout(startId: Int, fgsType: Int) { stopSelf() }
}

/** 🤖 Auto-Pilot status + settings: folder link, time, platforms, approve mode, queue/next run, per-day results. */
class AutoPilotActivity : Activity() {
    private lateinit var body: LinearLayout
    private var check = ""
    private val onBus: () -> Unit = { if (!isFinishing) render() }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState); Prefs.init(this)
        val (root, c, f) = UiKit.screen(this); setContentView(root); try { Perms.applyInsets(root) } catch (_: Throwable) {}
        body = c
        f.addView(UiKit.primary(this, "▶️ Abhi ek baar chalao (test)") { val cfg = AutoPilot.config(this); if (cfg.folderId.isBlank()) { check = AutoPilotErr.BAD_LINK; render() } else AutoPilotService.start(this, true) })
        render()
    }
    override fun onResume() { super.onResume(); HomeBus.on(onBus); render() }
    override fun onPause() { super.onPause(); HomeBus.off(onBus) }

    fun render() {
        val c = body; c.removeAllViews()
        val cfg = AutoPilot.config(this); val now = System.currentTimeMillis()
        c.addView(UiKit.appBar(this, "🤖 Friday Auto-Pilot", { finish() }))
        c.addView(UiKit.helper(this, "Drive folder do → roz ek video: download → Friday edit (cuts, captions, zoom) → title/caption/hashtags + thumbnail → Insta/YouTube pe post."))
        c.addView(UiKit.toggleRow(this, "🟢", "Auto-Pilot ON", if (cfg.enabled) "Roz ${cfg.timeLabel} pe post (tayyari ${cfg.leadMin} min pehle)" else "Band hai", cfg.enabled) { AutoPilot.save(this, cfg.copy(enabled = it)); render() })
        val link = UiKit.field(this, "Drive folder link (Anyone with the link)", cfg.url)
        c.addView(link)
        c.addView(UiKit.secondary(this, "🔗 Link save + folder check karo") {
            val u = link.text.toString().trim(); val id = DriveFolder.id(u)
            if (id == null) { check = "⚠️ " + AutoPilotErr.BAD_LINK; render(); return@secondary }
            AutoPilot.save(this, AutoPilot.config(this).copy(url = u, folderId = id)); check = "Folder dekh rahi hoon…"; render()
            Assistant.io.execute {
                val r = try { val files = AutoPilot.list(AutoPilot.config(this)); val v = files.filter { it.isVideo }
                    val nx = DriveFolder.pickNext(files, AutoPilot.done(this))
                    if (v.isEmpty()) "⚠️ " + AutoPilotErr.NO_VIDEOS else "✅ ${v.size} videos mili. Agli: ${nx?.name ?: "— saari ho chuki"}" } catch (e: Throwable) { "❌ " + AutoPilotErr.of(e) }
                runOnUiThread { check = r; render() }
            }
        }.apply { layoutParams = UiKit.lp(this@AutoPilotActivity, 8) })
        if (check.isNotBlank()) c.addView(UiKit.text(this, check, 14f, if (check.startsWith("✅")) UiKit.OK else UiKit.ACCENT, bold = true))
        c.addView(UiKit.valueRow(this, "⏰", "Roz post time", cfg.timeLabel, "Badlo") {
            TimePickerDialog(this, { _, h, m -> AutoPilot.save(this, AutoPilot.config(this).copy(minuteOfDay = h * 60 + m)); render() }, cfg.minuteOfDay / 60, cfg.minuteOfDay % 60, false).show() })
        c.addView(UiKit.chips(this, listOf("both" to "📸 + ▶️ Dono", PostPlatform.IG to "📸 Insta", PostPlatform.YT to "▶️ YouTube").map { (k, l) ->
            val on = if (k == "both") cfg.platforms.size == 2 else cfg.platforms == listOf(k)
            UiKit.chip(this, (if (on) "● " else "") + l, if (on) UiKit.ChipKind.WARN else UiKit.ChipKind.NORMAL).apply { isClickable = true; setOnClickListener { AutoPilot.save(this@AutoPilotActivity, AutoPilot.config(this@AutoPilotActivity).copy(platforms = PostPlatform.of(k))); render() } } }))
        c.addView(UiKit.toggleRow(this, "👀", "Pehle mujhe dikha", "ON: video + caption notification mein dikhegi, tere 👍 pe hi post. OFF: seedha post.", cfg.approve) { AutoPilot.save(this, AutoPilot.config(this).copy(approve = it)); render() })
        val tags = UiKit.field(this, "Tere hashtags (offline caption ke liye)", cfg.hashtags)
        tags.setOnFocusChangeListener { _, has -> if (!has) AutoPilot.save(this, AutoPilot.config(this).copy(hashtags = tags.text.toString())) }
        c.addView(tags)
        // status
        c.addView(UiKit.section(this, "Status"))
        if (AutoPilot.status.isNotBlank()) c.addView(UiKit.text(this, (if (AutoPilot.running) "⏳ " else "") + AutoPilot.status, 14f, UiKit.TEXT, bold = true))
        val nx = AutoPilot.nextAt(this)
        c.addView(UiKit.label(this, if (cfg.enabled && nx > now) "Agla run: ${PostTime.label(nx, now)} (post ${cfg.timeLabel})" else if (cfg.enabled) "Agla run: jald" else "Auto-Pilot band hai"))
        c.addView(UiKit.helper(this, "Post ho chuki / chhodi videos: ${AutoPilot.done(this).size}"))
        val q = PostScheduler.store(this).upcoming().filter { it.source == "autopilot" }
        if (q.isNotEmpty()) { c.addView(UiKit.label(this, "Queue")); q.forEach { c.addView(UiKit.text(this, "• ${PostTime.label(it.at, now)} — ${it.title.take(40)} · ${it.platforms.joinToString(" ") { p -> PostPlatform.emoji(p) + PostStatus.label(it.statusOf(p)) }}", 13f)) }
            c.addView(UiKit.ghost(this, "📤 Post queue kholo") { startActivity(Intent(this, PostSchedulerActivity::class.java)) }) }
        c.addView(UiKit.section(this, "Roz ka result"))
        val days = AutoPilot.days(this).reversed()
        if (days.isEmpty()) c.addView(UiKit.helper(this, "Abhi tak koi run nahi."))
        days.take(10).forEach { d -> c.addView(UiKit.text(this, "${d.day}  ${d.file.take(30)}\n   ${d.text.take(160)}", 13f, if (d.ok) UiKit.OK else UiKit.ACCENT).apply { setPadding(0, UiKit.dp(this@AutoPilotActivity, 4), 0, 0) }) }
        c.addView(UiKit.ghost(this, "🔁 Done-list reset (shuru se)") { AutoPilot.resetDone(this) })
        c.addView(UiKit.helper(this, "Sach: phone us time ON + net chalu chahiye. Badi video (500 MB+) mein download/edit time lagta hai, isliye tayyari post time se 1 ghanta pehle shuru hoti hai. Drive bahut downloads pe kabhi rok deta hai — tab agle din. Caption ke liye apni Gemini key (Settings) — nahi to offline caption."))
    }
}
