package com.nishant.jarvis

import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.util.Calendar
import java.util.Locale

/**
 * v1.41 "AI Brain" (pure, JVM-testable): free AI providers EDITH can use with HIS OWN keys, a per-task router with automatic
 * fallback (429 / quota / 5xx / timeout / bad JSON → next provider), usage counters, JSON repair, key redaction.
 * Researched on the box Oct 31 2026 (official pages + live model APIs):
 *  - Gemini: his existing key (AI Studio free tier, flash ~20/day/model; flash-lite more) — same path as v1.40.
 *  - Groq: free plan without card; openai/gpt-oss-120b, qwen/qwen3.8-27b: 30 RPM, 1K RPD, 8K TPM, 200K TPD (console.groq.com/docs/rate-limits).
 *  - OpenRouter: only ':free' models (pricing 0); the list changes (Qwen3 Coder / DeepSeek free were gone on Oct 31) → fetched live from /api/v1/models.
 *  - Mistral: "Free mode" API keys with included monthly usage (docs.mistral.ai usage-limits); models fetched live (/v1/models).
 *  - Cerebras: NO permanent free tier — $5 trial credit for 30 days after adding a card (their FAQ) → optional, marked trial.
 *  - GitHub Models: retired Jul 30 2026 (docs.github.com/en/github-models) → not offered.
 */
object FreeAi {
    enum class Kind { GEMINI, OPENAI }
    enum class Role(val label: String, val emoji: String, val sub: String) {
        PLAN("Plan", "🧭", "app ka plan + file list"),
        CODE("Code", "💻", "badi app likhna"),
        FIX("Fix", "🛠", "build error + self-review"),
        CHAT("Explain / Chat", "💬", "code samjhana, baat")
    }

    data class Prov(
        val id: String, val name: String, val emoji: String, val kind: Kind, val baseUrl: String,
        val keyUrl: String, val steps: List<String>, val free: String, val trial: Boolean,
        val keyShape: Regex?, val fallbackModels: List<String>, val maxOut: Int, val custom: Boolean = false,
        val keyless: Boolean = false   // v1.43: works with no key at all (Pollinations, experimental)
    )

    val GEMINI = Prov("gemini", "Gemini", "✨", Kind.GEMINI, "https://generativelanguage.googleapis.com/v1beta", "https://aistudio.google.com/apikey",
        listOf("aistudio.google.com/apikey kholo (Google account se)", "\"Create API key\" dabao", "Key copy karo → yahan paste → Test"),
        "Free: flash models ~20 request/din har model, flash-lite zyada. Purani wali key hi chalegi.", false,
        Regex("^AIza[0-9A-Za-z_\\-]{20,}$"), listOf("gemini-3.5-flash", "gemini-3.8-flash", "gemini-flash-latest", "gemini-3.5-flash-lite", "gemini-3.1-flash-lite", "gemini-flash-lite-latest"), 32768)
    val GROQ = Prov("groq", "Groq", "⚡", Kind.OPENAI, "https://api.groq.com/openai/v1", "https://console.groq.com/keys",
        listOf("console.groq.com kholo → Google se login (card nahi chahiye)", "Left menu → API Keys → \"Create API Key\"", "gsk_… wali key copy → yahan paste → Test"),
        "Free plan, card nahi: gpt-oss-120b / qwen3.8 — 30 request/min, 1000/din, 8K tokens/min. Bahut tez.", false,
        Regex("^gsk_[0-9A-Za-z]{20,}$"), listOf("openai/gpt-oss-120b", "qwen/qwen3.8-27b", "openai/gpt-oss-20b"), 4000)
    val OPENROUTER = Prov("openrouter", "OpenRouter", "🔀", Kind.OPENAI, "https://openrouter.ai/api/v1", "https://openrouter.ai/settings/keys",
        listOf("openrouter.ai kholo → Sign in (Google)", "Settings → Keys → \"Create Key\"", "sk-or-… key copy → yahan paste → Test", "Sirf \":free\" models chalenge (paisa nahi katega)"),
        "Sirf ':free' models — free, par roz ki limit kam (~50 request/din). List roz badalti hai, app khud laata hai.", false,
        Regex("^sk-or-[0-9A-Za-z\\-_]{20,}$"), listOf("openrouter/free"), 8000)
    val MISTRAL = Prov("mistral", "Mistral", "🌬", Kind.OPENAI, "https://api.mistral.ai/v1", "https://console.mistral.ai/api-keys",
        listOf("console.mistral.ai kholo → sign up", "\"Free\" mode chuno (card nahi)", "API Keys → \"Create new key\" → copy → yahan paste → Test"),
        "Free mode: mahine ka free usage, ~1 request/second. Codestral (coding model) mil jaye to wahi.", false,
        Regex("^[0-9A-Za-z]{24,}$"), listOf("codestral-latest", "mistral-medium-latest", "mistral-small-latest"), 8000)
    val CEREBRAS = Prov("cerebras", "Cerebras", "🧪", Kind.OPENAI, "https://api.cerebras.ai/v1", "https://cloud.cerebras.ai",
        listOf("cloud.cerebras.ai kholo → sign up", "Card add karna padta hai (trial \$5, 30 din)", "API Keys → copy → yahan paste → Test"),
        "Hamesha free NAHI: \$5 trial credit 30 din ke liye, card lagana padta hai. Chaho to hi daalo.", true,
        Regex("^csk-[0-9A-Za-z]{20,}$"), listOf("gpt-oss-120b", "qwen-3.8-27b"), 8000)
    val CUSTOM = Prov("custom", "Custom (OpenAI jaisa)", "🔧", Kind.OPENAI, "", "",
        listOf("Koi bhi OpenAI-compatible API: base URL (…/v1), key, model ka naam", "Example: https://api.example.com/v1"),
        "Apni marzi ka — free hai ya nahi, uski site pe dekho.", false, null, emptyList(), 8000, custom = true)
    val ALL = listOf(GEMINI, GROQ, OPENROUTER, MISTRAL, CEREBRAS, CUSTOM)
    /** v1.43: keyless, OFF by default, always LAST in every role. Checked live Oct 31 2026 (anonymous tier, GPT-OSS 20B, 1 request / 30 s per IP, 402 beyond). */
    val KEYLESS = Prov(KeylessAi.ID, KeylessAi.NAME, "🌸", Kind.OPENAI, "https://text.pollinations.ai/v1", "https://pollinations.ai",
        listOf("Koi key nahi chahiye — bas switch ON karo", "Free rule: har ~30 second mein 1 request, isliye bada app dheere banega", "Experimental: kabhi bhi band / slow ho sakta hai"),
        "Bina key, free (Pollinations Classic API, best effort). Kabhi bhi band ho sakta hai.", false, null, listOf(KeylessAi.MODEL), 4000, keyless = true)
    @Volatile var keylessLast = 0L
    fun prov(id: String): Prov? = ALL.firstOrNull { it.id == id } ?: if (id == KEYLESS.id) KEYLESS else null

    /** Default order per role (only providers with a key are used). Strongest free coder first for Code/Fix, fast one first for Plan/Chat. */
    val DEFAULT_ORDER: Map<Role, List<String>> = mapOf(
        Role.PLAN to listOf("groq", "gemini", "mistral", "openrouter", "cerebras", "custom"),
        Role.CODE to listOf("gemini", "openrouter", "groq", "mistral", "cerebras", "custom"),
        Role.FIX to listOf("gemini", "groq", "openrouter", "mistral", "cerebras", "custom"),
        Role.CHAT to listOf("groq", "gemini", "mistral", "openrouter", "cerebras", "custom"))

    fun order(role: Role, saved: List<String>?): List<String> {
        val base = DEFAULT_ORDER.getValue(role)
        val s = saved?.filter { it in base }?.distinct() ?: return base
        return s + base.filter { it !in s }
    }
    /** Tap a provider chip → it goes first for that role. */
    fun moveFirst(order: List<String>, id: String): List<String> = listOf(id) + order.filter { it != id }

    // ------------------------------------------------------------------ models
    private val NOT_CHAT = Regex("whisper|tts|orpheus|guard|embed|moderation|ocr|safeguard|transcri|lyria|imagen|veo|image-preview|-image|audio|live|robotics|aqa|content-safety|playai|rerank")

    /** Model ids from a provider's own list answer. OpenRouter: only free (pricing 0 / ':free') text models. Gemini: generateContent models. */
    fun parseModels(p: Prov, body: String): List<String> {
        val j = JsonFix.obj(body) ?: return emptyList()
        if (p.kind == Kind.GEMINI) {
            val a = j.optJSONArray("models") ?: return emptyList()
            return (0 until a.length()).mapNotNull { i ->
                val m = a.optJSONObject(i) ?: return@mapNotNull null
                val name = m.optString("name").removePrefix("models/")
                val methods = m.optJSONArray("supportedGenerationMethods")
                val gen = methods == null || (0 until methods.length()).any { methods.optString(it) == "generateContent" }
                if (gen && name.startsWith("gemini") && !NOT_CHAT.containsMatchIn(name)) name else null
            }.distinct()
        }
        val a = j.optJSONArray("data") ?: return emptyList()
        return (0 until a.length()).mapNotNull { i ->
            val m = a.optJSONObject(i) ?: return@mapNotNull null
            val id = m.optString("id").trim()
            if (id.isEmpty() || NOT_CHAT.containsMatchIn(id.lowercase(Locale.ROOT))) return@mapNotNull null
            if (p.id == "openrouter") {
                val pr = m.optJSONObject("pricing")
                val free = id.endsWith(":free") || id == "openrouter/free" || (pr != null && num(pr.optString("prompt")) == 0.0 && num(pr.optString("completion")) == 0.0)
                val outMods = m.optJSONObject("architecture")?.optJSONArray("output_modalities")
                val textOnly = outMods == null || (0 until outMods.length()).all { outMods.optString(it) == "text" }
                val inPaid = pr != null && (num(pr.optString("prompt")) ?: 1.0) > 0.0
                if (free && textOnly && !inPaid) id else null
            } else if (m.has("active") && !m.optBoolean("active", true)) null else id
        }.distinct()
    }
    private fun num(s: String): Double? = s.trim().toDoubleOrNull()

    private val CODER_RANK = listOf("qwen3?[\\.-]?\\d*-?coder", "codestral", "devstral", "deepseek.*coder", "laguna-s", "north.*code", "coder", "code",
        "gpt-oss-120b", "qwen3\\.8|qwen-3\\.8", "nemotron-3-ultra", "inkling(?!-small)", "deepseek", "gemma-4-31b", "qwen", "llama-3\\.3-70b", "gpt-oss")
    private val FAST_RANK = listOf("gpt-oss-120b", "qwen3\\.8|qwen-3\\.8", "mistral-medium", "nemotron-3-ultra", "inkling(?!-small)", "gemma-4-31b", "codestral", "gpt-oss-20b", "llama")

    /** Best model of a provider for a role: his own pick if set (not "auto"), else ranked from the live list, else the built-in list. */
    fun pickModel(p: Prov, live: List<String>, role: Role, chosen: String?): String? {
        if (!chosen.isNullOrBlank() && chosen != "auto") return chosen
        if (p.kind == Kind.GEMINI) return "auto"
        val list = live.ifEmpty { p.fallbackModels }
        if (list.isEmpty()) return null
        val rank = if (role == Role.CODE || role == Role.FIX) CODER_RANK else FAST_RANK
        for (r in rank) { val rx = Regex(r, RegexOption.IGNORE_CASE); list.firstOrNull { rx.containsMatchIn(it) && it != "openrouter/free" }?.let { return it } }
        return list.firstOrNull { it != "openrouter/free" } ?: list.first()
    }

    // ------------------------------------------------------------------ HTTP shapes
    data class Resp(val code: Int, val body: String, val headers: Map<String, String> = emptyMap())
    interface Http {
        fun post(url: String, headers: Map<String, String>, body: String, timeoutMs: Int): Resp
        fun get(url: String, headers: Map<String, String>, timeoutMs: Int): Resp
    }

    fun headersFor(p: Prov, key: String): Map<String, String> = when (p.kind) {
        Kind.GEMINI -> mapOf("x-goog-api-key" to key, "Content-Type" to "application/json; charset=utf-8")
        Kind.OPENAI -> LinkedHashMap<String, String>().apply {
            put("Authorization", "Bearer $key"); put("Content-Type", "application/json; charset=utf-8")
            if (p.id == "openrouter") { put("HTTP-Referer", "https://github.com/nishant/jarvis"); put("X-Title", "JARVIS app") }
        }
    }
    fun modelsUrl(p: Prov, base: String): String = if (p.kind == Kind.GEMINI) "$base/models?pageSize=200" else "$base/models"

    fun requestBody(p: Prov, model: String, system: String, user: String, maxTok: Int): String = when (p.kind) {
        Kind.GEMINI -> JSONObject()
            .put("system_instruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", system))))
            .put("contents", JSONArray().put(JSONObject().put("role", "user").put("parts", JSONArray().put(JSONObject().put("text", user)))))
            .put("generationConfig", JSONObject().put("maxOutputTokens", maxTok).put("temperature", 0.4)).toString()
        Kind.OPENAI -> JSONObject().put("model", model)
            .put("messages", JSONArray().put(JSONObject().put("role", "system").put("content", system)).put(JSONObject().put("role", "user").put("content", user)))
            .put("temperature", 0.3).put("max_tokens", maxTok).put("stream", false).toString()
    }
    fun chatUrl(p: Prov, base: String, model: String): String = if (p.kind == Kind.GEMINI) "$base/models/$model:generateContent" else "$base/chat/completions"

    /** (text, cutOff) from a 200 answer, or null when the body is not the provider's JSON shape / empty. */
    fun parseAnswer(p: Prov, body: String): Pair<String, Boolean>? {
        val j = JsonFix.obj(body) ?: return null
        if (p.kind == Kind.GEMINI) {
            val c = j.optJSONArray("candidates")?.optJSONObject(0) ?: return null
            val parts = c.optJSONObject("content")?.optJSONArray("parts") ?: return null
            val sb = StringBuilder()
            for (i in 0 until parts.length()) { val pt = parts.optJSONObject(i) ?: continue; if (pt.optBoolean("thought", false)) continue; sb.append(pt.optString("text", "")) }
            val t = sb.toString(); if (t.isBlank()) return null
            return t to (c.optString("finishReason") == "MAX_TOKENS")
        }
        val ch = j.optJSONArray("choices")?.optJSONObject(0) ?: return null
        val msg = ch.optJSONObject("message") ?: return null
        val content = msg.opt("content")
        val t = when (content) {
            is String -> content
            is JSONArray -> (0 until content.length()).joinToString("") { content.optJSONObject(it)?.optString("text", "") ?: "" }
            else -> ""
        }
        if (t.isBlank()) return null
        return t to (ch.optString("finish_reason") == "length")
    }

    // ------------------------------------------------------------------ outcomes
    enum class Outcome(val hi: String) {
        OK("ok"), RATE("limit (thodi der)"), DAILY("aaj ki limit khatam"), CREDITS("credit khatam"), BAD_KEY("key galat"), NO_MODEL("model nahi mila"),
        TOO_BIG("request badi"), SERVER("server down"), TIMEOUT("net/timeout"), BAD_JSON("jawab toota"), REJECTED("jawab kaam ka nahi")
    }
    data class Attempt(val prov: String, val model: String, val outcome: Outcome, val code: Int, val ms: Long)
    data class Answer(val text: String, val prov: String, val provName: String, val model: String, val cutOff: Boolean, val attempts: List<Attempt>) {
        fun by(): String = "$provName · ${model.substringAfter('/').let { if (it.length > 28) it.take(28) + "…" else it }}"
        fun fellBack(): Boolean = attempts.size > 1
    }
    class AllFailed(val attempts: List<Attempt>, msg: String) : Exception(msg) {
        /** App error code like NetError: 401 every key bad, 429 limits, -1 nothing configured, 0 network. */
        val code: Int get() = when {
            attempts.isEmpty() -> -1
            attempts.all { it.outcome == Outcome.BAD_KEY } -> 401
            attempts.any { it.outcome in setOf(Outcome.RATE, Outcome.DAILY, Outcome.CREDITS) } -> 429
            attempts.all { it.outcome == Outcome.TIMEOUT } -> 0
            else -> 500
        }
    }

    private val DAILY_WORDS = Regex("per ?day|perday|daily|requests per day|\\bRPD\\b|free-models-per-day|per-day|tokens per day|\\bTPD\\b", RegexOption.IGNORE_CASE)

    fun classify(r: Resp): Outcome = when {
        r.code in 200..299 -> OK
        r.code == 429 -> if (DAILY_WORDS.containsMatchIn(r.body)) Outcome.DAILY else Outcome.RATE
        r.code == 402 -> Outcome.CREDITS
        r.code == 401 || r.code == 403 -> Outcome.BAD_KEY
        r.code == 400 && Regex("api[ _]?key|API_KEY_INVALID|invalid.*key|unauthori", RegexOption.IGNORE_CASE).containsMatchIn(r.body) -> Outcome.BAD_KEY
        r.code == 404 -> Outcome.NO_MODEL
        r.code == 400 && Regex("model.*(not|does not|doesn't) exist|not a valid model|model_not_found|decommissioned|unknown model|invalid model", RegexOption.IGNORE_CASE).containsMatchIn(r.body) -> Outcome.NO_MODEL
        r.code == 413 || (r.code == 400 && Regex("context|too large|too long|maximum.*tokens|reduce", RegexOption.IGNORE_CASE).containsMatchIn(r.body)) -> Outcome.TOO_BIG
        r.code == 0 -> Outcome.TIMEOUT
        r.code >= 500 -> Outcome.SERVER
        else -> Outcome.SERVER
    }
    private val OK = Outcome.OK

    /** Cool-down after an outcome (ms); 0 = none. Daily = until local midnight. Retry-After honoured (≤ 10 min). */
    fun coolDownMs(o: Outcome, r: Resp?, now: Long): Long = when (o) {
        Outcome.RATE -> ((r?.headers?.entries?.firstOrNull { it.key.equals("retry-after", true) }?.value?.trim()?.toDoubleOrNull()?.times(1000))?.toLong() ?: 60_000L).coerceIn(5_000L, 600_000L)
        Outcome.DAILY, Outcome.CREDITS -> untilMidnight(now)
        Outcome.SERVER -> 30_000L
        else -> 0L
    }
    fun untilMidnight(now: Long): Long { val c = Calendar.getInstance().apply { timeInMillis = now; add(Calendar.DAY_OF_YEAR, 1); set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 5); set(Calendar.MILLISECOND, 0) }; return c.timeInMillis - now }
    fun day(now: Long): String { val c = Calendar.getInstance().apply { timeInMillis = now }; return String.format(Locale.ROOT, "%04d-%02d-%02d", c.get(Calendar.YEAR), c.get(Calendar.MONTH) + 1, c.get(Calendar.DAY_OF_MONTH)) }

    // ------------------------------------------------------------------ usage
    data class Use(var calls: Int = 0, var ok: Int = 0, var limit: Int = 0, var fail: Int = 0)
    class Usage(var day: String = "", val per: MutableMap<String, Use> = LinkedHashMap()) {
        @Synchronized fun bump(prov: String, o: Outcome, now: Long) {
            val d = day(now); if (d != day) { day = d; per.clear() }
            val u = per.getOrPut(prov) { Use() }
            u.calls++
            when (o) { Outcome.OK -> u.ok++; Outcome.RATE, Outcome.DAILY, Outcome.CREDITS -> u.limit++; else -> u.fail++ }
        }
        @Synchronized fun of(prov: String, now: Long): Use = if (day(now) != day) Use() else per[prov]?.copy() ?: Use()
        @Synchronized fun toJson(): String = JSONObject().put("day", day).put("per", JSONObject().apply { per.forEach { (k, u) -> put(k, JSONObject().put("c", u.calls).put("o", u.ok).put("l", u.limit).put("f", u.fail)) } }).toString()
        companion object {
            fun parse(s: String?): Usage = try {
                val j = JSONObject(s ?: "{}"); val u = Usage(j.optString("day"))
                j.optJSONObject("per")?.let { o -> o.keys().forEach { k -> val x = o.getJSONObject(k); u.per[k] = Use(x.optInt("c"), x.optInt("o"), x.optInt("l"), x.optInt("f")) } }
                u
            } catch (_: Exception) { Usage() }
        }
    }

    // ------------------------------------------------------------------ router
    /** What the router needs per provider (key from the vault, model from his pick / live list, base url — tests point it at mock servers). */
    data class Slot(val prov: Prov, val key: String, val model: String, val base: String, val name: String = prov.name)

    class Router(val http: Http, val usage: Usage = Usage(), val clock: () -> Long = { System.currentTimeMillis() }) {
        val coolUntil = HashMap<String, Long>()
        val badKey = HashSet<String>()
        /** Optional direct Gemini path (the app plugs in v1.40's streaming EdithGen here); throws NetError like before. */
        var geminiDirect: ((system: String, user: String, maxTok: Int, progress: (String) -> Unit) -> Pair<String, String>)? = null
        var timeoutMs: Int = 150_000

        @Synchronized fun cooling(id: String): Boolean = (coolUntil[id] ?: 0L) > clock()
        @Synchronized private fun cool(id: String, ms: Long) { if (ms > 0) coolUntil[id] = clock() + ms }

        /**
         * Try each slot in order. A provider that answers 429 / quota / 5xx / timeout / broken JSON / a reply [accept] rejects → next one.
         * 404 model → that provider's next built-in model once. Cooling or bad-key providers are skipped. Throws [AllFailed].
         */
        fun call(slots: List<Slot>, system: String, user: String, maxTok: Int = 8000, accept: ((String) -> Boolean)? = null,
                 progress: (String) -> Unit = {}, cancelled: () -> Boolean = { false }): Answer {
            val attempts = ArrayList<Attempt>()
            val ready = slots.filter { (it.key.isNotBlank() || it.prov.keyless) && (it.prov.kind != Kind.OPENAI || it.base.isNotBlank()) && it.model.isNotBlank() }
            val live = ready.filter { !cooling(it.prov.id) && it.prov.id !in badKey }
            val list = live.ifEmpty { ready.filter { it.prov.id !in badKey } }   // everything cooling → try anyway (limits may have reset)
            for (s in list) {
                if (cancelled()) throw EdithGen.Cancelled()
                var model = s.model
                var models = listOf(model)
                if (s.prov.kind == Kind.GEMINI && model == "auto") models = s.prov.fallbackModels
                else if (s.prov.kind == Kind.OPENAI && s.prov.fallbackModels.isNotEmpty()) models = (listOf(model) + s.prov.fallbackModels.filter { it != model }).take(2)
                var i = 0
                while (i < models.size) {
                    model = models[i]; i++
                    progress("${s.name} · ${model.substringAfter('/')}")
                    val t0 = clock()
                    val tok = maxTok.coerceAtMost(s.prov.maxOut)
                    var resp: Resp? = null
                    val outcome: Outcome
                    var text: Pair<String, Boolean>? = null
                    val direct = geminiDirect
                    if (s.prov.kind == Kind.GEMINI && direct != null && s.base == s.prov.baseUrl) {
                        outcome = try { val (t, m) = direct(system, user, tok, progress); model = m; text = t to false; if (t.isBlank()) Outcome.BAD_JSON else Outcome.OK }
                        catch (e: NetError) { val o = classify(Resp(e.code.let { if (it == -1) 401 else it }, e.message ?: "")); resp = Resp(e.code, e.message ?: ""); o }
                        i = models.size   // EdithGen walks Gemini's models itself
                    } else {
                        if (s.prov.keyless) {   // v1.43: free rule = one request every ~30 s per phone → wait our turn instead of failing
                            var wait = keylessLast + 31_000L - clock()
                            if (wait > 0) progress("🌸 bina-key AI: ${(wait + 999) / 1000}s ruk ke (free limit)")
                            while (wait > 0) { if (cancelled()) throw EdithGen.Cancelled(); Thread.sleep(minOf(wait, 500L)); wait = keylessLast + 31_000L - clock() }
                            keylessLast = clock()
                        }
                        val r = try { http.post(chatUrl(s.prov, s.base, model), headersFor(s.prov, s.key), requestBody(s.prov, model, system, user, tok), timeoutMs) }
                                catch (e: Exception) { Resp(0, e.javaClass.simpleName) }
                        resp = r
                        if (s.prov.keyless) keylessLast = clock()
                        var o = classify(r)
                        if (s.prov.keyless && o == Outcome.CREDITS) o = Outcome.RATE   // its 402 = "wait for the next free slot" (Retry-After)
                        if (o == Outcome.OK) { text = parseAnswer(s.prov, r.body); if (text == null) o = Outcome.BAD_JSON }
                        outcome = o
                    }
                    var final = outcome
                    if (final == Outcome.OK && accept != null && !accept(text!!.first)) final = Outcome.REJECTED
                    val ms = clock() - t0
                    attempts.add(Attempt(s.prov.id, model, final, resp?.code ?: 200, ms))
                    usage.bump(s.prov.id, final, clock())
                    when (final) {
                        Outcome.OK -> return Answer(text!!.first, s.prov.id, s.name, model, text!!.second, attempts)
                        Outcome.NO_MODEL -> continue                       // next model of the same provider
                        Outcome.RATE -> { if (s.prov.kind == Kind.GEMINI && direct == null && i < models.size) continue; cool(s.prov.id, coolDownMs(final, resp, clock())); break }
                        Outcome.DAILY, Outcome.CREDITS, Outcome.SERVER -> { if (final == Outcome.DAILY && s.prov.kind == Kind.GEMINI && direct == null && i < models.size) continue; cool(s.prov.id, coolDownMs(final, resp, clock())); break }
                        Outcome.BAD_KEY -> { synchronized(this) { badKey.add(s.prov.id) }; break }
                        else -> break                                     // timeout / too big / broken / rejected → next provider
                    }
                }
            }
            throw AllFailed(attempts, failText(attempts))
        }

        fun clearBadKey(id: String) { synchronized(this) { badKey.remove(id); coolUntil.remove(id) } }
    }

    fun failText(a: List<Attempt>): String {
        if (a.isEmpty()) return "Koi AI set nahi hai — Settings → 🧠 AI Brain mein ek free key daalo (Gemini / Groq / OpenRouter / Mistral)."
        val per = a.groupBy { it.prov }.map { (p, l) -> "${prov(p)?.name ?: p}: ${l.last().outcome.hi}" }
        return "Saare AI ne mana kiya (" + per.joinToString(", ") + "). Thodi der baad try karo ya 🧠 AI Brain mein ek aur free key jodo."
    }

    // ------------------------------------------------------------------ safety
    private val KEYLIKE = Regex("(?:AIza[0-9A-Za-z_\\-]{20,}|gsk_[0-9A-Za-z]{12,}|sk-or-[0-9A-Za-z\\-_]{12,}|csk-[0-9A-Za-z]{12,}|sk-[0-9A-Za-z\\-_]{20,}|Bearer\\s+\\S{12,})")
    /** Never show / log / send a key: masks his keys and anything key-shaped. */
    fun redact(s: String, keys: Collection<String> = emptyList()): String {
        var t = s
        for (k in keys) if (k.length >= 8) t = t.replace(k, "••••")
        return KEYLIKE.replace(t, "••••")
    }
    fun mask(key: String): String = if (key.length < 10) "••••" else key.take(4) + "••••" + key.takeLast(3)
    fun looksLikeKey(p: Prov, key: String): Boolean = p.keyShape?.matches(key.trim()) ?: (key.trim().length >= 8)
}

/** Lenient JSON reader for AI answers: code fences, prose around it, trailing commas, smart quotes, cut-off endings. */
object JsonFix {
    fun obj(text: String): JSONObject? = (parse(text) as? JSONObject)
    fun parse(text0: String): Any? {
        val text = text0.trim()
        // org.json is lenient ("[1,2,]" → 3 items + null), so strip trailing commas before the first try
        if (!text.contains(Regex(",\\s*[\\}\\]]"))) try { return if (text.startsWith("[")) JSONArray(text) else JSONObject(text) } catch (_: Exception) {}
        var t = text.replace(Regex("^```[a-zA-Z]*\\s*"), "").replace(Regex("\\s*```\\s*$"), "")
        t = t.replace('\u201C', '"').replace('\u201D', '"').replace('\u2018', '\'').replace('\u2019', '\'')
        val start = t.indexOfFirst { it == '{' || it == '[' }
        if (start < 0) return null
        t = t.substring(start)
        val end = maxOf(t.lastIndexOf('}'), t.lastIndexOf(']'))
        val cands = ArrayList<String>()
        if (end > 0) cands.add(t.substring(0, end + 1))
        cands.add(t)
        for (c0 in cands) {
            val c = c0.replace(Regex(",\\s*([\\}\\]])"), "$1")
            try { return if (c.startsWith("[")) JSONArray(c) else JSONObject(c) } catch (_: Exception) {}
            close(c)?.let { closed -> try { return if (closed.startsWith("[")) JSONArray(closed) else JSONObject(closed) } catch (_: Exception) {} }
        }
        return null
    }
    /** Closes an answer cut off mid-way: open string, dangling comma / key, open brackets. */
    fun close(s: String): String? {
        val stack = ArrayList<Char>(); var inStr = false; var esc = false; var lastSafe = -1
        for ((i, ch) in s.withIndex()) {
            if (inStr) { if (esc) esc = false else if (ch == '\\') esc = true else if (ch == '"') inStr = false; continue }
            when (ch) { '"' -> inStr = true; '{', '[' -> stack.add(ch); '}', ']' -> { if (stack.isEmpty()) return null; stack.removeAt(stack.size - 1); lastSafe = i } ; ',' -> lastSafe = i - 1 }
        }
        var body = s
        if (inStr) body += "\""
        body = body.trimEnd().removeSuffix(",")
        body = body.replace(Regex(",\\s*\"[^\"]*\"\\s*:?\\s*$"), "").replace(Regex(":\\s*$"), ": null")
        val sb = StringBuilder(body)
        for (c in stack.reversed()) sb.append(if (c == '{') '}' else ']')
        return sb.toString().replace(Regex(",\\s*([\\}\\]])"), "$1")
    }
}

/** "Tab se banwao": a WhatsApp chat to Tab with his idea + EDITH's plan prefilled (no API — he taps send). */
object TabAsk {
    const val WA_NUMBER = "12512765320"
    const val LINE = "Bada/mushkil app? Tab ko bhej, wo bana ke APK bhejega."
    fun text(idea: String, plan: String?): String {
        val i = idea.trim().ifBlank { "(app ka idea yahan likho)" }
        val p = plan?.trim()?.takeIf { it.isNotBlank() }
        return ("Friday request: $i" + (if (p != null) "\n\nJARVIS ka plan:\n$p" else "")).take(1800)
    }
    fun url(idea: String, plan: String?): String = "https://wa.me/$WA_NUMBER?text=" + URLEncoder.encode(text(idea, plan), "UTF-8").replace("+", "%20")
    private val TAB = "(?:tab|taab|tab\\.bot|टैब)"
    private val VERB = "(?:banwao|banwa do|banwado|banwa de|banwade|banwa lo|banwana hai|banvao|banva do|banvado|bnwao|bnwa do|bnwado|banwaao|bana do|banado|banao|bnao|bana de|बनवाओ|बनवा दो|बनवा दे|बना दो)"
    private val SEND = "(?:bhejo|bhej do|bhejdo|bhej de|send karo|send kar do|de do|दे दो|भेजो|भेज दो)"
    /** "ye app Tab se banwao", "Tab se banwa do", "Tab ko bhej do" (with app words / builder open), "make it with Tab", "टैब से बनवाओ". */
    fun matches(t0: String, appContext: Boolean): Boolean {
        val t = Forge.norm(t0)
        if (Regex("(?<![\\p{L}])$TAB\\s+(?:se|say|sey|से|ke through|se hi)\\s+$VERB(?![\\p{L}])").containsMatchIn(t)) return true
        val appWord = Regex("\\b(?:app|apk|project|ye|yeh|isko|ise|request|idea)\\b").containsMatchIn(t)
        if ((appWord || appContext) && Regex("(?<![\\p{L}])$TAB\\s+(?:ko|को)\\s+$SEND(?![\\p{L}])").containsMatchIn(t) && !Regex("\\b(?:whatsapp|message|msg|photo|video|file)\\b").containsMatchIn(t.replace(Regex("\\btab\\b"), ""))) return true
        if (Regex("\\b(?:make|build) (?:it|this|this app|the app) (?:with|by|using) tab\\b|\\bask tab to (?:build|make)\\b|\\bsend (?:it|this|this app) to tab\\b").containsMatchIn(t)) return true
        return false
    }
}
