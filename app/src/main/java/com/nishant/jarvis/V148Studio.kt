package com.nishant.jarvis

import android.content.Context
import android.content.Intent

/**
 * v1.48 slice: FRIDAY Edit Studio voice tools (both SAFE — they only open his own project on his phone):
 *  studio_open     "last edit studio mein kholo" → the last auto-edit project opens in the Edit Studio (every caption / sticker /
 *                  logo / code card / zoom / music an editable layer)
 *  studio_enhance  "video enhance kar"           → same project with ✨ Auto enhance on and the 🎨 Color panel open
 * Routing is precise ("edit studio", or studio + his video / edit words; enhance / colour / quality + video words) so "studio kholo",
 * "code studio", "friday studio", "video edit kar" (auto_edit), thumbnail, photo/AI edit and InShot keep their owners.
 */
object V148Studio : V146.Slice {
    private val F = V146T.F; private val S = V146T.S; private val SC = V146T.SC
    val IDS = setOf("studio_open", "studio_enhance")

    override val TOOLS: List<HfTools.T> = listOf(
        HfTools.T("studio_open", F, "✏️ Edit Studio kholo", "Open his last Friday auto-edit as an editable project in the Edit Studio: timeline with every caption, sticker, logo, code card, zoom beat, SFX and music as its own layer; edit, then export 1080p.",
            emptyList(), S, SC, false, "n:studio_open",
            V146T.k("edit studio", "edit studio kholo", "studio mein kholo", "studio mein edit", "manual edit", "project kholo", "एडिट स्टूडियो"),
            V146T.k("last edit studio mein kholo", "video ko studio mein edit karna hai"), listOf("project")),
        HfTools.T("studio_enhance", F, "✨ Video enhance", "Enhance his last edited video: opens it in the Edit Studio with Auto enhance (brightness, contrast, colour, sharpness, light denoise) switched on and the 🎨 Color panel open for colour grading; applied at export.",
            emptyList(), S, SC, false, "n:studio_enhance",
            V146T.k("video enhance", "enhance kar", "colour theek", "color grading", "video ki quality", "video bright"),
            V146T.k("video enhance kar", "last video ka colour theek kar"), listOf("project")),
    )
    override val OVERRIDES: List<HfTools.T> = emptyList()

    // ---------------------------------------------------------------- offline routing
    private val VIDEO = Regex("\\b(?:video|videos|vdo|vid|reel|reels|clip|short|shorts|footage|recording|edit|edited|editing|project)\\b")
    private val NOT_MINE = Regex("\\b(?:photo|photos|image|images|pic|pics|picture|selfie|thumbnail|thumb|wallpaper|logo|poster|inshot|in shot|capcut|code|coding|edith|creator|content|kaise|kya hota|kya hai|tips?|idea|ideas|note|notes|yaad|reminder|youtube pe|search|dhundo|download)\\b")
    private val OPEN = Regex("\\b(?:kholo|khol|khol do|khol de|kholna|open|open karo|chalu karo|le chalo|dikhao|edit karna hai|edit karni hai|edit karunga|edit karna|edit karo|edit kar|badlna hai|badalna hai|change karna hai|import karo|import)\\b")
    private val EDIT_STUDIO = Regex("\\b(?:edit\\s*studio|एडिट स्टूडियो)\\b")
    private val STUDIO_IN = Regex("\\bstudio (?:me|mein|mai|mei|pe|par)\\b")
    private val LASTV = Regex("\\b(?:last|pichli|pichla|pichhli|abhi wali|abhi wala|auto edit wali|auto edit wala|edit wali|edit hui|edited|meri|mera|apni|is|iss|ye|yeh|wahi|wo|woh)\\b")
    private val ENH = Regex("\\b(?:enhance|enhancer|enhancement|enhanse|inhance|color grading|colour grading|color grade|colour grade|grading|colour theek|color theek|colour thik|color thik|colour sahi|color sahi|colour accha|color accha|colour achha|color achha|quality badha|quality badhao|quality badha do|quality improve|quality acchi|quality achhi|quality better|brightness badha|bright kar|bright karo|saaf kar|clear kar|hd kar|sharp kar)\\b")
    private val ENH_WORD = Regex("\\b(?:enhance|enhancer|grading|grade|colour|color|quality|bright|brightness|saaf|clear|sharp|hd)\\b")

    /** Test switch (router before/after numbers). */
    @Volatile var enabled = true

    override fun route(t: String, raw: String): HfRouter.Route? {
        if (!enabled) return null
        if (Regex("\\bediting studio\\b").containsMatchIn(t)) return null   // v1.45 "studio" tool's own words
        if (NOT_MINE.containsMatchIn(t.replace(Regex("\\bauto edit\\b"), "autoedit"))) return null
        // "video enhance kar", "last video ka colour theek kar", "video ki quality badha do", "video ka color grading kar"
        if (ENH.containsMatchIn(t) && VIDEO.containsMatchIn(t)) return V146T.r("studio_enhance", emptyMap(), "v1.48 studio")
        if (Regex("\\b(?:video enhancer|enhancer kholo|enhance studio)\\b").containsMatchIn(t)) return V146T.r("studio_enhance", emptyMap(), "v1.48 studio")
        // "edit studio kholo", "last edit studio mein kholo", "video ko studio mein edit karna hai"
        if (EDIT_STUDIO.containsMatchIn(t) && (OPEN.containsMatchIn(t) || Regex("\\b(?:me|mein|mai)\\b").containsMatchIn(t) || t.trim().split(" ").size <= 3))
            return V146T.r(if (ENH_WORD.containsMatchIn(t) && Regex("\\b(?:enhance|grading|quality)\\b").containsMatchIn(t)) "studio_enhance" else "studio_open", emptyMap(), "v1.48 studio")
        if (STUDIO_IN.containsMatchIn(t) && OPEN.containsMatchIn(t) && (VIDEO.containsMatchIn(t) || LASTV.containsMatchIn(t))) return V146T.r("studio_open", emptyMap(), "v1.48 studio")
        if (Regex("\\b(?:manual edit|khud edit|apne haath se edit|haath se edit)\\b").containsMatchIn(t) && VIDEO.containsMatchIn(t.replace("manual edit", "").replace("khud edit", "")) ) return V146T.r("studio_open", emptyMap(), "v1.48 studio")
        return null
    }

    override fun native(ctx: Context, name: String, a: Map<String, String>, heard: String): HfResults.R? = when (name) {
        "studio_open" -> open(ctx, false)
        "studio_enhance" -> open(ctx, true)
        else -> null
    }

    private fun open(ctx: Context, enhance: Boolean): HfResults.R {
        val has = V148Project.hasProject(ctx)
        try { ctx.startActivity(V148Project.openIntent(ctx, enhance).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (_: Throwable) {}
        val tool = if (enhance) "studio_enhance" else "studio_open"
        return when {
            !has -> HandsFree.show(tool, "🎬 Abhi koi edit project nahi mila. Pehle bolo \"meri video auto edit kar\", ya Edit Studio mein 📂 dabake gallery se video chuno.", "Koi edit project nahi mila. Pehle video auto edit karo, ya studio mein gallery se video chuno.")
            enhance -> HandsFree.show(tool, "✨ Edit Studio khol diya — Auto enhance on (brightness, contrast, colour, sharpness). 🎨 Color panel mein aur badlo, phir 📤 Export.", "Studio khol diya, auto enhance on hai. Color panel mein aur badal sakte ho.", mapOf("project" to "last"))
            else -> HandsFree.show(tool, "✏️ Edit Studio khol diya — last auto edit ka pura project: captions, stickers, logo, code card, zoom, music sab alag layer. Tap karke badlo, phir 📤 Export.", "Edit studio khol diya. Har cheez tap karke badlo, phir export.", mapOf("project" to "last"))
        }
    }
}
