package com.nishant.jarvis

/** v1.13: "EDITH ..." / build requests ("mujhe ek website chahiye", "todo app bana do") → EDITH. Pure, unit-tested. */
object EdithParser {
    private val EDITH_TOKENS = setOf("edith", "edeeth", "idith", "eedith", "editha", "aidith", "edithe", "edeth", "eadith", "एडिथ")
    fun isEdithToken(w: String) = w in EDITH_TOKENS || IshaAlias.isIshaToken(w)   // v1.65.1: JARVIS

    private const val THING = "(?:website|web site|webside|websit|web page|webpage|web app|webapp|site|landing page|portfolio|portfolio website|blog|link in bio|linkinbio|link-in-bio|" +
        "app|application|android app|mobile app|todo app|to do app|calculator app|quiz app|game|html page|page|ui|frontend|dashboard|form|tool)"
    private const val BUILD = "(?:bana|banao|bana do|banado|bana de|banade|bna|bna do|bnado|bna de|banana hai|banani hai|bana dena|bana kar do|banakar do|bana ke do|bnake do|" +
        "chahiye|chaiye|chiye|chahie|create karo|create kar do|code karo|code kar do|code karke do|code karke de|likh do|develop karo|develop kar do|ready karo|taiyar karo)"
    private val REQUEST = Regex("^(?:(?:mujhe|muje|mere liye|mera|meri|mere|hame|humein|ek|a|an|is|aisi|aisa|ye|yeh|apni|apna|naya|nayi|new|koi)\\s+)*.{0,80}?\\b$THING\\b.{0,120}?\\b$BUILD\\b.*$")
    private val ENGLISH = Regex("^(?:please\\s+)?(?:make|build|create|code|develop|design)\\s+(?:me\\s+)?(?:a|an|my|the)?\\s*.{0,80}?\\b$THING\\b.*$")
    private val NOT_BUILD = Regex("\\b(?:kholo|open|band karo|close|chalao|chala do|install karo|update karo|uninstall|delete karo|search|dhundo|image|photo|3d|video|shorts|reel|thumbnail|alarm|timer|reminder|message|msg|call)\\b")
    private val OPEN = Regex("^(?:edith|coder|code editor|ai coder|website builder|app builder)\\s*(?:kholo|open karo|open|mode|screen|dikhao|ko bulao|bulao)$|^(?:mere |my )?(?:projects|edith projects|websites)\\s*(?:dikhao|kholo|open karo)$")

    /** On the normalised (not cleaned) text. Returns Cmd.Persona("edith", rest) for "EDITH ...", Cmd.Edith for build asks. */
    fun parse(norm: String): Cmd? {
        val t = norm.trim()
        if (t.isEmpty()) return null
        val words = t.split(" ")
        val lead = setOf("hey", "hi", "hello", "ok", "okay", "oye", "arey", "are")
        var i = 0
        while (i < words.size && words[i] in lead) i++
        if (i < words.size && isEdithToken(words[i])) {
            val rest = words.drop(i + 1).joinToString(" ").trim()
            if (Regex("^(?:wali|wala|ki|jaisi)\\b.*").matches(rest)) return null
            val r2 = rest.replace(Regex("^(?:ko\\s+)?(?:bulao|bula do|bulado|aao|aa jao|ao|here|mode|mode on|on|please|ji|sun|suno|tum ho|kahan ho|activate)\\s*"), "").trim()
            if (Regex("^(?:kholo|khol do|open|open karo|screen|dikhao|projects?(?: dikhao)?)$").matches(r2)) return Cmd.Edith(null)
            // v1.71: "Karen …" is just Karen being addressed — only a clear creation ask goes to the builder ("Karen WhatsApp app kholo" does not)
            return if (r2.isBlank()) Cmd.Persona(Persona.EDITH, null) else if (isBuildRequest(r2)) Cmd.Edith(r2) else null
        }
        if (Regex("^(?:switch to|talk to|call|baat karao|connect to)\\s+(?:edith|edeeth)$").matches(t)) return Cmd.Persona(Persona.EDITH, null)
        if (OPEN.matches(t)) return Cmd.Edith(null)
        if (isBuildRequest(t)) return Cmd.Edith(t)
        return null
    }

    fun isBuildRequest(t: String): Boolean {
        if (BuildIntent.blocksBuilder(t)) return false   // v1.71: "app"/"website" without a clear creation verb never builds (AMBIGUOUS asks Haan/Nahi first)
        if (NOT_BUILD.containsMatchIn(t) && !Regex("\\b(website|web app|webapp|landing page|portfolio)\\b").containsMatchIn(t)) return false
        if (Regex("^(?:whatsapp|youtube|instagram|chrome|settings|camera|gallery)\\b").containsMatchIn(t)) return false
        return REQUEST.matches(t) || ENGLISH.matches(t)
    }
}
