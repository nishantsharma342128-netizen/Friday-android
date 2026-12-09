package com.nishant.jarvis.os

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

/**
 * v1.69 Karen OS (Phase 1): the one app database, `karen_os.db` (framework SQLite — no Room/KSP).
 * Every table carries `created_at` / `updated_at` (epoch ms); every OS row except `workspace` carries `workspace_id`.
 * Migrations are additive and versioned in [migrate]; [VERSION] 1 is the Phase 1 schema (docs/DB_SCHEMA.md).
 */
class KarenDb(ctx: Context?, name: String? = NAME) : SQLiteOpenHelper(ctx, name, null, VERSION) {

    override fun onConfigure(db: SQLiteDatabase) { db.setForeignKeyConstraintsEnabled(false) }
    override fun onCreate(db: SQLiteDatabase) { migrate(db, 0, VERSION) }
    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) { migrate(db, oldVersion, newVersion) }

    companion object {
        const val NAME = "karen_os.db"
        const val VERSION = 1
        @Volatile private var inst: KarenDb? = null
        /** Tests swap the clock. */
        @Volatile var clock: () -> Long = { System.currentTimeMillis() }
        fun now() = clock()

        fun get(ctx: Context): KarenDb = inst ?: synchronized(this) { inst ?: KarenDb(ctx.applicationContext).also { inst = it } }
        /** Tests: in-memory db (name = null) or a fresh file. */
        fun useForTests(db: KarenDb?) { synchronized(this) { inst?.takeIf { it !== db }?.close(); inst = db } }

        /** Table names in creation order (tests check every one exists). */
        val TABLES = listOf("workspace", "memory_item", "task", "task_step", "workflow", "approval_request", "audit_log", "connection")

        fun migrate(db: SQLiteDatabase, from: Int, to: Int) {
            if (from < 1 && to >= 1) v1(db)
        }

        private fun v1(db: SQLiteDatabase) {
            val ts = "created_at INTEGER NOT NULL, updated_at INTEGER NOT NULL"
            db.execSQL("CREATE TABLE IF NOT EXISTS workspace (id INTEGER PRIMARY KEY, name TEXT NOT NULL, kind TEXT NOT NULL DEFAULT 'own', status TEXT NOT NULL DEFAULT 'active', owner_note TEXT, color TEXT, archived INTEGER NOT NULL DEFAULT 0, $ts)")
            db.execSQL("CREATE TABLE IF NOT EXISTS memory_item (id INTEGER PRIMARY KEY, workspace_id INTEGER NOT NULL, kind TEXT NOT NULL DEFAULT 'fact', text TEXT NOT NULL, source TEXT, entity_type TEXT, entity_id TEXT, tokens TEXT, embedding BLOB, pinned INTEGER NOT NULL DEFAULT 0, deleted INTEGER NOT NULL DEFAULT 0, $ts)")
            db.execSQL("CREATE INDEX IF NOT EXISTS idx_mem_ws ON memory_item(workspace_id, deleted)")
            db.execSQL("CREATE TABLE IF NOT EXISTS task (id INTEGER PRIMARY KEY, workspace_id INTEGER NOT NULL, title TEXT NOT NULL, kind TEXT NOT NULL DEFAULT 'manual', status TEXT NOT NULL DEFAULT 'queued', progress INTEGER NOT NULL DEFAULT 0, step INTEGER NOT NULL DEFAULT 0, input_json TEXT, output_json TEXT, error TEXT, retries INTEGER NOT NULL DEFAULT 0, max_retries INTEGER NOT NULL DEFAULT 3, next_run_at INTEGER NOT NULL DEFAULT 0, parent_id INTEGER, workflow_id INTEGER, started_at INTEGER, finished_at INTEGER, $ts)")
            db.execSQL("CREATE INDEX IF NOT EXISTS idx_task_status ON task(status, next_run_at)")
            db.execSQL("CREATE TABLE IF NOT EXISTS task_step (id INTEGER PRIMARY KEY, workspace_id INTEGER NOT NULL, task_id INTEGER NOT NULL, idx INTEGER NOT NULL, title TEXT NOT NULL, status TEXT NOT NULL DEFAULT 'pending', tool_id TEXT NOT NULL, args_json TEXT, result_json TEXT, error TEXT, approval_action TEXT, approval_id INTEGER, $ts)")
            db.execSQL("CREATE INDEX IF NOT EXISTS idx_step_task ON task_step(task_id, idx)")
            db.execSQL("CREATE TABLE IF NOT EXISTS workflow (id INTEGER PRIMARY KEY, workspace_id INTEGER NOT NULL, name TEXT NOT NULL, trigger TEXT NOT NULL DEFAULT 'manual', cron_or_interval TEXT, steps_json TEXT NOT NULL, enabled INTEGER NOT NULL DEFAULT 1, last_run_at INTEGER, $ts)")
            db.execSQL("CREATE TABLE IF NOT EXISTS approval_request (id INTEGER PRIMARY KEY, workspace_id INTEGER NOT NULL, action_type TEXT NOT NULL, title TEXT NOT NULL, details TEXT, reason TEXT, resources_json TEXT, expected_outcome TEXT, risks TEXT, rollback_plan TEXT, status TEXT NOT NULL DEFAULT 'pending', decided_at INTEGER, decision_note TEXT, modified_json TEXT, task_id INTEGER, step_idx INTEGER, $ts)")
            db.execSQL("CREATE INDEX IF NOT EXISTS idx_appr_status ON approval_request(status)")
            db.execSQL("CREATE TABLE IF NOT EXISTS audit_log (id INTEGER PRIMARY KEY, workspace_id INTEGER NOT NULL, actor TEXT NOT NULL, action TEXT NOT NULL, target TEXT, result TEXT NOT NULL, detail TEXT, approval_id INTEGER, $ts)")
            db.execSQL("CREATE INDEX IF NOT EXISTS idx_audit_time ON audit_log(created_at)")
            db.execSQL("CREATE TABLE IF NOT EXISTS connection (id INTEGER PRIMARY KEY, workspace_id INTEGER NOT NULL, provider TEXT NOT NULL, account_label TEXT, status TEXT NOT NULL DEFAULT 'awaiting_connection', scopes TEXT, last_ok_at INTEGER, last_error TEXT, secret_ref TEXT, $ts, UNIQUE(workspace_id, provider))")
        }
    }
}

/** Small helpers so the services read like plain Kotlin. */
internal fun cv(vararg p: Pair<String, Any?>): ContentValues = ContentValues().apply {
    for ((k, v) in p) when (v) {
        null -> putNull(k)
        is String -> put(k, v)
        is Int -> put(k, v)
        is Long -> put(k, v)
        is Boolean -> put(k, if (v) 1 else 0)
        is Double -> put(k, v)
        is Float -> put(k, v)
        is ByteArray -> put(k, v)
        else -> put(k, v.toString())
    }
}
internal fun Cursor.str(c: String): String? = getColumnIndex(c).let { if (it < 0 || isNull(it)) null else getString(it) }
internal fun Cursor.lng(c: String): Long = getColumnIndex(c).let { if (it < 0 || isNull(it)) 0L else getLong(it) }
internal fun Cursor.lngOrNull(c: String): Long? = getColumnIndex(c).let { if (it < 0 || isNull(it)) null else getLong(it) }
internal fun Cursor.int(c: String): Int = getColumnIndex(c).let { if (it < 0 || isNull(it)) 0 else getInt(it) }
internal fun Cursor.blob(c: String): ByteArray? = getColumnIndex(c).let { if (it < 0 || isNull(it)) null else getBlob(it) }
internal inline fun <T> Cursor.mapAll(f: (Cursor) -> T): List<T> = use { c -> val out = ArrayList<T>(); while (c.moveToNext()) out.add(f(c)); out }
