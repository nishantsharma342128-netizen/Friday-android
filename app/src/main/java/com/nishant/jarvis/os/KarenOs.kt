package com.nishant.jarvis.os

import android.content.Context
import android.os.Build
import androidx.work.BackoffPolicy
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequest
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import com.nishant.jarvis.BrainEngine
import com.nishant.jarvis.DocVec
import com.nishant.jarvis.Err
import com.nishant.jarvis.Net
import com.nishant.jarvis.Prefs
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * v1.69 Karen OS wiring: app context, the one database, approval → task resume, Gemini embeddings for memory (his key only),
 * the background executor and the WorkManager schedule. Called from [com.nishant.jarvis.JarvisApp.onCreate]; every screen /
 * voice entry also calls [init] (idempotent) so a cold start from a notification works.
 */
object KarenOs {
    @Volatile private var app: Context? = null
    @Volatile private var started = false
    val executor: ExecutorService by lazy { Executors.newSingleThreadExecutor { r -> Thread(r, "karen-os").apply { isDaemon = true } } }

    fun init(ctx: Context) {
        val a = ctx.applicationContext ?: ctx
        app = a
        if (started) return
        synchronized(this) {
            if (started) return
            started = true
            KarenAi.init(a)
            ApprovalService.onDecision = { db, r -> KarenCore.onApproval(db, r) }
            MemoryService.embedder = GeminiEmbedder
            // v1.70: task steps `hf.<tool>` run real registry tools through HandsFree (risk-gated in KarenCore / RiskApproval)
            KarenCore.hfExec = { t, args, heard -> com.nishant.jarvis.HandsFree.exec(a, t, args, heard) }
        }
    }

    fun db(ctx: Context): KarenDb { init(ctx); return KarenDb.get(ctx) }
    fun dbOrNull(): KarenDb? = app?.let { try { KarenDb.get(it) } catch (t: Throwable) { Err.log("KarenOs", t); null } }
    fun currentWorkspaceOrDefault(): Long {
        val c = app; val db = dbOrNull() ?: return 0L
        return if (c != null) WorkspaceService.currentId(c, db) else WorkspaceService.ensureDefault(db).id
    }

    /** Old "yaad rakhna" facts → the default (Personal) workspace's searchable memory, once each. */
    fun syncLongMemory(db: KarenDb): Int = try {
        MemoryService.importLongMemory(db, WorkspaceService.ensureDefault(db).id, BrainEngine.memory.all())
    } catch (t: Throwable) { Err.log("KarenOs", t); 0 }

    /** Runs a task now on the OS thread. */
    fun runAsync(ctx: Context, taskId: Long, then: ((KarenCore.Task?) -> Unit)? = null) {
        val db = db(ctx)
        executor.execute { val t = try { KarenCore.run(db, taskId) } catch (e: Throwable) { Err.log("KarenOs", e); null }; then?.invoke(t) }
    }

    fun underRobolectric(): Boolean = Build.FINGERPRINT?.contains("robolectric", true) == true

    /** WorkManager: the 15-minute scheduler pass. Skipped under unit tests (no WorkManager db there). */
    fun startBackground(ctx: Context) {
        init(ctx)
        if (underRobolectric()) return
        try { KarenWork.schedule(ctx) } catch (t: Throwable) { Err.log("KarenOs", t) }
    }

    /** Gemini embeddings with his key (RETRIEVAL_DOCUMENT / RETRIEVAL_QUERY, 256 dims, same as PDF chat). Never on the main thread. */
    object GeminiEmbedder : MemoryService.Embedder {
        private const val URL = "https://generativelanguage.googleapis.com/v1beta/models/${DocVec.MODEL}:batchEmbedContents"
        private fun embed(text: String, query: Boolean): FloatArray? {
            if (Prefs.apiKey.isBlank() || android.os.Looper.myLooper() == android.os.Looper.getMainLooper()) return null
            if (!SecurityService.limiter("gemini").tryAcquire()) return null
            return try { DocVec.parseBatch(Net.postJson(URL, DocVec.batchBody(listOf(text), query), mapOf("x-goog-api-key" to Prefs.apiKey), timeoutMs = 20_000)).firstOrNull() }
            catch (t: Throwable) { Err.log("KarenOs.embed", t); null }
        }
        override fun doc(text: String) = embed(text, false)
        override fun query(text: String) = embed(text, true)
    }
}

/** The WorkManager worker: one [KarenCore.tick] (resume interrupted tasks, run due retries and scheduled workflows). */
class KarenWorker(ctx: Context, params: WorkerParameters) : Worker(ctx, params) {
    override fun doWork(): Result = try {
        val db = KarenOs.db(applicationContext)
        val r = KarenCore.tick(db)
        if (r.ran + r.workflowsStarted + r.resumed > 0)
            AuditLog.log(db, WorkspaceService.ensureDefault(db).id, AuditLog.SYSTEM, "scheduler_tick", "workmanager", AuditLog.OK, "ran=${r.ran} workflows=${r.workflowsStarted} resumed=${r.resumed}")
        AuditLog.prune(db)
        Result.success()
    } catch (t: Throwable) {
        Err.log("KarenWorker", t)
        if (runAttemptCount < 3) Result.retry() else Result.failure()
    }
}

object KarenWork {
    const val PERIODIC = "karen_os_tick"
    const val NOW = "karen_os_tick_now"
    fun periodic(): PeriodicWorkRequest = PeriodicWorkRequestBuilder<KarenWorker>(15, TimeUnit.MINUTES)
        .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS).addTag(PERIODIC).build()
    fun schedule(ctx: Context) {
        WorkManager.getInstance(ctx).enqueueUniquePeriodicWork(PERIODIC, ExistingPeriodicWorkPolicy.KEEP, periodic())
    }
    /** One immediate pass (e.g. after an approval) — survives the screen closing. */
    fun kick(ctx: Context) {
        if (KarenOs.underRobolectric()) return
        try { WorkManager.getInstance(ctx).enqueueUniqueWork(NOW, ExistingWorkPolicy.REPLACE, OneTimeWorkRequestBuilder<KarenWorker>().addTag(NOW).build()) } catch (t: Throwable) { Err.log("KarenWork", t) }
    }
}
