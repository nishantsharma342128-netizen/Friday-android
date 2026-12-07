package com.nishant.jarvis

import kotlin.math.max
import kotlin.math.min

/** v1.65 timeline audio items (music from his phone, his voice-over): volume + fade in / out, placed on the timeline (48 kHz stereo). */
object V165Audio {
    const val RATE = 48000
    /** [decode] gives each item's source as 48 kHz interleaved stereo from 0 (null = could not decode → not mixed, named by [Mix.missed]). */
    class Mix(val pcm: ShortArray?, val mixed: Set<Int>, val missed: List<String>)
    fun mix(items: List<TlAudio>, outMs: Long, decode: (TlAudio) -> ShortArray?): Mix {
        if (items.isEmpty()) return Mix(null, emptySet(), emptyList())
        val frames = (outMs * RATE / 1000).toInt()
        val acc = FloatArray(frames * 2)
        val ok = HashSet<Int>(); val miss = ArrayList<String>()
        for (a in items) {
            val src = try { decode(a) } catch (_: Throwable) { null }
            if (src == null || src.size < 4) { miss.add(a.label.ifBlank { "audio ${a.id}" }); continue }
            val f0 = (a.inMs * RATE / 1000).toInt(); val n = (a.dur * RATE / 1000).toInt(); val o = (a.t * RATE / 1000).toInt()
            val fi = (a.fadeIn * RATE / 1000).toInt(); val fo = (a.fadeOut * RATE / 1000).toInt()
            for (k in 0 until n) {
                val i = o + k; val s = f0 + k
                if (i >= frames || 2 * s + 1 >= src.size) break
                if (i < 0) continue
                var g = a.volume
                if (fi > 0 && k < fi) g *= k.toFloat() / fi
                if (fo > 0 && n - k < fo) g *= (n - k).toFloat() / fo
                acc[2 * i] += src[2 * s] / 32768f * g; acc[2 * i + 1] += src[2 * s + 1] / 32768f * g
            }
            ok.add(a.id)
        }
        val pcm = ShortArray(acc.size) { (acc[it].coerceIn(-1f, 1f) * 32767).toInt().toShort() }
        return Mix(if (ok.isEmpty()) null else pcm, ok, miss)
    }
    fun gainAt(a: TlAudio, rel: Long): Float {
        if (rel < 0 || rel >= a.dur) return 0f
        var g = a.volume
        if (a.fadeIn > 0 && rel < a.fadeIn) g *= rel.toFloat() / a.fadeIn
        if (a.fadeOut > 0 && a.dur - rel < a.fadeOut) g *= (a.dur - rel).toFloat() / a.fadeOut
        return max(0f, min(2f, g))
    }
}
