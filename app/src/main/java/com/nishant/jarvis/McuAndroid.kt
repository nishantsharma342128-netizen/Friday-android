package com.nishant.jarvis

import android.Manifest
import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.os.BatteryManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import java.io.File
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone
import kotlin.concurrent.thread

/** v1.21 Android side of the MCU ecosystem: persisted state (on this phone only), hooks, the proactive receiver and the agent runner. */
object McuStore {
    private var sp: SharedPreferences? = null
    private var filesDir: File? = null
    val tz: TimeZone get() = TimeZone.getDefault()

    fun init(ctx: Context) {
        if (sp != null) return
        sp = ctx.applicationContext.getSharedPreferences("mcu", Context.MODE_PRIVATE)
        filesDir = ctx.applicationContext.filesDir
    }
    /** Tests: point the store at a fresh (Robolectric) app. */
    fun reinit(ctx: Context) { sp = null; profileCache = null; init(ctx) }
    private fun p() = sp
    private fun b(k: String, d: Boolean) = p()?.getBoolean(k, d) ?: d
    private fun pb(k: String, v: Boolean) { p()?.edit()?.putBoolean(k, v)?.apply() }
    private fun s(k: String, d: String) = p()?.getString(k, d) ?: d
    private fun ps(k: String, v: String) { p()?.edit()?.putString(k, v)?.apply() }

    /** His rule: each persona does only its allotted work (visible handoff otherwise). */
    var strict: Boolean get() = b("strict", true); set(v) = pb("strict", v)
    var learning: Boolean get() = b("learning", true); set(v) = pb("learning", v)
    var spoken: Boolean get() = b("spoken", false); set(v) = pb("spoken", v)
    var mcuVoices: Boolean get() = b("mcu_voices", true); set(v) = pb("mcu_voices", v)
    var agent: Boolean get() = b("agent", true); set(v) = pb("agent", v)

    var roles: Map<RoleBook.Cat, String>
        get() = RoleBook.decode(s("roles", ""))
        set(v) = ps("roles", RoleBook.encode(v))

    // ---- shared team log + handoff context
    var team: List<TeamLog.Entry>
        get() = TeamLog.parse(s("team", ""))
        set(v) = ps("team", TeamLog.serialize(v))
    fun log(who: String, what: String, note: String = "") { try { team = TeamLog.add(team, TeamLog.Entry(System.currentTimeMillis(), who, what, note)) } catch (e: Exception) { Err.log("McuAgent", e) } }
    var handoffNote: String
        get() { val at = p()?.getLong("handoff_at", 0L) ?: 0L; return if (System.currentTimeMillis() - at < 10 * 60_000L) s("handoff", "") else "" }
        set(v) { p()?.edit()?.putString("handoff", v)?.putLong("handoff_at", System.currentTimeMillis())?.apply() }

    // ---- profile (filesDir/mcu/profile.txt)
    @Volatile private var profileCache: ProfileModel? = null
    private fun profileFile() = filesDir?.let { File(it, "mcu/profile.txt") }
    @Synchronized fun profile(): ProfileModel {
        profileCache?.let { return it }
        val m = ProfileModel()
        try { profileFile()?.takeIf { it.exists() }?.let { m.load(it.readText()) } } catch (e: Exception) { Err.log("McuAgent", e) }
        profileCache = m; return m
    }
    @Synchronized fun saveProfile() {
        val f = profileFile() ?: return
        try { f.parentFile?.mkdirs(); f.writeText(profile().serialize()) } catch (e: Exception) { Err.log("McuAgent", e) }
    }
    @Synchronized fun forgetAll() { profile().clear(); saveProfile(); ps("team", "") }

    // ---- video reminder
    var nudge: VideoNudge.Settings
        get() = decodeNudge(s("nudge", ""))
        set(v) = ps("nudge", encodeNudge(v))
    var nudgeState: VideoNudge.State
        get() = decodeState(s("nudge_state", ""))
        set(v) = ps("nudge_state", encodeState(v))
    var gateState: Gate.State
        get() = s("gate", "").split('|').let { if (it.size == 3) Gate.State(it[0], it[1].toIntOrNull() ?: 0, it[2].toLongOrNull() ?: 0L) else Gate.State() }
        set(v) = ps("gate", "${v.day}|${v.count}|${v.lastAt}")
    var proactive: Proactive.Config
        get() = s("pro_cfg", "").split('|').let { if (it.size >= 7) Proactive.Config(it[0] == "1", it[1].toIntOrNull() ?: 15, it[2] == "1", it[3].toIntOrNull() ?: 480, it[4] == "1", it[5].toIntOrNull() ?: 960, it[6] == "1") else Proactive.Config() }
        set(v) = ps("pro_cfg", listOf(if (v.battery) "1" else "0", v.batteryAt, if (v.morning) "1" else "0", v.morningMin, if (v.tips) "1" else "0", v.tipMin, if (v.weekly) "1" else "0").joinToString("|"))
    var proState: Proactive.State
        get() = s("pro_state", "").split('|').let { if (it.size >= 4) Proactive.State(it[0] == "1", it[1], it[2], it[3]) else Proactive.State() }
        set(v) = ps("pro_state", listOf(if (v.batteryWarned) "1" else "0", v.morningDay, v.tipDay, v.weeklyKey).joinToString("|"))
    fun gateConfig(): Gate.Config = Gate.Config(try { Prefs.quietStart } catch (_: Exception) { 23 }, try { Prefs.quietEnd } catch (_: Exception) { 7 })

    fun encodeNudge(v: VideoNudge.Settings) = listOf(if (v.enabled) "1" else "0", v.days.sorted().joinToString(","), v.atMin, v.perDay, v.lateAfterMin, v.veryLateMin, v.gapDays).joinToString("|")
    fun decodeNudge(s: String): VideoNudge.Settings {
        val p = s.split('|'); if (p.size < 7) return VideoNudge.Settings()
        return VideoNudge.Settings(p[0] == "1", p[1].split(',').mapNotNull { it.toIntOrNull() }.filter { it in 1..7 }.toSet(), p[2].toIntOrNull() ?: 1140,
            (p[3].toIntOrNull() ?: 1).coerceIn(1, 5), p[4].toIntOrNull() ?: 120, p[5].toIntOrNull() ?: 240, p[6].toIntOrNull() ?: 3)
    }
    fun encodeState(v: VideoNudge.State) = listOf(v.done.entries.joinToString(";") { it.key + "=" + it.value }, v.snoozeUntil,
        v.sentLevels.entries.joinToString(";") { it.key + "=" + it.value.joinToString(",") { l -> l.name } }, v.lastDoneAt).joinToString("|")
    fun decodeState(s: String): VideoNudge.State {
        val p = s.split('|'); if (p.size < 4) return VideoNudge.State()
        fun kv(x: String) = x.split(';').mapNotNull { e -> e.split('=').takeIf { it.size == 2 } }
        return VideoNudge.State(kv(p[0]).associate { it[0] to (it[1].toIntOrNull() ?: 0) }, p[1].toLongOrNull() ?: 0L,
            kv(p[2]).associate { it[0] to it[1].split(',').mapNotNull { n -> VideoNudge.Level.entries.firstOrNull { l -> l.name == n } }.toSet() }, p[3].toLongOrNull() ?: 0L)
    }

    fun markVideoDone(topic: String = "") {
        val now = System.currentTimeMillis()
        nudgeState = VideoNudge.markDone(nudgeState, now, tz)
        profile().markVideo(topic.ifBlank { profile().interests(now, 1).firstOrNull()?.first ?: "Video" }, now); saveProfile()
        log(Persona.FRIDAY, "video done mark kiya" + if (topic.isNotBlank()) " ($topic)" else "")
    }
}

/** Glue used by Assistant / PowerPack / Persona (every call is safe if the store is not ready). */
object McuHooks {
    private val main = Handler(Looper.getMainLooper())

    /** Extra prompt text appended to the persona line (personality + roles + profile + team log + handoff). */
    fun promptExtra(p: String): String = try {
        val now = System.currentTimeMillis()
        McuStyle.prompt(p, RoleBook.describe(IshaBoss.personaMap(McuStore.roles)), if (McuStore.learning) McuStore.profile().promptLine(now) else "",
            TeamLog.promptBlock(McuStore.team), McuStore.handoffNote, english = try { Prefs.replyStyle == "english" } catch (_: Exception) { false })
    } catch (_: Throwable) { "" }

    /** Learns from what he says (on-device only). */
    fun onHeard(text: String) {
        if (!McuStore.learning) return
        val app = try { (CommandParser.parse(text) as? Cmd.OpenApp)?.name } catch (_: Exception) { null }
        val now = System.currentTimeMillis(); val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        thread(name = "mcu-learn") { try { McuStore.profile().learn(text, now, hour, app); McuStore.saveProfile() } catch (e: Exception) { Err.log("McuAgent", e) } }
    }

    /** MCU voice/chat commands ("voice chat shuru karo", "aaj ka video ho gaya", "is hafte ka summary batao"). */
    fun handle(ctx: Context, text: String): Boolean {
        val op = McuCommands.match(text) ?: return false
        val now = System.currentTimeMillis()
        val prof = McuStore.profile()
        fun open(c: Class<*>) { try { ctx.startActivity(Intent(ctx, c).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (e: Exception) { Err.log("McuAgent", e) } }
        when (op) {
            McuCommands.Op.VOICE_CHAT -> { open(VoiceChatActivity::class.java) }
            McuCommands.Op.VIDEO_DONE -> { McuStore.markVideoDone(); if (Prefs.persona != Persona.FRIDAY) Persona.set(Persona.FRIDAY); Assistant.say(McuStyle.line(Persona.FRIDAY, McuStyle.Ev.DONE) + " Aaj ka video mark kar diya, reminder band.") }
            McuCommands.Op.SUMMARY -> Assistant.say(McuStyle.line(Prefs.persona, McuStyle.Ev.SUMMARY, prof.weeklySummary(now) + "."))
            McuCommands.Op.PROFILE -> { open(ProfileActivity::class.java); Assistant.say(McuStyle.line(Prefs.persona, McuStyle.Ev.SUMMARY, if (prof.isEmpty()) "abhi main aapke baare mein kuch nahi seekha. Baat karte rahiye, sab sirf phone pe rahega." else prof.weeklySummary(now) + ".")) }
            McuCommands.Op.ROLES -> { open(McuHubActivity::class.java); Assistant.say("Ab saara kaam Karen khud sambhalti hai sir — alag-alag AI ka batwara hata diya.") }   // v1.69 Karen OS: roles screen removed
            McuCommands.Op.REMINDER -> open(VideoReminderActivity::class.java)
            McuCommands.Op.HUB -> open(McuHubActivity::class.java)
            McuCommands.Op.IDEAS -> {
                val owner = RoleBook.owner(RoleBook.Cat.CONTENT, McuStore.roles) ?: Persona.FRIDAY
                if (Prefs.persona != owner) Persona.set(owner)
                Assistant.say(McuStyle.line(owner, McuStyle.Ev.TIP, IdeaBank.ideas(prof.interests(now, 4).map { it.first }, 3, (now / 3_600_000L).toInt()).joinToString(" · ")))
            }
        }
        return true
    }

    /** Strict-roles routing (replaces the v1.14 auto-router while ON). Returns true when it took the text. */
    fun route(text: String): Boolean {
        val parse: (String) -> Cmd = { CommandParser.parse(it) }
        val named = PersonaRouter.explicit(text)
        val addressed = named?.first ?: Prefs.persona
        val body = named?.second ?: text
        val parsed = parse(body)
        if (named == null && parsed is Cmd.Persona) return false
        if (IshaBoss.active()) {   // v1.67 ISHA = boss: the batwara is read in the old role space (one swap in, one out); ISHA never leaves the screen
            val v = RoleBook.enforce(IshaBossCore.swap(addressed), body, parsed, McuStore.roles, 0)
            val cmd = RoleBook.cmdFor(v.owner, body, parsed, parse)
            val owner = IshaBossCore.swap(v.owner)
            McuStore.log(owner, body.take(80), if (owner != Persona.EDITH) "Karen se mila" else "")
            if (owner == Persona.EDITH || PersonaGate.settled()) { Actions.execute(cmd, body); return true }
            Assistant.addLog("SYS", "💜 Karen → ${McuStyle.display(owner)} (${v.cat.label})")
            IshaBoss.hand(owner, cmd is Cmd.Edith || cmd is Cmd.GenImage) { Actions.execute(cmd, body) }
            return true
        }
        val v = RoleBook.enforce(addressed, body, parsed, McuStore.roles, (System.nanoTime() % 2).toInt().let { if (it < 0) -it else it })
        val cmd = RoleBook.cmdFor(v.owner, body, parsed, parse)
        // v1.68 one assistant: a "handoff" between two internal owner ids is Karen → Karen — no refusal line, no transfer, just do it
        if (!v.handoff || McuStyle.display(addressed) == McuStyle.display(v.owner)) {
            if (Prefs.persona != addressed) Persona.set(addressed)
            McuStore.log(v.owner, body.take(80))
            Actions.execute(cmd, body)
            return true
        }
        Assistant.addLog("SYS", "🔀 ${McuStyle.display(addressed)} → ${McuStyle.display(v.owner)} (${v.cat.label}: kaam ka batwara)")
        if (Prefs.persona != addressed) Persona.set(addressed)
        McuStore.handoffNote = TeamLog.handoffNote(addressed, v.owner, body)
        Assistant.say(v.line) {
            Persona.set(v.owner)
            McuStore.log(v.owner, body.take(80), "${McuStyle.display(addressed)} se mila")
            Actions.execute(cmd, body)
        }
        return true
    }

    /** Multi-step with per-step owners + checklist screen. */
    fun tryAgent(ctx: Context, text: String): Boolean {
        if (!McuStore.agent || McuAgent.running) return false
        val plan = try { AgentPlanner.plan(text, McuStore.roles) { CommandParser.parse(it) } } catch (_: Exception) { null } ?: return false
        McuAgent.start(ctx, plan)
        return true
    }

    fun voiceFor(p: String): McuStyle.VoiceProfile? = try { if (McuStore.mcuVoices) McuStyle.voice(p) else null } catch (_: Exception) { null }
}

/** Runs an AgentPlanner plan step by step: owner persona per step, confirmation for outward steps, waits for questions. */
object McuAgent {
    private val main = Handler(Looper.getMainLooper())
    @Volatile var running = false; private set
    var steps: List<AgentPlanner.Step> = emptyList(); private set
    var listener: (() -> Unit)? = null
    private fun changed() { main.post { listener?.invoke() } }

    fun start(ctx: Context, plan: List<AgentPlanner.Step>) {
        // v1.67.1: in ISHA boss mode the plan's old role "JARVIS = phone" is ISHA's work — shown and spoken as ISHA, and ISHA never leaves the screen
        steps = if (IshaBoss.active()) plan.map { it.copy(persona = IshaBoss.swap(it.persona)) } else plan; running = true; PowerPack.chainRunning = true
        Assistant.addLog("SYS", "🧩 ${steps.size} kaam:\n" + AgentPlanner.checklist(steps))
        changed()
        try { ctx.startActivity(Intent(ctx, AgentActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)) } catch (e: Exception) { Err.log("McuAgent", e) }
        val who = Prefs.persona
        Assistant.say(McuStyle.line(who, McuStyle.Ev.CONFIRM, "").let { _ -> "${McuStyle.honorific(who)}, ${steps.size} kaam hain. " + steps.map { McuStyle.display(it.persona) }.distinct().joinToString(", ").let { "Team: $it." } }) { run(0) }
    }

    fun stop() {
        if (!running) return
        steps.filter { it.status == AgentPlanner.Status.WAIT || it.status == AgentPlanner.Status.ASK }.forEach { it.status = AgentPlanner.Status.SKIP; it.note = "roka gaya" }
        finish("Theek hai, baaki kaam rok diye.")
    }

    /** v1.61.1: a new multi-step ask arrived — stop this plan quietly (no "rok diye" line; the new plan speaks for itself). */
    fun cancelForNew() {
        if (!running) return
        steps.filter { it.status == AgentPlanner.Status.WAIT || it.status == AgentPlanner.Status.ASK || it.status == AgentPlanner.Status.RUN }.forEach { it.status = AgentPlanner.Status.SKIP; it.note = "naya kaam aaya" }
        running = false; PowerPack.chainRunning = false; changed()
    }

    private fun finish(msg: String?) {
        running = false; PowerPack.chainRunning = false; changed()
        Assistant.addLog("SYS", AgentPlanner.checklist(steps))
        if (msg != null) Assistant.say(msg)
    }

    private fun run(i: Int) {
        if (!running) return
        if (i >= steps.size) {
            val ok = steps.count { it.status == AgentPlanner.Status.DONE }
            // v1.67.1: never "Done, 2/2 ho gaye" when a step failed / was skipped — say which one and why
            val bad = steps.firstOrNull { it.status == AgentPlanner.Status.FAIL || it.status == AgentPlanner.Status.SKIP }
            finish(if (bad == null) McuStyle.line(Prefs.persona, McuStyle.Ev.DONE) + " $ok/${steps.size} kaam chala diye."
                else "${McuStyle.honorific(Prefs.persona)}, ${steps.size} mein se $ok kaam hue. \"${bad.text.take(40)}\" nahi hua" + (if (bad.note.isNotBlank()) ": ${bad.note}." else "."))
            return
        }
        val s = steps[i]
        s.status = AgentPlanner.Status.RUN; changed()
        Assistant.addLog("SYS", "▶ Step ${i + 1}/${steps.size} (${McuStyle.display(s.persona)}): ${s.text}")
        if (s.persona != Prefs.persona && !IshaBoss.on()) { McuStore.handoffNote = TeamLog.handoffNote(Prefs.persona, s.persona, s.text); Persona.set(s.persona) }   // v1.67.1: boss mode = ISHA stays (was: flipped to JARVIS and boss mode went dead)
        if (s.confirm) {
            s.status = AgentPlanner.Status.ASK; s.note = "haan/nahi?"; changed()
            Assistant.ask(McuStyle.line(s.persona, McuStyle.Ev.CONFIRM, "\"${s.text}\" — haan ya nahi?", 0)) { a ->
                if (RiskPolicy.onAnswer(RiskPolicy.forCmd(s.cmd), a) || WaSend.isYes(a)) { s.note = ""; exec(i) } else { s.status = AgentPlanner.Status.SKIP; s.note = "aapne mana kiya"; changed(); main.postDelayed({ run(i + 1) }, 400) }
            }
            return
        }
        exec(i)
    }

    private fun exec(i: Int) {
        if (!running) return   // v1.61.1: cancelled by a newer ask while a confirm question was open
        val s = steps[i]
        s.status = AgentPlanner.Status.RUN; changed()
        try {
            val c = s.cmd
            if (s.draft && c is Cmd.WaMessage) Actions.waDraft(c.name, c.message) else Actions.execute(c, s.text)
        } catch (e: Exception) { s.status = AgentPlanner.Status.FAIL; s.note = e.message?.take(60) ?: "error"; changed(); main.postDelayed({ run(i + 1) }, 600); return }
        McuStore.log(s.persona, s.text.take(80))
        if (MultiStep.endsChain(s.cmd) && i < steps.size - 1) {
            s.status = AgentPlanner.Status.DONE
            steps.drop(i + 1).forEach { it.status = AgentPlanner.Status.SKIP; it.note = "ye screen le leta hai, baad mein bolna" }
            finish(null); return
        }
        val t0 = System.currentTimeMillis()
        main.postDelayed({ settle(i, t0) }, MultiStep.waitAfter(s.cmd).coerceAtMost(3000L))
    }

    private fun settle(i: Int, t0: Long) {
        if (!running) return
        val s = steps[i]
        val asking = Assistant.pendingFollowUp != null
        // v1.61.1: JARVIS's own mic (overlay / wake follow-up after a voice command) is not "the step is busy" — that stalled every SPOKEN plan 90 s
        val busy = VoiceRoute.stepBusy(asking, SmartHands.busy, Assistant.state)
        if (busy && System.currentTimeMillis() - t0 < 90_000L) {
            if (asking && s.status != AgentPlanner.Status.ASK) { s.status = AgentPlanner.Status.ASK; s.note = "aapka jawab chahiye"; changed() }
            main.postDelayed({ settle(i, t0) }, 700); return
        }
        if (busy) { s.status = AgentPlanner.Status.FAIL; s.note = "jawab nahi mila (90 s)"; Assistant.pendingFollowUp = null }
        else if ((s.cmd is Cmd.Tap || s.cmd is Cmd.Type) && SmartHands.last?.ok == false) { s.status = AgentPlanner.Status.FAIL; s.note = SmartHands.last?.why?.name?.lowercase() ?: "nahi hua" }   // v1.61: verified, not assumed
        else { s.status = AgentPlanner.Status.DONE; s.note = "" }
        changed()
        main.postDelayed({ run(i + 1) }, 300)
    }
}

/** Proactive pings (video reminder, battery, morning brief, tips, weekly summary). Inexact 15-min alarm = battery friendly. */
object McuEco {
    const val CHANNEL = "mcu_eco"
    const val ACTION_TICK = "com.nishant.jarvis.MCU_TICK"
    const val ACTION_DONE = "com.nishant.jarvis.MCU_DONE"
    const val ACTION_SNOOZE = "com.nishant.jarvis.MCU_SNOOZE"

    fun schedule(ctx: Context) {
        val am = ctx.getSystemService(AlarmManager::class.java) ?: return
        val pi = PendingIntent.getBroadcast(ctx, 2101, Intent(ctx, McuEcoReceiver::class.java).setAction(ACTION_TICK), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        am.cancel(pi)
        am.setInexactRepeating(AlarmManager.RTC_WAKEUP, System.currentTimeMillis() + 60_000L, AlarmManager.INTERVAL_FIFTEEN_MINUTES, pi)
    }

    fun canNotify(ctx: Context) = Build.VERSION.SDK_INT < 33 || ctx.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    fun notify(ctx: Context, id: Int, who: String, text: String, video: Boolean, planId: String? = null) {
        if (!canNotify(ctx)) return
        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "Karen yaad dilana", NotificationManager.IMPORTANCE_DEFAULT))
        val open = PendingIntent.getActivity(ctx, 2102 + id, Intent(ctx, if (video) VideoReminderActivity::class.java else McuHubActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val b = Notification.Builder(ctx, CHANNEL).setSmallIcon(R.drawable.ic_stat_jarvis).setContentTitle(McuStyle.display(who))
            .setContentText(text).setStyle(Notification.BigTextStyle().bigText(text)).setContentIntent(open).setAutoCancel(true)
        if (video) {
            val doneIntent = Intent(ctx, McuEcoReceiver::class.java).setAction(ACTION_DONE).putExtra("notif", 2100 + id)
            if (planId != null) doneIntent.putExtra("plan", planId)   // v1.22: content-calendar item → mark that plan done
            val done = PendingIntent.getBroadcast(ctx, 2110 + (if (planId != null) 7 else 0), doneIntent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            val snooze = PendingIntent.getBroadcast(ctx, 2111, Intent(ctx, McuEcoReceiver::class.java).setAction(ACTION_SNOOZE), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            b.addAction(Notification.Action.Builder(null, "✅ Ho gaya", done).build())
            b.addAction(Notification.Action.Builder(null, "⏰ 1 ghante baad", snooze).build())
        }
        try { nm.notify(2100 + id, b.build()) } catch (_: SecurityException) {}
    }

    /** One tick: pure decisions from Mcu.kt; network only for the morning brief (once a day). */
    fun tick(ctx: Context, now: Long = System.currentTimeMillis()) {
        McuStore.init(ctx); Prefs.init(ctx)
        val tz = McuStore.tz; val gc = McuStore.gateConfig()
        val prof = McuStore.profile()
        val interests = prof.interests(now, 4).map { it.first }
        fun allowed(urgent: Boolean = false, critical: Boolean = false) = Gate.allow(now, tz, gc, McuStore.gateState, urgent, critical)
        fun sent() { McuStore.gateState = Gate.sent(now, tz, McuStore.gateState) }
        val spoken = ArrayList<Pair<String, String>>()

        // 1. FRIDAY: video reminder (cadence, late escalation, "bhool gaya" gap, snooze)
        val owner = RoleBook.owner(RoleBook.Cat.CONTENT, McuStore.roles) ?: Persona.FRIDAY
        // 1a. v1.22 content calendar: a planned item whose time has come → FRIDAY reminder (✅ marks that plan done)
        try {
            StudioStore.init(ctx)
            val due = StudioCalendar.due(StudioStore.calendar, now, tz)
            if (due.isNotEmpty() && allowed(urgent = true)) {
                val it0 = due.first()
                val t = McuStyle.line(owner, McuStyle.Ev.NUDGE_DUE, "\"${it0.topic}\" (calendar plan)")
                notify(ctx, 6, owner, t, true, it0.id); sent(); spoken += owner to t
                StudioStore.calendar = StudioCalendar.markNotified(StudioStore.calendar, due.map { it.id }.toSet())
                McuStore.log(owner, "calendar reminder: ${it0.topic.take(40)}")
            }
        } catch (e: Exception) { Err.log("McuAgent", e) }
        val planned = try { StudioStore.todayTopic(now) } catch (_: Exception) { null }
        VideoNudge.decide(now, tz, McuStore.nudge, McuStore.nudgeState, (listOfNotNull(planned) + IdeaBank.ideas(interests, 3, (now / 86_400_000L).toInt())).take(3).joinToString(" · "))?.let { n ->
            if (allowed()) { notify(ctx, 1, owner, n.text, true); McuStore.nudgeState = VideoNudge.record(McuStore.nudgeState, now, tz, n.level); sent(); spoken += owner to n.text; McuStore.log(owner, "video reminder (${n.level.name.lowercase(Locale.ROOT)})") }
        }
        // 2. JARVIS: battery
        val cfg = McuStore.proactive
        val bat = try { Rx.register(ctx.applicationContext, null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)) } catch (_: Exception) { null }
        if (bat != null) {
            val lvl = bat.getIntExtra(BatteryManager.EXTRA_LEVEL, -1); val scale = bat.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
            val pct = if (lvl >= 0 && scale > 0) lvl * 100 / scale else -1
            val st = bat.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
            val charging = st == BatteryManager.BATTERY_STATUS_CHARGING || st == BatteryManager.BATTERY_STATUS_FULL
            val (fire, ns) = Proactive.battery(pct, charging, cfg, McuStore.proState)
            if (fire && allowed(urgent = true, critical = pct <= 5)) { val t = McuStyle.line(Persona.JARVIS, McuStyle.Ev.BATTERY_LOW, pct.toString()); notify(ctx, 2, Persona.JARVIS, t, false); sent(); spoken += Persona.JARVIS to t; McuStore.proState = ns }
            else if (!fire) McuStore.proState = ns
        }
        // 3. JARVIS: morning brief (weather + video plan + cricket if a match is on)
        if (Proactive.morningDue(now, tz, cfg, McuStore.proState) && allowed()) {
            McuStore.proState = McuStore.proState.copy(morningDay = VideoNudge.dayKey(now, tz))
            val weather = try {
                val lat = Prefs.lastLat; val lon = Prefs.lastLon
                if (!lat.isNaN() && !lon.isNaN()) Weather.fetch(lat, lon, "").let { r -> "Mausam: ${r.temp.toInt()}°C, ${Weather.describe(r.code, false)}, baarish ${r.rainChance}%." } else null
            } catch (_: Exception) { null }
            val cricket = try { CricketLive.fetch("india match", { ToolExec.get(it) }).matches.firstOrNull { it.live && (it.t1 + it.t2).contains("India", true) }?.let { m -> "${m.name} ${CricketLive.scoreLine(m)} ${m.status}".take(90) } } catch (_: Exception) { null }
            val ns = McuStore.nudge; val cal = Calendar.getInstance(tz).apply { timeInMillis = now }
            val plan = if (ns.enabled && cal.get(Calendar.DAY_OF_WEEK) in ns.days) "Aaj ${VideoNudge.hm(ns.atMin)} video ka time hai." else null
            val t = Proactive.morningText(weather, cricket, plan, (now / 86_400_000L).toInt())
            notify(ctx, 3, Persona.JARVIS, t, false); sent(); spoken += Persona.JARVIS to t
        }
        // 4. interest tip (coding tips come from whoever owns coding)
        if (interests.isNotEmpty() && Proactive.tipDue(now, tz, cfg, McuStore.proState) && allowed()) {
            McuStore.proState = McuStore.proState.copy(tipDay = VideoNudge.dayKey(now, tz))
            val who = RoleBook.owner(RoleBook.Cat.CODING, McuStore.roles) ?: Persona.EDITH
            val t = McuStyle.line(who, McuStyle.Ev.TIP, IdeaBank.tip(interests, (now / 86_400_000L).toInt()))
            notify(ctx, 4, who, t, false); sent()
        }
        // 5. weekly summary (Sunday evening)
        if (!prof.isEmpty() && Proactive.weeklyDue(now, tz, cfg, McuStore.proState) && allowed()) {
            McuStore.proState = McuStore.proState.copy(weeklyKey = Proactive.weekKey(now, tz))
            val t = McuStyle.line(Persona.JARVIS, McuStyle.Ev.SUMMARY, prof.weeklySummary(now) + ".")
            notify(ctx, 5, Persona.JARVIS, t, false); sent(); spoken += Persona.JARVIS to t
        }
        if (McuStore.spoken && spoken.isNotEmpty()) EcoSpeaker.speak(ctx, spoken.last().first, spoken.last().second)
    }
}

class McuEcoReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        McuStore.init(ctx); Prefs.init(ctx)
        when (intent.action) {
            McuEco.ACTION_DONE -> {
                val plan = intent.getStringExtra("plan")
                if (plan != null) { StudioStore.init(ctx); StudioStore.markDone(plan) } else McuStore.markVideoDone()
                ctx.getSystemService(NotificationManager::class.java)?.cancel(intent.getIntExtra("notif", 2101))
            }
            McuEco.ACTION_SNOOZE -> { McuStore.nudgeState = VideoNudge.snooze(McuStore.nudgeState, System.currentTimeMillis(), 60); ctx.getSystemService(NotificationManager::class.java)?.cancel(2101) }
            else -> {
                val pr = goAsync()
                thread(name = "mcu-tick") { try { McuEco.tick(ctx) } catch (e: Exception) { Err.log("McuAgent", e) } finally { pr.finish() } }
            }
        }
    }
}

/** Optional spoken nudge with the persona's own phone voice (pitch/rate). Not in quiet hours (the gate already checked). */
object EcoSpeaker {
    fun speak(ctx: Context, who: String, text: String) {
        val app = ctx.applicationContext
        // v1.57: the persona's Gemini voice first; no audio / limit / no net → this phone voice exactly as before
        val clean = TtsText.clean(text, true)
        val gv = try { GeminiVoice.route(app, who, clean) } catch (_: Throwable) { null }
        if (gv != null) {
            GeminiVoice.speak(app, "eco_" + System.nanoTime(), clean, gv, object : GeminiVoice.Listener {
                override fun onStart(id: String) {}
                override fun onDone(id: String) {}
                override fun onFallback(id: String, why: String) { GeminiVoice.release(id); phone(app, who, text) }
            })
            return
        }
        phone(app, who, text)
    }

    private fun phone(app: Context, who: String, text: String) {
        Handler(Looper.getMainLooper()).post {
            var tts: TextToSpeech? = null
            tts = TextToSpeech(app) { st ->
                val t = tts ?: return@TextToSpeech
                if (st != TextToSpeech.SUCCESS) { t.shutdown(); return@TextToSpeech }
                val v = McuStyle.voice(who)
                try { t.language = Locale.forLanguageTag("en-IN") } catch (e: Exception) { Err.log("McuAgent", e) }
                t.setPitch(v.pitch); t.setSpeechRate(v.rate)
                t.speak(TtsText.clean(text, true), TextToSpeech.QUEUE_FLUSH, Bundle(), "eco")
                Handler(Looper.getMainLooper()).postDelayed({ try { t.shutdown() } catch (e: Exception) { Err.log("McuAgent", e) } }, 8000L + text.length * 90L)
            }
        }
    }
}
