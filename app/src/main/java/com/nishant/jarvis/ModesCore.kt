package com.nishant.jarvis

import java.net.URLDecoder
import java.net.URLEncoder
import java.util.Locale

/**
 * v1.56 "Modes" (Nishant, Nov 1 2:51–2:53 PM): "coding mode, chill mode, work mode … sare mode bna de, sabko editable rakhna aur naye modes bhi
 * create kar saku". Modes and protocols are ONE feature, named "Modes" only. A mode = name, icon, colour, persona, swabhaav and an ordered list of
 * steps chosen from the app's existing actions. Only one mode is active; "mode band karo" puts every changed setting back to how it was before.
 * Everything here is pure Kotlin (unit-tested); [ModesAndroid] is the phone side (DND, brightness, ringer, …).
 */
object Modes {
    enum class Arg { NONE, ONOFF, PCT, CHOICE, TEXT, MINUTES }

    /** One step type. [keys] = the phone values this step changes (saved before, restored by "mode band"). [act] = RiskPolicy type. */
    enum class Kind(val id: String, val emoji: String, val label: String, val help: String, val arg: Arg, val def: String,
                    val choices: List<Pair<String, String>> = emptyList(), val keys: List<String> = emptyList(), val act: RiskPolicy.Act = RiskPolicy.Act.TOGGLE) {
        DND("dnd", "🔕", "DND (Do Not Disturb)", "Notifications / calls chup", Arg.CHOICE, "on",
            listOf("on" to "ON (sirf alarm + zaroori)", "zaroori" to "Sirf zaroori calls/msgs (starred + dobara call)", "sab_chup" to "Sab chup (sirf alarm)", "off" to "OFF"), listOf("dnd", "dnd_policy")),
        BRIGHTNESS("brightness", "☀️", "Brightness", "Screen ki roshni", Arg.PCT, "100", keys = listOf("brightness", "brightness_mode")),
        RINGER("ringer", "🔔", "Ringer", "Phone ki ghanti", Arg.CHOICE, "silent",
            listOf("silent" to "Silent", "vibrate" to "Vibrate", "normal" to "Normal (ghanti)"), listOf("ringer")),
        VOLUME("volume", "🔊", "Music volume", "Gaane / video ki awaaz", Arg.PCT, "40", keys = listOf("media_vol")),
        TIMEOUT("timeout", "⏱️", "Screen kitni der jalegi", "Bina chhuye screen kab band ho", Arg.CHOICE, "600",
            listOf("30" to "30 second", "60" to "1 minute", "120" to "2 minute", "300" to "5 minute", "600" to "10 minute", "1800" to "30 minute"), listOf("timeout")),
        TORCH("torch", "🔦", "Torch", "Flash light on / off", Arg.ONOFF, "off"),
        WIFI("wifi", "📶", "WiFi panel kholo", "Android app ko khud WiFi on/off nahi karne deta — panel khulega, ek tap tum karo", Arg.NONE, ""),
        BLUETOOTH("bluetooth", "🎧", "Bluetooth panel kholo", "Android khud toggle nahi karne deta — settings khulegi, ek tap tum karo", Arg.NONE, ""),
        OPEN_APP("open_app", "📱", "App kholo", "Koi bhi app ka naam", Arg.TEXT, "YouTube", act = RiskPolicy.Act.APP_OPEN),
        CAMERA("camera", "📷", "Camera kholo", "Photo / video camera", Arg.NONE, "", act = RiskPolicy.Act.CAMERA),
        SCREEN("screen", "🖥️", "Friday screen kholo", "App ke andar ki screen", Arg.CHOICE, "code_studio",
            listOf("code_studio" to "Friday Code Studio", "video_editor" to "Friday Video Editor", "friday_studio" to "Friday Creator Studio", "music" to "Friday Music",
                "power" to "Phone power (reminders)", "app_builder" to "App Builder"), act = RiskPolicy.Act.APP_OPEN),
        MUSIC("music", "🎵", "Gaana chalao", "Kya chalana hai (khaali = jo chal raha tha)", Arg.TEXT, "lofi", act = RiskPolicy.Act.MEDIA),
        MUSIC_STOP("music_stop", "⏸️", "Gaana roko", "Jo chal raha hai wo pause", Arg.NONE, "", act = RiskPolicy.Act.MEDIA),
        TIMER("timer", "⏳", "Focus timer", "Kitne minute ka timer", Arg.MINUTES, "25", act = RiskPolicy.Act.ALARM),
        REMINDERS("reminders", "📋", "Aaj ke reminders sunao", "Aaj ke bache hue reminders padhke bolega", Arg.NONE, "", act = RiskPolicy.Act.READ_ALOUD),
        ALARM_CHECK("alarm_check", "⏰", "Agla alarm check karo", "Kal ka alarm laga hai ya nahi, bolke batayega", Arg.NONE, "", act = RiskPolicy.Act.ALARM),
        SAY("say", "🗣️", "Ek line bolo", "Friday kya bole", Arg.TEXT, "Mode ready hai, Boss.", act = RiskPolicy.Act.READ_ALOUD);

        companion object { fun of(id: String): Kind? = values().firstOrNull { it.id == id } }
    }

    data class Step(val kind: Kind, val arg: String = kind.def, val on: Boolean = true) {
        /** Short plain line for the editor list: "🔕 DND on", "🖥️ EDITH Code Studio khulega", "☀️ Brightness 100%". */
        fun line(): String = kind.emoji + " " + shortLine(this).replaceFirstChar { it.uppercase() }
    }

    const val KEEP = ""   // persona / nature / colour: "" = don't touch

    data class Mode(val id: String, val name: String, val icon: String, val color: Int, val persona: String, val nature: String,
                    val steps: List<Step>, val builtin: Boolean = false, val note: String = "") {
        /** "CODING MODE" chip text. */
        val chip: String get() = "$icon ${title.uppercase(Locale.ROOT)}"
        val title: String get() = if (Regex("(?i)\\bmode$").containsMatchIn(name.trim())) name.trim() else name.trim() + " mode"
        /** One line: what it does (persona + first steps). */
        fun summary(max: Int = 4): String {
            val parts = ArrayList<String>()
            if (persona.isNotBlank()) parts.add(PersonaOwner.display(persona) + " active")
            if (nature != "normal") natureLabel(nature)?.let { parts.add("swabhaav $it") }
            steps.filter { it.on }.forEach { parts.add(shortLine(it)) }
            val s = parts.take(max).joinToString(" · ")
            return if (parts.size > max) "$s · +${parts.size - max}" else s
        }
    }

    fun natureLabel(n: String): String? = CharacterStore.TONES.firstOrNull { it.id == n }?.label
    fun shortLine(s: Step): String = when (s.kind) {
        Kind.DND -> if (s.arg == "off") "DND off" else if (s.arg == "zaroori") "sirf zaroori calls" else if (s.arg == "sab_chup") "notifications band" else "DND on"
        Kind.BRIGHTNESS -> if (s.arg == "auto") "brightness auto" else if ((s.arg.toIntOrNull() ?: 0) >= 90) "brightness full" else if ((s.arg.toIntOrNull() ?: 0) <= 25) "brightness kam" else "brightness ${s.arg}%"
        Kind.RINGER -> "ringer ${s.arg}"
        Kind.VOLUME -> "volume ${s.arg}%"
        Kind.TIMEOUT -> "screen ${s.kind.choices.firstOrNull { it.first == s.arg }?.second ?: s.arg} jalegi"
        Kind.TORCH -> "torch ${s.arg}"
        Kind.WIFI -> "WiFi panel"; Kind.BLUETOOTH -> "Bluetooth panel"
        Kind.OPEN_APP -> "${s.arg} khulega"; Kind.CAMERA -> "camera khulega"
        Kind.SCREEN -> (s.kind.choices.firstOrNull { it.first == s.arg }?.second ?: s.arg) + " khulega"
        Kind.MUSIC -> if (s.arg.isBlank()) "music on" else "${s.arg} music"; Kind.MUSIC_STOP -> "music band"
        Kind.TIMER -> "${s.arg} min timer"; Kind.REMINDERS -> "reminders sunao"; Kind.ALARM_CHECK -> "alarm check"
        Kind.SAY -> if (s.arg.isBlank()) "ek line bolega" else "bolega: “${s.arg.take(40)}”"
    }

    // ------------------------------------------------------------------ the 6 built-ins (his approved list, Nov 1 2:51 PM)
    const val C_CODING = 0xFFA855F7.toInt(); const val C_CHILL = 0xFFFCC565.toInt(); const val C_WORK = 0xFF3B82F6.toInt()
    const val C_SHOOT = 0xFFFF8A3D.toInt(); const val C_SLEEP = 0xFF6366F1.toInt(); const val C_GAME = 0xFF22C55E.toInt()
    const val GAME_NOTE = "Phone ki speed (CPU) koi normal app nahi badha sakta — ye mode disturb band karta hai, screen jalti rehti hai aur brightness full."

    val BUILTINS: List<Mode> = listOf(
        Mode("coding", "Coding", "💻", C_CODING, Persona.EDITH, "normal", listOf(
            Step(Kind.DND, "on"), Step(Kind.SCREEN, "code_studio"), Step(Kind.MUSIC, "lofi", on = false)), builtin = true,
            note = "Lofi music chahiye to step ✅ kar do (default band)"),
        Mode("chill", "Chill", "😎", C_CHILL, Persona.JARVIS, "masti", listOf(
            Step(Kind.DND, "off"), Step(Kind.MUSIC, "chill songs"), Step(Kind.SAY, "Chill mode on, Boss. Aaj aaram se.")), builtin = true),
        Mode("work", "Work", "💼", C_WORK, Persona.JARVIS, "strict", listOf(
            Step(Kind.DND, "zaroori"), Step(Kind.REMINDERS), Step(Kind.TIMER, "25"), Step(Kind.SAY, "Work mode on. 25 minute focus, Boss.")), builtin = true,
            note = "Sirf starred contacts aur 15 min mein dobara call karne wale aayenge"),
        Mode("shoot", "Shoot", "🎬", C_SHOOT, Persona.FRIDAY, "normal", listOf(
            Step(Kind.DND, "on"), Step(Kind.BRIGHTNESS, "100"), Step(Kind.RINGER, "silent"), Step(Kind.CAMERA), Step(Kind.SAY, "Shoot mode ready, Boss. Camera on.")), builtin = true),
        Mode("sleep", "Sleep", "😴", C_SLEEP, Persona.JARVIS, "calm", listOf(
            Step(Kind.DND, "on"), Step(Kind.BRIGHTNESS, "10"), Step(Kind.TORCH, "off"), Step(Kind.ALARM_CHECK), Step(Kind.SAY, "Good night, Boss.")), builtin = true),
        Mode("game", "Game", "🎮", C_GAME, Persona.JARVIS, "normal", listOf(
            Step(Kind.DND, "sab_chup"), Step(Kind.BRIGHTNESS, "100"), Step(Kind.TIMEOUT, "600"), Step(Kind.SAY, "Game mode on. Koi disturb nahi karega.")), builtin = true,
            note = GAME_NOTE),
    )
    fun builtin(id: String): Mode? = BUILTINS.firstOrNull { it.id == id }

    /** Names that already mean something else to JARVIS ("masti mode" = swabhaav, "face mode", "jarvis mode" = persona …). */
    val RESERVED = setOf("masti", "face", "orb", "character", "live", "translator", "interpreter", "dark", "light", "lite", "airplane", "aeroplane", "flight",
        "parts", "jarvis", "friday", "edith", "follow up", "followup", "lost", "permission", "conversation", "normal", "naya", "new")
    fun reserved(name: String): Boolean = norm(name).removeSuffix(" mode").trim().let { it in RESERVED || it.isBlank() }

    val COLORS = listOf(C_CODING, C_CHILL, C_WORK, C_SHOOT, C_SLEEP, C_GAME, 0xFF22D3EE.toInt(), 0xFFEF4444.toInt(), 0xFFEC4899.toInt(), 0xFFF4F8F8.toInt())
    val ICONS = listOf("💻", "😎", "💼", "🎬", "😴", "🎮", "🏋️", "📚", "🚗", "🧘", "🎧", "🍿", "🕌", "🙏", "⚡", "🛡️", "🌙", "☕", "🏏", "✈️")

    // ------------------------------------------------------------------ text helpers
    fun norm(s: String): String = IshaAlias.toEdith(s).lowercase(Locale.ROOT).replace(Regex("[^\\p{L}\\p{N}% ]"), " ").replace(Regex("\\s+"), " ").trim()
    fun idFor(name: String, taken: Set<String>): String {
        val base = "c_" + norm(name).replace(" ", "_").ifBlank { "mode" }
        var id = base; var i = 2
        while (id in taken) { id = base + "_" + i; i++ }
        return id
    }

    // ------------------------------------------------------------------ storage codec (pure; no org.json so plain JVM tests run)
    private fun e(s: String) = URLEncoder.encode(s, "UTF-8")
    private fun d(s: String) = URLDecoder.decode(s, "UTF-8")
    fun encode(m: Mode): String = listOf(m.id, m.name, m.icon, m.color.toString(), m.persona, m.nature, if (m.builtin) "1" else "0", m.note,
        m.steps.joinToString(",") { e(it.kind.id) + ":" + e(it.arg) + ":" + (if (it.on) "1" else "0") }).joinToString("|") { e(it) }
    fun decode(s: String): Mode? = try {
        val f = s.split("|").map { d(it) }
        val steps = if (f[8].isBlank()) emptyList() else f[8].split(",").mapNotNull { st -> val p = st.split(":"); Kind.of(d(p[0]))?.let { Step(it, d(p.getOrElse(1) { "" }), p.getOrElse(2) { "1" } == "1") } }
        Mode(f[0], f[1], f[2], f[3].toInt(), f[4], f[5], steps, f[6] == "1", f[7])
    } catch (_: Throwable) { null }
    fun encodeMap(m: Map<String, String>): String = m.entries.joinToString("&") { e(it.key) + "=" + e(it.value) }
    fun decodeMap(s: String?): Map<String, String> = if (s.isNullOrBlank()) emptyMap() else
        s.split("&").mapNotNull { kv -> val i = kv.indexOf('='); if (i <= 0) null else d(kv.substring(0, i)) to d(kv.substring(i + 1)) }.toMap()

    // ------------------------------------------------------------------ store
    /** Key/value persistence (SharedPreferences on the phone, a map in tests). */
    interface KV { fun get(k: String): String?; fun put(k: String, v: String?) }
    class MemKV : KV { val m = HashMap<String, String>(); override fun get(k: String) = m[k]; override fun put(k: String, v: String?) { if (v == null) m.remove(k) else m[k] = v } }

    /** Built-ins (his edits win over the default) + his own modes, plus the active state. Survives restarts through [KV]. */
    class Store(private val kv: KV) {
        fun all(): List<Mode> {
            val deleted = (kv.get("deleted") ?: "").split(",").filter { it.isNotBlank() }.toSet()
            val b = BUILTINS.filter { it.id !in deleted }.map { def -> kv.get("mode_" + def.id)?.let { decode(it) }?.copy(builtin = true) ?: def }
            val c = (kv.get("custom") ?: "").split(",").filter { it.isNotBlank() }.mapNotNull { id -> kv.get("mode_$id")?.let { decode(it) } }
            return b + c
        }
        fun byId(id: String): Mode? = all().firstOrNull { it.id == id }
        fun isEdited(id: String): Boolean = builtin(id) != null && kv.get("mode_$id") != null
        /** Save a new or edited mode. Returns null when OK, else a plain reason. */
        fun save(m: Mode): String? {
            if (m.name.isBlank()) return "Naam likho"
            if (reserved(m.name)) return "“${m.name}” naam pehle se Friday ka command hai — koi aur naam rakho"
            val clash = all().firstOrNull { it.id != m.id && norm(it.name) == norm(m.name) }
            if (clash != null) return "“${m.name}” naam ka mode pehle se hai"
            if (m.steps.isEmpty() && m.persona.isBlank() && m.nature.isBlank()) return "Kam se kam ek step jodo"
            kv.put("mode_" + m.id, encode(m))
            if (builtin(m.id) == null) { val l = customIds(); if (m.id !in l) kv.put("custom", (l + m.id).joinToString(",")) }
            else kv.put("deleted", deletedIds().filter { it != m.id }.joinToString(","))
            return null
        }
        fun newId(name: String): String = idFor(name, all().map { it.id }.toSet() + customIds())
        fun resetToDefault(id: String): Mode? { if (builtin(id) == null) return null; kv.put("mode_$id", null); kv.put("deleted", deletedIds().filter { it != id }.joinToString(",")); return builtin(id) }
        /** Custom: gone for good. Built-in: hidden ("Default pe reset" brings it back from the list footer). */
        fun delete(id: String): Boolean {
            if (activeId() == id) return false
            kv.put("mode_$id", null)
            if (builtin(id) != null) kv.put("deleted", (deletedIds() + id).distinct().joinToString(","))
            else kv.put("custom", customIds().filter { it != id }.joinToString(","))
            return true
        }
        fun hiddenBuiltins(): List<Mode> = BUILTINS.filter { it.id in deletedIds() }
        private fun customIds() = (kv.get("custom") ?: "").split(",").filter { it.isNotBlank() }
        private fun deletedIds() = (kv.get("deleted") ?: "").split(",").filter { it.isNotBlank() }

        // ---- active state: which mode + the values it saved before changing them
        fun activeId(): String? = kv.get("active")?.takeIf { it.isNotBlank() }
        fun active(): Mode? = activeId()?.let { byId(it) ?: kv.get("active_mode")?.let { s -> decode(s) } }
        fun saved(): Map<String, String> = decodeMap(kv.get("saved"))
        fun setActive(m: Mode, saved: Map<String, String>) { kv.put("active", m.id); kv.put("active_mode", encode(m)); kv.put("saved", encodeMap(saved)) }
        fun clearActive() { kv.put("active", null); kv.put("active_mode", null); kv.put("saved", null) }
        fun asked(perm: String): Boolean = kv.get("asked_$perm") == "1"
        fun markAsked(perm: String) = kv.put("asked_$perm", "1")
    }

    // ------------------------------------------------------------------ engine
    data class Result(val step: Step?, val ok: Boolean, val line: String, val perm: String? = null)
    /** The phone. [read]/[write] = a saved-and-restored value ("dnd", "brightness", "persona", "tone:jarvis", "color:edith" …); [run] = one step. */
    interface Device {
        fun read(key: String): String?
        fun write(key: String, value: String): Boolean
        fun run(step: Step, mode: Mode): Result
    }
    data class Report(val mode: Mode, val results: List<Result>, val saved: Map<String, String>, val restoredFirst: List<String> = emptyList()) {
        val okCount get() = results.count { it.ok }
        val skipped get() = results.filter { !it.ok }
        fun line(): String = "${mode.chip} ON — ${okCount}/${results.size} ✓" + if (skipped.isEmpty()) "" else " (${skipped.size} skip)"
    }

    /** Keys a mode's persona / swabhaav / colour change. */
    fun lookKeys(m: Mode): List<String> {
        val p = m.persona.ifBlank { null }
        val k = ArrayList<String>()
        if (p != null) k.add("persona")
        val target = p ?: "\$cur"
        if (m.nature.isNotBlank()) k.add("tone:$target")
        k.add("color:$target")
        return k
    }

    class Engine(private val store: Store, private val dev: Device) {
        /** Turn [m] on: an active mode is first fully undone (to the ORIGINAL state), then [m]'s look + steps run in order. */
        fun start(m: Mode): Report {
            val undone = if (store.activeId() != null) stop().second else emptyList()
            val saved = LinkedHashMap<String, String>()
            fun keep(key: String) { if (key !in saved) dev.read(key)?.let { saved[key] = it } }
            val results = ArrayList<Result>()
            // look first, so the spoken line comes in the mode's persona voice
            val curP = dev.read("persona") ?: Persona.JARVIS
            val target = m.persona.ifBlank { curP }
            if (m.persona.isNotBlank()) { keep("persona"); dev.write("persona", m.persona) }
            if (m.nature.isNotBlank()) { keep("tone:$target"); dev.write("tone:$target", m.nature) }
            keep("color:$target"); dev.write("color:$target", m.color.toString())
            for (s in m.steps.filter { it.on }) {
                for (k in s.kind.keys) keep(k)
                val r = try { dev.run(s, m) } catch (t: Throwable) { Result(s, false, "${s.kind.emoji} ${s.kind.label} — nahi ho paaya, skip") }
                results.add(r)
            }
            store.setActive(m, saved)
            return Report(m, results, saved, undone)
        }
        /** "Mode band karo": every saved value goes back. Returns (mode that was on, the keys restored). */
        fun stop(): Pair<Mode?, List<String>> {
            val m = store.active()
            val saved = store.saved()
            val done = ArrayList<String>()
            // persona last-but-one, colour/tone before it is fine either way; restore in reverse of saving
            for ((k, v) in saved.entries.reversed()) if (try { dev.write(k, v) } catch (_: Throwable) { false }) done.add(k)
            store.clearActive()
            return m to done
        }
    }

    /** The one RiskPolicy question for a whole mode (never per step). In Kam/Normal/Har baar every step type here is AUTO → null. */
    fun askAct(m: Mode, ask: (RiskPolicy.Act) -> Boolean): RiskPolicy.Act? = m.steps.filter { it.on }.map { it.kind.act }.distinct().firstOrNull(ask)

    /** Which Android permissions a mode needs ("dnd" = notification-policy access, "write" = modify system settings). */
    fun perms(m: Mode): Set<String> = m.steps.filter { it.on }.flatMap { s -> when (s.kind) {
        Kind.DND -> listOf("dnd"); Kind.RINGER -> if (s.arg == "silent") listOf("dnd") else emptyList()
        Kind.BRIGHTNESS, Kind.TIMEOUT -> listOf("write"); else -> emptyList() } }.toSet()
    fun permReason(p: String): String = when (p) {
        "dnd" -> "DND aur silent ke liye Android ek permission maangta hai (“Do Not Disturb access”). Agli screen pe Friday ko ON karo — bas ek baar."
        else -> "Brightness aur screen-timeout badalne ke liye “Modify system settings” permission chahiye. Agli screen pe Friday ko allow karo — bas ek baar."
    }
    fun permSkipLine(p: String, s: Step): String = "${s.kind.emoji} ${s.kind.label} skip — " + if (p == "dnd") "DND permission nahi mili" else "“Modify system settings” permission nahi mili"
}

/** v1.56 voice: "coding mode on", "chill mode", "JARVIS work mode chalu karo", "mode band karo", "kaunsa mode chal raha hai", "naya mode banao Gym: …". Pure. */
object ModeVoice {
    sealed class Intent {
        data class On(val mode: Modes.Mode) : Intent()
        object Off : Intent()
        object Status : Intent()
        object OpenScreen : Intent()
        data class Create(val text: String) : Intent()
    }

    private val ALIAS = mapOf(
        "coding" to listOf("coding", "code", "programming", "coder", "kodin", "koding"),
        "chill" to listOf("chill", "chil", "relax", "aaram", "aram"),
        "work" to listOf("work", "office", "kaam", "kam"),
        "shoot" to listOf("shoot", "shooting", "recording", "video shoot", "shoot karne"),
        "sleep" to listOf("sleep", "sone", "sona", "night", "raat"),
        "game" to listOf("game", "gaming", "games", "khel"))
    private const val WAKE = "^(?:(?:hey|ok|okay|oye)\\s+)?(?:jarvis|jaarvis|jarvish|friday|edith)\\s+(?!mode\\b)"
    private const val ONW = "(?:on|chalu|shuru|start|activate|active|lagao|laga|laga do|lagado|kar|karo|kar do|kardo|kar de|karde|chalao|chala do|enable|please|plz|kijiye|krdo|kro|do|de)"
    private const val OFFW = "(?:band|bandh|off|hatao|hata do|hatado|khatam|stop|disable|exit|deactivate|nikalo|bahar)"

    fun clean(raw: String): String = Modes.norm(raw).replace(Regex(WAKE), "").replace(Regex("^(?:please|zara|jara|ab|abhi)\\s+"), "").trim()

    fun nameMatch(name: String, modes: List<Modes.Mode>): Modes.Mode? {
        val n = name.trim().removeSuffix(" wala").removeSuffix(" wali").trim()
        if (n.isBlank()) return null
        modes.firstOrNull { Modes.norm(it.name) == n || Modes.norm(it.title) == "$n mode" }?.let { return it }
        for ((id, al) in ALIAS) if (n in al) modes.firstOrNull { it.id == id }?.let { return it }
        return null
    }

    fun parse(raw: String, modes: List<Modes.Mode>, activeId: String? = null): Intent? {
        val t = clean(raw)
        if (t.isBlank() || !t.contains("mode")) return null
        // create: "naya mode banao Gym: DND on, music chalao" / "new mode Gym ..." / "ek mode banao jisme ..."
        if (Regex("^(?:ek\\s+)?(?:naya|nayi|new|apna|custom)\\s+mode\\b|^(?:ek\\s+)?mode\\s+(?:banao|bana do|bana de|banado|create karo|create)\\b").containsMatchIn(t)) return Intent.Create(raw)
        // status
        if (Regex("^(?:abhi\\s+)?(?:kaunsa|kaun sa|konsa|kon sa|kaun|which|kya)\\s+mode\\b|\\bmode\\s+(?:kaunsa|kaun sa|konsa|kya)\\b|^(?:kaunsa|konsa)?\\s*mode\\s+(?:on|chalu|chal raha|active)\\s+hai$").containsMatchIn(t)) return Intent.Status
        // open the screen
        if (Regex("^(?:saare\\s+|sare\\s+|mere\\s+|sab\\s+)?modes?\\s+(?:kholo|khol|khol do|dikhao|dikha|screen|list|settings?|page)(?:\\s+(?:kholo|khol do|dikhao))?$|^modes$|^(?:saare|sare|mere)\\s+modes?$").matches(t)) return Intent.OpenScreen
        // off: "mode band karo", "normal mode", "<name> mode band karo"
        if (Regex("^(?:sab\\s+)?mode\\s+$OFFW(?:\\s+$ONW)*$").matches(t) || Regex("^normal\\s+mode(?:\\s+(?:pe|par|mein|me)\\s+(?:aao|aa jao|chalo|jao))?(?:\\s+$ONW)*$").matches(t) ||
            Regex("^(?:wapas\\s+)?normal\\s+(?:kar do|karo|ho jao)$").matches(t)) return Intent.Off
        Regex("^(.+?)\\s+mode\\s+$OFFW(?:\\s+$ONW)*$").matchEntire(t)?.let { m -> if (nameMatch(m.groupValues[1], modes) != null) return Intent.Off }
        // on
        val nm = Regex("^(?:switch to\\s+|go to\\s+)?(.+?)\\s+mode(?:\\s+(?:mein|me|mai|pe|par)\\s+(?:aao|aa jao|jao|chalo|daalo|dalo|kar do))?((?:\\s+$ONW)*)$").matchEntire(t)
            ?: Regex("^mode\\s+(.+?)((?:\\s+$ONW)*)$").matchEntire(t)
        if (nm != null) {
            val name = nm.groupValues[1].trim()
            val tail = nm.groupValues[2].trim()
            if (Modes.reserved(name)) return null
            // bare "sleep mode" keeps its old meaning (JARVIS sunna band) — the Sleep MODE needs "on / chalu karo"
            val m = nameMatch(name, modes) ?: return null
            if (m.id == "sleep" && tail.isEmpty() && !Regex("\\b(?:mein|me|mai|pe|par)\\b").containsMatchIn(t)) return null
            return Intent.On(m)
        }
        return null
    }

    // ------------------------------------------------------------------ "naya mode banao Gym: DND on, music chalao, brightness full"
    data class Draft(val name: String, val steps: List<Modes.Step>, val persona: String, val nature: String, val unknown: List<String>)

    fun parseCreate(raw: String): Draft {
        val raw = IshaAlias.toEdith(raw)   // v1.65.1: "Friday" = the coder persona
        var t = raw.trim().replace(Regex("(?i)^(?:hey |ok )?(?:jarvis|friday|edith)[ ,]+"), "")
        t = t.replace(Regex("(?i)^(?:ek\\s+)?(?:naya|nayi|new|apna|custom)?\\s*mode\\s*(?:banao|bana do|bana de|banado|create karo|create|bnao|bana)?\\s*[:,-]?\\s*"), "")
        t = t.replace(Regex("(?i)^(?:banao|bana do|bana de|create)\\s*"), "")
        var name = ""; var body = t
        val colon = t.indexOf(':')
        if (colon in 1..40) { name = t.substring(0, colon); body = t.substring(colon + 1) }
        else {
            val m = Regex("(?i)^(?:name\\s+|naam\\s+)?([\\p{L}\\p{N} ]{1,30}?)\\s+(?:mode\\s+)?(?:jisme|jismein|jis mein|jo|with|mein|me)\\s+(.*)$").find(t)
            if (m != null) { name = m.groupValues[1]; body = m.groupValues[2] } else { val w = t.split(Regex("\\s+")); name = w.firstOrNull().orEmpty(); body = w.drop(1).joinToString(" ") }
        }
        name = name.trim().replace(Regex("(?i)\\s*mode$"), "").replace(Regex("(?i)^(?:naam|name)\\s+"), "").trim().split(" ").joinToString(" ") { it.replaceFirstChar { c -> c.uppercase() } }
        val segs = body.split(Regex("(?i),|;|\\s+aur\\s+|\\s+and\\s+|\\s+phir\\s+|\\s+fir\\s+|\\s+then\\s+|\\n")).map { it.trim() }.filter { it.isNotBlank() }
        val steps = ArrayList<Modes.Step>(); val unknown = ArrayList<String>()
        var persona = ""; var nature = ""
        for (s in segs) {
            val n = Modes.norm(s)
            val p = Regex("\\b(jarvis|friday|edith)\\b").find(n)?.groupValues?.get(1)
            if (p != null && Regex("\\b(?:active|on|chalu|ho|aaye|aaye|wala|wali|control|bane)\\b|^(?:jarvis|friday|edith)$").containsMatchIn(n) && step(s) == null) { persona = p; continue }
            val tone = when { Regex("\\b(?:masti|mazaak|funny)\\b").containsMatchIn(n) -> "masti"; Regex("\\b(?:shaant|shant|calm)\\b").containsMatchIn(n) -> "calm"
                Regex("\\b(?:strict|serious)\\b").containsMatchIn(n) -> "strict"; else -> null }
            if (tone != null && step(s) == null) { nature = tone; continue }
            val st = step(s)
            if (st != null) steps.add(st) else unknown.add(s)
        }
        return Draft(name, steps, persona, nature, unknown)
    }

    /** One plain-Hinglish piece → a step (null = not understood). */
    fun step(raw: String): Modes.Step? {
        val n = Modes.norm(raw)
        if (n.isBlank()) return null
        val off = Regex("\\b(?:off|band|bandh|hatao|disable|nahi|mat)\\b").containsMatchIn(n)
        val pct = Regex("(\\d{1,3})\\s*(?:%|percent|pratishat)?").find(n)?.groupValues?.get(1)?.toIntOrNull()?.coerceIn(0, 100)
        fun level(full: Int, low: Int) = when {
            Regex("\\b(?:full|max|maximum|poori|puri|zyada|jyada|high|tez)\\b").containsMatchIn(n) -> full.toString()
            Regex("\\b(?:kam|low|dim|halki|halka|min|minimum|thodi|dheemi|dhimi)\\b").containsMatchIn(n) -> low.toString()
            Regex("\\bauto\\b").containsMatchIn(n) -> "auto"
            pct != null -> pct.toString()
            else -> full.toString()
        }
        return when {
            Regex("\\b(?:dnd|do not disturb|disturb)\\b").containsMatchIn(n) -> Modes.Step(Modes.Kind.DND, when {
                Regex("\\bdisturb mat\\b").containsMatchIn(n) -> "on"; off -> "off"
                Regex("\\b(?:zaroori|important|starred|priority)\\b").containsMatchIn(n) -> "zaroori"; Regex("\\b(?:sab chup|total|poora|sab band)\\b").containsMatchIn(n) -> "sab_chup"; else -> "on" })
            Regex("\\b(?:notifications?|notification) (?:band|off|chup|silent)\\b|\\bsab chup\\b").containsMatchIn(n) -> Modes.Step(Modes.Kind.DND, "sab_chup")
            Regex("\\b(?:brightness|roshni|light kam|light full|screen light)\\b").containsMatchIn(n) -> Modes.Step(Modes.Kind.BRIGHTNESS, level(100, 15))
            Regex("\\b(?:screen timeout|timeout|screen on rakho|screen jalti rahe|screen band na ho)\\b").containsMatchIn(n) -> Modes.Step(Modes.Kind.TIMEOUT, "600")
            Regex("\\b(?:vibrate|vibration)\\b").containsMatchIn(n) -> Modes.Step(Modes.Kind.RINGER, "vibrate")
            Regex("\\b(?:silent|ringer off|ghanti band|ringer band)\\b").containsMatchIn(n) -> Modes.Step(Modes.Kind.RINGER, "silent")
            Regex("\\b(?:ringer|ghanti|ringtone)\\b").containsMatchIn(n) -> Modes.Step(Modes.Kind.RINGER, if (off) "silent" else "normal")
            Regex("\\b(?:volume|awaaz|awaz)\\b").containsMatchIn(n) -> Modes.Step(Modes.Kind.VOLUME, if (Regex("\\bmute\\b").containsMatchIn(n)) "0" else level(100, 20).let { if (it == "auto") "50" else it })
            Regex("\\b(?:torch|flash|flashlight)\\b").containsMatchIn(n) -> Modes.Step(Modes.Kind.TORCH, if (off) "off" else "on")
            Regex("\\b(?:wifi|wi fi)\\b").containsMatchIn(n) -> Modes.Step(Modes.Kind.WIFI, "")
            Regex("\\b(?:bluetooth|blue tooth)\\b").containsMatchIn(n) -> Modes.Step(Modes.Kind.BLUETOOTH, "")
            Regex("\\b(?:music|gaana|gana|gaane|gane|song|songs|lofi)\\b").containsMatchIn(n) ->
                if (Regex("\\b(?:band|bandh|roko|stop|pause|off)\\b").containsMatchIn(n)) Modes.Step(Modes.Kind.MUSIC_STOP, "")
                else Modes.Step(Modes.Kind.MUSIC, n.replace(Regex("\\b(?:music|gaana|gana|gaane|gane|song|songs|chalao|chala do|chalado|bajao|baja do|play|karo|on|chalu|lagao|wala|wale|ke|ki)\\b"), " ").replace(Regex("\\s+"), " ").trim()
                    .let { if (Regex("\\blofi\\b").containsMatchIn(n) && !it.contains("lofi")) "lofi $it".trim() else it })
            Regex("\\b(?:timer|focus|pomodoro)\\b").containsMatchIn(n) -> Modes.Step(Modes.Kind.TIMER, (Regex("(\\d{1,3})").find(n)?.groupValues?.get(1)?.toIntOrNull()?.coerceIn(1, 600) ?: 25).toString())
            Regex("\\breminders?\\b").containsMatchIn(n) -> Modes.Step(Modes.Kind.REMINDERS, "")
            Regex("\\balarm\\b").containsMatchIn(n) -> Modes.Step(Modes.Kind.ALARM_CHECK, "")
            Regex("\\b(?:camera|selfie)\\b").containsMatchIn(n) -> Modes.Step(Modes.Kind.CAMERA, "")
            Regex("\\b(?:code studio|coding screen|edith screen)\\b").containsMatchIn(n) -> Modes.Step(Modes.Kind.SCREEN, "code_studio")
            Regex("\\b(?:video editor|editor)\\b").containsMatchIn(n) -> Modes.Step(Modes.Kind.SCREEN, "video_editor")
            Regex("\\b(?:creator studio|friday studio)\\b").containsMatchIn(n) -> Modes.Step(Modes.Kind.SCREEN, "friday_studio")
            Regex("^(?:bolo|bol|say|bole|bolna)\\s+(.+)$").matches(n) -> Modes.Step(Modes.Kind.SAY, raw.trim().replace(Regex("(?i)^(?:bolo|bol|say|bole|bolna)\\s+"), "").trim().trim('"', '“', '”'))
            Regex("^(.+?)\\s+(?:bolo|bole|bolna)$").matches(n) -> Modes.Step(Modes.Kind.SAY, raw.trim().replace(Regex("(?i)\\s+(?:bolo|bole|bolna)$"), "").trim().trim('"', '“', '”'))
            Regex("^(.+?)\\s+(?:kholo|khol do|khol|open karo|open|chalu karo)$").matches(n) -> Modes.Step(Modes.Kind.OPEN_APP, Regex("^(.+?)\\s+(?:kholo|khol do|khol|open karo|open|chalu karo)$").find(n)!!.groupValues[1].replace(Regex("\\b(?:app|ko)\\b"), "").trim()
                .split(" ").joinToString(" ") { it.replaceFirstChar { c -> c.uppercase() } })
            Regex("^(?:open|kholo)\\s+(.+)$").matches(n) -> Modes.Step(Modes.Kind.OPEN_APP, n.replace(Regex("^(?:open|kholo)\\s+"), "").trim())
            else -> null
        }
    }

    fun confirmText(d: Draft): String = buildString {
        append("${d.name} mode:\n")
        if (d.persona.isNotBlank()) append("• ${PersonaOwner.display(d.persona)} active\n")
        Modes.natureLabel(d.nature)?.let { append("• Swabhaav: $it\n") }
        d.steps.forEachIndexed { i, s -> append("${i + 1}. ${s.line()}\n") }
        if (d.unknown.isNotEmpty()) append("(Samajh nahi aaya, chhod diya: ${d.unknown.joinToString(", ")})\n")
        append("Save karun?")
    }
}
