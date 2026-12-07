package com.nishant.jarvis

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

// =============================================================================== v1.29 📤 FRIDAY Post Scheduler (pure logic; Android side in PostAndroid.kt)
/**
 * His words (Oct 29): "Instagram automation aur yt automation kar sake yani video upload schedule kar sake".
 * He queues video + title + caption (+ thumbnail) + platform + time. At the time JARVIS opens Instagram / YouTube with the video (share intent),
 * puts the caption on the clipboard, and JarvisAccessibilityService fills it and taps Next → Share/Upload. If anything blocks it, a
 * "1 tap kar de" notification opens the same screen ready. NOTHING is posted that he did not queue himself (or approve, for Auto-Pilot).
 */
object PostPlatform {
    const val IG = "instagram"; const val YT = "youtube"
    val ALL = listOf(IG, YT)
    fun of(s: String?): List<String> = when (s?.lowercase(Locale.ROOT)?.trim()) { "instagram", "insta", "ig", "reels", "reel" -> listOf(IG); "youtube", "yt", "shorts", "short" -> listOf(YT); else -> listOf(IG, YT) }
    fun pkg(p: String) = if (p == IG) "com.instagram.android" else "com.google.android.youtube"
    fun label(p: String) = if (p == IG) "Instagram Reels" else "YouTube Shorts"
    fun emoji(p: String) = if (p == IG) "📸" else "▶️"
}

object PostStatus {
    const val QUEUED = "queued"; const val APPROVAL = "approval"; const val POSTING = "posting"; const val POSTED = "posted"
    const val TAP = "needs_tap"; const val FAILED = "failed"; const val CANCELLED = "cancelled"
    /** v1.60: uploaded to YouTube with publishAt — YouTube itself publishes at the time. */
    const val SCHEDULED = "scheduled"
    /** v1.60: Instagram/YouTube API post waiting for the network to come back. */
    const val WAIT_NET = "wait_net"
    fun label(s: String) = when (s) { QUEUED -> "⏳ Queue mein"; APPROVAL -> "👀 Tera OK chahiye"; POSTING -> "🚀 Post ho raha"; POSTED -> "✅ Post ho gaya"
        TAP -> "👆 1 tap baaki"; FAILED -> "❌ Nahi hua"; CANCELLED -> "✖ Hataya"; SCHEDULED -> "📅 YouTube pe scheduled"; WAIT_NET -> "📶 Net ka intezaar"; else -> s }
    fun open(s: String) = s == QUEUED || s == APPROVAL || s == POSTING || s == TAP || s == SCHEDULED || s == WAIT_NET
}

data class PostItem(val id: String, val video: String, val title: String, val caption: String, val thumb: String, val platforms: List<String>, val at: Long,
                    val status: Map<String, String>, val source: String = "manual", val note: String = "", val createdAt: Long = 0L, val videoName: String = "",
                    // v1.60 Autopilot (official APIs): media kind, carousel photos, YT description/tags, his one confirm, what the platforms answered
                    val media: String = "video", val images: List<String> = emptyList(), val description: String = "", val hashtags: List<String> = emptyList(),
                    val confirmed: Boolean = false, val ytId: String = "", val ytSession: String = "", val igId: String = "", val apiNote: Map<String, String> = emptyMap()) {
    fun statusOf(p: String) = status[p] ?: PostStatus.QUEUED
    val open: Boolean get() = platforms.any { PostStatus.open(statusOf(it)) }
    val done: Boolean get() = platforms.all { statusOf(it) == PostStatus.POSTED }
    fun with(p: String, s: String) = copy(status = status + (p to s))
    /** The text that goes on the clipboard / into the caption box: caption, else the title. */
    val captionText: String get() = caption.ifBlank { title }
    fun json(): JSONObject = JSONObject().put("id", id).put("video", video).put("title", title).put("caption", caption).put("thumb", thumb)
        .put("platforms", JSONArray(platforms)).put("at", at).put("status", JSONObject(status as Map<*, *>)).put("source", source).put("note", note)
        .put("createdAt", createdAt).put("videoName", videoName)
        .put("media", media).put("images", JSONArray(images)).put("description", description).put("hashtags", JSONArray(hashtags)).put("confirmed", confirmed)
        .put("ytId", ytId).put("ytSession", ytSession).put("igId", igId).put("apiNote", JSONObject(apiNote as Map<*, *>))
    companion object {
        fun from(o: JSONObject): PostItem {
            val pl = o.optJSONArray("platforms")?.let { a -> (0 until a.length()).map { a.optString(it) } }?.filter { it in PostPlatform.ALL }?.ifEmpty { null } ?: PostPlatform.ALL
            val st = o.optJSONObject("status")?.let { s -> s.keys().asSequence().associateWith { s.optString(it) } } ?: emptyMap()
            fun arr(k: String) = o.optJSONArray(k)?.let { a -> (0 until a.length()).map { a.optString(it) } }?.filter { it.isNotBlank() } ?: emptyList()
            val an = o.optJSONObject("apiNote")?.let { s -> s.keys().asSequence().associateWith { s.optString(it) } } ?: emptyMap()
            return PostItem(o.optString("id"), o.optString("video"), o.optString("title"), o.optString("caption"), o.optString("thumb"), pl, o.optLong("at"), st,
                o.optString("source", "manual"), o.optString("note"), o.optLong("createdAt"), o.optString("videoName"),
                o.optString("media", "video").ifBlank { "video" }, arr("images"), o.optString("description"), arr("hashtags"), o.optBoolean("confirmed", false),
                o.optString("ytId"), o.optString("ytSession"), o.optString("igId"), an)
        }
    }
}

data class PostLogEntry(val at: Long, val id: String, val platform: String, val result: String, val reason: String, val title: String) {
    fun json(): JSONObject = JSONObject().put("at", at).put("id", id).put("platform", platform).put("result", result).put("reason", reason).put("title", title)
    companion object { fun from(o: JSONObject) = PostLogEntry(o.optLong("at"), o.optString("id"), o.optString("platform"), o.optString("result"), o.optString("reason"), o.optString("title")) }
}

/** File-backed queue + log (one JSON file each under [dir]); plain java so unit tests use a temp dir. */
class PostStore(val dir: File) {
    private val qf get() = File(dir, "queue.json")
    private val lf get() = File(dir, "log.json")
    @Synchronized fun all(): List<PostItem> = try { JSONArray(qf.readText()).let { a -> (0 until a.length()).map { PostItem.from(a.getJSONObject(it)) } } } catch (_: Exception) { emptyList() }
    @Synchronized fun save(items: List<PostItem>) { dir.mkdirs(); val t = File(dir, "queue.tmp"); t.writeText(JSONArray(items.map { it.json() }).toString()); t.renameTo(qf) }
    @Synchronized fun put(item: PostItem) { save(all().filter { it.id != item.id } + item) }
    fun get(id: String) = all().firstOrNull { it.id == id }
    @Synchronized fun update(id: String, f: (PostItem) -> PostItem): PostItem? { val cur = get(id) ?: return null; val n = f(cur); put(n); return n }
    @Synchronized fun log(): List<PostLogEntry> = try { JSONArray(lf.readText()).let { a -> (0 until a.length()).map { PostLogEntry.from(a.getJSONObject(it)) } } } catch (_: Exception) { emptyList() }
    @Synchronized fun addLog(e: PostLogEntry) { dir.mkdirs(); lf.writeText(JSONArray((log() + e).takeLast(200).map { it.json() }).toString()) }
    /** Upcoming / open items, soonest first. */
    fun upcoming(): List<PostItem> = all().filter { it.open }.sortedBy { it.at }
    /** Items whose time came while the phone was off: still open and due. */
    fun due(now: Long, slackMs: Long = 0L) = all().filter { it.open && it.platforms.any { p -> it.statusOf(p) == PostStatus.QUEUED } && it.at <= now + slackMs }
    /** Drop finished items older than [days] (their log lines stay). */
    @Synchronized fun prune(now: Long, days: Int = 14) { save(all().filter { it.open || now - it.at < days * 86_400_000L }) }
}

/** "kal 6 baje", "aaj shaam 7:30", "parso subah 10 baje", "30 oct 6 pm", "sunday 8 baje", "10 minute baad", "abhi". */
object PostTime {
    private val MON = listOf("jan", "feb", "mar", "apr", "may", "jun", "jul", "aug", "sep", "oct", "nov", "dec")
    private val WORDNUM = mapOf("ek" to 1, "do" to 2, "teen" to 3, "char" to 4, "chaar" to 4, "paanch" to 5, "panch" to 5, "chhe" to 6, "che" to 6, "chheh" to 6,
        "saat" to 7, "aath" to 8, "nau" to 9, "das" to 10, "gyarah" to 11, "barah" to 12, "baarah" to 12)
    private val DAYS = listOf(
        Calendar.MONDAY to "monday|somvar|somwar", Calendar.TUESDAY to "tuesday|mangalvar|mangalwar|mangal", Calendar.WEDNESDAY to "wednesday|budhvar|budhwar|budh",
        Calendar.THURSDAY to "thursday|guruvar|guruwar|veervar|brihaspativar", Calendar.FRIDAY to "shukravar|shukrawar|(?:agle|is|next|this|coming)\\s+friday|friday\\s+ko",
        Calendar.SATURDAY to "saturday|shanivar|shaniwar", Calendar.SUNDAY to "sunday|ravivar|raviwar|itvaar|itwar")

    fun norm(t0: String): String {
        var t = t0.lowercase(Locale.ROOT).replace(Regex("^\\s*(?:jarvis|friday|edith)[,!:]?\\s+"), " ")
        WORDNUM.forEach { (w, n) -> t = t.replace(Regex("\\b$w\\s+(baje|bje)\\b"), "$n $1") }
        return t.replace(Regex("\\s+"), " ").trim()
    }

    /** Epoch ms in [tz], or null when the words carry no time at all. A past time with no day named moves to tomorrow. */
    fun parse(text: String, now: Long, tz: TimeZone = TimeZone.getDefault()): Long? {
        val t = norm(text)
        Regex("\\b(\\d{1,3})\\s*(?:min|mins|minute|minutes|minat|mint)\\s*(?:baad|bad|mein|me|later|after)\\b").find(t)?.let { return now + it.groupValues[1].toLong() * 60_000L }
        Regex("\\b(\\d{1,2})\\s*(?:ghante|ghanta|hour|hours|hr|hrs)\\s*(?:baad|bad|mein|me|later|after)\\b").find(t)?.let { return now + it.groupValues[1].toLong() * 3_600_000L }
        if (Regex("\\b(?:abhi|turant|now|right now|isi waqt)\\b").containsMatchIn(t) && !Regex("\\b(?:baje|bje|am|pm|\\d{1,2}:\\d{2})\\b").containsMatchIn(t)) return now + 15_000L
        val cal = Calendar.getInstance(tz, Locale.ENGLISH).apply { timeInMillis = now; set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0) }
        var dayNamed = false
        var tt = t
        // explicit date: "30 oct", "oct 30", "30/10"
        val dm = Regex("\\b(\\d{1,2})\\s*(?:st|nd|rd|th)?\\s+(${MON.joinToString("|")})[a-z]*\\b").find(tt) ?: Regex("\\b(${MON.joinToString("|")})[a-z]*\\s+(\\d{1,2})\\b").find(tt)?.let { m ->
            Regex("(\\d{1,2}) (\\w+)").find("${m.groupValues[2]} ${m.groupValues[1]}") }
        val slash = Regex("\\b(\\d{1,2})[/-](\\d{1,2})(?:[/-](\\d{2,4}))?\\b").find(tt)
        if (dm != null) {
            val d = dm.groupValues[1].toInt(); val mo = MON.indexOf(dm.groupValues[2].take(3))
            if (d in 1..31 && mo >= 0) { cal.set(Calendar.MONTH, mo); cal.set(Calendar.DAY_OF_MONTH, d); if (cal.timeInMillis < now - 86_400_000L) cal.add(Calendar.YEAR, 1); dayNamed = true }
            tt = tt.replace(dm.value, " ")
        } else if (slash != null) {
            val d = slash.groupValues[1].toInt(); val mo = slash.groupValues[2].toInt() - 1
            if (d in 1..31 && mo in 0..11) { cal.set(Calendar.MONTH, mo); cal.set(Calendar.DAY_OF_MONTH, d); if (cal.timeInMillis < now - 86_400_000L) cal.add(Calendar.YEAR, 1); dayNamed = true }
            tt = tt.replace(slash.value, " ")
        } else {
            val off = when { Regex("\\b(?:parso|parson|parsoon|day after tomorrow)\\b").containsMatchIn(tt) -> 2; Regex("\\b(?:kal|kl|tomorrow|tmrw|kaal)\\b").containsMatchIn(tt) -> 1
                Regex("\\b(?:aaj|aj|today|tonight|aaj raat)\\b").containsMatchIn(tt) -> 0; else -> -1 }
            if (off >= 0) { cal.add(Calendar.DAY_OF_MONTH, off); dayNamed = true }
            else for ((dow, rx) in DAYS) if (Regex("\\b(?:$rx)\\b").containsMatchIn(tt)) {
                var add = (dow - cal.get(Calendar.DAY_OF_WEEK) + 7) % 7; if (add == 0) add = 7
                cal.add(Calendar.DAY_OF_MONTH, add); dayNamed = true; break
            }
        }
        // time of day
        val tm = Regex("\\b(\\d{1,2})(?:[:.](\\d{2}))?\\s*(am|pm|a\\.m\\.|p\\.m\\.|baje|bje|bajkar|o'?clock)\\b").find(tt) ?: Regex("\\b(\\d{1,2})[:.](\\d{2})\\b").find(tt)?.let { m ->
            Regex("(\\d{1,2})[:.](\\d{2})()").find(m.value) }
        val morning = Regex("\\b(?:subah|subha|savere|sawere|morning|am|a\\.m\\.)\\b").containsMatchIn(tt)
        val noon = Regex("\\b(?:dopahar|dopehar|dupahar|afternoon)\\b").containsMatchIn(tt)
        val evening = Regex("\\b(?:shaam|sham|evening|raat|rat|night|tonight|pm|p\\.m\\.)\\b").containsMatchIn(tt)
        var hour: Int; var minute = 0
        if (tm != null) {
            hour = tm.groupValues[1].toInt(); minute = tm.groupValues.getOrNull(2)?.toIntOrNull() ?: 0
            val ap = tm.groupValues.getOrNull(3) ?: ""
            if (Regex("\\b(?:saade|sade|saadhe|sadhe)\\s+$hour\\b").containsMatchIn(tt)) minute = 30
            if (Regex("\\b(?:sava|sawa)\\s+$hour\\b").containsMatchIn(tt)) minute = 15
            if (Regex("\\b(?:paune|pone)\\s+$hour\\b").containsMatchIn(tt)) { minute = 45; hour = (hour + 11) % 12 }
            if (hour > 23 || minute > 59) return null
            val pm = ap.startsWith("p") || evening || noon && hour < 6
            val am = ap.startsWith("a") || morning
            when {
                pm && hour < 12 -> hour += 12
                am && hour == 12 -> hour = 0
                !pm && !am && hour in 1..7 -> hour += 12            // "6 baje" for a post = shaam 6 (screen shows it, he can change)
            }
            if (Regex("\\b(?:raat|night)\\b").containsMatchIn(tt) && hour == 24) hour = 0
        } else {
            if (!dayNamed && !morning && !evening && !noon) return null
            hour = when { morning -> 9; noon -> 13; Regex("\\b(?:raat|night)\\b").containsMatchIn(tt) -> 21; else -> 18 }
        }
        cal.set(Calendar.HOUR_OF_DAY, hour.coerceIn(0, 23)); cal.set(Calendar.MINUTE, minute)
        if (!dayNamed && cal.timeInMillis <= now) cal.add(Calendar.DAY_OF_MONTH, 1)
        return cal.timeInMillis
    }

    fun dayKey(at: Long, tz: TimeZone = TimeZone.getDefault()): Int = Calendar.getInstance(tz).apply { timeInMillis = at }.let { it.get(Calendar.YEAR) * 1000 + it.get(Calendar.DAY_OF_YEAR) }
    fun hm(at: Long, tz: TimeZone = TimeZone.getDefault()): String {
        val c = Calendar.getInstance(tz).apply { timeInMillis = at }
        val h = c.get(Calendar.HOUR_OF_DAY); val m = c.get(Calendar.MINUTE)
        return String.format(Locale.ENGLISH, "%d:%02d %s", if (h % 12 == 0) 12 else h % 12, m, if (h < 12) "AM" else "PM")
    }
    /** "Aaj", "Kal", "Parso", else "Sat 1 Nov". */
    fun dayLabel(at: Long, now: Long, tz: TimeZone = TimeZone.getDefault()): String {
        val a = Calendar.getInstance(tz).apply { timeInMillis = at }; val n = Calendar.getInstance(tz).apply { timeInMillis = now }
        val diff = ((Calendar.getInstance(tz).apply { clear(); set(a.get(Calendar.YEAR), a.get(Calendar.MONTH), a.get(Calendar.DAY_OF_MONTH)) }.timeInMillis -
            Calendar.getInstance(tz).apply { clear(); set(n.get(Calendar.YEAR), n.get(Calendar.MONTH), n.get(Calendar.DAY_OF_MONTH)) }.timeInMillis) / 86_400_000L).toInt()
        return when (diff) { 0 -> "Aaj"; 1 -> "Kal"; 2 -> "Parso"; -1 -> "Kal (beeta)"; else -> String.format(Locale.ENGLISH, "%ta %d %tb", a, a.get(Calendar.DAY_OF_MONTH), a) }
    }
    fun label(at: Long, now: Long, tz: TimeZone = TimeZone.getDefault()) = "${dayLabel(at, now, tz)} ${hm(at, tz)}"
    /** Spoken: "kal shaam 6:00 baje". */
    fun spoken(at: Long, now: Long, tz: TimeZone = TimeZone.getDefault()): String {
        val h = Calendar.getInstance(tz).apply { timeInMillis = at }.get(Calendar.HOUR_OF_DAY)
        val part = when (h) { in 4..11 -> "subah"; in 12..15 -> "dopahar"; in 16..19 -> "shaam"; else -> "raat" }
        return "${dayLabel(at, now, tz).lowercase(Locale.ROOT)} $part ${hm(at, tz).substringBefore(' ')} baje"
    }
}

/** Which of an app's ACTION_SEND activities to use (Instagram has Feed / Reels / Story / Direct targets). */
object PostShare {
    fun pick(platform: String, activities: List<String>): String? {
        if (activities.isEmpty()) return null
        val prefs = if (platform == PostPlatform.IG) listOf("reel", "clips", "sharehandleractivity") else listOf("shorts", "upload", "")
        val avoid = if (platform == PostPlatform.IG) listOf("story", "direct", "message", "thread") else listOf("message", "chat")
        for (p in prefs) activities.firstOrNull { a -> a.lowercase(Locale.ROOT).contains(p) && avoid.none { a.lowercase(Locale.ROOT).contains(it) } }?.let { return it }
        return activities.firstOrNull { a -> avoid.none { a.lowercase(Locale.ROOT).contains(it) } }
    }
}

/**
 * The tap-through brain for Instagram's / YouTube's post screens, on a flat snapshot of the window ([UiNode]s, read by the accessibility
 * service). Pure, so the matcher is tested on fixture node trees. Hindi + English labels; never taps Discard/Delete/Cancel.
 */
data class UiNode(val text: String = "", val desc: String = "", val id: String = "", val hint: String = "", val cls: String = "",
                  val editable: Boolean = false, val clickable: Boolean = false, val enabled: Boolean = true, val selected: Boolean = false) {
    val label: String get() = (text.ifBlank { desc }).trim().lowercase(Locale.ROOT)
    val all: String get() = "$text | $desc | $hint | ${id.substringAfter(":id/")}".lowercase(Locale.ROOT)
}

object PostFlow {
    sealed class Act { data class Fill(val i: Int, val text: String, val what: String) : Act(); data class Tap(val i: Int, val what: String) : Act()
        data class Done(val ok: Boolean, val reason: String) : Act(); object Wait : Act() }
    class State(val platform: String, val caption: String, val title: String, val started: Long) {
        var captionFilled = false; var titleFilled = false; var descFilled = false; var finalTapped = 0L; var lastTap = 0L; var nexts = 0; var dismissals = 0
        var gone = 0; var step = "app khul raha hai"; var audienceDone = false; var reelPicked = false
    }
    const val TIMEOUT_MS = 120_000L

    private val NEVER = Regex("\\b(?:discard|delete|cancel|remove|close|back|exit|hatao|हटाएं|रद्द करें|मिटाएं|block|report|unfollow|log out|logout)\\b")
    private val NEXT = setOf("next", "आगे", "aage", "agla", "अगला", "continue", "जारी रखें", "done", "हो गया", "ho gaya", "next step")
    private val DISMISS = setOf("ok", "okay", "got it", "not now", "skip", "समझ गया", "ठीक है", "अभी नहीं", "dismiss", "maybe later", "no thanks", "baad mein", "later")
    private val IG_SHARE = setOf("share", "शेयर करें", "शेयर", "share reel", "post", "पोस्ट करें", "पोस्ट")
    private val YT_UPLOAD = setOf("upload", "upload short", "upload video", "अपलोड करें", "अपलोड", "शॉर्ट अपलोड करें", "वीडियो अपलोड करें", "post", "publish", "पब्लिश करें")
    private val CAPTION = Regex("(?:write a caption|add a caption|caption|कैप्शन|caption_input|caption_text)")
    private val TITLE = Regex("(?:create a title|add a title|caption your short|title your short|title|शीर्षक|टाइटल|title_edit)")
    private val DESC = Regex("(?:add description|description|विवरण|डिस्क्रिप्शन|description_edit)")

    private fun findBtn(nodes: List<UiNode>, set: Set<String>): Int = nodes.indexOfFirst { n ->
        n.enabled && n.label.isNotBlank() && (n.label in set || n.label.removeSuffix(" button") in set) && !NEVER.containsMatchIn(n.label) && !n.editable }

    fun next(s: State, nodes: List<UiNode>, now: Long): Act {
        if (now - s.started > TIMEOUT_MS) return Act.Done(false, "time khatam — atka: ${s.step}")
        val ig = s.platform == PostPlatform.IG
        val finalBtn = findBtn(nodes, if (ig) IG_SHARE else YT_UPLOAD)
        // after the final tap: done when the composer is gone (two quiet ticks) or an upload/sharing banner shows
        if (s.finalTapped > 0) {
            val composer = finalBtn >= 0 || nodes.any { it.editable && (CAPTION.containsMatchIn(it.all) || TITLE.containsMatchIn(it.all)) }
            if (nodes.any { Regex("(?:sharing|uploading|posted|upload ho|processing|your reel|your short|शेयर हो रहा|अपलोड हो रहा|अपलोड किया)").containsMatchIn(it.all) }) return Act.Done(true, "app ne upload shuru kar diya")
            if (!composer) { if (++s.gone >= 2) return Act.Done(true, "post screen band hua (upload shuru)") } else s.gone = 0
            if (composer && finalBtn >= 0 && now - s.finalTapped > 6000 && now - s.lastTap > 6000) { s.lastTap = now; return Act.Tap(finalBtn, "dobara ${if (ig) "Share" else "Upload"}") }
            return Act.Wait
        }
        if (now - s.lastTap < 1200) return Act.Wait
        // pop-ups first ("Not now", "OK", "Got it")
        val dis = findBtn(nodes, DISMISS)
        if (dis >= 0 && s.dismissals < 6 && finalBtn < 0) { s.dismissals++; s.lastTap = now; return Act.Tap(dis, "pop-up hataya (${nodes[dis].label})") }
        if (ig) {
            val cap = nodes.indexOfFirst { it.editable && CAPTION.containsMatchIn(it.all) }
            if (cap >= 0 && !s.captionFilled && s.caption.isNotBlank()) { s.captionFilled = true; s.step = "caption"; return Act.Fill(cap, s.caption, "caption") }
            if (finalBtn >= 0 && (s.captionFilled || s.caption.isBlank() || cap < 0)) { s.finalTapped = now; s.lastTap = now; s.step = "Share"; return Act.Tap(finalBtn, "Share") }
            if (!s.reelPicked) {
                val reel = nodes.indexOfFirst { it.label in setOf("reel", "reels", "रील", "रील्स") && !it.selected }
                if (reel >= 0 && nodes.none { it.label in NEXT }) { s.reelPicked = true; s.lastTap = now; s.step = "Reel chuna"; return Act.Tap(reel, "Reel chuna") }
            }
        } else {
            val title = nodes.indexOfFirst { it.editable && TITLE.containsMatchIn(it.all) && !DESC.containsMatchIn(it.hint.lowercase(Locale.ROOT)) }
            if (title >= 0 && !s.titleFilled && s.title.isNotBlank()) { s.titleFilled = true; s.step = "title"; return Act.Fill(title, s.title.take(100), "title") }
            val desc = nodes.indexOfFirst { it.editable && DESC.containsMatchIn(it.all) }
            if (desc >= 0 && !s.descFilled && s.caption.isNotBlank() && s.caption != s.title) { s.descFilled = true; s.step = "description"; return Act.Fill(desc, s.caption.take(4900), "description") }
            if (!s.audienceDone) {
                val kids = nodes.indexOfFirst { Regex("(?:not made for kids|बच्चों के लिए नहीं)").containsMatchIn(it.all) && !it.selected }
                if (kids >= 0) { s.audienceDone = true; s.lastTap = now; s.step = "audience"; return Act.Tap(kids, "audience: not made for kids") }
            }
            if (finalBtn >= 0 && (s.titleFilled || s.title.isBlank() || title < 0)) { s.finalTapped = now; s.lastTap = now; s.step = "Upload"; return Act.Tap(finalBtn, "Upload") }
        }
        val nx = findBtn(nodes, NEXT)
        if (nx >= 0 && s.nexts < 6) { s.nexts++; s.lastTap = now; s.step = "Next (${s.nexts})"; return Act.Tap(nx, "Next") }
        return Act.Wait
    }
}

/** Hinglish reasons for the "1 tap kar de" notification / the log. */
object PostWhy {
    fun noApp(p: String) = "${PostPlatform.label(p)} app phone mein nahi mila — install karke 'Abhi post' dabao."
    const val NO_A11Y = "Friday Accessibility band hai — isliye auto-tap nahi hua. Notification tap karo, app khulega + caption clipboard pe."
    const val LOCKED = "Phone lock tha — unlock karke notification tap karo, baaki main kar dungi."
    const val NO_VIDEO = "Video file nahi mili (delete ho gayi?) — queue mein dobara chuno."
    const val PHOTO_NEEDS_IG = "Photo/carousel auto-post ke liye Instagram connect chahiye (Studio › 📅 Autopilot)."
}
