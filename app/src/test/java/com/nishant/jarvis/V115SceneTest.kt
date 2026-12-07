package com.nishant.jarvis

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.sqrt

/** v1.15 3D Scene Studio: scene JSON parse/repair, local composer, edit parser, camera path math, export params. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class V115SceneTest {

    private fun overlapsOnSameSupport(s: Scene3D.Scene): List<String> {
        val bad = ArrayList<String>()
        val solid = s.objects.filter { !it.floating && it.name != "rug" }
        for (i in solid.indices) for (j in i + 1 until solid.size) { val a = solid[i]; val b = solid[j]
            if (a.on != b.on || a.id == b.on || b.id == a.on) continue
            val fa = Scene3D.footprint(a); val fb = Scene3D.footprint(b)
            val ox = minOf(fa[2], fb[2]) - maxOf(fa[0], fb[0]); val oz = minOf(fa[3], fb[3]) - maxOf(fa[1], fb[1])
            if (ox > 1.0 && oz > 1.0) bad.add("${a.id}/${b.id}") }
        return bad
    }
    private fun grounded(s: Scene3D.Scene) = s.objects.filter { !it.floating }.all { o ->
        val sup = o.on?.let { s.obj(it) }
        if (sup == null) abs(o.pos[1]) < 0.01 else abs(o.pos[1] - Scene3D.topY(sup)) < 0.01 }

    // ------------------------------------------------------------------ parse + repair
    @Test fun parsesGeminiReplyWithFencesMetresAliasesAndDuplicates() {
        val reply = """Sure! ```json
{"name":"Night desk","units":"m","mood":"night","sky":{"type":"stars","top":"#000","bottom":"112244"},
 "ground":{"type":"wood","color":"brown","size":6},"room":{"walls":true,"w":5,"d":4,"h":2.8},
 "lights":[{"type":"sun","color":"#8899ff","intensity":0.5,"pos":[-2,3,-4]},{"type":"bulb","color":"warm","intensity":2,"pos":[0,1.2,0]}],
 "camera":{"pos":[0,2,4],"target":[0,0.7,0],"fov":55,"move":"push","seconds":10},
 "objects":[{"id":"desk","name":"study table","pos":[0,0,-1]},
            {"id":"laptop","template":"laptop","pos":[0,2.5,-1],"on":"desk"},
            {"id":"laptop","name":"Lamp","color":"black","pos":[0.4,0,-1.1],"on":"desk"},
            {"name":"unicorn statue","pos":[1,0,1]}]}
```"""
        val s = Scene3D.parse(reply)
        assertEquals(4, s.objects.size)
        assertEquals("desk", s.objects[0].name); assertEquals("prop", s.objects[0].kind)
        assertEquals("laptop", s.objects[1].name); assertEquals("template", s.objects[1].kind)
        assertEquals("lamp", s.objects[2].name); assertTrue("ids unique", s.objects.map { it.id }.toSet().size == 4)
        assertEquals(-100.0, s.objects[0].pos[2], 1e-6)                 // metres -> cm
        assertEquals(500.0, s.room.w, 1e-6); assertEquals("directional", s.lights[0].type); assertEquals("point", s.lights[1].type)
        assertEquals("push", s.camera.move); assertEquals("#112244", s.sky.bottom)
        assertEquals("cube", s.objects[3].name)                          // unknown -> placeholder cube, never a crash
        val rep = Scene3D.validateAndRepair(s)
        assertTrue(grounded(s))
        assertEquals(76.0, s.obj("laptop")!!.pos[1], 0.01)                // dropped from 2.5 m onto the desk top
        assertTrue(rep.fixes.any { it.contains("laptop") })
        assertTrue(overlapsOnSameSupport(s).isEmpty())
    }

    @Test fun repairClampsCountsLightsAndKeepsThingsInTheRoom() {
        val s = Scene3D.Scene("big")
        repeat(40) { i -> s.objects.add(Scene3D.Obj("c$i", "prop", "cube", "Cube").apply { pos = doubleArrayOf(0.0, 300.0, 0.0) }) }
        repeat(7) { s.lights.add(Scene3D.Light("ambient", "#ffffff", 0.3)) }
        s.room = Scene3D.Room(true, "#222222", 400.0, 400.0, 260.0)
        s.objects[0].pos = doubleArrayOf(5000.0, 0.0, 0.0)
        val rep = Scene3D.validateAndRepair(s)
        assertEquals(Scene3D.MAX_OBJECTS, s.objects.size)
        assertTrue(s.lights.size <= Scene3D.MAX_LIGHTS)
        assertTrue("a key light exists", s.lights.any { it.type != "ambient" })
        assertTrue(grounded(s)); assertTrue(overlapsOnSameSupport(s).isEmpty())
        assertTrue(rep.fixes.isNotEmpty())
        for (o in s.objects) { val f = Scene3D.footprint(o); assertTrue("${o.id} inside", f[0] >= -200.5 && f[2] <= 200.5) }
    }

    @Test fun supportLoopsAndMissingSupportsAreCleared() {
        val s = Scene3D.Scene()
        s.objects.add(Scene3D.Obj("a", "prop", "cube", "A").apply { on = "b" })
        s.objects.add(Scene3D.Obj("b", "prop", "cube", "B").apply { on = "a"; pos = doubleArrayOf(200.0, 0.0, 0.0) })
        s.objects.add(Scene3D.Obj("c", "prop", "sphere", "C").apply { on = "ghost"; pos = doubleArrayOf(-200.0, 0.0, 0.0) })
        Scene3D.validateAndRepair(s)
        assertTrue(grounded(s)); assertNull(s.obj("c")!!.on)
    }

    @Test fun floatingObjectsKeepTheirHeightAndRoundTripJson() {
        val s = SceneCompose.compose("space mein floating JARVIS logo")
        val logo = s.objects.first { it.kind == "logo" }
        assertTrue(logo.floating); assertTrue(logo.pos[1] > 30)
        val again = Scene3D.parse(s.json().toString()); Scene3D.validateAndRepair(again)
        assertEquals(s.objects.size, again.objects.size)
        assertEquals(logo.pos[1], again.obj(logo.id)!!.pos[1], 0.11)
        assertEquals("JARVIS", again.obj(logo.id)!!.text)
        val r = Scene3D.resolved(again)
        assertTrue(r.getJSONArray("objects").getJSONObject(0).has("built"))
        assertEquals(6, r.getJSONArray("bounds").length())
    }

    @Test fun everyPropAndTemplateBuildsStandingOnTheGround() {
        for (n in SceneProps.NAMES + Templates3D.NAMES) {
            val s = Scene3D.build(Scene3D.Obj(n, if (n in Templates3D.NAMES) "template" else if (n == "text" || n == "logo") n else "prop", n, n).apply { text = "HI" })
            assertNotNull(n, s); val b = Spec3D.bounds(s!!)
            assertEquals("$n on the ground", 0.0, b[1], 0.05)
            assertTrue("$n centred", abs(b[0] + b[3]) < 1.0 && abs(b[2] + b[5]) < 1.0)
            assertTrue("$n has parts", s.parts.isNotEmpty())
        }
        val t = SceneProps.text3d("JARVIS", "#22e5ff")
        assertTrue(t.parts.size >= 14)                                    // J A R V I S strokes
        assertTrue(Spec3D.bounds(t).let { it[3] - it[0] } > 150)
    }

    // ------------------------------------------------------------------ local composer
    @Test fun localComposerBuildsDecentScenesForTwelvePrompts() {
        data class Case(val prompt: String, val setting: SceneCompose.Setting, val must: List<String>)
        val cases = listOf(
            Case("ek desk pe laptop, lamp, plant, raat wala room", SceneCompose.Setting.NIGHT_ROOM, listOf("desk", "laptop", "lamp", "plant", "chair")),
            Case("space mein floating JARVIS logo", SceneCompose.Setting.SPACE, listOf("logo", "planet")),
            Case("ek ghar, do ped aur ek red car, din ka time", SceneCompose.Setting.OUTDOOR, listOf("house", "tree", "car")),
            Case("beach pe sunset", SceneCompose.Setting.BEACH, listOf("palm", "umbrella")),
            Case("pahad aur jungle", SceneCompose.Setting.MOUNTAINS, listOf("mountain", "tree")),
            Case("gaming setup with monitor keyboard headphones and speaker, neon room", SceneCompose.Setting.NIGHT_ROOM, listOf("desk", "monitor", "keyboard", "headphones")),
            Case("bedroom with bed, sofa, bookshelf and a floor lamp", SceneCompose.Setting.DAY_ROOM, listOf("bed", "sofa", "bookshelf", "floor_lamp")),
            Case("red cube aur blue sphere", SceneCompose.Setting.STUDIO, listOf("cube", "sphere")),
            Case("city street at night with car", SceneCompose.Setting.CITY, listOf("car", "streetlamp", "house")),
            Case("kursi aur mez, din wala kamra", SceneCompose.Setting.DAY_ROOM, listOf("desk", "chair")),
            Case("park mein bench, 3 trees aur ek street lamp", SceneCompose.Setting.OUTDOOR, listOf("bench", "tree", "streetlamp")),
            Case("robot aur rocket space mein", SceneCompose.Setting.SPACE, listOf("robot", "rocket")),
            Case("\"NISHANT\" naam ka 3d logo", SceneCompose.Setting.STUDIO, listOf("logo")))
        for (c in cases) {
            val names = SceneCatalog.mentions(c.prompt).map { it.name }.toSet()
            assertEquals(c.prompt, c.setting, SceneCompose.setting(c.prompt, names))
            val s = SceneCompose.compose(c.prompt)
            val have = s.objects.map { it.name }.toSet()
            for (m in c.must) assertTrue("${c.prompt}: $m missing in $have", m in have)
            assertTrue(c.prompt, s.objects.size in 1..Scene3D.MAX_OBJECTS)
            assertTrue("${c.prompt}: grounded", grounded(s))
            assertTrue("${c.prompt}: overlaps ${overlapsOnSameSupport(s)}", overlapsOnSameSupport(s).isEmpty())
            assertTrue(c.prompt, s.lights.size in 1..Scene3D.MAX_LIGHTS)
            assertEquals(c.prompt, "local", s.source)
        }
        val desk = SceneCompose.compose("ek desk pe laptop, lamp, plant, raat wala room")
        for (n in listOf("laptop", "lamp", "plant")) assertEquals("$n on the desk", "desk", desk.objects.first { it.name == n }.on)
        assertEquals("#c8102e", SceneCompose.compose("ek ghar, do ped aur ek red car").objects.first { it.name == "car" }.color)
        assertEquals(2, SceneCompose.compose("ek ghar, do ped aur ek red car").objects.count { it.name == "tree" })
        assertEquals("NISHANT", SceneCompose.compose("\"NISHANT\" naam ka 3d logo").objects.first { it.kind == "logo" }.text)
        assertEquals("night", desk.mood); assertTrue(desk.room.walls)
    }

    // ------------------------------------------------------------------ edit parser
    private val room get() = SceneCompose.compose("ek desk pe laptop, lamp, plant, raat wala room")

    @Test fun editParserUnderstandsHinglish() {
        val s = room
        fun one(t: String, sel: String? = null) = SceneEdit.parse(t, s, sel).single()
        assertEquals(SceneCmd.Move("lamp", -1.0, 0.0, 0.0, -1.0), one("lamp ko left karo"))
        assertEquals(SceneCmd.Move("chair", 0.0, 0.0, -1.0, -0.5), one("chair ko thoda peeche karo"))
        assertEquals(SceneCmd.Move("plant", 1.0, 0.0, 0.0, 20.0), one("plant ko 20 cm right karo"))
        assertEquals(SceneCmd.Remove("plant"), one("plant hata do"))
        assertEquals(SceneCmd.Remove("lamp"), one("isko delete karo", "lamp"))
        assertEquals(SceneCmd.LightColor("#1f6fd1"), one("light blue karo"))
        assertEquals(SceneCmd.Mood("day"), one("raat se din karo"))
        assertEquals(SceneCmd.Mood("night"), one("raat kar do"))
        assertEquals(SceneCmd.Mood("sunset"), one("sunset wala look do"))
        assertEquals(SceneCmd.Color("laptop", "#c8102e"), one("laptop ko laal karo"))
        assertTrue(one("laptop bada karo") is SceneCmd.Scale)
        assertEquals(0.75, (one("plant chhota karo") as SceneCmd.Scale).factor, 1e-9)
        assertTrue(one("chair ko ghumao") is SceneCmd.Rotate)
        assertEquals(180.0, abs((one("chair ko ulta ghumao") as SceneCmd.Rotate).degrees), 1e-9)
        assertEquals(SceneCmd.Add("chair", 1, null, null), one("ek aur chair add karo"))
        assertEquals("desk", (one("desk pe ek mug rakho") as SceneCmd.Add).on)
        assertEquals(SceneCmd.LightLevel(1.4), one("light tez karo"))
        assertTrue(one("lamp ko upar karo") is SceneCmd.Move)
        assertEquals(SceneCmd.CameraMove("fly"), one("camera fly through karo"))
        assertEquals(2, SceneEdit.parse("lamp ko left karo aur plant hata do", s, null).size)
        assertTrue(SceneEdit.parse("kya haal hai", s, null).isEmpty())   // -> Gemini fallback
    }

    @Test fun editsApplyAndRepair() {
        val s = room
        val x0 = s.obj("lamp")!!.pos[0]
        var r = SceneEdit.apply(s, SceneEdit.parse("lamp ko left karo", s, null)[0], null)
        assertTrue(r.ok); assertTrue(s.obj("lamp")!!.pos[0] < x0); assertEquals("desk", s.obj("lamp")!!.on)
        // camera looking from behind (yaw 180): screen-left is world +x
        val x1 = s.obj("laptop")!!.pos[0]
        SceneEdit.apply(s, SceneCmd.Move("laptop", -1.0, 0.0, 0.0, 5.0), null, 180.0)
        assertTrue(s.obj("laptop")!!.pos[0] > x1)
        r = SceneEdit.apply(s, SceneCmd.Remove("plant"), "plant"); assertNull(s.obj("plant")); assertNull(r.selected)
        SceneEdit.apply(s, SceneCmd.LightColor("#1f6fd1"), null)
        assertTrue(s.lights.filter { it.type == "point" || it.type == "directional" }.all { it.color == "#1f6fd1" })
        SceneEdit.apply(s, SceneCmd.Mood("day"), null); assertEquals("day", s.mood); assertEquals("day", s.sky.type)
        r = SceneEdit.apply(s, SceneCmd.Add("chair", 1, null, null), null); assertEquals("chair_2", r.selected)
        assertTrue(overlapsOnSameSupport(s).isEmpty()); assertTrue(grounded(s))
        // removing the desk lets its items fall to the floor
        SceneEdit.apply(s, SceneCmd.Remove("desk"), null)
        assertEquals(0.0, s.obj("laptop")!!.pos[1], 0.01); assertTrue(grounded(s))
        assertFalse(SceneEdit.apply(s, SceneCmd.Remove(null), null).ok)
    }

    // ------------------------------------------------------------------ camera math + export params
    private val box = doubleArrayOf(-100.0, 0.0, -60.0, 100.0, 120.0, 60.0)
    private fun dist(p: SceneCamera.Pose) = sqrt((0 until 3).sumOf { (p.pos[it] - p.target[it]).let { d -> d * d } })

    @Test fun cameraPathsBehave() {
        val o0 = SceneCamera.pose("orbit", 0.0, box); val o1 = SceneCamera.pose("orbit", 1.0, box)
        for (i in 0..2) assertEquals("orbit loops", o0.pos[i], o1.pos[i], 1e-6)
        val half = SceneCamera.pose("orbit", 0.5, box)
        assertTrue("half way is the other side", (half.pos[2] - half.target[2]) * (o0.pos[2] - o0.target[2]) < 0)
        assertTrue("push moves in", dist(SceneCamera.pose("push", 1.0, box)) < dist(SceneCamera.pose("push", 0.0, box)) * 0.6)
        val top0 = SceneCamera.pose("top", 0.0, box)
        val el = Math.toDegrees(atan2(top0.pos[1] - top0.target[1], hypot(top0.pos[0] - top0.target[0], top0.pos[2] - top0.target[2])))
        assertTrue("top-down starts overhead ($el)", el > 80)
        val endEl = SceneCamera.pose("top", 1.0, box).let { p -> Math.toDegrees(atan2(p.pos[1] - p.target[1], hypot(p.pos[0] - p.target[0], p.pos[2] - p.target[2]))) }
        assertTrue(endEl in 10.0..30.0)
        for (mv in SceneCamera.MOVES) {
            val f = SceneCamera.path(mv, 240, box, 50.0, 9.0 / 16.0, null)
            assertEquals(240 * 7, f.size)
            assertTrue("$mv smooth: ${SceneCamera.maxTurnPerFrame(f)}", SceneCamera.maxTurnPerFrame(f) < 3.0)
            for (i in 0 until 240) assertTrue("$mv above ground", f[i * 7 + 1] > 5)
        }
        // inside a room every pose stays inside the walls
        val room = doubleArrayOf(500.0, 420.0, 280.0)
        for (mv in SceneCamera.MOVES) { val f = SceneCamera.path(mv, 120, doubleArrayOf(-65.0, 0.0, -150.0, 65.0, 110.0, -90.0), 58.0, 9.0 / 16.0, room)
            for (i in 0 until 120) { assertTrue(abs(f[i * 7]) <= 236); assertTrue(abs(f[i * 7 + 2]) <= 196); assertTrue(f[i * 7 + 1] in 24.0..266.0) } }
        // fit: the bounding sphere fits the narrow (horizontal) side of a 9:16 frame
        val d = SceneCamera.fitDistance(100.0, 50.0, 9.0 / 16.0, 1.0)
        val hHalf = Math.atan(Math.tan(Math.toRadians(25.0)) * 9.0 / 16.0)
        assertEquals(100.0, d * Math.sin(hHalf), 1e-6)
    }

    @Test fun exportParams() {
        val p = SceneCamera.params(8.0)
        assertEquals(1080, p.width); assertEquals(1920, p.height); assertEquals(30, p.fps); assertEquals(240, p.frames)
        assertEquals(1_000_000L, p.ptsUs(30)); assertEquals(9.0 / 16.0, p.aspect, 1e-9)
        assertEquals(6.0, SceneCamera.params(2.0).seconds, 0.0); assertEquals(12.0, SceneCamera.params(60.0).seconds, 0.0)
        assertEquals(360, SceneCamera.params(12.0).frames); assertEquals(180, SceneCamera.params(Double.NaN, "fast").frames - 60)
        val f = SceneCamera.params(6.0, "fast"); assertEquals(720, f.width); assertEquals(1280, f.height); assertTrue(f.bitrate < p.bitrate)
        assertEquals(SceneVideoMath.frameTimesUs(30, 3).toList(), listOf(0L, 33_333L, 66_666L))
        assertEquals(3, SceneVideoMath.loops(3000, 8000)); assertEquals(0, SceneVideoMath.loops(0, 8000))
        assertTrue(SceneVideoMath.fileName("Desk pe laptop, raat!", 42).matches(Regex("JARVIS_Scene_desk_pe_laptop_raat_42\\.mp4")))
    }

    @Test fun voiceIntents() {
        assertEquals("ek desk pe laptop lamp", SceneIntent.sceneRequest("3D scene banao ek desk pe laptop, lamp"))
        assertEquals("desk pe laptop", SceneIntent.sceneRequest("Jarvis desk pe laptop wala 3d scene banao"))
        assertNull(SceneIntent.sceneRequest("screen dekh ke batao"))
        assertNull(SceneIntent.sceneRequest("scene ka video banao"))
        assertTrue(SceneIntent.isVideoRequest("scene ka video banao"))
        assertTrue(SceneIntent.isVideoRequest("is scene ki reel banao"))
        assertFalse(SceneIntent.isVideoRequest("video edit karo"))
    }
}
