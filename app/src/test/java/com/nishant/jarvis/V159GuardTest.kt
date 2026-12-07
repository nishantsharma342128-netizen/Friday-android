package com.nishant.jarvis

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** v1.59 EDITH design floor + hacker check (pure). */
class V159GuardTest {
    private val badHtml = """<!DOCTYPE html><html><head><meta charset="utf-8"><title>X</title>
<script src="http://cdn.example.com/lib.js"></script><link rel="stylesheet" href="style.css"></head>
<body><section class="hero"><p class="eyebrow uppercase tracking-widest">NEW LAUNCH</p><h1>Build apps 🚀 fast</h1>
<p>Our amazing platform helps you build beautiful apps with zero effort and it is trusted by thousands of developers all around the world who love our product and keep coming back every single day for more features and more fun and more speed.</p>
<a href="#" class="btn">Start ✨ now 🔥</a></section>
<div class="card"><div class="card feature">Inner</div></div>
<div class="browser-window"><span class="dot"></span></div>
<section class="testimonials"><p>Trusted by 10,000+ developers ★★★★★</p></section>
<p class="meta">Mumbai · 2026 · Free</p>
<a href="https://github.com" target="_blank">GitHub</a>
<input id="q"><div id="out"></div>
<script src="app.js"></script></body></html>"""
    private val badCss = """:root { }
.hero { background: linear-gradient(135deg, #7c3aed, #3b82f6); overflow-x: hidden; width: 100vw; }
.btn { transition: all .3s ease; background: #ff0000; color: #fff; border: 1px solid #000; }
.label { text-transform: uppercase; letter-spacing: .2em; }
@keyframes grow { from { width: 0 } to { width: 100% } }
"""
    private val badJs = """const API_KEY = "AIzaSyA1234567890abcdefghijklmnopqrstuv";
const password = "hunter2secret";
document.getElementById('q').addEventListener('input', e => { document.getElementById('out').innerHTML = `<b>${'$'}{e.target.value}</b>`; });
eval('1+1');
localStorage.setItem('user_password', 'x');
"""
    private val bad = mapOf("index.html" to badHtml, "style.css" to badCss, "app.js" to badJs, "debug.html" to "<p>debug</p>")

    private val cleanHtml = """<!DOCTYPE html><html lang="en"><head><meta charset="utf-8">
<meta http-equiv="Content-Security-Policy" content="default-src 'self'; script-src 'self' 'unsafe-inline'; style-src 'self' 'unsafe-inline'; object-src 'none'; base-uri 'self'">
<title>Chai Point</title><link rel="stylesheet" href="style.css"></head>
<body><main><section class="hero"><h1>Chai that tastes like home</h1><p>Fresh kulhad chai in Kanpur, open 7 to 11.</p><a class="btn" href="#menu">See the menu</a></section>
<section id="menu"><h2>Menu</h2><ul><li>Masala chai</li><li>Ginger chai</li></ul></section>
<a href="https://instagram.com/chai" target="_blank" rel="noopener noreferrer">Instagram</a></main>
<script src="app.js"></script></body></html>"""
    private val cleanCss = """:root { --bg: #F4EEE6; --ink: #2F2A24; --accent: #6E8B3D; --max: 1120px; }
body { background: var(--bg); color: var(--ink); overflow-x: clip; }
main { max-width: var(--max); margin-inline: auto; }
.btn { background: var(--accent); color: var(--bg); transition: opacity .2s ease, transform .2s ease; }
:where(a, button):focus-visible { outline: 3px solid var(--accent); }
@media (prefers-reduced-motion: reduce) { * { transition: none !important; } }
"""
    private val cleanJs = """function esc(s) { return String(s).replace(/[&<>"']/g, c => '&#' + c.charCodeAt(0) + ';'); }
const list = document.querySelector('#menu ul');
['Lemon tea'].forEach(t => { const li = document.createElement('li'); li.textContent = t; list.appendChild(li); });
document.querySelector('.btn').addEventListener('click', () => { list.innerHTML += `<li>${'$'}{esc(name)}</li>`; });
"""
    private val clean = mapOf("index.html" to cleanHtml, "style.css" to cleanCss, "app.js" to cleanJs)

    @Test fun designLintCatchesSeededSlop() {
        val ids = SlopLint.check(bad).map { it.id }.toSet()
        for (id in listOf("purple_gradient", "emoji_icons", "card_in_card", "fake_window", "fake_proof", "eyebrow_caps", "middot_meta", "hero_wordy",
                "transition_all", "layout_anim", "overflow_hidden", "width_100vw", "no_focus", "no_reduced_motion")) assertTrue("missing $id in $ids", id in ids)
    }

    @Test fun securityLintCatchesSeededHoles() {
        val ids = HackCheck.check(bad).map { it.id }.toSet()
        for (id in listOf("secret", "eval", "html_sink", "ls_secret", "http", "no_csp", "blank_noopener", "exposed_page")) assertTrue("missing $id in $ids", id in ids)
    }

    @Test fun cleanSitePassesBoth() {
        assertEquals(emptyList<GuardIssue>(), SlopLint.check(clean))
        assertEquals(emptyList<GuardIssue>(), HackCheck.check(clean))
        val r = EdithGuard.review(clean)
        assertTrue(r.ok); assertEquals("Design check ✓ · Hacker check ✓", r.line())
    }

    @Test fun deterministicFixesAreIdempotent() {
        val (f1, notes) = EdithGuard.autoFix(bad)
        assertTrue(notes.isNotEmpty())
        val ids = (SlopLint.check(f1) + HackCheck.check(f1)).map { it.id }.toSet()
        for (id in listOf("transition_all", "overflow_hidden", "width_100vw", "no_focus", "no_reduced_motion", "middot_meta", "eyebrow_caps", "secret", "http", "no_csp", "blank_noopener", "exposed_page"))
            assertFalse("$id still there", id in ids)
        assertFalse(f1.values.any { it.contains("AIzaSy") || it.contains("hunter2secret") })
        assertTrue(f1["index.html"]!!.contains("Content-Security-Policy")); assertTrue(f1["index.html"]!!.contains("rel=\"noopener noreferrer\""))
        assertTrue(f1["index.html"]!!.contains("Mumbai, 2026, Free")); assertTrue(f1["index.html"]!!.contains("https://cdn.example.com/lib.js"))
        assertTrue(HackCheck.csp(f1).contains("script-src 'self' 'unsafe-inline' https://cdn.example.com"))
        assertFalse(f1.containsKey("debug.html"))
        assertEquals(f1, EdithGuard.autoFix(f1).first)   // idempotent
    }

    @Test fun repairLoopUsesOneCallAndKeepsWhatWorks() {
        var calls = 0
        val (out, rep) = EdithGuard.pass(bad, "landing page") { issues, cur ->
            calls++
            assertTrue(issues.any { it.id == "html_sink" }); assertTrue(EdithGuard.repairInstruction(issues).contains("textContent"))
            mapOf("index.html" to cleanHtml.replace("<main>", "<main>\n"), "style.css" to cleanCss, "app.js" to cleanJs)
        }
        assertEquals(1, calls); assertTrue(rep.repaired); assertTrue(rep.ok); assertTrue(out["app.js"]!!.contains("esc("))
        // a repair that makes nothing better is dropped; the line says what is left
        val (_, rep2) = EdithGuard.pass(bad, "x") { _, cur -> cur }
        assertFalse(rep2.repaired); assertFalse(rep2.securityOk)
        assertNotNull(EdithGuard.blockedLine(rep2)); assertTrue(EdithGuard.blockedLine(rep2)!!.startsWith("Publish roka"))
        assertNull(EdithGuard.blockedLine(EdithGuard.review(clean)))
    }

    @Test fun brokenOwnCspIsReplaced() {
        val h = "<html><head><meta http-equiv=\"Content-Security-Policy\" content=\"default-src 'self'; style-src 'self' https://fonts.googleapis.com; img-src https://picsum.photos\"><link href=\"https://fonts.googleapis.com/css2?family=Inter\" rel=\"stylesheet\"><script src=\"https://cdn.tailwindcss.com\"></script></head><body><main><h1>Hi</h1></main></body></html>"
        val f = mapOf("index.html" to h)
        val gaps = HackCheck.cspGaps(f, h)
        assertTrue(gaps.toString(), gaps.containsAll(listOf("script-src 'unsafe-inline'", "style-src 'unsafe-inline'", "img-src 'self'", "script https://cdn.tailwindcss.com", "font gstatic")))
        val (fixed, notes) = HackCheck.fix(f)
        assertTrue(notes.any { it.startsWith("CSP theek") })
        val nh = fixed.getValue("index.html")
        assertTrue(HackCheck.cspGaps(fixed, nh).isEmpty()); assertTrue(nh.contains("https://cdn.tailwindcss.com")); assertTrue(nh.contains("https://fonts.gstatic.com"))
        assertEquals(1, Regex("Content-Security-Policy").findAll(nh).count())
    }

    @Test fun innerHtmlHeuristic() {
        assertTrue(HackCheck.unsafeSink("`<li>${'$'}{item.text}</li>`"))
        assertFalse(HackCheck.unsafeSink("`<li>${'$'}{esc(item.text)}</li>`"))
        assertFalse(HackCheck.unsafeSink("'<p>Hello</p>'"))
        assertTrue(HackCheck.unsafeSink("'<p>' + input.value + '</p>'"))
        assertFalse(HackCheck.unsafeSink("`<span>${'$'}{count}</span>`"))
        assertFalse(HackCheck.unsafeSink("''"))
    }

    @Test fun endUserKeyFlowIsNotASecret() {
        val js = "const k = localStorage.getItem('gemini_key'); keyBtn.onclick = () => localStorage.setItem('gemini_key', input.value);"
        assertFalse(HackCheck.check(mapOf("ai.js" to js)).any { it.block })
        assertTrue(HackCheck.check(mapOf("app.js" to "const apiKey = 'YOUR_API_KEY';")).none { it.id == "secret" })
        assertTrue(HackCheck.check(mapOf("app.js" to "x"), ownKey = "abcdefghijklmnopqrstuvwxyz12").none { it.id == "secret" })
        assertTrue(HackCheck.check(mapOf("app.js" to "k='abcdefghijklmnopqrstuvwxyz12'"), ownKey = "abcdefghijklmnopqrstuvwxyz12").any { it.id == "secret" })
    }

    @Test fun dealtDirectionNeverRepeatsLastThree() {
        var recent = emptyList<String>()
        for (seed in 0L until 40L) {
            val d = DesignDeal.deal(recent, "ek portfolio website bana", seed * 7919)
            assertFalse("${d.id} repeated from $recent", d.id in recent.takeLast(3))
            recent = DesignDeal.remember(recent, d.id)
        }
        assertEquals("brutal", DesignDeal.deal(listOf("brutal"), "brutalist style mein bana").id)   // his style word wins
        assertEquals("atmospheric", DesignDeal.deal(emptyList(), "dark gaming website").id)
        assertTrue(DesignDeal.ALL.none { (it.accent + it.accent2 + it.bg).lowercase().contains("7c3aed") })
        val p = DesignDeal.ALL.first().prompt(); assertTrue(p.contains("--accent")); assertTrue(p.contains("Fonts"))
        var kr = emptyList<String>()
        for (seed in 0L until 20L) { val (pal, sty) = DesignDeal.dealKit(kr, seed); assertNotEquals("purple", pal); assertFalse("$pal/$sty" in kr.takeLast(2)); kr = DesignDeal.remember(kr, "$pal/$sty") }
    }

    @Test fun floorRidesEveryPrompt() {
        assertTrue(Edith.SYSTEM.contains("DESIGN FLOOR")); assertTrue(Edith.SYSTEM.contains("SECURITY FLOOR")); assertFalse(Edith.SYSTEM.contains("Use emoji"))
        assertTrue(Edith.buildPrompt("gym site", null, false, DesignDeal.ALL[2]).contains("Atmospheric dark"))
        assertTrue(ForgePro.system("com.x.y", "X", AppStack.COMPOSE).contains("DESIGN FLOOR (Android UI"))
        assertTrue(ForgePro.system("com.x.y", "X", AppStack.JAVA_XML).contains("DESIGN FLOOR (Android UI"))
        assertTrue(DesignFloor.WEB.length < 2200 && DesignFloor.SECURE.length < 1800)   // compact: rides every call
    }

    @Test fun pipelineRunsGuardAndShowsLine() {
        val reply = "<<<SAY>>> Ho gaya\n<<<FILE index.html>>>\n$badHtml<<<END>>>\n<<<FILE style.css>>>\n$badCss<<<END>>>\n<<<FILE app.js>>>\n$badJs<<<END>>>\n"
        val fixed = "<<<SAY>>> Theek kiya\n<<<FILE index.html>>>\n$cleanHtml<<<END>>>\n<<<FILE style.css>>>\n$cleanCss<<<END>>>\n<<<FILE app.js>>>\n$cleanJs<<<END>>>\n"
        val stages = ArrayList<String>()
        val r = EdithPipeline.run(Edith.Project("g", "G"), "landing page", EdithPipeline.Mode.BUILD, now = 5, direction = DesignDeal.ALL[0]) { p, s ->
            stages.add(s); if (s == "build") assertTrue(p.contains("Editorial")); (if (s == "guard") fixed else reply) to "m" }
        assertEquals(listOf("build", "guard"), stages)
        assertTrue(r.check!!.ok); assertEquals("Design check ✓ · Hacker check ✓", r.check!!.line())
        assertFalse(r.project.files.values.any { it.contains("AIzaSy") })
        // guard off → old behaviour (one call)
        stages.clear()
        EdithPipeline.run(Edith.Project("g", "G"), "x", EdithPipeline.Mode.BUILD, guard = false) { _, s -> stages.add(s); reply to "m" }
        assertEquals(listOf("build"), stages)
    }
}
