package com.nishant.jarvis

/** v1.65 text in / out animation (pure: the painter, the preview and the tests read the same numbers). */
object V165Anim {
    data class A(val alpha: Float, val scale: Float, val dx: Float, val dy: Float, val chars: Int)
    private fun ease(x: Float): Float { val c = x.coerceIn(0f, 1f); return 1f - (1f - c) * (1f - c) * (1f - c) }
    const val IN_MS = 320L; const val OUT_MS = 260L
    fun at(animIn: String, animOut: String, rel: Long, dur: Long, len: Int): A {
        if (rel < 0 || rel >= dur) return A(0f, 1f, 0f, 0f, 0)
        var alpha = 1f; var scale = 1f; var dx = 0f; var dy = 0f; var chars = len
        val u = ease(rel.toFloat() / IN_MS)
        when (animIn) {
            "pop" -> { scale = ProPainter.pop(rel, 260, 0.3f); alpha = (rel / 120f).coerceIn(0f, 1f) }
            "slide" -> { dy = 0.06f * (1f - u); alpha = u }
            "typewriter" -> { val tw = (dur * 0.6f).toLong().coerceIn(200L, 40L * len + 200L); chars = ((rel.toFloat() / tw) * len).toInt().coerceIn(1, len) }
            "none", "" -> {}
            else -> alpha = u
        }
        val left = dur - rel
        if (left < OUT_MS) {
            val v = left.toFloat() / OUT_MS
            when (animOut) { "slide" -> { dy -= 0.05f * (1f - v); alpha *= v }; "fade" -> alpha *= v; else -> alpha *= (left / 120f).coerceIn(0f, 1f) }
        }
        return A(alpha.coerceIn(0f, 1f), scale, dx, dy, chars)
    }
}
