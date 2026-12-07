package com.nishant.jarvis

import java.net.HttpURLConnection
import java.net.URL
import java.net.URLDecoder

/**
 * v1.47 — location links → JARVIS Earth.
 * geo: URIs, Google Maps links (maps.google.com / .co.in, google.com/maps, goo.gl/maps, maps.app.goo.gl) and shared text
 * ("Taj Mahal\nhttps://maps.app.goo.gl/…") become one [Target]: a pin, a search, a route, or a short link to resolve.
 * Pure parsing (tested) + a small redirect resolver (online only; offline → search the shared words).
 */
object EarthLink {
    sealed class Target {
        data class Pin(val lat: Double, val lon: Double, val label: String = "", val zoom: Int = 16) : Target()
        data class Search(val query: String) : Target()
        data class Route(val from: String, val to: String, val mode: String = "car") : Target()
        /** maps.app.goo.gl / goo.gl/maps — needs internet to follow the redirect. [words] = text shared beside it (fallback search). */
        data class Short(val url: String, val words: String = "") : Target()
    }

    private val SHORT_HOST = Regex("^(?:maps\\.app\\.goo\\.gl|goo\\.gl)$", RegexOption.IGNORE_CASE)
    private val COORD = Regex("^\\s*(-?\\d{1,2}(?:\\.\\d+)?)\\s*,\\s*\\+?(-?\\d{1,3}(?:\\.\\d+)?)\\s*(?:\\((.*)\\))?\\s*$")
    private val URL_IN = Regex("(?i)\\b(?:https?://[^\\s<>\"]+|geo:[^\\s<>\"]+)")

    private fun decQ(s: String): String = try { URLDecoder.decode(s, "UTF-8") } catch (_: Exception) { s.replace('+', ' ') }

    fun coords(s: String?): Triple<Double, Double, String>? {
        val m = COORD.find(s ?: return null) ?: return null
        val la = m.groupValues[1].toDoubleOrNull() ?: return null; val lo = m.groupValues[2].toDoubleOrNull() ?: return null
        if (la !in -90.0..90.0 || lo !in -180.0..180.0) return null
        return Triple(la, lo, m.groupValues.getOrElse(3) { "" }.trim())
    }

    private fun query(q: String?): Map<String, String> = (q ?: "").split('&').filter { '=' in it }
        .associate { it.substringBefore('=').lowercase() to decQ(it.substringAfter('=')) }

    fun isShortHost(host: String?, path: String) = host != null && SHORT_HOST.matches(host) && (host.equals("maps.app.goo.gl", true) || path.startsWith("/maps"))
    fun isMapsHost(host: String?, path: String): Boolean {
        val h = (host ?: return false).lowercase()
        if (isShortHost(h, path)) return true
        if (Regex("^maps\\.google\\.[a-z.]+$").matches(h)) return true
        return Regex("^(?:www\\.)?google\\.[a-z.]+$").matches(h) && (path == "/maps" || path.startsWith("/maps/") || path.startsWith("/maps?"))
    }

    /** Is this string a location link JARVIS Earth can open? */
    fun isMapLink(s: String?): Boolean = s != null && parse(s) != null

    /** One URI → Target, or null if it is not a location link. */
    fun parse(raw: String): Target? {
        var s = raw.trim().trimEnd('.', ',', ']', '!', '?')
        while (s.endsWith(")") && s.count { it == ')' } > s.count { it == '(' }) s = s.dropLast(1)   // "(see geo:1,2)" → drop only an unbalanced ')'
        if (s.startsWith("geo:", true)) return parseGeo(s.substring(4))
        val m = Regex("(?i)^https?://([^/?#]+)([^?#]*)(?:\\?([^#]*))?").find(s) ?: return null
        val host = m.groupValues[1].substringAfter('@').substringBefore(':').lowercase()
        val path = m.groupValues[2]; val qs = query(m.groupValues[3])
        if (host.startsWith("consent.google.")) return qs["continue"]?.let { parse(it) }
        if (!isMapsHost(host, path)) return null
        if (isShortHost(host, path)) return if (path.trim('/').substringAfter("maps").trim('/').isNotEmpty()) Target.Short(s) else null
        return parseGoogle(path, qs)
    }

    private fun parseGeo(body: String): Target? {
        val c = body.substringBefore('?').substringBefore(';')
        val qs = query(body.substringAfter('?', ""))
        val z = qs["z"]?.toIntOrNull()?.coerceIn(2, 20) ?: 16
        val q = qs["q"]?.trim().orEmpty()
        val p = coords(c)
        val qc = coords(q)
        if (qc != null) return Target.Pin(qc.first, qc.second, qc.third, z)
        val zero = p == null || (p.first == 0.0 && p.second == 0.0)
        return when {
            q.isNotEmpty() && zero -> Target.Search(q)
            q.isNotEmpty() -> Target.Pin(p!!.first, p.second, q, z)
            !zero -> Target.Pin(p!!.first, p.second, "", z)
            else -> null
        }
    }

    private fun parseGoogle(path: String, qs: Map<String, String>): Target? {
        val segs = path.split('/').filter { it.isNotEmpty() }.map { decQ(it) }
        val at = Regex("@(-?\\d+\\.\\d+),(-?\\d+\\.\\d+)(?:,(\\d+(?:\\.\\d+)?)z)?").find(path)
        val d34 = Regex("!3d(-?\\d+\\.\\d+)!4d(-?\\d+\\.\\d+)").findAll(path).lastOrNull()
        val zoom = at?.groupValues?.getOrNull(3)?.toDoubleOrNull()?.toInt()?.coerceIn(2, 20) ?: 16
        val i = segs.indexOf("maps")
        val kind = segs.getOrNull(i + 1).orEmpty()
        val mode = when (qs["travelmode"] ?: qs["dirflg"]) { "walking", "w" -> "foot"; "bicycling", "b" -> "bike"; else -> "car" }
        // directions
        if (kind == "dir" || qs.containsKey("destination") || qs.containsKey("daddr")) {
            val parts = if (kind == "dir") segs.drop(i + 2).filter { !it.startsWith("@") && !it.startsWith("data=") && !it.startsWith("am=") } else emptyList()
            val to = qs["destination"] ?: qs["daddr"] ?: parts.lastOrNull().orEmpty()
            val from = qs["origin"] ?: qs["saddr"] ?: (if (parts.size >= 2) parts[parts.size - 2] else "")
            if (to.isNotBlank()) return Target.Route(if (from.equals("My Location", true)) "" else from, to, mode)
        }
        val name = if (kind == "place" || kind == "search") segs.getOrNull(i + 2)?.takeIf { !it.startsWith("@") && !it.startsWith("data=") }.orEmpty() else ""
        if (d34 != null) return Target.Pin(d34.groupValues[1].toDouble(), d34.groupValues[2].toDouble(), name, zoom)
        val q = qs["q"] ?: qs["query"] ?: qs["ll"] ?: qs["center"] ?: qs["sll"]
        coords(q)?.let { return Target.Pin(it.first, it.second, it.third.ifEmpty { name }, zoom) }
        coords(name)?.let { return Target.Pin(it.first, it.second, "", zoom) }
        if (name.isNotBlank() && kind == "place") return Target.Search(name)
        if (at != null && name.isBlank()) return Target.Pin(at.groupValues[1].toDouble(), at.groupValues[2].toDouble(), qs["q"].orEmpty(), zoom)
        if (!q.isNullOrBlank()) return Target.Search(q)
        if (name.isNotBlank()) return Target.Search(name)
        if (at != null) return Target.Pin(at.groupValues[1].toDouble(), at.groupValues[2].toDouble(), "", zoom)
        return null
    }

    /** Shared text (share sheet) → Target. A link wins; else plain coordinates; else short words = a place search. */
    fun fromShared(text: String?): Target? {
        val t = text?.trim().orEmpty(); if (t.isEmpty()) return null
        for (m in URL_IN.findAll(t)) {
            val tg = parse(m.value) ?: continue
            val words = t.replace(m.value, " ").replace(Regex("\\s+"), " ").trim()
            return if (tg is Target.Short) tg.copy(words = words) else tg
        }
        coords(t)?.let { return Target.Pin(it.first, it.second, it.third) }
        if (URL_IN.containsMatchIn(t)) return null
        return if (t.length <= 120) Target.Search(t.replace(Regex("\\s+"), " ")) else null
    }

    /** After a short link fails to resolve (offline / blocked): search the shared words, else nothing to search. */
    fun offlineFallback(s: Target.Short): Target? = s.words.takeIf { it.isNotBlank() }?.let { Target.Search(it.lines().first().take(120)) }

    const val UA = "Friday-Android/1.47 (personal assistant app; com.nishant.jarvis)"

    /** Location header of one hop (no auto-follow). Swappable in tests. Note: a desktop/mobile browser UA gets an intent:// answer; this UA gets the https maps URL. */
    val realLocationOf: (String) -> String? = { u ->
        var c: HttpURLConnection? = null
        try {
            c = (URL(u).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = false; connectTimeout = 6000; readTimeout = 6000; requestMethod = "GET"
                setRequestProperty("User-Agent", UA)
            }
            if (c.responseCode in 300..399) c.getHeaderField("Location") else null
        } catch (_: Exception) { null } finally { try { c?.disconnect() } catch (_: Exception) {} }
    }
    @JvmStatic var locationOf: (String) -> String? = realLocationOf

    /** Follow up to 5 redirects until the URL parses into something that is not a short link. null = could not resolve. */
    fun resolve(s: Target.Short): Target? {
        var u = s.url
        repeat(5) {
            val next = locationOf(u) ?: return null
            val abs = if (next.startsWith("/")) Regex("^(https?://[^/]+)").find(u)?.value.orEmpty() + next else next
            val t = parse(abs)
            if (t != null && t !is Target.Short) return t
            if (t == null && !abs.startsWith("http")) return null
            u = abs
        }
        return null
    }

    /** Short Hinglish line for the toast/voice. */
    fun said(t: Target): String = when (t) {
        is Target.Pin -> "📍 " + (t.label.ifBlank { "%.5f, %.5f".format(java.util.Locale.US, t.lat, t.lon) })
        is Target.Search -> "🔍 \"${t.query}\" dhoondh raha hu"
        is Target.Route -> "🧭 Rasta: " + (t.from.ifBlank { "meri location" }) + " → " + t.to
        is Target.Short -> "🔗 Chhota link khol raha hu…"
    }
}
