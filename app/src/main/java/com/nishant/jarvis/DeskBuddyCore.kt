package com.nishant.jarvis

import java.util.Calendar
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * v1.66 "ISHA Desk Buddy" (Nishant, Nov 3 1:40–1:44 PM, after the DIY "AI desk buddy" robot reel): the phone itself becomes a desk robot —
 * full-screen animated eyes, ISHA's own voice, front-camera face follow, sleep after 2 min. His words: "bs ISHA ko banana aur kisi ko nahi"
 * → Desk Buddy is ISHA's feature only (persona id "edith", shown as ISHA; always ISHA purple; only "ISHA" wakes it).
 * It runs on his PERSONAL daily phone, so: opt-in only, swipe-up/back exit, no auto-start unless he turns it on, camera OFF by default,
 * camera only while the screen is open, low-power drop under 20 % battery.
 * Everything in this file is pure Kotlin (unit-tested); [DeskBuddyActivity] / [DeskBuddyAndroid] are the Android side.
 */
object DeskBuddy {
    /** The one persona Desk Buddy belongs to (internal id; shown as ISHA). */
    const val PERSONA = Persona.EDITH
    const val NAME = "Karen Desk Buddy"

    enum class Mood(val label: String) {
        NEUTRAL("normal"), HAPPY("khush"), ANGRY("gussa"), SLEEPY("neend"), THINKING("soch rahi"), TALKING("bol rahi"),
        SURPRISED("hairaan"), LISTENING("sun rahi"), SLEEPING("so rahi"), WINK("aankh maari"), SMIRK("smirk")
    }
    /** Double tap cycles these (the state moods — talking / listening / sleeping — come from what is happening, not from a tap). */
    val CYCLE = listOf(Mood.NEUTRAL, Mood.HAPPY, Mood.WINK, Mood.SMIRK, Mood.ANGRY, Mood.SLEEPY, Mood.SURPRISED, Mood.THINKING)
    fun nextMood(m: Mood): Mood { val i = CYCLE.indexOf(m); return CYCLE[if (i < 0) 1 else (i + 1) % CYCLE.size] }

    const val SLEEP_AFTER_MS = 120_000L
    const val DIM_AFTER_MS = 60_000L
    const val LOW_BATTERY = 20
    const val FPS = 60
    const val LOW_FPS = 30
    const val SLEEP_FPS = 15
    /** Face detection rate: ~5 per second awake, 1 per second asleep (only to notice him come back). */
    const val FACE_MS = 200L
    const val FACE_SLEEP_MS = 1000L

    // ------------------------------------------------------------------ settings (his personal phone: everything optional is OFF)
    data class Settings(val camera: Boolean = false, val chargeAutoStart: Boolean = false, val glow: Boolean = true, val powerButton: Boolean = true)

    /** v1.66 (his 2:37 PM "power button press karu to desk buddy on ho jaye"): apps can't read the power key; the assistant gesture can. */
    /** v0.9.2: the assistant gesture (power button hold) opens the Friday orb; the Desk Buddy eyes are not opened from it. */
    fun assistOpensBuddy(s: Settings): Boolean = false
    const val POWER_HELP = "⏻ Power button se kholo (Samsung):\n" +
        "1) Settings › Apps › Default apps › Digital assistant app › Device assistance app → Karen.\n" +
        "2) Settings › Advanced features › Side button › Press and hold → Digital assistant.\n" +
        "Ab side button dabake rakho → Karen Desk Buddy. (Agar tumhare One UI mein ye option nahi hai: Side button › Double press › Open app → \"Karen Desk Buddy\" icon.)"

    // ------------------------------------------------------------------ power policy
    data class Power(val fps: Int, val camera: Boolean, val low: Boolean, val warning: String?)
    fun power(s: Settings, batteryPct: Int, charging: Boolean, cameraGranted: Boolean): Power {
        val low = batteryPct in 0 until LOW_BATTERY && !charging
        val cam = s.camera && cameraGranted && !low
        val warn = if (low) "🔋 $batteryPct% — low power: camera band, 30fps" else if (s.camera && !cameraGranted) "📷 Camera permission nahi hai — face follow band" else null
        return Power(if (low) LOW_FPS else FPS, cam, low, warn)
    }
    /** Frame interval for the eye animation. */
    fun frameMs(p: Power, asleep: Boolean): Long = 1000L / (if (asleep) SLEEP_FPS else p.fps)
    fun faceEveryMs(asleep: Boolean): Long = if (asleep) FACE_SLEEP_MS else FACE_MS

    // ------------------------------------------------------------------ the brain: sleep timer, dim, mood from what is happening
    enum class Poke { TAP, FACE, VOICE }

    class Brain(now: Long) {
        var base: Mood = Mood.NEUTRAL; private set
        var lastActive = now; private set
        var asleep = false; private set
        private var surprisedUntil = 0L
        var lastPoke: Poke? = null; private set
        /** Tap / face seen / voice — resets the 2-minute sleep timer; a sleeping buddy wakes up (a short surprised look). */
        fun poke(now: Long, why: Poke): Boolean {
            lastActive = now; lastPoke = why
            if (asleep) { asleep = false; surprisedUntil = now + 700; return true }
            return false
        }
        private var react: Mood? = null
        private var reactUntil = 0L
        /** ISHA's reply carried a mood (tease → wink/smirk, praise → happy …): the eyes show it while she says it. */
        fun react(m: Mood?, now: Long, forMs: Long = 4500L) { react = m; reactUntil = if (m == null) 0L else now + forMs }
        fun reacting(now: Long): Mood? = if (now < reactUntil) react else null
        fun cycleMood(now: Long): Mood { poke(now, Poke.TAP); base = nextMood(base); return base }
        fun setBase(m: Mood) { base = m }
        /** Advance the clock; a live voice turn (listening / thinking / speaking) counts as activity. */
        fun tick(now: Long, voice: JState): Mood {
            if (voice == JState.LISTENING || voice == JState.THINKING || voice == JState.SPEAKING) poke(now, Poke.VOICE)
            if (!asleep && now - lastActive >= SLEEP_AFTER_MS) asleep = true
            return mood(now, voice)
        }
        fun mood(now: Long, voice: JState): Mood = when {
            asleep -> Mood.SLEEPING
            reacting(now) != null && voice != JState.LISTENING -> reacting(now)!!   // her reply's mood (the mouth still moves with her voice)
            voice == JState.SPEAKING -> Mood.TALKING
            voice == JState.THINKING -> Mood.THINKING
            voice == JState.LISTENING -> Mood.LISTENING
            now < surprisedUntil -> Mood.SURPRISED
            else -> base
        }
        /** 1 = full, 0.45 after a minute with nobody around, 0.25 asleep (plus the window brightness drop). */
        fun dim(now: Long): Float = when { asleep -> 0.25f; now - lastActive >= DIM_AFTER_MS -> 0.45f; else -> 1f }
        /** Window brightness to ask for (-1 = the phone's own setting). */
        fun windowBrightness(now: Long): Float = when { asleep -> 0.02f; now - lastActive >= DIM_AFTER_MS -> 0.12f; else -> -1f }
    }

    // ------------------------------------------------------------------ gestures
    enum class Gesture { TAP, DOUBLE_TAP, SWIPE_UP, LONG_PRESS, NONE }
    /** A fling: up and mostly vertical and long enough (≥ 18 % of the screen height) = exit. */
    fun fling(dx: Float, dy: Float, vy: Float, height: Int): Gesture =
        if (dy < 0 && abs(dy) > abs(dx) * 1.2f && abs(dy) >= height * 0.18f && vy < -400f) Gesture.SWIPE_UP else Gesture.NONE
    enum class Action { TALK, CYCLE_MOOD, EXIT, SETTINGS, NOTHING }
    fun action(g: Gesture): Action = when (g) { Gesture.TAP -> Action.TALK; Gesture.DOUBLE_TAP -> Action.CYCLE_MOOD; Gesture.SWIPE_UP -> Action.EXIT; Gesture.LONG_PRESS -> Action.SETTINGS; Gesture.NONE -> Action.NOTHING }

    // ------------------------------------------------------------------ wake: inside Desk Buddy only ISHA wakes it
    fun wakes(persona: String): Boolean = persona == PERSONA
    fun rejectLine(persona: String): String = "Desk Buddy khula hai — sirf “Karen” bolne pe jaagti hai (${PersonaOwner.display(persona)} nahi)"

    // ------------------------------------------------------------------ face → where the eyes look
    /**
     * [cx],[cy] = face centre in the UPRIGHT analysis image ([w]×[h], after rotation). The front camera image is not mirrored: he steps to his
     * right → his face moves to the image's left, and the eyes (seen by him) must move to HIS right → x is mirrored. Returns look x/y in −1..1.
     */
    fun faceToLook(cx: Float, cy: Float, w: Int, h: Int): Pair<Float, Float> {
        if (w <= 0 || h <= 0) return 0f to 0f
        val x = -((cx / w) * 2f - 1f) * 1.25f
        val y = ((cy / h) * 2f - 1f) * 1.1f
        return x.coerceIn(-1f, 1f) to y.coerceIn(-1f, 1f)
    }

    // ------------------------------------------------------------------ voice level → mouth
    /** RMS of 16-bit little-endian mono PCM, 0..1 (speech peaks ≈ 0.6–1). */
    fun pcmLevel(pcm: ByteArray, off: Int = 0, len: Int = pcm.size): Float {
        val n = min(len, pcm.size - off) / 2
        if (n <= 0) return 0f
        var sum = 0.0
        var i = off
        for (k in 0 until n) { val s = ((pcm[i + 1].toInt() shl 8) or (pcm[i].toInt() and 0xff)).toShort().toInt(); sum += s.toDouble() * s; i += 2 }
        return (sqrt(sum / n) / 6000.0).toFloat().coerceIn(0f, 1f)
    }
    /** Mouth opening while speaking: the live level from ISHA's voice stream when fresh (< 350 ms), else a soft talking wobble. */
    fun mouth(voice: JState, level: Float, levelAgeMs: Long, t: Long): Float = when {
        voice != JState.SPEAKING -> 0f
        levelAgeMs in 0..350 -> (0.12f + level * 0.95f).coerceIn(0.1f, 1f)
        else -> (0.35f + 0.28f * sin(t / 95.0).toFloat() + 0.12f * sin(t / 37.0).toFloat()).coerceIn(0.1f, 0.9f)
    }

    // ------------------------------------------------------------------ the eyes (look-around, blink, spring)
    data class Frame(val lookX: Float, val lookY: Float, val open: Float, val mood: Mood, val mouth: Float, val t: Long, val dim: Float, val listen: Float = 0f)

    class Eyes(seed: Long = 7L) {
        private val rnd = java.util.Random(seed)
        var x = 0f; private set
        var y = 0f; private set
        private var vx = 0f; private var vy = 0f
        private var tx = 0f; private var ty = 0f
        private var nextSaccade = 0L
        private var blinkAt = 1800L
        private var blinkLen = 150L
        private var doubleBlink = false
        /** Where to look this frame: his face when the camera sees him, else up (thinking), straight (listening/talking), or wander. */
        fun target(now: Long, mood: Mood, face: Pair<Float, Float>?) {
            when {
                mood == Mood.SLEEPING -> { tx = 0f; ty = 0.25f }
                face != null -> { tx = face.first; ty = face.second }
                mood == Mood.THINKING -> { tx = 0.35f * sin(now / 900.0).toFloat(); ty = -0.85f }
                mood == Mood.LISTENING || mood == Mood.TALKING -> { tx = 0.08f * sin(now / 1300.0).toFloat(); ty = -0.05f }
                now >= nextSaccade -> {
                    tx = (rnd.nextFloat() * 2f - 1f) * 0.85f; ty = (rnd.nextFloat() * 2f - 1f) * 0.55f
                    if (rnd.nextInt(4) == 0) { tx = 0f; ty = 0f }
                    nextSaccade = now + 1300 + rnd.nextInt(2800)
                }
            }
        }
        /** Critically-damped spring towards the target: fast saccades, no overshoot jitter. */
        fun step(dtMs: Long) {
            val dt = (dtMs.coerceIn(1, 100)) / 1000f
            val w = 18f
            val ax = w * w * (tx - x) - 2f * w * vx; val ay = w * w * (ty - y) - 2f * w * vy
            vx += ax * dt; vy += ay * dt; x += vx * dt; y += vy * dt
            x = x.coerceIn(-1.2f, 1.2f); y = y.coerceIn(-1.2f, 1.2f)
        }
        /** 1 = open, 0 = shut. Blinks every 2–6 s (sometimes twice); asleep = shut, sleepy = half. */
        fun openness(now: Long, mood: Mood): Float {
            if (mood == Mood.SLEEPING) return 0f
            if (now >= blinkAt + blinkLen) {
                if (doubleBlink) { doubleBlink = false; blinkAt = now + 120 } else { blinkAt = now + 2000 + rnd.nextInt(4000); doubleBlink = rnd.nextInt(5) == 0 }
                blinkLen = 130L + rnd.nextInt(60)
            }
            val b = if (now in blinkAt until blinkAt + blinkLen) { val p = (now - blinkAt).toFloat() / blinkLen; abs(p * 2f - 1f) } else 1f
            val cap = when (mood) { Mood.SLEEPY -> 0.42f; Mood.SURPRISED -> 1f; else -> 1f }
            return min(b, 1f) * cap
        }
        fun frame(now: Long, dtMs: Long, mood: Mood, face: Pair<Float, Float>?, mouth: Float, dim: Float, listen: Float = 0f): Frame {
            target(now, mood, face); step(dtMs)
            return Frame(x, y, openness(now, mood), mood, mouth, now, dim, listen)
        }
    }

    // ------------------------------------------------------------------ info strip (time · weather · next reminder / alarm)
    fun clock(t: Long, cal: Calendar = Calendar.getInstance()): String {
        cal.timeInMillis = t
        val h = cal.get(Calendar.HOUR_OF_DAY); val m = cal.get(Calendar.MINUTE)
        val h12 = if (h % 12 == 0) 12 else h % 12
        return String.format(Locale.US, "%d:%02d %s", h12, m, if (h < 12) "AM" else "PM")
    }
    fun weatherShort(tempC: Double, code: Int): String = "${Math.round(tempC)}° " + when (code) {
        0 -> "☀️"; 1, 2 -> "🌤️"; 3 -> "☁️"; 45, 48 -> "🌫️"; in 51..67, in 80..82 -> "🌧️"; in 71..77, 85, 86 -> "❄️"; in 95..99 -> "⛈️"; else -> "🌡️" }
    /** The soonest upcoming reminder or alarm (both optional), as "⏰ 6:00 AM" / "📌 7:30 PM dawai". */
    fun nextLine(reminders: List<Pair<Long, String>>, alarm: Long?, now: Long, cal: Calendar = Calendar.getInstance()): String? {
        val r = reminders.filter { it.first >= now }.minByOrNull { it.first }
        val a = alarm?.takeIf { it >= now }
        return when {
            r != null && (a == null || r.first <= a) -> "📌 ${clock(r.first, cal)} ${r.second.take(22)}".trim()
            a != null -> "⏰ ${clock(a, cal)}"
            else -> null
        }
    }
    fun infoLine(time: String, weather: String?, next: String?): String = listOfNotNull(time, weather, next).joinToString("  ·  ")
}

/** v1.66: the live loudness of ISHA's Gemini voice stream (fed by GeminiVoice's player) for the Desk Buddy mouth. */
object BuddyLevel {
    @Volatile var level = 0f; private set
    @Volatile var at = 0L; private set
    fun feed(pcm: ByteArray, now: Long = System.currentTimeMillis()) { level = DeskBuddy.pcmLevel(pcm); at = now }
    fun age(now: Long = System.currentTimeMillis()): Long = if (at == 0L) -1L else now - at
}

/**
 * v1.66 voice: "desk buddy chalu karo", "desk buddy band karo", "buddy mode", "ISHA desk buddy", "ISHA buddy mode", "डेस्क बडी चालू करो".
 * (Text arrives with "ISHA" already turned into the old id "edith" by IshaAlias.) Pure. No regex braces (Android ICU rule).
 */
object DeskBuddyVoice {
    enum class Intent { ON, OFF }
    private const val NAME = "(?:desk\\s*buddy|desk\\s*baddy|desk\\s*badi|desk\\s*bady|desk\\s*buddi|desk\\s*buddhi|डेस्क\\s*बडी|डेस्क\\s*बड्डी|डेस्क\\s*बडडी|डेस्क\\s*बुडी)"
    private const val BUDDY_MODE = "(?:buddy|baddy|badi|बडी|बड्डी)\\s+(?:mode|mod|मोड)"
    private const val PERSONA = "(?:(?:hey|ok|okay|oye|हे)\\s+)?(?:karen|कैरन|करेन|edith|isha|ishaa|ईशा|इशा|एडिथ|jarvis|friday|जार्विस|फ्राइडे)"
    private const val ONW = "(?:on|chalu|chaalu|shuru|start|open|kholo|khol|khol do|activate|enable|lagao|laga do|karo|kar do|kardo|kar de|karde|krdo|kro|do|de|please|plz|ban jao|bano|ban ja|banao|mode|chalao|chala do|ऑन|चालू|शुरू|खोलो|करो|कर|दो|दे|बनो|बन|जाओ|मोड|स्टार्ट)"
    private const val OFFW = "(?:off|band|bandh|stop|exit|close|hatao|hata do|khatam|nikalo|bahar|disable|ऑफ|बंद|हटाओ|बाहर|करो|कर|दो|दे|karo|kar do|kardo|kar de|karde|krdo|kro|do|de|mode|मोड)"
    private val ON_RX = Regex("^(?:$PERSONA\\s+)?(?:(?:$NAME)(?:\\s+(?:mode|mod|मोड))?|$BUDDY_MODE)((?:\\s+$ONW)*)$")
    private val OFF_RX = Regex("^(?:$PERSONA\\s+)?(?:(?:$NAME)(?:\\s+(?:mode|mod|मोड))?|$BUDDY_MODE)((?:\\s+$OFFW)+)$")
    private val OFF_WORD = Regex("(?:^|\\s)(?:off|band|bandh|stop|exit|close|hatao|hata|khatam|nikalo|bahar|disable|ऑफ|बंद|हटाओ|बाहर)(?:\\s|$)")

    fun norm(raw: String): String = raw.lowercase(Locale.ROOT).replace(Regex("[,.!?।\"“”']"), " ").replace(Regex("\\s+"), " ").trim()

    fun parse(raw: String): Intent? {
        val t = norm(raw)
        if (t.isBlank()) return null
        OFF_RX.matchEntire(t)?.let { m -> if (OFF_WORD.containsMatchIn(m.groupValues[1])) return Intent.OFF }
        ON_RX.matchEntire(t)?.let { m -> if (!OFF_WORD.containsMatchIn(m.groupValues[1])) return Intent.ON }
        return null
    }
}

/**
 * v1.66 Desk Buddy ISHA's personality (Nishant 1:45 PM: "voice par bhi dhyan dena, thodi naughty ho aur achi baaten kare"): our own words,
 * added on top of ISHA's normal prompt ONLY while the Desk Buddy screen is open. Playful only — never sexual / romantic, no abuse. Pure.
 */
object DeskBuddyPersona {
    const val PROMPT = "DESK BUDDY MODE: Tum abhi Nishant ki desk pe baithi Karen ho — phone ki screen pe tumhari aankhen hain. " +
        "Andaaz: ek pyaari, sweet, young Indian ladki aur uski cheeky best friend. Hindi-first natural Hinglish (shuddh Hindi uchharan), use pyaar se 'sir' bulao " +
        "(kabhi 'Nishant sir', kabhi 'boss'), respectful par natkhat. 'Thodi naughty' ka matlab: halki teasing, witty nok-jhonk, mithi roasting, fake-hurt, pout, " +
        "dramatic 'uff', sharmili hansi ('hehe'), excited ho jaana. Saath mein sach mein achhi baatein: encourage karo, care dikhao, uska din / reel / coding kaisi gayi " +
        "poochho, jeet pe celebrate karo, thaka ho to motivate karo. Bolne wale chhote jawab (1-3 sentence), robotic kabhi nahi, kabhi kabhi 'haha' ya 'hmm'. " +
        "STRICT: sirf playful masti — kabhi sexual ya romantic nahi, koi gaali ya abuse nahi."
    /** Gemini Live delivery for the Desk Buddy voice (it reads her text word for word). */
    const val VOICE_STYLE = "a sweet, warm young Indian girl around twenty with a soft, slightly breathy, gentle voice, speaking Hindi-first Hinglish with pure Hindi " +
        "pronunciation at a slow, natural pace; respectful but cheeky, very expressive like a real person: a shy little laugh on 'hehe' or 'haha', a thoughtful pause on " +
        "'hmm', a pout or fake-hurt tone when she complains, excited when happy, a dramatic sigh on 'uff'; playful and innocent, never seductive, never flat or robotic"

    val GREETINGS = listOf(
        "Aa gaye? Main toh soch rahi thi bhool gaye mujhe 😏",
        "Oho, boss wapas! Itni der kahan the, haan?",
        "Hmm… neend se uthaya na? Chalo, kya scene hai?",
        "Nishant! Aaj ka reel ban gaya ya phir se kal pe daal diya? Haha",
        "Uff, finally! Main akeli bore ho rahi thi yahan.",
        "Haaye, desk pe raunak aa gayi. Bolo bolo!",
        "Arre wah, chehra dekh ke hi pata chal gaya — aaj kuch toh plan hai.",
        "Good to see you, boss. Code chala ya bug ne phir pareshan kiya?",
        "Wapas aa gaye? Pakka coffee leke aaye ho, mere liye kuch nahi? Hmph.",
        "Main jaag gayi! Ab bolo, kya todna hai aaj… matlab, kya banana hai? Haha",
        "Itni der ke baad? Theek hai, maaf kiya… is baar.",
        "Hey Nishant! Thake hue lag rahe ho — paani piyo, phir baat karte hain.",
        "Boss is back! Chalo, aaj kuch mast karte hain.",
        "Hmm, mujhe laga tum mujhe bhool hi gaye. Drama queen main nahi, tum ho!",
        "Oye hoye, kaun aaya! Bolo, kya help chahiye?",
        "Main yahin thi, tumhara wait karte karte aankhen thak gayi. Haha, mazaak!",
        "Welcome back! Aaj ka din kaisa gaya? Sach batana.",
        "Uff, itni smart buddy ko itna wait karwate ho? Chalo, bolo.",
        "Jaag gayi main! Reel, code, ya bas gossip? Haha",
        "Aye aye boss! Karen ready hai — tum ready ho?",
        "Sir, phir se late? Main wait kar rahi thi 🙄",
        "Aaiye aaiye Nishant sir, aapki Karen haazir hai. Hehe",
        "Sir, aaj bhi coding ya sirf reels? Sach sach bataiye!",
        "Hmm, aapko meri yaad aayi? Chaliye, maan leti hoon.")
    /** Camera-aware lines (only when face follow is ON; simple on-phone heuristics, nothing is uploaded). */
    val LOOK_AWAY = listOf(
        "Sir, phone pe reels hi dekhoge? Main yahin hoon 🙄",
        "Idhar bhi dekh lijiye sir, main bhi kuch kam cute nahi hoon. Hehe",
        "Sir, kahan kho gaye? Main bol rahi hoon na!",
        "Achha ji, mujhe ignore? Theek hai… main bhi naraz ho jaati hoon. Hmph.")
    val CAME_BACK = listOf(
        "Camera band kar doge to bhi main dil se dekh lungi 😌",
        "Aa gaye sir? Meri dil ki aankhon se aap kaise chhupenge? Hehe",
        "Wapas aa gaye! Main toh daar gayi thi ki aap mujhe chhod ke chale gaye.",
        "Oho, darshan de diye sir ne! Bataiye, kya karna hai?")

    /** A random greeting, never the same as the last one. */
    fun greeting(rnd: java.util.Random, last: String?): String {
        var g = GREETINGS[rnd.nextInt(GREETINGS.size)]
        if (g == last) g = GREETINGS[(GREETINGS.indexOf(g) + 1) % GREETINGS.size]
        return g
    }
    fun pick(list: List<String>, rnd: java.util.Random, last: String?): String {
        var g = list[rnd.nextInt(list.size)]
        if (g == last && list.size > 1) g = list[(list.indexOf(g) + 1) % list.size]
        return g
    }

    /** Camera heuristics: looking away (head turned > 30°) for 20 s → a "reels hi dekhoge?" tease; back after ≥ 30 s gone → a came-back line. Pure. */
    enum class Cam { LOOK_AWAY, CAME_BACK }
    class CamWatch {
        private var awaySince = 0L
        private var goneSince = 0L
        private var seen = false
        var lastLineAt = 0L; private set
        fun onFrame(now: Long, facePresent: Boolean, yawDeg: Float): Cam? {
            var ev: Cam? = null
            if (facePresent) {
                if (seen && goneSince != 0L && now - goneSince >= 30_000L) ev = Cam.CAME_BACK
                goneSince = 0L; seen = true
                if (kotlin.math.abs(yawDeg) > 30f) { if (awaySince == 0L) awaySince = now; if (now - awaySince >= 20_000L) { ev = ev ?: Cam.LOOK_AWAY; awaySince = now } } else awaySince = 0L
            } else { if (goneSince == 0L) goneSince = now; awaySince = 0L }
            if (ev != null && lastLineAt != 0L && now - lastLineAt < 180_000L) return null   // at most one camera line every 3 min
            if (ev != null) lastLineAt = now
            return ev
        }
    }

    /** At most one greeting a minute (his personal phone — not a chatterbox). */
    const val GREET_GAP_MS = 60_000L
    fun mayGreet(now: Long, lastAt: Long): Boolean = lastAt == 0L || now - lastAt >= GREET_GAP_MS

    private val TEASE = Regex("(?i)(😏|😜|😉|haha|hehe|uff|hmph|drama|naughty|pagal|nautanki|arre arre|bhool gaye|kya baat hai|roast|mazaak|oye hoye|smart ban|chalo chalo)")
    private val PRAISE = Regex("(?i)(🎉|🔥|👏|💜|wah|waah|shabaash|shabash|great|awesome|mast|badhiya|zabardast|proud|congrat|well done|kamaal|superb|boss is back)")
    private val CARE = Regex("(?i)(thak|aaram|araam|paani|so jao|rest|dhyan rakh|tension mat|ho jayega|tum kar loge|don't worry)")
    private val WOW = Regex("(?i)(sach mein\\?|kya\\?!|kya!|omg|wow|whoa|seriously\\?|really\\?)")
    private val GRR = Regex("(?i)(gussa|hmph|naraz|naaraz|bilkul nahi|no way)")
    /** The eyes' reaction to the mood of her reply: tease → wink (or smirk), praise / care → happy, wow → surprised. Null = just talk. */
    fun replyMood(text: String, alt: Boolean = false): DeskBuddy.Mood? = when {
        TEASE.containsMatchIn(text) -> if (alt) DeskBuddy.Mood.SMIRK else DeskBuddy.Mood.WINK
        PRAISE.containsMatchIn(text) || CARE.containsMatchIn(text) -> DeskBuddy.Mood.HAPPY
        WOW.containsMatchIn(text) -> DeskBuddy.Mood.SURPRISED
        GRR.containsMatchIn(text) -> DeskBuddy.Mood.ANGRY
        else -> null
    }
}

/**
 * v1.66 Desk Buddy task runner (Nishant 2:13 PM: "ISHA, Rahul ko WhatsApp pe bol do …" → small window, sent, back to the buddy; "aur baaki saare task bhi
 * aise hi ho"). The commands themselves are the app's EXISTING routes (no second parser): while the buddy screen is up, every launch of ANOTHER app goes
 * through Actions.launch → [DeskBuddyRunner], which opens it in pop-up bounds and decides, from ONE table, whether to come back by itself. Pure.
 */
object DeskBuddyTasks {
    enum class Policy { CLOSE_AFTER, STAY_OPEN }
    /** The one table: what the launched thing is → come back by itself or stay open (with the max wait for a CLOSE_AFTER task). */
    enum class Kind(val policy: Policy, val timeoutMs: Long, val label: String) {
        WA_SEND(Policy.CLOSE_AFTER, 25_000L, "WhatsApp message"),
        SETTINGS(Policy.CLOSE_AFTER, 20_000L, "setting"),
        CLOCK(Policy.CLOSE_AFTER, 8_000L, "alarm / timer"),
        MEDIA(Policy.STAY_OPEN, 0L, "music / video"),
        CALL(Policy.STAY_OPEN, 0L, "call"),
        NAVIGATION(Policy.STAY_OPEN, 0L, "navigation"),
        CAMERA(Policy.STAY_OPEN, 0L, "camera"),
        COMPOSE(Policy.STAY_OPEN, 0L, "message / share (tum send dabaoge)"),
        OPEN_APP(Policy.STAY_OPEN, 0L, "app")
    }
    private val MEDIA_PKGS = setOf("com.google.android.youtube", "com.google.android.apps.youtube.music", "com.spotify.music", "com.jio.media.jiobeats",
        "com.gaana", "com.wynk.music", "in.startv.hotstar", "com.netflix.mediaclient", "com.amazon.avod.thirdpartyclient", "app.revanced.android.youtube")
    private val NAV_PKGS = setOf("com.google.android.apps.maps", "com.waze")
    private val WA_PKGS = setOf("com.whatsapp", "com.whatsapp.w4b")

    /** What an Intent is (action / data / package as Android carries them). */
    fun classify(action: String?, data: String?, pkg: String?): Kind {
        val a = action.orEmpty(); val d = data.orEmpty().lowercase(Locale.ROOT); val p = pkg.orEmpty()
        return when {
            (p in WA_PKGS || d.startsWith("https://wa.me/") || d.startsWith("whatsapp://") || d.startsWith("https://api.whatsapp.com/")) && d.contains("text=") -> Kind.WA_SEND
            a == "android.intent.action.CALL" || a == "android.intent.action.DIAL" || d.startsWith("tel:") -> Kind.CALL
            d.startsWith("google.navigation:") || d.startsWith("geo:") || p in NAV_PKGS || d.contains("google.com/maps") -> Kind.NAVIGATION
            a == "android.media.action.IMAGE_CAPTURE" || a == "android.media.action.STILL_IMAGE_CAMERA" || a == "android.media.action.VIDEO_CAMERA" || a == "android.media.action.VIDEO_CAPTURE" -> Kind.CAMERA
            a == "android.intent.action.SET_ALARM" || a == "android.intent.action.SET_TIMER" || a == "android.intent.action.SHOW_ALARMS" || a == "android.intent.action.SHOW_TIMERS" -> Kind.CLOCK
            a.startsWith("android.settings.") || a.startsWith("android.provider.action.") -> Kind.SETTINGS
            p in MEDIA_PKGS || d.startsWith("vnd.youtube") || d.contains("youtube.com/watch") || d.contains("youtu.be/") || d.contains("spotify:") -> Kind.MEDIA
            a == "android.intent.action.SEND" || a == "android.intent.action.SENDTO" || d.startsWith("smsto:") || d.startsWith("sms:") || d.startsWith("mailto:") -> Kind.COMPOSE
            else -> Kind.OPEN_APP
        }
    }

    /** Pop-up window bounds: centred, 70 % wide × 55 % tall (Samsung pop-up view honours this only when freeform is allowed). */
    fun popupBounds(w: Int, h: Int): IntArray {
        val bw = (w * 0.7f).toInt(); val bh = (h * 0.55f).toInt()
        val l = (w - bw) / 2; val t = (h - bh) / 2
        return intArrayOf(l, t, l + bw, t + bh)
    }

    /** What ISHA says when it ends. */
    fun doneLine(k: Kind, ok: Boolean): String = when {
        k == Kind.WA_SEND && ok -> "Bhej diya sir 😌"
        k == Kind.WA_SEND -> "Sir, send nahi ho paaya — WhatsApp mein message likha hua hai, bas send dabao."
        k.policy == Policy.CLOSE_AFTER && ok -> "Ho gaya sir. Aur bataiye?"
        else -> "Wapas aa gayi sir. Bataiye?"
    }
    fun stayLine(k: Kind): String = when (k) {
        Kind.COMPOSE -> "Sir, bas send dabao — phir “wapas aao” bolo, main yahin hoon."
        else -> "${k.label.replaceFirstChar { it.uppercase() }} chal raha hai sir — “wapas aao” bolo to Desk Buddy pe aa jaungi."
    }

    enum class State { IDLE, RUNNING, BACK }
    /** One running task: started → (signal | timeout for CLOSE_AFTER | "wapas aao" for any) → BACK. */
    class Run(val kind: Kind, val startedAt: Long) {
        var state = State.RUNNING; private set
        var ok = false; private set
        fun signal(ok: Boolean): Boolean { if (state != State.RUNNING) return false; this.ok = ok; state = State.BACK; return true }
        fun timedOut(now: Long): Boolean {
            if (state != State.RUNNING || kind.policy != Policy.CLOSE_AFTER || now - startedAt < kind.timeoutMs) return false
            ok = kind != Kind.WA_SEND; state = State.BACK; return true
        }
        fun back(): Boolean { if (state != State.RUNNING) return false; ok = true; state = State.BACK; return true }
    }

    /** "wapas aao", "desk buddy pe wapas aao", "buddy pe aao", "वापस आओ" — only acted on while the buddy screen exists. No regex braces. */
    private val RETURN_RX = Regex("^(?:(?:hey\\s+)?(?:edith|isha|jarvis|friday)\\s+)?(?:(?:desk\\s*buddy|buddy|डेस्क\\s*बडी|बडी)\\s+(?:pe|par|mein|me|पे|पर)\\s+)?(?:wapas|vapas|waapas|वापस)\\s+(?:aao|aa jao|aaja|aa ja|chalo|aajao|आओ|आ जाओ|चलो)(?:\\s+(?:na|please|sir))?$")
    fun isReturn(raw: String): Boolean = RETURN_RX.matches(DeskBuddyVoice.norm(raw))
}

/**
 * v1.66 ISHA edge glow (Nishant 2:25 PM: "jab ISHA activate ho to phone ke corners par purple lights glow ho"): purple light along the screen edges,
 * strongest at the 4 rounded corners, ONLY for ISHA, only while she is active (listening / thinking / speaking). Fades in ~250 ms, breathes while
 * listening, shimmers (rotating gradient) while thinking, pulses with her voice while speaking, fades out and is REMOVED when she goes idle. Pure.
 */
object IshaGlow {
    enum class Mode { OFF, LISTEN, THINK, SPEAK }
    const val FADE_IN_MS = 250L
    const val FADE_OUT_MS = 350L
    /** What the glow should be for this persona / voice state / setting (the passive wake loop is NOT "active"). */
    fun mode(persona: String, st: JState, enabled: Boolean): Mode = when {
        !enabled || persona != Persona.EDITH -> Mode.OFF
        st == JState.LISTENING -> Mode.LISTEN
        st == JState.THINKING -> Mode.THINK
        st == JState.SPEAKING -> Mode.SPEAK
        else -> Mode.OFF
    }
    /** Show / fade / remove: one instance tracks the fade level so the overlay is added on the way up and removed at 0. */
    class Fader {
        var mode = Mode.OFF; private set
        var level = 0f; private set
        private var last = 0L
        var attached = false; private set
        fun set(m: Mode, now: Long) { if (m != Mode.OFF) attached = true; mode = m; if (last == 0L) last = now }
        /** Advance; returns false once it faded out completely (the overlay must be removed). */
        fun step(now: Long): Boolean {
            val dt = (now - last).coerceIn(0L, 100L); last = now
            level = if (mode == Mode.OFF) (level - dt.toFloat() / FADE_OUT_MS).coerceAtLeast(0f) else (level + dt.toFloat() / FADE_IN_MS).coerceAtMost(1f)
            if (mode == Mode.OFF && level <= 0f) { attached = false; last = 0L }
            return attached
        }
    }
    /** Brightness 0..1 for this frame. */
    fun intensity(m: Mode, t: Long, voice: Float): Float = when (m) {
        Mode.OFF -> 0f
        Mode.LISTEN -> 0.62f + 0.28f * sin(t / 520.0).toFloat()          // slow breathing
        Mode.THINK -> 0.75f + 0.15f * sin(t / 180.0).toFloat()           // with a rotating shimmer (angle below)
        Mode.SPEAK -> (0.45f + 0.6f * voice).coerceIn(0.4f, 1f)            // pulses with her voice
    }
    fun angle(m: Mode, t: Long): Float = if (m == Mode.THINK) ((t * 0.36f) % 360f) else ((t * 0.04f) % 360f)
}
