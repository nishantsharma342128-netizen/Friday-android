package com.nishant.jarvis

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.view.View
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.FileOutputStream

/** v1.14.1 (his 7:36 PM ask): the name-call overlay shows the full-body CHARACTER of the persona called, not the old face. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w360dp-h800dp-xhdpi")
class V1141OverlayTest {
    private val app get() = RuntimeEnvironment.getApplication()
    private val all = listOf(Persona.JARVIS, Persona.FRIDAY, Persona.EDITH)
    private fun prefs() { app.getSharedPreferences("jarvis", 0).edit().clear().commit(); Prefs.init(app); Prefs.onboarded = true }

    @Test fun defaultsAndMigrationAreCharacter() {
        prefs()
        assertTrue(Prefs.characterMode)
        // an upgraded v1.14 install that had the old face → migrated once to Character
        app.getSharedPreferences("jarvis", 0).edit().putBoolean("char_mode", false).putBoolean("face_mode", false).putBoolean("assist_orb", true).commit()
        Prefs.migrateV1141()
        assertTrue(Prefs.characterMode); assertTrue(Prefs.faceMode); assertFalse(Prefs.assistOrb)
        // later choice "purana face" sticks (migration runs once)
        Prefs.characterMode = false; Prefs.migrateV1141(); assertFalse(Prefs.characterMode)
    }

    @Test fun routeVisual() {
        assertEquals(OverlayRoute.Visual.CHARACTER, OverlayRoute.visual(orbChosen = false, character = true))
        assertEquals(OverlayRoute.Visual.FACE, OverlayRoute.visual(orbChosen = false, character = false))
        assertEquals(OverlayRoute.Visual.ORB, OverlayRoute.visual(orbChosen = true, character = true))
        for (p in all) assertEquals(OverlayRoute.Route(p, OverlayRoute.Visual.CHARACTER), OverlayRoute.route(null as WakeWord.Hit?, p, false, true))
        val hit = OverlayRoute.route("hey friday", Persona.JARVIS, false, true)
        assertEquals(Persona.FRIDAY, hit?.persona); assertEquals(OverlayRoute.Visual.CHARACTER, hit?.visual)
    }

    @Test fun overlayPicksCharacterViewForEachPersona() {
        prefs()
        for (p in all) assertTrue("art for $p", Characters.available(app, p))
        val v = BottomFaceView(app, {}, {})
        var resized = 0; v.onVisualChanged = { resized++ }
        for (p in all) {
            Prefs.persona = p; Prefs.characterMode = true
            v.apply(OverlayRoute.current())
            assertEquals(OverlayRoute.Visual.CHARACTER, v.visual)
            assertEquals(View.VISIBLE, v.character.visibility); assertEquals(View.VISIBLE, v.hud.visibility)
            assertEquals(View.GONE, v.sprite.visibility); assertEquals(View.GONE, v.native.visibility); assertEquals(View.GONE, v.orb.visibility)
            assertEquals(Persona.EDITH, v.persona)   // v2.1: one assistant
        }
        // "Purana face" → old face, character hidden; window told to resize each time the look flips
        Prefs.characterMode = false
        v.apply(OverlayRoute.current())
        assertEquals(OverlayRoute.Visual.FACE, v.visual); assertEquals(View.GONE, v.character.visibility); assertEquals(View.GONE, v.hud.visibility)
        assertTrue(resized >= 2)
    }

    @Test fun characterBoxIsBottomAnchoredHalfScreen() {
        val b = BottomPlacement.computeCharacter(720, 1600, 48, 2f)
        assertTrue(b.height in 760..820); assertTrue(b.width <= 720 * 0.92); assertEquals(48 + 28, b.bottomMargin)
        assertEquals(b.bottom(1600), 1600 - b.bottomMargin)
        val f = BottomPlacement.compute(720, 1600, 48, 2f, OverlayRoute.Visual.FACE)
        assertTrue(f.height < b.height)
    }

    /** Renders of the overlay over a mock home screen for all 3 characters → build/screens + files/jarvis_v1.14.1_screens. */
    @Test fun renders() {
        prefs()
        val sw = 720; val sh = 1600
        val out = File("/home/user/tab/files/jarvis_v1.14.1_screens").apply { mkdirs() }
        val states = mapOf(Persona.JARVIS to JState.LISTENING, Persona.FRIDAY to JState.SPEAKING, Persona.EDITH to JState.SPEAKING)
        for ((i, p) in all.withIndex()) {
            Prefs.persona = p; Prefs.characterMode = true
            val v = BottomFaceView(app, {}, {})
            v.character.clock = { 1200L + i * 900L }; v.hud.clock = { 1200L + i * 900L }
            v.apply(OverlayRoute.current())
            v.state(states.getValue(p))
            if (p == Persona.EDITH) v.character.anim.gesture(CharacterAnim.Pose.BASE, 0, 1)
            if (states[p] == JState.SPEAKING) v.character.setTimeline(listOf('A' to 4000), 0)
            val box = BottomPlacement.compute(sw, sh, 48, 2f, v.effective(OverlayRoute.current()))
            v.measure(View.MeasureSpec.makeMeasureSpec(box.width, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(box.height, View.MeasureSpec.EXACTLY))
            v.layout(0, 0, box.width, box.height)
            val shot = Bitmap.createBitmap(sw, sh, Bitmap.Config.ARGB_8888)
            val c = Canvas(shot)
            mockHome(c, sw, sh)
            c.save(); c.translate(box.x.toFloat(), box.top(sh).toFloat()); v.draw(c); c.restore()
            FileOutputStream(File(out, "v1141_overlay_$p.png")).use { shot.compress(Bitmap.CompressFormat.PNG, 100, it) }
            // the character really drew (non-transparent pixels in the middle of the box)
            val cx = box.x + box.width / 2; val cy = box.top(sh) + box.height / 2
            assertNotEquals(shot.getPixel(cx, cy), Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888).also { mockHome(Canvas(it), sw, sh) }.getPixel(0, 0))
        }
    }

    /** MOCK home-screen background (labelled) — the overlay itself is the real view. */
    private fun mockHome(c: Canvas, w: Int, h: Int) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.shader = LinearGradient(0f, 0f, w.toFloat(), h.toFloat(), Color.rgb(28, 36, 68), Color.rgb(70, 30, 70), Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p); p.shader = null
        p.color = Color.WHITE; p.textSize = 96f; p.textAlign = Paint.Align.CENTER
        c.drawText("7:41", w / 2f, 220f, p)
        p.textSize = 26f; p.color = Color.argb(170, 255, 255, 255); c.drawText("Monday, 26 October", w / 2f, 262f, p)
        val icons = intArrayOf(Color.rgb(37, 211, 102), Color.rgb(255, 0, 0), Color.rgb(225, 48, 108), Color.rgb(66, 133, 244))
        val s = 104f; val gap = (w - 4 * s) / 5f
        for (row in 0 until 2) for (col in 0 until 4) {
            p.color = icons[(row + col) % 4]
            val x = gap + col * (s + gap); val y = 360f + row * 170f
            c.drawRoundRect(RectF(x, y, x + s, y + s), 28f, 28f, p)
        }
        p.color = Color.argb(150, 255, 255, 255); p.textSize = 20f
        c.drawText("(mock home screen — overlay is the real app view)", w / 2f, 40f, p)
    }
}
