package com.nishant.jarvis

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.net.Uri
import android.provider.Settings

/** v1.5: one-time prompts so the wake word can show the bottom face over other apps and survive One UI. */
object WakePrompts {
    fun maybeAsk(a: Activity) {
        if (!Prefs.onboarded || !Prefs.wakeWord) return
        try {
            if (!BottomFace.canOverlay(a) && !Prefs.overlayAsked) {
                Prefs.overlayAsked = true
                AlertDialog.Builder(a).setTitle("Face har screen pe")
                    .setMessage("\"Friday\" bolte hi kisi bhi app ke upar neeche face aaye, iske liye \"Display over other apps\" ON karo.")
                    .setPositiveButton("ON karo") { _, _ -> a.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + a.packageName))) }
                    .setNegativeButton("Baad mein", null).show()
                return
            }
            if (!Perms.batteryExempt(a) && !Prefs.batteryAsked) {
                Prefs.batteryAsked = true
                AlertDialog.Builder(a).setTitle("Wake word hamesha on")
                    .setMessage("Samsung background apps so deta hai, phir \"Friday\" nahi sunegi.\n\n" + WakeStatus.SAMSUNG_BATTERY_STEPS)
                    .setPositiveButton("Unrestricted karo") { _, _ ->
                        @Suppress("BatteryLife")
                        try { a.startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:" + a.packageName))) } catch (_: Exception) { a.startActivity(Perms.appDetails(a)) }
                    }
                    .setNegativeButton("Baad mein", null).show()
            }
        } catch (_: Exception) {}
    }
}
