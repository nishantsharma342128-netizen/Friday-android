package com.nishant.jarvis

import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.net.ServerSocket
import java.util.concurrent.CopyOnWriteArrayList

/** v1.46 J2 vision router against REAL local HTTP servers speaking each provider's wire format. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class V146J2VisionTest {
    data class Hit(val method: String, val path: String, val headers: Map<String, String>, val body: String)
    private lateinit var srv: ServerSocket
    private val hits = CopyOnWriteArrayList<Hit>()
    private val script = HashMap<String, ArrayDeque<Pair<Int, String>>>()
    private var base = ""
    private val JPG = byteArrayOf(-1, -40, -1, -32, 1, 2, 3, 4)

    @Before fun up() {
        srv = ServerSocket(0, 50, java.net.InetAddress.getByName("127.0.0.1"))
        Thread {
            while (!srv.isClosed) {
                val s = try { srv.accept() } catch (_: Exception) { break }
                try {
                    val inp = java.io.BufferedInputStream(s.getInputStream())
                    fun line(): String { val sb = StringBuilder(); while (true) { val c = inp.read(); if (c < 0 || c == '\n'.code) break; if (c != '\r'.code) sb.append(c.toChar()) }; return sb.toString() }
                    val req = line(); val path = req.split(" ").getOrElse(1) { "/" }
                    val hs = HashMap<String, String>()
                    while (true) { val l = line(); if (l.isEmpty()) break; hs[l.substringBefore(':').trim().lowercase()] = l.substringAfter(':').trim() }
                    val n = hs["content-length"]?.toIntOrNull() ?: 0
                    val buf = ByteArray(n); var got = 0; while (got < n) { val r = inp.read(buf, got, n - got); if (r < 0) break; got += r }
                    hits.add(Hit(req.substringBefore(' '), path, hs, String(buf, Charsets.UTF_8)))
                    val q = synchronized(script) { script.entries.filter { path.startsWith(it.key) }.maxByOrNull { it.key.length }?.value }
                    val (code, out) = synchronized(script) { q?.removeFirstOrNull() } ?: (500 to "{\"error\":\"no script\"}")
                    val b = out.toByteArray(Charsets.UTF_8)
                    s.getOutputStream().apply { write("HTTP/1.1 $code X\r\nContent-Type: application/json\r\nContent-Length: ${b.size}\r\nConnection: close\r\n\r\n".toByteArray()); write(b); flush() }
                } catch (_: Exception) {} finally { try { s.close() } catch (_: Exception) {} }
            }
        }.apply { isDaemon = true }.start()
        base = "http://127.0.0.1:${srv.localPort}"
        J2Vision.orModelCache = null
    }
    @After fun down() { srv.close(); J2Vision.keysOverride = null; J2Vision.orModelCache = null }
    private fun say(path: String, code: Int, body: String) = synchronized(script) { script.getOrPut(path) { ArrayDeque() }.add(code to body) }
    private val GEM_OK = """{"candidates":[{"content":{"parts":[{"text":"Ye ek laal gulaab hai."}]}}]}"""
    private fun oai(t: String) = """{"choices":[{"message":{"role":"assistant","content":"$t"}}]}"""

    @Test fun geminiFormat() {
        J2Vision.keysOverride = listOf(J2Vision.Key("gemini", "AIzaTEST", "$base/gem"))
        say("/gem/models/", 200, GEM_OK)
        val a = J2Vision.ask(null, "ye kya hai", JPG, "sys!", 300, AiUrlHttp())
        assertEquals("Ye ek laal gulaab hai.", a.text); assertEquals("Gemini", a.by)
        val h = hits.single(); assertTrue(h.path, h.path.endsWith(":generateContent")); assertEquals("AIzaTEST", h.headers["x-goog-api-key"])
        val j = JSONObject(h.body)
        val parts = j.getJSONArray("contents").getJSONObject(0).getJSONArray("parts")
        assertEquals("image/jpeg", parts.getJSONObject(0).getJSONObject("inline_data").getString("mime_type"))
        assertEquals(J2Vision.b64(JPG), parts.getJSONObject(0).getJSONObject("inline_data").getString("data"))
        assertEquals("ye kya hai", parts.getJSONObject(1).getString("text"))
        assertEquals("sys!", j.getJSONObject("system_instruction").getJSONArray("parts").getJSONObject(0).getString("text"))
        assertEquals(300, j.getJSONObject("generationConfig").getInt("maxOutputTokens"))
    }
    @Test fun groqFormatAndFallthrough() {
        J2Vision.keysOverride = listOf(J2Vision.Key("gemini", "AIzaTEST", "$base/gem"), J2Vision.Key("groq", "gsk_TEST", "$base/groq"))
        repeat(4) { say("/gem/models/", 429, """{"error":{"code":429}}""") }
        say("/groq/chat/completions", 200, oai("Ek laal phool, gulaab lagta hai."))
        val a = J2Vision.ask(null, "ye kya hai", JPG, "sys", 400, AiUrlHttp())
        assertEquals("Groq vision", a.by); assertTrue(a.text.contains("gulaab"))
        val g = hits.last(); assertEquals("/groq/chat/completions", g.path); assertEquals("Bearer gsk_TEST", g.headers["authorization"])
        val j = JSONObject(g.body); assertEquals(J2Vision.GROQ_MODEL, j.getString("model")); assertEquals(400, j.getInt("max_tokens"))
        val msgs = j.getJSONArray("messages"); assertEquals("system", msgs.getJSONObject(0).getString("role"))
        val content = msgs.getJSONObject(1).getJSONArray("content")
        assertEquals("text", content.getJSONObject(0).getString("type")); assertEquals("ye kya hai", content.getJSONObject(0).getString("text"))
        assertEquals("image_url", content.getJSONObject(1).getString("type"))
        assertEquals("data:image/jpeg;base64," + J2Vision.b64(JPG), content.getJSONObject(1).getJSONObject("image_url").getString("url"))
        assertTrue("gemini tried first", hits.first().path.startsWith("/gem/"))
    }
    @Test fun openRouterPicksFreeVisionModel() {
        J2Vision.keysOverride = listOf(J2Vision.Key("openrouter", "sk-or-TEST", "$base/or"))
        say("/or/models", 200, """{"data":[
            {"id":"openai/gpt-5","architecture":{"input_modalities":["text","image"]},"pricing":{"prompt":"0.00001","completion":"0.00003"}},
            {"id":"nvidia/nemotron-3.5-content-safety:free","architecture":{"input_modalities":["text","image"]}},
            {"id":"meta/llama-3.3-70b:free","architecture":{"input_modalities":["text"]}},
            {"id":"google/gemma-4-31b-it:free","architecture":{"input_modalities":["text","image"]}}]}""")
        say("/or/chat/completions", 200, """{"choices":[{"message":{"content":[{"type":"text","text":"Ek bill hai."}]}}]}""")
        val a = J2Vision.ask(null, "kya hai", JPG, null, 200, AiUrlHttp())
        assertEquals("Ek bill hai.", a.text); assertTrue(a.by, a.by.contains("gemma-4-31b-it:free"))
        val c = hits.last(); val j = JSONObject(c.body)
        assertEquals("google/gemma-4-31b-it:free", j.getString("model")); assertEquals("user", j.getJSONArray("messages").getJSONObject(0).getString("role"))
        assertEquals("Bearer sk-or-TEST", c.headers["authorization"]); assertTrue(c.headers.containsKey("http-referer"))
        assertEquals("GET", hits.first().method)
    }
    @Test fun allFailThrows() {
        J2Vision.keysOverride = listOf(J2Vision.Key("groq", "gsk_BAD", "$base/groq"))
        say("/groq/chat/completions", 401, """{"error":"invalid key"}""")
        val e = try { J2Vision.ask(null, "x", JPG, null, 100, AiUrlHttp()); null } catch (f: J2Vision.Fail) { f }
        assertEquals(401, e!!.code); assertEquals("one call, no retry on 401", 1, hits.size)
        J2Vision.keysOverride = emptyList()
        assertEquals(0, (try { J2Vision.ask(null, "x", JPG); null } catch (f: J2Vision.Fail) { f })!!.code)
    }
    @Test fun pickOpenRouterPure() {
        assertEquals(null, J2Vision.pickOpenRouter("""{"data":[{"id":"x/y:free","architecture":{"input_modalities":["text"]}}]}"""))
        assertEquals("q/qwen2.5-vl-72b:free", J2Vision.pickOpenRouter("""{"data":[{"id":"a/tiny-1b:free","architecture":{"input_modalities":["image","text"]}},{"id":"q/qwen2.5-vl-72b:free","architecture":{"input_modalities":["image","text"]}}]}"""))
    }
}
