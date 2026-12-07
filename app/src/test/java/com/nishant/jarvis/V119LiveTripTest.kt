package com.nishant.jarvis

import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Opt-in (JARVIS_LIVE=1): the real TripNet code against the public servers. Skipped in the normal suite. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class V119LiveTripTest {
    private fun live() = assumeTrue(System.getenv("JARVIS_LIVE") == "1")
    @Test fun delhiManaliEndToEnd() {
        live()
        TripNet.http = { url, form, t -> TripNet.request(url, form, t) }
        val t = TripPlanner.plan(null, TripRequest("Delhi", "Manali", 5, 8000, 1, TripMode.OWN_BIKE), null) { println("progress: $it") }
        println("LIVE route km=${t.route?.km} rideH=${t.rideHours} pois=${t.pois.groupingBy { it.kind }.eachCount()} warnings=${t.warnings}")
        println("LIVE days=" + t.days.joinToString { "${it.day}:${it.kind}:${it.stopName}:${it.weather}" })
        println("LIVE maps=" + t.mapsUrl())
        println("LIVE wa=" + t.whatsApp().joinToString("\n----\n"))
        assertTrue(t.route!!.km in 480.0..580.0)
        val rental = TripPlanner.plan(null, TripRequest("Panaji", "Calangute", 3, 6000, 2, TripMode.RENT_SCOOTY), null)
        println("LIVE goa rental pois=${rental.pois.groupingBy { it.kind }.eachCount()} rentals=${rental.pois.filter { it.kind == "rental" }.map { it.name }}")
        println("LIVE rates=" + MarketRates.answer("bitcoin ka rate") + "\n" + MarketRates.answer("dollar kitne ka hai"))
    }
}
