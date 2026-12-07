package com.nishant.jarvis

import android.util.Log

/**
 * v1.68 review fix: a swallowed exception in the command / assistant path is logged (logcat tag "Karen/<where>") instead of
 * vanishing. Never throws: under JVM unit tests (android.util.Log stubs) it falls back to stderr silently.
 */
object Err {
    @Volatile var count = 0; private set
    @Volatile var last: String? = null; private set

    fun log(tag: String, t: Throwable) {
        count++
        last = "$tag: ${t.javaClass.simpleName}: ${t.message}"
        try { Log.w("Karen/$tag", t.javaClass.simpleName + ": " + (t.message ?: ""), t) } catch (_: Throwable) {
            try { System.err.println("Karen/$last") } catch (_: Throwable) {}
        }
    }
}
