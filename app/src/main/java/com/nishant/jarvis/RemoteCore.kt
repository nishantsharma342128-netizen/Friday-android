package com.nishant.jarvis

import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec
import java.util.Locale

/** No PIN, even an authenticated one, is ever included in a log entry or reply. */
sealed class RemoteCommand {
    object Location : RemoteCommand()
    data class Track(val minutes: Int) : RemoteCommand()
    object Ring : RemoteCommand()
    object Battery : RemoteCommand()
    object Lost : RemoteCommand()
    object Help : RemoteCommand()
    object MissedCalls : RemoteCommand()
    object Notifications : RemoteCommand()
    object Unknown : RemoteCommand()
}

object RemoteCore {
    private val prefix = Regex("(?is)^\\s*(?:karen|jarvis)\\s+([^\\s]+)\\s+(.+?)\\s*$")
    fun parts(input: String): Pair<String, String>? = prefix.matchEntire(input.take(400))?.let { it.groupValues[1] to it.groupValues[2] }
    fun looksLikeCommand(input: String): Boolean = Regex("(?is)^\\s*jarvis(?:\\s|$)").containsMatchIn(input)
    fun parse(text: String): RemoteCommand {
        val s = text.trim().lowercase(Locale.ROOT).replace(Regex("[?!.,]+$"), "").replace(Regex("\\s+"), " ")
        Regex("^(?:track|tracking|location track|track karo)\\s+(\\d{1,2})(?:\\s*(?:min|minutes?|minute))?$", RegexOption.IGNORE_CASE).matchEntire(s)?.let {
            val n = it.groupValues[1].toInt(); return if (n in 2..30) RemoteCommand.Track(n) else RemoteCommand.Unknown
        }
        // Natural Hinglish variants map locally before any AI; uncertain requests never execute a phone action.
        if (Regex("""(?i)\b(?:location|loc|gps|लोकेशन)\b""").containsMatchIn(s) && Regex("""(?i)\b(?:bhej|bhejo|bata|share|send|dikha|kahan|kaha|where|do)\b""").containsMatchIn(s)) return RemoteCommand.Location
        if (Regex("""(?i)\b(?:baja|bajao|bajado|ring|dhoond|dhund|find)\b""").containsMatchIn(s) && Regex("""(?i)\b(?:phone|mobile|mera|apna|my|फ़ोन)\b""").containsMatchIn(s)) return RemoteCommand.Ring
        if (Regex("""(?i)\b(?:battery|बैटरी|charge|charging|status)\b""").containsMatchIn(s) && s.length < 85) return RemoteCommand.Battery
        if (Regex("""(?i)\b(?:lost mode|phone kho gaya|mobile kho gaya|phone gum gaya)\b""").containsMatchIn(s)) return RemoteCommand.Lost
        return when (s) {
            "location", "location bhej", "location bhejo", "meri location bhej", "meri location bhejo", "apni location bhej", "apni location bhejo", "where is my phone", "phone kahan hai", "phone kaha hai", "लोकेशन भेजो" -> RemoteCommand.Location
            "ring", "phone bajao", "phone baja do", "phone bajado", "bajao", "find my phone", "फ़ोन बजाओ" -> RemoteCommand.Ring
            "battery", "battery kitni hai", "status", "phone status", "battery batao", "बैटरी" -> RemoteCommand.Battery
            "lost mode", "lost", "phone kho gaya", "phone kho gya", "khoya mode", "लॉस्ट मोड" -> RemoteCommand.Lost
            "help", "madad", "commands", "मदद" -> RemoteCommand.Help
            else -> RemoteCommand.Unknown
        }
    }
    fun pinValid(pin: String): Boolean = pin.length in 6..32 && pin.matches(Regex("[A-Za-z0-9@#_-]+")) && pin.any { it.isDigit() || it.isUpperCase() || it.isLowerCase() }
    fun newSalt(): ByteArray = ByteArray(16).also { SecureRandom().nextBytes(it) }
    fun derive(pin: CharArray, salt: ByteArray): ByteArray {
        val spec = PBEKeySpec(pin, salt, 120_000, 256)
        return try { SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded } finally { spec.clearPassword() }
    }
    fun verify(pin: String, salt: ByteArray, hash: ByteArray): Boolean = MessageDigest.isEqual(derive(pin.toCharArray(), salt), hash)
    fun normalizedNumber(v: String): String? {
        val s = v.trim().replace(Regex("[\\s()\u00ad-]"), "")
        return if (s.matches(Regex("\\+?[0-9]{10,15}"))) s else null
    }
    fun smsFallback(channel: String, whatsappQuickReply: Boolean, verifiedNumber: String?): Boolean =
        channel == "sms" || (channel == "whatsapp" && !whatsappQuickReply && normalizedNumber(verifiedNumber ?: "") != null)
    fun locationReply(lat: Double, lon: Double, accuracy: Float, battery: Int, time: String, staleMinutes: Long? = null): String {
        val age = staleMinutes?.let { "purani (${it} min) " } ?: ""
        return "🤖 Karen: ${age}Location https://maps.google.com/?q=$lat,$lon · ±${accuracy.toInt()}m · battery $battery% · $time"
    }
    fun help(): String = "🤖 Karen: PIN ke baad: location, track 10, ring, battery/status, lost mode. Karen se start karke baat karo: 'Karen reel ka hook likh', 'Karen python code likh', 'logo bana', '3D scene bana', 'IND NZ score'. Text lamba ho to 'aur'. 3D/reel unlock pe Studio mein export hogi; WhatsApp sirf text link bhejta hai."
}

/** Per-sender wrong attempts; a rolling one-hour ban starts after five wrong PINs. */
class RemoteGuard(private val blocked: MutableMap<String, Long> = mutableMapOf(), private val attempts: MutableMap<String, Int> = mutableMapOf()) {
    fun blocked(sender: String, now: Long): Boolean = (blocked[sender] ?: 0L) > now
    fun wrong(sender: String, now: Long): Boolean {
        if (blocked(sender, now)) return true
        val count = (attempts[sender] ?: 0) + 1
        attempts[sender] = count
        if (count >= 5) { blocked[sender] = now + 3_600_000L; attempts.remove(sender); return true }
        return false
    }
    fun success(sender: String) { attempts.remove(sender) }
    fun encode(): String = (blocked.keys + attempts.keys).distinct().joinToString("\n") { "$it|${blocked[it] ?: 0}|${attempts[it] ?: 0}" }
    companion object {
        fun decode(s: String): RemoteGuard {
            val b = mutableMapOf<String, Long>(); val a = mutableMapOf<String, Int>()
            s.lines().forEach { val x = it.split('|'); if (x.size == 3 && x[0].length < 150) { b[x[0]] = x[1].toLongOrNull() ?: 0; a[x[0]] = x[2].toIntOrNull() ?: 0 } }
            return RemoteGuard(b, a)
        }
    }
}
