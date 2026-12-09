package com.nishant.jarvis.os

import org.json.JSONArray
import org.json.JSONObject

/**
 * v1.69 Karen OS ApprovalService — hybrid autonomy's brake.
 *
 * Anything in {publish, production release, deploy, payment, destructive, credentials, client-data sharing} becomes an
 * `approval_request` with details / reason / resources / expected outcome / risks / rollback plan, and waits in the
 * Approval Inbox for Approve, Reject or Modify.
 *
 * Rules (unit-tested):
 *  • only `pending` can be decided, and only once;
 *  • **a timeout is never an approval** — an unanswered request stays pending forever unless [expireOverdue] is called, which
 *    moves it to `expired_unanswered` (= NOT approved; its task is cancelled, nothing runs);
 *  • [isApproved] is true only for `approved` and `modified` (approved with his changes in `modified_json`);
 *  • every request and decision is audit-logged.
 */
object ApprovalService {
    enum class Action(val id: String, val hi: String, val emoji: String) {
        PUBLISH("publish", "Publish / post", "📣"),
        PRODUCTION_RELEASE("production_release", "Production release", "🚀"),
        DEPLOY("deploy", "Deploy", "🌐"),
        PAYMENT("payment", "Payment", "💸"),
        DESTRUCTIVE("destructive", "Delete / destructive", "🗑️"),
        CREDENTIALS("credentials", "Credentials / keys", "🔑"),
        CLIENT_DATA_SHARE("client_data_share", "Client data share", "🤝"),
        OTHER("other", "Other", "❔");
        companion object { fun of(id: String?): Action = entries.firstOrNull { it.id == id } ?: OTHER }
    }

    const val PENDING = "pending"; const val APPROVED = "approved"; const val REJECTED = "rejected"
    const val MODIFIED = "modified"; const val EXPIRED = "expired_unanswered"

    data class Draft(val action: Action, val title: String, val details: String, val reason: String, val resources: List<String>,
                     val expectedOutcome: String, val risks: String, val rollbackPlan: String, val taskId: Long? = null, val stepIdx: Int? = null)

    data class Request(val id: Long, val workspaceId: Long, val action: Action, val title: String, val details: String, val reason: String,
                       val resources: List<String>, val expectedOutcome: String, val risks: String, val rollbackPlan: String, val status: String,
                       val decidedAt: Long?, val decisionNote: String?, val modifiedJson: String?, val taskId: Long?, val stepIdx: Int?, val createdAt: Long) {
        val pending get() = status == PENDING
    }

    class NotPending(val current: String) : IllegalStateException("Ye request pehle hi decide ho chuki hai ($current)")
    class Incomplete(msg: String) : IllegalArgumentException(msg)

    /** Called after every decision (KarenCore resumes or cancels the waiting task). */
    @Volatile var onDecision: ((KarenDb, Request) -> Unit)? = null

    fun request(db: KarenDb, workspaceId: Long, d: Draft): Long {
        // an approval without the facts he needs to decide is useless — refuse it instead of showing a vague card
        if (d.title.isBlank()) throw Incomplete("title")
        if (d.details.isBlank()) throw Incomplete("details")
        if (d.risks.isBlank()) throw Incomplete("risks")
        if (d.rollbackPlan.isBlank()) throw Incomplete("rollback plan")
        val now = KarenDb.now()
        val id = db.writableDatabase.insertOrThrow("approval_request", null, cv("workspace_id" to workspaceId, "action_type" to d.action.id,
            "title" to d.title.take(140), "details" to SecurityService.redact(d.details), "reason" to SecurityService.redact(d.reason),
            "resources_json" to JSONArray(d.resources.map { SecurityService.redact(it) }).toString(), "expected_outcome" to d.expectedOutcome,
            "risks" to d.risks, "rollback_plan" to d.rollbackPlan, "status" to PENDING, "task_id" to d.taskId, "step_idx" to d.stepIdx,
            "created_at" to now, "updated_at" to now))
        AuditLog.log(db, workspaceId, AuditLog.KAREN, "approval_request", "${d.action.id}: ${d.title}", AuditLog.BLOCKED, "waiting for approval", id)
        return id
    }

    fun get(db: KarenDb, id: Long): Request? = db.readableDatabase.rawQuery("SELECT * FROM approval_request WHERE id=?", arrayOf(id.toString())).mapAll(::row).firstOrNull()
    fun pending(db: KarenDb, workspaceId: Long? = null): List<Request> = query(db, "status=?" + (if (workspaceId != null) " AND workspace_id=$workspaceId" else ""), arrayOf(PENDING), "created_at ASC")
    fun decided(db: KarenDb, workspaceId: Long? = null, limit: Int = 30): List<Request> =
        query(db, "status<>?" + (if (workspaceId != null) " AND workspace_id=$workspaceId" else ""), arrayOf(PENDING), "updated_at DESC LIMIT $limit")
    fun pendingCount(db: KarenDb, workspaceId: Long? = null): Int =
        db.readableDatabase.rawQuery("SELECT COUNT(*) FROM approval_request WHERE status=?" + (if (workspaceId != null) " AND workspace_id=$workspaceId" else ""), arrayOf(PENDING)).use { if (it.moveToFirst()) it.getInt(0) else 0 }

    fun approve(db: KarenDb, id: Long, note: String = ""): Request = decide(db, id, APPROVED, note, null)
    fun reject(db: KarenDb, id: Long, note: String = ""): Request = decide(db, id, REJECTED, note, null)
    /** Approve WITH changes: [changes] (JSON object) replaces the step's args where keys match. */
    fun modify(db: KarenDb, id: Long, changes: JSONObject, note: String = ""): Request {
        if (changes.length() == 0) throw Incomplete("Modify ke liye kam se kam ek badlaav likho")
        return decide(db, id, MODIFIED, note, changes.toString())
    }

    fun isApproved(r: Request?): Boolean = r != null && (r.status == APPROVED || r.status == MODIFIED)

    /**
     * Requests older than [maxAgeMs] that nobody answered → `expired_unanswered`. NOT an approval: the caller cancels their tasks.
     * There is no automatic caller in Phase 1 — pending requests wait for him indefinitely.
     */
    fun expireOverdue(db: KarenDb, maxAgeMs: Long): List<Request> {
        val cutoff = KarenDb.now() - maxAgeMs
        val old = query(db, "status=? AND created_at<?", arrayOf(PENDING, cutoff.toString()), "id")
        return old.map { decide(db, it.id, EXPIRED, "koi jawab nahi aaya — kuch nahi kiya", null, actor = AuditLog.SYSTEM) }
    }

    private fun decide(db: KarenDb, id: Long, status: String, note: String, modified: String?, actor: String = AuditLog.USER): Request {
        val w = db.writableDatabase
        val now = KarenDb.now()
        w.beginTransaction()
        try {
            val cur = get(db, id) ?: throw NoSuchElementException("approval $id")
            if (!cur.pending) throw NotPending(cur.status)
            // guarded update: a second tap / race cannot decide twice
            val n = w.update("approval_request", cv("status" to status, "decided_at" to now, "decision_note" to note.take(500), "modified_json" to modified, "updated_at" to now),
                "id=? AND status=?", arrayOf(id.toString(), PENDING))
            if (n != 1) throw NotPending(get(db, id)?.status ?: "?")
            w.setTransactionSuccessful()
        } finally { w.endTransaction() }
        val r = get(db, id)!!
        AuditLog.log(db, r.workspaceId, actor, "approval_$status", "${r.action.id}: ${r.title}", if (isApproved(r)) AuditLog.OK else AuditLog.BLOCKED, note, id)
        try { onDecision?.invoke(db, r) } catch (t: Throwable) { com.nishant.jarvis.Err.log("ApprovalService", t) }
        return r
    }

    private fun query(db: KarenDb, where: String, args: Array<String>, order: String) =
        db.readableDatabase.rawQuery("SELECT * FROM approval_request WHERE $where ORDER BY $order", args).mapAll(::row)

    private fun row(c: android.database.Cursor): Request {
        val res = try { JSONArray(c.str("resources_json") ?: "[]").let { a -> (0 until a.length()).map { a.optString(it) } } } catch (_: Exception) { emptyList() }
        return Request(c.lng("id"), c.lng("workspace_id"), Action.of(c.str("action_type")), c.str("title") ?: "", c.str("details") ?: "", c.str("reason") ?: "",
            res, c.str("expected_outcome") ?: "", c.str("risks") ?: "", c.str("rollback_plan") ?: "", c.str("status") ?: PENDING, c.lngOrNull("decided_at"),
            c.str("decision_note"), c.str("modified_json"), c.lngOrNull("task_id"), c.lngOrNull("step_idx")?.toInt(), c.lng("created_at"))
    }

    /** Short spoken summary for "approvals dikhao". */
    fun speak(list: List<Request>): String = when (list.size) {
        0 -> "Koi approval pending nahi hai. Main bina aapki haan ke koi publish, deploy ya payment nahi karti."
        1 -> "Ek approval pending hai: ${list[0].action.hi} — ${list[0].title}. Inbox khol diya, Approve, Reject ya Modify dabao."
        else -> "${list.size} approvals pending hain. Sabse purani: ${list[0].title}. Inbox khol diya."
    }
}
