package com.nishant.jarvis

import android.content.Context

/** v1.47 🌏 JARVIS Earth as a v1.46 slice: 4 tools, offline intents, hands-free handlers (all logic in EarthCore/EarthTools/EarthAndroid). */
object V147Earth : V146.Slice {
    override val TOOLS: List<HfTools.T> get() = EarthTools.TOOLS
    override val OVERRIDES: List<HfTools.T> get() = emptyList()
    override fun route(t: String, raw: String): HfRouter.Route? = EarthTools.route(t)
    override fun native(ctx: Context, name: String, a: Map<String, String>, heard: String): HfResults.R? =
        if (name in EarthTools.IDS) EarthExec.run(ctx, name, a, heard) else null
}
