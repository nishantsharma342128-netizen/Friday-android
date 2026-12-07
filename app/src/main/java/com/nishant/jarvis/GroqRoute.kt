package com.nishant.jarvis

/**
 * v0.9.4 (Nishant, 2026-11-12 7:02 PM): plain chat goes to Gemini; coding, website and app-development requests go to the
 * Groq brain (when a Groq key is saved and its switch is ON). Every API's own "Friday isko use kare" switch is on AI Brain.
 * Pure rule, no state: [isCoding] decides, [allowFor] names the providers a tool-picker call may use.
 */
object GroqRoute {
    private val CODING = Regex(
        "(?i)\\b(code|coding|coder|programming|program|script|function|debug|bug|compile|compiler|website|websites|webpage|web ?page|web ?site|landing ?page|html|css|javascript|typescript|react|flutter|kotlin|python|sql|api|github|repo|gradle|apk|frontend|backend|deploy|regex|app dev\\w*|app (banao|bana|bnao|banwa|likho|develop\\w*|banaw\\w*)|website (banao|bana|bnao)|code (likh|bana|fix|karo|dikha)\\w*)\\b")

    /** A coding / website / app-development request (English or Hinglish words). */
    fun isCoding(q: String): Boolean = try { CODING.containsMatchIn(q) } catch (_: Throwable) { false }

    /** Providers a tool-picker call may use: Groq only for coding requests; plain chat stays off Groq. */
    fun allowFor(q: String): Set<String> = if (isCoding(q)) emptySet() else setOf("groq")
}
