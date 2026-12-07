package com.nishant.jarvis

/**
 * v1.53 (root's review of his v1.52 export): stutters were left in and captioned — "YAANI YAANI KE", "BUT USKA USKA", "US WEBSITE US".
 * Same word twice (or the same two words twice) within 1.2 s / 1.8 s → cut from the first take's start to the last take's start
 * (keep the last). Pure (V153Test). Captions also drop an identical word repeated within 1.2 s ([dedupe]).
 */
object Stutter {
    const val ONE_MS = 1200L
    const val TWO_MS = 1800L
    private fun n(s: String) = Transcript.norm(s)
    /** Hindi reduplication is grammar, not a stutter ("bol bol kar", "dheere dheere", "kabhi kabhi", "alag alag"). */
    private val REDUP = setOf("bol", "baar", "dheere", "dhire", "kabhi", "alag", "jaldi", "saath", "sath", "chhote", "chhoti", "chote", "choti", "bade", "badi",
        "kya", "kaun", "kahan", "kaise", "thoda", "thodi", "apne", "apni", "ek", "ghar", "roz", "din", "saal", "very", "so", "haan", "nahi", "nahin", "bilkul",
        "pehle", "door", "paas", "upar", "neeche", "sab", "aur", "khoob", "achha", "acha", "hello", "hi", "bye", "ha", "ho", "hum")
    private val VERB_AFTER = setOf("kar", "karke", "karte", "karta", "karti", "ke")
    fun cuts(words: List<Word>): List<Span> {
        val w = words.filter { n(it.text).isNotEmpty() }
        val out = ArrayList<Span>()
        var i = 0
        while (i < w.size - 1) {
            val a = n(w[i].text)
            val after = if (i + 2 < w.size) n(w[i + 2].text) else ""
            val redup = a in REDUP || (after in VERB_AFTER && after != "ke" && a.length <= 5)
            if (a == n(w[i + 1].text) && a.length >= 2 && !redup && w[i + 1].s - w[i].s in 1..ONE_MS) { out.add(Span(w[i].s, w[i + 1].s)); i++; continue }
            if (i + 3 < w.size && a == n(w[i + 2].text) && n(w[i + 1].text) == n(w[i + 3].text) && (a + n(w[i + 1].text)).length >= 4 && w[i + 2].s - w[i].s in 1..TWO_MS) {
                out.add(Span(w[i].s, w[i + 2].s)); i += 2; continue
            }
            // "us website us website ka" said as "us website us" + restart: A B A (B missing after) — only when A is a short function word
            i++
        }
        return out
    }
    /** Caption words: an identical word right after itself within 1.2 s is shown once. */
    fun <T> dedupe(items: List<T>, text: (T) -> String, start: (T) -> Long): List<T> {
        val out = ArrayList<T>()
        for (x in items) { val l = out.lastOrNull(); if (l != null && n(text(l)) == n(text(x)) && n(text(x)).length >= 2 && n(text(x)) !in REDUP && start(x) - start(l) in 0..ONE_MS) { out[out.size - 1] = x; continue }; out.add(x) }
        return out
    }
}
