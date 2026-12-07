package com.nishant.jarvis

import android.app.Activity
import android.app.AlarmManager
import android.app.AlertDialog
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.KeyEvent
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

/** v1.56 Modes — phone side: SharedPreferences store, the real Device (DND, brightness, ringer …), start/stop, one-time permission asks, notification. */
object ModesAndroid {
    const val CH = "jarvis_modes"
    const val NOTIF_ID = 15601
    const val ACTION_OFF = "com.nishant.jarvis.MODE_OFF"
    private val main by lazy { Handler(Looper.getMainLooper()) }

    class PrefsKV(ctx: Context) : Modes.KV {
        private val sp = ctx.applicationContext.getSharedPreferences("jarvis_v156", Context.MODE_PRIVATE)
        override fun get(k: String): String? = sp.getString(k, null)
        override fun put(k: String, v: String?) { if (v == null) sp.edit().remove(k).apply() else sp.edit().putString(k, v).apply() }
    }

    /** Tests can swap the device / store. */
    @Volatile var deviceOverride: Modes.Device? = null
    @Volatile var kvOverride: Modes.KV? = null
    fun ctx(): Context? = JarvisApp.ctx ?: AppCtx.ctx
    fun store(ctx: Context? = ctx()): Modes.Store = Modes.Store(kvOverride ?: PrefsKV(ctx ?: throw IllegalStateException("no ctx")))
    fun engine(ctx: Context): Modes.Engine = Modes.Engine(store(ctx), deviceOverride ?: PhoneDevice(ctx))
    fun active(ctx: Context? = ctx()): Modes.Mode? = try { store(ctx).active() } catch (_: Throwable) { null }
    /** "💻 CODING MODE" while one is on (home chip, overlay badge). */
    fun activeChip(): String? = active()?.chip
    /** Cached chip for the overlay (it redraws ~60×/s; refreshed on every start/stop). */
    @Volatile private var chip: String? = null
    @Volatile private var chipRead = false
    fun chipCache(): String? { if (!chipRead) { chipRead = true; chip = try { activeChip() } catch (_: Throwable) { null } }; return chip }
    private val listeners = LinkedHashSet<() -> Unit>()
    fun on(l: () -> Unit) { listeners.add(l) }
    fun off(l: () -> Unit) { listeners.remove(l) }
    fun changed() { chipRead = false; main.post { listeners.toList().forEach { try { it() } catch (_: Throwable) {} }; try { HomeBus.changed() } catch (_: Throwable) {} } }

    // ------------------------------------------------------------------ permissions (asked once each, with a plain reason)
    fun hasPerm(ctx: Context, p: String): Boolean = try { when (p) {
        "dnd" -> ctx.getSystemService(NotificationManager::class.java)?.isNotificationPolicyAccessGranted == true
        else -> Settings.System.canWrite(ctx) } } catch (_: Throwable) { false }
    fun permIntent(ctx: Context, p: String): Intent = if (p == "dnd") Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS)
        else Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:" + ctx.packageName))
    fun missing(ctx: Context, m: Modes.Mode): List<String> = Modes.perms(m).filter { !hasPerm(ctx, it) }

    /** From a screen: missing permissions never asked before → one dialog with the reason; "Bina iske chalao" runs the rest. */
    fun startFromUi(a: Activity, m: Modes.Mode, done: (Modes.Report?) -> Unit = {}) {
        val st = store(a)
        val ask = missing(a, m).filter { !st.asked(it) }
        if (ask.isEmpty()) { done(start(a, m, ActionSource.BUTTON)); return }
        val p = ask.first(); st.markAsked(p)
        try {
            AlertDialog.Builder(a).setTitle("${m.icon} ${m.title} ko ek permission chahiye")
                .setMessage(Modes.permReason(p) + "\n\nNa do to bhi baaki steps chalenge, sirf ye wala skip hoga.")
                .setPositiveButton("Allow karo") { _, _ -> try { a.startActivity(permIntent(a, p)) } catch (_: Throwable) {} }
                .setNegativeButton("Bina iske chalao") { _, _ -> done(start(a, m, ActionSource.BUTTON)) }
                .show()
        } catch (_: Throwable) { done(start(a, m, ActionSource.BUTTON)) }
    }

    /** Turn [m] on (an active mode is undone to the original state first). Speaks one line, shows the result bar + notification. */
    fun start(ctx: Context, m: Modes.Mode, source: ActionSource = ActionSource.VOICE): Modes.Report? {
        val askAct = Modes.askAct(m) { a -> try { RiskPolicy.shouldAsk(a, oldWouldAsk = false) } catch (_: Throwable) { false } }
        if (askAct != null && deviceOverride == null) {
            RiskAsk.ask("${m.title} chalu karun? (${m.steps.count { it.on }} kaam)", askAct, yes = { runNow(ctx, m, source) })
            return null
        }
        return runNow(ctx, m, source)
    }

    private fun runNow(ctx: Context, m: Modes.Mode, source: ActionSource): Modes.Report {
        val wasQuiet = try { Assistant.quiet } catch (_: Throwable) { false }
        try { Assistant.quiet = true } catch (_: Throwable) {}       // steps run silently (their say() posts see quiet); ONE line at the end
        try { PersonaGate.settleFor(Prefs.persona) } catch (_: Throwable) {}   // a mode's own steps never bounce to another AI
        PhoneDevice.spoken.clear()
        val rep = try { engine(ctx).start(m) } catch (t: Throwable) { try { Assistant.quiet = wasQuiet } catch (_: Throwable) {}; throw t }
        try { Assistant.addLog("SYS", rep.line() + "\n" + rep.results.joinToString("\n") { (if (it.ok) "✓ " else "⤼ ") + it.line }) } catch (_: Throwable) {}
        val speak = PhoneDevice.spoken.joinToString(" ").ifBlank { "${m.title} on." } +
            if (rep.skipped.isNotEmpty()) " ${rep.skipped.size} kaam skip hua, wajah screen pe likhi hai." else ""
        // first time a needed permission is missing: say why once and open that Android screen
        var permAsk: String? = null
        if (deviceOverride == null) {
            val st = store(ctx)
            permAsk = rep.skipped.mapNotNull { it.perm }.firstOrNull { !st.asked(it) }
            if (permAsk != null) st.markAsked(permAsk)
        }
        val after = {
            try { Assistant.quiet = wasQuiet } catch (_: Throwable) {}
            if (deviceOverride == null) try {
                val p = permAsk
                if (p != null) Assistant.say(speak + " " + Modes.permReason(p)) { Actions.launch(permIntent(ctx, p)) } else Assistant.say(speak)
            } catch (_: Throwable) {}
        }
        try { Assistant.post(after) } catch (_: Throwable) { after() }
        try { RiskUi.result(rep.line(), null) } catch (_: Throwable) {}
        try { notifyOn(ctx, m) } catch (_: Throwable) {}
        changed()
        return rep
    }

    /** "Mode band karo" / notification "Band karo": everything the mode changed goes back. */
    fun stop(ctx: Context, speak: Boolean = true): Modes.Mode? {
        val (m, keys) = try { engine(ctx).stop() } catch (_: Throwable) { null to emptyList() }
        try { cancelNotif(ctx) } catch (_: Throwable) {}
        if (m != null) {
            try { Assistant.addLog("SYS", "↩️ ${m.title} band — wapas pehle jaisa: " + keys.joinToString(", ") { keyLabel(it) }) } catch (_: Throwable) {}
            if (speak && deviceOverride == null) try { Assistant.say("${m.title} band. Sab pehle jaisa kar diya.") } catch (_: Throwable) {}
            try { RiskUi.result("↩️ ${m.title} band — sab pehle jaisa") } catch (_: Throwable) {}
        }
        changed()
        return m
    }
    fun keyLabel(k: String): String = when {
        k == "dnd" -> "DND"; k == "dnd_policy" -> "DND zaroori list"; k == "brightness" -> "brightness"; k == "brightness_mode" -> "auto brightness"
        k == "ringer" -> "ringer"; k == "media_vol" -> "volume"; k == "timeout" -> "screen timeout"; k == "persona" -> "AI"
        k.startsWith("tone:") -> "swabhaav"; k.startsWith("color:") -> "rang"; else -> k
    }

    /** Voice entry, called from Assistant.handleText before the owner gate. true = took it. */
    fun handleVoice(ctx: Context, text: String): Boolean {
        val st = try { store(ctx) } catch (_: Throwable) { return false }
        val intent = try { ModeVoice.parse(text, st.all(), st.activeId()) } catch (_: Throwable) { null } ?: return false
        when (intent) {
            is ModeVoice.Intent.On -> start(ctx, intent.mode, ActionSource.VOICE)
            is ModeVoice.Intent.Off -> { if (st.activeId() == null) Assistant.say("Abhi koi mode chalu nahi hai, Boss.") else stop(ctx) }
            is ModeVoice.Intent.Status -> Assistant.say(st.active()?.let { "Abhi ${it.title} chal raha hai — ${it.summary(3)}. Band karna ho to bolo “mode band karo”." }
                ?: "Abhi koi mode nahi chal raha. ${st.all().joinToString(", ") { it.name }} mein se bolo, jaise “coding mode on”.")
            is ModeVoice.Intent.OpenScreen -> { Actions.launch(Intent(ctx, ModesActivity::class.java)); Assistant.say("Modes khol diye.") }
            is ModeVoice.Intent.Create -> createByVoice(ctx, intent.text)
        }
        return true
    }

    fun createByVoice(ctx: Context, text: String) {
        val d = ModeVoice.parseCreate(text)
        if (d.name.isBlank() || d.steps.isEmpty()) {
            Assistant.say("Mode ka naam aur kaam batao, jaise: “naya mode banao Gym: DND on, music chalao, brightness full”.")
            return
        }
        val st = store(ctx)
        val existing = st.all().firstOrNull { Modes.norm(it.name) == Modes.norm(d.name) }
        val m = Modes.Mode(existing?.id ?: st.newId(d.name), d.name, existing?.icon ?: "⚡", existing?.color ?: Modes.COLORS[6], d.persona, d.nature, d.steps, existing?.builtin == true)
        val q = ModeVoice.confirmText(d) + if (existing != null) " (purana ${existing.title} badal jayega)" else ""
        try { Assistant.addLog("Friday", q) } catch (_: Throwable) {}
        try { RiskUi.askChips(q, RiskPolicy.Act.NOTE) } catch (_: Throwable) {}
        Assistant.ask("${d.name} mode mein ${d.steps.size} kaam. Save karun?") { a ->
            try { RiskUi.clear() } catch (_: Throwable) {}
            if (RiskPolicy.answer(a) == RiskPolicy.Answer.YES || RiskPolicy.answer(a) == RiskPolicy.Answer.YES_ALWAYS) {
                val err = st.save(m)
                if (err != null) Assistant.say(err) else { Assistant.say("${m.title} save ho gaya. Bolo “${d.name} mode on”."); changed() }
            } else Assistant.say("Theek hai, save nahi kiya.")
        }
    }

    // ------------------------------------------------------------------ notification
    fun notifyOn(ctx: Context, m: Modes.Mode) {
        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
        if (Build.VERSION.SDK_INT >= 26) nm.createNotificationChannel(NotificationChannel(CH, "Modes (chalu mode)", NotificationManager.IMPORTANCE_LOW).apply { description = "Kaunsa mode chal raha hai + Band karo"; setShowBadge(false) })
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        val offPi = PendingIntent.getBroadcast(ctx, 15602, Intent(ctx, ModeOffReceiver::class.java).setAction(ACTION_OFF), flags)
        val openPi = PendingIntent.getActivity(ctx, 15603, Intent(ctx, ModesActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), flags)
        @Suppress("DEPRECATION")
        val b = (if (Build.VERSION.SDK_INT >= 26) android.app.Notification.Builder(ctx, CH) else android.app.Notification.Builder(ctx))
            .setSmallIcon(R.mipmap.ic_launcher).setContentTitle(m.chip).setContentText(m.summary(3))
            .setOngoing(true).setOnlyAlertOnce(true).setContentIntent(openPi).setColor(m.color)
            .addAction(android.app.Notification.Action.Builder(null, "✋ Band karo", offPi).build())
        try { nm.notify(NOTIF_ID, b.build()) } catch (_: Throwable) {}
    }
    fun cancelNotif(ctx: Context) { ctx.getSystemService(NotificationManager::class.java)?.cancel(NOTIF_ID) }
    /** App restart: the chip + notification come back for the mode that was on. */
    fun restoreOnLaunch(ctx: Context) { try { active(ctx)?.let { notifyOn(ctx, it) } } catch (_: Throwable) {} }
}

class ModeOffReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) { if (i.action == ModesAndroid.ACTION_OFF) try { ModesAndroid.stop(c.applicationContext) } catch (_: Throwable) {} }
}

/** The real phone. Values are strings so they can be saved + restored across restarts. */
class PhoneDevice(private val ctx: Context) : Modes.Device {
    companion object { val spoken = ArrayList<String>() }
    private val nm get() = ctx.getSystemService(NotificationManager::class.java)
    private val am get() = ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val cr get() = ctx.contentResolver
    private fun dndOk() = nm?.isNotificationPolicyAccessGranted == true
    private fun writeOk() = try { Settings.System.canWrite(ctx) } catch (_: Throwable) { false }

    override fun read(key: String): String? = try {
        when {
            key == "dnd" -> nm?.currentInterruptionFilter?.toString()
            key == "dnd_policy" -> if (!dndOk()) null else nm?.notificationPolicy?.let { "${it.priorityCategories},${it.priorityCallSenders},${it.priorityMessageSenders}" }
            key == "brightness" -> Settings.System.getInt(cr, Settings.System.SCREEN_BRIGHTNESS).toString()
            key == "brightness_mode" -> Settings.System.getInt(cr, Settings.System.SCREEN_BRIGHTNESS_MODE).toString()
            key == "ringer" -> am.ringerMode.toString()
            key == "media_vol" -> am.getStreamVolume(AudioManager.STREAM_MUSIC).toString()
            key == "timeout" -> Settings.System.getInt(cr, Settings.System.SCREEN_OFF_TIMEOUT).toString()
            key == "persona" -> Prefs.persona
            key.startsWith("tone:") -> { val p = key.substringAfter(':'); ModeLook.readTone(ctx, p) }
            key.startsWith("color:") -> HomeLook.look.personaColor(key.substringAfter(':')).toString()
            else -> null
        }
    } catch (_: Throwable) { null }

    override fun write(key: String, value: String): Boolean = try {
        when {
            key == "dnd" -> if (!dndOk()) false else { nm!!.setInterruptionFilter(value.toInt()); true }
            key == "dnd_policy" -> if (!dndOk()) false else { val p = value.split(","); nm!!.notificationPolicy = NotificationManager.Policy(p[0].toInt(), p[1].toInt(), p[2].toInt()); true }
            key == "brightness" -> if (!writeOk()) false else Settings.System.putInt(cr, Settings.System.SCREEN_BRIGHTNESS, value.toInt())
            key == "brightness_mode" -> if (!writeOk()) false else Settings.System.putInt(cr, Settings.System.SCREEN_BRIGHTNESS_MODE, value.toInt())
            key == "ringer" -> { am.ringerMode = value.toInt(); true }
            key == "media_vol" -> { am.setStreamVolume(AudioManager.STREAM_MUSIC, value.toInt(), 0); true }
            key == "timeout" -> if (!writeOk()) false else Settings.System.putInt(cr, Settings.System.SCREEN_OFF_TIMEOUT, value.toInt())
            key == "persona" -> { Persona.set(value); try { PersonaGate.settleFor(value) } catch (_: Throwable) {}; true }
            key.startsWith("tone:") -> { ModeLook.writeTone(ctx, key.substringAfter(':'), value); true }
            key.startsWith("color:") -> { ModeLook.writeColor(key.substringAfter(':'), value.toInt()); true }
            else -> false
        }
    } catch (_: Throwable) { false }

    private fun ok(s: Modes.Step, line: String) = Modes.Result(s, true, line)
    private fun skip(s: Modes.Step, perm: String) = Modes.Result(s, false, Modes.permSkipLine(perm, s), perm)
    private fun fail(s: Modes.Step, why: String) = Modes.Result(s, false, "${s.kind.emoji} ${s.kind.label} skip — $why")

    override fun run(step: Modes.Step, mode: Modes.Mode): Modes.Result = when (step.kind) {
        Modes.Kind.DND -> if (!dndOk()) skip(step, "dnd") else {
            val n = nm!!
            when (step.arg) {
                "off" -> n.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_ALL)
                "sab_chup" -> n.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_ALARMS)
                "zaroori" -> {
                    // starred contacts + repeat callers (15 min) can still reach him
                    n.notificationPolicy = NotificationManager.Policy(NotificationManager.Policy.PRIORITY_CATEGORY_CALLS or NotificationManager.Policy.PRIORITY_CATEGORY_MESSAGES or
                        NotificationManager.Policy.PRIORITY_CATEGORY_REPEAT_CALLERS or NotificationManager.Policy.PRIORITY_CATEGORY_ALARMS,
                        NotificationManager.Policy.PRIORITY_SENDERS_STARRED, NotificationManager.Policy.PRIORITY_SENDERS_STARRED)
                    n.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_PRIORITY)
                }
                else -> n.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_PRIORITY)
            }
            ok(step, step.line())
        }
        Modes.Kind.BRIGHTNESS -> if (!writeOk()) skip(step, "write") else {
            if (step.arg == "auto") Settings.System.putInt(cr, Settings.System.SCREEN_BRIGHTNESS_MODE, Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC)
            else {
                Settings.System.putInt(cr, Settings.System.SCREEN_BRIGHTNESS_MODE, Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL)
                Settings.System.putInt(cr, Settings.System.SCREEN_BRIGHTNESS, ((step.arg.toIntOrNull() ?: 100).coerceIn(1, 100) * 255 / 100).coerceIn(3, 255))
            }
            ok(step, step.line())
        }
        Modes.Kind.RINGER -> {
            val target = when (step.arg) { "silent" -> AudioManager.RINGER_MODE_SILENT; "vibrate" -> AudioManager.RINGER_MODE_VIBRATE; else -> AudioManager.RINGER_MODE_NORMAL }
            if (target == AudioManager.RINGER_MODE_SILENT && !dndOk()) skip(step, "dnd")
            else try { am.ringerMode = target; ok(step, step.line()) } catch (_: SecurityException) { skip(step, "dnd") }
        }
        Modes.Kind.VOLUME -> try { val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC); am.setStreamVolume(AudioManager.STREAM_MUSIC, Math.round((step.arg.toIntOrNull() ?: 40) / 100f * max), 0); ok(step, step.line()) }
            catch (_: SecurityException) { skip(step, "dnd") }
        Modes.Kind.TIMEOUT -> if (!writeOk()) skip(step, "write") else { Settings.System.putInt(cr, Settings.System.SCREEN_OFF_TIMEOUT, (step.arg.toIntOrNull() ?: 600) * 1000); ok(step, step.line()) }
        Modes.Kind.TORCH -> { Actions.execute(Cmd.Torch(step.arg == "on"), "torch ${step.arg}"); ok(step, step.line()) }
        Modes.Kind.WIFI -> if (Actions.launch(if (Build.VERSION.SDK_INT >= 29) Intent(Settings.Panel.ACTION_WIFI) else Intent(Settings.ACTION_WIFI_SETTINGS))) ok(step, "📶 WiFi panel khula — ek tap tum karo") else fail(step, "panel nahi khula")
        Modes.Kind.BLUETOOTH -> if (Actions.launch(Intent(Settings.ACTION_BLUETOOTH_SETTINGS))) ok(step, "🎧 Bluetooth settings khuli — ek tap tum karo") else fail(step, "settings nahi khuli")
        Modes.Kind.OPEN_APP -> if (step.arg.isBlank()) fail(step, "app ka naam nahi") else { Actions.execute(Cmd.OpenApp(step.arg), "${step.arg} kholo"); ok(step, step.line()) }
        Modes.Kind.CAMERA -> if (Actions.launch(Intent(android.provider.MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA))) ok(step, step.line()) else fail(step, "camera app nahi mila")
        Modes.Kind.SCREEN -> { val i = HomeNav.intent(ctx, step.arg); if (i != null && Actions.launch(i)) ok(step, step.line()) else fail(step, "screen nahi khuli") }
        Modes.Kind.MUSIC -> { MusicHooks.run(ctx, if (step.arg.isBlank()) MusicCmd.Cmd.Resume else MusicCmd.Cmd.Play(step.arg, step.arg, collection = true)); ok(step, step.line()) }
        Modes.Kind.MUSIC_STOP -> { try { MusicHooks.run(ctx, MusicCmd.Cmd.Pause) } catch (_: Throwable) {}; PowerPack.mediaKey(ctx, KeyEvent.KEYCODE_MEDIA_PAUSE); ok(step, step.line()) }
        Modes.Kind.TIMER -> { Actions.execute(Cmd.Timer((step.arg.toIntOrNull() ?: 25).coerceAtLeast(1) * 60), "timer ${step.arg} minute"); ok(step, step.line()) }
        Modes.Kind.REMINDERS -> {
            val now = System.currentTimeMillis()
            val today = try { J2Brief.todayReminders(HfReminders.all(ctx).map { it.at to it.text }, now, TimeZone.getDefault()) } catch (_: Throwable) { emptyList() }
            spoken.add(ModeLook.remindersLine(today.map { it.at to it.text }))
            ok(step, "📋 Aaj ke ${today.size} reminder sunaye")
        }
        Modes.Kind.ALARM_CHECK -> {
            val next = try { (ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager).nextAlarmClock?.triggerTime } catch (_: Throwable) { null }
            spoken.add(ModeLook.alarmLine(next, System.currentTimeMillis()))
            ok(step, "⏰ Agla alarm: " + (next?.let { ModeLook.clock(it) } ?: "koi nahi"))
        }
        Modes.Kind.SAY -> { spoken.add(step.arg.replace("Boss", try { if (Prefs.callBoss) "Boss" else Prefs.userName.ifBlank { "Boss" } } catch (_: Throwable) { "Boss" })); ok(step, "🗣️ “${step.arg}”") }
    }
}

/** Persona swabhaav / colour read+write for Modes (reuses v1.55 CharacterStore + v1.24 look colours) and the spoken lines. */
object ModeLook {
    /** tone raw state = "charTone,mastiAll,mastiFor" so restore is exact. */
    fun readTone(ctx: Context, p: String): String {
        val raw = ctx.getSharedPreferences("jarvis_v155", Context.MODE_PRIVATE).getString("char_tone_$p", null) ?: "-"
        return "$raw,${if (Prefs.mastiAll) 1 else 0},${if (Prefs.mastiFor(p)) 1 else 0}"
    }
    fun writeTone(ctx: Context, p: String, v: String) {
        val parts = v.split(",")
        if (parts.size == 3) {   // a saved raw state → put back exactly
            val sp = ctx.getSharedPreferences("jarvis_v155", Context.MODE_PRIVATE).edit()
            if (parts[0] == "-") sp.remove("char_tone_$p") else sp.putString("char_tone_$p", parts[0]); sp.apply()
            Prefs.mastiAll = parts[1] == "1"; Prefs.setMastiFor(p, parts[2] == "1")
        } else CharacterStore.setTone(p, v)
    }
    fun writeColor(p: String, c: Int) {
        val l = HomeLook.look
        HomeLook.look = when (p) { Persona.FRIDAY -> l.copy(fridayColor = c); Persona.EDITH -> l.copy(edithColor = c); else -> l.copy(jarvisColor = c) }
    }
    fun clock(t: Long): String { val c = Calendar.getInstance().apply { timeInMillis = t }; val h = c.get(Calendar.HOUR_OF_DAY); val m = c.get(Calendar.MINUTE)
        return String.format(Locale.ENGLISH, "%d:%02d %s", if (h % 12 == 0) 12 else h % 12, m, if (h < 12) "AM" else "PM") }
    fun alarmLine(next: Long?, now: Long): String = if (next == null || next < now) "Koi alarm laga nahi hai — chahiye to bolo “subah 6 baje ka alarm”."
        else { val hrs = (next - now) / 3_600_000L; "Agla alarm ${clock(next)} ka hai" + if (hrs in 1..23) ", lagbhag $hrs ghante baad." else "." }
    fun remindersLine(list: List<Pair<Long, String>>): String = if (list.isEmpty()) "Aaj koi reminder baaki nahi hai."
        else "Aaj ${list.size} reminder: " + list.take(4).joinToString(", ") { "${clock(it.first)} ${it.second}" } + "."
}
