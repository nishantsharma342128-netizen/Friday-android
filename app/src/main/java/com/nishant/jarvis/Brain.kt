package com.nishant.jarvis

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.abs
import kotlin.math.floor

/**
 * v1.16 "General intelligence in all three AIs" — the pure, unit-tested half of the brain.
 * Calc (local maths, 0 AI calls), BrainParser (memory / calculator / photo / device intents), LongMemory ("yaad rakhna" facts),
 * ConvoMemory (per-persona multi-turn context, trimmed + summarised), AnswerCache, LiveInfo (free keyless fallback chain:
 * Gemini Google-Search grounding → DuckDuckGo Instant Answer → Wikipedia REST), QuotaMeter, SpeakShort, BrainPrompt.
 * The Android orchestration lives in BrainEngine.kt.
 */

// ---------------------------------------------------------------------------------------------------------------- calculator
object Calc {
    class CalcError(msg: String) : Exception(msg)

    private val WORDS = listOf(
        Regex("\\b(?:multiplied by|multiply by|multiply|guna|gunaa|into|times|x)\\b") to " * ",
        Regex("\\b(?:divided by|divide by|divide|bhaag|bhag|by)\\b") to " / ",
        Regex("\\b(?:plus|jod|jodo|add|aur)\\b") to " + ",
        Regex("\\b(?:minus|ghata|ghatao|subtract|less)\\b") to " - ",
        Regex("\\b(?:to the power of|to the power|power of|ki power|power|raised to)\\b") to " ^ ",
        Regex("\\bpi\\b") to " pi ")

    /** "25 guna 4 kitna hota hai" → "25 * 4"; null when the text is not pure maths. */
    fun normalize(text0: String): String? {
        var t = " " + text0.lowercase(Locale.ROOT).replace('×', '*').replace('÷', '/').replace('−', '-').replace("√", " sqrt ") + " "
        if (!Regex("\\d").containsMatchIn(t)) return null
        t = t.replace(Regex("(\\d),(\\d{2,3})"), "$1$2").replace(Regex("(\\d),(\\d{2,3})"), "$1$2")
        // fillers
        t = t.replace(Regex("\\b(?:kitna|kitni|kitne|hota|hoti|hote|hai|hain|hoga|hogi|kya|what|is|whats|what's|calculate|calculation|calc|hisab|hisaab|karo|kar do|kardo|batao|bata do|bolo|solve|equals|equal to|the|value|of the|answer|jawab|please|plz|zara|jarvis|friday|edith|boss|ka jawab|ka answer)\\b"), " ")
            .replace("=", " ").replace("?", " ")
        // percentages: "20% of 500", "20 percent of 500", "500 ka 20 percent"
        t = t.replace(Regex("(\\d+(?:\\.\\d+)?)\\s*(?:%|percent|pratishat|pratisat)\\s*(?:of|ka|ki|ke)?\\s*(\\d+(?:\\.\\d+)?)"), " ($1 / 100 * $2) ")
        t = t.replace(Regex("(\\d+(?:\\.\\d+)?)\\s*(?:ka|ki|ke)\\s*(\\d+(?:\\.\\d+)?)\\s*(?:%|percent|pratishat|pratisat)"), " ($2 / 100 * $1) ")
        t = t.replace(Regex("(?:square root|sq root|sqrt|underroot|under root|vargmool)\\s*(?:of|ka)?\\s*(\\d+(?:\\.\\d+)?)"), " sqrt($1) ")
        t = t.replace(Regex("(\\d+(?:\\.\\d+)?)\\s*(?:ka|ki|ke)\\s*(?:square root|sqrt|underroot|under root|vargmool)"), " sqrt($1) ")
        t = t.replace(Regex("(\\d+(?:\\.\\d+)?)\\s*(?:ka|ki|ke)?\\s*(?:square|squared|varg)\\b"), " ($1 ^ 2) ")
        t = t.replace(Regex("(\\d+(?:\\.\\d+)?)\\s*(?:ka|ki|ke)?\\s*(?:cube|cubed|ghan)\\b"), " ($1 ^ 3) ")
        for ((r, op) in WORDS) t = t.replace(r, op)
        t = t.replace(Regex("\\b(?:ka|ki|ke|se|me|mein|mai|ko)\\b"), " ")
        t = t.replace(Regex("\\s+"), " ").trim()
        if (t.isEmpty()) return null
        if (!Regex("^[0-9+\\-*/^%().\\s]*(?:(?:sqrt|sin|cos|tan|log|ln|pi)[0-9+\\-*/^%().\\s]*)*$").matches(t)) return null
        val ops = Regex("[+\\-*/^%]|sqrt|sin|cos|tan|log|ln").findAll(t).count()
        if (ops == 0) return null
        if (Regex("^[+\\-]?\\d+(?:\\.\\d+)?$").matches(t.replace(" ", ""))) return null
        return t
    }

    fun eval(expr: String): Double = P(expr.replace(" ", "")).run()

    private class P(val s: String) {
        var i = 0
        fun run(): Double { val v = sum(); if (i != s.length) throw CalcError("bad at $i"); if (v.isNaN() || v.isInfinite()) throw CalcError("undefined"); return v }
        fun sum(): Double { var v = prod(); while (i < s.length && (s[i] == '+' || s[i] == '-')) { val o = s[i++]; val r = prod(); v = if (o == '+') v + r else v - r }; return v }
        fun prod(): Double {
            var v = pow()
            while (i < s.length && (s[i] == '*' || s[i] == '/' || s[i] == '%')) {
                val o = s[i++]; val r = pow()
                v = when (o) { '*' -> v * r; '/' -> { if (r == 0.0) throw CalcError("zero se divide"); v / r }; else -> v % r }
            }
            return v
        }
        fun pow(): Double { val b = unary(); if (i < s.length && s[i] == '^') { i++; return Math.pow(b, pow()) }; return b }
        fun unary(): Double { if (i < s.length && s[i] == '-') { i++; return -unary() }; if (i < s.length && s[i] == '+') { i++; return unary() }; return atom() }
        fun atom(): Double {
            if (i >= s.length) throw CalcError("end")
            if (s[i] == '(') { i++; val v = sum(); if (i >= s.length || s[i] != ')') throw CalcError(")"); i++; return v }
            for (f in listOf("sqrt", "sin", "cos", "tan", "log", "ln", "pi")) if (s.startsWith(f, i)) {
                i += f.length
                if (f == "pi") return Math.PI
                val a = unary()
                return when (f) { "sqrt" -> { if (a < 0) throw CalcError("negative root"); Math.sqrt(a) }; "sin" -> Math.sin(Math.toRadians(a)); "cos" -> Math.cos(Math.toRadians(a))
                    "tan" -> Math.tan(Math.toRadians(a)); "log" -> Math.log10(a); else -> Math.log(a) }
            }
            val st = i
            while (i < s.length && (s[i].isDigit() || s[i] == '.')) i++
            if (st == i) throw CalcError("number expected at $i")
            return s.substring(st, i).toDoubleOrNull() ?: throw CalcError("bad number")
        }
    }

    fun fmt(d: Double): String {
        if (abs(d - Math.rint(d)) < 1e-9 && abs(d) < 1e15) return String.format(Locale.ENGLISH, "%d", Math.rint(d).toLong())
        val s = String.format(Locale.ENGLISH, "%.6f", d).trimEnd('0').trimEnd('.')
        return s
    }

    fun pretty(expr: String): String = expr.replace("*", "×").replace("/", "÷").replace(Regex("\\s+"), " ").trim()

    /** Full local answer, or null when it is not maths. */
    fun answer(text: String): String? {
        val e = normalize(text) ?: return null
        return try { "${pretty(e)} = ${fmt(eval(e))}" } catch (x: CalcError) { if (x.message?.contains("zero") == true) "Zero se divide nahi hota, Boss. Ye undefined hai." else null }
    }
}

// ---------------------------------------------------------------------------------------------------------------- intents
object BrainParser {
    private val REMEMBER = listOf(
        Regex("^(?:ye |yeh |ek baat )?(?:yaad|yad) rakh(?:na|o|iye|ega|e|ein|lo|le)?(?:\\s+(?:ki|ke|k|that))?\\s+(.{3,})$"),
        Regex("^(.{3,}?)\\s+(?:ye |yeh |isko |ise )?(?:yaad|yad) rakh(?:na|o|iye|ega|ein|lo|le)?$"),
        Regex("^(?:please )?remember(?: that)?\\s+(.{3,})$"),
        Regex("^(?:note kar lo|note karlo|dhyan rakhna)(?:\\s+(?:ki|ke))?\\s+(.{3,})$"))
    private val RECALL = Regex("^(?:(?:tumhe |tujhe |aapko |tum ko )?(?:mere|meri|mera) (?:baare|bare) (?:mein|mai|me|main) (?:kya|kya kya) (?:yaad|yad|pata|jaante|jante|jaanti|janti|maloom)(?: hai| ho| hain)?|(?:tumhe |tujhe |aapko )?kya kya (?:yaad|yad) hai(?: mere (?:baare|bare) (?:mein|mai|me))?|(?:tumhe |tujhe |aapko )?kya (?:yaad|yad) hai mere (?:baare|bare) (?:mein|mai|me)|what do you (?:remember|know) about me|(?:meri |apni )?memory (?:dikhao|batao|kholo|dikha do)|yaad (?:wali|rakhi) (?:baatein|baaten|cheezein) (?:dikhao|batao)|memory)$")
    private val FORGET = listOf(
        Regex("^(?:ye |yeh )?(?:bhool|bhul|bhoolo|bhulo) ja(?:o|ao|na|iye|aiye)?(?:\\s+(?:ki|ke|k|that))\\s+(.{2,})$"),
        Regex("^(?:ye |yeh )?(?:bhool|bhul) ja(?:o|ao|na|iye)\\s+(.{2,})$"),
        Regex("^(.{2,}?)\\s+(?:wali baat |wala |wali |ko )?(?:bhool|bhul) ja(?:o|ao|na|iye)$"),
        Regex("^(?:forget|forget that|forget about)\\s+(.{2,})$"),
        Regex("^(?:memory se|yaad se)\\s+(.{2,}?)\\s+(?:hata do|hatao|delete karo|delete kar do|mita do)$"))
    private val FORGET_ALL = Regex("^(?:mere (?:baare|bare) (?:mein|mai|me) sab(?: kuch)? (?:bhool|bhul) ja(?:o|ao)|saari memory (?:delete|clear|saaf|mita)(?: karo| kar do| do)?|memory (?:delete|clear|saaf)(?: karo| kar do)?|forget everything about me)$")
    private val PHOTO = Regex("\\b(?:photo|foto|image|pic|picture|tasveer|tasvir|pik)\\b(?: (?:ko|ke|me|mein|mai|main))?.*\\b(?:kya hai|kya he|kya dikh\\w*|batao|bata do|dekho|dekh ke|dekhkar|dekh kar|samjhao|analy[sz]e|pehchano|pahchano|identify|what is|what's|whats in|explain|describe|check karo|padho|solve)\\b|\\bwhat(?:'s| is) in (?:this|the|my) (?:photo|image|picture|pic)\\b")
    private val CAMERA = Regex("\\b(?:camera|kamera|click kar|kheench|kheech|khinch)\\b")
    private val DEVICE = Regex("^(?:mera |meri |is )?(?:phone|mobile)?\\s*(?:ka |ki |ke )?(?:android version|kaun sa android|konsa android|model|model kya hai|kaun sa phone|konsa phone|storage|ram|memory kitni|specs?|specification)(?: kya hai| kitna hai| kitni hai| batao| kya h| bacha hai| bachi hai| kitna bacha hai| kitni bachi hai)?$|^(?:kitna|kitni) (?:storage|space|ram)(?: bacha| bachi| hai| khali)?(?: hai)?$|^(?:mera|mere) phone (?:ka|ki|ke) (?:details?|specs?|jaankari)(?: batao)?$")

    fun cleanFact(f: String) = f.trim().trimEnd('.', '!', ' ').replace(Regex("\\s+"), " ")

    /** Pure: returns a brain command or null. Called early by CommandParser. */
    fun parse(raw: String): Cmd? {
        val t = raw.lowercase(Locale.ROOT).replace(Regex("[!?।]"), " ").replace(Regex("^(?:(?:hey|ok|oye|jarvis|friday|edith|boss)[ ,]+)+"), "").replace(Regex("\\s+"), " ").trim().trimEnd('.', ',')
        if (t.isEmpty()) return null
        if (FORGET_ALL.matches(t)) return Cmd.Forget("*")
        if (RECALL.matches(t)) return Cmd.Recall
        if (!Regex("(?:yaad|yad) dila|remind").containsMatchIn(t)) for (r in REMEMBER) r.find(t)?.let { m ->
            val f = cleanFact(m.groupValues[1]); if (f.split(' ').size >= 2 || f.length >= 6) return Cmd.Remember(f)
        }
        if (t != "bhool jao" && t != "sab bhool jao") for (r in FORGET) r.find(t)?.let { m -> val f = cleanFact(m.groupValues[1]); if (f.isNotBlank() && f != "sab" && f != "sab kuch") return Cmd.Forget(f) }
        if (PHOTO.containsMatchIn(t) && t.split(' ').size <= 16 && !Regex("\\b(?:banao|bana do|banado|bana de|generate|create|draw|bhejo|bhej do|bhejdo|send|share|kheencho|kheecho|khicho|selfie lo|photo lo|photo khicho|wallpaper|edit karo)\\b").containsMatchIn(t))
            return Cmd.ImageAsk(question(raw), CAMERA.containsMatchIn(t))
        if (DEVICE.matches(t)) return Cmd.DeviceInfo
        if (Calc.answer(t) != null) return Cmd.Maths(raw.trim())
        return null
    }

    /** The question to ask about the photo ("is photo mein kya hai" → default). */
    fun question(raw: String): String {
        val t = raw.trim()
        return if (Regex("^(?:is|iss|ye|yeh|this)?\\s*(?:photo|image|pic|picture|tasveer)\\s*(?:mein|me|mai|main|ko)?\\s*(?:kya hai|kya he|dekho|dekh ke batao|batao|what is this)?\\s*[?]?$", RegexOption.IGNORE_CASE).matches(t)) "Is photo mein kya hai? Short mein samjhao." else t
    }
}

// ---------------------------------------------------------------------------------------------------------------- long-term memory
/** "Yaad rakhna …" facts about Nishant, stored locally (filesDir/brain/memory.json). Thread-safe. */
class LongMemory(private val file: File?, private val now: () -> Long = { System.currentTimeMillis() }) {
    data class Fact(val id: Long, val text: String, val time: Long)
    private val facts = ArrayList<Fact>()
    @Volatile var version = 0; private set

    init { load() }

    private fun load() = synchronized(facts) {
        facts.clear()
        try { if (file != null && file.exists()) { val a = JSONArray(file.readText()); for (i in 0 until a.length()) { val o = a.getJSONObject(i); facts.add(Fact(o.getLong("id"), o.getString("text"), o.getLong("time"))) } } } catch (_: Exception) {}
    }
    private fun save() {
        if (file == null) return
        try { file.parentFile?.mkdirs(); val a = JSONArray(); synchronized(facts) { facts.forEach { a.put(JSONObject().put("id", it.id).put("text", it.text).put("time", it.time)) } }; file.writeText(a.toString()) } catch (_: Exception) {}
    }

    fun all(): List<Fact> = synchronized(facts) { facts.toList() }
    val size get() = synchronized(facts) { facts.size }

    /** Adds (or updates a near-duplicate). Returns the stored fact. */
    fun add(text0: String): Fact {
        val text = BrainParser.cleanFact(text0).take(300)
        val f: Fact
        synchronized(facts) {
            val dup = facts.indexOfFirst { similarity(it.text, text) >= 0.75 || subjectClash(it.text, text) }
            f = Fact(if (dup >= 0) facts[dup].id else nextId(), text, now())
            if (dup >= 0) facts.removeAt(dup)
            facts.add(f)
            while (facts.size > MAX) facts.removeAt(0)
            version++
        }
        save(); return f
    }
    private fun nextId(): Long { val n = now(); return if (facts.any { it.id == n }) (facts.maxOf { it.id } + 1) else n }

    fun delete(id: Long): Boolean { val r = synchronized(facts) { facts.removeAll { it.id == id }.also { if (it) version++ } }; if (r) save(); return r }
    fun clear() { synchronized(facts) { facts.clear(); version++ }; save() }

    /** "bhool jao ki kal exam hai" → removes the best-matching fact(s). Returns what was removed. */
    fun forget(query: String): List<Fact> {
        val q = BrainParser.cleanFact(query)
        val gone = synchronized(facts) {
            val scored = facts.map { it to matchScore(it.text, q) }.filter { it.second >= 0.34 }
            if (scored.isEmpty()) emptyList() else { val best = scored.maxOf { it.second }; scored.filter { it.second >= best - 0.05 }.map { it.first }.also { g -> facts.removeAll(g.toSet()); version++ } }
        }
        if (gone.isNotEmpty()) save(); return gone
    }

    /** Compact block for the system prompt (newest first, capped). */
    fun promptBlock(maxChars: Int = 700): String {
        val list = all().reversed()
        if (list.isEmpty()) return ""
        val sb = StringBuilder()
        for (f in list) { val line = "- ${f.text} (${day(f.time)})\n"; if (sb.length + line.length > maxChars) break; sb.append(line) }
        return sb.toString().trimEnd()
    }

    /** Spoken/screen list for "kya yaad hai mere baare mein". */
    fun recallText(boss: String): String {
        val list = all()
        if (list.isEmpty()) return "Abhi tak aapne mujhe kuch yaad rakhne ko nahi bola, $boss. Bolo jaise: yaad rakhna mera channel Phone to Code hai."
        return "Mujhe ye yaad hai, $boss:\n" + list.reversed().take(20).joinToString("\n") { "• ${it.text} (${day(it.time)})" }
    }

    private fun day(t: Long) = SimpleDateFormat("d MMM", Locale.ENGLISH).format(Date(t))

    companion object {
        const val MAX = 100
        private val STOP = setOf("ki", "ke", "ka", "hai", "hain", "ho", "tha", "thi", "mera", "meri", "mere", "main", "mai", "mujhe", "is", "the", "a", "my", "i", "am", "ko", "se", "me", "mein", "wala", "wali", "baat", "ye", "yeh", "and", "aur")
        fun tokens(s: String) = s.lowercase(Locale.ROOT).replace(Regex("[^a-z0-9\\u0900-\\u097F ]"), " ").split(' ').filter { it.length > 1 && it !in STOP }.toSet()
        fun similarity(a: String, b: String): Double { val x = tokens(a); val y = tokens(b); if (x.isEmpty() || y.isEmpty()) return 0.0; return (x intersect y).size.toDouble() / (x union y).size }
        fun matchScore(fact: String, q: String): Double { val x = tokens(fact); val y = tokens(q); if (y.isEmpty() || x.isEmpty()) return 0.0; return (x intersect y).size.toDouble() / y.size }
        /** "mera naam Nishant hai" then "mera naam Nishu hai" → update, not a second fact. */
        fun subjectClash(a: String, b: String): Boolean {
            val sa = Regex("^(?:mera|meri|mere|my)\\s+(\\S+)").find(a.lowercase(Locale.ROOT))?.groupValues?.get(1)
            val sb = Regex("^(?:mera|meri|mere|my)\\s+(\\S+)").find(b.lowercase(Locale.ROOT))?.groupValues?.get(1)
            return sa != null && sa == sb && sa in setOf("naam", "name", "channel", "birthday", "janamdin", "city", "shehar", "phone", "school", "college", "class", "age", "umar", "email", "favourite", "favorite")
                && Regex("\\b(?:hai|is)\\b").containsMatchIn(a.lowercase(Locale.ROOT)) && Regex("\\b(?:hai|is)\\b").containsMatchIn(b.lowercase(Locale.ROOT))
                && tokens(a).size <= 5 && tokens(b).size <= 5
        }
    }
}

// ---------------------------------------------------------------------------------------------------------------- conversation memory
/**
 * Per-persona multi-turn context: the last [window] turns verbatim, older turns folded into a short local summary (no AI call),
 * plus a "shared" glance at the other personas' last turns so a handoff keeps the thread. Persisted to filesDir/brain/convo.json.
 */
class ConvoMemory(private val file: File?, val window: Int = 12, private val now: () -> Long = { System.currentTimeMillis() }) {
    data class Turn(val user: String, val model: String, val time: Long)
    private val turns = HashMap<String, ArrayList<Turn>>()
    private val summaries = HashMap<String, String>()

    init { load() }

    fun add(persona: String, user: String, model: String) {
        synchronized(this) {
            val l = turns.getOrPut(persona) { ArrayList() }
            l.add(Turn(user.take(MAX_USER), model.take(MAX_MODEL), now()))
            while (l.size > window) { val old = l.removeAt(0); summaries[persona] = fold(summaries[persona] ?: "", old) }
        }
        save()
    }

    fun turns(persona: String): List<Turn> = synchronized(this) { turns[persona]?.toList() ?: emptyList() }
    fun summary(persona: String): String = synchronized(this) { summaries[persona] ?: "" }
    fun count(persona: String) = synchronized(this) { turns[persona]?.size ?: 0 }
    fun lastTime(persona: String): Long = synchronized(this) { turns[persona]?.lastOrNull()?.time ?: 0L }

    /** True when he was just talking to [persona] (follow-ups like "aur example do" belong to that chat). */
    fun recent(persona: String, withinMs: Long = 10 * 60_000L) = now() - lastTime(persona) < withinMs

    /** The other personas' latest turns (last 30 min), one line each — for handoffs. */
    fun shared(persona: String, maxTurns: Int = 2): String = synchronized(this) {
        val cut = now() - 30 * 60_000L
        turns.filterKeys { it != persona }.flatMap { (p, l) -> l.filter { it.time > cut }.takeLast(maxTurns).map { Triple(p, it, it.time) } }
            .sortedBy { it.third }.takeLast(3)
            .joinToString("\n") { (p, tr, _) -> "- ${p.uppercase(Locale.ROOT)} se: \"${tr.user.take(90)}\" → \"${tr.model.replace('\n', ' ').take(140)}\"" }
    }

    fun clear(persona: String? = null) { synchronized(this) { if (persona == null) { turns.clear(); summaries.clear() } else { turns.remove(persona); summaries.remove(persona) } }; save() }

    private fun load() {
        try {
            if (file == null || !file.exists()) return
            val o = JSONObject(file.readText())
            o.optJSONObject("turns")?.let { t -> t.keys().forEach { p -> val a = t.getJSONArray(p); turns[p] = ArrayList((0 until a.length()).map { val x = a.getJSONObject(it); Turn(x.getString("u"), x.getString("m"), x.getLong("t")) }) } }
            o.optJSONObject("sum")?.let { s -> s.keys().forEach { summaries[it] = s.getString(it) } }
        } catch (_: Exception) {}
    }
    private fun save() {
        if (file == null) return
        try {
            val o = JSONObject(); val t = JSONObject(); val s = JSONObject()
            synchronized(this) {
                turns.forEach { (p, l) -> t.put(p, JSONArray().apply { l.forEach { put(JSONObject().put("u", it.user).put("m", it.model).put("t", it.time)) } }) }
                summaries.forEach { (p, v) -> s.put(p, v) }
            }
            file.parentFile?.mkdirs(); file.writeText(o.put("turns", t).put("sum", s).toString())
        } catch (_: Exception) {}
    }

    companion object {
        const val MAX_USER = 1200
        const val MAX_MODEL = 1800
        const val SUMMARY_MAX = 900
        fun gist(s: String, n: Int): String { val one = s.replace(Regex("```[\\s\\S]*?```"), "[code]").replace(Regex("[*#`>_]"), "").replace(Regex("\\s+"), " ").trim(); val first = Regex("^(.+?[.!?])(?:\\s|$)").find(one)?.groupValues?.get(1) ?: one; return if (first.length <= n) first else first.take(n - 1).trimEnd() + "…" }
        /** Local rolling summary: newest folded turns kept, oldest dropped past [SUMMARY_MAX]. */
        fun fold(summary: String, t: Turn): String {
            val line = "• Usne pucha: ${gist(t.user, 90)} → jawab: ${gist(t.model, 110)}"
            var lines = (summary.lines().filter { it.isNotBlank() } + line)
            while (lines.joinToString("\n").length > SUMMARY_MAX && lines.size > 1) lines = lines.drop(1)
            return lines.joinToString("\n")
        }
    }
}

// ---------------------------------------------------------------------------------------------------------------- cache
/** Identical recent questions answered from cache (0 AI calls). Follow-ups ("iska", "aur") are never cached. */
class AnswerCache(private val file: File?, private val max: Int = 60, private val now: () -> Long = { System.currentTimeMillis() }) {
    data class Entry(val answer: String, val time: Long, val live: Boolean)
    private val map = LinkedHashMap<String, Entry>(16, 0.75f, true)
    var hits = 0; private set

    init { try { if (file != null && file.exists()) { val o = JSONObject(file.readText()); o.keys().forEach { k -> val e = o.getJSONObject(k); map[k] = Entry(e.getString("a"), e.getLong("t"), e.optBoolean("l")) } } } catch (_: Exception) {} }

    fun get(key: String): String? = synchronized(map) {
        val e = map[key] ?: return null
        if (now() - e.time > (if (e.live) LIVE_TTL else TTL)) { map.remove(key); return null }
        hits++; e.answer
    }
    fun put(key: String, answer: String, live: Boolean) { synchronized(map) { map[key] = Entry(answer, now(), live); while (map.size > max) map.remove(map.keys.first()) }; save() }
    fun clear() { synchronized(map) { map.clear() }; save() }
    val size get() = synchronized(map) { map.size }
    private fun save() { if (file == null) return; try { val o = JSONObject(); synchronized(map) { map.forEach { (k, e) -> o.put(k, JSONObject().put("a", e.answer).put("t", e.time).put("l", e.live)) } }; file.parentFile?.mkdirs(); file.writeText(o.toString()) } catch (_: Exception) {} }

    companion object {
        const val TTL = 12 * 3600_000L
        const val LIVE_TTL = 20 * 60_000L
        fun norm(q: String) = q.lowercase(Locale.ROOT).replace(Regex("[^a-z0-9\\u0900-\\u097F ]"), " ").replace(Regex("\\b(?:please|plz|zara|yaar|bhai|boss|jarvis|friday|edith|hey|ok)\\b"), " ").replace(Regex("\\s+"), " ").trim()
        fun key(persona: String, q: String, memVersion: Int, style: String) = "$persona|$style|$memVersion|" + norm(q)
        /** Depends on earlier turns → never cache. */
        fun isFollowUp(q: String): Boolean = Regex("\\b(?:iska|iski|iske|isko|isme|ismein|uska|uski|uske|usko|usme|unka|unke|ye wala|wo wala|woh wala|pehle wala|pichla|pichhla|upar wala|aur batao|aur example|aur detail|detail mein|again|phir se|dobara|same|that|this one|it|more|continue|aage)\\b|^(?:aur|or|and|kyun|kyu|why|kaise|how|matlab)\\b").containsMatchIn(q.lowercase(Locale.ROOT))
    }
}

// ---------------------------------------------------------------------------------------------------------------- live info
/** Free, keyless live facts. [fetch] is injected so tests can mock the network. */
object LiveInfo {
    data class Snippet(val source: String, val text: String, val url: String = "")
    fun interface Fetch { fun get(url: String): String }

    private val CURRENT = Regex("\\b(?:aaj|aaj ka|aaj ki|abhi|abhi ka|latest|current|currently|recent|recently|news|khabar|score|scorecard|match|result|results|price|prices|rate|rates|bhav|daam|kitne ka|kitne ki|stock|share price|sensex|nifty|bitcoin|election|chunav|jeeta|jeeti|won|winner|release date|launch|launched|kab aayega|kab aa raha|kab release|trending|today|tonight|this week|is hafte|is saal|this year|2025|2026|2027|live|ipl|world cup|petrol|diesel|gold|sona|chandi|dollar|exchange rate)\\b")
    private val LOOKUP = Regex("\\b(?:kaun hai|kaun tha|kaun thi|kaun hain|who is|who was|who are|kya hai|kya hota hai|kya hoti hai|what is|what are|ke baare mein|ke bare mein|ke baare me|about|kahan hai|where is|kab hua|kab bana|kisne banaya|founder|capital|rajdhani|population|abadi|kitni abadi)\\b")

    /** Questions about the present (needs the web, not the model's memory). */
    fun needsLive(q: String) = CURRENT.containsMatchIn(q.lowercase(Locale.ROOT))
    /** Factual lookups a free encyclopedia can answer when Gemini is out (quota/no key). */
    fun isLookup(q: String) = LOOKUP.containsMatchIn(q.lowercase(Locale.ROOT)) || needsLive(q)

    /** "Taj Mahal kisne banaya batao" → "Taj Mahal". */
    fun searchTerms(q: String): String = q.lowercase(Locale.ROOT)
        .replace(Regex("[?!.,।]"), " ")
        .replace(Regex("\\b(?:jarvis|friday|edith|boss|bhai|yaar|please|plz|zara|mujhe|muje|batao|bata do|bataiye|bolo|samjhao|samjha do|explain|tell me|about|kaun hai|kaun tha|kaun thi|kaun hain|who is|who was|who are|kya hai|kya hota hai|kya hoti hai|kya hote hain|what is|what are|what's|whats|ke baare mein|ke bare mein|ke baare me|ke bare me|ke baare|kahan hai|where is|kab hua|kab bana|kisne banaya|kisne|kab|kya|kaun|hai|hain|tha|thi|the|ka|ki|ke|ko|me|mein|mai|aaj|abhi|latest|current|short mein|detail mein)\\b"), " ")
        .replace(Regex("\\s+"), " ").trim()

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

    fun ddg(term: String, fetch: Fetch): Snippet? {
        if (term.isBlank()) return null
        val o = try { JSONObject(fetch.get("https://api.duckduckgo.com/?q=${enc(term)}&format=json&no_html=1&skip_disambig=1&t=jarvis_android")) } catch (_: Exception) { return null }
        val ans = o.optString("Answer").trim()
        if (ans.isNotEmpty() && !ans.startsWith("<")) return Snippet("DuckDuckGo", ans, o.optString("AbstractURL"))
        val abs = o.optString("AbstractText").trim()
        if (abs.length > 30) return Snippet(o.optString("AbstractSource").ifBlank { "DuckDuckGo" }, abs, o.optString("AbstractURL"))
        val def = o.optString("Definition").trim()
        if (def.length > 20) return Snippet(o.optString("DefinitionSource").ifBlank { "DuckDuckGo" }, def, o.optString("DefinitionURL"))
        return null
    }

    fun wiki(term: String, fetch: Fetch, lang: String = "en"): Snippet? {
        if (term.isBlank()) return null
        return try {
            val s = JSONArray(fetch.get("https://$lang.wikipedia.org/w/api.php?action=opensearch&search=${enc(term)}&limit=1&namespace=0&format=json"))
            val title = s.getJSONArray(1).optString(0).ifBlank { return null }
            val o = JSONObject(fetch.get("https://$lang.wikipedia.org/api/rest_v1/page/summary/${enc(title.replace(' ', '_')).replace("+", "%20")}"))
            if (o.optString("type") == "disambiguation") return null
            val ex = o.optString("extract").trim()
            if (ex.length < 30) null else Snippet("Wikipedia", ex, o.optJSONObject("content_urls")?.optJSONObject("mobile")?.optString("page") ?: "")
        } catch (_: Exception) { null }
    }

    /** Free fallback chain: DuckDuckGo Instant Answer → English Wikipedia → Hindi Wikipedia. Null = nothing reliable found. */
    fun lookup(q: String, fetch: Fetch): Snippet? {
        val term = searchTerms(q).ifBlank { return null }
        return ddg(term, fetch) ?: wiki(term, fetch, "en") ?: (if (Regex("[\\u0900-\\u097F]").containsMatchIn(q)) wiki(term, fetch, "hi") else null)
    }

    fun firstSentences(s: String, n: Int = 2, maxChars: Int = 320): String {
        val parts = Regex("(?<=[.!?।])\\s+").split(s.trim()).filter { it.isNotBlank() }
        val out = parts.take(n).joinToString(" ")
        return if (out.length <= maxChars) out else out.take(maxChars - 1).trimEnd() + "…"
    }

    /** What he hears when Gemini can't answer but a free source did. */
    fun direct(sn: Snippet, why: String = ""): String = (if (why.isNotBlank()) "$why " else "") + "${sn.source} ke hisaab se: " + firstSentences(sn.text)

    /** Block injected into the Gemini prompt (model must cite it). */
    fun promptBlock(sn: Snippet): String = "LIVE INFO (source: ${sn.source}, fetched just now): " + firstSentences(sn.text, 4, 900)
}

// ---------------------------------------------------------------------------------------------------------------- quota
/** Counts today's AI calls per model and 429s (free tier ≈20/day per flash model). Day = Pacific day (Gemini resets at midnight PT). */
class QuotaMeter(private val file: File?, private val now: () -> Long = { System.currentTimeMillis() }) {
    private var day = ""
    private val used = HashMap<String, Int>()
    private val exhausted = HashSet<String>()
    var groundingDead = false; private set
    var lastHintAt = 0L

    init { try { if (file != null && file.exists()) { val o = JSONObject(file.readText()); day = o.optString("day"); o.optJSONObject("used")?.let { u -> u.keys().forEach { used[it] = u.getInt(it) } }; o.optJSONArray("ex")?.let { a -> for (i in 0 until a.length()) exhausted.add(a.getString(i)) }; groundingDead = o.optBoolean("gd") } } catch (_: Exception) {}; roll() }

    private fun today(): String = SimpleDateFormat("yyyy-MM-dd", Locale.ENGLISH).apply { timeZone = TimeZone.getTimeZone("America/Los_Angeles") }.format(Date(now()))
    private fun roll() { val d = today(); if (d != day) { day = d; used.clear(); exhausted.clear(); groundingDead = false } }

    @Synchronized fun call(model: String) { roll(); used[model] = (used[model] ?: 0) + 1; save() }
    @Synchronized fun quota(model: String) { roll(); exhausted.add(model); save() }
    @Synchronized fun noGrounding() { roll(); groundingDead = true; save() }
    @Synchronized fun usedToday(): Int { roll(); return used.values.sum() }
    @Synchronized fun exhaustedCount(): Int { roll(); return exhausted.size }

    /** Rough remaining answers today (andaza) across [models]. */
    @Synchronized fun remaining(models: List<String>, perModel: Int = 20): Int { roll(); return models.distinct().filter { it !in exhausted }.sumOf { (perModel - (used[it] ?: 0)).coerceAtLeast(0) } }

    fun low(models: List<String>) = remaining(models) <= 10

    /** One hint per hour at most, only when low. */
    fun hint(models: List<String>): String? {
        if (!low(models)) return null
        if (now() - lastHintAt < 3600_000L) return null
        lastHintAt = now()
        val r = remaining(models)
        return if (r <= 0) "⚠️ Aaj ka free AI quota lagbhag khatam. Time, calculator, battery, memory waale jawab bina AI ke chalte rahenge. Reset: ${resetIst()}."
        else "⚠️ Free AI quota kam hai: aaj lagbhag $r jawab bache (andaza). Reset: ${resetIst()}."
    }

    /** Next midnight Pacific, shown in IST ("kal 12:30 PM"). */
    fun resetIst(): String {
        val la = Calendar.getInstance(TimeZone.getTimeZone("America/Los_Angeles")).apply { timeInMillis = now(); add(Calendar.DAY_OF_YEAR, 1); set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0) }
        val ist = TimeZone.getTimeZone("Asia/Kolkata")
        val sameDay = SimpleDateFormat("yyyyMMdd", Locale.ENGLISH).apply { timeZone = ist }.let { it.format(Date(la.timeInMillis)) == it.format(Date(now())) }
        return (if (sameDay) "aaj " else "kal ") + SimpleDateFormat("h:mm a", Locale.ENGLISH).apply { timeZone = ist }.format(Date(la.timeInMillis))
    }

    private fun save() { if (file == null) return; try { file.parentFile?.mkdirs(); file.writeText(JSONObject().put("day", day).put("used", JSONObject(used as Map<*, *>)).put("ex", JSONArray(exhausted.toList())).put("gd", groundingDead).toString()) } catch (_: Exception) {} }
}

// ---------------------------------------------------------------------------------------------------------------- speech
object SpeakShort {
    /** Long structured answers: speak the first 1-2 sentences, then "poora screen pe hai". */
    fun of(full: String, maxWords: Int = 45): String {
        val noCode = full.replace(Regex("```[\\s\\S]*?(```|$)"), " ")
        val firstPara = noCode.trim().split(Regex("\\n\\s*\\n")).firstOrNull()?.trim().orEmpty()
        val plain = firstPara.lines().filter { it.isNotBlank() }.joinToString(" ") { it.trim().removePrefix("- ").removePrefix("• ").removePrefix("* ").replace(Regex("^#+\\s*"), "") }
            .replace("**", "").replace("__", "").replace("`", "").replace(Regex("\\s+"), " ").trim()
        val words = full.split(Regex("\\s+")).size
        val isLong = words > maxWords + 10 || full.contains("```") || Regex("(?m)^\\s*(?:[-*•]|\\d+[.)])\\s").containsMatchIn(full) || full.trim().split(Regex("\\n\\s*\\n")).size > 1
        if (!isLong) return full
        val sentences = Regex("(?<=[.!?।])\\s+").split(plain).filter { it.isNotBlank() }
        val sb = StringBuilder()
        for (s in sentences) { if (sb.isNotEmpty() && (sb.split(' ').size + s.split(' ').size > maxWords)) break; if (sb.isNotEmpty()) sb.append(' '); sb.append(s) }
        var spoken = sb.toString().ifBlank { plain.split(' ').take(maxWords).joinToString(" ") }
        if (spoken.split(' ').size > maxWords + 5) spoken = spoken.split(' ').take(maxWords).joinToString(" ").trimEnd(',', ';', ':') + "…"
        return "$spoken Poora jawab screen pe hai."
    }
}

// ---------------------------------------------------------------------------------------------------------------- prompt
object BrainPrompt {
    /** v1.16: the shared "general intelligence" block every persona gets (on top of its own voice + masti). */
    fun general(name: String): String = """GENERAL INTELLIGENCE (most important):
- You are a complete, ChatGPT-level general assistant, not only a specialist. Answer ANY question fully in your own voice: general knowledge, science, history, geography, maths (show short working), studies and exam prep, explanations, advice (health, money, career, relationships - sensible and caring, suggest a professional for serious medical/legal issues), writing (messages, letters, captions, essays, poems, scripts), translation, comparisons, planning, tech and coding questions.
- NEVER refuse or bounce a question because it is outside your specialty. No "ye mera kaam nahi", no "Friday se pucho". The app itself hands real phone actions, video editing jobs and app/website builds to the right colleague.
- Think step by step silently before answering. Double-check numbers, dates and logic. Give only the final, clear answer (show brief working only for maths or when it helps him learn).
- Use the conversation so far: follow-ups like "aur example do", "pehle wala point samjhao", "iska matlab" refer to earlier turns.
- Facts under ABOUT $name are things he told you to remember. Use them naturally when relevant; never recite the list unless asked.
- HONESTY: if you are not sure, say so in one line. Never invent current events, scores, prices, release dates or news. If a LIVE INFO block is given, base the answer on it and mention the source in a few words (e.g. "Wikipedia ke hisaab se..."). If he asks about something current and you have no live info, say you can't confirm the latest.
FORMAT (shown on screen, the first part is also spoken):
- Start with a direct answer in 1-2 short sentences, no markdown in this first part (it is read aloud).
- Only if the question needs more (steps, explanation, list, comparison, code, essay), add details after a blank line: short bullets ("- "), numbered steps, **bold** key words, code in ``` blocks. No tables, no headings bigger than one short line.
- Keep it under about 220 words unless he asks for detail ("detail mein", "poora", "lamba"). Small talk and simple facts: just 1-3 sentences, no lists.
- End long answers with one short offer like "Aur detail chahiye?" only when useful."""

    fun aboutBlock(name: String, mem: String) = if (mem.isBlank()) "" else "ABOUT $name (he told you, with the date he said it):\n$mem"
    fun summaryBlock(sum: String) = if (sum.isBlank()) "" else "EARLIER IN THIS CHAT (summary):\n$sum"
    fun sharedBlock(sh: String) = if (sh.isBlank()) "" else "HE RECENTLY TALKED TO YOUR COLLEAGUES:\n$sh"
}
