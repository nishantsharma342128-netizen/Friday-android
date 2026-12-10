package com.nishant.jarvis

import java.util.Locale

/**
 * v1.71 (his "jab bhi 'app' ya 'website' bolta hoon, Karen builder chalu kar deti hai"): ONE decision for "does he want a NEW
 * app / website built?". Only a clear creation verb with app/website as its object is CREATE ("ek website banao", "mere liye app
 * bana do", "build me a website"). Opening, launching, searching and questions ("WhatsApp app kholo", "YouTube website pe ja",
 * "is app ka update batao", "website ka naam kya hai") are NOT_CREATE and go to their own commands. A need without a verb
 * ("mujhe ek website chahiye", "app banana hai", "website bana sakti ho?") is AMBIGUOUS → Karen asks
 * "Aap naya app/website banwana chahte ho? Haan/Nahi" first ([handleVoice]).
 * Used by EdithParser (incl. "Karen …" addressed text), PersonaRouter (keyword hand-off to the builder), HfRouter (builder tools)
 * and HandsFree.run (an AI-chosen builder tool). Pure + unit-tested (V171BuildIntentTest).
 */
object BuildIntent {
    enum class V { CREATE, AMBIGUOUS, NOT_CREATE }

    const val CONFIRM_Q = "Aap naya app/website banwana chahte ho? Haan/Nahi"
    /** HfTools ids that start a builder. */
    val BUILDER_TOOLS = setOf("edith_code", "app_build", "app_mix")

    private const val OBJ = "(?:website|websites|web site|webside|websit|web page|webpage|web app|webapp|site|landing page|portfolio|blog|app|apps|application|android app|mobile app|game|html page|dashboard|link in bio)"
    private const val VERB = "(?:bana|banao|bana do|banado|bana de|banade|bana dijiye|banaiye|bna|bnao|bna do|bnado|bna de|bana dena|bana kar do|banakar do|bana ke do|bnake do|banwa do|banwao|banwa de|banwado|" +
        "create karo|create kar do|create kardo|build karo|build kar do|build kardo|generate karo|generate kar do|develop karo|develop kar do|code karo|code kar do|code karke do|design karo|design kar do|ready karo|taiyar karo|taiyaar karo)"
    /** Words that end the object→verb span: "app kholo aur photo bana do" is not "app … bana do". */
    private const val STOP = "(?:aur|and|phir|then|kholo|khol|open|search|dhundo|dhoondo|chalao|band)"
    private val HI_CREATE = Regex("\\b$OBJ\\b(?:(?!\\b$STOP\\b).){0,60}?\\b$VERB\\b")
    private val EN_CREATE = Regex("^(?:(?:please|pls|karen|hey karen|ok karen|can you|could you)\\s+)*(?:make|build|create|generate|develop|design|code)\\s+(?:me\\s+|us\\s+)?(?:a\\s+|an\\s+|my\\s+|the\\s+|one\\s+|new\\s+)?.{0,60}?\\b$OBJ\\b")
    private val HAS_OBJ = Regex("\\b$OBJ\\b")
    private val HOWTO = Regex("\\b(?:kaise|kaisa|kaisi|how to|how do|how can|tarika|steps)\\b")
    private val CAPABILITY = Regex("\\b(?:sakti|sakta|sakte) (?:ho|hai|hain|hoon|hu)\\b|\\b(?:can|could) (?:you|u)\\b.*\\?$")
    private val OPEN = Regex("\\b(?:kholo|khol do|khol de|khol|open|launch|start karo|chalu karo|chalao|chala do|pe ja|pe jao|par jao|par ja|pe chalo|visit|jao|ja)\\b")
    private val SEARCH = Regex("\\b(?:search|dhundo|dhoondo|dhundho|dhoondho|khojo|google karo|find)\\b")
    private val QUESTION = Regex("\\b(?:kya|kaun|kaunsa|konsa|kaunsi|konsi|kab|kahan|kaha|kitna|kitni|kitne|kyu|kyun|kyon|naam|name|update|version|rating|review|reviews|download|install|uninstall|delete|band karo|band kar do|close|lock|unlock|clear|cache|notification|notifications|setting|settings|link|url|batao|bata do|bata|what|which|why|where|who|suggest|best|achha|accha|acha)\\b|\\?")
    private val WEAK = Regex("\\b(?:chahiye|chaiye|chiye|chahie|chahiye tha|banana hai|banani hai|banwana hai|banwani hai|bnana hai|banana chahta|banana chahti|banwana chahta|banwana chahti|want|need)\\b")

    /** "No" to the confirm: this exact sentence is not a build for the next minute. */
    @Volatile private var bypassText: String? = null
    @Volatile private var bypassAt = 0L
    @Volatile var clock: () -> Long = { System.currentTimeMillis() }
    fun bypassOnce(text: String) { bypassText = norm(text); bypassAt = clock() }

    fun norm(s: String): String = s.lowercase(Locale.ROOT).replace(Regex("[^\\p{L}\\p{N}?\\s]"), " ").replace(Regex("\\s+"), " ").trim()
        .replace(Regex("^(?:(?:hey|ok|okay|hi)\\s+)?(?:karen|isha|edith)\\s+"), "")

    fun classify(text: String): V {
        val t = norm(text)
        if (t.isEmpty()) return V.NOT_CREATE
        if (bypassText == t && clock() - bypassAt < 60_000L) return V.NOT_CREATE
        if (!HAS_OBJ.containsMatchIn(t)) return V.NOT_CREATE
        if (HOWTO.containsMatchIn(t)) return V.NOT_CREATE                       // "website kaise banaye" = a question
        if (HI_CREATE.containsMatchIn(t) || EN_CREATE.containsMatchIn(t)) return if (CAPABILITY.containsMatchIn(t)) V.AMBIGUOUS else V.CREATE
        if (OPEN.containsMatchIn(t) || SEARCH.containsMatchIn(t) || QUESTION.containsMatchIn(t)) return V.NOT_CREATE
        if (WEAK.containsMatchIn(t)) return V.AMBIGUOUS
        return V.NOT_CREATE
    }
    fun isCreate(text: String) = classify(text) == V.CREATE
    /** Does the sentence name an app / website at all? (Context asks like "ab isko banao" keep their old routing.) */
    fun mentionsObject(text: String): Boolean = HAS_OBJ.containsMatchIn(norm(text))
    /** The fix in one line: it says "app" / "website" but is not a clear creation ask → never the builder. */
    fun blocksBuilder(text: String): Boolean = mentionsObject(text) && classify(text) != V.CREATE
    fun clearBypassForTests() { bypassText = null; bypassAt = 0L }

    /** Assistant.handleText hook: an AMBIGUOUS ask gets one Haan/Nahi; Haan → builder, Nahi → the same words go on without the builder. */
    fun handleVoice(text: String, ask: (String, (String) -> Unit) -> Unit, build: (String) -> Unit, passOn: (String) -> Unit): Boolean {
        if (classify(text) != V.AMBIGUOUS) return false
        ask(CONFIRM_Q) { a ->
            when (answer(a)) {
                true -> build(text)
                false -> { bypassOnce(text); passOn(text) }
                null -> { bypassOnce(text); passOn(text) }   // unclear answer: never start a build on a guess
            }
        }
        return true
    }
    private val YES = Regex("^(?:haan|ha|haa|han|hanji|haan ji|ji haan|ji|yes|yeah|yep|ok|okay|theek hai|thik hai|bilkul|zaroor|haan banao|haan bana do|banao|bana do|kar do)\\b")
    private val NO = Regex("^(?:nahi|nahin|nai|na|no|nope|mat|mat banao|rehne do|cancel)\\b")
    fun answer(a: String): Boolean? { val t = norm(a); return when { NO.containsMatchIn(t) -> false; YES.containsMatchIn(t) -> true; else -> null } }
}
