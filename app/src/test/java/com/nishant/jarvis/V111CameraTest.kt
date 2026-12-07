package com.nishant.jarvis

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/** v1.11 "📷 Camera mein dekho": what can be tested off-device. */
@org.junit.runner.RunWith(org.robolectric.RobolectricTestRunner::class)
@org.robolectric.annotation.Config(sdk = [35])
class V111CameraTest {
    @Test fun localServer_servesTheGlb() {
        val f = File.createTempFile("model", ".glb").apply { writeBytes(ByteArray(70_000) { (it % 251).toByte() }) }
        val srv = LocalGlbServer(f, 20_000).start()
        try {
            assertTrue(srv.url.startsWith("http://127.0.0.1:"))
            val c = URL(srv.url).openConnection() as HttpURLConnection
            assertEquals(200, c.responseCode)
            assertEquals("model/gltf-binary", c.contentType)
            assertArrayEquals(f.readBytes(), c.inputStream.readBytes())
        } finally { srv.stop() }
    }

    @Test fun sceneViewerUri_carriesFileAndArMode() {
        val u = ArView.sceneViewerUri("http://127.0.0.1:5555/model.glb", "Gaming chair")
        assertEquals("arvr.google.com", u.host)
        assertEquals("http://127.0.0.1:5555/model.glb", u.getQueryParameter("file"))
        assertEquals("ar_preferred", u.getQueryParameter("mode"))
        assertEquals(ArView.ARCORE, ArView.sceneViewerIntent("x", "t").`package`)
    }

    @Test fun preview_centerCropAndSize() {
        // 1280x720 sensor buffer, portrait 720x1500 view, rotated 90: fills the view, no squashing
        val (sx, sy) = ArView.cropScale(1280, 720, 720, 1500, 90)
        assertTrue(sx >= 1f && sy >= 1f && (sx == 1f || sy == 1f))
        assertEquals(1280f / 720f, (1500f * sy) / (720f * sx), 0.01f)
        val p = ArView.pickPreview(listOf(4000 to 3000, 1920 to 1080, 1280 to 720, 640 to 480), 720, 1500)
        assertEquals(1920 to 1080, p)
    }
}
