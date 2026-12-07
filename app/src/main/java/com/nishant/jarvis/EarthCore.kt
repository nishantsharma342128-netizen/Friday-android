package com.nishant.jarvis

import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.atan
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.tan

/**
 * v1.47 🌏 JARVIS Earth — pure parts (no Android, unit-tested in EarthTest):
 * place search parsing (Photon / Nominatim), routes (OSRM / FOSSGIS), layer + style config, day/night terminator,
 * ISS ground track via the v1.29 SGP4, Hinglish voice intents, and the JS calls the map page understands.
 * All sources are free + keyless; their usage rules are in EarthPolicy.
 */
data class EPlace(val name: String, val sub: String, val lat: Double, val lon: Double, val type: String = "", val src: String = "") {
    fun json(): JSONObject = JSONObject().put("name", name).put("sub", sub).put("lat", lat).put("lon", lon).put("type", type).put("src", src)
    companion object {
        fun fromJson(o: JSONObject?): EPlace? = o?.let { try { EPlace(it.optString("name"), it.optString("sub"), it.getDouble("lat"), it.getDouble("lon"), it.optString("type"), it.optString("src")) } catch (_: Exception) { null } }
    }
}
data class EStep(val type: String, val name: String, val distM: Double)
data class ERoute(val mode: String, val distanceM: Double, val durationS: Double, val coords: List<DoubleArray>, val steps: List<EStep>, val src: String = "")

/** Usage rules of every free service we call (checked Oct 31 2026) — the UI help + MERGE.md quote these. */
object EarthPolicy {
    const val UA = "Friday-Android/1.47 (personal assistant app; com.nishant.jarvis)"
    /** Nominatim: absolute max 1 req/s, identifying UA, cache results, NO search-as-you-type. OSRM demo + FOSSGIS: ≤1 req/s, non-commercial, valid UA. */
    const val MIN_GAP_MS = 1100L
    /** RainViewer (2026): free for personal use, past 2 h only, max zoom 7, Universal Blue (scheme 2) only, 100 req/IP/min, attribution required. */
    const val RAIN_MAX_ZOOM = 7
    /** OpenFreeMap offline rule (for a later "save my city"): ≤3,000 tiles or 50 MB per download, ≤4 parallel requests. */
    const val OFM_MAX_TILES = 3000
    val ATTRIBUTION = listOf(
        "OpenFreeMap © OpenMapTiles · © OpenStreetMap contributors",
        "Sentinel-2 cloudless by EOX (CC BY-NC-SA 4.0 — non-commercial, personal use only)",
        "Terrain: AWS Terrain Tiles (Mapzen terrarium)", "NASA GIBS VIIRS Black Marble",
        "Weather data by RainViewer", "Search: Photon (komoot) · Nominatim (OSM)", "Routes: OSRM demo · FOSSGIS routing.openstreetmap.de")
    val LIMITS = listOf(
        "Satellite photo shehar/mohalla tak saaf (10 m), ghar-ghar jitna nahi",
        "Live traffic free mein nahi milta — rasta ka time bina traffic ka hai",
        "3D buildings OpenStreetMap se: bade shehar mein zyada, chhote town mein kam",
        "Baarish radar sirf pichle 2 ghante, zoom 7 tak; India ke kuch hisson mein radar data kam",
        "Map ke borders OpenStreetMap ke hain, sarkari naksha nahi")
    /** Tiles needed for one city box z..z (for the offline cap). */
    fun tileCount(south: Double, west: Double, north: Double, east: Double, zMin: Int, zMax: Int): Int {
        var n = 0
        for (z in zMin..zMax) { val a = EarthTiles.xy(north, west, z); val b = EarthTiles.xy(south, east, z); n += (abs(b.first - a.first) + 1) * (abs(b.second - a.second) + 1) }
        return n
    }
}

object EarthTiles {
    fun xy(lat: Double, lon: Double, z: Int): Pair<Int, Int> {
        val n = 1 shl z; val x = floor((lon + 180) / 360 * n).toInt()
        val r = Math.toRadians(lat.coerceIn(-85.0511, 85.0511)); val y = floor((1 - kotlin.math.ln(tan(r) + 1 / cos(r)) / PI) / 2 * n).toInt()
        return x.coerceIn(0, n - 1) to y.coerceIn(0, n - 1)
    }
}

// ===================================================================== search
object EarthSearch {
    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")
    /** Photon: fair use, typo-tolerant, location bias (lat/lon) → "station" finds the nearest one. */
    fun photonUrl(q0: String, lat: Double? = null, lon: Double? = null, limit: Int = 6): String { val q = expand(q0)
        return "https://photon.komoot.io/api/?limit=$limit&q=${enc(q)}" + (if (lat != null && lon != null) "&lat=${"%.3f".format(Locale.ENGLISH, lat)}&lon=${"%.3f".format(Locale.ENGLISH, lon)}" +
            (if (generic(q)) "&zoom=12&location_bias_scale=0.1" else "") else "") }
    /** Generic POI words ("station", "hospital", "petrol pump") → strong bias to his area (checked live: "railway station" near Roorkee → Roorkee Railway Station first). */
    private val GENERIC = Regex("^(?:(?:railway|bus|metro) )?(?:station|stand|adda|hospital|aspatal|airport|petrol pump|bank|atm|school|college|mandir|temple|masjid|gurudwara|church|market|bazaar|bazar|mall|park|police station|thana|post office|chowk|hotel|dhaba|restaurant|cinema|pharmacy|medical store|chemist)(?: (?:wala|wali))?$")
    fun generic(q: String) = GENERIC.matches(q.trim().lowercase(Locale.ROOT))
    /** Hinglish → OSM words. */
    fun expand(q: String): String { val t = q.trim().lowercase(Locale.ROOT)
        return when (t) { "station" -> "railway station"; "bus adda", "bus stand" -> "bus station"; "aspatal" -> "hospital"; "thana" -> "police station"; "mandir" -> "temple"; "masjid" -> "mosque"; "dawai ki dukaan", "medical store", "chemist" -> "pharmacy"; else -> q.trim() } }
    /** Nominatim: only on an explicit search (never per keystroke), 1 req/s, cached. */
    fun nominatimUrl(q: String, limit: Int = 5, lat: Double? = null, lon: Double? = null): String =
        "https://nominatim.openstreetmap.org/search?format=jsonv2&limit=$limit&accept-language=en&q=${enc(q)}" +
            (if (lat != null && lon != null) "&viewbox=${"%.2f,%.2f,%.2f,%.2f".format(Locale.ENGLISH, lon - 1, lat + 1, lon + 1, lat - 1)}" else "")

    fun parsePhoton(json: String?): List<EPlace> = try {
        val fs = JSONObject(json ?: "").optJSONArray("features") ?: JSONArray()
        (0 until fs.length()).mapNotNull { i ->
            val f = fs.getJSONObject(i); val p = f.optJSONObject("properties") ?: JSONObject(); val c = f.optJSONObject("geometry")?.optJSONArray("coordinates") ?: return@mapNotNull null
            val name = p.optString("name").ifBlank { p.optString("street") }.ifBlank { p.optString("city") }.ifBlank { return@mapNotNull null }
            val street = p.optString("street").takeIf { it.isNotBlank() }?.let { s -> p.optString("housenumber").takeIf { it.isNotBlank() }?.let { "$it $s" } ?: s }
            val sub = listOf(street, p.optString("district"), p.optString("city"), p.optString("state"), p.optString("country")).filterNotNull().filter { it.isNotBlank() && it != name }.distinct().joinToString(", ")
            EPlace(name, sub, c.getDouble(1), c.getDouble(0), p.optString("type").ifBlank { p.optString("osm_value") }, "photon")
        }
    } catch (_: Exception) { emptyList() }

    fun parseNominatim(json: String?): List<EPlace> = try {
        val a = JSONArray(json ?: "")
        (0 until a.length()).mapNotNull { i ->
            val o = a.getJSONObject(i); val dn = o.optString("display_name")
            val name = o.optString("name").ifBlank { dn.substringBefore(",") }.ifBlank { return@mapNotNull null }
            EPlace(name, dn.split(",").map { it.trim() }.filter { it != name }.take(4).joinToString(", "), o.getString("lat").toDouble(), o.getString("lon").toDouble(), o.optString("addresstype").ifBlank { o.optString("type") }, "nominatim")
        }
    } catch (_: Exception) { emptyList() }

    /** Photon first; if it fails or finds nothing → Nominatim (rate-limited by EarthNet). */
    fun find(q: String, lat: Double?, lon: Double?, http: (String) -> String?): List<EPlace> {
        val p = parsePhoton(http(photonUrl(q, lat, lon)))
        if (p.isNotEmpty()) return rank(p, q)
        return parseNominatim(http(nominatimUrl(q, 5, lat, lon)))
    }
    /** Exact-name hits first (Photon sometimes ranks a shop called "Taj Mahal Hotel" above the monument when biased by location). */
    fun rank(list: List<EPlace>, q: String): List<EPlace> { val n = q.trim().lowercase(Locale.ROOT)
        return list.withIndex().sortedBy { (i, p) -> (if (p.name.lowercase(Locale.ROOT) == n) 0 else 100) + i }.map { it.value } }

    /** Default zoom for a hit (country → state → city → street). */
    fun zoomFor(p: EPlace): Double = when {
        Regex("country").containsMatchIn(p.type) -> 4.2; Regex("state").containsMatchIn(p.type) -> 6.0
        Regex("city|county|district").containsMatchIn(p.type) -> 11.5; Regex("town|locality|suburb|village").containsMatchIn(p.type) -> 13.0
        else -> 16.2
    }
}

// ===================================================================== routes
object EarthRoute {
    val MODES = listOf("car", "bike", "foot")
    /** car: OSRM demo (alt = FOSSGIS car); bike/foot: FOSSGIS. All ≤1 req/s, non-commercial. */
    fun url(mode: String, a: EPlace, b: EPlace, alt: Boolean = false): String {
        val pts = "%.5f,%.5f;%.5f,%.5f".format(Locale.ENGLISH, a.lon, a.lat, b.lon, b.lat)
        val base = when {
            mode == "car" && !alt -> "https://router.project-osrm.org/route/v1/driving/"
            mode == "car" -> "https://routing.openstreetmap.de/routed-car/route/v1/driving/"
            else -> "https://routing.openstreetmap.de/routed-${if (mode == "bike") "bike" else "foot"}/route/v1/driving/"
        }
        return "$base$pts?overview=full&geometries=geojson&steps=true"
    }
    fun parseOsrm(json: String?, mode: String, src: String = "osrm"): ERoute? = try {
        val o = JSONObject(json ?: "")
        if (o.optString("code") != "Ok") null else {
            val r = o.getJSONArray("routes").getJSONObject(0)
            val c = r.getJSONObject("geometry").getJSONArray("coordinates")
            val coords = (0 until c.length()).map { val p = c.getJSONArray(it); doubleArrayOf(p.getDouble(0), p.getDouble(1)) }
            val steps = ArrayList<EStep>()
            val legs = r.optJSONArray("legs") ?: JSONArray()
            for (i in 0 until legs.length()) { val ss = legs.getJSONObject(i).optJSONArray("steps") ?: continue
                for (j in 0 until ss.length()) { val s = ss.getJSONObject(j); val m = s.optJSONObject("maneuver") ?: JSONObject()
                    steps += EStep((m.optString("type") + " " + m.optString("modifier")).trim(), s.optString("name"), s.optDouble("distance", 0.0)) } }
            if (coords.size < 2) null else ERoute(mode, r.getDouble("distance"), r.getDouble("duration"), coords, steps, src)
        }
    } catch (_: Exception) { null }
    fun find(mode: String, a: EPlace, b: EPlace, http: (String) -> String?): ERoute? =
        parseOsrm(http(url(mode, a, b)), mode, if (mode == "car") "osrm" else "fossgis") ?: if (mode == "car") parseOsrm(http(url(mode, a, b, alt = true)), mode, "fossgis") else null

    fun dist(m: Double): String = if (m >= 1000) (if (m >= 10_000) "${(m / 1000).roundToInt()} km" else "%.1f km".format(Locale.ENGLISH, m / 1000)) else "${((m / 10).roundToInt() * 10)} m"
    fun dur(s: Double): String { val m = (s / 60).roundToInt(); return if (m >= 60) "${m / 60} ghante ${m % 60} min" else "${max(1, m)} min" }
    fun modeWord(mode: String) = when (mode) { "bike" -> "cycle se"; "foot" -> "paidal"; else -> "gaadi se" }
    fun spoken(r: ERoute, from: String, to: String): String = "${from.ifBlank { "Yahan" }} se $to ${modeWord(r.mode)} ${dur(r.durationS)}, ${dist(r.distanceM)}." +
        if (r.mode == "car") " Ye time bina traffic ka hai, shehar mein zyada lag sakta hai." else ""
    fun step(s: EStep): String {
        val t = s.type; val w = when {
            t.startsWith("depart") -> "Shuru"; t.startsWith("arrive") -> "Pahunch gaye"; t.contains("uturn") -> "U-turn"
            t.contains("roundabout") || t.contains("rotary") -> "Gol chakkar"
            t.contains("left") -> if (t.contains("slight")) "Halka left" else "Left"; t.contains("right") -> if (t.contains("slight")) "Halka right" else "Right"
            else -> "Seedha" }
        return w + (if (s.name.isNotBlank()) " — ${s.name}" else "") + (if (s.distM > 0) " (${dist(s.distM)})" else "")
    }
    /** Google Maps hand-off for turn-by-turn voice navigation (we have no free nav voice of that quality). */
    fun navUri(lat: Double, lon: Double, mode: String) = "google.navigation:q=%.6f,%.6f&mode=%s".format(Locale.ENGLISH, lat, lon, when (mode) { "foot" -> "w"; "bike" -> "b"; else -> "d" })
    fun webUri(lat: Double, lon: Double, mode: String) = "https://www.google.com/maps/dir/?api=1&destination=%.6f,%.6f&travelmode=%s".format(Locale.ENGLISH, lat, lon, when (mode) { "foot" -> "walking"; "bike" -> "bicycling"; else -> "driving" })
    /** "bike" in India = motorbike → road (car) profile; "cycle" = bicycle. */
    fun modeOf(t: String): String = when {
        Regex("\\b(?:paidal|paedal|pedal|walk|walking|chal ke|chalke|chalkar|pairon se|foot)\\b").containsMatchIn(t) -> "foot"
        Regex("\\b(?:cycle|cycling|saikil|bicycle)\\b").containsMatchIn(t) -> "bike"
        else -> "car"
    }
}

// ===================================================================== layers + styles
object EarthLayers {
    val STYLES = listOf("map", "satellite", "night", "holo")
    val LAYERS = listOf("buildings", "terrain", "daynight", "nightlights", "rain", "iss", "quakes", "flights", "weather", "lite")
    val DEFAULT_ON = setOf("buildings", "daynight", "iss", "quakes")
    data class Pick(val kind: String, val id: String, val on: Boolean = true)
    data class Cfg(val style: String = "map", val on: Set<String> = DEFAULT_ON) {
        fun json(): String = JSONObject().put("style", style).put("layers", JSONObject().apply { LAYERS.forEach { put(it, it in on) } }).toString()
        fun apply(p: Pick): Cfg = if (p.kind == "style") copy(style = p.id) else copy(on = if (p.on) on + p.id else on - p.id)
        companion object { fun parse(s: String?): Cfg = try { val o = JSONObject(s ?: ""); val l = o.getJSONObject("layers")
            Cfg(o.optString("style", "map").takeIf { it in STYLES } ?: "map", LAYERS.filter { l.optBoolean(it, it in DEFAULT_ON) }.toSet()) } catch (_: Exception) { Cfg() } }
    }
    private val OFF = Regex("\\b(?:off|band|bandh|hata|hatao|hata do|chhupa|chupa|chhupao|mat dikha|mat dikhao|nahi chahiye|close)\\b")
    /** Hinglish → style/layer. Null = not a layer request. */
    fun parse(t0: String): Pick? {
        val t = t0.lowercase(Locale.ROOT); val off = OFF.containsMatchIn(t)
        return when {
            Regex("\\b(?:satellite|satelite|setelite|sattelite|asli photo|upar se photo|hybrid)\\b").containsMatchIn(t) -> if (off) Pick("style", "map") else Pick("style", "satellite")
            Regex("\\b(?:holo|holographic|jarvis style|iron man style|hologram)\\b").containsMatchIn(t) -> if (off) Pick("style", "map") else Pick("style", "holo")
            Regex("\\b(?:night lights?|raat ki roshni|shehar ki roshni|city lights)\\b").containsMatchIn(t) -> Pick("layer", "nightlights", !off)
            Regex("\\b(?:raat wala|night mode|night map|dark map|dark mode|andhera|raat ka map|raat mode)\\b").containsMatchIn(t) -> if (off) Pick("style", "map") else Pick("style", "night")
            Regex("\\b(?:normal map|simple map|saada map|sada map|street map|default map|normal view)\\b").containsMatchIn(t) -> Pick("style", "map")
            Regex("\\b(?:terrain|pahad|pahaad|pahar|pahado|pahadon|mountains?|parvat|uchai|oonchai|3d zameen)\\b").containsMatchIn(t) -> Pick("layer", "terrain", !off)
            Regex("\\b(?:baarish|barish|barsat|baarish radar|rain|rain radar|varsha)\\b").containsMatchIn(t) -> Pick("layer", "rain", !off)
            Regex("\\b(?:din raat|din aur raat|day night|day and night|terminator|suraj kahan)\\b").containsMatchIn(t) -> Pick("layer", "daynight", !off)
            Regex("\\b(?:3d buildings?|buildings?|imarat|imaraten|imaratein|building)\\b").containsMatchIn(t) -> Pick("layer", "buildings", !off)
            Regex("\\b(?:iss|space station|antariksh station)\\b").containsMatchIn(t) -> Pick("layer", "iss", !off)
            Regex("\\b(?:flights?|planes?|jahaz|hawai jahaz|aeroplane)\\b").containsMatchIn(t) -> Pick("layer", "flights", !off)
            Regex("\\b(?:bhukamp|bhookamp|earthquakes?|quakes?)\\b").containsMatchIn(t) -> Pick("layer", "quakes", !off)
            Regex("\\b(?:mausam|weather|temperature|tapman)\\b").containsMatchIn(t) -> Pick("layer", "weather", !off)
            Regex("\\b(?:lite|light mode|halka mode|slow phone)\\b").containsMatchIn(t) -> Pick("layer", "lite", !off)
            else -> null
        }
    }
    fun js(p: Pick): String = if (p.kind == "style") "E.setStyle(${JSONObject.quote(p.id)})" else "E.setLayer(${JSONObject.quote(p.id)},${p.on})"
    fun said(p: Pick): String = when (p.kind) {
        "style" -> when (p.id) { "satellite" -> "🛰️ Satellite view on (shehar tak saaf, ghar-ghar jitna nahi)."; "night" -> "🌙 Raat wala map on."; "holo" -> "💠 Friday holo style on."; else -> "🗺️ Normal map." }
        else -> (when (p.id) { "terrain" -> "⛰️ 3D pahad"; "rain" -> "🌧️ Baarish radar"; "daynight" -> "🌗 Din-raat line"; "nightlights" -> "💡 Raat ki roshni"; "buildings" -> "🏙️ 3D buildings"
            "iss" -> "🛰️ ISS"; "flights" -> "✈️ Flights"; "quakes" -> "🔴 Bhukamp"; "weather" -> "🌦️ Mausam"; else -> "⚡ Lite mode" }) + if (p.on) " on." else " band."
    }
}

// ===================================================================== sun / terminator (same maths as earth.js; checked against NOAA values in EarthTest)
object EarthSun {
    /** Sub-solar point (lat = declination, lon) for a UTC time. Low-precision almanac (±0.1°). */
    fun subsolar(ms: Long): Pair<Double, Double> {
        val d = ms / 86_400_000.0 + 2440587.5 - 2451545.0; val rad = PI / 180
        val g = (357.529 + 0.98560028 * d) * rad; val q = 280.459 + 0.98564736 * d
        val l = (q + 1.915 * sin(g) + 0.020 * sin(2 * g)) * rad; val e = (23.439 - 0.00000036 * d) * rad
        val ra = atan2(cos(e) * sin(l), cos(l)) / rad; val dec = asin(sin(e) * sin(l)) / rad
        val gmst = (18.697374558 + 24.06570982441908 * d) % 24
        val lon = ((ra - gmst * 15) % 360 + 540) % 360 - 180
        return dec to lon
    }
    /** Night-side polygon ring [lon,lat] (clamped to ±85 for web-mercator / globe). */
    fun nightRing(ms: Long, step: Int = 2): List<DoubleArray> {
        val (dec0, slon) = subsolar(ms); val dec = if (abs(dec0) < 0.01) 0.01 else dec0; val rad = PI / 180
        val pts = ArrayList<DoubleArray>()
        var lon = -180
        while (lon <= 180) { val lat = atan(-cos((lon - slon) * rad) / tan(dec * rad)) / rad; pts += doubleArrayOf(lon.toDouble(), min(85.0, max(-85.0, lat))); lon += step }
        val pole = if (dec > 0) -85.0 else 85.0
        pts += doubleArrayOf(180.0, pole); pts += doubleArrayOf(-180.0, pole); pts += pts[0]
        return pts
    }
    /** Sun elevation (deg) at a place — > 0 = day. */
    fun elevation(lat: Double, lon: Double, ms: Long): Double {
        val (dec, slon) = subsolar(ms); val r = PI / 180
        return asin(sin(lat * r) * sin(dec * r) + cos(lat * r) * cos(dec * r) * cos((lon - slon) * r)) / r
    }
    fun isNight(lat: Double, lon: Double, ms: Long) = elevation(lat, lon, ms) < -0.833
    fun geojson(ms: Long): String = JSONObject().put("type", "FeatureCollection").put("features", JSONArray().put(JSONObject().put("type", "Feature").put("properties", JSONObject())
        .put("geometry", JSONObject().put("type", "Polygon").put("coordinates", JSONArray().put(JSONArray().apply { nightRing(ms).forEach { put(JSONArray().put(it[0]).put(it[1])) } }))))).toString()
}

// ===================================================================== ISS (v1.29 SGP4 → ground track on the map)
object EarthIss {
    /** Sub-satellite points from the real TLE (−back … +fwd minutes), [lon,lat]. */
    fun track(tle: Tle, nowMs: Long, backMin: Int = 40, fwdMin: Int = 95, stepSec: Int = 60): List<DoubleArray> {
        val sg = Sgp4(tle); val out = ArrayList<DoubleArray>()
        var t = nowMs - backMin * 60_000L
        while (t <= nowMs + fwdMin * 60_000L) { val p = Sky.subPoint(sg.posAt(t), Sgp4.jdOf(t)); out += doubleArrayOf(p.second, p.first); t += stepSec * 1000L }
        return out
    }
    fun now(tle: Tle, ms: Long): Pair<Double, Double> = Sky.subPoint(Sgp4(tle).posAt(ms), Sgp4.jdOf(ms))
    fun js(lat: Double, lon: Double, altKm: Double, velKmh: Double, track: List<DoubleArray>, pass: String?): String =
        "E.setIss(" + JSONObject().put("lat", lat).put("lon", lon).put("alt", altKm).put("vel", velKmh).put("pass", pass ?: "")
            .put("track", JSONArray().apply { track.forEach { put(JSONArray().put(round4(it[0])).put(round4(it[1]))) } }).toString() + ")"
    private fun round4(v: Double) = (v * 10_000).roundToInt() / 10_000.0
}

// ===================================================================== voice / text intents
object EarthIntent {
    sealed class I {
        object Open : I()
        object Globe : I()
        object Me : I()
        data class Show(val place: String) : I()
        data class Route(val from: String, val to: String, val mode: String, val view3d: Boolean = false) : I()
        data class Layer(val pick: EarthLayers.Pick) : I()
    }
    /** Offline gazetteer so "Delhi dikhao" is a map request without a map word (Indian cities + landmarks + a few world places). */
    val PLACES = setOf(
        "delhi", "new delhi", "dilli", "mumbai", "bombay", "kolkata", "calcutta", "chennai", "madras", "bengaluru", "bangalore", "hyderabad", "pune", "ahmedabad", "jaipur", "lucknow", "kanpur",
        "nagpur", "indore", "bhopal", "patna", "ranchi", "surat", "vadodara", "agra", "varanasi", "banaras", "prayagraj", "allahabad", "noida", "gurgaon", "gurugram", "ghaziabad", "meerut",
        "dehradun", "haridwar", "rishikesh", "nainital", "mussoorie", "shimla", "manali", "leh", "ladakh", "srinagar", "kashmir", "jammu", "amritsar", "chandigarh", "ludhiana", "jodhpur",
        "udaipur", "jaisalmer", "ajmer", "kota", "goa", "panaji", "kochi", "cochin", "kerala", "munnar", "mysore", "mysuru", "ooty", "coimbatore", "madurai", "tirupati", "vizag",
        "visakhapatnam", "bhubaneswar", "puri", "guwahati", "shillong", "darjeeling", "gangtok", "siliguri", "raipur", "gwalior", "jabalpur", "ujjain", "mathura", "vrindavan", "ayodhya",
        "gorakhpur", "bareilly", "moradabad", "aligarh", "roorkee", "haldwani", "saharanpur", "muzaffarnagar", "kedarnath", "badrinath", "andaman", "lakshadweep", "kanyakumari", "rameswaram",
        "taj mahal", "india gate", "red fort", "lal qila", "qutub minar", "gateway of india", "marine drive", "hawa mahal", "golden temple", "charminar", "mysore palace", "victoria memorial",
        "lotus temple", "akshardham", "statue of unity", "char minar", "howrah bridge", "connaught place", "chandni chowk", "juhu beach", "kaziranga", "everest", "mount everest", "himalaya",
        "dubai", "burj khalifa", "london", "paris", "eiffel tower", "new york", "tokyo", "beijing", "shanghai", "singapore", "nepal", "kathmandu", "sri lanka", "bhutan", "maldives",
        "america", "usa", "japan", "china", "russia", "australia", "canada", "germany", "france", "italy", "bangkok", "thailand", "moscow", "sydney", "pyramids", "niagara")
    private const val SHOWV = "(?:dikhao|dikha do|dikha de|dikha|dikhana|dikhaao|show karo|show|kholo|batao)"
    private val MAPW = Regex("\\b(?:map|maps|naksha|naksa|nakshe|earth|jarvis earth|3d map|satellite)\\b")
    private val GO = Regex("^(.+?)\\s+(?:pe|par|tak|mein|me)?\\s*(?:le chalo|le chal|le jao|le ke chalo|lekar chalo|le chalo na|pe zoom karo|par zoom karo|zoom karo|zoom kar)$")
    private val CREATE = Regex("\\b(?:banao|bana do|bana de|banana|generate|tasveer|tasvir|photo|image|wallpaper|drawing|painting|logo|video|reel)\\b")
    private val TOGGLE = Regex("\\b(?:dikhao|dikha|dikha do|dikhana|on|off|band|bandh|hatao|hata do|lagao|laga do|chalu|show|karo|kar do|mode|view)\\b")
    private val ROUTEW = "(?:rasta|raasta|rastaa|route|direction|directions|raah|path)"
    private val ROUTE1 = Regex("^(?:mujhe |muje |mere )?(.+?)\\s+se\\s+(.+?)\\s+(?:tak |ka |ki |ke |jaane ka |jane ka |jaane ki |jane ki )?(?:$ROUTEW|kaise jaun|kaise jaau|kaise jau|kaise jaye|kaise jaaye|kaise pahunchu|kitni door|kitna door)\\b.*$")
    private val ROUTE2 = Regex("^(?:mujhe |muje )?(.+?)\\s+(?:ka |ki |ke |tak ka |tak ki |jaane ka |jane ka )?(?:$ROUTEW)(?:\\s+(?:dikhao|batao|bata|do|chahiye|kya hai|nikalo|dikha|dikha do))?(?:\\s+(?:paidal|cycle|car|gaadi|bike)\\s*(?:se)?)?$")
    private val ROUTE3 = Regex("^(?:mujhe |muje )?(.+?)\\s+(?:kaise jaun|kaise jaau|kaise jau|kaise jaye|kaise jaaye|kaise pahunchu|kitni door hai|kitna door hai)\\b.*$")
    private val NOT_EARTH = Regex("\\b(?:mausam|weather|news|khabar|score|match|trip|photo|photos|video|videos|gaana|song|rate|bhav|time|naukri|jobs?|apps?|files?|notes?|reminders?|contacts?|calendar|youtube|instagram|whatsapp|pdf|wallpaper|code|website)\\b")
    private val FILL = Regex("\\b(?:jarvis|earth|map|maps|naksha|naksa|3d|mein|me|pe|par|ko|ka|ki|ke|zara|please|plz|bhai|yaar|mujhe|muje|abhi|wala|wali|on|open|jagah|location|where is|kahan hai|kaha hai|kidhar hai|show me|on map|the)\\b")

    fun cleanPlace(s: String): String = s.replace(FILL, " ").replace(Regex("\\b$SHOWV\\b"), " ").replace(Regex("\\s+"), " ").trim()
    /** Home words → saved home (or GPS). */
    fun isHome(s: String) = Regex("^(?:ghar|mera ghar|mere ghar|apne ghar|home|ghr)$").matches(s.trim())
    fun isMe(s: String) = s.isBlank() || Regex("^(?:yahan|yaha|idhar|meri location|mere paas|main jahan hoon|current location|abhi wali jagah)$").matches(s.trim())

    private val RASTA_3D = Regex("\\s*\\b(?:3d|3 d|teen d|three d|3-d)\\s*(?:mein|me|main|mai|view|mode|wala|wale)?\\b\\s*")
    fun parse(t0: String): I? {
        var t = t0.lowercase(Locale.ROOT).replace(Regex("[?!.,]"), " ").replace(Regex("\\s+"), " ").trim().replace(Regex("^(?:jarvis|friday|edith)\\s+"), "")
        if (t.isBlank()) return null
        // v1.62 (his "3D mai rasta dikhaye"): "Jaipur ka rasta 3D mein dikhao" = the route on JARVIS Earth's 3D map with a fly-through (not 3D Scene Studio)
        if (Regex("\\b(?:rasta|raasta|route|direction|directions)\\b").containsMatchIn(t) && RASTA_3D.containsMatchIn(t)) {
            val r = parse(t.replace(RASTA_3D, " ").replace(Regex("\\s+"), " ").trim())
            if (r is I.Route) return r.copy(view3d = true)
        }
        val mapW = MAPW.containsMatchIn(t)
        if (Regex("^(?:(?:jarvis )?earth|3d map|map|naksha|world map|duniya ka map|jarvis earth)\\s*(?:kholo|khol do|khol|open|open karo|chalao|dikhao|dikha do|start)?$").matches(t)) return I.Open
        if (mapW && Regex("\\b(?:poori duniya|puri duniya|whole world|globe view|duniya dikhao|zoom out)\\b").containsMatchIn(t)) return I.Globe
        if (mapW && Regex("\\b(?:meri location|main kahan hoon|mai kahan hu|where am i|mera area|mera shahar|mere paas)\\b").containsMatchIn(t)) return I.Me
        // routes
        ROUTE1.find(t)?.let { m -> val a = cleanRoute(m.groupValues[1]); val b = cleanRoute(m.groupValues[2]); if (b.isNotBlank()) return I.Route(a, b, EarthRoute.modeOf(t)) }
        if (Regex("\\b(?:rasta|raasta|route|direction|directions)\\b").containsMatchIn(t) && !Regex("\\b(?:rasta saaf|koi rasta nahi|rasta batao (?:life|zindagi))\\b").containsMatchIn(t))
            ROUTE2.find(t)?.let { m -> val b = cleanRoute(m.groupValues[1]); if (b.isNotBlank() && b.split(" ").size <= 5) return I.Route("", b, EarthRoute.modeOf(t)) }
        ROUTE3.find(t)?.let { m -> val b = cleanRoute(m.groupValues[1]); if (b.isNotBlank() && b.split(" ").size <= 5 && !NOT_EARTH.containsMatchIn(b)) return I.Route("", b, EarthRoute.modeOf(t)) }
        // layers / styles (only with a map word, or for map-only things)
        val pick = EarthLayers.parse(t)
        if (pick != null) {
            if (!mapW && (CREATE.containsMatchIn(t) || !TOGGLE.containsMatchIn(t))) return null
            val mapOnly = pick.kind == "style" || pick.id in setOf("terrain", "nightlights", "buildings", "lite", "daynight") ||
                (pick.id == "rain" && Regex("\\b(?:radar|dikhao|dikha|map|on|band|hatao)\\b").containsMatchIn(t) && !Regex("\\b(?:hogi|hoga|kab|kya|aayegi|aaegi|padegi|chance)\\b").containsMatchIn(t))
            // styles other than satellite ("dark mode", "holo") mean other things outside the map (app themes, HUD) → need a map word
            if (pick.kind == "style" && !mapW && !(pick.id == "satellite" || Regex("\\bsatellite\\b").containsMatchIn(t))) return null
            if (mapW || mapOnly) return I.Layer(pick)
        }
        // show a place
        GO.find(t)?.let { m -> val p = cleanPlace(m.groupValues[1]); if (p.isNotBlank() && p.split(" ").size <= 5 && !NOT_EARTH.containsMatchIn(p)) return I.Show(p) }
        Regex("^(.+?)\\s+(?:map|naksha|earth|3d map|satellite)\\s+(?:pe|par|mein|me)\\s+$SHOWV.*$").find(t)?.let { m -> val p = cleanPlace(m.groupValues[1]); if (p.isNotBlank() && !NOT_EARTH.containsMatchIn(p)) return I.Show(p) }
        Regex("^(?:map|naksha|earth|3d map)\\s+(?:pe|par|mein|me)\\s+(.+?)\\s+$SHOWV$").find(t)?.let { m -> val p = cleanPlace(m.groupValues[1]); if (p.isNotBlank()) return I.Show(p) }
        Regex("^(.+?)\\s+(?:$SHOWV|kahan hai|kaha hai|kidhar hai)(?:\\s+(?:3d|3d mein|3d me|satellite mein))?$").find(t)?.let { m -> val p = cleanPlace(m.groupValues[1])
            if (p in PLACES || (mapW && p.isNotBlank() && !NOT_EARTH.containsMatchIn(p))) return I.Show(p) }
        if (Regex("^(?:show me|take me to)\\s+(.+)$").find(t)?.let { cleanPlace(it.groupValues[1]) in PLACES } == true) return I.Show(cleanPlace(t.substringAfter(" to ").substringAfter("show me ")))
        return null
    }
    private fun cleanRoute(s: String): String = s.replace(Regex("\\b(?:mujhe|muje|jarvis|map|maps|pe|par|ka|ki|ke|tak|paidal|cycle se|cycle|car se|gaadi se|bike se|walk|walking|chal ke|chalke)\\b"), " ").replace(Regex("\\s+"), " ").trim()
}

// ===================================================================== JS calls
object EarthJs {
    fun q(s: String) = JSONObject.quote(s)
    fun place(p: EPlace) = "E.showPlace(${p.json()})"
    fun toast(t: String, ms: Int = 3500) = "E.toast(${JSONObject.quote(t)},$ms)"
    fun search(id: Int, list: List<EPlace>) = "E.searchResult($id,${q(JSONArray().apply { list.forEach { put(it.json()) } }.toString())})"
    fun routeJson(r: ERoute): JSONObject = JSONObject().put("mode", r.mode).put("distanceM", r.distanceM).put("durationS", r.durationS).put("src", r.src)
        .put("coords", JSONArray().apply { r.coords.forEach { put(JSONArray().put(it[0]).put(it[1])) } })
        .put("steps", JSONArray().apply { r.steps.forEach { put(JSONObject().put("t", it.type).put("n", it.name).put("d", it.distM)) } })
    fun route(r: ERoute, a: EPlace, b: EPlace) = "E.showRoute(${routeJson(r)},${a.json()},${b.json()})"
    fun routeResult(id: Int, r: ERoute?) = "E.routeResult($id,${q(r?.let { routeJson(it).toString() } ?: "null")})"
    fun quakes(list: List<Quake>) = "E.setQuakes(" + JSONArray().apply { list.forEach { put(JSONObject().put("id", it.id).put("mag", it.mag).put("place", it.place).put("lat", it.lat).put("lon", it.lon).put("depth", it.depthKm).put("t", it.timeMs)) } } + ")"
    fun flights(list: List<Flight>) = "E.setFlights(" + JSONArray().apply { list.take(400).forEach { put(JSONObject().put("id", it.hex).put("call", it.call.trim()).put("lat", it.lat).put("lon", it.lon).put("alt", it.altFt).put("trk", it.track)) } } + ")"
    fun weather(list: List<Wx>) = "E.setWeather(" + JSONArray().apply { list.forEach { put(JSONObject().put("id", it.city.name).put("lat", it.city.lat).put("lon", it.city.lon).put("e", RadarWx.emoji(it.code)).put("t", it.tempC.roundToInt())) } } + ")"
    fun rain(host: String, path: String) = "E.setRain(${q(host)},${q(path)})"
    fun me(lat: Double, lon: Double) = "E.setMe($lon,$lat)"
    fun dayNight(ms: Long) = "E.setDayNight(${EarthSun.geojson(ms)})"
    fun start(cfg: EarthLayers.Cfg, lite: Boolean, center: Pair<Double, Double>? = null, zoom: Double? = null) = "E.start(" + JSONObject().put("style", cfg.style).put("lite", lite)
        .apply { center?.let { put("center", JSONArray().put(it.second).put(it.first)) }; zoom?.let { put("zoom", it) } }.toString() + ");" + EarthLayers.LAYERS.filter { it != "lite" }.joinToString("") { "E.setLayer(${q(it)},${it in cfg.on});" }
    /** RainViewer weather-maps.json → newest past frame (host, path). */
    fun parseRain(json: String?): Pair<String, String>? = try { val o = JSONObject(json ?: ""); val p = o.getJSONObject("radar").getJSONArray("past"); val last = p.getJSONObject(p.length() - 1)
        o.getString("host") to last.getString("path") } catch (_: Exception) { null }
}
