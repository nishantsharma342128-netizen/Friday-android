package com.nishant.jarvis

import android.content.Intent
import android.net.Uri
import android.os.Looper
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.robolectric.Robolectric
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import java.io.File

/** v1.47 — location links open in JARVIS Earth: parser, short-link resolver, manifest filters and the screen (Robolectric intents). */
@org.junit.runner.RunWith(org.robolectric.RobolectricTestRunner::class)
@org.robolectric.annotation.Config(sdk = [34])
class EarthLinkTest {
    private fun fx(n: String): String = (javaClass.classLoader!!.getResourceAsStream("earth/$n") ?: File("src/test/resources/earth/$n").inputStream()).bufferedReader().use { it.readText() }
    private fun pin(t: EarthLink.Target?) = t as EarthLink.Target.Pin
    private fun near(a: Double, b: Double) = Math.abs(a - b) < 1e-6

    // Real redirects read from maps.app.goo.gl on Oct 31 2026 with the app's User-Agent.
    private val TAJ_PALACE = "https://www.google.com/maps/place/The+Taj+Mahal+Palace,+Mumbai/@18.9216631,72.8286967,17z/data=!3m1!5s0x3be7d1c0c4d5ac1b:0xac82d2d2d765e4f5!4m10!3m9!1s0x3be7d1c06fffffff:0xc0290485a4d73f57!5m2!4m1!1i2!8m2!3d18.9216631!4d72.8332028!15sChB0YW"
    private val AGRA_NO_COORDS = "https://www.google.com/maps/place/Kala+kutir,+Sanjay+Yadav,+budhana+village,+near+swimming+pool,+Dhandhupura,+Agra,+Uttar+Pradesh+282001/data=!4m2!3m1!1s0x397471f96b07258f:0x587d4f7991f5bfed?utm_source=mstt_1&entry=gps"

    @After fun tearDown() {
        EarthActivity.liveWeb = true; EarthNet.http = { u -> EarthNet.get(u) }; EarthNet.sleeper = { Thread.sleep(it) }; EarthNet.clearForTests()
        EarthLink.locationOf = EarthLink.realLocationOf
    }

    @Test fun geoUris() {
        pin(EarthLink.parse("geo:28.6129,77.2295")).let { assertTrue(near(it.lat, 28.6129) && near(it.lon, 77.2295)); assertEquals(16, it.zoom) }
        pin(EarthLink.parse("geo:28.6129,77.2295?z=12")).let { assertEquals(12, it.zoom) }
        pin(EarthLink.parse("geo:0,0?q=27.1751,78.0421(Taj Mahal)")).let { assertTrue(near(it.lat, 27.1751)); assertEquals("Taj Mahal", it.label) }
        pin(EarthLink.parse("geo:0,0?q=27.1751%2C78.0421%20(Taj%20Mahal)")).let { assertEquals("Taj Mahal", it.label) }
        assertEquals(EarthLink.Target.Search("India Gate, New Delhi"), EarthLink.parse("geo:0,0?q=India+Gate,+New+Delhi"))
        assertEquals(EarthLink.Target.Search("Roorkee railway station"), EarthLink.parse("geo:0,0?q=Roorkee%20railway%20station"))
        pin(EarthLink.parse("geo:29.87,77.89?q=IIT Roorkee")).let { assertEquals("IIT Roorkee", it.label); assertTrue(near(it.lat, 29.87)) }
        pin(EarthLink.parse("geo:-33.8568,151.2153;u=35")).let { assertTrue(near(it.lat, -33.8568)) }
        assertNull(EarthLink.parse("geo:0,0")); assertNull(EarthLink.parse("geo:abc")); assertNull(EarthLink.parse("geo:95,200"))
    }

    @Test fun googleMapsLinks() {
        pin(EarthLink.parse(TAJ_PALACE)).let { assertTrue("!3d!4d wins over the camera @", near(it.lat, 18.9216631) && near(it.lon, 72.8332028)); assertEquals("The Taj Mahal Palace, Mumbai", it.label); assertEquals(17, it.zoom) }
        assertEquals(EarthLink.Target.Search("Kala kutir, Sanjay Yadav, budhana village, near swimming pool, Dhandhupura, Agra, Uttar Pradesh 282001"), EarthLink.parse(AGRA_NO_COORDS))
        pin(EarthLink.parse("https://maps.google.com/?q=28.6139,77.2090")).let { assertTrue(near(it.lat, 28.6139)) }
        pin(EarthLink.parse("https://maps.google.com/maps?q=28.6139,+77.2090&z=15")).let { assertTrue(near(it.lon, 77.2090)) }
        pin(EarthLink.parse("http://maps.google.co.in/maps?ll=29.8543,77.8880")).let { assertTrue(near(it.lat, 29.8543)) }
        pin(EarthLink.parse("https://www.google.com/maps/@28.6129,77.2295,15z")).let { assertTrue(near(it.lat, 28.6129)); assertEquals(15, it.zoom) }
        assertEquals(EarthLink.Target.Search("Hawa Mahal Jaipur"), EarthLink.parse("https://www.google.com/maps/search/?api=1&query=Hawa+Mahal+Jaipur"))
        assertEquals(EarthLink.Target.Search("pizza near me"), EarthLink.parse("https://www.google.com/maps/search/pizza+near+me/@29.85,77.88,14z"))
        pin(EarthLink.parse("https://www.google.com/maps/search/?api=1&query=47.5951518%2C-122.3316393")).let { assertTrue(near(it.lat, 47.5951518)) }
        assertEquals(EarthLink.Target.Route("", "Connaught Place, Delhi", "car"), EarthLink.parse("https://www.google.com/maps/dir/?api=1&destination=Connaught+Place%2C+Delhi"))
        assertEquals(EarthLink.Target.Route("India Gate", "Red Fort", "foot"), EarthLink.parse("https://www.google.com/maps/dir/?api=1&origin=India+Gate&destination=Red+Fort&travelmode=walking"))
        assertEquals(EarthLink.Target.Route("India Gate", "Red Fort", "car"), EarthLink.parse("https://www.google.com/maps/dir/India+Gate/Red+Fort/@28.62,77.23,13z/data=!3m1!4b1"))
        assertEquals(EarthLink.Target.Route("", "Haridwar", "car"), EarthLink.parse("https://maps.google.com/maps?saddr=My+Location&daddr=Haridwar"))
        // consent wall wraps the real link
        pin(EarthLink.parse("https://consent.google.com/m?continue=https%3A%2F%2Fwww.google.com%2Fmaps%2F%4028.6129%2C77.2295%2C15z&gl=IN")).let { assertTrue(near(it.lat, 28.6129)) }
        // not map links
        assertNull(EarthLink.parse("https://www.google.com/search?q=taj+mahal"))
        assertNull(EarthLink.parse("https://www.youtube.com/watch?v=abc"))
        assertNull(EarthLink.parse("https://goo.gl/abcd"))
        assertNull(EarthLink.parse("https://www.google.com/mapsxyz"))
        assertFalse(EarthLink.isMapLink("https://www.instagram.com/reel/DfKD6lvxwRN/"))
        assertTrue(EarthLink.isMapLink("https://maps.app.goo.gl/16VKk6QbyAnnNjad8"))
    }

    @Test fun sharedTextAndShortLinks() {
        // Google Maps "Share" text = name + short link
        val s = EarthLink.fromShared("The Taj Mahal Palace\nhttps://maps.app.goo.gl/16VKk6QbyAnnNjad8") as EarthLink.Target.Short
        assertEquals("https://maps.app.goo.gl/16VKk6QbyAnnNjad8", s.url); assertEquals("The Taj Mahal Palace", s.words)
        assertEquals(EarthLink.Target.Short("https://goo.gl/maps/AbCdEf123"), EarthLink.parse("https://goo.gl/maps/AbCdEf123"))
        pin(EarthLink.fromShared("28.6129, 77.2295")).let { assertTrue(near(it.lat, 28.6129)) }
        pin(EarthLink.fromShared("Yahan aa ja: geo:29.8543,77.8880")).let { assertTrue(near(it.lat, 29.8543)) }
        assertEquals(EarthLink.Target.Search("Roorkee clock tower"), EarthLink.fromShared("Roorkee   clock tower"))
        assertNull(EarthLink.fromShared("dekh ye video https://www.youtube.com/watch?v=abc"))
        // resolver: one hop with the real Location answer → pin; a place without coordinates → search by name
        val hops = mapOf("https://maps.app.goo.gl/16VKk6QbyAnnNjad8" to TAJ_PALACE, "https://maps.app.goo.gl/bVATBAV7G2uLgS9e8" to AGRA_NO_COORDS,
            "https://goo.gl/maps/two" to "https://maps.app.goo.gl/16VKk6QbyAnnNjad8")
        EarthLink.locationOf = { u -> hops[u] }
        pin(EarthLink.resolve(s)).let { assertTrue(near(it.lat, 18.9216631)) }
        pin(EarthLink.resolve(EarthLink.Target.Short("https://goo.gl/maps/two"))).let { assertTrue("2 hops", near(it.lon, 72.8332028)) }
        assertTrue(EarthLink.resolve(EarthLink.Target.Short("https://maps.app.goo.gl/bVATBAV7G2uLgS9e8")) is EarthLink.Target.Search)
        // offline → null → fall back to the shared words
        EarthLink.locationOf = { null }
        assertNull(EarthLink.resolve(s))
        assertEquals(EarthLink.Target.Search("The Taj Mahal Palace"), EarthLink.offlineFallback(s))
        assertNull(EarthLink.offlineFallback(EarthLink.Target.Short("https://maps.app.goo.gl/x")))
    }

    @Test fun realResolverReadsLocationHeaderWithoutFollowing() {
        val srv = AiMockServer { r -> if (r.path == "/abc") AiMockServer.Resp(302, "text/plain", ByteArray(0)) else AiMockServer.Resp(404, "text/plain", ByteArray(0)) }
        try {
            // AiMockServer has no custom headers → prove: no Location = null (no crash), and a 404 = null
            val real = EarthLink.locationOf
            assertNull(real("${srv.base}/abc")); assertNull(real("${srv.base}/zzz"))
            assertNull(real("http://127.0.0.1:1/nothing-listens"))
        } finally { srv.stop() }
        // a raw socket server that sends a real Location header
        val ss = java.net.ServerSocket(0, 5, java.net.InetAddress.getByName("127.0.0.1"))
        var ua = ""
        val th = Thread { ss.accept().use { s -> val r = s.getInputStream().bufferedReader(); var l = r.readLine(); while (!l.isNullOrEmpty()) { if (l.startsWith("User-Agent:", true)) ua = l; l = r.readLine() }
            s.getOutputStream().write("HTTP/1.1 302 Found\r\nLocation: $TAJ_PALACE\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray()); s.getOutputStream().flush() } }
        th.start()
        try { assertEquals(TAJ_PALACE, EarthLink.locationOf("http://127.0.0.1:${ss.localPort}/s")); th.join(3000); assertTrue(ua, ua.contains("JARVIS-Android")) } finally { ss.close() }
    }

    @Test fun manifestOffersJarvisEarthForLocationLinks() {
        val pm = RuntimeEnvironment.getApplication().packageManager
        fun earth(i: Intent) = pm.queryIntentActivities(i.addCategory(Intent.CATEGORY_BROWSABLE).setPackage(RuntimeEnvironment.getApplication().packageName), 0).any { it.activityInfo.name.contains("Earth") || (it.activityInfo.targetActivity ?: "").contains("Earth") }
        for (u in listOf("geo:28.6,77.2", "geo:0,0?q=Taj+Mahal", "https://maps.google.com/?q=28.6,77.2", "https://www.google.com/maps/place/X/@1,2,3z", "https://maps.app.goo.gl/16VKk6QbyAnnNjad8", "https://goo.gl/maps/AbC", "https://google.com/maps/@28.6,77.2,15z", "https://maps.google.co.in/maps?q=x"))
            assertTrue(u, earth(Intent(Intent.ACTION_VIEW, Uri.parse(u))))
        for (u in listOf("https://www.google.com/search?q=x", "https://goo.gl/abc", "https://www.youtube.com/watch?v=x"))
            assertFalse(u, earth(Intent(Intent.ACTION_VIEW, Uri.parse(u))))
        val send = pm.queryIntentActivities(Intent(Intent.ACTION_SEND).setType("text/plain").setPackage(RuntimeEnvironment.getApplication().packageName), 0)
        assertTrue(send.joinToString { it.activityInfo.name }, send.any { (it.activityInfo.targetActivity ?: it.activityInfo.name).contains("EarthActivity") })
    }

    private fun idleUntil(ms: Long = 5000, c: () -> Boolean) { val end = System.currentTimeMillis() + ms; while (!c() && System.currentTimeMillis() < end) { shadowOf(Looper.getMainLooper()).idle(); Thread.sleep(20) }; shadowOf(Looper.getMainLooper()).idle() }

    @Test fun screenOpensLinkIntents() {
        EarthActivity.liveWeb = false
        // geo: VIEW → pin + card, our own extras ignored
        val a = Robolectric.buildActivity(EarthActivity::class.java, Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=27.1751,78.0421(Taj Mahal)")).putExtra(EarthActivity.EXTRA_ACTION, "route")).setup().get()
        assertTrue(a.jsLog.joinToString("\n"), a.jsLog.any { it.startsWith("E.showPlace(") && it.contains("Taj Mahal") && it.contains("27.1751") })
        assertEquals("Taj Mahal", a.lastPlace?.name); assertFalse(a.jsLog.any { it.startsWith("E.showRoute") })
        // https Google Maps link via onNewIntent (singleTop)
        a.handle(Intent(Intent.ACTION_VIEW, Uri.parse(TAJ_PALACE)))
        assertEquals("The Taj Mahal Palace, Mumbai", a.lastPlace?.name); assertTrue(near(a.lastPlace!!.lon, 72.8332028))
        // place link without coords → Photon search (mocked network) → pin
        val photon = fx("photon_taj.json")
        EarthNet.sleeper = { }; EarthNet.http = { u -> if (u.contains("photon")) photon else null }
        a.handle(Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=Taj+Mahal+Agra")))
        assertEquals(EarthLink.Target.Search("Taj Mahal Agra"), a.lastLink)
        idleUntil { (a.lastPlace?.lat ?: 0.0) in 27.0..27.3 }
        assertTrue(a.lastPlace.toString(), (a.lastPlace?.lat ?: 0.0) in 27.0..27.3)
        // Share from Google Maps: name + short link, ONLINE → resolver → pin
        EarthLink.locationOf = { u -> if (u == "https://maps.app.goo.gl/16VKk6QbyAnnNjad8") TAJ_PALACE else null }
        val b = Robolectric.buildActivity(EarthActivity::class.java, Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, "The Taj Mahal Palace\nhttps://maps.app.goo.gl/16VKk6QbyAnnNjad8")).setup().get()
        idleUntil { b.lastPlace?.name == "The Taj Mahal Palace, Mumbai" }
        assertEquals("The Taj Mahal Palace, Mumbai", b.lastPlace?.name); assertTrue(b.lastLink is EarthLink.Target.Pin)
        // same share OFFLINE → search by the shared name
        EarthLink.locationOf = { null }
        b.handle(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, "Taj Mahal\nhttps://maps.app.goo.gl/zzzzOffline"))
        idleUntil { b.lastLink is EarthLink.Target.Search }
        assertEquals(EarthLink.Target.Search("Taj Mahal"), b.lastLink)
        assertTrue(b.jsLog.any { it.startsWith("E.toast(") && it.contains("internet chahiye") })
        // bare short link offline → honest toast + search box focus
        b.handle(Intent(Intent.ACTION_VIEW, Uri.parse("https://maps.app.goo.gl/bareOffline")))
        idleUntil { b.jsLog.contains("E.focusSearch()") }
        assertTrue(b.jsLog.contains("E.focusSearch()"))
        // not a location → honest toast, nothing else
        val n = b.jsLog.size
        b.handle(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, "dekh ye video https://www.youtube.com/watch?v=abc"))
        assertTrue(b.jsLog.drop(n).single().contains("samajh nahi aayi"))
    }

    @Test fun linkSamjhoForwardsMapLinksToEarth() {
        val act = Robolectric.buildActivity(LinkShareActivity::class.java, Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, "Taj\nhttps://maps.app.goo.gl/16VKk6QbyAnnNjad8")).create().get()
        val next = shadowOf(act).nextStartedActivity
        assertEquals(EarthActivity::class.java.name, next.component?.className); assertEquals(Intent.ACTION_SEND, next.action)
        assertTrue(next.getStringExtra(Intent.EXTRA_TEXT)!!.contains("maps.app.goo.gl"))
    }
}
