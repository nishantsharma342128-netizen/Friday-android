package com.nishant.jarvis.os

import com.nishant.jarvis.HfPolicy
import com.nishant.jarvis.HfResults
import com.nishant.jarvis.HfRouter
import com.nishant.jarvis.HfTools
import com.nishant.jarvis.RiskPolicy
import com.nishant.jarvis.V146
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** v1.70 Karen OS tools in HfTools (os_tasks / os_approvals / os_memory_search / os_workspace_switch), RiskPolicy → ApprovalService, hf.* task steps. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class V170KarenOsToolsTest {
    private lateinit var db: KarenDb
    private var now = 1_800_000_000_000L
    private var ws = 0L
    private val app get() = RuntimeEnvironment.getApplication()
    private val ran = ArrayList<String>()

    @Before fun setUp() {
        KarenDb.clock = { now }
        db = KarenDb(app, null)
        KarenDb.useForTests(db)
        ApprovalService.onDecision = { d, r -> KarenCore.onApproval(d, r) }
        MemoryService.embedder = null
        SecurityService.resetLimitersForTests()
        RiskPolicy.useStore(RiskPolicy.MemStore())
        ws = WorkspaceService.currentId(app, db)
        ran.clear()
        KarenCore.hfExec = { t, args, _ -> ran.add(t.id); HfResults.R(t.id, "✅ ${t.title} ho gaya", args.filterKeys { !it.startsWith("_") }) }
    }
    @After fun tearDown() { KarenCore.hfExec = null; KarenDb.useForTests(null); KarenDb.clock = { System.currentTimeMillis() }; RiskPolicy.useStore(RiskPolicy.MemStore()) }

    private fun run(name: String, args: Map<String, String> = emptyMap(), heard: String = "", source: String = "voice") = KarenOsTools.run(app, db, name, args, heard, source)!!
    private fun publishDraft(taskId: Long? = null) = ApprovalService.Draft(ApprovalService.Action.PUBLISH, "Reel publish", "YouTube pe reel", "plan",
        listOf("video.mp4"), "Reel live", "galat content public", "video delete karo", taskId, 0)

    // ------------------------------------------------------------------ registry + routing
    @Test fun toolsAreInTheRegistryAndRouteByVoice() {
        for (id in KarenOsTools.IDS) {
            val t = HfTools.byId(id); assertNotNull(id, t)
            assertTrue(id, t!!.exec.substringAfter(':') in V146.NATIVES)
            assertFalse("$id not on the lock screen", t.lockOk)
            for (e in t.examples) assertEquals(e, id, HfRouter.route(e)?.tool)
        }
        assertEquals(HfTools.Risk.CONFIRM, HfTools.byId(KarenOsTools.APPROVALS)!!.risk)
        val r = HfRouter.route("approval 7 approve karo")!!
        assertEquals("approve", r.args["action"]); assertEquals("7", r.args["id"])
        assertEquals("reject", HfRouter.route("reject 4")!!.args["action"])
        // other commands untouched
        for (s in listOf("torch on karo", "youtube kholo", "kya yaad hai mere baare mein", "autocut stats batao")) assertFalse(s, HfRouter.route(s)?.tool in KarenOsTools.IDS)
    }

    @Test fun voiceParsesOnlyExplicitNumberedDecisions() {
        assertEquals(KarenOsVoice.Cmd.Decide(3, true), KarenOsVoice.parse("approval 3 approve karo"))
        assertEquals(KarenOsVoice.Cmd.Decide(5, false), KarenOsVoice.parse("Karen, reject 5"))
        assertEquals(KarenOsVoice.Cmd.Decide(4, false), KarenOsVoice.parse("4 number wali approval reject karo"))
        assertEquals(KarenOsVoice.Cmd.Decide(2, false), KarenOsVoice.parse("approval 2 na manzoor"))
        for (s in listOf("sab approve kar do", "approve karo", "approval approve karo", "haan kar do")) assertFalse(s, KarenOsVoice.parse(s) is KarenOsVoice.Cmd.Decide)
        assertEquals(KarenOsVoice.Cmd.Inbox, KarenOsVoice.parse("approvals dikhao"))   // v1.69 phrases unchanged
    }

    @Test fun policyAsksBeforeDecidingButNotForListing() {
        val t = HfTools.byId(KarenOsTools.APPROVALS)!!
        assertEquals(HfPolicy.Verdict.RUN, HfPolicy.verdict(t, mapOf("action" to "list"), HfPolicy.Ctx()))
        assertEquals(HfPolicy.Verdict.CONFIRM, HfPolicy.verdict(t, mapOf("action" to "approve", "id" to "3"), HfPolicy.Ctx()))
        assertEquals(HfPolicy.Verdict.CONFIRM, HfPolicy.verdict(t, mapOf("action" to "reject", "id" to "3"), HfPolicy.Ctx()))
        assertEquals(HfPolicy.Verdict.RUN, HfPolicy.verdict(HfTools.byId(KarenOsTools.TASKS)!!, emptyMap(), HfPolicy.Ctx()))
        assertEquals(HfPolicy.Verdict.UNLOCK_FIRST, HfPolicy.verdict(HfTools.byId(KarenOsTools.MEMORY)!!, mapOf("query" to "x"), HfPolicy.Ctx(locked = true)))
    }

    // ------------------------------------------------------------------ os_tasks
    @Test fun osTasksListsOpenTasksAndOneStatus() {
        assertTrue(run(KarenOsTools.TASKS).text.contains("koi kaam nahi"))
        val tid = KarenCore.createTask(db, ws, "Weekly report", listOf(KarenCore.StepSpec("note", "audit.note", JSONObject().put("text", "a"))))
        val l = run(KarenOsTools.TASKS, mapOf("action" to "list"))
        assertEquals("1", l.data["open"]); assertTrue(l.text, l.text.contains("#$tid Weekly report")); assertEquals("home", l.open)
        KarenCore.run(db, tid)
        val s = run(KarenOsTools.TASKS, mapOf("action" to "status", "id" to "$tid"))
        assertEquals(KarenCore.DONE, s.data["status"]); assertTrue(s.text, s.text.contains("100%"))
        // another workspace's task is not shown
        val other = WorkspaceService.create(db, "Client A", WorkspaceService.CLIENT).id
        val t2 = KarenCore.createTask(db, other, "Secret", listOf(KarenCore.StepSpec("note", "audit.note")))
        assertTrue(run(KarenOsTools.TASKS, mapOf("id" to "$t2")).text.contains("nahi mila"))
    }

    // ------------------------------------------------------------------ os_approvals
    @Test fun osApprovalsListsAndNeverApprovesWithoutHisWords() {
        val id = ApprovalService.request(db, ws, publishDraft())
        val l = run(KarenOsTools.APPROVALS)
        assertEquals("1", l.data["pending"]); assertTrue(l.text, l.text.contains("#$id")); assertEquals("inbox", l.open)
        // the AI choosing approve, a vague sentence, the wrong number, or a remote source: nothing is decided
        run(KarenOsTools.APPROVALS, mapOf("action" to "approve", "id" to "$id"), heard = "sab approve kar do")
        run(KarenOsTools.APPROVALS, mapOf("action" to "approve", "id" to "$id"), heard = "")
        run(KarenOsTools.APPROVALS, mapOf("action" to "approve", "id" to "$id"), heard = "approval ${id + 1} approve karo")
        run(KarenOsTools.APPROVALS, mapOf("action" to "approve", "id" to "$id"), heard = "approval $id reject karo")
        run(KarenOsTools.APPROVALS, mapOf("action" to "approve", "id" to "$id"), heard = "approval $id approve karo", source = "telegram")
        assertTrue(ApprovalService.get(db, id)!!.pending)
        // his own words → approved
        val ok = run(KarenOsTools.APPROVALS, mapOf("action" to "approve", "id" to "$id"), heard = "approval $id approve karo")
        assertEquals(ApprovalService.APPROVED, ok.data["decided"])
        assertTrue(ApprovalService.isApproved(ApprovalService.get(db, id)))
        // once only
        assertTrue(run(KarenOsTools.APPROVALS, mapOf("action" to "reject", "id" to "$id"), heard = "approval $id reject karo").text.contains("pehle hi"))
    }

    @Test fun timeoutIsNeverApprovalEvenThroughTheTool() {
        val tid = KarenCore.createTask(db, ws, "Deploy site", listOf(KarenCore.StepSpec("deploy", "hf.file_delete", JSONObject())))
        assertEquals(KarenCore.WAITING, KarenCore.run(db, tid)!!.status)
        val ap = ApprovalService.pending(db, ws).single()
        now += 30L * 86_400_000L
        assertEquals(KarenCore.WAITING, KarenCore.run(db, tid)!!.status)   // a month unanswered: still waiting, nothing ran
        assertTrue(ran.isEmpty())
        ApprovalService.expireOverdue(db, 86_400_000L)
        assertEquals(KarenCore.CANCELLED, KarenCore.task(db, tid)!!.status)
        val late = run(KarenOsTools.APPROVALS, mapOf("action" to "approve", "id" to "${ap.id}"), heard = "approval ${ap.id} approve karo")
        assertEquals(ApprovalService.EXPIRED, late.data["decided"])
        assertEquals(KarenCore.CANCELLED, KarenCore.run(db, tid)!!.status)
        assertTrue(ran.isEmpty())
    }

    @Test fun rejectByVoiceCancelsTheTask() {
        val tid = KarenCore.createTask(db, ws, "Cleanup", listOf(KarenCore.StepSpec("delete", "hf.file_delete", JSONObject().put("index", 1))))
        KarenCore.run(db, tid)
        val ap = ApprovalService.pending(db, ws).single()
        assertEquals(ApprovalService.Action.DESTRUCTIVE, ap.action)
        run(KarenOsTools.APPROVALS, mapOf("action" to "reject", "id" to "${ap.id}"), heard = "approval ${ap.id} reject karo")
        assertEquals(KarenCore.CANCELLED, KarenCore.task(db, tid)!!.status)
        assertTrue(ran.isEmpty())
    }

    // ------------------------------------------------------------------ memory + workspace
    @Test fun memorySearchAndWorkspaceSwitch() {
        MemoryService.remember(db, ws, "AutoCut ka launch March mein hai", "fact")
        val m = run(KarenOsTools.MEMORY, mapOf("query" to "launch"))
        assertEquals("1", m.data["hits"]); assertTrue(m.text, m.text.contains("March"))
        assertTrue(run(KarenOsTools.MEMORY, emptyMap()).text.contains("Kya dhundna"))
        val c = WorkspaceService.create(db, "AutoCut AI")
        val sw = run(KarenOsTools.WORKSPACE, mapOf("name" to "autocut"))
        assertEquals("true", sw.data["switched"]); assertEquals(c.id, WorkspaceService.currentId(app, db))
        assertEquals("0", run(KarenOsTools.MEMORY, mapOf("query" to "launch")).data["hits"])   // memory is per workspace
        assertEquals("false", run(KarenOsTools.WORKSPACE, mapOf("name" to "zzz")).data["switched"])
        assertEquals(c.id, WorkspaceService.currentId(app, db))
    }

    // ------------------------------------------------------------------ RiskPolicy → ApprovalService
    private fun decide(id: String, args: Map<String, String> = emptyMap(), words: String = "", client: Boolean = false) = RiskApproval.forTool(HfTools.byId(id)!!, args, words, client)
    private fun cat(d: RiskApproval.Decision) = (d as? RiskApproval.Decision.NeedsApproval)?.action

    @Test fun riskCategoriesMapToApprovals() {
        assertEquals(ApprovalService.Action.DEPLOY, cat(decide("site_publish")))
        assertEquals(ApprovalService.Action.PUBLISH, cat(decide("autopilot")))
        assertEquals(ApprovalService.Action.DESTRUCTIVE, cat(decide("file_delete", mapOf("index" to "1"))))
        assertEquals(ApprovalService.Action.DESTRUCTIVE, cat(decide("files", mapOf("action" to "delete"))))
        assertEquals(ApprovalService.Action.CREDENTIALS, cat(decide("app_lock")))
        assertEquals(ApprovalService.Action.CREDENTIALS, cat(decide("app_lock_schedule")))
        assertEquals(ApprovalService.Action.CLIENT_DATA_SHARE, cat(decide("drive_save_result", client = true)))
        assertEquals(ApprovalService.Action.CLIENT_DATA_SHARE, cat(decide("drive_save_result", words = "client ka data drive pe save karo")))
        assertEquals(ApprovalService.Action.OTHER, cat(decide("drive_save_result")))           // CONFIRM tool, own workspace: still waits for him
        assertEquals(RiskApproval.Decision.Run, decide("note_save", mapOf("text" to "doodh lana")))
        assertEquals(RiskApproval.Decision.Run, decide("reminders_list"))
        // never: payments / passwords are refused, not queued
        assertTrue(decide("chat", mapOf("query" to "paytm se 500 rupaye pay karo")) is RiskApproval.Decision.Refuse)
        assertTrue(decide("note_save", mapOf("text" to "mera upi pin 1234 hai")) is RiskApproval.Decision.Refuse)
        // no payment approval category is ever produced
        for (a in RiskPolicy.Act.values()) assertNotEquals(a.name, ApprovalService.Action.PAYMENT, RiskApproval.category(a, "x", "pay upi"))
        for (t in HfTools.ALL) for (client in listOf(false, true)) assertNotEquals(t.id, ApprovalService.Action.PAYMENT, cat(RiskApproval.forTool(t, emptyMap(), "", client)))
    }

    // ------------------------------------------------------------------ KarenCore step runner → real HfTools via HandsFree
    @Test fun hfStepsRunSafeToolsAndGateRiskyOnes() {
        val ids = KarenCore.hfToolIds()
        assertTrue(ids.toString(), "hf.note_save" in ids && "hf.reminders_list" in ids && "hf.file_delete" in ids)
        for (bad in listOf("hf.call", "hf.wa_message", "hf.share_text", "hf.os_approvals", "hf.os_tasks", "hf.design_buy", "hf.persona_switch", "hf.settings")) assertFalse(bad, bad in ids)
        assertNull(KarenCore.tool("hf.os_approvals")); assertNull(KarenCore.tool("hf.call")); assertNull(KarenCore.tool("hf.nope"))

        // safe → runs straight through HandsFree
        val t1 = KarenCore.createTask(db, ws, "Note", listOf(KarenCore.StepSpec("note", "hf.note_save", JSONObject().put("text", "kal doodh lana"))))
        val d1 = KarenCore.run(db, t1)!!
        assertEquals(KarenCore.DONE, d1.status); assertEquals(listOf("note_save"), ran)
        assertEquals("kal doodh lana", JSONObject(d1.outputJson!!).getString("text"))
        assertEquals(0, ApprovalService.pendingCount(db))

        // risky → Approval Inbox first; runs only after HIS approve
        ran.clear()
        val t2 = KarenCore.createTask(db, ws, "Purani file hatao", listOf(KarenCore.StepSpec("delete", "hf.file_delete", JSONObject().put("index", 2))))
        assertEquals(KarenCore.WAITING, KarenCore.run(db, t2)!!.status)
        assertTrue(ran.isEmpty())
        val ap = ApprovalService.pending(db, ws).single()
        assertEquals(ApprovalService.Action.DESTRUCTIVE, ap.action)
        ApprovalService.approve(db, ap.id)
        assertEquals(KarenCore.DONE, KarenCore.run(db, t2)!!.status)
        assertEquals(listOf("file_delete"), ran)

        // client workspace: sending data out needs a client-data approval
        val cw = WorkspaceService.create(db, "Client B", WorkspaceService.CLIENT).id
        KarenCore.createTask(db, cw, "Report Drive pe", listOf(KarenCore.StepSpec("drive", "hf.drive_save_result", JSONObject()))).let { KarenCore.run(db, it) }
        assertEquals(ApprovalService.Action.CLIENT_DATA_SHARE, ApprovalService.pending(db, cw).single().action)

        // payment / password work is refused when the task is made
        try { KarenCore.createTask(db, ws, "Pay", listOf(KarenCore.StepSpec("pay", "hf.chat", JSONObject().put("query", "gpay se 500 bhejo")))); fail("payment must be refused") } catch (_: IllegalArgumentException) {}
        // Modify can't turn an approved step into a never-do one
        val t3 = KarenCore.createTask(db, ws, "Note 2", listOf(KarenCore.StepSpec("note", "hf.note_save", JSONObject().put("text", "x"), approval = ApprovalService.Action.OTHER, risks = "kuch nahi", rollback = "hata do")))
        KarenCore.run(db, t3)
        val ap3 = ApprovalService.pending(db, ws).single { it.taskId == t3 }
        ran.clear()
        ApprovalService.modify(db, ap3.id, JSONObject().put("text", "mera password abc123 hai"))
        assertEquals(KarenCore.FAILED, KarenCore.run(db, t3)!!.status)
        assertTrue(ran.isEmpty())
    }

    @Test fun hfStepFailsCleanlyWhenHandsFreeIsMissingOrErrors() {
        KarenCore.hfExec = { t, _, _ -> HfResults.R(t.id, "❌ nahi hua") }
        val t = KarenCore.createTask(db, ws, "Note", listOf(KarenCore.StepSpec("note", "hf.note_save", JSONObject().put("text", "a"))))
        val r = KarenCore.run(db, t)!!
        assertEquals(KarenCore.FAILED, r.status); assertTrue(r.error!!, r.error!!.contains("nahi hua"))
        KarenCore.hfExec = null
        val t2 = KarenCore.createTask(db, ws, "Note", listOf(KarenCore.StepSpec("note", "hf.note_save", JSONObject().put("text", "a"))))
        assertEquals(KarenCore.QUEUED, KarenCore.run(db, t2)!!.status)   // transient: retried later with backoff
        val t3 = KarenCore.createTask(db, ws, "Note", listOf(KarenCore.StepSpec("note", "hf.note_save", JSONObject())))
        assertEquals(KarenCore.FAILED, KarenCore.run(db, t3)!!.status)    // required arg missing
    }
}
