package com.nishant.jarvis

import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** v1.26: Orbital Radar (commands, ISS/USGS parsers, summary) + EDITH Designer (templates, pins, power, STL, commands) + routing non-collisions. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class V126Test {
    private fun fx(n: String) = File("src/test/resources/radar/$n").readText()
    private fun home(s: String, radarOpen: Boolean = false, recent: ChatLog.Kind? = null) = HomeCmds.parse(s, emptyList(), recent, MusicCmd.Ctx(), radarOpen)

    // ------------------------------------------------------------------ radar commands
    @Test fun radarPhrases() {
        val all = listOf("radar khol", "radar kholo", "orbital radar", "Orbital Radar khol do", "globe dikha", "globe dikhao", "JARVIS, radar khol", "3d globe dikhao", "holographic globe khol", "project orbital")
        all.forEach { p -> val c = RadarCmd.parse(p); assertTrue(p, c is RadarCmd.Cmd.Open && c.focus == RadarCmd.Focus.ALL) }
        listOf("ISS kahan hai", "iss kaha hai abhi", "space station kahan hai", "ISS track karo", "international space station dikha").forEach { p ->
            assertEquals(p, RadarCmd.Focus.ISS, (RadarCmd.parse(p) as RadarCmd.Cmd.Open).focus) }
        listOf("aaj ke bhukamp dikha", "earthquake radar", "bhukamp kahan aaye", "duniya ke earthquakes dikhao", "latest earthquake batao", "bhukamp radar khol").forEach { p ->
            val c = RadarCmd.parse(p) as RadarCmd.Cmd.Open; assertEquals(p, RadarCmd.Focus.QUAKES, c.focus); assertFalse(p, c.week) }
        assertTrue((RadarCmd.parse("is hafte ke bhukamp dikha") as RadarCmd.Cmd.Open).week)
        listOf("globe band kar", "radar band karo", "orbital radar close kar", "radar hata do").forEach { assertEquals(it, RadarCmd.Cmd.Close, RadarCmd.parse(it)) }
        // "India dikha" only means the globe while the radar is open (or "globe pe India dikha")
        assertNull(RadarCmd.parse("India dikha"))
        assertEquals("india", (RadarCmd.parse("India dikha", radarOpen = true) as RadarCmd.Cmd.Open).place)
        assertEquals("japan", (RadarCmd.parse("globe pe Japan dikha") as RadarCmd.Cmd.Open).place)
    }

    @Test fun radarDoesNotStealOtherCommands() {
        // music (v1.25) — "chala" stays music
        assertTrue(home("Tum Hi Ho chala") is HomeCmds.Cmd.Music)
        assertTrue(home("Arijit ke gaane chala") is HomeCmds.Cmd.Music)
        assertTrue(home("agla gaana", ) is HomeCmds.Cmd.Music || home("agla gaana") == null)
        // 3D Scene Studio
        assertFalse(home("3D scene banao: globe ke saath desk") is HomeCmds.Cmd.Radar)
        assertTrue(home("3D scene ko change kar") is HomeCmds.Cmd.Change3D)
        assertTrue(home("3d studio khol") is HomeCmds.Cmd.Open)
        // editor
        assertNull(RadarCmd.parse("is video mein globe ka effect daal"))
        assertNull(RadarCmd.parse("earthquake wali reel edit kar"))
        assertTrue(home("is video ko editing studio mein khol") is HomeCmds.Cmd.OpenLastVideo)
        // weather / news stay theirs
        assertNull(RadarCmd.parse("aaj ka mausam batao"))
        assertNull(RadarCmd.parse("news sunao"))
        // radar via the home registry
        assertTrue(home("radar khol") is HomeCmds.Cmd.Radar)
        assertTrue(home("ISS kahan hai") is HomeCmds.Cmd.Radar)
        assertTrue(home("India dikha", radarOpen = true) is HomeCmds.Cmd.Radar)
        assertNotNull(HomeRegistry.byId("radar")); assertEquals(HomeRegistry.Group.TRAVEL, HomeRegistry.byId("radar")!!.group)
    }

    // ------------------------------------------------------------------ parsers (fixtures saved from the live APIs on Oct 29, 2026)
    @Test fun issParsers() {
        val a = RadarParse.wheretheiss(fx("iss_wheretheiss.json"))!!
        assertEquals(-42.25, a.lat, 0.01); assertEquals(58.72, a.lon, 0.01); assertTrue(a.altKm in 380.0..460.0); assertTrue(a.velKmh in 27000.0..28500.0)
        val b = RadarParse.openNotify(fx("iss_opennotify.json"))!!
        assertEquals(-36.34, b.lat, 0.01); assertEquals("open-notify", b.source)
        assertNull(RadarParse.wheretheiss("{\"error\":\"rate\"}")); assertNull(RadarParse.openNotify("nope")); assertNull(RadarParse.wheretheiss(""))
    }
    @Test fun usgsParser() {
        val q = RadarParse.usgs(fx("usgs_day.json"))
        assertEquals(29, q.size); assertEquals(6.4, q.first().mag, 0.01)
        assertTrue(q.zipWithNext().all { it.first.mag >= it.second.mag })
        assertTrue(q.all { it.lat in -90.0..90.0 && it.lon in -180.0..180.0 && it.depthKm >= -5 && it.mag >= 4.5 })
        assertEquals(40, RadarParse.usgs(fx("usgs_week.json")).size)
        assertTrue(RadarParse.usgs("""{"type":"FeatureCollection","features":[]}""").isEmpty())
        assertTrue(RadarParse.usgs("""{"features":[{"id":"x","properties":{"mag":null,"place":"p","time":1},"geometry":{"coordinates":[1,2,3]}}]}""").isEmpty())
    }
    @Test fun geoAndText() {
        assertEquals("Pacific Ocean", RadarGeo.region(0.0, -150.0)); assertEquals("India", RadarGeo.region(22.0, 78.0)); assertEquals("Atlantic Ocean", RadarGeo.region(20.0, -40.0))
        assertEquals("Japan", RadarGeo.region(36.0, 139.0)); assertEquals("Indian Ocean", RadarGeo.region(-42.25, 58.72)); assertEquals("Antarctica", RadarGeo.region(-75.0, 10.0))
        assertEquals("Taiwan", RadarGeo.shortPlace("45 km SSE of Hualien City, Taiwan")); assertEquals("Easter Island", RadarGeo.shortPlace("southeast of Easter Island"))
        assertEquals("Fiji Islands", RadarGeo.shortPlace("south of the Fiji Islands")); assertEquals("Kermadec Islands", RadarGeo.shortPlace("Kermadec Islands region"))
        assertEquals("29 Oct, 12:30 PM IST", RadarText.ist(1793257200000L))
        assertEquals("27,500", RadarText.kmh(27547.4))
        assertEquals(1113.0, RadarGeo.distanceKm(28.6, 77.2, 19.07, 72.88), 40.0)   // Delhi–Mumbai
    }
    @Test fun summaryLine() {
        val iss = IssPos(5.0, -150.0, 421.0, 27612.0, "daylight", 0, "wheretheiss.at")
        val qs = RadarParse.usgs(fx("usgs_day.json"))
        val s = RadarText.summary(iss, qs, false)
        assertTrue(s, s.startsWith("ISS abhi Pacific Ocean ke upar hai, 27,600 km/h"))
        assertTrue(s, s.contains("Pichhle 24 ghante mein 29 bade bhukamp, sabse bada 6.4 Easter Island ke paas."))
        assertTrue(RadarText.summary(iss, emptyList(), true).contains("Pichhle 7 din mein koi bada bhukamp"))
        assertTrue(RadarText.summary(null, null, false).contains("ISS ka data abhi nahi mila"))
        assertFalse(RadarText.summary(iss, qs, false, RadarCmd.Focus.ISS).contains("bhukamp"))
        assertFalse(RadarText.summary(iss, qs, false, RadarCmd.Focus.QUAKES).contains("ISS"))
    }
    @Test fun orbitTrackAndJs() {
        val tr = Orbit.track(10.0, 40.0, ascending = true)
        assertTrue(tr.size > 80); assertTrue(tr.all { abs(it.first) <= Orbit.INC + 0.01 && it.second in -180.0..180.0 })
        val now = tr[(45 / 1.5).toInt()]; assertEquals(10.0, now.first, 0.5); assertEquals(40.0, now.second, 0.5)
        assertTrue(tr[31].first > now.first)   // ascending: latitude rises next
        assertTrue(Orbit.ascending(1.0, 2.0)); assertFalse(Orbit.ascending(2.0, 1.0))
        val js = RadarJs.iss(IssPos(1.0, 2.0, 420.0, 27600.0, "", 0, "x"), tr.take(3), follow = true, distKm = 1234.4)
        assertTrue(js.startsWith("setIss({")); assertTrue(js.contains("\"dist\":\"1,234 km\"")); assertTrue(js.contains("\"track\":[["))
        val qj = RadarJs.quakes(RadarParse.usgs(fx("usgs_day.json")), false)
        assertTrue(qj.startsWith("setQuakes([")); assertTrue(qj.contains("\"24 ghante\"")); assertTrue(qj.contains("M6.4 Easter Island"))
        assertTrue(RadarJs.focus("india")!!.contains("\"IND\"")); assertNull(RadarJs.focus("narnia"))
    }
    @Test fun radarNetFallbackWithoutNetwork() {
        val old = RadarNet.http
        try {
            RadarNet.http = { u -> if (u == RadarNet.ISS) null else if (u == RadarNet.ISS_FALLBACK) fx("iss_opennotify.json") else if (u.contains("4.5_day")) fx("usgs_day.json") else null }
            assertEquals("open-notify", RadarNet.iss()!!.source)
            assertEquals(29, RadarNet.quakes(false)!!.size); assertNull(RadarNet.quakes(true))
            RadarNet.http = { null }; assertNull(RadarNet.iss())
        } finally { RadarNet.http = old }
    }
    private fun abs(d: Double) = kotlin.math.abs(d)

    // ------------------------------------------------------------------ EDITH Designer
    @Test fun everyTemplateIsConsistent() {
        for (id in DesignTemplates.IDS) {
            val d = DesignTemplates.build(id)
            assertTrue("$id pins: ${DesignCheck.pins(d)}", DesignCheck.pins(d).isEmpty())
            assertTrue(id, d.parts.isNotEmpty() && d.totalMin > 0 && d.totalMax >= d.totalMin)
            assertTrue(id, d.guide.size >= 3 && d.safety.isNotEmpty())
            assertTrue(id, d.solids.any { it.printable })
            if (id != "drone") assertTrue("$id lint ${DesignCode.lint(d.code)}", DesignCode.lint(d.code).isEmpty())
            assertFalse(id, d.code.contains("{{"))
            assertTrue(id, DesignSvg.render(d).startsWith("<svg") && DesignSvg.render(d).endsWith("</svg>"))
            DesignCode.pinLines(d).forEach { (n, v) -> assertTrue("$id $n", d.code.contains("const int $n = $v;")) }
        }
    }
    @Test fun armEndToEnd() {
        val d = DesignTemplates.build("arm")
        assertEquals("ESP32", d.board); assertEquals(4, d.parts.count { it.id.startsWith("servo_") })
        val pins = DesignCode.parsePins(d.code)
        assertEquals(mapOf("PIN_BASE" to "13", "PIN_SHOULDER" to "14", "PIN_ELBOW" to "27", "PIN_GRIPPER" to "26"), pins)
        assertTrue(d.code.contains("#include <ESP32Servo.h>")); assertTrue(d.code.contains("const int pins[JOINTS] = {PIN_BASE, PIN_SHOULDER, PIN_ELBOW, PIN_GRIPPER};"))
        assertTrue(d.code.contains("WiFi.softAP(\"JARVIS-ARM\""))
        // servos are powered from the adapter, never the board; common ground present
        assertTrue(d.wires.none { it.b.endsWith(":V+") && it.a.startsWith("board:") })
        assertTrue(d.wires.any { it.a == "psu:GND" && it.b == "board:GND" })
        // power: 2×MG90S + 2×SG90 stall ≈ 2.7 A on a 3 A adapter → WARN (honest), not OK/FAIL
        val servo = DesignCheck.power(d).first { it.rail.id == "SERVO" }
        assertEquals(2700, servo.peakMa); assertEquals("WARN", servo.level)
        assertTrue(DesignCheck.powerLines(d).any { it.startsWith("⚠️") })
        assertTrue(DesignText.partsList(d).contains("Kul (approx, estimate): ₹"))
        assertTrue(DesignText.say(d).contains("JARVIS ne 4-DOF Robotic Arm"))
        // Uno variant: PWM pins only
        val u = DesignMods.apply(d, "isko Arduino Uno pe bana")!!.first
        assertEquals("UNO", u.board); assertTrue(DesignCheck.pins(u).isEmpty()); assertEquals("9", DesignCode.parsePins(u.code)["PIN_BASE"])
        assertTrue(u.code.contains("#include <Servo.h>"))
    }
    @Test fun armModifiers() {
        val d = DesignTemplates.build("arm")
        val (d5, msg) = DesignMods.apply(d, "isme ek servo aur jod")!!
        assertEquals(5, d5.parts.count { it.id.startsWith("servo_") }); assertTrue(msg.contains("5-DOF")); assertTrue(DesignCheck.pins(d5).isEmpty())
        assertTrue(d5.code.contains("PIN_WRIST")); assertTrue(d5.solids.any { it.label == "Wrist servo" })
        val d6 = DesignMods.apply(d5, "ek aur servo add karo")!!.first; assertEquals(6, d6.parts.count { it.id.startsWith("servo_") })
        assertEquals(6, DesignMods.apply(d6, "servo aur jod")!!.first.parts.count { it.id.startsWith("servo_") })   // capped
        val h = DesignMods.apply(d, "MG996R laga do")!!.first
        assertTrue(h.parts.any { it.name.startsWith("MG996R") }); assertEquals(10000, h.rails.first { it.id == "SERVO" }.capMa)
        assertEquals("WARN", DesignCheck.power(h).first { it.rail.id == "SERVO" }.level)   // 4×2.5 A stall on 10 A = 100% → honest warning
        assertEquals(3, DesignMods.apply(d, "ek servo hata do")!!.first.parts.count { it.id.startsWith("servo_") })
        assertNull(DesignMods.apply(d, "isko laal rang kar"))
    }
    @Test fun carEndToEnd() {
        val d = DesignTemplates.build("car")
        val p = DesignCode.parsePins(d.code)
        assertEquals("25", p["PIN_ENA"]); assertEquals("18", p["PIN_TRIG"]); assertEquals("19", p["PIN_ECHO"])
        assertTrue(d.code.contains("long distanceCm()")); assertTrue(d.code.contains("go('s');   // deewar paas = ruko"))
        assertTrue(d.parts.any { it.id == "res" })                     // ECHO 5V → 3.3V divider on ESP32
        assertTrue(d.wires.first { it.code == "PIN_ECHO" }.note.contains("2kΩ"))
        assertTrue(DesignCheck.power(d).all { it.level == "OK" })
        val noUs = DesignMods.apply(d, "ultrasonic sensor hata do")!!.first
        assertFalse(noUs.code.contains("PIN_TRIG")); assertTrue(DesignCheck.pins(noUs).isEmpty()); assertTrue(DesignCode.lint(noUs.code).isEmpty())
        val uno = DesignMods.apply(d, "Arduino use kar")!!.first
        assertEquals("UNO", uno.board); assertTrue(DesignCheck.pins(uno).isEmpty()); assertFalse(uno.parts.any { it.id == "res" })
        assertEquals("9", DesignCode.parsePins(uno.code)["PIN_ENA"])
    }
    @Test fun checkerCatchesMistakes() {
        val d = DesignTemplates.build("arm")
        val wrongCode = d.copy(codeTemplate = d.codeTemplate.replace("{{PINS}}", "const int PIN_BASE = 12;\n{{PINS}}"))
        assertTrue(DesignCheck.pins(wrongCode).isNotEmpty())
        val clash = d.copy(wires = d.wires + DWire("board:GPIO13", "cap:+", "#fff", "PIN_EXTRA"))
        assertTrue(DesignCheck.pins(clash).any { it.contains("do jagah") })
        val flash = d.copy(wires = d.wires.map { if (it.code == "PIN_BASE") it.copy(a = "board:GPIO6") else it })
        assertTrue(DesignCheck.pins(flash).any { it.contains("flash") })
        val inOnly = d.copy(wires = d.wires.map { if (it.code == "PIN_BASE") it.copy(a = "board:GPIO34") else it })
        assertTrue(DesignCheck.pins(inOnly).any { it.contains("sirf input") })
        val boardPowered = d.copy(wires = d.wires.map { if (it.b == "servo_base:V+") it.copy(a = "board:3V3") else it })
        assertTrue(DesignCheck.pins(boardPowered).any { it.contains("alag 5V supply") })
        assertTrue(DesignCode.lint("void setup() { (\nvoid loop() {}").isNotEmpty())
    }
    @Test fun stlIsValidBinary() {
        for (id in listOf("arm", "car", "plant")) {
            val d = DesignTemplates.build(id)
            val b = Stl.binary(d.solids, d.title)
            val n = ByteBuffer.wrap(b, 80, 4).order(ByteOrder.LITTLE_ENDIAN).int
            assertEquals(84 + 50 * n, b.size); assertTrue(n >= 12)
            assertTrue(String(b, 0, 80).startsWith("JARVIS Designer"))
            // every normal is unit length and points away from its solid's centre (outward winding)
            val bb = ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN); bb.position(84)
            repeat(n) { val nx = bb.float; val ny = bb.float; val nz = bb.float; val l = Math.sqrt((nx * nx + ny * ny + nz * nz).toDouble()); assertEquals(1.0, l, 1e-3); bb.position(bb.position() + 38) }
        }
        val box = DSolid("box", "p", 0.0, 0.0, 0.0, 10.0, 10.0, 10.0, "#fff", printable = true)
        Stl.triangles(box).forEach { (a, b, c) -> val nrm = (b - a).cross(c - a); val ctr = Stl.V((a.x + b.x + c.x) / 3, (a.y + b.y + c.y) / 3, (a.z + b.z + c.z) / 3); assertTrue(nrm.x * ctr.x + nrm.y * ctr.y + nrm.z * ctr.z > 0) }
        val cyl = DSolid("cyl", "p", 0.0, 0.0, 0.0, 10.0, 10.0, 10.0, "#fff", printable = true)
        Stl.triangles(cyl).forEach { (a, b, c) -> val nrm = (b - a).cross(c - a); val ctr = Stl.V((a.x + b.x + c.x) / 3, (a.y + b.y + c.y) / 3, (a.z + b.z + c.z) / 3); assertTrue(nrm.x * ctr.x + nrm.y * ctr.y + nrm.z * ctr.z > -1e-9) }
        assertEquals(84, Stl.binary(listOf(box.copy(printable = false)), "x").size)
    }
    @Test fun designCommands() {
        listOf("JARVIS, robotic arm design kar" to "arm", "JARVIS ESP32 wala 4 servo robotic arm design kar" to "arm", "robot car bana" to "car", "obstacle avoiding car bana do" to "car",
            "line follower robot design karo" to "line", "drone design kar" to "drone", "plant watering system bana" to "plant", "smart home project bana" to "home",
            "weather station banao" to "weather", "Arduino robot car design kar" to "car").forEach { (p, id) ->
            val c = DesignCmd.parse(p); assertTrue(p, c is DesignCmd.Cmd.Create); assertEquals(p, id, (c as DesignCmd.Cmd.Create).template) }
        assertEquals("UNO", (DesignCmd.parse("Arduino robot car design kar") as DesignCmd.Cmd.Create).board)
        // view/modify only while a design is open / the last card
        assertNull(DesignCmd.parse("wiring dikha")); assertNull(DesignCmd.parse("code de"))
        assertEquals(DesignCmd.Cmd.Show("wiring"), DesignCmd.parse("wiring dikha", true))
        assertEquals(DesignCmd.Cmd.Show("code"), DesignCmd.parse("code de", true))
        assertEquals(DesignCmd.Cmd.Show("parts"), DesignCmd.parse("parts list", true))
        assertEquals(DesignCmd.Cmd.Show("stl"), DesignCmd.parse("STL bana", true))
        assertEquals(DesignCmd.Cmd.Show("assemble"), DesignCmd.parse("assemble karke dikha", true))
        assertTrue(DesignCmd.parse("isme ek servo aur jod", true) is DesignCmd.Cmd.Modify)
        // non-collisions: EDITH coder, AI creator, 3D Scene Studio, image, editor, music, persona switch
        listOf("JARVIS, ek website bana", "JARVIS, ek AI bana jiska naam ROCKY ho", "3D scene banao: robotic arm desk pe", "robot ki image bana", "drone wali video edit kar",
            "robot car ka gaana chala", "JARVIS aao", "JARVIS, todo app bana").forEach { assertNull(it, DesignCmd.parse(it)) }
        assertTrue(home("JARVIS, robotic arm design kar") is HomeCmds.Cmd.Design)
        assertTrue(home("JARVIS aao") is HomeCmds.Cmd.Switch)
        assertTrue(home("code de", recent = ChatLog.Kind.DESIGN) is HomeCmds.Cmd.Design)
        assertFalse(home("code de") is HomeCmds.Cmd.Design)
        assertTrue(home("Tum Hi Ho chala", recent = ChatLog.Kind.DESIGN) is HomeCmds.Cmd.Music)
        assertNotNull(HomeRegistry.byId("designer"))
    }
    @Test fun designStoreRoundTrip() {
        val d = DesignMods.apply(DesignTemplates.build("arm"), "isme ek servo aur jod")!!.first
        val back = DesignStore.decode(DesignStore.encode(d))!!
        assertEquals(d.parts.map { it.id }, back.parts.map { it.id }); assertEquals(d.code, back.code); assertEquals(listOf("+1 servo"), back.mods)
        assertEquals("car", DesignStore.decode(DesignStore.encode(DesignTemplates.car("UNO", false)))!!.template)
        assertNull(DesignStore.decode("junk")); assertNull(DesignStore.decode(null))
    }
    @Test fun versionIs126() { assertTrue(AppVersion.CODE >= 28) }   // v1.27 bumped it
}
