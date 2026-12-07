package com.nishant.jarvis

import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL

/**
 * v1.47 ✨ AI Photo Edit — network half. Only keys he already saved: Gemini = Prefs.apiKey ("gemini_key"),
 * HF = Prefs.hfToken ("hf_token", optional). Groq / OpenRouter have no free image-edit model, so they are not used.
 * Base URLs are vars so tests point them at a local mock server.
 */
object AiEditNet {
    @Volatile var geminiBase = GeminiEditApi.BASE
    @Volatile var hfBase: (GradioEditApi.Space) -> String = { GradioEditApi.base(it) }
    @Volatile var spaces: List<GradioEditApi.Space> = GradioEditApi.SPACES
    @Volatile var sseTimeoutMs = 240_000

    class Res(val code: Int, val body: ByteArray, val type: String) { val text get() = String(body, Charsets.UTF_8) }
    class Out(val jpeg: ByteArray?, val why: String, val stop: Boolean = false, val quota: Boolean = false)

    private fun conn(url: String, method: String, timeout: Int, headers: Map<String, String>): HttpURLConnection =
        (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = method; connectTimeout = 15_000; readTimeout = timeout
            setRequestProperty("User-Agent", "Friday-Android/1.47")
            headers.forEach { (k, v) -> setRequestProperty(k, v) }
        }

    fun send(url: String, method: String = "GET", body: ByteArray? = null, type: String? = null, headers: Map<String, String> = emptyMap(), timeout: Int = 60_000): Res {
        val c = conn(url, method, timeout, headers)
        try {
            if (body != null) { c.doOutput = true; type?.let { c.setRequestProperty("Content-Type", it) }; c.outputStream.use { it.write(body) } }
            val code = c.responseCode
            val bytes = (if (code in 200..299) c.inputStream else c.errorStream)?.use { it.readBytes() } ?: ByteArray(0)
            return Res(code, bytes, c.contentType ?: "")
        } finally { c.disconnect() }
    }

    private fun b64(b: ByteArray) = java.util.Base64.getEncoder().encodeToString(b)
    private fun unb64(s: String) = java.util.Base64.getMimeDecoder().decode(s)

    // ---------------------------------------------------------------- Gemini
    /** Interactions API first (docs' current way), then legacy generateContent models. Stops on key / free-tier errors. */
    fun gemini(jpeg: ByteArray, prompt: String, aspect: String, key: String): Out {
        if (key.isBlank()) return Out(null, "no gemini key")
        val h = mapOf("x-goog-api-key" to key)
        val data = b64(jpeg)
        var why = "gemini failed"
        val tries = GeminiEditApi.INTERACTION_MODELS.map { m -> Triple("$geminiBase/interactions", GeminiEditApi.interactionsBody(m, prompt, data, aspect), true) } +
            GeminiEditApi.LEGACY_MODELS.map { m -> Triple("$geminiBase/models/$m:generateContent", GeminiEditApi.legacyBody(prompt, data, aspect), false) }
        for ((url, body, inter) in tries) {
            val r = try { send(url, "POST", body.toString().toByteArray(Charsets.UTF_8), "application/json; charset=utf-8", h, 120_000) } catch (e: Exception) { why = "network: " + (e.message ?: "").take(60); continue }
            if (r.code !in 200..299) {
                val (w, next) = GeminiEditApi.classify(r.code, r.text)
                why = w
                if (!next) return Out(null, w, stop = true, quota = w.contains("free tier"))
                continue
            }
            val o = try { if (inter) GeminiEditApi.parseInteraction(r.text) else GeminiEditApi.parseLegacy(r.text) } catch (e: Exception) { GeminiEditApi.Out(null, "bad json") }
            if (o.b64 != null) return Out(unb64(o.b64), "ok")
            why = o.why ?: "no image"
            if (why.startsWith("blocked") || why.contains("SAFETY")) return Out(null, why, stop = true)
        }
        return Out(null, why)
    }

    // ---------------------------------------------------------------- Hugging Face Space (gradio HTTP API)
    fun hf(jpeg: ByteArray, prompt: String, token: String): Out {
        val auth = if (token.isNotBlank()) mapOf("Authorization" to "Bearer $token") else emptyMap()
        var why = "hf failed"
        for (sp in spaces) {
            val base = hfBase(sp)
            try {
                val boundary = "----jarvis" + System.nanoTime()
                val mp = ByteArrayOutputStream().apply {
                    write("--$boundary\r\nContent-Disposition: form-data; name=\"files\"; filename=\"photo.jpg\"\r\nContent-Type: image/jpeg\r\n\r\n".toByteArray())
                    write(jpeg); write("\r\n--$boundary--\r\n".toByteArray())
                }.toByteArray()
                val up = send("$base/gradio_api/upload", "POST", mp, "multipart/form-data; boundary=$boundary", auth, 60_000)
                val path = if (up.code in 200..299) GradioEditApi.uploadPath(up.text) else null
                if (path == null) { why = "upload ${up.code}"; continue }
                val call = send("$base/gradio_api/call/infer", "POST", GradioEditApi.callBody(sp.kind, path, prompt).toString().toByteArray(), "application/json", auth, 60_000)
                val id = if (call.code in 200..299) GradioEditApi.eventId(call.text) else null
                if (id == null) { why = "call ${call.code}"; continue }
                val sse = readSse("$base/gradio_api/call/infer/$id", auth)
                val res = GradioEditApi.parseSse(sse)
                if (res.url == null) {
                    why = res.error ?: "no result"
                    if (GradioEditApi.isQuota(why)) return Out(null, why, stop = true, quota = true)
                    continue
                }
                val img = send(res.url, "GET", null, null, auth, 60_000)
                if (img.code in 200..299 && img.body.size > 1000) return Out(img.body, "ok · ${sp.id}")
                why = "download ${img.code}"
            } catch (e: Exception) { why = "network: " + (e.message ?: e.javaClass.simpleName).take(60) }
        }
        return Out(null, why)
    }

    /** Reads the event stream until "complete"/"error" (ZeroGPU queue sends heartbeats meanwhile). */
    private fun readSse(url: String, headers: Map<String, String>): String {
        val c = conn(url, "GET", sseTimeoutMs, headers + mapOf("Accept" to "text/event-stream"))
        val sb = StringBuilder()
        try {
            if (c.responseCode !in 200..299) return "event: error\ndata: {\"error\":\"http ${c.responseCode}\"}"
            c.inputStream.bufferedReader().use { r ->
                var ev = ""
                while (true) {
                    val line = r.readLine() ?: break
                    sb.append(line).append('\n')
                    if (line.startsWith("event:")) ev = line.substringAfter(':').trim()
                    if (line.startsWith("data:") && (ev == "complete" || ev == "error")) break
                }
            }
        } finally { c.disconnect() }
        return sb.toString()
    }
}
