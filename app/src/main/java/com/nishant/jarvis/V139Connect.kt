package com.nishant.jarvis

import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

/**
 * v1.39 "Connect apps" (Nishant, Oct 31 6:20 AM: "apne tools like WhatsApp, Drive, Google, Canva … connect kar saku jaise ChatGPT se kar sakte hai").
 * Pure Kotlin (unit-tested in V139Test): the connector registry with honest statuses, the voice grammar ("WhatsApp connect karo",
 * "kaunse apps connected hain", "Drive mein meri video save kar", "kal ka schedule batao", "mera latest video kaunsa hai"…), the YouTube
 * RSS parser + channel-id resolver, Drive (Storage Access Framework) folder logic, the calendar range / new-event builder and the
 * WhatsApp / share intent specs. No passwords anywhere: Android's own pickers, permissions and share sheets do the connecting.
 */
object Connectors {
    enum class Need(val label: String) {
        APP("app install ho"), NOTIF("Notification access"), A11Y("Accessibility (screen padhna / send tap)"), FOLDER("Drive folder chuno"),
        CALENDAR("Calendar permission"), CONTACTS("Contacts permission"), CHANNEL("YouTube channel")
    }
    enum class Status(val label: String, val emoji: String) { CONNECTED("Connected", "✅"), NEEDS_SETUP("Needs setup", "⚙️"), NOT_CONNECTED("Not connected", "⚪"), ADVANCED("Coming later", "🔒") }

    /** [must] = without these it can't work at all; [nice] = extra powers (missing → "Needs setup" with what to turn on). */
    data class C(val id: String, val name: String, val emoji: String, val pkgs: List<String>, val can: List<String>, val must: Set<Need>, val nice: Set<Need>,
                 val keys: List<String>, val honest: String = "", val advanced: Boolean = false)

    val ALL: List<C> = listOf(
        C("whatsapp", "WhatsApp", "💬", listOf("com.whatsapp", "com.whatsapp.w4b"),
            listOf("\"Rahul ko WhatsApp pe bol main 5 min mein aa raha\" — bhejne se pehle poochega", "\"WhatsApp pe kya aaya\" — naye messages padh ke sunayega", "Chat kholna, photo/video/poster bhejna"),
            setOf(Need.APP), setOf(Need.NOTIF, Need.A11Y, Need.CONTACTS), listOf("whatsapp", "whats app", "watsapp", "whatsap", "वॉट्सऐप", "व्हाट्सएप", "व्हाट्सऐप"),
            "Messages sirf tumhare confirm karne pe jaate hain (ya jis contact ke liye Auto-send ON karo)."),
        C("drive", "Google Drive", "📁", listOf("com.google.android.apps.docs"),
            listOf("\"Drive mein meri video save kar\" — edited video / poster / photo Drive pe", "\"Drive se notes.pdf khol\"", "\"Drive mein kya hai\" — chune hue folder ki files"),
            setOf(Need.APP), setOf(Need.FOLDER), listOf("drive", "google drive", "gdrive", "ड्राइव", "ड्राइव"),
            "Bina login: Android ka file picker. Kuch phones pe Drive folder picker mein select nahi hota — tab save Drive ke 'Upload' se (1 tap) aur khol picker se."),
        C("calendar", "Google Calendar", "📅", listOf("com.google.android.calendar", "com.samsung.android.calendar"),
            listOf("\"Kal ka schedule batao\"", "\"Meeting add karo 5 baje\" — tum Save dabao", "\"Aaj kya plan hai\""),
            setOf(Need.CALENDAR), emptySet(), listOf("calendar", "calender", "google calendar", "कैलेंडर", "schedule"),
            "Phone ka calendar (tumhare Google account se sync) padhta hai."),
        C("contacts", "Contacts", "👥", listOf("com.google.android.contacts", "com.samsung.android.app.contacts"),
            listOf("Naam se call / WhatsApp", "\"Rahul ka number kya hai\""),
            setOf(Need.CONTACTS), emptySet(), listOf("contacts", "contact", "contact list", "कॉन्टैक्ट")),
        C("gmail", "Gmail", "✉️", listOf("com.google.android.gm"),
            listOf("\"Rahul ko mail likho …\" — mail tayaar, tum Send dabao", "\"Gmail pe kya aaya\" — naye mail notifications"),
            setOf(Need.APP), setOf(Need.NOTIF), listOf("gmail", "g mail", "email", "e-mail", "mail", "जीमेल", "ईमेल"),
            "Poora inbox padhna Google login (Advanced) ke baad hi hoga — abhi nahi."),
        C("youtube", "YouTube (mere channels)", "▶️", listOf("com.google.android.youtube", "com.google.android.apps.youtube.creator"),
            listOf("\"Mera latest video kaunsa hai\" — dono channels ke naye videos", "\"YouTube Studio kholo\"", "Koi bhi channel @handle se jodo"),
            setOf(Need.CHANNEL), emptySet(), listOf("youtube", "you tube", "yt", "youtube channel", "channel", "यूट्यूब"),
            "Login wahi hai jo Studio › 📅 Autopilot mein (ek hi jagah). Latest videos public feed se aate hain. Views/analytics: YouTube Studio app."),
        C("instagram", "Instagram", "📸", listOf("com.instagram.android"),
            listOf("Poster / photo seedha Story pe", "Reel / post share", "\"Instagram pe kya aaya\" (notifications)"),
            setOf(Need.APP), setOf(Need.NOTIF), listOf("instagram", "insta", "इंस्टाग्राम", "इंस्टा"),
            "Login wahi hai jo Studio › 📅 Autopilot mein (Meta token, ek hi jagah). Story/share bina login bhi chalta hai."),
        C("canva", "Canva", "🎨", listOf("com.canva.editor"),
            listOf("Poster / photo Canva mein bhejo — wahin edit karo", "Canva design link kholo"),
            setOf(Need.APP), emptySet(), listOf("canva", "kanva", "कैनवा"),
            "Canva ke andar khud edit karna (Canva Connect) developer setup maangta hai — abhi share/open chalega."),
        C("telegram", "Telegram", "✈️", listOf("org.telegram.messenger", "org.telegram.messenger.web"),
            listOf("File / photo Telegram pe bhejo", "Friday Telegram bot (pehle se)"), setOf(Need.APP), setOf(Need.NOTIF), listOf("telegram", "टेलीग्राम")),
        C("spotify", "Spotify", "🎧", listOf("com.spotify.music"), listOf("\"Spotify pe <gaana> chalao\" — search khul ke"), setOf(Need.APP), emptySet(), listOf("spotify", "स्पॉटिफाई")),
        C("ytmusic", "YouTube Music", "🎵", listOf("com.google.android.apps.youtube.music"), listOf("\"YT Music pe <gaana>\""), setOf(Need.APP), emptySet(), listOf("youtube music", "yt music")),
        C("maps", "Google Maps", "🗺️", listOf("com.google.android.apps.maps"), listOf("\"Maps pe <jagah> dikhao\" / raasta"), setOf(Need.APP), emptySet(), listOf("maps", "google maps", "map", "मैप")),
        C("chrome", "Chrome", "🌐", listOf("com.android.chrome"), listOf("Link Chrome mein kholo"), setOf(Need.APP), emptySet(), listOf("chrome", "क्रोम")),
        C("codeassist", "CodeAssist (apps banao)", "🧩", listOf("com.tyron.code"),   // v1.40
            listOf("\"Friday ek calculator app bana\" — Friday CodeAssist ka .caproj bhejti hai → Import → ▶ Run", "\"error theek karo\" — build error padh ke fix", "\"is app mein dark mode add karo\""),
            setOf(Need.APP), setOf(Need.A11Y), listOf("codeassist", "code assist", "code assistant", "कोड असिस्ट"),
            "Build/Run tum dabaoge — CodeAssist kisi aur app ko build start nahi karne deta. Na khule to CodeAssist → Import → Documents/JARVIS_Apps/<Naam>.caproj. Ek baar uska folder jodo to fix seedha project mein jaate hain."),
        C("google_login", "Advanced: Google login", "🔒", emptyList(),
            listOf("Drive ki poori API, Gmail inbox, Canva Connect"), emptySet(), emptySet(), listOf("google login", "google account login"),
            "Iske liye ek free developer app (OAuth client) register karna padta hai. Abhi band hai. (YouTube ka Google login Studio › 📅 Autopilot / upar YouTube card mein hai.)", advanced = true),
    )

    fun byId(id: String): C? = ALL.firstOrNull { it.id == id }

    /** Phone facts the status needs (filled on the phone, faked in tests). */
    data class Env(val installed: Set<String> = emptySet(), val notif: Boolean = false, val a11y: Boolean = false, val folder: Boolean = false,
                   val calendarPerm: Boolean = false, val contactsPerm: Boolean = false, val channels: Int = 0, val linked: Set<String> = emptySet(),
                   /** v1.60.1: YouTube / Instagram connected in Studio › 📅 Autopilot → label ("Phone to Code (@phonetocode)", "@phone2codee"). The one source of truth for those two cards. */
                   val autopilot: Map<String, String> = emptyMap())

    fun has(n: Need, c: C, e: Env): Boolean = when (n) {
        Need.APP -> c.pkgs.isEmpty() || c.pkgs.any { it in e.installed }
        Need.NOTIF -> e.notif
        Need.A11Y -> e.a11y
        Need.FOLDER -> e.folder
        Need.CALENDAR -> e.calendarPerm
        Need.CONTACTS -> e.contactsPerm
        Need.CHANNEL -> e.channels > 0
    }

    data class View(val status: Status, val missing: List<Need>, val line: String)

    fun status(c: C, e: Env): View {
        if (c.advanced) return View(Status.ADVANCED, emptyList(), c.honest)
        if (ConnectUnify.isAutopilot(c.id)) {   // v1.60.1: same login + same status as Autopilot, no second "Connected"
            val label = e.autopilot[c.id] ?: return View(Status.NOT_CONNECTED, emptyList(), ConnectUnify.NOT_LINE)
            val soft = c.nice.filter { !has(it, c, e) }
            return View(Status.CONNECTED, soft, ConnectUnify.line(label) + if (soft.isEmpty()) "" else " · aur power ke liye: " + soft.joinToString(", ") { it.label })
        }
        if (c.id !in e.linked) return View(Status.NOT_CONNECTED, emptyList(), "Connect dabao — ${c.can.first().substringBefore(" —")}")
        val hard = c.must.filter { !has(it, c, e) }
        if (hard.isNotEmpty()) return View(Status.NEEDS_SETUP, hard, "Chahiye: " + hard.joinToString(", ") { it.label })
        val soft = c.nice.filter { !has(it, c, e) }
        return if (soft.isEmpty()) View(Status.CONNECTED, emptyList(), "Sab set hai")
        else View(Status.CONNECTED, soft, "Chal raha hai · aur power ke liye: " + soft.joinToString(", ") { it.label })
    }

    /** "WhatsApp" / "drive" / "insta" → connector id (longest key wins). */
    fun find(t: String): C? {
        var best: C? = null; var len = 0
        for (c in ALL) for (k in c.keys) {
            val hit = if (k.all { it.code < 0x250 }) Regex("(?<![a-z])" + Regex.escape(k) + "(?![a-z])").containsMatchIn(t) else t.contains(k)
            if (hit && k.length > len) { best = c; len = k.length }
        }
        return best
    }

    /** Spoken summary for "kaunse apps connected hain". */
    fun summary(e: Env, custom: List<String>): String {
        val on = ALL.filter { !it.advanced && status(it, e).status == Status.CONNECTED }.map { it.name.substringBefore(" (") }
        val setup = ALL.filter { !it.advanced && status(it, e).status == Status.NEEDS_SETUP }.map { it.name.substringBefore(" (") }
        val sb = StringBuilder()
        if (on.isEmpty() && custom.isEmpty()) sb.append("Abhi koi app connected nahi hai.") else sb.append("Connected: " + (on + custom).joinToString(", ") + ".")
        if (setup.isNotEmpty()) sb.append(" Setup baaki: " + setup.joinToString(", ") + ".")
        sb.append(" Connect apps screen se aur jod sakte ho.")
        return sb.toString()
    }
}

/** Voice / typed / Telegram grammar for the connectors. Returns null for anything that isn't a connector ask (old parser keeps it). */
object ConnectParser {
    sealed class Ask {
        object OpenHub : Ask()
        object ListConnected : Ask()
        data class Connect(val id: String) : Ask()
        data class Disconnect(val id: String) : Ask()
        data class ReadNotifs(val id: String) : Ask()
        data class DriveSave(val what: String) : Ask()
        data class DriveOpen(val name: String) : Ask()
        object DriveList : Ask()
        data class CalDay(val offset: Int, val label: String) : Ask()
        data class CalAdd(val title: String, val offset: Int, val hour: Int, val minute: Int) : Ask()
        data class YtLatest(val which: String?) : Ask()
        data class YtAdd(val handle: String) : Ask()
        object YtStudio : Ask()
        data class MailCompose(val to: String, val body: String) : Ask()
        data class ShareTo(val id: String, val what: String, val story: Boolean = false) : Ask()
        data class Play(val id: String, val query: String) : Ask()
    }

    fun norm(s: String) = s.lowercase(Locale.ROOT).replace(Regex("[\"“”!?।,]"), " ").replace(Regex("\\s+"), " ").trim()
        .replace(Regex("^(?:hey |ok |okay )?(?:jarvis|जार्विस)\\s*"), "")

    private val CONNECT = Regex("\\b(?:connect|conect|connnect|jodo|jod do|jod de|joddo|link|add|setup|set up|jodna|connect kar|kanekt)\\b|जोड़ो|जोड़ दो|कनेक्ट")
    private val DISCONNECT = Regex("\\b(?:disconnect|unlink|connection hatao|connection hata|connection band|disconnect kar|alag karo|alag kar|hata do connection)\\b|डिस्कनेक्ट")
    private val LIST = Regex("(?:kaun ?se|konse|kaunse|kon se|which|kya kya|kitne) (?:apps?|tools?|cheezein|services) (?:connected|connect|jude|jud)|connected (?:apps?|tools?) (?:kaun|kya|dikhao|batao|list)|(?:mere|meri|my) connected (?:apps?|tools?)|connections? (?:dikhao|batao|list)|what(?:'s| is) connected")
    private val HUB = Regex("^(?:connect apps?|connections?|connectors?|connected apps?|apps connect|apps jodo|tools connect|apps? connect karne (?:wali|ka) screen)(?: (?:screen|page))?(?: (?:kholo|khol|dikhao|open|open karo|khol do))?$")
    private val WHAT_CAME = Regex("(?:pe|par|mein|me|on|in) (?:kya|koi) (?:aaya|aya|aaye|naya|message|msg|mail)|(?:kya|koi) (?:aaya|aya|naya)(?: hai)? (?:pe|par)?|(?:naye|new|latest|unread) (?:messages?|msgs?|mails?|emails?|notifications?)|(?:messages?|mails?|msgs?) (?:padho|padh|sunao|batao|read)|kisne (?:message|msg|mail) (?:kiya|bheja)")
    private val SAVE = Regex("\\b(?:save|upload|daal|dal do|daal do|daalo|dalo|rakh|rakho|store|backup|bhej|bhejo|copy)\\b|सेव|डाल")
    private val OPENW = Regex("\\b(?:khol|kholo|khol do|open|dikhao|chalao|play)\\b|खोल")
    private val LISTW = Regex("(?:mein|me|pe|par|in) (?:kya hai|kya kya hai|kaunsi files|konsi files)|(?:files?|folder) (?:dikhao|batao|list)|ki files|ke files|files kya")
    private val SCHED = Regex("\\b(?:schedule|shedule|plan|meetings?|events?|calendar|calender|appointments?|programme|program)\\b|शेड्यूल|कैलेंडर")
    private val DAYQ = Regex("\\b(?:aaj|aj|today|kal|tomorrow|parso|parson|day after tomorrow)\\b|आज|कल|परसों")
    private val ADDW = Regex("\\b(?:add|daal|daalo|dalo|laga|lagao|set|bana|banao|create|schedule karo|schedule kar do|schedule kar|fix kar|fix karo|rakh|rakho|likh lo|likho)\\b|जोड़|डाल")
    private val LATEST = Regex("(?:latest|naya|nayi|new|last|aakhri|recent|pichla|pichhla) (?:video|videos|upload|short|shorts)|(?:video|upload)s? (?:kaunsa|konsa|kya) (?:latest|naya|aaya|hai)|latest (?:kya|kaunsa) (?:aaya|video)|channel pe (?:kya|naya) (?:aaya|daala|upload)")
    private val MAILW = Regex("\\b(?:mail|email|e-mail|gmail)\\b|मेल")
    private val WRITEW = Regex("\\b(?:likho|likh|bhejo|bhej|send|write|compose|draft)\\b|लिखो|भेजो")

    private fun dayOffset(t: String): Pair<Int, String> = when {
        Regex("\\b(?:parso|parson|day after tomorrow)\\b|परसों").containsMatchIn(t) -> 2 to "Parso"
        Regex("\\b(?:kal|tomorrow)\\b|कल").containsMatchIn(t) -> 1 to "Kal"
        else -> 0 to "Aaj"
    }

    /** "5 baje" → 17:00 (1–7 o'clock without "subah" = evening), "subah 9" → 9:00, "shaam 6:30" → 18:30, "5 pm", "17:00". */
    fun time(t: String): Pair<Int, Int>? {
        val m = Regex("(\\d{1,2})(?:[:.](\\d{2}))?\\s*(?:baje|bje|o'?clock|pm|am|बजे|ke baad)?").findAll(t).firstOrNull { mm ->
            val after = t.substring(mm.range.last + 1).trimStart()
            mm.value.contains(Regex("baje|bje|clock|pm|am|बजे|:")) || after.startsWith("baje") || Regex("(?:subah|sham|shaam|raat|dopahar|dopehar|morning|evening|night)\\s*$").containsMatchIn(t.substring(0, mm.range.first))
        } ?: return null
        var h = m.groupValues[1].toInt(); val min = m.groupValues[2].toIntOrNull() ?: 0
        if (h > 23 || min > 59) return null
        val pm = Regex("\\bpm\\b|\\b(?:shaam|sham|raat|evening|night|dopahar|dopehar)\\b").containsMatchIn(t)
        val am = Regex("\\bam\\b|\\b(?:subah|savere|morning)\\b").containsMatchIn(t)
        if (pm && h in 1..11) h += 12
        else if (!am && h in 1..7) h += 12
        if (am && h == 12) h = 0
        return h to min
    }

    fun eventTitle(t: String): String {
        var s = " $t "
        s = s.replace(Regex("\\b(?:calendar|calender)\\s+(?:mein|me|pe|par)\\b"), " ")
        s = s.replace(Regex("\\b(?:add|daal|daalo|dalo|laga|lagao|set|bana|banao|create|karo|kar do|kar de|kar|do|de|please|plz|schedule|fix|rakh|rakho|likh lo|likho|ek|mera|meri|mere|my|an|a)\\b"), " ")
        s = s.replace(Regex("\\b(?:aaj|aj|today|kal|tomorrow|parso|parson)\\b"), " ")
        s = s.replace(Regex("\\b(?:subah|savere|sham|shaam|raat|dopahar|dopehar|morning|evening|night|ko|ka|ki|ke|pe|par|at|on|for|mein|me)\\b"), " ")
        s = s.replace(Regex("\\d{1,2}(?:[:.]\\d{2})?\\s*(?:baje|bje|o'?clock|pm|am)?"), " ")
        s = s.replace(Regex("\\s+"), " ").trim()
        return if (s.isEmpty()) "Meeting" else s.split(' ').joinToString(" ") { w -> w.replaceFirstChar { it.titlecase(Locale.ROOT) } }
    }

    fun parse(raw: String): Ask? {
        val t = norm(raw)
        if (t.isEmpty() || t.length > 160) return null
        if (HUB.matches(t)) return Ask.OpenHub
        if (LIST.containsMatchIn(t)) return Ask.ListConnected
        val c = Connectors.find(t)
        // ---- connect / disconnect ("WhatsApp connect karo", "Drive disconnect karo"; never wifi/bluetooth)
        if (c != null && DISCONNECT.containsMatchIn(t)) return Ask.Disconnect(c.id)
        if (c != null && CONNECT.containsMatchIn(t) && !Regex("\\b(?:wifi|wi-fi|bluetooth|hotspot|headphone|earphone|speaker|tv)\\b").containsMatchIn(t)) {
            // "channel add karo @xyz" is a YouTube channel, not the YouTube card
            Regex("(@[\\w.\\-]{3,40}|https?://\\S*youtu\\S+|youtube\\.com/\\S+)").find(raw)?.let { if (c.id == "youtube") return Ask.YtAdd(it.value) }
            val tooLong = t.split(' ').size > 7
            if (!tooLong && (c.id != "calendar" || !Regex("\\d").containsMatchIn(t))) return Ask.Connect(c.id)
        }
        // ---- YouTube
        if (Regex("\\b(?:youtube|yt) studio\\b|यूट्यूब स्टूडियो").containsMatchIn(t) && OPENW.containsMatchIn(t + " khol")) return Ask.YtStudio
        Regex("(?:channel|chanel)\\s+(?:add|jodo|jod do|connect|link)\\S*\\s*(@[\\w.\\-]{3,40}|https?://\\S+)|(@[\\w.\\-]{3,40}|https?://\\S*youtu\\S+)\\s+(?:channel\\s+)?(?:add|jodo|jod do|connect|link)").find(raw.lowercase(Locale.ROOT))?.let {
            return Ask.YtAdd((it.groupValues[1].ifEmpty { it.groupValues[2] }).trim())
        }
        if (LATEST.containsMatchIn(t) && !Regex("\\b(?:news|khabar|movie|film|trailer|gaana|song)\\b").containsMatchIn(t)) {
            val which = when { Regex("phone ?2 ?code|phone two code|phone2codee|faceless|cartoon").containsMatchIn(t) -> "@phone2codee"
                Regex("phone ?to ?code|phonetocode|face (?:wala|channel)").containsMatchIn(t) -> "@phonetocode"; else -> null }
            if (Regex("\\b(?:mera|meri|mere|my|apna|apne|hamara)\\b|channel|phone ?2 ?code|phone ?to ?code").containsMatchIn(t)) return Ask.YtLatest(which)
        }
        // ---- notifications ("WhatsApp pe kya aaya", "Gmail pe naye mail", "Instagram pe kya aaya")
        if (c != null && c.id in setOf("whatsapp", "gmail", "instagram", "telegram") && WHAT_CAME.containsMatchIn(t) && !SAVE.containsMatchIn(t.replace(Regex("\\bbheja\\b"), ""))) return Ask.ReadNotifs(c.id)
        if (c == null && Regex("^(?:naye|new|latest) (?:email|mail|mails|emails)|(?:email|mail)s? (?:padho|sunao|batao)").containsMatchIn(t)) return Ask.ReadNotifs("gmail")
        // ---- Drive
        if (c?.id == "drive") {
            if (LISTW.containsMatchIn(t) && !SAVE.containsMatchIn(t)) return Ask.DriveList
            if (Regex("\\b(?:se|from)\\b").containsMatchIn(t) && OPENW.containsMatchIn(t)) {
                val name = t.replace(Regex("\\b(?:google )?drive\\b|ड्राइव"), " ").replace(Regex("\\b(?:se|from|mein|me|wali|wala|file|ko|meri|mera|my|the|open|khol do|kholo|khol|dikhao|karo|kar)\\b"), " ").replace(Regex("\\s+"), " ").trim()
                return Ask.DriveOpen(name)
            }
            if (SAVE.containsMatchIn(t)) {
                val what = when {
                    Regex("\\b(?:video|reel|short|clip)\\b|वीडियो").containsMatchIn(t) -> "video"
                    Regex("\\b(?:poster|design|thumbnail|banner)\\b").containsMatchIn(t) -> "poster"
                    Regex("\\b(?:photo|pic|image|tasveer|wallpaper|screenshot)\\b|फोटो").containsMatchIn(t) -> "photo"
                    Regex("\\b(?:pdf|notes|document|file)\\b").containsMatchIn(t) -> "file"
                    else -> "last"
                }
                return Ask.DriveSave(what)
            }
            if (OPENW.containsMatchIn(t) && Regex("\\b(?:file|pdf|notes|doc)\\b|\\.\\w{2,4}\\b").containsMatchIn(t)) {
                val name = t.replace(Regex("\\b(?:google )?drive\\b"), " ").replace(Regex("\\b(?:se|mein|me|pe|par|wali|wala|file|ko|meri|mera|open|khol do|kholo|khol|dikhao|karo|kar)\\b"), " ").replace(Regex("\\s+"), " ").trim()
                return Ask.DriveOpen(name)
            }
        }
        // ---- Calendar ("kal ka schedule batao", "meeting add karo 5 baje", "kal 3 baje dentist calendar mein daal")
        val weather = Regex("\\b(?:mausam|weather|baarish|barish|temperature|garmi|thand)\\b|मौसम").containsMatchIn(t)
        if (!weather && SCHED.containsMatchIn(t) || (!weather && c?.id == "calendar")) {
            val tm = time(t)
            val adds = ADDW.containsMatchIn(t) && tm != null
            if (adds && !Regex("\\balarm\\b|अलार्म|\\btimer\\b|\\breminder\\b").containsMatchIn(t)) { val (o, _) = dayOffset(t); return Ask.CalAdd(eventTitle(t), o, tm!!.first, tm.second) }
            if (Regex("\\b(?:batao|bata|bta|dikhao|kya hai|kya|sunao|padho|what|show|tell|hai)\\b|बताओ|क्या").containsMatchIn(t) || DAYQ.containsMatchIn(t)) {
                if (Regex("\\b(?:video|upload|post|youtube|insta|content)\\b").containsMatchIn(t) && !t.contains("google calendar")) return null   // FRIDAY content calendar keeps those
                val (o, lab) = dayOffset(t); return Ask.CalDay(o, lab)
            }
        }
        // ---- Gmail compose ("Rahul ko mail likho ki main kal aaunga")
        if (MAILW.containsMatchIn(t) && WRITEW.containsMatchIn(t) && !Regex("\\bkya aaya\\b").containsMatchIn(t)) {
            val m = Regex("^(.+?) ko (?:ek )?(?:g ?mail|e-?mail|mail)(?: pe| par)?(?: (?:likho|likh do|likh|bhejo|bhej do|bhej|send karo|send|draft karo))?(?:\\s+(?:ki|that|ke|:)?\\s*(.*))?$").find(t)
            if (m != null) return Ask.MailCompose(m.groupValues[1].trim(), m.groupValues[2].trim())
            return Ask.MailCompose("", "")
        }
        // ---- share to Canva / Instagram story / Telegram ("ye poster Canva mein bhej", "photo insta story pe daal")
        if (c != null && c.id in setOf("canva", "instagram", "telegram", "whatsapp") && Regex("\\b(?:bhej|bhejo|bhej do|daal|daalo|dalo|dal do|daal do|share|post|laga|lagao|khol|kholo|edit)\\b").containsMatchIn(t) &&
            Regex("\\b(?:poster|photo|pic|image|video|reel|design|thumbnail|wallpaper|ye|yeh|isko|last|screenshot)\\b").containsMatchIn(t)) {
            if (c.id == "whatsapp" && Regex("\\b\\w+ ko\\b").containsMatchIn(t)) return null   // "Rahul ko WhatsApp pe photo bhejo" = old send flow
            // v1.54: "kal 6 baje ye video Insta pe daal" is FRIDAY's scheduled post, not a share sheet right now
            if (c.id == "instagram" && Regex("\\b(?:video|reel|post)\\b").containsMatchIn(t) && Regex("\\b(?:baje|kal|parso|subah|shaam|sham|raat|schedule|\\d{1,2} ?(?:am|pm))\\b").containsMatchIn(t)) return null
            val what = when { Regex("\\b(?:video|reel)\\b").containsMatchIn(t) -> "video"; Regex("\\b(?:poster|design|thumbnail)\\b").containsMatchIn(t) -> "poster"; else -> "photo" }
            return Ask.ShareTo(c.id, what, story = c.id == "instagram" && Regex("\\bstory\\b|स्टोरी").containsMatchIn(t))
        }
        // ---- Spotify / YT Music / Maps search
        if (c != null && c.id in setOf("spotify", "ytmusic", "maps")) {
            val q = t.replace(Regex("\\b(?:spotify|youtube music|yt music|google maps|maps|map)\\b"), " ").replace(Regex("\\b(?:pe|par|mein|me|on|in|chalao|chala|bajao|baja|play|dikhao|dikha|kholo|khol|karo|search|dhundo|dhoondo|raasta|rasta|ka|ki|ke)\\b"), " ").replace(Regex("\\s+"), " ").trim()
            if (q.isNotBlank() && Regex("\\b(?:chalao|bajao|play|dikhao|search|dhundo|dhoondo|raasta|rasta)\\b").containsMatchIn(t)) return Ask.Play(c.id, q)
        }
        return null
    }
}

/** YouTube public feed (free, no key): youtube.com/feeds/videos.xml?channel_id=UC… */
object YtFeed {
    data class Video(val id: String, val title: String, val published: String, val views: Long?, val url: String, val agoText: String = "", val short: Boolean = false)
    data class Feed(val channel: String, val channelId: String, val videos: List<Video>)

    fun feedUrl(channelId: String) = "https://www.youtube.com/feeds/videos.xml?channel_id=$channelId"

    private fun unesc(s: String) = s.replace("&amp;", "&").replace("&quot;", "\"").replace("&#39;", "'").replace("&apos;", "'").replace("&lt;", "<").replace("&gt;", ">")

    fun parse(xml: String): Feed? {
        if (!xml.contains("<feed")) return null
        val head = xml.substringBefore("<entry>")
        val channel = Regex("<title>([^<]*)</title>").find(head)?.groupValues?.get(1)?.let(::unesc) ?: ""
        val cid = Regex("<yt:channelId>([^<]+)</yt:channelId>").find(head)?.groupValues?.get(1) ?: ""
        val vids = Regex("<entry>([\\s\\S]*?)</entry>").findAll(xml).mapNotNull { m ->
            val e = m.groupValues[1]
            val id = Regex("<yt:videoId>([^<]+)</yt:videoId>").find(e)?.groupValues?.get(1) ?: return@mapNotNull null
            val title = Regex("<title>([^<]*)</title>").find(e)?.groupValues?.get(1)?.let(::unesc) ?: ""
            val pub = Regex("<published>([^<]+)</published>").find(e)?.groupValues?.get(1) ?: ""
            val views = Regex("<media:statistics views=\"(\\d+)\"").find(e)?.groupValues?.get(1)?.toLongOrNull()
            val link = Regex("<link rel=\"alternate\" href=\"([^\"]+)\"").find(e)?.groupValues?.get(1) ?: "https://www.youtube.com/watch?v=$id"
            Video(id, title, pub, views, link)
        }.toList()
        return Feed(channel, cid, vids.sortedByDescending { it.published })
    }

    /** "@phonetocode" / "phonetocode" / "https://youtube.com/@x" / ".../channel/UC…" → the page to fetch, or the id itself. */
    sealed class Ref { data class Id(val id: String) : Ref(); data class Page(val url: String) : Ref() }
    fun ref(input: String): Ref? {
        val s = input.trim().trimEnd('/', '.', ',')
        Regex("(UC[\\w-]{22})").find(s)?.let { return Ref.Id(it.value) }
        Regex("youtube\\.com/(@[\\w.\\-]+)").find(s)?.let { return Ref.Page("https://www.youtube.com/" + it.groupValues[1]) }
        Regex("youtube\\.com/(c|user)/([\\w.\\-]+)").find(s)?.let { return Ref.Page("https://www.youtube.com/" + it.groupValues[1] + "/" + it.groupValues[2]) }
        Regex("^@?([\\w.\\-]{3,40})$").find(s)?.let { return Ref.Page("https://www.youtube.com/@" + it.groupValues[1]) }
        return null
    }

    /** The channel's own id from its page (canonical / externalId / meta), never a recommended channel's. */
    fun channelIdFromPage(html: String): String? {
        Regex("<link rel=\"canonical\" href=\"https://www\\.youtube\\.com/channel/(UC[\\w-]{22})\"").find(html)?.let { return it.groupValues[1] }
        Regex("\"externalId\":\"(UC[\\w-]{22})\"").find(html)?.let { return it.groupValues[1] }
        Regex("<meta itemprop=\"(?:identifier|channelId)\" content=\"(UC[\\w-]{22})\"").find(html)?.let { return it.groupValues[1] }
        Regex("\"browseId\":\"(UC[\\w-]{22})\"").find(html)?.let { return it.groupValues[1] }
        return null
    }

    /** "2026-10-30T12:00:05+00:00" → "kal" / "3 din pehle" (for speech). */
    fun ago(published: String, now: Long): String {
        val t = try { java.time.OffsetDateTime.parse(published).toInstant().toEpochMilli() } catch (_: Exception) { return "" }
        val h = ((now - t) / 3_600_000L).coerceAtLeast(0)
        return when { h < 1 -> "abhi abhi"; h < 24 -> "$h ghante pehle"; h < 48 -> "kal"; else -> "${h / 24} din pehle" }
    }

    fun speak(f: Feed, now: Long): String {
        val v = f.videos.firstOrNull { !it.short } ?: f.videos.firstOrNull() ?: return "${f.channel} pe abhi koi video nahi mila."
        val s = f.videos.firstOrNull { it.short && it.id != v.id }
        fun one(x: Video): String { val a = if (x.published.isNotBlank()) ago(x.published, now) else YtPage.agoHinglish(x.agoText); return listOf(a, x.views?.let { "$it views" } ?: "").filter { it.isNotBlank() }.joinToString(", ") }
        val head = "${f.channel} ka latest ${if (v.short) "short" else "video"}: \"${cleanTitle(v.title)}\"" + one(v).let { if (it.isBlank()) "" else " ($it)" } + "."
        return head + (s?.let { " Latest short: \"${cleanTitle(it.title)}\"" + one(it).let { o -> if (o.isBlank()) "" else " ($o)" } + "." } ?: "")
    }
    /** Hashtags and emoji out of the spoken title. */
    fun cleanTitle(t: String) = t.replace(Regex("#\\S+"), "").replace(Regex("[\\x{1F000}-\\x{1FFFF}\\x{2600}-\\x{27BF}\\x{FE0F}]"), "").replace(Regex("\\s+"), " ").trim()

    /** Default channels (his two). */
    val DEFAULTS = listOf("@phonetocode" to "UC_VAy1AI0ZtfJWnBjvOgbKA", "@phone2codee" to "UChbjZFBAr3rAnr4wBlA2QbQ")
}

/**
 * YouTube's public RSS is flaky for some channels (Oct 31 on the box: his two feeds answered 404 / 500 while others answered 200), so the
 * channel's own public /videos and /shorts pages are the fallback — same free, no-login data the browser shows.
 */
object YtPage {
    private fun unj(s: String) = s.replace("\\u0026", "&").replace("\\\"", "\"").replace("\\/", "/").replace("\\n", " ")
    fun channelName(html: String): String = Regex("<meta property=\"og:title\" content=\"([^\"]*)\"").find(html)?.groupValues?.get(1)?.replace("&amp;", "&") ?: ""
    private fun grid(html: String): String { val i = html.indexOf("\"richGridRenderer\""); return if (i < 0) "" else html.substring(i) }
    fun videos(html: String, max: Int = 10): List<YtFeed.Video> {
        val g = grid(html); val out = ArrayList<YtFeed.Video>()
        for (m in Regex("\"lockupViewModel\":\\{\"contentImage\"").findAll(g)) {
            if (out.size >= max) break
            val seg = g.substring(m.range.first, minOf(g.length, m.range.first + 12000))
            val id = Regex("/vi/([\\w-]{11})/").find(seg)?.groupValues?.get(1) ?: Regex("\"contentId\":\"([\\w-]{11})\"").find(seg)?.groupValues?.get(1) ?: continue
            val title = Regex("\"lockupMetadataViewModel\":\\{\"title\":\\{\"content\":\"((?:[^\"\\\\]|\\\\.)*)\"").find(seg)?.groupValues?.get(1)?.let(::unj) ?: continue
            val parts = Regex("\"accessibilityLabel\":\"([^\"]*)\"").findAll(seg.substringAfter("lockupMetadataViewModel")).map { it.groupValues[1] }.toList()
            val views = parts.firstOrNull { it.endsWith("views") || it.endsWith("view") }?.let { parseViews(it) }
            val ago = parts.firstOrNull { it.endsWith(" ago") } ?: ""
            if (out.none { it.id == id }) out.add(YtFeed.Video(id, title, "", views, "https://www.youtube.com/watch?v=$id", ago))
        }
        return out
    }
    fun shorts(html: String, max: Int = 10): List<YtFeed.Video> {
        val g = grid(html); val out = ArrayList<YtFeed.Video>()
        for (m in Regex("\"shortsLockupViewModel\":\\{").findAll(g)) {
            if (out.size >= max) break
            val seg = g.substring(m.range.first, minOf(g.length, m.range.first + 9000))
            val id = Regex("\"reelWatchEndpoint\":\\{\"videoId\":\"([\\w-]{11})\"").find(seg)?.groupValues?.get(1) ?: Regex("/vi/([\\w-]{11})/").find(seg)?.groupValues?.get(1) ?: continue
            val title = Regex("\"primaryText\":\\{\"content\":\"((?:[^\"\\\\]|\\\\.)*)\"").find(seg)?.groupValues?.get(1)?.let(::unj) ?: continue
            val views = Regex("\"secondaryText\":\\{\"content\":\"([^\"]*)\"").find(seg)?.groupValues?.get(1)?.let { parseViews(it) }
            if (out.none { it.id == id }) out.add(YtFeed.Video(id, title, "", views, "https://www.youtube.com/shorts/$id", "", short = true))
        }
        return out
    }
    /** "1.2K views" / "75 views" / "3,456 views" → number. */
    fun parseViews(s: String): Long? {
        val m = Regex("([\\d.,]+)\\s*([KMB])?", RegexOption.IGNORE_CASE).find(s) ?: return null
        val n = m.groupValues[1].replace(",", "").toDoubleOrNull() ?: return null
        val mul = when (m.groupValues[2].uppercase(Locale.ROOT)) { "K" -> 1e3; "M" -> 1e6; "B" -> 1e9; else -> 1.0 }
        return Math.round(n * mul)
    }
    /** "2 weeks ago" / "2w ago" / "3 days ago" → "2 hafte pehle". */
    fun agoHinglish(s: String): String {
        val m = Regex("(\\d+)\\s*(second|minute|hour|day|week|month|year|s|m|h|d|w|mo|y)s?\\b", RegexOption.IGNORE_CASE).find(s) ?: return s
        val n = m.groupValues[1]
        val u = when (m.groupValues[2].lowercase(Locale.ROOT)) { "second", "s" -> "second"; "minute", "m" -> "minute"; "hour", "h" -> "ghante"; "day", "d" -> "din"; "week", "w" -> "hafte"; "month", "mo" -> "mahine"; else -> "saal" }
        return "$n $u pehle"
    }
    fun feed(videosHtml: String?, shortsHtml: String?, fallbackName: String, channelId: String): YtFeed.Feed? {
        val v = videosHtml?.let { videos(it) } ?: emptyList(); val s = shortsHtml?.let { shorts(it) } ?: emptyList()
        if (v.isEmpty() && s.isEmpty()) return null
        val name = (videosHtml?.let { channelName(it) } ?: "").ifBlank { shortsHtml?.let { channelName(it) } ?: "" }.ifBlank { fallbackName }
        return YtFeed.Feed(name, channelId, v + s)
    }
}

/** Drive / any folder via the Storage Access Framework — the folder he picked once, kept as a persisted URI. */
object FolderLink {
    data class Saved(val uri: String, val label: String, val provider: String)
    fun encode(s: Saved) = listOf(s.uri, s.label, s.provider).joinToString("\u001F")
    fun decode(s: String?): Saved? { val p = (s ?: return null).split('\u001F'); return if (p.size == 3 && p[0].startsWith("content://")) Saved(p[0], p[1], p[2]) else null }
    fun isDrive(authority: String) = authority.startsWith("com.google.android.apps.docs")
    /** Best file for "notes pdf" / "notes.pdf" / "resume". */
    fun match(query: String, names: List<String>): String? {
        val q = query.lowercase(Locale.ROOT).replace(Regex("[^\\p{L}\\p{N}]+"), " ").trim()
        if (q.isEmpty()) return null
        val qw = q.split(' ')
        var best: String? = null; var bestS = 0.0
        for (n in names) {
            val nn = n.lowercase(Locale.ROOT).replace(Regex("[^\\p{L}\\p{N}]+"), " ").trim()
            if (nn == q) return n
            val nw = nn.split(' ')
            val hit = qw.count { w -> nw.any { it == w || (w.length >= 4 && it.startsWith(w)) } }
            val s = hit.toDouble() / qw.size - (nw.size - hit) * 0.01
            if (hit > 0 && s > bestS) { best = n; bestS = s }
        }
        return if (bestS >= 0.5) best else null
    }
    fun mimeFor(name: String): String = when (name.substringAfterLast('.', "").lowercase(Locale.ROOT)) {
        "mp4" -> "video/mp4"; "jpg", "jpeg" -> "image/jpeg"; "png" -> "image/png"; "pdf" -> "application/pdf"; "txt" -> "text/plain"; "webp" -> "image/webp"
        else -> "application/octet-stream"
    }
}

/** Phone calendar (synced with his Google account): the day range to read and the new-event intent fields. */
object CalPlan {
    data class Range(val begin: Long, val end: Long)
    fun day(offset: Int, now: Long, tz: TimeZone): Range {
        val c = Calendar.getInstance(tz); c.timeInMillis = now
        c.set(Calendar.HOUR_OF_DAY, 0); c.set(Calendar.MINUTE, 0); c.set(Calendar.SECOND, 0); c.set(Calendar.MILLISECOND, 0)
        c.add(Calendar.DAY_OF_YEAR, offset)
        val b = c.timeInMillis; c.add(Calendar.DAY_OF_YEAR, 1)
        return Range(b, c.timeInMillis)
    }
    /** Instances URI path segment ("instances/when/<begin>/<end>"). */
    fun instancesPath(r: Range) = "instances/when/${r.begin}/${r.end}"
    fun start(offset: Int, hour: Int, minute: Int, now: Long, tz: TimeZone): Long {
        val c = Calendar.getInstance(tz); c.timeInMillis = now
        c.add(Calendar.DAY_OF_YEAR, offset); c.set(Calendar.HOUR_OF_DAY, hour); c.set(Calendar.MINUTE, minute); c.set(Calendar.SECOND, 0); c.set(Calendar.MILLISECOND, 0)
        // "5 baje" said at 6 PM today means tomorrow
        if (offset == 0 && c.timeInMillis < now - 5 * 60_000L) c.add(Calendar.DAY_OF_YEAR, 1)
        return c.timeInMillis
    }
    data class Ev(val title: String, val begin: Long, val end: Long, val allDay: Boolean)
    fun speak(label: String, evs: List<Ev>, tz: TimeZone): String {
        if (evs.isEmpty()) return "$label ke calendar mein kuch nahi hai. Free ho!"
        val f = java.text.SimpleDateFormat("h:mm a", Locale.ENGLISH).apply { timeZone = tz }
        val items = evs.sortedBy { it.begin }.take(6).joinToString(", ") { e -> (if (e.allDay) "poore din" else f.format(java.util.Date(e.begin))) + " " + e.title.ifBlank { "(bina naam)" } }
        return "$label ${evs.size} ${if (evs.size == 1) "cheez" else "cheezein"}: $items."
    }
}

/** WhatsApp / share intent specs (pure; the Android side turns them into Intents). */
object ShareSpec {
    data class Spec(val action: String, val pkg: String?, val mime: String, val extras: Map<String, String> = emptyMap(), val data: String? = null)
    const val SEND = "android.intent.action.SEND"
    fun waText(number: String?, message: String): Spec =
        if (number.isNullOrBlank()) Spec(SEND, "com.whatsapp", "text/plain", mapOf("android.intent.extra.TEXT" to message))
        else Spec("android.intent.action.VIEW", "com.whatsapp", "", data = WaSend.chatUrl(number, message))
    fun file(id: String, mime: String, story: Boolean): Spec = when {
        id == "instagram" && story -> Spec("com.instagram.share.ADD_TO_STORY", "com.instagram.android", mime)
        else -> Spec(SEND, Connectors.byId(id)?.pkgs?.firstOrNull(), mime)
    }
    fun mail(to: String, subject: String, body: String): Spec = Spec("android.intent.action.SENDTO", "com.google.android.gm", "", mapOf("android.intent.extra.SUBJECT" to subject, "android.intent.extra.TEXT" to body),
        data = "mailto:" + (if (to.contains('@')) to else ""))
    fun search(id: String, q: String): Spec = when (id) {
        "spotify" -> Spec("android.intent.action.VIEW", "com.spotify.music", "", data = "spotify:search:" + java.net.URLEncoder.encode(q, "UTF-8"))
        "ytmusic" -> Spec("android.intent.action.VIEW", "com.google.android.apps.youtube.music", "", data = "https://music.youtube.com/search?q=" + java.net.URLEncoder.encode(q, "UTF-8"))
        else -> Spec("android.intent.action.VIEW", "com.google.android.apps.maps", "", data = "geo:0,0?q=" + java.net.URLEncoder.encode(q, "UTF-8"))
    }
}
