package com.nishant.jarvis

import android.app.Notification
import android.content.Context
import android.service.notification.StatusBarNotification

/** Explicit, on-device opt-in. Never answer a message that looks like a PIN command or an active remote chat. */
object RemoteBusy {
    private fun p(c: Context) = c.getSharedPreferences("jarvis_busy_reply", Context.MODE_PRIVATE)
    fun on(c: Context) = System.currentTimeMillis() < p(c).getLong("until", 0L)
    fun until(c: Context) = p(c).getLong("until", 0L)
    fun set(c: Context, minutes: Int) { p(c).edit().putLong("until", if (minutes > 0) System.currentTimeMillis() + minutes.coerceAtMost(480) * 60_000L else 0L).apply() }
    fun text(c: Context) = p(c).getString("text", "Main busy hoon, baad mein reply karunga.")!!.take(140)
    fun setText(c: Context, s: String) { p(c).edit().putString("text", s.take(140)).apply() }
    fun receive(c: Context, sbn: StatusBarNotification, title: String, text: String) {
        if (!on(c) || text.startsWith("🤖 Friday:") || RemoteCore.looksLikeCommand(text) || RemoteSession.active(c, "whatsapp:${sbn.key}") ||
            sbn.notification.extras.getBoolean(Notification.EXTRA_IS_GROUP_CONVERSATION, false)) return
        val reply = RemoteWhatsApp.quickReply(sbn.notification) ?: return
        val number = RemoteWhatsApp.number(sbn.notification)
        val allowed = p(c).getString("selected", "")!!.trim()
        if (allowed.isNotBlank() && (number == null || allowed.split(',').none { it.filter(Char::isDigit) == number.filter(Char::isDigit) })) return
        val key = "sent:${sbn.key.hashCode()}"
        val last = p(c).getLong(key, 0)
        if (System.currentTimeMillis() - last < 2 * 60 * 60_000L) return
        if (RemoteWhatsApp.send(reply, text(c))) {
            p(c).edit().putLong(key, System.currentTimeMillis()).apply()
            RemoteState.log(c, title, "Busy auto-reply sent")
        }
    }
    fun selected(c: Context) = p(c).getString("selected", "") ?: ""
    fun setSelected(c: Context, s: String) { p(c).edit().putString("selected", s.split(Regex("[,;\\n]+" )).mapNotNull { RemoteCore.normalizedNumber(it) }.distinct().joinToString(",")).apply() }
}
