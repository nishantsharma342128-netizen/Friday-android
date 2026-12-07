package com.nishant.jarvis

import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * v1.60 previews (real renders). EDITH sample: the real EDITH prompts are dumped to /tmp/v160, an AI on the box answers them, and the
 * recorded answer runs through the real EdithPipeline + guard (now with grid / invented-offer / © year rules).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class V160PreviewTest {
    private val out = File("/tmp/v160").apply { mkdirs() }

    @Test fun edithSampleSite() {
        val request = "Landing page for my coding course 'Phone to Code Bootcamp' — learn Python and web development using only an Android phone, in Hinglish. " +
            "Sections: what you learn, who it is for, sign-up form (name, email), follow us. Instagram @phone2codee, YouTube @phonetocode."
        val dir = DesignDeal.ALL.first { it.id == "minimal" }
        File(out, "edith_system.txt").writeText(Edith.SYSTEM)
        File(out, "edith_build_prompt.txt").writeText(Edith.buildPrompt(request, "Phone to Code Bootcamp", false, dir))
        val reply = File(out, "edith_reply.txt").takeIf { it.isFile }?.readText() ?: return
        val guardPromptFile = File(out, "edith_guard_prompt.txt"); val guardReply = File(out, "edith_guard_reply.txt")
        val r = EdithPipeline.run(Edith.Project("bootcamp", "Phone to Code Bootcamp"), request, EdithPipeline.Mode.BUILD, now = 1L, direction = dir) { prompt, stage ->
            if (stage == "guard") { guardPromptFile.writeText(prompt); if (guardReply.isFile) guardReply.readText() to "recorded" else throw IllegalStateException("no guard reply yet") }
            else reply to "recorded"
        }
        val raw = File(out, "raw").apply { deleteRecursively(); mkdirs() }
        for ((k, v) in Edith.parse(reply).let { Edith.apply(emptyMap(), it).files }) File(raw, k).apply { parentFile?.mkdirs(); writeText(v) }
        val site = File(out, "site").apply { deleteRecursively(); mkdirs() }
        for ((k, v) in Edith.injectPwa(r.project)) File(site, k).apply { parentFile?.mkdirs(); writeText(v) }
        val c = r.check!!
        val raw0 = EdithGuard.review(Edith.apply(emptyMap(), Edith.parse(reply)).files, request)
        File(out, "edith_check.txt").writeText(c.line() + "\nrepaired=" + c.repaired + "\nfixed=" + c.fixed + "\ndesign=" + c.design + "\nsecurity=" + c.security +
            "\nraw_before_guard=" + (raw0.design + raw0.security).map { it.id } + "\nnotes=" + r.notes + "\nsay=" + r.say + "\n")
        assertTrue(site.list()!!.contains("index.html"))
    }

    /** The v1.59 sample (broken grid, © 2024) through the v1.60 guard: proof the deterministic layout + year fixes work on the real files. */
    @Test fun v159SampleRefixed() {
        val src = File("/tmp/v159/site").takeIf { it.isDirectory } ?: return
        val files = src.listFiles()!!.filter { it.isFile && it.name.substringAfterLast('.') in setOf("html", "css", "js", "json", "svg") }.associate { it.name to it.readText() }
        val before = SlopLint.check(files, "", 2026).map { it.id }
        val (fixed, notes) = EdithGuard.autoFix(files, "", "", 2026)
        val dst = File(out, "refix").apply { deleteRecursively(); mkdirs() }
        for ((k, v) in fixed) File(dst, k).writeText(v)
        File(out, "refix_check.txt").writeText("before=" + before + "\nafter=" + SlopLint.check(fixed, "", 2026).map { it.id } + "\nnotes=" + notes + "\n")
        assertTrue(LayoutLint.findings(fixed).isEmpty())
    }

    /** Real render of the "📅 Autopilot" section inside FRIDAY Creator Studio + the Autopilot screen (2 sample items, YouTube + Insta connected). */
    @Test fun autopilotSection() {
        val app = org.robolectric.RuntimeEnvironment.getApplication()
        Prefs.init(app)
        AiKeys.codec = object : AiKeys.Codec { override fun enc(plain: String) = "E:" + plain; override fun dec(blob: String) = blob.removePrefix("E:") }
        app.getSharedPreferences("jarvis_social", android.content.Context.MODE_PRIVATE).edit().clear().commit()
        java.io.File(app.filesDir, "friday_posts").deleteRecursively()
        SocialStore.setYt(app, true, "Phone to Code", "@phonetocode")
        val now = System.currentTimeMillis()
        SocialStore.putIg(app, SocialStore.IgAcc("17841400000000001", "phone2codee", "MEDIA_CREATOR", now, now + IgApi.TOKEN_LIFE_MS), "token")
        val tz = java.util.TimeZone.getDefault()
        fun at(days: Int, h: Int, m: Int) = java.util.Calendar.getInstance(tz).apply { timeInMillis = now; add(java.util.Calendar.DAY_OF_MONTH, days); set(java.util.Calendar.HOUR_OF_DAY, h); set(java.util.Calendar.MINUTE, m); set(java.util.Calendar.SECOND, 0) }.timeInMillis
        val st = PostScheduler.store(app)
        st.put(PostItem("p1", "/x/reel.mp4", "5 Python tricks you can run on your phone", "5 tricks in 30 sec 🚀", "", PostPlatform.ALL, at(1, 19, 30),
            mapOf(PostPlatform.YT to PostStatus.SCHEDULED, PostPlatform.IG to PostStatus.QUEUED), "voice", "", now, "reel.mp4", confirmed = true, ytId = "abc"))
        st.put(PostItem("p2", "/x/s1.jpg", "List comprehension in 8 slides", "Save this 📌", "", listOf(PostPlatform.IG), at(2, 20, 0),
            mapOf(PostPlatform.IG to PostStatus.APPROVAL), "manual", "", now, "s1.jpg", media = PostMedia.CAROUSEL, images = listOf("/x/s1.jpg", "/x/s2.jpg", "/x/s3.jpg", "/x/s4.jpg", "/x/s5.jpg", "/x/s6.jpg", "/x/s7.jpg", "/x/s8.jpg")))
        fun render(a: android.app.Activity, h: Int): android.graphics.Bitmap {
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            val v = a.window.decorView
            v.measure(android.view.View.MeasureSpec.makeMeasureSpec(1080, android.view.View.MeasureSpec.EXACTLY), android.view.View.MeasureSpec.makeMeasureSpec(h, android.view.View.MeasureSpec.EXACTLY))
            v.layout(0, 0, 1080, h)
            return android.graphics.Bitmap.createBitmap(1080, h, android.graphics.Bitmap.Config.ARGB_8888).also { v.draw(android.graphics.Canvas(it)) }
        }
        fun find(v: android.view.View, text: String): android.view.View? {
            if (v is android.widget.TextView && v.text.toString() == text) return v
            if (v is android.view.ViewGroup) for (i in 0 until v.childCount) find(v.getChildAt(i), text)?.let { return it }
            return null
        }
        // Studio: scroll the real screen to the Autopilot section
        val studio = org.robolectric.Robolectric.buildActivity(FridayStudioActivity::class.java, android.content.Intent().putExtra("offline", true)).setup().get()
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        render(studio, 2340)
        val sec = find(studio.window.decorView, "📅 AUTOPILOT")!!
        val scroll = generateSequence(sec.parent as? android.view.View) { it.parent as? android.view.View }.firstOrNull { it is android.widget.ScrollView } as android.widget.ScrollView
        var y = 0; var p: android.view.View = sec; while (p !== scroll.getChildAt(0)) { y += p.top; p = p.parent as android.view.View }
        scroll.scrollTo(0, y - 40)
        val s1 = render(studio, 2340)
        val q = org.robolectric.Robolectric.buildActivity(PostSchedulerActivity::class.java).setup().get()
        val s2 = render(q, 2340)
        val sheet = android.graphics.Bitmap.createBitmap(1080 * 2 + 60, 2340, android.graphics.Bitmap.Config.ARGB_8888)
        val c = android.graphics.Canvas(sheet); c.drawColor(android.graphics.Color.rgb(0x10, 0x14, 0x16))
        c.drawBitmap(s1, 0f, 0f, null); c.drawBitmap(s2, 1080f + 60f, 0f, null)
        File(out, "autopilot.jpg").outputStream().use { sheet.compress(android.graphics.Bitmap.CompressFormat.JPEG, 88, it) }
        assertTrue(File(out, "autopilot.jpg").length() > 50_000)
    }
}
