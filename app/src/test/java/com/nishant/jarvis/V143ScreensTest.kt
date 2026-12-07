package com.nishant.jarvis

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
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

/** v1.43 screens at his M06 width (720 px) → /home/user/tab/files/jarvis_v1.43_screens/: App Builder entry, App Mixer picker, a mixed app result, Code Library search. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w360dp-h800dp-xhdpi")
class V143ScreensTest {
    private val app: Context get() = RuntimeEnvironment.getApplication()
    private val outDir = File("/home/user/tab/files/jarvis_v1.43_screens").let { if (it.parentFile?.exists() == true) it else File("build/screens143") }
    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    @Before fun setUp() {
        Prefs.init(app); Assistant.init(app); AppCtx.ctx = app; Prefs.apiKey = ""
        ForgeStore.dir(app).deleteRecursively()
        app.getSharedPreferences("jarvis_v140", Context.MODE_PRIVATE).edit().clear().commit()
        AppForgeActivity.installedOverride = true; AppForgeActivity.linkedOverride = false
        AppMixerActivity.noDeliver = true
    }

    private fun texts(v: View): String = when (v) { is TextView -> v.text.toString() + "\n"; is ViewGroup -> (0 until v.childCount).joinToString("") { texts(v.getChildAt(it)) }; else -> "" }
    private fun find(v: View, tag: String): View? = if (v.tag == tag) v else if (v is ViewGroup) (0 until v.childCount).firstNotNullOfOrNull { find(v.getChildAt(it), tag) } else null
    private fun draw(v: View, name: String) {
        idle(); val w = 720
        v.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        val hh = v.measuredHeight.coerceIn(400, 7000)
        v.layout(0, 0, w, hh)
        val b = Bitmap.createBitmap(w, hh, Bitmap.Config.ARGB_8888); val c = Canvas(b); c.drawColor(UiKit.BG); v.draw(c)
        outDir.mkdirs(); FileOutputStream(File(outDir, name)).use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
    /** The scrolling body (its child), so the whole screen is drawn tall. */
    private fun bodyOf(a: android.app.Activity): View { val root = a.findViewById<ViewGroup>(android.R.id.content).getChildAt(0); return root }

    @Test fun builderEntry() {
        val a = Robolectric.buildActivity(AppForgeActivity::class.java).setup().get(); idle()
        val root = a.findViewById<View>(android.R.id.content)
        assertTrue(find(root, "open_mixer") != null && find(root, "open_library") != null)
        draw((find(root, "open_mixer")!!.parent.parent as View), "01_builder_bina_key.png")
    }

    @Test fun mixerPickerAndResult() {
        val a = Robolectric.buildActivity(AppMixerActivity::class.java, Intent(app, AppMixerActivity::class.java)
            .putExtra(AppMixerActivity.EXTRA_TEXT, "bina AI ke notes, timer aur quiz wala app bottom tabs ke saath")).setup().get(); idle()
        val root = a.findViewById<View>(android.R.id.content)
        val t = texts(root)
        assertTrue(t.contains("App Mixer") && t.contains("Bina AI"))
        assertTrue((find(root, "mx_block_notes") as android.widget.CheckBox).isChecked)
        assertTrue((find(root, "mx_block_quiz") as android.widget.CheckBox).isChecked)
        assertTrue((find(root, "mx_block_tabs") as android.widget.CheckBox).isChecked)
        draw(scrollChild(root), "02_mixer_picker.png")
        find(root, "mx_stack_compose")!!.performClick(); idle()
        find(a.findViewById<View>(android.R.id.content), "mx_build")!!.performClick(); idle()
        val r2 = a.findViewById<View>(android.R.id.content)
        val res = (find(r2, "mx_result") as TextView).text.toString()
        assertTrue(res, res.contains("ban gaya") && res.contains("3 screens") && res.contains("Compose"))
        val p = ForgeStore.current(app)!!
        assertTrue(p.stack == AppStack.COMPOSE && p.template!!.startsWith("mixer:"))
        draw(scrollChild(r2), "03_mixer_result.png")
        // the Projects list shows it with the Compose badge
        val f = Robolectric.buildActivity(AppForgeActivity::class.java, Intent(app, AppForgeActivity::class.java).putExtra(AppForgeActivity.EXTRA_ACTION, AppForgeActivity.ACT_PROJECTS)).setup().get(); idle()
        draw(scrollChild(f.findViewById(android.R.id.content)), "04_projects_mixed_app.png")
    }

    @Test fun codeLibrarySearch() {
        // a project to add into
        AppMixerActivity.noDeliver = true
        MixerAssets.make(app, Mixer.Choice("Tools", AppStack.KOTLIN_XML, "#10B981", setOf("calc", "torch", "counter")), deliver = false)
        val a = Robolectric.buildActivity(CodeLibraryActivity::class.java).setup().get(); idle()
        a.setQuery("shake"); idle()
        val root = a.findViewById<View>(android.R.id.content)
        val t = texts(root)
        assertTrue(t, t.contains("Code Library") && t.contains("mile"))
        draw(scrollChild(root), "05_code_library_search.png")
        val add = findFirst(root) { it.tag?.toString()?.startsWith("lib_add_") == true }
        assertTrue(add != null)
        add!!.performClick(); idle()
        assertTrue(a.lastMessage ?: "", (a.lastMessage ?: "").contains("ho gaya") || (a.lastMessage ?: "").contains("project mein"))
    }

    private fun findFirst(v: View, f: (View) -> Boolean): View? = if (f(v)) v else if (v is ViewGroup) (0 until v.childCount).firstNotNullOfOrNull { findFirst(v.getChildAt(it), f) } else null
    /** UiKit.screen = FrameLayout(ScrollView(body), footer) — draw body + footer stacked so the whole screen fits. */
    private fun scrollChild(root: View): View {
        val sv = findFirst(root) { it is android.widget.ScrollView } as? android.widget.ScrollView
        return sv?.getChildAt(0) ?: root
    }
}
