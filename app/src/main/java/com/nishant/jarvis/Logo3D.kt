package com.nishant.jarvis

import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * v1.11 3D: logos, icons and emoji as accurate 3D models. The shape is a real vector (Simple Icons, CC0; Twemoji, CC-BY 4.0)
 * or, when no icon exists, an SVG written by the AI. The viewer extrudes it (SVGLoader + ExtrudeGeometry) with bevel and colours.
 */
object Logo3D {
    const val SIMPLE_ICONS = "https://cdn.jsdelivr.net/npm/simple-icons@16/icons/"
    const val SIMPLE_ICONS_DATA = "https://cdn.jsdelivr.net/npm/simple-icons@16/data/simple-icons.json"
    const val TWEMOJI = "https://cdn.jsdelivr.net/gh/jdecked/twemoji@latest/assets/svg/"

    /** How a brand is dressed: tile shape, tile colour/gradient, glyph colour and size, extra layers. */
    data class Style(val tile: String = "rounded", val tileColor: String? = null, val gradient: List<String>? = null, val glyph: String = "#ffffff",
                     val glyphScale: Double = 0.66, val extra: List<Pair<String, String>> = emptyList(), val label: String? = null)

    private val INSTA = listOf("#feda75", "#fa7e1e", "#d62976", "#962fbf", "#4f5bd5")
    val BRANDS: Map<String, Pair<String, Style>> = linkedMapOf(
        // slug to (brand hex, style)
        "whatsapp" to ("#25d366" to Style("rounded", "#25d366", glyphScale = 0.7)),
        "youtube" to ("#ff0000" to Style("none", glyph = "#ff0000", extra = listOf("#ffffff" to "M9.545 15.568V8.432L15.818 12l-6.273 3.568z"))),
        "instagram" to ("#ff0069" to Style("rounded", gradient = INSTA, glyphScale = 0.66)),
        "facebook" to ("#0866ff" to Style("none", glyph = "#0866ff", extra = listOf("#ffffff" to "M15.84 7.5h-2.4c-.94 0-1.14.39-1.14 1.37v2.13h3.54l-.45 3.6H12.3V24h-3.8v-9.4H5.5V11h3v-2.9c0-3.06 1.47-4.7 4.6-4.7h2.74z"))),
        "telegram" to ("#26a5e4" to Style("circle", "#26a5e4", glyphScale = 1.0, glyph = "#ffffff")),
        "x" to ("#000000" to Style("rounded", "#000000")), "twitter" to ("#1d9bf0" to Style("rounded", "#1d9bf0")),
        "snapchat" to ("#fffc00" to Style("rounded", "#fffc00", glyph = "#ffffff")),
        "spotify" to ("#1ed760" to Style("none", glyph = "#1ed760")),
        "apple" to ("#000000" to Style("none", glyph = "#a2aaad")), "android" to ("#34a853" to Style("none", glyph = "#3ddc84")),
        "google" to ("#4285f4" to Style("none", glyph = "#4285f4")), "github" to ("#181717" to Style("none", glyph = "#181717")),
        "netflix" to ("#e50914" to Style("rounded", "#000000", glyph = "#e50914")), "discord" to ("#5865f2" to Style("rounded", "#5865f2")),
        "tiktok" to ("#000000" to Style("rounded", "#000000")), "linkedin" to ("#0a66c2" to Style("rounded", "#0a66c2")),
        "gmail" to ("#ea4335" to Style("rounded", "#ffffff", glyph = "#ea4335")), "chrome" to ("#4285f4" to Style("none", glyph = "#4285f4")),
        "nike" to ("#111111" to Style("none", glyph = "#111111")), "adidas" to ("#000000" to Style("none", glyph = "#000000")),
        "mcdonalds" to ("#fbc817" to Style("none", glyph = "#ffc72c")), "pepsi" to ("#2152a3" to Style("none", glyph = "#2152a3")),
        "bmw" to ("#0066b1" to Style("none", glyph = "#0066b1")), "tesla" to ("#cc0000" to Style("none", glyph = "#cc0000")),
        "python" to ("#3776ab" to Style("none", glyph = "#3776ab")), "javascript" to ("#f7df1e" to Style("rounded", "#f7df1e", glyph = "#000000")),
        "react" to ("#61dafb" to Style("none", glyph = "#61dafb")), "playstation" to ("#0070d1" to Style("none", glyph = "#0070d1")),
        "paytm" to ("#20336b" to Style("none", glyph = "#00baf2")), "phonepe" to ("#5f259f" to Style("rounded", "#5f259f")), "googlepay" to ("#4285f4" to Style("none", glyph = "#4285f4")),
        "flipkart" to ("#2874f0" to Style("rounded", "#2874f0", glyph = "#ffe500")), "amazon" to ("#ff9900" to Style("none", glyph = "#ff9900")),
        "zomato" to ("#e23744" to Style("rounded", "#e23744")), "swiggy" to ("#fc8019" to Style("none", glyph = "#fc8019")))

    private val ALIASES = mapOf("insta" to "instagram", "ig" to "instagram", "yt" to "youtube", "wa" to "whatsapp", "whats app" to "whatsapp", "fb" to "facebook",
        "twitter x" to "x", "gpay" to "googlepay", "google pay" to "googlepay", "you tube" to "youtube", "phone pe" to "phonepe", "mc donalds" to "mcdonalds", "mcdonald's" to "mcdonalds")

    private val EMOJI_WORDS = linkedMapOf("thumbs up" to "1f44d", "heart" to "2764", "dil" to "2764", "laughing" to "1f602", "laugh" to "1f602", "heart eyes" to "1f60d",
        "smile" to "1f600", "smiley" to "1f600", "happy" to "1f600", "fire" to "1f525", "aag" to "1f525", "star" to "2b50", "100" to "1f4af", "cool" to "1f60e",
        "sunglasses" to "1f60e", "cry" to "1f622", "sad" to "1f622", "party" to "1f973", "pray" to "1f64f", "namaste" to "1f64f", "ok hand" to "1f44c", "rocket" to "1f680",
        "angry" to "1f620", "wink" to "1f609", "kiss" to "1f618", "thinking" to "1f914", "skull" to "1f480", "ghost" to "1f47b", "poop" to "1f4a9", "crown" to "1f451", "trophy" to "1f3c6")

    sealed class Kind { data class Brand(val slug: String, val name: String) : Kind(); data class Emoji(val code: String) : Kind(); data class Generic(val subject: String) : Kind() }

    private val LOGO_WORDS = Regex("(?i)\\b(logo|logos|icon|icons|symbol|emblem|badge|brand|emoji|emojis|sticker|sign)\\b")

    /** Decides whether a 3D request is a logo/icon/emoji, and which. Null = a normal object. */
    fun detect(prompt: String): Kind? {
        val p = prompt.trim()
        emojiCode(p)?.let { return Kind.Emoji(it) }
        val low = " " + p.lowercase().replace(Regex("[^a-z0-9.+&' ]+"), " ").replace(Regex("\\s+"), " ") + " "
        val isLogo = LOGO_WORDS.containsMatchIn(p)
        if (Regex("(?i)\\bemoji\\b").containsMatchIn(p)) {
            EMOJI_WORDS.entries.firstOrNull { low.contains(" ${it.key} ") }?.let { return Kind.Emoji(it.value) }
        }
        ALIASES.entries.firstOrNull { low.contains(" ${it.key} ") }?.let { return Kind.Brand(it.value, it.key) }
        BRANDS.keys.filter { it.length > 1 }.firstOrNull { low.contains(" $it ") || (it.length >= 5 && low.contains(it)) }?.let { if (isLogo || it.length >= 5) return Kind.Brand(it, it) }
        if (isLogo) {
            val subject = low.replace(Regex("\\b(ka|ki|ke|ek|banao|bana|do|dena|3d|model|the|a|an|of|logo|icon|symbol|emblem|badge|brand|sign)\\b"), " ").trim().replace(Regex("\\s+"), " ")
            return if (subject.isBlank()) null else Kind.Generic(subject)
        }
        return null
    }

    /** Simple Icons slug rules: lowercase, + -> plus, . -> dot, & -> and, drop everything else. */
    fun slug(name: String) = name.lowercase().replace("+", "plus").replace(".", "dot").replace("&", "and").replace(Regex("[^a-z0-9]"), "")

    /** First emoji in the text -> Twemoji file code ("1f600", "1f44d-1f3fd"); FE0F dropped as Twemoji names files. */
    fun emojiCode(t: String): String? {
        val cps = ArrayList<Int>(); var i = 0; var started = false
        while (i < t.length) { val cp = t.codePointAt(i); val n = Character.charCount(cp)
            val isEmoji = cp >= 0x1F000 || cp in 0x2600..0x27BF || cp in 0x2B00..0x2BFF || cp == 0x2764
            if (isEmoji || (started && (cp == 0x200D || cp == 0xFE0F || cp in 0x1F3FB..0x1F3FF))) { started = true; if (cp != 0xFE0F) cps.add(cp) } else if (started) break
            i += n }
        return if (cps.isEmpty()) null else cps.joinToString("-") { Integer.toHexString(it) }
    }

    /** Builds the jarvis-logo-1 spec the viewer extrudes. [svg] is the downloaded icon. */
    fun brandSpec(slug: String, title: String, svg: String, hex: String?): JSONObject {
        val (bh, st) = BRANDS[slug] ?: ((hex ?: "#333333") to Style("rounded", hex ?: "#333333", glyph = if (isLight(hex ?: "#333333")) "#111111" else "#ffffff"))
        val tile = JSONObject().put("shape", st.tile).put("glyph", st.glyphScale).put("depth", 0.16).put("label", "Base")
        st.tileColor?.let { tile.put("color", it) }; st.gradient?.let { tile.put("gradient", JSONArray(it)) }
        val layers = JSONArray().put(JSONObject().put("name", "symbol").put("label", "Logo symbol").put("svg", svg).put("color", st.glyph).put("depth", if (st.tile == "none") 0.14 else 0.07))
        st.extra.forEachIndexed { i, (c, d) -> layers.put(JSONObject().put("name", "detail_${i + 1}").put("label", "Logo detail").put("color", c).put("depth", 0.07)
            .put("svg", "<svg xmlns=\"http://www.w3.org/2000/svg\" viewBox=\"0 0 24 24\"><path d=\"$d\"/></svg>").put("stack", 0)) }
        if (st.tile == "none") return JSONObject().put("format", "jarvis-logo-1").put("name", title).put("brand", slug).put("tile", JSONObject().put("shape", "none")).put("layers", layers).put("color", bh)
        return JSONObject().put("format", "jarvis-logo-1").put("name", title).put("brand", slug).put("tile", tile).put("layers", layers).put("color", bh)
    }

    /** Twemoji: every path keeps its own colour; later paths are stacked slightly higher so details sit on top. */
    fun emojiSpec(code: String, title: String, svg: String): JSONObject = JSONObject().put("format", "jarvis-logo-1").put("name", title).put("emoji", code)
        .put("tile", JSONObject().put("shape", "none"))
        .put("layers", JSONArray().put(JSONObject().put("name", "emoji").put("label", "Emoji").put("svg", svg).put("depth", 0.05).put("stack", 0.012)))

    fun isLight(hex: String): Boolean { val c = Spec3D.normColor(hex).removePrefix("#").toInt(16); val r = c shr 16 and 255; val g = c shr 8 and 255; val b = c and 255
        return 0.299 * r + 0.587 * g + 0.114 * b > 170 }

    /** Basic safety + sanity for an SVG from the network or the AI: must have a path/shape, no scripts, bounded size. */
    fun cleanSvg(svg: String): String? {
        var s = svg.trim()
        Regex("```(?:svg|xml)?\\s*([\\s\\S]*?)```", RegexOption.IGNORE_CASE).find(s)?.let { s = it.groupValues[1].trim() }
        val a = s.indexOf("<svg"); val b = s.lastIndexOf("</svg>")
        if (a < 0 || b < a) return null
        s = s.substring(a, b + 6)
        if (s.length > 400_000) return null
        if (Regex("(?i)<script|javascript:|onload=|<foreignObject").containsMatchIn(s)) return null
        if (!Regex("(?i)<(path|circle|rect|ellipse|polygon)\\b").containsMatchIn(s)) return null
        return s
    }

    // ------------------------------------------------------------------ network (blocking; call off the UI thread)
    private fun get(url: String, timeoutMs: Int = 20_000): String? = try {
        val c = java.net.URL(url).openConnection() as java.net.HttpURLConnection
        c.connectTimeout = 12_000; c.readTimeout = timeoutMs; c.setRequestProperty("User-Agent", "Karen-Android/1.11")
        if (c.responseCode in 200..299) c.inputStream.bufferedReader().use { it.readText() } else null
    } catch (_: Exception) { null }

    private fun hexFor(slug: String, cacheDir: File?): String? {
        BRANDS[slug]?.let { return it.first }
        val f = cacheDir?.let { File(it, "simple-icons.json") }
        val txt = (if (f != null && f.exists() && f.length() > 1000) f.readText() else get(SIMPLE_ICONS_DATA, 40_000)?.also { t -> f?.writeText(t) }) ?: return null
        return try { val arr = JSONArray(txt); (0 until arr.length()).map { arr.getJSONObject(it) }.firstOrNull { it.optString("slug").ifBlank { slug(it.optString("title")) } == slug }?.optString("hex")?.let { "#$it" } } catch (_: Exception) { null }
    }

    /** Resolves a logo/emoji request to a spec, or null when no vector could be found (caller then asks the AI for an SVG). */
    fun resolve(kind: Kind, title: String, cacheDir: File?, progress: (String) -> Unit): JSONObject? = when (kind) {
        is Kind.Emoji -> { progress("Emoji ka vector la raha hoon…"); (get(TWEMOJI + kind.code + ".svg") ?: get(TWEMOJI + kind.code.split("-").first() + ".svg"))?.let { cleanSvg(it) }?.let { emojiSpec(kind.code, title, it) } }
        is Kind.Brand -> { progress("${kind.name.replaceFirstChar { it.uppercase() }} ka asli logo shape la raha hoon…")
            get(SIMPLE_ICONS + kind.slug + ".svg")?.let { cleanSvg(it) }?.let { brandSpec(kind.slug, title, it, hexFor(kind.slug, cacheDir)) } }
        is Kind.Generic -> { val sl = slug(kind.subject)
            get(SIMPLE_ICONS + sl + ".svg")?.let { cleanSvg(it) }?.let { brandSpec(sl, title, it, hexFor(sl, cacheDir)) } }
    }

    const val SVG_SYS = "You draw clean flat vector logos and icons. Reply with ONE complete SVG only (no prose): viewBox=\"0 0 100 100\", only <path>, <circle>, <rect>, <ellipse>, <polygon> elements, each with a solid fill colour (hex). No text elements, no gradients, no strokes, no scripts. Draw the object/logo as accurately as you can, with its real colours, using at most 12 shapes; the first shapes are the big background shapes, details come last."

    /** AI fallback: Gemini (his key) first, then the free text model. */
    fun aiSvg(subject: String): String? {
        val user = "Logo/icon to draw: $subject"
        if (Prefs.apiKey.isNotBlank()) try { cleanSvg(com.nishant.jarvis.os.KarenAi.raw("logo3d", SVG_SYS, user, Gemini.CODE_MODELS, 4000, 0.4, "low"))?.let { return it } } catch (_: Exception) {}
        return try {
            val body = JSONObject().put("model", "openai").put("max_tokens", 1800).put("messages", JSONArray()
                .put(JSONObject().put("role", "system").put("content", SVG_SYS)).put(JSONObject().put("role", "user").put("content", user)))
            val resp = JSONObject(Net.postJson("https://text.pollinations.ai/openai", body, timeoutMs = 120_000))
            cleanSvg(resp.getJSONArray("choices").getJSONObject(0).getJSONObject("message").optString("content"))
        } catch (_: Exception) { null }
    }

    fun aiSpec(title: String, svg: String): JSONObject = JSONObject().put("format", "jarvis-logo-1").put("name", title).put("tile", JSONObject().put("shape", "none"))
        .put("layers", JSONArray().put(JSONObject().put("name", "logo").put("label", "Logo").put("svg", svg).put("depth", 0.06).put("stack", 0.015)))
}
