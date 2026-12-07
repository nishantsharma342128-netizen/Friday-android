package com.nishant.jarvis

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

/** v1.46 J2 pure parts with fake inputs (plain JVM). */
class V146J2CoreTest {
    private val IST = TimeZone.getTimeZone("Asia/Kolkata")
    private fun at(y: Int, mo: Int, d: Int, h: Int, mi: Int = 0): Long = Calendar.getInstance(IST).apply { clear(); set(y, mo - 1, d, h, mi, 0) }.timeInMillis

    // ------------------------------------------------------------------ briefing
    @Test fun briefingTimes() {
        assertEquals(8 to 0, J2Brief.time("subah 8 baje briefing dena"))
        assertEquals(18 to 0, J2Brief.time("shaam 6 baje briefing"))
        assertEquals(7 to 30, J2Brief.time("roz 7:30 briefing"))
        assertEquals(7 to 30, J2Brief.time("saade 7 baje briefing"))
        assertEquals(9 to 0, J2Brief.time("nau baje briefing sunana"))
        assertEquals(6 to 0, J2Brief.time("subah 6 briefing"))
        assertNull(J2Brief.time("briefing sunao"))
        val now = at(2026, 10, 31, 18, 30)
        assertEquals(at(2026, 11, 1, 8, 0), J2Brief.nextAt(8, 0, now, IST))
        assertEquals(at(2026, 10, 31, 20, 0), J2Brief.nextAt(20, 0, now, IST))
        assertEquals("subah 8 baje", J2Brief.hhmm(8, 0)); assertEquals("shaam 6:30 baje", J2Brief.hhmm(18, 30))
    }
    @Test fun briefingComposesAllParts() {
        val now = at(2026, 11, 2, 8, 0)
        val rems = J2Brief.todayReminders(listOf(at(2026, 11, 2, 18, 0) to "mummy ko call", at(2026, 11, 3, 9, 0) to "kal wala", at(2026, 11, 2, 7, 0) to "beet gaya"), now, IST)
        assertEquals(listOf("mummy ko call"), rems.map { it.text })
        val o = J2Brief.compose(now, IST, "Nishant", "Delhi mein abhi 24°C, saaf aasmaan.", listOf("India ne series jeeti - Times", "Naya phone launch - NDTV", "Baarish ka alert - ABP", "4th"),
            rems, listOf(J2Brief.Ev("Team call", at(2026, 11, 2, 11, 0), false), J2Brief.Ev("Diwali", at(2026, 11, 2, 0, 0), true)))
        assertTrue(o.card, o.card.contains("Good morning Nishant")); assertTrue(o.card.contains("Somvaar, 2 November"))
        assertTrue(o.card.contains("24°C")); assertTrue(o.card.contains("subah 11 baje — Team call")); assertTrue(o.card.contains("poora din — Diwali"))
        assertTrue(o.card.contains("shaam 6 baje — mummy ko call")); assertTrue(o.card.contains("India ne series jeeti")); assertFalse("source cut", o.card.contains("- Times"))
        assertFalse("only 3 headlines", o.card.contains("4th"))
        assertTrue(o.spoken.startsWith("Good morning Nishant. Aaj Somvaar, 2 November hai."))
        assertFalse("no emoji in speech", o.spoken.contains("📰"))
    }
    @Test fun briefingSaysWhatIsMissing() {
        val o = J2Brief.compose(at(2026, 11, 2, 8, 0), IST, "", null, emptyList(), emptyList(), null)
        assertTrue(o.card.contains("Boss")); assertTrue(o.card.contains("Mausam abhi nahi mila")); assertTrue(o.card.contains("permission nahi hai"))
        assertTrue(o.card.contains("Aaj koi reminder nahi")); assertTrue(o.card.contains("News abhi nahi mili"))
        val e = J2Brief.compose(at(2026, 11, 2, 8, 0), IST, "N", "x", emptyList(), emptyList(), emptyList())
        assertTrue(e.card.contains("calendar mein kuch nahi"))
    }

    // ------------------------------------------------------------------ cricket diff (fixture snapshots)
    private fun m(i1: List<Pair<Int, Int>>, i2: List<Pair<Int, Int>> = emptyList(), state: String = "In Progress", status: String = "India opt to bat", id: String = "1001") =
        CricketLive.Match(id, "India", "IND", "Australia", "AUS", "3rd ODI", "Aus tour", "ODI", state, status, i1.map { CricketLive.Inn(it.first, it.second, 20.0) }, i2.map { CricketLive.Inn(it.first, it.second, 10.0) }, "fixture")
    @Test fun scoreDiffEvents() {
        val s0 = J2Score.snap(m(listOf(48 to 1)))
        assertTrue("first poll is silent", J2Score.diff(null, s0).isEmpty())
        val s1 = J2Score.snap(m(listOf(52 to 2)))
        val e1 = J2Score.diff(s0, s1)
        assertEquals(listOf("wicket", "50"), e1.map { it.kind }); assertTrue(e1[0].text.contains("IND 52/2"))
        val s2 = J2Score.snap(m(listOf(104 to 2)))
        assertEquals(listOf("100"), J2Score.diff(s1, s2).map { it.kind })
        val s3 = J2Score.snap(m(listOf(160 to 5)))
        val e3 = J2Score.diff(s2, s3); assertEquals("wicket", e3[0].kind); assertTrue(e3[0].text.contains("3 WICKET")); assertTrue(e3[1].text.contains("150"))
        val s4 = J2Score.snap(m(listOf(160 to 5)))
        assertTrue("no change → nothing", J2Score.diff(s3, s4).isEmpty())
        // second innings starts: AUS milestones counted for AUS
        val s5 = J2Score.snap(m(listOf(250 to 10), listOf(55 to 0)))
        val e5 = J2Score.diff(s4, s5); assertTrue(e5.any { it.text.contains("AUS ke 50") })
        val s6 = J2Score.snap(m(listOf(250 to 10), listOf(240 to 10), state = "Complete", status = "India won by 10 runs"))
        val e6 = J2Score.diff(s5, s6); assertEquals("result", e6.last().kind); assertTrue(e6.last().text.contains("India won by 10 runs"))
        assertTrue("other match → reset", J2Score.diff(s5, J2Score.snap(m(listOf(10 to 1), id = "2002"))).isEmpty())
        assertEquals(s6, J2Score.Snap.dec(s6.enc()))
        assertEquals("india", J2Score.team("india ka score alert on karo"))
    }

    // ------------------------------------------------------------------ bills
    @Test fun billTotals() {
        val cases = listOf(
            "DMART\nRice 5kg 450.00\nOil 1L 180.00\nSub Total 630.00\nCGST 2.5% 15.75\nSGST 2.5% 15.75\nGrand Total 661.50\nCash 700.00\nChange 38.50" to 661.50,
            "Hotel Saravana\nMasala Dosa 2 x 90 180\nFilter Coffee 2 x 40 80\nTotal Qty: 4\nTOTAL Rs. 260/-\nThank you visit again" to 260.0,
            "RELIANCE SMART\nItems: 12\nTotal Items 12\nNet Amount ₹1,245.50\nYou Saved ₹120.00" to 1245.50,
            "Apollo Pharmacy\nPARACETAMOL 30.00\nDiscount 3.00\nAmount Payable: 27.00\nPh: 9876543210" to 27.0,
            "ZOMATO ORDER\nItem total 349\nDelivery fee 30\nTaxes 18.45\nGrand Total\n₹397.45" to 397.45,
            "Petrol Pump\nRate 103.44\nVolume 9.67 L\nAmount 1000.00\nGSTIN 07AAACR5055K1Z5" to 1000.0,
            "SuperMart\nSubtotal 1,000.00\nDiscount -100.00\nTax 45.00\nTotal 945.00\nBalance Change 55.00" to 945.0,
            "किराना स्टोर\nचीनी 45\nदाल 120\nकुल 165" to 165.0)
        for ((txt, want) in cases) { val t = J2Bill.total(txt); assertNotNull(txt, t); assertEquals(txt, want, t!!.amount, 0.001) }
        assertEquals("₹1,245.50", J2Bill.total(cases[2].first)!!.rs())
        assertNull(J2Bill.total("Hello world\nno numbers here"))
    }

    // ------------------------------------------------------------------ music
    @Test fun moodAndSleep() {
        assertEquals("gym", J2Mood.mood("gym wale gaane chalao")); assertEquals("padhai", J2Mood.mood("jarvis lofi bajao padhai ke liye"))
        assertEquals("sad", J2Mood.mood("koi sad song chala do")); assertEquals("neend", J2Mood.mood("neend ke liye music"))
        assertEquals("travel", J2Mood.mood("long drive songs")); assertNull(J2Mood.mood("arijit singh ke gaane"))
        val q = J2Mood.build(null, "romantic", "arijit")!!; assertTrue(q.collection); assertTrue(q.query.contains("romantic")); assertTrue(q.query.contains("arijit"))
        assertEquals("arijit ke gaane", J2Mood.build(null, null, "arijit")!!.label)
        assertEquals(J2Mood.Q("kesariya", "kesariya", false), J2Mood.build("kesariya", null, null))
        assertNull(J2Mood.build("", "", ""))
        assertEquals(30, J2Mood.sleepMinutes("30 minute baad gaana band kar do")); assertEquals(20, J2Mood.sleepMinutes("sleep timer 20 min"))
        assertEquals(30, J2Mood.sleepMinutes("aadhe ghante baad music band karo")); assertEquals(60, J2Mood.sleepMinutes("1 ghante baad gaana band"))
        assertEquals(15, J2Mood.sleepMinutes("pandrah minute mein gaane band")); assertNull(J2Mood.sleepMinutes("gaana band karo"))
    }

    // ------------------------------------------------------------------ WhatsApp
    @Test fun whatsappRingAndFormat() {
        val r = J2Wa.Ring(3)
        r.add(J2Wa.Msg("Rahul", "kal milte hai", 1_000)); r.add(J2Wa.Msg("Rahul", "kal milte hai", 2_000)); r.add(J2Wa.Msg("Mummy", "khana kha liya?", 3_000))
        r.add(J2Wa.Msg("Amit", "notes bhej", 4_000)); r.add(J2Wa.Msg("Priya", "ok", 5_000)); r.add(J2Wa.Msg("", "x", 6_000))
        assertEquals(listOf("Mummy", "Amit", "Priya"), r.all().map { it.sender })
        assertEquals("Rahul" to "", J2Wa.split("Rahul (2 messages)")); assertEquals("Rahul" to "Family", J2Wa.split("Family (5 messages): Rahul")); assertEquals("Amit" to "College", J2Wa.split("College: Amit"))
        assertEquals("rahul", J2Wa.senderAsked("rahul ne kya bheja")); assertEquals("rahul", J2Wa.senderAsked("whatsapp pe rahul ne kya bheja"))
        assertEquals("mummy", J2Wa.senderAsked("mummy ka message padho")); assertNull(J2Wa.senderAsked("kisne kya bheja")); assertNull(J2Wa.senderAsked("whatsapp ke naye msg sunao"))
        val now = 10 * 60_000L
        val msgs = listOf(J2Wa.Msg("Rahul", "kal milte hai", 2 * 60_000L), J2Wa.Msg("Mummy", "khana kha liya?", 8 * 60_000L), J2Wa.Msg("Rahul", "7 baje", 9 * 60_000L, "Gang"))
        val (card, spoken) = J2Wa.format(msgs, "rahul", now)
        assertTrue(card, card.contains("kal milte hai")); assertTrue(card.contains("(Gang)")); assertFalse(card.contains("khana")); assertTrue(spoken.startsWith("Rahul ne bheja: kal milte hai. 7 baje"))
        val all = J2Wa.format(msgs, null, now); assertTrue(all.second.startsWith("3 naye message. Rahul, Gang mein: 7 baje"))
        assertTrue(J2Wa.format(emptyList(), null, now).first.contains("koi naya message nahi"))
        assertTrue(J2Wa.format(msgs, "suresh", now).first.contains("suresh ka koi naya"))
    }

    // ------------------------------------------------------------------ trip
    @Test fun tripDaySplitter() {
        val it = "Din 1: subah 6 baje nikal, 280 km. Raat Chandigarh mein.\nDin 2: Manali local — Hadimba, Mall Road\nDay 3 - Solang valley\nDin 3: shaam aaraam\nkuch aur line"
        val d = J2Trip.split(it, listOf("Ride", "Local", "Local", "Wapas"), "2026-11-05", 0L, IST)
        assertEquals(4, d.size); assertEquals(at(2026, 11, 5, 7), d[0].at); assertEquals(at(2026, 11, 8, 7), d[3].at)
        assertTrue(d[0].text.startsWith("subah 6 baje nikal")); assertEquals("Solang valley shaam aaraam", d[2].text); assertEquals("Wapas", d[3].text)
        val noDate = J2Trip.split("", listOf("A", "B"), "", at(2026, 10, 31, 20), IST)
        assertEquals(at(2026, 11, 1, 7), noDate[0].at); assertEquals(2, noDate.size)
        assertTrue(J2Trip.split("", emptyList(), "2026-11-05", 0L, IST).isEmpty())
    }

    // ------------------------------------------------------------------ translator
    @Test fun translatorTurns() {
        assertEquals("ta", J2Trans.start("Tamil translator mode on karo")); assertEquals("ta", J2Trans.start("jarvis tamil translator chalu karo"))
        assertEquals("en", J2Trans.start("translator mode on karo")); assertEquals("bn", J2Trans.start("bangla interpreter mode"))
        assertNull(J2Trans.start("tamil mein baat karo")); assertNull(J2Trans.start("translator band karo")); assertNull(J2Trans.start("hello ko tamil mein translate karo"))
        assertTrue(J2Trans.stop("translator band karo")); assertTrue(J2Trans.stop("translator mode off")); assertTrue(J2Trans.stop("band karo translator")); assertFalse(J2Trans.stop("translator mode on karo"))
        val s = J2Trans.State(true, "hi", "ta")
        assertEquals(J2Trans.Turn("hi", "ta"), J2Trans.turn(s, "hinglish")); assertEquals(J2Trans.Turn("hi", "ta"), J2Trans.turn(s, "hi")); assertEquals(J2Trans.Turn("hi", "ta"), J2Trans.turn(s, null))
        assertEquals(J2Trans.Turn("ta", "hi"), J2Trans.turn(s, "ta")); assertEquals(J2Trans.Turn("te", "hi"), J2Trans.turn(s, "te"))
        val en = J2Trans.State(true, "hi", "en"); assertEquals(J2Trans.Turn("en", "hi"), J2Trans.turn(en, "en")); assertEquals(J2Trans.Turn("hi", "en"), J2Trans.turn(en, "hinglish"))
    }

    // ------------------------------------------------------------------ wallpaper
    @Test fun dailyWallpaper() {
        assertEquals(J2Wall.Daily(true, "anime", 7, 0), J2Wall.parse("roz subah 7 baje anime wallpaper badal dena"))
        assertEquals(J2Wall.Daily(true, "nature", 8, 0), J2Wall.parse("daily wallpaper change karo"))
        assertEquals(J2Wall.Daily(true, "superhero", 21, 0), J2Wall.parse("har din raat 9 baje marvel wallpaper"))
        assertFalse(J2Wall.parse("daily wallpaper band karo")!!.on)
        assertNull(J2Wall.parse("anime wala wallpaper laga do")); assertNull(J2Wall.parse("roz subah 7 baje utha dena"))
    }

    @Test fun pdfWriter() {
        val long = "https://www.google.com/maps/dir/?api=1&origin=28.6%2C77.2&destination=32.2%2C77.2&travelmode=driving&waypoints=" + "x".repeat(200)
        val b = String(J2Pdf.write(listOf("JARVIS Trip — Delhi → Manali" to 2, "kharcha ≈ ₹6,175" to 0, "Din 1" to 1, long to 0) + (1..120).map { "line $it" to 0 }), Charsets.ISO_8859_1)
        assertTrue(b.startsWith("%PDF-1.4")); assertTrue(b.trimEnd().endsWith("%%EOF")); assertTrue(b.contains("Delhi -> Manali")); assertTrue(b.contains("Rs 6,175"))
        assertTrue("2+ pages", Regex("/Count (\\d+)").find(b)!!.groupValues[1].toInt() >= 2)
        val xref = Regex("startxref\\n(\\d+)").find(b)!!.groupValues[1].toInt(); assertTrue(b.substring(xref).startsWith("xref"))
        assertFalse("no line longer than the page", b.lines().filter { it.startsWith("BT /F1 11") }.any { it.length > 140 })
    }
}
