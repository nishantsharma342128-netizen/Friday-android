package com.nishant.jarvis

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.os.BatteryManager
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Locale

/**
 * v1.16 brain orchestration (Android side): every persona's general Q&A goes through [answer] —
 * cache → (live question? Google Search grounding → free DuckDuckGo/Wikipedia) → Gemini with per-persona context + long-term memory →
 * honest offline / quota fallbacks. Local commands (memory, maths, device info) cost 0 AI calls.
 */
object BrainEngine {
    @Volatile private var app: Context? = null
    fun init(ctx: Context) { app = ctx.applicationContext }
    private fun f(name: String): File? = app?.let { File(File(it.filesDir, "brain"), name) }

    val memory: LongMemory by lazy { LongMemory(f("memory.json")) }
    val convo: ConvoMemory by lazy { ConvoMemory(f("convo.json")) }
    val cache: AnswerCache by lazy { AnswerCache(f("cache.json")) }
    val meter: QuotaMeter by lazy { QuotaMeter(f("quota.json")) }

    /** Network for the free live-info chain (tests swap in a mock). */
    @Volatile var fetch: LiveInfo.Fetch = LiveInfo.Fetch { url -> Net.get(url) }
    /** Gemini call (tests swap in a mock): (question, extra, history, grounded) → reply. */
    @Volatile var gemini: (String, String, List<ConvoMemory.Turn>, Boolean) -> Gemini.Reply = { q, extra, hist, g -> Gemini.chat(q, extra, hist, g, meter) }
    @Volatile var hasKey: () -> Boolean = { Prefs.apiKey.isNotBlank() }

    enum class Src { CACHE, LOCAL, GEMINI, GROUNDED, FREE_SOURCE, NO_KEY, QUOTA, OFFLINE, ERROR, TOOL }
    /** v1.28: browser-UA GET for the live score/news sources (tests swap it). */
    /** v1.71: the default live fetcher — cricket then uses Karen's own HTTP + 60-second cache; tests swap in a fake. */
    val DEFAULT_LIVE_GET: (String) -> String = { ToolExec.get(it) }
    @Volatile var liveGet: (String) -> String = DEFAULT_LIVE_GET
    /** v1.28: Gemini with the tool list as function declarations (tests swap it): (question, extra, history, persona) → reply (may carry a call). */
    @Volatile var geminiTools: (String, String, List<ConvoMemory.Turn>, String) -> Gemini.Reply = { q, extra, hist, p -> Gemini.chat(q, extra, hist, false, meter, tools = ToolRouter.toolsBlock(p)) }
    /** v1.45: AI tool calling on EVERY provider (installed by the app in [ask]; null in unit tests → v1.28 behaviour). (question, persona) → decision. */
    @Volatile var hfTools: ((String, String) -> HfBrain.Decision?)? = null
    /** v1.45: plain chat without a Gemini key through the free router (Groq/OpenRouter/Mistral/…): (question, context) → (answer, "Groq · model"). */
    @Volatile var freeChat: ((String, String) -> Pair<String, String>?)? = null
    /** v1.57 "groq ko jarvis ka brain bna dena": true when a Groq key is saved (and ON) in AI Brain → chat + command
     *  understanding go to the free router (Groq first) and Gemini text is only the fallback, so Gemini's free limit is left
     *  for the Gemini voice. False (no Groq key, or unit tests) = exactly the v1.56 order. */
    @Volatile var groqFirst: () -> Boolean = { false }
    data class Result(val text: String, val src: Src, val note: String? = null, val call: ToolRouter.Call? = null, val spokenOverride: String? = null, val hf: HfBrain.Decision? = null) {
        /** What the voice says (long structured answers are shortened: "poora screen pe hai"). */
        val spoken: String get() = spokenOverride ?: SpeakShort.of(text.substringBefore("\n\n🔎").trim())
    }

    fun inChat(persona: String) = try { convo.recent(persona) } catch (_: Throwable) { false }
    private fun boss() = try { if (Prefs.callBoss) "Boss" else Prefs.userName.ifBlank { "Boss" } } catch (_: Throwable) { "Boss" }
    private fun name() = try { Prefs.userName.ifBlank { "Nishant" } } catch (_: Throwable) { "Nishant" }
    private fun memoryOn() = try { Prefs.memoryOn } catch (_: Throwable) { true }

    /** Context block for the system prompt: battery + what he told us to remember + older-chat summary + colleagues' recent turns. */
    fun extra(persona: String, battery: Int, q: String = ""): String = listOf(
        if (battery >= 0) "Phone battery: $battery%." else "",
        if (memoryOn()) BrainPrompt.aboutBlock(name(), (if (q.isNotBlank()) J1MemStore.block(q) else null) ?: memory.promptBlock()) else "",
        J1Voice.promptLine(),
        BrainPrompt.summaryBlock(convo.summary(persona)),
        BrainPrompt.sharedBlock(convo.shared(persona))).filter { it.isNotBlank() }.joinToString("\n")

    /** Blocking (run off the main thread). Pure apart from the swappable [gemini]/[fetch]; unit-tested with mocks. */
    fun answer(q: String, persona: String, battery: Int = -1): Result {
        val b = boss()
        val live = LiveInfo.needsLive(q)
        val follow = AnswerCache.isFollowUp(q)
        val style = try { Prefs.replyStyle } catch (_: Throwable) { "hinglish" }
        val key = AnswerCache.key(persona, q, if (memoryOn()) memory.version else -1, style)
        // v1.62 (voice audit fix 8): a request ("X karo / bana do / bhejo") never gets an old cached chat reply — the tool picker below sees it first
        val request = try { ToolRouter.looksLikeRequest(q) } catch (_: Throwable) { false }
        if (!follow && !live && !request) cache.get(key)?.let { return Result(it, Src.CACHE, "♻️ Pehle ka jawab (0 AI calls)") }
        Calc.answer(q)?.let { return Result(it, Src.LOCAL) }
        if (MarketRates.query(q)) try { MarketRates.answer(q, fetch::get)?.let { return Result(it, Src.FREE_SOURCE, "Live rate, 60-second cache") } } catch (_: Exception) { /* existing live lookup follows */ }
        if (CricbuzzLive.query(q)) try { val a = CricketLive.fetch(q, liveGet.takeIf { it !== DEFAULT_LIVE_GET });   // v1.71: CricketData.org (key) → Cricinfo RSS, no Cricbuzz scraping
            if (a.ok) return Result(a.text, Src.FREE_SOURCE, "Live score (${a.source})", spokenOverride = a.spoken) } catch (_: Exception) { /* existing live lookup follows (it never states a score it didn't read) */ }
        // v1.45: the AI picks features through ANY provider he has a key for (Groq / OpenRouter / Mistral / Gemini / Custom / keyless)
        val hfT = hfTools
        // v0.9.4: Groq is the brain for coding / website / app-dev requests only; plain chat goes to Gemini (GroqRoute)
        val coding = GroqRoute.isCoding(q)
        val groq = hasKey() && coding && (try { groqFirst() } catch (_: Throwable) { false })   // v1.57: Groq = brain, Gemini text = fallback
        app?.let { MicDiag.init(it); MicDiag.note("route", "chat=${if (groq) "groq" else "gemini"} · coding=$coding · groqKeyOn=${try { groqFirst() } catch (_: Throwable) { false }}") }
        if (hfT != null && !live && q != HandsFree.noAiFor && (ToolRouter.looksLikeRequest(q) || !hasKey())) {
            val d = try { hfT(q, persona) } catch (_: Throwable) { null }
            if (d != null && d.calls.isNotEmpty()) return Result("🛠️ " + d.calls.joinToString(" → ") { HfTools.byId(it.tool)?.title ?: it.tool }, Src.TOOL, "🔀 ${d.provName} ne feature chuna", hf = d)
            if (d != null && (!hasKey() || groq) && !d.say.isNullOrBlank()) { convo.add(persona, q, d.say); return Result(d.say, Src.FREE_SOURCE, "🤖 ${d.provName} · free AI") }
        }
        if (!hasKey() || groq) freeChat?.let { fc ->
            // live question with Groq as brain: a free web lookup feeds it; nothing found → Gemini (Google Search) below as before
            val sn = if (groq && live) safeLookup(q) else null
            if (groq && live && sn == null) return@let
            val a = try { fc(q, extra(persona, battery, q) + (if (sn != null) "\n" + LiveInfo.promptBlock(sn) else "")) } catch (_: Throwable) { null }
            if (a != null && a.first.isNotBlank()) {
                convo.add(persona, q, a.first)
                val src = if (sn != null) "\n\n🔎 ${sn.source}" + (if (sn.url.isNotBlank()) " · " + sn.url else "") else ""
                if (groq && !follow && !live) cache.put(key, a.first, false)
                return Result(a.first + src, Src.FREE_SOURCE, "🤖 ${a.second} · free AI")
            }
            // Groq busy / limit / error → Gemini text (the v1.56 path) answers below
        }
        if (!hasKey()) {
            val sn = if (LiveInfo.isLookup(q)) safeLookup(q) else null
            return if (sn != null) Result(LiveInfo.direct(sn), Src.FREE_SOURCE, "Gemini key nahi hai, free source se jawab")
            else Result("$b, aise sawaalon ke liye Gemini key chahiye (free hai). Settings mein key daalo: aistudio.google.com par Get API key. Tab tak time, calculator, battery aur 'yaad rakhna' bina key ke chalte hain.", Src.NO_KEY)
        }
        val ex = extra(persona, battery, q)
        val hist = convo.turns(persona)
        try {
            var reply: Gemini.Reply? = null
            var snippet: LiveInfo.Snippet? = null
            val webOn = try { Prefs.webSearch } catch (_: Throwable) { true }
            if (live && webOn && !meter.groundingDead) {
                reply = try { gemini(q, ex, hist, true) } catch (e: NetError) { if (e.code == Gemini.NO_GROUNDING) null else throw e }
            }
            if (reply == null) {
                if (live) snippet = safeLookup(q)
                val ex2 = when {
                    snippet != null -> ex + "\n" + LiveInfo.promptBlock(snippet)
                    live -> ex + "\nLIVE INFO: none (free web lookup found nothing). If this needs today's data, say honestly that you can't confirm the latest and answer only what you know for sure."
                    else -> ex
                }
                reply = if (!live && hfT == null && ToolRouter.looksLikeRequest(q)) {
                    val r = try { geminiTools(q, ex2, hist, persona) } catch (_: Exception) { null }   // any failure → the normal chat call (its errors are handled below)
                    if (r?.call != null) return Result("🛠️ ${ToolBook.byId(r.call.tool)?.title ?: r.call.tool}", Src.TOOL, null, r.call)
                    r ?: gemini(q, ex2, hist, false)
                } else gemini(q, ex2, hist, false)
            }
            var text = reply.text.trim()
            val srcLine = when {
                reply.grounded && reply.sources.isNotEmpty() -> "\n\n🔎 Google Search: " + reply.sources.joinToString(", ")
                reply.grounded -> "\n\n🔎 Google Search"
                snippet != null -> "\n\n🔎 ${snippet.source}" + (if (snippet.url.isNotBlank()) " · " + snippet.url else "")
                else -> ""
            }
            convo.add(persona, q, text)
            text += srcLine
            if (!follow) cache.put(key, text, live)
            return Result(text, if (reply.grounded) Src.GROUNDED else Src.GEMINI)
        } catch (e: NetError) {
            return when (e.code) {
                429 -> {
                    val sn = if (LiveInfo.isLookup(q)) safeLookup(q) else null
                    if (sn == null && GeminiErr.isPerMinute(e.message)) return Result("Gemini abhi busy hai (1 minute ki free limit), $b. 1 minute ruk ke dobara pucho.", Src.ERROR)
                    if (sn != null) Result(LiveInfo.direct(sn, "Aaj ka free Gemini quota khatam hai, $b, par"), Src.FREE_SOURCE)
                    else Result("Aaj ka free Gemini quota khatam ho gaya, $b. Reset ${meter.resetIst()} ke aas paas. Tab tak time, date, calculator, battery aur memory wale kaam bina AI ke chalenge.", Src.QUOTA)
                }
                -1 -> Result("Gemini key abhi nahi daali hai, $b. ${GeminiErr.KEY_HELP}. Tab tak time, calculator, battery, memory, mausam aur score bina AI ke chalenge.", Src.ERROR)
                401 -> Result("Gemini API key galat lag rahi hai, $b. ${GeminiErr.KEY_HELP}, dobara paste karo.", Src.ERROR)
                else -> Result("AI se abhi jawab nahi aaya (${e.code}), $b. Thodi der baad dobara pucho.", Src.ERROR)
            }
        } catch (e: Exception) {
            return Result("Internet nahi mil raha, $b, isliye AI se nahi puch paya. Bina internet ke ye chalega: time, date, calculator, battery, aur 'kya yaad hai mere baare mein'.", Src.OFFLINE)
        }
    }

    private fun safeLookup(q: String): LiveInfo.Snippet? = try { LiveInfo.lookup(q, fetch) } catch (_: Exception) { null }

    // ------------------------------------------------------------------ the app side
    /** Cmd.Ai → speaks the short version, shows the full (markdown-rendered) answer. */
    fun ask(ctx: Context, text: String, display: String? = null) {
        init(ctx)
        HfHooks.install(ctx)   // v1.45
        if (display != null) Assistant.addLog("SYS", display)
        val persona = Prefs.persona
        val battery = try { (ctx.getSystemService(Context.BATTERY_SERVICE) as BatteryManager).getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) } catch (_: Exception) { -1 }
        Assistant.thinking(true)
        Assistant.io.execute {
            val r = try { answer(text, persona, battery) } catch (e: Exception) { Result(VoiceFlow.AI_FALLBACK, Src.ERROR) }   // v1.50: plain reason, never silence
            Assistant.thinking(false)
            r.hf?.let { d -> Assistant.post { Assistant.addLog("SYS", r.text + " (AI ne feature chuna · ${d.provName})"); HandsFree.runDecision(ctx, d, text) }; return@execute }
            val call = r.call
            if (call != null) { Assistant.post { Assistant.addLog("SYS", r.text + " (AI ne feature chuna)"); ToolExec.run(ctx, call) }; return@execute }
            // v1.67.1 (his "Isha ne suna par kiya nahi bol diya ki ho gya"): chat has no hands — a reply that claims a phone action is done, when no
            // tool ran, never reaches him. The local command parser gets one more look; else he hears the honest line.
            val honest = try { HonestGuard.fix(text, r.text, boss()) } catch (_: Throwable) { null }
            if (honest != null) {
                val local = try { CommandParser.parse(text) } catch (_: Throwable) { null }
                if (local != null && local !is Cmd.Ai && local !is Cmd.Empty && local !is Cmd.Type && local !is Cmd.Tap && local !is Cmd.WebSearch) {
                    Assistant.post { Assistant.addLog("SYS", "🛡️ AI ne bina kaam kiye 'ho gaya' bola tha — asli command chala rahi hoon"); Actions.execute(local, text) }
                } else deliver(Result(honest, Src.LOCAL, "🛡️ AI ka 'ho gaya' roka (koi tool nahi chala)"))
                return@execute
            }
            deliver(r)
            if (r.src == Src.GEMINI || r.src == Src.GROUNDED) meter.hint(Gemini.CHAT_MODELS)?.let { Assistant.addLog("SYS", it) }
        }
    }

    fun deliver(r: Result) {
        r.note?.let { Assistant.addLog("SYS", it) }
        Assistant.addLog(Persona.name, r.text)
        Assistant.say(VoiceFlow.spokenOrFallback(r.spoken, r.text), log = false)   // v1.50: an empty answer is never silence
    }

    private fun she() = Persona.isFriday || Persona.isEdith

    fun remember(fact: String) {
        val f = memory.add(fact)
        val b = boss()
        val line = if (Masti.active) "Yaad rakh liya, $b: ${f.text}. Aapki har baat yaad rehti hai mujhe 😉" else "Yaad rakh liya, $b: ${f.text}."
        Assistant.say(line)
    }

    fun recall() {
        val list = memory.all(); val b = boss()
        if (list.isEmpty()) { Assistant.say(memory.recallText(b)); return }
        Assistant.addLog(Persona.name, memory.recallText(b))
        Assistant.say("Mujhe aapke baare mein ${list.size} baatein yaad hain, $b. Jaise: ${list.last().text}. Baaki screen pe hain, aur Settings, Memory mein delete kar sakte ho.", log = false)
    }

    fun forget(what: String) {
        val b = boss()
        if (what == "*") {
            val n = memory.size
            if (n == 0) { Assistant.say("Memory pehle se khaali hai, $b."); return }
            // v1.53: deleting every memory is an ASK action (RiskPolicy.DELETE) unless he said "hamesha" for deletes before
            if (!RiskPolicy.shouldAsk(RiskPolicy.Act.DELETE, true)) { memory.clear(); Assistant.say("Ho gaya, saari $n yaadein delete."); return }
            Assistant.say("Saari $n yaadein delete kar ${if (she()) "doon" else "doon"}? Haan ya na bolo.") {
                Assistant.pendingFollowUp = { ans ->
                    if (RiskPolicy.onAnswer(RiskPolicy.Act.DELETE, ans) || Regex("\\b(?:haan|han|ha|yes|ok|okay|kar do|delete|bilkul|theek)\\b").containsMatchIn(ans.lowercase(Locale.ROOT))) { memory.clear(); Assistant.say("Ho gaya, saari yaadein delete. Nayi shuruaat, $b.") }
                    else Assistant.say("Theek hai, kuch delete nahi kiya.")
                }
                Assistant.listenNow()
            }
            return
        }
        val gone = memory.forget(what)
        if (gone.isEmpty()) Assistant.say("Aisa kuch yaad nahi tha, $b. Settings, Memory mein poori list dekh sakte ho.")
        else Assistant.say("Theek hai, bhool ${if (she()) "gayi" else "gaya"}: " + gone.joinToString(", ") { it.text } + ".")
    }

    fun maths(text: String) {
        val a = Calc.answer(text)
        if (a == null) { ask(app ?: return, text); return }
        Assistant.say(a)
    }

    /** Local device info (0 AI calls). */
    fun deviceInfo(ctx: Context): String {
        val am = ctx.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        val mi = ActivityManager.MemoryInfo().also { am?.getMemoryInfo(it) }
        val st = try { StatFs(Environment.getDataDirectory().path) } catch (_: Exception) { null }
        fun gb(b: Long) = String.format(Locale.ENGLISH, "%.1f", b / 1_073_741_824.0)
        val bat = try { (ctx.getSystemService(Context.BATTERY_SERVICE) as BatteryManager).getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) } catch (_: Exception) { -1 }
        val model = (Build.MANUFACTURER.replaceFirstChar { it.uppercase() } + " " + Build.MODEL).trim()
        val sb = StringBuilder("Aapka phone $model hai, Android ${Build.VERSION.RELEASE}.")
        if (mi.totalMem > 0) sb.append(" RAM ${gb(mi.totalMem)} GB, abhi ${gb(mi.availMem)} GB free.")
        if (st != null) sb.append(" Storage ${gb(st.totalBytes)} GB mein se ${gb(st.availableBytes)} GB khaali.")
        if (bat >= 0) sb.append(" Battery $bat%.")
        return sb.toString()
    }

    /** "is photo mein kya hai": over another app → the photo on screen (screen analysis); in the app → pick from gallery / camera. */
    fun imageAsk(ctx: Context, question: String, camera: Boolean) {
        if (!camera && Assistant.overlayActive) { PowerPack.analyzeScreen(question); return }
        val i = Intent(ctx, ImageAskActivity::class.java).putExtra(ImageAskActivity.EXTRA_Q, question).putExtra(ImageAskActivity.EXTRA_SOURCE, if (camera) "camera" else "gallery")
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val line = if (camera) "Camera khol raha hoon, photo lo, phir batata hoon." else "Photo chuno, main dekh ke batata hoon."
        Assistant.say(if (she()) line.replace("raha hoon", "rahi hoon").replace("batata", "batati") else line)
        try { ctx.startActivity(i) } catch (_: Exception) { Assistant.say("Photo wali screen nahi khul payi.") }
    }

    // ------------------------------------------------------------------ vision (photo Q&A)
    fun visionBody(system: String, jpg: ByteArray, turns: List<Pair<String, String>>, question: String): JSONObject {
        val contents = JSONArray()
        turns.forEachIndexed { k, (q, a) ->
            val parts = JSONArray()
            if (k == 0) parts.put(JSONObject().put("inline_data", JSONObject().put("mime_type", "image/jpeg").put("data", Base64.encodeToString(jpg, Base64.NO_WRAP))))
            parts.put(JSONObject().put("text", q))
            contents.put(JSONObject().put("role", "user").put("parts", parts))
            contents.put(JSONObject().put("role", "model").put("parts", JSONArray().put(JSONObject().put("text", a))))
        }
        val last = JSONArray()
        if (turns.isEmpty()) last.put(JSONObject().put("inline_data", JSONObject().put("mime_type", "image/jpeg").put("data", Base64.encodeToString(jpg, Base64.NO_WRAP))))
        last.put(JSONObject().put("text", question))
        contents.put(JSONObject().put("role", "user").put("parts", last))
        return JSONObject().put("system_instruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", system))))
            .put("contents", contents).put("generationConfig", JSONObject().put("maxOutputTokens", 1500).put("temperature", 0.5))
    }

    fun visionSystem(): String {
        val n = name()
        val who = "Karen, $n's personal AI assistant (the only assistant in this app)"
        return "You are $who on his Android phone. ${Persona.promptLine()} He sent you a photo (from gallery or camera). Look carefully and answer his question about it: identify objects, people's actions (never guess identities of real people), text in the image (read it exactly), maths/homework (solve step by step), screenshots, products, plants, food, places. " +
            (if (Prefs.callBoss) "Address him as Boss. " else "") +
            "Reply in casual Hinglish (Roman script) unless he writes English. Start with a 1-2 sentence direct answer (spoken aloud), then short bullets only if useful. If something is unclear in the photo, say so honestly.\n" +
            (if (memoryOn()) BrainPrompt.aboutBlock(n, memory.promptBlock(400)) else "")
    }

    /** Gemini vision through the free-model walk (429 → next model). Blocking. */
    fun vision(jpg: ByteArray, turns: List<Pair<String, String>>, question: String): String {
        if (Prefs.apiKey.isBlank()) throw NetError(-1, "no key")
        val body = visionBody(visionSystem(), jpg, turns, question)
        var last: Exception = NetError(0, "failed"); var quota = false
        for (m in EdithGen.models("auto")) {
            try {
                val r = Net.postJson("https://generativelanguage.googleapis.com/v1beta/models/$m:generateContent", body, mapOf("x-goog-api-key" to Prefs.apiKey), 60_000)
                val parts = JSONObject(r).getJSONArray("candidates").getJSONObject(0).getJSONObject("content").getJSONArray("parts")
                val t = (0 until parts.length()).filter { !parts.getJSONObject(it).optBoolean("thought") }.joinToString("") { parts.getJSONObject(it).optString("text") }.trim()
                if (t.isNotBlank()) { meter.call(m); return t }
            } catch (e: NetError) { last = e; if (e.code == 401 || e.code == 403) throw e; if (e.code == 429) { quota = true; if (!GeminiErr.isPerMinute(e.message)) meter.quota(m) } } catch (e: Exception) { last = e }
        }
        if (quota) throw (last as? NetError)?.takeIf { it.code == 429 } ?: NetError(429, "quota")
        throw last
    }
}
