package com.nishant.jarvis

/**
 * v1.71: the legacy Cricbuzz HTML scraping (index page → match pages → <title> parsing) is REMOVED. Only the cricket intent check and the
 * text helper stay, and both go through Karen's API chain: CricketData.org (his key) → Cricinfo RSS → honest message
 * ([com.nishant.jarvis.os.KarenApis.cricket]). The object keeps its old name so existing callers (remote chat, MCU) need no change.
 */
object CricbuzzLive {
    /** Live score text, or null when no source had it. [get] null = Karen's own HTTP + 60-second cache. */
    fun liveText(q: String, get: ((String) -> String)? = null): String? = CricketLive.fetch(q, get).let { if (it.ok) it.text else null }
    fun query(q: String): Boolean = ToolRouter.isCricket(q)   // v1.28: cricket context required ("credit score" is not cricket)
}
