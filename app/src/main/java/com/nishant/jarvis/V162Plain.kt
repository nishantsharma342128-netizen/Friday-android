package com.nishant.jarvis

import android.content.Context

/**
 * v1.62 (voice audit fix 6 + 7): plain spoken phrases that used to fall through to chat (or to the wrong tool) — each rule needs
 * two signals, and every target is an existing tool (no new exec). Checked first among the slices, so the rules stay narrow.
 */
object V162Plain : V146.Slice {
    override val TOOLS: List<HfTools.T> get() = emptyList()
    override val OVERRIDES: List<HfTools.T> get() = emptyList()
    private fun w(vararg a: String) = Regex("(?:^|\\s)(?:" + a.joinToString("|") + ")(?:\\s|$)")
    private fun r(tool: String, a: Map<String, String> = emptyMap()) = HfRouter.Route(tool, a, "v1.62 plain")

    private val ROUTEW = w("rasta", "raasta", "route", "direction", "directions", "map", "naksha")
    private val R3D = Regex("(?:^|\\s)(?:3d|3 d|teen d|three d|3-d)(?:\\s|$)")
    private val LOCAL = w("ghar", "station", "office", "market", "college", "school", "yahan", "idhar", "paas", "hospital", "mall", "dukaan")
    private val TRIPW = w("trip", "tour", "yatra", "road trip")
    private val MAPW = w("map", "naksha", "nakshe", "rasta", "raasta", "route", "3d")
    private val PHOTOW = w("photo", "photos", "foto", "pic", "picture", "selfie", "tasveer", "tasvir")
    private val FUEL = w("petrol", "diesel", "cng", "lpg", "gas cylinder")
    private val RATEQ = w("rate", "rates", "bhav", "price", "daam", "dam", "kitne ka", "kitne ki", "kitna", "kya hai", "aaj ka", "aaj")
    private val GM = Regex("^(?:good morning|gud morning|gm|suprabhat|subh prabhat|shubh prabhat)(?: (?:jarvis|friday|edith|boss|sir|bhai))?(?: briefing(?: do| dena| sunao)?)?$")
    private val SUBS = w("subscriber", "subscribers", "subs", "sabscriber", "subscribe wale")
    private val HOWMANY = w("kitne", "kitna", "count", "batao", "hain", "hai", "ho gaye", "kitne hue")
    private val LAST = Regex("(?:^|\\s)(?:pichla|pichhla|pichle|pichhle|last|purana|pehle wala|pehle wali) (?:result|jawab|answer|output)(?:\\s|$)")
    private val APIKEY = Regex("(?:^|\\s)(?:api key|api keys|apikey|gemini key|groq key)(?:\\s|$)")
    private val WAKEWHY = Regex("(?:kyun|kyu|kyon|kiu|kaise) (?:nahi|nhi|nahin) (?:jaga|jagta|jaagta|jaga|utha|uthta|suna|sunta|suni|jagi|jagti|uthi|bola|react)")
    private val APPSEND = Regex("^(?:ye |yeh |mera |meri |is |wo )?(?:app|apk)(?: ko)? (?:bhejo|bhej do|bhej de|send karo|share karo|codeassist mein bhejo)$")
    private val APPMIX = Regex("(?:^|\\s)(?:do|2|dono|two) (?:apps?|app ko) (?:mix|mila|milao|jodo|merge)|(?:apps?|app) (?:mix|merge) (?:karo|kar do|kardo)")
    private val POLISH = Regex("(?:^|\\s)(?:ui polish|ui ko polish|polish karo)|(?:app|ui|screen|design)(?: ka| ki)? (?:design |look |ui )?(?:sundar|sunder|achha|acha|accha|badhiya|pro|premium|modern|better) (?:karo|kar do|kardo|banao|bana do)")
    private val CLOUDAPK = Regex("(?:^|\\s)(?:apk|app)(?:\\s.*)? (?:cloud|online|tab se|server)(?:\\s|$)|(?:cloud|online)(?: pe| par| mein)? (?:apk|build)")
    private val BUILDV = w("build", "banao", "bana do", "banwao", "banwa do", "karo", "kar do", "chahiye")
    private val PDFQ = Regex("(?:^|\\s)pdf(?:\\s.*)? (?:quiz|test|mcq)(?:\\s|$)")
    private val WHEN = Regex("(?:^|\\s)(?:subah|shaam|sham|raat|dopahar|\\d{1,2}(?::\\d{2})? ?(?:baje|bje|am|pm))(?:\\s|$)")
    private val TOWHO = Regex("(?:^|\\s)([a-z]{2,20}) ko (?:.+ )?(?:bhejna|bhej dena|bhej diyo|send karna|send kar dena|message karna|msg karna|wish karna)(?:\\s|$)")
    private val MEMWHERE = Regex("^(?:meri |mere |jarvis ki |tumhari )?(?:memory|memories|yaadein|yaaden|yaadon)(?: wali)?(?: screen| list)? (?:kahan|kaha|kidhar) (?:hai|hain|milegi|dekhun)")
    private val PUTWHERE = Regex("^(?:mera |meri |mere )?(.{2,30}?) (?:kahan|kaha|kidhar) (?:rakha|rakhi|rakhe|rakkha|rakha tha|rakhi thi|rakhe the|chhoda|chhodi)")
    private val CAPTION = w("caption", "captions", "hashtag", "hashtags", "tags")
    private val INSTA = w("reel", "reels", "insta", "instagram", "story")
    private val GIVE = w("do", "de", "de do", "likho", "likh do", "chahiye", "banao", "bana do", "suggest karo")

    override fun route(t0: String, raw: String): HfRouter.Route? {
        val full = t0.lowercase().replace(Regex("[?!.,।]"), " ").replace(Regex("\\s+"), " ").trim()
        val t = full.replace(Regex("^(?:jarvis|friday|edith) "), "")
        if (t.isBlank()) return null
        // trip (fix 1): "Jaipur ka rasta 3D mein dikhao" (a far, known place in 3D) and "goa trip ka map dikhao" → the trip planner, shown on JARVIS Earth's 3D map
        val known = t.split(" ").any { it.length > 2 && it in EarthIntent.PLACES }
        if (ROUTEW.containsMatchIn(t) && R3D.containsMatchIn(t) && known && !LOCAL.containsMatchIn(t)) return r("trip", mapOf("query" to raw))
        if (TRIPW.containsMatchIn(t) && MAPW.containsMatchIn(t) && !w("purane", "purani", "saved", "list", "pdf").containsMatchIn(t)) return r("trip", mapOf("query" to raw))
        // photo / video edits that the app builder's "edit karo" used to catch (fix 5/6)
        if (PHOTOW.containsMatchIn(t) && !w("kaise", "kaisa", "kya hai", "kya hota", "kyun", "sikhao", "tips").containsMatchIn(t) && (w("edit", "edit karo", "edit kar do", "ai se").containsMatchIn(t) || (w("background", "bg").containsMatchIn(t) && w("hatao", "hata do", "remove", "badlo", "badal do", "blur").containsMatchIn(t))) &&
            !w("app", "website", "site", "gallery", "wallpaper").containsMatchIn(t)) return r("thumb_ai_edit", mapOf("look" to raw))
        if (Regex("^(?:meri |mera |mere |ye |yeh |is |in |iss )?(?:video|videos|recording|clip)(?: ko)? (?:edit|edit karo|edit kar do|edit kardo|edit kar de)$").matches(t)) return r("auto_edit")
        if (Regex("^(?:in|inn|ye|yeh|saari|sari|sab|in sab|meri)? ?(?:videos?|clips?) (?:se|ko jod ke|ko milake) (?:ek )?(?:reel|short|video) (?:bana|banao|bana do|bana de|banado)$").matches(t)) return r("edit_anything")
        if (w("code library", "saved code", "mere saved code", "code ki library").containsMatchIn(t) && w("kholo", "khol do", "dikhao", "dikha do", "open").containsMatchIn(t)) return r("open_screen", mapOf("name" to "code library"))
        if (Regex("^(?:meri |mera )?(?:last|latest|pichli|pichhli|aakhri|akhri|bani hui|banayi hui|edit ki hui|edited) (?:video|reel)(?: ko)? (?:kholo|khol do|dikhao|dikha do|chalao|chala do|play karo|play)$").matches(t)) return r("my_videos")
        if (w("browser se", "browser mein", "browser me", "browser pe").containsMatchIn(t) && w("dhundo", "dhoondo", "search", "search karo", "khojo", "dekho", "compare").containsMatchIn(t)) return r("browser_agent", mapOf("task" to raw))
        if (w("drive", "drive se", "drive folder").containsMatchIn(t) && w("roz", "daily", "har din", "rozana").containsMatchIn(t) && w("post", "upload", "daalo", "dalo").containsMatchIn(t)) return r("autopilot")
        if (w("link", "url").containsMatchIn(t) && w("reel", "short", "video").containsMatchIn(t) && w("bana", "banao", "bana do", "bana de").containsMatchIn(t) && w("se", "jaisa", "jaisi").containsMatchIn(t) && !w("app").containsMatchIn(t))
            return r("link_to_reel", Regex("https?://\\S+").find(raw)?.let { mapOf("url" to it.value) } ?: emptyMap())
        if (w("wicket", "wickets", "out ho", "century", "fifty", "50 ho").containsMatchIn(t) && w("batana", "bata dena", "alert", "notify", "bolna", "bol dena", "yaad").containsMatchIn(t)) return r("cricket_alert")
        if (w("translate karte rehna", "translate karte raho", "translate karti rehna", "beech mein translate", "dono taraf translate").containsMatchIn(t)) return r("translator_mode", mapOf("on" to "true"))
        Regex("^(?:(jarvis|friday|edith) (?:par|pe|pr|ke paas|pas) (?:wapas|vapas|waapas) (?:aao|aa jao|aaja|chalo|aa)|(?:wapas|vapas) (jarvis|friday|edith) (?:par|pe|ke paas) (?:aao|aa jao|chalo))$").find(full)?.let { m ->
            return r("persona_switch", mapOf("who" to (m.groupValues[1].ifBlank { m.groupValues[2] }))) }
        if (Regex("^(?:par|pe|pr) (?:wapas|vapas|waapas) (?:aao|aa jao|aaja|aa)$").matches(t)) {   // "JARVIS par wapas aao" after the name was stripped upstream
            val who = Regex("jarvis|friday|edith").find(AppCmd.preNormalize(raw).lowercase())?.value ?: "jarvis"
            return r("persona_switch", mapOf("who" to who)) }
        if (Regex("^(?:edith )?(?:meri|mera|mere|ek|apni|hamari|humari) .{0,30}(?:ki|ka|ke liye) (?:website|site|web app|portfolio|landing page) (?:banao|bana do|bana de|banado)$").matches(t)) return r("edith_code", mapOf("request" to raw))
        if (w("phone ka haal", "phone ki report", "phone ki halat").containsMatchIn(t)) return r("dashboard")
        if (w("bol ke baat", "bolke baat", "bol kar baat").containsMatchIn(t) && w("karte hain", "karein", "karo", "karni hai", "karte").containsMatchIn(t)) return r("open_screen", mapOf("name" to "voice chat"))
        if (FUEL.containsMatchIn(t) && RATEQ.containsMatchIn(t) && !w("pump", "station", "kahan", "nearest", "paas").containsMatchIn(t)) return r("rates", mapOf("query" to t))
        if (GM.matches(t)) return r("briefing_now")
        if (SUBS.containsMatchIn(t) && HOWMANY.containsMatchIn(t) && !w("kaise badhaye", "kaise badhe", "tips", "badhane").containsMatchIn(t)) return r("channel_report")
        if (LAST.containsMatchIn(t) && w("dikhao", "dikha do", "batao", "bolo", "kya tha", "sunao", "dobara").containsMatchIn(t)) return r("last_result")
        if (APIKEY.containsMatchIn(t) && !w("kya hoti", "kya hai", "kya hota", "kaise banaye", "kaise banate", "bina", "without", "app", "website", "banao", "bana do").containsMatchIn(t)) return r("ai_brain")
        if (WAKEWHY.containsMatchIn(t) || (w("wake word", "jarvis bolne pe", "naam lene pe").containsMatchIn(t) && w("kaam nahi", "nahi chal", "nahi jaga", "nahi sunta", "problem").containsMatchIn(t))) return r("wake_test")
        if (APPSEND.matches(t)) return r("app_send")
        if (APPMIX.containsMatchIn(t)) return r("app_mix")
        if (POLISH.containsMatchIn(t)) return r("ui_polish")
        if (CLOUDAPK.containsMatchIn(t) && BUILDV.containsMatchIn(t) && w("apk", "build").containsMatchIn(t)) return r("tab_build", mapOf("idea" to "mera current app"))
        if (PDFQ.containsMatchIn(t) && w("banao", "bana do", "lo", "le lo", "chahiye", "karo", "shuru", "start").containsMatchIn(t)) return r("pdf_quiz", mapOf("count" to "5"))
        if (WHEN.containsMatchIn(t) && TOWHO.containsMatchIn(t) && !w("yaad dila", "yaad dilana", "remind", "reminder", "alarm").containsMatchIn(t)) return r("remote_schedule")
        if (MEMWHERE.containsMatchIn(t)) return r("memory_recall")
        Regex("^(?:meri|mera|mere) (.{2,30}?) (?:kahan|kaha|kidhar) (?:hai|hain|he)$").find(t)?.let { m -> val x = m.groupValues[1]
            if (!w("phone", "mobile", "location", "ghar", "gaadi ki location", "video", "videos", "file", "files", "photo", "photos", "app", "apps", "download", "downloads").containsMatchIn(x)) return r("memory_recall", mapOf("query" to x)) }
        PUTWHERE.find(t)?.let { m -> return r("memory_recall", mapOf("query" to m.groupValues[1].trim())) }
        if (CAPTION.containsMatchIn(t) && INSTA.containsMatchIn(t) && GIVE.containsMatchIn(t) && !w("youtube", "yt", "title", "thumbnail", "kya hai", "kya likha", "kya tha", "is reel", "iss reel", "is video", "link").containsMatchIn(t)) return r("insta_pack")
        return null
    }

    override fun native(ctx: Context, name: String, a: Map<String, String>, heard: String): HfResults.R? = null
}
