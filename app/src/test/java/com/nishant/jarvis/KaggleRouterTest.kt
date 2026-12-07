package com.nishant.jarvis

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** v1.48 ☁️ "kaggle …" phrases route to Kaggle; nothing else moves (AI edit phrases, v1.45 corpora). */
@org.junit.runner.RunWith(org.robolectric.RobolectricTestRunner::class)
@org.robolectric.annotation.Config(sdk = [34])
class KaggleRouterTest {
    private fun report(name: String, text: String) { try { File("/tmp/kaggle/reports").mkdirs(); File("/tmp/kaggle/reports/$name").writeText(text) } catch (_: Exception) {} }
    /** phrase → tool (+ look / action). Written before tuning. */
    private val YES = listOf(
        "kaggle se edit kar" to "thumb_ai_edit:", "kaggle pe photo shocked kar do" to "thumb_ai_edit:shocked", "kaggle se kapde suit kar do" to "thumb_ai_edit:suit",
        "kaggle wala edit karo" to "thumb_ai_edit:", "kaggle gpu se photo me smile kar do" to "thumb_ai_edit:smile", "kaggle se thumbnail photo ki lighting pro kar do" to "thumb_ai_edit:prolight",
        "kaggle chalu hai kya" to "kaggle_status:", "kaggle notebook ka status batao" to "kaggle_status:", "kaggle ka link de" to "kaggle_status:",
        "kaggle on hai" to "kaggle_status:", "kaggle kholo" to "kaggle_status:open", "kaggle" to "kaggle_status:", "kaggle chal raha hai" to "kaggle_status:")
    private val NO = listOf("kaggle kya hai", "kaggle kaise use karte hain", "kaggle pe account kaise banate hain")

    @Test fun kagglePhrases() {
        val miss = ArrayList<String>()
        for ((p, want) in YES) {
            val r = HfRouter.route(p)
            val (tool, extra) = want.split(':').let { it[0] to it[1] }
            val ok = r?.tool == tool && when (tool) {
                "thumb_ai_edit" -> r.args["provider"] == "kaggle" && (extra.isBlank() || r.args["look"] == extra)
                else -> (r.args["action"] ?: "") == extra
            }
            if (!ok) miss += "$p\twant=$want\tgot=${r?.tool}:${r?.args}"
        }
        val stolen = NO.filter { HfRouter.route(it)?.tool in setOf("kaggle_status") || HfRouter.route(it)?.args?.get("provider") == "kaggle" }
        report("kaggle_router.txt", "kaggle phrases: ${YES.size - miss.size}/${YES.size}\nquestions left to the AI: ${NO.size - stolen.size}/${NO.size}\nMISSES\n" + (miss + stolen).joinToString("\n"))
        assertTrue("$miss", miss.isEmpty()); assertTrue("$stolen", stolen.isEmpty())
    }

    @Test fun aiEditPhrasesAndCorporaUnchanged() {
        val ai = listOf("photo me expression shocked kar" to "shocked", "kapde suit kar do" to "suit", "laal t-shirt pehna do" to "tshirt", "photo ki lighting pro kar do" to "prolight", "thumbnail me mera face shocked bana do" to "shocked")
        for ((p, look) in ai) { val r = HfRouter.route(p); assertEquals(p, "thumb_ai_edit", r?.tool); assertEquals(p, look, r!!.args["look"]); assertEquals(p, null, r.args["provider"]) }
        var n = 0
        for (name in listOf("corpus", "holdout")) {
            val rows = (javaClass.classLoader!!.getResourceAsStream("v145/$name.tsv") ?: File("src/test/resources/v145/$name.tsv").takeIf { it.exists() }?.inputStream() ?: continue)
                .bufferedReader().readLines().filter { it.contains('\t') && !it.startsWith("#") }.map { it.substringBefore('\t') to it.substringAfter('\t').trim() }
            val stolen = rows.filter { (p, want) -> val r = HfRouter.route(p); (r?.tool == V148Kaggle.STATUS || r?.args?.get("provider") == "kaggle") && want != r.tool }
            assertTrue("$name: kaggle took ${stolen.map { it.first }}", stolen.isEmpty()); n += rows.size
        }
        report("kaggle_corpus.txt", "v1.45 corpus + holdout rows checked: $n, taken by kaggle: 0")
        assertTrue(n > 100)
    }

    @Test fun registry() {
        val t = HfTools.byId(V148Kaggle.STATUS)!!
        assertEquals(HfTools.Risk.SAFE, t.risk); assertEquals("n:${V148Kaggle.STATUS}", t.exec); assertTrue(t.examples.size >= 2)
        for (e in t.examples) assertEquals(e, V148Kaggle.STATUS, HfRouter.route(e)?.tool)
        org.json.JSONObject(HfTools.schema(t).toString()); org.json.JSONObject(HfTools.geminiSchema(t).toString())
        assertTrue(V148Kaggle.STATUS in V146.NATIVES)
        assertEquals(HfTools.ALL.size, HfTools.ids.toSet().size)
        val sl = V146.SLICES; assertEquals("Kaggle sits right before AI edit", sl.indexOf(V147AiEdit) - 1, sl.indexOf(V148Kaggle))
    }
}
