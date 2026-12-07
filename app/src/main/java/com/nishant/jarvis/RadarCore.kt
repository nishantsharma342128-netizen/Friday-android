package com.nishant.jarvis

import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.*

// =============================================================================== v1.26 "Orbital Radar" (pure logic; screen in RadarActivity)
/** His reel (Oct 29, 7:53 AM): "Making Real-Life JARVIS in Python, Ep 28: PROJECT ORBITAL" — "Ye bhi chaiye mujhe mere app mai".
 *  Holographic globe + live ISS (api.wheretheiss.at, fallback open-notify) + live USGS M4.5+ earthquakes. Free, keyless. */
data class IssPos(val lat: Double, val lon: Double, val altKm: Double, val velKmh: Double, val visibility: String, val ts: Long, val source: String)
data class Quake(val id: String, val mag: Double, val place: String, val timeMs: Long, val lat: Double, val lon: Double, val depthKm: Double, val url: String)

object RadarParse {
    fun wheretheiss(json: String): IssPos? = try {
        val o = JSONObject(json)
        if (!o.has("latitude") || !o.has("longitude")) null
        else IssPos(o.getDouble("latitude"), o.getDouble("longitude"), o.optDouble("altitude", 420.0), o.optDouble("velocity", 27600.0), o.optString("visibility"), o.optLong("timestamp"), "wheretheiss.at")
    } catch (_: Exception) { null }
    /** open-notify gives only lat/lon (as strings); altitude/speed are the ISS's usual values. */
    fun openNotify(json: String): IssPos? = try {
        val o = JSONObject(json); val p = o.getJSONObject("iss_position")
        if (o.optString("message") != "success") null
        else IssPos(p.getString("latitude").toDouble(), p.getString("longitude").toDouble(), 420.0, 27600.0, "", o.optLong("timestamp"), "open-notify")
    } catch (_: Exception) { null }
    /** USGS GeoJSON summary feed → quakes, biggest first. */
    fun usgs(json: String): List<Quake> = try {
        val f = JSONObject(json).optJSONArray("features") ?: JSONArray()
        (0 until f.length()).mapNotNull { i ->
            val o = f.optJSONObject(i) ?: return@mapNotNull null
            val p = o.optJSONObject("properties") ?: return@mapNotNull null
            val c = o.optJSONObject("geometry")?.optJSONArray("coordinates") ?: return@mapNotNull null
            if (p.isNull("mag") || c.length() < 2) return@mapNotNull null
            Quake(o.optString("id"), p.optDouble("mag"), p.optString("place").ifBlank { "Unknown" }, p.optLong("time"), c.getDouble(1), c.getDouble(0), c.optDouble(2, 0.0), p.optString("url"))
        }.sortedByDescending { it.mag }
    } catch (_: Exception) { emptyList() }
}

object RadarGeo {
    private data class Box(val name: String, val lat0: Double, val lat1: Double, val lon0: Double, val lon1: Double)
    // Rough boxes, checked in order (land before the ocean around it). Good enough for "ISS abhi ___ ke upar hai".
    private val BOXES = listOf(
        Box("Antarctica", -90.0, -62.0, -180.0, 180.0), Box("Arctic", 75.0, 90.0, -180.0, 180.0),
        Box("India", 8.0, 33.0, 68.0, 89.0), Box("Sri Lanka", 5.8, 9.9, 79.5, 82.0), Box("Pakistan", 24.0, 37.0, 61.0, 75.5),
        Box("Arabian Sea", 8.0, 24.0, 55.0, 72.0), Box("Bay of Bengal", 5.0, 22.0, 80.0, 95.0),
        Box("China", 22.0, 50.0, 75.0, 122.0), Box("Japan", 30.0, 46.0, 129.0, 146.0), Box("Indonesia", -10.0, 6.0, 95.0, 141.0),
        Box("Australia", -39.0, -11.0, 113.0, 154.0), Box("Middle East", 12.0, 38.0, 35.0, 61.0),
        Box("Europe", 36.0, 71.0, -10.0, 40.0), Box("Russia", 50.0, 75.0, 40.0, 180.0), Box("Asia", 5.0, 50.0, 60.0, 145.0),
        Box("Africa", -35.0, 37.0, -17.0, 51.0), Box("South America", -56.0, 12.0, -81.0, -35.0), Box("Central America", 7.0, 23.0, -118.0, -77.0),
        Box("North America", 23.0, 72.0, -168.0, -52.0), Box("Indian Ocean", -62.0, 25.0, 20.0, 120.0), Box("Atlantic Ocean", -62.0, 75.0, -80.0, 20.0),
        Box("Pacific Ocean", -62.0, 75.0, -180.0, 180.0))
    fun region(lat: Double, lon0: Double): String {
        val lon = ((lon0 + 540.0) % 360.0) - 180.0
        for (b in BOXES) if (lat >= b.lat0 && lat <= b.lat1 && lon >= b.lon0 && lon <= b.lon1) {
            if (b.name == "Pacific Ocean" && lon > -80 && lon < 20) continue
            return b.name
        }
        return "Pacific Ocean"
    }
    /** "45 km SSE of Hualien City, Taiwan" → "Taiwan"; "south of the Fiji Islands" → "Fiji Islands"; "Easter Island region" → "Easter Island". */
    fun shortPlace(place: String): String {
        val tail = place.substringAfterLast(", ").trim()
        if (tail != place.trim()) return tail.removeSuffix(" region")
        return place.replace(Regex("^(?:\\d+ km [NSEW]{1,3} of |(?:north|south|east|west|northern|southern|eastern|western|central|off the (?:\\w+ )?coast of|near the coast of|northeast|northwest|southeast|southwest)\\s+(?:of\\s+)?(?:the\\s+)?)", RegexOption.IGNORE_CASE), "")
            .removeSuffix(" region").trim().ifBlank { place }
    }
    private val HI = mapOf("Pacific Ocean" to "Pacific Ocean", "Atlantic Ocean" to "Atlantic Ocean", "Indian Ocean" to "Hind Mahasagar (Indian Ocean)", "India" to "Bharat", "Arabian Sea" to "Arabian Sea", "Bay of Bengal" to "Bay of Bengal")
    fun hinglish(region: String) = HI[region] ?: region
    fun distanceKm(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val r = 6371.0; val dLat = Math.toRadians(lat2 - lat1); val dLon = Math.toRadians(lon2 - lon1)
        val a = sin(dLat / 2).pow(2) + cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sin(dLon / 2).pow(2)
        return 2 * r * asin(sqrt(a.coerceIn(0.0, 1.0)))
    }
}

/** Approximate ISS ground track (circular orbit, i = 51.64°, period 92.9 min, Earth turning under it). Display only. */
object Orbit {
    const val INC = 51.64; const val PERIOD_MIN = 92.9; private const val SIDEREAL_S = 86164.0
    fun track(lat: Double, lon: Double, ascending: Boolean, backMin: Int = 45, fwdMin: Int = 90, stepMin: Double = 1.5): List<Pair<Double, Double>> {
        val i = Math.toRadians(INC); val phi = Math.toRadians(lat.coerceIn(-INC + 0.01, INC - 0.01))
        var u = asin((sin(phi) / sin(i)).coerceIn(-1.0, 1.0)); if (!ascending) u = PI - u
        val node = Math.toRadians(lon) - atan2(cos(i) * sin(u), cos(u))
        val out = ArrayList<Pair<Double, Double>>()
        var t = -backMin.toDouble()
        while (t <= fwdMin + 1e-9) {
            val uu = u + 2 * PI * t / PERIOD_MIN
            val la = Math.toDegrees(asin(sin(i) * sin(uu)))
            var lo = Math.toDegrees(node + atan2(cos(i) * sin(uu), cos(uu)) - 2 * PI * (t * 60) / SIDEREAL_S)
            lo = ((lo + 540.0) % 360.0) - 180.0
            out += la to lo; t += stepMin
        }
        return out
    }
    /** Moving north? From two samples (lat rising), else a guess from the hemisphere. */
    fun ascending(prevLat: Double?, lat: Double): Boolean = if (prevLat == null || prevLat == lat) lat < 0 else lat > prevLat
}

object RadarText {
    private val ist = TimeZone.getTimeZone("Asia/Kolkata")
    fun ist(ms: Long): String = SimpleDateFormat("d MMM, h:mm a", Locale.ENGLISH).apply { timeZone = ist }.format(Date(ms)) + " IST"
    fun istClock(ms: Long): String = SimpleDateFormat("h:mm:ss a", Locale.ENGLISH).apply { timeZone = ist }.format(Date(ms)) + " IST"
    fun kmh(v: Double): String = String.format(Locale.ENGLISH, "%,d", (v / 100).roundToInt() * 100)
    fun mag(m: Double): String = String.format(Locale.ENGLISH, "%.1f", m)
    /** The line JARVIS speaks when the radar opens. [week] = the 7-day feed. */
    fun summary(iss: IssPos?, quakes: List<Quake>?, week: Boolean, focus: RadarCmd.Focus = RadarCmd.Focus.ALL): String {
        val parts = mutableListOf<String>()
        if (focus != RadarCmd.Focus.QUAKES) parts += if (iss != null) "ISS abhi ${RadarGeo.hinglish(RadarGeo.region(iss.lat, iss.lon))} ke upar hai, ${kmh(iss.velKmh)} km/h ki speed se, ${iss.altKm.roundToInt()} km oonchai par."
            else "ISS ka data abhi nahi mila."
        if (focus != RadarCmd.Focus.ISS) {
            val span = if (week) "Pichhle 7 din" else "Pichhle 24 ghante"
            parts += when {
                quakes == null -> "Bhukamp ka data abhi nahi mila."
                quakes.isEmpty() -> "$span mein koi bada bhukamp (4.5+) nahi aaya."
                else -> { val b = quakes.maxByOrNull { it.mag }!!; "$span mein ${quakes.size} bade bhukamp, sabse bada ${mag(b.mag)} ${RadarGeo.shortPlace(b.place)} ke paas." }
            }
        }
        return parts.joinToString(" ")
    }
    const val OFFLINE = "📡 Internet nahi mila Sir. Globe offline dikh raha hai; net aate hi ISS aur bhukamp khud aa jayenge."
}

/** Data → the page's JS calls (radar.html: setIss / setQuakes). */
object RadarJs {
    fun iss(p: IssPos, track: List<Pair<Double, Double>>, follow: Boolean, distKm: Double?): String {
        val o = JSONObject().put("lat", p.lat).put("lon", p.lon).put("alt", p.altKm).put("vel", p.velKmh).put("follow", follow)
            .put("over", RadarGeo.region(p.lat, p.lon))
        if (distKm != null) o.put("dist", String.format(Locale.ENGLISH, "%,d km", distKm.roundToInt()))
        o.put("track", JSONArray().apply { track.forEach { put(JSONArray().put((it.first * 100).roundToInt() / 100.0).put((it.second * 100).roundToInt() / 100.0)) } })
        return "setIss($o)"
    }
    fun quakes(list: List<Quake>, week: Boolean): String {
        val a = JSONArray()
        list.take(400).forEach { q -> a.put(JSONObject().put("id", q.id).put("m", q.mag).put("p", q.place).put("t", RadarText.ist(q.timeMs)).put("d", q.depthKm).put("lat", q.lat).put("lon", q.lon)) }
        val b = list.maxByOrNull { it.mag }?.let { "M${RadarText.mag(it.mag)} ${RadarGeo.shortPlace(it.place)}" }
        return "setQuakes($a, ${JSONObject.quote(if (week) "7 din" else "24 ghante")}, ${if (b == null) "null" else JSONObject.quote(b)})"
    }
    /** Country centres for "India dikha" (lon, lat, zoom, ISO3). */
    val PLACES = mapOf("india" to listOf(80.0, 22.0, 2.2), "bharat" to listOf(80.0, 22.0, 2.2), "japan" to listOf(138.0, 37.0, 2.6), "usa" to listOf(-98.0, 39.0, 1.8),
        "america" to listOf(-98.0, 39.0, 1.8), "china" to listOf(104.0, 35.0, 1.9), "nepal" to listOf(84.0, 28.3, 3.5), "pakistan" to listOf(69.0, 30.0, 2.6),
        "australia" to listOf(134.0, -25.0, 1.9), "russia" to listOf(95.0, 60.0, 1.4), "indonesia" to listOf(118.0, -2.0, 2.0), "uk" to listOf(-2.0, 54.0, 3.5))
    val ISO = mapOf("india" to "IND", "bharat" to "IND", "japan" to "JPN", "usa" to "USA", "america" to "USA", "china" to "CHN", "nepal" to "NPL", "pakistan" to "PAK",
        "australia" to "AUS", "russia" to "RUS", "indonesia" to "IDN", "uk" to "GBR")
    fun focus(place: String): String? { val p = PLACES[place] ?: return null; return "focus(${p[0]}, ${p[1]}, ${p[2]}, ${JSONObject.quote(ISO[place] ?: "")})" }
}

/** Voice/chat: "radar khol", "orbital radar", "globe dikha", "ISS kahan hai", "aaj ke bhukamp dikha", "earthquake radar", "globe band kar", "India dikha". */
object RadarCmd {
    enum class Focus { ALL, ISS, QUAKES }
    sealed class Cmd {
        data class Open(val focus: Focus, val week: Boolean = false, val place: String? = null) : Cmd()
        object Close : Cmd()
        /** v1.29: "ye kya hai" while the radar is open → explain the last tapped thing. */
        object Explain : Cmd()
        /** v1.29: layer chips by voice: weather / flights / cams / iss / quakes. */
        data class Layer(val name: String, val on: Boolean) : Cmd()
        /** v1.29: "ISS kab dikhega" → next pass over him (CelesTrak TLE + SGP4). */
        object Pass : Cmd()
    }
    private const val V = "(?:\\s+(?:ko|pe|par|mein|me))?(?:\\s+(?:khol|kholo|khol do|khol de|dikha|dikhao|dikha do|dikha de|chala|chalao|chalu kar|chalu karo|open|open karo|open kar|start|start karo|launch|launch karo|lao|batao|bata|bta|dikhana))?(?:\\s+(?:na|please|plz|yaar|bhai))?"
    private val CLOSE = Regex("^(?:(?:orbital\\s+)?radar|globe|glob|iss tracker|earthquake radar|bhukamp radar)\\s+(?:band|close|hata|hatao|bandh)(?:\\s+(?:kar|karo|kar do|kar de|do|de))?$")
    private val RADAR = Regex("\\b(?:orbital radar|orbital|project orbital|global radar|globe radar|holo(?:graphic)? globe|3d globe|radar|globe|glob|duniya ka globe|prithvi|earth globe)\\b")
    private val ISS = Regex("\\b(?:iss|i s s|space station|international space station|antariksh station)\\b")
    private val QUAKE = Regex("\\b(?:bhukamp|bhookamp|bhukump|bhoocampa|bhukampa|earthquake|earthquakes|quake|quakes|zalzala|bhuchal|bhoochal|seismic)\\b")
    private val WHERE = Regex("\\b(?:kahan|kaha|kidhar|where|location|position|abhi kahan|track|tracker|live|dikha|dikhao|batao|bata|khol|kholo|open)\\b")
    fun parse(text: String, radarOpen: Boolean = false): Cmd? {
        val t = HomeText.norm(text).replace(Regex("^(?:jarvis|friday|edith)\\s+"), "")
        if (t.isBlank()) return null
        if (CLOSE.matches(t)) return Cmd.Close
        if (ISS.containsMatchIn(t) && Regex("\\b(?:kab|when|next pass|agla pass|agli baar|pass|guzrega|guzarega|dikhega|dikhai dega|dekh sakta|dekh sakte|mere upar|upar se)\\b").containsMatchIn(t) && !Regex("\\b(?:kahan|kaha|kidhar|where)\\b").containsMatchIn(t)) return Cmd.Pass
        val onRadar = radarOpen || Regex("\\b(?:radar|globe)\\s+(?:pe|par|mein|me)\\b").containsMatchIn(t)
        if (radarOpen && Regex("^(?:ye|yeh|ya|is|isko|iske|ise)\\s+(?:kya|kaun|kaunsa|kaun sa)(?:\\s+(?:hai|h|he|cheez hai|chiz hai))?$|^(?:what is this|what's this|ye kya cheez hai|isko samjha|iske baare mein bata|iske bare me bata|ye kya dikh raha hai)$").matches(t)) return Cmd.Explain
        if (onRadar) {
            val off = Regex("\\b(?:hata|hatao|band|chhupa|chupa|off|mat dikha)\\b").containsMatchIn(t)
            val layer = when {
                Regex("\\b(?:flight|flights|plane|planes|hawai jahaz|jahaz|aeroplane|aircraft)\\b").containsMatchIn(t) -> "flights"
                Regex("\\b(?:mausam|weather|temperature|tapman|baarish|barish)\\b").containsMatchIn(t) -> "weather"
                Regex("\\b(?:cam|cams|camera|cameras|webcam|webcams|live cam|live cams|live darshan)\\b").containsMatchIn(t) -> "cams"
                else -> null
            }
            if (layer != null && (off || Regex("\\b(?:dikha|dikhao|dikha do|dikha de|on|chalu|laga|lagao|show|khol|kholo)\\b").containsMatchIn(t))) return Cmd.Layer(layer, !off)
            if (Regex("\\b(?:mera|meri|mere|apna|apni)\\s+(?:shahar|shehar|city|ghar|area|location)\\b").containsMatchIn(t)) return Cmd.Open(Focus.ALL, place = "me")
        }
        // things that only mean the radar while it's on screen (or with "globe pe")
        Regex("^(?:globe (?:pe|par|mein|me) )?(india|bharat|japan|usa|america|china|nepal|pakistan|australia|russia|indonesia|uk)\\s+(?:dikha|dikhao|dikha do|dikha de|pe jao|par jao|zoom kar|zoom karo|show)$").find(t)?.let {
            if (radarOpen || t.startsWith("globe")) return Cmd.Open(Focus.ALL, place = it.groupValues[1])
        }
        if (Regex("\\b(?:3d scene|3d studio|scene studio|3d model|edit|editor|video|reel|gaana|gana|song)\\b").containsMatchIn(t)) return null
        val week = Regex("\\b(?:hafte|hafta|week|weekly|7 din|saat din|pichhle hafte|is hafte)\\b").containsMatchIn(t)
        val hasQ = QUAKE.containsMatchIn(t); val hasIss = ISS.containsMatchIn(t); val hasR = RADAR.containsMatchIn(t)
        if (hasQ && (hasR || WHERE.containsMatchIn(t) || Regex("\\b(?:aaj|aaj ke|aaj ka|abhi|latest|naye|duniya|world|kahan|kitne|pichhle|recent|map)\\b").containsMatchIn(t)) ) return Cmd.Open(Focus.QUAKES, week)
        if (hasIss && (WHERE.containsMatchIn(t) || hasR || t == "iss")) return Cmd.Open(Focus.ISS)
        if (hasR && Regex("^(?:(?:mera |orbital |jarvis )?(?:orbital radar|radar|globe|glob|3d globe|holo(?:graphic)? globe|global radar|project orbital|orbital))$V$").matches(t)) return Cmd.Open(Focus.ALL, week)
        if (hasR && Regex("^(?:duniya ka globe|earth globe|prithvi)$V$").matches(t)) return Cmd.Open(Focus.ALL, week)
        return null
    }
}
