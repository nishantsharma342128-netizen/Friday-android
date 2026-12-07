package com.nishant.jarvis

import java.security.MessageDigest
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * v1.14 "JARVIS Power Pack" — the pure (JVM-testable) half: multi-step command splitting, the gesture → action registry,
 * the double-clap detector, app-lock passphrase matching, the time-aware greeting, the HUD style registry and the
 * full-body character animation state machine. Android glue lives in PowerPack.kt / PowerActivity.kt / CharacterView.kt.
 */

// ===================================================================== 9. multi-step commands
object MultiStep {
    data class Step(val text: String, val cmd: Cmd)

    /** Separators between commands ("Instagram kholo aur screenshot lo", "torch on karo phir volume full", "..., then ..."). */
    private val SEP = Regex("\\s*(?:,|;|\\bऔर\\b|\\bफिर\\b|\\b(?:aur phir|aur fir|or phir|uske baad|iske baad|and then|after that|phir|fir|then|aur|and|or)\\b)\\s*", RegexOption.IGNORE_CASE)
    private val VERBS = setOf("kholo", "khol", "open", "lo", "le", "karo", "kar", "kardo", "do", "bhejo", "bhej", "band", "chalu", "on", "off", "bajao", "chalao",
        "dikhao", "batao", "lagao", "badhao", "ghatao", "full", "start", "stop", "call", "screenshot", "badlo", "padho", "laga", "dhundo", "search")

    /** True when a step can safely be run as one action (not a free-form AI question, not empty). */
    fun actionable(c: Cmd): Boolean = c !is Cmd.Ai && c !is Cmd.Empty && c !is Cmd.Stop && c !is Cmd.Sleep && c !is Cmd.ClearChat &&
        c !is Cmd.Remember && c !is Cmd.Forget && c !is Cmd.Recall && c !is Cmd.Maths   // v1.16: "yaad rakhna ki X aur Y" is ONE fact

    /** Splits [raw] into ≥2 locally-understood steps, or null (then it is a normal single command).
     *  Parts that don't parse alone are glued back to the previous part (so "msg bhejo ki main aaunga aur khana khaunga" stays one step). */
    fun split(raw: String, parse: (String) -> Cmd): List<Step>? {
        val text = raw.trim().trimEnd('.', '!', '?', '।')
        if (text.length < 6) return null
        val seps = SEP.findAll(text).toList()
        if (seps.isEmpty()) return null
        val parts = ArrayList<String>()
        var last = 0
        for (m in seps) { parts.add(text.substring(last, m.range.first)); parts.add("\u0000" + m.value); last = m.range.last + 1 }
        parts.add(text.substring(last))
        // pieces alternate text / separator; build steps greedily
        val steps = ArrayList<StringBuilder>()
        var i = 0
        while (i < parts.size) {
            val p = parts[i]
            if (p.startsWith("\u0000")) { i++; continue }
            val piece = p.trim()
            if (piece.isEmpty()) { i++; continue }
            val ok = actionable(parse(piece)) && wc(piece) >= 1
            if (steps.isEmpty() || ok) steps.add(StringBuilder(piece))
            else steps.last().append(parts.getOrNull(i - 1)?.removePrefix("\u0000") ?: " ").append(piece)
            i++
        }
        // merge any leading/inner step that doesn't parse into its neighbour
        val out = ArrayList<Step>()
        for (sb in steps) {
            val s = sb.toString().trim().replace(Regex("\\s+"), " ")
            val c = parse(s)
            if (actionable(c)) out.add(Step(s, c))
            else if (out.isNotEmpty()) { val prev = out.removeAt(out.size - 1); val joined = prev.text + " " + s; out.add(Step(joined, parse(joined))) }
            else return null
        }
        if (out.size < 2 || out.any { !actionable(it.cmd) }) return null
        return out.take(6)
    }

    /** Looks like a chain the local parser missed (≥2 command verbs + a separator) → worth one Gemini split. */
    fun looksChained(raw: String): Boolean {
        val t = raw.lowercase(Locale.ROOT)
        if (!SEP.containsMatchIn(t)) return false
        return t.split(Regex("[^a-z\\u0900-\\u097F]+")).count { it in VERBS } >= 2
    }

    /** Gemini fallback prompt: one plain command per line, nothing else. */
    fun geminiPrompt(raw: String) = "Split this Hinglish voice command for a phone assistant into the separate actions, in order. " +
        "Reply ONLY with a JSON array of short Hinglish commands, each one simple action the assistant understands (e.g. \"instagram kholo\", \"screenshot lo\", \"torch on karo\", \"volume full karo\", \"Rahul ko whatsapp pe hello bhejo\"). " +
        "If it is really one action, reply with a one-element array. Command: " + raw

    fun parseGeminiList(reply: String): List<String> {
        val m = Regex("\\[[\\s\\S]*]").find(reply) ?: return reply.lines().map { it.trim().trimStart('-', '*', ' ', '1', '2', '3', '4', '5', '6', '.', ')') }.filter { it.isNotBlank() }
        return Regex("\"((?:[^\"\\\\]|\\\\.)*)\"").findAll(m.value).map { it.groupValues[1].replace("\\\"", "\"").trim() }.filter { it.isNotBlank() }.toList()
    }

    /** How long to let a step settle before the next one starts (an app needs time to open). */
    fun waitAfter(c: Cmd): Long = when (c) {
        is Cmd.OpenApp, is Cmd.YouTube, is Cmd.WebSearch -> 2600L
        is Cmd.Global -> if (c.action == GlobalAction.SCREENSHOT) 1500L else 900L
        is Cmd.Panel -> 1500L
        is Cmd.Tap, is Cmd.Type, is Cmd.Scroll, is Cmd.Swipe -> 1100L
        is Cmd.Weather, is Cmd.News, is Cmd.Ai -> 4000L
        else -> 900L
    }

    /** Steps after which the chain must stop (a call takes over the screen). */
    fun endsChain(c: Cmd): Boolean = c is Cmd.Call || c is Cmd.WaCall || c is Cmd.Edith || c is Cmd.AutoEdit

    /** "1. Instagram kholo  2. screenshot lo" for the chat log. */
    fun describe(steps: List<Step>) = steps.mapIndexed { i, s -> "${i + 1}. ${s.text}" }.joinToString("\n")

    private fun wc(s: String) = s.trim().split(Regex("\\s+")).size
}

// ===================================================================== 1. wake-up greeting
object Greeting {
    const val DEFAULT_TEMPLATE = "{greet} {boss}! {persona} online hai. Aaj kya karna hai?"
    fun greet(hour: Int): String = when (hour) {
        in 5..11 -> "Good morning"; in 12..16 -> "Good afternoon"; in 17..20 -> "Good evening"; else -> "Itni raat ko jag rahe ho"
    }
    /** Time-aware Hinglish greeting. Template tags: {greet} {name} {boss} {persona} {time} {day}. */
    fun text(hour: Int, minute: Int, name: String, callBoss: Boolean, persona: String, template: String = DEFAULT_TEMPLATE, day: String = ""): String {
        val boss = if (callBoss) "Boss" else name.ifBlank { "Boss" }
        val tpl = template.ifBlank { DEFAULT_TEMPLATE }
        val h12 = if (hour % 12 == 0) 12 else hour % 12
        val time = "$h12:${minute.toString().padStart(2, '0')} " + if (hour < 12) "AM" else "PM"
        return tpl.replace("{greet}", greet(hour)).replace("{name}", name.ifBlank { "Boss" }).replace("{boss}", boss)
            .replace("{persona}", persona).replace("{time}", time).replace("{day}", day).replace(Regex("\\s+"), " ").trim()
    }
}

// ===================================================================== 3. gestures → actions
object GestureActions {
    enum class Arg { NONE, APP, CONTACT, CONTACT_TEXT }
    data class Action(val id: String, val emoji: String, val label: String, val arg: Arg = Arg.NONE)

    val ALL = listOf(
        Action("none", "🚫", "Kuch nahi"),
        Action("wake", "🎤", "Friday ko jagao (sunna)"),
        Action("torch", "🔦", "Torch on/off"),
        Action("screenshot", "📸", "Screenshot lo"),
        Action("open_app", "📱", "App kholo…", Arg.APP),
        Action("music_toggle", "⏯️", "Music play/pause"),
        Action("music_next", "⏭️", "Agla gaana"),
        Action("music_prev", "⏮️", "Pichla gaana"),
        Action("call", "📞", "Contact ko call…", Arg.CONTACT),
        Action("wa_call", "🟢", "WhatsApp call…", Arg.CONTACT),
        Action("wa_msg", "💬", "WhatsApp msg…", Arg.CONTACT_TEXT),
        Action("vol_up", "🔊", "Volume badhao"),
        Action("vol_down", "🔉", "Volume kam"),
        Action("vol_max", "📢", "Volume full"),
        Action("mute", "🔇", "Mute"),
        Action("bright_up", "🔆", "Brightness badhao"),
        Action("bright_down", "🔅", "Brightness kam"),
        Action("dnd", "🌙", "Do Not Disturb on/off"),
        Action("camera", "📷", "Camera kholo"),
        Action("selfie", "🤳", "Selfie camera"),
        Action("read_notifs", "🔔", "Notifications padh ke sunao"),
        Action("time", "🕐", "Time batao"),
        Action("battery", "🔋", "Battery batao"),
        Action("weather", "🌦️", "Mausam batao"),
        Action("news", "📰", "News sunao"),
        Action("home", "🏠", "Home screen"),
        Action("back", "↩️", "Back"),
        Action("recents", "🗂️", "Recent apps"),
        Action("lock", "🔒", "Screen lock"),
        Action("notif_panel", "⬇️", "Notification panel"),
        Action("quick_settings", "⚙️", "Quick settings"),
        Action("wifi", "📶", "WiFi panel"),
        Action("bluetooth", "🦷", "Bluetooth panel"),
        Action("dashboard", "📊", "Live dashboard"),
        Action("screen_ai", "👁️", "Screen dekh ke batao"),
        Action("wallpaper", "🖼️", "Naya wallpaper"),
        Action("youtube", "▶️", "YouTube kholo"),
        Action("edith", "👩‍💻", "Friday kholo"),
        Action("stop", "✋", "Bolna band karo"),
    )
    private val byId = ALL.associateBy { it.id }
    fun get(id: String): Action = byId[id] ?: ALL[0]

    /** The command a gesture runs, or null for the Android-only actions (music keys, DND, camera, notifications, screens). */
    fun toCmd(id: String, arg: String = ""): Cmd? {
        val a = arg.trim()
        return when (id) {
            "torch" -> Cmd.Torch(null)
            "screenshot" -> Cmd.Global(GlobalAction.SCREENSHOT)
            "open_app" -> if (a.isBlank()) null else Cmd.OpenApp(a)
            "call" -> if (a.isBlank()) null else Cmd.Call(a)
            "wa_call" -> if (a.isBlank()) null else Cmd.WaCall(a, false)
            "wa_msg" -> if (a.isBlank()) null else Cmd.WaMessage(a.substringBefore("|").trim(), a.substringAfter("|", "").trim().ifBlank { null })
            "vol_up" -> Cmd.Volume(Level.UP); "vol_down" -> Cmd.Volume(Level.DOWN); "vol_max" -> Cmd.Volume(Level.MAX); "mute" -> Cmd.Volume(Level.MUTE)
            "bright_up" -> Cmd.Brightness(Level.UP); "bright_down" -> Cmd.Brightness(Level.DOWN)
            "time" -> Cmd.Time; "battery" -> Cmd.Battery; "weather" -> Cmd.Weather(null); "news" -> Cmd.News(null)
            "home" -> Cmd.Global(GlobalAction.HOME); "back" -> Cmd.Global(GlobalAction.BACK); "recents" -> Cmd.Global(GlobalAction.RECENTS)
            "lock" -> Cmd.Global(GlobalAction.LOCK); "notif_panel" -> Cmd.Global(GlobalAction.NOTIFICATIONS); "quick_settings" -> Cmd.Global(GlobalAction.QUICK_SETTINGS)
            "wifi" -> Cmd.Panel(PanelType.WIFI); "bluetooth" -> Cmd.Panel(PanelType.BLUETOOTH)
            "youtube" -> Cmd.OpenApp("youtube")
            "edith" -> Cmd.Edith(null)
            "stop" -> Cmd.Stop
            else -> null
        }
    }
    fun summary(id: String, arg: String): String { val a = get(id); return a.emoji + " " + a.label.removeSuffix("…") + if (a.arg != Arg.NONE && arg.isNotBlank()) ": " + arg.replace("|", " → ") else "" }
}

/** Double-clap detector over 20 ms peak-amplitude frames (0..32767). A clap = a sharp onset that dies within ~40-60 ms;
 *  two claps 150-700 ms apart, then ~250 ms of quiet, fire once, then a 1.5 s refractory.
 *  v1.36 (his bug "jarvis bolte hi torch on"): speech must never count. (1) BOTH peaks must be clap-shaped: a ≥3x jump over the previous frame,
 *  under 25 % of the peak by 40 ms and under 10 % by 60 ms (a spoken syllable / our two-note chime decays far slower); (2) any voiced stretch
 *  (≥5 frames = 100 ms above the speech level) cancels what was counted and silences the detector for 1.5 s; (3) [noteSpeech]/[hold] let the listener
 *  silence it around recognized speech and our own chime/tick/TTS; (4) the double only fires after 250 ms of quiet, so "Jar-vis…" never completes. */
class ClapDetector(var sensitivity: Float = 1f) {
    private var floor = 600f
    private var prev = 0
    private var onsetAt = -1L; private var onsetPeak = 0; private var onsetPrev = 0; private var frameIdx = 0; private var shapeOk = true
    private var lastClap = -10_000L
    private var refractoryUntil = 0L
    private var quietUntil = -1L
    private var voicedRun = 0
    private var pendingFireAt = -1L
    var claps = 0; private set
    var rejectedSpeech = 0; private set
    var rejectedShape = 0; private set

    private fun threshold() = max(9000f / sensitivity.coerceIn(0.4f, 2.5f), floor * 5f)
    private fun speechLevel() = max(2500f, floor * 4f)

    /** Someone spoke (wake recognizer RMS / partial / result): ignore everything until 1.5 s after [tMs]. */
    fun noteSpeech(tMs: Long) { hold(tMs + ClapGate.QUIET_AFTER_SPEECH_MS) }
    /** Ignore everything until [untilMs] (our own chime / tick / TTS). */
    fun hold(untilMs: Long) { if (untilMs > quietUntil) quietUntil = untilMs; onsetAt = -1; lastClap = -10_000L; pendingFireAt = -1L }

    /** Feed one frame; returns true when a double clap just completed. [zcr] (zero crossings per sample, -1 = unknown) is extra evidence only. */
    fun feed(peak: Int, tMs: Long, zcr: Float = -1f): Boolean {
        var fired = false
        // voiced stretch (speech / music / a long tone) → cancel everything counted and stay quiet 1.5 s
        if (peak > speechLevel()) voicedRun++ else voicedRun = 0
        if (voicedRun >= 5) { if (voicedRun == 5) rejectedSpeech++; noteSpeech(tMs) }
        if (tMs < quietUntil) { prev = peak; if (onsetAt < 0) floor += ((min(peak, 8000)) - floor) * 0.02f; return false }

        if (pendingFireAt in 0..tMs && onsetAt < 0) { pendingFireAt = -1L; fired = true; claps++ }
        if (onsetAt >= 0) {
            frameIdx++
            val age = tMs - onsetAt
            // the onset may land late in a 20 ms frame, so frames 0 and 1 may both be loud; rising after that = not a clap
            if (peak > onsetPeak) { if (frameIdx > 1) shapeOk = false; onsetPeak = peak }
            if (frameIdx == 2 && peak > onsetPeak * 0.25f) shapeOk = false             // a clap is nearly gone 40 ms after it started…
            if (frameIdx == 3 && peak > onsetPeak * 0.10f) shapeOk = false             // …and gone by 60 ms (a syllable / our chime is still ringing)
            if (frameIdx >= 3 && age >= 60 && peak < onsetPeak * 0.3f) {
                val t = onsetAt; onsetAt = -1
                if (!shapeOk) { rejectedShape++; lastClap = -10_000L; pendingFireAt = -1L }
                else if (pendingFireAt >= 0) { pendingFireAt = -1L; fired = true; claps++ }   // a third clap inside the confirm window: the double stands
                else if (t >= refractoryUntil) {
                    claps++
                    val gap = t - lastClap
                    if (gap in 150..700) { pendingFireAt = tMs + 250; refractoryUntil = t + 1500; lastClap = -10_000L; claps-- } else lastClap = t
                }
            } else if (age > 160) { onsetAt = -1; rejectedShape++; lastClap = -10_000L; pendingFireAt = -1L }
        } else if (peak > threshold() && peak > prev * 3f + 300 && (zcr < 0f || zcr >= 0.08f)) {
            onsetAt = tMs; onsetPeak = peak; onsetPrev = prev; frameIdx = 0; shapeOk = true
        }
        if (onsetAt < 0) floor += ((min(peak, 8000)) - floor) * 0.02f
        prev = peak
        return fired
    }
}

// ===================================================================== 5. voice app-lock
object AppLockCore {
    fun norm(s: String): String = s.lowercase(Locale.ROOT).replace(Regex("[^a-z0-9\\u0900-\\u097F ]"), " ").replace(Regex("\\s+"), " ").trim()

    fun lev(a: String, b: String): Int {
        val d = IntArray(b.length + 1) { it }
        for (i in 1..a.length) {
            var p = d[0]; d[0] = i
            for (j in 1..b.length) { val t = d[j]; d[j] = min(min(d[j] + 1, d[j - 1] + 1), p + if (a[i - 1] == b[j - 1]) 0 else 1); p = t }
        }
        return d[b.length]
    }

    /** Spoken passphrase check: any recogniser alternative within ~15 % edit distance (min 4 chars of phrase). */
    fun matches(spokenAlternatives: List<String>, phrase: String): Boolean {
        val p = norm(phrase).replace(" ", "")
        if (p.length < 4) return false
        return spokenAlternatives.any { alt ->
            val s = norm(alt).replace(" ", "")
            s.isNotEmpty() && (s == p || lev(s, p) <= max(1, (p.length * 0.15f).toInt()) || (s.contains(p) && s.length <= p.length + 8))
        }
    }

    fun pinHash(pin: String, salt: String = "jarvis-lock-v1"): String =
        MessageDigest.getInstance("SHA-256").digest((salt + ":" + pin).toByteArray()).joinToString("") { "%02x".format(it) }
    fun pinOk(pin: String, hash: String) = hash.isNotBlank() && pin.length >= 4 && pinHash(pin) == hash
    fun validPin(pin: String) = pin.length in 4..8 && pin.all { it.isDigit() }

    /** Unlocked apps stay open for [graceMs] after leaving them (so switching back and forth doesn't nag). */
    fun stillUnlocked(unlockedAt: Long?, leftAt: Long?, now: Long, graceMs: Long = 60_000L): Boolean {
        if (unlockedAt == null) return false
        if (leftAt == null || leftAt < unlockedAt) return true
        return now - leftAt < graceMs
    }
    /** Never lock these (ourselves, the launcher/system UI, settings so he can't lock himself out). */
    val NEVER = setOf("com.nishant.jarvis", "com.android.systemui", "com.android.settings", "com.sec.android.app.launcher", "com.google.android.apps.nexuslauncher", "android")
}

// ===================================================================== 2. HUD styles
object HudStyles {
    data class Style(val id: String, val emoji: String, val name: String)
    val ALL = listOf(
        Style("reactor", "⚛️", "Arc Reactor (classic)"),
        Style("rings", "⭕", "Halo Rings"),
        Style("radar", "📡", "Radar Sweep"),
        Style("wave", "〰️", "Voice Waveform"),
        Style("hex", "⬡", "Hexagon Core"),
        Style("particles", "✨", "Particle Swarm"),
        Style("bars", "📶", "Circular Equalizer"),
        Style("galaxy", "🌌", "Galaxy Spiral"),
        Style("pulse", "💓", "Pulse Ripples"),
        Style("globe", "🌐", "Hologram Globe"),
        Style("triangle", "🔺", "Tri-Tech"),
        Style("sun", "☀️", "Solar Corona"),
        Style("dna", "🧬", "DNA Helix"),
        Style("matrix", "💻", "Code Rain"),
        Style("minimal", "⚪", "Minimal Dot"),
        Style("shield", "🛡️", "Shield Segments"),
    )
    private val byId = ALL.associateBy { it.id }
    fun get(id: String) = byId[id] ?: ALL[0]
    fun index(id: String) = ALL.indexOfFirst { it.id == id }.coerceAtLeast(0)
    val POSITIONS = listOf("center" to "Beech mein", "top" to "Upar", "bottom" to "Neeche")
    /** Vertical centre (fraction of the view height) for a position. */
    fun yFrac(pos: String) = when (pos) { "top" -> 0.36f; "bottom" -> 0.64f; else -> 0.5f }
    fun clampSize(s: Float) = s.coerceIn(0.55f, 1.25f)
}

// ===================================================================== 10. full-body character animation
/** State machine for the 2D character: pose (base / wave / point / think), mouth frame, blink, idle sway/breathing. Pure + deterministic. */
class CharacterAnim(private val seed: Long = 7L) {
    enum class Pose(val asset: String) { BASE("base"), WAVE("wave"), POINT("point"), THINK("think") }
    data class Frame(val pose: Pose, val mouth: String, val blink: Boolean, val swayDeg: Float, val breathe: Float, val bobPx: Float)

    private var gesture: Pose? = null
    private var gestureUntil = 0L
    private var speakingSince = -1L
    private var lastSpeechEnd = -100_000L
    private var lastPointAt = -100_000L
    var state: JState = JState.IDLE; private set

    fun gesture(p: Pose, now: Long, durMs: Long = 1800L) { gesture = p; gestureUntil = now + durMs }

    /** Call on every Assistant state change. Starting to speak after a quiet spell waves hello. */
    fun onState(s: JState, now: Long) {
        if (s == JState.SPEAKING && state != JState.SPEAKING) {
            speakingSince = now
            if (now - lastSpeechEnd > 25_000L) gesture(Pose.WAVE, now, 1700L)
        }
        if (s != JState.SPEAKING && state == JState.SPEAKING) { lastSpeechEnd = now; speakingSince = -1 }
        state = s
    }

    /** Mouth asset for a LipSync viseme (null/closed → "" = base mouth). Same mapping as the realistic faces. */
    fun mouthFor(v: Char?): String = when (v) {
        'A' -> "mouth_a"; 'E', 'I' -> "mouth_e"; 'O', 'U' -> "mouth_o"; 'F', 'R' -> "mouth_slight"; null -> ""; else -> ""
    }

    fun frame(now: Long, viseme: Char?): Frame {
        // long answers: point at the HUD once in a while
        if (state == JState.SPEAKING && speakingSince >= 0 && now - speakingSince > 3500 && now - lastPointAt > 9000 && (gesture == null || now > gestureUntil)) {
            lastPointAt = now; gesture(Pose.POINT, now, 1600L)
        }
        val g = gesture?.takeIf { now < gestureUntil }
        if (g == null) gesture = null
        val pose = g ?: if (state == JState.THINKING) Pose.THINK else Pose.BASE
        val mouth = if (state == JState.SPEAKING || viseme != null) mouthFor(viseme) else ""
        val t = now / 1000.0
        val talk = if (state == JState.SPEAKING) 1.6 else 1.0
        val sway = (1.2 * kotlin.math.sin(t * 0.9 * talk) + 0.4 * kotlin.math.sin(t * 2.3 + seed)).toFloat()
        val breathe = (1.0 + 0.008 * kotlin.math.sin(t * 2.1)).toFloat()
        val bob = (2.0 * kotlin.math.sin(t * 2.1) + if (state == JState.SPEAKING) 1.5 * abs(kotlin.math.sin(t * 6.0)) else 0.0).toFloat()
        return Frame(pose, mouth, blinking(now), sway, breathe, bob)
    }

    /** 130 ms blink once per 3.8 s cycle, at a jittered moment (deterministic, O(1)). */
    fun blinking(ms: Long): Boolean {
        if (ms < 0) return false
        val k = ms / 3800L; val off = ms % 3800L
        val start = 1400L + ((k + seed) * 7919L % 2200L)
        return off >= start && off < start + 130
    }
}
