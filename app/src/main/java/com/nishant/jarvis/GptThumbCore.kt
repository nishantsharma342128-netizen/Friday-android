package com.nishant.jarvis

/**
 * v1.48.1 ✨ "ChatGPT se banwao" — pure half (no Android): the chips, his own two-step prompt filled from the sheet,
 * the English scene prompt for the Kaggle backup, and the headline guard that keeps transcript/OCR garbage off thumbnails.
 * Template = Nishant's own ChatGPT prompt (Nov 1, 7:08 AM), his wording kept; only the [ ] slots are filled.
 */
enum class GContent(val label: String, val text: String) {
    EDU("Educational", "Educational / information"), TIPS("Tips", "Tips / tricks"), STORY("Story", "Story / personal experience"), MOTIVATION("Motivation", "Motivation");
}

enum class GEmotion(val label: String, val expression: String, val kaggle: String) {
    CURIOSITY("Curiosity", "Thinking", "thoughtful thinking expression, hand on chin, looking slightly up"),
    SHOCK("Shock", "Shocked", "shocked surprised expression, mouth open, eyebrows raised"),
    EXCITEMENT("Excitement", "Excited happy", "excited big smile, energetic"),
    URGENCY("Urgency", "Serious focused", "serious focused intense expression");
}

enum class GStyle(val label: String, val kaggle: String) {
    MINIMAL("Minimal", "clean minimal look, soft even light, uncluttered background"),
    PROFESSIONAL("Professional", "professional studio lighting, crisp and polished"),
    VIRAL("Viral", "bold vibrant colours, high contrast, punchy YouTube style"),
    CINEMATIC("Cinematic", "cinematic moody lighting, teal and orange grade, shallow depth of field");
}

enum class GFormat(val label: String, val ratio: String, val thing: String, val w: Int, val h: Int) {
    REEL("Reel cover 9:16", "9:16", "Instagram Reel cover", 1080, 1920),
    YOUTUBE("YouTube thumbnail 16:9", "16:9", "YouTube thumbnail", 1280, 720);
}

data class GptThumbReq(
    val title: String,
    val audience: String = GptPrompt.DEFAULT_AUDIENCE,
    val content: GContent = GContent.EDU,
    val emotions: Set<GEmotion> = setOf(GEmotion.CURIOSITY),
    val style: GStyle = GStyle.PROFESSIONAL,
    val format: GFormat = GFormat.REEL,
    val face: Boolean = true,
)

object GptPrompt {
    const val DEFAULT_AUDIENCE = "coding developers / beginners learning coding on phone"
    const val CHATGPT_PKG = "com.openai.chatgpt"
    const val TOAST = "Prompt copy ho gaya — ChatGPT mein paste karke Send"

    /** Emotions in the order of the chips (never empty: Curiosity when he un-ticks everything). */
    fun emotions(r: GptThumbReq): List<GEmotion> = GEmotion.values().filter { it in r.emotions }.ifEmpty { listOf(GEmotion.CURIOSITY) }
    fun expression(r: GptThumbReq): String = emotions(r).joinToString(" + ") { it.expression }

    /** His prompt, filled. Face lines only when [GptThumbReq.face]; 16:9 says YouTube thumbnail everywhere instead of Reel cover. */
    fun build(r: GptThumbReq): String {
        val f = r.format
        val title = r.title.trim().replace(Regex("\\s+"), " ").ifBlank { "my coding video" }
        val sb = StringBuilder()
        sb.append("Create a high-converting ${f.thing} for the following topic.\n\n")
        sb.append("Title -: $title ( rewrite in a engaging way. With Audience attention-grabbing title)\n\n")
        sb.append("Target Audience: ${r.audience.trim().ifBlank { DEFAULT_AUDIENCE }}\n\n")
        sb.append("Content Type: ${r.content.text}\n\n")
        sb.append("Emotion: ${emotions(r).joinToString(" / ") { it.label }}\n\n")
        sb.append("Style: ${r.style.label}\n\n")
        sb.append("Include Human Face: ${if (r.face) "yes" else "no"}\n\n")
        sb.append("Analyze the information and generate the best ${f.thing} concept. Create one powerful headline maximum 5 words and one detailed AI image generation prompt optimized for a ${f.ratio} ${f.thing} The design should be mobile-friendly, attention-grabbing, high CTR, visually clean, professional, and include clear space for the headline text.\n\n")
        sb.append("Then directly generate the final ${f.ratio} ${f.thing} image yourself (not only the concept). Put the headline on the image in big bold text, spelled exactly as you wrote it, every letter correct, no extra words.")
        if (r.face) {
            sb.append("\n\nAlso make this photo clear and matching with the thumbnail\n\n")
            sb.append("Use this photo for thumbnail. Change the pose according to the topic.\n")
            sb.append("Make it again with this photo and change the clothes and edit the photo face will same just enhance photo. Use expression accordingly. ${expression(r)} expression")
        } else {
            sb.append("\n\nNo human face on the ${f.thing}; use objects, phone, code and icons instead.")
        }
        return sb.toString()
    }

    /** Kaggle backup: an English edit prompt for his photo. NO text in the image — JARVIS writes the headline itself. */
    fun kaggle(r: GptThumbReq): String {
        val emo = emotions(r)
        val clothes = when (r.style) { GStyle.PROFESSIONAL -> "smart navy blazer over a plain t-shirt"; GStyle.CINEMATIC -> "black hoodie"; GStyle.MINIMAL -> "plain white t-shirt"; GStyle.VIRAL -> "bright orange hoodie" }
        val pose = if (r.format == GFormat.REEL) "upper body portrait, sitting at a desk, holding a smartphone that shows colourful code" else "upper body on the right side of the frame, holding a smartphone that shows colourful code"
        val space = if (r.format == GFormat.REEL) "empty space in the top third for a headline" else "empty space on the left half for a headline"
        return "Keep the same person and exactly the same face. ${emo.first().kaggle}, $pose, wearing a $clothes, " +
            "in a cozy modern room with a bookshelf, a laptop and warm lights, ${r.style.kaggle}, $space, " +
            "sharp, enhanced, photorealistic, high detail. No text, no letters, no words, no watermark, no logo."
    }

    /** JARVIS's own headline for the Kaggle path (ChatGPT is not there to rewrite): his title, cleaned, ≤5 words, CAPS. */
    fun localHeadline(title: String): List<String> {
        val clean = HeadlineGuard.clean(title) ?: return emptyList()
        var ws = clean.split(' ')
        // too long: drop a leading "how to / kaise / what is" and articles (never words from the middle of a phrase), then cut
        if (ws.size > 5) ws = clean.replace(Regex("(?i)^(?:how to|how do i|how|what is|what are|why|kaise|kya)\\s+"), "").split(' ')
        if (ws.size > 5) ws = ws.filter { it.lowercase() !in SOFT }.ifEmpty { ws }
        return ws.take(5).map { it.uppercase() }
    }
    private val SOFT = setOf("a", "an", "the", "my", "your")

    /** ✅ points typed "a, b, c" → up to 3 short lines. */
    fun points(raw: String?): List<String> = (raw ?: "").split(',', '\n', '•').map { it.trim().trimStart('✅', '-', '*', ' ') }.filter { it.isNotBlank() }.take(3).map { it.take(28) }
}

/**
 * Thumbnail headline guard. A headline may come ONLY from the video title or words he typed. Auto text (the edit's hook,
 * the transcript, OCR) is used only when it really is the title's words; otherwise null → the app asks him for 2-5 words.
 */
object HeadlineGuard {
    /** Trimmed, sane words or null (empty / symbols / too long a sentence). Keeps letters, digits, ₹ % ! ? + #. */
    fun clean(raw: String?): String? {
        val ws = (raw ?: "").replace(Regex("[\"“”'‘’]"), " ").split(Regex("\\s+"))
            .map { it.replace(Regex("[^\\p{L}\\p{N}\\p{M}₹%!?+#.]"), "").trim('.') }.filter { it.isNotBlank() }
        if (ws.isEmpty() || ws.size > 14) return null
        if (ws.none { w -> w.count { it.isLetterOrDigit() } >= 2 }) return null
        return ws.joinToString(" ")
    }

    private fun norm(w: String) = w.lowercase().filter { it.isLetterOrDigit() }
    private val FILL = setOf("a", "an", "the", "to", "of", "in", "on", "and", "is", "ka", "ki", "ke", "se", "me", "ko", "hai", "ye")

    /** True when [cand] is made of the title's words (≥ 2/3 of its content words appear in the title, fuzzy by prefix). */
    fun matchesTitle(cand: String?, title: String?): Boolean {
        val c = clean(cand) ?: return false
        val t = clean(title)?.split(' ')?.map(::norm)?.filter { it.isNotEmpty() } ?: return false
        val cw = c.split(' ').map(::norm).filter { it.isNotEmpty() && it !in FILL }
        if (cw.isEmpty()) return false
        val hit = cw.count { w -> t.any { tw -> tw == w || (w.length >= 4 && tw.length >= 4 && (tw.startsWith(w.take(4)) || w.startsWith(tw.take(4)))) } }
        return hit * 3 >= cw.size * 2
    }

    /**
     * The words to put on the thumbnail: typed text first, then the title, then an auto candidate only if it matches the
     * title. null = nothing clean → ask him to type 2-5 words.
     */
    fun pick(typed: String?, title: String?, auto: List<String?> = emptyList()): String? {
        clean(typed)?.let { return it }
        val t = clean(title) ?: return null          // no title: auto text is never trusted on its own
        auto.firstOrNull { matchesTitle(it, t) }?.let { return clean(it) }
        return t
    }

    /** Auto candidate allowed? (kept for the old paths that only have a hook + maybe a title) */
    fun autoOk(cand: String?, title: String?) = matchesTitle(cand, title)
}
