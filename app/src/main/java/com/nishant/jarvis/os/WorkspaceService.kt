package com.nishant.jarvis.os

import android.content.Context
import java.util.Locale

/**
 * v1.69 Karen OS workspaces. Everything in the OS belongs to exactly one workspace (own business or, from Phase 10, a client).
 * A default "Personal" workspace always exists; the current one is remembered in prefs ("karen_os" › current_ws).
 */
object WorkspaceService {
    data class Workspace(val id: Long, val name: String, val kind: String, val status: String, val color: String?, val archived: Boolean, val createdAt: Long)
    const val DEFAULT_NAME = "Personal"
    const val OWN = "own"; const val CLIENT = "client"
    private const val PREFS = "karen_os"

    class Invalid(msg: String) : IllegalArgumentException(msg)

    fun validName(name: String): String {
        val n = name.trim().replace(Regex("\\s+"), " ")
        if (n.length < 2) throw Invalid("Workspace ka naam kam se kam 2 letters ka ho")
        if (n.length > 40) throw Invalid("Workspace ka naam 40 letters se chhota rakho")
        return n
    }

    fun create(db: KarenDb, name: String, kind: String = OWN, color: String? = null): Workspace {
        val n = validName(name)
        require(kind == OWN || kind == CLIENT) { "kind" }
        find(db, n)?.let { if (!it.archived) throw Invalid("\"$n\" naam ka workspace pehle se hai") }
        val now = KarenDb.now()
        val id = db.writableDatabase.insertOrThrow("workspace", null, cv("name" to n, "kind" to kind, "status" to "active", "color" to color, "archived" to false, "created_at" to now, "updated_at" to now))
        AuditLog.log(db, id, AuditLog.USER, "workspace_create", n)
        return get(db, id)!!
    }

    fun get(db: KarenDb, id: Long): Workspace? = db.readableDatabase.rawQuery("SELECT * FROM workspace WHERE id=?", arrayOf(id.toString())).mapAll(::row).firstOrNull()
    fun find(db: KarenDb, name: String): Workspace? = db.readableDatabase.rawQuery("SELECT * FROM workspace WHERE lower(name)=? ORDER BY archived, id LIMIT 1", arrayOf(name.trim().lowercase(Locale.ROOT))).mapAll(::row).firstOrNull()
    fun list(db: KarenDb, includeArchived: Boolean = false): List<Workspace> {
        ensureDefault(db)
        return db.readableDatabase.rawQuery("SELECT * FROM workspace" + (if (includeArchived) "" else " WHERE archived=0") + " ORDER BY id", null).mapAll(::row)
    }

    /** The "Personal" workspace (created on first use). */
    fun ensureDefault(db: KarenDb): Workspace {
        db.readableDatabase.rawQuery("SELECT * FROM workspace WHERE archived=0 ORDER BY id LIMIT 1", null).mapAll(::row).firstOrNull()?.let { return it }
        val now = KarenDb.now()
        val id = db.writableDatabase.insertOrThrow("workspace", null, cv("name" to DEFAULT_NAME, "kind" to OWN, "status" to "active", "archived" to false, "created_at" to now, "updated_at" to now))
        return get(db, id)!!
    }

    fun rename(db: KarenDb, id: Long, name: String): Workspace {
        val n = validName(name)
        find(db, n)?.let { if (it.id != id && !it.archived) throw Invalid("\"$n\" naam ka workspace pehle se hai") }
        db.writableDatabase.update("workspace", cv("name" to n, "updated_at" to KarenDb.now()), "id=?", arrayOf(id.toString()))
        AuditLog.log(db, id, AuditLog.USER, "workspace_rename", n)
        return get(db, id) ?: throw Invalid("workspace nahi mila")
    }

    /** Archive (never deletes data). The last active workspace can't be archived. */
    fun archive(db: KarenDb, id: Long) {
        if (list(db).count { it.id != id } == 0) throw Invalid("Kam se kam ek workspace chahiye")
        db.writableDatabase.update("workspace", cv("archived" to true, "status" to "archived", "updated_at" to KarenDb.now()), "id=?", arrayOf(id.toString()))
        AuditLog.log(db, id, AuditLog.USER, "workspace_archive", id.toString())
    }

    /** Fuzzy name match for voice ("autocut workspace kholo" → "AutoCut AI"). */
    fun match(db: KarenDb, spoken: String): Workspace? {
        val q = norm(spoken); if (q.isEmpty()) return null
        val all = list(db)
        return all.firstOrNull { norm(it.name) == q } ?: all.firstOrNull { norm(it.name).startsWith(q) || q.startsWith(norm(it.name)) } ?: all.firstOrNull { norm(it.name).contains(q) }
    }
    private fun norm(s: String) = s.lowercase(Locale.ROOT).replace(Regex("[^a-z0-9\\u0900-\\u097F]"), "")

    // ---- current workspace (per phone)
    fun currentId(ctx: Context, db: KarenDb): Long {
        val sp = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val id = sp.getLong("current_ws", -1L)
        val ws = if (id > 0) get(db, id)?.takeIf { !it.archived } else null
        return ws?.id ?: ensureDefault(db).id.also { sp.edit().putLong("current_ws", it).apply() }
    }
    fun current(ctx: Context, db: KarenDb): Workspace = get(db, currentId(ctx, db)) ?: ensureDefault(db)
    fun switchTo(ctx: Context, db: KarenDb, id: Long): Workspace {
        val ws = get(db, id)?.takeIf { !it.archived } ?: throw Invalid("workspace nahi mila")
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putLong("current_ws", ws.id).apply()
        AuditLog.log(db, ws.id, AuditLog.USER, "workspace_switch", ws.name)
        return ws
    }

    private fun row(c: android.database.Cursor) = Workspace(c.lng("id"), c.str("name") ?: "", c.str("kind") ?: OWN, c.str("status") ?: "active", c.str("color"), c.int("archived") == 1, c.lng("created_at"))
}
