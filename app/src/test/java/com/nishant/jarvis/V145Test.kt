package com.nishant.jarvis

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.Calendar

/** org.json is a stub in plain JVM tests → Robolectric. v1.45 hands-free core — pure parts: registry completeness, router accuracy (blind 320-phrase corpus), prefilter budget, provider formats, chains, policy, time parser. */
@org.junit.runner.RunWith(org.robolectric.RobolectricTestRunner::class)
@org.robolectric.annotation.Config(sdk = [35])
class V145Test {
    private fun corpus(name: String = "corpus"): List<Pair<String, String>> = (javaClass.classLoader!!.getResourceAsStream("v145/$name.tsv") ?: File("src/test/resources/v145/$name.tsv").inputStream())
        .bufferedReader().readLines().filter { it.contains('\t') }.map { it.substringBefore('\t').trim() to it.substringAfter('\t').trim() }
    private fun report(name: String, text: String) { try { File("/tmp/v145w").mkdirs(); File("/tmp/v145w/$name").writeText(text) } catch (_: Exception) {} }

    // ------------------------------------------------------------------ registry
    @Test fun registryShapeAndCompleteness() {
        val ids = HfTools.ids.toSet()
        assertEquals("unique ids", HfTools.ALL.size, ids.size)
        assertTrue("≥110 tools, got ${ids.size}", ids.size >= 110)
        val natives = setOf("remind_at", "reminders_list", "reminder_cancel", "note_save", "notes_list", "clipboard_copy", "clipboard_read", "share_text", "last_result", "translate",
            "youtube_search", "video_pack", "insta_pack", "post_queue", "code_snippet", "app_mix", "default_assistant", "chat")
        for (t in HfTools.ALL) {
            assertTrue("${t.id} examples", t.examples.size >= 2); assertTrue("${t.id} keys", t.keys.isNotEmpty())
            val kind = t.exec.substringBefore(':'); val what = t.exec.substringAfter(':')
            when (kind) {
                "tb" -> assertNotNull("${t.id} → ToolBook $what", ToolBook.byId(what))
                "open" -> assertNotNull("${t.id} → home dest $what", HomeRegistry.byId(what))
                "n" -> assertTrue("${t.id} native $what", what in natives || what in V146.NATIVES)
                "ph" -> assertTrue("${t.id} phrase", what.isNotBlank())
                else -> throw AssertionError("${t.id} exec $kind")
            }
            JSONObject(HfTools.schema(t).toString()); JSONObject(HfTools.geminiSchema(t).toString())
            for (p in t.params) if (p.type == "enum") assertTrue("${t.id}.${p.name} enum values", p.enum.isNotEmpty())
        }
        // every v1.28 tool, every home destination and every command type reaches a registry tool
        for (b in ToolBook.ALL) assertTrue("ToolBook ${b.id}", HfTools.toolForBook(b.id) in ids)
        val viaFallback = HomeRegistry.ALL.filter { HfTools.toolForDest(it.id) == "open_screen" }.map { it.id }
        for (d in HomeRegistry.ALL) assertTrue("dest ${d.id}", HfTools.toolForDest(d.id) in ids)
        assertTrue("only editor_test via open_screen: $viaFallback", viaFallback.all { it == "editor_test" })
        val cmds = allCmds()
        assertTrue("found the command types (${cmds.size})", cmds.size >= 50)
        val bad = cmds.filter { c -> HfTools.toolForCmd(c).let { it !in ids || it == "open_screen" } }.map { it.javaClass.simpleName }
        assertTrue("every Cmd has a dedicated tool: $bad", bad.isEmpty())
        report("registry.txt", "tools=${ids.size} toolbook=${ToolBook.ALL.size} dests=${HomeRegistry.ALL.size} cmds=${cmds.size} risk=" + HfTools.ALL.groupingBy { it.risk }.eachCount() + " mode=" + HfTools.ALL.groupingBy { it.mode }.eachCount() + " lockOk=" + HfTools.ALL.count { it.lockOk } + "\n" +
            HfTools.ALL.joinToString("\n") { "${it.id}\t${it.risk}\t${it.mode}\tlock=${it.lockOk}\t${it.exec}" })
    }
    /** One instance of every Cmd subclass (objects + data classes with simple args). */
    private fun allCmds(): List<Cmd> = Cmd::class.java.declaredClasses!!.filter { Cmd::class.java.isAssignableFrom(it) && it != Cmd::class.java }.mapNotNull { c ->
        try { c.getField("INSTANCE").get(null) as Cmd } catch (_: Exception) {
            val k = c.declaredConstructors.filter { !it.isSynthetic }.maxByOrNull { it.parameterCount } ?: return@mapNotNull null
            val args = k.parameterTypes.map { p -> when {
                p == String::class.java -> "x"; p == Int::class.javaPrimitiveType || p == Int::class.java -> 1; p == Boolean::class.javaPrimitiveType || p == java.lang.Boolean::class.java -> true
                p == Float::class.javaPrimitiveType || p == java.lang.Float::class.java -> 1f; p == Long::class.javaPrimitiveType -> 1L; p == Double::class.javaPrimitiveType -> 1.0
                p.isEnum -> p.enumConstants[0]; java.util.List::class.java.isAssignableFrom(p) -> emptyList<Any>(); java.util.Set::class.java.isAssignableFrom(p) -> emptySet<Any>(); else -> null } }
            try { k.isAccessible = true; k.newInstance(*args.toTypedArray()) as Cmd } catch (_: Exception) { null }
        }
    }

    // ------------------------------------------------------------------ offline router
    @Test fun routerAccuracyOnBlindCorpus() {
        val rows = corpus(); assertTrue(rows.size >= 300)
        val miss = ArrayList<String>(); var ok = 0
        val perLang = HashMap<String, IntArray>()
        for ((p, want) in rows) {
            val got = HfRouter.route(p)?.tool ?: "chat"
            val lang = when { Regex("[\\u0900-\\u097F]").containsMatchIn(p) -> "devanagari"; else -> "roman" }
            val c = perLang.getOrPut(lang) { IntArray(2) }; c[1]++
            if (got == want) { ok++; c[0]++ } else miss.add("$p\twant=$want\tgot=$got")
        }
        val pct = ok * 100.0 / rows.size
        report("router_accuracy.txt", String.format("offline router (0 AI calls): %d/%d = %.1f%%\n", ok, rows.size, pct) + perLang.entries.joinToString("\n") { "${it.key}: ${it.value[0]}/${it.value[1]}" } + "\n\nMISSES\n" + miss.joinToString("\n"))
        // with the AI fallback a miss that lands in the prefiltered top-12 can still be picked; the offline router alone must stay high
        assertTrue(String.format("router %.1f%% (see /tmp/v145w/router_accuracy.txt)", pct), pct >= 85.0)
    }
    /** Second set written AFTER the router was tuned on the first, by a writer who never saw the router or the first set — the honest number. */
    @Test fun routerAccuracyOnHeldOutSet() {
        val rows = corpus("holdout"); assertTrue(rows.size >= 150)
        val miss = ArrayList<String>(); var ok = 0; var top = 0
        for ((p, want) in rows) {
            val r = HfRouter.route(p); val got = r?.tool ?: "chat"
            if (got == want) ok++ else miss.add("$p\twant=$want\tgot=$got")
            if (want == "chat" || got == want || want in HfPrefilter.pick(p, 12, r?.tool).map { it.id }) top++
        }
        val pct = ok * 100.0 / rows.size
        report("router_heldout.txt", String.format("HELD-OUT offline router: %d/%d = %.1f%%\nexpected tool reachable (offline hit or in AI top-12): %d/%d = %.1f%%\n\nMISSES\n", ok, rows.size, pct, top, rows.size, top * 100.0 / rows.size) + miss.joinToString("\n"))
        assertTrue(String.format("held-out %.1f%%", pct), pct >= 70.0)
        assertTrue("reachable $top", top * 100 / rows.size >= 93)
    }

    /** Every phrase template, filled with sample values, is understood by the old command chain as the same tool (that is how ph: tools execute). */
    @Test fun canonicalPhrasesRunInOldChain() {
        val sample = mapOf("contact" to "rahul", "text" to "hello", "query" to "lofi", "time" to "6:30 baje", "minutes" to "5", "name" to "instagram", "prompt" to "sher jungle mein", "city" to "delhi",
            "fact" to "meri car laal hai", "what" to "car", "request" to "calculator app", "change" to "dark mode add karo", "idea" to "game", "subject" to "car", "question" to "ye kya hai", "topic" to "tech",
            "to" to "boss", "body" to "kal chutti", "title" to "doctor", "when" to "kal 5 baje", "task" to "flipkart pe headphones dhundo", "lang" to "tamil", "who" to "friday", "direction" to "down", "url" to "https://youtu.be/abc",
            "expression" to "25 guna 4", "which" to "wifi", "action" to "next", "op" to "up", "kind" to "water", "on" to "true", "video" to "false", "team" to "india", "place" to "goa", "from" to "delhi", "percent" to "")
        val bad = ArrayList<String>(); var n = 0
        for (t in HfTools.ALL.filter { it.exec.startsWith("ph:") }) {
            val args = t.params.filter { it.required || it.enum.isNotEmpty() || it.name in setOf("text", "query") }.associate { p -> p.name to (sample[p.name] ?: p.enum.firstOrNull() ?: "x") }
            val phrase = HfTools.fill(t, args); n++
            val got = HfRouter.legacy(phrase)?.tool ?: HfRouter.route(phrase)?.tool
            if (got != t.id) bad.add("${t.id}\t\"$phrase\"\tgot=$got")
        }
        report("canonical.txt", "${n - bad.size}/$n templates round-trip\n" + bad.joinToString("\n"))
        assertTrue("templates: ${bad.size} of $n off (see /tmp/v145w/canonical.txt)", bad.size * 10 <= n)
    }
    @Test fun registryExamplesRouteToTheirTool() {
        var ok = 0; var n = 0; val miss = ArrayList<String>()
        for (t in HfTools.ALL) for (e in t.examples) { n++; val got = HfRouter.route(e)?.tool ?: "chat"; if (got == t.id) ok++ else miss.add("${t.id}\t$e\tgot=$got") }
        report("examples_route.txt", "$ok/$n\n" + miss.joinToString("\n"))
        assertTrue("examples $ok/$n", ok * 100 / n >= 75)
    }
    @Test fun prefilterKeepsExpectedToolAndBudget() {
        val rows = corpus(); var hit = 0
        for ((p, want) in rows) { val off = HfRouter.route(p)?.tool; val top = HfPrefilter.pick(p, 12, off).map { it.id }; if (want == "chat" || want in top) hit++ }
        val pct = hit * 100.0 / rows.size
        val worst = rows.map { HfPrefilter.pick(it.first, 12, HfRouter.route(it.first)?.tool) }.maxOf { HfBrain.schemaTokens(it, false) }
        val worstG = rows.map { HfPrefilter.pick(it.first, 12, HfRouter.route(it.first)?.tool) }.maxOf { HfBrain.schemaTokens(it, true) }
        val all = HfBrain.schemaTokens(HfTools.ALL, false)
        report("prefilter.txt", String.format("expected tool in top-12: %d/%d = %.1f%%\nworst schema tokens (OpenAI shape) %d, Gemini %d; all 135 tools would be %d\n", hit, rows.size, pct, worst, worstG, all))
        assertTrue("prefilter $pct", pct >= 95.0)
        assertTrue("schema budget $worst", worst < 2600)
        assertTrue(all > 8000)
    }

    // ------------------------------------------------------------------ provider formats (pure)
    @Test fun parsesEveryProviderShape() {
        val g = """{"candidates":[{"content":{"parts":[{"functionCall":{"name":"torch","args":{"on":true}}},{"functionCall":{"name":"timer","args":{"minutes":5}}}]}}]}"""
        val (gc, _) = HfBrain.parseGemini(g); assertEquals(listOf("torch", "timer"), gc.map { it.tool }); assertEquals("true", gc[0].args["on"]); assertEquals("5", gc[1].args["minutes"])
        val o = """{"choices":[{"message":{"role":"assistant","content":null,"tool_calls":[{"id":"c1","type":"function","function":{"name":"call","arguments":"{\"contact\":\"Mummy\"}"}}]},"finish_reason":"tool_calls"}]}"""
        val (oc, _) = HfBrain.parseOpenAi(o); assertEquals("call", oc[0].tool); assertEquals("Mummy", oc[0].args["contact"])
        // broken arguments string (missing brace) → JsonFix
        val o2 = """{"choices":[{"message":{"tool_calls":[{"function":{"name":"weather","arguments":"{\"city\":\"Delhi\""}}]}}]}"""
        assertEquals("Delhi", HfBrain.parseOpenAi(o2).first[0].args["city"])
        // a model that answers the tool call as JSON text in content
        val o3 = """{"choices":[{"message":{"content":"```json\n{\"tool\":\"news\",\"args\":{\"topic\":\"tech\"}}\n```"}}]}"""
        assertEquals("news", HfBrain.parseOpenAi(o3).first[0].tool)
        // JSON intent: steps with references, say
        val (jc, _) = HfBrain.parseJsonIntent("""Sure! {"steps":[{"tool":"youtube_search","args":{"query":"python"}},{"tool":"clipboard_copy","args":{"text":"{{s1.title}}"}}]}""")
        assertEquals(listOf("youtube_search", "clipboard_copy"), jc.map { it.tool })
        assertEquals("hello", HfBrain.parseJsonIntent("""{"say":"hello"}""").second)
        // validation: unknown tool dropped, ints coerced, refs count as present
        val ck = HfBrain.check(listOf(HfBrain.Call("nope", emptyMap()), HfBrain.Call("timer", mapOf("minutes" to "5 minute")), HfBrain.Call("clipboard_copy", mapOf("text" to "{{s1.title}}"))))
        assertEquals(listOf("timer", "clipboard_copy"), ck.calls.map { it.tool }); assertEquals("5", ck.calls[0].args["minutes"]); assertEquals(1, ck.problems.size)
        assertTrue(HfBrain.toolsUnsupported(FreeAi.Resp(400, """{"error":{"message":"tools is not supported for this model"}}""")))
        assertTrue(!HfBrain.toolsUnsupported(FreeAi.Resp(400, """{"error":{"message":"invalid api key"}}""")))
        // request bodies
        val tools = HfPrefilter.pick("torch on karo", 12, "torch")
        val gb = JSONObject(HfBrain.geminiBody("sys", "torch on karo", tools))
        assertEquals("torch", gb.getJSONArray("tools").getJSONObject(0).getJSONArray("functionDeclarations").getJSONObject(0).getString("name"))
        assertEquals("BOOLEAN", gb.getJSONArray("tools").getJSONObject(0).getJSONArray("functionDeclarations").getJSONObject(0).getJSONObject("parameters").getJSONObject("properties").getJSONObject("on").getString("type"))
        val ob = JSONObject(HfBrain.openAiBody("m", "sys", "torch on karo", tools))
        assertEquals("function", ob.getJSONArray("tools").getJSONObject(0).getString("type")); assertEquals("auto", ob.getString("tool_choice"))
        val js = HfBrain.jsonSystem(Persona.JARVIS, null, tools); assertTrue(js.contains("- torch(on)")); assertTrue(js.contains("{\"steps\""))
    }

    // ------------------------------------------------------------------ chains
    @Test fun offlineChainPassesData() {
        val plan = HfChain.offlinePlan("YouTube pe python tutorial dhundo, title copy karo, phir ISHA se uska app banao") { HfRouter.route(it) }
        assertNotNull(plan); plan!!
        assertEquals(listOf("youtube_search", "clipboard_copy", "app_build"), plan.map { it.tool })
        assertEquals("{{s1.title}}", plan[1].args["text"])
        assertTrue(plan[2].args["request"]!!.contains("{{s2.title}}"))
        val r1 = HfResults.R("youtube_search", "list", mapOf("title" to "Python in 1 hour", "url" to "https://youtu.be/x"))
        val r2 = HfResults.R("clipboard_copy", "Python in 1 hour", mapOf("title" to "Python in 1 hour", "text" to "Python in 1 hour"))
        assertEquals("Python in 1 hour", HfChain.resolve(plan[1].args, mapOf("s1" to r1), r1)["text"])
        assertTrue(HfChain.resolve(plan[2].args, mapOf("s1" to r1, "s2" to r2), r2)["request"]!!.contains("Python in 1 hour"))
        // a plain two-command sentence stays with the old chain runner (no data passing → null)
        assertNull(HfChain.offlinePlan("instagram kholo aur screenshot lo") { HfRouter.route(it) })
        // "notes aur timer wala app" is ONE app, not a chain
        assertNull(HfChain.offlinePlan("bina AI ke notes aur timer wala app banao") { HfRouter.route(it) })
    }

    // ------------------------------------------------------------------ policy
    @Test fun riskAndLockRules() {
        val call = HfTools.byId("call")!!; val torch = HfTools.byId("torch")!!; val wa = HfTools.byId("wa_message")!!; val weather = HfTools.byId("weather")!!
        // v1.53: the old ask-first rules are now the "Har baar" permission mode (default "Kam" calls/messages saved contacts straight away — V153Test)
        RiskPolicy.useStore(RiskPolicy.MemStore(RiskPolicy.Mode.HAR_BAAR.name))
        try {
        assertEquals(HfPolicy.Verdict.CONFIRM, HfPolicy.verdict(call, mapOf("contact" to "Mummy"), HfPolicy.Ctx()))
        assertEquals(HfPolicy.Verdict.RUN, HfPolicy.verdict(torch, emptyMap(), HfPolicy.Ctx(locked = true)))
        assertEquals(HfPolicy.Verdict.RUN, HfPolicy.verdict(weather, emptyMap(), HfPolicy.Ctx(locked = true)))
        assertEquals(HfPolicy.Verdict.UNLOCK_FIRST, HfPolicy.verdict(wa, mapOf("contact" to "Rahul", "text" to "hi"), HfPolicy.Ctx(locked = true)))
        assertEquals(HfPolicy.Verdict.CONFIRM, HfPolicy.verdict(wa, mapOf("contact" to "Rahul", "text" to "hi"), HfPolicy.Ctx(locked = true, lockScreenOn = false)))
        assertEquals(HfPolicy.Verdict.REFUSE, HfPolicy.verdict(HfTools.byId("browser_agent")!!, mapOf("task" to "flipkart pe phone order kar do aur payment kar do"), HfPolicy.Ctx()))
        assertEquals(HfPolicy.Verdict.REFUSE, HfPolicy.verdict(HfTools.byId("type_text")!!, mapOf("text" to "mera password daal"), HfPolicy.Ctx()))
        assertEquals(HfPolicy.Verdict.REFUSE, HfPolicy.verdict(HfTools.byId("camera_look")!!, emptyMap(), HfPolicy.Ctx(source = "telegram")))
        for (y in listOf("haan", "Haan bhej do", "ha", "yes", "theek hai", "हाँ")) assertEquals(y, true, HfPolicy.answer(y))
        for (n in listOf("nahi", "na", "mat karo", "cancel", "ruko", "नहीं")) assertEquals(n, false, HfPolicy.answer(n))
        assertNull(HfPolicy.answer("aaj mausam kaisa hai"))
        } finally { RiskPolicy.useStore(RiskPolicy.MemStore()) }
        // every outward/irreversible tool asks first
        for (id in listOf("call", "wa_message", "wa_call", "share_text", "post_schedule", "memory_forget", "drive_save", "mail_compose", "site_publish", "autopilot", "app_lock", "remote", "telegram"))
            assertEquals(id, HfTools.Risk.CONFIRM, HfTools.byId(id)!!.risk)
        val s = HfPolicy.chainSummary(listOf(HfTools.byId("youtube_search")!!, HfTools.byId("wa_message")!!))
        assertTrue(s, s.startsWith("2 kaam") && s.contains("Doosre mein") && s.endsWith("Chalu karun?"))
    }

    // ------------------------------------------------------------------ reminders time parser
    private fun at(y: Int, mo: Int, d: Int, h: Int, mi: Int) = Calendar.getInstance().apply { set(y, mo - 1, d, h, mi, 0); set(Calendar.MILLISECOND, 0) }.timeInMillis
    private fun hm(ms: Long) = Calendar.getInstance().apply { timeInMillis = ms }.let { "${it.get(Calendar.DAY_OF_MONTH)} ${it.get(Calendar.HOUR_OF_DAY)}:${it.get(Calendar.MINUTE)}" }
    @Test fun hinglishTimes() {
        val now = at(2026, 10, 31, 15, 10)   // Sat 3:10 PM
        assertEquals("31 18:0", hm(HfWhen.parse("6 baje yaad dilana mummy ko call karna hai", now)!!.at))
        assertEquals("1 6:0", hm(HfWhen.parse("subah 6 baje", now)!!.at))
        assertEquals("1 8:0", hm(HfWhen.parse("kal subah 8 baje doctor", now)!!.at))
        assertEquals("31 15:20", hm(HfWhen.parse("10 minute baad yaad dila chai", now)!!.at))
        assertEquals("31 17:10", hm(HfWhen.parse("do ghante baad", now)!!.at))
        assertEquals("31 18:30", hm(HfWhen.parse("shaam saade 6 baje", now)!!.at))
        assertEquals("31 20:45", hm(HfWhen.parse("raat paune 9 baje", now)!!.at))
        assertEquals("31 19:30", hm(HfWhen.parse("remind me at 7:30 pm to call mom", now)!!.at))
        assertEquals("31 15:40", hm(HfWhen.parse("remind me in 30 minutes to check the oven", now)!!.at))
        assertEquals("31 18:0", hm(HfWhen.parse("६ बजे याद दिलाना".replace("६", "6"), now)!!.at))
        assertEquals("daily", HfWhen.parse("har roz raat 10 baje dawai", now)!!.repeat)
        assertNull(HfWhen.parse("yaad dilana", now))
        assertEquals("mummy ko call karna hai", HfWhen.what("6 baje yaad dilana mummy ko call karna hai"))
        assertEquals("chai band karni hai", HfWhen.what("mujhe 10 minute baad yaad dila chai band karni hai"))
        assertEquals("doctor ke paas jaana hai", HfWhen.what("kal subah 8 baje doctor ke paas jaana hai yaad dilana"))
        assertEquals("call mom", HfWhen.what("remind me at 7:30 pm to call mom"))
        assertEquals("kal subah 8 baje", HfWhen.spoken(at(2026, 11, 1, 8, 0), now))
    }

    @Test fun readinessScore() {
        val c = listOf(HfReady.Check("a", "a", true, "", ""), HfReady.Check("b", "b", false, "", ""), HfReady.Check("c", "c", true, "", ""))
        assertEquals(67, HfReady.score(c)); assertEquals(0, HfReady.score(emptyList())); assertEquals(100, HfReady.score(c.map { it.copy(ok = true) }))
    }
}
