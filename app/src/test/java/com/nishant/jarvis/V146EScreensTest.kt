package com.nishant.jarvis

import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.os.Looper
import android.view.View
import android.widget.FrameLayout
import org.junit.After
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

/** v1.46 EDITH screens → /tmp/v146/e/screens: build progress notification, final notification with CodeAssist/Dekho, PDF build sheet pages. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w360dp-h800dp-xhdpi")
class V146EScreensTest {
    private val app: Context get() = RuntimeEnvironment.getApplication()
    private val outDir = File("/tmp/v146/e/screens").let { if (it.parentFile?.exists() == true) it else File("build/screens146e") }
    private fun idle() = shadowOf(Looper.getMainLooper()).idle()
    private fun save(b: Bitmap, name: String) { outDir.mkdirs(); FileOutputStream(File(outDir, name)).use { b.compress(Bitmap.CompressFormat.PNG, 100, it) } }

    @Before fun setUp() {
        Prefs.init(app); Assistant.init(app); AppCtx.ctx = app; Prefs.apiKey = ""
        HandsFree.syncForTests = true; HandsFree.lockOverride = false; HfResults.clear()
        EdithVoice.inlineForTests = true; EdithVoice.running = false; EdithVoice.lastFinished = null; ForgeEngine.busy = false
        File(app.filesDir, "forge").deleteRecursively()
        app.getSharedPreferences("jarvis_v140", Context.MODE_PRIVATE).edit().clear().commit()
        shadowOf(app as android.app.Application).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
    }
    @After fun tearDown() { HandsFree.syncForTests = false; HandsFree.lockOverride = null; EdithVoice.inlineForTests = false }

    private fun shade(n: Notification, title: String, file: String) {
        val b = Notification.Builder.recoverBuilder(app, n)
        val rv = b.createBigContentView() ?: b.createContentView()
        val v = rv.apply(app, FrameLayout(app))
        val bmp = Bitmap.createBitmap(720, 520, Bitmap.Config.ARGB_8888); val c = Canvas(bmp); c.drawColor(Color.rgb(32, 33, 36))
        val card = Bitmap.createBitmap(680, 420, Bitmap.Config.ARGB_8888); Canvas(card).drawColor(Color.WHITE)
        v.measure(View.MeasureSpec.makeMeasureSpec(680, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(420, View.MeasureSpec.AT_MOST)); v.layout(0, 0, 680, v.measuredHeight); v.draw(Canvas(card))
        c.drawBitmap(card, 20f, 70f, null)
        c.drawText(title, 24f, 46f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; textSize = 26f })
        save(bmp, file)
    }

    @Test fun buildNotifications() {
        EdithVoice.progress(app, "📱 ISHA: \"water tracker\" app", EdithSteps.CODE, "ISHA likh rahi hai 2/4: WaterStore.kt")
        val nm = shadowOf(app.getSystemService(NotificationManager::class.java))
        shade(nm.allNotifications.last(), "Voice build chal raha hai (app band, sirf notification)", "e01_build_progress.png")
        val r = V146E.native(app, "e_app_build", mapOf("request" to "ek todo app banao", "palette" to "sunset"), "ek todo app banao")!!
        assertTrue(r.text, r.text.contains("ready"))
        val fin = nm.allNotifications.last()
        assertTrue(fin.actions.size == 2)
        shade(fin, "Ban gaya: CodeAssist mein kholo / Dekho", "e02_build_done.png")
        V146E.native(app, "e_app_edit", mapOf("change" to "button ka color blue karo"), "button ka color blue karo")
        shade(nm.allNotifications.last(), "\"button ka color blue karo\" (bina AI)", "e03_edit_done.png")
    }

    @Test fun ideaCard() {
        val p = IdeaLab.parse(V146EIdeaTest.PLAN, "x", "id1", 5L, listOf("Wikipedia"))!!
        IdeaStore.save(app, p)
        val act = org.robolectric.Robolectric.buildActivity(IdeaPlanActivity::class.java, android.content.Intent(app, IdeaPlanActivity::class.java).putExtra(IdeaPlanActivity.EXTRA_ID, "id1")).setup().get()
        val v = act.window.decorView.findViewById<android.view.ViewGroup>(android.R.id.content).getChildAt(0) as android.widget.ScrollView
        val w = 720
        v.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        val inner = v.getChildAt(0); val h = inner.measuredHeight.coerceAtLeast(800)
        inner.layout(0, 0, w, h)
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888); val c = Canvas(bmp); c.drawColor(Color.rgb(11, 16, 32)); inner.draw(c)
        save(bmp, "e07_idea_plan_card.png")
        assertTrue(h > 1200)
    }

    @Test fun buildSheetPages() {
        val d = DesignTemplates.build("car")
        val pages = ArrayList<Bitmap>()
        val n = BuildSheet.draw(BuildSheet.blocks(d), d.title) { i -> Bitmap.createBitmap(BuildSheet.W * 2, BuildSheet.H * 2, Bitmap.Config.ARGB_8888).also { pages += it }.let { Canvas(it).apply { drawColor(Color.WHITE); scale(2f, 2f) } } }
        assertTrue(n >= 2 && pages.size == n)
        save(pages[0], "e04_build_sheet_p1.png"); save(pages[1], "e05_build_sheet_p2.png")
        val f = BuildSheet.write(app, d).first
        assertTrue(f.length() > 2000)
        f.copyTo(File(outDir, "e06_build_sheet_car.pdf"), overwrite = true)
    }
}
