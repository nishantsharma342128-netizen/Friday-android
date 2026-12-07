package com.nishant.jarvis

import java.util.Locale

/** v1.13 EDITH quick starts: one tap → a ready starter (bundled in assets/edith_templates/<id>/, made by EDITH's own prompt)
 *  or, when a starter is missing, a fresh Gemini build from [prompt]. Then he customises by chat. Pure. */
object EdithTemplates {
    data class T(val id: String, val emoji: String, val name: String, val helper: String, val prompt: String, val app: Boolean = false)

    val ALL = listOf(
        T("linkinbio", "🔗", "Link-in-bio", "Channel ke saare links ek page pe",
            "Link-in-bio page for my YouTube channel \"Phone to Code\" (@phonetocode) — I teach coding using only a phone, in Hinglish. Avatar circle with initials PC, short bio, big tappable link buttons with these real links: YouTube https://youtube.com/@phonetocode , second channel Phone 2 Code https://youtube.com/@phone2codee , Instagram https://instagram.com/phonetocode , plus 'My apps' and 'Free coding notes' buttons (href \"#\" placeholders he can edit), a latest-video card linking to the channel. Dark theme with teal #0A343F / #04717F, orange #FA963D and yellow #FCC565 accents, subtle animated gradient background, copy-link toast."),
        T("portfolio", "👨‍💻", "Portfolio", "Tumhari projects + skills",
            "Personal developer portfolio for Nishant, a phone-only coder and YouTuber (Phone to Code). Hero with name and tagline 'Main phone se apps banata hoon', skills chips (HTML, CSS, JavaScript, Kotlin, Python, AI), projects grid (Friday assistant app, PromptX AI, Phone to Code channel) with tags, about section, contact form (mailto), dark/light toggle saved in localStorage, smooth scroll navbar."),
        T("landing", "🚀", "Landing page", "App / product launch page",
            "Landing page for an Android app called 'Friday' — a Hinglish AI voice assistant. Hero: one headline, one sentence, one download button. Three feature blocks (voice commands, video editor Friday, AI coder Friday), how-it-works steps, FAQ accordion, footer. Teal and warm orange, calm and clean, subtle scroll reveal."),
        T("todo", "✅", "Todo app", "Tasks, filters, save on phone", 
            "Todo app: add/edit/delete tasks, mark done, filters (All / Active / Done), priority colours, due date, task count, clear completed, everything saved in localStorage, swipe-friendly big touch targets, empty state illustration with emoji, dark mode toggle. App-like mobile layout.", app = true),
        T("calculator", "🧮", "Calculator", "Sundar calculator, history ke saath",
            "Beautiful calculator app: big buttons grid, + − × ÷ % and decimal, backspace, clear, keyboard support, calculation history panel saved in localStorage, safe evaluation (no eval), neumorphic dark design with orange operator keys.", app = true),
        T("quiz", "❓", "Quiz app", "Coding quiz with score",
            "Coding quiz app in Hinglish: 10 multiple-choice questions about HTML, CSS, JavaScript and Python basics, one question at a time with progress bar, 15 second timer per question, instant right/wrong feedback with colours, final score screen with emoji rating and 'Play again', high score saved in localStorage.", app = true),
        T("blog", "📝", "Blog", "Posts list + read page",
            "Simple blog for 'Phone to Code' with a home page listing 6 posts as cards (title, date, read time, tag) about coding on a phone, tag filter chips, search box, and a post view (same page, hash routing) with nice reading typography. Posts stored as a JS array in app.js."),
        T("game", "🎮", "Simple game", "Phone pe khelne wala game",
            "Fun mobile-friendly 'Catch the Bug' game on a canvas: bugs fall from the top, player moves a basket by touch drag or arrow keys, catch bugs to score, miss 3 and it's game over, speed increases, start screen, score + best score in localStorage, sound-free, 60fps requestAnimationFrame, retro neon style.", app = true)
    )

    fun byId(id: String) = ALL.firstOrNull { it.id == id } ?: EdithAiApps.byId(id)   // v1.22: + AI web-app starters

    /** "todo app bana do" / "portfolio banao" → the matching quick start (only for very short asks). */
    fun match(request: String): T? {
        val t = request.lowercase(Locale.ROOT)
        if (t.split(Regex("\\s+")).size > 7) return null
        EdithAiApps.match(request)?.let { return it }   // v1.22: "ai chatbot bana do", "notes summarizer"
        return when {
            Regex("link ?in ?bio|linktree|bio link").containsMatchIn(t) -> byId("linkinbio")
            Regex("portfolio").containsMatchIn(t) -> byId("portfolio")
            Regex("landing").containsMatchIn(t) -> byId("landing")
            Regex("\\btodo|to-do|to do list|task list").containsMatchIn(t) -> byId("todo")
            Regex("calculator|calci").containsMatchIn(t) -> byId("calculator")
            Regex("\\bquiz").containsMatchIn(t) -> byId("quiz")
            Regex("\\bblog").containsMatchIn(t) -> byId("blog")
            else -> null
        }
    }
}
