package com.nishant.jarvis

import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * v1.30 EDITH Code Studio — every language (pure core, unit-tested in V130CodeTest).
 * A project = kind (language/template) + files. How "Run" works per kind ([CodeLang.Run]):
 *   WEB      → offline live preview in the app's WebView (HTML/CSS/JS; React from its CDN = needs internet once)
 *   ONLINE   → free keyless online runner: Judge0 CE (ce.judge0.com) first, Wandbox (wandbox.org) as fallback — both answered from the build box on 2026-10-30
 *   PYODIDE  → Python AI/ML (pandas, numpy, scikit-learn, matplotlib) runs INSIDE the phone's WebView via Pyodide (downloaded from its CDN the first time)
 *   SERVER   → backend (Express / Flask / FastAPI): code check online + "free mein live kaise karo" steps (a server can't listen on a free runner)
 *   ANDROID  → export ZIP → GitHub Actions builds the APK (steps in README)
 */
object CodeLang {
    enum class Run { WEB, ONLINE, PYODIDE, SERVER, ANDROID }
    data class Lang(val id: String, val label: String, val emoji: String, val run: Run, val main: String, val judge0: Int, val wandbox: String, val hint: String)

    val ALL = listOf(
        Lang("html", "HTML/CSS/JS website", "🌐", Run.WEB, "index.html", 0, "", "Website: index.html + style.css + script.js"),
        Lang("react", "React (CDN, no build)", "⚛️", Run.WEB, "index.html", 0, "", "React 18 UMD + Babel standalone from CDN, components in .jsx files loaded with <script type=\"text/babel\" src=…>"),
        Lang("python", "Python", "🐍", Run.ONLINE, "main.py", 100, "cpython-3.14.0", "Python 3 script (standard library only — online runner has no pip)"),
        Lang("pyml", "Python AI/ML notebook", "🧠", Run.PYODIDE, "notebook.py", 0, "", "Notebook-style Python with # %% cells; pandas, numpy, scikit-learn, matplotlib (Pyodide). No PyTorch on phone."),
        Lang("flask", "Python Flask / FastAPI backend", "🧪", Run.SERVER, "app.py", 100, "cpython-3.14.0", "Flask (or FastAPI) REST API + requirements.txt + templates"),
        Lang("node", "Node.js / Express backend", "🟩", Run.SERVER, "server.js", 102, "nodejs-20.17.0", "Express REST API + package.json"),
        Lang("javascript", "JavaScript (Node)", "📜", Run.ONLINE, "main.js", 102, "nodejs-20.17.0", "Plain Node.js script"),
        Lang("c", "C", "🔧", Run.ONLINE, "main.c", 103, "gcc-13.2.0-c", "C (gcc), single program with main()"),
        Lang("cpp", "C++", "➕", Run.ONLINE, "main.cpp", 105, "gcc-13.2.0", "C++17 (g++), main() in main.cpp"),
        Lang("java", "Java", "☕", Run.ONLINE, "Main.java", 91, "openjdk-jdk-22+36", "Java 17+, public class Main with main()"),
        Lang("kotlin", "Kotlin (console)", "🟪", Run.ONLINE, "Main.kt", 111, "", "Kotlin 2 console program, fun main()"),
        Lang("android", "Android app (Kotlin)", "🤖", Run.ANDROID, "app/src/main/java/com/example/app/MainActivity.kt", 0, "", "Android Studio project (Kotlin, Views) + GitHub Actions APK build"),
        Lang("go", "Go", "🐹", Run.ONLINE, "main.go", 107, "go-1.23.2", "Go, package main"),
        Lang("rust", "Rust", "🦀", Run.ONLINE, "main.rs", 108, "rust-1.82.0", "Rust 2021, fn main()"),
        Lang("sql", "SQL (SQLite)", "🗄️", Run.ONLINE, "queries.sql", 82, "sqlite-3.46.1", "SQLite: CREATE TABLE + INSERT + SELECT in one file")
    )
    fun byId(id: String) = ALL.firstOrNull { it.id == id } ?: ALL[0]

    /** "python mein calculator likh", "C++ program", "flask api bana", "react app" → kind (null = not a code-language ask). */
    fun detect(t0: String): String? {
        val t = " " + t0.lowercase(Locale.ROOT) + " "
        return when {
            Regex("\\b(?:pandas|numpy|scikit|sklearn|pytorch|torch|tensorflow|keras|machine learning|ml model|ai/ml|ai ml|data science|dataset|regression|classification|neural|jupyter|notebook)\\b").containsMatchIn(t) -> "pyml"
            Regex("\\b(?:flask|fastapi|django)\\b").containsMatchIn(t) -> "flask"
            Regex("\\b(?:express|node ?js backend|node backend|nodejs api|node api|rest api|backend|api server|server bana)\\b").containsMatchIn(t) -> "node"
            Regex("\\breact\\b").containsMatchIn(t) -> "react"
            Regex("\\b(?:android app|android ka app|apk|kotlin android|android studio)\\b").containsMatchIn(t) -> "android"
            Regex("\\bkotlin\\b").containsMatchIn(t) -> "kotlin"
            Regex("c\\+\\+|\\bcpp\\b|\\bc plus plus\\b").containsMatchIn(t) -> "cpp"
            Regex("\\bc (?:language|program|code|mein|me)\\b|\\bc lang\\b|\\bin c\\b").containsMatchIn(t) -> "c"
            Regex("\\bjava\\b").containsMatchIn(t) && !Regex("javascript").containsMatchIn(t) -> "java"
            Regex("\\b(?:golang|go lang|go language|go mein|go me|go program|go code)\\b").containsMatchIn(t) -> "go"
            Regex("\\brust\\b").containsMatchIn(t) -> "rust"
            Regex("\\b(?:sql|sqlite|mysql|database query|query likh|queries)\\b").containsMatchIn(t) -> "sql"
            Regex("\\b(?:python|py|पायथन)\\b").containsMatchIn(t) -> "python"
            Regex("\\b(?:javascript|js|node)\\b").containsMatchIn(t) && !Regex("\\b(?:website|site|web page|webpage)\\b").containsMatchIn(t) -> "javascript"
            Regex("\\b(?:html|css)\\b").containsMatchIn(t) -> "html"
            else -> null
        }
    }

    // ------------------------------------------------------------------ highlighting
    private val KW = mapOf(
        "py" to "and as assert async await break class continue def del elif else except False finally for from global if import in is lambda None nonlocal not or pass raise return True try while with yield print self",
        "java" to "abstract boolean break byte case catch char class continue default do double else enum extends final finally float for if implements import instanceof int interface long new null package private protected public return short static super switch this throw throws try void while var true false String",
        "kt" to "val var fun class object interface if else when for while do return break continue in is as null true false import package private public internal override open data sealed companion suspend try catch finally throw this super lateinit by",
        "c" to "auto break case char const continue default do double else enum extern float for goto if int long register return short signed sizeof static struct switch typedef union unsigned void volatile while include define bool true false class public private protected new delete namespace using template typename std cout cin endl vector string nullptr",
        "go" to "break case chan const continue default defer else fallthrough for func go goto if import interface map package range return select struct switch type var nil true false fmt",
        "rs" to "as break const continue crate else enum extern false fn for if impl in let loop match mod move mut pub ref return self Self static struct super trait true type unsafe use where while println vec Some None Ok Err String",
        "sql" to "select from where insert into values update set delete create table drop alter add primary key foreign references not null unique default index join left right inner outer on group by order having limit offset as and or in is like between distinct count sum avg min max integer text real varchar int",
        "js" to "const let var function return if else for while do switch case break continue new class extends import export from async await try catch finally throw typeof instanceof this null undefined true false of in default require module"
    )
    private fun family(path: String): String = when (path.substringAfterLast('.', "").lowercase(Locale.ROOT)) {
        "py", "ipynb" -> "py"; "java" -> "java"; "kt", "kts", "gradle" -> "kt"; "c", "h", "cpp", "cc", "hpp", "cxx" -> "c"; "go" -> "go"; "rs" -> "rs"; "sql" -> "sql"
        "js", "jsx", "mjs", "ts", "tsx" -> "js"; else -> ""
    }

    /** Token spans for the editor colours (web files use EDITH's highlighter). */
    fun highlight(path: String, code: String, limit: Int = 60_000): List<Edith.Span> {
        val fam = family(path)
        if (fam == "" || fam == "js") return Edith.highlight(if (fam == "js") "x.js" else path, code, limit)
        val text = if (code.length > limit) code.substring(0, limit) else code
        val out = ArrayList<Edith.Span>()
        fun add(re: Regex, tok: Edith.Tok) { re.findAll(text).forEach { out.add(Edith.Span(it.range.first, it.range.last + 1, tok)) } }
        val words = KW[fam]!!.split(' ').joinToString("|") { Regex.escape(it) }
        add(Regex(if (fam == "sql") "(?i)\\b(?:$words)\\b" else "\\b(?:$words)\\b"), Edith.Tok.KEYWORD)
        add(Regex("\\b\\d+(?:\\.\\d+)?\\b"), Edith.Tok.NUMBER)
        if (fam == "py") add(Regex("@\\w+"), Edith.Tok.PROP)
        add(Regex("\"\"\"[\\s\\S]*?\"\"\"|'''[\\s\\S]*?'''|\"(?:\\\\.|[^\"\\\\\\n])*\"|'(?:\\\\.|[^'\\\\\\n])*'" + if (fam == "go") "|`[^`]*`" else ""), Edith.Tok.STRING)
        when (fam) {
            "py" -> add(Regex("#[^\\n]*"), Edith.Tok.COMMENT)
            "sql" -> add(Regex("--[^\\n]*|/\\*[\\s\\S]*?\\*/"), Edith.Tok.COMMENT)
            else -> add(Regex("//[^\\n]*|/\\*[\\s\\S]*?\\*/"), Edith.Tok.COMMENT)
        }
        if (fam == "c") add(Regex("(?m)^\\s*#\\s*\\w+"), Edith.Tok.TAG)
        val strong = out.filter { it.tok == Edith.Tok.STRING || it.tok == Edith.Tok.COMMENT }.sortedBy { it.start }
        return out.filter { s -> s.tok == Edith.Tok.STRING || s.tok == Edith.Tok.COMMENT || strong.none { it.start <= s.start && s.start < it.end } }
    }
}

data class CodeProject(val id: String, val name: String, val kind: String, val files: Map<String, String>, val tabs: List<String> = emptyList(),
                       val active: String = "", val created: Long = 0L, val updated: Long = 0L, val chat: List<Pair<String, String>> = emptyList(),
                       val publishedUrl: String = "") {
    val lang get() = CodeLang.byId(kind)
    val mainFile: String get() = files.keys.firstOrNull { it == lang.main } ?: files.keys.firstOrNull { it.endsWith("." + lang.main.substringAfterLast('.')) } ?: files.keys.firstOrNull() ?: lang.main
    fun toJson(): String = JSONObject().put("id", id).put("name", name).put("kind", kind).put("files", JSONObject().apply { files.forEach { (k, v) -> put(k, v) } })
        .put("tabs", JSONArray(tabs)).put("active", active).put("created", created).put("updated", updated).put("url", publishedUrl)
        .put("chat", JSONArray().apply { chat.takeLast(40).forEach { put(JSONArray().put(it.first).put(it.second)) } }).toString()
    companion object {
        fun parse(s: String): CodeProject {
            val j = JSONObject(s); val f = j.getJSONObject("files"); val tabs = j.optJSONArray("tabs") ?: JSONArray(); val ch = j.optJSONArray("chat") ?: JSONArray()
            return CodeProject(j.getString("id"), j.getString("name"), j.optString("kind", "python"), f.keys().asSequence().associateWith { f.getString(it) },
                (0 until tabs.length()).map { tabs.getString(it) }, j.optString("active"), j.optLong("created"), j.optLong("updated"),
                (0 until ch.length()).map { ch.getJSONArray(it).let { a -> a.getString(0) to a.getString(1) } }, j.optString("url"))
        }
    }
}

object CodeFiles {
    private val OK = Regex("^[A-Za-z0-9_.\\-][A-Za-z0-9_\\-./]{0,140}$")
    private val EXT = setOf("html", "htm", "css", "js", "jsx", "mjs", "ts", "tsx", "json", "svg", "txt", "md", "py", "ipynb", "c", "h", "cpp", "cc", "hpp", "java", "kt", "kts", "gradle",
        "go", "mod", "sum", "rs", "toml", "sql", "xml", "yml", "yaml", "properties", "pro", "cfg", "ini", "env", "csv", "sh", "gitignore", "lock")
    private val BARE = setOf("Dockerfile", "Procfile", "Makefile", "requirements.txt", "LICENSE", ".gitignore", "gradlew", ".env.example")
    /** A safe relative path, or null ("../", absolute, odd chars, binary types). */
    fun clean(raw: String): String? {
        var p = raw.trim().trim('"', '\'', '`').replace('\\', '/'); while (p.startsWith("./")) p = p.substring(2); p = p.trimStart('/')
        if (p.isEmpty() || p.length > 140) return null
        if (p.split('/').any { it == ".." || it == "." || it.isEmpty() }) return null
        val name = p.substringAfterLast('/')
        if (name in BARE) return p
        if (!OK.matches(p)) return null
        return if (name.substringAfterLast('.', "").lowercase(Locale.ROOT) in EXT) p else null
    }

    /** File tree rows: (depth, label, path-or-null-for-folder), sorted, folders listed once before their files. */
    fun tree(paths: Collection<String>): List<Triple<Int, String, String?>> {
        val out = ArrayList<Triple<Int, String, String?>>(); val seen = HashSet<String>()
        for (p in paths.sortedBy { it.lowercase(Locale.ROOT) }) {
            val parts = p.split('/')
            for (d in 0 until parts.size - 1) { val dir = parts.take(d + 1).joinToString("/"); if (seen.add(dir)) out.add(Triple(d, parts[d] + "/", null)) }
            out.add(Triple(parts.size - 1, parts.last(), p))
        }
        return out
    }

    fun zip(p: CodeProject): ByteArray {
        val bos = ByteArrayOutputStream(); val root = Edith.safeName(p.name)
        ZipOutputStream(bos).use { z ->
            p.files.toSortedMap().forEach { (path, text) -> z.putNextEntry(ZipEntry("$root/$path")); z.write(text.toByteArray(Charsets.UTF_8)); z.closeEntry() }
            if (!p.files.containsKey("README.md")) { z.putNextEntry(ZipEntry("$root/README.md")); z.write(CodeTemplates.readme(p).toByteArray(Charsets.UTF_8)); z.closeEntry() }
        }
        return bos.toByteArray()
    }
}

/** EDITH writing whole projects: the prompt and the reply format (=== FILE: path === … === END ===). */
object CodeGen {
    fun system(lang: CodeLang.Lang): String = """You are Friday, an expert software engineer inside the JARVIS Android app. The user (a student creator in India, codes on a budget phone) asks in Hinglish.
Project type: ${lang.label}. ${lang.hint}.
Write COMPLETE, working, well-structured code — never placeholders like "// your code here". Split into sensible files (a real project: e.g. backend routes/models, frontend pages, tests).
Reply format, exactly:
A 1-3 line Hinglish summary of what you did.
Then for every file you ADD or CHANGE, the whole file:
=== FILE: relative/path.ext ===
<entire file content>
=== END ===
To delete a file: === DELETE: relative/path.ext ===
Only include files that change. Paths are relative, no "..". No markdown fences inside files. Keep secrets out of code (use .env.example).""" + when (lang.run) {
        CodeLang.Run.ONLINE -> "\nIt will run on a free online runner: single program, entry file ${lang.main}, read input from stdin if needed, print results, standard library only, finish within 5 seconds."
        CodeLang.Run.PYODIDE -> "\nIt runs in Pyodide on the phone: only pandas, numpy, scikit-learn, matplotlib, scipy and the standard library; no PyTorch/TensorFlow (if asked, write it but say it must run on Google Colab). Make small in-code datasets (no file downloads). Use # %% cells. Print results; matplotlib plots are shown automatically."
        CodeLang.Run.SERVER -> "\nInclude README.md with free deploy steps (Render.com) and how to run locally. Keep app importable without side effects except the final `if __name__ == \"__main__\"` / app.listen."
        CodeLang.Run.ANDROID -> "\nAndroid project: Kotlin + Views (no Compose), minSdk 24, the same Gradle files already in the project; keep package com.example.app."
        CodeLang.Run.WEB -> "\nRuns offline in a WebView preview; mobile-first responsive design; no build step." + (if (lang.id == "react") " Use React 18 UMD + Babel standalone via unpkg; components in .jsx files loaded with <script type=\"text/babel\" src=\"…\">." else "")
    }

    fun user(p: CodeProject?, ask: String, error: String? = null): String = buildString {
        if (p != null && p.files.isNotEmpty()) {
            append("CURRENT PROJECT \"${p.name}\" (${p.files.size} files):\n")
            p.files.toSortedMap().forEach { (k, v) -> append("=== FILE: $k ===\n").append(v.take(12000)).append("\n=== END ===\n") }
        }
        if (error != null) append("\nWhen run, it failed with:\n").append(error.take(3000)).append("\nExplain the cause in 2 simple Hinglish lines, then fix it.\n")
        append("\nREQUEST: ").append(ask.trim())
    }

    data class Reply(val summary: String, val files: Map<String, String>, val deleted: List<String>, val rejected: List<String>)

    fun parse(text: String): Reply {
        val files = LinkedHashMap<String, String>(); val del = ArrayList<String>(); val bad = ArrayList<String>()
        val re = Regex("===\\s*FILE:\\s*(.+?)\\s*===\\s*\\n([\\s\\S]*?)\\n?===\\s*END\\s*===")
        re.findAll(text).forEach { m ->
            val path = CodeFiles.clean(m.groupValues[1]); var body = m.groupValues[2]
            body = body.replace(Regex("^```[a-zA-Z0-9+#-]*\\n"), "").replace(Regex("\\n```\\s*$"), "")
            if (path == null) bad.add(m.groupValues[1]) else files[path] = body.trimEnd() + "\n"
        }
        Regex("===\\s*DELETE:\\s*(.+?)\\s*===").findAll(text).forEach { m -> CodeFiles.clean(m.groupValues[1])?.let { del.add(it) } }
        val first = text.indexOf("=== "); val summary = (if (first > 0) text.substring(0, first) else if (files.isEmpty()) text else "").trim().take(600)
        return Reply(summary, files, del, bad)
    }

    fun apply(p: CodeProject, r: Reply, now: Long): CodeProject {
        val f = LinkedHashMap(p.files); r.deleted.forEach { f.remove(it) }; f.putAll(r.files)
        val tabs = (p.tabs + r.files.keys).distinct().filter { it in f }.takeLast(6)
        return p.copy(files = f, tabs = tabs, active = r.files.keys.firstOrNull() ?: p.active.takeIf { it in f } ?: p.mainFile, updated = now)
    }
}

/** Free keyless online runners: request bodies + reply parsing (the HTTP call itself is in CodeRunner). */
object CodeRunCore {
    /** base64 both ways: Judge0 refuses UTF-8 it can't convert ("—", Hindi) unless base64_encoded=true (seen on the box). */
    const val JUDGE0 = "https://ce.judge0.com/submissions?base64_encoded=true&wait=true"
    private fun b64(s: String) = java.util.Base64.getEncoder().encodeToString(s.toByteArray(Charsets.UTF_8))
    private fun unb64(s: String) = try { String(java.util.Base64.getMimeDecoder().decode(s), Charsets.UTF_8) } catch (_: Exception) { s }
    const val WANDBOX = "https://wandbox.org/api/compile.json"
    data class Result(val ok: Boolean, val stdout: String, val stderr: String, val compile: String, val status: String, val service: String, val timeSec: String = "") {
        val error: String get() = listOf(compile, stderr).filter { it.isNotBlank() }.joinToString("\n").trim()
    }

    fun judge0Body(lang: CodeLang.Lang, source: String, stdin: String): JSONObject = JSONObject().put("language_id", lang.judge0).put("source_code", b64(source)).put("stdin", b64(stdin))
    fun parseJudge0(resp: String): Result {
        val j = JSONObject(resp); val st = j.optJSONObject("status"); val id = st?.optInt("id") ?: 0
        fun s(k: String) = if (j.isNull(k)) "" else unb64(j.optString(k, ""))
        return Result(id == 3, s("stdout"), s("stderr"), s("compile_output").ifBlank { if (id != 3 && id > 4) s("message") else "" }, st?.optString("description") ?: "?", "Judge0 CE", s("time"))
    }

    /** Wandbox takes extra files (C/C++ headers, more .py modules) — used for multi-file programs and as the fallback. */
    fun wandboxBody(lang: CodeLang.Lang, main: String, files: Map<String, String>, stdin: String): JSONObject {
        var src = files[main] ?: ""
        if (lang.id == "java") src = src.replace(Regex("public\\s+class\\s+Main\\b"), "class Main")   // Wandbox names the file prog.java
        val b = JSONObject().put("compiler", lang.wandbox).put("code", src).put("stdin", stdin).put("save", false)
        val extra = files.filter { (k, _) -> k != main && k.substringAfterLast('.') in setOf("py", "h", "hpp", "c", "cpp", "rs", "go", "js", "java") }
        if (extra.isNotEmpty()) b.put("codes", JSONArray().apply { extra.forEach { (k, v) -> put(JSONObject().put("file", k).put("code", v)) } })
        if (lang.id == "cpp") b.put("options", "warning,c++17").put("compiler-option-raw", extra.keys.filter { it.endsWith(".cpp") }.joinToString("\n"))
        if (lang.id == "c") b.put("compiler-option-raw", extra.keys.filter { it.endsWith(".c") }.joinToString("\n"))
        return b
    }
    fun parseWandbox(resp: String): Result {
        val j = JSONObject(resp); val st = j.optString("status", "")
        return Result(st == "0" && j.optString("signal").isBlank(), j.optString("program_output", ""), j.optString("program_error", ""), j.optString("compiler_error", "").trim(),
            if (st == "0") "OK" else "exit $st ${j.optString("signal")}".trim(), "Wandbox")
    }

    /** Which online runner(s) can run this project, in order. Multi-file C/C++/Python → Wandbox first (Judge0 CE runs one file). */
    fun plan(p: CodeProject): List<String> {
        val l = p.lang; if (l.run != CodeLang.Run.ONLINE && l.run != CodeLang.Run.SERVER) return emptyList()
        val srcExt = l.main.substringAfterLast('.')
        val multi = l.run == CodeLang.Run.ONLINE && p.files.keys.count { it.substringAfterLast('.') in setOf(srcExt, "h", "hpp") } > 1
        val out = ArrayList<String>()
        if (multi && l.wandbox.isNotBlank()) out.add("wandbox")
        if (l.judge0 > 0) out.add("judge0")
        if (!multi && l.wandbox.isNotBlank()) out.add("wandbox")
        return out
    }

    /** Server projects can't listen on a runner: check that every file compiles instead. */
    fun serverCheckSource(p: CodeProject): String {
        val files = JSONObject().apply { p.files.filterKeys { it.endsWith(if (p.kind == "node") ".js" else ".py") }.forEach { (k, v) -> put(k, v) } }
        return if (p.kind == "node") "const vm=require('vm');let bad=0;const files=$files;for(const [f,src] of Object.entries(files)){try{new vm.Script(src,{filename:f});console.log('✅ '+f)}catch(e){bad++;console.error('❌ '+f+': '+e.message)}}process.exit(bad?1:0)"
        else "import json,sys,base64\nfiles=json.loads(base64.b64decode('" + b64(files.toString()) + "').decode('utf-8'))\nbad=0\nfor f,src in files.items():\n    try:\n        compile(src,f,'exec'); print('✅',f)\n    except SyntaxError as e:\n        bad+=1; print('❌',f,'line',e.lineno,':',e.msg, file=sys.stderr)\nsys.exit(1 if bad else 0)\n"
    }

    /** Offline Hinglish hint for common errors (before/without Gemini). */
    fun hint(err: String): String? {
        val e = err.lowercase(Locale.ROOT)
        return when {
            CodeInput.isEof(err) -> CodeInput.eofHint(0)   // v1.33
            "indentationerror" in e -> "Python mein spacing (indent) galat hai — har block (if/for/def ke andar) 4 space aage hona chahiye."
            "syntaxerror" in e -> "Likhne mein galti (syntax) hai — bracket/colon/quote chhoot gaya hoga. Error wali line dekho."
            "nameerror" in e -> "Koi naam (variable/function) bina banaye use hua hai — spelling check karo ya pehle define karo."
            "modulenotfounderror" in e || "no module named" in e -> "Ye library online runner pe nahi hai (sirf standard library). AI/ML ke liye 'Python AI/ML notebook' project use karo."
            "typeerror" in e -> "Galat type ka data mila (jaise number + text). Error line pe dono cheezein check karo."
            "zerodivisionerror" in e -> "Zero se divide ho raha hai."
            "indexerror" in e || "index out of" in e || "arrayindexoutofbounds" in e -> "List/array ke bahar ka index padha — loop ki range check karo."
            "expected ';'" in e || "expected ‘;’" in e -> "C/C++/Java mein line ke end mein ; (semicolon) chhoot gaya."
            "cannot find symbol" in e -> "Java ko ye naam nahi mila — spelling, import ya variable declare karo."
            "undefined reference" in e -> "Function declare hai par uski body (definition) nahi mili / file link nahi hui."
            "was not declared in this scope" in e || "undeclared" in e -> "Variable/function declare nahi hua (ya #include chhoot gaya)."
            "segmentation fault" in e || "sigsegv" in e -> "Program ne galat memory padhi (array ke bahar / null pointer)."
            "mismatched types" in e -> "Type match nahi kar raha (jaise i32 vs String)."
            "borrow" in e -> "Rust borrow rule: ek hi cheez ko ek saath mutable aur immutable use kar rahe ho."
            "time limit" in e -> "Program bahut der chala (infinite loop?) — online runner 5 sec mein rok deta hai."
            "no such table" in e -> "SQL table bana hi nahi (CREATE TABLE pehle chalao) ya naam galat hai."
            "referenceerror" in e -> "JavaScript mein ye naam defined nahi hai."
            else -> null
        }
    }
}
