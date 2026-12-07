package com.nishant.jarvis

/**
 * v1.20 audit: one place that understands Gemini REST errors and says them in plain Hinglish.
 * Real 429 body (free tier, per-day): "...Generate content requests per day limit exceeded on Free Tier..." with
 * quotaId GenerateRequestsPerDayPerProjectPerModel-FreeTier. Per-minute 429s ("PerMinute") clear in ~1 min and must not be
 * shown as "aaj ka quota khatam". An invalid key comes back as 400 INVALID_ARGUMENT "API key not valid" (not 401).
 */
object GeminiErr {
    const val KEY_HELP = "Settings › Gemini API key mein daalo (free key: aistudio.google.com/apikey)"

    fun isPerDay(msg: String?): Boolean { val m = msg ?: return false; return m.contains("per day", true) || m.contains("PerDay", true) }
    fun isPerMinute(msg: String?): Boolean { val m = msg ?: return false; return !isPerDay(m) && (m.contains("per minute", true) || m.contains("PerMinute", true)) }
    fun isBadKey(code: Int, msg: String?): Boolean { val m = msg ?: ""
        return code == 401 || (code == 400 && (m.contains("API key not valid", true) || m.contains("API_KEY_INVALID", true) || m.contains("API key expired", true))) ||
            (code == 403 && (m.contains("API key", true) || m.contains("PERMISSION_DENIED", true) || m.contains("unregistered callers", true))) }

    /** Turn a raw HTTP error into a NetError; Gemini bad-key 400/403 become 401 so every caller's "bad key" branch fires. */
    fun classify(code: Int, body: String, url: String = ""): NetError =
        if (url.contains("generativelanguage.googleapis.com") && code != 401 && isBadKey(code, body)) NetError(401, body) else NetError(code, body)

    /** Short Hinglish line for any NetError from a Gemini path. */
    fun hinglish(e: NetError, reset: String? = null): String = when {
        e.code == -1 -> "Gemini key abhi nahi daali hai. $KEY_HELP."
        e.code == 401 || e.code == 403 -> "Gemini key galat ya band lag rahi hai. $KEY_HELP, dobara paste karo."
        e.code == 429 && isPerMinute(e.message) -> "Gemini abhi busy hai (1 minute ki limit). 1 minute ruk ke dobara try karo."
        e.code == 429 -> "Aaj ka free Gemini quota khatam ho gaya." + (reset?.let { " Reset $it ke aas paas." } ?: " Kal phir chalega.")
        e.code == 404 -> "Ye Gemini model ab available nahi hai. Settings › AI model mein \"auto\" chuno."
        e.code >= 500 -> "Gemini server abhi down/busy hai (${e.code}). Thodi der baad try karo."
        e.code == 0 -> "Internet slow ya band hai, Gemini tak nahi pahunch paya."
        else -> "Gemini se jawab nahi aaya (${e.code}). Thodi der baad try karo."
    }
}

/** v1.20: Android 13+ wants an explicit exported flag on runtime receivers (lint UnspecifiedRegisterReceiverFlag). */
object Rx {
    fun register(c: android.content.Context, r: android.content.BroadcastReceiver?, f: android.content.IntentFilter): android.content.Intent? =
        if (android.os.Build.VERSION.SDK_INT >= 33) c.registerReceiver(r, f, android.content.Context.RECEIVER_NOT_EXPORTED)
        else @Suppress("UnspecifiedRegisterReceiverFlag") c.registerReceiver(r, f)
}

/** v1.20 compat helpers for lint NewApi errors (minSdk 26) and exact alarms (Android 12+). */
object Compat {
    fun locationOn(lm: android.location.LocationManager?): Boolean = try {
        if (lm == null) false
        else if (android.os.Build.VERSION.SDK_INT >= 28) lm.isLocationEnabled
        else @Suppress("DEPRECATION") (lm.isProviderEnabled(android.location.LocationManager.GPS_PROVIDER) || lm.isProviderEnabled(android.location.LocationManager.NETWORK_PROVIDER))
    } catch (_: Exception) { false }

    fun canExact(c: android.content.Context): Boolean = android.os.Build.VERSION.SDK_INT < 31 ||
        try { c.getSystemService(android.app.AlarmManager::class.java).canScheduleExactAlarms() } catch (_: Exception) { false }

    /**
     * setAlarmClock throws SecurityException on Android 12+ unless exact alarms are allowed (USE_EXACT_ALARM is now declared,
     * which Android 13+ grants at install; Android 12 needs SCHEDULE_EXACT_ALARM). If still not allowed, fall back to an
     * inexact while-idle alarm (may be a few minutes late) instead of crashing. Returns true when the alarm is exact.
     */
    fun alarmClock(c: android.content.Context, at: Long, show: android.app.PendingIntent, fire: android.app.PendingIntent): Boolean {
        val am = c.getSystemService(android.app.AlarmManager::class.java)
        return try {
            if (canExact(c)) { am.setAlarmClock(android.app.AlarmManager.AlarmClockInfo(at, show), fire); true }
            else { am.setAndAllowWhileIdle(android.app.AlarmManager.RTC_WAKEUP, at, fire); false }
        } catch (_: SecurityException) { am.setAndAllowWhileIdle(android.app.AlarmManager.RTC_WAKEUP, at, fire); false }
    }
}
