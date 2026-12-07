package com.nishant.jarvis

import android.graphics.Canvas
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/**
 * v1.64.1 — the Smart Edit (pro) render fix.
 *
 * His v1.64 export: Gemini planned 3 B-roll, 3 3D titles, 1 code window, 3 strips, 5 emoji, the person mask ran (81 frames), and
 * the saved video had none of it ("| (quick edit)"). Root cause: [V164Smart.Place.emoji] used coerceIn(f.r + 0.09, 0.9), an empty
 * range for any face wider than ~60 % of the frame (his normal selfie framing) → IllegalArgumentException inside [V164Smart.apply]
 * → swallowed by V148Project.finish (catch → null → the v1.63 edit) → the render got the plain edit. Fixed in Place.emoji;
 * apply() now drops only a bad moment; and this file makes the same class of bug loud instead of silent.
 */
object SmartEntry {
    /** The one style word every entry point sends (Video Hub, Edit Studio, voice "video edit karo" / "smart edit karo", FRIDAY). */
    const val STYLE = "smart pro"
    const val LABEL = "🎬 Smart Edit"
    const val HELP = "Gemini poori video dekh ke khud decide karega: sahi B-roll, sir ke peeche 3D text, code, emoji, strips. 10–25 min, pro quality"
    /** Smart Edit = his Creator Reel look (captions, cuts, audio master) + the director's layers; a fresh plan per video. */
    fun options(base: ProOptions): ProOptions = ViralPreset.options(base, ViralPreset.Id.CREATOR_REEL)
        .copy(hookText = base.hookText, thumbUri = base.thumbUri, trimStartMs = base.trimStartMs, trimEndMs = base.trimEndMs, forceKeep = base.forceKeep, forceCut = base.forceCut,
            smartPro = true, smartPlan = null)
}

object SmartGuard {
    /**
     * null = OK to render. Otherwise the reason the export must stop: Smart Edit was asked, the director's plan exists, and the
     * project handed to the renderer has no smart layers (never ship that silently as a plain edit again).
     */
    fun check(o: ProOptions, e: ProEdl): String? {
        if (!o.smartPro) return null
        if (o.smartPlan.isNullOrBlank()) return null          // Gemini failed → backup planner, said clearly in the log (not a silent drop)
        val s = e.smart ?: return "Smart Edit ke layers video tak nahi pahunche (${e.smartError ?: "smart edit khali"})"
        if (s.titles.isEmpty() && s.codes.isEmpty() && s.strips.isEmpty() && s.emojis.isEmpty() && e.broll.none { it.query.startsWith(V164Smart.PREFIX) })
            return "Smart Edit ka plan tha par ek bhi layer nahi bachi"
        return null
    }

    /** The export-log line: what was planned, what the renderer got, and why not when it did not. */
    fun planLine(o: ProOptions, e: ProEdl, note: String): String {
        val sb = StringBuilder("Smart Edit (pro): ").append(note.ifBlank { "plan ready" })
        val s = e.smart
        when {
            s != null -> sb.append(" | renderer ko diya: 3D ${s.titles.size}, code ${s.codes.size}, strips ${s.strips.size}, emoji ${s.emojis.size}, B-roll ${e.broll.count { it.query.startsWith(V164Smart.PREFIX) }}")
                .append(if (s.skipped.isNotEmpty()) " (chhoda: " + s.skipped.take(3).joinToString(", ") + ")" else "")
            o.smartPlan.isNullOrBlank() -> sb.append(" | Gemini plan nahi mila → backup planner (v1.63) se edit")
            else -> sb.append(" | ❌ FAIL: ").append(check(o, e) ?: "smart layers missing")
        }
        return sb.toString()
    }
}

/** Counts what the painter ACTUALLY drew into the frames (per layer, distinct items), reset per export. */
object SmartStats {
    const val TITLE = 0; const val CODE = 1; const val STRIP = 2; const val EMOJI = 3
    private val drawn = Array(4) { ConcurrentHashMap.newKeySet<Int>() }
    private val errors = AtomicInteger(0)
    @Volatile var lastError: String = ""
    fun reset() { drawn.forEach { it.clear() }; errors.set(0); lastError = "" }
    inline fun paint(c: Canvas, kind: Int, idx: Int, draw: () -> Unit) {
        val sc = c.saveCount
        try { draw(); mark(kind, idx) } catch (x: Exception) { try { c.restoreToCount(sc) } catch (_: Exception) {}; fail(x) }
    }
    fun mark(kind: Int, idx: Int) { drawn[kind].add(idx) }
    fun fail(x: Exception) { errors.incrementAndGet(); lastError = x.javaClass.simpleName }
    fun count(kind: Int) = drawn[kind].size
    fun errorCount() = errors.get()
    /** "painted: 3D 4/4, code 1/1, strips 3/3, emoji 5/5" (+ errors) — null when the edit had no smart layers. */
    fun line(e: ProEdl): String? {
        val s = e.smart ?: return null
        val err = errorCount()
        return "smart painted: 3D ${count(TITLE)}/${s.titles.size}, code ${count(CODE)}/${s.codes.size}, strips ${count(STRIP)}/${s.strips.size}, emoji ${count(EMOJI)}/${s.emojis.size}" +
            (if (err > 0) ", paint errors $err ($lastError)" else "")
    }
}
