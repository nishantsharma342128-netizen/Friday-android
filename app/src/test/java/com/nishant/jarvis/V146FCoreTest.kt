package com.nishant.jarvis

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.Calendar
import java.util.TimeZone

/** v1.46 FRIDAY + browser/PDF/links — pure parts. Shop parsers run on real pages saved from amazon.in / flipkart.com / Croma's search API (Oct 31, 2026);
 *  Myntra and Meesho blocked the box (403 / maintenance page), so their fixtures follow their embedded-JSON shape (window.__myx / __NEXT_DATA__) — unverified live. */
@org.junit.runner.RunWith(org.robolectric.RobolectricTestRunner::class)
@org.robolectric.annotation.Config(sdk = [35])
class V146FCoreTest {
    private fun fx(n: String) = (javaClass.classLoader!!.getResourceAsStream("v146f/$n") ?: File("src/test/resources/v146f/$n").inputStream()).bufferedReader().readText()
    private val IST = TimeZone.getTimeZone("Asia/Kolkata")
    private fun at(y: Int, mo: Int, d: Int, h: Int, mi: Int) = Calendar.getInstance(IST).apply { set(y, mo - 1, d, h, mi, 0); set(Calendar.MILLISECOND, 0) }.timeInMillis

    // ---------------------------------------------------------------- phrases
    @Test fun phraseParsing() {
        assertEquals(15000, V146FText.price("is phone ka price 15000 se kam ho to batana"))
        assertEquals(15000, V146FText.price("15k ke neeche aaye to bata dena"))
        assertEquals(15000, V146FText.price("₹15,000 se kam"))
        assertEquals(150000, V146FText.price("1.5 lakh se kam"))
        assertEquals(12000, V146FText.price("12 hazar ke andar"))
        assertEquals("", V146FText.product("is phone ka price 15000 se kam ho to batana"))
        assertEquals("redmi note 13", V146FText.product("redmi note 13 ka price 14000 se neeche aaye to alert karna"))
        assertEquals("boat airdopes", V146FText.product("boat airdopes sabse sasta kahan hai"))
        assertEquals("redmi note 13", V146FText.product("redmi note 13 ka price sab site pe compare karo"))
        assertEquals(10, V146FText.count("is pdf se 10 flashcards bana", 5))
        assertEquals(5, V146FText.count("paanch sawal ka quiz lo", 3))
        assertEquals(10, V146FText.count("flashcards bana", 10))
        assertEquals("cricket", V146FText.topic("cricket pe creator reel bana"))
        assertEquals("ai tools", V146FText.topic("ai tools topic pe cartoon short banao")); assertEquals("ai tools", V146FText.topic("cartoon short banao topic ai tools"))
        assertEquals("diwali offer", V146FText.topic("creator reel bana topic: diwali offer"))
        assertEquals("https://www.instagram.com/reel/C9abcDEF12/", V146FText.url("is reel ka transcript www.instagram.com/reel/C9abcDEF12/"))
        assertEquals("bhai bakwas video", V146FText.commentOf("is comment ka reply likho bhai bakwas video"))
        assertEquals("nice video bro", V146FText.commentOf("comment ka jawab do nice video bro"))
        assertEquals("jbl speaker", V146FText.product("jbl speaker 3k se kam ho jaye to bata dena price"))
        assertEquals("samsung m35", V146FText.product("samsung m35 kahan sasta milega"))
        assertEquals(listOf("amazon", "flipkart"), V146FText.sitesIn("amazon aur flipkart pe compare karo"))
    }

    // ---------------------------------------------------------------- today's videos
    @Test fun todaysVideosPicked() {
        val now = at(2026, 10, 31, 18, 0)
        val day = V146FMedia.dayRange("gallery ki aaj ki videos se reel bana", now, IST)
        assertEquals(at(2026, 10, 31, 0, 0), day.first); assertEquals(at(2026, 11, 1, 0, 0), day.second)
        val kal = V146FMedia.dayRange("kal ki videos se reel bana", now, IST)
        assertEquals(at(2026, 10, 30, 0, 0), kal.first)
        val vids = listOf(
            V146FMedia.Vid(1, "u1", "yesterday.mp4", at(2026, 10, 30, 22, 0), 20_000),
            V146FMedia.Vid(2, "u2", "morning.mp4", at(2026, 10, 31, 9, 0), 15_000),
            V146FMedia.Vid(3, "u3", "tiny.mp4", at(2026, 10, 31, 10, 0), 800),           // too short
            V146FMedia.Vid(4, "u4", "lecture.mp4", at(2026, 10, 31, 11, 0), 3_600_000), // too long
            V146FMedia.Vid(5, "u5", "evening.mp4", at(2026, 10, 31, 17, 0), 40_000),
            V146FMedia.Vid(6, "u6", "noon.mp4", at(2026, 10, 31, 12, 0), 9_000))
        assertEquals(listOf("morning.mp4", "noon.mp4", "evening.mp4"), V146FMedia.pick(vids, day).map { it.name })
        assertEquals(listOf("noon.mp4", "evening.mp4"), V146FMedia.pick(vids, day, 2).map { it.name })
        assertEquals(listOf("yesterday.mp4"), V146FMedia.pick(vids, kal).map { it.name })
        val many = (0 until 14).map { V146FMedia.Vid(100L + it, "m$it", "c$it.mp4", at(2026, 10, 31, 6, it), 5_000) }
        assertEquals(10, V146FMedia.pick(many, day).size)
    }

    // ---------------------------------------------------------------- shop parsers on real saved pages
    @Test fun parsesRealAmazonFlipkartCroma() {
        val a = V146FShop.amazon(fx("amazon_search.html"))
        assertTrue("amazon ${a.size}", a.size >= 5)
        assertEquals(27990, a[0].price); assertTrue(a[0].title.startsWith("Redmi Note 13 5G")); assertTrue(a[0].url.startsWith("https://www.amazon.in/") && a[0].url.contains("/dp/B0CQPGF6SY"))
        val f = V146FShop.flipkart(fx("flipkart_search.html"))
        assertTrue("flipkart ${f.size}", f.size >= 6)
        assertEquals(27999, f[0].price); assertEquals("REDMI Note 13 5G (Stealth Black, 256 GB)", f[0].title)
        assertEquals(14399, f[1].price)
        val c = V146FShop.croma(fx("croma_search.json"))
        assertEquals(6, c.size); assertEquals(27999, c[0].price); assertTrue(c[0].url.startsWith("https://www.croma.com/redmi-note-17"))
        val m = V146FShop.myntra(fx("myntra_search.html")); assertEquals(listOf(899, 1249, 2299), m.map { it.price }); assertTrue(m[0].url.startsWith("https://www.myntra.com/"))
        val s = V146FShop.meesho(fx("meesho_search.html")); assertEquals(listOf(279, 349, 499), s.map { it.price }); assertEquals("Women Rayon Kurti", s[0].title)
        assertTrue(V146FShop.parse("amazon", "<html>captcha</html>").isEmpty()); assertTrue(V146FShop.parse("croma", "not json").isEmpty())
    }

    @Test fun compareCheapestFirstAndRelevant() {
        val q = "redmi note 13"
        val by = mapOf("amazon" to V146FShop.amazon(fx("amazon_search.html")), "flipkart" to V146FShop.flipkart(fx("flipkart_search.html")), "croma" to V146FShop.croma(fx("croma_search.json")))
        val best = V146FShop.compare(q, by)
        assertEquals(listOf("flipkart", "amazon"), best.map { it.site })             // Croma returned only "Note 17" → not relevant to "note 13"
        assertEquals(13980, best[0].price)
        assertTrue(best.zipWithNext().all { it.first.price <= it.second.price })
        assertFalse(V146FShop.relevant(V146FShop.Offer("amazon", "Back Cover for Redmi Note 13 5G", 199, ""), q))
        assertTrue(V146FShop.relevant(V146FShop.Offer("amazon", "Redmi Note 13 5G (Black, 128GB)", 16000, ""), q))
        val (text, spoken) = V146FShop.report(q, best, listOf("croma"))
        assertTrue(text, text.contains("1. Flipkart — ₹13,980")); assertTrue(text.contains("Croma se result nahi mila"))
        assertTrue(spoken, spoken.startsWith("Sabse sasta Flipkart pe 13980 rupaye"))
        assertEquals("₹1,49,999", V146FShop.rs(149999)); assertEquals("₹999", V146FShop.rs(999))
        assertEquals(listOf("amazon", "flipkart", "myntra", "meesho"), V146FShop.defaultSites("women kurti"))
        assertEquals(listOf("amazon", "flipkart", "croma"), V146FShop.defaultSites("redmi note 13"))
        assertTrue(V146FShop.searchUrl("croma", "redmi note 13").startsWith("https://api.croma.com/searchservices/v1/search?currentPage=0&query=redmi+note+13"))
        assertTrue(V146FShop.pageUrl("croma", "x").startsWith("https://www.croma.com/searchB?q=x"))
    }

    // ---------------------------------------------------------------- price watch
    @Test fun priceWatchDecisions() {
        val t0 = at(2026, 10, 31, 12, 0)
        val w = V146FWatch.Watch("w1", "redmi note 13", listOf("amazon", "flipkart"), 15000, t0)
        val above = listOf(V146FShop.Offer("amazon", "Redmi Note 13", 16999, ""))
        val (o1, w1) = V146FWatch.decide(w, above, t0 + 3_600_000)
        assertTrue(o1 is V146FWatch.Outcome.Above); assertEquals(16999, w1.lastPrice); assertEquals(0L, w1.hitAt)
        val below = listOf(V146FShop.Offer("flipkart", "Redmi Note 13", 14399, "https://x"), V146FShop.Offer("amazon", "Redmi Note 13", 16999, ""))
        val (o2, w2) = V146FWatch.decide(w1, below, t0 + 7_200_000)
        assertTrue(o2 is V146FWatch.Outcome.Hit); assertEquals(14399, (o2 as V146FWatch.Outcome.Hit).offer.price); assertTrue(w2.hitAt > 0)
        val (o3, _) = V146FWatch.decide(w2, below, t0 + 10_800_000)                      // no second ping inside 24 h
        assertTrue(o3 is V146FWatch.Outcome.Above)
        val (o4, _) = V146FWatch.decide(w2, below, w2.hitAt + 25 * 3_600_000L)
        assertTrue(o4 is V146FWatch.Outcome.Hit)
        val (o5, _) = V146FWatch.decide(w, below, t0 + 31L * 86_400_000L)
        assertEquals(V146FWatch.Outcome.Expired, o5)
        val (o6, w6) = V146FWatch.decide(w, emptyList(), t0 + 1000)                       // site failed: keeps the last price
        assertTrue(o6 is V146FWatch.Outcome.Above); assertEquals(0, w6.lastPrice)
        val back = V146FWatch.fromJson(V146FWatch.toJson(listOf(w2, w)))
        assertEquals(listOf(w2, w), back)
        assertTrue(V146FWatch.hitText(w, (o2).offer).contains("₹14,399"))
        assertTrue(V146FWatch.list(listOf(w2)).contains("abhi ₹14,399 (Flipkart)"))
        assertTrue(V146FWatch.fromJson("garbage").isEmpty())
    }

    // ---------------------------------------------------------------- flashcards + quiz
    private val NOTES = """Photosynthesis is the process by which green plants make food using sunlight, water and carbon dioxide. Chlorophyll is the green pigment that absorbs sunlight in the leaves.
        The mitochondria is known as the powerhouse of the cell. Osmosis: movement of water molecules through a semi-permeable membrane from low to high solute concentration.
        The French Revolution began in 1789 and changed the politics of Europe for ever. Newton published the laws of motion in his famous book Principia in 1687.
        A cell that has no nucleus is called a prokaryotic cell. Water boils at 100 degrees Celsius at sea level under normal pressure."""
    @Test fun offlineFlashcards() {
        val cs = V146FCards.flashcards(NOTES, 10)
        assertTrue("cards ${cs.size}", cs.size >= 7)
        val qa = cs.associate { it.q to it.a }
        assertEquals("the process by which green plants make food using sunlight, water and carbon dioxide", qa["Photosynthesis kya hai?"])
        assertEquals("the green pigment that absorbs sunlight in the leaves", qa["Chlorophyll kya hai?"])
        assertEquals("movement of water molecules through a semi-permeable membrane from low to high solute concentration", qa["Osmosis kya hai?"])
        assertTrue(cs.any { it.q.startsWith("Khaali jagah bharo") && it.a == "1789" })
        assertTrue(cs.all { it.q.isNotBlank() && it.a.isNotBlank() })
        assertEquals(3, V146FCards.flashcards(NOTES, 3).size)
        assertTrue(V146FCards.flashcards("", 5).isEmpty())
        val ai = V146FCards.parseAi("Sure!\n```json\n[{\"q\":\"DNA kya hai?\",\"a\":\"genetic material\"},{\"question\":\"RNA?\",\"answer\":\"messenger\"}]\n```")
        assertEquals(listOf(V146FCards.Card("DNA kya hai?", "genetic material"), V146FCards.Card("RNA?", "messenger")), ai)
        assertEquals(2, V146FCards.parseAi("Q: Capital of India?\nA: New Delhi\nQ: 2+2?\nA: 4").size)
        assertTrue(V146FCards.render(ai).contains("1. ❓ DNA kya hai?\n   ✅ genetic material"))
    }
    @Test fun quizGradesByVoice() {
        assertTrue(V146FCards.check("1789 mein", "1789"))
        assertTrue(V146FCards.check("green pigment hai jo sunlight absorb karta", "the green pigment that absorbs sunlight in the leaves"))
        assertTrue(V146FCards.check("mitochondria", "Mitochondria"))
        assertFalse(V146FCards.check("pata nahi", "1789"))
        assertFalse(V146FCards.check("nucleus", "the green pigment that absorbs sunlight in the leaves"))
        val q = V146FCards.Quiz(listOf(V146FCards.Card("Q1?", "1789"), V146FCards.Card("Q2?", "chlorophyll pigment")))
        assertEquals("Sawal 1/2: Q1?", q.question())
        val (t1, s1) = q.answer("1789")
        assertTrue(t1.startsWith("✅ Sahi!")); assertTrue(s1.contains("Sawal 2/2: Q2?"))
        val (t2, s2) = q.answer("skip")
        assertTrue(t2.contains("❌ Sahi jawab: chlorophyll pigment")); assertTrue(t2.contains("Quiz khatam: 1/2")); assertTrue(q.done); assertTrue(s2.contains("1 mein se 2"))
    }

    // ---------------------------------------------------------------- comment / plan / post / insta
    @Test fun commentRepliesOffline() {
        assertEquals(V146FComment.Mood.HATE, V146FComment.mood("bhai bakwas video"))
        assertEquals(V146FComment.Mood.QUESTION, V146FComment.mood("ye app kaise banaya?"))
        assertEquals(V146FComment.Mood.PRAISE, V146FComment.mood("mast video bhai 🔥"))
        assertEquals(V146FComment.Mood.REQUEST, V146FComment.mood("part 2 banao please"))
        for (c in listOf("bhai bakwas video", "nice", "kab aayega next", "hmm")) assertEquals(3, V146FComment.offline(c).size)
        assertEquals(listOf("Thanks bhai! 🙌", "Shukriya ❤️", "Next video jald 🔥"), V146FComment.parseAi("1. Thanks bhai! 🙌\n2) \"Shukriya ❤️\"\n- Next video jald 🔥\n"))
    }
    @Test fun weekPlanAndPostWords() {
        val now = at(2026, 10, 31, 19, 0)
        val w = V146FPlan.week("tech", now, 18, 0, 7, IST)
        assertEquals(7, w.size); assertEquals(at(2026, 11, 1, 18, 0), w[0].at); assertEquals(at(2026, 11, 7, 18, 0), w[6].at)
        assertTrue(w[0].idea.contains("tech"))
        assertEquals(at(2026, 10, 31, 20, 0), V146FPlan.week("x", now, 20, 0, 1, IST)[0].at)   // later today is still ahead
        assertEquals(19 to 0, V146FPlan.hour("roz 7 baje")); assertEquals(7 to 30, V146FPlan.hour("subah 7:30 baje")); assertEquals(18 to 0, V146FPlan.hour("plan bana"))
        assertEquals("6 baje", V146FPost.hourWord(at(2026, 10, 31, 18, 0), IST)); assertEquals("saadhe 7 baje", V146FPost.hourWord(at(2026, 10, 31, 19, 30), IST))
        assertEquals("Boss, 6 baje wali reel post karne ka time. Notification pe Share dabao, caption copy hai.", V146FPost.spoken(at(2026, 10, 31, 18, 0), listOf(PostPlatform.IG), IST))
        assertTrue(V146FPost.spoken(at(2026, 10, 31, 18, 0), listOf(PostPlatform.YT), IST).contains("wali short"))
    }
    @Test fun instagramEmbedCaption() {
        assertEquals("C9abcDEF12", V146FInsta.code("https://www.instagram.com/reel/C9abcDEF12/?igsh=xyz"))
        assertEquals("C9abcDEF12", V146FInsta.code("https://instagram.com/nishant/p/C9abcDEF12"))
        assertNull(V146FInsta.code("https://youtu.be/abc"))
        val e = V146FInsta.parseEmbed(fx("insta_embed.html"))
        assertNotNull(e); assertEquals("techwithnishant", e!!.user)
        assertTrue(e.caption, e.caption.startsWith("3 AI tools jo har student ko pata hone chahiye 🔥"))
        assertTrue(e.caption.contains("#aitools"))
        val j = V146FInsta.parseEmbed("""{"shortcode_media":{"owner":{"username":"abc"},"edge_media_to_caption":{"edges":[{"node":{"text":"Line one\nLine two \u2764"}}]}}}""")
        assertEquals("abc", j!!.user); assertEquals("Line one\nLine two ❤", j.caption)
        assertNull(V146FInsta.parseEmbed("<html><title>Instagram</title></html>"))
        assertTrue(V146FInsta.honest(null).contains("transcript"))
        assertTrue(V146FInsta.honest(e).contains("Sach: reel mein jo bola gaya"))
    }
}
