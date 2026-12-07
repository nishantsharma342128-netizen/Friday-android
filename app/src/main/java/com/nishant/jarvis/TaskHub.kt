package com.nishant.jarvis

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import java.util.concurrent.CopyOnWriteArrayList

/**
 * v1.67 (his ask, Nov 3 2:37–2:40 PM): ISHA is the boss — JARVIS (coding) and FRIDAY (YouTube/Insta/video) work UNDER her.
 * "ISHA, ek gym website bana" → ISHA: "Ok sir, JARVIS ko de rahi hu" → JARVIS works in the BACKGROUND (this hub + [TaskHubService],
 * a foreground service so it keeps going when he minimises the app or locks the screen) → ISHA gives short progress lines
 * ("JARVIS ne design bana liya") → "Sir, website ready hai, dekhoge?" → "open karo" opens it.
 *
 * THE one delegation layer: every background job of a teammate goes through here (job queue + state + progress events +
 * completion + the "open karo" target). Pure part = [TaskHubCore] (unit-tested); Android part = [TaskHub].
 */
object TaskHubCore {
    enum class Kind(val id: String, val owner: String, val noun: String, val fem: Boolean) {
        WEBSITE("website", Persona.JARVIS, "website", true),
        APP("app", Persona.JARVIS, "app", false),
        SITE_EDIT("site_edit", Persona.JARVIS, "website", true),
        IMAGE("image", Persona.FRIDAY, "image", true);
        companion object { fun of(id: String) = values().firstOrNull { it.id == id } }
    }
    enum class State { QUEUED, RUNNING, ASK, DONE, FAILED, CANCELLED }

    data class Job(val id: String, val kind: Kind, val request: String, val state: State = State.QUEUED, val pct: Int = 0,
                   val stage: String = "", val target: String = "", val error: String = "", val ask: String = "",
                   val created: Long = 0L, val finished: Long = 0L, val opened: Boolean = false) {
        val owner: String get() = kind.owner
        val active: Boolean get() = state == State.QUEUED || state == State.RUNNING
        fun json(): JSONObject = JSONObject().put("id", id).put("kind", kind.id).put("request", request).put("state", state.name).put("pct", pct)
            .put("stage", stage).put("target", target).put("error", error).put("ask", ask).put("created", created).put("finished", finished).put("opened", opened)
    }
    fun fromJson(j: JSONObject): Job? = try {
        val k = Kind.of(j.optString("kind")) ?: throw IllegalArgumentException("kind")
        Job(j.getString("id"), k, j.optString("request"), State.valueOf(j.optString("state", "QUEUED")), j.optInt("pct"), j.optString("stage"),
            j.optString("target"), j.optString("error"), j.optString("ask"), j.optLong("created"), j.optLong("finished"), j.optBoolean("opened"))
    } catch (_: Exception) { null }
    fun encode(jobs: List<Job>): String = JSONArray().apply { jobs.takeLast(20).forEach { put(it.json()) } }.toString()
    fun decode(s: String?): List<Job> = try { val a = JSONArray(s ?: "[]"); (0 until a.length()).mapNotNull { fromJson(a.getJSONObject(it)) } } catch (_: Exception) { emptyList() }

    fun display(p: String) = "Friday"   // v0.5.0: one visible name
    private fun rh(owner: String) = if (owner == Persona.JARVIS) "raha" else "rahi"
    private fun liya(owner: String) = if (owner == Persona.JARVIS) "liya" else "li"

    /** What kind of background job a coding/content request is (null = not a background job). Pure. */
    fun kindFor(request: String, nativeApp: Boolean): Kind = if (nativeApp) Kind.APP else Kind.WEBSITE

    /** ISHA's hand-off line (she stays on screen; the teammate works behind her). */
    fun startLine(kind: Kind, seed: Int = 0): String {
        val n = display(kind.owner)
        val first = listOf("Ok sir, $n ko de rahi hu.", "Theek hai sir, ye $n ka kaam hai, usko de rahi hu.", "Done sir, $n ko bol diya.")[Math.floorMod(seed, 3)]
        val what = when (kind) { Kind.SITE_EDIT -> "badlav"; else -> kind.noun }
        return "$first $n background mein $what bana ${rh(kind.owner)} hai, aap mujhse baat karte raho. Ready hote hi bataungi."
    }

    /** Short progress line from a pipeline stage ("" = nothing worth saying). One per stage. */
    fun stageOf(raw: String): String {
        val s = raw.lowercase(Locale.ROOT)
        return when {
            s.contains("guard") || s.contains("check") || s.contains("hacker") -> "check"
            s.contains("repair") || s.contains("fix") -> "fix"
            s.contains("design") || s.contains("plan") -> "design"
            s.contains("code") || s.contains("build") || s.contains("file") -> "code"
            s.contains("image") || s.contains("prompt") || s.contains("draw") -> "draw"
            else -> ""
        }
    }
    fun progressLine(job: Job, stage: String): String {
        val n = display(job.owner)
        return when (stage) {
            "design" -> "Sir, $n ne design soch ${liya(job.owner)}, ab code likh ${rh(job.owner)} hai."
            "code" -> "$n code likh ${rh(job.owner)} hai, sir."
            "check" -> "Sir, $n ne ${job.kind.noun} bana ${liya(job.owner)}, ab hacker check aur design check chal raha hai."
            "fix" -> "$n ek chhoti galti theek kar ${rh(job.owner)} hai."
            "draw" -> "$n ${job.kind.noun} bana ${rh(job.owner)} hai, bas thoda sa aur."
            else -> ""
        }
    }
    fun doneLine(job: Job): String = when (job.kind) {
        Kind.WEBSITE -> "Sir, website ready hai, dekhoge?"
        Kind.SITE_EDIT -> "Sir, website mein badlav ho gaya, dekhoge?"
        Kind.APP -> "Sir, app ready hai, dekhoge? Install karna ho to bolo app install karo."
        Kind.IMAGE -> "Sir, Friday ne image bana di, dekhoge?"
    }
    fun failLine(job: Job, reason: String): String = "Sir, ${display(job.owner)} ka kaam ruk gaya: ${reason.take(140)}. Dobara bolo to phir try karwa dungi."
    fun askLine(job: Job, q: String): String = "Sir, ${display(job.owner)} puchh ${rh(job.owner)} hai: ${q.take(200)}"
    fun statusLine(jobs: List<Job>, who: String? = null): String {
        val mine = jobs.filter { who == null || it.owner == who }
        val run = mine.lastOrNull { it.active }
        if (run != null) return "Sir, ${display(run.owner)} pe kaam chal raha hai: ${run.kind.noun}" + (if (run.pct > 0) ", lagbhag ${run.pct}% ho gaya." else ".") + " Main bata dungi jab ready ho."
        val done = mine.lastOrNull { it.state == State.DONE }
        if (done != null) return "Sir, ${display(done.owner)} ka last kaam (${done.kind.noun}) ready hai. Bolo open karo to dikha dungi."
        return if (who != null) "Sir, ${display(who)} abhi free hai. Kuch banwana ho to mujhe bolo, main ${display(who)} ko de dungi." else "Sir, abhi koi kaam nahi chal raha."
    }
}

/** Android part: runs the jobs on their own threads (not tied to any screen) + keeps [TaskHubService] alive while one runs. */
object TaskHub {
    private const val SP = "taskhub"
    @Volatile private var cache: List<TaskHubCore.Job>? = null
    val listeners = CopyOnWriteArrayList<(TaskHubCore.Job) -> Unit>()
    private val cancelled = java.util.Collections.synchronizedSet(HashSet<String>())

    /** Runner per kind: (ctx, job, progress(pct, stage)) → target id. Tests swap these in. */
    fun interface Runner { fun run(ctx: Context, job: TaskHubCore.Job, progress: (Int, String) -> Unit): String }
    class Ask(val question: String) : Exception(question)
    val runners = HashMap<TaskHubCore.Kind, Runner>()
    /** Tests: run synchronously on the caller thread (Robolectric). */
    @Volatile var inline = false
    /** Tests: last line ISHA spoke through the hub. */
    @Volatile var lastLine = ""
    var speak: (String) -> Unit = { l -> try { Assistant.say(l) } catch (_: Throwable) {} }

    private fun sp(ctx: Context) = ctx.applicationContext.getSharedPreferences(SP, Context.MODE_PRIVATE)
    fun jobs(ctx: Context): List<TaskHubCore.Job> = cache ?: TaskHubCore.decode(sp(ctx).getString("jobs", "[]")).also { cache = it }
    @Synchronized private fun put(ctx: Context, j: TaskHubCore.Job) {
        val l = jobs(ctx).filter { it.id != j.id } + j
        cache = l.takeLast(20); sp(ctx).edit().putString("jobs", TaskHubCore.encode(l)).apply()
        listeners.forEach { try { it(j) } catch (_: Throwable) {} }
    }
    fun get(ctx: Context, id: String) = jobs(ctx).firstOrNull { it.id == id }
    fun running(ctx: Context) = jobs(ctx).filter { it.active }
    /** The job "open karo / dekhoge" means: the newest finished one (or the running one). */
    fun lastDone(ctx: Context, within: Long = 6 * 60 * 60_000L, now: Long = System.currentTimeMillis()) =
        jobs(ctx).lastOrNull { it.state == TaskHubCore.State.DONE && now - it.finished < within }
    fun reset(ctx: Context) { cache = emptyList(); sp(ctx).edit().clear().apply(); cancelled.clear(); lastLine = "" }
    fun cancel(ctx: Context, id: String) { cancelled.add(id); get(ctx, id)?.let { if (it.active) put(ctx, it.copy(state = TaskHubCore.State.CANCELLED, finished = System.currentTimeMillis())) } }
    fun isCancelled(id: String) = id in cancelled

    private fun say(line: String) { if (line.isBlank()) return; lastLine = line; speak(line) }

    /** ISHA hands [request] to the teammate that owns [kind]; returns the job (already running in the background). */
    fun delegate(ctx: Context, kind: TaskHubCore.Kind, request: String, target: String = "", announce: Boolean = true): TaskHubCore.Job {
        val app = ctx.applicationContext
        val now = System.currentTimeMillis()
        val job = TaskHubCore.Job("j$now", kind, request.trim(), TaskHubCore.State.QUEUED, 0, "", target, created = now)
        put(app, job)
        try { RouteProbe.hit("tool", "team_job"); RouteProbe.hit("owner", kind.owner) } catch (_: Throwable) {}
        try { McuStore.log(kind.owner, request.take(80), "Friday se mila") } catch (_: Throwable) {}
        try { Assistant.addLog("SYS", "🧩 Friday → ${TaskHubCore.display(kind.owner)}: ${kind.noun} (background)") } catch (_: Throwable) {}
        if (announce) say(TaskHubCore.startLine(kind, (now / 1000 % 3).toInt()))
        if (!inline) TaskHubService.start(app)
        val work = Runnable { runJob(app, job) }
        if (inline) work.run() else Thread(work, "taskhub-" + job.id).start()
        return job
    }

    private fun runJob(ctx: Context, j0: TaskHubCore.Job) {
        var j = j0.copy(state = TaskHubCore.State.RUNNING, pct = 3)
        put(ctx, j)
        val said = HashSet<String>()
        var lastSaidAt = 0L
        val runner = runners[j.kind] ?: defaultRunner(j.kind)
        try {
            val target = runner.run(ctx, j) { pct, raw ->
                if (isCancelled(j.id)) throw EdithGen.Cancelled()
                val st = TaskHubCore.stageOf(raw)
                j = j.copy(pct = pct.coerceIn(j.pct, 99), stage = st.ifBlank { j.stage }); put(ctx, j)
                if (!inline) TaskHubService.update(ctx, j)
                val now = System.currentTimeMillis()
                if (st.isNotBlank() && st !in said && (inline || now - lastSaidAt > 12_000L)) { said.add(st); lastSaidAt = now; post { say(TaskHubCore.progressLine(j, st)) } }
            }
            if (isCancelled(j.id)) return
            j = j.copy(state = TaskHubCore.State.DONE, pct = 100, target = target, finished = System.currentTimeMillis()); put(ctx, j)
            val line = TaskHubCore.doneLine(j)
            post { say(line) }
            if (!inline) TaskHubService.done(ctx, j, line)
        } catch (e: Ask) {
            j = j.copy(state = TaskHubCore.State.ASK, ask = e.question, finished = System.currentTimeMillis()); put(ctx, j)
            val q = TaskHubCore.askLine(j, e.question); val kind = j.kind; val req = j.request
            post {
                lastLine = q
                try { Assistant.ask(q) { a -> delegate(ctx, kind, "$req. $a") } } catch (_: Throwable) { say(q) }
            }
            if (!inline) TaskHubService.done(ctx, j, q)
        } catch (e: EdithGen.Cancelled) {
            j = j.copy(state = TaskHubCore.State.CANCELLED, finished = System.currentTimeMillis()); put(ctx, j)
            if (!inline) TaskHubService.done(ctx, j, "")
        } catch (e: Throwable) {   // fail loud with the real reason
            val why = when (e) {
                is NetError -> try { Edith.errorText(e.code, e.message) } catch (_: Throwable) { e.message ?: "net error" }
                else -> (e.message ?: e.javaClass.simpleName)
            }
            j = j.copy(state = TaskHubCore.State.FAILED, error = why, finished = System.currentTimeMillis()); put(ctx, j)
            val line = TaskHubCore.failLine(j, why)
            post { say(line) }
            if (!inline) TaskHubService.done(ctx, j, line)
        } finally {
            if (!inline && running(ctx).isEmpty()) TaskHubService.stop(ctx)
        }
    }
    private fun post(r: () -> Unit) { if (inline) r() else try { Assistant.post(r) } catch (_: Throwable) { r() } }

    // ------------------------------------------------------------------ the real runners (JARVIS's builder, FRIDAY's image maker)
    private fun defaultRunner(kind: TaskHubCore.Kind): Runner = when (kind) {
        TaskHubCore.Kind.WEBSITE, TaskHubCore.Kind.APP, TaskHubCore.Kind.SITE_EDIT -> Runner { ctx, job, progress -> buildSite(ctx, job, progress) }
        TaskHubCore.Kind.IMAGE -> Runner { _, job, progress ->
            progress(10, "prompt")
            val c = ImageGen.make(job.request) { _ -> progress(50, "draw") }
            "creation:" + c.id
        }
    }

    /** JARVIS's website/app builder (the same EdithPipeline his builder screen uses), headless. */
    private fun buildSite(ctx: Context, job: TaskHubCore.Job, progress: (Int, String) -> Unit): String {
        val edit = job.kind == TaskHubCore.Kind.SITE_EDIT
        val p0 = if (edit) (EdithStore.load(ctx, job.target.removePrefix("edith:")) ?: throw IllegalStateException("purani website nahi mili"))
            else EdithStore.create(ctx, Edith.nameFrom(job.request), if (job.kind == TaskHubCore.Kind.APP) "android" else "web")
        val p = p0.copy(chat = (p0.chat + ("you" to job.request)).takeLast(60))
        EdithStore.save(ctx, p)
        progress(8, "design")
        val dir = if (!edit) EdithDeal.next(ctx, job.request) else null
        var pct = 10
        val r = EdithPipeline.run(p, job.request, if (edit) EdithPipeline.Mode.EDIT else EdithPipeline.Mode.BUILD, direction = dir, ownKey = EdithAiApps.ownKey()) { prompt, stage ->
            if (stage == "guard") progress(85, "check")
            EdithGen.call(Edith.SYSTEM, prompt, { pr ->
                val est = if (pr.filesTotal > 0) 20 + 60 * pr.filesDone / pr.filesTotal else (20 + pr.chars / 400).coerceAtMost(80)
                if (est > pct) { pct = est; progress(pct, if (pr.filesDone > 0 || pr.chars > 600) "code" else "design") }
            }, { isCancelled(job.id) }, stage)
        }
        if (r.ask != null && r.changes.isEmpty()) throw Ask(r.ask)
        val next = r.project.copy(chat = (r.project.chat + ("edith" to r.say.take(600))).takeLast(60))
        EdithStore.save(ctx, next)
        try { Prefs.edithProject = next.id } catch (_: Throwable) {}
        try { HomeCards.webApp(next.id, next.name) } catch (_: Throwable) {}
        return "edith:" + next.id
    }

    // ------------------------------------------------------------------ "open karo" → the job's result
    fun openIntent(ctx: Context, job: TaskHubCore.Job, tab: Int = 1): Intent? {
        val t = job.target
        return when {
            t.startsWith("edith:") -> Intent(ctx, EdithActivity::class.java).putExtra(EdithActivity.EXTRA_PROJECT, t.removePrefix("edith:")).putExtra(EdithActivity.EXTRA_TAB, tab)
            t.startsWith("creation:") -> Intent(ctx, ImageActivity::class.java).putExtra(ImageActivity.EXTRA_ID, t.removePrefix("creation:"))
            else -> null
        }?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
    }
    fun markOpened(ctx: Context, job: TaskHubCore.Job) = put(ctx, job.copy(opened = true))
}

/** Keeps JARVIS/FRIDAY's background job alive when he minimises the app or locks the screen (progress notification + partial wake lock). */
class TaskHubService : Service() {
    companion object {
        private const val CH = "isha_team_jobs"
        private const val CH_DONE = "isha_team_done"
        private const val ID = 6711
        private var wake: PowerManager.WakeLock? = null
        fun start(ctx: Context) {
            try { val i = Intent(ctx, TaskHubService::class.java); if (Build.VERSION.SDK_INT >= 26) ctx.startForegroundService(i) else ctx.startService(i) } catch (_: Throwable) {}
            if (wake?.isHeld != true) try {
                wake = (ctx.getSystemService(Context.POWER_SERVICE) as PowerManager).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "jarvis:taskhub").apply { setReferenceCounted(false); acquire(30 * 60_000L) }
            } catch (_: Throwable) {}
        }
        fun stop(ctx: Context) {
            try { ctx.stopService(Intent(ctx, TaskHubService::class.java)) } catch (_: Throwable) {}
            try { if (wake?.isHeld == true) wake?.release() } catch (_: Throwable) {}; wake = null
        }
        private fun channels(ctx: Context) {
            if (Build.VERSION.SDK_INT < 26) return
            val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
            nm.createNotificationChannel(NotificationChannel(CH, "Friday ki team ka kaam (background)", NotificationManager.IMPORTANCE_LOW))
            nm.createNotificationChannel(NotificationChannel(CH_DONE, "Friday: kaam ready", NotificationManager.IMPORTANCE_DEFAULT))
        }
        @Suppress("DEPRECATION")
        private fun builder(ctx: Context, ch: String) = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(ctx, ch) else Notification.Builder(ctx)
        fun progress(ctx: Context, j: TaskHubCore.Job?): Notification {
            channels(ctx)
            val title = if (j == null) "Friday ki team kaam kar rahi hai" else "${TaskHubCore.display(j.owner)}: ${j.kind.noun} ban rahi hai"
            val open = PendingIntent.getActivity(ctx, 67, Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            return builder(ctx, CH).setSmallIcon(R.drawable.ic_stat_jarvis).setContentTitle(title)
                .setContentText(if (j == null) "Background mein" else (j.pct.toString() + "% · " + j.request.take(60)))
                .setProgress(100, j?.pct ?: 0, j == null || j.pct == 0).setOngoing(true).setContentIntent(open).build()
        }
        fun update(ctx: Context, j: TaskHubCore.Job) { try { ctx.getSystemService(NotificationManager::class.java)?.notify(ID, progress(ctx, j)) } catch (_: Throwable) {} }
        fun done(ctx: Context, j: TaskHubCore.Job, line: String) {
            if (line.isBlank()) return
            try {
                channels(ctx)
                val i = TaskHub.openIntent(ctx, j) ?: Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                val pi = PendingIntent.getActivity(ctx, (j.created % 10000).toInt(), i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
                val n = builder(ctx, CH_DONE).setSmallIcon(R.drawable.ic_stat_jarvis).setContentTitle("Friday").setContentText(line)
                    .setStyle(Notification.BigTextStyle().bigText(line)).setAutoCancel(true).setContentIntent(pi).build()
                ctx.getSystemService(NotificationManager::class.java)?.notify(6712 + (j.created % 50).toInt(), n)
            } catch (_: Throwable) {}
        }
    }
    override fun onBind(intent: Intent?): IBinder? = null
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val j = TaskHub.running(this).lastOrNull()
        try {
            if (Build.VERSION.SDK_INT >= 29) startForeground(ID, progress(this, j), android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
            else startForeground(ID, progress(this, j))
        } catch (_: Throwable) {}
        if (j == null) { stopSelf(); return START_NOT_STICKY }
        return START_NOT_STICKY
    }
}
