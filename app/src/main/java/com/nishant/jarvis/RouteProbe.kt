package com.nishant.jarvis

/**
 * v1.62: which feature a sentence actually reached — one line per executor (tool / command / home screen / owner hand-off).
 * Kept tiny and bounded (last 60); read by Self-check's router replay and the phrase-replay tests. No user-facing effect.
 */
object RouteProbe {
    private val hits = ArrayList<String>()
    fun hit(kind: String, id: String) { synchronized(hits) { hits.add("$kind:$id"); while (hits.size > 60) hits.removeAt(0) } }
    fun take(): List<String> = synchronized(hits) { val l = hits.toList(); hits.clear(); l }
    fun peek(): List<String> = synchronized(hits) { hits.toList() }
}
