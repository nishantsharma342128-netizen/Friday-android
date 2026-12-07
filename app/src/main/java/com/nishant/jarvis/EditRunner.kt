package com.nishant.jarvis

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.transformer.Transformer
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.Executors

/**
 * v1.5: the whole edit (listen -> plan -> prepare -> export) runs here, owned by the app process and kept alive by
 * [EditExportService] (foreground service + partial wake lock), so it survives screen-off, leaving the app, and the
 * app being swiped out of recents. The editor screen is only an observer: it attaches a [Listener] when visible.
 */
/**
 * v1.55 ONE editor pipeline (his Nov 1 1:58 PM bug: "pehli baar upload karke app band karo to edit nahi hoti, roko dabake dobara
 * karo to ho jaati hai"). The step-3 preview plan and the real export used to be two separate pipelines on one runner: the preview had no
 * foreground service, looked like the export on screen, made "Video banao" fail as busy, ignored Roko and could mark a newer export DONE.
 * Now every edit is ONE job: a preview ticket is UPGRADED to the export (same job, same generation) when he taps "Video banao";
 * Roko / a new job bumps the generation so a stale preview or export can never touch the running one. Pure + unit-tested (V155EditTest).
 */
class EditJobGate {
    enum class Mode { IDLE, PREVIEW, EXPORT }
    enum class Start { NEW, UPGRADED, BUSY }
    enum class After { DONE, CONTINUE_EXPORT, STALE }
    data class Ticket(val gen: Int, val source: String)

    @Volatile var gen = 0; private set
    @Volatile var mode = Mode.IDLE; private set
    @Volatile var source: String? = null; private set
    @Volatile var exportAfterPreview = false; private set

    /** Step-3 "cuts pehle dikhao" plan. Null when any job is running. */
    @Synchronized fun preview(src: String): Ticket? {
        if (mode != Mode.IDLE) return null
        gen++; mode = Mode.PREVIEW; source = src; exportAfterPreview = false
        return Ticket(gen, src)
    }
    /** "Video banao" / re-edit / Auto-Pilot / voice: a new export, or the running preview of the SAME video becomes the export. */
    @Synchronized fun export(src: String): Pair<Start, Ticket?> = when (mode) {
        Mode.IDLE -> { gen++; mode = Mode.EXPORT; source = src; exportAfterPreview = false; Start.NEW to Ticket(gen, src) }
        Mode.PREVIEW -> if (src == source) { mode = Mode.EXPORT; exportAfterPreview = true; Start.UPGRADED to Ticket(gen, src) } else Start.BUSY to null
        Mode.EXPORT -> Start.BUSY to null
    }
    /** The preview's plan is ready: stop (DONE), go straight on to the export (he tapped "Video banao" meanwhile), or ignore (Roko'd / replaced). */
    @Synchronized fun previewDone(t: Ticket): After {
        if (t.gen != gen || mode == Mode.IDLE) return After.STALE
        if (mode == Mode.EXPORT && exportAfterPreview) { exportAfterPreview = false; return After.CONTINUE_EXPORT }
        mode = Mode.IDLE; return After.DONE
    }
    /** The job ended (saved, failed). Only the live ticket can end it. */
    @Synchronized fun finish(t: Ticket): Boolean { if (t.gen != gen) return false; mode = Mode.IDLE; exportAfterPreview = false; return true }
    /** The running job ended without a ticket at hand (export finished / failed). */
    @Synchronized fun end() { mode = Mode.IDLE; exportAfterPreview = false }
    /** Roko: the running job (preview or export) is dead; its late callbacks are ignored. */
    @Synchronized fun cancel() { gen++; mode = Mode.IDLE; exportAfterPreview = false }
    fun live(t: Ticket): Boolean = t.gen == gen && mode != Mode.IDLE
    val exporting: Boolean get() = mode == Mode.EXPORT
}

/** v1.55: what ONE export runs (same for first upload, re-edit, Studio, Auto-Pilot): the app-storage source + the analyze flag. */
data class EditSpec(val source: String, val analyze: Boolean, val inAppStorage: Boolean, val foreground: Boolean = true) {
    companion object {
        fun of(filesDir: String, j: AutoEditJob, analyze: Boolean) = EditSpec(j.source, analyze || j.speech.isEmpty(), j.source.startsWith(filesDir))
    }
}

/** v1.55: copy a picked video (content:// or file://) into app storage BEFORE any edit work starts (no URI permission needed later). */
object EditImport {
    fun copyIn(ctx: Context, uri: Uri, name: String): File? = try {
        val dir = File(ctx.applicationContext.filesDir, "autoedit").apply { mkdirs() }
        val f = File(dir, name)
        // v1.14: write a new file and rename over the old one (new inode), so earlier exports' hard-linked source clips stay intact
        val tmp = File(dir, "$name.tmp")
        ctx.applicationContext.contentResolver.openInputStream(uri)!!.use { inp -> FileOutputStream(tmp).use { inp.copyTo(it) } }
        if (tmp.length() > 0 && (tmp.renameTo(f) || run { tmp.copyTo(f, true); tmp.delete() })) f else { tmp.delete(); null }
    } catch (_: Exception) { null }
}

/** Pure state machine behind [EditRunner] / [EditExportService] (unit-tested). */
class EditStateMachine {
    enum class S { IDLE, RUNNING, DONE, FAILED, CANCELLED }
    var state = S.IDLE; private set
    var pct = 0; private set
    var etaSec = -1; private set
    var message = ""; private set
    private var startedAt = 0L
    val busy get() = state == S.RUNNING
    /** false when an edit is already running. */
    fun start(now: Long): Boolean { if (busy) return false; state = S.RUNNING; pct = 0; etaSec = -1; message = ""; startedAt = now; return true }
    /** Returns true when the visible notification should be refreshed (percent changed). Progress never goes backwards. */
    fun progress(p: Float, msg: String, now: Long): Boolean {
        if (!busy) return false
        val np = (p * 100).toInt().coerceIn(0, 99)
        message = msg
        if (np <= pct && pct != 0) return false
        pct = np
        val el = (now - startedAt) / 1000f
        etaSec = if (np >= 5 && el > 2f) ((el / (np / 100f)) - el).toInt().coerceAtLeast(1) else -1
        return true
    }
    fun done() { if (busy) { state = S.DONE; pct = 100; etaSec = 0 } }
    fun fail(msg: String) { if (busy) { state = S.FAILED; message = msg } }
    fun cancel() { if (busy) state = S.CANCELLED }
}

@OptIn(markerClass = [UnstableApi::class])
object EditRunner {
    val sm = EditStateMachine()
    interface Listener {
        fun onStatus(p: Float, msg: String)
        fun onDone(job: AutoEditJob, cutSec: Long)
        fun onError(msg: String)
        /** v1.7 export test finished (no video is made): [msg] summary; the full report is in lastExportReport. */
        fun onReport(msg: String) {}
    }

    val busy get() = sm.busy
    /** v1.55: the one job gate (preview → export upgrade, generations). */
    val gate = EditJobGate()
    /** True only while a real export (or a preview already upgraded to one) runs — the screen shows the export progress only then. */
    val exporting get() = sm.busy && gate.mode != EditJobGate.Mode.PREVIEW
    @Volatile private var upgradeJob: AutoEditJob? = null
    /** v1.29 Auto-Pilot: told once when the running edit ends — (job, null) on success, (null, Hinglish reason) on failure. */
    @Volatile var onFinished: ((AutoEditJob?, String?) -> Unit)? = null
    private fun finishedHook(j: AutoEditJob?, err: String?) { val h = onFinished; onFinished = null; try { h?.invoke(j, err) } catch (_: Throwable) {} }
    @Volatile var progress = 0f; private set
    @Volatile var status = ""; private set
    var job: AutoEditJob? = null; private set
    var listener: Listener? = null
        set(v) { field = v; if (v != null && busy) main.post { v.onStatus(progress, status) } }

    private val io = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private var transformer: Transformer? = null
    private var spokenEta = false
    private var proFailure: String? = null
    private var lastApp: Context? = null

    fun lastExportReport(ctx: Context): String {
        val prefs = ctx.getSharedPreferences("friday_export", Context.MODE_PRIVATE)
        val export = prefs.getString("report", "").orEmpty()
        val diagnostic = prefs.getString("diagnostic_report", "").orEmpty()
        return when {
            export.isNotBlank() && diagnostic.isNotBlank() -> export + "\n\n--- Phone export test ---\n" + diagnostic
            export.isNotBlank() -> export
            else -> diagnostic
        }
    }
    private var cancelled = false
    private val name get() = Prefs.userName.ifBlank { "boss" }

    private fun say(s: String) = try { Assistant.say(s) } catch (_: Throwable) {}

    private fun status(app: Context, p: Float, msg: String) {
        progress = p; status = msg
        main.post {
            listener?.onStatus(p, msg)
            if (sm.progress(p, msg, System.currentTimeMillis())) EditExportService.update(app, sm.pct, sm.etaSec, msg)
        }
    }

    fun cancel(app: Context) {
        cancelled = true
        gate.cancel(); upgradeJob = null; clearPending(app)
        main.post { try { transformer?.cancel() } catch (_: Throwable) {} ; try { staged?.cancel() } catch (_: Throwable) {}; staged = null; transformer = null; sm.cancel(); KeepAwake.exporting = false; EditExportService.stop(app); finishedHook(null, "Edit cancel kar diya gaya") }
    }

    // ---- v1.55: "fir se shuru karo" — an export that was running when the app process died is remembered until it ends
    private fun ep(ctx: Context) = ctx.applicationContext.getSharedPreferences("friday_export", Context.MODE_PRIVATE)
    fun markPending(ctx: Context, j: AutoEditJob) { try { ep(ctx).edit().putString("pending_src", j.source).putLong("pending_at", System.currentTimeMillis()).apply() } catch (_: Throwable) {} }
    fun clearPending(ctx: Context) { try { ep(ctx).edit().remove("pending_src").remove("pending_at").apply() } catch (_: Throwable) {} }
    /** The source of an export that never finished (process killed / phone restarted); null while one runs or none was left. */
    /** True once per unfinished export (the cold-start notification is not repeated on every process start). */
    fun interruptedFirstTime(ctx: Context): Boolean = try {
        val at = ep(ctx).getLong("pending_at", 0L)
        if (interrupted(ctx) == null || ep(ctx).getLong("pending_notified", -1L) == at) false
        else { ep(ctx).edit().putLong("pending_notified", at).apply(); true }
    } catch (_: Throwable) { false }
    fun interrupted(ctx: Context): String? = if (busy) null else try { ep(ctx).getString("pending_src", null)?.takeIf { File(it).exists() } } catch (_: Throwable) { null }

    /**
     * Starts the edit; returns false when another one is already running. v1.55: when the step-3 preview of the SAME video is still
     * planning, the preview becomes this export (one job) instead of failing as busy.
     */
    fun start(ctx: Context, j: AutoEditJob, analyze: Boolean): Boolean {
        val app = ctx.applicationContext
        val (kind, t) = gate.export(j.source)
        if (kind == EditJobGate.Start.BUSY || t == null) return false
        if (kind == EditJobGate.Start.NEW && !sm.start(System.currentTimeMillis())) { gate.finish(t); return false }
        lastApp = app
        KeepAwake.exporting = true
        spokenEta = false; proFailure = null; job = j
        markPending(app, j)
        if (kind == EditJobGate.Start.UPGRADED) {
            upgradeJob = j
            status = "Cuts ready ho rahe hain, phir video banegi…"
            EditExportService.start(app, status)
            main.post { listener?.onStatus(progress, status) }
            return true
        }
        cancelled = false; progress = 0f; status = "Audio sun rahi hoon…"
        EditExportService.start(app, status)
        io.execute { exportBody(app, j, analyze, t, null) }
        return true
    }

    /** The export itself (on [io]). The ONE engine for first upload, re-edit, Studio, Auto-Pilot and voice. */
    private fun exportBody(app: Context, j: AutoEditJob, analyze: Boolean, t: EditJobGate.Ticket, pcm0: ShortArray?) {
        val src = Uri.fromFile(File(j.source))
        fun dead() = cancelled || !gate.live(t)
        try {
            var pcm: ShortArray? = pcm0
            if (analyze || j.speech.isEmpty()) {
                val a = AutoEditEngine.analyze(app, src, EditOptions(minSilenceMs = j.pro.minSilenceMs, padMs = j.pro.padMs)) { p -> status(app, p * 0.12f, "Audio sun rahi hoon… pauses + chehra dhoondh rahi hoon") }
                j.durationMs = a.durationMs; j.speech = a.speech; j.face = a.face; pcm = a.pcm
            }
            if (dead()) return
            if (j.pro.timeline == null) {      // v1.65: a timeline project already IS the plan (captions / layers / cuts are his)
                pcm = ensurePlan(app, j, src, pcm)
                if (analyze) j.facing = null
                pcm = ensureFacing(app, j, src, pcm)
                V152Smart.ensure(app, j, src) { m -> status(app, 0.21f, m) }      // v1.52 🧠 Smart Edit: video type + director plan
            }
            if (dead()) return
            val prep = prepareJob(app, j, src, pcm)
            val o = j.pro
            // v1.64.1: Smart Edit asked + plan made + no layers in the project = STOP and say why (v1.64 shipped a plain edit silently)
            if (prep.timelineMiss.isNotEmpty()) {      // v1.65: an item on his timeline that the render would not show = stop, say which
                val why = "Timeline ke ${prep.timelineMiss.size} item render tak nahi pahunche (" + prep.timelineMiss.take(4).joinToString(", ") + ")"
                main.post { Assistant.addLog("SYS", why) }
                if (!dead()) fail(app, "❌ $why. Video save nahi kiya.")
                return
            }
            SmartGuard.check(o, prep.edl)?.let { why ->
                main.post { Assistant.addLog("SYS", SmartGuard.planLine(o, prep.edl, V164Run.lastNote)) }
                if (!dead()) fail(app, "❌ $why. Plain edit save nahi kiya. Dobara try karo; phir bhi aaye to ye message screenshot karke bhejo.")
                return
            }
            val thumb = if (o.thumbnail) thumbnailFor(app, j, prep.edl, src) else null
            j.save(app)
            if (prep.notes.isNotEmpty()) main.post { Assistant.addLog("SYS", prep.notes.joinToString("; ")) }
            if (dead()) return
            main.post { if (!dead()) export(app, j, prep, thumb, src) }
        } catch (e: Throwable) {
            if (!dead()) fail(app, "Edit mein dikkat aa gayi: ${e.message?.take(60)}")
        }
    }

    /**
     * v1.64.1: the ONE path from a job to the project the renderer gets, for every entry point (Video Hub, Edit Studio, voice,
     * FRIDAY): Smart Director prep ([V164Run.ensure], BEFORE the render) → [ProEngine.prepare] (→ V148Project.edl → V164Smart.apply).
     * [ensure] is swappable only so the JVM test can hand in a fake director plan; the app always uses V164Run.ensure.
     */
    internal fun prepareJob(app: Context, j: AutoEditJob, src: Uri, pcm: ShortArray?,
                            ensure: (Context, AutoEditJob, Uri, (Float, String) -> Unit) -> Unit = { a, jj, s, st -> V164Run.ensure(a, jj, s, st) }): ProEngine.Prepared {
        if (j.pro.smartPro) {      // v1.64 🎬 Smart Edit (pro): Gemini watches the video, picks + downloads B-roll, masks for 3D titles — BEFORE the render
            try { ensure(app, j, src) { p, m -> status(app, p, m) } } catch (e: Throwable) {
                j.pro = j.pro.copy(smartPlan = null)
                V164Run.lastNote = "Smart Director ruk gaya (${e.javaClass.simpleName}) — Gemini plan nahi bana, backup planner (v1.63) se edit" }
            j.save(app)
            main.post { Assistant.addLog("SYS", V164Run.lastNote) }
        }
        return ProEngine.prepare(app, src, j, pcm) { p, m -> status(app, p * 0.4f, m) }
    }

    /** Gemini plan (captions/hook/B-roll), else v1.8 offline captions; returns the decoded PCM (if it was needed). */
    private fun ensurePlan(app: Context, j: AutoEditJob, src: Uri, pcm0: ShortArray?): ShortArray? {
        var pcm = pcm0
        val o = j.pro
        val needAi = j.planRaw == null && (o.captions || (o.hook && o.hookText == null) || o.broll || o.stickers || o.cards)
        if (needAi) {
            status(app, 0.13f, "Captions + edit plan (Gemini)…")
            var geminiWhy: String? = null
            if (Prefs.apiKey.isBlank()) {
                geminiWhy = "Gemini key nahi hai"
            } else {
                try {
                    val p = pcm ?: AutoEditEngine.decodeMono16k(app, src, j.durationMs) {}.also { pcm = it }
                    val raw = ProEngine.aiPlan(FridayAi.wav(p.copyOf(minOf(p.size, 16000 * 600))))
                    j.planRaw = raw; j.plan = ProAi.parse(raw).base
                    j.aiNote = ""; j.captionSource = "Gemini"
                } catch (e: NetError) {
                    geminiWhy = if (e.code == 429) "Gemini ka aaj ka free quota khatam" else "Gemini captions fail (${e.message})"
                }
            }
            // v1.8: no Gemini -> the phone's own speech recogniser (offline, approx) before giving up on captions
            if (geminiWhy != null && o.captions && !cancelled) {
                val p = pcm ?: AutoEditEngine.decodeMono16k(app, src, j.durationMs) {}.also { pcm = it }
                val sp = Silence.speech(Silence.frameDb(p, 16000), Silence.Opts(padMs = o.padMs, minSilenceMs = o.minSilenceMs), maxOf(j.durationMs, p.size / 16L))
                var offWhy = ""
                status(app, 0.14f, "$geminiWhy — phone ke speech engine se captions bana rahi hoon…")
                val raw = try { OfflineCaptions.transcribe(app, p, sp, { offWhy = it }) { f -> status(app, 0.14f + 0.05f * f, "Offline captions… ${(f * 100).toInt()}%") } } catch (e: Throwable) { offWhy = e.javaClass.simpleName; null }
                if (raw != null && ProAi.parse(raw).base.words.isNotEmpty()) {
                    j.planRaw = raw; j.plan = ProAi.parse(raw).base; j.captionSource = "phone speech (offline, approx)"
                    j.aiNote = "$geminiWhy, isliye captions phone ke speech engine se bane (approx). Behtar Hinglish captions + B-roll plan ke liye Settings mein Gemini key daalo, phir \"dobara banao\"."
                    say("$geminiWhy, isliye phone ke speech engine se captions bana diye.")
                } else {
                    j.captionSource = ""
                    j.aiNote = "$geminiWhy aur phone ka speech engine bhi nahi chala ($offWhy), isliye is video mein CAPTIONS NAHI hain. Settings mein Gemini key daalo, phir \"dobara banao\"."
                    say("$geminiWhy, isliye is video mein captions nahi lag paye. Baaki edit ho raha hai.")
                }
            } else if (geminiWhy != null) {
                j.aiNote = "$geminiWhy, isliye hook/B-roll plan skip. Settings mein key daalo, phir \"dobara banao\"."
            }
        } else if (j.planRaw != null && j.captionSource.isBlank()) {
            j.captionSource = if (j.planRaw!!.contains("\"source\":\"offline\"")) "phone speech (offline, approx)" else "Gemini"
        }
        return pcm
    }

    /** v1.10: face-to-camera samples for the cut planner (start on his first on-camera word, cut look-aways). */
    private fun ensureFacing(app: Context, j: AutoEditJob, src: Uri, pcm0: ShortArray?): ShortArray? {
        if (j.facing != null || !j.pro.cutPauses || cancelled) return pcm0
        val p = pcm0 ?: try { AutoEditEngine.decodeMono16k(app, src, j.durationMs) {} } catch (_: Throwable) { return pcm0 }
        status(app, 0.2f, "Chehra check kar rahi hoon: camera ki taraf kab dekh rahe ho…")
        val tr = try { AutoEditEngine.facingTrack(app, src, j.durationMs, CutAudio.of(p).phrases) } catch (_: Throwable) { null }
        j.facing = tr?.encode() ?: ""      // "" = scanned, no usable face vote
        return p
    }

    /** v1.8: inputs of the last cut plan, so the timeline can re-plan instantly when a piece is toggled. */
    class CutInputs(val source: String, val speech: List<Span>, val totalMs: Long, val audioMs: Long, val words: List<Word>, val fillers: List<Span>,
                    val audio: CutAudio? = null, val facing: FacingTrack? = null) {
        fun plan(o: ProOptions) = SmartCut.plan(speech, totalMs, audioMs, words, fillers, o, audio, facing)
    }
    @Volatile var lastCut: CutInputs? = null

    /**
     * v1.8 "cuts pehle dikhao": analysis + plan only (no export), so the user can restore/remove pieces on the
     * timeline before exporting. [done] runs on the main thread with the edit (or an error text).
     */
    fun planOnly(ctx: Context, j: AutoEditJob, done: (ProEdl?, String?) -> Unit): Boolean {
        val t = gate.preview(j.source) ?: return false
        if (!sm.start(System.currentTimeMillis())) { gate.finish(t); return false }
        val app = ctx.applicationContext
        cancelled = false; job = j; upgradeJob = null; status = "Audio sun rahi hoon…"
        val src = Uri.fromFile(File(j.source))
        fun dead() = !gate.live(t)
        io.execute {
            try {
                var pcm: ShortArray? = null
                if (j.speech.isEmpty() || j.durationMs <= 0) {
                    val a = AutoEditEngine.analyze(app, src, EditOptions(minSilenceMs = j.pro.minSilenceMs, padMs = j.pro.padMs)) { p -> status(app, p * 0.5f, "Audio sun rahi hoon… pauses dhoondh rahi hoon") }
                    j.durationMs = a.durationMs; j.speech = a.speech; j.face = a.face; pcm = a.pcm
                }
                if (dead()) return@execute
                pcm = ensurePlan(app, j, src, pcm)
                if (dead()) return@execute
                pcm = ensureFacing(app, j, src, pcm)
                V152Smart.ensure(app, j, src) { m -> status(app, 0.55f, m) }      // v1.52 🧠 Smart Edit
                if (dead()) return@execute
                val p16 = pcm ?: AutoEditEngine.decodeMono16k(app, src, j.durationMs) {}
                val db = Silence.frameDb(p16, 16000)
                val ca = CutAudio.of(p16); val ft = FacingTrack.decode(j.facing)
                val speech = Silence.speech(db, Silence.Opts(padMs = j.pro.padMs, minSilenceMs = j.pro.minSilenceMs), maxOf(j.durationMs, db.size * 20L))
                val plan = j.planRaw?.let { ProAi.parse(it) } ?: j.plan?.let { ProPlan(it) }
                val edl = V148Project.edl(speech, j.durationMs, plan, j.face, j.pro, db, ca, ft)   // v1.48: the same project the Studio shows
                val words0 = plan?.base?.words ?: emptyList()
                lastCut = CutInputs(j.source, speech, j.durationMs, db.size * 20L, WordAlign.refine(words0, db), plan?.fillers ?: emptyList(), ca, ft)
                j.save(app)
                main.post {
                    when (gate.previewDone(t)) {
                        EditJobGate.After.STALE -> {}
                        EditJobGate.After.DONE -> { sm.done(); done(edl, null) }
                        EditJobGate.After.CONTINUE_EXPORT -> {
                            // he tapped "Video banao" while the cuts were being found: the same job goes straight on to the export
                            val ej = upgradeJob?.also { u -> if (u !== j) { u.durationMs = j.durationMs; u.speech = j.speech; u.face = j.face; u.plan = j.plan; u.planRaw = j.planRaw; u.facing = j.facing } } ?: j
                            upgradeJob = null; job = ej; cancelled = false
                            done(edl, null)
                            io.execute { exportBody(app, ej, false, t, p16) }
                        }
                    }
                }
            } catch (e: Throwable) {
                main.post {
                    if (!gate.live(t)) return@post
                    val wasExport = gate.exporting
                    gate.finish(t); upgradeJob = null
                    val why = ExportSupport.clean(e.javaClass.simpleName + " " + (e.message ?: ""), 80)
                    if (wasExport) { fail(app, "Edit mein dikkat aa gayi: $why") } else { sm.fail("plan") }
                    done(null, why)
                }
            }
        }
        return true
    }

    private fun fail(app: Context, msg: String) {
        main.post {
            sm.fail(msg); gate.end(); clearPending(app); transformer = null; KeepAwake.exporting = false
            say(Masti.maybe(msg, Masti.Ev.ERROR))
            EditExportService.finish(app, false, msg, null)
            listener?.onError(msg)
            finishedHook(null, msg)
        }
    }

    fun thumbnailFor(ctx: Context, j: AutoEditJob, edl: ProEdl, src: Uri): Bitmap? {
        j.pro.thumbUri?.let { p -> BitmapFactory.decodeFile(p)?.let { return it } }
        if (CartoonShort.isOn(j.pro)) {
            // v1.32 faceless: the thumbnail is the presenter + his strongest line — never a frame of his real video
            val words = edl.pages.flatMap { pg -> pg.words.map { Word(it.text, it.s, it.e) } }
            val text = j.pro.hookText ?: CreatorReel.pickHook(words, null)?.text ?: HookText.fromWords(words) ?: ""
            val base = CartoonShort.thumbBase(ctx, edl, ProEngine.fonts(ctx))
            return ThumbMaker.make(base, text, ProEngine.fonts(ctx).anton, SafeLayout.plan(CartoonShort.faceOut()))
        }
        // v1.64 Smart Edit (pro): the director's thumbnail line as a 3D title behind his head + orange pill, his shadow under the text
        edl.smart?.thumb?.let { _ ->
            try {
                val k0 = edl.keep
                val at0 = if (k0.isEmpty()) j.durationMs / 3 else k0[(k0.size * 0.35f).toInt().coerceIn(0, k0.size - 1)].let { (it.s + it.e) / 2 }
                val fr = AutoEditEngine.frameAt(ctx, src, at0, 1080)
                if (fr != null) {
                    val full = Bitmap.createBitmap(1080, 1920, Bitmap.Config.ARGB_8888)
                    android.graphics.Canvas(full).drawBitmap(fr, null, android.graphics.RectF(0f, 0f, 1080f, 1920f), android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG))
                    val vp = V164Painter(edl, edl.smart, ProEngine.fonts(ctx), edl.camera()) { null }
                    return vp.thumbnail(full, if (edl.shadow) V163Shadow.get(ctx) else null, V164Seg.loader(edl.smart.maskDir)(at0))
                }
            } catch (_: Throwable) {}
        }
        j.thumbFile?.let { p -> if (File(p).exists()) BitmapFactory.decodeFile(p)?.let { return it } }
        val k = edl.keep
        val at = if (k.isEmpty()) j.durationMs / 3 else k[(k.size * 0.35f).toInt().coerceIn(0, k.size - 1)].let { (it.s + it.e) / 2 }
        val frame = AutoEditEngine.frameAt(ctx, src, at, 1080) ?: return null
        // v1.48.1: thumbnail words only from his typed hook or the video title (auto hook only when it IS the title's words)
        val words = HeadlineGuard.pick(j.pro.hookText ?: j.options.hookText, j.plan?.title, listOf(edl.hook?.text, j.plan?.hook))?.let { HookWords.pick(it).text } ?: ""
        val b = ThumbMaker.make(frame, words, ProEngine.fonts(ctx).anton, SafeLayout.plan(j.face))
        try {
            val f = File(File(ctx.filesDir, "autoedit").apply { mkdirs() }, "thumb_auto.jpg")
            FileOutputStream(f).use { b.compress(Bitmap.CompressFormat.JPEG, 92, it) }
            j.thumbFile = f.absolutePath
            PublicFiles.saveImage(ctx, f, "FRIDAY_thumb_${System.currentTimeMillis() / 1000}.jpg")
        } catch (_: Exception) {}
        return b
    }

    private var staged: StagedExport? = null
    @Volatile var resultLine: String = ""

    /** Source short side (rotation-aware) for the native-resolution stage. */
    private fun sourceSide(ctx: Context, src: Uri): Int = try {
        val r = android.media.MediaMetadataRetriever()
        try {
            r.setDataSource(ctx, src)
            val w = r.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
            val h = r.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
            ExportStage.nativeSide(w, h)
        } finally { r.release() }
    } catch (_: Throwable) { 720 }

    private fun sourceDesc(ctx: Context, src: Uri): String = try {
        val r = android.media.MediaMetadataRetriever()
        try {
            r.setDataSource(ctx, src)
            val w = r.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH) ?: "?"
            val h = r.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT) ?: "?"
            val rot = r.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION) ?: "0"
            val mime = r.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_MIMETYPE) ?: "?"
            val d = (r.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0) / 1000
            ExportSupport.clean("${w}x$h rot$rot $mime ${d}s", 80)
        } finally { r.release() }
    } catch (_: Throwable) { "unknown" }

    private fun saveReport(app: Context, log: ExportLog, diagnostic: Boolean = false) {
        val key = if (diagnostic) "diagnostic_report" else "report"
        app.getSharedPreferences("friday_export", Context.MODE_PRIVATE).edit().putString(key, log.text()).apply()
    }

    /** Features of THIS edit (so a stage is only blamed for what the edit actually had). */
    private fun degradations(prep: ProEngine.Prepared, st: ExportStage, native: Int): List<String> {
        val edl = prep.edl
        val hasBroll = edl.broll.isNotEmpty() && (prep.brollDir.list()?.isNotEmpty() == true || edl.broll.all { it.query.startsWith(AutoBroll.PREFIX) || it.query.startsWith(CartoonShort.ICON) })
        val hasMusic = prep.bed != null && edl.opt.music != null
        val hasGrade = edl.opt.grade != "none" || prep.rgb.any { it != 1f } || prep.enhance != null   // v1.48 🎨 Color counts as grade
        val missing = st.missing(hasBroll, hasMusic, hasGrade, edl.speed != 1f, native).toMutableList()
        // A renderer cannot invent spoken words or a stock clip. Name absent inputs separately from a failed stage.
        if (st.overlay != OverlayLevel.NONE && edl.opt.captions && edl.pages.isEmpty()) missing.add("captions (speech transcript nahi mila)")
        if (st.overlay != OverlayLevel.NONE && edl.opt.hook && edl.hook == null) missing.add("hook (text nahi mila)")
        if (edl.opt.broll && !hasBroll && st.overlay != OverlayLevel.NONE) missing.add("B-roll (clip/plan nahi mila)")
        if (edl.opt.music != null && prep.bed == null && st.audio != AudioRoute.SOURCE) missing.add("music (audio mix nahi bana)")
        if (edl.opt.sfx && prep.bed == null && st.audio != AudioRoute.SOURCE) missing.add("SFX (audio mix nahi bana)")
        // v1.9 Focused Trader: name every scene piece this stage could not carry
        edl.focus?.let { fp ->
            if (fp.splits.isNotEmpty() && !st.zoom && st.overlay == OverlayLevel.FULL) missing.add("split-screen -> PiP (is stage pe camera nahi)")
            if (fp.count("punch") > 0 && !st.zoom) missing.add("punch-ins (camera off)")
            if (st.overlay == OverlayLevel.LIGHT && fp.splits.isNotEmpty()) missing.add("split-screen B-roll")
            if (st.overlay == OverlayLevel.CAPTIONS) missing.add("Focused cards (paper/screen/CTA)")
            if (st.overlay == OverlayLevel.NONE) missing.add("Focused Trader graphics")
        }
        missing.addAll(V148Enhance.missing(prep.enhance, st))
        return missing.distinct()
    }

    /** v1.8 summary card: "64s → 47s · 12 pauses hataye · 2 retake · captions ✓ · B-roll 2/3". */
    fun summaryOf(j: AutoEditJob, prep: ProEngine.Prepared): String {
        val e = prep.edl
        val head = e.cut?.stats?.let { st -> st.headline().replaceFirst(CutStats.sec(st.keptMs), CutStats.sec(e.mainMs)) } ?: "${e.sourceMs / 1000}s → ${e.mainMs / 1000}s"
        val cap = when { !e.opt.captions -> "captions off"; e.pages.isNotEmpty() -> "captions ✓" + (if (j.captionSource.startsWith("phone")) " (offline)" else ""); else -> "captions ✗" }
        val br = if (!e.opt.broll) "B-roll off" else "B-roll ${prep.brollOk}/${e.broll.size}"
        val floor = if (e.cut?.stats?.floorHit == true) " · ⚠️ safety: zyada cut rok diya" else ""
        return "$head · $cap · $br$floor"
    }

    /** v1.8 edit-plan lines for the copyable report (no paths, no words of the video). */
    fun planReport(j: AutoEditJob, prep: ProEngine.Prepared): String {
        val e = prep.edl
        val sb = StringBuilder()
        e.cut?.let { cp ->
            sb.append(cp.stats.reportLine()).append('\n')
            sb.append("Cuts: ").append(cp.cutList(40).ifBlank { "none" }).append('\n')
        }
        sb.append("Out: main ${CutStats.sec1(e.mainMs)} + end card ${CutStats.sec1(e.tail?.len ?: 0)} @${e.speed}x | pad ${e.opt.padMs}ms minPause ${e.opt.minSilenceMs}ms").append('\n')
        sb.append("Audio: ").append(AutoEditEngine.lastDecodeNote.ifBlank { "n/a" })
            .append(" | Captions: ").append(j.captionSource.ifBlank { "none" }).append(' ').append(e.pages.size).append(" pages")
            .append(" | Hook: ").append(if (e.hook != null) "\"" + e.hook.text + "\"" + (if (j.pro.hookText.isNullOrBlank()) " (auto)" else " (tumhara)") else if (e.focus != null) "keyword" else "no").append(" | Zooms ").append(e.focus?.count("punch") ?: e.punches.size)
            .append(" | B-roll: ").append(prep.brollOk).append('/').append(e.broll.size).append(' ').append(ExportSupport.clean(prep.brollNote, 120))
        e.focus?.let { sb.append('\n').append("Style: ").append(e.opt.styleName ?: FocusedTrader.NAME).append(" | ").append(it.summary()).append(" | CTA ").append(it.ctaWord) }
            ?: sb.append('\n').append("Style: ").append(e.opt.styleName ?: "Classic PRO")
        if (prep.viralNote.isNotBlank()) sb.append('\n').append(prep.viralNote)     // v1.52 preset / stock clips / fallback (no key)
        if (prep.cutNote.isNotBlank()) sb.append('\n').append("Cut check: ").append(prep.cutNote)
        if (prep.syncNote.isNotBlank()) sb.append('\n').append("Caption sync: ").append(prep.syncNote)   // v1.53
        if (e.opt.smartPro) sb.append('\n').append(SmartGuard.planLine(j.pro, e, V164Run.lastNote))
        if (e.opt.smartEdit) sb.append('\n').append("Video type: ").append(VideoType.Kind.of(e.opt.videoType).label).append(e.opt.videoWhy?.let { " — $it" } ?: "")
            .append('\n').append(e.director?.line() ?: "Director: off (no transcript)").append(Director.lastSlots.takeIf { it.isNotBlank() && e.director != null }?.let { " · cards: $it" } ?: "")
        else sb.append('\n').append("Director: off (Smart Edit switched off)")
        if (j.aiNote.isNotBlank()) sb.append('\n').append("Note: ").append(ExportSupport.clean(j.aiNote, 140))
        return sb.toString()
    }

    private fun export(app: Context, j: AutoEditJob, prep: ProEngine.Prepared, thumb: Bitmap?, src: Uri) {
        val edl = prep.edl
        val tok = gate.gen   // v1.55: a Roko'd / replaced export never finishes into the new one
        SmartStats.reset()
        status(app, 0.4f, "Video bana rahi hoon… (${edl.keep.size} cuts, ${edl.broll.size} B-roll, ${edl.sfx.size} SFX)")
        val out = File(File(app.cacheDir, "autoedit").apply { mkdirs() }, "friday_edit.mp4")
        val native = sourceSide(app, src)
        val log = ExportLog(android.os.Build.MODEL ?: "unknown", android.os.Build.VERSION.SDK_INT, sourceDesc(app, src) + " | edit ${edl.outMs / 1000}s ${edl.keep.size} cuts speed ${edl.speed} | ${ExportSupport.MEDIA3}")
        log.plan = planReport(j, prep)
        j.summary = summaryOf(j, prep)
        log.onChange = { saveReport(app, log) }
        saveReport(app, log)
        resultLine = ""
        staged = StagedExport(app, src, prep, thumb, V148Enhance.ladder(V146AE.ladder(native, if (j.pro.upscale1080) 1080 else Prefs.exportHeight), prep.enhance)
            .map { if (prep.timeline?.aspect == "16:9") it.copy(landscape = true) else it }, out, log, object : StagedExport.Listener {
            override fun onStatus(p: Float, msg: String) {
                status(app, p, msg)
                if (!spokenEta && p > 0.47f && msg.contains("baaki")) { spokenEta = true; say("Video ban raha hai.") }
            }
            override fun onFinished(out: File?, stage: ExportStage?, log: ExportLog) {
                staged = null
                if (cancelled || !sm.busy || tok != gate.gen) return
                if (out == null || stage == null) {
                    log.final = null; saveReport(app, log)
                    proFailure = log.proError
                    fail(app, "Export fail ho gaya (saare ${log.attempts.size} try). \"📋 Export report copy karo\" dabake bhejo.")
                    return
                }
                log.final = stage.describe()
                log.degraded = degradations(prep, stage, native)
                val planned = V146AE.resultLine(stage, prep.edl) + V148Enhance.resultSuffix(prep.enhance, stage)                       // v1.46: "1080p, overlays: 6, zooms: 8"
                status(app, 0.99f, "Final video check: captions + awaaz (-14 LUFS)…")
                // v1.51: verify the FINAL file (captions really burned in, loudness of the muxed audio) before it is saved
                io.execute {
                    val fc = try { V151Export.check(app, out, src, prep.edl, stage) } catch (e: Throwable) {
                        V151Export.Result(listOf(V151Export.Line("final", "check", false, 0, ExportSupport.diagnostic("FINAL_CHECK", e))), null, null) }
                    main.post {
                        if (cancelled || !sm.busy || tok != gate.gen) return@post
                        for (l in fc.lines) log.add(l.kind, l.stage, l.ok, l.ms, l.detail)
                        resultLine = V151Export.resultClaim(planned, fc.overlaysOk, stage.width)
                        if (fc.overlaysOk == false) log.degraded = log.degraded + "captions/overlays (saved file check FAIL)"
                        val painted = SmartStats.line(prep.edl)      // v1.64.1: what the painter really drew, per layer
                        log.add("result", stage.id, fc.overlaysOk != false && (painted == null || SmartStats.errorCount() == 0), 0, resultLine + (if (V146AE.lastNote.isNotBlank()) " | " + V146AE.lastNote else "") + (painted?.let { " | $it" } ?: ""))
                        saveReport(app, log)
                        proFailure = log.proError
                        complete(out, stage, log.degraded, prep, src)
                    }
                }
            }
        })
        staged!!.start()
    }

    /**
     * v1.7 "🧪 Phone export test": runs every graph feature alone as a ~3 s probe (bare, captions, full overlay,
     * grade, zoom, speed, audio track, native size, cut-only, full pro) and stores PASS/FAIL + exact errors in the
     * export report. No video is saved; nothing leaves the phone unless the user copies the report.
     */
    fun diagnose(ctx: Context, j0: AutoEditJob): Boolean {
        if (!sm.start(System.currentTimeMillis())) return false
        val app = ctx.applicationContext
        lastApp = app
        KeepAwake.exporting = true
        cancelled = false; progress = 0f; status = "Export test: video padh rahi hoon…"
        EditExportService.start(app, status)
        val j = AutoEditJob(j0.source, j0.durationMs, j0.speech, j0.face, j0.plan, j0.options, pro = j0.pro.copy(broll = false), planRaw = j0.planRaw)
        val src = Uri.fromFile(File(j.source))
        io.execute {
            try {
                var pcm: ShortArray? = null
                if (j.speech.isEmpty()) {
                    val a = AutoEditEngine.analyze(app, src, EditOptions(minSilenceMs = j.pro.minSilenceMs, padMs = j.pro.padMs)) { p -> status(app, p * 0.2f, "Export test: audio sun rahi hoon…") }
                    j.durationMs = a.durationMs; j.speech = a.speech; j.face = a.face; pcm = a.pcm
                }
                val prep0 = ProEngine.prepare(app, src, j, pcm) { p, m -> status(app, 0.2f + p * 0.2f, "Export test: $m") }
                val prep = ProEngine.withTestCaptions(prep0)
                main.post {
                    val native = sourceSide(app, src)
                    val log = ExportLog(android.os.Build.MODEL ?: "unknown", android.os.Build.VERSION.SDK_INT, "TEST " + sourceDesc(app, src) + " | ${ExportSupport.MEDIA3}")
                    log.onChange = { saveReport(app, log, diagnostic = true) }
                    val out = File(File(app.cacheDir, "autoedit").apply { mkdirs() }, "friday_test.mp4")
                    staged = StagedExport(app, src, prep, null, ExportStage.diagnosticMatrix(native), out, log, object : StagedExport.Listener {
                        override fun onStatus(p: Float, msg: String) { status(app, p, "Export test: $msg") }
                        override fun onFinished(out: File?, stage: ExportStage?, log: ExportLog) {
                            staged = null
                            val probes = log.attempts.filter { it.kind == "probe" }
                            val ok = probes.count { it.ok }
                            log.final = "TEST $ok/${probes.size} probes pass"
                            saveReport(app, log, diagnostic = true)
                            if (cancelled || !sm.busy) return
                            sm.done(); KeepAwake.exporting = false
                            val msg = "Export test poora: $ok/${probes.size} pass." + probes.filter { !it.ok }.joinToString("") { "\n❌ ${it.stage}" } +
                                "\n\n\"Copy report\" dabake text bhejo."
                            EditExportService.finish(app, true, "Export test: $ok/${probes.size} pass", null)
                            listener?.onReport(msg)
                        }
                    }, probeOnly = true)
                    staged!!.start()
                }
            } catch (e: Throwable) {
                fail(app, "Export test start nahi hua: ${ExportSupport.diagnostic("TEST_PREP", e)}")
            }
        }
        return true
    }

    /** v1.14: where the last export was saved (or why the gallery save failed) — shown on the result screen. */
    @Volatile var lastSave: VideoSave.Result? = null

    private fun complete(out: File, stage: ExportStage, missing: List<String>, prep: ProEngine.Prepared? = null, src: Uri? = null) {
        val basic = stage.cutOnly
        val app = lastApp ?: return
        val j = job ?: return
        try {
            if (cancelled || !sm.busy) return
            require(out.isFile && out.length() > 0) { "empty output" }
            // v1.14: unique private copy per export (kept until a public copy is verified) + verified gallery save + project for re-edit
            val base = "FRIDAY_${java.text.SimpleDateFormat("yyyyMMdd_HHmmss", java.util.Locale.ENGLISH).format(java.util.Date())}"
            val keep = File(VideoProjects.dir(app), "$base.mp4")
            out.copyTo(keep, overwrite = true)
            require(keep.length() == out.length()) { "private copy incomplete" }
            try { keep.copyTo(File(File(app.filesDir, "autoedit"), "last_edit.mp4"), overwrite = true) } catch (_: Exception) {}
            val saved = VideoSave.saveVerified(app, keep, "$base.mp4")
            // v1.51: the report names the exact file(s) saved; the captioned edit is the main one to share
            appendReport(app, "Saved: $base.mp4" + (if (saved.ok) " -> ${saved.target?.label ?: "Gallery"}" else " -> sirf app (Meri Videos)") +
                (if (basic) " (cut-only: no captions)" else " (MAIN video with captions/overlays — ye share karo)"))
            j.output = saved.uri?.toString()
            j.outputFile = keep.absolutePath
            lastSave = saved
            VideoProjects.record(app, j, base, keep, saved)
            // v1.65: a Smart Edit result opens in the timeline as an editable project (smart layers = items he can move / trim / delete)
            if (j.pro.smartPro && j.pro.timeline == null) prep?.edl?.let { V165Run.saveFromEdit(app, j.source, it) }
            if (!saved.ok) {
                val prefs = app.getSharedPreferences("friday_export", Context.MODE_PRIVATE)
                prefs.edit().putString("report", prefs.getString("report", "").orEmpty() + "\nGALLERY SAVE FAIL | " + saved.error).apply()
                Assistant.addLog("SYS", "Gallery save nahi hua (${saved.error.take(100)}). Video app mein safe hai: Meri Videos › Gallery mein save karo.")
            }
            // v1.7: name every degradation; a fallback is never presented as the full pro edit.
            j.exportNote = (if (resultLine.isNotBlank()) "$resultLine. " else "") + (if (missing.isEmpty()) "" else "Is phone par ye nahi lag paya: ${missing.joinToString(", ")}. Report: \"📋 Export report copy karo\".")
            if (basic) j.aiNote = (j.aiNote + " Basic cut-only export: captions, effects aur music nahi lage.").trim()
            j.save(app)
            V148AutoEdit.remember(app, false, j.output, j.outputFile)                     // v1.48: "InShot mein kholo" / voice inshot_open
            // v1.48: the cuts-only clean copy (his voice only, no text / stickers / music) for InShot, then the normal finish
            if (prep != null && src != null && V148AutoEdit.wantClean(app, j.pro, basic)) {
                exportClean(app, j, base, prep, src) { ok, side -> finishOk(app, j, saved, basic, missing, V148AutoEdit.resultNote(ok, side)) }
                return
            }
            finishOk(app, j, saved, basic, missing, "")
        } catch (e: Throwable) {
            val detail = ExportSupport.diagnostic("OUTPUT_SAVE", e)
            val prefs = app.getSharedPreferences("friday_export", Context.MODE_PRIVATE)
            val prev = prefs.getString("report", "").orEmpty()
            prefs.edit().putString("report", prev + "\nFAIL save | " + detail).apply()
            fail(app, "Export ke baad save fail: $detail. Copy report bhejo.")
        }
    }

    private fun finishOk(app: Context, j: AutoEditJob, saved: VideoSave.Result, basic: Boolean, missing: List<String>, cleanNote: String) {
        try {
            if (cancelled || !sm.busy) return
            if (cleanNote.isNotBlank()) { j.exportNote = (j.exportNote + cleanNote).trim(); j.save(app) }
            sm.done(); gate.end(); clearPending(app); transformer = null; KeepAwake.exporting = false
            val where = if (saved.ok) (saved.target?.label ?: "Gallery") else "sirf app mein (Meri Videos)"
            EditExportService.finish(app, true, when { basic -> "Sirf cuts wala video ready (pro effects nahi lage) • $where"; missing.isNotEmpty() -> "Video ready, kuch effects kam (${missing.take(2).joinToString(", ")}) • $where"; else -> (if (resultLine.isNotBlank()) "$resultLine • " else "") + "Saved: $where • tap = dekho" }, j.output)
            say(when { basic -> "Sirf cuts wala video ready hai, pro effects is phone par nahi lag paye. Details app mein hain."; missing.isNotEmpty() -> "Video ready hai $name, par kuch effects is phone par nahi lage. List app mein hai."; else -> Masti.maybe("Ho gaya $name! Video ready hai.", Masti.Ev.EDIT_DONE) })
            listener?.onDone(j, 0)
            finishedHook(j, null)
        } catch (e: Throwable) {
            fail(app, "Export ke baad save fail: ${ExportSupport.diagnostic("OUTPUT_SAVE", e)}. Copy report bhejo.")
        }
    }

    private fun appendReport(app: Context, line: String) {
        try { val prefs = app.getSharedPreferences("friday_export", Context.MODE_PRIVATE); prefs.edit().putString("report", prefs.getString("report", "").orEmpty() + "\n" + line).apply() } catch (_: Throwable) {}
    }

    /** v1.48: second export of the same cuts with the cut-only stage (1080, then 720): no captions / stickers / cards / music. */
    private fun exportClean(app: Context, j: AutoEditJob, base: String, prep: ProEngine.Prepared, src: Uri, then: (Boolean?, Int) -> Unit) {
        status(app, 0.99f, "Clean copy (InShot ke liye) bana rahi hoon…")
        val out = File(File(app.cacheDir, "autoedit").apply { mkdirs() }, "friday_clean.mp4")
        val log = ExportLog(android.os.Build.MODEL ?: "unknown", android.os.Build.VERSION.SDK_INT, "CLEAN " + sourceDesc(app, src) + " | ${ExportSupport.MEDIA3}")
        try {
            staged = StagedExport(app, src, V148AutoEdit.cleanPrep(prep), null, V148AutoEdit.cleanLadder(), out, log, object : StagedExport.Listener {
                override fun onStatus(p: Float, msg: String) { status(app, 0.99f, "Clean copy (InShot ke liye)… ${(p.coerceIn(0.42f, 1f) - 0.42f).div(0.58f).times(100).toInt()}%") }
                override fun onFinished(out: File?, stage: ExportStage?, log: ExportLog) {
                    staged = null
                    if (cancelled || !sm.busy) return
                    if (out == null || stage == null || !out.isFile || out.length() <= 0) { Assistant.addLog("SYS", "Clean copy fail: ${log.attempts.lastOrNull()?.detail?.take(120) ?: "?"}"); then(false, 0); return }
                    // v1.51: the clean twin gets the mastered voice (-14 LUFS, measured on the file), a clear name, and stays
                    // in the app (InShot button) — the Gallery holds only the captioned edit, so that is what he shares
                    io.execute {
                        val ld = try { V151Export.loudness(app, out, "clean-audio") } catch (e: Throwable) { V151Export.Line("final", "clean-audio", false, 0, ExportSupport.diagnostic("LUFS", e)) }
                        main.post {
                            if (cancelled || !sm.busy) return@post
                            try {
                                val name = V148AutoEdit.cleanName(base)
                                val keep = File(VideoProjects.dir(app), name)
                                out.copyTo(keep, overwrite = true)
                                try { keep.copyTo(File(File(app.filesDir, "autoedit"), "last_clean.mp4"), overwrite = true) } catch (_: Exception) {}
                                V148AutoEdit.remember(app, true, null, keep.absolutePath)
                                appendReport(app, "${if (ld.ok) "PASS" else "FAIL"} final ${ld.stage} ${ld.ms}ms | ${ld.detail}")
                                appendReport(app, "Clean copy: $name -> sirf app (Meri Videos / InShot button), bina captions/text, ${stage.id}")
                                then(true, stage.width)
                            } catch (e: Throwable) { then(false, 0) }
                        }
                    }
                }
            })
            staged!!.start()
        } catch (e: Throwable) { then(false, 0) }
    }
}
