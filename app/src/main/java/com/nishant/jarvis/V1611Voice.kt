package com.nishant.jarvis

// ================================================================================================ v1.61.1 spoken commands = typed commands
// His Nov 2 bug: every phone command worked TYPED but none SPOKEN ("mujhe nahi mila"). Causes found in code:
//  1. A hi-IN / mixed recogniser writes Devanagari ("यूट्यूब खोलो और सर्च पे टैप करो"); the letter-by-letter guess made "sarch" / "taip",
//     so the chain splitter gave up and the whole sentence went to the chat brain as Cmd.Ai.
//  2. JARVIS's own mic (overlay follow-up / wake follow-up) counted as "step still busy" in the team plan and stayed open during a chain,
//     so a spoken chain stalled ("jawab nahi mila (90 s)") and the target app's own audio could come back as commands.
//  3. A chain still marked running made the next spoken chain fall to ONE Cmd.Tap("youtube kholo aur search") → "screen pe nahi mila".
//  (Recogniser punctuation on Latin text was checked too: "YouTube kholo, aur Search pe tap karo." already splits like typing — left alone.)
//  4. With JARVIS's listening window active, scroll / type looked only at the ACTIVE window (= JARVIS's own), not the app below it.
// This file is the pure part (unit-tested); the hooks live where they always were (Assistant.handleText, McuAgent, PowerPack, a11y service).

object VoiceRoute {
    private val chainParse: (String) -> Cmd = { t -> PersonaRouter.chainParse(t) { CommandParser.parse(it) } }

    /**
     * The text the router should use instead of [text], or null = keep the original (already clean, or not a phone command — a Hindi
     * question still reaches the chat brain exactly as he said it). Same normaliser for voice and the Hindi keyboard.
     */
    fun routeText(text: String, voice: Boolean): String? {
        if (text.isBlank()) return null
        // Latin text (typed or spoken, with or without the recogniser's commas / full stop) already parses exactly like typing — untouched.
        if (!TextUtil.hasDevanagari(text)) return null
        var n = AppCmd.voiceText(text, voice)
        // "जार्विस …" only becomes "jarvis …" here, after the recogniser hook's own Latin name check — drop it the same way (Assistant.kt)
        if (WakeStrict.words(n).any { WakeStrict.isJarvis(it) }) n = VoiceFlow.stripName(n)
        if (n.isBlank() || n == text.trim()) return null
        return if (isCommand(n)) n else null
    }

    /** A phone command (or a ≥2-step chain) the local router understands — the same test typing passes. */
    fun isCommand(t: String): Boolean = try {
        MultiStep.split(t, chainParse) != null || MultiStep.actionable(chainParse(t)) || otherLayers(t)
    } catch (_: Throwable) { false }

    /** v1.62 (voice audit fix 3): a command only the hands-free router / home screens / Earth / Modes / trip understand is a command too
     *  (was: CommandParser only, so "जार्विस पर वापस आओ", "नक्शा खोलो", "गोवा घूमने जाना है" stayed Devanagari and fell to chat). */
    fun otherLayers(t: String): Boolean {
        val r = try { HfRouter.route(t)?.tool } catch (_: Throwable) { null }
        if (r != null && r != "chat") return true
        if (try { TripParser.isTripRequest(t) } catch (_: Throwable) { false }) return true
        if (try { HomeCmds.parse(t) != null } catch (_: Throwable) { false }) return true
        if (try { DeskBuddyVoice.parse(t) != null } catch (_: Throwable) { false }) return true   // v1.66
        return try { ModeVoice.parse(t, Modes.BUILTINS, null) != null } catch (_: Throwable) { false }
    }

    /** A new spoken/typed ≥2-step chain while an older one is still marked running → the new ask wins (never parsed as one Tap). */
    fun isNewChain(t: String): Boolean = try { MultiStep.split(t, chainParse) != null } catch (_: Throwable) { false }

    /** Team-plan step settle: is the step still busy? JARVIS's OWN mic (no question pending) is not the step being busy. */
    fun stepBusy(asking: Boolean, handsBusy: Boolean, state: JState): Boolean =
        asking || handsBusy || state == JState.SPEAKING || state == JState.THINKING

    /** While a chain / team plan runs, JARVIS does not open its own follow-up mic (the app on screen may be playing sound). */
    fun followUpAllowed(chainRunning: Boolean): Boolean = !chainRunning
}

/** Which window is "the app" for screen control — never JARVIS's own (HUD, face, listening window, checklist). Pure. */
object OwnWindows {
    data class W(val pkg: String?, val isApp: Boolean, val active: Boolean, val l: Int = 0, val t: Int = 0, val r: Int = 0, val b: Int = 0)

    /** Index of the window to act in: the active one if it is not ours, else the top-most other app window, else any other window. */
    fun pick(ws: List<W>, own: String): Int {
        val a = ws.indexOfFirst { it.active && it.pkg != null && it.pkg != own }
        if (a >= 0) return a
        val app = ws.indexOfFirst { it.isApp && it.pkg != null && it.pkg != own }
        if (app >= 0) return app
        return ws.indexOfFirst { it.pkg != null && it.pkg != own }
    }

    /** True when ([x],[y]) lands on one of JARVIS's own windows (a coordinate tap there would hit JARVIS, not the app). */
    fun ownAt(ws: List<W>, own: String, x: Int, y: Int): Boolean = ws.any { it.pkg == own && x >= it.l && x < it.r && y >= it.t && y < it.b }
}
