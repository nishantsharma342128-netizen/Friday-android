package com.nishant.jarvis

import android.os.Handler
import android.os.Looper
import android.webkit.JavascriptInterface
import org.json.JSONObject
import java.util.Locale
import kotlin.concurrent.thread

/**
 * v1.22 AI-powered web apps by EDITH. Starters in assets/edith_templates/ai_<id>/ (index.html + style.css + ai.js + app.js), all
 * calling Gemini REST from the page with a key the END USER types (kept in their own localStorage). Nishant's key is NEVER written
 * into generated code or exports: [redact] scrubs every ZIP / Android project; the in-app preview answers through [EdithAiBridge]
 * (native call with his key; the page never sees the key).
 */
object EdithAiApps {
    val ALL = listOf(
        EdithTemplates.T("ai_chatbot", "🤖", "AI Chatbot", "Apna persona wala chatbot (naam + kaam)",
            "AI chatbot web app with a configurable persona (name + role) and chat history, using the shared ai.js Gemini helper."),
        EdithTemplates.T("ai_summarizer", "📝", "Notes Summarizer", "Notes paste → bullets / exam notes",
            "Notes summarizer web app: paste notes, choose bullets / 3-line / exam notes, AI summary with copy button."),
        EdithTemplates.T("ai_quiz", "❓", "AI Quiz Generator", "Koi bhi topic → MCQ quiz + score",
            "AI quiz generator: topic, count, level → multiple-choice quiz with score and explanations."),
        EdithTemplates.T("ai_caption", "✍️", "Caption + Hashtags", "Insta/YT captions + hashtag sets",
            "Caption and hashtag writer: topic, platform, tone → 3 English captions + broad/niche/micro hashtags with copy buttons."),
        EdithTemplates.T("ai_image", "🎨", "AI Image Maker", "Free image (Pollinations) + AI prompt",
            "AI image maker: prompt + style → image from the free Pollinations URL, optional Gemini prompt improver."),
        EdithTemplates.T("ai_translator", "🌐", "AI Translator", "Hindi/English/… + pronunciation",
            "AI translator: text + target language + style → translation with Roman pronunciation."))

    fun byId(id: String) = ALL.firstOrNull { it.id == id }

    private val WANTS = Regex("(?i)\\b(?:chat ?bot|chatgpt jaisa|ai (?:wala|wali|wale|se|ke saath|powered|feature)|with ai|ai inside|andar ai|gemini|summari[sz]e|summar(?:y|izer)|quiz generator|caption (?:generator|writer)|hashtag generator|image (?:generator|maker)|ai image|translator|translate karne|ai assistant|ai tutor)\\b")
    fun wantsAi(request: String) = WANTS.containsMatchIn(request)

    /** "ai chatbot bana do" / "notes summarizer" → a starter (short asks only, like EdithTemplates.match). */
    fun match(request: String): EdithTemplates.T? {
        val t = request.lowercase(Locale.ROOT)
        if (t.split(Regex("\\s+")).size > 8) return null
        return when {
            Regex("chat ?bot").containsMatchIn(t) -> byId("ai_chatbot")
            Regex("summar").containsMatchIn(t) -> byId("ai_summarizer")
            Regex("quiz (?:generator|maker)|ai quiz").containsMatchIn(t) -> byId("ai_quiz")
            Regex("caption|hashtag").containsMatchIn(t) -> byId("ai_caption")
            Regex("image (?:generator|maker)|ai image|photo generator").containsMatchIn(t) -> byId("ai_image")
            Regex("translat").containsMatchIn(t) -> byId("ai_translator")
            else -> null
        }
    }

    /** Extra rules for EDITH's build/edit prompt when the app has AI inside. */
    const val PROMPT_ADDON = """
AI INSIDE THE APP (this request needs AI features)
- Call Gemini REST from the page: POST https://generativelanguage.googleapis.com/v1beta/models/gemini-flash-latest:generateContent with header x-goog-api-key.
- The API key belongs to the END USER: show a small "API key" button (SVG key icon, no emoji) + modal; save the key ONLY in localStorage (key name "gemini_key"); link https://aistudio.google.com/apikey. NEVER write any real key, placeholder like AIza..., or Nishant's key into the code.
- Before calling fetch, check `window.JarvisAI` (the JARVIS preview bridge): if it exists call `JarvisAI.ask(requestId, model, JSON.stringify(body))` and receive the raw Gemini JSON in `window.__jarvisAiDone(requestId, ok, text, httpCode)`; otherwise use fetch with the user's key. (Simplest: create ai.js with this logic and use it everywhere.)
- Handle errors in Hinglish: no key → open the key modal; 429 → "free limit khatam, thodi der baad"; 400/403 → "key galat".
- Images: use the free https://image.pollinations.ai/prompt/<encoded prompt>?width=1024&height=1024&nologo=true URL (no key).
- Never claim the AI is alive or human."""

    private val GOOGLE_KEY = Regex("AIza[0-9A-Za-z_\\-]{30,45}")
    /** Scrub API keys (Google AIza… pattern + his own key verbatim) from any exported text. */
    fun redact(text: String, ownKey: String = ""): String {
        var t = text
        if (ownKey.length >= 16) t = t.replace(ownKey, "")
        return GOOGLE_KEY.replace(t, "")
    }
    fun containsKey(text: String, ownKey: String = ""): Boolean = GOOGLE_KEY.containsMatchIn(text) || (ownKey.length >= 16 && text.contains(ownKey))
    fun ownKey(): String = try { Prefs.apiKey } catch (_: Throwable) { "" }

    val MODEL_OK = Regex("^[a-z0-9][a-z0-9.\\-]{2,60}$")
}

/**
 * JS → app bridge, added ONLY to the in-app preview WebView (EdithActivity), never to EdithRunActivity, exports or the 127.0.0.1
 * server. The page sends a Gemini request body; the app adds his key natively and returns the raw response — the key never enters
 * the page. Rate-limited (1 call / 3 s, 40 per preview session), body ≤ 60 KB, model name validated, only from https://edith.preview/.
 */
class EdithAiBridge(private val pageOk: () -> Boolean, private val deliver: (String) -> Unit,
                    private val key: () -> String = { EdithAiApps.ownKey() },
                    private val post: (String, JSONObject, String) -> String = { url, body, k -> Net.postJson(url, body, mapOf("x-goog-api-key" to k), timeoutMs = 45_000) }) {
    @Volatile private var lastAt = 0L
    @Volatile var calls = 0; private set
    private val main = Handler(Looper.getMainLooper())

    fun js(id: String, ok: Boolean, text: String, code: Int): String =
        "window.__jarvisAiDone&&window.__jarvisAiDone(" + JSONObject.quote(id) + "," + ok + "," + JSONObject.quote(text) + "," + code + ")"

    /** Pure decision (unit-tested): null = allowed, else (code, Hinglish reason). */
    fun check(id: String, model: String, body: String, now: Long): Pair<Int, String>? = when {
        !pageOk() -> 403 to "Ye bridge sirf Friday preview ke liye hai."
        !Regex("^[A-Za-z0-9_-]{1,24}$").matches(id) -> 400 to "bad id"
        !EdithAiApps.MODEL_OK.matches(model) -> 400 to "Model ka naam galat hai."
        body.length > 60_000 -> 413 to "Request bahut badi hai."
        calls >= 40 -> 429 to "Preview mein AI ki limit (40) poori — page reload karo."
        now - lastAt < 3000 -> 429 to "Thoda ruko (3 sec), free limit bachane ke liye."
        key().isBlank() -> 401 to "Friday mein Gemini key nahi hai — Settings mein daalo, ya page ke 🔑 mein apni key."
        else -> null
    }

    @JavascriptInterface fun ask(id: String, model: String, body: String) {
        val now = System.currentTimeMillis()
        check(id, model, body, now)?.let { (code, why) -> main.post { deliver(js(id, false, why, code)) }; return }
        lastAt = now; calls++
        thread(name = "edith-ai-bridge") {
            val out = try {
                val req = JSONObject(body)
                val resp = post("https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent", req, key())
                js(id, true, resp, 200)
            } catch (e: NetError) { js(id, false, GeminiErr.hinglish(e), e.code) } catch (e: Exception) { js(id, false, "AI request fail: ${e.message ?: "error"}", 0) }
            main.post { deliver(out) }
        }
    }
    @JavascriptInterface fun available(): Boolean = pageOk()
}
