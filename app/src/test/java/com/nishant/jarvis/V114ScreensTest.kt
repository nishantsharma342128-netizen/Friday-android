package com.nishant.jarvis

import android.app.Activity
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.ScrollView
import org.junit.Assert.assertTrue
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

/** v1.14 real Robolectric renders of the Power Pack screens (1080x2340) → build/screens/v114_*.png, plus the home-scroll check on an M06-size screen. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi")
class V114ScreensTest {
    private fun save(b: Bitmap, name: String) { val f = File("build/screens/$name.png"); f.parentFile?.mkdirs(); FileOutputStream(f).use { b.compress(Bitmap.CompressFormat.PNG, 100, it) } }
    private fun idle() = shadowOf(Looper.getMainLooper()).idle()
    private fun layout(a: Activity, w: Int, h: Int): View {
        idle()
        val v = a.window.decorView
        v.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY))
        v.layout(0, 0, w, h); idle()
        v.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY))
        v.layout(0, 0, w, h)
        return v
    }
    private fun shot(a: Activity, name: String, w: Int = 1080, h: Int = 2340, scrollBy: Int = 0) {
        val v = layout(a, w, h)
        if (scrollBy != 0) { scrolls(v).firstOrNull { it.isShown }?.scrollTo(0, scrollBy); idle() }
        val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        v.draw(Canvas(b)); save(b, name)
    }
    private fun scrolls(v: View): List<ScrollView> = when (v) {
        is ScrollView -> listOf(v) + (0 until v.childCount).flatMap { scrolls(v.getChildAt(it)) }
        is ViewGroup -> (0 until v.childCount).flatMap { scrolls(v.getChildAt(it)) }
        else -> emptyList()
    }
    private fun prefs() {
        val ctx = RuntimeEnvironment.getApplication()
        Prefs.init(ctx); PowerPack.init(ctx)
        Prefs.onboarded = true; Prefs.introSeen = true; Prefs.userName = "Nishant"; Prefs.apiKey = "test"; Prefs.greeting = false
    }
    /** Two exports: one verified in the gallery, one that never reached it (shows the "Gallery mein save" recovery). */
    private fun seedVideos() {
        val ctx = RuntimeEnvironment.getApplication()
        val d = VideoProjects.dir(ctx)
        val now = System.currentTimeMillis()
        for ((i, t) in listOf("Phone se APP kaise banaye 🔥" to "content://media/external/video/media/41", "Trading setup reel" to null).withIndex()) {
            val base = "FRIDAY_2026102${6 - i}_19${10 + i}00"
            File(d, "$base.mp4").writeBytes(ByteArray(23_400_000 / (i + 1)))
            File(d, "$base.json").writeText(org.json.JSONObject().put("base", base).put("time", now - i * 86_400_000L - 600_000).put("title", t.first)
                .put("savedWhere", if (t.second != null) "Gallery › Movies/JARVIS" else "").put("job", org.json.JSONObject().put("output", t.second ?: org.json.JSONObject.NULL).put("durationMs", 47_000L - i * 9000)).toString())
        }
        File(ctx.filesDir, "autoedit/last_edit.mp4").apply { parentFile!!.mkdirs(); writeBytes(ByteArray(18_000_000)); setLastModified(now - 3 * 86_400_000L) }
    }
    private fun power(screen: String, arg: String = "") = Robolectric.buildActivity(PowerActivity::class.java,
        Intent(RuntimeEnvironment.getApplication(), PowerActivity::class.java).putExtra(PowerActivity.EXTRA_SCREEN, screen).putExtra(PowerActivity.EXTRA_ARG, arg)).setup().get()

    @Test fun powerScreens() {
        prefs()
        Prefs.hudStyle = "galaxy"; Prefs.clap = true; Prefs.clapAction = "open_app"; Prefs.clapArg = "Instagram"; Prefs.shakeAction = "torch"
        Prefs.lockPhrase = "open sesame jarvis"; Prefs.lockPinHash = AppLockCore.pinHash("4821"); Prefs.lockEnabled = true
        Prefs.remindWater = 60; Prefs.remindEyes = 20
        JarvisNotifListener.add(JarvisNotifListener.N("WhatsApp", "com.whatsapp", "Rahul", "Bhai kal ka video kab aa raha hai?", System.currentTimeMillis() - 120_000))
        JarvisNotifListener.add(JarvisNotifListener.N("YouTube", "com.google.android.youtube", "New comment", "Bhai ISHA wala video mast tha 🔥", System.currentTimeMillis() - 60_000))
        for ((s, n) in listOf(PowerActivity.S_HUB to "v114_hub", PowerActivity.S_VOICES to "v114_voices", PowerActivity.S_HUD to "v114_hud_gallery",
                PowerActivity.S_GEST to "v114_gestures", PowerActivity.S_LOCK to "v114_applock", PowerActivity.S_DASH to "v114_dashboard",
                PowerActivity.S_REMIND to "v114_reminders", PowerActivity.S_FILES to "v114_files", PowerActivity.S_WALL to "v114_wallpaper",
                PowerActivity.S_GREET to "v114_greeting", PowerActivity.S_CHAIN to "v114_multistep", PowerActivity.S_VIDEOS to "v114_meri_videos")) {
            if (s == PowerActivity.S_VIDEOS) seedVideos()
            try { val act = power(s); if (s == PowerActivity.S_VIDEOS) { Thread.sleep(2500); idle(); Thread.sleep(500) }; shot(act, n) } catch (e: Throwable) { println("shot $n failed: $e"); throw e }
        }
        shot(power(PowerActivity.S_HUD), "v114_hud_gallery_2", scrollBy = 1500)
        shot(power(PowerActivity.S_VOICES), "v114_voices_2", scrollBy = 1700)
    }

    @Test fun characterScreens() {
        prefs()
        if (!Characters.available(RuntimeEnvironment.getApplication(), Persona.JARVIS)) { println("no character art yet"); return }
        Prefs.faceMode = true; Prefs.characterMode = true; Prefs.hudStyle = "rings"
        shot(power(PowerActivity.S_CHAR), "v114_character_settings")
        for (p in listOf(Persona.JARVIS, Persona.FRIDAY, Persona.EDITH)) {
            Prefs.persona = p
            val a = Robolectric.buildActivity(MainActivity::class.java, Intent(RuntimeEnvironment.getApplication(), MainActivity::class.java).setAction(MainActivity.ACTION_LISTEN)).setup().get()
            idle()
            Assistant.addLog("YOU", "Instagram kholo aur screenshot lo")
            Assistant.addLog("SYS", "⚡ 2 steps:\n1. Instagram kholo\n2. screenshot lo")
            shot(a, "v114_character_${p}")
        }
        Prefs.persona = Persona.JARVIS; Prefs.characterMode = false
    }

    /** His 7:01 PM bug: the home screen must scroll to its last card on a 720x1600 phone with big fonts (1.3). */
    @Config(qualifiers = "w360dp-h800dp-xhdpi")
    @Test fun homeScrollsOnSmallPhone() {
        prefs()
        RuntimeEnvironment.setFontScale(1.3f)
        val a = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        val v = layout(a, 720, 1600)
        Bitmap.createBitmap(720, 1600, Bitmap.Config.ARGB_8888).also { v.draw(Canvas(it)); save(it, "v114_home_m06_font130_top") }
        val sv = scrolls(v).first { it.isShown }
        val content = sv.getChildAt(0)
        assertTrue("home content (${content.height}) should be taller than its window (${sv.height})", content.height > sv.height)
        // finger drag from low to high on the cards area
        val t0 = SystemClock.uptimeMillis()
        fun ev(act: Int, y: Float, dt: Long) = MotionEvent.obtain(t0, t0 + dt, act, 360f, y, 0)
        v.dispatchTouchEvent(ev(MotionEvent.ACTION_DOWN, 1100f, 0))
        var y = 1100f; var dt = 0L
        while (y > 300f) { y -= 40f; dt += 16; v.dispatchTouchEvent(ev(MotionEvent.ACTION_MOVE, y, dt)) }
        v.dispatchTouchEvent(ev(MotionEvent.ACTION_UP, y, dt + 16)); idle()
        assertTrue("drag should scroll home (scrollY=${sv.scrollY})", sv.scrollY > 300)
        // the very last card is reachable above the pinned footer
        sv.fullScroll(View.FOCUS_DOWN); idle()
        sv.scrollTo(0, content.height); idle()
        val body = content as ViewGroup
        val last = body.getChildAt(body.childCount - 1)
        val visibleBottom = sv.scrollY + sv.height - sv.paddingBottom
        assertTrue("last card bottom ${last.bottom} must be <= visible bottom $visibleBottom", last.bottom <= visibleBottom + 2)
        val b = Bitmap.createBitmap(720, 1600, Bitmap.Config.ARGB_8888); v.draw(Canvas(b)); save(b, "v114_home_m06_font130_bottom")
        RuntimeEnvironment.setFontScale(1f)
    }
}
