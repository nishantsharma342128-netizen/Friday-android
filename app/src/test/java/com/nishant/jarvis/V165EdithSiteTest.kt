package com.nishant.jarvis

import android.net.Uri
import android.webkit.WebResourceRequest
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File
import java.net.InetAddress
import java.net.ServerSocket

/**
 * v1.65 EDITH website maker, end to end on the JVM with a FAKE Gemini (a local HTTP server speaking Gemini's SSE stream):
 * his words → EDITH route → the real EdithGen network code (model walk, stream parse) → EdithPipeline (parse, apply,
 * design/hacker guard) → EdithStore file on disk → the preview WebView serving index.html. Plus every way Gemini can say no,
 * each with a clear Hinglish reason (a retired model / rejected request used to read "Internet check karo").
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class V165EdithSiteTest {
    private val app get() = RuntimeEnvironment.getApplication()
    private lateinit var server: ServerSocket
    /** model → (status, body); missing model = the default */
    private val answers = HashMap<String, Pair<Int, String>>()
    private var default: Pair<Int, String> = 200 to ""
    private val hits = ArrayList<String>()

    private val SITE = """<<<PLAN>>> index.html, style.css
<<<SAY>>> Coaching class ki website ready hai!
<<<FILE index.html>>>
<!DOCTYPE html>
<html lang="en"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width, initial-scale=1"><title>Sharma Coaching Classes</title>
<link rel="stylesheet" href="style.css"></head>
<body><header><h1>Sharma Coaching Classes</h1><p>Class 9-12 Maths &amp; Science, Jaipur</p></header>
<main><section><h2>Courses</h2><ul><li>Maths</li><li>Science</li></ul></section>
<section><h2>Contact</h2><a href="tel:+919999999999">Call now</a></section></main></body></html>
<<<END>>>
<<<FILE style.css>>>
body{font-family:sans-serif;margin:0;color:#0A343F}header{background:#04717F;color:#fff;padding:24px}main{padding:16px}
<<<END>>>"""

    private fun sse(text: String, extra: JSONObject? = null): String {
        val chunks = text.chunked(maxOf(1, text.length / 3 + 1))
        return chunks.joinToString("") { c -> "data: " + JSONObject().put("candidates", JSONArray().put(JSONObject().put("content", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", c)))))) + "\r\n\r\n" } +
            (extra?.let { "data: $it\r\n\r\n" } ?: "")
    }

    @Before fun setUp() {
        Prefs.init(app); AppCtx.ctx = app
        Prefs.apiKey = "test-not-a-real-key"; Prefs.edithModel = "auto"
        // a tiny HTTP/1.1 server (Gemini's REST shape): one request per connection
        server = ServerSocket(0, 16, InetAddress.getByName("127.0.0.1"))
        Thread {
            while (!server.isClosed) {
                val sock = try { server.accept() } catch (_: Exception) { break }
                try {
                    val inp = sock.getInputStream()
                    fun line(): String { val sb = StringBuilder(); while (true) { val c = inp.read(); if (c < 0 || c == '\n'.code) break; if (c != '\r'.code) sb.append(c.toChar()) }; return sb.toString() }
                    val reqLine = line(); var len = 0
                    while (true) { val h = line(); if (h.isEmpty()) break; if (h.lowercase().startsWith("content-length:")) len = h.substringAfter(':').trim().toInt() }
                    var got = 0; val buf = ByteArray(8192); while (got < len) { val n = inp.read(buf, 0, minOf(buf.size, len - got)); if (n < 0) break; got += n }
                    val model = reqLine.split(' ')[1].substringBefore('?').substringAfterLast('/').substringBefore(':')
                    synchronized(hits) { hits.add(model) }
                    val (code, body) = answers[model] ?: default
                    val b = body.toByteArray(Charsets.UTF_8)
                    val head = "HTTP/1.1 $code X\r\nContent-Type: ${if (code == 200) "text/event-stream" else "application/json"}\r\nContent-Length: ${b.size}\r\nConnection: close\r\n\r\n"
                    sock.getOutputStream().apply { write(head.toByteArray()); write(b); flush() }
                } catch (_: Exception) {} finally { try { sock.close() } catch (_: Exception) {} }
            }
        }.apply { isDaemon = true }.start()
        EdithGen.endpoint = "http://127.0.0.1:${server.localPort}/v1beta/models/"
    }
    @After fun tearDown() { server.close(); EdithGen.endpoint = "https://generativelanguage.googleapis.com/v1beta/models/" }

    private fun build(req: String): EdithPipeline.Result {
        val p = EdithStore.create(app, Edith.nameFrom(req), "web")
        return EdithPipeline.run(p, req, EdithPipeline.Mode.BUILD, ownKey = "") { prompt, stage -> EdithGen.call(Edith.SYSTEM, prompt, {}, { false }, stage) }
    }
    private fun fail(req: String = "ek coaching class ki website bana do"): String = try { build(req); "no error" } catch (e: NetError) { Edith.errorText(e.code, e.message) }

    @Test fun hisWordsGoToEdith() {
        for (s in listOf("ek coaching class ki website bana do", "edith ek website banao coaching class ke liye", "mere liye portfolio website bana do", "edith todo app bana do"))
            assertTrue("$s → ${CommandParser.parse(s)}", CommandParser.parse(s).let { it is Cmd.Edith || (it is Cmd.Persona && it.who == Persona.EDITH && it.then != null) })
    }

    @Test fun fakeGemini_siteIsWrittenSavedAndPreviewable() {
        default = 200 to sse(SITE)
        val r = build("ek coaching class ki website bana do")
        assertNull(r.ask)
        assertTrue(r.project.files.keys.containsAll(listOf("index.html", "style.css")))
        assertTrue(r.project.files["index.html"]!!.contains("Sharma Coaching Classes"))
        assertEquals(EdithGen.AUTO_MODELS.first(), r.model)
        assertTrue(r.changes.isNotEmpty())
        // saved to disk exactly like the screen does, and loads back
        EdithStore.save(app, r.project)
        val f = File(EdithStore.dir(app), r.project.id + ".json"); assertTrue(f.exists() && f.length() > 500)
        assertEquals(r.project.files, EdithStore.load(app, r.project.id)!!.files)
        // the preview WebView serves the page from its private origin (no file:// — works on Android 16)
        val web = EdithWebView(app)
        web.show(r.project.files)
        val req = object : WebResourceRequest {
            override fun getUrl(): Uri = Uri.parse(EdithWebView.ORIGIN + "index.html?v=1")
            override fun isForMainFrame() = true; override fun isRedirect() = false; override fun hasGesture() = false
            override fun getMethod() = "GET"; override fun getRequestHeaders(): Map<String, String> = emptyMap()
        }
        val resp = web.webViewClient.shouldInterceptRequest(web, req)!!
        val html = resp.data.readBytes().toString(Charsets.UTF_8)
        assertEquals("text/html", resp.mimeType)
        assertTrue(html.contains("Sharma Coaching Classes"))
        assertTrue("error catcher injected so a broken page reports back", html.contains("EDITH:catch"))
    }

    @Test fun retiredFirstModel_walksToTheNext() {
        default = 200 to sse(SITE)
        answers[EdithGen.AUTO_MODELS[0]] = 404 to """{"error":{"code":404,"message":"models/${EdithGen.AUTO_MODELS[0]} is not found for API version v1beta"}}"""
        val r = build("ek coaching class ki website bana do")
        assertEquals(EdithGen.AUTO_MODELS[1], r.model); assertTrue(r.project.files.containsKey("index.html"))
    }

    @Test fun everyNoFromGeminiHasAClearReason() {
        default = 404 to """{"error":{"code":404,"message":"model not found"}}"""
        fail().let { assertTrue(it, it.contains("404") && it.contains("Model") && !it.contains("Internet")) }
        default = 400 to """{"error":{"code":400,"message":"Request contains an invalid argument.","status":"INVALID_ARGUMENT"}}"""
        fail().let { assertTrue(it, it.contains("400") && it.contains("invalid argument") && !it.contains("Internet")) }
        default = 400 to """{"error":{"code":400,"message":"API key not valid. Please pass a valid API key."}}"""
        fail().let { assertTrue(it, it.contains("key galat")) }
        default = 429 to """{"error":{"code":429,"message":"Quota exceeded for metric: generate_content_free_tier_requests, limit: 20 per day. Please retry in 18h15m40s."}}"""
        fail().let { assertTrue(it, it.contains("quota") && it.contains("18h")) }
        default = 200 to "data: " + JSONObject().put("promptFeedback", JSONObject().put("blockReason", "SAFETY")) + "\r\n\r\n"
        fail().let { assertTrue(it, it.contains("rok diya") && it.contains("SAFETY")) }
        default = 200 to "data: {\"candidates\":[{\"content\":{\"parts\":[{\"text\":\"\"}]}}]}\r\n\r\n"
        fail().let { assertTrue(it, it.contains("khaali")) }
        Prefs.apiKey = ""
        fail().let { assertTrue(it, it.contains("key chahiye")) }
    }

    @Test fun replyWithoutAnyPage_failsWithItsOwnReason() {
        default = 200 to sse("<<<SAY>>> Ye lo\nKuch code nahi hai yahan.")
        val e = try { build("ek coaching class ki website bana do"); null } catch (x: EdithPipeline.Failed) { x }
        assertNotNull(e); assertTrue(e!!.message!!.contains("adhoora") || e.message!!.contains("HTML"))
    }
}
