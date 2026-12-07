package com.nishant.jarvis

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

/*
 * v1.60 📅 FRIDAY Autopilot — official YouTube Data API v3 + Instagram API (Instagram Login, graph.instagram.com).
 * Pure Kotlin (JVM-tested in V160AutopilotTest); the Android side (sign-in, service, UI) is V160AutopilotAndroid.kt.
 *
 * It EXTENDS the v1.29 Post Scheduler (PostItem / PostStore / PostScheduler): same queue, same alarms, same screen.
 * When an account is connected the post goes through the official API; when it isn't, the old share + 1-tap path still works.
 * Tokens are never logged; the Instagram token goes only to Meta (graph.instagram.com, rupload.facebook.com).
 */

/** The tiny HTTP surface the uploaders need (a real HttpURLConnection client on the phone, a scripted fake in tests). */
object SocialHttp {
    sealed class Body {
        class Bytes(val bytes: ByteArray, val type: String) : Body()
        class FilePart(val file: File, val start: Long, val length: Long, val type: String) : Body()
        class Multipart(val fields: Map<String, String>, val fileField: String, val file: File, val fileName: String, val type: String) : Body() {
            val boundary = "----jarvis" + Integer.toHexString(file.name.hashCode()) + file.length()
        }
    }
    data class Req(val method: String, val url: String, val headers: Map<String, String> = emptyMap(), val body: Body? = null) {
        /** Safe to print: no token, no query secret. */
        override fun toString() = "$method ${url.replace(Regex("access_token=[^&]+"), "access_token=***")}"
    }
    data class Resp(val code: Int, val headers: Map<String, String>, val body: String) {
        fun header(n: String) = headers.entries.firstOrNull { it.key.equals(n, true) }?.value
        fun json(): JSONObject = try { JSONObject(body) } catch (_: Exception) { JSONObject() }
    }
    fun interface Client { @Throws(IOException::class) fun send(req: Req): Resp }
    fun interface Sleeper { fun sleep(ms: Long) }
    open class Failure(val line: String, val code: Int = 0, val retryable: Boolean = false, val needsLogin: Boolean = false) : Exception(line)
}

// =============================================================================== YouTube
object YtApi {
    const val SCOPE_UPLOAD = "https://www.googleapis.com/auth/youtube.upload"
    /** Manage scope: channel name (channels.list mine), privacy check after upload, and "schedule cancel" (keep it private). */
    const val SCOPE_MANAGE = "https://www.googleapis.com/auth/youtube"
    val SCOPES = listOf(SCOPE_UPLOAD, SCOPE_MANAGE)
    const val CAT_SCIENCE_TECH = "28"; const val CAT_EDUCATION = "27"
    const val CHUNK = 8L * 1024 * 1024          // multiple of 256 KB as YouTube asks
    const val MIN_SCHEDULE_MS = 15 * 60_000L    // closer than this → publish now

    data class Meta(val title: String, val description: String, val tags: List<String>, val categoryId: String, val privacy: String, val publishAt: Long?)
    data class Channel(val id: String, val title: String, val handle: String)
    data class Result(val videoId: String, val privacy: String, val publishAt: String, val uploadStatus: String, val forcedPrivate: Boolean)

    fun rfc3339(ms: Long): String = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }.format(ms)

    /** Title ≤100 chars (no < >), #Shorts for vertical < 60 s, description ≤5000 bytes, tags ≤500 chars total; private+publishAt when the time is ≥15 min away. */
    fun meta(title: String, description: String, hashtags: List<String>, at: Long, now: Long, shorts: Boolean, category: String = CAT_SCIENCE_TECH): Meta {
        var t = title.replace(Regex("[<>]"), "").replace(Regex("\\s+"), " ").trim().ifBlank { "New video" }
        if (shorts && !Regex("(?i)#shorts\\b").containsMatchIn(t + " " + description)) t = if (t.length <= 92) "$t #Shorts" else t
        t = t.take(100)
        var d = description.replace(Regex("[<>]"), "").trim()
        if (shorts && !Regex("(?i)#shorts\\b").containsMatchIn(t + " " + d)) d = (d + "\n\n#Shorts").trim()
        while (d.toByteArray().size > 5000) d = d.dropLast(50)
        val tags = ArrayList<String>(); var len = 0
        for (h in hashtags.map { it.trim().removePrefix("#").replace(Regex("[,<>\"]"), "") }.filter { it.isNotBlank() }.distinct()) {
            val add = h.length + (if (h.contains(' ')) 2 else 0) + (if (tags.isEmpty()) 0 else 1)
            if (len + add > 500) break; tags += h; len += add
        }
        val scheduled = at - now >= MIN_SCHEDULE_MS
        return Meta(t, d, tags, category, if (scheduled) "private" else "public", if (scheduled) at else null)
    }
    fun metaJson(m: Meta): JSONObject = JSONObject()
        .put("snippet", JSONObject().put("title", m.title).put("description", m.description).put("tags", JSONArray(m.tags)).put("categoryId", m.categoryId))
        .put("status", JSONObject().put("privacyStatus", m.privacy).put("selfDeclaredMadeForKids", false).apply { m.publishAt?.let { put("publishAt", rfc3339(it)) } })

    private fun auth(token: String) = mapOf("Authorization" to "Bearer $token")
    fun initReq(token: String, m: Meta, size: Long, mime: String) = SocialHttp.Req("POST",
        "https://www.googleapis.com/upload/youtube/v3/videos?uploadType=resumable&part=snippet,status",
        auth(token) + mapOf("X-Upload-Content-Length" to size.toString(), "X-Upload-Content-Type" to mime),
        SocialHttp.Body.Bytes(metaJson(m).toString().toByteArray(), "application/json; charset=UTF-8"))
    fun chunkReq(session: String, token: String, file: File, start: Long, total: Long, mime: String): SocialHttp.Req {
        val len = minOf(CHUNK, total - start)
        return SocialHttp.Req("PUT", session, auth(token) + mapOf("Content-Range" to "bytes $start-${start + len - 1}/$total"), SocialHttp.Body.FilePart(file, start, len, mime))
    }
    fun statusReq(session: String, token: String, total: Long) = SocialHttp.Req("PUT", session, auth(token) + mapOf("Content-Range" to "bytes */$total"), SocialHttp.Body.Bytes(ByteArray(0), "application/octet-stream"))
    /** 308's "Range: bytes=0-N" → next byte to send. No Range = nothing stored yet. */
    fun nextOffset(r: SocialHttp.Resp): Long = r.header("Range")?.let { Regex("bytes=0-(\\d+)").find(it)?.groupValues?.get(1)?.toLongOrNull()?.plus(1) } ?: 0L

    fun channelsReq(token: String) = SocialHttp.Req("GET", "https://www.googleapis.com/youtube/v3/channels?part=snippet&mine=true", auth(token))
    fun parseChannel(body: String): Channel? = try {
        val it0 = JSONObject(body).optJSONArray("items")?.optJSONObject(0) ?: null
        it0?.let { Channel(it.optString("id"), it.optJSONObject("snippet")?.optString("title").orEmpty(), it.optJSONObject("snippet")?.optString("customUrl").orEmpty()) }
    } catch (_: Exception) { null }
    fun videoStatusReq(token: String, id: String) = SocialHttp.Req("GET", "https://www.googleapis.com/youtube/v3/videos?part=status&id=$id", auth(token))
    fun parseVideoStatus(body: String): Pair<String, String>? = try {
        JSONObject(body).optJSONArray("items")?.optJSONObject(0)?.optJSONObject("status")?.let { it.optString("privacyStatus") to it.optString("publishAt") }
    } catch (_: Exception) { null }
    /** "schedule cancel": keep the uploaded video private, drop publishAt. */
    fun keepPrivateReq(token: String, id: String) = SocialHttp.Req("PUT", "https://www.googleapis.com/youtube/v3/videos?part=status", auth(token),
        SocialHttp.Body.Bytes(JSONObject().put("id", id).put("status", JSONObject().put("privacyStatus", "private").put("selfDeclaredMadeForKids", false)).toString().toByteArray(), "application/json; charset=UTF-8"))

    /** YouTube locks uploads from unverified API projects to private: we asked public/scheduled and got private without a schedule. */
    fun forcedPrivate(asked: Meta, status: JSONObject?): Boolean {
        val got = status?.optString("privacyStatus").orEmpty(); val pa = status?.optString("publishAt").orEmpty()
        return when {
            asked.privacy == "public" -> got == "private"
            asked.publishAt != null -> got == "private" && pa.isBlank()
            else -> false
        }
    }
    const val FORCED_PRIVATE_LINE = "YouTube ne video private rakhi hai — ye unka rule hai naye (unverified) apps ke liye. YT Studio mein video kholo → Visibility → Public, ek tap."

    fun reason(body: String): String = try { JSONObject(body).optJSONObject("error")?.optJSONArray("errors")?.optJSONObject(0)?.optString("reason").orEmpty() } catch (_: Exception) { "" }
    fun failure(r: SocialHttp.Resp): SocialHttp.Failure {
        val why = reason(r.body)
        return when {
            r.code == 401 -> SocialHttp.Failure("YouTube login expire ho gaya — Studio › 📅 Autopilot mein YouTube dobara connect karo.", 401, needsLogin = true)
            why == "quotaExceeded" -> SocialHttp.Failure("Aaj ka YouTube API quota khatam (Google ki free limit) — kal apne aap try karungi.", 403, retryable = false)
            why == "uploadLimitExceeded" -> SocialHttp.Failure("YouTube ne aaj ke liye aur uploads rok diye (channel ki daily limit). Kal try karo.", 403)
            why == "youtubeSignupRequired" -> SocialHttp.Failure("Is Google account pe YouTube channel nahi bana — pehle YouTube app mein channel banao.", 403)
            why == "invalidPublishAt" -> SocialHttp.Failure("Schedule ka time galat hai (past ya bahut paas) — time badlo.", 400)
            r.code == 403 -> SocialHttp.Failure("YouTube ne permission nahi di — connect karte waqt 'manage/upload' wale box tick karo.", 403, needsLogin = true)
            r.code >= 500 || r.code == 429 -> SocialHttp.Failure("YouTube abhi busy hai — thodi der mein phir try karungi.", r.code, retryable = true)
            else -> SocialHttp.Failure("YouTube upload nahi hua (${r.code}${if (why.isNotBlank()) ", $why" else ""}).", r.code)
        }
    }

    /**
     * Resumable upload with resume: init → 8 MB chunks; a dropped connection or 5xx asks YouTube how much it has and continues from there.
     * [token] is asked again (force=true) after a 401; [session] restores an interrupted upload (saved by [onSession]).
     */
    class Uploader(private val http: SocialHttp.Client, private val sleeper: SocialHttp.Sleeper = SocialHttp.Sleeper { Thread.sleep(it) }, private val maxRetries: Int = 6) {
        fun upload(file: File, mime: String, m: Meta, token: (Boolean) -> String, session: String? = null, onSession: (String) -> Unit = {},
                   progress: (Long, Long) -> Unit = { _, _ -> }): Result {
            val total = file.length(); require(total > 0) { "khaali video" }
            var tok = token(false); var refreshed = false
            var tries = 0
            fun backoff() { tries++; if (tries > maxRetries) throw SocialHttp.Failure("Net baar baar toot raha hai — upload ruka hai, net aate hi wahin se aage badhega.", 0, retryable = true); sleeper.sleep(minOf(60_000L, 1000L shl minOf(tries, 6))) }
            var uri = session
            while (uri == null) {
                val r = try { http.send(initReq(tok, m, total, mime)) } catch (e: IOException) { backoff(); continue }
                when {
                    r.code == 200 || r.code == 201 -> { uri = r.header("Location") ?: throw SocialHttp.Failure("YouTube ne upload ka link nahi diya.", r.code); onSession(uri) }
                    r.code == 401 && !refreshed -> { tok = token(true); refreshed = true }
                    r.code >= 500 || r.code == 429 -> backoff()
                    else -> throw failure(r)
                }
            }
            var offset = if (session != null) -1L else 0L
            while (true) {
                if (offset < 0) {   // ask where we are
                    val r = try { http.send(statusReq(uri, tok, total)) } catch (e: IOException) { backoff(); continue }
                    when {
                        r.code == 200 || r.code == 201 -> return done(r, m)
                        r.code == 308 -> offset = nextOffset(r)
                        r.code == 401 && !refreshed -> { tok = token(true); refreshed = true }
                        r.code == 404 || r.code == 410 -> throw SocialHttp.Failure("Purana upload expire ho gaya — dobara shuru karungi.", r.code, retryable = true)
                        r.code >= 500 -> backoff()
                        else -> throw failure(r)
                    }
                    continue
                }
                val r = try { http.send(chunkReq(uri, tok, file, offset, total, mime)) } catch (e: IOException) { backoff(); offset = -1; continue }
                when {
                    r.code == 200 || r.code == 201 -> { progress(total, total); return done(r, m) }
                    r.code == 308 -> { offset = nextOffset(r); progress(offset, total); tries = 0 }
                    r.code == 401 && !refreshed -> { tok = token(true); refreshed = true; offset = -1 }
                    r.code >= 500 || r.code == 429 -> { backoff(); offset = -1 }
                    else -> throw failure(r)
                }
            }
        }
        private fun done(r: SocialHttp.Resp, m: Meta): Result {
            val o = r.json(); val st = o.optJSONObject("status")
            return Result(o.optString("id"), st?.optString("privacyStatus").orEmpty(), st?.optString("publishAt").orEmpty(), st?.optString("uploadStatus").orEmpty(), forcedPrivate(m, st))
        }
    }
}

// =============================================================================== Instagram
object IgApi {
    const val VERSION = "v26.0"   // the latest version on Meta's content-publishing page (read Nov 2, 2026)
    const val GRAPH = "https://graph.instagram.com"
    const val RUPLOAD = "https://rupload.facebook.com/ig-api-upload"
    /** Hosts the token may ever be sent to (Meta's own). */
    val TOKEN_HOSTS = setOf("graph.instagram.com", "graph.facebook.com", "rupload.facebook.com")
    /** v1.60.1: Unified-login system-user tokens (EAA…) live on the Facebook Graph host. */
    const val FB_GRAPH = "https://graph.facebook.com"
    fun graph(kind: String) = if (kind == IgKind.SUAT) FB_GRAPH else GRAPH
    const val TOKEN_LIFE_MS = 60L * 86_400_000L

    data class Account(val userId: String, val username: String, val type: String)
    data class Result(val mediaId: String, val route: String)

    private fun bearer(t: String) = mapOf("Authorization" to "Bearer $t")
    private fun json(o: JSONObject) = SocialHttp.Body.Bytes(o.toString().toByteArray(), "application/json")

    fun meReq(token: String) = SocialHttp.Req("GET", "$GRAPH/$VERSION/me?fields=user_id,username,account_type", bearer(token))
    /** Meta's docs show both a flat object and {"data":[{…}]}. */
    fun parseMe(body: String): Account? = try {
        val o0 = JSONObject(body); val o = o0.optJSONArray("data")?.optJSONObject(0) ?: o0
        val id = o.optString("user_id").ifBlank { o.optString("id") }
        if (id.isBlank() || o.optString("username").isBlank()) null else Account(id, o.optString("username"), o.optString("account_type"))
    } catch (_: Exception) { null }
    /** Docs: GET /refresh_access_token?grant_type=ig_refresh_token&access_token=… (token ≥24 h old, not expired) → 60 more days. */
    fun refreshReq(token: String) = SocialHttp.Req("GET", "$GRAPH/refresh_access_token?grant_type=ig_refresh_token&access_token=" + java.net.URLEncoder.encode(token, "UTF-8"))
    fun parseRefresh(body: String, now: Long): Pair<String, Long>? = try {
        val o = JSONObject(body); val t = o.optString("access_token"); val s = o.optLong("expires_in")
        if (t.isBlank() || s <= 0) null else t to (now + s * 1000)
    } catch (_: Exception) { null }

    fun containerReq(userId: String, token: String, params: JSONObject, base: String = GRAPH) = SocialHttp.Req("POST", "$base/$VERSION/$userId/media", bearer(token), json(params))
    fun reelParams(caption: String, videoUrl: String?) = JSONObject().put("media_type", "REELS").put("caption", caption).put("share_to_feed", true)
        .apply { if (videoUrl == null) put("upload_type", "resumable") else put("video_url", videoUrl) }
    fun imageParams(caption: String?, imageUrl: String, carouselItem: Boolean) = JSONObject().put("image_url", imageUrl)
        .apply { if (carouselItem) put("is_carousel_item", true) else put("caption", caption.orEmpty()) }
    fun carouselParams(caption: String, children: List<String>) = JSONObject().put("media_type", "CAROUSEL").put("caption", caption).put("children", children.joinToString(","))
    fun ruploadReq(uri: String, token: String, file: File) = SocialHttp.Req("POST", uri,
        mapOf("Authorization" to "OAuth $token", "offset" to "0", "file_size" to file.length().toString()), SocialHttp.Body.FilePart(file, 0, file.length(), "application/octet-stream"))
    fun statusReq(containerId: String, token: String, base: String = GRAPH) = SocialHttp.Req("GET", "$base/$VERSION/$containerId?fields=status_code,status", bearer(token))
    fun publishReq(userId: String, token: String, creationId: String, base: String = GRAPH) = SocialHttp.Req("POST", "$base/$VERSION/$userId/media_publish", bearer(token), json(JSONObject().put("creation_id", creationId)))
    fun limitReq(userId: String, token: String, base: String = GRAPH) = SocialHttp.Req("GET", "$base/$VERSION/$userId/content_publishing_limit?fields=quota_usage,config", bearer(token))
    /** (used, total) in the last 24 h — the total is Meta's own config.quota_total (v1.60.1: no hard-coded fallback; no total = no check). */
    fun parseLimit(body: String): Pair<Int, Int>? = try {
        val d = JSONObject(body).optJSONArray("data")?.optJSONObject(0) ?: return null
        val total = d.optJSONObject("config")?.optInt("quota_total") ?: 0
        if (total <= 0) null else d.optInt("quota_usage") to total
    } catch (_: Exception) { null }

    fun failure(r: SocialHttp.Resp, kind: String = IgKind.IG): SocialHttp.Failure {
        val e = r.json().optJSONObject("error"); val code = e?.optInt("code") ?: 0; val sub = e?.optInt("error_subcode") ?: 0
        val msg = (e?.optString("error_user_msg")?.ifBlank { null } ?: e?.optString("message").orEmpty()).take(120)
        return when {
            (code == 190 || r.code == 401) && kind == IgKind.SUAT -> SocialHttp.Failure(IgUnified.DEAD_LINE, 190, needsLogin = true)
            code == 190 || r.code == 401 -> SocialHttp.Failure("Insta token expire/galat hai — Studio › 📅 Autopilot mein naya token daalo.", 190, needsLogin = true)
            code == 4 || code == 17 || code == 32 || code == 613 || sub == 2207042 -> SocialHttp.Failure("Instagram ki posting limit (24 ghante) puri — thodi der baad try karungi.", code, retryable = true)
            code == 10 || code == 200 || code == 3 -> SocialHttp.Failure("Insta permission nahi mili — Meta app mein token dobara 'Generate' karo (content publish permission ke saath).", code, needsLogin = true)
            sub == 2207026 || sub == 2207023 -> SocialHttp.Failure("Video Insta ko pasand nahi aayi (MP4 H.264, 9:16, 3–90 sec chahiye).", code)
            sub == 2207052 || sub == 2207003 || sub == 2207020 -> SocialHttp.Failure("Instagram file utha nahi paya — phir try karungi.", code, retryable = true)
            r.code >= 500 -> SocialHttp.Failure("Instagram abhi busy hai — thodi der mein phir try.", r.code, retryable = true)
            else -> SocialHttp.Failure("Insta post nahi hua" + if (msg.isNotBlank()) ": $msg" else ".", r.code)
        }
    }

    /** A temporary public link for a file (Meta fetches image_url / video_url from a public server). Implemented on the phone by [TempHost]. */
    fun interface Hoster { fun host(file: File, mime: String): String }

    class Publisher(private val http: SocialHttp.Client, private val hoster: Hoster, private val sleeper: SocialHttp.Sleeper = SocialHttp.Sleeper { Thread.sleep(it) },
                    private val pollMs: Long = 5000, private val maxPolls: Int = 72, private val kind: String = IgKind.IG) {
        private val base = graph(kind)
        private fun ok(r: SocialHttp.Resp): JSONObject { if (r.code !in 200..299 || r.json().has("error")) throw failure(r, kind); return r.json() }
        private fun send(req: SocialHttp.Req): SocialHttp.Resp {
            val host = Regex("^https://([^/]+)/").find(req.url)?.groupValues?.get(1).orEmpty()
            require(host in TOKEN_HOSTS) { "token sirf Meta ko jaata hai" }
            return try { http.send(req) } catch (e: IOException) { throw SocialHttp.Failure("Net toot gaya — net aate hi phir try karungi.", 0, retryable = true) }
        }

        /** Container status until FINISHED (ERROR/EXPIRED fail). */
        fun waitReady(id: String, token: String) {
            repeat(maxPolls) {
                val o = ok(send(statusReq(id, token, base)))
                when (o.optString("status_code")) {
                    "FINISHED", "PUBLISHED" -> return
                    "ERROR" -> throw SocialHttp.Failure("Instagram ne video process nahi ki" + o.optString("status").takeIf { it.isNotBlank() }?.let { " ($it)" }.orEmpty() + ".", 0)
                    "EXPIRED" -> throw SocialHttp.Failure("Insta container expire ho gaya — phir try karungi.", 0, retryable = true)
                }
                sleeper.sleep(pollMs)
            }
            throw SocialHttp.Failure("Instagram video process karne mein bahut der laga raha — thodi der baad phir try.", 0, retryable = true)
        }
        private fun publish(userId: String, token: String, creation: String): String = ok(send(publishReq(userId, token, creation, base))).optString("id")
        fun checkQuota(userId: String, token: String) {
            val l = try { parseLimit(send(limitReq(userId, token, base)).body) } catch (_: Exception) { null } ?: return
            if (l.first >= l.second) throw SocialHttp.Failure("Aaj Insta ki API posting limit (${l.second}) puri ho gayi — kal post hoga.", 4, retryable = true)
        }

        /** Reel: resumable upload first (no third party); if Meta refuses it for Instagram-Login apps, a temporary public link + video_url. */
        fun reel(acc: Account, token: String, file: File, caption: String): Result {
            checkQuota(acc.userId, token)
            if (kind == IgKind.SUAT) return reelResumableOnly(acc, token, file, caption)
            val viaResumable: String? = try {
                val c = send(containerReq(acc.userId, token, reelParams(caption, null)))
                val o = c.json(); val id = o.optString("id"); val uri = o.optString("uri").ifBlank { "$RUPLOAD/$VERSION/$id" }
                if (c.code !in 200..299 || id.isBlank()) null else {
                    val u = send(ruploadReq(uri, token, file))
                    if (u.code in 200..299 && u.json().optBoolean("success", true)) id else null
                }
            } catch (e: SocialHttp.Failure) { if (e.needsLogin) throw e; null }
            if (viaResumable != null) { waitReady(viaResumable, token); return Result(publish(acc.userId, token, viaResumable), "resumable") }
            val url = hoster.host(file, "video/mp4")
            val id = ok(send(containerReq(acc.userId, token, reelParams(caption, url)))).optString("id")
            waitReady(id, token)
            return Result(publish(acc.userId, token, id), "video_url")
        }
        /**
         * v1.60.1 Unified login (system-user token): resumable upload is allowed, so the video goes phone → rupload.facebook.com only.
         * Never a temporary public link for video with this token; a refusal is shown as Meta's error.
         */
        private fun reelResumableOnly(acc: Account, token: String, file: File, caption: String): Result {
            val o = ok(send(containerReq(acc.userId, token, reelParams(caption, null), base)))
            val id = o.optString("id").ifBlank { throw SocialHttp.Failure("Instagram ne upload container nahi diya — phir try karungi.", 0, retryable = true) }
            val uri = IgUnified.ruploadUri(o.optString("uri"), id)
            val u = send(ruploadReq(uri, token, file))
            if (u.code !in 200..299 || u.json().has("error")) throw failure(u, kind)
            if (!u.json().optBoolean("success", true)) throw SocialHttp.Failure("Video Instagram tak upload nahi hui — phir try karungi.", 0, retryable = true)
            waitReady(id, token)
            return Result(publish(acc.userId, token, id), "resumable")
        }
        fun image(acc: Account, token: String, jpeg: File, caption: String): Result {
            checkQuota(acc.userId, token)
            val id = ok(send(containerReq(acc.userId, token, imageParams(caption, hoster.host(jpeg, "image/jpeg"), false), base))).optString("id")
            waitReady(id, token)
            return Result(publish(acc.userId, token, id), "image_url")
        }
        fun carousel(acc: Account, token: String, jpegs: List<File>, caption: String): Result {
            require(jpegs.size in 2..10) { "carousel mein 2–10 photos" }
            checkQuota(acc.userId, token)
            val kids = jpegs.map { f -> ok(send(containerReq(acc.userId, token, imageParams(null, hoster.host(f, "image/jpeg"), true), base))).optString("id") }
            kids.forEach { waitReady(it, token) }
            val parent = ok(send(containerReq(acc.userId, token, carouselParams(caption, kids), base))).optString("id")
            waitReady(parent, token)
            return Result(publish(acc.userId, token, parent), "carousel")
        }
    }
}

/** Free, keyless temporary file hosts (Meta needs a public URL for image_url / video_url). Tried in order; the token never goes here. */
object TempHost {
    data class Host(val name: String, val url: String, val maxBytes: Long, val fields: Map<String, String>, val fileField: String)
    val HOSTS = listOf(
        Host("litterbox", "https://litterbox.catbox.moe/resources/internals/api.php", 1000L * 1024 * 1024, mapOf("reqtype" to "fileupload", "time" to "1h"), "fileToUpload"),
        Host("uguu", "https://uguu.se/upload", 128L * 1024 * 1024, emptyMap(), "files[]"),
        Host("tmpfiles", "https://tmpfiles.org/api/v1/upload", 100L * 1024 * 1024, emptyMap(), "file"))
    fun req(h: Host, file: File, mime: String) = SocialHttp.Req("POST", h.url, mapOf("User-Agent" to "Friday/1.60.1 (Android)"),
        SocialHttp.Body.Multipart(h.fields, h.fileField, file, "jarvis_" + file.length() + (if (mime.startsWith("image")) ".jpg" else ".mp4"), mime))
    /** Direct-download https URL from each host's answer, else null. */
    fun parse(h: Host, body: String): String? = when (h.name) {
        "litterbox" -> body.trim().takeIf { it.startsWith("https://") && !it.contains(' ') }
        "uguu" -> try { JSONObject(body).optJSONArray("files")?.optJSONObject(0)?.optString("url")?.takeIf { it.startsWith("https://") } } catch (_: Exception) { null }
        "tmpfiles" -> try { JSONObject(body).optJSONObject("data")?.optString("url")?.replaceFirst(Regex("^https?://tmpfiles\\.org/"), "https://tmpfiles.org/dl/") } catch (_: Exception) { null }
        else -> null
    }
    fun hoster(http: SocialHttp.Client) = IgApi.Hoster { file, mime ->
        for (h in HOSTS) {
            if (file.length() > h.maxBytes) continue
            val u = try { val r = http.send(req(h, file, mime)); if (r.code in 200..299) parse(h, r.body) else null } catch (_: IOException) { null }
            if (u != null) return@Hoster u
        }
        throw SocialHttp.Failure("Photo/video ke liye temporary link nahi bana (free hosts busy) — thodi der baad phir try karungi.", 0, retryable = true)
    }
}

/** Instagram token life: dashboard tokens are long-lived (60 days). Refresh once it is ≥24 h old and within 10 days of expiry. */
object IgTokenPolicy {
    const val DAY = 86_400_000L
    fun refreshDue(savedAt: Long, expiresAt: Long, now: Long): Boolean = now - savedAt >= DAY && now >= expiresAt - 10 * DAY && now < expiresAt
    fun expired(expiresAt: Long, now: Long) = expiresAt in 1..now
    /** Days left, for the one status line. */
    fun daysLeft(expiresAt: Long, now: Long): Int = if (expiresAt <= 0) 60 else ((expiresAt - now) / DAY).toInt().coerceAtLeast(0)
}

/** What happens per platform for one queued item. */
object AutopilotRoute {
    const val API = "api"; const val SHARE = "share"
    data class Plan(val ytUploadNow: Boolean, val ytPublishAt: Long?, val igAtTime: Boolean, val needsConfirm: Boolean, val routes: Map<String, String>)
    /**
     * YouTube connected → upload right away with publishAt (YouTube schedules server-side); ≤15 min away → public now.
     * Instagram connected → our alarm posts it at the time (no server-side schedule in the API). Not connected → the old share + 1-tap path.
     * The first public post of every item asks once unless he turned on "Bina pooche post karo".
     */
    fun plan(item: PostItem, ytConnected: Boolean, igConnected: Boolean, autoPost: Boolean, now: Long): Plan {
        val routes = item.platforms.associateWith { p -> if ((p == PostPlatform.YT && ytConnected && item.media == PostMedia.VIDEO) || (p == PostPlatform.IG && igConnected)) API else SHARE }
        val anyApi = routes.values.any { it == API }
        val yt = routes[PostPlatform.YT] == API
        return Plan(yt, if (yt && item.at - now >= YtApi.MIN_SCHEDULE_MS) item.at else null, routes[PostPlatform.IG] == API, anyApi && !autoPost && !item.confirmed, routes)
    }
    /** The confirm line: title + time + platforms. */
    fun confirmLine(item: PostItem, now: Long): String =
        "Post karun? “${item.title.ifBlank { item.videoName }.take(70)}” · ${PostTime.label(item.at, now)} · " + item.platforms.joinToString(" + ") { if (it == PostPlatform.YT) "YouTube" else "Instagram" }
}

object PostMedia { const val VIDEO = "video"; const val IMAGE = "image"; const val CAROUSEL = "carousel" }

/** "Best time" — a suggestion from his own channel feed (upload hour vs views), else 7–9 PM IST. */
object BestTime {
    val IST: TimeZone = TimeZone.getTimeZone("Asia/Kolkata")
    data class Pick(val hour: Int, val minute: Int, val why: String)
    fun pick(uploads: List<StudioRss.Upload>, tz: TimeZone = IST): Pick {
        val byHour = uploads.filter { it.views > 0 && it.published > 0 }.groupBy { Calendar.getInstance(tz).apply { timeInMillis = it.published }.get(Calendar.HOUR_OF_DAY) }
            .filter { it.value.size >= 2 }
            .mapValues { (_, l) -> l.map { it.views }.sorted()[l.size / 2] }
        val best = byHour.maxByOrNull { it.value }
        return if (best != null && byHour.size >= 2) Pick(best.key, 0, "suggestion: tumhari ${best.key.toHourLabel()} wali videos sabse zyada chali")
        else Pick(19, 30, "suggestion: shaam 7–9 baje (India mein sabse active time)")
    }
    private fun Int.toHourLabel() = when { this == 0 -> "raat 12 baje"; this < 12 -> "subah $this baje"; this == 12 -> "dopahar 12 baje"; this < 17 -> "dopahar ${this - 12} baje"; this < 20 -> "shaam ${this - 12} baje"; else -> "raat ${this - 12} baje" }
    /** Next occurrence at least 30 min away. */
    fun next(p: Pick, now: Long, tz: TimeZone = IST): Long {
        val c = Calendar.getInstance(tz).apply { timeInMillis = now; set(Calendar.HOUR_OF_DAY, p.hour); set(Calendar.MINUTE, p.minute); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0) }
        if (c.timeInMillis < now + 30 * 60_000L) c.add(Calendar.DAY_OF_MONTH, 1)
        return c.timeInMillis
    }
}

/** Autopilot voice phrases (FRIDAY). "abhi" posts now; "schedule cancel kar" cancels the next one. */
object AutopilotVoice {
    private val MEDIA = "(?:video|vdo|vidio|reel|reels|short|shorts|clip|photo|pic|post|carousel)"
    private val PLAT = "(?:youtube|you tube|yt|insta|instagram|insta gram|reels?|shorts)"
    fun isQueueAsk(t: String) = Regex("\\b(?:auto ?pilot|autopilot)\\b.*\\b(?:kya|kaun|kitne|dikha|dikhao|batao|list)\\b.*\\b(?:schedule|scheduled|queue|post)").containsMatchIn(t) ||
        Regex("\\b(?:auto ?pilot|autopilot) (?:queue|schedule|list)\\b").containsMatchIn(t) ||
        Regex("\\b(?:kya kya|kaun kaun si|kitni) (?:post|posts|video|videos|reel|reels) schedule(?:d)? (?:hai|hain|he)\\b").containsMatchIn(t)
    fun isCancel(t: String) = Regex("\\b(?:schedule|scheduled|post|upload|autopilot|auto pilot)\\b.{0,30}\\b(?:cancel|hata|hatao|hata do|rok|roko|rok do|band kar|mat karo|mat kar|delete)\\b").containsMatchIn(t) ||
        Regex("\\b(?:cancel|hata|hatao|rok|roko)\\b.{0,20}\\b(?:schedule|scheduled post|post schedule|autopilot)\\b").containsMatchIn(t)
    /** "is video ko kal 7 baje YouTube aur Insta pe daal do", "ye reel abhi insta pe post kar", "upload kar do kal subah". */
    fun isPost(t: String): Boolean {
        val verb = Regex("\\b(?:daal|dal|daalo|dalo|daal do|dal do|post|upload|publish|chadha|chadhao|laga do|share)\\b").containsMatchIn(t)
        if (!verb) return false
        if (Regex("\\b(?:gaana|gana|song|music|status|whatsapp|story|stories|wallpaper|website|site|github|repo|playlist|comment|caption|captions|hashtags?|titles?|description|script|hook|likh|likho|likhna|idea|ideas)\\b").containsMatchIn(t)) return false
        val plat = Regex("\\b$PLAT\\b").containsMatchIn(t); val media = Regex("\\b$MEDIA\\b").containsMatchIn(t)
        val time = Regex("\\b(?:abhi|kal|aaj|parso|baje|bje|am|pm|subah|shaam|sham|raat|\\d{1,2}:\\d{2}|minute|ghante|schedule)\\b").containsMatchIn(t)
        return (plat && (media || time)) || (media && time && Regex("\\b(?:post|upload|schedule)\\b").containsMatchIn(t))
    }
    fun isNow(t: String) = Regex("\\b(?:abhi|turant|now|right now|isi waqt)\\b").containsMatchIn(t) && !Regex("\\b(?:baje|bje|am|pm|kal|parso|\\d{1,2}:\\d{2})\\b").containsMatchIn(t)
}
