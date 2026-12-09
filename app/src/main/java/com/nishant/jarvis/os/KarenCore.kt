package com.nishant.jarvis.os

import com.nishant.jarvis.Err
import org.json.JSONArray
import org.json.JSONObject

/**
 * v1.69 KarenCore — the task / workflow engine of Karen OS.
 *
 * A task is a list of steps; each step runs one registered [Tool] with JSON args. Everything is persisted (`task`, `task_step`),
 * so a task survives process death ([resumeInterrupted] puts a half-run task back in the queue; finished steps never re-run).
 *  • transient errors (network, quota, rate limit) → retry with exponential backoff up to `max_retries`, then `failed`;
 *  • permanent errors → `failed` with the reason (shown on screen, audit-logged);
 *  • a step whose tool or spec needs approval (publish, deploy, payment, destructive, credentials, client data…) creates an
 *    [ApprovalService] request and the task goes to `waiting_approval`. Approved → continues; Modify → continues with his
 *    changes merged into the args; Rejected / expired-unanswered → `cancelled`. **Nothing runs on a timeout.**
 * Workflows are saved step lists (manual or every N minutes) that spawn tasks; [tick] (WorkManager, every 15 min) runs what is due.
 */
object KarenCore {
    const val QUEUED = "queued"; const val RUNNING = "running"; const val WAITING = "waiting_approval"
    const val FAILED = "failed"; const val DONE = "done"; const val CANCELLED = "cancelled"
    val OPEN = setOf(QUEUED, RUNNING, WAITING)

    class Transient(msg: String) : Exception(msg)
    class Permanent(msg: String) : Exception(msg)

    /** What a running tool can see. */
    class ToolCtx(val db: KarenDb, val workspaceId: Long, val taskId: Long, val stepIdx: Int, val approvalAction: String? = null)
    /** [gate] (v1.70): per-call risk check from the args — decides the approval category at task creation, refuses never-do work. */
    class Tool(val id: String, val title: String, val approval: ApprovalService.Action? = null,
               val gate: ((KarenDb, Long, JSONObject) -> RiskApproval.Decision)? = null, val run: (ToolCtx, JSONObject) -> JSONObject)

    data class StepSpec(val title: String, val toolId: String, val args: JSONObject = JSONObject(), val approval: ApprovalService.Action? = null,
                        val reason: String = "", val expectedOutcome: String = "", val risks: String = "", val rollback: String = "") {
        fun toJson(): JSONObject = JSONObject().put("title", title).put("tool", toolId).put("args", args).put("approval", approval?.id ?: "")
            .put("reason", reason).put("outcome", expectedOutcome).put("risks", risks).put("rollback", rollback)
        companion object {
            fun fromJson(o: JSONObject) = StepSpec(o.optString("title"), o.optString("tool"), o.optJSONObject("args") ?: JSONObject(),
                o.optString("approval").takeIf { it.isNotBlank() }?.let { ApprovalService.Action.of(it) }, o.optString("reason"), o.optString("outcome"), o.optString("risks"), o.optString("rollback"))
            fun listToJson(l: List<StepSpec>) = JSONArray().apply { l.forEach { put(it.toJson()) } }.toString()
            fun listFromJson(s: String): List<StepSpec> = JSONArray(s).let { a -> (0 until a.length()).map { fromJson(a.getJSONObject(it)) } }
        }
    }

    data class Task(val id: Long, val workspaceId: Long, val title: String, val kind: String, val status: String, val progress: Int, val step: Int,
                    val error: String?, val retries: Int, val maxRetries: Int, val nextRunAt: Long, val workflowId: Long?, val outputJson: String?,
                    val createdAt: Long, val updatedAt: Long, val finishedAt: Long?)
    data class Step(val id: Long, val taskId: Long, val idx: Int, val title: String, val status: String, val toolId: String, val argsJson: String,
                    val resultJson: String?, val error: String?, val approvalAction: String?, val approvalId: Long?)
    data class Workflow(val id: Long, val workspaceId: Long, val name: String, val trigger: String, val intervalMin: Int?, val steps: List<StepSpec>, val enabled: Boolean, val lastRunAt: Long?)

    // ------------------------------------------------------------------ tool registry
    private val tools = LinkedHashMap<String, Tool>()
    fun register(t: Tool) = synchronized(tools) { tools[t.id] = t }
    fun tool(id: String): Tool? = synchronized(tools) { tools[id] } ?: hfTool(id)
    fun toolIds(): List<String> = synchronized(tools) { tools.keys.toList() }
    @Volatile var onProgress: ((Task) -> Unit)? = null

    init { registerBuiltIns() }

    fun registerBuiltIns() {
        register(Tool("memory.remember", "Yaad rakho") { c, a -> JSONObject().put("id", try { MemoryService.remember(c.db, c.workspaceId, a.getString("text"), a.optString("kind", "note"), "task:${c.taskId}").id } catch (e: MemoryService.Refused) { throw Permanent(e.message ?: "refused") }) })
        register(Tool("memory.search", "Memory mein dhundo") { c, a ->
            JSONObject().put("hits", JSONArray().apply { MemoryService.search(c.db, c.workspaceId, a.getString("query"), a.optInt("k", 5)).forEach { put(JSONObject().put("id", it.item.id).put("text", it.item.text)) } })
        })
        register(Tool("memory.forget", "Memory se hatao", ApprovalService.Action.DESTRUCTIVE) { c, a -> JSONObject().put("forgot", MemoryService.forget(c.db, a.getLong("id"))) })
        register(Tool("audit.note", "Note likho") { c, a -> JSONObject().put("audit_id", AuditLog.log(c.db, c.workspaceId, AuditLog.KAREN, "note", "task:${c.taskId}", AuditLog.OK, a.optString("text"))) })
        register(Tool("ai.ask", "AI se poocho") { c, a ->
            try {
                val ans = KarenAi.ask(a.optString("purpose", "task"), a.optString("system", "You are Karen, a precise business assistant. Answer in short Hinglish."), a.getString("prompt"),
                    a.optInt("max_tokens", 800), workspaceId = c.workspaceId)
                JSONObject().put("text", ans.text).put("provider", ans.provider)
            } catch (f: KarenAi.AiFailure) {
                if (f.kind == KarenAi.Fail.NO_AI || f.kind == KarenAi.Fail.BAD_KEY) throw Permanent(f.hi) else throw Transient(f.hi)
            }
        })
    }

    private fun gateAction(db: KarenDb, workspaceId: Long, tool: Tool, args: JSONObject): ApprovalService.Action? {
        val g = tool.gate ?: return tool.approval
        return when (val d = g(db, workspaceId, args)) {
            is RiskApproval.Decision.Refuse -> throw IllegalArgumentException(d.why)
            is RiskApproval.Decision.NeedsApproval -> d.action
            RiskApproval.Decision.Run -> tool.approval
        }
    }

    // ------------------------------------------------------------------ v1.70 bridge: real HfTools (the HandsFree registry) as task steps
    /** Step tool ids `hf.<registry id>` run that HfTools tool through HandsFree. */
    const val HF = "hf."
    /** Android: [com.nishant.jarvis.HandsFree.exec] (set in [KarenOs.init]); tests: a fake. Runs on the calling (background) thread. */
    @Volatile var hfExec: ((com.nishant.jarvis.HfTools.T, Map<String, String>, String) -> com.nishant.jarvis.HfResults.R?)? = null
    /**
     * Registry tools that never run from a background task: ones that need his own tap or voice by design (calls, WhatsApp, share sheets,
     * post scheduling, mail, persona / listening / chat-log controls), the OS tools themselves (an approval can never be decided by a task)
     * and anything that sounds like buying / paying.
     */
    val HF_DENY = setOf("call", "wa_message", "wa_call", "post_schedule", "mail_compose", "tab_build", "share_text", "persona_switch", "listen_stop",
        "clear_chat", "default_assistant", "headset_wake", "translator_mode")
    private val BUY = Regex("(?i)(?:^|_)(?:buy|pay|payment|purchase|checkout|order)(?:_|$)")

    /** null = this registry tool may be a task step; else why not (Hinglish). */
    fun hfBlocked(t: com.nishant.jarvis.HfTools.T): String? = when {
        t.id.startsWith("os_") -> "Karen OS ke apne tools task mein nahi chalte (approval sirf aap dete ho)"
        t.id in HF_DENY -> "${t.title} ke liye aapka khud ka tap / awaaz chahiye"
        BUY.containsMatchIn(t.id) -> "Kharidna / paise wale kaam Karen nahi karti"
        t.risk == com.nishant.jarvis.HfTools.Risk.NEVER_AUTO -> "Ye kaam kabhi apne aap nahi hota"
        !t.exec.startsWith("n:") || !t.headless -> "${t.title} ko screen chahiye — background task mein nahi chal sakta"
        else -> null
    }
    /** Registry tools a task may use (for the step picker / docs). */
    fun hfToolIds(): List<String> = com.nishant.jarvis.HfTools.ALL.filter { hfBlocked(it) == null }.map { HF + it.id }

    private fun clientWs(db: KarenDb, workspaceId: Long) = try { WorkspaceService.get(db, workspaceId)?.kind == WorkspaceService.CLIENT } catch (_: Throwable) { false }
    private fun strArgs(a: JSONObject): Map<String, String> = a.keys().asSequence().associateWith { k -> a.opt(k)?.toString().orEmpty() }

    private fun hfTool(id: String): Tool? {
        if (!id.startsWith(HF)) return null
        val t = com.nishant.jarvis.HfTools.byId(id.removePrefix(HF)) ?: return null
        if (hfBlocked(t) != null) return null
        return Tool(id, t.title, gate = { db, ws, a -> RiskApproval.forTool(t, strArgs(a), a.optString("_heard"), clientWs(db, ws)) }) { c, a ->
            val (args, problem) = com.nishant.jarvis.HfTools.validate(t, strArgs(a))
            if (problem != null) throw Permanent("${t.title}: $problem")
            // re-check with the args it will really run with (Modify can change them): never-do → stop; newly risky without approval → stop
            when (val d = RiskApproval.forTool(t, args, a.optString("_heard"), clientWs(c.db, c.workspaceId))) {
                is RiskApproval.Decision.Refuse -> throw Permanent(d.why)
                is RiskApproval.Decision.NeedsApproval -> if (c.approvalAction == null) throw Permanent("Is step ko ab ${d.action.hi.lowercase()} approval chahiye — naya task banao")
                RiskApproval.Decision.Run -> {}
            }
            val exec = hfExec ?: throw Transient("HandsFree abhi tayyar nahi")
            val r = exec(t, args, a.optString("_heard").ifBlank { t.title })
            if (r == null) throw Permanent("${t.title}: koi result nahi aaya")
            if (r.text.startsWith("❌")) throw Permanent(r.text.removePrefix("❌").trim().take(200))
            JSONObject().put("tool", t.id).put("text", r.text).apply { r.data.forEach { (k, v) -> put(k, v) } }
        }
    }

    // ------------------------------------------------------------------ tasks
    fun createTask(db: KarenDb, workspaceId: Long, title: String, steps: List<StepSpec>, kind: String = "manual", maxRetries: Int = 3, workflowId: Long? = null, input: JSONObject? = null): Long {
        require(title.isNotBlank()) { "title" }
        require(steps.isNotEmpty()) { "Task mein kam se kam ek step chahiye" }
        for (s in steps) require(tool(s.toolId) != null) { "Ye tool nahi hai: ${s.toolId}" }
        // v1.70: each step's own risk (from its args) → approval category; never-do work (payments / passwords) is refused up front
        val actions = steps.map { s -> s.approval ?: gateAction(db, workspaceId, tool(s.toolId)!!, s.args) }
        val now = KarenDb.now()
        val w = db.writableDatabase
        w.beginTransaction()
        val id: Long
        try {
            id = w.insertOrThrow("task", null, cv("workspace_id" to workspaceId, "title" to title.take(140), "kind" to kind, "status" to QUEUED, "progress" to 0, "step" to 0,
                "input_json" to input?.toString(), "retries" to 0, "max_retries" to maxRetries, "next_run_at" to 0L, "workflow_id" to workflowId, "created_at" to now, "updated_at" to now))
            steps.forEachIndexed { i, s ->
                val action = actions[i]
                w.insertOrThrow("task_step", null, cv("workspace_id" to workspaceId, "task_id" to id, "idx" to i, "title" to s.title.ifBlank { tool(s.toolId)?.title ?: s.toolId },
                    "status" to "pending", "tool_id" to s.toolId, "args_json" to s.args.toString(), "approval_action" to action?.id,
                    "result_json" to JSONObject().put("_spec", s.toJson()).toString(), "created_at" to now, "updated_at" to now))
            }
            w.setTransactionSuccessful()
        } finally { w.endTransaction() }
        AuditLog.log(db, workspaceId, AuditLog.KAREN, "task_create", title, AuditLog.OK, "${steps.size} steps")
        return id
    }

    fun task(db: KarenDb, id: Long): Task? = db.readableDatabase.rawQuery("SELECT * FROM task WHERE id=?", arrayOf(id.toString())).mapAll(::taskRow).firstOrNull()
    fun steps(db: KarenDb, taskId: Long): List<Step> = db.readableDatabase.rawQuery("SELECT * FROM task_step WHERE task_id=? ORDER BY idx", arrayOf(taskId.toString())).mapAll(::stepRow)
    fun tasks(db: KarenDb, workspaceId: Long, open: Boolean? = null, limit: Int = 50): List<Task> {
        val st = OPEN.joinToString(",") { "'$it'" }
        val f = when (open) { true -> " AND status IN ($st)"; false -> " AND status NOT IN ($st)"; null -> "" }
        return db.readableDatabase.rawQuery("SELECT * FROM task WHERE workspace_id=?$f ORDER BY updated_at DESC, id DESC LIMIT $limit", arrayOf(workspaceId.toString())).mapAll(::taskRow)
    }

    private fun setTask(db: KarenDb, id: Long, vararg p: Pair<String, Any?>) {
        db.writableDatabase.update("task", cv(*p, "updated_at" to KarenDb.now()), "id=?", arrayOf(id.toString()))
        task(db, id)?.let { t -> try { onProgress?.invoke(t) } catch (e: Throwable) { Err.log("KarenCore", e) } }
    }
    private fun setStep(db: KarenDb, id: Long, vararg p: Pair<String, Any?>) { db.writableDatabase.update("task_step", cv(*p, "updated_at" to KarenDb.now()), "id=?", arrayOf(id.toString())) }

    fun backoffMs(retry: Int): Long = (30_000L shl (retry - 1).coerceIn(0, 6)).coerceAtMost(30 * 60_000L)

    /** Runs [taskId] from its current step until done / waiting / failed / retry-later. Safe to call repeatedly. */
    @Synchronized fun run(db: KarenDb, taskId: Long): Task? {
        var t = task(db, taskId) ?: return null
        if (t.status !in setOf(QUEUED, RUNNING, WAITING)) return t
        setTask(db, taskId, "status" to RUNNING, "started_at" to KarenDb.now())
        val all = steps(db, taskId)
        for (s in all) {
            if (s.status == "done") continue
            var args = try { JSONObject(s.argsJson) } catch (_: Exception) { JSONObject() }
            // ---- approval gate
            if (s.approvalAction != null) {
                val ap = s.approvalId?.let { ApprovalService.get(db, it) }
                if (ap == null) {
                    val spec = specOf(s)
                    val action = ApprovalService.Action.of(s.approvalAction)
                    val aid = ApprovalService.request(db, t.workspaceId, ApprovalService.Draft(action, "${t.title}: ${s.title}",
                        details = "Step ${s.idx + 1}/${all.size}: ${s.title}\nTool: ${s.toolId}\nArgs: ${SecurityService.redact(args.toString()).take(400)}",
                        reason = spec?.reason?.ifBlank { null } ?: "Task \"${t.title}\" ka agla step ${action.hi.lowercase()} hai — iske liye aapki haan chahiye.",
                        resources = listOf("task #${t.id}", "tool ${s.toolId}"),
                        expectedOutcome = spec?.expectedOutcome?.ifBlank { null } ?: "Step \"${s.title}\" chalega aur task aage badhega.",
                        risks = spec?.risks?.ifBlank { null } ?: defaultRisk(action),
                        rollbackPlan = spec?.rollback?.ifBlank { null } ?: "Reject dabao to kuch nahi hoga. Chalne ke baad wapas lene ke liye audit log mein is step ka record hai.",
                        taskId = t.id, stepIdx = s.idx))
                    setStep(db, s.id, "approval_id" to aid, "status" to WAITING)
                    setTask(db, taskId, "status" to WAITING, "step" to s.idx)
                    return task(db, taskId)
                }
                when (ap.status) {
                    ApprovalService.PENDING -> { setTask(db, taskId, "status" to WAITING, "step" to s.idx); return task(db, taskId) }
                    ApprovalService.APPROVED -> {}
                    ApprovalService.MODIFIED -> try { val m = JSONObject(ap.modifiedJson ?: "{}"); m.keys().forEach { k -> args.put(k, m.get(k)) } } catch (e: Exception) { Err.log("KarenCore", e) }
                    else -> { // rejected / expired_unanswered → never runs
                        setStep(db, s.id, "status" to CANCELLED, "error" to "approval: ${ap.status}")
                        setTask(db, taskId, "status" to CANCELLED, "error" to (if (ap.status == ApprovalService.EXPIRED) "Approval ka jawab nahi aaya — kuch nahi kiya" else "Aapne reject kiya" + (ap.decisionNote?.takeIf { it.isNotBlank() }?.let { ": $it" } ?: "")), "finished_at" to KarenDb.now())
                        AuditLog.log(db, t.workspaceId, AuditLog.KAREN, "task_cancel", t.title, AuditLog.BLOCKED, "approval ${ap.status}", ap.id)
                        return task(db, taskId)
                    }
                }
            }
            // ---- run the tool
            val tool = tool(s.toolId)
            if (tool == null) { fail(db, t, s, "Tool nahi mila: ${s.toolId}"); return task(db, taskId) }
            setStep(db, s.id, "status" to RUNNING)
            setTask(db, taskId, "step" to s.idx)
            try {
                val out = tool.run(ToolCtx(db, t.workspaceId, t.id, s.idx, s.approvalAction), args)
                setStep(db, s.id, "status" to "done", "result_json" to out.toString(), "error" to null)
                setTask(db, taskId, "step" to s.idx + 1, "progress" to ((s.idx + 1) * 100 / all.size), "retries" to 0, "output_json" to out.toString())
                AuditLog.log(db, t.workspaceId, AuditLog.KAREN, "task_step", "${t.title} · ${s.title}", AuditLog.OK, "", s.approvalId)
            } catch (e: Transient) {
                t = task(db, taskId)!!
                val r = t.retries + 1
                if (r > t.maxRetries) { fail(db, t, s, "${e.message} (${t.maxRetries} baar try kiya)"); return task(db, taskId) }
                setStep(db, s.id, "status" to "retry", "error" to SecurityService.redact(e.message))
                setTask(db, taskId, "status" to QUEUED, "retries" to r, "next_run_at" to KarenDb.now() + backoffMs(r), "error" to SecurityService.redact(e.message))
                AuditLog.log(db, t.workspaceId, AuditLog.KAREN, "task_retry", "${t.title} · ${s.title}", AuditLog.ERROR, "retry $r: ${e.message}")
                return task(db, taskId)
            } catch (e: Throwable) {
                fail(db, t, s, e.message ?: e.javaClass.simpleName); return task(db, taskId)
            }
        }
        setTask(db, taskId, "status" to DONE, "progress" to 100, "error" to null, "finished_at" to KarenDb.now())
        AuditLog.log(db, t.workspaceId, AuditLog.KAREN, "task_done", t.title)
        return task(db, taskId)
    }

    private fun fail(db: KarenDb, t: Task, s: Step, why: String) {
        val msg = SecurityService.redact(why).take(300)
        setStep(db, s.id, "status" to FAILED, "error" to msg)
        setTask(db, t.id, "status" to FAILED, "error" to "Step ${s.idx + 1} (${s.title}): $msg", "finished_at" to KarenDb.now())
        AuditLog.log(db, t.workspaceId, AuditLog.KAREN, "task_failed", "${t.title} · ${s.title}", AuditLog.ERROR, msg)
    }

    private fun defaultRisk(a: ApprovalService.Action) = when (a) {
        ApprovalService.Action.PUBLISH -> "Post sabko dikhega; galat content public ho sakta hai."
        ApprovalService.Action.PRODUCTION_RELEASE -> "Users ke phone pe naya version jayega; bug sab tak pahunch sakta hai."
        ApprovalService.Action.DEPLOY -> "Live site badlegi; galti hui to site down ya toot sakti hai."
        ApprovalService.Action.PAYMENT -> "Paisa jayega; wapas lena mushkil ho sakta hai."
        ApprovalService.Action.DESTRUCTIVE -> "Data hamesha ke liye hat sakta hai."
        ApprovalService.Action.CREDENTIALS -> "Key / password badlega ya share hoga."
        ApprovalService.Action.CLIENT_DATA_SHARE -> "Client ka data bahar jayega."
        ApprovalService.Action.OTHER -> "Is step ka asar wapas lena mushkil ho sakta hai."
    }
    private fun specOf(s: Step): StepSpec? = try { JSONObject(s.resultJson ?: "{}").optJSONObject("_spec")?.let { StepSpec.fromJson(it) } } catch (_: Exception) { null }

    fun cancel(db: KarenDb, id: Long, by: String = AuditLog.USER): Boolean {
        val t = task(db, id) ?: return false
        if (t.status !in OPEN) return false
        setTask(db, id, "status" to CANCELLED, "error" to "Cancel kiya", "finished_at" to KarenDb.now())
        AuditLog.log(db, t.workspaceId, by, "task_cancel", t.title)
        return true
    }
    /** Failed / cancelled → queued again (retry counter reset; finished steps are kept). */
    fun retry(db: KarenDb, id: Long): Boolean {
        val t = task(db, id) ?: return false
        if (t.status != FAILED) return false
        db.writableDatabase.update("task_step", cv("status" to "pending", "error" to null, "updated_at" to KarenDb.now()), "task_id=? AND status IN ('failed','retry','running')", arrayOf(id.toString()))
        setTask(db, id, "status" to QUEUED, "retries" to 0, "next_run_at" to 0L, "error" to null, "finished_at" to null)
        AuditLog.log(db, t.workspaceId, AuditLog.USER, "task_retry_manual", t.title)
        return true
    }

    /** After a crash / process death: `running` tasks go back to the queue (their done steps are kept). */
    fun resumeInterrupted(db: KarenDb): Int {
        val n = db.writableDatabase.update("task", cv("status" to QUEUED, "updated_at" to KarenDb.now()), "status=?", arrayOf(RUNNING))
        db.writableDatabase.update("task_step", cv("status" to "pending", "updated_at" to KarenDb.now()), "status=?", arrayOf(RUNNING))
        return n
    }

    /** Approval decision → resume (approved / modified) or cancel (rejected / expired). Wired in [KarenOs.init]. */
    fun onApproval(db: KarenDb, r: ApprovalService.Request) {
        val tid = r.taskId ?: return
        val t = task(db, tid) ?: return
        if (t.status != WAITING) return
        if (ApprovalService.isApproved(r)) setTask(db, tid, "status" to QUEUED, "next_run_at" to 0L)
        else run(db, tid)   // marks it cancelled, runs nothing
    }

    fun dueTasks(db: KarenDb, now: Long = KarenDb.now(), limit: Int = 10): List<Task> =
        db.readableDatabase.rawQuery("SELECT * FROM task WHERE status=? AND next_run_at<=? ORDER BY next_run_at, id LIMIT $limit", arrayOf(QUEUED, now.toString())).mapAll(::taskRow)

    // ------------------------------------------------------------------ workflows
    fun createWorkflow(db: KarenDb, workspaceId: Long, name: String, steps: List<StepSpec>, everyMinutes: Int? = null): Long {
        require(name.isNotBlank()) { "name" }; require(steps.isNotEmpty()) { "steps" }
        for (s in steps) require(tool(s.toolId) != null) { "Ye tool nahi hai: ${s.toolId}" }
        if (everyMinutes != null) require(everyMinutes >= 15) { "Schedule kam se kam har 15 minute" }
        val now = KarenDb.now()
        val id = db.writableDatabase.insertOrThrow("workflow", null, cv("workspace_id" to workspaceId, "name" to name.take(80), "trigger" to if (everyMinutes != null) "schedule" else "manual",
            "cron_or_interval" to everyMinutes?.let { "every:$it" }, "steps_json" to StepSpec.listToJson(steps), "enabled" to true, "created_at" to now, "updated_at" to now))
        AuditLog.log(db, workspaceId, AuditLog.USER, "workflow_create", name)
        return id
    }
    fun workflows(db: KarenDb, workspaceId: Long? = null): List<Workflow> =
        db.readableDatabase.rawQuery("SELECT * FROM workflow" + (if (workspaceId != null) " WHERE workspace_id=$workspaceId" else "") + " ORDER BY id", null).mapAll(::wfRow)
    fun setWorkflowEnabled(db: KarenDb, id: Long, on: Boolean) { db.writableDatabase.update("workflow", cv("enabled" to on, "updated_at" to KarenDb.now()), "id=?", arrayOf(id.toString())) }
    fun runWorkflow(db: KarenDb, id: Long): Long? {
        val wf = workflows(db).firstOrNull { it.id == id } ?: return null
        db.writableDatabase.update("workflow", cv("last_run_at" to KarenDb.now(), "updated_at" to KarenDb.now()), "id=?", arrayOf(id.toString()))
        return createTask(db, wf.workspaceId, wf.name, wf.steps, "workflow", workflowId = wf.id)
    }
    fun dueWorkflows(db: KarenDb, now: Long = KarenDb.now()): List<Workflow> = workflows(db).filter { w ->
        w.enabled && w.trigger == "schedule" && w.intervalMin != null && (w.lastRunAt == null || now - w.lastRunAt >= w.intervalMin * 60_000L) &&
            // don't stack: skip while its previous task is still open
            db.readableDatabase.rawQuery("SELECT COUNT(*) FROM task WHERE workflow_id=? AND status IN ('queued','running','waiting_approval')", arrayOf(w.id.toString())).use { it.moveToFirst() && it.getInt(0) == 0 }
    }

    data class TickReport(val resumed: Int, val ran: Int, val workflowsStarted: Int)
    /** One scheduler pass (WorkManager every 15 min, and when the OS screen opens). */
    fun tick(db: KarenDb, now: Long = KarenDb.now()): TickReport {
        val resumed = resumeInterrupted(db)
        var wfs = 0
        for (w in dueWorkflows(db, now)) { try { runWorkflow(db, w.id); wfs++ } catch (e: Throwable) { Err.log("KarenCore", e); AuditLog.log(db, w.workspaceId, AuditLog.SYSTEM, "workflow_error", w.name, AuditLog.ERROR, e.message ?: "") } }
        var ran = 0
        for (t in dueTasks(db, now)) { try { run(db, t.id); ran++ } catch (e: Throwable) { Err.log("KarenCore", e) } }
        return TickReport(resumed, ran, wfs)
    }

    /** "kaun se kaam chal rahe hain" */
    fun speak(open: List<Task>): String = when {
        open.isEmpty() -> "Abhi koi kaam nahi chal raha."
        else -> "${open.size} kaam khule hain: " + open.take(3).joinToString("; ") { "${it.title} — ${statusHi(it.status)}${if (it.status == RUNNING || it.status == QUEUED) " ${it.progress}%" else ""}" } + "."
    }
    fun statusHi(s: String) = when (s) { QUEUED -> "line mein"; RUNNING -> "chal raha"; WAITING -> "aapki approval ka intezaar"; FAILED -> "fail hua"; DONE -> "ho gaya"; CANCELLED -> "cancel"; else -> s }

    private fun taskRow(c: android.database.Cursor) = Task(c.lng("id"), c.lng("workspace_id"), c.str("title") ?: "", c.str("kind") ?: "", c.str("status") ?: QUEUED, c.int("progress"), c.int("step"),
        c.str("error"), c.int("retries"), c.int("max_retries"), c.lng("next_run_at"), c.lngOrNull("workflow_id"), c.str("output_json"), c.lng("created_at"), c.lng("updated_at"), c.lngOrNull("finished_at"))
    private fun stepRow(c: android.database.Cursor) = Step(c.lng("id"), c.lng("task_id"), c.int("idx"), c.str("title") ?: "", c.str("status") ?: "pending", c.str("tool_id") ?: "",
        c.str("args_json") ?: "{}", c.str("result_json"), c.str("error"), c.str("approval_action"), c.lngOrNull("approval_id"))
    private fun wfRow(c: android.database.Cursor): Workflow {
        val iv = c.str("cron_or_interval")?.removePrefix("every:")?.toIntOrNull()
        val steps = try { StepSpec.listFromJson(c.str("steps_json") ?: "[]") } catch (_: Exception) { emptyList() }
        return Workflow(c.lng("id"), c.lng("workspace_id"), c.str("name") ?: "", c.str("trigger") ?: "manual", iv, steps, c.int("enabled") == 1, c.lngOrNull("last_run_at"))
    }
}
