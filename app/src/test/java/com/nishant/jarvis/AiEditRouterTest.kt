package com.nishant.jarvis

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** v1.47 ✨ AI Photo Edit — Hinglish voice → thumb_ai_edit through the real offline router, without stealing anyone's phrases. */
@org.junit.runner.RunWith(org.robolectric.RobolectricTestRunner::class)
@org.robolectric.annotation.Config(sdk = [34])
class AiEditRouterTest {
    private val ID = "thumb_ai_edit"
    private fun report(name: String, text: String) { try { File("/tmp/aiedit/reports").mkdirs(); File("/tmp/aiedit/reports/$name").writeText(text) } catch (_: Exception) {} }

    /** phrase → look[,look] (written before tuning, as he speaks/types). */
    private val EDIT = listOf(
        "photo me expression shocked kar" to "shocked", "kapde suit kar do" to "suit", "photo mein expression shocked kar do" to "shocked",
        "meri photo ka expression smile wala kar do" to "smile", "photo me face serious kar do" to "serious", "thumbnail me mera face shocked bana do" to "shocked",
        "photo me ungli se pointing karta hua bana do" to "pointing", "photo mein hoodie pehna do" to "hoodie", "kapde hoodie kar do" to "hoodie",
        "laal t-shirt pehna do" to "tshirt", "photo me kali tshirt pehna do" to "tshirt", "kapde badal ke suit kar do" to "suit", "photo ki lighting pro kar do" to "prolight",
        "thumbnail photo ki lighting theek kar do" to "prolight", "ai photo edit kholo" to "", "photo me chehra hairan wala kar do" to "shocked",
        "expression shocked aur kapde suit kar do" to "shocked,suit", "jarvis photo me smile karwa do" to "smile", "photo me blazer pehna do" to "suit",
        "photo mein neeli t shirt kar do" to "tshirt", "kapde formal kar do" to "suit", "face pe shocked expression laga do" to "shocked")
    /** Must NOT become thumb_ai_edit (shopping, camera, image gen, questions, torch, other features). */
    private val NOT_EDIT = listOf(
        "amazon pe suit dhundo" to "", "hoodie kitne ki hai flipkart pe" to "", "laal t-shirt order karo" to "", "ek photo banao sher ki" to "", "photo se poocho ye kya hai" to "",
        "torch on karo" to "", "light on karo" to "", "brightness badha do" to "", "selfie lo" to "", "photo ko wallpaper bana do" to "",
        "is video ka thumbnail bana" to "thumb_make", "teen thumbnail options do" to "thumb_options", "thumbnail me text badal: 5 min me app" to "thumb_text",
        "smile karo jarvis" to "", "aaj suit pehnu ya hoodie" to "", "shocked kyun ho" to "", "mera mood serious hai" to "", "rahul ko call karo" to "call",
        "youtube pe lofi dhundo" to "youtube_search", "mere notes dikhao" to "notes_list", "photo edit kaise karte hain" to "", "suit ke liye idea do" to "")

    @Test fun hinglishPhrasesRouteToAiEdit() {
        var ok = 0; val miss = ArrayList<String>()
        for ((p, want) in EDIT) {
            val r = HfRouter.route(p)
            val good = r?.tool == ID && (want.isBlank() || r.args["look"] == want)
            if (good) ok++ else miss += "$p\twant=$want\tgot=${r?.tool}:${r?.args}"
        }
        var neg = 0; val negMiss = ArrayList<String>()
        for ((p, want) in NOT_EDIT) { val got = HfRouter.route(p)?.tool ?: ""; if (got != ID && (want.isBlank() || got == want)) neg++ else negMiss += "$p\twant=$want\tgot=$got" }
        report("aiedit_router.txt", "ai-edit phrases: $ok/${EDIT.size}\nnot-ai-edit kept: $neg/${NOT_EDIT.size}\n\nMISSES\n" + (miss + negMiss).joinToString("\n"))
        assertTrue("edit $ok/${EDIT.size}: $miss", ok * 100 / EDIT.size >= 90)
        assertTrue("not-edit $neg/${NOT_EDIT.size}: $negMiss", negMiss.isEmpty())
    }

    @Test fun v145CorporaAndThumbPhrasesDoNotLoseAPhrase() {
        var n = 0
        for (name in listOf("corpus", "holdout")) {
            val rows = (javaClass.classLoader!!.getResourceAsStream("v145/$name.tsv") ?: File("src/test/resources/v145/$name.tsv").takeIf { it.exists() }?.inputStream() ?: continue)
                .bufferedReader().readLines().filter { it.contains('\t') && !it.startsWith("#") }.map { it.substringBefore('\t') to it.substringAfter('\t').trim() }
            val stolen = rows.filter { (p, want) -> HfRouter.route(p)?.tool == ID && want != ID }
            assertTrue("$name: ai edit took ${stolen.map { it.first }}", stolen.isEmpty()); n += rows.size
        }
        report("aiedit_corpus.txt", "v1.45 corpus + holdout rows checked: $n, taken by thumb_ai_edit: 0")
        assertTrue("corpora present", n > 100)
    }

    @Test fun registryHasTheTool() {
        val t = HfTools.byId(ID); assertTrue("$ID in HfTools.ALL (slice registered)", t != null); t!!
        assertEquals(HfTools.Risk.SAFE, t.risk); assertEquals("n:$ID", t.exec); assertTrue(t.examples.size >= 2); assertTrue(t.keys.size >= 4)
        assertEquals(Persona.FRIDAY, t.persona)
        for (e in t.examples) assertEquals("$ID example '$e'", ID, HfRouter.route(e)?.tool)
        org.json.JSONObject(HfTools.schema(t).toString()); org.json.JSONObject(HfTools.geminiSchema(t).toString())
        assertTrue("$ID native handled", ID in V146.NATIVES)
        assertEquals(HfTools.ALL.size, HfTools.ids.toSet().size)
        val sl = V146.SLICES; assertEquals("AI edit sits right before Thumbnail Studio", sl.indexOf(V147Thumb) - 1, sl.indexOf(V147AiEdit))
    }
}
