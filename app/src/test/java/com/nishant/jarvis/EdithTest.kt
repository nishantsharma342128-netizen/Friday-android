package com.nishant.jarvis

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** v1.13 EDITH: project model, reply parsing, file apply / patches, pipeline repair, PWA, ZIP, prompts, intents, server, store. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class EdithTest {
    private val html = "<!DOCTYPE html>\n<html>\n<head>\n<title>T</title>\n<link rel=\"stylesheet\" href=\"style.css\">\n</head>\n<body>\n<button id=\"b\" class=\"btn\">Hi</button>\n<script src=\"app.js\"></script>\n</body>\n</html>\n"
    private val css = ".btn {\n  background: #ff0000;\n  color: white;\n}\n"
    private val js = "document.getElementById('b').addEventListener('click', () => {\n  alert('hi');\n});\n"
    private fun reply(say: String = "Ho gaya!") = "<<<PLAN>>> index.html, style.css, app.js\n<<<SAY>>> $say\n<<<FILE index.html>>>\n$html<<<END>>>\n<<<FILE style.css>>>\n```css\n$css```\n<<<END>>>\n<<<FILE app.js>>>\n$js<<<END>>>\n"
    private fun proj() = Edith.Project("p1", "Test Site")

    @Test fun parseFullReply() {
        val r = Edith.parse(reply())
        assertEquals(listOf("index.html", "style.css", "app.js"), r.plan)
        assertEquals("Ho gaya!", r.say)
        assertEquals(setOf("index.html", "style.css", "app.js"), r.files.keys)
        assertEquals(css, r.files["style.css"])            // markdown fence inside a FILE block stripped
        assertTrue(r.files["index.html"]!!.trim().endsWith("</html>"))
        assertNull(r.truncated); assertNull(r.ask)
    }

    @Test fun parsePatchDeleteAskAndUnsafe() {
        val r = Edith.parse("<<<SAY>>> Blue kar diya\n<<<PATCH style.css>>>\n<<<<<<< SEARCH\n  background: #ff0000;\n=======\n  background: #2563eb;\n>>>>>>> REPLACE\n<<<END>>>\n<<<DELETE old.js>>>\n<<<FILE ../../etc/passwd.txt>>>\nx\n<<<END>>>\n<<<FILE img.png>>>\nx\n<<<END>>>")
        assertEquals(1, r.patches.size); assertEquals("  background: #ff0000;", r.patches[0].search)
        assertEquals(listOf("old.js"), r.deletes)
        assertEquals(2, r.rejected.size); assertTrue(r.files.isEmpty())
        val a = Edith.parse("<<<ASK>>> Kis cheez ki website chahiye — shop ya portfolio?")
        assertEquals("Kis cheez ki website chahiye — shop ya portfolio?", a.ask); assertFalse(a.hasWork)
    }

    @Test fun truncatedAndFallback() {
        val cut = Edith.parse("<<<SAY>>> x\n<<<FILE index.html>>>\n$html<<<END>>>\n<<<FILE app.js>>>\nfunction a() {\n  if (x) {\n")
        assertEquals("app.js", cut.truncated); assertTrue(cut.files.containsKey("index.html")); assertFalse(cut.files.containsKey("app.js"))
        val done = Edith.parse("<<<FILE index.html>>>\n$html")            // no END but obviously complete
        assertNull(done.truncated); assertTrue(done.files.containsKey("index.html"))
        val md = Edith.parse("Here you go!\n\n**index.html**\n```html\n$html```\n\n```css\n$css```\n```javascript\n$js```")
        assertEquals(setOf("index.html", "style.css", "app.js"), md.files.keys)
        assertTrue(Edith.balanced(js)); assertFalse(Edith.balanced("function(){ if(a){ "))
        assertEquals("index.html", Edith.cleanPath("./index.html")); assertNull(Edith.cleanPath("/etc/../x.js")); assertEquals("js/app.js", Edith.cleanPath("\"js/app.js\""))
    }

    @Test fun applyPatchesExactAndTolerant() {
        val files = mapOf("index.html" to html, "style.css" to css, "app.js" to js)
        val exact = Edith.applyPatch(css, "  background: #ff0000;", "  background: #2563eb;")
        assertEquals(css.replace("#ff0000", "#2563eb"), exact)
        val loose = Edith.applyPatch(css, ".btn {\n background:   #ff0000;", ".btn {\n  background: blue;")     // whitespace differs
        assertNotNull(loose); assertTrue(loose!!.contains("background: blue;")); assertTrue(loose.contains("color: white;"))
        assertNull(Edith.applyPatch(css, "nothing like this", "x"))
        val r = Edith.parse("<<<PATCH style.css>>>\n<<<<<<< SEARCH\n  background: #ff0000;\n=======\n  background: #2563eb;\n>>>>>>> REPLACE\n<<<END>>>\n<<<PATCH app.js>>>\n<<<<<<< SEARCH\nnot in file\n=======\ny\n>>>>>>> REPLACE\n<<<END>>>")
        val a = Edith.apply(files, r)
        assertEquals(listOf(Edith.Change("style.css", "edited")), a.changes)
        assertEquals(1, a.failedPatches.size); assertEquals("app.js", a.failedPatches[0].path)
        assertEquals(js, a.files["app.js"])
    }

    @Test fun versionsUndoRestore() {
        var p = Edith.commit(proj(), mapOf("style.css" to css, "index.html" to html), "first", 10)
        assertEquals(listOf("index.html", "style.css"), p.files.keys.toList())     // index.html first
        p = Edith.commit(p, p.files + ("style.css" to css.replace("#ff0000", "#00f")) + ("app.js" to js), "blue", 20)
        assertEquals(2, p.versions.size)
        assertEquals(listOf(Edith.Change("style.css", "edited"), Edith.Change("app.js", "added")), p.versions.last().changes)
        val u = Edith.undo(p, 30)!!
        assertEquals(mapOf("index.html" to html, "style.css" to css), u.files)
        assertEquals(3, u.versions.size); assertEquals(Edith.Change("app.js", "deleted"), u.versions.last().changes.last { it.path == "app.js" })
        val back = Edith.restore(u, 2, 40)!!
        assertEquals(p.files, back.files)
        assertNull(Edith.undo(Edith.commit(proj(), mapOf("index.html" to html), "x", 1), 2))
        var many = proj(); for (i in 1..40) many = Edith.commit(many, mapOf("index.html" to "<p>$i</p>"), "v$i", i.toLong())
        assertEquals(Edith.MAX_VERSIONS, many.versions.size); assertEquals(40, many.versions.last().n)
        assertEquals(1 to 1, Edith.lineStats(css, css.replace("#ff0000", "#00f")))
        assertEquals(3 to 0, Edith.lineStats(null, "a\nb\nc"))
    }

    @Test fun pipelineBuildEditRepair() {
        // build: clean reply → one call
        val calls = ArrayList<String>()
        val r = EdithPipeline.run(proj(), "ek todo app bana do", EdithPipeline.Mode.BUILD, now = 5) { p, s -> calls.add(s); assertTrue(p.contains("ek todo app bana do")); reply() to "m1" }
        assertEquals(listOf("build"), calls)
        assertEquals(3, r.project.files.size); assertEquals("android", r.project.kind)          // "app" → PWA + Android project note
        assertTrue(r.say.contains("APK compile nahi ho sakta"))
        // broken output → one automatic repair
        calls.clear()
        val r2 = EdithPipeline.run(proj(), "gym website", EdithPipeline.Mode.BUILD) { _, s -> calls.add(s); (if (s == "build") "Sorry, I cannot." else reply()) to "m" }
        assertEquals(listOf("build", "repair"), calls); assertTrue(r2.repaired); assertEquals("web", r2.project.kind)
        // edit with a patch that does not match → repair with full file
        calls.clear()
        val base = r2.project
        val bad = "<<<SAY>>> done\n<<<PATCH style.css>>>\n<<<<<<< SEARCH\n.nope {}\n=======\n.x {}\n>>>>>>> REPLACE\n<<<END>>>"
        val full = "<<<SAY>>> Button blue kar diya\n<<<FILE style.css>>>\n" + css.replace("#ff0000", "#2563eb") + "<<<END>>>"
        val r3 = EdithPipeline.run(base, "button blue kar do", EdithPipeline.Mode.EDIT) { p, s -> calls.add(s); if (s == "build") assertTrue(p.contains("<<<CURRENT style.css>>>")); (if (s == "build") bad else full) to "m" }
        assertEquals(listOf("build", "repair"), calls)
        assertEquals(listOf(Edith.Change("style.css", "edited")), r3.changes)
        assertEquals(base.files["index.html"], r3.project.files["index.html"])
        assertEquals("Button blue kar diya", r3.say)
        // a file cut off mid-way → ask for just that file
        calls.clear()
        val cut = "<<<SAY>>> ok\n<<<FILE index.html>>>\n$html<<<END>>>\n<<<FILE app.js>>>\nfunction a() {\n"
        val r4 = EdithPipeline.run(proj(), "site", EdithPipeline.Mode.BUILD) { p, s -> calls.add(s); (if (s == "build") cut else { assertTrue(p.contains("cut off in the middle of app.js")); "<<<FILE app.js>>>\n$js<<<END>>>" }) to "m" }
        assertEquals(js, r4.project.files["app.js"]); assertTrue(r4.repaired)
        // a clarifying question comes back as ask, nothing committed
        val r5 = EdithPipeline.run(proj(), "kuch bana do", EdithPipeline.Mode.BUILD) { _, _ -> "<<<ASK>>> Kis type ki website?" to "m" }
        assertEquals("Kis type ki website?", r5.ask); assertTrue(r5.project.versions.isEmpty())
        // twice broken → clear failure
        try { EdithPipeline.run(proj(), "x", EdithPipeline.Mode.BUILD) { _, _ -> "no code" to "m" }; throw AssertionError("should fail") } catch (e: EdithPipeline.Failed) { assertTrue(e.message!!.contains("adhoora")) }
        assertEquals(listOf("script.js"), EdithPipeline.missingRefs(mapOf("index.html" to "<script src=\"script.js\"></script><link href=\"style.css\">", "style.css" to "")))
    }

    @Test fun pwaInjection() {
        val p = Edith.commit(proj(), mapOf("index.html" to html, "style.css" to ":root{ --primary: #0ea5e9; }\n" + css, "app.js" to js), "x", 1)
        val out = Edith.injectPwa(p)
        assertTrue(out.keys.containsAll(listOf("manifest.json", "sw.js", "icon.svg")))
        val m = JSONObject(out["manifest.json"]!!)
        assertEquals("Test Site", m.getString("name")); assertEquals("standalone", m.getString("display")); assertEquals("#0ea5e9", m.getString("theme_color"))
        assertEquals(3, m.getJSONArray("icons").length())
        val h = out["index.html"]!!
        assertTrue(h.contains("<link rel=\"manifest\" href=\"manifest.json\">"))
        assertTrue(h.indexOf("manifest.json") < h.indexOf("</head>"))
        assertTrue(h.indexOf("serviceWorker") < h.lastIndexOf("</body>"))
        assertEquals(h, Edith.injectHtml(h, "#000"))                        // idempotent
        assertEquals(1, Regex("EDITH:PWA").findAll(Edith.injectPwa(p.copy(files = out))["index.html"]!!).count { it.value == "EDITH:PWA" }.coerceAtMost(1))
        assertTrue(out["sw.js"]!!.contains("'./style.css'") && out["sw.js"]!!.contains("'./icon-192.png'"))
        val bare = Edith.injectHtml("<h1>hi</h1>", "#123456")
        assertTrue(bare.contains("name=\"viewport\"") && bare.contains("manifest.json"))
        assertTrue(Edith.injectHtml(html, "#111", depth = 1).contains("href=\"../manifest.json\""))
    }

    @Test fun zipExportAndAndroidProject() {
        val p = Edith.commit(proj(), mapOf("index.html" to html, "style.css" to css, "app.js" to js), "x", 1)
        val names = Edith.unzipNames(Edith.zip(p, mapOf("icon-192.png" to byteArrayOf(1, 2), "../evil.png" to byteArrayOf(1), "release.jks" to byteArrayOf(9), "keystore.properties" to byteArrayOf(9))))
        assertEquals(listOf("test-site/index.html", "test-site/style.css", "test-site/app.js", "test-site/icon-192.png"), names)
        val ctx = RuntimeEnvironment.getApplication()
        val f = EdithStore.exportZip(ctx, p, android = false)
        val web = Edith.unzipNames(f.readBytes())
        assertTrue(web.containsAll(listOf("test-site/index.html", "test-site/manifest.json", "test-site/sw.js", "test-site/icon-512.png")))
        val a = Edith.unzipNames(EdithStore.exportZip(ctx, p, android = true).readBytes())
        val root = "test-site-android/"
        for (n in listOf("settings.gradle.kts", "app/build.gradle.kts", "app/src/main/AndroidManifest.xml", "app/src/main/java/com/phonetocode/testsite/MainActivity.kt",
                "app/src/main/assets/www/index.html", "app/src/main/assets/www/icon-192.png", ".github/workflows/build-apk.yml", "README.md")) assertTrue("missing $n in $a", a.contains(root + n))
        assertTrue(a.none { it.contains("jks") || it.contains("keystore") || it.endsWith("local.properties") || it.endsWith("sw.js") })
        val proj = EdithAndroid.project(p, Edith.injectPwa(p))
        assertTrue(proj.getValue("app/build.gradle.kts").contains("buildFeatures { compose = true }"))
        assertTrue(proj.getValue("app/src/main/java/com/phonetocode/testsite/MainActivity.kt").contains("WebViewAssetLoader"))
        assertEquals("com.phonetocode.app2048", EdithAndroid.pkgFor("2048!"))
    }

    @Test fun promptsAndNames() {
        val b = Edith.buildPrompt("ek todo app bana do", "Todo App", true)
        assertTrue(b.contains("ek todo app bana do") && b.contains("APP") && b.contains("exact format"))
        assertTrue(Edith.SYSTEM.contains("<<<FILE path/name.ext>>>") && Edith.SYSTEM.contains("<<<<<<< SEARCH") && Edith.SYSTEM.contains("Hinglish"))
        val p = Edith.commit(proj(), mapOf("index.html" to html, "style.css" to css, "app.js" to js, "big.js" to "x".repeat(200_000)), "x", 1)
        val e = Edith.editPrompt(p.copy(chat = listOf("you" to "gym website", "edith" to "bana di")), "button blue kar do")
        assertTrue(e.contains("<<<CURRENT style.css>>>") && e.contains("button blue kar do") && e.contains("Nishant: gym website"))
        assertTrue("huge file listed, not sent", e.contains("Other files not shown") && e.contains("big.js") && !e.contains("x".repeat(1000)))
        val f = Edith.fixErrorsPrompt(p, listOf("Uncaught TypeError: x is null (app.js:3)"))
        assertTrue(f.contains("Uncaught TypeError: x is null"))
        assertTrue(Edith.repairPrompt("ORIG", "no blocks", "junk").contains("COULD NOT BE USED: no blocks"))
        assertEquals("Todo App", Edith.nameFrom("ek todo app bana do"))
        assertEquals("Iron Temple Dehradun", Edith.nameFrom("mujhe ek gym ki website chahiye, naam Iron Temple Dehradun, dark theme"))
        assertTrue(Edith.wantsNativeApp("ek expense tracker app bana do")); assertFalse(Edith.wantsNativeApp("portfolio website bana do"))
        assertEquals("todo", EdithTemplates.match("todo app bana do")?.id); assertNull(EdithTemplates.match("ek bahut lambi request jisme bahut saare words hain todo ke"))
        assertEquals(8, EdithTemplates.ALL.size)
    }

    @Test fun hinglishErrors() {
        assertTrue(Edith.errorText(-1, null).contains("Gemini key"))
        val q = Edith.errorText(429, "Quota exceeded ... Generate content requests per day limit exceeded on Free Tier. Please retry in 18h15m40.77s.")
        assertTrue(q, q.contains("~18h 15m baad") && q.contains("flash-lite"))
        assertTrue(Edith.errorText(429, "quota").contains("1 minute baad"))
        assertTrue(Edith.errorText(503, null).contains("busy"))
        val pr = EdithGen.progressOf("<<<PLAN>>> index.html, style.css, app.js\n<<<SAY>>> x\n<<<FILE index.html>>>\n<html></html>\n<<<END>>>\n<<<FILE style.css>>>\nbody{", "m", "build")
        assertEquals(1, pr.filesDone); assertEquals(3, pr.filesTotal); assertEquals("style.css", pr.current)
    }

    @Test fun intentsAndWakeWord() {
        fun c(s: String) = CommandParser.parse(s)
        // v1.71: a need without a creation verb asks Haan/Nahi first (BuildIntent), it no longer opens the builder by itself
        assertFalse(c("mujhe ek gym ki website chahiye") is Cmd.Edith); assertEquals(BuildIntent.V.AMBIGUOUS, BuildIntent.classify("mujhe ek gym ki website chahiye"))
        assertEquals(Cmd.Edith("ek todo app bana do"), c("ek todo app bana do"))
        assertEquals(Cmd.Edith("ek todo app bana do"), c("ISHA ek todo app bana do"))
        assertEquals(Cmd.Persona(Persona.EDITH, null), c("hey edith"))
        assertTrue(c("make me a portfolio website") is Cmd.Edith)
        assertTrue(c("is type ki landing page bana do mere app ke liye") is Cmd.Edith)
        assertEquals(Cmd.Edith(null), c("edith kholo"))
        assertFalse(c("video edit karo") is Cmd.Edith)
        assertFalse(c("whatsapp kholo") is Cmd.Edith)
        assertFalse(c("ek sher ki image banao") is Cmd.Edith)
        assertFalse(c("3d car banao") is Cmd.Edith)
        assertFalse(c("youtube app kholo") is Cmd.Edith)
        assertEquals(Persona.EDITH, WakeWord.detectOne("hey edith website bana do")?.persona)
        assertEquals("website bana do", WakeWord.detectOne("edith website bana do")?.rest)
        assertEquals(Persona.EDITH, WakeWord.detectOne("एडिथ")?.persona)
        assertNull(WakeWord.detectOne("video edit karo"))
        assertNull(WakeWord.detectOne("is video ko edit kar do please abhi"))
        assertEquals(Persona.FRIDAY, WakeWord.detectOne("hey friday")?.persona)
        assertEquals(Persona.JARVIS, WakeWord.detectOne("jarvis torch on")?.persona)
    }

    @Test fun highlightAndSearch() {
        val spans = Edith.highlight("app.js", "const a = 'if x'; // let y\nfunction f() { return 2 }")
        assertTrue(spans.any { it.tok == Edith.Tok.KEYWORD })
        val str = spans.first { it.tok == Edith.Tok.STRING }
        assertTrue("no keyword inside the string", spans.none { it.tok == Edith.Tok.KEYWORD && it.start > str.start && it.start < str.end })
        assertTrue(Edith.highlight("index.html", html).any { it.tok == Edith.Tok.TAG })
        assertTrue(Edith.highlight("style.css", css).any { it.tok == Edith.Tok.PROP })
        assertEquals(2, Edith.search("Btn btn", "btn").size)
    }

    @Test fun storeRoundTripAndServer() {
        val ctx = RuntimeEnvironment.getApplication()
        Prefs.init(ctx)
        var p = EdithStore.create(ctx, "Gym Site")
        p = Edith.commit(p, mapOf("index.html" to html, "style.css" to css), "first", 5).copy(chat = listOf("you" to "gym", "edith" to "done"))
        p = Edith.commit(p, p.files + ("app.js" to js), "second", 6)
        EdithStore.save(ctx, p)
        val back = EdithStore.load(ctx, p.id)!!
        assertEquals(p.files, back.files); assertEquals(p.chat, back.chat); assertEquals(p.versions, back.versions)
        val dup = EdithStore.duplicate(ctx, back)
        assertEquals(2, EdithStore.all(ctx).size); assertEquals("Gym Site copy", dup.name)
        EdithStore.delete(ctx, dup.id); assertEquals(1, EdithStore.all(ctx).size)
        // server (pure + real socket)
        val site = EdithStore.webBundle(back)
        val (code, type, body) = EdithServer.respond("GET / HTTP/1.1", site)
        assertEquals("200 OK", code); assertTrue(type.startsWith("text/html")); assertTrue(String(body).contains("manifest.json"))
        assertEquals("200 OK", EdithServer.respond("GET /icon-192.png HTTP/1.1", site).first)
        assertEquals("404 Not Found", EdithServer.respond("GET /nope.js HTTP/1.1", site).first)
        assertEquals("403 Forbidden", EdithServer.respond("GET /../x HTTP/1.1", site).first)
        val port = EdithServer.start { site }
        val got = java.net.URL("http://127.0.0.1:$port/style.css").readText()
        assertEquals(css, got)
        EdithServer.stop()
        // icons are real PNGs
        val png = EdithStore.iconPng("Gym", "#7c3aed", 192)
        assertEquals(0x89.toByte(), png[0]); assertEquals('P'.code.toByte(), png[1])
        // Boss voices + address
        assertEquals(EdgeTts.Preset("en-US-AvaMultilingualNeural", 8, 10), EdgeTts.resolve("boss:ava"))
        assertEquals("+13%", EdgeTts.addPct("+5%", 8)); assertEquals("+8%", EdgeTts.addPct("+0%", 8))
        assertEquals("boss:emma", Prefs.edithVoice)
        Prefs.migrateV113(); assertEquals("boss:ava", Prefs.naturalVoice); assertTrue(Prefs.callBoss); assertEquals("Boss", Prefs.addressName)
        Prefs.naturalVoice = "hi-IN-MadhurNeural"; Prefs.migrateV113(); assertEquals("hi-IN-MadhurNeural", Prefs.naturalVoice)    // one-time only
    }
}
