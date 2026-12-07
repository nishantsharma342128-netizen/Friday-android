package com.nishant.jarvis

import java.util.Locale

// ================================================================================================ v1.61 smart phone control (JARVIS)
// Rules (ideas only, no code) inspired by Google's ARTEMIS agent loop: check the target before acting, verify after every action,
// element → fuzzy → scroll → coordinate → visual fallback, blocked actions come back for recovery, a short step history so it never loops.
// This is NOT a second agent: it is the hands of the EXISTING phone commands (Cmd.Tap / Cmd.Type in Actions) and the EXISTING
// multi-step chain (PowerPack.runChain) and team plan (McuAndroid). Pure Kotlin so every rule is unit-tested off the phone.

object PhoneSense {
    /** Targeting fallback chain, in this exact order. */
    enum class Tier { EXACT, FUZZY, SCROLL, COORD, VISION }
    val ORDER = listOf(Tier.EXACT, Tier.FUZZY, Tier.SCROLL, Tier.COORD, Tier.VISION)

    const val MAX_STEPS = 12          // hard cap of physical actions (taps, retries, scrolls, recoveries) per task
    const val MAX_SCROLLS = 3
    const val STUCK_SAME = 3          // same screen this many steps in a row with nothing working = stuck
    const val SETTLE_MS = 700L

    /** One visible node on the phone screen (cx/cy = centre in px). */
    data class Cand(val label: String, val viewId: String = "", val clickable: Boolean = true, val cx: Int = -1, val cy: Int = -1,
                    val editable: Boolean = false, val password: Boolean = false, val state: String = "")
    data class Screen(val pkg: String, val cands: List<Cand>, val w: Int = 1080, val h: Int = 2400) {
        /** Signature of what is on screen (labels + toggle states + app) — changes when the screen really changes. */
        val sig: Int by lazy { (pkg + "|" + cands.joinToString("\u0001") { it.label.trim() + "#" + it.state }).hashCode() }
        fun hasText(t: String): Boolean { val q = TextUtil.plain(t); return q.isNotEmpty() && cands.any { TextUtil.plain(it.label).contains(q) } }
    }
    data class Pick(val index: Int, val tier: Tier, val score: Double, val cand: Cand)

    // ------------------------------------------------------------------ safety: a fallback never turns a harmless ask into a risky tap
    private val RISKY = Regex("(?i)\\b(?:send|pay|payment|pay now|delete|remove|post|publish|share|upload|buy|order|place order|transfer|uninstall|bhejo|bhej|bhejein|bhugtan|hatao|mitao|delete karo|post karo)\\b|भेजें|भेजो|भुगतान|हटाएं|मिटाएं|पोस्ट")
    fun risky(label: String): Boolean = RISKY.containsMatchIn(label) || RISKY.containsMatchIn(TextUtil.plain(label))
    /** A node may be tapped for [want] only if it is not risky, or he himself asked for a risky word. */
    fun allowed(want: String, label: String): Boolean = !risky(label) || risky(want)

    private fun idWords(viewId: String) = TextUtil.plain(viewId.substringAfterLast('/').replace('_', ' ').replace(Regex("([a-z])([A-Z])"), "$1 $2"))

    /** Tier 1: element by text / content-desc / view-id, exact (case + script insensitive). */
    fun exact(want: String, s: Screen): Pick? {
        val q = TextUtil.plain(want); if (q.isEmpty()) return null
        s.cands.forEachIndexed { i, c ->
            if (c.password) return@forEachIndexed
            val l = TextUtil.plain(c.label)
            if ((l == q || (c.viewId.isNotBlank() && idWords(c.viewId) == q)) && allowed(want, c.label)) return Pick(i, Tier.EXACT, 1.0, c)
        }
        return null
    }

    // tiny Hinglish → English button words (so "bhejo" finds "Send" only when he asked to send, "khojo" finds "Search")
    private val SYN = mapOf("khojo" to "search", "dhundo" to "search", "dhoondo" to "search", "talash" to "search", "wapas" to "back", "peeche" to "back",
        "aage" to "next", "agla" to "next", "pasand" to "like", "theek hai" to "ok", "thik hai" to "ok", "haan" to "yes", "nahi" to "no", "band" to "close",
        "bhejo" to "send", "bhej" to "send", "chalao" to "play", "ruko" to "pause", "setting" to "settings", "khata" to "account", "sadasya" to "subscribe")
    fun synonym(want: String): String? = SYN[TextUtil.plain(want)]

    /** Tier 2: fuzzy text (Hindi/English, case-insensitive, typo tolerant) — the app's own matcher, no second one. */
    fun fuzzy(want: String, s: Screen, min: Double = 0.7): Pick? {
        val q = TextUtil.plain(want); if (q.isEmpty()) return null
        val alt = synonym(want)
        var best: Pick? = null
        s.cands.forEachIndexed { i, c ->
            if (c.password || c.label.isBlank() || c.label.length >= 80 || !allowed(want, c.label)) return@forEachIndexed
            val l = TextUtil.plain(c.label)
            var sc = TextUtil.matchScore(q, c.label).let { if (l.contains(q) && q.length >= 2) maxOf(it, 0.8) else it }
            if (alt != null) sc = maxOf(sc, if (l == alt) 0.95 else if (l.split(" ").contains(alt)) 0.85 else 0.0)
            if (c.viewId.isNotBlank()) sc = maxOf(sc, TextUtil.matchScore(q, idWords(c.viewId)) * 0.9)
            if (sc > (best?.score ?: 0.0)) best = Pick(i, Tier.FUZZY, sc, c)
        }
        return best?.takeIf { it.score >= min }
    }

    /** Element tiers on the current screen (exact first, then fuzzy). */
    fun find(want: String, s: Screen): Pick? = exact(want, s) ?: fuzzy(want, s)

    /** Tier 4: the same match, tapped as a coordinate from its bounds (for custom views whose click action does nothing). */
    fun coord(p: Pick?): Pair<Int, Int>? = p?.cand?.takeIf { it.cx >= 0 && it.cy >= 0 }?.let { it.cx to it.cy }

    // ------------------------------------------------------------------ tier 5: the app's existing screenshot + vision (his own free key)
    fun visionPrompt(want: String) = "This is a phone screenshot. Find the tappable element the user means by \"$want\". " +
        "Reply ONLY JSON {\"x\":X,\"y\":Y} with the element centre, X and Y from 0 to 1000 (fraction of width/height ×1000). If it is not visible reply {\"none\":true}."
    /** Parses {"x":..,"y":..} (0..1000) or {"box_2d":[ymin,xmin,ymax,xmax]} into screen px; null when none / garbage / off-screen. */
    fun parseVisionPoint(reply: String?, w: Int, h: Int): Pair<Int, Int>? {
        val t = reply ?: return null
        if (Regex("\"none\"\\s*:\\s*true").containsMatchIn(t)) return null
        fun num(k: String) = Regex("\"$k\"\\s*:\\s*(-?[0-9.]+)").find(t)?.groupValues?.get(1)?.toDoubleOrNull()
        var x = num("x"); var y = num("y")
        if (x == null || y == null) {
            val b = Regex("\\[\\s*(-?[0-9.]+)\\s*,\\s*(-?[0-9.]+)\\s*,\\s*(-?[0-9.]+)\\s*,\\s*(-?[0-9.]+)\\s*]").find(t) ?: return null
            val v = b.groupValues.drop(1).map { it.toDouble() }
            y = (v[0] + v[2]) / 2; x = (v[1] + v[3]) / 2
        }
        if (x < 0 || y < 0 || x > 1000 || y > 1000) return null
        return (x / 1000.0 * w).toInt() to (y / 1000.0 * h).toInt()
    }

    // ------------------------------------------------------------------ step history (current task only, in memory)
    data class Step(val action: String, val sig: Int, val ok: Boolean)
    class Memory(val cap: Int = MAX_STEPS) {
        private val list = ArrayList<Step>()
        val steps: List<Step> get() = list
        val count get() = list.size
        fun add(action: String, sig: Int, ok: Boolean) { list.add(Step(action, sig, ok)); if (list.size > 40) list.removeAt(0) }
        fun capped() = list.size >= cap
        /** This exact action already failed on this exact screen → don't do it again (no loops). */
        fun triedAndFailed(action: String, sig: Int) = list.any { it.action == action && it.sig == sig && !it.ok }
        /** No progress: the last [STUCK_SAME] steps all failed on the same screen. */
        fun stuck(): Boolean { if (list.size < STUCK_SAME) return false; val t = list.takeLast(STUCK_SAME); return t.all { !it.ok } && t.map { it.sig }.distinct().size == 1 }
        fun clear() = list.clear()
        fun summary(): String = list.takeLast(6).joinToString(" → ") { (if (it.ok) "✓" else "✗") + it.action }
    }

    // ------------------------------------------------------------------ verification
    /** Did the expected change happen? App (pkg) / text that should appear / else any real screen change. */
    fun verified(before: Screen?, after: Screen?, expectPkg: String? = null, expectText: String? = null): Boolean {
        if (after == null) return false
        if (expectPkg != null) return after.pkg == expectPkg
        if (expectText != null && after.hasText(expectText)) return true
        if (before == null) return expectText == null
        return after.sig != before.sig
    }

    // ------------------------------------------------------------------ the hands (Android glue implements this; tests fake it)
    interface Hands {
        fun screen(): Screen?
        fun tapNode(p: Pick, long: Boolean): Boolean
        fun tapPoint(x: Int, y: Int, long: Boolean): Boolean
        fun scroll(down: Boolean): Boolean
        fun typeText(text: String, replace: Boolean): Boolean
        fun focusBox(): Boolean
        fun back(): Boolean
        fun reopen(pkg: String): Boolean
        /** The app's existing screenshot + vision path; null when not available (no key / secure screen). */
        fun vision(want: String, s: Screen): Pair<Int, Int>?
        fun pause(ms: Long)
    }

    enum class Why { NOT_FOUND, NO_CHANGE, STUCK, CAP, RISKY, NO_BOX, APP, NO_SCREEN }
    data class Outcome(val ok: Boolean, val tier: Tier? = null, val why: Why? = null, val line: String? = null, val tries: Int = 0, val log: List<String> = emptyList())

    fun blockedLine(why: Why, target: String): String = when (why) {
        Why.NOT_FOUND -> "\"$target\" screen pe nahi mila — scroll aur screenshot se bhi dhundha."
        Why.NO_CHANGE -> "\"$target\" dabaya par screen nahi badli, 2 tareeke try kiye. App ne roka shayad."
        Why.STUCK -> "Atak gaya — same screen pe kuch nahi badal raha, isliye ruk gaya."
        Why.CAP -> "${MAX_STEPS} steps ho gaye, loop na bane isliye ruk gaya."
        Why.RISKY -> "\"$target\" risky button hai (send/pay/delete/post) — tum bologe tabhi dabaunga."
        Why.NO_BOX -> "Koi text box nahi mila. Pehle text box pe tap karo."
        Why.APP -> "$target khul nahi paya."
        Why.NO_SCREEN -> "Screen padh nahi paya. Screen Control on hai na?"
    }

    /** One tap with verify → retry once → next tier, in [ORDER]. Risky labels are never retried automatically. */
    fun tap(h: Hands, want: String, long: Boolean = false, mem: Memory = Memory(), expectText: String? = null): Outcome {
        val log = ArrayList<String>()
        var tries = 0
        val start = h.screen() ?: return Outcome(false, why = Why.NO_SCREEN, line = blockedLine(Why.NO_SCREEN, want))
        var cur: Screen = start
        var lastWhy = Why.NOT_FOUND
        fun out(ok: Boolean, tier: Tier?, why: Why?) = Outcome(ok, tier, why, why?.let { blockedLine(it, want) }, tries, log)
        // does [act] change the screen? verify after; retry once if allowed
        fun attempt(tier: Tier, key: String, riskyTarget: Boolean, act: () -> Boolean): Boolean {
            for (n in 0..(if (riskyTarget) 0 else 1)) {
                if (mem.capped()) { lastWhy = Why.CAP; return false }
                if (n == 0 && mem.triedAndFailed(key, cur.sig)) { log.add("skip $key (pehle fail)"); return false }   // the one retry is deliberate
                tries++
                val did = act()
                h.pause(SETTLE_MS)
                val after = h.screen()
                val ok = did && verified(cur, after, expectText = expectText)
                mem.add(key, cur.sig, ok)
                log.add("${tier.name.lowercase(Locale.ROOT)} $key ${if (ok) "✓" else "✗"}")
                if (ok) return true
                if (after != null && after.sig != cur.sig) { cur = after; return true }   // something did change (did=false lies sometimes)
                if (mem.stuck()) { lastWhy = Why.STUCK; return false }
                lastWhy = Why.NO_CHANGE
            }
            return false
        }
        // 1 + 2: element exact → fuzzy
        val p0 = find(want, cur)
        if (p0 == null && cur.cands.any { risky(it.label) && TextUtil.matchScore(want, it.label) >= 0.7 } && !risky(want)) {
            return Outcome(false, why = Why.RISKY, line = blockedLine(Why.RISKY, want), log = listOf("risky match roka"))
        }
        if (p0 != null && attempt(p0.tier, "node:" + TextUtil.plain(p0.cand.label), risky(p0.cand.label)) { h.tapNode(p0, long) }) return out(true, p0.tier, null)
        if (lastWhy == Why.STUCK || lastWhy == Why.CAP) return out(false, null, lastWhy)
        // 3: scroll and search (down then back up)
        var found: Pick? = null
        if (p0 == null) {
            for (dir in listOf(true, false)) {
                var n = 0
                while (n < MAX_SCROLLS && found == null && !mem.capped()) {
                    val before = cur
                    if (!h.scroll(dir)) break
                    h.pause(SETTLE_MS); n++
                    val s = h.screen() ?: break
                    mem.add("scroll:" + (if (dir) "down" else "up"), before.sig, s.sig != before.sig)
                    cur = s
                    if (s.sig == before.sig) break          // end of the list
                    found = find(want, s)
                }
                if (found != null) break
            }
            if (found != null && attempt(Tier.SCROLL, "node:" + TextUtil.plain(found.cand.label), risky(found.cand.label)) { h.tapNode(found, long) }) return out(true, Tier.SCROLL, null)
            if (lastWhy == Why.STUCK || lastWhy == Why.CAP) return out(false, null, lastWhy)
        }
        // 4: coordinate from bounds (the click action did not work)
        val target = found ?: p0 ?: find(want, cur)
        coord(target)?.let { (x, y) ->
            if (attempt(Tier.COORD, "xy:$x,$y", risky(target!!.cand.label)) { h.tapPoint(x, y, long) }) return out(true, Tier.COORD, null)
            if (lastWhy == Why.STUCK || lastWhy == Why.CAP) return out(false, null, lastWhy)
        }
        // 5: vision on the existing screenshot path (last resort; only for a non-risky ask)
        if (!risky(want) && !mem.capped()) {
            val pt = h.vision(want, cur)
            if (pt != null && attempt(Tier.VISION, "vis:${pt.first},${pt.second}", false) { h.tapPoint(pt.first, pt.second, long) }) return out(true, Tier.VISION, null)
        }
        return out(false, null, if (target == null && lastWhy == Why.NOT_FOUND) Why.NOT_FOUND else if (mem.capped()) Why.CAP else lastWhy)
    }

    /** Type with verify: the text must show in a box afterwards; retry once (tap the box first), else say why. */
    fun type(h: Hands, text: String, mem: Memory = Memory()): Outcome {
        val log = ArrayList<String>()
        var tries = 0
        for (n in 0..1) {
            if (mem.capped()) return Outcome(false, why = Why.CAP, line = blockedLine(Why.CAP, text), tries = tries, log = log)
            val before = h.screen()
            if (n == 1) h.focusBox()
            tries++
            val did = h.typeText(text, replace = n == 1)
            if (!did && n == 0 && before?.cands?.none { it.editable } == true) return Outcome(false, why = Why.NO_BOX, line = blockedLine(Why.NO_BOX, text), tries = tries, log = log)
            h.pause(300)
            val after = h.screen()
            val box = after?.cands?.filter { it.editable }.orEmpty()
            val ok = did && (box.any { it.password } || box.any { TextUtil.plain(it.label).contains(TextUtil.plain(text)) })
            mem.add("type", before?.sig ?: 0, ok)
            log.add("type ${if (ok) "✓" else "✗"}")
            if (ok) return Outcome(true, tries = tries, log = log)
        }
        return Outcome(false, why = Why.NO_CHANGE, line = "\"${text.take(30)}\" type nahi hua — box ne text nahi liya.", tries = tries, log = log)
    }

    // ------------------------------------------------------------------ chain-level recovery (PowerPack.runChain / McuAndroid steps)
    enum class Rec { BACK, REOPEN }
    /** What to try when a chain step is blocked: back (closes a popup/keyboard), then reopen the app the chain opened. Each once. */
    fun recovery(tried: Set<Rec>, appPkg: String?, mem: Memory): Rec? = when {
        mem.capped() -> null
        Rec.BACK !in tried -> Rec.BACK
        Rec.REOPEN !in tried && !appPkg.isNullOrBlank() -> Rec.REOPEN
        else -> null
    }
    /** Steps whose result can be seen on screen (only these are verified in a chain). */
    fun screenStep(c: Cmd): Boolean = c is Cmd.OpenApp || c is Cmd.Tap || c is Cmd.Type
    fun chainLine(step: Int, text: String, why: String): String = "Step $step (\"${text.take(40)}\") pe atak gaya: $why"
}
