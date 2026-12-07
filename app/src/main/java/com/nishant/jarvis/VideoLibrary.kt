package com.nishant.jarvis

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import org.json.JSONObject
import java.io.File

/**
 * v1.14 (his 7:07 PM bug: edited videos were nowhere on the phone). Every export is now saved through a VERIFIED chain:
 * Movies/JARVIS (MediaStore) → Download/JARVIS (MediaStore.Downloads) → legacy Movies/JARVIS file + media scan, each one read
 * back (row exists, size == the file) before it counts. The private copy is kept until a public copy is verified, and every export
 * also keeps its edit project (the AutoEditJob JSON + a hard link to its source clip) so "Studio mein re-edit karo" reopens it.
 */
object VideoSave {
    enum class Target(val label: String) { MOVIES("Gallery › Movies/Friday"), DOWNLOADS("Files › Download/Friday"), LEGACY("Movies/Friday (file)") }
    data class Result(val uri: Uri?, val target: Target?, val error: String) { val ok get() = uri != null }

    /** Pure: try the targets in order; an attempt counts only if it returns a uri AND the read-back size matches. */
    fun firstVerified(targets: List<Target>, expected: Long, attempt: (Target) -> Pair<Uri?, Long>?, errors: MutableList<String> = ArrayList()): Result {
        for (t in targets) {
            val r = try { attempt(t) } catch (e: Exception) { errors.add("${t.name}: ${e.message?.take(60)}"); null }
            if (r != null && r.first != null && verify(r.second, expected)) return Result(r.first, t, "")
            if (r != null && r.first != null) errors.add("${t.name}: size ${r.second} != $expected")
            else if (r == null && errors.none { it.startsWith(t.name) }) errors.add("${t.name}: no row")
        }
        return Result(null, null, errors.joinToString("; ").ifBlank { "unknown" })
    }
    fun verify(readBack: Long, expected: Long) = expected > 0 && readBack == expected
    fun targets(sdk: Int = Build.VERSION.SDK_INT): List<Target> = if (sdk >= 29) listOf(Target.MOVIES, Target.DOWNLOADS, Target.LEGACY) else listOf(Target.LEGACY)

    fun saveVerified(ctx: Context, f: File, name: String): Result {
        val expected = f.length()
        return firstVerified(targets(), expected, { t -> when (t) {
            Target.MOVIES -> insert(ctx, f, name, MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), Environment.DIRECTORY_MOVIES + "/Friday")
            Target.DOWNLOADS -> if (Build.VERSION.SDK_INT >= 29) insert(ctx, f, name, MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), Environment.DIRECTORY_DOWNLOADS + "/Friday") else null
            Target.LEGACY -> legacy(ctx, f, name)
        } })
    }

    private fun insert(ctx: Context, f: File, name: String, collection: Uri, rel: String): Pair<Uri?, Long>? {
        if (Build.VERSION.SDK_INT < 29) return null
        val cr = ctx.contentResolver
        val cv = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name); put(MediaStore.MediaColumns.MIME_TYPE, "video/mp4")
            put(MediaStore.MediaColumns.RELATIVE_PATH, rel); put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val u = cr.insert(collection, cv) ?: return null
        try {
            (cr.openOutputStream(u) ?: throw IllegalStateException("no stream")).use { o -> f.inputStream().use { it.copyTo(o) } }
            cv.clear(); cv.put(MediaStore.MediaColumns.IS_PENDING, 0); cr.update(u, cv, null, null)
            val size = readSize(ctx, u)
            if (!verify(size, f.length())) { try { cr.delete(u, null, null) } catch (_: Exception) {}; return null to size }
            return u to size
        } catch (e: Exception) { try { cr.delete(u, null, null) } catch (_: Exception) {}; throw e }
    }

    fun readSize(ctx: Context, u: Uri): Long {
        try { ctx.contentResolver.query(u, arrayOf(MediaStore.MediaColumns.SIZE), null, null, null)?.use { c -> if (c.moveToFirst()) { val s = c.getLong(0); if (s > 0) return s } } } catch (_: Exception) {}
        return try { ctx.contentResolver.openFileDescriptor(u, "r")?.use { it.statSize } ?: -1 } catch (_: Exception) { -1 }
    }

    @Suppress("DEPRECATION")
    private fun legacy(ctx: Context, f: File, name: String): Pair<Uri?, Long>? {
        val d = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES), "Friday").apply { mkdirs() }
        val dst = File(d, name); f.copyTo(dst, overwrite = true)
        try { MediaScannerConnection.scanFile(ctx, arrayOf(dst.absolutePath), arrayOf("video/mp4"), null) } catch (_: Exception) {}
        return Uri.fromFile(dst) to dst.length()
    }
}

/** Every export's private copy + project, newest first (filesDir/autoedit/exports). */
object VideoProjects {
    const val KEEP = 12
    fun dir(ctx: Context) = File(File(ctx.filesDir, "autoedit"), "exports").apply { mkdirs() }

    data class Entry(val base: String, val title: String, val time: Long, val privateFile: File?, val publicUri: String?, val savedWhere: String, val project: File?, val durationMs: Long, val size: Long)

    /** Saves the edit project next to the output; the source clip is hard-linked (no extra space) so re-edit opens the right raw video. */
    fun record(ctx: Context, j: AutoEditJob, base: String, keep: File, res: VideoSave.Result): File? = try {
        val d = dir(ctx)
        val src = File(j.source)
        val srcKeep = File(d, "${base}_src.mp4")
        if (src.isFile && !srcKeep.exists()) {
            try { android.system.Os.link(src.absolutePath, srcKeep.absolutePath) } catch (_: Throwable) {}
            if (!srcKeep.exists() && src.length() < 250L * 1024 * 1024) try { src.copyTo(srcKeep, true) } catch (_: Exception) {}
        }
        val o = j.toJson().put("source", if (srcKeep.isFile) srcKeep.absolutePath else j.source).put("output", res.uri?.toString()).put("outputFile", keep.absolutePath)
        val meta = JSONObject().put("base", base).put("time", System.currentTimeMillis()).put("title", j.plan?.title ?: "").put("savedWhere", res.target?.label ?: "")
            .put("error", res.error).put("job", o)
        File(d, "$base.json").also { it.writeText(meta.toString()) }.also { prune(ctx) }
            .also { HomeCards.video(j.plan?.title?.takeIf { t -> t.isNotBlank() } ?: base, res.uri?.toString() ?: keep.absolutePath, it.absolutePath) }   // v1.24 chat card
    } catch (_: Exception) { null }

    fun list(ctx: Context): List<Entry> = dir(ctx).listFiles { f -> f.name.endsWith(".json") }.orEmpty().mapNotNull { f ->
        try {
            val m = JSONObject(f.readText()); val job = m.optJSONObject("job") ?: JSONObject()
            val base = m.optString("base", f.nameWithoutExtension)
            val pf = File(dir(ctx), "$base.mp4").takeIf { it.isFile }
            Entry(base, m.optString("title"), m.optLong("time", f.lastModified()), pf, if (job.isNull("output")) null else job.optString("output").ifBlank { null },
                m.optString("savedWhere"), f, job.optLong("durationMs"), pf?.length() ?: 0)
        } catch (_: Exception) { null }
    }.sortedByDescending { it.time }

    /** Keep the newest [KEEP] projects; an older private copy is deleted only when its public copy exists. */
    fun prune(ctx: Context) {
        val all = list(ctx)
        for (e in all.drop(KEEP)) {
            if (e.publicUri != null) { e.privateFile?.delete(); File(dir(ctx), "${e.base}_src.mp4").delete(); e.project?.delete() }
        }
    }

    /** Opens FRIDAY Studio with that export's full project (cuts, captions, music, hook…); without a project/source, the mp4 as one clip. */
    fun reedit(ctx: Context, e: Entry?, fallbackVideo: File?): Boolean {
        // v1.15: Studio resolves the project itself (project → mp4 as one clip, duration probed) and shows why if it cannot
        val video = fallbackVideo ?: e?.privateFile
        if (e?.project == null && video == null) return false
        try { StudioLoad.resolve(e?.project, null, video, null, StudioLoad::probeMs).job?.save(ctx) } catch (_: Exception) {}   // also the current job (Auto Edit / voice edits continue on it)
        ctx.startActivity(StudioLoad.intent(ctx, e?.project, video).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        return true
    }
}

/** "Meri Videos": public JARVIS videos (Movies/JARVIS + Download/JARVIS) + private exports that never reached the gallery. */
object VideoLibrary {
    data class Item(val title: String, val time: Long, val durationMs: Long, val size: Long, val uri: Uri?, val file: File?, val where: String, val project: VideoProjects.Entry?) {
        val inGallery get() = uri != null && uri.scheme == "content"
    }

    fun publicVideos(ctx: Context): List<Item> {
        val out = ArrayList<Item>()
        if (Build.VERSION.SDK_INT < 29) {
            @Suppress("DEPRECATION")
            File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES), "JARVIS").listFiles()?.filter { it.name.endsWith(".mp4") }?.forEach {
                out.add(Item(it.name, it.lastModified(), 0, it.length(), Uri.fromFile(it), it, "Movies/Friday", null)) }
            return out
        }
        for ((col, label) in listOf(MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY) to "Movies/Friday", MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY) to "Download/Friday")) {
            try {
                ctx.contentResolver.query(col, arrayOf(MediaStore.MediaColumns._ID, MediaStore.MediaColumns.DISPLAY_NAME, MediaStore.MediaColumns.DATE_ADDED, MediaStore.MediaColumns.SIZE, MediaStore.MediaColumns.DURATION, MediaStore.MediaColumns.RELATIVE_PATH),
                    MediaStore.MediaColumns.RELATIVE_PATH + " LIKE ? AND " + MediaStore.MediaColumns.MIME_TYPE + " LIKE 'video/%'", arrayOf(label.substringBefore("/") + "/Friday%"), MediaStore.MediaColumns.DATE_ADDED + " DESC")?.use { c ->
                    while (c.moveToNext()) {
                        val u = ContentUris.withAppendedId(col, c.getLong(0))
                        out.add(Item(c.getString(1) ?: "video.mp4", c.getLong(2) * 1000, c.getLong(4), c.getLong(3), u, null, label, null))
                    }
                }
            } catch (_: Exception) {}
        }
        return out
    }

    /** Merge: projects first (with their public uri when it still exists), then gallery-only videos, then old private outputs (v1.12/v1.13 recovery). */
    fun all(ctx: Context): List<Item> {
        val pub = publicVideos(ctx)
        val pubNames = pub.associateBy { it.title }
        val items = ArrayList<Item>()
        val used = HashSet<String>()
        for (e in VideoProjects.list(ctx)) {
            val p = pubNames["${e.base}.mp4"]
            if (p != null) used.add(p.title)
            // the saved uri may be invisible to the query (e.g. after a reinstall) — still counts if it reads back
            val known = if (p == null) e.publicUri?.let { Uri.parse(it) }?.takeIf { VideoSave.readSize(ctx, it) > 0 } else null
            items.add(Item(e.title.ifBlank { e.base }, e.time, e.durationMs, p?.size ?: e.size, p?.uri ?: known, e.privateFile,
                p?.where ?: (if (known != null) e.savedWhere.ifBlank { "Gallery" } else "Sirf app mein"), e))
        }
        pub.filter { it.title !in used }.forEach { items.add(it) }
        // older versions kept only these private files — recoverable now
        for (f in listOf(File(File(ctx.filesDir, "autoedit"), "last_edit.mp4"), File(File(ctx.cacheDir, "autoedit"), "friday_edit.mp4")))
            if (f.isFile && f.length() > 0 && items.none { it.file?.length() == f.length() && it.time / 60000 == f.lastModified() / 60000 })
                items.add(Item("Purani edit (" + f.name + ")", f.lastModified(), 0, f.length(), null, f, "Sirf app mein", null))
        return items.sortedByDescending { it.time }
    }

    fun saveToGallery(ctx: Context, it: Item): VideoSave.Result {
        val f = it.file ?: return VideoSave.Result(null, null, "file missing")
        val name = if (it.project != null) "${it.project.base}.mp4" else "FRIDAY_recovered_${it.time / 1000}.mp4"
        val r = VideoSave.saveVerified(ctx, f, name)
        if (r.ok && it.project?.project != null) try {
            val m = JSONObject(it.project.project.readText()); m.optJSONObject("job")?.put("output", r.uri.toString()); m.put("savedWhere", r.target?.label ?: ""); it.project.project.writeText(m.toString())
        } catch (_: Exception) {}
        return r
    }

    fun playIntent(it: Item): Intent? {
        val u = it.uri ?: it.file?.let { f -> PowerPack.fileUriPrivate(f) } ?: return null
        return Intent(Intent.ACTION_VIEW).setDataAndType(u, "video/mp4").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    fun shareIntent(it: Item, youtube: Boolean): Intent? {
        val u = it.uri ?: it.file?.let { f -> PowerPack.fileUriPrivate(f) } ?: return null
        val i = Intent(Intent.ACTION_SEND).setType("video/mp4").putExtra(Intent.EXTRA_STREAM, u).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        if (youtube) i.setPackage("com.google.android.youtube")
        return if (youtube) i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) else Intent.createChooser(i, "Video share karo").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    fun delete(ctx: Context, it: Item): Boolean {
        var ok = false
        it.uri?.let { u -> ok = try { if (u.scheme == "file") File(u.path!!).delete() else ctx.contentResolver.delete(u, null, null) > 0 } catch (_: Exception) { false } }
        it.file?.let { f -> if (f.delete()) ok = true }
        it.project?.let { p -> p.project?.delete(); File(VideoProjects.dir(ctx), "${p.base}_src.mp4").delete(); ok = true }
        return ok
    }
}
