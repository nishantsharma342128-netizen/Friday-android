package com.nishant.jarvis

import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import java.util.Locale

// =============================================================================== v1.46 EDITH: run Python by voice (Code Studio's runner, headless)
/**
 * "ye Python code chalao" / "python mein 1 se 10 tak table print karo" → the code (clipboard / last code result / last Code Studio
 * Python project, or written: offline recipes first, his AI Brain for anything else) → Code Studio's own online runner
 * ([CodeRunner]: Judge0 CE → Wandbox, free, no key, internet) without opening the screen → the first output lines are spoken.
 * The program is saved as a Code Studio project ("Code Studio mein dekho"). Programs that read input() open Code Studio pre-filled
 * (the input box lives there). Pyodide AI/ML notebooks (pandas/sklearn) need the screen's WebView — said honestly.
 */
object PyVoice {
    private val NUMW = mapOf("ek" to 1, "do" to 2, "teen" to 3, "char" to 4, "chaar" to 4, "paanch" to 5, "panch" to 5, "chhe" to 6, "che" to 6, "saat" to 7, "sat" to 7,
        "aath" to 8, "nau" to 9, "das" to 10, "bees" to 20, "pachas" to 50, "pachaas" to 50, "sau" to 100, "one" to 1, "two" to 2, "three" to 3, "five" to 5, "ten" to 10, "twenty" to 20, "hundred" to 100)
    fun norm(t: String) = " " + t.lowercase(Locale.ROOT).replace(Regex("[^\\p{L}\\p{N}+*/=. -]"), " ").replace(Regex("\\s+"), " ").trim() + " "
    private fun num(w: String): Int? = w.toIntOrNull() ?: NUMW[w]
    private val N = "(\\d{1,4}|ek|do|teen|char|chaar|paanch|panch|chhe|che|saat|sat|aath|nau|das|bees|pachas|pachaas|sau|one|two|three|five|ten|twenty|hundred)"

    /** Ready, correct programs for the common spoken asks (no AI, no key). null = needs the AI. */
    fun offline(ask: String): String? {
        val t = norm(ask)
        val range = Regex("\\b$N\\s*(?:se|from|to|-)\\s*$N\\s*(?:tak|tk|until|till)?\\b").find(t)
        val a = range?.groupValues?.get(1)?.let(::num); val b = range?.groupValues?.get(2)?.let(::num)
        val hasTable = Regex("\\b(?:table|tables|pahada|pahade|paharha|multiplication)\\b").containsMatchIn(t)
        when {
            hasTable && a != null && b != null && b >= a && b - a <= 30 ->
                return "# ${a} se ${b} tak ke pahade (tables)\nfor n in range($a, ${b + 1}):\n    print(\" | \".join(f\"{n} x {i} = {n * i}\" for i in range(1, 11)))\n"
            hasTable -> Regex("\\b$N\\s*(?:ka|ki|ke|ko)?\\s*(?:table|pahada|tables)|\\b(?:table|pahada)\\s*(?:of)?\\s*$N\\b").find(t)?.let { m ->
                val n = (m.groupValues[1].ifBlank { m.groupValues[2] }).let(::num) ?: return@let null
                return "# $n ka pahada\nn = $n\nfor i in range(1, 11):\n    print(f\"{n} x {i} = {n * i}\")\n" }
        }
        if (Regex("\\bhello world\\b").containsMatchIn(t)) return "print(\"Hello, World!\")\n"
        if (Regex("\\b(?:fibonacci|fibonaci|fibo)\\b").containsMatchIn(t)) {
            val n = Regex("\\b$N\\b").findAll(t).mapNotNull { num(it.value.trim()) }.firstOrNull { it in 2..90 } ?: 10
            return "# pehle $n Fibonacci numbers\na, b = 0, 1\nfor _ in range($n):\n    print(a)\n    a, b = b, a + b\n"
        }
        if (Regex("\\bfactorial\\b").containsMatchIn(t)) {
            val n = Regex("\\b$N\\b").findAll(t).mapNotNull { num(it.value.trim()) }.firstOrNull { it in 0..500 } ?: 5
            return "import math\nn = $n\nprint(f\"{n}! = {math.factorial(n)}\")\n"
        }
        if (a != null && b != null && b >= a && b - a <= 100000) {
            return when {
                Regex("\\b(?:prime|primes|abhajya)\\b").containsMatchIn(t) -> "# $a se $b tak prime numbers\nprimes = [n for n in range(max(2, $a), ${b + 1}) if all(n % d for d in range(2, int(n ** 0.5) + 1))]\nprint(primes)\nprint(\"Kul:\", len(primes))\n"
                Regex("\\b(?:even|sam|ganna)\\b").containsMatchIn(t) -> "# $a se $b tak even numbers\nprint([n for n in range($a, ${b + 1}) if n % 2 == 0])\n"
                Regex("\\b(?:odd|visham)\\b").containsMatchIn(t) -> "# $a se $b tak odd numbers\nprint([n for n in range($a, ${b + 1}) if n % 2 == 1])\n"
                Regex("\\b(?:sum|jod|jodo|total|yog)\\b").containsMatchIn(t) -> "# $a se $b tak ka jod\nprint(sum(range($a, ${b + 1})))\n"
                Regex("\\b(?:square|squares|varg)\\b").containsMatchIn(t) -> "for n in range($a, ${b + 1}):\n    print(n, \"ka square =\", n * n)\n"
                Regex("\\b(?:print|ginti|counting|numbers|likho|dikhao)\\b").containsMatchIn(t) && b - a <= 1000 -> "for n in range($a, ${b + 1}):\n    print(n)\n"
                else -> null
            }
        }
        return null
    }

    /** Code from an AI reply: the first ``` block (python or not), else the whole text when it already looks like code. */
    fun extractCode(reply: String): String? {
        Regex("```(?:python|py|python3)?\\s*\\n([\\s\\S]*?)```").find(reply)?.let { return it.groupValues[1].trimEnd() + "\n" }
        return reply.trim().takeIf { looksPython(it) }?.let { it + "\n" }
    }
    fun looksPython(s: String): Boolean {
        val t = s.trim(); if (t.length < 5) return false
        val lines = t.lines().filter { it.isNotBlank() }
        val codey = lines.count { Regex("^\\s*(?:print\\s*\\(|def |import |from \\S+ import|for .+ in .+:|while .+:|if .+:|elif |else:|return\\b|class \\w+|[A-Za-z_]\\w*\\s*=[^=]|#)").containsMatchIn(it) }
        return codey >= (lines.size + 1) / 2 && !Regex("(?:public static void|#include|fun main\\b|console\\.log)").containsMatchIn(t)
    }
    /** Spoken: the first lines of output (short), plus how many more. */
    fun spoken(out: String, lines: Int = 3, chars: Int = 220): String {
        val ls = out.trimEnd().lines()
        if (ls.isEmpty() || out.isBlank()) return "Program chala, par kuch print nahi hua."
        val head = ls.take(lines).joinToString(". ").take(chars)
        return "Output: " + head + if (ls.size > lines) ". Aur ${ls.size - lines} line screen pe." else "."
    }
    /** "ye code chalao" = run code he already has, not a new program. */
    fun wantsExisting(t: String): Boolean = Regex("\\b(?:ye|yeh|is|iss|isko|ise|copied|copy kiya|clipboard|mera|last)\\b.{0,25}\\b(?:code|program|script)\\b").containsMatchIn(norm(t)) &&
        offline(t) == null
    fun nameFor(ask: String): String {
        val w = norm(ask).replace(Regex("\\b(?:python|py|mein|me|ka|ki|ke|code|program|chalao|chala|run|karo|kar|do|print|ek|likho|likh|bana|banao|edith|jarvis|tak|se)\\b"), " ").trim().split(' ').filter { it.isNotBlank() }.take(4)
        return ("Voice: " + w.joinToString(" ")).trim().ifBlank { "Voice Python" }.take(30)
    }
    const val SYSTEM = "You are Friday, a Python teacher. Write ONE short Python 3 program (standard library only, no input(), no files, no network) that does exactly what is asked. Comments in simple Hinglish. Reply with only the code in one ```python block."
}

object EdithCode {
    /** Tests: replace the AI writer (ask → reply text). */
    @Volatile var aiOverride: ((String) -> String)? = null

    private fun clip(ctx: Context): String = try { (ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).primaryClip?.getItemAt(0)?.coerceToText(ctx)?.toString() ?: "" } catch (_: Throwable) { "" }

    private fun openStudio(ctx: Context, p: CodeProject?, ask: String) {
        try {
            val i = Intent(ctx, CodeStudioActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (p != null) i.putExtra(CodeStudioActivity.EXTRA_ID, p.id) else i.putExtra(CodeStudioActivity.EXTRA_KIND, "python").putExtra(CodeStudioActivity.EXTRA_ASK, ask)
            ctx.startActivity(i)
        } catch (_: Throwable) {}
    }

    /** Where the code comes from: given → "ye code" (clipboard / last code result / last Python project) → offline recipe → AI. */
    fun source(ctx: Context, ask: String, given: String?): Pair<String, String>? {
        given?.takeIf { it.isNotBlank() }?.let { return it to "tumhara code" }
        if (PyVoice.wantsExisting(ask)) {
            clip(ctx).takeIf { PyVoice.looksPython(it) }?.let { return it to "clipboard ka code" }
            HfResults.last()?.data?.get("code")?.takeIf { PyVoice.looksPython(it) }?.let { return it to "pichla code" }
            CodeStore.last(ctx)?.takeIf { it.kind == "python" }?.let { p -> p.files[p.mainFile]?.let { return it to "Code Studio ka \"${p.name}\"" } }
        }
        PyVoice.offline(ask)?.let { return it to "Friday ka code (offline)" }
        val ai = aiOverride
        val reply = when {
            ai != null -> ai(ask)
            ForgeEngine.hasKey() -> AiBrainRuntime.call(ctx, FreeAi.Role.CODE, PyVoice.SYSTEM, "Task (Hinglish): $ask", 2500, { PyVoice.extractCode(it) != null }).text
            else -> return null
        }
        return PyVoice.extractCode(reply)?.let { it to "Friday ka code (AI)" }
    }

    fun run(ctx: Context, ask: String, given: String?): HfResults.R {
        if (Regex("\\b(?:pandas|numpy|sklearn|scikit|matplotlib|graph|plot|machine learning|ml model)\\b").containsMatchIn(PyVoice.norm(ask))) {
            openStudio(ctx, null, ask)
            return HandsFree.show("code_run", "🧠 Ye AI/ML Python (pandas/numpy/graph) phone ke andar Pyodide pe chalta hai, jo Code Studio ki screen mein hi chal sakta hai. Code Studio khol diya, wahan ▶ Run (phone) dabao.", "Ye wala Code Studio ki screen mein chalega, khol diya.")
        }
        val (code, from) = (try { source(ctx, ask, given) } catch (e: Throwable) { null }) ?: run {
            openStudio(ctx, null, ask)
            return HandsFree.show("code_run", "🐍 Ye program likhne ke liye AI key chahiye (Settings → 🧠 AI Brain, free). Code Studio khol diya — wahan khud likh ke ▶ Run karo. Bina key: \"1 se 10 tak table\", \"5 ka factorial\", \"fibonacci\", \"1 se 50 tak prime\" turant chal jaate hain.",
                "Iske liye AI key chahiye. Code Studio khol diya.")
        }
        val now = System.currentTimeMillis()
        val p = CodeTemplates.newProject("python", PyVoice.nameFor(ask), now).let { it.copy(files = mapOf("main.py" to code), tabs = listOf("main.py"), active = "main.py") }
        try { CodeStore.save(ctx, p) } catch (_: Throwable) {}
        if (CodeInput.needs(p.files)) {
            openStudio(ctx, p, ask)
            return HandsFree.show("code_run", "⌨️ Ye program input() maangta hai — uska box Code Studio mein hai. Khol diya, input likh ke ▶ Run dabao.\n\n$code", "Ye program input maangta hai, Code Studio khol diya.", mapOf("code" to code))
        }
        val r = CodeRunner.run(p)
        val out = r.stdout.trimEnd()
        val shownCode = code.lines().take(14).joinToString("\n") + if (code.lines().size > 14) "\n…" else ""
        return if (r.ok) HandsFree.show("code_run", "🐍 $from chalaya (${r.service}${if (r.timeSec.isNotBlank()) ", ${r.timeSec}s" else ""}):\n$shownCode\n\n▶ Output:\n${out.take(1500).ifBlank { "(kuch print nahi hua)" }}\n\n💻 Code Studio mein \"${p.name}\" save hai.",
                PyVoice.spoken(out), mapOf("code" to code, "stdout" to out, "text" to out, "title" to p.name, "ok" to "true"))
            else {
                val err = r.error.ifBlank { r.status }
                HandsFree.show("code_run", "🐍 $from chalaya par error aaya (${r.service}):\n${err.take(600)}\n\n$shownCode\n\n💻 Code Studio mein \"${p.name}\" khol ke \"error theek karo\" bolo.",
                    if (r.service == "offline") "Code runner tak nahi pahunch payi, internet check karo." else "Error aaya: " + err.lines().lastOrNull { it.isNotBlank() }.orEmpty().take(120),
                    mapOf("code" to code, "stderr" to err, "ok" to "false"))
            }
    }
}
