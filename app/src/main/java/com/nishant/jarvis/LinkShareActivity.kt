package com.nishant.jarvis

import android.app.Activity
import android.content.Intent
import android.os.Bundle

/** v1.28: Share → "JARVIS: link samjho" on any YouTube / Instagram / article link. Opens JARVIS and runs the link tool (summary by default). */
class LinkShareActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val shared = IntentGuard.text(intent) ?: ""   // v1.68: validated (non-blank, capped)
        val url = ToolRouter.urlIn(shared)
        // v1.47: a Google Maps / geo link shared to "link samjho" opens in JARVIS Earth (a map link has nothing to summarise).
        if (EarthLink.isMapLink(url ?: shared.takeIf { it.startsWith("geo:", true) }) && !Regex("(?i)\\b(?:summary|points|script|caption)\\b").containsMatchIn(shared)) {
            try { startActivity(Intent(this, EarthActivity::class.java).setAction(Intent.ACTION_SEND).putExtra(Intent.EXTRA_TEXT, shared).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (_: Exception) {}
            finish(); return
        }
        // v1.49: a GitHub repo link opens EDITH Repo AI (what it is, kaam ka ya hype, safety, how to run)
        if (RepoLink.isRepoLink(shared) && !Regex("(?i)\\b(?:summary|points|script|caption)\\b").containsMatchIn(shared)) {
            ToolExec.lastUrl = url ?: RepoLink.parse(shared)?.url; ToolExec.lastUrlAt = System.currentTimeMillis()
            RepoAiActivity.open(this, shared); finish(); return
        }
        try { startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)) } catch (_: Exception) {}
        if (url != null) {
            ToolExec.lastUrl = url; ToolExec.lastUrlAt = System.currentTimeMillis()
            val words = shared.replace(url, " ").trim()
            val ask = if (Regex("(?i)\\b(?:summary|points|script|reference|caption|edit|samjha|bata|likh)\\b").containsMatchIn(words)) shared else "$url iska summary bata"
            Assistant.main.postDelayed({ Assistant.handleText(ask, fromVoice = false) }, 600)
        }
        finish()
    }
}
