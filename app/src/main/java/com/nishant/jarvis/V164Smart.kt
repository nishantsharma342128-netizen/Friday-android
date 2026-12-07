package com.nishant.jarvis

import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * v1.64 "🎬 Smart Edit (pro)" — the Smart Director (his 5:55 PM words: "Ek aise editor bna jo smart ho jise pta ho ki video mai kya
 * chal raha hai, kaise clip use karni hai, kaise broll use karne hai aur wo khud samjhe ki kaha par kya lagana hai… Bhale hi time
 * 30 min 40 min lag jaye… lakin edit ekdum professional honi chaiye").
 *
 * Pure Kotlin (V164SmartTest):
 *  - [prompt]: the director prompt (assets/edit/smart_director.txt) + his transcript with word timings; Gemini SEES the uploaded video.
 *  - [parse] + [validate]: lenient JSON → [Plan] (source-time moments), repaired: lengths, spacing, no two big visuals at once,
 *    hook window, last second free, per-kind caps, text fitted (3D title ≤ 2×12, code ≤ 7×34).
 *  - [Pick]: B-roll candidate pick prompt + parse; a rejected slot becomes a 3D title / code window ([fallbackFor]) — never a wrong clip.
 *  - [apply]: plan → the ONE project ([ProEdl]) used by the Studio preview AND the export: B-roll inserts (pre-downloaded files),
 *    push/whip/zoom transitions + whoosh, punch-ins, and [Edit] (3D titles behind his head, code windows, strips, emoji pops, thumbnail).
 *  - [Place]: overlay rectangles that never cover his face (captions stay at 72–74 %).
 */
object V164Smart {
    const val BROLL = "broll"; const val TITLE = "title3d"; const val CODE = "code"; const val EMOJI = "emoji"; const val STRIP = "strip"; const val ZOOM = "zoom"
    val BIG = setOf(BROLL, TITLE, CODE, STRIP)
    /** B-roll query prefix: the clip is already on the phone (downloaded before the render; no network while rendering). */
    const val PREFIX = "s64:"
    const val GAP_MS = 600L
    /** a stretch this long with no big visual gets one of his stressed words as a 3D title (or the line as a strip) */
    const val GAP_FILL_MS = 4500L
    const val HOOK_MS = 2200L
    const val TAIL_FREE_MS = 1000L
    const val EMOJI_MS = 1300L
    /** why-prefix of a moment made by the B-roll fallback (a director's own moment wins a clash with it) */
    const val FALLBACK = "fallback:"

    data class Hook(val text: String, val sub: String)
    data class Seg(val s: Long, val e: Long, val meaning: String, val emotion: String)
    data class Mom(val kind: String, val t: Long, val e: Long = t, val text: String = "", val query: String = "", val why: String = "",
                   val lang: String = "", val title: String = "", val code: String = "", val emoji: String = "", val color: String = "",
                   val transition: String = "", val sfx: String = "", val strength: Float = 1.12f,
                   /** B-roll: the downloaded clip on the phone ("" = not fetched yet). */
                   val clip: String = "") {
        val dur: Long get() = e - t
    }
    data class Plan(val hook: Hook?, val music: String, val segs: List<Seg>, val moms: List<Mom>, val thumb: Hook?, val source: String = "gemini",
                    val notes: List<String> = emptyList(),
                    /** phone folder with the person masks (3D titles behind his head); "" = none (face-box silhouette) */
                    val maskDir: String = "") {
        fun count(k: String) = moms.count { it.kind == k }
        fun summary() = "broll ${count(BROLL)}, 3D ${count(TITLE)}, code ${count(CODE)}, strips ${count(STRIP)}, emoji ${count(EMOJI)}, zoom ${count(ZOOM)}"
    }

    // ------------------------------------------------------------------ prompt
    fun prompt(template: String, durMs: Long, words: List<Word>): String {
        val ws = words.joinToString(" ") { w -> "${w.text.trim()}(${fmt(w.s)}-${fmt(w.e)})" }
        return template.replace("{DUR}", fmt(durMs)).replace("{WORDS}", ws.ifBlank { "(no transcript — listen to the video)" })
    }
    private fun fmt(ms: Long) = String.format(java.util.Locale.US, "%.2f", ms / 1000.0)

    // ------------------------------------------------------------------ parse (lenient)
    fun jsonBody(raw: String): String? {
        val s = raw.replace("```json", "```").let { t -> if (t.contains("```")) t.substringAfter("```").substringBefore("```").ifBlank { t } else t }
        val a = s.indexOf('{'); val b = s.lastIndexOf('}')
        return if (a < 0 || b <= a) null else s.substring(a, b + 1)
    }

    private fun sec(o: JSONObject, k: String): Long? = if (!o.has(k) || o.isNull(k)) null else o.optDouble(k, Double.NaN).takeIf { !it.isNaN() }?.let { (it * 1000).roundToInt().toLong() }

    fun kindOf(k0: String): String? = when (k0.trim().lowercase().replace('-', '_').replace(' ', '_')) {
        "broll", "b_roll", "stock", "clip", "cutaway" -> BROLL
        "title3d", "3d", "title", "3d_title", "text3d", "title_3d" -> TITLE
        "code", "terminal", "code_overlay", "snippet" -> CODE
        "emoji", "emoji_pop", "sticker" -> EMOJI
        "strip", "lower_third", "lowerthird", "colour_strip", "color_strip", "banner" -> STRIP
        "zoom", "punch", "punch_in", "punchin" -> ZOOM
        else -> null
    }

    fun parse(raw: String?, durMs: Long): Plan? {
        val body = raw?.let { jsonBody(it) } ?: return null
        val j = try { JSONObject(body) } catch (_: Exception) { return null }
        fun hook(o: JSONObject?) = o?.let { Hook(it.optString("text").trim(), it.optString("sub").trim()) }?.takeIf { it.text.isNotBlank() }
        val segs = ArrayList<Seg>()
        j.optJSONArray("segments")?.let { a -> for (i in 0 until a.length()) a.optJSONObject(i)?.let { o ->
            val s = sec(o, "s") ?: return@let; val e = sec(o, "e") ?: return@let
            if (e > s) segs.add(Seg(s, e, o.optString("meaning"), o.optString("emotion")))
        } }
        val moms = ArrayList<Mom>()
        val arr = j.optJSONArray("moments") ?: JSONArray()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val k = kindOf(o.optString("kind", o.optString("type"))) ?: continue
            val t = sec(o, "t") ?: sec(o, "s") ?: sec(o, "start") ?: continue
            val e = sec(o, "e") ?: sec(o, "end") ?: t
            moms.add(Mom(k, t, e, text = o.optString("text"), query = o.optString("query"), why = o.optString("why"), lang = o.optString("lang"),
                title = o.optString("title"), code = o.optString("code"), emoji = o.optString("emoji"), color = o.optString("color"),
                transition = o.optString("transition"), sfx = o.optString("sfx"), strength = o.optDouble("strength", 1.12).toFloat(), clip = o.optString("clip")))
        }
        if (moms.isEmpty()) return null
        val notes = j.optJSONArray("notes")?.let { a -> (0 until a.length()).map { a.optString(it) } } ?: emptyList()
        return Plan(hook(j.optJSONObject("hook")), j.optString("music", "upbeat"), segs, moms, hook(j.optJSONObject("thumbnail")), j.optString("source", "gemini"), notes, j.optString("maskDir"))
    }

    // ------------------------------------------------------------------ validate / repair
    data class Len(val min: Long, val def: Long, val max: Long)
    val LEN = mapOf(BROLL to Len(1000, 1800, 2600), TITLE to Len(1200, 1800, 2800), CODE to Len(2200, 3200, 4800), STRIP to Len(1500, 2400, 3600),
        EMOJI to Len(EMOJI_MS, EMOJI_MS, EMOJI_MS), ZOOM to Len(0, 0, 0))
    /** seconds of video per allowed item (min 1 each) */
    val RATE = mapOf(BROLL to 6.5, TITLE to 9.0, CODE to 15.0, STRIP to 15.0, EMOJI to 7.0, ZOOM to 3.5)
    /** a later big visual replaces an overlapping earlier one only when it ranks higher */
    val PRIO = mapOf(CODE to 4, BROLL to 3, TITLE to 2, STRIP to 1)
    val TRANS = listOf("push", "whip", "zoom")

    fun capOf(kind: String, durMs: Long): Int = max(1, (durMs / 1000.0 / (RATE[kind] ?: 10.0)).roundToInt())

    /** 3D title: CAPS, ≤ 2 lines × 12 chars (word-wrapped; a long single word is kept whole up to 14). */
    fun fitTitle(s0: String): String {
        val s = s0.replace("\\n", "\n").uppercase().trim()
        val words = s.split(Regex("\\s+")).filter { it.isNotBlank() }
        if (words.isEmpty()) return ""
        val lines = ArrayList<String>()
        for (w in words) {
            val ww = if (w.length > 14) w.take(14) else w
            if (lines.isNotEmpty() && lines.last().length + 1 + ww.length <= 12) lines[lines.size - 1] = lines.last() + " " + ww else lines.add(ww)
        }
        // keep author line breaks when they already fit
        val given = s.split('\n').map { it.trim() }.filter { it.isNotBlank() }
        if (given.size == 2 && given.sumOf { it.length } + 1 <= 12) return given.joinToString(" ")     // short enough for ONE line: nothing hides behind his head
        if (given.size in 1..2 && given.all { it.length <= 14 }) return given.joinToString("\n")
        return lines.take(2).joinToString("\n")
    }
    /** code window text: ≤ 6 lines × 28 chars, so the font stays big on a phone (~50 px of 1080) */
    fun fitCode(s0: String): String = s0.replace("\\n", "\n").replace("\t", "  ").lines().map { it.trimEnd() }
        .dropWhile { it.isBlank() }.take(6).map { if (it.length > 28) it.take(27) + "…" else it }.joinToString("\n").trimEnd()
    fun fitStrip(s0: String): String = s0.uppercase().trim().let { if (it.length > 30) it.take(30).substringBeforeLast(' ').ifBlank { it.take(30) } else it }

    /**
     * Repairs the plan in place of rejecting it: [firstSpeechMs] = start of his first word (the hook window starts there).
     * Returns the plan + what was changed (shown in the report).
     */
    fun validate(p: Plan, durMs: Long, firstSpeechMs: Long = 0L): Plan {
        val notes = ArrayList<String>()
        val endMax = durMs - TAIL_FREE_MS
        val fixed = ArrayList<Mom>()
        for (m0 in p.moms.sortedBy { it.t }) {
            val len = LEN[m0.kind] ?: continue
            var m = m0
            // text
            m = when (m.kind) {
                TITLE -> m.copy(text = fitTitle(m.text))
                CODE -> m.copy(code = fitCode(m.code), title = m.title.trim().ifBlank { if (m.lang.lowercase() == "bash") "Terminal" else "code" }.take(24))
                STRIP -> m.copy(text = fitStrip(m.text))
                BROLL -> m.copy(query = m.query.trim().lowercase().replace(Regex("[^a-z0-9 ]"), " ").replace(Regex("\\s+"), " ").trim().split(' ').take(5).joinToString(" "))
                EMOJI -> m.copy(emoji = m.emoji.trim().ifBlank { "🔥" }.let { e -> if (e.codePointCount(0, e.length) > 2) e.substring(0, e.offsetByCodePoints(0, 1)) else e })
                else -> m.copy(strength = m.strength.coerceIn(1.05f, 1.22f))
            }
            if ((m.kind == TITLE || m.kind == STRIP) && m.text.isBlank()) { notes.add("${m.kind} bina text hataya"); continue }
            if (m.kind == CODE && m.code.lines().count { it.isNotBlank() } < 2) { notes.add("code bahut chhota, hataya"); continue }
            if (m.kind == BROLL && m.query.isBlank()) { notes.add("broll bina query hataya"); continue }
            // time
            val t = m.t.coerceIn(0L, max(0L, endMax))
            var e = if (len.max == 0L) t else (if (m.e <= t) t + len.def else m.e).coerceIn(t + len.min, t + len.max)
            if (len.max > 0 && e > endMax) e = endMax
            if (len.max > 0 && e - t < len.min) { notes.add("${m.kind} @${t / 100 / 10.0}s aakhri second mein, hataya"); continue }
            m = m.copy(t = t, e = e)
            if (m.kind != TITLE && m.kind != ZOOM && m.t < firstSpeechMs + 800) { notes.add("${m.kind} hook mein tha, hataya"); continue }
            if (m.kind == BROLL || m.kind == CODE) m = m.copy(transition = m.transition.lowercase().takeIf { it in TRANS } ?: TRANS[fixed.count { it.kind == BROLL || it.kind == CODE } % 3],
                sfx = m.sfx.lowercase().takeIf { it in setOf("whoosh", "none") } ?: "whoosh")
            if (m.kind == TITLE || m.kind == EMOJI) m = m.copy(sfx = m.sfx.lowercase().takeIf { it in setOf("pop", "none") } ?: "pop")
            fixed.add(m)
        }
        // big visuals: never together, ≥ GAP apart; a higher-priority later one replaces the earlier
        val big = ArrayList<Mom>()
        for (m in fixed.filter { it.kind in BIG }) {
            val clash = big.lastOrNull()?.takeIf { m.t < it.e + GAP_MS }
            if (clash == null) { big.add(m); continue }
            val fbOld = clash.why.startsWith(FALLBACK); val fbNew = m.why.startsWith(FALLBACK)
            if ((PRIO[m.kind] ?: 0) > (PRIO[clash.kind] ?: 0) || (PRIO[m.kind] == PRIO[clash.kind] && fbOld && !fbNew)) { big.remove(clash); big.add(m); notes.add("${clash.kind} ki jagah ${m.kind} (ek saath the)") }
            else notes.add("${m.kind} @${m.t / 100 / 10.0}s ${clash.kind} se takra raha tha, hataya")
        }
        // per-kind caps (keep the earliest, spread)
        val capped = big.groupBy { it.kind }.flatMap { (k, l) -> thin(l, capOf(k, durMs)).also { if (it.size < l.size) notes.add("$k ${l.size}→${it.size} (zyada the)") } }
        // emoji: ≥ 1.5 s apart, never on a B-roll / code window; zoom ≥ 1.2 s apart, not during B-roll
        val emo = ArrayList<Mom>()
        for (m in fixed.filter { it.kind == EMOJI }) {
            if (capped.any { (it.kind == BROLL || it.kind == CODE) && m.t < it.e && m.t + EMOJI_MS > it.t }) continue
            if (emo.lastOrNull()?.let { m.t - it.t < 1500 } == true) continue
            emo.add(m.copy(e = m.t + EMOJI_MS))
        }
        val zo = ArrayList<Mom>()
        for (m in fixed.filter { it.kind == ZOOM }) {
            if (capped.any { it.kind == BROLL && m.t >= it.t - 200 && m.t < it.e }) continue
            if (zo.lastOrNull()?.let { m.t - it.t < 1200 } == true) continue
            zo.add(m)
        }
        val out = (capped + thin(emo, capOf(EMOJI, durMs)) + thin(zo, capOf(ZOOM, durMs))).sortedBy { it.t }
        val dropped = p.moms.size - out.size
        if (dropped > 0) notes.add(0, "plan theek kiya: ${p.moms.size} → ${out.size}")
        val hook = p.hook?.let { Hook(it.text.uppercase().take(40), it.sub.uppercase().take(24)) }
        val thumb = (p.thumb ?: p.hook)?.let { Hook(it.text.uppercase().take(40), it.sub.uppercase().take(24)) }
        return p.copy(hook = hook, moms = out, thumb = thumb, music = p.music.lowercase().ifBlank { "upbeat" }, notes = p.notes + notes)
    }

    /** keep at most [n], spread evenly over the list (never the same clustered few). */
    fun <T> thin(l: List<T>, n: Int): List<T> {
        if (l.size <= n) return l
        if (n <= 0) return emptyList()
        if (n == 1) return listOf(l[0])
        return (0 until n).map { i -> l[(i * (l.size - 1).toDouble() / (n - 1)).roundToInt()] }.distinct()
    }

    // ------------------------------------------------------------------ json round trip (job storage: ProOptions.smartPlan)
    fun toJson(p: Plan): String {
        val j = JSONObject().put("music", p.music).put("source", p.source).put("maskDir", p.maskDir).put("notes", JSONArray(p.notes.take(12)))
        p.hook?.let { j.put("hook", JSONObject().put("text", it.text).put("sub", it.sub)) }
        p.thumb?.let { j.put("thumbnail", JSONObject().put("text", it.text).put("sub", it.sub)) }
        j.put("segments", JSONArray().apply { p.segs.forEach { put(JSONObject().put("s", it.s / 1000.0).put("e", it.e / 1000.0).put("meaning", it.meaning).put("emotion", it.emotion)) } })
        j.put("moments", JSONArray().apply { p.moms.forEach { m ->
            val o = JSONObject().put("kind", m.kind).put("t", m.t / 1000.0).put("e", m.e / 1000.0)
            if (m.text.isNotEmpty()) o.put("text", m.text); if (m.query.isNotEmpty()) o.put("query", m.query); if (m.why.isNotEmpty()) o.put("why", m.why)
            if (m.lang.isNotEmpty()) o.put("lang", m.lang); if (m.title.isNotEmpty()) o.put("title", m.title); if (m.code.isNotEmpty()) o.put("code", m.code)
            if (m.emoji.isNotEmpty()) o.put("emoji", m.emoji); if (m.color.isNotEmpty()) o.put("color", m.color); if (m.transition.isNotEmpty()) o.put("transition", m.transition)
            if (m.sfx.isNotEmpty()) o.put("sfx", m.sfx); if (m.kind == ZOOM) o.put("strength", m.strength.toDouble()); if (m.clip.isNotEmpty()) o.put("clip", m.clip)
            put(o) } })
        return j.toString()
    }

    // ------------------------------------------------------------------ B-roll pick (Gemini looks at 4–5 candidate thumbnails)
    object Pick {
        data class Cand(val id: String, val url: String, val thumb: String, val tags: String, val w: Int, val h: Int, val durS: Double, val bytes: Long)
        data class Result(val index: Int, val why: String)   // index = -1 → none matches
        const val MAX = 5

        fun prompt(m: Mom, line: String, n: Int): String =
            "A creator says (Hinglish): \"${line.trim()}\".\nThe edit wants a 1–2 s stock B-roll here that shows: \"${m.query}\" (${m.why.ifBlank { "what he says" }}).\n" +
            "Attached are $n candidate clip thumbnails, numbered 1..$n in order. Pick the ONE that clearly and literally shows what he is saying " +
            "(a viewer should instantly connect it to his words). If none clearly matches (wrong subject, random building/book/nature filler, text in another language, watermark), answer 0.\n" +
            "Return ONLY JSON: {\"pick\": <0..$n>, \"why\": \"short reason\"}"

        fun parse(raw: String?, n: Int): Result {
            val b = raw?.let { jsonBody(it) } ?: return Result(-1, "jawab samajh nahi aaya")
            return try {
                val j = JSONObject(b); val k = j.optInt("pick", 0)
                if (k in 1..n) Result(k - 1, j.optString("why").take(80)) else Result(-1, j.optString("why").ifBlank { "koi match nahi" }.take(80))
            } catch (_: Exception) { Result(-1, "jawab samajh nahi aaya") }
        }

        /** ONE Gemini call for every slot (his free quota: ~2 calls per edit): slot k's candidates are images k.1..k.n in order. */
        fun batchPrompt(slots: List<Pair<Mom, String>>, counts: List<Int>): String {
            val sb = StringBuilder("You are picking stock B-roll for a creator's reel. For each slot below, the attached images are the candidate clip thumbnails, " +
                "in order: slot 1's candidates first, then slot 2's, etc. (labels like S1C2 = slot 1 candidate 2 are written before each image).\n" +
                "Pick the ONE candidate that clearly and literally shows what he says at that moment (a viewer should instantly connect it to his words). " +
                "If none clearly matches (wrong subject, random building/book/nature filler, watermark, text in another language), answer 0 for that slot.\n\n")
            slots.forEachIndexed { i, (m, line) -> sb.append("Slot ${i + 1}: he says \"${line.trim()}\"; wanted: \"${m.query}\" (${m.why.ifBlank { "what he says" }}); ${counts[i]} candidates.\n") }
            sb.append("\nReturn ONLY JSON: {\"picks\": [{\"slot\": 1, \"pick\": <0..n>, \"why\": \"short reason\"}, ...]}")
            return sb.toString()
        }
        fun parseBatch(raw: String?, counts: List<Int>): List<Result> {
            val out = MutableList(counts.size) { Result(-1, "jawab nahi aaya") }
            val b = raw?.let { jsonBody(it) } ?: return out
            try {
                val a = JSONObject(b).optJSONArray("picks") ?: return out
                for (i in 0 until a.length()) {
                    val o = a.optJSONObject(i) ?: continue
                    val s = o.optInt("slot", i + 1) - 1; if (s !in counts.indices) continue
                    val k = o.optInt("pick", 0)
                    out[s] = if (k in 1..counts[s]) Result(k - 1, o.optString("why").take(80)) else Result(-1, o.optString("why").ifBlank { "koi match nahi" }.take(80))
                }
            } catch (_: Exception) {}
            return out
        }

        /** Pixabay hits → up to [MAX] usable candidates (phone-friendly rendition, portrait or landscape ≤ 1280, ≤ 12 MB, ≥ 2 s). */
        fun candidates(json: String, used: Set<String> = emptySet()): List<Cand> {
            val out = ArrayList<Cand>()
            val hits = try { JSONObject(json).optJSONArray("hits") } catch (_: Exception) { null } ?: return out
            for (i in 0 until hits.length()) {
                val h = hits.optJSONObject(i) ?: continue
                val vids = h.optJSONObject("videos") ?: continue
                val r = listOf("small", "medium", "tiny").mapNotNull { vids.optJSONObject(it) }.firstOrNull { v ->
                    val w = v.optInt("width"); val hh = v.optInt("height"); v.optString("url").startsWith("https://") && max(w, hh) in 480..1920 && v.optLong("size", 0) in 1..12_000_000
                } ?: continue
                val url = r.optString("url"); if (url in used) continue
                val thumb = r.optString("thumbnail").ifBlank { vids.optJSONObject("tiny")?.optString("thumbnail") ?: "" }
                    .ifBlank { h.optString("picture_id").takeIf { it.isNotBlank() }?.let { "https://i.vimeocdn.com/video/${it}_295x166.jpg" } ?: "" }
                if (thumb.isBlank() || h.optDouble("duration", 0.0) < 2.0) continue
                out.add(Cand(h.optString("id"), url, thumb, h.optString("tags"), r.optInt("width"), r.optInt("height"), h.optDouble("duration", 0.0), r.optLong("size")))
                if (out.size >= MAX) break
            }
            return out
        }

        /** A slot with no matching clip becomes a 3D title (his key word) or, when he talks tech, a code window — never a mismatched clip. */
        fun fallbackFor(m: Mom, line: String): Mom {
            val tech = Regex("(?i)\\b(code|coding|program|developer|development|web|app|java|python|dsa|api|server|backend|frontend|website|html|css|javascript|sql|skill)\\b").containsMatchIn(line + " " + m.query)
            val why = FALLBACK + " " + m.query
            return if (tech) m.copy(kind = CODE, e = max(m.e, m.t + 2400), lang = "javascript", title = "skill.js", code = techCode(line + " " + m.query), clip = "", why = why)
            else m.copy(kind = TITLE, text = fitTitle(keyword(line, m.query)), clip = "", sfx = "pop", why = why)
        }
        fun keyword(line: String, q: String): String {
            val stop = setOf("hai", "ho", "ki", "ke", "ka", "ko", "se", "me", "mein", "par", "aur", "bhi", "to", "ye", "wo", "the", "a", "an", "of", "and", "is", "kya", "agar", "jo", "na", "nahi", "sakti", "sakte", "kar", "karo", "karna", "bahut", "aap", "aapko", "tum", "tumhe", "hain", "hota", "hoti")
            val ws = line.split(Regex("[^\\p{L}\\p{N}.]+")).filter { it.length >= 3 && it.lowercase() !in stop }
            return (ws.maxByOrNull { it.length } ?: q.split(' ').firstOrNull() ?: "").uppercase()
        }
        fun techCode(s: String): String {
            val l = s.lowercase()
            return when {
                "java" in l || "dsa" in l -> "int[] a = {3, 8, 15};\nint x = 15;\nfor (int v : a) {\n  if (v == x)\n    print(\"mil gaya ✅\");\n}"
                "app" in l -> "fun onCreate() {\n  setContent {\n    Text(\"Meri App 📱\")\n  }\n}"
                "python" in l -> "skill = \"python\"\nfor day in range(1460):\n    practice(skill)\nprint(\"job ready ✅\")"
                else -> "let skill = \"web dev\";\nlet days = 0;\nwhile (days < 1460) {\n  practice(skill);\n  days++;\n}"
            }
        }
    }

    // ------------------------------------------------------------------ placement (output coords, normalised 0..1)
    object Place {
        /** Code window: ≥ 62 % of the width; between his chin and the captions, else above his head; never over the face. */
        fun code(face: NBox?, capY: Float, lines: Int): NBox {
            val w = 0.84f
            val want = (0.085f + 0.034f * lines).coerceIn(0.17f, 0.34f)
            val capTop = capY - 0.055f
            val f = face ?: NBox(0.36f, 0.20f, 0.64f, 0.42f)
            // 1) between his chin and the captions (sits on the captions, away from the face)
            val bTop = f.b + 0.015f
            if (capTop - bTop >= 0.15f) { val h = min(want, capTop - bTop); return NBox(0.5f - w / 2, capTop - h, 0.5f + w / 2, capTop) }
            // 2) above his head
            val aBot = f.t - 0.35f * (f.b - f.t)      // above his hair, not just the face box
            if (aBot - 0.04f >= 0.15f) { val h = min(want, aBot - 0.04f); return NBox(0.5f - w / 2, aBot - h, 0.5f + w / 2, aBot) }
            // 3) tight close-up: under the chin anyway (≥ 0.12 high, may run over the caption band — captions draw on top)
            val top = min(bTop, 0.86f)
            return NBox(0.5f - w / 2, top, 0.5f + w / 2, min(0.97f, top + max(0.12f, min(want, capTop - top))))
        }
        /** 3D title zone: the top band, its bottom edge just over the top of his head (the person mask cuts the head out of it). */
        fun title(face: NBox?): NBox {
            val f = face ?: NBox(0.36f, 0.22f, 0.64f, 0.44f)
            val cy = (f.t - 0.02f).coerceIn(0.16f, 0.34f)
            return NBox(0.04f, max(0.04f, cy - 0.19f), 0.96f, cy + 0.05f)
        }
        /** Strip / lower third: just above the captions. */
        fun strip(face: NBox?, capY: Float): NBox {
            val b = capY - 0.065f; val t = b - 0.074f
            val f = face
            return if (f != null && t < f.b) NBox(0.06f, f.b + 0.01f, 0.94f, f.b + 0.084f) else NBox(0.06f, t, 0.94f, b)
        }
        /** Emoji pop: beside the face on the wider side (never on it). */
        fun emoji(face: NBox?, idx: Int): Pair<Float, Float> {
            val f = face ?: return Pair(if (idx % 2 == 0) 0.2f else 0.8f, 0.45f)
            // v1.64.1: the v1.64 coerceIn(f.r + 0.09, 0.9) threw for any face wider than ~60 % of the frame (his normal selfie
            // framing) and the whole Smart Edit was silently dropped. Every range here is constant or checked first.
            val roomR = 1f - f.r; val roomL = f.l
            val y0 = (f.t + f.b) / 2 + (if (idx % 2 == 0) -0.02f else 0.06f)
            if (max(roomR, roomL) >= 0.14f) {
                val x = if (roomR >= roomL) f.r + roomR / 2 else roomL / 2
                return Pair(x.coerceIn(0.07f, 0.93f), y0.coerceIn(0.08f, 0.66f))
            }
            // his face fills the width: above his head when there is room, else under the chin (alternating sides)
            val x = if (idx % 2 == 0) 0.22f else 0.78f
            if (f.t - 0.08f >= 0.10f) return Pair(x, f.t - 0.08f)
            if (f.b + 0.07f <= 0.95f) return Pair(x, f.b + 0.07f)
            return Pair(x, 0.06f)
        }
        fun overlaps(a: NBox, b: NBox) = a.l < b.r && b.l < a.r && a.t < b.b && b.t < a.b
    }

    // ------------------------------------------------------------------ the edit the painter draws (output ms)
    data class Title(val t: Long, val dur: Long, val text: String, val color: String, val hook: Boolean = false, val sub: String = "")
    data class CodeWin(val t: Long, val dur: Long, val title: String, val lang: String, val code: String, val box: NBox)
    data class Strip(val t: Long, val dur: Long, val text: String, val color: String, val box: NBox)
    data class Emo(val t: Long, val emoji: String, val x: Float, val y: Float)
    data class Edit(val titles: List<Title>, val codes: List<CodeWin>, val strips: List<Strip>, val emojis: List<Emo>, val thumb: Hook?, val titleBox: NBox,
                    /** source-time windows the phone segments his person mask for (3D titles behind the head) */
                    val maskWindows: List<Span> = emptyList(), val maskDir: String = "",
                    /** v1.64.1: moments that could not be placed (named in the export log) */
                    val skipped: List<String> = emptyList(),
                    /** v1.65 timeline: edit ms → mask source ms ranges [t0, t1, src0, speed‰] ([V165Compile.maskSrc]); empty = edit == project map */
                    val maskSrc: List<LongArray> = emptyList()) {
        fun any(t: Long) = titles.any { t >= it.t && t < it.t + it.dur } || codes.any { t >= it.t && t < it.t + it.dur } ||
            strips.any { t >= it.t && t < it.t + it.dur } || emojis.any { t >= it.t && t < it.t + EMOJI_MS }
    }

    fun fromJson(s: String?): Plan? = s?.takeIf { it.isNotBlank() }?.let { parse(it, Long.MAX_VALUE) }

    /**
     * Plan (source ms) → the project: replaces FRIDAY's keyword B-roll / cards with the director's choices, keeps captions / cuts / end card.
     * A moment whose words were cut shrinks; below its minimum it leaves. Only B-roll with a downloaded clip is used.
     */
    fun apply(e: ProEdl, p: Plan): ProEdl {
        val map = e.map
        val main = e.mainMs
        fun out(m: Mom): Pair<Long, Long> { val a = map.toOut(m.t); val b = if (m.e > m.t) map.toOut(m.e) else a; return Pair(a, max(a, b)) }
        val face = e.face
        val cam = try { e.camera() } catch (_: Throwable) { null }
        /** his face in OUTPUT coords over [a, b] (union), so nothing is placed where the camera puts his face */
        fun faceIn(a: Long, b: Long): NBox? {
            if (cam == null) return face
            var r: NBox? = null; var t = a
            while (t <= b) { cam.faceOut(t)?.let { f -> r = r?.let { NBox(min(it.l, f.l), min(it.t, f.t), max(it.r, f.r), max(it.b, f.b)) } ?: f }; t += 100 }
            return r ?: face
        }
        val capY = e.layout.capY
        val last = main - TAIL_FREE_MS
        val broll = ArrayList<BrollSlot>(); val titles = ArrayList<Title>(); val codes = ArrayList<CodeWin>(); val strips = ArrayList<Strip>()
        val emojis = ArrayList<Emo>(); val zooms = ArrayList<Long>(); val sfx = ArrayList<SfxCue>(); val trans = ArrayList<Transition>()
        val maskWin = ArrayList<Span>()
        // the hook = a 3D title behind his head for the first ~2 s (captions keep running under it)
        val hookTitle = p.hook?.let { h -> Title(0L, min(HOOK_MS, max(1200L, main / 4)), fitTitle(h.text), "yellow", hook = true, sub = h.sub) }
        hookTitle?.let { titles.add(it); maskWin.add(Span(map.toSrc(0), map.toSrc(it.dur))) }
        var busyTo = hookTitle?.dur ?: 0L
        val skipped = ArrayList<String>()
        for (m in p.moms.sortedBy { it.t }) try {
            val (a0, b00) = out(m)
            val len = LEN[m.kind] ?: continue
            // words partly cut away: the moment keeps its minimum length on the kept speech right after (re-anchored, not dropped)
            val b0 = if (len.max > 0 && b00 - a0 < len.min) a0 + len.min else b00
            val b = min(b0, last)
            var a = a0
            if (m.kind in BIG) {
                val free = busyTo + (if (busyTo > 0) GAP_MS / 2 else 0)
                if (a < free) a = free      // slide just past the previous visual instead of dropping it
                if (b - a < len.min * 6 / 10) continue
            }
            when (m.kind) {
                BROLL -> { if (m.clip.isBlank()) continue
                    broll.add(BrollSlot(a, b - a, PREFIX + m.clip, "full"))
                    trans.add(Transition(a, m.transition.ifBlank { "push" })); if (m.sfx != "none") sfx.add(SfxCue(max(0L, a - 120), if (m.transition == "whip") "whip" else "whoosh", -10f))
                }
                TITLE -> { titles.add(Title(a, b - a, m.text, m.color)); maskWin.add(Span(m.t, m.e)); if (m.sfx != "none") sfx.add(SfxCue(a, "pop", -12f)) }
                CODE -> { codes.add(CodeWin(a, b - a, m.title, m.lang, m.code, Place.code(faceIn(a, b), capY, m.code.lines().size))); if (m.sfx != "none") sfx.add(SfxCue(max(0L, a - 100), "whoosh", -13f)) }
                STRIP -> strips.add(Strip(a, b - a, m.text, m.color, Place.strip(faceIn(a, b), capY)))
                EMOJI -> { if (a in 200..last) { val (x, y) = Place.emoji(faceIn(a, a + EMOJI_MS), emojis.size); emojis.add(Emo(a, m.emoji, x, y)); if (m.sfx != "none") sfx.add(SfxCue(a, "pop", -14f)) } ; continue }
                ZOOM -> { if (a in 300..last) zooms.add(a); continue }
            }
            if (m.kind in BIG) busyTo = b
        } catch (x: Exception) { skipped.add("${m.kind}@${m.t / 1000}s ${x.javaClass.simpleName}") }     // v1.64.1: one bad moment drops itself, never the whole edit
        // gaps: > 4.5 s with no big visual → his own stressed word as a 3D title (or the line as a strip), so it is never "just him + wall" for long
        val bigSpans = (titles.map { Span(it.t, it.t + it.dur) } + codes.map { Span(it.t, it.t + it.dur) } + strips.map { Span(it.t, it.t + it.dur) } + broll.map { Span(it.t, it.t + it.dur) }).sortedBy { it.s }
        var prevEnd = 0L; var filled = 0; val maxFill = max(1, (main / 8000).toInt())
        for (sp in bigSpans + listOf(Span(last, last))) {
            if (sp.s - prevEnd >= GAP_FILL_MS && filled < maxFill) {
                val mid = (prevEnd + sp.s) / 2
                val pg = e.pages.filter { it.s >= prevEnd + GAP_MS && it.e <= sp.s - GAP_MS }.minByOrNull { abs((it.s + it.e) / 2 - mid) }
                val w = pg?.words?.filter { it.emph && it.text.length >= 3 }?.maxByOrNull { it.text.length } ?: pg?.words?.maxByOrNull { it.text.length }?.takeIf { it.text.length >= 5 }
                if (pg != null && w != null) {
                    val t0 = max(prevEnd + GAP_MS, w.s - 150)
                    if (filled % 2 == 0) { val d = min(1600L, sp.s - GAP_MS - t0); if (d >= 1200) { titles.add(Title(t0, d, fitTitle(w.text.trim(',', '.', '!', '?').uppercase()), if (filled % 4 == 0) "orange" else "yellow")); maskWin.add(Span(map.toSrc(t0), map.toSrc(t0 + d))); sfx.add(SfxCue(t0, "pop", -13f)); filled++ } }
                    else { val d = min(2200L, sp.s - GAP_MS - t0); if (d >= 1500) { strips.add(Strip(t0, d, fitStrip(pg.words.joinToString(" ") { it.text }), "teal", Place.strip(faceIn(t0, t0 + d), capY))); filled++ } }
                }
            }
            prevEnd = max(prevEnd, sp.e)
        }
        titles.sortBy { it.t }; strips.sortBy { it.t }
        val ed = Edit(titles, codes, strips, emojis, p.thumb ?: p.hook, Place.title(face), maskWin, p.maskDir, skipped = skipped)
        // B-roll returns: a small camera bump back on his face (v1.63 "return" move), whoosh only on entries
        val back = broll.map { Transition(it.t + it.dur, "return") }
        val keepSfx = e.sfx.filter { s -> s.name !in setOf("whoosh", "whip", "pop") }
        val punches = (e.punches.filter { pt -> broll.none { pt >= it.t - 200 && pt < it.t + it.dur } } + zooms).distinct().sorted()
            .fold(ArrayList<Long>()) { acc, t -> if (acc.isEmpty() || t - acc.last() >= 1200) acc.add(t); acc }
        return e.copy(broll = broll, cards = emptyList(), transitions = (trans + back).sortedBy { it.t },
            sfx = (keepSfx + sfx).sortedBy { it.t }, punches = punches,
            stickers = emptyList(), layers = e.layers.filter { !V148Project.isV2Layer(it) },      // FRIDAY's auto v2 text / code layers off; his own layers stay
            hook = if (hookTitle != null) null else e.hook, smart = ed)
    }

    // ------------------------------------------------------------------ colours (his palette)
    const val TEAL = 0xFF0A343F.toInt(); const val TEAL2 = 0xFF04717F.toInt(); const val ORANGE = 0xFFFA963D.toInt()
    const val GOLD = 0xFFFCC565.toInt(); const val YEL = 0xFFFDE500.toInt(); const val WHITE = 0xFFFFFFFF.toInt()
    /** face colour (top, bottom of the gradient) + extrusion side colours for a 3D title */
    fun titleColors(c: String): IntArray = when (c.lowercase()) {
        "orange" -> intArrayOf(GOLD, ORANGE, TEAL2, TEAL)
        "white" -> intArrayOf(WHITE, GOLD, TEAL2, TEAL)
        else -> intArrayOf(YEL, GOLD, TEAL2, TEAL)
    }
    fun stripColor(c: String): Int = when (c.lowercase()) { "orange" -> ORANGE; "yellow" -> YEL; else -> TEAL2 }
}
