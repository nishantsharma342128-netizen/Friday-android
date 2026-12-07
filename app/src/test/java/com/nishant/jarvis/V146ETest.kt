package com.nishant.jarvis

import android.app.NotificationManager
import android.content.Context
import android.os.Looper
import android.util.Base64
import org.json.JSONArray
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
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * v1.46 EDITH slice: headless App Builder by voice (template + AI mock + offline colour edit + AI edit with undo), notification
 * progress/actions, Python by voice (generated code really executed with the box's python3 behind a fake Judge0), website publish
 * pick/URL, gadget shop links + PDF build sheet, precise routing (no stolen commands), registry rows.
 * With FORGE_OUT set, the projects built through the voice path are written as .caproj for `codeassist assemble`.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class V146ETest {
    private val app: Context get() = RuntimeEnvironment.getApplication()
    private val out = System.getenv("FORGE_OUT")?.let { File(it).apply { mkdirs() } }
    private fun idle() = shadowOf(Looper.getMainLooper()).idle()
    private val calls = ArrayList<String>()

    /** Fake provider behind the REAL AiBrainRuntime router (OpenAI-style JSON), answering by what EDITH asks. */
    private inner class FakeAi(val answer: (system: String, user: String) -> String) : FreeAi.Http {
        override fun post(url: String, headers: Map<String, String>, body: String, timeoutMs: Int): FreeAi.Resp {
            val j = JSONObject(body); val m = j.getJSONArray("messages")
            val sys = m.getJSONObject(0).getString("content"); val user = m.getJSONObject(m.length() - 1).getString("content")
            val text = try { answer(sys, user) } catch (e: AssertionError) { return FreeAi.Resp(500, "{\"error\":{\"message\":\"${e.message?.take(80)}\"}}") }
            return FreeAi.Resp(200, JSONObject().put("id", "x").put("choices", JSONArray().put(JSONObject().put("index", 0).put("finish_reason", "stop")
                .put("message", JSONObject().put("role", "assistant").put("content", text)))).toString())
        }
        override fun get(url: String, headers: Map<String, String>, timeoutMs: Int) = FreeAi.Resp(404, "{}")
    }

    @Before fun setUp() {
        Prefs.init(app); Assistant.init(app); AppCtx.ctx = app; Prefs.apiKey = ""
        HandsFree.syncForTests = true; HandsFree.lockOverride = false; HfResults.clear()
        EdithVoice.inlineForTests = true; EdithVoice.running = false; EdithVoice.lastFinished = null; ForgeEngine.busy = false
        File(app.filesDir, "forge").deleteRecursively(); File(app.filesDir, "edith_export").deleteRecursively()
        for (sp in listOf("jarvis_v140", "jarvis_ai_brain", AiKeys.PREFS, "jarvis_v130", "designer")) app.getSharedPreferences(sp, Context.MODE_PRIVATE).edit().clear().commit()
        AiKeys.codec = object : AiKeys.Codec { override fun enc(plain: String) = "E:" + plain; override fun dec(blob: String) = blob.removePrefix("E:") }
        AiBrainRuntime.http = AiUrlHttp(); AiBrainRuntime.reset()
        shadowOf(app as android.app.Application).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
        calls.clear()
    }
    @After fun tearDown() { HandsFree.syncForTests = false; HandsFree.lockOverride = null; EdithVoice.inlineForTests = false; EdithCode.aiOverride = null; AiBrainRuntime.http = AiUrlHttp(); AiBrainRuntime.reset(); EdithPublish.startOverride = null }

    private fun withKey(answer: (String, String) -> String) {
        AiKeys.set(app, "groq", "gsk_" + "k".repeat(40)); AiBrainRuntime.http = FakeAi(answer); AiBrainRuntime.reset()
        assertTrue(ForgeEngine.hasKey())
    }
    /** Waits for the background ForgeEngine thread + the main-looper done() → EdithVoice's final result. */
    private fun awaitFinished(prev: HfResults.R? = null, secs: Long = 60): HfResults.R {
        val end = System.nanoTime() + TimeUnit.SECONDS.toNanos(secs)
        while (System.nanoTime() < end) { idle(); val r = EdithVoice.lastFinished; if (r != null && r !== prev && !EdithVoice.running) return r; Thread.sleep(40) }
        throw AssertionError("JARVIS did not finish: calls=$calls")
    }
    /** Voice → the same path a spoken sentence takes: HfRouter.native (V146 slices first) → HandsFree.run → policy → exec. */
    private fun say(text: String): HfResults.R? {
        val r = HfRouter.native(HfText.strip(text), text) ?: return null
        val t = HfTools.byId(r.tool)!!
        var got: HfResults.R? = null
        HandsFree.run(app, t, r.args, text, done = { got = it }); idle()
        return got
    }
    private fun export(p: Forge.Project, file: String) { out?.let { File(it, "caproj").mkdirs(); File(it, "caproj/$file").writeBytes(Caproj.bytes(p, now = 1L)) } }
    private fun notifs() = shadowOf(app.getSystemService(NotificationManager::class.java)).allNotifications

    // ------------------------------------------------------------------ registry
    @Test fun registryRows() {
        val ids = HfTools.ALL.map { it.id }
        for (id in listOf("code_run", "design_buy", "design_pdf", "design_pdf_share", "app_build", "app_edit", "site_publish")) assertTrue(id, id in ids)
        assertEquals(ids.size, ids.toSet().size)
        fun t(id: String) = HfTools.byId(id)!!
        assertEquals(HfTools.Risk.SAFE, t("code_run").risk); assertEquals(HfTools.Risk.SAFE, t("design_buy").risk); assertEquals(HfTools.Risk.SAFE, t("design_pdf").risk)
        assertEquals(HfTools.Risk.CONFIRM, t("design_pdf_share").risk); assertEquals(HfTools.Risk.CONFIRM, t("site_publish").risk)
        assertEquals(HfTools.Mode.HEADLESS, t("app_build").mode); assertEquals(HfTools.Mode.HEADLESS, t("app_edit").mode)
        assertEquals("n:e_app_build", t("app_build").exec); assertEquals(listOf("request", "stack", "palette", "ui_style"), t("app_build").params.map { it.name })
        for (tool in V146E.TOOLS + V146E.OVERRIDES) {
            assertTrue(tool.id, tool.keys.size >= 2 && tool.examples.size >= 2)
            assertTrue(tool.exec.substringAfter(':') in V146.NATIVES)
        }
        // every native name of the slice is handled (never "abhi nahi")
        File(app.filesDir, "forge").deleteRecursively()
        for (n in listOf("e_app_edit", "e_design_buy", "e_site_publish")) assertNotNull(n, V146E.native(app, n, emptyMap(), "x"))
        assertNull(V146E.native(app, "not_mine", emptyMap(), "x"))
    }

    // ------------------------------------------------------------------ routing: precise
    @Test fun routesEdithAndStealsNothing() {
        fun tool(s: String) = V146E.route(HfText.strip(s), s)?.tool
        // no app project yet
        assertEquals("app_build", tool("ek todo app banao"))
        assertEquals("app_build", tool("jarvis kotlin mein ek expense tracker app bana do"))
        assertEquals("app_build", tool("mujhe ek quiz app chahiye"))
        assertEquals("code_run", tool("python mein 1 se 10 tak table print karo"))
        assertEquals("code_run", tool("ye python code chalao"))
        assertEquals("code_run", tool("ye code chalao"))
        assertEquals("code_run", tool("python mein 5 ka factorial nikal ke output batao"))
        assertEquals("site_publish", tool("last site publish karo"))
        assertEquals("site_publish", tool("meri website live karo"))
        assertEquals("design_buy", tool("is gadget ke parts kahan milenge"))
        assertEquals("design_buy", tool("robot ke parts kahan se kharide"))
        assertEquals("design_pdf", tool("build sheet PDF bana"))
        assertEquals("design_pdf", tool("is robot ki pdf bana do"))
        assertEquals("design_pdf_share", tool("build sheet whatsapp pe share karo"))
        // must stay with their old owners
        for (s in listOf("website banao portfolio ki", "code studio kholo", "python mein calculator ka code likho", "phone ke parts kahan milenge", "youtube video publish karo",
                "torch on karo", "wallpaper badlo", "dark mode on karo", "button ka color blue karo", "login screen add karo", "volume badha do", "app mixer se notes app banao",
                "whatsapp kholo", "instagram reel post karo", "pdf se baat", "downloads ki last pdf se poocho", "isme dark mode add karo", "mere apps dikhao", "app ka ui sudhaaro",
                "aaj ka mausam", "python kya hai", "news sunao"))
            assertNull(s, tool(s))
        // an app worked on in the last hour → the short edits are app edits
        val tp = ForgeStore.templates(app).first { it.id == "todo" }
        ForgeStore.save(app, ForgeEngine.fromTemplate(app, tp)); ForgeStore.setCurrent(app, ForgeStore.current(app)!!.id)
        assertEquals("app_edit", tool("isme dark mode add karo"))
        assertEquals("app_edit", tool("button ka color blue karo"))
        assertEquals("app_edit", tool("login screen add karo"))
        assertEquals("app_edit", tool("is app mein ek settings screen daalo"))
        for (s in listOf("dark mode on karo", "torch on karo", "phone ka wallpaper badlo", "jarvis ka color blue karo", "app ka ui sudhaaro", "volume badha do")) assertNull(s, tool(s))
    }

    // ------------------------------------------------------------------ pure parts
    @Test fun stepsDiffColours() {
        assertEquals(EdithSteps.PLAN, EdithSteps.stepOf("Design bana rahi hoon (files + ids, Kotlin + XML)…"))
        assertEquals(EdithSteps.CODE, EdithSteps.stepOf("JARVIS likh rahi hai 2/4: MainActivity.kt"))
        assertEquals(EdithSteps.CHECK, EdithSteps.stepOf("JARVIS apna code khud check kar rahi hai (self-review)…"))
        assertEquals(EdithSteps.CHECK, EdithSteps.stepOf("JARVIS galti theek kar rahi hai (round 1/2, 3 cheez)…"))
        assertEquals(EdithSteps.FILES, EdithSteps.stepOf("MainActivity.kt poori dobara likh rahi hoon…"))
        assertEquals("▰▰▱▱▱ Code (2/5)", EdithSteps.bar(EdithSteps.CODE))
        val d = EdithSteps.diff(mapOf("a/MainActivity.java" to "1", "res/strings.xml" to "x", "old.xml" to "o"), mapOf("a/MainActivity.java" to "2", "res/strings.xml" to "x", "a/LoginActivity.java" to "n"))
        assertEquals(listOf("a/MainActivity.java"), d.changed); assertEquals(listOf("a/LoginActivity.java"), d.added); assertEquals(listOf("old.xml"), d.removed)
        assertEquals("1 file badli: MainActivity.java · 1 nayi: LoginActivity.java · 1 hatayi: old.xml", EdithSteps.summary(d))
        assertEquals("#2563EB", EdithSteps.colorOnly("button ka color blue karo"))
        assertEquals("#DC2626", EdithSteps.colorOnly("app ka rang laal kar do"))
        assertEquals("#16A34A", EdithSteps.colorOnly("theme hara karo"))
        assertEquals("#FF5722", EdithSteps.colorOnly("button colour #ff5722 karo"))
        assertNull(EdithSteps.colorOnly("isme dark mode add karo")); assertNull(EdithSteps.colorOnly("login screen add karo")); assertNull(EdithSteps.colorOnly("button blue aur red dono"))
        assertNull(EdithSteps.colorOnly("ek blue button add karo"))
        assertEquals("sunset", EdithSteps.palette("todo app sunset colour mein", null)); assertEquals("mono", EdithSteps.palette("x", "dark")); assertEquals("glass", EdithSteps.uiStyle("glass style", null))
        assertEquals(AppStack.KOTLIN_XML, EdithSteps.stack("kotlin mein todo app", null)); assertEquals(AppStack.COMPOSE, EdithSteps.stack("x", "compose")); assertNull(EdithSteps.stack("todo app", "auto"))
    }

    // ------------------------------------------------------------------ App Builder by voice: no key → ready template, then offline colour edit + undo
    @Test fun voiceBuildTemplateThenColourEditNoKey() {
        val r = say("ek todo app banao")!!
        assertEquals("app_build", r.tool)
        val p = ForgeStore.current(app)!!
        assertTrue(p.name, p.name.contains("Todo")); assertEquals(AppStack.JAVA_XML, p.stack)
        assertTrue(r.text, r.text.contains("Build check ✅ 0 error")); assertEquals(p.name, r.data["project"])
        assertTrue(File(app.filesDir, "edith_export/${p.folder}.caproj").length() > 1000)
        val n = notifs().last()
        assertEquals(listOf("📤 CodeAssist mein kholo", "👁 Dekho"), n.actions.map { it.title.toString() })
        assertFalse(n.flags and android.app.Notification.FLAG_ONGOING_EVENT != 0)
        // "button ka color blue karo" — no AI key needed
        val e = say("button ka color blue karo")!!
        assertEquals("app_edit", e.tool)
        val p2 = ForgeStore.current(app)!!
        assertEquals("#2563EB", p2.accent); assertTrue(p2.files.getValue("app/src/main/res/values/forge_app.xml").contains("#2563EB"))
        assertTrue(e.data["files_changed"]!!.contains("forge_app.xml")); assertTrue(e.text, e.text.contains("file badli"))
        assertEquals(p.versions.size + 1, p2.versions.size)
        assertTrue(Forge.errors(ForgePro.allIssues(p2.files, p2.pkg, p2.stack)).isEmpty())
        // undo keeps working (the existing app_undo path)
        val u = Forge.undo(p2, 2L)!!; assertEquals(p.files, u.files)
        export(p2, "TodoVoiceBlue_Java.caproj")
        // AI edits without a key say so honestly and change nothing
        val k = say("isme dark mode add karo")!!
        assertTrue(k.text, k.text.contains("key")); assertEquals(p2.files, ForgeStore.current(app)!!.files)
    }

    // ------------------------------------------------------------------ "ek todo app banao" → "isme dark mode add karo" through the AI path (mock provider), undo
    @Test fun voiceBuildThenAiEditDarkMode() {
        say("ek todo app banao")
        val p = ForgeStore.current(app)!!
        val mainPath = p.files.keys.first { it.endsWith("MainActivity.java") }
        val stringsPath = p.files.keys.first { it.endsWith("res/values/strings.xml") }
        val newMain = p.files.getValue(mainPath)
            .replace("            @Override public void onClick(View v) { UiKit.toggleDark(MainActivity.this); }",
                "            @Override public void onClick(View v) {\n                UiKit.snack(MainActivity.this, getString(UiKit.isDark(MainActivity.this) ? R.string.dark_off : R.string.dark_on));\n                UiKit.toggleDark(MainActivity.this);\n            }")
            .replace("        updateCount();\n        UiKit.polish(this);", "        ((TextView) findViewById(R.id.theme)).setText(UiKit.isDark(this) ? \"☀️\" : \"🌙\");\n        updateCount();\n        UiKit.polish(this);")
        assertTrue(newMain != p.files.getValue(mainPath))
        val newStrings = p.files.getValue(stringsPath).replace("</resources>", "    <string name=\"dark_on\">Dark mode ON 🌙</string>\n    <string name=\"dark_off\">Light mode ☀️</string>\n</resources>")
        val reply = "<<<NAME>>> ${p.name}\n<<<PERMS>>> none\n<<<SAY>>> Dark mode ab ek tap pe: 🌙/☀️ button, aur ON/OFF ka message.\n<<<FILE ${Forge.shortPath(mainPath)}>>>\n$newMain\n<<<END>>>\n<<<FILE ${Forge.shortPath(stringsPath)}>>>\n$newStrings\n<<<END>>>\n"
        withKey { sys, user ->
            when {
                user.startsWith("You are reviewing") -> { calls.add("REVIEW"); "<<<OK>>>" }
                user.contains("Your files have problems JARVIS found") -> { calls.add("FIX:" + user.substringAfter("problems JARVIS found").take(300)); reply }
                user.contains("isme dark mode add karo") -> { calls.add("EDIT"); reply }
                else -> { calls.add("OTHER:" + sys.take(40)); "<<<OK>>>" }
            }
        }
        val started = say("isme dark mode add karo")!!
        assertEquals("started", started.data["status"])
        assertTrue(notifs().any { it.flags and android.app.Notification.FLAG_ONGOING_EVENT != 0 || it.extras.getCharSequence("android.text").toString().contains("▰") })
        val r = awaitFinished()
        val p2 = ForgeStore.current(app)!!
        assertTrue("calls $calls", calls.first() == "EDIT")
        assertTrue(p2.files.getValue(mainPath).contains("R.string.dark_on")); assertTrue(p2.files.getValue(stringsPath).contains("dark_on"))
        val changed = r.data["files_changed"]!!.split(",")
        assertTrue(changed.toString(), changed.any { it.endsWith("MainActivity.java") } && changed.any { it.endsWith("strings.xml") })
        assertTrue(r.text, r.text.contains("MainActivity.java") && r.text.contains("Build check ✅"))
        assertEquals("true", r.data["ok"])
        assertEquals(p.versions.size + 1, p2.versions.size)
        export(p2, "TodoVoiceDarkMode_Java.caproj")
        // "app ka pichla version wapas karo" = Forge.undo through ForgeHub (unchanged path)
        ForgeHub.handle(app, ForgeParser.Ask(ForgeParser.Kind.UNDO, "app undo karo"), "app undo karo")
        assertEquals(p.files, ForgeStore.current(app)!!.files)
        val fin = notifs().last()
        assertTrue(fin.actions.any { it.title.toString().contains("CodeAssist") })
    }

    // ------------------------------------------------------------------ full AI build (contract → chunks → review → repair) headless, Kotlin, with palette
    @Test fun voiceBuildAiKotlinWaterTracker() {
        withKey { sys, user ->
            when {
                sys.contains("Reply with JSON only") -> { calls.add("PLAN"); MockKt.CONTRACT }
                user.contains("Your files have problems JARVIS found") -> { calls.add("FIX"); MockKt.REPAIR }
                user.startsWith("You are reviewing") -> { calls.add("REVIEW"); "<<<OK>>>" }
                user.contains("ONLY these complete files: res/") -> { calls.add("RES"); MockKt.RES }
                user.contains("ONLY these complete files: kotlin/WaterStore.kt") -> { calls.add("STORE"); MockKt.STORE }
                user.contains("ONLY these complete files: kotlin/HistoryActivity.kt") -> { calls.add("HIST"); MockKt.HISTORY }
                user.contains("ONLY these complete files: kotlin/MainActivity.kt") -> { calls.add("MAIN"); MockKt.MAIN }
                else -> { calls.add("OTHER"); throw AssertionError("unexpected " + user.take(200)) }
            }
        }
        val started = V146E.native(app, "e_app_build", mapOf("request" to "paani peene ka tracker app banao history screen ke saath", "stack" to "kotlin", "palette" to "ocean", "ui_style" to "modern"), "x")!!
        assertEquals("kotlin", started.data["stack"])
        val r = awaitFinished()
        val p = ForgeStore.current(app)!!
        assertEquals(AppStack.KOTLIN_XML, p.stack); assertEquals("Water Tracker", p.name)
        assertTrue("calls $calls", calls.take(5) == listOf("PLAN", "RES", "STORE", "HIST", "MAIN"))
        assertTrue(r.text, r.text.contains("Build check ✅"))
        assertEquals(DesignKit.Choice("ocean", "modern"), DesignKit.choiceIn(p.files))
        assertTrue(p.files.getValue("app/src/main/AndroidManifest.xml").contains(".HistoryActivity"))
        val fin = notifs().last(); assertEquals(2, fin.actions.size)
        export(p, "WaterTrackerVoice_Kotlin.caproj")
    }

    // ------------------------------------------------------------------ Python by voice: generated code really runs (box python3 behind a fake Judge0)
    private fun python3(src: String): String {
        val pr = ProcessBuilder("python3", "-c", src).redirectErrorStream(true).start()
        val o = pr.inputStream.bufferedReader().readText(); pr.waitFor(20, TimeUnit.SECONDS); return o
    }
    private fun hasPython() = try { ProcessBuilder("python3", "--version").start().waitFor(5, TimeUnit.SECONDS) } catch (_: Exception) { false }
    private fun judge0Fake() { CodeRunner.post = { url, body ->
        assertTrue(url.contains("judge0")); assertEquals(100, body.getInt("language_id"))
        val src = String(Base64.decode(body.getString("source_code"), Base64.DEFAULT))
        val out = if (hasPython()) python3(src) else "(no python3)"
        JSONObject().put("stdout", Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)).put("status", JSONObject().put("id", 3).put("description", "Accepted")).put("time", "0.02").toString()
    } }

    @Test fun pythonByVoiceOffline() {
        assertNotNull(PyVoice.offline("python mein 1 se 10 tak table print karo"))
        assertNotNull(PyVoice.offline("7 ka table")); assertNotNull(PyVoice.offline("das ka pahada")); assertNotNull(PyVoice.offline("fibonacci 12"))
        assertNotNull(PyVoice.offline("1 se 50 tak prime numbers")); assertNotNull(PyVoice.offline("5 ka factorial")); assertNotNull(PyVoice.offline("1 se 100 tak ka sum"))
        assertNull(PyVoice.offline("python mein ek snake game banao"))
        assertTrue(PyVoice.looksPython("for i in range(3):\n    print(i)")); assertFalse(PyVoice.looksPython("aaj mausam kaisa hai")); assertFalse(PyVoice.looksPython("#include <stdio.h>\nint main(){}"))
        assertEquals("print(1)\n", PyVoice.extractCode("Ye lo:\n```python\nprint(1)\n```\nbas"))
        judge0Fake()
        val r = say("python mein 1 se 10 tak table print karo")!!
        assertEquals("code_run", r.tool)
        if (hasPython()) {
            val outp = r.data["stdout"]!!.lines()
            assertEquals(10, outp.size); assertTrue(outp[0].startsWith("1 x 1 = 1 | 1 x 2 = 2")); assertTrue(outp[9].endsWith("10 x 10 = 100"))
            assertTrue(r.text, r.text.contains("▶ Output"))
            for ((ask, want) in listOf("5 ka factorial python mein chalao" to "5! = 120", "python mein 1 se 100 tak ka sum print karo" to "5050", "python mein 1 se 20 tak prime numbers print karo" to "[2, 3, 5, 7, 11, 13, 17, 19]", "python mein fibonacci 8 print karo" to "13"))
                assertTrue(ask, say(ask)!!.data["stdout"]!!.contains(want))
        }
        // saved as a Code Studio project
        assertEquals("python", CodeStore.last(app)!!.kind)
        // spoken: first lines only
        assertTrue(PyVoice.spoken((1..9).joinToString("\n")).contains("Aur 6 line"))
    }

    @Test fun pythonByVoiceClipboardAndAi() {
        judge0Fake()
        (app.getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager).setPrimaryClip(android.content.ClipData.newPlainText("c", "nums = [3, 1, 2]\nprint(sorted(nums))\nprint(sum(nums))"))
        val r = say("ye python code chalao")!!
        assertTrue(r.text, r.text.contains("clipboard ka code"))
        if (hasPython()) assertEquals("[1, 2, 3]\n6", r.data["stdout"])
        // anything else: the AI writes it (mocked), then it runs
        EdithCode.aiOverride = { ask -> assertTrue(ask.contains("palindrome")); "```python\nw = 'madam'\nprint(w, 'palindrome hai' if w == w[::-1] else 'nahi hai')\n```" }
        val a = say("python mein palindrome check karke print karo")!!
        assertTrue(a.text, a.text.contains("AI"))
        if (hasPython()) assertEquals("madam palindrome hai", a.data["stdout"])
        // input() → Code Studio opens pre-filled (honest)
        EdithCode.aiOverride = { "```python\nn = int(input())\nprint(n * 2)\n```" }
        assertTrue(say("python mein number double karke print karo")!!.text.contains("input()"))
        // no key, no recipe → honest + Code Studio
        EdithCode.aiOverride = null
        assertTrue(say("python mein snake game chalao")!!.text.contains("AI key"))
    }

    // ------------------------------------------------------------------ website publish
    @Test fun publishLastSite() {
        val now = System.currentTimeMillis()
        val a = SitePick.Site("Old", mapOf("index.html" to "<h1>a</h1>"), "edith:a", now - 5000)
        val b = SitePick.Site("BolCut", mapOf("index.html" to "<h1>b</h1>"), "code:b", now - 1000)
        assertEquals(b, SitePick.newest(listOf(a, null, b)))
        val recs = listOf(SitePick.Pub("code:b", "BolCut", "https://bolcut-7.netlify.app/", now - 500, false))
        assertEquals("https://bolcut-7.netlify.app/", SitePick.liveFor(b, recs)!!.url)
        assertNull(SitePick.liveFor(b.copy(updated = now), recs))
        assertEquals("bolcut-7 dot netlify dot app", SitePick.spokenUrl("https://bolcut-7.netlify.app/"))
        // through the tool: newest Code Studio site → publish flow started → record lands → URL spoken + copied
        val site = CodeTemplates.newProject("html", "BolCut", now).let { it.copy(updated = now) }
        CodeStore.save(app, site)
        var startedWith: SitePick.Site? = null
        EdithPublish.startOverride = { _, s -> startedWith = s }; EdithPublish.pollMs = 30L
        val t = HfTools.byId("site_publish")!!
        assertEquals(HfTools.Risk.CONFIRM, t.risk)
        val r = HandsFree.exec(app, t, emptyMap(), "last site publish karo")!!
        assertEquals("started", r.data["status"]); assertEquals("code:" + site.id, startedWith!!.ref)
        SitePublish.record(app, "code:" + site.id, site.name, SitePublish.Status("https://bolcut-voice.netlify.app/", false, ""))
        val end = System.currentTimeMillis() + 5000
        while (System.currentTimeMillis() < end && HfResults.last()?.data?.get("url") == null) { Thread.sleep(30); idle() }
        assertEquals("https://bolcut-voice.netlify.app/", HfResults.last()!!.data["url"])
        idle()
        assertEquals("https://bolcut-voice.netlify.app/", (app.getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager).primaryClip!!.getItemAt(0).text.toString())
        // second time, unchanged → no re-upload, just the link
        startedWith = null
        val again = HandsFree.exec(app, t, emptyMap(), "last site publish karo")!!
        assertNull(startedWith); assertTrue(again.text, again.text.contains("pehle se live"))
    }

    // ------------------------------------------------------------------ gadget: shop links + PDF build sheet
    @Test fun gadgetShopAndBuildSheet() {
        DesignStore.save(app, DesignTemplates.build("line"))
        val d = DesignStore.current(app)!!
        for (p in GadgetShop.buyable(d)) {
            val l = GadgetShop.links(p)
            assertEquals(listOf("Robu.in", "Amazon.in", "Flipkart"), l.map { it.shop })
            assertTrue(l[0].url.startsWith("https://robu.in/?s=")); assertTrue(l[1].url.startsWith("https://www.amazon.in/s?k=")); assertTrue(l[2].url.startsWith("https://www.flipkart.com/search?q="))
            assertFalse(l[2].url.contains(" "))
        }
        val r = say("is gadget ke parts kahan milenge")!!
        assertEquals("design_buy", r.tool); assertTrue(r.text.contains("flipkart.com/search")); assertTrue(r.text.contains(DesignText.rupees(d.totalMin)))
        val s = say("build sheet PDF bana")!!
        assertEquals("design_pdf", s.tool)
        val f = File(s.data["file"]!!)
        assertTrue(f.length() > 2000)
        assertEquals("%PDF", f.readBytes().copyOfRange(0, 4).toString(Charsets.US_ASCII))
        assertTrue(s.data["pages"]!!.toInt() >= 2)
        val blocks = BuildSheet.blocks(d)
        assertEquals(d.parts.size, blocks.count { it.kind == "row" })
        assertTrue(blocks.any { it.kind == "mono" && it.text.contains("void setup") })
        assertEquals(HfTools.Risk.CONFIRM, HfTools.byId("design_pdf_share")!!.risk)
    }
}
