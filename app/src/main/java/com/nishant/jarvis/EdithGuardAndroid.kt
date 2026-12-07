package com.nishant.jarvis

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.widget.Toast

/** v1.59: the dealt EDITH design direction — last 6 used kept in prefs, so consecutive builds don't look alike. */
object EdithDeal {
    private fun sp(ctx: Context) = ctx.applicationContext.getSharedPreferences("edith_guard", Context.MODE_PRIVATE)
    fun recent(ctx: Context): List<String> = DesignDeal.decode(sp(ctx).getString("dealt", ""))
    fun next(ctx: Context, request: String): DesignDeal.Direction {
        val d = DesignDeal.deal(recent(ctx), request)
        sp(ctx).edit().putString("dealt", DesignDeal.encode(DesignDeal.remember(recent(ctx), d.id))).apply()
        return d
    }
    /** Android kit for a new app build when he never picked a palette/style himself (his pick always wins). */
    fun kitForNewBuild(ctx: Context): DesignKit.Choice {
        val forge = ctx.applicationContext.getSharedPreferences("jarvis_v140", Context.MODE_PRIVATE)
        if (forge.contains("kit_palette") || forge.contains("kit_style")) return ForgeStore.kitChoice(ctx)
        val rec = DesignDeal.decode(sp(ctx).getString("dealt_kit", ""))
        val (p, s) = DesignDeal.dealKit(rec)
        sp(ctx).edit().putString("dealt_kit", DesignDeal.encode(DesignDeal.remember(rec, "$p/$s"))).apply()
        return DesignKit.choice(p, s).also { DesignKit.current = it }
    }
}

/**
 * v1.59 "Hacker check" before every publish (EDITH website, Code Studio web project, voice "publish kar"): deterministic fixes
 * (CSP, noopener, https, keys removed, debug files dropped) → if something still needs judgement and an AI brain is set,
 * ONE repair → publish. If it still can't be fixed: one Hinglish line, nothing uploaded. Keys never leave the phone.
 */
object PublishGuard {
    private val main = Handler(Looper.getMainLooper())

    fun run(ctx: Context, name: String, files: Map<String, String>, ref: String, publish: (Map<String, String>) -> Unit) {
        val app = ctx.applicationContext
        val own = try { EdithAiApps.ownKey() } catch (_: Throwable) { "" }
        val (f0, r0) = EdithGuard.pass(files, "", own)
        if (r0.securityOk) { saveBack(app, ref, files, f0); toast(app, "🛡 Hacker check ✓" + if (r0.fixed.isNotEmpty()) " (${r0.fixed.take(3).joinToString(", ")})" else ""); publish(f0); return }
        val canAi = try { ForgeEngine.hasKey() } catch (_: Throwable) { false }
        if (!canAi) { say(app, EdithGuard.blockedLine(r0) ?: "Publish roka."); return }
        toast(app, "🛡 Hacker check: kuch kamzori mili, Friday theek kar raha hai…")
        Thread {
            val res = try {
                EdithGuard.pass(f0, "", own) { issues, cur ->
                    val proj = Edith.Project("guard", name, files = cur)
                    val a = AiBrainRuntime.call(app, FreeAi.Role.FIX, Edith.SYSTEM, Edith.editPrompt(proj, EdithGuard.repairInstruction(issues)), 12000, { Edith.parse(it).hasWork })
                    val p = Edith.parse(a.text)
                    if (p.hasWork) Edith.apply(cur, p).files else null
                }
            } catch (_: Throwable) { f0 to r0 }
            main.post {
                val (f1, r1) = res
                if (r1.securityOk) { saveBack(app, ref, files, f1); toast(app, "🛡 Hacker check ✓ (Friday ne theek kiya)"); publish(f1) }
                else say(app, EdithGuard.blockedLine(r1) ?: "Publish roka.")
            }
        }.start()
    }

    /** The fixed files go back into the EDITH project as a new version (so preview = what went live). */
    private fun saveBack(ctx: Context, ref: String, before: Map<String, String>, after: Map<String, String>) {
        if (before == after || !ref.startsWith("edith:")) return
        try {
            val p = EdithStore.load(ctx, ref.removePrefix("edith:")) ?: return
            EdithStore.save(ctx, Edith.commit(p, after, "🛡 Hacker check fix", System.currentTimeMillis()))
        } catch (_: Throwable) {}
    }
    private fun toast(ctx: Context, s: String) = main.post { try { Toast.makeText(ctx, s, Toast.LENGTH_LONG).show() } catch (_: Throwable) {} }
    private fun say(ctx: Context, s: String) { toast(ctx, s); try { Assistant.say(s) } catch (_: Throwable) {} }
}
