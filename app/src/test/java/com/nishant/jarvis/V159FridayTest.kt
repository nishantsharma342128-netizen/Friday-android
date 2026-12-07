package com.nishant.jarvis

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/** v1.59 FRIDAY: trend radar parsers (fixtures saved from the box Nov 2, 2026), idea engine, carousel plan, faceless routing, phrases. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class V159FridayTest {
    private fun res(n: String): String = listOf("src/test/resources/v159/$n", "app/src/test/resources/v159/$n").map { File(it) }.first { it.isFile }.readText()

    @Test fun trendParsersOnSavedFixtures() {
        val hn = TrendRadar.hn(res("hn.json"))
        assertEquals(30, hn.size); assertTrue(hn.all { it.title.isNotBlank() && it.url.startsWith("http") && it.why.contains("points") })
        val gh = TrendRadar.github(res("gh_trending.html"))
        assertEquals(17, gh.size); assertTrue(gh.first().url.startsWith("https://github.com/")); assertTrue(gh.any { it.why.contains("stars") })
        assertTrue(gh.first { it.url.endsWith("/browser") }.title.startsWith("browser: Lightpanda"))
        val dv = TrendRadar.devto(res("devto.json")); assertTrue(dv.size >= 10); assertTrue(dv.all { it.source == "dev.to" })
        val rd = TrendRadar.reddit("""{"data":{"children":[{"data":{"title":"New open-source LLM beats GPT on code","ups":1234,"subreddit":"LocalLLaMA","permalink":"/r/LocalLLaMA/comments/x/y/","over_18":false}},{"data":{"title":"nsfw","ups":9,"subreddit":"x","permalink":"/","over_18":true}}]}}""")
        assertEquals(1, rd.size); assertEquals("Reddit r/LocalLLaMA", rd[0].source)
        assertTrue(TrendRadar.hn("not json").isEmpty()); assertTrue(TrendRadar.github("<html></html>").isEmpty())
        val merged = TrendRadar.merge(listOf(gh, hn, dv, rd), 8)
        assertEquals(8, merged.size); assertTrue(merged.all { TrendRadar.inNiche(it.title) })
        assertTrue(merged.take(4).map { it.source }.toSet().size >= 3)   // sources mixed, not one site
        assertTrue(merged.all { it.angle.isNotBlank() && it.why.isNotBlank() })
        val enc = TrendRadar.encode(merged, 1000L); val (at, back) = TrendRadar.decode(enc)
        assertEquals(1000L, at); assertEquals(merged, back)
        assertTrue(TrendRadar.fresh(1000L, 1000L + 2 * 3_600_000L)); assertFalse(TrendRadar.fresh(1000L, 1000L + 4 * 3_600_000L))
        assertTrue(TrendRadar.spoken(merged).startsWith("Aaj coding aur AI mein"))
    }

    @Test fun ideaEngineShape() {
        val ups = StudioRss.youtube(res("yt_feed.xml"))
        assertTrue(ups.isNotEmpty()); assertTrue(ups.any { it.views > 0 })
        val best = ReelIdeas.best(ups); assertTrue(best.size in 1..3); assertTrue(best.zipWithNext().all { (a, b) -> a.views >= b.views })
        val trends = TrendRadar.merge(listOf(TrendRadar.github(res("gh_trending.html")), TrendRadar.hn(res("hn.json"))), 8)
        val ideas = ReelIdeas.local(ups, trends, seed = 3)
        assertEquals(5, ideas.size)
        assertTrue(ideas.all { it.hook.length in 6..140 && it.angle.isNotBlank() && it.topic.isNotBlank() })
        assertTrue(ideas.any { it.basedOn == "Tumhari best video" }); assertTrue(ideas.any { it.basedOn != "Tumhari best video" && it.basedOn != "Evergreen" })
        assertEquals(5, ReelIdeas.local(emptyList(), emptyList()).size)   // offline: evergreen fill
        val ai = ReelIdeas.parseAi("""```json
{"ideas":[{"hook":"Ye AI tool free hai aur kisi ko pata nahi","angle":"Phone pe demo","topic":"Free AI tool","based_on":"trend"},{"hook":"x","angle":"too short"}]}```""")
        assertEquals(1, ai.size)
        val merged = ReelIdeas.merge(ai, ideas); assertEquals(5, merged.size); assertEquals("Free AI tool", merged.first().topic)
        val st = ReelIdeas.toStudio(merged.first()); assertEquals(merged.first().hook, st.hook); assertEquals(StudioIdeas.Format.REEL, st.format)
        assertTrue(ReelIdeas.aiPrompt(ups, trends, "coding").contains("exactly 5"))
    }

    @Test fun carouselPlanAndSlides() {
        val ig = StudioChannels.byId(StudioChannels.DEFAULTS, StudioChannels.INSTA)
        for (t in listOf("CSS Flexbox", "Python list comprehension", "Termux basics", "AI agents")) {
            val p = StudioPacks.instaPack(t, ig)
            assertTrue(p.slides.size in CarouselPlan.MIN..CarouselPlan.MAX)
            assertEquals(StudioPacks.SlideKind.COVER, p.slides.first().kind); assertEquals(StudioPacks.SlideKind.CTA, p.slides.last().kind)
            assertEquals((1..p.slides.size).toList(), p.slides.map { it.n })
            assertTrue(p.slides.none { GuardText.EMOJI.containsMatchIn(it.title + it.body) })
            for (s in p.slides) { val b = CarouselRender.render(s, p.slides.size, ig.handle); assertEquals(1080, b.width); assertEquals(1350, b.height) }
        }
        val long = (1..14).map { StudioPacks.Slide(it, "P$it", "b", StudioPacks.SlideKind.POINT) }
        assertEquals(10, CarouselPlan.normalize(long, "x", "@h").size)
        val short = listOf(StudioPacks.Slide(1, "Only one", "b ➡️", StudioPacks.SlideKind.POINT))
        val n = CarouselPlan.normalize(short, "Git", "@h"); assertEquals(5, n.size); assertEquals("Git", n.first().title); assertEquals("b", n[1].body)
        assertEquals("python loops", CarouselPlan.topic("python loops pe carousel bana"))
        assertEquals("css grid", CarouselPlan.topic("carousel bana do css grid pe"))
        assertEquals("git basics", CarouselPlan.topic("insta carousel: git basics"))
    }

    @Test fun studioPhrasesRouteToTheRightThing() {
        fun m(t: String) = StudioCommands.match(t)
        for (t in listOf("aaj kya trend ho raha hai", "coding AI trends batao", "AI mein kya trending hai", "trend radar kholo", "friday aaj kya tranding hai coding mein", "what's trending in AI today"))
            assertTrue("$t -> ${m(t)}", m(t) is StudioCommands.Op.Trends)
        for (t in listOf("trending gaane chala", "trending wallpaper laga do", "youtube pe trending video chala", "aaj ki news sunao"))
            assertFalse("$t stolen", m(t) is StudioCommands.Op.Trends)
        for (t in listOf("aaj ke reel ideas do", "5 reel ideas", "content ideas batao", "aaj ka video idea do", "kya reel banau aaj"))
            assertTrue("$t -> ${m(t)}", m(t) is StudioCommands.Op.Ideas)
        assertNull(m("best app ideas do"))   // EDITH's Idea Lab keeps app ideas
        val c = m("python loops pe carousel bana")
        assertTrue(c is StudioCommands.Op.Insta); c as StudioCommands.Op.Insta; assertTrue(c.carousel); assertEquals("python loops", c.topic)
        assertTrue(m("insta pack bana CSS grid") is StudioCommands.Op.Insta)
    }

    @Test fun facelessTopicGoesIntoTheExistingReelPipeline() {
        for (t in listOf("python loops pe faceless video bana", "AI tools topic pe faceless video banao", "friday cricket pe faceless short bana do")) {
            val r = HfRouter.route(t)
            assertNotNull(t, r); assertEquals(t, "friday_creator_reel", r!!.tool); assertEquals("cartoon", r.args["style"])
            assertTrue(t, FacelessPlan.isTopicVideo(t, r.args["topic"].orEmpty().ifBlank { "x" }))
        }
        assertFalse(FacelessPlan.isTopicVideo("meri latest video se faceless reel bana", "x"))
        assertFalse(FacelessPlan.isTopicVideo("cricket pe creator reel bana", "cricket"))
        assertFalse(FacelessPlan.isTopicVideo("faceless video bana", ""))
        val s = FacelessPlan.parse("""{"title":"Python loops","lines":["Loop kya hai? 20 sec mein samjho 🚀","for loop ek list pe chalta hai","while loop condition tak chalta hai","break se bahar niklo","Aaj hi try karo","Follow karo"],"keywords":["python code","laptop screen","phone typing"]}""")
        assertNotNull(s); s!!; assertEquals(6, s.lines.size); assertFalse(s.text.contains("🚀")); assertEquals(3, s.keywords.size); assertTrue(s.seconds >= 8)
        assertNull(FacelessPlan.parse("""{"lines":["a","b"]}"""))
        val wiki = FacelessPlan.wikiExtract(res("wiki.json")); assertTrue(wiki.contains("Python"))
        val off = FacelessPlan.offline("Python", wiki); assertTrue(off.lines.size >= 4); assertTrue(off.lines.last().contains("follow"))
        assertTrue(FacelessPlan.prompt("Python", wiki).contains("Facts you may use"))
        assertEquals("Python (programming language)", FacelessPlan.wikiTitle("""["python",["Python (programming language)"],[""],["https://x"]]"""))
    }
}
