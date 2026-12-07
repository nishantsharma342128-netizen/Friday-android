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
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList

/** v1.48 ☁️ Kaggle se edit — ntfy parsing, plan order, the exact notebook API (mock server, replies captured from the real notebook on the box), AiEdit.run end-to-end. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34])
class KaggleEditTest {
    class Hit(val method: String, val path: String, val headers: Map<String, String>, val body: ByteArray) { val text get() = String(body, Charsets.UTF_8) }
    private lateinit var srv: AiMockServer
    private val hits = CopyOnWriteArrayList<Hit>()
    private val routes = HashMap<String, (Hit) -> Triple<Int, String, ByteArray>>()
    private val ctx get() = RuntimeEnvironment.getApplication()
    private val now get() = System.currentTimeMillis() / 1000

    /** The notebook's real SSE reply (gradio 5.50, captured from JARVIS_Kaggle_PhotoEdit.ipynb on the box, Oct 31 2026). */
    private val REAL_SSE = "event: complete\n" + """data: [{"path": "/tmp/gradio/46a965177a21a2cf6c0424064f786a1fa2d505d70d1990cc955b9e62b5429324/image.jpeg", "url": "https://30567b56384c1ad198.gradio.live/gradio_api/file=/tmp/gradio/46a965177a21a2cf6c0424064f786a1fa2d505d70d1990cc955b9e62b5429324/image.jpeg", "size": null, "orig_name": "image.jpeg", "mime_type": null, "is_stream": false, "meta": {"_type": "gradio.FileData"}}, 42833802]""" + "\n\n"

    private fun jpeg(w: Int = 96, h: Int = 128, c: Int = 0xFF3366AA.toInt()): ByteArray {
        val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888); Canvas(b).drawColor(c); Canvas(b).drawCircle(w / 2f, h / 3f, w / 5f, Paint().apply { color = -1 })
        return ByteArrayOutputStream().also { b.compress(Bitmap.CompressFormat.JPEG, 90, it) }.toByteArray()
    }
    private fun msg(status: String, url: String, ts: Long = now, until: Long = now + 3600, app: String = KaggleCore.APP) =
        JSONObject().put("id", "x").put("time", ts).put("event", "message").put("topic", KaggleCore.DEFAULT_CODE)
            .put("message", JSONObject().put("v", 1).put("app", app).put("status", status).put("url", url).put("api", "/gradio_api/call/infer")
                .put("kind", "kontext").put("engine", "nunchaku-int4").put("ts", ts).put("started", ts - 60).put("until", until).put("idle_stop_min", 45).put("edits", 2).toString()).toString()

    @Before fun up() {
        srv = AiMockServer { q ->
            val h = Hit(q.method, q.path, q.headers, q.body); hits += h
            val key = routes.keys.filter { h.path.startsWith(it) }.maxByOrNull { it.length }
            val (code, type, body) = key?.let { routes[it]!!(h) } ?: Triple(404, "text/plain", "nope".toByteArray())
            AiMockServer.Resp(code, type, body)
        }
        KaggleNet.ntfyBase = srv.base + "/ntfy"; KaggleNet.retryWaitMs = 10; KaggleNet.sseTimeoutMs = 20_000; KaggleNet.forget()
        KaggleEdit.allowInTests = true; AiEdit.syncForTests = true; HandsFree.syncForTests = true; ThumbStudio.syncForTests = true
    }
    @After fun down() {
        srv.stop(); KaggleNet.ntfyBase = "https://ntfy.sh"; KaggleNet.retryWaitMs = 3000; KaggleNet.sseTimeoutMs = 300_000; KaggleNet.forget()
        KaggleEdit.allowInTests = false; AiEdit.syncForTests = false; HandsFree.syncForTests = false; ThumbStudio.syncForTests = false; AiEdit.online = null
        AiEditNet.hfBase = { GradioEditApi.base(it) }; Prefs.hfToken = ""; Prefs.apiKey = ""
    }

    /** Notebook at <mock>/nb answering exactly like the real one; returns the edited bytes it serves. */
    private fun notebook(status: String = "ready", sse: String = REAL_SSE): ByteArray {
        val out = jpeg(96, 128, 0xFFAA3300.toInt())
        val nb = srv.base + "/nb"
        routes["/ntfy/${KaggleCore.DEFAULT_CODE}/json"] = { Triple(200, "application/x-ndjson", ("garbage\n" + msg("ready", "https://old.gradio.live", now - 7200) + "\n" + msg(status, nb) + "\n").toByteArray()) }
        routes["/nb/gradio_api/info"] = { Triple(200, "application/json", """{"named_endpoints":{"/infer":{},"/status":{}}}""".toByteArray()) }
        routes["/nb/gradio_api/upload"] = { Triple(200, "application/json", """["/tmp/gradio/e27ab/photo.jpg"]""".toByteArray()) }
        routes["/nb/gradio_api/call/infer"] = { h -> if (h.method == "POST") Triple(200, "application/json", """{"event_id":"dfbb1126"}""".toByteArray()) else Triple(200, "text/event-stream", sse.toByteArray()) }
        routes["/nb/gradio_api/call/status"] = { h -> if (h.method == "POST") Triple(200, "application/json", """{"event_id":"st1"}""".toByteArray())
            else Triple(200, "text/event-stream", "event: complete\ndata: [{\"ok\": true, \"engine\": \"nunchaku-int4\", \"busy\": false, \"edits\": 3, \"last_ms\": 81000, \"up_min\": 42}]\n\n".toByteArray()) }
        routes["/nb/gradio_api/file="] = { Triple(200, "image/jpeg", out) }
        return out
    }

    @Test fun codeAndNtfyParsing() {
        assertTrue(KaggleCore.valid(KaggleCore.DEFAULT_CODE))
        assertEquals(KaggleCore.DEFAULT_CODE, KaggleCore.normalize("  https://ntfy.sh/" + KaggleCore.DEFAULT_CODE.uppercase() + " "))
        assertNull(KaggleCore.normalize("hello")); assertNull(KaggleCore.normalize("jv123")); assertNull(KaggleCore.normalize(""))
        val text = "not json\n" + msg("ready", "https://a.gradio.live", now - 100) + "\n" + msg("ready", "https://evil", now, app = "other") + "\n" + msg("stopped", "https://b.gradio.live", now - 10) + "\n"
        val k = KaggleCore.parseNtfy(text)!!
        assertEquals("newest JARVIS message wins", "stopped", k.status); assertEquals("https://b.gradio.live", k.url)
        assertFalse(KaggleCore.usable(k, now))
        val r = KaggleCore.parseNtfy(msg("ready", "https://c.gradio.live/", now - 60))!!
        assertEquals("https://c.gradio.live", r.url); assertTrue(KaggleCore.usable(r, now))
        assertFalse("stale (> 20 min since heartbeat)", KaggleCore.usable(r.copy(ts = now - 21 * 60), now))
        assertFalse("past KEEP_HOURS", KaggleCore.usable(r.copy(until = now - 1), now))
        assertNull(KaggleCore.parseNtfy("")); assertNull(KaggleCore.parseNtfy(msg("ready", "http://plain.example")))
        assertEquals("ntfy poll url", "https://ntfy.sh/${KaggleCore.DEFAULT_CODE}/json?poll=1&since=12h", KaggleCore.pollUrl("https://ntfy.sh/", KaggleCore.DEFAULT_CODE))
        val d = KaggleCore.parseDone(REAL_SSE)
        assertTrue(d.url!!.startsWith("https://30567b56384c1ad198.gradio.live/gradio_api/file=")); assertNull(d.error)
        assertEquals("relay host rewritten onto the base", "https://x.trycloudflare.com/gradio_api/file=/tmp/gradio/y/image.jpeg", KaggleCore.fixUrl("https://x.trycloudflare.com", "https://127.0.0.1:7860/gradio_api/file=/tmp/gradio/y/image.jpeg", "/tmp/gradio/y/image.jpeg"))
        assertEquals("notebook error", KaggleCore.parseDone("event: error\ndata: null\n").error)
        val body = KaggleCore.callBody("/tmp/gradio/p.jpg", "P", 99).getJSONArray("data")
        assertEquals("gradio.FileData", body.getJSONObject(0).getJSONObject("meta").getString("_type")); assertEquals("P", body.getString(1))
        assertEquals(0, body.getInt(2)); assertTrue(body.getBoolean(3)); assertEquals(2.5, body.getDouble(4), 0.0); assertEquals("steps clamped", 40, body.getInt(5))
    }

    @Test fun planOrder() {
        val base = listOf(AiProv.HF, AiProv.OFFLINE); val withG = listOf(AiProv.GEMINI, AiProv.HF, AiProv.OFFLINE)
        assertEquals(listOf(AiProv.KAGGLE, AiProv.GEMINI, AiProv.HF, AiProv.OFFLINE), KaggleCore.plan(withG, true, true, null))
        assertEquals(base, KaggleCore.plan(base, true, false, null))
        assertEquals("offline stays offline", listOf(AiProv.OFFLINE), KaggleCore.plan(listOf(AiProv.OFFLINE), false, true, AiProv.KAGGLE))
        assertEquals(listOf(AiProv.KAGGLE, AiProv.HF, AiProv.OFFLINE), KaggleCore.plan(withG, true, true, AiProv.KAGGLE))
        assertEquals("forced HF untouched", listOf(AiProv.HF, AiProv.OFFLINE), KaggleCore.plan(listOf(AiProv.HF, AiProv.OFFLINE), true, true, AiProv.HF))
        assertEquals(AiProv.KAGGLE, KaggleCore.forced(" Kaggle ")); assertNull(KaggleCore.forced(null)); assertNull(KaggleCore.forced("xyz"))
        assertEquals("pref default = the notebook's code", KaggleCore.DEFAULT_CODE, KaggleEdit.code(ctx))
        assertFalse(KaggleEdit.setCode(ctx, "bad")); assertTrue(KaggleEdit.setCode(ctx, "ntfy.sh/jvaaaaaaaaaaaa")); assertEquals("jvaaaaaaaaaaaa", KaggleEdit.code(ctx))
        ctx.getSharedPreferences("jarvis_kaggle", 0).edit().clear().commit()
    }

    @Test fun notebookApiExactFormat_noTokenSent() {
        Prefs.hfToken = "hf_SECRET_never_to_kaggle"
        val served = notebook()
        val k = KaggleNet.live(KaggleCore.DEFAULT_CODE)!!
        assertEquals(srv.base + "/nb", k.url); assertEquals("nunchaku-int4", k.engine)
        val src = jpeg()
        val o = KaggleNet.edit(k.url, src, "PROMPT shocked")
        assertNotNull(o.why, o.jpeg); assertTrue(o.jpeg!!.contentEquals(served))
        val up = hits.first { it.path == "/nb/gradio_api/upload" }
        assertTrue(up.headers["content-type"]!!.startsWith("multipart/form-data; boundary="))
        assertTrue(up.text.contains("name=\"files\"; filename=\"photo.jpg\""))
        val call = hits.first { it.path == "/nb/gradio_api/call/infer" && it.method == "POST" }
        val d = JSONObject(call.text).getJSONArray("data")
        assertEquals("/tmp/gradio/e27ab/photo.jpg", d.getJSONObject(0).getString("path")); assertEquals("PROMPT shocked", d.getString(1)); assertEquals(28, d.getInt(5))
        val dl = hits.last()
        assertEquals("file URL rebuilt on the notebook's own host", "/nb/gradio_api/file=/tmp/gradio/46a965177a21a2cf6c0424064f786a1fa2d505d70d1990cc955b9e62b5429324/image.jpeg", dl.path)
        assertTrue("no Authorization header ever goes to Kaggle/ntfy", hits.none { it.headers.containsKey("authorization") })
        val st = KaggleNet.status(k)!!; assertEquals(3, st.getInt("edits")); assertFalse(st.getBoolean("busy"))
        // cached: no second ntfy poll within 10 min
        val polls = hits.count { it.path.startsWith("/ntfy/") }; KaggleNet.live(KaggleCore.DEFAULT_CODE); assertEquals(polls, hits.count { it.path.startsWith("/ntfy/") })
    }

    @Test fun stoppedOrDeadNotebook() {
        notebook(status = "stopped")
        assertNull(KaggleNet.live(KaggleCore.DEFAULT_CODE))
        assertEquals("stopped", KaggleNet.latest(KaggleCore.DEFAULT_CODE)!!.status)
        assertEquals("auto mode: silent skip", "", KaggleEdit.edit(ctx, jpeg(), "P", forced = false).why)
        assertEquals(KaggleSay.OFF_FORCED, KaggleEdit.edit(ctx, jpeg(), "P", forced = true).why)
        assertTrue(KaggleSay.off(KaggleNet.latest(KaggleCore.DEFAULT_CODE)).contains("khud band"))
        // "ready" but the link is dead (no /infer) → not live
        KaggleNet.forget(); notebook(); routes["/nb/gradio_api/info"] = { Triple(502, "text/plain", "bad gateway".toByteArray()) }
        assertNull(KaggleNet.live(KaggleCore.DEFAULT_CODE))
        // notebook errors mid-edit → clear message, HF next
        KaggleNet.forget(); notebook(sse = "event: error\ndata: null\n\n")
        val o = KaggleEdit.edit(ctx, jpeg(), "P", forced = false)
        assertNull(o.jpeg); assertTrue(o.why, o.why.startsWith(KaggleSay.FAILED))
    }

    @Test fun aiEditRunUsesKaggleFirst_thenFallsBackToHf() {
        val served = notebook()
        AiEdit.online = { true }
        val photo = File(ctx.cacheDir, "me.jpg").apply { writeBytes(jpeg(200, 300)) }
        val ask = AiParse.ask("photo me expression shocked kar")
        val r = AiEdit.run(ctx, ask, photo.absolutePath)!!
        assertEquals(AiProv.KAGGLE, r.via)
        assertTrue(AiEditSay.done(r.ask, r.via, r.ms).contains("Kaggle GPU"))
        assertTrue(hits.any { it.path == "/nb/gradio_api/call/infer" })
        assertNotNull(BitmapFactory.decodeFile(r.after.absolutePath))
        assertTrue(served.isNotEmpty())
        // Kaggle asked for but stopped → free HF Space did it, and the note says why
        KaggleNet.forget(); hits.clear(); notebook(status = "stopped")
        AiEditNet.hfBase = { sp -> "${srv.base}/hf/${sp.sub}" }
        routes["/hf/"] = { h -> when {
            h.path.endsWith("/gradio_api/upload") -> Triple(200, "application/json", "[\"/tmp/x.jpg\"]".toByteArray())
            h.path.contains("/gradio_api/call/infer/") -> Triple(200, "text/event-stream", "event: complete\ndata: [{\"url\": \"${srv.base}/hf/img.jpg\"}, 1]\n\n".toByteArray())
            h.path.endsWith("/gradio_api/call/infer") -> Triple(200, "application/json", "{\"event_id\":\"h1\"}".toByteArray())
            h.path.endsWith("/img.jpg") -> Triple(200, "image/jpeg", jpeg(96, 128, 0xFF00AA00.toInt()))
            else -> Triple(404, "text/plain", "no".toByteArray()) } }
        val r2 = AiEdit.run(ctx, ask, photo.absolutePath, AiProv.KAGGLE)!!
        assertEquals(AiProv.HF, r2.via); assertEquals(KaggleSay.OFF_FORCED, r2.note)
        // switched off in Settings → never asked
        KaggleEdit.setOn(ctx, false); hits.clear()
        assertEquals(listOf(AiProv.HF, AiProv.OFFLINE), KaggleEdit.plan(ctx, listOf(AiProv.HF, AiProv.OFFLINE), true, null))
        KaggleEdit.setOn(ctx, true)
    }

    @Test fun statusToolSpeaksLiveAndOff() {
        notebook()
        val r = V148Kaggle.native(ctx, V148Kaggle.STATUS, emptyMap(), "kaggle chalu hai kya")!!
        assertTrue(r.text, r.text.contains("chalu hai")); assertEquals("true", r.data["live"])
        KaggleNet.forget(); notebook(status = "stopped")
        val off = V148Kaggle.native(ctx, V148Kaggle.STATUS, emptyMap(), "kaggle chalu hai kya")!!
        assertTrue(off.text, off.text.contains("band hai")); assertEquals("false", off.data["live"])
    }
}
