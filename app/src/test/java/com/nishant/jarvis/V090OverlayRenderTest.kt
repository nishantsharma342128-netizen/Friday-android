package com.nishant.jarvis

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.view.View
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.FileOutputStream

/** v0.9.0: pure player maths (no device needed). */
class V090PlayerCoreTest {
    @Test fun speeds_and_labels() {
        assertEquals(2, VideoPlayerCore.speedIndex(1f))
        assertEquals("1x", VideoPlayerCore.speedLabel(1f))
        assertEquals("0.75x", VideoPlayerCore.speedLabel(0.75f))
        assertEquals(0, VideoPlayerCore.speedIndex(0.5f))
    }
    @Test fun time_text() {
        assertEquals("0:00", VideoPlayerCore.timeText(0L))
        assertEquals("1:05", VideoPlayerCore.timeText(65_000L))
        assertEquals("1:02:03", VideoPlayerCore.timeText(3_723_000L))
    }
    @Test fun seek_stays_inside() {
        assertEquals(0L, VideoPlayerCore.seekTarget(4_000L, -10_000L, 60_000L))
        assertEquals(60_000L, VideoPlayerCore.seekTarget(55_000L, 10_000L, 60_000L))
        assertEquals(14_000L, VideoPlayerCore.seekTarget(4_000L, 10_000L, -1L))
        assertEquals(500, VideoPlayerCore.barPos(30_000L, 60_000L))
    }
    @Test fun file_types() {
        assertTrue(VideoPlayerCore.isVideoName("Clip.MKV"))
        assertTrue(VideoPlayerCore.isVideoName("a.webm"))
        assertTrue(VideoPlayerCore.isVideoName("a.ts"))
        assertTrue(!VideoPlayerCore.isVideoName("a.avi"))
        assertTrue(VideoPlayerCore.isSubName("movie.srt"))
        assertEquals("text/vtt", VideoPlayerCore.subMime("x.vtt"))
        assertEquals("application/x-subrip", VideoPlayerCore.subMime("x.srt"))
    }
}

/** v0.8.1 / v0.9.0 visual check: renders the overlay dot and bubble and the player's library screen to PNG. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi")
class V090OverlayRenderTest {
    private fun save(b: Bitmap, name: String) {
        val f = File("build/screens/$name.png"); f.parentFile?.mkdirs()
        FileOutputStream(f).use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test fun overlay_dot_and_bubble() {
        val b = Bitmap.createBitmap(1000, 560, Bitmap.Config.ARGB_8888)
        b.eraseColor(0xFF1B2330.toInt())
        val c = Canvas(b)
        val p = ArcReactorPainter()
        // edge dot, sleeping and speaking, for each persona tint (all three are now white/grey)
        p.draw(c, 70f, 70f, 46f, 1.2f, HudCore.Mode.SLEEP, 0f, 0f, HudCore.JARVIS_TINT, 1f, true)
        p.draw(c, 190f, 70f, 46f, 1.2f, HudCore.Mode.SPEAKING, 0f, 0.6f, HudCore.FRIDAY_TINT, 1f, true)
        p.draw(c, 310f, 70f, 46f, 1.2f, HudCore.Mode.LISTENING, 0.7f, 0f, HudCore.EDITH_TINT, 1f, true)
        // full orb (HUD card) in each mode
        p.draw(c, 120f, 240f, 90f, 1.2f, HudCore.Mode.THINKING, 0f, 0f, HudCore.JARVIS_TINT, 1f, false)
        p.draw(c, 330f, 240f, 90f, 1.2f, HudCore.Mode.SPEAKING, 0f, 0.7f, HudCore.FRIDAY_TINT, 1f, false)
        p.draw(c, 540f, 240f, 90f, 1.2f, HudCore.Mode.DONE, 0f, 0f, HudCore.EDITH_TINT, 1f, false)
        // HUD style painter (non-reactor styles use the same grey colours passed by OrbView)
        HudPainter.draw("rings", c, 790f, 240f, 90f, 1.2f, 0.4f, HudCore.OVL_GREY, HudCore.OVL_MID, HudCore.OVL_LIGHT, 1f)
        // glass panel + corner brackets (HudGlass)
        val glass = HudGlass(2f)
        glass.setBounds(40, 400, 960, 540); glass.rimColor = HudCore.OVL_GREY
        glass.draw(c)
        save(b, "v090_overlay_dot_bubble_grey")
        assertTrue(File("build/screens/v090_overlay_dot_bubble_grey.png").length() > 1000)
    }

    @Test fun player_library_screen() {
        val act = Robolectric.buildActivity(VideoPlayerActivity::class.java).setup().get()
        shadowOf(Looper.getMainLooper()).idle()
        val v: View = act.window.decorView
        v.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(2340, View.MeasureSpec.EXACTLY))
        v.layout(0, 0, 1080, 2340)
        val b = Bitmap.createBitmap(1080, 2340, Bitmap.Config.ARGB_8888)
        v.draw(Canvas(b))
        save(b, "v090_player_library")
        assertTrue(act is Activity)
    }
}
