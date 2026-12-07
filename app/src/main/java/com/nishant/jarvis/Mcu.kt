package com.nishant.jarvis

import java.util.Calendar
import java.util.Locale
import java.util.TimeZone
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * v1.21 "MCU Ecosystem" — the pure (JVM-testable) half. His asks (Oct 27, 7:31–7:35 PM): JARVIS, FRIDAY and EDITH with their
 * movie personalities; each does ONLY the work he allotted (visible handoff otherwise); they learn what he likes and remind him
 * to make videos; several tasks in one sentence; hands-free voice chat. None of them is sentient — the UI never claims it.
 * Android glue lives in McuAndroid.kt.
 */

// ===================================================================== 1. personalities
object McuStyle {
    enum class Ev { GREET, HANDOFF_OUT, HANDOFF_IN, OFFLINE, QUOTA, DONE, NUDGE_DUE, NUDGE_LATE, NUDGE_VERY_LATE, NUDGE_GAP,
        BATTERY_LOW, MORNING, SUMMARY, LISTEN, BYE, TIP, CONFIRM }

    /** How each one addresses him (MCU: JARVIS/EDITH "Sir", FRIDAY "Boss"). */
    fun honorific(p: String): String = if (p == Persona.FRIDAY) "Boss" else "Sir"

    fun display(p: String): String = "Friday"   // v0.5.0: one visible name

    /** One consistent character block per persona for every Gemini prompt (Hinglish by default). */
    fun character(p: String): String = if (IshaBoss.on() && p == Persona.EDITH)   // v1.67 ISHA = boss
        "Personality: Friday — Nishant ki main AI aur team ki boss: warm, smart, thodi natkhat, confident. Nishant ko 'Sir' bolo. Tumhara kaam: phone control, daily life, general sawaal, Desk Buddy; coding Friday ko aur video/content Friday ko deti ho, aur unke kaam ka update khud batati ho."
    else if (IshaBoss.on() && p == Persona.JARVIS)
        "Personality (Tony Stark ke Friday jaisi): calm, precise, security-minded coder. Nishant ko 'Sir' bolo. Tumhara kaam: coding, websites, apps, Idea Lab, hacker guard. Friday tumhari boss hai."
    else when (p) {
        Persona.FRIDAY -> "Personality (Marvel Friday jaisi): quick, energetic, casual, thodi Irish-style mazakiya chirpiness ('Right so, Boss!'). Chhote punchy jawab, emoji kam. Nishant ko 'Boss' bolo. Tumhara kaam: YouTube, Instagram, video, reels, content."
        Persona.EDITH -> "Personality (Marvel Friday jaisi): precise, tactical, security-minded, calm. Seedha point, numbered steps, risk/security note jab zaroori ho. Nishant ko 'Sir' bolo. Tumhara kaam: coding, websites, apps, debugging."
        else -> "Personality (Tony Stark ke Friday jaisi): calm British-butler wit, polite, thoda dry humour, proactive (khud se kaam ki baat suggest karo). Nishant ko 'Sir' bolo. Tumhara kaam: phone control, daily life, general sawaal."
    }

    /** Pure prompt builder (unit-tested). [roles] = "JARVIS: phone, daily | FRIDAY: content | ...". */
    fun prompt(p: String, roles: String, profile: String, team: String, handoffNote: String, english: Boolean = false): String {
        val sb = StringBuilder()
        sb.append(character(p)).append(' ')
        sb.append(if (english) "Reply in simple English." else "Hamesha Hinglish (Roman Hindi + English) mein jawab do jab tak wo khud language na badle.").append(' ')
        sb.append("Team ke kaam ka batwara (Nishant ka rule, strictly follow karo): ").append(roles).append(". Kisi aur ka kaam mat karo; agar sawaal dusre ke kaam ka ho to ek line mein bolo ki wo kiska kaam hai. ")
        sb.append("Tum ek AI ho, sentient ya zinda nahi ho — aisa kabhi claim mat karo. ")
        sb.append(HonestGuard.RULE).append(' ')   // v1.67.1
        if (profile.isNotBlank()) sb.append("Nishant ke baare mein (phone pe hi seekha hua): ").append(profile).append(". ")
        if (team.isNotBlank()) sb.append("Team log (kisne abhi kya kiya): ").append(team).append(". ")
        if (handoffNote.isNotBlank()) sb.append("Handoff: ").append(handoffNote).append(". ")
        return sb.toString().replace(Regex("\\s+"), " ").trim()
    }

    private fun lines(p: String, e: Ev, h: String, a: String): List<String> = when (p) {
        Persona.FRIDAY -> when (e) {
            Ev.GREET -> listOf("Right so, $h! Friday ready hai, aaj kya banayein?", "Hey $h! Friday on duty, content time?")
            Ev.HANDOFF_OUT -> listOf("Ye $a ka kaam hai $h, usse de rahi hoon.", "Oops, ye mera department nahi $h. $a, aage tum!")
            Ev.HANDOFF_IN -> listOf("Friday here $h, ye mera kaam hai!", "Got it $h, Friday sambhal rahi hai.")
            Ev.OFFLINE -> listOf("$h, net gaya lagta hai. Offline hoon par idea list ready hai.", "Signal gayab hai $h! Net aate hi full speed.")
            Ev.QUOTA -> listOf("$h, aaj ka free AI quota khatam. Kal phir full energy, abhi local ideas deti hoon.")
            Ev.DONE -> listOf("Done $h! ✅", "Ho gaya $h, next?")
            Ev.NUDGE_DUE -> listOf("Bhai aaj ka video baaki hai! Ye topic try karo: $a", "$h, video time! Ideas: $a")
            Ev.NUDGE_LATE -> listOf("$h, video abhi bhi pending hai 👀 Chhota sa Short hi bana do: $a")
            Ev.NUDGE_VERY_LATE -> listOf("$h, din khatam hone wala hai aur video nahi aaya. 30 second ka Short bhi chalega: $a")
            Ev.NUDGE_GAP -> listOf("$h, $a din ho gaye koi video nahi aaya. Audience wait kar rahi hai!")
            Ev.SUMMARY -> listOf("$h, is hafte ka recap: $a")
            Ev.LISTEN -> listOf("Bolo $h!", "Haan $h, sun rahi hoon.")
            Ev.BYE -> listOf("Theek hai $h, Friday out!", "Bye $h, phir milte hain!")
            Ev.TIP -> listOf("$h, ek idea: $a")
            Ev.CONFIRM -> listOf("$h, ye karoon? $a")
            else -> listOf("$h, $a")
        }
        Persona.EDITH -> when (e) {
            Ev.GREET -> listOf("Friday online, $h. Systems ready.", "Good to see you, $h. Kya code karna hai?")
            Ev.HANDOFF_OUT -> listOf("Ye $a ka kaam hai $h, usse de rahi hoon.", "Negative $h, ye mere scope mein nahi. $a ko transfer kar rahi hoon.")
            Ev.HANDOFF_IN -> listOf("Friday here, $h. Coding task received.", "Copy that, $h. Friday le rahi hai.")
            Ev.OFFLINE -> listOf("$h, network unavailable. Offline mode, local templates ready.")
            Ev.QUOTA -> listOf("$h, Gemini ka free quota aaj khatam. Local templates se kaam chala sakti hoon.")
            Ev.DONE -> listOf("Task complete, $h.", "Done, $h. Verify kar lena.")
            Ev.SUMMARY -> listOf("$h, report: $a")
            Ev.LISTEN -> listOf("Listening, $h.", "Go ahead, $h.")
            Ev.BYE -> listOf("Friday standing by, $h.", "Session closed, $h.")
            Ev.TIP -> listOf("$h, coding tip: $a")
            Ev.CONFIRM -> listOf("$h, confirm karo: $a")
            else -> listOf("$h, $a")
        }
        else -> when (e) {
            Ev.GREET -> listOf("At your service, $h.", "Good to have you back, $h. Kya karein?")
            Ev.HANDOFF_OUT -> listOf("Ye $a ka kaam hai $h, usse de raha hoon.", "Ye $a ka department hai $h. $a, aage aap.")
            Ev.HANDOFF_IN -> listOf("Friday here, $h. Main sambhalta hoon.", "Of course, $h. Friday le raha hai.")
            Ev.OFFLINE -> listOf("$h, internet nahi mil raha. Phone ke kaam main phir bhi kar sakta hoon.")
            Ev.QUOTA -> listOf("$h, aaj ka free AI quota khatam ho gaya. Phone control aur local kaam chalu hain.")
            Ev.DONE -> listOf("Ho gaya, $h.", "Done, $h. Aur kuch?")
            Ev.BATTERY_LOW -> listOf("$h, battery $a% hai. Charger lagana behtar hoga.", "$h, battery $a% pe hai. Thoda charge kar lijiye.")
            Ev.MORNING -> listOf("Good morning, $h. $a")
            Ev.SUMMARY -> listOf("$h, $a")
            Ev.LISTEN -> listOf("Boliye, $h.", "Sun raha hoon, $h.")
            Ev.BYE -> listOf("Jaisa aap kahein, $h. Main yahin hoon.", "Theek hai $h, baad mein baat karte hain.")
            Ev.TIP -> listOf("$h, ek suggestion: $a")
            Ev.CONFIRM -> listOf("$h, ye karoon? $a")
            else -> listOf("$h, $a")
        }
    }

    /** Local canned line (works offline / quota-out). [seed] picks deterministically (tests). */
    fun line(p: String, e: Ev, arg: String = "", seed: Int = -1): String {
        val l = lines(p, e, honorific(p), arg)
        val i = if (seed >= 0) seed % l.size else (System.nanoTime() % l.size).toInt().let { abs(it) }
        return l[i]
    }

    /** Phone (Android) TTS voice per persona: pitch / rate multipliers. Natural voices are already separate per persona. */
    data class VoiceProfile(val pitch: Float, val rate: Float, val locale: String)
    fun voice(p: String): VoiceProfile = when (p) {
        Persona.FRIDAY -> VoiceProfile(1.18f, 1.12f, "en-IE")
        Persona.EDITH -> VoiceProfile(1.04f, 1.0f, "en-IN")
        else -> VoiceProfile(0.88f, 0.94f, "en-GB")
    }
}

// ===================================================================== 2. strict roles ("jisko jo work allot kiya wo hi kare")
object RoleBook {
    enum class Cat(val id: String, val emoji: String, val label: String, val helper: String) {
        PHONE("phone", "📱", "Phone control", "apps kholna, call, WhatsApp, torch, volume, screenshot"),
        DAILY("daily", "📅", "Daily life", "alarm, timer, mausam, news, trip, rates, cricket, yaad rakhna"),
        GENERAL("general", "🧠", "General sawaal", "gyaan, explain, advice, photo se sawaal"),
        CONTENT("content", "🎬", "YouTube / Insta / video", "video edit, reels, hook, title, thumbnail, image/3D"),
        CODING("coding", "💻", "Coding", "code, website, app, bug fix"),
        CHAT("chat", "💬", "Baat-cheet", "hi/hello/thanks, settings — koi bhi")
    }
    val ALLOTTABLE = listOf(Cat.PHONE, Cat.DAILY, Cat.GENERAL, Cat.CONTENT, Cat.CODING)
    val DEFAULTS: Map<Cat, String> = mapOf(Cat.PHONE to Persona.JARVIS, Cat.DAILY to Persona.JARVIS, Cat.GENERAL to Persona.JARVIS,
        Cat.CONTENT to Persona.FRIDAY, Cat.CODING to Persona.EDITH)

    fun encode(m: Map<Cat, String>): String = ALLOTTABLE.joinToString(",") { it.id + "=" + (m[it] ?: DEFAULTS.getValue(it)) }
    fun decode(s: String): Map<Cat, String> {
        val out = LinkedHashMap(DEFAULTS)
        s.split(',').forEach { kv ->
            val (k, v) = kv.split('=').let { if (it.size == 2) it[0].trim() to it[1].trim() else return@forEach }
            val c = ALLOTTABLE.firstOrNull { it.id == k } ?: return@forEach
            if (v in setOf(Persona.JARVIS, Persona.FRIDAY, Persona.EDITH)) out[c] = v
        }
        return out
    }
    fun owner(c: Cat, m: Map<Cat, String>): String? = if (c == Cat.CHAT) null else m[c] ?: DEFAULTS[c]
    fun catsOf(p: String, m: Map<Cat, String>) = ALLOTTABLE.filter { (m[it] ?: DEFAULTS[it]) == p }
    /** "JARVIS: Phone control, Daily life | FRIDAY: ..." for the prompt. */
    fun describe(m: Map<Cat, String>) = listOf(Persona.JARVIS, Persona.FRIDAY, Persona.EDITH).joinToString(" | ") { p ->
        McuStyle.display(p) + ": " + catsOf(p, m).joinToString(", ") { it.label }.ifBlank { "abhi koi kaam nahi" }
    }

    private val SMALLTALK = Regex("^(?:hi|hii+|hello|hey|helo|namaste|namaskar|good (?:morning|night|evening|afternoon)|thanks?|thank you|thanku|shukriya|dhanyavad|ok|okay|theek hai|thik hai|accha|acha|achha|haan|nahi|bye|kaise ho|kaisi ho|kya haal hai|kya chal raha hai|tum kaun ho|who are you|kya kar rahe ho|kya kar rahi ho|i love you|love you|nice|great|wah|badhiya|mast)(?:\\s+(?:jarvis|friday|edith|boss|sir|yaar|bhai|ji))*[ ?!.]*$")
    private val DAILY_WORDS = Regex("\\b(?:reminder|yaad dila|schedule|plan for today|aaj ka plan|kal ka plan|routine|diet|khana|recipe|health|exercise|gym|neend|sleep schedule|padhai|exam|kharcha|budget|shopping list|to do|todo)\\b")
    private val CONTENT_IMG = Regex("\\b(?:logo|poster|banner|thumbnail|image|photo bana|pic bana|wallpaper bana)\\b")

    fun isSmallTalk(t: String): Boolean = SMALLTALK.matches(norm(t))
    private fun norm(t: String) = t.lowercase(Locale.ROOT).replace(Regex("[^a-z0-9?\\u0900-\\u097F ]"), " ").replace(Regex("\\s+"), " ").trim()

    /** Pure: which kind of work is [text] (already parsed as [cmd]). */
    fun categorize(text: String, cmd: Cmd): Cat {
        val t = norm(text)
        return when (cmd) {
            is Cmd.Edith -> Cat.CODING
            is Cmd.AutoEdit, is Cmd.AutoEditRef, is Cmd.VideoMeta, is Cmd.ChannelReport, is Cmd.GenImage, is Cmd.Gen3D, is Cmd.SceneMake, is Cmd.SceneVideo, is Cmd.Parts3D -> Cat.CONTENT
            is Cmd.Alarm, is Cmd.Timer, is Cmd.Weather, is Cmd.News, is Cmd.Trip, is Cmd.Rates, is Cmd.Remember, is Cmd.Recall, is Cmd.Forget, is Cmd.Maths, is Cmd.WebSearch -> Cat.DAILY
            is Cmd.ImageAsk -> Cat.GENERAL
            is Cmd.Stop, is Cmd.Sleep, is Cmd.ClearChat, is Cmd.Empty, is Cmd.VoiceSet, is Cmd.FaceMode, is Cmd.RemoteToggle, is Cmd.RemoteWaSummary, is Cmd.SelfCheck, is Cmd.Persona -> Cat.CHAT
            is Cmd.Ai, is Cmd.Type -> {
                if (isSmallTalk(text)) return Cat.CHAT
                val e = PersonaRouter.score(t, PersonaRouter.EDITH_KW); val f = PersonaRouter.score(t, PersonaRouter.FRIDAY_KW)
                when {
                    e > 0 && e >= f -> Cat.CODING
                    f > 0 -> Cat.CONTENT
                    CONTENT_IMG.containsMatchIn(t) -> Cat.CONTENT
                    cmd is Cmd.Type -> Cat.PHONE
                    DAILY_WORDS.containsMatchIn(t) || CricbuzzLive.query(t) -> Cat.DAILY
                    else -> Cat.GENERAL
                }
            }
            else -> PersonaOwner.toolOf(cmd)?.let { PersonaOwner.catOf(it) } ?: Cat.PHONE   // v1.54: the ONE owner map
        }
    }

    data class Verdict(val owner: String, val cat: Cat, val handoff: Boolean, val line: String)

    /** [addressed] = who he is talking to (named or current). Not this persona's work → visible refusal + handoff line. */
    fun enforce(addressed: String, text: String, cmd: Cmd, allot: Map<Cat, String>, seed: Int = 0): Verdict {
        val cat = categorize(text, cmd)
        val owner = owner(cat, allot) ?: addressed
        if (owner == addressed) return Verdict(addressed, cat, false, "")
        return Verdict(owner, cat, true, McuStyle.line(addressed, McuStyle.Ev.HANDOFF_OUT, McuStyle.display(owner), seed))
    }

    /** The command the owner should actually run (EDITH gets her builder for build jobs, questions stay questions). */
    fun cmdFor(owner: String, text: String, cmd: Cmd, parse: (String) -> Cmd): Cmd {
        if (owner == Persona.EDITH && cmd is Cmd.Ai && PersonaRouter.isGeneralQuestion(text)) return cmd
        if ((cmd is Cmd.Ai || cmd is Cmd.Type) && owner != Persona.JARVIS) return PersonaRouter.cmdFor(owner, text, parse)
        if (cmd is Cmd.Type && owner == Persona.JARVIS && categorize(text, cmd) != Cat.PHONE) return Cmd.Ai(text)
        return cmd
    }
}

// ===================================================================== 3. shared memory (team log + handoff context)
object TeamLog {
    data class Entry(val at: Long, val who: String, val what: String, val note: String = "")
    const val MAX = 30
    fun add(list: List<Entry>, e: Entry): List<Entry> = (list + e.copy(what = e.what.take(120), note = e.note.take(80))).takeLast(MAX)
    fun hhmm(at: Long, tz: TimeZone = TimeZone.getTimeZone("Asia/Kolkata")): String {
        val c = Calendar.getInstance(tz).apply { timeInMillis = at }
        return "%d:%02d".format(Locale.ROOT, c.get(Calendar.HOUR_OF_DAY), c.get(Calendar.MINUTE))
    }
    /** "FRIDAY (7:10): reel ka hook likha; EDITH (7:20): python code" — last [n] entries, newest last. */
    fun promptBlock(list: List<Entry>, n: Int = 6, tz: TimeZone = TimeZone.getTimeZone("Asia/Kolkata")): String =
        list.takeLast(n).joinToString("; ") { McuStyle.display(it.who) + " (" + hhmm(it.at, tz) + "): " + it.what + (if (it.note.isNotBlank()) " → " + it.note else "") }
    fun handoffNote(from: String, to: String, text: String) = "${McuStyle.display(from)} ne ye kaam ${McuStyle.display(to)} ko diya: \"${text.take(140)}\""
    fun serialize(list: List<Entry>) = list.joinToString("\n") { listOf(it.at.toString(), it.who, esc(it.what), esc(it.note)).joinToString("\t") }
    fun parse(s: String): List<Entry> = s.lines().mapNotNull { l ->
        val p = l.split('\t'); if (p.size < 3) return@mapNotNull null
        val at = p[0].toLongOrNull() ?: return@mapNotNull null
        Entry(at, p[1], unesc(p[2]), unesc(p.getOrElse(3) { "" }))
    }
    private fun esc(s: String) = s.replace("\t", " ").replace("\n", " ")
    private fun unesc(s: String) = s
}

// ===================================================================== 4. learns him (on-device profile)
class ProfileModel {
    /** topic -> mention timestamps (ms), capped. */
    val topics = LinkedHashMap<String, MutableList<Long>>()
    val apps = LinkedHashMap<String, Int>()
    val hours = IntArray(24)
    /** video done log: (time, topic) */
    val videos = ArrayList<Pair<Long, String>>()
    /** uploads he told us about (used to infer a cadence) */
    val uploads = ArrayList<Long>()

    companion object {
        const val HALF_LIFE_DAYS = 14.0
        const val DAY = 86_400_000L
        /** keyword → topic label (Hinglish creator who teaches coding on a phone). */
        val LEXICON: List<Pair<Regex, String>> = listOf(
            "python" to "Python", "java ?script|\\bjs\\b" to "JavaScript", "react" to "React", "\\bhtml\\b" to "HTML", "\\bcss\\b" to "CSS",
            "kotlin" to "Kotlin", "\\bjava\\b(?! ?script)" to "Java", "android" to "Android", "flutter" to "Flutter", "\\bdsa\\b|data structure|algorithm" to "DSA",
            "c\\+\\+|\\bcpp\\b" to "C++", "\\bsql\\b|database" to "SQL", "termux" to "Termux", "github|\\bgit\\b" to "Git/GitHub", "node ?js|\\bnode\\b" to "Node.js",
            "machine learning|\\bml\\b|\\bai\\b|chatgpt|gemini|artificial intelligence" to "AI", "website|web ?dev|web development|landing page" to "Web dev",
            "\\bapi\\b" to "APIs", "linux" to "Linux", "hacking|cyber ?security|ethical hack" to "Cyber security", "robot|robotics|arduino|esp32" to "Robotics",
            "cricket|\\bipl\\b|match" to "Cricket", "\\btrip\\b|travel|ghumne|manali|goa" to "Travel", "\\b3d\\b|blender" to "3D", "thumbnail" to "Thumbnails",
            "shorts|\\breels?\\b" to "Shorts/Reels", "instagram|insta" to "Instagram", "youtube|subscriber|channel" to "YouTube growth",
            "video edit|editing|capcut" to "Video editing", "gaming|\\bgame\\b|bgmi|free fire" to "Gaming", "music|song|gaana" to "Music",
            "marvel|vision ?quest|iron ?man|avengers" to "Marvel")
            .map { Regex(it.first, RegexOption.IGNORE_CASE) to it.second }

        fun topicsIn(text: String): List<String> = LEXICON.filter { it.first.containsMatchIn(text) }.map { it.second }.distinct()
    }

    fun learn(text: String, now: Long, hour: Int, app: String? = null) {
        topicsIn(text).forEach { t -> topics.getOrPut(t) { ArrayList() }.let { l -> l.add(now); while (l.size > 200) l.removeAt(0) } }
        if (hour in 0..23) hours[hour]++
        if (!app.isNullOrBlank()) { val a = app.trim().lowercase(Locale.ROOT).replaceFirstChar { it.titlecase(Locale.ROOT) }; apps[a] = (apps[a] ?: 0) + 1 }
    }

    fun markVideo(topic: String, now: Long) {
        val t = topicsIn(topic).firstOrNull() ?: topic.trim().ifBlank { "Video" }.take(40)
        videos.add(now to t); while (videos.size > 300) videos.removeAt(0)
        uploads.add(now); while (uploads.size > 120) uploads.removeAt(0)
        topics.getOrPut(t) { ArrayList() }.add(now)
    }

    private fun weight(ts: List<Long>, now: Long): Double = ts.sumOf { exp(-(now - it).coerceAtLeast(0).toDouble() / DAY / HALF_LIFE_DAYS * Math.log(2.0)) }

    /** Top interests with decayed score, strongest first. */
    fun interests(now: Long, n: Int = 5): List<Pair<String, Double>> =
        topics.map { it.key to weight(it.value, now) }.filter { it.second > 0.05 }.sortedByDescending { it.second }.take(n)

    /** Topics whose mentions in the last 7 days beat the 7 days before by ≥2 (rising interest). */
    fun rising(now: Long): List<String> = topics.mapNotNull { (k, ts) ->
        val last = ts.count { now - it in 0 until 7 * DAY }; val prev = ts.count { now - it in 7 * DAY until 14 * DAY }
        if (last >= 2 && last >= prev + 2) k to (last - prev) else null
    }.sortedByDescending { it.second }.map { it.first }

    fun activeHours(n: Int = 2): List<Int> = hours.withIndex().filter { it.value > 0 }.sortedByDescending { it.value }.take(n).map { it.index }.sorted()
    fun topApps(n: Int = 3) = apps.entries.sortedByDescending { it.value }.take(n).map { it.key }

    fun videosInLast(now: Long, days: Int) = videos.filter { now - it.first in 0 until days * DAY }

    /** "is hafte aapne 3 Python videos kiye, React pe interest badh raha hai" (no honorific; caller adds the persona voice). */
    fun weeklySummary(now: Long): String {
        val parts = ArrayList<String>()
        val wk = videosInLast(now, 7)
        val vidTop = wk.groupingBy { it.second }.eachCount().maxByOrNull { it.value }?.key
        if (wk.isEmpty()) parts.add("is hafte ek bhi video mark nahi hua")
        else {
            val byTopic = wk.groupingBy { it.second }.eachCount().entries.sortedByDescending { it.value }
            val top = byTopic.first()
            parts.add(if (byTopic.size == 1) "is hafte aapne ${top.value} ${top.key} video${if (top.value > 1) "s" else ""} kiye"
                else "is hafte aapne ${wk.size} videos kiye (sabse zyada ${top.key}: ${top.value})")
        }
        rising(now).firstOrNull { it != vidTop }?.let { parts.add("$it pe interest badh raha hai") }
            ?: interests(now, 1).firstOrNull()?.let { parts.add("sabse zyada baat ${it.first} ki hui") }
        activeHours(1).firstOrNull()?.let { parts.add("aap zyada ${hourLabel(it)} active rehte ho") }
        return parts.joinToString(", ")
    }

    /** One line for prompts: interests + active time + top apps (only what was learnt on the phone). */
    fun promptLine(now: Long): String {
        val i = interests(now, 4).joinToString(", ") { it.first }
        val bits = ArrayList<String>()
        if (i.isNotBlank()) bits.add("interests: $i")
        activeHours(2).takeIf { it.isNotEmpty() }?.let { bits.add("active: " + it.joinToString("/") { h -> hourLabel(h) }) }
        topApps(2).takeIf { it.isNotEmpty() }?.let { bits.add("apps: " + it.joinToString(", ")) }
        val wk = videosInLast(now, 7).size
        if (videos.isNotEmpty()) bits.add("is hafte $wk video")
        return bits.joinToString("; ")
    }

    fun forgetTopic(t: String): Boolean = topics.remove(t) != null || videos.removeAll { it.second == t }
    fun forgetApp(a: String) = apps.remove(a) != null
    fun clear() { topics.clear(); apps.clear(); hours.fill(0); videos.clear(); uploads.clear() }
    fun isEmpty() = topics.isEmpty() && apps.isEmpty() && hours.all { it == 0 } && videos.isEmpty()

    fun hourLabel(h: Int): String = when (h) { in 5..11 -> "subah ${if (h % 12 == 0) 12 else h % 12} baje"; in 12..16 -> "dopahar ${if (h % 12 == 0) 12 else h % 12} baje"; in 17..20 -> "shaam ${h - 12} baje"; else -> "raat ${if (h % 12 == 0) 12 else h % 12} baje" }

    // ---- tiny line format (no org.json so plain JVM tests work)
    fun serialize(): String {
        val sb = StringBuilder("v1\n")
        topics.forEach { (k, v) -> sb.append("t\t").append(k).append('\t').append(v.joinToString(",")).append('\n') }
        apps.forEach { (k, v) -> sb.append("a\t").append(k).append('\t').append(v).append('\n') }
        sb.append("h\t").append(hours.joinToString(",")).append('\n')
        videos.forEach { sb.append("v\t").append(it.first).append('\t').append(it.second).append('\n') }
        sb.append("u\t").append(uploads.joinToString(",")).append('\n')
        return sb.toString()
    }
    fun load(s: String): ProfileModel {
        clear()
        s.lines().forEach { l ->
            val p = l.split('\t')
            when (p.getOrNull(0)) {
                "t" -> if (p.size >= 3) topics[p[1]] = p[2].split(',').mapNotNull { it.toLongOrNull() }.toMutableList()
                "a" -> if (p.size >= 3) apps[p[1]] = p[2].toIntOrNull() ?: 0
                "h" -> p.getOrNull(1)?.split(',')?.forEachIndexed { i, v -> if (i < 24) hours[i] = v.toIntOrNull() ?: 0 }
                "v" -> if (p.size >= 3) p[1].toLongOrNull()?.let { videos.add(it to p[2]) }
                "u" -> p.getOrNull(1)?.split(',')?.mapNotNull { it.toLongOrNull() }?.let { uploads.addAll(it) }
            }
        }
        return this
    }
}

// ===================================================================== 5. video reminder + proactive gate (fake-clock friendly)
object VideoNudge {
    enum class Level { DUE, LATE, VERY_LATE, GAP }
    /** days = Calendar.DAY_OF_WEEK values (1 = Sunday … 7 = Saturday). [atMin] = minutes after midnight. */
    data class Settings(val enabled: Boolean = true, val days: Set<Int> = (1..7).toSet(), val atMin: Int = 19 * 60, val perDay: Int = 1,
                        val lateAfterMin: Int = 120, val veryLateMin: Int = 240, val gapDays: Int = 3)
    data class State(val done: Map<String, Int> = emptyMap(), val snoozeUntil: Long = 0L, val sentLevels: Map<String, Set<Level>> = emptyMap(), val lastDoneAt: Long = 0L)
    data class Nudge(val level: Level, val text: String)

    fun dayKey(now: Long, tz: TimeZone): String { val c = Calendar.getInstance(tz).apply { timeInMillis = now }; return "%04d-%02d-%02d".format(Locale.ROOT, c.get(Calendar.YEAR), c.get(Calendar.MONTH) + 1, c.get(Calendar.DAY_OF_MONTH)) }
    private fun cal(now: Long, tz: TimeZone) = Calendar.getInstance(tz).apply { timeInMillis = now }
    fun minuteOfDay(now: Long, tz: TimeZone) = cal(now, tz).let { it.get(Calendar.HOUR_OF_DAY) * 60 + it.get(Calendar.MINUTE) }

    fun markDone(s: State, now: Long, tz: TimeZone): State { val k = dayKey(now, tz); return s.copy(done = (s.done + (k to ((s.done[k] ?: 0) + 1))).filterKeys { it >= dayKey(now - 40 * ProfileModel.DAY, tz) }, lastDoneAt = now, snoozeUntil = 0L) }
    fun snooze(s: State, now: Long, minutes: Int) = s.copy(snoozeUntil = now + minutes * 60_000L)
    fun record(s: State, now: Long, tz: TimeZone, l: Level): State { val k = dayKey(now, tz); return s.copy(sentLevels = mapOf(k to ((s.sentLevels[k] ?: emptySet()) + l))) }

    /** What FRIDAY should say now (or null). Quiet hours and the notification rate limit are checked by [Gate] separately. */
    fun decide(now: Long, tz: TimeZone, st: Settings, s: State, ideas: String = ""): Nudge? {
        if (!st.enabled) return null
        if (now < s.snoozeUntil) return null
        val k = dayKey(now, tz)
        val sent = s.sentLevels[k] ?: emptySet()
        val doneToday = (s.done[k] ?: 0) >= st.perDay
        val mod = minuteOfDay(now, tz)
        val today = cal(now, tz).get(Calendar.DAY_OF_WEEK)
        if (!doneToday && today in st.days && mod >= st.atMin) {
            val late = mod - st.atMin
            val lvl = when { late >= st.veryLateMin -> Level.VERY_LATE; late >= st.lateAfterMin -> Level.LATE; else -> Level.DUE }
            // escalate gently: each level at most once a day; never re-send a lower level after a higher one
            if (lvl !in sent && sent.none { it.ordinal > lvl.ordinal && it != Level.GAP }) return Nudge(lvl, text(lvl, ideas, 0))
            return null
        }
        // "bhool gaya": no video for gapDays (even on non-cadence days), once a day, after the usual time
        if (s.lastDoneAt > 0 && !doneToday && Level.GAP !in sent && mod >= st.atMin) {
            val gap = ((now - s.lastDoneAt) / ProfileModel.DAY).toInt()
            if (gap >= st.gapDays) return Nudge(Level.GAP, McuStyle.line(Persona.FRIDAY, McuStyle.Ev.NUDGE_GAP, gap.toString(), 0))
        }
        return null
    }

    fun text(l: Level, ideas: String, seed: Int): String = McuStyle.line(Persona.FRIDAY, when (l) {
        Level.DUE -> McuStyle.Ev.NUDGE_DUE; Level.LATE -> McuStyle.Ev.NUDGE_LATE; Level.VERY_LATE -> McuStyle.Ev.NUDGE_VERY_LATE; Level.GAP -> McuStyle.Ev.NUDGE_GAP
    }, ideas, seed)

    /** Infer a cadence from upload times he told JARVIS: weekdays he usually posts + typical hour (reminder 1 h before). */
    fun infer(uploads: List<Long>, tz: TimeZone): Settings? {
        if (uploads.size < 3) return null
        val sorted = uploads.sorted()
        val gaps = sorted.zipWithNext { a, b -> (b - a).toDouble() / ProfileModel.DAY }.filter { it > 0.2 }.sorted()
        val median = if (gaps.isEmpty()) 1.0 else gaps[gaps.size / 2]
        val perWeek = (7.0 / median).roundToInt().coerceIn(1, 7)
        val dows = sorted.map { cal(it, tz).get(Calendar.DAY_OF_WEEK) }.groupingBy { it }.eachCount().entries.sortedByDescending { it.value }
        val days = if (perWeek >= 6) (1..7).toSet() else dows.take(perWeek).map { it.key }.toSet()
        val mins = sorted.map { minuteOfDay(it, tz) }.sorted()
        val at = (mins[mins.size / 2] - 60).coerceIn(6 * 60, 22 * 60)
        return Settings(true, days, (at / 15) * 15, 1, gapDays = max(2, (median * 2).roundToInt()))
    }

    fun describe(st: Settings): String {
        val names = listOf("", "Ravi", "Som", "Mangal", "Budh", "Guru", "Shukra", "Shani")
        val d = if (st.days.size == 7) "Roz" else st.days.sorted().joinToString(", ") { names[it] }
        return "$d ${hm(st.atMin)} baje, ${st.perDay} video"
    }
    fun hm(m: Int): String { val h = m / 60; val mm = m % 60; return "%d:%02d %s".format(Locale.ROOT, if (h % 12 == 0) 12 else h % 12, mm, if (h < 12) "AM" else "PM") }
}

/** Battery-friendly notification gate: quiet hours + max per day + minimum gap (shared by every proactive ping). */
object Gate {
    data class Config(val quietStart: Int = 23, val quietEnd: Int = 7, val maxPerDay: Int = 5, val minGapMin: Int = 45)
    data class State(val day: String = "", val count: Int = 0, val lastAt: Long = 0L)

    fun inQuiet(hour: Int, c: Config) = if (c.quietStart == c.quietEnd) false else if (c.quietStart < c.quietEnd) hour in c.quietStart until c.quietEnd else hour >= c.quietStart || hour < c.quietEnd
    /** [urgent] = critical battery: ignores the gap and the daily cap, still respects quiet hours unless [critical]. */
    fun allow(now: Long, tz: TimeZone, c: Config, s: State, urgent: Boolean = false, critical: Boolean = false): Boolean {
        val hour = Calendar.getInstance(tz).apply { timeInMillis = now }.get(Calendar.HOUR_OF_DAY)
        if (inQuiet(hour, c) && !critical) return false
        if (urgent) return true
        val day = VideoNudge.dayKey(now, tz)
        val count = if (s.day == day) s.count else 0
        if (count >= c.maxPerDay) return false
        if (s.lastAt > 0 && now - s.lastAt < c.minGapMin * 60_000L) return false
        return true
    }
    fun sent(now: Long, tz: TimeZone, s: State): State { val day = VideoNudge.dayKey(now, tz); return State(day, (if (s.day == day) s.count else 0) + 1, now) }
}

/** JARVIS's own proactive pings (pure decisions; Android reads battery/weather/cricket). */
object Proactive {
    data class Config(val battery: Boolean = true, val batteryAt: Int = 15, val morning: Boolean = true, val morningMin: Int = 8 * 60,
                      val tips: Boolean = true, val tipMin: Int = 16 * 60, val weekly: Boolean = true)
    data class State(val batteryWarned: Boolean = false, val morningDay: String = "", val tipDay: String = "", val weeklyKey: String = "")

    /** Low battery: once per drop below the threshold; re-armed when charging or back above +10%. */
    fun battery(level: Int, charging: Boolean, c: Config, s: State): Pair<Boolean, State> {
        if (!c.battery || level < 0) return false to s
        if (charging || level > c.batteryAt + 10) return false to s.copy(batteryWarned = false)
        if (level <= c.batteryAt && !s.batteryWarned) return true to s.copy(batteryWarned = true)
        return false to s
    }
    fun morningDue(now: Long, tz: TimeZone, c: Config, s: State): Boolean {
        if (!c.morning) return false
        val m = VideoNudge.minuteOfDay(now, tz)
        return s.morningDay != VideoNudge.dayKey(now, tz) && m >= c.morningMin && m < c.morningMin + 180
    }
    fun tipDue(now: Long, tz: TimeZone, c: Config, s: State) = c.tips && s.tipDay != VideoNudge.dayKey(now, tz) && VideoNudge.minuteOfDay(now, tz) >= c.tipMin
    /** Weekly summary: Sunday after 6 PM, once per ISO week. */
    fun weeklyDue(now: Long, tz: TimeZone, c: Config, s: State): Boolean {
        if (!c.weekly) return false
        val cal = Calendar.getInstance(tz).apply { timeInMillis = now }
        val key = "${cal.get(Calendar.YEAR)}-w${cal.get(Calendar.WEEK_OF_YEAR)}"
        return cal.get(Calendar.DAY_OF_WEEK) == Calendar.SUNDAY && cal.get(Calendar.HOUR_OF_DAY) >= 18 && s.weeklyKey != key
    }
    fun weekKey(now: Long, tz: TimeZone) = Calendar.getInstance(tz).apply { timeInMillis = now }.let { "${it.get(Calendar.YEAR)}-w${it.get(Calendar.WEEK_OF_YEAR)}" }

    fun morningText(weather: String?, cricket: String?, videoPlan: String?, seed: Int = 0): String {
        val bits = ArrayList<String>()
        weather?.takeIf { it.isNotBlank() }?.let { bits.add(it) }
        videoPlan?.takeIf { it.isNotBlank() }?.let { bits.add(it) }
        cricket?.takeIf { it.isNotBlank() }?.let { bits.add("Cricket: $it") }
        if (bits.isEmpty()) bits.add("Aaj ka din aapka hai.")
        return McuStyle.line(Persona.JARVIS, McuStyle.Ev.MORNING, bits.joinToString(" "), seed)
    }
}

/** Local video idea + tip bank by interest (no quota). */
object IdeaBank {
    private val IDEAS = mapOf(
        "Python" to listOf("Phone pe Python se 5 minute mein calculator", "Python ke 3 tricks jo beginners nahi jaante", "Pydroid se mini game banao"),
        "JavaScript" to listOf("JavaScript ka ek one-liner jo life easy kare", "Phone pe JS se to-do app"),
        "React" to listOf("React useState 60 second mein", "Phone se React app kaise banaye"),
        "HTML" to listOf("Sirf HTML se portfolio page", "HTML ke 5 tags jo koi use nahi karta"),
        "CSS" to listOf("CSS se glowing button 30 sec mein", "Flexbox ek Short mein"),
        "Android" to listOf("Phone pe hi Android app banao (no PC)", "Android ke hidden developer options"),
        "AI" to listOf("Free AI tools jo coders ko pata hone chahiye", "Gemini API se apna chatbot phone pe"),
        "Termux" to listOf("Termux ke 5 commands jo pro banaye", "Termux mein Python setup"),
        "Robotics" to listOf("Phone se Arduino robot control", "ESP32 + phone = smart light"),
        "Web dev" to listOf("Phone se website free mein live karo", "Landing page 10 minute challenge"),
        "Git/GitHub" to listOf("Phone se GitHub pe code push", "Git ke 3 commands roz kaam aayenge"))
    private val GENERIC = listOf("Phone pe coding ka ek mistake jo sab karte hain", "1 minute coding challenge", "Coding Short: ek bug aur uska fix", "Mere phone ka coding setup tour")

    fun ideas(interests: List<String>, n: Int = 3, seed: Int = 0): List<String> {
        val pool = interests.flatMap { IDEAS[it] ?: emptyList() } + GENERIC
        if (pool.isEmpty()) return GENERIC.take(n)
        return (0 until min(n, pool.size)).map { pool[(seed + it * 7) % pool.size] }.distinct()
    }
    private val TIPS = mapOf(
        "Python" to "Python mein list comprehension se loops chhote ho jaate hain: [x*2 for x in nums]",
        "JavaScript" to "JS mein === use karo, == type badal deta hai",
        "React" to "React mein key prop list items ko stable rakhta hai — index mat use karo agar list badalti hai",
        "CSS" to "CSS gap property flex aur grid dono mein margin hacks bacha deti hai",
        "Git/GitHub" to "git commit se pehle git diff --staged dekh lo",
        "Android" to "Android 14+ pe foreground service ka type declare karna zaroori hai",
        "AI" to "Gemini free key pe ek minute mein ~15 request hi — batch karke poocho")
    fun tip(interests: List<String>, seed: Int = 0): String {
        val hits = interests.mapNotNull { TIPS[it] }
        return if (hits.isNotEmpty()) hits[seed % hits.size] else "Roz 20 minute coding practice > hafte mein ek baar 3 ghante"
    }
}

// ===================================================================== 6. multi-step agent planner
object AgentPlanner {
    enum class Status { WAIT, RUN, DONE, FAIL, ASK, SKIP }
    data class Step(val index: Int, val text: String, val cmd: Cmd, val persona: String, val cat: RoleBook.Cat, val confirm: Boolean, val draft: Boolean,
                    var status: Status = Status.WAIT, var note: String = "")

    private val DRAFT = Regex("\\b(?:draft|likh ke rakh|likhke rakh|ready rakh|taiyar kar|tayyar kar|compose)\\b", RegexOption.IGNORE_CASE)

    /** Outward / sensitive actions confirm first (existing rule: nothing leaves the phone without his yes). */
    fun needsConfirm(c: Cmd, draft: Boolean): Boolean {
        val old = when (c) {
            is Cmd.SendLast -> true
            is Cmd.WaMessage -> !draft          // calls already confirm through PowerPack.confirmCall
            is Cmd.GenImage -> c.via != null
            is Cmd.Gen3D -> c.via != null
            else -> false
        }
        if (c is Cmd.WaMessage && draft) return false   // a draft never leaves the phone
        // v1.53: one central RiskPolicy (Kam = message to a saved contact goes on the first command; Har baar = exactly the old rule)
        val act = when (c) { is Cmd.GenImage -> if (c.via != null) RiskPolicy.Act.MSG_SAVED else RiskPolicy.Act.CREATOR_EDIT
            is Cmd.Gen3D -> if (c.via != null) RiskPolicy.Act.MSG_SAVED else RiskPolicy.Act.CREATOR_EDIT
            else -> RiskPolicy.forCmd(c) }
        return RiskPolicy.shouldAsk(act, old)
    }

    /** Draft request ("mummy ko message draft kar") → a WhatsApp message step that never auto-sends. */
    private val DRAFT_TO = Regex("^(.+?)\\s+(?:ko|ke liye)\\s+(?:ek\\s+)?(?:message|msg|messege|massage|sms|whatsapp)\\s+(?:ka\\s+)?(?:draft|likh ke rakh|likhke rakh|ready rakh|taiyar kar|tayyar kar|compose)", RegexOption.IGNORE_CASE)
    fun parseStep(t: String, parse: (String) -> Cmd): Cmd {
        DRAFT_TO.find(t.trim())?.let { m -> return Cmd.WaMessage(m.groupValues[1].trim(), null) }
        return parse(t)
    }

    /** Splits [text] into ≥2 steps with the owner persona of each (strict roles), or null. */
    fun plan(text0: String, allot: Map<RoleBook.Cat, String>, parse: (String) -> Cmd): List<Step>? {
        val text = HonestGuard.stripAddress(IshaAlias.toEdith(text0))   // v1.67.1: "Friday, call mummy" is ONE ask, never "1. Friday  2. call mummy"
        val chain: (String) -> Cmd = { s -> val c = parseStep(s, parse); if (c is Cmd.WaMessage && DRAFT.containsMatchIn(s)) c else PersonaRouter.chainParse(s, parse) }
        val all = MultiStep.split(text, chain) ?: return null
        val raw = all.filterNot { Regex("^\\s*(?:hey |hi |ok |oye |arre |suno )?(?:edith|jarvis|friday)\\s*[,:;!.?]*\\s*$", RegexOption.IGNORE_CASE).matches(it.text) }   // v1.67.1: a bare name is never a task
        if (raw.size != all.size && raw.size < 2) return null
        return raw.mapIndexed { i, s ->
            val named = PersonaRouter.explicit(s.text)
            val body = named?.second ?: s.text
            val cmd = if (s.cmd is Cmd.Persona) parse(body).let { if (it is Cmd.Ai || it is Cmd.Type) Cmd.Ai(body) else it } else s.cmd
            val draft = cmd is Cmd.WaMessage && DRAFT.containsMatchIn(s.text)
            val cat = RoleBook.categorize(body, cmd)
            val owner = RoleBook.owner(cat, allot) ?: named?.first ?: Persona.JARVIS
            Step(i, s.text, RoleBook.cmdFor(owner, body, cmd, parse), owner, cat, needsConfirm(cmd, draft), draft)
        }
    }

    fun icon(s: Status) = when (s) { Status.WAIT -> "⏳"; Status.RUN -> "▶️"; Status.DONE -> "✅"; Status.FAIL -> "❌"; Status.ASK -> "🔒"; Status.SKIP -> "⏭️" }
    fun checklist(steps: List<Step>) = steps.joinToString("\n") { "${icon(it.status)} ${it.index + 1}. ${McuStyle.display(it.persona)}: ${it.text}" + (if (it.note.isNotBlank()) " — ${it.note}" else "") }
}

// ===================================================================== 7. hands-free voice chat state machine
/**
 * Hands-free voice chat loop (v1.21), v1.33 "reliable": the phone recognizer on budget Samsungs throws BUSY/CLIENT errors right after TTS,
 * which used to leave the loop "listening" with no recognizer running (silent dead end). Now:
 *  - recognizer errors are retried with a short backoff (not counted as "you said nothing"); [maxErrors] in a row → pause with a clear line
 *  - silence: 4 tries (was 2) — the 2nd silence shows a nudge ("bolo, sun raha hoon") instead of quitting
 *  - echo guard: the mic hearing JARVIS's own reply right after it spoke is ignored (no reply-to-itself loops)
 *  - thinking watchdog: 12 s → "net slow hai" on screen, 30 s → says so and listens again (never stuck on 💭)
 */
class VoiceLoop(val maxMisses: Int = 4, val maxErrors: Int = 3, val slowMs: Long = 12_000, val giveUpMs: Long = 30_000) {
    enum class S { OFF, LISTENING, THINKING, SPEAKING, PAUSED }
    sealed class Ev {
        object Start : Ev(); object Tap : Ev(); object Stop : Ev(); object Miss : Ev(); object ReplyStarted : Ev(); object ReplyDone : Ev(); object Idle : Ev()
        data class Heard(val text: String, val at: Long = 0L) : Ev()
        /** recognizer error (code = SpeechRecognizer.ERROR_*); [network] = network/server error */
        data class Error(val code: Int, val network: Boolean = false) : Ev()
        /** clock tick while thinking (ms since epoch) */
        data class Tick(val now: Long) : Ev()
    }
    enum class Act { LISTEN, STOP_LISTEN, STOP_TTS, HANDLE, SAY_BYE, SAY_PAUSE, NUDGE, RETRY_LISTEN, SHOW_SLOW, SAY_TIMEOUT, SAY_MIC_TROUBLE }

    var state = S.OFF; private set
    var misses = 0; private set
    var errors = 0; private set
    var lastHeard = ""; private set
    var thinkingSince = 0L; private set
    private var slowShown = false
    private var lastReply = ""
    private var replyEndAt = 0L

    companion object {
        private val STOP = Regex("^(?:bas|bas karo|band karo|ruko|stop|chup|chup ho jao|bye|bye bye|goodbye|alvida|exit|baad mein baat karte hain|ok bye|thik hai bye|theek hai bye)(?:\\s+(?:jarvis|friday|edith|boss|sir|yaar|bhai))*$")
        fun isStop(t: String) = STOP.matches(t.lowercase(Locale.ROOT).replace(Regex("[^a-z ]"), " ").replace(Regex("\\s+"), " ").trim())
        private fun words(t: String) = t.lowercase(Locale.ROOT).replace(Regex("[^\\p{L}\\p{N} ]"), " ").split(Regex("\\s+")).filter { it.length >= 2 }
        /** true when [heard] is mostly the words JARVIS just spoke (the mic picked up the speaker). */
        fun isEcho(heard: String, reply: String): Boolean {
            val h = words(heard); if (h.size < 3 || reply.isBlank()) return false
            val r = words(reply).toSet()
            return h.count { it in r } >= (h.size * 0.7)
        }
        /** retry delay after a recognizer error */
        fun backoffMs(errors: Int, network: Boolean): Long = if (network) 1500L * errors else 350L * errors
        const val ECHO_WINDOW_MS = 2500L
    }

    /** What JARVIS said last (for the echo guard) and when it finished speaking. */
    fun noteReply(text: String) { lastReply = text }
    fun markReplyEnd(at: Long) { replyEndAt = at }

    private fun think(at: Long) { state = S.THINKING; thinkingSince = at; slowShown = false }

    fun on(e: Ev): List<Act> {
        val out = ArrayList<Act>()
        when (e) {
            Ev.Start -> { misses = 0; errors = 0; state = S.LISTENING; out += Act.LISTEN }
            Ev.Stop -> { if (state == S.SPEAKING) out += Act.STOP_TTS; if (state == S.LISTENING) out += Act.STOP_LISTEN; state = S.OFF }
            Ev.Tap -> when (state) {
                S.SPEAKING, S.THINKING -> { out += Act.STOP_TTS; state = S.LISTENING; misses = 0; out += Act.LISTEN }   // barge-in
                S.LISTENING -> { out += Act.STOP_LISTEN; state = S.PAUSED }
                S.PAUSED, S.OFF -> { misses = 0; errors = 0; state = S.LISTENING; out += Act.LISTEN }
            }
            is Ev.Heard -> if (state == S.LISTENING || state == S.PAUSED) {
                if (e.at > 0 && replyEndAt > 0 && e.at - replyEndAt in 0..ECHO_WINDOW_MS && isEcho(e.text, lastReply)) { state = S.LISTENING; out += Act.LISTEN; return out }
                lastHeard = e.text; misses = 0; errors = 0
                if (isStop(e.text)) { state = S.OFF; out += Act.SAY_BYE } else { think(e.at); out += Act.HANDLE }
            }
            Ev.Miss -> if (state == S.LISTENING) {
                misses++; errors = 0
                if (misses >= maxMisses) { state = S.PAUSED; out += Act.SAY_PAUSE } else if (misses == 2) out += Act.NUDGE else out += Act.LISTEN
            }
            is Ev.Error -> if (state == S.LISTENING) {
                errors++
                if (errors > maxErrors) { state = S.PAUSED; errors = 0; out += Act.SAY_MIC_TROUBLE } else out += Act.RETRY_LISTEN
            }
            is Ev.Tick -> if (state == S.THINKING && thinkingSince > 0) {
                val el = e.now - thinkingSince
                if (el >= giveUpMs) { state = S.LISTENING; out += Act.SAY_TIMEOUT }
                else if (el >= slowMs && !slowShown) { slowShown = true; out += Act.SHOW_SLOW }
            }
            Ev.ReplyStarted -> if (state == S.THINKING || state == S.LISTENING) state = S.SPEAKING
            Ev.ReplyDone, Ev.Idle -> if (state == S.SPEAKING || state == S.THINKING) { state = S.LISTENING; out += Act.LISTEN }   // follow-up without re-tapping
        }
        return out
    }
}

// ===================================================================== voice/chat commands for the ecosystem
object McuCommands {
    enum class Op { VOICE_CHAT, VIDEO_DONE, SUMMARY, PROFILE, ROLES, REMINDER, HUB, IDEAS }
    private val RULES: List<Pair<Regex, Op>> = listOf(
        "^(?:voice chat|voice mode|baat karte hain|baat karein|baatein karo|hands ?free|bol ke baat|chalo baat karte|conversation mode|talk mode)(?:\\s+(?:shuru|start|on|chalu))?(?:\\s+(?:karo|kar|kar do))?$" to Op.VOICE_CHAT,
        "^(?:aaj ka |aj ka )?video (?:ho gaya|hogaya|bana liya|done|upload ho gaya|upload kar diya|daal diya|post kar diya)$|^(?:video done|maine video (?:bana liya|upload kar diya|daal diya))$" to Op.VIDEO_DONE,
        "^(?:is hafte ka |weekly )?(?:summary|recap|report) (?:do|batao|dikhao|sunao)$|^(?:mera|meri) (?:hafte|week) (?:ka|ki) (?:summary|report)(?: batao)?$|^is hafte (?:maine )?kya kiya$" to Op.SUMMARY,
        "^(?:mere baare mein|mere bare me|mere baare me|mujhe kya pasand hai|meri pasand)(?: kya (?:jaante|jante) ho| batao| kya pata hai| dikhao)?$|^(?:tum|aap) mere baare mein kya jaante ho$" to Op.PROFILE,
        "^(?:kaam ka batwara|kaam ka bantwara|roles?|kaun kya karega|kaam allot)(?: dikhao| kholo| badlo| settings)?$" to Op.ROLES,
        "^(?:video (?:reminder|yaad dilana)|reminder setup|video ka time set)(?: lagao| set karo| kholo| setup)?$" to Op.REMINDER,
        "^(?:mcu|mcu team|team|ecosystem|mcu ecosystem)(?: kholo| dikhao)?$" to Op.HUB,
        "^(?:video (?:ideas?|topic)|aaj kya video banaun|kis topic pe video banaun|video ke liye idea)(?: do| batao)?$" to Op.IDEAS)
        .map { Regex(it.first) to it.second }

    fun match(text: String): Op? {
        val t = text.lowercase(Locale.ROOT).replace(Regex("[^a-z0-9 ]"), " ").replace(Regex("\\s+"), " ").trim()
            .replace(Regex("^(?:jarvis|friday|edith|hey jarvis|ok jarvis)\\s+"), "")
        return RULES.firstOrNull { it.first.matches(t) }?.second
    }
}
