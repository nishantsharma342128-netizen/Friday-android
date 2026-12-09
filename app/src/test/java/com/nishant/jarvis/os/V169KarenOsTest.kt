package com.nishant.jarvis.os

import android.content.Context
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** v1.69 Karen OS phase 1: db schema, audit redaction, approvals (timeout ≠ approve), task engine, memory search, voice. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class V169KarenOsTest {
    private lateinit var db: KarenDb
    private var now = 1_800_000_000_000L
    private var ws = 0L

    @Before fun setUp() {
        KarenDb.clock = { now }
        db = KarenDb(RuntimeEnvironment.getApplication(), null)
        KarenDb.useForTests(db)
        ApprovalService.onDecision = { d, r -> KarenCore.onApproval(d, r) }
        MemoryService.embedder = null
        SecurityService.resetLimitersForTests()
        ws = WorkspaceService.ensureDefault(db).id
    }
    @After fun tearDown() { KarenDb.useForTests(null); KarenDb.clock = { System.currentTimeMillis() } }

    @Test fun schemaHasEveryTable() {
        val names = db.readableDatabase.rawQuery("SELECT name FROM sqlite_master WHERE type='table'", null).mapAll { it.getString(0) }
        for (t in KarenDb.TABLES) assertTrue(t, t in names)
        assertEquals("Personal", WorkspaceService.list(db).first().name)
    }

    @Test fun auditNeverStoresSecrets() {
        AuditLog.log(db, ws, AuditLog.KAREN, "test", "https://x.com/api/stats?k=supersecret123", detail = "token ghp_abcdefghijklmnopqrstuvwxyz123456 key AIzaSyA1234567890abcdefghijklmnop")
        val e = AuditLog.recent(db, 1).first()
        assertFalse(e.target, e.target.contains("supersecret123"))
        assertFalse(e.detail, e.detail.contains("ghp_abc"))
        assertFalse(e.detail, e.detail.contains("AIzaSy"))
    }

    private fun draft(taskId: Long? = null) = ApprovalService.Draft(ApprovalService.Action.PUBLISH, "Reel publish", "YouTube pe reel", "plan ke hisaab se",
        listOf("video.mp4"), "Reel live", "galat content public", "video delete karo", taskId, 0)

    @Test fun approvalStateMachineAndTimeoutIsNeverApproval() {
        val id = ApprovalService.request(db, ws, draft())
        assertEquals(1, ApprovalService.pendingCount(db, ws))
        now += 10 * 86_400_000L
        assertTrue(ApprovalService.get(db, id)!!.pending)   // nobody answered: still pending, not approved
        val exp = ApprovalService.expireOverdue(db, 86_400_000L)
        assertEquals(ApprovalService.EXPIRED, exp.single().status)
        assertFalse(ApprovalService.isApproved(exp.single()))
        try { ApprovalService.approve(db, id); fail("decided twice") } catch (_: ApprovalService.NotPending) {}
        val id2 = ApprovalService.request(db, ws, draft())
        assertTrue(ApprovalService.isApproved(ApprovalService.approve(db, id2)))
        try { ApprovalService.request(db, ws, draft().copy(risks = "")); fail("risks required") } catch (_: ApprovalService.Incomplete) {}
    }

    @Test fun taskWaitsForApprovalThenRunsModifiedArgs() {
        val tid = KarenCore.createTask(db, ws, "t", listOf(
            KarenCore.StepSpec("note", "audit.note", JSONObject().put("text", "a")),
            KarenCore.StepSpec("remember", "memory.remember", JSONObject().put("text", "pehla text yaad rakho"), approval = ApprovalService.Action.OTHER, risks = "kuch nahi", rollback = "hata do")))
        assertEquals(KarenCore.WAITING, KarenCore.run(db, tid)!!.status)
        val ap = ApprovalService.pending(db, ws).single()
        assertEquals(KarenCore.WAITING, KarenCore.run(db, tid)!!.status)   // re-run without decision: still waiting
        ApprovalService.modify(db, ap.id, JSONObject().put("text", "AutoCut ka launch March mein hai"))
        assertEquals(KarenCore.DONE, KarenCore.run(db, tid)!!.status)
        assertEquals("AutoCut ka launch March mein hai", MemoryService.items(db, ws).single().text)
    }

    @Test fun rejectedTaskIsCancelledAndNothingRuns() {
        val tid = KarenCore.createTask(db, ws, "t", listOf(KarenCore.StepSpec("forget", "memory.forget", JSONObject().put("id", 1))))
        KarenCore.run(db, tid)
        ApprovalService.reject(db, ApprovalService.pending(db, ws).single().id, "nahi")
        assertEquals(KarenCore.CANCELLED, KarenCore.task(db, tid)!!.status)
    }

    @Test fun transientErrorsRetryWithBackoffThenFail() {
        var calls = 0
        KarenCore.register(KarenCore.Tool("test.flaky", "flaky") { _, _ -> calls++; throw KarenCore.Transient("net") })
        val tid = KarenCore.createTask(db, ws, "flaky", listOf(KarenCore.StepSpec("x", "test.flaky")), maxRetries = 2)
        assertEquals(KarenCore.QUEUED, KarenCore.run(db, tid)!!.status)
        assertTrue(KarenCore.dueTasks(db, now).isEmpty())
        now += KarenCore.backoffMs(1); KarenCore.tick(db, now)
        now += KarenCore.backoffMs(2); KarenCore.tick(db, now)
        assertEquals(KarenCore.FAILED, KarenCore.task(db, tid)!!.status)
        assertEquals(3, calls)
        assertTrue(KarenCore.retry(db, tid))
    }

    @Test fun interruptedTaskResumesWithoutRedoingDoneSteps() {
        val tid = KarenCore.createTask(db, ws, "r", listOf(KarenCore.StepSpec("n", "audit.note", JSONObject().put("text", "x"))))
        db.writableDatabase.execSQL("UPDATE task SET status='running' WHERE id=$tid")
        assertEquals(1, KarenCore.tick(db, now).resumed)
        assertEquals(KarenCore.DONE, KarenCore.task(db, tid)!!.status)
    }

    @Test fun memorySearchRanksAndIsWorkspaceScoped() {
        MemoryService.remember(db, ws, "Mera YouTube channel Phone to Code hai")
        MemoryService.remember(db, ws, "AutoCut AI ka package com.nishant.bolcut hai")
        MemoryService.remember(db, ws, "Mujhe pizza pasand hai")
        val other = WorkspaceService.create(db, "Client A").id
        MemoryService.remember(db, other, "Client A ka channel cooking ke baare mein hai")
        val hits = MemoryService.search(db, ws, "channel ka naam", 3)
        assertTrue(hits.first().item.text.contains("Phone to Code"))
        assertTrue(hits.none { it.item.workspaceId == other })
        try { MemoryService.remember(db, ws, "mera otp 123456 hai"); fail() } catch (_: MemoryService.Refused) {}
        assertEquals(3, MemoryService.count(db, ws))
    }

    @Test fun rateLimiterBucket() {
        var t = 0L
        val r = SecurityService.RateLimiter(2, 60.0) { t }
        assertTrue(r.tryAcquire()); assertTrue(r.tryAcquire()); assertFalse(r.tryAcquire())
        t += 1000; assertTrue(r.tryAcquire())
    }

    @Test fun secretMigrationMovesPlainKeysOnce() {
        val c = RuntimeEnvironment.getApplication().getSharedPreferences("plain_t", Context.MODE_PRIVATE)
        val s = RuntimeEnvironment.getApplication().getSharedPreferences("sec_t", Context.MODE_PRIVATE)
        c.edit().putString("gh_token", "ghp_x").putString("admin_key", "k1").commit()
        assertEquals(2, SecurityService.migratePlain(c, s))
        assertNull(c.getString("gh_token", null))
        assertEquals("ghp_x", s.getString(SecurityService.AM_GH_TOKEN, null))
        assertEquals(0, SecurityService.migratePlain(c, s))
    }

    @Test fun voiceParse() {
        assertEquals(KarenOsVoice.Cmd.Inbox, KarenOsVoice.parse("approvals dikhao"))
        assertEquals(KarenOsVoice.Cmd.Inbox, KarenOsVoice.parse("Karen, kya approve karna hai?"))
        assertEquals(KarenOsVoice.Cmd.Tasks, KarenOsVoice.parse("kaun se kaam chal rahe hain"))
        assertEquals(KarenOsVoice.Cmd.Home, KarenOsVoice.parse("karen os kholo"))
        assertEquals(KarenOsVoice.Cmd.Audit, KarenOsVoice.parse("audit log dikhao"))
        assertEquals(KarenOsVoice.Cmd.MemorySearch("channel"), KarenOsVoice.parse("memory mein dhundo channel"))
        assertEquals(KarenOsVoice.Cmd.SwitchWorkspace("autocut"), KarenOsVoice.parse("autocut workspace kholo"))
        for (s in listOf("kya chal raha hai", "youtube kholo", "torch on", "kya yaad hai mere baare mein", "autocut stats batao")) assertNull(s, KarenOsVoice.parse(s))
    }

    @Test fun aiFacadeFallsBackAndAudits() {
        val orig = KarenAi.backends
        try {
            KarenAi.backends = listOf(
                object : KarenAi.Backend { override val id = "a"; override fun available() = true; override fun complete(system: String, user: String, maxTokens: Int, temperature: Double, json: Boolean): String = throw KarenAi.AiFailure(KarenAi.Fail.QUOTA) },
                object : KarenAi.Backend { override val id = "b"; override fun available() = true; override fun complete(system: String, user: String, maxTokens: Int, temperature: Double, json: Boolean) = "{\"ok\": true}" })
            assertTrue(KarenAi.askJson("t", "s", "u", "{ok:boolean}").getBoolean("ok"))
        } finally { KarenAi.backends = orig }
    }
}
