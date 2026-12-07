package com.nishant.jarvis

import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** v1.36: the Wake test screen's new "Last action — kisne chalaya" rows (+ clap toggle) at his 720 px width → /home/user/tab/files/jarvis_v1.36_screens/. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w360dp-h640dp-xhdpi")
class V136ScreensTest {
    @Test fun wakeTestLastAction() {
        ActionLog.clear()
        val t = 1_761_823_500_000L   // Oct 30 2026-ish, only the clock text changes
        ActionLog.add(ActionLog.Entry(t, ActionSource.VOICE, "🔦 Torch ON", "torch on karo"))
        ActionLog.add(ActionLog.Entry(t + 60_000, ActionSource.CHIP, "Music", "music chalao"))
        ActionLog.add(ActionLog.Entry(t + 120_000, ActionSource.VOICE, "🔦 Torch ON", "andhera hai yaar", allowed = false, why = "\"andhera hai yaar\" mein torch/flash nahi tha"))
        ActionLog.add(ActionLog.Entry(t + 180_000, ActionSource.CLAP, "🔦 Torch on/off", "👏 Double clap"))
        val w = Robolectric.buildActivity(WakeTestActivity::class.java).setup().get()
        val all = V133Shots.all(w.window.decorView)
        assertTrue(all, all.contains("LAST ACTION")); assertTrue(all.contains("do baar taali")); assertTrue(all.contains("ROKA")); assertTrue(all.contains("Taali / phone hilana"))   /* v1.55: one place, Settings › More › Jagana */
        val dir = File("/home/user/tab/files/jarvis_v1.36_screens").let { if (File("/home/user/tab/files").exists()) it.apply { mkdirs() } else File("build/screens136").apply { mkdirs() } }
        val old = V133Shots.dir; V133Shots.tall(w, "v136_wake_tmp")
        File(old, "v136_wake_tmp.png").let { if (it.exists()) { it.copyTo(File(dir, "wake_test_last_action.png"), overwrite = true); it.delete() } }
        ActionLog.clear()
    }
}
