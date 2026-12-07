package com.nishant.jarvis

import java.util.Locale

/**
 * v1.33 EDITH Code Studio upgrades (pure, unit-tested in V133UpgradeTest):
 *  - [CodeInput]: programs that read input (Python input(), C scanf, C++ cin, Java Scanner, Go fmt.Scan…) used to die with
 *    "EOFError: EOF when reading a line" on the online runner because nothing was sent on stdin. Now the studio shows an
 *    "⌨️ Input" box when the code reads input, sends it as stdin, and explains the EOF error in Hinglish.
 *  - [AutoFix]: "🛠 Auto-fix" = EDITH fixes the error and runs again by herself, max 2 rounds, stops when it runs or needs his input.
 */
object CodeInput {
    private val READS: Map<String, Regex> = mapOf(
        "py" to Regex("\\binput\\s*\\(|sys\\.stdin|\\breadline\\s*\\("),
        "c" to Regex("\\bscanf\\s*\\(|\\bgetchar\\s*\\(|\\bfgets\\s*\\([^)]*stdin|\\bgets\\s*\\("),
        "cpp" to Regex("\\bcin\\s*>>|\\bgetline\\s*\\(\\s*(?:std::)?cin|\\bscanf\\s*\\(|\\bgetchar\\s*\\("),
        "java" to Regex("new\\s+Scanner\\s*\\(\\s*System\\.in|BufferedReader\\s*\\(\\s*new\\s+InputStreamReader\\s*\\(\\s*System\\.in|System\\.console\\s*\\("),
        "kt" to Regex("\\breadLine\\s*\\(|\\breadln\\s*\\(|\\breadlnOrNull\\s*\\(|Scanner\\s*\\(\\s*System\\.`?in"),
        "go" to Regex("fmt\\.Scan|bufio\\.NewReader\\s*\\(\\s*os\\.Stdin|bufio\\.NewScanner\\s*\\(\\s*os\\.Stdin"),
        "rs" to Regex("\\bstdin\\s*\\(\\s*\\)|read_line\\s*\\("),
        "js" to Regex("process\\.stdin|require\\s*\\(\\s*['\"]readline['\"]\\s*\\)|\\bprompt\\s*\\("),
        "cs" to Regex("Console\\.ReadLine\\s*\\(|Console\\.Read\\s*\\("),
        "rb" to Regex("\\bgets\\b"),
        "php" to Regex("fgets\\s*\\(\\s*STDIN|readline\\s*\\("))
    private fun ext(path: String) = path.substringAfterLast('.', "").lowercase(Locale.ROOT).let { if (it == "cc" || it == "cxx" || it == "hpp") "cpp" else if (it == "h") "c" else it }

    /** Number of input reads in the source files (0 = program needs no stdin). Comments are not parsed — a rough count is enough for the hint. */
    fun reads(files: Map<String, String>): Int = files.entries.sumOf { (p, src) -> READS[ext(p)]?.findAll(src)?.count() ?: 0 }
    fun needs(files: Map<String, String>): Boolean = reads(files) > 0

    /** stdin as sent: CRLF → LF, ends with a newline so the last read gets its line. */
    fun normalize(stdin: String): String = stdin.replace("\r\n", "\n").trimEnd('\n').let { if (it.isEmpty()) "" else it + "\n" }

    private val EOF = Regex("(?i)eoferror|eof when reading|nosuchelementexception|end of file|unexpected eof|inputmismatchexception|exception in thread \"main\" java\\.util\\.nosuchelement")
    fun isEof(err: String): Boolean = EOF.containsMatchIn(err)
    fun eofHint(reads: Int): String = "Program input maang raha hai (${if (reads > 0) "$reads jagah" else "keyboard se"}) par kuch mila nahi. Neeche ⌨️ Input box mein har line mein ek jawab likho, phir ▶ Run."
}

object AutoFix {
    const val MAX_ROUNDS = 2
    enum class Step { DONE, FIX_AGAIN, NEED_INPUT, STOP }
    /** After a run: what the auto-fix loop does next. [left] = rounds still allowed. */
    fun next(ok: Boolean, error: String, left: Int): Step = when {
        ok -> Step.DONE
        CodeInput.isEof(error) -> Step.NEED_INPUT
        error.contains("Online runner nahi mila") || error.contains("offline", ignoreCase = true) && error.length < 40 -> Step.STOP
        left > 0 -> Step.FIX_AGAIN
        else -> Step.STOP
    }
    /** The instruction EDITH gets on each round (keeps his program's purpose, fixes only the error). */
    fun ask(round: Int): String = "Run karne pe ye error aaya. Program ka kaam same rakho, sirf error theek karo (auto-fix round $round/$MAX_ROUNDS)."
}
