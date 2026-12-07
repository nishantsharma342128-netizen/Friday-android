package com.nishant.jarvis

import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.util.TimeZone
import kotlin.math.abs
import kotlin.math.sqrt

/** v1.29 Part 4: Orbital Radar — ISS pass (TLE + SGP4, checked against the reference sgp4/skyfield libraries), weather, flights, official cams, tap-to-explain, voice. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class V129RadarTest {
    private fun fx(n: String) = File("src/test/resources/v129/$n").readText()
    private val tle get() = Tle.parse(fx("iss_tle.txt"))!!

    @Test fun tleParseAndChecksum() {
        val t = tle; assertEquals("ISS (ZARYA)", t.name); assertTrue(t.l1.startsWith("1 25544"))
        assertNull(Tle.parse(fx("iss_tle.txt").replace(" 9990", " 9991")))   // checksum broken
        assertNull(Tle.parse("<html>rate limited</html>"))
        assertEquals(Sgp4.jday(2026, 1, 0) + 301.59601386, t.epochJd, 1e-9)
    }

    /** Reference: python sgp4 2.x (Vallado), WGS72, same TLE — TEME km. */
    @Test fun sgp4MatchesReference() {
        val sg = Sgp4(tle)
        val ref = listOf(0.0 to doubleArrayOf(6794.594, -9.751, -0.004), 60.0 to doubleArrayOf(-4152.711, -3332.032, -4232.378), 360.0 to doubleArrayOf(4741.817, -3090.771, -3762.598),
            1440.0 to doubleArrayOf(-6779.037, 557.591, -49.503), 4320.0 to doubleArrayOf(-6599.547, 1642.7, -143.198))
        for ((tm, r) in ref) { val p = sg.pos(tm); val d = sqrt((p[0] - r[0]) * (p[0] - r[0]) + (p[1] - r[1]) * (p[1] - r[1]) + (p[2] - r[2]) * (p[2] - r[2]))
            assertTrue("t=$tm off by $d km", d < 0.05) }
    }

    /** Reference: skyfield find_events (Delhi, >10°) from 29 Oct 2026 18:00 UTC — culmination time + max elevation. */
    @Test fun passesMatchSkyfield() {
        val from = 1793296800000L
        val list = IssPasses.find(tle, 28.61, 77.21, from, hours = 72)
        val ref = listOf(1793298111396L to 25.57, 1793321742959L to 14.91, 1793327557559L to 38.25, 1793381655424L to 48.33, 1793411108489L to 83.51, 1793465202798L to 79.0,
            1793494655027L to 46.25, 1793548753101L to 35.79, 1793554566237L to 15.2)
        assertEquals(list.joinToString { "${it.maxMs}/${it.maxEl}" }, ref.size, list.size)
        for ((p, r) in list.zip(ref)) { assertTrue("max time ${p.maxMs} vs ${r.first}", abs(p.maxMs - r.first) < 15_000); assertEquals(r.second, p.maxEl, 0.5)
            assertTrue(p.startMs < p.maxMs && p.maxMs < p.endMs && p.minutes in 2..12) }
        for (p in list.filter { it.visible }) assertTrue(Sky.sunElevation(Sgp4.jdOf(p.maxMs), 28.61, 77.21) < -6)
        val txt = IssPasses.text(list[0], from, TimeZone.getTimeZone("Asia/Kolkata"))
        assertTrue(txt, txt.startsWith("Aaj raat 11:4") && txt.contains("26° oonchai") && txt.contains(" se "))
        assertTrue(IssPasses.spoken(list[0], from).startsWith("ISS agli baar Aaj raat"))
        assertEquals("North-West", Sky.compass(315.0)); assertEquals("South", Sky.compass(181.0))
    }

    @Test fun weatherFlightsCams() {
        val w = RadarWx.parse(fx("openmeteo_multi.json"), RadarWx.CITIES.take(2))
        assertEquals(2, w.size); assertEquals("Delhi", w[0].city.name); assertTrue(w[0].tempC in -10.0..50.0)
        assertTrue(RadarWx.url(RadarWx.CITIES).contains("latitude=28.61,19.08"))
        assertEquals("⛈️", RadarWx.emoji(95)); assertEquals("kohra (fog)", RadarWx.words(45))
        val f = RadarFlights.parseAdsb(fx("adsblol_delhi.json")); assertEquals(12, f.size)
        val ai = f.first { it.call == "AIC3MF" }; assertEquals("VT-TNW", ai.reg); assertEquals(29025, ai.altFt); assertEquals("Air India", RadarFlights.airline(ai.call))
        assertTrue(RadarExplain.flight(ai).contains("flight AIC3MF (Air India)") && RadarExplain.flight(ai).contains("29,025 feet"))
        val os = RadarFlights.parseOpenSky("""{"time":1,"states":[["800abc","IGO6E21 ","India",1,1,77.1,28.5,10000.0,false,230.0,90.0,0,null,10200,"",false,0],["800abd","X","India",1,1,77.2,28.6,null,true,0,0,0,null,0,"",false,0]]}""")
        assertEquals(2, os.size); assertEquals(1, RadarFlights.merge(listOf(os)).size); assertEquals(32810, os[0].altFt)
        assertEquals("https://api.adsb.lol/v2/lat/28.56/lon/77.10/dist/250", RadarFlights.adsbLol(28.56, 77.10, 400))
        // cams: only the curated official/public list; each has a source line and plays in-app
        assertEquals(8, RadarCams.ALL.size)
        for (c in RadarCams.ALL) { assertTrue(c.who.isNotBlank() && (c.channelId.startsWith("UC") || c.handle.startsWith("@")))
            assertTrue(RadarCams.watchUrl(c).startsWith("https://www.youtube.com/")) }
        assertTrue(RadarCams.embedHtml(RadarCams.ALL[0]).contains("embed/live_stream?channel=UCS2Y83GD-fc7qqgNW5uj41g") && RadarCams.embedHtml(RadarCams.ALL[0]).contains("referrerpolicy"))
        assertTrue(RadarCams.embedHtml(RadarCams.ALL.first { it.id == "sgpc" }).contains("YouTube mein kholo"))
    }

    @Test fun voiceAndPlaces() {
        assertEquals(RadarCmd.Cmd.Pass, RadarCmd.parse("JARVIS, ISS kab dikhega"))
        assertEquals(RadarCmd.Cmd.Pass, RadarCmd.parse("ISS mere upar se kab guzrega"))
        assertTrue(RadarCmd.parse("ISS kahan hai") is RadarCmd.Cmd.Open)
        assertEquals(RadarCmd.Cmd.Explain, RadarCmd.parse("JARVIS ye kya hai", radarOpen = true))
        assertNull(RadarCmd.parse("ye kya hai", radarOpen = false))
        assertEquals(RadarCmd.Cmd.Layer("flights", true), RadarCmd.parse("flights dikha", radarOpen = true))
        assertEquals(RadarCmd.Cmd.Layer("weather", false), RadarCmd.parse("mausam hata do", radarOpen = true))
        assertEquals(RadarCmd.Cmd.Layer("cams", true), RadarCmd.parse("radar pe live cams dikha"))
        assertEquals(RadarCmd.Cmd.Open(RadarCmd.Focus.ALL, place = "me"), RadarCmd.parse("mera shahar dikha", radarOpen = true))
        assertEquals(RadarPlace.DEFAULT.name, RadarPlace.resolve("new delhi") { null }!!.name)
        val geo = RadarPlace.resolve("Indore") { u -> assertTrue(u.contains("name=Indore")); """{"results":[{"name":"Indore","latitude":22.71792,"longitude":75.8333}]}""" }
        assertEquals(22.718, geo!!.lat, 0.01)
        assertNull(RadarPlace.resolve("") { "x" })
        assertEquals(5, RadarExplain.GUIDE.size)
        assertTrue(RadarExplain.quake(Quake("q", 6.4, "120 km W of Easter Island", 1, -27.0, -110.0, 10.0, "")).contains("strong bhukamp"))
    }
}
