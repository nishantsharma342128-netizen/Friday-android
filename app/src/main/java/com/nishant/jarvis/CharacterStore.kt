package com.nishant.jarvis

import android.content.Context

/**
 * v1.55 "character options" (his Nov 1 1:58 PM ask: "isme kuch character options bhi dal de jo mai character bhi change kar saku").
 * Per AI: a LOOK (cartoon character / asli chehra / hologram / sirf orb) and a SWABHAAV (Normal / Shaant / Masti / Strict).
 * Masti is the existing v1.14.1 Masti mode (same Prefs); Shaant / Strict add one line to that AI's prompt. The look is applied
 * whenever that AI becomes active (only if he picked one — nothing changes for him until he does). Options are pure + unit-tested.
 */
object CharacterStore {
    data class Opt(val id: String, val emoji: String, val label: String, val help: String)

    val LOOKS = listOf(
        Opt("cartoon", "🧍", "Cartoon character", "Poora animated character, haath hilata hai"),
        Opt("face", "🙂", "Asli chehra", "Realistic chehra (Friday ladka, Friday ladki)"),
        Opt("holo", "💠", "Hologram chehra", "Purana neela hologram"),
        Opt("orb", "🌀", "Sirf orb", "Koi chehra nahi, bas chamakta orb"))
    val TONES = listOf(
        Opt("normal", "🙂", "Normal", "Seedha aur friendly"),
        Opt("calm", "😌", "Shaant", "Araam se, dheere, chhote jawab"),
        Opt("masti", "😏", "Masti", "Mazaak, witty, thoda flirty (PG-13)"),
        Opt("strict", "🧐", "Strict", "Sirf kaam ki baat, koi mazaak nahi"))

    /** Pure: the extra prompt line for a swabhaav (masti uses the Masti block itself). */
    fun tonePrompt(tone: String): String = when (tone) {
        "calm" -> "Swabhaav: shaant — araam se, soft aur chhote jawab do, jaldi-baazi ya zyada josh nahi."
        "strict" -> "Swabhaav: strict aur professional — sirf kaam ki baat, seedha point, koi mazaak ya flirting nahi."
        else -> ""
    }

    /** Pure: what the overlay prefs become for a look (characterMode, faceMode, realFace, assistOrb). */
    data class LookPrefs(val characterMode: Boolean, val faceMode: Boolean, val realFace: Boolean?, val assistOrb: Boolean)
    fun lookPrefs(look: String): LookPrefs? = when (look) {
        "cartoon" -> LookPrefs(true, true, null, false)
        "face" -> LookPrefs(false, true, true, false)
        "holo" -> LookPrefs(false, true, false, false)
        "orb" -> LookPrefs(false, false, null, true)
        else -> null
    }

    private fun sp(ctx: Context? = JarvisApp.ctx) = (ctx ?: AppCtx.ctx)?.getSharedPreferences("jarvis_v155", Context.MODE_PRIVATE)

    /** The look he picked for [p] (null = never picked: the app's current overlay look stays). */
    fun lookSet(p: String): String? = try { sp()?.getString("char_look_$p", null) } catch (_: Throwable) { null }
    /** What the row shows: his pick, else what the overlay prefs say now. */
    fun look(p: String): String = lookSet(p) ?: try { when { Prefs.characterMode -> "cartoon"; Prefs.assistOrb -> "orb"; Prefs.realFace -> "face"; else -> "holo" } } catch (_: Throwable) { "cartoon" }
    fun setLook(p: String, look: String) {
        try { sp()?.edit()?.putString("char_look_$p", look)?.apply() } catch (_: Throwable) {}
        if (try { Prefs.persona } catch (_: Throwable) { Persona.JARVIS } == p) apply(p)
    }
    /** Called on every persona switch: that AI's own look (only if he chose one). */
    fun apply(p: String) {
        val lp = lookPrefs(lookSet(p) ?: return) ?: return
        try {
            Prefs.characterMode = lp.characterMode; Prefs.faceMode = lp.faceMode; Prefs.assistOrb = lp.assistOrb
            lp.realFace?.let { Prefs.realFace = it }
            PowerPack.faceRefresh?.invoke()
        } catch (_: Throwable) {}
    }

    fun tone(p: String): String = try {
        if (Prefs.mastiAll && Prefs.mastiFor(p)) "masti" else sp()?.getString("char_tone_$p", null)?.takeIf { it != "masti" } ?: "normal"
    } catch (_: Throwable) { "normal" }
    fun setTone(p: String, tone: String) {
        try { sp()?.edit()?.putString("char_tone_$p", tone)?.apply() } catch (_: Throwable) {}
        try { if (tone == "masti") { Prefs.mastiAll = true; Prefs.setMastiFor(p, true) } else Prefs.setMastiFor(p, false) } catch (_: Throwable) {}
    }
    /** The prompt line for the active AI's swabhaav ("" for Normal / Masti — Masti has its own block). */
    fun promptFor(p: String): String = tonePrompt(tone(p))
}

/** v1.55 ▶ sample lines: each AI speaks in its own style (Hinglish), English-only voices get an English line. Pure. */
object VoiceSamples {
    fun line(persona: String, englishOnly: Boolean, boss: String = "Boss"): String = when (persona) {
        Persona.FRIDAY -> if (englishOnly) "Hi $boss, Friday here. Your video is edited, captions are synced. Shall I post it?"
            else "Hi $boss, main Friday hoon! Teri video ready hai — cuts, captions sab set. Insta pe daal doon?"
        Persona.EDITH -> if (englishOnly) "Hello $boss, Friday here. The build passed. Want me to publish the site?"
            else "Hello $boss, Friday here. Code ready hai, build bhi pass. Website live kar doon?"
        else -> if (englishOnly) "Good evening $boss. Friday online. Shall I call Rahul or set an alarm?"
            else "Haan $boss, main Friday hoon. Batao, Rahul ko call karun ya subah 6 baje ka alarm laga doon?"
    }
    /** Cloud voices need internet (free, no key). Returns the reason a sample can't play, or null. */
    fun blocked(cloud: Boolean, online: Boolean): String? = if (cloud && !online) "Internet chahiye (ye online awaaz hai)" else null
}
