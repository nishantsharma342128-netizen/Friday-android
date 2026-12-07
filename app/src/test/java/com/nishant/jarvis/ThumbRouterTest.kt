package com.nishant.jarvis

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** v1.47 Thumbnail Studio Pro — Hinglish voice → thumb tools through the real offline router, without stealing anyone's phrases. */
@org.junit.runner.RunWith(org.robolectric.RobolectricTestRunner::class)
@org.robolectric.annotation.Config(sdk = [34])
class ThumbRouterTest {
    private val IDS = setOf("thumb_make", "thumb_text", "thumb_options")
    private fun report(name: String, text: String) { try { File("/tmp/thumb/reports").mkdirs(); File("/tmp/thumb/reports/$name").writeText(text) } catch (_: Exception) {} }

    /** phrase → tool[:arg=value] (written before tuning; as he types/speaks). */
    private val THUMB = listOf(
        "thumbnail bana" to "thumb_make",   // v1.62 (voice audit row 107): a bare "thumbnail banao" is the thumbnail flow on his last video
        "is video ka thumbnail bana" to "thumb_make", "is video ka thumbnail banao" to "thumb_make", "meri last video ka thumbnail bana do" to "thumb_make",
        "meri last video ka shorts thumbnail banao" to "thumb_make:size=short", "isse thumbnail bana do" to "thumb_make", "video se thumbnail nikalo" to "thumb_make",
        "abhi wali video ka thumbnail chahiye" to "thumb_make", "reel ka cover photo bana do" to "thumb_make", "thumbnail studio kholo" to "thumb_make",
        "is video ka insta post thumbnail banao" to "thumb_make:size=insta", "is reel ka thumbnail banao" to "thumb_make:size=short", "youtube thumbnail banao is video ka" to "thumb_make:size=youtube", "best frame se thumbnail bana" to "thumb_make",
        "jarvis is video ka thumbnail bana do" to "thumb_make", "mere video ka thumbnel bana do" to "thumb_make",
        "thumbnail me text badal: 5 min me app" to "thumb_text:text=5 min me app", "thumbnail ka text 'AI SE PAISA' kar do" to "thumb_text:text=AI SE PAISA",
        "thumbnail pe likho phone se app" to "thumb_text", "thumbnail text change karo" to "thumb_text", "thumbnail ka text badlo" to "thumb_text",
        "thumbnail me text badal do" to "thumb_text",
        "teen thumbnail options do" to "thumb_options", "3 thumbnail bana do" to "thumb_options", "thumbnail ke options dikhao" to "thumb_options",
        "shorts ke liye 3 thumbnail options do" to "thumb_options:size=short", "thumbnail ke aur bhi options do" to "thumb_options", "ek aur thumbnail variant banao" to "thumb_options")
    /** Must NOT become a thumb tool (other features own them, or they are not thumbnail jobs). */
    private val NOT_THUMB = listOf(
        "thumbnail ke liye idea do" to "", "ek note likh do: video ka thumbnail red rakhna" to "", "thumbnail ke liye text do" to "",
        "ai se gaming thumbnail banao" to "", "thumbnail lagao" to "", "thumbnail hatao" to "", "youtube video ke liye thumbnail banao coding pe" to "",
        "is video ka title do" to "", "is reel ke liye viral caption likho" to "", "reel bana do" to "", "ek photo banao" to "", "youtube pe lofi dhundo" to "youtube_search",
        "rahul ko call karo" to "call", "mere notes dikhao" to "notes_list", "thumbnail kaise banaye" to "", "achha thumbnail kaisa hona chahiye" to "", "is video ka summary do" to "")

    @Test fun hinglishPhrasesRouteToThumbTools() {
        var ok = 0; val miss = ArrayList<String>()
        for ((p, want) in THUMB) {
            val r = HfRouter.route(p); val tool = want.substringBefore(':'); val kv = want.substringAfter(':', "")
            val good = r?.tool == tool && (kv.isBlank() || r.args[kv.substringBefore('=')] == kv.substringAfter('='))
            if (good) ok++ else miss += "$p\twant=$want\tgot=${r?.tool}:${r?.args}"
        }
        var neg = 0; val negMiss = ArrayList<String>()
        for ((p, want) in NOT_THUMB) { val got = HfRouter.route(p)?.tool ?: ""; if (got !in IDS && (want.isBlank() || got == want)) neg++ else negMiss += "$p\twant=$want\tgot=$got" }
        report("thumb_router.txt", "thumb phrases: $ok/${THUMB.size}\nnot-thumb kept: $neg/${NOT_THUMB.size}\n\nMISSES\n" + (miss + negMiss).joinToString("\n"))
        assertTrue("thumb $ok/${THUMB.size}: $miss", ok * 100 / THUMB.size >= 90)
        assertTrue("not-thumb $neg/${NOT_THUMB.size}: $negMiss", negMiss.isEmpty())
    }

    @Test fun v145CorporaDoNotLoseAPhrase() {
        var n = 0
        for (name in listOf("corpus", "holdout")) {
            val rows = (javaClass.classLoader!!.getResourceAsStream("v145/$name.tsv") ?: File("src/test/resources/v145/$name.tsv").takeIf { it.exists() }?.inputStream() ?: continue)
                .bufferedReader().readLines().filter { it.contains('\t') && !it.startsWith("#") }.map { it.substringBefore('\t') to it.substringAfter('\t').trim() }
            val stolen = rows.filter { (p, want) -> HfRouter.route(p)?.tool in IDS && want !in IDS }
            assertTrue("$name: thumbnail took ${stolen.map { it.first }}", stolen.isEmpty()); n += rows.size
        }
        report("thumb_corpus.txt", "v1.45 corpus + holdout rows checked: $n, taken by thumb tools: 0")
        assertTrue("corpora present", n > 100)
    }

    @Test fun registryHasTheThreeTools() {
        for (id in IDS) {
            val t = HfTools.byId(id); assertTrue("$id in HfTools.ALL (slice registered)", t != null); t!!
            assertEquals(HfTools.Risk.SAFE, t.risk); assertEquals("n:$id", t.exec); assertTrue(t.examples.size >= 2); assertTrue(t.keys.size >= 4)
            assertEquals(Persona.FRIDAY, t.persona)
            for (e in t.examples) assertEquals("$id example '$e'", id, HfRouter.route(e)?.tool)
            org.json.JSONObject(HfTools.schema(t).toString()); org.json.JSONObject(HfTools.geminiSchema(t).toString())
            assertTrue("$id native handled", id in V146.NATIVES)
        }
        assertEquals(HfTools.ALL.size, HfTools.ids.toSet().size)
        assertEquals(listOf("youtube", "short", "insta"), HfTools.byId("thumb_options")!!.param("size")!!.enum)
    }
}
