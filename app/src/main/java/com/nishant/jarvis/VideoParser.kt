package com.nishant.jarvis

/** v1.4: follow-up voice edits on the FRIDAY auto-edit result. */
sealed class VEdit {
    data class Captions(val on: Boolean) : VEdit()
    data class Music(val on: Boolean, val next: Boolean = false, val pick: Boolean = false) : VEdit()
    data class HookText(val text: String?) : VEdit()      // null = ask for it
    object HookOff : VEdit()
    data class Grade(val look: String) : VEdit()           // cine | warm | none
    data class TrimStart(val ms: Long) : VEdit()
    data class TrimEnd(val ms: Long) : VEdit()
    data class Thumbnail(val pick: Boolean, val off: Boolean = false) : VEdit()
    data class Beats(val on: Boolean) : VEdit()
    data class CutPauses(val on: Boolean) : VEdit()
    object Redo : VEdit()
    data class Share(val app: String?) : VEdit()           // whatsapp | youtube | instagram | null
    object ShowMeta : VEdit()
    object NewVideo : VEdit()
    object Save : VEdit()
    // v1.5 PRO follow-ups
    data class Speed(val faster: Boolean) : VEdit()                       // "aur fast karo" / "slow karo"
    data class CaptionStyle(val style: CapStyle?) : VEdit()                // null = next style
    data class SfxLevel(val level: String) : VEdit()                       // less | more | off | on
    data class Broll(val on: Boolean) : VEdit()
    data class Transition(val kind: String) : VEdit()                      // leak | glitch | flash | none
    data class Progress(val on: Boolean) : VEdit()
    data class Zoom(val more: Boolean) : VEdit()
    object Reference : VEdit()                                             // "reference wala style lagao" / "is video jaisa"
    data class ApplyStyle(val name: String) : VEdit()                      // "MrBeast style mein edit karo"
    data class SaveStyle(val name: String) : VEdit()                       // "isko 'MrBeast style' naam se save karo"
    // v1.32 Creator Reel follow-ups
    object HookPunchy : VEdit()                                            // "hook tez kar" -> strongest line he said, big + pop
    object MusicSoft : VEdit()                                             // "thoda music" -> music on, low under the voice
    object MyClips : VEdit()                                               // "screen recording daal do" -> pick his own clips
}

/** v1.4 persona + video commands (pure, unit-tested). */
object VideoParser {
    private val FRIDAY_TOKENS = setOf("friday", "fryday", "fraiday", "phraday", "fridey", "freeday", "fridae", "fraide", "fride", "फ्राइडे")
    fun isFridayToken(w: String) = w in FRIDAY_TOKENS || (w.length >= 5 && TextUtil.ratio(w, "friday") >= 0.8)

    private const val DO = "(?:\\s+(?:karo|kar do|kardo|kar de|karde|kijiye|karna|kariye|karein|do|de|dijiye|dena|na|please|plz))*"
    private val EDIT_VIDEO = Regex(
        "^(?:(?:mera|meri|is|iss|ye|yeh|ek|mere|apna|my|this|the|a)\\s+)?(?:(?:raw|naya|new)\\s+)?(?:video|vdo|vidio|clip|reel)(?:\\s+(?:ko|ka))?\\s+(?:edit|edits|editing|auto edit)(?:\\s+(?:kar|karke))?$DO$|" +
        "^(?:(?:ek|mera|meri|mere)\\s+)?(?:youtube\\s+)?(?:shorts?|short video|reels?)\\s+(?:bana|banao|bana do|banado|bana de|banade|banana|edit|edit karo|edit kar do|ready karo|taiyar karo)$DO$|" +
        "^(?:edit (?:my|this|a|the) (?:video|clip|reel)|make (?:a |my )?(?:youtube )?shorts?(?: video)?|auto ?edit(?: video| karo| kar do)?|video editor(?: kholo| open karo)?|auto edit mode|shorts? editor)$"
    )
    private val META = Regex("^(?:(?:video ka |iska |is video ka |youtube )?(?:title|titles|description|hashtags?|tags)(?: (?:aur|and|\\+) (?:description|hashtags?|tags))*\\s+(?:likho|likh do|likhdo|bana do|banao|do|de do|dikhao|batao|suggest karo))$")
    private val REPORT = Regex("^(?:(?:mere |my )?(?:youtube )?channel(?: ka| ki)? (?:report|analytics|stats|growth)(?: do| dikhao| batao| bhejo)?|(?:youtube )?analytics (?:dikhao|batao)|channel kaisa chal raha hai|(?:trending|trend|niche|coding|tech) (?:topics?|ideas?|report)(?: (?:dikhao|batao|do|khojo|find karo|suggest karo))?|(?:friday |creator )?(?:desk|manager)(?: kholo| dikhao| open karo)?|instagram (?:report|ideas|captions)(?: dikhao| batao| do)?)$")

    private const val OLD_NAMES = false

    fun isVideoCommand(t: String) = EDIT_VIDEO.matches(t) || META.matches(t) || REPORT.matches(t)

    /** Persona switches and video work, on the normalised (not yet cleaned) text. */
    fun parse(norm: String): Cmd? {
        val t = norm.trim()
        if (t.isEmpty()) return null
        val words = t.split(" ")
        // "friday ..." / "hey friday ..." / "friday ko bulao" / "switch to friday"
        val lead = setOf("hey", "hi", "hello", "ok", "okay", "oye", "arey", "are")
        var i = 0
        while (i < words.size && words[i] in lead) i++
        // v1.69: Karen only — "Friday …" / "Jarvis wapas aao" no longer switch to an old persona
        if (OLD_NAMES && i < words.size && isFridayToken(words[i])) {
            val rest = words.drop(i + 1).joinToString(" ").trim()
            if (Regex("^(?:wali|wala|ki|jaisi)\\b.*").matches(rest)) return null   // "friday wali awaaz" is a voice setting
            val r2 = rest.replace(Regex("^(?:ko\\s+)?(?:bulao|bula do|bulado|aao|aa jao|ao|here|mode|mode on|on|please|ji|tum ho|kahan ho|where are you|are you there|activate)\\s*"), "").trim()
            return Cmd.Persona("friday", r2.ifBlank { null })
        }
        if (OLD_NAMES && Regex("^(?:switch to|talk to|call|bring|baat karao|connect to)\\s+(?:friday|fryday)(?:\\s+.*)?$").matches(t) || OLD_NAMES && Regex("^(?:friday|fryday) (?:ko )?(?:bulao|bula do)$").matches(t))
            return Cmd.Persona("friday", null)
        if (OLD_NAMES && Regex("^(?:(?:hey |ok )?jarvis\\s+(?:wapas aao|wapas ao|wapas aa jao|ko bulao|mode|mode on|aao|back|come back|wapas)|(?:switch to|back to|talk to)\\s+jarvis|wapas jarvis|jarvis ko wapas lao)$").matches(t))
            return Cmd.Persona("jarvis", null)
        val c = CommandParser.clean(t)
        refCommand(c)?.let { return it }
        if (EDIT_VIDEO.matches(c)) return Cmd.AutoEdit
        if (META.matches(c)) return Cmd.VideoMeta
        if (REPORT.matches(c)) return Cmd.ChannelReport
        return null
    }

    // ------------------------------------------------------------------ v1.5 reference / named styles
    private val REF = Regex("^(?:(?:is|iss|ye|yeh|us|uss|ek|reference|refrence|refernce)\\s+)?(?:video|vdo|reel|reference|refrence|clip)\\s+(?:jaisa|jaise|jaisi|ki tarah|ke jaisa|jaisa hi|wala style|ka style|style)\\s+(?:edit|editing)?\\s*(?:karo|kar do|kardo|kar de|karna|bana do|banao)?$|" +
        "^(?:reference|refrence|refernce)\\s+(?:se|wala|wali|dekar|de kar|video se)?\\s*(?:edit|editing|style)\\s*(?:karo|kar do|lagao|copy karo)?$|^edit (?:it |my video )?like (?:this|a|the) (?:video|reference)$|^(?:copy|match) (?:this |the )?(?:video|reference)(?:'s)? style$")
    private val NAMED = Regex("^(.{2,30}?)\\s+(?:style|wala style|waala style|style wala)\\s+(?:mein|me|main|se|mai)\\s+(?:edit|editing|video edit|shorts?)\\s*(?:karo|kar do|kardo|banao|bana do)?$|^edit (?:in|with) (.{2,30}?) style$")

    const val TIMELINE_STYLE = "timeline"
    /** v1.64 "smart edit karo" / "pro edit karo" / "professional edit kar do" → 🎬 Smart Edit (pro). */
    val SMART = Regex("^(?:(?:friday|jarvis)\\s+)?(?:(?:meri|mera|mere|is|iss|ye|yeh|ek|apni|apna)\\s+)?(?:(?:video|vdo|reel|short)\\s+(?:ka|ko|ki)?\\s*)?(?:smart|pro|professional|proper)\\s+(?:edit|editing|edit pro|video edit)(?:\\s+(?:pro|wala|wali))?(?:\\s+(?:karo|kar do|kardo|kar de|karde|kar|banao|bana do|chahiye|chalao|lagao|do|please))*$")

    /** v1.65 "timeline kholo" / "editor kholo" / "video editor kholo" / "capcut jaisa editor kholo" → 🎛️ Timeline editor. */
    val TIMELINE = Regex("^(?:(?:friday|jarvis)\\s+)?(?:(?:video|vdo|capcut|capcut jaisa|capcut wala|timeline wala|manual)\\s+)?(?:timeline|editor|timeline editor|video editor)(?:\\s+(?:wala|wali))?\\s+(?:kholo|khol do|kholdo|khol|open karo|open kar do|open|chalao|dikhao)$|^open (?:the )?(?:timeline|video editor|editor)$")

    fun refCommand(c: String): Cmd? {
        if (TIMELINE.matches(c)) return Cmd.AutoEditRef(TIMELINE_STYLE)
        if (SMART.matches(c)) return Cmd.AutoEditRef("smart pro")
        if (REF.matches(c)) return Cmd.AutoEditRef(null)
        NAMED.find(c)?.let { m -> val n = (m.groupValues[1].ifBlank { m.groupValues[2] }).trim(); if (n.isNotBlank() && n !in setOf("is", "ye", "us", "reference")) return Cmd.AutoEditRef(n) }
        return null
    }

    private fun styleName(raw: String): String? {
        val m = Regex("(?i)(?:isko|ise|is style ko|ye style|style ko|isse|save karo)?\\s*['\"“]?([\\p{L}0-9 ]{2,30}?)['\"”]?\\s+(?:naam se|name se|ke naam se|naam pe|as)\\s+(?:save|sev)").find(raw)
            ?: Regex("(?i)^(?:save (?:this |the )?style as)\\s+['\"“]?([\\p{L}0-9 ]{2,30})['\"”]?$").find(raw.trim()) ?: return null
        return m.groupValues[1].trim().trim('\'', '"').replace(Regex("(?i)^(?:isko|ise|is|ye)\\s+"), "").ifBlank { null }
    }

    // ------------------------------------------------------------------ follow-up edits
    private fun secs(t: String, def: Long = 3000): Long {
        val hi = mapOf("ek" to "1", "do" to "2", "teen" to "3", "char" to "4", "chaar" to "4", "paanch" to "5", "panch" to "5", "chhe" to "6", "saat" to "7", "aath" to "8", "das" to "10", "aadha" to "0.5", "dedh" to "1.5", "dhai" to "2.5")
        val d = TextUtil.wordsToDigits(t.split(" ").joinToString(" ") { hi[it] ?: it })
        val m = Regex("(\\d+(?:\\.\\d+)?)\\s*(?:s|sec|secs|second|seconds|seconde|sekand|sekund)?").find(d)
        val v = m?.groupValues?.get(1)?.toDoubleOrNull() ?: return def
        return (v * 1000).toLong().coerceIn(100, 600_000)
    }

    /** v1.5 PRO follow-ups (on the cleaned text). */
    fun proEdit(t: String): VEdit? {
        val off = "(?:hatao|hata do|hatado|band karo|band kar do|band|off|remove|nikalo|nahi chahiye|mat lagao)"
        val on = "(?:lagao|laga do|lagado|add karo|daalo|dalo|on|on karo|chalu karo|chahiye|wapas lao)"
        if (Regex("^(?:aur |thoda |zyada |or )?(?:fast|tez|tezz|jaldi|speed up|speed badhao|faster|fast fast)(?: karo| kar do| kardo| chalao| banao)?$|^(?:speed|pace|pacing) (?:badhao|badha do|tez karo|fast karo|increase karo)$").matches(t)) return VEdit.Speed(true)
        if (Regex("^(?:thoda )?(?:slow|dheere|dheema|aaram se)(?: karo| kar do| chalao)?$|^(?:speed|pace) (?:kam karo|ghatao|slow karo|normal karo)$").matches(t)) return VEdit.Speed(false)
        Regex("^(?:captions?|subtitles?|caption ka|captions ka|text)\\s+(?:style|font|look|design)\\s+(?:badlo|badal do|change karo|change)(?:\\s+(.+))?$|^(?:captions?|subtitles?)\\s+(hormozi|mrbeast|mr beast|minimal|neon|creator)\\s*(?:style)?(?:\\s+(?:wale|wala|mein|me|karo|kar do|lagao|wali))*$|^(hormozi|mrbeast|mr beast|minimal|neon|creator) (?:captions?|style captions?)(?: lagao| karo)?$").find(t)?.let { m ->
            val s = m.groupValues.drop(1).firstOrNull { it.isNotBlank() }
            return VEdit.CaptionStyle(s?.let { CapStyle.of(it) })
        }
        if (Regex("^(?:sfx|sound effects?|effects? sound|awaazein|sounds?)\\s+(?:kam|kam karo|kam kar do|thode|halka|halke|kam rakho|less)$|^(?:kam|less) (?:sfx|sound effects?)$").matches(t)) return VEdit.SfxLevel("less")
        if (Regex("^(?:sfx|sound effects?|sounds?)\\s+(?:zyada|badhao|aur|more|zyada karo|aur lagao)$|^(?:aur|zyada|more) (?:sfx|sound effects?)(?: lagao)?$").matches(t)) return VEdit.SfxLevel("more")
        if (Regex("^(?:sfx|sound effects?|whoosh)\\s+$off$").matches(t)) return VEdit.SfxLevel("off")
        if (Regex("^(?:sfx|sound effects?|whoosh)\\s+$on$").matches(t)) return VEdit.SfxLevel("on")
        if (Regex("^(?:b ?roll|broll|stock(?: video| footage)?|cutaways?)\\s+$off$").matches(t)) return VEdit.Broll(false)
        if (Regex("^(?:b ?roll|broll|stock(?: video| footage| clips?)?|cutaways?)\\s+$on$|^add b ?roll$").matches(t)) return VEdit.Broll(true)
        if (Regex("^(?:glitch)(?: transition| transitions| effect)?\\s*(?:$on)?$").matches(t)) return VEdit.Transition("glitch")
        if (Regex("^(?:light leak|leak|light leaks)(?: transition| transitions)?\\s*(?:$on)?$").matches(t)) return VEdit.Transition("leak")
        if (Regex("^(?:transitions?)\\s+$off$").matches(t)) return VEdit.Transition("none")
        if (Regex("^(?:transitions?)\\s+$on$").matches(t)) return VEdit.Transition("leak")
        if (Regex("^(?:progress bar|progress|bar)\\s+$off$").matches(t)) return VEdit.Progress(false)
        if (Regex("^(?:progress bar|progress)\\s+$on$").matches(t)) return VEdit.Progress(true)
        if (Regex("^(?:zoom|zooms|punch|punches)\\s+(?:zyada|badhao|aur|more|zyada karo)$|^(?:aur|zyada|more) (?:zoom|zooms)$").matches(t)) return VEdit.Zoom(true)
        if (Regex("^(?:yahan|yaha|idhar|is jagah|yahin|isme|is video mein)\\s+(?:pe\\s+|par\\s+)?(?:zoom|zoom in|punch|punch in)(?:\\s+(?:karo|kar do|kardo|kar|lagao|laga do|in))*$").matches(t)) return VEdit.Zoom(true)
        if (Regex("^(?:(?:ek|ye|isko|iska|isse)\\s+)?(?:cartoon|faceless|face less|bina face|animated)(?:\\s+(?:wali|wala|vali))?(?:\\s+(?:short|shorts|video|reel|edit|style))?(?:\\s+(?:bana|banao|bana do|bana de|karo|kar do|kar de|kar|edit karo|edit kar do|chahiye|lagao))*$").matches(t)) return VEdit.ApplyStyle("cartoon short")
        if (Regex("^(?:meri|apni|mera|apna|mere|apne)\\s+(?:clips?|screen recordings?|recordings?|b ?roll|broll|videos?)\\s+(?:lagao|laga do|daalo|dalo|daal do|daal|add karo|add|chuno)$|^(?:screen recordings?|screen record)\\s+(?:lagao|laga do|daalo|dalo|daal do|daal|add karo|add)$").matches(t)) return VEdit.MyClips
        if (Regex("^(?:thoda|thodi|halka|halki|thoda sa|light|soft)\\s+(?:music|gaana|gana|bgm|background music|song)(?:\\s+(?:lagao|laga do|daalo|dalo|daal do|chahiye|add karo|bajao|on karo))*$").matches(t)) return VEdit.MusicSoft
        if (Regex("^(?:mere|tere|tumhare|tumhari|apne|tab ke|tab|desktop|server)\\s+(?:wale\\s+)?(?:jaisa|jaise|jaisi|wala|jesa|jaisa hi)(?:\\s+(?:edit|style|video|reel))?(?:\\s+(?:karo|kar do|kar|banao|bana do|lagao|chahiye))*$").matches(t)) return VEdit.ApplyStyle("creator reel")
        if (Regex("^(?:zoom|zooms|punch|punches)\\s+(?:kam|kam karo|halka|less)$|^(?:kam|less) (?:zoom|zooms)$").matches(t)) return VEdit.Zoom(false)
        if (Regex("^(?:reference|refrence|refernce)(?: wala| wali| ka)? (?:style|edit|editing)(?: lagao| karo| kar do| copy karo)?$|^(?:is|iss|ye|us) video jaisa(?: edit)?(?: karo| kar do| banao)?$|^(?:copy|match) (?:the )?reference(?: style)?$").matches(t)) return VEdit.Reference
        Regex("^(.{2,30}?)\\s+(?:style|wala style|waala style)\\s*(?:mein|me|main|se|mai)?\\s*(?:edit|lagao|karo|kar do|banao|bana do)(?:\\s+(?:karo|kar do))?$").find(t)?.let { m ->
            val n = m.groupValues[1].trim()
            val cs = CapStyle.values().firstOrNull { n.replace(" ", "") == it.id }
            if (n == "reference" || n == "refrence") return VEdit.Reference
            if (n !in setOf("caption", "captions", "is", "ye", "uska", "iska") && !n.startsWith("caption")) return VEdit.ApplyStyle(n)
            if (cs != null) return VEdit.CaptionStyle(cs)
        }
        if (Regex("^(?:clean|bright|clean bright|saaf)(?: look| grade| filter)?\\s*(?:$on)?$").matches(t)) return VEdit.Grade("clean")
        if (Regex("^(?:moody|teal orange|teal and orange|dark|moody teal orange)(?: look| grade| filter)?\\s*(?:$on)?$").matches(t)) return VEdit.Grade("moody")
        return null
    }

    fun edit(raw0: String): VEdit? {
        val raw = raw0.replace(Regex("(?i)\\bb[- ]?rolls?\\b"), "broll")
        val norm = TextUtil.normalize(raw)
        if (SMART.matches(norm.trim().lowercase())) return VEdit.ApplyStyle("smart pro")      // v1.64 🎬 Smart Edit (pro)
        // v1.32: "hook tez kar" / "hook aur catchy banao" is about the hook's punch, not a new hook text
        if (Regex("^(?:friday[ ,]+)?(?:hook|hook title|shuruat|starting|opening)\\s+(?:ko\\s+)?(?:aur\\s+|thoda\\s+|zyada\\s+|bahut\\s+)?(?:tez|tezz|fast|punchy|catchy|zabardast|dhamakedar|strong|powerful|better|accha|achha|mast)(?:\\s+(?:kar|karo|kar do|kardo|kar de|banao|bana do|bana de|rakho|chahiye))?$").matches(norm.trim().lowercase()))
            return VEdit.HookPunchy
        // keep the user's casing for a new hook text
        Regex("(?i)^(?:friday[ ,]+)?(?:hook|hook title|heading|title card)\\s*(?:badlo|badal do|change karo|change|ye karo|yeh karo|kar do|likho|rakho|set karo|lagao|bana do|ko)?\\s*[:\\-–,]?\\s*(?:kar do|karo)?\\s*[:\\-–,]?\\s*(.*)$").find(raw.trim())?.let { m ->
            val rest = m.groupValues[1].trim().trim('"', '“', '”', '\'')
            if (Regex("^(?:hatao|hata do|hatado|band karo|off|remove|nahi chahiye)$").matches(rest.lowercase())) return VEdit.HookOff
            val words = rest.split(Regex("\\s+")).filter { it.isNotBlank() }
            return VEdit.HookText(if (words.isEmpty() || Regex("^(?:badlo|change|change karo|badal do)$").matches(rest.lowercase())) null else words.take(8).joinToString(" "))
        }
        styleName(raw)?.let { return VEdit.SaveStyle(it) }
        val t = CommandParser.clean(norm).replace(Regex("^(?:friday|fryday)\\s+"), "")
        proEdit(t)?.let { return it }
        val off = "(?:hatao|hata do|hatado|hata de|band karo|band kar do|band|off|off karo|remove|remove karo|nikalo|nikal do|nahi chahiye|mat lagao|delete karo|htao)"
        val on = "(?:lagao|laga do|lagado|laga de|add karo|add kar do|daalo|dalo|daal do|on|on karo|chalu karo|wapas lagao|wapas lao|wapas|chahiye|rakho)"
        if (Regex("^(?:captions?|subtitles?|subtitle|caption text|likhai)\\s+$off$").matches(t)) return VEdit.Captions(false)
        if (Regex("^(?:captions?|subtitles?|subtitle)\\s+$on$").matches(t)) return VEdit.Captions(true)
        if (Regex("^(?:music|gaana|gana|song|background music|bgm)\\s+(?:badlo|badal do|change karo|change|dusra lagao|dusra|next)$|^(?:dusra|doosra|next|another) (?:music|gaana|gana|song)(?: lagao)?$").matches(t)) return VEdit.Music(true, next = true)
        if (Regex("^(?:(?:apna|mera|phone se|phone ka|gallery se|file se) (?:music|gaana|gana|song)(?: lagao| chuno| choose karo| select karo)?|(?:music|gaana|gana|song) (?:choose|select|chuno|pick) (?:karo|kar do)?|pick music)$").matches(t.trim())) return VEdit.Music(true, pick = true)
        if (Regex("^(?:music|gaana|gana|song|background music|bgm)\\s+$off$").matches(t)) return VEdit.Music(false)
        if (Regex("^(?:music|gaana|gana|song|background music|bgm)\\s+$on$|^add music$").matches(t)) return VEdit.Music(true)
        if (Regex("^(?:color grade|colour grade|grade|grading|filter|color|colour|look|lut)\\s+$off$|^(?:no|bina) (?:grade|filter)$").matches(t)) return VEdit.Grade("none")
        if (Regex("^(?:warm|garam|warm wala|warm look|warm filter)(?:\\s+(?:look|filter|grade))?\\s*(?:$on)?$").matches(t)) return VEdit.Grade("warm")
        if (Regex("^(?:(?:cinematic|cine|film)\\s+)?(?:color grade|colour grade|grade|filter|look)\\s+$on$|^cinematic(?: look| filter| grade)?(?: lagao)?$").matches(t)) return VEdit.Grade("cine")
        val trimVerb = "(?:kaato|kaat do|kato|kaat|cut|cut karo|cut kar do|hatao|hata do|nikalo|remove karo|trim karo|kaatna|katna)"
        if (Regex("^(?:pehle|pahle|shuru|shuru ke|shuruat|starting|start|start ke|first|initial|aage ke|aage se)\\b.*\\b(?:sec|second|seconds|sekand|s)\\b.*$trimVerb$").matches(t) ||
            Regex("^(?:cut|trim|remove) (?:the )?first .*(?:sec|second|seconds).*$").matches(t)) return VEdit.TrimStart(secs(t))
        if (Regex("^(?:last|aakhri|akhri|end|end ke|aakhir|peeche|piche)\\b.*\\b(?:sec|second|seconds|sekand|s)\\b.*$trimVerb$").matches(t) ||
            Regex("^(?:cut|trim|remove) (?:the )?last .*(?:sec|second|seconds).*$").matches(t)) return VEdit.TrimEnd(secs(t))
        if (Regex("^(?:thumbnail|cover|thumb)\\s+$off$").matches(t)) return VEdit.Thumbnail(pick = false, off = true)
        if (Regex("^(?:auto|apne aap|khud) (?:thumbnail|cover)(?: bana do| banao| lagao)?$").matches(t)) return VEdit.Thumbnail(pick = false)
        if (Regex("^(?:thumbnail|cover|thumb)(?: image| photo)?\\s+(?:lagao|laga do|lagado|add karo|chuno|choose karo|select karo|badlo|change karo|daalo|set karo|on)$|^(?:gallery se )?thumbnail(?: lagao)?$").matches(t)) return VEdit.Thumbnail(pick = true)
        if (Regex("^(?:zoom|zooms|emoji|emojis|beats?|effects?|zoom aur emoji)\\s+$off$").matches(t)) return VEdit.Beats(false)
        if (Regex("^(?:zoom|zooms|emoji|emojis|beats?|effects?)\\s+$on$").matches(t)) return VEdit.Beats(true)
        if (Regex("^(?:pause|pauses|silence|gap|gaps)\\s+(?:mat kaato|mat kato|wapas lao|wapas|rehne do|rakho|mat hatao)$").matches(t)) return VEdit.CutPauses(false)
        if (Regex("^(?:pause|pauses|silence|gap|gaps)\\s+(?:kaato|kato|kaat do|cut karo|hatao|hata do)$").matches(t)) return VEdit.CutPauses(true)
        if (Regex("^(?:dobara|dubara|phir se|fir se|firse|phirse|ek baar aur|wapas)\\s+(?:banao|bana do|banado|export karo|edit karo|karo|try karo)$|^(?:redo|re ?export|render again|retry)$").matches(t)) return VEdit.Redo
        Regex("^(?:(?:isko|ise|ye|yeh|video|video ko)\\s+)?(?:(whatsapp|youtube|insta|instagram|yt)\\s+)?(?:pe|par|mein|me|on)?\\s*(?:share|bhejo|bhej do|bhejdo|daalo|daal do|dalo|upload|upload karo|post|post karo)(?:\\s+(?:karo|kar do))?(?:\\s+(?:whatsapp|youtube|instagram|insta)\\s*(?:pe|par)?)?$").find(t)?.let { m ->
            val app = (m.groupValues[1].ifBlank { Regex("whatsapp|youtube|instagram|insta").find(t)?.value ?: "" })
            return VEdit.Share(when (app) { "whatsapp" -> "whatsapp"; "youtube", "yt" -> "youtube"; "insta", "instagram" -> "instagram"; else -> null })
        }
        if (Regex("^(?:title|description|hashtags?|tags)(?: (?:aur|and) (?:description|hashtags?|tags))*\\s*(?:dikhao|batao|likho|do|copy karo)?$").matches(t)) return VEdit.ShowMeta
        if (Regex("^(?:naya|nayi|new|dusra|doosra|another|agla) (?:video|clip|reel)(?: edit karo| lo| chuno| do)?$").matches(t)) return VEdit.NewVideo
        if (Regex("^(?:save|save karo|save kar do|gallery mein save karo|download karo)$").matches(t)) return VEdit.Save
        return null
    }
}
