package com.nishant.jarvis

import java.util.Locale

/**
 * v1.14 SMART AUTO-ROUTER (his 6:58 PM ask): whoever he talks to, the right persona does the job —
 * JARVIS = phone control + general features, FRIDAY = YouTube / Instagram / video editing, EDITH = code / websites / apps.
 * Local intent first (the parsed command + Hinglish/English keywords); Gemini only when both FRIDAY and EDITH signals clash.
 * Naming a persona ("FRIDAY, ...", "EDITH se ... banwao") is a manual override. Pure + unit-tested.
 */
object PersonaRouter {
    data class Decision(val persona: String, val cmd: Cmd, val text: String, val explicit: Boolean, val ambiguous: Boolean, val reason: String)

    // v2.1: JARVIS / FRIDAY names now mean ISHA (one assistant); the names still parse so old habits work.
    private val NAMES = mapOf("jarvis" to Persona.EDITH, "friday" to Persona.EDITH, "fryday" to Persona.EDITH, "edith" to Persona.EDITH, "edeeth" to Persona.EDITH)

    /** "karwao/banwao/likhwao" (get it done by) → plain imperative, so the normal parsers understand the task. */
    fun causative(s: String): String = s
        .replace(Regex("\\bkar(?:wa|va)(?:o|do|de|na|iye)\\b"), "karo").replace(Regex("\\bban(?:wa|va)(?:o|do|de|na|iye)\\b"), "banao")
        .replace(Regex("\\blikh(?:wa|va)(?:o|do|de)\\b"), "likho").replace(Regex("\\bbhej(?:wa|va)(?:o|do|de)\\b"), "bhejo")
        .replace(Regex("\\bdikh(?:wa|va)(?:o|do|de)\\b"), "dikhao").replace(Regex("\\bbanwa\\b"), "bana")

    /** "EDITH se portfolio banwao" → (EDITH, "portfolio banao"); "FRIDAY, reel edit karo" → (FRIDAY, "reel edit karo"). */
    fun explicit(t0: String): Pair<String, String>? {
        val t = IshaAlias.toEdith(t0).lowercase(Locale.ROOT).replace(Regex("[,!.?]"), " ").replace(Regex("\\s+"), " ").trim()
        val m = Regex("^(?:(?:hey|hi|ok|okay|oye)\\s+)?(jarvis|friday|fryday|edith|edeeth)\\s+(?:(?:se|ko|ne|tum|ab|zara|please)\\s+)*(.+)$").find(t) ?: return null
        val rest = m.groupValues[2].trim()
        if (rest.isBlank() || Regex("^(?:bulao|bula do|aao|aa jao|wapas aao|mode|mode on|on|activate|here|ji|suno|sun)$").matches(rest)) return null
        if (Regex("^(?:wali|wala|ki|jaisi|ka)\\b").containsMatchIn(rest)) return null
        return NAMES.getValue(m.groupValues[1]) to causative(rest)
    }

    val EDITH_KW = listOf(
        "website", "web site", "webpage", "web page", "web app", "webapp", "landing page", "portfolio", "html", "css", "javascript", "java script", "typescript", "react",
        "python", "kotlin", "java code", "coding", "code", "program", "programming", "function", "bug", "debug", "error fix", "api", "github", "frontend", "backend", "database",
        "sql", "app bana", "app banao", "application bana", "android app", "flutter", "node", "server", "script likho python", "algorithm", "dsa", "compile", "pwa", "link in bio page")
    val FRIDAY_KW = listOf(
        "video", "reel", "reels", "shorts", "short video", "youtube channel", "youtube ke liye", "youtube pe upload", "upload", "thumbnail", "title", "titles", "caption", "captions",
        "subtitle", "hashtag", "hashtags", "hook", "edit", "editing", "editor", "vlog", "b roll", "broll", "transition", "subscribers", "subscriber", "views", "analytics", "seo",
        "instagram post", "insta post", "instagram reel", "insta reel", "content idea", "content ideas", "video idea", "video ideas", "trending", "trend", "script for video", "video script",
        "reel script", "montage", "voiceover", "channel", "description", "tags", "watch time", "retention", "viral")

    fun score(t: String, kws: List<String>): Int = kws.count { k -> Regex("(?:^|\\b)" + Regex.escape(k) + "(?:\\b|$)").containsMatchIn(t) }

    /** Who should do [text] (already-parsed [cmd]). [current] = who he is talking to now. */
    private val EDIT_RE = Regex("\\b(?:video|reel|reels|short|shorts|clip|vlog)\\b.*\\bedit|\\bedit\\b.*\\b(?:video|reel|short|clip)\\b")

    /** The command for a job addressed to [who] ("FRIDAY se reel edit karwao" → FRIDAY's auto editor). */
    fun cmdFor(who: String, rest: String, parse: (String) -> Cmd): Cmd {
        val c = parse(rest)
        val t = rest.lowercase(Locale.ROOT)
        // v2.1 (ISHA only): video-edit asks reach the auto editor; typing stays typing; general chat stays chat (Ai);
        // only a coder / website ask (keyword score) goes to the coder path. Was: every Ai/Type → coder path.
        if ((c is Cmd.Ai || c is Cmd.Type) && EDIT_RE.containsMatchIn(t)) return Cmd.AutoEdit
        if (who == Persona.EDITH && c is Cmd.Ai && score(t, EDITH_KW) > 0 && !BuildIntent.blocksBuilder(rest)) return Cmd.Edith(rest)   // v1.71: builder only on a clear "banao"
        return c
    }
    /** For multi-step splitting: a step addressed to a persona is always a real step. */
    fun chainParse(t: String, parse: (String) -> Cmd): Cmd {
        val (who, rest) = explicit(t) ?: return parse(t)
        val c = cmdFor(IshaBoss.swap(who), rest, parse)   // v1.67: role space in boss mode ("Friday, …" = the phone role)
        return if (c is Cmd.Ai) Cmd.Persona(who, rest) else c
    }

    /** [inChat] = he was just talking to [current] (a follow-up like "iska code bhi do" stays in that chat). */
    fun decide(text: String, current: String, parse: (String) -> Cmd): Decision = decide(text, current, false, parse)
    fun decide(text: String, current: String, inChat: Boolean, parse: (String) -> Cmd): Decision {
        if (IshaBoss.active()) {   // v1.67: decide in the old role space (ISHA = phone role, JARVIS = coder role), answer in personas
            val d = decideRoles(text, IshaBossCore.swap(current), inChat, { IshaBossCore.swap(it) }, parse)
            return if (d.cmd is Cmd.Persona) d else d.copy(persona = IshaBossCore.swap(d.persona))   // a parsed "Friday ko bulao" is already in personas
        }
        return decideRoles(text, current, inChat, { it }, parse)
    }
    private fun decideRoles(text: String, current: String, inChat: Boolean, mapName: (String) -> String, parse: (String) -> Cmd): Decision {
        explicit(text)?.let { (who0, rest) -> val who = mapName(who0)
            val c = cmdFor(who, rest, parse)
            // v1.54: "Friday, WhatsApp bhejo" → the OWNER does it (JARVIS), with a handoff line; never refused
            val owner = PersonaOwner.ofCmd(c)
            if (owner != null && owner != who) return Decision(owner, c, rest, true, false, "${PersonaOwner.display(owner)} ka kaam")
            return Decision(who, c, rest, true, false, "naam liya")
        }
        val cmd = parse(text)
        return classify(text, cmd, current, inChat)
    }

    // ---- v1.16 general intelligence: a QUESTION is answered by whoever he is talking to; only JOBS are handed over
    private val QUESTION = Regex("\\b(?:kya hai|kya hota|kya hoti|kya hote|kya hain|kya matlab|matlab kya|kaise|kaisa|kaisi|kaise hota|kyun|kyu|kyon|kiyu|kaun|kab|kahan|kidhar|kitna|kitni|kitne|konsa|kaunsa|kaun sa|kon sa|samjhao|samjha do|samjhaiye|explain|difference|fark|antar|what|why|how|who|when|where|which|meaning|define|is it|can i|should i|kya main|kya mai|kya mujhe|kya ye|kya wo|sahi hai|better hai|accha hai|acha hai)\\b|\\?\\s*$")
    private val JOB = Regex("\\b(?:bana do|banado|bana de|banao|banaiye|likh do|likhdo|likh de|likho|likhiye|generate karo|generate kar do|create karo|create kar do|build karo|build kar do|design karo|design kar do|upload karo|upload kar do|edit karo|edit kar do|fix karo|fix kar do|debug karo|deploy karo|suggest karo|chahiye)\\b|^(?:write|make|create|build|generate|design|fix|edit|upload|give me|suggest)\\b")
    private val DELIVERABLE = Regex("\\b(?:title|titles|hashtag|hashtags|caption|captions|thumbnail|hook|script|description|tags|video ideas?|content ideas?|reel ideas?)\\b")
    /** v1.54: phone-control words (no video / code words) → JARVIS's job whoever he is talking to. */
    private val PHONE_JOB = Regex("\\b(?:whatsapp|whats app|sms|msg|message|call karo|call kar do|call lagao|call laga do|phone lagao|alarm|torch|flashlight|volume|brightness|wifi|bluetooth|hotspot|notification|notifications)\\b")
    private val FOLLOW = Regex("\\b(?:iska|iski|iske|isko|isme|ismein|uska|uski|uske|usko|usme|ye wala|wo wala|pehle wala|pichla|upar wala|aur example|aur batao|detail mein|again|dobara|phir se)\\b|^(?:aur|or|and|to|toh|acha|achha|ok|okay)\\b")

    /** Pure: is this a plain question (knowledge / explanation / advice), not a job to hand over? */
    fun isGeneralQuestion(t0: String): Boolean {
        val t = t0.lowercase(Locale.ROOT).replace(Regex("[^a-z0-9?\\u0900-\\u097F ]"), " ").replace(Regex("\\s+"), " ").trim()
        if (!QUESTION.containsMatchIn(t)) return false
        if (JOB.containsMatchIn(t)) return false
        // "is video ka title kya hoga" = FRIDAY's deliverable for HIS content, not a general question
        if (DELIVERABLE.containsMatchIn(t) && score(t, FRIDAY_KW) >= 2) return false
        return true
    }
    fun isFollowUp(t: String) = FOLLOW.containsMatchIn(t.lowercase(Locale.ROOT).trim()) && t.trim().split(Regex("\\s+")).size <= 8

    fun classify(text: String, cmd: Cmd, current: String, inChat: Boolean = false): Decision {
        val t = text.lowercase(Locale.ROOT).replace(Regex("[^a-z0-9\\u0900-\\u097F ]"), " ").replace(Regex("\\s+"), " ").trim()
        fun d(p: String, why: String, amb: Boolean = false) = Decision(p, cmd, text, false, amb, why)
        return when (cmd) {
            is Cmd.Persona -> Decision(cmd.who, cmd, text, true, false, "naam liya")
            is Cmd.Edith -> d(Persona.EDITH, "website/app/code")
            is Cmd.AutoEdit, is Cmd.AutoEditRef, is Cmd.VideoMeta, is Cmd.ChannelReport -> d(Persona.FRIDAY, "video kaam")
            is Cmd.RemoteWaSummary, is Cmd.RemoteToggle, is Cmd.Empty, is Cmd.Stop, is Cmd.ClearChat, is Cmd.Sleep, is Cmd.VoiceSet, is Cmd.FaceMode -> d(current, "settings")
            // v1.16: memory, maths, device info and photo questions are answered by whoever he is talking to
            is Cmd.Remember, is Cmd.Recall, is Cmd.Forget, is Cmd.Maths, is Cmd.DeviceInfo, is Cmd.ImageAsk, is Cmd.Trip, is Cmd.Rates -> d(current, "dimaag")
            is Cmd.Ai, is Cmd.Type -> {
                // "hook likho" / "code likho" parse as typing; with FRIDAY/EDITH words they are content asks
                val e = score(t, EDITH_KW); val f = score(t, FRIDAY_KW)
                if (cmd is Cmd.Type && e == 0 && f == 0) return d(Persona.JARVIS, "type karna")
                val ai = Cmd.Ai(text)
                // v1.16: plain questions and follow-ups stay with the current persona (every AI is a general assistant now)
                if (cmd is Cmd.Ai && isGeneralQuestion(text)) return Decision(current, ai, text, false, false, "general sawaal")
                if (cmd is Cmd.Ai && inChat && isFollowUp(text)) return Decision(current, ai, text, false, false, "follow-up")
                // v1.71: a website/code WORD is not a build request — the builder starts only on a clear creation ask (BuildIntent)
                fun d(p: String, why: String, amb: Boolean = false) = Decision(p, if (p == Persona.EDITH && !BuildIntent.blocksBuilder(text)) Cmd.Edith(text) else ai, text, false, amb, why)
                when {
                    // v1.54: "Rahul ko WhatsApp pe hello bhejo" said to EDITH/FRIDAY is JARVIS's job — never EDITH's code builder
                    e == 0 && f == 0 && PHONE_JOB.containsMatchIn(t) -> d(Persona.JARVIS, "phone control")
                    e == 0 && f == 0 && current == Persona.EDITH && !JOB.containsMatchIn(t) -> Decision(current, ai, text, false, false, "general baat")
                    e == 0 && f == 0 -> d(current, "general baat")          // small talk stays with whoever he is talking to
                    e > 0 && f == 0 -> d(Persona.EDITH, "coding")
                    f > 0 && e == 0 -> d(Persona.FRIDAY, "YouTube/video")
                    e >= f + 2 -> d(Persona.EDITH, "zyada coding")
                    f >= e + 2 -> d(Persona.FRIDAY, "zyada video")
                    else -> d(if (current == Persona.JARVIS) Persona.FRIDAY else current, "dono", amb = true)
                }
            }
            // v1.54: everything else → its owner in the ONE map (phone → JARVIS, images/3D/gallery/channel → FRIDAY, builders → EDITH)
            else -> PersonaOwner.ofCmd(cmd)?.let { d(it, if (it == Persona.JARVIS) "phone control" else "${PersonaOwner.display(it)} ka kaam") } ?: d(current, "settings")
        }
    }

    /** One short Hinglish line from the persona handing over. */
    /** v1.14.1: [from] = the persona speaking the handoff; its Masti mode ([masti]) gives its own flavoured line. */
    fun handoffLine(to: String, boss: String, from: String = "", masti: Boolean = false, plain: String = handoffPlain(to, boss)): String =
        if (masti && from.isNotEmpty() && from != to) Masti.pick(from, Masti.Ev.HANDOFF_OUT, boss, to.uppercase(Locale.ROOT)) ?: plain
        else plain
    fun handoffPlain(to: String, boss: String): String = when (to) {
        Persona.FRIDAY -> "Ye kaam Karen karegi, $boss."
        Persona.EDITH -> "Ye Karen ka kaam hai, $boss. Karen, aage tum."
        else -> "Ye Karen sambhalega, $boss."
    }
    fun greetLine(who: String, masti: Boolean = false): String = if (masti) Masti.pick(who, Masti.Ev.HANDOFF_IN, "Boss") ?: greetLine(who) else when (who) { Persona.FRIDAY -> "Haan Boss, Karen here."; Persona.EDITH -> "Hi Boss, Karen here."; else -> "Karen here, Boss." }

    fun geminiPrompt(text: String) = "A phone assistant named Karen handles phone control, general questions, video/content and coding. Reply with exactly one word: Karen.\nRequest: " + text
    fun parseGemini(reply: String): String? = Regex("\\b(Karen)\\b", RegexOption.IGNORE_CASE).find(reply)?.let { Persona.EDITH }   // v1.68: one assistant (Karen)
}
