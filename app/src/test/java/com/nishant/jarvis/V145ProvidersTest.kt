package com.nishant.jarvis

import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.net.ServerSocket
import java.util.concurrent.CopyOnWriteArrayList

/** v1.45 tool calling against REAL local HTTP servers speaking each provider's wire format (plus one live keyless check, opt-in). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class V145ProvidersTest {
    data class Hit(val path: String, val headers: Map<String, String>, val body: String)
    private lateinit var srv: ServerSocket
    private val hits = CopyOnWriteArrayList<Hit>()
    /** path prefix → list of (code, body) answered in turn */
    private val script = HashMap<String, ArrayDeque<Pair<Int, String>>>()
    private var base = ""

    /** A tiny real HTTP/1.1 server (one request per connection). */
    @Before fun up() {
        HfBrain.jsonOnly.clear(); FreeAi.keylessLast = 0L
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
                    hits.add(Hit(path, hs, String(buf, Charsets.UTF_8)))
                    val q = synchronized(script) { script.entries.firstOrNull { path.startsWith(it.key) }?.value }
                    val (code, out) = synchronized(script) { q?.removeFirstOrNull() } ?: (500 to "{\"error\":\"no script\"}")
                    val b = out.toByteArray(Charsets.UTF_8)
                    s.getOutputStream().apply { write("HTTP/1.1 $code X\r\nContent-Type: application/json\r\nContent-Length: ${b.size}\r\nConnection: close\r\n\r\n".toByteArray()); write(b); flush() }
                } catch (_: Exception) {} finally { try { s.close() } catch (_: Exception) {} }
            }
        }.apply { isDaemon = true }.start()
        base = "http://127.0.0.1:${srv.localPort}"
    }
    @After fun down() { srv.close() }
    private fun say(prefix: String, vararg r: Pair<Int, String>) { synchronized(script) { script[prefix] = ArrayDeque(r.toList()) } }
    private fun slot(p: FreeAi.Prov, model: String) = FreeAi.Slot(p, if (p.keyless) "" else "k-" + p.id, model, "$base/${p.id}")
    private fun tools(q: String) = HfPrefilter.pick(q, 12, HfRouter.route(q)?.tool)
    private fun oa(content: String?, vararg calls: Pair<String, String>) = JSONObject().put("choices", org.json.JSONArray().put(JSONObject().put("message", JSONObject().put("role", "assistant")
        .put("content", content ?: JSONObject.NULL).apply { if (calls.isNotEmpty()) put("tool_calls", org.json.JSONArray().apply { calls.forEachIndexed { i, (n, a) -> put(JSONObject().put("id", "c$i").put("type", "function").put("function", JSONObject().put("name", n).put("arguments", a))) } }) }))).toString()
    private val http = AiUrlHttp()

    @Test fun geminiNativeFunctionCalling() {
        say("/gemini", 200 to """{"candidates":[{"content":{"role":"model","parts":[{"functionCall":{"name":"weather","args":{"city":"Delhi"}}}]},"finishReason":"STOP"}]}""")
        val q = "kal delhi mein baarish hogi kya"
        val d = HfBrain.decide(http, listOf(slot(FreeAi.GEMINI, "gemini-2.5-flash")), q, Persona.JARVIS, tools(q))
        assertEquals("weather", d.calls.single().tool); assertEquals("Delhi", d.calls[0].args["city"]); assertEquals(HfBrain.Mode.NATIVE, d.mode)
        val h = hits.single(); assertTrue(h.path, h.path.endsWith("/models/gemini-2.5-flash:generateContent")); assertEquals("k-gemini", h.headers["x-goog-api-key"])
        val decl = JSONObject(h.body).getJSONArray("tools").getJSONObject(0).getJSONArray("functionDeclarations")
        assertTrue("≤12 tools sent, got ${decl.length()}", decl.length() in 1..12)
        assertTrue((0 until decl.length()).any { decl.getJSONObject(it).getString("name") == "weather" })
    }
    @Test fun openAiStyleToolsOnGroqMistralCerebrasCustom() {
        for ((p, model) in listOf(FreeAi.GROQ to "llama-3.3-70b-versatile", FreeAi.MISTRAL to "mistral-small-latest", FreeAi.CEREBRAS to "llama-3.3-70b", FreeAi.CUSTOM to "my-model")) {
            hits.clear()
            say("/" + p.id, 200 to oa(null, "call" to "{\"contact\":\"Mummy\"}"))
            val d = HfBrain.decide(http, listOf(slot(p, model)), "mummy ko phone lagao", Persona.JARVIS, tools("mummy ko phone lagao"))
            assertEquals(p.id, "call", d.calls.single().tool); assertEquals("Mummy", d.calls[0].args["contact"])
            val h = hits.single(); assertTrue(h.path.endsWith("/chat/completions")); assertEquals("Bearer k-" + p.id, h.headers["authorization"])
            val b = JSONObject(h.body); assertEquals(model, b.getString("model")); assertEquals("function", b.getJSONArray("tools").getJSONObject(0).getString("type"))
            assertTrue(b.getJSONArray("tools").length() <= 12)
        }
    }
    @Test fun toolsNotSupportedSwitchesToJsonOnSameProviderAndIsRemembered() {
        say("/openrouter", 400 to """{"error":{"message":"No endpoints found that support tool use. tools is not supported","code":404}}""",
            200 to oa("""{"tool":"torch","args":{"on":true}}"""), 200 to oa("""{"tool":"torch","args":{"on":false}}"""))
        val s = slot(FreeAi.OPENROUTER, "meta-llama/llama-3.3-8b-instruct:free")
        val d = HfBrain.decide(http, listOf(s), "torch jala do", Persona.JARVIS, tools("torch jala do"))
        assertEquals("torch", d.calls.single().tool); assertEquals("true", d.calls[0].args["on"]); assertEquals(HfBrain.Mode.JSON, d.mode)
        assertEquals(2, hits.size); assertTrue(JSONObject(hits[0].body).has("tools")); assertTrue(!JSONObject(hits[1].body).has("tools"))
        assertTrue(hits[1].body.contains("torch(on)"))
        hits.clear()
        HfBrain.decide(http, listOf(s), "torch band", Persona.JARVIS, tools("torch band"))
        assertEquals("remembered: straight to JSON", 1, hits.size); assertTrue(!JSONObject(hits[0].body).has("tools"))
    }
    @Test fun rateLimitFallsThroughToNextProvider() {
        say("/mistral", 429 to """{"message":"Requests rate limit exceeded"}""")
        say("/cerebras", 200 to oa(null, "timer" to "{\"minutes\":5}"))
        val d = HfBrain.decide(http, listOf(slot(FreeAi.MISTRAL, "mistral-small-latest"), slot(FreeAi.CEREBRAS, "llama-3.3-70b")), "5 minute ka timer", Persona.JARVIS, tools("5 minute ka timer"))
        assertEquals("cerebras", d.prov); assertEquals("5", d.calls.single().args["minutes"])
        assertEquals(FreeAi.Outcome.RATE, d.attempts.first().outcome)
    }
    @Test fun brokenCallGetsOneRepairRound() {
        say("/groq", 200 to oa(null, "make_call" to "{\"who\":\"Rahul\"}"), 200 to oa("{\"tool\":\"call\",\"args\":{\"contact\":\"Rahul\"}}"))
        val d = HfBrain.decide(http, listOf(slot(FreeAi.GROQ, "llama-3.3-70b-versatile")), "rahul ko phone", Persona.JARVIS, tools("rahul ko phone"))
        assertEquals("call", d.calls.single().tool); assertEquals(2, hits.size)
        assertTrue("repair names the problem", hits[1].body.contains("make_call")); assertTrue("repair is JSON mode", !JSONObject(hits[1].body).has("tools"))
    }
    @Test fun keylessJsonIntentWithChain() {
        say("/" + FreeAi.KEYLESS.id, 200 to oa("""Theek hai! {"steps":[{"tool":"youtube_search","args":{"query":"python tutorial"}},{"tool":"clipboard_copy","args":{"text":"{{s1.title}}"}}],"say":"Dhundh ke copy kar diya"}"""))
        val q = "youtube pe python tutorial dhundo aur pehle wale ka title copy karo"
        val d = HfBrain.decide(http, listOf(slot(FreeAi.KEYLESS, FreeAi.KEYLESS.fallbackModels.first())), q, Persona.JARVIS, tools(q))
        assertEquals(listOf("youtube_search", "clipboard_copy"), d.calls.map { it.tool }); assertEquals("{{s1.title}}", d.calls[1].args["text"]); assertEquals(HfBrain.Mode.JSON, d.mode)
        assertTrue("keyless never gets native tools", !JSONObject(hits.single().body).has("tools"))
    }
    @Test fun plainAnswerAndAllFailed() {
        say("/groq", 200 to oa("Main JARVIS hoon, aapka assistant."))
        val d = HfBrain.decide(http, listOf(slot(FreeAi.GROQ, "llama-3.3-70b-versatile")), "tum kaun ho", Persona.JARVIS, tools("tum kaun ho"))
        assertTrue(d.calls.isEmpty()); assertEquals("Main JARVIS hoon, aapka assistant.", d.say)
        say("/groq", 401 to """{"error":{"message":"Invalid API Key"}}"""); say("/mistral", 503 to "down")
        var threw = false
        try { HfBrain.decide(http, listOf(slot(FreeAi.GROQ, "x"), slot(FreeAi.MISTRAL, "y")), "torch", Persona.JARVIS, tools("torch")) } catch (e: FreeAi.AllFailed) { threw = true; assertEquals(2, e.attempts.size) }
        assertTrue(threw)
    }

    /** Opt-in (V145_LIVE=1): the real keyless provider, through the same code path. */
    @Test fun liveKeylessCheck() {
        Assume.assumeTrue(System.getenv("V145_LIVE") == "1")
        val out = StringBuilder()
        for (q in listOf("youtube pe lofi dhundo aur pehle wale ka title copy karo", "torch on kar do")) {
            val t0 = System.currentTimeMillis()
            val r = try { val d = HfBrain.decide(AiUrlHttp(), listOf(FreeAi.Slot(FreeAi.KEYLESS, "", FreeAi.KEYLESS.fallbackModels.first(), FreeAi.KEYLESS.baseUrl)), q, Persona.JARVIS, tools(q), keylessWaitOk = 60_000L, timeoutMs = 60_000)
                "calls=" + d.calls.joinToString { it.tool + it.args } + " say=" + d.say + " mode=" + d.mode + " attempts=" + d.attempts.map { it.outcome } } catch (e: FreeAi.AllFailed) { "ALL FAILED " + e.attempts.map { "${it.outcome}/${it.code}" } }
            out.append("$q\n  → $r  (${System.currentTimeMillis() - t0} ms)\n")
            FreeAi.keylessLast = 0L; Thread.sleep(65_000)
        }
        java.io.File("/tmp/v145w/live_keyless.txt").writeText(out.toString())
    }
}
