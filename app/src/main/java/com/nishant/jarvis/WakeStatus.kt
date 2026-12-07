package com.nishant.jarvis

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.speech.SpeechRecognizer

/** v1.5: the Settings "Wake word test" card: what is (not) working, each with a fix-it action. */
object WakeStatus {
    enum class Fix { NONE, MIC, START, OVERLAY, BATTERY, A11Y, RECOGNIZER, NOTIFS, RETRY }
    data class Line(val ok: Boolean, val text: String, val fix: Fix = Fix.NONE, val fixLabel: String = "")

    data class Inputs(
        val micPerm: Boolean, val wakeOn: Boolean, val serviceRunning: Boolean, val recognizerAvailable: Boolean,
        val micBlocked: Boolean, val overlayPerm: Boolean, val batteryExempt: Boolean, val a11yOn: Boolean,
        val notifsOk: Boolean, val bgStartBlocked: Boolean, val loopAliveMs: Long, val lastHeard: String, val lastWake: String
    )

    /** Pure. */
    fun lines(i: Inputs): List<Line> {
        val out = ArrayList<Line>()
        out += if (!i.micPerm) Line(false, "✗ Mic permission missing", Fix.MIC, "Mic allow karo")
            else Line(true, "✓ Mic permission")
        out += when {
            !i.wakeOn || !i.serviceRunning -> Line(false, if (i.bgStartBlocked) "✗ Wake word band (Android ne background mein rok diya)" else "✗ Wake word service band hai", Fix.START, "Start karo")
            i.micBlocked -> Line(false, "✗ Mic kisi aur app ke paas hai (call / recorder / \"Hey Google\")", Fix.RETRY, "Dobara try")
            i.loopAliveMs in 0..30_000 -> Line(true, "✓ Listening — bolo \"Friday\" (Hey Friday)")
            else -> Line(false, "✗ Listening loop ruka hua hai", Fix.RETRY, "Restart")
        }
        if (!i.recognizerAvailable) out += Line(false, "✗ Speech recognizer nahi mila (Google app chahiye)", Fix.RECOGNIZER, "Voice input settings")
        out += if (!i.overlayPerm) Line(false, "✗ Face ke liye \"Display over other apps\" off hai", Fix.OVERLAY, "Allow karo")
            else Line(true, "✓ Display over other apps (face har screen pe aayega)")
        out += if (!i.batteryExempt) Line(false, "✗ Battery restricted — Samsung wake word band kar dega", Fix.BATTERY, "Unrestricted karo")
            else Line(true, "✓ Battery: unrestricted")
        out += if (!i.a11yOn) Line(false, "✗ Screen control: OFF (WhatsApp auto-send, YouTube tap)", Fix.A11Y, "On karo")
            else Line(true, "✓ Screen control: ON")
        if (!i.notifsOk) out += Line(false, "✗ Notifications off (service notification nahi dikhega)", Fix.NOTIFS, "Allow karo")
        if (i.lastWake.isNotBlank()) out += Line(true, "Last wake: ${i.lastWake}")
        if (i.lastHeard.isNotBlank()) out += Line(true, "Last heard: \"${i.lastHeard.take(40)}\"")
        return out
    }

    fun collect(ctx: Context): Inputs {
        val now = System.currentTimeMillis()
        val loopAlive = when {
            WakeWord.lastReadyAt > 0 -> now - WakeWord.lastReadyAt
            WakeWord.loopStartedAt > 0 -> now - WakeWord.loopStartedAt
            else -> -1L
        }
        val w = WakeWord.lastWake
        return Inputs(
            micPerm = ctx.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED,
            wakeOn = Prefs.wakeWord,
            serviceRunning = JarvisService.running,
            recognizerAvailable = try { SpeechRecognizer.isRecognitionAvailable(ctx) } catch (_: Exception) { true },
            micBlocked = WakeWord.micBlocked(now),
            overlayPerm = BottomFace.canOverlay(ctx),
            batteryExempt = Perms.batteryExempt(ctx),
            a11yOn = JarvisAccessibilityService.instance != null || Perms.a11yEnabled(ctx),
            notifsOk = Build.VERSION.SDK_INT < 33 || ctx.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED,
            bgStartBlocked = WakeWord.foregroundBlockedAt > 0 && now - WakeWord.foregroundBlockedAt < 6 * 3600_000L,
            loopAliveMs = loopAlive,
            lastHeard = WakeWord.lastHeard,
            lastWake = if (w != null) "Friday ("  + ((now - WakeWord.lastWakeAt) / 1000) + " s ago)" else ""
        )
    }

    const val SAMSUNG_BATTERY_STEPS = "Samsung (One UI) steps:\n1) Settings → Apps → Friday → Battery → Unrestricted\n" +
        "2) Settings → Battery → Background usage limits → Never sleeping apps → + → Friday\n" +
        "3) Recent apps mein Friday ke icon pe tap → \"Lock this app\" (swipe se band nahi hoga)"
    const val A11Y_STEPS = "Screen control ON karne ke steps:\n1) Settings → Apps → Friday → ⋮ (upar right) → Allow restricted settings\n" +
        "2) Settings → Accessibility → Installed apps → Friday Screen Control → ON"
}
