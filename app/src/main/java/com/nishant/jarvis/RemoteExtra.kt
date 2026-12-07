package com.nishant.jarvis

import android.Manifest
import android.app.*
import android.content.*
import android.content.pm.PackageManager
import android.hardware.camera2.CameraManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.provider.CallLog
import android.provider.ContactsContract
import android.telephony.SmsManager
import android.text.format.DateFormat
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

sealed class RemoteAction {
    object Calls : RemoteAction()
    data class Notifications(val full: Boolean) : RemoteAction()
    data class Contact(val who: String) : RemoteAction()
    data class Sms(val who: String, val body: String) : RemoteAction()
    data class Torch(val on: Boolean) : RemoteAction()
    data class Alarm(val hour: Int, val minute: Int) : RemoteAction()
    data class Note(val text: String) : RemoteAction()
    data class Volume(val level: Int) : RemoteAction()
    data class Ask(val question: String) : RemoteAction()
    data class Unsupported(val what: String) : RemoteAction()
    object Chat : RemoteAction()
}

object RemoteNatural {
    fun parse(input: String): RemoteAction {
        val text = input.trim(); val s = text.lowercase(Locale.ROOT).replace(Regex("\\s+"), " ")
        if (Regex("(?i)missed calls?|missed call(s)? batao|kitne missed call|kisne call kiya|chhute hue call|chhuti call").containsMatchIn(s)) return RemoteAction.Calls
        if (Regex("(?i)notifications?|kya aaya|kya notification aaya|phone pe kya aaya|unread (chats|messages)").containsMatchIn(s)) return RemoteAction.Notifications(Regex("(?i)\\bfull\\b|poora|pura text").containsMatchIn(s))
        Regex("(?i)^(?:contact|number|number batao|ka number|number of)\\s+(.+?)(?:\\s+ka number)?$").matchEntire(text)?.let { return RemoteAction.Contact(it.groupValues[1].trim()) }
        Regex("(?i)^(.+?)\\s+ka (?:phone )?number (?:bhej|batao|do)$").matchEntire(text)?.let { return RemoteAction.Contact(it.groupValues[1].trim()) }
        Regex("(?is)^(?:sms|text message|message)\\s+(.+?)\\s+(?:ko\\s+)?(?:bhejo|send|likho|ki)[: ]+(.+)$").matchEntire(text)?.let { return RemoteAction.Sms(it.groupValues[1].trim(), it.groupValues[2].trim()) }
        Regex("(?is)^(.*?)\\s+ko sms (?:bhejo|karo|send karo)[: ]+(.+)$").matchEntire(text)?.let { return RemoteAction.Sms(it.groupValues[1].trim(), it.groupValues[2].trim()) }
        Regex("(?i)^(?:pucho|poochho|ask|sawal|question|jarvis se pucho)\\s+(.+)$").matchEntire(text)?.let { return RemoteAction.Ask(it.groupValues[1]) }
        Regex("""(?i)^(?:note|likh lo|yaad rakhna|note karlo|note karo)[: ]+(.+)$""").matchEntire(text)?.let { return RemoteAction.Note(it.groupValues[1].take(300)) }
        Regex("""(?i)^(?:volume|awaz|sound)\s+(\d{1,3})(?:\s*%)?(?:\s*(?:karo|kar do|set karo))?$""").matchEntire(s)?.let {
            val level = it.groupValues[1].toInt(); if (level in 0..100) return RemoteAction.Volume(level)
        }
        if (Regex("(?i)(?:torch|flashlight|flash light)").containsMatchIn(s)) return RemoteAction.Torch(!Regex("(?i)(?:off|band|bujha)").containsMatchIn(s))
        Regex("(?i)^(?:alarm|alarm lagao|subah alarm)\\s+(\\d{1,2})[:.](\\d{2})(?:\\s*(am|pm))?(?:\\s*(?:par|baje))?$").matchEntire(s)?.let {
            var h = it.groupValues[1].toInt(); val m = it.groupValues[2].toInt(); val ap = it.groupValues[3]
            if (ap == "pm" && h < 12) h += 12; if (ap == "am" && h == 12) h = 0
            if (h in 0..23 && m in 0..59) return RemoteAction.Alarm(h, m)
        }
        Regex("""(?i)^(?:alarm|alarm lagao|alarm set karo)\s+(\d{1,2})(?:\s*baje)(?:\s*(subah|shaam|raat))?$""").matchEntire(s)?.let {
            var h = it.groupValues[1].toInt(); val part = it.groupValues[2]
            if ((part == "shaam" || part == "raat") && h < 12) h += 12
            if (part == "subah" && h == 12) h = 0
            if (h in 0..23) return RemoteAction.Alarm(h, 0)
        }
        if (Regex("(?i)(?:wifi|wi-fi|mobile data|bluetooth|dnd|silent|volume|music|gaana|song)").containsMatchIn(s)) return RemoteAction.Unsupported("Phone settings/music ko Android background mein reliably change nahi kar sakta. App kholkar karo; Wi-Fi/data status ke liye 'status' bhejo.")
        return RemoteAction.Chat
    }
}

/** Authentication sessions are per exact WhatsApp conversation key / SMS number. Shared friend phones are risky: 15-min auto-expiry. */
object RemoteSession {
    private fun p(c: Context) = c.getSharedPreferences("remote_sessions", Context.MODE_PRIVATE)
    private fun key(sender: String) = java.security.MessageDigest.getInstance("SHA-256").digest(sender.toByteArray()).joinToString("") { "%02x".format(it) }
    fun active(c: Context, sender: String) = p(c).getLong("s:${key(sender)}", 0L) > System.currentTimeMillis() && RemoteState.on(c)
    fun open(c: Context, sender: String) {
        val k = key(sender)
        val e = p(c).edit()
        if (p(c).getLong("s:$k", 0L) <= System.currentTimeMillis()) { e.remove("pending:$k").remove("hist:$k"); clearPersonaHistories(e, sender); RemoteCreation.clear(c, sender) }
        e.putLong("s:$k", System.currentTimeMillis() + 15 * 60_000L).apply()
    }
    private fun clearPersonaHistories(e: android.content.SharedPreferences.Editor, sender: String) {
        listOf(Persona.JARVIS, Persona.FRIDAY, Persona.EDITH).forEach { e.remove("hist:${key("$sender:$it")}") }
    }
    fun close(c: Context, sender: String) { val e = p(c).edit().remove("s:${key(sender)}").remove("hist:${key(sender)}").remove("pending:${key(sender)}"); clearPersonaHistories(e, sender); e.apply(); RemoteCreation.clear(c, sender) }
    fun setNamedPersona(c: Context, sender: String, who: String) { if (active(c, sender)) RemoteCreation.setPersona(c, sender, who) }
    fun history(c: Context, sender: String): List<ConvoMemory.Turn> = try {
        val arr = JSONArray(p(c).getString("hist:${key(sender)}", "[]")); (0 until arr.length()).mapNotNull {
            val x = arr.optJSONObject(it) ?: return@mapNotNull null
            ConvoMemory.Turn(x.optString("q"), x.optString("a"), x.optLong("time"))
        }.takeLast(10)
    } catch (_: Exception) { emptyList() }
    fun append(c: Context, sender: String, q: String, a: String) {
        val a1 = JSONArray(); (history(c, sender) + ConvoMemory.Turn(q.take(350), a.take(700), System.currentTimeMillis())).takeLast(10).forEach {
            a1.put(JSONObject().put("q", it.user).put("a", it.model).put("time", it.time))
        }
        p(c).edit().putString("hist:${key(sender)}", a1.toString()).apply()
    }
    fun pending(c: Context, sender: String) = p(c).getString("pending:${key(sender)}", "") ?: ""
    fun setPending(c: Context, sender: String, data: String) { p(c).edit().putString("pending:${key(sender)}", data).apply() }
}

object RemoteMore {
    // AI/network waits must not hold up a later location/ring command on the command executor.
    private val ai = java.util.concurrent.Executors.newSingleThreadExecutor()
    fun run(c: Context, src: RemoteEngine.Source, text: String) {
        val sender = "${src.channel}:${src.sender}"
        if (!RemoteSession.active(c, sender)) return
        val route = RemotePersona.route(text)
        if (route.persona != null) RemoteSession.setNamedPersona(c, sender, route.persona)
        val words = route.words
        val who = RemoteCreation.persona(c, sender)
        val s = words.lowercase(Locale.ROOT)
        if (s == "aur" || s == "continue" || s == "aage") { RemoteCreation.continued(c, src); return }
        // v1.19: trip planner (incl. the answer to its one question) and live crypto/currency rates
        val pendingTrip = RemoteSession.pending(c, sender)
        if (RemoteTrip.isTripFollowUp(pendingTrip) && !MarketRates.query(words) && !CricbuzzLive.query(words) && s !in listOf("bye", "band", "stop chat", "session band", "logout", "help")) {
            ai.execute { RemoteTrip.followUp(c, src, who, pendingTrip, words) }; return }
        if (MarketRates.query(words)) { ai.execute { RemoteTrip.rates(c, src, who, words) }; return }
        if (CommandParser.isTrip(words)) { ai.execute { RemoteTrip.start(c, src, who, words) }; return }
        val creation = CreateIntent.classify(words)
        if (creation.kind != CreateIntent.Kind.NONE) { ai.execute { RemoteCreation.create(c, src, who, creation) }; return }
        if (CricbuzzLive.query(words)) { ai.execute {
            val found = try { CricbuzzLive.liveText(words) } catch (_: Exception) { null }   // v1.28 embedded-JSON reader + fallbacks
            if (!RemoteSession.active(c, sender)) return@execute
            if (found != null) RemoteEngine.send(c, src, RemotePersona.prefix(who) + found) else RemoteEngine.send(c, src, RemotePersona.prefix(who) + "Live score abhi kisi source se nahi mila — andaza nahi lagaunga.")
        }; return }
        if (s in listOf("bye", "band", "stop chat", "session band", "logout")) {
            RemoteSession.close(c, sender); RemoteEngine.send(c, src, "🤖 Friday: Session band. Agli baar PIN lagega."); return
        }
        if (s in listOf("haan", "yes", "confirm", "kar do")) {
            val pending = RemoteSession.pending(c, sender)
            RemoteSession.setPending(c, sender, "")
            if (pending.startsWith("sms|")) {
                val fields = pending.split('|', limit = 3)
                if (fields.size == 3 && RemoteSession.active(c, sender)) sendSms(c, src, fields[1], fields[2])
                else RemoteEngine.send(c, src, "🤖 Friday: Request expire ho gayi, dobara bhejo.")
            } else if (pending.startsWith("torch|")) {
                val on = pending.substringAfter('|') == "on"
                try { ActionLog.add(ActionLog.Entry(System.currentTimeMillis(), ActionSource.REMOTE, "🔦 Torch " + if (on) "ON" else "OFF", "remote")) } catch (_: Throwable) {}
                val result = try { val cm = c.getSystemService(CameraManager::class.java); val id = cm.cameraIdList.firstOrNull { cm.getCameraCharacteristics(it).get(android.hardware.camera2.CameraCharacteristics.FLASH_INFO_AVAILABLE) == true }; if (id != null) { cm.setTorchMode(id, on); "Torch ${if (on) "ON" else "OFF"}." } else "Torch nahi mila." } catch (_: Exception) { "Torch change nahi ho saka." }
                RemoteEngine.send(c, src, "🤖 Friday: $result")
            } else if (pending.startsWith("note|")) {
                val note = pending.substringAfter('|').take(300)
                val file = java.io.File(c.filesDir, "remote_notes.txt")
                try { file.appendText("${java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.ROOT).format(java.util.Date())}: $note\n"); RemoteEngine.send(c, src, "🤖 Friday: Note save kiya.") }
                catch (_: Exception) { RemoteEngine.send(c, src, "🤖 Friday: Note save nahi ho saka.") }
            } else if (pending.startsWith("volume|")) {
                val level = pending.substringAfter('|').toIntOrNull()
                if (level != null) try { val am = c.getSystemService(android.media.AudioManager::class.java); val max = am.getStreamMaxVolume(android.media.AudioManager.STREAM_MUSIC)
                    am.setStreamVolume(android.media.AudioManager.STREAM_MUSIC, max * level / 100, 0); RemoteEngine.send(c, src, "🤖 Friday: Media volume $level% kiya.") }
                    catch (_: Exception) { RemoteEngine.send(c, src, "🤖 Friday: Volume change allowed nahi hua.") }
            } else if (pending.startsWith("alarm|")) {
                val parts = pending.split('|'); val h = parts.getOrNull(1)?.toIntOrNull(); val m = parts.getOrNull(2)?.toIntOrNull()
                if (h != null && m != null) try {
                    RemoteAlarm.schedule(c, h, m)
                    RemoteEngine.send(c, src, "🤖 Friday: Agla ${"%02d:%02d".format(h,m)} alarm set hai.")
                } catch (_: Exception) { RemoteEngine.send(c, src, "🤖 Friday: Alarm set nahi ho saka.") }
            } else RemoteEngine.send(c, src, "🤖 Friday: Confirm karne ke liye koi pending request nahi.")
            return
        }
        if (s in listOf("nahi", "no", "cancel")) { RemoteSession.setPending(c, sender, ""); RemoteEngine.send(c, src, "🤖 Friday: Cancelled."); return }
        when (val a = RemoteNatural.parse(words)) {
            RemoteAction.Calls -> {
                if (c.checkSelfPermission(Manifest.permission.READ_CALL_LOG) != PackageManager.PERMISSION_GRANTED) { RemoteEngine.send(c, src, "🤖 Friday: Call log permission chahiye; Remote permissions screen kholo."); return }
                val out = ArrayList<String>()
                try { c.contentResolver.query(CallLog.Calls.CONTENT_URI, arrayOf(CallLog.Calls.NUMBER, CallLog.Calls.CACHED_NAME, CallLog.Calls.DATE), "${CallLog.Calls.TYPE}=?", arrayOf(CallLog.Calls.MISSED_TYPE.toString()), "${CallLog.Calls.DATE} DESC")?.use { cr ->
                    while (cr.moveToNext() && out.size < 5) out.add("${cr.getString(1)?.takeIf { it.isNotBlank() } ?: cr.getString(0)} ${DateFormat.format("dd MMM HH:mm", cr.getLong(2))}")
                } } catch (_: Exception) {}
                RemoteEngine.send(c, src, "🤖 Friday: Missed calls: ${out.joinToString("; ").ifBlank { "koi nahi / permission nahi" }}")
            }
            is RemoteAction.Notifications -> {
                val ns = JarvisNotifListener.recent().filter { it.pkg != c.packageName }.take(10)
                val lines = ns.map { "${it.app}: ${it.title.take(35)}${if (a.full) " — ${it.text.take(75)}" else ""}" }
                RemoteEngine.send(c, src, "🤖 Friday: ${lines.joinToString("; ").ifBlank { "recent notifications nahi dikh rahi" }}")
            }
            is RemoteAction.Contact -> {
                val number = lookup(c, a.who)
                RemoteEngine.send(c, src, "🤖 Friday: ${if (number == null) "${a.who.take(35)} ka number nahi mila / contacts permission chahiye." else "${a.who.take(35)}: $number"}")
            }
            is RemoteAction.Sms -> {
                val number = RemoteCore.normalizedNumber(a.who) ?: lookup(c, a.who)
                if (number == null) RemoteEngine.send(c, src, "🤖 Friday: '${a.who.take(35)}' ka verified contact/number nahi mila.")
                else { RemoteSession.setPending(c, sender, "sms|$number|${a.body.take(400).replace('|', ' ')}")
                    RemoteEngine.send(c, src, "🤖 Friday: SMS $number ko '${a.body.take(80)}' bhejun? 'haan' ya 'nahi' (15 min session).") }
            }
            is RemoteAction.Torch -> { RemoteSession.setPending(c, sender, "torch|${if (a.on) "on" else "off"}"); RemoteEngine.send(c, src, "🤖 Friday: Torch ${if (a.on) "ON" else "OFF"} karun? 'haan' likho.") }
            is RemoteAction.Note -> { RemoteSession.setPending(c, sender, "note|${a.text.replace('|',' ')}"); RemoteEngine.send(c, src, "🤖 Friday: Note '${a.text.take(90)}' save karun? 'haan' likho.") }
            is RemoteAction.Volume -> { RemoteSession.setPending(c, sender, "volume|${a.level}"); RemoteEngine.send(c, src, "🤖 Friday: Media volume ${a.level}% karun? 'haan' likho.") }
            is RemoteAction.Alarm -> { RemoteSession.setPending(c, sender, "alarm|${a.hour}|${a.minute}"); RemoteEngine.send(c, src, "🤖 Friday: ${a.hour}:${"%02d".format(a.minute)} alarm set karun? 'haan' likho. Android confirm karna pad sakta hai.") }
            is RemoteAction.Unsupported -> RemoteEngine.send(c, src, "🤖 Friday: ${a.what}")
            is RemoteAction.Ask -> ai.execute { ask(c, src, a.question, who) }
            RemoteAction.Chat -> {
                val q = words.trim()
                ai.execute {
                    if (RemoteIntentFallback.isQuestion(q)) ask(c, src, q, who)
                    else {
                        val detected = RemoteIntentFallback.detect(q)
                        if (!RemoteSession.active(c, sender)) return@execute
                        if (detected != null) RemoteEngine.dispatch(c, src, detected)
                        else RemoteEngine.send(c, src, "🤖 Friday: Kaunsa phone kaam chahiye? location/ring/battery/missed calls/notifications bolo; sawaal ho to 'pucho ...' likho.")
                    }
                }
            }
        }
    }
    private fun lookup(c: Context, name: String): String? {
        if (c.checkSelfPermission(Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) return null
        val query = name.replace(Regex("[%_]"), "").take(50)
        var found: String? = null
        try { c.contentResolver.query(ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
            arrayOf(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME, ContactsContract.CommonDataKinds.Phone.NUMBER),
            "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME} LIKE ?", arrayOf("%$query%"), null)?.use { cr ->
            val matches = mutableListOf<String>(); while (cr.moveToNext() && matches.size < 3) matches.add(cr.getString(1))
            // Ambiguous contact lookup MUST NOT send SMS to the first match.
            if (matches.size == 1) found = RemoteCore.normalizedNumber(matches[0])
        } } catch (_: Exception) {}
        return found
    }
    private fun sendSms(c: Context, src: RemoteEngine.Source, number: String, body: String) {
        if (c.checkSelfPermission(Manifest.permission.SEND_SMS) != PackageManager.PERMISSION_GRANTED) { RemoteEngine.send(c, src, "🤖 Friday: SEND_SMS permission nahi; SMS nahi gaya."); return }
        try {
            val m = if (Build.VERSION.SDK_INT >= 31) c.getSystemService(SmsManager::class.java) else @Suppress("DEPRECATION") SmsManager.getDefault()
            val segments = m.divideMessage(body)
            if (segments.size > 1) m.sendMultipartTextMessage(number, null, segments, null, null) else m.sendTextMessage(number, null, body, null, null)
            RemoteState.log(c, src.sender, "Outgoing SMS submitted to network")
            RemoteEngine.send(c, src, "🤖 Friday: SMS $number ko network par diya; delivery confirm nahi hui.")
        } catch (_: Exception) { RemoteEngine.send(c, src, "🤖 Friday: SMS bhejna fail hua; Android restrictions/permission check karo.") }
    }
    private fun ask(c: Context, src: RemoteEngine.Source, question: String, who: String) {
        val sender = "${src.channel}:${src.sender}"
        fun lookup(): LiveInfo.Snippet? = try { if (LiveInfo.isLookup(question)) LiveInfo.lookup(question, LiveInfo.Fetch { Net.get(it) }) else null } catch (_: Exception) { null }
        val answer = Calc.answer(question) ?: try {
            val live = LiveInfo.needsLive(question)
            if (Prefs.apiKey.isBlank()) lookup()?.let { LiveInfo.direct(it) } ?: "Gemini key nahi hai; app Settings mein free key daalo."
            else {
                val memory = BrainEngine.memory.promptBlock().take(700)
                val extra = "You are ${who.uppercase(Locale.ROOT)} chatting securely via remote WhatsApp/SMS. ${Persona.promptLineFor(who, Masti.enabled(who))} Hinglish, under 650 chars. Do not execute actions; only answer the question. Context about Nishant: $memory"
                val history = RemoteSession.history(c, "$sender:$who")
                try { Gemini.chat(question, extra, history, live, BrainEngine.meter).text }
                catch (e: NetError) {
                    if (live && e.code == Gemini.NO_GROUNDING) {
                        val sn = lookup()
                        if (sn != null) try { Gemini.chat(question, extra + "\n" + LiveInfo.promptBlock(sn), history, false, BrainEngine.meter).text }
                            catch (_: Exception) { LiveInfo.direct(sn) }
                        else "Live info verify nahi ho paayi; guess nahi karunga."
                    } else if (e.code == 429) lookup()?.let { LiveInfo.direct(it, "Gemini quota khatam hai, par") } ?: "Aaj Gemini quota khatam; baad mein try karo."
                    else "Abhi AI jawab nahi mila."
                }
            }
        } catch (_: Exception) { "Abhi jawab nahi mila; network check karo." }
        if (!RemoteSession.active(c, sender)) return
        RemoteSession.append(c, "$sender:$who", question, answer)
        RemoteEngine.send(c, src, RemotePersona.prefix(who) + "${answer.take(680)}" + if (answer.length > 680) "… aur batao" else "")
    }
}

/** AI is only a *classifier* for ambiguous action phrasing; it cannot nominate SMS recipients, settings writes, unlock or payments. */
object RemoteIntentFallback {
    @Volatile var classifier: (String) -> String = { text ->
        if (Prefs.apiKey.isBlank()) "UNKNOWN" else try {
            Gemini.chat(text,
                "REMOTE INTENT CLASSIFIER. Reply EXACTLY one word: LOCATION, RING, BATTERY, LOST, MISSED_CALLS, NOTIFICATIONS, HELP, UNKNOWN. " +
                "Only phone-finding, ringtone, battery, missed calls, notifications, lost-mode and help. No other actions. If uncertain say UNKNOWN. Do not execute. No explanations.",
                emptyList(), false, BrainEngine.meter).text.trim().uppercase(Locale.ROOT)
        } catch (_: Exception) { "UNKNOWN" }
    }
    fun isQuestion(q: String): Boolean = Regex("""(?i)^\s*(?:what|why|how|who|when|where|which|kya|kyun|kaise|kaun|explain|samjhao|aur batao|tell me|pucho|poochho)\b""").containsMatchIn(q) || q.trim().endsWith('?')
    fun detect(text: String): RemoteCommand? {
        if (text.length > 250) return null
        val result = classifier(text).trim().removePrefix("```").removeSuffix("```").trim().uppercase(Locale.ROOT)
        val hasPhone = Regex("""(?i)\b(?:phone|mobile|device|mera|meri|apna|apni|my|फ़ोन)\b""").containsMatchIn(text)
        return when (result) {
            "LOCATION" -> RemoteCommand.Location
            "BATTERY" -> RemoteCommand.Battery
            "RING" -> if (hasPhone) RemoteCommand.Ring else null
            "LOST" -> if (hasPhone) RemoteCommand.Lost else null
            "MISSED_CALLS" -> RemoteCommand.MissedCalls
            "NOTIFICATIONS" -> RemoteCommand.Notifications
            "HELP" -> RemoteCommand.Help
            else -> null
        }
    }
}
