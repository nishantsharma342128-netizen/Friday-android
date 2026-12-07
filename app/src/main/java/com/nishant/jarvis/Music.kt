package com.nishant.jarvis

import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import kotlin.random.Random

/**
 * v1.25 "JARVIS Music" (Nishant, Oct 29 7:12 AM: "uski khud ki ek song ki library ho … mai usse bolu ye song play kar aur wo apne app par
 * search karke hi chla de" · "download karke nahi rakhna online bhi load kar sakta hai na").
 *
 * Pure logic (no Android), unit-tested:
 *  - [MusicCmd]     Hinglish/English music commands → action + clean search query (with the edit-context guard for FRIDAY's editor).
 *  - [MusicParse]   keyless search parsers: YouTube Music InnerTube (WEB_REMIX search + "next"/radio) and youtube.com results page fallback.
 *  - [MusicRank]    prefers the real song (official audio / lyrical / Topic) over covers, shorts, status clips, 8D, karaoke…
 *  - [MusicQueue]   queue + repeat + shuffle; [MusicState] persists queue, favourites, history and the ⚙️ choices as JSON.
 *  - [MusicSource]  in-app (stream) / phone songs / external app decision; [MusicApps] the installed-app handoff plans.
 *  - [FocusGate]    pause while JARVIS listens/speaks, then resume.
 * Nothing is downloaded or saved: in-app playback is YouTube's own embedded player (its ads/terms stay), phone songs play from MediaStore.
 */

/** One playable song. [source] "yt" (stream, [id] = YouTube video id) or "local" ([uri] = content uri). */
data class Track(val id: String, val title: String, val artist: String = "", val album: String = "", val durSec: Int = 0,
                 val thumb: String = "", val source: String = "yt", val uri: String = "", val kind: String = "") {
    val key: String get() = "$source:$id"
    val line: String get() = if (artist.isBlank()) title else "$title · $artist"
    fun toJson(): JSONObject = JSONObject().put("id", id).put("t", title).put("a", artist).put("al", album).put("d", durSec).put("th", thumb)
        .put("s", source).put("u", uri).put("k", kind)
    companion object {
        fun of(o: JSONObject) = Track(o.optString("id"), o.optString("t"), o.optString("a"), o.optString("al"), o.optInt("d"), o.optString("th"),
            o.optString("s", "yt").ifBlank { "yt" }, o.optString("u"), o.optString("k"))
        fun thumbFor(id: String) = "https://i.ytimg.com/vi/$id/hqdefault.jpg"
        /** "4:22" / "1:02:03" → seconds. */
        fun dur(s: String?): Int { val p = (s ?: "").trim().split(":").mapNotNull { it.trim().toIntOrNull() }; if (p.isEmpty() || p.size > 3) return 0
            return p.fold(0) { acc, v -> acc * 60 + v } }
        fun fmt(sec: Int): String = if (sec <= 0) "" else if (sec >= 3600) String.format(Locale.ROOT, "%d:%02d:%02d", sec / 3600, sec / 60 % 60, sec % 60) else String.format(Locale.ROOT, "%d:%02d", sec / 60, sec % 60)
    }
}

// =============================================================================== commands
object MusicCmd {
    enum class Src { IN_APP, LOCAL, EXTERNAL }

    sealed class Cmd {
        /** [query] = what to search; [label] = what he asked for (for replies); [collection] = artist/mood/era list (queue many) vs one title. */
        data class Play(val query: String, val label: String, val collection: Boolean = false, val src: Src? = null, val app: String? = null) : Cmd()
        object Favourites : Cmd()
        /** "meri playlist chala" / "tere liye mix chala" → the taste mix (falls back to favourites while history is small). */
        object Mix : Cmd()
        /** "kuch naya suggest kar" ([similar]=false) / "aisa hi aur chala", "mere mood ke gaane" ([similar]=true). */
        data class Recommend(val similar: Boolean) : Cmd()
        object Dislike : Cmd()
        object ClearHistory : Cmd()
        object Next : Cmd()
        object Prev : Cmd()
        object Pause : Cmd()
        object Resume : Cmd()
        object Stop : Cmd()
        object Repeat : Cmd()
        object Shuffle : Cmd()
        object WhatsPlaying : Cmd()
        object Doctor : Cmd()   // v1.26 "music check karo" → 🎵 Music Doctor
        object AddFavourite : Cmd()
        data class Volume(val up: Boolean) : Cmd()
        override fun toString(): String = this::class.java.simpleName
    }

    /** [active] = a JARVIS Music session exists (playing or paused); [paused]; [isOther] = "this is an app / phone feature, not a song"
     *  (installed app name, a JARVIS screen, a phone command) — only asked for weak verbs ("X chala" / "X laga"). */
    data class Ctx(val active: Boolean = false, val paused: Boolean = false, val isOther: (String) -> Boolean = { false })

    private const val MW = "(?:gaana|gaane|gana|gane|ganna|gaano|gaanon|song|songs|geet|bhajan|bhajans|track|tracks|music|nagme|naghme|qawwali|ghazal|ghazals)"
    private val MUSIC_WORD = Regex("(?:^|\\s)$MW(?:\\s|$)")
    private const val STRONG = "(?:bajaao|sunaao|bajao|baja do|baja de|baja|bajana|bajaiye|bajaao|sunao|suna do|suna de|suna|sunaiye|sunwao|play karo|play kar do|play kar de|play kar|play kardo|play karna|play kariye|play)"
    private const val WEAK = "(?:chalaao|chalaa do|chalaa|lagaao|chala do|chala de|chalado|chalao|chala|chalaiye|chalana|laga do|laga de|lagado|lagao|laga|chalu karo|chalu kar do|chalu kar|chalu|start karo|start kar)"
    private const val TAIL = "(?:\\s+(?:do|de|dena|na|please|plz|yaar|yar|bhai|zara|abhi|jaldi|ji|sir))*"
    /** FRIDAY's editor keeps these (as in v1.23/v1.24): "is reel mein ye song daal", "video ka music badal", "bgm hata". */
    private val EDIT_CTX = Regex("\\b(?:video|videos|reel|reels|edit|editing|editor|clip|clips|captions?|subtitles?|bgm|background music|slow motion|slowmo|transition|transitions|beat sync|template|studio|timeline|cut|cuts|footage|vlog|montage|shorts? video|3d|scene)\\b")
    private val QUESTION = Regex("^(?:kya|kaun|kon|kaunsa|konsa|kitne|kitna|kaise|kab|kyu|kyun|why|what|which|how|who|when|is|are|do|does|tell|batao|bata)\\b")
    /** Weak "X chala/laga" where X is clearly not a song. */
    private val NOT_SONG = Regex("\\b(?:alarm|timer|reminder|torch|flash|flashlight|wifi|wi fi|bluetooth|hotspot|data|dnd|silent|vibrate|brightness|screenshot|camera|selfie|call|phone|fan|ac|light|tv|app|apps|game|games|mode|theme|wallpaper|hud|setting|settings|youtube|you tube|whatsapp|instagram|facebook|chrome|maps|map|gps|location|trip|stopwatch|recording|recorder|scanner|calculator|calendar|clock|kahani|story|news|khabar|mausam|weather|cricket|rates|game|ludo|pubg|bgmi|free fire|freefire|jarvis|friday|edith|joke|jokes|chutkula|chutkule|shayari|shayri|kavita|poem|kahaniya|headlines|quote|quotes|fact|facts|score|time|samay|baat|baatein|message|messages|notification|notifications|sms|email|mail|ghanti|siren|bell|horn|taali|ringtone wala|recipe|recipes|dashboard|power pack|reminders?|kuch|kuchh|kuch bhi|something|awaaz|padh|padhke|read|screen|naam|dua|jawab|answer|result|update|updates|status)\\b")

    data class App(val id: String, val label: String, val pkgs: List<String>, val aliases: List<String>)

    fun norm(text: String): String {
        var t = TextUtil.plain(text)
        t = t.replace(Regex("^(?:(?:hey|ok|okay|oye|arre|are)\\s+)?(?:jarvis|friday|edith|jarvish)\\s+"), "")
        t = t.replace(Regex("^(?:zara|please|plz|ek|ab|abhi|bhai|yaar|mujhe|mere liye|meri liye)\\s+"), "")
        t = t.replace(Regex("^(?:zara|please|plz|ek|ab|abhi)\\s+"), "")
        t = t.replace(Regex("\\s+(?:please|plz|yaar|yar|bhai|zara|na|ji|sir|jaldi)$"), "")
        return t.trim()
    }

    fun parse(text: String, ctx: Ctx = Ctx()): Cmd? {
        val t = norm(text)
        if (t.isBlank()) return null
        // "video song" / "music video" / "lyrical video" are songs, not edits
        val forGuard = t.replace(Regex("\\b(?:video song|video songs|video gaana|video gaane|music video|lyrical video|lyrics video|full video song|official video)\\b"), " song ")
        if (EDIT_CTX.containsMatchIn(forGuard)) return null
        if (MusicDoctor.isAsk(t)) return Cmd.Doctor
        taste(t, ctx)?.let { return it }
        control(t, ctx)?.let { return it }
        favourites(t)?.let { return it }
        return play(t, ctx)
    }

    // ---- controls (only while a JARVIS Music session exists, so the old phone media keys keep working for Spotify etc.)
    private fun control(t: String, ctx: Ctx): Cmd? {
        if (!ctx.active) return null
        val v = "(?:$TAIL)"
        val opt = "(?:\\s+(?:kar|karo|kar do|kar de|kardo|karna|do|de))?"
        if (Regex("^(?:agla|agle|agli|next|aage ka|aage wala|dusra|doosra|dusra wala|naya|skip)(?:\\s+(?:wala|gaana|gana|song|track|music))?(?:\\s+(?:chala|chalao|chala do|laga|lagao|baja|bajao|play|play karo|play kar|sunao|kar|karo|kar do|do|de))?$v$").matches(t) ||
            Regex("^(?:skip|next)(?:\\s+(?:kar|karo|kar do|song|gaana))?$v$").matches(t) ||
            Regex("^(?:gaana|gana|song|track|music)\\s+(?:badal|badlo|badal do|badal de|change|change karo|change kar|change kar do|skip|skip karo|skip kar)$v$").matches(t)) return Cmd.Next
        if (Regex("^(?:pichla|pichhla|pichle|pichhle|purana wala|pehle wala|pehla wala|previous|prev|back|peeche wala|wapas wala|last wala)(?:\\s+(?:wala|gaana|gana|song|track))?(?:\\s+(?:chala|chalao|chala do|laga|lagao|baja|bajao|play|play karo|play kar|sunao|kar|karo|do))?$v$").matches(t)) return Cmd.Prev
        if (Regex("^(?:(?:gaana|gana|song|music|track)\\s+)?(?:ruk|ruko|rukja|ruk ja|ruk jao|rok|roko|rok do|rok de|pause|pause karo|pause kar|pause kar do|thamba|hold|wait|ek minute|ek min|thoda ruk|thoda ruko)(?:\\s+(?:gaana|gana|song|music))?$opt$v$").matches(t) ||
            Regex("^(?:pause|stop)?\\s*(?:gaana|gana|song|music)\\s+(?:pause|pause kar|pause karo|ruko|roko|rok do)$v$").matches(t)) return Cmd.Pause
        if (Regex("^(?:(?:gaana|gana|song|music)\\s+)?(?:band|bandh|stop|off|khatam)(?:\\s+(?:gaana|gana|song|music))?(?:\\s+(?:kar|karo|kar do|kar de|kardo|ho jao|do))?$v$").matches(t) && Regex("\\b(?:gaana|gana|song|music|band|bandh|stop)\\b").containsMatchIn(t) &&
            !(t == "stop" || t == "band karo" || t == "band kar" || t == "band")) return Cmd.Stop
        if (t == "stop" || t == "band karo" || t == "band kar" || t == "band" || t == "stop karo") return Cmd.Stop
        if (Regex("^(?:(?:gaana|gana|song|music)\\s+)?(?:chala|chalao|chala do|chalu|chalu karo|chalu kar|resume|resume karo|play|play karo|play kar|continue|phir se chala|phir se chalao|wapas chala|wapas chalao|aage chala|aage chalao|baja|bajao)(?:\\s+(?:gaana|gana|song|music))?$opt$v$").matches(t) && ctx.paused) return Cmd.Resume
        if (Regex("^(?:play|resume|chala|chalao|chalu)$").matches(t)) return Cmd.Resume
        if (Regex("\\b(?:repeat|loop|ek aur baar|ek baar aur|dobara bajao|dobara chalao|phir se bajao|phir se sunao|baar baar)\\b").containsMatchIn(t) && t.split(" ").size <= 6) return Cmd.Repeat
        if (Regex("\\b(?:shuffle|shufle|suffle|mix kar|mix karo|ulta pulta|random)\\b").containsMatchIn(t) && t.split(" ").size <= 6) return Cmd.Shuffle
        if (Regex("^(?:ye|yeh|ya|is|iss|abhi|ab)?\\s*(?:gaana|gana|song|kya|kaun sa|kaunsa|konsa)?\\s*(?:gaana|gana|song)?\\s*(?:kaunsa|konsa|kaun sa|kon sa|kya|which|what)\\s+(?:hai|he|h|chal raha hai|chal raha|baj raha hai|baj raha)?(?:\\s*\\??)?$").matches(t) ||
            Regex("\\b(?:gaane ka naam|gane ka naam|song ka naam|song name|song kaunsa|gaana kaunsa|kaunsa gaana|konsa gaana|kaunsa song|konsa song|kya chal raha|kya baj raha|what s playing|whats playing|what is playing|which song|now playing|kiska gaana|kis film ka)\\b").containsMatchIn(t)) return Cmd.WhatsPlaying
        if (Regex("\\b(?:favou?rites?|favs?|fav list|pasandida|pasand ki list|liked|like|❤)\\b").containsMatchIn(t) && Regex("\\b(?:daal|daalo|dalo|daal do|add|save|rakh|rakho|rakh lo|rakh do|kar|karo|kar do|mein|me|mai|list)\\b").containsMatchIn(t) &&
            !Regex("\\b(?:chala|chalao|bajao|play|sunao|lagao|kholo|khol|dikhao)\\b").containsMatchIn(t)) return Cmd.AddFavourite
        if (Regex("^(?:ye|yeh|is|iss)?\\s*(?:gaana|gana|song)\\s+(?:bahut |bohot |bht |mast |)?(?:pasand|achha|accha|mast)\\s+(?:hai|he|aaya|laga)$").matches(t)) return Cmd.AddFavourite
        // v1.58 "ye gaana like kar", "like kar do", "isko like karo", "pasand hai", "mujhe ye pasand aaya"
        if (Regex("^(?:mujhe\\s+)?(?:ye|yeh|is|iss|isko|ise|isse)?\\s*(?:gaana|gana|song|gaane ko|song ko)?\\s*(?:bahut |bohot |bht |mast )?(?:pasand (?:hai|he|aaya|aa gaya|aya)|like (?:kar|karo|kar do|kar de|kardo|karna|kiya)|♥|❤️?)$").matches(t)) return Cmd.AddFavourite
        val vol = Regex("\\b(?:awaaz|awaz|aawaz|aawaaz|avaaz|volume|sound|aavaj|awaj)\\b").containsMatchIn(t)
        if (vol || Regex("^(?:gaana|music|song)\\s+(?:tez|dheere|dheema|dheeme|loud|low)").containsMatchIn(t)) {
            if (Regex("\\b(?:badha|badhao|badha do|bada|bada do|badi|tez|tej|up|zyada|jyada|high|loud|full|unchi|ooncha|upar)\\b").containsMatchIn(t)) return Cmd.Volume(true)
            if (Regex("\\b(?:kam|ghata|ghatao|dheere|dheema|dheemi|down|low|halka|halki|neeche|niche|chhota|thoda kam)\\b").containsMatchIn(t)) return Cmd.Volume(false)
        }
        return null
    }

    // ---- taste: mixes, suggestions, dislike, history
    private fun taste(t: String, ctx: Ctx): Cmd? {
        val playV = "(?:chala|chalao|chala do|bajao|baja do|baja|play|play karo|play kar|sunao|suna do|laga|lagao|laga do|shuru karo|start karo|chalu karo)"
        if (Regex("^(?:(?:tere|tumhare|mere|meri|apna|apni|jarvis ka|jarvis ki) )?(?:liye )?(?:wala |wali )?(?:mix|daily mix|mera mix|meri playlist|mera playlist|my playlist|my mix|tere liye mix|mere liye mix|mere liye playlist|tere liye playlist)(?: (?:wala|wali))?(?: $playV)?(?: (?:do|de|na|please))*$").matches(t) ||
            Regex("^(?:tere|mere) liye (?:mix|playlist|gaane)(?: $playV)?(?: (?:do|de|na))*$").matches(t)) return Cmd.Mix
        if (Regex("\\b(?:kuch naya|kuchh naya|kuch new|naye gaane suggest|new songs suggest|koi naya gaana|naya gaana suggest|suggest kar|suggest karo|recommend kar|recommend karo|kuch suggest|gaane suggest|songs suggest|discover)\\b").containsMatchIn(t) &&
            !Regex("\\b(?:video|reel|caption|title|idea|ideas|naam|name|hook)\\b").containsMatchIn(t)) return Cmd.Recommend(false)
        if (Regex("\\b(?:aisa hi aur|aise hi aur|aisa hi kuch|aise hi gaane|isi tarah ke|is jaise|isi jaisa|isi jaise|similar songs|similar gaane|more like this|mere mood ke|mood ke gaane|mood ka gaana|mere taste ke|meri pasand ke)\\b").containsMatchIn(t)) return Cmd.Recommend(true)
        if (ctx.active && Regex("^(?:ye|yeh|is|iss)?\\s*(?:gaana|gana|song)?\\s*(?:pasand nahi|pasand nahin|achha nahi|accha nahi|bekar hai|bakwas hai|bakwaas hai|bekaar hai|mat chalana|dobara mat|nahi chahiye|i don t like|dont like|don t like|bekar|bakwas|bakwaas)(?:\\s+(?:hai|he|aaya|laga|chala|chalana))?(?:\\s+(?:isko|ise|ye))?$").matches(t)) return Cmd.Dislike
        if (Regex("^(?:(?:music|gaano|gaanon|gaane|songs|song|gaana|listening|sunne) (?:ki |ka )?)(?:history|record|list)(?: ko)? (?:saaf|clear|delete|mita|mitao|hata|hatao)(?: (?:kar|karo|kar do|kar de|do))?$").matches(t) ||
            (ctx.active && Regex("^history(?: ko)? (?:saaf|clear|delete|mita|mitao)(?: (?:kar|karo|kar do|kar de|do))?$").matches(t))) return Cmd.ClearHistory
        return null
    }

    /** favourite / favorite / favrate / favorit / favourit / favret / faverate / fevorite (+s). */
    const val FAV_SPELL = "f[ae]v(?:ou?|a|e)?r(?:i|a|e)?t(?:e)?s?"
    // ---- "mera playlist chala", "favourites chala", "pasandida gaane bajao"
    private fun favourites(t: String): Cmd? {
        // v1.58 (his 5:49 AM ask "mere favorite song chala … like wale songs chala de"): STT spellings favrate/favorit/fevorite, "like wale", "pasand wale"
        val fav = Regex("\\b(?:mera playlist|meri playlist|my playlist|playlist|$FAV_SPELL|favs?|pasandida|pasandeeda|pasand wale|pasand wali|pasand ke|pasand kiye(?: hue| huye)?|liked songs|liked|like wale|like wali|like kiye(?: hue| huye| gaye)?|like kiya hua|like kare(?: hue| huye)?|mere favourite|favourite gaane|favorite songs|dil wale)\\b").containsMatchIn(t)
        if (!fav) return null
        if (!Regex("\\b(?:chala|chalao|chala do|bajao|baja do|baja|play|play karo|play kar|sunao|suna do|laga|lagao|laga do|shuru|start|chalu)\\b").containsMatchIn(t)) return null
        if (Regex("\\b(?:daal|daalo|add|save|rakh)\\b").containsMatchIn(t)) return null
        return Cmd.Favourites
    }

    // ---- play: "Tum Hi Ho chala", "Arijit ke gaane bajao", "play Believer", "Spotify pe Kesariya chala", "phone se Kesariya chala"
    private fun play(t0: String, ctx: Ctx): Cmd? {
        var t = t0
        if (t.startsWith("play store") || t.startsWith("playstore")) return null
        if (QUESTION.containsMatchIn(t) && !Regex("^(?:play|bajao|sunao)\\b").containsMatchIn(t)) {
            // "kya tum gaana chala sakte ho" → not a request with a song in it
            return null
        }
        // explicit place
        var app: String? = null; var src: Src? = null
        for (a in MusicApps.ALL) {
            for (al in a.aliases.sortedByDescending { it.length }) {
                val r = Regex("(?:^|\\s)(?:$al)\\s+(?:pe|par|mein|me|mai|main|on|se|in|wala|app pe|app par|app mein)(?=\\s|$)")
                if (r.containsMatchIn(t)) { app = a.id; src = Src.EXTERNAL; t = r.replace(t, " ").replace(Regex("\\s+"), " ").trim(); break }
                val r2 = Regex("\\s+(?:on|in)\\s+(?:$al)$")
                if (r2.containsMatchIn(t)) { app = a.id; src = Src.EXTERNAL; t = r2.replace(t, "").trim(); break }
            }
            if (app != null) break
        }
        // plain YouTube (the video app) keeps the old v1.5 path: "YouTube pe X chalao"
        if (app == null && Regex("\\b(?:youtube|you tube|utube|yt)\\b").containsMatchIn(t)) return null
        val localR = Regex("(?:^|\\s)(?:(?:mere |apne )?phone (?:se|ke|ka|ki|mein se|me se|mai se|wala|wale|mein|me|mai)|phone ke andar (?:wala|wale|ka|ke)?|local|offline|downloaded|download kiye hue|download wala|download wale|saved|memory (?:se|wala|wale))(?=\\s|$)")
        if (app == null && localR.containsMatchIn(t)) { src = Src.LOCAL; t = localR.replace(t, " ").replace(Regex("\\s+"), " ").trim() }
        if (app == null && Regex("(?:^|\\s)online(?:\\s+(?:se|wala|search karke))?(?=\\s|$)").containsMatchIn(t)) { src = Src.IN_APP; t = t.replace(Regex("(?:^|\\s)online(?:\\s+(?:se|wala|search karke))?(?=\\s|$)"), " ").replace(Regex("\\s+"), " ").trim() }

        var strong = false
        var body: String? = null
        Regex("^(?:play|bajao|sunao)\\s+(?:me\\s+|mujhe\\s+)?(.+?)$TAIL$").matchEntire(t)?.let { body = it.groupValues[1]; strong = true }
        if (body == null) Regex("^(.+?)\\s+$STRONG$TAIL$").matchEntire(t)?.let { body = it.groupValues[1]; strong = true }
        if (body == null) Regex("^(?:mujhe\\s+)?(.+?)\\s+(?:sunna hai|sunna h|sunni hai|sunna chahta hoon|sunna chahta hu|sunna|sunte hain|sunte hai)$TAIL$").matchEntire(t)?.let { body = it.groupValues[1]; strong = true }
        if (body == null) Regex("^(.+?)\\s+$WEAK$TAIL$").matchEntire(t)?.let { body = it.groupValues[1] }
        if (body == null && src != null && app != null) { body = t.ifBlank { null }; strong = true }
        var hasMw = MUSIC_WORD.containsMatchIn(" " + (body ?: t) + " ")
        if (body == null) {
            // a bare "90s romantic songs" / "Arijit ke gaane" / "Kishore Kumar ke purane gaane" (no verb) is still a request
            if (Regex("^(.+?)\\s+(?:songs|gaane|gane|hits|mashup|jukebox|playlist|lofi|nagme|ghazals|bhajans)$").matches(t) && t.split(" ").size in 2..8) { body = t; strong = true }
            else return null
        }
        var b = body!!.trim()
        if (b.startsWith("play store")) return null
        if (Regex("^(?:karo|kar|kar do|kar de|do|de|it|this|now|abhi|na|please|music|gaana|song)$").matches(b) && !Regex("^(?:music|gaana|song)$").matches(b)) return if (ctx.active) Cmd.Resume else null
        b = b.replace(Regex("^(?:koi|ek|kuch|zara|accha|achha|badhiya|mast)\\s+"), "").trim()
        b = b.replace(Regex("\\s+(?:wala|wale|wali|vala|vale|waala)$"), "").trim()
        hasMw = MUSIC_WORD.containsMatchIn(" $b ")
        if (!hasMw) {
            if (NOT_SONG.containsMatchIn(b) || ctx.isOther(b)) return null
            if (!strong && b.split(" ").size > 9) return null
        }
        if (b.isBlank()) return null
        return build(b, src, app)
    }

    private val ERA = mapOf("purane" to "old", "purana" to "old", "puraane" to "old", "purani" to "old", "old" to "old", "naye" to "new", "naya" to "new", "nayi" to "new", "latest" to "latest",
        "romantic" to "romantic", "pyaar" to "romantic", "pyar" to "romantic", "love" to "love", "sad" to "sad", "dard bhare" to "sad", "dard" to "sad", "dukhi" to "sad", "emotional" to "sad",
        "party" to "party", "dance" to "dance", "gym" to "workout", "workout" to "workout", "bhakti" to "bhakti", "devotional" to "devotional", "lofi" to "lofi", "sufi" to "sufi",
        "punjabi" to "punjabi", "haryanvi" to "haryanvi", "bhojpuri" to "bhojpuri", "english" to "english", "hollywood" to "english", "hindi" to "hindi", "bollywood" to "bollywood",
        "trending" to "trending", "top" to "top", "hit" to "hit", "hits" to "hits", "superhit" to "superhit", "shaadi" to "wedding", "wedding" to "wedding", "rap" to "rap", "chill" to "chill",
        "neend" to "sleep", "sone ke liye" to "sleep", "motivational" to "motivational", "garba" to "garba", "holi" to "holi", "retro" to "retro", "classic" to "classic")
    private val DECADE = Regex("\\b(?:(?:19)?([5-9]0)s|(?:19)?([5-9]0) ke|(?:19)?([5-9]0) wale|(?:20)?(00)s|2000s|2010s|(?:20)?(10)s)\\b")

    /** Clean query + whether it is a list (artist/era/mood) rather than one title. */
    fun build(body: String, src: Src? = null, app: String? = null): Cmd.Play {
        var b = " " + body.replace(Regex("\\s+"), " ").trim() + " "
        val words = b.trim().split(" ")
        val plural = Regex("\\s(?:songs|gaane|gane|gaano|gaanon|nagme|naghme|tracks|hits|bhajans|ghazals|playlist|mashup|jukebox|collection)\\s").containsMatchIn(b)
        val artist = Regex("^\\s*(.+?)\\s+(?:ke|ka|ki|kay)\\s+(?:(?:sabse\\s+)?(?:\\S+\\s+){0,2})?(?:songs|gaane|gane|gaana|gana|song|nagme|bhajan|bhajans|ghazals|hits)\\s*$").find(b)
        val moods = ERA.keys.filter { Regex("\\s" + Regex.escape(it) + "\\s").containsMatchIn(b) }
        val dec = DECADE.find(b)
        val collection = plural || (artist != null && words.size <= 7) || ((moods.isNotEmpty() || dec != null) && MUSIC_WORD.containsMatchIn(b))
        // Hinglish → search words
        var q = b
        if (dec != null) { val d = dec.groupValues.drop(1).firstOrNull { it.isNotBlank() } ?: ""; val dd = if (d == "00") "2000s" else if (d == "10") "2010s" else if (d.isNotBlank()) "${d}s" else dec.value
            q = q.replace(dec.value, " $dd ") }
        for ((k, v) in ERA.entries.sortedByDescending { it.key.length }) q = q.replace(Regex("\\s" + Regex.escape(k) + "(?=\\s)"), " $v")
        q = q.replace(Regex("\\s(?:ke|ka|ki|kay)\\s(?=(?:\\S+\\s){0,3}?(?:songs|gaane|gane|gaana|gana|song|nagme|bhajan|hits|old|new|sad|romantic)\\s)"), " ")
        q = q.replace(Regex("\\s(?:gaane|gane|gaano|gaanon|nagme|naghme)\\s"), " songs ").replace(Regex("\\s(?:gaana|gana|ganna|geet)\\s"), " song ")
        q = q.replace(Regex("\\s(?:wala|wale|wali|vala|vale)\\s"), " ").replace(Regex("\\s(?:sabse|bahut|bohot|thode|kuch|koi)\\s"), " ")
        q = q.replace(Regex("\\s+"), " ").trim()
        q = q.replace(Regex("\\b(songs?|old|new)( \\1\\b)+"), "$1")
        // a bare "gaana chala" / "music laga" / "koi song sunao" → a good default list
        val bare = Regex("^(?:song|songs|music|track|tracks|bhajan)$").matches(q)
        if (bare) return Cmd.Play("bollywood hits", "kuch achhe gaane", true, src, app)
        val single = !collection
        // "Tum Hi Ho song" → "Tum Hi Ho"
        if (single) q = q.replace(Regex("\\s(?:song|track)$"), "").trim().ifBlank { q }
        val label = body.replace(Regex("\\s+"), " ").trim()
        return Cmd.Play(q, label, !single, src, app)
    }
}

// =============================================================================== keyless search parsers (fixtures in tests)
object MusicParse {
    data class Result(val tracks: List<Track>, val corrected: String? = null)

    /** music.youtube.com/youtubei/v1/search (WEB_REMIX, "songs"/"videos" filter) → tracks. */
    fun innerTubeSearch(json: String): Result {
        val root = try { JSONObject(json) } catch (_: Exception) { return Result(emptyList()) }
        val out = ArrayList<Track>()
        var corrected: String? = null
        walk(root) { k, v ->
            if (k == "musicResponsiveListItemRenderer" && v is JSONObject) listItem(v)?.let { t -> if (out.none { it.id == t.id }) out.add(t) }
            if ((k == "didYouMeanRenderer" || k == "showingResultsForRenderer") && v is JSONObject && corrected == null)
                corrected = runs(v.optJSONObject("correctedQuery") ?: v.optJSONObject("correctedQueryEndpoint")?.optJSONObject("searchEndpoint")?.let { JSONObject().put("runs", JSONArray().put(JSONObject().put("text", it.optString("query")))) }).ifBlank { null }
        }
        return Result(out, corrected)
    }

    private fun listItem(o: JSONObject): Track? {
        val cols = o.optJSONArray("flexColumns") ?: return null
        val c0 = cols.optJSONObject(0)?.optJSONObject("musicResponsiveListItemFlexColumnRenderer")?.optJSONObject("text") ?: return null
        val title = runs(c0).trim()
        var id = o.optJSONObject("playlistItemData")?.optString("videoId").orEmpty()
        var type = ""
        val r0 = c0.optJSONArray("runs")?.optJSONObject(0)
        r0?.optJSONObject("navigationEndpoint")?.optJSONObject("watchEndpoint")?.let { w ->
            if (id.isBlank()) id = w.optString("videoId")
            type = w.optJSONObject("watchEndpointMusicSupportedConfigs")?.optJSONObject("watchEndpointMusicConfig")?.optString("musicVideoType").orEmpty()
        }
        if (id.isBlank() || title.isBlank() || !Regex("^[\\w-]{11}$").matches(id)) return null
        val sub = cols.optJSONObject(1)?.optJSONObject("musicResponsiveListItemFlexColumnRenderer")?.optJSONObject("text")
        val parts = runs(sub).split(" • ").map { it.trim() }.filter { it.isNotBlank() }
        // first column part may be the type ("Song", "Video") when the search has no filter
        val p2 = if (parts.isNotEmpty() && parts[0] in setOf("Song", "Video", "Episode")) parts.drop(1) else parts
        val dur = p2.lastOrNull { Regex("^\\d{1,2}:\\d{2}(?::\\d{2})?$").matches(it) }
        val rest = p2.filter { it != dur && !Regex("(?i)^[\\d.]+[KMB]? (?:views|plays)$").matches(it) }
        val artist = rest.getOrNull(0).orEmpty()
        val album = if (type == "MUSIC_VIDEO_TYPE_ATV" || type.isBlank()) rest.getOrNull(1).orEmpty() else ""
        val th = o.optJSONObject("thumbnail")?.optJSONObject("musicThumbnailRenderer")?.optJSONObject("thumbnail")?.optJSONArray("thumbnails")
        val thumb = th?.optJSONObject(th.length() - 1)?.optString("url").orEmpty()
        val kind = when (type) { "MUSIC_VIDEO_TYPE_ATV" -> "song"; "MUSIC_VIDEO_TYPE_OMV" -> "official"; "MUSIC_VIDEO_TYPE_UGC" -> "ugc"; else -> if (type.isBlank()) "song" else "video" }
        return Track(id, title, artist, album, Track.dur(dur), thumb.ifBlank { Track.thumbFor(id) }, "yt", "", kind)
    }

    /** music.youtube.com/youtubei/v1/next with playlistId "RDAMVM<id>" (YouTube Music's own radio) → "agla gaana" queue. */
    fun innerTubeNext(json: String): List<Track> {
        val root = try { JSONObject(json) } catch (_: Exception) { return emptyList() }
        val out = ArrayList<Track>()
        walk(root) { k, v ->
            if (k == "playlistPanelVideoRenderer" && v is JSONObject) {
                val id = v.optString("videoId"); val title = runs(v.optJSONObject("title")).trim()
                if (Regex("^[\\w-]{11}$").matches(id) && title.isNotBlank() && out.none { it.id == id }) {
                    val by = runs(v.optJSONObject("longBylineText") ?: v.optJSONObject("shortBylineText")).split(" • ").map { it.trim() }
                    val th = v.optJSONObject("thumbnail")?.optJSONArray("thumbnails")
                    out.add(Track(id, title, by.getOrElse(0) { "" }, by.getOrElse(1) { "" }, Track.dur(runs(v.optJSONObject("lengthText")).ifBlank { v.optJSONObject("lengthText")?.optString("simpleText") }),
                        th?.optJSONObject(th.length() - 1)?.optString("url").orEmpty().ifBlank { Track.thumbFor(id) }, "yt", "", "song"))
                }
            }
        }
        return out
    }

    /** youtube.com/results page (fallback): every "videoRenderer" object in ytInitialData. Shorts / live / channels skipped. */
    fun webResults(html: String): List<Track> {
        val out = ArrayList<Track>()
        var from = 0
        while (out.size < 25) {
            val mt = VR.find(html, from) ?: break
            val start = mt.range.last; val end = matchBrace(html, start); if (end < 0) break
            from = end
            val o = try { JSONObject(html.substring(start, end + 1)) } catch (_: Exception) { continue }
            val id = o.optString("videoId"); if (!Regex("^[\\w-]{11}$").matches(id) || out.any { it.id == id }) continue
            val title = runs(o.optJSONObject("title")).ifBlank { o.optJSONObject("title")?.optString("simpleText").orEmpty() }.trim()
            val owner = runs(o.optJSONObject("ownerText") ?: o.optJSONObject("longBylineText")).trim()
            val len = o.optJSONObject("lengthText")?.optString("simpleText")
            if (len.isNullOrBlank()) continue                       // live streams / upcoming
            out.add(Track(id, title, owner, "", Track.dur(len), Track.thumbFor(id), "yt", "", if (owner.endsWith(" - Topic")) "song" else "video"))
        }
        return out
    }

    private val VR = Regex("\"videoRenderer\"\\s*:\\s*\\{")
    private fun matchBrace(s: String, start: Int): Int {
        var d = 0; var inStr = false; var esc = false; var k = start
        while (k < s.length) { val c = s[k]
            if (inStr) { if (esc) esc = false else if (c == '\\') esc = true else if (c == '"') inStr = false }
            else if (c == '"') inStr = true else if (c == '{') d++ else if (c == '}') { d--; if (d == 0) return k }
            k++ }
        return -1
    }

    fun runs(o: JSONObject?): String { if (o == null) return ""; val a = o.optJSONArray("runs") ?: return o.optString("simpleText", "")
        val sb = StringBuilder(); for (i in 0 until a.length()) sb.append(a.optJSONObject(i)?.optString("text").orEmpty()); return sb.toString() }

    private fun walk(v: Any?, f: (String, Any?) -> Unit) {
        when (v) {
            is JSONObject -> { val it = v.keys(); while (it.hasNext()) { val k = it.next(); val c = v.opt(k); f(k, c); walk(c, f) } }
            is JSONArray -> for (i in 0 until v.length()) walk(v.opt(i), f)
        }
    }

    /** Request bodies (keyless; the public web client's own shape). */
    const val CLIENT_VERSION = "1.20241023.01.00"
    const val SONGS = "EgWKAQIIAWoKEAkQBRAKEAMQBA%3D%3D"
    const val VIDEOS = "EgWKAQIQAWoKEAkQChAFEAMQBA%3D%3D"
    fun searchBody(q: String, filter: String? = SONGS): String = JSONObject().put("context", ctxJson()).put("query", q).also { o -> if (filter != null) o.put("params", java.net.URLDecoder.decode(filter, "UTF-8")) }.toString()
    fun nextBody(id: String): String = JSONObject().put("context", ctxJson()).put("videoId", id).put("playlistId", "RDAMVM$id").put("isAudioOnly", true).toString()
    private fun ctxJson() = JSONObject().put("client", JSONObject().put("clientName", "WEB_REMIX").put("clientVersion", CLIENT_VERSION).put("hl", "en").put("gl", "IN"))
}

// =============================================================================== ranking
object MusicRank {
    private val BAD = listOf("cover", "karaoke", "instrumental", "remix", "slowed", "reverb", "lofi", "lo fi", "8d", "16d", "ringtone", "status", "shorts", "#shorts", "reaction",
        "tutorial", "piano", "guitar lesson", "dj", "mashup", "female version", "male version", "unplugged", "live", "whatsapp", "bgm", "tune", "1 hour", "1hour", "loop", "nightcore", "sped up", "speed up")
    private val GOOD = listOf("official audio", "official video", "full song", "full audio", "lyrical", "lyrics", "lyric", "audio song", "official music video", "video song", "full video")
    private val LABELS = listOf("t-series", "tseries", "sony music", "zee music", "saregama", "tips", "yrf", "speed records", "eros now", "shemaroo", "venus", "universal music", "vevo", "aditya music", "times music", "desi music factory")

    fun score(query: String, t: Track, pos: Int): Double {
        val q = TextUtil.plain(query); val title = TextUtil.plain(t.title); val all = TextUtil.plain(t.title + " " + t.artist + " " + t.album)
        val qw = q.split(" ").filter { it.length > 1 && it !in setOf("song", "songs", "old", "new", "the", "ke", "ka", "ki", "hits", "official", "audio", "video") }
        var s = 10.0 - pos * 0.6
        if (qw.isNotEmpty()) {
            val hit = qw.count { w -> Regex("\\b" + Regex.escape(w)).containsMatchIn(all) }
            s += 12.0 * hit / qw.size
            if (title.startsWith(qw.joinToString(" ")) || title == qw.joinToString(" ")) s += 4.0
        }
        when (t.kind) { "song" -> s += 4.0; "official" -> s += 3.0; "ugc" -> s -= 2.0 }
        val tl = t.title.lowercase(Locale.ROOT); val al = t.artist.lowercase(Locale.ROOT)
        if (GOOD.any { tl.contains(it) }) s += 3.0
        if (LABELS.any { al.contains(it) } || al.endsWith(" - topic") || al.endsWith("vevo")) s += 2.5
        for (b in BAD) if (Regex("(?:^|[^a-z0-9])" + Regex.escape(b) + "(?:$|[^a-z0-9])").containsMatchIn(tl) && !q.contains(b.trim('#'))) s -= 7.0
        val longOk = Regex("\\b(?:mashup|jukebox|nonstop|non stop|collection|playlist|1 hour|mix)\\b").containsMatchIn(q)
        if (t.durSec in 1..74) s -= 9.0
        if (t.durSec > 15 * 60 && !longOk) s -= 6.0
        return s
    }

    fun rank(query: String, list: List<Track>): List<Track> = list.withIndex().sortedByDescending { score(query, it.value, it.index) }.map { it.value }

    /** True when the best hit has nothing to do with what he said (then we also show "shayad ye…"). */
    fun weak(query: String, best: Track?): Boolean {
        if (best == null) return true
        val qw = TextUtil.plain(query).split(" ").filter { it.length > 2 && it !in setOf("song", "songs", "old", "new", "hits", "the") }
        if (qw.isEmpty()) return false
        val all = TextUtil.plain(best.title + " " + best.artist + " " + best.album)
        return qw.none { all.contains(it) }
    }

    /** "No result" → 3 closest by name from what JARVIS already knows (history, favourites, phone songs) and any fallback hits. */
    fun closest(query: String, pool: List<Track>, n: Int = 3): List<Track> {
        val seen = HashSet<String>()
        return pool.filter { seen.add(TextUtil.plain(it.title)) }
            .map { it to maxOf(TextUtil.matchScore(query, it.title), TextUtil.matchScore(query, it.title + " " + it.artist)) }
            .filter { it.second > 0.2 }.sortedByDescending { it.second }.take(n).map { it.first }
    }
}

/** Phone songs (MediaStore rows) → best matches for what he said. */
object LocalMatch {
    data class Row(val id: Long, val title: String, val artist: String, val album: String, val durMs: Long)
    fun find(query: String, rows: List<Row>, n: Int = 25): List<Track> {
        val q = TextUtil.plain(query).replace(Regex("\\b(?:song|songs|old|new|hits)\\b"), "").replace(Regex("\\s+"), " ").trim()
        val all = rows.filter { it.durMs <= 0 || it.durMs >= 30_000 }
        val scored = if (q.isBlank()) all.map { it to 1.0 } else all.map { r ->
            val s = maxOf(TextUtil.matchScore(q, r.title), TextUtil.matchScore(q, r.artist) * 0.95, TextUtil.matchScore(q, r.title + " " + r.artist), if (TextUtil.plain(r.title).contains(q) || TextUtil.plain(r.artist).contains(q)) 0.9 else 0.0)
            r to s }.filter { it.second >= 0.55 }
        return scored.sortedByDescending { it.second }.take(n).map { (r, _) ->
            Track(r.id.toString(), r.title.ifBlank { "Gaana ${r.id}" }, if (r.artist == "<unknown>") "" else r.artist, r.album, (r.durMs / 1000).toInt(), "", "local", "content://media/external/audio/media/${r.id}", "local") }
    }
}

// =============================================================================== queue + persisted state
enum class Repeat { OFF, ALL, ONE; fun next(): Repeat = when (this) { OFF -> ALL; ALL -> ONE; ONE -> OFF } }

data class MusicQueue(val items: List<Track> = emptyList(), val index: Int = -1, val repeat: Repeat = Repeat.OFF, val shuffle: Boolean = false,
                      val order: List<Int> = emptyList(), val origin: String = "", val vibe: String = "") {
    val current: Track? get() = if (index in items.indices) items[index] else null
    private fun ord(): List<Int> = if (shuffle && order.size == items.size) order else items.indices.toList()
    private fun pos(): Int = ord().indexOf(index)
    /** v1.58: songs still to come after the current one, in play order (shuffle-aware). */
    fun remaining(): Int { if (items.isEmpty()) return 0; val p = pos(); return if (p < 0) items.size else ord().size - p - 1 }
    /** v1.58 "Up next" on the player screen: (queue index, track) of the next [n] songs in play order. */
    fun upNext(n: Int = 6): List<Pair<Int, Track>> { val o = ord(); val p = pos(); if (p < 0) return emptyList(); return o.drop(p + 1).take(n).map { it to items[it] } }
    /** v1.58: tap a song in "Up next" → jump straight to it. */
    fun jump(i: Int): MusicQueue = if (i in items.indices) copy(index = i) else this
    /** [auto] = the song ended by itself (repeat ONE replays it); null = queue is over (caller fetches more / stops). */
    fun next(auto: Boolean = false): MusicQueue? {
        if (items.isEmpty()) return null
        if (auto && repeat == Repeat.ONE) return this
        val o = ord(); val p = pos()
        if (p + 1 < o.size) return copy(index = o[p + 1])
        return if (repeat != Repeat.OFF) copy(index = o[0]) else null
    }
    fun prev(): MusicQueue { val o = ord(); val p = pos(); return if (p > 0) copy(index = o[p - 1]) else this }
    fun withShuffle(on: Boolean, rnd: Random = Random.Default): MusicQueue {
        if (!on) return copy(shuffle = false, order = emptyList())
        val rest = items.indices.filter { it != index }.shuffled(rnd)
        return copy(shuffle = true, order = (if (index >= 0) listOf(index) else emptyList()) + rest)
    }
    fun append(more: List<Track>): MusicQueue {
        val fresh = more.filter { m -> items.none { it.key == m.key } }
        if (fresh.isEmpty()) return this
        val n = items + fresh
        return copy(items = n, order = if (shuffle) order + (items.size until n.size).toList() else emptyList())
    }
    fun toJson(): JSONObject = JSONObject().put("items", JSONArray().apply { items.forEach { put(it.toJson()) } }).put("index", index).put("repeat", repeat.name)
        .put("shuffle", shuffle).put("order", JSONArray(order)).put("origin", origin).put("vibe", vibe)
    companion object {
        fun of(o: JSONObject?): MusicQueue { if (o == null) return MusicQueue()
            val a = o.optJSONArray("items") ?: JSONArray(); val items = (0 until a.length()).mapNotNull { a.optJSONObject(it)?.let { j -> Track.of(j) } }
            val ord = o.optJSONArray("order")?.let { arr -> (0 until arr.length()).map { arr.optInt(it) } } ?: emptyList()
            return MusicQueue(items, o.optInt("index", -1).coerceIn(-1, items.size - 1), try { Repeat.valueOf(o.optString("repeat", "OFF")) } catch (_: Exception) { Repeat.OFF },
                o.optBoolean("shuffle"), if (ord.size == items.size) ord else emptyList(), o.optString("origin"), o.optString("vibe")) }
        /** v1.58: a new queue = a new vibe; its seed is the song he asked for (the one it starts at). */
        fun start(list: List<Track>, at: Int = 0, origin: String = ""): MusicQueue { val i = if (list.isEmpty()) -1 else at.coerceIn(0, list.size - 1)
            return MusicQueue(list, i, origin = origin, vibe = list.getOrNull(i)?.key.orEmpty()) }
    }
}

data class MusicState(val queue: MusicQueue = MusicQueue(), val favourites: List<Track> = emptyList(), val history: List<Track> = emptyList(),
                      val pref: MusicCmd.Src = MusicCmd.Src.IN_APP, val prefApp: String = "", val volume: Int = 100,
                      val listens: List<Listen> = emptyList(), val disliked: List<String> = emptyList(), val battAsked: Boolean = false, val mixDay: Int = 0) {
    fun isFav(t: Track?): Boolean = t != null && favourites.any { it.key == t.key }
    fun addFav(t: Track): MusicState = if (isFav(t)) this else copy(favourites = (listOf(t) + favourites).take(MAX_FAV), disliked = disliked - t.key)
    fun removeFav(t: Track): MusicState = copy(favourites = favourites.filterNot { it.key == t.key })
    fun toggleFav(t: Track): MusicState = if (isFav(t)) removeFav(t) else addFav(t)
    fun played(t: Track): MusicState = copy(history = (listOf(t) + history.filterNot { it.key == t.key }).take(MAX_HISTORY))
    fun listened(l: Listen): MusicState = copy(listens = Taste.log(listens, l))
    fun dislike(t: Track): MusicState = copy(disliked = (disliked.filterNot { it == t.key } + t.key).takeLast(300), favourites = favourites.filterNot { it.key == t.key })
    fun clearHistory(): MusicState = copy(history = emptyList(), listens = emptyList(), disliked = emptyList(), mixDay = 0)
    fun profile(now: Long): Taste.Profile = Taste.profile(listens, favourites, disliked.toSet(), now)
    fun mixes(now: Long): List<Taste.Mix> = Taste.mixes(listens, history + queue.items, favourites, disliked.toSet(), now)
    fun heard(): Set<String> = (listens.map { it.key } + history.map { it.key }).toSet()
    fun encode(): String = JSONObject().put("v", 2).put("queue", queue.toJson()).put("fav", arr(favourites)).put("hist", arr(history)).put("pref", pref.name).put("app", prefApp).put("vol", volume)
        .put("listens", JSONArray(Taste.encode(listens))).put("dis", JSONArray(disliked)).put("batt", battAsked).put("mixDay", mixDay).toString()
    private fun arr(l: List<Track>) = JSONArray().apply { l.forEach { put(it.toJson()) } }
    companion object {
        const val MAX_FAV = 200; const val MAX_HISTORY = 50
        fun decode(s: String?): MusicState = try { val o = JSONObject(s ?: "{}")
            fun list(k: String) = o.optJSONArray(k)?.let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it)?.let { j -> Track.of(j) } } } ?: emptyList()
            MusicState(MusicQueue.of(o.optJSONObject("queue")), list("fav"), list("hist"), try { MusicCmd.Src.valueOf(o.optString("pref", "IN_APP")) } catch (_: Exception) { MusicCmd.Src.IN_APP },
                o.optString("app"), o.optInt("vol", 100).coerceIn(0, 100), Taste.decode(o.optJSONArray("listens")?.toString()),
                o.optJSONArray("dis")?.let { a -> (0 until a.length()).map { a.optString(it) } } ?: emptyList(), o.optBoolean("batt"), o.optInt("mixDay"))
        } catch (_: Exception) { MusicState() }
    }
}

// =============================================================================== where to play
object MusicSource {
    sealed class Plan {
        object InApp : Plan()
        object Local : Plan()
        data class External(val appId: String) : Plan()
        object NoInternet : Plan()
        override fun toString(): String = this::class.java.simpleName
    }
    data class Pick(val plan: Plan, val note: String = "")

    /** [installed] = ids from [MusicApps.ALL] found on the phone; [localHit] = phone songs matched the query. */
    fun pick(cmd: MusicCmd.Cmd.Play, pref: MusicCmd.Src, prefApp: String, installed: Set<String>, online: Boolean, localHit: Boolean): Pick {
        val asked = cmd.app
        if (asked != null) {
            if (asked in installed) return Pick(Plan.External(asked))
            val label = MusicApps.byId(asked)?.label ?: asked
            return if (online) Pick(Plan.InApp, "$label phone mein nahi mila, Friday mein hi chala raha hoon.") else if (localHit) Pick(Plan.Local, "$label nahi mila aur internet bhi nahi, phone ka gaana chala raha hoon.") else Pick(Plan.NoInternet)
        }
        if (cmd.src == MusicCmd.Src.LOCAL) return Pick(Plan.Local)
        if (cmd.src == MusicCmd.Src.IN_APP) return if (online) Pick(Plan.InApp) else if (localHit) Pick(Plan.Local, "Internet nahi hai, phone wala gaana chala raha hoon.") else Pick(Plan.NoInternet)
        return when (pref) {
            MusicCmd.Src.EXTERNAL -> if (prefApp in installed) Pick(Plan.External(prefApp)) else if (online) Pick(Plan.InApp, if (prefApp.isNotBlank()) "${MusicApps.byId(prefApp)?.label ?: prefApp} nahi mila, Friday mein chala raha hoon." else "") else if (localHit) Pick(Plan.Local) else Pick(Plan.NoInternet)
            MusicCmd.Src.LOCAL -> if (localHit) Pick(Plan.Local) else if (online) Pick(Plan.InApp, "Phone mein ye gaana nahi mila, online chala raha hoon.") else Pick(Plan.NoInternet)
            MusicCmd.Src.IN_APP -> if (online) Pick(Plan.InApp) else if (localHit) Pick(Plan.Local, "Internet nahi hai, phone wala gaana chala raha hoon.") else Pick(Plan.NoInternet)
        }
    }
    const val NO_NET = "Sir, internet nahi chal raha 📵 Online gaane ke liye data/WiFi on karo. Phone mein save gaane chalane ho to bolo \"phone se <gaana> chala\"."
}

/** Installed music apps JARVIS can hand a song to ("Spotify pe chala", or ⚙️ › Music › preferred app). */
object MusicApps {
    val ALL = listOf(
        MusicCmd.App("ytmusic", "YouTube Music", listOf("com.google.android.apps.youtube.music"), listOf("youtube music", "yt music", "you tube music", "yt musik", "youtube musik")),
        MusicCmd.App("spotify", "Spotify", listOf("com.spotify.music"), listOf("spotify", "spotifai", "spotfy", "spoti fy")),
        MusicCmd.App("jiosaavn", "JioSaavn", listOf("com.jio.media.jiobeats", "com.saavn.android"), listOf("jiosaavn", "jio saavn", "jio savan", "jio saavan", "saavn", "saavan", "jio sawan")),
        MusicCmd.App("wynk", "Wynk", listOf("com.bsbportal.music"), listOf("wynk", "wink music", "wynk music")),
        MusicCmd.App("gaana", "Gaana app", listOf("com.gaana"), listOf("gaana app", "gaana com", "gaana dot com")),
        MusicCmd.App("innertune", "InnerTune", listOf("com.zionhuang.music", "com.zionhuang.music.debug"), listOf("innertune", "inner tune", "inertune", "inner tun", "innertun", "inner toon")),
        MusicCmd.App("metrolist", "Metrolist", listOf("com.metrolist.music"), listOf("metrolist", "metro list")),
        MusicCmd.App("outertune", "OuterTune", listOf("com.dd3boh.outertune"), listOf("outertune", "outer tune")),
        MusicCmd.App("amazon", "Amazon Music", listOf("com.amazon.mp3"), listOf("amazon music")),
    )
    fun byId(id: String) = ALL.firstOrNull { it.id == id }
    /** Apps that are YouTube Music front-ends: their own links open the exact song. */
    val YTM_FRONTENDS = setOf("ytmusic", "innertune", "metrolist", "outertune")

    /** One way to open a song in an app (tried in order on the phone). */
    data class Way(val kind: String, val pkg: String, val data: String = "", val query: String = "")
    /** 1) the standard "play from search" (Spotify/JioSaavn/Wynk/YT Music handle it; Google Assistant uses it) 2) for YouTube Music front-ends
     *  (InnerTune & forks) the exact music.youtube.com/watch link when JARVIS already found the video id, else the search link 3) just open the app. */
    fun ways(appId: String, pkg: String, query: String, videoId: String?): List<Way> {
        val l = ArrayList<Way>()
        if (appId in YTM_FRONTENDS && !videoId.isNullOrBlank()) l.add(Way("view", pkg, "https://music.youtube.com/watch?v=$videoId"))
        l.add(Way("search", pkg, "", query))
        if (appId in YTM_FRONTENDS) l.add(Way("view", pkg, "https://music.youtube.com/search?q=" + java.net.URLEncoder.encode(query, "UTF-8")))
        if (appId == "spotify") l.add(Way("view", pkg, "spotify:search:" + query))
        l.add(Way("launch", pkg))
        return l
    }
}

// =============================================================================== pause while JARVIS listens / speaks
/** Pure: what the player should do when JARVIS's state changes. */
class FocusGate {
    var autoPaused = false; private set
    /** [busy] = JARVIS is listening or speaking; [playing] = music is playing now. Returns "pause", "resume" or "". */
    fun onAssistant(busy: Boolean, playing: Boolean): String {
        if (busy) { if (playing && !autoPaused) { autoPaused = true; return "pause" }; return "" }
        if (autoPaused) { autoPaused = false; return "resume" }
        return ""
    }
    /** He said pause/stop himself: don't resume after JARVIS finishes speaking. */
    fun userPaused() { autoPaused = false }
    /** A new song / resume ordered while JARVIS is talking: start it as soon as JARVIS is done. */
    fun startWhenFree(busy: Boolean): Boolean { if (busy) { autoPaused = true; return false }; return true }
}

/** Replies (Hinglish). */
object MusicText {
    fun playing(t: Track, collection: Boolean, label: String): String = if (collection) "🎵 $label chala raha hoon: pehla \"${t.title}\"" + (if (t.artist.isNotBlank()) " (${t.artist})" else "") else "🎵 \"${t.title}\"" + (if (t.artist.isNotBlank()) " · ${t.artist}" else "") + " chala raha hoon"
    fun now(t: Track?, playing: Boolean): String = if (t == null) "Abhi koi gaana nahi chal raha." else "Ye hai \"${t.title}\"" + (if (t.artist.isNotBlank()) " — ${t.artist}" else "") + (if (t.album.isNotBlank() && t.album != t.title) " (${t.album})" else "") + if (playing) " 🎵" else " (ruka hua)"
    fun none(q: String, sugg: List<Track>): String = if (sugg.isEmpty()) "\"$q\" nahi mila Sir 😕 Naam thoda alag bol ke try karo, ya singer ka naam saath mein bolo." else "\"$q\" theek se nahi mila. Shayad ye: " + sugg.joinToString(", ") { "\"${it.title}\"" } + "? Bolo \"<naam> chala\"."
    fun repeat(r: Repeat) = when (r) { Repeat.OFF -> "Repeat band."; Repeat.ALL -> "🔁 Poori list repeat pe."; Repeat.ONE -> "🔂 Yahi gaana repeat pe." }
}


// =============================================================================== v1.25 background playback: audio stream resolver (InnerTune/NewPipe style)
/**
 * His ask (7:16 AM): "jarvis app mai hi chale cahe phone on ho ya off song band na ho" → the song must keep playing with the screen off.
 * The official embed can't, so (like InnerTune/NewPipe) JARVIS asks YouTube's own InnerTube "player" endpoint, as one of YouTube's
 * own app clients, for the song's audio-only stream and plays it in ExoPlayer inside a media-playback foreground service.
 * Stream only (ExoPlayer's normal buffer), nothing saved. Unofficial: when YouTube changes these clients it needs an update; the
 * official embed is the automatic fallback.
 */
object MusicStream {
    data class Client(val name: String, val id: Int, val version: String, val ua: String, val extra: Map<String, Any> = emptyMap())
    /** Tried in order. Live check from residential IPs on Oct 29, 2026 (videoId fsiPzT50ZiM): IOS answered OK with 5 direct audio URLs on 2 of 4 exits
     *  (a byte-range read of the stream answered 206); ANDROID_VR 0/3 and ANDROID_MUSIC 0/1 got "sign in to confirm you're not a bot". Datacenter IPs: all refused. */
    val CLIENTS = listOf(
        Client("IOS", 5, "20.10.4", "com.google.ios.youtube/20.10.4 (iPhone16,2; U; CPU iOS 18_3_2 like Mac OS X;)",
            mapOf("deviceMake" to "Apple", "deviceModel" to "iPhone16,2", "osName" to "iPhone", "osVersion" to "18.3.2.22D82")),
        Client("ANDROID_VR", 28, "1.60.19", "com.google.android.apps.youtube.vr.oculus/1.60.19 (Linux; U; Android 12L; eureka-user Build/SQ3A.220605.009.A1) gzip",
            mapOf("deviceMake" to "Oculus", "deviceModel" to "Quest 3", "androidSdkVersion" to 32, "osName" to "Android", "osVersion" to "12L")),
        Client("ANDROID_MUSIC", 21, "7.27.52", "com.google.android.apps.youtube.music/7.27.52 (Linux; U; Android 11) gzip",
            mapOf("androidSdkVersion" to 30, "osName" to "Android", "osVersion" to "11")),
    )
    data class Stream(val url: String, val itag: Int, val mime: String, val bitrate: Int, val durMs: Long, val expiresSec: Long, val ua: String, val client: String)
    data class Answer(val stream: Stream?, val status: String, val reason: String)

    fun body(c: Client, videoId: String, visitorData: String?): String {
        val cl = JSONObject().put("clientName", c.name).put("clientVersion", c.version).put("hl", "en").put("gl", "IN")
        c.extra.forEach { (k, v) -> cl.put(k, v) }
        if (!visitorData.isNullOrBlank()) cl.put("visitorData", visitorData)
        return JSONObject().put("context", JSONObject().put("client", cl)).put("videoId", videoId).put("contentCheckOk", true).put("racyCheckOk", true).toString()
    }

    /** Best direct audio-only format from a player response; ciphered formats (need YouTube's JS) are skipped. */
    fun parse(json: String, c: Client): Answer {
        val o = try { JSONObject(json) } catch (_: Exception) { return Answer(null, "BAD_JSON", "") }
        val ps = o.optJSONObject("playabilityStatus")
        val status = ps?.optString("status").orEmpty(); val reason = ps?.optString("reason").orEmpty()
        if (status != "OK") return Answer(null, status.ifBlank { "NO_STATUS" }, reason)
        val sd = o.optJSONObject("streamingData") ?: return Answer(null, "NO_STREAMS", reason)
        val fm = sd.optJSONArray("adaptiveFormats") ?: JSONArray()
        val exp = sd.optString("expiresInSeconds").toLongOrNull() ?: 21540L
        val audio = (0 until fm.length()).mapNotNull { fm.optJSONObject(it) }.filter { it.optString("mimeType").startsWith("audio/") && it.optString("url").startsWith("https://") && !it.has("signatureCipher") && !it.has("cipher") }
            .filterNot { it.optBoolean("isDrc") || it.optJSONObject("audioTrack")?.optBoolean("audioIsDefault", true) == false }
        if (audio.isEmpty()) return Answer(null, "NO_DIRECT_AUDIO", reason)
        // m4a/AAC first (every phone decodes it), then opus; highest bitrate within the type
        val best = audio.sortedWith(compareByDescending<JSONObject> { if (it.optString("mimeType").startsWith("audio/mp4")) 1 else 0 }.thenByDescending { it.optInt("bitrate") }).first()
        return Answer(Stream(best.optString("url"), best.optInt("itag"), best.optString("mimeType").substringBefore(";"), best.optInt("bitrate"), best.optString("approxDurationMs").toLongOrNull() ?: 0L, exp, c.ua, c.name), status, reason)
    }

    /** responseContext.visitorData from any InnerTube answer (search gives one; the player wants it). */
    fun visitorData(json: String): String? = try { JSONObject(json).optJSONObject("responseContext")?.optString("visitorData")?.ifBlank { null } } catch (_: Exception) { null }

    /** What to do when a stream can't be had: the official embed (works while the screen is on), else skip. */
    enum class Fallback { EMBED, SKIP }
    fun fallback(embedFailsInRow: Int): Fallback = if (embedFailsInRow < 3) Fallback.EMBED else Fallback.SKIP
    /** A 403 from the stream (expired/IP-bound URL) → resolve again once, then give up on streaming this song. */
    fun retryOn403(triesSoFar: Int): Boolean = triesSoFar < 1
}


// =============================================================================== v1.25 taste engine (on-device; "mai kuch din songs sunu to ye khud hi playlist bna de")
/** One listen. [skipped] = left before 30 s; [completed] = ≥ 85 % or the song ended. */
data class Listen(val key: String, val title: String, val artist: String, val playedSec: Int, val durSec: Int, val completed: Boolean, val skipped: Boolean,
                  val hour: Int, val time: Long, val lang: String = "", val era: String = "") {
    fun toJson(): JSONObject = JSONObject().put("k", key).put("t", title).put("a", artist).put("p", playedSec).put("d", durSec).put("c", completed).put("s", skipped)
        .put("h", hour).put("w", time).put("l", lang).put("e", era)
    companion object { fun of(o: JSONObject) = Listen(o.optString("k"), o.optString("t"), o.optString("a"), o.optInt("p"), o.optInt("d"), o.optBoolean("c"), o.optBoolean("s"),
        o.optInt("h"), o.optLong("w"), o.optString("l"), o.optString("e")) }
}

object Taste {
    const val MAX_LOG = 600
    const val MIN_FOR_MIXES = 10
    private const val DAY = 86_400_000L
    private val HINDI_ARTISTS = listOf("arijit", "kishore", "lata", "rafi", "shreya", "sonu nigam", "atif", "jubin", "neha kakkar", "badshah", "pritam", "rahman", "udit", "kumar sanu", "alka",
        "mohit chauhan", "kk", "armaan", "darshan raval", "vishal", "shankar", "sunidhi", "asha bhosle", "mukesh", "jagjit", "nusrat", "rahat", "b praak", "javed ali", "papon", "amit trivedi",
        "mithoon", "ankit tiwari", "sachet", "tanishk", "palak", "anuv jain", "king", "raftaar", "honey singh", "kailash", "shaan", "lucky ali", "himesh", "salim", "sukhwinder")
    private val PUNJABI = listOf("diljit", "sidhu", "karan aujla", "ap dhillon", "guru randhawa", "ammy virk", "jassi", "harrdy sandhu", "gurdas", "babbu maan", "shubh", "imran khan")
    private val HINDI_WORDS = setOf("dil", "pyar", "pyaar", "tum", "mera", "meri", "tera", "teri", "hai", "ho", "na", "re", "sanam", "ishq", "mohabbat", "yaar", "zindagi", "jaana", "tujhe", "mujhe",
        "aashiqui", "kesariya", "channa", "mahi", "saiyaan", "jaan", "kahin", "kabhi", "raat", "baarish", "ke", "ki", "se", "main", "hum", "apna", "tujh", "kuch", "aankhon", "sapna")

    /** Rough language from names ("hi" / "pa" / "en"); good enough to weigh taste. */
    fun lang(title: String, artist: String): String {
        val a = TextUtil.plain(artist); val t = TextUtil.plain(title)
        if (TextUtil.hasDevanagari(title + artist)) return "hi"
        if (PUNJABI.any { a.contains(it) }) return "pa"
        if (HINDI_ARTISTS.any { Regex("\\b" + Regex.escape(it) + "\\b").containsMatchIn(a) }) return "hi"
        val w = t.split(" ").filter { it.isNotBlank() }
        if (w.isNotEmpty() && w.count { it in HINDI_WORDS } * 3 >= w.size) return "hi"
        return "en"
    }

    fun log(list: List<Listen>, l: Listen): List<Listen> = (list + l).takeLast(MAX_LOG)

    /** Weight of one listen: full play +1, part play +0.4, skip −1; halves every 14 days. */
    fun weight(l: Listen, now: Long): Double {
        val base = if (l.skipped) -1.0 else if (l.completed) 1.0 else 0.4
        val age = ((now - l.time).coerceAtLeast(0L)).toDouble() / DAY
        return base * Math.pow(0.5, age / 14.0)
    }

    data class Profile(val songs: Map<String, Double>, val artists: Map<String, Double>, val langs: Map<String, Double>, val skipped: Set<String>, val disliked: Set<String>)

    fun profile(log: List<Listen>, favs: List<Track>, disliked: Set<String>, now: Long): Profile {
        val songs = HashMap<String, Double>(); val artists = HashMap<String, Double>(); val langs = HashMap<String, Double>()
        val skips = HashMap<String, Int>(); val plays = HashMap<String, Int>()
        for (l in log) {
            val w = weight(l, now)
            songs[l.key] = (songs[l.key] ?: 0.0) + w
            artistsOf(l.artist).forEach { a -> artists[a] = (artists[a] ?: 0.0) + w * 0.6 }
            val lg = l.lang.ifBlank { lang(l.title, l.artist) }; langs[lg] = (langs[lg] ?: 0.0) + w
            if (l.skipped) skips[l.key] = (skips[l.key] ?: 0) + 1 else plays[l.key] = (plays[l.key] ?: 0) + 1
        }
        for (f in favs) { songs[f.key] = (songs[f.key] ?: 0.0) + 3.0; artistsOf(f.artist).forEach { a -> artists[a] = (artists[a] ?: 0.0) + 1.5 } }
        for (d in disliked) songs[d] = (songs[d] ?: 0.0) - 5.0
        val skipped = skips.filter { (k, n) -> n >= 2 && n > (plays[k] ?: 0) }.keys
        return Profile(songs, artists, langs, skipped, disliked)
    }
    fun artistsOf(a: String): List<String> = a.split(Regex(",|&| and | x | feat\\.? | ft\\.? ")).map { TextUtil.plain(it) }.filter { it.isNotBlank() && it != "various artists" }

    fun topArtists(p: Profile, n: Int = 3): List<String> = p.artists.filter { it.value > 0.5 }.entries.sortedByDescending { it.value }.take(n).map { it.key }
    fun topSongKeys(p: Profile, n: Int = 25): List<String> = p.songs.filter { it.value > 0.3 && it.key !in p.disliked && it.key !in p.skipped }.entries.sortedByDescending { it.value }.take(n).map { it.key }

    data class Mix(val id: String, val name: String, val sub: String, val tracks: List<Track>)

    /** Daily playlists once there is enough history. [known] = every track JARVIS has details for (history + favourites). */
    fun mixes(log: List<Listen>, known: List<Track>, favs: List<Track>, disliked: Set<String>, now: Long): List<Mix> {
        val distinct = log.filter { !it.skipped }.map { it.key }.toSet()
        if (distinct.size < MIN_FOR_MIXES) return emptyList()
        val p = profile(log, favs, disliked, now)
        val byKey = (favs + known).associateBy { it.key }
        fun tracks(keys: List<String>) = keys.mapNotNull { byKey[it] }.distinctBy { it.key }
        val out = ArrayList<Mix>()
        val top = tracks(topSongKeys(p, 30))
        if (top.size >= 5) out.add(Mix("for_you", "Tere liye Mix", "Jo tu sabse zyada sunta hai + ❤️", interleaveArtists(top).take(25)))
        val week = log.filter { now - it.time <= 7 * DAY && !it.skipped }.groupingBy { it.key }.eachCount().entries.sortedByDescending { it.value }.map { it.key }
        tracks(week).takeIf { it.size >= 5 }?.let { out.add(Mix("week", "Top gaane is hafte", "Pichle 7 din mein sabse zyada baje", it.take(20))) }
        val night = log.filter { (it.hour >= 21 || it.hour < 4) && !it.skipped }.map { it.key }.distinct()
        tracks(night.filter { (p.songs[it] ?: 0.0) > 0 }).takeIf { it.size >= 5 }?.let { out.add(Mix("night", "Raat wale gaane", "Raat ko jo sunta hai", it.take(20))) }
        val morning = log.filter { it.hour in 5..11 && !it.skipped }.map { it.key }.distinct()
        tracks(morning.filter { (p.songs[it] ?: 0.0) > 0 }).takeIf { it.size >= 5 }?.let { out.add(Mix("morning", "Subah wale gaane", "Subah ka mood", it.take(20))) }
        for (a in topArtists(p, 2)) {
            val l = top.filter { t -> artistsOf(t.artist).contains(a) }
            if (l.size >= 3) out.add(Mix("artist:$a", "${a.split(" ").joinToString(" ") { w -> w.replaceFirstChar { it.uppercase() } }} Mix", "Tera favourite singer", l))
        }
        return out
    }
    /** Don't play 5 songs of one singer in a row. */
    fun interleaveArtists(l: List<Track>): List<Track> {
        val groups = LinkedHashMap<String, ArrayDeque<Track>>()
        for (t in l) groups.getOrPut(artistsOf(t.artist).firstOrNull() ?: "") { ArrayDeque() }.add(t)
        val out = ArrayList<Track>()
        while (groups.values.any { it.isNotEmpty() }) for (g in groups.values) g.removeFirstOrNull()?.let { out.add(it) }
        return out
    }

    /** Seeds for "kuch naya suggest kar": the songs he likes most (their YouTube Music radio gives similar songs). */
    fun seeds(p: Profile, n: Int = 3): List<String> = topSongKeys(p, n * 2).filter { it.startsWith("yt:") }.take(n).map { it.removePrefix("yt:") }

    /** Radio results → only songs he hasn't heard (or disliked/skipped), ranked by his singers/languages. */
    fun fresh(cands: List<Track>, p: Profile, heard: Set<String>, n: Int = 20): List<Track> {
        val topLang = p.langs.entries.maxByOrNull { it.value }?.key
        return cands.distinctBy { it.key }.filter { it.key !in heard && it.key !in p.disliked && it.key !in p.skipped && (it.durSec == 0 || it.durSec in 75..900) }
            .map { t -> t to (artistsOf(t.artist).sumOf { a -> (p.artists[a] ?: 0.0).coerceIn(-3.0, 6.0) } + (if (topLang != null && lang(t.title, t.artist) == topLang) 1.5 else 0.0)) }
            .sortedByDescending { it.second }.take(n).map { it.first }.let { interleaveArtists(it) }
    }

    fun encode(l: List<Listen>): String = JSONArray().apply { l.forEach { put(it.toJson()) } }.toString()
    fun decode(s: String?): List<Listen> = try { val a = JSONArray(s ?: "[]"); (0 until a.length()).mapNotNull { a.optJSONObject(it)?.let { o -> Listen.of(o) } } } catch (_: Exception) { emptyList() }
}


// =============================================================================== v1.26 music fix: screen-off playback (resolver chain + Music Doctor)
/**
 * Device evidence (Nishant's M06, Oct 29 7:59 AM): "stream nahi mila (ERROR_CODE_IO_BAD_HTTP_STATUS)" → the v1.25 resolver DID return a URL,
 * but fetching it answered a bad HTTP status (403), so JARVIS fell back to the embed, which stops with the screen off.
 * v1.26: (1) every candidate URL is test-read (a 2 KB byte range, the same User-Agent as the client that made it) before it is used;
 * (2) ExoPlayer reads in [CHUNK] byte ranges with that same UA; (3) a 403 while playing → the next resolver, not the embed;
 * (4) more resolvers: InnerTube clients → NewPipeExtractor (deciphers web/TV formats) → Invidious (proxied, local=true) → Piped;
 * (5) the one that worked is tried first for the rest of the session. The embed is used only after all of them fail.
 */
object MusicResolve {
    const val CHUNK = 1L shl 20            // 1 MB byte ranges (YouTube refuses big open-ended ranges for many clients)
    const val PROBE_BYTES = 2048L
    val ORDER = listOf("IOS", "ANDROID_VR", "ANDROID_MUSIC", "NEWPIPE", "INVIDIOUS", "PIPED")
    const val UA_FIREFOX = "Mozilla/5.0 (Windows NT 10.0; Win64; x64; rv:128.0) Gecko/20100101 Firefox/128.0"

    /** Resolvers in the order to try: the one that last worked first, then the rest; [skip] = already failed for this song. */
    fun order(lastGood: String?, skip: Set<String> = emptySet()): List<String> =
        (listOfNotNull(lastGood?.takeIf { it in ORDER }) + ORDER).distinct().filterNot { it in skip }

    /** User-Agent that matches the YouTube client a googlevideo URL was made for (its `c=` parameter). Proxies → [fallback]. */
    fun uaFor(url: String, fallback: String): String {
        if (!url.contains("googlevideo.com")) return fallback
        val c = Regex("[?&]c=([A-Z_0-9]+)").find(url)?.groupValues?.get(1) ?: return fallback
        return when (c) {
            "IOS" -> MusicStream.CLIENTS.first { it.name == "IOS" }.ua
            "ANDROID_VR" -> MusicStream.CLIENTS.first { it.name == "ANDROID_VR" }.ua
            "ANDROID_MUSIC" -> MusicStream.CLIENTS.first { it.name == "ANDROID_MUSIC" }.ua
            "ANDROID", "ANDROID_TESTSUITE" -> "com.google.android.youtube/19.44.38 (Linux; U; Android 14) gzip"
            "WEB", "MWEB", "WEB_REMIX", "WEB_EMBEDDED_PLAYER", "TVHTML5", "TVHTML5_SIMPLY_EMBEDDED_PLAYER" -> UA_FIREFOX
            else -> fallback
        }
    }
    /** Extra headers for that client (the ones YouTube's own apps send). */
    fun headersFor(url: String): Map<String, String> {
        val c = Regex("[?&]c=([A-Z_0-9]+)").find(url)?.groupValues?.get(1)
        val cl = MusicStream.CLIENTS.firstOrNull { it.name == c } ?: return if (c?.startsWith("WEB") == true || c == "MWEB") mapOf("Origin" to "https://www.youtube.com", "Referer" to "https://www.youtube.com/") else emptyMap()
        return mapOf("X-YouTube-Client-Name" to cl.id.toString(), "X-YouTube-Client-Version" to cl.version)
    }
    /** Total length from the URL (`clen=`), when YouTube put it there. */
    fun clen(url: String): Long? = Regex("[?&]clen=(\\d+)").find(url)?.groupValues?.get(1)?.toLongOrNull()
    /** The byte range to ask for next: from [pos], at most [CHUNK] bytes, never past [total] (or −1 = to the end). Returns (start, length). */
    fun chunk(pos: Long, total: Long?, want: Long = -1, size: Long = CHUNK): Pair<Long, Long> {
        var len = size
        if (want > 0) len = minOf(len, want)
        if (total != null && total > 0) len = minOf(len, total - pos)
        return pos to len.coerceAtLeast(0)
    }
    /** Is a test-read answer usable? 200/206 yes; 403/404/410/429/5xx no. */
    fun probeOk(code: Int) = code == 200 || code == 206

    /** Invidious `/api/v1/videos/<id>?local=true` → best audio-only stream (URLs go through the instance, so they aren't IP-bound). */
    fun invidious(json: String, host: String): MusicStream.Stream? {
        val o = try { JSONObject(json) } catch (_: Exception) { return null }
        val fm = o.optJSONArray("adaptiveFormats") ?: return null
        val audio = (0 until fm.length()).mapNotNull { fm.optJSONObject(it) }.filter { it.optString("type").startsWith("audio/") && it.optString("url").isNotBlank() }
        if (audio.isEmpty()) return null
        val best = audio.sortedWith(compareByDescending<JSONObject> { if (it.optString("type").startsWith("audio/mp4")) 1 else 0 }.thenByDescending { it.optString("bitrate").toIntOrNull() ?: it.optInt("bitrate") }).first()
        var url = best.optString("url"); if (url.startsWith("/")) url = "https://$host$url"
        if (!url.contains("://$host/")) url = url.replace(Regex("^https://[^/]+/"), "https://$host/")   // local=true: keep it on the proxy
        return MusicStream.Stream(url, best.optString("itag").toIntOrNull() ?: 0, best.optString("type").substringBefore(";"), best.optString("bitrate").toIntOrNull() ?: 0,
            o.optLong("lengthSeconds") * 1000, 3 * 3600, UA_FIREFOX, "INVIDIOUS")
    }
    /** Piped `/streams/<id>` → audio stream (m4a first), else the lowest muxed video stream (has sound; more data). */
    fun piped(json: String): MusicStream.Stream? {
        val o = try { JSONObject(json) } catch (_: Exception) { return null }
        val dur = o.optLong("duration") * 1000
        val a = o.optJSONArray("audioStreams") ?: JSONArray()
        val audio = (0 until a.length()).mapNotNull { a.optJSONObject(it) }.filter { it.optString("url").startsWith("https://") }
        if (audio.isNotEmpty()) {
            val b = audio.sortedWith(compareByDescending<JSONObject> { if (it.optString("mimeType").startsWith("audio/mp4")) 1 else 0 }.thenByDescending { it.optInt("bitrate") }).first()
            return MusicStream.Stream(b.optString("url"), b.optInt("itag"), b.optString("mimeType"), b.optInt("bitrate"), dur, 3 * 3600, UA_FIREFOX, "PIPED")
        }
        val v = o.optJSONArray("videoStreams") ?: return null
        val muxed = (0 until v.length()).mapNotNull { v.optJSONObject(it) }.filter { !it.optBoolean("videoOnly", true) && it.optString("url").startsWith("https://") }
        val b = muxed.minByOrNull { it.optInt("bitrate", Int.MAX_VALUE) } ?: return null
        return MusicStream.Stream(b.optString("url"), b.optInt("itag"), b.optString("mimeType"), b.optInt("bitrate"), dur, 3 * 3600, UA_FIREFOX, "PIPED")
    }
    /** Public instances (checked from the box on Oct 29, 2026: yt.chocolatemoo53.com answered with a playable proxied stream, api.piped.private.coffee
     *  with metadata). They come and go; JARVIS also asks api.invidious.io for the current healthy list once per session. */
    val INVIDIOUS = listOf("yt.chocolatemoo53.com", "invidious.nerdvpn.de", "inv.nadeko.net", "invidious.tiekoetter.com", "yewtu.be", "invidious.privacyredirect.com", "iv.melmac.space")
    val PIPED = listOf("api.piped.private.coffee", "pipedapi.kavin.rocks", "pipedapi.adminforge.de", "pipedapi.reallyaweso.me", "pipedapi.ducks.party")
    /** api.invidious.io/instances.json → https hosts with the API on, healthiest first. */
    fun invidiousList(json: String): List<String> = try {
        val a = JSONArray(json)
        (0 until a.length()).mapNotNull { a.optJSONArray(it) }.mapNotNull { r ->
            val h = r.optString(0); val m = r.optJSONObject(1) ?: return@mapNotNull null
            if (m.optString("type") == "https" && m.optBoolean("api", true) && h.isNotBlank()) h else null
        }
    } catch (_: Exception) { emptyList() }
}

/** 🎵 Music Doctor: what happened to the last song, in plain words, so a screenshot tells the whole story. */
object MusicDoctor {
    data class Try(val resolver: String, val ok: Boolean, val detail: String, val at: Long = System.currentTimeMillis())
    private val tries = ArrayDeque<Try>()
    @Volatile var lastMode = ""           // "direct" | "embed" | "local" | ""
    @Volatile var lastVia = ""            // which resolver gave the playing stream
    @Volatile var lastTitle = ""
    @Volatile var lastHttp = 0
    @Synchronized fun log(t: Try) { tries.addLast(t); while (tries.size > 24) tries.removeFirst() }
    @Synchronized fun recent(): List<Try> = tries.toList()
    @Synchronized fun clear() { tries.clear(); lastMode = ""; lastVia = ""; lastTitle = ""; lastHttp = 0 }

    private val ASK = Regex("\\b(?:music|gaana|gaane|gana|gane|song|songs)\\s+(?:check|doctor|diagnose|test|jaanch|jaach)(?:\\s+(?:karo|kar|kar do|kardo|kar de))?\\b|\\bmusic doctor\\b|\\b(?:gaana|gana|gaane|song|music)\\s+(?:kyun|kyu|kyon)\\s+(?:nahi|nhi)\\s+(?:chal|baj)")
    fun isAsk(t: String) = ASK.containsMatchIn(t)

    data class Status(val mode: String, val via: String, val title: String, val http: Int, val battery: Boolean, val notifs: Boolean, val tries: List<Try>)
    fun headline(s: Status): String = when (s.mode) {
        "direct" -> "✅ Direct stream (${s.via}) — screen off pe bhi chalega"
        "embed" -> "⚠️ YouTube player — screen band karne pe ruk sakta hai"
        "local" -> "📱 Phone ka gaana — screen off pe chalega"
        else -> "Abhi tak koi gaana nahi chala"
    }
    fun lines(s: Status): List<String> {
        val out = mutableListOf(headline(s))
        if (s.title.isNotBlank()) out += "Last gaana: \"${s.title}\""
        if (s.http > 0) out += "Last HTTP status: ${s.http}"
        out += if (s.battery) "✅ Battery: Unrestricted" else "❌ Battery: Optimised — Samsung screen off pe gaana rok sakta hai (fix karo)"
        out += if (s.notifs) "✅ Notification permission: on" else "❌ Notification permission: off — controls nahi dikhenge (fix karo)"
        s.tries.takeLast(10).forEach { out += (if (it.ok) "✅ " else "❌ ") + it.resolver + ": " + it.detail }
        return out
    }
    fun speak(s: Status): String = headline(s) + ". " + (if (!s.battery) "Battery Unrestricted kar do. " else "") + (if (!s.notifs) "Notification ki permission de do. " else "") + "Poori report Music Doctor mein hai."
}
