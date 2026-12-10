package com.nishant.jarvis.os

import android.content.Context
import com.nishant.jarvis.Err
import com.nishant.jarvis.HandsFree
import com.nishant.jarvis.HfResults
import com.nishant.jarvis.HfRouter
import com.nishant.jarvis.HfTools
import com.nishant.jarvis.Prefs
import com.nishant.jarvis.RouteProbe
import com.nishant.jarvis.V146
import com.nishant.jarvis.V146T
import java.util.Locale

/**
 * v1.71 Karen free-API tools in the HandsFree registry (first slice in [V146.SLICES], anchored Hinglish phrases only):
 *  • news_daily  — "aaj ki India aur tech news", "daily news digest sunao" → India + tech headlines ([KarenApis.newsDaily])
 *  • movie_info  — "Dangal ki rating kya hai", "Dangal ka trailer dikhao", "Panchayat kis app pe hai", "Jawan ki cast batao"
 *                  → rating, cast, details, YouTube trailer LINK, where to watch + official deep link. INFO ONLY — never plays anything.
 * [parse] is pure (unit-tested); [handleVoice] is the one Assistant.handleText hook (before movie playback) and runs the tool through
 * HandsFree so the normal policy, chat card and voice apply.
 */
object KarenApiTools : V146.Slice {
    const val NEWS = "news_daily"
    const val MOVIE = "movie_info"
    val IDS = setOf(NEWS, MOVIE)

    override val TOOLS: List<HfTools.T> = listOf(
        HfTools.T(NEWS, V146T.J, "📰 India + Tech daily", "Today's India headlines plus tech headlines in one short digest (Google News, TOI, The Hindu, NDTV, BBC Hindi, Gadgets360, Livemint, Hacker News). Use for a daily news digest or 'India aur tech news'.",
            listOf(V146T.b("hindi", "Hindi headlines")), V146T.S, V146T.H, false, "n:$NEWS",
            V146T.k("india aur tech news", "daily news digest", "news digest", "tech aur india news", "aaj ka digest"),
            V146T.k("aaj ki india aur tech news", "daily news digest sunao"), listOf("items", "text")),
        HfTools.T(MOVIE, V146T.J, "🎬 Movie / series info", "Information about a movie or web series: rating, cast, director, story, YouTube trailer link, and which OTT app has it in India (with a link to open that official app). Information only: it never plays or streams anything.",
            listOf(V146T.s("title", "movie or series name", true), V146T.e("aspect", "what he asked about", "info", "rating", "trailer", "where", "cast")), V146T.S, V146T.H, false, "n:$MOVIE",
            V146T.k("movie ki rating", "trailer dikhao", "kis app pe hai", "movie ki cast", "movie ke baare mein", "kahan dekhein"),
            V146T.k("Dangal ki rating kya hai", "Panchayat kis app pe hai", "Jawan ka trailer dikhao"), listOf("title", "rating", "trailer", "where", "text"))
    )
    override val OVERRIDES: List<HfTools.T> get() = emptyList()

    sealed class Cmd {
        data class News(val hindi: Boolean) : Cmd()
        data class Movie(val title: String, val aspect: KarenApis.Aspect) : Cmd()
    }

    private fun rx(p: String) = Regex(p, RegexOption.IGNORE_CASE)
    private const val SAY = "(?: dikhao| dikha do| batao| bata do| sunao| suna do| do| chahiye| bhejo| please)?"
    private const val MW = "(?:movie|film|picture|web series|webseries|series|show)"
    private const val OF = "(?: $MW)? (?:ka|ki|ke)"
    private val NEWS_RX = listOf(
        rx("^(?:aaj ki |aaj ka |aaj ke |daily |roz ki |subah ki )?(?:india (?:aur|and|&|\\+) tech|tech (?:aur|and|&|\\+) india|india tech)(?: ki| ka| ke)? (?:news|khabar|khabrein|khabren|headlines|digest|update|updates)$SAY$"),
        rx("^(?:aaj ka |daily |roz ka )?news digest$SAY$"),
        rx("^daily news(?: digest)?$SAY$"),
        rx("^(?:give me |read )?(?:today'?s |my )?(?:daily )?(?:india and tech|india \\+ tech) (?:news|digest)$"))
    private val TRAILER = listOf(rx("^(.{2,60}?)$OF (?:official )?(?:trailer|teaser)(?: ka link)?$SAY(?: kahan hai| hai kya)?$"),
        rx("^(?:show me |send me )?(?:the )?(?:trailer|teaser) (?:of|for) (.{2,60})$"))
    private val RATING = listOf(rx("^(.{2,60}?)$OF (?:imdb rating|rating|ratings|review|reviews)(?: kya hai| kitni hai| kaisi hai| kya h)?$SAY$"),
        rx("^(.{2,60}?) (?:kaisi|kaisa) (?:movie|film|series|web series|show) hai$"),
        rx("^(?:what is |what's )?(?:the )?(?:imdb )?rating of (.{2,60})$"))
    private val WHERE = listOf(rx("^(.{2,60}?)(?: $MW)? (?:kis|kaun ?se|kaunsi|konse|konsi|kaun si) (?:app|ott|platform|ott app|channel) (?:pe|par|mein|me) (?:hai|hai kya|aayegi|aaegi|aati hai|milegi|milega|dekh sakte hain|chal rahi hai|aa rahi hai|stream ho rahi hai)$"),
        rx("^(.{2,60}?)(?: $MW)? (?:kahan|kaha|kidhar) (?:dekhein|dekhe|dekhu|dekh sakte hain|dekh sakta hoon|dekh sakti hoon|milegi|milega|stream ho rahi hai|available hai)$"),
        rx("^where (?:can i |to )?(?:watch|stream) (.{2,60})$"))
    private val CAST = listOf(rx("^(.{2,60}?)$OF (?:cast|star cast|starcast|actors|director)(?: kaun hai| kaun hain| kya hai)?$SAY$"),
        rx("^who (?:is in|acted in|directed|are the actors in) (.{2,60})$"))
    private val INFO = listOf(rx("^(.{2,60}?) $MW (?:ke baare mein|ke bare me|ke bare mein|ki details|ki jaankari|ki jankari|ka review|info)$SAY$"),
        rx("^(?:movie|film|series) info (.{2,60})$"), rx("^tell me about (?:the )?(?:movie|film|series|show) (.{2,60})$"))
    /** Titles that are clearly not a film / show (apps, devices, services) — left to every other command. */
    private val NOT_TITLE = Regex("(?i)\\b(?:app|apps|website|phone|mobile|battery|whatsapp|instagram|youtube|restaurant|hotel|product|shop|cibil|credit|loan|bank|gaana|gana|song|video|photo|is|iss|ye|yeh|wo|woh|meri|mera|uski|uska)\\b")

    private fun title(raw: String): String? {
        val t = raw.trim().trim('"', '\'', ',', '.').replace(Regex("(?i)\\s+(?:wali|wala)$"), "").replace(Regex("(?i)^(?:the )?$MW\\s+"), "").trim()
        if (t.length < 2 || t.split(" ").size > 8 || NOT_TITLE.containsMatchIn(t)) return null
        return t
    }

    fun parse(text0: String): Cmd? {
        val t = text0.trim().trimEnd('?', '.', '!', '।').replace(Regex("\\s+"), " ").replace(Regex("^(?:hey karen|ok karen|karen)[,\\s]+", RegexOption.IGNORE_CASE), "")
        if (t.length < 4 || t.length > 140) return null
        if (NEWS_RX.any { it.matches(t) }) return Cmd.News(Regex("(?i)hindi").containsMatchIn(t))
        val groups = listOf(TRAILER to KarenApis.Aspect.TRAILER, RATING to KarenApis.Aspect.RATING, WHERE to KarenApis.Aspect.WHERE, CAST to KarenApis.Aspect.CAST, INFO to KarenApis.Aspect.INFO)
        for ((list, aspect) in groups) for (r in list) r.matchEntire(t)?.let { m -> title(m.groupValues[1])?.let { return Cmd.Movie(it, aspect) } }
        return null
    }

    override fun route(t: String, raw: String): HfRouter.Route? = when (val c = parse(raw) ?: parse(t)) {
        is Cmd.News -> V146T.r(NEWS, if (c.hindi) mapOf("hindi" to "true") else emptyMap(), "v1.71 karen apis")
        is Cmd.Movie -> V146T.r(MOVIE, mapOf("title" to c.title, "aspect" to c.aspect.name.lowercase(Locale.ROOT)), "v1.71 karen apis")
        null -> null
    }

    data class Out(val text: String, val spoken: String, val data: Map<String, String>)

    /** Blocking (network). [h] null = production HTTP + cache. */
    fun run(name: String, a: Map<String, String>, heard: String, h: KarenHttp? = null): Out? {
        if (name !in IDS) return null
        return when (name) {
            NEWS -> {
                val hindi = a["hindi"] == "true" || (try { Prefs.replyStyle == "hindi" } catch (_: Throwable) { false })
                val r = KarenApis.newsDaily(hindi, h)
                Out(r.text, r.spoken, mapOf("items" to r.items.size.toString(), "source" to r.source))
            }
            else -> {
                val parsed = parse(heard) as? Cmd.Movie
                val title = a["title"].orEmpty().ifBlank { parsed?.title.orEmpty() }
                if (title.isBlank()) return Out("Kaunsi movie ya series? Naam ke saath bolo, jaise \"Dangal ki rating kya hai\".", "Kaunsi movie? Naam bolo.", emptyMap())
                val aspect = try { KarenApis.Aspect.valueOf(a["aspect"].orEmpty().uppercase(Locale.ROOT)) } catch (_: Exception) { parsed?.aspect ?: KarenApis.Aspect.INFO }
                val info = KarenApis.movie(title, h)
                val ans = KarenApis.movieAnswer(title, aspect, info)
                Out(ans.text, ans.spoken, mapOfNotNull("title" to (info?.title ?: title), "rating" to info?.rating, "trailer" to info?.trailer,
                    "where" to info?.providers?.joinToString(", "), "watch_url" to info?.watchUrl, "source" to ans.source))
            }
        }
    }
    private fun mapOfNotNull(vararg p: Pair<String, String?>): Map<String, String> = p.mapNotNull { (k, v) -> v?.takeIf { it.isNotBlank() }?.let { k to it } }.toMap()

    override fun native(ctx: Context, name: String, a: Map<String, String>, heard: String): HfResults.R? {
        if (name !in IDS) return null
        val out = run(name, a, heard) ?: return null
        return HandsFree.show(name, out.text, out.spoken, out.data)
    }

    /** Assistant.handleText hook (before movie playback): anchored info / news phrases run their tool through HandsFree. */
    fun handleVoice(ctx: Context, text: String): Boolean {
        val c = parse(text) ?: return false
        val r = route(text, text) ?: return false
        val t = HfTools.byId(r.tool) ?: return false
        RouteProbe.hit("tool", if (c is Cmd.News) NEWS else MOVIE)
        return try { HandsFree.run(ctx, t, r.args, text); true } catch (e: Throwable) { Err.log("KarenApiTools", e); false }
    }
}
