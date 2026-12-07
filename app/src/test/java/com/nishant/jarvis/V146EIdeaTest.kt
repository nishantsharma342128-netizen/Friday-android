package com.nishant.jarvis

import android.content.Context
import android.os.Looper
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File

/** v1.46 EDITH Idea Lab: plan (fixture AI + fake research), offline template, 5 best ideas, waitlist page → publish pick, validate verdicts, "ab isko banao" hand-off, routing. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class V146EIdeaTest {
    private val app: Context get() = RuntimeEnvironment.getApplication()
    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    companion object {
        val PLAN = """```json
{"idea":"BolCut: bolke video edit karne wala app","problem":"Creators ko 1 reel edit karne mein 1-2 ghante lagte hain, phone pe CapCut mushkil hai","users":"Hindi/Hinglish YouTube + Instagram creators, 16-30, phone-only",
"competitors":[{"name":"CapCut","lacks":"voice se edit nahi, Hindi commands nahi"},{"name":"InShot","lacks":"auto cuts/captions kamzor"},{"name":"VN Editor","lacks":"seekhna padta hai"},{"name":"Descript","lacks":"phone pe nahi, mehenga, Hindi kam"}],
"usp":"Bas bolo: 'silence kaato, captions daalo, b-roll lagao' — Hinglish mein, phone pe","mvp":["Auto silence cut","Hinglish captions","Voice commands for 5 edits","9:16 export"],
"later":["B-roll library","Templates","Cloud sync"],"stack":["Android Kotlin","FFmpeg (free)","Whisper/Vosk offline"],"money":["Free + watermark","Pro ₹99/maheena"],"risks":["CapCut free hai","Phone pe render slow"],
"week":["Day 1: 10 creators se baat","Day 2: waitlist page","Day 3: teaser reel","Day 4: signups dekho","Day 5: silence-cut MVP","Day 6: 5 creators test","Day 7: decide"],
"names":["BolCut","EditBol","KaatoAI","ReelBol","CutKaro"],"tagline":"Bolo, aur reel ready","score":7,"why":"Dard asli hai aur Hindi voice-edit koi nahi deta, par CapCut free hai isliye speed + Hinglish hi jeetega."}
```"""
        val BEST = """{"ideas":[{"idea":"BolCut: voice video editor","why":"creators ka sabse bada dard","score":8},{"idea":"Caption maker","why":"bahut competition","score":6},{"idea":"Dukaan catalogue","why":"sales mushkil","score":7},{"idea":"Flashcards from photo","why":"students har saal","score":7},{"idea":"Gym voice diary","why":"retention kam","score":5}]}"""
    }

    @Before fun setUp() {
        Prefs.init(app); Assistant.init(app); AppCtx.ctx = app; Prefs.apiKey = ""; Prefs.myEmail = ""
        HandsFree.syncForTests = true; HandsFree.lockOverride = false; HfResults.clear()
        EdithVoice.inlineForTests = true; EdithVoice.running = false; EdithVoice.lastFinished = null; ForgeEngine.busy = false
        for (d in listOf("forge", "edith_ideas", "edith")) File(app.filesDir, d).deleteRecursively()
        for (sp in listOf("jarvis_v140", "edith_ideas", "jarvis_v130", AiKeys.PREFS)) app.getSharedPreferences(sp, Context.MODE_PRIVATE).edit().clear().commit()
        EdithIdeas.fetch = LiveInfo.Fetch { url -> if (url.contains("duckduckgo")) JSONObject().put("AbstractText", "Video editing software is used to edit video footage on phones and computers.").put("AbstractSource", "Wikipedia").toString() else "{}" }
    }
    @After fun tearDown() { HandsFree.syncForTests = false; HandsFree.lockOverride = null; EdithVoice.inlineForTests = false; EdithIdeas.aiOverride = null }

    private fun say(text: String): HfResults.R? {
        val r = HfRouter.native(HfText.strip(text), text) ?: return null
        var got: HfResults.R? = null
        HandsFree.run(app, HfTools.byId(r.tool)!!, r.args, text, done = { got = it }); idle()
        return got
    }
    private fun tool(s: String) = V146E.route(HfText.strip(s), s)

    @Test fun parsesPlanAndSpeaksShort() {
        val p = IdeaLab.parse(PLAN, "x", "id1", 5L, listOf("Wikipedia"))!!
        assertEquals("BolCut", p.title); assertEquals(7, p.score); assertEquals(4, p.competitors.size); assertEquals("CapCut", p.competitors[0].name)
        assertEquals(7, p.week.size); assertEquals(5, p.names.size)
        val t = IdeaLab.text(p)
        for (w in listOf("Score: 7/10", "CapCut — kami", "MVP", "Day 7", "Wikipedia")) assertTrue(w, t.contains(w))
        val s = IdeaLab.spoken(p); assertTrue(s, s.startsWith("BolCut: score 7 out of 10") && s.length < 400)
        assertEquals(p, IdeaLab.fromJson(p.toJson())!!.copy(ai = true))
        assertNull(IdeaLab.parse("{\"problem\":\"\"}", "x", "i", 1L))
        assertTrue(IdeaLab.buildRequest(p).contains("Auto silence cut"))
    }

    @Test fun routes() {
        assertEquals("idea_plan", tool("app ka idea hai bolke video edit karne wala, is pe plan banao")!!.tool)
        assertEquals("idea_plan", tool("is idea pe plan bana gym diary voice se")!!.tool)
        assertEquals("idea_plan", tool("mera ek idea hai ki dukaan wale whatsapp se order le")!!.tool)
        assertEquals("idea_best", tool("best app ideas batao")!!.tool)
        assertEquals("idea_best", tool("kuch app idea do creators ke liye")!!.tool)
        assertEquals("idea_best", tool("kya banau samajh nahi aa raha")!!.tool)
        assertEquals("idea_test_page", tool("idea test karo")!!.tool)
        assertEquals("nishant@gmail.com", tool("waitlist page bana, email nishant@gmail.com")!!.args["email"])
        assertEquals("idea_validate", tool("idea result: 300 visitors, 40 signups")!!.tool)
        assertEquals("idea_validate", tool("app banau ya nahi")!!.tool)
        assertEquals("idea_pdf_share", tool("plan ki pdf share karo")!!.tool)
        for (s in listOf("video idea do", "reel ke liye idea do", "youtube content ideas batao", "ab isko banao", "website banao", "ek todo app banao")) assertTrue(s, tool(s)?.tool?.startsWith("idea") != true)
        assertNull(tool("ab isko banao"))                 // no plan yet → not ours
        IdeaStore.save(app, IdeaLab.parse(PLAN, "x", "id1", 5L)!!)
        val r = tool("ab isko banao")!!
        assertEquals("app_build", r.tool); assertTrue(r.args["request"]!!.contains("Auto silence cut"))
        for (id in listOf("idea_plan", "idea_best", "idea_test_page", "idea_validate")) assertEquals(HfTools.Risk.SAFE, HfTools.byId(id)!!.risk)
        assertEquals(HfTools.Risk.CONFIRM, HfTools.byId("idea_pdf_share")!!.risk)
    }

    @Test fun planByVoiceWithAiAndResearch() {
        var asked = ""
        EdithIdeas.aiOverride = { sys, user -> asked = user; assertTrue(sys.contains("strategist")); PLAN }
        val r = say("app ka idea hai bolke video edit karne wala, is pe plan banao")!!
        assertEquals("idea_plan", r.tool); assertEquals("7", r.data["score"])
        assertTrue(asked, asked.contains("bolke video edit karne wala") && asked.contains("Video editing software"))
        val p = IdeaStore.last(app)!!
        assertEquals("BolCut", p.title); assertTrue(p.sources.contains("Wikipedia"))
        val f = File(r.data["file"]!!); assertTrue(f.length() > 1000); assertEquals("%PDF", f.readBytes().copyOfRange(0, 4).toString(Charsets.US_ASCII))
        // opened the card screen
        val next = shadowOf(app as android.app.Application).nextStartedActivity
        assertEquals(IdeaPlanActivity::class.java.name, next.component!!.className)
    }

    @Test fun planWithoutKeyIsAnHonestTemplate() {
        val r = say("mera ek idea hai ki dukaan wale whatsapp se order le")!!
        assertEquals("-1", r.data["score"]); assertTrue(r.text, r.text.contains("AI key nahi"))
        assertTrue(IdeaStore.last(app)!!.week.size == 7)
    }

    @Test fun bestIdeas() {
        EdithIdeas.aiOverride = { _, _ -> BEST }
        val r = say("kuch app idea do creators ke liye")!!
        assertTrue(r.text, r.text.contains("1. BolCut") && r.text.contains("5. Gym"))
        EdithIdeas.aiOverride = null
        val o = say("best app ideas batao students ke liye")!!
        assertTrue(o.text, o.text.contains("offline")); assertEquals(5, IdeaLab.offlineBest("students").size)
        assertTrue(IdeaLab.offlineBest("students").first().idea.contains("flashcards", ignoreCase = true))
    }

    @Test fun waitlistPageThenPublishPick() {
        IdeaStore.save(app, IdeaLab.parse(PLAN, "x", "id1", 5L)!!)
        val ask = say("idea test karo")!!
        assertTrue(ask.text, ask.text.contains("email"))
        val r = say("waitlist page bana, email nishant@gmail.com")!!
        assertEquals("nishant@gmail.com", r.data["email"])
        val site = EdithPublish.lastSite(app)!!
        assertTrue(site.ref.startsWith("edith:")); assertTrue(site.name.contains("BolCut"))
        val html = site.files.getValue("index.html")
        for (w in listOf("action=\"https://formsubmit.co/nishant@gmail.com\"", "type=\"email\"", "Bolo, aur reel ready", "Auto silence cut", "name=\"viewport\"")) assertTrue(w, html.contains(w))
        assertTrue(SitePublish.canPublish(site.files) == null)
        assertTrue(IdeaLab.validEmail("a.b@x.in")); assertTrue(!IdeaLab.validEmail("nahi hai"))
    }

    @Test fun validateVerdicts() {
        assertEquals(IdeaLab.Verdict.BUILD, IdeaLab.verdict(IdeaLab.numbers("idea result: 300 visitors, 40 signups, 12 comments")).first)
        assertEquals(IdeaLab.Verdict.BUILD, IdeaLab.verdict(IdeaLab.numbers("120 signups aaye")).first)
        assertEquals(IdeaLab.Verdict.TWEAK, IdeaLab.verdict(IdeaLab.numbers("50 signups")).first)
        assertEquals(IdeaLab.Verdict.NOT_YET, IdeaLab.verdict(IdeaLab.numbers("2k views, 20 signups")).first)
        assertEquals(2000, IdeaLab.numbers("2k views").views)
        assertTrue(say("idea validate kaise karun")!!.text.contains("checklist"))
        assertEquals("BUILD", say("idea result: 300 visitors, 40 signups")!!.data["verdict"])
    }

    @Test fun handOffBuildsTheMvp() {
        IdeaStore.save(app, IdeaLab.parse(PLAN, "x", "id1", 5L)!!)
        val r = say("ab isko banao")!!
        assertEquals("app_build", r.tool)       // no key → honest "key chahiye", same headless builder
        assertTrue(r.text, r.text.contains("key") || r.text.contains("ready"))
    }
}
