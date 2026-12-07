package com.nishant.jarvis

import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

/**
 * v1.28 tool-calling layer. Every app feature is a [ToolBook.Tool] (id, owner persona, Hinglish description, params). Chat/voice text is
 * routed in this order (the real order in Assistant.handleText, mirrored by [ChatRoute] for the Capability test):
 *   1. [ToolRouter.early] — deterministic intents the old chain missed or sent to the wrong AI (live score, news, links, FRIDAY scheduler…),
 *      checked on the text with any leading "JARVIS/FRIDAY/EDITH," stripped, so EDITH can answer a score and FRIDAY can read the news;
 *   2. the existing v1.24 home registry + v1.14 router + command parser (all the old commands keep working);
 *   3. anything still left for plain chat goes to Gemini WITH the tool list as function declarations (his own key) — if Gemini answers with
 *      a functionCall, the tool runs instead of a made-up answer ([ToolRouter.fromGemini]).
 * Pure: unit-tested in V128ToolTest.
 */
object ToolBook {
    data class Param(val name: String, val desc: String)
    data class Tool(val id: String, val persona: String, val title: String, val desc: String, val params: List<Param> = emptyList(),
                    /** A phrase the existing command chain already executes (old features run exactly as before). */
                    val phrase: String? = null)

    private val Q = Param("query", "what he asked, in his words")
    val ALL: List<Tool> = listOf(
        // live info (any persona)
        Tool("cricket_score", Persona.JARVIS, "🏏 Live cricket score", "Live cricket score / match status from Cricbuzz/Cricinfo. Use for any score, match, IPL, T20, ODI, Test, team-vs-team question.", listOf(Param("teams", "team names if he said any, e.g. India, NZ"), Q)),
        Tool("news", Persona.JARVIS, "📰 News", "Today's news headlines, optionally on a topic (sports, tech, business, a city, a person).", listOf(Param("topic", "topic, blank for top headlines"))),
        Tool("weather", Persona.JARVIS, "🌦️ Mausam", "Weather now / today for a city.", listOf(Param("city", "city, blank = his location")), "aaj ka mausam batao"),
        Tool("rates", Persona.JARVIS, "💰 Rates", "Live gold, silver, petrol, diesel, dollar/currency, crypto rates.", listOf(Q), "aaj ke rates batao"),
        Tool("radar", Persona.JARVIS, "🌍 Orbital Radar", "3D globe: ISS live + next pass over him, earthquakes, weather, live flights, official live cams; layer on/off; 'ye kya hai'.", listOf(Q), "radar khol"),
        Tool("trip", Persona.JARVIS, "🧳 Trip planner", "Plan a trip (place, days, budget).", listOf(Q)),
        // phone
        Tool("phone_command", Persona.JARVIS, "📱 Phone control", "Phone actions: call, WhatsApp message, torch, volume, brightness, alarm, timer, open an app, screenshot, wifi/bluetooth panels.", listOf(Q)),
        Tool("music", Persona.JARVIS, "🎵 Friday Music", "Play a song/artist, next/pause, favourites.", listOf(Q)),
        Tool("lost_phone", Persona.JARVIS, "📍 Phone kho gaya mode", "Lost-phone mode (ring loud, location by SMS).", phrase = "lost mode khol"),
        Tool("remote", Persona.JARVIS, "📡 Remote Friday", "Control this phone from another phone by SMS/WhatsApp.", phrase = "remote jarvis khol"),
        Tool("self_check", Persona.JARVIS, "🩺 Self-check", "Check that every feature works (net, keys, permissions, capability test).", phrase = "self check karo"),
        Tool("wake_test", Persona.JARVIS, "🎙️ Wake test", "Wake word test screen: live mic level, every wake with its score and reason, sensitivity."),
        Tool("open_screen", Persona.JARVIS, "🧭 Screen kholo", "Open any Friday screen/setting by name.", listOf(Param("name", "screen name"))),
        // FRIDAY
        Tool("auto_edit", Persona.FRIDAY, "✂️ Auto edit", "Edit one video automatically (jump cuts, captions, zooms, music).", phrase = "friday video edit kar"),
        Tool("edit_anything", Persona.FRIDAY, "🎞️ Edit Anything", "Edit up to 10 videos/photos together into one reel.", phrase = "edit anything khol"),
        Tool("video_pack", Persona.FRIDAY, "🧾 Title / caption / hashtags", "YouTube/Instagram title, description, hashtags, hook, script for a topic.", listOf(Param("topic", "video topic"))),
        Tool("comment_reply", Persona.FRIDAY, "💬 Comment reply", "Write replies to comments on his videos.", phrase = "comment reply khol"),
        Tool("content_calendar", Persona.FRIDAY, "📅 Content calendar", "Weekly posting plan.", phrase = "content calendar khol"),
        Tool("post_schedule", Persona.FRIDAY, "📤 Post schedule", "Schedule a video to post on YouTube Shorts / Instagram Reels at a date+time.", listOf(Param("when", "date/time in his words"), Param("platform", "youtube, instagram or both"))),
        Tool("post_queue", Persona.FRIDAY, "🗓️ Post queue", "Show today's / upcoming scheduled posts and the posted/failed log."),
        Tool("autopilot", Persona.FRIDAY, "🤖 FRIDAY Auto-Pilot", "Every day take the next video from his public Google Drive folder, edit it and post it.", listOf(Param("url", "Drive folder link"), Param("when", "daily time"))),
        // links (any persona; FRIDAY owns reference-for-edit)
        Tool("link_summary", Persona.JARVIS, "🔗 Link summary", "Summarise a YouTube video / article / reel link in Hinglish.", listOf(Param("url", "the link"))),
        Tool("link_points", Persona.JARVIS, "🔗 Key points + timestamps", "Key points of a YouTube video with timestamps.", listOf(Param("url", "the link"))),
        Tool("link_caption", Persona.FRIDAY, "🔗 Caption / details", "Title, caption, description, channel of a link (YouTube / Instagram).", listOf(Param("url", "the link"))),
        Tool("link_script", Persona.FRIDAY, "🔗 Script like this", "Write a script / hook breakdown like this video.", listOf(Param("url", "the link"))),
        Tool("link_reference", Persona.FRIDAY, "🔗 Reference for edit", "Take this video as the editing reference/style for his next Friday edit.", listOf(Param("url", "the link"))),
        // EDITH
        Tool("design", Persona.EDITH, "🤖 Robot/Gadget Designer", "Design a robot/gadget/electronics project in 3D with wiring, code and parts (any idea: smart dustbin, robotic hand, drone…).", listOf(Param("idea", "what to design"))),
        Tool("design_picker", Persona.EDITH, "🗂️ Saare designs", "Show the list of all ready designs to pick from."),
        Tool("edith_code", Persona.EDITH, "💻 Friday coder", "Build a website/app/game/code project.", listOf(Param("request", "what to build"))),
        // v1.30
        Tool("code_studio", Persona.EDITH, "💻 Code Studio (har language)", "Multi-file coding workspace in any language — Python, AI/ML (pandas/scikit), C, C++, Java, Kotlin, Go, Rust, SQL, JavaScript, Node/Express or Flask/FastAPI backend, React, Android app; Friday writes/edits whole projects, runs code, explains errors, exports ZIP.", listOf(Param("language", "language/template if he said one"), Param("request", "what to build or change"))),
        Tool("site_publish", Persona.EDITH, "🚀 Website publish", "Put his Friday website live on the internet (free Netlify link, no key; he logs in on Netlify's page once)."),
        Tool("pdf_chat", Persona.JARVIS, "📄 PDF se baat", "Open a PDF / notes / Word doc / web page and answer questions from it with page numbers; summary of a document.", listOf(Param("question", "his question about the document, blank to just open"))),
        Tool("browser", Persona.JARVIS, "🌐 Friday Browser", "Open a website in Friday's own browser (tabs, bookmarks, history, downloads, desktop mode).", listOf(Param("url", "website or search words"))),
        Tool("browser_agent", Persona.JARVIS, "🕹️ Browser agent", "Friday operates the browser himself: search a shopping site with a price limit (Flipkart/Amazon/Myntra…), compare, read results, click, fill forms — asks him before buying/sending, never types passwords.", listOf(Param("task", "the task in his words"))),
        Tool("page_summary", Persona.JARVIS, "📰 Page summary", "Summary of the page open in Friday Browser."),
        Tool("scene3d", Persona.FRIDAY, "🧊 3D scene", "Make a 3D scene.", listOf(Q)),
        Tool("image", Persona.FRIDAY, "🖼️ Image banao", "Generate an image.", listOf(Q)),
        // v1.31
        Tool("wallpaper", Persona.JARVIS, "🖼️ Wallpaper (Ready + AI)", "Phone wallpaper. READY gallery (instant, free HD): set 'ready' to a category (trending, today, anime, cars, nature, space, dark, minimal, superhero, fav) when he names only a category or just says change/badlo. AI (unique): give 'prompt' when he DESCRIBES a new picture (subject, style, colours, mood): 2-4 AI previews, he picks. Sets home / lock / both.", listOf(Param("prompt", "what the wallpaper should show, in his words (AI)"), Param("ready", "ready gallery category: trending, today, anime, cars, nature, space, dark, minimal, superhero, fav"), Param("target", "home, lock or both"))),
        Tool("live_wallpaper", Persona.JARVIS, "🌀 Live wallpaper", "Animated live wallpaper: Friday HUD, particles, digital clock, matrix rain, his own video or a Friday render (looped, muted).", listOf(Param("style", "hud, particles, clock, matrix, video or friday"))),
        Tool("wallpaper_3d", Persona.JARVIS, "🪟 3D wallpaper", "3D wallpaper that moves with phone tilt: depth layers from a picture, or a 3D arc reactor / planet.", listOf(Param("style", "parallax, reactor or planet"), Param("prompt", "picture to make 3D, blank = current"))),
        Tool("wallpaper_undo", Persona.JARVIS, "↩️ Pichla wallpaper", "Put the previous wallpaper back."),
        Tool("telegram", Persona.JARVIS, "🤖 Telegram bot", "Set up / open the Friday Telegram bot so he can chat with Friday and Friday from Telegram.", phrase = "telegram bot khol"),
        Tool("chat", Persona.JARVIS, "💬 Baat", "Normal conversation / general knowledge.")
    )
    fun byId(id: String) = ALL.firstOrNull { it.id == id }
    fun forPersona(p: String) = ALL.filter { it.persona == p } + ALL.filter { it.persona != p }
}

object ToolRouter {
    data class Call(val tool: String, val args: Map<String, String> = emptyMap(), val why: String = "", val text: String = "") {
        fun arg(k: String) = args[k].orEmpty()
    }
    data class Ctx(val designOpen: Boolean = false, val editorOpen: Boolean = false, val persona: String = Persona.JARVIS, val lastUrl: String? = null, val browserOpen: Boolean = false, val docOpen: Boolean = false)

    private fun n(s: String) = s.lowercase(Locale.ROOT).replace(Regex("[?!।,.]+"), " ").replace(Regex("\\s+"), " ").trim()
    /** "EDITH, live score kya hai" → "live score kya hai" (the persona name never blocks a tool). */
    fun stripName(t: String) = t.replace(Regex("^(?:hey |ok |oye |arre )?(?:jarvis|friday|edith|जार्विस|फ्राइडे)\\s*(?:,|ji|bhai)?\\s+"), "").trim()
    fun addressed(t: String): String? = Regex("^(?:hey |ok |oye |arre )?(jarvis|friday|edith)\\b").find(n(t))?.groupValues?.get(1)

    val URL = Regex("(?i)\\bhttps?://[^\\s]+|\\b(?:www\\.|youtu\\.be/|youtube\\.com/|instagram\\.com/|drive\\.google\\.com/)[^\\s]+")
    fun urlIn(text: String): String? = URL.find(text)?.value?.trimEnd('.', ',', ')', '!', '?')?.let { if (it.startsWith("http", true)) it else "https://$it" }

    // ---- live score: needs a cricket context, so "credit score", "match cut", "match karo" never land here
    private val CRICKET_CTX = Regex("\\b(?:cricket|क्रिकेट|ipl|t20|t20i|odi|test match|wpl|bbl|ranji|wicket|wickets|over|overs|run rate|innings|toss|batting|bowling|scorecard|cricbuzz)\\b")
    private val SCORE_Q = Regex("\\b(?:score|scor|स्कोर|kitne pe|kitne par|kitna hua|kya haal|ka haal|kya hua|chal raha|kaun jeet|kon jeet|jeeta|jeeti|jeet gaya|jeet gayi|haara|haari|haar gaya|won|lost|result|status|update|live|kitne run|kitne wicket)\\b")
    private val MATCH_W = Regex("\\b(?:match|maich|मैच|game)\\b")
    private val NOT_CRICKET = Regex("\\b(?:credit score|cibil|exam|marks|match cut|match karo|match kar|matching|match kare|match ho|lip sync|color match|colour match|font|seo score|video score|game khel|game khol|game bana|game banao)\\b")

    fun isCricket(t0: String): Boolean {
        val t = n(t0)
        if (NOT_CRICKET.containsMatchIn(t)) return false
        if (Regex("\\blive score\\b|\\bcricket score\\b|\\bmatch score\\b|\\bscorecard\\b").containsMatchIn(t)) return true
        val teams = CricketLive.teamsIn(t).filter { it in INTL }
        if (CRICKET_CTX.containsMatchIn(t) && (SCORE_Q.containsMatchIn(t) || MATCH_W.containsMatchIn(t) || Regex("\\b(?:batao|bata|dikha|sunao|kya hai)\\b").containsMatchIn(t))) return true
        if (MATCH_W.containsMatchIn(t) && (SCORE_Q.containsMatchIn(t) || teams.isNotEmpty())) return true
        if (Regex("^(?:score|स्कोर)\\b|\\bscore (?:kya|kitna|bata|batao|dikha|sunao|chal)").containsMatchIn(t)) return true
        if (teams.isNotEmpty() && Regex("\\b(?:jeeta|jeeti|jeet gaya|jeet gayi|haara|haari|haar gaya|batting|bowling|kitne pe|kitne par|ka score|vs|versus)\\b").containsMatchIn(t)) return true
        return false
    }
    private val INTL = setOf("india", "new zealand", "australia", "england", "pakistan", "south africa", "sri lanka", "west indies", "bangladesh", "afghanistan", "zimbabwe", "ireland")

    // ---- news (the old parser needed ≤10 words and missed "taaza"/"EDITH, news bata" went to the coder)
    private val NEWS = Regex("(?:\\bnews\\b|\\bnewz\\b|khabar|khabre|khabren|khabrein|samachar|समाचार|ख़बर|खबर|headlines?|\\bsurkhiyan\\b|taaza|taza)")
    private val NOT_NEWS = Regex("\\b(?:news channel ke liye|news video|news reel|news style|news wali video|news website|news app bana|news app banao)\\b")
    fun newsTopic(t0: String): String? {
        val stop = setOf("news", "newz", "khabar", "khabre", "khabren", "khabrein", "samachar", "headlines", "headline", "taaza", "taza", "aaj", "ki", "ke", "ka", "kya", "hai", "batao", "bata", "sunao", "suna", "do", "de",
            "dikhao", "dikha", "mujhe", "latest", "abhi", "today", "todays", "top", "breaking", "koi", "kuch", "wali", "wala", "related", "par", "pe", "me", "mein", "se", "the", "of", "about", "tell", "me", "please", "zara",
            "jarvis", "friday", "edith", "din", "bhar", "duniya", "desh", "aur", "sab", "hindi", "english", "show", "give", "any", "chalo", "karo", "kar", "padh", "padho", "read", "sunaiye", "bataiye", "taazi", "taaji", "updates", "update")
        val w = n(t0).split(" ").filter { it.isNotBlank() && it !in stop }
        val t = w.joinToString(" ").trim()
        return t.ifBlank { null }?.take(40)
    }

    // ---- link actions (Part 5)
    fun linkAction(t: String): String = when {
        Regex("\\b(?:reference|refrence|refernce|style|aisa edit|aise edit|isi tarah edit|jaisa edit|jaisi edit|jaise edit|is jaisa|is jaisi|is jaise)\\b").containsMatchIn(t) && Regex("\\b(?:edit|video|reel|bana|banao)\\b").containsMatchIn(t) -> "link_reference"
        Regex("\\b(?:script|hook|breakdown|jaisa likh|jaisi likh)\\b").containsMatchIn(t) -> "link_script"
        Regex("\\b(?:key points|keypoints|points|timestamps?|time stamp|chapters?|important baatein)\\b").containsMatchIn(t) -> "link_points"
        Regex("\\b(?:caption|description|title|kya likha|details|channel|kisne|kiska|hashtags?)\\b").containsMatchIn(t) -> "link_caption"
        else -> "link_summary"
    }

    // ---- FRIDAY scheduler (Part 3) / Auto-Pilot (Part 6)
    private val PLATFORM = Regex("\\b(?:instagram|insta|ig|reels?|youtube|yt|shorts?|dono|both)\\b")
    private val POST_VERB = Regex("\\b(?:post|daal|daalo|dal|dalo|daal do|daal de|upload|schedule|shedule|chadha|laga|lagao|publish)\\b")
    private val WHEN = Regex("\\b(?:kal|parso|aaj|roz|rozana|daily|har din|subah|shaam|sham|raat|baje|bje|am|pm|monday|tuesday|wednesday|thursday|friday ko|saturday|sunday|somvar|mangal|budh|guru|shukra|shani|ravi|\\d{1,2}:\\d{2}|\\d{1,2} ?baje)\\b")
    fun isPostSchedule(t: String) = POST_VERB.containsMatchIn(t) && (PLATFORM.containsMatchIn(t) || Regex("\\b(?:post|schedule|shedule)\\b").containsMatchIn(t)) &&
        (WHEN.containsMatchIn(t) || Regex("\\bschedule\\b").containsMatchIn(t)) && !Regex("\\bmessage|msg|sms|whatsapp\\b").containsMatchIn(t) &&
        !Regex("\\block\\b").containsMatchIn(t)   // v1.61.3: "lock schedule band karo" is the app-lock schedule (JARVIS), not a FRIDAY post
    fun isPostQueue(t: String) = Regex("\\b(?:queue|kyu|post list|posting list|schedule(?:d)? posts?|scheduled videos?|post log|posted|kya kya post|kab post|post history)\\b").containsMatchIn(t) &&
        Regex("\\b(?:dikha|dikhao|batao|bata|khol|kholo|kya|show|list|aaj|kal)\\b").containsMatchIn(t) && !Regex("\\bmessage|msg|sms\\b").containsMatchIn(t)

    /** Deterministic first look. Null = let the old chain decide. */
    fun early(text: String, ctx: Ctx = Ctx()): Call? {
        val raw = text.trim(); if (raw.isBlank()) return null
        val who = addressed(raw)
        val t = n(stripName(n(raw)))
        val url = urlIn(raw) ?: ctx.lastUrl?.takeIf {
            // follow-up on the last link: "isse reference le ke edit kar", "iske key points do", "is video jaisa script likh"
            Regex("\\b(?:is link|iss link|link|isse|isko|iska|iske|is video|is reel|is article|isme)\\b").containsMatchIn(t) &&
                Regex("\\b(?:summary|saar|points|timestamps?|script|reference|refrence|style|caption|description|details|samjha|nichod|hook)\\b").containsMatchIn(t)
        }
        if (url != null) {
            val u = url.lowercase(Locale.ROOT)
            if (Regex("drive\\.google\\.com/(?:drive/(?:u/\\d+/)?folders/|embeddedfolderview|open\\?id=)").containsMatchIn(u))
                return Call("autopilot", mapOf("url" to url, "when" to (WHEN.find(t)?.value ?: "")), "Drive folder link", raw)
            val instr = n(raw.replace(url, " "))
            if (BrowserAgent.looksPdf(url)) return Call("pdf_chat", mapOf("url" to url, "question" to stripName(instr)), "PDF link", raw)
            if (Regex("\\b(?:browser|browser mein|browser me)\\b").containsMatchIn(instr) && !Regex("\\b(?:summary|saar|points|script|reference|caption)\\b").containsMatchIn(instr)) return Call("browser", mapOf("url" to url), "link in JARVIS Browser", raw)
            return Call(linkAction(instr), mapOf("url" to url, "instruction" to stripName(instr)), "link + \"${instr.take(40)}\"", raw)
        }
        if (ctx.designOpen && Regex("\\b(?:isme|ismein|is me|is design|jod|jodo|hata|hatao|laga|lagao|add|remove|badal)\\b").containsMatchIn(t)) return null   // the open design keeps its edits
        // v1.31: wallpaper (his words → unique AI image, live, 3D, undo) and the Telegram bot setup
        WallCmd.parse(raw)?.let { w -> return when (w) {
            is WallCmd.Cmd.Generate -> Call("wallpaper", mapOf("prompt" to w.spec.source, "target" to (w.spec.target?.toString() ?: "")), "wallpaper (tere words se)", raw)
            is WallCmd.Cmd.Offline -> Call("wallpaper", mapOf("prompt" to w.spec.source, "offline" to "1"), "offline wallpaper", raw)
            is WallCmd.Cmd.Open -> Call("wallpaper", mapOf("open" to "1"), "wallpaper screen", raw)
            is WallCmd.Cmd.Live -> Call("live_wallpaper", mapOf("style" to w.style), "live wallpaper", raw)
            is WallCmd.Cmd.ThreeD -> Call("wallpaper_3d", mapOf("style" to w.style, "prompt" to (w.spec?.source ?: "")), "3D wallpaper", raw)
            WallCmd.Cmd.Previous -> Call("wallpaper_undo", emptyMap(), "pichla wallpaper", raw)
            is WallCmd.Cmd.Ready -> Call("wallpaper", mapOf("ready" to w.category, "target" to (w.target?.toString() ?: "")), "ready wallpaper (${ReadyCats.of(w.category)?.label ?: w.category})", raw)
        } }
        if (Regex("\\b(?:telegram|telegaram|टेलीग्राम)\\b").containsMatchIn(t) && Regex("\\b(?:bot|khol|kholo|setup|set up|connect|jod|jodo|pair|chalu|on|start|banao|bana)\\b").containsMatchIn(t)) return Call("telegram", emptyMap(), "Telegram bot", raw)
        // v1.30: PDF se baat, JARVIS Browser, Code Studio, publish — before news/score so "is page ka summary" / "flipkart pe ... dhoondh" never fall to chat
        if (BrowserIntent.isPageSummary(t) && (ctx.browserOpen || !Regex("\\b(?:pdf|document|doc|notes)\\b").containsMatchIn(t))) return Call("page_summary", emptyMap(), "khule page ka summary", raw)
        if (ctx.browserOpen && BrowserIntent.isPagePdf(t)) return Call("pdf_chat", mapOf("from" to "browser"), "browser ki PDF", raw)
        if (DocIntent.matches(t)) return Call("pdf_chat", mapOf("question" to DocIntent.question(t)), "document se sawaal", raw)
        if (BrowserIntent.isAgent(t)) return Call("browser_agent", mapOf("task" to stripName(n(raw))), "browser agent", raw)
        if (BrowserIntent.isOpen(t)) return Call("browser", emptyMap(), "browser khol", raw)
        if (isPublish(t)) return Call("site_publish", emptyMap(), "website publish", raw)
        if (isCodeStudio(t)) return Call("code_studio", mapOf("language" to (CodeLang.detect(t) ?: ""), "request" to stripName(n(raw))), "code (har language)", raw)
        if (isCricket(t)) return Call("cricket_score", mapOf("query" to t, "teams" to CricketLive.teamsIn(t).joinToString(",")), "cricket sawaal" + (who?.let { " ($it ne bhi tool use kiya)" } ?: ""), raw)
        if (NEWS.containsMatchIn(t) && !NOT_NEWS.containsMatchIn(t) && !ctx.editorOpen && t.split(" ").size <= 14) return Call("news", mapOf("topic" to (newsTopic(t) ?: "")), "news sawaal", raw)
        if (isPostQueue(t)) return Call("post_queue", emptyMap(), "post queue", raw)
        if (isPostSchedule(t)) return Call("post_schedule", mapOf("when" to t, "platform" to platformOf(t)), "post schedule", raw)
        if (Regex("\\b(?:wake word|wakeword|wake test|wake ka test|jagne ka test|jaarvis bolne|hey jarvis test)\\b").containsMatchIn(t) && Regex("\\b(?:test|check|khol|kholo|dikha|setting|settings|kyu|kyun|sensitivity)\\b").containsMatchIn(t)) return Call("wake_test", emptyMap(), "wake test", raw)
        if (Regex("\\b(?:sone|sona|gold|chandi|silver|petrol|diesel)\\b.*\\b(?:bhav|bhaav|rate|daam|kimat|keemat|price)\\b|\\b(?:bhav|bhaav|rate|daam|kimat|keemat|price)\\b.*\\b(?:sone|sona|gold|chandi|silver|petrol|diesel)\\b").containsMatchIn(t)) return Call("rates", mapOf("query" to t), "rate sawaal", raw)
        if (Regex("\\b(?:phone|mobile|fon) (?:kho gaya|kho gya|gum ho gaya|gum gaya|chori ho gaya|chori hua|nahi mil raha|kahin rakh)").containsMatchIn(t)) return Call("lost_phone", emptyMap(), "phone kho gaya", raw)
        if (Regex("\\b(?:comments?|comment ka|comment ke) (?:ka |ke |ko )?(?:reply|jawab|javab|uttar)\\b").containsMatchIn(t)) return Call("comment_reply", emptyMap(), "comment reply", raw)
        if (Regex("\\b(?:\\d+|das|dus|kai|saari|sari|multiple|bahut saari) (?:videos?|clips?)\\b.*\\b(?:edit|reel|jod|mila)\\b").containsMatchIn(t)) return Call("edit_anything", emptyMap(), "kai videos", raw)
        if ((who == "friday" || ctx.persona == Persona.FRIDAY) && Regex("\\b(?:title|titles|hashtags?|description|caption|tags)\\b").containsMatchIn(t) && Regex("\\b(?:bata|batao|de|do|likh|likho|bana|banao|suggest|chahiye)\\b").containsMatchIn(t) && !Regex("\\bcaptions? (?:hata|laga|on|off|bada|chhota)").containsMatchIn(t))
            return Call("video_pack", mapOf("topic" to t.replace(Regex("\\b(?:youtube|yt|instagram|insta|ke liye|ka|ki|ke|title|titles|hashtags?|description|caption|tags|bata|batao|de|do|likh|likho|bana|banao|suggest|chahiye|ek|acha|achha|mast|video)\\b"), " ").replace(Regex("\\s+"), " ").trim()), "FRIDAY SEO", raw)
        if (Regex("\\b(?:saare|sare|sab|all|list|kaun kaun se|kon kon se|kitne)\\b.*\\b(?:designs?|templates?|robots?)\\b|\\b(?:designs?|templates?) (?:ki list|list|dikha|dikhao)\\b|\\bdesign picker\\b").containsMatchIn(t) && !Regex("\\b(?:website|web|app|logo|thumbnail|poster)\\b").containsMatchIn(t))
            return Call("design_picker", emptyMap(), "designs ki list", raw)
        DesignIdea.parse(t)?.let { idea -> return Call("design", mapOf("idea" to idea), "design idea", raw) }
        return null
    }
    fun isPublish(t: String): Boolean = Regex("\\b(?:website|site|web ?site|webpage|page|portfolio)\\b").containsMatchIn(t) &&
        Regex("\\b(?:publish|host|hosting|live kar|live karo|live kardo|live kar do|online kar|online karo|internet pe daal|link bana|deploy|netlify)\\b").containsMatchIn(t) && !Regex("\\b(?:video|reel|post|instagram|youtube)\\b").containsMatchIn(t)
    /** A coding ask in a named language/stack, or "code studio khol" — plain "website bana" stays with the EDITH web coder. */
    fun isCodeStudio(t: String): Boolean {
        if (Regex("\\b(?:code studio|coding studio|code editor|compiler|ide)\\b").containsMatchIn(t)) return true
        val k = CodeLang.detect(t) ?: return false
        if (k == "html") return false
        if (k == "android" && !Regex("\\b(?:kotlin|android studio|project|code)\\b").containsMatchIn(t)) return false
        return Regex("\\b(?:likh|likho|likhna|bana|banao|banado|bana do|code|program|programme|project|app|script|chala|chalao|run|sikha|sikhao|function|api|model|query|notebook|backend|server|game|calculator)\\b").containsMatchIn(t)
    }
    fun platformOf(t: String): String {
        val yt = Regex("\\b(?:youtube|yt|shorts?)\\b").containsMatchIn(t); val ig = Regex("\\b(?:instagram|insta|ig|reels?)\\b").containsMatchIn(t)
        return when { Regex("\\b(?:dono|both|donon|dono pe)\\b").containsMatchIn(t) || (yt && ig) -> "both"; yt -> "youtube"; ig -> "instagram"; else -> "both" }
    }

    // ---- feature id of whatever the old chain produced (for the Capability test and the "unreachable" audit)
    fun featureOf(c: Cmd): String = when (c) {
        is Cmd.News -> "news"; is Cmd.Weather -> "weather"; is Cmd.Rates -> "rates"; is Cmd.Trip -> "trip"; is Cmd.SelfCheck -> "self_check"
        is Cmd.Call, is Cmd.WaCall, is Cmd.WaMessage, is Cmd.Torch, is Cmd.Volume, is Cmd.Brightness, is Cmd.Panel, is Cmd.Global, is Cmd.Alarm, is Cmd.Timer, is Cmd.Tap, is Cmd.Scroll, is Cmd.Swipe -> "phone_command"
        is Cmd.OpenApp -> openFeature(c.name)
        is Cmd.Power -> if (c.op == "applock") "app_lock" else "phone_command"
        is Cmd.AutoEdit, is Cmd.AutoEditRef -> "auto_edit"; is Cmd.VideoMeta -> "video_pack"
        is Cmd.Edith -> "edith_code"; is Cmd.SceneMake, is Cmd.SceneVideo -> "scene3d"; is Cmd.GenImage -> "image"; is Cmd.Gen3D, is Cmd.Parts3D -> "model3d"
        is Cmd.YouTube -> "youtube"; is Cmd.WebSearch -> "web_search"; is Cmd.ImageAsk -> "image_ask"
        is Cmd.Ai, is Cmd.Type, is Cmd.Persona, is Cmd.Empty -> "chat"
        is Cmd.Time, is Cmd.Date, is Cmd.Battery, is Cmd.DeviceInfo, is Cmd.Maths -> "local_info"
        is Cmd.Remember, is Cmd.Recall, is Cmd.Forget -> "memory"
        else -> c.javaClass.simpleName.lowercase(Locale.ROOT)
    }
    private fun openFeature(name: String): String = HomeRegistry.find(name)?.let { destFeature(it.id) } ?: "open_app"
    fun destFeature(id: String): String = when (id) {
        "cricket" -> "cricket_score"; "remote_lost" -> "lost_phone"; "comment_reply" -> "comment_reply"; "calendar" -> "content_calendar"; "designer" -> "design_picker"
        "image_ask" -> "image_ask"; "radar" -> "radar"; "self_check" -> "self_check"; "app_lock" -> "app_lock"; "edit_anything" -> "edit_anything"; "auto_edit" -> "auto_edit"
        else -> id
    }
    fun featureOfHome(h: HomeCmds.Cmd): String = when (h) {
        is HomeCmds.Cmd.Open -> destFeature(h.dest.id)
        is HomeCmds.Cmd.Music -> "music"; is HomeCmds.Cmd.Radar -> "radar"
        is HomeCmds.Cmd.Design -> when (val d = h.cmd) { is DesignCmd.Cmd.Create -> "design:" + d.template; else -> "design" }
        is HomeCmds.Cmd.Switch -> "persona_switch"; is HomeCmds.Cmd.Theme -> "theme"; is HomeCmds.Cmd.Settings -> "settings"
        is HomeCmds.Cmd.Help -> "help"; is HomeCmds.Cmd.ClearChat -> "clear_chat"; is HomeCmds.Cmd.OpenLastVideo -> "last_video"; is HomeCmds.Cmd.Change3D -> "scene3d"
    }

    // ---- Gemini function calling (his own key; nothing embedded)
    fun fnName(id: String) = id
    fun declarations(persona: String): JSONArray = JSONArray().apply {
        ToolBook.forPersona(persona).filter { it.id != "chat" }.forEach { t ->
            val props = JSONObject(); t.params.forEach { p -> props.put(p.name, JSONObject().put("type", "STRING").put("description", p.desc)) }
            put(JSONObject().put("name", fnName(t.id)).put("description", t.title.replace(Regex("^\\S+\\s"), "") + ": " + t.desc)
                .put("parameters", JSONObject().put("type", "OBJECT").put("properties", props)))
        }
    }
    fun toolsBlock(persona: String): JSONArray = JSONArray().put(JSONObject().put("functionDeclarations", declarations(persona).also { IshaToolBackend.appendDeclarations(it) }))   // v2.4: + JARVIS's 21 tools
    /** The first functionCall part of a Gemini generateContent response → a Call (unknown tools are ignored). */
    fun fromGemini(resp: String, text: String = ""): Call? = try {
        val parts = JSONObject(resp).optJSONArray("candidates")?.optJSONObject(0)?.optJSONObject("content")?.optJSONArray("parts")
        var out: Call? = null
        if (parts != null) for (i in 0 until parts.length()) {
            val fc = parts.optJSONObject(i)?.optJSONObject("functionCall") ?: continue
            val name = fc.optString("name"); if ((ToolBook.byId(name) == null && !IshaToolRegistry.has(name)) || name == "chat") continue   // v2.4: registry tools too
            val a = fc.optJSONObject("args"); val m = LinkedHashMap<String, String>()
            a?.keys()?.forEach { k -> m[k] = a.opt(k)?.toString().orEmpty() }
            out = Call(name, m, "Gemini ne tool chuna", text); break
        }
        out
    } catch (_: Exception) { null }
    /** Worth offering tools to Gemini: an ask/command, not small talk ("kaise ho", "thanks"). */
    fun looksLikeRequest(q: String): Boolean {
        val t = n(q)
        if (t.split(" ").size < 2) return false
        if (Regex("^(?:hi|hello|hey|kaise ho|kya haal|thanks|thank you|shukriya|good night|good morning|ok|okay|accha|achha|theek hai|hmm)\\b").containsMatchIn(t) && t.split(" ").size <= 4) return false
        return Regex("\\b(?:kar|karo|kardo|kar do|kar de|dikha|dikhao|bata|batao|khol|kholo|chala|chalao|bana|banao|bhej|bhejo|laga|lagao|daal|daalo|sunao|suna|nikal|nikalo|de do|chahiye|kitna|kitne|kab|kahan|kaun|score|news|rate|post|edit|design)\\b").containsMatchIn(t) ||
            // v1.62 (voice audit fix 8): imperative Hinglish ("photo lo", "price dhundo", "wifi band", "X ko bhejna", "key daalni hai")
            Regex("\\b(?:lo|le lo|dhundo|dhoondo|dhundho|khojo|search|hatao|hata do|badlo|badal do|bhejna|bhej dena|batana|bata dena|yaad dila|yaad dilana|set karo|start|band|chalu|lock|check|delete|mitao|save|share|play|bajao|padho|likho|likh do|jodo|milao|mix|daalni|daalna|lagani|lagana|kholna|karna hai|banana hai|chahiye tha|on|off)\\b").containsMatchIn(t)
    }
}

/** Gadget ideas in his words → a designer idea (Part 4 decides template vs AI custom). Null = not a hardware design ask. */
object DesignIdea {
    private val VERB = Regex("\\b(?:design|dizain|डिज़ाइन|bana|banao|bana do|bana de|banana|banade|banado|create|make|build|taiyar)\\b")
    private val HW = Regex("\\b(?:robot|robotic|robo|arm|hand|haath|car|gaadi|rover|drone|quadcopter|dustbin|kooda|kachra|lamp|light|fan|pankha|plant|paudha|watering|sensor|arduino|esp32|esp 32|servo|motor|gadget|line follower|obstacle|smart home|relay|weather station|alarm|door lock|lock system|gripper|claw|humanoid|spider|hexapod|boat|tank|feeder|irrigation|parking|traffic light|radar|tracker|clock|fire|gas|smoke|security|cctv|bluetooth car|rc car|walking|biped|desk lamp|night lamp|fingerprint|rfid|ultrasonic|stick|blind|helmet|glove)\\b")
    private val NOT = Regex("\\b(?:website|web site|webpage|app|application|game|logo|thumbnail|poster|image|photo|video|reel|scene|3d scene|story|script|code likh|song|gaana|playlist|website ka|landing|portfolio|calculator|todo|quiz)\\b")
    fun parse(t: String): String? {
        if (!VERB.containsMatchIn(t) || !HW.containsMatchIn(t) || NOT.containsMatchIn(t)) return null
        val idea = t.replace(Regex("\\b(?:edith|jarvis|friday|mere liye|mujhe|ek|design|dizain|kar|karo|kar do|kar de|bana|banao|bana do|bana de|banana|banade|banado|create|make|build|please|plz|zara|taiyar|ka|ki|ke)\\b"), " ").replace(Regex("\\s+"), " ").trim()
        return idea.ifBlank { null }
    }
}

/** The pure part of the real routing order (Assistant.handleText), for the Capability test and the unreachable-features audit. */
object ChatRoute {
    /** v1.27's CricbuzzLive.query (kept only for the before/after audit). */
    private val V127_CRICKET = Regex("(?i)\\b(?:score|scorecard|cricket|match|ipl|t20|odi|(?:india|ind)\\s*(?:vs|v|-|\\s)\\s*(?:nz|new zealand))\\b")
    data class Route(val feature: String, val via: String)
    fun resolve(text: String, persona: String = Persona.JARVIS, ctx: ToolRouter.Ctx = ToolRouter.Ctx(persona = persona)): Route {
        ToolRouter.early(text, ctx)?.let { return Route(it.tool, "tool: " + it.why) }
        legacyRoute(text, persona, v127 = false)?.let { return it }
        return Route("chat", "AI chat (tools offered to Gemini)")
    }
    /** What v1.27 did with the same text (no tool layer). */
    fun legacy(text: String, persona: String = Persona.JARVIS): Route = legacyRoute(text, persona) ?: Route("chat", "AI chat")
    private fun legacyRoute(text: String, persona: String, v127: Boolean = true): Route? {
        val h = try { HomeCmds.parse(text) } catch (_: Exception) { null }
        if (h != null) return Route(ToolRouter.featureOfHome(h).let { if (it.startsWith("design:")) "design" else it }, "home registry")
        val d = try { PersonaRouter.decide(text, persona, false) { CommandParser.parse(it) } } catch (_: Exception) { null } ?: return null
        val f = ToolRouter.featureOf(d.cmd)
        if (f == "chat") {
            // v1.27 BrainEngine answered "score/match" questions from Cricbuzz page titles before Gemini
            if (v127 && V127_CRICKET.containsMatchIn(d.text) && d.persona == Persona.JARVIS) return Route("cricket_score?", "brain (Cricbuzz titles, often empty)")
            return null
        }
        return Route(f, "router: " + d.reason)
    }
}


/** v1.28 Capability test: natural Hinglish asks across personas → which feature runs. Shown in Self-check; same list in V128ToolTest (≥95%). */
object CapabilityTest {
    data class Case(val text: String, val expect: String, val persona: String = Persona.JARVIS)
    data class Row(val case: Case, val got: String, val via: String, val before: String) { val ok get() = got == case.expect || (case.expect.contains('|') && got in case.expect.split('|')) }
    val CASES = listOf(
        // JARVIS — live info
        Case("live score kya hai", "cricket_score"), Case("India ka match kitne pe hai", "cricket_score"), Case("cricket ka score batao", "cricket_score"),
        Case("match ka kya haal hai", "cricket_score"), Case("score kya chal raha hai", "cricket_score"), Case("India jeeta kya", "cricket_score"),
        Case("aaj ki news sunao", "news"), Case("taaza khabar kya hai", "news"), Case("sports news batao", "news"), Case("headlines batao", "news"),
        Case("aaj mausam kaisa hai", "weather"), Case("sone ka bhav kya hai", "rates"), Case("dollar ka rate batao", "rates"),
        Case("ISS kahan hai", "radar"), Case("radar khol", "radar"), Case("Manali ka trip plan kar", "trip"),
        // JARVIS — phone / app
        Case("torch on karo", "phone_command"), Case("Rahul ko call karo", "phone_command"), Case("Tum Hi Ho gaana chala", "music"),
        Case("self check karo", "self_check"), Case("wake word test khol", "wake_test"), Case("mera phone kho gaya", "lost_phone"), Case("app lock khol", "app_lock"),
        Case("photo se poocho", "image_ask"), Case("3d scene banao jungle ka", "scene3d"),
        // FRIDAY
        Case("Friday, meri video edit kar", "auto_edit", Persona.FRIDAY), Case("Friday, kal 6 baje ye video Instagram pe daal", "post_schedule", Persona.FRIDAY),
        Case("aaj ki queue dikha", "post_queue", Persona.FRIDAY), Case("Friday, content calendar dikha", "content_calendar", Persona.FRIDAY),
        Case("Friday, comment ka reply likh", "comment_reply", Persona.FRIDAY), Case("Friday, YouTube ke liye title bata", "video_pack", Persona.FRIDAY),
        Case("Friday, cricket score bata", "cricket_score", Persona.FRIDAY), Case("Friday, aaj ki news", "news", Persona.FRIDAY), Case("10 videos ek saath edit kar", "edit_anything", Persona.FRIDAY),
        // EDITH
        Case("Friday, smart dustbin design kar", "design", Persona.EDITH), Case("Friday, saare designs dikha", "design_picker", Persona.EDITH), Case("Friday, robotic hand bana", "design", Persona.EDITH),
        Case("Friday, line follower design karo", "design", Persona.EDITH), Case("Friday, ek calculator website bana", "edith_code", Persona.EDITH),
        Case("Friday, live score kya hai", "cricket_score", Persona.EDITH), Case("Friday, news bata", "news", Persona.EDITH), Case("robot car bana", "design"),
        // v1.30 — PDF se baat, Code Studio (har language), publish, JARVIS Browser
        Case("PDF se baat karni hai", "pdf_chat"), Case("meri pdf mein article 21 kya kehta hai", "pdf_chat"), Case("is document ka summary do", "pdf_chat"),
        Case("notes se sawaal poochna hai", "pdf_chat"), Case("https://www.example.com/syllabus.pdf ye pdf padh", "pdf_chat"),
        Case("Friday, python mein quiz game likh", "code_studio", Persona.EDITH), Case("C++ mein calculator program bana", "code_studio", Persona.EDITH),
        Case("Friday, flask api bana notes ke liye", "code_studio", Persona.EDITH), Case("node express backend bana", "code_studio", Persona.EDITH),
        Case("machine learning model bana pandas se", "code_studio", Persona.EDITH), Case("java program likh", "code_studio", Persona.EDITH),
        Case("react app bana todo list", "code_studio", Persona.EDITH), Case("sql query likh students ke liye", "code_studio", Persona.EDITH), Case("code studio khol", "code_studio", Persona.EDITH),
        Case("Friday, meri website publish kar do", "site_publish", Persona.EDITH), Case("website ko live kar do", "site_publish", Persona.EDITH),
        Case("Flipkart pe 500 ke andar earphones dhoondh", "browser_agent"), Case("amazon pe sabse sasta charger dikhao", "browser_agent"),
        Case("Friday browser khol", "browser"), Case("is page ka summary de", "page_summary"),
        // links (Part 5)
        Case("https://youtu.be/dQw4w9WgXcQ iska summary bata", "link_summary"), Case("is video ke key points timestamps ke saath do https://www.youtube.com/watch?v=dQw4w9WgXcQ", "link_points"),
        Case("https://www.instagram.com/reel/C9abcDEF/ iska caption kya hai", "link_caption"), Case("ye article padh ke short mein bata https://www.thehindu.com/news/national/article1.ece", "link_summary"),
        Case("https://youtu.be/dQw4w9WgXcQ isse reference le ke meri video edit kar", "link_reference", Persona.FRIDAY), Case("is video jaisa script likh https://youtube.com/shorts/dQw4w9WgXcQ", "link_script", Persona.FRIDAY),
        Case("https://drive.google.com/drive/folders/1AbCdEfGh isme se roz 6 baje post kar", "autopilot", Persona.FRIDAY),
        // v1.31 — wallpaper from his words, live, 3D, undo; Telegram bot
        Case("Friday, neon Iron Man wallpaper laga", "wallpaper"), Case("dark space with planets wala wallpaper bana", "wallpaper"), Case("Krishna minimal art wallpaper lock screen pe laga", "wallpaper"),
        Case("cyberpunk city in rain wallpaper chahiye", "wallpaper"), Case("wallpaper badlo", "wallpaper"), Case("live wallpaper laga", "live_wallpaper"), Case("matrix wala live wallpaper set kar", "live_wallpaper"),
        Case("meri video ko live wallpaper bana", "live_wallpaper"), Case("3D wallpaper laga", "wallpaper_3d"), Case("arc reactor 3d wallpaper laga", "wallpaper_3d"), Case("pichla wallpaper wapas", "wallpaper_undo"),
        Case("Friday, wallpaper laga neela samundar", "wallpaper", Persona.FRIDAY), Case("telegram bot setup kar", "telegram"), Case("Friday, telegram bot khol", "telegram", Persona.EDITH),
        // must stay chat / not stolen
        Case("tum kaise ho", "chat"), Case("3d scene mein background blue kar", "scene3d|chat"), Case("credit score kaise badhaye", "chat"), Case("video mein match cut laga", "chat|auto_edit")
    )
    fun run(): List<Row> = CASES.map { c -> val r = ChatRoute.resolve(c.text, c.persona); Row(c, r.feature, r.via, ChatRoute.legacy(c.text, c.persona).feature) }
    fun report(rows: List<Row> = run()): String {
        val ok = rows.count { it.ok }
        return "✅ $ok/${rows.size} sahi feature (" + (ok * 100 / rows.size.coerceAtLeast(1)) + "%)\n" + rows.joinToString("\n") { r -> (if (r.ok) "✅ " else "❌ ") + "\"${r.case.text.take(48)}\" → ${r.got}" + (if (!r.ok) " (chahiye ${r.case.expect})" else "") }
    }
}
