package com.nishant.jarvis

import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToLong

/**
 * v1.7 staged PRO export. Each [ExportStage] is one Media3 graph the phone may or may not run. The runner probes a
 * stage on a ~3 s slice first (seconds, not minutes), exports the whole video with the richest stage that passed,
 * and walks down the ladder only on failure. Every attempt (probe / full, PASS / FAIL + exact error) is written
 * to the persistent export report, and every feature a stage leaves out is named to the user.
 *
 * Pure Kotlin (no Android types) so the ladder, warp and wording are unit-tested on the JVM.
 */
enum class OverlayLevel { FULL, LIGHT, CAPTIONS, NONE }
enum class AudioRoute { TRACK, REMUX, SOURCE }

data class ExportStage(
    val id: String,
    val shortSide: Int,          // output width (portrait 9:16)
    val overlay: OverlayLevel,
    val grade: Boolean,          // LUT + auto white balance (RgbAdjustment)
    val zoom: Boolean,           // camera punch-ins (MatrixTransformation)
    val speed: Boolean,          // 1.1x etc on video (SpeedChangeEffect); audio premixed at the same speed
    val audio: AudioRoute,       // TRACK = premixed WAV as 2nd sequence, REMUX = video-only Transformer + own mux, SOURCE = cut-only source audio
    val legacy: Boolean = false, // diagnostic only: the v1.5/1.6 single-pass graph (to confirm the root cause on the phone)
    val landscape: Boolean = false, // v1.65 timeline 16:9 export (1920x1080); overlays sit in a centred 9:16 column
) {
    val width get() = if (landscape) even(shortSide * 16 / 9) else shortSide
    val height get() = if (landscape) shortSide else even(shortSide * 16 / 9)
    val cutOnly get() = audio == AudioRoute.SOURCE && !legacy

    /** Features this stage leaves out compared with the full pro edit (user-facing Hinglish names). */
    fun missing(hasBroll: Boolean, hasMusic: Boolean, hasGrade: Boolean, hasSpeed: Boolean, nativeSide: Int): List<String> {
        val m = ArrayList<String>()
        if (overlay == OverlayLevel.NONE) m.add("captions/hook/graphics")
        if (overlay == OverlayLevel.CAPTIONS) m.add("stickers/cards/transitions")
        if (hasBroll && overlay != OverlayLevel.FULL && overlay != OverlayLevel.NONE) m.add("B-roll")
        if (hasGrade && !grade) m.add("colour grade")
        if (!zoom) m.add("zoom punch-ins")
        if (hasSpeed && !speed) m.add("speed-up")
        if (audio == AudioRoute.SOURCE) { if (hasMusic) m.add("music"); m.add("SFX") }
        if (shortSide < nativeSide) m.add("${nativeSide}p se ${shortSide}p")
        return m
    }

    fun describe() = "$id ${width}x$height overlay=$overlay grade=$grade zoom=$zoom speed=$speed audio=$audio"

    companion object {
        fun even(v: Int) = (v / 2) * 2

        /** Output short side for a source: native up to 1080, never below 540. */
        fun nativeSide(srcW: Int, srcH: Int): Int {
            val s = if (srcW <= 0 || srcH <= 0) 1080 else min(srcW, srcH)
            return even(s.coerceIn(540, 1080))
        }

        /** Richest first. Stages that would be identical to an earlier one are dropped. */
        /** [want] = Studio export setting: 0 auto (source size), 720 or 1080 (short side). The fallbacks below stay. */
        fun ladder(nativeSide: Int, want: Int = 0): List<ExportStage> {
            val n = when (want) { 1080 -> 1080; 720 -> min(720, even(nativeSide.coerceIn(540, 1080))); else -> even(nativeSide.coerceIn(540, 1080)) }
            val m = min(n, 720)
            val all = listOf(
                ExportStage("S1-pro", n, OverlayLevel.FULL, grade = true, zoom = true, speed = true, audio = AudioRoute.TRACK),
                ExportStage("S2-pro720", m, OverlayLevel.FULL, grade = true, zoom = true, speed = true, audio = AudioRoute.TRACK),
                ExportStage("S3-nograde", m, OverlayLevel.FULL, grade = false, zoom = true, speed = true, audio = AudioRoute.REMUX),
                ExportStage("S4-captions", m, OverlayLevel.LIGHT, grade = false, zoom = false, speed = false, audio = AudioRoute.REMUX),
                ExportStage("S5-captions", m, OverlayLevel.CAPTIONS, grade = false, zoom = false, speed = false, audio = AudioRoute.REMUX),
                ExportStage("S6-cutonly", m, OverlayLevel.NONE, grade = false, zoom = false, speed = false, audio = AudioRoute.SOURCE),
            )
            val out = ArrayList<ExportStage>()
            for (s in all) if (out.none { it.copy(id = "") == s.copy(id = "") }) out.add(s)
            return out
        }

        /** Diagnostic mode: one feature at a time on top of a bare 720p video-only graph (probes only). */
        fun diagnosticMatrix(nativeSide: Int): List<ExportStage> {
            val m = min(even(nativeSide.coerceIn(540, 1080)), 720)
            val bare = ExportStage("D0-bare", m, OverlayLevel.NONE, grade = false, zoom = false, speed = false, audio = AudioRoute.REMUX)
            return listOf(
                bare,
                bare.copy(id = "D1-captions", overlay = OverlayLevel.CAPTIONS),
                bare.copy(id = "D2-overlayFull", overlay = OverlayLevel.FULL),
                bare.copy(id = "D3-grade", grade = true),
                bare.copy(id = "D4-zoom", zoom = true),
                bare.copy(id = "D5-speed", speed = true),
                bare.copy(id = "D6-audioTrack", audio = AudioRoute.TRACK),
                bare.copy(id = "D7-native", shortSide = even(nativeSide.coerceIn(540, 1080))),
                ExportStage("D8-cutonly", m, OverlayLevel.NONE, grade = false, zoom = false, speed = false, audio = AudioRoute.SOURCE),
            ) + ladder(nativeSide).first().copy(id = "D9-fullPro") +
                ExportStage("D10-legacyV16", 1080, OverlayLevel.FULL, grade = true, zoom = true, speed = true, audio = AudioRoute.SOURCE, legacy = true)
        }
    }
}

/**
 * Stage time <-> edit time. The edit (captions, SFX, music) is laid out at [edlSpeed]; a stage that drops the
 * speed effect plays the kept part at 1.0x, so its main part is [edlSpeed]x longer. The tail (thumbnail end) is
 * never sped up.
 */
class TimeWarp(val edlMainMs: Long, val edlOutMs: Long, val edlSpeed: Float, val stageSpeed: Float) {
    val factor: Float = if (stageSpeed <= 0f) 1f else edlSpeed / stageSpeed
    val stageMainMs: Long = (edlMainMs * factor.toDouble()).roundToLong()
    val stageOutMs: Long = stageMainMs + max(0L, edlOutMs - edlMainMs)
    fun toEdl(stageMs: Long): Long = if (stageMs < stageMainMs) (stageMs / factor.toDouble()).roundToLong() else edlMainMs + (stageMs - stageMainMs)
    fun toStage(edlMs: Long): Long = if (edlMs < edlMainMs) (edlMs * factor.toDouble()).roundToLong() else stageMainMs + (edlMs - edlMainMs)
}

/** One line per attempt; the whole log persists (SharedPreferences) even when a later stage succeeds. */
class ExportLog(val device: String, val sdk: Int, val source: String) {
    data class Attempt(val stage: String, val kind: String, val ok: Boolean, val ms: Long, val detail: String)
    val attempts = ArrayList<Attempt>()
    var final: String? = null
    var degraded: List<String> = emptyList()
    var onChange: (() -> Unit)? = null
    /** v1.8 edit-plan lines (source/kept duration, cuts with reasons, transcript + decode health, B-roll/captions). */
    var plan: String = ""
    fun add(stage: String, kind: String, ok: Boolean, ms: Long, detail: String) { attempts.add(Attempt(stage, kind, ok, ms, detail)); onChange?.invoke() }
    /** The first failure of the richest stage (S1) — the exact pro error, kept even after a fallback succeeds. */
    val proError: String? get() = attempts.firstOrNull { !it.ok }?.let { "${it.stage} ${it.kind}: ${it.detail}" }

    fun text(): String {
        val sb = StringBuilder()
        sb.append("Friday export v").append(AppVersion.NAME).append(" (").append(AppVersion.CODE).append(") | Android ").append(sdk).append(" | ").append(ExportSupport.clean(device, 48)).append('\n')
        sb.append("Source: ").append(source).append('\n')
        if (plan.isNotBlank()) sb.append(plan.trimEnd()).append('\n')
        sb.append("Result: ").append(final ?: "FAILED").append('\n')
        if (degraded.isNotEmpty()) sb.append("Missing vs full pro: ").append(degraded.joinToString(", ")).append('\n')
        proError?.let { sb.append("Pro error: ").append(it).append('\n') }
        for (a in attempts) sb.append(if (a.ok) "PASS " else "FAIL ").append(a.stage).append(' ').append(a.kind).append(' ')
            .append(a.ms).append("ms").append(if (a.detail.isNotBlank()) " | " + a.detail else "").append('\n')
        sb.append("No file paths, login details or video contents included.")
        return sb.toString()
    }
}
