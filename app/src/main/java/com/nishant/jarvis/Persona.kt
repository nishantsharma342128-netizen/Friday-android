package com.nishant.jarvis

import android.graphics.Color

/**
 * v1.4: two assistants in one app. JARVIS (cyan) does everything as before; FRIDAY (warm orange/magenta) is
 * Nishant's YouTube/video manager and owns the auto video editor. Main-thread state, remembered in Prefs.
 */
object Persona {
    const val JARVIS = "jarvis"
    const val FRIDAY = "friday"
    /** v1.13: EDITH, the AI coder (websites / web apps / Android project export). Electric purple + cyan. */
    const val EDITH = "edith"
    const val FRIDAY_DEFAULT_VOICE = "en-US-AvaMultilingualNeural"
    /** "Emma Boss" (Emma multilingual +8% rate +10 Hz) — distinct from JARVIS (Ava Boss) and FRIDAY (Ava). */
    const val EDITH_DEFAULT_VOICE = "boss:emma"

    private val cur: String get() = try { Prefs.persona } catch (_: Exception) { JARVIS }
    val isFriday: Boolean get() = cur == FRIDAY
    val isEdith: Boolean get() = cur == EDITH
    /** FRIDAY and EDITH are female (verb forms in replies). */
    val isFemale: Boolean get() = isFriday || isEdith
    val name: String get() = "Friday"   // v0.4.0: one visible AI
    val title: String get() = "Friday"   // v0.4.0: one AI, named Friday

    /** Edge voice for the active persona. */
    fun voice(): String = when { isFriday -> Prefs.fridayVoice; isEdith -> Prefs.edithVoice; else -> Prefs.naturalVoice }

    // palette: [main, secondary, light, deep]
    val accent: Int get() = customColor() ?: when { isFriday -> Color.rgb(255, 138, 61); isEdith -> Color.rgb(168, 85, 247); else -> Color.rgb(0, 229, 255) }
    /** v1.24 "JARVIS ka colour badal": his own colour for the active AI (0 = default palette). */
    fun customColor(p: String = cur): Int? = try { HomeLook.look.personaColor(p).takeIf { it != 0 } } catch (_: Throwable) { null }
    val accent2: Int get() = when { isFriday -> Color.rgb(255, 77, 166); isEdith -> Color.rgb(34, 211, 238); else -> Color.rgb(20, 241, 217) }
    val accentLight: Int get() = when { isFriday -> Color.rgb(255, 214, 170); isEdith -> Color.rgb(216, 180, 254); else -> Color.rgb(127, 246, 255) }
    val accentDeep: Int get() = when { isFriday -> Color.rgb(214, 60, 120); isEdith -> Color.rgb(126, 34, 206); else -> Color.rgb(0, 184, 212) }

    /** hue rotation (degrees) applied to the cyan face page while FRIDAY / EDITH is active. */
    val faceHue: Int get() = hueFor(cur)
    fun hueFor(p: String): Int = when (p) { FRIDAY -> 165; EDITH -> 85; else -> 0 }

    var listener: ((String) -> Unit)? = null

    /** v2.1: ISHA is the only assistant. Old JARVIS / FRIDAY values (saved prefs, wake words, routing) read as ISHA. */
    fun unify(p: String): String = if (p == JARVIS || p == FRIDAY) EDITH else p

    fun set(who0: String) {
        val who = unify(who0)
        if (Prefs.persona == who) return
        Prefs.persona = who
        try { CharacterStore.apply(who) } catch (_: Throwable) {}   // v1.55: each AI's own look (if he picked one)
        listener?.invoke(who)
    }

    /** v1.67: a switch asked for by ROUTING (wake word, hand-off, chain step, a screen opening). In ISHA boss mode ISHA never
     *  leaves the screen — JARVIS / FRIDAY get the job behind her. His own explicit picks (persona chips) still use [set]. */
    fun route(who0: String) {
        val who = unify(who0)
        if (who != EDITH && IshaBoss.active()) { try { Assistant.addLog("SYS", "💜 Friday boss: ${PersonaOwner.display(who)} kaam ho raha hai") } catch (_: Throwable) {}; return }
        set(who)
    }

    /** Extra line for the Gemini system prompt. v1.14.1: + FRIDAY Masti mode block when ON. */
    fun promptLine(): String = (promptLineFor(cur, Masti.enabled(cur), try { Prefs.callBoss } catch (_: Throwable) { true }) + " " + McuHooks.promptExtra(cur) + " " + (try { CharacterStore.promptFor(cur) } catch (_: Throwable) { "" }) + (if (cur == EDITH && DeskBuddyGate.open) " " + DeskBuddyPersona.PROMPT else "")).trim()   // v1.21 MCU block · v1.55 swabhaav · v1.66 Desk Buddy ISHA add-on (only while its screen is open)

    /** Pure (unit-tested): the persona line for [p] (+ its own Masti block when [masti]). */
    fun promptLineFor(p: String, masti: Boolean, callBoss: Boolean = true): String =
        (if (masti) basePromptLine(p) + " " + Masti.promptAddon(p, callBoss) else basePromptLine(p)).trim()

    /** v1.63 EDITH ka andaaz (his "sassy, playful, thodi naughty"): young Indian girl, natural Hinglish, teasing — fun, never romantic/sexual; short replies. */
    const val EDITH_VIBE = "Andaaz: young Indian ladki, natural Hinglish, playful, teasing, sassy aur confident, thodi naughty masti wali (mazaak, chhed-chhaad — kabhi romantic ya sexual nahi). Jawab chhote rakho (1-2 line), jab tak wo detail na maange."

    fun basePromptLine(p: String): String = if (p == EDITH && IshaBoss.on()) IshaBossCore.BOSS_PROMPT   // v1.67 ISHA = boss
    else if (p == JARVIS && IshaBoss.on()) IshaBossCore.CODER_PROMPT
    else if (p == EDITH)
        "Tum Friday ho: Nishant ki ek hi AI assistant (female, sharp, friendly, thodi nerdy). General sawaal, chat, WhatsApp, calls, music, apps, video, websites aur code — sab tumhara kaam hai, aur har baat tum khud sambhaalti ho. Apne aap ko Friday bolo. Female verb forms use karo (main kar rahi hoon). " + EDITH_VIBE
    else if (p == FRIDAY)
        "Tum abhi Friday ho: Nishant ki YouTube manager (female, confident, friendly, thodi witty). Video editing, Shorts, titles, hooks, YouTube growth tumhara kaam hai. Apne aap ko Friday bolo, Friday nahi. Female verb forms use karo (main karti hoon, bata rahi hoon)."
    else ""
}
