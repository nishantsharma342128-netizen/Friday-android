package com.nishant.jarvis

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayInputStream
import java.io.File
import java.util.zip.ZipInputStream

/** v1.30 Part 2 — EDITH Code Studio: languages, templates, EDITH reply format, runners (Judge0 CE / Wandbox), hints. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class V130CodeTest {
    @Test fun detectsLanguages() {
        val m = mapOf("python mein quiz game likh" to "python", "C++ mein calculator program bana" to "cpp", "flask api bana" to "flask", "fastapi backend" to "flask",
            "node express backend bana" to "node", "machine learning model bana pandas se" to "pyml", "java program likh" to "java", "javascript ka code" to "javascript",
            "react app bana" to "react", "sql query likh" to "sql", "rust mein program" to "rust", "golang program" to "go", "kotlin program likh" to "kotlin",
            "android app ka kotlin code" to "android", "c language mein program" to "c")
        m.forEach { (t, k) -> assertEquals(t, k, CodeLang.detect(t)) }
        assertNull(CodeLang.detect("aaj mausam kaisa hai")); assertNull(CodeLang.detect("website bana coaching ki"))
        assertEquals(15, CodeLang.ALL.size)
    }

    @Test fun templatesComplete() {
        CodeLang.ALL.forEach { l ->
            val p = CodeTemplates.newProject(l.id, "Test App", 1L)
            assertTrue(l.id, p.files.isNotEmpty()); assertTrue("${l.id} main ${l.main}", p.files.containsKey(l.main))
            p.files.keys.forEach { assertEquals("${l.id}: $it", it, CodeFiles.clean(it)) }
            assertFalse("${l.id} has unreplaced template", p.files.values.any { it.contains("\${'") })
            val names = ArrayList<String>(); ZipInputStream(ByteArrayInputStream(CodeFiles.zip(p))).use { z -> while (true) { names.add((z.nextEntry ?: break).name) } }
            assertTrue(names.all { it.startsWith("test-app/") }); assertTrue(names.any { it.endsWith("README.md") })
            assertEquals(p, CodeProject.parse(p.toJson()))
        }
        assertTrue(CodeTemplates.files("android").containsKey(".github/workflows/build.yml"))
        assertTrue(CodeTemplates.files("kotlin")["Main.kt"]!!.contains("\${i + 1}"))
    }

    @Test fun pathsAndTree() {
        assertNull(CodeFiles.clean("../etc/passwd")); assertEquals("abs.py", CodeFiles.clean("/abs.py")); assertNull(CodeFiles.clean("a.exe")); assertNull(CodeFiles.clean("x/./y.py"))
        assertEquals("src/main.rs", CodeFiles.clean("./src/main.rs")); assertEquals("requirements.txt", CodeFiles.clean("requirements.txt")); assertEquals("Dockerfile", CodeFiles.clean("Dockerfile"))
        val t = CodeFiles.tree(listOf("routes/notes.js", "server.js", "public/index.html", "package.json"))
        assertEquals(listOf("package.json", "public/", "index.html", "routes/", "notes.js", "server.js"), t.map { it.second })
        assertNull(t[1].third); assertEquals(1, t[2].first)
    }

    @Test fun highlightPerLanguage() {
        val py = "def f(x):\n    # comment if\n    return \"if\" + str(42)\n"
        val s = CodeLang.highlight("a.py", py)
        assertTrue(s.any { it.tok == Edith.Tok.KEYWORD && py.substring(it.start, it.end) == "def" })
        assertTrue(s.any { it.tok == Edith.Tok.COMMENT }); assertTrue(s.any { it.tok == Edith.Tok.NUMBER })
        assertFalse("keyword inside comment/string", s.any { it.tok == Edith.Tok.KEYWORD && py.substring(it.start, it.end) == "if" })
        assertTrue(CodeLang.highlight("q.sql", "SELECT name FROM t -- x").any { it.tok == Edith.Tok.KEYWORD })
        assertTrue(CodeLang.highlight("Main.java", "public class Main {}").isNotEmpty()); assertTrue(CodeLang.highlight("main.go", "func main() {}").isNotEmpty())
        assertTrue(CodeLang.highlight("main.cpp", "#include <x>\nint main(){}").any { it.tok == Edith.Tok.TAG })
        assertTrue(CodeLang.highlight("index.html", "<div class=\"a\">").any { it.tok == Edith.Tok.TAG })
    }

    @Test fun edithReplyFormat() {
        val reply = """Login page jod diya, aur style alag file mein.
=== FILE: pages/login.html ===
```html
<form id="login"><input name="email"></form>
```
=== END ===
=== FILE: ../hack.sh ===
rm -rf /
=== END ===
=== FILE: app.py ===
print("hi")
=== END ===
=== DELETE: old.py ===
"""
        val r = CodeGen.parse(reply)
        assertEquals(setOf("pages/login.html", "app.py"), r.files.keys); assertEquals(listOf("old.py"), r.deleted); assertEquals(listOf("../hack.sh"), r.rejected)
        assertFalse(r.files["pages/login.html"]!!.contains("```")); assertTrue(r.summary.startsWith("Login page"))
        val p0 = CodeProject("x", "X", "flask", mapOf("app.py" to "", "old.py" to "1"), listOf("old.py"), "old.py")
        val p1 = CodeGen.apply(p0, r, 5L)
        assertFalse(p1.files.containsKey("old.py")); assertEquals("pages/login.html", p1.active); assertEquals(5L, p1.updated); assertFalse("old.py" in p1.tabs)
        assertTrue(CodeGen.system(CodeLang.byId("pyml")).contains("Pyodide")); assertTrue(CodeGen.user(p1, "isme logout jod", "NameError: x").contains("NameError"))
    }

    @Test fun runnerBodiesAndParsing() {
        val py = CodeLang.byId("python")
        val b = CodeRunCore.judge0Body(py, "print('नमस्ते')", "")
        assertEquals(100, b.getInt("language_id")); assertEquals("print('नमस्ते')", String(java.util.Base64.getDecoder().decode(b.getString("source_code")), Charsets.UTF_8))
        assertTrue(CodeRunCore.JUDGE0.contains("base64_encoded=true"))
        // real Judge0 CE answers (box, 2026-10-30), base64 like the app asks
        val ok = CodeRunCore.parseJudge0("""{"stdout":"MS4gTmlzaGFudCDigJQgOTIK","time":"0.9","stderr":null,"compile_output":null,"message":null,"status":{"id":3,"description":"Accepted"}}""")
        assertTrue(ok.ok); assertEquals("1. Nishant — 92\n", ok.stdout); assertEquals("Judge0 CE", ok.service)
        val err = CodeRunCore.parseJudge0("""{"stdout":null,"stderr":"WmVyb0RpdmlzaW9uRXJyb3I6IGRpdmlzaW9uIGJ5IHplcm8K","compile_output":null,"message":"RXhpdGVkIHdpdGggZXJyb3Igc3RhdHVzIDE=","status":{"id":11,"description":"Runtime Error (NZEC)"}}""")
        assertFalse(err.ok); assertTrue(err.error.contains("ZeroDivisionError")); assertEquals("Zero se divide ho raha hai.", CodeRunCore.hint(err.error))
        val wb = CodeRunCore.parseWandbox("""{"status":"0","signal":"","compiler_output":"","compiler_error":"","program_output":"Numbers: 12 7 19 3 25 \nMax: 25\n","program_error":""}""")
        assertTrue(wb.ok); assertTrue(wb.stdout.contains("Max: 25"))
        val cpp = CodeTemplates.newProject("cpp", "C", 1L)
        assertEquals(listOf("wandbox", "judge0"), CodeRunCore.plan(cpp))                       // header file → Wandbox (multi-file) first
        val w = CodeRunCore.wandboxBody(cpp.lang, cpp.mainFile, cpp.files, ""); assertEquals("math_utils.h", w.getJSONArray("codes").getJSONObject(0).getString("file"))
        val java = CodeTemplates.newProject("java", "J", 1L)
        assertEquals(listOf("judge0", "wandbox"), CodeRunCore.plan(java))
        assertTrue(CodeRunCore.wandboxBody(java.lang, "Main.java", java.files, "").getString("code").contains("\nclass Main") || CodeRunCore.wandboxBody(java.lang, "Main.java", java.files, "").getString("code").startsWith("import java.util.*;\n\nclass Main"))
        assertEquals(listOf("judge0"), CodeRunCore.plan(CodeTemplates.newProject("kotlin", "K", 1L)))
        assertTrue(CodeRunCore.plan(CodeTemplates.newProject("html", "H", 1L)).isEmpty())
        val fl = CodeTemplates.newProject("flask", "F", 1L); val src = CodeRunCore.serverCheckSource(fl)
        assertTrue(src.contains("compile(src,f,'exec')") && src.contains("b64decode")); assertTrue(CodeRunCore.serverCheckSource(CodeTemplates.newProject("node", "N", 1L)).contains("new vm.Script"))
        listOf("IndentationError: x", "cannot find symbol", "error: expected ';' before", "undefined reference to `f'", "Segmentation fault", "no such table: x").forEach { assertNotNull(it, CodeRunCore.hint(it)) }
    }

    @Test fun runnerFallsBack() {
        val p0 = CodeRunner.post
        try {
            val calls = ArrayList<String>()
            CodeRunner.post = { u, _ -> calls.add(u); if (u.contains("judge0")) throw NetError(503, "down"); """{"status":"0","program_output":"5\n","program_error":"","compiler_error":""}""" }
            val r = CodeRunner.run(CodeTemplates.newProject("go", "G", 1L))
            assertTrue(r.ok); assertEquals("Wandbox", r.service); assertEquals(2, calls.size)
            CodeRunner.post = { _, _ -> throw NetError(0, "offline") }
            val off = CodeRunner.run(CodeTemplates.newProject("go", "G", 1L)); assertFalse(off.ok); assertTrue(off.stderr.contains("internet"))
        } finally { CodeRunner.post = p0 }
    }

    /** Live: every runnable template on the real free runners (JARVIS_LIVE=1). */
    @Test fun liveTemplatesRun() {
        assumeTrue(System.getenv("JARVIS_LIVE") == "1")
        val out = StringBuilder()
        CodeLang.ALL.filter { it.run == CodeLang.Run.ONLINE || it.run == CodeLang.Run.SERVER }.forEach { l ->
            val p = CodeTemplates.newProject(l.id, "Live", 1L)
            val r = CodeRunner.run(p)
            out.append("${l.id}: ${if (r.ok) "OK" else "FAIL"} via ${r.service} (${r.status}) → ${r.stdout.lines().take(3).joinToString(" | ")} ${r.error.take(120)}\n")
        }
        File("/home/user/tab/work/v130").takeIf { it.isDirectory }?.let { File(it, "runners_live.txt").writeText(out.toString()) }
        assertFalse(out.toString(), out.contains("FAIL"))
    }
}
