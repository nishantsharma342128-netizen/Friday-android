package com.nishant.jarvis

import android.content.Context
import java.util.Locale
import com.nishant.jarvis.V146T.J
import com.nishant.jarvis.V146T.S
import com.nishant.jarvis.V146T.C
import com.nishant.jarvis.V146T.H
import com.nishant.jarvis.V146T.O
import com.nishant.jarvis.V146T.X
import com.nishant.jarvis.V146T.s
import com.nishant.jarvis.V146T.i
import com.nishant.jarvis.V146T.b
import com.nishant.jarvis.V146T.e
import com.nishant.jarvis.V146T.k
import com.nishant.jarvis.V146T.r

/** v1.46 slice: JARVIS live/media (camera vision, briefing, score alerts, music, wallpaper, translator, connect apps, trip). Runtime in V146J2Android.kt, pure parts in V146J2Core.kt. */
object V146J2 : V146.Slice {
    private val MOODS = J2Mood.MOODS.keys.toTypedArray()
    override val TOOLS: List<HfTools.T> = listOf(
        HfTools.T("briefing_now", J, "☀️ Briefing", "Spoken briefing now: weather + today's calendar + today's reminders + top news.", emptyList(), S, H, true, "n:j2_brief_now",
            k("briefing", "subah ki report", "aaj ka din", "morning report", "briefing sunao"), k("aaj ki briefing sunao", "morning briefing do")),
        HfTools.T("briefing_schedule", J, "⏰ Daily briefing", "Speak the briefing every day at a time (or switch it off).", listOf(s("time", "time of day, e.g. subah 8 baje"), b("on", "false = switch off")), S, H, false, "n:j2_brief_set",
            k("roz briefing", "subah briefing", "daily briefing", "briefing band"), k("roz subah 8 baje briefing dena", "daily briefing band karo")),
        HfTools.T("cricket_alert", J, "🏏 Score alerts", "Notify + speak on wickets, team 50/100/150… and the result of his team's live match (polls Cricbuzz every few minutes while on).",
            listOf(s("team", "team, default India"), b("on", "false = switch off")), S, H, true, "n:j2_cricket_alert",
            k("score alert", "wicket alert", "match update", "score batate rehna", "alert band"), k("india ka score alert on karo", "score alert band karo")),
        HfTools.T("vision_ask", J, "👁️ Photo/camera AI", "Answer a question about the last camera frame or the photo he just took, with whichever AI key he has (Gemini / Groq / OpenRouter), offline labels + text without a key.",
            listOf(s("question", "his question")), S, H, false, "n:j2_vision", k("photo mein kya hai", "last photo", "abhi wali photo", "is tasveer"), k("abhi wali photo mein kya hai", "last photo dekh ke batao ye kaunsa phool hai")),
        HfTools.T("ocr_translate", J, "🔤 Padh ke translate", "Read the text in the camera frame / latest photo (on-device OCR) and translate + speak it.",
            listOf(s("lang", "target language, default Hindi")), S, H, false, "n:j2_ocr_translate", k("padh ke translate", "board translate", "menu translate", "likha hua translate"), k("ye text padh ke translate karo", "is board ko english mein padh ke translate karo")),
        HfTools.T("bill_total", J, "🧾 Bill total", "Read a bill/receipt from the camera frame / latest photo and say the grand total.", emptyList(), S, H, false, "n:j2_bill_total",
            k("bill ka total", "receipt total", "bill kitne ka", "grand total"), k("bill ka total batao", "is receipt mein total kitna hai")),
        HfTools.T("music_sleep_timer", J, "😴 Sleep timer", "Stop the music after N minutes (Friday Music, and pauses other music apps too). 0 = cancel.",
            listOf(i("minutes", "minutes", true)), S, H, true, "n:j2_sleep", k("sleep timer", "baad gaana band", "neend timer"), k("30 minute baad gaana band kar do", "sleep timer 20 minute")),
        HfTools.T("headset_wake", J, "🎧 Headset button", "Headset button long-press / double-press starts Friday listening (while Friday Music is the media app). on=false to stop.",
            listOf(b("on", "on/off")), S, H, false, "n:j2_headset", k("headset button", "earphone button", "headphone button"), k("headset button se jarvis on karo", "earphone button wala jarvis band karo")),
        HfTools.T("whatsapp_read", J, "💬 WhatsApp padho", "Read out the latest WhatsApp messages (from notifications), or the last ones from one person.",
            listOf(s("sender", "name, blank = everyone")), S, H, false, "n:j2_wa_read", k("whatsapp ke last messages", "ne kya bheja", "ka message padho"), k("whatsapp ke last messages padho", "rahul ne kya bheja")),
        HfTools.T("drive_save_result", J, "☁️ Drive pe save (jawab)", "Save the LAST result (summary, plan, notes, list…) as a text file in his linked Drive folder (else Drive's Save screen). Use as a chain step.",
            listOf(s("name", "file name hint")), C, H, false, "n:j2_drive_save", k("drive pe save", "drive mein save", "summary save"), k("summary bana ke drive pe save karo", "ye plan drive mein save kar do")),
        HfTools.T("trip_reminders", J, "🧳 Trip reminders", "One reminder per day of the latest saved trip (that day's plan) + the weather on travel-day morning.", emptyList(), S, H, false, "n:j2_trip_rem",
            k("trip reminder", "trip ke reminder", "din wise reminder"), k("trip ke din wise reminder laga do", "goa trip ke reminders set karo")),
        HfTools.T("trip_pdf", J, "📄 Trip PDF", "Make a PDF of the latest saved trip plan and open share.", emptyList(), C, X, false, "n:j2_trip_pdf",
            k("trip pdf", "trip share", "plan ki pdf"), k("trip plan ki pdf bana ke share karo", "trip pdf bhejo")),
        HfTools.T("translator_mode", J, "🗣️ Translator mode", "Live 2-way interpreter: he speaks Hindi → Friday speaks the other language; the other person speaks it → Friday speaks Hindi. on=false stops.",
            listOf(s("lang", "other person's language, e.g. Tamil"), b("on", "false = stop")), S, O, false, "n:j2_translator",
            k("translator mode", "translator band", "interpreter", "do taraf translate"), k("tamil translator mode on karo", "translator band karo")),
        HfTools.T("wallpaper_daily", J, "🖼️ Roz naya wallpaper", "Change the wallpaper automatically every day at a time from a ready category (anime, cars, nature, space, dark, minimal, superhero). on=false stops.",
            listOf(e("category", "category", "anime", "cars", "nature", "space", "dark", "minimal", "superhero"), s("time", "time of day"), b("on", "false = stop")), S, H, false, "n:j2_wall_daily",
            k("roz wallpaper", "daily wallpaper", "auto wallpaper", "wallpaper roz badlo"), k("roz subah 7 baje anime wallpaper badal dena", "daily wallpaper band karo")),
        HfTools.T("wallpaper_photo", J, "🖼️ Photo ko wallpaper", "Set his latest gallery photo as wallpaper (or Share a photo to Friday → Wallpaper).", emptyList(), S, H, false, "n:j2_wall_photo",
            k("photo ko wallpaper", "is photo ko wallpaper", "last photo wallpaper"), k("meri last photo ko wallpaper bana do", "is photo ko wallpaper bana"))
    )
    override val OVERRIDES: List<HfTools.T> = listOf(
        HfTools.T("music_play", J, "🎵 Gaana bajao", "Play a song / artist / mood radio (gym, padhai, sad, romantic, travel, neend, party, bhakti) in Friday Music.",
            listOf(s("query", "song or search words"), e("mood", "mood / situation radio", *MOODS), s("artist", "singer / artist")), S, H, true, "n:j2_music_play",
            k("gaana", "song", "music", "bajao", "sunao", "radio", "गाना"), k("arijit singh ke gaane bajao", "gym wale gaane chalao")),
        HfTools.T("music_control", J, "⏯️ Music control", "Pause / resume / next / previous / stop the music.", listOf(e("action", "action", "pause", "play", "next", "previous", "stop")), S, H, true, "n:j2_music_control",
            k("agla gaana", "next song", "pause", "gaana band", "ruk ja gaana"), k("agla gaana chalao", "gaana pause karo"))
    )

    // ------------------------------------------------------------------ offline routes (precise: each needs its own anchor words)
    private val BRIEF = Regex("\\b(?:briefing|breifing|briefng|bifing)\\b|\\bsubah ki (?:report|briefing)\\b|\\bmorning (?:report|update)\\b")
    private val OFF = Regex("\\b(?:band|bandh|off|stop|mat|nahi chahiye|hatao|cancel)\\b")
    private val DAILY = Regex("\\b(?:roz|rozana|har din|daily|every day|everyday|har subah)\\b")
    private val CRIC = Regex("\\b(?:score|scor|match|wicket|wickets|cricket|criket)\\b")
    private val ALERT = Regex("\\b(?:alert|alerts|notify|notification|update dete rehna|updates? deta rehna|batate rehna|batata rehna|bata dena|batana jab)\\b")
    private val BILL = Regex("\\b(?:bill|receipt|rasid|raseed|invoice)\\b")
    private val TOTAL = Regex("\\b(?:total|kitna|kitne|amount|kul|jod)\\b")
    private val READW = Regex("\\b(?:padh|padho|padhke|padh ke|read|likha|likha hua|text|board|menu|sign)\\b")
    private val TRANSW = Regex("\\b(?:translate|translet|anuvad|anuvaad)\\b")
    private val MUSICW = Regex("\\b(?:gaana|gaane|gana|gane|song|songs|music|radio)\\b")
    private val WAW = Regex("\\b(?:whatsapp|watsapp|whatsap|wa)\\b")
    private val DRIVE = Regex("\\b(?:drive|google drive)\\b")
    private val SAVEW = Regex("\\b(?:save|daalo|daal do|rakh do|upload|backup)\\b")
    private val MEDIA = Regex("\\b(?:video|videos|photo|photos|tasveer|image|pic|reel|file)\\b")
    private val TRIP = Regex("\\b(?:trip|yatra|tour|safar)\\b")

    override fun route(t: String, raw: String): HfRouter.Route? {
        // translator mode (Assistant intercepts it before Bhasha on voice; this covers typed / notification / AI paths)
        if (J2Trans.stop(t)) return r("translator_mode", mapOf("on" to "false"))
        J2Trans.start(t)?.let { return r("translator_mode", mapOf("lang" to it)) }
        if (BRIEF.containsMatchIn(t)) {
            val tm = J2Brief.time(t)
            return when {
                OFF.containsMatchIn(t) && (DAILY.containsMatchIn(t) || Regex("\\bbriefing (?:band|off)").containsMatchIn(t)) -> r("briefing_schedule", mapOf("on" to "false"))
                tm != null || DAILY.containsMatchIn(t) -> r("briefing_schedule", if (tm != null) mapOf("time" to t) else emptyMap())
                else -> r("briefing_now")
            }
        }
        if (CRIC.containsMatchIn(t) && ALERT.containsMatchIn(t)) return r("cricket_alert", (J2Score.team(t)?.let { mapOf("team" to it) } ?: emptyMap()) + (if (OFF.containsMatchIn(t)) mapOf("on" to "false") else emptyMap()))
        if (BILL.containsMatchIn(t) && TOTAL.containsMatchIn(t) && !Regex("\\b(?:bijli|electricity|pay|bharo|bhar do|payment)\\b").containsMatchIn(t)) return r("bill_total")
        if (TRANSW.containsMatchIn(t) && (READW.containsMatchIn(t) && Regex("\\b(?:padh|padho|padhke|read|likha)\\b").containsMatchIn(t) || Regex("\\b(?:camera|photo)\\b").containsMatchIn(t)) && !Regex("\\bscreen\\b").containsMatchIn(t))
            return r("ocr_translate", Regex("\\b(english|angrezi|hindi|tamil|telugu|marathi|bengali|bangla|gujarati|punjabi|kannada|malayalam|urdu|spanish|french|german|japanese|chinese|korean|arabic|russian|nepali)\\b").find(t)?.let { mapOf("lang" to it.value) } ?: emptyMap())
        if ((Regex("\\bsleep timer\\b").containsMatchIn(t) || MUSICW.containsMatchIn(t) && OFF.containsMatchIn(t) && Regex("\\b(?:baad|bad|me|mein|tak)\\b").containsMatchIn(t)) && !Regex("\\balarm\\b").containsMatchIn(t)) {
            J2Mood.sleepMinutes(t)?.let { return r("music_sleep_timer", mapOf("minutes" to it.toString())) }
            if (Regex("\\bsleep timer\\b").containsMatchIn(t) && OFF.containsMatchIn(t)) return r("music_sleep_timer", mapOf("minutes" to "0"))
        }
        if (Regex("\\b(?:headset|headphone|earphone|earphones|earbuds|handsfree) (?:ka |ke |wala )?button\\b").containsMatchIn(t)) return r("headset_wake", mapOf("on" to (!OFF.containsMatchIn(t)).toString()))
        // mood radio: "gym radio", "padhai wala radio" (plain "sad song chala do" stays with the old router → music_play, mood picked inside)
        if (Regex("\\bradio\\b").containsMatchIn(t) && J2Mood.mood(t) != null && !Regex("\\b(?:fm|youtube|yt)\\b").containsMatchIn(t)) return r("music_play", mapOf("mood" to J2Mood.mood(t)!!))
        // WhatsApp read-out: only the narrow shapes (the broad "whatsapp ke naye msg" stays read_notifications)
        J2Wa.senderAsked(t)?.let { n -> if (WAW.containsMatchIn(t) || Regex("\\bne (?:kya )?(?:bheja|likha|msg kiya|message kiya)\\b").containsMatchIn(t)) return r("whatsapp_read", mapOf("sender" to n)) }
        if (WAW.containsMatchIn(t) && Regex("\\b(?:last|aakhri|pichle|latest) (?:\\d+ )?(?:messages|message|msg|msgs|chats)\\b").containsMatchIn(t) && Regex("\\b(?:padho|padh|sunao|suna|read|batao)\\b").containsMatchIn(t)) return r("whatsapp_read")
        // Drive: save the last RESULT (media words stay with drive_save)
        if (DRIVE.containsMatchIn(t) && SAVEW.containsMatchIn(t) && !MEDIA.containsMatchIn(t) && Regex("\\b(?:summary|jawab|result|text|notes|note|list|plan|ye|isko|iska|ise|answer|points)\\b").containsMatchIn(t)) return r("drive_save_result")
        if (TRIP.containsMatchIn(t) && Regex("\\b(?:reminder|reminders|yaad dila|yaad dilana)\\b").containsMatchIn(t) && !Regex("\\b\\d{1,2}\\s*(?:baje|bje)\\b").containsMatchIn(t)) return r("trip_reminders")
        if (TRIP.containsMatchIn(t) && Regex("\\bpdf\\b").containsMatchIn(t)) return r("trip_pdf")
        J2Wall.parse(t)?.let { d -> return r("wallpaper_daily", if (!d.on) mapOf("on" to "false") else mapOf("category" to d.category, "time" to t)) }
        if (Regex("\\b(?:is|iss|ye|meri|last|latest|abhi wali|pichli) (?:photo|tasveer|pic|image) ko wall ?paper\\b").containsMatchIn(t)) return r("wallpaper_photo")
        return null
    }

    private fun flag(a: Map<String, String>): Boolean = a["on"]?.lowercase(Locale.ROOT)?.let { it != "false" && it != "0" && it != "off" } ?: true

    override fun native(ctx: Context, name: String, a: Map<String, String>, heard: String): HfResults.R? = when (name) {
        "j2_brief_now" -> { val b = J2Briefing.build(ctx); HandsFree.show("briefing_now", b.card, b.spoken, mapOf("text" to b.card)) }
        "j2_brief_set" -> if (!flag(a) || (OFF.containsMatchIn(HfText.norm(heard)) && BRIEF.containsMatchIn(HfText.norm(heard)) && a["time"].isNullOrBlank())) { J2Briefing.off(ctx); HandsFree.show("briefing_schedule", "☀️ Roz ki briefing band kar di.", "Roz ki briefing band.") }
            else { val tm = J2Brief.time(a["time"].orEmpty().ifBlank { heard }) ?: J2Briefing.time(ctx) ?: (8 to 0); J2Briefing.set(ctx, tm.first, tm.second)
                HandsFree.show("briefing_schedule", "☀️ Roz ${J2Brief.hhmm(tm.first, tm.second)} briefing: mausam, aaj ke events (calendar), reminders aur top news — bolke + notification mein. Band: \"briefing band karo\".", "Theek hai, roz ${J2Brief.hhmm(tm.first, tm.second)} briefing dunga.", mapOf("time" to "${tm.first}:${tm.second}")) }
        "j2_cricket_alert" -> if (!flag(a) || OFF.containsMatchIn(HfText.norm(heard)) && ALERT.containsMatchIn(HfText.norm(heard))) { J2Cricket.off(ctx); HandsFree.show("cricket_alert", "🏏 Score alert band.", "Score alert band kar diya.") }
            else { val team = a["team"].orEmpty().ifBlank { J2Score.team(HfText.norm(heard)) ?: "india" }.lowercase(Locale.ROOT); J2Cricket.on(ctx, team)
                HandsFree.show("cricket_alert", "🏏 ${team.replaceFirstChar { it.uppercase() }} score alert ON: har wicket, team ke 50/100/150… run aur result pe notification + awaaz (har 3 min check). Band: \"score alert band karo\".", "${team.replaceFirstChar { it.uppercase() }} ka score alert chalu. Wicket aur result pe bataunga.", mapOf("team" to team)) }
        "j2_vision" -> J2See.look(ctx, a["question"].orEmpty().ifBlank { heard })
        "j2_ocr_translate" -> J2See.ocrTranslate(ctx, a["lang"].orEmpty(), heard)
        "j2_bill_total" -> J2See.bill(ctx)
        "j2_sleep" -> J2Music.sleep(ctx, a["minutes"]?.toIntOrNull() ?: J2Mood.sleepMinutes(heard) ?: 30)
        "j2_headset" -> { val on = flag(a) && !OFF.containsMatchIn(HfText.norm(heard)); V146J2Headset.set(ctx, on)
            HandsFree.show("headset_wake", if (on) "🎧 Headset button: lamba dabao ya do baar dabao = Friday sunega. Ek baar = play/pause. (Jab Friday Music media app ho tab.)" else "🎧 Headset button wala Friday band. Button ab sirf music chalayega.",
                if (on) "Headset button lamba dabao, main sunne lagunga." else "Headset button wala Friday band.") }
        "j2_wa_read" -> V146J2Wa.read(ctx, a["sender"].orEmpty().ifBlank { J2Wa.senderAsked(heard) ?: "" })
        "j2_drive_save" -> J2Drive.save(ctx, a["name"].orEmpty())
        "j2_trip_rem" -> J2TripTools.reminders(ctx)
        "j2_trip_pdf" -> J2TripTools.sharePdf(ctx)
        "j2_translator" -> if (!flag(a) || J2Trans.stop(heard)) V146J2Translator.stop(ctx)
            else V146J2Translator.start(ctx, a["lang"].orEmpty().let { l -> Langs.REAL.firstOrNull { it.code == l.lowercase(Locale.ROOT) || it.name.equals(l, true) || it.aliases.contains(l.lowercase(Locale.ROOT)) }?.code } ?: J2Trans.start(heard) ?: "en")
        "j2_wall_daily" -> { val d = if (!flag(a)) J2Wall.Daily(false, "", 0, 0) else { val tm = J2Brief.time(a["time"].orEmpty().ifBlank { heard }) ?: (8 to 0)
                J2Wall.Daily(true, a["category"].orEmpty().ifBlank { J2Wall.category(heard) ?: "nature" }, tm.first, tm.second) }
            J2DailyWall.set(ctx, d)
            if (!d.on) HandsFree.show("wallpaper_daily", "🖼️ Roz ka wallpaper band.", "Roz wallpaper badalna band.")
            else HandsFree.show("wallpaper_daily", "🖼️ Roz ${J2Brief.hhmm(d.h, d.m)} naya ${d.category} wallpaper (home + lock). Pasand na aaye: \"pichla wallpaper wapas\". Band: \"daily wallpaper band karo\".", "Theek hai, roz ${J2Brief.hhmm(d.h, d.m)} naya ${d.category} wallpaper lagaunga.", mapOf("category" to d.category)) }
        "j2_wall_photo" -> J2DailyWall.fromLatestPhoto(ctx)
        "j2_music_play" -> J2Music.play(ctx, a, heard)
        "j2_music_control" -> J2Music.control(ctx, a["action"].orEmpty(), heard)
        else -> null
    }
}
