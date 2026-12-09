package com.nishant.jarvis

import org.json.JSONObject

/**
 * v1.15 scene generation ladder: Gemini (his free key, ONE call; flash first, lite models on quota) writes a jarvis-scene-1 JSON
 * from the Hinglish prompt → Scene3D.validateAndRepair. No key / quota out / bad reply → SceneCompose (local, offline).
 * Edits: SceneEdit (local) first; Gemini only for phrasing the local parser does not know.
 */
object SceneGen {
    val SYS: String get() = """You design 3D scenes for a phone app. The user describes a scene (often Hindi/Hinglish). Reply with ONE JSON object only.
Units: cm, y up, ground at y=0, the camera looks from +z towards -z. Keep it to 3-18 objects (max 25).
Format:
{"name":"short title","mood":"day|night|sunset|space|studio",
 "sky":{"type":"day|night|sunset|space|gradient","top":"#hex","bottom":"#hex","stars":false,"fog":0.0-1.0},
 "ground":{"type":"wood|floor|grass|sand|concrete|water|none","color":"#hex","size":600-6000},
 "room":{"walls":true|false,"color":"#hex","w":500,"d":420,"h":280},
 "lights":[{"type":"ambient|hemi|directional|point|spot","color":"#hex","intensity":0.2-3,"pos":[x,y,z],"shadow":true}],   (1-4 lights, only one with shadow)
 "camera":{"move":"orbit|push|fly|top","seconds":8},
 "objects":[{"id":"desk","name":"<catalog name>","pos":[x,y,z],"rotY":deg,"scale":1,"color":"#hex","on":"<id of the object it stands on>","float":false,"spin":false,"text":"for logo/text"}]}
Catalog names (real-world sizes are built in, so scale is usually 1): ${SceneCatalog.KINDS.keys.joinToString(", ")}.
"logo" = glowing arc-reactor emblem with text under it, "text" = glowing 3D letters (A-Z 0-9); put the words in "text".
For desk items give "on":"desk" (the app places them on the top). pos is the BASE CENTRE of the object; things on the floor have y=0.
Floating things (space, logos in the air) use "float":true with a y height. A night room: walls true, a warm point light near the lamp, dim blue hemi.
Something not in the catalog: pick the closest catalog object (a statue -> robot, a mug -> cup, a temple -> house) or a primitive (cube, sphere, cone, cylinder, torus, pyramid) with a colour.
Spread objects so they do not overlap. JSON only, no markdown."""

    val EDIT_SYS = """You edit a 3D scene JSON (format jarvis-scene-1, units cm, y up) for a phone app. You get the current scene, the selected object id (may be none) and the user's command (Hindi/Hinglish).
Apply the command and reply with the COMPLETE updated scene JSON only (same format, keep ids of unchanged objects, at most 25 objects, 1-4 lights)."""

    class Out(val scene: Scene3D.Scene, val report: Scene3D.Report, val route: String)

    private val MODELS: List<String> get() = (listOf(Prefs.model) + Prefs.FALLBACK_MODELS.filter { it.contains("lite") }).distinct()

    /** Blocking. Never throws: falls back to the local composer. */
    fun scene(prompt: String, progress: (String) -> Unit = {}): Out {
        if (Prefs.apiKey.isNotBlank()) try {
            progress("Gemini scene ka naksha bana raha hai…")
            val s = Scene3D.parse(com.nishant.jarvis.os.KarenAi.raw("scenegen", SYS, "Scene: $prompt", MODELS, 6000, 0.6, "low"))
            s.source = "gemini"; s.prompt = prompt
            if (s.objects.size >= 2) { val rep = Scene3D.validateAndRepair(s); return Out(s, rep, "gemini") }
        } catch (e: NetError) { Assistant.addLog("SYS", "Scene AI: ${e.code} ${e.message?.take(60)}") } catch (e: Exception) { Assistant.addLog("SYS", "Scene AI parse: ${e.message?.take(80)}") }
        progress("Offline composer se scene bana raha hoon…")
        val s = SceneCompose.compose(prompt)
        return Out(s, SceneCompose.lastReport ?: Scene3D.Report(), "local")
    }

    /** Gemini edit fallback; null when unavailable or the reply is unusable. */
    fun edit(s: Scene3D.Scene, command: String, selected: String?): Scene3D.Scene? {
        if (Prefs.apiKey.isBlank()) return null
        return try {
            val user = "Selected: ${selected ?: "none"}\nCommand: $command\nScene:\n" + s.json().toString().take(24000)
            val n = Scene3D.parse(com.nishant.jarvis.os.KarenAi.raw("scenegen", EDIT_SYS, user, MODELS, 6000, 0.3, "low")); n.source = "gemini-edit"; n.prompt = s.prompt
            Scene3D.validateAndRepair(n); n
        } catch (_: Exception) { null }
    }

    fun sceneRequest(text: String) = SceneIntent.sceneRequest(text)
    fun isVideoRequest(text: String) = SceneIntent.isVideoRequest(text)
}
