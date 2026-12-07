package com.nishant.jarvis

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.ScrollView
import android.widget.TextView
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.FileOutputStream

/** v1.22 Robolectric renders → app/build/screens/v122_*.png (AI Creator, AI form, custom AI chat, EDITH AI templates, Studio, packs, carousel, calendar). */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi")
class V122ScreensTest {
    private val app get() = RuntimeEnvironment.getApplication()
    private fun all(v: View): String = if (v is TextView) v.text.toString() + "\n" + v.text.toString().lowercase() + "\n" else if (v is ViewGroup) (0 until v.childCount).joinToString("") { all(v.getChildAt(it)) } else ""
    private fun scrolls(v: View): List<ScrollView> = (if (v is ScrollView) listOf(v) else emptyList()) + (if (v is ViewGroup) (0 until v.childCount).flatMap { scrolls(v.getChildAt(it)) } else emptyList())
    private fun png(b: Bitmap, name: String) { val f = File("build/screens/$name"); f.parentFile?.mkdirs(); FileOutputStream(f).use { b.compress(Bitmap.CompressFormat.PNG, 100, it) } }
    /** Tall render of the scroll content that contains [marker] (whole page, not just the first screen). */
    private fun saveTall(root: View, name: String, marker: String? = null, bg: Int = UiKit.BG) {
        shadowOf(Looper.getMainLooper()).idle()
        val sv = scrolls(root).firstOrNull { marker == null || all(it).contains(marker) } ?: error("no scroll with $marker")
        val content = sv.getChildAt(0)
        content.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        val h = content.measuredHeight.coerceIn(800, 9000)
        content.layout(0, 0, 1080, h)
        val bmp = Bitmap.createBitmap(1080, h, Bitmap.Config.ARGB_8888); val c = Canvas(bmp); c.drawColor(bg); content.draw(c)
        png(bmp, name)
    }
    /** Whole window (for screens with a fixed input bar, e.g. chat). */
    private fun saveWindow(a: android.app.Activity, name: String) {
        shadowOf(Looper.getMainLooper()).idle()
        val v = a.window.decorView
        v.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(2340, View.MeasureSpec.EXACTLY)); v.layout(0, 0, 1080, 2340)
        val b = Bitmap.createBitmap(1080, 2340, Bitmap.Config.ARGB_8888); v.draw(Canvas(b)); png(b, name)
    }

    @Before fun setUp() {
        Prefs.init(app); McuStore.reinit(app); AiStore.reinit(app); StudioStore.reinit(app); Prefs.persona = Persona.FRIDAY
        File(app.filesDir, "ai_creator/ais.json").delete()
        shadowOf(app).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS, android.Manifest.permission.RECORD_AUDIO)
    }
    private fun seedAis(): AiCreator.Ai {
        val r = AiCreator.fromDraft(AiCreator.parseCreate("ISHA, ek AI bana jiska naam ROCKY ho, gym trainer, Hindi mein bole")!!, "ai_rocky", 1L, 0)
        assertNull(AiStore.save(r))
        assertNull(AiStore.save(AiCreator.fromDraft(AiCreator.parseCreate("naya AI banao naam Priya, maths teacher ladki, English mein bole")!!, "ai_priya", 2L, 2)))
        return r
    }

    @Test fun aiCreatorList() {
        seedAis()
        val a = Robolectric.buildActivity(AiCreatorActivity::class.java).setup().get()
        val t = all(a.window.decorView)
        assertTrue(t.contains("ROCKY")); assertTrue(t.contains("meri ai (2/10)")); assertTrue(t.contains("AI Chatbot")); assertTrue(t.contains("Notes Summarizer")); assertTrue(t.contains("zinda/sentient nahi"))
        saveTall(a.window.decorView, "v122_ai_creator.png")
    }

    @Test fun aiCreatorForm() {
        val a = Robolectric.buildActivity(AiFormActivity::class.java, Intent(app, AiFormActivity::class.java).putExtra("draft_text", "ISHA, ek AI bana jiska naam ROCKY ho, gym trainer, Hindi mein bole")).setup().get()
        val t = all(a.window.decorView)
        assertEquals("ROCKY", a.name); assertEquals(AiCreator.Kind.FITNESS, a.kind); assertEquals("Hindi", a.language)
        assertTrue(t.contains("Awaaz")); assertTrue(t.contains("Madhur"))
        saveTall(a.window.decorView, "v122_ai_form.png")
        assertNull(a.save()); assertEquals("ROCKY", AiStore.all().single().name)
    }

    @Test fun customAiChat() {
        val r = seedAis()
        AiStore.addChat(r.id, "you", "ROCKY, aaj ka workout?")
        AiStore.addChat(r.id, "ai", "Aaj chest day hai! 3 set pushups (12-12-10), 3 set incline pushups, phir 5 minute stretching. Paani peete rehna 💪")
        AiStore.addChat(r.id, "you", "python mein list kaise banate hain")
        AiStore.addChat(r.id, "ai", AiCreator.handoffLine(r, Persona.EDITH))
        val a = Robolectric.buildActivity(AiChatActivity::class.java, Intent(app, AiChatActivity::class.java).putExtra("id", r.id)).setup().get()
        val t = all(a.window.decorView)
        assertTrue(t.contains("chest day")); assertTrue(t.contains("ISHA ka kaam")); assertTrue(t.contains("Voice chat"))
        saveWindow(a, "v122_custom_ai_chat.png")
    }

    @Test fun edithAiTemplates() {
        Prefs.edithProject = ""
        val a = Robolectric.buildActivity(EdithActivity::class.java).setup().get()
        shadowOf(Looper.getMainLooper()).idle()
        val t = all(a.window.decorView)
        assertTrue(t.contains("AI wale apps")); EdithAiApps.ALL.forEach { assertTrue(it.name, t.contains(it.name)) }
        saveTall(a.window.decorView, "v122_ai_app_templates.png", "AI wale apps", EdithUi.BG)
    }

    @Test fun studioHome() {
        McuStore.profile().learn("python list aur react hooks", System.currentTimeMillis(), 20); McuStore.saveProfile()
        val a = Robolectric.buildActivity(FridayStudioActivity::class.java, Intent(app, FridayStudioActivity::class.java).putExtra("offline", true)).setup().get()
        val f = File("src/test/resources/v122/")
        val up = StudioRss.youtube(File(f, "yt_face.xml").readText()) + StudioRss.youtube(File(f, "yt_faceless.xml").readText())
        a.ideas = StudioIdeas.ideas(listOf("Python", "React"), up.map { it.title }, StudioRss.trends(File(f, "trends_in.xml").readText()), StudioRss.news(File(f, "news_tech.xml").readText()), n = 6)
        a.note = "Signals: ${up.size} purane uploads (repeat nahi), 15 tech news, 10 Google Trends"
        a.render()
        val t = all(a.window.decorView)
        assertTrue(t.contains("@phonetocode")); assertTrue(t.contains("@phone2codee")); assertTrue(t.contains("aaj ke ideas")); assertTrue(t.contains("khud kuch post/upload nahi"))
        saveTall(a.window.decorView, "v122_friday_studio.png")
    }

    @Test fun videoPack() {
        val a = Robolectric.buildActivity(VideoPackActivity::class.java, Intent(app, VideoPackActivity::class.java).putExtra("topic", "Python list comprehension")).setup().get()
        val t = all(a.window.decorView)
        assertTrue(t.contains("Python List Comprehension in 60 Seconds")); assertTrue(t.contains("Hook (pehle 3 sec)")); assertTrue(t.contains("Pinned comment")); assertTrue(t.contains("Thumbnail text"))
        saveTall(a.window.decorView, "v122_video_pack.png")
    }

    @Test fun instaPackAndSlide() {
        val a = Robolectric.buildActivity(InstaPackActivity::class.java, Intent(app, InstaPackActivity::class.java).putExtra("topic", "Python list comprehension")).setup().get()
        val t = all(a.window.decorView)
        assertTrue(t.contains("carousel")); assertTrue(t.contains("Hashtags · Micro")); assertTrue(t.contains("general guidance"))
        saveTall(a.window.decorView, "v122_insta_pack.png")
        val p = a.pack!!
        png(CarouselRender.render(p.slides[0], p.slides.size, "@phone2codee"), "v122_carousel_slide1.png")
        png(CarouselRender.render(p.slides[2], p.slides.size, "@phone2codee"), "v122_carousel_slide3.png")
    }

    @Test fun calendar() {
        val tz = McuStore.tz; val now = System.currentTimeMillis()
        val start = StudioCalendar.weekStart(now, tz); val days = StudioCalendar.weekDays(start, tz)
        StudioStore.calendar = listOf(
            StudioCalendar.Item("c1", days[0], 19 * 60, StudioChannels.FACE, "Python List Comprehension", StudioIdeas.Format.SHORT, done = true),
            StudioCalendar.Item("c2", days[2], 19 * 60, StudioChannels.INSTA, "CSS Flexbox in One Short", StudioIdeas.Format.CAROUSEL),
            StudioCalendar.Item("c3", days[4], 20 * 60, StudioChannels.FACELESS, "Termux Commands Every Coder Needs", StudioIdeas.Format.SHORT, remind = false))
        val a = Robolectric.buildActivity(ContentCalendarActivity::class.java).setup().get()
        val t = all(a.window.decorView)
        assertTrue(t.contains("CSS Flexbox")); assertTrue(t.contains("Done ✓")); assertTrue(t.contains("🔕 Off")); assertTrue(t.contains("Mere baare mein"))
        saveTall(a.window.decorView, "v122_calendar.png")
    }

    @Test fun commentReply() {
        val a = Robolectric.buildActivity(CommentReplyActivity::class.java, Intent(app, CommentReplyActivity::class.java).putExtra("comment", "Bhai python phone pe kaise chalayein? Pydroid mein error aa raha")).setup().get()
        assertEquals(3, a.drafts.size)
        saveTall(a.window.decorView, "v122_comment_reply.png")
    }
}
