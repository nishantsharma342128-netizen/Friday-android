package com.nishant.jarvis

import android.content.Context

/**
 * v1.47 🖼️ Thumbnail Studio Pro as a v1.46 slice (appended after the v1.46 slices + Earth, so nobody's intents move):
 *  thumb_make    "is video ka thumbnail bana"        → best 3 frames → cutout → A/B/C at the asked size
 *  thumb_text    "thumbnail me text badal: 5 MIN APP" → same frames, new hook text
 *  thumb_options "teen thumbnail options do"          → A/B/C again (or for Shorts / Insta size)
 * All SAFE (only makes images on his phone; posting stays his tap).
 */
object V147Thumb : V146.Slice {
    private val F = V146T.F; private val S = V146T.S; private val H = V146T.H

    override val TOOLS: List<HfTools.T> = listOf(
        HfTools.T("thumb_make", F, "🖼️ Thumbnail banao", "Thumbnail Studio Pro: picks the 3 best frames of his video (face found, sharp, eyes open), cuts him out, adds a big 2-4 word hook (outline + keyword colour, never over his face) + stickers, renders 3 variants A/B/C in YouTube 16:9 / Shorts 9:16 / Insta 4:5, saves to gallery and opens the studio.",
            listOf(V146T.s("text", "hook text for the thumbnail (2-4 words), blank = Friday's hook / auto"), V146T.e("size", "where it goes", "youtube", "short", "insta"), V146T.s("video", "video content uri, blank = the video he just edited / newest video")),
            S, H, false, "n:thumb_make",
            V146T.k("thumbnail bana", "thumbnail banao", "video ka thumbnail", "thumbnail chahiye", "best frame", "थंबनेल"), V146T.k("is video ka thumbnail bana", "meri last video ka shorts thumbnail banao"), listOf("file", "score")),
        HfTools.T("thumb_text", F, "✏️ Thumbnail text", "Change the hook text on his last thumbnails (same frames + layout rules: big, 2-4 words, keyword colour, never on the face) and re-render A/B/C.",
            listOf(V146T.s("text", "the new text", true), V146T.e("size", "size", "youtube", "short", "insta")), S, H, false, "n:thumb_text",
            V146T.k("thumbnail me text", "thumbnail ka text", "thumbnail text badal", "text badlo thumbnail"), V146T.k("thumbnail me text badal: 5 min me app", "thumbnail ka text 'AI SE PAISA' kar do"), listOf("file")),
        HfTools.T("thumb_options", F, "🅰️ Teen thumbnail options", "Three thumbnail variants A/B/C (hero + arrow, keyword pill, code card) of his last/newest video, each with a CTR checklist score; optionally for Shorts or Insta size.",
            listOf(V146T.e("size", "size", "youtube", "short", "insta"), V146T.s("video", "video content uri, blank = last")), S, H, false, "n:thumb_options",
            V146T.k("teen thumbnail", "thumbnail options", "3 thumbnail", "thumbnail variants", "thumbnail ke options"), V146T.k("teen thumbnail options do", "shorts ke liye 3 thumbnail options do"), listOf("file")),
    )
    override val OVERRIDES: List<HfTools.T> get() = emptyList()

    // ---------------------------------------------------------------- offline routing (precise: "thumbnail" + his video / text change / options)
    private val TH = Regex("\\b(?:thumbnail|thumbnails|thumbnel|thambnail|thumbnial|thumnail|thumbnale|thumb|cover photo|थंबनेल)\\b")
    private val MAKE = Regex("\\b(?:bana|banao|bana do|bana de|banado|banade|banaiye|banaa|bnao|bna do|bna|create karo|create|make|nikalo|nikal do|nikaal|chahiye|ready karo|taiyar karo|kholo|chalu karo)\\b")
    private val MINE = Regex("\\b(?:is|iss|isi|iska|iski|ise|isse|ye|yeh|isko|mere|meri|mera|apni|apne|apna|last|latest|abhi wali|abhi wala|recent|recording|footage|gallery|best frame|frame se|video se|reel se|clip se|short se|studio|pro)\\b")
    private val OPTS = Regex("\\b(?:teen|3|three|do teen|options?|variants?|variations?|choices?|alag alag|a b c|abc|ab test|aur bhi)\\b")
    private val TEXTW = Regex("\\b(?:text|likha|likhawat|words?|hook|heading|title)\\b")
    private val CHANGE = Regex("\\b(?:badal|badlo|badal do|badal de|badlo na|change|change karo|edit|edit karo|kar do|kardo|kar de|rakho|rakh do|likho|likh do|likh de|daalo|daal do|dalo|lagao|laga do|replace)\\b")
    private val IN_IT = Regex("\\b(?:me|mein|mai|pe|par|ka|ki|ke)\\b")
    /** Asks for words/ideas (FRIDAY content), AI pictures, notes, the FRIDAY edit screen's own "thumbnail lagao/hatao". */
    private val NOT = Regex("\\b(?:idea|ideas|suggest|sujhao|tips?|kaisa hona chahiye|kaise banaye|kaise banate|ai se|ai image|image|photo bana|wallpaper|logo|poster|note|notes|yaad|reminder|download|hatao|hata do|off karo|band karo|kya hota hai|kitne ka|price)\\b")
    private val NOT_TEXT = Regex("\\b(?:idea|ideas|suggest|sujhao|tips?|kaisa|kaise|note|notes|yaad|reminder|ke liye)\\b")

    override fun route(t: String, raw: String): HfRouter.Route? {
        if (!TH.containsMatchIn(t)) return null
        val size = if (Regex("\\b(?:short|shorts|reel|reels|story|insta|instagram|youtube|yt|vertical|9:16|4:5)\\b").containsMatchIn(t)) ThumbSize.of(t).id else null
        val sz = size?.let { mapOf("size" to it) } ?: emptyMap()
        // text change on the last thumbnails: "thumbnail me text badal …", "thumbnail ka text 'X' kar do", "thumbnail pe likho X"
        if ((TEXTW.containsMatchIn(t) && CHANGE.containsMatchIn(t)) || (IN_IT.containsMatchIn(t) && Regex("\\b(?:likho|likh do|likh de)\\b").containsMatchIn(t))) {
            if (NOT_TEXT.containsMatchIn(t.substringBefore(" text"))) return null
            return V146T.r("thumb_text", sz + (HookWords.fromCommand(raw)?.let { mapOf("text" to it) } ?: emptyMap()), "v1.47 thumbnail")
        }
        if (NOT.containsMatchIn(t.replace("cover photo", "cover"))) return null
        if (OPTS.containsMatchIn(t) && (MAKE.containsMatchIn(t) || Regex("\\b(?:do|de|dikhao|dikha do|batao)\\b").containsMatchIn(t))) return V146T.r("thumb_options", sz, "v1.47 thumbnail")
        if (Regex("\\bthumbnail studio\\b").containsMatchIn(t)) return V146T.r("thumb_make", sz, "v1.47 thumbnail")
        if (MAKE.containsMatchIn(t) && (MINE.containsMatchIn(t) || Regex("\\b(?:video|reel|clip|vlog|short|shorts)\\b").containsMatchIn(t) && Regex("\\b(?:ka|ki|ke|se)\\b").containsMatchIn(t) && !Regex("\\b(?:pe|par|about|topic|ke upar)\\b").containsMatchIn(t)))
            return V146T.r("thumb_make", sz, "v1.47 thumbnail")
        // v1.62 (voice audit row 107): a bare "thumbnail banao" / "ek thumbnail bana do" = the thumbnail flow on his last video (was: an empty AI image);
        // "<topic> pe thumbnail banao" keeps the topic as the hook text
        // (a topic — "coding pe thumbnail banao" — stays the AI image with that prompt)
        if (Regex("^(?:(?:ek|mera|meri|mere liye|naya|nayi|ab)\\s+)*(?:thumbnail|thumbnails|thumbnel|thambnail|thumnail|thumb|थंबनेल)\\s+(?:bana|banao|bana do|bana de|banado|banade|bnao|bna do|chahiye|ready karo)$").matches(t.trim()))
            return V146T.r("thumb_make", sz, "v1.62 thumbnail")
        if (Regex("\\b(?:thumbnail|thumb)\\s+(?:ka|pe|par|mein|me)\\s+text\\b").containsMatchIn(t) && Regex("\\b(?:do|de|de do|batao|bata do|chahiye|suggest)\\b").containsMatchIn(t)) return V146T.r("thumb_text", sz, "v1.62 thumbnail")
        return null
    }

    override fun native(ctx: Context, name: String, a: Map<String, String>, heard: String): HfResults.R? =
        if (name in ThumbExec.IDS) ThumbExec.run(ctx, name, a, heard) else null
}
