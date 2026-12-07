package com.nishant.jarvis

import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayInputStream
import java.io.File
import java.util.zip.ZipInputStream

/** v1.30 Part 3+4 — JARVIS Browser agent on real page snapshots (agent.js run in headless Chrome on the box, 2026-10-30) + publish. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class V130BrowserTest {
    private fun fx(n: String) = BrowserAgent.parseSnap(File("src/test/resources/v130/$n.json").readText())

    @Test fun goals() {
        val g = BrowserAgent.parseGoal("Flipkart pe 500 ke andar earphones dhoondh")
        assertEquals("flipkart", g.site?.id); assertEquals("earphones", g.query); assertEquals(500, g.max); assertNull(g.min)
        assertTrue(BrowserAgent.startUrl(g)!!.contains("facets.price_range.to%3D500"))
        val a = BrowserAgent.parseGoal("amazon pe 1000 se 2000 ke beech bluetooth speaker dikhao")
        assertEquals("amazon", a.site?.id); assertEquals(1000, a.min); assertEquals(2000, a.max); assertEquals("bluetooth speaker", a.query)
        assertTrue(BrowserAgent.startUrl(a)!!.contains("p_36%3A100000-200000"))
        val c = BrowserAgent.parseGoal("sabse sasta phone cover under 300")
        assertEquals("flipkart", c.site?.id); assertTrue(c.cheapest); assertEquals(300, c.max); assertEquals("phone cover", c.query)
        assertEquals(1500, BrowserAgent.parseGoal("myntra pe 1.5k tak shoes").max)
        val y = BrowserAgent.parseGoal("youtube pe arijit singh songs search karo"); assertEquals("youtube", y.site?.id); assertFalse(y.shopping)
        assertNull(BrowserAgent.parseGoal("is form mein mera naam bhar do").site)
    }

    @Test fun realFlipkartAndAmazon() {
        val f = fx("flipkart"); assertFalse(f.captcha); assertTrue(f.products.size >= 5)
        val g = BrowserAgent.parseGoal("Flipkart pe 500 ke andar earphones dhoondh")
        val fl = BrowserAgent.filter(f.products, g); assertTrue(fl.size >= 5); assertTrue(fl.all { it.price!! <= 500 })
        val rep = BrowserAgent.report(g, fl, "Flipkart"); assertTrue(rep, rep.contains("₹") && rep.contains("1."))
        val am = fx("amazon"); assertTrue(am.products.size >= 10)
        assertTrue(am.products.all { it.link.contains("/dp/") }); assertTrue(am.products.count { it.rating != null } >= 5)
        val ag = BrowserAgent.parseGoal("amazon pe 500 ke andar earphones"); val af = BrowserAgent.filter(am.products, ag)
        assertTrue(af.size >= 5); assertTrue(af.all { it.price!! <= 500 && it.title.lowercase().contains("earphone") })
        val cheap = BrowserAgent.filter(am.products, ag.copy(cheapest = true)); assertEquals(cheap.minOf { it.price!! }, cheap.first().price!!, 0.01)
    }

    @Test fun hardRules() {
        val gh = fx("github_login"); assertTrue(gh.login)
        val pw = gh.elements.first { it.secret }
        assertTrue(BrowserAgent.guard(BrowserAgent.Action("type", pw.i, "hunter2"), gh) is BrowserAgent.Guard.Block)
        val form = fx("form"); val submit = form.elements.first { it.risky }
        assertTrue(BrowserAgent.guard(BrowserAgent.Action("click", submit.i), form) is BrowserAgent.Guard.Confirm)
        val name = form.elements.first { it.name == "custname" }
        assertEquals(BrowserAgent.Guard.Ok, BrowserAgent.guard(BrowserAgent.Action("type", name.i, "Nishant"), form))
        assertTrue(BrowserAgent.guard(BrowserAgent.Action("type", name.i, "4111111111111111"), form) is BrowserAgent.Guard.Block)
        val cap = fx("recaptcha"); assertTrue(cap.captcha)
        assertTrue(BrowserAgent.guard(BrowserAgent.Action("click", cap.elements.first().i), cap) is BrowserAgent.Guard.Block)
        assertEquals(BrowserAgent.Guard.Ok, BrowserAgent.guard(BrowserAgent.Action("ask_user", say = "captcha"), cap))
    }

    @Test fun llmLoopPieces() {
        val s = fx("wiki_search")
        assertTrue(s.text.contains("Chandrayaan")); assertTrue(s.url.contains("search=Chandrayaan-3"))
        val p = BrowserAgent.prompt("Chandrayaan 3 kab launch hua", s, listOf("typed 'Chandrayaan-3' in [4]"))
        assertTrue(p.contains("GOAL:") && p.contains("ELEMENTS:") && p.contains("PAGE TEXT:") && p.contains("typed"))
        assertEquals("click", BrowserAgent.parseAction("Sure! {\"action\":\"click\",\"i\":\"12\",\"say\":\"pehla result\"}")?.kind)
        assertEquals("12", BrowserAgent.parseAction("{\"action\":\"click\",\"i\":12}")?.i)
        assertNull(BrowserAgent.parseAction("{\"action\":\"rm\"}")); assertNull(BrowserAgent.parseAction("no json"))
        assertTrue(BrowserAgent.system().contains("never type passwords"))
        assertTrue(BrowserAgent.offlineSummary("T", "short\n" + "A long paragraph about the mission that has enough words to count as content here. ".repeat(2)).contains("•"))
        assertTrue(BrowserAgent.looksPdf("https://x.org/a/b.pdf?x=1")); assertTrue(BrowserAgent.looksPdf("https://x.org/d", "application/pdf")); assertFalse(BrowserAgent.looksPdf("https://x.org/pdf-tools"))
    }

    @Test fun intents() {
        listOf("Flipkart pe 500 ke andar earphones dhoondh", "amazon pe sabse sasta charger dikhao", "browser mein jaa ke form bhar").forEach { assertTrue(it, BrowserIntent.isAgent(HomeText.norm(it))) }
        assertFalse(BrowserIntent.isAgent("flipkart ka share price")); assertTrue(BrowserIntent.isOpen("jarvis browser khol"))
        assertTrue(BrowserIntent.isPageSummary("is page ka summary de")); assertTrue(BrowserIntent.isPagePdf("ye pdf padh"))
    }

    @Test fun publishZip() {
        val files = CodeTemplates.files("html") + mapOf(".env" to "KEY=x", "server.py" to "x", "img/logo.svg" to "<svg/>")
        val names = ArrayList<String>(); ZipInputStream(ByteArrayInputStream(SitePublish.zipFlat(files))).use { z -> while (true) names.add((z.nextEntry ?: break).name) }
        assertEquals(listOf("img/logo.svg", "index.html", "script.js", "style.css"), names)   // index.html at the root, no .env / server code
        assertNull(SitePublish.canPublish(files)); assertNotNull(SitePublish.canPublish(mapOf("main.py" to "x"))); assertNotNull(SitePublish.canPublish(mapOf("home.html" to "x")))
        // what Netlify Drop showed on the box (anonymous drop, 2026-10-30)
        val s = SitePublish.parseStatus("""{"url":"https://gorgeous-melba-5106c3.netlify.app","anon":true,"password":"My-Drop-Site","loggedOut":true}""")
        assertTrue(s.anon); val t = SitePublish.liveText(s); assertTrue(t.contains("netlify.app") && t.contains("Claim this site") && t.contains("My-Drop-Site"))
        assertTrue(SitePublish.liveText(s.copy(anon = false)).contains("hamesha live"))
    }
}
