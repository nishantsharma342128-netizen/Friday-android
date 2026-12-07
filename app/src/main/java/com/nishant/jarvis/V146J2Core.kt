package com.nishant.jarvis

import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

/**
 * v1.46 J2 (JARVIS live/media) — the PURE parts, unit-tested in V146J2CoreTest with fake inputs:
 *  [J2Brief]  morning briefing composer (news + weather + today's reminders + calendar) and daily-time maths
 *  [J2Score]  cricket score-alert diff detector (wicket / team 50-100-150… / result) on CricketLive.Match snapshots
 *  [J2Bill]   receipt OCR text → grand total
 *  [J2Mood]   mood / situation radio → music queries; sleep-timer minutes
 *  [J2Wa]     recent WhatsApp notifications ring buffer + spoken formatter ("Rahul ne kya bheja")
 *  [J2Trip]   saved trip plan → one entry per day (for day-wise reminders + the PDF)
 *  [J2Trans]  live 2-way translator turn logic
 *  [J2Wall]   daily wallpaper command parser
 */
object J2Text {
    fun norm(s: String): String = s.lowercase(Locale.ROOT).replace(Regex("[^\\p{L}\\p{N}:.₹/ ]"), " ").replace(Regex("\\s+"), " ").trim()
    private val NUMW = mapOf("ek" to 1, "do" to 2, "teen" to 3, "char" to 4, "chaar" to 4, "paanch" to 5, "panch" to 5, "chhe" to 6, "che" to 6, "saat" to 7, "aath" to 8,
        "nau" to 9, "das" to 10, "gyarah" to 11, "barah" to 12, "baarah" to 12, "pandrah" to 15, "bees" to 20, "pachees" to 25, "tees" to 30, "chalis" to 40, "chaalis" to 40,
        "pachas" to 50, "pachaas" to 50, "saath" to 60, "aadha" to 30, "adha" to 30)
    fun num(s: String): Int? = s.toIntOrNull() ?: NUMW[s]
    const val NUM = "(\\d{1,3}|ek|do|teen|chaar|char|paanch|panch|chhe|che|saat|aath|nau|das|gyarah|barah|baarah|pandrah|bees|pachees|tees|chalis|chaalis|pachas|pachaas|saath|aadha|adha)"
}

// ===================================================================== morning briefing
object J2Brief {
    data class Ev(val title: String, val begin: Long, val allDay: Boolean)
    data class Rem(val at: Long, val text: String)
    data class Out(val card: String, val spoken: String)

    /** "subah 8 baje", "8:30", "saat baje", "7 am", "shaam 6 baje" → (hour, minute); null when no time was said. Bare 1-6 o'clock without subah = morning anyway (it's a briefing). */
    fun time(t0: String): Pair<Int, Int>? {
        val t = J2Text.norm(t0)
        val hm = Regex("\\b(\\d{1,2})[:.](\\d{2})\\b").find(t)
        var h: Int; var m = 0
        if (hm != null) { h = hm.groupValues[1].toInt(); m = hm.groupValues[2].toInt() }
        else {
            val g = Regex("\\b${J2Text.NUM}\\s*(?:baje|bje|o clock|am|pm|vaje)\\b").find(t) ?: Regex("\\b(?:subah|savere|sawere|morning|shaam|sham|raat|dopahar)\\s+${J2Text.NUM}\\b").find(t) ?: return null
            h = J2Text.num(g.groupValues[1]) ?: return null
            if (Regex("\\bsaade\\s+${Regex.escape(g.groupValues[1])}").containsMatchIn(t)) m = 30
        }
        if (Regex("\\b(?:shaam|sham|raat|evening|night|pm)\\b").containsMatchIn(t) && h in 1..11) h += 12
        if (Regex("\\bdopahar\\b").containsMatchIn(t) && h in 1..5) h += 12
        if (h !in 0..23 || m !in 0..59) return null
        return h to m
    }
    /** Next time [h]:[m] strictly after [now]. */
    fun nextAt(h: Int, m: Int, now: Long, tz: TimeZone = TimeZone.getDefault()): Long {
        val c = Calendar.getInstance(tz).apply { timeInMillis = now; set(Calendar.HOUR_OF_DAY, h); set(Calendar.MINUTE, m); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0) }
        if (c.timeInMillis <= now) c.add(Calendar.DAY_OF_YEAR, 1)
        return c.timeInMillis
    }
    fun hhmm(h: Int, m: Int): String { val ap = if (h < 12) "subah" else if (h < 16) "dopahar" else if (h < 20) "shaam" else "raat"; val h12 = if (h % 12 == 0) 12 else h % 12; return "$ap $h12" + (if (m > 0) ":" + m.toString().padStart(2, '0') else "") + " baje" }
    fun clock(at: Long, tz: TimeZone): String { val c = Calendar.getInstance(tz).apply { timeInMillis = at }; return hhmm(c.get(Calendar.HOUR_OF_DAY), c.get(Calendar.MINUTE)) }
    private fun sameDay(a: Long, b: Long, tz: TimeZone): Boolean { val x = Calendar.getInstance(tz).apply { timeInMillis = a }; val y = Calendar.getInstance(tz).apply { timeInMillis = b }
        return x.get(Calendar.YEAR) == y.get(Calendar.YEAR) && x.get(Calendar.DAY_OF_YEAR) == y.get(Calendar.DAY_OF_YEAR) }
    fun greeting(now: Long, tz: TimeZone): String { val h = Calendar.getInstance(tz).apply { timeInMillis = now }.get(Calendar.HOUR_OF_DAY)
        return if (h < 12) "Good morning" else if (h < 17) "Good afternoon" else "Good evening" }

    /** Reminders that ring today (repeating ones count on their next ring), soonest first. */
    fun todayReminders(all: List<Pair<Long, String>>, now: Long, tz: TimeZone): List<Rem> = all.filter { it.first >= now - 60_000L && sameDay(it.first, now, tz) }.sortedBy { it.first }.map { Rem(it.first, it.second) }

    /** The briefing. Missing parts are skipped honestly (never invented). */
    fun compose(now: Long, tz: TimeZone, name: String, weather: String?, news: List<String>, rems: List<Rem>, events: List<Ev>?, calNote: String? = null): Out {
        val card = StringBuilder(); val sp = StringBuilder()
        val who = name.ifBlank { "Boss" }
        val c = Calendar.getInstance(tz).apply { timeInMillis = now }
        val days = arrayOf("Ravivaar", "Somvaar", "Mangalvaar", "Budhvaar", "Guruvaar", "Shukravaar", "Shanivaar")
        val months = arrayOf("January", "February", "March", "April", "May", "June", "July", "August", "September", "October", "November", "December")
        val dateLine = "${days[c.get(Calendar.DAY_OF_WEEK) - 1]}, ${c.get(Calendar.DAY_OF_MONTH)} ${months[c.get(Calendar.MONTH)]}"
        card.append("☀️ ${greeting(now, tz)} $who — $dateLine\n")
        sp.append("${greeting(now, tz)} $who. Aaj $dateLine hai. ")
        if (!weather.isNullOrBlank()) { card.append("\n🌦️ ${weather.trim()}\n"); sp.append(weather.trim().trimEnd('.') + ". ") }
        else card.append("\n🌦️ Mausam abhi nahi mila (net/location).\n")
        val evs = events.orEmpty().sortedBy { it.begin }
        when {
            events == null -> card.append("\n📆 Calendar: ${calNote ?: "permission nahi hai (Connect apps → Calendar)"}\n")
            evs.isEmpty() -> { card.append("\n📆 Aaj calendar mein kuch nahi.\n"); sp.append("Calendar aaj khaali hai. ") }
            else -> { card.append("\n📆 Aaj ${evs.size} event:\n"); evs.take(6).forEach { e -> card.append("  • ${if (e.allDay) "poora din" else clock(e.begin, tz)} — ${e.title}\n") }
                sp.append("Aaj ${evs.size} event hain: " + evs.take(3).joinToString(", ") { e -> (if (e.allDay) "" else clock(e.begin, tz) + " ") + e.title } + ". ") }
        }
        if (rems.isEmpty()) card.append("\n⏰ Aaj koi reminder nahi.\n")
        else { card.append("\n⏰ Aaj ke reminders:\n"); rems.take(6).forEach { r -> card.append("  • ${clock(r.at, tz)} — ${r.text}\n") }
            sp.append("Reminders: " + rems.take(3).joinToString(", ") { "${clock(it.at, tz)} ${it.text}" } + ". ") }
        val heads = news.map { it.substringBefore(" - ").trim() }.filter { it.isNotBlank() }.take(3)
        if (heads.isEmpty()) card.append("\n📰 News abhi nahi mili.\n")
        else { card.append("\n📰 Top news:\n"); heads.forEach { card.append("  • $it\n") }; sp.append("Top news: " + heads.joinToString(". ") + ". ") }
        sp.append("Din accha ho!")
        return Out(card.toString().trim(), sp.toString().replace(Regex("\\s+"), " ").trim())
    }
}

// ===================================================================== cricket score alerts
object J2Score {
    data class Inn(val team: String, val runs: Int, val wkts: Int)
    data class Snap(val id: String, val name: String, val inns: List<Inn>, val complete: Boolean, val status: String) {
        fun enc(): String = listOf(id, name.replace("|", "/"), complete.toString(), status.replace("|", "/"), inns.joinToString(";") { "${it.team},${it.runs},${it.wkts}" }).joinToString("|")
        companion object { fun dec(s: String?): Snap? = try { val p = s!!.split("|"); Snap(p[0], p[1], p[4].split(";").filter { it.isNotBlank() }.map { x -> x.split(",").let { Inn(it[0], it[1].toInt(), it[2].toInt()) } }, p[2].toBoolean(), p[3]) } catch (_: Exception) { null } }
    }
    data class Event(val kind: String, val text: String)

    fun snap(m: CricketLive.Match): Snap = Snap(m.id.ifBlank { m.t1 + "-" + m.t2 }, "${m.t1s} vs ${m.t2s}",
        m.inn1.map { Inn(m.t1s, it.runs, it.wkts) }.zip(m.inn2.map { Inn(m.t2s, it.runs, it.wkts) }) { a, b -> listOf(a, b) }.flatten() +
            (if (m.inn1.size > m.inn2.size) m.inn1.drop(m.inn2.size).map { Inn(m.t1s, it.runs, it.wkts) } else m.inn2.drop(m.inn1.size).map { Inn(m.t2s, it.runs, it.wkts) }),
        m.complete, m.status)

    /** What changed between two polls. First poll (old == null) → nothing (no spam on switching on); a new match id resets. */
    fun diff(old: Snap?, new: Snap): List<Event> {
        if (old == null || old.id != new.id) return emptyList()
        val ev = ArrayList<Event>()
        for ((i, n) in new.inns.withIndex()) {
            val o = old.inns.getOrNull(i)?.takeIf { it.team == n.team } ?: Inn(n.team, 0, 0)
            if (n.wkts > o.wkts) {
                val k = n.wkts - o.wkts
                ev.add(Event("wicket", if (k == 1) "🏏 WICKET! ${n.team} ${n.runs}/${n.wkts}" else "🏏 $k WICKET gire! ${n.team} ${n.runs}/${n.wkts}"))
            }
            val ms = (o.runs / 50 + 1..n.runs / 50).map { it * 50 }.filter { it > o.runs && it <= n.runs }
            ms.lastOrNull()?.let { ev.add(Event(if (it % 100 == 0) "100" else "50", "🏏 ${n.team} ke $it run poore! ${n.runs}/${n.wkts}")) }
        }
        if (new.complete && !old.complete) ev.add(Event("result", "🏆 Match khatam: ${new.status.ifBlank { new.name }}"))
        return ev
    }
    /** "India ka score alert on karo" → team. */
    fun team(t: String): String? = CricketLive.teamsIn(t).firstOrNull()
}

// ===================================================================== bill total
object J2Bill {
    data class Total(val amount: Double, val label: String) { fun rs(): String = "₹" + String.format(Locale.US, if (amount % 1.0 == 0.0) "%,.0f" else "%,.2f", amount) }
    private val AMT = Regex("(?:₹|rs\\.?|inr|rs:)?\\s*(\\d{1,3}(?:,\\d{2,3})+(?:\\.\\d{1,2})?|\\d+(?:\\.\\d{1,2})?)\\s*/?-?", RegexOption.IGNORE_CASE)
    private val LABELS = listOf(
        "grand total" to 100, "net payable" to 95, "amount payable" to 95, "total payable" to 95, "net amount" to 90, "bill amount" to 85, "total amount" to 85, "amount due" to 85,
        "to pay" to 80, "net total" to 85, "total due" to 85, "invoice total" to 85, "total rs" to 75, "total inr" to 75, "total" to 60, "amount" to 30, "kul" to 60, "कुल" to 60, "योग" to 55)
    private val NOT = Regex("(?i)sub\\s*-?total|total\\s*(?:qty|quantity|items?|item count|tax|gst|discount|savings?|saved|mrp|weight|pcs)|tax(?:able)?\\s*amount|gst\\s*amount|you saved|savings|cash\\s*(?:tendered|received|paid)|change\\s*(?:due|return)|balance\\s*(?:change)|round(?:ing)?\\s*off|discount|no\\.? of items")
    private fun amounts(s: String): List<Double> = AMT.findAll(s).mapNotNull { m ->
        val raw = m.groupValues[1]; val v = raw.replace(",", "").toDoubleOrNull() ?: return@mapNotNull null
        // phone numbers / dates / GSTIN pieces: skip 6+ digit integers without currency or decimals
        if (!raw.contains('.') && !raw.contains(',') && raw.length >= 6) null else v }.toList()

    fun total(text: String): Total? {
        val lines = text.lines().map { it.trim() }.filter { it.isNotBlank() }
        var best: Triple<Int, Int, Double>? = null   // score, line index, amount
        for ((i, l) in lines.withIndex()) {
            val low = l.lowercase(Locale.ROOT)
            if (NOT.containsMatchIn(low)) continue
            val lab = LABELS.firstOrNull { (w, _) -> Regex("(?<![a-z])${Regex.escape(w)}(?![a-z])").containsMatchIn(low) } ?: continue
            val after = low.substringAfter(lab.first)
            var a = amounts(after).lastOrNull()
            var score = lab.second
            if (a == null) { a = lines.getOrNull(i + 1)?.takeIf { !NOT.containsMatchIn(it.lowercase(Locale.ROOT)) && Regex("^[₹rs.\\s\\d,:/-]+$", RegexOption.IGNORE_CASE).matches(it.lowercase(Locale.ROOT)) }?.let { amounts(it).lastOrNull() }; score -= 5 }
            if (a == null || a <= 0.0) continue
            score += i / 4    // later lines win ties (the grand total sits at the bottom)
            if (best == null || score > best.first || (score == best.first && a > best.third)) best = Triple(score, i, a)
        }
        best?.let { b -> return Total(b.third, lines[b.second].replace(Regex("[\\d₹,.:/-]+"), " ").replace(Regex("(?i)\\b(?:rs|inr)\\b"), " ").replace(Regex("\\s+"), " ").trim().take(30)) }
        return null
    }
}

// ===================================================================== music
object J2Mood {
    data class Q(val query: String, val label: String, val collection: Boolean)
    val MOODS = linkedMapOf(
        "gym" to ("gym workout motivation songs hindi" to listOf("gym", "workout", "exercise", "kasrat", "running", "daud")),
        "padhai" to ("lofi study music for concentration" to listOf("padhai", "padhna", "study", "studying", "focus", "concentration", "kaam karte")),
        "sad" to ("sad hindi songs" to listOf("sad", "dukh", "dukhi", "udaas", "udas", "breakup", "dard", "emotional")),
        "romantic" to ("romantic hindi love songs" to listOf("romantic", "pyaar", "pyar", "love", "ishq", "date")),
        "travel" to ("road trip travel songs hindi" to listOf("travel", "safar", "road trip", "roadtrip", "drive", "driving", "long drive", "yatra", "trip")),
        "neend" to ("sleep music relaxing calm" to listOf("neend", "sone", "sleep", "sleeping", "lori", "relax", "relaxing", "calm", "shant")),
        "party" to ("party songs hindi dance" to listOf("party", "dance", "naach", "nachna", "dj")),
        "bhakti" to ("bhakti bhajan songs" to listOf("bhakti", "bhajan", "aarti", "devotional", "pooja")))
    fun mood(t0: String): String? { val t = " " + J2Text.norm(t0) + " "; return MOODS.entries.firstOrNull { (_, v) -> v.second.any { t.contains(" $it ") } }?.key }
    fun build(query: String?, mood: String?, artist: String?): Q? {
        val m = mood?.lowercase(Locale.ROOT)?.trim()?.takeIf { it.isNotBlank() }?.let { MOODS[it]?.let { _ -> it } ?: mood(it) }
        val a = artist?.trim()?.takeIf { it.isNotBlank() }
        val q = query?.trim()?.takeIf { it.isNotBlank() }
        return when {
            m != null -> Q(MOODS[m]!!.first + (if (a != null) " $a" else ""), "$m radio" + (if (a != null) " ($a)" else ""), true)
            a != null -> Q("$a songs" + (if (q != null) " $q" else ""), "$a ke gaane", true)
            q != null -> Q(q, q, false)
            else -> null
        }
    }
    /** "30 minute baad gaana band", "sleep timer 20 min", "aadhe ghante baad music band karo" → minutes. */
    fun sleepMinutes(t0: String): Int? {
        val t = J2Text.norm(t0)
        Regex("\\b${J2Text.NUM}\\s*(?:min|mins|minute|minutes|minat|mint)\\b").find(t)?.let { return J2Text.num(it.groupValues[1])?.takeIf { it in 1..600 } }
        if (Regex("\\b(?:aadhe|adhe|half an?)\\s+(?:ghante|ghanta|hour)\\b").containsMatchIn(t)) return 30
        if (Regex("\\b(?:dedh)\\s+(?:ghante|ghanta)\\b").containsMatchIn(t)) return 90
        Regex("\\b${J2Text.NUM}\\s*(?:ghante|ghanta|hour|hours|hr|hrs)\\b").find(t)?.let { return J2Text.num(it.groupValues[1])?.times(60)?.takeIf { it in 1..600 } }
        if (Regex("\\b(?:ek|1)?\\s*ghante?\\s+(?:baad|me|mein)\\b").containsMatchIn(t)) return 60
        return null
    }
}

// ===================================================================== WhatsApp read-out
object J2Wa {
    data class Msg(val sender: String, val text: String, val time: Long, val group: String = "")
    class Ring(private val cap: Int = 40) {
        private val items = ArrayDeque<Msg>()
        @Synchronized fun add(m: Msg) {
            if (m.text.isBlank() || m.sender.isBlank()) return
            if (items.any { it.sender == m.sender && it.text == m.text && kotlin.math.abs(it.time - m.time) < 120_000L }) return   // the same message re-posted (group summary / update)
            items.addLast(m); while (items.size > cap) items.removeFirst()
        }
        @Synchronized fun all(): List<Msg> = items.toList()
        @Synchronized fun clear() = items.clear()
    }
    /** Android's WhatsApp notification titles: "Rahul", "Rahul (2 messages)", "Family: Rahul", "Family (5 messages): Rahul" → (sender, group). */
    fun split(title: String): Pair<String, String> {
        val t = title.replace(Regex("\\s*\\(\\d+\\s+(?:messages?|naye|new)\\)"), "").replace(Regex("\\s*[\\u200e\\u200f]"), "").trim()
        val i = t.indexOf(": ")
        return if (i > 0) t.substring(i + 2).trim() to t.substring(0, i).trim() else t to ""
    }
    /** "Rahul ne kya bheja" / "Rahul ka message padho" → Rahul; null for "last messages padho". */
    fun senderAsked(t0: String): String? {
        val t = J2Text.norm(t0)
        val m = Regex("^(?:whatsapp (?:pe|par) )?([a-z\\u0900-\\u097f]+(?: [a-z\\u0900-\\u097f]+)?) (?:ne|ke|ka|ki) (?:kya (?:bheja|likha|bola|message kiya|msg kiya)|(?:message|messages|msg|msgs) (?:padho|padh|sunao|batao|kya hai|aaya))").find(t) ?: return null
        val n = m.groupValues[1].removePrefix("whatsapp ").trim()
        return n.takeIf { it !in setOf("kisi", "kisne", "kaun", "kon", "sab", "mere", "meri", "whatsapp", "usne", "isne", "unhone") }
    }
    private fun ago(ms: Long): String { val m = ms / 60_000L; return if (m < 1) "abhi" else if (m < 60) "$m min pehle" else if (m < 24 * 60) "${m / 60} ghante pehle" else "${m / 1440} din pehle" }
    fun format(msgs: List<Msg>, sender: String?, now: Long, max: Int = 5): Pair<String, String> {
        val pool = if (sender == null) msgs else msgs.filter { it.sender.lowercase(Locale.ROOT).contains(sender.lowercase(Locale.ROOT)) || sender.lowercase(Locale.ROOT).contains(it.sender.lowercase(Locale.ROOT).substringBefore(' ')) }
        if (pool.isEmpty()) return if (sender == null) "💬 WhatsApp pe abhi koi naya message nahi dikha (Friday sirf notification se padhta hai)." to "WhatsApp pe abhi koi naya message nahi hai."
            else "💬 $sender ka koi naya WhatsApp message nahi dikha." to "${sender.replaceFirstChar { it.uppercase() }} ka koi naya message nahi dikha."
        val last = pool.sortedByDescending { it.time }.take(max)
        val card = "💬 WhatsApp" + (if (sender != null) " — ${last.first().sender}" else " — last ${last.size}") + ":\n" +
            last.joinToString("\n") { m -> "• ${m.sender}${if (m.group.isNotBlank()) " (${m.group})" else ""}: ${m.text.take(160)} · ${ago(now - m.time)}" }
        val spoken = if (sender != null) "${last.first().sender} ne bheja: " + last.reversed().joinToString(". ") { it.text.take(120) }
            else "${last.size} naye message. " + last.joinToString(". ") { m -> "${m.sender}${if (m.group.isNotBlank()) ", ${m.group} mein" else ""}: ${m.text.take(100)}" }
        return card to spoken
    }
}

// ===================================================================== trip day-wise
object J2Trip {
    data class Day(val n: Int, val at: Long, val text: String)
    /** startDate "yyyy-MM-dd" (blank → tomorrow); itinerary "Din 1: …\nDin 2: …" (falls back to day titles). Reminder at [hour]:00 of each day. */
    fun split(itinerary: String, titles: List<String>, startDate: String, now: Long, tz: TimeZone, hour: Int = 7): List<Day> {
        val byDay = LinkedHashMap<Int, String>()
        val rx = Regex("(?im)^\\s*(?:din|day|दिन)\\s*(\\d{1,2})\\s*[:.)\\-–]\\s*(.+)$")
        for (m in rx.findAll(itinerary)) { val n = m.groupValues[1].toInt(); byDay[n] = (byDay[n]?.plus(" ") ?: "") + m.groupValues[2].trim() }
        val n = maxOf(byDay.keys.maxOrNull() ?: 0, titles.size)
        if (n == 0) return emptyList()
        val c = Calendar.getInstance(tz)
        val d = Regex("(\\d{4})-(\\d{2})-(\\d{2})").find(startDate)
        if (d != null) c.set(d.groupValues[1].toInt(), d.groupValues[2].toInt() - 1, d.groupValues[3].toInt(), hour, 0, 0)
        else { c.timeInMillis = now; c.add(Calendar.DAY_OF_YEAR, 1); c.set(Calendar.HOUR_OF_DAY, hour); c.set(Calendar.MINUTE, 0); c.set(Calendar.SECOND, 0) }
        c.set(Calendar.MILLISECOND, 0)
        return (1..n.coerceAtMost(30)).map { i ->
            val at = c.timeInMillis; c.add(Calendar.DAY_OF_YEAR, 1)
            Day(i, at, (byDay[i] ?: titles.getOrNull(i - 1) ?: "Trip din $i").replace(Regex("\\s+"), " ").trim().take(160))
        }
    }
}

// ===================================================================== live 2-way translator
object J2Trans {
    data class State(val on: Boolean = false, val mine: String = "hi", val other: String = "ta")
    data class Turn(val from: String, val to: String)
    /** "Tamil translator mode on karo" / "Tamil wale se baat karni hai translate karte jao" → "ta". */
    fun start(t0: String): String? {
        val t = J2Text.norm(t0)
        if (!Regex("\\b(?:translator|interpreter|dubhashiya|dubhashia|anuvadak)\\b").containsMatchIn(t) && !Regex("\\b(?:2 way|two way|do taraf|dono taraf) (?:translate|translation)\\b").containsMatchIn(t)) return null
        if (stop(t)) return null
        val l = Langs.REAL.firstOrNull { lang -> lang.code != "hi" && lang.aliases.any { a -> a.length >= 4 && Regex("(?<![\\p{L}])${Regex.escape(a)}(?![\\p{L}])").containsMatchIn(t) } } ?: return if (Regex("\\b(?:on|chalu|start|shuru)\\b").containsMatchIn(t)) "en" else null
        return l.code
    }
    fun stop(t0: String): Boolean { val t = J2Text.norm(t0); return Regex("\\b(?:translator|translation|interpreter)\\s+(?:mode\\s+)?(?:band|off|stop|khatam|bas)\\b|\\b(?:band|off|stop)\\s+(?:karo\\s+)?translator\\b|^translator band").containsMatchIn(t) }
    /** Who spoke → which way to translate. [detected] = language-id/script code (null/unsure → by script; Latin Hinglish counts as mine). */
    fun turn(s: State, detected: String?): Turn {
        val d = detected?.lowercase(Locale.ROOT)
        val mineSet = setOf(s.mine, "hinglish", "hi") + (if (s.other != "en") setOf("en") else emptySet())
        return if (d != null && d == s.other) Turn(s.other, s.mine) else if (d == null || d in mineSet) Turn(s.mine, s.other) else Turn(d, s.mine)
    }
    fun name(code: String): String = Langs.byCode(code)?.name ?: code
}

// ===================================================================== daily wallpaper
object J2Wall {
    data class Daily(val on: Boolean, val category: String, val h: Int, val m: Int)
    private val CATS = listOf("anime", "cars", "nature", "space", "dark", "minimal", "superhero")
    private val ALIAS = mapOf("car" to "cars", "gaadi" to "cars", "bike" to "cars", "prakriti" to "nature", "pahad" to "nature", "pahadon" to "nature", "mountain" to "nature", "galaxy" to "space",
        "antariksh" to "space", "black" to "dark", "kala" to "dark", "simple" to "minimal", "marvel" to "superhero", "avengers" to "superhero", "ironman" to "superhero", "iron man" to "superhero")
    fun category(t: String): String? { val n = " " + J2Text.norm(t) + " "; return CATS.firstOrNull { n.contains(" $it ") } ?: ALIAS.entries.firstOrNull { n.contains(" ${it.key} ") }?.value }
    /** "roz subah 7 baje anime wallpaper badlo" → on; "daily wallpaper band karo" → off; null = not this. */
    fun parse(t0: String): Daily? {
        val t = J2Text.norm(t0)
        if (!Regex("\\bwall ?papers?\\b|वॉलपेपर").containsMatchIn(t)) return null
        val daily = Regex("\\b(?:roz|rozana|har din|daily|everyday|every day|pratidin|auto change|auto badal|automatic)\\b").containsMatchIn(t)
        if (!daily) return null
        if (Regex("\\b(?:band|off|stop|mat|nahi)\\b").containsMatchIn(t)) return Daily(false, "", 0, 0)
        val tm = J2Brief.time(t) ?: (8 to 0)
        return Daily(true, category(t) ?: "nature", tm.first, tm.second)
    }
}


// ===================================================================== tiny pure PDF writer (fallback when android PdfDocument is unavailable; also lets the box check the bytes)
object J2Pdf {
    /** [lines]: (text, style) where style 0 = body 11pt, 1 = heading 14pt bold, 2 = title 20pt bold. Latin-1 only (others → '?', ₹ → "Rs"). */
    fun write(lines: List<Pair<String, Int>>, w: Int = 595, h: Int = 842, margin: Int = 40): ByteArray {
        fun esc(s: String) = s.replace("₹", "Rs ").replace("→", "->").replace("—", "-").replace("–", "-").replace("•", "-").replace("≈", "~")
            .map { if (it.code in 32..255) it else '?' }.joinToString("").replace("\\", "\\\\").replace("(", "\\(").replace(")", "\\)")
        val pages = ArrayList<StringBuilder>(); var cur = StringBuilder(); var y = h - margin - 10
        fun size(st: Int) = when (st) { 2 -> 20; 1 -> 14; else -> 11 }
        fun wrapAt(st: Int) = ((w - 2 * margin) / (size(st) * 0.5)).toInt()
        for ((text, st) in lines) {
            val words = text.split(" ").flatMap { wd -> if (wd.length > wrapAt(st)) wd.chunked(wrapAt(st)) else listOf(wd) }; val out = ArrayList<String>(); var l = ""
            for (wd in words) { val t = if (l.isEmpty()) wd else "$l $wd"; if (t.length > wrapAt(st) && l.isNotEmpty()) { out.add(l); l = wd } else l = t }
            if (l.isNotEmpty() || out.isEmpty()) out.add(l)
            for (o in out) {
                if (y < margin) { pages.add(cur); cur = StringBuilder(); y = h - margin - 10 }
                cur.append("BT /F${if (st > 0) 2 else 1} ${size(st)} Tf $margin $y Td (${esc(o)}) Tj ET\n")
                y -= size(st) + (if (st == 2) 10 else 5)
            }
        }
        pages.add(cur)
        val objs = ArrayList<String>()
        val n = pages.size
        // 1 catalog, 2 pages, 3 font regular, 4 font bold, then per page: page obj + content obj
        objs.add("<< /Type /Catalog /Pages 2 0 R >>")
        objs.add("<< /Type /Pages /Kids [" + (0 until n).joinToString(" ") { "${5 + it * 2} 0 R" } + "] /Count $n >>")
        objs.add("<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica /Encoding /WinAnsiEncoding >>")
        objs.add("<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica-Bold /Encoding /WinAnsiEncoding >>")
        for ((i, p) in pages.withIndex()) {
            objs.add("<< /Type /Page /Parent 2 0 R /MediaBox [0 0 $w $h] /Resources << /Font << /F1 3 0 R /F2 4 0 R >> >> /Contents ${6 + i * 2} 0 R >>")
            val body = p.toString().toByteArray(Charsets.ISO_8859_1)
            objs.add("<< /Length ${body.size} >>\nstream\n" + String(body, Charsets.ISO_8859_1) + "endstream")
        }
        val sb = StringBuilder("%PDF-1.4\n"); val offs = ArrayList<Int>()
        for ((i, o) in objs.withIndex()) { offs.add(sb.toString().toByteArray(Charsets.ISO_8859_1).size); sb.append("${i + 1} 0 obj\n$o\nendobj\n") }
        val x = sb.toString().toByteArray(Charsets.ISO_8859_1).size
        sb.append("xref\n0 ${objs.size + 1}\n0000000000 65535 f \n"); offs.forEach { sb.append(String.format(java.util.Locale.US, "%010d 00000 n \n", it)) }
        sb.append("trailer\n<< /Size ${objs.size + 1} /Root 1 0 R >>\nstartxref\n$x\n%%EOF\n")
        return sb.toString().toByteArray(Charsets.ISO_8859_1)
    }
}
