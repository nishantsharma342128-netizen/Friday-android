package com.nishant.jarvis

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.ByteArrayOutputStream
import java.util.concurrent.CopyOnWriteArrayList

/** v1.47 ✨ AI Photo Edit — each provider against a local mock server: exact request format, headers, fallbacks, quota handling. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34])
class AiEditNetTest {
    class Hit(val method: String, val path: String, val headers: Map<String, String>, val body: ByteArray) { val text get() = String(body, Charsets.UTF_8) }
    private lateinit var srv: AiMockServer
    private val hits = CopyOnWriteArrayList<Hit>()
    private val routes = HashMap<String, (Hit) -> Triple<Int, String, ByteArray>>()
    private val base get() = srv.base

    companion object {
        fun jpeg(w: Int = 64, h: Int = 96, c: Int = 0xFF3366AA.toInt()): ByteArray {
            val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888); Canvas(b).drawColor(c); Canvas(b).drawCircle(w / 2f, h / 3f, w / 5f, Paint().apply { color = -1 })
            return ByteArrayOutputStream().also { b.compress(Bitmap.CompressFormat.JPEG, 90, it) }.toByteArray()
        }
    }

    @Before fun up() {
        srv = AiMockServer { q ->
            val h = Hit(q.method, q.path, q.headers, q.body)
            hits += h
            val key = routes.keys.filter { h.path.startsWith(it) }.maxByOrNull { it.length }
            val (code, type, body) = key?.let { routes[it]!!(h) } ?: Triple(404, "text/plain", "nope".toByteArray())
            AiMockServer.Resp(code, type, body)
        }
        AiEditNet.geminiBase = "$base/v1beta"
        AiEditNet.hfBase = { sp -> "$base/${sp.sub}" }
    }

    @After fun down() { srv.stop(); AiEditNet.geminiBase = GeminiEditApi.BASE; AiEditNet.hfBase = { GradioEditApi.base(it) } }

    private fun json(s: String) = Triple(200, "application/json", s.toByteArray())
    private val outB64 by lazy { java.util.Base64.getEncoder().encodeToString(jpeg(64, 96, 0xFFAA3300.toInt())) }

    @Test fun geminiInteractionsRequestAndReply() {
        routes["/v1beta/interactions"] = { json("""{"id":"int_9","status":"completed","steps":[{"type":"model_output","status":"done","content":[{"type":"image","mime_type":"image/jpeg","data":"$outB64"}]}]}""") }
        val src = jpeg()
        val o = AiEditNet.gemini(src, "PROMPT keep same face", "9:16", "AIzaTESTKEY")
        assertNotNull(o.why, o.jpeg); assertNotNull(BitmapFactory.decodeByteArray(o.jpeg, 0, o.jpeg!!.size))
        val h = hits.single()
        assertEquals("POST", h.method); assertEquals("/v1beta/interactions", h.path)
        assertEquals("AIzaTESTKEY", h.headers["x-goog-api-key"]); assertTrue(h.headers["content-type"]!!.startsWith("application/json"))
        assertFalse("key never in the URL", h.path.contains("key="))
        val j = JSONObject(h.text)
        assertEquals("gemini-nano-banana-2.1", j.getString("model"))
        assertEquals("PROMPT keep same face", j.getJSONArray("input").getJSONObject(0).getString("text"))
        assertTrue(java.util.Base64.getDecoder().decode(j.getJSONArray("input").getJSONObject(1).getString("data")).contentEquals(src))
        assertEquals("9:16", j.getJSONObject("response_format").getString("aspect_ratio"))
    }

    @Test fun geminiFallsBackToGenerateContentThenStopsOnFreeTier() {
        routes["/v1beta/interactions"] = { Triple(404, "application/json", """{"error":{"code":404,"message":"models/gemini-nano-banana-2.1 is not found"}}""".toByteArray()) }
        routes["/v1beta/models/gemini-3.1-flash-image:generateContent"] = { json("""{"candidates":[{"content":{"parts":[{"text":"done"},{"inlineData":{"mimeType":"image/jpeg","data":"$outB64"}}]},"finishReason":"STOP"}]}""") }
        val o = AiEditNet.gemini(jpeg(), "P", "16:9", "AIzaK")
        assertNotNull(o.why, o.jpeg)
        assertEquals(listOf("/v1beta/interactions", "/v1beta/models/gemini-3.1-flash-image:generateContent"), hits.map { it.path })
        val leg = JSONObject(hits[1].text)
        assertEquals("16:9", leg.getJSONObject("generationConfig").getJSONObject("imageConfig").getString("aspectRatio"))
        assertTrue(leg.getJSONArray("contents").getJSONObject(0).getJSONArray("parts").getJSONObject(1).has("inline_data"))

        hits.clear(); routes.clear()
        routes["/v1beta/"] = { Triple(429, "application/json", """{"error":{"code":429,"message":"Quota exceeded for metric: generativelanguage.googleapis.com/generate_content_free_tier_requests, limit: 0","status":"RESOURCE_EXHAUSTED"}}""".toByteArray()) }
        val q = AiEditNet.gemini(jpeg(), "P", "16:9", "AIzaK")
        assertNull(q.jpeg); assertTrue(q.quota); assertTrue(q.stop); assertEquals(1, hits.size)   // free tier = no image output → straight to HF, no hammering
        assertEquals("no gemini key", AiEditNet.gemini(jpeg(), "P", "1:1", "").why)
    }

    private fun gradioRoutes(sub: String, sse: String) {
        routes["/$sub/gradio_api/upload"] = { json("""["/tmp/gradio/abc/photo.jpg"]""") }
        routes["/$sub/gradio_api/call/infer/"] = { Triple(200, "text/event-stream", sse.toByteArray()) }
        routes["/$sub/gradio_api/call/infer"] = { json("""{"event_id":"ev123"}""") }
        routes["/$sub/gradio_api/file="] = { Triple(200, "image/jpeg", jpeg(48, 80, 0xFF22AA44.toInt())) }
    }

    @Test fun huggingFaceSpaceGradioFlowWithToken() {
        val sub = GradioEditApi.SPACES[0].sub
        gradioRoutes(sub, "event: heartbeat\ndata: null\n\nevent: complete\ndata: [{\"path\": \"/tmp/gradio/o/image.webp\", \"url\": \"$base/$sub/gradio_api/file=/tmp/gradio/o/image.webp\", \"meta\": {\"_type\": \"gradio.FileData\"}}, 42]\n\n")
        val src = jpeg()
        val o = AiEditNet.hf(src, "make him shocked, keep same face", "hf_TESTTOKEN")
        assertNotNull(o.why, o.jpeg); assertTrue(o.why.contains("FLUX.1-Kontext"))
        val paths = hits.map { it.path }
        assertEquals(listOf("/$sub/gradio_api/upload", "/$sub/gradio_api/call/infer", "/$sub/gradio_api/call/infer/ev123", "/$sub/gradio_api/file=/tmp/gradio/o/image.webp"), paths)
        assertTrue(hits.all { it.headers["authorization"] == "Bearer hf_TESTTOKEN" })
        val up = hits[0]
        assertTrue(up.headers["content-type"]!!.startsWith("multipart/form-data; boundary="))
        assertTrue(up.text.contains("name=\"files\"; filename=\"photo.jpg\""))
        val call = JSONObject(hits[1].text).getJSONArray("data")
        assertEquals("/tmp/gradio/abc/photo.jpg", call.getJSONObject(0).getString("path")); assertEquals("make him shocked, keep same face", call.getString(1)); assertEquals(6, call.length())
    }

    @Test fun huggingFaceAnonymousQuotaStopsAndSecondSpaceIsTriedOnPlainError() {
        val s0 = GradioEditApi.SPACES[0].sub; val s1 = GradioEditApi.SPACES[1].sub
        gradioRoutes(s0, "event: error\ndata: null\n\n")
        gradioRoutes(s1, "event: complete\ndata: [{\"path\": \"/x.png\", \"url\": \"$base/$s1/gradio_api/file=/x.png\"}, 7]\n\n")
        val o = AiEditNet.hf(jpeg(), "P", "")
        assertNotNull(o.why, o.jpeg); assertTrue(o.why.contains("Qwen"))
        assertTrue("no auth header without a token", hits.none { it.headers.containsKey("authorization") })
        assertEquals(7, JSONObject(hits.first { it.path == "/$s1/gradio_api/call/infer" }.text).getJSONArray("data").length())

        hits.clear(); routes.clear()
        gradioRoutes(s0, "event: error\ndata: {\"error\": \"You have exceeded your GPU quota (60s requested vs. 12s left). Create a free account to get more usage quota.\"}\n\n")
        gradioRoutes(s1, "event: complete\ndata: [{\"url\": \"$base/$s1/gradio_api/file=/x.png\"}, 7]\n\n")
        val q = AiEditNet.hf(jpeg(), "P", "")
        assertNull(q.jpeg); assertTrue(q.quota); assertTrue(hits.none { it.path.startsWith("/$s1") })   // same quota on every ZeroGPU Space → don't burn time
    }
}
