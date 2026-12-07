package com.nishant.jarvis

import android.Manifest
import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.CalendarContract
import android.provider.MediaStore
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.view.KeyEvent
import java.io.File
import java.io.FileOutputStream
import java.util.Locale
import java.util.TimeZone

/** v1.46 J2 — the Android side: alarms (briefing / cricket / wallpaper / sleep timer), speech from a receiver, camera-frame + photo vision, music, WhatsApp buffer, Drive, trip, translator. */
object J2Store {
    fun sp(ctx: Context) = ctx.getSharedPreferences("v146_j2", Context.MODE_PRIVATE)
}

// ===================================================================== alarms
object J2Alarm {
    const val A_BRIEF = "com.nishant.jarvis.J2_BRIEF"; const val A_CRIC = "com.nishant.jarvis.J2_CRICKET"; const val A_WALL = "com.nishant.jarvis.J2_WALL"
    const val A_SLEEP = "com.nishant.jarvis.J2_SLEEP"; const val A_TRIPWX = "com.nishant.jarvis.J2_TRIPWX"
    private fun code(a: String) = when (a) { A_BRIEF -> 8601; A_CRIC -> 8602; A_WALL -> 8603; A_SLEEP -> 8604; else -> 8605 }
    fun pi(ctx: Context, a: String): PendingIntent = PendingIntent.getBroadcast(ctx, code(a), Intent(ctx, V146J2Receiver::class.java).setAction(a), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    /** Recorded for tests (Robolectric has no real AlarmManager clock to inspect easily). */
    @Volatile var lastSet: Pair<String, Long>? = null
    fun at(ctx: Context, a: String, whenMs: Long, exact: Boolean = true) {
        lastSet = a to whenMs
        val am = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        try { if (exact && (Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms())) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, whenMs, pi(ctx, a)) else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, whenMs, pi(ctx, a)) }
        catch (_: Throwable) { try { am.set(AlarmManager.RTC_WAKEUP, whenMs, pi(ctx, a)) } catch (_: Throwable) {} }
    }
    fun cancel(ctx: Context, a: String) { try { (ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager).cancel(pi(ctx, a)) } catch (_: Throwable) {} }
    /** Boot / app update: re-arm what is on. */
    fun rearm(ctx: Context) {
        J2Briefing.arm(ctx); J2DailyWall.arm(ctx)
        if (J2Cricket.team(ctx) != null) at(ctx, A_CRIC, System.currentTimeMillis() + 60_000L, false)
        J2Store.sp(ctx).getLong("sleep_at", 0L).takeIf { it > System.currentTimeMillis() }?.let { at(ctx, A_SLEEP, it) }
    }
}

class V146J2Receiver : BroadcastReceiver() {
    override fun onReceive(ctx0: Context, i: Intent) {
        val ctx = ctx0.applicationContext ?: ctx0
        try { Prefs.init(ctx) } catch (_: Throwable) {}
        val pr = goAsync()
        Thread {
            try {
                when (i.action) {
                    J2Alarm.A_BRIEF -> J2Briefing.fire(ctx)
                    J2Alarm.A_CRIC -> J2Cricket.tick(ctx)
                    J2Alarm.A_WALL -> J2DailyWall.fire(ctx)
                    J2Alarm.A_SLEEP -> J2Music.sleepFire(ctx)
                    J2Alarm.A_TRIPWX -> J2TripTools.weatherFire(ctx)
                    Intent.ACTION_BOOT_COMPLETED, "android.intent.action.MY_PACKAGE_REPLACED" -> J2Alarm.rearm(ctx)
                }
            } catch (_: Throwable) {} finally { try { pr.finish() } catch (_: Throwable) {} }
        }.start()
    }
}

// ===================================================================== speaking from anywhere (receiver: JARVIS may not be running)
object J2Speak {
    @Volatile var sink: ((String) -> Unit)? = null      // tests
    private var tts: TextToSpeech? = null
    fun up(): Boolean = try { Assistant.app; true } catch (_: Throwable) { false }
    fun say(ctx: Context, text: String) {
        sink?.let { it(text); return }
        if (up()) { try { Handler(Looper.getMainLooper()).post { try { Assistant.say(text) } catch (_: Throwable) { own(ctx, text) } }; return } catch (_: Throwable) {} }
        own(ctx, text)
    }
    /** Own TextToSpeech (hi-IN reads Hinglish best), shut down after speaking. */
    fun own(ctx: Context, text: String) {
        Handler(Looper.getMainLooper()).post {
            try {
                var t: TextToSpeech? = null
                t = TextToSpeech(ctx.applicationContext) { st ->
                    val e = t ?: return@TextToSpeech
                    if (st != TextToSpeech.SUCCESS) { e.shutdown(); return@TextToSpeech }
                    try { e.language = Locale("hi", "IN") } catch (_: Throwable) {}
                    e.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                        override fun onStart(id: String?) {}
                        override fun onDone(id: String?) { Handler(Looper.getMainLooper()).post { try { e.shutdown() } catch (_: Throwable) {}; if (tts === e) tts = null } }
                        @Deprecated("") override fun onError(id: String?) { onDone(id) }
                    })
                    e.speak(text, TextToSpeech.QUEUE_FLUSH, null, "j2")
                }
                tts = t
            } catch (_: Throwable) {}
        }
    }
    fun notify(ctx: Context, ch: String, chName: String, id: Int, title: String, text: String, high: Boolean = false, tap: PendingIntent? = null) {
        try {
            val nm = ctx.getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(NotificationChannel(ch, chName, if (high) NotificationManager.IMPORTANCE_HIGH else NotificationManager.IMPORTANCE_DEFAULT))
            nm.notify(id, Notification.Builder(ctx, ch).setSmallIcon(R.drawable.ic_stat_jarvis).setContentTitle(title).setContentText(text.lineSequence().firstOrNull { it.isNotBlank() } ?: text)
                .setStyle(Notification.BigTextStyle().bigText(text)).setAutoCancel(true).setVisibility(Notification.VISIBILITY_PUBLIC)
                .setContentIntent(tap ?: PendingIntent.getActivity(ctx, id, Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_IMMUTABLE)).build())
        } catch (_: Throwable) {}
    }
}

// ===================================================================== morning briefing
object J2Briefing {
    /** Tests: fake network parts. */
    @Volatile var fakeNews: (() -> List<String>)? = null
    @Volatile var fakeWeather: (() -> String?)? = null
    fun time(ctx: Context): Pair<Int, Int>? { val v = J2Store.sp(ctx).getInt("brief_hm", -1); return if (v < 0) null else (v / 60) to (v % 60) }
    fun set(ctx: Context, h: Int, m: Int) { J2Store.sp(ctx).edit().putInt("brief_hm", h * 60 + m).apply(); arm(ctx) }
    fun off(ctx: Context) { J2Store.sp(ctx).edit().remove("brief_hm").apply(); J2Alarm.cancel(ctx, J2Alarm.A_BRIEF) }
    fun arm(ctx: Context) { val t = time(ctx) ?: return; J2Alarm.at(ctx, J2Alarm.A_BRIEF, J2Brief.nextAt(t.first, t.second, System.currentTimeMillis())) }

    fun weather(): String? {
        fakeWeather?.let { return it() }
        return try {
            val target = if (!Prefs.lastLat.isNaN()) Triple(Prefs.lastLat, Prefs.lastLon, Prefs.city.ifBlank { "aapke area" }) else Prefs.city.takeIf { it.isNotBlank() }?.let { Weather.geocode(it) }
            target?.let { Weather.speak(Weather.fetch(it.first, it.second, it.third)) }
        } catch (_: Throwable) { null }
    }
    fun news(): List<String> = fakeNews?.invoke() ?: try { News.headlines(null, try { Prefs.replyStyle == "hindi" } catch (_: Throwable) { false }, 3) } catch (_: Throwable) { emptyList() }
    fun reminders(ctx: Context, now: Long): List<Pair<Long, String>> = try { HfReminders.all(ctx).map { r -> (if (r.at < now && r.repeat != "none") HfReminders.next(r, now) else r.at) to r.text } } catch (_: Throwable) { emptyList() }
    /** Today's events, or null when calendar permission isn't there (the briefing says so instead of opening a screen from an alarm). */
    fun events(ctx: Context, now: Long, tz: TimeZone): List<J2Brief.Ev>? {
        if (ctx.checkSelfPermission(Manifest.permission.READ_CALENDAR) != PackageManager.PERMISSION_GRANTED) return null
        val out = ArrayList<J2Brief.Ev>()
        return try {
            val r = CalPlan.day(0, now, tz)
            ctx.contentResolver.query(Uri.withAppendedPath(CalendarContract.CONTENT_URI, CalPlan.instancesPath(r)), arrayOf(CalendarContract.Instances.TITLE, CalendarContract.Instances.BEGIN, CalendarContract.Instances.ALL_DAY), null, null, CalendarContract.Instances.BEGIN + " ASC")
                ?.use { c -> while (c.moveToNext()) out.add(J2Brief.Ev(c.getString(0) ?: "(bina naam)", c.getLong(1), c.getInt(2) == 1)) }
            out
        } catch (_: Throwable) { null }
    }
    fun build(ctx: Context, now: Long = System.currentTimeMillis()): J2Brief.Out {
        val tz = TimeZone.getDefault()
        val name = try { Prefs.userName } catch (_: Throwable) { "" }
        return J2Brief.compose(now, tz, name, weather(), news(), J2Brief.todayReminders(reminders(ctx, now), now, tz), events(ctx, now, tz))
    }
    /** Alarm: speak + notification, then tomorrow. */
    fun fire(ctx: Context) {
        val b = build(ctx)
        J2Speak.notify(ctx, "jarvis_brief", "Friday morning briefing", 8601, "☀️ Friday briefing", b.card)
        J2Speak.say(ctx, b.spoken)
        arm(ctx)
    }
}

// ===================================================================== cricket alerts
object J2Cricket {
    @Volatile var fetcher: ((String) -> CricketLive.Answer)? = null    // tests
    fun team(ctx: Context): String? = J2Store.sp(ctx).getString("cric_team", null)
    fun on(ctx: Context, team: String) { J2Store.sp(ctx).edit().putString("cric_team", team).remove("cric_snap").putInt("cric_miss", 0).apply(); J2Alarm.at(ctx, J2Alarm.A_CRIC, System.currentTimeMillis() + 5_000L, false) }
    fun off(ctx: Context) { J2Store.sp(ctx).edit().remove("cric_team").remove("cric_snap").apply(); J2Alarm.cancel(ctx, J2Alarm.A_CRIC) }
    /** One poll. Returns the alert lines it raised (tests). */
    fun tick(ctx: Context): List<String> {
        val team = team(ctx) ?: return emptyList()
        val sp = J2Store.sp(ctx)
        val ans = try { (fetcher ?: { q -> CricketLive.fetch(q, { u -> Net.get(u) }) })(team) } catch (_: Throwable) { null }
        val m = ans?.matches?.firstOrNull { (it.t1 + " " + it.t2 + " " + it.t1s + " " + it.t2s).lowercase(Locale.ROOT).contains(team.lowercase(Locale.ROOT).take(5)) || (team == "india" && Regex("\\bIND\\b").containsMatchIn(it.t1s + " " + it.t2s)) }
        if (m == null || m.preview) {
            val miss = sp.getInt("cric_miss", 0) + 1
            if (miss > 48) { off(ctx); J2Speak.notify(ctx, "jarvis_cricket", "Friday cricket alerts", 8602, "🏏 Score alert band", "${team.replaceFirstChar { it.uppercase() }} ka 8 ghante tak koi live match nahi mila, alert band kar diya."); return emptyList() }
            sp.edit().putInt("cric_miss", miss).apply(); J2Alarm.at(ctx, J2Alarm.A_CRIC, System.currentTimeMillis() + 10 * 60_000L, false); return emptyList()
        }
        val now = J2Score.snap(m)
        val ev = J2Score.diff(J2Score.Snap.dec(sp.getString("cric_snap", null)), now)
        sp.edit().putString("cric_snap", now.enc()).putInt("cric_miss", 0).apply()
        if (ev.isNotEmpty()) {
            val text = ev.joinToString("\n") { it.text } + "\n" + CricketLive.scoreLine(m)
            J2Speak.notify(ctx, "jarvis_cricket", "Friday cricket alerts", 8602, ev.last().text, text, high = true)
            J2Speak.say(ctx, ev.joinToString(". ") { it.text.replace(Regex("[🏏🏆!]"), "").trim() })
        }
        if (now.complete) off(ctx) else J2Alarm.at(ctx, J2Alarm.A_CRIC, System.currentTimeMillis() + (if (m.live) 3 else 8) * 60_000L, false)
        return ev.map { it.text }
    }
}

// ===================================================================== camera frame / photo → vision, OCR, translate, bill
object J2See {
    @Volatile var fakeImage: (() -> Pair<ByteArray, String>?)? = null
    @Volatile var fakeOcr: ((ByteArray) -> String?)? = null
    /** The picture to look at: the camera's last frame (camera screen open / just used) → the newest photo taken in the last 20 min → null. */
    fun image(ctx: Context): Pair<ByteArray, String>? {
        fakeImage?.let { return it() }
        try { CameraVision.freshJpeg()?.let { return it to "camera" } } catch (_: Throwable) {}
        return try { latestPhoto(ctx, 20 * 60_000L)?.let { it to "photo" } } catch (_: Throwable) { null }
    }
    fun latestPhoto(ctx: Context, maxAgeMs: Long): ByteArray? {
        val perm = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_IMAGES else Manifest.permission.READ_EXTERNAL_STORAGE
        if (ctx.checkSelfPermission(perm) != PackageManager.PERMISSION_GRANTED) return null
        val coll = MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        ctx.contentResolver.query(coll, arrayOf(MediaStore.MediaColumns._ID, MediaStore.MediaColumns.DATE_ADDED), null, null, MediaStore.MediaColumns.DATE_ADDED + " DESC")?.use { c ->
            if (!c.moveToFirst()) return null
            if (System.currentTimeMillis() - c.getLong(1) * 1000L > maxAgeMs) return null
            return jpegFrom(ctx, ContentUris.withAppendedId(coll, c.getLong(0)))
        }
        return null
    }
    fun jpegFrom(ctx: Context, uri: Uri, maxSide: Int = 1280): ByteArray? = try {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, o) }
        var s = 1; while (maxOf(o.outWidth, o.outHeight) / (s * 2) >= maxSide) s *= 2
        val b = ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = s }) }
        b?.let { PowerPack.jpeg(it, maxSide) }
    } catch (_: Throwable) { null }
    fun bitmap(jpg: ByteArray): Bitmap? = try { BitmapFactory.decodeByteArray(jpg, 0, jpg.size) } catch (_: Throwable) { null }
    fun ocr(jpg: ByteArray): String? { fakeOcr?.let { return it(jpg) }; val b = bitmap(jpg) ?: return null; return try { ScreenOcr.read(b) } catch (_: Throwable) { null } }
    private fun noImage(tool: String, what: String): HfResults.R = HandsFree.show(tool, "📷 Dekhne ke liye abhi koi photo nahi hai. Pehle bolo \"mere samne kya hai\" (camera khulega) ya $what ki photo kheencho, phir dobara bolo.",
        "Pehle camera se dekhne do: bolo mere samne kya hai, ya photo kheencho, phir dobara bolo.")

    /** "last photo mein kya hai / camera wali cheez ke baare mein batao" → router (any key) → offline labels + text. */
    fun look(ctx: Context, question: String): HfResults.R {
        val img = image(ctx) ?: return noImage("vision_ask", "us cheez")
        val q = question.ifBlank { "Is photo mein kya hai?" }
        try {
            val a = J2Vision.ask(ctx, q, img.first, "Tum Friday ho, ek Hinglish phone assistant. Photo dekh ke short, sahi Hinglish (Roman) mein 1-3 line jawab do. Andaza ho to bolo. Markdown mat use karo.", 500)
            return HandsFree.show("vision_ask", "📷 ${a.text}\n— ${a.by}", a.text, mapOf("text" to a.text, "title" to a.text.take(80)))
        } catch (_: Throwable) {}
        val b = bitmap(img.first)
        val labels = try { if (b != null) CameraVisionActivity.Offline.seen(b).labels.take(4).map { CameraLabels.hi(it.first) } else emptyList() } catch (_: Throwable) { emptyList() }
        val text = ocr(img.first).orEmpty().trim()
        if (labels.isEmpty() && text.isBlank()) return HandsFree.show("vision_ask", "📷 Bina AI key ke kuch pehchan nahi paya. AI Brain mein Gemini / Groq / OpenRouter key daalo to poora batata hoon.")
        val line = (if (labels.isNotEmpty()) "Shayad: " + labels.joinToString(", ") + ". " else "") + (if (text.isNotBlank()) "Likha hai: " + text.take(200) else "")
        return HandsFree.show("vision_ask", "📷 (offline) $line", line, mapOf("text" to (text.ifBlank { line })))
    }

    /** "ye text padh ke translate karo" → OCR → translate → speak. */
    fun ocrTranslate(ctx: Context, lang: String, heard: String): HfResults.R {
        val img = image(ctx) ?: return noImage("ocr_translate", "text")
        var text = ocr(img.first).orEmpty().trim()
        if (text.isBlank()) text = try { J2Vision.ask(ctx, "Is photo mein jo bhi likha hai, sirf wahi text likho, aur kuch nahi.", img.first, null, 700).text } catch (_: Throwable) { "" }
        if (text.isBlank()) return HandsFree.show("ocr_translate", "🔤 Photo mein padhne layak text nahi mila. Thoda paas se, seedha aur roshni mein photo lo.")
        val l = lang.ifBlank { Regex("(?i)\\b(english|angrezi|hindi|tamil|telugu|marathi|bengali|bangla|gujarati|punjabi|kannada|malayalam|urdu|spanish|french|german|japanese|chinese|korean|arabic|russian|nepali)\\b").find(heard)?.value ?: "Hindi" }
        val r = HandsFree.native(ctx, "translate", mapOf("text" to text.take(1500), "lang" to l), heard)
        return if (r.text.startsWith("🌐 Translate ke liye AI")) HandsFree.show("ocr_translate", "🔤 Padh liya:\n${text.take(600)}\n\n" + r.text, "Text padh liya, par translate ke liye AI key chahiye.", mapOf("text" to text))
        else HandsFree.show("ocr_translate", "🔤 Likha tha:\n${text.take(400)}\n\n" + r.text, r.data["text"] ?: SpeakShort.of(r.text), r.data + mapOf("source" to text.take(400)))
    }

    /** "bill ka total batao" → OCR → [J2Bill] → (AI if OCR found no total). */
    fun bill(ctx: Context): HfResults.R {
        val img = image(ctx) ?: return noImage("bill_total", "bill")
        val text = ocr(img.first).orEmpty()
        J2Bill.total(text)?.let { t -> return HandsFree.show("bill_total", "🧾 Bill ka total: ${t.rs()}" + (if (t.label.isNotBlank()) " (${t.label})" else ""), "Bill ka total ${t.rs().replace("₹", "")} rupaye hai.", mapOf("text" to t.rs(), "title" to t.rs(), "amount" to t.amount.toString())) }
        try {
            val a = J2Vision.ask(ctx, "Ye ek bill/receipt hai. Iska final payable GRAND TOTAL kitna hai? Sirf number likho, jaise 1245.50", img.first, null, 60)
            val n = Regex("(\\d{1,3}(?:,\\d{2,3})+(?:\\.\\d{1,2})?|\\d+(?:\\.\\d{1,2})?)").find(a.text)?.value?.replace(",", "")?.toDoubleOrNull()
            if (n != null) { val t = J2Bill.Total(n, ""); return HandsFree.show("bill_total", "🧾 Bill ka total: ${t.rs()} (${a.by} se padha)", "Bill ka total ${t.rs().replace("₹", "")} rupaye hai.", mapOf("text" to t.rs(), "amount" to n.toString())) }
        } catch (_: Throwable) {}
        return HandsFree.show("bill_total", if (text.isBlank()) "🧾 Bill pe text nahi padh paaya. Seedha, poora bill frame mein, roshni mein photo lo." else "🧾 Bill padh liya par 'Total' wali line nahi mili. Neeche ka hissa (Grand Total) saaf dikhe aisi photo lo.")
    }
}

// ===================================================================== music
object J2Music {
    @Volatile var runner: ((Context, MusicCmd.Cmd) -> Unit)? = null    // tests
    private fun run(ctx: Context, c: MusicCmd.Cmd) { runner?.let { it(ctx, c); return }; Handler(Looper.getMainLooper()).post { try { MusicHooks.run(ctx, c) } catch (_: Throwable) {} } }
    fun play(ctx: Context, a: Map<String, String>, heard: String): HfResults.R {
        val raw = a["query"].orEmpty()
        val mood = a["mood"].orEmpty().ifBlank { J2Mood.mood("$raw $heard").orEmpty() }
        val q0 = raw.ifBlank { a["_phrase"].orEmpty() }.replace(Regex("\\b(?:koi|ek|gaana|gaane|gana|gane|song|songs|music|bajao|baja do|chalao|chala do|sunao|play|karo|kar do|lagao|wala|wali|wale|do|de)\\b"), " ").replace(Regex("\\s+"), " ").trim()
        val q = J2Mood.build(q0.ifBlank { if (mood.isBlank() && a["artist"].isNullOrBlank()) heard else "" }, mood, a["artist"])
            ?: return HandsFree.show("music_play", "🎵 Kaunsa gaana? Bolo: \"arijit ke gaane bajao\" ya \"gym wale gaane\".")
        run(ctx, MusicCmd.Cmd.Play(q.query, q.label, q.collection))
        return HandsFree.show("music_play", "🎵 ${q.label.replaceFirstChar { it.uppercase() }} — Friday Music mein chala raha hoon" + (if (mood.isNotBlank()) " (${J2Mood.MOODS[mood]?.first})" else ""), "${q.label} chala raha hoon.", mapOf("title" to q.label, "query" to q.query))
    }
    fun control(ctx: Context, action: String, heard: String): HfResults.R {
        val act = action.ifBlank { val t = HfText.norm(heard); when { Regex("\\b(?:agla|agle|next)\\b").containsMatchIn(t) -> "next"; Regex("\\b(?:pichla|previous|pehle wala)\\b").containsMatchIn(t) -> "previous"
            Regex("\\b(?:band|stop|bandh)\\b").containsMatchIn(t) -> "stop"; Regex("\\b(?:chalu|resume|fir se|phir se|play)\\b").containsMatchIn(t) -> "play"; else -> "pause" } }
        val (cmd, line) = when (act) { "next" -> MusicCmd.Cmd.Next to "⏭️ Agla gaana"; "previous" -> MusicCmd.Cmd.Prev to "⏮️ Pichla gaana"; "stop" -> MusicCmd.Cmd.Stop to "⏹️ Music band"
            "play", "resume" -> MusicCmd.Cmd.Resume to "▶️ Music chalu"; else -> MusicCmd.Cmd.Pause to "⏸️ Music ruka" }
        run(ctx, cmd)
        return HandsFree.show("music_control", line, line.drop(2).trim() + ".")
    }
    fun sleep(ctx: Context, minutes: Int): HfResults.R {
        if (minutes <= 0) { J2Store.sp(ctx).edit().remove("sleep_at").apply(); J2Alarm.cancel(ctx, J2Alarm.A_SLEEP); return HandsFree.show("music_sleep_timer", "😴 Sleep timer hata diya.", "Sleep timer hata diya.") }
        val at = System.currentTimeMillis() + minutes * 60_000L
        J2Store.sp(ctx).edit().putLong("sleep_at", at).apply(); J2Alarm.at(ctx, J2Alarm.A_SLEEP, at)
        return HandsFree.show("music_sleep_timer", "😴 Sleep timer: $minutes min baad gaana band (Friday Music + baaki apps ka bhi).", "Theek hai, $minutes minute baad gaana band kar dunga.", mapOf("minutes" to minutes.toString()))
    }
    /** Timer fired: stop JARVIS Music + take audio focus so Spotify / YT Music / others pause too. */
    fun sleepFire(ctx: Context) {
        J2Store.sp(ctx).edit().remove("sleep_at").apply()
        run(ctx, MusicCmd.Cmd.Stop)
        try {
            val am = ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
            val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN).setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build()).build()
            am.requestAudioFocus(req)
            Handler(Looper.getMainLooper()).postDelayed({ try { am.abandonAudioFocusRequest(req) } catch (_: Throwable) {} }, 1500)
        } catch (_: Throwable) {}
        J2Speak.notify(ctx, "jarvis_hf", "Friday answers", 8604, "😴 Sleep timer", "Gaana band kar diya. Good night!")
    }
}

/** Headset button → JARVIS listens (hook in MusicNotify's MediaSession callback, see PATCHES.md). Long-press or double-press = listen; single press = play/pause as before. */
object V146J2Headset {
    private val main = Handler(Looper.getMainLooper())
    private var pendingSingle: Runnable? = null
    private var longFired = false
    @Volatile var listen: ((Context) -> Unit)? = null    // tests
    @Volatile var toggle: (() -> Unit)? = null
    fun on(ctx: Context): Boolean = J2Store.sp(ctx).getBoolean("headset_wake", true)
    fun set(ctx: Context, v: Boolean) = J2Store.sp(ctx).edit().putBoolean("headset_wake", v).apply()
    private fun wake(ctx: Context) { (listen ?: { c -> try { BottomFace.show(c, true) } catch (_: Throwable) {} })(ctx) }
    private fun tog() { (toggle ?: { try { MusicPlayer.toggle() } catch (_: Throwable) {} })() }
    /** true = handled (the session must not run its default). */
    fun onButton(ctx: Context, i: Intent): Boolean {
        if (!on(ctx)) return false
        val e: KeyEvent = (if (Build.VERSION.SDK_INT >= 33) i.getParcelableExtra(Intent.EXTRA_KEY_EVENT, KeyEvent::class.java) else @Suppress("DEPRECATION") i.getParcelableExtra(Intent.EXTRA_KEY_EVENT)) ?: return false
        return onKey(ctx, e.keyCode, e.action, e.repeatCount, e.isLongPress)
    }
    fun onKey(ctx: Context, code: Int, action: Int, repeat: Int, isLong: Boolean): Boolean {
        if (code != KeyEvent.KEYCODE_HEADSETHOOK && code != KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE) return false
        if (action == KeyEvent.ACTION_DOWN) {
            if ((isLong || repeat > 0) && !longFired) { longFired = true; pendingSingle?.let { main.removeCallbacks(it) }; pendingSingle = null; wake(ctx) }
            return true
        }
        if (action == KeyEvent.ACTION_UP) {
            if (longFired) { longFired = false; return true }
            val p = pendingSingle
            if (p != null) { main.removeCallbacks(p); pendingSingle = null; tog(); return true }   // v2.1: double press = music play/pause
            val r = Runnable { pendingSingle = null; wake(ctx) }; pendingSingle = r; main.postDelayed(r, 380); return true   // v2.1: single press = ISHA (earbud button)
        }
        return true
    }
}

// ===================================================================== WhatsApp read-out
object V146J2Wa {
    val ring = J2Wa.Ring(40)
    private val PKGS = setOf("com.whatsapp", "com.whatsapp.w4b")
    /** Hook from JarvisNotifListener.onNotificationPosted (PATCHES.md). */
    fun onPosted(pkg: String, title: String, text: String, time: Long) {
        if (pkg !in PKGS || text.isBlank() || Regex("(?i)^\\d+ (?:new )?messages?( from \\d+ chats)?$|checking for new messages|backup").containsMatchIn(text)) return
        val (s, g) = J2Wa.split(title); ring.add(J2Wa.Msg(s, text.trim(), time, g))
    }
    fun all(): List<J2Wa.Msg> {
        val fromListener = try { JarvisNotifListener.recent().filter { it.pkg in PKGS && it.title.isNotBlank() && it.text.isNotBlank() }.map { n -> J2Wa.split(n.title).let { (s, g) -> J2Wa.Msg(s, n.text, n.time, g) } } } catch (_: Throwable) { emptyList() }
        val r = J2Wa.Ring(60); (ring.all() + fromListener).sortedBy { it.time }.forEach { r.add(it) }; return r.all()
    }
    fun read(ctx: Context, sender: String?): HfResults.R {
        val on = try { JarvisNotifListener.enabled(ctx) } catch (_: Throwable) { true }
        if (!on && ring.all().isEmpty()) return HandsFree.show("whatsapp_read", "💬 WhatsApp messages padhne ke liye Notification access chahiye: Connect apps → WhatsApp → \"Notification access\".", "Pehle notification access do, Connect apps mein.")
        val (card, spoken) = J2Wa.format(all(), sender?.takeIf { it.isNotBlank() }, System.currentTimeMillis())
        return HandsFree.show("whatsapp_read", card, spoken, mapOf("text" to card))
    }
}

// ===================================================================== Drive: save the last result (chain step)
object J2Drive {
    fun lastContent(): Pair<String, String>? {
        val r = HfResults.all().lastOrNull { it.tool !in setOf("policy", "chain", "drive_save_result", "last_result") } ?: return null
        val txt = HandsFree.shareable(r).trim(); if (txt.isBlank()) return null
        return r.tool to txt
    }
    fun save(ctx: Context, name0: String): HfResults.R {
        val (tool, txt) = lastContent() ?: return HandsFree.show("drive_save_result", "☁️ Save karne ko abhi koi jawab nahi hai. Pehle kuch banwao (summary, plan, notes), phir bolo \"drive pe save karo\".")
        val stamp = java.text.SimpleDateFormat("yyyy-MM-dd_HHmm", Locale.US).format(java.util.Date())
        val name = "JARVIS_" + (name0.ifBlank { tool }).replace(Regex("[^A-Za-z0-9_\\-]+"), "_").take(30) + "_" + stamp + ".txt"
        val f = File(Creations.dir(ctx), name); f.writeText(txt)
        val folder = try { ConnectStore.folder(ctx) } catch (_: Throwable) { null }
        if (folder != null) {
            val r = try { ConnectHub.copyInto(ctx, Uri.fromFile(f), "text/plain", Uri.parse(folder.uri)) } catch (_: Throwable) { null }
            if (r != null) return HandsFree.show("drive_save_result", "☁️ \"$r\" ${folder.label} folder mein save ho gaya.", "Drive folder mein save kar diya.", mapOf("file" to r, "text" to txt))
        }
        val i = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_STREAM, ShareProvider.uri(f)).putExtra(Intent.EXTRA_TEXT, txt).putExtra(Intent.EXTRA_SUBJECT, name)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK).setPackage("com.google.android.apps.docs")
        val ok = try { ctx.startActivity(i); true } catch (_: Throwable) { false }
        return HandsFree.show("drive_save_result", if (ok) "☁️ Drive ka \"Save\" khul gaya — folder chuno aur Save dabao. (Connect apps → Drive folder link karoge to agli baar seedha save hoga.)" else "☁️ Phone mein Google Drive app nahi mila. File Friday mein save hai: $name",
            if (ok) "Drive khul gaya, Save dabao." else "Drive app nahi mila.", mapOf("file" to name, "text" to txt))
    }
}

// ===================================================================== trip: day-wise reminders, travel-day weather, PDF
object J2TripTools {
    fun latest(ctx: Context): TripResult? = try { TripStore.list(ctx).maxByOrNull { it.created } } catch (_: Throwable) { null }
    fun days(t: TripResult, now: Long = System.currentTimeMillis()): List<J2Trip.Day> = J2Trip.split(t.itinerary, t.days.map { d -> d.title + (if (d.stopName.isNotBlank()) " (raat ${d.stopName})" else "") }, t.startDate, now, TimeZone.getDefault())
    fun reminders(ctx: Context): HfResults.R {
        val t = latest(ctx) ?: return HandsFree.show("trip_reminders", "🧳 Koi saved trip nahi mili. Pehle bolo: \"goa ka 3 din ka trip plan karo\".")
        val now = System.currentTimeMillis()
        val ds = days(t, now).filter { it.at > now }
        if (ds.isEmpty()) return HandsFree.show("trip_reminders", "🧳 ${t.to.name} trip ki dates nikal chuki hain — naya plan banao.")
        val have = HfReminders.all(ctx).map { it.at to it.text }.toSet()     // asking twice must not double them (and never deletes his other reminders)
        ds.forEach { d -> val txt = "🧳 ${t.to.name} din ${d.n}: ${d.text}"; if ((d.at to txt) !in have) HfReminders.add(ctx, d.at, txt, "none") }
        J2Store.sp(ctx).edit().putString("trip_wx", "${t.to.at.lat},${t.to.at.lon},${t.to.name}").putLong("trip_wx_at", ds.first().at - 60 * 60_000L).apply()
        J2Alarm.at(ctx, J2Alarm.A_TRIPWX, ds.first().at - 60 * 60_000L)
        return HandsFree.show("trip_reminders", "🧳 ${t.to.name}: ${ds.size} reminder lag gaye (har din subah 7 baje us din ka plan) + safar ke din subah 6 baje ${t.to.name} ka mausam.\n" + ds.joinToString("\n") { "• Din ${it.n} — ${J2Brief.clock(it.at, TimeZone.getDefault())}, ${java.text.SimpleDateFormat("d MMM", Locale.US).format(java.util.Date(it.at))}: ${it.text.take(70)}" },
            "${t.to.name} trip ke ${ds.size} din ke reminder laga diye, aur safar wale din subah mausam bataunga.")
    }
    fun weatherFire(ctx: Context) {
        val p = J2Store.sp(ctx).getString("trip_wx", null)?.split(",") ?: return
        val line = try { Weather.speak(Weather.fetch(p[0].toDouble(), p[1].toDouble(), p.drop(2).joinToString(","))) } catch (_: Throwable) { null } ?: return
        J2Speak.notify(ctx, "jarvis_brief", "Friday morning briefing", 8605, "🧳 Aaj safar hai — ${p.drop(2).joinToString(",")}", line)
        J2Speak.say(ctx, "Boss, aaj safar ka din hai. $line")
        J2Store.sp(ctx).edit().remove("trip_wx").apply()
    }
    /** The PDF's content: (line, style 0 body / 1 heading / 2 title). */
    fun lines(t: TripResult): List<Pair<String, Int>> {
        val l = ArrayList<Pair<String, Int>>()
        l.add("Friday Trip — ${t.from.name} → ${t.to.name}" to 2)
        l.add("${t.req.mode?.label ?: ""} · ${t.days.size} din · shuru ${t.startDate.ifBlank { "—" }} · kharcha ≈ ${TripMoney.rs(t.cost.total)}".trim(' ', '·') to 0)
        l.add("" to 0); l.add("Din-wise plan" to 1)
        days(t).forEach { d -> l.add("Din ${d.n} (${java.text.SimpleDateFormat("EEE d MMM", Locale.US).format(java.util.Date(d.at))}): ${d.text}" to 0) }
        if (t.tips.isNotEmpty()) { l.add("" to 0); l.add("Tips" to 1); t.tips.take(8).forEach { l.add("• $it" to 0) } }
        if (t.packing.isNotEmpty()) { l.add("" to 0); l.add("Packing" to 1); l.add(t.packing.take(20).joinToString(", ") to 0) }
        if (t.warnings.isNotEmpty()) { l.add("" to 0); l.add("Dhyan rakho" to 1); t.warnings.take(5).forEach { l.add("• $it" to 0) } }
        l.add("" to 0); l.add("Map: ${t.mapsUrl()}" to 0)
        return l
    }
    /** android.graphics.pdf.PdfDocument (A4, his fonts incl. ₹/Devanagari) → Creations dir; the pure [J2Pdf] writer if PdfDocument isn't available. */
    fun pdf(ctx: Context, t: TripResult): File {
        val f = File(Creations.dir(ctx), "JARVIS_trip_${t.to.name.replace(Regex("[^A-Za-z0-9]+"), "_").take(20)}.pdf")
        val content = lines(t)
        try {
            val doc = PdfDocument(); val W = 595; val H = 842; val M = 40
            val paints = mapOf(2 to Paint().apply { textSize = 20f; isFakeBoldText = true; color = Color.rgb(10, 60, 120); isAntiAlias = true },
                1 to Paint().apply { textSize = 14f; isFakeBoldText = true; color = Color.rgb(20, 20, 20); isAntiAlias = true },
                0 to Paint().apply { textSize = 11f; color = Color.rgb(40, 40, 40); isAntiAlias = true })
            var pageNo = 1; var page = doc.startPage(PdfDocument.PageInfo.Builder(W, H, pageNo).create()); var c = page.canvas; var y = M + 10f
            for ((text, st) in content) {
                val p = paints[st]!!; var cur = ""
                fun put(s: String) { if (y > H - M) { doc.finishPage(page); pageNo++; page = doc.startPage(PdfDocument.PageInfo.Builder(W, H, pageNo).create()); c = page.canvas; y = M + 10f }; c.drawText(s, M.toFloat(), y, p); y += p.textSize + (if (st == 2) 10f else 4f) }
                for (w in text.split(" ")) { val tr = if (cur.isEmpty()) w else "$cur $w"; if (p.measureText(tr) > W - 2 * M && cur.isNotEmpty()) { put(cur); cur = w } else cur = tr }
                put(cur)
            }
            doc.finishPage(page)
            FileOutputStream(f).use { doc.writeTo(it) }; doc.close()
            if (f.length() < 100) throw IllegalStateException("empty")
        } catch (_: Throwable) { f.writeBytes(J2Pdf.write(content)) }
        return f
    }
    fun sharePdf(ctx: Context): HfResults.R {
        val t = latest(ctx) ?: return HandsFree.show("trip_pdf", "🧳 Koi saved trip nahi mili. Pehle trip plan karwao.")
        val f = try { pdf(ctx, t) } catch (e: Throwable) { return HandsFree.show("trip_pdf", "🧳 PDF nahi bani: ${e.message?.take(60)}") }
        val i = Intent.createChooser(Intent(Intent.ACTION_SEND).setType("application/pdf").putExtra(Intent.EXTRA_STREAM, ShareProvider.uri(f)).putExtra(Intent.EXTRA_SUBJECT, f.nameWithoutExtension)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), "Trip PDF bhejo").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try { ctx.startActivity(i) } catch (_: Throwable) {}
        return HandsFree.show("trip_pdf", "📄 ${t.to.name} trip ki PDF ban gayi (${f.length() / 1024} KB) — share khol diya, app chuno.", "Trip ki PDF ban gayi, share khol diya.", mapOf("file" to f.name))
    }
}

// ===================================================================== daily wallpaper + from a photo
object J2DailyWall {
    fun get(ctx: Context): J2Wall.Daily? { val sp = J2Store.sp(ctx); val c = sp.getString("wall_cat", null) ?: return null; val hm = sp.getInt("wall_hm", 8 * 60); return J2Wall.Daily(true, c, hm / 60, hm % 60) }
    fun set(ctx: Context, d: J2Wall.Daily) {
        if (!d.on) { J2Store.sp(ctx).edit().remove("wall_cat").apply(); J2Alarm.cancel(ctx, J2Alarm.A_WALL); return }
        J2Store.sp(ctx).edit().putString("wall_cat", d.category).putInt("wall_hm", d.h * 60 + d.m).apply(); arm(ctx)
    }
    fun arm(ctx: Context) { val d = get(ctx) ?: return; J2Alarm.at(ctx, J2Alarm.A_WALL, J2Brief.nextAt(d.h, d.m, System.currentTimeMillis()), exact = false) }
    fun fire(ctx: Context) {
        val d = get(ctx) ?: return
        val r = try { ReadyApply.applyNow(ctx, d.category, null) } catch (e: Throwable) { Triple(false, "Wallpaper nahi badla: ${e.message?.take(40)}", null) }
        if (!r.first) J2Speak.notify(ctx, "jarvis_hf", "Friday answers", 8603, "🖼️ Roz ka wallpaper", r.second)
        arm(ctx)
    }
    /** Latest gallery photo → wallpaper (voice). The Share route is V146J2WallShareActivity. */
    fun fromLatestPhoto(ctx: Context): HfResults.R {
        val perm = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_IMAGES else Manifest.permission.READ_EXTERNAL_STORAGE
        if (ctx.checkSelfPermission(perm) != PackageManager.PERMISSION_GRANTED) return HandsFree.show("wallpaper_photo", "🖼️ Photo padhne ki permission nahi hai. Gallery mein photo kholo → Share → JARVIS \"Wallpaper banao\" chuno.")
        val jpg = try { J2See.latestPhoto(ctx, Long.MAX_VALUE) } catch (_: Throwable) { null } ?: return HandsFree.show("wallpaper_photo", "🖼️ Gallery mein koi photo nahi mili.")
        val f = File(ctx.cacheDir, "j2_wall_in.jpg"); f.writeBytes(jpg)
        val r = WallApply.apply(ctx, f, WallTarget.BOTH, "photo", "photo")
        return HandsFree.show("wallpaper_photo", "🖼️ " + r.second, if (r.first) "Teri last photo wallpaper bana di." else r.second)
    }
}

// ===================================================================== live 2-way translator
object V146J2Translator {
    @Volatile var state = J2Trans.State()
    @Volatile private var prevMode: String? = null
    @Volatile var translateFn: ((Context, String, String) -> String?)? = null     // tests
    @Volatile var detectFn: ((String) -> String?)? = null
    @Volatile var sayFn: ((String) -> Unit)? = null
    private fun say(t: String) { (sayFn ?: { s -> try { Assistant.say(s) } catch (_: Throwable) {} })(t) }

    fun start(ctx: Context, code: String): HfResults.R {
        val l = Langs.byCode(code) ?: Langs.byCode("en")!!
        state = J2Trans.State(true, "hi", l.code)
        try { if (prevMode == null) prevMode = LangRuntime.mode; LangRuntime.lastAuto = l.code; LangRuntime.mode = Langs.AUTO } catch (_: Throwable) {}   // mic listens for both; voice by script
        return HandsFree.show("translator_mode", "🗣️ ${l.name} translator ON\n• Tum Hindi/Hinglish bolo → main ${l.name} mein bolunga\n• Saamne wala ${l.name} bole → main Hindi mein bolunga\n• Band: \"translator band\"",
            "${l.name} translator chalu. Aap Hindi mein bolo, main ${l.name} mein bolunga. Band karne ke liye bolo translator band.")
    }
    fun stop(ctx: Context): HfResults.R {
        val was = state; state = J2Trans.State()
        try { prevMode?.let { LangRuntime.mode = it }; prevMode = null } catch (_: Throwable) {}
        return HandsFree.show("translator_mode", "🗣️ Translator band" + (if (was.on) " (${J2Trans.name(was.other)})" else "") + ".", "Translator band.")
    }
    fun detect(text: String): String? {
        detectFn?.let { return it(text) }
        val g = try { LangDetect.detect(text) } catch (_: Throwable) { null }
        if (g != null && g.sure) return g.code
        return try { LangRuntime.mlKit(text, 900) } catch (_: Throwable) { null } ?: g?.code
    }
    fun translate(ctx: Context, text: String, to: String): String? {
        translateFn?.let { return it(ctx, text, to) }
        val lang = J2Trans.name(to)
        val sys = "You are a live interpreter. Translate the user's words into $lang (native script). Reply with ONLY the translation, natural spoken style, no notes."
        return try { if (Prefs.apiKey.isNotBlank()) Gemini.chat(text, sys, emptyList(), false, BrainEngine.meter).text.trim() else null } catch (_: Throwable) { null }
            ?: HandsFree.freeChat(ctx, sys, text)?.first?.trim()
    }
    /** Hook at the top of Assistant.handleText (PATCHES.md): start/stop phrases, and every utterance while ON. true = handled. */
    fun intercept(ctx: Context, text: String): Boolean {
        if (!state.on) { val c = J2Trans.start(text) ?: return false; start(ctx, c); return true }
        if (J2Trans.stop(text) || Regex("(?i)^\\s*(?:jarvis\\s+)?(?:translator|translation)\\s*(?:band|off|stop)").containsMatchIn(text)) { stop(ctx); return true }
        val s = state
        val turn = J2Trans.turn(s, detect(text))
        Thread {
            val out = translate(ctx, text, turn.to)
            if (out.isNullOrBlank()) say("Translate ke liye AI key chahiye (Gemini ya Groq). Translator band karne ke liye bolo translator band.")
            else { try { Assistant.addLog("Friday", "🗣️ ${J2Trans.name(turn.from)} → ${J2Trans.name(turn.to)}: $out") } catch (_: Throwable) {}; say(out) }
        }.apply { isDaemon = true }.start()
        return true
    }
}
