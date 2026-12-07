package com.nishant.jarvis

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.math.abs

/** v1.47 JARVIS Earth — pure parts. org.json is a stub on the plain JVM → Robolectric runner. Fixtures = real answers recorded from each free service on Oct 31 2026. */
@org.junit.runner.RunWith(org.robolectric.RobolectricTestRunner::class)
@org.robolectric.annotation.Config(sdk = [34])
class EarthTest {
    private fun fx(n: String): String = (javaClass.classLoader!!.getResourceAsStream("earth/$n") ?: File("src/test/resources/earth/$n").inputStream()).bufferedReader().use { it.readText() }
    private fun report(name: String, text: String) { try { File("/tmp/earth/reports").mkdirs(); File("/tmp/earth/reports/$name").writeText(text) } catch (_: Exception) {} }
    private fun lonDiff(a: Double, b: Double) = abs(((a - b + 540) % 360) - 180)

    // ------------------------------------------------------------------ search
    @Test fun photonParsing() {
        val l = EarthSearch.parsePhoton(fx("photon_india_gate.json"))
        assertTrue(l.isNotEmpty()); val g = l.first()
        assertEquals("India Gate", g.name); assertEquals(28.613, g.lat, 0.01); assertEquals(77.229, g.lon, 0.01); assertTrue(g.sub, g.sub.contains("Delhi")); assertEquals("photon", g.src)
        val taj = EarthSearch.rank(EarthSearch.parsePhoton(fx("photon_taj.json")), "Taj Mahal").first()
        assertEquals("Taj Mahal", taj.name); assertEquals(27.175, taj.lat, 0.02); assertEquals(78.042, taj.lon, 0.02)
        assertTrue(EarthSearch.parsePhoton(fx("photon_empty.json")).isEmpty())
        assertTrue(EarthSearch.parsePhoton("<html>502</html>").isEmpty()); assertTrue(EarthSearch.parsePhoton(null).isEmpty())
        // generic words are pulled to his area: unbiased → New Delhi station; biased → Roorkee
        assertTrue(EarthSearch.parsePhoton(fx("photon_station_roorkee_biased.json")).first().name.contains("Roorkee"))
        assertTrue(EarthSearch.photonUrl("station", 29.866, 77.89).let { it.contains("q=railway+station") && it.contains("location_bias_scale=0.1") })
        assertFalse(EarthSearch.photonUrl("Taj Mahal", 29.866, 77.89).contains("location_bias_scale"))
        assertTrue(EarthSearch.generic("hospital")); assertFalse(EarthSearch.generic("taj mahal"))
    }
    @Test fun nominatimParsingAndFallback() {
        val n = EarthSearch.parseNominatim(fx("nominatim_taj.json"))
        assertTrue(n.isNotEmpty()); assertEquals("Taj Mahal", n.first().name); assertEquals(27.175, n.first().lat, 0.02); assertEquals("nominatim", n.first().src)
        // Photon down → Nominatim answers; Photon empty → Nominatim too
        val calls = ArrayList<String>()
        val hit = EarthSearch.find("Taj Mahal", null, null) { u -> calls += u; if (u.contains("photon")) null else fx("nominatim_taj.json") }
        assertEquals("Taj Mahal", hit.first().name); assertTrue(calls.size == 2 && calls[1].contains("nominatim") && calls[1].contains("format=jsonv2"))
        val hit2 = EarthSearch.find("Taj Mahal", null, null) { u -> if (u.contains("photon")) fx("photon_taj.json") else throw AssertionError("no Nominatim when Photon answered") }
        assertEquals("Taj Mahal", hit2.first().name)
        assertEquals(16.2, EarthSearch.zoomFor(EPlace("x", "", 0.0, 0.0, "house")), 0.01); assertEquals(11.5, EarthSearch.zoomFor(EPlace("x", "", 0.0, 0.0, "city")), 0.01)
    }

    // ------------------------------------------------------------------ routes
    @Test fun osrmParsingAllModes() {
        val car = EarthRoute.parseOsrm(fx("osrm_car_delhi.json"), "car")!!
        assertTrue(car.distanceM in 2000.0..7000.0); assertTrue(car.durationS in 120.0..1500.0); assertTrue(car.coords.size > 20); assertTrue(car.steps.first().type.startsWith("depart")); assertTrue(car.steps.last().type.startsWith("arrive"))
        assertEquals(77.2295, car.coords.first()[0], 0.01); assertEquals(28.6129, car.coords.first()[1], 0.01)   // snapped to the nearest road
        val foot = EarthRoute.parseOsrm(fx("fossgis_foot_delhi.json"), "foot")!!; val bike = EarthRoute.parseOsrm(fx("fossgis_bike_delhi.json"), "bike")!!
        assertTrue("walking slower than cycling slower than car", foot.durationS > bike.durationS && bike.durationS > car.durationS * 0.8)
        assertNull(EarthRoute.parseOsrm(fx("osrm_noroute.json"), "car")); assertNull(EarthRoute.parseOsrm("Too Many Requests", "car"))
        report("routes.txt", listOf(car, bike, foot).joinToString("\n") { "${it.mode}: ${EarthRoute.dist(it.distanceM)} · ${EarthRoute.dur(it.durationS)} · ${it.coords.size} pts · ${it.steps.size} steps" } +
            "\n\n" + car.steps.joinToString("\n") { EarthRoute.step(it) } + "\n\nspoken: " + EarthRoute.spoken(car, "India Gate", "Connaught Place"))
    }
    @Test fun routeUrlsFallbackAndText() {
        val a = EPlace("A", "", 28.6129, 77.2295); val b = EPlace("B", "", 28.6315, 77.2167)
        assertTrue(EarthRoute.url("car", a, b).startsWith("https://router.project-osrm.org/route/v1/driving/77.22950,28.61290;77.21670,28.63150?"))
        assertTrue(EarthRoute.url("foot", a, b).startsWith("https://routing.openstreetmap.de/routed-foot/"))
        assertTrue(EarthRoute.url("bike", a, b).startsWith("https://routing.openstreetmap.de/routed-bike/"))
        val seen = ArrayList<String>()
        val r = EarthRoute.find("car", a, b) { u -> seen += u; if (u.contains("project-osrm")) "<html>429</html>" else fx("osrm_car_delhi.json") }
        assertNotNull(r); assertEquals("fossgis", r!!.src); assertTrue(seen[1].contains("routed-car"))
        assertEquals("4.8 km", EarthRoute.dist(4760.0)); assertEquals("850 m", EarthRoute.dist(847.0)); assertEquals("12 km", EarthRoute.dist(12_400.0))
        assertEquals("8 min", EarthRoute.dur(450.0)); assertEquals("1 ghante 25 min", EarthRoute.dur(5100.0)); assertEquals("1 min", EarthRoute.dur(5.0))
        assertEquals("foot", EarthRoute.modeOf("station paidal kaise jaun")); assertEquals("bike", EarthRoute.modeOf("cycle se rasta")); assertEquals("car", EarthRoute.modeOf("bike se rasta"))
        assertEquals("Left — Rajpath (200 m)", EarthRoute.step(EStep("turn left", "Rajpath", 200.0)))
        assertTrue(EarthRoute.navUri(28.6, 77.2, "foot").endsWith("&mode=w")); assertTrue(EarthRoute.webUri(28.6, 77.2, "car").contains("travelmode=driving"))
    }

    // ------------------------------------------------------------------ layers / styles
    @Test fun layerConfig() {
        val cases = mapOf(
            "satellite on karo" to EarthLayers.Pick("style", "satellite"), "satellite band karo" to EarthLayers.Pick("style", "map"), "raat wala map dikhao" to EarthLayers.Pick("style", "night"),
            "holo style" to EarthLayers.Pick("style", "holo"), "normal map" to EarthLayers.Pick("style", "map"), "pahad dikhao" to EarthLayers.Pick("layer", "terrain"),
            "terrain band karo" to EarthLayers.Pick("layer", "terrain", false), "baarish dikhao" to EarthLayers.Pick("layer", "rain"), "3d buildings hatao" to EarthLayers.Pick("layer", "buildings", false),
            "raat ki roshni dikhao" to EarthLayers.Pick("layer", "nightlights"), "iss dikhao" to EarthLayers.Pick("layer", "iss"), "flights band" to EarthLayers.Pick("layer", "flights", false),
            "bhukamp dikhao" to EarthLayers.Pick("layer", "quakes"), "mausam on" to EarthLayers.Pick("layer", "weather"), "din raat line dikhao" to EarthLayers.Pick("layer", "daynight"), "lite mode on" to EarthLayers.Pick("layer", "lite"))
        for ((p, want) in cases) assertEquals(p, want, EarthLayers.parse(p))
        assertNull(EarthLayers.parse("aaj kya hai"))
        assertEquals("E.setStyle(\"satellite\")", EarthLayers.js(EarthLayers.Pick("style", "satellite"))); assertEquals("E.setLayer(\"rain\",false)", EarthLayers.js(EarthLayers.Pick("layer", "rain", false)))
        var c = EarthLayers.Cfg(); assertEquals(EarthLayers.DEFAULT_ON, c.on)
        c = c.apply(EarthLayers.Pick("style", "night")).apply(EarthLayers.Pick("layer", "terrain")).apply(EarthLayers.Pick("layer", "iss", false))
        val back = EarthLayers.Cfg.parse(c.json()); assertEquals(c, back); assertEquals("night", back.style); assertTrue("terrain" in back.on); assertFalse("iss" in back.on)
        assertEquals(EarthLayers.Cfg(), EarthLayers.Cfg.parse("garbage")); assertEquals("map", EarthLayers.Cfg.parse("{\"style\":\"evil\",\"layers\":{}}").style)
        assertTrue(EarthLayers.said(EarthLayers.Pick("style", "satellite")).contains("ghar-ghar jitna nahi"))
        // RainViewer: newest past frame; the source maxzoom honours their 2026 cap
        val rain = EarthJs.parseRain(fx("rainviewer.json"))!!; assertEquals("https://tilecache.rainviewer.com", rain.first); assertTrue(rain.second.startsWith("/v2/radar/"))
        assertEquals(7, EarthPolicy.RAIN_MAX_ZOOM); assertNull(EarthJs.parseRain("{}"))
        val start = EarthJs.start(back, lite = true); assertTrue(start.startsWith("E.start({")); assertTrue(start.contains("\"lite\":true")); assertTrue(start.contains("E.setLayer(\"terrain\",true)"))
    }
    @Test fun mapPageHonoursTheSameConfig() {
        // the JS page and Kotlin agree on ids: every style/layer Kotlin can send exists in earth.js / earth.html
        val js = File("src/main/assets/earth/earth.js").takeIf { it.exists() }?.readText() ?: return
        val html = File("src/main/assets/earth/earth.html").readText()
        for (s in EarthLayers.STYLES) assertTrue(s, html.contains("data-style=\"$s\""))
        for (l in EarthLayers.LAYERS) { assertTrue(l, html.contains("data-layer=\"$l\"")); assertTrue(l, js.contains("case '$l'")) }
        assertTrue(js.contains("maxzoom: 7")); assertTrue(html.contains("ghar-ghar jitna nahi")); assertTrue(html.contains("Live traffic free mein nahi"))
        for (src in listOf("tiles.maps.eox.at", "elevation-tiles-prod/terrarium", "VIIRS_Black_Marble", "photon.komoot.io", "router.project-osrm.org", "routing.openstreetmap.de")) assertTrue(src, js.contains(src))
        assertTrue(File("src/main/assets/earth/liberty.json").readText().contains("tiles.openfreemap.org"))
    }

    // ------------------------------------------------------------------ sun / day-night
    @Test fun subsolarPointMatchesEphemeris() {
        val refs = listOf(
            Triple(1782043200000L, 23.438, 0.454),   // 2026/06/21 12:00:00 UTC (PyEphem)
            Triple(1774017960000L, 0.000, -39.649),   // 2026/03/20 14:46:00 UTC (PyEphem)
            Triple(1793448000000L, -14.200, -4.098),   // 2026/10/31 12:00:00 UTC (PyEphem)
            Triple(1797832800000L, -23.436, 89.485),   // 2026/12/21 06:00:00 UTC (PyEphem)
            Triple(1800037800000L, -21.061, -95.145),   // 2027/01/15 18:30:00 UTC (PyEphem)
        )
        val out = StringBuilder()
        for ((ms, dec, lon) in refs) {
            val (d, l) = EarthSun.subsolar(ms)
            out.append("$ms dec ${"%.3f".format(d)} (ref $dec) lon ${"%.3f".format(l)} (ref $lon)\n")
            assertEquals("declination @$ms", dec, d, 0.15); assertTrue("lon @$ms $l vs $lon", lonDiff(l, lon) < 0.3)
        }
        report("sun.txt", out.toString())
    }
    @Test fun terminatorAndNight() {
        val oct31_1830ist = 1793451600000L   // 2026-10-31 13:00 UTC
        assertTrue("Delhi 6:30 PM IST is night", EarthSun.isNight(28.61, 77.21, oct31_1830ist))
        assertFalse("Delhi 11:30 AM IST is day", EarthSun.isNight(28.61, 77.21, oct31_1830ist - 7 * 3_600_000L))
        assertFalse("London 1 PM is day", EarthSun.isNight(51.5, -0.12, oct31_1830ist))
        val ring = EarthSun.nightRing(oct31_1830ist)
        assertEquals(181 + 3, ring.size); assertTrue(ring.first().contentEquals(ring.last()))
        assertEquals("Oct (southern-summer sun) → night side closes at the north pole", 85.0, ring[ring.size - 2][1], 1e-9)
        // every terminator point has the sun on the horizon (±1°)
        for (p in ring.dropLast(3).filter { abs(it[1]) < 84 }) assertEquals(0.0, EarthSun.elevation(p[1], p[0], oct31_1830ist), 1.0)
        val gj = JSONObject(EarthSun.geojson(oct31_1830ist)); assertEquals("Polygon", gj.getJSONArray("features").getJSONObject(0).getJSONObject("geometry").getString("type"))
        // June: night side closes at the south pole
        assertEquals(-85.0, EarthSun.nightRing(1782043200000L).let { it[it.size - 2][1] }, 1e-9)
    }
    @Test fun earthJsAndKotlinSunAgree() {
        // the same almanac lives in earth.js (for the page's own refresh); compare the source constants
        val js = File("src/main/assets/earth/earth.js").takeIf { it.exists() }?.readText() ?: return
        for (k in listOf("357.529", "0.98560028", "280.459", "0.98564736", "1.915", "0.020", "23.439", "0.00000036", "18.697374558", "24.06570982441908")) assertTrue(k, js.contains(k))
    }

    // ------------------------------------------------------------------ ISS (SGP4 bridge)
    @Test fun issGroundTrackFromSgp4() {
        val t = fx("iss_tle.txt").trim().lines(); val tle = Tle.parse(t.joinToString("\n"))!!
        val refs = listOf(
            Triple(1793451501000L, -38.016, -30.820),
            Triple(1793452101000L, -51.611, 19.153),
            Triple(1793453301000L, -9.389, 95.764),
            Triple(1793455101000L, 49.393, -151.859),
        )
        val out = StringBuilder()
        for ((ms, lat, lon) in refs) { val (la, lo) = EarthIss.now(tle, ms); out.append("$ms ${"%.3f %.3f".format(la, lo)} ref $lat $lon\n")
            assertEquals("lat @$ms", lat, la, 0.5); assertTrue("lon @$ms $lo vs $lon", lonDiff(lo, lon) < 0.6) }
        val t0 = refs[0].first
        val tr = EarthIss.track(tle, t0)
        assertEquals(40 + 95 + 1, tr.size)
        assertTrue(tr.all { abs(it[1]) <= 52.0 })
        // continuous: ISS ground speed ≈ 7.2 km/s → ≈ 430 km per 60 s step
        for (i in 1 until tr.size) { val d = RadarGeo.distanceKm(tr[i][1], tr[i][0], tr[i - 1][1], tr[i - 1][0]); assertTrue("step $i $d km", d in 380.0..480.0) }
        val js = EarthIss.js(10.0, 20.0, 420.0, 27600.0, tr, "Aaj 7:42 PM")
        assertTrue(js.startsWith("E.setIss({")); val o = JSONObject(js.removePrefix("E.setIss(").removeSuffix(")"))
        assertEquals(tr.size, o.getJSONArray("track").length()); assertEquals("Aaj 7:42 PM", o.getString("pass"))
        report("iss.txt", out.toString())
    }

    // ------------------------------------------------------------------ JS calls + asset origin + policy
    @Test fun jsCallsAreValidJson() {
        val p = EPlace("Taj \"Mahal\"", "Agra, UP", 27.175, 78.042, "attraction", "photon")
        val c = EarthJs.place(p); assertTrue(c.startsWith("E.showPlace(")); assertEquals("Taj \"Mahal\"", JSONObject(c.removePrefix("E.showPlace(").removeSuffix(")")).getString("name"))
        val s = EarthJs.search(3, listOf(p)); val arg = s.removePrefix("E.searchResult(3,").removeSuffix(")"); assertEquals(1, JSONArray(JSONArray("[$arg]").getString(0)).length())
        val r = EarthRoute.parseOsrm(fx("osrm_car_delhi.json"), "car")!!
        val rc = EarthJs.route(r, EPlace("India Gate", "", 28.6129, 77.2295), EPlace("Connaught Place", "", 28.6315, 77.2167)); assertTrue(rc.startsWith("E.showRoute({"))
        assertTrue(EarthJs.routeResult(4, null).endsWith("\"null\")"))
        val q = RadarParse.usgs(fx("usgs_day.json")); val qj = EarthJs.quakes(q); assertEquals(q.size, JSONArray(qj.removePrefix("E.setQuakes(").removeSuffix(")")).length())
        try { File("/tmp/earth/jsfixtures").mkdirs(); File("/tmp/earth/jsfixtures/route_car.js").writeText(rc); File("/tmp/earth/jsfixtures/quakes.js").writeText(qj)
            val tle = Tle.parse(fx("iss_tle.txt").trim())!!; val now = System.currentTimeMillis(); val (la, lo) = EarthIss.now(tle, now)
            File("/tmp/earth/jsfixtures/iss.js").writeText(EarthIss.js(la, lo, 420.0, 27600.0, EarthIss.track(tle, now), null))
            File("/tmp/earth/jsfixtures/daynight.js").writeText(EarthJs.dayNight(now))
            val foot = EarthRoute.parseOsrm(fx("fossgis_foot_delhi.json"), "foot")!!
            File("/tmp/earth/jsfixtures/route_foot.js").writeText(EarthJs.route(foot, EPlace("India Gate", "", 28.6129, 77.2295), EPlace("Connaught Place", "", 28.6315, 77.2167)))
            File("/tmp/earth/jsfixtures/place_taj.js").writeText(EarthJs.place(EarthSearch.rank(EarthSearch.parsePhoton(fx("photon_taj.json")), "Taj Mahal").first()))
        } catch (_: Exception) {}
    }
    @Test fun assetOriginIsLockedDown() {
        assertEquals("earth/earth.html", EarthActivity.assetFor("https://appassets.androidplatform.net/earth/earth.html"))
        assertEquals("earth/maplibre-gl.js", EarthActivity.assetFor("https://appassets.androidplatform.net/earth/maplibre-gl.js?v=1"))
        assertNull(EarthActivity.assetFor("https://appassets.androidplatform.net/earth/../shared_prefs/x.xml"))
        assertNull(EarthActivity.assetFor("https://appassets.androidplatform.net/radar/radar.html"))
        assertNull(EarthActivity.assetFor("https://evil.example/earth/earth.html"))
        assertEquals("application/javascript", EarthActivity.mime("earth/earth.js"))
    }
    @Test fun rateGateKeepsOneSecond() {
        EarthNet.clearForTests(); var now = 1_000_000L; val slept = ArrayList<Long>()
        EarthNet.sleeper = { slept += it; now += it }
        EarthNet.gate("nominatim.openstreetmap.org") { now }; EarthNet.gate("nominatim.openstreetmap.org") { now }; now += 300; EarthNet.gate("nominatim.openstreetmap.org") { now }
        EarthNet.gate("photon.komoot.io") { now }
        assertEquals(listOf(1100L, 800L), slept)
        EarthNet.sleeper = { Thread.sleep(it) }
        // cache: same URL twice → one network call
        EarthNet.clearForTests(); var n = 0; val old = EarthNet.http; EarthNet.http = { n++; "x" }; EarthNet.sleeper = {}
        EarthNet.cached("https://photon.komoot.io/api/?q=a"); EarthNet.cached("https://photon.komoot.io/api/?q=a"); assertEquals(1, n)
        EarthNet.http = old; EarthNet.sleeper = { Thread.sleep(it) }; EarthNet.clearForTests()
        assertTrue(EarthPolicy.UA.contains("JARVIS-Android/1.47"))
        val delhi = EarthPolicy.tileCount(28.40, 76.84, 28.88, 77.35, 10, 14); assertTrue("Delhi z10–14 = $delhi tiles", delhi in 300..3000)
    }
}
