package com.nishant.jarvis

import android.app.Activity
import android.app.Dialog
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.webkit.WebView
import android.widget.Button
import android.widget.ScrollView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog
import java.io.File
import java.io.FileOutputStream
import java.time.Duration

/**
 * v1.15 3D Scene Studio: voice/parser wiring + real Robolectric renders of the new screens (1080x2340) → build/screens/v115_*.png.
 * Robolectric has no WebGL, so the viewer area renders empty here; its rect is written next to the PNG (v115_*.stage.txt) and the
 * sheet script pastes the real WebGL render of the same scene (desktop Chromium, same scene3d.html) into it, labelled as such.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi")
class V115ScreensTest {
    private fun idle() = shadowOf(Looper.getMainLooper()).idle()
    private fun save(b: Bitmap, name: String) { val f = File("build/screens/$name.png"); f.parentFile?.mkdirs(); FileOutputStream(f).use { b.compress(Bitmap.CompressFormat.PNG, 100, it) } }
    private fun layout(v: View, w: Int, h: Int) { repeat(2) { v.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY)); v.layout(0, 0, w, h); idle() } }
    private fun shot(a: Activity, name: String, w: Int = 1080, h: Int = 2340, scrollBy: Int = 0) {
        idle(); val v = a.window.decorView; layout(v, w, h)
        if (scrollBy != 0) { scrolls(v).firstOrNull { it.isShown }?.scrollTo(0, scrollBy); idle() }
        val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888); v.draw(Canvas(b)); save(b, name)
        find(v) { it is WebView }?.let { w0 -> val wv = (w0.parent as? View)?.takeIf { w0.width == 0 || w0.height == 0 } ?: w0; val loc = IntArray(2); wv.getLocationInWindow(loc)
            File("build/screens/$name.stage.txt").writeText("${loc[0]} ${loc[1]} ${wv.width} ${wv.height}") }
    }
    private fun dialogShot(a: Activity, d: Dialog, name: String) {
        val w = 1080; val h = 2340
        val base = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888); val c = Canvas(base)
        a.window.decorView.let { layout(it, w, h); it.draw(c) }
        c.drawColor(0x99000000.toInt())
        val dv = d.window!!.decorView
        dv.measure(View.MeasureSpec.makeMeasureSpec(w - 120, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h - 300, View.MeasureSpec.AT_MOST))
        dv.layout(0, 0, dv.measuredWidth, dv.measuredHeight); idle()
        c.save(); c.translate(60f, ((h - dv.measuredHeight) / 2).toFloat()); dv.draw(c); c.restore()
        save(base, name)
    }
    private fun scrolls(v: View): List<ScrollView> = when (v) { is ScrollView -> listOf(v) + (0 until v.childCount).flatMap { scrolls(v.getChildAt(it)) }
        is ViewGroup -> (0 until v.childCount).flatMap { scrolls(v.getChildAt(it)) }; else -> emptyList() }
    private fun find(v: View, p: (View) -> Boolean): View? { if (p(v)) return v; if (v is ViewGroup) for (i in 0 until v.childCount) find(v.getChildAt(i), p)?.let { return it }; return null }
    private fun button(v: View, text: String) = find(v) { it is Button && it.text.toString().contains(text) } as Button
    private fun prefs() {
        val ctx = RuntimeEnvironment.getApplication()
        Prefs.init(ctx); PowerPack.init(ctx)
        Prefs.onboarded = true; Prefs.introSeen = true; Prefs.userName = "Nishant"; Prefs.apiKey = ""; Prefs.greeting = false
    }
    private fun call(a: Any, name: String, vararg args: Any?) { val m = a.javaClass.declaredMethods.first { it.name == name && it.parameterCount == args.size }; m.isAccessible = true; m.invoke(a, *args) }

    // ------------------------------------------------------------------ wiring
    @Test fun voiceCommandsReachTheSceneStudio() {
        prefs()
        val c = CommandParser.parse("3D scene banao ek desk pe laptop, lamp, plant, raat wala room")
        assertTrue(c is Cmd.SceneMake); assertEquals("ek desk pe laptop lamp plant raat wala room", (c as Cmd.SceneMake).prompt)
        assertTrue(CommandParser.parse("scene ka video banao") is Cmd.SceneVideo)
        assertEquals("", (CommandParser.parse("3d scene kholo") as Cmd.SceneMake).prompt)
        assertTrue(CommandParser.parse("3d car banao") is Cmd.Gen3D)                    // single 3D models unchanged
        val d = PersonaRouter.decide("3D scene banao space mein JARVIS logo", Persona.FRIDAY) { CommandParser.parse(it) }
        assertEquals(Persona.FRIDAY, d.persona)                                            // v1.54 owner map: 3D scenes / reels are FRIDAY's (was JARVIS in v1.15)
    }

    @Test fun sceneStoreRoundTrip() {
        prefs(); val ctx = RuntimeEnvironment.getApplication()
        val s = SceneCompose.compose("space mein floating JARVIS logo")
        val e = SceneStore.save(ctx, "sc_test", s, ByteArray(300) { 1 })
        assertTrue(e.json.exists()); assertEquals("sc_test", SceneStore.lastId(ctx))
        val back = SceneStore.load(ctx, "sc_test")!!
        assertEquals(s.objects.size, back.objects.size)
        assertTrue(SceneStore.list(ctx).any { it.id == "sc_test" && it.thumb != null })
        SceneStore.delete(ctx, "sc_test"); assertTrue(SceneStore.list(ctx).none { it.id == "sc_test" })
    }

    // ------------------------------------------------------------------ renders
    private fun studio(prompt: String? = null): SceneActivity {
        val i = Intent(RuntimeEnvironment.getApplication(), SceneActivity::class.java); if (prompt != null) i.putExtra(SceneActivity.EXTRA_PROMPT, prompt)
        return Robolectric.buildActivity(SceneActivity::class.java, i).setup().get()
    }

    @Test fun sceneScreens() {
        prefs(); val ctx = RuntimeEnvironment.getApplication()
        // two saved scenes for "Meri Scenes" (thumbnails = the real demo stills when present)
        File(ctx.filesDir, "scenes").deleteRecursively()
        for ((i, p) in listOf("ek ghar, do ped aur ek red car, din ka time", "space mein floating JARVIS logo", "ek desk pe laptop, lamp, plant, raat wala room").withIndex()) {
            val still = File("/home/user/tab/tasks/55cddcbf-b869-4c86-a312-1a9c10a0578d/scene/web/demo/s${2 - i}_orbit_0120.jpg")
            val png = if (still.exists()) still.readBytes() else null
            SceneStore.save(ctx, "sc_demo$i", SceneCompose.compose(p).also { it.name = p.take(30) }, png)
            Thread.sleep(5)
        }
        val a = studio()
        idle()
        // select the lamp like a tap would, so the selection chip shows
        call(a, "handleText", "lamp ko left karo")
        Thread.sleep(50); idle()
        shot(a, "v115_scene_studio")
        // video dialog
        call(a, "videoDialog"); idle()
        dialogShot(a, ShadowDialog.getLatestDialog(), "v115_reel_dialog"); ShadowDialog.getLatestDialog().dismiss()
        // export progress
        call(a, "busy", true, "🎥 Reel ban rahi hai… 42% · ~31s baaki", 0.42f * 0.92f, true)
        shot(a, "v115_reel_progress")
        call(a, "busy", false, "", -1f, false)
        // Meri Scenes
        button(a.window.decorView, "Meri Scenes").performClick(); idle()
        dialogShot(a, ShadowDialog.getLatestDialog(), "v115_meri_scenes"); ShadowDialog.getLatestDialog().dismiss()
        // result dialog after an export
        call(a, "resultDialog", File(ctx.filesDir, "scene_videos/JARVIS_Scene_desk_pe_laptop_1761492000.mp4"), "Gallery › Movies/JARVIS"); idle()
        dialogShot(a, ShadowDialog.getLatestDialog(), "v115_reel_ready"); ShadowDialog.getLatestDialog().dismiss()
        // v1.24: the home is the JARVIS chat (no feature cards); the 3D Scene Studio row lives behind ⚙️ (ToolsActivity) + power pack hub
        val tools = Robolectric.buildActivity(SettingsActivity::class.java, SettingsActivity.page(RuntimeEnvironment.getApplication(), SettingsTree.FRIDAY)).setup().get()   // v1.55: Settings › FRIDAY
        val tv = tools.window.decorView; layout(tv, 1080, 2340)
        val card = find(tv) { it is android.widget.TextView && it.text.toString() == "3D Scene Studio" }
        assertTrue("⚙️ has the 3D Scene Studio row", card != null)
        val loc = IntArray(2); (card!!.parent as View).getLocationInWindow(loc)
        shot(tools, "v115_home_card", scrollBy = (loc[1] - 900).coerceAtLeast(0))
        val hub = Robolectric.buildActivity(PowerActivity::class.java).setup().get()
        shot(hub, "v115_powerpack_hub")
        // v1.33: the 3D Scene card was a duplicate in the Power hub — it lives once on the home list now (asserted above); the hub keeps phone tools
        assertTrue(find(hub.window.decorView) { it is android.widget.TextView && it.text.toString() == "3D Scene Studio" } == null)
        assertTrue(find(hub.window.decorView) { it is android.widget.TextView && it.text.toString() == "Live dashboard" } != null)
        // v1.15 re-edit fix: Studio with nothing loadable shows the reason + a picker (was a silent empty editor)
        File(ctx.filesDir, "autoedit").deleteRecursively()
        val st = Robolectric.buildActivity(StudioActivity::class.java, StudioLoad.intent(ctx, File(ctx.filesDir, "autoedit/exports/FRIDAY_x.json"), null)).setup().get()
        shot(st, "v115_studio_load_problem")
        @Suppress("UNUSED_VARIABLE") val unused = Duration.ZERO
        assertTrue(Color.BLACK == Color.BLACK)
    }
}
