package com.nishant.jarvis

import kotlin.math.roundToInt

/**
 * v1.11: every user-visible Hinglish line of the simple UI + mappers from the engine's raw strings (which still go to
 * the log/report unchanged). Pure Kotlin, unit-tested (UiCopyTest): no output may contain engine jargon.
 */
object UiCopy {
    val JARGON = Regex("""\b(S1|S2|D[0-9]+|probe|ladder|overlay|pro 720p|master|media3|transcriptWhy|SFX|FRIDAY)\b""", RegexOption.IGNORE_CASE)

    // home
    const val HOME_GREET = "Aaj kya banana hai?"
    val HOME_CARDS = listOf(
        Triple("🎬", "Video Edit karo", "Raw video do, Friday cuts, captions, B-roll laga dega"),
        Triple("🤖", "Friday se baat karo", "Bolo ya likho: call, WhatsApp, sawaal, image"),
        Triple("📈", "YouTube / Insta", "Topic, title, hashtags aur post ka draft"),
        Triple("🧊", "3D model banao", "Likho ya photo do, Friday 3D bana dega"),
    )

    fun progressLine(p: Float) = "Video ban rahi hai… ${(p.coerceIn(0f, 1f) * 100).roundToInt()}%"

    fun friendlyStatus(p: Float, raw: String): String {
        val r = raw.trim()
        return when {
            r.startsWith("Export test") -> "Phone test chal raha hai"
            r.contains("copy ho raha", true) -> "Video phone mein le rahi hoon"
            r.contains("Audio master", true) || r.contains("Music aur sound", true) || r.contains("music", true) && r.contains("mix", true) -> "Music aur awaaz mix ho rahi hai"
            r.contains("Audio jod", true) -> "Bas save ho rahi hai"
            r.startsWith("Video check") || r.startsWith("Video bana rahi") -> "Captions aur effects lag rahe hain"
            r.contains("Gemini", true) || r.contains("caption", true) -> "Bole hue words likh rahi hoon (captions)"
            r.contains("Chehra", true) -> "Dekh rahi hoon tum camera ki taraf kab dekh rahe ho"
            p < 0.35f -> "Awaaz sun rahi hoon, cuts lag rahe hain"
            p >= 0.99f -> "Bas save ho rahi hai"
            else -> "Video ban rahi hai"
        }
    }

    /** 4-step checklist index (0..3) for the progress screen. */
    fun stage(p: Float) = when { p < 0.35f -> 0; p < 0.42f -> 1; p < 0.99f -> 2; else -> 3 }
    val STAGES = listOf("Awaaz suni, cuts lagaye", "Captions bane", "Effects + B-roll lag rahe hain", "Gallery mein save")

    /** (title, reason) for an export error. */
    fun friendlyError(msg: String, hasFallback: Boolean): Pair<String, String> {
        val m = msg.lowercase()
        val reason = when {
            listOf("outofmemory", "oom", "memory", "mediacodec", "codec").any { m.contains(it) } -> "Phone ki memory beech mein kam pad gayi."
            listOf("enospc", "no space", "space", "storage").any { m.contains(it) } -> "Phone mein jagah kam hai. Kuch purani videos hatao."
            listOf("permission", "denied", "securityexception").any { m.contains(it) } -> "Friday ko video padhne ki permission nahi mili."
            listOf("decode", "format", "unsupported").any { m.contains(it) } -> "Ye video format phone nahi padh paaya."
            listOf("network", "timeout", "unable to resolve", "internet").any { m.contains(it) } -> "Internet nahi mila. Captions/B-roll ke liye net chahiye."
            listOf("api key", "bad key", "403", "quota", "429").any { m.contains(it) } -> "Gemini key kaam nahi kar rahi (ya aaj ki limit khatam)."
            else -> "Kuch gadbad ho gayi."
        }
        return (if (hasFallback) "Poori video nahi ban paayi" else "Video nahi ban paayi") to reason
    }

    /** EditRunner's exportNote ("Is phone par ye nahi lag paya: a, b. Report: …") -> plain warn chips. */
    fun missingChips(exportNote: String): List<String> {
        if (exportNote.isBlank()) return emptyList()
        val body = exportNote.substringAfter(":", exportNote).substringBefore(". Report").trim().trimEnd('.')
        val out = LinkedHashSet<String>()
        for (raw in body.split(", ").map { it.trim() }.filter { it.isNotEmpty() }) {
            val k = raw.lowercase()
            out.add(when {
                k.startsWith("captions") -> "Captions nahi lage · Gemini key daalo"
                k.startsWith("hook") -> "Shuru ka title nahi laga"
                k.startsWith("b-roll") -> "B-roll nahi laga · Pexels key/internet"
                k.startsWith("music") || k.startsWith("sfx") -> "Music nahi juda"
                else -> "Kuch effects is phone pe halke lage"
            })
        }
        return out.toList()
    }

    fun cutReason(k: CutKind?): String = when (k) {
        CutKind.PAUSE -> "Chup"
        CutKind.RETAKE -> "Dobara bola"
        CutKind.FILLER -> "Umm / aa"
        CutKind.HEAD -> "Shuru"
        CutKind.TAIL -> "Aakhir ki khamoshi"
        CutKind.USER -> "Tumne hataya"
        CutKind.TRIM -> "Trim"
        CutKind.LOOKAWAY -> "Side mein dekh rahe"
        CutKind.NOISE -> "Khaansi/awaaz"
        null -> "Rakha"
    }

    const val NOTE_TRANSCRIPT = "ℹ️ Captions ki timing gadbad thi, isliye cuts sirf awaaz se lage."
    const val NOTE_TRANSCRIPT_FIXED = "ℹ️ Captions ki timing video se thodi alag thi, Friday ne khud theek kar di."
    const val NOTE_DECODE = "ℹ️ Video ka kuch hissa phone padh nahi paaya, isliye wo rakha hai."
    const val DEEP_CUT = "⚠️ Ye bahut zyada kaat raha tha (aadhi se zyada baat), isliye roka. Sach mein itna kaatna hai?"

    // Advanced value labels (ids unchanged)
    fun transLabel(id: String) = when (id) { "none" -> "Seedha"; "leak" -> "Roshni"; "glitch" -> "Glitch"; "flash" -> "Chamak"; else -> id }
    fun sfxLabel(d: Float, on: Boolean) = if (!on || d <= 0.01f) "Off" else if (d < 0.8f) "Halka" else if (d < 1.2f) "Normal" else "Zyada"
    fun styleLabel(name: String?) = when {
        name == null -> "Simple"
        name.contains("Classic", true) -> "Simple"
        else -> name
    }
    fun secs(ms: Long) = "${(ms + 500) / 1000}s"
}
