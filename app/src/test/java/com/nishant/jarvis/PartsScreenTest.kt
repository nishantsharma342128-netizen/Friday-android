package com.nishant.jarvis

import android.Manifest
import android.app.Application
import android.content.Intent
import android.os.Looper
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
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

/** v1.3 smoke: the 3D screen in parts mode (panel, chips from the page's part list, voice routing) + voice settings screen. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi")
class PartsScreenTest {
    private lateinit var app: Application

    @Before fun setUp() {
        app = RuntimeEnvironment.getApplication()
        shadowOf(app).grantPermissions(Manifest.permission.RECORD_AUDIO)
        Prefs.onboarded = true
        Creations.dir(app).listFiles()?.forEach { it.delete() }
    }

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    @Test fun partsPanelChipsAndRouting() {
        val c = Creations.new(Creation.KIND_MODEL, "car", "car")
        c.code.writeText(java.io.File("../samples/parts_car.js").takeIf { it.exists() }?.readText() ?: "function createModel(THREE){return new THREE.Group();}")
        val ctl = Robolectric.buildActivity(Model3DActivity::class.java,
            Intent(app, Model3DActivity::class.java).putExtra(Model3DActivity.EXTRA_ID, c.id).putExtra(Model3DActivity.EXTRA_PARTS, true)).setup()
        val a = ctl.get()
        idle()
        assertSame(a, Assistant.partsTarget)
        // the page reports its parts (what viewer3d.html sends after PARTS.reset / explode)
        val json = """{"parts":[{"i":0,"name":"body","label":"Body","hidden":false,"removed":false,"selected":false},
            {"i":1,"name":"wheel_FL","label":"Wheel front left","hidden":false,"removed":false,"selected":true},
            {"i":2,"name":"wheel_FR","label":"Wheel front right","hidden":false,"removed":false,"selected":false},
            {"i":3,"name":"spoiler_copy","label":"Spoiler copy","hidden":false,"removed":true,"selected":false}],"msg":"exploded","exploded":true}"""
        val m = Model3DActivity::class.java.getDeclaredMethod("onPartsJson", String::class.java); m.isAccessible = true
        m.invoke(a, json)
        idle()
        val chipsF = Model3DActivity::class.java.getDeclaredField("chips"); chipsF.isAccessible = true
        val chips = chipsF.get(a) as LinearLayout
        assertEquals(3, chips.childCount)   // removed parts are not listed
        val scrollF = Model3DActivity::class.java.getDeclaredField("chipsScroll"); scrollF.isAccessible = true
        assertEquals(android.view.View.VISIBLE, (scrollF.get(a) as HorizontalScrollView).visibility)
        // page not ready in Robolectric (no WebGL): commands fall through instead of being swallowed
        assertFalse(a.handlePartsText("wheel ko laal karo"))
        val readyF = Model3DActivity::class.java.getDeclaredField("pageReady"); readyF.isAccessible = true
        readyF.set(a, true)
        assertTrue(a.handlePartsText("wheel ko laal karo"))
        assertTrue(a.handlePartsText("isko 2x karo"))
        assertTrue(a.handlePartsText("undo karo"))
        assertTrue(a.handlePartsText("part 2 dikhao"))
        assertFalse(a.handlePartsText("time kya hai"))          // normal commands still go to JARVIS
        ctl.pause()
        assertTrue(Assistant.partsTarget == null)
        ctl.destroy()
    }

    @Test fun settingsShowsNaturalVoice() {
        val a = Robolectric.buildActivity(SettingsActivity::class.java, SettingsActivity.page(RuntimeEnvironment.getApplication(), SettingsTree.VOICE)).setup().get()   // v1.55: Settings › More › Awaaz
        idle()
        fun texts(v: android.view.View, out: MutableList<String>) {
            if (v is android.widget.TextView) out.add(v.text.toString())
            if (v is android.view.ViewGroup) for (k in 0 until v.childCount) texts(v.getChildAt(k), out)
        }
        val all = ArrayList<String>(); texts(a.window.decorView, all)
        // v1.11 simple Settings: natural voice toggle + Awaaz picker (▶ samples); the long voice list moved to Advanced
        assertTrue(all.any { it.contains("Online natural awaaz") })
        assertTrue(all.any { it == "JARVIS" } && all.any { it.contains("Chuno") })
        assertTrue(all.any { it.contains("Madhur") })
        assertTrue(all.any { it.contains("Online awaazein free hain") })
    }

    @Test fun naturalVoiceRoutingFallsBackOffline() {
        Prefs.voiceMode = "natural"
        // Robolectric has no validated network by default -> usable() decides from connectivity; phone path must not crash
        Assistant.init(app)
        Assistant.say("Haan boss, ye test hai.")
        idle()
        Prefs.voiceMode = "phone"
        assertFalse(NaturalVoice.usable(app))
    }
}
