package com.nishant.jarvis.os

import com.nishant.jarvis.Err

/**
 * v1.69 Karen OS persistent audit log (`audit_log` table). Every OS action — AI call, task step, approval decision, secret
 * migration, blocked action — gets one row: who (karen / user / system), what, on what, result (ok / blocked / error), a
 * redacted detail line, and the approval it ran under. Never stores prompt bodies or secrets. Writing never throws.
 */
object AuditLog {
    const val KAREN = "karen"; const val USER = "user"; const val SYSTEM = "system"
    const val OK = "ok"; const val BLOCKED = "blocked"; const val ERROR = "error"
    /** Rows older than this are pruned (keeps the db small; 90 days of history). */
    const val KEEP_DAYS = 90

    data class Entry(val id: Long, val workspaceId: Long, val actor: String, val action: String, val target: String, val result: String,
                     val detail: String, val approvalId: Long?, val at: Long)

    fun log(db: KarenDb, workspaceId: Long, actor: String, action: String, target: String = "", result: String = OK, detail: String = "",
            approvalId: Long? = null, known: Collection<String> = emptyList()): Long = try {
        val now = KarenDb.now()
        db.writableDatabase.insert("audit_log", null, cv("workspace_id" to workspaceId, "actor" to actor, "action" to action.take(80),
            "target" to SecurityService.redact(target, known).take(200), "result" to result, "detail" to SecurityService.redact(detail, known).take(600),
            "approval_id" to approvalId, "created_at" to now, "updated_at" to now))
    } catch (t: Throwable) { Err.log("AuditLog", t); -1L }

    fun recent(db: KarenDb, limit: Int = 100, workspaceId: Long? = null, result: String? = null, query: String? = null): List<Entry> {
        val where = ArrayList<String>(); val args = ArrayList<String>()
        if (workspaceId != null) { where += "workspace_id=?"; args += workspaceId.toString() }
        if (result != null) { where += "result=?"; args += result }
        if (!query.isNullOrBlank()) { where += "(action LIKE ? OR target LIKE ? OR detail LIKE ?)"; val q = "%${query.trim()}%"; args += q; args += q; args += q }
        val sql = "SELECT * FROM audit_log" + (if (where.isEmpty()) "" else " WHERE " + where.joinToString(" AND ")) + " ORDER BY created_at DESC, id DESC LIMIT $limit"
        return db.readableDatabase.rawQuery(sql, args.toTypedArray()).mapAll {
            Entry(it.lng("id"), it.lng("workspace_id"), it.str("actor") ?: "", it.str("action") ?: "", it.str("target") ?: "", it.str("result") ?: "",
                it.str("detail") ?: "", it.lngOrNull("approval_id"), it.lng("created_at"))
        }
    }

    fun countSince(db: KarenDb, since: Long, action: String? = null, workspaceId: Long? = null, result: String? = null): Int {
        val where = arrayListOf("created_at>=?"); val args = arrayListOf(since.toString())
        if (action != null) { where += "action=?"; args += action }
        if (workspaceId != null) { where += "workspace_id=?"; args += workspaceId.toString() }
        if (result != null) { where += "result=?"; args += result }
        return db.readableDatabase.rawQuery("SELECT COUNT(*) FROM audit_log WHERE " + where.joinToString(" AND "), args.toTypedArray()).use { c -> if (c.moveToFirst()) c.getInt(0) else 0 }
    }

    fun prune(db: KarenDb, keepDays: Int = KEEP_DAYS): Int = try {
        db.writableDatabase.delete("audit_log", "created_at<?", arrayOf((KarenDb.now() - keepDays * 86_400_000L).toString()))
    } catch (t: Throwable) { Err.log("AuditLog", t); 0 }

    /** One line for the screen / voice: "✅ 14:05 karen · ai_call · gemini". */
    fun line(e: Entry, fmt: (Long) -> String): String {
        val icon = when (e.result) { OK -> "✅"; BLOCKED -> "⛔"; else -> "❌" }
        return "$icon ${fmt(e.at)} ${e.actor} · ${e.action}" + (if (e.target.isNotBlank()) " · ${e.target}" else "") + (if (e.detail.isNotBlank()) "\n   ${e.detail}" else "")
    }
}
