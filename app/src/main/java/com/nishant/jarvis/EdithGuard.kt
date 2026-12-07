package com.nishant.jarvis

import java.util.Locale

/*
 * v1.59 EDITH design + security guard (pure Kotlin, JVM-tested in V159GuardTest).
 *
 * His words (Nov 2, 5:45-6:00 AM): Hallmark ke design rules aur PentAGI ke "website hack na ho" rules EDITH mein — "repo app mai mat
 * dalna, bs repo ke rules copy kar lena". So nothing from either repo is bundled: the ideas are re-written here in our own words
 * (Hallmark, MIT: a design floor against default "AI" looks + a dealt direction + a lint pass; PentAGI, MIT: only the idea of a
 * security checklist before shipping, filled with OWASP Top-10 basics). Works offline; the only network use is EDITH's normal
 * AI call when one repair is needed.
 *
 *  [DesignFloor]  prompt text for every EDITH website build (EdithCore.SYSTEM) and Android UI build (DesignKit.promptRules).
 *  [DesignDeal]   one design direction per new build (palette + type pairing), never one of the last 3; his own style word wins.
 *  [SlopLint]     scans generated HTML/CSS/JS for floor breaks; deterministic fixes for the mechanical ones.
 *  [HackCheck]    static security scan (secrets, eval, innerHTML from data, http://, CSP, target=_blank, …) + deterministic fixes.
 *  [EdithGuard]   both together: review → fix → (one AI repair for what needs judgement) → short "Design check ✓ · Hacker check ✓".
 */

object DesignFloor {
    /** Websites (EdithCore.SYSTEM). Compact on purpose: it rides every build and edit. */
    const val WEB = """DESIGN FLOOR (always — it must look designed by a person, not generated):
- Declare colours, fonts, radius and spacing ONCE as CSS variables in :root (or the tailwind.config theme) and use only those tokens.
- Never: purple-to-blue/indigo/violet gradients or gradient text, a card inside another card, emoji used as icons (use small inline SVG icons or none), fake browser/phone/OS window frames, "trusted by" logo walls, invented numbers/metrics/testimonials/reviews/star ratings (only use facts Nishant gives), ALL-CAPS letter-spaced eyebrow labels above headings, "·"-separated meta strings.
- Words: about 80 visible words per screen at most. Hero = one headline + one short sentence + one main button, all visible without scrolling on a 360x640 phone.
- Layout: one centred content container with a max-width (about 1120px; text ~65ch), consistent spacing from the tokens. Sections sit in ONE consistent grid with equal-width columns (repeat(auto-fit, minmax(min(100%, 18rem), 1fr))) or in one centred column; never leave one card alone on its own row (make the last item span the row); no per-card max-width or auto margins inside a grid.
- Facts: never invent prices, offers, discounts, free trials, dates or deadlines; only what Nishant wrote. A footer year is the current year (or no year).
- Every link, button and input has a clear :focus-visible outline; AA contrast; real <a>/<button> elements; alt text on images.
- Motion: subtle, only transform and opacity; never "transition: all"; never animate width/height/top/left/margin; give a prefers-reduced-motion: reduce fallback.
- Overflow: overflow-x: clip on the page wrapper; never overflow-x: hidden on body and never width: 100vw."""

    /** Websites: the security half (PentAGI's checklist idea + OWASP basics, our words). */
    const val SECURE = """SECURITY FLOOR (it goes on the public internet — build like a careful security engineer):
- No API keys, passwords, tokens or secrets in any file. If a feature needs a key, the END USER types their own at runtime.
- Treat every user input and fetched text as hostile: show it with textContent/createElement (or escape it), never innerHTML/insertAdjacentHTML/document.write with that data; never eval, new Function, or setTimeout/setInterval with a string.
- Forms: validate every field (type, required, maxlength, pattern) and again in JS before use. No admin/debug/test pages, no password checks in JavaScript.
- Do not write a Content-Security-Policy tag yourself: JARVIS adds one that allows exactly the sources the page uses (object-src 'none'), so load scripts/styles/fonts only from the https CDNs you really need.
- Every target="_blank" link also has rel="noopener noreferrer"; every external resource loads over https://.
- Use addEventListener in app.js instead of inline onclick= attributes.
- localStorage only for harmless app data (todos, scores, settings) — never passwords, tokens or personal secrets."""

    /** Android UI (Compose / XML kit prompts): the same floor, in Android words; the kit's tokens are the only colours. */
    const val ANDROID = """DESIGN FLOOR (Android UI, always):
- Colours, type and shapes ONLY from the kit / MaterialTheme tokens — no hard-coded hex colours in screens.
- Never: purple-to-blue gradients, a card inside another card, fake phone/browser frames, invented numbers/reviews/testimonials, ALL-CAPS letter-spaced labels, "·"-separated meta strings, emoji inside titles, buttons or body text (the kit's one emoji avatar per row is fine).
- About 80 words per screen at most; the first screen shows one clear title, one sentence and one main action.
- Touch targets at least 48dp; contentDescription on icon-only buttons; respect the system "remove animations" setting; animate only alpha/translation/scale."""
}

object DesignDeal {
    data class Direction(val id: String, val name: String, val mood: String, val bg: String, val surface: String, val ink: String, val accent: String,
                         val accent2: String, val display: String, val body: String, val shape: String) {
        fun prompt(): String = "DESIGN DIRECTION for this build (dealt so builds don't look alike — follow it unless Nishant asked for a style): " +
            "$name — $mood. Tokens: --bg $bg; --surface $surface; --ink $ink; --accent $accent; --accent-2 $accent2. " +
            "Fonts (Google Fonts): \"$display\" for headings, \"$body\" for text. Shape: $shape."
    }

    /** Our own directions (inspired by Hallmark's genre idea; palettes and pairings are ours). No purple/indigo anywhere. */
    val ALL: List<Direction> = listOf(
        Direction("editorial", "Editorial", "magazine-like, big serif headline, thin rules, asymmetric grid, calm", "#F6F1E7", "#FFFDF8", "#1D1B16", "#B23A2B", "#6B645A",
            "Fraunces", "Source Serif 4", "square corners, 1px rules, no shadows"),
        Direction("minimal", "Modern minimal", "lots of white space, one accent, crisp sans type", "#FAFAF9", "#FFFFFF", "#111418", "#0F766E", "#E4E4E1",
            "Inter Tight", "Inter", "10px radius, hairline borders, almost no shadow"),
        Direction("atmospheric", "Atmospheric dark", "dark, moody, one warm light accent, photo-led", "#0E1416", "#162024", "#E8EEEC", "#E8A33D", "#7FA7A0",
            "Space Grotesk", "IBM Plex Sans", "12px radius, soft inner light, no neon"),
        Direction("playful", "Playful", "friendly, chunky, bright but not childish", "#FFF8EC", "#FFFFFF", "#2B2118", "#FF6B3D", "#2E9E6A",
            "Bricolage Grotesque", "Nunito", "18px radius, hard 3px offset shadows in ink colour"),
        Direction("brutal", "Brutalist", "raw, bold, visible grid, loud headline", "#F2F2EE", "#FFFFFF", "#000000", "#FFE600", "#FF3B30",
            "Archivo Black", "IBM Plex Mono", "no radius, 2px black borders, no gradients"),
        Direction("craft", "Warm craft", "organic, earthy, handmade feel", "#F4EEE6", "#FBF8F3", "#2F2A24", "#6E8B3D", "#C56A4A",
            "DM Serif Display", "DM Sans", "14px radius, paper-like surfaces, soft warm shadows"),
        Direction("terminal", "Tech mono", "developer tool look, dark with one green signal", "#0B0D0C", "#131715", "#D9F2E6", "#39D98A", "#5B6B63",
            "JetBrains Mono", "Inter", "6px radius, 1px hairlines, monospace labels in normal case"))

    private val WORDS: List<Pair<Regex, String>> = listOf(
        Regex("\\b(?:brutal|brutalist|raw|bold loud)\\b") to "brutal",
        Regex("\\b(?:minimal|minimalist|simple clean|clean|apple jaisa|apple like)\\b") to "minimal",
        Regex("\\b(?:playful|fun|kids|bachon|colou?rful|cute)\\b") to "playful",
        Regex("\\b(?:editorial|magazine|blog|news|akhbar|newspaper)\\b") to "editorial",
        Regex("\\b(?:hacker|terminal|developer|dev tool|coding|code)\\b") to "terminal",
        Regex("\\b(?:cafe|bakery|restaurant|organic|handmade|craft|wedding|shaadi)\\b") to "craft",
        Regex("\\b(?:dark|moody|night|cinematic|gaming|luxury|premium)\\b") to "atmospheric")

    /** The direction his words ask for (null = none named). */
    fun named(request: String): Direction? {
        val t = request.lowercase(Locale.ROOT)
        for ((re, id) in WORDS) if (re.containsMatchIn(t)) return ALL.first { it.id == id }
        return null
    }

    /** Deal one: his style word wins; else a direction not in the last 3 used, picked with [seed]. */
    fun deal(recent: List<String>, request: String = "", seed: Long = System.nanoTime()): Direction {
        named(request)?.let { return it }
        val avoid = recent.takeLast(3).toSet()
        val pool = ALL.filter { it.id !in avoid }.ifEmpty { ALL }
        return pool[(((seed % pool.size) + pool.size) % pool.size).toInt()]
    }

    fun remember(recent: List<String>, id: String, keep: Int = 6): List<String> = (recent + id).takeLast(keep)
    fun decode(s: String?): List<String> = s.orEmpty().split(',').map { it.trim() }.filter { it.isNotEmpty() }
    fun encode(l: List<String>): String = l.joinToString(",")

    /** Android kit: a palette + style not used in the last 2 builds (no purple), when he has not picked one himself. */
    val KIT_PALETTES = listOf("ocean", "sunset", "mint", "mono")
    val KIT_STYLES = listOf("modern", "minimal", "playful", "glass")
    fun dealKit(recent: List<String>, seed: Long = System.nanoTime()): Pair<String, String> {
        val all = KIT_PALETTES.flatMap { p -> KIT_STYLES.map { s -> "$p/$s" } }
        val last = recent.takeLast(2)
        val usedP = last.map { it.substringBefore('/') }.toSet(); val usedS = last.map { it.substringAfter('/') }.toSet()
        val pool = all.filter { it.substringBefore('/') !in usedP && it.substringAfter('/') !in usedS }.ifEmpty { all.filter { it !in last } }
        val pick = pool[(((seed % pool.size) + pool.size) % pool.size).toInt()]
        return pick.substringBefore('/') to pick.substringAfter('/')
    }
}

/** One finding. [fix] = a deterministic fix exists; [block] = must be fixed (AI repair) before it is shown as clean / published. */
data class GuardIssue(val id: String, val file: String, val msg: String, val block: Boolean, val fix: Boolean, val security: Boolean)

/** Shared text helpers. */
internal object GuardText {
    fun isHtml(p: String) = p.endsWith(".html") || p.endsWith(".htm")
    fun isCss(p: String) = p.endsWith(".css")
    fun isJs(p: String) = p.endsWith(".js") || p.endsWith(".mjs")
    /** Inline <style> blocks of an HTML file. */
    fun styles(html: String): List<String> = Regex("(?is)<style[^>]*>(.*?)</style>").findAll(html).map { it.groupValues[1] }.toList()
    fun scripts(html: String): List<String> = Regex("(?is)<script(?![^>]*\\bsrc=)[^>]*>(.*?)</script>").findAll(html).map { it.groupValues[1] }.toList()
    fun allCss(files: Map<String, String>): String = files.filterKeys { isCss(it) }.values.joinToString("\n") + "\n" + files.filterKeys { isHtml(it) }.values.flatMap { styles(it) }.joinToString("\n")
    fun allJs(files: Map<String, String>): String = files.filterKeys { isJs(it) }.values.joinToString("\n") + "\n" + files.filterKeys { isHtml(it) }.values.flatMap { scripts(it) }.joinToString("\n")
    /** Visible text of an HTML fragment (no tags, scripts, styles). */
    fun visible(html: String): String = html.replace(Regex("(?is)<(script|style|svg|noscript|template)[^>]*>.*?</\\1>"), " ")
        .replace(Regex("(?s)<!--.*?-->"), " ").replace(Regex("<[^>]+>"), " ").replace(Regex("&[a-z#0-9]+;"), " ").replace(Regex("\\s+"), " ").trim()
    fun words(s: String): Int = s.split(Regex("\\s+")).count { w -> w.any { it.isLetterOrDigit() } }
    val EMOJI = Regex("[\\x{1F000}-\\x{1FAFF}]\\uFE0F?|[\\x{2600}-\\x{27BF}]\\uFE0F?|[\\x{2B50}\\x{2B06}\\x{2B07}\\x{2934}\\x{2935}]\\uFE0F?")
}

object SlopLint {
    private val PURPLE = Regex("(?i)\\b(?:purple|violet|indigo|fuchsia|magenta|#(?:7c3aed|8b5cf6|6d28d9|a855f7|9333ea|6366f1|4f46e5|a78bfa|c084fc|764ba2|667eea|8e2de2|4a00e0))\\b|#(?:7c3aed|8b5cf6|6d28d9|a855f7|9333ea|6366f1|4f46e5|a78bfa|c084fc|764ba2|667eea|8e2de2|4a00e0)")
    private val BLUEISH = Regex("(?i)\\b(?:blue|indigo|cyan|sky|#(?:3b82f6|2563eb|1d4ed8|60a5fa|0ea5e9|06b6d4|667eea|4f46e5|6366f1|00c6ff|0072ff))\\b|#(?:3b82f6|2563eb|1d4ed8|60a5fa|0ea5e9|06b6d4|667eea|4f46e5|6366f1|00c6ff|0072ff)")
    private val TW_GRAD = Regex("\\bfrom-(?:purple|violet|indigo|fuchsia)-\\d{2,3}\\b[^\"']*\\bto-(?:blue|indigo|cyan|sky|purple|violet)-\\d{2,3}\\b|\\bfrom-(?:blue|indigo|cyan|sky)-\\d{2,3}\\b[^\"']*\\bto-(?:purple|violet|indigo|fuchsia)-\\d{2,3}\\b")
    private val MOCKUP = Regex("(?i)class=[\"'][^\"']*\\b(?:browser-?(?:window|frame|mockup|bar)|window-?(?:chrome|dots|bar)|traffic-?lights?|mac-?dots|fake-?(?:browser|window|phone)|device-?frame|phone-?mockup|mockup-?(?:browser|window|phone))\\b")
    private val PROOF_CLASS = Regex("(?i)(?:class|id)=[\"'][^\"']*\\b(?:testimonials?|logo-?wall|logos-?strip|trusted-?by|reviews?-?grid)\\b")
    private val PROOF_TEXT = Regex("(?i)\\btrusted by\\b|★{4,}|\\b\\d[\\d,.]*\\s?[kKmM]?\\+\\s+(?:users|customers|clients|students|downloads|developers|happy|members|companies|teams)\\b|\\b\\d{2,3}(?:\\.\\d)?%\\s+(?:faster|more|better|growth|increase|satisfaction)\\b")
    private val CARD_CLASS = Regex("(?i)\\bclass=[\"']([^\"']*)[\"']")
    private val TAG = Regex("(?is)<(/?)([a-zA-Z][a-zA-Z0-9-]*)([^>]*?)(/?)>")
    private val VOID = setOf("area", "base", "br", "col", "embed", "hr", "img", "input", "link", "meta", "source", "track", "wbr")

    /** True when an element with a "card" class sits inside another "card" element. */
    fun cardInCard(html: String): Boolean {
        val body = html.replace(Regex("(?is)<(script|style|svg)[^>]*>.*?</\\1>"), "")
        val stack = ArrayList<Boolean>()
        for (m in TAG.findAll(body)) {
            val closing = m.groupValues[1] == "/"; val name = m.groupValues[2].lowercase(Locale.ROOT)
            if (name in VOID || m.groupValues[4] == "/") continue
            if (closing) { if (stack.isNotEmpty()) stack.removeAt(stack.size - 1); continue }
            val cls = CARD_CLASS.find(m.groupValues[3])?.groupValues?.get(1)?.lowercase(Locale.ROOT) ?: ""
            val isCard = Regex("(?:^|\\s)(?:[a-z0-9_-]*-)?card(?:s)?(?:$|\\s|--)").containsMatchIn(cls) && !cls.contains("card-body") && !cls.contains("card-title") && !cls.contains("card-text")
            if (isCard && stack.any { it }) return true
            stack.add(isCard)
        }
        return false
    }

    /** Hero text: the element marked hero, else the first <header>/<section> with a heading. */
    fun heroWords(html: String): Int {
        val hero = Regex("(?is)<(section|header|div|main)[^>]*(?:class|id)=[\"'][^\"']*\\bhero\\b[^\"']*[\"'][^>]*>(.*?)</\\1>").find(html)?.groupValues?.get(2)
            ?: Regex("(?is)<(section|header)[^>]*>((?:(?!</\\1>).)*?<h1.*?)</\\1>").find(html)?.groupValues?.get(2) ?: return 0
        return GuardText.words(GuardText.visible(hero))
    }

    fun check(files: Map<String, String>, request: String = "", year: Int = FactLint.currentYear()): List<GuardIssue> {
        val out = ArrayList<GuardIssue>()
        fun add(id: String, file: String, msg: String, block: Boolean, fix: Boolean) { if (out.none { it.id == id && it.file == file }) out.add(GuardIssue(id, file, msg, block, fix, false)) }
        val css = GuardText.allCss(files)
        val reqNums = Regex("\\d[\\d,.]*").findAll(request).map { it.value.trimEnd('.', ',') }.toSet()
        val anyMotion = Regex("(?i)\\btransition\\s*:|\\banimation\\s*:|@keyframes|\\banimate-|\\btransition(?:-all|-transform|-opacity|-colors)?\\b\"").containsMatchIn(css) ||
            files.filterKeys { GuardText.isHtml(it) }.values.any { Regex("\\b(?:animate-[a-z]+|transition(?:-all)?)\\b").containsMatchIn(it) }
        // gradients
        for (g in Regex("(?i)(?:linear|radial|conic)-gradient\\(([^;\\{\\}]*)\\)").findAll(css + "\n" + files.filterKeys { GuardText.isHtml(it) }.values.joinToString("\n")))
            if (PURPLE.containsMatchIn(g.groupValues[1]) && BLUEISH.containsMatchIn(g.groupValues[1].replace(PURPLE, ""))) { add("purple_gradient", "", "purple→blue gradient", true, false); break }
        for ((p, t) in files) {
            if (!GuardText.isHtml(p)) continue
            if (TW_GRAD.containsMatchIn(t)) add("purple_gradient", p, "purple→blue gradient", true, false)
            val vis = GuardText.visible(t)
            if (GuardText.EMOJI.findAll(vis).count() >= 3) add("emoji_icons", p, "emoji icons ki jagah SVG/icon", true, false)
            if (cardInCard(t)) add("card_in_card", p, "card ke andar card", true, false)
            if (MOCKUP.containsMatchIn(t)) add("fake_window", p, "nakli browser/phone frame", true, false)
            val proof = PROOF_TEXT.findAll(vis).map { it.value }.filter { v -> Regex("\\d[\\d,.]*").findAll(v).none { it.value.trimEnd('.', ',') in reqNums } }.toList()
            if (PROOF_CLASS.containsMatchIn(t) || proof.isNotEmpty()) add("fake_proof", p, "banaye hue numbers/reviews", true, false)
            if (Regex("(?i)class=[\"'][^\"']*\\buppercase\\b[^\"']*\\btracking-(?:wide|wider|widest|\\[)").containsMatchIn(t) ||
                Regex("(?i)class=[\"'][^\"']*\\btracking-(?:wider|widest)\\b[^\"']*\\buppercase\\b").containsMatchIn(t)) add("eyebrow_caps", p, "ALL-CAPS spaced labels", false, true)
            if (Regex("\\S \\u00B7 \\S|\\S &middot; \\S|\\S &#183; \\S").containsMatchIn(t.replace(Regex("(?is)<(script|style)[^>]*>.*?</\\1>"), ""))) add("middot_meta", p, "· wali meta lines", false, true)
            val hw = heroWords(t)
            if (hw > 45) add("hero_wordy", p, "hero mein $hw words (max ~40)", true, false)
            if (Regex("\\btransition-all\\b").containsMatchIn(t)) add("transition_all", p, "transition: all", false, true)
            if (Regex("(?i)style=[\"'][^\"']*overflow-x\\s*:\\s*hidden").containsMatchIn(t)) add("overflow_hidden", p, "overflow-x hidden", false, true)
        }
        // CSS-wide
        if (Regex("(?is)[^\\{\\}]*\\{[^\\{\\}]*text-transform\\s*:\\s*uppercase[^\\{\\}]*letter-spacing\\s*:\\s*(?:0?\\.(?:0[8-9]|[1-9])\\d*em|[1-9][\\d.]*px|0?\\.[1-9]\\d*rem)[^\\{\\}]*\\}|[^\\{\\}]*\\{[^\\{\\}]*letter-spacing\\s*:\\s*(?:0?\\.(?:0[8-9]|[1-9])\\d*em|[1-9][\\d.]*px|0?\\.[1-9]\\d*rem)[^\\{\\}]*text-transform\\s*:\\s*uppercase[^\\{\\}]*\\}").containsMatchIn(css))
            add("eyebrow_caps", "", "ALL-CAPS spaced labels", false, true)
        if (Regex("(?i)transition\\s*:\\s*all\\b").containsMatchIn(css)) add("transition_all", "", "transition: all", false, true)
        if (Regex("(?is)@keyframes[^\\{]*\\{(?:[^\\{\\}]*\\{[^\\{\\}]*\\b(?:width|height|top|left|right|bottom|margin(?:-[a-z]+)?)\\s*:[^\\{\\}]*\\})+").containsMatchIn(css) ||
            Regex("(?i)transition(?:-property)?\\s*:[^;\\{\\}]*\\b(?:width|height|top|left|margin)\\b").containsMatchIn(css)) add("layout_anim", "", "width/height/top/left animate ho rahe", true, false)
        if (Regex("(?i)overflow-x\\s*:\\s*hidden").containsMatchIn(css)) add("overflow_hidden", "", "overflow-x hidden", false, true)
        if (Regex("(?i)(?<![-\\w])(?:min-|max-)?width\\s*:\\s*100vw").containsMatchIn(css)) add("width_100vw", "", "width: 100vw", false, true)
        // v1.60: layout grid (orphan card / uneven columns / narrowed cells), invented prices/offers, stale © year
        for (f in LayoutLint.findings(files)) when (f.kind) {
            "orphan", "orphan_tw" -> add("grid_orphan", "", "ek card akela neeche (grid)", true, true)
            else -> add("grid_uneven", "", "grid ke columns barabar nahi", true, true)
        }
        for ((p, t) in files) {
            if (!GuardText.isHtml(p)) continue
            if (request.isNotBlank()) FactLint.invented(t, request).takeIf { it.isNotEmpty() }?.let { add("invented_offer", p, "banaya hua price/offer: " + it.take(2).joinToString(", "), true, true) }
            if (FactLint.staleYear(t, year)) add("stale_year", p, "purana © saal", false, true)
        }
        val interactive = files.filterKeys { GuardText.isHtml(it) }.values.any { Regex("(?i)<(?:a|button|input|select|textarea)\\b").containsMatchIn(it) }
        val focusOk = css.contains(":focus-visible") || files.values.any { it.contains("focus-visible:") }
        if (interactive && !focusOk) add("no_focus", "", "focus-visible outline nahi", false, true)
        if (anyMotion && files.values.none { it.contains("prefers-reduced-motion") }) add("no_reduced_motion", "", "reduced-motion fallback nahi", false, true)
        val tokens = Regex("--[a-zA-Z0-9-]+\\s*:").containsMatchIn(css) || files.values.any { it.contains("tailwind.config") }
        val raw = Regex("(?i)#[0-9a-f]{3,8}\\b|rgba?\\(").findAll(css.replace(Regex("--[a-zA-Z0-9-]+\\s*:[^;\\}]*"), "")).count()
        if (!tokens && raw >= 4) add("no_tokens", "", "colours tokens (CSS variables) se nahi", true, false)
        else if (tokens && raw >= 12) add("raw_colours", "", "$raw seedhe colours (tokens use karo)", false, false)
        val capped = Regex("(?i)max-width\\s*:").containsMatchIn(css) || files.filterKeys { GuardText.isHtml(it) }.values.any { Regex("\\b(?:max-w-[a-z0-9\\[]+|container)\\b").containsMatchIn(it) }
        if (!capped && files.filterKeys { GuardText.isHtml(it) }.values.any { GuardText.words(GuardText.visible(it)) > 20 })
            add("no_container", "", "content container ki max-width nahi", false, files.values.any { Regex("(?i)<main\\b").containsMatchIn(it) })
        return out
    }

    // ------------------------------------------------------------------ deterministic fixes (idempotent)
    const val FOCUS_CSS = "\n/* edith: focus */\n:where(a, button, input, select, textarea, summary, [tabindex]):focus-visible { outline: 3px solid var(--accent, currentColor); outline-offset: 3px; }\n"
    const val MOTION_CSS = "\n/* edith: reduced motion */\n@media (prefers-reduced-motion: reduce) { *, *::before, *::after { animation-duration: .01ms !important; animation-iteration-count: 1 !important; transition-duration: .01ms !important; scroll-behavior: auto !important; } }\n"
    const val CONTAINER_CSS = "\n/* edith: container */\nmain { max-width: var(--max, 1120px); margin-inline: auto; padding-inline: clamp(16px, 4vw, 32px); }\n"

    fun fixCss(css: String): String {
        var c = css
        c = Regex("(?i)transition\\s*:\\s*all\\s*([^;\\{\\}]*)").replace(c) { m ->
            val rest = m.groupValues[1].trim().ifBlank { ".2s ease" }
            "transition: " + listOf("opacity", "transform", "color", "background-color", "border-color", "box-shadow").joinToString(", ") { "$it $rest" }
        }
        c = Regex("(?i)overflow-x\\s*:\\s*hidden").replace(c, "overflow-x: clip")
        c = Regex("(?i)((?<![-\\w])(?:min-|max-)?width\\s*:\\s*)100vw").replace(c, "$1100%")
        // tracked caps: keep the label, drop the shouting
        c = Regex("(?is)(\\{[^\\{\\}]*?)text-transform\\s*:\\s*uppercase\\s*;?([^\\{\\}]*letter-spacing\\s*:[^;\\{\\}]*;?[^\\{\\}]*\\})").replace(c) { m -> m.groupValues[1] + m.groupValues[2] }
        c = Regex("(?is)(\\{[^\\{\\}]*?letter-spacing\\s*:[^;\\{\\}]*;?[^\\{\\}]*?)text-transform\\s*:\\s*uppercase\\s*;?").replace(c) { m -> m.groupValues[1] }
        return c
    }
    fun fixHtmlText(html: String): String {
        var h = html
        h = Regex("\\btransition-all\\b").replace(h, "transition")
        h = Regex("(?i)(class=[\"'][^\"']*)\\buppercase\\b([^\"']*\\btracking-(?:wide|wider|widest)\\b)").replace(h) { it.groupValues[1] + it.groupValues[2] }
        h = Regex("(?i)(class=[\"'][^\"']*\\btracking-(?:wide|wider|widest)\\b[^\"']*)\\buppercase\\b").replace(h) { it.groupValues[1] }
        h = Regex("(?i)(style=[\"'][^\"']*overflow-x\\s*:\\s*)hidden").replace(h, "$1clip")
        // middle-dot meta strings → commas, outside <script>/<style>
        val parts = Regex("(?is)(<(script|style)[^>]*>.*?</\\2>)").split(h)
        val keep = Regex("(?is)(<(script|style)[^>]*>.*?</\\2>)").findAll(h).map { it.value }.toList()
        val sb = StringBuilder()
        for ((i, part) in parts.withIndex()) {
            sb.append(part.replace(Regex("(\\S) (?:\\u00B7|&middot;|&#183;) (\\S)"), "$1, $2"))
            if (i < keep.size) sb.append(keep[i])
        }
        return sb.toString()
    }

    /** Applies every deterministic design fix; returns new files + short notes. */
    fun fix(files: Map<String, String>, facts: String = "", year: Int = FactLint.currentYear()): Pair<Map<String, String>, List<String>> {
        val issues = check(files, facts, year)
        if (issues.none { it.fix }) return files to emptyList()
        val ids0 = issues.map { it.id }.toSet()
        val out = LinkedHashMap(files); val notes = ArrayList<String>()
        for ((p, t) in files) {
            val n = when { GuardText.isCss(p) -> fixCss(t); GuardText.isHtml(p) -> fixHtmlText(t)
                .let { h -> if ("stale_year" in ids0) FactLint.fixYear(h, year) else h }
                .let { h -> if ("invented_offer" in ids0 && facts.isNotBlank()) FactLint.stripInvented(h, facts) else h }.let { h -> Regex("(?is)(<style[^>]*>)(.*?)(</style>)").replace(h) { m -> m.groupValues[1] + fixCss(m.groupValues[2]) + m.groupValues[3] } }; else -> t }
            if (n != t) out[p] = n
        }
        val ids = issues.map { it.id }.toSet()
        var add = ""
        if ("no_focus" in ids) add += FOCUS_CSS
        if ("no_reduced_motion" in ids) add += MOTION_CSS
        if ("no_container" in ids && issues.first { it.id == "no_container" }.fix) add += CONTAINER_CSS
        if (add.isNotEmpty()) appendCss(out, add)
        if ("grid_orphan" in ids || "grid_uneven" in ids) out.putAll(LayoutLint.fix(out).first)
        issues.filter { it.fix }.map { it.msg }.distinct().let { notes.addAll(it) }
        return out to notes
    }

    /** Appends CSS to the stylesheet index.html links (style.css), else into a <style> in index.html's head. */
    fun appendCss(files: MutableMap<String, String>, add: String) {
        val idx = files["index.html"] ?: files.entries.firstOrNull { GuardText.isHtml(it.key) }?.value
        val linked = idx?.let { h -> Regex("(?i)<link[^>]+href=[\"']([^\"':]+\\.css)[\"']").findAll(h).map { it.groupValues[1].removePrefix("./") }.firstOrNull { files.containsKey(it) } }
        val target = linked ?: files.keys.firstOrNull { GuardText.isCss(it) }
        if (target != null) { files[target] = files.getValue(target).trimEnd() + "\n" + add; return }
        val key = if (files.containsKey("index.html")) "index.html" else files.keys.firstOrNull { GuardText.isHtml(it) } ?: return
        val h = files.getValue(key)
        files[key] = if (Regex("(?i)</head>").containsMatchIn(h)) h.replaceFirst(Regex("(?i)</head>"), "<style>$add</style>\n</head>") else "<style>$add</style>\n$h"
    }
}

object HackCheck {
    val SECRET = listOf(
        Regex("AIza[0-9A-Za-z_\\-]{30,45}"), Regex("\\bsk-(?:proj-)?[A-Za-z0-9_\\-]{20,}"), Regex("\\bgsk_[A-Za-z0-9]{20,}"), Regex("\\bghp_[A-Za-z0-9]{30,}"),
        Regex("\\bgithub_pat_[A-Za-z0-9_]{20,}"), Regex("\\bxox[baprs]-[A-Za-z0-9-]{10,}"), Regex("\\bAKIA[0-9A-Z]{16}\\b"), Regex("\\bhf_[A-Za-z0-9]{30,}"),
        Regex("-----BEGIN [A-Z ]*PRIVATE KEY-----[\\s\\S]*?-----END [A-Z ]*PRIVATE KEY-----"))
    private val SECRET_ASSIGN = Regex("(?i)\\b(api[_-]?key|apikey|secret|client[_-]?secret|access[_-]?token|auth[_-]?token|token|password|passwd|pwd)\\b[\"']?\\s*[:=]\\s*([\"'`])([^\"'`\\s]{6,})\\2")
    private val PLACEHOLDER = Regex("(?i)^(?:your|enter|xxx|<|\\{\\{|\\$\\{|insert|paste|demo|example|placeholder|changeme|\\*+$)")
    private val EVAL = Regex("\\beval\\s*\\(|\\bnew\\s+Function\\s*\\(|\\bset(?:Timeout|Interval)\\s*\\(\\s*[\"'`]")
    private val SINK = Regex("(?:\\.(?:inner|outer)HTML\\s*\\+?=|\\.insertAdjacentHTML\\s*\\(\\s*[\"'][a-z]+[\"']\\s*,|document\\.write(?:ln)?\\s*\\()\\s*([\\s\\S]{0,600}?)(?:;\\s*$|;\\s*\\n|\\)\\s*;|\\n\\s*\\n)", RegexOption.MULTILINE)
    private val SAFE_EXPR = Regex("(?i)^\\s*(?:esc|escape|escapehtml|sanitize|sanitise|encode|purify|dompurify\\.sanitize|number|parseint|parsefloat|math\\.|string\\(\\s*\\d)|\\.(?:length|tofixed\\(\\d?\\)|tolocalestring\\([^)]*\\))\\s*$|^\\s*[a-z_]*(?:index|idx|count|total|price|qty|score|level|percent|pct|num|n|i|j|k|id)\\s*$|^\\s*\\d+\\s*$|^\\s*[a-z_.]*(?:icon|svg)\\s*$")
    private val LS_SECRET = Regex("(?i)localStorage\\.setItem\\(\\s*[\"'`][^\"'`]*(?:password|passwd|pwd|token|secret|otp|cvv|card[_-]?number|\\bpin\\b)[^\"'`]*[\"'`]")
    private val JS_PASSWORD_CHECK = Regex("(?i)(?:password|pass|pwd|pin)[a-z_]*(?:\\.value)?\\s*={2,3}\\s*[\"'`][^\"'`]{3,}[\"'`]|[\"'`][^\"'`]{3,}[\"'`]\\s*={2,3}\\s*[a-z_.]*(?:password|pass|pwd|pin)")
    private val BLANK = Regex("(?i)<a\\b[^>]*\\btarget\\s*=\\s*[\"']?_blank[\"']?[^>]*>")
    private val INLINE_HANDLER = Regex("(?i)<[a-z][^>]*\\son[a-z]+\\s*=\\s*[\"']")
    private val HTTP_RES = Regex("(?i)((?:src|href|action|poster|data)\\s*=\\s*[\"']|url\\(\\s*[\"']?|fetch\\(\\s*[\"'`]|@import\\s+[\"'])http://(?!localhost|127\\.0\\.0\\.1|10\\.|192\\.168\\.)")

    /** Interpolated parts of an HTML-sink expression that are not escaped. */
    fun unsafeSink(expr: String): Boolean {
        val e = expr.trim()
        if (e.isEmpty()) return false
        val dyn = ArrayList<String>()
        Regex("\\$\\{([^\\}]*)\\}").findAll(e).forEach { dyn.add(it.groupValues[1]) }
        val noTpl = e.replace(Regex("`[^`]*`"), "\"\"").replace(Regex("\"(?:[^\"\\\\]|\\\\.)*\""), "\"\"").replace(Regex("'(?:[^'\\\\]|\\\\.)*'"), "\"\"")
        for (part in noTpl.split('+')) { val p = part.trim().trimEnd(')', ';').trim(); if (p.isNotEmpty() && p != "\"\"" && !p.startsWith("\"")) dyn.add(p) }
        if (e.startsWith("`") && dyn.isEmpty()) return false
        return dyn.any { d -> val x = d.trim(); x.isNotEmpty() && !SAFE_EXPR.containsMatchIn(x) && !Regex("^\\s*(?:\"\"|''|``)\\s*$").matches(x) }
    }

    fun check(files: Map<String, String>, ownKey: String = ""): List<GuardIssue> {
        val out = ArrayList<GuardIssue>()
        fun add(id: String, file: String, msg: String, block: Boolean, fix: Boolean) { if (out.none { it.id == id && it.file == file }) out.add(GuardIssue(id, file, msg, block, fix, true)) }
        for ((p, t) in files) {
            if (SECRET.any { it.containsMatchIn(t) } || (ownKey.length >= 16 && t.contains(ownKey)) ||
                SECRET_ASSIGN.findAll(t).any { m -> !PLACEHOLDER.containsMatchIn(m.groupValues[3]) && !(GuardText.isHtml(p) && Regex("(?i)type\\s*=").containsMatchIn(t.substring(maxOf(0, m.range.first - 20), m.range.first))) })
                add("secret", p, "code mein key/password", true, true)
            val js = when { GuardText.isJs(p) -> t; GuardText.isHtml(p) -> GuardText.scripts(t).joinToString("\n"); else -> "" }
            if (js.isNotEmpty()) {
                if (EVAL.containsMatchIn(js)) add("eval", p, "eval/new Function", true, false)
                if (SINK.findAll(js).any { unsafeSink(it.groupValues[1]) }) add("html_sink", p, "user data seedha innerHTML mein (XSS)", true, false)
                if (LS_SECRET.containsMatchIn(js)) add("ls_secret", p, "password/token localStorage mein", true, false)
                if (JS_PASSWORD_CHECK.containsMatchIn(js)) add("js_password", p, "password JavaScript mein check (koi bhi padh sakta)", true, false)
            }
            if (GuardText.isHtml(p) || GuardText.isCss(p) || GuardText.isJs(p)) if (HTTP_RES.containsMatchIn(t)) add("http", p, "http:// (bina https) resource", false, true)
            if (GuardText.isHtml(p)) {
                if (!Regex("(?i)<meta[^>]+http-equiv\\s*=\\s*[\"']Content-Security-Policy").containsMatchIn(t)) add("no_csp", p, "Content-Security-Policy nahi", false, true)
                else if (cspGaps(files, t).isNotEmpty()) add("csp_breaks", p, "CSP site ka kuch hissa band kar rahi thi", false, true)
                if (BLANK.findAll(t).any { a -> !Regex("(?i)rel\\s*=\\s*[\"'][^\"']*noopener").containsMatchIn(a.value) }) add("blank_noopener", p, "target=_blank bina noopener", false, true)
                if (INLINE_HANDLER.containsMatchIn(t)) add("inline_handler", p, "inline onclick= handlers", false, false)
                if (Regex("(?i)href\\s*=\\s*[\"']\\s*javascript:").containsMatchIn(t)) add("js_url", p, "javascript: links", false, false)
            }
            val name = p.substringAfterLast('/').lowercase(Locale.ROOT)
            if (Regex("^(?:admin|debug|test|tests|backup|old|dev|phpinfo|setup|config)[\\w-]*\\.(?:html?|js|json|txt|md)$").containsMatchIn(name) || name.startsWith(".env"))
                add("exposed_page", p, "admin/debug/test file public ho jayegi", true, !name.startsWith("admin"))
        }
        return out
    }

    private val CSP_META = Regex("(?i)<meta[^>]+http-equiv\\s*=\\s*[\"']Content-Security-Policy[\"'][^>]*>")
    fun cspOf(html: String): Map<String, List<String>>? {
        val m = CSP_META.find(html)?.value ?: return null
        val content = Regex("(?i)content\\s*=\\s*\"([^\"]*)\"|content\\s*=\\s*'([^']*)'").find(m)?.let { it.groupValues[1].ifEmpty { it.groupValues[2] } } ?: return emptyMap()
        return content.split(';').map { it.trim() }.filter { it.isNotEmpty() }.associate { d -> val p = d.split(Regex("\\s+")); p[0].lowercase(Locale.ROOT) to p.drop(1) }
    }
    /** What a page's own CSP would block that the site (plus EDITH's inline PWA / preview scripts) really needs. */
    fun cspGaps(files: Map<String, String>, html: String): List<String> {
        val csp = cspOf(html) ?: return emptyList()
        fun eff(d: String) = csp[d] ?: csp["default-src"] ?: listOf("*")
        fun allows(d: String, origin: String) = eff(d).any { it == "*" || it == "https:" || it.equals(origin, true) || it.trimEnd('/').equals(origin, true) || (it.startsWith("https://*.") && origin.endsWith(it.removePrefix("https://*"))) }
        val gaps = ArrayList<String>()
        if ("'unsafe-inline'" !in eff("script-src")) gaps.add("script-src 'unsafe-inline'")
        if ("'unsafe-inline'" !in eff("style-src")) gaps.add("style-src 'unsafe-inline'")
        if ("'self'" !in eff("img-src") && eff("img-src").none { it == "*" }) gaps.add("img-src 'self'")
        Regex("(?i)<script[^>]+src\\s*=\\s*[\"'](https://[^/\"']+)").findAll(html).forEach { if (!allows("script-src", it.groupValues[1])) gaps.add("script " + it.groupValues[1]) }
        Regex("(?i)<link[^>]+href\\s*=\\s*[\"'](https://[^/\"']+)[^>]*rel\\s*=\\s*[\"']stylesheet|<link[^>]+rel\\s*=\\s*[\"']stylesheet[\"'][^>]*href\\s*=\\s*[\"'](https://[^/\"']+)").findAll(html).forEach { m ->
            val o = m.groupValues[1].ifEmpty { m.groupValues[2] }; if (!allows("style-src", o)) gaps.add("style $o") }
        if (html.contains("fonts.googleapis.com") && !allows("font-src", "https://fonts.gstatic.com")) gaps.add("font gstatic")
        val js = GuardText.allJs(files)
        Regex("(?i)fetch\\(\\s*[\"'`](https://[^/\"'`]+)").findAll(js).forEach { if (!allows("connect-src", it.groupValues[1])) gaps.add("connect " + it.groupValues[1]) }
        return gaps
    }

    /** Builds a CSP that allows exactly the origins the files use. */
    fun csp(files: Map<String, String>): String {
        val all = files.values.joinToString("\n")
        fun origins(re: Regex) = re.findAll(all).map { it.groupValues[1].lowercase(Locale.ROOT) }.filter { it.startsWith("https://") }.toSortedSet()
        val scripts = origins(Regex("(?i)<script[^>]+src\\s*=\\s*[\"'](https://[^/\"']+)"))
        val styles = origins(Regex("(?i)<link[^>]+href\\s*=\\s*[\"'](https://[^/\"']+)[^>]*>")) + origins(Regex("(?i)@import\\s+(?:url\\()?[\"']?(https://[^/\"')]+)"))
        val fonts = TreeSetOf(styles.filter { it.contains("fonts.googleapis.com") }.map { "https://fonts.gstatic.com" }) + origins(Regex("(?i)@font-face[^\\}]*url\\(\\s*[\"']?(https://[^/\"')]+)"))
        val s = listOf("'self'", "'unsafe-inline'") + scripts
        return listOf("default-src 'self'", "script-src " + s.joinToString(" "), "style-src " + (listOf("'self'", "'unsafe-inline'") + styles).joinToString(" "),
            "font-src " + (listOf("'self'", "data:") + fonts).joinToString(" "), "img-src 'self' data: blob: https:", "media-src 'self' data: blob: https:",
            "connect-src 'self' https:", "frame-src https:", "object-src 'none'", "base-uri 'self'", "form-action 'self' https:").joinToString("; ")
    }
    private fun TreeSetOf(l: List<String>) = l.toSortedSet()

    fun redactSecrets(t: String, ownKey: String = ""): String {
        var x = t
        if (ownKey.length >= 16) x = x.replace(ownKey, "")
        for (re in SECRET) x = re.replace(x, "")
        x = SECRET_ASSIGN.replace(x) { m -> if (PLACEHOLDER.containsMatchIn(m.groupValues[3])) m.value else m.value.replace(m.groupValues[2] + m.groupValues[3] + m.groupValues[2], m.groupValues[2] + m.groupValues[2]) }
        return x
    }

    /** Deterministic security fixes; returns new files + short notes. */
    fun fix(files: Map<String, String>, ownKey: String = ""): Pair<Map<String, String>, List<String>> {
        val issues = check(files, ownKey)
        if (issues.none { it.fix }) return files to emptyList()
        val out = LinkedHashMap(files); val notes = LinkedHashSet<String>()
        for (i in issues.filter { it.fix }) {
            val t = out[i.file] ?: continue
            when (i.id) {
                "secret" -> { out[i.file] = redactSecrets(t, ownKey); notes.add("code se key/password hataya") }
                "http" -> { out[i.file] = HTTP_RES.replace(t) { it.groupValues[1] + "https://" }; notes.add("http → https") }
                "blank_noopener" -> { out[i.file] = BLANK.replace(t) { m -> val a = m.value
                    if (Regex("(?i)rel\\s*=\\s*[\"'][^\"']*noopener").containsMatchIn(a)) a
                    else if (Regex("(?i)\\brel\\s*=\\s*[\"']").containsMatchIn(a)) a.replaceFirst(Regex("(?i)\\brel\\s*=\\s*([\"'])"), "rel=$1noopener noreferrer ")
                    else a.replaceFirst(Regex("(?i)\\btarget\\s*="), "rel=\"noopener noreferrer\" target=") }; notes.add("_blank links pe noopener") }
                "exposed_page" -> { out.remove(i.file); notes.add("${i.file} hata di (public nahi honi chahiye)") }
            }
        }
        // CSP last (it reads the final origins): a page's own CSP that would break the site is replaced by ours
        for (i in check(out, ownKey).filter { it.id == "csp_breaks" }) {
            val t = out[i.file] ?: continue
            out[i.file] = CSP_META.replace(t) { "<meta http-equiv=\"Content-Security-Policy\" content=\"${csp(out)}\">" }
            notes.add("CSP theek ki (site ka kuch hissa band ho raha tha)")
        }
        for (i in check(out, ownKey).filter { it.id == "no_csp" }) {
            val t = out[i.file] ?: continue
            val meta = "<meta http-equiv=\"Content-Security-Policy\" content=\"${csp(out)}\">"
            out[i.file] = when {
                Regex("(?i)<meta[^>]+charset[^>]*>").containsMatchIn(t) -> t.replaceFirst(Regex("(?i)(<meta[^>]+charset[^>]*>)"), "$1\n$meta")
                Regex("(?i)<head[^>]*>").containsMatchIn(t) -> t.replaceFirst(Regex("(?i)(<head[^>]*>)"), "$1\n$meta")
                else -> "$meta\n$t"
            }
            notes.add("CSP lagaya")
        }
        return out to notes.toList()
    }
}

/** Both checks together + the one-repair loop (the AI call is injected, so it is unit-tested). */
object EdithGuard {
    /** v1.65.1: [bugs] = checks that crashed inside the app and were skipped ("JARVIS ke andar bug: …"); the site is still saved. */
    data class Report(val design: List<GuardIssue>, val security: List<GuardIssue>, val fixed: List<String>, val repaired: Boolean, val bugs: List<String> = emptyList()) {
        val designOk get() = design.none { it.block }
        val securityOk get() = security.none { it.block }
        val ok get() = designOk && securityOk
        /** The one tiny line under EDITH's reply. */
        fun line(): String = (if (designOk) "Design check ✓" else "Design check: " + design.filter { it.block }.joinToString(", ") { it.msg }) + " · " +
            (if (securityOk) "Hacker check ✓" else "Hacker check: " + security.filter { it.block }.joinToString(", ") { it.msg }) +
            (if (bugs.isEmpty()) "" else "\n" + bugLine(bugs))
    }

    /** v1.65.1: a crash inside a check is the app's bug, never "net check karo". */
    fun bugLine(bugs: List<String>): String = "Friday ke andar bug: " + bugs.joinToString("; ") + " (ye check chhod diya, website save ho gayi)"
    fun reason(t: Throwable): String = (t.javaClass.simpleName + ": " + (t.message ?: "").lineSequence().firstOrNull().orEmpty()).take(120)

    /** Runs one check/fix step; on any Throwable records the bug and returns [fallback]. */
    /** Test hook: throws inside a named step to prove a crashing check is skipped (never set in the app). */
    @Volatile internal var crashHook: ((String) -> Unit)? = null
    internal inline fun <T> safe(step: String, bugs: MutableList<String>, fallback: T, block: () -> T): T =
        try { crashHook?.invoke(step); block() } catch (t: Throwable) { if (t is InterruptedException) throw t; bugs.add("$step — " + reason(t)); fallback }

    fun review(files: Map<String, String>, request: String = "", ownKey: String = "", year: Int = FactLint.currentYear(), bugs: MutableList<String> = ArrayList()): Report {
        val d = safe("design check", bugs, emptyList()) { SlopLint.check(files, request, year) }
        val h = safe("hacker check", bugs, emptyList()) { HackCheck.check(files, ownKey) }
        return Report(d, h, emptyList(), false, bugs.distinct())
    }

    /** Deterministic pass only (no AI). A step that crashes is skipped (recorded in [bugs]); the files go on unchanged by it. */
    fun autoFix(files: Map<String, String>, ownKey: String = "", facts: String = "", year: Int = FactLint.currentYear(), bugs: MutableList<String> = ArrayList()): Pair<Map<String, String>, List<String>> {
        val (a, n1) = safe("design fix", bugs, files to emptyList<String>()) { SlopLint.fix(files, facts, year) }
        val (b, n2) = safe("hacker fix", bugs, a to emptyList<String>()) { HackCheck.fix(a, ownKey) }
        return b to (n1 + n2)
    }

    fun repairInstruction(issues: List<GuardIssue>): String = buildString {
        append("Friday DESIGN + HACKER CHECK found these problems. Fix ONLY these, keep the design, content and features otherwise the same:\n")
        for (i in issues) append("- ").append(if (i.file.isNotEmpty()) i.file + ": " else "").append(EXPLAIN[i.id] ?: i.msg).append('\n')
    }

    private val EXPLAIN = mapOf(
        "purple_gradient" to "remove the purple-to-blue gradient; use the solid --accent token instead",
        "emoji_icons" to "emoji are used as icons; replace them with small inline SVG icons or remove them",
        "card_in_card" to "a card sits inside another card; flatten it (inner items become plain rows/blocks)",
        "fake_window" to "remove the fake browser/phone/window frame; show the content plainly",
        "fake_proof" to "remove invented numbers, user counts, star ratings, testimonials and logo walls (only facts Nishant gave stay)",
        "hero_wordy" to "the hero has too many words: one headline + one short sentence + one main button",
        "layout_anim" to "do not animate width/height/top/left/margin; animate transform/opacity instead",
        "no_tokens" to "declare colours as CSS variables in :root and use var(--…) everywhere",
        "eval" to "remove eval / new Function / string timers; write normal functions",
        "html_sink" to "user or fetched data goes into innerHTML/insertAdjacentHTML/document.write: build those elements with createElement + textContent (or escape every value with an esc() helper that replaces & < > \" ')",
        "ls_secret" to "do not store passwords/tokens/PINs in localStorage",
        "js_password" to "remove the password check in JavaScript (anyone can read it); remove the fake login or make it a plain local profile",
        "exposed_page" to "remove admin/debug/test pages from the site",
        "secret" to "remove every API key/password/token from the code",
        "inline_handler" to "move inline on…= handlers into app.js with addEventListener",
        "raw_colours" to "use the :root colour tokens instead of raw hex values",
        "grid_orphan" to "one card sits alone on its own row: put the sections in one equal-width grid (repeat(auto-fit, minmax(min(100%, 18rem), 1fr))) or make the last item span the full row (grid-column: 1 / -1)",
        "grid_uneven" to "grid columns/cards have different widths or offsets: use equal columns (minmax(0, 1fr)) and remove per-card max-width/auto margins inside the grid",
        "invented_offer" to "remove every price, offer, discount, free trial, date or deadline that Nishant did not write; keep only his own facts")

    /**
     * Full pass for a fresh build/edit: deterministic fixes → if something still blocks, ONE repair through [caller]
     * (stage "guard", reply in EDITH's normal file/patch format, applied with [apply]) → deterministic again.
     * Never throws: any repair failure keeps the deterministic result and the report says what is left.
     */
    fun pass(files: Map<String, String>, request: String, ownKey: String = "", facts: String = request, year: Int = FactLint.currentYear(),
             repair: ((List<GuardIssue>, Map<String, String>) -> Map<String, String>?)? = null): Pair<Map<String, String>, Report> {
        val bugs = ArrayList<String>()   // v1.65.1: a crashing check is skipped, never kills the build
        var (f, notes) = autoFix(files, ownKey, facts, year, bugs)
        var r = review(f, facts, ownKey, year, bugs)
        var repaired = false
        val blocking = (r.design + r.security).filter { it.block }
        if (blocking.isNotEmpty() && repair != null) {
            val soft = (r.design + r.security).filter { !it.block && !it.fix && it.id in setOf("inline_handler", "raw_colours") }
            val next = try { repair(blocking + soft, f) } catch (_: Exception) { null }
            if (next != null && next != f) {
                val b2 = ArrayList<String>()
                val (f2, n2) = autoFix(next, ownKey, facts, year, b2)
                val r2 = review(f2, facts, ownKey, year, b2)
                if ((r2.design + r2.security).count { it.block } < blocking.size) { f = f2; r = r2; notes = notes + n2; repaired = true; bugs.addAll(b2) }
            }
        }
        return f to r.copy(fixed = notes.distinct(), repaired = repaired, bugs = bugs.distinct())
    }

    /** One Hinglish line for what could not be fixed before publishing (null = all clear). */
    fun blockedLine(r: Report): String? {
        val left = (r.design + r.security).filter { it.block && it.security }
        if (left.isEmpty()) return null
        return "Publish roka: " + left.joinToString(", ") { it.msg } + " — ye hacker ke kaam aa sakta hai, isliye pehle theek karna padega."
    }
}
