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
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** v1.46 FRIDAY + browser/PDF/links — the Android side of the V146F tools (blocking; called on the hands-free thread). */
object V146FAndroid {
    const val CH = "friday_v146"
    const val ACT_POST = "com.nishant.jarvis.V146F_POST"
    const val ACT_PRICE = "com.nishant.jarvis.V146F_PRICE"
    const val UA = "Mozilla/5.0 (Linux; Android 14; SM-M065F) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/129.0 Mobile Safari/537.36"

    /** Tests swap these (no network / no Android media in unit tests). */
    @Volatile var fetch: (String) -> String = { u -> http(u) }
    @Volatile var videosOverride: ((Context, Pair<Long, Long>) -> List<V146FMedia.Vid>)? = null
    @Volatile var now: () -> Long = { System.currentTimeMillis() }

    private fun show(tool: String, text: String, spoken: String = SpeakShort.of(text), data: Map<String, String> = emptyMap()) = HandsFree.show(tool, text, spoken, data)
    private fun ui(r: () -> Unit) { try { Assistant.post(r) } catch (_: Throwable) { r() } }

    fun http(u: String): String {
        val c = URL(u).openConnection() as HttpURLConnection
        try {
            c.connectTimeout = 15_000; c.readTimeout = 20_000; c.instanceFollowRedirects = true
            c.setRequestProperty("User-Agent", UA); c.setRequestProperty("Accept-Language", "en-IN,en;q=0.9,hi;q=0.8")
            if (u.contains("api.croma.com")) { c.setRequestProperty("Origin", "https://www.croma.com"); c.setRequestProperty("Referer", "https://www.croma.com/") }
            val code = c.responseCode
            if (code !in 200..299) throw NetError(code, "")
            return c.inputStream.bufferedReader().use { it.readText() }
        } finally { c.disconnect() }
    }

    // ================================================================== notifications
    private fun nm(ctx: Context) = ctx.getSystemService(NotificationManager::class.java)
    private fun channel(ctx: Context) { try { nm(ctx).createNotificationChannel(NotificationChannel(CH, "Karen / shopping alerts", NotificationManager.IMPORTANCE_HIGH)) } catch (_: Throwable) {} }
    fun notify(ctx: Context, id: Int, title: String, text: String, tap: PendingIntent?, actions: List<Pair<String, PendingIntent>> = emptyList()): Notification {
        channel(ctx)
        val b = Notification.Builder(ctx, CH).setSmallIcon(R.drawable.ic_stat_jarvis).setContentTitle(title).setContentText(text)
            .setStyle(Notification.BigTextStyle().bigText(text)).setAutoCancel(true).setVisibility(Notification.VISIBILITY_PUBLIC)
        tap?.let { b.setContentIntent(it) }
        actions.take(3).forEach { (l, p) -> b.addAction(Notification.Action.Builder(null, l, p).build()) }
        val n = b.build()
        try { nm(ctx).notify(id, n) } catch (_: Throwable) {}
        return n
    }
    fun viewVideo(ctx: Context, uri: String, req: Int): PendingIntent {
        val u = if (uri.startsWith("content:") || uri.startsWith("file:")) Uri.parse(uri) else PowerPack.fileUri(File(uri))
        val i = Intent(Intent.ACTION_VIEW).setDataAndType(u, "video/*").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        return PendingIntent.getActivity(ctx, req, i, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }
    fun openUrl(ctx: Context, url: String, req: Int): PendingIntent = PendingIntent.getActivity(ctx, req, Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    // ================================================================== gallery
    private fun canReadVideos(ctx: Context): Boolean = if (Build.VERSION.SDK_INT >= 33) ctx.checkSelfPermission(Manifest.permission.READ_MEDIA_VIDEO) == PackageManager.PERMISSION_GRANTED
        else ctx.checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED

    fun videosIn(ctx: Context, range: Pair<Long, Long>): List<V146FMedia.Vid> {
        videosOverride?.let { return it(ctx, range) }
        val out = ArrayList<V146FMedia.Vid>()
        val proj = arrayOf(MediaStore.Video.Media._ID, MediaStore.Video.Media.DISPLAY_NAME, MediaStore.Video.Media.DATE_TAKEN, MediaStore.Video.Media.DATE_ADDED, MediaStore.Video.Media.DURATION)
        val sel = "${MediaStore.Video.Media.DATE_ADDED} >= ?"
        try {
            ctx.contentResolver.query(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, proj, sel, arrayOf(((range.first - 86_400_000L) / 1000).toString()), "${MediaStore.Video.Media.DATE_ADDED} DESC")?.use { c ->
                while (c.moveToNext() && out.size < 200) {
                    val id = c.getLong(0); val taken = c.getLong(2).takeIf { it > 0 } ?: (c.getLong(3) * 1000)
                    out.add(V146FMedia.Vid(id, ContentUris.withAppendedId(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, id).toString(), c.getString(1) ?: "video", taken, c.getLong(4)))
                }
            }
        } catch (_: Throwable) {}
        return out
    }
    /** Newest video of the last [days] days (Creator Reel source). */
    fun newestVideo(ctx: Context, days: Int = 3): V146FMedia.Vid? { val n = now(); return videosIn(ctx, (n - days * 86_400_000L) to (n + 60_000L)).filter { it.durMs >= 3_000 }.maxByOrNull { it.takenMs } }

    // ================================================================== FRIDAY: today's videos → reel (headless, Edit Anything engine + its foreground service)
    fun todayReel(ctx: Context, a: Map<String, String>, heard: String): HfResults.R {
        val app = ctx.applicationContext
        if (videosOverride == null && !canReadVideos(app)) return show("friday_today_reel", "🎬 Gallery ki videos padhne ki permission nahi hai. Self-check → Permissions mein \"Photos & videos\" allow karo, phir dobara bolo.", "Pehle gallery ki permission do, phir dobara bolo.")
        if (MultiFlow.busy()) return show("friday_today_reel", "🎬 Ek reel pehle se ban rahi hai — notification mein progress dekho. Ban jaaye phir naya bolo.", "Ek reel pehle se ban rahi hai, thoda ruko.")
        val words = (a["day"].orEmpty() + " " + heard)
        val range = V146FMedia.dayRange(words, now())
        val max = a["count"]?.toIntOrNull()?.coerceIn(2, MultiEdit.MAX_CLIPS) ?: MultiEdit.MAX_CLIPS
        val vids = V146FMedia.pick(videosIn(app, range), range, max)
        val dayWord = if (V146FMedia.isYesterday(words)) "kal" else "aaj"
        if (vids.isEmpty()) return show("friday_today_reel", "🎬 Gallery mein $dayWord ki koi video nahi mili (1.5 sec se 10 min wali). Pehle kuch clips record karo ya bolo \"edit anything kholo\".", "$dayWord ki koi video nahi mili gallery mein.")
        MultiStore.init(app); MultiStore.ensureLoaded()
        MultiStore.clips = vids.mapIndexed { i, v -> (try { MultiAnalyzer.probe(app, Uri.parse(v.uri), i) } catch (_: Throwable) { null }) ?: MClip(i, v.uri, v.name, v.durMs) }
        MultiStore.ref = null; MultiStore.rejected.clear(); MultiStore.order = emptyList()
        val bigRam = try { android.app.ActivityManager.MemoryInfo().also { app.getSystemService(android.app.ActivityManager::class.java).getMemoryInfo(it) }.totalMem > 5_500L * 1024 * 1024 } catch (_: Throwable) { false }
        MultiStore.params = MultiStore.params.copy(type = MType.REEL, hd = bigRam)             // 1080x1920 when the phone has the RAM, else 720x1280 (never 480p)
        MultiJob.analyses.clear(); MultiJob.edl = null
        try { MultiStore.save() } catch (_: Throwable) {}
        ui {
            MultiFlow.render(app) { ok, msg ->
                val out = MultiStore.lastOut
                if (ok && out != null) {
                    notify(app, 46101, "🎬 Karen: $dayWord ki reel ready", "${vids.size} clips se reel bani. Tap karo — video khulegi.", viewVideo(app, out, 46101))
                    show("friday_today_reel", "✅ Reel ready: ${MultiStore.lastSummary.ifBlank { "${vids.size} clips" }}\nNotification tap = video. Post karni ho to bolo \"ye reel shaam 6 baje instagram pe post karo\".", "Boss, $dayWord ki reel ban gayi. Notification pe tap karke dekho.", mapOf("video" to out))
                } else {
                    notify(app, 46101, "🎬 Karen: reel nahi ban payi", msg.take(140), null)
                    show("friday_today_reel", "❌ Reel nahi ban payi: ${msg.take(120)}", "Reel nahi ban payi, notification dekho.")
                }
            }
        }
        return show("friday_today_reel", "🎬 ${V146FMedia.spokenCount(vids.size, words)} se reel bana rahi hoon (best scenes + music + captions). Progress notification mein; ban jaaye to notification aayega — tap = video. Phone use karte raho.",
            "Theek hai, ${vids.size} videos se reel bana rahi hoon. Ban jaaye to notification aayega.")
    }

    // ================================================================== FRIDAY: Creator Reel / Cartoon Short by voice (headless EditRunner + its export service)
    fun creatorReel(ctx: Context, a: Map<String, String>, heard: String): HfResults.R {
        val app = ctx.applicationContext
        val cartoon = a["style"] == "cartoon" || Regex("\\b(?:cartoon|faceless)\\b").containsMatchIn(V146FText.norm(heard))
        val name = if (cartoon) CartoonShort.NAME else CreatorReel.NAME
        val topic = a["topic"].orEmpty().ifBlank { V146FText.topic(heard) }
        if (EditRunner.busy) return show("friday_creator_reel", "🎬 Ek edit pehle se chal raha hai — wo khatam ho phir bolo.", "Ek edit pehle se chal raha hai.")
        // v1.62: "is video ko cartoon mein badlo" → his last edited video in Edit Studio, "🎨 Cartoon mein badlo" pressed for him (copy; original stays)
        if (cartoon && a["from"] == "last_edit") {
            val last = try { HomeNav.lastVideo(app) } catch (_: Throwable) { null }
            if (last != null) {
                Assistant.main.post { try { HomeNav.openVideo(app, last.first, last.second, last.third, "cartoon") } catch (_: Throwable) {} }
                return show("friday_creator_reel", "🎨 Tumhari last edited video Edit Studio mein khol ke \"Cartoon mein badlo\" chala rahi hoon. Nayi cartoon copy banegi, original same rahega.",
                    "Last video ko cartoon mein badal rahi hoon. Original same rahega.")
            }
        }
        // v1.62: "faceless channel ke liye video banao" with no topic → ask the topic by voice, the spoken answer makes the video
        if (cartoon && a["from"] == "faceless" && topic.isBlank()) {
            Assistant.main.post { try { Assistant.ask("Kis topic pe faceless video banaun? Jaise 5 free coding apps.") { ans ->
                HandsFree.run(app, HfTools.byId("friday_creator_reel") ?: return@ask, mapOf("style" to "cartoon", "topic" to ans.trim()), "${ans.trim()} pe faceless video bana") } } catch (_: Throwable) {} }
            return show("friday_creator_reel", "🎬 Faceless video: kis topic pe banaun? Bolo, jaise \"5 free coding apps\".", "Kis topic pe faceless video banaun?")
        }
        // v1.59: "X topic pe faceless video bana" → a NEW video from the topic, through this same Cartoon Short editor
        if (cartoon && FacelessPlan.isTopicVideo(heard, topic)) return facelessFromTopic(app, topic)
        if (videosOverride == null && !canReadVideos(app)) return show("friday_creator_reel", "🎬 Gallery ki permission chahiye (Self-check → Permissions → Photos & videos).", "Pehle gallery ki permission do.")
        val v = newestVideo(app) ?: if (cartoon && topic.isNotBlank()) return facelessFromTopic(app, topic) else return show("friday_creator_reel", "🎬 $name tumhari recording se banta hai, aur pichhle 3 din ki koi video gallery mein nahi mili. Pehle topic \"${topic.ifBlank { "apna topic" }}\" pe 30-60 sec bol ke record karo, phir dobara bolo.",
            "$name ke liye pehle apni video record karo, phir dobara bolo.")
        val src = File(File(app.filesDir, "autoedit").apply { mkdirs() }, "v146_src.mp4")
        try { app.contentResolver.openInputStream(Uri.parse(v.uri))?.use { i -> src.outputStream().use { o -> i.copyTo(o) } } ?: throw IllegalStateException("video khuli nahi") }
        catch (e: Throwable) { return show("friday_creator_reel", "❌ Video copy nahi ho payi: ${e.message?.take(60)}", "Video khul nahi payi.") }
        runEdit(app, src, cartoon, topic)
        return show("friday_creator_reel", "🎬 $name bana rahi hoon tumhari latest video \"${v.name.take(30)}\" se" + (if (topic.isNotBlank() && !cartoon) ", hook: \"$topic\"" else if (topic.isNotBlank()) ", topic: \"$topic\"" else "") +
            ". Background mein chalega (progress notification mein), ban jaaye to notification aayega.\nSach: $name tumhari recording ko edit karta hai. Bina recording, sirf topic se: bolo \"<topic> pe faceless video bana\".",
            "$name bana rahi hoon tumhari latest video se. Ban jaaye to notification aayega.")
    }

    /** The headless Creator Reel / Cartoon Short edit + its notification (shared by "meri video" and v1.59 topic videos). */
    fun runEdit(app: Context, src: File, cartoon: Boolean, topic: String, myClips: List<String> = emptyList()) {
        val name = if (cartoon) CartoonShort.NAME else CreatorReel.NAME
        val base = try { AutoEditActivity.defaultPro() } catch (_: Throwable) { ProOptions() }
        val pro = (if (cartoon) CartoonShort.options(base) else CreatorReel.options(base)).let { if (!cartoon && topic.isNotBlank()) it.copy(hookText = topic.take(40)) else it }
            .let { if (myClips.isNotEmpty()) it.copy(myClips = myClips) else it }   // v1.59 stock clips for a topic video
        val job = AutoEditJob(src.absolutePath, pro = pro)
        val prev = EditRunner.onFinished
        EditRunner.onFinished = { j, err ->
            EditRunner.onFinished = prev
            val out = j?.output
            if (j != null && out != null) {
                notify(app, 46102, "🎬 Karen: $name ready", (if (topic.isNotBlank()) "Topic: $topic · " else "") + "Tap karo — video khulegi.", viewVideo(app, out, 46102))
                show("friday_creator_reel", "✅ $name ready${if (topic.isNotBlank()) " (hook: $topic)" else ""}. ${j.summary}\nNotification tap = video.", "Boss, $name ban gaya. Notification pe tap karke dekho.", mapOf("video" to out))
            } else {
                notify(app, 46102, "🎬 Karen: $name nahi bana", (err ?: "edit ruk gaya").take(140), null)
                show("friday_creator_reel", "❌ $name nahi bana: ${err ?: "edit ruk gaya"}", "$name nahi ban paya.")
            }
        }
        ui { val started = EditRunner.start(app, job, analyze = true); if (!started) EditRunner.onFinished = prev }
    }

    /** v1.59 topic → faceless video: research → script → voice → clips → the same Cartoon Short edit (runEdit). */
    private fun facelessFromTopic(app: Context, topic: String): HfResults.R {
        val steps = mapOf("research" to "topic padh rahi hoon", "script" to "script likh rahi hoon", "voice" to "awaaz bana rahi hoon", "clips" to "stock clips dhoondh rahi hoon", "source" to "video jod rahi hoon")
        FacelessVideo.start(app, topic,
            status = { s -> notify(app, 46103, "🎬 Karen: faceless video — ${steps[s] ?: s}", "Topic: $topic", null) },
            edit = { src, clips, title -> notify(app, 46103, "🎬 Karen: faceless video — edit ho rahi hai", "\"$title\" · captions + clips + music", null); runEdit(app, src, true, topic, clips) },
            fail = { why -> notify(app, 46103, "🎬 Karen: faceless video nahi bani", why, null); show("friday_creator_reel", "❌ Faceless video nahi bani: $why", "Faceless video nahi ban payi.") })
        return show("friday_creator_reel", "🎬 \"$topic\" pe faceless video bana rahi hoon: research → script → awaaz → stock clips → captions + music (Cartoon Short). 2-4 min, notification mein progress; ban jaaye to tap = video.",
            "Theek hai, $topic pe faceless video bana rahi hoon. Ban jaaye to notification aayega.")
    }

    // ================================================================== FRIDAY: post scheduler (queue + spoken reminder + pre-filled share notification)
    private fun pickPostVideo(ctx: Context, heard: String): Pair<File, String>? {
        val n = now()
        PostScheduler.recentEdit(ctx, n)?.let { return PostScheduler.importFile(ctx, it) to "Karen ki aakhri edit" }
        try { MultiStore.init(ctx); MultiStore.ensureLoaded() } catch (_: Throwable) {}
        val lo = MultiStore.lastOut
        if (lo != null && n - MultiStore.lastOutAt < 24 * 3_600_000L) try { return PostScheduler.importMedia(ctx, Uri.parse(lo), "mp4") to "Karen ki aakhri reel" } catch (_: Throwable) {}
        if (Regex("\\b(?:gallery|last video|latest video|aakhri video|nayi video)\\b").containsMatchIn(V146FText.norm(heard))) newestVideo(ctx, 7)?.let { v ->
            try { return PostScheduler.importMedia(ctx, Uri.parse(v.uri), "mp4") to "gallery ki latest video" } catch (_: Throwable) {} }
        return null
    }
    fun postSchedule(ctx: Context, a: Map<String, String>, heard: String): HfResults.R {
        val app = ctx.applicationContext; val n = now()
        val whenText = a["when"].orEmpty().ifBlank { heard }
        val platforms = PostPlatform.of(a["platform"].orEmpty().ifBlank { ToolRouter.platformOf(HomeText.norm(heard)) })
        val nowWord = AutopilotVoice.isNow(V146FText.norm(whenText))   // v1.60: "ye reel abhi insta pe post kar"
        val at = if (nowWord) n + 45_000L else PostTime.parse(whenText, n)
        val vid = pickPostVideo(app, heard)
        if (at == null || at < n + 30_000L || vid == null) {           // same as v1.45: the screen fills in what it can
            ui { try { ToolExec.run(app, ToolRouter.Call("post_schedule", a, "v1.46", heard)) } catch (_: Throwable) {} }
            return HfResults.R("post_schedule", if (vid == null) "📤 Koi taaza Karen video nahi mili — screen pe video chuno." else "📤 Time samajh nahi aaya — screen pe chuno.")
        }
        val (file, label) = vid
        val meta = try { PostAi.meta(file.name, a["caption"].orEmpty(), AutoPilot.config(app).hashtags, platforms) } catch (_: Throwable) { null }
        val caption = a["caption"].orEmpty().ifBlank { meta?.captionFull.orEmpty() }
        val where = platforms.joinToString(" + ") { PostPlatform.label(it) }
        // v1.60 Autopilot: connected accounts post through the official API — then the ONE confirm shows title + time + platforms
        val base = PostItem(PostScheduler.newId(), file.absolutePath, meta?.title ?: "Karen reel", caption, "", platforms, at, emptyMap(), "voice", "", n, label,
            description = meta?.description.orEmpty(), hashtags = meta?.hashtags ?: emptyList())
        val pl = SocialPost.plan(app, base, n)
        if (pl.routes.values.any { it == AutopilotRoute.API }) {
            ui {
                val go = { item: PostItem ->
                    val q = PostScheduler.add(app, item)
                    val how = q.platforms.joinToString("; ") { p -> if (pl.routes[p] == AutopilotRoute.API) (if (p == PostPlatform.YT) (if (pl.ytPublishAt != null) "YouTube: abhi upload, time pe YouTube khud publish karega" else "YouTube: abhi upload + public") else "Insta: time pe khud post") else "${PostPlatform.label(p)}: time pe 1 tap" }
                    show("post_schedule", "📅 Autopilot: $label → $where, ${PostTime.label(at, n)}.\nTitle: ${q.title}\n$how", "Ho gaya Boss, ${if (nowWord) "abhi" else PostTime.spoken(at, n)} post ho jayegi.")
                }
                if (!pl.needsConfirm) go(base.copy(confirmed = true))
                else RiskAsk.ask(AutopilotRoute.confirmLine(base, n).replace("“", "\"").replace("”", "\"").replace(" · ", ", ") + ". Public post hogi.", RiskPolicy.Act.POST_QUEUE,
                    { go(base.copy(confirmed = true)) }, { show("post_schedule", "Theek hai, post nahi kiya.") })
            }
            return HfResults.R("post_schedule", "📅 autopilot")
        }
        ui {
            // v1.53: queueing is AUTO in "Kam" (nothing goes public without his own tap at post time); Normal/Har baar ask like before
            val queueIt: () -> Unit = {
                val item = PostScheduler.add(app, base)
                armPostReminder(app, item.id, at)
                show("post_schedule", "📤 Queue ho gaya: $label → $where, ${PostTime.label(at, n)}.\nTitle: ${item.title}\nTime pe main bolunga + notification mein Share (video + caption bhara hua) aayega.\n${V146FPost.TAP_RULE}",
                    "Ho gaya Boss, ${PostTime.spoken(at, n)} yaad dila dunga aur share ready rakhunga. Upload ke liye tumhara ek tap lagega.")
            }
            if (!RiskPolicy.shouldAsk(RiskPolicy.Act.POST_QUEUE, true)) queueIt()
            else RiskAsk.ask("$label ko ${PostTime.spoken(at, n)} $where pe post ke liye queue karun?", RiskPolicy.Act.POST_QUEUE, queueIt, { show("post_schedule", "Theek hai, queue nahi kiya.") })
        }
        return HfResults.R("post_schedule", "📤 queue")
    }
    private fun postPi(ctx: Context, id: String) = PendingIntent.getBroadcast(ctx, 46200 + (id.hashCode() and 0xfff), Intent(ctx, V146FReceiver::class.java).setAction(ACT_POST).putExtra("id", id),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    fun armPostReminder(ctx: Context, id: String, at: Long) {
        val am = ctx.getSystemService(AlarmManager::class.java)
        try { if (Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms()) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, postPi(ctx, id)) else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, postPi(ctx, id)) } catch (_: Throwable) {}
    }
    /** At post time: spoken reminder + a notification whose buttons open Instagram / YouTube with the video + caption already filled in. */
    fun firePostReminder(ctx: Context, id: String): Notification? {
        val item = PostScheduler.store(ctx).get(id) ?: return null
        val open = item.platforms.filter { item.statusOf(it) != PostStatus.POSTED && item.statusOf(it) != PostStatus.CANCELLED }
        if (open.isEmpty()) return null
        PostScheduler.copyCaption(ctx, item.captionText)
        val acts = open.mapIndexedNotNull { k, p -> PostScheduler.shareIntent(ctx, item, p)?.let { "${PostPlatform.emoji(p)} ${if (p == PostPlatform.IG) "Instagram" else "YouTube"} pe share" to PendingIntent.getActivity(ctx, 46300 + k + (id.hashCode() and 0xff) * 4, it, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT) } }
        val chooser = Intent.createChooser(Intent(Intent.ACTION_SEND).setType("video/mp4").putExtra(Intent.EXTRA_STREAM, PowerPack.fileUri(File(item.video))).putExtra(Intent.EXTRA_TEXT, item.captionText).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), "Post karo").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val tap = PendingIntent.getActivity(ctx, 46299, chooser, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val n = notify(ctx, 46400 + (id.hashCode() and 0xff), "📤 ${V146FPost.hourWord(item.at)} wali post ka time", "${item.title.ifBlank { item.videoName }}\nShare dabao → app mein Post. Caption clipboard pe hai.\n${V146FPost.TAP_RULE}", tap, acts)
        try { Assistant.say(V146FPost.spoken(item.at, open)) } catch (_: Throwable) {}
        return n
    }

    // ================================================================== FRIDAY: comment reply (pure text, spoken + copied)
    fun commentReply(ctx: Context, a: Map<String, String>, heard: String): HfResults.R {
        val c = a["comment"].orEmpty().ifBlank { Regex("[\"“](.+?)[\"”]").find(heard)?.groupValues?.get(1) ?: V146FText.commentOf(heard) }
        val ai = try { HandsFree.freeChat(ctx, V146FComment.aiSystem(), c)?.first?.let { V146FComment.parseAi(it) } } catch (_: Throwable) { null }
        val replies = ai?.takeIf { it.size >= 2 } ?: V146FComment.offline(c)
        HandsFree.copy(ctx, replies.first())
        return show("comment_reply", "💬 \"${c.take(80)}\" ke reply:\n" + replies.mapIndexed { i, r -> "${i + 1}. $r" }.joinToString("\n") + "\n(Pehla clipboard pe copy hai — comment mein paste karo)",
            "Pehla reply copy kar diya: ${replies.first()}", mapOf("text" to replies.first(), "title" to replies.first()))
    }

    // ================================================================== FRIDAY: content plan → reminders
    fun planReminders(ctx: Context, a: Map<String, String>, heard: String): HfResults.R {
        val topic = a["topic"].orEmpty().ifBlank { V146FText.topic(heard.replace(Regex("(?i)\\b(?:content|calendar|plan|posting|hafte|week|ka|reminders?|yaad|dila|dilana|daal|daalo|dena|set|lagao|roz|har din)\\b"), " ")) }
        val (h, m) = V146FPlan.hour(a["time"].orEmpty().ifBlank { heard })
        val days = a["days"]?.toIntOrNull() ?: 7
        val plan = V146FPlan.week(topic, now(), h, m, days)
        plan.forEach { HfReminders.add(ctx, it.at, it.idea, "none") }
        return show("friday_plan_reminders", "📅 ${plan.size} din ka posting plan reminders mein:\n" + plan.joinToString("\n") { "• ${PostTime.label(it.at, now())} — ${it.idea.removePrefix("📅 Post: ")}" } + "\nHatane ho to: \"saare reminder hatao\".",
            "${plan.size} din ke posting reminders laga diye, roz ${if (m == 0) "${(h % 12).let { if (it == 0) 12 else it }} baje" else "$h:$m"}.")
    }

    // ================================================================== Browser: compare + price watch
    fun fetchOffers(q: String, sites: List<String>): Pair<Map<String, List<V146FShop.Offer>>, List<String>> {
        val pool = Executors.newFixedThreadPool(3)
        try {
            val fut = sites.associateWith { s -> pool.submit<List<V146FShop.Offer>> { V146FShop.parse(s, fetch(V146FShop.searchUrl(s, q))) } }
            val got = LinkedHashMap<String, List<V146FShop.Offer>>(); val failed = ArrayList<String>()
            for ((s, f) in fut) { val l = try { f.get(25, TimeUnit.SECONDS) } catch (_: Throwable) { emptyList() }; if (l.isEmpty()) failed.add(s); got[s] = l }
            return got to failed
        } finally { pool.shutdownNow() }
    }
    private fun lastQuery(): String = HfResults.all().reversed().firstNotNullOfOrNull { r -> r.data["query"]?.takeIf { it.isNotBlank() } } ?: ""
    fun compare(ctx: Context, a: Map<String, String>, heard: String): HfResults.R {
        val q = a["query"].orEmpty().ifBlank { V146FText.product(heard) }.ifBlank { lastQuery() }
        if (q.isBlank()) return show("shop_compare", "🛒 Kya compare karun? Bolo jaise \"redmi note 13 ka price sab site pe compare karo\".", "Kaunsa product compare karun?")
        val sites = a["sites"]?.split(',', ' ')?.map { it.trim().lowercase() }?.filter { it in V146FShop.SITES }?.takeIf { it.size >= 2 }
            ?: V146FText.sitesIn(heard).takeIf { it.size >= 2 } ?: V146FShop.defaultSites(q)
        val (got, failed) = fetchOffers(q, sites)
        val best = V146FShop.compare(q, got)
        val (text, spoken) = V146FShop.report(q, best, failed)
        val d = HashMap<String, String>(); d["query"] = q
        best.firstOrNull()?.let { d["title"] = it.title; d["price"] = it.price.toString(); d["url"] = it.url.ifBlank { V146FShop.pageUrl(it.site, q) } }
        best.forEachIndexed { i, o -> d["items.$i.title"] = o.title; d["items.$i.price"] = o.price.toString(); d["items.$i.site"] = o.site }
        return show("shop_compare", text, spoken, d)
    }

    private fun sp(ctx: Context) = ctx.getSharedPreferences("v146f", Context.MODE_PRIVATE)
    fun watches(ctx: Context) = V146FWatch.fromJson(sp(ctx).getString("watches", "[]"))
    fun saveWatches(ctx: Context, l: List<V146FWatch.Watch>) { sp(ctx).edit().putString("watches", V146FWatch.toJson(l)).apply(); if (l.isEmpty()) disarmPrice(ctx) }
    private fun pricePi(ctx: Context) = PendingIntent.getBroadcast(ctx, 46500, Intent(ctx, V146FReceiver::class.java).setAction(ACT_PRICE), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    fun armPrice(ctx: Context) { try { ctx.getSystemService(AlarmManager::class.java).setInexactRepeating(AlarmManager.RTC_WAKEUP, now() + V146FWatch.EVERY_MS, V146FWatch.EVERY_MS, pricePi(ctx)) } catch (_: Throwable) {} }
    fun disarmPrice(ctx: Context) { try { ctx.getSystemService(AlarmManager::class.java).cancel(pricePi(ctx)) } catch (_: Throwable) {} }

    fun watchAdd(ctx: Context, a: Map<String, String>, heard: String): HfResults.R {
        val target = a["target"]?.filter { it.isDigit() }?.toIntOrNull() ?: V146FText.price(heard)
            ?: return show("price_watch", "📉 Kitne rupaye se kam ho to bataun? Bolo jaise \"redmi note 13 ka price 15000 se kam ho to batana\".", "Kitne rupaye ka target rakhun?")
        val q = a["query"].orEmpty().ifBlank { V146FText.product(heard) }.ifBlank { lastQuery() }
        if (q.isBlank()) return show("price_watch", "📉 Kaunsa product? Pehle \"<product> ka price compare karo\" bolo, phir \"is phone ka price $target se kam ho to batana\".", "Kaunsa product watch karun?")
        val sites = V146FText.sitesIn(heard).ifEmpty { V146FShop.defaultSites(q) }
        val l = watches(ctx).filter { it.query != q }
        if (l.size >= V146FWatch.MAX_WATCHES) return show("price_watch", "📉 ${V146FWatch.MAX_WATCHES} watch pehle se lage hain — ek hatao (\"price watch hatao <naam>\").", "Pehle ek price watch hatao.")
        val w = V146FWatch.Watch("w" + now().toString(36), q, sites, target, now())
        saveWatches(ctx, l + w); armPrice(ctx)
        val (got, _) = fetchOffers(q, sites)
        val (out, w2) = V146FWatch.decide(w, V146FShop.compare(q, got), now())
        saveWatches(ctx, watches(ctx).map { if (it.id == w.id) w2 else it })
        val nowLine = when (out) { is V146FWatch.Outcome.Hit -> "Abhi hi ${V146FShop.LABEL[out.offer.site]} pe ${V146FShop.rs(out.offer.price)} hai — target se neeche! ✅"
            is V146FWatch.Outcome.Above -> out.best?.let { "Abhi sabse sasta ${V146FShop.LABEL[it.site]} pe ${V146FShop.rs(it.price)}." } ?: "Abhi kisi site se price nahi mila — har 3 ghante try karunga."
            else -> "" }
        return show("price_watch", "📉 Price watch laga: \"$q\" ${sites.joinToString { V146FShop.LABEL[it] ?: it }} pe, target ${V146FShop.rs(target)}. Har ~3 ghante check karunga (30 din tak), neeche aaya to notification + awaaz.\n$nowLine",
            "Theek hai, $q ${target} se kam hote hi bataunga. $nowLine", mapOf("query" to q))
    }
    fun watchList(ctx: Context): HfResults.R = show("price_watch_list", V146FWatch.list(watches(ctx)))
    fun watchStop(ctx: Context, a: Map<String, String>, heard: String): HfResults.R {
        val l = watches(ctx); if (l.isEmpty()) return show("price_watch_stop", "📉 Koi price watch laga hi nahi hai.")
        val t = V146FText.norm(a["which"].orEmpty().ifBlank { heard })
        val gone = if (Regex("\\b(?:saare|sare|sab|all)\\b").containsMatchIn(t)) l else l.filter { w -> w.query.split(' ').any { it.length > 2 && t.contains(it) } }.ifEmpty { listOf(l.maxBy { it.created }) }
        saveWatches(ctx, l - gone.toSet())
        return show("price_watch_stop", "🗑️ Price watch hata diya: " + gone.joinToString { "\"${it.query}\"" })
    }
    /** The periodic check (receiver thread). Returns the notifications it posted (tests read them). */
    fun checkWatches(ctx: Context): List<String> {
        val posted = ArrayList<String>(); val n = now()
        val l = watches(ctx).map { w ->
            val (got, _) = fetchOffers(w.query, w.sites)
            val (out, w2) = V146FWatch.decide(w, V146FShop.compare(w.query, got), n)
            when (out) {
                is V146FWatch.Outcome.Hit -> { val t = V146FWatch.hitText(w, out.offer); posted.add(t)
                    notify(ctx, 46600 + (w.id.hashCode() and 0xff), "📉 Price gira: ${w.query.take(30)}", t, openUrl(ctx, out.offer.url.ifBlank { V146FShop.pageUrl(out.offer.site, w.query) }, 46600 + (w.id.hashCode() and 0xff)))
                    try { Assistant.say(V146FWatch.hitSpoken(w, out.offer)) } catch (_: Throwable) {}
                    w2 }
                V146FWatch.Outcome.Expired -> null
                else -> w2
            }
        }.filterNotNull()
        saveWatches(ctx, l)
        return posted
    }

    // ================================================================== PDF se baat (headless)
    data class Pdf(val file: File?, val uri: Uri?, val name: String, val modified: Long)
    @Volatile var pdfOverride: ((Context) -> Pdf?)? = null
    fun latestPdf(ctx: Context): Pdf? {
        pdfOverride?.let { return it(ctx) }
        val canAll = Build.VERSION.SDK_INT < 30 || try { Environment.isExternalStorageManager() } catch (_: Throwable) { false }
        if (canAll) try {
            val dl = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
            dl.walkTopDown().maxDepth(3).filter { it.isFile && it.name.endsWith(".pdf", true) }.maxByOrNull { it.lastModified() }?.let { return Pdf(it, null, it.name, it.lastModified()) }
        } catch (_: Throwable) {}
        try {
            val base = if (Build.VERSION.SDK_INT >= 29) MediaStore.Downloads.EXTERNAL_CONTENT_URI else MediaStore.Files.getContentUri("external")
            ctx.contentResolver.query(base, arrayOf(MediaStore.MediaColumns._ID, MediaStore.MediaColumns.DISPLAY_NAME, MediaStore.MediaColumns.DATE_MODIFIED),
                "${MediaStore.MediaColumns.MIME_TYPE} = ?", arrayOf("application/pdf"), "${MediaStore.MediaColumns.DATE_MODIFIED} DESC")?.use { c ->
                if (c.moveToFirst()) return Pdf(null, ContentUris.withAppendedId(base, c.getLong(0)), c.getString(1) ?: "document.pdf", c.getLong(2) * 1000)
            }
        } catch (_: Throwable) {}
        return null
    }
    /** The newest Downloads PDF as a DocChat document (imported once, reused while unchanged); else the last DocChat document. */
    fun pdfDoc(ctx: Context): Pair<DocMeta?, String> {
        val p = latestPdf(ctx)
        if (p != null) {
            val src = p.file?.absolutePath ?: p.uri.toString()
            DocStore.list(ctx).firstOrNull { it.source == src && it.created >= p.modified }?.let { return it to "Downloads ki \"${p.name}\"" }
            return try { (if (p.file != null) DocImport.importFile(ctx, p.file, p.name, "pdf", src) {} else DocImport.import(ctx, p.uri!!, "application/pdf") {}) to "Downloads ki \"${p.name}\"" }
            catch (e: Throwable) { null to "\"${p.name}\" nahi padh paya: ${e.message?.take(80)}" }
        }
        val last = DocStore.last(ctx).takeIf { it.isNotBlank() }?.let { DocStore.meta(ctx, it) }
        return last to (if (last != null) "PDF se baat wali aakhri file \"${last.title}\"" else "Downloads mein PDF nahi dikhi. Power tools → \"All files access\" do, ya PDF ko Karen pe Share karo.")
    }
    fun pdfAsk(ctx: Context, a: Map<String, String>, heard: String): HfResults.R {
        val (m, label) = pdfDoc(ctx)
        if (m == null) return show("pdf_ask", "📄 $label", label)
        val chunks = DocStore.chunks(ctx, m.id); val bm = Bm25(chunks)
        val q = a["question"].orEmpty().ifBlank { heard.replace(Regex("(?i)^.*?\\bpdf\\b\\s*(?:se|mein|me|ko)?\\s*(?:poocho|pucho|puchho|batao|bata)?\\s*"), "").trim() }.ifBlank { "Is document ka short summary do" }
        val ans = when {
            Prefs.apiKey.isNotBlank() -> DocEngine.answer(m, chunks, bm, DocStore.vecs(ctx, m.id), q, true).text
            else -> { val hits = DocSearch.search(q, bm, null, null, 6)
                (if (hits.isNotEmpty()) HandsFree.freeChat(ctx, DocAnswer.system(m.title, m.pages), DocAnswer.user(q, DocSearch.expand(hits, chunks)))?.first else null)
                    ?: DocAnswer.offline(q, hits, "AI key nahi, offline search") }
        }
        DocStore.setLast(ctx, m.id)
        return show("pdf_ask", "📄 $label (${m.pages} pages)\n❓ $q\n\n$ans", SpeakShort.of(ans), mapOf("text" to ans, "title" to m.title))
    }

    // ================================================================== flashcards + voice quiz
    @Volatile var lastCards: List<V146FCards.Card> = emptyList()
    @Volatile var quiz: V146FCards.Quiz? = null
    fun cards(ctx: Context, n: Int): Pair<List<V146FCards.Card>, String> {
        val (m, label) = pdfDoc(ctx)
        if (m == null) return emptyList<V146FCards.Card>() to label
        val text = DocStore.chunks(ctx, m.id).joinToString(" ") { it.text }
        val ai = try { if (text.length > 200) HandsFree.freeChat(ctx, V146FCards.aiPrompt(n), text.take(12_000))?.first?.let { V146FCards.parseAi(it) } else null } catch (_: Throwable) { null }
        val cs = (ai?.takeIf { it.size >= minOf(3, n) } ?: V146FCards.flashcards(text, n)).take(n)
        return cs to (label + if (ai != null && ai.size >= minOf(3, n)) " (AI)" else " (offline)")
    }
    fun flashcards(ctx: Context, a: Map<String, String>, heard: String): HfResults.R {
        val n = a["count"]?.toIntOrNull()?.coerceIn(1, 30) ?: V146FText.count(heard, 10)
        val (cs, label) = cards(ctx, n)
        if (cs.isEmpty()) return show("pdf_flashcards", "🃏 Flashcards nahi bane: $label", "Flashcards nahi ban paye.")
        lastCards = cs
        val body = V146FCards.render(cs)
        try { File(File(ctx.filesDir, "v146f").apply { mkdirs() }, "flashcards.txt").writeText(body) } catch (_: Throwable) {}
        HandsFree.copy(ctx, body)
        return show("pdf_flashcards", "🃏 ${cs.size} flashcards — $label\n$body\n(Copy ho gaye. \"quiz lo\" bolo to inhi se sawal poochunga.)", "${cs.size} flashcards ban gaye, copy kar diye. Quiz lo bolo to sawal poochunga.", mapOf("text" to body))
    }
    fun quizStart(ctx: Context, a: Map<String, String>, heard: String): HfResults.R {
        val n = a["count"]?.toIntOrNull()?.coerceIn(1, 20) ?: V146FText.count(heard, 5, 20)
        val cs = lastCards.takeIf { it.isNotEmpty() && !Regex("\\b(?:pdf|naya|new)\\b").containsMatchIn(V146FText.norm(heard)) } ?: cards(ctx, n).first
        if (cs.isEmpty()) return show("pdf_quiz", "🧠 Quiz ke liye sawal nahi bane — pehle Downloads mein PDF rakho ya \"is PDF se flashcards bana\" bolo.", "Quiz ke liye pehle PDF chahiye.")
        val q = V146FCards.Quiz(cs.shuffled().take(n), at = now()); quiz = q
        askNext(ctx, q, "Quiz shuru! ${q.cards.size} sawal. Rukna ho to bolo quiz band. ")
        return HfResults.R("pdf_quiz", "🧠 Quiz shuru: ${q.cards.size} sawal").also { HfResults.add(it) }
    }
    private fun askNext(ctx: Context, q: V146FCards.Quiz, prefix: String) {
        ui {
            try { Assistant.addLog("SYS", "🧠 " + q.question()) } catch (_: Throwable) {}
            Assistant.ask(prefix + q.question()) { said ->
                if (quiz !== q) return@ask
                if (Regex("\\b(?:quiz band|band karo|stop|ruk jao|bas|khatam)\\b").containsMatchIn(V146FText.norm(said))) { quiz = null; show("pdf_quiz", "🧠 Quiz band. Score: ${q.score}/${q.idx}"); return@ask }
                val (txt, spoken) = q.answer(said)
                if (q.done) { quiz = null; show("pdf_quiz", txt, spoken) }
                else { try { Assistant.addLog("SYS", txt.lineSequence().first()) } catch (_: Throwable) {}; askNext(ctx, q, spoken.substringBefore("Sawal ")) }
            }
        }
    }

    // ================================================================== links: reel text + chain hooks
    private val clipUrl: (Context) -> String? = { c -> try { (c.getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager).primaryClip?.getItemAt(0)?.coerceToText(c)?.toString()?.let { V146FText.url(it) } } catch (_: Throwable) { null } }
    fun urlFor(ctx: Context, a: Map<String, String>, heard: String): String? = a["url"]?.takeIf { it.startsWith("http") } ?: V146FText.url(heard) ?: clipUrl(ctx) ?: ToolExec.recentUrl()
    fun reelText(ctx: Context, a: Map<String, String>, heard: String): HfResults.R {
        val url = urlFor(ctx, a, heard) ?: return show("link_reel_text", "🔗 Link nahi mila — reel ka link copy karke bolo, ya Karen pe Share karo.", "Pehle reel ka link copy karo.")
        val code = V146FInsta.code(url)
        if (code != null) {
            val e = try { V146FInsta.parseEmbed(fetch(V146FInsta.embedUrl(code))) } catch (_: Throwable) { null }
            val txt = V146FInsta.honest(e)
            return show("link_reel_text", txt, if (e == null) "Instagram ne bina login ke ye reel nahi dikhayi." else "Caption mil gaya, screen pe hai. Reel ki awaaz ka transcript Instagram public nahi deta.", mapOf("text" to (e?.caption ?: ""), "title" to (e?.caption?.lineSequence()?.firstOrNull() ?: ""), "url" to url))
        }
        val tried = ArrayList<String>()
        val m = try { LinkTools.fetch(url, fetch, tried) } catch (e: Throwable) { null }
        if (m == null || !m.ok) return show("link_reel_text", "🔗 ${m?.label ?: "Link khul nahi paya"}.", m?.label ?: "Link khul nahi paya.")
        return show("link_reel_text", "🔗 ${m.title}\n${m.label}\n\n${m.body.take(1500)}", "Text mil gaya, screen pe hai.", mapOf("text" to m.body, "title" to m.title, "url" to url))
    }
    /** Universal link summary (web / YouTube / Shorts / Instagram): readable text or transcript → his AI router (any key) → else offline extractive. */
    fun linkSummary(ctx: Context, a: Map<String, String>, heard: String): HfResults.R {
        val url = urlFor(ctx, a, heard) ?: return show("link_summary", "🔗 Link nahi mila — link copy karke bolo \"ye link summarize karo\", ya Karen pe Share karo.", "Pehle link copy karo.")
        val style = a["style"]?.takeIf { it in setOf("short", "full", "points") } ?: V146FSum.style(heard)
        val code = V146FInsta.code(url)
        val (title, body, label, kind) = if (code != null) {
            val e = try { V146FInsta.parseEmbed(fetch(V146FInsta.embedUrl(code))) } catch (_: Throwable) { null }
            if (e == null) return show("link_summary", V146FInsta.honest(null), "Instagram ne bina login ke ye reel nahi dikhayi. Sirf public caption padh sakta hoon, wo bhi nahi mila.")
            listOf(e.caption.lineSequence().first().take(80), "Caption: ${e.caption}", "sirf caption mila, reel ki awaaz Instagram private rakhta hai", "Instagram reel caption")
        } else {
            val tried = ArrayList<String>()
            val m = try { LinkTools.fetch(url, fetch, tried) } catch (_: Throwable) { null }
            if (m == null || !m.ok) return show("link_summary", "🔗 ${m?.label ?: "Link khul nahi paya"}. (Try kiya: ${tried.joinToString("; ").take(160)})", (m?.label ?: "Link khul nahi paya") + ". Andaza nahi lagaunga.")
            listOf(m.title, m.body, m.label, if (m.kind == LinkTools.Kind.YOUTUBE) "YouTube video" else "web page")
        }
        val sys = V146FSum.system(style, kind)
        val ai = try { HandsFree.freeChat(ctx, sys, "Title: $title\n\n${body.take(14_000)}")?.first } catch (_: Throwable) { null }
            ?: try { if (Prefs.apiKey.isNotBlank()) com.nishant.jarvis.os.KarenAi.raw("v146fandroid", sys, "Title: $title\n\n${body.take(14_000)}", listOf(Prefs.model) + Prefs.FALLBACK_MODELS, maxTokens = 900, temperature = 0.3, thinking = null) else null } catch (_: Throwable) { null }
        val sum = ai?.trim()?.takeIf { it.isNotBlank() } ?: V146FSum.extractive(body.substringAfter("Transcript:\n", body), if (style == "full") 6 else 3).joinToString(if (style == "points") "\n• " else " ").let { if (style == "points") "• $it" else it }
        val head = "🔗 $title\n($label${if (ai == null) " · offline saar, AI key nahi chali" else ""})\n\n"
        HandsFree.copy(ctx, sum)
        return show("link_summary", head + sum + "\n\n(Copy ho gaya. \"points mein\" / \"poora summary\" bolo to style badal dunga.)", SpeakShort.of(sum), mapOf("text" to sum, "title" to title, "url" to url))
    }

    /** Link → one-line idea (AI when a key exists, else the title/caption) → handed to app_build or the Creator Reel tool. */
    fun linkIdea(ctx: Context, url: String, forApp: Boolean): String? {
        val code = V146FInsta.code(url)
        val (title, body) = if (code != null) { val e = try { V146FInsta.parseEmbed(fetch(V146FInsta.embedUrl(code))) } catch (_: Throwable) { null }; (e?.caption?.lineSequence()?.firstOrNull().orEmpty()) to (e?.caption.orEmpty()) }
            else { val m = try { LinkTools.fetch(url, fetch, null) } catch (_: Throwable) { null }; if (m == null || !m.ok) "" to "" else m.title to m.body }
        if (title.isBlank() && body.isBlank()) return null
        val sys = if (forApp) "From this video's title/text, write ONE short Android app idea (max 12 words, English) that does what the video shows. Reply with only the idea."
            else "From this video's title/text, write ONE short reel topic/hook (max 8 words, Hinglish). Reply with only the topic."
        val ai = try { HandsFree.freeChat(ctx, sys, "Title: $title\n${body.take(3000)}")?.first?.trim()?.lines()?.firstOrNull()?.trim('"', ' ', '.') } catch (_: Throwable) { null }
        return ai?.takeIf { it.length in 3..120 } ?: title.ifBlank { body.take(60) }.replace(Regex("#\\S+"), "").trim().take(70)
    }
    fun linkToApp(ctx: Context, a: Map<String, String>, heard: String): HfResults.R {
        val url = urlFor(ctx, a, heard) ?: return show("link_to_app", "🔗 Video ka link nahi mila — link copy karke bolo \"is video jaisa app bana\".", "Pehle video ka link copy karo.")
        val idea = linkIdea(ctx, url, true) ?: return show("link_to_app", "🔗 Is link se kuch padh nahi paya (login wall ya private). Bolo kaisa app chahiye, Karen bana dega.", "Link se kuch nahi mila, bolo kaisa app chahiye.")
        val t = HfTools.byId("app_build") ?: return show("link_to_app", "📱 App idea: $idea")
        show("link_to_app", "🔗 Video se app idea: \"$idea\" → Karen App Builder ko de rahi hoon.", "Is video jaisa app: $idea. Karen bana raha hai.", mapOf("title" to idea, "text" to idea))
        HandsFree.run(ctx, t, mapOf("request" to idea), "$idea app banao")
        return HfResults.R("link_to_app", idea, mapOf("title" to idea))
    }
    fun linkToReel(ctx: Context, a: Map<String, String>, heard: String): HfResults.R {
        val url = urlFor(ctx, a, heard) ?: return show("link_to_reel", "🔗 Reel/video ka link nahi mila — link copy karke bolo \"is reel jaisa reel bana\".", "Pehle link copy karo.")
        val topic = linkIdea(ctx, url, false) ?: return show("link_to_reel", "🔗 Is link se kuch padh nahi paya (login wall ya private). Topic bolo, Karen reel bana degi.", "Link se kuch nahi mila, topic bolo.")
        show("link_to_reel", "🔗 Reel se topic: \"$topic\" → Karen Creator Reel.", "Topic mila: $topic.", mapOf("title" to topic, "text" to topic))
        val style = if (Regex("\\b(?:cartoon|faceless)\\b").containsMatchIn(V146FText.norm(heard))) "cartoon" else "creator"
        return creatorReel(ctx, mapOf("topic" to topic, "style" to style), heard)
    }
}

/** Alarms for v1.46 FRIDAY: post-time reminder, price-watch check, re-arm after reboot. */
class V146FReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, i: Intent) {
        try { Prefs.init(ctx.applicationContext) } catch (_: Throwable) {}
        when (i.action) {
            V146FAndroid.ACT_POST -> i.getStringExtra("id")?.let { try { V146FAndroid.firePostReminder(ctx, it) } catch (_: Throwable) {} }
            V146FAndroid.ACT_PRICE -> { val p = goAsync(); Thread { try { V146FAndroid.checkWatches(ctx.applicationContext) } catch (_: Throwable) {} finally { p.finish() } }.start() }
            Intent.ACTION_BOOT_COMPLETED, "android.intent.action.MY_PACKAGE_REPLACED" -> {
                if (V146FAndroid.watches(ctx).isNotEmpty()) V146FAndroid.armPrice(ctx)
                val now = System.currentTimeMillis()
                try { PostScheduler.store(ctx).upcoming().filter { it.at > now }.forEach { V146FAndroid.armPostReminder(ctx, it.id, it.at) } } catch (_: Throwable) {}
            }
        }
    }
}
