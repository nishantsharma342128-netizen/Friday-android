package com.nishant.jarvis

import android.app.Activity
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.text.InputType
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.ScrollView
import android.widget.TextView
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.FileOutputStream

/** v1.53 cleanup (his 12:54 PM): features not repeated, every API key only in 🧠 AI Brain. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi")
class V153CleanupTest {
    private fun all(v: View): List<View> = listOf(v) + if (v is ViewGroup) (0 until v.childCount).flatMap { all(v.getChildAt(it)) } else emptyList()
    private fun texts(a: Activity) = all(a.window.decorView).filterIsInstance<TextView>().filter { it !is EditText }.map { it.text.toString() }
    private fun secretFields(a: Activity) = all(a.window.decorView).filterIsInstance<EditText>().filter { (it.inputType and InputType.TYPE_TEXT_VARIATION_PASSWORD) != 0 }
    private fun idle() = Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()

    private fun shot(a: Activity, name: String) {
        idle()
        val v: View = a.window.decorView; val h = 4200
        v.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY))
        v.layout(0, 0, 1080, h)
        val b = Bitmap.createBitmap(1080, h, Bitmap.Config.ARGB_8888); b.eraseColor(UiKit.BG); v.draw(Canvas(b))
        val f = File("build/v153/cleanup_$name.png"); f.parentFile?.mkdirs()
        FileOutputStream(f).use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test fun a_settingsNoLongerRepeatsFeaturesOrHoldsKeys() {
        // v1.55: Settings = 4 cards; keys row lives once in More settings (opens AI Brain), no key box anywhere in Settings
        val a = Robolectric.buildActivity(SettingsActivity::class.java, SettingsActivity.page(RuntimeEnvironment.getApplication(), SettingsTree.MORE)).setup().get(); idle()
        val t = texts(a)
        for (gone in listOf("MCU Team (v1.21)", "AI Creator (v1.22)", "Edit Anything (v1.23)", "FRIDAY Creator Studio (v1.22)", "JARVIS Power Pack", "Remote JARVIS", "Memory (yaadein)",
                "B-roll key — stock clips (Pixabay)", "Gemini key ✓ lagi hui"))
            assertFalse("$gone still in More settings", t.any { it.contains(gone) })
        assertTrue(t.any { it.contains("API keys") })
        assertEquals("no key box left in Settings", 0, secretFields(a).size)
        shot(a, "settings")
    }

    @Test fun b_everyKeyInAiBrain_masked() {
        Prefs.init(RuntimeEnvironment.getApplication()); Prefs.pixabayKey = "12345678-abcdefxyz"
        val a = Robolectric.buildActivity(AiBrainActivity::class.java, Intent(RuntimeEnvironment.getApplication(), AiBrainActivity::class.java).putExtra("focus", "pixabay")).setup().get(); idle()
        val tags = all(a.window.decorView).mapNotNull { it.tag as? String }
        for (k in listOf("pixabay", "hf", "telegram")) assertTrue("$k box", "key_field_$k" in tags)
        assertTrue(all(a.window.decorView).filterIsInstance<EditText>().filter { (it.tag as? String)?.startsWith("key_field_") == true }.all { (it.inputType and InputType.TYPE_TEXT_VARIATION_PASSWORD) != 0 })
        val t = texts(a)
        assertTrue(t.any { it.contains("Pixabay") && it.contains("••••xyz") })
        assertFalse("full key never shown", t.any { it.contains("12345678-abcdefxyz") })
        assertTrue(t.any { it.contains("Kaggle") })
        shot(a, "ai_brain")
        // saving through the box writes the same pref the stock-clip code reads
        assertTrue(KeyHome.set(a, "pixabay", " 999-new ")); assertEquals("999-new", Prefs.pixabayKey)
        assertFalse(KeyHome.set(a, "telegram", "not a token"))
        Prefs.pixabayKey = ""
    }

    @Test fun c_telegramScreenLinksToAiBrain() {
        val a = Robolectric.buildActivity(TelegramActivity::class.java).setup().get(); idle()
        assertEquals(0, secretFields(a).size)
        val link = all(a.window.decorView).first { it.contentDescription == "key link telegram" }
        link.performClick()
        val next = Shadows.shadowOf(a).nextStartedActivity
        assertEquals(AiBrainActivity::class.java.name, next.component!!.className); assertEquals("telegram", next.getStringExtra("focus"))
    }

    @Test fun d_noDuplicateEntriesAndOldWordsStillWork() {
        assertEquals(HomeRegistry.ALL.size, HomeRegistry.ALL.map { it.id }.toSet().size)
        assertEquals(FeatureHub.ALL.size, FeatureHub.ALL.map { it.id }.toSet().size)
        assertEquals(FeatureHub.ALL.size, FeatureHub.ALL.map { it.title }.toSet().size)
        for (d in HomeRegistry.ALL) assertEquals(d.id, 1, FeatureHub.ALL.count { d.id in it.members })
        // the key words open AI Brain (not Saari settings)
        for (w in listOf("gemini key", "api key", "pixabay key", "stock key", "b-roll key", "hf token", "telegram token", "kaggle code"))
            assertEquals(w, "ai_brain", HomeRegistry.find(HomeText.norm(w))?.id)
        for (w in listOf("pixabay key", "api keys")) assertEquals(w, "ai_brain", FeatureHub.search(w).first().feature.id)
        // old words still go to one place
        for ((w, id) in listOf("saari settings" to "settings_full", "kaam ka batwara" to "roles", "mcu team" to "mcu_hub", "purane trips" to "trips", "ai brain" to "ai_brain"))
            assertEquals(w, id, HomeRegistry.find(HomeText.norm(w))?.id)
        assertEquals(1, FeatureHub.ALL.count { it.title.contains("key", ignoreCase = true) || it.sub.contains("Gemini") })
    }

    @Test fun e_featuresHomeRender() {
        val a = Robolectric.buildActivity(ToolsActivity::class.java).setup().get(); shot(a, "features")
    }

    /** Root's 1:06 PM check: a key he typed in v1.52 (Settings › B-roll key etc.) is the SAME stored pref AI Brain reads — no loss on update. */
    @Test fun f_keysFromV152SurviveTheUpdate() {
        val app = RuntimeEnvironment.getApplication()
        // exactly what v1.52's Settings wrote: SharedPreferences "jarvis" → gemini_key / pixabay_key / pexels_key / hf_token
        app.getSharedPreferences("jarvis", android.content.Context.MODE_PRIVATE).edit()
            .putString("gemini_key", "AIzaOLDgeminiKEY123").putString("pixabay_key", "11111111-v152abc").putString("pexels_key", "pexOLD789").putString("hf_token", "hf_oldTOKENqrs").commit()
        Prefs.init(app)
        assertEquals("11111111-v152abc", KeyHome.get(app, "pixabay")); assertEquals("pexOLD789", KeyHome.get(app, "pexels")); assertEquals("hf_oldTOKENqrs", KeyHome.get(app, "hf"))
        assertEquals("AIzaOLDgeminiKEY123", AiKeys.get(app, "gemini"))
        val a = Robolectric.buildActivity(AiBrainActivity::class.java).setup().get(); idle()
        val t = texts(a)
        assertTrue(t.joinToString("|"), t.any { it.contains("Pixabay") && it.contains("✓ ••••abc") })
        assertTrue(t.any { it.contains("Pexels") && it.contains("✓ ••••789") })        // old Pexels key still shown because it is set
        assertTrue(t.any { it.contains("Hugging Face") && it.contains("✓ ••••qrs") })
        // and the code that USES them still reads the same prefs
        assertEquals("11111111-v152abc", Prefs.pixabayKey); assertEquals("hf_oldTOKENqrs", Prefs.hfToken)
        // Settings no longer writes keys on close (it used to save its own copy, which could overwrite a key changed in AI Brain)
        val s = Robolectric.buildActivity(SettingsActivity::class.java).setup().get(); KeyHome.set(app, "pixabay", "22222222-new")
        Robolectric.buildActivity(SettingsActivity::class.java).setup().pause().stop()
        assertEquals("22222222-new", Prefs.pixabayKey)
        s.finish()
    }
}
