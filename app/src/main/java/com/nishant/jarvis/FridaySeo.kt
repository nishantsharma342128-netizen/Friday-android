package com.nishant.jarvis

import org.json.JSONArray
import org.json.JSONObject

/** Optional Gemini assist using the user's existing in-app key, never logged or stored in draft history. */
object FridaySeo {
    fun enhance(d: FridayDraft, key: String = Prefs.apiKey): FridayDraft {
        require(key.isNotBlank()) { "Add your optional Gemini key in Friday Settings first, or keep the free offline draft." }
        val source = if (d.sourceTime == 0L) "manual topic; NO trend evidence" else
            "YouTube public search suggestion seen ${FridayCore.date(d.sourceTime)} IST; search demand clue, NOT verified trending"
        val prompt = """You are writing an editable short-form video metadata draft, not publishing anything.
Destination: ${d.destination.display}. Topic: ${d.topic}. Evidence: $source.
India coding/tech audience, Hinglish. Keep every specific technical claim accurate or frame it as a proposed demonstration.
Do not invent analytics, view counts, popularity, trending status, events or benchmark data.
Return a JSON object ONLY with string keys title, description, tags, caption, hook.
Title <=90 chars; description concise and practical with 2-3 relevant hashtags; tags comma-separated;
caption for Instagram includes 3-5 relevant hashtags; hook is first-frame idea,
${if (d.destination == FridayDestination.YOUTUBE_FACE) "face to camera" else "faceless screen recording"}.
Current editable draft for improvement: ${d.toJson()}""".trimIndent()
        val body = JSONObject().put("contents", JSONArray().put(JSONObject().put("role", "user")
            .put("parts", JSONArray().put(JSONObject().put("text", prompt)))))
            .put("generationConfig", JSONObject().put("temperature", 0.55)
                .put("responseMimeType", "application/json"))
        val models = listOf(Prefs.model, "gemini-flash-lite-latest", "gemini-3.1-flash-lite").distinct()
        var failure: Exception? = null
        for (model in models) {
            try {
                val url = "https://generativelanguage.googleapis.com/v1beta/models/${Net.enc(model)}:generateContent"
                val response = Net.postJson(url, body, headers = mapOf("x-goog-api-key" to key), timeoutMs = 18000)
                val text = JSONObject(response).getJSONArray("candidates").getJSONObject(0)
                    .getJSONObject("content").getJSONArray("parts").getJSONObject(0).getString("text")
                val clean = text.trim().removePrefix("```json").removePrefix("```").removeSuffix("```").trim()
                val j = JSONObject(clean)
                fun revised(k: String, old: String): String = j.optString(k).trim().ifBlank { old }.take(2500)
                return d.copy(title = revised("title", d.title).take(100),
                    description = revised("description", d.description), tags = revised("tags", d.tags),
                    caption = revised("caption", d.caption), hook = revised("hook", d.hook))
            } catch (e: Exception) { failure = e }
        }
        throw IllegalStateException("AI suggestions aren't available now. Your saved offline draft is unchanged.", failure)
    }
}
