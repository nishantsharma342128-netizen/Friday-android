package com.nishant.jarvis

import android.app.AlertDialog
import android.content.Context
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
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
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowAlertDialog
import java.io.File
import java.io.IOException

/** v1.60.1: Instagram Unified-login (system-user, EAA…) tokens on graph.facebook.com + one YouTube/Instagram connect (Autopilot = Connect-apps hub). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class V1601Test {
    private val app: android.app.Application get() = org.robolectric.RuntimeEnvironment.getApplication()
    private val noSleep = SocialHttp.Sleeper { }
    private val SUAT_TOK = "EAAJarvisFakeSystemUserToken0123456789"
    private val IG_TOK = "IGQWRJarvisFakeInstagramToken0123456789"

    class Fake(vararg answers: Any) : SocialHttp.Client {
        val q = ArrayDeque(answers.toList()); val sent = ArrayList<SocialHttp.Req>()
        override fun send(req: SocialHttp.Req): SocialHttp.Resp {
            sent += req
            val a = q.removeFirstOrNull() ?: throw AssertionError("unexpected request: $req")
            if (a is IOException) throw a
            @Suppress("UNCHECKED_CAST") return if (a is Function1<*, *>) (a as (SocialHttp.Req) -> SocialHttp.Resp)(req) else a as SocialHttp.Resp
        }
    }
    private fun r(code: Int, body: String = "") = SocialHttp.Resp(code, emptyMap(), body)
    private fun tmp(size: Int, name: String = "v.mp4") = File.createTempFile("v1601", name).apply { writeBytes(ByteArray(size) { (it % 251).toByte() }); deleteOnExit() }
    private val two = """{"data":[{"id":"17841400000000001","username":"phone2codee"},{"id":"17841400000000002","username":"nishant_pandit12"}]}"""
    private val p2c = IgApi.Account("17841400000000001", "phone2codee", "")

    @Before fun setUp() {
        Prefs.init(app)
        AiKeys.codec = object : AiKeys.Codec { override fun enc(plain: String) = "E:" + plain.reversed(); override fun dec(blob: String) = blob.removePrefix("E:").reversed() }
        app.getSharedPreferences("jarvis_social", Context.MODE_PRIVATE).edit().clear().commit()
    }
    @After fun tearDown() { SocialPost.http = UrlHttp(); ConnectionsActivity.envOverride = null }

    // ------------------------------------------------------------------ token kinds
    @Test fun tokenKindDetection() {
        assertEquals(IgKind.IG, IgKind.detect(IG_TOK))
        assertEquals(IgKind.SUAT, IgKind.detect("  $SUAT_TOK\n"))
        assertEquals(IgKind.UNKNOWN, IgKind.detect("XyzSomeOtherToken0123456789"))
        assertEquals("https://graph.facebook.com", IgApi.graph(IgKind.SUAT)); assertEquals("https://graph.instagram.com", IgApi.graph(IgKind.IG))
        // unknown prefix: one cheap GET on graph.instagram.com, then graph.facebook.com → Unified path
        val fake = Fake(r(400, """{"error":{"code":190,"message":"Invalid OAuth access token"}}"""), r(200, """{"id":"61550000000000"}"""), r(200, two))
        val c = IgUnified.check(fake, "XyzSomeOtherToken0123456789")
        assertEquals(IgKind.SUAT, c.kind); assertEquals(2, c.accounts.size)
        assertTrue(fake.sent[0].url.startsWith("https://graph.instagram.com/v26.0/me?"))
        assertEquals("https://graph.facebook.com/v26.0/me?fields=id", fake.sent[1].url)
        // unknown prefix that Instagram accepts → old path
        val fi = Fake(r(200, """{"user_id":"1784","username":"phone2codee","account_type":"MEDIA_CREATOR"}"""))
        assertEquals(IgKind.IG, IgUnified.check(fi, "XyzSomeOtherToken0123456789").kind); assertEquals(1, fi.sent.size)
        // neither host accepts it
        try { IgUnified.check(Fake(r(400, "{}"), r(400, "{}")), "XyzSomeOtherToken0123456789"); fail() } catch (e: SocialHttp.Failure) { assertTrue(e.line.contains("Generate token")) }
        // the token is in the Authorization header, never in a printable URL
        assertFalse(IgUnified.assignedReq(SUAT_TOK).toString().contains(SUAT_TOK))
    }

    // ------------------------------------------------------------------ SUAT account discovery
    @Test fun suatDiscoveryAssignedAccountsAndFallbacks() {
        val f1 = Fake(r(200, two))
        val accs = IgUnified.discover(f1, SUAT_TOK)
        assertEquals(listOf("phone2codee", "nishant_pandit12"), accs.map { it.username })
        assertEquals("https://graph.facebook.com/v26.0/me/assigned_instagram_accounts?fields=id,username", f1.sent[0].url)
        assertEquals("Bearer $SUAT_TOK", f1.sent[0].headers["Authorization"])
        // assigned empty → client_business_id → /{biz}/instagram_accounts
        val f2 = Fake(r(200, """{"data":[]}"""), r(200, """{"client_business_id":"123456789","id":"6155"}"""), r(200, """{"data":[{"id":"17841400000000001","username":"phone2codee"}]}"""))
        assertEquals(listOf(p2c), IgUnified.discover(f2, SUAT_TOK))
        assertEquals("https://graph.facebook.com/v26.0/me?fields=client_business_id", f2.sent[1].url)
        assertEquals("https://graph.facebook.com/v26.0/123456789/instagram_accounts?fields=id,username", f2.sent[2].url)
        // both empty → /me/accounts → instagram_business_account; missing username → /{ig-id}?fields=username
        val f3 = Fake(r(400, """{"error":{"code":100}}"""), r(200, "{}"),
            r(200, """{"data":[{"id":"PAGE1","instagram_business_account":{"id":"17841400000000002"}},{"id":"PAGE2"}]}"""), r(200, """{"username":"nishant_pandit12","id":"17841400000000002"}"""))
        assertEquals(listOf(IgApi.Account("17841400000000002", "nishant_pandit12", "")), IgUnified.discover(f3, SUAT_TOK))
        assertTrue(f3.sent[2].url.startsWith("https://graph.facebook.com/v26.0/me/accounts?fields=instagram_business_account"))
        assertTrue(f3.sent.all { it.url.startsWith("https://graph.facebook.com/v26.0/") })
        // nothing anywhere → one clear line
        try { IgUnified.discover(Fake(r(200, """{"data":[]}"""), r(200, "{}"), r(200, """{"data":[]}""")), SUAT_TOK); fail() } catch (e: SocialHttp.Failure) { assertTrue(e.line.contains("Add account")) }
        // a dead token → the one Hinglish line
        try { IgUnified.discover(Fake(r(400, """{"error":{"code":190,"message":"Error validating access token"}}""")), SUAT_TOK); fail() } catch (e: SocialHttp.Failure) { assertEquals(IgUnified.DEAD_LINE, e.line); assertTrue(e.needsLogin) }
    }

    @Test fun suatConnectSavesEachAccountThenPicker() {
        val fake = Fake(r(200, two)); SocialPost.http = fake
        val got = SocialPost.connectIgAll(app, SUAT_TOK)
        assertEquals(2, got.size)
        val accs = SocialStore.igAccounts(app)
        assertEquals(setOf("phone2codee", "nishant_pandit12"), accs.map { it.username }.toSet())
        assertTrue(accs.all { it.kind == IgKind.SUAT && it.expiresAt == 0L })
        assertEquals(SUAT_TOK, SocialStore.igToken(app, "17841400000000002"))
        assertEquals("phone2codee", SocialStore.igActive(app)!!.username)
        assertTrue(SocialStore.igConnected(app))
        // stored encrypted (the test codec reverses), kind survives a reload
        val raw = app.getSharedPreferences("jarvis_social", Context.MODE_PRIVATE).all.values.joinToString(" ")
        assertFalse(raw.contains(SUAT_TOK))
        assertTrue(raw.contains("\"k\":\"suat\""))
        val line = AutopilotUi.connectedLine(got)
        assertTrue(line, line.contains("@phone2codee") && line.contains("@nishant_pandit12") && line.contains("chuno"))
        assertEquals("📸 @phone2codee connected", AutopilotUi.connectedLine(listOf(p2c)))
        // existing "Account badlo" switch
        SocialStore.setIgActive(app, "17841400000000002"); assertEquals("nishant_pandit12", SocialStore.igActive(app)!!.username)
        // picker dialog lists both
        val a = Robolectric.buildActivity(android.app.Activity::class.java).setup().get()
        AutopilotUi.pickAccount(a) {}
        val d = ShadowAlertDialog.getLatestAlertDialog() as AlertDialog
        val items = (0 until d.listView.adapter.count).map { d.listView.adapter.getItem(it).toString() }
        assertTrue(items.toString(), items.any { it.startsWith("@phone2codee") } && items.any { it.startsWith("@nishant_pandit12") && it.contains("✓") })
    }

    @Test fun suatNeverGetsTheRefreshJob() {
        SocialPost.http = Fake(r(200, two)); SocialPost.connectIgAll(app, SUAT_TOK)
        SocialPost.http = Fake()   // any request = AssertionError
        SocialPost.refreshTokens(app)
        assertFalse(IgTokenPolicy.expired(0L, System.currentTimeMillis()))
    }

    // ------------------------------------------------------------------ SUAT publishing
    @Test fun suatReelIsResumableOnGraphFacebookNoTempLink() {
        val f = tmp(7000)
        val fake = Fake(
            r(200, """{"data":[{"quota_usage":3,"config":{"quota_total":50,"quota_duration":86400}}]}"""),
            r(200, """{"id":"C9","uri":"https://rupload.facebook.com/ig-api-upload/v26.0/C9"}"""),
            r(200, """{"success":true,"message":"Upload successful."}"""),
            r(200, """{"status_code":"IN_PROGRESS"}"""), r(200, """{"status_code":"FINISHED"}"""),
            r(200, """{"id":"MEDIA9"}"""))
        val res = IgApi.Publisher(fake, { _, _ -> throw AssertionError("no temp public link for video with a system-user token") }, noSleep, 1, kind = IgKind.SUAT).reel(p2c, SUAT_TOK, f, "Reel #python")
        assertEquals(IgApi.Result("MEDIA9", "resumable"), res)
        assertEquals("https://graph.facebook.com/v26.0/17841400000000001/content_publishing_limit?fields=quota_usage,config", fake.sent[0].url)
        val c = fake.sent[1]
        assertEquals("https://graph.facebook.com/v26.0/17841400000000001/media", c.url)
        val p = JSONObject(String((c.body as SocialHttp.Body.Bytes).bytes))
        assertEquals("REELS", p.getString("media_type")); assertEquals("resumable", p.getString("upload_type")); assertFalse(p.has("video_url"))
        val up = fake.sent[2]
        assertEquals("POST", up.method); assertEquals("https://rupload.facebook.com/ig-api-upload/v26.0/C9", up.url)
        assertEquals("OAuth $SUAT_TOK", up.headers["Authorization"]); assertEquals("0", up.headers["offset"]); assertEquals("7000", up.headers["file_size"])
        assertEquals(7000L, (up.body as SocialHttp.Body.FilePart).length)
        assertEquals("https://graph.facebook.com/v26.0/C9?fields=status_code,status", fake.sent[3].url)
        assertEquals("https://graph.facebook.com/v26.0/17841400000000001/media_publish", fake.sent.last().url)
        assertTrue(fake.sent.all { it.url.startsWith("https://graph.facebook.com/") || it.url.startsWith("https://rupload.facebook.com/") })
        assertFalse(fake.sent.any { it.url.contains("graph.instagram.com") })
    }

    @Test fun suatReelRefusedStaysRefusedAndForeignUriIgnored() {
        val f = tmp(3000)
        // Meta refuses the bytes → an error, never a temp link
        val fake = Fake(r(200, """{"data":[{"quota_usage":0,"config":{"quota_total":50}}]}"""), r(200, """{"id":"C5"}"""),
            r(400, """{"error":{"code":100,"message":"Upload failed","error_subcode":2207052}}"""))
        try { IgApi.Publisher(fake, { _, _ -> throw AssertionError("no temp link") }, noSleep, 1, kind = IgKind.SUAT).reel(p2c, SUAT_TOK, f, "c"); fail() }
        catch (e: SocialHttp.Failure) { assertTrue(e.line, e.retryable) }
        assertEquals("https://rupload.facebook.com/ig-api-upload/v26.0/C5", fake.sent[2].url)   // no uri in the answer → the documented one
        // a returned uri on some other host is never used (token only to Meta)
        assertEquals("https://rupload.facebook.com/ig-api-upload/v26.0/C7", IgUnified.ruploadUri("https://evil.example.com/up/C7", "C7"))
        assertEquals("https://rupload.facebook.com/ig-api-upload/v26.0/C7?x=1", IgUnified.ruploadUri("https://rupload.facebook.com/ig-api-upload/v26.0/C7?x=1", "C7"))
        assertTrue("graph.facebook.com" in IgApi.TOKEN_HOSTS)
    }

    @Test fun suatPhotoAndCarouselStillUseTheTempLink() {
        val img = tmp(900, "p.jpg"); val hosted = ArrayList<String>()
        val fake = Fake(r(200, """{"data":[{"quota_usage":1,"config":{"quota_total":50}}]}"""), r(200, """{"id":"P1"}"""), r(200, """{"status_code":"FINISHED"}"""), r(200, """{"id":"MP1"}"""))
        val res = IgApi.Publisher(fake, { _, mime -> hosted += mime; "https://d.uguu.se/p1.jpg" }, noSleep, 1, kind = IgKind.SUAT).image(p2c, SUAT_TOK, img, "Photo")
        assertEquals(IgApi.Result("MP1", "image_url"), res); assertEquals(listOf("image/jpeg"), hosted)
        assertEquals("https://graph.facebook.com/v26.0/17841400000000001/media", fake.sent[1].url)
        assertEquals("https://d.uguu.se/p1.jpg", JSONObject(String((fake.sent[1].body as SocialHttp.Body.Bytes).bytes)).getString("image_url"))
        val imgs = listOf(tmp(500, "a.jpg"), tmp(600, "b.jpg")); var n = 0
        val fc = Fake(r(200, """{"data":[{"quota_usage":1,"config":{"quota_total":50}}]}"""), r(200, """{"id":"K1"}"""), r(200, """{"id":"K2"}"""),
            r(200, """{"status_code":"FINISHED"}"""), r(200, """{"status_code":"FINISHED"}"""), r(200, """{"id":"PAR"}"""), r(200, """{"status_code":"FINISHED"}"""), r(200, """{"id":"MC"}"""))
        assertEquals(IgApi.Result("MC", "carousel"), IgApi.Publisher(fc, { _, _ -> "https://d.uguu.se/k${++n}.jpg" }, noSleep, 1, kind = IgKind.SUAT).carousel(p2c, SUAT_TOK, imgs, "C"))
        assertTrue(fc.sent.all { it.url.startsWith("https://graph.facebook.com/v26.0/") })
    }

    @Test fun limitIsReadFromMeta() {
        assertEquals(3 to 50, IgApi.parseLimit("""{"data":[{"quota_usage":3,"config":{"quota_total":50,"quota_duration":86400}}]}"""))
        assertNull("no total from Meta → no made-up number", IgApi.parseLimit("""{"data":[{"quota_usage":3}]}"""))
        val full = Fake(r(200, """{"data":[{"quota_usage":50,"config":{"quota_total":50}}]}"""))
        try { IgApi.Publisher(full, { _, _ -> "x" }, noSleep, 1, kind = IgKind.SUAT).image(p2c, SUAT_TOK, tmp(10, "x.jpg"), "c"); fail() }
        catch (e: SocialHttp.Failure) { assertTrue(e.line.contains("(50)")); assertEquals(1, full.sent.size) }
    }

    @Test fun error190GivesTheOneHinglishLine() {
        val dead = r(400, """{"error":{"message":"Error validating access token: The session has been invalidated","type":"OAuthException","code":190}}""")
        assertEquals("Insta token band ho gaya — Meta dashboard se naya Generate token karke paste karo", IgApi.failure(dead, IgKind.SUAT).line)
        assertEquals(IgUnified.DEAD_LINE, IgApi.failure(r(401, "{}"), IgKind.SUAT).line)
        // old IG token keeps its old line
        assertTrue(IgApi.failure(dead).line.startsWith("Insta token expire/galat hai"))
        // during a post
        val f = Fake(r(200, """{"data":[{"quota_usage":0,"config":{"quota_total":50}}]}"""), dead)
        try { IgApi.Publisher(f, { _, _ -> "x" }, noSleep, 1, kind = IgKind.SUAT).reel(p2c, SUAT_TOK, tmp(100), "c"); fail() }
        catch (e: SocialHttp.Failure) { assertEquals(IgUnified.DEAD_LINE, e.line); assertTrue(e.needsLogin) }
    }

    // ------------------------------------------------------------------ old IG path unchanged
    @Test fun oldInstagramLoginPathUnchanged() {
        val fake = Fake(r(200, """{"user_id":"17841400000000001","username":"phone2codee","account_type":"MEDIA_CREATOR"}""")); SocialPost.http = fake
        val acc = SocialPost.connectIg(app, IG_TOK)
        assertEquals("phone2codee", acc.username)
        assertEquals("https://graph.instagram.com/v26.0/me?fields=user_id,username,account_type", fake.sent.single().url)
        val saved = SocialStore.igActive(app)!!
        assertEquals(IgKind.IG, saved.kind); assertTrue(saved.expiresAt > System.currentTimeMillis() + 59L * IgTokenPolicy.DAY)
        // default Publisher = Instagram host, resumable then temp-link fallback (v1.60 behaviour)
        assertEquals("https://graph.instagram.com/v26.0/X/media", IgApi.containerReq("X", "t", JSONObject()).url)
        assertEquals("https://graph.instagram.com/v26.0/X/content_publishing_limit?fields=quota_usage,config", IgApi.limitReq("X", "t").url)
        val f = tmp(400); val hosted = ArrayList<String>()
        val fk = Fake(r(200, """{"data":[{"quota_usage":0}]}"""), r(400, """{"error":{"code":100,"message":"Unsupported upload_type"}}"""),
            r(200, """{"id":"C2"}"""), r(200, """{"status_code":"FINISHED"}"""), r(200, """{"id":"M2"}"""))
        assertEquals("video_url", IgApi.Publisher(fk, { _, m -> hosted += m; "https://litter.catbox.moe/a.mp4" }, noSleep, 1).reel(IgApi.Account("1784", "p", ""), "t", f, "c").route)
        assertTrue(fk.sent.all { it.url.startsWith("https://graph.instagram.com/") || it.url.startsWith("https://rupload.facebook.com/") })
        // accounts saved by v1.60 (no "k") read back as the old kind
        app.getSharedPreferences("jarvis_social", Context.MODE_PRIVATE).edit().putString("ig_accs", """[{"id":"9","u":"old","t":"MEDIA_CREATOR","s":1,"e":2}]""").commit()
        assertEquals(IgKind.IG, SocialStore.igAccounts(app).single().kind)
    }

    // ------------------------------------------------------------------ one connect (hub = Autopilot)
    @Test fun hubYoutubeAndInstagramCardsAreTheAutopilotConnection() {
        val yt = Connectors.byId("youtube")!!; val ig = Connectors.byId("instagram")!!
        val old = Connectors.Env(installed = setOf("com.instagram.android", "com.google.android.youtube"), channels = 2, linked = setOf("youtube", "instagram"), notif = true)
        // public feed / linked alone is NOT a "Connected" any more
        assertEquals(Connectors.Status.NOT_CONNECTED, Connectors.status(yt, old).status)
        assertEquals(Connectors.Status.NOT_CONNECTED, Connectors.status(ig, old).status)
        assertTrue(Connectors.status(yt, old).line.contains("Autopilot"))
        val on = old.copy(autopilot = mapOf("youtube" to "Phone to Code (@phonetocode)", "instagram" to "@phone2codee"))
        Connectors.status(yt, on).let { assertEquals(Connectors.Status.CONNECTED, it.status); assertTrue(it.line.contains("Phone to Code (@phonetocode)")) }
        Connectors.status(ig, on.copy(linked = emptySet())).let { assertEquals(Connectors.Status.CONNECTED, it.status); assertTrue(it.line.contains("@phone2codee")) }
        assertEquals(ConnectUnify.Action.YtSignIn, ConnectUnify.action("youtube")); assertEquals(ConnectUnify.Action.IgTokenDialog, ConnectUnify.action("instagram"))
        assertEquals(ConnectUnify.Action.Hub, ConnectUnify.action("whatsapp"))
        // the real env reads the Autopilot store (one source of truth)
        SocialPost.http = Fake(r(200, two)); SocialPost.connectIgAll(app, SUAT_TOK)
        SocialStore.setYt(app, true, "Phone to Code", "@phonetocode")
        val env = ConnectHub.env(app)
        assertEquals("Phone to Code (@phonetocode)", env.autopilot["youtube"]); assertEquals("@phone2codee · +1 aur", env.autopilot["instagram"])
        assertTrue(Connectors.summary(env, emptyList()).contains("Instagram"))
        // disconnect from the hub removes the Autopilot account itself
        ConnectHub.disconnect(app, "youtube"); assertFalse(SocialStore.ytConnected(app))
        ConnectHub.disconnect(app, "instagram"); assertEquals(listOf("nishant_pandit12"), SocialStore.igAccounts(app).map { it.username })
    }

    private fun find(v: View, text: String): View? = when {
        v is TextView && v.text.toString() == text -> v
        v is ViewGroup -> (0 until v.childCount).firstNotNullOfOrNull { find(v.getChildAt(it), text) }
        else -> null
    }
    private fun card(body: ViewGroup, title: String): ViewGroup = (0 until body.childCount).map { body.getChildAt(it) }
        .first { it is ViewGroup && find(it, title) != null } as ViewGroup

    @Test fun hubCardButtonsOpenTheAutopilotSignInAndTokenDialog() {
        ConnectionsActivity.envOverride = Connectors.Env(installed = setOf("com.instagram.android", "com.google.android.youtube"), channels = 2, linked = setOf("youtube", "instagram"))
        ConnectionsActivity.autoLoad = false
        try {
            val a = Robolectric.buildActivity(ConnectionsActivity::class.java).setup().get()
            a.render()
            val ytCard = card(a.body, "▶️  YouTube (mere channels)")
            find(ytCard, "Connect")!!.performClick()
            val next = Shadows.shadowOf(a).nextStartedActivity
            assertNotNull(next); assertEquals(YtConnectActivity::class.java.name, next.component!!.className)
            val igCard = card(a.body, "📸  Instagram")
            find(igCard, "Connect")!!.performClick()
            val d = ShadowAlertDialog.getLatestAlertDialog()
            assertNotNull(d); assertEquals("📸 Instagram connect", Shadows.shadowOf(d).title.toString())
            // voice "insta connect karo" opens the hub with the same token dialog
            val i = android.content.Intent(app, ConnectionsActivity::class.java).putExtra(ConnectionsActivity.EXTRA_ACTION, ConnectionsActivity.ACT_IG_TOKEN)
            Robolectric.buildActivity(ConnectionsActivity::class.java, i).setup()
            assertEquals("📸 Instagram connect", Shadows.shadowOf(ShadowAlertDialog.getLatestAlertDialog()).title.toString())
        } finally { ConnectionsActivity.autoLoad = true }
    }

    @Test fun guideAndYoutubeAccessDeniedLine() {
        val g = AutopilotUi.IG_GUIDE
        assertTrue(g.contains("API setup with Unified login") && g.contains("Create configuration") && g.contains("Add account") && g.contains("Generate token") && g.contains("paste"))
        assertTrue(g.lines().size in 3..5)   // v1.60.2: + the account-ID line
        assertEquals("Google Cloud › Google Auth Platform › Audience › Test users mein ye Gmail add karo", SocialErr.google(Exception("access_denied")))
        assertEquals(ConnectUnify.YT_TEST_USER_LINE, SocialErr.google(Exception("Error 403: access_denied")))
        assertTrue(SocialErr.google(Exception("10: DEVELOPER_ERROR")).contains("SHA-1"))
        assertEquals("YouTube connect cancel hua", SocialErr.google(Exception("12501: ")))
    }
}
