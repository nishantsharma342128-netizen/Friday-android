package com.nishant.jarvis

import android.content.Context
import org.json.JSONObject
import java.io.File

/** v1.15 "Meri Scenes": scenes saved as JSON (+ a PNG thumbnail) in app storage (filesDir/scenes). */
object SceneStore {
    data class Entry(val id: String, val name: String, val time: Long, val objects: Int, val json: File, val thumb: File?)

    fun dir(ctx: Context) = File(ctx.filesDir, "scenes").apply { mkdirs() }
    fun newId() = "sc_" + System.currentTimeMillis().toString(36)

    fun save(ctx: Context, id: String, s: Scene3D.Scene, png: ByteArray? = null): Entry {
        val j = File(dir(ctx), "$id.json")
        val tmp = File(dir(ctx), "$id.json.tmp"); tmp.writeText(s.json().put("savedAt", System.currentTimeMillis()).toString()); tmp.renameTo(j)
        val t = File(dir(ctx), "$id.png"); if (png != null && png.size > 100) t.writeBytes(png)
        File(dir(ctx), "last.txt").writeText(id)
        HomeCards.scene(id, s.name, s.objects.size)   // v1.24 chat card (same scene updates in place)
        return Entry(id, s.name, j.lastModified(), s.objects.size, j, t.takeIf { it.exists() })
    }

    fun load(ctx: Context, id: String): Scene3D.Scene? = try { Scene3D.parse(File(dir(ctx), "$id.json").readText()) } catch (_: Exception) { null }
    fun lastId(ctx: Context): String? = File(dir(ctx), "last.txt").takeIf { it.exists() }?.readText()?.trim()?.takeIf { File(dir(ctx), "$it.json").exists() }

    fun list(ctx: Context): List<Entry> = dir(ctx).listFiles { f -> f.name.endsWith(".json") }.orEmpty().mapNotNull { f ->
        try { val o = JSONObject(f.readText()); val id = f.name.removeSuffix(".json")
            Entry(id, o.optString("name", "Scene"), o.optLong("savedAt", f.lastModified()), o.optJSONArray("objects")?.length() ?: 0, f, File(dir(ctx), "$id.png").takeIf { it.exists() })
        } catch (_: Exception) { null } }.sortedByDescending { it.time }

    fun delete(ctx: Context, id: String) { File(dir(ctx), "$id.json").delete(); File(dir(ctx), "$id.png").delete() }
    fun rename(ctx: Context, id: String, name: String): Boolean { val s = load(ctx, id) ?: return false; s.name = name.take(40); save(ctx, id, s); return true }
}
