package com.nishant.jarvis

import android.content.Context
import android.content.Intent
import android.media.MediaMetadataRetriever
import org.json.JSONObject
import java.io.File

/**
 * v1.15 fix (his 8:20 PM bug: "re-edit par click karke editor mein import nahi ho rahi"). Before: every "Studio mein re-edit"
 * button (result screen, done notification) started StudioActivity with NO data; Studio silently read autoedit/last.json and showed
 * "Pehle video chuno" with no picker when that job could not be read (missing source clip, a JSON field it could not parse,
 * duration 0 from a fallback job) — a dead end. Now every caller passes WHICH export to open (its project JSON + the exported mp4),
 * Studio tries project → last job → the exported mp4 as one clip (duration probed), says out loud and on screen what it loaded or
 * why it could not, and offers a picker.
 */
object StudioLoad {
    const val EXTRA_PROJECT = "studio_project"   // VideoProjects meta JSON ({"job":{...}}) of one export
    const val EXTRA_VIDEO = "studio_video"       // an mp4 file to open as ONE clip when no project can be used

    data class Result(val job: AutoEditJob?, val route: String, val problems: List<String>) {
        val ok get() = job != null
        /** Visible Hinglish line for the Studio hint. */
        fun line(): String = when {
            job == null -> "⚠️ Video editor mein load nahi hui (${problems.joinToString("; ").take(120).ifBlank { "koi video nahi mili" }}). \"📂 Video chuno\" dabao."
            route == "video" -> "Project nahi mila, isliye video ek clip ki tarah khuli hai — cuts/captions FRIDAY se dobara lagao ya khud edit karo."
            else -> ""
        }
    }

    /** The intent every "re-edit" button sends. */
    fun intent(ctx: Context, project: File?, video: File?): Intent = Intent(ctx, StudioActivity::class.java).apply {
        if (project != null) putExtra(EXTRA_PROJECT, project.absolutePath)
        if (video != null) putExtra(EXTRA_VIDEO, video.absolutePath)
    }

    /** Newest export's project (written by EditRunner.complete via VideoProjects.record). */
    fun latestProject(ctx: Context): File? = VideoProjects.list(ctx).firstOrNull()?.project

    fun resolve(ctx: Context, i: Intent?): Result = resolve(i?.getStringExtra(EXTRA_PROJECT)?.let { File(it) }, AutoEditJob.file(ctx),
        i?.getStringExtra(EXTRA_VIDEO)?.let { File(it) }, File(File(ctx.filesDir, "autoedit"), "last_edit.mp4"), ::probeMs)

    /** Pure decision (unit-tested): project → last job → given video → last export, each needs its clip on disk. */
    fun resolve(project: File?, lastJob: File?, video: File?, lastExport: File?, probe: (String) -> Long): Result {
        val problems = ArrayList<String>()
        fun fromFile(f: File?, label: String, meta: Boolean): AutoEditJob? {
            if (f == null) return null
            if (!f.isFile) { problems.add("$label file nahi mili"); return null }
            return try {
                val o = JSONObject(f.readText()); val jj = if (meta) o.optJSONObject("job") ?: throw IllegalStateException("no job") else o
                val j = AutoEditJob.fromJson(jj)
                if (j.source.isBlank() || !File(j.source).isFile) { problems.add("$label ki original clip nahi mili"); null }
                else { if (j.durationMs <= 0) j.durationMs = probe(j.source); j }
            } catch (e: Exception) { problems.add("$label padh nahi paya (${e.javaClass.simpleName})"); null }
        }
        fromFile(project, "project", true)?.let { return Result(it, "project", problems) }
        fromFile(lastJob, "pichla job", false)?.let { return Result(it, "last", problems) }
        for ((v, label) in listOf(video to "video", lastExport to "aakhri export")) {
            if (v == null) continue
            if (!v.isFile || v.length() == 0L) { problems.add("$label file nahi mili"); continue }
            return Result(AutoEditJob(v.absolutePath, durationMs = probe(v.absolutePath)), "video", problems)
        }
        return Result(null, "none", problems)
    }

    fun probeMs(path: String): Long = try { MediaMetadataRetriever().run { setDataSource(path); val d = extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L; release(); d } } catch (_: Throwable) { 0L }
}
