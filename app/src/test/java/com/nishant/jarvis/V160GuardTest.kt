package com.nishant.jarvis

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** v1.60 EDITH guard fixes owed from the v1.59 sample: grid layout, invented prices/offers, stale © year. */
class V160GuardTest {
    // the v1.59 sample's shape: a 2-column grid at ≥600px with 3 sections (orphan) and narrowed, auto-margined cards (uneven)
    private val html = """<!DOCTYPE html><html lang="en"><head><meta charset="utf-8"><title>Phone to Code Bootcamp</title><link rel="stylesheet" href="style.css"></head>
<body><div class="page-wrapper"><header class="header"><h1>Phone to Code Bootcamp</h1>
<p class="intro">Learn Python and web development using <strong>only</strong> your Android phone, in Hinglish. Free first week, then Rs 499.</p></header>
<main class="main-content">
<section class="signup-section"><h2>Sign up</h2><form><input id="n"><button type="submit">Join</button></form></section>
<section class="about-section"><h2>About</h2><p>Built for phone-only learners.</p></section>
<section class="social-section"><h2>Follow Us</h2><ul><li><a href="https://instagram.com/phone2codee">Instagram</a></li></ul></section>
</main>
<footer class="footer"><p>© 2024 Phone to Code Bootcamp</p></footer></div>
<script>const y = "© 2019";</script></body></html>"""
    private val css = """:root { --bg: #F6F1E7; --ink: #1D1B16; --accent: #B23A2B; }
.page-wrapper { max-width: 1120px; margin-inline: auto; overflow-x: clip; }
.main-content { display: grid; grid-template-columns: 1fr; gap: 2rem; }
:where(a, button, input):focus-visible { outline: 3px solid var(--accent); }
@media (min-width: 600px) {
  .main-content { grid-template-columns: 1fr 1fr; }
  .signup-section { max-width: 320px; margin-left: auto; }
  .about-section { max-width: 440px; margin-right: auto; }
}
"""
    private val files = mapOf("index.html" to html, "style.css" to css)
    private val requestNoPrice = "Landing page for my coding course 'Phone to Code Bootcamp': learn Python and web development using only an Android phone, in Hinglish. Sign-up form (name, email). Instagram @phone2codee."

    @Test fun layoutFindsOrphanAndUnevenCards() {
        val kinds = LayoutLint.findings(files).map { it.kind }.toSet()
        assertTrue(kinds.toString(), "orphan" in kinds && "uneven_cells" in kinds)
        val ids = SlopLint.check(files, "", 2026).map { it.id }.toSet()
        assertTrue("grid_orphan" in ids && "grid_uneven" in ids)
    }

    @Test fun layoutFixIsDeterministicAndIdempotent() {
        val (f1, _) = SlopLint.fix(files, "", 2026)
        assertEquals(emptyList<LayoutLint.Finding>(), LayoutLint.findings(f1))
        val st = f1.getValue("style.css")
        assertTrue(st, st.contains("@media (min-width: 600px) { .main-content > :last-child:nth-child(2n+1) { grid-column: 1 / -1; } }"))
        assertTrue(st.contains(".main-content > .signup-section { max-width: none;"))
        assertEquals(f1, SlopLint.fix(f1, "", 2026).first)
    }

    @Test fun layoutUnequalColumnsAndEmptyColumns() {
        val h = """<html><head><link rel="stylesheet" href="s.css"></head><body><main><div class="row"><div>a</div><div>b</div></div><div class="trio"><div>x</div><div>y</div></div></main></body></html>"""
        val c = ".row { display: grid; grid-template-columns: 2fr 1fr; }\n.trio { display: grid; grid-template-columns: repeat(3, 1fr); }\n"
        val f = mapOf("index.html" to h, "s.css" to c)
        val kinds = LayoutLint.findings(f).map { it.kind }
        assertTrue(kinds.toString(), "uneven_cols" in kinds && "empty_cols" in kinds)
        val fixed = LayoutLint.fix(f).first
        assertEquals(emptyList<LayoutLint.Finding>(), LayoutLint.findings(fixed))
        assertTrue(fixed.getValue("s.css").contains(".trio { grid-template-columns: repeat(2, minmax(0, 1fr)) !important; }"))
    }

    @Test fun layoutLeavesGoodGridsAlone() {
        val h = """<html><head><link rel="stylesheet" href="s.css"></head><body><main><div class="cards"><div>1</div><div>2</div><div>3</div></div><div class="four"><p>1</p><p>2</p><p>3</p><p>4</p></div></main></body></html>"""
        val c = ".cards { display: grid; grid-template-columns: repeat(auto-fit, minmax(min(100%, 18rem), 1fr)); }\n.four { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); }\n"
        assertEquals(emptyList<LayoutLint.Finding>(), LayoutLint.findings(mapOf("index.html" to h, "s.css" to c)))
    }

    @Test fun tailwindOrphanGetsColSpan() {
        val h = """<html><body><main class="max-w-5xl mx-auto"><div class="grid grid-cols-1 md:grid-cols-2 gap-6"><div class="p-4">A</div><div class="p-4">B</div><section class="p-4">C</section></div></main></body></html>"""
        val f = mapOf("index.html" to h)
        assertTrue(LayoutLint.findings(f).any { it.kind == "orphan_tw" })
        val fixed = LayoutLint.fix(f).first.getValue("index.html")
        assertTrue(fixed, fixed.contains("<section class=\"p-4 md:col-span-2\">C</section>"))
        assertEquals(emptyList<LayoutLint.Finding>(), LayoutLint.findings(mapOf("index.html" to fixed)))
    }

    @Test fun inventedPriceIsFlaggedAndStripped() {
        assertEquals(listOf("Rs 499", "Free first week"), FactLint.invented(html, requestNoPrice))
        val ids = SlopLint.check(files, requestNoPrice, 2026).filter { it.id == "invented_offer" }
        assertTrue(ids.single().block)
        val (f1, _) = SlopLint.fix(files, requestNoPrice, 2026)
        val out = f1.getValue("index.html")
        assertFalse(out, out.contains("499") || out.contains("Free first week"))
        assertTrue(out.contains("using <strong>only</strong> your Android phone, in Hinglish."))
        assertTrue(SlopLint.check(f1, requestNoPrice, 2026).none { it.id == "invented_offer" })
        // other currencies / discounts
        val p = "<p>Only ₹999/month, 20% off today!</p><p>Join for \$49.</p>"
        assertEquals(3, FactLint.invented(p, "a gym page").size)
    }

    @Test fun pricesHeGaveStay() {
        val req = requestNoPrice + " Free first week, then Rs 499."
        assertTrue(FactLint.invented(html, req).isEmpty())
        assertTrue(SlopLint.check(files, req, 2026).none { it.id == "invented_offer" })
        // publish path has no request: nothing is stripped
        assertTrue(EdithGuard.autoFix(files).first.getValue("index.html").contains("Rs 499"))
        // an edit: the price was already on the page before → stays
        val (f, r) = EdithGuard.pass(files, "make the button green", "", facts = "make the button green\n" + GuardText.visible(html), year = 2026)
        assertTrue(f.getValue("index.html").contains("Rs 499")); assertTrue(r.design.none { it.id == "invented_offer" })
    }

    @Test fun staleYearFixedToCurrentYear() {
        assertTrue(FactLint.staleYear(html, 2026))
        assertEquals("<p>© 2026 X</p>", FactLint.fixYear("<p>© 2024 X</p>", 2026))
        assertEquals("<p>&copy; 2021–2026 X</p>", FactLint.fixYear("<p>&copy; 2021-2024 X</p>", 2026))
        assertEquals("<p>Copyright 2026 X</p>", FactLint.fixYear("<p>Copyright 2025 X</p>", 2026))
        assertFalse(FactLint.staleYear("<p>© 2026 X</p>", 2026))
        val (f1, _) = SlopLint.fix(files, "", 2026)
        val out = f1.getValue("index.html")
        assertTrue(out.contains("© 2026 Phone to Code Bootcamp")); assertTrue(out.contains("const y = \"© 2019\""))   // scripts untouched
        assertTrue(SlopLint.check(f1, "", 2026).none { it.id == "stale_year" })
    }

    @Test fun promptCarriesTheNewRules() {
        assertTrue(DesignFloor.WEB.contains("equal-width columns") && DesignFloor.WEB.contains("never leave one card alone"))
        assertTrue(DesignFloor.WEB.contains("never invent prices, offers, discounts, free trials, dates"))
        assertTrue(DesignFloor.WEB.contains("footer year is the current year"))
        assertTrue(Edith.SYSTEM.contains("never leave one card alone"))
    }

    @Test fun fullPassOnTheV159SampleShape() {
        val (f, r) = EdithGuard.pass(files, requestNoPrice, "", year = 2026)
        assertTrue(r.line(), r.designOk)
        assertTrue(r.design.none { it.id in setOf("grid_orphan", "grid_uneven", "invented_offer", "stale_year") })
        assertEquals(f, EdithGuard.pass(f, requestNoPrice, "", year = 2026).first)
    }
}
