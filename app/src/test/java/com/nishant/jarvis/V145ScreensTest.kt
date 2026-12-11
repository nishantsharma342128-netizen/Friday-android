package com.nishant.jarvis

import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ScrollView
import android.widget.TextView
import org.junit.After
import org.junit.Assert.assertTrue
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

/** v1.45 screens (720 px wide) → /home/user/tab/files/jarvis_v1.45_screens/: widget on a home screen, type box, notification with ⌨️ Likho, hands-free chat (real tool output), Self-check readiness. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w360dp-h800dp-xhdpi")
class V145ScreensTest {
    private val app: Context get() = RuntimeEnvironment.getApplication()
    private val outDir = File("/home/user/tab/files/jarvis_v1.45_screens").let { if (it.parentFile?.exists() == true) it else File("build/screens145") }
    private fun idle() = shadowOf(Looper.getMainLooper()).idle()
    private fun save(b: Bitmap, name: String) { outDir.mkdirs(); FileOutputStream(File(outDir, name)).use { b.compress(Bitmap.CompressFormat.PNG, 100, it) } }
    private fun texts(v: View, out: StringBuilder = StringBuilder()): String { if (v is TextView) out.append(v.text).append('\n'); if (v is ViewGroup) for (i in 0 until v.childCount) texts(v.getChildAt(i), out); return out.toString() }
    private fun scrolls(v: View): List<ScrollView> = if (v is ScrollView) listOf(v) else if (v is ViewGroup) (0 until v.childCount).flatMap { scrolls(v.getChildAt(it)) } else emptyList()
    private fun drawView(v: View, w: Int, h: Int): Bitmap {
        v.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY)); v.layout(0, 0, w, h)
        val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888); v.draw(Canvas(b)); return b
    }
    private fun vr(id: String, title: String, owner: String) = """"videoRenderer":{"videoId":"$id","title":{"runs":[{"text":"$title"}]},"ownerText":{"runs":[{"text":"$owner"}]},"lengthText":{"simpleText":"12:40"}}"""

    @Before fun setUp() {
        Prefs.init(app); Assistant.init(app); AppCtx.ctx = app; Prefs.onboarded = true; Prefs.introSeen = true; Prefs.v124IntroSeen = true; Prefs.apiKey = ""
        Prefs.lookJson = ""; HomeLook.reload(); Prefs.serviceWanted = false; Prefs.persona = Persona.JARVIS; Prefs.greeting = false; Prefs.listenOnOpen = false
        File(app.filesDir, "home_chat/chat.json").delete(); ChatStore.reinit(app); Assistant.log.clear()
        shadowOf(app as android.app.Application).grantPermissions(android.Manifest.permission.RECORD_AUDIO, android.Manifest.permission.POST_NOTIFICATIONS)
        HandsFree.syncForTests = true; HandsFree.lockOverride = false; HfResults.clear()
        app.getSharedPreferences("hands_free", Context.MODE_PRIVATE).edit().clear().commit()
        HandsFree.ytFetch = { _ -> "{" + vr("abc123XYZ00", "Kotlin Tutorial for Beginners", "Code Guru") + "," + vr("def456XYZ00", "Android App in 1 Hour", "Learn Fast") + "}" }
    }
    @After fun tearDown() { HfHooks.uninstall(); HandsFree.syncForTests = false; HandsFree.lockOverride = null; HandsFree.ytFetch = null; HfReady.override = null }

    @Test fun widgetOnHomeScreen() {
        val w = 720; val h = 900
        val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888); val c = Canvas(b)
        c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), Paint().apply { shader = LinearGradient(0f, 0f, 0f, h.toFloat(), Color.rgb(30, 41, 79), Color.rgb(12, 74, 110), Shader.TileMode.CLAMP) })
        val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; textSize = 30f }
        c.drawText("Home screen — JARVIS widgets (v1.45)", 36f, 70f, tp)
        val big = HfWidget.views(app, false).apply(app, FrameLayout(app))
        val bb = drawView(big, 660, 136); c.drawBitmap(bb, 30f, 120f, null)
        tp.textSize = 24f; tp.color = Color.argb(220, 255, 255, 255)
        c.drawText("4×1: mic = seedha sunna · chips = bina app khole · last = likho", 30f, 296f, tp)
        val mini = HfWidget.views(app, true).apply(app, FrameLayout(app))
        val mb = drawView(mini, 136, 136); c.drawBitmap(mb, 30f, 340f, null)
        c.drawText("1×1 mic", 40f, 510f, tp)
        // app icons row for scale
        val ip = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(70, 255, 255, 255) }
        for (i in 0 until 4) c.drawRoundRect(RectF(60f + i * 165f, 620f, 172f + i * 165f, 732f), 30f, 30f, ip)
        assertTrue(texts(big).contains("Mausam"))   // v1.72 default quick buttons
        save(b, "01_widget_home.png")
    }

    @Test fun typeBox() {
        val a = Robolectric.buildActivity(HfTypeActivity::class.java).setup().get(); idle()
        val d = a.dialog!!
        d.window!!.decorView.findViewWithTag<android.widget.EditText>("hf_type_input").setText("youtube pe kotlin tutorial dhundo, pehle ka title copy karo")
        idle()
        val dv = d.window!!.decorView
        val bmp = Bitmap.createBitmap(720, 700, Bitmap.Config.ARGB_8888); val c = Canvas(bmp); c.drawColor(Color.rgb(24, 24, 27))
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(120, 255, 255, 255); textSize = 26f }
        c.drawText("(kisi bhi app ke upar — launcher shortcut / widget ⌨️ / notification se)", 30f, 50f, p)
        val db = drawView(dv, 660, 520); c.drawBitmap(db, 30f, 90f, null)
        assertTrue(texts(dv).contains("JARVIS ko likho"))
        save(bmp, "02_type_box.png")
    }

    @Test fun notificationWithLikho() {
        val ctl = Robolectric.buildService(JarvisService::class.java).create().startCommand(0, 1); idle()
        val nm = shadowOf(app.getSystemService(NotificationManager::class.java))
        val n = nm.allNotifications.first { it.actions?.any { a -> a.title.toString().contains("Likho") } == true }
        val rv = Notification.Builder.recoverBuilder(app, n).createBigContentView() ?: Notification.Builder.recoverBuilder(app, n).createContentView()
        val v = rv.apply(app, FrameLayout(app))
        val bmp = Bitmap.createBitmap(720, 420, Bitmap.Config.ARGB_8888); val c = Canvas(bmp); c.drawColor(Color.rgb(32, 33, 36))
        val card = Bitmap.createBitmap(680, 300, Bitmap.Config.ARGB_8888); Canvas(card).drawColor(Color.WHITE)
        v.measure(View.MeasureSpec.makeMeasureSpec(680, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(300, View.MeasureSpec.AT_MOST)); v.layout(0, 0, 680, v.measuredHeight); v.draw(Canvas(card))
        c.drawBitmap(card, 20f, 60f, null)
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; textSize = 26f }
        c.drawText("Notification shade: \"⌨️ Likho\" = wahi se command type karo", 24f, 40f, p)
        save(bmp, "03_notification_likho.png")
        ctl.destroy()
    }

    @Test fun handsFreeChat() {
        HfHooks.install(app, force = true)
        HandsFree.lockOverride = false
        fun say(you: String) { Assistant.log.clear(); ChatStore.add("YOU", you); HandsFree.handle(app, you); idle() }   // JARVIS lines reach the chat through its own log listener
        say("6 baje yaad dilana mummy ko call karna hai")
        say("youtube pe kotlin tutorial dhundo, title copy karo")
        say("shared preferences ka code dikhao")
        // the AI path: a model picked two tools (shown exactly as JARVIS runs a decision)
        Assistant.log.clear(); ChatStore.add("YOU", "aaj delhi ka mausam bata aur Rahul ko whatsapp pe bol de main late hoon")
        HandsFree.runDecision(app, HfBrain.Decision(listOf(HfBrain.Call("note_save", mapOf("text" to "Rahul: main late hoon")), HfBrain.Call("wa_message", mapOf("contact" to "Rahul", "text" to "main late hoon"))), null, "groq", "Groq", "llama-3.3-70b", HfBrain.Mode.NATIVE, emptyList()), "…")
        idle()
        val c = Robolectric.buildActivity(MainActivity::class.java).setup(); idle()
        val v = c.get().window.decorView
        val bmp = drawView(v, 720, 1560)
        assertTrue(texts(v).contains("Reminder"))
        save(bmp, "04_hands_free_chat.png")
        c.pause().stop().destroy()
    }

    @Test fun selfCheckReadiness() {
        HfReady.override = listOf(
            HfReady.Check("assistant", "Default assistant = JARVIS", false, "Home button lamba dabao / kone se swipe → JARVIS, bina app khole.", "Set karo"),
            HfReady.Check("mic", "Mic permission", true, "Bolke kaam ke liye zaroori", "Allow"),
            HfReady.Check("overlay", "Screen ke upar dikhna (HUD)", true, "Jawab bina app khole screen pe", "Allow"),
            HfReady.Check("a11y", "Accessibility (WhatsApp/YouTube chalana)", true, "Message bhejna, tap, scroll, screen padhna", "On karo"),
            HfReady.Check("battery", "Battery: Unrestricted", false, "Samsung JARVIS ko band na kare", "Fix"),
            HfReady.Check("service", "JARVIS sun raha hai (service)", true, "\"Jarvis\" bolne pe jaagna", "Start"),
            HfReady.Check("ai", "AI tools (koi bhi free key)", true, "Mushkil baatein AI se", "Key daalo"))
        val ctl = Robolectric.buildActivity(SelfCheckActivity::class.java); val a = ctl.get(); a.autoRun = false; ctl.setup()
        a.render(listOf(SelfCheck.Item("AI", "AI Brain: Groq key", true, "ok")) + HfReady.items(app)); idle()
        val root = a.window.decorView
        assertTrue(texts(root).contains("71%"))
        val sv = scrolls(root).firstOrNull(); val content = sv?.getChildAt(0) ?: root
        content.measure(View.MeasureSpec.makeMeasureSpec(720, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        val h = content.measuredHeight.coerceIn(600, 4000); content.layout(0, 0, 720, h)
        val b = Bitmap.createBitmap(720, h, Bitmap.Config.ARGB_8888); b.eraseColor(0xFF06222A.toInt()); content.draw(Canvas(b))
        save(b, "05_selfcheck_readiness.png")
    }
}
