package com.nishant.jarvis

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import kotlin.math.max

/** v1.19 network for the trip planner: Nominatim (UA, ≤1 req/s, cached), OSRM public demo server, Overpass (with a mirror), Open-Meteo daily. */
object TripNet {
    const val UA = "Karen-Android/1.19 (com.nishant.jarvis; personal trip planner)"
    val OVERPASS = listOf("https://overpass-api.de/api/interpreter", "https://overpass.kumi.systems/api/interpreter")
    @Volatile var http: (String, String?, Int) -> String = { url, form, timeout -> request(url, form, timeout) }

    fun request(url: String, form: String?, timeoutMs: Int): String {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 12000; c.readTimeout = timeoutMs
        c.setRequestProperty("User-Agent", UA); c.setRequestProperty("Accept-Language", "en")
        if (form != null) { c.requestMethod = "POST"; c.doOutput = true; c.setRequestProperty("Content-Type", "application/x-www-form-urlencoded"); c.outputStream.use { it.write(form.toByteArray()) } }
        val code = c.responseCode
        if (code !in 200..299) { val m = try { c.errorStream?.bufferedReader()?.readText()?.take(200) } catch (_: Exception) { null }; c.disconnect(); throw NetError(code, m ?: "http $code") }
        return c.inputStream.bufferedReader().use { it.readText() }.also { c.disconnect() }
    }
    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

    private var lastNominatim = 0L
    private val geoMem = HashMap<String, Place>()
    @Synchronized private fun nominatim(url: String): String {
        val wait = 1100 - (System.currentTimeMillis() - lastNominatim)
        if (wait > 0) Thread.sleep(wait)
        try { return http(url, null, 15000) } finally { lastNominatim = System.currentTimeMillis() }
    }
    private fun geoFile(c: Context?) = c?.let { File(File(it.filesDir, "trips"), "geocache.json") }
    fun geocode(c: Context?, name: String): Place? {
        val key = name.lowercase(Locale.ROOT).trim()
        synchronized(geoMem) { geoMem[key]?.let { return it } }
        val f = geoFile(c)
        try { if (f != null && f.exists()) JSONObject(f.readText()).optJSONObject(key)?.let { o -> return Place(o.getString("n"), o.optString("d"), LatLon(o.getDouble("lat"), o.getDouble("lon"))).also { synchronized(geoMem) { geoMem[key] = it } } } } catch (_: Exception) {}
        var p = TripParse2.nominatim(nominatim("https://nominatim.openstreetmap.org/search?q=${enc(name)}&format=jsonv2&limit=1&countrycodes=in"))
        if (p == null) p = TripParse2.nominatim(nominatim("https://nominatim.openstreetmap.org/search?q=${enc(name)}&format=jsonv2&limit=1"))
        if (p != null) {
            synchronized(geoMem) { geoMem[key] = p }
            try { if (f != null) { f.parentFile?.mkdirs(); val o = if (f.exists()) JSONObject(f.readText()) else JSONObject()
                o.put(key, JSONObject().put("n", p.name).put("d", p.display).put("lat", p.at.lat).put("lon", p.at.lon)); f.writeText(o.toString()) } } catch (_: Exception) {}
        }
        return p
    }
    fun reverse(at: LatLon): String? = try { TripParse2.nominatimReverse(nominatim("https://nominatim.openstreetmap.org/reverse?lat=${at.lat}&lon=${at.lon}&format=jsonv2&zoom=10")) } catch (_: Exception) { null }

    fun route(a: LatLon, b: LatLon): RouteInfo? {
        val url = "https://router.project-osrm.org/route/v1/driving/${a.lon},${a.lat};${b.lon},${b.lat}?overview=full&geometries=geojson&steps=false"
        val r = TripParse2.osrm(http(url, null, 30000)) ?: return null
        return r.copy(line = TripGeo.downsample(r.line, 400))
    }

    /** Overpass is often slow (30-40 s) or 502 under load: two smaller queries in parallel, one retry each, 60 s read timeout. Failures = empty. */
    fun pois(route: RouteInfo, nightStops: List<LatLon>, dest: LatLon, start: LatLon, rental: Boolean): List<Poi> {
        val a = StringBuilder("[out:json][timeout:45];(")
        if (route.line.size > 1) for (i in 1..5) { val p = TripGeo.along(route.line, i / 6.0); a.append("node[\"amenity\"=\"fuel\"](around:2500,${p.lat},${p.lon});") }
        (nightStops + dest).distinct().take(4).forEach { p -> a.append("node[\"tourism\"~\"^(hotel|guest_house|hostel|motel)$\"](around:3500,${p.lat},${p.lon});way[\"tourism\"~\"^(hotel|guest_house|hostel|motel)$\"](around:3500,${p.lat},${p.lon});") }
        a.append(");out center 100;")
        val b = StringBuilder("[out:json][timeout:45];(")
        b.append("node[\"tourism\"~\"^(attraction|viewpoint|museum)$\"][\"name\"](around:10000,${dest.lat},${dest.lon});way[\"tourism\"~\"^(attraction|viewpoint|museum)$\"][\"name\"](around:10000,${dest.lat},${dest.lon});")
        b.append("node[\"historic\"~\"^(fort|monument|palace|castle|temple)$\"][\"name\"](around:10000,${dest.lat},${dest.lon});")
        if (rental) listOf(start, dest).distinct().forEach { p ->
            b.append("nwr[\"shop\"~\"^(motorcycle_rental|car_rental|scooter_rental|rental)$\"](around:8000,${p.lat},${p.lon});")
            b.append("nwr[\"amenity\"~\"^(car_rental|motorcycle_rental|scooter_rental)$\"](around:8000,${p.lat},${p.lon});")
        }
        b.append(");out center 80;")
        fun run(q: String): List<Poi> {
            val form = "data=" + enc(q)
            repeat(2) { attempt ->
                for (ep in OVERPASS) try { return TripParse2.overpass(http(ep, form, 60000)) } catch (_: Exception) { /* next mirror */ }
                if (attempt == 0) Thread.sleep(2500)
            }
            return emptyList()
        }
        val pool = java.util.concurrent.Executors.newFixedThreadPool(2)
        return try {
            val fa = pool.submit<List<Poi>> { run(a.toString()) }; val fb = pool.submit<List<Poi>> { run(b.toString()) }
            (try { fa.get(150, java.util.concurrent.TimeUnit.SECONDS) } catch (_: Exception) { emptyList() }) +
                (try { fb.get(150, java.util.concurrent.TimeUnit.SECONDS) } catch (_: Exception) { emptyList() })
        } finally { pool.shutdownNow() }
    }

    data class DayWeather(val date: String, val code: Int, val max: Double, val min: Double, val rain: Int)
    fun parseDaily(json: String): List<DayWeather> {
        val d = JSONObject(json).optJSONObject("daily") ?: return emptyList()
        val t = d.optJSONArray("time") ?: return emptyList()
        return (0 until t.length()).map { i -> DayWeather(t.getString(i), d.optJSONArray("weather_code")?.optInt(i) ?: d.optJSONArray("weathercode")?.optInt(i) ?: 0,
            d.optJSONArray("temperature_2m_max")?.optDouble(i) ?: Double.NaN, d.optJSONArray("temperature_2m_min")?.optDouble(i) ?: Double.NaN,
            d.optJSONArray("precipitation_probability_max")?.optInt(i) ?: 0) }
    }
    fun daily(at: LatLon): List<DayWeather> = parseDaily(http("https://api.open-meteo.com/v1/forecast?latitude=${at.lat}&longitude=${at.lon}" +
        "&daily=weather_code,temperature_2m_max,temperature_2m_min,precipitation_probability_max&timezone=Asia%2FKolkata&forecast_days=16", null, 20000))
}

/** A finished plan (saved in Meri Trips). */
data class TripResult(
    val id: String, val created: Long, val req: TripRequest, val from: Place, val to: Place, val route: RouteInfo?, val rideHours: Double,
    val cost: TripCost, val days: List<DayPlan>, val pois: List<Poi>, val itinerary: String, val aiUsed: Boolean, val warnings: List<String>,
    val tips: List<String>, val packing: List<String>, val startDate: String
) {
    val title get() = "${from.name} → ${to.name} · ${req.mode?.label ?: ""} · ${req.days ?: 1} din"
    fun mapsUrl(): String = TripLinks.maps(from.at, to.at, days.filter { it.kind == "ride" && it.stop != null && it.stopName != to.name }.mapNotNull { it.stop })
    fun summary(): String {
        val m = req.mode ?: TripMode.OWN_BIKE
        val sb = StringBuilder("🧭 ${from.name} → ${to.name} (${m.emoji} ${m.label}, ${req.days ?: 1} din, ${req.people} ${if (req.people == 1) "insaan" else "log"})\n")
        if (route != null) sb.append("Route: ${route.km.toInt()} km one-way · ${TripMath.hm(rideHours)} riding/drive${if (m.road) " + breaks" else " (road distance)"}\n")
        sb.append("Kharcha andaza: ${TripMoney.rs(cost.total)}").append(if (cost.budget != null) " / budget ${TripMoney.rs(cost.budget)}" else "").append("\n")
        cost.warning()?.let { sb.append(it).append("\n") }
        return sb.toString().trimEnd()
    }
    fun shareText(): String {
        val sb = StringBuilder(summary()).append("\n\n📅 Din-wise:\n")
        days.forEach { d -> sb.append("Din ${d.day}: ${d.title}").append(if (d.km > 0) " (${d.km} km, ~${TripMath.hm(d.hours)})" else "")
            .append(if (d.stopName.isNotBlank() && d.kind != "explore") " · raat: ${d.stopName}" else "").append(if (d.weather.isNotBlank()) " · ${d.weather}" else "").append("\n") }
        if (itinerary.isNotBlank()) sb.append("\n").append(itinerary.trim()).append("\n")
        sb.append("\n💰 Kharcha (andaza):\n"); cost.lines.forEach { sb.append("${it.label}: ${TripMoney.rs(it.amount)}\n") }
        if (warnings.isNotEmpty()) sb.append("\n").append(warnings.joinToString("\n") { "⚠️ $it" }).append("\n")
        sb.append("\n🦺 ").append(tips.take(4).joinToString(" · ")).append("\n")
        if ((req.mode ?: TripMode.OWN_BIKE).road) sb.append("\n🗺️ Google Maps: ${mapsUrl()}")
        return sb.toString().trim()
    }
    /** ≤ 3 WhatsApp messages: summary, day plan, tips + Maps link. */
    fun whatsApp(): List<String> {
        val m = req.mode ?: TripMode.OWN_BIKE
        val one = StringBuilder(summary()).append("\n")
        cost.lines.forEach { one.append("${it.label}: ${TripMoney.rs(it.amount)}\n") }
        val two = StringBuilder("📅 Din-wise plan\n")
        days.forEach { d -> two.append("Din ${d.day}: ${d.title}").append(if (d.km > 0) " (${d.km} km)" else "").append(if (d.weather.isNotBlank()) " · ${d.weather}" else "").append("\n") }
        if (itinerary.isNotBlank()) two.append(itinerary.trim().take(500)).append("\n")
        val three = StringBuilder()
        warnings.forEach { three.append("⚠️ $it\n") }
        three.append("🦺 ").append(tips.take(3).joinToString("; ")).append("\n🎒 ").append(packing.take(4).joinToString(", ")).append("\n")
        if (m.road) three.append("🗺️ ${mapsUrl()}") else TripPlanner.publicLinks(this).firstOrNull()?.let { three.append("🔎 ${it.second} (live price wahin)") }
        return listOf(one, two, three).flatMap { TripText.split(it.toString(), 1, 900) }.let { if (it.size <= 3) it else TripText.split(it.joinToString("\n"), 3, 900) }
    }
    fun toJson(): JSONObject = JSONObject().put("id", id).put("created", created).put("req", req.toJson())
        .put("from", placeJson(from)).put("to", placeJson(to)).put("rideH", rideHours).put("cost", cost.toJson())
        .put("days", JSONArray().apply { days.forEach { put(it.toJson()) } }).put("itin", itinerary).put("ai", aiUsed).put("start", startDate)
        .put("warn", JSONArray(warnings)).put("tips", JSONArray(tips)).put("pack", JSONArray(packing))
        .put("pois", JSONArray().apply { pois.forEach { put(JSONObject().put("k", it.kind).put("n", it.name).put("lat", it.at.lat).put("lon", it.at.lon).put("p", it.phone ?: "").put("t", it.tag)) } })
        .apply { if (route != null) put("route", JSONObject().put("km", route.km).put("h", route.osrmHours).put("line", JSONArray().apply { route.line.forEach { put(JSONArray().put(it.lat).put(it.lon)) } })) }
    companion object {
        private fun placeJson(p: Place) = JSONObject().put("n", p.name).put("d", p.display).put("lat", p.at.lat).put("lon", p.at.lon)
        private fun place(o: JSONObject) = Place(o.optString("n"), o.optString("d"), LatLon(o.optDouble("lat"), o.optDouble("lon")))
        private fun strs(a: JSONArray?) = if (a == null) emptyList() else (0 until a.length()).map { a.optString(it) }
        fun fromJson(o: JSONObject): TripResult {
            val r = o.optJSONObject("route")?.let { ro -> val l = ro.optJSONArray("line") ?: JSONArray()
                RouteInfo(ro.optDouble("km"), ro.optDouble("h"), (0 until l.length()).map { val p = l.getJSONArray(it); LatLon(p.getDouble(0), p.getDouble(1)) }) }
            val pa = o.optJSONArray("pois") ?: JSONArray(); val da = o.optJSONArray("days") ?: JSONArray()
            return TripResult(o.getString("id"), o.optLong("created"), TripRequest.fromJson(o.getJSONObject("req")), place(o.getJSONObject("from")), place(o.getJSONObject("to")), r,
                o.optDouble("rideH", 0.0), TripCost.fromJson(o.getJSONObject("cost")), (0 until da.length()).map { DayPlan.fromJson(da.getJSONObject(it)) },
                (0 until pa.length()).map { val x = pa.getJSONObject(it); Poi(x.optString("k"), x.optString("n"), LatLon(x.optDouble("lat"), x.optDouble("lon")), x.optString("p").ifBlank { null }, x.optString("t")) },
                o.optString("itin"), o.optBoolean("ai"), strs(o.optJSONArray("warn")), strs(o.optJSONArray("tips")), strs(o.optJSONArray("pack")), o.optString("start"))
        }
    }
}

object TripStore {
    private fun dir(c: Context) = File(c.filesDir, "trips/saved").apply { mkdirs() }
    fun save(c: Context, t: TripResult) { File(dir(c), "${t.id}.json").writeText(t.toJson().toString())
        HomeCards.trip(t.id, "${t.from.name} → ${t.to.name}", "≈ ${TripMoney.rs(t.cost.total)} · ${t.days.size} din") }   // v1.24 chat card
    fun list(c: Context): List<TripResult> = (dir(c).listFiles { f -> f.name.endsWith(".json") } ?: emptyArray()).mapNotNull { f -> try { TripResult.fromJson(JSONObject(f.readText())) } catch (_: Exception) { null } }.sortedByDescending { it.created }
    fun get(c: Context, id: String): TripResult? = try { TripResult.fromJson(JSONObject(File(dir(c), "$id.json").readText())) } catch (_: Exception) { null }
    fun delete(c: Context, id: String) = File(dir(c), "$id.json").delete()
    private fun sp(c: Context) = c.getSharedPreferences("trip_settings", Context.MODE_PRIVATE)
    fun rates(c: Context): TripRates = try { TripRates.fromJson(sp(c).getString("rates", null)?.let { JSONObject(it) }) } catch (_: Exception) { TripRates() }
    fun setRates(c: Context, r: TripRates) = sp(c).edit().putString("rates", r.toJson().toString()).apply()
    fun homeCity(c: Context): String = sp(c).getString("home", "")?.ifBlank { null } ?: try { Prefs.city } catch (_: Throwable) { "" }
    fun setHomeCity(c: Context, s: String) = sp(c).edit().putString("home", s.trim()).apply()
}

object TripPlanner {
    /** Offline composer: a sensible plan from route numbers + OSM places, no AI needed. */
    fun offlineItinerary(req: TripRequest, to: String, days: List<DayPlan>, pois: List<Poi>): String {
        val sights = pois.filter { it.kind == "sight" }.map { it.name }.distinct()
        val m = req.mode ?: TripMode.OWN_BIKE
        var si = 0
        return days.joinToString("\n") { d -> when (d.kind) {
            "ride", "back" -> "Din ${d.day}: subah 6 baje nikal${if (m.road) ", har ~2 ghante break" else ""}, ${d.km} km. ${if (d.stopName.isNotBlank()) "Raat ${d.stopName} mein." else "Raste ke town mein sunset se pehle ruko."}"
            else -> { val pick = sights.drop(si).take(3); si += 3
                "Din ${d.day}: $to local — ${if (pick.isNotEmpty()) pick.joinToString(", ") else "market, local khana, viewpoint"}; shaam ko aaraam." }
        } }
    }
    fun publicLinks(t: TripResult): List<Pair<String, String>> = publicLinks(t.req.mode ?: TripMode.TRAIN, t.from.name, t.to.name, t.startDate)
    fun publicLinks(mode: TripMode, from: String, to: String, date: String?): List<Pair<String, String>> = when (mode) {
        TripMode.BUS -> listOf("🚌 redBus pe buses" to TripLinks.redbus(from, to), "🔎 Google pe buses" to "https://www.google.com/search?q=" + URLEncoder.encode("$from to $to bus", "UTF-8"))
        TripMode.TRAIN -> listOf("🚆 Trains ki list" to TripLinks.trains(from, to), "🎫 IRCTC booking" to TripLinks.IRCTC)
        TripMode.FLIGHT -> listOf("✈️ Google Flights" to TripLinks.flights(from, to, date))
        else -> emptyList()
    }

    private fun startDate(offset: Int): String = SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).format(Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, offset) }.time)

    /** Blocking; call off the main thread. [progress] gets short Hinglish status lines. Throws TripError with a message to show. */
    class TripError(msg: String) : Exception(msg)
    fun plan(c: Context?, req0: TripRequest, here: LatLon?, withPois: Boolean = true, progress: (String) -> Unit = {}): TripResult {
        val rates = c?.let { TripStore.rates(it) } ?: TripRates()
        val mode = req0.mode ?: TripMode.OWN_BIKE
        progress("📍 Jagah dhoondh raha hoon (OpenStreetMap)…")
        val home = c?.let { TripStore.homeCity(it) }.orEmpty()
        val from: Place = when {
            req0.from != null -> TripNet.geocode(c, req0.from) ?: throw TripError("\"${req0.from}\" map pe nahi mila. Spelling check karo ya paas ka bada shehar likho.")
            here != null -> Place(TripNet.reverse(here) ?: "Meri location", "Current location", here)
            home.isNotBlank() -> TripNet.geocode(c, home) ?: throw TripError("Home city \"$home\" nahi mili. Trip Planner settings mein theek karo.")
            else -> throw TripError("Kahan se shuru karoge? Shuruaat ka shehar likho (ya settings mein home city daalo).")
        }
        val to = TripNet.geocode(c, req0.to ?: throw TripError("Kahan jaana hai?")) ?: throw TripError("\"${req0.to}\" map pe nahi mila. Spelling check karo.")
        var req = req0.copy(from = from.name, to = to.name, mode = req0.mode ?: TripMode.OWN_BIKE)
        progress("🛣️ Route nikal raha hoon (OSRM)…")
        val route = try { TripNet.route(from.at, to.at) } catch (e: Exception) { null }
        val warnings = ArrayList<String>()
        val roadRoute = route ?: run {
            val km = TripGeo.haversineKm(from.at, to.at) * 1.3
            warnings.add("Road route server abhi nahi mila, seedhi doori ×1.3 se andaza (${km.toInt()} km).")
            RouteInfo(km, km / 50.0, listOf(from.at, to.at))
        }
        // v1.62: days not said → worked out from the real route (never a form question)
        if (req.days == null) req = req.copy(days = TripDays.autoDays(roadRoute, mode, rates))
        val hours = if (mode.road) TripMath.totalHours(roadRoute, mode, rates) else roadRoute.osrmHours
        val split = if (mode.road) TripDays.split(req, from.name, to.name, roadRoute, rates) else {
            val d = (req.days ?: 1).coerceAtLeast(1)
            DaySplit((1..d).map { i -> when (i) { 1 -> DayPlan(1, "ride", "${mode.label} se ${to.name} pahuncho", roadRoute.km.toInt(), 0.0, to.at, to.name)
                d -> if (d > 1) DayPlan(i, "back", "${mode.label} se wapas ${from.name}", roadRoute.km.toInt(), 0.0, from.at, from.name) else DayPlan(i, "explore", "${to.name} ghumo", stop = to.at, stopName = to.name)
                else -> DayPlan(i, "explore", "${to.name} ghumo (din ${i - 1})", stop = to.at, stopName = to.name) } }, 1, null)
        }
        split.warning?.let { warnings.add(it) }
        if (mode == TripMode.RENT_SCOOTY && roadRoute.km > 250) warnings.add("Scooty se ${roadRoute.km.toInt()} km thakaane wala hai. Bus/train se jaake ${to.name} mein scooty kiraye pe lena sasta aur safe.")
        if (mode.road) {
            progress("🏨 Raat ke stop ke naam…")
            split.days.filter { it.stopName.isBlank() && it.stop != null }.take(4).forEach { d -> d.stopName = TripNet.reverse(d.stop!!) ?: "raste ka town (~${d.km} km pe)" }
        }
        val pois = if (withPois) {
            progress("⛽ Petrol pump, hotel, ${if (mode.rental) "rental dukaan, " else ""}ghumne ki jagah (Overpass, free server slow ho sakta hai)…")
            fetchPois(mode, roadRoute, split.days, from, to).also { if (it.isEmpty()) warnings.add(POI_WARN) }
        } else emptyList()
        progress("🌦️ Mausam (Open-Meteo)…")
        val start = startDate(req.startOffsetDays)
        var minT: Double? = null; var maxT: Double? = null; var rain: Int? = null
        try {
            // weather where he actually is each day: the night stop of a ride day, the destination on explore days
            val byPlace = HashMap<String, Map<String, TripNet.DayWeather>>()
            fun at(p: LatLon): Map<String, TripNet.DayWeather> = byPlace.getOrPut(String.format(Locale.ROOT, "%.1f,%.1f", p.lat, p.lon)) {
                if (byPlace.size >= 4) emptyMap() else try { TripNet.daily(p).associateBy { it.date } } catch (_: Exception) { emptyMap() } }
            val cal = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, req.startOffsetDays) }
            val fmt = SimpleDateFormat("yyyy-MM-dd", Locale.ROOT)
            split.days.forEach { d -> val date = fmt.format(cal.time); cal.add(Calendar.DAY_OF_YEAR, 1)
                (at(d.stop ?: to.at)[date] ?: at(to.at)[date])?.let { w -> d.weather = "${Weather.describe(w.code, false)} ${w.min.toInt()}–${w.max.toInt()}°C${if (w.rain >= 30) ", baarish ${w.rain}%" else ""}"
                    minT = minOf(minT ?: 99.0, w.min); maxT = maxOf(maxT ?: -99.0, w.max); rain = maxOf(rain ?: 0, w.rain) } }
            if (split.days.none { it.weather.isNotBlank() }) warnings.add("Mausam sirf 16 din aage tak milta hai; trip ke paas dobara dekho.")
        } catch (_: Exception) { warnings.add("Mausam abhi nahi mila (internet).") }
        val cost = TripMath.cost(req, roadRoute.km, rates)
        cost.warning()?.let { /* shown on the cost card */ }
        progress("📝 Din-wise plan likh raha hoon…")
        val offline = offlineItinerary(req, to.name, split.days, pois)
        var ai = false
        val itinerary = try { aiItinerary(req, from.name, to.name, roadRoute, hours, split, pois)?.also { ai = true } ?: offline } catch (_: Exception) { offline }
        return TripResult("t" + System.currentTimeMillis().toString(36), System.currentTimeMillis(), req, from, to, route ?: roadRoute, hours, cost, split.days, pois,
            itinerary, ai, warnings, TripTips.safety(mode, to.name), TripTips.packing(mode, minT, maxT, rain, to.name), start)
    }

    const val POI_WARN = "Raste ke petrol pump/hotel ki list abhi nahi aayi (free map server busy). Maps mein search buttons diye hain."
    private fun fetchPois(mode: TripMode, route: RouteInfo, days: List<DayPlan>, from: Place, to: Place): List<Poi> {
        val nights = days.filter { it.kind != "explore" && it.stop != null && it.stopName != from.name }.mapNotNull { it.stop }.take(3)
        return try { TripNet.pois(if (mode.road) route else RouteInfo(0.0, 0.0, emptyList()), nights, to.at, from.at, mode.rental) } catch (_: Exception) { emptyList() }
    }
    /** Second step for the screen: the plan shows first, places arrive when the slow free server answers. */
    fun addPois(t: TripResult): TripResult {
        val mode = t.req.mode ?: TripMode.OWN_BIKE
        val pois = fetchPois(mode, t.route ?: RouteInfo(0.0, 0.0, emptyList()), t.days, t.from, t.to)
        val warn = t.warnings.filter { it != POI_WARN } + (if (pois.isEmpty()) listOf(POI_WARN) else emptyList())
        return t.copy(pois = pois, warnings = warn, itinerary = if (t.aiUsed) t.itinerary else offlineItinerary(t.req, t.to.name, t.days, pois))
    }

    /** Gemini, only when a key exists and the free quota guard says there is room; grounded with OSRM numbers. Null = use offline. */
    private fun aiItinerary(req: TripRequest, from: String, to: String, route: RouteInfo, hours: Double, split: DaySplit, pois: List<Poi>): String? {
        if (try { Prefs.apiKey.isBlank() } catch (_: Throwable) { true }) return null
        val models = Gemini.CHAT_MODELS
        if (BrainEngine.meter.remaining(models) <= 3) return null
        val m = req.mode ?: TripMode.OWN_BIKE
        val facts = buildString {
            append("Trip: $from to $to, mode ${m.label}, ${req.days} days, ${req.people} people, budget ${req.budget ?: "not given"}.\n")
            append("Road route (OSRM): ${route.km.toInt()} km one-way, realistic ${TripMath.hm(hours)} incl. breaks.\n")
            split.days.forEach { append("Day ${it.day}: ${it.kind} ${it.title} ${if (it.km > 0) "${it.km} km" else ""} night=${it.stopName} weather=${it.weather}\n") }
            val s = pois.filter { it.kind == "sight" }.take(12).joinToString(", ") { it.name }
            if (s.isNotBlank()) append("Sights near $to from OpenStreetMap: $s\n")
        }
        val system = "You are Karen, an Indian trip planner. Write a day-wise plan in casual Hinglish (Roman script), max 900 characters, one line per day starting 'Din N:'. " +
            "Use ONLY the given distances/days (never invent km or prices), suggest start time, 2-3 sights, local food, and night stay area. No markdown, no bullets."
        val out = com.nishant.jarvis.os.KarenAi.raw("tripnet", system, facts, models, 700, 0.6, null).trim()
        BrainEngine.meter.call(models.first())
        return out.takeIf { it.contains("Din", true) && it.length > 60 }?.take(1400)
    }
}
