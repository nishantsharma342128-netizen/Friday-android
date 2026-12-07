package com.nishant.jarvis

import java.util.Locale
import kotlin.math.max
import kotlin.math.min

/**
 * v1.37 (versionCode 39) — pure parts, unit-tested in V137Test.
 * His ask (Oct 30, 8:35 PM): "jarvis mai wallpaper wala hai is feature mai 3d wallpaper ready made 4k add kar … aur sath mai live wallpapers bhi add karna
 * ready made … sath mai screen live reading ka ho jaise mai jarvis se bolu screen par kya hai aur wo bta de ki wo kya hai".
 *  1. [Ready3D]   Ready 3D gallery in the 🪟 3D tab: Wallhaven SFW "CGI" renders (portrait, ≥1080x1920, "4K only" chip ≥2160x3840), counts checked live 2026-10-30.
 *  2. [LivePresets] 16 built-in animated live wallpapers (Canvas, offline, ≤30 fps, nothing draws while not visible) + [LiveVideos] free-licence
 *     looping clips from Wikimedia Commons (CC BY / CC BY-SA / CC0 / public domain, credited, downloaded once and cached by [LiveVideoCache]).
 *  3. [ScreenReadParser] / [ScreenSummary] / [ScreenReadEngine]: "Jarvis screen par kya hai" → accessibility text summary (always, offline) +
 *     on-device OCR (text inside images) + Gemini vision (real "what is this") when his key works, falling back on 429 / no key / no net.
 */

/** Truthful resolution badge: "4K" only when the short side is ≥ 2160 or the long side ≥ 3840. */
object ReadyRes {
    fun badge(w: Int, h: Int): String {
        if (w <= 0 || h <= 0) return ""
        val s = min(w, h); val l = max(w, h)
        return when {
            s >= 2160 || l >= 3840 -> "4K"
            s >= 1440 || l >= 2560 -> "2K"
            s >= 1080 || l >= 1920 -> "FHD"
            s >= 720 -> "HD"
            else -> ""
        }
    }
    /** How far the full image is shrunk (power of two) so it still covers [dstW]x[dstH] — keeps a 7500x10000 render ≈ 19 MB in memory, not 300 MB. */
    fun sampleFor(srcW: Int, srcH: Int, dstW: Int, dstH: Int): Int {
        var s = 1
        if (srcW <= 0 || srcH <= 0) return 1
        while (srcW / (s * 2) >= dstW && srcH / (s * 2) >= dstH) s *= 2
        return s
    }
}

/** The Ready 3D chips (ids start with "3d_" so they never clash with the v1.35 Ready chips). */
object Ready3D {
    const val TOP = "3d_top"; const val K4 = "3d_4k"
    const val MIN_FHD = "1080x1920"; const val MIN_4K = "2160x3840"
    /** Measured on the box 2026-10-30: bare "cgi" (any sorting) also brings painted girls/portraits, so Top/4K rotate the clean sub-queries instead.
     *  Wallhaven's "cgi" tag also carries painted portraits, anime boys and posters; these keep the chips on 3D renders. (Not "-anime": Wallhaven then drops almost everything — "cgi car" 36 → 2.) */
    const val EX = "-portrait -men -man -boy -typography -blood"
    /** Superhero / cars can't drop "man" (Iron Man, Spider-Man) — lighter set. */
    const val EX_LIGHT = "-typography -blood"
    val CATS = listOf(
        ReadyCat(TOP, "🔥", "Top 3D", listOf("cgi abstract", "cgi space", "cgi neon", "cgi minimalism"), "100", listOf("top 3d", "best 3d", "3d wallpaper", "3d wala", "3d"), sorting = "favorites", atleast = MIN_FHD, exclude = EX),
        ReadyCat(K4, "💎", "4K only", listOf("cgi abstract", "abstract", "cgi space", "cgi minimalism", "cgi neon", "cgi landscape"), "100", listOf("4k", "4 k", "ultra hd", "uhd", "high quality"), atleast = MIN_4K, exclude = EX),
        ReadyCat("3d_abstract", "🌀", "Abstract 3D", listOf("cgi abstract", "3D Abstract", "geometry"), "100", listOf("abstract 3d", "3d abstract", "abstract"), atleast = MIN_FHD, exclude = EX),
        ReadyCat("3d_neon", "🌆", "Neon / Cyber", listOf("cgi neon", "cgi cyberpunk", "neon abstract"), "100", listOf("neon", "cyber", "cyberpunk", "glow"), atleast = MIN_FHD, exclude = EX),
        ReadyCat("3d_cars", "🏎️", "Cars 3D", listOf("cgi car", "digital art car"), "100", listOf("car", "cars", "gaadi", "gadi", "3d car"), atleast = MIN_FHD, exclude = EX_LIGHT),
        ReadyCat("3d_space", "🪐", "Space 3D", listOf("cgi space", "cgi planet"), "100", listOf("space", "planet", "galaxy", "3d space"), atleast = MIN_FHD, exclude = EX),
        ReadyCat("3d_minimal", "◻️", "Minimal 3D", listOf("cgi minimalism", "low poly"), "100", listOf("minimal", "simple", "low poly"), atleast = MIN_FHD, exclude = EX),
        ReadyCat("3d_amoled", "🖤", "AMOLED 3D", listOf("cgi black background", "cgi dark"), "100", listOf("amoled", "dark", "black", "kala"), atleast = MIN_FHD, exclude = EX),
        ReadyCat("3d_hero", "🦸", "Superhero 3D", listOf("cgi superhero", "cgi marvel", "cgi Spider-Man", "cgi Batman"), "110", listOf("superhero", "marvel", "iron man", "spiderman", "batman"), atleast = MIN_FHD, exclude = EX_LIGHT)
    )
    /** Chips on the 3D tab (❤️ favourites are shared with the Ready tab). */
    val CHIPS = CATS.map { it.id } + ReadyCats.FAV
    fun of(id: String?): ReadyCat? = CATS.firstOrNull { it.id == id }
    fun is3d(id: String?) = id != null && id.startsWith("3d_")
}

/** One built-in animated live wallpaper. All are drawn on the phone (no download), capped at [fps]. */
data class LivePreset(val id: String, val emoji: String, val label: String, val fps: Int = 30, val usesSensor: Boolean = false, val note: String = "") { val chip get() = "$emoji $label" }

object LivePresets {
    const val FPS_CAP = 30
    const val LOW_POWER_FPS = 15
    /** The first four are the v1.31 styles (same ids, so his current live wallpaper keeps working). */
    val ALL = listOf(
        LivePreset("hud", "🌀", "Friday HUD"),
        LivePreset("particles", "✨", "Particles"),
        LivePreset("clock", "🕒", "Clock HUD", fps = 2),
        LivePreset("matrix", "🟩", "Matrix code"),
        LivePreset("nebula", "🌌", "Nebula"),
        LivePreset("reactor_pulse", "💠", "Arc reactor pulse"),
        LivePreset("rain_glass", "🌧️", "Rain on glass"),
        LivePreset("aurora", "🌈", "Aurora"),
        LivePreset("waves", "🌊", "Ocean waves"),
        LivePreset("fireflies", "🌟", "Fireflies"),
        LivePreset("neon_grid", "🌆", "Neon grid"),
        LivePreset("warp", "🚀", "Starfield warp"),
        LivePreset("bubbles", "🫧", "Bubbles"),
        LivePreset("galaxy", "🌀", "Galaxy spiral"),
        LivePreset("snow", "❄️", "Snowfall"),
        LivePreset("lava", "🟠", "Lava lamp")
    )
    val IDS = ALL.map { it.id }.toSet()
    fun of(id: String?): LivePreset? = ALL.firstOrNull { it.id == id }
    /** Voice words → a v1.37 preset ("aurora live wallpaper", "baarish wala live wallpaper"). */
    private val WORDS = listOf("nebula" to "nebula", "aurora" to "aurora", "northern lights" to "aurora", "rain" to "rain_glass", "baarish" to "rain_glass", "barish" to "rain_glass",
        "waves" to "waves", "samundar" to "waves", "ocean" to "waves", "fireflies" to "fireflies", "jugnu" to "fireflies", "neon grid" to "neon_grid", "synthwave" to "neon_grid",
        "retro" to "neon_grid", "warp" to "warp", "starfield" to "warp", "bubbles" to "bubbles", "bulbule" to "bubbles", "galaxy" to "galaxy", "snow" to "snow", "barf" to "snow",
        "lava" to "lava", "arc reactor pulse" to "reactor_pulse", "pulse" to "reactor_pulse")
    fun fromWords(t: String): String? { val n = " " + t.lowercase(Locale.ROOT) + " "; return WORDS.sortedByDescending { it.first.length }.firstOrNull { n.contains(" ${it.first} ") }?.second }
    fun isPreset(id: String?) = id != null && id in IDS
    /** Frames per second for a preset: never above [FPS_CAP]; battery saver halves it (clock stays at 1–2). */
    fun fps(id: String, lowPower: Boolean): Int {
        val base = (of(id)?.fps ?: FPS_CAP).coerceIn(1, FPS_CAP)
        return if (lowPower) min(base, if (base <= 2) 1 else LOW_POWER_FPS) else base
    }
    /** Delay until the next frame; 0 frames while not visible (the engine must not schedule at all). */
    fun frameDelayMs(id: String, lowPower: Boolean, visible: Boolean): Long? = if (!visible) null else 1000L / fps(id, lowPower)
}

/** A free-licence looping clip from Wikimedia Commons. [url] = Commons' own 1080p VP9 transcode (plays in Android's MediaPlayer). */
data class LiveVideo(val id: String, val emoji: String, val label: String, val url: String, val thumb: String, val page: String, val licence: String,
                     val author: String, val seconds: Int, val approxMb: Double, val portrait: Boolean = false) {
    val credit get() = "$author · $licence · Wikimedia Commons"
    fun fileName() = "loop_" + id.replace(Regex("[^a-z0-9_]"), "_") + ".webm"
}

object LiveVideos {
    private const val T = "https://upload.wikimedia.org/wikipedia/commons/transcoded/"
    private const val P = "https://commons.wikimedia.org/wiki/File:"
    /** Checked live from the box 2026-10-30 (Commons API: licence, author, size, transcodes). Licences allow reuse with credit (shown on every card). */
    val ALL: List<LiveVideo> = listOf(
        LiveVideo("v_jelly1", "🪼", "Jellyfish (blue)", "https://upload.wikimedia.org/wikipedia/commons/transcoded/e/ee/Jellyfish_at_Monterey_Bay_Aquarium_11_2017-11-21.webm/Jellyfish_at_Monterey_Bay_Aquarium_11_2017-11-21.webm.1080p.vp9.webm",
            "https://thumb.wikimedia.org/wikipedia/commons/thumb/e/ee/Jellyfish_at_Monterey_Bay_Aquarium_11_2017-11-21.webm/500px--Jellyfish_at_Monterey_Bay_Aquarium_11_2017-11-21.webm.jpg", "https://commons.wikimedia.org/wiki/File%3AJellyfish_at_Monterey_Bay_Aquarium_11_2017-11-21.webm", "CC BY-SA 4.0", "FASTILY", 19, 8.1),
        LiveVideo("v_jelly2", "🪼", "Jellyfish (glow)", "https://upload.wikimedia.org/wikipedia/commons/transcoded/1/1e/Jellyfish_at_Monterey_Bay_Aquarium_13_2017-11-21.webm/Jellyfish_at_Monterey_Bay_Aquarium_13_2017-11-21.webm.1080p.vp9.webm",
            "https://thumb.wikimedia.org/wikipedia/commons/thumb/1/1e/Jellyfish_at_Monterey_Bay_Aquarium_13_2017-11-21.webm/500px--Jellyfish_at_Monterey_Bay_Aquarium_13_2017-11-21.webm.jpg", "https://commons.wikimedia.org/wiki/File%3AJellyfish_at_Monterey_Bay_Aquarium_13_2017-11-21.webm", "CC BY-SA 4.0", "FASTILY", 22, 14.1),
        LiveVideo("v_aurora_is", "🌌", "Aurora · Iceland", "https://upload.wikimedia.org/wikipedia/commons/transcoded/f/ff/Aurora-Iceland_Northern_Lights_timelapse_2026-02-06.hd.webm/Aurora-Iceland_Northern_Lights_timelapse_2026-02-06.hd.webm.1080p.vp9.webm",
            "https://thumb.wikimedia.org/wikipedia/commons/thumb/f/ff/Aurora-Iceland_Northern_Lights_timelapse_2026-02-06.hd.webm/500px--Aurora-Iceland_Northern_Lights_timelapse_2026-02-06.hd.webm.jpg", "https://commons.wikimedia.org/wiki/File%3AAurora-Iceland_Northern_Lights_timelapse_2026-02-06.hd.webm", "CC BY 4.0", "G. Edward Johnson", 8, 3.9),
        LiveVideo("v_aurora_my", "🌌", "Northern lights", "https://upload.wikimedia.org/wikipedia/commons/transcoded/f/f4/002_Northern_lights_in_the_night_sky_over_M%C3%BDvatn_in_Iceland_Video_by_Giles_Laurent.webm/002_Northern_lights_in_the_night_sky_over_M%C3%BDvatn_in_Iceland_Video_by_Giles_Laurent.webm.1080p.vp9.webm",
            "https://thumb.wikimedia.org/wikipedia/commons/thumb/f/f4/002_Northern_lights_in_the_night_sky_over_M%C3%BDvatn_in_Iceland_Video_by_Giles_Laurent.webm/500px--002_Northern_lights_in_the_night_sky_over_M%C3%BDvatn_in_Iceland_Video_by_Giles_Laurent.webm.jpg", "https://commons.wikimedia.org/wiki/File%3A002_Northern_lights_in_the_night_sky_over_M%C3%BDvatn_in_Iceland_Video_by_Giles_Laurent.webm", "CC BY-SA 4.0", "Giles Laurent", 5, 2.6),
        LiveVideo("v_milky1", "🌠", "Milky Way timelapse", "https://upload.wikimedia.org/wikipedia/commons/transcoded/6/63/Milky_Way_Timelapse.webm/Milky_Way_Timelapse.webm.1080p.vp9.webm",
            "https://thumb.wikimedia.org/wikipedia/commons/thumb/6/63/Milky_Way_Timelapse.webm/500px--Milky_Way_Timelapse.webm.jpg", "https://commons.wikimedia.org/wiki/File%3AMilky_Way_Timelapse.webm", "CC BY 3.0", "Gamer noscope", 5, 1.5),
        LiveVideo("v_waterfall", "💧", "Waterfall (vertical)", "https://upload.wikimedia.org/wikipedia/commons/transcoded/9/94/Cascade_de_Syratu.webm/Cascade_de_Syratu.webm.1080p.vp9.webm",
            "https://thumb.wikimedia.org/wikipedia/commons/thumb/9/94/Cascade_de_Syratu.webm/500px--Cascade_de_Syratu.webm.jpg", "https://commons.wikimedia.org/wiki/File%3ACascade_de_Syratu.webm", "CC BY 4.0", "Arie m den toom", 16, 7.9, portrait = true),
        LiveVideo("v_earth", "🌍", "Earth at night", "https://upload.wikimedia.org/wikipedia/commons/transcoded/9/99/Animation_of_Rotating_Earth_at_Night.webm/Animation_of_Rotating_Earth_at_Night.webm.1080p.vp9.webm",
            "https://thumb.wikimedia.org/wikipedia/commons/thumb/9/99/Animation_of_Rotating_Earth_at_Night.webm/500px--Animation_of_Rotating_Earth_at_Night.webm.jpg", "https://commons.wikimedia.org/wiki/File%3AAnimation_of_Rotating_Earth_at_Night.webm", "Public domain", "NASA", 30, 2.6),
        LiveVideo("v_milky2", "✨", "Milky Way moving", "https://upload.wikimedia.org/wikipedia/commons/transcoded/0/0a/A_timelapse_of_the_Milky_Way%27s_movement_against_the_backdrop_of_the_Assy-Turgen_Observatory_at_an_altitude_of_2%2C750_m._Kazakhstan.webm/A_timelapse_of_the_Milky_Way%27s_movement_against_the_backdrop_of_the_Assy-Turgen_Observatory_at_an_altitude_of_2%2C750_m._Kazakhstan.webm.1080p.vp9.webm",
            "https://thumb.wikimedia.org/wikipedia/commons/thumb/0/0a/A_timelapse_of_the_Milky_Way%27s_movement_against_the_backdrop_of_the_Assy-Turgen_Observatory_at_an_altitude_of_2%2C750_m._Kazakhstan.webm/500px--A_timelapse_of_the_Milky_Way%27s_movement_against_the_backdrop_of_the_Assy-Turgen_Observatory_at_an_altitude_of_2%2C750_m._Kazakhstan.webm.jpg", "https://commons.wikimedia.org/wiki/File%3AA_timelapse_of_the_Milky_Way%27s_movement_against_the_backdrop_of_the_Assy-Turgen_Observatory_at_an_altitude_of_2%2C750_m._Kazakhstan.webm", "CC BY-SA 4.0", "Astrobond", 19, 9.1),
        LiveVideo("v_sunset", "🌅", "Sunset timelapse", "https://upload.wikimedia.org/wikipedia/commons/transcoded/e/e9/2020-04-01_timelapse-sunset-Belfort.webm/2020-04-01_timelapse-sunset-Belfort.webm.1080p.vp9.webm",
            "https://thumb.wikimedia.org/wikipedia/commons/thumb/e/e9/2020-04-01_timelapse-sunset-Belfort.webm/500px--2020-04-01_timelapse-sunset-Belfort.webm.jpg", "https://commons.wikimedia.org/wiki/File%3A2020-04-01_timelapse-sunset-Belfort.webm", "CC BY 4.0", "Thomas Bresson", 22, 4.2),
        LiveVideo("v_fractal", "🌀", "Fractal zoom", "https://upload.wikimedia.org/wikipedia/commons/transcoded/b/bd/Mandelbrot-Zoom_%27Seepferdchenbuchtzyklenkumulation%27_4K_UHD_60_FPS.webm/Mandelbrot-Zoom_%27Seepferdchenbuchtzyklenkumulation%27_4K_UHD_60_FPS.webm.1080p.vp9.webm",
            "https://thumb.wikimedia.org/wikipedia/commons/thumb/b/bd/Mandelbrot-Zoom_%27Seepferdchenbuchtzyklenkumulation%27_4K_UHD_60_FPS.webm/500px--Mandelbrot-Zoom_%27Seepferdchenbuchtzyklenkumulation%27_4K_UHD_60_FPS.webm.jpg", "https://commons.wikimedia.org/wiki/File%3AMandelbrot-Zoom_%27Seepferdchenbuchtzyklenkumulation%27_4K_UHD_60_FPS.webm", "CC BY-SA 4.0", "PantheraLeo1359531", 49, 22.3)
    )
    /** Commons asks for an identifying User-Agent (their policy); anonymous clients get HTTP 429/403. */
    const val USER_AGENT = "JarvisApp/1.37 (Android personal wallpaper; contact hello@tab.bot)"
    const val MAX_BYTES = 30L * 1024 * 1024
    private val OK_LICENCE = Regex("^(?:CC0|Public domain|CC BY(?:-SA)? [0-9.]+)$")
    fun licenceOk(l: String) = OK_LICENCE.matches(l.trim())
    fun of(id: String?) = ALL.firstOrNull { it.id == id }
    fun isVideo(id: String?) = id != null && id.startsWith("v_")
}

/** Downloaded-loop cache policy: keep at most [keep] clips / [maxBytes]; the clip that is the wallpaper right now is never removed. */
object LiveVideoCache {
    data class F(val name: String, val bytes: Long, val lastUsed: Long)
    fun toDelete(files: List<F>, inUse: String?, keep: Int = 4, maxBytes: Long = 80L * 1024 * 1024): List<String> {
        val sorted = files.sortedByDescending { it.lastUsed }
        val out = ArrayList<String>(); var total = 0L; var n = 0
        files.firstOrNull { it.name == inUse }?.let { total += it.bytes; n++ }   // the wallpaper playing now always stays and counts first
        for (f in sorted) {
            if (f.name == inUse) continue
            if (n >= keep || total + f.bytes > maxBytes) out.add(f.name) else { total += f.bytes; n++ }
        }
        return out
    }
    /** A cached file is usable only when complete (size matches the server's length when known, and not empty). */
    fun complete(bytesOnDisk: Long, expected: Long): Boolean = bytesOnDisk > 0 && (expected <= 0 || bytesOnDisk == expected)
}

// ------------------------------------------------------------------------------------------------ screen reading

/** "Jarvis screen par kya hai" & friends (Hinglish, Roman + Devanagari). */
object ScreenReadParser {
    enum class Kind { WHAT, READ }
    data class Ask(val kind: Kind, val question: String)
    private val DEV = listOf("स्क्रीन" to "screen", "पर" to "par", "पे" to "pe", "क्या" to "kya", "है" to "hai", "लिखा" to "likha", "पढ़ो" to "padho", "पढ़" to "padh",
        "पढो" to "padho", "ये" to "ye", "यह" to "yeh", "में" to "mein", "दिख" to "dikh", "रहा" to "raha", "बताओ" to "batao", "बता" to "bata", "मेरी" to "meri", "मेरे" to "mere")
    fun norm(t0: String): String {
        var t = " " + t0.lowercase(Locale.ROOT) + " "
        for ((d, r) in DEV) t = t.replace(d, " $r ")
        return t.replace(Regex("[^a-z0-9 ]"), " ").replace(Regex("\\s+"), " ").trim()
            .replace(Regex("^(?:(?:hey|ok|okay|arre|are|jarvis|jarvish|jervis|please|zara|jara|bhai|yaar|sir)\\s+)+"), "")
            .replace(Regex("(?:\\s+(?:jarvis|please|bhai|yaar|zara|jaldi))+$"), "")
    }
    private val SCREEN = "(?:screen|scren|screan|skrin|display|page)"
    private val ON = "(?:par|pe|pr|p|mein|me|main|ke upar|pa)"
    private val READ_RX = listOf(
        Regex("\\b$SCREEN (?:$ON )?(?:kya |jo )?(?:likha|likhha|likkha) (?:hai|he|h|hua hai|hua)\\b"),
        Regex("\\b$SCREEN (?:ko |ka text |ka )?(?:padh|padho|padhke|padh ke|padhkar|parh|parho|padh do|padhna|read|read karo|read kar|sunao|bolke sunao)\\b"),
        Regex("\\b(?:padh|padho|read|sunao) (?:meri |mera |ye |yeh |is )?$SCREEN\\b"),
        Regex("^(?:ye|yeh|is pe|ispe|isme|is mein|isme kya) (?:kya )?likha (?:hai|he|h)\\b"),
        Regex("\\bread (?:my |the |this )?screen\\b"),
        Regex("\\bwhat does (?:my |the |this )?screen say\\b")
    )
    private val WHAT_RX = listOf(
        Regex("\\b(?:meri |mere |mera |is |ye |yeh |iss )?$SCREEN $ON (?:abhi )?kya (?:hai|he|h|chal raha|chal rha|dikh raha|dikh rha|aa raha|khula)\\b"),
        Regex("\\b$SCREEN (?:mein|me|pe|par) kya kya (?:hai|he|h)\\b"),
        Regex("\\b$SCREEN (?:ka|ki) (?:matlab|meaning)\\b"),
        Regex("\\bkya dikh (?:raha|rha) (?:hai|he|h) $SCREEN\\b"),
        Regex("\\bkya (?:hai|he|h) $SCREEN $ON\\b"),
        Regex("\\b$SCREEN (?:dekh|dekho|dekhke|dekh ke|dekhkar) (?:ke |kar )?(?:batao|bata|bolo|samjhao)\\b"),
        Regex("^(?:ye|yeh|yah|ya|ee|yo) (?:kya|kia|kiya) (?:hai|he|h|cheez hai|chiz hai)(?: (?:batao|bata|bta|bolo|samjhao))?$"),
        Regex("^(?:ye|yeh) kya (?:dikh raha|chal raha|aa raha) (?:hai|he|h)$"),
        Regex("^(?:batao|bata) (?:ye|yeh) kya (?:hai|he|h)$"),
        Regex("\\bwhat(?: s| is) (?:on )?(?:my |the |this )screen\\b"),
        Regex("^what(?: s| is) this$"),
        Regex("\\b(?:describe|explain) (?:my |the |this )?screen\\b")
    )
    /** Things that mention the screen but are other commands (screenshot, lock, brightness, recording, timeout). */
    private val NOT = Regex("\\b(?:screenshot|screen shot|screen ?record|recording|lock|brightness|timeout|time out|rotate|rotation|split|wallpaper|share|cast|mirror|saver|off kar|on kar|band kar|photo mein|image mein|pic mein|tasveer)\\b")
    fun parse(raw: String): Ask? {
        val t = norm(raw)
        if (t.isBlank() || t.split(" ").size > 12) return null
        if (NOT.containsMatchIn(t)) return null
        if (READ_RX.any { it.containsMatchIn(t) }) return Ask(Kind.READ, raw.trim())
        if (WHAT_RX.any { it.containsMatchIn(t) }) return Ask(Kind.WHAT, raw.trim())
        return null
    }
}

/** One visible accessibility node, flattened (top/left = screen px). */
data class SNode(val text: String = "", val desc: String = "", val cls: String = "", val viewId: String = "", val top: Int = 0, val left: Int = 0,
                 val clickable: Boolean = false, val editable: Boolean = false, val password: Boolean = false, val heading: Boolean = false, val selected: Boolean = false)

/** Offline screen summary from the accessibility tree: which app, title, what is written, which buttons. Never reads password fields. */
object ScreenSummary {
    data class Result(val spoken: String, val card: String, val title: String, val lines: List<String>, val buttons: List<String>, val skippedPasswords: Int)
    private val NOISE = Regex("^(?:[0-9:]{1,5}(?: ?[ap]m)?|[0-9]{1,3}%|•|·|\\.|,|navigate up|more options|back|search|more|menu)$", RegexOption.IGNORE_CASE)
    private val SUB = Regex("^(?:online|typing…|typing\\.\\.\\.|recording audio…|last seen .{1,40}|click here for contact info|tap here for contact info)$", RegexOption.IGNORE_CASE)
    private fun clean(s: String) = s.replace(Regex("\\s+"), " ").trim()
    fun isButton(n: SNode) = n.clickable && !n.editable && (n.cls.endsWith("Button") || n.cls.endsWith("ImageView") || n.cls.endsWith("ImageButton") || clean(n.text.ifBlank { n.desc }).length <= 28)

    fun summarize(app: String, nodes: List<SNode>, statusBarPx: Int = 70, screenH: Int = 1600): Result {
        val vis = nodes.filter { it.top >= statusBarPx || it.top < 0 }.sortedWith(compareBy({ it.top / 12 }, { it.left }))
        var skipped = 0
        val lines = ArrayList<String>(); val buttons = ArrayList<String>(); val seen = HashSet<String>()
        var title = ""
        for (n in vis) {
            if (n.password) { skipped++; continue }
            val label = clean(n.text.ifBlank { n.desc })
            if (label.isBlank() || NOISE.matches(label)) continue
            val key = label.lowercase(Locale.ROOT)
            if (!seen.add(key)) continue
            if (n.editable) { lines.add("✏️ Type box: " + label.take(60)); continue }
            if (title.isNotBlank() && lines.isEmpty() && SUB.matches(label)) { title = "$title · ${label.take(30)}"; continue }   // "online" / "typing…" under a chat name
            if (title.isBlank() && (n.heading || n.viewId.contains("title", true) || n.viewId.contains("toolbar", true) || n.viewId.contains("conversation_contact_name")) ) { title = label.take(60); continue }
            if (isButton(n) && label.length <= 28) { if (buttons.size < 8) buttons.add(label) ; continue }
            if (lines.size < 14) lines.add(label.take(140))
        }
        if (title.isBlank()) { val top = lines.firstOrNull { it.length in 2..40 && !it.startsWith("✏️") }; if (top != null && vis.firstOrNull { clean(it.text.ifBlank { it.desc }) == top }?.top ?: 9999 < screenH / 5) { title = top; lines.remove(top) } }
        val appName = app.ifBlank { "Koi app" }
        val sb = StringBuilder("📱 $appName khula hai.")
        if (title.isNotBlank()) sb.append(" Upar: \"").append(title).append("\".")
        val spokenLines = lines.filterNot { it.startsWith("✏️") }.take(3).map { it.take(90) }
        if (spokenLines.isNotEmpty()) sb.append(" Screen pe likha hai: ").append(spokenLines.joinToString(". ") { "\"$it\"" }).append(".")
        else if (lines.isEmpty() && buttons.isEmpty()) sb.append(" Is screen pe padhne layak text nahi mila (shayad sirf photo/video hai).")
        if (buttons.isNotEmpty()) sb.append(" Buttons: ").append(buttons.take(4).joinToString(", ")).append(".")
        if (skipped > 0) sb.append(" Password wala box maine nahi padha.")
        val card = buildString {
            append("📱 ").append(appName)
            if (title.isNotBlank()) append("\n🔖 ").append(title)
            lines.take(10).forEach { append("\n• ").append(it) }
            if (buttons.isNotEmpty()) append("\n🔘 ").append(buttons.joinToString(" · "))
            if (skipped > 0) append("\n🔒 Password box chhod diya")
        }
        return Result(sb.toString(), card, title, lines, buttons, skipped)
    }
    /** OCR lines that the accessibility tree did not already have (text inside images, memes, videos). */
    fun ocrExtra(ocr: String, already: Collection<String>): List<String> {
        val have = already.joinToString(" ").lowercase(Locale.ROOT)
        return ocr.lines().map { clean(it) }.filter { it.length >= 3 && it.any { c -> c.isLetter() } }.filterNot { have.contains(it.lowercase(Locale.ROOT)) }.distinct().take(8)
    }
}

/** Orchestrates the three readers with honest fallbacks. Network / OCR are injected so the order and the fallbacks are tested. */
object ScreenReadEngine {
    enum class Source(val label: String) { GEMINI("Gemini vision"), OFFLINE("screen text (offline)"), OFFLINE_OCR("screen text + OCR (offline)"), BLOCKED("blocked (secure screen)"), NO_ACCESS("Screen Control off") }
    data class Input(val ask: ScreenReadParser.Ask, val app: String, val pkg: String, val nodes: List<SNode>, val secure: Boolean, val hasShot: Boolean,
                     val hasKey: Boolean, val online: Boolean, val accessOn: Boolean = true)
    data class Answer(val spoken: String, val card: String, val source: Source, val note: String = "")
    /** Thrown by the gemini seam: code 429 = quota, 401/403 = key. */
    class VisionError(val code: Int, msg: String) : Exception(msg)

    fun prompt(ask: ScreenReadParser.Ask, app: String, screenText: String): String {
        val focus = if (ask.kind == ScreenReadParser.Kind.READ) "Screen pe jo likha hai uska seedha, short summary padh ke batao (important lines pehle)."
            else "Batao screen pe kya hai: kaunsi app/page, kya dikh raha hai (cheezein, meme, product, photo), aur agar koi error ya message hai to simple mein samjhao ki iska matlab kya hai aur kya karna chahiye."
        return "User ne poocha: \"${ask.question.take(120)}\". Ye uski phone screen hai ($app). $focus 2-4 chhote sentences, Hinglish (Roman), markdown nahi. " +
            "Password, OTP ya card number kabhi mat bolo." + (if (screenText.isNotBlank()) "\nScreen ka text (accessibility se, madad ke liye):\n" + screenText.take(1500) else "")
    }

    fun answer(i: Input, ocr: (() -> String?)?, gemini: ((String) -> String)?): Answer {
        if (!i.accessOn) return Answer("Screen padhne ke liye Screen Control (accessibility) ON karna hoga. Settings khol raha hoon, Friday ko ON kar do.", "🔒 Screen Control OFF", Source.NO_ACCESS)
        if (i.secure) return Answer("Ye screen protected hai (bank, password ya private type ki). Android iski photo nahi lene deta, isliye maine ise nahi padha.",
            "🔒 ${i.app.ifBlank { "Ye app" }}: protected screen\nAndroid is screen ka screenshot block karta hai. Maine kuch nahi padha.", Source.BLOCKED)
        val local = ScreenSummary.summarize(i.app, i.nodes)
        var note = ""
        if (i.hasShot && gemini != null && i.hasKey && i.online) {
            try {
                val t = gemini(prompt(i.ask, i.app, (listOf(local.title) + local.lines + local.buttons).filter { it.isNotBlank() }.joinToString("\n"))).trim()
                if (t.isNotBlank()) return Answer(t, "📱 ${i.app}\n" + t, Source.GEMINI)
                note = "Gemini ne khali jawab diya"
            } catch (e: VisionError) {
                note = when (e.code) { 429 -> "Aaj ka free Gemini quota khatam"; 401, 403 -> "Gemini key kaam nahi kar rahi"; else -> "Gemini se jawab nahi aaya (${e.code})" }
            } catch (e: Exception) { note = "Internet/Gemini nahi mila" }
        } else note = when { !i.hasKey -> "Gemini key nahi hai"; !i.online -> "Internet nahi hai"; !i.hasShot -> "Screenshot nahi mila"; else -> "" }
        val ocrText = if (i.hasShot && ocr != null) try { ocr() } catch (_: Exception) { null } else null
        val extra = if (ocrText.isNullOrBlank()) emptyList() else ScreenSummary.ocrExtra(ocrText, local.lines + local.buttons + local.title)
        val src = if (extra.isNotEmpty()) Source.OFFLINE_OCR else Source.OFFLINE
        val spokenExtra = if (extra.isNotEmpty()) " Image/photo mein likha hai: " + extra.take(2).joinToString(". ") { "\"${it.take(80)}\"" } + "." else ""
        // spoken only when a Gemini try actually failed (quota / key / net); "no key" stays a quiet note on the card
        val tried = i.hasShot && gemini != null && i.hasKey && i.online
        val pre = if (tried && note.isNotBlank()) "($note, isliye offline padha.) " else ""
        val card = local.card + (if (extra.isNotEmpty()) "\n🖼️ Image mein: " + extra.joinToString(" · ") else "") + (if (note.isNotBlank()) "\nℹ️ $note → offline read" else "")
        return Answer(pre + local.spoken + spokenExtra, card, src, note)
    }
}
