package com.nishant.jarvis

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.net.Uri
import android.provider.CalendarContract
import android.provider.Settings
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * v0.8.0 phone actions (Nishant, Nov 12: "phone control features bahut advanced chahiye").
 * Every action here is a real Android call; each one is reachable by text AND voice through PowerParser
 * (Cmd.Power ops "phone_*"), and listed on the Phone Control tab (SettingsActivity "phone_actions_list").
 * Mobile Control switches (Prefs.mcOn) gate the older phone actions too: [blockedBy].
 *
 * Android limits (stated, not hidden): Wi-Fi, Bluetooth and mobile-data on/off cannot be switched by a normal app
 * since Android 10 — for those Friday opens the matching settings panel and the user taps once.
 */
object PhoneV08 {
    private val ctx: Context get() = Assistant.app
    private fun say(s: String) = Assistant.say(s)

    /** Settings pages Friday can open by voice/text: id, words that match it, Settings action, Hinglish label. */
    private data class Page(val id: String, val words: String, val action: String, val label: String)
    private val PAGES = listOf(
        Page("wifi", "wifi|wi fi|wi-fi|wireless", Settings.ACTION_WIFI_SETTINGS, "Wi-Fi"),
        Page("bluetooth", "bluetooth", Settings.ACTION_BLUETOOTH_SETTINGS, "Bluetooth"),
        Page("hotspot", "hotspot|tethering", Settings.ACTION_WIRELESS_SETTINGS, "Hotspot aur wireless"),
        Page("mobile_data", "mobile data|mobile network|sim", Settings.ACTION_WIRELESS_SETTINGS, "Mobile data"),
        Page("display", "display|screen brightness|dark mode", Settings.ACTION_DISPLAY_SETTINGS, "Display"),
        Page("sound", "sound|volume|ringtone", Settings.ACTION_SOUND_SETTINGS, "Sound"),
        Page("location", "location|gps", Settings.ACTION_LOCATION_SOURCE_SETTINGS, "Location"),
        Page("battery", "battery|battery saver", Settings.ACTION_BATTERY_SAVER_SETTINGS, "Battery"),
        Page("accessibility", "accessibility", Settings.ACTION_ACCESSIBILITY_SETTINGS, "Accessibility"),
        Page("notif_access", "notification access|notification listener", Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS, "Notification access"),
        Page("dnd_access", "do not disturb access|dnd access", Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS, "Do Not Disturb access"),
        Page("datetime", "date and time|date time|time zone|timezone", Settings.ACTION_DATE_SETTINGS, "Date aur time"),
        Page("storage", "storage", Settings.ACTION_INTERNAL_STORAGE_SETTINGS, "Storage"),
        Page("apps", "apps|app info|applications", Settings.ACTION_APPLICATION_SETTINGS, "Apps"),
    )

    /** Mobile Control switch per older action (Cmd class → switch key, Hinglish label). */
    fun blockedBy(c: Any): String? {
        val (key, label) = when (c) {
            is Cmd.Torch -> "flashlight" to "Flashlight"
            is Cmd.Power -> if (c.op == "phone_flash") "flashlight" to "Flashlight pattern" else return null
            is Cmd.Brightness -> "brightness" to "Brightness"
            is Cmd.Volume -> "volume" to "Volume"
            is Cmd.OpenApp -> "apps" to "Apps kholna"
            is Cmd.WaMessage -> "wa_send" to "WhatsApp message"
            is Cmd.WaCall -> "wa_call" to "WhatsApp call"
            is Cmd.Alarm, is Cmd.Timer -> "reminders" to "Alarm aur timer"
            else -> return null
        }
        return if (Prefs.mcOn(key)) null else "$label Mobile Control mein band hai. Phone Control mein on karo, phir bolo."
    }

    /** Text/voice → Cmd.Power op. Called first by PowerParser. t is lowercased, punctuation stripped. */
    fun parse(t: String): Cmd? {
        fun m(re: String) = Regex(re).containsMatchIn(t)
        // Flashlight blink / SOS
        if (m("\\b(?:torch|flash|flashlight|batti|roshni|light)\\b") && !m("\\b(?:camera|photo|selfie|video|foto)\\b")) {
            if (m("\\bsos\\b")) return Cmd.Power("phone_flash", "sos")
            if (m("\\b(?:blink|blinks|blinking|jhilmil\\w*|jhilmil|pattern|flash karo|flash kar)\\b")) {
                val n = Regex("(\\d+)\\s*(?:baar|times|blink|dafa)").find(t)?.groupValues?.get(1) ?: Regex("\\b(\\d+)\\b").find(t)?.groupValues?.get(1)
                return Cmd.Power("phone_flash", (n ?: "3"))
            }
        }
        // Navigate to an address
        Regex("^(?:navigate|navigation|directions?|rasta|raasta|route)\\s+(?:karo\\s+|kar do\\s+)?(?:to\\s+|tak\\s+)?(.{3,})$").find(t)?.let {
            return Cmd.Power("phone_navigate", it.groupValues[1].trim()) }
        Regex("^(.{3,}?)\\s+(?:tak|tk)\\s+(?:navigate|rasta|raasta|route|directions?|le chalo|le jao|le chal|pahuncha\\w*|pahunch\\w*)(?:\\s+(?:karo|kar do|batao|kar|do|chalo))?$").find(t)?.let {
            return Cmd.Power("phone_navigate", it.groupValues[1].trim()) }
        // Next calendar event (read only)
        if (m("\\b(?:agla|agli|next|upcoming|aage ka|aage wala)\\b") && m("\\b(?:meeting|event|appointment|calendar|schedule)\\b") &&
            !m("\\b(?:add|banao|bana|create|set|book|laga|lagao|daalo|delete|hatao|cancel)\\b")) return Cmd.Power("phone_next_event")
        // Settings pages: "wifi settings kholo", "battery settings dikhao"
        if (m("\\b(?:settings|setting)\\b") && m("\\b(?:kholo|khol do|khol|open|dikhao|dikha do|kholna|dekho|dekhna|open karo)\\b")) {
            PAGES.firstOrNull { p -> p.words.split("|").any { w -> m("\\b" + Regex.escape(w) + "\\b") } }?.let { return Cmd.Power("phone_settings", it.id) }
        }
        // Wi-Fi / Bluetooth / mobile data on-off: Android blocks the switch for apps, so Friday opens the panel
        if (!m("\\bsettings?\\b") && m("\\b(?:wifi|wi fi|wi-fi|bluetooth|mobile data)\\b") &&
            m("\\b(?:on|off|band|bandh|chalu|chalao|laga|lagao|hatao|karo|kar do)\\b")) {
            val id = when { m("\\bbluetooth\\b") -> "bluetooth"; m("\\bmobile data\\b") -> "mobile_data"; else -> "wifi" }
            return Cmd.Power("phone_toggle", id)
        }
        return null
    }

    /** Runs a phone_* op. Returns false when the op is not one of ours. */
    fun run(c: Cmd.Power): Boolean {
        when (c.op) {
            "phone_flash" -> flash(c.arg)
            "phone_navigate" -> navigate(c.arg)
            "phone_next_event" -> nextEvent()
            "phone_settings" -> PAGES.firstOrNull { it.id == c.arg }?.let { p ->
                val ok = Actions.launch(Intent(p.action)); say(if (ok) "${p.label} settings khol di." else "${p.label} settings nahi khul payi.") }
            "phone_toggle" -> PAGES.firstOrNull { it.id == c.arg }?.let { p ->
                Actions.launch(Intent(p.action))
                say("${p.label} Android mein app se seedha on/off nahi hota, toh settings khol di. Wahan ek tap karo.") }
            else -> return false
        }
        return true
    }

    private fun flashIds(cm: CameraManager): List<String> = try {
        cm.cameraIdList.filter { cm.getCameraCharacteristics(it).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true }
    } catch (_: Throwable) { emptyList() }

    /** Torch blink N times, or an SOS pattern (... --- ...). Runs on its own thread; the torch always ends off. */
    private fun flash(arg: String) {
        val cm = ctx.getSystemService(CameraManager::class.java)
        val id = cm?.let { flashIds(it).firstOrNull() }
        if (cm == null || id == null) { say("Is phone mein torch nahi mili."); Assistant.resumeWake(); return }
        val sos = arg == "sos"
        val n = if (sos) 0 else (arg.toIntOrNull() ?: 3).coerceIn(1, 10)
        say(if (sos) "SOS signal de raha hoon." else "Torch $n baar blink kar raha hoon.")
        Assistant.resumeWake()
        Thread {
            try {
                fun on(ms: Long) { cm.setTorchMode(id, true); Thread.sleep(ms) }
                fun off(ms: Long) { cm.setTorchMode(id, false); Thread.sleep(ms) }
                if (sos) repeat(2) {
                    repeat(3) { on(200); off(200) }; off(400)
                    repeat(3) { on(600); off(200) }; off(400)
                    repeat(3) { on(200); off(200) }; off(1200)
                } else repeat(n) { on(300); off(300) }
            } catch (_: Throwable) {
            } finally { try { cm.setTorchMode(id, false) } catch (_: Throwable) {} }
        }.start()
    }

    /** Google Maps turn-by-turn to a typed address; falls back to any maps app's geo link. No permission needed. */
    private fun navigate(addr: String) {
        val q = Uri.encode(addr)
        val nav = Intent(Intent.ACTION_VIEW, Uri.parse("google.navigation:q=$q")).setPackage("com.google.android.apps.maps")
        val ok = Actions.launch(nav) || Actions.launch(Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=$q")))
        say(if (ok) "$addr ka rasta khol raha hoon." else "Maps nahi khul paya.")
    }

    /** Reads the next calendar event in the next 7 days (READ_CALENDAR, runtime grant). */
    private fun nextEvent() {
        if (ctx.checkSelfPermission(Manifest.permission.READ_CALENDAR) != PackageManager.PERMISSION_GRANTED) {
            say("Calendar padhne ki permission chahiye. Settings mein Calendar on kar do.")
            Actions.launch(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${ctx.packageName}")))
            return
        }
        try {
            val now = System.currentTimeMillis()
            val week = now + 7L * 24 * 3600 * 1000
            val proj = arrayOf(CalendarContract.Instances.TITLE, CalendarContract.Instances.BEGIN, CalendarContract.Instances.EVENT_LOCATION)
            val next = CalendarContract.Instances.query(ctx.contentResolver, proj, now, week)?.use { c ->
                var best: Triple<String, Long, String>? = null
                while (c.moveToNext()) {
                    val begin = c.getLong(1)
                    if (begin < now - 60_000L) continue
                    val cand = Triple(c.getString(0) ?: "(bina title)", begin, c.getString(2).orEmpty())
                    if (best == null || cand.second < best.second) best = cand
                }
                best
            }
            if (next == null) say("Agle 7 din mein koi event nahi hai.")
            else {
                val when_ = SimpleDateFormat("EEE d MMM, h:mm a", Locale.ENGLISH).format(Date(next.second))
                say("Agla event: ${next.first}, $when_" + (if (next.third.isNotBlank()) ", ${next.third}" else "") + ".")
            }
        } catch (e: Exception) {
            say("Calendar nahi padh paayi.")
        }
    }

    /** The Phone Control tab's list: each action, what it needs. Read by SettingsActivity. */
    val LIST_LINES: List<String> = listOf(
        "🔦 Torch blink: \"torch 3 baar blink karo\", \"SOS flash\" — no permission.",
        "🗺️ Navigation: \"Connaught Place tak rasta batao\" — opens Google Maps; no permission.",
        "📅 Agla event: \"agla meeting kya hai\" — reads your calendar; needs Calendar permission.",
        "⚙️ Settings pages: \"wifi settings kholo\", \"battery settings\", \"accessibility settings\", \"DND access\" — no permission.",
        "📶 Wi-Fi / Bluetooth / mobile data on-off: Android 10+ does not let an app switch these, so Friday opens the panel for one tap — NOT BUILT as a direct switch.",
        "🔇 Do Not Disturb: \"DND on karo\" — needs Do Not Disturb access (Settings page above).",
        "📞 Call by name, WhatsApp message and call, SMS, camera photo/selfie, music play/pause/next, volume, brightness, alarm, timer, screenshot — existing; needs the matching permission the first time.",
    )
}
