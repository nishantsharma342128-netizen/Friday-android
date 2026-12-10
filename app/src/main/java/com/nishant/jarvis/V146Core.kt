package com.nishant.jarvis

import android.content.Context

/**
 * v1.46 "Har feature advance": every per-feature upgrade plugs into the v1.45 registry through here.
 *  - TOOLS      → new registry tools (HfTools.ALL = base + these)
 *  - OVERRIDES  → replace an existing v1.45 tool by id (same id, upgraded exec/params)
 *  - route()    → offline intents, checked first inside HfRouter.native (after default-assistant)
 *  - native()   → executes "n:<name>" for the new tools (HandsFree.native falls through to here)
 * One slice per persona so parallel work never touches the same file.
 */
object V146 {
    interface Slice {
        val TOOLS: List<HfTools.T>
        val OVERRIDES: List<HfTools.T>
        fun route(t: String, raw: String): HfRouter.Route?
        fun native(ctx: Context, name: String, a: Map<String, String>, heard: String): HfResults.R?
    }
    val SLICES: List<Slice> get() = listOf(com.nishant.jarvis.os.KarenApiTools, com.nishant.jarvis.os.KarenOsTools, V162Plain, V160Slice, V170AutoManage, V149Repo, V1481Gpt, V148AutoEdit, V148Studio, V146J1, V146J2, V146F, V146E, V147Earth, V148Kaggle, V147AiEdit, V147Thumb)   // v1.48: inshot_open + studio_open first (J1 files took "last video … khol" / "pichli video studio mein kholo"); Kaggle before AiEdit; v1.70 Karen OS tools first (anchored phrases only); v1.71 Karen free-API tools (news_daily, movie_info) before them

    fun merge(base: List<HfTools.T>): List<HfTools.T> {
        val ov = SLICES.flatMap { it.OVERRIDES }.associateBy { it.id }
        val baseIds = base.map { it.id }.toSet()
        return base.map { ov[it.id] ?: it } + SLICES.flatMap { it.TOOLS }.filter { it.id !in baseIds }
    }
    /** "n:" names the v1.46 slices execute. */
    val NATIVES: Set<String> get() = SLICES.flatMap { it.TOOLS + it.OVERRIDES }.map { it.exec }.filter { it.startsWith("n:") }.map { it.substringAfter(':') }.toSet()

    fun route(t: String, raw: String): HfRouter.Route? {
        for (s in SLICES) try { s.route(t, raw)?.let { return it } } catch (_: Throwable) {}
        return null
    }
    fun native(ctx: Context, name: String, a: Map<String, String>, heard: String): HfResults.R? {
        for (s in SLICES) { val r = try { s.native(ctx, name, a, heard) } catch (e: Throwable) { HandsFree.show(name, "❌ $name: " + (e.message ?: e.javaClass.simpleName).take(120)) }; if (r != null) return r }
        return null
    }
}

/** Short builders for registry rows (same shapes as HfTools' private helpers). */
object V146T {
    val J = Persona.JARVIS; val F = Persona.FRIDAY; val E = Persona.EDITH
    val S = HfTools.Risk.SAFE; val C = HfTools.Risk.CONFIRM; val N = HfTools.Risk.NEVER_AUTO
    val H = HfTools.Mode.HEADLESS; val O = HfTools.Mode.OVERLAY; val SC = HfTools.Mode.NEEDS_SCREEN; val X = HfTools.Mode.EXTERNAL_APP
    fun s(n: String, d: String, req: Boolean = false) = HfTools.P(n, "string", d, req)
    fun i(n: String, d: String, req: Boolean = false) = HfTools.P(n, "integer", d, req)
    fun b(n: String, d: String) = HfTools.P(n, "boolean", d)
    fun e(n: String, d: String, vararg v: String) = HfTools.P(n, "enum", d, false, v.toList())
    fun k(vararg w: String) = w.toList()
    fun r(tool: String, args: Map<String, String> = emptyMap(), via: String = "v1.46") = HfRouter.Route(tool, args, via)
}
