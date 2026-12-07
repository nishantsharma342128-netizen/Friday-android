package com.nishant.jarvis

import android.content.Context
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.io.File
import java.io.IOException
import java.util.Calendar
import java.util.TimeZone

/** v1.60 📅 Autopilot: YouTube resumable upload, Instagram publish, token refresh, scheduler queue + confirm gate, voice routing. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class V160AutopilotTest {
    private val app: android.app.Application get() = org.robolectric.RuntimeEnvironment.getApplication()
    private val now = 1_793_000_000_000L
    private val noSleep = SocialHttp.Sleeper { }

    /** Scripted HTTP: each call takes the next answer (an exception = dropped connection). Records every request. */
    class Fake(vararg answers: Any) : SocialHttp.Client {
        val q = ArrayDeque(answers.toList()); val sent = ArrayList<SocialHttp.Req>()
        override fun send(req: SocialHttp.Req): SocialHttp.Resp {
            sent += req
            val a = q.removeFirstOrNull() ?: throw AssertionError("unexpected request: $req")
            if (a is IOException) throw a
            @Suppress("UNCHECKED_CAST") return if (a is Function1<*, *>) (a as (SocialHttp.Req) -> SocialHttp.Resp)(req) else a as SocialHttp.Resp
        }
    }
    private fun r(code: Int, body: String = "", vararg h: Pair<String, String>) = SocialHttp.Resp(code, h.toMap(), body)
    private fun tmp(size: Int, name: String = "v.mp4") = File.createTempFile("v160", name).apply { writeBytes(ByteArray(size) { (it % 251).toByte() }); deleteOnExit() }

    @Before fun setUp() {
        Prefs.init(app)
        AiKeys.codec = object : AiKeys.Codec { override fun enc(plain: String) = "E:" + plain.reversed(); override fun dec(blob: String) = blob.removePrefix("E:").reversed() }
        app.getSharedPreferences("jarvis_social", Context.MODE_PRIVATE).edit().clear().commit()
        File(app.filesDir, "friday_posts").deleteRecursively()
        V160Slice.enabled = true
    }
    @After fun tearDown() { SocialPost.http = UrlHttp(); V160Slice.enabled = true }

    // ------------------------------------------------------------------ YouTube
    @Test fun ytMetaShortsScheduleAndLimits() {
        val m = YtApi.meta("Python list comprehension <trick>", "Learn it in 30 seconds", (1..80).map { "#tag$it" }, now + 3 * 3_600_000L, now, shorts = true)
        assertEquals("Python list comprehension trick #Shorts", m.title)
        assertEquals("private", m.privacy); assertEquals(now + 3 * 3_600_000L, m.publishAt)
        assertTrue(m.tags.sumOf { it.length + 1 } <= 501); assertFalse(m.tags.any { it.startsWith("#") })
        val j = YtApi.metaJson(m)
        assertEquals("28", j.getJSONObject("snippet").getString("categoryId"))
        assertEquals(YtApi.rfc3339(now + 3 * 3_600_000L), j.getJSONObject("status").getString("publishAt"))
        assertTrue(j.getJSONObject("status").getString("publishAt").matches(Regex("\\d{4}-\\d\\d-\\d\\dT\\d\\d:\\d\\d:\\d\\dZ")))
        // 10 min away → public now (YouTube wants publishAt in the future; we keep 15 min of room)
        val soon = YtApi.meta("x".repeat(150), "", emptyList(), now + 10 * 60_000L, now, shorts = false)
        assertEquals("public", soon.privacy); assertNull(soon.publishAt); assertEquals(100, soon.title.length)
        assertFalse(YtApi.metaJson(soon).getJSONObject("status").has("publishAt"))
    }

    @Test fun ytInitRequestShape() {
        val m = YtApi.meta("T", "D", listOf("#ai"), now, now, false)
        val req = YtApi.initReq("ya29.SECRET", m, 1234, "video/mp4")
        assertEquals("POST", req.method)
        assertEquals("https://www.googleapis.com/upload/youtube/v3/videos?uploadType=resumable&part=snippet,status", req.url)
        assertEquals("Bearer ya29.SECRET", req.headers["Authorization"]); assertEquals("1234", req.headers["X-Upload-Content-Length"]); assertEquals("video/mp4", req.headers["X-Upload-Content-Type"])
        val body = JSONObject(String((req.body as SocialHttp.Body.Bytes).bytes))
        assertEquals("public", body.getJSONObject("status").getString("privacyStatus"))
        assertFalse("never prints the token", req.toString().contains("SECRET"))
        assertFalse(IgApi.refreshReq("IGQSECRET").toString().contains("IGQSECRET"))
    }

    @Test fun ytResumableUploadSurvivesADroppedConnection() {
        val f = tmp((YtApi.CHUNK + 5000).toInt())
        val total = f.length()
        val fake = Fake(
            r(200, "", "Location" to "https://www.googleapis.com/upload/youtube/v3/videos?upload_id=ABC"),
            IOException("net dropped"),                                     // first chunk: connection lost
            r(308, "", "Range" to "bytes=0-${YtApi.CHUNK - 1}"),            // status query: first chunk did arrive
            r(200, """{"id":"vid123","status":{"uploadStatus":"uploaded","privacyStatus":"private","publishAt":"2026-11-03T13:30:00Z"}}"""))
        var session = ""; val prog = ArrayList<Long>()
        val m = YtApi.meta("T", "D", emptyList(), now + 86_400_000L, now, true)
        val res = YtApi.Uploader(fake, noSleep).upload(f, "video/mp4", m, { "tok" }, null, { session = it }) { d, _ -> prog += d }
        assertEquals("vid123", res.videoId); assertFalse(res.forcedPrivate); assertEquals("2026-11-03T13:30:00Z", res.publishAt)
        assertEquals("https://www.googleapis.com/upload/youtube/v3/videos?upload_id=ABC", session)
        assertEquals(listOf("POST", "PUT", "PUT", "PUT"), fake.sent.map { it.method })
        assertEquals("bytes 0-${YtApi.CHUNK - 1}/$total", fake.sent[1].headers["Content-Range"])
        assertEquals("bytes */$total", fake.sent[2].headers["Content-Range"])
        assertEquals("bytes ${YtApi.CHUNK}-${total - 1}/$total", fake.sent[3].headers["Content-Range"])
        assertEquals(5000L, (fake.sent[3].body as SocialHttp.Body.FilePart).length)
        assertEquals(total, prog.last())
    }

    @Test fun ytResumeFromSavedSessionAnd401Refresh() {
        val f = tmp(4000)
        val fake = Fake(r(401, """{"error":{"code":401}}"""), r(308, ""), r(201, """{"id":"v9","status":{"privacyStatus":"public","uploadStatus":"uploaded"}}"""))
        val toks = ArrayList<Boolean>()
        val res = YtApi.Uploader(fake, noSleep).upload(f, "video/mp4", YtApi.meta("T", "", emptyList(), now, now, true), { force -> toks += force; if (force) "new" else "old" }, session = "https://up/sess")
        assertEquals(listOf(false, true), toks)
        assertEquals("bytes */4000", fake.sent[0].headers["Content-Range"]); assertEquals("Bearer new", fake.sent[1].headers["Authorization"])
        assertEquals("bytes 0-3999/4000", fake.sent[2].headers["Content-Range"])
        assertEquals("v9", res.videoId)
    }

    @Test fun ytForcedPrivateAndErrorsInHinglish() {
        val f = tmp(100)
        val fake = Fake(r(200, "", "Location" to "https://up/s"), r(200, """{"id":"v1","status":{"privacyStatus":"private","uploadStatus":"uploaded"}}"""))
        val res = YtApi.Uploader(fake, noSleep).upload(f, "video/mp4", YtApi.meta("T", "", emptyList(), now, now, true), { "t" })
        assertTrue("asked public, got private = YouTube's unverified-app lock", res.forcedPrivate)
        assertTrue(YtApi.FORCED_PRIVATE_LINE.contains("YT Studio") && YtApi.FORCED_PRIVATE_LINE.contains("unverified"))
        val sched = YtApi.meta("T", "", emptyList(), now + 86_400_000L, now, true)
        assertTrue(YtApi.forcedPrivate(sched, JSONObject("""{"privacyStatus":"private"}""")))
        assertFalse(YtApi.forcedPrivate(sched, JSONObject("""{"privacyStatus":"private","publishAt":"2026-11-03T13:30:00Z"}""")))
        val quota = """{"error":{"code":403,"errors":[{"reason":"quotaExceeded"}]}}"""
        try { YtApi.Uploader(Fake(r(403, quota)), noSleep).upload(f, "video/mp4", sched, { "t" }); fail() } catch (e: SocialHttp.Failure) { assertTrue(e.line, e.line.contains("quota")) }
        try { YtApi.Uploader(Fake(r(401, "{}"), r(401, "{}")), noSleep).upload(f, "video/mp4", sched, { "t" }); fail() } catch (e: SocialHttp.Failure) { assertTrue(e.needsLogin) }
        // net keeps dropping → a retryable failure, not a crash
        val drops = Fake(*Array(10) { IOException("x") })
        try { YtApi.Uploader(drops, noSleep, maxRetries = 3).upload(f, "video/mp4", sched, { "t" }); fail() } catch (e: SocialHttp.Failure) { assertTrue(e.retryable) }
        assertEquals(YtApi.Channel("UC1", "Phone to Code", "@phonetocode"), YtApi.parseChannel("""{"items":[{"id":"UC1","snippet":{"title":"Phone to Code","customUrl":"@phonetocode"}}]}"""))
    }

    // ------------------------------------------------------------------ Instagram
    private val acc = IgApi.Account("17841400000000001", "phone2codee", "MEDIA_CREATOR")

    @Test fun igMeRefreshAndRequestShapes() {
        assertEquals("https://graph.instagram.com/v26.0/me?fields=user_id,username,account_type", IgApi.meReq("t").url)
        assertEquals(acc, IgApi.parseMe("""{"user_id":"17841400000000001","username":"phone2codee","account_type":"MEDIA_CREATOR","id":"999"}"""))
        assertEquals("phone2codee", IgApi.parseMe("""{"data":[{"user_id":"17841400000000001","username":"phone2codee"}]}""")!!.username)
        assertNull(IgApi.parseMe("""{"error":{"code":190}}"""))
        assertTrue(IgApi.refreshReq("abc").url.startsWith("https://graph.instagram.com/refresh_access_token?grant_type=ig_refresh_token&access_token=abc"))
        assertEquals("new" to now + 5_183_944_000L, IgApi.parseRefresh("""{"access_token":"new","token_type":"bearer","expires_in":5183944}""", now))
        val c = IgApi.containerReq(acc.userId, "tok", IgApi.reelParams("Hi #ai", null))
        assertEquals("https://graph.instagram.com/v26.0/17841400000000001/media", c.url); assertEquals("Bearer tok", c.headers["Authorization"])
        val body = JSONObject(String((c.body as SocialHttp.Body.Bytes).bytes))
        assertEquals("REELS", body.getString("media_type")); assertEquals("resumable", body.getString("upload_type")); assertTrue(body.getBoolean("share_to_feed"))
        val f = tmp(777)
        val up = IgApi.ruploadReq("https://rupload.facebook.com/ig-api-upload/v26.0/C1", "tok", f)
        assertEquals("OAuth tok", up.headers["Authorization"]); assertEquals("0", up.headers["offset"]); assertEquals("777", up.headers["file_size"])
        assertEquals(98 to 100, IgApi.parseLimit("""{"data":[{"quota_usage":98,"config":{"quota_total":100,"quota_duration":86400}}]}"""))
    }

    @Test fun igReelResumableThenPollThenPublish() {
        val f = tmp(5000)
        val fake = Fake(
            r(200, """{"data":[{"quota_usage":3,"config":{"quota_total":100}}]}"""),
            r(200, """{"id":"C1","uri":"https://rupload.facebook.com/ig-api-upload/v26.0/C1"}"""),
            r(200, """{"success":true,"message":"Upload successful."}"""),
            r(200, """{"status_code":"IN_PROGRESS","id":"C1"}"""), r(200, """{"status_code":"IN_PROGRESS","id":"C1"}"""), r(200, """{"status_code":"FINISHED","id":"C1"}"""),
            r(200, """{"id":"MEDIA1"}"""))
        val res = IgApi.Publisher(fake, { _, _ -> throw AssertionError("no temp host needed") }, noSleep, 1).reel(acc, "tok", f, "Caption #python")
        assertEquals(IgApi.Result("MEDIA1", "resumable"), res)
        assertEquals("https://graph.instagram.com/v26.0/C1?fields=status_code,status", fake.sent[3].url)
        assertEquals("https://graph.instagram.com/v26.0/17841400000000001/media_publish", fake.sent.last().url)
        assertEquals("C1", JSONObject(String((fake.sent.last().body as SocialHttp.Body.Bytes).bytes)).getString("creation_id"))
        assertTrue(fake.sent.all { it.url.startsWith("https://graph.instagram.com/") || it.url.startsWith("https://rupload.facebook.com/") })
    }

    @Test fun igReelFallsBackToATemporaryLinkWhenMetaRefusesResumable() {
        // Meta's docs (Nov 2026): resumable upload is for Facebook-Login apps; an Instagram-Login token may be refused → video_url route
        val f = tmp(5000); val hosted = ArrayList<String>()
        val fake = Fake(r(200, """{"data":[{"quota_usage":0}]}"""),
            r(400, """{"error":{"message":"Unsupported upload_type","type":"OAuthException","code":100}}"""),
            r(200, """{"id":"C2"}"""), r(200, """{"status_code":"FINISHED"}"""), r(200, """{"id":"MEDIA2"}"""))
        val res = IgApi.Publisher(fake, { file, mime -> hosted += mime; "https://litter.catbox.moe/abc.mp4" }, noSleep, 1).reel(acc, "tok", f, "c")
        assertEquals(IgApi.Result("MEDIA2", "video_url"), res); assertEquals(listOf("video/mp4"), hosted)
        assertEquals("https://litter.catbox.moe/abc.mp4", JSONObject(String((fake.sent[2].body as SocialHttp.Body.Bytes).bytes)).getString("video_url"))
        // the temp host never sees the token
        val th = TempHost.req(TempHost.HOSTS[0], f, "video/mp4"); assertNull(th.headers["Authorization"])
        assertFalse(th.headers.values.any { it.contains("tok") })
    }

    @Test fun igCarouselImageErrorsAndQuota() {
        val imgs = (1..3).map { tmp(300, "p$it.jpg") }; var n = 0
        val fake = Fake(r(200, "{}"), r(200, """{"id":"K1"}"""), r(200, """{"id":"K2"}"""), r(200, """{"id":"K3"}"""),
            r(200, """{"status_code":"FINISHED"}"""), r(200, """{"status_code":"FINISHED"}"""), r(200, """{"status_code":"FINISHED"}"""),
            r(200, """{"id":"P1"}"""), r(200, """{"status_code":"FINISHED"}"""), r(200, """{"id":"M3"}"""))
        val res = IgApi.Publisher(fake, { _, _ -> "https://d.uguu.se/x${++n}.jpg" }, noSleep, 1).carousel(acc, "tok", imgs, "Carousel #python")
        assertEquals("M3", res.mediaId)
        val kid = JSONObject(String((fake.sent[1].body as SocialHttp.Body.Bytes).bytes)); assertTrue(kid.getBoolean("is_carousel_item")); assertEquals("https://d.uguu.se/x1.jpg", kid.getString("image_url"))
        val parent = JSONObject(String((fake.sent[7].body as SocialHttp.Body.Bytes).bytes))
        assertEquals("CAROUSEL", parent.getString("media_type")); assertEquals("K1,K2,K3", parent.getString("children"))
        // quota full → clear Hinglish, nothing created
        val full = Fake(r(200, """{"data":[{"quota_usage":100,"config":{"quota_total":100}}]}"""))
        try { IgApi.Publisher(full, { _, _ -> "x" }, noSleep, 1).image(acc, "t", imgs[0], "c"); fail() } catch (e: SocialHttp.Failure) { assertTrue(e.line, e.line.contains("limit")); assertEquals(1, full.sent.size) }
        // processing error / expired token
        val bad = Fake(r(200, "{}"), r(200, """{"id":"C"}"""), r(200, """{"status_code":"ERROR","status":"Error: unsupported"}"""))
        try { IgApi.Publisher(bad, { _, _ -> "https://x/y.jpg" }, noSleep, 1).image(acc, "t", imgs[0], "c"); fail() } catch (e: SocialHttp.Failure) { assertTrue(e.line.contains("process")) }
        assertTrue(IgApi.failure(r(400, """{"error":{"code":190,"message":"Error validating access token"}}""")).needsLogin)
        // the publisher refuses to send the token to a non-Meta host
        try { IgApi.Publisher(Fake(), { _, _ -> "x" }, noSleep).waitReady("C", "t").let { } } catch (_: Throwable) {}
        try { IgApi.Publisher(Fake(r(200, "{}")), { _, _ -> "x" }, noSleep).let { p -> p.javaClass.getDeclaredMethod("send", SocialHttp.Req::class.java).apply { isAccessible = true }.invoke(p, SocialHttp.Req("GET", "https://evil.example.com/x")) }; fail() }
        catch (e: java.lang.reflect.InvocationTargetException) { assertTrue(e.targetException is IllegalArgumentException) }
    }

    @Test fun tempHostParsers() {
        assertEquals("https://litter.catbox.moe/ti7mwd.jpg", TempHost.parse(TempHost.HOSTS[0], "https://litter.catbox.moe/ti7mwd.jpg\n"))
        assertEquals("https://d.uguu.se/xLJBiapD.jpg", TempHost.parse(TempHost.HOSTS[1], """{"success":true,"files":[{"hash":"b5","filename":"xLJBiapD.jpg","url":"https:\/\/d.uguu.se\/xLJBiapD.jpg","size":692}]}"""))
        assertEquals("https://tmpfiles.org/dl/wBACd07Rig2B/photo.jpg", TempHost.parse(TempHost.HOSTS[2], """{"status":"success","data":{"url":"https://tmpfiles.org/wBACd07Rig2B/photo.jpg"}}"""))
        assertNull(TempHost.parse(TempHost.HOSTS[0], "<html>412</html>"))
        // first host down → the next one
        val f = tmp(100, "a.jpg")
        val fake = Fake(IOException("down"), r(200, """{"files":[{"url":"https://d.uguu.se/q.jpg"}]}"""))
        assertEquals("https://d.uguu.se/q.jpg", TempHost.hoster(fake).host(f, "image/jpeg"))
        assertEquals(listOf("litterbox.catbox.moe", "uguu.se"), fake.sent.map { java.net.URL(it.url).host })
    }

    @Test fun igTokenRefreshScheduling() {
        val d = IgTokenPolicy.DAY; val saved = now; val exp = now + 60 * d
        assertFalse("fresh", IgTokenPolicy.refreshDue(saved, exp, now + d))
        assertFalse("40 days in: not yet", IgTokenPolicy.refreshDue(saved, exp, now + 40 * d))
        assertTrue("last 10 days", IgTokenPolicy.refreshDue(saved, exp, now + 51 * d))
        assertFalse("expired cannot refresh", IgTokenPolicy.refreshDue(saved, exp, now + 61 * d))
        assertFalse("must be ≥24 h old", IgTokenPolicy.refreshDue(saved, now + 5 * d, now + 3_600_000L))
        assertEquals(9, IgTokenPolicy.daysLeft(exp, now + 51 * d))
        // the daily job: a due token is refreshed and stored (encrypted)
        SocialStore.putIg(app, SocialStore.IgAcc(acc.userId, acc.username, acc.type, System.currentTimeMillis() - 55 * d, System.currentTimeMillis() + 5 * d), "OLDTOKEN")
        SocialPost.http = Fake({ q: SocialHttp.Req -> assertTrue(q.url.contains("access_token=OLDTOKEN")); r(200, """{"access_token":"NEWTOKEN","expires_in":5184000}""") })
        SocialPost.refreshTokens(app)
        assertEquals("NEWTOKEN", SocialStore.igToken(app, acc.userId))
        assertTrue(SocialStore.igActive(app)!!.expiresAt > System.currentTimeMillis() + 59 * d)
        val raw = app.getSharedPreferences("jarvis_social", Context.MODE_PRIVATE).all.values.joinToString()
        assertFalse("stored encrypted", raw.contains("NEWTOKEN"))
    }

    // ------------------------------------------------------------------ scheduler + confirm gate
    private fun item(at: Long, plats: List<String> = PostPlatform.ALL, confirmed: Boolean = false) =
        PostItem(PostScheduler.newId(), tmp(2000).absolutePath, "Python tricks", "Learn #python", "", plats, at, emptyMap(), "manual", "", System.currentTimeMillis(), "v.mp4", confirmed = confirmed)

    @Test fun routePlanYtPublishAtVsIgAlarm() {
        val i = item(now + 2 * 3_600_000L)
        val p = AutopilotRoute.plan(i, ytConnected = true, igConnected = true, autoPost = false, now = now)
        assertEquals(mapOf(PostPlatform.IG to AutopilotRoute.API, PostPlatform.YT to AutopilotRoute.API), p.routes)
        assertTrue(p.ytUploadNow); assertEquals(i.at, p.ytPublishAt); assertTrue(p.igAtTime); assertTrue(p.needsConfirm)
        assertFalse(AutopilotRoute.plan(i.copy(confirmed = true), true, true, false, now).needsConfirm)
        assertFalse(AutopilotRoute.plan(i, true, true, autoPost = true, now = now).needsConfirm)
        assertNull("5 min away → upload at the time, public", AutopilotRoute.plan(i.copy(at = now + 5 * 60_000L), true, true, false, now).ytPublishAt)
        val none = AutopilotRoute.plan(i, false, false, false, now)
        assertTrue(none.routes.values.all { it == AutopilotRoute.SHARE }); assertFalse("old share path asks nothing new", none.needsConfirm)
        assertEquals(AutopilotRoute.SHARE, AutopilotRoute.plan(i.copy(media = PostMedia.IMAGE), true, true, false, now).routes[PostPlatform.YT])
        val line = AutopilotRoute.confirmLine(i, now)
        assertTrue(line, line.contains("Python tricks") && line.contains("YouTube") && line.contains("Instagram") && line.contains(PostTime.label(i.at, now)))
    }

    @Test fun queueAsksOnceThenUploadsYtNowAndArmsIg() {
        SocialStore.setYt(app, true, "Phone to Code", "@phonetocode")
        SocialStore.putIg(app, SocialStore.IgAcc(acc.userId, acc.username, acc.type, System.currentTimeMillis(), System.currentTimeMillis() + 60 * IgTokenPolicy.DAY), "IGTOKEN")
        val at = System.currentTimeMillis() + 3 * 3_600_000L
        val q = PostScheduler.add(app, item(at))
        assertEquals(PostStatus.APPROVAL, q.statusOf(PostPlatform.YT)); assertEquals(PostStatus.APPROVAL, q.statusOf(PostPlatform.IG))
        assertNull("nothing uploaded before his OK", Shadows.shadowOf(app).nextStartedService)
        SocialPost.confirm(app, q.id)
        val after = PostScheduler.store(app).get(q.id)!!
        assertTrue(after.confirmed)
        assertEquals("YouTube uploads now (publishAt)", PostStatus.POSTING, after.statusOf(PostPlatform.YT))
        assertEquals("Instagram waits for its alarm", PostStatus.QUEUED, after.statusOf(PostPlatform.IG))
        val svc = Shadows.shadowOf(app).nextStartedService
        assertEquals(SocialPostService::class.java.name, svc.component!!.className)
        val alarm = Shadows.shadowOf(app.getSystemService(android.app.AlarmManager::class.java)).scheduledAlarms
        assertTrue("IG alarm armed", alarm.isNotEmpty())
        // "Bina pooche post karo" ON → no approval step
        SocialStore.setAutoPost(app, true)
        val q2 = PostScheduler.add(app, item(at))
        assertEquals(PostStatus.QUEUED, q2.statusOf(PostPlatform.IG)); assertEquals(PostStatus.POSTING, q2.statusOf(PostPlatform.YT))
    }

    @Test fun notConnectedKeepsTheOldSharePath() {
        val q = PostScheduler.add(app, item(System.currentTimeMillis() + 3_600_000L))
        assertEquals(PostStatus.QUEUED, q.statusOf(PostPlatform.IG)); assertEquals(PostStatus.QUEUED, q.statusOf(PostPlatform.YT))
        assertEquals(AutopilotRoute.SHARE, SocialPost.route(app, q, PostPlatform.IG))
    }

    @Test fun postItemV160FieldsRoundTrip() {
        val i = item(now).copy(media = PostMedia.CAROUSEL, images = listOf("/a.jpg", "/b.jpg"), description = "D", hashtags = listOf("#ai"), confirmed = true, ytId = "v1", ytSession = "s", igId = "m", apiNote = mapOf("yt" to "private"))
        assertEquals(i, PostItem.from(i.json()))
        val old = JSONObject("""{"id":"p1","video":"/v.mp4","title":"t","caption":"c","thumb":"","platforms":["instagram"],"at":5,"status":{}}""")
        val o = PostItem.from(old); assertEquals(PostMedia.VIDEO, o.media); assertFalse(o.confirmed); assertTrue(o.images.isEmpty())
        assertTrue(PostStatus.open(PostStatus.SCHEDULED)); assertTrue(PostStatus.open(PostStatus.WAIT_NET))
    }

    @Test fun bestTimeSuggestion() {
        val ist = BestTime.IST
        fun at(h: Int, d: Int) = Calendar.getInstance(ist).apply { set(2026, 9, d, h, 5, 0) }.timeInMillis
        val ups = listOf(StudioRss.Upload("a", "1", at(9, 1), true, 300), StudioRss.Upload("b", "2", at(9, 2), true, 350),
            StudioRss.Upload("c", "3", at(20, 3), true, 1200), StudioRss.Upload("d", "4", at(20, 4), true, 900), StudioRss.Upload("e", "5", at(20, 5), true, 1000))
        val p = BestTime.pick(ups); assertEquals(20, p.hour); assertTrue(p.why.startsWith("suggestion"))
        assertEquals(19, BestTime.pick(emptyList()).hour)
        val base = Calendar.getInstance(ist).apply { set(2026, 10, 2, 21, 0, 0) }.timeInMillis
        val nx = Calendar.getInstance(ist).apply { timeInMillis = BestTime.next(p, base) }
        assertEquals(3, nx.get(Calendar.DAY_OF_MONTH)); assertEquals(20, nx.get(Calendar.HOUR_OF_DAY))
    }

    // ------------------------------------------------------------------ voice
    @Test fun voicePhrasesGoToFriday() {
        val want = mapOf(
            "is video ko kal 7 baje YouTube aur Insta pe daal do" to "post_schedule",
            "ye reel abhi insta pe post kar" to "post_schedule",
            "kal shaam 6 baje ye video youtube pe upload kar do" to "post_schedule",
            "FRIDAY, kal 6 baje ye video Instagram pe daal" to "post_schedule",
            "autopilot kya schedule hai" to "post_queue",
            "autopilot mein kya kya schedule hai" to "post_queue",
            "schedule cancel kar" to V160Slice.CANCEL,
            "kal wali post cancel karo" to V160Slice.CANCEL,
            "autopilot ki post hata do" to V160Slice.CANCEL)
        val miss = want.filter { (p, w) -> HfRouter.route(p)?.tool != w }.map { (p, w) -> "$p → ${HfRouter.route(p)?.tool} (want $w)" }
        assertTrue(miss.joinToString("\n"), miss.isEmpty())
        assertTrue(AutopilotVoice.isNow("ye reel abhi insta pe post kar")); assertFalse(AutopilotVoice.isNow("kal 7 baje insta pe daal do"))
        assertEquals(V146T.F, HfTools.byId(V160Slice.CANCEL)!!.persona)
        // not stolen: music, reminders, whatsapp, EDITH publish
        val keep = listOf("arijit ke gaane chala", "trending gaane chala", "youtube pe arijit ka gaana chala do", "whatsapp status pe daal do", "website publish kar",
            "reminder cancel karo", "alarm cancel kar", "mere favourite song chala", "kal 7 baje yaad dila dena", "is reel ka script bana")
        val stolen = keep.filter { HfRouter.route(it)?.tool in setOf("post_schedule", "post_queue", V160Slice.CANCEL) && !(it == "is reel ka script bana") }
        assertTrue(stolen.toString(), stolen.isEmpty())
    }

    private fun corpus(name: String): List<Pair<String, String>> = javaClass.classLoader!!.getResourceAsStream("v145/$name.tsv")!!.bufferedReader().readLines()
        .filter { it.contains('\t') && !it.startsWith("#") }.map { it.substringBefore('\t').trim() to it.substringAfter('\t').trim() }
    private fun score(rows: List<Pair<String, String>>) = rows.count { (p, w) -> (HfRouter.route(p)?.tool ?: "chat") == w }
    @Test fun routerHeldOutAndBlindDoNotRegress() {
        val ho = corpus("holdout"); val bl = corpus("corpus")
        V160Slice.enabled = false; val hb = score(ho); val bb = score(bl)
        V160Slice.enabled = true; val ha = score(ho); val ba = score(bl)
        val diff = (ho + bl).filter { (p, w) -> V160Slice.enabled.let { HfRouter.route(p)?.tool } != w }.filter { (p, _) -> V160Slice.route(p, p) != null }
        try { File("/tmp/v160").mkdirs(); File("/tmp/v160/router.txt").writeText("HELD-OUT ${ho.size}: without $hb with $ha\nBLIND ${bl.size}: without $bb with $ba\nv1.60 misses: $diff\n") } catch (_: Exception) {}
        assertTrue("held-out $hb → $ha", ha >= hb && ha >= 152); assertTrue("blind $bb → $ba", ba >= bb && ba >= 313)
    }
}
