package com.nishant.jarvis

/** Export's decision and phone-safe diagnostic. Never include source paths, URLs, API keys, or exception stacks. */
object ExportSupport {
    const val MEDIA3 = "media3 1.6.1"

    fun retryCompatible(code: String): Boolean {
        val c = code.uppercase(java.util.Locale.ROOT)
        return !listOf("SOURCE_NO", "READ_IO", "FILE_NOT_FOUND", "CANCEL", "INSUFFICIENT_STORAGE", "NO_SPACE")
            .any { it in c }
    }

    /** Errors where a smaller / simpler stage cannot help (the source itself or the disk). */
    fun fatal(detail: String): Boolean {
        val c = detail.uppercase(java.util.Locale.ROOT)
        return listOf("FILE_NOT_FOUND", "INSUFFICIENT_STORAGE", "NO_SPACE", "ENOSPC", "CANCELLED").any { it in c }
    }

    /** Strips paths, URLs, query strings, e-mails and long tokens; keeps the words an engineer needs. */
    fun clean(s: String?, max: Int = 160): String {
        if (s.isNullOrBlank()) return ""
        var t = s.replace(Regex("[a-zA-Z][a-zA-Z0-9+.-]*://\\S+"), "<url>")
            .replace(Regex("(?<![\\w)\\]])(/[^\\s/:]+){2,}/?"), "<path>")   // v1.51: "hook/cards/length" is words, not a path
            .replace(Regex("[\\w.+-]+@[\\w-]+\\.[\\w.]+"), "<email>")
            .replace(Regex("(?i)(api[_-]?key|key|token|secret|password|sig)\\s*[=:]\\s*\\S+"), "$1=<hidden>")
            .replace(Regex("[A-Za-z0-9_-]{32,}"), "<token>")
        t = t.replace(Regex("[^A-Za-z0-9 _.,:;=()\\[\\]<>x+#%-]"), "_").replace(Regex("\\s+"), " ").trim()
        return t.take(max)
    }

    /** "ERROR_CODE_X | Type: message <- CauseType: message | codec: info". */
    fun diagnostic(code: String, cause: Throwable?): String {
        val safeCode = code.take(72).replace(Regex("[^A-Za-z0-9_ ()-]"), "_").ifBlank { "EXPORT_UNKNOWN" }
        val chain = ArrayList<String>()
        var e: Throwable? = cause; var depth = 0
        var codec: String? = null
        while (e != null && depth < 4) {
            val type = e.javaClass.simpleName.take(48).replace(Regex("[^A-Za-z0-9_]"), "_")
            val msg = clean(e.message, 140)
            chain.add(if (msg.isBlank()) type else "$type: $msg")
            if (codec == null) codec = codecInfo(e)
            if (e.cause === e) break
            e = e.cause; depth++
        }
        return buildString {
            append(safeCode)
            if (chain.isNotEmpty()) append(" | ").append(chain.joinToString(" <- "))
            codec?.let { append(" | codec: ").append(it) }
        }.take(600)
    }

    private fun codecInfo(e: Throwable): String? = try {
        (e as? android.media.MediaCodec.CodecException)?.let { ce ->
            clean(ce.diagnosticInfo, 80) + " err=" + ce.errorCode + (if (ce.isTransient) " transient" else "") + (if (ce.isRecoverable) " recoverable" else "")
        }
    } catch (_: Throwable) { null }

    fun report(primary: String, compatible: String?, device: String, sdk: Int): String =
        "Friday export | Android $sdk | device ${clean(device, 48)}\n" +
            "Pro: $primary\nCompatible: ${compatible ?: "not run"}\n" +
            "No file paths, login details or video contents included."
}
