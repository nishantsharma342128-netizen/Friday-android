package com.nishant.jarvis.os

import com.nishant.jarvis.Bm25
import com.nishant.jarvis.DocChunks
import com.nishant.jarvis.DocVec
import com.nishant.jarvis.Err
import com.nishant.jarvis.LongMemory
import java.util.Locale

/**
 * v1.69 Karen OS MemoryService: one searchable long-term memory per workspace (`memory_item`).
 *  • remember / search / forget / pin, workspace-scoped;
 *  • ranking = the PDF chat's offline [Bm25] (Hinglish bridge, stemming) + pinned/recency nudges; when an [Embedder] is
 *    available (his Gemini key) the cosine similarity of stored [DocVec] embeddings is blended in — offline search never breaks;
 *  • the old "yaad rakhna" facts ([LongMemory]) are imported idempotently (source `import:long_memory:<id>`), so nothing he
 *    taught Karen before is lost and nothing is duplicated;
 *  • never stores secrets (OTP, PIN, password, CVV, card / Aadhaar / account numbers).
 */
object MemoryService {
    val KINDS = listOf("fact", "decision", "preference", "note", "event")

    data class Item(val id: Long, val workspaceId: Long, val kind: String, val text: String, val source: String?, val entityType: String?,
                    val entityId: String?, val pinned: Boolean, val createdAt: Long, val updatedAt: Long, val embedding: FloatArray? = null)
    data class Hit(val item: Item, val score: Double)

    /** Optional embeddings (Gemini, his key). Return null on any failure — search falls back to BM25. */
    interface Embedder { fun doc(text: String): FloatArray?; fun query(text: String): FloatArray? }
    @Volatile var embedder: Embedder? = null

    class Refused(msg: String) : IllegalArgumentException(msg)

    private val SENSITIVE = Regex("(?i)\\b(otp|one time password|pin|password|passcode|cvv|card number|credit card|debit card|aadhaar|aadhar|upi pin|pan card number|bank account number)\\b|\\b\\d{12,19}\\b")
    fun isSensitive(text: String): Boolean = SENSITIVE.containsMatchIn(text)

    fun remember(db: KarenDb, workspaceId: Long, text0: String, kind: String = "fact", source: String? = "user", entityType: String? = null, entityId: String? = null, pinned: Boolean = false): Item {
        val text = text0.trim().replace(Regex("\\s+"), " ").take(1000)
        if (text.length < 3) throw Refused("Itni chhoti baat yaad nahi rakh sakti")
        if (isSensitive(text)) { AuditLog.log(db, workspaceId, AuditLog.KAREN, "memory_refused", kind, AuditLog.BLOCKED, "sensitive"); throw Refused("Ye sensitive lagta hai (OTP/PIN/password/card/Aadhaar) — main ise save nahi karti") }
        val k = if (kind in KINDS) kind else "note"
        val now = KarenDb.now()
        // near-duplicate → update in place (same rule as LongMemory)
        val dup = items(db, workspaceId).firstOrNull { LongMemory.similarity(it.text, text) >= 0.75 || LongMemory.subjectClash(it.text, text) }
        val vec = try { embedder?.doc(text) } catch (t: Throwable) { Err.log("MemoryService", t); null }
        val tokens = Bm25.tokens(text).joinToString(" ")
        val id = if (dup != null) {
            db.writableDatabase.update("memory_item", cv("text" to text, "kind" to k, "tokens" to tokens, "embedding" to vec?.let { DocVec.pack(listOf(it)) }, "updated_at" to now,
                "pinned" to (pinned || dup.pinned)), "id=?", arrayOf(dup.id.toString())); dup.id
        } else db.writableDatabase.insertOrThrow("memory_item", null, cv("workspace_id" to workspaceId, "kind" to k, "text" to text, "source" to source,
            "entity_type" to entityType, "entity_id" to entityId, "tokens" to tokens, "embedding" to vec?.let { DocVec.pack(listOf(it)) }, "pinned" to pinned, "deleted" to false,
            "created_at" to now, "updated_at" to now))
        AuditLog.log(db, workspaceId, AuditLog.KAREN, if (dup != null) "memory_update" else "memory_add", k, AuditLog.OK, text.take(60))
        return get(db, id)!!
    }

    fun get(db: KarenDb, id: Long): Item? = db.readableDatabase.rawQuery("SELECT * FROM memory_item WHERE id=? AND deleted=0", arrayOf(id.toString())).mapAll(::row).firstOrNull()
    fun items(db: KarenDb, workspaceId: Long, kind: String? = null): List<Item> =
        db.readableDatabase.rawQuery("SELECT * FROM memory_item WHERE workspace_id=? AND deleted=0" + (if (kind != null) " AND kind=?" else "") + " ORDER BY pinned DESC, updated_at DESC",
            if (kind != null) arrayOf(workspaceId.toString(), kind) else arrayOf(workspaceId.toString())).mapAll(::row)
    fun count(db: KarenDb, workspaceId: Long): Int = db.readableDatabase.rawQuery("SELECT COUNT(*) FROM memory_item WHERE workspace_id=? AND deleted=0", arrayOf(workspaceId.toString())).use { if (it.moveToFirst()) it.getInt(0) else 0 }

    /**
     * Best matches first. Only items sharing at least one query term (BM25) or — with embeddings — a cosine ≥ 0.55 are returned.
     * Scope is always one workspace.
     */
    fun search(db: KarenDb, workspaceId: Long, query: String, k: Int = 5): List<Hit> {
        val all = items(db, workspaceId)
        if (all.isEmpty() || query.isBlank()) return emptyList()
        val bm = Bm25(all.mapIndexed { i, m -> DocChunks.Chunk(i, 0, m.text) })
        val raw = bm.search(query, all.size)
        val top = raw.maxOfOrNull { it.second } ?: 0.0
        val scores = HashMap<Int, Double>()
        for ((i, s) in raw) scores[i] = if (top > 0) s / top else 0.0
        val qv = if (all.any { it.embedding != null }) (try { embedder?.query(query) } catch (t: Throwable) { Err.log("MemoryService", t); null }) else null
        if (qv != null) all.forEachIndexed { i, m ->
            val v = m.embedding ?: return@forEachIndexed
            val cos = DocVec.dot(qv, v).toDouble()
            if (cos >= 0.55 || scores.containsKey(i)) scores[i] = (scores[i] ?: 0.0) * 0.6 + cos * 0.8
        }
        val now = KarenDb.now()
        return scores.entries.map { (i, s) ->
            val m = all[i]
            val ageDays = (now - m.updatedAt).coerceAtLeast(0L) / 86_400_000.0
            Hit(m, s + (if (m.pinned) 0.15 else 0.0) + 0.05 / (1.0 + ageDays / 30.0))
        }.sortedByDescending { it.score }.take(k)
    }

    fun forget(db: KarenDb, id: Long): Boolean {
        val m = get(db, id) ?: return false
        val n = db.writableDatabase.update("memory_item", cv("deleted" to true, "updated_at" to KarenDb.now()), "id=?", arrayOf(id.toString()))
        if (n > 0) AuditLog.log(db, m.workspaceId, AuditLog.USER, "memory_forget", m.kind, AuditLog.OK, m.text.take(60))
        return n > 0
    }
    /** "bhool jao <query>": forgets the clearly-best match only (never a broad wipe). */
    fun forgetQuery(db: KarenDb, workspaceId: Long, query: String): Item? {
        val hits = search(db, workspaceId, query, 2)
        val best = hits.firstOrNull() ?: return null
        if (best.score < 0.5) return null
        return if (forget(db, best.item.id)) best.item else null
    }
    fun pin(db: KarenDb, id: Long, on: Boolean): Boolean =
        db.writableDatabase.update("memory_item", cv("pinned" to on, "updated_at" to KarenDb.now()), "id=? AND deleted=0", arrayOf(id.toString())) > 0

    /** Imports the old "yaad rakhna" facts once (idempotent by source). Returns how many were new. */
    fun importLongMemory(db: KarenDb, workspaceId: Long, facts: List<LongMemory.Fact>): Int {
        if (facts.isEmpty()) return 0
        val have = db.readableDatabase.rawQuery("SELECT source FROM memory_item WHERE workspace_id=? AND source LIKE 'import:long_memory:%'", arrayOf(workspaceId.toString()))
            .mapAll { it.getString(0) }.toHashSet()
        var n = 0
        val w = db.writableDatabase
        w.beginTransaction()
        try {
            for (f in facts) {
                val src = "import:long_memory:${f.id}"
                if (src in have || f.text.isBlank() || isSensitive(f.text)) continue
                w.insertOrThrow("memory_item", null, cv("workspace_id" to workspaceId, "kind" to "fact", "text" to f.text, "source" to src, "tokens" to Bm25.tokens(f.text).joinToString(" "),
                    "pinned" to false, "deleted" to false, "created_at" to f.time, "updated_at" to f.time))
                n++
            }
            w.setTransactionSuccessful()
        } finally { w.endTransaction() }
        if (n > 0) AuditLog.log(db, workspaceId, AuditLog.SYSTEM, "memory_import", "long_memory", AuditLog.OK, "$n facts")
        return n
    }

    fun speak(query: String, hits: List<Hit>): String =
        if (hits.isEmpty()) "\"${query.take(40)}\" ke baare mein memory mein kuch nahi mila."
        else "Memory mein ye mila: " + hits.take(3).joinToString("; ") { it.item.text.take(120) } + "."

    private fun row(c: android.database.Cursor): Item {
        val e = c.blob("embedding")?.let { b -> try { DocVec.unpack(b).firstOrNull() } catch (_: Exception) { null } }
        return Item(c.lng("id"), c.lng("workspace_id"), c.str("kind") ?: "fact", c.str("text") ?: "", c.str("source"), c.str("entity_type"), c.str("entity_id"),
            c.int("pinned") == 1, c.lng("created_at"), c.lng("updated_at"), e)
    }

    @Suppress("unused") private fun lc(s: String) = s.lowercase(Locale.ROOT)
}
