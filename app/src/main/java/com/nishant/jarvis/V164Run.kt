package com.nishant.jarvis

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * v1.64 "🎬 Smart Edit (pro)" preparation on the phone, BEFORE the render (his "30–40 min chalega, quality pehle"):
 *  1. "Video samajh raha hu…": his video → Gemini Files API (HIS key, nowhere else) + transcript with word timings → plan JSON
 *     ([V164Smart.prompt], assets/edit/smart_director.txt) → [V164Smart.validate].
 *  2. "B-roll chun raha hu…": per slot 4–5 Pixabay candidates (HIS key) → ONE Gemini call looks at all thumbnails and picks per slot,
 *     or rejects → that slot becomes a 3D title / code window ([V164Smart.Pick.fallbackFor]); never a mismatched clip.
 *  3. "B-roll download…": every chosen clip is downloaded now (generous timeouts, 4 tries, cached on the phone by clip) — the render
 *     never waits on the internet.
 *  4. "3D text ke liye mask…": person masks for the 3D-title windows ([V164Seg]).
 * Gemini down / quota / no key → the v1.63 planner runs (clear message in the status + report).
 */
object V164Run {
    const val TEMPLATE = "edit/smart_director.txt"
    @Volatile var lastNote: String = ""

    fun isOn(o: ProOptions) = o.smartPro

    fun ensure(app: Context, j: AutoEditJob, src: Uri, status: (Float, String) -> Unit) {
        if (!j.pro.smartPro) return
        val have = V164Smart.fromJson(j.pro.smartPlan)
        if (have != null && have.moms.filter { it.kind == V164Smart.BROLL }.all { File(it.clip).exists() }) { lastNote = "Smart plan pehle se: ${have.summary()}"; return }
        val key = Prefs.apiKey.trim()
        val words = j.plan?.words ?: emptyList()
        if (key.isBlank()) { fallback(j, "Gemini key nahi (AI Brain mein daalo)"); return }
        // 1) the director watches the video
        status(0.13f, "🎬 1/4 Video samajh raha hu… (Gemini poori video dekh raha hai)")
        var plan: V164Smart.Plan? = null
        var why = ""
        try {
            val f = File(j.source)
            status(0.14f, "🎬 1/4 Video Gemini pe ja rahi hai (${f.length() / 1_000_000} MB)…")
            val uri = StyleRef.upload(StyleRef.BASE, key, "video/mp4", f.length()) { FileInputStream(f) }
            val template = app.assets.open(TEMPLATE).use { it.readBytes().toString(Charsets.UTF_8) }
            val prompt = V164Smart.prompt(template, j.durationMs, words)
            status(0.16f, "🎬 1/4 Video samajh raha hu… kahan kya lagana hai soch raha hu")
            for (model in LinkedHashSet(FridayAi.MODELS).take(4)) {
                try {
                    val raw = gemini(key, model, JSONArray()
                        .put(JSONObject().put("file_data", JSONObject().put("mime_type", "video/mp4").put("file_uri", uri)))
                        .put(JSONObject().put("text", prompt)), 12000, 300_000)
                    val p0 = V164Smart.parse(raw, j.durationMs)
                    if (p0 != null) { plan = V164Smart.validate(p0.copy(source = "gemini $model"), j.durationMs, words.firstOrNull()?.s ?: 0L); break }
                    why = "Gemini plan JSON galat"
                } catch (e: NetError) { why = if (e.code == 429) "Gemini quota khatam" else "Gemini ${e.code}"; if (e.code == 401 || e.code == 403) break }
            }
        } catch (e: NetError) { why = if (e.code == 429) "Gemini quota khatam" else "video upload ${e.code}" }
        catch (e: Throwable) { why = "video upload: ${ExportSupport.clean(e.javaClass.simpleName, 30)}" }
        if (plan == null) { fallback(j, why.ifBlank { "Gemini plan nahi aaya" }); return }
        // 2) + 3) B-roll
        plan = broll(app, key, plan, words, status)
        // 4) masks for the 3D titles (and the hook title at the start of his speech)
        val first = words.firstOrNull()?.s ?: 0L
        val win = plan.moms.filter { it.kind == V164Smart.TITLE }.map { Span(it.t, it.e) } + listOf(Span(first, first + 2600))
        val dir = V164Seg.dirFor(app, j.source)
        val times = V164Comp.sampleTimes(win)
        val n = V164Seg.run(app, src, times, dir) { k, all -> status(0.20f, "🎬 4/4 Sir ke peeche 3D text ke liye mask… ${k + 1}/$all") }
        plan = plan.copy(maskDir = if (n > 0) dir.absolutePath else "", notes = plan.notes + V164Seg.lastNote)
        j.pro = j.pro.copy(smartPlan = V164Smart.toJson(plan))
        lastNote = "Smart Director (${plan.source}): ${plan.summary()}" + (if (plan.notes.isNotEmpty()) " · " + plan.notes.take(4).joinToString("; ") else "")
        status(0.21f, "🎬 Plan ready: ${plan.summary()} — ab render…")
    }

    private fun fallback(j: AutoEditJob, why: String) {
        j.pro = j.pro.copy(smartPlan = null)
        lastNote = "Smart Director nahi chala ($why) — backup planner (v1.63) se edit kiya"
    }

    /** Pixabay candidates → one Gemini pick → download (cached) → fallback per slot. */
    fun broll(app: Context, key: String, p: V164Smart.Plan, words: List<Word>, status: (Float, String) -> Unit): V164Smart.Plan {
        val slots = p.moms.filter { it.kind == V164Smart.BROLL }
        if (slots.isEmpty()) return p
        val pix = Prefs.pixabayKey.trim()
        fun line(m: V164Smart.Mom) = words.filter { it.e >= m.t - 300 && it.s <= m.e + 300 }.joinToString(" ") { it.text }
        val repl = HashMap<V164Smart.Mom, V164Smart.Mom>()
        val notes = ArrayList<String>()
        if (pix.isBlank()) {
            slots.forEach { repl[it] = V164Smart.Pick.fallbackFor(it, line(it)) }
            notes.add("Pixabay key nahi: B-roll ki jagah 3D text / code")
        } else {
            val used = HashSet<String>()
            val cands = slots.mapIndexed { i, m ->
                status(0.17f, "🎬 2/4 B-roll dhoondh raha hu ${i + 1}/${slots.size}: \"${m.query}\"…")
                val c = try { V164Smart.Pick.candidates(httpText(pixabay(pix, m.query), 25_000, 3), used) } catch (_: Throwable) { emptyList() }
                c.forEach { used.add(it.url) }; c
            }
            // thumbnails
            val thumbs = cands.map { l -> l.map { c -> try { httpBytes(c.thumb, 20_000, 3, 400_000) } catch (_: Throwable) { null } } }
            val counts = cands.map { it.size }
            status(0.18f, "🎬 2/4 B-roll chun raha hu… Gemini ${counts.sum()} options dekh raha hai")
            val picks = try {
                val parts = JSONArray()
                cands.forEachIndexed { s, l -> l.forEachIndexed { k, _ -> thumbs[s][k]?.let { b -> parts.put(JSONObject().put("text", "S${s + 1}C${k + 1}")); parts.put(JSONObject().put("inline_data", JSONObject().put("mime_type", "image/jpeg").put("data", Base64.encodeToString(jpeg(b), Base64.NO_WRAP)))) } } }
                parts.put(JSONObject().put("text", V164Smart.Pick.batchPrompt(slots.map { it to line(it) }, counts)))
                var raw: String? = null
                for (model in LinkedHashSet(FridayAi.MODELS).take(4)) { try { raw = gemini(key, model, parts, 2000, 120_000); break } catch (e: NetError) { if (e.code == 401 || e.code == 403) break } }
                V164Smart.Pick.parseBatch(raw, counts)
            } catch (_: Throwable) { counts.map { V164Smart.Pick.Result(-1, "pick fail") } }
            val dir = File(app.filesDir, "smart_broll").apply { mkdirs() }
            slots.forEachIndexed { s, m ->
                val r = picks[s]
                val c = if (r.index >= 0) cands[s].getOrNull(r.index) else null
                if (c == null) { repl[m] = V164Smart.Pick.fallbackFor(m, line(m)); notes.add("\"${m.query}\": ${if (cands[s].isEmpty()) "clip nahi mila" else "koi match nahi (" + r.why + ")"} → ${repl[m]!!.kind}"); return@forEachIndexed }
                status(0.19f, "🎬 3/4 B-roll download ${s + 1}/${slots.size}: \"${m.query}\"…")
                val f = File(dir, "px_" + Integer.toHexString(c.url.hashCode()) + ".mp4")
                val ok = f.exists() && f.length() > 50_000 || try { download(c.url, f); true } catch (_: Throwable) { false }
                repl[m] = if (ok) m.copy(clip = f.absolutePath, why = (m.why + " | pick: " + r.why).take(160)) else { notes.add("\"${m.query}\": download fail → 3D text"); V164Smart.Pick.fallbackFor(m, line(m)) }
            }
            trimCache(dir, 300_000_000L)
        }
        val moms = p.moms.map { repl[it] ?: it }
        return V164Smart.validate(p.copy(moms = moms), Long.MAX_VALUE / 4, 0L).let { v -> v.copy(moms = v.moms.filter { it.kind != V164Smart.BROLL || it.clip.isNotBlank() }, notes = p.notes + notes) }
    }

    fun pixabay(key: String, q: String) = "https://pixabay.com/api/videos/?key=" + URLEncoder.encode(key, "UTF-8") + "&q=" + URLEncoder.encode(q, "UTF-8") +
        "&per_page=15&safesearch=true&video_type=film"

    private fun jpeg(b: ByteArray): ByteArray {
        val bmp = BitmapFactory.decodeByteArray(b, 0, b.size) ?: return b
        val s = Bitmap.createScaledBitmap(bmp, 320, (320f * bmp.height / bmp.width).toInt().coerceAtLeast(60), true)
        return ByteArrayOutputStream().also { s.compress(Bitmap.CompressFormat.JPEG, 80, it) }.toByteArray()
    }

    fun gemini(key: String, model: String, parts: JSONArray, maxTokens: Int, readMs: Int): String {
        val gen = JSONObject().put("temperature", 0.4).put("maxOutputTokens", maxTokens).put("responseMimeType", "application/json")
        if (model.startsWith("gemini-3")) gen.put("thinkingConfig", JSONObject().put("thinkingLevel", "low"))
        val body = JSONObject().put("contents", JSONArray().put(JSONObject().put("role", "user").put("parts", parts))).put("generationConfig", gen)
        val c = URL("${StyleRef.BASE}/v1beta/models/$model:generateContent").openConnection() as HttpURLConnection
        c.requestMethod = "POST"; c.connectTimeout = 30_000; c.readTimeout = readMs; c.doOutput = true
        c.setRequestProperty("x-goog-api-key", key); c.setRequestProperty("Content-Type", "application/json")
        c.outputStream.use { it.write(body.toString().toByteArray()) }
        val code = c.responseCode
        val s = (if (code in 200..299) c.inputStream else c.errorStream)?.use { it.readBytes().toString(Charsets.UTF_8) } ?: ""
        if (code !in 200..299) throw NetError(code, s.take(160))
        return ProEngine.textOf(s)
    }

    private fun httpBytes(url: String, timeout: Int, tries: Int, max: Int): ByteArray {
        var last: Throwable? = null
        repeat(tries) { k ->
            try {
                val c = URL(url).openConnection() as HttpURLConnection
                c.connectTimeout = timeout; c.readTimeout = timeout; c.setRequestProperty("User-Agent", "Friday/1.64")
                if (c.responseCode !in 200..299) throw NetError(c.responseCode, "http")
                return c.inputStream.use { inp -> val o = ByteArrayOutputStream(); val b = ByteArray(16384); var n = 0
                    while (true) { val r = inp.read(b); if (r < 0) break; n += r; if (n > max) throw NetError(0, "too big"); o.write(b, 0, r) }; o.toByteArray() }
            } catch (e: Throwable) { last = e; Thread.sleep(800L * (k + 1)) }
        }
        throw last ?: NetError(0, "http")
    }
    private fun httpText(url: String, timeout: Int, tries: Int) = httpBytes(url, timeout, tries, 2_000_000).toString(Charsets.UTF_8)

    /** Clip download: 30 s connect / 90 s read, 4 tries with back-off, written to a .part then renamed (never a half file). */
    fun download(url: String, f: File) {
        var last: Throwable? = null
        for (k in 0 until 4) {
            val part = File(f.path + ".part")
            try {
                val c = URL(url).openConnection() as HttpURLConnection
                c.connectTimeout = 30_000; c.readTimeout = 90_000; c.setRequestProperty("User-Agent", "Friday/1.64")
                if (c.responseCode !in 200..299) throw NetError(c.responseCode, "clip")
                c.inputStream.use { inp -> part.outputStream().use { inp.copyTo(it, 65536) } }
                if (part.length() < 50_000) throw NetError(0, "short")
                part.renameTo(f); return
            } catch (e: Throwable) { last = e; part.delete(); Thread.sleep(1500L * (k + 1)) }
        }
        throw last ?: NetError(0, "clip")
    }

    private fun trimCache(dir: File, max: Long) {
        val fs = (dir.listFiles() ?: return).sortedBy { it.lastModified() }
        var tot = fs.sumOf { it.length() }
        for (f in fs) { if (tot <= max) break; tot -= f.length(); f.delete() }
    }
}
