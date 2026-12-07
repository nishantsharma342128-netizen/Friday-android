package com.nishant.jarvis

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * v1.36 "Jarvis bolte hi torch on" (his words Oct 30, 4:55 PM: "Mai jab bhi jarvis bolta hu torch on ho jati hai").
 * Root cause (code read + box simulation in V136TorchTest): the Double-clap listener (action default = torch) kept its own mic open while the wake
 * recognizer waited for "Jarvis" (its pause list had LISTENING/SPEAKING/THINKING but not WAKE/IDLE), and the wake chime (two quick notes) played
 * before it paused — so "Jar-vis" + chime could count as a double clap → torch. The voice path never turned "jarvis" alone into torch (tested).
 * Fixes: every action carries WHO triggered it ([ActionTrigger]); torch ON only from an explicit torch/flash command, a chip/button tap, or a gesture he
 * turned on ([ActionGuard]); the clap detector rejects speech and pauses around any speech / own sound ([ClapDetector], [ClapGate]); a "Last action"
 * log ([ActionLog]) on the Wake test screen shows the source of each action.
 */
enum class ActionSource(val emoji: String, val label: String) {
    VOICE("🎙️", "awaaz"), TYPED("⌨️", "likha"), CHIP("👆", "overlay button"), BUTTON("👆", "app button"), CLAP("👏", "do baar taali"),
    SHAKE("📳", "phone hilaya"), REMOTE("📡", "remote"), TELEGRAM("✈️", "telegram"), UNKNOWN("❔", "pata nahi")
}

object ActionTrigger {
    data class Trigger(val source: ActionSource, val text: String, val at: Long)
    /** How long a trigger stays the reason for the actions that follow (async commands, multi-step chains). */
    const val VALID_MS = 20_000L
    @Volatile var current: Trigger? = null
        private set
    var clock: () -> Long = { System.currentTimeMillis() }
    fun begin(source: ActionSource, text: String) { current = Trigger(source, text, clock()) }
    fun now(): Trigger { val c = current; return if (c != null && clock() - c.at in 0..VALID_MS) c else Trigger(ActionSource.UNKNOWN, "", clock()) }
    fun reset() { current = null }
}

object ActionGuard {
    /** Explicit torch words (whole words; Hindi too). "light on/off" alone at the start also counts — it is an explicit command. */
    private val TORCH = Regex("(?:^|\\s)(?:torch|tourch|torchlight|flashlight|flash|tarch|torach|टॉर्च|टार्च|फ्लैशलाइट|फ्लैश)(?:$|\\s)")
    private val LIGHT_CMD = Regex("^(?:jarvis\\s+)?light\\s+(?:on|off|jalao|jala|band|bujhao|bujha)")
    fun norm(s: String) = s.lowercase(Locale.ROOT).replace(Regex("[^a-z0-9\\u0900-\\u097F ]"), " ").replace(Regex("\\s+"), " ").trim()
    fun hasTorchWords(text: String): Boolean { val t = norm(text); return TORCH.containsMatchIn(t) || LIGHT_CMD.containsMatchIn(t) }

    data class Decision(val allowed: Boolean, val why: String)

    /** Torch may only turn ON from an explicit torch command, an explicit tap, or a gesture he turned on. Turning it OFF is always fine. */
    fun torch(trigger: ActionTrigger.Trigger, on: Boolean?, raw: String): Decision {
        if (on == false) return Decision(true, "torch off hamesha chalega")
        return when (trigger.source) {
            ActionSource.CHIP, ActionSource.BUTTON -> Decision(true, "button tap")
            ActionSource.CLAP, ActionSource.SHAKE -> Decision(true, "gesture (Settings mein ON hai)")
            ActionSource.REMOTE -> Decision(true, "remote command")
            ActionSource.VOICE, ActionSource.TYPED, ActionSource.TELEGRAM ->
                if (hasTorchWords(trigger.text)) Decision(true, "\"torch\" bola") else Decision(false, "\"${trigger.text.take(40)}\" mein torch/flash nahi tha")
            ActionSource.UNKNOWN -> if (hasTorchWords(raw)) Decision(true, "command mein torch") else Decision(false, "kisne bola pata nahi")
        }
    }

    /** What a voice transcript may do after the wake name: nothing at all when only the name / fillers were said. */
    fun voiceMayAct(rest: String): Boolean = WakeStrict.hasCommand(WakeStrict.words(rest).filterNot { WakeStrict.isJarvis(it) }.joinToString(" "))
}

/** v1.36 "Last action" log: what ran, and what triggered it (voice / clap / shake / chip / remote). Newest last; persisted as simple lines. */
object ActionLog {
    data class Entry(val at: Long, val source: ActionSource, val action: String, val heard: String, val allowed: Boolean = true, val why: String = "")
    private const val MAX = 15
    private val items = ArrayList<Entry>()
    @Volatile var listener: (() -> Unit)? = null
    var store: Store? = null

    interface Store { fun load(): String; fun save(s: String) }

    fun add(e: Entry) {
        synchronized(items) { ensureLoaded(); items.add(e); while (items.size > MAX) items.removeAt(0) }
        try { store?.save(encode(entries())) } catch (_: Throwable) {}
        try { listener?.invoke() } catch (_: Throwable) {}
    }
    fun entries(): List<Entry> = synchronized(items) { ensureLoaded(); items.toList() }
    fun last(): Entry? = entries().lastOrNull()
    fun clear() { synchronized(items) { items.clear(); loaded = true }; try { store?.save("") } catch (_: Throwable) {} }
    private var loaded = false
    private fun ensureLoaded() { if (loaded) return; loaded = true; try { store?.load()?.let { items.addAll(decode(it).takeLast(MAX)) } } catch (_: Throwable) {} }
    fun resetForTest() { synchronized(items) { items.clear(); loaded = false }; store = null; listener = null }

    private fun clean(s: String) = s.replace("\t", " ").replace("\n", " ").take(80)
    fun encode(list: List<Entry>): String = list.joinToString("\n") { "${it.at}\t${it.source.name}\t${clean(it.action)}\t${clean(it.heard)}\t${if (it.allowed) 1 else 0}\t${clean(it.why)}" }
    fun decode(s: String): List<Entry> = s.lines().mapNotNull { l ->
        val p = l.split("\t"); if (p.size < 4) return@mapNotNull null
        val at = p[0].toLongOrNull() ?: return@mapNotNull null
        val src = try { ActionSource.valueOf(p[1]) } catch (_: Exception) { ActionSource.UNKNOWN }
        Entry(at, src, p[2], p[3], p.getOrNull(4) != "0", p.getOrNull(5) ?: "")
    }

    fun describe(cmd: Cmd): String = when (cmd) {
        is Cmd.Torch -> "🔦 Torch " + when (cmd.on) { true -> "ON"; false -> "OFF"; null -> "on/off" }
        else -> cmd::class.simpleName ?: "action"
    }

    /** "🔦 Torch ON ← 👏 do baar taali · 4:55 PM" (+ "(roka: …)" when the guard blocked it). */
    fun line(e: Entry): String {
        val time = SimpleDateFormat("h:mm:ss a", Locale.ENGLISH).format(Date(e.at))
        val heard = if (e.heard.isNotBlank() && (e.source == ActionSource.VOICE || e.source == ActionSource.TYPED || e.source == ActionSource.TELEGRAM)) " \"${e.heard.take(40)}\"" else ""
        return (if (e.allowed) "" else "🚫 ROKA: ") + e.action + "  ←  " + e.source.emoji + " " + e.source.label + heard + " · " + time + (if (!e.allowed && e.why.isNotBlank()) "\n   (${e.why})" else "")
    }
}

/** v1.36: when the clap listener may use the mic at all. Pure, unit-tested. */
object ClapGate {
    const val QUIET_AFTER_SPEECH_MS = 1500L
    /** [machineSleeping] = the v1.34 wake flow is idle (not armed / working / follow-up). [msSinceSpeech] = since the wake recognizer last heard
     *  speech (RMS / partial / result). [msSinceOwnSound] = since our own chime / tick / TTS. */
    fun mayListen(state: JState, machineSleeping: Boolean, msSinceSpeech: Long, msSinceOwnSound: Long): Boolean {
        if (state == JState.LISTENING || state == JState.SPEAKING || state == JState.THINKING) return false
        if (!machineSleeping) return false
        if (msSinceSpeech < QUIET_AFTER_SPEECH_MS) return false      // negative = stamped into the future (sound still playing)
        if (msSinceOwnSound < QUIET_AFTER_SPEECH_MS) return false
        return true
    }
    /** Wake-recognizer RMS (0..1 as Assistant.rms) above this = someone is talking → clap pauses. */
    const val SPEECH_RMS = 0.45f
}

/** Android glue for the trigger log store. */
object ActionLogPrefs : ActionLog.Store {
    private fun sp() = (JarvisApp.ctx ?: Assistant.app).getSharedPreferences("jarvis_actions", android.content.Context.MODE_PRIVATE)
    override fun load(): String = sp().getString("log", "") ?: ""
    override fun save(s: String) { sp().edit().putString("log", s).apply() }
}
