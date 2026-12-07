package com.nishant.jarvis

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/** v1.11 3D: part-spec parsing, validation/auto-repair, template matching and the template library. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class Spec3DTest {

    private fun touches(s: Spec3D.Spec, a: String, b: String, tol: Double = 0.3) =
        Spec3D.gapLen(Spec3D.aabb(s.part(a)!!), Spec3D.aabb(s.part(b)!!)) <= tol

    @Test fun parsesFencedJsonWithMetresAndMirror() {
        val reply = """Here you go:
```json
{"name":"stool","category":"chair","units":"m","materials":{"wood":{"color":"8a5a35","roughness":0.6}},
 "parts":[{"name":"Seat","shape":"cylinder","dims":{"radius":0.18,"height":0.04},"pos":[0,0.48,0],"material":"wood"},
          {"name":"leg_left","shape":"box","dims":{"w":0.03,"h":0.46,"d":0.03},"pos":[0.12,0.23,0],"parent":"seat","material":"wood","mirror":"x"}]}
```"""
        val s = Spec3D.parse(reply)
        assertEquals(3, s.parts.size)
        assertEquals(18.0, s.part("seat")!!.d["r"]!!, 1e-6)          // metres -> cm, alias radius -> r
        assertNotNull(s.part("leg_L")); assertNotNull(s.part("leg_R"))
        assertEquals(-12.0, s.part("leg_R")!!.pos[0], 1e-6)
        assertEquals("#8a5a35", s.mats["wood"]!!.color)
        val rep = Spec3D.validateAndRepair(s)
        assertTrue(rep.toString(), touches(s, "leg_L", "seat"))
        assertEquals(0.0, Spec3D.bounds(s)[1], 1e-6)
    }

    @Test fun floatingPartIsSnappedOntoItsParent() {
        val s = Spec3D.parse("""{"name":"mug","category":"cup","parts":[
            {"name":"body","shape":"cylinder","dims":{"r":4,"h":9.5},"pos":[0,4.75,0]},
            {"name":"handle","shape":"torus","dims":{"r":2.5,"t":0.5,"arc":180},"pos":[14,5,0],"rot":[0,0,-90],"parent":"body"}]}""")
        val rep = Spec3D.validateAndRepair(s)
        assertTrue(rep.issues.any { it.contains("handle floats") })
        assertTrue(touches(s, "handle", "body"))
    }

    @Test fun asymmetricPairIsMirrored() {
        val s = Spec3D.parse("""{"name":"robot","category":"robot","parts":[
            {"name":"torso","shape":"box","dims":{"w":40,"h":50,"d":24},"pos":[0,120,0]},
            {"name":"arm_L","shape":"capsule","dims":{"r":5,"len":40},"pos":[26,118,0],"parent":"torso"},
            {"name":"arm_R","shape":"capsule","dims":{"r":6,"len":40},"pos":[-31,112,3],"parent":"torso"},
            {"name":"legs","shape":"box","dims":{"w":30,"h":95,"d":16},"pos":[0,47.5,0],"parent":"torso"}]}""")
        val rep = Spec3D.validateAndRepair(s)
        assertTrue(rep.issues.any { it.contains("not symmetric") })
        val l = s.part("arm_L")!!; val r = s.part("arm_R")!!
        assertEquals(l.pos[0], -r.pos[0], 1e-6); assertEquals(l.pos[1], r.pos[1], 1e-6); assertEquals(l.pos[2], r.pos[2], 1e-6)
        assertEquals(l.d["r"], r.d["r"])
    }

    @Test fun wrongUnitsAreRescaled() {
        // a car written in metres while claiming cm: 4.5 "cm" long
        val s = Spec3D.parse("""{"name":"car","category":"car","units":"cm","parts":[
            {"name":"body","shape":"box","dims":{"w":4.5,"h":1.2,"d":1.9},"pos":[0,0.9,0]},
            {"name":"wheel_L","shape":"cylinder","dims":{"r":0.34,"h":0.25},"pos":[1.35,0.34,0.8],"rot":[90,0,0],"parent":"body","mirror":"x"}]}""")
        val rep = Spec3D.validateAndRepair(s)
        assertTrue(rep.fixes.any { it.contains("scaled ×100") })
        assertEquals(450.0, Spec3D.size(s).max(), 5.0)
    }

    @Test fun unitSlipOnOnePartIsFixed() {
        val s = Spec3D.parse("""{"name":"lamp","category":"lamp","parts":[
            {"name":"base","shape":"cylinder","dims":{"r":8,"h":2},"pos":[0,1,0]},
            {"name":"pole","shape":"cylinder","dims":{"r":0.8,"h":40},"pos":[0,22,0],"parent":"base"},
            {"name":"shade","shape":"cone","dims":{"r":12,"h":14},"pos":[0,48,0],"parent":"pole"},
            {"name":"switch","shape":"box","dims":{"w":200,"h":100,"d":100},"pos":[0,3,0],"parent":"base"}]}""")
        val rep = Spec3D.validateAndRepair(s)
        assertTrue(rep.toString(), rep.fixes.any { it.startsWith("switch: scaled") })
        assertTrue(Spec3D.halfExtents(s.part("switch")!!)[0] < 15)
    }

    @Test fun badNumbersAndShapesAreRepaired() {
        val s = Spec3D.parse("""{"name":"x","parts":[{"name":"a","shape":"hexagon","dims":{"w":-5,"h":3,"d":2},"pos":[0,1,0]},
            {"name":"b","shape":"lathe","dims":{},"pos":[0,5,0],"parent":"ghost"}]}""")
        assertEquals("box", s.part("a")!!.shape)
        val rep = Spec3D.validateAndRepair(s)
        assertEquals(5.0, s.part("a")!!.d["w"]!!, 1e-9)
        assertEquals("cylinder", s.part("b")!!.shape)
        assertEquals(null, s.part("b")!!.parent)
        assertTrue(rep.issues.size >= 3)
    }

    @Test fun templateWrapperReply() {
        val s = Spec3D.parse("""{"template":"car","params":{"color":"yellow"},"name":"yellow car"}""")
        assertEquals("ai-template", s.source)
        assertEquals("#f2c230", s.mats["paint"]!!.color)
    }

    @Test fun promptMatching() {
        fun m(p: String) = Templates3D.match(p)
        assertEquals("phone", m("iPhone 15")!!.template)
        assertEquals("car", m("red sports car")!!.template); assertEquals("#c8102e", m("red sports car")!!.params.getString("color"))
        assertEquals("gaming", m("gaming chair")!!.params.getString("style"))
        assertEquals("cup", m("coffee mug")!!.template)
        assertEquals("laptop", m("laptop")!!.template)
        assertEquals("robot", m("human robot")!!.template)
        assertEquals("car", m("ek laal gaadi banao")!!.template); assertEquals("#c8102e", m("ek laal gaadi banao")!!.params.getString("color"))
        assertEquals("chair", m("lakdi ki kursi")!!.template)
        assertEquals("house", m("chhota sa ghar")!!.template)
        assertEquals(null, m("dragon"))
    }

    @Test fun everyTemplateIsValidAndRealSized() {
        val out = File("build/spec3d").apply { mkdirs() }
        val expect = mapOf("phone" to (14.0 to 16.0), "laptop" to (30.0 to 33.0), "car" to (440.0 to 480.0), "chair" to (40.0 to 140.0), "table" to (149.0 to 151.0),
            "cup" to (9.0 to 12.5), "bottle" to (23.0 to 26.0), "house" to (800.0 to 900.0), "robot" to (190.0 to 205.0), "tree" to (400.0 to 520.0), "rocket" to (380.0 to 420.0),
            "keyboard" to (43.0 to 45.0), "monitor" to (53.0 to 56.0), "headphones" to (17.0 to 22.0), "pen" to (13.0 to 16.0), "book" to (23.5 to 25.0))
        val prompts = mapOf("iphone15" to "iPhone 15", "gaming_chair" to "gaming chair", "sports_car" to "red sports car", "coffee_mug" to "coffee mug", "laptop" to "laptop", "robot" to "human robot")
        for (t in Templates3D.NAMES) {
            val s = Templates3D.build(t)!!
            val again = Spec3D.validateAndRepair(s, repair = false)          // already repaired once: must now be clean
            assertTrue("$t: ${again.issues}", again.ok())
            val big = Spec3D.size(s).max()
            val (lo, hi) = expect[t]!!
            assertTrue("$t size $big", big in lo..hi)
            File(out, "tpl_$t.json").writeText(s.json().toString(1))
        }
        for ((k, p) in prompts) {
            val m = Templates3D.match(p)!!
            val s = Templates3D.build(m.template, m.params, p)!!
            assertTrue(Spec3D.validateAndRepair(s, repair = false).ok())
            File(out, "$k.json").writeText(s.json().toString(1))
        }
        // the gaming chair is the gaming variant with 5 casters and two wings
        val gc = Templates3D.build("chair", JSONObject().put("style", "gaming"), "gaming chair")!!
        assertEquals(5, gc.parts.count { it.name.startsWith("caster_") })
        assertNotNull(gc.part("back_wing_L"))
    }

    @Test fun truncatedReplyIsRecovered() {
        val cut = """{"name":"lamp","category":"lamp","parts":[{"name":"base","shape":"cylinder","dims":{"r":8,"h":2},"pos":[0,1,0]},{"name":"pole","shape":"cylinder","dims":{"r":0.8,"h":40},"pos":[0,22,0],"parent":"base"},{"name":"sha"""
        val s = Spec3D.parse(cut)
        assertEquals(2, s.parts.size)
        val top = Spec3D.parse("""{"parts":[{"name":"base","shape":"capsule","r":3,"len":2,"pos":[0,1,0]}]}""")
        assertEquals(3.0, top.part("base")!!.d["r"]!!, 1e-9)
    }

    @Test fun jsonRoundTrip() {
        val s = Templates3D.build("phone")!!
        val back = Spec3D.parse(s.json().toString())
        assertEquals(s.parts.size, back.parts.size)
        assertTrue(Spec3D.validateAndRepair(back, repair = false).ok())
    }
}
