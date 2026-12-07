package com.nishant.jarvis

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** v1.19: trip parser (Hinglish), route/cost maths, fixture parsing (no network), links, budget warning, WhatsApp split, live rates. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class V119TripTest {
    private fun fx(name: String) = javaClass.getResource("/trip/$name")!!.readText()
    private fun p(s: String) = TripParser.parse(s)

    private data class Exp(val text: String, val from: String?, val to: String?, val mode: TripMode?, val days: Int?, val budget: Int? = null, val people: Int? = null, val asks: String? = null)

    @Test fun parsesHinglishTripRequests() {
        val cases = listOf(
            Exp("Manali trip plan kar bike se 3 din 8000 budget", null, "Manali", TripMode.OWN_BIKE, 3, 8000),
            Exp("Jaipur jana hai kiraye ki gaadi se", null, "Jaipur", TripMode.RENT_ANY, null, asks = "mode"),
            Exp("Delhi se Manali bike se 3 din", "Delhi", "Manali", TripMode.OWN_BIKE, 3),
            Exp("goa jana hai train se 5 din 15k budget", null, "Goa", TripMode.TRAIN, 5, 15000),
            Exp("Rishikesh ka trip bana apni car se 2 din 4 log", null, "Rishikesh", TripMode.OWN_CAR, 2, people = 4),
            Exp("Udaipur rent pe scooty leke 3 din", null, "Udaipur", TripMode.RENT_SCOOTY, 3),
            Exp("kiraye ki bike se Leh Ladakh 7 din 30000", null, "Leh Ladakh", TripMode.RENT_BIKE, 7, 30000),
            Exp("Shimla bus se jana hai 2 din", null, "Shimla", TripMode.BUS, 2),
            Exp("Mumbai to Goa flight 4 din", "Mumbai", "Goa", TripMode.FLIGHT, 4),
            Exp("JARVIS trip plan kar", null, null, null, null, asks = "to"),
            Exp("Manali jana hai", null, "Manali", null, null, asks = "mode"),
            Exp("Nainital bike se", null, "Nainital", TripMode.OWN_BIKE, null, asks = "days"),
            Exp("Agra trip bike se 1 din akela 2000 rs", null, "Agra", TripMode.OWN_BIKE, 1, 2000, 1),
            Exp("from Pune to Lonavala by car 2 days budget 5000", "Pune", "Lonavala", TripMode.OWN_CAR, 2, 5000),
            Exp("kasol ka 3 raat ka trip bullet se hum 2", null, "Kasol", TripMode.OWN_BIKE, 4, people = 2),
            Exp("Rishikesh parso se 2 din kiraye ki car se", null, "Rishikesh", TripMode.RENT_CAR, 2),
            Exp("Jaipur jana hai 2 din ka self drive car pe", null, "Jaipur", TripMode.RENT_CAR, 2),
            Exp("Haridwar ki yatra bus se 2 din 3000 ka budget", null, "Haridwar", TripMode.BUS, 2, 3000),
            Exp("Bhai Udaipur jana hai apni scooty se 2 din budget 6k", null, "Udaipur", TripMode.OWN_BIKE, 2, 6000)
        )
        for (c in cases) {
            val r = p(c.text)
            assertEquals(c.text, c.to, r.req.to); assertEquals(c.text, c.from, r.req.from); assertEquals(c.text, c.mode, r.req.mode); assertEquals(c.text, c.days, r.req.days)
            if (c.budget != null) assertEquals(c.text, c.budget, r.req.budget)
            if (c.people != null) assertEquals(c.text, c.people, r.req.people)
            assertEquals(c.text, c.asks, r.field)
            if (c.asks == null) assertNull(c.text, r.question) else assertNotNull(r.question)
        }
        assertEquals(2, p("Rishikesh parso se 2 din kiraye ki car se").req.startOffsetDays)
        assertEquals("Kiraye pe kya loge: scooty, bike ya car?", p("Jaipur jana hai kiraye ki gaadi se").question)
    }

    @Test fun oneQuestionThenMerge() {
        val first = p("Jaipur jana hai kiraye ki gaadi se")
        val second = TripParser.merge(first.req, "scooty", first.field)
        assertEquals(TripMode.RENT_SCOOTY, second.req.mode); assertEquals("days", second.field)
        val third = TripParser.merge(second.req, "3", second.field)
        assertNull(third.question); assertEquals(3, third.req.days); assertEquals("Jaipur", third.req.to)
        val where = p("trip plan kar bike se 2 din")
        assertEquals("to", where.field)
        assertEquals("Mussoorie", TripParser.merge(where.req, "Mussoorie", where.field).req.to)
    }

    @Test fun tripDetectionLeavesGeneralQuestionsAlone() {
        listOf("Manali trip plan kar bike se 3 din 8000 budget", "Jaipur jana hai kiraye ki gaadi se", "Delhi se Manali bike se 3 din", "trip planner kholo",
            "goa jana hai train se 5 din 15k budget", "Udaipur rent pe scooty leke 3 din").forEach { assertTrue(it, CommandParser.isTrip(it)) }
        listOf("2 din ka goa trip kaise plan karu", "bike ka mileage kaise badhaye", "torch on karo", "3 din se bike kharab hai", "ghar jana hai", "Rahul ko call karo",
            "car chalana kaise sikhe", "train ka time kya hai", "bitcoin ka rate").forEach { assertFalse(it, CommandParser.isTrip(it)) }
        assertTrue(CommandParser.parse("Manali trip plan kar bike se 3 din 8000 budget") is Cmd.Trip)
        assertTrue(CommandParser.parse("bitcoin ka rate") is Cmd.Rates)
        assertTrue(CommandParser.parse("dollar kitne ka hai") is Cmd.Rates)
        assertFalse(CommandParser.parse("torch on karo") is Cmd.Trip)
    }

    @Test fun parsesNominatimOsrmOverpassFixtures() {
        val delhi = TripParse2.nominatim(fx("nominatim_delhi.json"))!!; val manali = TripParse2.nominatim(fx("nominatim_manali.json"))!!
        assertEquals("Delhi", delhi.name); assertEquals(28.666, delhi.at.lat, 0.01); assertEquals(77.217, delhi.at.lon, 0.01)
        assertEquals("Manali", manali.name); assertEquals(32.245, manali.at.lat, 0.01)
        assertNull(TripParse2.nominatim("[]"))
        val r = TripParse2.osrm(fx("osrm_delhi_manali.json"))!!
        assertEquals(527.7, r.km, 1.0); assertEquals(7.04, r.osrmHours, 0.05); assertTrue(r.line.size >= 10)
        assertEquals(28.66, r.line.first().lat, 0.1)          // geojson is lon,lat; we store lat,lon
        assertNull(TripParse2.osrm("{\"code\":\"NoRoute\",\"routes\":[]}"))
        val pois = TripParse2.overpass(fx("overpass_sample.json"))
        assertTrue(pois.count { it.kind == "fuel" } >= 3); assertTrue(pois.count { it.kind == "stay" } >= 10)
        assertTrue(pois.any { it.name == "Highland" && it.phone == "+91 1902 252399" })
        assertTrue(pois.filter { it.kind == "fuel" }.all { it.name.isNotBlank() })
        assertEquals("Mandi", TripParse2.nominatimReverse("{\"name\":\"x\",\"address\":{\"town\":\"Mandi\",\"state\":\"Himachal Pradesh\"}}"))
    }

    @Test fun routeTimeUsesIndianSpeedsAndBreaks() {
        val r = TripParse2.osrm(fx("osrm_delhi_manali.json"))!!
        val bike = TripMath.rideHours(r, TripMode.OWN_BIKE); val car = TripMath.rideHours(r, TripMode.OWN_CAR)
        assertEquals(527.7 / 45, bike, 0.1)                     // 11.7 h, slower than OSRM's 7 h free-flow
        assertEquals(527.7 / 55, car, 0.1)
        assertEquals(5, TripMath.breaks(bike))                  // every ~2 h
        assertEquals(bike + 5 * 20 / 60.0, TripMath.totalHours(r, TripMode.OWN_BIKE), 0.01)
        val short = RouteInfo(40.0, 2.0, emptyList())           // a slow hill road: never faster than OSRM
        assertEquals(2.3, TripMath.rideHours(short, TripMode.OWN_BIKE), 0.01)
        assertEquals("11 ghante 44 min", TripMath.hm(bike))
    }

    @Test fun costMath() {
        val rates = TripRates()
        val bike = TripMath.cost(TripRequest(to = "Manali", days = 3, budget = 8000, people = 1, mode = TripMode.OWN_BIKE), 527.7, rates)
        val petrol = bike.lines.first { it.label.contains("Petrol") }
        // (527.7×2 + 30×1 local) km ÷ 40 km/l × ₹100
        assertEquals(((527.7 * 2 + 30) / 40 * 100).toInt().toDouble(), petrol.amount.toDouble(), 1.0)
        assertEquals(800 * 2, bike.lines.first { it.label.contains("Stay") }.amount)
        assertEquals(400 * 3, bike.lines.first { it.label.contains("Khana") }.amount)
        assertEquals(bike.lines.sumOf { it.amount }, bike.total)
        assertFalse(bike.lines.any { it.label.contains("Toll") })         // two-wheelers: no NH toll
        val car = TripMath.cost(TripRequest(to = "Manali", days = 3, people = 4, mode = TripMode.OWN_CAR), 527.7, rates)
        assertEquals(((527.7 * 2 + 30) / 15 * 100).toInt().toDouble(), car.lines.first { it.label.contains("Petrol") }.amount.toDouble(), 1.0)
        assertEquals((527.7 * 2 * 1.5).toInt().toDouble(), car.lines.first { it.label.contains("Toll") }.amount.toDouble(), 1.0)
        assertEquals(800 * 2 * 2, car.lines.first { it.label.contains("Stay") }.amount)   // 4 people = 2 rooms
        val scooty = TripMath.cost(TripRequest(to = "Goa", days = 4, people = 2, mode = TripMode.RENT_SCOOTY), 20.0, rates)
        assertEquals(500 * 4, scooty.lines.first { it.label.contains("Kiraya") }.amount)
        val rbike = TripMath.cost(TripRequest(to = "Leh", days = 7, people = 3, mode = TripMode.RENT_BIKE), 100.0, rates)
        assertEquals(1000 * 7 * 2, rbike.lines.first { it.label.contains("Kiraya") }.amount)     // 3 riders = 2 bikes, mid of ₹800–1200
        assertTrue(rbike.lines.first { it.label.contains("Kiraya") }.note.contains("deposit"))
        val custom = TripMath.cost(TripRequest(to = "X", days = 1, mode = TripMode.OWN_BIKE), 100.0, rates.copy(petrol = 105.0, bikeKmpl = 50.0))
        assertEquals((200 / 50.0 * 105).toInt(), custom.lines.first { it.label.contains("Petrol") }.amount)
        val flight = TripMath.cost(TripRequest(to = "Goa", days = 3, mode = TripMode.FLIGHT), 1400.0, rates)
        assertTrue(flight.excludesTravel); assertEquals(0, flight.lines.first().amount)
        val train = TripMath.cost(TripRequest(to = "Goa", days = 3, people = 2, mode = TripMode.TRAIN), 1000.0, rates)
        assertEquals(3200, train.lines.first().amount)
        assertEquals("₹7,59,51,010", TripMoney.rs(75951010)); assertEquals("₹8,000", TripMoney.rs(8000)); assertEquals("₹950", TripMoney.rs(950))
    }

    @Test fun budgetWarning() {
        val over = TripCost(listOf(CostLine("a", 9500)), 9500, 8000, 0)
        assertEquals(1500, over.over); assertTrue(over.warning()!!.contains("₹1,500 zyada"))
        assertTrue(TripCost(listOf(CostLine("a", 7500)), 7500, 8000, 0).warning()!!.contains("kareeb"))
        assertNull(TripCost(listOf(CostLine("a", 5000)), 5000, 8000, 0).warning())
        assertNull(TripCost(listOf(CostLine("a", 5000)), 5000, null, 0).warning())
        val r = TripMath.cost(TripRequest(to = "Manali", days = 3, budget = 3000, mode = TripMode.OWN_BIKE), 527.7)
        assertTrue(r.over > 0 && r.warning() != null)
    }

    @Test fun daySplitAlongTheRealRoad() {
        val r = TripParse2.osrm(fx("osrm_delhi_manali.json"))!!
        val five = TripDays.split(TripRequest(to = "Manali", days = 5, mode = TripMode.OWN_BIKE), "Delhi", "Manali", r)
        assertEquals(5, five.days.size); assertEquals(2, five.legDays); assertNull(five.warning)
        assertEquals(listOf("ride", "ride", "explore", "back", "back"), five.days.map { it.kind })
        val night1 = five.days[0].stop!!
        assertTrue("night stop should be mid-route (Punjab/HP), was $night1", night1.lat in 30.0..31.8)
        assertEquals("Manali", five.days[1].stopName)
        assertEquals(527.0, five.days.filter { it.kind == "ride" }.sumOf { it.km }.toDouble(), 2.0)
        val three = TripDays.split(TripRequest(to = "Manali", days = 3, mode = TripMode.OWN_BIKE), "Delhi", "Manali", r)
        // 13.4 h one-way is too much for one bike day: 2 days there + 1 day in Manali, and an honest warning about the return
        assertEquals(listOf("ride", "ride", "explore"), three.days.map { it.kind }); assertTrue(three.warning!!.contains("Kam se kam 5 din"))
        val two = TripDays.split(TripRequest(to = "Manali", days = 2, mode = TripMode.OWN_BIKE), "Delhi", "Manali", r)
        assertTrue(two.warning!!.contains("nahi ho payega"))
        val car = TripDays.split(TripRequest(to = "Manali", days = 3, mode = TripMode.OWN_CAR), "Delhi", "Manali", r)
        assertEquals(1, car.legDays); assertEquals(listOf("ride", "explore", "back"), car.days.map { it.kind }); assertTrue(car.warning!!.contains("Lambe din"))
    }

    @Test fun mapsAndTicketLinks() {
        val u = TripLinks.maps(LatLon(28.66645, 77.21698), LatLon(32.24546, 77.18729), listOf(LatLon(31.1, 76.9)))
        assertEquals("https://www.google.com/maps/dir/?api=1&origin=28.66645%2C77.21698&destination=32.24546%2C77.18729&waypoints=31.10000%2C76.90000&travelmode=driving", u)
        val noWp = TripLinks.maps(LatLon(1.0, 2.0), LatLon(3.0, 4.0))
        assertFalse(noWp.contains("waypoints")); assertTrue(noWp.startsWith("https://www.google.com/maps/dir/?api=1&"))
        val many = TripLinks.maps(LatLon(1.0, 2.0), LatLon(3.0, 4.0), (1..12).map { LatLon(it.toDouble(), it.toDouble()) })
        assertEquals(8, java.net.URLDecoder.decode(many.substringAfter("waypoints=").substringBefore("&"), "UTF-8").split("|").size)
        assertEquals("https://www.redbus.in/bus-tickets/new-delhi-to-manali", TripLinks.redbus("New Delhi", "Manali"))
        assertTrue(TripLinks.flights("Delhi", "Goa", "2026-11-02").startsWith("https://www.google.com/travel/flights?q=Flights+to+Goa+from+Delhi+on+2026-11-02"))
        assertTrue(TripLinks.trains("Delhi", "Jaipur").contains("trains+from+Delhi+to+Jaipur"))
        assertEquals(2, TripPlanner.publicLinks(TripMode.TRAIN, "Delhi", "Jaipur", null).size)
        assertTrue(TripPlanner.publicLinks(TripMode.OWN_BIKE, "a", "b", null).isEmpty())
    }

    @Test fun whatsAppTextSplitting() {
        val long = (1..60).joinToString("\n") { "Line $it: " + "x".repeat(40) }
        val parts = TripText.split(long, 3, 900)
        assertEquals(3, parts.size); assertTrue(parts.all { it.length <= 900 }); assertTrue(parts.last().endsWith("Meri Trips"))
        assertEquals(listOf("short"), TripText.split("short"))
        val huge = TripText.split("y".repeat(2000), 3, 900); assertTrue(huge.all { it.length <= 900 })
    }

    private fun sample(): TripResult {
        val r = TripParse2.osrm(fx("osrm_delhi_manali.json"))!!
        val req = TripRequest("Delhi", "Manali", 5, 8000, 1, TripMode.OWN_BIKE, peopleGuessed = false)
        val split = TripDays.split(req, "Delhi", "Manali", r); split.days[0].stopName = "Bilaspur"
        val pois = TripParse2.overpass(fx("overpass_sample.json"))
        return TripResult("t1", 1793098000000, req, TripParse2.nominatim(fx("nominatim_delhi.json"))!!, TripParse2.nominatim(fx("nominatim_manali.json"))!!, r,
            TripMath.totalHours(r, TripMode.OWN_BIKE), TripMath.cost(req, r.km), split.days, pois, TripPlanner.offlineItinerary(req, "Manali", split.days, pois), false,
            listOfNotNull(split.warning), TripTips.safety(TripMode.OWN_BIKE, "Manali"), TripTips.packing(TripMode.OWN_BIKE, 4.0, 18.0, 10, "Manali"), "2026-10-28")
    }

    @Test fun resultRoundTripAndWhatsApp() {
        val t = sample()
        val back = TripResult.fromJson(JSONObject(t.toJson().toString()))
        assertEquals(t.title, back.title); assertEquals(t.cost.total, back.cost.total); assertEquals(t.days.size, back.days.size)
        assertEquals(t.route!!.line.size, back.route!!.line.size); assertEquals(t.pois.size, back.pois.size); assertEquals("Bilaspur", back.days[0].stopName)
        val wa = t.whatsApp()
        assertTrue(wa.size in 1..3); assertTrue(wa.all { it.length <= 900 })
        assertTrue(wa[0].contains("527 km")); assertTrue(wa.joinToString().contains("https://www.google.com/maps/dir/?api=1"))
        assertTrue(t.mapsUrl().contains("waypoints="))                                   // night stop goes to Maps
        assertTrue(t.tips.any { it.contains("helmet") }); assertTrue(t.tips.any { it.contains("raat") })
        assertTrue(t.packing.any { it.contains("Jacket") })
        assertTrue(t.itinerary.startsWith("Din 1:"))
        val js = TripActivity.mapData(t); assertTrue(js.getJSONArray("line").length() > 10); assertTrue(js.getJSONArray("stops").length() >= 3)
    }

    @Test fun cryptoAndCurrencyFromFixtures() {
        assertTrue(MarketRates.query("bitcoin ka rate")); assertTrue(MarketRates.query("dollar kitne ka hai")); assertTrue(MarketRates.query("euro ka rate kya hai"))
        assertTrue(MarketRates.query("100 dollar kitne rupaye")); assertTrue(MarketRates.query("ETH price")); assertTrue(MarketRates.query("crypto rates batao"))
        assertFalse(MarketRates.query("bitcoin kya hai")); assertFalse(MarketRates.query("torch on karo")); assertFalse(MarketRates.query("dollar sign kaise likhe"))
        assertEquals(listOf("bitcoin"), MarketRates.coins("bitcoin ka rate")); assertEquals(listOf("USD"), MarketRates.currencies("dollar kitne ka hai"))
        assertEquals(100.0, MarketRates.amount("100 dollar kitne rupaye")!!, 0.0)
        val coins = MarketRates.parseCoins(fx("coingecko.json"))
        val btc = coins.first { it.id == "bitcoin" }; assertEquals(7595101.0, btc.inr, 0.5); assertEquals(79932.0, btc.usd, 0.5)
        val fx = MarketRates.parseFx(fx("er_api_usd.json"))!!
        val usdInr = MarketRates.inrPer(fx, "USD")!!; assertTrue(usdInr in 70.0..120.0)
        assertEquals(fx.rates["INR"]!! / fx.rates["EUR"]!!, MarketRates.inrPer(fx, "EUR")!!, 1e-9)
        var calls = 0
        val get: (String) -> String = { url -> calls++; if (url.contains("coingecko")) fx("coingecko.json") else fx("er_api_usd.json") }
        MarketRates.clearCache()
        val a = MarketRates.answer("bitcoin ka rate", get, 1_000_000)!!
        assertTrue(a, a.contains("₿ Bitcoin: ₹75,95,101 ($79,932)")); assertTrue(a.contains("as of ")); assertTrue(a.contains("IST"))
        MarketRates.answer("bitcoin ka rate", get, 1_030_000); assertEquals(1, calls)           // 60 s cache
        MarketRates.answer("bitcoin ka rate", get, 1_070_000); assertEquals(2, calls)
        val d = MarketRates.answer("dollar kitne ka hai", get, 2_000_000)!!
        assertTrue(d, d.startsWith("💵 1 USD = ₹")); assertTrue(d.contains("as of "))
        val h = MarketRates.answer("100 dollar kitne rupaye", get, 2_010_000)!!
        assertTrue(h, h.contains("100 USD = ₹"))
        assertNull(MarketRates.answer("torch on karo", get))
    }
}
