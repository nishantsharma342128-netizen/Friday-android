package com.nishant.jarvis

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * v1.46 J2 vision router: camera / photo questions go to whichever vision model he has a key for —
 *   Gemini (his Gemini key, the same free-model walk) → Groq vision (Llama 4 Scout, the model Groq's vision docs list) → OpenRouter free vision model
 *   (picked live from /models: image input + ":free" id) — and offline ML Kit labels + text when none answers.
 * Request formats are tested against local mock servers in V146J2VisionTest (AiBrainRuntime.baseOverride points providers at them).
 */
object J2Vision {
    const val GROQ_MODEL = "meta-llama/llama-4-scout-17b-16e-instruct"
    const val GROQ_MODEL_2 = "meta-llama/llama-4-maverick-17b-128e-instruct"
    const val OR_FALLBACK = "google/gemma-4-31b-it:free"
    data class Key(val prov: String, val key: String, val base: String)
    data class Ans(val text: String, val by: String)
    class Fail(val code: Int, msg: String) : Exception(msg)

    @Volatile var orModelCache: Pair<Long, String>? = null
    /** Tests: fixed keys. */
    @Volatile var keysOverride: List<Key>? = null

    fun b64(jpg: ByteArray): String = java.util.Base64.getEncoder().encodeToString(jpg)

    // ------------------------------------------------------------------ wire formats (pure)
    fun geminiBody(prompt: String, jpgB64: String, sys: String?, maxTokens: Int): JSONObject = JSONObject().apply {
        if (!sys.isNullOrBlank()) put("system_instruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", sys))))
        put("contents", JSONArray().put(JSONObject().put("role", "user").put("parts", JSONArray()
            .put(JSONObject().put("inline_data", JSONObject().put("mime_type", "image/jpeg").put("data", jpgB64)))
            .put(JSONObject().put("text", prompt)))))
        put("generationConfig", JSONObject().put("maxOutputTokens", maxTokens).put("temperature", 0.4))
    }
    /** OpenAI-style vision message (Groq + OpenRouter): content = [text, image_url data URI]. */
    fun openAiBody(model: String, prompt: String, jpgB64: String, sys: String?, maxTokens: Int): JSONObject {
        val msgs = JSONArray()
        if (!sys.isNullOrBlank()) msgs.put(JSONObject().put("role", "system").put("content", sys))
        msgs.put(JSONObject().put("role", "user").put("content", JSONArray()
            .put(JSONObject().put("type", "text").put("text", prompt))
            .put(JSONObject().put("type", "image_url").put("image_url", JSONObject().put("url", "data:image/jpeg;base64,$jpgB64")))))
        return JSONObject().put("model", model).put("messages", msgs).put("max_tokens", maxTokens).put("temperature", 0.4)
    }
    fun geminiText(body: String): String? = try {
        val parts = JSONObject(body).getJSONArray("candidates").getJSONObject(0).getJSONObject("content").getJSONArray("parts")
        (0 until parts.length()).joinToString("") { parts.getJSONObject(it).optString("text") }.trim().ifBlank { null }
    } catch (_: Exception) { null }
    fun openAiText(body: String): String? = try {
        val m = JSONObject(body).getJSONArray("choices").getJSONObject(0).getJSONObject("message")
        val c = m.opt("content")
        (if (c is JSONArray) (0 until c.length()).joinToString("") { c.getJSONObject(it).optString("text") } else m.optString("content")).trim().ifBlank { null }
    } catch (_: Exception) { null }
    /** OpenRouter /models → a free model that takes images (prefers bigger instruct/VL models). */
    fun pickOpenRouter(modelsJson: String): String? = try {
        val d = JSONObject(modelsJson).getJSONArray("data")
        val ok = (0 until d.length()).map { d.getJSONObject(it) }.filter { o ->
            val id = o.optString("id"); val mods = o.optJSONObject("architecture")?.optJSONArray("input_modalities")
            val img = mods != null && (0 until mods.length()).any { mods.optString(it) == "image" }
            val free = id.endsWith(":free") || (o.optJSONObject("pricing")?.optString("prompt") == "0" && o.optJSONObject("pricing")?.optString("completion") == "0")
            img && free && !Regex("(?i)safety|guard|moderation").containsMatchIn(id)
        }.map { it.optString("id") }
        ok.sortedByDescending { id -> (if (Regex("(?i)gemma|qwen.*vl|llama.*(?:vision|4)|-vl|pixtral|mistral").containsMatchIn(id)) 10 else 0) + (Regex("(\\d{2,3})b").find(id)?.groupValues?.get(1)?.toIntOrNull()?.coerceAtMost(90) ?: 0) / 10 }.firstOrNull()
    } catch (_: Exception) { null }

    // ------------------------------------------------------------------ keys
    fun keys(ctx: Context?): List<Key> {
        keysOverride?.let { return it }
        val out = ArrayList<Key>()
        val gem = (try { Prefs.apiKey } catch (_: Throwable) { "" }).ifBlank { try { if (ctx != null) AiKeys.get(ctx, "gemini") else "" } catch (_: Throwable) { "" } }
        if (gem.isNotBlank()) out.add(Key("gemini", gem, AiBrainRuntime.baseOverride["gemini"] ?: FreeAi.GEMINI.baseUrl))
        if (ctx != null) for (p in listOf(FreeAi.GROQ, FreeAi.OPENROUTER)) {
            val k = try { AiKeys.get(ctx, p.id) } catch (_: Throwable) { "" }
            if (k.isNotBlank()) out.add(Key(p.id, k, AiBrainRuntime.baseOverride[p.id] ?: p.baseUrl))
        }
        return out
    }
    fun hasKey(ctx: Context?): Boolean = keys(ctx).isNotEmpty()

    private fun geminiModels(): List<String> = try { EdithGen.models("auto").take(4) } catch (_: Throwable) { FreeAi.GEMINI.fallbackModels.take(4) }

    /** Blocking. Walks every provider he has a key for; throws [Fail] (last code) when none answered. */
    fun ask(ctx: Context?, prompt: String, jpg: ByteArray, sys: String? = null, maxTokens: Int = 600, http: FreeAi.Http = AiBrainRuntime.http, only: String? = null): Ans {
        val ks = keys(ctx).filter { only == null || it.prov == only }
        if (ks.isEmpty()) throw Fail(0, "no vision key")
        val b = b64(jpg); var last = Fail(0, "failed")
        for (k in ks) {
            when (k.prov) {
                "gemini" -> for (m in geminiModels()) {
                    val r = http.post("${k.base}/models/$m:generateContent", FreeAi.headersFor(FreeAi.GEMINI, k.key), geminiBody(prompt, b, sys, maxTokens).toString(), 60_000)
                    if (r.code in 200..299) geminiText(r.body)?.let { return Ans(it, "Gemini") }
                    last = Fail(r.code, r.body.take(120)); if (r.code == 401 || r.code == 403 || r.code == 400) break
                }
                "groq" -> for (m in listOf(GROQ_MODEL, GROQ_MODEL_2)) {
                    val r = http.post("${k.base}/chat/completions", FreeAi.headersFor(FreeAi.GROQ, k.key), openAiBody(m, prompt, b, sys, maxTokens).toString(), 60_000)
                    if (r.code in 200..299) openAiText(r.body)?.let { return Ans(it, "Groq vision") }
                    last = Fail(r.code, r.body.take(120)); if (r.code == 401 || r.code == 403) break
                }
                "openrouter" -> {
                    val now = System.currentTimeMillis()
                    val model = orModelCache?.takeIf { now - it.first < 6 * 3600_000L }?.second ?: run {
                        val r = try { http.get("${k.base}/models", mapOf("Authorization" to "Bearer ${k.key}"), 20_000) } catch (_: Throwable) { null }
                        (r?.takeIf { it.code in 200..299 }?.let { pickOpenRouter(it.body) } ?: OR_FALLBACK).also { orModelCache = now to it }
                    }
                    val r = http.post("${k.base}/chat/completions", FreeAi.headersFor(FreeAi.OPENROUTER, k.key), openAiBody(model, prompt, b, sys, maxTokens).toString(), 60_000)
                    if (r.code in 200..299) openAiText(r.body)?.let { return Ans(it, "OpenRouter ($model)") }
                    last = Fail(r.code, r.body.take(120)); if (r.code == 404 || r.code == 400) orModelCache = null
                }
            }
        }
        throw last
    }
}
