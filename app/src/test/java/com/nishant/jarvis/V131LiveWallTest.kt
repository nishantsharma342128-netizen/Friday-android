package com.nishant.jarvis

import android.graphics.BitmapFactory
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** Opt-in (JARVIS_LIVE=1): the app's real WallGen (prompt builder → Pollinations + AI Horde → crop/scale) on 5 of his sample asks. */
@RunWith(RobolectricTestRunner::class)
@org.robolectric.annotation.GraphicsMode(org.robolectric.annotation.GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w360dp-h800dp-xhdpi")
class V131LiveWallTest {
    @Test fun fiveSamplesFromTheBox() {
        assumeTrue(System.getenv("JARVIS_LIVE") == "1")
        val app = RuntimeEnvironment.getApplication(); Prefs.init(app); Prefs.apiKey = ""
        val out = File("/home/user/tab/work/v131/live").apply { mkdirs() }
        val asks = listOf("JARVIS, neon Iron Man helmet wallpaper laga", "dark space with planets wallpaper bana", "Krishna minimal art wallpaper laga", "cyberpunk city in rain wallpaper chahiye", "JARVIS arc reactor blue wallpaper laga")
        val report = StringBuilder()
        val only = System.getenv("JARVIS_LIVE_ONLY")?.split(',')?.mapNotNull { it.trim().toIntOrNull() }
        var first = true
        asks.forEachIndexed { i, ask ->
            if (only != null && (i + 1) !in only) return@forEachIndexed
            if (!first) Thread.sleep(47_000); first = false   // anonymous Pollinations: 1 image / 45 s per IP
            val spec = WallPrompt.build(ask)
            val got = ArrayList<WallGen.Preview>(); var note = ""; val l = CountDownLatch(1); val t0 = System.currentTimeMillis()
            WallGen.previews(app, spec, 3, { p -> synchronized(got) { got.add(p) } }, { _, n -> note = n; l.countDown() })
            l.await(200, TimeUnit.SECONDS)
            report.append("${i + 1}. \"$ask\"\n   prompt: ${spec.prompt}\n   ${(System.currentTimeMillis() - t0) / 1000}s · ${got.size} previews: ${got.joinToString { it.source }} · $note\n")
            got.forEachIndexed { k, p -> val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }; BitmapFactory.decodeFile(p.file.path, o)
                report.append("     ${p.source}: ${o.outWidth}x${o.outHeight}, ${p.file.length() / 1024} KB\n"); p.file.copyTo(File(out, "${i + 1}_${k}_${p.source.replace(" ", "")}.jpg"), true) }
            File(out, "report_${i + 1}.txt").writeText(report.toString().substringAfterLast("${i + 1}. \""  ).let { "${i + 1}. \"" + it })
            assertTrue(report.toString(), got.isNotEmpty())
        }
        println(report)
    }
}
