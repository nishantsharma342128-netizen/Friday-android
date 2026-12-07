package com.nishant.jarvis

import android.content.Context

/**
 * v1.60 📅 Autopilot voice slice (FRIDAY): "is video ko kal 7 baje YouTube aur Insta pe daal do", "ye reel abhi insta pe post kar",
 * "autopilot kya schedule hai", "schedule cancel kar". Post/queue reuse the existing tools (post_schedule / post_queue); only cancel is new.
 */
object V160Slice : V146.Slice {
    const val CANCEL = "post_cancel"
    override val TOOLS: List<HfTools.T> = listOf(
        HfTools.T(CANCEL, V146T.F, "✖ Post schedule cancel", "Cancel the next scheduled YouTube/Instagram post (or the one he names); a YouTube video already uploaded stays private.",
            listOf(V146T.s("which", "which post (title words / 'sab')")), V146T.S, V146T.H, false, "n:friday_post_cancel",
            V146T.k("schedule cancel", "post cancel", "post hatao"), V146T.k("schedule cancel kar", "kal wali post cancel karo", "autopilot ki post hata do")))
    override val OVERRIDES: List<HfTools.T> = emptyList()

    @Volatile var enabled = true   // tests: router held-out/blind with and without this slice
    override fun route(t0: String, raw: String): HfRouter.Route? {
        if (!enabled) return null
        val t = V146FText.norm(t0)
        if (AutopilotVoice.isCancel(t) && !Regex("\\b(?:reminder|alarm|meeting|ride|order|price|watch|download|gaana|song|music|lock)\\b").containsMatchIn(t)) return V146T.r(CANCEL, mapOf("which" to t), "v1.60 autopilot")
        if (AutopilotVoice.isQueueAsk(t)) return V146T.r("post_queue", emptyMap(), "v1.60 autopilot")
        if (AutopilotVoice.isPost(t)) return V146T.r("post_schedule", mapOf("when" to t, "platform" to ToolRouter.platformOf(t)), "v1.60 autopilot")
        return null
    }
    override fun native(ctx: Context, name: String, a: Map<String, String>, heard: String): HfResults.R? = when (name) {
        "friday_post_cancel" -> {
            val app = ctx.applicationContext; val now = System.currentTimeMillis()
            val up = PostScheduler.store(app).upcoming()
            val pick = AutopilotCancel.pick(up, a["which"].orEmpty().ifBlank { heard })
            if (pick.isEmpty()) HandsFree.show(CANCEL, "🗓️ Koi schedule post nahi hai jo cancel karun.")
            else {
                pick.forEach { PostScheduler.cancel(app, it.id) }
                val yt = pick.any { it.ytId.isNotBlank() }
                HandsFree.show(CANCEL, "✖ Cancel: " + pick.joinToString(", ") { "${it.title.ifBlank { it.videoName }.take(40)} (${PostTime.label(it.at, now)})" } +
                    if (yt) "\nYouTube pe jo upload ho chuki thi wo private rahegi — chaho to YT Studio se delete kar do." else "")
            }
        }
        else -> null
    }
}

/** Which queued posts a cancel phrase means: "sab" = all; title words; else the next one. */
object AutopilotCancel {
    fun pick(up: List<PostItem>, phrase: String): List<PostItem> {
        if (up.isEmpty()) return emptyList()
        val t = phrase.lowercase()
        if (Regex("\\b(?:sab|saari|sare|saare|all|poori)\\b").containsMatchIn(t)) return up
        val words = t.split(Regex("[^\\p{L}0-9]+")).filter { it.length >= 4 && it !in STOP }
        up.firstOrNull { it -> val title = (it.title + " " + it.videoName).lowercase(); words.any { w -> title.contains(w) } }?.let { return listOf(it) }
        if (Regex("\\b(?:kal|tomorrow)\\b").containsMatchIn(t)) up.firstOrNull { PostTime.dayLabel(it.at, System.currentTimeMillis()).lowercase().contains("kal") }?.let { return listOf(it) }
        return listOf(up.first())
    }
    private val STOP = setOf("schedule", "scheduled", "cancel", "karo", "kardo", "post", "upload", "autopilot", "wali", "wala", "hata", "hatao", "youtube", "insta", "instagram", "video", "reel", "delete")
}
