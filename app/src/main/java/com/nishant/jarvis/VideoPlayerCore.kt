package com.nishant.jarvis

import androidx.media3.common.MimeTypes
import java.util.Locale

/** v0.9.0 Friday video player: the pure half (speeds, times, file types, subtitle types, seek maths). No Android views here. */
object VideoPlayerCore {
    /** Playback speeds offered in the speed menu (MX-style). */
    val SPEEDS = floatArrayOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f)
    /** Containers the built-in ExoPlayer extractors read. Whether a video PLAYS depends on the phone's decoder for its codec. AVI, FLV, WMV are not in this build. */
    val VIDEO_EXT = setOf("mp4", "m4v", "mov", "3gp", "3gpp", "mkv", "webm", "ts", "m2ts", "mts", "ogv", "ogg")
    /** Side-loaded subtitle files: SubRip and WebVTT only. */
    val SUB_EXT = setOf("srt", "vtt")

    fun ext(name: String): String = name.substringAfterLast('.', "").lowercase(Locale.ROOT)
    fun isVideoName(name: String): Boolean = ext(name) in VIDEO_EXT
    fun isSubName(name: String): Boolean = ext(name) in SUB_EXT
    fun subMime(name: String): String = if (ext(name) == "vtt") MimeTypes.TEXT_VTT else MimeTypes.APPLICATION_SUBRIP

    fun speedIndex(s: Float): Int = SPEEDS.indexOfFirst { kotlin.math.abs(it - s) < 0.01f }.let { if (it < 0) 2 else it }
    fun speedLabel(s: Float): String = when (s) {
        0.5f -> "0.5x"; 0.75f -> "0.75x"; 1f -> "1x"; 1.25f -> "1.25x"; 1.5f -> "1.5x"; 2f -> "2x"
        else -> "${s}x"
    }

    /** "m:ss" under an hour, "h:mm:ss" from an hour on. */
    fun timeText(ms: Long): String {
        if (ms <= 0L) return "0:00"
        val s = ms / 1000L
        val h = s / 3600L; val m = (s % 3600L) / 60L; val sec = s % 60L
        return if (h > 0) String.format(Locale.ROOT, "%d:%02d:%02d", h, m, sec) else String.format(Locale.ROOT, "%d:%02d", m, sec)
    }

    /** Where a ±delta jump lands, kept inside 0..duration (duration unknown = no upper bound). */
    fun seekTarget(pos: Long, delta: Long, duration: Long): Long = (pos + delta).coerceAtLeast(0L).let { if (duration > 0L) it.coerceAtMost(duration) else it }

    /** Position on a 0..1000 seek bar. */
    fun barPos(pos: Long, duration: Long): Int = if (duration <= 0L) 0 else ((pos * 1000L) / duration).toInt().coerceIn(0, 1000)

    /** A readable line for one audio or subtitle track. */
    fun trackLabel(n: Int, language: String?, label: String?, channels: Int): String {
        val lang = language?.takeIf { it.isNotBlank() && it != "und" }?.uppercase(Locale.ROOT)
        val name = label?.takeIf { it.isNotBlank() } ?: lang ?: "Track"
        val ch = if (channels > 0) " · ${channels}ch" else ""
        return "$n. $name${if (lang != null && label != null && !label.contains(lang, true)) " ($lang)" else ""}$ch"
    }
}
