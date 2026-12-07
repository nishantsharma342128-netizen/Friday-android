package com.nishant.jarvis

import java.util.Locale

/**
 * v1.49.1: what the overlay says when a command listen hears nothing, and the recognizer error code written to the
 * debug log (Wake test screen) so a deaf mic on his phone shows up as a number next time. Pure, unit-tested.
 */
object VoiceMiss {
    const val TEXT = "Kuch suna nahi — dobara bolo"
    /** SYS log lines with this prefix are also shown on the HUD / classic overlay (all other SYS lines stay off it). */
    const val OVERLAY_PREFIX = "🎙️ "

    fun name(code: Int): String = when (code) {
        1 -> "NETWORK_TIMEOUT"; 2 -> "NETWORK"; 3 -> "AUDIO"; 4 -> "SERVER"; 5 -> "CLIENT"; 6 -> "SPEECH_TIMEOUT"; 7 -> "NO_MATCH"
        8 -> "RECOGNIZER_BUSY"; 9 -> "INSUFFICIENT_PERMISSIONS"; 10 -> "TOO_MANY_REQUESTS"; 11 -> "SERVER_DISCONNECTED"
        12 -> "LANGUAGE_NOT_SUPPORTED"; 13 -> "LANGUAGE_UNAVAILABLE"; 14 -> "CANNOT_CHECK_SUPPORT"; 15 -> "CANNOT_LISTEN_TO_DOWNLOAD_EVENTS"
        else -> "UNKNOWN"
    }

    /** "Nothing heard" codes (he did not speak, or the mic gave the recognizer silence). */
    fun isNoSpeech(code: Int) = code == 6 || code == 7

    /** The overlay line for this error, or null when the overlay should stay as it is (permission / language / network have their own spoken line). */
    fun overlayText(code: Int): String? = when {
        isNoSpeech(code) -> TEXT
        code == 3 || code == 5 || code == 8 || code == 11 -> "Mic nahi mila (error $code) — dobara bolo"
        else -> null
    }

    /** One debug-log reason: code, name, who started the listen and the loudest mic level the recognizer reported (0.00 = it got silence). */
    fun debugReason(code: Int, origin: String, maxLevel: Float): String =
        String.format(Locale.ROOT, "mic error %d (%s) · %s · max level %.2f%s", code, name(code), origin, maxLevel,
            if (isNoSpeech(code) && maxLevel < 0.05f) " · mic chup tha (koi aur app mic pakde?)" else "")

    /** SYS log text → the overlay text, or null when this log line is not for the overlay. */
    fun fromLog(who: String, text: String): String? = if (who == "SYS" && text.startsWith(OVERLAY_PREFIX)) text.removePrefix(OVERLAY_PREFIX) else null
}
