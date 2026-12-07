package com.nishant.jarvis

import android.content.Context
import android.content.SharedPreferences

object Prefs {
    private lateinit var sp: SharedPreferences
    /** v1.68: API keys / tokens live in EncryptedSharedPreferences (falls back to [sp] when the keystore is unavailable, e.g. Robolectric). */
    private lateinit var sec: SharedPreferences

    fun init(ctx: Context) {
        sp = ctx.getSharedPreferences("jarvis", Context.MODE_PRIVATE)
        sec = SecretPrefs.open(ctx, sp)
    }
    private fun secS(k: String) = (if (::sec.isInitialized) sec else sp).getString(k, "") ?: ""
    private fun secPut(k: String, v: String) { (if (::sec.isInitialized) sec else sp).edit().putString(k, v).apply() }

    private fun s(k: String, d: String) = sp.getString(k, d) ?: d
    private fun b(k: String, d: Boolean) = sp.getBoolean(k, d)
    private fun f(k: String, d: Float) = sp.getFloat(k, d)

    var userName: String get() = s("name", "Nishant"); set(v) = sp.edit().putString("name", v).apply()
    var apiKey: String get() = secS("gemini_key"); set(v) = secPut("gemini_key", v.trim())
    var model: String get() = s("model", DEFAULT_MODEL); set(v) = sp.edit().putString("model", v.trim().ifBlank { DEFAULT_MODEL }).apply()
    /** Speech-recognition language for commands: en-IN, hi-IN, en-US */
    var speechLang: String get() = s("speech_lang", "en-IN"); set(v) = sp.edit().putString("speech_lang", v).apply()
    /** hinglish | hindi | english */
    var replyStyle: String get() = s("reply_style", "hinglish"); set(v) = sp.edit().putString("reply_style", v).apply()
    var ttsEngine: String get() = s("tts_engine", ""); set(v) = sp.edit().putString("tts_engine", v).apply()
    var voiceName: String get() = s("voice", ""); set(v) = sp.edit().putString("voice", v).apply()
    var speechRate: Float get() = f("rate", 0.95f); set(v) = sp.edit().putFloat("rate", v).apply()
    var pitch: Float get() = f("pitch", 0.85f); set(v) = sp.edit().putFloat("pitch", v).apply()
    var wakeWord: Boolean get() = b("wake", true); set(v) = sp.edit().putBoolean("wake", v).apply()
    var shake: Boolean get() = b("shake", false); set(v) = sp.edit().putBoolean("shake", v).apply()
    var shakeSensitivity: Float get() = f("shake_g", 2.6f); set(v) = sp.edit().putFloat("shake_g", v).apply()
    /** v1.58 Music: "Song bolte hi player screen kholo" (default ON) and "Same type ke gaane chalte raho" (default ON). */
    var musicOpenScreen: Boolean get() = b("music_open_screen", true); set(v) = sp.edit().putBoolean("music_open_screen", v).apply()
    var musicSameVibe: Boolean get() = b("music_same_vibe", true); set(v) = sp.edit().putBoolean("music_same_vibe", v).apply()
    var bubble: Boolean get() = b("bubble", false); set(v) = sp.edit().putBoolean("bubble", v).apply()
    var noBeep: Boolean get() = b("no_beep", true); set(v) = sp.edit().putBoolean("no_beep", v).apply()
    var onDeviceWake: Boolean get() = b("on_device_wake", true); set(v) = sp.edit().putBoolean("on_device_wake", v).apply()
    var listenOnOpen: Boolean get() = b("listen_on_open", false); set(v) = sp.edit().putBoolean("listen_on_open", v).apply()
    var webSearch: Boolean get() = b("web_search", true); set(v) = sp.edit().putBoolean("web_search", v).apply()
    /** v1.16: inject the "yaad rakhna" facts into every AI prompt. */
    var memoryOn: Boolean get() = b("brain_memory_on", true); set(v) = sp.edit().putBoolean("brain_memory_on", v).apply()
    var autoSendWhatsApp: Boolean get() = b("auto_send_wa", true); set(v) = sp.edit().putBoolean("auto_send_wa", v).apply()
    // ---- v1.14 Power Pack
    var hudStyle: String get() = s("hud_style", "reactor"); set(v) = sp.edit().putString("hud_style", v).apply()
    var orbSize: Float get() = f("orb_size", 1f); set(v) = sp.edit().putFloat("orb_size", v).apply()
    var orbPosition: String get() = s("orb_pos", "center"); set(v) = sp.edit().putString("orb_pos", v).apply()
    /** Full-body 2D character instead of the realistic face (face mode must be on to show either). */
    /** v1.14.1: ONE setting for the look — in-app face AND the wake overlay ("Overlay look: Character / Purana face"). Default Character. */
    var characterMode: Boolean get() = b("char_mode", true); set(v) = sp.edit().putBoolean("char_mode", v).apply()
    var greetText: String get() = s("greet_text", Greeting.DEFAULT_TEMPLATE); set(v) = sp.edit().putString("greet_text", v).apply()
    /** v1.14: the right persona takes each job automatically (JARVIS phone/general, FRIDAY video, EDITH code). */
    var autoRoute: Boolean get() = b("auto_route", true); set(v) = sp.edit().putBoolean("auto_route", v).apply()
    var lastGreetDay: String get() = s("last_greet_day", ""); set(v) = sp.edit().putString("last_greet_day", v).apply()
    var greetOnWake: Boolean get() = b("greet_wake", false); set(v) = sp.edit().putBoolean("greet_wake", v).apply()
    var clap: Boolean get() = b("clap", false); set(v) = sp.edit().putBoolean("clap", v).apply()
    var clapSensitivity: Float get() = f("clap_sens", 1f); set(v) = sp.edit().putFloat("clap_sens", v).apply()
    var clapAction: String get() = s("clap_action", "torch"); set(v) = sp.edit().putString("clap_action", v).apply()
    var clapArg: String get() = s("clap_arg", ""); set(v) = sp.edit().putString("clap_arg", v).apply()
    var shakeAction: String get() = s("shake_action", "wake"); set(v) = sp.edit().putString("shake_action", v).apply()
    var shakeArg: String get() = s("shake_arg", ""); set(v) = sp.edit().putString("shake_arg", v).apply()
    var confirmCalls: Boolean get() = b("confirm_calls", true); set(v) = sp.edit().putBoolean("confirm_calls", v).apply()
    var lockEnabled: Boolean get() = b("lock_on", false); set(v) = sp.edit().putBoolean("lock_on", v).apply()
    var lockedApps: Set<String> get() = sp.getStringSet("locked_apps", emptySet()) ?: emptySet(); set(v) = sp.edit().putStringSet("locked_apps", HashSet(v)).apply()
    var lockPhrase: String get() = s("lock_phrase", ""); set(v) = sp.edit().putString("lock_phrase", v.trim()).apply()
    var lockPinHash: String get() = s("lock_pin", ""); set(v) = sp.edit().putString("lock_pin", v).apply()
    var lockBiometric: Boolean get() = b("lock_bio", true); set(v) = sp.edit().putBoolean("lock_bio", v).apply()
    /** Health reminders: minutes between reminders, 0 = off. */
    var remindWater: Int get() = sp.getInt("rem_water", 0); set(v) = sp.edit().putInt("rem_water", v).apply()
    var remindEyes: Int get() = sp.getInt("rem_eyes", 0); set(v) = sp.edit().putInt("rem_eyes", v).apply()
    var remindPosture: Int get() = sp.getInt("rem_posture", 0); set(v) = sp.edit().putInt("rem_posture", v).apply()
    var remindCustom: String get() = s("rem_custom", ""); set(v) = sp.edit().putString("rem_custom", v).apply()
    var remindCustomMin: Int get() = sp.getInt("rem_custom_min", 0); set(v) = sp.edit().putInt("rem_custom_min", v).apply()
    var remindSpeak: Boolean get() = b("rem_speak", true); set(v) = sp.edit().putBoolean("rem_speak", v).apply()
    var quietStart: Int get() = sp.getInt("quiet_start", 23); set(v) = sp.edit().putInt("quiet_start", v).apply()
    var quietEnd: Int get() = sp.getInt("quiet_end", 7); set(v) = sp.edit().putInt("quiet_end", v).apply()
    var greeting: Boolean get() = b("greeting", true); set(v) = sp.edit().putBoolean("greeting", v).apply()
    /** v1.1: where "email karo" sends images / 3D models */
    var myEmail: String get() = s("my_email", ""); set(v) = sp.edit().putString("my_email", v.trim()).apply()
    /** v1.1: his own WhatsApp number, so "WhatsApp pe bhejo" lands in his own chat (Message yourself) */
    var myWhatsApp: String get() = s("my_wa", ""); set(v) = sp.edit().putString("my_wa", v.trim()).apply()
    /** optional free Hugging Face token: more daily quota for "HQ 3D" */
    var hfToken: String get() = secS("hf_token"); set(v) = secPut("hf_token", v.trim())
    var city: String get() = s("city", ""); set(v) = sp.edit().putString("city", v.trim()).apply()
    var serviceWanted: Boolean get() = b("service_wanted", false); set(v) = sp.edit().putBoolean("service_wanted", v).apply()
    /** v1.2: show the 3D face instead of the orb (remembered across restarts). */
    var faceMode: Boolean get() = b("face_mode", false); set(v) = sp.edit().putBoolean("face_mode", v).apply()
    /** v1.3: "natural" = free online neural voice (Edge read-aloud), "phone" = Android TTS. */
    var voiceMode: String get() = s("voice_mode", "natural"); set(v) = sp.edit().putString("voice_mode", v).apply()
    var naturalVoice: String get() = s("natural_voice", EdgeTts.DEFAULT_VOICE); set(v) = sp.edit().putString("natural_voice", v).apply()
    var naturalSpeed: Float get() = f("natural_speed", 1.0f); set(v) = sp.edit().putFloat("natural_speed", v).apply()
    /** v1.4: active assistant: "jarvis" | "friday". */
    var persona: String get() = Persona.unify(s("persona", Persona.EDITH)); set(v) = sp.edit().putString("persona", Persona.unify(v)).apply()   // v2.1: ISHA only
    /** v1.67 ISHA = boss (phone actions); JARVIS = coding and FRIDAY = content work under her. ON by default. */
    var bossMode: Boolean get() = b("boss_mode", !IshaBoss.UNDER_ROBOLECTRIC); set(v) = sp.edit().putBoolean("boss_mode", v).apply()
    /** v1.67 "JARVIS/FRIDAY naam se bhi jagao" — OFF by default: in boss mode only "ISHA" wakes the phone. */
    var wakeOthers: Boolean get() = b("wake_others", false); set(v) = sp.edit().putBoolean("wake_others", v).apply()
    /** v2.2: wake-word chips that are on, comma-separated (WakeChips). "hey_google" default ON. */
    var wakeChips: String get() = s("wake_chips", WakeChips.HEY_GOOGLE); set(v) = sp.edit().putString("wake_chips", v).apply()
    var bossMigrated: Boolean get() = b("boss_migrated", false); set(v) = sp.edit().putBoolean("boss_migrated", v).apply()
    var fridayVoice: String get() = s("friday_voice", Persona.FRIDAY_DEFAULT_VOICE); set(v) = sp.edit().putString("friday_voice", v).apply()
    /** v1.13 EDITH: voice, Gemini model for code ("auto" = best free first, falls through on quota), speak replies, open project. */
    /** v1.13: address him as "Boss" in replies (Gemini prompt + local canned replies). Default ON. */
    var callBoss: Boolean get() = b("call_boss", true); set(v) = sp.edit().putBoolean("call_boss", v).apply()
    /** v1.14.1: FRIDAY "Masti mode 😏" — playful/teasing PG-13 FRIDAY (prompt + canned lines + warmer voice). Default ON; FRIDAY only. */
    var fridayMasti: Boolean get() = b("friday_masti", true); set(v) = sp.edit().putBoolean("friday_masti", v).apply()
    /** v1.14.1 (7:37 PM "masti mode teeno mai ho"): master switch + JARVIS / EDITH toggles, all default ON. */
    var mastiAll: Boolean get() = b("masti_all", true); set(v) = sp.edit().putBoolean("masti_all", v).apply()
    var mastiJarvis: Boolean get() = b("masti_jarvis", true); set(v) = sp.edit().putBoolean("masti_jarvis", v).apply()
    var mastiEdith: Boolean get() = b("masti_edith", true); set(v) = sp.edit().putBoolean("masti_edith", v).apply()
    fun mastiFor(p: String): Boolean = when (p) { Persona.FRIDAY -> fridayMasti; Persona.EDITH -> mastiEdith; else -> mastiJarvis }
    fun setMastiFor(p: String, on: Boolean) { when (p) { Persona.FRIDAY -> fridayMasti = on; Persona.EDITH -> mastiEdith = on; else -> mastiJarvis = on } }
    /** v1.14.1: when the app was last opened (FRIDAY masti "itni der baad yaad aayi?" after a long gap). */
    var lastAppOpenMs: Long get() = sp.getLong("last_app_open_ms", 0L); set(v) = sp.edit().putLong("last_app_open_ms", v).apply()
    val addressName: String get() = if (callBoss) "Boss" else userName.ifBlank { "Boss" }
    /** v1.13 one-time migration: JARVIS → "Ava Boss" voice (his pick, 6:2x PM Oct 26). */
    /** v1.14.1 one-time (his 7:36 PM ask): the name-call overlay + app show the full-body character, not the old faces. */
    fun migrateV1141() {
        if (b("v1141_migrated", false)) return
        sp.edit().putBoolean("char_mode", true).putBoolean("face_mode", true).putBoolean("assist_orb", false).putBoolean("v1141_migrated", true).apply()
    }
    /** v1.34 one-time (his 3:42 PM ask "bs jarvis bolne se hi sune"): shake-to-talk was ON by default and woke JARVIS on every jolt → OFF;
     *  the wake overlay becomes the new JARVIS HUD (old Character / face stay one tap away in Settings → Overlay). */
    fun migrateV134() {
        if (b("v134_migrated", false)) return
        val e = sp.edit().putBoolean("v134_migrated", true).putString("overlay_style", "hud")
        if (s("shake_action", "wake") == "wake") e.putBoolean("shake", false)
        e.apply()
    }
    /** v1.34 wake overlay: "hud" (new arc-reactor pill + glass card) | "classic" (v1.14.1 character / face). */
    var overlayStyle: String get() = s("overlay_style", "hud"); set(v) = sp.edit().putString("overlay_style", v).apply()
    /** v1.45.1: set only when HE flips the overlay switch in Settings (so a migration never overrides his own pick). */
    var overlayStylePicked: Boolean get() = b("overlay_style_picked", false); set(v) = sp.edit().putBoolean("overlay_style_picked", v).apply()
    fun pickOverlayStyle(v: String) { sp.edit().putString("overlay_style", v).putBoolean("overlay_style_picked", true).apply() }
    /** v1.45.1 one-time (his 3:34 PM "overlay wala wahi accha tha" = the small HUD orb): the HUD is the look for everyone
     *  who never picked a style in Settings; the character stays one switch away. */
    fun migrateV1451() {
        if (b("v1451_migrated", false)) return
        val e = sp.edit().putBoolean("v1451_migrated", true)
        if (!overlayStylePicked) e.putString("overlay_style", "hud")
        e.apply()
    }
    var hudSounds: Boolean get() = b("hud_sounds", true); set(v) = sp.edit().putBoolean("hud_sounds", v).apply()
    var hudHaptic: Boolean get() = b("hud_haptic", true); set(v) = sp.edit().putBoolean("hud_haptic", v).apply()
    /** v1.34: after a reply the HUD shrinks to a small glowing dot at the screen edge (tap = listen) instead of vanishing. */
    var hudDot: Boolean get() = b("hud_dot", true); set(v) = sp.edit().putBoolean("hud_dot", v).apply()
    var hudDotRight: Boolean get() = b("hud_dot_right", true); set(v) = sp.edit().putBoolean("hud_dot_right", v).apply()
    var hudDotY: Float get() = f("hud_dot_y", 0.42f); set(v) = sp.edit().putFloat("hud_dot_y", v).apply()
    fun migrateV113() {
        if (b("v113_migrated", false)) return
        sp.edit().putString("natural_voice", "boss:ava").putBoolean("call_boss", true).putBoolean("v113_migrated", true).apply()
    }
    var edithVoice: String get() = s("edith_voice", Persona.EDITH_DEFAULT_VOICE); set(v) = sp.edit().putString("edith_voice", v).apply()
    var edithModel: String get() = s("edith_model", "auto"); set(v) = sp.edit().putString("edith_model", v.trim().ifBlank { "auto" }).apply()
    var edithSpeak: Boolean get() = b("edith_speak", true); set(v) = sp.edit().putBoolean("edith_speak", v).apply()
    var edithProject: String get() = s("edith_project", ""); set(v) = sp.edit().putString("edith_project", v).apply()
    /** v1.4 auto edit defaults (last used options). */
    /** v1.12: YouTube channel for the subscribe end card. avatar = "asset:<name>" (bundled) or an absolute file path. */
    var channelHandle: String get() = s("yt_handle", "@phonetocode"); set(v) = sp.edit().putString("yt_handle", v.trim()).apply()
    var channelAvatar: String get() = s("yt_avatar", "asset:phonetocode"); set(v) = sp.edit().putString("yt_avatar", v).apply()
    /** v1.12 Studio export settings: 0 = auto (phone decides), 720, 1080; fps 30/24/60. */
    var exportHeight: Int get() = sp.getInt("export_h", 0); set(v) = sp.edit().putInt("export_h", v).apply()
    var exportFps: Int get() = sp.getInt("export_fps", 30); set(v) = sp.edit().putInt("export_fps", v).apply()
    var studioAudio: Boolean get() = b("studio_audio", true); set(v) = sp.edit().putBoolean("studio_audio", v).apply()
    var editMusic: String get() = s("edit_music", "loop_hiphop"); set(v) = sp.edit().putString("edit_music", v).apply()
    var editGrade: String get() = s("edit_grade", "cine"); set(v) = sp.edit().putString("edit_grade", v).apply()
    /** v1.5: free Pexels API key for B-roll (optional; without it FRIDAY uses Mixkit's free library). */
    var pexelsKey: String get() = secS("pexels_key"); set(v) = secPut("pexels_key", v.trim())
    /** v0.8.0 YouTube Automation: YouTube Data API key (same private prefs as the other keys; never in a file or zip). */
    var youtubeKey: String get() = secS("youtube_key"); set(v) = secPut("youtube_key", v.trim())
    /** v0.8.0 barge-in: Friday stops talking when Nishant starts speaking (default ON). */
    var bargeIn: Boolean get() = b("barge_in", true); set(v) = sp.edit().putBoolean("barge_in", v).apply()
    /** v0.8.0 Mobile Control switches (Phone Control tab). Default ON. Keys: flashlight, brightness, volume, apps, wa_send, wa_call, reminders. */
    fun mcOn(k: String): Boolean = sp.getBoolean("mc_$k", true)
    fun setMc(k: String, v: Boolean) { sp.edit().putBoolean("mc_$k", v).apply() }
    /** v1.52: his own Pixabay API key (FRIDAY Viral presets' stock clips). Never logged / never in a report. */
    var pixabayKey: String get() = secS("pixabay_key"); set(v) = secPut("pixabay_key", v.trim())
    /** v1.63 each persona's Gemini Live voice (ONE setting per persona; defaults in GeminiVoiceCore.DEFAULTS: Charon / Aoede / Leda). */
    fun geminiVoiceOf(persona: String): String = s("gemini_voice_" + persona.lowercase(), GeminiVoiceCore.DEFAULTS[persona.lowercase()] ?: "Charon")
    fun setGeminiVoice(persona: String, voice: String) { sp.edit().putString("gemini_voice_" + persona.lowercase(), voice.trim()).apply() }
    /** v1.63 real-editor switches (Settings › FRIDAY › Editing): Pixabay B-roll, transitions + whoosh, his bottom shadow, tight cuts. */
    var v163Broll: Boolean get() = b("v163_broll", true); set(v) = sp.edit().putBoolean("v163_broll", v).apply()
    var v163Trans: Boolean get() = b("v163_trans", true); set(v) = sp.edit().putBoolean("v163_trans", v).apply()
    var v163Shadow: Boolean get() = b("v163_shadow", true); set(v) = sp.edit().putBoolean("v163_shadow", v).apply()
    var v163Tight: Boolean get() = b("v163_tight", true); set(v) = sp.edit().putBoolean("v163_tight", v).apply()
    /** v1.5: saved reference styles, JSON object name -> StyleProfile. */
    var stylePresets: String get() = s("style_presets", "{}"); set(v) = sp.edit().putString("style_presets", v).apply()
    /** v1.5: last PRO options (JSON) used as defaults for the next edit. */
    var proDefaults: String get() = s("pro_defaults", ""); set(v) = sp.edit().putString("pro_defaults", v).apply()
    /** v1.32: the one-time move of the old Focused Trader default onto the Creator Reel default has run. */
    var reelMigrated: Boolean get() = b("reel_migrated_v132", false); set(v) = sp.edit().putBoolean("reel_migrated_v132", v).apply()
    /** v1.5 (assistant overlay): bottom overlay shows the orb instead of the face ("orb mode" said while it is up). */
    var assistOrb: Boolean get() = b("assist_orb", false); set(v) = sp.edit().putBoolean("assist_orb", v).apply()
    /** v1.5: optional tiny 1-line live caption under the bottom face (off by default). */
    var assistCaption: Boolean get() = b("assist_caption", false); set(v) = sp.edit().putBoolean("assist_caption", v).apply()
    /** v1.5: one-time prompts already shown (overlay permission / battery exemption). */
    var overlayAsked: Boolean get() = b("overlay_asked", false); set(v) = sp.edit().putBoolean("overlay_asked", v).apply()
    var batteryAsked: Boolean get() = b("battery_asked", false); set(v) = sp.edit().putBoolean("battery_asked", v).apply()
    /** v1.5: keep the screen on while JARVIS/FRIDAY is doing a task. */
    var keepScreenOn: Boolean get() = b("keep_screen_on", true); set(v) = sp.edit().putBoolean("keep_screen_on", v).apply()
    /** v1.24: the look (dark/light, accent, text size, animations, per-AI colours) as JSON (ThemeCmd.Look). */
    var lookJson: String get() = s("look_v124", ""); set(v) = sp.edit().putString("look_v124", v).apply()
    /** v1.24: the 3-slide "naya simple JARVIS" intro was shown once. */
    var v124IntroSeen: Boolean get() = b("v124_intro", false); set(v) = sp.edit().putBoolean("v124_intro", v).apply()
    var onboarded: Boolean get() = b("onboarded", false); set(v) = sp.edit().putBoolean("onboarded", v).apply()
    /** v1.11: the 3-slide intro was shown (existing users never see it automatically). */
    /** v1.11: realistic sprite faces (true) or the old hologram (false, Settings › Advanced). */
    var realFace: Boolean get() = b("real_face", true); set(v) = sp.edit().putBoolean("real_face", v).apply()
    var introSeen: Boolean get() = b("intro_seen", false); set(v) = sp.edit().putBoolean("intro_seen", v).apply()

    var lastLat: Double
        get() = java.lang.Double.longBitsToDouble(sp.getLong("lat", java.lang.Double.doubleToRawLongBits(Double.NaN)))
        set(v) = sp.edit().putLong("lat", java.lang.Double.doubleToRawLongBits(v)).apply()
    var lastLon: Double
        get() = java.lang.Double.longBitsToDouble(sp.getLong("lon", java.lang.Double.doubleToRawLongBits(Double.NaN)))
        set(v) = sp.edit().putLong("lon", java.lang.Double.doubleToRawLongBits(v)).apply()

    const val DEFAULT_MODEL = "gemini-3.5-flash-lite"
    // each model has its own free-tier daily quota, so falling through on 429 keeps answers coming
    val FALLBACK_MODELS = listOf("gemini-3.5-flash-lite", "gemini-3.1-flash-lite", "gemini-flash-lite-latest", "gemini-3.8-flash", "gemini-flash-latest")
}
