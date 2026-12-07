package com.nishant.jarvis

import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/** v1.13 EDITH: Gemini code generation with live progress (SSE streaming) + the build/edit/repair pipeline. */
object EdithGen {
    /** Free-tier coding models, best first; each has its own quota so a 429 falls through to the next. */
    // checked 2026-10-26 with a free AI Studio key: flash models allow ~20 requests/day each on the free tier, flash-lite many more;
    // gemini-2.5-flash answers 404 "no longer available to new users", so it is not in the list.
    val AUTO_MODELS = listOf("gemini-3.5-flash", "gemini-3.8-flash", "gemini-flash-latest", "gemini-3.5-flash-lite", "gemini-3.1-flash-lite", "gemini-flash-lite-latest")
    val CHOICES = listOf("auto" to "Auto (best free, quota pe agla)") + AUTO_MODELS.map { it to it }

    /** v1.65: overridable for the JVM test's fake Gemini (a local server); the app always uses Google's endpoint. */
    @Volatile var endpoint = "https://generativelanguage.googleapis.com/v1beta/models/"

    fun models(choice: String = Prefs.edithModel): List<String> =
        if (choice == "auto" || choice.isBlank()) AUTO_MODELS else (listOf(choice) + AUTO_MODELS).distinct()

    data class Progress(val chars: Int, val filesDone: Int, val filesTotal: Int, val current: String?, val model: String, val stage: String)

    /** Count finished/started files in a partial reply ("3/5 files"). Pure. */
    fun progressOf(partial: String, model: String, stage: String): Progress {
        val plan = Regex("<<<\\s*PLAN\\s*>>>([^\\n<]*)").find(partial)?.groupValues?.get(1)?.split(',', ' ')?.mapNotNull { Edith.cleanPath(it) } ?: emptyList()
        val starts = Regex("<<<\\s*(?:FILE|PATCH)\\s+([^>\\n]+?)\\s*>>>").findAll(partial).map { it.groupValues[1].trim() }.toList()
        val ends = Regex("<<<\\s*END\\s*>>>").findAll(partial).count()
        val total = maxOf(plan.size, starts.size)
        val current = if (starts.size > ends) starts.lastOrNull() else null
        return Progress(partial.length, minOf(ends, starts.size), total, current, model, stage)
    }

    class Cancelled : Exception("cancelled")

    /** Models whose free daily quota is used up are skipped until Gemini's own "retry in" time (saves 4-5 wasted calls per build). */
    private val exhaustedUntil = HashMap<String, Long>()
    fun retryAfterMs(msg: String): Long? {
        val h = Regex("retry in (?:(\\d+)h)?(?:(\\d+)m)?(?:([\\d.]+)s)?").find(msg) ?: return null
        val hrs = h.groupValues[1].toLongOrNull() ?: 0; val mins = h.groupValues[2].toLongOrNull() ?: 0; val secs = h.groupValues[3].toDoubleOrNull() ?: 0.0
        return ((hrs * 3600 + mins * 60) * 1000 + (secs * 1000).toLong()).takeIf { it > 0 }
    }
    @Synchronized private fun markExhausted(model: String, msg: String) { exhaustedUntil[model] = System.currentTimeMillis() + (retryAfterMs(msg) ?: 3_600_000L).coerceAtMost(24 * 3_600_000L) }
    @Synchronized fun skipToday(model: String): Boolean = (exhaustedUntil[model] ?: 0L) > System.currentTimeMillis()

    /** Blocking. Streams one reply; walks the model list on 429/404/5xx. Throws NetError with the app's codes. */
    /**
     * v1.41: Gemini first (exactly as before); on no key / quota / bad key / network / 5xx the AI Brain's other free providers
     * (Groq, OpenRouter, Mistral, …) take over when he added any. Returns (text, "model" or "Provider · model").
     */
    fun call(system: String, user: String, onProgress: (Progress) -> Unit, cancelled: () -> Boolean, stage: String = "build"): Pair<String, String> {
        val ctx = AppCtx.ctx
        val others = try { ctx != null && AiBrainRuntime.hasOthers(ctx) } catch (_: Throwable) { false }
        if (!others) return callGemini(system, user, onProgress, cancelled, stage)
        if (Prefs.apiKey.isNotBlank()) {
            try { return callGemini(system, user, onProgress, cancelled, stage) }
            catch (e: NetError) { if (!(e.code == 429 || e.code == 401 || e.code == 0 || e.code == -1 || e.code >= 500 || e.code == 404 || e.code == 400)) throw e }   // v1.65: retired model / rejected request → his other free AIs too
        }
        val role = when (stage) { "plan" -> FreeAi.Role.PLAN; "repair", "fix" -> FreeAi.Role.FIX; "explain", "chat" -> FreeAi.Role.CHAT; else -> FreeAi.Role.CODE }
        try {
            val a = AiBrainRuntime.call(ctx!!, role, system, user, 16000, null, { s -> onProgress(Progress(0, 0, 0, null, s, stage)) }, cancelled, exclude = setOf("gemini"))
            onProgress(progressOf(a.text, a.by(), stage))
            return a.text to a.by()
        } catch (e: FreeAi.AllFailed) { throw NetError(e.code, e.message ?: "all failed") }
    }

    /** v1.40's Gemini-only path (streaming, model walk, daily-quota skip). */
    fun callGemini(system: String, user: String, onProgress: (Progress) -> Unit, cancelled: () -> Boolean, stage: String = "build"): Pair<String, String> {
        val key = Prefs.apiKey
        if (key.isBlank()) throw NetError(-1, "no key")
        var lastErr: NetError = NetError(0, "failed")
        val tried = ArrayList<String>()
        var quota = false
        var quotaMsg = ""
        val list = models().let { all -> all.filter { !skipToday(it) }.ifEmpty { all } }
        for (model in list) {
            for (attempt in 0..1) {
                if (cancelled()) throw Cancelled()
                try {
                    val text = stream(model, key, system, user, attempt == 0, cancelled) { partial -> onProgress(progressOf(partial, model, stage)) }
                    if (text.isBlank()) throw NetError(0, "empty")
                    return text to model
                } catch (e: NetError) {
                    lastErr = NetError(e.code, "$model: " + (e.message ?: "")); if (attempt == 0) tried.add("$model ${e.code}")
                    val m = e.message ?: ""
                    when {
                        e.code == 400 && (m.contains("API key", true) || m.contains("API_KEY", true)) -> throw NetError(401, "bad key")
                        e.code == 401 || e.code == 403 -> throw NetError(401, "bad key")
                        e.code == 400 -> if (attempt == 0) continue else break
                        e.code == 429 -> { quota = true; quotaMsg = m; if (m.contains("per day", true) || m.contains("PerDay", true)) markExhausted(model, m); break }
                        e.code == 404 -> break
                        e.code >= 500 || e.code == 0 -> if (attempt == 0) { Thread.sleep(1200); continue } else break
                        else -> break
                    }
                }
            }
        }
        if (quota) throw NetError(429, if (quotaMsg.contains("per day", true) || quotaMsg.contains("retry in", true)) quotaMsg else "quota")
        throw NetError(lastErr.code, (lastErr.message ?: "") + if (tried.size > 1) " [tried: " + tried.joinToString(", ") + "]" else "")
    }

    private fun stream(model: String, key: String, system: String, user: String, thinking: Boolean, cancelled: () -> Boolean, onPartial: (String) -> Unit): String {
        val gen = JSONObject().put("maxOutputTokens", 32768).put("temperature", 0.6)
        if (thinking && model.startsWith("gemini-3")) gen.put("thinkingConfig", JSONObject().put("thinkingLevel", "low"))
        val body = JSONObject()
            .put("system_instruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", system))))
            .put("contents", JSONArray().put(JSONObject().put("role", "user").put("parts", JSONArray().put(JSONObject().put("text", user)))))
            .put("generationConfig", gen)
        val c = try { URL("$endpoint$model:streamGenerateContent?alt=sse").openConnection() as HttpURLConnection } catch (e: java.io.IOException) { throw NetError(0, "net: " + (e.message ?: e.javaClass.simpleName)) }
        var finish = ""; var block = ""
        try {
            c.requestMethod = "POST"; c.connectTimeout = 20_000; c.readTimeout = 120_000; c.doOutput = true
            c.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            c.setRequestProperty("x-goog-api-key", key)
            c.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            val code = c.responseCode
            if (code !in 200..299) throw NetError(code, (c.errorStream?.bufferedReader()?.use { it.readText() } ?: "").take(1500))
            val sb = StringBuilder()
            var lastPush = 0L
            c.inputStream.bufferedReader(Charsets.UTF_8).use { r ->
                while (true) {
                    if (cancelled()) throw Cancelled()
                    val line = r.readLine() ?: break
                    if (!line.startsWith("data:")) continue
                    val j = try { JSONObject(line.substring(5).trim()) } catch (_: Exception) { continue }
                    j.optJSONObject("error")?.let { throw NetError(it.optInt("code", 0), it.optString("message")) }
                    j.optJSONObject("promptFeedback")?.optString("blockReason")?.takeIf { it.isNotBlank() }?.let { block = it }
                    val cands = j.optJSONArray("candidates") ?: continue
                    for (k in 0 until cands.length()) {
                        cands.getJSONObject(k).optString("finishReason").takeIf { it.isNotBlank() }?.let { finish = it }
                        val parts = cands.getJSONObject(k).optJSONObject("content")?.optJSONArray("parts") ?: continue
                        for (p in 0 until parts.length()) {
                            val part = parts.getJSONObject(p)
                            if (part.optBoolean("thought", false)) continue
                            sb.append(part.optString("text", ""))
                        }
                    }
                    val now = System.currentTimeMillis()
                    if (now - lastPush > 250) { lastPush = now; onPartial(sb.toString()) }
                }
            }
            onPartial(sb.toString())
            // v1.65: an empty reply says WHY (Gemini's own block / finish reason) instead of a bare "empty"
            if (sb.isBlank() && (block.isNotBlank() || (finish.isNotBlank() && finish != "STOP"))) throw NetError(0, "empty: blocked " + block.ifBlank { finish })
            return sb.toString()
        } catch (e: java.io.IOException) {
            throw NetError(0, "net: " + (e.message ?: e.javaClass.simpleName))      // timeout / no internet / TLS → walk to the next model, then a clear line
        } finally { c.disconnect() }
    }
}

/**
 * The EDITH pipeline (pure; [caller] does the network): prompt → reply → parse → apply → one automatic repair
 * (broken/empty output, failed patches, cut-off file) → commit as a new version.
 */
object EdithPipeline {
    enum class Mode { BUILD, EDIT, FIX }
    data class Result(val project: Edith.Project, val say: String, val ask: String?, val changes: List<Edith.Change>,
                      val notes: List<String>, val model: String, val repaired: Boolean, val raw: String, val check: EdithGuard.Report? = null)
    class Failed(msg: String, val raw: String) : Exception(msg)

    /** caller(userPrompt, stage) → (reply, model). */
    fun run(project: Edith.Project, request: String, mode: Mode, errors: List<String> = emptyList(), now: Long = System.currentTimeMillis(),
            direction: DesignDeal.Direction? = null, ownKey: String = "", guard: Boolean = true,
            caller: (String, String) -> Pair<String, String>): Result {
        val native = mode == Mode.BUILD && Edith.wantsNativeApp(request)
        val prompt = when (mode) {
            Mode.BUILD -> Edith.buildPrompt(request, project.name, native, direction)
            Mode.EDIT -> Edith.editPrompt(project, request)
            Mode.FIX -> Edith.fixErrorsPrompt(project, errors)
        }
        var (reply, model) = caller(prompt, "build")
        var parsed = Edith.parse(reply)
        val notes = ArrayList<String>()
        var repaired = false
        if (parsed.ask != null && !parsed.hasWork && mode != Mode.FIX) {
            return Result(project, "", parsed.ask, emptyList(), notes, model, false, reply)
        }
        val fresh = mode == Mode.BUILD
        var applied = Edith.apply(project.files, parsed, fresh = fresh)

        // a file cut off mid-way (output limit): ask for just that file once
        parsed.truncated?.let { cut ->
            val partial = reply.substringAfterLast(cut, "")
            val (r2, m2) = caller(Edith.continuePrompt(prompt, cut, partial), "repair")
            val p2 = Edith.parse(r2)
            p2.files[cut]?.let { body -> applied = Edith.apply(applied.files, Edith.Parsed(files = mapOf(cut to body))).let { a -> a.copy(changes = Edith.diffFiles(project.files, a.files)) } ; repaired = true; model = m2 }
                ?: notes.add("$cut adhoori aayi thi, dobara bhi poori nahi mili")
        }

        val problem = when {
            !parsed.hasWork && parsed.truncated == null -> "no <<<FILE>>> blocks were found"
            applied.failedPatches.isNotEmpty() -> "these SEARCH blocks did not match the current file exactly: " + applied.failedPatches.joinToString { it.path }
            fresh && applied.files.keys.none { it.endsWith(".html") } -> "there is no index.html"
            else -> null
        }
        if (problem != null) {
            val (r2, m2) = caller(Edith.repairPrompt(prompt, problem, reply), "repair")
            val p2 = Edith.parse(r2)
            if (p2.hasWork) {
                // repair replies are full files: apply on top of what already worked
                val base = if (fresh && !parsed.hasWork) emptyMap() else applied.files
                val a2 = Edith.apply(base, p2.copy(patches = p2.patches))
                applied = a2.copy(changes = Edith.diffFiles(project.files, a2.files))
                parsed = p2.copy(say = p2.say.ifBlank { parsed.say })
                reply = r2; model = m2; repaired = true
            } else if (!parsed.hasWork) throw Failed("Friday ka code do baar adhoora aaya. Request thodi chhoti karke dobara bolo.", r2)
            else notes.add("Kuch chhote changes apply nahi hue: " + applied.failedPatches.joinToString { it.path })
        }
        var files = applied.files
        if (fresh && !files.containsKey("index.html")) files.keys.firstOrNull { it.endsWith(".html") }?.let { first ->
            files = LinkedHashMap(files).apply { put("index.html", remove(first)!!) }
        }
        if (!files.containsKey("index.html") && files.keys.none { it.endsWith(".html") }) throw Failed("Friday ke jawab mein koi HTML page nahi mila. 🔁 Retry dabao.", reply)
        notes.addAll(applied.problems)
        // v1.59 design + hacker check: deterministic fixes, then at most ONE repair call for what needs judgement
        var check: EdithGuard.Report? = null
        if (guard) try {
            // v1.60: facts = his request + what the page already said before this edit (an edit must not strip his earlier prices)
            val facts = request + "\n" + project.files.filterKeys { it.endsWith(".html") }.values.joinToString("\n") { GuardText.visible(it).replace(Regex("<[^>]+>"), " ") }
            val (gf, rep) = EdithGuard.pass(files, request, ownKey, facts) { issues, cur ->
                val (r3, m3) = caller(Edith.editPrompt(project.copy(files = cur), EdithGuard.repairInstruction(issues)), "guard")
                val p3 = Edith.parse(r3)
                if (!p3.hasWork) null else { model = m3; Edith.apply(cur, p3).files }
            }
            files = gf; check = rep
            if (rep.repaired) repaired = true
        } catch (t: Throwable) {
            // v1.65.1: a bug in the design/hacker check must never lose his site or blame the internet — skip it, keep the files
            if (t is EdithGen.Cancelled || t is InterruptedException) throw t
            check = EdithGuard.Report(emptyList(), emptyList(), emptyList(), false, listOf("design + hacker check — " + EdithGuard.reason(t)))
        }
        try { missingRefs(files) } catch (_: Throwable) { emptyList() }.takeIf { it.isNotEmpty() }?.let { notes.add("Page in files ko dhundh raha hai jo bane nahi: " + it.joinToString()) }
        if (files == project.files) return Result(project, parsed.say.ifBlank { "Isme kuch badalne ki zarurat nahi lagi." }, null, emptyList(), notes, model, repaired, reply, check)
        val label = when (mode) { Mode.FIX -> "🛠 Auto-fix errors"; else -> request.trim().take(60) }
        val next = Edith.commit(project, files, label, now)
        val say = parsed.say.ifBlank { if (mode == Mode.BUILD) "Ho gaya! Preview dekho." else "Change kar diya." } + if (native) "\n\n" + Edith.NATIVE_NOTE else ""
        return Result(next.copy(kind = if (native) "android" else next.kind), say, null, next.versions.last().changes, notes, model, repaired, reply, check)
    }

    /** Local href/src targets that no file provides (style.css / app.js typos). */
    fun missingRefs(files: Map<String, String>): List<String> {
        val out = LinkedHashSet<String>()
        for ((path, html) in files) {
            if (!path.endsWith(".html")) continue
            val dir = path.substringBeforeLast('/', "")
            for (m in Regex("(?i)(?:href|src)\\s*=\\s*[\"']([^\"'#?]+)[\"']").findAll(html)) {
                val ref = m.groupValues[1].trim()
                if (ref.isEmpty() || ref.contains(":") || ref.startsWith("//") || ref.startsWith("data")) continue
                if (!Regex("(?i)\\.(css|js|html)$").containsMatchIn(ref)) continue
                val full = (if (dir.isEmpty()) ref else "$dir/$ref").removePrefix("./").removePrefix("/")
                if (!files.containsKey(full) && full !in setOf("sw.js", "manifest.json")) out.add(full)
            }
        }
        return out.toList()
    }
}
