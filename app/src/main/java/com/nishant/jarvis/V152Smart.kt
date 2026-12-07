package com.nishant.jarvis

import android.content.Context
import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject

/**
 * v1.52 🧠 Smart Edit on the phone: video type from 5 frames + his face samples, then the director plan — one Gemini text
 * call on the timed transcript (his own key, strict JSON, validated, one retry), else the on-device rules. Never fails
 * the edit: any error → rules with the reason in the report.
 */
object V152Smart {
    fun ensure(app: Context, j: AutoEditJob, src: Uri, status: (String) -> Unit) {
        val o = j.pro
        if (!o.smartEdit) return
        // 1) video type
        if (o.videoType == null) {
            val r = try {
                val frames = (1..5).mapNotNull { k -> AutoEditEngine.frameAt(app, src, j.durationMs * k / 6, 240) }
                val feats = frames.map { b -> val px = IntArray(b.width * b.height).also { b.getPixels(it, 0, b.width, 0, 0, b.width, b.height) }; VideoType.features(px, b.width, b.height) }
                val mid = frames.getOrNull(frames.size / 2)
                val roi = mid?.let { b -> val px = IntArray(b.width * b.height).also { b.getPixels(it, 0, b.width, 0, 0, b.width, b.height) }; VideoType.roi(px, b.width, b.height) }
                val ft = FacingTrack.decode(j.facing)
                val faceFrac = if (j.face == null) 0f else ft?.samples?.takeIf { it.isNotEmpty() }?.let { s -> s.count { it.facing }.toFloat() / s.size }?.coerceAtLeast(0.5f) ?: 1f
                VideoType.classify(faceFrac, feats, frames.firstOrNull()?.width ?: 9, frames.firstOrNull()?.height ?: 16, roi)
            } catch (e: Throwable) { VideoType.Result(VideoType.Kind.TALKING, false, 1f, null, "type check failed (${e.javaClass.simpleName}), talking-head") }
            j.pro = j.pro.copy(videoType = r.kind.id, videoRoi = VideoType.roiString(r.roi), videoWhy = r.why)
        }
        // 2) the director plan
        if (j.pro.directorPlan != null) return
        val words = j.plan?.words ?: emptyList()
        if (words.isEmpty()) return
        var why = when { Prefs.apiKey.isBlank() -> "Gemini key nahi"; j.captionSource != "Gemini" -> "offline captions"; else -> "" }
        var plan: Director.Plan? = null
        if (why.isEmpty()) {
            status("🧠 Smart Edit: video samajh rahi hoon (Gemini)…")
            for (attempt in 0..1) {
                try {
                    val raw = call(Director.userPrompt(words))
                    plan = Director.parse(raw, j.durationMs, words)
                    if (plan != null) break
                    why = "Gemini plan invalid JSON"
                } catch (e: NetError) { why = if (e.code == 429) "Gemini quota khatam" else "Gemini ${e.code}"; if (e.code == 429 || e.code == -1) break }
                catch (e: Exception) { why = "Gemini ${e.javaClass.simpleName}" }
            }
        }
        val p = plan ?: Director.rules(words, why.ifBlank { "fallback" })
        j.pro = j.pro.copy(directorPlan = Director.toJson(p))
    }

    private fun call(user: String): String {
        var last: Exception? = null
        for (model in LinkedHashSet(FridayAi.MODELS).take(3)) {
            try {
                val gen = JSONObject().put("temperature", 0.2).put("maxOutputTokens", 3000).put("responseMimeType", "application/json")
                if (model.startsWith("gemini-3")) gen.put("thinkingConfig", JSONObject().put("thinkingLevel", "low"))
                val body = JSONObject()
                    .put("system_instruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", Director.SYS))))
                    .put("contents", JSONArray().put(JSONObject().put("role", "user").put("parts", JSONArray().put(JSONObject().put("text", user)))))
                    .put("generationConfig", gen)
                val resp = Net.postJson("https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent", body, mapOf("x-goog-api-key" to Prefs.apiKey), 45_000)
                val txt = ProEngine.textOf(resp)
                if (txt.isNotBlank()) return txt
            } catch (e: NetError) { last = e; if (e.code == 429 || e.code == -1 || e.code == 400 || e.code == 403) throw e }
            catch (e: Exception) { last = e }
        }
        throw last ?: IllegalStateException("empty")
    }
}
