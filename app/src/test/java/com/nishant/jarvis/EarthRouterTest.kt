package com.nishant.jarvis

import android.content.Intent
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.robolectric.Robolectric
import java.io.File

/** v1.47 JARVIS Earth — Hinglish voice → Earth tools through the real v1.45 offline router, the 4 registry tools, the hands-free handlers and the screen (Robolectric, no WebGL). */
@org.junit.runner.RunWith(org.robolectric.RobolectricTestRunner::class)
@org.robolectric.annotation.Config(sdk = [34])
class EarthRouterTest {
    private fun fx(n: String): String = (javaClass.classLoader!!.getResourceAsStream("earth/$n") ?: File("src/test/resources/earth/$n").inputStream()).bufferedReader().use { it.readText() }
    private fun report(name: String, text: String) { try { File("/tmp/earth/reports").mkdirs(); File("/tmp/earth/reports/$name").writeText(text) } catch (_: Exception) {} }

    /** phrase → tool, key arg (written before tuning; Hinglish as he types/speaks). */
    private val EARTH = listOf(
        "Delhi dikhao" to "earth_search:place=delhi", "Taj Mahal pe le chalo" to "earth_search:place=taj mahal", "map pe India Gate dikhao" to "earth_search:place=india gate",
        "jarvis earth kholo" to "earth_open:", "3d map kholo" to "earth_open:", "map kholo" to "earth_open:", "naksha dikhao" to "earth_open:",
        "mumbai le chalo" to "earth_search:place=mumbai", "gateway of india dikhao" to "earth_search:place=gateway of india", "shimla dikhao 3d mein" to "earth_search:place=shimla",
        "map pe roorkee iit dikhao" to "earth_search:place=roorkee iit", "eiffel tower dikhao" to "earth_search:place=eiffel tower", "burj khalifa kahan hai" to "earth_search:place=burj khalifa",
        "map pe mera ghar dikhao" to "earth_search:place=mera ghar",
        "ghar se station ka rasta" to "earth_route:to=station", "ghar se railway station ka rasta batao" to "earth_route:to=railway station", "India Gate kaise jaun" to "earth_route:to=india gate",
        "connaught place se india gate tak ka rasta" to "earth_route:from=connaught place", "station ka rasta dikhao" to "earth_route:to=station", "airport ka route batao" to "earth_route:to=airport",
        "college se ghar paidal kaise jaun" to "earth_route:mode=foot", "haridwar ka rasta cycle se" to "earth_route:mode=bike", "agra kitni door hai" to "earth_route:to=agra",
        "satellite on karo" to "earth_layer:name=satellite", "satellite view dikhao" to "earth_layer:name=satellite", "baarish dikhao" to "earth_layer:name=rain", "map pe baarish dikhao" to "earth_layer:name=rain",
        "baarish radar on karo" to "earth_layer:name=rain", "raat wala map dikhao" to "earth_layer:name=night", "pahad dikhao" to "earth_layer:name=terrain", "terrain on karo" to "earth_layer:name=terrain",
        "3d buildings dikhao" to "earth_layer:name=buildings", "map ko holo style mein karo" to "earth_layer:name=holo", "map pe ISS dikhao" to "earth_layer:name=iss", "map pe flights dikhao" to "earth_layer:name=flights",
        "satellite band karo" to "earth_layer:name=map", "raat ki roshni dikhao" to "earth_layer:name=nightlights", "map pe bhukamp dikhao" to "earth_layer:name=quakes", "normal map karo" to "earth_layer:name=map",
        "map pe poori duniya dikhao" to "earth_open:view=globe", "map pe meri location dikhao" to "earth_open:view=me")
    /** Must NOT become Earth (other features own them). */
    private val NOT_EARTH = listOf(
        "delhi ka mausam batao" to "weather", "kal barish hogi kya" to "weather", "iss abhi kahan hai" to "radar", "ISS kab dikhega" to "radar", "globe kholo" to "radar", "radar kholo" to "radar",
        "meri photos dikhao" to "", "mere notes dikhao" to "notes_list", "goa ka 3 din ka trip plan karo" to "trip", "youtube pe lofi dhundo" to "youtube_search", "news dikhao" to "news",
        "mumbai indians ka score" to "cricket_score", "mere apps dikhao" to "app_list", "rahul ko call karo" to "call", "bas chup ho ja" to "", "mere app me dark mode add karo" to "", "screen ki roshni kam karo" to "", "ek wallpaper banao pahadon ka" to "", "ruk jao" to "", "home pe jao" to "")

    @After fun tearDown() { EarthActivity.liveWeb = true; HandsFree.syncForTests = false; EarthNet.http = { u -> EarthNet.get(u) }; EarthNet.sleeper = { Thread.sleep(it) }; EarthExec.location = null; EarthNet.clearForTests() }

    @Test fun hinglishPhrasesRouteToEarth() {
        var ok = 0; val miss = ArrayList<String>()
        for ((p, want) in EARTH) {
            val r = HfRouter.route(p); val tool = want.substringBefore(':'); val kv = want.substringAfter(':')
            val good = r?.tool == tool && (kv.isBlank() || r.args[kv.substringBefore('=')] == kv.substringAfter('='))
            if (good) ok++ else miss += "$p\twant=$want\tgot=${r?.tool}:${r?.args}"
        }
        var neg = 0; val negMiss = ArrayList<String>()
        for ((p, want) in NOT_EARTH) { val got = HfRouter.route(p)?.tool ?: ""; if (got !in EarthTools.IDS && (want.isBlank() || got == want)) neg++ else negMiss += "$p\twant=$want\tgot=$got" }
        report("earth_router.txt", "earth phrases: $ok/${EARTH.size}\nnot-earth kept: $neg/${NOT_EARTH.size}\n\nMISSES\n" + (miss + negMiss).joinToString("\n"))
        assertTrue("earth $ok/${EARTH.size}: $miss", ok * 100 / EARTH.size >= 90)
        assertTrue("not-earth $neg/${NOT_EARTH.size}: $negMiss", negMiss.isEmpty())
    }
    @Test fun v145CorporaDoNotLoseAPhrase() {
        // every row of the v1.45 blind + held-out corpora that routes to an Earth tool would be a regression
        for (name in listOf("corpus", "holdout")) {
            val rows = (javaClass.classLoader!!.getResourceAsStream("v145/$name.tsv") ?: File("src/test/resources/v145/$name.tsv").takeIf { it.exists() }?.inputStream() ?: continue)
                .bufferedReader().readLines().filter { it.contains('\t') && !it.startsWith("#") }.map { it.substringBefore('\t') to it.substringAfter('\t').trim() }
            val stolen = rows.filter { (p, want) -> HfRouter.route(p)?.tool in EarthTools.IDS && want !in EarthTools.IDS }
            assertTrue("$name: Earth took ${stolen.map { it.first }}", stolen.isEmpty())
        }
    }
    @Test fun registryHasTheFourTools() {
        for (id in listOf("earth_open", "earth_search", "earth_route", "earth_layer")) {
            val t = HfTools.byId(id); assertTrue("$id in HfTools.ALL (merge patch applied)", t != null); t!!
            assertEquals(HfTools.Risk.SAFE, t.risk); assertTrue(t.exec == "n:$id"); assertTrue(t.examples.size >= 2)
            for (e in t.examples) assertEquals("$id example '$e'", id, HfRouter.route(e)?.tool)
            org.json.JSONObject(HfTools.schema(t).toString()); org.json.JSONObject(HfTools.geminiSchema(t).toString())
        }
        assertEquals(HfTools.ALL.size, HfTools.ids.toSet().size)
        assertTrue(HfTools.byId("earth_route")!!.param("mode")!!.enum == listOf("car", "bike", "foot"))
    }
    @Test fun aiArgsBecomePicks() {
        assertEquals(EarthLayers.Pick("style", "satellite"), EarthTools.pick(mapOf("name" to "satellite", "state" to "on"), ""))
        assertEquals(EarthLayers.Pick("style", "map"), EarthTools.pick(mapOf("name" to "satellite", "state" to "off"), ""))
        assertEquals(EarthLayers.Pick("layer", "rain", false), EarthTools.pick(mapOf("name" to "rain", "state" to "off"), ""))
        assertEquals(EarthLayers.Pick("layer", "terrain"), EarthTools.pick(emptyMap(), "pahad dikhao"))
    }

    // ------------------------------------------------------------------ hands-free handlers (network mocked with the recorded answers)
    private fun mockNet() { EarthNet.clearForTests(); EarthNet.sleeper = {}; EarthNet.http = { u -> when {
        u.contains("photon") && u.contains("India+Gate") -> fx("photon_india_gate.json"); u.contains("photon") && u.contains("Taj") -> fx("photon_taj.json")
        u.contains("photon") && u.contains("railway+station") -> fx("photon_station_roorkee_biased.json"); u.contains("photon") -> fx("photon_empty.json")
        u.contains("nominatim") -> "[]"; u.contains("project-osrm") -> fx("osrm_car_delhi.json"); u.contains("routed-foot") -> fx("fossgis_foot_delhi.json"); u.contains("routed-bike") -> fx("fossgis_bike_delhi.json")
        else -> null } } }
    @Test fun searchToolFindsAndOpensTheMap() {
        val ctx = org.robolectric.RuntimeEnvironment.getApplication(); HandsFree.syncForTests = true; mockNet(); EarthExec.ui = { it() }
        val r = EarthExec.run(ctx, "earth_search", mapOf("place" to "Taj Mahal"), "Taj Mahal pe le chalo")
        assertTrue(r.text, r.text.startsWith("📍 Taj Mahal")); assertEquals("27.175", r.data["lat"]!!.take(6))
        val started = org.robolectric.Shadows.shadowOf(ctx).nextStartedActivity
        assertEquals(EarthActivity::class.java.name, started.component!!.className); assertEquals("show", started.getStringExtra(EarthActivity.EXTRA_ACTION))
        assertTrue(EarthExec.run(ctx, "earth_search", mapOf("place" to "zzqqxx"), "").text.contains("nahi mila"))
    }
    @Test fun routeToolSpeaksDistanceAndTime() {
        val ctx = org.robolectric.RuntimeEnvironment.getApplication(); HandsFree.syncForTests = true; mockNet(); EarthExec.ui = { it() }
        EarthExec.location = { EPlace("Meri location", "", 28.6129, 77.2295, "me") }
        val r = EarthExec.run(ctx, "earth_route", mapOf("to" to "India Gate", "mode" to "car"), "india gate ka rasta")
        assertTrue(r.text, r.text.contains("km") && r.text.contains("min") && r.text.contains("bina traffic"))
        // "ghar" with no saved home → honest ask, no crash
        val h = EarthExec.run(ctx, "earth_route", mapOf("from" to "ghar", "to" to "station"), "ghar se station ka rasta")
        assertTrue(h.text, h.text.contains("Ghar ka pata save nahi"))
        EarthExec.setHome(ctx, EPlace("x", "", 29.87, 77.89)); mockNet()
        val h2 = EarthExec.run(ctx, "earth_route", mapOf("from" to "ghar", "to" to "station", "mode" to "foot"), "ghar se station ka rasta paidal")
        assertTrue(h2.text, h2.text.startsWith("🧭 Ghar → Roorkee") && h2.text.contains("paidal"))
        report("route_tool.txt", r.text + "\n\n" + h2.text)
    }
    @Test fun screenTakesVoiceCommands() {
        EarthActivity.liveWeb = false; HandsFree.syncForTests = true
        val c = Robolectric.buildActivity(EarthActivity::class.java, Intent().putExtra(EarthActivity.EXTRA_ACTION, "open")).setup(); val a = c.get()
        assertTrue(a.jsLog.first().startsWith("E.start({")); assertTrue(a.jsLog.any { it.startsWith("E.setDayNight(") })
        a.apply(EarthLayers.Pick("style", "satellite")); assertEquals("E.setStyle(\"satellite\")", a.jsLog.last()); assertEquals("satellite", a.cfg.style)
        a.saveState("{\"style\":\"night\",\"layers\":{\"terrain\":true,\"iss\":false}}")
        val again = Robolectric.buildActivity(EarthActivity::class.java, Intent().putExtra(EarthActivity.EXTRA_ACTION, "layer").putExtra(EarthActivity.EXTRA_PICK_KIND, "layer").putExtra(EarthActivity.EXTRA_PICK_ID, "rain").putExtra(EarthActivity.EXTRA_PICK_ON, true)).setup().get()
        assertTrue("settings survive", again.jsLog.first().contains("\"style\":\"night\"")); assertTrue(again.jsLog.contains("E.setLayer(\"rain\",true)"))
        assertTrue(again.jsLog.first().contains("E.setLayer(\"terrain\",true)"))
        val p = EarthSearch.parsePhoton(fx("photon_taj.json")).first()
        again.handle(Intent().putExtra(EarthActivity.EXTRA_ACTION, "show").putExtra(EarthActivity.EXTRA_PLACE_JSON, p.json().toString()))
        assertTrue(again.jsLog.last().startsWith("E.showPlace(")); assertEquals(p.name, again.lastPlace?.name)
        assertEquals(again, EarthActivity.open())
        c.pause().stop().destroy()
    }
}
