package com.nishant.jarvis

import android.Manifest
import android.app.*
import android.content.*
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.os.*
import android.provider.Settings
import android.service.notification.StatusBarNotification
import android.telephony.SmsManager
import android.text.format.DateFormat
import android.util.Base64
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

object RemoteState {
    private const val PREF = "remote_jarvis_v117"
    private fun p(c: Context) = c.getSharedPreferences(PREF, Context.MODE_PRIVATE)
    fun ready(c: Context) = p(c).contains("hash")
    fun on(c: Context) = ready(c) && p(c).getBoolean("enabled", false)
    fun setOn(c: Context, enabled: Boolean) { p(c).edit().putBoolean("enabled", enabled && ready(c)).apply(); if (!enabled) c.getSharedPreferences("remote_sessions", Context.MODE_PRIVATE).edit().clear().apply(); RemoteWatchService.sync(c) }
    fun setPin(c: Context, pin: String) {
        require(RemoteCore.pinValid(pin))
        val salt = RemoteCore.newSalt(); val hash = RemoteCore.derive(pin.toCharArray(), salt)
        p(c).edit().putString("salt", Base64.encodeToString(salt, Base64.NO_WRAP))
            .putString("hash", Base64.encodeToString(hash, Base64.NO_WRAP)).putString("guard", "").putBoolean("enabled", false).apply()
        // An old session must never remain live after PIN rotation.
        c.getSharedPreferences("remote_sessions", Context.MODE_PRIVATE).edit().clear().apply()
        RemoteWatchService.sync(c)
        log(c, "Local", "PIN changed; remote OFF")
    }
    fun verify(c: Context, pin: String): Boolean {
        if (!RemoteCore.pinValid(pin)) return false
        return try { RemoteCore.verify(pin, Base64.decode(p(c).getString("salt", ""), Base64.DEFAULT), Base64.decode(p(c).getString("hash", ""), Base64.DEFAULT))
        } catch (_: Exception) { false }
    }
    fun ownerMessage(c: Context) = p(c).getString("owner", "This phone belongs to Nishant. Please contact its owner.")!!.take(180)
    fun setOwnerMessage(c: Context, s: String) { p(c).edit().putString("owner", s.take(180)).apply() }
    fun alt(c: Context) = p(c).getString("alt", "") ?: ""
    fun setAlt(c: Context, s: String) { p(c).edit().putString("alt", RemoteCore.normalizedNumber(s) ?: "").apply() }
    fun trusted(c: Context): Set<String> = p(c).getString("trusted", "")!!.split(',').filter { it.isNotBlank() }.toSet()
    fun setTrusted(c: Context, s: String) { p(c).edit().putString("trusted", s.split(Regex("[,;\\n]+" )).mapNotNull { RemoteCore.normalizedNumber(it) }.distinct().joinToString(",")).apply() }
    @Synchronized fun guard(c: Context, sender: String, correct: Boolean): Boolean {
        val g = RemoteGuard.decode(p(c).getString("guard", "") ?: "")
        val now = System.currentTimeMillis()
        if (g.blocked(sender, now)) { log(c, sender, "Blocked attempt"); return false }
        if (correct) g.success(sender) else { val blocked = g.wrong(sender, now); log(c, sender, if (blocked) "Wrong PIN · blocked 1 hour" else "Wrong PIN") }
        p(c).edit().putString("guard", g.encode()).commit()
        return correct
    }
    @Synchronized fun log(c: Context, sender: String, event: String) {
        val who = sender.replace(Regex("[^+0-9A-Za-z ._@-]"), "").take(45)
        val clean = event.replace(Regex("(?i)(?:karen|jarvis)\\s+\\S+"), "[command redacted]").take(130)
        val lines = (listOf("${System.currentTimeMillis()}|$who|$clean") + (p(c).getString("log", "") ?: "").lines().filter { it.isNotBlank() }).take(100)
        p(c).edit().putString("log", lines.joinToString("\n")).apply()
    }
    fun logLines(c: Context): List<String> = (p(c).getString("log", "") ?: "").lines().filter { it.isNotBlank() }
    fun clearLog(c: Context) { p(c).edit().remove("log").apply() }
    @Synchronized fun newMessage(c: Context, id: String): Boolean {
        val seen = p(c).getStringSet("seen", emptySet())!!.toMutableSet()
        if (!seen.add(id)) return false
        // Bound the disk footprint and allow no replay within the latest 80 notifications.
        p(c).edit().putStringSet("seen", seen.toList().takeLast(80).toSet()).commit()
        return true
    }
    fun lastUnlock(c: Context): Long = p(c).getLong("unlock", 0)
    fun markUnlock(c: Context) { p(c).edit().putLong("unlock", System.currentTimeMillis()).apply() }
}

/** Extract *only verified tel: URIs or literal numeric titles*. A contact display name is never an SMS destination. */
object RemoteWhatsApp {
    data class Reply(val action: Notification.Action, val inputs: Array<android.app.RemoteInput>)
    fun quickReply(n: Notification): Reply? = n.actions?.firstNotNullOfOrNull { a ->
        val ins = a.remoteInputs?.filter { it.allowFreeFormInput }.orEmpty().toTypedArray()
        if (ins.isNotEmpty() && a.actionIntent != null) Reply(a, ins) else null
    }
    fun number(n: Notification): String? {
        val ex = n.extras ?: return null
        val style = ex.getParcelableArray(Notification.EXTRA_MESSAGES)
        for (item in style.orEmpty().reversed()) {
            val bundle = item as? Bundle ?: continue
            val person = if (Build.VERSION.SDK_INT >= 33) bundle.getParcelable("sender_person", android.app.Person::class.java) else if (Build.VERSION.SDK_INT >= 28) @Suppress("DEPRECATION") (bundle.getParcelable<android.os.Parcelable>("sender_person") as? android.app.Person) else null
            val uri = (if (Build.VERSION.SDK_INT >= 28) person?.uri else null) ?: ""
            if (uri.startsWith("tel:")) RemoteCore.normalizedNumber(uri.removePrefix("tel:"))?.let { return it }
        }
        // A title that merely LOOKS like a number is a user-editable contact label, not an authenticated address.
        return null
    }
    fun text(n: Notification): String {
        val ex = n.extras ?: return ""
        // MessagingStyle may include previous messages. Only process the newest incoming entry.
        for (item in (ex.getParcelableArray(Notification.EXTRA_MESSAGES) ?: emptyArray()).reversed()) {
            val b = item as? Bundle ?: continue
            val content = b.getCharSequence("text")?.toString().orEmpty()
            if (content.isNotBlank()) return content
        }
        return ex.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()
    }
    fun send(reply: Reply, message: String): Boolean = try {
        val intent = Intent().addFlags(Intent.FLAG_RECEIVER_FOREGROUND)
        val results = Bundle(); for (input in reply.inputs) results.putCharSequence(input.resultKey, message)
        android.app.RemoteInput.addResultsToIntent(reply.inputs, intent, results)
        reply.action.actionIntent.send(null, 0, intent)
        true
    } catch (_: Exception) { false }
}

object RemoteEngine {
    data class Source(val channel: String, val sender: String, val smsNumber: String?, val reply: RemoteWhatsApp.Reply?, val chatKey: String = "")
    private val executor = Executors.newSingleThreadExecutor()
    fun incoming(c: Context, source: Source, text: String, id: String) {
        // Never process a notification replay while disabled. No unknown-text reply.
        if (RemotePersona.assistantReply(text) || !RemoteState.on(c) || (!RemoteCore.looksLikeCommand(text) && !RemoteSession.active(c, "${source.channel}:${source.sender}"))) return
        if (!RemoteState.newMessage(c, id)) return
        executor.execute { process(c.applicationContext, source, text) }
    }
    private fun process(c: Context, src: Source, text: String) {
        if (!RemoteState.on(c)) return
        val parsed = RemoteCore.parts(text)
        val senderId = "${src.channel}:${src.sender}"
        val guardId = "${src.channel}:${src.smsNumber ?: src.sender}".take(90)
        val trusted = RemoteState.trusted(c)
        if (trusted.isNotEmpty() && (src.smsNumber == null || !trusted.any { it.filter(Char::isDigit) == src.smsNumber.filter(Char::isDigit) })) {
            RemoteState.log(c, src.sender, "Not on trusted numbers; ignored"); return
        }
        // The initial PIN remains mandatory; named follow-ups only within that session.
        // A bare follow-up is admitted only after a correct PIN in this same chat.
        val prefixed = RemoteCore.looksLikeCommand(text)
        if (prefixed) {
            val valid = parsed != null && RemoteState.verify(c, parsed.first)
            // Named JARVIS follow-ups are allowed ONLY within an already verified session.
            // Any PIN-shaped token (digits/symbols) is still checked as a PIN, never interpreted as prose.
            val namedFollowup = !valid && RemoteSession.active(c, senderId) &&
                parsed != null && parsed.first.matches(Regex("[A-Za-z]+"))
            if (namedFollowup) {
                RemoteSession.setNamedPersona(c, senderId, Persona.JARVIS)
                val natural = listOf(parsed!!.first, parsed.second).joinToString(" ")
                val command = RemoteCore.parse(natural)
                RemoteState.log(c, src.sender, "Accepted ${command.javaClass.simpleName}")
                dispatch(c, src, command, natural)
                return
            }
            if (!valid) RemoteSession.close(c, senderId)
            if (!RemoteState.guard(c, guardId, valid)) return
            RemoteSession.open(c, senderId)
        } else if (!RemoteSession.active(c, senderId)) return
        val words = if (prefixed) parsed!!.second else text.trim()
        val named = RemotePersona.route(words)
        if (named.persona != null) RemoteSession.setNamedPersona(c, senderId, named.persona)
        val command = RemoteCore.parse(named.words)
        RemoteState.log(c, src.sender, "Accepted ${command.javaClass.simpleName}")
        dispatch(c, src, command, named.words)
    }
    fun dispatch(c: Context, src: Source, command: RemoteCommand, words: String = "") {
        if (!RemoteState.on(c)) return
        when (command) {
            RemoteCommand.Location -> location(c, src)
            is RemoteCommand.Track -> { send(c, src, "🤖 Karen: ${command.minutes} min tracking shuru, har ~2 min (battery saver se delay ho sakta hai)."); RemoteTracker.begin(c, src, command.minutes) }
            RemoteCommand.Ring -> { RemoteRinger.ring(c, false); send(c, src, "🤖 Karen: Phone 60 sec ke liye baj raha hai.") }
            RemoteCommand.Lost -> { RemoteRinger.ring(c, true); send(c, src, "🤖 Karen: Lost mode ON: screen par owner message aur alarm dikh raha hai.") }
            RemoteCommand.Battery -> send(c, src, status(c))
            RemoteCommand.Help -> send(c, src, RemoteCore.help() + " PIN ke baad 15 min bina PIN chat; 'bye' ends.")
            RemoteCommand.MissedCalls -> RemoteMore.run(c, src, "missed calls")
            RemoteCommand.Notifications -> RemoteMore.run(c, src, "notifications")
            RemoteCommand.Unknown -> RemoteMore.run(c, src, words)
        }
    }
    fun status(c: Context): String {
        val b = c.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val pct = b?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val charging = b?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) in listOf(BatteryManager.BATTERY_STATUS_CHARGING, BatteryManager.BATTERY_STATUS_FULL)
        val cm = c.getSystemService(android.net.ConnectivityManager::class.java)
        val cap = try { cm?.getNetworkCapabilities(cm.activeNetwork) } catch (_: Exception) { null }
        val net = when { cap?.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI) == true -> "Wi-Fi"; cap?.hasTransport(android.net.NetworkCapabilities.TRANSPORT_CELLULAR) == true -> "mobile data"; else -> "offline" }
        val last = RemoteState.lastUnlock(c).let { if (it > 0) DateFormat.format("dd MMM HH:mm", it).toString() else "abhi pata nahi" }
        return "🤖 Karen: Battery $pct% (${if (charging) "charging" else "not charging"}), net $net, last unlock $last"
    }
    fun location(c: Context, src: Source) {
        RemoteLocation.fix(c) { fix ->
            val reply = if (fix != null) {
                val battery = c.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
                val ageMillis = (System.currentTimeMillis() - fix.first.time).coerceAtLeast(0L)
                val age = if (fix.second || ageMillis > 60_000L) (ageMillis / 60_000L).coerceAtLeast(1L) else null
                RemoteCore.locationReply(fix.first.latitude, fix.first.longitude, fix.first.accuracy, battery, DateFormat.format("HH:mm", System.currentTimeMillis()).toString(), age)
            } else "🤖 Karen: Location nahi mili (30 sec). Phone par location aur 'Allow all the time' check karo."
            send(c, src, reply)
        }
    }
    fun send(c: Context, src: Source, message: String): Boolean {
        if (!RemoteState.on(c)) return false
        val senderId = "${src.channel}:${src.sender}"
        val formatted = if (message.startsWith("🤖 Karen:")) RemotePersona.prefix(RemoteCreation.persona(c, senderId)) + message.removePrefix("🤖 Karen:").trimStart() else message
        val wa = if (src.channel == "whatsapp")
            (src.reply?.let { RemoteWhatsApp.send(it, formatted) } == true || RemoteTracker.findReply(src.chatKey)?.let { RemoteWhatsApp.send(it, formatted) } == true)
            else false
        if (wa) { RemoteState.log(c, src.sender, "WhatsApp reply sent"); return true }
        if (!RemoteCore.smsFallback(src.channel, false, src.smsNumber)) { RemoteState.log(c, src.sender, "No quick-reply; no verified SMS number, reply NOT sent"); return false }
        val number = RemoteCore.normalizedNumber(src.smsNumber ?: "") ?: return false
        return try {
            if (c.checkSelfPermission(Manifest.permission.SEND_SMS) == PackageManager.PERMISSION_GRANTED) {
                val mgr = if (Build.VERSION.SDK_INT >= 31) c.getSystemService(SmsManager::class.java) else @Suppress("DEPRECATION") SmsManager.getDefault()
                val chunks = mgr.divideMessage(formatted); if (chunks.size == 1) mgr.sendTextMessage(number, null, formatted, null, null)
                else mgr.sendMultipartTextMessage(number, null, chunks, null, null)
                RemoteState.log(c, src.sender, "SMS handed to network (delivery unconfirmed)"); true
            } else { RemoteState.log(c, src.sender, "SEND_SMS missing, reply NOT sent"); false }
        } catch (_: Exception) { RemoteState.log(c, src.sender, "SMS failed; reply NOT sent"); false }
    }
}
