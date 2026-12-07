package com.nishant.jarvis

import android.content.Context
import android.content.Intent
import android.net.Uri
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL

/** v1.48 ☁️ Kaggle network half: ntfy.sh → live link (cached 10 min) → gradio upload / infer / SSE / download. NO HF token is sent here. */
object KaggleNet {
    @Volatile var ntfyBase = "https://ntfy.sh"
    @Volatile var sseTimeoutMs = 300_000
    @Volatile var nowMs: () -> Long = { System.currentTimeMillis() }
    @Volatile var retryWaitMs = 3_000L
    private var cache: Pair<KaggleLive, Long>? = null
    @Synchronized fun forget() { cache = null }

    /** Newest ntfy message for [code] (null = nothing / network). */
    fun latest(code: String): KaggleLive? = try {
        val r = AiEditNet.send(KaggleCore.pollUrl(ntfyBase, code), timeout = 15_000)
        if (r.code in 200..299) KaggleCore.parseNtfy(r.text) else null
    } catch (_: Exception) { null }

    /** Live notebook or null. Checks the link answers /gradio_api/info with "/infer" (trycloudflare DNS can lag: 2 retries). */
    @Synchronized fun live(code: String, fresh: Boolean = false): KaggleLive? {
        val now = nowMs()
        cache?.let { (k, at) -> if (!fresh && now - at < 10 * 60_000 && KaggleCore.usable(k, now / 1000)) return k }
        cache = null
        val k = latest(code) ?: return null
        if (!KaggleCore.usable(k, now / 1000)) return null
        for (i in 0..2) {
            val ok = try { val r = AiEditNet.send(k.url + "/gradio_api/info", timeout = 15_000); r.code in 200..299 && r.text.contains("/infer") } catch (_: Exception) { false }
            if (ok) { cache = k to now; return k }
            if (i < 2) try { Thread.sleep(retryWaitMs) } catch (_: InterruptedException) { break }
        }
        return null
    }

    fun status(k: KaggleLive): org.json.JSONObject? = try {
        val call = AiEditNet.send(k.url + "/gradio_api/call/status", "POST", "{\"data\":[]}".toByteArray(), "application/json", emptyMap(), 30_000)
        val id = if (call.code in 200..299) GradioEditApi.eventId(call.text) else null
        id?.let { KaggleCore.parseStatus(sse(k.url + "/gradio_api/call/status/$it", 30_000)) }
    } catch (_: Exception) { null }

    /** One edit on his notebook. Same flow as the HF Space; no Authorization header. */
    fun edit(base: String, jpeg: ByteArray, prompt: String, steps: Int = 28): AiEditNet.Out {
        try {
            val boundary = "----jarvis" + System.nanoTime()
            val mp = ByteArrayOutputStream().apply {
                write("--$boundary\r\nContent-Disposition: form-data; name=\"files\"; filename=\"photo.jpg\"\r\nContent-Type: image/jpeg\r\n\r\n".toByteArray())
                write(jpeg); write("\r\n--$boundary--\r\n".toByteArray())
            }.toByteArray()
            val up = AiEditNet.send("$base/gradio_api/upload", "POST", mp, "multipart/form-data; boundary=$boundary", emptyMap(), 60_000)
            val path = if (up.code in 200..299) GradioEditApi.uploadPath(up.text) else null
            if (path == null) { forget(); return AiEditNet.Out(null, "upload ${up.code}") }
            val call = AiEditNet.send("$base/gradio_api/call/infer", "POST", KaggleCore.callBody(path, prompt, steps).toString().toByteArray(), "application/json", emptyMap(), 60_000)
            val id = if (call.code in 200..299) GradioEditApi.eventId(call.text) else null
            if (id == null) { forget(); return AiEditNet.Out(null, "call ${call.code}") }
            val d = KaggleCore.parseDone(sse("$base/gradio_api/call/infer/$id", sseTimeoutMs))
            val url = KaggleCore.fixUrl(base, d.url, d.path) ?: return AiEditNet.Out(null, d.error ?: "no result")
            val img = AiEditNet.send(url, timeout = 60_000)
            return if (img.code in 200..299 && img.body.size > 1000) AiEditNet.Out(img.body, "ok · kaggle") else AiEditNet.Out(null, "download ${img.code}")
        } catch (e: Exception) { forget(); return AiEditNet.Out(null, "network: " + (e.message ?: e.javaClass.simpleName).take(60)) }
    }

    private fun sse(url: String, timeout: Int): String {
        val c = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000; readTimeout = timeout
            setRequestProperty("User-Agent", "Friday-Android/1.48"); setRequestProperty("Accept", "text/event-stream")
        }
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

/** v1.48 ☁️ Kaggle glue: his code (prefs, default baked), provider plan, the KAGGLE step of AiEdit.run, "Kaggle kholo". */
object KaggleEdit {
    /** Unit tests of other features run AiEdit.run offline-free; Kaggle stays out of them unless a test turns it on. */
    @Volatile var allowInTests = false
    private fun sp(ctx: Context) = ctx.getSharedPreferences("jarvis_kaggle", Context.MODE_PRIVATE)
    fun code(ctx: Context): String = KaggleCore.normalize(sp(ctx).getString("code", null)) ?: KaggleCore.DEFAULT_CODE
    fun setCode(ctx: Context, raw: String): Boolean {
        val c = KaggleCore.normalize(raw) ?: return false
        sp(ctx).edit().putString("code", c).apply(); KaggleNet.forget(); return true
    }
    fun on(ctx: Context) = sp(ctx).getBoolean("on", true)
    fun setOn(ctx: Context, v: Boolean) { sp(ctx).edit().putBoolean("on", v).apply() }
    private fun active(ctx: Context) = on(ctx) && (!AiEdit.syncForTests || allowInTests)

    fun plan(ctx: Context, base: List<AiProv>, online: Boolean, forced: AiProv?): List<AiProv> =
        KaggleCore.plan(base, online, active(ctx) || forced == AiProv.KAGGLE, forced)

    /** The KAGGLE step: live link → edit. why "" = silently skipped (auto mode, notebook off). */
    fun edit(ctx: Context, jpeg: ByteArray, prompt: String, forced: Boolean): AiEditNet.Out {
        val k = KaggleNet.live(code(ctx), fresh = forced) ?: return AiEditNet.Out(null, if (forced) KaggleSay.OFF_FORCED else "")
        val o = KaggleNet.edit(k.url, jpeg, prompt)
        return if (o.jpeg != null) o else AiEditNet.Out(null, KaggleSay.FAILED + " (${o.why}), free HF se try kiya.")
    }

    fun openNotebooks(ctx: Context) = try { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(KaggleCore.NOTEBOOKS_URL)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (_: Throwable) {}
}
