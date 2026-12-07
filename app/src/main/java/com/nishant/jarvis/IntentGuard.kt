package com.nishant.jarvis

import android.content.Intent
import android.net.Uri
import android.os.Build

/**
 * v1.68 review fix: every exported share / VIEW activity reads its input through here.
 * Text: non-blank, capped. Streams: only content:// (no file://, no other app's private paths).
 * Links: only https (or the schemes a caller allows, e.g. geo for maps). Pure parts are unit-tested (V168ReviewTest).
 */
object IntentGuard {
    const val MAX_TEXT = 20_000

    /** Pure: trimmed text, null when blank, capped at [max] chars. */
    fun cleanText(raw: CharSequence?, max: Int = MAX_TEXT): String? {
        val t = raw?.toString()?.trim() ?: return null
        if (t.isEmpty()) return null
        return if (t.length > max) t.substring(0, max) else t
    }

    /** Pure: is this scheme allowed (case-insensitive)? */
    fun schemeOk(scheme: String?, allowed: Set<String>): Boolean = scheme != null && scheme.lowercase() in allowed

    fun text(i: Intent?, max: Int = MAX_TEXT): String? = try { cleanText(i?.getCharSequenceExtra(Intent.EXTRA_TEXT), max) } catch (_: Throwable) { null }
    fun subject(i: Intent?, max: Int = 2_000): String? = try { cleanText(i?.getStringExtra(Intent.EXTRA_SUBJECT), max) } catch (_: Throwable) { null }

    /** EXTRA_STREAM of a SEND, content:// only. */
    fun stream(i: Intent?): Uri? = try {
        val u: Uri? = if (Build.VERSION.SDK_INT >= 33) i?.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
            else @Suppress("DEPRECATION") (i?.getParcelableExtra(Intent.EXTRA_STREAM) as? Uri)
        u?.takeIf { schemeOk(it.scheme, setOf("content")) }
    } catch (_: Throwable) { null }

    /** intent.data limited to [allowed] schemes (default content://). */
    fun data(i: Intent?, allowed: Set<String> = setOf("content")): Uri? = try { i?.data?.takeIf { schemeOk(it.scheme, allowed) && (it.toString().length <= 8_000) } } catch (_: Throwable) { null }
}
