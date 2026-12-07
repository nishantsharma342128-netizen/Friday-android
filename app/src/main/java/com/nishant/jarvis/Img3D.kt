package com.nishant.jarvis

import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * v1.11: image -> textured 3D on free public Hugging Face Spaces, with automatic fallback across several.
 * Talks the Gradio queue protocol directly (config -> upload -> queue/join -> SSE), filling every input from the
 * Space's own config (defaults, state slots), so a Space that adds a slider or a state does not break us.
 * ZeroGPU quota is per user (or per IP when anonymous) across ALL these Spaces, so a quota answer stops the ladder.
 */
object Img3D {
    class QuotaError(msg: String, val waitSec: Long) : Exception(msg)
    class SkipError(msg: String) : Exception(msg)

    /** One step of a recipe: Space endpoint + which inputs get the photo / the previous step's output. */
    class Step(val api: String, val image: String? = null, val set: Map<String, Any?> = emptyMap(), val optional: Boolean = false)
    class Provider(val name: String, val base: String, val steps: List<Step>, val needsToken: Boolean = false, val textured: Boolean = true)

    /** Ordered best-first. "IMG" = the uploaded photo, "PREV" = the previous step's first file output, "MESH" = previous mesh. */
    val LADDER = listOf(
        Provider("TRELLIS.2", "https://microsoft-trellis-2.hf.space", listOf(Step("start_session", optional = true), Step("preprocess_image", "IMG"), Step("image_to_3d", "PREV"), Step("extract_glb", set = mapOf("Texture Size" to 1024, "Decimation Target" to 200000)))),
        Provider("TRELLIS", "https://trellis-community-trellis.hf.space", listOf(Step("start_session", optional = true), Step("preprocess_image", "IMG"), Step("generate_and_extract_glb", "PREV"))),
        Provider("Hunyuan3D-2", "https://tencent-hunyuan3d-2.hf.space", listOf(Step("generation_all", "IMG"))),
        Provider("TripoSG", "https://vast-ai-triposg.hf.space", listOf(Step("start_session", optional = true), Step("run_segmentation", "IMG"), Step("image_to_3d", "PREV"), Step("run_texture", "IMG", set = mapOf("Generated GLB" to "MESH"), optional = true))),
        Provider("Hunyuan3D-2.1", "https://tencent-hunyuan3d-2-1.hf.space", listOf(Step("generation_all", "IMG")), needsToken = true),
        Provider("InstantMesh", "https://tencentarc-instantmesh.hf.space", listOf(Step("preprocess", "IMG"), Step("generate_mvs", "PREV"), Step("make3d"))),
        Provider("Stable Fast 3D", "https://stabilityai-stable-fast-3d.hf.space", listOf(Step("run_button", "IMG"))))

    private val stateFile get() = File(Assistant.app.filesDir, "img3d_state.json")

    /** Seconds until the free GPU quota is back (0 = try now). */
    fun quotaWait(now: Long = System.currentTimeMillis()): Long = try {
        val j = JSONObject(stateFile.readText()); val until = j.optLong("quota_until", 0); val tok = j.optBoolean("with_token", false)
        if (tok != Prefs.hfToken.isNotBlank()) 0 else maxOf(0, (until - now) / 1000)
    } catch (_: Exception) { 0 }
    private fun rememberQuota(waitSec: Long) = try { stateFile.writeText(JSONObject().put("quota_until", System.currentTimeMillis() + waitSec * 1000).put("with_token", Prefs.hfToken.isNotBlank()).toString()) } catch (_: Exception) {}

    /** "Try again in 9:45:12" -> seconds. */
    fun parseWait(msg: String): Long {
        Regex("(?i)try again in (\\d+):(\\d{2}):(\\d{2})").find(msg)?.let { val (h, m, s) = it.destructured; return h.toLong() * 3600 + m.toLong() * 60 + s.toLong() }
        Regex("(?i)try again in (\\d+):(\\d{2})").find(msg)?.let { val (m, s) = it.destructured; return m.toLong() * 60 + s.toLong() }
        Regex("(?i)retry in (\\d+)\\s*s").find(msg)?.let { return it.groupValues[1].toLong() }
        return 3600
    }

    /** Classifies a Space's error text: quota (stop the ladder), skip (try the next Space), or other. */
    fun classify(msg: String): Exception = when {
        msg.contains("exceeded your", true) && msg.contains("quota", true) || msg.contains("ZeroGPU quota", true) -> QuotaError(msg.take(200), parseWait(msg))
        msg.contains("GPU duration", true) && msg.contains("larger than the maximum", true) -> SkipError("needs a longer GPU slot than free users get")
        else -> SkipError(msg.take(160).ifBlank { "failed" })
    }

    /** Hinglish progress line for a queue/progress SSE message (null = nothing worth showing). */
    fun progressText(space: String, m: JSONObject): String? = when (m.optString("msg")) {
        "estimation" -> { val rank = m.optInt("rank", -1); val eta = m.optDouble("rank_eta", -1.0)
            if (rank >= 0) "3D model ban raha hai… $space queue mein ${ordinal(rank + 1)}" + (if (eta > 0) " (~${eta.toInt()}s)" else "") else null }
        "process_starts" -> "3D model ban raha hai… $space pe GPU mil gaya"
        "progress" -> m.optJSONArray("progress_data")?.optJSONObject(0)?.let { p -> val i = p.optInt("index", -1); val n = p.optInt("length", -1)
            if (i >= 0 && n > 0) "3D model ban raha hai… ${(100 * i / n)}%" else p.optString("desc").takeIf { it.isNotBlank() }?.let { "3D: $it" } }
        else -> null
    }
    fun ordinal(n: Int) = n.toString() + when { n % 100 in 11..13 -> "th"; n % 10 == 1 -> "st"; n % 10 == 2 -> "nd"; n % 10 == 3 -> "rd"; else -> "th" }

    // ------------------------------------------------------------------ Gradio client
    class Space(val base: String) {
        val session = java.util.UUID.randomUUID().toString().replace("-", "").take(11)
        private lateinit var cfg: JSONObject
        private val comps = HashMap<Int, JSONObject>()

        private fun conn(url: String, method: String = "GET", timeoutMs: Int = 60_000) = (java.net.URL(url).openConnection() as java.net.HttpURLConnection).apply {
            requestMethod = method; connectTimeout = 20_000; readTimeout = timeoutMs; setRequestProperty("User-Agent", "Friday-Android/1.11")
            if (Prefs.hfToken.isNotBlank()) setRequestProperty("Authorization", "Bearer " + Prefs.hfToken) }
        private fun read(c: java.net.HttpURLConnection): String { val code = c.responseCode
            val s = (if (code in 200..299) c.inputStream else c.errorStream)?.bufferedReader()?.use { it.readText() } ?: ""
            if (code !in 200..299) throw if (s.contains("quota", true)) classify(s) else SkipError("HTTP $code ${s.take(120)}")
            return s }

        fun load() { cfg = JSONObject(read(conn("$base/config", timeoutMs = 30_000)))
            val a = cfg.getJSONArray("components"); for (i in 0 until a.length()) a.getJSONObject(i).let { comps[it.getInt("id")] = it } }
        private val prefix get() = if (cfg.optString("api_prefix").isNotBlank()) cfg.optString("api_prefix").trimEnd('/') else "/gradio_api"

        fun upload(f: File, mime: String = "image/jpeg"): JSONObject {
            val boundary = "----jarvis" + System.currentTimeMillis()
            val c = conn("$base$prefix/upload", "POST"); c.doOutput = true
            c.setRequestProperty("Content-Type", "multipart/form-data; boundary=$boundary")
            c.outputStream.use { o -> o.write("--$boundary\r\nContent-Disposition: form-data; name=\"files\"; filename=\"${f.name}\"\r\nContent-Type: $mime\r\n\r\n".toByteArray()); f.inputStream().use { it.copyTo(o) }; o.write("\r\n--$boundary--\r\n".toByteArray()) }
            val path = JSONArray(read(c)).getString(0)
            return JSONObject().put("path", path).put("meta", JSONObject().put("_type", "gradio.FileData")).put("orig_name", f.name).put("mime_type", mime)
        }

        /** Builds the full input list for [api] from the config: defaults everywhere, null for state, our values where named. */
        fun inputs(api: String, image: Any?, set: Map<String, Any?>, prev: Map<String, Any?>): Pair<Int, JSONArray> {
            val deps = cfg.getJSONArray("dependencies")
            for (i in 0 until deps.length()) { val d = deps.getJSONObject(i)
                if (d.optString("api_name") != api) continue
                val ids = d.getJSONArray("inputs"); val data = JSONArray(); var imageUsed = false
                for (k in 0 until ids.length()) { val c = comps[ids.getInt(k)]; val type = c?.optString("type") ?: ""; val props = c?.optJSONObject("props")
                    val label = props?.optString("label").orEmpty()
                    val v: Any? = when {
                        set.containsKey(label) -> set[label].let { if (it is String && prev.containsKey(it)) prev[it] else it }
                        type == "state" -> JSONObject.NULL
                        type == "image" && !imageUsed && image != null -> { imageUsed = true; image }
                        else -> props?.opt("value") ?: JSONObject.NULL }
                    data.put(v ?: JSONObject.NULL) }
                return (if (d.has("id")) d.getInt("id") else i) to data }
            throw SkipError("space changed: no $api")
        }

        /** Joins the queue and follows the SSE stream; returns output data. */
        fun call(api: String, image: Any?, set: Map<String, Any?>, prev: Map<String, Any?>, timeoutMs: Int, onMsg: (JSONObject) -> Unit): JSONArray {
            val (fn, data) = inputs(api, image, set, prev)
            val j = conn("$base$prefix/queue/join", "POST"); j.doOutput = true; j.setRequestProperty("Content-Type", "application/json")
            val body = JSONObject().put("data", data).put("fn_index", fn).put("session_hash", session).put("event_data", JSONObject.NULL).put("trigger_id", JSONObject.NULL)
            j.outputStream.use { it.write(body.toString().toByteArray()) }
            val eventId = JSONObject(read(j)).optString("event_id")
            val s = conn("$base$prefix/queue/data?session_hash=$session", timeoutMs = timeoutMs); s.setRequestProperty("Accept", "text/event-stream")
            if (s.responseCode !in 200..299) throw SkipError("queue stream ${s.responseCode}")
            s.inputStream.bufferedReader().use { r ->
                while (true) { val line = r.readLine() ?: break
                    if (!line.startsWith("data:")) continue
                    val m = try { JSONObject(line.substring(5).trim()) } catch (_: Exception) { continue }
                    if (eventId.isNotBlank() && m.has("event_id") && m.optString("event_id") != eventId) continue
                    onMsg(m)
                    if (m.optString("msg") != "process_completed") continue
                    if (!m.optBoolean("success", false)) throw classify(m.optJSONObject("output")?.optString("error").orEmpty() + " " + m.optString("title"))
                    return m.getJSONObject("output").getJSONArray("data")
                } }
            throw SkipError("stream ended")
        }

        fun download(fileData: JSONObject): ByteArray {
            val url = fileData.optString("url").ifBlank { "$base$prefix/file=" + fileData.getString("path") }
            val c = conn(url, timeoutMs = 120_000); if (c.responseCode !in 200..299) throw SkipError("download ${c.responseCode}")
            return c.inputStream.use { it.readBytes() }
        }
    }

    /** Every FileData-like object in a Gradio output (nested "value" wrappers included), in order. */
    fun files(out: Any?): List<JSONObject> { val res = ArrayList<JSONObject>()
        fun walk(x: Any?) { when (x) {
            is JSONArray -> for (i in 0 until x.length()) walk(x.opt(i))
            is JSONObject -> if (x.has("path") || x.has("url")) res.add(x) else { x.opt("value")?.let { walk(it) }; x.opt("data")?.let { walk(it) } } } }
        walk(out); return res }
    fun isMesh(f: JSONObject) = (f.optString("path") + " " + f.optString("url") + " " + f.optString("orig_name")).lowercase().let { it.contains(".glb") }

    class Result(val glb: ByteArray, val provider: String, val seconds: Long, val tried: List<String>)

    /** Blocking: photo -> GLB, trying each Space in turn. Throws QuotaError when the free GPU quota is used up. */
    fun make(image: File, progress: (String) -> Unit): Result {
        val wait = quotaWait()
        if (wait > 0) throw QuotaError("free GPU quota used up", wait)
        val tried = ArrayList<String>(); val t0 = System.currentTimeMillis()
        for (p in LADDER) {
            if (p.needsToken && Prefs.hfToken.isBlank()) continue
            try {
                progress("3D model ban raha hai… ${p.name} se jud raha hoon")
                val sp = Space(p.base); sp.load()
                val img = sp.upload(image)
                val prev = HashMap<String, Any?>(); var last: JSONArray? = null
                for (st in p.steps) {
                    val input: Any? = when (st.image) { "IMG" -> img; "PREV" -> files(last).firstOrNull() ?: img; else -> null }
                    try {
                        last = sp.call(st.api, input, st.set, prev, 300_000) { m -> progressText(p.name, m)?.let(progress) }
                        files(last).firstOrNull { isMesh(it) }?.let { prev["MESH"] = it }
                    } catch (e: QuotaError) { throw e } catch (e: Exception) { if (!st.optional) throw e }
                }
                val mesh = (prev["MESH"] as? JSONObject) ?: files(last).firstOrNull { isMesh(it) } ?: throw SkipError("no .glb in the answer")
                progress("3D model download ho raha hai…")
                val bytes = sp.download(mesh)
                if (bytes.size < 1000 || String(bytes, 0, 4) != "glTF") throw SkipError("not a GLB")
                tried.add("${p.name}: ok")
                return Result(bytes, p.name, (System.currentTimeMillis() - t0) / 1000, tried)
            } catch (e: QuotaError) {
                tried.add("${p.name}: quota"); rememberQuota(e.waitSec); throw QuotaError(e.message ?: "quota", e.waitSec)
            } catch (e: Exception) { tried.add("${p.name}: ${e.message?.take(60)}"); Assistant.addLog("SYS", "3D ${p.name}: ${e.message?.take(120)}") }
        }
        throw SkipError("sab free 3D servers busy/down: " + tried.joinToString("; "))
    }

    /** Hinglish line for a quota wait. */
    fun quotaLine(waitSec: Long): String { val h = waitSec / 3600; val m = (waitSec % 3600) / 60
        val t = if (h > 0) "$h ghante ${m} min" else "$m min"
        return "Free AI-3D ki aaj ki GPU limit khatam ($t baad wapas). " + (if (Prefs.hfToken.isBlank()) "Settings mein free Hugging Face token daaloge toh roz zyada banenge. " else "") + "Tab tak built-in accurate model bana raha hoon." }
}
