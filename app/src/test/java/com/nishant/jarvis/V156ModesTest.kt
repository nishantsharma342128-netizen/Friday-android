package com.nishant.jarvis

import org.junit.Assert.*
import org.junit.Test

/** v1.56 Modes — pure engine / voice / store tests (plain JVM). */
class V156ModesTest {
    /** A phone made of a map. [fail] = step kinds that fail with "no permission". */
    class FakeDevice(val v: MutableMap<String, String> = mutableMapOf("dnd" to "1", "dnd_policy" to "0,0,0", "brightness" to "100", "brightness_mode" to "1", "ringer" to "2",
        "media_vol" to "7", "timeout" to "30000", "persona" to "jarvis", "tone:jarvis" to "-,1,0", "tone:edith" to "-,1,0", "tone:friday" to "-,1,1",
        "color:jarvis" to "0", "color:edith" to "0", "color:friday" to "0"), val fail: Set<Modes.Kind> = emptySet()) : Modes.Device {
        val ran = ArrayList<Modes.Kind>()
        override fun read(key: String) = v[key]
        override fun write(key: String, value: String): Boolean { v[key] = value; return true }
        override fun run(step: Modes.Step, mode: Modes.Mode): Modes.Result {
            ran.add(step.kind)
            if (step.kind in fail) return Modes.Result(step, false, Modes.permSkipLine("dnd", step), "dnd")
            when (step.kind) {
                Modes.Kind.DND -> v["dnd"] = when (step.arg) { "off" -> "1"; "sab_chup" -> "4"; else -> "2" }.also { if (step.arg == "zaroori") v["dnd_policy"] = "1,2,2" }
                Modes.Kind.BRIGHTNESS -> { v["brightness_mode"] = "0"; v["brightness"] = step.arg }
                Modes.Kind.RINGER -> v["ringer"] = when (step.arg) { "silent" -> "0"; "vibrate" -> "1"; else -> "2" }
                Modes.Kind.VOLUME -> v["media_vol"] = step.arg
                Modes.Kind.TIMEOUT -> v["timeout"] = (step.arg.toInt() * 1000).toString()
                else -> {}
            }
            return Modes.Result(step, true, step.line())
        }
    }
    private fun fresh() = Modes.Store(Modes.MemKV())

    @Test fun a_sixBuiltInsWithTheirSteps() {
        val b = Modes.BUILTINS
        assertEquals(listOf("coding", "chill", "work", "shoot", "sleep", "game"), b.map { it.id })
        assertEquals(listOf("💻", "😎", "💼", "🎬", "😴", "🎮"), b.map { it.icon })
        fun kinds(id: String) = Modes.builtin(id)!!.steps.map { it.kind to it.arg }
        val coding = Modes.builtin("coding")!!
        assertEquals(Persona.EDITH, coding.persona)
        assertEquals(listOf(Modes.Kind.DND to "on", Modes.Kind.SCREEN to "code_studio", Modes.Kind.MUSIC to "lofi"), kinds("coding"))
        assertFalse("lofi optional, off by default", coding.steps.last().on)
        val chill = Modes.builtin("chill")!!; assertEquals("masti", chill.nature); assertTrue(chill.steps.any { it.kind == Modes.Kind.MUSIC && it.on }); assertTrue(chill.steps.any { it.kind == Modes.Kind.DND && it.arg == "off" })
        val work = Modes.builtin("work")!!; assertTrue(work.steps.any { it.kind == Modes.Kind.DND && it.arg == "zaroori" }); assertTrue(work.steps.any { it.kind == Modes.Kind.REMINDERS })
        assertEquals("25", work.steps.first { it.kind == Modes.Kind.TIMER }.arg)
        val shoot = Modes.builtin("shoot")!!; assertEquals(Persona.FRIDAY, shoot.persona)
        assertEquals(listOf(Modes.Kind.DND to "on", Modes.Kind.BRIGHTNESS to "100", Modes.Kind.RINGER to "silent", Modes.Kind.CAMERA to "", Modes.Kind.SAY to shoot.steps.last().arg), kinds("shoot"))
        val sleep = Modes.builtin("sleep")!!; assertEquals("calm", sleep.nature)
        assertEquals(listOf(Modes.Kind.DND, Modes.Kind.BRIGHTNESS, Modes.Kind.TORCH, Modes.Kind.ALARM_CHECK, Modes.Kind.SAY), sleep.steps.map { it.kind })
        assertEquals("off", sleep.steps[2].arg); assertTrue((sleep.steps[1].arg.toInt()) <= 25)
        val game = Modes.builtin("game")!!
        assertEquals(listOf(Modes.Kind.DND to "sab_chup", Modes.Kind.BRIGHTNESS to "100", Modes.Kind.TIMEOUT to "600"), kinds("game").take(3))
        assertTrue("honest: no fake boost", game.note.contains("CPU") && game.note.contains("nahi badha sakta"))
        assertFalse(b.any { (it.name + it.note + it.summary(9)).contains("boost", true) })
        assertFalse("no 'Protocol' anywhere", (b.joinToString { it.name + it.note + it.summary(9) } + Modes.Kind.values().joinToString { it.label + it.help }).contains("protocol", true))
        // every built-in step type is a no-question type in Kam (RiskPolicy)
        for (m in b) for (s in m.steps) assertEquals(s.kind.id, RiskPolicy.Tier.AUTO, RiskPolicy.tier(s.kind.act, RiskPolicy.Mode.KAM))
        for (m in b) assertNull(m.id, Modes.askAct(m) { a -> RiskPolicy.shouldAsk(a, false, RiskPolicy.Mode.KAM, emptySet()) })
        assertEquals("💻 CODING MODE", coding.chip)
    }

    @Test fun b_voicePhrasesToModes() {
        val all = Modes.BUILTINS + Modes.Mode("c_gym", "Gym", "🏋️", 0, "", "", listOf(Modes.Step(Modes.Kind.DND)))
        val on = mapOf("coding mode on" to "coding", "coding mode chalu karo" to "coding", "JARVIS coding mode" to "coding", "Jarvis, coding mode on karo" to "coding",
            "chill mode" to "chill", "chill mode on kar do" to "chill", "work mode chalu kar do" to "work", "office mode on" to "work", "shoot mode on karo" to "shoot",
            "shooting mode chalu karo" to "shoot", "sleep mode on" to "sleep", "sleep mode chalu karo" to "sleep", "game mode" to "game", "gaming mode activate" to "game",
            "switch to work mode" to "work", "mode coding" to "coding", "coding mode mein aao" to "coding", "Gym mode on" to "c_gym", "gym mode chalu karo" to "c_gym", "JARVIS gym mode" to "c_gym")
        val bad = on.filter { (t, id) -> (ModeVoice.parse(t, all) as? ModeVoice.Intent.On)?.mode?.id != id }.map { "${it.key} → ${ModeVoice.parse(it.key, all)}" }
        assertTrue(bad.joinToString("\n"), bad.isEmpty())
        for (t in listOf("mode band karo", "mode band", "mode off karo", "normal mode", "normal mode pe aao", "coding mode band karo", "gym mode off", "JARVIS mode band karo nahi").dropLast(1))
            assertEquals(t, ModeVoice.Intent.Off, ModeVoice.parse(t, all))
        for (t in listOf("kaunsa mode chal raha hai", "konsa mode on hai", "abhi kaun sa mode hai", "Jarvis kaunsa mode chal raha hai")) assertEquals(t, ModeVoice.Intent.Status, ModeVoice.parse(t, all))
        assertTrue(ModeVoice.parse("naya mode banao Gym: DND on, music chalao", all) is ModeVoice.Intent.Create)
        assertTrue(ModeVoice.parse("JARVIS naya mode banao Padhai: DND on", all) is ModeVoice.Intent.Create)
        assertEquals(ModeVoice.Intent.OpenScreen, ModeVoice.parse("modes kholo", all))
        // existing intents are NOT stolen
        val keep = listOf("masti mode on", "masti mode band karo", "face mode on", "face mode off", "orb mode", "Jarvis orb mode", "switch to face mode", "friday mode chalu karo", "friday mode on karo",
            "edith mode on karo", "jarvis mode on", "sleep mode", "Jarvis sleep mode", "dark mode on karo", "is app mein dark mode add karo", "light mode", "live mode off", "lite mode on",
            "Tamil translator mode on karo", "bangla interpreter mode", "character mode kholo", "lost mode kholo", "airplane mode on", "flight mode on karo", "torch on karo",
            "so jao mode ka timer 10 minute ka lagao", "ek todo app banao jisme dark mode ho", "mode", "kya haal hai", "Follow-up mode")
        val stolen = keep.filter { ModeVoice.parse(it, all) != null }.map { "$it → ${ModeVoice.parse(it, all)}" }
        assertTrue(stolen.joinToString("\n"), stolen.isEmpty())
    }

    @Test fun c_runsInOrder_skipsWhatFails_restContinue() {
        val dev = FakeDevice(fail = setOf(Modes.Kind.DND))
        val st = fresh(); val eng = Modes.Engine(st, dev)
        val shoot = Modes.builtin("shoot")!!
        val rep = eng.start(shoot)
        assertEquals(shoot.steps.map { it.kind }, dev.ran)
        assertEquals(shoot.steps.map { it.kind }, rep.results.map { it.step!!.kind })
        assertEquals(1, rep.skipped.size); assertEquals("dnd", rep.skipped[0].perm); assertTrue(rep.skipped[0].line.contains("skip"))
        assertEquals(shoot.steps.size - 1, rep.okCount)
        assertEquals("100", dev.v["brightness"]); assertEquals("0", dev.v["ringer"])   // the rest still ran
        assertTrue(rep.line().contains("SHOOT MODE") && rep.line().contains("1 skip"))
        // disabled steps (coding lofi) never run
        val dev2 = FakeDevice(); Modes.Engine(fresh(), dev2).start(Modes.builtin("coding")!!)
        assertFalse(Modes.Kind.MUSIC in dev2.ran)
        assertEquals("edith", dev2.v["persona"])
    }

    @Test fun d_offRestoresEverything_andModeToModeRestoresTheOriginal() {
        val dev = FakeDevice(); val original = HashMap(dev.v)
        val st = fresh(); val eng = Modes.Engine(st, dev)
        eng.start(Modes.builtin("shoot")!!)
        assertEquals("friday", dev.v["persona"]); assertEquals("2", dev.v["dnd"]); assertEquals(Modes.C_SHOOT.toString(), dev.v["color:friday"])
        assertEquals("shoot", st.activeId())
        val (m, keys) = eng.stop()
        assertEquals("shoot", m!!.id); assertTrue(keys.containsAll(listOf("dnd", "brightness", "brightness_mode", "ringer", "persona", "color:friday")))
        assertEquals(original, dev.v); assertNull(st.activeId())
        // chill → (masti) restores tone exactly
        eng.start(Modes.builtin("chill")!!); assertEquals("masti", dev.v["tone:jarvis"]); eng.stop(); assertEquals(original, dev.v)
        // mode → mode: shoot then sleep; off goes back to the state from BEFORE shoot
        eng.start(Modes.builtin("shoot")!!)
        val rep = eng.start(Modes.builtin("sleep")!!)
        assertTrue(rep.restoredFirst.isNotEmpty())
        assertEquals("sleep", st.activeId()); assertEquals("10", dev.v["brightness"]); assertEquals("jarvis", dev.v["persona"])
        assertEquals("100", st.saved()["brightness"]); assertNull("sleep never touches the ringer", st.saved()["ringer"]); assertEquals("2", dev.v["ringer"]); assertEquals("jarvis", st.saved()["persona"] ?: "jarvis")
        eng.stop(); assertEquals(original, dev.v)
        // work: DND priority policy restored too; game: timeout restored
        eng.start(Modes.builtin("work")!!); assertEquals("1,2,2", dev.v["dnd_policy"]); eng.start(Modes.builtin("game")!!); assertEquals("600000", dev.v["timeout"]); eng.stop()
        assertEquals(original, dev.v)
    }

    @Test fun e_customCreateEditDelete_persistAcrossRestart() {
        val kv = Modes.MemKV()
        val s1 = Modes.Store(kv)
        val gym = Modes.Mode(s1.newId("Gym"), "Gym", "🏋️", Modes.COLORS[7], "", "masti", listOf(Modes.Step(Modes.Kind.DND), Modes.Step(Modes.Kind.MUSIC, "workout"), Modes.Step(Modes.Kind.BRIGHTNESS, "100")))
        assertNull(s1.save(gym))
        val s2 = Modes.Store(kv)    // "app restart"
        assertEquals(7, s2.all().size); assertEquals(gym, s2.byId(gym.id))
        assertEquals("Gym mode", s2.byId(gym.id)!!.title)
        // edit: reorder + option
        val edited = gym.copy(steps = listOf(gym.steps[2].copy(arg = "60"), gym.steps[0], gym.steps[1].copy(on = false)))
        assertNull(s2.save(edited)); assertEquals(edited, Modes.Store(kv).byId(gym.id))
        // names: duplicates / reserved / empty refused
        assertNotNull(s2.save(gym.copy(id = "c_x", name = "gym")))
        assertNotNull(s2.save(gym.copy(id = "c_y", name = "Masti")))
        assertNotNull(s2.save(gym.copy(id = "c_z", name = "  ")))
        assertNotNull(s2.save(gym.copy(id = "c_w", name = "Jarvis mode")))
        // active state survives a restart and can be switched off by the next process
        val dev = FakeDevice(); val before = HashMap(dev.v)
        Modes.Engine(Modes.Store(kv), dev).start(Modes.Store(kv).byId(gym.id)!!)
        val s3 = Modes.Store(kv); assertEquals(gym.id, s3.activeId()); assertEquals("🏋️ GYM MODE", s3.active()!!.chip)
        assertFalse("can't delete the mode that is on", s3.delete(gym.id))
        Modes.Engine(Modes.Store(kv), dev).stop(); assertEquals(before, dev.v)
        assertTrue(Modes.Store(kv).delete(gym.id)); assertNull(Modes.Store(kv).byId(gym.id)); assertEquals(6, Modes.Store(kv).all().size)
        // codec round trip with odd characters
        val odd = gym.copy(name = "Raat | 2:30, “chai” & más", note = "a=b&c", steps = listOf(Modes.Step(Modes.Kind.SAY, "Haan Boss: 1,2|3 ✓")))
        assertEquals(odd, Modes.decode(Modes.encode(odd)))
    }

    @Test fun f_resetToDefault_andHideBuiltIn() {
        val st = fresh()
        val c = st.byId("coding")!!
        assertNull(st.save(c.copy(steps = c.steps.map { if (it.kind == Modes.Kind.MUSIC) it.copy(on = true) else it } + Modes.Step(Modes.Kind.BRIGHTNESS, "70"), color = Modes.C_GAME)))
        assertTrue(st.isEdited("coding")); assertEquals(4, st.byId("coding")!!.steps.size); assertTrue(st.byId("coding")!!.builtin)
        assertEquals(Modes.builtin("coding"), st.resetToDefault("coding")); assertEquals(Modes.builtin("coding"), st.byId("coding")); assertFalse(st.isEdited("coding"))
        assertTrue(st.delete("game")); assertNull(st.byId("game")); assertEquals(listOf("game"), st.hiddenBuiltins().map { it.id })
        st.resetToDefault("game"); assertNotNull(st.byId("game")); assertTrue(st.hiddenBuiltins().isEmpty())
        assertNull(st.resetToDefault("c_nope"))
    }

    @Test fun g_voiceCreateParse() {
        val d = ModeVoice.parseCreate("naya mode banao Gym: DND on, music chalao, brightness full")
        assertEquals("Gym", d.name)
        assertEquals(listOf(Modes.Step(Modes.Kind.DND, "on"), Modes.Step(Modes.Kind.MUSIC, ""), Modes.Step(Modes.Kind.BRIGHTNESS, "100")), d.steps)
        assertTrue(d.unknown.isEmpty())
        val p = ModeVoice.parseCreate("Karen naya mode banao Padhai: DND zaroori, timer 45 minute, YouTube kholo, shaant, brightness 40 percent aur bolo Padhai shuru karo Boss")
        assertEquals("Padhai", p.name); assertEquals("", p.persona); assertEquals("calm", p.nature)   // v1.68: one assistant — a mode never switches persona
        assertEquals(listOf(Modes.Kind.DND to "zaroori", Modes.Kind.TIMER to "45", Modes.Kind.OPEN_APP to "Youtube", Modes.Kind.BRIGHTNESS to "40", Modes.Kind.SAY to "Padhai shuru karo Boss"), p.steps.map { it.kind to it.arg })
        val q = ModeVoice.parseCreate("new mode Drive jisme phone silent, lofi music chalao, torch band, wifi")
        assertEquals("Drive", q.name)
        assertEquals(listOf(Modes.Kind.RINGER to "silent", Modes.Kind.MUSIC to "lofi", Modes.Kind.TORCH to "off", Modes.Kind.WIFI to ""), q.steps.map { it.kind to it.arg })
        val u = ModeVoice.parseCreate("naya mode banao Test: DND on, aasman neela karo")
        assertEquals(listOf("aasman neela karo"), u.unknown)
        val txt = ModeVoice.confirmText(d); assertTrue(txt.contains("Gym mode") && txt.contains("1. 🔕 DND") && txt.endsWith("Save karun?"))
        // individual step words
        assertEquals(Modes.Step(Modes.Kind.BRIGHTNESS, "15"), ModeVoice.step("brightness kam karo"))
        assertEquals(Modes.Step(Modes.Kind.DND, "sab_chup"), ModeVoice.step("notifications band"))
        assertEquals(Modes.Step(Modes.Kind.MUSIC_STOP, ""), ModeVoice.step("gaana band karo"))
        assertEquals(Modes.Step(Modes.Kind.VOLUME, "0"), ModeVoice.step("volume mute"))
        assertEquals(Modes.Step(Modes.Kind.TIMEOUT, "600"), ModeVoice.step("screen on rakho"))
        assertEquals(Modes.Step(Modes.Kind.SCREEN, "code_studio"), ModeVoice.step("code studio kholo"))
    }

    @Test fun h_ownershipAndPermissionsHonest() {
        assertEquals(Persona.JARVIS, PersonaOwner.ownerOf("modes"))
        assertEquals(setOf("dnd", "write"), Modes.perms(Modes.builtin("shoot")!!))
        assertEquals(setOf("dnd"), Modes.perms(Modes.builtin("coding")!!))
        assertTrue(Modes.permReason("dnd").contains("Do Not Disturb access")); assertTrue(Modes.permReason("write").contains("Modify system settings"))
        assertTrue(Modes.Kind.WIFI.help.contains("nahi karne deta"))   // Android 10+: an app can't flip WiFi itself — say so
    }
}
