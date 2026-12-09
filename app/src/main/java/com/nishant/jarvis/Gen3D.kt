package com.nishant.jarvis

import org.json.JSONArray
import org.json.JSONObject

/**
 * v1.11 3D quality ladder for TEXT prompts (the AI-photo -> 3D upgrade runs beside it, see Img3D):
 *   1. logo / icon / emoji -> real vector, extruded (Logo3D)
 *   2. a built-in accurate template matches -> instant, offline (Templates3D)
 *   3. Gemini (his key) writes a structured PART SPEC -> validated + auto-repaired -> optional self-critique on a snapshot
 *   4. no key / quota gone -> the free text model writes the same PART SPEC
 *   5. last resort: the old three.js-code path (Model3D.generate)
 */
object Gen3D {
    val SPEC_SYS = """You are a precise 3D product modeler. The user names an object (maybe Hindi/Hinglish). Describe it as a JSON PART LIST that a renderer builds from primitives. Reply with JSON only.
Format:
{"name":"...","category":"one of: ${Spec3D.TYPICAL_CM.keys.joinToString(", ")}, other","units":"cm",
 "materials":{"paint":{"color":"#c8102e","roughness":0.3,"metalness":0.5,"clearcoat":1}, "glass":{"color":"#0d1620","roughness":0.05,"opacity":0.8}, "light":{"color":"#ffffff","emissive":"#ffffff","emissiveIntensity":1.4}},
 "parts":[{"name":"body","label":"Body","shape":"rbox","dims":{"w":..,"h":..,"d":..,"cr":..},"pos":[x,y,z],"rot":[rx,ry,rz],"material":"paint","parent":null}, ...]}
Shapes and dims (all cm, pos = CENTRE of the part, rot in degrees XYZ):
 box {w,h,d}; rbox {w,h,d,cr=corner radius}; cylinder {rt,rb,h} (axis = y; rot [90,0,0] lays it along z); cone {r,h}; sphere {r, sx,sy,sz scale};
 capsule {r,len} (axis y); torus {r=ring radius,t=tube radius,arc=degrees} (ring in the XY plane); lathe {points:[[radius,y],...]} revolved around y (great for cups, bottles, vases, bodies);
 extrude {points:[[x,y],...] outline in the XY plane, d=thickness along z, bevel} (great for side profiles, logos, fins); tube {points:[[x,y,z],...], r}.
Rules: REAL-WORLD sizes in cm (a phone is 15 cm tall, a car 450 cm long, a chair seat is 46 cm high). y is up, the object stands on y=0, front faces +z (vehicles: front faces +x).
8-40 named parts in snake_case; left/right pairs end in _L/_R and mirror across x=0 (vehicles across z=0) - or give one part with "mirror":"x".
Every part must TOUCH its parent (no floating parts, no gaps); parent = the part it is attached to. Use lathe/extrude/torus/capsule/rbox for real shapes, not just boxes.
If the object is one of these built-in templates you may instead reply {"template":"<name>","params":{"color":"#hex"},"name":"..."}: ${Templates3D.NAMES.joinToString(", ")}."""

    val CRITIC_SYS = """You check a 3D model render against what it should be. You get the user's object, the current JSON part list and a PNG render.
If it looks right and recognisable, reply {"ok":true}. Otherwise reply with the COMPLETE corrected part list in the same JSON format (fix wrong proportions, missing key parts, parts in the wrong place, wrong colours). JSON only."""

    class Out(val spec: Spec3D.Spec, val report: Spec3D.Report, val route: String)

    /** Blocking. Never returns null: falls through the ladder; throws only if every route failed. */
    fun spec(prompt: String, progress: (String) -> Unit): Out {
        Templates3D.match(prompt)?.let { m ->
            Templates3D.build(m.template, m.params, prompt.trim().ifBlank { m.template })?.let { s -> return Out(s, Spec3D.validateAndRepair(s, repair = false), "template:" + m.template) } }
        var last: Exception = NetError(0, "failed")
        if (Prefs.apiKey.isNotBlank()) try {
            progress("Gemini parts ka naksha bana raha hai…")
            val s = Spec3D.parse(com.nishant.jarvis.os.KarenAi.raw("gen3d", SPEC_SYS, "Object: $prompt", Gemini.CODE_MODELS, 12000, 0.4, "low")); s.source = "gemini"
            return Out(s, Spec3D.validateAndRepair(s), "gemini")
        } catch (e: NetError) { if (e.code == 401) throw e; last = e } catch (e: Exception) { last = e }
        try {
            progress("Free AI se parts ka naksha bana raha hoon…")
            val body = JSONObject().put("model", "openai").put("max_tokens", 8000).put("messages", JSONArray()
                .put(JSONObject().put("role", "system").put("content", SPEC_SYS)).put(JSONObject().put("role", "user").put("content", "Object: $prompt")))
            for (attempt in 0..1) {
                try {
                    val resp = JSONObject(Net.postJson("https://text.pollinations.ai/openai", body, timeoutMs = 150_000))
                    val s = Spec3D.parse(resp.getJSONArray("choices").getJSONObject(0).getJSONObject("message").optString("content")); s.source = "free-ai"
                    return Out(s, Spec3D.validateAndRepair(s), "free-ai")
                } catch (e: NetError) { last = e; val w = ImageGen.retryAfter(e.message ?: ""); if (w != null && w <= 40 && attempt == 0) { Thread.sleep((w + 1) * 1000L); continue }; break }
            }
        } catch (e: Exception) { last = e }
        throw last
    }

    /** Self-critique on a rendered snapshot (Gemini vision, his key). Returns an improved spec, or null when it is fine / unavailable. */
    fun critique(prompt: String, spec: Spec3D.Spec, png: ByteArray): Spec3D.Spec? {
        val key = Prefs.apiKey; if (key.isBlank()) return null
        val user = JSONObject().put("role", "user").put("parts", JSONArray()
            .put(JSONObject().put("text", "Object: $prompt\nCurrent part list:\n" + spec.json().toString().take(30000)))
            .put(JSONObject().put("inline_data", JSONObject().put("mime_type", "image/png").put("data", android.util.Base64.encodeToString(png, android.util.Base64.NO_WRAP)))))
        for (model in Gemini.CODE_MODELS.distinct()) {
            try {
                val body = JSONObject().put("system_instruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", CRITIC_SYS))))
                    .put("contents", JSONArray().put(user)).put("generationConfig", JSONObject().put("maxOutputTokens", 12000).put("temperature", 0.3))
                val r = JSONObject(Net.postJson("https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent", body, mapOf("x-goog-api-key" to key), timeoutMs = 120_000))
                val parts = r.getJSONArray("candidates").getJSONObject(0).getJSONObject("content").getJSONArray("parts")
                val text = (0 until parts.length()).joinToString("") { parts.getJSONObject(it).optString("text") }
                val raw = Spec3D.extractJson(text) ?: return null
                if (JSONObject(raw).optBoolean("ok", false)) return null
                val s = Spec3D.parse(raw); s.source = "gemini-critique"; Spec3D.validateAndRepair(s); return s
            } catch (e: NetError) { if (e.code == 429 || e.code == 401) return null } catch (_: Exception) { return null }
        }
        return null
    }

    fun isSpec(code: String) = code.trimStart().startsWith("{") && code.contains("\"jarvis-spec-2\"")
    fun isLogo(code: String) = code.trimStart().startsWith("{") && code.contains("\"jarvis-logo-1\"")
}
