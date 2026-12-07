package com.nishant.jarvis

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.view.View
import android.widget.FrameLayout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.FileOutputStream
import java.util.Calendar

/** v1.46 FRIDAY + browser/PDF/links on Robolectric: routes (and what they must NOT steal), registry rows, compare + price watch with saved pages,
 *  post-time reminder notification, headless PDF ask / flashcards / quiz on a real PDF, reel text; notification screenshots → /tmp/v146/f/screens. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w360dp-h800dp-xhdpi")
class V146FAndroidTest {
    private val app: Context get() = RuntimeEnvironment.getApplication()
    private fun fx(n: String) = (javaClass.classLoader!!.getResourceAsStream("v146f/$n") ?: File("src/test/resources/v146f/$n").inputStream()).readBytes()
    private fun fxs(n: String) = String(fx(n))
    private val outDir = File("/tmp/v146/f/screens").let { if (it.parentFile?.exists() == true) it else File("build/screens146f") }

    @Before fun setUp() {
        Prefs.init(app); Assistant.init(app); AppCtx.ctx = app; Prefs.apiKey = ""
        HandsFree.syncForTests = true; HandsFree.lockOverride = false; HfResults.clear()
        shadowOf(app as android.app.Application).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS, android.Manifest.permission.READ_MEDIA_VIDEO)
        app.getSharedPreferences("v146f", Context.MODE_PRIVATE).edit().clear().commit()
        V146FAndroid.fetch = { u -> when {
            u.contains("amazon.in") -> fxs("amazon_search.html"); u.contains("flipkart.com") -> fxs("flipkart_search.html"); u.contains("croma.com") -> fxs("croma_search.json")
            u.contains("instagram.com") -> fxs("insta_embed.html"); else -> throw NetError(403, "") } }
    }
    @After fun tearDown() { HandsFree.syncForTests = false; HandsFree.lockOverride = null; V146FAndroid.fetch = { V146FAndroid.http(it) }; V146FAndroid.videosOverride = null; V146FAndroid.pdfOverride = null; V146FAndroid.quiz = null; V146FAndroid.lastCards = emptyList() }

    private fun route(p: String) = HfRouter.route(p)?.tool ?: "chat"

    @Test fun routesAndDoesNotSteal() {
        val want = mapOf(
            "gallery ki aaj ki videos se reel bana" to "friday_today_reel", "aaj ki saari videos jod ke reel banao" to "friday_today_reel", "kal ki videos se short bana do" to "friday_today_reel",
            "friday aaj ki clips se reel banao" to "friday_today_reel",
            "cricket pe creator reel bana" to "friday_creator_reel", "ai tools topic pe cartoon short banao" to "friday_creator_reel", "faceless reel bana do motivation pe" to "friday_creator_reel",
            "tech pe posting plan ke reminders laga do" to "friday_plan_reminders", "is hafte ka content plan reminders mein daal 7 baje" to "friday_plan_reminders",
            "redmi note 13 ka price sab site pe compare karo" to "shop_compare", "boat airdopes sabse sasta kahan hai" to "shop_compare", "amazon aur flipkart pe iphone 15 ka price compare karo" to "shop_compare",
            "samsung m35 kahan sasta milega" to "shop_compare",
            "is phone ka price 15000 se kam ho to batana" to "price_watch", "redmi note 13 ka price 14000 se neeche aaye to alert karna" to "price_watch", "jbl speaker 3k se kam ho jaye to bata dena price" to "price_watch",
            "mere price watch dikhao" to "price_watch_list", "kaun kaun se price alert lage hain" to "price_watch_list",
            "redmi wala price watch hatao" to "price_watch_stop", "saare price alert band karo" to "price_watch_stop",
            "downloads ki last pdf se poocho chapter 2 mein kya hai" to "pdf_ask", "latest pdf se batao exam kab hai" to "pdf_ask", "download wali nayi pdf ka summary batao" to "pdf_ask",
            "is pdf se 10 flashcards bana" to "pdf_flashcards", "notes se flashcards banao" to "pdf_flashcards",
            "quiz lo" to "pdf_quiz", "is pdf se 5 sawal ka quiz lo" to "pdf_quiz", "mera quiz shuru karo" to "pdf_quiz",
            "is reel ka transcript nikalo" to "link_reel_text", "is reel mein kya bola hai" to "link_reel_text",
            "is video jaisa edith app bana" to "link_to_app", "is reel jaisa app banao" to "link_to_app",
            "is reel jaisa friday reel bana" to "link_to_reel", "is video jaisa cartoon short bana" to "link_to_reel")
        val keep = mapOf(
            "amazon pe 1000 ke andar earbuds dhundo aur compare karo" to "browser_agent", "amazon pe earbuds compare karo" to "browser_agent", "flipkart pe 15000 ke andar phone dhundo" to "browser_agent",
            "is pdf ka summary batao" to "pdf_chat", "downloads me jo resume pdf hai wo dhundo" to "files", "meri pdf files dikhao" to "files",
            "ek quiz app banao compose me sunset color me" to "app_build", "10 photos ko jod ke ek reel banao" to "edit_anything", "is reel ka caption kya hai batao" to "link_caption",
            "is video jaisa script likh do" to "link_script", "bitcoin price right now" to "rates", "is hafte ka posting plan banao" to "content_calendar",
            "kal sham 6 baje reel post schedule karo" to "post_schedule", "agli reel pe jao swipe karke" to "swipe", "is comment ka reply likho \"bhai bakwas video\"" to "comment_reply")
        val bad = (want + keep).filter { (p, t) -> route(p) != t }.map { (p, t) -> "$p → ${route(p)} (want $t)" }
        assertTrue(bad.joinToString("\n"), bad.isEmpty())
        assertEquals("15000", HfRouter.route("is phone ka price 15000 se kam ho to batana")!!.args["target"])
        assertEquals("cartoon", HfRouter.route("ai tools topic pe cartoon short banao")!!.args["style"])
        assertEquals("ai tools", HfRouter.route("ai tools topic pe cartoon short banao")!!.args["topic"])
        assertEquals("kal", HfRouter.route("kal ki videos se short bana do")!!.args["day"])
    }

    @Test fun registryRowsAndRisk() {
        val risk = mapOf("friday_today_reel" to HfTools.Risk.SAFE, "friday_creator_reel" to HfTools.Risk.SAFE, "friday_plan_reminders" to HfTools.Risk.SAFE, "shop_compare" to HfTools.Risk.SAFE,
            "price_watch" to HfTools.Risk.SAFE, "price_watch_list" to HfTools.Risk.SAFE, "price_watch_stop" to HfTools.Risk.SAFE, "pdf_ask" to HfTools.Risk.SAFE, "pdf_flashcards" to HfTools.Risk.SAFE,
            "pdf_quiz" to HfTools.Risk.SAFE, "link_reel_text" to HfTools.Risk.SAFE, "link_to_app" to HfTools.Risk.SAFE, "link_to_reel" to HfTools.Risk.SAFE,
            "post_schedule" to HfTools.Risk.CONFIRM, "comment_reply" to HfTools.Risk.SAFE)
        for ((id, r) in risk) { val t = HfTools.byId(id); assertNotNull(id, t); assertEquals(id, r, t!!.risk); assertTrue(id, t.exec.startsWith("n:") && t.exec.substringAfter(':') in V146.NATIVES); assertTrue(t.examples.size >= 2 && t.keys.isNotEmpty()) }
        for (t in V146F.TOOLS + V146F.OVERRIDES) for (e in t.examples) assertEquals("example \"$e\"", t.id, route(e))
        assertNull(V146F.native(app, "not_mine", emptyMap(), ""))
        assertEquals("n:friday_post_schedule", HfTools.byId("post_schedule")!!.exec)
    }

    @Test fun compareAcrossSitesCheapestFirst() {
        val r = V146F.native(app, "shop_compare", mapOf("query" to "redmi note 13"), "redmi note 13 ka price sab site pe compare karo")!!
        assertTrue(r.text, r.text.contains("1. Flipkart — ₹13,980")); assertTrue(r.text.contains("2. Amazon — ₹25,999") || r.text.contains("2. Amazon"))
        assertEquals("redmi note 13", r.data["query"]); assertEquals("13980", r.data["price"])
        val none = V146F.native(app, "shop_compare", mapOf("query" to "women kurti", "sites" to "myntra,meesho"), "")!!   // both blocked in this fake → honest
        assertTrue(none.text, none.text.contains("kisi site se nahi mila"))
    }

    private fun notif(match: (Notification) -> Boolean): Notification? = shadowOf(app.getSystemService(NotificationManager::class.java)).allNotifications.firstOrNull(match)
    private fun shot(n: Notification, title: String, file: String) {
        val rv = Notification.Builder.recoverBuilder(app, n).createBigContentView() ?: Notification.Builder.recoverBuilder(app, n).createContentView()
        val v = rv.apply(app, FrameLayout(app))
        val bmp = Bitmap.createBitmap(720, 480, Bitmap.Config.ARGB_8888); val c = Canvas(bmp); c.drawColor(Color.rgb(32, 33, 36))
        val card = Bitmap.createBitmap(680, 380, Bitmap.Config.ARGB_8888); Canvas(card).drawColor(Color.WHITE)
        v.measure(View.MeasureSpec.makeMeasureSpec(680, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(380, View.MeasureSpec.AT_MOST)); v.layout(0, 0, 680, v.measuredHeight); v.draw(Canvas(card))
        c.drawBitmap(card, 20f, 60f, null)
        c.drawText(title, 24f, 40f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; textSize = 24f })
        outDir.mkdirs(); FileOutputStream(File(outDir, file)).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test fun priceWatchAlarmAndNotification() {
        val r = V146F.native(app, "price_watch", mapOf("query" to "redmi note 13", "target" to "13000"), "redmi note 13 ka price 13000 se kam ho to batana")!!
        assertTrue(r.text, r.text.contains("target ₹13,000") && r.text.contains("Abhi sabse sasta Flipkart pe ₹13,980"))
        val am = shadowOf(app.getSystemService(AlarmManager::class.java))
        assertTrue("repeating alarm armed", am.scheduledAlarms.any { it.interval == V146FWatch.EVERY_MS })
        assertEquals(1, V146FAndroid.watches(app).size); assertEquals(13980, V146FAndroid.watches(app)[0].lastPrice)
        assertNull(notif { it.extras.getString(Notification.EXTRA_TITLE).orEmpty().contains("Price gira") })
        // three hours later Flipkart drops one listing to 12,999
        V146FAndroid.fetch = { u -> when { u.contains("flipkart.com") -> fxs("flipkart_search.html").replace("\"displayPrice\":13980", "\"displayPrice\":12999"); u.contains("amazon.in") -> fxs("amazon_search.html"); else -> throw NetError(403, "") } }
        val posted = V146FAndroid.checkWatches(app)
        assertEquals(1, posted.size); assertTrue(posted[0], posted[0].contains("Flipkart pe ₹12,999"))
        val n = notif { it.extras.getString(Notification.EXTRA_TITLE).orEmpty().contains("Price gira") }
        assertNotNull(n); assertNotNull(n!!.contentIntent)
        shot(n, "📉 Price watch: target se neeche aaya → notification", "f1_price_drop_notification.png")
        assertTrue(V146FAndroid.checkWatches(app).isEmpty())                  // no repeat ping the same day
        assertTrue(V146F.native(app, "price_watch_list", emptyMap(), "")!!.text.contains("redmi note 13 — target ₹13,000 · abhi ₹12,999 (Flipkart)"))
        assertTrue(V146F.native(app, "price_watch_stop", mapOf("which" to "redmi"), "")!!.text.contains("redmi note 13"))
        assertTrue(V146FAndroid.watches(app).isEmpty())
        assertTrue(V146F.native(app, "price_watch", emptyMap(), "is phone ka price kam ho to batana")!!.text.contains("Kitne rupaye"))
    }

    @Test fun postTimeReminderNotification() {
        val vid = File(app.filesDir, "autoedit/postq/q_test.mp4").apply { parentFile?.mkdirs(); writeBytes(ByteArray(2048)) }
        val at = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, 1); set(Calendar.HOUR_OF_DAY, 18); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0) }.timeInMillis
        run {
            val item = PostScheduler.add(app, PostItem("ptest1", vid.absolutePath, "3 AI tools for students", "3 AI tools jo har student ko pata hone chahiye 🔥 #aitools", "", listOf(PostPlatform.IG), at, emptyMap(), "voice", "", at - 3_600_000, "FRIDAY reel"))
            V146FAndroid.armPostReminder(app, item.id, at)
            assertTrue(shadowOf(app.getSystemService(AlarmManager::class.java)).scheduledAlarms.any { it.triggerAtTime == at })
            val n = V146FAndroid.firePostReminder(app, item.id)
            assertNotNull(n)
            assertEquals("📤 6 baje wali post ka time", n!!.extras.getString(Notification.EXTRA_TITLE))
            assertTrue(n.extras.getCharSequence(Notification.EXTRA_BIG_TEXT).toString().contains("ek tap"))
            assertNotNull(n.contentIntent)
            shot(n, "📤 Post time: awaaz + Share (video + caption bhara hua)", "f2_post_time_notification.png")
            PostScheduler.mark(app, item.id, PostPlatform.IG, PostStatus.POSTED, "done")
            assertNull(V146FAndroid.firePostReminder(app, item.id))          // already posted → quiet
        }
    }

    @Test fun todayReelPicksGalleryVideos() {
        V146FAndroid.videosOverride = { _, _ -> emptyList() }
        assertTrue(V146F.native(app, "friday_today_reel", emptyMap(), "gallery ki aaj ki videos se reel bana")!!.text.contains("aaj ki koi video nahi mili"))
        val now = System.currentTimeMillis()
        V146FAndroid.videosOverride = { _, r -> listOf(V146FMedia.Vid(1, "content://media/external/video/media/1", "a.mp4", r.first + 1000, 12_000), V146FMedia.Vid(2, "content://media/external/video/media/2", "b.mp4", r.first + 2000, 8_000),
            V146FMedia.Vid(3, "content://media/external/video/media/3", "c.mp4", r.first + 3000, 20_000), V146FMedia.Vid(4, "content://media/external/video/media/4", "old.mp4", r.first - 5000, 20_000)) }
        val r = V146F.native(app, "friday_today_reel", emptyMap(), "gallery ki aaj ki videos se reel bana")!!
        assertTrue(r.text, r.text.contains("aaj ki 3 videos se reel bana rahi hoon"))
        assertEquals(listOf("a.mp4", "b.mp4", "c.mp4"), MultiStore.clips.map { it.name })
        assertEquals(MType.REEL, MultiStore.params.type)
        assertTrue(now > 0)
        V146FAndroid.videosOverride = { _, _ -> emptyList() }
        assertTrue(V146F.native(app, "friday_creator_reel", mapOf("topic" to "cricket"), "cricket pe creator reel bana")!!.text.contains("recording se banta hai"))
    }

    @Test fun pdfAskFlashcardsQuizHeadless() {
        val pdf = File(app.cacheDir, "notes.pdf").apply { writeBytes(fx("notes.pdf")) }
        V146FAndroid.pdfOverride = { V146FAndroid.Pdf(pdf, null, "notes.pdf", pdf.lastModified()) }
        val r = V146F.native(app, "pdf_ask", mapOf("question" to "unit test exam kab hai"), "latest pdf se batao exam kab hai")!!
        assertTrue(r.text, r.text.contains("Downloads ki \"notes.pdf\"") && r.text.contains("14 November"))
        val docs = DocStore.list(app).size
        V146F.native(app, "pdf_ask", mapOf("question" to "chlorophyll kya hai"), "")
        assertEquals("imported once, reused", docs, DocStore.list(app).size)
        val f = V146F.native(app, "pdf_flashcards", mapOf("count" to "5"), "is pdf se 5 flashcards bana")!!
        assertTrue(f.text, f.text.contains("Photosynthesis kya hai?") && f.text.contains("Chlorophyll kya hai?") && f.text.contains("(offline)"))
        assertTrue(V146FAndroid.lastCards.size in 3..5)
        val q = V146F.native(app, "pdf_quiz", mapOf("count" to "3"), "quiz lo")!!
        assertTrue(q.text.startsWith("🧠 Quiz shuru")); assertNotNull(V146FAndroid.quiz)
        V146FAndroid.pdfOverride = { null }
        V146FAndroid.quiz = null
        DocStore.list(app).forEach { DocStore.delete(app, it.id) }
        assertTrue(V146F.native(app, "pdf_ask", emptyMap(), "downloads ki last pdf se poocho")!!.text.contains("All files access"))
    }

    @Test fun reelTextAndLinkIdea() {
        val r = V146F.native(app, "link_reel_text", mapOf("url" to "https://www.instagram.com/reel/C9abcDEF12/"), "is reel ka transcript nikalo")!!
        assertTrue(r.text, r.text.contains("@techwithnishant") && r.text.contains("3 AI tools") && r.text.contains("transcript"))
        V146FAndroid.fetch = { throw NetError(429, "") }
        val wall = V146F.native(app, "link_reel_text", mapOf("url" to "https://www.instagram.com/reel/C9abcDEF12/"), "")!!
        assertTrue(wall.text.contains("login"))
        V146FAndroid.fetch = { fxs("insta_embed.html") }
        assertEquals("3 AI tools jo har student ko pata hone chahiye 🔥", V146FAndroid.linkIdea(app, "https://www.instagram.com/reel/C9abcDEF12/", true))
    }

    @Test fun universalLinkSummary() {
        V146FAndroid.fetch = { u -> when { u.contains("science.example") -> fxs("article.html"); u.contains("instagram.com") -> fxs("insta_embed.html")
            u.contains("youtube.com/watch") -> String(javaClass.classLoader!!.getResourceAsStream("v128/yt_watch.html")?.readBytes() ?: File("src/test/resources/v128/yt_watch.html").readBytes()); else -> throw NetError(404, "") } }
        val a = V146F.native(app, "link_summary_v2", mapOf("url" to "https://science.example/gaganyaan"), "ye link summarize karo")!!
        assertTrue(a.text, a.text.contains("ISRO launches Gaganyaan test flight") && a.text.contains("offline") && a.text.contains("Sriharikota"))
        assertTrue(a.text, !a.text.contains("Buy now"))
        val p = V146F.native(app, "link_summary_v2", mapOf("url" to "https://science.example/gaganyaan", "style" to "points"), "")!!
        assertTrue(p.text, p.text.contains("• "))
        val ig = V146F.native(app, "link_summary_v2", mapOf("url" to "https://www.instagram.com/reel/C9abcDEF12/"), "")!!
        assertTrue(ig.text, ig.text.contains("sirf caption mila") && ig.text.contains("3 AI tools"))
        val yt = V146F.native(app, "link_summary_v2", mapOf("url" to "https://www.youtube.com/watch?v=dQw4w9WgXcQ"), "is video ka summary do")!!
        assertTrue(yt.text, yt.text.startsWith("🔗 ") && yt.data["url"] == "https://www.youtube.com/watch?v=dQw4w9WgXcQ")
        V146FAndroid.fetch = { throw NetError(403, "") }
        assertTrue(V146F.native(app, "link_summary_v2", mapOf("url" to "https://www.instagram.com/reel/C9abcDEF12/"), "")!!.text.contains("login"))
        assertEquals("points", V146FSum.style("is video ke key points do")); assertEquals("full", V146FSum.style("poora summary do")); assertEquals("short", V146FSum.style("summary do"))
    }

    @Test fun commentReplyAndPlanReminders() {
        val c = V146F.native(app, "friday_comment_reply", mapOf("comment" to "bhai bakwas video"), "")!!
        assertTrue(c.text, c.text.contains("Feedback ke liye shukriya"))
        app.getSharedPreferences("hands_free", Context.MODE_PRIVATE).edit().clear().commit()
        val p = V146F.native(app, "friday_plan_reminders", mapOf("topic" to "tech", "time" to "7 baje"), "tech pe posting plan ke reminders laga do 7 baje")!!
        assertTrue(p.text, p.text.contains("7 din ka posting plan"))
        assertEquals(7, HfReminders.all(app).size)
    }
}
