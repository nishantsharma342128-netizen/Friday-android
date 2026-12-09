package com.nishant.jarvis.os

import android.content.Context
import com.nishant.jarvis.AiBrainRuntime
import com.nishant.jarvis.Err
import com.nishant.jarvis.FreeAi
import com.nishant.jarvis.Gemini
import com.nishant.jarvis.JsonFix
import com.nishant.jarvis.NetError
import com.nishant.jarvis.Prefs
import org.json.JSONObject

/**
 * v1.69 KarenAi — the ONE AI entry for Karen OS (and, via [raw], for the old one-shot Gemini call sites).
 *
 *  • [ask]: Gemini first (his key, [Gemini.raw] model walk), then the multi-provider router ([AiBrainRuntime]: Groq, OpenRouter,
 *    Mistral, keyless…) when Gemini has no key / quota / network / server trouble. Errors come back as [AiFailure] with a
 *    Hinglish line, never a silent empty string.
 *  • [askJson]: structured output through [JsonFix]; one strict retry when the first answer isn't JSON.
 *  • per-provider rate limit ([SecurityService.limiter]) so a loop can't burn his free quota;
 *  • every call is audit-logged (purpose, provider, sizes, time — never the prompt body) → per-workspace usage via [usageToday].
 *  • [raw]: drop-in for `Gemini.raw(...)` (same arguments, same exceptions) that adds the audit row — the migration path for
 *    existing call sites without changing their behaviour.
 */
object KarenAi {
    enum class Fail(val hi: String) {
        NO_AI("Koi AI set nahi hai — Settings mein Gemini key ya 🧠 AI Brain mein ek free key daalo."),
        BAD_KEY("AI key galat lag rahi hai — Settings mein key dobara paste karo."),
        QUOTA("Aaj ka free AI quota khatam — thodi der baad ya kal try karo, ya 🧠 AI Brain mein ek aur free key jodo."),
        RATE_LIMITED("Bahut jaldi-jaldi AI calls ho rahi thi — thoda ruk ke phir try karti hoon."),
        NETWORK("Internet / AI server tak nahi pahunch payi."),
        BAD_JSON("AI ka jawab samajh nahi aaya (JSON galat tha)."),
        EMPTY("AI ne khaali jawab diya.")
    }
    class AiFailure(val kind: Fail, val detail: String = "") : Exception(kind.name + (if (detail.isNotBlank()) ": $detail" else "")) { val hi get() = kind.hi }

    /** One AI provider. [complete] throws [AiFailure] (or anything — mapped to NETWORK). */
    interface Backend { val id: String; fun available(): Boolean; fun complete(system: String, user: String, maxTokens: Int, temperature: Double, json: Boolean): String }

    @Volatile private var app: Context? = null
    fun init(ctx: Context) { app = ctx.applicationContext ?: ctx }

    val geminiBackend = object : Backend {
        override val id = "gemini"
        override fun available() = Prefs.apiKey.isNotBlank()
        override fun complete(system: String, user: String, maxTokens: Int, temperature: Double, json: Boolean): String = try {
            Gemini.raw(system, user, Gemini.CHAT_MODELS, maxTokens, temperature, if (json) null else "low")
        } catch (e: NetError) { throw mapNet(e) }
    }
    val routerBackend = object : Backend {
        override val id = "router"
        override fun available() = app?.let { try { AiBrainRuntime.hasOthers(it) } catch (_: Throwable) { false } } ?: false
        override fun complete(system: String, user: String, maxTokens: Int, temperature: Double, json: Boolean): String {
            val c = app ?: throw AiFailure(Fail.NO_AI)
            return try { AiBrainRuntime.call(c, FreeAi.Role.CHAT, system, user, maxTokens, exclude = setOf("gemini")).text }
            catch (e: FreeAi.AllFailed) {
                val o = e.attempts.lastOrNull()?.outcome
                throw AiFailure(when (o) { FreeAi.Outcome.BAD_KEY -> Fail.BAD_KEY; FreeAi.Outcome.RATE, FreeAi.Outcome.DAILY, FreeAi.Outcome.CREDITS -> Fail.QUOTA; else -> Fail.NETWORK }, FreeAi.redact(e.message ?: ""))
            }
        }
    }
    /** Tests replace the chain. */
    @Volatile var backends: List<Backend> = listOf(geminiBackend, routerBackend)

    fun mapNet(e: NetError): AiFailure = when {
        e.code == -1 -> AiFailure(Fail.NO_AI)
        e.code == 401 || e.code == 403 -> AiFailure(Fail.BAD_KEY)
        e.code == 429 -> AiFailure(Fail.QUOTA, e.message ?: "")
        else -> AiFailure(Fail.NETWORK, "${e.code} ${e.message ?: ""}".take(120))
    }

    /** Should the next backend be tried after this failure? (BAD_JSON / EMPTY are retried by askJson, not by switching provider.) */
    fun fallThrough(f: Fail) = f == Fail.NO_AI || f == Fail.BAD_KEY || f == Fail.QUOTA || f == Fail.NETWORK

    data class Answer(val text: String, val provider: String, val ms: Long)

    /** Blocking. Throws [AiFailure]. */
    fun ask(purpose: String, system: String, user: String, maxTokens: Int = 1024, temperature: Double = 0.6, json: Boolean = false, workspaceId: Long? = null): Answer {
        if (!SecurityService.limiter("ai").tryAcquire()) { audit(purpose, "-", AuditLog.BLOCKED, "rate limited", workspaceId); throw AiFailure(Fail.RATE_LIMITED) }
        var last: AiFailure? = null
        val usable = backends.filter { try { it.available() } catch (_: Throwable) { false } }
        if (usable.isEmpty()) { audit(purpose, "-", AuditLog.ERROR, "no AI configured", workspaceId); throw AiFailure(Fail.NO_AI) }
        for (b in usable) {
            val t0 = KarenDb.now()
            try {
                val text = b.complete(system, user, maxTokens, temperature, json).trim()
                if (text.isEmpty()) throw AiFailure(Fail.EMPTY)
                val ms = KarenDb.now() - t0
                audit(purpose, b.id, AuditLog.OK, "in=${system.length + user.length} out=${text.length} ${ms}ms", workspaceId)
                return Answer(text, b.id, ms)
            } catch (f: AiFailure) {
                last = f
                audit(purpose, b.id, AuditLog.ERROR, f.kind.name + " " + f.detail, workspaceId)
                if (!fallThrough(f.kind)) throw f
            } catch (t: Throwable) {
                Err.log("KarenAi", t)
                last = AiFailure(Fail.NETWORK, t.javaClass.simpleName)
                audit(purpose, b.id, AuditLog.ERROR, "NETWORK ${t.javaClass.simpleName}", workspaceId)
            }
        }
        throw last ?: AiFailure(Fail.NO_AI)
    }

    /** Structured answer. [schemaHint] describes the JSON object wanted. One strict retry; then [Fail.BAD_JSON]. */
    fun askJson(purpose: String, system: String, user: String, schemaHint: String, maxTokens: Int = 1500, workspaceId: Long? = null): JSONObject {
        val sys = "$system\nReply with ONE JSON object only, no prose, no code fences. Shape: $schemaHint"
        val first = ask(purpose, sys, user, maxTokens, 0.2, json = true, workspaceId = workspaceId)
        JsonFix.obj(first.text)?.let { return it }
        val second = ask(purpose, "$sys\nYour previous reply was not valid JSON. Output ONLY the JSON object.", user, maxTokens, 0.0, json = true, workspaceId = workspaceId)
        return JsonFix.obj(second.text) ?: throw AiFailure(Fail.BAD_JSON)
    }

    /**
     * Drop-in for `Gemini.raw` used by the older one-shot call sites: identical call and exceptions; adds one audit row.
     * [purpose] names the feature ("browser", "studio", …).
     */
    fun raw(purpose: String, system: String, user: String, models: List<String>, maxTokens: Int = 1024, temperature: Double = 0.7, thinking: String? = "low", grounded: Boolean = false): String {
        val t0 = KarenDb.now()
        try {
            val out = Gemini.raw(system, user, models, maxTokens, temperature, thinking, grounded)
            audit(purpose, "gemini", AuditLog.OK, "in=${system.length + user.length} out=${out.length} ${KarenDb.now() - t0}ms", null)
            return out
        } catch (e: Exception) {
            audit(purpose, "gemini", AuditLog.ERROR, (if (e is NetError) "${e.code} " else "") + e.javaClass.simpleName, null)
            throw e
        }
    }

    /** AI calls today (all workspaces, or one). */
    fun usageToday(db: KarenDb, workspaceId: Long? = null): Int = AuditLog.countSince(db, startOfDay(KarenDb.now()), "ai_call", workspaceId)

    fun startOfDay(t: Long): Long = java.util.Calendar.getInstance().apply { timeInMillis = t; set(java.util.Calendar.HOUR_OF_DAY, 0); set(java.util.Calendar.MINUTE, 0); set(java.util.Calendar.SECOND, 0); set(java.util.Calendar.MILLISECOND, 0) }.timeInMillis

    private fun audit(purpose: String, provider: String, result: String, detail: String, workspaceId: Long?) {
        val db = KarenOs.dbOrNull() ?: return
        try {
            val ws = workspaceId ?: KarenOs.currentWorkspaceOrDefault()
            AuditLog.log(db, ws, AuditLog.KAREN, "ai_call", "$purpose · $provider", result, detail)
        } catch (t: Throwable) { Err.log("KarenAi", t) }
    }
}
