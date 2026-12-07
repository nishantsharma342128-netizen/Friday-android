package com.nishant.jarvis

import android.content.Context

/** v1.57 "groq ko jarvis ka brain bna dena" (his Nov 1 5:16 PM): with a Groq key the assistant's chat + command understanding
 *  go Groq first (the AI Brain CHAT order already starts with Groq), Gemini text is the fallback — Gemini's free limit stays
 *  for the Gemini voice. No Groq key → exactly the v1.56 order. */
object GroqBrain {
    const val HINT = "Groq key daalo — coding, website aur app-dev ka kaam Groq se hoga (chat Gemini pe rahegi)"
    /** v0.9.4: Groq is the brain only for coding / website / app-dev requests (see [GroqRoute]); plain chat stays on Gemini. */
    fun on(ctx: Context): Boolean = try { AiKeys.has(ctx, "groq") && AiBrainStore.enabled(ctx, "groq") } catch (_: Throwable) { false }
    /** The one-line AI Brain hint (null when Groq is already the brain). */
    fun hint(ctx: Context): String? = if (on(ctx)) null else "⚡ $HINT"
}
