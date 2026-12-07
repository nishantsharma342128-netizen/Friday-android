package com.nishant.jarvis

import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/** v1.29 Part 3: EDITH Designer — every gadget reachable, AI/recipe specs → valid designs, edits on any design, proper 3D for all templates. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class V129DesignTest {
    private fun ok(d: Design, why: String) {
        assertTrue("$why pins: ${DesignCheck.pins(d)}", DesignCheck.pins(d).isEmpty())
        assertTrue("$why power: ${DesignCheck.powerLines(d)}", DesignCheck.power(d).none { it.level == "FAIL" })
        assertTrue("$why lint: ${DesignCode.lint(d.code)}", DesignCode.lint(d.code).isEmpty())
        assertTrue("$why 3D solids ${d.solids.size}", d.solids.size >= 10)
        assertTrue(why, d.parts.size >= 3 && d.wires.size >= 3)
        assertTrue(why, DesignSvg.render(d).contains("<svg"))
        assertTrue(why, d.guide.isNotEmpty())
    }
    private fun dump(name: String, d: Design) {
        File("/tmp/edith_3d").mkdirs(); File("/tmp/edith_3d/$name.json").writeText(org.json.JSONObject().put("title", d.title).put("json", DesignModel.json(d)).toString())
        if (d.board != "UNO" && d.board != "ESP32") return
        val dir = File("/tmp/edith_sketches/${d.board.lowercase()}_$name").apply { mkdirs() }
        File(dir, "${d.board.lowercase()}_$name.ino").writeText(d.code)
    }

    /** His 10 sample asks, routed exactly like chat ("EDITH, … bana") and built with NO key (the offline path). */
    @Test fun tenSamplePrompts() {
        val asks = linkedMapOf(
            "smart dustbin" to "ai:bin", "robotic hand" to "ai:hand", "line follower" to "line", "obstacle avoider" to "ai:car", "plant watering system" to "plant",
            "weather station" to "weather", "drone" to "drone", "robot car" to "car", "smart home" to "home", "bluetooth car" to "ai:car")
        val report = StringBuilder()
        for ((ask, want) in asks) {
            val call = ToolRouter.early("ISHA, $ask bana", ToolRouter.Ctx(persona = Persona.EDITH))
            assertNotNull(ask, call); assertEquals(ask, "design", call!!.tool)
            val r = DesignAi.create(call.arg("idea").ifBlank { ask }, key = "")
            val d = r.design
            val got = if (d.template == "ai") "ai:" + DSpec.parse(d.spec)!!.body else d.template
            assertEquals(ask, want, got)
            assertNotEquals("$ask must not be the arm", "arm", d.template)
            if (d.template != "drone") ok(d, ask)
            dump(ask.replace(' ', '_'), d)
            report.append("$ask → ${d.emoji} ${d.title} [${r.how}] · ${d.parts.size} parts · ${d.solids.size} 3D pieces · pins ${if (DesignCheck.pins(d).isEmpty()) "OK" else "ERR"}\n")
        }
        File("build/edith_10_prompts.txt").apply { parentFile?.mkdirs() }.writeText(report.toString())
        println(report)
    }

    @Test fun robotHandIsAHand() {
        val d = DesignAi.create("robotic hand", key = "").design
        assertEquals("ai", d.template)
        assertEquals(5, d.parts.count { it.name.startsWith("SG90") })
        assertTrue(d.code.contains("pose(180, 180, 180, 180, 180)"))
        assertTrue(d.solids.any { it.label.contains("finger") } && d.solids.any { it.label == "Thumb" })
        assertNull(DesignCmd.template("robotic hand"))   // v1.28 root cause: the arm regex matched "hand"
        assertEquals("arm", DesignCmd.template("robotic arm"))
    }

    @Test fun aiSpecIsStrict() {
        val json = """{"title":"Robot Dog","emoji":"🐕","board":"ESP32","body":"plate","parts":[{"type":"sg90","qty":8,"label":"legs"},{"type":"ultrasonic","qty":1},{"type":"laser_cannon","qty":2},{"type":"buzzer"}],
            "rules":[{"sensor":"ultrasonic","op":"<","value":15,"actuator":"buzzer","on":1,"off":0},{"sensor":"laser_cannon","op":">","value":1,"actuator":"buzzer"}],"guide":["Legs jodo"],"note":"Chalne wala dog nahi — servo legs demo"}"""
        val s = DSpec.parse(json, "robot dog")!!
        assertEquals(listOf("sg90", "ultrasonic", "buzzer"), s.parts.map { it.type })      // unknown part dropped
        assertEquals(6, s.count("sg90"))                                                    // clamped
        assertEquals(1, s.rules.size)                                                       // rule on an unknown part dropped
        val d = DesignBuild.build(s); ok(d, "robot dog")
        assertTrue(d.notes.any { it.contains("servo legs demo") })
        assertNull(DSpec.parse("""{"title":"x","parts":[{"type":"frame"}]}"""))           // nothing that works → unusable
        assertNull(DSpec.parse("not json"))
        // the Gemini path (his key; stubbed transport) for an idea with no recipe
        val resp = """{"candidates":[{"content":{"parts":[{"text":${org.json.JSONObject.quote(json)}}]}}]}"""
        val r = DesignAi.create("robot dog jo bhonke", key = "k") { _, body -> assertTrue(body.toString().contains("ONLY use these part types")); resp }
        assertEquals("ai", r.design.template); assertTrue(r.how, r.how.startsWith("AI")); assertEquals("Robot Dog", r.design.title)
        // AI down + no recognisable parts → nearest ready design, said honestly
        val n = DesignAi.create("kuch ajeeb sa udne wala", key = "k") { _, _ -> throw NetError(429, "quota") }
        assertEquals("drone", n.design.template); assertTrue(n.how.startsWith("sabse paas"))
        // no key, parts named → built from his parts
        val p = DesignAi.create("ultrasonic aur buzzer wala gadget", key = "")
        assertEquals("ai", p.design.template); ok(p.design, "parts")
    }

    @Test fun editsOnAnyDesign() {
        val plant = DesignTemplates.build("plant")
        val (p2, msg) = DesignAi.edit(plant, "isme buzzer jod")!!
        assertTrue(msg, p2.parts.any { it.name.startsWith("Active buzzer") }); ok(p2, "plant+buzzer")
        val bin = DesignAi.create("smart dustbin", key = "").design
        val (b2, _) = DesignAi.edit(bin, "ultrasonic hata do")!!
        assertTrue(b2.parts.none { it.name.startsWith("HC-SR04") }); ok(b2, "bin-us")
        val (b3, m3) = DesignAi.edit(bin, "isme oled display jod")!!
        assertTrue(m3, b3.parts.any { it.name.contains("OLED") } && b3.code.contains("display.display()")); ok(b3, "bin+oled"); dump("edit_bin_oled", b3)
        val (b4, _) = DesignAi.edit(bin, "3 led laga")!!
        assertEquals(3, b4.parts.count { it.name.startsWith("LED") }); ok(b4, "bin+3led")
        // the hand-made arm keeps its own edits; other parts go through the spec
        val arm = DesignTemplates.build("arm")
        assertEquals(5, DesignMods.apply(arm, "isme ek servo aur jod")!!.first.parts.count { it.id.startsWith("servo_") })
        val (a2, _) = DesignAi.edit(arm, "isme ultrasonic jod")!!; ok(a2, "arm+us")
        assertNull(DesignAi.edit(DesignTemplates.build("drone"), "isme buzzer jod"))
        assertEquals(DesignCmd.Cmd.Modify("isme buzzer jod"), DesignCmd.parse("isme buzzer jod", designOpen = true))
        assertEquals(DesignCmd.Cmd.Show("pick"), DesignCmd.parse("ISHA saare designs dikha"))
        // saved + restored (app restart)
        val back = DesignStore.decode(DesignStore.encode(b3))!!
        assertEquals(b3.title, back.title); assertEquals(b3.code, back.code); assertEquals(b3.mods, back.mods)
        assertTrue(Stl.binary(back.solids, back.title).size > 84 + 50 * 12)
    }

    @Test fun everyTemplateHasReal3D() {
        for (id in DesignTemplates.IDS) {
            val d = DesignTemplates.build(id)
            assertTrue("$id solids ${d.solids.size}", d.solids.size >= 12)
            assertTrue("$id: not the old flat 'Base plate' grid", d.solids.none { it.label == "Base plate" } || id == "weather")
            assertTrue(id, d.solids.any { it.printable })
            if (id != "drone") { assertTrue("$id ${DesignCheck.pins(d)}", DesignCheck.pins(d).isEmpty()) }
            dump("tpl_$id", d)
        }
        assertTrue(DesignTemplates.build("line").solids.any { it.label.startsWith("IR line") })
        assertTrue(DesignTemplates.build("plant").solids.any { it.label == "Gamla (pot)" })
        assertTrue(DesignTemplates.build("drone").solids.count { it.part == "props" } >= 4)
        assertTrue(DesignModel.json(DesignTemplates.build("plant")).contains("\"k\":\"sph\""))
    }

    @Test fun recipeBookAllValid() {
        for (r in DesignAi.RECIPES) { val d = DesignBuild.build(r.spec); ok(d, r.id); dump("recipe_${r.id}", d) }
        assertTrue(DesignAi.RECIPES.size >= 12)
        assertEquals(listOf("buzzer", "ultrasonic"), DesignLib.mentions("isme ultrasonic aur buzzer jod").sorted())
        assertEquals(listOf("mg996r"), DesignLib.mentions("mg996r laga"))
    }
}
