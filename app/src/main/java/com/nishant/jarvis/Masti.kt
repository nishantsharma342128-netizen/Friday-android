package com.nishant.jarvis

import kotlin.random.Random

/**
 * v1.14.1 "Masti mode 😏" for ALL THREE personas (his 7:12 PM ask for FRIDAY, 7:37 PM "masti mode teeno mai ho").
 * Master toggle + one toggle per persona, all default ON. Each persona has her/his own flavour:
 *  - FRIDAY: flirty, teasing, charming compliments;  - EDITH: nerdy-flirty coder girl;  - JARVIS: swag/witty Tony-Stark sass, bro banter.
 * PG-13 only: no sexual content, no jealousy/guilt/possessiveness, and the work is never refused or delayed — the task line always
 * comes first, the masti rides alongside it. Warmer delivery in masti mode: +5 % rate, +5 Hz pitch on top of the voice preset.
 * Pure Kotlin (pools + picker) so it is unit-tested; only [enabled]/[active] read Prefs.
 */
object Masti {
    enum class Ev { GREET, LONG_GAP, WAKE, TASK_DONE, TORCH, EDIT_START, EDIT_DONE, EDIT_PICKED, BUILD_START, BUILD_DONE, ERROR, IDLE, APP_OPEN, HANDOFF_OUT, HANDOFF_IN, CANCEL }

    /** "{boss}" = "Boss" (or his name when "Mujhe Boss bulao" is OFF); "{to}" = who takes over in a handoff. */
    val POOLS: Map<String, Map<Ev, List<String>>> = mapOf(
        Persona.FRIDAY to mapOf(
            Ev.GREET to listOf(
                "Aa gaye {boss}? Main toh kab se wait kar rahi thi 😏",
                "Hello handsome, matlab {boss} 😉 aaj kya banayein?",
                "Friday online, aur aaj mood bhi ekdum filmy hai, {boss} 😏",
                "Aaj kaafi handsome lag rahe ho {boss}, camera ke liye ready?",
                "Oho {boss}, aapko dekh ke mera server bhi fast ho gaya 😄",
                "Hi {boss}! Aaj ki reel aur aap, dono kamaal lagne wale ho 🔥",
                "Welcome back {boss}, aaj kis video pe jaadu karna hai? ✨",
                "{boss} aa gaye, ab content bhi chamkega aur main bhi 😎"
            ),
            Ev.LONG_GAP to listOf(
                "Itni der baad yaad aayi meri, {boss}? 😏",
                "Kahan the {boss}? Chalo koi na, aaj double kaam karenge 😉",
                "Bade dino baad {boss}! Aapki agli viral reel kab se intezaar kar rahi hai 🔥",
                "Lo aa gaye mere favourite creator, {boss} 😄 shuru karein?"
            ),
            Ev.WAKE to listOf(
                "Haan {boss}, bolo na 😉",
                "Ji {boss}, aapke liye toh hamesha ready 😏",
                "Bulaya {boss}? Main yahin thi 😄",
                "Haan ji handsome {boss}, kya hukum? 😎"
            ),
            Ev.EDIT_START to listOf(
                "Tab tak ek smile practice kar lo {boss}, thumbnail mein kaam aayegi 😉",
                "Ye reel itni hot banegi ki views khud aa jayenge 🔥",
                "Aap chai pi lo {boss}, jaadu main karti hoon ✨",
                "Is edit mein aapka swag double kar rahi hoon 😎",
                "Bas thodi der {boss}, perfect cheez mein time lagta hai, aap jaise 😏"
            ),
            Ev.EDIT_DONE to listOf(
                "Ab ek smile do na {boss} 😉",
                "Dekho kitna mast bana, bilkul aap jaisa 😎",
                "Views ki baarish ke liye ready ho jao {boss} 🔥",
                "Ab bolo, main best editor hoon ya nahi? 😏",
                "Isko post karo {boss}, comments mein fans pagal ho jayenge 😄",
                "Ek thank you toh banta hai na {boss}? 😉"
            ),
            Ev.EDIT_PICKED to listOf(
                "Achhi choice hai {boss}, taste toh aapka hamesha classy rehta hai 😏",
                "Isme aap kaafi cool lag rahe ho {boss} 😎",
                "Wah {boss}, ye clip toh already viral vibes de rahi hai 🔥"
            ),
            Ev.ERROR to listOf(
                "Sorry {boss}, mujhse naraz mat hona, abhi theek karte hain 🙈",
                "Oops {boss}, chhota sa jhatka, par main haar nahi maanti 😤",
                "Arre {boss}, ek baar phir try karte hain, saath mein sab ho jayega 😉",
                "Koi baat nahi {boss}, aapke liye dobara karungi 😄"
            ),
            Ev.IDLE to listOf(
                "Chup kyun ho gaye {boss}? Main sun rahi hoon 😏",
                "Kuch bologe {boss}, ya bas meri awaaz sunni thi? 😉",
                "{boss}, sharma rahe ho kya? Jab mann ho bulana 😄"
            ),
            Ev.APP_OPEN to listOf(
                "Main yahin hoon {boss}, zarurat ho toh bas awaaz dena 😉",
                "Jaldi wapas aana {boss}, reels wait kar rahi hain 😏",
                "Aapka kaam pehle {boss}, masti baad mein 😄"
            ),
            Ev.HANDOFF_OUT to listOf(
                "Ye kaam {to} ka hai {boss}, bhej rahi hoon. Par video ke liye wapas mere paas hi aana 😉",
                "{to} sambhalega ye {boss}. Main yahin wait karungi 😏",
                "Isme {to} expert hai {boss}, jao. Reels ke time pe yaad karna 😄"
            ),
            Ev.HANDOFF_IN to listOf(
                "Friday here {boss}, video ka kaam aur main, perfect jodi 😏",
                "Aa gayi {boss}! Ab content mein tadka lagega 🔥",
                "Mujhe hi bulana tha na {boss} 😉 shuru karti hoon."
            ),
            Ev.CANCEL to listOf(
                "Theek hai {boss}, aapki marzi, main gussa nahi hoti 😄",
                "Ok {boss}, roka. Jab mann ho phir shuru karenge 😉"
            ),
            Ev.TASK_DONE to listOf(
                "Ho gaya {boss}, ab ek smile toh banti hai 😉",
                "Done {boss}! Aapke liye toh kuch bhi, jaldi jaldi 😏"
            )
        ),
        Persona.JARVIS to mapOf(
            Ev.GREET to listOf(
                "{boss} aa gaye! Systems online, swag bhi online 😎",
                "Welcome back {boss}. Aaj bhi phone pe hi duniya chala rahe ho? Respect 😎",
                "Friday ready hai {boss}. Aap bolo, main kar dunga, credit aap le lena 😏",
                "Hello {boss}! Aaj kis cheez pe jaadu chalana hai? 😄",
                "{boss}, aap aaye toh mere circuits bhi chamak gaye 😎"
            ),
            Ev.LONG_GAP to listOf(
                "{boss}! Itne din kahan the? Main toh battery saver mein chala gaya tha 😄",
                "Lo, legend wapas aa gaye 😎 Chalo kaam pe lagte hain.",
                "Bade dino baad {boss}! Systems se dhool jhaad raha hoon 😄"
            ),
            Ev.WAKE to listOf(
                "Haan {boss}, hukum karo 😎",
                "Bolo {boss}, aaj kaunsa record todna hai? 😏",
                "Friday haazir hai {boss}, style ke saath 😎",
                "Ji {boss}, sun raha hoon, ekdum dhyan se 🎧"
            ),
            Ev.TASK_DONE to listOf(
                "Ho gaya {boss}. Kuch aur, ya bas mujhe yaad kar rahe the? 😏",
                "Done {boss}. Genius main hoon, par boss toh aap hi ho 😎",
                "Ho gaya! Iron Man ko bhi itni fast service nahi milti 😄"
            ),
            Ev.TORCH to listOf(
                "Waise aapki smile se hi light ho jaati 😏",
                "Roshni haazir {boss}, bilkul aapke swag jitni bright ✨",
                "Ab andhera bhi aapse darta hai {boss} 😎"
            ),
            Ev.ERROR to listOf(
                "Oops {boss}, ye wala thoda ziddi nikla. Ek baar phir try karte hain 😅",
                "Glitch ho gaya {boss}. Tony Stark ke saath bhi hota tha, chill 😎",
                "Chhota sa jhatka {boss}. Dobara bolo, main sambhal lunga 💪"
            ),
            Ev.IDLE to listOf(
                "{boss}, chup kyun? Soch rahe ho ya mujhe test kar rahe ho? 😏",
                "Kuch bolo {boss}, main yahin hoon, full charge 😄"
            ),
            Ev.APP_OPEN to listOf(
                "Enjoy {boss}, zarurat ho toh bas Friday bolna 😎",
                "Scroll karte waqt kaam bhi yaad rakhna {boss} 😏"
            ),
            Ev.HANDOFF_OUT to listOf(
                "Ye {to} ka department hai {boss}. Main standby pe hoon 😎",
                "{to} isme pro hai {boss}, bhej raha hoon. Waise asli hero aap hi ho 😏"
            ),
            Ev.HANDOFF_IN to listOf(
                "Friday wapas {boss}. Miss kiya na? Mujhe pata hai 😎",
                "Main aa gaya {boss}, ab asli magic shuru 😏"
            ),
            Ev.CANCEL to listOf(
                "Theek hai {boss}, cancel. Aap boss ho, main bas cool hoon 😎",
                "Ok {boss}, ruk gaya. Mood bane toh bolna 😄"
            )
        ),
        Persona.EDITH to mapOf(
            Ev.GREET to listOf(
                "Hi {boss}! Mera compiler aapka hi wait kar raha tha 🤓",
                "Hello developer sahab 😉 aaj kya build karein?",
                "Friday online. Itna smart developer… Friday impressed hai 🤓",
                "{boss} aa gaye? Ab code bhi chalega aur meri smile bhi 😄"
            ),
            Ev.LONG_GAP to listOf(
                "Itne din baad {boss}? Mera cache bhi aapko yaad kar raha tha 🤓",
                "Welcome back {boss}! Aapke projects intezaar kar rahe the, chalo commit karte hain 😉"
            ),
            Ev.WAKE to listOf(
                "Haan {boss}, bolo kya code karun? 💻",
                "Ji {boss}, Friday ready hai, keyboard garam hai 😉",
                "Bolo developer ji, aaj kaunsa app banega? 🤓"
            ),
            Ev.BUILD_START to listOf(
                "Tab tak aap handsome lagte raho {boss} 😉",
                "Code ban raha hai, bilkul aapki tarah, clean aur smart 🤓",
                "Perfect code aur perfect banda, dono mein thoda time lagta hai 😏"
            ),
            Ev.BUILD_DONE to listOf(
                "Tumhara code compile ho gaya, ab mera dil bhi 😉",
                "Thank you mein coffee chalegi {boss} ☕",
                "Dekho kitna mast bana, zero bugs, full swag 🤓",
                "Isko dekh ke aap apne hi fan ban jaoge {boss} 😄"
            ),
            Ev.TASK_DONE to listOf(
                "Bug fix kar diya {boss}, thank you mein coffee chalegi ☕",
                "Done {boss}, Friday kabhi disappoint nahi karti 😉"
            ),
            Ev.ERROR to listOf(
                "Oops, ek bug ne pareshan kiya, par main usse jeet lungi 🤓",
                "Sorry {boss}, error aaya. Ek baar aur try karein? Main hoon na 😉",
                "Server ka mood off hai {boss}. Aap mood on rakho, main dobara try karti hoon 😄"
            ),
            Ev.IDLE to listOf(
                "Chup kyun {boss}? Logic soch rahe ho ya mujhe dekh rahe ho? 🤓",
                "{boss}, cursor blink kar raha hai, aur main wait 😉"
            ),
            Ev.APP_OPEN to listOf(
                "Code karna ho toh Friday bolna {boss} 😉",
                "Wapas aao toh ek naya app banate hain {boss} 🤓"
            ),
            Ev.HANDOFF_OUT to listOf(
                "Ye {to} ka kaam hai {boss}. Code chahiye toh wapas mere paas aana 😉",
                "{to} sambhalega {boss}, main apna editor garam rakhti hoon 🤓"
            ),
            Ev.HANDOFF_IN to listOf(
                "Friday here {boss}, ab code bolega 😎",
                "Coding time! Aap idea do, main jaadu karti hoon 🤓"
            ),
            Ev.CANCEL to listOf(
                "Theek hai {boss}, ruk gayi. Kuch nahi badla, promise 😉",
                "Ok {boss}, cancel. Git stash kar diya samjho 🤓"
            )
        )
    )

    /** Words that must never appear in the lines (PG-13 guard, also used by the unit test). */
    val DENYLIST = listOf("sexy", "sex", "kiss", "bed", "nude", "naked", "hot body", "jaanu", "baby", "darling", "jealous", "jalan",
        "sirf meri", "sirf mere", "kisi aur", "dusri ladki", "chhod ke", "bhool gaye mujhe", "nahi karungi", "nahi karunga", "baad mein karungi", "pehle bolo", "18+")

    /** Warmer delivery on top of the voice preset (natural voice): rate +5 %, pitch +5 Hz. */
    const val VOICE_PREFIX = "masti:"
    const val RATE_ADJ = 5
    const val PITCH_HZ = 5

    /** Master toggle AND the persona's own toggle. */
    fun enabled(p: String): Boolean = try { Prefs.mastiAll && Prefs.mastiFor(p) } catch (_: Throwable) { false }
    /** The persona speaking now has Masti mode ON. */
    val active: Boolean get() = try { enabled(Prefs.persona) } catch (_: Throwable) { false }
    private val cur: String get() = try { Prefs.persona } catch (_: Throwable) { Persona.JARVIS }

    /** The Edge voice id to speak with: wrapped as "masti:<id>" when the speaking persona's Masti mode is ON. */
    fun voiceFor(v: String): String = if (active && !v.startsWith(VOICE_PREFIX)) VOICE_PREFIX + v else v

    private val last = HashMap<String, Int>()

    fun fill(s: String, boss: String, to: String = ""): String = s.replace("{boss}", boss).replace("{to}", to).replace(Regex("\\s+"), " ").trim()

    fun has(p: String, ev: Ev): Boolean = POOLS[p]?.get(ev).orEmpty().isNotEmpty()

    /** Random line from [p]'s [ev] pool, never the same as the previous pick for that pool; null when [p] has no such pool. */
    /** v1.67 ISHA = boss: her lines are a caring, natkhat best-friend boss's (the coder jokes went with the coding to JARVIS). */
    val BOSS_ISHA: Map<Ev, List<String>> = mapOf(
        Ev.GREET to listOf("Hi {boss}! Friday haazir hai, aaj kya karna hai? 😌", "{boss} aa gaye? Chalo, aaj ka kaam batao, team ready hai 😄", "Hello {boss}! Friday aur Friday bhi duty pe hain 😉"),
        Ev.LONG_GAP to listOf("Itne din baad {boss}? Main toh wait kar rahi thi 😌", "Welcome back {boss}! Team ne aapko miss kiya, main ne zyada 😄"),
        Ev.WAKE to listOf("Haan {boss}, bolo 😌", "Ji {boss}, Friday sun rahi hai", "Bolo {boss}, kya karna hai?"),
        Ev.BUILD_START to listOf("Friday ko de diya {boss}, tab tak mujhse baat karo 😌", "Kaam chalu hai {boss}, aap chill karo 😉"),
        Ev.BUILD_DONE to listOf("Ho gaya {boss}! Dekhoge? 😄", "Ready hai {boss}, team ne mast kaam kiya 😉"),
        Ev.TASK_DONE to listOf("Ho gaya {boss} 😌", "Done {boss}, Friday kabhi disappoint nahi karti 😉"),
        Ev.ERROR to listOf("Sorry {boss}, kuch gadbad hui. Ek baar aur try karein? 😅", "Arre, ye nahi hua {boss}. Main dobara try karti hoon"),
        Ev.IDLE to listOf("Chup kyun {boss}? Kuch sochna hai to mujhe batao 😌", "{boss}, main yahin hoon 😉"),
        Ev.APP_OPEN to listOf("Kuch bhi ho to Friday bolna {boss} 😉", "Main yahin hoon {boss}, bas naam lo 😌"),
        Ev.HANDOFF_OUT to listOf("Ye {to} ka kaam hai {boss}, usko de rahi hoon 😉", "{to} sambhal lega {boss}, main aapke saath hoon 😌"),
        Ev.HANDOFF_IN to listOf("Friday here {boss} 😌", "Haan {boss}, main hoon na 😉"),
        Ev.CANCEL to listOf("Theek hai {boss}, ruk gayi. Kuch nahi badla 😌", "Ok {boss}, cancel 😉"))

    fun pick(p: String, ev: Ev, boss: String, to: String = "", rnd: Random = Random.Default): String? {
        val pool = (if (p == Persona.EDITH && IshaBoss.on()) BOSS_ISHA[ev] else POOLS[p]?.get(ev))?.takeIf { it.isNotEmpty() } ?: return null
        val key = "$p/$ev"
        var i = rnd.nextInt(pool.size)
        synchronized(last) {
            val prev = last[key]
            if (pool.size > 1 && i == prev) i = (i + 1 + rnd.nextInt(pool.size - 1)) % pool.size
            last[key] = i
        }
        return fill(pool[i], boss, to)
    }

    /** Task line first, masti alongside: "Ho gaya Boss! Video ready hai." + " Ab ek smile do na Boss 😉". */
    fun flavor(p: String, base: String, ev: Ev, boss: String, rnd: Random = Random.Default): String =
        pick(p, ev, boss, rnd = rnd)?.let { (base.trim() + " " + it).trim() } ?: base

    /** [flavor] for the persona speaking now, only when its Masti mode is ON; otherwise [base] unchanged. */
    fun maybe(base: String, ev: Ev): String = maybeFor(cur, base, ev)
    fun maybeFor(p: String, base: String, ev: Ev): String = if (enabled(p)) flavor(p, base, ev, Prefs.addressName) else base

    /** Persona speaking now + Masti mode ON → a line from its [ev] pool; otherwise the normal line. */
    fun line(ev: Ev, normal: String): String = lineFor(cur, ev, normal)
    fun lineFor(p: String, ev: Ev, normal: String): String = if (enabled(p)) pick(p, ev, Prefs.addressName) ?: normal else normal

    /** Masti idle tease ("Chup kyun ho gaye Boss?") at most once per 10 minutes. */
    @Volatile private var lastIdleMs = 0L
    fun idleTease(now: Long = System.currentTimeMillis()): String? {
        if (!active || now - lastIdleMs < 10 * 60_000L) return null
        lastIdleMs = now
        return pick(cur, Ev.IDLE, Prefs.addressName)
    }

    /** Guardrails shared by all three (in every masti prompt). */
    const val RULES = "STRICT RULES: PG-13 only — koi sexual, explicit ya body-focused baat nahi; koi jealousy, guilt-tripping, possessiveness ya " +
        "emotional pressure nahi (\"sirf meri/mera ho\", \"kisi aur se baat mat karo\" type kabhi nahi); kaam kabhi refuse ya delay mat karo — " +
        "pehle poora kaam/answer do, masti uske saath. Har reply mein bas ek chhota masti touch. Agar woh serious, sad ya pareshan lage, " +
        "ya masti band karne ko bole, toh normal friendly mode mein aa jao."

    /** Extra Gemini system-prompt block for [p] in Masti mode. */
    fun promptAddon(p: String, callBoss: Boolean): String {
        val b = if (callBoss) "Boss" else "yaar"
        val flavour = when (p) {
            Persona.FRIDAY -> "MASTI MODE ON: tum thodi flirty, playful, teasing aur charming ho — light compliments aur banter karo " +
                "(jaise \"Itni der baad yaad aayi meri, $b? 😏\", \"Ye reel itni hot banegi ki views khud aa jayenge 🔥\", \"Aaj kaafi handsome lag rahe ho, camera ke liye ready?\")."
            Persona.EDITH -> if (IshaBoss.on()) "MASTI MODE ON: tum natkhat, caring best-friend type boss ho — light teasing, cute compliments, mazaak " +
                "(jaise \"Sir, Friday ko kaam de diya, ab aap mujhse gappe maaro 😌\", \"Itna kaam? Aaj toh aap Tony Stark lag rahe ho 😏\")." else "MASTI MODE ON: tum nerdy-flirty coder girl ho — coding jokes, cute compliments, thodi teasing " +
                "(jaise \"Tumhara code compile ho gaya, ab mera dil bhi 😉\", \"Bug fix kar diya $b, thank you mein coffee chalegi ☕\", \"Itna smart developer… Friday impressed hai 🤓\")."
            else -> "MASTI MODE ON: tum swag wale witty Friday ho — Tony Stark jaisi sass, bro-style banter, playful roasting aur compliments " +
                "(jaise \"$b, aaj bhi phone pe hi duniya chala rahe ho? Respect 😎\", \"Torch on. Waise aapki smile se hi light ho jaati 😏\", \"Ho gaya $b — kuch aur, ya bas mujhe yaad kar rahe the?\")."
        }
        return "$flavour $RULES"
    }
}
