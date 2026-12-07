package com.nishant.jarvis

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** v1.48 Edit Studio voice tools: studio_open / studio_enhance through the real offline router, without stealing anyone's phrases. */
@org.junit.runner.RunWith(org.robolectric.RobolectricTestRunner::class)
@org.robolectric.annotation.Config(sdk = [34])
class V148StudioRouterTest {
    private val IDS = V148Studio.IDS
    private fun report(name: String, text: String) { try { File("/tmp/v148/studio_reports").mkdirs(); File("/tmp/v148/studio_reports/$name").writeText(text) } catch (_: Exception) {} }

    /** Written before tuning, as he speaks / types. */
    private val MINE = listOf(
        "last edit studio mein kholo" to "studio_open", "edit studio kholo" to "studio_open", "video ko studio mein edit karna hai" to "studio_open",
        "edit studio mein khol do" to "studio_open", "pichli video studio mein kholo" to "studio_open", "auto edit wali video studio mein khol" to "studio_open",
        "meri video edit studio mein open karo" to "studio_open", "jarvis edit studio open karo" to "studio_open", "is video ko studio mein edit karna hai" to "studio_open",
        "edit studio" to "studio_open", "video manual edit karna hai" to "studio_open", "last video studio mein dikhao" to "studio_open",
        "video enhance kar" to "studio_enhance", "last video ka colour theek kar" to "studio_enhance", "video enhance kar do" to "studio_enhance",
        "meri video ki quality badha do" to "studio_enhance", "video ka color grading kar" to "studio_enhance", "is video ko enhance karo" to "studio_enhance",
        "video ka color sahi kar do" to "studio_enhance", "last video bright kar do" to "studio_enhance", "video enhancer kholo" to "studio_enhance",
        "reel ka colour theek karo" to "studio_enhance")
    /** Must NOT become a studio tool (other features own them). */
    private val NOT_MINE = listOf(
        "studio kholo", "editing studio mein khol", "code studio kholo", "friday studio kholo", "creator studio kholo", "edith code studio kholo",
        "video edit kar", "meri video auto edit kar", "friday ye video edit karo", "is video ka thumbnail bana", "thumbnail studio kholo",
        "photo enhance kar", "photo me expression shocked kar", "kapde suit kar do", "inshot mein khol", "video inshot mein kholo", "is video ko inshot mein edit karna hai",
        "edit anything kholo", "5 clips se reel banao", "youtube pe video enhance kaise kare", "photo ka colour theek kar", "screen brightness badha do", "brightness kam karo",
        "rahul ko call karo", "mere notes dikhao", "ek photo banao", "timeline kholo")

    @Test fun phrasesRouteToStudioTools() {
        var ok = 0; val miss = ArrayList<String>()
        for ((p, want) in MINE) { val g = HfRouter.route(p)?.tool; if (g == want) ok++ else miss += "$p\twant=$want\tgot=$g" }
        val stolen = NOT_MINE.mapNotNull { p -> HfRouter.route(p)?.tool?.takeIf { it in IDS }?.let { "$p → $it" } }
        report("studio_router.txt", "studio phrases: $ok/${MINE.size}\nnot-studio kept: ${NOT_MINE.size - stolen.size}/${NOT_MINE.size}\n\nMISSES\n" + (miss + stolen).joinToString("\n") +
            "\n\nNOT-MINE routes\n" + NOT_MINE.joinToString("\n") { "$it → ${HfRouter.route(it)?.tool}" })
        assertTrue("studio $ok/${MINE.size}: $miss", ok * 100 / MINE.size >= 90)
        assertTrue("stolen: $stolen", stolen.isEmpty())
    }

    private fun corpus(name: String): List<Pair<String, String>> = (javaClass.classLoader!!.getResourceAsStream("v145/$name.tsv") ?: File("src/test/resources/v145/$name.tsv").inputStream())
        .bufferedReader().readLines().filter { it.contains('\t') && !it.startsWith("#") }.map { it.substringBefore('\t').trim() to it.substringAfter('\t').trim() }
    private fun score(rows: List<Pair<String, String>>): Pair<Int, List<String>> { var ok = 0; val miss = ArrayList<String>()
        for ((p, w) in rows) { val g = HfRouter.route(p)?.tool ?: "chat"; if (g == w) ok++ else miss.add("$p\twant=$w\tgot=$g") }; return ok to miss }

    @Test fun heldOutAndBlindDoNotDrop() {
        val ho = corpus("holdout"); val bl = corpus("corpus")
        V148Studio.enabled = false; val (hb, _) = score(ho); val (bb, _) = score(bl)
        V148Studio.enabled = true; val (ha, hm) = score(ho); val (ba, bm) = score(bl)
        val stolen = (ho + bl).filter { (p, w) -> HfRouter.route(p)?.tool in IDS && w !in IDS }
        val pct = { n: Int, d: Int -> String.format("%.1f%%", n * 100.0 / d) }
        report("studio_heldout.txt", "HELD-OUT (${ho.size}): without studio ${hb} = ${pct(hb, ho.size)}  with ${ha} = ${pct(ha, ho.size)}\nBLIND (${bl.size}): without ${bb} = ${pct(bb, bl.size)}  with ${ba} = ${pct(ba, bl.size)}\n" +
            "rows taken by studio tools: ${stolen.size}\n\nHELD-OUT MISSES\n" + hm.joinToString("\n") + "\n\nBLIND MISSES\n" + bm.joinToString("\n"))
        assertTrue("taken: $stolen", stolen.isEmpty())
        assertEquals(hb, ha); assertEquals(bb, ba)
        assertTrue("held-out $ha/${ho.size} >= 95.0%", ha * 1000 >= 950 * ho.size)
        assertTrue("blind $ba/${bl.size} >= 97.8%", ba * 1000 >= 978 * bl.size)
    }

    @Test fun registryHasBothTools() {
        for (id in IDS) {
            val t = HfTools.byId(id); assertTrue("$id in HfTools.ALL (slice registered)", t != null); t!!
            assertEquals(HfTools.Risk.SAFE, t.risk); assertEquals("n:$id", t.exec); assertTrue(t.examples.size >= 2); assertTrue(t.keys.size >= 4)
            assertEquals(Persona.FRIDAY, t.persona)
            for (e in t.examples) assertEquals("$id example '$e'", id, HfRouter.route(e)?.tool)
            org.json.JSONObject(HfTools.schema(t).toString()); org.json.JSONObject(HfTools.geminiSchema(t).toString())
            assertTrue("$id native handled", id in V146.NATIVES)
        }
        assertEquals(HfTools.ALL.size, HfTools.ids.toSet().size)
    }

    @Test fun nativeOpensTheLastProjectInTheStudio() {
        val app = org.robolectric.RuntimeEnvironment.getApplication()
        File(app.filesDir, "autoedit").deleteRecursively()
        val r0 = V148Studio.native(app, "studio_open", emptyMap(), "edit studio kholo")!!
        assertTrue(r0.toString(), r0.toString().contains("project nahi mila"))
        org.robolectric.Shadows.shadowOf(app).nextStartedActivity   // the empty Studio (with its 📂 picker) still opens
        AutoEditJob(File(app.filesDir, "raw.mp4").apply { writeBytes(ByteArray(10)) }.absolutePath, durationMs = 9000).save(app)
        val r1 = V148Studio.native(app, "studio_enhance", emptyMap(), "video enhance kar")!!
        assertTrue(r1.toString(), r1.toString().contains("Auto enhance"))
        val started = org.robolectric.Shadows.shadowOf(app).nextStartedActivity
        assertEquals(StudioActivity::class.java.name, started.component!!.className)
        assertTrue(started.getBooleanExtra(V148Project.EXTRA_ENHANCE, false))
    }
}
