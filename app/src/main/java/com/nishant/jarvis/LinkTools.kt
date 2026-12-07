package com.nishant.jarvis

import org.json.JSONObject
import java.util.Locale

/**
 * v1.28 Part 5 — paste/share a link + say what to do. YouTube (watch-page player data: title, channel, duration, description, chapters,
 * caption tracks → transcript), Instagram (public og meta; honest when login-walled), any web page (readable text). Actions go to Gemini with
 * HIS key (summary, key points with timestamps, script/hook breakdown, caption/details, reference-style notes for the FRIDAY editor).
 * Never fakes: without a transcript the summary is built from title+description and says so. Pure; network injected.
 */
object LinkTools {
    enum class Kind { YOUTUBE, INSTAGRAM, DRIVE, WEB }
    data class Track(val url: String, val lang: String, val auto: Boolean)
    data class YtInfo(val id: String, val title: String, val channel: String, val seconds: Int, val description: String, val chapters: List<Pair<Int, String>>, val tracks: List<Track>, val views: Long)
    data class Seg(val ms: Long, val text: String)
    data class Page(val title: String, val description: String, val text: String, val image: String, val loginWall: Boolean)
    data class Material(val kind: Kind, val url: String, val title: String, val source: String, val body: String, val hasTranscript: Boolean, val label: String,
                        val yt: YtInfo? = null, val segs: List<Seg> = emptyList(), val page: Page? = null) {
        val ok: Boolean get() = title.isNotBlank() || body.isNotBlank()
    }

    fun kind(url: String): Kind {
        val u = url.lowercase(Locale.ROOT)
        return when {
            Regex("(?:youtube\\.com|youtu\\.be|youtube-nocookie\\.com)").containsMatchIn(u) -> Kind.YOUTUBE
            u.contains("instagram.com") -> Kind.INSTAGRAM
            u.contains("drive.google.com") -> Kind.DRIVE
            else -> Kind.WEB
        }
    }
    fun ytId(url: String): String? = Regex("(?:v=|youtu\\.be/|/shorts/|/embed/|/live/)([A-Za-z0-9_-]{11})").find(url)?.groupValues?.get(1)

    fun playerJson(html: String): JSONObject? {
        var from = 0
        while (true) {
            val i = html.indexOf("ytInitialPlayerResponse", from); if (i < 0) return null
            from = i + 10
            val j = html.indexOf('{', i); if (j < 0 || j - i > 40) continue
            val s = CricketLive.objectAtLarge(html, j) ?: continue
            try { return JSONObject(s) } catch (_: Exception) { }
        }
    }

    fun parseWatch(html: String): YtInfo? {
        val p = playerJson(html) ?: return null
        val v = p.optJSONObject("videoDetails") ?: return null
        val tracks = ArrayList<Track>()
        p.optJSONObject("captions")?.optJSONObject("playerCaptionsTracklistRenderer")?.optJSONArray("captionTracks")?.let { a ->
            for (k in 0 until a.length()) a.optJSONObject(k)?.let { t -> tracks.add(Track(t.optString("baseUrl").replace("\\u0026", "&"), t.optString("languageCode"), t.optString("kind") == "asr")) }
        }
        val desc = v.optString("shortDescription")
        return YtInfo(v.optString("videoId"), v.optString("title"), v.optString("author"), v.optString("lengthSeconds").toIntOrNull() ?: 0, desc, chapters(desc), tracks, v.optString("viewCount").toLongOrNull() ?: 0L)
    }

    /** "0:00 Intro / 1:23 Setup / 1:02:03 End" lines in a description. */
    fun chapters(desc: String): List<Pair<Int, String>> = Regex("(?m)^\\s*(?:(\\d{1,2}):)?(\\d{1,2}):(\\d{2})\\s*[-–:|]?\\s*(.{2,80})$").findAll(desc).map { m ->
        val h = m.groupValues[1].toIntOrNull() ?: 0
        (h * 3600 + m.groupValues[2].toInt() * 60 + m.groupValues[3].toInt()) to m.groupValues[4].trim()
    }.toList().let { if (it.size >= 2 && it.first().first == 0) it else emptyList() }

    /** Best caption track: Hindi/English manual first, then auto. */
    fun pickTrack(t: List<Track>): Track? = t.sortedBy { (if (it.auto) 10 else 0) + when { it.lang.startsWith("hi") -> 0; it.lang.startsWith("en") -> 1; else -> 3 } }.firstOrNull()

    fun parseJson3(s: String): List<Seg> = try {
        val ev = JSONObject(s).optJSONArray("events"); val out = ArrayList<Seg>()
        if (ev != null) for (i in 0 until ev.length()) {
            val e = ev.optJSONObject(i) ?: continue; val segs = e.optJSONArray("segs") ?: continue
            val txt = (0 until segs.length()).joinToString("") { segs.optJSONObject(it)?.optString("utf8").orEmpty() }.replace("\n", " ").trim()
            if (txt.isNotBlank()) out.add(Seg(e.optLong("tStartMs"), txt))
        }
        out
    } catch (_: Exception) { emptyList() }

    /** The older XML timedtext format (<text start="1.2" dur="..">…</text>). */
    fun parseTimedXml(s: String): List<Seg> = Regex("(?s)<text start=\"([\\d.]+)\"[^>]*>(.*?)</text>").findAll(s).map {
        Seg((it.groupValues[1].toDouble() * 1000).toLong(), unent(it.groupValues[2]).replace(Regex("\\s+"), " ").trim()) }.filter { it.text.isNotBlank() }.toList()

    private fun unent(s: String) = s.replace("&amp;", "&").replace("&quot;", "\"").replace("&#39;", "'").replace("&#039;", "'").replace("&lt;", "<").replace("&gt;", ">").replace("&nbsp;", " ")
    private fun meta(html: String, key: String): String = (Regex("(?is)<meta[^>]+(?:property|name)=[\"']${Regex.escape(key)}[\"'][^>]*content=[\"']([^\"']*)").find(html)
        ?: Regex("(?is)<meta[^>]+content=[\"']([^\"']*)[\"'][^>]*(?:property|name)=[\"']${Regex.escape(key)}[\"']").find(html))?.groupValues?.get(1)?.let { unent(it).trim() }.orEmpty()

    /** Readable text of an article: <p>/<h*>/<li> text outside script/style/nav/footer. */
    fun parsePage(html: String): Page {
        val title = meta(html, "og:title").ifBlank { Regex("(?is)<title[^>]*>(.*?)</title>").find(html)?.groupValues?.get(1)?.let { unent(it).trim() }.orEmpty() }
        val desc = meta(html, "og:description").ifBlank { meta(html, "description") }
        val body = html.replace(Regex("(?is)<(script|style|noscript|nav|footer|header|aside|form|svg)\\b.*?</\\1>"), " ")
        val paras = Regex("(?is)<(p|h1|h2|h3|li)\\b[^>]*>(.*?)</\\1>").findAll(body).map { unent(it.groupValues[2].replace(Regex("<[^>]+>"), " ")).replace(Regex("\\s+"), " ").trim() }
            .filter { it.length >= 40 || (it.length >= 12 && it.split(" ").size >= 3) }.distinct().toList()
        val text = paras.joinToString("\n").take(12000)
        val wall = Regex("(?i)log ?in to (?:see|continue|view)|sign in to continue|subscribe to (?:continue|read)|create an account to").containsMatchIn(body.take(200000)) && text.length < 600
        return Page(title, desc, text, meta(html, "og:image"), wall)
    }

    /** Instagram reel/post: og:title / og:description carry the caption on public posts; a bare "Instagram" page means login wall. */
    fun parseInstagram(html: String): Page {
        val p = parsePage(html)
        val desc = p.description
        val caption = Regex("(?s)on Instagram: [\"“](.*)[\"”]").find(desc)?.groupValues?.get(1)?.trim()
            ?: Regex("(?s)[\"“](.*)[\"”]").find(meta(html, "og:title"))?.groupValues?.get(1)?.trim() ?: ""
        val wall = (p.title.isBlank() || p.title.trim().equals("Instagram", true)) && desc.isBlank()
        return Page(p.title, desc, caption.ifBlank { desc }, p.image, wall)
    }

    fun mmss(sec: Int) = if (sec >= 3600) String.format(Locale.ROOT, "%d:%02d:%02d", sec / 3600, sec / 60 % 60, sec % 60) else String.format(Locale.ROOT, "%d:%02d", sec / 60, sec % 60)

    /** Transcript as timestamped lines (≈ every 20 s) for the AI; capped so a long video fits his free quota. */
    fun transcriptText(segs: List<Seg>, cap: Int = 14000): String {
        val sb = StringBuilder(); var lastMark = -100_000L
        for (s in segs) { if (s.ms - lastMark >= 20_000) { sb.append("\n[").append(mmss((s.ms / 1000).toInt())).append("] "); lastMark = s.ms } else sb.append(' '); sb.append(s.text); if (sb.length > cap) { sb.append(" …(baaki kata)"); break } }
        return sb.toString().trim()
    }

    /** Edit-style notes for "isse reference le ke meri video edit kar" (handed to the FRIDAY editor as reference notes). */
    fun styleNotes(info: YtInfo?, segs: List<Seg>, page: Page? = null): String {
        val parts = ArrayList<String>()
        if (info != null) {
            parts.add("Reference: \"${info.title}\" by ${info.channel}" + (if (info.seconds > 0) " (${mmss(info.seconds)})" else ""))
            if (info.seconds in 1..75) parts.add("Short-form: keep the edit under ${info.seconds + 5} s") else if (info.seconds > 75) parts.add("Long video: take only the pacing, keep his reel 30–60 s")
        } else if (page != null) parts.add("Reference: \"${page.title.take(80)}\"")
        if (segs.size >= 4) {
            val gaps = segs.zipWithNext { a, b -> (b.ms - a.ms) / 1000.0 }.filter { it in 0.3..20.0 }
            val avg = if (gaps.isNotEmpty()) gaps.average() else 0.0
            val words = segs.sumOf { it.text.split(" ").size }; val dur = ((segs.last().ms - segs.first().ms) / 1000.0).coerceAtLeast(1.0)
            val wps = words / dur
            parts.add("Hook line: \"${segs.first().text.take(90)}\"")
            parts.add(String.format(Locale.ROOT, "Pace: %.1f words/s (%s), caption line every ~%.1f s", wps, if (wps > 2.8) "fast — Tight cuts" else if (wps > 2.0) "normal cuts" else "relaxed — Light cuts", avg))
            parts.add("Captions: " + if (avg < 2.2) "2–3 words per line, bold, changing fast" else "3–4 words per line")
        } else parts.add("No transcript — pace unknown (default Normal cuts)")
        info?.chapters?.takeIf { it.isNotEmpty() }?.let { parts.add("Structure: " + it.take(6).joinToString(" → ") { c -> c.second.take(24) }) }
        return parts.joinToString("\n")
    }
    fun cutStrengthFor(notes: String): String = when { notes.contains("Tight cuts") -> "TIGHT"; notes.contains("Light cuts") -> "LIGHT"; else -> "NORMAL" }

    /** What the AI is told (Hinglish answer, honest labels). */
    fun prompt(action: String, m: Material, instruction: String): String {
        val task = when (action) {
            "link_points" -> "Give 5-8 key points in Hinglish (Roman script). " + (if (m.hasTranscript || m.yt?.chapters?.isNotEmpty() == true) "Start each with its timestamp [m:ss] from the transcript/chapters." else "There is NO transcript, so do not invent timestamps.")
            "link_script" -> "Break down its hook (first 3 seconds), structure and why it works, then write a NEW 30-45 s Hinglish reel script in the same style for the user's own channel (tech/AI/coding on phone). Mark HOOK / BODY / CTA."
            "link_caption" -> "Give its title, channel/author, length, and the caption/description cleaned up, plus 1 line what it is about. Hinglish."
            "link_reference" -> "Describe its editing style as a short checklist the user's video editor can follow: hook, length, pacing/cuts, caption style, b-roll/zoom use, music mood. Hinglish, max 8 lines."
            else -> "Summarise it in Hinglish (Roman script): 1-line gist, then 4-6 bullet points, then 1 line 'kaam ki baat'."
        }
        val honesty = if (m.hasTranscript) "" else "\nIMPORTANT: no transcript/full text was available — only the title/description below. Say clearly in the first line: \"(Transcript nahi mila — sirf title/description se)\". Do not pretend you watched it."
        return "The user shared a link and said: \"${instruction.ifBlank { "iska summary" }}\".\n$task$honesty\n\nSOURCE (${m.label}):\nTitle: ${m.title}\n${m.body.take(15000)}"
    }

    /** One fetch pass (blocking). [get] returns body text (throws on HTTP errors). */
    fun fetch(url: String, get: (String) -> String, tried: MutableList<String>? = null): Material {
        when (kind(url)) {
            Kind.YOUTUBE -> {
                val id = ytId(url) ?: return Material(Kind.YOUTUBE, url, "", "YouTube", "", false, "YouTube link mein video id nahi mili")
                var info: YtInfo? = null
                try { info = parseWatch(get("https://www.youtube.com/watch?v=$id&hl=en&app=desktop&persist_app=1&has_verified=1")); tried?.add("watch page: " + (info?.title ?: "no data")) } catch (e: Exception) { tried?.add("watch page: ${e.message?.take(50)}") }
                if (info == null) try {
                    val o = JSONObject(get("https://www.youtube.com/oembed?format=json&url=" + java.net.URLEncoder.encode("https://www.youtube.com/watch?v=$id", "UTF-8")))
                    info = YtInfo(id, o.optString("title"), o.optString("author_name"), 0, "", emptyList(), emptyList(), 0); tried?.add("oEmbed: ${info.title}")
                } catch (e: Exception) { tried?.add("oEmbed: ${e.message?.take(50)}") }
                if (info == null) return Material(Kind.YOUTUBE, url, "", "YouTube", "", false, "YouTube se details nahi mili")
                var segs: List<Seg> = emptyList()
                val tr = pickTrack(info.tracks)
                if (tr != null && tr.url.isNotBlank()) {
                    val base = if (tr.url.startsWith("http")) tr.url else "https://www.youtube.com" + tr.url
                    try { segs = parseJson3(get("$base&fmt=json3")); tried?.add("captions json3 (${tr.lang}${if (tr.auto) ", auto" else ""}): ${segs.size}") } catch (e: Exception) { tried?.add("captions: ${e.message?.take(50)}") }
                    if (segs.isEmpty()) try { segs = parseTimedXml(get(base)); tried?.add("captions xml: ${segs.size}") } catch (_: Exception) {}
                } else tried?.add("captions: video pe koi caption track nahi")
                val body = buildString {
                    append("Channel: ${info.channel}\n"); if (info.seconds > 0) append("Length: ${mmss(info.seconds)}\n")
                    if (info.chapters.isNotEmpty()) append("Chapters:\n" + info.chapters.joinToString("\n") { "[${mmss(it.first)}] ${it.second}" } + "\n")
                    if (info.description.isNotBlank()) append("Description:\n${info.description.take(3000)}\n")
                    if (segs.isNotEmpty()) append("Transcript:\n" + transcriptText(segs))
                }
                return Material(Kind.YOUTUBE, url, info.title, "YouTube · ${info.channel}", body, segs.isNotEmpty(), if (segs.isNotEmpty()) "YouTube transcript" else "YouTube title + description (transcript nahi mila)", info, segs)
            }
            Kind.INSTAGRAM -> {
                val p = try { parseInstagram(get(url)).also { tried?.add("instagram page: ${if (it.loginWall) "login wall" else "caption mila"}") } } catch (e: Exception) { tried?.add("instagram: ${e.message?.take(50)}"); null }
                if (p == null || p.loginWall) return Material(Kind.INSTAGRAM, url, "", "Instagram", "", false, "Instagram ne bina login ke ye post nahi dikhaya (login wall)", page = p)
                return Material(Kind.INSTAGRAM, url, p.title, "Instagram", "Caption: ${p.text}\nMeta: ${p.description}", false, "Instagram caption (video ki awaaz nahi)", page = p)
            }
            Kind.DRIVE -> return Material(Kind.DRIVE, url, "", "Google Drive", "", false, "Drive folder → Friday Auto-Pilot (v1.29)")
            Kind.WEB -> {
                val p = try { parsePage(get(url)).also { tried?.add("page: ${it.text.length} chars") } } catch (e: Exception) { tried?.add("page: ${e.message?.take(50)}"); null }
                    ?: return Material(Kind.WEB, url, "", "web", "", false, "Page khula nahi")
                if (p.loginWall) return Material(Kind.WEB, url, p.title, "web", "Description: ${p.description}", false, "Page login/subscription maangta hai — sirf title/description", page = p)
                val full = p.text.length >= 400
                return Material(Kind.WEB, url, p.title, hostOf(url), (if (p.description.isNotBlank()) "Description: ${p.description}\n" else "") + p.text, full, if (full) "article text" else "page title/description (poora text nahi mila)", page = p)
            }
        }
    }
    fun hostOf(url: String) = Regex("https?://(?:www\\.)?([^/]+)").find(url)?.groupValues?.get(1) ?: "web"

    /** Card shown before the AI answer — what was actually read. */
    fun header(m: Material): String = buildString {
        append("🔗 ").append(m.title.ifBlank { m.url }.take(110)).append('\n')
        m.yt?.let { append("   ${it.channel}" + (if (it.seconds > 0) " · ${mmss(it.seconds)}" else "") + "\n") }
        append("   Padha: ${m.label}")
    }
}
