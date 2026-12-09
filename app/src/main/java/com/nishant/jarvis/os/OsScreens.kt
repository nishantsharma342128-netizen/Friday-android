package com.nishant.jarvis.os

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.os.Bundle
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Toast
import com.nishant.jarvis.Err
import com.nishant.jarvis.JsonFix
import com.nishant.jarvis.Prefs
import com.nishant.jarvis.UiKit
import org.json.JSONObject

/** v1.69 Karen OS home: workspace switcher, approvals badge, open tasks (retry / cancel), searchable memory, connections. */
class OsHomeActivity : Activity() {
    private lateinit var body: LinearLayout
    private lateinit var db: KarenDb

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        Prefs.init(this)
        db = KarenOs.db(this)
        val (root, c, foot) = UiKit.screen(this)
        c.addView(UiKit.appBar(this, "🏢 Karen OS", { finish() }))
        body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        c.addView(body)
        foot.addView(UiKit.secondary(this, "📜 Audit log") { startActivity(Intent(this, AuditLogActivity::class.java)) })
        setContentView(root)
        KarenCore.onProgress = { runOnUiThread { if (!isFinishing) render() } }
        KarenOs.executor.execute { try { KarenOs.syncLongMemory(db); KarenCore.resumeInterrupted(db) } catch (e: Throwable) { Err.log("OsHome", e) }; runOnUiThread { if (!isFinishing) render() } }
        render()
    }
    override fun onResume() { super.onResume(); if (::body.isInitialized) render() }
    override fun onDestroy() { KarenCore.onProgress = null; super.onDestroy() }

    fun render() {
        body.removeAllViews()
        val ws = WorkspaceService.current(this, db)
        body.addView(UiKit.section(this, "Workspace"))
        body.addView(UiKit.chips(this, WorkspaceService.list(db).map { w ->
            UiKit.chip(this, (if (w.id == ws.id) "● " else "") + w.name, if (w.id == ws.id) UiKit.ChipKind.OK else UiKit.ChipKind.NORMAL).apply {
                setOnClickListener { WorkspaceService.switchTo(this@OsHomeActivity, db, w.id); render() } }
        } + UiKit.chip(this, "＋ Naya").apply { setOnClickListener { newWorkspace() } }))
        val pend = ApprovalService.pendingCount(db, ws.id)
        body.addView(UiKit.primary(this, if (pend == 0) "✅ Approval Inbox (khaali)" else "🔔 Approval Inbox — $pend pending") { startActivity(Intent(this, ApprovalInboxActivity::class.java)) }.apply { layoutParams = UiKit.lp(this@OsHomeActivity, 10) })

        body.addView(UiKit.section(this, "Kaam (tasks)"))
        val tasks = KarenCore.tasks(db, ws.id, limit = 20)
        if (tasks.isEmpty()) body.addView(UiKit.helper(this, "Abhi koi task nahi. Neeche \"Test task\" se engine check kar sakte ho."))
        for (t in tasks) {
            val box = UiKit.box(this, warn = t.status == KarenCore.FAILED || t.status == KarenCore.WAITING, ok = t.status == KarenCore.DONE)
            box.addView(UiKit.label(this, "${t.title}"))
            box.addView(UiKit.helper(this, "${KarenCore.statusHi(t.status)} · ${t.progress}% · ${KarenOsVoice.fmt(t.updatedAt)}" + (t.error?.let { "\n$it" } ?: "")))
            if (t.status == KarenCore.FAILED) box.addView(UiKit.ghost(this, "↻ Dobara try karo") { KarenCore.retry(db, t.id); KarenOs.runAsync(this, t.id); render() })
            if (t.status in KarenCore.OPEN) box.addView(UiKit.ghost(this, "✕ Cancel") { KarenCore.cancel(db, t.id); render() })
            body.addView(box)
        }
        body.addView(UiKit.secondary(this, "🧪 Test task (memory + approval)") { testTask(ws.id) }.apply { layoutParams = UiKit.lp(this@OsHomeActivity, 8) })

        body.addView(UiKit.section(this, "Memory (${MemoryService.count(db, ws.id)})"))
        val q = UiKit.field(this, "Memory mein dhundo… (jaise: channel)", "")
        body.addView(q)
        val res = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        body.addView(UiKit.secondary(this, "🔎 Dhundo") {
            val s = q.text.toString().trim(); if (s.isEmpty()) return@secondary
            KarenOs.executor.execute {
                val hits = try { MemoryService.search(db, ws.id, s, 8) } catch (e: Throwable) { Err.log("OsHome", e); emptyList() }
                runOnUiThread { res.removeAllViews(); if (hits.isEmpty()) res.addView(UiKit.helper(this, "Kuch nahi mila.")); hits.forEach { h -> res.addView(UiKit.text(this, "📌 ${h.item.text}", 15f)) } }
            }
        })
        body.addView(UiKit.secondary(this, "＋ Ye baat yaad rakho") {
            val s = q.text.toString().trim()
            KarenOs.executor.execute {
                val m = try { MemoryService.remember(db, ws.id, s, "note"); "Yaad rakh liya" } catch (e: MemoryService.Refused) { e.message ?: "Nahi" } catch (e: Throwable) { Err.log("OsHome", e); "Error: ${e.javaClass.simpleName}" }
                runOnUiThread { toast(m); render() }
            }
        })
        body.addView(res)

        body.addView(UiKit.section(this, "Connections"))
        try { SecurityService.refreshConnections(this, db, ws.id, Prefs.apiKey) } catch (e: Throwable) { Err.log("OsHome", e) }
        for (cn in SecurityService.connections(db, ws.id))
            body.addView(UiKit.helper(this, (if (cn.status == SecurityService.CONNECTED) "🔑 ${cn.label}: key saved" else "⏳ ${cn.label}: awaiting connection")))
        body.addView(UiKit.helper(this, "Aaj AI calls: ${KarenAi.usageToday(db, ws.id)} · Secrets: ${if (SecurityService.isEncrypted()) "encrypted" else "plain (keystore nahi mila)"} · Background check har 15 min (WorkManager)"))
    }

    private fun testTask(ws: Long) {
        val id = KarenCore.createTask(db, ws, "Test: memory + approval", listOf(
            KarenCore.StepSpec("Note likho", "audit.note", JSONObject().put("text", "Karen OS test task chala")),
            KarenCore.StepSpec("Test baat yaad rakho", "memory.remember", JSONObject().put("text", "Karen OS test ${KarenOsVoice.fmt(KarenDb.now())}").put("kind", "note"),
                approval = ApprovalService.Action.OTHER, reason = "Ye sirf test hai: approval inbox dekhne ke liye.", expectedOutcome = "Memory mein ek test note judega.",
                risks = "Koi asli risk nahi — sirf ek note.", rollback = "Memory se ✕ karke hata do.")), "test")
        KarenOs.runAsync(this, id) { runOnUiThread { toast("Task approval ka intezaar kar raha hai — Inbox kholo"); render() } }
    }

    private fun newWorkspace() {
        val f = EditText(this).apply { hint = "Naam (jaise AutoCut AI)" }
        AlertDialog.Builder(this).setTitle("Naya workspace").setView(f).setPositiveButton("Banao") { _, _ ->
            try { val w = WorkspaceService.create(db, f.text.toString()); WorkspaceService.switchTo(this, db, w.id); render() } catch (e: WorkspaceService.Invalid) { toast(e.message ?: "") }
        }.setNegativeButton("Rehne do", null).show()
    }
    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()
}

/** v1.69 Approval Inbox: every request with details / reason / resources / outcome / risks / rollback; Approve · Reject · Modify. */
class ApprovalInboxActivity : Activity() {
    private lateinit var body: LinearLayout
    private lateinit var db: KarenDb

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        Prefs.init(this)
        db = KarenOs.db(this)
        val (root, c, _) = UiKit.screen(this)
        c.addView(UiKit.appBar(this, "🔔 Approval Inbox", { finish() }))
        c.addView(UiKit.helper(this, "Publish, deploy, payment, delete, keys, client data — Karen ye sab sirf aapki haan ke baad karti hai. Jawab na do to kuch nahi hota (timeout kabhi approval nahi)."))
        body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        c.addView(body)
        setContentView(root)
        render()
    }
    override fun onResume() { super.onResume(); if (::body.isInitialized) render() }

    fun render() {
        body.removeAllViews()
        val ws = WorkspaceService.current(this, db)
        val pend = ApprovalService.pending(db, ws.id)
        body.addView(UiKit.section(this, "Pending (${pend.size})"))
        if (pend.isEmpty()) body.addView(UiKit.helper(this, "Koi approval pending nahi."))
        for (r in pend) body.addView(card(r, true))
        val done = ApprovalService.decided(db, ws.id, 15)
        if (done.isNotEmpty()) body.addView(UiKit.section(this, "Pehle decide kiye"))
        for (r in done) body.addView(card(r, false))
    }

    private fun card(r: ApprovalService.Request, live: Boolean): LinearLayout {
        val box = UiKit.box(this, warn = live)
        box.addView(UiKit.label(this, "${r.action.emoji} ${r.action.hi}: ${r.title}"))
        fun row(k: String, v: String) { if (v.isNotBlank()) box.addView(UiKit.text(this, "$k: $v", 14f)) }
        row("Details", r.details); row("Kyun", r.reason); row("Resources", r.resources.joinToString(", ")); row("Expected outcome", r.expectedOutcome)
        row("Risks", r.risks); row("Rollback", r.rollbackPlan); row("Maanga", KarenOsVoice.fmt(r.createdAt))
        if (!live) { row("Faisla", r.status + (r.decisionNote?.takeIf { it.isNotBlank() }?.let { " — $it" } ?: "")); return box }
        box.addView(UiKit.primary(this, "✅ Approve") { decide { ApprovalService.approve(db, r.id) } })
        box.addView(UiKit.secondary(this, "✏️ Modify") { modify(r) })
        box.addView(UiKit.ghost(this, "⛔ Reject") {
            val f = EditText(this).apply { hint = "Reason (optional)" }
            AlertDialog.Builder(this).setTitle("Reject?").setView(f).setPositiveButton("Reject") { _, _ -> decide { ApprovalService.reject(db, r.id, f.text.toString()) } }.setNegativeButton("Rehne do", null).show()
        })
        return box
    }

    private fun modify(r: ApprovalService.Request) {
        val f = EditText(this).apply { hint = "Badlaav JSON mein, jaise {\"text\": \"naya text\"}"; minLines = 3 }
        AlertDialog.Builder(this).setTitle("Modify + approve").setView(f).setPositiveButton("Save") { _, _ ->
            val o = JsonFix.obj(f.text.toString())
            if (o == null) Toast.makeText(this, "JSON sahi nahi — jaise {\"text\": \"...\"}", Toast.LENGTH_LONG).show()
            else decide { ApprovalService.modify(db, r.id, o, "modified") }
        }.setNegativeButton("Rehne do", null).show()
    }

    private fun decide(f: () -> ApprovalService.Request) {
        try {
            val r = f()
            r.taskId?.let { if (ApprovalService.isApproved(r)) KarenOs.runAsync(this, it) { runOnUiThread { if (!isFinishing) render() } } }
            KarenWork.kick(this)
        } catch (e: ApprovalService.NotPending) { Toast.makeText(this, e.message, Toast.LENGTH_SHORT).show() }
        catch (e: Throwable) { Err.log("ApprovalInbox", e); Toast.makeText(this, "Error: ${e.javaClass.simpleName}", Toast.LENGTH_SHORT).show() }
        render()
    }
}

/** v1.69 persistent audit log viewer (newest first, filter: all / errors / blocked, text search). */
class AuditLogActivity : Activity() {
    private lateinit var list: LinearLayout
    private lateinit var db: KarenDb
    private var filter: String? = null

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        Prefs.init(this)
        db = KarenOs.db(this)
        val (root, c, _) = UiKit.screen(this)
        c.addView(UiKit.appBar(this, "📜 Audit log", { finish() }))
        val q = UiKit.field(this, "Search (action, target…)", "")
        c.addView(q)
        c.addView(UiKit.chips(this, listOf(null to "Sab", AuditLog.ERROR to "Errors", AuditLog.BLOCKED to "Blocked").map { (k, l) ->
            UiKit.chip(this, l).apply { setOnClickListener { filter = k; render(q.text.toString()) } } } + UiKit.chip(this, "🔎").apply { setOnClickListener { render(q.text.toString()) } }))
        list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        c.addView(list)
        setContentView(root)
        render("")
    }

    fun render(query: String) {
        list.removeAllViews()
        val rows = AuditLog.recent(db, 200, null, filter, query)
        if (rows.isEmpty()) list.addView(UiKit.helper(this, "Abhi kuch log nahi hua."))
        for (e in rows) list.addView(UiKit.text(this, AuditLog.line(e, KarenOsVoice::fmt), 13.5f).apply { setPadding(0, UiKit.dp(this@AuditLogActivity, 6), 0, 0) })
    }
}
