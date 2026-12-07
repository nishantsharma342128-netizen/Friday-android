package com.nishant.jarvis

import org.json.JSONArray
import org.json.JSONObject
import org.xmlpull.v1.XmlPullParser
import android.util.Xml
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class NetError(val code: Int, msg: String) : Exception(msg)

object Net {
    private fun open(url: String, method: String = "GET", timeoutMs: Int = 25000): HttpURLConnection {
        val c = URL(url).openConnection() as HttpURLConnection
        c.requestMethod = method
        c.connectTimeout = 15000
        c.readTimeout = timeoutMs
        c.setRequestProperty("User-Agent", "Friday-Android/1.1")
        return c
    }

    private fun readAll(s: InputStream?): String = s?.bufferedReader()?.use { it.readText() } ?: ""

    fun get(url: String): String {
        val c = open(url)
        try {
            val code = c.responseCode
            if (code !in 200..299) throw NetError(code, readAll(c.errorStream).take(300))
            return readAll(c.inputStream)
        } finally { c.disconnect() }
    }

    /** v1.28: GET with a browser User-Agent (Cricbuzz/YouTube/news sites serve stubs or consent pages to unknown agents). */
    fun getUa(url: String, ua: String): String {
        val c = open(url)
        try {
            c.setRequestProperty("User-Agent", ua); c.setRequestProperty("Accept-Language", "en-IN,en;q=0.9,hi;q=0.8")
            val code = c.responseCode
            if (code !in 200..299) throw NetError(code, readAll(c.errorStream).take(300))
            return readAll(c.inputStream)
        } finally { c.disconnect() }
    }

    class Bytes(val code: Int, val type: String, val body: ByteArray)

    /** GET raw bytes (images). Never throws on HTTP errors: the caller reads code + body. */
    fun getBytes(url: String, timeoutMs: Int = 90000): Bytes {
        val c = open(url, timeoutMs = timeoutMs)
        try {
            val code = c.responseCode
            val type = c.contentType ?: ""
            val body = (if (code in 200..299) c.inputStream else c.errorStream)?.use { it.readBytes() } ?: ByteArray(0)
            return Bytes(code, type, body)
        } finally { c.disconnect() }
    }

    fun postJson(url: String, body: JSONObject, headers: Map<String, String> = emptyMap(), timeoutMs: Int = 25000): String {
        // v1.20: a Gemini call with an empty key used to go out and come back as a confusing 403; say "no key" instead.
        if (url.contains("generativelanguage.googleapis.com") && headers["x-goog-api-key"]?.isBlank() == true) throw NetError(-1, "no key")
        val c = open(url, "POST", timeoutMs)
        try {
            c.doOutput = true
            c.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            headers.forEach { (k, v) -> c.setRequestProperty(k, v) }
            c.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            val code = c.responseCode
            if (code !in 200..299) throw GeminiErr.classify(code, readAll(c.errorStream).take(600), url)
            return readAll(c.inputStream)
        } finally { c.disconnect() }
    }

    fun enc(s: String): String = URLEncoder.encode(s, "UTF-8")
}

/** Google Gemini (AI Studio key). */
object Gemini {
    private val history = ArrayList<Pair<String, String>>() // role, text
    private const val MAX_TURNS = 12

    fun clear() { synchronized(history) { history.clear() }; try { BrainEngine.convo.clear() } catch (_: Throwable) {} }

    private fun systemPrompt(extra: String): String {
        val name = Prefs.userName.ifBlank { "Boss" }
        val now = SimpleDateFormat("EEEE, d MMMM yyyy, h:mm a", Locale.ENGLISH).format(Date())
        val style = when (Prefs.replyStyle) {
            "hindi" -> "Reply in simple spoken Hindi written in Devanagari script (English tech words may stay in English)."
            "english" -> "Reply in clear, casual Indian English."
            else -> "Reply in casual spoken Hinglish (Hindi + English mix) written in Roman/Latin script, exactly the way a young Indian friend talks, unless $name speaks pure English (then reply in English)."
        }.let { if (EdgeTts.englishOnly(Persona.voice()) && Prefs.voiceMode == "natural") "Reply in clear, warm British-style English (your voice is English-only)." else it }
            .let { (try { LangRuntime.instruction() } catch (_: Throwable) { null }) ?: it }   // v1.39 Bhasha: Tamil / Spanish / Auto …
        val who = if (Persona.isEdith && IshaBoss.on()) "You are Friday, $name's main AI and team boss living on his Android phone inside the Friday app (Friday = coder, Friday = content, both work under you). ${Persona.promptLine()}"
            else if (Persona.isEdith) "You are Friday, $name's AI coder living on his Android phone inside the Friday app (Friday and Friday are your colleagues). ${Persona.promptLine()}"
            else if (Persona.isFriday) "You are Friday, $name's YouTube manager and video editor living on his Android phone (Friday is your colleague for other phone work). ${Persona.promptLine()}"
            else ("You are Friday, $name's personal AI assistant living on his Android phone, inspired by Iron Man's Friday: smart, loyal, calm, a little witty. " + Persona.promptLine()).trim()
        val address = if (Prefs.callBoss) "Address him as \"Boss\" (e.g. \"Haan Boss, bilkul. Kaise madad karun?\", \"Ok Boss, samajh gaya. Kuch aur?\")." else "Call him \"$name\" or \"boss\" now and then."
        return """$who $address
$style
Your reply is shown on his screen AND its first part is spoken aloud by a natural voice:
- Sound like a real person chatting: warm, relaxed, natural words like "acha", "haan", "bilkul", "dekho" now and then (not every time).
- Write numbers, times and money in the opening sentences the way they are spoken.
${BrainPrompt.general(name)}
Current date and time: $now (India). $extra
You can also control the phone by voice; if he asks for a phone action you cannot do from chat, tell him the voice command, e.g. "open YouTube", "Rahul ko WhatsApp pe message bhejo ki ...", "torch on", "volume 50", "brightness kam", "screenshot lo", "tap Send", "scroll down", "type hello", "weather", "news", "5 minute ka timer", "subah 6 baje alarm", "ek sher ki image banao" (free image generation, then sends it on WhatsApp/email), "3D car banao" (makes a rotatable 3D model of anything, exportable as .glb), "isko parts mai convert kar do" (shows the 3D model's parts; then "wheel select karo", "isko laal karo", "spoiler add karo", "undo karo"), "WhatsApp pe bhejo" / "email karo" (sends the last creation), "natural voice" / "phone voice" / "dheere bolo" / "british voice" / "voice 1..6" (voice settings), "Friday" (switch to FRIDAY, the YouTube manager), "Friday" / "mujhe ek website chahiye" / "todo app bana do" (ISHA, the AI coder, builds websites and web apps with live preview), "shorts bana do" / "video edit karo" (FRIDAY auto-edits a raw video: cuts pauses, captions, hook, zooms, music, thumbnail).
Never invent facts about live events; if unsure, say so briefly.
${HonestGuard.RULE}"""
    }

    /** v1.16 brain reply: text + which model answered + whether Google Search grounding was used (and its source titles). */
    data class Reply(val text: String, val model: String, val grounded: Boolean, val sources: List<String>, val call: ToolRouter.Call? = null)
    /** Thrown when Google Search grounding was asked for but no free model would do it (caller falls back to free sources). */
    const val NO_GROUNDING = 4000

    /** The persona chat walk (Prefs.model + free fallbacks; each has its own ~20/day quota). */
    val CHAT_MODELS: List<String> get() = LinkedHashSet<String>().apply { add(Prefs.model); addAll(Prefs.FALLBACK_MODELS) }.toList()

    /** Request body for one persona chat call (pure apart from Prefs-driven system prompt; unit-tested). */
    fun chatBody(system: String, history: List<ConvoMemory.Turn>, userText: String, model: String, grounded: Boolean, thinking: Boolean, tools: JSONArray? = null): JSONObject {
        val contents = JSONArray()
        for (t in history) { contents.put(msg("user", t.user)); contents.put(msg("model", t.model)) }
        contents.put(msg("user", userText))
        val gen = JSONObject().put("maxOutputTokens", 2048).put("temperature", 0.6)
        if (thinking && model.startsWith("gemini-3")) gen.put("thinkingConfig", JSONObject().put("thinkingLevel", "low"))
        val body = JSONObject()
            .put("system_instruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", system))))
            .put("contents", contents).put("generationConfig", gen)
        if (grounded) body.put("tools", JSONArray().put(JSONObject().put("google_search", JSONObject())))
        else if (tools != null) {   // v1.28: app features as function declarations — Gemini calls a tool instead of guessing
            body.put("tools", tools)
            body.put("tool_config", JSONObject().put("function_calling_config", JSONObject().put("mode", "AUTO")))
        }
        return body
    }

    /**
     * v1.16: one persona answer with multi-turn [history] (ConvoMemory), [extra] context (memory, live info, summary) and optional
     * Google Search grounding. Walks the free models on 429/404/5xx; counts calls in [meter]. Blocking.
     * grounded=true: every model is tried WITH the search tool; if none can (400 / grounding quota) → NetError(NO_GROUNDING) so the
     * caller fetches free sources (DuckDuckGo / Wikipedia) and asks again without the tool (never answers live questions blind).
     */
    fun chat(userText: String, extra: String, history: List<ConvoMemory.Turn>, grounded: Boolean, meter: QuotaMeter? = null,
             models: List<String> = CHAT_MODELS, tools: JSONArray? = null, post: (String, JSONObject) -> String = { url, body -> Net.postJson(url, body, mapOf("x-goog-api-key" to Prefs.apiKey), timeoutMs = 60_000) }): Reply {
        if (Prefs.apiKey.isBlank()) throw NetError(-1, "no key")
        val system = systemPrompt(extra)
        var lastErr: Exception? = null
        var quotaHit = false; var toolFailed = false; var anyPlainQuota = false; var rpmOnly: Boolean? = null
        for (model in models) {
            for (attempt in 0..1) {
                val rich = attempt == 0
                try {
                    val resp = post("https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent", chatBody(system, history, userText, model, grounded, rich, tools))
                    if (tools != null) ToolRouter.fromGemini(resp, userText)?.let { c -> meter?.call(model); return Reply("", model, false, emptyList(), c) }
                    val text = parse(resp)
                    if (text.isBlank()) throw NetError(0, "empty")
                    val src = sources(resp)
                    meter?.call(model)          // free tier counts answered requests
                    return Reply(text, model, grounded && (src.isNotEmpty() || resp.contains("groundingMetadata")), src)
                } catch (e: NetError) {
                    lastErr = e
                    val m = e.message ?: ""
                    when {
                        e.code == 400 && (m.contains("API key", true) || m.contains("API_KEY", true)) -> throw NetError(401, "bad key")
                        e.code == 401 || e.code == 403 -> throw NetError(401, "bad key")
                        grounded && (e.code == 400 || e.code == 429) -> { toolFailed = true; if (e.code == 429) { quotaHit = true; if (m.contains("per day", true) || m.contains("PerDay", true)) meter?.quota(model) }; break }
                        e.code == 400 -> if (rich) continue else break     // retry without thinking, then next model
                        e.code == 404 -> break
                        e.code == 429 -> { quotaHit = true; anyPlainQuota = true; if (GeminiErr.isPerMinute(m)) rpmOnly = rpmOnly ?: true else { rpmOnly = false; meter?.quota(model) }; break }
                        e.code >= 500 || e.code == 0 -> if (rich) continue else break
                        else -> break
                    }
                }
            }
        }
        if (grounded && toolFailed) { meter?.noGrounding(); throw NetError(NO_GROUNDING, "grounding unavailable") }
        if (quotaHit || anyPlainQuota) throw NetError(429, if (rpmOnly == true) "PerMinute limit" else "quota per day")
        throw lastErr ?: NetError(0, "failed")
    }

    /** Titles of the web sources Google Search grounding used (empty when not grounded). */
    fun sources(resp: String): List<String> = try {
        val c = JSONObject(resp).optJSONArray("candidates")?.optJSONObject(0)
        val chunks = c?.optJSONObject("groundingMetadata")?.optJSONArray("groundingChunks")
        if (chunks == null) emptyList() else (0 until chunks.length()).mapNotNull { chunks.optJSONObject(it)?.optJSONObject("web")?.optString("title")?.takeIf { t -> t.isNotBlank() } }.distinct().take(3)
    } catch (_: Exception) { emptyList() }

    /** Blocking call: run off the main thread. */
    fun ask(userText: String, extraContext: String = "", remember: Boolean = true): String {
        val key = Prefs.apiKey
        if (key.isBlank()) throw NetError(-1, "no key")
        val contents = JSONArray()
        synchronized(history) {
            for ((role, text) in history) contents.put(msg(role, text))
        }
        contents.put(msg("user", userText))

        val models = LinkedHashSet<String>().apply { add(Prefs.model); addAll(Prefs.FALLBACK_MODELS) }.toList()
        var lastErr: Exception? = null
        var quotaHit = false
        for (model in models) {
            for (attempt in 0..1) {
                val rich = attempt == 0
                try {
                    val body = JSONObject()
                        .put("system_instruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", systemPrompt(extraContext)))))
                        .put("contents", contents)
                    val gen = JSONObject().put("maxOutputTokens", 600).put("temperature", 0.7)
                    if (rich && model.startsWith("gemini-3")) gen.put("thinkingConfig", JSONObject().put("thinkingLevel", "low"))
                    body.put("generationConfig", gen)
                    if (rich && Prefs.webSearch) body.put("tools", JSONArray().put(JSONObject().put("google_search", JSONObject())))
                    val url = "https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent"
                    val resp = Net.postJson(url, body, mapOf("x-goog-api-key" to key))
                    val text = parse(resp)
                    if (text.isBlank()) throw NetError(0, "empty")
                    if (remember) synchronized(history) {
                        history.add("user" to userText)
                        history.add("model" to text)
                        while (history.size > MAX_TURNS * 2) history.removeAt(0)
                    }
                    return text
                } catch (e: NetError) {
                    lastErr = e
                    val m = e.message ?: ""
                    when {
                        e.code == 400 && (m.contains("API key", true) || m.contains("API_KEY", true)) -> throw NetError(401, "bad key")
                        e.code == 401 || e.code == 403 -> throw NetError(401, "bad key")
                        e.code == 400 -> continue          // retry without tools/thinking, then next model
                        e.code == 404 -> break             // model not found -> next model
                        e.code == 429 -> { quotaHit = true; if (rich && !m.contains("per day", true)) continue else break } // grounding / model quota -> next model
                        e.code >= 500 -> if (rich) continue else break
                        else -> break
                    }
                } catch (e: Exception) {
                    lastErr = e
                    throw e // network down etc.
                }
            }
        }
        if (quotaHit) throw NetError(429, "quota")
        throw lastErr ?: NetError(0, "failed")
    }

    /** One-shot call with its own system prompt (no chat memory). Walks [models] on quota/404. Blocking. */
    fun raw(system: String, user: String, models: List<String>, maxTokens: Int = 1024, temperature: Double = 0.7, thinking: String? = "low"): String {
        val key = Prefs.apiKey
        if (key.isBlank()) throw NetError(-1, "no key")
        var lastErr: Exception? = null
        var quotaHit = false
        for (model in LinkedHashSet(models)) {
            for (attempt in 0..1) {
                try {
                    val body = JSONObject()
                        .put("system_instruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", system))))
                        .put("contents", JSONArray().put(msg("user", user)))
                    val gen = JSONObject().put("maxOutputTokens", maxTokens).put("temperature", temperature)
                    if (attempt == 0 && thinking != null && model.startsWith("gemini-3")) gen.put("thinkingConfig", JSONObject().put("thinkingLevel", thinking))
                    body.put("generationConfig", gen)
                    val url = "https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent"
                    val text = parse(Net.postJson(url, body, mapOf("x-goog-api-key" to key), timeoutMs = 120_000))
                    if (text.isBlank()) throw NetError(0, "empty")
                    return text
                } catch (e: NetError) {
                    lastErr = e
                    val m = e.message ?: ""
                    when {
                        e.code == 400 && (m.contains("API key", true) || m.contains("API_KEY", true)) -> throw NetError(401, "bad key")
                        e.code == 401 || e.code == 403 -> throw NetError(401, "bad key")
                        e.code == 400 -> continue
                        e.code == 429 -> { quotaHit = true; break }
                        e.code >= 500 || e.code == 0 -> if (attempt == 0) continue else break
                        else -> break
                    }
                }
            }
        }
        if (quotaHit) throw NetError(429, "quota")
        throw lastErr ?: NetError(0, "failed")
    }

    /** Gemini image models (only if his key's tier allows them). Returns image bytes or throws. */
    fun image(prompt: String): ByteArray {
        val key = Prefs.apiKey
        if (key.isBlank()) throw NetError(-1, "no key")
        var lastErr: Exception = NetError(0, "failed")
        for (model in IMAGE_MODELS) {
            try {
                val body = JSONObject()
                    .put("contents", JSONArray().put(msg("user", prompt)))
                    .put("generationConfig", JSONObject().put("responseModalities", JSONArray().put("IMAGE").put("TEXT")))
                val url = "https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent"
                val resp = JSONObject(Net.postJson(url, body, mapOf("x-goog-api-key" to key), timeoutMs = 120_000))
                val parts = resp.getJSONArray("candidates").getJSONObject(0).getJSONObject("content").getJSONArray("parts")
                for (i in 0 until parts.length()) {
                    val d = parts.getJSONObject(i).optJSONObject("inlineData") ?: parts.getJSONObject(i).optJSONObject("inline_data") ?: continue
                    val b = android.util.Base64.decode(d.getString("data"), android.util.Base64.DEFAULT)
                    if (b.size > 1000) return b
                }
                lastErr = NetError(0, "no image in reply")
            } catch (e: Exception) { lastErr = e }
        }
        throw lastErr
    }

    val IMAGE_MODELS = listOf("gemini-3.1-flash-lite-image", "gemini-2.5-flash-image", "gemini-3.1-flash-image")
    /** Best coders first; each model has its own free-tier quota. */
    val CODE_MODELS: List<String> get() = listOf("gemini-3.5-flash", "gemini-3.8-flash", "gemini-flash-latest", Prefs.model) + Prefs.FALLBACK_MODELS

    private fun msg(role: String, text: String) =
        JSONObject().put("role", role).put("parts", JSONArray().put(JSONObject().put("text", text)))

    private fun parse(resp: String): String {
        val j = JSONObject(resp)
        val cands = j.optJSONArray("candidates") ?: return ""
        if (cands.length() == 0) return ""
        val parts = cands.getJSONObject(0).optJSONObject("content")?.optJSONArray("parts") ?: return ""
        val sb = StringBuilder()
        for (i in 0 until parts.length()) {
            val p = parts.getJSONObject(i)
            if (p.optBoolean("thought", false)) continue
            sb.append(p.optString("text", ""))
        }
        return sb.toString().trim()
    }
}

object Weather {
    data class Report(val place: String, val temp: Double, val feels: Double, val humidity: Int, val code: Int, val wind: Double, val max: Double, val min: Double, val rainChance: Int)

    fun geocode(city: String): Triple<Double, Double, String>? {
        val r = Net.get("https://geocoding-api.open-meteo.com/v1/search?name=${Net.enc(city)}&count=1&language=en&format=json")
        val arr = JSONObject(r).optJSONArray("results") ?: return null
        if (arr.length() == 0) return null
        val o = arr.getJSONObject(0)
        return Triple(o.getDouble("latitude"), o.getDouble("longitude"), o.optString("name", city))
    }

    fun fetch(lat: Double, lon: Double, place: String): Report {
        val url = "https://api.open-meteo.com/v1/forecast?latitude=$lat&longitude=$lon" +
            "&current=temperature_2m,relative_humidity_2m,apparent_temperature,weather_code,wind_speed_10m" +
            "&daily=temperature_2m_max,temperature_2m_min,precipitation_probability_max&timezone=auto&forecast_days=1"
        val j = JSONObject(Net.get(url))
        val c = j.getJSONObject("current")
        val d = j.getJSONObject("daily")
        return Report(
            place, c.optDouble("temperature_2m"), c.optDouble("apparent_temperature"), c.optInt("relative_humidity_2m"),
            c.optInt("weather_code"), c.optDouble("wind_speed_10m"),
            d.getJSONArray("temperature_2m_max").optDouble(0), d.getJSONArray("temperature_2m_min").optDouble(0),
            d.optJSONArray("precipitation_probability_max")?.optInt(0, 0) ?: 0
        )
    }

    fun describe(code: Int, hindi: Boolean): String = when (code) {
        0 -> if (hindi) "आसमान साफ़ है" else "aasman saaf hai"
        1, 2 -> if (hindi) "हल्के बादल हैं" else "halke baadal hain"
        3 -> if (hindi) "बादल छाए हैं" else "baadal chhaaye hue hain"
        45, 48 -> if (hindi) "कोहरा है" else "kohra hai"
        51, 53, 55, 56, 57 -> if (hindi) "हल्की बूंदाबांदी हो रही है" else "halki boonda-baandi ho rahi hai"
        61, 63, 66, 80, 81 -> if (hindi) "बारिश हो रही है" else "baarish ho rahi hai"
        65, 67, 82 -> if (hindi) "तेज़ बारिश हो रही है" else "tez baarish ho rahi hai"
        71, 73, 75, 77, 85, 86 -> if (hindi) "बर्फ़ गिर रही है" else "barf gir rahi hai"
        95, 96, 99 -> if (hindi) "आंधी-तूफ़ान है" else "toofan aur bijli ka mausam hai"
        else -> if (hindi) "मौसम ठीक है" else "mausam theek hai"
    }

    fun speak(r: Report): String {
        val t = Math.round(r.temp)
        val f = Math.round(r.feels)
        return when (Prefs.replyStyle) {
            "hindi" -> "${r.place} में अभी $t डिग्री है, ${describe(r.code, true)}. महसूस $f डिग्री जैसा हो रहा है. आज ज़्यादा से ज़्यादा ${Math.round(r.max)} और कम से कम ${Math.round(r.min)} डिग्री, बारिश का चांस ${r.rainChance} प्रतिशत."
            "english" -> "In ${r.place} it's $t degrees right now, feels like $f. Today's high is ${Math.round(r.max)}, low ${Math.round(r.min)}, with a ${r.rainChance} percent chance of rain."
            else -> "${r.place} mein abhi $t degree hai, ${describe(r.code, false)}. Feel $f degree jaisa ho raha hai. Aaj max ${Math.round(r.max)}, min ${Math.round(r.min)} degree, baarish ka chance ${r.rainChance} percent."
        }
    }
}

object News {
    fun headlines(topic: String?, hindi: Boolean, limit: Int = 5): List<String> {
        val loc = if (hindi) "hl=hi&gl=IN&ceid=IN:hi" else "hl=en-IN&gl=IN&ceid=IN:en"
        val url = if (topic.isNullOrBlank()) "https://news.google.com/rss?$loc"
        else "https://news.google.com/rss/search?q=${Net.enc(topic)}&$loc"
        val xml = Net.get(url)
        val out = ArrayList<String>()
        val p = Xml.newPullParser()
        p.setInput(xml.reader())
        var inItem = false
        var ev = p.eventType
        while (ev != XmlPullParser.END_DOCUMENT && out.size < limit) {
            if (ev == XmlPullParser.START_TAG) {
                if (p.name == "item") inItem = true
                else if (inItem && p.name == "title") {
                    val title = p.nextText()
                    out.add(title.substringBeforeLast(" - ").trim())
                }
            } else if (ev == XmlPullParser.END_TAG && p.name == "item") inItem = false
            ev = p.next()
        }
        return out
    }
}
