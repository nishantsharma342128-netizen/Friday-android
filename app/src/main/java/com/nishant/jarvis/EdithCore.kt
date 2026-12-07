package com.nishant.jarvis

import java.io.ByteArrayOutputStream
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * v1.13 EDITH — the AI coder persona. Pure layer (no Android imports, unit-tested on the JVM):
 * prompt building, Gemini reply parsing (full files + SEARCH/REPLACE patches), safe apply, PWA injection, ZIP export,
 * templates, Hinglish errors. The Android half is EdithGen (network), EdithStore (disk) and EdithActivity (UI).
 *
 * Reply format EDITH asks Gemini for (markers chosen so they never collide with HTML/JS/CSS):
 *   <<<PLAN>>> index.html, style.css, app.js
 *   <<<SAY>>> short Hinglish message for Nishant
 *   <<<FILE index.html>>> ...full file... <<<END>>>
 *   <<<PATCH style.css>>> <<<<<<< SEARCH / ======= / >>>>>>> REPLACE blocks <<<END>>>
 *   <<<DELETE old.js>>>
 *   <<<ASK>>> one short question (only when the request is truly unclear; then no files)
 */
object Edith {
    const val MAX_FILES = 40
    const val MAX_FILE_CHARS = 400_000
    const val MAX_VERSIONS = 30

    // ------------------------------------------------------------------ model
    data class Change(val path: String, val kind: String)            // kind: added | edited | deleted

    data class Version(val n: Int, val label: String, val at: Long, val files: Map<String, String>, val changes: List<Change>)

    data class Project(
        val id: String,
        val name: String,
        val kind: String = "web",                                   // web | android (web app + Android Studio project on export)
        val files: Map<String, String> = emptyMap(),
        val created: Long = 0L,
        val updated: Long = 0L,
        val chat: List<Pair<String, String>> = emptyList(),         // ("you"|"edith", text), last ~40
        val versions: List<Version> = emptyList(),
        val theme: String = "#7c3aed"
    ) {
        val entry: String get() = when {
            files.containsKey("index.html") -> "index.html"
            else -> files.keys.firstOrNull { it.endsWith(".html") } ?: "index.html"
        }
        fun totalChars() = files.values.sumOf { it.length }
    }

    /** index.html first, then html, css, js, json, the rest; alphabetical inside a group. */
    fun sortedPaths(paths: Collection<String>): List<String> = paths.sortedWith(compareBy({ rank(it) }, { it }))
    private fun rank(p: String): Int = when {
        p == "index.html" -> 0
        p.endsWith(".html") -> 1
        p.endsWith(".css") -> 2
        p.endsWith(".js") && p != "sw.js" -> 3
        p == "manifest.json" -> 5
        p == "sw.js" -> 6
        p.endsWith(".json") -> 4
        else -> 7
    }

    /** Commit [newFiles] as a new version (keeps the last [MAX_VERSIONS]). */
    fun commit(p: Project, newFiles: Map<String, String>, label: String, now: Long): Project {
        val changes = diffFiles(p.files, newFiles)
        val n = (p.versions.lastOrNull()?.n ?: 0) + 1
        val ordered = LinkedHashMap<String, String>().apply { sortedPaths(newFiles.keys).forEach { put(it, newFiles.getValue(it)) } }
        val v = Version(n, label.take(80), now, ordered, changes)
        return p.copy(files = ordered, updated = now, versions = (p.versions + v).takeLast(MAX_VERSIONS))
    }

    /** Undo = go back to the version before the newest one (recorded as a new "restore" version so redo is possible). */
    fun undo(p: Project, now: Long): Project? {
        if (p.versions.size < 2) return null
        val prev = p.versions[p.versions.size - 2]
        return commit(p, prev.files, "↩ Undo → v${prev.n}", now)
    }

    fun restore(p: Project, n: Int, now: Long): Project? {
        val v = p.versions.firstOrNull { it.n == n } ?: return null
        return commit(p, v.files, "⟲ Restore v$n", now)
    }

    fun diffFiles(old: Map<String, String>, new: Map<String, String>): List<Change> {
        val out = ArrayList<Change>()
        for (k in sortedPaths(new.keys)) {
            val o = old[k]
            if (o == null) out.add(Change(k, "added")) else if (o != new[k]) out.add(Change(k, "edited"))
        }
        for (k in sortedPaths(old.keys)) if (!new.containsKey(k)) out.add(Change(k, "deleted"))
        return out
    }

    /** Line-level summary "+12 −3" for the changed-files list (LCS on lines, capped for speed). */
    fun lineStats(old: String?, new: String?): Pair<Int, Int> {
        val a = old?.lines() ?: emptyList(); val b = new?.lines() ?: emptyList()
        if (a.isEmpty()) return b.size to 0
        if (b.isEmpty()) return 0 to a.size
        if (a.size.toLong() * b.size > 4_000_000L) {                 // big files: multiset estimate
            val ca = a.groupingBy { it }.eachCount(); val cb = b.groupingBy { it }.eachCount()
            var add = 0; var del = 0
            for ((k, v) in cb) add += maxOf(0, v - (ca[k] ?: 0))
            for ((k, v) in ca) del += maxOf(0, v - (cb[k] ?: 0))
            return add to del
        }
        val dp = Array(a.size + 1) { IntArray(b.size + 1) }
        for (i in a.indices.reversed()) for (j in b.indices.reversed())
            dp[i][j] = if (a[i] == b[j]) dp[i + 1][j + 1] + 1 else maxOf(dp[i + 1][j], dp[i][j + 1])
        val common = dp[0][0]
        return (b.size - common) to (a.size - common)
    }

    fun safeName(name: String): String = name.lowercase(Locale.ROOT).replace(Regex("[^a-z0-9]+"), "-").trim('-').take(40).ifBlank { "edith-project" }

    // ------------------------------------------------------------------ paths
    private val PATH_OK = Regex("^[A-Za-z0-9_\\-][A-Za-z0-9_\\-./]{0,120}$")
    private val ALLOWED_EXT = setOf("html", "htm", "css", "js", "mjs", "json", "svg", "txt", "md", "webmanifest", "xml", "kt", "kts", "gradle", "yml", "yaml", "properties", "pro")

    /** Clean a model-given path; null when unsafe ("../", absolute, weird chars, binary types). */
    fun cleanPath(raw: String): String? {
        var p = raw.trim().trim('"', '\'', '`').replace('\\', '/')
        while (p.startsWith("./")) p = p.substring(2)
        p = p.trimStart('/')
        if (p.isEmpty() || !PATH_OK.matches(p)) return null
        if (p.split('/').any { it == ".." || it == "." || it.isEmpty() }) return null
        val ext = p.substringAfterLast('.', "").lowercase(Locale.ROOT)
        if (ext !in ALLOWED_EXT) return null
        return p
    }

    // ------------------------------------------------------------------ prompts
    val SYSTEM = """
You are Friday, an expert full-stack web developer and UI designer living inside Nishant's JARVIS Android app.
Nishant is a phone-only Hinglish coding creator (YouTube "Phone to Code"). He describes what he wants in Hinglish/Hindi/English (maybe with speech-to-text mistakes); you build it.

WHAT YOU BUILD
- Complete, working, beautiful multi-file static websites / web apps: index.html + style.css + app.js (add more files only if really useful). Plain HTML/CSS/JavaScript, no build step, no npm, no frameworks that need compiling.
- You MAY use Tailwind via <script src="https://cdn.tailwindcss.com"></script> and Google Fonts. No other external JS libraries unless the request really needs one (then a well-known CDN like jsdelivr).
- Mobile-first, responsive (looks great on a 360px phone AND on desktop), modern design: good spacing, rounded cards, soft shadows, clear typography, smooth hover/tap states, accessible contrast. Real-looking content, never lorem ipsum. Use small inline SVG icons instead of image files (you cannot create binary images; no emoji as icons). For photos use https://picsum.photos/seed/<word>/600/400.
- JavaScript must run without errors: wait for DOMContentLoaded or put scripts at the end of <body>, null-check elements, no undefined variables. Persist app data in localStorage when it makes sense (todo, notes, scores).
- Use the real names, links, handles and numbers Nishant gives; for unknown links use "#" so he can fill them later.
- Every page links style.css and app.js with relative paths. Do not create manifest.json, sw.js or icons — the app adds the PWA files itself.

${DesignFloor.WEB}

${DesignFloor.SECURE}

OUTPUT FORMAT (strict — the app parses it; nothing outside these markers)
<<<PLAN>>> comma-separated list of the files you will output
<<<SAY>>> 1-2 short sentences in casual Hinglish (Roman script) telling Nishant what you built or changed. Female voice (main bana rahi hoon).
<<<FILE path/name.ext>>>
(the COMPLETE file content, no markdown fences)
<<<END>>>
For small edits to an EXISTING file you may instead send a patch:
<<<PATCH path/name.ext>>>
<<<<<<< SEARCH
(exact lines copied from the current file)
=======
(replacement lines)
>>>> REPLACE
<<<END>>>
To remove a file: <<<DELETE path/name.ext>>>
Only if the request is impossible to understand, reply with <<<ASK>>> and ONE short Hinglish question, and no files.
""".trim()

    /** First build from a description (or a template). */
    fun buildPrompt(request: String, projectName: String?, wantsNativeApp: Boolean, direction: DesignDeal.Direction? = null): String = buildString {
        append("NEW PROJECT").append(if (projectName != null) " \"$projectName\"" else "").append('\n')
        append("Nishant's request: ").append(request.trim()).append("\n\n")
        if (direction != null) append(direction.prompt()).append("\n")   // v1.59 dealt direction (Hallmark idea, our words)
        if (wantsNativeApp) append("He asked for an APP: build it as an app-like mobile web app (full-screen layout, bottom navigation or app bar, big touch targets, works offline with localStorage). It will be installed as a PWA and also wrapped into an Android Studio project by the app.\n")
        append("Decide sensible details yourself (colours, sections, sample content) — do not ask questions unless it is truly impossible to understand.\n")
        if (EdithAiApps.wantsAi(request)) append(EdithAiApps.PROMPT_ADDON).append('\n')   // v1.22: AI inside the app, user's own key
        append("Output index.html, style.css and app.js (and other files only if needed) in the exact format.")
    }

    /** Edit request: the current files + the instruction. Big projects send only the files that matter + a list of the rest. */
    fun editPrompt(p: Project, instruction: String, budgetChars: Int = 120_000): String = buildString {
        append("EXISTING PROJECT \"").append(p.name).append("\" — current files:\n\n")
        val paths = sortedPaths(p.files.keys).filter { it != "sw.js" && it != "manifest.json" }
        var used = 0
        val skipped = ArrayList<String>()
        val wanted = paths.sortedByDescending { mentioned(instruction, it) }
        for (path in wanted) {
            val c = p.files.getValue(path)
            if (used + c.length > budgetChars && used > 0) { skipped.add(path); continue }
            used += c.length
            append("<<<CURRENT ").append(path).append(">>>\n").append(c).append("\n<<<END>>>\n\n")
        }
        if (skipped.isNotEmpty()) append("(Other files not shown, keep them unchanged: ").append(skipped.joinToString(", ")).append(")\n\n")
        val recent = p.chat.takeLast(6)
        if (recent.isNotEmpty()) {
            append("Recent conversation:\n")
            for ((who, t) in recent) append(if (who == "you") "Nishant: " else "Friday: ").append(t.take(300)).append('\n')
            append('\n')
        }
        if (EdithAiApps.wantsAi(instruction) || p.files.values.any { it.contains("generativelanguage.googleapis.com") }) append(EdithAiApps.PROMPT_ADDON).append("\n\n")   // v1.22
        append("Nishant's change request: ").append(instruction.trim()).append("\n\n")
        append("Change ONLY what is needed. Output only the files you change (PATCH for small edits, full FILE for big rewrites), in the exact format. Keep everything else working.")
    }

    private fun mentioned(instr: String, path: String): Int {
        val t = instr.lowercase(Locale.ROOT)
        return when {
            path == "index.html" -> 2
            t.contains(path.substringBeforeLast('.').lowercase(Locale.ROOT)) -> 3
            path.endsWith(".css") && Regex("colou?r|rang|dark|font|design|style|size|bada|chhota|button|theme|background|bg").containsMatchIn(t) -> 2
            path.endsWith(".js") && Regex("click|kaam|work|bug|error|feature|add|save|logic|function|button").containsMatchIn(t) -> 2
            else -> 0
        }
    }

    /** Console errors from the preview → a fix request. */
    fun fixErrorsPrompt(p: Project, errors: List<String>): String =
        editPrompt(p, "The live preview shows these JavaScript/console errors. Find the cause and fix them so the page runs with zero errors; do not change the design:\n" +
            errors.distinct().take(12).joinToString("\n") { "- " + it.take(300) })

    /** Second chance when the first reply could not be used. */
    fun repairPrompt(original: String, problem: String, lastReply: String): String = buildString {
        append(original).append("\n\nYOUR PREVIOUS REPLY COULD NOT BE USED: ").append(problem).append('\n')
        append("Previous reply (start):\n").append(lastReply.take(1500)).append("\n\n")
        append("Reply again with COMPLETE files using exactly the <<<FILE path>>> ... <<<END>>> format (full files, no patches, no markdown fences).")
    }

    fun continuePrompt(original: String, partialPath: String, partial: String): String =
        "$original\n\nYour previous reply was cut off in the middle of $partialPath. Send ONLY the complete $partialPath again " +
            "(<<<FILE $partialPath>>> ... <<<END>>>), shorter if needed. It currently ends with:\n" + partial.takeLast(600)

    // ------------------------------------------------------------------ intent helpers
    private val NATIVE = Regex("\\b(android app|apk|play store|native app|mobile app|phone app|app bana|app banao|app chahiye|app chaiye|app bna|application)\\b")
    fun wantsNativeApp(text: String): Boolean {
        val t = text.lowercase(Locale.ROOT)
        if (Regex("\\b(web ?app|website|webpage|landing|portfolio|page)\\b").containsMatchIn(t) && !t.contains("android")) return false
        return NATIVE.containsMatchIn(t)
    }

    const val NATIVE_NOTE = "Sach bataun: phone pe APK compile nahi ho sakta. Isliye maine isko installable web-app (PWA) banaya hai, jo abhi chal jayega — " +
        "aur 📦 Export mein Android Studio project (Kotlin + Jetpack Compose) ZIP bhi milega, GitHub Actions file ke saath jo free mein APK bana degi."

    /** A short project name from the request ("ek todo app bana do" → "Todo App"). */
    fun nameFrom(request: String): String {
        val stop = setOf("ek", "mujhe", "mere", "mera", "meri", "liye", "ke", "ki", "ka", "bana", "banao", "bna", "do", "de", "dena", "chahiye", "chaiye", "chiye",
            "please", "plz", "is", "type", "jaisi", "jaisa", "wali", "wala", "a", "an", "the", "make", "me", "build", "create", "for", "my", "karo", "kar", "hai",
            "edith", "hey", "ok", "sun", "ye", "yeh", "aisi", "aisa", "simple", "accha", "achha", "sundar", "badhiya", "with", "aur", "and", "se", "mein", "me", "jo")
        Regex("(?i)\\b(?:naam|name|named|called)\\s*(?:hai|ho|hoga|:|-)?\\s*[\"'“]?([A-Za-z0-9][A-Za-z0-9 &]{1,28}?)[\"'”]?\\s*(?:,|\\.|$|\\baur\\b|\\band\\b|\\bjisme\\b|\\bwith\\b|\\bke\\b)").find(request)
            ?.groupValues?.get(1)?.trim()?.takeIf { it.length >= 2 }?.let { n -> return n.split(" ").joinToString(" ") { w -> w.replaceFirstChar { it.titlecase(Locale.ROOT) } } }
        val words = request.substringBefore(",").lowercase(Locale.ROOT).replace(Regex("[^a-z0-9\\s]"), " ").split(Regex("\\s+")).filter { it.isNotBlank() && it !in stop }
        val name = words.take(3).joinToString(" ") { w -> w.replaceFirstChar { it.titlecase(Locale.ROOT) } }
        return name.ifBlank { "My Website" }.take(30)
    }

    // ------------------------------------------------------------------ parsing
    data class Patch(val path: String, val search: String, val replace: String)

    data class Parsed(
        val plan: List<String> = emptyList(),
        val say: String = "",
        val ask: String? = null,
        val files: Map<String, String> = emptyMap(),
        val patches: List<Patch> = emptyList(),
        val deletes: List<String> = emptyList(),
        val truncated: String? = null,                              // path of a file cut off mid-way
        val rejected: List<String> = emptyList()                    // unsafe paths dropped
    ) {
        val hasWork: Boolean get() = files.isNotEmpty() || patches.isNotEmpty() || deletes.isNotEmpty()
    }

    private val MARK = Regex("<<<\\s*(PLAN|SAY|FILE|PATCH|DELETE|ASK|END)\\b[ \\t]*([^>\\n]*?)\\s*>>>")

    fun parse(reply0: String): Parsed {
        val reply = reply0.replace("\r\n", "\n")
        val marks = MARK.findAll(reply).toList()
        if (marks.isEmpty()) return fallback(reply)
        var plan = emptyList<String>(); var say = ""; var ask: String? = null
        val files = LinkedHashMap<String, String>(); val patches = ArrayList<Patch>(); val deletes = ArrayList<String>()
        val rejected = ArrayList<String>(); var truncated: String? = null
        var i = 0
        while (i < marks.size) {
            val m = marks[i]
            val kind = m.groupValues[1]; val arg = m.groupValues[2].trim()
            val bodyStart = m.range.last + 1
            when (kind) {
                "PLAN", "SAY", "ASK" -> {
                    val end = if (i + 1 < marks.size) marks[i + 1].range.first else reply.length
                    val text = (arg + " " + reply.substring(bodyStart, end)).trim()
                    when (kind) {
                        "PLAN" -> plan = text.lines().first().split(',', ' ').mapNotNull { cleanPath(it) }
                        "SAY" -> say = text.trim()
                        else -> ask = text.trim().ifBlank { null }
                    }
                    i++
                }
                "DELETE" -> { cleanPath(arg)?.let { deletes.add(it) } ?: rejected.add(arg); i++ }
                "FILE", "PATCH" -> {
                    // body runs to the next END (nested markers are not expected inside code)
                    var j = i + 1
                    while (j < marks.size && marks[j].groupValues[1] != "END" && marks[j].groupValues[1] !in setOf("FILE", "PATCH", "DELETE")) j++
                    val closed = j < marks.size && marks[j].groupValues[1] == "END"
                    val end = if (j < marks.size) marks[j].range.first else reply.length
                    val body = stripFences(reply.substring(bodyStart, end))
                    val path = cleanPath(arg)
                    if (path == null) rejected.add(arg)
                    else if (kind == "FILE") {
                        if (!closed && j >= marks.size && !looksComplete(path, body)) truncated = path
                        else files[path] = body.trimEnd('\n') + "\n"
                    } else {
                        val ps = parsePatchBlocks(path, body)
                        if (ps.isEmpty() && !closed) truncated = path else patches.addAll(ps)
                    }
                    i = if (closed) j + 1 else j
                }
                else -> i++                                         // stray END
            }
        }
        return Parsed(plan, say, ask, files, patches, deletes, truncated, rejected)
    }

    /** No markers at all: take markdown code blocks (```html ... ```), else a bare HTML document. */
    private fun fallback(reply: String): Parsed {
        val files = LinkedHashMap<String, String>()
        val fence = Regex("```([a-zA-Z0-9]*)[^\\n]*\\n(.*?)```", RegexOption.DOT_MATCHES_ALL)
        var lastEnd = 0
        for (m in fence.findAll(reply)) {
            val lang = m.groupValues[1].lowercase(Locale.ROOT); val code = m.groupValues[2]
            val before = reply.substring(maxOf(lastEnd, m.range.first - 120), m.range.first)
            lastEnd = m.range.last + 1
            val named = Regex("([A-Za-z0-9_\\-/]+\\.(?:html|css|js|json))").findAll(before).lastOrNull()?.value?.let { cleanPath(it) }
            val path = named ?: when (lang) {
                "html", "htm" -> if (files.containsKey("index.html")) null else "index.html"
                "css" -> if (files.containsKey("style.css")) null else "style.css"
                "js", "javascript" -> if (files.containsKey("app.js")) null else "app.js"
                else -> null
            } ?: continue
            files[path] = code.trimEnd('\n') + "\n"
        }
        if (files.isEmpty()) {
            val h = Regex("(?is)(<!doctype html.*?</html>|<html.*?</html>)").find(reply)
            if (h != null) files["index.html"] = h.value.trim() + "\n"
        }
        val say = reply.substringBefore("```").trim().lines().firstOrNull { it.isNotBlank() && !it.trimStart().startsWith("<") }?.take(200) ?: ""
        return Parsed(say = say, files = files, truncated = if (files.isEmpty() && reply.contains("<html", true)) "index.html" else null)
    }

    private fun stripFences(s0: String): String {
        var s = s0.trim('\n')
        val lines = s.lines()
        if (lines.isNotEmpty() && lines.first().trim().startsWith("```")) s = lines.drop(1).joinToString("\n")
        val l2 = s.trimEnd().lines()
        if (l2.isNotEmpty() && l2.last().trim() == "```") s = l2.dropLast(1).joinToString("\n")
        return s
    }

    /** A FILE with no END at the very end of the reply: accept it only when it obviously finished. */
    fun looksComplete(path: String, body: String): Boolean {
        val t = body.trimEnd()
        return when {
            path.endsWith(".html") -> t.endsWith("</html>", ignoreCase = true)
            path.endsWith(".css") || path.endsWith(".js") || path.endsWith(".json") -> balanced(t)
            else -> t.isNotEmpty()
        }
    }

    /** Brace/bracket balance ignoring strings and comments (rough, good enough to spot a cut-off file). */
    fun balanced(code: String): Boolean {
        var depth = 0; var i = 0; var q: Char? = null
        while (i < code.length) {
            val c = code[i]
            if (q != null) { if (c == '\\') i++ else if (c == q) q = null }
            else if (c == '/' && i + 1 < code.length && code[i + 1] == '/') { while (i < code.length && code[i] != '\n') i++ }
            else if (c == '/' && i + 1 < code.length && code[i + 1] == '*') { val e = code.indexOf("*/", i + 2); if (e < 0) return false; i = e + 1 }
            else if (c == '"' || c == '\'' || c == '`') q = c
            else if (c == '{' || c == '(' || c == '[') depth++
            else if (c == '}' || c == ')' || c == ']') depth--
            i++
        }
        return depth == 0 && q == null
    }

    fun parsePatchBlocks(path: String, body: String): List<Patch> {
        val re = Regex("<{5,9}\\s*SEARCH[^\\n]*\\n(.*?)\\n?={5,9}[^\\n]*\\n(.*?)\\n?>{5,9}\\s*REPLACE", RegexOption.DOT_MATCHES_ALL)
        return re.findAll(body).map { Patch(path, it.groupValues[1], it.groupValues[2]) }.toList()
    }

    // ------------------------------------------------------------------ apply
    data class Applied(val files: Map<String, String>, val changes: List<Change>, val failedPatches: List<Patch>, val problems: List<String>)

    /** Apply a parsed reply to [current]. Full files replace; patches must match (exact, then whitespace-tolerant). */
    fun apply(current: Map<String, String>, r: Parsed, fresh: Boolean = false): Applied {
        val out = LinkedHashMap<String, String>(if (fresh) emptyMap() else current)
        val failed = ArrayList<Patch>(); val problems = ArrayList<String>()
        for ((path, body) in r.files) {
            if (body.length > MAX_FILE_CHARS) { problems.add("$path bahut bada hai"); continue }
            if (!out.containsKey(path) && out.size >= MAX_FILES) { problems.add("$MAX_FILES files se zyada nahi"); continue }
            out[path] = body
        }
        for (p in r.patches) {
            val cur = out[p.path]
            if (cur == null) { failed.add(p); continue }
            val next = applyPatch(cur, p.search, p.replace)
            if (next == null) failed.add(p) else out[p.path] = next
        }
        for (d in r.deletes) if (d != "index.html") out.remove(d)
        if (r.rejected.isNotEmpty()) problems.add("Unsafe file names chhod diye: " + r.rejected.take(3).joinToString())
        return Applied(out, diffFiles(current, out), failed, problems)
    }

    /** Exact replace of the first match; else match ignoring leading/trailing whitespace per line. Null when not found. */
    fun applyPatch(text: String, search: String, replace: String): String? {
        if (search.isEmpty()) return null
        val idx = text.indexOf(search)
        if (idx >= 0) return text.substring(0, idx) + replace + text.substring(idx + search.length)
        val tl = text.split("\n"); val sl = search.split("\n").let { l -> l.dropWhile { it.isBlank() }.dropLastWhile { it.isBlank() } }
        if (sl.isEmpty()) return null
        val norm = { s: String -> s.trim().replace(Regex("\\s+"), " ") }
        val sn = sl.map(norm)
        outer@ for (i in 0..tl.size - sl.size) {
            for (k in sl.indices) if (norm(tl[i + k]) != sn[k]) continue@outer
            val indent = tl[i].takeWhile { it == ' ' || it == '\t' }
            val repl = replace.split("\n").let { rl ->
                val baseIndent = rl.firstOrNull { it.isNotBlank() }?.takeWhile { it == ' ' || it == '\t' } ?: ""
                rl.map { if (it.isBlank()) it else indent + it.removePrefix(baseIndent) }
            }
            return (tl.subList(0, i) + repl + tl.subList(i + sl.size, tl.size)).joinToString("\n")
        }
        return null
    }

    // ------------------------------------------------------------------ PWA
    fun icon(name: String, color: String): String {
        val letter = name.trim().firstOrNull { it.isLetterOrDigit() }?.uppercaseChar() ?: 'E'
        return """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 512 512"><defs><linearGradient id="g" x1="0" y1="0" x2="1" y2="1"><stop offset="0" stop-color="$color"/><stop offset="1" stop-color="#0f172a"/></linearGradient></defs><rect width="512" height="512" rx="112" fill="url(#g)"/><text x="256" y="335" font-family="Arial, sans-serif" font-size="260" font-weight="700" text-anchor="middle" fill="#ffffff">$letter</text></svg>""" + "\n"
    }

    fun manifest(name: String, color: String): String {
        val n = name.replace("\"", "'")
        return """{
  "name": "$n",
  "short_name": "${n.take(12)}",
  "start_url": "./index.html",
  "scope": "./",
  "display": "standalone",
  "orientation": "portrait",
  "background_color": "#0f172a",
  "theme_color": "$color",
  "icons": [
    { "src": "icon-192.png", "sizes": "192x192", "type": "image/png", "purpose": "any maskable" },
    { "src": "icon-512.png", "sizes": "512x512", "type": "image/png", "purpose": "any maskable" },
    { "src": "icon.svg", "sizes": "any", "type": "image/svg+xml" }
  ]
}
"""
    }

    fun serviceWorker(paths: Collection<String>, version: Int): String {
        val list = (listOf("./") + sortedPaths(paths).filter { it != "sw.js" }.map { "./$it" } + listOf("./icon-192.png", "./icon-512.png")).distinct()
        return """// JARVIS: offline cache (cache-first for this app's own files, network for the rest)
const CACHE = 'edith-v$version';
const FILES = ${list.joinToString(", ", "[", "]") { "'$it'" }};
self.addEventListener('install', e => {
  e.waitUntil(caches.open(CACHE).then(c => Promise.all(FILES.map(f => c.add(f).catch(() => null)))).then(() => self.skipWaiting()));
});
self.addEventListener('activate', e => {
  e.waitUntil(caches.keys().then(ks => Promise.all(ks.filter(k => k !== CACHE).map(k => caches.delete(k)))).then(() => self.clients.claim()));
});
self.addEventListener('fetch', e => {
  if (e.request.method !== 'GET') return;
  const url = new URL(e.request.url);
  if (url.origin !== location.origin) return;
  e.respondWith(caches.match(e.request).then(r => r || fetch(e.request).then(res => {
    const copy = res.clone(); caches.open(CACHE).then(c => c.put(e.request, copy)); return res;
  }).catch(() => caches.match('./index.html'))));
});
"""
    }

    const val PWA_MARK = "<!-- Friday:PWA -->"
    private const val SW_REG = "<script>/* Friday:PWA */if('serviceWorker' in navigator && /^https?:/.test(location.protocol)){window.addEventListener('load',function(){navigator.serviceWorker.register('sw.js').catch(function(){});});}</script>"

    /** Make every HTML page installable: manifest + theme colour + icons + SW registration. Idempotent. */
    fun injectPwa(p: Project): Map<String, String> {
        val out = LinkedHashMap(p.files)
        val color = themeColor(p)
        out["manifest.json"] = manifest(p.name, color)
        out["icon.svg"] = icon(p.name, color)
        for (path in out.keys.toList().filter { it.endsWith(".html") || it.endsWith(".htm") }) out[path] = injectHtml(out.getValue(path), color, path.count { it == '/' })
        out["sw.js"] = serviceWorker(out.keys, (p.versions.lastOrNull()?.n ?: 1))
        return out
    }

    fun injectHtml(html0: String, color: String, depth: Int = 0): String {
        var html = html0
        if (html.contains(PWA_MARK)) return html
        val up = "../".repeat(depth)
        val head = "$PWA_MARK\n<link rel=\"manifest\" href=\"${up}manifest.json\">\n<meta name=\"theme-color\" content=\"$color\">\n" +
            "<link rel=\"icon\" href=\"${up}icon.svg\" type=\"image/svg+xml\">\n<link rel=\"apple-touch-icon\" href=\"${up}icon-192.png\">\n" +
            "<meta name=\"mobile-web-app-capable\" content=\"yes\">\n<meta name=\"apple-mobile-web-app-capable\" content=\"yes\">\n"
        if (!Regex("(?i)<meta[^>]+name=[\"']viewport").containsMatchIn(html)) html = insertHead(html, "<meta name=\"viewport\" content=\"width=device-width, initial-scale=1\">\n")
        html = insertHead(html, head)
        val reg = SW_REG.replace("'sw.js'", "'${up}sw.js'")
        val b = html.lastIndexOf("</body>", ignoreCase = true)
        html = if (b >= 0) html.substring(0, b) + reg + "\n" + html.substring(b) else html + "\n" + reg + "\n"
        return html
    }

    private fun insertHead(html: String, s: String): String {
        val h = Regex("(?i)</head>").find(html)
        if (h != null) return html.substring(0, h.range.first) + s + html.substring(h.range.first)
        val ho = Regex("(?i)<head[^>]*>").find(html)
        if (ho != null) return html.substring(0, ho.range.last + 1) + "\n" + s + html.substring(ho.range.last + 1)
        val ht = Regex("(?i)<html[^>]*>").find(html)
        if (ht != null) return html.substring(0, ht.range.last + 1) + "\n<head>\n" + s + "</head>\n" + html.substring(ht.range.last + 1)
        return "<head>\n$s</head>\n$html"
    }

    /** The page's own theme-color / first strong hex colour in the CSS, else EDITH purple. */
    fun themeColor(p: Project): String {
        val html = p.files[p.entry] ?: ""
        Regex("(?i)<meta[^>]+name=[\"']theme-color[\"'][^>]+content=[\"'](#[0-9a-f]{3,8})").find(html)?.let { return it.groupValues[1] }
        val css = p.files.filterKeys { it.endsWith(".css") }.values.joinToString("\n")
        Regex("(?i)--(?:primary|accent|brand|main)[a-z-]*\\s*:\\s*(#[0-9a-f]{6})").find(css)?.let { return it.groupValues[1] }
        return p.theme
    }

    // ------------------------------------------------------------------ zip
    /** ZIP of the project (+ extra binary files such as PNG icons). Folder name inside = safeName. */
    fun zip(p: Project, extra: Map<String, ByteArray> = emptyMap(), files: Map<String, String> = p.files, folder: String? = safeName(p.name), secret: String = EdithAiApps.ownKey()): ByteArray {
        val bos = ByteArrayOutputStream()
        ZipOutputStream(bos).use { z ->
            val seen = HashSet<String>()
            fun put(path: String, data: ByteArray) {
                val clean = cleanZipPath(path) ?: return
                val full = if (folder != null) "$folder/$clean" else clean
                if (!seen.add(full)) return
                z.putNextEntry(ZipEntry(full).apply { time = 1_700_000_000_000L }); z.write(data); z.closeEntry()
            }
            for (k in sortedPaths(files.keys)) put(k, EdithAiApps.redact(files.getValue(k), secret).toByteArray(Charsets.UTF_8))   // v1.22: never ship a key
            for ((k, v) in extra) put(k, v)
        }
        return bos.toByteArray()
    }

    private fun cleanZipPath(p: String): String? {
        val s = p.replace('\\', '/').trimStart('/')
        if (s.isEmpty() || s.split('/').any { it == ".." }) return null
        if (Regex("(?i)(keystore|\\.jks$|\\.keystore$|local\\.properties$|\\.env$|secrets?\\.)").containsMatchIn(s)) return null   // never ship secrets
        return s
    }

    fun unzipNames(bytes: ByteArray): List<String> = ZipInputStream(bytes.inputStream()).use { z ->
        val out = ArrayList<String>(); while (true) { val e = z.nextEntry ?: break; out.add(e.name) }; out
    }

    // ------------------------------------------------------------------ errors (Hinglish)
    fun errorText(code: Int, msg: String?): String = when {
        code == -1 -> "Friday ko Gemini key chahiye. Settings › Gemini API key mein apni free AI Studio key daalo (aistudio.google.com)."
        code == 401 -> "Gemini key galat ya band lag rahi hai. Settings mein key check karo (AI Studio se nayi bana sakte ho)."
        code == 429 -> quotaText(msg)
        code in 500..599 -> "Gemini ka server abhi busy hai ($code). Thodi der baad 🔁 Retry dabao."
        code == 0 && (msg ?: "").contains("blocked", true) -> "Gemini ne is request ka jawab rok diya (" + (msg ?: "").substringAfter("blocked").trim().take(40) + "). Request ko thoda alag shabdon mein bolo, phir 🔁 Retry."
        code == 0 && (msg ?: "").contains("empty", true) -> "Gemini ne khaali jawab diya. 🔁 Retry dabao, ya request thodi chhoti karke bolo."
        // v1.65: a retired / renamed model or a rejected request is NOT a net problem — say which, and what to do
        code == 404 -> "Gemini ka model is key pe nahi mila (404" + modelOf(msg) + "). ⋮ › Model mein 'auto' ya doosra model chuno, phir 🔁 Retry."
        code == 400 -> "Gemini ne request reject ki (400): " + reason(msg) + ". 🔁 Retry dabao; phir bhi aaye toh ⋮ › Model badlo."
        code == 403 -> "Gemini key ko is model ki permission nahi (403). Settings mein key check karo ya ⋮ › Model badlo."
        else -> "Internet ya Gemini se connection nahi ho paya. Net check karke 🔁 Retry dabao." + (msg?.takeIf { it.isNotBlank() }?.let { " (${it.take(80)})" } ?: "")
    }

    private fun modelOf(msg: String?): String = Regex("(gemini-[a-z0-9.\\-]+)").find(msg ?: "")?.groupValues?.get(1)?.let { ": $it" } ?: ""
    private fun reason(msg: String?): String {
        val m = (msg ?: "").substringAfter(": ", msg ?: "")
        val j = try { org.json.JSONObject(m.substring(m.indexOf('{').coerceAtLeast(0))).optJSONObject("error")?.optString("message") } catch (_: Exception) { null }
        return (j ?: m).replace(Regex("\\s+"), " ").trim().take(90).ifBlank { "wajah nahi bataayi" }
    }

    /** 429: per-minute → wait a minute; per-day → when it resets (Gemini says "Please retry in 18h15m40s"). */
    fun quotaText(msg: String?): String {
        val m = msg ?: ""
        val h = Regex("retry in (?:(\\d+)h)?(?:(\\d+)m)?(?:([\\d.]+)s)?").find(m)
        val hrs = h?.groupValues?.get(1)?.toIntOrNull() ?: 0; val mins = h?.groupValues?.get(2)?.toIntOrNull() ?: 0
        val wait = when { hrs > 0 -> "~${hrs}h ${mins}m baad"; mins > 0 -> "~${mins + 1} min baad"; h != null -> "1 minute baad"; else -> null }
        val daily = m.contains("per day", true) || m.contains("PerDay", true) || hrs > 0
        return if (daily) "Aaj ka free Gemini quota sab models pe khatam ho gaya (429). " + (wait?.let { "$it reset hoga" } ?: "Roz dopahar ~12:30-1:30 baje reset hota hai") +
            ". Tab tak ⋮ › Model mein 'flash-lite' chuno (uska quota bada hai), ya 🔁 Retry baad mein."
        else "Gemini abhi bahut requests le chuka hai (429). " + (wait ?: "1 minute baad") + " 🔁 Retry dabao."
    }

    // ------------------------------------------------------------------ highlighting (token ranges, rendered by the UI)
    enum class Tok { TAG, ATTR, STRING, COMMENT, KEYWORD, NUMBER, PROP }
    data class Span(val start: Int, val end: Int, val tok: Tok)

    private val JS_KW = Regex("\\b(const|let|var|function|return|if|else|for|while|do|switch|case|break|continue|new|class|extends|import|export|from|async|await|try|catch|finally|throw|typeof|instanceof|this|null|undefined|true|false|of|in|default)\\b")

    fun highlight(path: String, code: String, limit: Int = 60_000): List<Span> {
        val text = if (code.length > limit) code.substring(0, limit) else code
        val out = ArrayList<Span>()
        fun add(re: Regex, tok: Tok, group: Int = 0) { for (m in re.findAll(text)) { val r = m.groups[group]?.range ?: continue; out.add(Span(r.first, r.last + 1, tok)) } }
        val ext = path.substringAfterLast('.').lowercase(Locale.ROOT)
        when (ext) {
            "html", "htm", "svg", "xml" -> {
                add(Regex("</?[A-Za-z][A-Za-z0-9-]*|/?>"), Tok.TAG)
                add(Regex("\\s([a-zA-Z-:@]+)(?==)"), Tok.ATTR, 1)
                add(Regex("\"[^\"\\n]*\"|'[^'\\n]*'"), Tok.STRING)
                add(Regex("<!--.*?-->", RegexOption.DOT_MATCHES_ALL), Tok.COMMENT)
            }
            "css" -> {
                add(Regex("([a-z-]+)(?=\\s*:)"), Tok.PROP, 1)
                add(Regex("#[0-9a-fA-F]{3,8}\\b|\\b\\d+(?:\\.\\d+)?(?:px|rem|em|%|vh|vw|s|ms|deg)?\\b"), Tok.NUMBER)
                add(Regex("\"[^\"\\n]*\"|'[^'\\n]*'"), Tok.STRING)
                add(Regex("/\\*.*?\\*/", RegexOption.DOT_MATCHES_ALL), Tok.COMMENT)
            }
            else -> {
                add(JS_KW, Tok.KEYWORD)
                add(Regex("\\b\\d+(?:\\.\\d+)?\\b"), Tok.NUMBER)
                add(Regex("\"(?:\\\\.|[^\"\\\\\\n])*\"|'(?:\\\\.|[^'\\\\\\n])*'|`(?:\\\\.|[^`\\\\])*`"), Tok.STRING)
                add(Regex("//[^\\n]*|/\\*.*?\\*/", RegexOption.DOT_MATCHES_ALL), Tok.COMMENT)
            }
        }
        // later (strings/comments) win: drop spans that start inside a string/comment span
        val strong = out.filter { it.tok == Tok.STRING || it.tok == Tok.COMMENT }.sortedBy { it.start }
        return out.filter { s -> s.tok == Tok.STRING || s.tok == Tok.COMMENT || strong.none { it.start <= s.start && s.start < it.end } }
    }

    /** Case-insensitive match offsets for the code search box. */
    fun search(code: String, q: String): List<Int> {
        if (q.isBlank()) return emptyList()
        val out = ArrayList<Int>(); var i = code.indexOf(q, 0, ignoreCase = true)
        while (i >= 0 && out.size < 500) { out.add(i); i = code.indexOf(q, i + q.length, ignoreCase = true) }
        return out
    }
}
