package com.nishant.jarvis

import java.util.Locale

/**
 * v1.41 smarter EDITH generation (pure): design contract (file list + ids) → files in chunks (big apps don't get cut off) →
 * deterministic fixes (missing imports, string escapes) → self-review pass → v1.40 checker + cross-file consistency → repair ≤ 2 rounds.
 * Every model call goes through [Caller] (the AI Brain router), so any free provider can answer any step.
 */
object ForgePro {
    /** (role, system, user, maxTokens, accept) → answer. */
    fun interface Caller { fun call(role: FreeAi.Role, system: String, user: String, maxTok: Int, accept: ((String) -> Boolean)?): FreeAi.Answer }

    data class FileSpec(val path: String, val what: String)
    data class Contract(val name: String, val files: List<FileSpec>, val ids: Map<String, List<String>>, val perms: List<String>, val notes: String) {
        fun text(): String = buildString {
            append("App: $name\nFiles:\n"); files.forEach { append("- ${it.path}: ${it.what}\n") }
            if (ids.isNotEmpty()) { append("View ids (use EXACTLY these):\n"); ids.forEach { (l, v) -> append("- $l: ${v.joinToString(", ")}\n") } }
            if (perms.isNotEmpty()) append("Permissions: ${perms.joinToString(", ")}\n")
            if (notes.isNotBlank()) append("Shared rules: $notes\n")
        }.trim()
    }
    data class Out(val files: Map<String, String>, val perms: List<String>, val name: String, val say: String, val issues: List<Forge.Issue>,
                   val by: List<String>, val chunks: Int, val reviewed: Boolean, val reviewChanged: Boolean, val rounds: Int, val ruleFixes: List<String>, val ask: String? = null,
                   val uiScore: Int = -1, val uiNotes: List<String> = emptyList(), val uiRestyled: Boolean = false)

    // ------------------------------------------------------------------ prompts
    /** Extra rules (the mistakes free models make most) appended to v1.40's system prompt. */
    val EXTRA_RULES = """
COMPILER TRAPS (ecj -1.8 against android.jar — check every one):
- Import EVERY class you use (android.widget.Toast, android.view.View, android.content.Intent, android.content.SharedPreferences, java.util.ArrayList, org.json.JSONArray…). No wildcard imports.
- A local variable used inside an anonymous class / lambda must be final or effectively final; to change it, use a field or a final int[] holder.
- Checked exceptions: wrap JSONException / IOException / InterruptedException in try/catch.
- findViewById(...) cast must match the real widget in the layout (a TextView id cast to Button crashes).
- android:onClick="foo" in XML needs `public void foo(View v)` in that Activity.
- No method/field may be used before it exists in some file you write; keep names identical across files (ids, extras keys, class names).
- In strings.xml escape apostrophes as \' and use &amp; for &. No raw < in text.
- Do not use String.join on non-CharSequence lists, Java 9+ APIs (List.of, Map.of, String.repeat, isBlank, strip), or streams on older types.
- Every Activity has setContentView before findViewById.
""".trim()

    fun system(pkg: String, name: String, stack: AppStack = AppStack.JAVA_XML): String = Stacks.system(stack, pkg, name) + "\n\n" + Stacks.extraRules(stack) + (if (stack == AppStack.JAVA_XML) "" else "\n\n" + DesignKit.promptRules(stack)) +
        "\n\n" + DesignFloor.ANDROID   // v1.59 design floor (Hallmark idea, our words)

    fun contractPrompt(request: String, plan: Forge.Plan?, pkg: String, stack: AppStack = AppStack.JAVA_XML): String = buildString {
        val lang = when (stack) { AppStack.JAVA_XML -> "Java 8, plain android.*, no libraries"; AppStack.KOTLIN_XML -> "Kotlin + XML layouts, plain android.*, no libraries"; AppStack.COMPOSE -> "Kotlin + Jetpack Compose Material3, no XML layouts" }
        append("Nishant wants this Android app ($lang, package $pkg): \"").append(request).append("\"\n")
        if (plan != null) append("Approved plan:\n").append(plan.text()).append("\n")
        if (stack == AppStack.JAVA_XML) append("""
Design the project BEFORE coding. Reply with ONLY one JSON object, no prose:
{"name":"<1-3 word English app name>",
 "files":[{"path":"java/MainActivity.java","what":"<what it contains>"},{"path":"res/layout/activity_main.xml","what":"..."},{"path":"res/values/strings.xml","what":"..."}],
 "ids":{"activity_main":["btnAdd","listItems"]},
 "perms":["CAMERA"],
 "notes":"<shared names: SharedPreferences keys, Intent extra keys, model classes>"}
Rules: paths exactly java/<Class>.java, res/layout/<name>.xml, res/values/<name>.xml, res/drawable/<name>.xml, res/menu/<name>.xml. 3-12 files. MainActivity is the launcher. No manifest, no gradle.
""".trimEnd())
        else if (stack == AppStack.KOTLIN_XML) append("""
Design the project BEFORE coding. Reply with ONLY one JSON object, no prose:
{"name":"<1-3 word English app name>",
 "files":[{"path":"kotlin/MainActivity.kt","what":"<what it contains>"},{"path":"res/layout/activity_main.xml","what":"..."},{"path":"res/values/strings.xml","what":"..."}],
 "ids":{"activity_main":["btnAdd","listItems"]},
 "perms":["CAMERA"],
 "notes":"<shared names: SharedPreferences keys, Intent extra keys, model classes>"}
Rules: paths exactly kotlin/<Name>.kt, res/layout/<name>.xml, res/values/<name>.xml, res/drawable/<name>.xml, res/menu/<name>.xml. 3-12 files. MainActivity is the launcher. No manifest, no gradle.
""".trimEnd())
        else append("""
Design the project BEFORE coding. Reply with ONLY one JSON object, no prose:
{"name":"<1-3 word English app name>",
 "files":[{"path":"kotlin/MainActivity.kt","what":"<Activity + theme + App() composable>"},{"path":"kotlin/HomeScreen.kt","what":"..."},{"path":"res/values/strings.xml","what":"..."}],
 "ids":{},
 "perms":["CAMERA"],
 "notes":"<shared names: composable function names + parameters, SharedPreferences keys, data classes>"}
Rules: paths exactly kotlin/<Name>.kt (or res/values/<name>.xml). 1-8 files. No XML layouts, no manifest, no gradle.
""".trimEnd())
    }

    fun parseContract(text: String): Contract? {
        val j = JsonFix.obj(text) ?: return null
        val a = j.optJSONArray("files") ?: return null
        val files = (0 until a.length()).mapNotNull { i ->
            val o = a.optJSONObject(i); val p = (o?.optString("path") ?: a.optString(i)).trim().removePrefix("app/src/main/")
            val clean = cleanPath(p) ?: return@mapNotNull null
            FileSpec(clean, o?.optString("what").orEmpty().take(200))
        }.distinctBy { it.path }
        if (files.none { it.path.endsWith(".java") || it.path.endsWith(".kt") }) return null
        val ids = LinkedHashMap<String, List<String>>()
        j.optJSONObject("ids")?.let { o -> o.keys().forEach { k -> val v = o.optJSONArray(k); if (v != null) ids[k] = (0 until v.length()).map { v.optString(it) }.filter { Regex("^[a-zA-Z_][a-zA-Z0-9_]*$").matches(it) } } }
        val perms = j.optJSONArray("perms")?.let { p -> (0 until p.length()).map { p.optString(it) } }.orEmpty().filter { it.isNotBlank() && !it.equals("none", true) }
        return Contract(j.optString("name").trim().take(28), files.take(14), ids, perms, j.optString("notes").take(600))
    }

    fun cleanPath(p0: String): String? {
        val p = p0.trim().trim('/', '"', '\'')
        val java = Regex("^(?:java/)?(?:[\\w/]*/)?([A-Z][A-Za-z0-9_]*)\\.java$").find(p)
        if (java != null) return "java/" + java.groupValues[1] + ".java"
        val kt = Regex("^(?:(?:java|kotlin)/)?(?:[\\w/]*/)?([A-Za-z][A-Za-z0-9_]*)\\.kt$").find(p)
        if (kt != null) return "kotlin/" + kt.groupValues[1] + ".kt"
        if (Regex("^res/(?:layout|values|drawable|menu|xml)(?:-[a-z0-9]+)?/[a-z0-9_]+\\.xml$").matches(p)) return p
        return null
    }

    /** Resources first (one chunk), then Java — 1 file per chunk when the app is big, everything at once when it's small (≤ 4 files). */
    fun chunks(c: Contract): List<List<String>> {
        val paths = c.files.map { it.path }
        if (paths.size <= 4) return listOf(paths)
        val res = paths.filter { it.startsWith("res/") }.sortedBy { if (it.startsWith("res/values")) 0 else 1 }
        val java = paths.filter { it.endsWith(".java") || it.endsWith(".kt") }.sortedBy { if (it == "java/MainActivity.java" || it == "kotlin/MainActivity.kt") 1 else 0 }   // helpers/models first, screens use them
        val out = ArrayList<List<String>>()
        if (res.isNotEmpty()) out.add(res)
        java.forEach { out.add(listOf(it)) }
        return out
    }

    fun fewShot(tp: Forge.Template?, budget0: Int = 4500): String {
        if (tp == null) return ""
        val budget = if (tp.stack == AppStack.JAVA_XML) budget0 else maxOf(budget0, 11_000)   // v1.42: one whole Kotlin / Compose screen
        val files = Forge.render(tp, tp.title, "com.nishant.example", tp.color)
        val pick = files.entries.filter { it.key.endsWith(".java") || it.key.endsWith(".kt") || it.key.contains("/layout/") }.sortedBy { if (it.key.endsWith("MainActivity.java") || it.key.endsWith("MainActivity.kt")) 0 else if (it.key.contains("activity_main")) 1 else 2 }
        val sb = StringBuilder("EXAMPLE — a verified app (\"${tp.title}\") that compiled first time in CodeAssist. Copy its STYLE (imports, setTheme, prefs, listeners), not its features:\n")
        for ((k, v) in pick) {
            val s = Forge.shortPath(k) ?: continue
            if (sb.length + v.length > budget) continue
            sb.append("<<<FILE ").append(s).append(">>>\n").append(v.trimEnd()).append("\n<<<END>>>\n")
        }
        return sb.toString()
    }

    fun chunkPrompt(request: String, c: Contract, want: List<String>, done: Map<String, String>, example: String, budget: Int = 26_000): String = buildString {
        if (example.isNotBlank()) append(example).append("\n")
        append("Build this app: \"").append(request).append("\"\nDesign contract (follow exactly):\n").append(c.text()).append("\n")
        val shown = done.entries.filter { !DesignKit.isKitPath(it.key) && Forge.shortPath(it.key)?.let { s -> s != "res/values/forge_app.xml" && s != "res/drawable/ic_launcher.xml" } == true }
        if (shown.isNotEmpty()) {
            append("\nFiles ALREADY written (use their ids / names / methods exactly; do not resend them):\n")
            for ((k, v) in shown.sortedBy { if (it.key.endsWith(".java") || it.key.endsWith(".kt")) 1 else 0 }) {
                val s = Forge.shortPath(k)!!
                if (length + v.length > budget) { append("<<<FILE $s>>> (exists)\n"); continue }
                append("<<<FILE ").append(s).append(">>>\n").append(v.trimEnd()).append("\n<<<END>>>\n")
            }
        }
        append("\nNow write ONLY these complete files: ").append(want.joinToString(", ")).append(". Use the OUTPUT FORMAT (<<<NAME>>>, <<<PERMS>>>, <<<SAY>>> then <<<FILE …>>> blocks).")
    }

    fun reviewPrompt(files: Map<String, String>, pkg: String, stack: AppStack = AppStack.JAVA_XML): String = buildString {
        when (stack) {
            AppStack.JAVA_XML -> {
                append("You are reviewing an Android project (package $pkg) BEFORE it is compiled by ecj -1.8 + aapt2 in CodeAssist. Go file by file and check:\n")
                append("1) every class used is imported or in the same package; 2) every method/field/constructor called exists with that exact signature; 3) R.id / R.layout / R.string names exist in the XML; ")
                append("4) findViewById casts match the widget types; 5) checked exceptions are caught; 6) variables used in anonymous classes are final/effectively final; 7) braces, semicolons, generics; 8) XML is valid, strings escaped; 9) Java 8 only, no libraries.\n")
            }
            AppStack.KOTLIN_XML -> {
                append("You are reviewing a Kotlin + XML Android project (package $pkg) BEFORE CodeAssist's Kotlin compiler + aapt2 build it. Go file by file and check:\n")
                append("1) every Android class used is imported (no R import, no kotlinx.android.synthetic); 2) every function/property called exists with that signature; 3) R.id / R.layout / R.string names exist in the XML; ")
                append("4) findViewById<T> types match the widgets; 5) nullability (String? vs String) compiles; 6) no Java syntax (new, static, casts in parentheses); 7) braces / parentheses / generics; 8) XML valid, strings escaped; 9) only android.* + Kotlin stdlib, no androidx/kotlinx, no kapt.\n")
            }
            AppStack.COMPOSE -> {
                append("You are reviewing a Kotlin + Jetpack Compose (Material3) Android project (package $pkg) BEFORE CodeAssist's Kotlin + Compose compiler builds it. Go file by file and check:\n")
                append("1) every Compose / Android name is imported explicitly (Modifier, dp, Column, Text, remember, getValue/setValue for 'by' …); 2) every composable call is inside a @Composable function; 3) functions/parameters called exist with those names; ")
                append("4) MainActivity : ComponentActivity() with setContent { }; 5) Material3 only (no androidx.compose.material.*, no Icons.*); 6) Modifier.weight only in Row/Column; 7) braces / parentheses / lambdas; 8) Color is androidx.compose.ui.graphics.Color; 9) no kapt, no other libraries.\n")
            }
        }
        append("If everything compiles, reply exactly <<<OK>>>. Otherwise reply ONLY with <<<PATCH …>>> or full <<<FILE …>>> blocks that fix the problems (no new features).\n\nFiles:\n")
        for ((k, v) in files.entries.sortedBy { (if (it.key.endsWith(".java")) "0" else "1") + it.key }) {
            val s = Forge.shortPath(k) ?: continue
            if (s == "res/values/forge_app.xml" || s == "res/drawable/ic_launcher.xml") continue
            if (DesignKit.isKitPath(k)) { append("<<<FILE $s>>> (Friday Design Kit — exists and is correct, do not review or resend)\n"); continue }
            append("<<<FILE ").append(s).append(">>>\n").append(v.trimEnd()).append("\n<<<END>>>\n")
        }
    }

    // ------------------------------------------------------------------ pipeline
    /**
     * Fresh app: contract → chunks → polish. Falls back to v1.40's single-shot prompt when no provider gives a usable contract.
     * [project0] = scaffold project (pkg, accent, name). [example] = few-shot text from a verified template.
     */
    fun build(request: String, plan: Forge.Plan?, project0: Forge.Project, example: String, caller: Caller, status: (String) -> Unit = {}): Out {
        val pkg = project0.pkg
        val stack = project0.stack
        val by = ArrayList<String>()
        status("Design bana rahi hoon (files + ids, ${stack.label})…")
        val contract = try {
            val a = caller.call(FreeAi.Role.PLAN, "You are Friday, a senior Android architect. Reply with JSON only.", contractPrompt(request, plan, pkg, stack), 2500) { parseContract(it) != null }
            by.add("Plan: " + a.by()); parseContract(a.text)
        } catch (e: EdithGen.Cancelled) { throw e } catch (_: Exception) { null }
        var name = plan?.name ?: contract?.name?.takeIf { it.isNotBlank() } ?: project0.name
        var files: Map<String, String> = project0.files
        var perms = (plan?.perms ?: emptyList()) + (contract?.perms ?: emptyList()).mapNotNull { Forge.cleanPerm(it) }
        var say = ""; var ask: String? = null
        var nChunks = 0
        val sys = system(pkg, name, stack)
        if (contract == null) {
            status("Friday likh raha hai…")
            val a = caller.call(FreeAi.Role.CODE, sys, (if (example.isNotBlank()) example + "\n" else "") + Forge.buildPrompt(request, plan, stack), 16000) { Forge.parseReply(it, pkg).ops.isNotEmpty() || it.contains("<<<ASK") }
            by.add("Code: " + a.by()); nChunks = 1
            val r = Forge.parseReply(a.text, pkg)
            if (r.ops.isEmpty() && r.ask != null) return Out(files, perms, name, "", emptyList(), by, 1, false, false, 0, emptyList(), r.ask)
            files = Forge.apply(files, r.ops).files; say = r.say; if (r.perms.isNotEmpty()) perms = r.perms; r.name?.let { if (plan == null) name = it }
            val missing = r.cutOff
            if (missing.isNotEmpty()) files = regen(request, Contract(name, missing.mapNotNull { Forge.shortPath(it) ?: cleanPath(it) }.map { FileSpec(it, "complete file (was cut off)") }, emptyMap(), emptyList(), ""), files, pkg, name, example, caller, by, status, stack = stack)
        } else {
            val cs = chunks(contract)
            for ((ci, want) in cs.withIndex()) {
                status("Friday likh raha hai ${ci + 1}/${cs.size}: ${want.joinToString(", ") { it.substringAfterLast('/') }.take(60)}")
                val a = caller.call(FreeAi.Role.CODE, sys, chunkPrompt(request, contract, want, files, if (want.any { it.endsWith(".java") || it.endsWith(".kt") }) example else ""), if (want.size > 1) 12000 else 9000) { Forge.parseReply(it, pkg).ops.isNotEmpty() }
                by.add("Code ${ci + 1}/${cs.size}: " + a.by()); nChunks++
                val r = Forge.parseReply(a.text, pkg)
                files = Forge.apply(files, r.ops).files
                if (say.isBlank()) say = r.say
                if (r.perms.isNotEmpty()) perms = (perms + r.perms).distinct()
                val cut = r.cutOff.mapNotNull { Forge.shortPath(it) ?: cleanPath(it) } + want.filter { w -> files.keys.none { Forge.shortPath(it) == w } }
                if (cut.isNotEmpty()) files = regen(request, contract.copy(files = contract.files), files, pkg, name, example, caller, by, status, cut.distinct(), stack)
            }
        }
        return polish(files, pkg, name, project0.accent, perms.distinct(), say, caller, by, nChunks, status, stack = stack)
    }

    /** One file per call for files that were cut off / missing. */
    private fun regen(request: String, c: Contract, files0: Map<String, String>, pkg: String, name: String, example: String, caller: Caller,
                      by: MutableList<String>, status: (String) -> Unit, only: List<String>? = null, stack: AppStack = AppStack.JAVA_XML): Map<String, String> {
        var files = files0
        for (w in (only ?: c.files.map { it.path })) {
            status("$w poori dobara likh rahi hoon…")
            try {
                val a = caller.call(FreeAi.Role.CODE, system(pkg, name, stack), chunkPrompt(request, c, listOf(w), files, ""), 9000) { Forge.parseReply(it, pkg).ops.isNotEmpty() }
                by.add("Code (${w.substringAfterLast('/')}): " + a.by())
                files = Forge.apply(files, Forge.parseReply(a.text, pkg).ops).files
            } catch (e: EdithGen.Cancelled) { throw e } catch (_: Exception) {}
        }
        return files
    }

    /**
     * Shared tail for builds, edits and fixes: rule fixes → normalize → self-review (FIX role) → normalize → checker + consistency →
     * up to 2 repair rounds. Never throws for a failed review/repair (the checker result is reported honestly).
     */
    fun polish(files0: Map<String, String>, pkg: String, name: String, accent: String, perms0: List<String>, say: String, caller: Caller,
               by0: List<String> = emptyList(), chunks: Int = 0, status: (String) -> Unit = {}, review: Boolean = true, maxRounds: Int = 2, stack: AppStack = AppStack.JAVA_XML): Out {
        val by = ArrayList(by0); val ruleFixes = ArrayList<String>()
        var perms = perms0
        fun tidy(f: Map<String, String>): Map<String, String> { val (x, notes) = Rules.fix(f, pkg, stack); ruleFixes.addAll(notes); return Forge.normalize(x, pkg, name, accent, perms, stack) }
        var files = tidy(files0)
        var reviewed = false; var reviewChanged = false
        if (review) {
            status("Friday apna code khud check kar raha hai (self-review)…")
            try {
                val a = caller.call(FreeAi.Role.FIX, system(pkg, name, stack), reviewPrompt(files, pkg, stack) + UiLint.reviewAddon(UiLint.check(files, stack), stack), 9000) { it.contains("<<<OK") || Forge.parseReply(it, pkg).ops.isNotEmpty() }
                by.add("Review: " + a.by()); reviewed = true
                if (!a.text.contains("<<<OK")) {
                    val r = Forge.parseReply(a.text, pkg)
                    val ap = Forge.apply(files, r.ops)
                    if (ap.changed.isNotEmpty()) {
                        val cand = tidy(ap.files)
                        // keep the review only if it doesn't make things worse
                        if (allIssues(cand, pkg, stack).size <= allIssues(files, pkg, stack).size) { files = cand; reviewChanged = true; if (r.perms.isNotEmpty()) perms = (perms + r.perms).distinct() }
                    }
                }
            } catch (e: EdithGen.Cancelled) { throw e } catch (_: Exception) {}
        }
        var issues = allIssues(files, pkg, stack)
        var rounds = 0
        while (issues.isNotEmpty() && rounds < maxRounds) {
            rounds++
            status("Friday galti theek kar raha hai (round $rounds/$maxRounds, ${issues.size} cheez)…")
            try {
                val tmp = Forge.Project("tmp", name, pkg, accent, files, perms, null, emptyList(), emptyList(), 0L, 0L, stack = stack)
                val a = caller.call(FreeAi.Role.FIX, system(pkg, name, stack), Forge.filesForPrompt(tmp) + "\n" + Forge.repairPrompt(issues), 9000) { Forge.parseReply(it, pkg).ops.isNotEmpty() }
                by.add("Repair $rounds: " + a.by())
                val r = Forge.parseReply(a.text, pkg)
                if (r.perms.isNotEmpty()) perms = (perms + r.perms).distinct()
                files = tidy(Forge.apply(files, r.ops).files)
                issues = allIssues(files, pkg, stack)
            } catch (e: EdithGen.Cancelled) { throw e } catch (_: Exception) { break }
        }
        // v1.44 UI quality pass: the app must look premium, not basic. Design findings go to the reviewer → deterministic kit pass.
        var uiRestyled = false
        fun kitPass() {
            val fx = UiFix.apply(files, stack)
            if (fx.notes.isNotEmpty()) {
                val cand = tidy(fx.files); val ci = allIssues(cand, pkg, stack)
                if (ci.count { it.error } <= issues.count { it.error }) { files = cand; issues = ci; ruleFixes.addAll(fx.notes.map { "UI: $it" }) }
            }
        }
        // (the design findings rode along in the review call above — no extra AI call; free-model quota matters)
        val uiBefore = if (review) UiLint.score(UiLint.check(files, stack)) else -1
        if (review) kitPass()
        var ui = if (review) UiLint.check(files, stack) else emptyList()
        uiRestyled = review && reviewChanged && UiLint.score(ui) > uiBefore
        if (review) ui = UiLint.check(files, stack)
        return Out(files, perms, name, say, issues, by, chunks, reviewed, reviewChanged, rounds, ruleFixes.distinct(),
            uiScore = if (review) UiLint.score(ui) else -1, uiNotes = ui.map { it.msg }, uiRestyled = uiRestyled)
    }

    fun allIssues(files: Map<String, String>, pkg: String, stack: AppStack = AppStack.JAVA_XML): List<Forge.Issue> =
        (Forge.errors(Forge.validate(files, pkg, stack)) + Consistency.check(files, pkg) +
            UiLint.check(files, stack).filter { it.error }.map { Forge.Issue(it.file, it.msg) }).distinctBy { it.path + "|" + it.msg }
}

/** Deterministic fixes free models need most often (no AI call): missing imports, unescaped ' and & in values XML. */
object Rules {
    val KNOWN: Map<String, String> = linkedMapOf(
        "Activity" to "android.app.Activity", "AlertDialog" to "android.app.AlertDialog", "ProgressDialog" to "android.app.ProgressDialog", "DatePickerDialog" to "android.app.DatePickerDialog",
        "TimePickerDialog" to "android.app.TimePickerDialog", "NotificationManager" to "android.app.NotificationManager", "PendingIntent" to "android.app.PendingIntent", "AlarmManager" to "android.app.AlarmManager",
        "Intent" to "android.content.Intent", "Context" to "android.content.Context", "SharedPreferences" to "android.content.SharedPreferences", "DialogInterface" to "android.content.DialogInterface",
        "ClipboardManager" to "android.content.ClipboardManager", "ClipData" to "android.content.ClipData", "ContentValues" to "android.content.ContentValues", "IntentFilter" to "android.content.IntentFilter",
        "BroadcastReceiver" to "android.content.BroadcastReceiver", "PackageManager" to "android.content.pm.PackageManager", "Manifest" to "android.Manifest",
        "Bundle" to "android.os.Bundle", "Handler" to "android.os.Handler", "Looper" to "android.os.Looper", "Build" to "android.os.Build", "CountDownTimer" to "android.os.CountDownTimer",
        "SystemClock" to "android.os.SystemClock", "Vibrator" to "android.os.Vibrator", "VibrationEffect" to "android.os.VibrationEffect", "Environment" to "android.os.Environment",
        "Uri" to "android.net.Uri", "Cursor" to "android.database.Cursor", "SQLiteDatabase" to "android.database.sqlite.SQLiteDatabase", "SQLiteOpenHelper" to "android.database.sqlite.SQLiteOpenHelper",
        "View" to "android.view.View", "ViewGroup" to "android.view.ViewGroup", "LayoutInflater" to "android.view.LayoutInflater", "Gravity" to "android.view.Gravity", "Menu" to "android.view.Menu",
        "MenuItem" to "android.view.MenuItem", "MenuInflater" to "android.view.MenuInflater", "KeyEvent" to "android.view.KeyEvent", "MotionEvent" to "android.view.MotionEvent", "WindowManager" to "android.view.WindowManager",
        "Window" to "android.view.Window", "InputMethodManager" to "android.view.inputmethod.InputMethodManager", "EditorInfo" to "android.view.inputmethod.EditorInfo",
        "AlphaAnimation" to "android.view.animation.AlphaAnimation", "Animation" to "android.view.animation.Animation", "AnimationUtils" to "android.view.animation.AnimationUtils",
        "Toast" to "android.widget.Toast", "Button" to "android.widget.Button", "TextView" to "android.widget.TextView", "EditText" to "android.widget.EditText", "ImageView" to "android.widget.ImageView",
        "ImageButton" to "android.widget.ImageButton", "CheckBox" to "android.widget.CheckBox", "RadioButton" to "android.widget.RadioButton", "RadioGroup" to "android.widget.RadioGroup", "Switch" to "android.widget.Switch",
        "ToggleButton" to "android.widget.ToggleButton", "SeekBar" to "android.widget.SeekBar", "ProgressBar" to "android.widget.ProgressBar", "RatingBar" to "android.widget.RatingBar", "Spinner" to "android.widget.Spinner",
        "ListView" to "android.widget.ListView", "GridView" to "android.widget.GridView", "AdapterView" to "android.widget.AdapterView", "ArrayAdapter" to "android.widget.ArrayAdapter", "BaseAdapter" to "android.widget.BaseAdapter",
        "SimpleAdapter" to "android.widget.SimpleAdapter", "LinearLayout" to "android.widget.LinearLayout", "FrameLayout" to "android.widget.FrameLayout", "RelativeLayout" to "android.widget.RelativeLayout",
        "ScrollView" to "android.widget.ScrollView", "HorizontalScrollView" to "android.widget.HorizontalScrollView", "TableLayout" to "android.widget.TableLayout", "TableRow" to "android.widget.TableRow",
        "GridLayout" to "android.widget.GridLayout", "CompoundButton" to "android.widget.CompoundButton", "Chronometer" to "android.widget.Chronometer", "NumberPicker" to "android.widget.NumberPicker",
        "DatePicker" to "android.widget.DatePicker", "TimePicker" to "android.widget.TimePicker", "VideoView" to "android.widget.VideoView", "MediaController" to "android.widget.MediaController",
        "WebView" to "android.webkit.WebView", "WebViewClient" to "android.webkit.WebViewClient", "TextWatcher" to "android.text.TextWatcher", "Editable" to "android.text.Editable",
        "InputType" to "android.text.InputType", "TextUtils" to "android.text.TextUtils", "Html" to "android.text.Html", "Log" to "android.util.Log", "TypedValue" to "android.util.TypedValue",
        "DisplayMetrics" to "android.util.DisplayMetrics", "Color" to "android.graphics.Color", "Canvas" to "android.graphics.Canvas", "Paint" to "android.graphics.Paint", "Bitmap" to "android.graphics.Bitmap",
        "BitmapFactory" to "android.graphics.BitmapFactory", "RectF" to "android.graphics.RectF", "Rect" to "android.graphics.Rect", "Typeface" to "android.graphics.Typeface", "Matrix" to "android.graphics.Matrix",
        "LinearGradient" to "android.graphics.LinearGradient", "Shader" to "android.graphics.Shader", "Drawable" to "android.graphics.drawable.Drawable", "GradientDrawable" to "android.graphics.drawable.GradientDrawable",
        "ColorDrawable" to "android.graphics.drawable.ColorDrawable", "ValueAnimator" to "android.animation.ValueAnimator", "ObjectAnimator" to "android.animation.ObjectAnimator",
        "MediaPlayer" to "android.media.MediaPlayer", "MediaRecorder" to "android.media.MediaRecorder", "AudioManager" to "android.media.AudioManager", "ToneGenerator" to "android.media.ToneGenerator",
        "CameraManager" to "android.hardware.camera2.CameraManager", "SensorManager" to "android.hardware.SensorManager", "Sensor" to "android.hardware.Sensor", "SensorEvent" to "android.hardware.SensorEvent",
        "SensorEventListener" to "android.hardware.SensorEventListener", "TextToSpeech" to "android.speech.tts.TextToSpeech", "RecognizerIntent" to "android.speech.RecognizerIntent",
        "MediaStore" to "android.provider.MediaStore", "ContactsContract" to "android.provider.ContactsContract",
        "ArrayList" to "java.util.ArrayList", "List" to "java.util.List", "HashMap" to "java.util.HashMap", "Map" to "java.util.Map", "HashSet" to "java.util.HashSet", "Set" to "java.util.Set",
        "LinkedList" to "java.util.LinkedList", "LinkedHashMap" to "java.util.LinkedHashMap", "Iterator" to "java.util.Iterator", "Collections" to "java.util.Collections", "Arrays" to "java.util.Arrays",
        "Random" to "java.util.Random", "Calendar" to "java.util.Calendar", "Date" to "java.util.Date", "Locale" to "java.util.Locale", "TimeZone" to "java.util.TimeZone", "Comparator" to "java.util.Comparator",
        "UUID" to "java.util.UUID", "Objects" to "java.util.Objects", "Stack" to "java.util.Stack", "SimpleDateFormat" to "java.text.SimpleDateFormat", "DecimalFormat" to "java.text.DecimalFormat",
        "NumberFormat" to "java.text.NumberFormat", "TimeUnit" to "java.util.concurrent.TimeUnit", "Executors" to "java.util.concurrent.Executors", "ExecutorService" to "java.util.concurrent.ExecutorService",
        "Pattern" to "java.util.regex.Pattern", "Matcher" to "java.util.regex.Matcher", "File" to "java.io.File", "FileOutputStream" to "java.io.FileOutputStream", "FileInputStream" to "java.io.FileInputStream",
        "IOException" to "java.io.IOException", "InputStream" to "java.io.InputStream", "OutputStream" to "java.io.OutputStream", "BufferedReader" to "java.io.BufferedReader", "InputStreamReader" to "java.io.InputStreamReader",
        "URL" to "java.net.URL", "HttpURLConnection" to "java.net.HttpURLConnection", "JSONObject" to "org.json.JSONObject", "JSONArray" to "org.json.JSONArray", "JSONException" to "org.json.JSONException")

    val JAVA_LANG = setOf("String", "StringBuilder", "StringBuffer", "Integer", "Long", "Double", "Float", "Boolean", "Character", "Byte", "Short", "Math", "Thread", "Runnable", "Object",
        "Exception", "RuntimeException", "IllegalArgumentException", "IllegalStateException", "NumberFormatException", "NullPointerException", "ArithmeticException", "IndexOutOfBoundsException",
        "ArrayIndexOutOfBoundsException", "ClassCastException", "UnsupportedOperationException", "InterruptedException", "Throwable", "Error", "System", "Class", "Iterable", "Comparable",
        "CharSequence", "Number", "Void", "Enum", "Override", "Deprecated", "SuppressWarnings", "Runtime", "SecurityException", "OutOfMemoryError", "AutoCloseable", "Process", "R")

    /** Code without comments / string & char literals (so words inside them don't count). */
    fun code(src: String): String = src.replace(Regex("/\\*[\\s\\S]*?\\*/"), " ").replace(Regex("//[^\\n]*"), " ")
        .replace(Regex("\"(?:\\\\.|[^\"\\\\\\n])*\""), "\"\"").replace(Regex("'(?:\\\\.|[^'\\\\\\n])'"), "' '")

    fun declared(files: Map<String, String>): Set<String> = files.filterKeys { it.endsWith(".java") }.values
        .flatMap { v -> Regex("\\b(?:class|interface|enum)\\s+([A-Z][A-Za-z0-9_]*)").findAll(code(v)).map { it.groupValues[1] }.toList() }.toSet() + Stacks.ktDeclared(files)

    fun imports(src: String): List<String> = Regex("(?m)^\\s*import\\s+(?:static\\s+)?([\\w.]+(?:\\.\\*)?)\\s*;").findAll(src).map { it.groupValues[1] }.toList()

    fun fix(files: Map<String, String>, pkg: String, stack: AppStack = AppStack.JAVA_XML): Pair<Map<String, String>, List<String>> {
        val out = LinkedHashMap(files); val notes = ArrayList<String>()
        val local = declared(files)
        val ktStack = if (stack.kotlin) stack else Stacks.detect(files)
        for ((k, v) in files) {
            if (k.endsWith(".kt")) {
                val (nv, added) = Stacks.fixKotlin(v, local, ktStack)
                if (added.isNotEmpty()) { out[k] = nv; notes.add("${k.substringAfterLast('/')}: ${added.joinToString(", ")}") }
            } else if (k.endsWith(".java")) {
                val (nv, added) = addImports(v, local)
                if (added.isNotEmpty()) { out[k] = nv; notes.add("${k.substringAfterLast('/')}: import ${added.joinToString(", ")}") }
            } else if (Regex("/res/values[^/]*/[^/]+\\.xml$").containsMatchIn(k)) {
                val nv = escapeStrings(v)
                if (nv != v) { out[k] = nv; notes.add("${k.substringAfterLast('/')}: ' aur & escape") }
            }
        }
        return out to notes
    }

    fun addImports(src: String, local: Set<String>): Pair<String, List<String>> {
        val c = code(src)
        val imps = imports(src)
        val wild = imps.filter { it.endsWith(".*") }.map { it.removeSuffix(".*") }
        val simple = imps.filter { !it.endsWith(".*") }.map { it.substringAfterLast('.') }.toSet()
        val need = ArrayList<String>()
        for ((n, fq) in KNOWN) {
            if (n in local || n in simple) continue
            if (wild.contains(fq.substringBeforeLast('.'))) continue
            // used as a type / static / constructor (not as a member like foo.View or a method name View())
            if (Regex("(?<![\\w.])$n(?=\\s*[.<\\[]|\\s+[a-z_][\\w]*\\s*[=;,)(:]|\\s*\\)\\s*[\\w(]|\\s*\\.\\.\\.|\\s*>)").containsMatchIn(c) || Regex("\\bnew\\s+$n\\b|\\b(?:extends|implements)\\s+(?:[\\w.,\\s]*\\b)?$n\\b|\\b$n\\.class\\b|\\(\\s*$n\\s*\\)").containsMatchIn(c)) need.add(fq)
        }
        if (need.isEmpty()) return src to emptyList()
        val lines = need.joinToString("") { "import $it;\n" }
        val m = Regex("(?m)^\\s*package\\s+[\\w.]+\\s*;[^\\n]*\\n").find(src)
        val nv = if (m != null) src.substring(0, m.range.last + 1) + "\n" + lines + src.substring(m.range.last + 1) else lines + src
        return nv to need.map { it.substringAfterLast('.') }
    }

    /** aapt2 refuses an unescaped ' in a string and a raw & anywhere. */
    fun escapeStrings(xml: String): String {
        var x = xml.replace(Regex("&(?!(?:amp|lt|gt|quot|apos|#\\d+|#x[0-9a-fA-F]+);)"), "&amp;")
        x = Regex("(<(string|item)\\b[^>]*>)([\\s\\S]*?)(</\\2>)").replace(x) { m ->
            val body = m.groupValues[3]
            if (body.trim().startsWith("\"") && body.trim().endsWith("\"")) m.value
            else m.groupValues[1] + body.replace(Regex("(?<!\\\\)'"), "\\\\'") + m.groupValues[4]
        }
        return x
    }
}

/** Cross-file checks the v1.40 checker didn't do: imports of missing project classes, unknown classes, findViewById casts, android:onClick methods. */
object Consistency {
    private val WIDGET_PARENT = mapOf("Button" to "TextView", "EditText" to "TextView", "CheckBox" to "CompoundButton", "RadioButton" to "CompoundButton", "Switch" to "CompoundButton",
        "ToggleButton" to "CompoundButton", "CompoundButton" to "Button", "ImageButton" to "ImageView", "TextView" to "View", "ImageView" to "View", "ListView" to "AdapterView",
        "GridView" to "AdapterView", "Spinner" to "AdapterView", "AdapterView" to "ViewGroup", "LinearLayout" to "ViewGroup", "FrameLayout" to "ViewGroup", "RelativeLayout" to "ViewGroup",
        "ScrollView" to "FrameLayout", "HorizontalScrollView" to "FrameLayout", "TableLayout" to "LinearLayout", "TableRow" to "LinearLayout", "RadioGroup" to "LinearLayout", "GridLayout" to "ViewGroup",
        "ViewGroup" to "View", "SeekBar" to "ProgressBar", "RatingBar" to "ProgressBar", "ProgressBar" to "View", "Chronometer" to "TextView", "VideoView" to "SurfaceView", "SurfaceView" to "View",
        "WebView" to "ViewGroup", "NumberPicker" to "LinearLayout")
    private fun isA(actual: String, want: String): Boolean { var a: String? = actual; var n = 0; while (a != null && n < 10) { if (a == want) return true; a = WIDGET_PARENT[a]; n++ }; return false }

    fun check(files: Map<String, String>, pkg: String): List<Forge.Issue> {
        val out = ArrayList<Forge.Issue>()
        val local = Rules.declared(files)
        // id → widget tag (simple name) from layouts
        val idTag = HashMap<String, String>()
        val onClick = ArrayList<Triple<String, String, String>>()   // layout, method, path
        for ((k, v) in files) if (k.contains("/res/layout") && k.endsWith(".xml")) {
            Regex("<([A-Za-z][\\w.]*)\\b([^>]*)>").findAll(v).forEach { m ->
                val tag = m.groupValues[1].substringAfterLast('.')
                Regex("android:id\\s*=\\s*\"@\\+?id/(\\w+)\"").find(m.groupValues[2])?.let { idTag[it.groupValues[1]] = tag }
                Regex("android:onClick\\s*=\\s*\"(\\w+)\"").find(m.groupValues[2])?.let { onClick.add(Triple(k.substringAfterLast('/').removeSuffix(".xml"), it.groupValues[1], k)) }
            }
        }
        val java = files.filterKeys { it.endsWith(".java") }
        for ((k, v) in java) {
            val c = Rules.code(v)
            val imps = Rules.imports(v)
            for (imp in imps) if (imp.startsWith("$pkg.") && !imp.endsWith(".*") && imp.removePrefix("$pkg.").substringBefore('.') !in local && imp.substringAfterLast('.') != "R")
                out.add(Forge.Issue(k, "import $imp — ye class project mein nahi hai"))
            val hasWild = imps.any { it.endsWith(".*") }
            val simple = imps.map { it.substringAfterLast('.') }.toSet()
            if (!hasWild) {
                val used = LinkedHashSet<String>()
                Regex("\\bnew\\s+([A-Z]\\w*)\\s*[(<\\[]|\\b(?:extends|implements)\\s+([A-Z]\\w*)|\\b([A-Z]\\w*)\\.class\\b").findAll(c).forEach { m -> m.groupValues.drop(1).firstOrNull { it.isNotEmpty() }?.let { used.add(it) } }
                for (u in used) if (u !in local && u !in simple && u !in Rules.JAVA_LANG && u !in Rules.KNOWN.keys)
                    out.add(Forge.Issue(k, "class $u ka import nahi hai / project mein nahi hai"))
            }
            Regex("\\(\\s*([A-Z]\\w*)\\s*\\)\\s*(?:\\w+\\.)?findViewById\\s*\\(\\s*R\\.id\\.(\\w+)\\s*\\)").findAll(c).forEach { m ->
                val cast = m.groupValues[1]; val tag = idTag[m.groupValues[2]] ?: return@forEach
                if (cast != "View" && tag in WIDGET_PARENT && cast in WIDGET_PARENT && !isA(tag, cast))
                    out.add(Forge.Issue(k, "R.id.${m.groupValues[2]} layout mein <$tag> hai par ($cast) cast kiya — app crash karegi"))
            }
        }
        // v1.42 Kotlin: findViewById<T>(R.id.x) / findViewById(R.id.x) as T must match the widget
        val kts = files.filterKeys { it.endsWith(".kt") }
        for ((k, v) in kts) {
            val c = Stacks.ktCode(Forge.stripComments(v))
            Regex("findViewById\\s*<\\s*([A-Z]\\w*)\\s*>\\s*\\(\\s*R\\.id\\.(\\w+)\\s*\\)|findViewById\\s*\\(\\s*R\\.id\\.(\\w+)\\s*\\)\\s*as\\??\\s*([A-Z]\\w*)").findAll(c).forEach { m ->
                val cast = m.groupValues[1].ifEmpty { m.groupValues[4] }; val id = m.groupValues[2].ifEmpty { m.groupValues[3] }
                val tag = idTag[id] ?: return@forEach
                if (cast != "View" && tag in WIDGET_PARENT && cast in WIDGET_PARENT && !isA(tag, cast))
                    out.add(Forge.Issue(k, "R.id.$id layout mein <$tag> hai par <$cast> liya — app crash karegi"))
            }
        }
        for ((layout, method, path) in onClick) {
            val ktUsers = kts.filter { Stacks.ktCode(it.value).contains("R.layout.$layout") }
            if (ktUsers.isNotEmpty()) {
                if (ktUsers.none { Regex("\\bfun\\s+$method\\s*\\(\\s*\\w+\\s*:\\s*(?:android\\.view\\.)?View\\??\\s*\\)").containsMatchIn(it.value) })
                    out.add(Forge.Issue(path, "android:onClick=\"$method\" ke liye Activity mein fun $method(v: View) nahi hai"))
                continue
            }
            val users = java.filter { Rules.code(it.value).contains("R.layout.$layout") }
            if (users.isNotEmpty() && users.none { Regex("public\\s+void\\s+$method\\s*\\(\\s*(?:final\\s+)?(?:android\\.view\\.)?View\\s+\\w+\\s*\\)").containsMatchIn(it.value) })
                out.add(Forge.Issue(path, "android:onClick=\"$method\" ke liye Activity mein public void $method(View v) nahi hai"))
        }
        return out
    }
}


/**
 * v1.41 `.caproj` — CodeAssist's own share package (read from its source, tyron12233/CodeAssist v3.34.0 CaprojFormat / ProjectPackaging /
 * ProjectManager.importProject): a deflate zip with manifest.json + project/<tree>. Import ONLY accepts a tree holding the native model
 * (.platform/workspace.json + module.toml) — no Gradle detection on that path — so EDITH writes the same layout CodeAssist's own
 * "Android App" template writes, languageLevel JAVA_8 (what its on-device builds use; JAVA_17 broke java.lang resolution on the box).
 * Box proof (Oct 31): packages written like this pass CodeAssist's readPreview + unpack + workspace check and build with its CLI.
 */
object Caproj {
    const val MIME = "application/x-caproj"
    const val EXT = "caproj"
    private val GRADLE = setOf("settings.gradle", "build.gradle", "app/build.gradle", "gradle.properties", "settings.gradle.kts", "build.gradle.kts", "app/build.gradle.kts")

    fun workspaceJson(name: String): String {
        val n = jsonStr(name)
        return "{\n  \"version\": 1,\n  \"projects\": [\n    {\n      \"id\": $n,\n      \"name\": $n,\n      \"root\": \"\",\n      \"buildSystem\": \"native\",\n" +
            "      \"settings\": {},\n      \"modules\": [\n        {\n          \"id\": \"app\",\n          \"name\": \"app\",\n          \"dir\": \"app\"\n        }\n      ],\n      \"libraries\": []\n    }\n  ]\n}"
    }

    fun moduleToml(pkg: String, compileSdk: Int = 35, minSdk: Int = 23, targetSdk: Int = 34): String = """
version = 2

[module]
type = "android-app"
name = "app"
languageLevel = "JAVA_8"
output = "build/classes"

[sourceSets.androidTest]
scope = "TEST_IMPLEMENTATION"
java = ["src/androidTest/java", "src/androidTest/kotlin"]
resources = ["src/androidTest/resources"]

[sourceSets.debug]
scope = "IMPLEMENTATION"
aidl = ["src/debug/aidl"]
assets = ["src/debug/assets"]
java = ["src/debug/java", "src/debug/kotlin"]
jniLibs = ["src/debug/jniLibs"]
res = ["src/debug/res"]
resources = ["src/debug/resources"]

[sourceSets.main]
scope = "IMPLEMENTATION"
aidl = ["src/main/aidl"]
assets = ["src/main/assets"]
java = ["src/main/java", "src/main/kotlin"]
jniLibs = ["src/main/jniLibs"]
res = ["src/main/res"]
resources = ["src/main/resources"]

[sourceSets.release]
scope = "IMPLEMENTATION"
aidl = ["src/release/aidl"]
assets = ["src/release/assets"]
java = ["src/release/java", "src/release/kotlin"]
jniLibs = ["src/release/jniLibs"]
res = ["src/release/res"]
resources = ["src/release/resources"]

[sourceSets.test]
scope = "TEST_IMPLEMENTATION"
java = ["src/test/java", "src/test/kotlin"]
resources = ["src/test/resources"]

[android]
namespace = "$pkg"
compileSdk = $compileSdk
minSdk = $minSdk
targetSdk = $targetSdk
manifest = "src/main/AndroidManifest.xml"
versionCode = 1
versionName = "1.0"
isApplication = true
manifestPlaceholders = []
buildConfigFields = []
buildTypes = [{ name = "debug", debuggable = true, minifyEnabled = false, shrinkResources = false }, { name = "release", debuggable = false, minifyEnabled = false, shrinkResources = false }]
""".trimStart()

    /** The project tree (paths relative to the project root): app sources + native model + README + JARVIS marker; no gradle files, no secrets. */
    fun tree(p: Forge.Project, secret: String = ""): Map<String, String> {
        val m = java.util.TreeMap<String, String>()
        for ((k, v) in Forge.exportFiles(p, secret)) if (k !in GRADLE) m[k] = v
        m[".platform/workspace.json"] = workspaceJson(p.name)
        m["app/module.toml"] = if (p.stack == AppStack.JAVA_XML) moduleToml(p.pkg) else Stacks.moduleToml(p.stack, p.pkg)
        return m
    }

    /** Files JARVIS may write INTO CodeAssist's imported copy (sources + marker); never its model / gradle / build files. */
    fun inPlaceFiles(p: Forge.Project, secret: String = ""): Map<String, String> =
        Forge.exportFiles(p, secret).filterKeys { it.startsWith("app/src/") || it == Forge.MARKER || it == "README.md" }

    fun manifestJson(p: Forge.Project, tree: Map<String, String>, now: Long): String {
        val bytes = tree.mapValues { it.value.toByteArray(Charsets.UTF_8).size.toLong() }
        val app = bytes.filterKeys { it.startsWith("app/") }
        return "{\n  \"format\": 1,\n  \"kind\": \"project\",\n  \"name\": ${jsonStr(p.name)},\n  \"description\": \"Made by Friday in Friday\",\n  \"author\": \"Friday (Friday)\",\n" +
            "  \"createdBy\": \"CodeAssist\",\n  \"exportedAt\": $now,\n  \"isAndroid\": true,\n  \"packageName\": ${jsonStr(p.pkg)},\n  \"moduleCount\": 1,\n  \"modules\": [\n    \"app\"\n  ],\n" +
            "  \"moduleInfos\": [\n    {\n      \"name\": \"app\",\n      \"path\": \"app\",\n      \"type\": \"android-app\",\n      \"files\": ${app.size},\n      \"size\": ${app.values.sum()}\n    }\n  ],\n" +
            "  \"fileCount\": ${tree.size},\n  \"uncompressedSize\": ${bytes.values.sum()},\n  \"hasBundledDeps\": false,\n  \"iconEntry\": null,\n  \"store\": null\n}"
    }

    fun bytes(p: Forge.Project, secret: String = "", now: Long = System.currentTimeMillis()): ByteArray {
        val tree = tree(p, secret)
        val bos = java.io.ByteArrayOutputStream()
        java.util.zip.ZipOutputStream(bos).use { z ->
            z.putNextEntry(java.util.zip.ZipEntry("manifest.json")); z.write(manifestJson(p, tree, now).toByteArray(Charsets.UTF_8)); z.closeEntry()
            for ((k, v) in tree) { z.putNextEntry(java.util.zip.ZipEntry("project/$k")); z.write(v.toByteArray(Charsets.UTF_8)); z.closeEntry() }
        }
        return bos.toByteArray()
    }

    fun openSpec(uri: String) = Forge.IntentSpec("android.intent.action.VIEW", Forge.CA_PKG, uri, MIME, grantRead = true)
    fun importSteps(folder: String): String = "CodeAssist → Import → Documents/JARVIS_Apps/$folder.$EXT chuno → Import → ▶ Run"

    private fun jsonStr(s: String): String = org.json.JSONObject.quote(s)
}
