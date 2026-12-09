package com.nishant.jarvis.os

import android.content.Context
import android.content.Intent
import com.nishant.jarvis.Actions
import com.nishant.jarvis.Err
import com.nishant.jarvis.HandsFree
import com.nishant.jarvis.HfResults
import com.nishant.jarvis.HfRouter
import com.nishant.jarvis.HfTools
import com.nishant.jarvis.V146
import com.nishant.jarvis.V146T

/**
 * v1.70 Karen OS tools in the HandsFree registry (HfTools), so Karen can use them from voice, chat and the AI tool-calling brain:
 *  • os_tasks            — open Karen OS tasks + status (or one task by number)
 *  • os_approvals        — pending approvals; Approve / Reject ONE request only when HE says it with its number
 *                          ("approval 3 approve karo"). The AI choosing it is not enough, a task can never call it, Telegram / remote
 *                          cannot decide, and an unanswered request is never an approval.
 *  • os_memory_search    — search the current workspace's memory
 *  • os_workspace_switch — switch the current workspace by name
 * Pure part [run] is Robolectric-tested (V170KarenOsToolsTest); [native] adds the Android side (speak / show / open the screen).
 */
object KarenOsTools : V146.Slice {
    const val TASKS = "os_tasks"; const val APPROVALS = "os_approvals"; const val MEMORY = "os_memory_search"; const val WORKSPACE = "os_workspace_switch"
    val IDS = setOf(TASKS, APPROVALS, MEMORY, WORKSPACE)

    override val TOOLS: List<HfTools.T> = listOf(
        HfTools.T(TASKS, V146T.J, "🗂️ Karen OS tasks", "Karen OS background tasks: which are open (queued / running / waiting for approval) with progress, or one task's status by its number.",
            listOf(V146T.e("action", "list or one task's status", "list", "status"), V146T.i("id", "task number for status")), V146T.S, V146T.H, false, "n:$TASKS",
            V146T.k("tasks dikhao", "kaun se kaam chal rahe", "task status", "karen os tasks", "background tasks"),
            V146T.k("tasks dikhao", "kaun se kaam chal rahe hain"), listOf("open", "text")),
        HfTools.T(APPROVALS, V146T.J, "✅ Approvals", "Karen OS approval inbox (publish, deploy, delete, credentials, client data): lists pending requests with their numbers. Approve or reject ONE request only when he himself says it with the number; never on your own.",
            listOf(V146T.e("action", "list, approve or reject", "list", "approve", "reject"), V146T.i("id", "approval number"), V146T.s("note", "his reason, if he gave one")), V146T.C, V146T.H, false, "n:$APPROVALS",
            V146T.k("approvals dikhao", "pending approvals", "approval inbox", "kya approve karna hai", "approval approve", "approval reject"),
            V146T.k("approvals dikhao", "kya approve karna hai", "approval 3 approve karo"), listOf("pending", "text")),
        HfTools.T(MEMORY, V146T.J, "🔎 Business memory search", "Search Karen OS memory of the current workspace (facts, decisions, notes, imported 'yaad rakhna' facts).",
            listOf(V146T.s("query", "what to look for", true)), V146T.S, V146T.H, false, "n:$MEMORY",
            V146T.k("memory mein dhundo", "yaadon mein dhundo", "search memory", "business memory"),
            V146T.k("memory mein dhundo launch date", "search memory for pricing"), listOf("hits", "text")),
        HfTools.T(WORKSPACE, V146T.J, "🗃️ Workspace badlo", "Switch Karen OS to another workspace (his own business or a client's) by name.",
            listOf(V146T.s("name", "workspace name", true)), V146T.S, V146T.H, false, "n:$WORKSPACE",
            V146T.k("workspace kholo", "workspace badlo", "switch workspace", "client workspace"),
            V146T.k("personal workspace kholo", "workspace badlo personal"), listOf("workspace", "text"))
    )
    override val OVERRIDES: List<HfTools.T> get() = emptyList()

    /** Offline intents (same anchored phrases as [KarenOsVoice.parse]); screens-only commands (home, audit, report) stay with KarenOsVoice. */
    override fun route(t: String, raw: String): HfRouter.Route? {
        val c = KarenOsVoice.parse(raw) ?: KarenOsVoice.parse(t) ?: return null
        return when (c) {
            KarenOsVoice.Cmd.Tasks -> V146T.r(TASKS, mapOf("action" to "list"), "v1.70 karen os")
            KarenOsVoice.Cmd.Inbox -> V146T.r(APPROVALS, mapOf("action" to "list"), "v1.70 karen os")
            is KarenOsVoice.Cmd.Decide -> V146T.r(APPROVALS, mapOf("action" to if (c.approve) "approve" else "reject", "id" to c.id.toString()), "v1.70 karen os")
            is KarenOsVoice.Cmd.MemorySearch -> V146T.r(MEMORY, mapOf("query" to c.query), "v1.70 karen os")
            is KarenOsVoice.Cmd.SwitchWorkspace -> V146T.r(WORKSPACE, mapOf("name" to c.name), "v1.70 karen os")
            else -> null
        }
    }

    /** What a tool call produced. [open] = "inbox" / "home" screen to open (Android side). */
    data class Out(val text: String, val spoken: String = text, val data: Map<String, String> = emptyMap(), val open: String? = null)

    /** Sources where the phone is not in his hand: approvals are never decided from there. */
    private val REMOTE = setOf("telegram", "remote", "sms", "whatsapp")

    /**
     * Is [heard] HIS explicit decision on approval [id]? Only his own words count ("approval 3 approve karo" / "reject 3") — a model's
     * tool call, a task, a timeout or "sab approve kar do" never do.
     */
    fun explicitDecision(heard: String, id: Long, approve: Boolean): Boolean {
        val c = KarenOsVoice.parse(heard) as? KarenOsVoice.Cmd.Decide ?: return false
        return c.id == id && c.approve == approve
    }

    fun run(ctx: Context, db: KarenDb, name: String, a: Map<String, String>, heard: String, source: String = "voice"): Out? {
        if (name !in IDS) return null
        val ws = WorkspaceService.current(ctx, db)
        return when (name) {
            TASKS -> tasks(db, ws, a)
            APPROVALS -> approvals(db, ws, a, heard, source)
            MEMORY -> {
                val q = a["query"].orEmpty().ifBlank { (KarenOsVoice.parse(heard) as? KarenOsVoice.Cmd.MemorySearch)?.query.orEmpty() }
                if (q.isBlank()) Out("Kya dhundna hai memory mein? Bolo: memory mein dhundo <baat>.")
                else {
                    val hits = MemoryService.search(db, ws.id, q, 3)
                    val said = MemoryService.speak(q, hits)
                    Out("🔎 ${ws.name}: $said", said, mapOf("hits" to hits.size.toString(), "workspace" to ws.name) +
                        hits.mapIndexed { i, h -> "items.$i.text" to h.item.text }.toMap())
                }
            }
            WORKSPACE -> {
                val n = a["name"].orEmpty().ifBlank { (KarenOsVoice.parse(heard) as? KarenOsVoice.Cmd.SwitchWorkspace)?.name.orEmpty() }
                val w = if (n.isBlank()) null else WorkspaceService.match(db, n)
                if (w == null) {
                    val names = WorkspaceService.list(db).joinToString(", ") { it.name }
                    Out("\"$n\" naam ka workspace nahi mila. Abhi ye hain: $names. Naya chahiye to bolo: naya workspace banao $n.", data = mapOf("workspace" to ws.name, "switched" to "false"))
                } else {
                    WorkspaceService.switchTo(ctx, db, w.id)
                    Out("🗃️ Ab ${w.name} workspace chal raha hai.", data = mapOf("workspace" to w.name, "switched" to "true"))
                }
            }
            else -> null
        }
    }

    private fun tasks(db: KarenDb, ws: WorkspaceService.Workspace, a: Map<String, String>): Out {
        val id = a["id"]?.toLongOrNull()
        if (a["action"] == "status" || id != null) {
            val t = id?.let { KarenCore.task(db, it) }?.takeIf { it.workspaceId == ws.id }
                ?: return Out("Task #${id ?: "?"} ${ws.name} workspace mein nahi mila.", data = mapOf("open" to "0"))
            val steps = KarenCore.steps(db, t.id)
            val line = "Task #${t.id} \"${t.title}\" — ${KarenCore.statusHi(t.status)}, ${t.progress}% (step ${(t.step + 1).coerceAtMost(steps.size.coerceAtLeast(1))}/${steps.size})" +
                (t.error?.takeIf { it.isNotBlank() }?.let { ". Wajah: $it" } ?: "") + "."
            return Out("🗂️ $line", line, mapOf("id" to t.id.toString(), "status" to t.status, "progress" to t.progress.toString()))
        }
        val open = KarenCore.tasks(db, ws.id, open = true)
        val said = KarenCore.speak(open)
        val list = open.take(5).joinToString("\n") { "#${it.id} ${it.title} — ${KarenCore.statusHi(it.status)}${if (it.status == KarenCore.RUNNING || it.status == KarenCore.QUEUED) " ${it.progress}%" else ""}" }
        return Out("🗂️ ${ws.name}: $said" + (if (list.isNotBlank()) "\n$list" else ""), said, mapOf("open" to open.size.toString()), open = "home")
    }

    private fun approvals(db: KarenDb, ws: WorkspaceService.Workspace, a: Map<String, String>, heard: String, source: String): Out {
        val action = a["action"].orEmpty().ifBlank { "list" }
        if (action != "approve" && action != "reject") {
            val p = ApprovalService.pending(db, ws.id)
            val said = ApprovalService.speak(p)
            val list = p.take(5).joinToString("\n") { "#${it.id} ${it.action.emoji} ${it.action.hi} — ${it.title}" }
            return Out("✅ ${ws.name}: $said" + (if (list.isNotBlank()) "\n$list\nBolo: \"approval <number> approve karo\" ya \"reject karo\"." else ""), said,
                mapOf("pending" to p.size.toString()), open = "inbox")
        }
        val approve = action == "approve"
        val id = a["id"]?.toLongOrNull() ?: return Out("Kaunsa approval? Number ke saath bolo, jaise \"approval 3 ${if (approve) "approve" else "reject"} karo\".")
        if (source.lowercase() in REMOTE) {
            AuditLog.log(db, ws.id, AuditLog.SYSTEM, "approval_decide_refused", "#$id", AuditLog.BLOCKED, "remote source $source")
            return Out("Approval ka faisla sirf phone pe aap khud karte ho — Approval Inbox kholo.", open = "inbox")
        }
        if (!explicitDecision(heard, id, approve)) {
            AuditLog.log(db, ws.id, AuditLog.SYSTEM, "approval_decide_refused", "#$id", AuditLog.BLOCKED, "not his explicit words")
            return Out("Approval main apne aap nahi deti. Khud bolo \"approval $id ${if (approve) "approve" else "reject"} karo\" ya Inbox mein button dabao.", open = "inbox")
        }
        val r = ApprovalService.get(db, id) ?: return Out("Approval #$id nahi mila.")
        return try {
            val note = a["note"].orEmpty().ifBlank { "voice" }
            val d = if (approve) ApprovalService.approve(db, id, note) else ApprovalService.reject(db, id, note)
            val line = if (approve) "Approval #$id (${r.title}) approve kar diya — task aage badhega." else "Approval #$id (${r.title}) reject kar diya — wo kaam nahi hoga."
            Out((if (approve) "✅ " else "🚫 ") + line, line, mapOf("decided" to d.status, "id" to id.toString()))
        } catch (e: ApprovalService.NotPending) {
            Out("Approval #$id pehle hi decide ho chuka hai (${e.current}).", data = mapOf("decided" to e.current, "id" to id.toString()))
        }
    }

    // ------------------------------------------------------------------ Android side (HandsFree "n:" natives)
    override fun native(ctx: Context, name: String, a: Map<String, String>, heard: String): HfResults.R? {
        if (name !in IDS) return null
        val db = KarenOs.db(ctx)
        if (name == MEMORY) KarenOs.syncLongMemory(db)
        val out = run(ctx, db, name, a, heard, HandsFree.source()) ?: return null
        if (out.data.containsKey("decided")) KarenWork.kick(ctx)
        out.open?.let { o ->
            try { Actions.launch(Intent(ctx, if (o == "inbox") ApprovalInboxActivity::class.java else OsHomeActivity::class.java)) } catch (e: Throwable) { Err.log("KarenOsTools", e) }
        }
        return HandsFree.show(name, out.text, out.spoken, out.data)
    }
}
