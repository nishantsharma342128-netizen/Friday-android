package com.nishant.jarvis

import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

// =============================================================================== v1.29 🤖 FRIDAY Auto-Pilot (pure logic; Android side in AutoPilotAndroid.kt)
/**
 * His words (Oct 29): "google drive ka link paste karu aur bolu ki isme se roz ek video edit karke mere insta aur yt par post kar dena".
 * Keyless: the public folder is listed through Drive's embedded folder view and files come from drive.usercontent.google.com (the large-file
 * "can't scan for viruses" page is answered with its own form). Daily: next un-posted video → FRIDAY auto-edit → title/caption/hashtags +
 * thumbnail → the Post Scheduler. "Pehle mujhe dikha" mode posts only after his tap.
 */
data class DriveFile(val id: String, val name: String, val mime: String, val folder: Boolean) {
    val isVideo: Boolean get() = !folder && (mime.startsWith("video/") || Regex("\\.(?:mp4|mov|m4v|mkv|webm|3gp|avi)$", RegexOption.IGNORE_CASE).containsMatchIn(name))
}

object DriveFolder {
    /** Folder id from any share link ("/drive/folders/<id>", "/drive/u/0/folders/<id>?usp=sharing", "open?id=<id>", "folderview?id=<id>") or a bare id. */
    fun id(url: String): String? {
        val u = url.trim()
        Regex("/folders/([A-Za-z0-9_-]{10,})").find(u)?.let { return it.groupValues[1] }
        Regex("[?&]id=([A-Za-z0-9_-]{10,})").find(u)?.takeIf { u.contains("drive.google.com") }?.let { return it.groupValues[1] }
        return if (Regex("^[A-Za-z0-9_-]{20,}$").matches(u)) u else null
    }
    fun listUrl(id: String) = "https://drive.google.com/embeddedfolderview?id=$id#list"
    fun downloadUrl(id: String) = "https://drive.usercontent.google.com/download?id=$id&export=download&confirm=t"

    private fun unescape(s: String) = s.replace("&amp;", "&").replace("&#39;", "'").replace("&quot;", "\"").replace("&lt;", "<").replace("&gt;", ">").trim()

    /** Every entry of the embedded folder view (files + sub-folders), in page order. */
    fun parse(html: String): List<DriveFile> {
        val out = ArrayList<DriveFile>()
        val parts = html.split("class=\"flip-entry\"").drop(1)
        for (p in parts) {
            val id = Regex("^\\s*id=\"entry-([A-Za-z0-9_-]+)\"").find(p)?.groupValues?.get(1) ?: Regex("/(?:file/d|folders)/([A-Za-z0-9_-]+)").find(p)?.groupValues?.get(1) ?: continue
            val name = Regex("flip-entry-title\">([^<]*)<").find(p)?.groupValues?.get(1)?.let(::unescape) ?: continue
            val folder = p.contains("/drive/folders/") || p.contains("aria-label=\"Folder\"") || p.contains("aria-label=\"Shared folder\"")
            val mime = Regex("/type/([a-z]+/[^\"?]+)").find(p)?.groupValues?.get(1) ?: Regex("alt=\"(Video|Plain Text|Image|PDF)[^\"]*\"").find(p)?.groupValues?.get(1)?.let { if (it == "Video") "video/*" else "" } ?: ""
            out += DriveFile(id, name, if (folder) "folder" else mime, folder)
        }
        return out
    }

    /** "Not public" pages: Drive answers the embed of a private folder with a sign-in / 404 / access page. */
    fun looksPrivate(code: Int, html: String) = code == 404 || code == 403 || code == 401 ||
        (!html.contains("flip-entry") && (html.contains("accounts.google.com") || html.contains("ServiceLogin") || html.contains("You need access") || html.contains("Error 404")))

    /** The large-file virus-scan page → the URL its "Download anyway" form submits to. Null when the page is something else. */
    fun confirmUrl(html: String): String? {
        val form = Regex("(?s)<form[^>]*id=\"download-form\"[^>]*action=\"([^\"]+)\"[^>]*>(.*?)</form>").find(html) ?: return null
        val inputs = Regex("<input[^>]*type=\"hidden\"[^>]*name=\"([^\"]+)\"[^>]*value=\"([^\"]*)\"").findAll(form.groupValues[2]).map { it.groupValues[1] to unescape(it.groupValues[2]) }.toList()
        if (inputs.none { it.first == "id" }) return null
        return unescape(form.groupValues[1]) + "?" + inputs.joinToString("&") { (k, v) -> "$k=" + java.net.URLEncoder.encode(v, "UTF-8") }
    }
    /** Drive's "too many people downloaded this" page. */
    fun quotaHit(html: String) = Regex("(?i)quota exceeded|too many users have viewed or downloaded|download quota|can't download this file at this time").containsMatchIn(html)

    /** Next video to post: name order (natural: 2 before 10), skipping ids already done. */
    fun pickNext(files: List<DriveFile>, done: Set<String>): DriveFile? = files.filter { it.isVideo && it.id !in done }.sortedWith(Comparator { a, b -> natural(a.name, b.name) }).firstOrNull()
    fun natural(a: String, b: String): Int {
        val ra = Regex("\\d+|\\D+").findAll(a.lowercase(Locale.ROOT)).map { it.value }.toList(); val rb = Regex("\\d+|\\D+").findAll(b.lowercase(Locale.ROOT)).map { it.value }.toList()
        for (i in 0 until minOf(ra.size, rb.size)) {
            val x = ra[i]; val y = rb[i]
            val c = if (x[0].isDigit() && y[0].isDigit()) (x.trimStart('0').length - y.trimStart('0').length).let { if (it != 0) it else x.trimStart('0').compareTo(y.trimStart('0')) } else x.compareTo(y)
            if (c != 0) return c
        }
        return ra.size - rb.size
    }
}

data class AutoPilotConfig(val url: String = "", val folderId: String = "", val minuteOfDay: Int = 18 * 60, val platforms: List<String> = PostPlatform.ALL,
                           val approve: Boolean = true, val enabled: Boolean = false, val hashtags: String = "#shorts #coding #phonecoding #jarvis", val leadMin: Int = 60) {
    fun json(): JSONObject = JSONObject().put("url", url).put("folderId", folderId).put("minute", minuteOfDay).put("platforms", JSONArray(platforms)).put("approve", approve)
        .put("enabled", enabled).put("hashtags", hashtags).put("lead", leadMin)
    val timeLabel: String get() = String.format(Locale.ENGLISH, "%d:%02d %s", if ((minuteOfDay / 60) % 12 == 0) 12 else (minuteOfDay / 60) % 12, minuteOfDay % 60, if (minuteOfDay < 720) "AM" else "PM")
    companion object {
        fun from(s: String?): AutoPilotConfig = try { val o = JSONObject(s ?: ""); AutoPilotConfig(o.optString("url"), o.optString("folderId"), o.optInt("minute", 18 * 60),
            o.optJSONArray("platforms")?.let { a -> (0 until a.length()).map { a.optString(it) } }?.filter { it in PostPlatform.ALL }?.ifEmpty { null } ?: PostPlatform.ALL,
            o.optBoolean("approve", true), o.optBoolean("enabled"), o.optString("hashtags", "#shorts #coding #phonecoding #jarvis"), o.optInt("lead", 60)) } catch (_: Exception) { AutoPilotConfig() }
    }
}

data class AutoPilotDay(val day: String, val at: Long, val file: String, val ok: Boolean, val text: String) {
    fun json(): JSONObject = JSONObject().put("day", day).put("at", at).put("file", file).put("ok", ok).put("text", text)
    companion object { fun from(o: JSONObject) = AutoPilotDay(o.optString("day"), o.optLong("at"), o.optString("file"), o.optBoolean("ok"), o.optString("text")) }
}

/** Hinglish errors for the status screen / notifications. */
object AutoPilotErr {
    const val NOT_PUBLIC = "Folder public nahi hai. Drive mein folder › Share › General access › \"Anyone with the link\" karo, phir link dobara do."
    const val BAD_LINK = "Ye Google Drive FOLDER ka link nahi lagta. Folder khol ke Share › Copy link wala link do."
    const val NO_VIDEOS = "Folder mein koi video nahi mili (mp4/mov). Videos seedhe is folder mein rakho (sub-folder nahi)."
    const val ALL_DONE = "Folder ki saari videos post ho chuki 🎉 Nayi video daalo, kal se phir chalega."
    const val QUOTA = "Google ne is file ka download abhi rok diya (bahut downloads). Kal apne aap phir try karungi."
    const val TOO_BIG = "Video 700 MB se badi hai — phone pe edit ke liye bahut badi. Chhoti (1080p, 3 min tak) daalo."
    const val NO_SPACE = "Phone mein jagah kam hai (1 GB se kam). Kuch purani videos hatao."
    const val NET = "Internet nahi mila — net chalu karo, 20 min baad phir try karungi."
    const val BUSY = "Friday pehle se koi aur video edit kar rahi thi — 20 min baad phir try karungi."
    fun of(e: Throwable): String = when {
        e is java.net.UnknownHostException || e is java.net.SocketTimeoutException || e is java.net.ConnectException -> NET
        e.message?.startsWith("ERR:") == true -> e.message!!.removePrefix("ERR:")
        else -> "Kuch gadbad: ${e.message?.take(80) ?: e.javaClass.simpleName}"
    }
}

/** Title / caption / hashtags for a post: Gemini (his own key, JSON) or an offline draft from the file name + spoken words. */
object PostAi {
    data class Meta(val title: String, val caption: String, val hashtags: List<String>, val ai: Boolean, val description: String = "") {
        val captionFull: String get() = (caption + "\n\n" + hashtags.joinToString(" ")).trim()
    }
    fun cleanName(file: String) = file.substringBeforeLast('.').replace(Regex("[_\\-.]+"), " ").replace(Regex("\\b(?:final|edit|v\\d+|copy|vid|video|img|mov|\\d{6,})\\b", RegexOption.IGNORE_CASE), " ")
        .replace(Regex("\\s+"), " ").trim().replaceFirstChar { it.uppercase() }
    fun tags(s: String): List<String> = Regex("#?([\\p{L}0-9_]{2,30})").findAll(s).map { "#" + it.groupValues[1].lowercase(Locale.ROOT) }.distinct().take(8).toList()

    fun offline(file: String, spoken: String, defaultTags: String): Meta {
        val name = cleanName(file).ifBlank { "Aaj ki video" }
        val first = spoken.split(Regex("(?<=[.!?])\\s+")).firstOrNull { it.length in 12..90 }?.trim().orEmpty()
        val title = (if (name.length >= 6) name else first.ifBlank { name }).take(90)
        val cap = (if (first.isNotBlank() && first != title) "$first\n\n" else "") + "Watch till the end and follow for more 🚀"
        return Meta(title, cap, tags(defaultTags), false)
    }
    fun prompt(file: String, spoken: String, defaultTags: String, platforms: List<String>) = """You write short-form video post text for an Indian creator (Hinglish, coding/tech on a phone).
Video file name: "$file". What is said in the video (may be empty): "${spoken.take(1500)}".
Platforms: ${platforms.joinToString { PostPlatform.label(it) }}. His usual hashtags: $defaultTags.
Do not invent facts, numbers or claims that are not in the words above. Return ONLY JSON: {"title": string <= 90 chars, catchy, no hashtags,
"caption": string, 1-3 short ENGLISH lines (YouTube/Instagram text is always English) with 1-2 emojis, "description": string, 2-4 English lines for YouTube, "hashtags": array of 5-8 strings starting with #}."""
    fun parse(json: String, fallback: Meta): Meta = try {
        val o = JSONObject(json.trim().removePrefix("```json").removePrefix("```").removeSuffix("```").trim())
        val tg = o.optJSONArray("hashtags")?.let { a -> (0 until a.length()).map { a.optString(it) } }?.joinToString(" ")?.let(::tags).orEmpty()
        Meta(o.optString("title").replace(Regex("#\\S+"), "").trim().take(90).ifBlank { fallback.title }, o.optString("caption").trim().take(2000).ifBlank { fallback.caption },
            tg.ifEmpty { fallback.hashtags }, true, o.optString("description").trim().take(4500))
    } catch (_: Exception) { fallback }

    /** Blocking. Gemini with his key (JSON mode), else [offline]. Never throws. */
    fun meta(file: String, spoken: String, defaultTags: String, platforms: List<String>, key: String = try { Prefs.apiKey } catch (_: Throwable) { "" },
             post: (String, JSONObject) -> String = { u, b -> Net.postJson(u, b, mapOf("x-goog-api-key" to key), timeoutMs = 25_000) }): Meta {
        val off = offline(file, spoken, defaultTags)
        if (key.isBlank()) return off
        val body = JSONObject().put("contents", JSONArray().put(JSONObject().put("role", "user").put("parts", JSONArray().put(JSONObject().put("text", prompt(file, spoken, defaultTags, platforms))))))
            .put("generationConfig", JSONObject().put("temperature", 0.6).put("responseMimeType", "application/json"))
        for (model in GeminiJson.models()) try {
            val resp = post("https://generativelanguage.googleapis.com/v1beta/models/${Net.enc(model)}:generateContent", body)
            val m = parse(GeminiJson.text(resp), off); if (m.ai) return m
        } catch (_: Exception) {}
        return off
    }
}

/** Small shared helpers for "Gemini returns JSON" calls (his key only). */
object GeminiJson {
    fun models(): List<String> = (listOf(try { Prefs.model } catch (_: Throwable) { "" }) + Prefs.FALLBACK_MODELS).filter { it.isNotBlank() }.distinct().take(4)
    fun text(resp: String): String = JSONObject(resp).getJSONArray("candidates").getJSONObject(0).getJSONObject("content").getJSONArray("parts").getJSONObject(0).getString("text")
}
