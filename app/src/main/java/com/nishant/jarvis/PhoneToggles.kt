package com.nishant.jarvis

import android.accessibilityservice.AccessibilityService
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.provider.Settings
import kotlin.concurrent.thread

/**
 * v1.61.3 (his Nov 2 audit: "bhot sare work nahi kar rahe"): the phone toggles that had no command — ringer silent/vibrate, SMS, selfie/photo,
 * auto-rotate, battery saver, lock-schedule removal — and the Quick Settings tile tap for WiFi/Bluetooth/data/hotspot/airplane "on/off karo".
 * Everything reuses existing permissions + the v1.61 Screen Control hands; when Android won't let an app flip a switch, ONE honest line says so.
 */
object PhoneToggles {
    private val name get() = Prefs.addressName
    private fun say(s: String) = Assistant.say(s)

    // ------------------------------------------------------------------ ringer (audit row 16)
    fun ringer(ctx: Context, mode: String) {
        val am = ctx.getSystemService(AudioManager::class.java) ?: run { say("Ringer control nahi mila."); return }
        val want = when (mode) { "silent" -> AudioManager.RINGER_MODE_SILENT; "vibrate" -> AudioManager.RINGER_MODE_VIBRATE; else -> AudioManager.RINGER_MODE_NORMAL }
        val label = when (mode) { "silent" -> "Silent"; "vibrate" -> "Vibrate"; else -> "Normal (ring)" }
        val nm = ctx.getSystemService(NotificationManager::class.java)
        val needsGrant = Build.VERSION.SDK_INT >= 23 && nm != null && !nm.isNotificationPolicyAccessGranted &&
            (want == AudioManager.RINGER_MODE_SILENT || am.ringerMode == AudioManager.RINGER_MODE_SILENT)
        if (needsGrant) { grant(label); return }
        try {
            am.ringerMode = want
            say(when (mode) { "silent" -> "Phone silent kar diya, $name."; "vibrate" -> "Phone vibrate pe kar diya."; else -> "Ringer normal kar diya, ab ring aayegi." })
        } catch (_: SecurityException) { grant(label) }
    }
    private fun grant(label: String) {
        say("$label mode ke liye ek permission chahiye (Do Not Disturb access). List mein Friday on karo, phir dobara bolo.")
        Actions.launch(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS))
    }

    // ------------------------------------------------------------------ SMS (audit row 13): prefilled composer, he presses Send (never auto-send)
    fun sms(ctx: Context, who: String, message: String) {
        val number: String; val label: String
        if (RiskPolicy.looksLikeNumber(who)) { number = who.replace(" ", ""); label = number }
        else {
            if (ctx.checkSelfPermission(android.Manifest.permission.READ_CONTACTS) != android.content.pm.PackageManager.PERMISSION_GRANTED) { say("$name, contacts ki permission chahiye. Setup screen se allow karo."); return }
            val c = Actions.findContact(who) ?: run { say("Contacts mein \"$who\" nahi mila."); return }
            number = c.number; label = c.name
        }
        val i = Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:" + number)).apply { if (message.isNotBlank()) putExtra("sms_body", message) }
        if (!Actions.launch(i)) { say("SMS app nahi khuli."); return }
        say(if (message.isBlank()) "$label ka SMS khol diya. Message likh ke Send dabao." else "$label ko SMS likh diya, Send khud dabao.")
    }

    // ------------------------------------------------------------------ camera (audit row 58)
    fun camera(ctx: Context, selfie: Boolean) {
        val i = Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA)
        if (selfie) i.putExtra("android.intent.extras.CAMERA_FACING", 1).putExtra("android.intent.extras.LENS_FACING_FRONT", 1).putExtra("android.intent.extra.USE_FRONT_CAMERA", true)
        val ok = Actions.launch(i) || Actions.launch(Intent(MediaStore.ACTION_IMAGE_CAPTURE).also { if (selfie) it.putExtras(i) })
        if (!ok) { say("Camera nahi khula."); return }
        say(if (selfie) "Selfie camera khol diya. Photo ke liye shutter dabao, $name." else "Camera khol diya. Photo ke liye shutter dabao.")
    }

    // ------------------------------------------------------------------ auto-rotate / battery saver (audit row 59)
    fun rotate(ctx: Context, on: Boolean) {
        val can = try { Settings.System.canWrite(ctx) } catch (_: Throwable) { false }
        if (can && try { Settings.System.putInt(ctx.contentResolver, Settings.System.ACCELEROMETER_ROTATION, if (on) 1 else 0) } catch (_: Throwable) { false }) {
            say(if (on) "Auto-rotate on kar diya." else "Auto-rotate band kar diya, screen ab ghoomegi nahi."); return
        }
        Actions.launch(Intent(Settings.ACTION_DISPLAY_SETTINGS))
        say("Auto-rotate ke liye 'Modify system settings' permission chahiye. Abhi Display settings khol di, wahan Auto-rotate dabao.")
    }
    fun batterySaver(ctx: Context, on: Boolean) {
        val s = JarvisAccessibilityService.instance
        if (s != null) { tile(s, listOf("battery saver", "power saving", "power saver", "battery saving", "बैटरी सेवर"), on, "Battery saver") { ok -> if (!ok) batteryPanel(on) }; return }
        batteryPanel(on)
    }
    private fun batteryPanel(on: Boolean) {
        Actions.launch(Intent(Settings.ACTION_BATTERY_SAVER_SETTINGS))
        say("Battery saver Android kisi app ko seedha ${if (on) "on" else "off"} nahi karne deta. Settings khol di, wahan switch dabao. Screen Control on ho to main khud kar dunga.")
    }

    // ------------------------------------------------------------------ lock schedule REMOVE (audit row 55)
    fun unscheduleLock(ctx: Context, app: String) {
        val had = J1LockAct.rules(ctx)
        if (had.isEmpty()) { say("Koi lock schedule laga hi nahi hai, $name."); return }
        val gone = J1LockAct.unschedule(ctx, app)
        if (gone.isEmpty()) { say("\"$app\" ka koi lock schedule nahi mila. Laga hua hai: " + had.joinToString(", ") { it.label } + "."); return }
        val line = "🔓 " + gone.joinToString(", ") + " ka lock schedule hata diya."
        Assistant.addLog("Friday", line); Assistant.say(line.removePrefix("🔓 "), log = false)
    }

    // ------------------------------------------------------------------ Quick Settings tile (fix 8): only with Screen Control, else the panel + one line
    /** On / off asked in his words, or null (just "wifi settings kholo"). Pure. */
    fun wantOn(raw: String): Boolean? {
        val t = " " + raw.lowercase().replace(Regex("[^a-z0-9\u0900-\u097F ]"), " ").replace(Regex("\\s+"), " ").trim() + " "
        if (Regex(" (?:off|of|band|bandh|bujha\\w*|disable|hatao|hata do|बंद|ऑफ) ").containsMatchIn(t)) return false
        if (Regex(" (?:on|onn|chalu|chaalu|start|enable|jalao|laga do|lagao|चालू|ऑन) ").containsMatchIn(t)) return true
        return null
    }
    val TILES: Map<PanelType, List<String>> = mapOf(
        PanelType.WIFI to listOf("wi-fi", "wifi", "wi fi", "वाई-फाई", "वाईफाई", "internet"),
        PanelType.BLUETOOTH to listOf("bluetooth", "ब्लूटूथ"),
        PanelType.INTERNET to listOf("mobile data", "data", "मोबाइल डेटा", "internet"),
        PanelType.HOTSPOT to listOf("hotspot", "mobile hotspot", "हॉटस्पॉट"),
        PanelType.AIRPLANE to listOf("airplane mode", "aeroplane mode", "flight mode", "airplane", "aeroplane", "एयरप्लेन मोड"),
        PanelType.LOCATION to listOf("location", "लोकेशन"))
    data class TilePick(val index: Int, val label: String, val isOn: Boolean?)
    /** The tile for [names] on a Quick Settings snapshot (exact/starts-with first; checked state from the node or its "…, On" label). Pure. */
    fun pickTile(s: PhoneSense.Screen, names: List<String>): TilePick? {
        fun norm(x: String) = x.lowercase().replace('\u2011', '-').replace(Regex("\\s+"), " ").trim()
        for (n in names) {
            val i = s.cands.indexOfFirst { c -> val l = norm(c.label); l == n || l.startsWith("$n,") || l.startsWith("$n ") || l.startsWith(n) }
            if (i >= 0) return s.cands[i].let { c -> TilePick(i, c.label, stateOf(c)) }
        }
        return null
    }
    fun stateOf(c: PhoneSense.Cand): Boolean? {
        val l = c.label.lowercase()
        return when {
            Regex("(?:,|\\s)(?:on|चालू|connected)\\b").containsMatchIn(l) -> true
            Regex("(?:,|\\s)(?:off|बंद|disconnected|turned off)\\b").containsMatchIn(l) -> false
            c.state.contains("c") -> true
            else -> null
        }
    }
    @Volatile var tileWaitMs = 900L
    /** Opens Quick Settings, taps the tile only if it is not already in the wanted state, reads it back, closes the shade. done(false) = not found. */
    fun tile(svc: JarvisAccessibilityService, names: List<String>, on: Boolean, label: String, done: (Boolean) -> Unit) {
        val word = if (on) "on" else "off"
        if (!svc.global(AccessibilityService.GLOBAL_ACTION_QUICK_SETTINGS)) { done(false); return }
        thread(name = "qs-tile") {
            fun close() { try { if (Build.VERSION.SDK_INT >= 31) svc.global(AccessibilityService.GLOBAL_ACTION_DISMISS_NOTIFICATION_SHADE) else svc.global(AccessibilityService.GLOBAL_ACTION_BACK) } catch (_: Throwable) {} }
            Thread.sleep(tileWaitMs)
            val snap = try { svc.smartSnapshot() } catch (_: Throwable) { null }
            val p = snap?.let { pickTile(it.first, names) }
            if (snap == null || p == null) { close(); Assistant.post { done(false) }; return@thread }
            if (p.isOn == on) { close(); Assistant.post { say("$label pehle se $word hai.") }; return@thread }
            val tapped = try { svc.smartClick(snap.second[p.index], false) } catch (_: Throwable) { false }
            Thread.sleep(700)
            val after = try { svc.smartSnapshot()?.let { pickTile(it.first, names)?.isOn } } catch (_: Throwable) { null }
            close()
            Assistant.post {
                when {
                    !tapped -> done(false)
                    after == on -> say("$label $word kar diya ✅")
                    else -> say("Quick settings mein $label dabaya. Ek baar check kar lo, $word hua ya nahi.")
                }
            }
        }
    }
}


/** v1.61.3 (audit §0.3): is [text] a new phone command rather than the answer to JARVIS's pending question? Pure (parser only). */
object FollowGate {
    const val TTL_MS = 45_000L
    private val ANSWER = Regex("^(?:haan|han|ha|haa|hanji|haanji|yes|yeah|yep|ok|okay|theek|thik|sahi|nahi|nahin|nai|na|no|nope|mat|cancel|ruko|ruk|rehne do|rahne do|pehla|pehle|pahla|doosra|dusra|doosre|dusre|teesra|tisra|first|second|third|\\d+)(?:\\s|$)")
    fun isNewCommand(text: String): Boolean {
        val t = AppCmd.voiceText(text).lowercase().replace(Regex("[,.!?]"), " ").replace(Regex("\\s+"), " ").trim().replace(Regex("^(?:jarvis|friday|edith)\\s+"), "")
        if (t.isBlank() || ANSWER.containsMatchIn(t)) return false
        val c = try { CommandParser.parse(t) } catch (_: Throwable) { return false }
        if (c is Cmd.Ai || c is Cmd.Type || c is Cmd.Maths || c is Cmd.Remember || c is Cmd.SendLast || c is Cmd.Empty || c is Cmd.Stop) return false
        return try { MultiStep.actionable(c) } catch (_: Throwable) { false }
    }
}
