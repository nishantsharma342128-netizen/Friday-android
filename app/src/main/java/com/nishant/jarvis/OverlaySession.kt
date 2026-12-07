package com.nishant.jarvis

import java.util.Locale

/**
 * v1.50 overlay = full assistant (Nishant, Nov 1 9:42 AM): "jab tak command pura na ho jarvis sleep mai na jaye, pura hone ke baad
 * bole 'sir task done' ya result bole, uske baad sleep mode mai jaye, aur mujhe baat karni ho to overlay par hi kar saku".
 *
 * The overlay session as a pure state machine (unit-tested in V150Test), driven by [Assistant] + [JarvisHud]:
 *   SLEEP → open() → LISTENING → heard() → WORKING (status on the HUD, never sleeps, wake loop paused, no timeout while a job runs)
 *   → speakStart() → SPEAKING → speakDone(): jobs still running → WORKING; else FOLLOWUP (listens ~7 s for the next sentence, no name needed)
 *   → nothing said / an end word ("bas", "thank you", "so jao") → SLEEP (HUD back to the tiny orb, wake loop resumes).
 * Long jobs (image / 3D / video / AI answers) register with jobStart/jobEnd; their end says "Sir, task done" + the result (or the reason it failed).
 */
object OverlaySession {
    enum class S { SLEEP, LISTENING, WORKING, SPEAKING, FOLLOWUP }
    data class Turn(val you: String, var reply: String = "")

    sealed class Fx {
        /** Listen again (follow-up, no name needed) after [delayMs]. */
        data class Listen(val delayMs: Long) : Fx()
        /** Say this (task done / failed / bye). */
        data class Say(val text: String) : Fx()
        /** Session over: HUD → orb, wake loop resumes. */
        object Sleep : Fx() { override fun toString() = "Sleep" }
    }

    const val FOLLOW_MS = 7000L
    const val FOLLOW_LISTEN_DELAY_MS = 450L
    /** Safety: a job that never reports back (crash / killed) releases the session after this long. */
    const val JOB_MAX_MS = 15 * 60_000L
    /** A heard command with no reply, no job and no "done" for this long → "Sir, ho gaya" is not said; the session just sleeps. */
    const val SILENT_DONE_MS = 30_000L
    const val MAX_TURNS = 4
    /** LISTENING / FOLLOWUP this long (no recognizer ended it) → the session sleeps. */
    const val STALE_LISTEN_MS = 20_000L

    private val END = listOf("bas", "bas karo", "bas kar", "bas ho gaya", "thank you", "thanks", "thankyou", "thank u", "shukriya", "dhanyavad", "dhanyawad",
        "so jao", "so ja", "sojao", "sleep", "band karo", "band kar", "bye", "bye bye", "ok bye", "rehne do", "kuch nahi", "that's all", "thats all", "stop", "chup",
        "बस", "थैंक यू", "शुक्रिया", "धन्यवाद", "सो जाओ", "बंद करो")

    /** A short sentence that only says "that's it" (never "bas WhatsApp kholo"). */
    fun isEndWord(text: String): Boolean {
        val t = text.lowercase(Locale.ROOT).replace(Regex("[^\\p{L}\\p{N}' ]"), " ").replace(Regex("\\s+"), " ").trim()
            .removePrefix("jarvis ").removeSuffix(" jarvis").removePrefix("ok ").removeSuffix(" sir").removeSuffix(" boss").removeSuffix(" bhai").trim()
        if (t.isEmpty() || t.split(" ").size > 4) return false
        return END.any { t == it || t == "$it ji" || t == "ok $it" || t == "$it yaar" }
    }

    class Machine {
        var state = S.SLEEP; private set
        /** when [state] last changed (stale LISTENING / FOLLOWUP with no recognizer → sleep). */
        var stateAt = 0L; private set
        var jobs = LinkedHashMap<Int, Triple<String, Long, Long>>(); private set
        private var nextJob = 1
        var followUntil = 0L; private set
        var ending = false; private set
        var heardAt = 0L; private set
        private var hasHeard = false
        var replied = false; private set
        val turns = ArrayList<Turn>()
        val log = ArrayList<String>()

        val awake get() = state != S.SLEEP
        val working get() = jobs.isNotEmpty()
        fun jobLabel(): String? = jobs.values.lastOrNull()?.first

        /** Overlay / orb / HUD mic opened a listen. */
        fun open(): List<Fx> { if (state == S.SLEEP) { turns.clear(); ending = false }; state = S.LISTENING; log.add("open"); return emptyList() }

        /** He said (or typed) something in the session. */
        fun heard(text: String, now: Long): List<Fx> {
            if (!awake) open()
            turns.add(Turn(text.trim())); while (turns.size > MAX_TURNS) turns.removeAt(0)
            heardAt = now; hasHeard = true; replied = false
            if (isEndWord(text)) { ending = true; state = S.SPEAKING; log.add("end"); return listOf(Fx.Say("Theek hai sir, main yahin hoon. \"Friday\" bolna.")) }
            state = S.WORKING; log.add("heard"); return emptyList()
        }

        fun reply(text: String) { replied = true; turns.lastOrNull()?.let { t -> t.reply = if (t.reply.isEmpty()) text.trim() else (t.reply + " " + text.trim()).take(400) } }

        fun speakStart() { if (awake) { state = S.SPEAKING; log.add("speak") } }

        /** The reply finished speaking (TTS onDone / error / watchdog). */
        fun speakDone(now: Long): List<Fx> {
            if (!awake) return emptyList()
            if (ending) return sleep("bye")
            if (working) { state = S.WORKING; log.add("still working"); return emptyList() }
            state = S.FOLLOWUP; followUntil = now + FOLLOW_MS; log.add("followup")
            return listOf(Fx.Listen(FOLLOW_LISTEN_DELAY_MS))
        }

        /** The follow-up listen started. */
        fun listening() { if (awake && state != S.WORKING) state = S.LISTENING }

        /** Follow-up window: nothing said (recognizer silence / timeout) → sleep. */
        fun followMiss(now: Long): List<Fx> = if (awake && !working && (state == S.FOLLOWUP || state == S.LISTENING)) sleep("quiet") else emptyList()
        private var lastSeen = S.SLEEP
        fun tick(now: Long): List<Fx> {
            if (!awake) return emptyList()
            if (state != lastSeen || stateAt == 0L) { lastSeen = state; stateAt = now }
            if ((state == S.LISTENING || state == S.FOLLOWUP) && !working && now - stateAt > STALE_LISTEN_MS) return sleep("stale listen")
            jobs.entries.removeAll { now - it.value.second > it.value.third }
            if (state == S.FOLLOWUP && now > followUntil + 6000) return sleep("follow timeout")
            if (state == S.WORKING && !working && !replied && hasHeard && now - heardAt > SILENT_DONE_MS) return sleep("silent")
            return emptyList()
        }

        /** An action finished without saying anything (it only resumed the wake loop): JARVIS says it is done. */
        fun silentDone(now: Long): List<Fx> {
            if (state != S.WORKING || working || replied || !hasHeard || now - heardAt > SILENT_DONE_MS) return emptyList()
            replied = true; log.add("silent done")
            return listOf(Fx.Say("Sir, task done."))
        }

        fun jobStart(label: String, now: Long, maxMs: Long = JOB_MAX_MS): Int { val id = nextJob++; jobs[id] = Triple(label, now, maxMs); if (awake && state != S.SPEAKING) state = S.WORKING; log.add("job+ $label"); return id }

        /** A long job ended: "Sir, task done" + its one-line result, or the plain reason it failed. */
        fun jobEnd(id: Int, ok: Boolean, result: String, now: Long): List<Fx> {
            val j = jobs.remove(id) ?: return emptyList()
            log.add("job- ${j.first} $ok")
            if (!awake) return emptyList()
            val line = if (ok) "Sir, task done. ${result.trim()}".trim() else "Sir, ${j.first} nahi ho paya. ${result.trim()}".trim()
            return listOf(Fx.Say(line))
        }

        /** User closed the HUD (swipe / long press) → everything off. */
        fun close(): List<Fx> = if (awake) sleep("closed") else emptyList()

        private fun sleep(why: String): List<Fx> { state = S.SLEEP; lastSeen = S.SLEEP; stateAt = 0L; ending = false; followUntil = 0L; heardAt = 0L; hasHeard = false; log.add("sleep $why"); return listOf(Fx.Sleep) }

        /** The wake loop ("Jarvis") stays off while the session is awake. */
        fun holdsMic() = awake
    }

    val m = Machine()
    val awake get() = m.awake
}

/** v1.50: the compact chat card text on the HUD (earlier turns; the live turn stays in the big lines). Pure, unit-tested. */
object HudChat {
    fun history(turns: List<OverlaySession.Turn>, maxChars: Int = 90): String {
        val older = turns.dropLast(1).takeLast(2)
        return older.joinToString("\n") { t ->
            "Tu: " + t.you.take(maxChars) + (if (t.reply.isNotBlank()) "\n" + Persona.name.take(1).uppercase() + Persona.name.drop(1).lowercase() + ": " + t.reply.replace("\n", " ").take(maxChars) else "")
        }
    }
}
