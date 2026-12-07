package com.nishant.jarvis

import com.nishant.jarvis.GeminiVoiceCore as C
import com.nishant.jarvis.GeminiVoiceCore.Fail as F
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.util.Base64
import java.util.concurrent.CopyOnWriteArrayList

/** v1.57 Gemini awaaz: persona voices, exact Live JSON, fallback on 429 / no key / timeout, quota skip until reset, cache, no double-speak. */
class V157GeminiVoiceTest {

    // ------------------------------------------------------------------ persona → voice
    @Test fun personaVoices() {
        assertEquals("Charon", C.voiceFor(Persona.JARVIS)!!.voice)
        assertEquals("Leda", C.voiceFor(Persona.EDITH)!!.voice)      // v1.63: EDITH's own young/playful voice (was Sulafat)
        assertEquals("Aoede", C.voiceFor(Persona.FRIDAY)!!.voice)
        assertEquals("Charon", C.voiceFor("JARVIS")!!.voice)
        assertNull(C.voiceFor("custom_123")); assertNull(C.voiceFor(null))
        assertTrue(C.voiceFor(Persona.JARVIS)!!.style.contains("deep"))
        assertTrue(C.voiceFor(Persona.EDITH)!!.style.contains("sassy"))   // v1.63 EDITH style
        assertTrue(C.voiceFor(Persona.FRIDAY)!!.style.contains("cheerful"))
    }

    @Test fun setupAndTurnJsonExact() {
        val pv = C.voiceFor(Persona.JARVIS)!!
        val s = C.setupJson("gemini-3.8-live", pv)
        assertTrue(s.startsWith("{\"setup\":{\"model\":\"models/gemini-3.8-live\""))
        assertTrue(s.contains("\"responseModalities\":[\"AUDIO\"]"))
        assertTrue(s.contains("\"prebuiltVoiceConfig\":{\"voiceName\":\"Charon\"}"))
        assertTrue(s.contains("word for word"))
        val t = C.turnJson("Haan sir, \"coding\" mode on.\nनमस्ते")
        assertTrue(t.contains("\\\"coding\\\"")); assertTrue(t.contains("\\n")); assertTrue(t.contains("नमस्ते")); assertTrue(t.endsWith("\"turnComplete\":true}}"))
        assertEquals(listOf("gemini-3.8-live", "gemini-3.1-flash-live-preview"), C.MODELS)
        assertTrue(C.url("AIzaTEST").startsWith("wss://generativelanguage.googleapis.com/ws/google.ai.generativelanguage.v1beta.GenerativeService.BidiGenerateContent?key="))
        // the exact bytes for the live smoke test from the box
        val out = File(System.getProperty("java.io.tmpdir"), "gvoice_smoke.json")
        out.writeText("{\"jarvis\":" + C.setupJson("gemini-3.8-live", pv) + ",\"edith31\":" + C.setupJson("gemini-3.1-flash-live-preview", C.voiceFor(Persona.EDITH)!!) +
            ",\"friday\":" + C.setupJson("gemini-3.8-live", C.voiceFor(Persona.FRIDAY)!!) + ",\"turn\":" + C.turnJson("Haan sir, coding mode on kar diya, ab aaram se kaam karo.") +
            ",\"turn_hi\":" + C.turnJson("नमस्ते सर, मैं जार्विस हूँ। बताइए, आज क्या काम करना है?") + "}")
    }

    @Test fun parseServerFrames() {
        val pcm = ByteArray(480) { (it % 7).toByte() }
        val b64 = Base64.getEncoder().encodeToString(pcm)
        assertEquals(listOf(C.Msg.SetupDone), C.parse("{\"setupComplete\":{}}"))
        val a = C.parse("{\"serverContent\":{\"modelTurn\":{\"parts\":[{\"inlineData\":{\"mimeType\":\"audio/pcm;rate=24000\",\"data\":\"$b64\"}}]}}}")
        assertEquals(1, a.size); assertArrayEquals(pcm, (a[0] as C.Msg.Audio).pcm)
        val b = C.parse("{\"serverContent\":{\"modelTurn\":{\"parts\":[{\"inlineData\":{\"data\":\"$b64\",\"mimeType\":\"audio/pcm\"}}]},\"turnComplete\":true}}")
        assertTrue(b[0] is C.Msg.Audio); assertEquals(C.Msg.TurnDone, b.last())
        assertEquals(listOf(C.Msg.TurnDone), C.parse("{\"serverContent\":{\"turnComplete\":true}}"))
        assertTrue(C.parse("{\"serverContent\":{\"generationComplete\":true}}").isEmpty())
        val e = C.parse("{\"error\":{\"code\":429,\"message\":\"You exceeded your current quota\",\"status\":\"RESOURCE_EXHAUSTED\"}}")
        assertEquals(429, (e[0] as C.Msg.Error).code)
        assertEquals(F.QUOTA_DAY, C.classify(429, (e[0] as C.Msg.Error).message))
        assertTrue(C.parse("{\"goAway\":{\"timeLeft\":\"10s\"}}").contains(C.Msg.GoAway))
    }

    @Test fun classifyFailures() {
        assertEquals(F.QUOTA_DAY, C.classify(1011, "You exceeded your current quota, please check your plan and billing details."))
        assertEquals(F.QUOTA_DAY, C.classify(429, ""))
        assertEquals(F.QUOTA_DAY, C.classify(0, "RESOURCE_EXHAUSTED"))
        assertEquals(F.RATE_MINUTE, C.classify(429, "Quota exceeded for metric: generate_requests_per_model PerMinute"))
        assertEquals(F.BAD_KEY, C.classify(1008, "API key not valid. Please pass a valid API key."))
        assertEquals(F.BAD_KEY, C.classify(401, ""))
        assertEquals(F.MODEL, C.classify(1008, "models/gemini-9-live is not found for API version v1beta"))
        assertEquals(F.SOCKET, C.classify(0, "Unable to resolve host"))
        assertEquals(F.SOCKET, C.classify(1011, "Internal error encountered."))
    }

    // ------------------------------------------------------------------ quota skip until the Pacific midnight reset
    @Test fun quotaResetIsPacificMidnight() {
        val now = Instant.parse("2026-11-01T11:45:00Z").toEpochMilli()      // 5:15 PM IST, 3:45 AM PST
        val r = C.nextResetMs(now)
        assertEquals(Instant.parse("2026-11-02T08:00:00Z").toEpochMilli(), r)   // Nov 2 00:00 PST (US DST ended Nov 1, 09:00Z) = 1:30 PM IST
        assertEquals("kal 1:30 PM", C.resetLabel(r, now))
        val summer = Instant.parse("2026-07-10T05:00:00Z").toEpochMilli()  // 10:30 AM IST, 10 PM PDT Jul 9
        assertEquals(Instant.parse("2026-07-10T07:00:00Z").toEpochMilli(), C.nextResetMs(summer))   // midnight PDT = 1:30 PM IST
        assertEquals("aaj 12:30 PM", C.resetLabel(Instant.parse("2026-07-10T07:00:00Z").toEpochMilli(), summer))
        assertEquals("2026-11-01", C.ptDay(now))
    }

    @Test fun quotaBookSkipsUntilResetPerModel() {
        val now = Instant.parse("2026-11-01T11:45:00Z").toEpochMilli()
        val b = C.QuotaBook()
        assertNull(C.gate(true, true, true, b, now))
        b.note("gemini-3.8-live", F.QUOTA_DAY, now)
        assertEquals(listOf("gemini-3.1-flash-live-preview"), b.models(now))
        assertNull(C.gate(true, true, true, b, now))   // the other model still has its own quota
        b.note("gemini-3.1-flash-live-preview", F.QUOTA_DAY, now)
        assertEquals(F.QUOTA_DAY, C.gate(true, true, true, b, now))
        assertEquals(F.QUOTA_DAY, C.gate(true, true, true, b, now + 3600_000L))
        assertNull(C.gate(true, true, true, b, C.nextResetMs(now) + 1))   // back after midnight Pacific
        val d = C.QuotaBook.decode(b.encode())
        assertEquals(F.QUOTA_DAY, C.gate(true, true, true, d, now))
        // a socket error / timeout is NOT a skip: next line tries again
        val c = C.QuotaBook(); c.note("gemini-3.8-live", F.SOCKET, now); c.note("gemini-3.8-live", F.TIMEOUT, now)
        assertTrue(c.usable("gemini-3.8-live", now))
        // per-minute limit: about a minute only
        val m = C.QuotaBook(); C.MODELS.forEach { m.note(it, F.RATE_MINUTE, now) }
        assertEquals(F.RATE_MINUTE, C.gate(true, true, true, m, now)); assertNull(C.gate(true, true, true, m, now + 66_000L))
        assertEquals(F.OFF, C.gate(false, true, true, b, now)); assertEquals(F.NO_KEY, C.gate(true, false, true, C.QuotaBook(), now)); assertEquals(F.OFFLINE, C.gate(true, true, false, C.QuotaBook(), now))
    }

    @Test fun defaultOnOnlyWithKey() {
        assertTrue(C.isOn(null, true)); assertFalse(C.isOn(null, false)); assertFalse(C.isOn(false, true)); assertFalse(C.isOn(true, false))
    }

    // ------------------------------------------------------------------ cache
    @Test fun cacheKeyAndLruEvict() {
        val k = C.cacheKey("jarvis", "Charon", "Haan  sir ")
        assertEquals(k, C.cacheKey("JARVIS", "Charon", "Haan sir"))
        assertNotEquals(k, C.cacheKey("edith", "Sulafat", "Haan sir"))
        assertEquals(32, k.length)
        assertTrue(C.cacheable("Haan sir")); assertFalse(C.cacheable("x".repeat(301))); assertFalse(C.cacheable("  "))
        val mb = 1024L * 1024
        val es = listOf(C.Entry("old", 10 * mb, 100), C.Entry("mid", 12 * mb, 200), C.Entry("new", 12 * mb, 300))
        assertEquals(listOf("old"), C.evict(es))           // 34 MB → drop least-recently-used until ≤ 30 MB
        assertTrue(C.evict(es.take(2)).isEmpty())
        assertEquals(listOf("a", "b"), C.evict(listOf(C.Entry("c", 26 * mb, 9), C.Entry("a", 5 * mb, 1), C.Entry("b", 5 * mb, 2))))
        assertEquals("1.0 MB", C.mb(mb)); assertEquals(1000L, C.pcmMs(48_000))
    }

    @Test fun keyNeverLeaks() {
        val key = "AIzaSyD-0123456789abcdefghijklmnop"
        val r = C.redact("failed wss://x?key=$key and $key", key)
        assertFalse(r.contains(key)); assertFalse(r.contains("AIza"))
        assertFalse(C.setupJson("gemini-3.8-live", C.voiceFor(Persona.FRIDAY)!!).contains("key"))
    }

    // ------------------------------------------------------------------ the engine with a fake WebSocket / speaker / cache
    private class Rec : GeminiVoiceEngine.Out {
        val ev = CopyOnWriteArrayList<String>()
        override fun start(id: String) { ev.add("start") }
        override fun done(id: String) { ev.add("done") }
        override fun fallback(id: String, why: C.Fail) { ev.add("fallback:$why") }
    }
    private class FakePlayer : GeminiVoiceEngine.Player {
        var bytes = 0; var drained = false; var released = false
        override fun write(pcm: ByteArray): Boolean { bytes += pcm.size; return !released }
        override fun drain() { drained = true }
        override fun release() { released = true }
    }
    private class MemCache : GeminiVoiceEngine.Cache {
        val m = HashMap<String, ByteArray>(); var plays = 0
        override fun play(key: String, onStart: () -> Unit, stopped: () -> Boolean): Boolean { if (!m.containsKey(key)) return false; plays++; onStart(); return true }
        override fun put(key: String, pcm: ByteArray) { m[key] = pcm }
    }
    private class Env(var on: Boolean = true, var key: String = "AIzaTESTKEY12345678901234", var online: Boolean = true) : GeminiVoiceEngine.Env {
        var b = C.QuotaBook(); var lines = 0; var saved = 0
        override fun on() = on
        override fun key() = key
        override fun online() = online
        override fun book() = b
        override fun saveBook(b: C.QuotaBook) { this.b = b; saved++ }
        override fun countLine() { lines++ }
    }
    /** Script per model: what the server does after the client turn. */
    private class FakeWs(val script: (model: String, sink: (GeminiVoiceEngine.Event) -> Unit) -> Unit) : GeminiVoiceEngine.Transport {
        val opened = ArrayList<String>(); val sent = ArrayList<String>(); var lastUrl = ""
        override fun open(url: String, setupJson: String, sink: (GeminiVoiceEngine.Event) -> Unit): GeminiVoiceEngine.Conn {
            lastUrl = url
            val model = Regex("models/([^\"]+)").find(setupJson)!!.groupValues[1]; opened.add(model)
            sink(GeminiVoiceEngine.Event.Frame("{\"setupComplete\":{}}"))
            return object : GeminiVoiceEngine.Conn {
                override fun send(text: String): Boolean { sent.add(text); script(model, sink); return true }
                override fun close() {}
            }
        }
    }
    private fun audio(n: Int = 4800) = "{\"serverContent\":{\"modelTurn\":{\"parts\":[{\"inlineData\":{\"mimeType\":\"audio/pcm;rate=24000\",\"data\":\"" + Base64.getEncoder().encodeToString(ByteArray(n)) + "\"}}]}}}"
    private val done = "{\"serverContent\":{\"turnComplete\":true}}"
    private val pv = C.voiceFor(Persona.JARVIS)!!

    private fun engine(ws: GeminiVoiceEngine.Transport, env: Env, cache: MemCache = MemCache(), player: FakePlayer = FakePlayer(), first: Long = 300L) =
        GeminiVoiceEngine(ws, { player }, cache, env, firstAudioMs = first, stallMs = 300L)

    @Test fun liveSpeaksOnceAndCaches() {
        val ws = FakeWs { _, s -> s(GeminiVoiceEngine.Event.Frame(audio())); s(GeminiVoiceEngine.Event.Frame(audio())); s(GeminiVoiceEngine.Event.Frame(done)) }
        val env = Env(); val cache = MemCache(); val pl = FakePlayer(); val out = Rec()
        val e = engine(ws, env, cache, pl)
        assertEquals(GeminiVoiceEngine.Result.LIVE, e.run(GeminiVoiceEngine.Job("u1", "Haan sir", pv, out)))
        assertEquals(listOf("start", "done"), out.ev)
        assertEquals(9600, pl.bytes); assertTrue(pl.drained)
        assertEquals(1, env.lines); assertEquals(1, cache.m.size)
        assertEquals(listOf("gemini-3.8-live"), ws.opened)
        assertTrue(ws.sent[0].contains("Haan sir"))
        // repeat line → saved audio, no new Live session, still exactly one start + done
        val out2 = Rec()
        assertEquals(GeminiVoiceEngine.Result.CACHE, e.run(GeminiVoiceEngine.Job("u2", "Haan  sir", pv, out2)))
        assertEquals(listOf("start", "done"), out2.ev); assertEquals(1, ws.opened.size); assertEquals(1, cache.plays)
        // cache hit works even offline
        env.online = false
        assertEquals(GeminiVoiceEngine.Result.CACHE, e.run(GeminiVoiceEngine.Job("u3", "Haan sir", pv, Rec())))
    }

    @Test fun quota429FallsBackOnceAndSkipsUntilReset() {
        val ws = FakeWs { _, s -> s(GeminiVoiceEngine.Event.Closed(1011, "You exceeded your current quota, please check your plan and billing details.")) }
        val env = Env(); val out = Rec()
        val e = engine(ws, env)
        assertEquals(GeminiVoiceEngine.Result.FALLBACK, e.run(GeminiVoiceEngine.Job("u1", "Kaam ho gaya sir", pv, out)))
        assertEquals(listOf("fallback:QUOTA_DAY"), out.ev)          // the old voice speaks it — exactly once
        assertEquals(C.MODELS, ws.opened)                            // both models tried (each has its own quota)
        assertTrue(env.b.blockedUntil(System.currentTimeMillis()) >= C.nextResetMs(System.currentTimeMillis()) - 1000)
        // next line: no Live attempt at all until the reset
        val out2 = Rec()
        assertEquals(GeminiVoiceEngine.Result.FALLBACK, e.run(GeminiVoiceEngine.Job("u2", "Agla kaam", pv, out2)))
        assertEquals(listOf("fallback:QUOTA_DAY"), out2.ev); assertEquals(2, ws.opened.size)
    }

    @Test fun handshake429FallsBack() {
        val ws = object : GeminiVoiceEngine.Transport {
            override fun open(url: String, setupJson: String, sink: (GeminiVoiceEngine.Event) -> Unit): GeminiVoiceEngine.Conn {
                sink(GeminiVoiceEngine.Event.Failed(429, "Too Many Requests")); return object : GeminiVoiceEngine.Conn { override fun send(text: String) = false; override fun close() {} }
            }
        }
        val out = Rec()
        assertEquals(GeminiVoiceEngine.Result.FALLBACK, engine(ws, Env()).run(GeminiVoiceEngine.Job("u", "Haan", pv, out)))
        assertEquals(listOf("fallback:QUOTA_DAY"), out.ev)
    }

    @Test fun noKeyOffAndOfflineFallBackWithoutNetwork() {
        val ws = FakeWs { _, _ -> fail("must not connect") }
        val o1 = Rec(); engine(ws, Env(key = "")).run(GeminiVoiceEngine.Job("a", "Haan", pv, o1)); assertEquals(listOf("fallback:NO_KEY"), o1.ev)
        val o2 = Rec(); engine(ws, Env(on = false)).run(GeminiVoiceEngine.Job("b", "Haan", pv, o2)); assertEquals(listOf("fallback:OFF"), o2.ev)
        val o3 = Rec(); engine(ws, Env(online = false)).run(GeminiVoiceEngine.Job("c", "Haan", pv, o3)); assertEquals(listOf("fallback:OFFLINE"), o3.ev)
        assertTrue(ws.opened.isEmpty())
    }

    @Test fun firstModelErrorTriesSecond() {
        val ws = FakeWs { m, s -> if (m == "gemini-3.8-live") s(GeminiVoiceEngine.Event.Closed(1011, "Internal error encountered.")) else { s(GeminiVoiceEngine.Event.Frame(audio())); s(GeminiVoiceEngine.Event.Frame(done)) } }
        val env = Env(); val out = Rec()
        assertEquals(GeminiVoiceEngine.Result.LIVE, engine(ws, env).run(GeminiVoiceEngine.Job("u", "Haan", pv, out)))
        assertEquals(listOf("start", "done"), out.ev); assertEquals(C.MODELS, ws.opened)
        assertTrue(env.b.usable("gemini-3.8-live", System.currentTimeMillis()))   // a one-off error is not a skip
    }

    @Test fun timeoutFallsBackAndLateAudioIsNotPlayed() {
        var sinkRef: ((GeminiVoiceEngine.Event) -> Unit)? = null
        val ws = FakeWs { _, s -> sinkRef = s }     // server silent
        val pl = FakePlayer(); val out = Rec()
        val t0 = System.currentTimeMillis()
        assertEquals(GeminiVoiceEngine.Result.FALLBACK, engine(ws, Env(), player = pl, first = 250L).run(GeminiVoiceEngine.Job("u", "Haan", pv, out)))
        assertTrue(System.currentTimeMillis() - t0 < 2000)
        assertEquals(listOf("fallback:TIMEOUT"), out.ev)
        assertEquals(1, ws.opened.size)            // a timeout does not start a second 4 s wait
        sinkRef?.invoke(GeminiVoiceEngine.Event.Frame(audio()))   // audio that comes after the fallback: ignored
        assertEquals(0, pl.bytes); assertEquals(listOf("fallback:TIMEOUT"), out.ev)
    }

    @Test fun noDoubleSpeakWhenErrorAfterAudioStarted() {
        val ws = FakeWs { _, s -> s(GeminiVoiceEngine.Event.Frame(audio())); s(GeminiVoiceEngine.Event.Closed(1011, "You exceeded your current quota")) }
        val env = Env(); val out = Rec(); val cache = MemCache()
        assertEquals(GeminiVoiceEngine.Result.LIVE_PARTIAL, engine(ws, env, cache).run(GeminiVoiceEngine.Job("u", "Haan sir kaam ho gaya", pv, out)))
        assertEquals(listOf("start", "done"), out.ev)       // no fallback after Gemini already spoke
        assertTrue(cache.m.isEmpty()); assertEquals(0, env.lines)   // a cut line is not saved
        // stalled mid-line → ends, still no second voice
        val ws2 = FakeWs { _, s -> s(GeminiVoiceEngine.Event.Frame(audio())) }
        val out2 = Rec()
        assertEquals(GeminiVoiceEngine.Result.LIVE_PARTIAL, engine(ws2, Env()).run(GeminiVoiceEngine.Job("u2", "Haan", pv, out2)))
        assertEquals(listOf("start", "done"), out2.ev)
    }

    @Test fun version() {
        assertTrue(AppVersion.NAME >= "1.57.1"); assertTrue(AppVersion.CODE >= 64)   // v1.57.2 hotfix keeps this green   // v1.57.1 hotfix
        val g = File("build.gradle").readText(); assertTrue(g.contains("versionCode ${AppVersion.CODE}")); assertTrue(g.contains("versionName '${AppVersion.NAME}'"))
        assertTrue(g.contains("okhttp3:okhttp"))
    }

    @Test fun arbiterOneWinner() {
        val a = C.Arbiter(); assertTrue(a.fallback()); assertFalse(a.startLive()); assertFalse(a.fallback())
        val b = C.Arbiter(); assertTrue(b.startLive()); assertFalse(b.fallback()); assertTrue(b.liveStarted)
        val c = C.Arbiter(); assertTrue(c.cancel()); assertFalse(c.startLive()); assertFalse(c.fallback())
    }

    @Test fun stoppedJobSaysNothing() {
        val ws = FakeWs { _, s -> s(GeminiVoiceEngine.Event.Frame(audio())); s(GeminiVoiceEngine.Event.Frame(done)) }
        val out = Rec()
        assertEquals(GeminiVoiceEngine.Result.STOPPED, engine(ws, Env()).run(GeminiVoiceEngine.Job("u", "Haan", pv, out)) { true })
        assertTrue(out.ev.isEmpty())
    }

    @Test fun badKeySkipsBothModels() {
        val ws = FakeWs { _, s -> s(GeminiVoiceEngine.Event.Closed(1008, "API key not valid. Please pass a valid API key.")) }
        val env = Env(); val out = Rec()
        engine(ws, env).run(GeminiVoiceEngine.Job("u", "Haan", pv, out))
        assertEquals(listOf("fallback:BAD_KEY"), out.ev); assertEquals(1, ws.opened.size)
        assertEquals(F.BAD_KEY, C.gate(true, true, true, env.b, System.currentTimeMillis()))
    }
}
