package com.nishant.jarvis

/** v1.53: the end CTA ("FOLLOW KARO") is never smaller than the captions (~0.085 of the width), never wider than ~90 %. */
object CtaSize {
    const val MIN = 0.085f
    const val MAX = 0.11f
    fun of(text: String): Float = (0.9f / (text.length.coerceAtLeast(1) * 0.6f)).coerceIn(MIN, MAX)
}
