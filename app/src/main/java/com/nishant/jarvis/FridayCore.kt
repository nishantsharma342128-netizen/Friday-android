package com.nishant.jarvis

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.UUID

/** Search suggestions are search-demand clues, NOT proof a video/topic is trending. */
data class TrendClue(val topic: String, val seed: String, val observedAt: Long, val sourceUrl: String) {
    fun ageLabel(now: Long): String = if (now - observedAt > 24 * 3600_000L) "STALE – refresh first" else "Observed ${FridayCore.date(observedAt)} IST"
}

enum class FridayDestination(val display: String, val platform: String) {
    YOUTUBE_FACE("YouTube @phonetocode · face", "YouTube"),
    YOUTUBE_FACELESS("YouTube @phone2codee · faceless", "YouTube"),
    INSTAGRAM_FACELESS("Instagram @phone2codee · reel", "Instagram")
}

data class FridayDraft(
    val id: String, val destination: FridayDestination, val topic: String, val title: String,
    val description: String, val tags: String, val caption: String, val hook: String,
    val madeAt: Long, val source: String, val sourceTime: Long
) {
    fun toJson(): JSONObject = JSONObject().put("id", id).put("destination", destination.name)
        .put("topic", topic).put("title", title).put("description", description)
        .put("tags", tags).put("caption", caption).put("hook", hook)
        .put("madeAt", madeAt).put("source", source).put("sourceTime", sourceTime)
    companion object {
        fun fromJson(j: JSONObject): FridayDraft = FridayDraft(
            j.getString("id"), FridayDestination.valueOf(j.getString("destination")), j.getString("topic"),
            j.getString("title"), j.getString("description"), j.getString("tags"),
            j.getString("caption"), j.getString("hook"), j.getLong("madeAt"),
            j.optString("source"), j.optLong("sourceTime")
        )
    }
}

object FridayCore {
    private val india = TimeZone.getTimeZone("Asia/Kolkata")
    fun date(ms: Long): String = SimpleDateFormat("dd MMM yyyy, HH:mm", Locale.ENGLISH).apply { timeZone = india }.format(Date(ms))
    fun day(ms: Long): String = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { timeZone = india }.format(Date(ms))
    fun autocompleteUrl(seed: String): String = "https://suggestqueries.google.com/complete/search?client=firefox&ds=yt&hl=en&gl=IN&q=${Net.enc(seed)}"
    fun searchUrl(topic: String): String = "https://www.youtube.com/results?search_query=${Net.enc(topic)}"
    fun isRecent(e: TrendClue, now: Long): Boolean = now >= e.observedAt && now - e.observedAt <= 24 * 3600_000L
    fun parseSuggestions(json: String, seed: String, time: Long): List<TrendClue> {
        val outer = JSONArray(json)
        val suggestions = outer.getJSONArray(1)
        val link = autocompleteUrl(seed)
        val reject = listOf("phone se code hatane", "phone unlock", "promo code")
        return (0 until suggestions.length()).mapNotNull { i ->
            val text = suggestions.optString(i).trim()
            if (text.length < 9 || text.length > 90 || reject.any { text.contains(it, true) }) null
            else TrendClue(text, seed, time, link)
        }.distinctBy { it.topic.lowercase(Locale.ROOT) }.take(5)
    }
    fun generate(topicInput: String, destination: FridayDestination, clue: TrendClue? = null, now: Long = System.currentTimeMillis()): FridayDraft {
        val topic = topicInput.trim().replace(Regex("\\s+"), " ").take(72).ifBlank { "phone se coding" }
        val shortTopic = topic.replaceFirstChar { it.uppercase(Locale.ROOT) }
        val title = when (destination) {
            FridayDestination.YOUTUBE_FACE -> "$shortTopic | Phone Se Coding #Shorts"
            FridayDestination.YOUTUBE_FACELESS -> "$shortTopic in 30 Seconds | Coding #Shorts"
            FridayDestination.INSTAGRAM_FACELESS -> "$shortTopic | Phone Se Coding"
        }.take(100)
        val hook = if (destination == FridayDestination.YOUTUBE_FACE) "Camera hook: ‘$topic — phone pe karke dikhata hoon.’" else "On-screen hook: ‘$topic — 30 sec mein dekho.’"
        val tags = listOf("phone se coding", "coding in hindi", "mobile coding", "tech shorts", topic.lowercase(Locale.ROOT)).distinct().joinToString(", ")
        val hashtags = "#PhoneSeCoding #CodingInHindi #TechShorts"
        val description = "${if (destination == FridayDestination.YOUTUBE_FACE) "Face demo" else "Screen-recorded walkthrough"}: $topic. Show the actual steps and result before publishing.\n\nPhone par coding seekhna hai? Follow for practical tech shorts.\n\n$hashtags"
        val caption = "$topic 📱\n\nStep 1: show the setup. Step 2: demo on phone. Step 3: show result. Save this for later!\n\n$hashtags #ReelsIndia"
        return FridayDraft(UUID.randomUUID().toString(), destination, topic, title, description, tags, caption, hook, now, clue?.sourceUrl ?: "Manual idea (no trend evidence)", clue?.observedAt ?: 0)
    }
    /** Only an explicit action from the review screen permits an outbound platform handoff. */
    fun canHandoff(draft: FridayDraft, displayed: FridayDestination, userConfirmed: Boolean): Boolean =
        userConfirmed && draft.destination == displayed
    fun mayNotify(lastDate: String?, now: Long): Boolean = lastDate != day(now)
    fun report(clues: List<TrendClue>, now: Long): String {
        val recent = clues.filter { isRecent(it, now) }.take(3)
        return buildString {
            append("Friday · ").append(date(now)).append(" IST\n")
            append("India coding/tech search clues (not verified trends):\n")
            if (recent.isEmpty()) append("No fresh evidence. Open Trends and tap Refresh; no topics invented.\n")
            else recent.forEachIndexed { i, e -> append("${i + 1}. ${e.topic} — YouTube autocomplete IN (seed: ${e.seed}), ${date(e.observedAt)} IST\n${e.sourceUrl}\n") }
            append("\nYouTube @phonetocode: face demo. YouTube @phone2codee: screen tutorial. Instagram @phone2codee: reel.\n")
            append("Owner-only views, retention and best time: not connected inside app; check YouTube Studio / Instagram Insights.\n")
            append("Drafts require your review and a separate tap in the destination app. No autopost.\n")

        }
    }
}

class FridayStore(context: Context) {
    private val prefs = context.getSharedPreferences("friday_manager", Context.MODE_PRIVATE)
    fun clues(): List<TrendClue> = try {
        val a = JSONArray(prefs.getString("clues", "[]")); (0 until a.length()).map { i ->
            val o = a.getJSONObject(i); TrendClue(o.getString("topic"), o.getString("seed"), o.getLong("observedAt"), o.getString("source"))
        }
    } catch (_: Exception) { emptyList() }
    fun saveClues(list: List<TrendClue>) {
        val a = JSONArray(); list.take(24).forEach { a.put(JSONObject().put("topic", it.topic).put("seed", it.seed).put("observedAt", it.observedAt).put("source", it.sourceUrl)) }
        prefs.edit().putString("clues", a.toString()).apply()
    }
    fun drafts(): List<FridayDraft> = try {
        val a = JSONArray(prefs.getString("drafts", "[]")); (0 until a.length()).map { FridayDraft.fromJson(a.getJSONObject(it)) }
    } catch (_: Exception) { emptyList() }
    fun addDraft(draft: FridayDraft) {
        val a = JSONArray(); (listOf(draft) + drafts().filterNot { it.id == draft.id }).take(40).forEach { a.put(it.toJson()) }
        prefs.edit().putString("drafts", a.toString()).apply()
    }
    fun reports(): List<String> = try {
        val a = JSONArray(prefs.getString("reports", "[]")); (0 until a.length()).map { a.getString(it) }
    } catch (_: Exception) { emptyList() }
    fun saveReport(now: Long): String {
        val report = FridayCore.report(clues(), now)
        val a = JSONArray(); (listOf(report) + reports()).take(30).forEach { a.put(it) }
        prefs.edit().putString("reports", a.toString()).apply()
        return report
    }
    fun isDailyEnabled() = prefs.getBoolean("daily_enabled", false)
    fun setDailyEnabled(v: Boolean) { prefs.edit().putBoolean("daily_enabled", v).apply() }
    fun claimNotification(now: Long): Boolean {
        val day = FridayCore.day(now)
        if (!FridayCore.mayNotify(prefs.getString("last_alert_day", null), now)) return false
        return prefs.edit().putString("last_alert_day", day).commit()
    }
}
