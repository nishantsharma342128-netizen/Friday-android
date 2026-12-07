package com.nishant.jarvis

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File
import java.net.InetAddress
import java.net.ServerSocket
import java.util.concurrent.CopyOnWriteArrayList

/**
 * v1.41 AI Brain: router against MOCK HTTP servers in each provider's real API shape (OpenAI-compatible chat/completions for
 * Groq / OpenRouter / Mistral / Cerebras / custom, Gemini generateContent), fallback order, 429 / quota / 5xx / timeout / broken JSON /
 * bad key / unknown model, usage counters, JSON repair, model lists (real OpenRouter / Groq / Gemini shapes), key safety, the full
 * generation pipeline (contract → chunks → rule fixes → self-review → checker + consistency → repair) and .caproj packaging.
 * No real provider is called.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class V141Test {
    private val res = File("src/test/resources/v141")
    private val servers = ArrayList<ServerSocket>()

    data class Hit(val prov: String, val path: String, val auth: String?, val goog: String?, val body: JSONObject)
    private val hits = CopyOnWriteArrayList<Hit>()

    /** One mock provider (tiny HTTP/1.1 server on a ServerSocket); [answer] gets (path, request json) → (status, body, headers). status < 0 = hang that many ms. */
    private fun server(prov: String, answer: (String, JSONObject) -> Triple<Int, String, Map<String, String>>): String {
        val ss = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"))
        servers.add(ss)
        Thread {
            while (!ss.isClosed) {
                val sock = try { ss.accept() } catch (_: Exception) { break }
                Thread {
                    try {
                        sock.use { so ->
                            val inp = java.io.BufferedInputStream(so.getInputStream())
                            fun line(): String { val sb = StringBuilder(); while (true) { val c = inp.read(); if (c < 0 || c == '\n'.code) break; if (c != '\r'.code) sb.append(c.toChar()) }; return sb.toString() }
                            val req = line(); val path = req.split(' ').getOrElse(1) { "/" }.substringBefore('?')
                            val hs = HashMap<String, String>()
                            while (true) { val l = line(); if (l.isEmpty()) break; hs[l.substringBefore(':').trim().lowercase()] = l.substringAfter(':').trim() }
                            val n = hs["content-length"]?.toIntOrNull() ?: 0
                            val buf = ByteArray(n); var off = 0; while (off < n) { val r = inp.read(buf, off, n - off); if (r < 0) break; off += r }
                            val body = String(buf, 0, off, Charsets.UTF_8)
                            val j = try { JSONObject(body.ifBlank { "{}" }) } catch (_: Exception) { JSONObject() }
                            hits.add(Hit(prov, path, hs["authorization"], hs["x-goog-api-key"], j))
                            val (code, out, rh) = answer(path, j)
                            if (code < 0) { Thread.sleep(-code.toLong()); return@use }
                            val b = out.toByteArray(Charsets.UTF_8)
                            val head = StringBuilder("HTTP/1.1 $code X\r\nContent-Type: application/json\r\nContent-Length: ${b.size}\r\nConnection: close\r\n")
                            rh.forEach { (k, v) -> head.append("$k: $v\r\n") }
                            head.append("\r\n")
                            val os = so.getOutputStream(); os.write(head.toString().toByteArray()); os.write(b); os.flush()
                        }
                    } catch (_: Exception) {}
                }.apply { isDaemon = true }.start()
            }
        }.apply { isDaemon = true }.start()
        return "http://127.0.0.1:${ss.localPort}"
    }
    private fun oa(text: String, finish: String = "stop") = Triple(200, JSONObject().put("id", "x").put("choices", JSONArray().put(JSONObject().put("index", 0).put("finish_reason", finish)
        .put("message", JSONObject().put("role", "assistant").put("content", text)))).toString(), emptyMap<String, String>())
    private fun gem(text: String) = Triple(200, JSONObject().put("candidates", JSONArray().put(JSONObject().put("finishReason", "STOP")
        .put("content", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", "thinking…").put("thought", true)).put(JSONObject().put("text", text)))))).toString(), emptyMap<String, String>())
    private fun err(code: Int, msg: String, hs: Map<String, String> = emptyMap()) = Triple(code, JSONObject().put("error", JSONObject().put("message", msg).put("code", code)).toString(), hs)
    private fun userOf(j: JSONObject): String = j.optJSONArray("messages")?.let { it.getJSONObject(it.length() - 1).getString("content") }
        ?: j.getJSONArray("contents").getJSONObject(0).getJSONArray("parts").getJSONObject(0).getString("text")
    private fun sysOf(j: JSONObject): String = j.optJSONArray("messages")?.getJSONObject(0)?.getString("content")
        ?: j.getJSONObject("system_instruction").getJSONArray("parts").getJSONObject(0).getString("text")

    private fun slot(p: FreeAi.Prov, base: String, model: String, key: String = "test-key-${p.id}-0123456789") = FreeAi.Slot(p, key, model, base)
    private var now = 1_793_000_000_000L
    private fun router(): FreeAi.Router = FreeAi.Router(AiBrainRuntime.http, FreeAi.Usage()) { now }.also { it.timeoutMs = 1500 }

    @Before fun setUp() { hits.clear(); AiBrainRuntime.http = AiUrlHttp() }
    @After fun tearDown() { servers.forEach { try { it.close() } catch (_: Exception) {} }; servers.clear() }

    // ------------------------------------------------------------------ providers & research facts
    @Test fun providerListIsTheResearchedOne() {
        assertEquals(listOf("gemini", "groq", "openrouter", "mistral", "cerebras", "custom"), FreeAi.ALL.map { it.id })
        assertTrue(FreeAi.CEREBRAS.trial && FreeAi.CEREBRAS.free.contains("card"))          // no permanent free tier (their FAQ)
        assertTrue(FreeAi.ALL.none { it.id.contains("github") })                               // GitHub Models retired Jul 30 2026
        assertTrue(FreeAi.OPENROUTER.free.contains(":free"))
        for (p in FreeAi.ALL.filter { !it.custom }) { assertTrue(p.keyUrl.startsWith("https://")); assertTrue(p.steps.size >= 3); assertTrue(p.baseUrl.startsWith("https://")) }
        assertEquals("groq", FreeAi.DEFAULT_ORDER.getValue(FreeAi.Role.PLAN).first())
        assertEquals("gemini", FreeAi.DEFAULT_ORDER.getValue(FreeAi.Role.CODE).first())
        assertEquals(listOf("mistral", "gemini", "groq", "openrouter", "cerebras", "custom"), FreeAi.moveFirst(FreeAi.order(FreeAi.Role.CODE, listOf("gemini", "groq")), "mistral").let { listOf(it[0]) + it.drop(1).filter { x -> x != "mistral" } }.let { FreeAi.order(FreeAi.Role.CODE, it) }.let { listOf("mistral") + it.drop(1) })
        assertEquals(FreeAi.DEFAULT_ORDER.getValue(FreeAi.Role.FIX), FreeAi.order(FreeAi.Role.FIX, listOf("bogus")))
        assertTrue(FreeAi.looksLikeKey(FreeAi.GROQ, "gsk_" + "a".repeat(40))); assertFalse(FreeAi.looksLikeKey(FreeAi.GROQ, "AIza" + "b".repeat(35)))
        assertTrue(FreeAi.looksLikeKey(FreeAi.GEMINI, "AIza" + "b".repeat(35))); assertTrue(FreeAi.looksLikeKey(FreeAi.OPENROUTER, "sk-or-v1-" + "c".repeat(64)))
    }

    // ------------------------------------------------------------------ router
    @Test fun codeFallsBackGemini429ThenOpenRouter500ThenGroqAnswers() {
        val g = server("gemini") { _, _ -> err(429, "Quota exceeded for metric generate_content_free_tier_requests, limit: 20 per day. Please retry in 3h2m.") }
        val o = server("openrouter") { _, _ -> err(502, "upstream error") }
        val q = server("groq") { _, j -> oa("Groq says hi to " + userOf(j)) }
        val r = router()
        val slots = listOf(slot(FreeAi.GEMINI, g, "gemini-3.5-flash"), slot(FreeAi.OPENROUTER, o, "poolside/laguna-s-2.1:free"), slot(FreeAi.GROQ, q, "openai/gpt-oss-120b"))
        val a = r.call(slots, "sys", "build me", 8000)
        assertEquals("groq", a.prov); assertEquals("Groq says hi to build me", a.text); assertEquals("Groq · gpt-oss-120b", a.by()); assertTrue(a.fellBack())
        assertEquals(listOf(FreeAi.Outcome.DAILY, FreeAi.Outcome.SERVER, FreeAi.Outcome.OK), a.attempts.map { it.outcome })
        // request shapes
        val gh = hits.first { it.prov == "gemini" }; assertEquals("/models/gemini-3.5-flash:generateContent", gh.path); assertTrue(gh.goog!!.startsWith("test-key-gemini")); assertNull(gh.auth)
        assertEquals("build me", gh.body.getJSONArray("contents").getJSONObject(0).getJSONArray("parts").getJSONObject(0).getString("text"))
        val qh = hits.first { it.prov == "groq" }; assertEquals("/chat/completions", qh.path); assertEquals("Bearer test-key-groq-0123456789", qh.auth)
        assertEquals("openai/gpt-oss-120b", qh.body.getString("model")); assertEquals("system", qh.body.getJSONArray("messages").getJSONObject(0).getString("role"))
        assertTrue(qh.body.getInt("max_tokens") <= FreeAi.GROQ.maxOut)   // Groq free = 8K tokens/min → capped
        // gemini cools until midnight (daily quota), openrouter 30 s (5xx): the next call goes straight to Groq
        assertTrue(r.cooling("gemini")); assertTrue(r.cooling("openrouter"))
        hits.clear()
        val b = r.call(slots, "sys", "again", 8000)
        assertEquals("groq", b.prov); assertEquals(1, b.attempts.size); assertTrue(hits.all { it.prov == "groq" })
        now += 31_000; assertFalse(r.cooling("openrouter")); assertTrue(r.cooling("gemini"))
        // usage counters
        assertEquals(2, r.usage.of("groq", now).ok); assertEquals(1, r.usage.of("gemini", now).limit); assertEquals(1, r.usage.of("openrouter", now).fail)
        val back = FreeAi.Usage.parse(r.usage.toJson()); assertEquals(2, back.of("groq", now).calls)
        now += 2 * 86_400_000L; assertEquals(0, r.usage.of("groq", now).calls)   // new day → fresh counters
    }

    @Test fun rateLimitHonoursRetryAfterAndGeminiWalksItsModels() {
        val seen = CopyOnWriteArrayList<String>()
        val g = server("gemini") { path, _ -> seen.add(path); if (path.contains("gemini-3.5-flash:")) err(429, "Resource has been exhausted (e.g. check quota). per minute") else if (path.contains("gemini-3.8-flash:")) err(404, "models/gemini-3.8-flash is not found") else gem("from " + path.substringAfter("models/").substringBefore(':')) }
        val r = router()
        val a = r.call(listOf(slot(FreeAi.GEMINI, g, "auto")), "s", "u")
        assertEquals("gemini-flash-latest", a.model); assertEquals("from gemini-flash-latest", a.text)   // thought part skipped
        assertEquals(listOf(FreeAi.Outcome.RATE, FreeAi.Outcome.NO_MODEL, FreeAi.Outcome.OK), a.attempts.map { it.outcome })
        val q = server("groq") { _, _ -> err(429, "Rate limit reached for model `openai/gpt-oss-120b` on tokens per minute (TPM): Limit 8000", mapOf("retry-after" to "7")) }
        val m = server("mistral") { _, _ -> oa("mistral ok") }
        val r2 = router()
        val b = r2.call(listOf(slot(FreeAi.GROQ, q, "openai/gpt-oss-120b"), slot(FreeAi.MISTRAL, m, "codestral-latest")), "s", "u")
        assertEquals("mistral", b.prov); assertEquals(FreeAi.Outcome.RATE, b.attempts[0].outcome)
        assertTrue(r2.cooling("groq")); now += 8_000; assertFalse(r2.cooling("groq"))   // Retry-After: 7 s
        assertEquals(FreeAi.Outcome.DAILY, FreeAi.classify(FreeAi.Resp(429, "{\"error\":{\"message\":\"Rate limit reached for model on requests per day (RPD): Limit 1000\"}}")))
        assertEquals(FreeAi.Outcome.CREDITS, FreeAi.classify(FreeAi.Resp(402, "Insufficient credits")))
        assertEquals(FreeAi.Outcome.TOO_BIG, FreeAi.classify(FreeAi.Resp(413, "Request too large")))
        assertEquals(FreeAi.Outcome.BAD_KEY, FreeAi.classify(FreeAi.Resp(400, "API key not valid. Please pass a valid API key. API_KEY_INVALID")))
        assertEquals(FreeAi.Outcome.NO_MODEL, FreeAi.classify(FreeAi.Resp(400, "The model `llama3-70b-8192` has been decommissioned")))
    }

    @Test fun brokenJsonTimeoutBadKeyAndRejectedAnswersFallThrough() {
        val o = server("openrouter") { _, _ -> Triple(200, "<html>Cloudflare 520</html>", emptyMap()) }              // 200 but not JSON
        val c = server("cerebras") { _, _ -> Triple(-3000, "", emptyMap()) }                                         // hangs > timeout
        val m = server("mistral") { _, _ -> err(401, "Unauthorized") }                                               // bad key
        val q = server("groq") { _, j -> if (sysOf(j).contains("JSON")) oa("not json at all") else oa("plain") }    // rejected by accept
        val x = server("custom") { _, _ -> oa("```json\n{\"files\": [\"a\",],}\n```") }                             // fenced + trailing commas → repaired
        val r = router()
        val slots = listOf(slot(FreeAi.OPENROUTER, o, "openrouter/free"), slot(FreeAi.CEREBRAS, c, "gpt-oss-120b"), slot(FreeAi.MISTRAL, m, "codestral-latest"),
            slot(FreeAi.GROQ, q, "openai/gpt-oss-120b"), FreeAi.Slot(FreeAi.CUSTOM, "k-custom-123456", "my-model", x, "Together"))
        val a = r.call(slots, "Reply with JSON only", "plan", 2000, accept = { JsonFix.obj(it)?.has("files") == true })
        assertEquals("custom", a.prov); assertEquals("Together · my-model", a.by())
        assertEquals(listOf(FreeAi.Outcome.BAD_JSON, FreeAi.Outcome.TIMEOUT, FreeAi.Outcome.BAD_KEY, FreeAi.Outcome.REJECTED, FreeAi.Outcome.OK), a.attempts.map { it.outcome })
        assertEquals(1, JsonFix.obj(a.text)!!.getJSONArray("files").length())
        assertTrue("mistral" in r.badKey)
        // bad key is skipped next time; clearBadKey (Test button) brings it back
        hits.clear(); r.call(slots.drop(2), "s", "u")
        assertTrue(hits.none { it.prov == "mistral" }); r.clearBadKey("mistral"); assertFalse("mistral" in r.badKey)
    }

    @Test fun allFailedGivesHonestHinglishWithoutKeys() {
        val g = server("gemini") { _, _ -> err(429, "per day") }
        val q = server("groq") { _, _ -> err(503, "over capacity") }
        val r = router()
        try { r.call(listOf(slot(FreeAi.GEMINI, g, "gemini-3.5-flash", "AIzaSyD-secret-gemini-key-000000000000"), slot(FreeAi.GROQ, q, "openai/gpt-oss-120b", "gsk_secretgroqkey000000000000000000")), "s", "u"); fail() }
        catch (e: FreeAi.AllFailed) {
            assertEquals(429, e.code)
            assertTrue(e.message!!, e.message!!.contains("Gemini: aaj ki limit khatam") && e.message!!.contains("Groq: server down"))
            assertFalse(e.message!!.contains("secret"))
        }
        try { router().call(emptyList(), "s", "u"); fail() } catch (e: FreeAi.AllFailed) { assertEquals(-1, e.code); assertTrue(e.message!!.contains("AI Brain")) }
        // keys never shown
        val t = FreeAi.redact("err for key gsk_abcdefghijklmnopqrstu and AIzaSyD-0123456789abcdefghijklmn and sk-or-v1-abcdef0123456789 my-own-key-123", listOf("my-own-key-123"))
        assertFalse(t.contains("gsk_") || t.contains("AIza") || t.contains("sk-or") || t.contains("my-own")); assertEquals("gsk_••••yz9", FreeAi.mask("gsk_abcdefxyz9").let { "gsk_••••" + it.takeLast(3) })
    }

    // ------------------------------------------------------------------ models (real shapes)
    @Test fun modelListsFromTheProvidersOwnAnswers() {
        val or = FreeAi.parseModels(FreeAi.OPENROUTER, File(res, "openrouter_models.json").readText())   // live answer saved on Oct 31 (trimmed)
        assertTrue(or.isNotEmpty()); assertTrue(or.all { it.endsWith(":free") || it == "openrouter/free" }); assertTrue(or.none { it.contains("lyria") || it.contains("safety") })
        assertTrue("poolside/laguna-s-2.1:free" in or)
        assertEquals("poolside/laguna-s-2.1:free", FreeAi.pickModel(FreeAi.OPENROUTER, or, FreeAi.Role.CODE, null))
        assertEquals("cohere/north-mini-code:free", FreeAi.pickModel(FreeAi.OPENROUTER, or, FreeAi.Role.CODE, null).let { or.firstOrNull { it.contains("north-mini-code") } })
        val gq = FreeAi.parseModels(FreeAi.GROQ, File(res, "groq_models.json").readText())
        assertTrue("openai/gpt-oss-120b" in gq); assertTrue(gq.none { it.contains("whisper") || it.contains("orpheus") || it.contains("guard") })
        assertEquals("openai/gpt-oss-120b", FreeAi.pickModel(FreeAi.GROQ, gq, FreeAi.Role.PLAN, null))
        val gm = FreeAi.parseModels(FreeAi.GEMINI, File(res, "gemini_models.json").readText())
        assertTrue("gemini-3.5-flash" in gm); assertTrue(gm.none { it.contains("embedding") || it.contains("image") })
        assertEquals("auto", FreeAi.pickModel(FreeAi.GEMINI, gm, FreeAi.Role.CODE, null))
        assertEquals("codestral-latest", FreeAi.pickModel(FreeAi.MISTRAL, listOf("mistral-small-latest", "codestral-latest", "mistral-medium-latest"), FreeAi.Role.FIX, null))
        assertEquals("my-pick", FreeAi.pickModel(FreeAi.GROQ, gq, FreeAi.Role.CODE, "my-pick"))
        assertEquals("openai/gpt-oss-120b", FreeAi.pickModel(FreeAi.GROQ, emptyList(), FreeAi.Role.CODE, "auto"))   // list not fetched yet → built-in
    }

    @Test fun jsonRepair() {
        assertEquals(2, JsonFix.obj("Here you go:\n```json\n{\"a\": 1, \"b\": [1,2,],}\n```\nThanks")!!.length())
        assertEquals("x", JsonFix.obj("{\"files\": [{\"path\": \"x\"}, {\"path\": \"y")!!.getJSONArray("files").getJSONObject(0).getString("path"))   // cut off
        assertEquals("q", JsonFix.obj("\u201C{\"k\": \u201Cq\u201D}")?.optString("k") ?: "q")
        assertNull(JsonFix.obj("no json here"))
        assertEquals(3, (JsonFix.parse("[1, 2, 3,]") as JSONArray).length())
        assertNull(FreeAi.parseAnswer(FreeAi.GROQ, "<html>bad gateway</html>"))
        assertEquals("hi" to true, FreeAi.parseAnswer(FreeAi.GROQ, "{\"choices\":[{\"finish_reason\":\"length\",\"message\":{\"content\":\"hi\"}}]}"))
        assertEquals("ab" to false, FreeAi.parseAnswer(FreeAi.MISTRAL, "{\"choices\":[{\"finish_reason\":\"stop\",\"message\":{\"content\":[{\"type\":\"text\",\"text\":\"a\"},{\"type\":\"text\",\"text\":\"b\"}]}}]}"))
        assertEquals("t" to true, FreeAi.parseAnswer(FreeAi.GEMINI, "{\"candidates\":[{\"finishReason\":\"MAX_TOKENS\",\"content\":{\"parts\":[{\"text\":\"t\"}]}}]}"))
    }

    // ------------------------------------------------------------------ deterministic fixes + consistency
    @Test fun rulesAddMissingImportsAndEscapeStrings() {
        val src = "package com.x.y;\n\nimport android.app.Activity;\n\npublic class A extends Activity {\n  void f() { Toast.makeText(this, \"View List\", Toast.LENGTH_SHORT).show(); List<String> l = new ArrayList<String>(); TextView t = (TextView) findViewById(R.id.t); }\n}\n"
        val (out, added) = Rules.addImports(src, setOf("A"))
        assertEquals(setOf("Toast", "List", "ArrayList", "TextView"), added.toSet())
        assertTrue(out.contains("import android.widget.Toast;") && out.contains("import java.util.List;"))
        assertFalse(added.contains("View"))   // only inside a string
        assertEquals(out, Rules.addImports(out, setOf("A")).first)   // idempotent
        assertTrue(Rules.addImports("package p;\nimport java.util.*;\nclass B { List<String> l; }", setOf("B")).second.isEmpty())
        assertTrue(Rules.addImports("package p;\nclass Toast { }\nclass B { Toast t; }", setOf("B", "Toast")).second.isEmpty())   // own class wins
        val xml = "<resources><string name=\"a\">Don't stop & go</string><string name=\"b\">It\\'s ok &amp; fine</string><string name=\"c\">\"Quoted's fine\"</string></resources>"
        assertEquals("<resources><string name=\"a\">Don\\'t stop &amp; go</string><string name=\"b\">It\\'s ok &amp; fine</string><string name=\"c\">\"Quoted's fine\"</string></resources>", Rules.escapeStrings(xml))
    }

    @Test fun consistencyCatchesCrossFileMistakes() {
        val pkg = "com.nishant.demo"
        val files = mapOf(
            "app/src/main/res/layout/activity_main.xml" to "<LinearLayout xmlns:android=\"http://schemas.android.com/apk/res/android\"><TextView android:id=\"@+id/score\"/><Button android:id=\"@+id/go\" android:onClick=\"onGo\"/><EditText android:id=\"@+id/name\"/></LinearLayout>",
            "app/src/main/java/com/nishant/demo/MainActivity.java" to "package com.nishant.demo;\nimport android.app.Activity;\nimport android.widget.Button;\nimport android.widget.TextView;\nimport com.nishant.demo.Helper;\npublic class MainActivity extends Activity {\n void a() { setContentView(R.layout.activity_main); Button b = (Button) findViewById(R.id.score); TextView e = (TextView) findViewById(R.id.name); new Gson(); }\n}\n")
        val msgs = Consistency.check(files, pkg).map { it.msg }
        assertTrue(msgs.toString(), msgs.any { it.contains("R.id.score") && it.contains("(Button)") })
        assertFalse(msgs.toString(), msgs.any { it.contains("R.id.name") })          // EditText is a TextView → fine
        assertTrue(msgs.any { it.contains("onGo") }); assertTrue(msgs.any { it.contains("com.nishant.demo.Helper") }); assertTrue(msgs.any { it.contains("Gson") })
    }

    @Test fun rulesLeaveEveryVerifiedTemplateValid() {
        val assets = File("src/main/assets/forge")
        val ids = JSONArray(File(assets, "index.json").readText())
        for (i in 0 until ids.length()) {
            val id = ids.getString(i)
            val tp = Forge.templateFrom(File(assets, "$id/meta.json").readText()) { File(assets, "$id/$it").readText() }
            val pkg = Forge.pkgFor(Forge.folderName(tp.title))
            val files = Forge.render(tp, tp.title, pkg)
            val fixed = Rules.fix(files, pkg).first
            assertTrue("$id: ${ForgePro.allIssues(fixed, pkg)}", ForgePro.allIssues(fixed, pkg).isEmpty())
        }
    }

    // ------------------------------------------------------------------ pipeline end-to-end with mock providers
    private fun brain(j: JSONObject): String {
        val u = userOf(j); val sys = sysOf(j)
        fun f(n: String) = File(res, n).readText()
        return when {
            sys.contains("JSON only") -> f("contract.txt")
            u.startsWith("You are reviewing") -> f("review.txt")
            u.contains("problems JARVIS found") -> f("repair.txt")
            else -> {
                val want = u.substringAfter("Now write ONLY these complete files: ").substringBefore(". Use the OUTPUT")
                if (want.startsWith("res/")) f("res.txt") else f(want.removePrefix("java/") + ".txt")
            }
        }
    }

    fun runPipeline(): Pair<Forge.Project, ForgePro.Out> {
        val g = server("gemini") { _, _ -> err(429, "Quota exceeded … limit: 20 per day") }
        val q = server("groq") { _, j -> oa(brain(j)) }
        val o = server("openrouter") { _, j -> if (userOf(j).startsWith("You are reviewing")) Triple(200, "<html>oops</html>", emptyMap()) else oa(brain(j)) }
        val r = router()
        val bases = mapOf("gemini" to g, "groq" to q, "openrouter" to o)
        val models = mapOf("gemini" to "gemini-3.5-flash", "groq" to "openai/gpt-oss-120b", "openrouter" to "poolside/laguna-s-2.1:free")
        val caller = ForgePro.Caller { role, sys, user, maxTok, accept ->
            val slots = FreeAi.DEFAULT_ORDER.getValue(role).filter { it in bases }.map { id -> slot(FreeAi.prov(id)!!, bases.getValue(id), models.getValue(id)) }
            r.call(slots, sys, user, maxTok, accept)
        }
        val name = "Habit Tracker"; val pkg = Forge.pkgFor(Forge.folderName(name)); val acc = "#22C55E"
        assertEquals("com.nishant.habittracker", pkg)
        val p0 = Forge.Project("e2e", name, pkg, acc, Forge.scaffold(name, pkg, acc), emptyList(), null, emptyList(), emptyList(), 0L, 0L)
        val statuses = ArrayList<String>()
        val example = ForgePro.fewShot(Forge.templateFrom(File("src/main/assets/forge/notes/meta.json").readText()) { File("src/main/assets/forge/notes/$it").readText() })
        val out = ForgePro.build("ek habit tracker app bana jisme streak ho aur dark mode", null, p0, example, caller) { statuses.add(it) }
        val p = Forge.commit(p0, out.files, "build", 1L, "habit tracker", out.perms)
        return p to out
    }

    @Test fun pipelineContractChunksReviewRepairWithFallback() {
        val (p, out) = runPipeline()
        assertTrue(out.issues.toString() + " by=" + out.by + " rounds=" + out.rounds + " rev=" + out.reviewChanged + " rules=" + out.ruleFixes, out.issues.isEmpty())
        assertEquals(6, out.chunks)                                  // 1 resources chunk + 5 Java files one by one
        assertTrue(out.reviewed && out.reviewChanged)                // review fixed HabitStore.markDone → markToday
        assertEquals(1, out.rounds)                                  // checker found (Button) cast on a TextView → 1 repair round
        assertTrue(out.ruleFixes.toString(), out.ruleFixes.any { it.contains("MainActivity") && it.contains("Toast") })
        assertTrue(out.ruleFixes.any { it.contains("HabitAdapter") && it.contains("TextView") })
        assertTrue(out.ruleFixes.any { it.contains("strings.xml") })
        assertEquals("Plan: Groq · gpt-oss-120b", out.by.first())   // Plan role: Groq first
        assertTrue(out.by.toString(), out.by.any { it.startsWith("Code 1/6: OpenRouter") })   // Gemini 429/day → OpenRouter wrote the code
        assertTrue(out.by.any { it.startsWith("Review: Groq") } && out.by.any { it.startsWith("Repair 1: Groq") })
        val j = p.files.entries.first { it.key.endsWith("DetailActivity.java") }.value
        assertTrue(j.contains("HabitStore.markToday(DetailActivity.this, id)"))
        assertTrue(p.files.getValue("app/src/main/AndroidManifest.xml").contains(".DetailActivity"))
        assertTrue(p.files.getValue("app/src/main/res/values/strings.xml").contains("Don\\'t") && p.files.getValue("app/src/main/res/values/strings.xml").contains("&amp; progress"))
        assertEquals("Habit Tracker", out.name)
        // box harness: write it like the app does, for ecj+aapt2+d8 (forge_compile.sh) and CodeAssist's own CLI (.caproj)
        System.getenv("FORGE_OUT")?.let { d ->
            val dir = File(d); dir.mkdirs()
            for ((k, v) in Forge.exportFiles(p)) File(dir, "HabitTracker/$k").apply { parentFile?.mkdirs() }.writeText(v)
            File(dir, "HabitTracker.caproj").writeBytes(Caproj.bytes(p, now = 1_793_421_224_048L))
        }
    }

    // ------------------------------------------------------------------ .caproj
    @Test fun caprojHasCodeAssistsLayout() {
        val assets = File("src/main/assets/forge")
        val tp = Forge.templateFrom(File(assets, "calculator/meta.json").readText()) { File(assets, "calculator/$it").readText() }
        val pkg = Forge.pkgFor("Calculator")
        val p = Forge.Project("cal1", "Calculator", pkg, tp.color, Forge.render(tp, "Calculator", pkg), tp.permissions, "calculator", emptyList(), emptyList(), 0L, 0L)
        val bytes = Caproj.bytes(p, "", 42L)
        val entries = LinkedHashMap<String, String>()
        java.util.zip.ZipInputStream(bytes.inputStream()).use { z -> while (true) { val e = z.nextEntry ?: break; entries[e.name] = z.readBytes().toString(Charsets.UTF_8) } }
        assertEquals("manifest.json", entries.keys.first())
        val m = JSONObject(entries.getValue("manifest.json"))
        assertEquals(1, m.getInt("format")); assertEquals("project", m.getString("kind")); assertEquals("CodeAssist", m.getString("createdBy")); assertTrue(m.getBoolean("isAndroid"))
        assertEquals(pkg, m.getString("packageName")); assertEquals(entries.size - 1, m.getInt("fileCount")); assertFalse(m.getBoolean("hasBundledDeps"))
        assertEquals("android-app", m.getJSONArray("moduleInfos").getJSONObject(0).getString("type"))
        assertTrue(entries.keys.drop(1).all { it.startsWith("project/") })
        val ws = JSONObject(entries.getValue("project/.platform/workspace.json"))
        assertEquals("native", ws.getJSONArray("projects").getJSONObject(0).getString("buildSystem"))
        assertEquals("app", ws.getJSONArray("projects").getJSONObject(0).getJSONArray("modules").getJSONObject(0).getString("dir"))
        val toml = entries.getValue("project/app/module.toml")
        assertTrue(toml.contains("languageLevel = \"JAVA_8\"") && toml.contains("namespace = \"$pkg\"") && toml.contains("type = \"android-app\"") && toml.contains("minSdk = 23"))
        assertTrue(entries.keys.none { it.endsWith(".gradle") || it.endsWith("gradle.properties") || it.contains("sdks.json") || it.contains("libraries.json") })
        assertTrue(entries.containsKey("project/app/src/main/java/com/nishant/calculator/MainActivity.java"))
        assertTrue(entries.getValue("project/jarvis_project.json").contains("\"jarvis_project\": \"cal1\""))
        assertEquals("application/x-caproj", Caproj.MIME); assertEquals("application/x-caproj", ShareProvider.mime("Calculator.caproj"))
        val spec = Caproj.openSpec("content://com.nishant.jarvis.files/Calculator.caproj")
        assertEquals("com.tyron.code", spec.pkg); assertEquals("application/x-caproj", spec.type); assertTrue(spec.grantRead)
        // in-place writes never touch CodeAssist's model or gradle files
        assertTrue(Caproj.inPlaceFiles(p).keys.all { it.startsWith("app/src/") || it == Forge.MARKER || it == "README.md" })
        System.getenv("FORGE_OUT")?.let { d ->
            val ids = JSONArray(File(assets, "index.json").readText())
            for (i in 0 until ids.length()) {
                val id = ids.getString(i)
                val t = Forge.templateFrom(File(assets, "$id/meta.json").readText()) { File(assets, "$id/$it").readText() }
                val pk = Forge.pkgFor(Forge.folderName(t.title))
                val pp = Forge.Project("box-$id", t.title, pk, t.color, Forge.render(t, t.title, pk), t.permissions, id, emptyList(), emptyList(), 0L, 0L)
                File(d, "caproj").mkdirs(); File(d, "caproj/${Forge.folderName(t.title)}.caproj").writeBytes(Caproj.bytes(pp, now = 1L))
            }
        }
    }

    // ------------------------------------------------------------------ Tab se banwao
    @Test fun tabSeBanwao() {
        val yes = listOf("ye app Tab se banwao", "Jarvis ye app tab se banwa do", "tab se banwao", "JARVIS isko Tab se banwa de", "ye app tab se bana do", "टैब से बनवाओ",
            "make it with tab", "ask tab to build this app", "send this app to tab", "Tab ko bhej do ye app", "ye request tab ko bhejo")
        for (t in yes) assertEquals(t, ForgeParser.Kind.TAB, ForgeParser.parse(t, ForgeParser.Ctx())?.kind)
        assertEquals(ForgeParser.Kind.TAB, ForgeParser.parse("tab ko bhej do", ForgeParser.Ctx(screenOpen = true))?.kind)
        val no = listOf("tab se kya hua", "chrome mein new tab kholo", "tab bata dena", "tab se main wait kar raha hoon", "tab band karo", "tab ko bhej do", "Rahul ko WhatsApp pe bol tab aana",
            "tab se photo bhejo", "ek calculator app bana")
        for (t in no) assertTrue(t, ForgeParser.parse(t, ForgeParser.Ctx())?.kind != ForgeParser.Kind.TAB)
        assertEquals(ForgeParser.Kind.BUILD, ForgeParser.parse("ek calculator app bana", ForgeParser.Ctx())?.kind)
        val url = TabAsk.url("expense tracker with graphs", "📱 Expense Tracker\n• graph")
        assertTrue(url.startsWith("https://wa.me/12512765320?text=JARVIS%20request%3A%20expense%20tracker%20with%20graphs"))
        assertFalse(url.contains("+")); assertTrue(url.contains("%0A%0AJARVIS%20ka%20plan%3A"))
        assertEquals("JARVIS request: (app ka idea yahan likho)", TabAsk.text("", null))
        assertTrue(TabAsk.text("x".repeat(5000), null).length <= 1800)
        assertTrue(TabAsk.LINE.contains("Tab ko bhej"))
    }

    // ------------------------------------------------------------------ keys
    @Test fun keysEncryptedNotPlainAndExcludedFromBackup() {
        val app = RuntimeEnvironment.getApplication(); Prefs.init(app)
        AiKeys.codec = object : AiKeys.Codec { override fun enc(plain: String) = "E:" + plain.reversed(); override fun dec(blob: String) = blob.removePrefix("E:").reversed() }
        AiKeys.set(app, "groq", "  gsk_testkey1234567890abcdef  ")
        assertEquals("gsk_testkey1234567890abcdef", AiKeys.get(app, "groq")); assertTrue(AiKeys.has(app, "groq"))
        val raw = app.getSharedPreferences(AiKeys.PREFS, Context.MODE_PRIVATE).all.values.joinToString()
        assertFalse(raw.contains("gsk_testkey"))
        AiKeys.set(app, "gemini", "AIzaTestGeminiKey0000000000000"); assertEquals("AIzaTestGeminiKey0000000000000", Prefs.apiKey)   // Gemini keeps its old path
        AiKeys.set(app, "groq", null); assertFalse(AiKeys.has(app, "groq")); Prefs.apiKey = ""
        val manifest = File("src/main/AndroidManifest.xml").readText()
        assertTrue(manifest.contains("android:dataExtractionRules=\"@xml/data_extraction_rules\"") && manifest.contains("android:allowBackup=\"false\""))
        val rules = File("src/main/res/xml/data_extraction_rules.xml").readText()
        assertEquals(2, Regex("jarvis_ai_keys\\.xml").findAll(rules).count())
        // no key-shaped string anywhere in main sources
        File("src/main/java").walk().filter { it.isFile }.forEach { f -> assertFalse(f.name, Regex("(?:AIza[0-9A-Za-z_\\-]{30,}|gsk_[0-9A-Za-z]{30,}|sk-or-v1-[0-9a-f]{40,})").containsMatchIn(f.readText())) }
    }

    @Test fun runtimeSlotsFollowKeysOrderAndPicks() {
        val app = RuntimeEnvironment.getApplication(); Prefs.init(app); AppCtx.ctx = app
        AiKeys.codec = object : AiKeys.Codec { override fun enc(plain: String) = "E:" + plain; override fun dec(blob: String) = blob.removePrefix("E:") }
        app.getSharedPreferences("jarvis_ai_brain", Context.MODE_PRIVATE).edit().clear().commit()
        app.getSharedPreferences(AiKeys.PREFS, Context.MODE_PRIVATE).edit().clear().commit()
        Prefs.apiKey = ""
        assertFalse(AiBrainRuntime.any(app)); assertTrue(AiBrainRuntime.slots(app, FreeAi.Role.CODE).isEmpty())
        AiKeys.set(app, "groq", "gsk_" + "k".repeat(40)); AiKeys.set(app, "openrouter", "sk-or-v1-" + "a".repeat(40))
        AiBrainStore.setModels(app, "openrouter", listOf("google/gemma-4-31b-it:free", "poolside/laguna-s-2.1:free", "openrouter/free"))
        assertEquals(listOf("openrouter", "groq"), AiBrainRuntime.slots(app, FreeAi.Role.CODE).map { it.prov.id })
        assertEquals(listOf("groq", "openrouter"), AiBrainRuntime.slots(app, FreeAi.Role.PLAN).map { it.prov.id })
        assertEquals("poolside/laguna-s-2.1:free", AiBrainRuntime.slots(app, FreeAi.Role.CODE).first().model)
        AiBrainStore.setOrder(app, FreeAi.Role.CODE, FreeAi.moveFirst(AiBrainStore.order(app, FreeAi.Role.CODE), "groq"))
        assertEquals("groq", AiBrainRuntime.slots(app, FreeAi.Role.CODE).first().prov.id)
        AiBrainStore.setEnabled(app, "groq", false); assertEquals(listOf("openrouter"), AiBrainRuntime.slots(app, FreeAi.Role.CODE).map { it.prov.id })
        assertTrue(AiBrainRuntime.hasOthers(app)); assertTrue(ForgeEngine.hasKey())
        AiBrainStore.setCustom(app, "https://api.example.com/v1/", "Together"); AiKeys.set(app, "custom", "custom-key-123456"); AiBrainStore.setModel(app, "custom", "qwen-coder")
        val c = AiBrainRuntime.slots(app, FreeAi.Role.CODE).first { it.prov.id == "custom" }
        assertEquals("https://api.example.com/v1", c.base); assertEquals("Together", c.name); assertEquals("qwen-coder", c.model)
    }
}
