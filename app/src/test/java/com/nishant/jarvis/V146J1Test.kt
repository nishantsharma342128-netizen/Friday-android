package com.nishant.jarvis

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.assertFalse
import org.junit.Test
import java.io.File
import java.util.Calendar
import java.util.TimeZone

/** v1.46 J1 pure parts: router fixes (+ variants, + "doesn't steal"), storage text, contact disambiguation, memory v2, files query, lock schedule. */
class V146J1Test {
    private fun tool(p: String) = HfRouter.route(p)?.tool ?: "chat"
    private fun args(p: String) = HfRouter.route(p)?.args ?: emptyMap()
    private val IST = TimeZone.getTimeZone("Asia/Kolkata")
    private fun at(y: Int, mo: Int, d: Int, h: Int = 12, mi: Int = 0): Long = Calendar.getInstance(IST).apply { clear(); set(y, mo - 1, d, h, mi, 0) }.timeInMillis
    private fun report(name: String, text: String) { try { File("/tmp/v146/j1").mkdirs(); File("/tmp/v146/j1/$name").writeText(text) } catch (_: Exception) {} }

    /** The 5 named bugs + 25 variants written for v1.46 (not part of the v1.45 held-out set). */
    private val FIX = listOf(
        "phone me kitna storage bacha hai" to "device_info", "mere phone mein kitni jagah bachi hai" to "device_info", "storage kitna hai" to "device_info", "phone ka storage full hai kya" to "device_info",
        "ram kitni free hai" to "device_info", "kitna space bacha hai phone me" to "device_info",
        "bas chup ho ja" to "listen_stop", "chup ho jao" to "listen_stop", "bas karo yaar" to "listen_stop", "jarvis chup" to "listen_stop", "shut up" to "listen_stop", "achha bas" to "listen_stop",
        "timr lagao 10 minute" to "timer", "timer lagao 5 minute ka" to "timer", "taimar 2 minute" to "timer", "15 min ka timr laga do" to "timer", "ek ghante ka timer lagao" to "timer",
        "awaj thodi badha do" to "volume", "awaaz kam karo" to "volume", "awaz full kar do" to "volume", "volume 40 percent karo" to "volume", "aawaz band karo" to "volume", "sound thoda tez karo" to "volume",
        "friday mode on karo" to "persona_switch", "edith mode on karo" to "persona_switch", "jarvis mode on" to "persona_switch", "friday mode chalu karo" to "persona_switch",
        "bhai papa ka number milao" to "call", "rahul ko call karo" to "call", "mummy ko phone lagao" to "call",
        "last notification padh" to "notif_last", "aakhri notification kya hai" to "notif_last", "kiske mesage aaye hain padh ke sunao" to "read_notifications",
        "screenshot le" to "phone_nav", "screenshot lo jaldi" to "phone_nav", "dnd on kar de meeting hai" to "dnd",
        "subscribe button pe tap kar" to "tap", "mere remainders kaun kaun se hain" to "reminders_list", "ek note likh do: video ka thumbnail red rakhna" to "note_save",
        "sab features theek chal rahe hain check karo" to "self_check", "what did i copy last" to "clipboard_read", "copy that to clipboard" to "clipboard_copy",
        "is page pe price kitna likha hai" to "read_screen")
    /** Commands these rules must NOT steal (the old/other routes keep them). */
    private val KEEP = listOf("instagram kholo", "youtube pe lofi chalao", "aaj ka mausam kaisa hai", "6 baje yaad dilana mummy ko call karna hai", "wifi on karo", "bluetooth band karo",
        "awaaz badlo", "torch jalao", "battery kitni hai", "5 minute ka timer lagao", "alarm 6 baje ka lagao", "rahul ko whatsapp pe message bhejo ki kal milte hain",
        "friday se baat karo", "dark mode on karo", "gaana bajao", "photo banao ek sher ki", "black hole kya hota hai", "ye copy karo", "screen par kya likha hai", "meri files dikhao",
        "storage ki permission do", "mummy ko video call karo", "chup chaap kaam karo aur ek app banao")

    @Test fun routerFixesAndVariants() {
        val bad = FIX.filter { (p, w) -> tool(p) != w }.map { (p, w) -> "$p → ${tool(p)} (want $w)" }
        report("j1_router_fixes.txt", "fixed phrases: ${FIX.size - bad.size}/${FIX.size}\n" + bad.joinToString("\n"))
        assertTrue(bad.joinToString("\n"), bad.isEmpty())
        assertEquals("10", args("timr lagao 10 minute")["minutes"]); assertEquals("60", args("ek ghante ka timer lagao")["minutes"])
        assertEquals("up", args("awaj thodi badha do")["op"]); assertEquals("down", args("awaaz kam karo")["op"]); assertEquals("40", args("volume 40 percent karo")["percent"]); assertEquals("mute", args("aawaz band karo")["op"])
        assertEquals("friday", args("friday mode on karo")["who"]); assertEquals("edith", args("edith mode on karo")["who"])
        assertEquals("papa", args("bhai papa ka number milao")["contact"]); assertEquals("rahul", args("rahul ko call karo")["contact"])
        assertEquals("subscribe", args("subscribe button pe tap kar")["text"])
    }
    @Test fun doesNotStealOtherCommands() {
        val stolen = KEEP.filter { p -> J1Route.route(HfText.strip(HfTyped.fix(p)), p) != null && J1Route.route(HfText.strip(HfTyped.fix(p)), p)?.tool !in setOf("timer", "persona_switch") }
        // the two allowed overlaps route to the SAME tool the old chain picks
        assertEquals("5 minute ka timer", "timer", tool("5 minute ka timer lagao")); assertEquals("friday", "persona_switch", tool("friday se baat karo"))
        assertTrue("stolen: $stolen", stolen.isEmpty())
        assertEquals("settings_panel", tool("wifi on karo")); assertEquals("settings_panel", tool("bluetooth band karo")); assertEquals("open_app", tool("instagram kholo"))
    }

    private fun corpus(name: String): List<Pair<String, String>> = (javaClass.classLoader!!.getResourceAsStream("v145/$name.tsv") ?: File("src/test/resources/v145/$name.tsv").inputStream())
        .bufferedReader().readLines().filter { it.contains('\t') }.map { it.substringBefore('\t').trim() to it.substringAfter('\t').trim() }
    private fun score(rows: List<Pair<String, String>>): Pair<Int, List<String>> { var ok = 0; val miss = ArrayList<String>()
        for ((p, w) in rows) { val g = HfRouter.route(p)?.tool ?: "chat"; if (g == w) ok++ else miss.add("$p\twant=$w\tgot=$g") }; return ok to miss }
    /** The v1.45 held-out (160) + blind (320) sets, measured with and without the J1 rules (J2/F/E slices as they are in this copy). */
    @Test fun heldOutBeforeAfter() {
        val ho = corpus("holdout"); val bl = corpus("corpus")
        J1Route.enabled = false; val (hb, _) = score(ho); val (bb, _) = score(bl)
        J1Route.enabled = true; val (ha, hm) = score(ho); val (ba, bm) = score(bl)
        val pct = { n: Int, d: Int -> String.format("%.1f%%", n * 100.0 / d) }
        report("router_heldout.txt", "HELD-OUT (${ho.size}): before J1 ${hb} = ${pct(hb, ho.size)}  after J1 ${ha} = ${pct(ha, ho.size)}\nBLIND (${bl.size}): before ${bb} = ${pct(bb, bl.size)}  after ${ba} = ${pct(ba, bl.size)}\n" +
            "(the held-out misses were looked at while writing the J1 rules, so 'after' is no longer a blind number; V146J1Test.FIX is the fresh variant set)\n\nHELD-OUT MISSES\n" + hm.joinToString("\n") + "\n\nBLIND MISSES\n" + bm.joinToString("\n"))
        assertTrue("held-out $hb → $ha", ha >= hb); assertTrue("blind $bb → $ba", ba >= bb); assertTrue(ha * 100 >= 85 * ho.size)
    }

    @Test fun storageTextSpeaksFreeAndTotal() {
        val (t, s) = J1Route.storageText(12L * 1073741824L, 64L * 1073741824L, 1536L * 1048576L, 4L * 1073741824L, "Samsung SM-M065F", "16")
        assertTrue(t, t.contains("12.0 GB khaali / 64.0 GB total")); assertTrue(s, s.contains("12.0 GB jagah khaali")); assertTrue(s.contains("64.0 GB"))
        val (t2, s2) = J1Route.storageText(3L * 1073741824L, 64L * 1073741824L, 0, 0, "x", "16"); assertTrue(t2.contains("⚠️")); assertTrue(s2.contains("Jagah kam"))
    }

    private val BOOK = listOf(J1Contacts.C("Rahul Sharma", "+91 98765 43210"), J1Contacts.C("Rahul Gym", "98111 22233"), J1Contacts.C("Mummy", "9000000001"), J1Contacts.C("Papa", "9000000002"),
        J1Contacts.C("Rahul Sharma", "+919876543210"), J1Contacts.C("Rohit", "9000000003"), J1Contacts.C("Priya Didi", "9000000004"), J1Contacts.C("Amit Kumar", "9000000005"), J1Contacts.C("Amit Kumar", "9333333333"))
    @Test fun contactDisambiguation() {
        val r = J1Contacts.match("rahul", BOOK); assertEquals(listOf("Rahul Gym", "Rahul Sharma"), r.map { it.name })   // same number twice = one
        assertEquals(listOf("Rahul Sharma"), J1Contacts.match("rahul sharma", BOOK).map { it.name })
        assertEquals(listOf("Mummy"), J1Contacts.match("mummy", BOOK).map { it.name })
        assertEquals(listOf("Priya Didi"), J1Contacts.match("priya", BOOK).map { it.name })
        assertTrue(J1Contacts.match("suresh", BOOK).isEmpty())
        assertEquals(2, J1Contacts.match("amit", BOOK).size)   // same name, 2 numbers → ask
        val q = J1Contacts.question("rahul", r); assertTrue(q, q.contains("2 mile") && q.contains("1. Rahul Gym") && q.contains("2. Rahul Sharma"))
        assertEquals(0, J1Contacts.pick("pehla", r)); assertEquals(1, J1Contacts.pick("doosra wala", r)); assertEquals(1, J1Contacts.pick("2", r)); assertEquals(1, J1Contacts.pick("sharma", r))
        assertEquals(0, J1Contacts.pick("gym wala", r)); assertEquals(-1, J1Contacts.pick("nahi rehne do", r)); assertNull(J1Contacts.pick("pata nahi kaun", r)); assertEquals(1, J1Contacts.pick("last wala", r))
    }

    @Test fun memoryCategoriesAndBirthdays() {
        assertEquals("dates", J1Memory.classify("mummy ka birthday 5 may hai")); assertEquals("dates", J1Memory.classify("meri anniversary 12 december ko hai"))
        assertEquals("preferences", J1Memory.classify("mujhe paneer pasand hai")); assertEquals("preferences", J1Memory.classify("meri favourite movie iron man hai"))
        assertEquals("people", J1Memory.classify("rahul mera best friend hai")); assertEquals("people", J1Memory.classify("papa ka number 98765 hai"))
        assertEquals("other", J1Memory.classify("meri car ka number 1234 hai"))
        assertEquals("dates", J1Memory.categoryWord("dates wali yaadein batao")); assertEquals("people", J1Memory.categoryWord("logon ke baare mein kya yaad hai")); assertEquals("preferences", J1Memory.categoryWord("meri pasand kya yaad hai"))
        assertEquals("people", J1Memory.categoryOf("people", "x")); assertEquals("dates", J1Memory.categoryOf(null, "papa ka birthday 3 march"))
        val b = J1Memory.birthday("mummy ka birthday 5 may hai")!!; assertEquals("mummy", b.who); assertEquals(5, b.month); assertEquals(5, b.day); assertEquals("birthday", b.kind)
        val a = J1Memory.birthday("meri anniversary 12 december ko hai")!!; assertEquals("anniversary", a.kind); assertEquals(12, a.month); assertEquals("aap", a.who)
        assertEquals(3, J1Memory.birthday("rahul ka janamdin march 3 ko hai")!!.month); assertEquals(8, J1Memory.birthday("didi ka bday 15/08")!!.month)
        assertNull(J1Memory.birthday("mera birthday hai")); assertNull(J1Memory.birthday("meri car laal hai"))
        // next 9 AM: Oct 31 2026 → 5 May 2027; Dec 12 → this year
        assertEquals(at(2027, 5, 5, 9), J1Memory.nextYearly(5, 5, at(2026, 10, 31), IST)); assertEquals(at(2026, 12, 12, 9), J1Memory.nextYearly(12, 12, at(2026, 10, 31), IST))
        assertEquals(at(2028, 2, 29, 9), J1Memory.nextYearly(2, 29, at(2026, 10, 31), IST))   // leap day waits for a leap year
        assertEquals(at(2027, 12, 12, 9), J1Memory.nextYearlyFrom(at(2026, 12, 12, 9), at(2026, 12, 12, 9) + 1000, IST))
        assertTrue(J1Memory.reminderText(b).contains("mummy ka birthday"))
    }
    @Test fun memoryWhenListAndRelevantBlock() {
        val facts = listOf(LongMemory.Fact(1, "meri car ka number 1234 hai", at(2026, 10, 12)), LongMemory.Fact(2, "mummy ka birthday 5 may hai", at(2026, 9, 1)), LongMemory.Fact(3, "mujhe paneer pasand hai", at(2026, 10, 30)))
        assertEquals("car number", J1Memory.whenQuery("maine car ka number kab bataya tha"))
        val (t, s) = J1Memory.whenText("car number", facts, at(2026, 10, 31), IST); assertTrue(t, t.contains("12 Oct 2026") && t.contains("19 din pehle")); assertTrue(s.contains("12 Oct 2026"))
        assertTrue(J1Memory.whenText("bike ki chabi", facts, at(2026, 10, 31), IST).first.contains("yaad nahi"))
        val withCat = facts.map { it to J1Memory.classify(it.text) }
        val (lt, _) = J1Memory.listText("all", withCat, IST); assertTrue(lt, lt.contains("📅 Tareekhein (1)") && lt.contains("❤️ Pasand (1)") && lt.contains("📌 Baaki (1)"))
        assertTrue(J1Memory.listText("people", withCat, IST).first.contains("abhi kuch nahi"))
        val blk = J1Memory.relevantBlock("dinner mein kya order karu, kuch suggest karo", withCat, at(2026, 10, 31), 600, IST)
        assertTrue(blk, blk.lines()[1].contains("paneer"))     // preference first for a suggestion question
        val blk2 = J1Memory.relevantBlock("car ka number kya hai", withCat, at(2026, 10, 31), 600, IST); assertTrue(blk2, blk2.lines()[1].contains("1234"))
        assertTrue(J1Memory.relevantBlock("kuch bhi", withCat, at(2027, 5, 1), 600, IST).lines()[1].contains("birthday"))   // birthday in 4 days floats up
        // router: memory tools
        assertEquals("memory_when", tool("maine car ka number kab bataya tha")); assertEquals("memory_remember", tool("yaad rakhna mummy ka birthday 5 may hai"))
        assertEquals("memory_recall", tool("dates wali yaadein batao")); assertEquals("dates", args("dates wali yaadein batao")["category"])
        assertEquals("remind_at", tool("6 baje yaad dilana doodh lana hai"))
    }

    @Test fun fileQueryBuilder() {
        val now = at(2026, 10, 31, 18)
        val q1 = J1Files.build("kal ki pdf dikhao", now, IST); assertEquals("pdf", q1.kind); assertEquals(at(2026, 10, 30, 0), q1.from); assertEquals(at(2026, 10, 31, 0), q1.to); assertEquals("kal ki PDF", q1.label)
        val q2 = J1Files.build("last video kholo", now, IST); assertEquals("video", q2.kind); assertTrue(q2.newestOnly); assertNull(q2.from)
        val q3 = J1Files.build("whatsapp images dikhao", now, IST); assertEquals("image", q3.kind); assertEquals("WhatsApp", q3.folder)
        val q4 = J1Files.build("aaj ki photos", now, IST); assertEquals(at(2026, 10, 31, 0), q4.from); assertNull(q4.to)
        val q5 = J1Files.build("downloads ki last file kholo", now, IST); assertEquals("any", q5.kind); assertEquals("Download", q5.folder); assertTrue(q5.newestOnly)
        val (sel, a) = J1Files.selection(q1); assertEquals("(mime_type LIKE ?) AND date_added >= ? AND date_added < ? AND mime_type IS NOT NULL", sel); assertEquals(listOf("application/pdf", (at(2026, 10, 30, 0) / 1000).toString(), (at(2026, 10, 31, 0) / 1000).toString()), a)
        val (sel3, a3) = J1Files.selection(q3); assertTrue(sel3.contains("relative_path LIKE ?")); assertEquals("%WhatsApp%", a3.last())
        assertEquals("files", tool("kal ki pdf dikhao")); assertEquals("files", tool("downloads ki last file kholo")); assertEquals("open", args("downloads ki last file kholo")["action"])
        assertEquals("files", tool("whatsapp images dikhao")); assertEquals("files", tool("aaj ki photos dikhao")); assertEquals("delete", args("kal ki video delete karo")["action"])
        assertEquals("files", tool("meri files dikhao")); assertEquals("files", tool("downloads me jo resume pdf hai wo dhundo")); assertEquals("files", tool("kal wali photos dhundh"))      // the v1.45 files screen keeps the plain ask
    }

    @Test fun lockScheduleAndShort() {
        val r = J1Lock.parse("raat 10 se subah 7 tak instagram lock karo")!!; assertEquals("instagram", r.app); assertEquals(22 * 60, r.fromMin); assertEquals(7 * 60, r.toMin)
        assertTrue(J1Lock.active(r, 23 * 60)); assertTrue(J1Lock.active(r, 3 * 60)); assertFalse(J1Lock.active(r, 12 * 60)); assertFalse(J1Lock.active(r, 7 * 60))
        val r2 = J1Lock.parse("youtube ko 11 se 6 tak lock karo")!!; assertEquals("youtube", r2.app); assertEquals(11 * 60, r2.fromMin); assertEquals(6 * 60, r2.toMin)
        val r3 = J1Lock.parse("dopahar 2 se shaam 5 tak free fire lock karo")!!; assertEquals(14 * 60, r3.fromMin); assertEquals(17 * 60, r3.toMin); assertEquals("free fire", r3.app)
        assertEquals("app_lock_schedule", tool("raat 10 se subah 7 tak instagram lock karo"))
        assertEquals("10:00 PM", J1Lock.hhmm(22 * 60))
        assertEquals("Pehla. Doosra.", J1Short.trim("Pehla. Doosra. Teesra."))
        assertEquals("short_answers", tool("chhote jawab do")); assertEquals("true", args("chhote jawab do")["on"]); assertEquals("false", args("lambe jawab do")["on"])
        assertEquals("voice_settings", tool("thoda dheere bolo")); assertEquals("slower", args("thoda dheere bolo")["speed"]); assertEquals("faster", args("tez bolo")["speed"])
        assertEquals(0.85f, J1Voice.step(1f, "slower"), 0.001f); assertEquals(1f, J1Voice.step(1.3f, "normal"), 0.001f); assertEquals(1.6f, J1Voice.step(1.55f, "faster"), 0.001f)
    }
    @Test fun screenFollowUpsRoute() {
        J1Screen.clear()
        assertEquals("screen_summary", tool("screen ka summary do")); assertEquals("screen_copy", tool("screen ka text copy karo"))
        assertEquals("translate", tool("thank you ko tamil mein translate karo"))       // no screen read yet → normal translate
        J1Screen.keep("Breaking: Monsoon arrives early in Kerala this year, says IMD.\nShare\nLike")
        assertEquals("screen_translate", tool("isko hindi mein translate karo")); assertEquals("Hindi", args("isko hindi mein translate karo")["lang"])
        assertEquals("screen_summary", tool("isko summarize karo")); assertEquals("screen_copy", tool("isko copy karo"))
        assertEquals("Breaking: Monsoon arrives early in Kerala this year, says IMD.", J1Screen.offlineSummary(J1Screen.text))
        J1Screen.clear(); assertEquals("clipboard_copy", tool("isko copy karo"))
    }
}
