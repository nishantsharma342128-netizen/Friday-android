package com.nishant.jarvis

import android.app.Activity
import android.app.AlertDialog
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.text.InputType
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import com.google.android.gms.auth.GoogleAuthUtil
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.AuthorizationResult
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.Scope
import com.google.android.gms.tasks.Tasks
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** v1.60 📅 Autopilot — Android side: sign-in, encrypted Insta tokens, the upload service, notifications, the Studio section. */

/** Non-secret state + Instagram tokens encrypted with the same Android-Keystore AES-GCM codec as the AI keys (never logged, never backed up). */
object SocialStore {
    private fun sp(ctx: Context) = ctx.applicationContext.getSharedPreferences("jarvis_social", Context.MODE_PRIVATE)
    /** [kind] v1.60.1: IgKind.IG (Instagram-login token, 60-day refresh) or IgKind.SUAT (Unified-login system-user token, never expires; expiresAt 0). */
    data class IgAcc(val userId: String, val username: String, val type: String, val savedAt: Long, val expiresAt: Long, val kind: String = IgKind.IG)

    // YouTube: no token is stored (Google Play services keeps the grant; we ask it for a fresh token each time)
    fun ytConnected(ctx: Context) = sp(ctx).getBoolean("yt_on", false)
    fun ytChannel(ctx: Context) = sp(ctx).getString("yt_channel", "").orEmpty()
    fun ytHandle(ctx: Context) = sp(ctx).getString("yt_handle", "").orEmpty()
    fun setYt(ctx: Context, on: Boolean, channel: String = "", handle: String = "") = sp(ctx).edit().putBoolean("yt_on", on).putString("yt_channel", channel).putString("yt_handle", handle).apply()

    fun igAccounts(ctx: Context): List<IgAcc> = try { JSONArray(sp(ctx).getString("ig_accs", "[]")).let { a -> (0 until a.length()).map { a.getJSONObject(it) }
        .map { IgAcc(it.optString("id"), it.optString("u"), it.optString("t"), it.optLong("s"), it.optLong("e"), it.optString("k").ifBlank { IgKind.IG }) } } } catch (_: Exception) { emptyList() }
    private fun saveAccs(ctx: Context, l: List<IgAcc>) = sp(ctx).edit().putString("ig_accs", JSONArray().apply { l.forEach { put(JSONObject().put("id", it.userId).put("u", it.username).put("t", it.type).put("s", it.savedAt).put("e", it.expiresAt).put("k", it.kind)) } }.toString()).apply()
    fun igActive(ctx: Context): IgAcc? { val id = sp(ctx).getString("ig_active", ""); val l = igAccounts(ctx); return l.firstOrNull { it.userId == id } ?: l.firstOrNull() }
    fun setIgActive(ctx: Context, userId: String) = sp(ctx).edit().putString("ig_active", userId).apply()
    fun igToken(ctx: Context, userId: String): String = try { sp(ctx).getString("ig_tok_$userId", null)?.let { AiKeys.codec.dec(it) }.orEmpty() } catch (_: Throwable) { "" }
    fun putIg(ctx: Context, acc: IgAcc, token: String): Boolean = try {
        sp(ctx).edit().putString("ig_tok_${acc.userId}", AiKeys.codec.enc(token)).apply()
        saveAccs(ctx, igAccounts(ctx).filter { it.userId != acc.userId } + acc); setIgActive(ctx, acc.userId); true
    } catch (_: Throwable) { false }
    fun removeIg(ctx: Context, userId: String) { sp(ctx).edit().remove("ig_tok_$userId").apply(); saveAccs(ctx, igAccounts(ctx).filter { it.userId != userId }) }
    fun igConnected(ctx: Context) = igActive(ctx)?.let { igToken(ctx, it.userId).isNotBlank() } == true

    /** "Bina pooche post karo" — default OFF (every item asks once). */
    fun autoPost(ctx: Context) = sp(ctx).getBoolean("auto_post", false)
    fun setAutoPost(ctx: Context, on: Boolean) = sp(ctx).edit().putBoolean("auto_post", on).apply()
    fun lastNote(ctx: Context) = sp(ctx).getString("note", "").orEmpty()
    fun setNote(ctx: Context, s: String) = sp(ctx).edit().putString("note", s).apply()
}

/** HttpURLConnection client for [SocialHttp] (streams files; never logs headers or bodies). */
class UrlHttp(private val connectMs: Int = 30_000, private val readMs: Int = 180_000) : SocialHttp.Client {
    override fun send(req: SocialHttp.Req): SocialHttp.Resp {
        val c = URL(req.url).openConnection() as HttpURLConnection
        try {
            c.requestMethod = req.method; c.connectTimeout = connectMs; c.readTimeout = readMs; c.instanceFollowRedirects = true
            req.headers.forEach { (k, v) -> c.setRequestProperty(k, v) }
            when (val b = req.body) {
                null -> {}
                is SocialHttp.Body.Bytes -> { c.doOutput = true; c.setRequestProperty("Content-Type", b.type); c.setFixedLengthStreamingMode(b.bytes.size); c.outputStream.use { it.write(b.bytes) } }
                is SocialHttp.Body.FilePart -> {
                    c.doOutput = true; c.setRequestProperty("Content-Type", b.type); c.setFixedLengthStreamingMode(b.length)
                    java.io.RandomAccessFile(b.file, "r").use { raf -> raf.seek(b.start); c.outputStream.use { out ->
                        val buf = ByteArray(64 * 1024); var left = b.length
                        while (left > 0) { val n = raf.read(buf, 0, minOf(buf.size.toLong(), left).toInt()); if (n < 0) break; out.write(buf, 0, n); left -= n }
                    } }
                }
                is SocialHttp.Body.Multipart -> {
                    c.doOutput = true; c.setRequestProperty("Content-Type", "multipart/form-data; boundary=${b.boundary}")
                    val head = StringBuilder()
                    b.fields.forEach { (k, v) -> head.append("--${b.boundary}\r\nContent-Disposition: form-data; name=\"$k\"\r\n\r\n$v\r\n") }
                    head.append("--${b.boundary}\r\nContent-Disposition: form-data; name=\"${b.fileField}\"; filename=\"${b.fileName}\"\r\nContent-Type: ${b.type}\r\n\r\n")
                    val tail = "\r\n--${b.boundary}--\r\n".toByteArray(); val hb = head.toString().toByteArray()
                    c.setFixedLengthStreamingMode(hb.size + b.file.length() + tail.size)
                    c.outputStream.use { out -> out.write(hb); b.file.inputStream().use { it.copyTo(out, 64 * 1024) }; out.write(tail) }
                }
            }
            val code = c.responseCode
            val body = try { (if (code >= 400) c.errorStream else c.inputStream)?.bufferedReader()?.use { it.readText() }.orEmpty() } catch (_: IOException) { "" }
            val hs = c.headerFields.filterKeys { it != null }.mapValues { it.value.joinToString(",") }
            return SocialHttp.Resp(code, hs, body)
        } finally { c.disconnect() }
    }
}

/** Google sign-in for YouTube with Identity AuthorizationClient (no client secret on Android: Google matches package + release SHA-1). */
object YtAuth {
    fun request(): AuthorizationRequest = AuthorizationRequest.builder().setRequestedScopes(YtApi.SCOPES.map { Scope(it) }).build()

    /** Blocking (background thread). Silent re-authorize; a needed consent screen = [SocialHttp.Failure] with needsLogin. */
    fun token(ctx: Context, force: Boolean): String {
        fun once(): String {
            val r: AuthorizationResult = Tasks.await(Identity.getAuthorizationClient(ctx.applicationContext).authorize(request()), 30, TimeUnit.SECONDS)
            if (r.hasResolution()) throw SocialHttp.Failure("YouTube ki permission phir se chahiye — Studio › 📅 Autopilot › YouTube connect dabao.", 401, needsLogin = true)
            return r.accessToken ?: throw SocialHttp.Failure("Google ne YouTube token nahi diya — dobara connect karo.", 401, needsLogin = true)
        }
        return try {
            val t = once()
            if (force) { try { GoogleAuthUtil.clearToken(ctx.applicationContext, t) } catch (_: Throwable) {}; once() } else t
        } catch (e: SocialHttp.Failure) { throw e } catch (e: Exception) { throw SocialHttp.Failure("Google sign-in nahi hua (${e.javaClass.simpleName}) — net/Play services check karo.", 0, retryable = true) }
    }

    /** After a token: channels.list mine=true → which channel he picked (brand account chooser is Google's). */
    fun loadChannel(ctx: Context, token: String): YtApi.Channel? = try {
        val r = UrlHttp().send(YtApi.channelsReq(token)); if (r.code == 200) YtApi.parseChannel(r.body) else null
    } catch (_: Exception) { null }
}

/** Transparent screen that runs the Google consent once and returns. */
class YtConnectActivity : Activity() {
    private val main = Handler(Looper.getMainLooper())
    override fun onCreate(b: Bundle?) {
        super.onCreate(b); Prefs.init(this)
        Identity.getAuthorizationClient(this).authorize(YtAuth.request())
            .addOnSuccessListener { r -> if (r.hasResolution()) try { startIntentSenderForResult(r.pendingIntent!!.intentSender, 7601, null, 0, 0, 0, null) } catch (e: Exception) { fail("Google screen nahi khula") } else done(r.accessToken) }
            .addOnFailureListener { e -> fail(SocialErr.google(e)) }
    }
    @Deprecated("Activity result") override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != 7601) return
        if (resultCode != RESULT_OK) { fail("YouTube connect cancel hua. Google ne \"access blocked / 403\" dikhaya ho to: " + ConnectUnify.YT_TEST_USER_LINE); return }
        try { done(Identity.getAuthorizationClient(this).getAuthorizationResultFromIntent(data).accessToken) } catch (e: Exception) { fail(SocialErr.google(e)) }
    }
    private fun done(token: String?) {
        if (token.isNullOrBlank()) { fail("Google ne token nahi diya"); return }
        Executors.newSingleThreadExecutor().execute {
            val ch = YtAuth.loadChannel(applicationContext, token)
            SocialStore.setYt(applicationContext, true, ch?.title.orEmpty(), ch?.handle.orEmpty())
            main.post {
                Toast.makeText(this, if (ch != null) "▶️ YouTube connected: ${ch.title}${if (ch.handle.isNotBlank()) " (${ch.handle})" else ""}" else "▶️ YouTube connected", Toast.LENGTH_LONG).show()
                HomeBus.changed(); finish()
            }
        }
    }
    private fun fail(why: String) { Toast.makeText(this, "❌ $why", Toast.LENGTH_LONG).show(); finish() }
}

object SocialErr {
    fun isAccessDenied(m: String) = Regex("(?i)access_denied|access denied|access blocked|\\b403\\b").containsMatchIn(m)
    fun google(e: Throwable): String {
        val m = e.message.orEmpty()
        return when {
            m.contains("10:") || m.contains("DEVELOPER_ERROR") -> "Google ne app pehchana nahi (10) — Cloud Console mein Android OAuth client: package com.nishant.jarvis + SHA-1 1D:0E:A7…:5B check karo"
            SocialErr.isAccessDenied(m) -> ConnectUnify.YT_TEST_USER_LINE   // v1.60.1: Gmail not in the consent screen's test users
            m.contains("12501") || m.contains("16:") -> "YouTube connect cancel hua"
            m.contains("7:") || m.contains("NETWORK") -> "Net nahi hai — phir try karo"
            else -> "YouTube connect nahi hua (${m.take(60)})"
        }
    }
}

/** The engine: decides API vs old share route, runs uploads in [SocialPostService], asks once, keeps him told. */
object SocialPost {
    private const val CH = "friday_autopilot"; private const val CH_RUN = "friday_autopilot_run"
    private val io = Executors.newSingleThreadExecutor()
    @Volatile var http: SocialHttp.Client = UrlHttp()

    fun plan(ctx: Context, item: PostItem, now: Long = System.currentTimeMillis()) =
        AutopilotRoute.plan(item, SocialStore.ytConnected(ctx), SocialStore.igConnected(ctx), SocialStore.autoPost(ctx), now)
    fun route(ctx: Context, item: PostItem, p: String) = plan(ctx, item).routes[p] ?: AutopilotRoute.SHARE

    /** Called by PostScheduler.add for every new/edited item. */
    fun onQueued(ctx: Context, item: PostItem) {
        val app = ctx.applicationContext; val now = System.currentTimeMillis()
        val pl = plan(app, item, now)
        val api = pl.routes.filterValues { it == AutopilotRoute.API }.keys
        if (api.isEmpty()) return
        if (pl.needsConfirm) {
            PostScheduler.store(app).update(item.id) { var c = it; api.forEach { p -> if (c.statusOf(p) == PostStatus.QUEUED) c = c.with(p, PostStatus.APPROVAL) }; c }
            notifyConfirm(app, item, AutopilotRoute.confirmLine(item, now)); HomeBus.changed(); return
        }
        if (pl.ytUploadNow && item.statusOf(PostPlatform.YT) == PostStatus.QUEUED && item.ytId.isBlank() && pl.ytPublishAt != null) {
            PostScheduler.store(app).update(item.id) { it.with(PostPlatform.YT, PostStatus.POSTING) }
            SocialPostService.enqueue(app, item.id, PostPlatform.YT)   // YouTube schedules it server-side (publishAt)
        }
    }

    /** His one OK (notification button, in-app dialog or voice "haan"). */
    fun confirm(ctx: Context, id: String) {
        val app = ctx.applicationContext
        val it = PostScheduler.store(app).update(id) { it.copy(confirmed = true, status = it.platforms.associateWith { p -> if (it.statusOf(p) == PostStatus.APPROVAL) PostStatus.QUEUED else it.statusOf(p) }) } ?: return
        PostScheduler.store(app).addLog(PostLogEntry(System.currentTimeMillis(), id, it.platforms.first(), "approved", "tumne OK kiya", it.title))
        try { PostScheduler.nm(app).cancel(9100 + (id.hashCode() and 0xfff)) } catch (_: Throwable) {}
        onQueued(app, it)
        if (it.at <= System.currentTimeMillis() + 30_000L) PostScheduler.fire(app, id, fromTap = true) else PostScheduler.arm(app, it)
        HomeBus.changed()
    }

    /** The alarm time came for an API platform. */
    fun fireApi(ctx: Context, id: String, p: String) {
        val app = ctx.applicationContext
        PostScheduler.store(app).update(id) { it.with(p, PostStatus.POSTING) }
        SocialPostService.enqueue(app, id, p)
    }

    fun online(ctx: Context): Boolean = try {
        val cm = ctx.getSystemService(ConnectivityManager::class.java); cm.getNetworkCapabilities(cm.activeNetwork)?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
    } catch (_: Throwable) { true }

    /** Runs on the service's worker thread. */
    fun run(ctx: Context, id: String, p: String, progress: (String) -> Unit) {
        val app = ctx.applicationContext
        val st = PostScheduler.store(app)
        val item = st.get(id) ?: return
        if (!PostStatus.open(item.statusOf(p)) && item.statusOf(p) != PostStatus.FAILED) return
        if (!online(app)) { PostScheduler.mark(app, id, p, PostStatus.WAIT_NET, "net nahi — net aate hi post hoga"); SocialNetJob.scheduleNet(app); return }
        val now = System.currentTimeMillis()
        val late = if (now - item.at > 10 * 60_000L) " (phone band/offline tha, isliye ${(now - item.at) / 60_000L} min late)" else ""
        try {
            if (p == PostPlatform.YT) runYt(app, item, progress, late) else runIg(app, item, progress, late)
        } catch (e: SocialHttp.Failure) {
            if (e.retryable && !online(app)) { PostScheduler.mark(app, id, p, PostStatus.WAIT_NET, e.line); SocialNetJob.scheduleNet(app); return }
            if (e.needsLogin) { if (p == PostPlatform.YT) SocialStore.setYt(app, false) }
            PostScheduler.mark(app, id, p, PostStatus.FAILED, e.line); notify(app, id + p, "❌ ${PostPlatform.label(p)}: post nahi hui", e.line)
            try { Assistant.say(e.line) } catch (_: Throwable) {}
        } catch (e: Exception) {
            val why = "Kuch gadbad: ${e.javaClass.simpleName}" + (e.message?.let { " — ${it.take(60)}" } ?: "")
            PostScheduler.mark(app, id, p, PostStatus.FAILED, why); notify(app, id + p, "❌ ${PostPlatform.label(p)}: post nahi hui", why)
        }
    }

    private fun runYt(app: Context, item: PostItem, progress: (String) -> Unit, late: String) {
        val st = PostScheduler.store(app); val now = System.currentTimeMillis()
        if (item.ytId.isNotBlank()) {   // already uploaded with publishAt: just check what YouTube did
            val tok = YtAuth.token(app, false)
            val s = try { UrlHttp().send(YtApi.videoStatusReq(tok, item.ytId)).let { if (it.code == 200) YtApi.parseVideoStatus(it.body) else null } } catch (_: Exception) { null }
            if (s != null && s.first == "private") {
                PostScheduler.mark(app, item.id, PostPlatform.YT, PostStatus.POSTED, YtApi.FORCED_PRIVATE_LINE)
                notify(app, item.id + "yt", "▶️ YouTube: video upload hai, par private", YtApi.FORCED_PRIVATE_LINE); try { Assistant.say(YtApi.FORCED_PRIVATE_LINE) } catch (_: Throwable) {}
            } else { PostScheduler.mark(app, item.id, PostPlatform.YT, PostStatus.POSTED, "YouTube ne time pe publish kiya"); notify(app, item.id + "yt", "✅ YouTube pe live", item.title) }
            return
        }
        val f = File(item.video); if (!f.isFile) throw SocialHttp.Failure(PostWhy.NO_VIDEO)
        val (vertical, secs) = shape(f)
        val m = YtApi.meta(item.title, item.description.ifBlank { item.caption }, item.hashtags.ifEmpty { PostAi.tags(item.caption) }, item.at, now, vertical && secs in 1..60)
        progress("YouTube upload shuru…")
        val r = YtApi.Uploader(http).upload(f, "video/mp4", m, { force -> YtAuth.token(app, force) }, item.ytSession.ifBlank { null },
            onSession = { s -> st.update(item.id) { it.copy(ytSession = s) } }) { done, total -> progress("YouTube upload ${done * 100 / maxOf(1, total)}%") }
        st.update(item.id) { it.copy(ytId = r.videoId, ytSession = "", apiNote = it.apiNote + ("yt" to "${r.privacy}${if (r.publishAt.isNotBlank()) " @" + r.publishAt else ""}")) }
        val link = "https://youtu.be/${r.videoId}"
        when {
            r.forcedPrivate -> { PostScheduler.mark(app, item.id, PostPlatform.YT, PostStatus.POSTED, YtApi.FORCED_PRIVATE_LINE + " $link")
                notify(app, item.id + "yt", "▶️ YouTube: upload ho gaya, par private", YtApi.FORCED_PRIVATE_LINE); try { Assistant.say(YtApi.FORCED_PRIVATE_LINE) } catch (_: Throwable) {} }
            m.publishAt != null -> { PostScheduler.mark(app, item.id, PostPlatform.YT, PostStatus.SCHEDULED, "Upload ho gaya, YouTube ${PostTime.label(item.at, now)} pe khud publish karega. $link")
                st.get(item.id)?.let { PostScheduler.arm(app, it) }
                notify(app, item.id + "yt", "📅 YouTube pe scheduled", "${item.title.take(50)} — ${PostTime.label(item.at, now)}") }
            else -> { PostScheduler.mark(app, item.id, PostPlatform.YT, PostStatus.POSTED, "YouTube pe live$late. $link"); notify(app, item.id + "yt", "✅ YouTube pe live", item.title.take(60) + late)
                try { Assistant.say("YouTube pe video live ho gayi, Boss$late.") } catch (_: Throwable) {} }
        }
    }

    private fun runIg(app: Context, item: PostItem, progress: (String) -> Unit, late: String) {
        val acc = SocialStore.igActive(app) ?: throw SocialHttp.Failure("Instagram connect nahi hai — Studio › 📅 Autopilot mein token daalo.", needsLogin = true)
        val tok = SocialStore.igToken(app, acc.userId).ifBlank { throw SocialHttp.Failure("Insta token nahi mila — dobara connect karo.", needsLogin = true) }
        if (acc.kind != IgKind.SUAT && IgTokenPolicy.expired(acc.expiresAt, System.currentTimeMillis())) throw SocialHttp.Failure("Insta token expire ho gaya — Meta app se naya token daalo.", needsLogin = true)
        val caption = (item.caption.ifBlank { item.title } + if (item.hashtags.isNotEmpty() && !item.caption.contains('#')) "\n\n" + item.hashtags.joinToString(" ") else "").take(2200)
        val pub = IgApi.Publisher(http, TempHost.hoster(http), kind = acc.kind)   // v1.60.1: SUAT → graph.facebook.com, reels resumable only
        val a = IgApi.Account(acc.userId, acc.username, acc.type)
        progress("Instagram pe bhej rahi hoon…")
        val r = when (item.media) {
            PostMedia.CAROUSEL -> pub.carousel(a, tok, item.images.map { jpeg(app, File(it)) }, caption)
            PostMedia.IMAGE -> pub.image(a, tok, jpeg(app, File(item.video)), caption)
            else -> { val f = File(item.video); if (!f.isFile) throw SocialHttp.Failure(PostWhy.NO_VIDEO); pub.reel(a, tok, f, caption) }
        }
        PostScheduler.store(app).update(item.id) { it.copy(igId = r.mediaId, apiNote = it.apiNote + ("ig" to r.route)) }
        PostScheduler.mark(app, item.id, PostPlatform.IG, PostStatus.POSTED, "@${acc.username} pe post ho gaya$late")
        notify(app, item.id + "ig", "✅ Instagram pe post ho gaya", "@${acc.username} — ${item.title.ifBlank { item.videoName }.take(50)}$late")
        try { Assistant.say("Instagram pe post ho gaya, Boss$late.") } catch (_: Throwable) {}
    }

    /** Instagram takes only JPEG for photos. */
    fun jpeg(ctx: Context, f: File): File {
        if (Regex("(?i)\\.jpe?g$").containsMatchIn(f.name)) return f
        val bmp = BitmapFactory.decodeFile(f.absolutePath) ?: throw SocialHttp.Failure("Photo khul nahi payi (${f.name}).")
        val out = File(PostScheduler.mediaDir(ctx), f.nameWithoutExtension + "_ig.jpg")
        out.outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 92, it) }; return out
    }
    /** (vertical, seconds) for the #Shorts rule. */
    fun shape(f: File): Pair<Boolean, Int> = try {
        val r = MediaMetadataRetriever(); r.setDataSource(f.absolutePath)
        val w = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
        val h = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
        val rot = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
        val ms = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
        r.release(); val (vw, vh) = if (rot == 90 || rot == 270) h to w else w to h
        (vh > vw) to (ms / 1000).toInt()
    } catch (_: Throwable) { true to 30 }

    /** "schedule cancel kar": YouTube copy stays private (publishAt dropped); Instagram simply never fires. */
    fun cancelYt(ctx: Context, item: PostItem) {
        if (item.ytId.isBlank()) return
        io.execute { try { val t = YtAuth.token(ctx, false); UrlHttp().send(YtApi.keepPrivateReq(t, item.ytId)) } catch (_: Exception) {} }
    }

    /**
     * Insta token: detect its kind (IG… old Instagram login · EAA… Unified-login system user · else one cheap GET per Meta host),
     * learn the account(s), save each encrypted as its own account. Blocking. Returns every account saved (more than one → picker).
     */
    fun connectIgAll(ctx: Context, token: String): List<IgApi.Account> {
        val t = token.trim().replace(Regex("\\s+"), "")
        if (t.length < 20) throw SocialHttp.Failure("Ye token chhota lag raha hai — poora copy karke daalo.")
        val chk = IgUnified.check(http, t)
        val now = System.currentTimeMillis()
        for (acc in chk.accounts) {
            val exp = if (chk.kind == IgKind.SUAT) 0L else now + IgApi.TOKEN_LIFE_MS   // system-user token: Expiration Never
            if (!SocialStore.putIg(ctx, SocialStore.IgAcc(acc.userId, acc.username, acc.type, now, exp, chk.kind), t)) throw SocialHttp.Failure("Phone pe token save nahi hua.")
        }
        chk.accounts.firstOrNull()?.let { SocialStore.setIgActive(ctx, it.userId) }
        if (chk.kind == IgKind.IG) SocialNetJob.scheduleDaily(ctx)   // only the old 60-day token needs the refresh job
        return chk.accounts
    }
    fun connectIg(ctx: Context, token: String): IgApi.Account = connectIgAll(ctx, token).first()

    /** v1.60.2: an already-saved system-user token (to add a second account by ID without pasting the token again). */
    fun savedSuatToken(ctx: Context): String {
        val l = SocialStore.igAccounts(ctx).filter { it.kind == IgKind.SUAT }
        val first = SocialStore.igActive(ctx)?.takeIf { it.kind == IgKind.SUAT }
        return (listOfNotNull(first) + l).asSequence().map { SocialStore.igToken(ctx, it.userId) }.firstOrNull { it.isNotBlank() }.orEmpty()
    }
    /**
     * v1.60.2: connect a system-user (EAA…) token to an Instagram account ID he copied from Business settings — for when discovery finds
     * nothing (non-admin system user: no pages_show_list / business_management) or to add a second account. Saved exactly like a
     * discovered account (kind SUAT, encrypted token, never expires). Blank token = reuse the saved system-user token.
     */
    fun connectIgById(ctx: Context, token: String, rawId: String): IgApi.Account {
        val t = token.trim().replace(Regex("\\s+"), "").ifBlank { savedSuatToken(ctx) }
        if (t.isBlank()) throw SocialHttp.Failure("Pehle upar EAA… wala token paste karo, phir ID.")
        if (t.length < 20) throw SocialHttp.Failure("Ye token chhota lag raha hai — poora copy karke daalo.")
        if (IgKind.detect(t) == IgKind.IG) throw SocialHttp.Failure("Account ID wala raasta EAA… (system user) token ke saath hai — IG… token seedha Connect karo.")
        val acc = IgUnified.byId(http, t, rawId)
        val now = System.currentTimeMillis()
        if (!SocialStore.putIg(ctx, SocialStore.IgAcc(acc.userId, acc.username, acc.type, now, 0L, IgKind.SUAT), t)) throw SocialHttp.Failure("Phone pe token save nahi hua.")
        SocialStore.setIgActive(ctx, acc.userId)
        return acc
    }
    /** Daily: refresh any Insta token in its last 10 days (Meta: ≥24 h old, not expired). */
    fun refreshTokens(ctx: Context) {
        val now = System.currentTimeMillis()
        for (a in SocialStore.igAccounts(ctx)) {
            if (a.kind == IgKind.SUAT) continue   // v1.60.1: system-user token never expires — nothing to refresh
            if (!IgTokenPolicy.refreshDue(a.savedAt, a.expiresAt, now)) continue
            val tok = SocialStore.igToken(ctx, a.userId).ifBlank { null } ?: continue
            val r = try { http.send(IgApi.refreshReq(tok)) } catch (_: Exception) { null } ?: continue
            val nt = if (r.code == 200) IgApi.parseRefresh(r.body, now) else null
            if (nt != null) SocialStore.putIg(ctx, a.copy(expiresAt = nt.second), nt.first).also { SocialStore.igActive(ctx) }
            else if (a.expiresAt - now < 3 * IgTokenPolicy.DAY) notify(ctx, "igtok", "Insta token jaldi expire hoga", "@${a.username}: ${IgTokenPolicy.daysLeft(a.expiresAt, now)} din bache — Meta app se naya token daalo.")
        }
    }

    // ------------------------------------------------------------------ notifications
    private fun channels(ctx: Context) {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CH, "Friday Autopilot", NotificationManager.IMPORTANCE_HIGH))
        nm.createNotificationChannel(NotificationChannel(CH_RUN, "Autopilot upload", NotificationManager.IMPORTANCE_LOW))
    }
    private fun openPi(ctx: Context) = PendingIntent.getActivity(ctx, 9099, Intent(ctx, PostSchedulerActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    fun notify(ctx: Context, key: String, title: String, text: String) {
        channels(ctx)
        val n = Notification.Builder(ctx, CH).setSmallIcon(R.drawable.ic_stat_jarvis).setContentTitle(title).setContentText(text)
            .setStyle(Notification.BigTextStyle().bigText(text)).setContentIntent(openPi(ctx)).setAutoCancel(true).build()
        try { ctx.getSystemService(NotificationManager::class.java).notify(9000 + (key.hashCode() and 0xfff), n) } catch (_: SecurityException) {}
    }
    fun progressNote(ctx: Context, text: String): Notification { channels(ctx)
        return Notification.Builder(ctx, CH_RUN).setSmallIcon(R.drawable.ic_stat_jarvis).setContentTitle("📅 Friday Autopilot").setContentText(text).setOngoing(true).setContentIntent(openPi(ctx)).build() }
    private fun notifyConfirm(ctx: Context, item: PostItem, line: String) {
        channels(ctx)
        fun act(a: String, n: Int) = PendingIntent.getBroadcast(ctx, 9100 + (item.id.hashCode() and 0xfff) + n, Intent(ctx, PostActionReceiver::class.java).setAction("$a:${item.id}")
            .putExtra("id", item.id).putExtra("platform", item.platforms.first()).putExtra("act", a), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val n = Notification.Builder(ctx, CH).setSmallIcon(R.drawable.ic_stat_jarvis).setContentTitle("👀 Friday: post karun?").setContentText(line)
            .setStyle(Notification.BigTextStyle().bigText(line + "\nPublic post hogi — ek baar OK do.")).setContentIntent(openPi(ctx)).setAutoCancel(true)
            .addAction(Notification.Action.Builder(null, "✅ Haan, post karo", act("confirm", 1)).build())
            .addAction(Notification.Action.Builder(null, "✖ Mat karo", act("skip", 2)).build()).build()
        try { ctx.getSystemService(NotificationManager::class.java).notify(9100 + (item.id.hashCode() and 0xfff), n) } catch (_: SecurityException) {}
        try { Assistant.say(line.replace("“", "").replace("”", "").replace(" · ", ", ") + ". Haan bolo ya notification mein OK dabao.") } catch (_: Throwable) {}
    }
}

/** Foreground (dataSync) worker for uploads: one job at a time, progress notification. */
class SocialPostService : Service() {
    companion object {
        private val q = java.util.concurrent.LinkedBlockingQueue<Pair<String, String>>()
        fun enqueue(ctx: Context, id: String, p: String) {
            if (q.none { it.first == id && it.second == p }) q.add(id to p)
            val i = Intent(ctx, SocialPostService::class.java)
            try { if (Build.VERSION.SDK_INT >= 26) ctx.startForegroundService(i) else ctx.startService(i) }
            catch (_: Throwable) { Thread { drain(ctx.applicationContext) { } }.start() }   // background-start blocked: run inline (alarm/receiver context)
        }
        @Synchronized fun drain(ctx: Context, progress: (String) -> Unit) { while (true) { val (id, p) = q.poll() ?: return; SocialPost.run(ctx, id, p, progress) } }
    }
    @Volatile private var busy = false
    override fun onBind(intent: Intent?): IBinder? = null
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val n = SocialPost.progressNote(this, "Taiyaari…")
        try { if (Build.VERSION.SDK_INT >= 29) startForeground(9050, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC) else startForeground(9050, n) } catch (_: Throwable) {}
        if (busy) return START_NOT_STICKY
        busy = true
        Thread {
            try { drain(applicationContext) { t -> try { getSystemService(NotificationManager::class.java).notify(9050, SocialPost.progressNote(this, t)) } catch (_: Throwable) {} } }
            finally { busy = false; try { if (Build.VERSION.SDK_INT >= 24) stopForeground(STOP_FOREGROUND_REMOVE) else @Suppress("DEPRECATION") stopForeground(true) } catch (_: Throwable) {}; stopSelf() }
        }.start()
        return START_NOT_STICKY
    }
    override fun onTimeout(startId: Int, fgsType: Int) { stopSelf() }
}

/** JobScheduler: "post when the net is back" (one-shot, network constraint) + daily Insta token refresh. No extra library needed. */
class SocialNetJob : JobService() {
    companion object {
        const val NET = 9071; const val DAILY = 9072
        fun scheduleNet(ctx: Context) = try {
            ctx.getSystemService(JobScheduler::class.java).schedule(JobInfo.Builder(NET, ComponentName(ctx, SocialNetJob::class.java))
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY).setPersisted(true).build())
        } catch (_: Throwable) { 0 }
        fun scheduleDaily(ctx: Context) = try {
            val js = ctx.getSystemService(JobScheduler::class.java)
            if (js.getPendingJob(DAILY) == null) js.schedule(JobInfo.Builder(DAILY, ComponentName(ctx, SocialNetJob::class.java))
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY).setPeriodic(TimeUnit.HOURS.toMillis(24)).setPersisted(true).build()) else 0
        } catch (_: Throwable) { 0 }
    }
    override fun onStartJob(params: JobParameters): Boolean {
        val app = applicationContext
        Thread {
            try {
                Prefs.init(app)
                if (params.jobId == DAILY) SocialPost.refreshTokens(app)
                // anything waiting for the net (or due while the phone was off) goes now
                for (it in PostScheduler.store(app).all()) for (p in it.platforms) if (it.statusOf(p) == PostStatus.WAIT_NET) SocialPostService.enqueue(app, it.id, p)
            } catch (_: Throwable) {} finally { jobFinished(params, false) }
        }.start()
        return true
    }
    override fun onStopJob(params: JobParameters) = true
}

/** The one "📅 Autopilot" block: connect status + "bina pooche" switch + next posts. Lives in FRIDAY Creator Studio and on the queue screen. */
object AutopilotUi {
    data class State(val yt: String?, val ig: String?, val igMore: Int, val autoPost: Boolean, val items: List<PostItem>, val now: Long)
    fun state(ctx: Context, now: Long = System.currentTimeMillis()) = State(
        if (SocialStore.ytConnected(ctx)) SocialStore.ytChannel(ctx).ifBlank { "connected" } + SocialStore.ytHandle(ctx).let { if (it.isNotBlank()) " ($it)" else "" } else null,
        SocialStore.igActive(ctx)?.takeIf { SocialStore.igConnected(ctx) }?.let { "@" + it.username }, (SocialStore.igAccounts(ctx).size - 1).coerceAtLeast(0),
        SocialStore.autoPost(ctx), PostScheduler.store(ctx).upcoming(), now)

    /** v1.60.1: Meta's new apps only get "API setup with Unified login" (the old IG-login token still works if he has one). */
    const val IG_GUIDE = IgUnified.GUIDE

    /** [full] = queue screen (no item list there — it has its own). */
    fun build(a: Activity, s: State, full: Boolean, onChange: () -> Unit): LinearLayout {
        val c = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL }
        if (!full) c.addView(UiKit.section(a, "📅 Autopilot"))
        c.addView(UiKit.valueRow(a, "▶️", "YouTube", s.yt ?: "Connect nahi — Google login, ek baar", if (s.yt != null) "Badlo" else "Connect") {
            a.startActivity(Intent(a, YtConnectActivity::class.java)) })
        c.addView(UiKit.valueRow(a, "📸", "Instagram", s.ig?.let { it + if (s.igMore > 0) " · +${s.igMore} aur" else "" } ?: "Connect nahi — Meta app ka token", if (s.ig != null) "Badlo" else "Connect") { igDialog(a, onChange) })
        c.addView(UiKit.toggleRow(a, "⚡", "Bina pooche post karo", "OFF: har post se pehle ek baar OK maangti hoon", s.autoPost) { on -> SocialStore.setAutoPost(a, on); onChange() })
        if (!full) {
            if (s.items.isEmpty()) c.addView(UiKit.helper(a, "Abhi koi post schedule nahi. Bolo: “is video ko kal 7 baje YouTube aur Insta pe daal do”"))
            for (it in s.items.take(3)) c.addView(itemBox(a, it, s.now))
            c.addView(UiKit.secondary(a, "➕ Post schedule karo") { a.startActivity(Intent(a, PostSchedulerActivity::class.java)) }.apply { layoutParams = UiKit.lp(a, 8) })
        }
        return c
    }
    fun itemBox(ctx: Context, it: PostItem, now: Long): View {
        val box = UiKit.box(ctx)
        box.addView(UiKit.text(ctx, it.title.ifBlank { it.videoName }.ifBlank { "Post" }, 15.5f, UiKit.TEXT, bold = true))
        val kind = when (it.media) { PostMedia.CAROUSEL -> "🗂 Carousel (${it.images.size})"; PostMedia.IMAGE -> "🖼 Photo"; else -> "🎬 Video" }
        box.addView(UiKit.text(ctx, "${PostTime.label(it.at, now)} · $kind", 13.5f, UiKit.DIM))
        box.addView(UiKit.chips(ctx, it.platforms.map { p -> UiKit.chip(ctx, PostPlatform.emoji(p) + " " + PostStatus.label(it.statusOf(p)),
            if (it.statusOf(p) == PostStatus.SCHEDULED || it.statusOf(p) == PostStatus.POSTED) UiKit.ChipKind.OK else if (it.statusOf(p) == PostStatus.APPROVAL) UiKit.ChipKind.WARN else UiKit.ChipKind.NORMAL) }))
        return box
    }

    fun igDialog(a: Activity, onChange: () -> Unit) {
        val box = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL; setPadding(UiKit.dp(a, 20), UiKit.dp(a, 8), UiKit.dp(a, 20), 0) }
        box.addView(UiKit.helper(a, IG_GUIDE))
        val f = EditText(a).apply { hint = "Instagram access token"; inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD; isSingleLine = true }
        box.addView(f)
        // v1.60.2: account-ID fallback — hidden until discovery finds nothing, or he taps "Account ID se jodo" (any EAA… / saved system-user token)
        val status = TextView(a).apply { tag = TAG_IG_STATUS; visibility = View.GONE; setTextColor(UiKit.DIM); textSize = 13.5f; setPadding(0, UiKit.dp(a, 6), 0, 0) }
        val idF = EditText(a).apply { tag = TAG_IG_ID; hint = IgUnified.ID_HINT; inputType = InputType.TYPE_CLASS_NUMBER; isSingleLine = false; visibility = View.GONE }
        val hasSuat = SocialStore.igAccounts(a).any { it.kind == IgKind.SUAT }
        val link = TextView(a).apply { tag = TAG_IG_LINK; text = "🔗 " + IgUnified.ID_LINK; setTextColor(UiKit.ACCENT); textSize = 14f; setPadding(0, UiKit.dp(a, 8), 0, UiKit.dp(a, 4))
            visibility = if (hasSuat) View.VISIBLE else View.GONE; setOnClickListener { idF.visibility = View.VISIBLE; visibility = View.GONE; idF.requestFocus() } }
        f.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, st: Int, c: Int, aft: Int) {}
            override fun onTextChanged(s: CharSequence?, st: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: android.text.Editable?) {
                if (idF.visibility != View.VISIBLE) link.visibility = if (hasSuat || IgKind.detect(s?.toString().orEmpty()) == IgKind.SUAT) View.VISIBLE else View.GONE
            }
        })
        box.addView(status); box.addView(link); box.addView(idF)
        val accs = SocialStore.igAccounts(a)
        val b = AlertDialog.Builder(a).setTitle("📸 Instagram connect").setView(box)
            .setPositiveButton("Connect", null)   // wired below so a "no account" answer keeps the dialog open with the ID box
            .setNegativeButton("Band", null)
        if (accs.size > 1) b.setNeutralButton("Account badlo") { _, _ -> pickAccount(a, onChange) } else if (accs.size == 1) b.setNeutralButton("Hatao") { _, _ -> SocialStore.removeIg(a, accs[0].userId); onChange() }
        val d = b.create()
        d.setOnDismissListener { f.setText("") }
        d.show()
        d.getButton(AlertDialog.BUTTON_POSITIVE)?.let { btn ->   // wired after show() (buttons exist now) so the dialog stays open on "no account"
            btn.setOnClickListener {
                val t = f.text.toString(); val idRaw = if (idF.visibility == View.VISIBLE) idF.text.toString() else ""
                btn.isEnabled = false
                status.visibility = View.VISIBLE; status.text = "Check kar rahi hoon…"
                Executors.newSingleThreadExecutor().execute {
                    val out = runIgConnect(a.applicationContext, t, idRaw)
                    Handler(Looper.getMainLooper()).post {
                        btn.isEnabled = true
                        when (out) {
                            is IgOutcome.Ok -> {
                                Toast.makeText(a, out.line, Toast.LENGTH_LONG).show(); HomeBus.changed(); onChange()
                                if (d.isShowing) d.dismiss()
                                if (out.accounts.size > 1 && !a.isFinishing) pickAccount(a, onChange)   // v1.60.1: one token, several accounts → each saved; pick where to post
                            }
                            is IgOutcome.AskId -> {   // same dialog: the ID box opens, Meta's own words above it
                                status.text = "❌ " + out.line; idF.visibility = View.VISIBLE; link.visibility = View.GONE; btn.text = "Jodo"; idF.requestFocus()
                            }
                            is IgOutcome.Err -> status.text = "❌ " + out.line
                        }
                    }
                }
            }
        }
    }
    const val TAG_IG_STATUS = "ig_status"; const val TAG_IG_ID = "ig_id"; const val TAG_IG_LINK = "ig_id_link"
    /** v1.60.2: what the Connect button led to. AskId = token fine but Meta lists no account → open the ID box. */
    sealed class IgOutcome { class Ok(val accounts: List<IgApi.Account>, val line: String) : IgOutcome(); class AskId(val line: String) : IgOutcome(); class Err(val line: String) : IgOutcome() }
    /** Blocking. ID box filled → connect by ID; else the v1.60.1 token path (discovery). Lines never carry the token. */
    fun runIgConnect(ctx: Context, token: String, idRaw: String): IgOutcome = try {
        if (idRaw.isNotBlank()) SocialPost.connectIgById(ctx, token, idRaw).let { IgOutcome.Ok(listOf(it), connectedLine(listOf(it))) }
        else SocialPost.connectIgAll(ctx, token).let { IgOutcome.Ok(it, connectedLine(it)) }
    } catch (e: IgUnified.NoAccount) { IgOutcome.AskId(scrub(e.line, token)) }
    catch (e: SocialHttp.Failure) { IgOutcome.Err(scrub(e.line, token)) }
    catch (e: Exception) { IgOutcome.Err("Connect nahi hua") }
    private fun scrub(line: String, token: String): String { val t = token.trim(); return if (t.length >= 8) line.replace(t, "***") else line }
    /** "@phone2codee connected" / "2 accounts connected: @a, @b" (type warning only when Meta told us a non-professional type). */
    fun connectedLine(got: List<IgApi.Account>): String = when {
        got.isEmpty() -> "❌ Koi account nahi mila"
        got.size == 1 -> "📸 @${got[0].username} connected" + got[0].type.let { if (it.isNotBlank() && it != "BUSINESS" && it != "MEDIA_CREATOR") " (account type $it — Creator/Business chahiye)" else "" }
        else -> "📸 ${got.size} accounts connected: " + got.joinToString(", ") { "@" + it.username } + " — kaunse pe post karna hai chuno"
    }
    fun pickAccount(a: Activity, onChange: () -> Unit) {
        val accs = SocialStore.igAccounts(a); val active = SocialStore.igActive(a)
        val names = accs.map { "@" + it.username + if (it.userId == active?.userId) "  ✓" else "" }.toTypedArray()
        AlertDialog.Builder(a).setTitle("Kaunse account pe post?").setItems(names) { _, i -> SocialStore.setIgActive(a, accs[i].userId); HomeBus.changed(); onChange() }.show()
    }
}

/**
 * v1.60.1 — the ONE YouTube / Instagram connect. Studio › 📅 Autopilot, the Post Scheduler screen, the old "Connect apps" hub cards and
 * voice ("youtube connect karo", "insta connect karo") all land here: same Google sign-in, same token dialog, same stored accounts.
 */
object AutopilotConnect {
    /** Hub status labels from the Autopilot accounts (the only source of truth for these two). */
    fun labels(ctx: Context): Map<String, String> = try {
        val m = HashMap<String, String>()
        if (SocialStore.ytConnected(ctx)) m["youtube"] = SocialStore.ytChannel(ctx).ifBlank { "connected" } + SocialStore.ytHandle(ctx).let { if (it.isNotBlank()) " ($it)" else "" }
        SocialStore.igActive(ctx)?.takeIf { SocialStore.igConnected(ctx) }?.let { acc -> m["instagram"] = "@" + acc.username + (SocialStore.igAccounts(ctx).size - 1).let { if (it > 0) " · +$it aur" else "" } }
        m
    } catch (_: Throwable) { emptyMap() }
    /** From a screen: open the same sign-in / token dialog the Autopilot rows open. */
    fun open(a: Activity, id: String, onChange: () -> Unit) = when (ConnectUnify.action(id)) {
        ConnectUnify.Action.YtSignIn -> a.startActivity(Intent(a, YtConnectActivity::class.java))
        ConnectUnify.Action.IgTokenDialog -> AutopilotUi.igDialog(a, onChange)
        ConnectUnify.Action.Hub -> Unit
    }
    fun disconnect(ctx: Context, id: String) {
        when (id) {
            "youtube" -> SocialStore.setYt(ctx, false)
            "instagram" -> SocialStore.igActive(ctx)?.let { SocialStore.removeIg(ctx, it.userId) }
        }
        HomeBus.changed()
    }
}

/** Post text in English (his rule for YT/Insta) through the existing AI Brain; else his Gemini key (PostAi.meta); else offline. */
object AutopilotAi {
    fun meta(ctx: Context, fileName: String, spoken: String, platforms: List<String>): PostAi.Meta {
        val tags = try { AutoPilot.config(ctx).hashtags } catch (_: Throwable) { "#coding #python #shorts" }
        val off = PostAi.offline(fileName, spoken, tags)
        if (try { ForgeEngine.hasKey() } catch (_: Throwable) { false }) try {
            val a = AiBrainRuntime.call(ctx, FreeAi.Role.CHAT, "You are Friday, a careful social media writer. Reply with JSON only. YouTube/Instagram text is always in English.",
                PostAi.prompt(fileName, spoken, tags, platforms), 900, { PostAi.parse(it, off).ai })
            val m = PostAi.parse(a.text, off); if (m.ai) return m
        } catch (_: Throwable) {}
        return try { PostAi.meta(fileName, spoken, tags, platforms) } catch (_: Throwable) { off }
    }
}
