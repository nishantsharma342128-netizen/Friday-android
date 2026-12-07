package com.nishant.jarvis

import android.Manifest
import android.os.Looper
import android.view.View
import android.webkit.WebView
import android.widget.ImageButton
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class FaceScreenTest {
    @Before fun setUp() {
        shadowOf(RuntimeEnvironment.getApplication()).grantPermissions(Manifest.permission.RECORD_AUDIO)
        Prefs.onboarded = true
        Prefs.greeting = false
        Prefs.characterMode = false   // v1.14.1: these cover the "purana face" look (Character is the default now)
    }

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    private fun findWeb(v: View): WebView? {
        if (v is WebView) return v
        if (v is android.view.ViewGroup) for (i in 0 until v.childCount) findWeb(v.getChildAt(i))?.let { return it }
        return null
    }

    /** v1.11: the realistic sprite face is the default; the hologram tests below run with it switched off. */
    @Test fun realFaceIsDefaultAndLipsWork() {
        Prefs.faceMode = true; Prefs.realFace = true
        val c = Robolectric.buildActivity(MainActivity::class.java).setup()
        idle()
        val a = c.get()
        fun find(v: View): SpriteFaceView? { if (v is SpriteFaceView) return v; if (v is android.view.ViewGroup) for (i in 0 until v.childCount) find(v.getChildAt(i))?.let { return it }; return null }
        val s = find(a.window.decorView)
        assertNotNull("sprite face", s)
        assertEquals(View.VISIBLE, s!!.visibility)
        assertNull(findWeb(a.window.decorView))
        val lips = Assistant.lips!!
        lips.lipStart(); lips.lipWords(LipSync.toJson(listOf('A' to 4000)), true)
        assertEquals("m_a", s.currentFrame())
        lips.lipStop()
        Assistant.faceModeListener!!.invoke(false)
        ShadowLooper.idleMainLooper(2, TimeUnit.SECONDS)
        assertNull(Assistant.lips)
        c.pause().stop().destroy()
    }

    @Test fun rememberedFaceModeShowsFaceAndLipsWork() {
        Prefs.faceMode = true; Prefs.realFace = false
        val c = Robolectric.buildActivity(MainActivity::class.java).setup()
        idle()
        val a = c.get()
        val w = findWeb(a.window.decorView)
        assertNotNull("face WebView", w)
        assertEquals("file:///android_asset/face.html", shadowOf(w).lastLoadedUrl)
        assertEquals(View.VISIBLE, w!!.visibility)
        val lips = Assistant.lips
        assertNotNull(lips)
        lips!!.lipStart(); lips.lipWords(LipSync.toJson(LipSync.textTimeline("namaste boss", 1f)), true); lips.lipStop()
        // voice command path flips it back to the orb
        Assistant.faceModeListener!!.invoke(false)
        ShadowLooper.idleMainLooper(2, TimeUnit.SECONDS)
        assertNull(Assistant.lips)
        assertEquals(View.VISIBLE, a.findViewById<View>(R.id.orb).visibility)
        c.pause().stop().destroy()
    }

    @Test fun toggleButtonSwitchesAndRemembers() {
        Prefs.faceMode = false; Prefs.realFace = false
        val c = Robolectric.buildActivity(MainActivity::class.java).setup()
        idle()
        val a = c.get()
        assertNull(findWeb(a.window.decorView))
        a.findViewById<ImageButton>(R.id.faceBtn).performClick()
        idle()
        assertTrue(Prefs.faceMode)
        assertNotNull(findWeb(a.window.decorView))
        a.findViewById<ImageButton>(R.id.faceBtn).performClick()
        ShadowLooper.idleMainLooper(2, TimeUnit.SECONDS)
        assertFalse(Prefs.faceMode)
        c.pause().stop().destroy()
    }

    @Test fun faceCommandSetsPref() {
        Prefs.faceMode = false
        val c = Robolectric.buildActivity(MainActivity::class.java).setup()
        idle()
        Actions.execute(Cmd.FaceMode(true), "chehra dikhao")
        idle()
        assertTrue(Prefs.faceMode)
        Actions.execute(Cmd.FaceMode(false), "orb mode")
        idle()
        assertFalse(Prefs.faceMode)
        c.pause().stop().destroy()
    }
}
