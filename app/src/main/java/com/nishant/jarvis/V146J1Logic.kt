package com.nishant.jarvis

import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * v1.46 J1 pure logic (unit-tested in V146J1Test): the phone-control router fixes, storage text, contact
 * disambiguation, memory categories / "kab bataya tha" / birthdays, file-search query builder, screen store, lock schedule.
 * No Android calls in here.
 */
object J1Route {
    private fun r(tool: String, a: Map<String, String> = emptyMap()) = HfRouter.Route(tool, a, "v1.46 phone", 0.9)
    private val NUMW = mapOf("ek" to 1, "do" to 2, "teen" to 3, "char" to 4, "chaar" to 4, "paanch" to 5, "panch" to 5, "das" to 10, "pandrah" to 15, "bees" to 20, "tees" to 30, "aadha" to 30, "one" to 1, "two" to 2, "five" to 5, "ten" to 10)

    // storage / RAM → device_info (the v1.45 bug: "phone me kitna storage bacha hai" went to call)
    private val STORAGE = Regex("\\b(?:storage|internal memory|space|jagah)\\b.*\\b(?:kitna|kitni|kitne|bacha|bachi|bache|khaali|khali|free|left|hai|batao|bata|check|full)\\b|\\b(?:kitna|kitni|kitne)\\b.*\\b(?:storage|space|jagah)\\b|\\b(?:ram|memory)\\s+(?:kitni|kitna|kitne|free|khaali|khali|bachi|bacha|full)\\b|\\b(?:kitni|kitna)\\s+(?:ram|memory)\\b|\\bstorage\\s+(?:info|status|check)\\b")
    private val NOT_STORAGE = Regex("\\b(?:permission|yaad|yaadein|photos? (?:delete|hatao)|cloud|drive|google one)\\b")
    // "bas chup ho ja" → stop speaking
    private val STOP = Regex("^(?:bas |achha |acha |ok |okay |chalo |arre |abe |yaar |bhai )*(?:chup|chupp|shant|shaant)(?: ho| raho| rho| reh| kar| karo)?(?: ja| jao| jaa| jaao| jaiye| do)?(?: yaar| bhai| ab| abhi| please)*$|^(?:bas|bus|bass)(?: bhai| yaar)?(?: kar| karo| kar do| ruk| ruko| ruk ja| ho gaya| hua| bolna band karo)?(?: yaar| bhai| ab| please)*$|^(?:shut up|be quiet|stop talking|bolna band karo|bolna band kar|mat bolo|so ja|so jao)$")
    // timer with typos / either order
    private val VIDEO_PLAYER = Regex("\\b(?:video|videos|movie|movies|film|films)\\s+(?:player|chalao|chalaao|chala do|chala|play karo|play|dekhna hai|dekhni hai)\\b|\\bvideo player\\b|\\bmovie player\\b|\\bplayer khol(?:o)? (?:video|movie)\\b")
    private val NOT_VIDEO_PLAYER = Regex("\\b(?:youtube|yt|whatsapp|share|bhejo|bhejna|delete|hatao|edit|editor|banao|bana|reel|shorts|download|record|recording|create|upload|post)\\b")
    private val TIMERW = Regex("\\b(?:timer|timr|timar|taimar|tymer|taimer|countdown)\\b")
    private val DUR = Regex("\\b(\\d{1,3}|ek|do|teen|char|chaar|paanch|panch|das|pandrah|bees|tees|aadha|one|two|five|ten)\\s*(minute|minutes|minut|mint|min|mins|ghante|ghanta|hour|hours|second|seconds|sec)\\b")
    // volume (Hinglish spellings of awaaz)
    private val VOLW = Regex("\\b(?:awaj|awaaj|aawaj|awaz|awaaz|aawaz|aawaaz|avaaz|avaz|volume|volum|sound|आवाज़|आवाज)\\b")
    private val NOT_VOL = Regex("\\b(?:bolo|bol|bolna|badlo|badal|change|voice|ladki|ladke|aadmi|aurat|pitch|record|recording|pehchano|kiski)\\b")
    private val PCT = Regex("\\b(\\d{1,3})\\s*(?:%|percent|pratishat|par)\\b|\\b(?:volume|awaaz|awaz|awaj|sound) (\\d{1,3})\\b")
    // persona: "friday mode on karo" (the wake-word strip ate "friday" → read the raw words)
    private val PERSONA = Regex("^(?:hey |ok |oye |arre )?(friday|edith|jarvis|jarvish)\\s+mode\\b(?:\\s+(on|off|chalu|band|activate|laga|lagao|karo|kar do|kardo|kar|set))?|\\b(friday|edith|jarvis) (?:mode|wala mode) (?:on|chalu|activate|laga|lagao|kar)|\\b(?:switch|change) (?:to )?(friday|edith|jarvis) mode\\b")
    // calls: "papa ka number milao", "rahul ko call karo"
    private val NUM_MILAO = Regex("^(?:bhai |zara |jara |please |plz |jaldi )*(.+?) (?:ka|ki|ke) (?:number|no|phone|nambar) (?:milao|mila do|mila de|milana|lagao|laga do|laga de|dial karo|dial kar|dial)\\b")
    private val CALLW = Regex("^(?:bhai |zara |jara |please |plz |jaldi |abhi )*(.+?) (?:ko|se) (?:call|phone|fone|kol|kall) (?:karo|kar do|kar de|kardo|karde|lagao|laga do|laga de|lagana|karna|kar|milao)\\b(.*)$")
    private val NOT_CALL = Regex("\\b(?:video|whatsapp|wa|recording|record|history|log|block|message|msg|sms|bhejo|yaad|remind|reminder|baje|baad|alarm)\\b")
    // notifications
    private val NOTIF_LAST = Regex("\\b(?:last|aakhri|akhri|latest|pichli|pichla|abhi wali|abhi aayi|nayi|naya|recent|upar wali) (?:notification|notif|notifikation)\\b|\\b(?:notification|notifications) (?:jo )?(?:abhi|last) (?:aayi|aaya)\\b")
    private val NOTIF_WHO = Regex("\\b(?:kiske|kiska|kiski|kis kis ke|kaun kaun ke|kisne)\\s+(?:message|messages|msg|sms)\\b.*\\b(?:aaye|aaya|aayi|aye|aya|bheja|bheje|hain|hai)\\b|\\bwhose messages?\\b")
    private val READW = Regex("\\b(?:padh|padho|padhna|sunao|suna|batao|bata|bolo|kya hai|kya aaya|kya likha|read|dikhao)\\b")
    // phone buttons / panels the v1.45 router mostly had — kept precise
    private val SHOT = Regex("\\b(?:screenshot|screen shot|ss)\\s*(?:le|lo|lelo|le lo|lena|khicho|kheencho|kheecho|khinch|khich|nikalo|maaro|maro|kar|karo|kar do|lijiye|take|please)\\b|^(?:take (?:a )?screenshot|screenshot)$")
    private val PANEL = Regex("\\b(wifi|wi fi|bluetooth|hotspot|hot spot|mobile data|internet|location|gps|airplane mode|aeroplane mode|flight mode)\\b\\s*(?:ko |ka |mode )?(?:on|off|chalu|band|start|shuru|connect|enable|disable|hatao|kholo|setting|settings)\\b")
    private val DND = Regex("\\b(?:dnd|do not disturb|disturb mat)\\b")
    private val TAP = Regex("^(?:zara |jara )?(.+?)\\s+(?:button |icon |option )?(?:pe|par|pr|on)\\s+(?:tap|click|clik|touch)\\s*(?:karo|kar|kar do|kardo|kar de|karna)?$|^(?:tap|click) (?:on )?(.+)$")
    private val SELF = Regex("\\b(?:sab|saare|sare|all) (?:features?|feature|kuch|cheezein|chizein)\\b.*\\b(?:theek|thik|sahi|kaam|work)\\b.*\\b(?:check|dekho|test)\\b|\\b(?:features?|app) (?:check karo|test karo)\\b")
    private val REM_TYPO = Regex("\\b(?:remainders?|remindar|remindars|remindr)\\b")
    private val NOTE2 = Regex("^(?:ek |a )?(?:note|not|nots) (?:likh do|likh de|likh lo|likh le|likho|kar lo|kar le|bana lo|bana do)\\b[: ]*(.*)$")
    private val CLIP_READ = Regex("\\bwhat (?:did|have) i cop(?:y|ied)\\b|\\bwhat(?:'s| is) (?:on|in) (?:my |the )?clipboard\\b|\\bmaine kya copy kiya\\b|\\blast copy kya tha\\b")
    private val CLIP_COPY = Regex("^copy (?:this|that|it)(?: to (?:the )?clipboard)?$")
    private val SCREEN_Q = Regex("\\b(?:is|iss|ye|yeh|this) (?:page|screen|app) (?:pe|par|mein|me|mai|on)\\b.*\\b(?:kya|kitna|kitni|kitne|kaun|kaunsa|kab|kahan|what|how much)\\b")
    // memory
    private val REMEMBER = Regex("^(?:yaad rakhna|yaad rakh lo|yaad rakh le|yaad rakho|yaad rakh|yaad kar lo|remember (?:that )?|note kar lo ki|dhyan rakhna ki)\\s*(?:ki |ke |that )?(.+)$|^(.+?)\\s+(?:ye |yeh |isko |ise )?(?:yaad rakhna|yaad rakh lo|yaad rakh le|yaad rakho|yaad rakh)$")
    private val MEM_WHEN = Regex("\\b(?:kab|kis din|kaunse din|which day|when did i)\\b.*\\b(?:bataya|bola|batayi|kaha|tell|told|said|yaad karaya)\\b")
    private val MEM_LIST = Regex("\\b(?:kya kya yaad hai|kya yaad hai|yaadein|yaad wali|memory|memories|yaad hai)\\b")
    private val NOT_MEM = Regex("\\b(?:yaad dila|yaad dilana|remind)\\b")
    // screen follow-ups
    private val SCREEN_REF = Regex("\\b(?:isko|ise|isse|is|iss|ye|yeh|screen|screen ka|screen ki|screen pe|screen par|page|page ka|jo screen pe hai|upar wala)\\b")
    private val S_TRANS = Regex("\\b(?:translate|anuvad|anuvaad)\\b")
    private val S_SUM = Regex("\\b(?:summary|summarize|summarise|saransh|saar|short mein batao|chhota karke batao)\\b")
    private val S_COPY = Regex("\\b(?:copy|kopi)\\b")
    // files
    private val FILEW = Regex("\\b(?:pdf|pdfs|video|videos|photo|photos|pics|images|image|tasveer|tasveerein|file|files|document|documents|doc|docs|apk|audio|recording|recordings|gaane ki file|screenshot|screenshots)\\b")
    private val FILE_WHEN = Regex("\\b(?:kal|aaj|today|yesterday|last|latest|pichli|pichla|pichhli|nayi|naya|abhi wali|is hafte|this week|downloads|download|whatsapp|wa|camera|screenshots|recent)\\b")
    private val FILE_ACT = Regex("\\b(?:dikhao|dikha|kholo|khol|dhundo|dhundho|dhundh|dhoondo|batao|bata|share|bhejo|delete|hatao|mitao|list|kaun si|kaunsi|kya hai|chalao|play|sunao)\\b")
    private val NOT_FILE = Regex("\\bjo\\b.*\\b(?:hai|tha|thi)\\b|\\b(?:se poocho|se pucho|se puchho|se batao|se bata|se btao|mein kya likha|me kya likha|summary|banao|bana|edit|reel|wallpaper|kitna storage|yaad|ka total|translate|padh ke)\\b")
    private val FILE_PICK = Regex("^(?:(pehli|pahli|first|1st|ek number|doosri|dusri|second|2nd|teesri|tisri|third|3rd|last|aakhri|chauthi|4th|paanchvi|5th) (?:wali|file|vali|wala)? ?)?(?:file |wali )?(kholo|khol do|open karo|open|share karo|share kar do|bhejo|delete karo|delete kar do|hatao|mitao|chalao|play karo)$")
    // voice / short answers
    private val SPEED = Regex("^(?:thoda |zara |aur |ab |please )*(dheere|dheeme|slow|aaram se|tez|jaldi jaldi|fast|speed se|normal speed (?:mein|me)?)\\s+(?:bolo|bol|bolna|baat karo|bolo na)\\b|\\b(?:speaking|bolne ki|awaaz ki|voice ki) speed (?:kam|zyada|badhao|ghatao|badha do|kam karo|normal)\\b")
    private val SHORT = Regex("\\b(?:chhota|chota|short|chhote|chote|ek line (?:mein|me)|kam shabdon) (?:jawab|jawaab|answer|answers|reply|replies)\\b|\\bshort (?:answer|reply) mode\\b|\\b(?:lambe|bade|detail|lamba|bada) (?:jawab|jawaab|answer)\\b")
    // app lock schedule (never a PIN)
    private val LOCK_SCHED = Regex("\\b(?:se|from)\\b.*\\b(?:tak|to|till)\\b.*\\block\\b|\\block\\b.*\\b(?:se|from)\\b.*\\b(?:tak|to|till)\\b")

    fun num(s: String): Int? = s.toIntOrNull() ?: NUMW[s]

    /** Tests: measure the router with / without these rules. */
    @Volatile var enabled = true
    fun route(t: String, raw: String): HfRouter.Route? {
        if (!enabled) return null
        val full = HfText.norm(HfTyped.fix(raw))
        PERSONA.find(full)?.let { m ->
            val who = listOf(1, 3, 4).map { m.groupValues[it] }.firstOrNull { it.isNotBlank() }?.replace("jarvish", "jarvis") ?: return@let
            val off = m.groupValues[2] in setOf("off", "band")
            return r("persona_switch", mapOf("who" to if (off && who != "jarvis") "jarvis" else who))
        }
        if (t.isBlank()) return null
        if (VIDEO_PLAYER.containsMatchIn(t) && !NOT_VIDEO_PLAYER.containsMatchIn(t)) return r("video_player")   // v0.9.0 "video chalao"
        if (STORAGE.containsMatchIn(t) && !NOT_STORAGE.containsMatchIn(t)) return r("device_info", mapOf("what" to "storage"))
        if (STOP.matches(t)) return r("listen_stop")
        if (SPEED.containsMatchIn(t)) { val w = SPEED.find(t)!!.value; return r("voice_settings", mapOf("speed" to when { Regex("dheere|dheeme|slow|aaram|kam|ghatao").containsMatchIn(w) -> "slower"; Regex("normal").containsMatchIn(w) -> "normal"; else -> "faster" })) }
        if (SHORT.containsMatchIn(t)) return r("short_answers", mapOf("on" to (!Regex("\\b(?:lambe|bade|detail|lamba|bada|band|off|nahi chahiye)\\b").containsMatchIn(t)).toString()))
        if (TIMERW.containsMatchIn(t) && !Regex("\\b(?:alarm|band|cancel|hatao|ruko|stop|kitna bacha|sleep)\\b").containsMatchIn(t)) {
            DUR.find(t)?.let { m -> val n = num(m.groupValues[1]) ?: return@let; val u = m.groupValues[2]
                val mins = when { u.startsWith("gh") || u.startsWith("hour") -> n * 60; u.startsWith("sec") -> maxOf(1, (n + 59) / 60); else -> n }
                return r("timer", mapOf("minutes" to mins.toString())) }
        }
        if (VOLW.containsMatchIn(t) && !NOT_VOL.containsMatchIn(t)) volumeOp(t)?.let { (op, pct) -> return r("volume", if (pct != null) mapOf("op" to "set", "percent" to pct.toString()) else mapOf("op" to op)) }
        if (NOTIF_LAST.containsMatchIn(t)) return r("notif_last")
        if (NOTIF_WHO.containsMatchIn(t)) return r("read_notifications")
        if (SHOT.containsMatchIn(t) && !Regex("\\b(?:screenshots|purane|delete|dikhao|share)\\b").containsMatchIn(t)) return r("phone_nav", mapOf("action" to "screenshot"))
        if (DND.containsMatchIn(t) && !Regex("\\b(?:schedule|kab tak|settings kholo)\\b").containsMatchIn(t)) { val off = Regex("\\b(?:off|band|hatao|hata do|disable|khatam)\\b").containsMatchIn(t); return r("dnd", mapOf("_phrase" to if (off) "dnd off karo" else "dnd on karo")) }
        NUM_MILAO.find(t)?.let { m -> val c = cleanContact(m.groupValues[1]); if (c.isNotBlank()) return r("call", mapOf("contact" to c)) }
        CALLW.find(t)?.let { m -> val c = cleanContact(m.groupValues[1]); if (c.isNotBlank() && !NOT_CALL.containsMatchIn(t) && c.split(" ").size <= 4 && !Regex("\\b(?:phone|mobile|storage)\\b").containsMatchIn(c)) return r("call", mapOf("contact" to c)) }
        if (SELF.containsMatchIn(t)) return r("self_check")
        if (REM_TYPO.containsMatchIn(t) && Regex("\\b(?:kaun|kon|kya|dikhao|batao|list|kitne|mere|saare)\\b").containsMatchIn(t)) return r("reminders_list")
        NOTE2.find(t)?.let { m -> return r("note_save", mapOf("text" to m.groupValues[1].trim())) }
        if (CLIP_READ.containsMatchIn(t)) return r("clipboard_read")
        if (CLIP_COPY.matches(t)) return r("clipboard_copy")
        TAP.find(t)?.let { m -> val what = (m.groupValues[1].ifBlank { m.groupValues[2] }).replace(Regex("\\b(?:button|icon|option|wale|wala|wali)\\b"), " ").replace(Regex("\\s+"), " ").trim()
            if (what.isNotBlank() && what.split(" ").size <= 4 && !Regex("\\b(?:screen|notification)\\b").containsMatchIn(what)) return r("tap", mapOf("text" to what)) }
        // memory v2
        if (!NOT_MEM.containsMatchIn(t)) {
            if (MEM_WHEN.containsMatchIn(t) && !Regex("\\b(?:reminder|alarm|meeting|match)\\b").containsMatchIn(t)) return r("memory_when", mapOf("query" to J1Memory.whenQuery(t)))
            REMEMBER.find(t)?.let { m -> val fact = m.groupValues[1].ifBlank { m.groupValues[2] }.trim()
                if (fact.length >= 3 && !Regex("\\b(?:\\d{1,2} baje|minute baad|ghante baad)\\b").containsMatchIn(t)) return r("memory_remember", mapOf("fact" to fact)) }
            if (MEM_LIST.containsMatchIn(t)) J1Memory.categoryWord(t)?.let { return r("memory_recall", mapOf("category" to it)) }
        }
        // screen follow-ups (act on the text read from the screen)
        if (Regex("\\bscreen\\b").containsMatchIn(t) || (SCREEN_REF.containsMatchIn(t) && J1Screen.recent() && !Regex("\\b(?:camera|photo|tasveer|padh ke|padhke|bill)\\b").containsMatchIn(t))) {
            val onScreen = Regex("\\bscreen\\b").containsMatchIn(t)
            if (S_TRANS.containsMatchIn(t) && (onScreen || J1Screen.recent())) return r("screen_translate", J1Screen.lang(t)?.let { mapOf("lang" to it) } ?: emptyMap())
            if (S_SUM.containsMatchIn(t) && (onScreen || J1Screen.recent())) return r("screen_summary")
            if (S_COPY.containsMatchIn(t) && (onScreen || J1Screen.recent()) && !Regex("\\b(?:clipboard|title|link)\\b").containsMatchIn(t)) return r("screen_copy")
        }
        if (SCREEN_Q.containsMatchIn(t)) return r("read_screen", mapOf("question" to t))
        // files by voice
        FILE_PICK.matchEntire(t)?.let { m -> if (J1Files.hasList()) { val idx = J1Files.pickIndex(m.groupValues[1]).let { if (it >= 0) it + 1 else it }; val act = m.groupValues[2]
            return r(when { Regex("share|bhejo").containsMatchIn(act) -> "file_share"; Regex("delete|hatao|mitao").containsMatchIn(act) -> "file_delete"; else -> "file_open" }, mapOf("index" to idx.toString())) } }
        if (FILEW.containsMatchIn(t) && FILE_WHEN.containsMatchIn(t) && FILE_ACT.containsMatchIn(t) && !NOT_FILE.containsMatchIn(t) && !Regex("\\b(?:youtube|yt|instagram|insta|reel)\\b.*\\b(?:dhundo|search)\\b").containsMatchIn(t)) {
            val act = when { Regex("\\b(?:delete|hatao|mitao)\\b").containsMatchIn(t) -> "delete"; Regex("\\b(?:share|bhejo)\\b").containsMatchIn(t) -> "share"; Regex("\\b(?:kholo|khol|chalao|play)\\b").containsMatchIn(t) -> "open"; else -> "list" }
            return r("files", mapOf("query" to t, "action" to act))
        }
        // app lock schedule
        if (LOCK_SCHED.containsMatchIn(t) && J1Lock.parse(t) != null) return r("app_lock_schedule", mapOf("rule" to t))
        if (Regex("\\b(?:fingerprint|biometric|finger)\\b.*\\block\\b|\\block\\b.*\\b(?:fingerprint|biometric|finger)\\b").containsMatchIn(t)) return r("app_lock_bio")
        if (PANEL.containsMatchIn(t)) return null    // the v1.45 settings_panel route keeps these (tested)
        return null
    }

    fun cleanContact(s: String): String = s.replace(Regex("\\b(?:mere|meri|mera|apne|apni|zara|jara|please|plz|abhi|jaldi|bhai ko|ek)\\b"), " ").replace(Regex("\\s+"), " ").trim()

    /** "awaj thodi badha do" → up; "awaaz 40 percent" → set 40. Null = not a volume command. */
    fun volumeOp(t: String): Pair<String, Int?>? {
        PCT.find(t)?.let { m -> val p = (m.groupValues[1].ifBlank { m.groupValues[2] }).toIntOrNull(); if (p != null && p <= 100) return "set" to p }
        return when {
            Regex("\\b(?:unmute|chalu|on karo|wapas lao)\\b").containsMatchIn(t) -> "unmute" to null
            Regex("\\b(?:mute|band|bandh|silent|khatam|off)\\b").containsMatchIn(t) -> "mute" to null
            Regex("\\b(?:full|max|maximum|poori|puri|sabse zyada|100)\\b").containsMatchIn(t) -> "max" to null
            Regex("\\b(?:badha|badhao|badha do|badhaa|bdha|bdhao|barhao|barha|badhana|tez|zyada|jyada|jada|upar|up|increase|loud|high|oonchi|unchi)\\b").containsMatchIn(t) -> "up" to null
            Regex("\\b(?:kam|ghata|ghatao|ghata do|dheere|dheemi|neeche|niche|down|decrease|low|halki|dhimi)\\b").containsMatchIn(t) -> "down" to null
            else -> null
        }
    }

    fun gb(b: Long): String = if (b >= 1L shl 30) String.format(Locale.ROOT, "%.1f GB", b / 1073741824.0) else String.format(Locale.ROOT, "%d MB", b / 1048576)
    /** Shown + spoken storage answer. */
    fun storageText(free: Long, total: Long, ramFree: Long, ramTotal: Long, model: String, android: String): Pair<String, String> {
        val used = (total - free).coerceAtLeast(0); val pct = if (total > 0) (used * 100 / total).toInt() else 0
        val warn = if (total > 0 && free * 10 < total) "\n⚠️ 10% se kam jagah bachi hai — purani videos/WhatsApp media saaf karo." else ""
        val text = "📱 $model · Android $android\n💾 Storage: ${gb(free)} khaali / ${gb(total)} total ($pct% bhara)\n🧠 RAM: ${gb(ramFree)} free / ${gb(ramTotal)}$warn"
        val spoken = "Phone mein ${gb(free)} jagah khaali hai, total ${gb(total)} mein se. RAM ${gb(ramFree)} free hai." + (if (warn.isNotEmpty()) " Jagah kam hai, kuch saaf kar lo." else "")
        return text to spoken
    }
}

/** "Rahul — 2 mile": who matches a spoken name, and which one he picked. */
object J1Contacts {
    data class C(val name: String, val number: String)
    private fun n(s: String) = HfText.norm(s).replace(Regex("[^\\p{L}\\p{N} ]"), " ").replace(Regex("\\s+"), " ").trim()
    private fun digits(s: String) = s.filter { it.isDigit() }.takeLast(10)
    private val HONOR = Regex("\\b(?:ji|bhai|bhaiya|sir|madam|didi|uncle|aunty)\\b")

    /** Best matches for the spoken [q]: exact full name wins alone; else every contact whose name has q's words (first-name hits). */
    fun match(q0: String, all: List<C>): List<C> {
        val q = n(q0).replace(HONOR, " ").replace(Regex("\\s+"), " ").trim(); if (q.isBlank()) return emptyList()
        val uniq = all.distinctBy { n(it.name) + "|" + digits(it.number) }
        uniq.filter { n(it.name) == q }.let { if (it.isNotEmpty()) return it }
        val qw = q.split(" ")
        val hits = uniq.map { c -> val w = n(c.name).replace(HONOR, " ").split(" ").filter { it.isNotBlank() }
            val sc = qw.count { x -> w.any { it == x } } * 2 + qw.count { x -> x.length >= 3 && w.any { it.startsWith(x) && it != x } }
            c to sc }.filter { it.second > 0 && qw.all { x -> n(it.first.name).split(" ").any { w -> w == x || (x.length >= 3 && w.startsWith(x)) } } }
        if (hits.isEmpty()) return emptyList()
        val best = hits.maxOf { it.second }
        return hits.filter { it.second == best }.map { it.first }.sortedBy { it.name.length }.take(6)
    }
    /** "Rahul — 2 mile: 1. Rahul Sharma 2. Rahul Gym. Kaunsa?" */
    fun question(q: String, list: List<C>): String = "📇 \"${q.trim()}\" — ${list.size} mile:\n" + list.mapIndexed { i, c -> "${i + 1}. ${c.name} (…${digits(c.number).takeLast(4)})" }.joinToString("\n") + "\nKaunsa? Number bolo (pehla, doosra…) ya naam."
    private val ORD = listOf(Regex("\\b(?:1|ek|pehla|pehle|pahla|pehli|first|one|1st)\\b"), Regex("\\b(?:2|do|doosra|dusra|doosre|dusre|doosri|dusri|second|two|2nd)\\b"), Regex("\\b(?:3|teen|teesra|tisra|teesri|third|three|3rd)\\b"),
        Regex("\\b(?:4|char|chaar|chautha|chauthi|fourth|four)\\b"), Regex("\\b(?:5|paanch|panch|paanchva|fifth|five)\\b"), Regex("\\b(?:6|chhe|chhatha|sixth|six)\\b"))
    /** Index he chose, -1 = cancelled, null = not understood. */
    fun pick(ans0: String, list: List<C>): Int? {
        val a = n(ans0); if (a.isBlank()) return null
        if (Regex("^(?:nahi|nahin|na|no|cancel|rehne do|chhodo|koi nahi|mat karo)\\b").containsMatchIn(a)) return -1
        val byName = list.indices.filter { i -> val w = n(list[i].name).split(" "); a.split(" ").any { x -> x.length >= 3 && x in w && list.count { c -> x in n(c.name).split(" ") } == 1 } }
        if (byName.size == 1) return byName[0]
        if (Regex("\\b(?:last|aakhri|akhri)\\b").containsMatchIn(a)) return list.size - 1
        ORD.forEachIndexed { i, re -> if (i < list.size && re.containsMatchIn(a)) return i }
        return null
    }
}

/** Memory v2 on top of the v1.16 LongMemory facts: categories, "kab bataya tha", birthdays → yearly reminders, relevant facts for the AI. */
object J1Memory {
    val CATS = listOf("people", "dates", "preferences", "other")
    val LABEL = mapOf("people" to "👥 Log", "dates" to "📅 Tareekhein", "preferences" to "❤️ Pasand", "other" to "📌 Baaki")
    private val MONTHS = listOf("jan" to 1, "feb" to 2, "mar" to 3, "apr" to 4, "may" to 5, "mai" to 5, "jun" to 6, "jul" to 7, "aug" to 8, "sep" to 9, "oct" to 10, "nov" to 11, "dec" to 12)
    private const val MON = "(january|february|march|april|may|june|july|august|september|october|november|december|jan|feb|mar|apr|jun|jul|aug|sep|sept|oct|nov|dec|janvari|farvari|march|aprail|mai|joon|julai|agast|sitambar|aktubar|navambar|disambar)"
    private val DATE_DM = Regex("\\b(\\d{1,2})(?:st|nd|rd|th)?\\s*(?:of\\s+)?$MON\\b")
    private val DATE_MD = Regex("\\b$MON\\s+(\\d{1,2})(?:st|nd|rd|th)?\\b")
    private val DATE_NUM = Regex("\\b(\\d{1,2})[/.-](\\d{1,2})(?:[/.-]\\d{2,4})?\\b")
    private val BDAY = Regex("\\b(birthday|bday|b day|janamdin|janmdin|janam din|janm din|anniversary|saalgirah|salgirah|shaadi ki saalgirah)\\b")
    private val DATEW = Regex("\\b(?:birthday|bday|janamdin|janmdin|anniversary|saalgirah|salgirah|date|tareekh|tarikh|exam|paper|interview|deadline)\\b")
    private val PEOPLEW = Regex("\\b(?:mummy|mumma|mom|maa|papa|pappa|dad|bhai|bhaiya|behen|behan|didi|dost|friend|wife|biwi|husband|pati|girlfriend|gf|boyfriend|bf|nana|nani|dada|dadi|chacha|chachi|mama|mami|uncle|aunty|teacher|sir|boss|beta|beti|cousin|padosi)\\b")
    private val PREFW = Regex("\\b(?:pasand|psand|favourite|favorite|fav|like|likes|nahi pasand|accha lagta|achha lagta|acchi lagti|achhi lagti|prefer|pyaar|chahiye hamesha|hate|nafrat|allergy|allergic|nahi khata|nahi khaata|vegetarian|veg|non veg)\\b")

    fun classify(text: String): String { val t = HfText.norm(text)
        return when { DATEW.containsMatchIn(t) && (DATE_DM.containsMatchIn(t) || DATE_MD.containsMatchIn(t) || DATE_NUM.containsMatchIn(t) || BDAY.containsMatchIn(t)) -> "dates"
            PREFW.containsMatchIn(t) -> "preferences"; PEOPLEW.containsMatchIn(t) -> "people"; else -> "other" } }

    /** Spoken category word → id ("dates wali yaadein", "logon ke baare mein kya yaad hai"). */
    fun categoryWord(t: String): String? = when {
        Regex("\\b(?:dates?|tareekh|tareekhein|tarikh|birthdays?|janamdin|anniversary|anniversaries)\\b").containsMatchIn(t) -> "dates"
        Regex("\\b(?:log|logon|logo|people|person|dost|doston|rishtedar|family|contacts)\\b").containsMatchIn(t) -> "people"
        Regex("\\b(?:pasand|pasandeeda|preferences?|likes|favourites?|favorites?|choices)\\b").containsMatchIn(t) -> "preferences"
        Regex("\\b(?:baaki|baki|other|others|dusri|doosri)\\b").containsMatchIn(t) -> "other"
        Regex("\\b(?:sab|saari|sari|all|category|categories|har)\\b").containsMatchIn(t) && Regex("\\b(?:yaadein|memory|memories|yaad)\\b").containsMatchIn(t) && Regex("\\b(?:category|categories|wise|alag alag)\\b").containsMatchIn(t) -> "all"
        else -> null
    }
    fun categoryOf(spoken: String?, text: String): String = spoken?.let { s -> if (s in CATS) s else categoryWord(HfText.norm(s))?.takeIf { it in CATS } } ?: classify(text)

    fun whenQuery(t: String): String = t.replace(Regex("\\b(?:maine|mainey|mene|tumhe|tujhe|aapko|apko|tumko|kab|kis din|kaunse din|bataya|batayi|bola|kaha|tha|thi|the|ki baat|wali baat|baat|ke baare mein|ke bare me|ke bare mein|ke baare me|ye|yeh|ki|ke|ka|which day|when did i|tell you|told you|about|you|jarvis)\\b"), " ").replace(Regex("\\s+"), " ").trim()

    data class Hit(val id: Long, val text: String, val time: Long, val score: Double)
    fun bestFor(q: String, facts: List<LongMemory.Fact>): Hit? {
        val s = facts.map { Hit(it.id, it.text, it.time, LongMemory.matchScore(it.text, q)) }.filter { it.score >= 0.34 }
        return s.maxWithOrNull(compareBy<Hit> { it.score }.thenBy { it.time })
    }
    fun date(ms: Long, tz: TimeZone = TimeZone.getTimeZone("Asia/Kolkata")): String = SimpleDateFormat("d MMM yyyy", Locale.ENGLISH).apply { timeZone = tz }.format(Date(ms))
    fun whenText(q: String, facts: List<LongMemory.Fact>, now: Long, tz: TimeZone = TimeZone.getTimeZone("Asia/Kolkata")): Pair<String, String> {
        val h = bestFor(q, facts) ?: return ("🧠 \"$q\" wali koi baat mujhe yaad nahi. Bolo: \"yaad rakhna …\"" to "Ye baat mujhe yaad nahi hai, Boss.")
        val days = ((now - h.time) / 86_400_000L).toInt()
        val ago = when { days <= 0 -> "aaj"; days == 1 -> "kal"; days < 30 -> "$days din pehle"; else -> "${days / 30} mahine pehle" }
        return ("🧠 Aapne ye ${date(h.time, tz)} ko bataya tha ($ago):\n\"${h.text}\"" to "Aapne ye ${date(h.time, tz)} ko bataya tha, $ago: ${h.text}.")
    }
    fun listText(cat: String, facts: List<Pair<LongMemory.Fact, String>>, tz: TimeZone = TimeZone.getTimeZone("Asia/Kolkata")): Pair<String, String> {
        val cats = if (cat == "all" || cat !in CATS) CATS else listOf(cat)
        val groups = cats.map { c -> c to facts.filter { it.second == c }.map { it.first }.sortedByDescending { it.time } }.filter { it.second.isNotEmpty() }
        if (groups.isEmpty()) return (if (cat in CATS) "🧠 ${LABEL[cat]} mein abhi kuch nahi." else "🧠 Abhi kuch yaad nahi.") to (if (cat in CATS) "Is category mein abhi kuch yaad nahi." else "Abhi kuch yaad nahi.")
        val text = "🧠 Yaadein:\n" + groups.joinToString("\n") { (c, l) -> "${LABEL[c]} (${l.size})\n" + l.take(10).joinToString("\n") { "• ${it.text} (${date(it.time, tz)})" } }
        val spoken = groups.joinToString(". ") { (c, l) -> "${LABEL[c]!!.substringAfter(' ')}: ${l.size}" } + ". Jaise: " + groups.first().second.first().text + "."
        return text to spoken
    }
    /** v1.46: the facts that matter for THIS question first (word overlap + category hints + dates coming up), not just the newest. */
    fun relevantBlock(q: String, facts: List<Pair<LongMemory.Fact, String>>, now: Long, maxChars: Int = 600, tz: TimeZone = TimeZone.getTimeZone("Asia/Kolkata")): String {
        if (facts.isEmpty()) return ""
        val qn = HfText.norm(q); val wantCat = categoryWord(qn)
        val scored = facts.map { (f, c) ->
            var s = LongMemory.matchScore(f.text, qn) * 3
            if (wantCat != null && c == wantCat) s += 1.0
            if (c == "preferences" && Regex("\\b(?:suggest|recommend|kya khau|kya dekhu|kya sunu|gift|order|batao kaunsa|best)\\b").containsMatchIn(qn)) s += 0.8
            birthday(f.text)?.let { b -> val d = (nextYearly(b.month, b.day, now, tz) - now) / 86_400_000L; if (d in 0..7) s += 1.5 }
            Triple(f, c, s + (f.time.toDouble() / now) * 0.01) }
        val pick = scored.filter { it.third > 0.05 }.sortedByDescending { it.third }.ifEmpty { scored.sortedByDescending { it.first.time } }
        val sb = StringBuilder("Things Nishant told you (use only if relevant):\n")
        for ((f, c, _) in pick) { val line = "- [$c] ${f.text} (told ${date(f.time, tz)})\n"; if (sb.length + line.length > maxChars) break; sb.append(line) }
        return sb.toString().trimEnd()
    }

    data class Bday(val who: String, val kind: String, val month: Int, val day: Int)
    private fun mon(s: String): Int? = MONTHS.firstOrNull { s.startsWith(it.first) }?.second ?: mapOf("janvari" to 1, "farvari" to 2, "aprail" to 4, "joon" to 6, "julai" to 7, "agast" to 8, "sitambar" to 9, "aktubar" to 10, "navambar" to 11, "disambar" to 12)[s]
    /** "mummy ka birthday 5 may hai" → (mummy, birthday, 5, 5). */
    fun birthday(text: String): Bday? {
        val t = HfText.norm(text); val k = BDAY.find(t) ?: return null
        val (d, m) = DATE_DM.find(t)?.let { it.groupValues[1].toInt() to mon(it.groupValues[2]) } ?: DATE_MD.find(t)?.let { it.groupValues[2].toInt() to mon(it.groupValues[1]) }
            ?: DATE_NUM.find(t)?.let { it.groupValues[1].toInt() to it.groupValues[2].toInt() } ?: return null
        if (m == null || m !in 1..12 || d !in 1..31) return null
        val kind = if (Regex("anniversary|saalgirah|salgirah").containsMatchIn(k.value)) "anniversary" else "birthday"
        val before = t.substring(0, k.range.first).replace(Regex("\\b(?:yaad rakhna|yaad rakh|ki|ka|ke|hai|ko|aur|the|is|on)\\b\\s*$"), "").replace(Regex("\\b(?:ki|ka|ke)\\s*$"), "").trim()
        val who = before.split(" ").takeLast(2).joinToString(" ").replace(Regex("^(?:ki|ka|ke|hai|ye)\\s+"), "").trim().ifBlank { "aap" }.let { if (it in setOf("mera", "meri", "mere", "my")) "aap" else it }
        return Bday(who, kind, m, d)
    }
    /** Next 9:00 AM on month/day (today counts if it is still before 9). */
    fun nextYearly(month: Int, day: Int, now: Long, tz: TimeZone = TimeZone.getTimeZone("Asia/Kolkata"), hour: Int = 9): Long {
        val c = Calendar.getInstance(tz); c.timeInMillis = now
        val y = c.get(Calendar.YEAR)
        for (yy in y..y + 4) { c.clear(); c.timeZone = tz; c.set(yy, month - 1, 1, hour, 0, 0); if (day > c.getActualMaximum(Calendar.DAY_OF_MONTH)) continue; c.set(Calendar.DAY_OF_MONTH, day); if (c.timeInMillis > now) return c.timeInMillis }
        return now + 365L * 86_400_000L
    }
    /** The v1.45 reminder system's next() for repeat = "yearly" (same month/day/time next year). */
    fun nextYearlyFrom(at: Long, now: Long, tz: TimeZone = TimeZone.getDefault()): Long {
        val c = Calendar.getInstance(tz); c.timeInMillis = at
        var guard = 0
        while (c.timeInMillis <= now && guard++ < 10) c.add(Calendar.YEAR, 1)
        return c.timeInMillis
    }
    fun reminderText(b: Bday): String = if (b.kind == "anniversary") "💍 Aaj ${if (b.who == "aap") "aapki" else b.who + " ki"} anniversary hai — wish karna mat bhoolna!" else "🎂 Aaj ${if (b.who == "aap") "aapka" else b.who + " ka"} birthday hai — wish karna mat bhoolna!"
}

/** Last screen text (a11y tree first; v1.46 follow-ups "isko translate / summary / copy" act on the same text). */
object J1Screen {
    @Volatile var text: String = ""; private set
    @Volatile var at: Long = 0L; private set
    @Volatile var clock: () -> Long = { System.currentTimeMillis() }
    const val FRESH_MS = 10 * 60_000L
    fun keep(t: String) { if (t.isNotBlank()) { text = t.take(6000); at = clock() } }
    fun recent(): Boolean = text.isNotBlank() && clock() - at < FRESH_MS &&
        (HfResults.last()?.let { it.at <= at + 3000 || it.tool.startsWith("screen_") || it.tool == "read_screen" } ?: true)   // a newer result → "isko" means that, not the screen
    fun clear() { text = ""; at = 0L }
    private const val LANGS = "english|angrezi|hindi|tamil|telugu|marathi|bengali|bangla|gujarati|punjabi|kannada|malayalam|urdu|spanish|french|german|japanese|chinese|korean|arabic|russian|nepali"
    fun lang(t: String): String? = Regex("\\b($LANGS)\\b").find(t)?.value?.let { if (it == "angrezi") "english" else it }?.replaceFirstChar { it.uppercase() }
    /** Offline summary: the first meaningful lines (a11y text has buttons/labels; keep the sentences). */
    fun offlineSummary(t: String, n: Int = 3): String = t.lines().map { it.trim() }.filter { it.length >= 25 || it.split(" ").size >= 5 }.distinct().take(n).joinToString("\n").ifBlank { t.lines().filter { it.isNotBlank() }.take(n).joinToString("\n") }
}

/** Files by voice: words → MediaStore query (pure, unit-tested). */
object J1Files {
    data class Q(val kind: String, val mimeLike: List<String>, val from: Long?, val to: Long?, val folder: String?, val newestOnly: Boolean, val label: String)
    data class F(val id: Long, val name: String, val mime: String, val path: String, val size: Long, val added: Long, val uri: String)
    @Volatile private var last: List<F> = emptyList()
    @Volatile private var lastAt = 0L
    fun keep(l: List<F>) { last = l; lastAt = System.currentTimeMillis() }
    fun list(): List<F> = if (System.currentTimeMillis() - lastAt < 15 * 60_000L) last else emptyList()
    fun hasList(): Boolean = list().isNotEmpty()
    fun pickIndex(w: String): Int = when { w.isBlank() -> 0; Regex("doosri|dusri|second|2nd").containsMatchIn(w) -> 1; Regex("teesri|tisri|third|3rd").containsMatchIn(w) -> 2; Regex("chauthi|4th").containsMatchIn(w) -> 3; Regex("paanchvi|5th").containsMatchIn(w) -> 4; Regex("last|aakhri").containsMatchIn(w) -> -1; else -> 0 }

    private fun day0(now: Long, tz: TimeZone): Long { val c = Calendar.getInstance(tz); c.timeInMillis = now; c.set(Calendar.HOUR_OF_DAY, 0); c.set(Calendar.MINUTE, 0); c.set(Calendar.SECOND, 0); c.set(Calendar.MILLISECOND, 0); return c.timeInMillis }
    fun build(t0: String, now: Long, tz: TimeZone = TimeZone.getTimeZone("Asia/Kolkata")): Q {
        val t = HfText.norm(t0)
        val (kind, mimes) = when {
            Regex("\\bpdfs?\\b").containsMatchIn(t) -> "pdf" to listOf("application/pdf")
            Regex("\\b(?:videos?|clips?|recording video)\\b").containsMatchIn(t) -> "video" to listOf("video/%")
            Regex("\\bscreenshots?\\b").containsMatchIn(t) -> "image" to listOf("image/%")
            Regex("\\b(?:photos?|pics?|images?|tasveer|tasveerein|selfie|selfies)\\b").containsMatchIn(t) -> "image" to listOf("image/%")
            Regex("\\b(?:audio|recordings?|voice notes?|gaane|songs?|mp3)\\b").containsMatchIn(t) -> "audio" to listOf("audio/%")
            Regex("\\bapks?\\b").containsMatchIn(t) -> "apk" to listOf("application/vnd.android.package-archive")
            Regex("\\b(?:documents?|docs?|word|excel|ppt)\\b").containsMatchIn(t) -> "doc" to listOf("application/pdf", "application/msword", "application/vnd.openxmlformats%", "application/vnd.ms-%", "text/%")
            else -> "any" to emptyList()
        }
        val today = day0(now, tz)
        val (from, to) = when {
            Regex("\\b(?:aaj|today|abhi ki)\\b").containsMatchIn(t) -> today to null
            Regex("\\b(?:parso)\\b").containsMatchIn(t) -> (today - 2 * 86_400_000L) to (today - 86_400_000L)
            Regex("\\b(?:kal|yesterday)\\b").containsMatchIn(t) -> (today - 86_400_000L) to today
            Regex("\\b(?:is hafte|this week|7 din|hafte bhar)\\b").containsMatchIn(t) -> (today - 6 * 86_400_000L) to null
            Regex("\\b(?:is mahine|this month|30 din)\\b").containsMatchIn(t) -> (today - 29 * 86_400_000L) to null
            else -> null to null
        }
        val folder = when {
            Regex("\\b(?:whatsapp|wa)\\b").containsMatchIn(t) -> "WhatsApp"
            Regex("\\bdownloads?\\b").containsMatchIn(t) -> "Download"
            Regex("\\bscreenshots?\\b").containsMatchIn(t) -> "Screenshots"
            Regex("\\bcamera\\b").containsMatchIn(t) -> "DCIM"
            else -> null
        }
        val newest = Regex("\\b(?:last|latest|aakhri|akhri|pichli|pichla|pichhli|nayi|naya|abhi wali|sabse nayi)\\b").containsMatchIn(t) && !Regex("\\b(?:saari|sab|sari|all|list)\\b").containsMatchIn(t)
        val label = listOfNotNull(when (from) { null -> null; today -> "aaj ki"; today - 86_400_000L -> "kal ki"; today - 2 * 86_400_000L -> "parso ki"; else -> "haal ki" }, folder?.let { "$it ki" }, mapOf("pdf" to "PDF", "video" to "videos", "image" to "photos", "audio" to "audio", "apk" to "APK", "doc" to "documents", "any" to "files")[kind]).joinToString(" ")
        return Q(kind, mimes, from, to, folder, newest, label)
    }
    /** MediaStore.Files selection + args (columns: mime_type, date_added in SECONDS, relative_path). */
    fun selection(q: Q): Pair<String, List<String>> {
        val parts = ArrayList<String>(); val args = ArrayList<String>()
        if (q.mimeLike.isNotEmpty()) { parts.add("(" + q.mimeLike.joinToString(" OR ") { "mime_type LIKE ?" } + ")"); args.addAll(q.mimeLike) }
        q.from?.let { parts.add("date_added >= ?"); args.add((it / 1000).toString()) }
        q.to?.let { parts.add("date_added < ?"); args.add((it / 1000).toString()) }
        q.folder?.let { parts.add("relative_path LIKE ?"); args.add("%$it%") }
        parts.add("mime_type IS NOT NULL")
        return parts.joinToString(" AND ") to args
    }
    fun listText(q: Q, l: List<F>, now: Long): Pair<String, String> {
        if (l.isEmpty()) return "📁 ${q.label.replaceFirstChar { it.uppercase() }} nahi mili." to "${q.label} nahi mili, Boss."
        val text = "📁 ${q.label.replaceFirstChar { it.uppercase() }} (${l.size}):\n" + l.mapIndexed { i, f -> "${i + 1}. ${f.name} · ${JRoute_size(f.size)} · ${ago(f.added, now)}" }.joinToString("\n") + "\nBolo: \"pehli wali kholo\" / \"share karo\" / \"delete karo\""
        val spoken = if (l.size == 1) "Mili: ${spokenName(l[0].name)}. Kholun ya share karun?" else "${l.size} mili. Sabse nayi: ${spokenName(l[0].name)}. Bolo pehli wali kholo, ya share karo."
        return text to spoken
    }
    fun spokenName(n: String) = n.substringBeforeLast('.').replace(Regex("[_-]+"), " ").take(50)
    fun ago(ms: Long, now: Long): String { val m = (now - ms) / 60_000L; return when { m < 60 -> "${m.coerceAtLeast(0)} min pehle"; m < 1440 -> "${m / 60} ghante pehle"; else -> "${m / 1440} din pehle" } }
    @Suppress("FunctionName") fun JRoute_size(b: Long) = J1Route.gb(b)
}

/** App lock schedule: "raat 10 se subah 7 tak Instagram lock" (minutes of day; overnight wraps). Never a PIN. */
object J1Lock {
    data class Rule(val app: String, val fromMin: Int, val toMin: Int)
    private fun hm(h0: Int, m: Int, part: String?): Int {
        var h = h0 % 12
        h = when (part) { "subah", "savere", "morning", "am" -> h; "dopahar", "afternoon" -> if (h0 == 12) 12 else h + 12; "shaam", "sham", "evening", "raat", "night", "pm" -> if (part in setOf("raat", "night") && h0 in 1..4) h else h + 12; else -> if (h0 in 1..6 || h0 == 12) (if (h0 == 12) 12 else h0) else h0 }
        return (h % 24) * 60 + m
    }
    private val T = "(?:(subah|savere|morning|dopahar|afternoon|shaam|sham|evening|raat|night)\\s+)?(\\d{1,2})(?:[:.](\\d{2}))?\\s*(am|pm)?\\s*(?:baje)?"
    private val RULE = Regex("$T\\s+(?:se|from)\\s+$T\\s+(?:tak|to|till)\\s+(.+?)\\s+(?:ko\\s+)?(?:lock|band)\\b|(.+?)\\s+(?:ko\\s+)?$T\\s+(?:se|from)\\s+$T\\s+(?:tak|to|till)\\s+(?:lock|band)\\b")
    fun parse(t0: String): Rule? {
        val t = HfText.norm(t0).replace(Regex("\\b(?:app|wala|wali)\\b"), " ").replace(Regex("\\s+"), " ").trim()
        val m = RULE.find(t) ?: return null; val g = m.groupValues
        return if (g[9].isNotBlank()) Rule(g[9].trim().removePrefix("ka ").trim(), hm(g[2].toInt(), g[3].toIntOrNull() ?: 0, g[1].ifBlank { g[4] }.ifBlank { null }), hm(g[6].toInt(), g[7].toIntOrNull() ?: 0, g[5].ifBlank { g[8] }.ifBlank { null }))
        else Rule(g[10].trim(), hm(g[12].toInt(), g[13].toIntOrNull() ?: 0, g[11].ifBlank { g[14] }.ifBlank { null }), hm(g[16].toInt(), g[17].toIntOrNull() ?: 0, g[15].ifBlank { g[18] }.ifBlank { null }))
    }
    fun active(r: Rule, minuteOfDay: Int): Boolean = if (r.fromMin <= r.toMin) minuteOfDay in r.fromMin until r.toMin else minuteOfDay >= r.fromMin || minuteOfDay < r.toMin
    fun hhmm(m: Int): String = String.format(Locale.ROOT, "%d:%02d %s", ((m / 60) % 12).let { if (it == 0) 12 else it }, m % 60, if (m / 60 < 12) "AM" else "PM")
}

/** Short spoken answers ("chhota jawab" mode): at most 2 sentences / ~200 chars. */
object J1Short {
    fun trim(s: String, maxSentences: Int = 2, maxChars: Int = 220): String {
        val parts = Regex("(?<=[.!?।])\\s+").split(s.trim()).filter { it.isNotBlank() }
        var out = parts.take(maxSentences).joinToString(" ")
        if (out.length > maxChars) out = out.take(maxChars).substringBeforeLast(' ') + "…"
        return out
    }
    const val PROMPT = "Reply in at most 2 short sentences."
}
