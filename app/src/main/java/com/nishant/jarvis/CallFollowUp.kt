package com.nishant.jarvis

/**
 * v0.9.0 (Nishant, 4:22 PM): "call kar" with no name asks "kisko?" once; the next short line is the name and is dialled
 * (no second question). Only a name-like line within 90 s counts; anything with a command word is left alone.
 */
object CallFollowUp {
    @Volatile private var armedAt = 0L
    private const val WINDOW_MS = 90_000L
    private val NOT_A_NAME = Regex("\\b(?:call|phone|fone|dial|ring|message|msg|whatsapp|kholo|khol|karo|chalao|batao|band|cancel|nahi|no|stop|kya|kaun|kisko|kar|karna|hai|ok|theek)\\b")

    fun arm() { armedAt = System.currentTimeMillis() }
    fun disarm() { armedAt = 0L }

    /** The name to dial when [text] answers the question, else null (and the question stays unanswered). */
    fun takeName(text: String): String? {
        if (armedAt == 0L) return null
        if (System.currentTimeMillis() - armedAt > WINDOW_MS) { armedAt = 0L; return null }
        val t = text.trim()
        val words = t.split(Regex("\\s+")).filter { it.isNotBlank() }
        if (words.isEmpty() || words.size > 4) return null
        if (NOT_A_NAME.containsMatchIn(t.lowercase())) return null
        armedAt = 0L
        return t.removeSuffix(" ko").trim().ifBlank { null }
    }
}
