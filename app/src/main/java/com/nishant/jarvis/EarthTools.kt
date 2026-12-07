package com.nishant.jarvis

/**
 * v1.47 🌏 JARVIS Earth tools for the v1.45 registry (HfTools.ALL + EarthTools.TOOLS) and the offline router (HfRouter.native → EarthTools.route).
 * Pure: unit-tested in EarthTest (routing of Hinglish phrases, no clash with the v1.45 corpora).
 */
object EarthTools {
    private val S = HfTools.Risk.SAFE
    private val H = HfTools.Mode.HEADLESS; private val SC = HfTools.Mode.NEEDS_SCREEN
    private fun s(n: String, d: String, req: Boolean = false) = HfTools.P(n, "string", d, req)
    private fun e(n: String, d: String, vararg v: String) = HfTools.P(n, "enum", d, false, v.toList())

    val TOOLS: List<HfTools.T> = listOf(
        HfTools.T("earth_open", Persona.JARVIS, "🌏 Friday Earth", "Open the 3D Earth map (globe → street, 3D buildings, satellite, terrain, day/night, ISS/quakes/flights/rain layers).",
            listOf(e("view", "where to start", "globe", "me", "india")), S, SC, true, "n:earth_open",
            listOf("jarvis earth", "3d map", "naksha", "map kholo", "earth"), listOf("jarvis earth kholo", "3d map kholo")),
        HfTools.T("earth_search", Persona.JARVIS, "📍 Map pe jagah", "Find a place (city, landmark, shop, station) and fly there on the 3D map with an info card.",
            listOf(s("place", "place name in his words", true), e("style", "optional view", "map", "satellite", "night", "holo")), S, SC, true, "n:earth_search",
            listOf("dikhao", "le chalo", "map pe", "kahan hai", "jagah", "location"), listOf("Taj Mahal pe le chalo", "map pe India Gate dikhao")),
        HfTools.T("earth_route", Persona.JARVIS, "🧭 Rasta", "Route between two places by car, cycle or walking: distance + time (no live traffic) + line on the map; Google Maps hand-off for voice navigation.",
            listOf(s("to", "destination", true), s("from", "start; blank = his current location; 'ghar' = saved home"), e("mode", "travel mode", "car", "bike", "foot")), S, H, false, "n:earth_route",
            listOf("rasta", "raasta", "route", "direction", "kaise jaun", "kitni door"), listOf("ghar se railway station ka rasta", "India Gate kaise jaun")),
        HfTools.T("earth_layer", Persona.JARVIS, "🛰️ Map view / layer", "Switch the map style (map, satellite, night, holo) or a layer on/off (terrain, 3D buildings, rain radar, night lights, day-night, ISS, quakes, flights, weather, lite).",
            listOf(e("name", "style or layer", "map", "satellite", "night", "holo", "terrain", "buildings", "rain", "nightlights", "daynight", "iss", "quakes", "flights", "weather", "lite"), e("state", "on or off", "on", "off")), S, SC, true, "n:earth_layer",
            listOf("satellite", "terrain", "pahad", "baarish radar", "raat wala map", "3d buildings", "holo"), listOf("satellite view on karo", "map pe baarish dikhao"))
    )
    val IDS = TOOLS.map { it.id }.toSet()

    /** Offline router hook (called at the end of HfRouter.native, so every v1.45 intent keeps priority). */
    fun route(t: String): HfRouter.Route? = when (val i = EarthIntent.parse(t)) {
        null -> null
        is EarthIntent.I.Open -> HfRouter.Route("earth_open", via = "v1.47 earth")
        is EarthIntent.I.Globe -> HfRouter.Route("earth_open", mapOf("view" to "globe"), "v1.47 earth")
        is EarthIntent.I.Me -> HfRouter.Route("earth_open", mapOf("view" to "me"), "v1.47 earth")
        is EarthIntent.I.Show -> HfRouter.Route("earth_search", mapOf("place" to i.place), "v1.47 earth")
        is EarthIntent.I.Route -> HfRouter.Route("earth_route", mapOf("to" to i.to, "from" to i.from, "mode" to i.mode) + (if (i.view3d) mapOf("view" to "3d") else emptyMap()), "v1.47 earth")
        is EarthIntent.I.Layer -> HfRouter.Route("earth_layer", mapOf("name" to i.pick.id, "state" to if (i.pick.on) "on" else "off"), "v1.47 earth")
    }
    /** Tool args → a layer pick (AI providers fill name/state). */
    fun pick(a: Map<String, String>, heard: String): EarthLayers.Pick? {
        val n = a["name"].orEmpty().lowercase()
        val on = a["state"]?.lowercase() != "off"
        return when (n) {
            in EarthLayers.STYLES -> EarthLayers.Pick("style", if (on) n else "map")
            in EarthLayers.LAYERS -> EarthLayers.Pick("layer", n, on)
            else -> EarthLayers.parse(heard)
        }
    }
}
