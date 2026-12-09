package com.nishant.jarvis.os

import android.content.Context
import android.content.SharedPreferences
import com.nishant.jarvis.Err
import com.nishant.jarvis.FreeAi
import com.nishant.jarvis.SecretPrefs

/**
 * v1.69 Karen OS SecurityService:
 *  • one encrypted secret store (the v1.68 [SecretPrefs] EncryptedSharedPreferences) for every OS secret — the AutoManage
 *    GitHub PAT and the AutoCut site admin key move here from plain prefs (one-time, idempotent migration);
 *  • [redact] for anything that is logged, audited or shown (keys, tokens, `?k=` query secrets);
 *  • a per-provider token-bucket [RateLimiter];
 *  • the `connection` registry: each integration is `connected | awaiting_connection | error` and stores only the NAME of its
 *    secret ([Connection.secretRef]) — never the secret itself.
 */
object SecurityService {
    /** OS secret names inside the encrypted store. */
    const val AM_ADMIN_KEY = "am_admin_key"
    const val AM_GH_TOKEN = "am_gh_token"
    /** AutoManage's old plain prefs file and its secret keys → new names. */
    const val AM_PREFS = "friday_auto_manage_v095"
    val AM_MOVES = mapOf("admin_key" to AM_ADMIN_KEY, "gh_token" to AM_GH_TOKEN)

    @Volatile private var store: SharedPreferences? = null
    /** Tests: inject a plain SharedPreferences as the "encrypted" store. */
    fun useStoreForTests(sp: SharedPreferences?) { store = sp }

    /** The encrypted store (plain fallback only when the keystore is unavailable — same rule as v1.68 API keys). Migrates once. */
    fun secure(ctx: Context): SharedPreferences = store ?: synchronized(this) {
        store ?: run {
            val app = ctx.applicationContext ?: ctx
            val s = SecretPrefs.open(app, app.getSharedPreferences("jarvis", Context.MODE_PRIVATE))
            store = s
            try { migratePlain(app.getSharedPreferences(AM_PREFS, Context.MODE_PRIVATE), s) } catch (t: Throwable) { Err.log("SecurityService", t) }
            s
        }
    }
    fun isEncrypted(): Boolean = SecretPrefs.encrypted

    fun secret(ctx: Context, name: String): String = try { secure(ctx).getString(name, "")?.trim().orEmpty() } catch (t: Throwable) { Err.log("SecurityService", t); "" }
    fun setSecret(ctx: Context, name: String, value: String) {
        val v = value.trim()
        val e = secure(ctx).edit()
        if (v.isEmpty()) e.remove(name) else e.putString(name, v)
        e.apply()
        // the plain copy must never come back (e.g. an old screen writing the old key)
        try { ctx.getSharedPreferences(AM_PREFS, Context.MODE_PRIVATE).edit().apply { AM_MOVES.forEach { (old, new) -> if (new == name) remove(old) } }.apply() } catch (t: Throwable) { Err.log("SecurityService", t) }
    }
    fun allSecrets(ctx: Context): List<String> = try { AM_MOVES.values.map { secret(ctx, it) }.filter { it.length >= 8 } } catch (_: Throwable) { emptyList() }

    /**
     * Moves AutoManage's plain-text secrets into [to]. Idempotent: a value already in [to] wins; the plain copy is always removed.
     * Returns how many plain secrets were found (0 on the second run).
     */
    fun migratePlain(from: SharedPreferences, to: SharedPreferences): Int {
        if (from === to) return 0
        var n = 0
        val e = to.edit(); val r = from.edit()
        for ((old, new) in AM_MOVES) {
            val v = from.getString(old, null) ?: continue
            n++
            if (v.isNotBlank() && to.getString(new, "").isNullOrBlank()) e.putString(new, v.trim())
            r.remove(old)
        }
        if (n > 0) { e.commit(); r.commit() }
        return n
    }

    // ------------------------------------------------------------------ redaction
    private val EXTRA = listOf(
        Regex("(?:ghp|gho|ghu|ghs|ghr)_[0-9A-Za-z]{20,}"),
        Regex("github_pat_[0-9A-Za-z_]{20,}"),
        Regex("xox[abpr]-[0-9A-Za-z-]{10,}"),
        Regex("\\b\\d{6,12}:[A-Za-z0-9_-]{30,}\\b"),                                   // Telegram bot token
        Regex("(?i)([?&](?:k|key|api_key|apikey|token|access_token|secret|password)=)[^&\\s\"']+")
    )
    /** Never log / audit / show a secret. Masks [known] values, key-shaped strings (FreeAi rules) and secret query params. */
    fun redact(s: String?, known: Collection<String> = emptyList()): String {
        if (s.isNullOrEmpty()) return ""
        var t = FreeAi.redact(s, known)
        for (r in EXTRA) t = r.replace(t) { m -> if (m.groupValues.size > 1 && m.groupValues[1].isNotEmpty()) m.groupValues[1] + "••••" else "••••" }
        return t
    }

    // ------------------------------------------------------------------ rate limiting
    /** Token bucket: [capacity] calls, refilled at [perMinute] per minute. Thread-safe; clock injectable for tests. */
    class RateLimiter(val capacity: Int, val perMinute: Double, private val now: () -> Long = { KarenDb.now() }) {
        private var tokens = capacity.toDouble()
        private var last = now()
        @Synchronized fun tryAcquire(): Boolean { refill(); return if (tokens >= 1.0) { tokens -= 1.0; true } else false }
        /** ms until the next call is allowed (0 = now). */
        @Synchronized fun waitMs(): Long { refill(); return if (tokens >= 1.0) 0L else ((1.0 - tokens) / (perMinute / 60_000.0)).toLong().coerceAtLeast(1L) }
        private fun refill() { val t = now(); val dt = (t - last).coerceAtLeast(0L); last = t; tokens = minOf(capacity.toDouble(), tokens + dt * perMinute / 60_000.0) }
    }
    private val limiters = HashMap<String, RateLimiter>()
    /** Default buckets per provider (generous enough for normal use, stops runaway loops). */
    fun limiter(provider: String): RateLimiter = synchronized(limiters) {
        limiters.getOrPut(provider) { when (provider) { "gemini", "ai" -> RateLimiter(20, 30.0); "github" -> RateLimiter(30, 60.0); else -> RateLimiter(10, 20.0) } }
    }
    fun resetLimitersForTests() = synchronized(limiters) { limiters.clear() }

    // ------------------------------------------------------------------ connections
    data class Connection(val id: Long, val workspaceId: Long, val provider: String, val label: String, val status: String,
                          val lastOkAt: Long?, val lastError: String?, val secretRef: String?)
    const val CONNECTED = "connected"; const val AWAITING = "awaiting_connection"; const val ERROR = "error"

    fun upsertConnection(db: KarenDb, workspaceId: Long, provider: String, label: String, status: String, secretRef: String?, error: String? = null) {
        val now = KarenDb.now()
        val w = db.writableDatabase
        val ok = if (status == CONNECTED) now else null
        val n = w.update("connection", cv("account_label" to label, "status" to status, "secret_ref" to secretRef, "last_error" to error?.let { redact(it) }, "updated_at" to now)
            .apply { if (ok != null) put("last_ok_at", ok) }, "workspace_id=? AND provider=?", arrayOf(workspaceId.toString(), provider))
        if (n == 0) w.insert("connection", null, cv("workspace_id" to workspaceId, "provider" to provider, "account_label" to label, "status" to status, "secret_ref" to secretRef,
            "last_error" to error?.let { redact(it) }, "last_ok_at" to ok, "created_at" to now, "updated_at" to now))
    }
    fun connections(db: KarenDb, workspaceId: Long): List<Connection> =
        db.readableDatabase.rawQuery("SELECT * FROM connection WHERE workspace_id=? ORDER BY provider", arrayOf(workspaceId.toString())).mapAll {
            Connection(it.lng("id"), it.lng("workspace_id"), it.str("provider") ?: "", it.str("account_label") ?: "", it.str("status") ?: AWAITING, it.lngOrNull("last_ok_at"), it.str("last_error"), it.str("secret_ref"))
        }

    /** Phase 1 connections, from what the phone really has (no secret values leave this function). */
    fun refreshConnections(ctx: Context, db: KarenDb, workspaceId: Long, geminiKey: String) {
        upsertConnection(db, workspaceId, "gemini", "Gemini API key", if (geminiKey.isNotBlank()) CONNECTED else AWAITING, "gemini_key")
        upsertConnection(db, workspaceId, "github", "GitHub token (AutoManage)", if (secret(ctx, AM_GH_TOKEN).isNotBlank()) CONNECTED else AWAITING, AM_GH_TOKEN)
        upsertConnection(db, workspaceId, "autocut_site", "AutoCut site admin key", if (secret(ctx, AM_ADMIN_KEY).isNotBlank()) CONNECTED else AWAITING, AM_ADMIN_KEY)
    }
}
