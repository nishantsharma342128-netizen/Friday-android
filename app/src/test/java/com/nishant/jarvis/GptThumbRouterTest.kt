package com.nishant.jarvis

import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** v1.48.1 ✨ thumb_chatgpt through the real offline router (no stealing, held-out/blind unchanged) + the ChatGPT share intent. */
@org.junit.runner.RunWith(org.robolectric.RobolectricTestRunner::class)
@org.robolectric.annotation.Config(sdk = [34])
class GptThumbRouterTest {
    private val ID = V1481Gpt.ID
    private fun report(name: String, text: String) { try { File("/tmp/v1481").mkdirs(); File("/tmp/v1481/$name").writeText(text) } catch (_: Exception) {} }
    private val app: android.app.Application get() = org.robolectric.RuntimeEnvironment.getApplication()
    @After fun tearDown() { GptThumb.kaggleEdit = null; GptThumb.syncForTests = false }

    /** Written before tuning, the way he types / speaks. */
    private val MINE = listOf(
        "chatgpt se thumbnail banao", "chat gpt se thumbnail bana do", "chatgpt se thumbnail banwao", "is video ka thumbnail chatgpt se banao",
        "chatgpt wala thumbnail banao", "chatgpt se reel cover banao", "thumbnail ka prompt chatgpt ko bhejo", "chatgpt se youtube thumbnail bana do",
        "gpt se thumbnail banao", "chatgpt se cover photo banao", "chatgpt se bina face wala thumbnail banao", "jarvis chatgpt se thumbnail banao",
        "chatgpt thumbnail", "chatgpt limit khatam kaggle se thumbnail banao", "चैटजीपीटी से थंबनेल बनाओ")
    /** Other features own these. */
    private val NOT_MINE = listOf(
        "chatgpt kholo", "chatgpt open karo", "chatgpt kya hai", "chatgpt se essay likhwao", "is video ka thumbnail bana", "teen thumbnail options do",
        "thumbnail studio kholo", "thumbnail me text badal: 5 min me app", "kaggle se photo shocked kar", "kaggle chalu hai kya", "photo me expression shocked kar",
        "ai se image banao", "edit studio kholo", "video enhance kar", "gemini kholo", "chatgpt thumbnail kya hota hai")

    @Test fun phrasesRouteToTheSheet() {
        var ok = 0; val miss = ArrayList<String>()
        for (p in MINE) { val g = HfRouter.route(p)?.tool; if (g == ID) ok++ else miss += "$p\tgot=$g" }
        val stolen = NOT_MINE.filter { HfRouter.route(it)?.tool == ID }
        report("gpt_router.txt", "chatgpt phrases: $ok/${MINE.size}\nnot-mine kept: ${NOT_MINE.size - stolen.size}/${NOT_MINE.size}\nMISSES\n" + miss.joinToString("\n") +
            "\nNOT-MINE routes\n" + NOT_MINE.joinToString("\n") { "$it → ${HfRouter.route(it)?.tool}" })
        assertEquals("misses: $miss", MINE.size, ok)
        assertTrue("stolen: $stolen", stolen.isEmpty())
        assertEquals("youtube", HfRouter.route("chatgpt se youtube thumbnail bana do")!!.args["format"])
        assertEquals("reel", HfRouter.route("chatgpt se reel cover banao")!!.args["format"])
        assertEquals("no", HfRouter.route("chatgpt se bina face wala thumbnail banao")!!.args["face"])
        assertEquals("kaggle", HfRouter.route("chatgpt limit khatam kaggle se thumbnail banao")!!.args["backup"])
        // the old thumbnail tools still get their phrases
        assertEquals("thumb_make", HfRouter.route("is video ka thumbnail bana")?.tool)
        assertEquals("thumb_options", HfRouter.route("teen thumbnail options do")?.tool)
    }

    private fun corpus(name: String): List<Pair<String, String>> = (javaClass.classLoader!!.getResourceAsStream("v145/$name.tsv") ?: File("src/test/resources/v145/$name.tsv").inputStream())
        .bufferedReader().readLines().filter { it.contains('\t') && !it.startsWith("#") }.map { it.substringBefore('\t').trim() to it.substringAfter('\t').trim() }
    private fun score(rows: List<Pair<String, String>>) = rows.count { (p, w) -> (HfRouter.route(p)?.tool ?: "chat") == w }

    @Test fun heldOutAndBlindDoNotDrop() {
        val ho = corpus("holdout"); val bl = corpus("corpus")
        V1481Gpt.enabled = false; val hb = score(ho); val bb = score(bl)
        V1481Gpt.enabled = true; val ha = score(ho); val ba = score(bl)
        val taken = (ho + bl).filter { (p, w) -> HfRouter.route(p)?.tool == ID && w != ID }
        val pct = { n: Int, d: Int -> String.format("%.1f%%", n * 100.0 / d) }
        report("gpt_heldout.txt", "HELD-OUT (${ho.size}): without $hb = ${pct(hb, ho.size)}  with $ha = ${pct(ha, ho.size)}\nBLIND (${bl.size}): without $bb = ${pct(bb, bl.size)}  with $ba = ${pct(ba, bl.size)}\nrows taken: ${taken.size}\n")
        assertTrue("taken: $taken", taken.isEmpty())
        assertEquals(hb, ha); assertEquals(bb, ba)
        assertTrue("held-out $ha/${ho.size}", ha * 1000 >= 950 * ho.size); assertTrue("blind $ba/${bl.size}", ba * 1000 >= 978 * bl.size)
    }

    @Test fun registryRow() {
        val t = HfTools.byId(ID); assertNotNull(t); t!!
        assertEquals(HfTools.Risk.SAFE, t.risk); assertEquals("n:$ID", t.exec); assertEquals(Persona.FRIDAY, t.persona)
        for (e in t.examples) assertEquals(e, ID, HfRouter.route(e)?.tool)
        org.json.JSONObject(HfTools.schema(t).toString()); org.json.JSONObject(HfTools.geminiSchema(t).toString())
        assertEquals(HfTools.ALL.size, HfTools.ids.toSet().size)
        assertTrue(ID in V146.NATIVES)
        val r = V146.native(app, ID, mapOf("format" to "youtube", "face" to "no"), "chatgpt se youtube thumbnail")!!
        assertTrue(r.toString(), r.toString().contains("ChatGPT"))
        val started = org.robolectric.Shadows.shadowOf(app).nextStartedActivity
        assertEquals(GptThumbActivity::class.java.name, started.component!!.className)
        assertEquals("YOUTUBE", started.getStringExtra(GptThumb.EXTRA_FORMAT)); assertFalse(started.getBooleanExtra(GptThumb.EXTRA_FACE, true))
    }

    private fun face(): Bitmap {
        val real = File("/home/user/tab/files/v149_plan/nishant_face.jpg")   // his photo stays OUT of the repo + APK; a plain bitmap when absent
        return (if (real.exists()) android.graphics.BitmapFactory.decodeFile(real.path) else null) ?: Bitmap.createBitmap(960, 1280, Bitmap.Config.ARGB_8888).apply { eraseColor(0xFFCC8855.toInt()) }
    }

    @Test fun shareIntentCarriesPromptAndPhoto() {
        GptThumb.faceFile(app).delete()
        val req = GptThumbReq("how to choose first coding language", face = true)
        // no photo yet → text only
        GptThumb.sendIntent(app, req).let { i -> assertEquals("text/plain", i.type); assertNull(i.getParcelableExtra<android.net.Uri>(Intent.EXTRA_STREAM)) }
        assertTrue(GptThumb.setFace(app, face(), "gallery")); assertTrue(GptThumb.hasFace(app))
        val i = GptThumb.sendIntent(app, req)
        assertEquals(Intent.ACTION_SEND, i.action); assertEquals(GptPrompt.CHATGPT_PKG, i.`package`); assertEquals("image/*", i.type)
        assertEquals(GptPrompt.build(req), i.getStringExtra(Intent.EXTRA_TEXT))
        val u = i.getParcelableExtra<android.net.Uri>(Intent.EXTRA_STREAM)!!
        assertEquals(AnyFileProvider.AUTHORITY, u.authority); assertTrue(i.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0)
        assertEquals(u, i.clipData!!.getItemAt(0).uri)
        // the provider really serves the remembered photo (inside its allowed roots)
        org.robolectric.Shadows.shadowOf(android.webkit.MimeTypeMap.getSingleton()).addExtensionMimeTypeMapping("jpg", "image/jpeg")   // the phone has this table built in
        val prov = org.robolectric.Robolectric.setupContentProvider(AnyFileProvider::class.java, AnyFileProvider.AUTHORITY)
        assertNotNull("provider serves face.jpg", prov.openFile(u, "r")); assertEquals("image/jpeg", prov.getType(u))
        // face = No → no photo even though one is remembered
        assertEquals("text/plain", GptThumb.sendIntent(app, req.copy(face = false)).type)
        // chooser fallback has no package
        assertNull(GptThumb.sendIntent(app, req, null).`package`)
    }

    @Test fun openCopiesThePromptAndSaysWhenChatGptIsMissing() {
        val req = GptThumbReq("python ya java", face = false)
        assertFalse("not installed in the test phone", GptThumb.open(app, req))
        val clip = (app.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).primaryClip!!
        assertEquals(GptPrompt.build(req), clip.getItemAt(0).text.toString())
        // installed → ACTION_SEND goes to ChatGPT
        val pm = org.robolectric.Shadows.shadowOf(app.packageManager)
        val launch = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setPackage(GptPrompt.CHATGPT_PKG)
        pm.addResolveInfoForIntent(launch, android.content.pm.ResolveInfo().apply { activityInfo = android.content.pm.ActivityInfo().apply { packageName = GptPrompt.CHATGPT_PKG; name = "com.openai.chatgpt.MainActivity"; applicationInfo = android.content.pm.ApplicationInfo().apply { packageName = GptPrompt.CHATGPT_PKG } } })
        pm.installPackage(android.content.pm.PackageInfo().apply { packageName = GptPrompt.CHATGPT_PKG; applicationInfo = android.content.pm.ApplicationInfo().apply { packageName = GptPrompt.CHATGPT_PKG } })
        if (GptThumb.chatGptInstalled(app)) {
            assertTrue(GptThumb.open(app, req))
            val sent = org.robolectric.Shadows.shadowOf(app).nextStartedActivity
            assertEquals(Intent.ACTION_SEND, sent.action); assertEquals(GptPrompt.CHATGPT_PKG, sent.`package`)
        }
    }

    @Test fun kaggleBackupWritesTheHeadlineItself() {
        GptThumb.syncForTests = true
        GptThumb.faceFile(app).delete()
        assertTrue(GptThumb.kaggle(app, GptThumbReq(""), null).say.contains("title"))
        assertTrue(GptThumb.kaggle(app, GptThumbReq("first coding language"), null).say.contains("photo"))
        GptThumb.setFace(app, face(), "gallery")
        var sentPrompt = ""
        GptThumb.kaggleEdit = { _, _, p -> sentPrompt = p; null to "notebook band" }
        val off = GptThumb.kaggle(app, GptThumbReq("first coding language"), null)
        assertNull(off.file); assertTrue(off.say, off.say.contains("Kaggle chalu karo"))
        assertTrue(sentPrompt.contains("No text"))
        GptThumb.kaggleEdit = { _, jpeg, _ -> jpeg to "ok" }
        for (f in GFormat.values()) {
            val ok = GptThumb.kaggle(app, GptThumbReq("how to choose first coding language", format = f), "Beginner friendly, Easy to learn")
            assertNotNull(ok.say, ok.file); assertTrue(ok.say.startsWith("✅"))
        }
    }
}
