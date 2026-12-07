package com.nishant.jarvis

import android.content.Context
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/**
 * v1.52 online stock clips on the phone: [StockNet.find] (Pixabay with his own key → Wikimedia Commons, no key) through
 * HttpURLConnection, then a size-capped download into a small cache (mobile data: ≤ 8 MB a clip, ≤ 30 MB an edit,
 * 8 s API timeout, ~75 s for all clips). The Pixabay key is never logged; every reason string goes through
 * [StockNet.redact].
 */
object V152Stock {
    const val TIME_BUDGET_MS = 75_000L
    const val CACHE_MAX_BYTES = 80L shl 20

    class Http : StockHttp {
        override fun get(url: String, timeoutMs: Int): Pair<Int, String> {
            val c = URL(url).openConnection() as HttpURLConnection
            try {
                c.connectTimeout = timeoutMs; c.readTimeout = timeoutMs
                c.setRequestProperty("User-Agent", StockNet.UA)
                c.setRequestProperty("Accept", "application/json")
                val code = c.responseCode
                val stream = if (code in 200..299) c.inputStream else c.errorStream
                val body = stream?.use { s -> val b = java.io.ByteArrayOutputStream(); val buf = ByteArray(16 shl 10); var tot = 0
                    while (true) { val n = s.read(buf); if (n < 0) break; tot += n; if (tot > (3 shl 20)) break; b.write(buf, 0, n) }; b.toString("UTF-8") } ?: ""
                return code to body
            } finally { c.disconnect() }
        }
    }

    private fun sha1(s: String) = MessageDigest.getInstance("SHA-1").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }

    /** Downloads [clip] (cached by URL). Throws with a short reason when it is too big / slow / fails. [budget][0] = bytes left this edit. */
    fun download(ctx: Context, clip: StockNet.Clip, budget: LongArray): File {
        val dir = File(ctx.cacheDir, "stock_cache").apply { mkdirs() }
        val f = File(dir, sha1(clip.url) + "." + clip.ext)
        if (f.exists() && f.length() > 10_000) { f.setLastModified(System.currentTimeMillis()); return f }
        val cap = minOf(StockNet.MAX_CLIP_BYTES, budget[0])
        if (cap < 300_000) throw IllegalStateException("data limit (30 MB) poori")
        val tmp = File(dir, f.name + ".part")
        val c = URL(clip.url).openConnection() as HttpURLConnection
        try {
            c.connectTimeout = 8000; c.readTimeout = 15000
            c.setRequestProperty("User-Agent", StockNet.UA)
            val code = c.responseCode
            if (code !in 200..299) throw IllegalStateException("download $code")
            val len = c.contentLengthLong
            if (len > cap) throw IllegalStateException("clip ${len shr 20} MB, limit ${cap shr 20} MB")
            var total = 0L
            c.inputStream.use { inp -> tmp.outputStream().use { out ->
                val buf = ByteArray(64 shl 10)
                while (true) { val n = inp.read(buf); if (n < 0) break; total += n; if (total > cap) throw IllegalStateException("clip > ${cap shr 20} MB"); out.write(buf, 0, n) }
            } }
            budget[0] -= total
            if (!tmp.renameTo(f)) { tmp.copyTo(f, overwrite = true); tmp.delete() }
            trim(dir)
            return f
        } finally { c.disconnect(); if (tmp.exists()) tmp.delete() }
    }

    /** Keeps the clip cache under [CACHE_MAX_BYTES] (oldest first). */
    fun trim(dir: File) {
        val files = dir.listFiles()?.filter { it.isFile }?.sortedBy { it.lastModified() } ?: return
        var size = files.sumOf { it.length() }
        for (f in files) { if (size <= CACHE_MAX_BYTES) break; size -= f.length(); f.delete() }
    }
}
