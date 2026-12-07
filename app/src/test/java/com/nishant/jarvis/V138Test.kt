package com.nishant.jarvis

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** v1.38 camera vision: routing (positives, follow-ups in context, negatives vs screen / selfie / torch), fallback order, rate limit, idle stop, prompt. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class V138Test {
    @Before fun clean() { CameraCtx.reset(); CameraCtx.clock = { System.currentTimeMillis() } }
    @After fun after() { CameraCtx.reset() }
    private val K = CameraVisionParser.Kind::class

    private val LOOK_YES = listOf(
        "Jarvis mere samne kya hai", "jarvis mere saamne kya hai", "mere samne kya hai", "hey jarvis mere samne kya hai batao", "mere aage kya hai",
        "jarvis camera se dekh", "camera se dekho", "camera se dekh ke batao ye kya hai", "camera se dekhkar batao", "camera on karke batao",
        "camera on karke batao ye kya hai", "jarvis camera khol ke batao", "camera chalu karke dekho", "isko pehchano", "jarvis isko pehchano",
        "ye cheez pehchano", "is cheez ko pehchano", "what's in front of me", "what is in front of me", "jarvis what's in front of me",
        "what am i holding", "look through the camera", "mere haath mein kya hai", "samne wali cheez kya hai batao", "camera se pehchano",
        "जार्विस मेरे सामने क्या है", "मेरे सामने क्या है", "कैमरा से देखो", "कैमरा ऑन करके बताओ", "इसको पहचानो", "camera vision")
    private val LOOK_NO = listOf(
        "Jarvis screen par kya hai", "screen pe kya likha hai", "ye kya hai", "ye kya cheez hai", "what's this", "selfie lo", "selfie camera kholo",
        "photo kheencho", "photo click karo", "camera se photo lo", "torch on karo", "flash on karo", "camera kholo", "camera open karo", "open camera",
        "video call karo", "qr scan karo", "jarvis", "screenshot lo", "aur batao", "ye kitne ka hai", "kahan milega", "save kar", "is photo mein kya hai",
        "aaj ka mausam kya hai", "camera app kholo")
    private val CONTEXT = mapOf(
        "ye kya cheez hai" to "AGAIN", "ye kya hai" to "AGAIN", "ab ye?" to "AGAIN", "ab ye kya hai" to "AGAIN", "what's this" to "AGAIN", "isko pehchano" to "AGAIN",
        "aur batao" to "MORE", "aur batao iske baare mein" to "MORE", "tell me more" to "MORE", "ye kitne ka hai" to "PRICE", "iska price kya hai" to "PRICE",
        "kitne ka milega" to "PRICE", "ye kahan milega" to "WHERE", "kahan se kharidu" to "WHERE", "where can i buy this" to "WHERE",
        "save kar" to "SAVE", "isko save karo" to "SAVE", "photo save kar do" to "SAVE", "live on karo" to "LIVE_ON", "live mode off" to "LIVE_OFF",
        "camera flip karo" to "FLIP", "front camera" to "FLIP", "camera band karo" to "CLOSE", "ye khana safe hai kya" to "ASK", "ये कितने का है" to "PRICE",
        "और बताओ" to "MORE", "ये कहाँ मिलेगा" to "WHERE", "ये क्या चीज़ है" to "AGAIN")

    @Test fun lookPhrasesRouteToCamera() {
        assertTrue(LOOK_YES.size >= 25)
        for (p in LOOK_YES) {
            val a = CameraVisionParser.parse(p, false)
            assertNotNull("should open camera: $p", a); assertEquals(p, CameraVisionParser.Kind.LOOK, a!!.kind)
            val c = CommandParser.parse(p); assertTrue("$p → $c", c is Cmd.CameraLook)
        }
    }
    @Test fun negativesStayWhereTheyWere() {
        for (p in LOOK_NO) assertNull("not camera: $p", CameraVisionParser.parse(p, false))
        for (p in listOf("Jarvis screen par kya hai", "ye kya hai", "screen pe kya likha hai", "what's this", "ye kya cheez hai")) assertEquals(p, Cmd.ReadScreen, CommandParser.parse(p))
        assertTrue(CommandParser.parse("torch on karo") is Cmd.Torch)
        assertFalse(CommandParser.parse("selfie lo") is Cmd.CameraLook)
        assertFalse(CommandParser.parse("photo kheencho") is Cmd.CameraLook)
        assertFalse(CommandParser.parse("camera kholo") is Cmd.CameraLook)
        // the name alone never opens the camera (v1.34/v1.36 wake rules)
        for (p in listOf("jarvis", "hey jarvis", "जार्विस", "jarvis jarvis")) { assertNull(CameraVisionParser.parse(p, false)); assertNull(CameraVisionParser.parse(p, true)) }
    }
    @Test fun followUpsOnlyInCameraContext() {
        for ((p, k) in CONTEXT) {
            val a = CameraVisionParser.parse(p, cameraContext = true, screenOpen = true)
            assertNotNull("in context: $p", a); assertEquals(p, k, a!!.kind.name)
        }
        // out of context the same words are not camera (screen reading keeps "ye kya hai")
        for (p in listOf("aur batao", "ye kitne ka hai", "kahan milega", "save kar", "live on karo", "camera band karo", "ye kya cheez hai")) assertNull(p, CameraVisionParser.parse(p, false))
        // after the screen closed (answer < 60 s old) follow-ups still work, but close / live / flip do not
        assertEquals(CameraVisionParser.Kind.PRICE, CameraVisionParser.parse("ye kitne ka hai", true, screenOpen = false)!!.kind)
        assertNull(CameraVisionParser.parse("camera band karo", true, screenOpen = false))
        assertNull(CameraVisionParser.parse("live on karo", true, screenOpen = false))
        // context still never takes torch / selfie / screen
        assertNull(CameraVisionParser.parse("torch on karo", true)); assertNull(CameraVisionParser.parse("selfie lo", true))
        assertNull(CameraVisionParser.parse("screen par kya hai", true))
    }
    @Test fun cameraContextWindow() {
        var now = 1_000_000L; CameraCtx.clock = { now }
        assertFalse(CameraCtx.active())
        CameraCtx.screenOpen = true; assertTrue(CameraCtx.active())
        CameraCtx.screenOpen = false; CameraCtx.lastAnswerAt = now; now += 59_000; assertTrue(CameraCtx.active())
        now += 2_000; assertFalse(CameraCtx.active())
        // CommandParser follows the context
        CameraCtx.screenOpen = true
        assertTrue(CommandParser.parse("ye kya cheez hai") is Cmd.CameraLook)
        assertTrue(CommandParser.parse("ye kitne ka hai") is Cmd.CameraLook)
        CameraCtx.reset(); assertEquals(Cmd.ReadScreen, CommandParser.parse("ye kya cheez hai"))
    }

    // ---------------------------------------------------------------- fallback order
    private val look = CameraVisionParser.Ask(CameraVisionParser.Kind.LOOK, "Jarvis mere samne kya hai")
    private val bisleri = CameraEngine.Seen(listOf("Bottle" to 0.86f, "Plastic" to 0.71f, "Room" to 0.9f), listOf("Home good"))
    private val json = """```json
{"naam":"Bisleri paani ki bottle","brand":"Bisleri, 1 litre","kaam":"Peene ka packaged paani","khaas":["Seal tooti na ho","Thandi jagah rakho"],"daam":"₹20 - ₹25","savdhani":"","label":"Bisleri · 1L · MRP ₹20","bol":"Ye Bisleri ki 1 litre paani ki bottle hai. Daam lagbhag 20 rupaye."}
```"""
    @Test fun geminiFirstWithKeyAndNet() {
        var asked = ""; var seenCalled = false
        val a = CameraEngine.answer(CameraEngine.Input(look, hasKey = true, online = true), { seenCalled = true; bisleri }, { "BISLERI 1L" }, { p -> asked = p; json })
        assertEquals(CameraEngine.Source.GEMINI, a.source)
        assertEquals("Ye Bisleri ki 1 litre paani ki bottle hai. Daam lagbhag 20 rupaye.", a.spoken)
        assertTrue(a.card.contains("📷 Bisleri paani ki bottle") && a.card.contains("💰 India mein approx: ₹20 - ₹25") && a.card.contains("🔤 Label: Bisleri · 1L"))
        assertFalse("offline labeler not needed when Gemini answered", seenCalled)
        assertTrue(asked.contains("JSON") && asked.contains("daam") && asked.contains("savdhani") && asked.contains("mere samne kya hai"))
    }
    @Test fun quotaKeyAndNoNetFallBackOffline() {
        for ((code, note) in listOf(429 to "quota", 403 to "key", 0 to "Internet")) {
            val a = CameraEngine.answer(CameraEngine.Input(look, true, true), { bisleri }, { "BISLERI\n1L" }, { throw CameraEngine.VisionError(code, "x") })
            assertEquals(CameraEngine.Source.OFFLINE, a.source); assertTrue(a.note, a.note.contains(note))
            assertTrue(a.spoken, a.spoken.startsWith("Mujhe lagta hai ye bottle hai, label pe 'BISLERI · 1L' likha hai."))
            assertTrue(a.spoken.contains("internet + Gemini key chahiye"))
        }
        val noKey = CameraEngine.answer(CameraEngine.Input(look, false, true), { bisleri }, { "Bisleri 1L" }, { error("must not call Gemini without key") })
        assertEquals(CameraEngine.Source.OFFLINE, noKey.source); assertEquals("Gemini key nahi hai", noKey.note)
        val noNet = CameraEngine.answer(CameraEngine.Input(look, true, false), { bisleri }, null, { error("must not call Gemini offline") })
        assertEquals("Internet nahi hai", noNet.note); assertEquals("Mujhe lagta hai ye bottle hai. Poori info (brand, daam, kaam) ke liye internet + Gemini key chahiye.", noNet.spoken)
        assertTrue(noNet.card.contains("🔎 bottle 86%")); assertFalse("scene label 'Room' skipped", noNet.card.contains("Room"))
    }
    @Test fun ocrOnlyWhenLabelerMissing() {
        val a = CameraEngine.answer(CameraEngine.Input(look, false, false, labelerReady = false), { bisleri }, { "Parle-G\nOriginal Gluco Biscuits" }, null)
        assertEquals(CameraEngine.Source.OFFLINE_OCR, a.source); assertTrue(a.spoken, a.spoken.startsWith("Pehchan to pakki nahi, par is pe '"))
        val none = CameraEngine.answer(CameraEngine.Input(look, false, false), { CameraEngine.Seen() }, { "" }, null)
        assertEquals(CameraEngine.Source.NOTHING, none.source)
        val dark = CameraEngine.answer(CameraEngine.Input(look, true, true, dark = true), { bisleri }, null, { json })
        assertEquals(CameraEngine.Source.DARK, dark.source)
    }
    @Test fun unsureAndSafetyOffline() {
        val plant = CameraEngine.answer(CameraEngine.Input(look, false, false), { CameraEngine.Seen(listOf("Plant" to 0.62f, "Flower" to 0.58f)) }, null, null)
        assertTrue(plant.spoken, plant.spoken.startsWith("Pakka nahi, shayad paudha ya phool hai.")); assertTrue(plant.spoken.contains("pakka kar lena")); assertTrue(plant.card.contains("⚠️"))
    }
    @Test fun followUpsUseSameFrameAndSayWhenOffline() {
        val prev = "📷 Bisleri paani ki bottle\n💰 India mein approx: ₹20 - ₹25"
        var asked = ""
        val price = CameraVisionParser.Ask(CameraVisionParser.Kind.PRICE, "ye kitne ka hai")
        val a = CameraEngine.answer(CameraEngine.Input(price, true, true, previous = prev), null, null, { p -> asked = p; "Bisleri 1L ka MRP ₹20 hai, 12 ka pack ₹200-₹240 mein milta hai." })
        assertEquals(CameraEngine.Source.GEMINI, a.source); assertTrue(asked.contains(prev.take(40)) && asked.contains("daam") && asked.contains("ye kitne ka hai"))
        val off = CameraEngine.answer(CameraEngine.Input(CameraVisionParser.Ask(CameraVisionParser.Kind.WHERE, "kahan milega"), true, true, previous = prev), null, null, { throw CameraEngine.VisionError(429, "q") })
        assertTrue(off.spoken, off.spoken.startsWith("Kahan milega ye batane ke liye internet aur Gemini key chahiye (Aaj ka free Gemini quota khatam)"))
        assertTrue(CameraPrompt.followUp(CameraVisionParser.Kind.WHERE, "kahan milega", prev).contains("Koi link ya pata mat banao"))
    }
    @Test fun replyParserIsTolerant() {
        assertEquals("Bisleri paani ki bottle", CameraReply.parse(json)!!.naam)
        assertNull(CameraReply.parse("Ye ek bottle hai."))
        val i = CameraReply.parse("Sure! {\"naam\":\"Tulsi ka paudha\",\"brand\":\"N/A\",\"khaas\":\"Ayurveda mein use\",\"daam\":\"\",\"savdhani\":\"Pet ke liye theek\",\"bol\":\"\"}")!!
        assertEquals("", i.brand); assertEquals(listOf("Ayurveda mein use"), i.khaas)
        assertEquals("Ye Tulsi ka paudha hai. Pet ke liye theek", CameraReply.spoken(i))
        // plain-text Gemini answer still shows
        val a = CameraEngine.answer(CameraEngine.Input(look, true, true), null, null, { "Ye ek **steel** ki bottle hai." })
        assertEquals("Ye ek steel ki bottle hai.", a.spoken)
    }
    @Test fun promptBuilder() {
        val p = CameraPrompt.first("Jarvis mere samne kya hai", "BISLERI 1L", listOf("Bottle"))
        for (k in listOf("\"naam\"", "\"brand\"", "\"kaam\"", "\"khaas\"", "\"daam\"", "\"savdhani\"", "\"label\"", "\"bol\"", "India", "Hinglish", "dose kabhi mat batao", "BISLERI 1L", "Bottle")) assertTrue(k, p.contains(k))
        assertTrue(CameraPrompt.SYSTEM.contains("back camera") && CameraPrompt.SYSTEM.contains("shayad"))
        assertTrue(CameraPrompt.first("x".repeat(500)).length < 1400)
    }

    // ---------------------------------------------------------------- steady / rate / idle
    private fun sig(v: Int, noise: Int = 0) = IntArray(192) { (v + (if (it % 2 == 0) noise else -noise)).coerceIn(0, 255) }
    @Test fun steadyAfter1200ms() {
        val m = SteadyMeter()
        var t = 0L; assertFalse(m.feed(sig(100), t))
        for (k in 1..3) { t += 300; assertFalse(m.feed(sig(100, 2), t)) }   // 900 ms still
        t += 300; assertTrue(m.feed(sig(100, 3), t))                          // 1200 ms
        t += 30; assertFalse("movement resets", m.feed(sig(160), t))
        t += 1100; assertFalse(m.feed(sig(160), t)); t += 200; assertTrue(m.feed(sig(160), t))
        m.described(sig(160)); assertFalse(m.isNew(sig(165))); assertTrue(m.isNew(sig(60)))
        assertEquals(50, SteadyMeter.diff(sig(100), sig(150))); assertEquals(100, SteadyMeter.mean(sig(100)))
    }
    @Test fun rateLimitOnePer4s() {
        val r = VisionRate(4000)
        assertTrue(r.allow(10_000)); r.mark(10_000)
        assertFalse(r.allow(12_000)); assertEquals(2000, r.waitMs(12_000)); assertFalse(r.allow(13_999)); assertTrue(r.allow(14_000))
        // 60 s of live frames, one new steady object every second → max 15 Gemini calls
        val r2 = VisionRate(4000); var calls = 0
        for (s in 0 until 60) { val now = s * 1000L; if (r2.allow(now)) { r2.mark(now); calls++ } }
        assertEquals(15, calls)
        // the engine never calls Gemini when the live gate says no
        val a = CameraEngine.answer(CameraEngine.Input(look, true, true, rateOk = false), { bisleri }, null, { error("rate gate") })
        assertEquals(CameraEngine.Source.OFFLINE, a.source)
    }
    @Test fun liveStopsAfter60sIdle() {
        val l = LiveIdle(60_000)
        assertFalse(l.tick(0)); l.start(0); assertTrue(l.on)
        assertFalse(l.tick(30_000)); l.sawNew(30_000); assertFalse(l.tick(89_000))
        assertTrue(l.tick(90_000)); assertFalse(l.on); assertFalse("fires once", l.tick(200_000))
    }
    @Test fun hinglishLabels() {
        assertEquals("paudha", CameraLabels.hi("Plant")); assertEquals("kutta", CameraLabels.hi("Dog")); assertEquals("gizmo", CameraLabels.hi("Gizmo"))
        assertEquals(listOf("Bottle", "Plastic"), CameraLabels.rank(bisleri.labels).map { it.first })
        assertTrue(CameraLabels.careful(listOf("Food"))); assertFalse(CameraLabels.careful(listOf("Bottle")))
    }
}
