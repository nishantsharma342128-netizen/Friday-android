package com.nishant.jarvis

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class V126MusicTest {
    private val iosUrl = "https://rr3---sn-x.googlevideo.com/videoplayback?expire=1&itag=140&c=IOS&clen=3500000&mime=audio%2Fmp4"
    private val vrUrl = "https://rr3---sn-x.googlevideo.com/videoplayback?expire=1&itag=251&c=ANDROID_VR&mime=audio%2Fwebm"
    private val webUrl = "https://rr3---sn-x.googlevideo.com/videoplayback?expire=1&itag=140&c=WEB&mime=audio%2Fmp4"

    @Test fun resolverOrderLastGoodFirstAndSkips() {
        assertEquals(MusicResolve.ORDER, MusicResolve.order(null))
        assertEquals("INVIDIOUS", MusicResolve.order("INVIDIOUS").first())
        assertEquals(MusicResolve.ORDER.size, MusicResolve.order("INVIDIOUS").size)
        val o = MusicResolve.order("IOS", setOf("IOS", "ANDROID_VR"))
        assertFalse("IOS" in o); assertEquals("ANDROID_MUSIC", o.first())
        assertTrue(MusicResolve.order(null, MusicResolve.ORDER.toSet()).isEmpty())
        assertEquals("NEWPIPE", MusicResolve.order("bogus", setOf("IOS", "ANDROID_VR", "ANDROID_MUSIC")).first())
        // the embed only comes after every direct resolver (embed is not in the chain at all)
        assertFalse(MusicResolve.ORDER.any { it.contains("EMBED") })
    }

    @Test fun userAgentMatchesTheClientThatMadeTheUrl() {
        assertTrue(MusicResolve.uaFor(iosUrl, "x").startsWith("com.google.ios.youtube/"))
        assertTrue(MusicResolve.uaFor(vrUrl, "x").startsWith("com.google.android.apps.youtube.vr.oculus/"))
        assertTrue(MusicResolve.uaFor(webUrl, "x").contains("Firefox"))
        assertEquals("fallback", MusicResolve.uaFor("https://yt.chocolatemoo53.com/videoplayback?c=IOS", "fallback"))   // proxies keep their own UA
        assertEquals("5", MusicResolve.headersFor(iosUrl)["X-YouTube-Client-Name"])
        assertEquals("28", MusicResolve.headersFor(vrUrl)["X-YouTube-Client-Name"])
        assertEquals("https://www.youtube.com", MusicResolve.headersFor(webUrl)["Origin"])
    }

    @Test fun exoPlayerFactoryUsesClientUaAndChunks() {
        val s = MusicStream.Stream(iosUrl, 140, "audio/mp4", 128000, 200000, 20000, "ExoPlayerLib/2.x", "IOS")
        val (ua, hdr) = MusicChain.httpParams(s)
        assertTrue(ua.startsWith("com.google.ios.youtube/"))
        assertEquals("20.10.4", hdr["X-YouTube-Client-Version"])
        val ds = MusicChain.factory(s).createDataSource()
        assertTrue(ds is ChunkedDataSource)
        assertEquals(3500000L, MusicResolve.clen(iosUrl))
        assertNull(MusicResolve.clen(vrUrl))
    }

    @Test fun chunkMath() {
        assertEquals(0L to MusicResolve.CHUNK, MusicResolve.chunk(0, null))
        assertEquals(3_000_000L to 500_000L, MusicResolve.chunk(3_000_000, 3_500_000))
        assertEquals(10L to 100L, MusicResolve.chunk(10, null, 100))
        assertTrue(MusicResolve.CHUNK <= 10L * 1024 * 1024)
        assertTrue(MusicResolve.probeOk(206)); assertTrue(MusicResolve.probeOk(200)); assertFalse(MusicResolve.probeOk(403)); assertFalse(MusicResolve.probeOk(0))
    }

    /** Upstream that serves a byte array for exactly the asked range and records every request. */
    private class Fake(val data: ByteArray, val contentRange: Boolean) : DataSource {
        val specs = mutableListOf<Pair<Long, Long>>(); var pos = 0; var end = 0; var lastUri: Uri? = null
        override fun addTransferListener(transferListener: TransferListener) {}
        override fun open(dataSpec: DataSpec): Long {
            specs += dataSpec.position to dataSpec.length; lastUri = dataSpec.uri
            pos = dataSpec.position.toInt(); end = if (dataSpec.length == C.LENGTH_UNSET.toLong()) data.size else minOf(data.size, (dataSpec.position + dataSpec.length).toInt())
            return (end - pos).toLong()
        }
        override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
            if (pos >= end) return C.RESULT_END_OF_INPUT
            val n = minOf(length, end - pos); System.arraycopy(data, pos, buffer, offset, n); pos += n; return n
        }
        override fun getUri(): Uri? = lastUri
        override fun getResponseHeaders(): Map<String, List<String>> = if (contentRange) mapOf("Content-Range" to listOf("bytes 0-1/${data.size}")) else emptyMap()
        override fun close() {}
    }
    private fun readAll(ds: DataSource, spec: DataSpec): ByteArray {
        ds.open(spec); val out = java.io.ByteArrayOutputStream(); val buf = ByteArray(64 * 1024)
        while (true) { val n = ds.read(buf, 0, buf.size); if (n == C.RESULT_END_OF_INPUT) break; out.write(buf, 0, n) }
        ds.close(); return out.toByteArray()
    }

    @Test fun chunkedSourceReadsInOneMegabyteRanges() {
        val data = ByteArray(2_600_000) { (it % 251).toByte() }
        val up = Fake(data, contentRange = false)
        val ds = ChunkedDataSource(up, MusicResolve.CHUNK, data.size.toLong())
        val got = readAll(ds, DataSpec(Uri.parse(iosUrl)))
        assertArrayEquals(data, got)
        assertEquals(listOf(0L to 1_048_576L, 1_048_576L to 1_048_576L, 2_097_152L to 502_848L), up.specs)
        assertTrue(up.specs.all { it.second in 1..MusicResolve.CHUNK })
    }

    @Test fun chunkedSourceLearnsLengthFromContentRangeAndSeeks() {
        val data = ByteArray(1_500_000) { (it % 13).toByte() }
        val up = Fake(data, contentRange = true)
        val ds = ChunkedDataSource(up, MusicResolve.CHUNK, null)
        val got = readAll(ds, DataSpec.Builder().setUri(Uri.parse(vrUrl)).setPosition(200_000).build())
        assertArrayEquals(data.copyOfRange(200_000, data.size), got)
        assertEquals(200_000L, up.specs.first().first); assertTrue(up.specs.size == 2)
        // a bounded read (ExoPlayer asking for a slice) stays inside it
        val up2 = Fake(data, contentRange = true)
        val got2 = readAll(ChunkedDataSource(up2, 100_000, null), DataSpec.Builder().setUri(Uri.parse(vrUrl)).setPosition(10).setLength(250_000).build())
        assertEquals(250_000, got2.size); assertEquals(3, up2.specs.size)
    }

    private val invJson = """{"lengthSeconds":262,"adaptiveFormats":[
      {"type":"video/mp4; codecs=\"avc1\"","itag":"137","bitrate":"2000000","url":"https://yt.example.org/videoplayback?itag=137"},
      {"type":"audio/webm; codecs=\"opus\"","itag":"251","bitrate":"140000","url":"/videoplayback?itag=251&host=rr1.googlevideo.com"},
      {"type":"audio/mp4; codecs=\"mp4a.40.2\"","itag":"140","bitrate":"130000","url":"https://rr1.googlevideo.com/videoplayback?itag=140"}]}"""
    @Test fun invidiousParserPrefersM4aAndKeepsTheProxy() {
        val s = MusicResolve.invidious(invJson, "yt.example.org")!!
        assertEquals(140, s.itag); assertEquals("audio/mp4", s.mime); assertEquals(262_000L, s.durMs); assertEquals("INVIDIOUS", s.client)
        assertTrue(s.url, s.url.startsWith("https://yt.example.org/videoplayback"))
        assertNull(MusicResolve.invidious("{}", "h")); assertNull(MusicResolve.invidious("not json", "h"))
        val list = MusicResolve.invidiousList("""[["a.example",{"type":"https","api":true}],["b.onion",{"type":"onion","api":true}],["c.example",{"type":"https","api":false}]]""")
        assertEquals(listOf("a.example"), list)
    }

    @Test fun pipedParserAudioThenMuxedFallback() {
        val a = MusicResolve.piped("""{"duration":262,"audioStreams":[{"url":"https://proxy.p/1","mimeType":"audio/webm","itag":251,"bitrate":140000},{"url":"https://proxy.p/2","mimeType":"audio/mp4","itag":140,"bitrate":128000}],"videoStreams":[]}""")!!
        assertEquals(140, a.itag); assertEquals("PIPED", a.client)
        val v = MusicResolve.piped("""{"duration":10,"audioStreams":[],"videoStreams":[{"url":"https://proxy.p/v1","videoOnly":true,"bitrate":1},{"url":"https://proxy.p/v18","videoOnly":false,"itag":18,"bitrate":500000}]}""")!!
        assertEquals(18, v.itag)
        assertNull(MusicResolve.piped("""{"audioStreams":[],"videoStreams":[]}"""))
    }

    @Test fun musicDoctorCommandAndReport() {
        for (p in listOf("music check karo", "JARVIS music check kar", "music doctor", "gaana kyun nahi chal raha", "song check karo"))
            assertEquals(p, MusicCmd.Cmd.Doctor, MusicCmd.parse(p))
        assertTrue(MusicCmd.parse("Tum Hi Ho chala") is MusicCmd.Cmd.Play)
        assertNull(MusicDoctor.isAsk("aaj ka mausam check karo").takeIf { it })
        val s = MusicDoctor.Status("embed", "YouTube player", "Lag Ja Gale", 403, battery = false, notifs = true,
            tries = listOf(MusicDoctor.Try("IOS", false, "OK · test-read HTTP 403"), MusicDoctor.Try("INVIDIOUS", true, "yt.example ✓")))
        val l = MusicDoctor.lines(s)
        assertTrue(l[0].startsWith("⚠️")); assertTrue(l.any { it.contains("403") }); assertTrue(l.any { it.startsWith("❌ Battery") })
        assertTrue(l.any { it == "❌ IOS: OK · test-read HTTP 403" }); assertTrue(l.any { it.startsWith("✅ INVIDIOUS") })
        assertTrue(MusicDoctor.speak(s).contains("Battery Unrestricted"))
        assertTrue(MusicDoctor.headline(s.copy(mode = "direct", via = "NEWPIPE")).contains("screen off pe bhi"))
        MusicDoctor.clear(); repeat(30) { MusicDoctor.log(MusicDoctor.Try("X$it", false, "")) }
        assertEquals(24, MusicDoctor.recent().size); MusicDoctor.clear()
    }

    /** Opt-in (JARVIS_LIVE=1): the real resolvers from this box. */
    @Test fun liveResolvers() {
        assumeTrue(System.getenv("JARVIS_LIVE") == "1")
        MusicDoctor.clear()
        for (r in MusicResolve.ORDER) {
            val t0 = System.currentTimeMillis()
            val s = MusicChain.tryOne(null, r, "fsiPzT50ZiM")
            println("LIVE $r -> ${if (s != null) "OK itag=${s.itag} ${s.mime} via ${s.url.substringBefore("/videoplayback").take(60)}" else "FAIL"} (${System.currentTimeMillis() - t0} ms) :: ${MusicDoctor.recent().lastOrNull()?.detail}")
        }
    }
}
