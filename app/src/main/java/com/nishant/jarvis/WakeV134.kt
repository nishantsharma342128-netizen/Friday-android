package com.nishant.jarvis

/**
 * v1.34 "sirf JARVIS bolne pe" (his words Oct 30, 3:42 PM: "background mai active karne ke baad wo khud hi sunta hai bina jarvis bole bhi").
 * Root causes found in v1.33 (code read):
 *  1. Shake-to-talk was ON by default at 2.6 g measured WITH gravity (= a ~1.6 g jolt): tossing the phone on the bed, a pocket on the stairs → the
 *     overlay popped, chimed and ran whatever he said next as a command. No "Jarvis" needed. → [ShakeDetector] + shake default OFF (one-time migration).
 *  2. "Jarvis" anywhere in a sentence woke it (mid-sentence scored 1.0 − 0.15 = 0.85 ≥ 0.80): talking ABOUT his JARVIS app ran the rest as a command,
 *     and "jarv…" glued inside a longer token ("jarvisapp") counted too. → [WakeStrict]: the name must be the first word (after hey/ok…) or alone.
 *  3. FRIDAY / EDITH / "hey AI" were wake words as well ("Friday" is a weekday; Hindi "फ्राइड" (fried) became "friday"). → default "sirf JARVIS".
 *  4. A listen that heard nothing could make Masti mode speak a tease on its own. → [WakeMachine]: a timeout always goes back to sleep silently.
 *  5. The waiting (WAKE) orb pulsed with the mic level, so it LOOKED like it was listening to everything. → the HUD's sleep state ignores the mic.
 *  6. Its own voice: the wake loop restarts ~350 ms after TTS; the tail of a reply that contains "JARVIS" could wake it. → [WakeStrict.isEcho].
 * All pure; unit-tested in V134WakeTest.
 */
object WakeStrict {
    /** v1.67: [ishaMain] = ISHA is the main wake (boss mode); [othersToo] = "JARVIS/FRIDAY naam se bhi jagao" (default OFF in boss mode). */
    data class Settings(val jarvisOnly: Boolean = true, val ishaMain: Boolean = false, val othersToo: Boolean = true)

    sealed class Result {
        abstract val heard: String
        /** [bare] = only the name (no command in the same breath) → chime + listen for ONE command. */
        data class Wake(val persona: String, val rest: String, override val heard: String, val index: Int) : Result() {
            val bare: Boolean get() = !hasCommand(rest)
            fun hit() = WakeWord.Hit(persona, rest, heard, index)
        }
        data class Discard(val reason: String, override val heard: String, val nameSeen: Boolean = false) : Result()
    }

    /** Fillers allowed before the name: "hey jarvis", "ok jarvis", "arre jarvis", Hindi "है जार्विस" (= hey). */
    val LEAD = setOf("hey", "hi", "hello", "ok", "okay", "oye", "oy", "arre", "arey", "are", "o", "oh", "hay", "ae", "ay", "hai", "he", "haan", "yo", "suno", "sun")
    private val JARVIS = setOf(
        "jarvis", "jaarvis", "jarvish", "jarwis", "jaarwis", "jervis", "jarvees", "jarviz", "jarbis", "jarviss", "jarvi", "jaarvees", "jaarvish",
        "jarwish", "jarveez", "jarvice", "jarvas", "jarvies", "jarviis", "jervish", "jarvisji"
    )
    private val FRIDAY = setOf("friday", "fryday", "fraiday", "phraday", "fridey", "fridae", "fraidey", "phriday", "fridayy", "fraidee")
    private val EDITH = setOf("edith", "edeeth", "idith", "eedith", "editha", "aidith", "edithe", "edeth", "eadith", "edithh")
    private val POLITE = setOf("ji", "jee", "please", "plz", "bhai", "sun", "suno", "sunno", "sir", "yaar")
    private val NOT_A_COMMAND = setOf("hey", "ok", "okay", "please", "plz", "hello", "hi", "ji", "haan", "han", "ha", "hmm", "hm", "um", "uh", "aa", "oh", "the", "a")

    /** True only for a real JARVIS spelling — a whole token, never a word that merely contains it. */
    fun isJarvis(w: String): Boolean {
        if (w in JARVIS) return true
        if (w.length !in 5..7 || w[0] != 'j') return false
        return TextUtil.ratio(w, "jarvis") >= 0.83
    }
    // v0.6.0: "Friday" is the only wake word. Jarvis / ISHA / Edith spellings do not wake any more.
    fun personaOf(w: String, jarvisOnly: Boolean): String? = if (w in FRIDAY) Persona.FRIDAY else null
    /** v1.67: ISHA-main wake — "ISHA" / "Hey ISHA" (every IshaAlias spelling, cleaned to "edith") always; JARVIS / FRIDAY only with [Settings.othersToo]. */
    fun personaOf(w: String, s: Settings): String? = if (w in FRIDAY) Persona.FRIDAY else null
    fun hasCommand(rest: String): Boolean = rest.split(" ").any { it.length > 1 && it !in NOT_A_COMMAND }

    fun words(raw: String): List<String> = WakeWord.clean(raw).let { if (it.isBlank()) emptyList() else it.split(" ") }

    /** One recognizer string → Wake or Discard. */
    fun checkOne(raw: String, s: Settings = Settings()): Result {
        val w = words(raw)
        if (w.isEmpty()) return Result.Discard("khaali", raw)
        var lead = 0
        while (lead < w.size && w[lead] in LEAD) lead++
        if (lead >= w.size) return Result.Discard("sirf \"${w.joinToString(" ")}\", naam nahi", raw)
        // "jarvis jarvis torch on" → skip repeats of the name
        val who = personaOf(w[lead], s)
        if (who == null) {
            val mid = w.indexOfFirst { isJarvis(it) || ((!s.jarvisOnly || s.ishaMain) && (it in FRIDAY || it in EDITH)) }
            return if (mid > 0) Result.Discard("naam vaakya ke beech mein (\"${w[mid]}\") — baat Friday ke BAARE mein thi, use bulaya nahi", raw, nameSeen = true)
            else Result.Discard("naam nahi bola", raw)
        }
        var i = lead + 1
        while (i < w.size && personaOf(w[i], s) == who && who != null) i++
        var rest = w.drop(i)
        while (rest.isNotEmpty() && rest[0] in POLITE) rest = rest.drop(1)
        // "jarvis friday ko bolo video edit kare" / "jarvis edith …" → that persona does the job (sirf-JARVIS mode keeps the others reachable)
        var persona = who
        if (rest.isNotEmpty() && (rest[0] in FRIDAY || rest[0] in EDITH)) {
            persona = if (rest[0] in FRIDAY) Persona.FRIDAY else Persona.EDITH
            rest = rest.drop(1); if (rest.firstOrNull() in setOf("ko", "se")) rest = rest.drop(1); if (rest.firstOrNull() in setOf("bolo", "bol", "kaho")) rest = rest.drop(1)
        }
        return Result.Wake(persona, rest.joinToString(" ").trim(), raw, lead)
    }

    /**
     * Every recognizer alternative (confidence order). The first Wake wins; otherwise the most telling Discard.
     * [lastTts] = what JARVIS said last, [msSinceTts] = ms since that speech ended (negative = still speaking).
     */
    fun check(candidates: List<String>?, s: Settings = Settings(), lastTts: String? = null, msSinceTts: Long = Long.MAX_VALUE): Result {
        val list = candidates.orEmpty().filter { it.isNotBlank() }
        if (list.isEmpty()) return Result.Discard("khaali", "")
        if (isEcho(list[0], lastTts, msSinceTts)) return Result.Discard("apni hi awaaz (Friday ka jawab mic mein wapas aaya)", list[0], nameSeen = words(list[0]).any { isJarvis(it) })
        var best: Result.Discard? = null
        for (c in list.take(5)) {
            when (val r = checkOne(c, s)) {
                is Result.Wake -> return r
                is Result.Discard -> if (best == null || (r.nameSeen && !best.nameSeen)) best = r
            }
        }
        return best ?: Result.Discard("naam nahi bola", list[0])
    }

    /** JARVIS hearing itself: speech still playing, or a transcript made mostly of words it just spoke (within 4 s). */
    fun isEcho(heard: String, lastTts: String?, msSinceTts: Long): Boolean {
        if (lastTts.isNullOrBlank()) return false
        if (msSinceTts < 0) return true
        if (msSinceTts > ECHO_WINDOW_MS) return false
        val h = words(heard).filter { it.length > 1 }
        if (h.isEmpty()) return false
        val t = words(lastTts).toSet()
        val inside = h.count { it in t || t.any { x -> x.length >= 4 && TextUtil.ratio(x, it) >= 0.8 } }
        return if (h.size == 1) inside == 1 && msSinceTts < 1500 else inside >= (h.size * 0.6)
    }
    const val ECHO_WINDOW_MS = 4000L
}

/**
 * v1.34 background voice flow as one small state machine (the Assistant drives the recognizer; this decides).
 * SLEEP — quiet: only a [WakeStrict] wake leaves it; everything else is dropped silently (no overlay, no sound, no action).
 * ARMED — "Jarvis" alone was heard: chime + haptic, ONE command for up to [ARM_MS]; nothing / echo → back to SLEEP silently.
 * WORKING — running the command / speaking. The mic is off while it speaks.
 * FOLLOW_UP — only with "Follow-up mode" ON (default OFF): one more command for [FOLLOW_MS] after the reply, no chime; nothing → SLEEP.
 */
class WakeMachine(var followUp: Boolean = false, var settings: WakeStrict.Settings = WakeStrict.Settings()) {
    enum class S { SLEEP, ARMED, WORKING, FOLLOW_UP }
    sealed class Fx {
        object Chime : Fx() { override fun toString() = "Chime" }
        object Haptic : Fx() { override fun toString() = "Haptic" }
        object ShowHud : Fx() { override fun toString() = "ShowHud" }
        object DoneTick : Fx() { override fun toString() = "DoneTick" }
        object Sleep : Fx() { override fun toString() = "Sleep" }
        data class Listen(val ms: Long) : Fx()
        data class Run(val text: String, val persona: String) : Fx()
        data class Ignore(val reason: String) : Fx()
    }
    var state = S.SLEEP
        private set
    var deadline = 0L
        private set
    var lastTts: String? = null
    var ttsEndedAt = 0L
    var speaking = false
    /** v1.57.1: when the current speech started (a "speaking" flag older than [MAX_SPEAK_MS] is stale — see [echoMs]). */
    var speakStartedAt = 0L
        private set
    var transitions = 0
        private set

    private fun go(s: S, until: Long = 0L) { if (s != state) transitions++; state = s; deadline = until }
    private fun msSinceTts(now: Long) = echoMs(now)

    /** v1.57.1 ROOT CAUSE fix ("overlay par kuch sun nahi raha", Gemini voice ON): ms since JARVIS last finished speaking,
     *  negative = still speaking (then EVERY transcript counts as its own echo and is dropped). A Gemini line that was cut
     *  (mic tap / HUD closed / stop) never reported its end, so [speaking] stayed true for ever and "Jarvis" was never heard
     *  again. The Assistant now ends it on every cut; this is the last safety net: no speech lasts longer than [MAX_SPEAK_MS]. */
    fun echoMs(now: Long): Long {
        if (speaking && speakStartedAt > 0L && now - speakStartedAt > MAX_SPEAK_MS) { speaking = false; ttsEndedAt = speakStartedAt + MAX_SPEAK_MS }
        return if (speaking) -1L else if (lastTts == null) Long.MAX_VALUE else now - ttsEndedAt
    }

    /** A final transcript from the passive wake recognizer. */
    fun onWakeTranscript(alts: List<String>, now: Long): List<Fx> {
        if (state != S.SLEEP) return listOf(Fx.Ignore("abhi ${state.name} mein hai"))
        return when (val r = WakeStrict.check(alts, settings, lastTts, msSinceTts(now))) {
            is WakeStrict.Result.Discard -> listOf(Fx.Ignore(r.reason))
            is WakeStrict.Result.Wake -> if (r.bare) { go(S.ARMED, now + ARM_MS); listOf(Fx.Haptic, Fx.Chime, Fx.ShowHud, Fx.Listen(ARM_MS)) }
                else { go(S.WORKING); listOf(Fx.Haptic, Fx.ShowHud, Fx.Run(r.rest, r.persona)) }
        }
    }

    /** The one-command listen (ARMED / FOLLOW_UP) heard [text] (blank = nothing). */
    fun onCommand(text: String?, now: Long): List<Fx> {
        if (state != S.ARMED && state != S.FOLLOW_UP) return listOf(Fx.Ignore("command sunne ka time nahi tha"))
        val t = text?.trim().orEmpty()
        if (t.isBlank() || !WakeStrict.hasCommand(WakeStrict.words(t).joinToString(" "))) { go(S.SLEEP); return listOf(Fx.Ignore("kuch suna nahi"), Fx.Sleep) }
        if (WakeStrict.isEcho(t, lastTts, msSinceTts(now))) { go(S.SLEEP); return listOf(Fx.Ignore("apni hi awaaz"), Fx.Sleep) }
        // "jarvis torch on" said again inside the window → the name is dropped, the job runs
        val again = WakeStrict.checkOne(t, settings)
        val (cmd, persona) = if (again is WakeStrict.Result.Wake) again.rest to again.persona else t to Persona.JARVIS
        if (!WakeStrict.hasCommand(cmd)) { go(S.SLEEP); return listOf(Fx.Ignore("sirf naam dobara"), Fx.Sleep) }
        go(S.WORKING)
        return listOf(Fx.Run(cmd, persona))
    }

    /** The ARMED / FOLLOW_UP window ran out (or the recognizer said no-match). Never speaks, never teases. */
    fun onTimeout(now: Long): List<Fx> {
        if (state != S.ARMED && state != S.FOLLOW_UP) return emptyList()
        if (now < deadline && state == S.ARMED) return listOf(Fx.Listen(deadline - now))
        go(S.SLEEP); return listOf(Fx.Sleep)
    }

    fun onSpeakStart(text: String, now: Long = System.currentTimeMillis()) { speaking = true; lastTts = text; speakStartedAt = now }
    fun onSpeakEnd(now: Long) { speaking = false; ttsEndedAt = now }

    /** The command finished (reply spoken). */
    fun onReplyDone(now: Long): List<Fx> {
        if (state != S.WORKING) return emptyList()
        return if (followUp) { go(S.FOLLOW_UP, now + FOLLOW_MS); listOf(Fx.DoneTick, Fx.Listen(FOLLOW_MS)) } else { go(S.SLEEP); listOf(Fx.DoneTick, Fx.Sleep) }
    }

    /** Mic button / tile / notification: he asked by hand. */
    fun onManual(now: Long): List<Fx> { go(S.ARMED, now + ARM_MS); return listOf(Fx.Chime, Fx.ShowHud, Fx.Listen(ARM_MS)) }

    /** Anything that is not a voice wake (shake, clap) — only when he turned that gesture on. */
    fun onGesture(enabled: Boolean, now: Long): List<Fx> = if (!enabled) listOf(Fx.Ignore("gesture band hai")) else onManual(now)

    fun reset() { go(S.SLEEP) }

    companion object {
        const val ARM_MS = 6000L
        const val FOLLOW_MS = 5000L
        /** v1.57.1: a "still speaking" flag older than this is stale (the longest spoken reply + Gemini watchdog fit inside). */
        const val MAX_SPEAK_MS = 120_000L
    }
}

/**
 * v1.34 real shake = the phone jerked back and forth: ≥3 peaks of LINEAR acceleration (gravity removed) above [thresholdG],
 * alternating direction, inside [windowMs]. One drop on the bed / a step / a car bump is one peak → ignored.
 */
class ShakeDetector(var thresholdG: Float = 1.6f, val windowMs: Long = 900L, val peaks: Int = 3, val cooldownMs: Long = 2500L) {
    private var gx = 0f; private var gy = 0f; private var gz = 0f; private var init = false
    private val times = ArrayList<Long>(); private var lastSign = 0; private var lastFire = -100_000L
    /** (ax..az) in m/s² (raw accelerometer). Returns true when this sample completes a shake. */
    fun onSample(ax: Float, ay: Float, az: Float, now: Long): Boolean {
        if (!init) { gx = ax; gy = ay; gz = az; init = true; return false }
        val a = 0.8f
        gx = a * gx + (1 - a) * ax; gy = a * gy + (1 - a) * ay; gz = a * gz + (1 - a) * az
        val lx = ax - gx; val ly = ay - gy; val lz = az - gz
        val g = 9.80665f
        val dominant = listOf(lx, ly, lz).maxByOrNull { kotlin.math.abs(it) } ?: 0f
        val mag = kotlin.math.sqrt(lx * lx + ly * ly + lz * lz) / g
        times.removeAll { now - it > windowMs }
        if (mag < thresholdG) return false
        val sign = if (dominant >= 0) 1 else -1
        if (sign == lastSign && times.isNotEmpty()) return false   // same direction = the same jolt, not a back-and-forth
        lastSign = sign
        times.add(now)
        if (times.size >= peaks && now - lastFire > cooldownMs) { times.clear(); lastFire = now; lastSign = 0; return true }
        return false
    }
}

/** v1.34 voice-flow settings (Wake test screen). */
object WakeV134Prefs {
    private fun sp() = (JarvisApp.ctx ?: Assistant.app).getSharedPreferences("jarvis_v128", android.content.Context.MODE_PRIVATE)
    /** Default ON: only "Jarvis" wakes (FRIDAY / EDITH are reached as "Jarvis, Friday ko bolo…"). */
    var jarvisOnly: Boolean get() = try { sp().getBoolean("wake_jarvis_only", true) } catch (_: Throwable) { true }; set(v) = sp().edit().putBoolean("wake_jarvis_only", v).apply()
    /** Default OFF: after a reply, back to sleep. ON = one more command without the name for 5 s. */
    var followUp: Boolean get() = try { sp().getBoolean("wake_follow_up", false) } catch (_: Throwable) { false }; set(v) = sp().edit().putBoolean("wake_follow_up", v).apply()
    /** How many sentences without the name were dropped silently (Wake test screen number; the words are NOT stored). */
    var ignored: Int get() = try { sp().getInt("wake_ignored", 0) } catch (_: Throwable) { 0 }; set(v) = try { sp().edit().putInt("wake_ignored", v).apply() } catch (_: Throwable) {}
    fun settings() = WakeStrict.Settings(jarvisOnly, ishaMain = try { Prefs.bossMode } catch (_: Throwable) { false }, othersToo = try { Prefs.wakeOthers } catch (_: Throwable) { true })   // v1.67 ISHA = main wake
}
