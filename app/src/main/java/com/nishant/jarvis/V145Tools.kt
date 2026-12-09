package com.nishant.jarvis

import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

/**
 * v1.45 "Hands-free core": ONE registry of every JARVIS feature as a typed tool the AI (any provider) can call.
 * Pure (unit-tested in V145Test): ids, params with types, risk, run mode, lock-screen rule, Hinglish keys/examples, and how it runs:
 *   tb:<id>     → the v1.28 ToolBook tool through ToolExec.run (old behaviour exactly)
 *   ph:<text>   → a phrase the existing command chain already executes ({param} filled in)
 *   open:<dest> → a JARVIS screen (HomeRegistry destination)
 *   n:<name>    → a new v1.45 native handler (HandsFreeExec)
 */
object HfTools {
    enum class Risk { SAFE, CONFIRM, NEVER_AUTO }
    enum class Mode { HEADLESS, OVERLAY, NEEDS_SCREEN, EXTERNAL_APP }
    data class P(val name: String, val type: String, val desc: String, val required: Boolean = false, val enum: List<String> = emptyList())
    data class T(val id: String, val persona: String, val title: String, val desc: String, val params: List<P>, val risk: Risk, val mode: Mode,
                 val lockOk: Boolean, val exec: String, val keys: List<String>, val examples: List<String>, val returns: List<String> = emptyList()) {
        val headless: Boolean get() = mode == Mode.HEADLESS || mode == Mode.OVERLAY
        fun param(n: String) = params.firstOrNull { it.name == n }
    }

    private const val J = Persona.JARVIS; private const val F = Persona.FRIDAY; private const val E = Persona.EDITH
    private val S = Risk.SAFE; private val C = Risk.CONFIRM; private val N = Risk.NEVER_AUTO
    private val H = Mode.HEADLESS; private val O = Mode.OVERLAY; private val SC = Mode.NEEDS_SCREEN; private val X = Mode.EXTERNAL_APP
    private fun s(n: String, d: String, req: Boolean = false) = P(n, "string", d, req)
    private fun i(n: String, d: String, req: Boolean = false) = P(n, "integer", d, req)
    private fun b(n: String, d: String) = P(n, "boolean", d)
    private fun e(n: String, d: String, vararg v: String) = P(n, "enum", d, false, v.toList())
    private fun k(vararg w: String) = w.toList()

    val ALL: List<T> = V146.merge(listOf(
        // ---------------- live info (headless, fine on the lock screen)
        T("cricket_score", J, "🏏 Live score", "Live cricket score / match status / who won (Cricbuzz).", listOf(s("teams", "team names if said"), s("query", "his words")), S, H, true, "tb:cricket_score", k("score", "match", "cricket", "ipl", "wicket", "kaun jeeta", "स्कोर"), k("india ka score kya hai", "aaj ka match kaun jeeta")),
        T("news", J, "📰 News", "Today's news headlines, optionally on a topic.", listOf(s("topic", "topic, blank = top headlines")), S, H, true, "tb:news", k("news", "khabar", "samachar", "headlines", "समाचार"), k("aaj ki news sunao", "tech ki khabar batao")),
        T("weather", J, "🌦️ Mausam", "Weather now / today / tomorrow for a city.", listOf(s("city", "city, blank = his location")), S, H, true, "tb:weather", k("mausam", "weather", "barish", "baarish", "garmi", "thand", "temperature", "मौसम"), k("aaj ka mausam kaisa hai", "delhi mein barish hogi kya")),
        T("rates", J, "💰 Rates", "Live gold, silver, petrol, diesel, dollar/currency, bitcoin/crypto rates.", listOf(s("query", "which rate")), S, H, true, "tb:rates", k("rate", "bhav", "gold", "sona", "chandi", "petrol", "diesel", "dollar", "bitcoin", "crypto"), k("aaj sone ka rate kya hai", "petrol kitne ka hai")),
        T("time_now", J, "🕐 Time", "Current time.", emptyList(), S, H, true, "ph:time kya hua hai", k("time", "samay", "baje", "टाइम"), k("kitne baje hain", "time kya hua")),
        T("date_today", J, "📅 Date", "Today's date / day.", emptyList(), S, H, true, "ph:aaj ki date kya hai", k("date", "tareekh", "tarikh", "din", "aaj kya din"), k("aaj kya date hai", "aaj kaun sa din hai")),
        T("battery", J, "🔋 Battery", "Battery percentage and charging state.", emptyList(), S, H, true, "ph:battery kitni hai", k("battery", "charge", "charging", "बैटरी"), k("battery kitni hai", "phone kitna charge hai")),
        T("calculate", J, "🧮 Calculator", "Do maths: arithmetic, percentages, tip, EMI-style sums.", listOf(s("expression", "the sum in his words", true)), S, H, true, "ph:{expression}", k("plus", "minus", "guna", "divide", "percent", "kitna hota", "calculate", "jod"), k("25 guna 4 kitna hota hai", "500 ka 18 percent")),
        T("device_info", J, "📱 Phone info", "Storage, RAM, Android version, model of this phone.", emptyList(), S, H, true, "ph:mere phone ki jaankari", k("storage", "ram", "android version", "phone info", "memory kitni"), k("storage kitna bacha hai", "phone ki info batao")),
        T("trip", J, "🧳 Trip planner", "Plan a trip: place, days, budget, day-wise plan.", listOf(s("query", "place, days, budget", true)), S, H, false, "tb:trip", k("trip", "ghumne", "yatra", "tour", "travel", "plan"), k("goa ka 3 din ka trip plan karo", "manali trip 10000 budget mein")),
        T("watch_later", F, "🍿 Watch later", "Open the Watch later list of saved movies (legal, free sources first).", emptyList(), S, SC, false, "open:watch_later", k("watch later", "watch later list", "watchlist"), k("watch later list kholo", "meri watchlist dikhao")),   // v1.68
        T("trips_list", J, "🗺️ Purane trips", "Show trips planned earlier.", emptyList(), S, SC, false, "open:trips", k("purane trips", "saved trips", "mere trips"), k("mere purane trips dikhao", "saved trips kholo")),
        T("radar", J, "🌍 Orbital Radar", "3D globe: ISS live + next pass, earthquakes, weather, flights, live cams.", listOf(s("query", "what to show")), S, SC, true, "tb:radar", k("radar", "globe", "iss", "space station", "bhukamp", "earthquake", "flights", "duniya"), k("ISS kab dikhega", "globe pe earthquakes dikhao")),
        T("web_search", J, "🔎 Web search", "Search Google for something.", listOf(s("query", "search words", true)), S, X, false, "ph:google pe {query} search karo", k("google", "search", "dhoondo", "khojo", "सर्च"), k("google pe best phone under 15000 search karo", "search karo python tutorial")),
        T("translate", J, "🌐 Translate", "Translate a sentence into another language and speak it.", listOf(s("text", "what to translate", true), s("lang", "target language, e.g. English, Tamil, Hindi", true)), S, H, true, "n:translate", k("translate", "anuvad", "ka matlab", "english mein bolo", "mein kya kehte"), k("thank you ko tamil mein translate karo", "'mujhe paani chahiye' english mein kya hoga")),
        T("set_language", J, "🗣️ Bhasha", "Change Karen's reply language (35 languages).", listOf(s("lang", "language", true)), S, H, true, "ph:{lang} mein baat karo", k("bhasha", "language", "mein baat karo", "mein bolo"), k("tamil mein baat karo", "english mein baat karo")),
        // ---------------- phone control
        T("call", J, "📞 Call", "Phone call to a contact or number.", listOf(P("contact", "contact", "name or number", true)), C, H, false, "ph:{contact} ko call karo", k("call", "phone lagao", "phone karo", "कॉल"), k("mummy ko call karo", "rahul ko phone lagao")),
        T("wa_message", J, "💬 WhatsApp message", "Send a WhatsApp message to a contact.", listOf(P("contact", "contact", "name", true), s("text", "the message", true)), C, H, false, "ph:{contact} ko whatsapp karo ki {text}", k("whatsapp", "message", "msg", "bhejo", "likh ke bhej", "मैसेज"), k("rahul ko whatsapp pe bhejo main 5 min mein aa raha hoon", "papa ko message karo khana kha liya")),
        T("wa_call", J, "📹 WhatsApp call", "WhatsApp voice or video call.", listOf(P("contact", "contact", "name", true), b("video", "true for video call")), C, H, false, "ph:{contact} ko whatsapp {video} call karo", k("whatsapp call", "video call", "wa call"), k("rahul ko whatsapp video call karo", "mummy ko whatsapp call lagao")),
        T("torch", J, "🔦 Torch", "Torch / flashlight on or off.", listOf(b("on", "true = on, false = off")), S, H, true, "ph:torch {on}", k("torch", "flashlight", "tarch", "light jala", "टॉर्च"), k("torch on karo", "flashlight band karo")),
        T("volume", J, "🔊 Volume", "Volume up/down/mute/max or a level.", listOf(e("op", "what to do", "up", "down", "mute", "unmute", "max", "set"), i("percent", "level 0-100 when set")), S, H, true, "ph:volume {op} {percent}", k("volume", "awaaz", "aawaz", "sound", "mute", "आवाज़"), k("volume badhao", "awaaz 50 percent karo")),
        T("brightness", J, "🔆 Brightness", "Screen brightness up/down/max/min/auto or a level.", listOf(e("op", "what to do", "up", "down", "max", "min", "auto", "set"), i("percent", "level 0-100")), S, H, true, "ph:brightness {op} {percent}", k("brightness", "roshni", "screen light"), k("brightness kam karo", "brightness full karo")),
        T("settings_panel", J, "📶 Wi-Fi / Bluetooth panel", "Open the quick panel for wifi, bluetooth, internet, hotspot, location, airplane, display or sound.", listOf(e("which", "panel", "wifi", "bluetooth", "internet", "hotspot", "location", "airplane", "display", "sound"), b("on", "on/off wish")), S, H, false, "ph:{which} on karo", k("wifi", "bluetooth", "hotspot", "data", "location", "gps", "airplane", "flight mode"), k("wifi on karo", "bluetooth band karo")),
        T("phone_nav", J, "📱 Phone buttons", "Screenshot, home, back, recents, notifications, quick settings, lock screen, power menu.", listOf(e("action", "button", "screenshot", "home", "back", "recents", "notifications", "quick_settings", "lock", "power")), S, H, false, "ph:{action} karo", k("screenshot", "home", "back", "recent apps", "notification panel", "lock karo", "phone lock"), k("screenshot lo", "phone lock karo")),
        T("alarm", J, "⏰ Alarm", "Set an alarm at a time (or after N minutes).", listOf(P("time", "time", "e.g. 6:30 subah, 7 baje", true)), S, H, true, "ph:{time} ka alarm lagao", k("alarm", "jaga dena", "uthana", "अलार्म"), k("subah 6 baje ka alarm lagao", "10 minute baad alarm lagao")),
        T("timer", J, "⏲️ Timer", "Countdown timer.", listOf(i("minutes", "minutes", true)), S, H, true, "ph:{minutes} minute ka timer lagao", k("timer", "countdown", "टाइमर"), k("5 minute ka timer lagao", "2 minute ka timer")),
        T("dnd", J, "🔕 Do not disturb", "Do-not-disturb on/off.", listOf(b("on", "on/off")), S, H, true, "ph:dnd {on}", k("dnd", "do not disturb", "silent", "disturb mat"), k("dnd on karo", "do not disturb band karo")),
        T("open_app", J, "📲 Open app", "Open any installed app (Instagram, YouTube, camera, settings…).", listOf(s("name", "app name", true)), S, X, false, "ph:{name} kholo", k("kholo", "open", "khol", "chalu karo", "खोलो"), k("instagram kholo", "camera open karo")),
        T("youtube_play", J, "▶️ YouTube play", "Search YouTube and play the first result.", listOf(s("query", "what to play", true)), S, X, false, "ph:youtube pe {query} chalao", k("youtube pe chalao", "youtube pe lagao", "video chalao"), k("youtube pe carryminati ka video chalao", "youtube pe lofi chalao")),
        T("youtube_search", J, "🔎 YouTube search", "Find YouTube videos (title, channel, link) WITHOUT opening YouTube; returns a list to pick/copy/use in the next step.", listOf(s("query", "search words", true), i("count", "how many, default 3")), S, O, true, "n:youtube_search", k("youtube pe dhundo", "youtube pe search", "video dhundo", "videos dikhao"), k("youtube pe python tutorial dhundo", "youtube pe iphone review videos dhundo"), listOf("title", "url", "channel", "items")),
        T("tap", J, "👆 Tap", "Tap a button/text on the current screen.", listOf(s("text", "the visible text", true), b("long", "long press")), S, H, false, "ph:{text} pe tap karo", k("tap", "click", "dabao", "press"), k("subscribe pe tap karo", "send button dabao")),
        T("scroll", J, "📜 Scroll", "Scroll the current screen up or down.", listOf(e("direction", "direction", "down", "up")), S, H, false, "ph:scroll {direction} karo", k("scroll", "neeche", "upar", "skrol"), k("neeche scroll karo", "upar scroll karo")),
        T("swipe", J, "👉 Swipe", "Swipe left/right/up/down (next reel, next photo).", listOf(e("direction", "direction", "left", "right", "up", "down")), S, H, false, "ph:{direction} swipe karo", k("swipe", "agla reel", "next reel"), k("left swipe karo", "agli reel")),
        T("type_text", J, "⌨️ Type", "Type text into the focused box of the current app.", listOf(s("text", "what to type", true)), S, H, false, "ph:type {text}", k("type karo", "likho", "type"), k("type karo hello bhai", "search box mein likho mumbai")),
        T("screen_search", J, "🔍 Screen pe dhundo", "Find a word on the current screen.", listOf(s("text", "word", true)), S, H, false, "ph:screen pe {text} dhundo", k("screen pe dhundo", "screen mein search"), k("screen pe price dhundo", "screen mein naam dhundo")),
        T("read_screen", J, "🖥️ Screen padho", "Read/understand what is on the screen now and answer about it (OCR + AI).", listOf(s("question", "his question")), S, H, false, "ph:screen par kya hai {question}", k("screen par kya hai", "screen padh", "ye kya hai", "screen dekh"), k("screen par kya likha hai", "screen padh ke batao")),
        T("camera_look", J, "📷 Camera vision", "Look through the camera and answer (what is in front of me, read this text, count).", listOf(s("question", "his question")), S, SC, false, "ph:mere samne kya hai {question}", k("mere samne kya hai", "camera se dekh", "ye kya cheez hai", "camera"), k("mere samne kya hai", "camera se dekh ke batao ye kaunsa phool hai")),
        T("read_notifications", J, "🔔 Notifications padho", "Read out recent notifications / WhatsApp messages.", listOf(s("app", "app name, blank = all")), S, H, false, "ph:notifications padho", k("notification padho", "notifications", "kiska message aaya", "naye message"), k("meri notifications padho", "whatsapp pe kiska message aaya")),
        T("music_play", J, "🎵 Gaana bajao", "Play a song/artist/mood in Karen Music.", listOf(s("query", "song, artist or mood", true)), S, H, true, "ph:{query} gaana bajao", k("gaana", "song", "music", "bajao", "sunao", "गाना"), k("arijit singh ke gaane bajao", "koi romantic song chalao")),
        T("music_control", J, "⏯️ Music control", "Pause/resume/next/previous/stop the music.", listOf(e("action", "action", "pause", "play", "next", "previous", "stop")), S, H, true, "ph:gaana {action} karo", k("agla gaana", "next song", "pause", "gaana band", "ruk ja gaana"), k("agla gaana chalao", "gaana pause karo")),
        T("music_open", J, "🎧 Karen Music", "Open Karen Music (favourites, radio, phone songs).", emptyList(), S, SC, false, "open:music", k("music app", "jarvis music", "playlist", "favourite songs"), k("jarvis music kholo", "meri playlist dikhao")),
        T("lost_phone", J, "📍 Phone kho gaya", "Lost-phone mode (ring loud, location by SMS).", emptyList(), S, SC, true, "tb:lost_phone", k("phone kho gaya", "lost mode", "lost phone"), k("lost mode kholo", "phone kho gaya mode")),
        T("remote", J, "📡 Remote Karen", "Control this phone from another phone by SMS/WhatsApp (setup).", emptyList(), C, SC, false, "tb:remote", k("remote jarvis", "remote control", "dusre phone se"), k("remote jarvis kholo", "remote setup karo")),
        T("remote_schedule", J, "🕒 Scheduled messages", "Schedule a message/command for later.", emptyList(), S, SC, false, "open:remote_schedule", k("scheduled message", "schedule message", "baad mein bhejna"), k("scheduled messages kholo", "message schedule karna hai")),
        T("app_lock", J, "🔒 App lock", "Lock apps with PIN (changes need his confirmation).", listOf(s("app", "app to lock")), C, SC, false, "open:app_lock", k("app lock", "lock lagao", "app band karo pin"), k("app lock kholo", "whatsapp pe lock lagao")),
        T("files", J, "📁 Files", "Find his files (PDF, videos, photos, downloads).", listOf(s("query", "what file")), S, SC, false, "ph:files dikhao", k("files", "file", "downloads", "pdf dikhao", "documents"), k("meri files dikhao", "downloads kholo")),
        T("gallery", F, "🖼️ Creations gallery", "AI images / 3D models he made (Karen's creations).", emptyList(), S, SC, false, "ph:gallery kholo", k("gallery", "photos", "meri images"), k("gallery kholo", "jo images banayi wo dikhao")),
        T("dashboard", J, "📊 Dashboard", "Phone dashboard: storage, battery health, usage, data.", emptyList(), S, SC, false, "open:dashboard", k("dashboard", "phone report", "usage"), k("dashboard kholo", "phone ka dashboard")),
        T("power_tools", J, "⚡ Power tools", "Power Pack tools screen.", emptyList(), S, SC, false, "open:power", k("power pack", "power tools"), k("power pack kholo", "power tools dikhao")),
        T("permissions", J, "🔐 Permissions", "Check / grant Karen permissions.", emptyList(), S, SC, false, "open:permissions", k("permission", "permissions", "ijazat"), k("permissions kholo", "permission check karo")),
        T("telegram", J, "🤖 Telegram bot", "Set up / open the Karen Telegram bot.", emptyList(), C, SC, false, "tb:telegram", k("telegram", "bot"), k("telegram bot kholo", "telegram setup karo")),
        T("connect_apps", J, "🔗 Connect apps", "Connect WhatsApp/Drive/Calendar/YouTube/Gmail etc; list what is connected.", listOf(s("app", "app to connect")), S, SC, false, "ph:connect apps kholo", k("connect", "connected apps", "jodo", "link karo"), k("kaunse apps connected hain", "drive connect karo")),
        T("drive_save", J, "☁️ Drive save", "Save the last video/photo/file to Google Drive.", listOf(s("what", "what to save")), C, H, false, "ph:drive mein {what} save karo", k("drive mein save", "drive pe daalo", "backup"), k("drive mein meri video save karo", "last photo drive pe daalo")),
        T("calendar_today", J, "📆 Aaj ka schedule", "Read his calendar for today/tomorrow.", listOf(e("day", "which day", "today", "tomorrow")), S, H, false, "ph:{day} ka schedule batao", k("schedule", "calendar", "meetings", "aaj kya hai"), k("aaj ka schedule batao", "kal ki meetings kya hain")),
        T("calendar_add", J, "➕ Calendar event", "Add an event to his calendar.", listOf(s("title", "event", true), P("time", "time", "when", true)), S, H, false, "ph:{time} {title} calendar mein daalo", k("calendar mein daalo", "event add", "meeting add"), k("kal 5 baje doctor appointment calendar mein daalo", "calendar mein sunday party add karo")),
        T("yt_latest", F, "📺 Mera latest video", "His channel's latest YouTube video / channel stats.", emptyList(), S, H, false, "ph:mera latest video", k("mera latest video", "mera channel", "latest upload"), k("mera latest video kaunsa hai", "mere channel ka latest video")),
        T("mail_compose", J, "✉️ Email", "Write an email (opens Gmail with it filled; he taps send).", listOf(s("to", "email address or name", true), s("body", "what to write", true)), C, X, false, "ph:mail bhejo {to} ko {body}", k("mail", "email", "gmail"), k("boss ko mail karo kal chutti chahiye", "email likho")),
        T("memory_remember", J, "🧠 Yaad rakhna", "Remember a fact about him (on-device).", listOf(s("fact", "the fact", true)), S, H, false, "ph:yaad rakhna {fact}", k("yaad rakh", "yaad rakhna", "remember", "note kar le"), k("yaad rakhna meri car ka number 1234 hai", "yaad rakh mera birthday 5 may")),
        T("memory_recall", J, "🧠 Kya yaad hai", "What Karen remembers about him.", listOf(s("query", "what to look up")), S, H, false, "ph:kya yaad hai mere baare mein", k("kya yaad hai", "mere baare mein", "yaad hai kya"), k("tumhe mere baare mein kya yaad hai", "kya yaad hai")),
        T("memory_forget", J, "🧠 Bhool jao", "Forget something remembered.", listOf(s("what", "what to forget", true)), C, H, false, "ph:bhool jao {what}", k("bhool ja", "bhool jao", "forget", "mita do yaad"), k("meri car wali baat bhool jao", "sab bhool jao")),
        T("remind_at", J, "⏰ Yaad dilana", "Reminder at a time / after N minutes / daily: 'remind me at 6 to call mummy'.", listOf(P("time", "time", "when, his words (6 baje, 10 minute baad, kal subah 8)", true), s("text", "what to remind", true), e("repeat", "repeat", "none", "daily", "weekly")), S, H, true, "n:remind_at", k("yaad dila", "yaad dilana", "remind", "reminder", "याद दिला"), k("6 baje yaad dilana mummy ko call karna hai", "10 minute baad yaad dila chai band karni hai"), listOf("when", "text")),
        T("reminders_list", J, "📋 Mere reminders", "List his upcoming reminders.", emptyList(), S, H, true, "n:reminders_list", k("mere reminders", "reminders dikhao", "kya kya yaad dilana"), k("mere reminders batao", "kaun kaun se reminder lage hain")),
        T("reminder_cancel", J, "🗑️ Reminder hatao", "Cancel one reminder (by words) or all.", listOf(s("which", "which reminder, 'all' for all")), S, H, true, "n:reminder_cancel", k("reminder cancel", "reminder hatao", "reminder band"), k("mummy wala reminder hatao", "saare reminders cancel karo")),
        T("health_reminder", J, "💧 Health reminder", "Repeating water / eye-break / posture reminder every N minutes, or off.", listOf(e("kind", "kind", "water", "eyes", "posture", "off"), i("minutes", "every N minutes")), S, H, true, "ph:{kind} reminder har {minutes} minute", k("paani reminder", "water reminder", "eye break", "posture"), k("har ghante paani ka reminder lagao", "reminders band karo")),
        T("video_reminder", F, "🎬 Video reminder", "Reminder to make/post his daily video.", emptyList(), S, SC, false, "open:video_reminder", k("video reminder", "video banane ka reminder"), k("video reminder kholo", "roz video ka reminder")),
        T("note_save", J, "📝 Note", "Save a quick note (on-device list).", listOf(s("text", "note text", true)), S, H, true, "n:note_save", k("note", "note karo", "likh lo", "note bana"), k("note karo kal doodh lana hai", "ek note likh lo meeting 5 baje")),
        T("notes_list", J, "📝 Mere notes", "Read his saved notes.", emptyList(), S, H, false, "n:notes_list", k("mere notes", "notes padho", "notes dikhao"), k("mere notes padho", "kya kya note kiya hai")),
        T("wallpaper", J, "🖼️ Wallpaper", "Change wallpaper: ready category (anime, cars, nature, space, dark, minimal, superhero, trending) or an AI wallpaper from a description.", listOf(s("prompt", "described picture (AI)"), s("ready", "ready category"), e("target", "where", "home", "lock", "both")), S, H, false, "tb:wallpaper", k("wallpaper", "background", "वॉलपेपर"), k("anime wallpaper lagao", "wallpaper badlo")),
        T("live_wallpaper", J, "🌀 Live wallpaper", "Animated live wallpaper (hud, particles, clock, matrix, his video).", listOf(e("style", "style", "hud", "particles", "clock", "matrix", "video", "friday")), S, SC, false, "tb:live_wallpaper", k("live wallpaper", "moving wallpaper", "animated wallpaper"), k("live wallpaper lagao", "matrix wala live wallpaper")),
        T("wallpaper_3d", J, "🪟 3D wallpaper", "3D tilt wallpaper (parallax, arc reactor, planet).", listOf(e("style", "style", "parallax", "reactor", "planet"), s("prompt", "picture")), S, SC, false, "tb:wallpaper_3d", k("3d wallpaper", "tilt wallpaper"), k("3d wallpaper lagao", "arc reactor wala 3d wallpaper")),
        T("wallpaper_undo", J, "↩️ Pichla wallpaper", "Put the previous wallpaper back.", emptyList(), S, H, false, "tb:wallpaper_undo", k("pichla wallpaper", "wallpaper wapas", "purana wallpaper"), k("pichla wallpaper wapas lagao", "wallpaper undo karo")),
        T("voice_settings", J, "🎙️ Awaaz", "Karen voice: change voice, speed, natural/phone voice.", listOf(s("voice", "voice wish"), s("speed", "faster/slower")), S, H, false, "ph:awaaz {voice} {speed}", k("awaaz badlo", "voice change", "tez bolo", "dheere bolo", "voices"), k("dheere bolo", "jarvis ki awaaz badlo")),
        T("look", J, "🎨 Look / theme", "App look: dark/light theme, colours.", listOf(P("what", "enum", "theme", true, listOf("dark", "light"))), S, SC, false, "ph:app {what} karo", k("theme", "dark mode", "light mode", "look", "rang"), k("app dark karo", "theme badlo")),
        T("hud", J, "🌀 HUD overlay", "HUD overlay style / floating dot settings.", emptyList(), S, SC, false, "open:hud", k("hud", "overlay", "floating"), k("hud kholo", "overlay settings")),
        T("character", J, "🧍 Character", "3D character / face settings.", emptyList(), S, SC, false, "open:character", k("character", "face", "avatar"), k("character settings kholo", "face badlo")),
        T("gestures", J, "👏 Gestures", "Clap / shake / gesture triggers.", emptyList(), S, SC, false, "open:gestures", k("gesture", "clap", "taali", "shake"), k("gestures kholo", "taali wala setting")),
        T("modes", J, "🎛️ Modes", "Modes screen: coding/chill/work/shoot/sleep/game + his own modes (on/off/edit).", emptyList(), S, SC, false, "open:modes", k("modes", "modes screen", "saare modes"), k("modes kholo", "saare modes dikhao")),   // v1.56
        T("persona_switch", J, "🔀 Persona", "Switch to Karen.", listOf(e("who", "persona", "jarvis", "friday", "edith")), S, H, true, "ph:{who} se baat karo", k("friday", "edith", "isha", "jarvis", "switch"), k("friday se baat karo", "isha ko bulao", "edith ko bulao")),
        T("self_check", J, "🩺 Self-check", "Check every feature + the hands-free readiness score (assistant, overlay, accessibility, battery).", emptyList(), S, SC, false, "tb:self_check", k("self check", "check karo", "sab theek hai", "readiness"), k("self check karo", "hands free ready hai kya")),
        T("wake_test", J, "🎙️ Wake test", "Wake word test screen.", emptyList(), S, SC, false, "tb:wake_test", k("wake test", "wake word test"), k("wake test kholo", "jarvis wake word check")),
        T("default_assistant", J, "🟣 Default assistant", "Make Karen the phone's default digital assistant (long-press home / corner swipe).", emptyList(), S, SC, false, "n:default_assistant", k("default assistant", "assistant banao", "digital assistant", "power button"), k("jarvis ko default assistant banao", "default assistant set karo")),
        T("settings", J, "⚙️ Settings", "Karen settings.", emptyList(), S, SC, false, "open:settings_full", k("settings", "setting"), k("settings kholo", "jarvis ki settings")),
        T("ai_brain", J, "🧠 AI Brain", "AI providers/keys (Gemini, Groq, OpenRouter…), order, usage.", emptyList(), S, SC, false, "open:ai_brain", k("ai brain", "api key", "groq", "provider"), k("ai brain kholo", "api key daalni hai")),
        T("profile", J, "🙋 Profile", "His profile / name / greeting.", emptyList(), S, SC, false, "open:profile", k("profile", "mera naam", "greeting"), k("profile kholo", "greeting badlo")),
        T("listen_stop", J, "🤫 Ruk jao / so jao", "Stop talking / stop the current job / stop listening.", emptyList(), S, H, true, "ph:ruk jao", k("ruk ja", "ruko", "chup", "stop", "so ja", "band karo"), k("ruk jao", "chup ho jao")),
        T("clear_chat", J, "🧹 Chat saaf", "Clear the chat log.", emptyList(), S, H, false, "ph:chat clear karo", k("chat clear", "chat saaf", "history hatao"), k("chat clear karo", "chat saaf karo")),
        T("help", J, "💡 Help", "What Karen can do (intro/about).", emptyList(), S, SC, false, "open:intro", k("help", "kya kar sakte", "madad", "about"), k("tum kya kya kar sakte ho", "help")),
        // ---------------- AI / docs / web
        T("chat", J, "💬 Baat", "Normal conversation / general knowledge / advice.", listOf(s("query", "his question")), S, H, true, "n:chat", k("kaun", "kya hai", "kaise", "kyun", "batao", "samjhao"), k("black hole kya hota hai", "mujhe motivation do")),
        T("pdf_chat", J, "📄 PDF se baat", "Ask questions from a PDF/notes/Word doc/web page; summary.", listOf(s("question", "his question"), P("url", "url", "document link")), S, SC, false, "tb:pdf_chat", k("pdf", "document", "notes se", "doc"), k("is pdf ka summary do", "pdf se baat karni hai")),
        T("browser", J, "🌐 Karen Browser", "Open a website in Karen's own browser.", listOf(P("url", "url", "website or search words")), S, SC, false, "tb:browser", k("browser", "website kholo", "site"), k("browser mein amazon kholo", "jarvis browser kholo")),
        T("browser_agent", J, "🕹️ Browser agent", "Karen operates the browser: shop search with price limit, compare, fill forms (asks before buy; never passwords).", listOf(s("task", "task", true)), S, SC, false, "tb:browser_agent", k("flipkart pe", "amazon pe", "dhoond ke do", "under", "sasta"), k("flipkart pe 15000 ke andar phone dhundo", "amazon pe earbuds compare karo")),
        T("page_summary", J, "📰 Page summary", "Summary of the page open in Karen Browser.", emptyList(), S, SC, false, "tb:page_summary", k("page summary", "is page ka"), k("is page ka summary do", "page samjhao")),
        T("image_gen", F, "🖼️ Image banao", "Generate an AI image from a description (saved to gallery).", listOf(s("prompt", "what to draw", true)), S, H, false, "ph:image banao {prompt}", k("image banao", "photo banao", "tasveer", "picture banao", "drawing"), k("ek sher ki image banao", "space mein astronaut ki photo banao")),
        T("image_ask", J, "📷 Photo se poocho", "Ask about a photo from the gallery.", listOf(s("question", "question")), S, SC, false, "ph:photo se poocho {question}", k("photo se poocho", "is photo mein", "image ask"), k("photo se poocho ye kya hai", "gallery ki photo mein kya hai")),
        T("model3d", F, "🧊 3D model", "Make a 3D model of a thing.", listOf(s("subject", "what", true)), S, SC, false, "ph:3d model of {subject}", k("3d model", "3d mein"), k("car ka 3d model banao", "3d model banao robot ka")),
        T("scene3d", F, "🎬 3D scene", "Make a 3D scene / scene video.", listOf(s("query", "scene", true)), S, SC, false, "tb:scene3d", k("3d scene", "scene banao"), k("ek 3d room scene banao", "3d scene banao jungle ka")),
        T("mcu_hub", J, "🤖 AI team hub", "MCU hub: Karen roles, AI creator, voice chat, agent.", listOf(e("which", "which screen", "hub", "roles", "ai_creator", "voice_chat", "agent")), S, SC, false, "open:mcu_hub", k("mcu", "ai team", "roles", "voice chat", "ai creator"), k("ai team kholo", "voice chat kholo")),
        // ---------------- FRIDAY (creator)
        T("auto_edit", F, "✂️ Auto edit", "Edit one video automatically (jump cuts, captions, zooms, music, reference style).", listOf(s("style", "style/reference")), S, SC, false, "tb:auto_edit", k("video edit", "auto edit", "edit kar", "jump cut", "captions"), k("friday ye video edit karo", "meri video auto edit kar")),
        T("edit_anything", F, "🎞️ Edit Anything", "Up to 10 clips/photos into one reel.", emptyList(), S, SC, false, "tb:edit_anything", k("edit anything", "reel banao clips se", "multi clip"), k("edit anything kholo", "5 clips se reel banao")),
        T("studio", F, "🎛️ Studio", "Pro editing studio / Karen studio / timeline.", listOf(e("which", "which", "studio", "friday_studio", "creator_desk")), S, SC, false, "open:studio", k("studio", "timeline", "editing studio", "creator desk"), k("studio kholo", "editing studio mein khol")),
        T("my_videos", F, "📼 Meri videos", "Videos Karen made; open the last one.", emptyList(), S, SC, false, "open:videos", k("meri videos", "last video", "edited videos"), k("meri videos dikhao", "last video kholo")),
        T("video_pack", F, "🧾 Video pack", "Title, description, hashtags, hook, script for a YouTube video — spoken + copied, no screen.", listOf(s("topic", "video topic", true)), S, H, false, "n:video_pack", k("title", "hashtags", "description", "video pack", "caption", "seo"), k("cricket video ke liye title aur hashtags do", "mere vlog ka description likho"), listOf("title", "text")),
        T("insta_pack", F, "📸 Insta pack", "Instagram caption + hashtags + carousel ideas for a topic — spoken + copied.", listOf(s("topic", "post topic", true)), S, H, false, "n:insta_pack", k("insta caption", "instagram caption", "insta pack", "reel caption", "carousel"), k("gym reel ka insta caption do", "instagram ke liye hashtags do travel post")),
        T("comment_reply", F, "💬 Comment reply", "Write replies to comments on his videos.", listOf(s("comment", "the comment")), S, SC, false, "tb:comment_reply", k("comment reply", "comment ka jawab"), k("comment reply kholo", "is comment ka reply likho")),
        T("content_calendar", F, "📅 Content calendar", "Weekly posting plan.", emptyList(), S, SC, false, "tb:content_calendar", k("content calendar", "posting plan", "content plan"), k("content calendar banao", "is hafte ka posting plan")),
        T("post_schedule", F, "📤 Post schedule", "Schedule a video to post on YouTube Shorts / Instagram Reels at a date+time.", listOf(P("when", "time", "date/time", true), e("platform", "where", "youtube", "instagram", "both")), C, H, false, "tb:post_schedule", k("post schedule", "post karo", "upload karo", "daal dena"), k("kal 6 baje ye video instagram pe post karo", "shorts pe shaam 7 baje upload schedule karo")),
        T("post_queue", F, "🗓️ Post queue", "Read out upcoming scheduled posts and the posted/failed log.", emptyList(), S, H, false, "n:post_queue", k("post queue", "scheduled posts", "kya kya post", "post list"), k("post queue mein kya hai", "kaun si post scheduled hai")),
        T("autopilot", F, "🤖 Auto-Pilot", "Daily: next video from his Drive folder → edit → post.", listOf(P("url", "url", "Drive folder link"), P("when", "time", "daily time")), C, SC, false, "tb:autopilot", k("autopilot", "auto pilot", "roz post"), k("autopilot on karo", "roz 7 baje drive se video post karo")),
        T("channel_report", F, "📈 Channel report", "His channel report / growth tips.", emptyList(), S, H, false, "ph:channel report do", k("channel report", "channel analysis", "growth"), k("mere channel ki report do", "channel report")),
        T("link_summary", J, "🔗 Link summary", "Summarise a YouTube/article/reel link.", listOf(P("url", "url", "the link", true)), S, H, false, "tb:link_summary", k("summary", "is link", "is video ka summary"), k("is video ka summary do", "is link mein kya hai")),
        T("link_points", J, "🔗 Key points", "Key points + timestamps of a YouTube video.", listOf(P("url", "url", "the link", true)), S, H, false, "tb:link_points", k("key points", "timestamps", "main points"), k("is video ke main points", "timestamps ke saath points do")),
        T("link_caption", F, "🔗 Link details", "Title, caption, description, channel of a link.", listOf(P("url", "url", "the link", true)), S, H, false, "tb:link_caption", k("is video ka title", "caption kya hai", "details"), k("is reel ka caption kya hai", "is video ka title batao")),
        T("link_script", F, "🔗 Script like this", "Write a script/hook like this video.", listOf(P("url", "url", "the link", true)), S, H, false, "tb:link_script", k("aisa script", "script likho is jaisa", "hook"), k("is video jaisa script likho", "iska hook breakdown")),
        T("link_reference", F, "🔗 Edit reference", "Use this video as the style reference for his next edit.", listOf(P("url", "url", "the link", true)), S, H, false, "tb:link_reference", k("reference", "is style mein edit", "isse reference"), k("isse reference le ke edit karo", "is style mein edit karna")),
        // ---------------- EDITH (coder / maker)
        T("edith_code", E, "💻 Karen web coder", "Build a website / web app / game (Karen projects, runs in the background under Karen).", listOf(s("request", "what to build", true)), S, SC, false, "tb:edith_code", k("website banao", "game banao", "web app", "portfolio"), k("isha mere liye portfolio website banao", "edith mere liye portfolio website banao", "ek snake game banao")),
        T("code_studio", E, "💻 Code Studio", "Any-language coding workspace; run Python; explain errors.", listOf(s("language", "language"), s("request", "what to build")), S, SC, false, "tb:code_studio", k("code studio", "python code", "c++", "program likho"), k("python mein calculator ka code likho", "code studio kholo")),
        T("site_publish", E, "🚀 Website publish", "Put his Karen-built website live on the internet (free link).", emptyList(), C, SC, false, "tb:site_publish", k("publish", "live karo", "website live"), k("meri website live karo", "site publish karo")),
        T("design", E, "🤖 Gadget designer", "Design a robot/gadget/electronics project in 3D with wiring, code and parts.", listOf(s("idea", "what to design", true)), S, SC, false, "tb:design", k("robot", "arduino", "gadget", "design banao", "esp32"), k("smart dustbin design karo", "line follower robot banao")),
        T("design_picker", E, "🗂️ Saare designs", "List of ready designs.", emptyList(), S, SC, false, "tb:design_picker", k("saare designs", "ready designs"), k("saare designs dikhao", "designs list")),
        T("app_build", E, "📱 App Builder", "Build an Android app with Karen (AI or ready template) in Java/Kotlin/Compose with the Design Kit, then open in CodeAssist.", listOf(s("request", "what app", true), e("stack", "language", "java", "kotlin", "compose", "auto"), e("palette", "colour", "ocean", "sunset", "mint", "purple", "dark")), S, SC, false, "ph:{request} app banao {stack}", k("app banao", "android app", "application banao", "apk"), k("ek calculator app banao", "kotlin mein todo app banao"), listOf("project")),
        T("app_mix", E, "🧩 App Mixer", "Build an Android app WITHOUT AI from feature blocks (notes, timer, quiz, calc, torch, camera, login, list, settings, tabs…) — fully in background, ready for CodeAssist.", listOf(s("blocks", "features in his words", true), e("stack", "language", "java", "kotlin", "compose"), s("name", "app name")), S, H, false, "n:app_mix", k("bina ai", "bina key", "mixer", "app mixer"), k("bina AI ke notes aur timer wala app banao", "app mixer se quiz aur calculator app"), listOf("project")),
        T("app_edit", E, "✏️ App badlo", "Change his current Karen app (add a button, dark mode, new screen…).", listOf(s("change", "the change", true)), S, SC, false, "ph:is app mein {change}", k("is app mein", "app mein add", "app badlo"), k("is app mein dark mode add karo", "app mein ek login screen daalo")),
        T("app_fix", E, "🛠️ App error fix", "Fix the build error of his current app.", emptyList(), S, SC, false, "ph:app ka error theek karo", k("error theek", "build error", "fix karo"), k("app ka error theek karo", "build fail ho gaya fix karo")),
        T("app_list", E, "📂 Mere apps", "His Karen Android app projects.", emptyList(), S, SC, false, "ph:mere apps dikhao", k("mere apps", "my apps", "projects"), k("mere apps dikhao", "mere app projects")),
        T("app_send", E, "📤 CodeAssist mein bhejo", "Send the current app to CodeAssist again.", emptyList(), S, X, false, "ph:app codeassist mein bhejo", k("codeassist", "code assist mein"), k("app codeassist mein bhejo", "codeassist mein kholo")),
        T("app_undo", E, "↩️ App undo", "Undo the last change to his app.", emptyList(), S, H, false, "ph:app ka pichla version wapas karo", k("app undo", "pichla version"), k("app ka pichla version wapas", "app undo karo")),
        T("app_explain", E, "📖 Code samjhao", "Explain his app's code.", emptyList(), S, SC, false, "ph:app ka code samjhao", k("code samjhao", "explain code"), k("app ka code samjhao", "ye code kaise kaam karta hai")),
        T("app_templates", E, "📦 Ready apps", "List of ready app templates.", emptyList(), S, SC, false, "ph:ready apps dikhao", k("ready apps", "templates"), k("ready apps dikhao", "kaunse templates hain")),
        T("ui_polish", E, "✨ UI sudhaaro", "Restyle his current app with the Karen Design Kit.", emptyList(), S, SC, false, "ph:app ka ui sudhaaro", k("ui sudhaaro", "design acha karo", "ui better"), k("app ka ui sudhaaro", "is app ka design acha karo")),
        T("code_snippet", E, "📚 Code Library", "Find a ready code snippet (149: Java/Kotlin/Compose/XML) — explains, copies, or adds it to his current app.", listOf(s("query", "what code", true), e("lang", "language", "java", "kotlin", "compose", "xml"), e("action", "what to do", "speak", "copy", "add_to_project")), S, H, false, "n:code_snippet", k("ka code", "snippet", "code library", "code do"), k("kotlin mein toast ka code do", "recyclerview ka code copy karo"), listOf("code", "title")),
        T("edith_ai_apps", E, "🤖 Karen AI apps", "Karen's ready AI mini apps.", emptyList(), S, SC, false, "open:edith_ai_apps", k("ai apps", "isha apps", "edith apps"), k("isha ke ai apps kholo", "edith ke ai apps kholo", "ai apps dikhao")),
        T("tab_build", E, "🟢 Tab se banwao", "Ask Tab on WhatsApp to build this app as an APK (he taps send).", listOf(s("idea", "the app", true)), C, X, false, "ph:tab se banwao {idea}", k("tab se banwao", "tab ko bolo"), k("tab se banwao ek game app", "ye app tab se banwa do")),
        // ---------------- hands-free utilities (v1.45)
        T("clipboard_copy", J, "📋 Copy", "Copy text (or the last result / a field of a previous step) to the clipboard.", listOf(s("text", "text to copy, blank = last result")), S, H, false, "n:clipboard_copy", k("copy", "copy karo", "copy kar lo", "कॉपी"), k("ye copy karo", "title copy karo"), listOf("text")),
        T("clipboard_read", J, "📋 Clipboard padho", "Read what is copied.", emptyList(), S, H, false, "n:clipboard_read", k("clipboard", "kya copy kiya", "paste"), k("clipboard mein kya hai", "jo copy kiya wo padho"), listOf("text")),
        T("share_text", J, "📤 Share", "Share the last result (or text) to any app / WhatsApp.", listOf(s("text", "blank = last result"), s("app", "app, blank = chooser")), C, X, false, "n:share_text", k("share karo", "share", "bhej do ise", "शेयर"), k("ye share karo", "isko whatsapp pe share karo")),
        T("last_result", J, "🔁 Last result", "Repeat / show the last answer ('wo dobara bolo').", emptyList(), S, H, true, "n:last_result", k("dobara bolo", "phir se bolo", "repeat", "last result", "kya bola tha"), k("wo dobara bolo", "last result kya tha"), listOf("text")),
        T("open_screen", J, "🧭 Screen kholo", "Open any Karen screen by name (last resort).", listOf(s("name", "screen name", true)), S, SC, false, "tb:open_screen", k("screen kholo", "khol"), k("settings screen kholo", "about kholo"))
    ))

    private val byIdMap: Map<String, T> by lazy { ALL.associateBy { it.id } }
    fun byId(id: String): T? = byIdMap[id]
    val ids: List<String> get() = ALL.map { it.id }

    // ------------------------------------------------------------------ schemas (one source for every provider)
    private fun jsonType(p: P) = when (p.type) { "integer" -> "integer"; "boolean" -> "boolean"; else -> "string" }
    /** JSON-schema `parameters` (OpenAI / JSON-mode shape, lower-case types). */
    fun schema(t: T): JSONObject {
        val props = JSONObject(); val req = JSONArray()
        for (p in t.params) {
            val o = JSONObject().put("type", jsonType(p)).put("description", p.desc)
            if (p.enum.isNotEmpty()) o.put("enum", JSONArray(p.enum))
            props.put(p.name, o); if (p.required) req.put(p.name)
        }
        return JSONObject().put("type", "object").put("properties", props).also { if (req.length() > 0) it.put("required", req) }
    }
    /** Gemini wants upper-case OpenAPI types. */
    fun geminiSchema(t: T): JSONObject {
        val props = JSONObject(); val req = JSONArray()
        for (p in t.params) {
            val o = JSONObject().put("type", jsonType(p).uppercase(Locale.ROOT)).put("description", p.desc)
            if (p.enum.isNotEmpty()) o.put("enum", JSONArray(p.enum))
            props.put(p.name, o); if (p.required) req.put(p.name)
        }
        return JSONObject().put("type", "OBJECT").put("properties", props).also { if (req.length() > 0) it.put("required", req) }
    }
    fun llmDesc(t: T): String = t.title.replace(Regex("^\\S+\\s"), "") + ": " + t.desc +
        (if (t.risk == Risk.CONFIRM) " (Karen asks him Haan/Nahi first.)" else "") + " Example: \"" + t.examples.first() + "\""

    // ------------------------------------------------------------------ args
    /** Type-checks / coerces args against the schema. Returns (clean args, problem or null). */
    fun validate(t: T, args: Map<String, String>): Pair<Map<String, String>, String?> {
        val out = LinkedHashMap<String, String>()
        for ((k0, v0) in args) {
            if (k0.startsWith("_")) { out[k0] = v0; continue }   // internal (e.g. _phrase = typo-fixed words for the old chain)
            val p = t.param(k0) ?: continue
            var v = v0.trim()
            when (p.type) {
                "integer" -> { val n = Regex("-?\\d+").find(v)?.value; if (n == null) { if (v.isNotBlank() && p.required) return out to "${p.name} number hona chahiye"; continue }; v = n }
                "boolean" -> v = when (v.lowercase(Locale.ROOT)) { "true", "on", "yes", "haan", "1", "chalu", "video" -> "true"; "false", "off", "no", "nahi", "0", "band" -> "false"; else -> if (v.isBlank()) continue else v }
                "enum" -> { val m = p.enum.firstOrNull { it.equals(v, true) } ?: p.enum.firstOrNull { v.lowercase(Locale.ROOT).contains(it) }; if (m == null) { if (v.isNotBlank()) continue else continue }; v = m }
            }
            if (v.isNotBlank()) out[p.name] = v
        }
        val miss = t.params.filter { it.required && out[it.name].isNullOrBlank() }.map { it.name }
        return out to (if (miss.isEmpty()) null else "missing: " + miss.joinToString(","))
    }

    /** Fills a ph: template: "{contact} ko call karo". Booleans become Hinglish words. */
    fun fill(t: T, args: Map<String, String>): String {
        args["_phrase"]?.let { return it }
        special(t.id, args)?.let { return it }
        var s = t.exec.substringAfter(':')
        for (p in t.params) {
            val v = args[p.name].orEmpty()
            val w = when {
                p.type == "boolean" && p.name == "video" -> if (v == "true") "video" else ""
                p.type == "boolean" -> if (v == "false") "band karo" else if (v == "true") "on karo" else ""
                p.type == "enum" && p.name == "day" -> if (v == "tomorrow") "kal" else "aaj"
                else -> v
            }
            s = s.replace("{${p.name}}", w)
        }
        return s.replace(Regex("\\s+"), " ").trim()
    }

    /** Phrases the old command parser is known to understand (checked in V145Test.canonicalPhrasesRunInOldChain). */
    private fun special(id: String, a: Map<String, String>): String? = when (id) {
        "volume", "brightness" -> { val w = if (id == "volume") "volume" else "brightness"; val pct = a["percent"]
            if (!pct.isNullOrBlank()) "$w $pct percent karo" else "$w " + when (a["op"]) { "down", "min" -> "kam"; "max" -> "full"; "mute" -> "mute"; "unmute" -> "unmute"; "auto" -> "auto"; else -> if (id == "volume") "badhao" else "full" } + " karo" }
        "music_control" -> when (a["action"]) { "next" -> "gaana next karo"; "previous" -> "pichla gaana chalao"; "stop" -> "gaana band karo"; else -> "gaana pause karo" }
        "phone_nav" -> when (a["action"]) { "back" -> "back jao"; "recents" -> "recents kholo"; "notifications" -> "notifications kholo"; "quick_settings" -> "quick settings kholo"; "lock" -> "phone lock karo"; "home" -> "home karo"; else -> "screenshot lo" }
        "health_reminder" -> if (a["kind"] == "off") "reminders band karo" else "${a["kind"] ?: "water"} reminder har ${a["minutes"] ?: "60"} minute"
        "app_build" -> { val r = a["request"].orEmpty(); (if (Regex("(?i)\\bapp\\b").containsMatchIn(r)) "$r banao" else "$r app banao") + (a["stack"]?.takeIf { it != "auto" }?.let { " $it mein" } ?: "") }
        else -> null
    }

    // ------------------------------------------------------------------ completeness maps
    /** Every v1.24 home destination → the tool that reaches it (dedicated tool or open_screen). */
    fun toolForDest(dest: String): String = when (dest) {
        "mcu_hub", "roles", "karen_os", "ai_creator", "voice_chat", "agent" -> "mcu_hub"
        "pdf_chat" -> "pdf_chat"; "browser" -> "browser"; "memory" -> "memory_recall"; "music" -> "music_open"
        "friday_studio", "studio", "creator_desk" -> "studio"; "edit_anything" -> "edit_anything"; "auto_edit" -> "auto_edit"; "videos" -> "my_videos"
        "video_pack" -> "video_pack"; "insta_pack" -> "insta_pack"; "calendar" -> "content_calendar"; "post_scheduler" -> "post_queue"; "autopilot" -> "autopilot"
        "comment_reply" -> "comment_reply"; "scene3d" -> "scene3d"; "gallery" -> "gallery"; "image_ask" -> "image_ask"
        "edith" -> "edith_code"; "designer" -> "design_picker"; "app_builder" -> "app_build"; "code_studio" -> "code_studio"; "edith_ai_apps" -> "edith_ai_apps"
        "connect_apps" -> "connect_apps"; "telegram" -> "telegram"; "remote" -> "remote"; "remote_schedule" -> "remote_schedule"; "remote_lost" -> "lost_phone"
        "power" -> "power_tools"; "app_lock" -> "app_lock"; "dashboard" -> "dashboard"; "files" -> "files"; "permissions" -> "permissions"
        "trip" -> "trip"; "radar" -> "radar"; "trips" -> "trips_list"; "watch_later" -> "watch_later"; "rates" -> "rates"; "cricket" -> "cricket_score"; "weather" -> "weather"; "news" -> "news"
        "video_reminder" -> "video_reminder"; "reminders" -> "health_reminder"; "profile", "greeting" -> "profile"
        "bhasha" -> "set_language"; "ai_brain" -> "ai_brain"; "settings_full" -> "settings"; "voices" -> "voice_settings"; "character" -> "character"
        "hud" -> "hud"; "gestures" -> "gestures"; "modes" -> "modes"; "wallpaper" -> "wallpaper"; "look" -> "look"
        "wake_test" -> "wake_test"; "self_check" -> "self_check"; "editor_test" -> "open_screen"; "intro", "about" -> "help"
        "idea_lab" -> "idea_plan"; "code_library" -> "code_snippet"; "video_hub" -> "auto_edit"; "ai_edit" -> "image_gen"; "yt_connect" -> "channel_report"; "tools" -> "help"   // v1.62
        else -> "open_screen"
    }
    /** Every v1.28 ToolBook tool → registry tool. */
    fun toolForBook(id: String): String = when (id) {
        "phone_command" -> "open_app"; "music" -> "music_play"; "image" -> "image_gen"; else -> id
    }
    /** Every CommandParser command → registry tool. */
    fun toolForCmd(c: Cmd): String = when (c) {
        is Cmd.RemoteToggle -> "remote"; is Cmd.RemoteWaSummary -> "read_notifications"; is Cmd.Trip -> "trip"; is Cmd.SelfCheck -> "self_check"; is Cmd.Rates -> "rates"
        is Cmd.OpenApp -> HomeRegistry.find(c.name)?.let { toolForDest(it.id) }?.takeIf { it != "open_screen" } ?: "open_app"
        is Cmd.Call -> "call"; is Cmd.WaCall -> "wa_call"; is Cmd.WaMessage -> "wa_message"; is Cmd.Torch -> "torch"; is Cmd.Volume -> "volume"; is Cmd.Brightness -> "brightness"
        is Cmd.Panel -> "settings_panel"; is Cmd.Global -> "phone_nav"; is Cmd.Time -> "time_now"; is Cmd.Date -> "date_today"; is Cmd.Battery -> "battery"
        is Cmd.Alarm -> "alarm"; is Cmd.Timer -> "timer"; is Cmd.Weather -> "weather"; is Cmd.News -> "news"; is Cmd.YouTube -> "youtube_play"; is Cmd.WebSearch -> "web_search"
        is Cmd.Tap -> "tap"; is Cmd.Scroll -> "scroll"; is Cmd.Swipe -> "swipe"; is Cmd.Type -> "type_text"; is Cmd.ScreenSearch -> "screen_search"; is Cmd.ReadScreen -> "read_screen"
        is Cmd.CameraLook -> "camera_look"; is Cmd.Edit -> "type_text"; is Cmd.Stop, is Cmd.Sleep -> "listen_stop"; is Cmd.ClearChat -> "clear_chat"; is Cmd.Empty -> "chat"
        is Cmd.Remember -> "memory_remember"; is Cmd.Recall -> "memory_recall"; is Cmd.Forget -> "memory_forget"; is Cmd.Maths -> "calculate"; is Cmd.DeviceInfo -> "device_info"
        is Cmd.ImageAsk -> if (c.camera) "camera_look" else "image_ask"; is Cmd.Ai -> "chat"; is Cmd.GenImage -> "image_gen"; is Cmd.Gen3D -> "model3d"; is Cmd.SceneMake, is Cmd.SceneVideo -> "scene3d"
        is Cmd.SendLast -> "share_text"; is Cmd.Gallery -> "gallery"; is Cmd.FaceMode -> "character"; is Cmd.Parts3D -> "model3d"; is Cmd.VoiceSet -> "voice_settings"
        is Cmd.Persona -> "persona_switch"; is Cmd.Edith -> "edith_code"; is Cmd.AutoEdit, is Cmd.AutoEditRef -> "auto_edit"; is Cmd.VideoMeta -> "video_pack"; is Cmd.ChannelReport -> "channel_report"
        is Cmd.Power -> when (c.op) { "applock" -> "app_lock"; "dnd" -> "dnd"; "files" -> "files"; "music" -> "music_control"; "remind" -> "health_reminder"; "read_notifs" -> "read_notifications"
            "screen_ai" -> "read_screen"; "videos" -> "my_videos"; "voices" -> "voice_settings"; "wallpaper" -> "wallpaper"; "dashboard" -> "dashboard"; "gestures" -> "gestures"; "hud" -> "hud"
            "char" -> "character"; "power" -> "power_tools"; else -> "power_tools" }
        else -> cmdExtra(c)
    }
    /** Commands added after v1.21 that are not in the list above → by class name (kept total so the completeness test catches new ones). */
    private fun cmdExtra(c: Cmd): String {
        val n = c.javaClass.simpleName.lowercase(Locale.ROOT)
        return ALL.firstOrNull { it.id == n }?.id ?: when {
            n.contains("wallpaper") -> "wallpaper"; n.contains("music") || n.contains("song") -> "music_play"; n.contains("trip") -> "trips_list"
            n.contains("remote") -> "remote"; n.contains("post") -> "post_schedule"; n.contains("design") -> "design"; n.contains("radar") -> "radar"
            n.contains("lang") -> "set_language"; n.contains("video") -> "my_videos"; n.contains("lock") -> "app_lock"; n.contains("telegram") -> "telegram"
            else -> "open_screen"
        }
    }
}
