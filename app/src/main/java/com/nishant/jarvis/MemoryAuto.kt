package com.nishant.jarvis

import java.util.Locale

/**
 * v0.9.1 (Nishant, 4:23 PM): Friday keeps the durable bits of what he says, without "yaad rakh": a person's name and number,
 * likes and dislikes, a birthday or anniversary. Done on the phone with plain patterns (no extra model call, nothing leaves the phone).
 * Never stored: OTP, PIN, password, card, bank, account, Aadhaar, UPI, KYC, or a 13-19 digit number. Saved items show in Memory,
 * where he can delete any one (the existing LongMemory store; the ✕ on each row).
 */
object MemoryAuto {
    private val SENSITIVE = Regex("(?i)\\b(otp|one time|password|passcode|passwd|pin|cvv|cvc|card|debit|credit|bank|account|a/c|ifsc|aadhaar|aadhar|upi|kyc|login|secret|token|code)\\b")
    private val CARD_LIKE = Regex("\\d{13,19}")
    private val NUMBER = Regex("(\\+?\\d[\\d\\s-]{8,16}\\d)")

    private fun cap(s: String): String = s.trim().split(" ").filter { it.isNotBlank() }.joinToString(" ") { w -> w.replaceFirstChar { it.titlecase(Locale.ROOT) } }

    /** The durable facts in one thing the person said (pure; unit-tested). Empty when nothing qualifies. */
    fun extract(said: String): List<String> {
        val t = said.trim().replace(Regex("\\s+"), " ")
        if (t.length < 6 || t.length > 400) return emptyList()
        if (SENSITIVE.containsMatchIn(t) || CARD_LIKE.containsMatchIn(t.filter { it.isDigit() })) return emptyList()
        val out = ArrayList<String>()
        // "Rahul ka number 98765 43210" / "Rahul ki number +91 98765 43210"
        Regex("^(?:bhai |yaar |ye |yeh )?([A-Za-z][A-Za-z .'-]{1,30}?)\\s+(?:ka|ki|ke)\\s+(?:number|no|nambar|phone|mobile)\\s+(?:hai\\s+|h\\s+)?(?:\\+?\\d[\\d\\s-]{8,16}\\d)\\b", RegexOption.IGNORE_CASE).find(t)?.let { m ->
            val name = cap(m.groupValues[1]); val num = NUMBER.find(t)?.value?.replace(Regex("[\\s-]"), "")
            if (name.isNotBlank() && num != null && num.filter { it.isDigit() }.length in 10..13) out.add("$name ka number: $num")
        }
        // "mera naam Nishant hai"
        Regex("\\b(?:mera|meri) (?:naam|name) ([A-Za-z][A-Za-z .'-]{1,30}?) (?:hai|h)\\b", RegexOption.IGNORE_CASE).find(t)?.let { m -> out.add("Naam: ${cap(m.groupValues[1])}") }
        // "mujhe Pizza pasand hai" / "mujhe Pizza pasand nahi hai"
        Regex("\\bmujhe (.{2,40}?) (pasand nahi|accha nahi lagta|achha nahi lagta|achhi nahi lagti|acha nahi lagta)\\b", RegexOption.IGNORE_CASE).find(t)?.let { m -> out.add("Pasand nahi: ${m.groupValues[1].trim()}") }
        if (out.none { it.startsWith("Pasand nahi") }) Regex("\\bmujhe (.{2,40}?) (pasand|achha lagta|accha lagta|achha lagti|achhi lagti|acha lagta)\\b", RegexOption.IGNORE_CASE).find(t)?.let { m -> out.add("Pasand: ${m.groupValues[1].trim()}") }
        // "mera birthday 12 March hai" / "Rahul ka birthday 3 May hai"
        Regex("\\bmera (birthday|janamdin|anniversary|shaadi ki saalgirah) (.{2,25}?) (?:hai|hota hai|hoti hai)\\b", RegexOption.IGNORE_CASE).find(t)?.let { m -> out.add("Mera ${m.groupValues[1].lowercase(Locale.ROOT)}: ${m.groupValues[2].trim()}") }
        Regex("^([A-Za-z][A-Za-z .'-]{1,30}?) ka (birthday|anniversary|janamdin) (.{2,25}?) (?:hai|hota hai)$", RegexOption.IGNORE_CASE).find(t)?.let { m -> out.add("${cap(m.groupValues[1])} ka ${m.groupValues[2].lowercase(Locale.ROOT)}: ${m.groupValues[3].trim()}") }
        return out.filter { it.length in 6..200 }.distinct()
    }

    /** Stores what [said] makes durable (switch in Memory: "AI ko ye yaad rakhne do"). Returns what was stored. */
    fun learn(said: String): List<String> {
        if (!Prefs.memoryOn) return emptyList()
        val facts = try { extract(said) } catch (_: Throwable) { emptyList() }
        facts.forEach { try { BrainEngine.memory.add(it) } catch (_: Throwable) {} }
        return facts
    }
}
