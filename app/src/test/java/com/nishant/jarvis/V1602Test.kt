package com.nishant.jarvis

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.os.Looper
import android.view.View
import android.widget.EditText
import android.widget.TextView
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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

/** v1.60.2: a non-admin system-user token (instagram_* permissions only) lists no account → connect by Instagram account ID. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class V1602Test {
    private val app: android.app.Application get() = org.robolectric.RuntimeEnvironment.getApplication()
    private val TOK = "EAAJarvisFakeSystemUserToken0123456789"
    private val ID = "17841400000000009"
    private fun r(code: Int, body: String = "") = SocialHttp.Resp(code, emptyMap(), body)
    private val noPerm = """{"error":{"message":"(#100) Missing permission pages_show_list","type":"OAuthException","code":100}}"""
    private fun noAccountFake() = V1601Test.Fake(r(200, """{"data":[]}"""), r(400, """{"error":{"message":"(#10) Requires business_management permission","code":10}}"""), r(400, noPerm))

    @Before fun setUp() {
        Prefs.init(app)
        AiKeys.codec = object : AiKeys.Codec { override fun enc(plain: String) = "E:" + plain.reversed(); override fun dec(blob: String) = blob.removePrefix("E:").reversed() }
        app.getSharedPreferences("jarvis_social", Context.MODE_PRIVATE).edit().clear().commit()
    }
    @After fun tearDown() { SocialPost.http = UrlHttp() }

    @Test fun noAccountSurfacesMetasLastErrorNeverTheToken() {
        try { IgUnified.discover(noAccountFake(), TOK); fail() } catch (e: IgUnified.NoAccount) {
            assertTrue(e.line, e.line.contains("(Meta: (#100) Missing permission pages_show_list)"))
            assertTrue(e.line.contains("account ID") && e.line.contains("Add account"))
            assertEquals("(#100) Missing permission pages_show_list", e.metaErr)
            assertFalse(e.line.contains(TOK))
        }
        // all routes empty and error-free → the line without a Meta part; still a NoAccount (→ ID box), still a SocialHttp.Failure
        try { IgUnified.discover(V1601Test.Fake(r(200, """{"data":[]}"""), r(200, "{}"), r(200, """{"data":[]}""")), TOK); fail() } catch (e: SocialHttp.Failure) {
            assertTrue(e is IgUnified.NoAccount); assertFalse(e.line.contains("Meta:")); assertEquals("", (e as IgUnified.NoAccount).metaErr)
        }
        // a Meta message that echoes a token is scrubbed
        val echo = r(400, """{"error":{"message":"Bad token $TOK and EAAOtherLongTokenValue12345 here","code":1}}""")
        val m = IgUnified.metaError(echo, TOK)!!
        assertFalse(m, m.contains(TOK) || m.contains("EAAOther")); assertTrue(m.endsWith("(#1)"))
        assertNull(IgUnified.metaError(r(200, """{"data":[]}""")))
        assertEquals("#190", IgUnified.metaError(r(400, """{"error":{"code":190}}""")))
        assertTrue(IgUnified.metaError(r(400, """{"error":{"message":"${"x".repeat(300)}","code":2}}"""))!!.length < 125)
    }

    @Test fun noAccountOpensIdPathAndNothingIsSaved() {
        SocialPost.http = noAccountFake()
        val out = AutopilotUi.runIgConnect(app, TOK, "")
        assertTrue(out is AutopilotUi.IgOutcome.AskId)
        val line = (out as AutopilotUi.IgOutcome.AskId).line
        assertTrue(line.contains("pages_show_list")); assertFalse(line.contains(TOK))
        assertTrue(SocialStore.igAccounts(app).isEmpty())
    }

    @Test fun idValidateSuccessSavesSuatAccount() {
        val fake = V1601Test.Fake(r(200, """{"id":"$ID","username":"phonetocode"}""")); SocialPost.http = fake
        val out = AutopilotUi.runIgConnect(app, "  $TOK\n", " 1784 1400 0000 00009 ")
        assertTrue(out is AutopilotUi.IgOutcome.Ok)
        assertEquals("📸 @phonetocode connected", (out as AutopilotUi.IgOutcome.Ok).line)
        assertEquals("https://graph.facebook.com/v26.0/$ID?fields=id,username", fake.sent.single().url)
        assertEquals("Bearer $TOK", fake.sent.single().headers["Authorization"])
        assertFalse(fake.sent.single().toString().contains(TOK))
        val a = SocialStore.igAccounts(app).single()
        assertEquals(ID, a.userId); assertEquals("phonetocode", a.username); assertEquals(IgKind.SUAT, a.kind); assertEquals(0L, a.expiresAt)
        assertEquals(TOK, SocialStore.igToken(app, ID)); assertEquals(ID, SocialStore.igActive(app)!!.userId); assertTrue(SocialStore.igConnected(app))
        val raw = app.getSharedPreferences("jarvis_social", Context.MODE_PRIVATE).all.values.joinToString(" ")
        assertFalse(raw.contains(TOK)); assertTrue(raw.contains("\"k\":\"suat\""))
        // second account (@phone2codee) by ID with the token box left empty → the saved system-user token is reused
        val f2 = V1601Test.Fake(r(200, """{"id":"17841400000000010","username":"phone2codee"}""")); SocialPost.http = f2
        val o2 = AutopilotUi.runIgConnect(app, "", "17841400000000010")
        assertEquals("📸 @phone2codee connected", (o2 as AutopilotUi.IgOutcome.Ok).line)
        assertEquals("Bearer $TOK", f2.sent.single().headers["Authorization"])
        assertEquals(2, SocialStore.igAccounts(app).size); assertEquals("phone2codee", SocialStore.igActive(app)!!.username)
        // Meta answers id without username → the id stands in
        SocialPost.http = V1601Test.Fake(r(200, """{"id":"17841400000000011"}"""))
        assertEquals("17841400000000011", SocialPost.connectIgById(app, TOK, "17841400000000011").username)
    }

    @Test fun idValidateFailureShowsMetasError() {
        SocialPost.http = V1601Test.Fake(r(400, """{"error":{"message":"Unsupported get request. Object with ID '$ID' does not exist, cannot be loaded due to missing permissions","type":"GraphMethodException","code":100,"error_subcode":33}}"""))
        val out = AutopilotUi.runIgConnect(app, TOK, ID)
        assertTrue(out is AutopilotUi.IgOutcome.Err)
        val line = (out as AutopilotUi.IgOutcome.Err).line
        assertTrue(line, line.startsWith("Is ID se Insta account nahi juda — Meta: Unsupported get request.") && line.contains("(#100)"))
        assertFalse(line.contains(TOK)); assertFalse(line.contains("\n"))
        assertTrue(SocialStore.igAccounts(app).isEmpty())
        // 200 with no id is a failure too
        SocialPost.http = V1601Test.Fake(r(200, "{}"))
        assertTrue(AutopilotUi.runIgConnect(app, TOK, ID) is AutopilotUi.IgOutcome.Err)
        // an IG… token is refused before any request; no token at all → ask for it
        SocialPost.http = V1601Test.Fake()
        assertTrue((AutopilotUi.runIgConnect(app, "IGQWRJarvisFakeInstagramToken0123456789", ID) as AutopilotUi.IgOutcome.Err).line.contains("EAA"))
        assertTrue((AutopilotUi.runIgConnect(app, "", ID) as AutopilotUi.IgOutcome.Err).line.contains("token paste"))
    }

    @Test fun digitsOnlyParsing() {
        assertEquals("17841400000000009", IgUnified.parseIgId(" 1784 1400\t0000 00009\n"))
        assertNull(IgUnified.parseIgId("")); assertNull(IgUnified.parseIgId("1784")); assertNull(IgUnified.parseIgId("1784-1400-0000"))
        assertNull(IgUnified.parseIgId("ID: 17841400000000009")); assertNull(IgUnified.parseIgId("phonetocode")); assertNull(IgUnified.parseIgId("1".repeat(26)))
        // a bad ID never reaches Meta
        SocialPost.http = V1601Test.Fake()
        assertEquals(IgUnified.ID_BAD, (AutopilotUi.runIgConnect(app, TOK, "abc123") as AutopilotUi.IgOutcome.Err).line)
    }

    @Test fun guideHasTheIdLine() {
        val g = AutopilotUi.IG_GUIDE
        assertTrue(g.lines().last() == "5. Account na mile to: Business settings › Instagram accounts › account › ID copy karke yahan daalo")
        assertEquals("Insta account ID daalo (Business settings › Accounts › Instagram accounts › phonetocode › ID: 1784…)", IgUnified.ID_HINT)
    }

    private fun waitFor(why: () -> String = { "" }, cond: () -> Boolean) {
        val end = System.currentTimeMillis() + 8000
        while (System.currentTimeMillis() < end) { Shadows.shadowOf(Looper.getMainLooper()).idle(); if (cond()) return; Thread.sleep(30) }
        fail("timed out: " + why())
    }

    private fun ShadowToastText() = org.robolectric.shadows.ShadowToast.getTextOfLatestToast()

    @Test fun dialogNoAccountOpensIdBoxInSameDialogThenSaves() {
        val a = Robolectric.buildActivity(Activity::class.java).setup().get()
        SocialPost.http = noAccountFake()
        AutopilotUi.igDialog(a) {}
        val d = ShadowAlertDialog.getLatestAlertDialog() as AlertDialog
        val root = d.window!!.decorView
        val idF = root.findViewWithTag<EditText>(AutopilotUi.TAG_IG_ID); val status = root.findViewWithTag<TextView>(AutopilotUi.TAG_IG_STATUS)
        val link = root.findViewWithTag<TextView>(AutopilotUi.TAG_IG_LINK)
        assertEquals(View.GONE, idF.visibility); assertEquals(View.GONE, link.visibility)
        val tokF = (0 until 99).asSequence().mapNotNull { (idF.parent as android.view.ViewGroup).getChildAt(it) }.filterIsInstance<EditText>().first()
        tokF.setText(TOK)
        assertEquals(View.VISIBLE, link.visibility)   // any EAA… token offers "Account ID se jodo"
        d.getButton(AlertDialog.BUTTON_POSITIVE).performClick()
        waitFor({ status.text.toString() + " / " + ShadowToastText() }) { idF.visibility == View.VISIBLE }
        assertTrue(d.isShowing)
        assertTrue(status.text.toString().contains("pages_show_list")); assertFalse(status.text.toString().contains(TOK))
        assertEquals("Jodo", d.getButton(AlertDialog.BUTTON_POSITIVE).text.toString())
        SocialPost.http = V1601Test.Fake(r(200, """{"id":"$ID","username":"phonetocode"}"""))
        idF.setText("1784 1400 0000 00009")
        d.getButton(AlertDialog.BUTTON_POSITIVE).performClick()
        waitFor({ status.text.toString() + " / " + ShadowToastText() }) { !d.isShowing }
        assertEquals("phonetocode", SocialStore.igActive(app)!!.username)
        assertEquals("", tokF.text.toString())   // token box cleared when the dialog closes
    }

    @Test fun dialogLinkShownWhenASuatAccountIsSaved() {
        SocialStore.putIg(app, SocialStore.IgAcc(ID, "phonetocode", "", 1L, 0L, IgKind.SUAT), TOK)
        val a = Robolectric.buildActivity(Activity::class.java).setup().get()
        AutopilotUi.igDialog(a) {}
        val root = (ShadowAlertDialog.getLatestAlertDialog() as AlertDialog).window!!.decorView
        val link = root.findViewWithTag<TextView>(AutopilotUi.TAG_IG_LINK); val idF = root.findViewWithTag<EditText>(AutopilotUi.TAG_IG_ID)
        assertEquals(View.VISIBLE, link.visibility); assertEquals("🔗 Account ID se jodo", link.text.toString())
        link.performClick()
        assertEquals(View.VISIBLE, idF.visibility); assertEquals(View.GONE, link.visibility)
    }
}
