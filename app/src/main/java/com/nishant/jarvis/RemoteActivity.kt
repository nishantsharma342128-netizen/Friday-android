package com.nishant.jarvis

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Toast
import android.text.InputType
import android.text.format.DateFormat
import java.util.Date

/** Setup is deliberately OFF until a new PIN is set, then explicitly toggled on. */
class RemoteActivity : Activity() {
    private lateinit var body: LinearLayout
    override fun onCreate(savedInstanceState: Bundle?) { super.onCreate(savedInstanceState); render() }
    override fun onResume() { super.onResume(); if (::body.isInitialized) render() }
    private fun render() {
        val (root, c, foot) = UiKit.screen(this); body = c; setContentView(root); Perms.applyInsets(root)
        c.addView(UiKit.appBar(this, "📡 Remote Friday", { finish() }))
        c.addView(UiKit.helper(this, "Dost ke phone se APNE WhatsApp number ya SMS par PIN wala command bhejo. Phone ON + WhatsApp ke liye internet, SMS ke liye signal zaroori hai. Location ON aur background permission bhi chahiye."))
        val state = if (!RemoteState.ready(this)) "OFF · pehle PIN banao" else if (RemoteState.on(this) && JarvisNotifListener.enabled(this)) "ON · WhatsApp notifications sun raha hai" else if (RemoteState.on(this)) "ON · notification access missing!" else "OFF"
        c.addView(UiKit.section(this, state))
        c.addView(UiKit.valueRow(this, "🔐", "Secret PIN / code word", if (RemoteState.ready(this)) "Set hai · kabhi screen par nahi dikhayenge" else "Not set · OFF", "Set/Change") { pinDialog() })
        c.addView(UiKit.toggleRow(this, "📡", "Remote Friday ON", "PIN set hone ke baad hi ON. Kisi ko PIN mat batana.", RemoteState.on(this)) { enabled ->
            if (!RemoteState.ready(this)) { Toast.makeText(this, "Pehle PIN set karo", Toast.LENGTH_SHORT).show(); render() }
            else { RemoteState.setOn(this, enabled); render() }
        })
        c.addView(UiKit.bigCard(this, "🧭", "Permission checker", "Notification access, SMS, all-time location, battery", false) { startActivity(Intent(this, RemotePermissionsActivity::class.java)) })
        c.addView(UiKit.bigCard(this, "🧪", "Test karo", "Phone ke andar simulate — koi real WhatsApp/SMS nahi jaayega", false) { testDialog() })
        c.addView(UiKit.bigCard(this, "🧩", "Remote help", "Friday, create aur live score commands", false) { startActivity(Intent(this, RemoteHelpActivity::class.java)) })
        RemoteCreation.pendingScene(this).takeIf { it.isNotBlank() }?.let { prompt ->
            c.addView(UiKit.bigCard(this, "🎬", "Queued 3D/reel", "Unlock karke Studio kholo aur export karo — abhi video nahi bani", false) { SceneActivity.open(this, prompt) })
        }
        c.addView(UiKit.bigCard(this, "📓", "Remote log", "Accepted, wrong PIN, blocked, reply failed", false) { startActivity(Intent(this, RemoteLogActivity::class.java)) })
        c.addView(UiKit.bigCard(this, "📝", "Remote notes", "Remote se 'note ...' bolke save ki hui notes", false) {
            val file = java.io.File(filesDir, "remote_notes.txt")
            val entries = try { file.readLines().takeLast(30).asReversed().joinToString("\n") } catch (_: Exception) { "Koi note nahi." }
            AlertDialog.Builder(this).setTitle("Remote notes").setMessage(entries.take(5000)).setPositiveButton("OK", null)
                .setNeutralButton("Clear notes") { _, _ -> try { file.delete() } catch (_: Exception) {} }.show()
        })
        c.addView(UiKit.section(this, "Owner / family"))
        c.addView(UiKit.valueRow(this, "📱", "Backup call number", RemoteState.alt(this).ifBlank { "Optional — lost screen par dikhega" }, "Edit") { edit("Backup call number", RemoteState.alt(this)) { RemoteState.setAlt(this, it) } })
        c.addView(UiKit.valueRow(this, "🪪", "Lock-screen message", RemoteState.ownerMessage(this), "Edit") { edit("Owner message", RemoteState.ownerMessage(this)) { RemoteState.setOwnerMessage(this, it) } })
        c.addView(UiKit.valueRow(this, "👨‍👩‍👦", "Trusted numbers (optional)", if (RemoteState.trusted(this).isEmpty()) "Sab se PIN zaroori" else "Sirf listed numbers + PIN", "Edit") { edit("Trusted phone numbers (comma-separated). WhatsApp display names verify nahi hote; number na mile to trusted-only chat ignore hoga. SMS use karo.", RemoteState.trusted(this).joinToString(", ")) { RemoteState.setTrusted(this, it) } })
        c.addView(UiKit.section(this, "WhatsApp helpers (phone par)"))
        c.addView(UiKit.valueRow(this, "💬", "Busy auto-reply", if (RemoteBusy.on(this)) "ON (max 8h) · har chat ko 2h mein sirf ek reply" else "OFF · sab ko auto-reply nahi jaata", "Set") { busyDialog() })
        c.addView(UiKit.valueRow(this, "🆘", "Phone kho gaya mode", "Location, alarm, lock — PIN se", "Kholo") { startActivity(Intent(this, RemoteLostActivity::class.java)) })   // v1.33 merged entry
        c.addView(UiKit.valueRow(this, "🕒", "Scheduled WhatsApp message", "Time par phone notification; WhatsApp khulkar SEND ek tap se", "Schedule") { startActivity(Intent(this, RemoteScheduleActivity::class.java)) })
        c.addView(UiKit.section(this, "Commands"))
        c.addView(UiKit.helper(this, "Friday <PIN> location · ring · battery · status · lost mode · help · track 10\nSahi PIN ke baad usi chat mein 15 min bina PIN follow-up; borrowed phone se 'bye' bhejkar session band karo. PIN kabhi screenshot/share mat karo. 5 galat attempts → 1 ghanta block. WhatsApp reply na ho aur sender ka VERIFIED number mile tabhi SMS fallback. Chat muted / notification suppressed ho to Friday nahi sunega."))
        foot.addView(UiKit.primary(this, "Permission checker kholo") { startActivity(Intent(this, RemotePermissionsActivity::class.java)) })
    }
    private fun edit(title: String, current: String, save: (String) -> Unit) {
        val f = EditText(this).apply { setSingleLine(false); setText(current); setPadding(25, 12, 25, 12) }
        AlertDialog.Builder(this).setTitle(title).setView(f).setNegativeButton("Cancel", null).setPositiveButton("Save") { _, _ -> save(f.text.toString()); render() }.show()
    }
    private fun pinDialog() {
        val f = EditText(this).apply { hint = "6–32 letters/numbers/code word"; inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD; setPadding(25, 12, 25, 12) }
        AlertDialog.Builder(this).setTitle("Secret PIN banao").setMessage("Kam se kam 6 characters. Guessable 123456 mat rakho. Change karoge to remote OFF ho jayega.")
            .setView(f).setNegativeButton("Cancel", null).setPositiveButton("Set PIN") { _, _ ->
                val value = f.text.toString()
                if (!RemoteCore.pinValid(value)) Toast.makeText(this, "6–32 letters/numbers/code word chahiye", Toast.LENGTH_LONG).show()
                else { RemoteState.setPin(this, value); render() }
                f.text?.clear()
            }.show()
    }
    private fun busyDialog() {
        val options = arrayOf("OFF", "30 min ON", "1 hour ON", "2 hours ON", "8 hours ON", "Edit reply text", "Only selected numbers")
        AlertDialog.Builder(this).setTitle("Busy auto-reply · WhatsApp quick-reply chahiye").setItems(options) { _, index ->
            when (index) {
                0 -> { RemoteBusy.set(this, 0); render() }
                in 1..4 -> { RemoteBusy.set(this, listOf(0, 30, 60, 120, 480)[index]); render() }
                5 -> edit("Busy reply text", RemoteBusy.text(this)) { RemoteBusy.setText(this, it) }
                6 -> edit("Selected numbers (blank = all). Name-only WhatsApp chats cannot be verified against list.", RemoteBusy.selected(this)) { RemoteBusy.setSelected(this, it) }
            }
        }.show()
    }
    private fun testDialog() {
        if (!RemoteState.ready(this)) { AlertDialog.Builder(this).setTitle("Test karo").setMessage("Pehle PIN banao. Local test network par kuch nahi bhejta.").setPositiveButton("OK", null).show(); return }
        val panel = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(28, 0, 28, 0) }
        val pin = EditText(this).apply { hint = "PIN (screen par nahi dikhega)"; inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD }
        val command = EditText(this).apply { hint = "Command: battery / location / ring"; setText("battery") }
        panel.addView(pin); panel.addView(command)
        AlertDialog.Builder(this).setTitle("Local command simulation").setMessage("Friday <PIN> battery simulate hoga; koi real WhatsApp/SMS/alarm nahi jayega.")
            .setView(panel).setNegativeButton("Cancel", null).setPositiveButton("Run test") { _, _ ->
                val parts = RemoteCore.parts("Friday ${pin.text} ${command.text}")
                val response = when {
                    parts == null || !RemoteState.verify(this, parts.first) -> "Command ignored: PIN match nahi hui. Remote mein is par koi reply nahi jaata."
                    RemoteCore.parse(parts.second) == RemoteCommand.Battery -> RemoteEngine.status(this)
                    RemoteCore.parse(parts.second) == RemoteCommand.Location -> "🤖 Friday: Location command samajh aa gaya. Real GPS+reply ko dost ke phone se test karo."
                    RemoteCore.parse(parts.second) == RemoteCommand.Ring -> "🤖 Friday: Ring command samajh aa gaya. Simulation mein alarm nahi bajaya."
                    else -> "🤖 Friday: Command accepted. Real action nahi chalaya: ${RemoteCore.parse(parts.second).javaClass.simpleName}."
                }
                pin.text.clear()
                AlertDialog.Builder(this).setTitle("Simulation reply").setMessage(response).setPositiveButton("OK", null).show()
            }.show()
    }
}

class RemotePermissionsActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) { super.onCreate(savedInstanceState); render() }
    override fun onResume() { super.onResume(); render() }
    private fun render() {
        val (root, c, foot) = UiKit.screen(this); setContentView(root); Perms.applyInsets(root)
        c.addView(UiKit.appBar(this, "📡 Permission checker", { finish() }))
        c.addView(UiKit.helper(this, "Phone ON hona chahiye. WhatsApp ke liye internet aur notification, SMS ke liye network signal. Samsung battery saver ke karan replies delay/miss ho sakte hain."))
        fun row(label: String, ok: Boolean, desc: String, action: () -> Unit) = c.addView(UiKit.valueRow(this, if (ok) "✅" else "⚠️", label, desc + if (ok) " · OK" else " · missing", "Allow") { action() })
        row("Notification access", JarvisNotifListener.enabled(this), "WhatsApp messages sunne ke liye") { startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }
        row("Receive SMS", checkSelfPermission(Manifest.permission.RECEIVE_SMS) == PackageManager.PERMISSION_GRANTED, "Offline fallback") { requestPermissions(arrayOf(Manifest.permission.RECEIVE_SMS, Manifest.permission.SEND_SMS), 117) }
        row("Recent missed calls", checkSelfPermission(Manifest.permission.READ_CALL_LOG) == PackageManager.PERMISSION_GRANTED, "Last 5 missed calls command") { requestPermissions(arrayOf(Manifest.permission.READ_CALL_LOG), 121) }
        row("Contacts", checkSelfPermission(Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED, "Contact lookup / name ko SMS") { requestPermissions(arrayOf(Manifest.permission.READ_CONTACTS), 122) }
        row("Show notifications", checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED, "Watch status, ring, scheduled message") { requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 123) }
        row("Send SMS", checkSelfPermission(Manifest.permission.SEND_SMS) == PackageManager.PERMISSION_GRANTED, "Reply fallback; Android 16 sideload par restriction ho sakti hai") { requestPermissions(arrayOf(Manifest.permission.SEND_SMS), 118) }
        row("Precise location", checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED, "Fresh GPS fix") { requestPermissions(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION), 119) }
        row("Allow all the time", checkSelfPermission(Manifest.permission.ACCESS_BACKGROUND_LOCATION) == PackageManager.PERMISSION_GRANTED, "App band/locked ho tab location") {
            // Android 11+: background location granted via app info, not a combined foreground+background prompt.
            startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
        }
        val pm = getSystemService(PowerManager::class.java)
        row("Ignore battery optimization", pm.isIgnoringBatteryOptimizations(packageName), "Samsung background mein band na kare") {
            try { startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName"))) } catch (_: Exception) { startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) }
        }
        val lm = getSystemService(android.location.LocationManager::class.java)
        row("Phone location ON", Compat.locationOn(lm), "GPS ON") { startActivity(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)) }
        c.addView(UiKit.section(this, "Samsung Galaxy M06"))
        c.addView(UiKit.helper(this, "Settings → Battery → Background usage limits → Never sleeping apps → Friday add karo. App info → Permissions → Location → Allow all the time; Precise location ON. App info → Notifications ON. Test dost ke phone se karke dekho."))
        foot.addView(UiKit.primary(this, "Phir check karo") { render() })
    }
}

class RemoteLogActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) { super.onCreate(savedInstanceState); render() }
    private fun render() {
        val (root, c, foot) = UiKit.screen(this); setContentView(root); Perms.applyInsets(root)
        c.addView(UiKit.appBar(this, "📓 Remote log", { finish() }))
        c.addView(UiKit.helper(this, "Last 100 events · PIN aur message text kabhi save nahi hote."))
        val logs = RemoteState.logLines(this)
        if (logs.isEmpty()) c.addView(UiKit.helper(this, "Abhi koi remote command nahi aaya."))
        for (s in logs) { val x = s.split('|', limit = 3); if (x.size == 3) c.addView(UiKit.box(this).apply {
            addView(UiKit.label(this@RemoteLogActivity, x[2])); addView(UiKit.helper(this@RemoteLogActivity, "${DateFormat.format("dd MMM HH:mm", x[0].toLongOrNull() ?: 0)} · ${x[1]}"))
        }) }
        foot.addView(UiKit.secondary(this, "Clear log") { RemoteState.clearLog(this); render() })
    }
}
