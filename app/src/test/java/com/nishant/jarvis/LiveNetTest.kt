package com.nishant.jarvis

import android.graphics.BitmapFactory
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/** Real network calls (opt-in: JARVIS_LIVE=1). Exercises the exact Kotlin code paths against the free services. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class LiveNetTest {
    private fun live() = assumeTrue(System.getenv("JARVIS_LIVE") == "1")

    @Test fun pollinationsImage() {
        live()
        Prefs.apiKey = ""
        val said = ArrayList<String>()
        val c = ImageGen.make("ek sher jungle mein") { said.add(it) }
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(c.image.path, o)
        println("LIVE image: ${c.image.length()} bytes ${o.outWidth}x${o.outHeight} prompt='${c.prompt}' progress=$said")
        assertTrue(c.image.length() > 5000)
        File("build/live").mkdirs(); c.image.copyTo(File("build/live/pollinations.jpg"), true)
    }

    @Test fun freeModelCode() {
        live()
        Prefs.apiKey = ""
        Thread.sleep(32_000) // free text API: 1 reply / 30 s per IP
        val code = Model3D.generate("motorcycle")
        println("LIVE 3D code: ${code.length} chars")
        assertTrue(Model3D.looksValid(code))
        File("build/live").mkdirs(); File("build/live/free_motorcycle.js").writeText(code)
    }
}
