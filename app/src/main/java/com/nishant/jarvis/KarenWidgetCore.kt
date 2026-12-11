package com.nishant.jarvis

import java.util.Locale

/**
 * v1.72 advanced home-screen widget — the pure half (no Android types, unit-tested in V172WidgetTest).
 * His ask: "phone ke widget section mein customize option ho; mic tap karke kuch bhi bolu to wahi jawab de, baar baar app open na
 * karna pade — movie play, data, song play sab widget se; widget transparent kar saku".
 *
 * The widget itself is the old v1.45 [HfWidget] / [HfWidgetMini] (extended, not duplicated). Per-widget-id settings live in
 * [KarenWidgetPrefs]; the mic / quick buttons run through [KarenWidgetVoiceActivity] (a small visible card, never the full app).
 */
object KarenWidgetCore {

    enum class Theme(val id: String, val label: String, val rgb: Int, val text: Int, val sub: Int) {
        DARK("dark", "Dark", 0x0A1626, 0xFFFFFFFF.toInt(), 0xB3E6FBFF.toInt()),
        LIGHT("light", "Light", 0xF4F6FA, 0xFF101828.toInt(), 0xB3101828.toInt()),
        ACCENT("accent", "Accent (neela)", 0x0B3D91, 0xFFFFFFFF.toInt(), 0xCCE6FBFF.toInt());
        companion object { fun of(id: String?) = values().firstOrNull { it.id == id } ?: DARK }
    }

    /** Corner radius choices in dp (each has its own white shape drawable, tinted at runtime). */
    val RADII = listOf(0, 12, 20, 28)
    /** Text size choices: id → sp for the answer line. */
    val TEXT_SIZES = linkedMapOf("small" to 12f, "medium" to 14f, "large" to 17f)

    /** One quick button: what it shows and the exact command it runs through the normal Karen router. */
    data class Quick(val id: String, val label: String, val command: String)

    val QUICK = listOf(
        Quick("mausam", "🌤 Mausam", "aaj ka mausam batao"),
        Quick("news", "📰 News", "aaj ki news batao"),
        Quick("score", "🏏 Score", "live score batao"),
        Quick("music", "🎵 Music", "mera mix chalao"),
        Quick("torch", "🔦 Torch", "torch on karo"),
        Quick("last", "🔁 Last", "wo dobara bolo"),
        Quick("watchlist", "🎬 Watchlist", "watch later list dikhao"),
        Quick("reminders", "⏰ Reminders", "mere reminders batao"),
    )
    val DEFAULT_QUICK = listOf("mausam", "news", "score", "music")
    const val MAX_QUICK = 4

    fun quick(id: String): Quick? = QUICK.firstOrNull { it.id == id }

    data class Config(
        /** Background transparency, 0 = solid … 100 = fully see-through. */
        val transparency: Int = 15,
        val theme: Theme = Theme.DARK,
        val radiusDp: Int = 28,
        val textSize: String = "medium",
        val showAnswer: Boolean = true,
        val showQuick: Boolean = true,
        val showInfo: Boolean = true,
        val quick: List<String> = DEFAULT_QUICK,
    ) {
        fun normalized(): Config = copy(
            transparency = transparency.coerceIn(0, 100),
            radiusDp = RADII.minByOrNull { kotlin.math.abs(it - radiusDp) } ?: 28,
            textSize = if (textSize in TEXT_SIZES) textSize else "medium",
            quick = cleanQuick(quick),
        )
    }

    /** Known ids only, no repeats, at most [MAX_QUICK]; an empty choice falls back to the defaults. */
    fun cleanQuick(ids: List<String>): List<String> = ids.map { it.trim().lowercase(Locale.ROOT) }.filter { quick(it) != null }.distinct().take(MAX_QUICK)

    /** Transparency % → background alpha byte (0 % = 255 opaque, 100 % = 0 invisible). */
    fun alphaFor(transparency: Int): Int = Math.round(255f * (100 - transparency.coerceIn(0, 100)) / 100f)

    /** The full ARGB background colour for a config. */
    fun bgArgb(c: Config): Int = (alphaFor(c.transparency) shl 24) or (c.theme.rgb and 0xFFFFFF)

    fun textSp(c: Config): Float = TEXT_SIZES[c.textSize] ?: 14f

    // ------------------------------------------------------------------ prefs (string map so the Android side stays thin)
    fun key(widgetId: Int, name: String) = "w_${widgetId}_$name"

    fun toMap(id: Int, c0: Config): Map<String, String> { val c = c0.normalized()
        return mapOf(key(id, "alpha") to c.transparency.toString(), key(id, "theme") to c.theme.id, key(id, "radius") to c.radiusDp.toString(),
            key(id, "text") to c.textSize, key(id, "show_answer") to c.showAnswer.toString(), key(id, "show_quick") to c.showQuick.toString(),
            key(id, "show_info") to c.showInfo.toString(), key(id, "quick") to c.quick.joinToString(","))
    }

    fun fromMap(id: Int, m: Map<String, String?>): Config {
        val d = Config()
        fun s(n: String) = m[key(id, n)]
        fun b(n: String, def: Boolean) = s(n)?.toBooleanStrictOrNull() ?: def
        return Config(
            transparency = s("alpha")?.toIntOrNull() ?: d.transparency,
            theme = Theme.of(s("theme")),
            radiusDp = s("radius")?.toIntOrNull() ?: d.radiusDp,
            textSize = s("text") ?: d.textSize,
            showAnswer = b("show_answer", d.showAnswer), showQuick = b("show_quick", d.showQuick), showInfo = b("show_info", d.showInfo),
            quick = s("quick")?.let { q -> q.split(',').filter { it.isNotBlank() } } ?: d.quick,
        ).normalized()
    }

    // ------------------------------------------------------------------ size classes (resizable widget)
    enum class Size { MINI, ROW, FULL }
    /** From the launcher's OPTION_APPWIDGET_MIN_WIDTH / MIN_HEIGHT (dp). 0 / unknown = the default 4×2 FULL. */
    fun sizeOf(minWidthDp: Int, minHeightDp: Int): Size = when {
        minWidthDp in 1..109 -> Size.MINI
        minHeightDp in 1..99 -> Size.ROW
        else -> Size.FULL
    }
    /** How many quick buttons fit the width (ROW shares the row with the mic). */
    fun quickSlots(size: Size, minWidthDp: Int): Int = when (size) {
        Size.MINI -> 0
        Size.ROW -> if (minWidthDp in 1..219) 2 else if (minWidthDp in 220..299) 3 else MAX_QUICK
        Size.FULL -> if (minWidthDp in 1..219) 3 else MAX_QUICK
    }

    // ------------------------------------------------------------------ what a widget command is (for the answer line + movie rule)
    enum class Kind { MOVIE_INFO, MOVIE_PLAY, MUSIC, WEATHER, NEWS, CRICKET, OTHER }

    fun kindOf(text: String): Kind {
        val t = text.lowercase(Locale.ROOT).trim()
        if (t.isBlank()) return Kind.OTHER
        val movieWord = Regex("(?<![a-z])(?:movie|movies|film|picture|web series|series|trailer|imdb|ott)(?![a-z])").containsMatchIn(t)
        if (MovieCore.isInfoAsk(t) && (movieWord || Regex("(?<![a-z])(?:kis|kaun ?se|kaunsi|konsi|which) (?:app|ott|platform)").containsMatchIn(t))) return Kind.MOVIE_INFO
        if (Regex("(?:weather|mausam|mosam|temperature|baarish|barish|tapman)").containsMatchIn(t)) return Kind.WEATHER
        if (Regex("(?<![a-z])(?:score|cricket|match|ipl|wicket)(?![a-z])").containsMatchIn(t)) return Kind.CRICKET
        if (Regex("(?<![a-z])(?:news|khabar|khabre|khabrein|samachar|headlines?)(?![a-z])").containsMatchIn(t)) return Kind.NEWS
        if (Regex("(?<![a-z])(?:gaana|gana|gaane|gane|song|songs|music|mix|playlist|bhajan)(?![a-z])").containsMatchIn(t)) return Kind.MUSIC
        if (MovieCore.isInfoAsk(t)) return Kind.MOVIE_INFO
        if (try { MovieCore.parse(text) is MovieCore.Ask.Play || MovieCore.parse(text) is MovieCore.Ask.PlayFromList } catch (_: Throwable) { false }) return Kind.MOVIE_PLAY
        return Kind.OTHER
    }

    /**
     * Widget rule: a movie play started from the widget only opens an official app / site (MovieCore OTT deep links,
     * [MovieCore.Target.Open]); the in-app players (YouTube embed / Archive file) are skipped. Pure filter used by MovieAndroid.
     */
    fun ottOnly(plan: List<MovieCore.Target>): List<MovieCore.Target> = plan.filterIsInstance<MovieCore.Target.Open>()

    // ------------------------------------------------------------------ answer text for the widget line
    /** Strips markdown / links / log prefixes and keeps it short enough for 3 widget lines. */
    fun widgetText(answer: String, max: Int = 220): String {
        var s = answer.replace(Regex("\\[([^\\]]+)]\\((https?://[^)]+)\\)"), "$1")
            .replace(Regex("https?://\\S+"), "")
            .replace(Regex("[*_`#>]+"), "")
            .replace(Regex("\\s+"), " ").trim()
        if (s.length > max) s = s.take(max - 1).trimEnd() + "…"
        return s
    }

    /** Is a log line an answer for the widget? Karen's own lines only (not his words, not system/debug lines). */
    fun isAnswer(who: String, text: String): Boolean = who != "YOU" && who != "SYS" && text.isNotBlank()

    /** The one-line info row ("🌤 … · 📰 …") from the last weather / news answers he got (no background polling). */
    fun infoLine(weather: String?, news: String?): String {
        val parts = listOfNotNull(weather?.takeIf { it.isNotBlank() }?.let { "🌤 " + widgetText(it, 70) }, news?.takeIf { it.isNotBlank() }?.let { "📰 " + widgetText(it, 70) })
        return if (parts.isEmpty()) "🌤 Mausam / 📰 News ke liye button dabao" else parts.joinToString("  ·  ")
    }

    // ------------------------------------------------------------------ the overlay card's life
    /** A widget session stays open this long at most (a long AI answer + one follow-up question). */
    const val SESSION_MS = 90_000L
    /** After Karen goes idle the card waits this long (he reads the answer), then closes. */
    const val CLOSE_AFTER_IDLE_MS = 1_800L
    /** Nothing heard → the card shows a hint this long, then closes. */
    const val CLOSE_AFTER_MISS_MS = 3_000L

    /** Should the card close now? Only once Karen is idle AND either answered, or the listen ended with nothing heard. */
    fun shouldClose(idle: Boolean, answered: Boolean, listenEnded: Boolean, heard: Boolean): Boolean = idle && (answered || (listenEnded && !heard))

    /** Mic permission flow: ask in the card once; after a "deny" (or "don't ask again") open the app's settings page. */
    enum class MicStep { LISTEN, ASK, SETTINGS }
    fun micStep(granted: Boolean, askedBefore: Boolean, canAskAgain: Boolean): MicStep = when {
        granted -> MicStep.LISTEN
        !askedBefore || canAskAgain -> MicStep.ASK
        else -> MicStep.SETTINGS
    }
}
