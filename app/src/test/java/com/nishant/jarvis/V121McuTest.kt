package com.nishant.jarvis

import org.junit.Assert.*
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

/** v1.21 MCU ecosystem: roles + handoff, re-allot, planner, profile learning + delete, reminders (fake clock), prompt builder, voice loop. */
class V121McuTest {
    private val parse: (String) -> Cmd = { CommandParser.parse(it) }
    private val ist = TimeZone.getTimeZone("Asia/Kolkata")
    private fun at(y: Int, mo: Int, d: Int, h: Int, mi: Int = 0): Long = Calendar.getInstance(ist).apply { clear(); set(y, mo - 1, d, h, mi, 0) }.timeInMillis
    private val D = RoleBook.DEFAULTS

    // ---------------- roles / refusal + handoff
    @Test fun defaultOwners() {
        fun owner(t: String) = RoleBook.owner(RoleBook.categorize(t, parse(t)), D)
        assertEquals(Persona.JARVIS, owner("instagram kholo"))
        assertEquals(Persona.JARVIS, owner("torch on karo"))
        assertEquals(Persona.JARVIS, owner("kal ka mausam"))
        assertEquals(Persona.JARVIS, owner("Manali trip plan kar bike se"))
        assertEquals(Persona.JARVIS, owner("10 minute ka timer lagao"))
        assertEquals(Persona.JARVIS, owner("IND NZ score"))
        assertEquals(Persona.JARVIS, owner("newton ka teesra niyam kya hai"))
        assertEquals(Persona.FRIDAY, owner("reel ka hook likho"))
        assertEquals(Persona.FRIDAY, owner("video edit karo"))
        assertEquals(Persona.FRIDAY, owner("chai brand ka logo bana"))
        assertEquals(Persona.FRIDAY, owner("youtube video ke liye title do"))
        assertEquals(Persona.EDITH, owner("python mein list kaise banate hain"))
        assertEquals(Persona.EDITH, owner("portfolio website banao"))
        assertEquals(Persona.EDITH, owner("is code ka bug fix karo"))
        assertNull(owner("hi jarvis")); assertNull(owner("thanks"))
    }

    @Test fun fridayRefusesCodingAndHandsToEdith() {
        val v = RoleBook.enforce(Persona.FRIDAY, "python code likho", parse("python code likho"), D, 0)
        assertTrue(v.handoff); assertEquals(Persona.EDITH, v.owner); assertEquals(RoleBook.Cat.CODING, v.cat)
        assertEquals("Ye ISHA ka kaam hai Boss, usse de rahi hoon.", v.line)
    }
    @Test fun jarvisRefusesVideoWithSirLine() {
        val v = RoleBook.enforce(Persona.JARVIS, "reel edit karo", parse("reel edit karo"), D, 0)
        assertTrue(v.handoff); assertEquals(Persona.FRIDAY, v.owner)
        assertEquals("Ye FRIDAY ka kaam hai Sir, usse de raha hoon.", v.line)
        assertTrue(RoleBook.cmdFor(v.owner, "reel edit karo", parse("reel edit karo"), parse) is Cmd.AutoEdit)
    }
    @Test fun edithRefusesPhoneControl() {
        val v = RoleBook.enforce(Persona.EDITH, "whatsapp kholo", parse("whatsapp kholo"), D, 0)
        assertTrue(v.handoff); assertEquals(Persona.JARVIS, v.owner); assertTrue(v.line.contains("JARVIS ka kaam"))
    }
    @Test fun ownWorkAndSmallTalkNoHandoff() {
        assertFalse(RoleBook.enforce(Persona.EDITH, "portfolio website banao", parse("portfolio website banao"), D).handoff)
        assertFalse(RoleBook.enforce(Persona.FRIDAY, "hi friday", parse("hi friday"), D).handoff)
        assertFalse(RoleBook.enforce(Persona.EDITH, "thank you", parse("thank you"), D).handoff)
        assertFalse(RoleBook.enforce(Persona.FRIDAY, "kaise ho", parse("kaise ho"), D).handoff)
    }
    @Test fun generalQuestionToFridayGoesToJarvis() {
        val v = RoleBook.enforce(Persona.FRIDAY, "newton ka teesra niyam kya hai", parse("newton ka teesra niyam kya hai"), D, 1)
        assertTrue(v.handoff); assertEquals(Persona.JARVIS, v.owner); assertEquals(RoleBook.Cat.GENERAL, v.cat)
    }
    @Test fun edithCodingQuestionStaysAQuestion() {
        val t = "python mein list kaise banate hain"
        assertTrue(RoleBook.cmdFor(Persona.EDITH, t, parse(t), parse) is Cmd.Ai)
        assertTrue(RoleBook.cmdFor(Persona.EDITH, "portfolio website banao", Cmd.Ai("portfolio website banao"), parse) is Cmd.Edith)
    }
    @Test fun reallotRoutesToNewOwnerAndPersists() {
        val m = D + (RoleBook.Cat.GENERAL to Persona.EDITH) + (RoleBook.Cat.DAILY to Persona.FRIDAY)
        val enc = RoleBook.encode(m)
        val back = RoleBook.decode(enc)
        assertEquals(m, back)
        val v = RoleBook.enforce(Persona.JARVIS, "kal ka mausam", parse("kal ka mausam"), back, 0)
        assertTrue(v.handoff); assertEquals(Persona.FRIDAY, v.owner)
        assertEquals(Persona.EDITH, RoleBook.enforce(Persona.JARVIS, "newton ka teesra niyam kya hai", parse("newton ka teesra niyam kya hai"), back).owner)
        assertEquals(listOf(RoleBook.Cat.PHONE), RoleBook.catsOf(Persona.JARVIS, back))
        assertTrue(RoleBook.describe(back).contains("FRIDAY: Daily life, YouTube / Insta / video"))
    }
    @Test fun decodeIgnoresJunk() {
        assertEquals(D, RoleBook.decode(""))
        assertEquals(D, RoleBook.decode("coding=hulk,foo=jarvis,,="))
        assertEquals(Persona.JARVIS, RoleBook.decode("coding=jarvis")[RoleBook.Cat.CODING])
    }
    @Test fun oldRouterUnchanged() {
        // v1.14/v1.16 router tests keep their behaviour (strict mode is a layer above it)
        assertEquals(Persona.EDITH, PersonaRouter.decide("portfolio website banao", Persona.JARVIS, parse).persona)
    }

    // ---------------- planner (Hinglish multi-task)
    private fun plan(t: String) = AgentPlanner.plan(t, D, parse)
    @Test fun plannerSplitsHisExample() {
        val p = plan("Manali trip plan kar bike se 3 din, kal subah 6 baje alarm laga aur mummy ko message draft kar")!!
        assertEquals(3, p.size)
        assertTrue(p[0].cmd is Cmd.Trip); assertTrue(p[1].cmd is Cmd.Alarm); assertTrue(p[2].cmd is Cmd.WaMessage)
        assertTrue(p[2].draft); assertFalse(p[2].confirm)
        assertTrue(p.all { it.persona == Persona.JARVIS })
    }
    @Test fun plannerTenPlusSentences() {
        val cases = listOf(
            "Instagram kholo aur screenshot lo" to listOf(Persona.JARVIS, Persona.JARVIS),
            "torch on karo phir volume full karo" to listOf(Persona.JARVIS, Persona.JARVIS),
            "FRIDAY reel ka hook likh aur ISHA python code likh" to listOf(Persona.FRIDAY, Persona.EDITH),
            "mausam batao aur news sunao" to listOf(Persona.JARVIS, Persona.JARVIS),
            "YouTube kholo aur 10 minute ka timer lagao" to listOf(Persona.JARVIS, Persona.JARVIS),
            "WhatsApp kholo, brightness kam karo aur wifi settings kholo" to listOf(Persona.JARVIS, Persona.JARVIS, Persona.JARVIS),
            "Rahul ko call karo aur 7 baje ka alarm laga do" to listOf(Persona.JARVIS, Persona.JARVIS),
            "screenshot lo aur papa ko message draft kar" to listOf(Persona.JARVIS, Persona.JARVIS),
            "chai brand ka logo bana aur Instagram kholo" to listOf(Persona.FRIDAY, Persona.JARVIS),
            "ISHA portfolio website banao aur FRIDAY video ka title likho" to listOf(Persona.EDITH, Persona.FRIDAY),
            "battery kitni hai batao aur torch band karo" to listOf(Persona.JARVIS, Persona.JARVIS),
            "Jaipur trip plan kar kiraye se aur 30 minute ka timer laga" to listOf(Persona.JARVIS, Persona.JARVIS),
            "camera kholo phir volume kam karo" to listOf(Persona.JARVIS, Persona.JARVIS))
        for ((s, who) in cases) {
            val p = plan(s); assertNotNull(s, p)
            assertEquals(s, who, p!!.map { it.persona })
        }
    }
    @Test fun plannerHonoursReallot() {
        val m = D + (RoleBook.Cat.PHONE to Persona.FRIDAY)
        assertEquals(listOf(Persona.FRIDAY, Persona.FRIDAY), AgentPlanner.plan("Instagram kholo aur screenshot lo", m, parse)!!.map { it.persona })
    }
    @Test fun namedPersonaOutsideRoleIsReassignedInPlan() {
        // "FRIDAY python code likh" → coding belongs to EDITH, even when FRIDAY is named
        val p = plan("FRIDAY python code likh aur torch on karo")!!
        assertEquals(Persona.EDITH, p[0].persona); assertEquals(Persona.JARVIS, p[1].persona)
    }
    @Test fun singleCommandIsNotAPlan() {
        assertNull(plan("Instagram kholo")); assertNull(plan("python kya hai"))
    }
    @Test fun outwardStepsConfirm() {
        // v1.53: the old "every outward step asks" rule = the "Har baar" permission mode (default "Kam" — V153Test)
        RiskPolicy.useStore(RiskPolicy.MemStore(RiskPolicy.Mode.HAR_BAAR.name))
        try {
        assertTrue(AgentPlanner.needsConfirm(Cmd.WaMessage("rahul", "hi"), false))
        assertFalse(AgentPlanner.needsConfirm(Cmd.WaMessage("rahul", null), true))
        assertTrue(AgentPlanner.needsConfirm(Cmd.SendLast(SendVia.WHATSAPP, "rahul"), false))
        assertFalse(AgentPlanner.needsConfirm(Cmd.Torch(true), false))
        } finally { RiskPolicy.useStore(RiskPolicy.MemStore()) }
        val cl = AgentPlanner.checklist(plan("Instagram kholo aur screenshot lo")!!)
        assertTrue(cl.startsWith("⏳ 1. JARVIS: Instagram kholo"))
    }

    // ---------------- profile learning + delete
    @Test fun profileLearnsAndSummarises() {
        val now = at(2026, 10, 27, 20)
        val p = ProfileModel()
        p.learn("python ka loop samjhao", now - 3 * ProfileModel.DAY, 21)
        p.learn("react ka useState kya hai", now - ProfileModel.DAY, 21)
        p.learn("react project banao", now - 2 * ProfileModel.DAY, 21)
        p.learn("react hooks", now - 3600_000, 22)
        p.learn("instagram kholo", now, 21, app = "instagram")
        repeat(3) { p.markVideo("Python tricks video", now - it * ProfileModel.DAY) }
        assertTrue(p.interests(now, 3).any { it.first == "React" })
        assertTrue(p.rising(now).contains("React"))
        assertEquals(listOf("Instagram"), p.topApps(1))
        assertEquals(listOf(21), p.activeHours(1))
        val s = p.weeklySummary(now)
        assertTrue(s, s.startsWith("is hafte aapne 3 Python videos kiye"))
        assertTrue(s, s.contains("React pe interest badh raha hai"))
        val line = McuStyle.line(Persona.JARVIS, McuStyle.Ev.SUMMARY, s, 0)
        assertTrue(line.startsWith("Sir, is hafte aapne 3 Python videos kiye"))
        assertTrue(p.promptLine(now).contains("interests: "))
    }
    @Test fun profileForgetAndRoundTrip() {
        val now = at(2026, 10, 27, 20)
        val p = ProfileModel(); p.learn("python aur react", now, 10, "youtube"); p.markVideo("Termux", now)
        val q = ProfileModel().load(p.serialize())
        assertEquals(p.interests(now).map { it.first }.toSet(), q.interests(now).map { it.first }.toSet())
        assertEquals(1, q.videos.size); assertEquals(1, q.apps["Youtube"])
        assertTrue(q.forgetTopic("Python")); assertFalse(q.interests(now).any { it.first == "Python" })
        assertTrue(q.forgetApp("Youtube")); assertTrue(q.topApps().isEmpty())
        q.clear(); assertTrue(q.isEmpty()); assertTrue(ProfileModel().load(q.serialize()).isEmpty())
    }
    @Test fun oldMentionsDecay() {
        val now = at(2026, 10, 27, 20)
        val p = ProfileModel()
        repeat(4) { p.learn("cricket", now - 60 * ProfileModel.DAY, 9) }
        p.learn("python", now, 9)
        assertEquals("Python", p.interests(now)[0].first)
    }

    // ---------------- reminders (fake clock)
    private val st = VideoNudge.Settings(days = (1..7).toSet(), atMin = 19 * 60)
    @Test fun dueThenLateThenVeryLateOncePerLevel() {
        var s = VideoNudge.State()
        assertNull(VideoNudge.decide(at(2026, 10, 27, 18, 59), ist, st, s))
        val n1 = VideoNudge.decide(at(2026, 10, 27, 19, 5), ist, st, s, "Python trick")!!
        assertEquals(VideoNudge.Level.DUE, n1.level); assertTrue(n1.text.contains("Python trick"))
        s = VideoNudge.record(s, at(2026, 10, 27, 19, 5), ist, n1.level)
        assertNull(VideoNudge.decide(at(2026, 10, 27, 19, 30), ist, st, s))
        val n2 = VideoNudge.decide(at(2026, 10, 27, 21, 1), ist, st, s)!!
        assertEquals(VideoNudge.Level.LATE, n2.level)
        s = VideoNudge.record(s, at(2026, 10, 27, 21, 1), ist, n2.level)
        val n3 = VideoNudge.decide(at(2026, 10, 27, 23, 5), ist, st, s)!!
        assertEquals(VideoNudge.Level.VERY_LATE, n3.level)
        s = VideoNudge.record(s, at(2026, 10, 27, 23, 59), ist, n3.level)
        assertNull(VideoNudge.decide(at(2026, 10, 27, 23, 59), ist, st, s))
    }
    @Test fun skipsLowerLevelAfterHigher() {
        var s = VideoNudge.record(VideoNudge.State(), at(2026, 10, 27, 21, 30), ist, VideoNudge.Level.LATE)
        assertNull(VideoNudge.decide(at(2026, 10, 27, 21, 35), ist, st, s))
    }
    @Test fun doneStopsNudgesAndNextDayStartsFresh() {
        var s = VideoNudge.markDone(VideoNudge.State(), at(2026, 10, 27, 17), ist)
        assertNull(VideoNudge.decide(at(2026, 10, 27, 22), ist, st, s))
        assertEquals(VideoNudge.Level.DUE, VideoNudge.decide(at(2026, 10, 28, 19, 10), ist, st, s)!!.level)
    }
    @Test fun snoozeHoldsForAnHour() {
        val s = VideoNudge.snooze(VideoNudge.State(), at(2026, 10, 27, 19, 5), 60)
        assertNull(VideoNudge.decide(at(2026, 10, 27, 19, 50), ist, st, s))
        assertNotNull(VideoNudge.decide(at(2026, 10, 27, 20, 6), ist, st, s))
    }
    @Test fun cadenceDaysRespected() {
        val tueThu = st.copy(days = setOf(Calendar.TUESDAY, Calendar.THURSDAY))
        assertNotNull(VideoNudge.decide(at(2026, 10, 27, 19, 5), ist, tueThu, VideoNudge.State()))   // Oct 27 2026 = Tuesday
        assertNull(VideoNudge.decide(at(2026, 10, 28, 19, 5), ist, tueThu, VideoNudge.State()))     // Wednesday
        assertEquals("Mangal, Guru 7:00 PM baje, 1 video", VideoNudge.describe(tueThu))
    }
    @Test fun perDayCount() {
        val two = st.copy(perDay = 2)
        val s = VideoNudge.markDone(VideoNudge.State(), at(2026, 10, 27, 12), ist)
        assertNotNull(VideoNudge.decide(at(2026, 10, 27, 19, 5), ist, two, s))
        assertNull(VideoNudge.decide(at(2026, 10, 27, 19, 5), ist, two, VideoNudge.markDone(s, at(2026, 10, 27, 13), ist)))
    }
    @Test fun forgotForDaysGapNudge() {
        val wedOnly = st.copy(days = setOf(Calendar.WEDNESDAY), gapDays = 3)
        val s = VideoNudge.markDone(VideoNudge.State(), at(2026, 10, 23, 19), ist)
        val n = VideoNudge.decide(at(2026, 10, 27, 19, 30), ist, wedOnly, s)!!
        assertEquals(VideoNudge.Level.GAP, n.level); assertTrue(n.text.contains("4 din"))
        assertNull(VideoNudge.decide(at(2026, 10, 27, 19, 30), ist, wedOnly, VideoNudge.record(s, at(2026, 10, 27, 19, 30), ist, VideoNudge.Level.GAP)))
    }
    @Test fun disabledNeverNudges() { assertNull(VideoNudge.decide(at(2026, 10, 27, 23), ist, st.copy(enabled = false), VideoNudge.State())) }
    @Test fun inferCadenceFromUploads() {
        val ups = listOf(at(2026, 10, 6, 20), at(2026, 10, 8, 20, 30), at(2026, 10, 13, 20), at(2026, 10, 15, 21), at(2026, 10, 20, 20), at(2026, 10, 22, 20))
        val inf = VideoNudge.infer(ups, ist)!!
        assertEquals(setOf(Calendar.TUESDAY, Calendar.THURSDAY), inf.days)
        assertEquals(19 * 60, inf.atMin)
        assertNull(VideoNudge.infer(ups.take(2), ist))
    }
    @Test fun quietHoursAndRateLimit() {
        val c = Gate.Config(23, 7, maxPerDay = 3, minGapMin = 45)
        assertFalse(Gate.allow(at(2026, 10, 27, 23, 30), ist, c, Gate.State()))
        assertFalse(Gate.allow(at(2026, 10, 28, 6, 59), ist, c, Gate.State()))
        assertTrue(Gate.allow(at(2026, 10, 28, 7, 0), ist, c, Gate.State()))
        var s = Gate.sent(at(2026, 10, 27, 10), ist, Gate.State())
        assertFalse(Gate.allow(at(2026, 10, 27, 10, 30), ist, c, s))
        assertTrue(Gate.allow(at(2026, 10, 27, 10, 46), ist, c, s))
        s = Gate.sent(at(2026, 10, 27, 12), ist, Gate.sent(at(2026, 10, 27, 11), ist, s))
        assertFalse(Gate.allow(at(2026, 10, 27, 15), ist, c, s))           // 3/day cap
        assertTrue(Gate.allow(at(2026, 10, 28, 9), ist, c, s))             // new day
        assertTrue(Gate.allow(at(2026, 10, 27, 15), ist, c, s, urgent = true))
        assertFalse(Gate.allow(at(2026, 10, 27, 23, 30), ist, c, s, urgent = true))
        assertTrue(Gate.allow(at(2026, 10, 27, 23, 30), ist, c, s, urgent = true, critical = true))
    }
    @Test fun batteryOncePerDrop() {
        val c = Proactive.Config()
        var (f, s) = Proactive.battery(14, false, c, Proactive.State()); assertTrue(f)
        Proactive.battery(12, false, c, s).let { assertFalse(it.first); s = it.second }
        Proactive.battery(12, true, c, s).let { assertFalse(it.first); s = it.second }
        assertTrue(Proactive.battery(13, false, c, s).first)
        assertFalse(Proactive.battery(40, false, c, Proactive.State()).first)
    }
    @Test fun morningTipWeekly() {
        val c = Proactive.Config()
        assertFalse(Proactive.morningDue(at(2026, 10, 27, 7, 50), ist, c, Proactive.State()))
        assertTrue(Proactive.morningDue(at(2026, 10, 27, 8, 10), ist, c, Proactive.State()))
        assertFalse(Proactive.morningDue(at(2026, 10, 27, 8, 10), ist, c, Proactive.State(morningDay = "2026-10-27")))
        assertFalse(Proactive.morningDue(at(2026, 10, 27, 12, 0), ist, c, Proactive.State()))
        assertTrue(Proactive.weeklyDue(at(2026, 11, 1, 19), ist, c, Proactive.State()))     // Sunday
        assertFalse(Proactive.weeklyDue(at(2026, 10, 31, 19), ist, c, Proactive.State()))
        val m = Proactive.morningText("Mausam: 24°C.", null, "Aaj 7:00 PM video ka time hai.", 0)
        assertEquals("Good morning, Sir. Mausam: 24°C. Aaj 7:00 PM video ka time hai.", m)
        assertTrue(Proactive.tipDue(at(2026, 10, 27, 16, 5), ist, c, Proactive.State()))
    }

    // ---------------- personality + prompt builder
    @Test fun personalityPromptBuilder() {
        val roles = RoleBook.describe(D)
        val j = McuStyle.prompt(Persona.JARVIS, roles, "interests: Python", "FRIDAY (7:10): reel hook", "")
        assertTrue(j.contains("British-butler")); assertTrue(j.contains("'Sir'")); assertTrue(j.contains("Hinglish"))
        assertTrue(j.contains("JARVIS: Phone control, Daily life, General sawaal | FRIDAY: YouTube / Insta / video | ISHA: Coding"))
        assertTrue(j.contains("sentient ya zinda nahi")); assertTrue(j.contains("interests: Python")); assertTrue(j.contains("FRIDAY (7:10)"))
        val f = McuStyle.prompt(Persona.FRIDAY, roles, "", "", "JARVIS ne ye kaam FRIDAY ko diya: \"hook\"")
        assertTrue(f.contains("Irish")); assertTrue(f.contains("'Boss'")); assertTrue(f.contains("Handoff: JARVIS ne"))
        assertFalse(f.contains("Nishant ke baare mein"))
        val e = McuStyle.prompt(Persona.EDITH, roles, "", "", "", english = true)
        assertTrue(e.contains("security-minded")); assertTrue(e.contains("simple English"))
        assertNotEquals(McuStyle.voice(Persona.JARVIS), McuStyle.voice(Persona.FRIDAY))
        assertTrue(McuStyle.voice(Persona.FRIDAY).pitch > McuStyle.voice(Persona.JARVIS).pitch)
        assertEquals("", Persona.basePromptLine(Persona.JARVIS))   // old builder untouched
    }
    @Test fun cannedLinesWorkOffline() {
        for (p in listOf(Persona.JARVIS, Persona.FRIDAY, Persona.EDITH)) for (e in McuStyle.Ev.entries) assertTrue(McuStyle.line(p, e, "x", 0).isNotBlank())
        assertTrue(McuStyle.line(Persona.JARVIS, McuStyle.Ev.GREET, "", 0).contains("Sir"))
        assertTrue(McuStyle.line(Persona.FRIDAY, McuStyle.Ev.NUDGE_DUE, "ideas", 0).startsWith("Bhai aaj ka video baaki hai"))
        assertTrue(McuStyle.line(Persona.JARVIS, McuStyle.Ev.BATTERY_LOW, "14", 0).contains("14%"))
    }
    @Test fun teamLogSharedMemory() {
        var l = emptyList<TeamLog.Entry>()
        l = TeamLog.add(l, TeamLog.Entry(at(2026, 10, 27, 19, 10), Persona.FRIDAY, "reel ka hook likha"))
        l = TeamLog.add(l, TeamLog.Entry(at(2026, 10, 27, 19, 20), Persona.EDITH, "python code", "JARVIS se mila"))
        assertEquals("FRIDAY (19:10): reel ka hook likha; ISHA (19:20): python code → JARVIS se mila", TeamLog.promptBlock(l, tz = ist))
        assertEquals(l, TeamLog.parse(TeamLog.serialize(l)))
        repeat(40) { l = TeamLog.add(l, TeamLog.Entry(it.toLong(), Persona.JARVIS, "x$it")) }
        assertEquals(TeamLog.MAX, l.size)
        assertEquals("JARVIS ne ye kaam ISHA ko diya: \"code likho\"", TeamLog.handoffNote(Persona.JARVIS, Persona.EDITH, "code likho"))
    }
    @Test fun ideasAndTips() {
        assertEquals(3, IdeaBank.ideas(listOf("Python", "React"), 3, 0).size)
        assertTrue(IdeaBank.ideas(emptyList(), 2).isNotEmpty())
        assertTrue(IdeaBank.tip(listOf("Python")).contains("list comprehension"))
    }

    // ---------------- voice chat state machine
    @Test fun voiceLoopHandsFreeFollowUp() {
        val v = VoiceLoop()
        assertEquals(listOf(VoiceLoop.Act.LISTEN), v.on(VoiceLoop.Ev.Start)); assertEquals(VoiceLoop.S.LISTENING, v.state)
        assertEquals(listOf(VoiceLoop.Act.HANDLE), v.on(VoiceLoop.Ev.Heard("FRIDAY, aaj ka hook likho"))); assertEquals(VoiceLoop.S.THINKING, v.state)
        v.on(VoiceLoop.Ev.ReplyStarted); assertEquals(VoiceLoop.S.SPEAKING, v.state)
        assertEquals(listOf(VoiceLoop.Act.LISTEN), v.on(VoiceLoop.Ev.ReplyDone)); assertEquals(VoiceLoop.S.LISTENING, v.state)   // no re-tap
    }
    @Test fun voiceLoopBargeIn() {
        val v = VoiceLoop(); v.on(VoiceLoop.Ev.Start); v.on(VoiceLoop.Ev.Heard("kuch batao")); v.on(VoiceLoop.Ev.ReplyStarted)
        assertEquals(listOf(VoiceLoop.Act.STOP_TTS, VoiceLoop.Act.LISTEN), v.on(VoiceLoop.Ev.Tap)); assertEquals(VoiceLoop.S.LISTENING, v.state)
    }
    @Test fun voiceLoopMissesThenPause() {
        val v = VoiceLoop(maxMisses = 2); v.on(VoiceLoop.Ev.Start)
        assertEquals(listOf(VoiceLoop.Act.LISTEN), v.on(VoiceLoop.Ev.Miss))
        assertEquals(listOf(VoiceLoop.Act.SAY_PAUSE), v.on(VoiceLoop.Ev.Miss)); assertEquals(VoiceLoop.S.PAUSED, v.state)
        assertEquals(listOf(VoiceLoop.Act.LISTEN), v.on(VoiceLoop.Ev.Tap))
        assertEquals(0, v.misses)
    }
    @Test fun voiceLoopStopWordsAndIdle() {
        val v = VoiceLoop(); v.on(VoiceLoop.Ev.Start)
        assertEquals(listOf(VoiceLoop.Act.SAY_BYE), v.on(VoiceLoop.Ev.Heard("bas jarvis"))); assertEquals(VoiceLoop.S.OFF, v.state)
        assertTrue(VoiceLoop.isStop("Bye bye!")); assertFalse(VoiceLoop.isStop("bas 5 minute ka timer lagao"))
        v.on(VoiceLoop.Ev.Tap); v.on(VoiceLoop.Ev.Heard("instagram kholo"))
        assertEquals(listOf(VoiceLoop.Act.LISTEN), v.on(VoiceLoop.Ev.Idle))     // command spoke nothing → listen again
        assertEquals(listOf(VoiceLoop.Act.STOP_LISTEN), v.on(VoiceLoop.Ev.Stop)); assertEquals(VoiceLoop.S.OFF, v.state)
        assertTrue(v.on(VoiceLoop.Ev.Heard("hello")).isEmpty())                 // OFF ignores speech
    }

    // ---------------- ecosystem commands
    @Test fun mcuCommands() {
        assertEquals(McuCommands.Op.VOICE_CHAT, McuCommands.match("voice chat shuru karo"))
        assertEquals(McuCommands.Op.VOICE_CHAT, McuCommands.match("JARVIS baat karte hain"))
        assertEquals(McuCommands.Op.VIDEO_DONE, McuCommands.match("aaj ka video ho gaya"))
        assertEquals(McuCommands.Op.VIDEO_DONE, McuCommands.match("maine video upload kar diya"))
        assertEquals(McuCommands.Op.SUMMARY, McuCommands.match("is hafte ka summary batao"))
        assertEquals(McuCommands.Op.PROFILE, McuCommands.match("tum mere baare mein kya jaante ho"))
        assertEquals(McuCommands.Op.ROLES, McuCommands.match("kaam ka batwara dikhao"))
        assertEquals(McuCommands.Op.IDEAS, McuCommands.match("aaj kya video banaun"))
        assertNull(McuCommands.match("instagram kholo")); assertNull(McuCommands.match("video edit karo")); assertNull(McuCommands.match("python kya hai"))
    }
}
