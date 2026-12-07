package com.nishant.jarvis

import android.content.Context

/**
 * v1.47 ✨ AI Photo Edit as a v1.46 slice (placed just BEFORE V147Thumb so "thumbnail mein face shocked bana do" is an edit, not a new thumbnail):
 *  thumb_ai_edit  "photo me expression shocked kar" · "kapde suit kar do" · "laal t-shirt pehna do" · "photo ki lighting pro kar"
 * SAFE: edits his own photo on his phone (sent only to the AI he configured / a free HF Space); nothing is posted or shared.
 */
object V147AiEdit : V146.Slice {
    override val TOOLS: List<HfTools.T> = listOf(
        HfTools.T(AiEditExec.ID, V146T.F, "✨ AI Photo Edit", "Edit his photo / thumbnail frame with AI keeping HIS face: expression (shocked, smile, serious, pointing), clothes (suit, hoodie, t-shirt colour), pro lighting or free text; Gemini (his key) → free Hugging Face Space → offline light. Result goes straight into Thumbnail Studio A/B/C with before/after.",
            listOf(V146T.s("look", "what to change, comma-separated: shocked, smile, serious, pointing, suit, hoodie, tshirt, prolight"), V146T.s("colour", "t-shirt colour (red, black, blue…)"),
                V146T.s("text", "free-text edit instruction"), V146T.s("photo", "photo content uri, blank = Thumbnail Studio's best frame / newest camera photo")),
            V146T.S, V146T.H, false, "n:${AiEditExec.ID}",
            V146T.k("photo edit", "ai photo edit", "expression badal", "expression shocked", "kapde badal", "suit pehna", "hoodie pehna", "t-shirt pehna", "photo me smile", "pro light", "चेहरा"),
            V146T.k("photo me expression shocked kar", "kapde suit kar do"), listOf("file", "via")),
    )
    override val OVERRIDES: List<HfTools.T> get() = emptyList()

    private fun w(vararg s: String) = Regex("(?:^|[^\\p{L}\\p{N}])(?:" + s.joinToString("|") + ")(?:$|[^\\p{L}\\p{N}])")
    private val PHOTO = w("photo", "photos", "foto", "pic", "picture", "image", "tasveer", "tasvir", "selfie", "thumbnail", "thumbnails", "thumbnel", "frame", "फोटो")
    private val FACE = w("expression", "expresion", "expressions", "face", "chehra", "chehre", "chehre ka", "muh", "munh", "reaction", "look", "hav bhav")
    private val CLOTH = w("kapde", "kapda", "kapdo", "kapdon", "clothes", "cloths", "dress", "outfit", "shirt", "t-shirt", "tshirt", "t shirt", "hoodie", "hoody", "hudi", "suit", "blazer", "coat")
    private val CHANGE = w("kar", "karo", "kar do", "karwa", "karwa do", "karwao", "kara do", "karao", "kardo", "kar de", "karde", "kr do", "krdo", "bana", "bana do", "bana de", "banao", "badal", "badlo", "badal do", "badal de", "change", "change karo", "edit", "edit karo",
        "pehna", "pehna do", "pehna de", "pehnao", "pahna do", "pahnao", "laga", "laga do", "lagao", "daal do", "dalo", "daalo", "rakho", "chahiye", "dikhao")
    private val LOOKW = w("shocked", "shock", "shok", "surprised", "hairan", "hairaan", "chauka", "smile", "smiling", "muskura\\w*", "hasta", "hansta", "khush", "happy", "serious", "gambhir", "angry", "gussa", "pointing", "point", "ungli", "ishara",
        "suit", "blazer", "coat", "formal", "hoodie", "hoody", "hudi", "t-shirt", "tshirt", "t shirt", "😲", "😄", "😐", "👉")
    private val LIGHTW = w("pro light", "lighting", "light", "relight", "roshni", "glow", "studio light")
    /** Shopping, camera, image generation, notes, questions, wallpaper — not an edit of his photo. */
    private val NOT = w("dhundo", "dhoondo", "search", "kharid\\w*", "khareed\\w*", "order", "price", "kitne ka", "kitne ki", "sasta", "amazon", "flipkart", "myntra", "meesho", "buy", "le lo", "lena hai", "online",
        "photo lo", "photo khicho", "photo kheecho", "selfie lo", "camera", "photo banao", "photo bana do", "image banao", "ai se", "wallpaper", "note", "notes", "yaad", "reminder", "poocho", "kya hai", "kaisa", "kaise", "kyun", "idea", "ideas", "tips",
        "torch", "flash", "flashlight", "brightness", "screen", "on karo", "off karo", "band karo", "kaun sa", "konsa", "suggest")

    override fun route(t: String, raw: String): HfRouter.Route? {
        val s = " $t "
        if (Regex("\\bai photo edit\\b|\\bphoto edit studio\\b|\\bai photo editor\\b").containsMatchIn(s)) return r(raw)
        if (NOT.containsMatchIn(s)) return null
        // v1.62 (voice audit row 129): "photo ka background hatao / badlo / blur karo"
        if (PHOTO.containsMatchIn(s) && w("background", "bg", "backdrop", "peeche ka").containsMatchIn(s) && w("hatao", "hata do", "remove", "badlo", "badal do", "blur", "white", "saaf", "change").containsMatchIn(s)) return r(raw)
        val look = LOOKW.containsMatchIn(s); val ch = CHANGE.containsMatchIn(s)
        val ok = when {
            FACE.containsMatchIn(s) && look && (ch || PHOTO.containsMatchIn(s)) -> true                     // "photo me expression shocked kar", "face smile wala kar do"
            CLOTH.containsMatchIn(s) && ch && (w("kapde", "kapda", "kapdo", "kapdon", "clothes", "dress", "outfit", "pehna", "pehna do", "pehnao", "pahna do", "pahnao").containsMatchIn(s) || PHOTO.containsMatchIn(s)) -> true   // "kapde suit kar do", "laal t-shirt pehna do"
            PHOTO.containsMatchIn(s) && look && ch -> true                                                // "photo mein smile karwa do" / "thumbnail pe shocked bana do"
            PHOTO.containsMatchIn(s) && LIGHTW.containsMatchIn(s) && ch -> true                           // "photo ki lighting pro kar do"
            else -> false
        }
        return if (ok) r(raw) else null
    }

    private fun r(raw: String): HfRouter.Route {
        val a = AiParse.ask(raw)
        val args = LinkedHashMap<String, String>()
        if (a.looks.isNotEmpty()) args["look"] = a.looks.filter { it != AiLook.FREE }.joinToString(",") { it.id }
        a.colour?.let { args["colour"] = it }
        return V146T.r(AiEditExec.ID, args, "v1.47 ai photo edit")
    }

    override fun native(ctx: Context, name: String, a: Map<String, String>, heard: String): HfResults.R? =
        if (name == AiEditExec.ID) AiEditExec.run(ctx, a, heard) else null
}
