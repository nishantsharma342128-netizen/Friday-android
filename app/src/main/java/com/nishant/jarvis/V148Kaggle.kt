package com.nishant.jarvis

import android.content.Context

/**
 * v1.48 ☁️ Kaggle as a v1.46 slice, placed just BEFORE V147AiEdit (only phrases that say "kaggle" are taken):
 *  thumb_ai_edit + provider=kaggle   "kaggle se edit kar" · "kaggle pe photo shocked kar do"
 *  kaggle_status                     "kaggle chalu hai kya" · "kaggle notebook ka status batao" · "kaggle kholo"
 * SAFE: reads his own notebook's public status; opening Kaggle is just a browser link.
 */
object V148Kaggle : V146.Slice {
    const val STATUS = "kaggle_status"
    override val TOOLS: List<HfTools.T> = listOf(
        HfTools.T(STATUS, V146T.F, "☁️ Kaggle GPU status", "Is his free Kaggle GPU notebook (AI Photo Edit, FLUX Kontext) running right now? Reads the link it publishes; action=open opens his Kaggle notebooks in the browser. To edit a photo on Kaggle use thumb_ai_edit with provider=kaggle.",
            listOf(V146T.e("action", "status (default) or open", "status", "open")),
            V146T.S, V146T.H, false, "n:$STATUS",
            V146T.k("kaggle", "kaggle chalu", "kaggle status", "kaggle gpu", "kaggle notebook", "kaggle kholo", "kaggle link"),
            V146T.k("kaggle chalu hai kya", "kaggle notebook ka status batao"), listOf("live", "url")),
    )
    override val OVERRIDES: List<HfTools.T> get() = emptyList()

    private fun w(vararg s: String) = Regex("(?:^|[^\\p{L}\\p{N}])(?:" + s.joinToString("|") + ")(?:$|[^\\p{L}\\p{N}])")
    private val KAGGLE = w("kaggle", "kagel", "kaagle", "kegal", "kaggel", "kagle", "कैगल", "केगल")
    private val QUESTION = w("kya hai", "kya hota", "kaise", "kyun", "kyu", "kitna", "kitne", "kab", "batao kaise", "sikhao", "samjhao", "what is", "how")
    private val EDIT = w("edit", "edit kar", "edit karo", "photo", "foto", "pic", "image", "thumbnail", "expression", "face", "chehra", "kapde", "suit", "hoodie", "t-shirt", "tshirt", "t shirt",
        "shocked", "shock", "smile", "serious", "pointing", "light", "lighting", "pro light")
    private val OPEN = w("kholo", "khol do", "khol", "open", "open karo", "chalao", "chala do", "start", "start karo", "on karo", "shuru")
    private val STATUSW = w("chalu", "chal raha", "chal rha", "status", "live", "on hai", "band hai", "link", "ready", "zinda", "kitna time", "kitne edit")

    override fun route(t: String, raw: String): HfRouter.Route? {
        val s = " $t "
        if (!KAGGLE.containsMatchIn(s)) return null
        if (QUESTION.containsMatchIn(s) && !STATUSW.containsMatchIn(s)) return null          // "kaggle kya hai" → let the AI answer
        if (EDIT.containsMatchIn(s) && !STATUSW.containsMatchIn(s)) {
            val a = AiParse.ask(raw)
            val args = LinkedHashMap<String, String>()
            if (a.looks.isNotEmpty()) args["look"] = a.looks.filter { it != AiLook.FREE }.joinToString(",") { it.id }
            a.colour?.let { args["colour"] = it }
            args["provider"] = "kaggle"
            return V146T.r(AiEditExec.ID, args, "v1.48 kaggle edit")
        }
        if (OPEN.containsMatchIn(s) && !STATUSW.containsMatchIn(s)) return V146T.r(STATUS, mapOf("action" to "open"), "v1.48 kaggle")
        if (STATUSW.containsMatchIn(s) || s.trim().split(Regex("\\s+")).size <= 3) return V146T.r(STATUS, emptyMap(), "v1.48 kaggle")
        return null
    }

    override fun native(ctx: Context, name: String, a: Map<String, String>, heard: String): HfResults.R? {
        if (name != STATUS) return null
        if (a["action"] == "open") { KaggleEdit.openNotebooks(ctx); return HandsFree.show(STATUS, "☁️ Kaggle khol diya. " + KaggleSay.HOW, "Kaggle khol diya. Notebook mein Save and Run All dabao.") }
        val first = HandsFree.show(STATUS, KaggleSay.CHECKING, "Kaggle check kar rahi hoon.")
        var done: HfResults.R? = null
        val work = {
            val code = KaggleEdit.code(ctx)
            val k = KaggleNet.live(code, fresh = true)
            val now = System.currentTimeMillis() / 1000
            done = if (k != null) HandsFree.show(STATUS, KaggleSay.live(k, now), "Kaggle GPU chalu hai, edit bolo.", mapOf("live" to "true", "url" to k.url))
                   else HandsFree.show(STATUS, KaggleSay.off(KaggleNet.latest(code)), "Kaggle notebook band hai. Kaggle pe Save and Run All dabao.", mapOf("live" to "false"))
        }
        if (AiEdit.syncForTests || HandsFree.syncForTests) work() else Thread { try { work() } catch (_: Throwable) {} }.start()
        return done ?: first
    }
}
