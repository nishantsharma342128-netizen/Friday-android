package com.nishant.jarvis

import java.util.Locale

/**
 * v1.34 JARVIS HUD overlay — the pure half (states, colours, greeting, chips, word-by-word reveal, edge snap, gestures, TTS envelope).
 * His words (Oct 30, 3:42 PM): "overlay ko kuch improve kar kuch accha add kar usme abhi mza nahi a raha hai". Unit-tested in V134HudTest.
 */
object HudCore {
    enum class Mode { SLEEP, WAKE, LISTENING, THINKING, SPEAKING, DONE }

    /** Brain state + the short flow flashes → what the orb shows. WAKE (the passive loop) is SLEEP here: it never reacts to the mic. */
    fun mode(s: JState, flashUntil: Long, doneUntil: Long, now: Long): Mode = when {
        now < flashUntil -> Mode.WAKE
        s == JState.LISTENING -> Mode.LISTENING
        s == JState.THINKING -> Mode.THINKING
        s == JState.SPEAKING -> Mode.SPEAKING
        now < doneUntil -> Mode.DONE
        else -> Mode.SLEEP
    }

    /** Does the orb follow the mic level? Only while it really listens for a command. */
    fun usesMic(m: Mode) = m == Mode.LISTENING

    // ---- palette (his logo colours + persona tints)
    const val TEAL_DEEP = 0xFF0A343F.toInt()
    const val TEAL = 0xFF04717F.toInt()
    const val ORANGE = 0xFFFA963D.toInt()
    const val YELLOW = 0xFFFDE500.toInt()
    const val GLASS = 0xE6061A20.toInt()
    // v0.8.1: overlay palette = plain white / grey (Nishant: "abhi neon color aate hai ye na aaye"). No neon, no glow tint.
    const val OVL_WHITE = 0xFFFFFFFF.toInt()
    const val OVL_LIGHT = 0xFFE6E6E6.toInt()
    const val OVL_GREY = 0xFFBDBDBD.toInt()
    const val OVL_MID = 0xFF9A9A9A.toInt()
    const val OVL_DEEP = 0xFF3C3C3C.toInt()
    const val OVL_PANEL_TOP = 0xFA1E1E1E.toInt()
    const val OVL_PANEL_BOTTOM = 0xFB0C0C0C.toInt()
    data class Tint(val core: Int, val glow: Int, val ring: Int, val deep: Int, val label: String)
    val JARVIS_TINT = Tint(OVL_WHITE, OVL_MID, OVL_GREY, OVL_DEEP, "J.A.R.V.I.S")
    val FRIDAY_TINT = Tint(OVL_WHITE, OVL_MID, OVL_GREY, OVL_DEEP, "F.R.I.D.A.Y")
    val EDITH_TINT = Tint(OVL_WHITE, OVL_MID, OVL_GREY, OVL_DEEP, "E.D.I.T.H")
    fun tint(persona: String): Tint = when (persona) { Persona.FRIDAY -> FRIDAY_TINT; Persona.EDITH -> EDITH_TINT; else -> JARVIS_TINT }

    /** One-line status under the persona name. */
    fun status(m: Mode, persona: String): String = when (m) {
        Mode.SLEEP -> "So raha hoon · \"Friday\" bolo"
        Mode.WAKE -> "Haan sir?"
        Mode.LISTENING -> "Sun raha hoon…"
        Mode.THINKING -> if (persona == Persona.EDITH) "Code soch rahi hoon…" else if (persona == Persona.FRIDAY) "Soch rahi hoon…" else "Processing…"
        Mode.SPEAKING -> "Bol raha hoon"
        Mode.DONE -> "Ho gaya ✓"
    }

    /** "Good evening, Nishant sir" by the hour (Asia/Kolkata clock of the phone). */
    fun greeting(hour: Int, name: String, callBoss: Boolean = false): String {
        val who = if (callBoss || name.isBlank()) "Boss" else "${name.trim().split(" ").first().replaceFirstChar { it.titlecase(Locale.ROOT) }} sir"
        return when (hour) {
            in 4..11 -> "Good morning, $who"
            in 12..16 -> "Good afternoon, $who"
            in 17..21 -> "Good evening, $who"
            else -> "Itni raat ko bhi kaam, $who? Bolo"
        }
    }

    // ---- smart quick chips
    data class Chip(val label: String, val command: String)
    data class ChipCtx(val hour: Int, val persona: String, val torchOn: Boolean = false, val musicPlaying: Boolean = false, val recent: List<String> = emptyList())
    /** v1.36: a chip only counts when the finger went DOWN on it at least [CHIP_ARM_MS] after the chips appeared
     *  (a tap already on its way when the overlay popped up under the thumb is not his choice). */
    const val CHIP_ARM_MS = 600L
    fun chipTapOk(downAt: Long, shownAt: Long): Boolean = downAt - shownAt >= CHIP_ARM_MS
    fun chips(c: ChipCtx, max: Int = 4): List<Chip> {
        val out = ArrayList<Chip>()
        fun add(ch: Chip) { if (out.none { it.command == ch.command || it.label == ch.label } && out.size < max) out.add(ch) }
        when (c.persona) {
            Persona.FRIDAY -> { add(Chip("🎬 Edit", "video edit karo")); add(Chip("#️⃣ Tags", "youtube hashtags banao")) }
            Persona.EDITH -> { add(Chip("💻 Code", "code studio kholo")); add(Chip("🌐 Site", "website banao")) }
        }
        add(if (c.musicPlaying) Chip("⏸️ Music", "music band karo") else Chip("🎵 Music", "music chalao"))
        when (c.hour) {
            in 5..11 -> add(Chip("📋 Plan", "aaj ka plan batao"))
            in 12..17 -> add(Chip("🌦️ Mausam", "aaj ka mausam"))
            in 18..22 -> add(Chip("🏏 Score", "cricket score"))
            else -> add(Chip("⏰ Alarm 6", "subah 6 baje ka alarm lagao"))
        }
        // v1.36: torch is no longer the first (bottom-left, under the thumb) chip
        add(if (c.torchOn) Chip("🔦 Off", "torch off") else Chip("🔦 Torch", "torch on"))
        // last used (most recent first) keeps one slot
        c.recent.firstOrNull { r -> out.none { it.command.equals(r, true) } }?.let { r ->
            val chip = Chip("🕘 " + recentLabel(r), r)
            if (out.size >= max) out[max - 1] = chip else out.add(chip)
        }
        return out.take(max)
    }
    /** "whatsapp kholo" → "WhatsApp"-style short label so 4 chips fit on a 720 px phone. */
    fun recentLabel(cmd: String): String {
        val skip = setOf("kholo", "khol", "karo", "kar", "do", "de", "chalao", "batao", "ka", "ki", "ke", "on", "off", "open", "please", "jarvis")
        val w = cmd.trim().split(Regex("\\s+")).firstOrNull { it.lowercase(Locale.ROOT) !in skip } ?: cmd.trim()
        val t = w.replaceFirstChar { it.titlecase(Locale.ROOT) }
        return if (t.length > 9) t.take(8) + "…" else t
    }
    /** Commands worth remembering as "last used" (not stop words, not one-word fillers). */
    fun rememberable(t: String): Boolean { val w = t.trim().split(Regex("\\s+")); return w.size in 2..8 && !DismissRules.isStop(t) }
    fun pushRecent(list: List<String>, t: String, max: Int = 5): List<String> = (listOf(t.trim()) + list.filter { !it.equals(t.trim(), true) }).take(max)

    // ---- reply text appearing word by word
    fun reveal(text: String, elapsedMs: Long, msPerWord: Long = 110): String {
        if (elapsedMs <= 0) return ""
        val words = text.split(" ")
        val n = (elapsedMs / msPerWord + 1).toInt().coerceAtMost(words.size)
        return words.take(n).joinToString(" ")
    }
    fun revealDone(text: String, elapsedMs: Long, msPerWord: Long = 110) = reveal(text, elapsedMs, msPerWord).length >= text.length

    // ---- TTS-synced waveform: the lip timeline [["A",120],["X",45],…] → mouth openness at time t
    fun openness(viseme: Char): Float = when (viseme) { 'A' -> 1f; 'O' -> 0.9f; 'E' -> 0.75f; 'U' -> 0.6f; 'I' -> 0.55f; 'F' -> 0.35f; 'M' -> 0.12f; 'X' -> 0f; else -> 0.45f }
    fun parseTimeline(json: String): List<Pair<Char, Int>> = try {
        val a = org.json.JSONArray(json); (0 until a.length()).mapNotNull { a.optJSONArray(it)?.let { p -> (p.optString(0).firstOrNull() ?: 'X') to p.optInt(1) } }
    } catch (_: Throwable) { emptyList() }
    fun envelope(tl: List<Pair<Char, Int>>, tMs: Long): Float {
        if (tMs < 0) return 0f
        var acc = 0L
        for ((v, d) in tl) { if (tMs < acc + d) return openness(v); acc += d }
        return 0f
    }

    // ---- floating pill / dot placement
    data class Pos(val x: Int, val y: Int, val right: Boolean)
    /** Snap a dropped dot/pill to the nearer edge; keep it inside the safe band (not under the status bar / nav bar). */
    fun snap(x: Int, y: Int, w: Int, h: Int, screenW: Int, screenH: Int, top: Int, bottom: Int, margin: Int = 0): Pos {
        val right = x + w / 2 > screenW / 2
        val nx = if (right) screenW - w - margin else margin
        val ny = y.coerceIn(top, (screenH - bottom - h).coerceAtLeast(top))
        return Pos(nx, ny, right)
    }

    enum class Gesture { TAP, LONG_PRESS, SWIPE_AWAY, DRAG, NONE }
    /** dx/dy in px, dt in ms. Long-press = hold 550 ms without moving; swipe away = a quick fling > 90 dp sideways or down. */
    fun gesture(dx: Float, dy: Float, dt: Long, density: Float, moved: Boolean): Gesture {
        val slop = 10 * density
        val far = 90 * density
        if (!moved && kotlin.math.abs(dx) < slop && kotlin.math.abs(dy) < slop) return if (dt >= 550) Gesture.LONG_PRESS else Gesture.TAP
        val fast = dt < 380
        if (fast && (kotlin.math.abs(dx) > far || dy > far)) return Gesture.SWIPE_AWAY
        return Gesture.DRAG
    }

    /** After the reply: how long the card stays before shrinking to the dot. */
    const val COLLAPSE_AFTER_MS = 3500L
    const val WAKE_FLASH_MS = 650L
    const val DONE_MS = 1200L
    /** Frame budget: 60 fps while active, ~12 fps for the sleeping dot (battery). */
    fun frameDelayMs(m: Mode, dotOnly: Boolean): Long = if (dotOnly && m == Mode.SLEEP) 83L else 16L
}
