package com.nishant.jarvis

import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.util.Locale
import kotlin.math.*

/** v1.19 Trip Planner: pure logic (parser, route maths, costs, day plan, links, WhatsApp text). No Android, no network. */
enum class TripMode(val label: String, val emoji: String) {
    OWN_BIKE("Apni bike", "🏍️"), OWN_CAR("Apni car", "🚗"),
    RENT_SCOOTY("Kiraye ki scooty", "🛵"), RENT_BIKE("Kiraye ki bike", "🏍️"), RENT_CAR("Kiraye ki car", "🚙"), RENT_ANY("Kiraye ki gaadi", "🔑"),
    BUS("Bus", "🚌"), TRAIN("Train", "🚆"), FLIGHT("Flight", "✈️");
    val road get() = this in ROAD
    val twoWheeler get() = this == OWN_BIKE || this == RENT_SCOOTY || this == RENT_BIKE
    val rental get() = this == RENT_SCOOTY || this == RENT_BIKE || this == RENT_CAR || this == RENT_ANY
    val publicTransport get() = this == BUS || this == TRAIN || this == FLIGHT
    companion object { private val ROAD = setOf(OWN_BIKE, OWN_CAR, RENT_SCOOTY, RENT_BIKE, RENT_CAR, RENT_ANY) }
}

data class TripRequest(val from: String? = null, val to: String? = null, val days: Int? = null, val budget: Int? = null,
                       val people: Int = 1, val mode: TripMode? = null, val startOffsetDays: Int = 1, val peopleGuessed: Boolean = true) {
    fun toJson(): JSONObject = JSONObject().put("from", from ?: "").put("to", to ?: "").put("days", days ?: 0).put("budget", budget ?: 0)
        .put("people", people).put("mode", mode?.name ?: "").put("start", startOffsetDays)
    companion object {
        fun fromJson(o: JSONObject) = TripRequest(o.optString("from").ifBlank { null }, o.optString("to").ifBlank { null },
            o.optInt("days").takeIf { it > 0 }, o.optInt("budget").takeIf { it > 0 }, o.optInt("people", 1).coerceAtLeast(1),
            o.optString("mode").takeIf { it.isNotBlank() }?.let { n -> TripMode.values().firstOrNull { it.name == n } }, o.optInt("start", 1), false)
    }
}

/** [question] = the ONE short thing still needed (null = ready to plan). */
data class TripParse(val req: TripRequest, val question: String?, val field: String?)

object TripParser {
    private val NUM_WORDS = mapOf("ek" to 1, "one" to 1, "do" to 2, "two" to 2, "teen" to 3, "three" to 3, "char" to 4, "chaar" to 4, "four" to 4,
        "paanch" to 5, "panch" to 5, "five" to 5, "chhe" to 6, "che" to 6, "six" to 6, "saat" to 7, "seven" to 7, "aath" to 8, "eight" to 8, "nau" to 9, "das" to 10, "ten" to 10)
    private const val NUM = "(\\d{1,2}|ek|one|do|two|teen|three|chaa?r|four|paa?nch|five|chhe|che|six|saat|seven|aath|eight|nau|das|ten)"
    private fun n(s: String): Int? = s.toIntOrNull() ?: NUM_WORDS[s]

    private val RENT = "(?:kiraye|kiraya|kiraaye|kirye|kiraye|kirae|kiray|rent|rental|rented|hire|hired|self\\s*drive)"
    private val TRIP_WORDS = Regex("(?i)\\b(?:trip|tour|yatra|safar|ghumne|ghoomne|ghumna|ride|road\\s*trip|vacation|holiday|outing)\\b")
    private val GO_WORDS = Regex("(?i)\\b(?:jana|jaana|jaane|jaunga|jaenge|jayenge|chalna|chalenge|nikalna|pahunchna)\\b(?:\\s+(?:hai|h|he|chahta|chahte|tha))?")
    private val PLAN_WORDS = Regex("(?i)\\b(?:plan|planner|planning|itinerary|route)\\b")
    private val MODE_WORDS = Regex("(?i)\\b(?:bike|motorcycle|bullet|scooty|scooter|activa|car|gaadi|gadi|bus|train|flight|$RENT)\\b")

    /** A trip ask needs a destination-ish structure AND (a trip/go word with a plan/mode word, or "trip planner"). "trip kaise plan karu" stays a general question. */
    fun isTripRequest(text: String): Boolean {
        val t = text.lowercase(Locale.ROOT)
        if (Regex("\\btrip\\s*planner\\b").containsMatchIn(t)) return true
        // v1.62: "kaise jaun" asks for the way, it is not a question about trips
        if (Regex("\\b(?:kaise|kese|how|kyu|kyon|why|kya hota)\\b").containsMatchIn(t.replace(Regex("\\b(?:kaise|kese)\\s+(?:jaun|jau|jaau|jaaun|jaye|jaaye|jayen|pahunchu|pahuchu)\\b"), " "))) return false
        val trip = TRIP_WORDS.containsMatchIn(t); val go = GO_WORDS.containsMatchIn(t)
        val plan = PLAN_WORDS.containsMatchIn(t) && Regex("\\b(?:plan|route|itinerary)\\s*(?:kar|karo|kardo|kar do|kar de|bana|banao|bana do|bata|batao|chahiye|de|do)\\b|\\bplan\\b").containsMatchIn(t)
        val mode = MODE_WORDS.containsMatchIn(t)
        val hasDays = Regex("\\b$NUM\\s*(?:din|day|days|dino|raat|night|nights)\\b").containsMatchIn(t)
        if ((trip && (plan || mode || hasDays)) || (go && (mode || (plan && hasDays))) || (mode && hasDays)) return true
        return loose(t, go)
    }

    // v1.62 (his Nov 2 "trip wala feature bhi nahi ho raha"): "goa ki trip", "Delhi se Jaipur trip", "goa jana hai", "mujhe manali ghumne jana hai",
    // "trip pe chalna hai", "goa ka plan banao" are trips too. "X se Y ka rasta" without a trip word stays Earth navigation.
    private val LOOSE_TRIP = Regex("\\b(?:trip|trips|tour|yatra|safar|ghumne|ghoomne|ghumna|ghoomna|ghumane|road\\s*trip|vacation|holiday|outing)\\b")
    private val NOT_TRIP = Regex("\\b(?:youtube|vlog|video|videos|reel|reels|song|songs|gaana|gana|photo|image|wallpaper|movie|film|pdf|reminder|alarm|rasta|raasta|route|direction|directions|kholo|khol|open|dikhao|list|purane|purani|saved)\\b")
    private val SOFT_GO = Regex("\\b(?:chalein|chale|chalo|chalte|chalna|chaloge|jayein|jaate|nikalte|nikalna|ghumne|ghumna)\\b")
    /** A place JARVIS knows without the internet (Earth's gazetteer) — a bare "X jana hai" needs one so "office jana hai" stays chat. */
    fun knownPlace(p: String?): Boolean = p != null && p.lowercase(Locale.ROOT).let { s -> s in EarthIntent.PLACES || s.split(" ").all { it in EarthIntent.PLACES } }
    private fun loose(t: String, go: Boolean): Boolean {
        if (NOT_TRIP.containsMatchIn(t)) return false
        val trip = LOOSE_TRIP.containsMatchIn(t)
        val plan = Regex("\\b(?:plan|planning|itinerary)\\b").containsMatchIn(t)
        if (!trip && !go && !plan) return false
        val r = places(t)
        val to = r.second
        if (to == null) return trip && (go || SOFT_GO.containsMatchIn(t) || plan || Regex("\\b(?:trip|tour)\\s+(?:pe|par)\\b").containsMatchIn(t))
        if (trip) return true
        if (go && r.first != null) return knownPlace(r.first) || knownPlace(to)
        return knownPlace(to)
    }

    fun mode(t: String): TripMode? {
        val s = t.lowercase(Locale.ROOT)
        val rent = Regex("\\b$RENT\\b|\\bzoomcar\\b|\\bon rent\\b").containsMatchIn(s)
        if (rent) return when {
            Regex("\\b(?:scooty|scooter|activa|jupiter)\\b").containsMatchIn(s) -> TripMode.RENT_SCOOTY
            Regex("\\b(?:bike|motorcycle|bullet|royal enfield|himalayan|classic 350)\\b").containsMatchIn(s) -> TripMode.RENT_BIKE
            Regex("\\b(?:car|cab|taxi|suv|innova|swift)\\b").containsMatchIn(s) -> TripMode.RENT_CAR
            else -> TripMode.RENT_ANY
        }
        return when {
            Regex("\\b(?:flight|plane|aeroplane|hawai jahaj|udd ke|air)\\s*(?:se|by|me|mein)?\\b").containsMatchIn(s) && Regex("\\b(?:flight|plane|aeroplane|hawai jahaj)\\b").containsMatchIn(s) -> TripMode.FLIGHT
            Regex("\\b(?:train|rail|railway|tren)\\b").containsMatchIn(s) -> TripMode.TRAIN
            Regex("\\b(?:bus|volvo|roadways)\\b").containsMatchIn(s) -> TripMode.BUS
            Regex("\\b(?:cab|taxi)\\b").containsMatchIn(s) -> TripMode.RENT_CAR
            Regex("\\b(?:bike|motorcycle|motorbike|bullet|scooty|scooter|activa|splendor|pulsar)\\b").containsMatchIn(s) -> TripMode.OWN_BIKE
            Regex("\\b(?:car|gaadi|gadi|suv)\\b").containsMatchIn(s) -> TripMode.OWN_CAR
            else -> null
        }
    }

    private fun days(s: String): Int? {
        Regex("\\b$NUM\\s*(?:din|day|days|dino|dinon|dinn)\\b").find(s)?.let { return n(it.groupValues[1]) }
        Regex("\\b$NUM\\s*(?:raat|night|nights|raaten)\\b").find(s)?.let { return n(it.groupValues[1])?.plus(1) }
        Regex("\\b$NUM\\s*(?:hafte|hafta|week|weeks)\\b").find(s)?.let { return n(it.groupValues[1])?.times(7) }
        if (Regex("\\b(?:weekend)\\b").containsMatchIn(s)) return 2
        if (Regex("\\b(?:ek hafte|one week|hafte bhar)\\b").containsMatchIn(s)) return 7
        return null
    }

    private fun budget(s: String): Int? {
        fun amt(num: String, unit: String?): Int? {
            val v = num.replace(",", "").toDoubleOrNull() ?: return null
            val mul = when (unit?.trim()?.lowercase(Locale.ROOT)) { "k", "hazar", "hazaar", "hajar", "thousand", "hzr" -> 1000.0; "lakh", "lac", "l" -> 100000.0; else -> 1.0 }
            return (v * mul).roundToInt().takeIf { it in 100..10_000_000 }
        }
        val unit = "(k|hazar|hazaar|hajar|hzr|thousand|lakh|lac)?"
        Regex("(?:budget|bajat|kharcha|under|andar|max)\\s*(?:hai|ka|ki|of|is|=|:|rs\\.?|₹|inr)?\\s*(?:rs\\.?|₹)?\\s*([\\d,.]+)\\s*$unit").find(s)?.let { m -> amt(m.groupValues[1], m.groupValues[2])?.let { return it } }
        Regex("(?:rs\\.?|₹|inr)\\s*([\\d,.]+)\\s*$unit").find(s)?.let { m -> amt(m.groupValues[1], m.groupValues[2])?.let { return it } }
        Regex("\\b([\\d,.]+)\\s*(k|hazar|hazaar|hajar|hzr|thousand|lakh|lac)\\b").find(s)?.let { m -> amt(m.groupValues[1], m.groupValues[2])?.let { return it } }
        Regex("\\b([\\d,.]+)\\s*(?:rs|rupees|rupaye|rupay|rupaiye|rupee|ka budget|budget)\\b").find(s)?.let { m -> amt(m.groupValues[1], null)?.let { return it } }
        // a bare 4-6 digit number that is not a day count
        Regex("(?<![\\d.])(\\d{4,6})(?![\\d.])").find(s)?.let { m -> amt(m.groupValues[1], null)?.let { return it } }
        return null
    }

    private fun people(s: String): Pair<Int, Boolean>? {
        Regex("\\b$NUM\\s*(?:log|logo|logon|people|persons|person|log hain|jan|jane|janey|members|bande|friends|dost|doston|dosto|ladke|ladkiyan)\\b").find(s)?.let { m -> n(m.groupValues[1])?.let { return it.coerceIn(1, 30) to false } }
        Regex("\\bhum\\s*$NUM\\b").find(s)?.let { m -> n(m.groupValues[1])?.let { return it.coerceIn(1, 30) to false } }
        if (Regex("\\b(?:akela|akele|solo|alone|sirf main|bas main)\\b").containsMatchIn(s)) return 1 to false
        if (Regex("\\b(?:couple|wife|biwi|gf|girlfriend|bf|husband|pati|patni)\\b").containsMatchIn(s)) return 2 to false
        if (Regex("\\b(?:dost ke saath|dosto ke saath|doston ke sath|dosto ke sath|friends ke saath|family ke saath|family)\\b").containsMatchIn(s)) return 2 to true
        return null
    }

    private fun start(s: String): Int? = when {
        Regex("\\b(?:aaj|today|abhi)\\b").containsMatchIn(s) -> 0
        Regex("\\b(?:parso|parson|day after tomorrow)\\b").containsMatchIn(s) -> 2
        Regex("\\b(?:kal|tomorrow)\\b").containsMatchIn(s) -> 1
        Regex("\\b(?:agle hafte|next week)\\b").containsMatchIn(s) -> 7
        else -> null
    }

    private val STRIP = listOf(
        // mode phrases
        "\\b(?:apni|apne|meri|mere|khud ki|khud ke)?\\s*(?:$RENT)\\s*(?:ki|ke|ka|wali|wala|pe|par|per|se)?\\s*(?:scooty|scooter|activa|bike|motorcycle|bullet|car|cab|taxi|gaadi|gadi)?\\s*(?:pe|par|per|se|leke|le ke|lekar|me|mein)?",
        "\\b(?:apni|apne|meri|mere|khud ki)?\\s*(?:royal enfield|bullet|bike|motorcycle|motorbike|scooty|scooter|activa|car|gaadi|gadi|bus|train|flight|plane|cab|taxi|volvo)\\s*(?:se|pe|par|me|mein|by|leke|le ke|lekar)",
        "\\bby\\s+(?:bike|car|bus|train|flight|road)\\b", "\\b(?:on|via)\\s+(?:bike|rent)\\b",
        "\\b$NUM\\s*(?:din|day|days|dino|dinon|raat|night|nights|hafte|hafta|week|weeks)\\b(?:\\s*(?:ka|ki|ke|for))?",
        "(?:budget|bajat|kharcha|under|max)\\s*(?:hai|ka|ki|of|is|=|:)?\\s*(?:rs\\.?|₹|inr)?\\s*[\\d,.]+\\s*(?:k|hazar|hazaar|hajar|thousand|lakh|lac|rs|rupees|rupaye)?\\b",
        "(?:rs\\.?|₹|inr)\\s*[\\d,.]+\\s*(?:k|hazar|lakh)?", "\\b[\\d,.]+\\s*(?:k|hazar|hazaar|hajar|thousand|lakh|lac|rs|rupees|rupaye|rupay)\\b(?:\\s*(?:ka|ki|me|mein))?(?:\\s*budget)?", "(?<![\\d.])\\d{4,6}(?![\\d.])(?:\\s*(?:ka|ki|me|mein))?(?:\\s*budget)?",
        "\\b$NUM\\s*(?:log|logo|logon|people|persons|person|jan|jane|members|bande|friends|dost|doston|dosto)\\b", "\\bhum\\s*$NUM\\b",
        "\\b(?:dost|dosto|doston|friends|family|wife|biwi|gf|girlfriend)\\s*(?:ke|ki)?\\s*(?:saath|sath|sang)\\b", "\\b(?:akela|akele|solo|alone)\\b",
        "\\b(?:budget|bajat)\\b", "\\b(?:bike|car|bus|train|flight|plane|scooty|scooter|gaadi|gadi|cab|taxi|bullet|volvo)\\b", "\\b(?:aaj|kal|parso|parson|tomorrow|today|agle hafte|next week|is weekend|weekend)\\b(?:\\s*(?:se|ko|pe))?"
    ).map { Regex("(?i)$it") }
    private val FILLER = Regex("(?i)\\b(?:hey|ok|jarvis|friday|edith|bhai|yaar|please|plz|pls|mujhe|mujhko|muje|hume|humein|humko|hamein|ek|a|an|the|mera|meri|mere|apna|liye|lie|for|me|mein|wala|wali|acha|accha|sa|si|ab)\\b")
    private val TAIL = Regex("(?i)\\s*\\b(?:ka|ki|ke|ko|tak|chalo|chalte|ghumne|ghoomne|ghumna|ghum)\\s*$")

    private fun place(raw: String?): String? {
        if (raw == null) return null
        var p = raw.replace(FILLER, " ").replace(Regex("[^\\p{L}\\s.'-]"), " ").replace(Regex("\\s+"), " ").trim()
        repeat(3) { p = p.replace(TAIL, "").trim() }
        p = p.replace(Regex("(?i)^(?:se|to|from|tak|ka|ki|ke)\\s+"), "").trim()
        if (p.length < 2 || p.split(" ").size > 4) return null
        if (Regex("(?i)^(?:trip|plan|kar|karo|jana|jaana|hai|tour|route|kahin|kahi|kahi bhi|ghumne|safar|yatra|bana|banao|chalna|chalein|chale|chalo|chalte|nikalna|ghumna|ghoomna|ghoomne|jaenge|jayenge|jaunga|pe|par|wala|feature|map|naksha)$").matches(p)) return null
        if (Regex("(?i)\\b(?:chalna|chalein|chalo|nikalna|ghumna|jaunga|jayenge|feature|wala|wali|kholo|dikhao)\\b").containsMatchIn(p)) return null
        if (Regex("(?i)\\b(?:hai|tha|thi|ho|hua|gaya|gayi|raha|rahi|kharab|nahi|kya|kaise|kab|kyu|chal|kar|karo|chahiye|sikhna|seekhna|lena|leni|bech|bechna|kharidna|price|rate|ghar|home|office|school|college|tuition|market|bazaar|bazar|dukaan|station|airport)\\b").containsMatchIn(p)) return null
        return p.split(" ").joinToString(" ") { w -> w.replaceFirstChar { it.titlecase(Locale.ROOT) } }
    }

    private fun places(s0: String): Pair<String?, String?> {
        var s = " " + s0.lowercase(Locale.ROOT) + " "
        STRIP.forEach { s = s.replace(it, " ") }
        s = s.replace(Regex("[,.!?;]"), " ").replace(Regex("\\s+"), " ").trim()
        val end = "(?:\\s+(?:tak|ka|ki|ke|trip|tour|jana|jaana|jaane|ghumne|ghumna|chalna|chalein|plan|route|safar|yatra|ride)\\b.*|$)"
        Regex("(?:from|se shuru)\\s+(.+?)\\s+(?:to|tak)\\s+(.+?)$end").find(s)?.let { return place(it.groupValues[1]) to place(it.groupValues[2]) }
        Regex("^(.+?)\\s*(?:→|->|=>|\\bto\\b)\\s*(.+?)$end").find(s)?.let { return place(it.groupValues[1]) to place(it.groupValues[2]) }
        Regex("^(.+?)\\s+se\\s+(.+?)$end").find(s)?.let { m ->
            val a = place(m.groupValues[1]); val b = place(m.groupValues[2]); if (b != null) return a to b }
        Regex("(?:trip|tour|ride|safar|yatra)\\s+(?:to|for)\\s+(.+?)(?:\\s+(?:plan|kar|karo|bana|banao)\\b.*|$)").find(s)?.let { return null to place(it.groupValues[1]) }
        Regex("^(?:plan|route)?\\s*(?:kar|karo|bana|banao)?\\s*(.+?)\\s+(?:ka|ki|ke)?\\s*(?:trip|tour|ride|safar|yatra|jana|jaana|jaane|ghumne|ghoomne|ghumna|ghoomna|chalna|chalein|chalenge|nikalna|jaunga|jayenge|route|plan)\\b").find(s)?.let { return null to place(it.groupValues[1]) }
        Regex("(?:trip|tour|plan)\\s+(?:kar|karo|bana|banao|bana do)?\\s*(.+?)$").find(s)?.let { m -> place(m.groupValues[1])?.let { return null to it } }
        // bare destination left after stripping mode/days/budget ("Udaipur", "Leh Ladakh")
        val rest = s.replace(Regex("\\b(?:trip|tour|planner|plan|kar|karo|kardo|bana|banao|bana do|jana|jaana|hai|route|batao|bata|chahiye|de|do|leke|le ke|se|pe|par)\\b"), " ").replace(Regex("\\s+"), " ").trim()
        if (rest.isNotBlank() && rest.split(" ").size <= 3) return null to place(rest)
        return null to null
    }

    fun parse(text: String): TripParse {
        val s = text.lowercase(Locale.ROOT).replace("’", "'")
        val (from, to) = places(s)
        val ppl = people(s)
        val req = TripRequest(from = from, to = to, days = days(s), budget = budget(s), people = ppl?.first ?: 1, mode = mode(s),
            startOffsetDays = start(s) ?: 1, peopleGuessed = ppl?.second ?: true)
        return check(req)
    }

    fun check(req: TripRequest): TripParse = when {
        req.to == null -> TripParse(req, "Kahan jaana hai? Jaise: Manali, Jaipur, Goa", "to")
        req.mode == null -> TripParse(req, "Kaise jaoge: apni bike, apni car, kiraye ki gaadi, ya bus/train/flight?", "mode")
        req.mode == TripMode.RENT_ANY -> TripParse(req, "Kiraye pe kya loge: scooty, bike ya car?", "mode")
        req.days == null -> TripParse(req, "Kitne din ka trip hai?", "days")
        else -> TripParse(req, null, null)
    }

    /** v1.62 "never block on the form": only the destination is a must. Mode = his last trip's (else apni bike), "kiraye ki gaadi" = kiraye ki bike,
     *  days are worked out from the real route by the planner ([TripDays.autoDays]). */
    fun withDefaults(req: TripRequest, lastMode: TripMode?): TripRequest = req.copy(mode = when {
        req.mode == null -> lastMode?.takeIf { it != TripMode.RENT_ANY } ?: TripMode.OWN_BIKE
        req.mode == TripMode.RENT_ANY -> TripMode.RENT_BIKE
        else -> req.mode })
    fun quick(req: TripRequest, lastMode: TripMode?): TripParse =
        if (req.to == null) TripParse(req, "Kahan jaana hai? Jaise Manali, Jaipur ya Goa.", "to") else TripParse(withDefaults(req, lastMode), null, null)
    /** The one line JARVIS says about what it assumed ("Bike maan ke plan bana raha hoon — car se chahiye to bolo 'car se'"). */
    fun assumedLine(asked: TripRequest, used: TripRequest): String? {
        val parts = ArrayList<String>()
        if (asked.mode == null || asked.mode == TripMode.RENT_ANY) parts.add("${used.mode?.label ?: "Apni bike"} maan ke")
        if (asked.days == null) parts.add("din raste ke hisaab se")
        if (parts.isEmpty()) return null
        val other = if (used.mode?.twoWheeler == true) "car se" else "bike se"
        return parts.joinToString(", ") + " plan bana raha hoon. Badalna ho to bolo \"$other\" ya \"4 din\"."
    }

    /** Merge his answer to the one question into the earlier partial request. */
    fun merge(prev: TripRequest, answer: String, field: String?): TripParse {
        val a = answer.lowercase(Locale.ROOT).trim()
        val p = parse(answer).req
        var r = prev.copy(
            from = prev.from ?: p.from, to = prev.to ?: p.to, days = prev.days ?: p.days, budget = prev.budget ?: p.budget,
            people = if (prev.peopleGuessed && !p.peopleGuessed) p.people else prev.people, peopleGuessed = prev.peopleGuessed && p.peopleGuessed,
            mode = when {
                prev.mode == TripMode.RENT_ANY -> mode("kiraye $a").takeIf { it != TripMode.RENT_ANY } ?: prev.mode
                prev.mode == null -> p.mode
                else -> prev.mode
            })
        if (field == "to" && r.to == null) r = r.copy(to = place(a.replace(Regex("\\b(?:jana hai|jaana hai|jana|jaana|chalo)\\b"), " ")))
        if (field == "from" && r.from == null) r = r.copy(from = place(a))
        if (field == "days" && r.days == null) r = r.copy(days = Regex("^$NUM$").find(a)?.groupValues?.get(1)?.let { n(it) } ?: Regex("\\d{1,2}").find(a)?.value?.toIntOrNull())
        return check(r.copy(days = r.days?.coerceIn(1, 30)))
    }
}

data class LatLon(val lat: Double, val lon: Double) {
    override fun toString() = String.format(Locale.ROOT, "%.5f,%.5f", lat, lon)
}
data class Place(val name: String, val display: String, val at: LatLon)
data class RouteInfo(val km: Double, val osrmHours: Double, val line: List<LatLon>)
data class Poi(val kind: String, val name: String, val at: LatLon, val phone: String? = null, val tag: String = "")

object TripGeo {
    fun haversineKm(a: LatLon, b: LatLon): Double {
        val r = 6371.0; val dLat = Math.toRadians(b.lat - a.lat); val dLon = Math.toRadians(b.lon - a.lon)
        val h = sin(dLat / 2).pow(2) + cos(Math.toRadians(a.lat)) * cos(Math.toRadians(b.lat)) * sin(dLon / 2).pow(2)
        return 2 * r * asin(sqrt(h))
    }
    /** Point at [fraction] of the polyline's own length (0..1). */
    fun along(line: List<LatLon>, fraction: Double): LatLon {
        if (line.isEmpty()) return LatLon(0.0, 0.0)
        if (line.size == 1 || fraction <= 0) return line.first()
        val segs = line.zipWithNext { a, b -> haversineKm(a, b) }; val total = segs.sum()
        var want = total * fraction.coerceIn(0.0, 1.0)
        for ((i, d) in segs.withIndex()) {
            if (want <= d || i == segs.lastIndex) { val t = if (d == 0.0) 0.0 else (want / d).coerceIn(0.0, 1.0)
                return LatLon(line[i].lat + (line[i + 1].lat - line[i].lat) * t, line[i].lon + (line[i + 1].lon - line[i].lon) * t) }
            want -= d
        }
        return line.last()
    }
    fun downsample(line: List<LatLon>, max: Int = 400): List<LatLon> = if (line.size <= max) line else {
        val step = (line.size - 1).toDouble() / (max - 1); (0 until max).map { line[(it * step).roundToInt().coerceAtMost(line.lastIndex)] }
    }
}

/** Parsers for the saved responses of the free services (fixtures in unit tests). */
object TripParse2 {
    fun nominatim(json: String): Place? {
        val arr = JSONArray(json); if (arr.length() == 0) return null
        val o = arr.getJSONObject(0)
        val lat = o.optString("lat").toDoubleOrNull() ?: return null; val lon = o.optString("lon").toDoubleOrNull() ?: return null
        val display = o.optString("display_name")
        val name = o.optString("name").ifBlank { display.substringBefore(",") }
        return Place(name, display, LatLon(lat, lon))
    }
    fun nominatimReverse(json: String): String? = try {
        val o = JSONObject(json); val a = o.optJSONObject("address")
        listOf("town", "city", "village", "county", "state_district").firstNotNullOfOrNull { k -> a?.optString(k)?.takeIf { it.isNotBlank() } }
            ?: o.optString("name").ifBlank { null }
    } catch (_: Exception) { null }
    fun osrm(json: String): RouteInfo? {
        val o = JSONObject(json); if (o.optString("code") != "Ok") return null
        val r = o.optJSONArray("routes")?.optJSONObject(0) ?: return null
        val coords = r.optJSONObject("geometry")?.optJSONArray("coordinates") ?: JSONArray()
        val line = (0 until coords.length()).map { val p = coords.getJSONArray(it); LatLon(p.getDouble(1), p.getDouble(0)) }
        return RouteInfo(r.getDouble("distance") / 1000.0, r.getDouble("duration") / 3600.0, line)
    }
    fun overpass(json: String): List<Poi> {
        val els = JSONObject(json).optJSONArray("elements") ?: return emptyList()
        val out = ArrayList<Poi>()
        for (i in 0 until els.length()) {
            val e = els.getJSONObject(i); val t = e.optJSONObject("tags") ?: continue
            val lat = if (e.has("lat")) e.getDouble("lat") else e.optJSONObject("center")?.optDouble("lat") ?: continue
            val lon = if (e.has("lon")) e.getDouble("lon") else e.optJSONObject("center")?.optDouble("lon") ?: continue
            val amenity = t.optString("amenity"); val tourism = t.optString("tourism"); val shop = t.optString("shop")
            val kind = when {
                amenity == "fuel" -> "fuel"
                tourism in setOf("hotel", "guest_house", "hostel", "motel", "apartment") -> "stay"
                shop in setOf("motorcycle_rental", "car_rental", "scooter_rental") || amenity in setOf("car_rental", "motorcycle_rental", "scooter_rental") || shop == "rental" -> "rental"
                tourism in setOf("attraction", "viewpoint", "museum", "theme_park", "zoo") || t.has("historic") || t.optString("natural") in setOf("waterfall", "peak") -> "sight"
                amenity in setOf("restaurant", "cafe", "fast_food", "food_court") -> "food"
                else -> continue
            }
            val brand = t.optString("brand").ifBlank { t.optString("operator") }
            val name0 = t.optString("name:en").ifBlank { t.optString("name") }.ifBlank { brand }
            if (name0.isBlank() && kind != "fuel") continue
            val name = name0.ifBlank { "Petrol pump" }
            val phone = t.optString("phone").ifBlank { t.optString("contact:phone") }.ifBlank { null }?.substringBefore(";")?.trim()
            out.add(Poi(kind, name.take(60), LatLon(lat, lon), phone, tourism.ifBlank { amenity.ifBlank { shop } }))
        }
        return out.distinctBy { it.kind + it.name.lowercase(Locale.ROOT) + String.format(Locale.ROOT, "%.2f%.2f", it.at.lat, it.at.lon) }
    }
}

/** Editable money assumptions (Settings in the planner). All are "andaza", never live prices. */
data class TripRates(
    val petrol: Double = 100.0, val bikeKmpl: Double = 40.0, val carKmpl: Double = 15.0, val scootyKmpl: Double = 45.0, val rentBikeKmpl: Double = 35.0,
    val rentScooty: Int = 500, val rentBikeLow: Int = 800, val rentBikeHigh: Int = 1200, val rentCar: Int = 2500,
    val stayBudget: Int = 800, val stayMid: Int = 2000, val foodBudget: Int = 400, val foodMid: Int = 800, val entryPerDay: Int = 200,
    val carTollPerKm: Double = 1.5, val busPerKm: Double = 1.6, val trainPerKm: Double = 0.8, val localKmPerDay: Int = 30, val bikeKmh: Double = 45.0, val carKmh: Double = 55.0
) {
    fun toJson(): JSONObject = JSONObject().put("petrol", petrol).put("bikeKmpl", bikeKmpl).put("carKmpl", carKmpl).put("scootyKmpl", scootyKmpl)
        .put("rentScooty", rentScooty).put("rentBikeLow", rentBikeLow).put("rentBikeHigh", rentBikeHigh).put("rentCar", rentCar)
        .put("stayBudget", stayBudget).put("stayMid", stayMid).put("foodBudget", foodBudget).put("foodMid", foodMid).put("entryPerDay", entryPerDay)
    companion object {
        fun fromJson(o: JSONObject?): TripRates { val d = TripRates(); if (o == null) return d
            return d.copy(petrol = o.optDouble("petrol", d.petrol), bikeKmpl = o.optDouble("bikeKmpl", d.bikeKmpl), carKmpl = o.optDouble("carKmpl", d.carKmpl),
                scootyKmpl = o.optDouble("scootyKmpl", d.scootyKmpl), rentScooty = o.optInt("rentScooty", d.rentScooty), rentBikeLow = o.optInt("rentBikeLow", d.rentBikeLow),
                rentBikeHigh = o.optInt("rentBikeHigh", d.rentBikeHigh), rentCar = o.optInt("rentCar", d.rentCar), stayBudget = o.optInt("stayBudget", d.stayBudget),
                stayMid = o.optInt("stayMid", d.stayMid), foodBudget = o.optInt("foodBudget", d.foodBudget), foodMid = o.optInt("foodMid", d.foodMid), entryPerDay = o.optInt("entryPerDay", d.entryPerDay)) }
    }
}

data class CostLine(val label: String, val amount: Int, val note: String = "")
data class TripCost(val lines: List<CostLine>, val total: Int, val budget: Int?, val midStayExtra: Int, val excludesTravel: Boolean = false) {
    val over: Int get() = if (budget != null && total > budget) total - budget else 0
    fun warning(): String? = when {
        budget == null -> null
        total > budget -> "⚠️ Budget se ${TripMoney.rs(total - budget)} zyada (andaza ${TripMoney.rs(total)} vs budget ${TripMoney.rs(budget)}). Din kam karo, hostel/dorm lo, ya ek taraf bus/train."
        total > budget * 0.9 -> "🟡 Budget ke kareeb: ${TripMoney.rs(total)} / ${TripMoney.rs(budget)}. Thoda extra cash emergency ke liye rakho."
        else -> null
    }
    fun toJson(): JSONObject = JSONObject().put("total", total).put("budget", budget ?: 0).put("mid", midStayExtra).put("noTravel", excludesTravel)
        .put("lines", JSONArray().apply { lines.forEach { put(JSONObject().put("l", it.label).put("a", it.amount).put("n", it.note)) } })
    companion object {
        fun fromJson(o: JSONObject): TripCost { val a = o.optJSONArray("lines") ?: JSONArray()
            return TripCost((0 until a.length()).map { val x = a.getJSONObject(it); CostLine(x.optString("l"), x.optInt("a"), x.optString("n")) },
                o.optInt("total"), o.optInt("budget").takeIf { it > 0 }, o.optInt("mid"), o.optBoolean("noTravel")) }
    }
}

object TripMoney {
    /** Indian grouping: 1,23,456. */
    fun rs(v: Int): String { val neg = v < 0; val s = abs(v).toString()
        val out = if (s.length <= 3) s else { val last3 = s.takeLast(3); var rest = s.dropLast(3); val parts = ArrayList<String>()
            while (rest.length > 2) { parts.add(0, rest.takeLast(2)); rest = rest.dropLast(2) }; if (rest.isNotEmpty()) parts.add(0, rest); parts.joinToString(",") + "," + last3 }
        return (if (neg) "-₹" else "₹") + out }
}

object TripMath {
    /** Realistic Indian road time: bikes ~45 km/h avg, cars ~55 km/h (never faster than OSRM's free-flow estimate x1.1). Breaks every ~2 h. */
    fun rideHours(route: RouteInfo, mode: TripMode, rates: TripRates = TripRates()): Double {
        val speed = if (mode.twoWheeler) rates.bikeKmh else rates.carKmh
        val byAvg = route.km / speed
        return max(byAvg, route.osrmHours * (if (mode.twoWheeler) 1.15 else 1.05))
    }
    fun breaks(hours: Double): Int = max(0, ceil(hours / 2.0).toInt() - 1)
    fun breakMinutes(mode: TripMode) = if (mode.twoWheeler) 20 else 15
    fun totalHours(route: RouteInfo, mode: TripMode, rates: TripRates = TripRates()): Double { val h = rideHours(route, mode, rates); return h + breaks(h) * breakMinutes(mode) / 60.0 }
    fun vehicles(mode: TripMode, people: Int) = if (mode.twoWheeler) ceil(people / 2.0).toInt() else ceil(people / 5.0).toInt()
    fun maxDayHours(mode: TripMode, long: Boolean) = if (mode.twoWheeler) (if (long) 12.0 else 8.0) else (if (long) 13.0 else 10.0)
    fun hm(h: Double): String { val m = (h * 60).roundToInt(); return if (m < 60) "${m} min" else "${m / 60} ghante${if (m % 60 >= 5) " ${m % 60} min" else ""}" }

    fun cost(req: TripRequest, oneWayKm: Double, rates: TripRates = TripRates(), roundTrip: Boolean = true): TripCost {
        val mode = req.mode ?: TripMode.OWN_BIKE; val days = (req.days ?: 1).coerceAtLeast(1); val people = req.people.coerceAtLeast(1)
        val nights = max(days - 1, 0); val rooms = ceil(people / 2.0).toInt(); val lines = ArrayList<CostLine>()
        val roadKm = oneWayKm * (if (roundTrip) 2 else 1) + rates.localKmPerDay * max(days - 2, 0)
        var noTravel = false
        when {
            mode.road -> {
                val v = vehicles(mode, people)
                val kmpl = when (mode) { TripMode.OWN_BIKE -> rates.bikeKmpl; TripMode.RENT_SCOOTY -> rates.scootyKmpl; TripMode.RENT_BIKE -> rates.rentBikeKmpl; else -> rates.carKmpl }
                val litres = roadKm / kmpl * v
                lines.add(CostLine("⛽ Petrol", (litres * rates.petrol).roundToInt(),
                    "${roadKm.roundToInt()} km${if (v > 1) " × $v gaadi" else ""} ÷ ${kmpl.fmt()} km/l × ₹${rates.petrol.fmt()}/l = ${litres.roundToInt()} l"))
                if (mode.rental) {
                    val (rate, note) = when (mode) {
                        TripMode.RENT_SCOOTY -> rates.rentScooty to "₹${rates.rentScooty}/din"
                        TripMode.RENT_BIKE -> (rates.rentBikeLow + rates.rentBikeHigh) / 2 to "₹${rates.rentBikeLow}–${rates.rentBikeHigh}/din (beech ka liya)"
                        else -> rates.rentCar to "₹${rates.rentCar}/din, self-drive"
                    }
                    lines.add(CostLine("🔑 Kiraya (andaza)", rate * days * v, "$note × $days din${if (v > 1) " × $v" else ""}; security deposit alag, wapas milta hai"))
                }
                if (!mode.twoWheeler) lines.add(CostLine("🛣️ Toll (andaza)", (oneWayKm * (if (roundTrip) 2 else 1) * rates.carTollPerKm).roundToInt(), "≈₹${rates.carTollPerKm.fmt()}/km highway; bike par NH toll nahi"))
            }
            mode == TripMode.BUS -> lines.add(CostLine("🚌 Bus (andaza)", (oneWayKm * 2 * rates.busPerKm * people).roundToInt(), "≈₹${rates.busPerKm.fmt()}/km/insaan aana-jaana; live price redBus pe"))
            mode == TripMode.TRAIN -> lines.add(CostLine("🚆 Train (andaza)", (oneWayKm * 2 * rates.trainPerKm * people).roundToInt(), "sleeper/3E mix ≈₹${rates.trainPerKm.fmt()}/km; live price IRCTC pe"))
            else -> { noTravel = true; lines.add(CostLine("✈️ Flight", 0, "price live Google Flights pe dekho, total mein nahi joda")) }
        }
        val stay = rates.stayBudget * nights * rooms
        if (nights > 0) lines.add(CostLine("🛏️ Stay (budget)", stay, "₹${rates.stayBudget}/raat × $nights raat × $rooms room"))
        lines.add(CostLine("🍛 Khana", rates.foodBudget * days * people, "₹${rates.foodBudget}/din/insaan"))
        lines.add(CostLine("🎟️ Tickets/local", rates.entryPerDay * days * people, "₹${rates.entryPerDay}/din/insaan"))
        val total = lines.sumOf { it.amount }
        val midExtra = (rates.stayMid - rates.stayBudget) * nights * rooms + (rates.foodMid - rates.foodBudget) * days * people
        return TripCost(lines, total, req.budget, midExtra, noTravel)
    }
    private fun Double.fmt() = if (this % 1.0 == 0.0) this.toInt().toString() else String.format(Locale.ROOT, "%.1f", this)
}

data class DayPlan(val day: Int, val kind: String, val title: String, val km: Int = 0, val hours: Double = 0.0, val stop: LatLon? = null, var stopName: String = "", var weather: String = "", var notes: String = "") {
    fun toJson(): JSONObject = JSONObject().put("d", day).put("k", kind).put("t", title).put("km", km).put("h", hours).put("sn", stopName).put("w", weather).put("n", notes)
        .apply { if (stop != null) put("lat", stop.lat).put("lon", stop.lon) }
    companion object { fun fromJson(o: JSONObject) = DayPlan(o.optInt("d"), o.optString("k"), o.optString("t"), o.optInt("km"), o.optDouble("h", 0.0),
        if (o.has("lat")) LatLon(o.getDouble("lat"), o.getDouble("lon")) else null, o.optString("sn"), o.optString("w"), o.optString("n")) }
}

data class DaySplit(val days: List<DayPlan>, val legDays: Int, val warning: String?)

object TripDays {
    /** v1.62: days when he did not say: ride legs there and back + 1 day to explore (road), else 3; never more than 14. */
    fun autoDays(route: RouteInfo, mode: TripMode, rates: TripRates = TripRates()): Int {
        if (!mode.road) return 3
        val oneWay = TripMath.totalHours(route, mode, rates)
        val legs = max(1, ceil(oneWay / TripMath.maxDayHours(mode, false)).toInt())
        return (2 * legs + 1).coerceIn(2, 14)
    }
    /** Ride legs (split at night stops along the real road line), explore days at the destination, ride back. */
    fun split(req: TripRequest, from: String, to: String, route: RouteInfo, rates: TripRates = TripRates()): DaySplit {
        val mode = req.mode ?: TripMode.OWN_BIKE; val days = (req.days ?: 1).coerceAtLeast(1)
        val oneWay = TripMath.totalHours(route, mode, rates)
        var legDays = max(1, ceil(oneWay / TripMath.maxDayHours(mode, false)).toInt())
        var warn: String? = null
        if (2 * legDays > days) {
            val longLeg = max(1, ceil(oneWay / TripMath.maxDayHours(mode, true)).toInt())
            if (longLeg < legDays) { legDays = longLeg; warn = "Lambe din: roz ~${TripMath.hm(oneWay / legDays)} chalana padega. 1 din aur jodo to aaraam se hoga." }
        }
        val out = ArrayList<DayPlan>()
        fun leg(d: Int, k: Int, back: Boolean) {
            val f0 = (k - 1).toDouble() / legDays; val f1 = k.toDouble() / legDays
            val stop = if (back) TripGeo.along(route.line, 1 - f1) else TripGeo.along(route.line, f1)
            val last = k == legDays
            val title = if (back) (if (last) "Wapsi: $from pahuncho" else "Wapsi ka safar (part $k)") else (if (last) "$from → $to pahuncho" else "$from se nikal ke raste mein ruko (part $k)")
            out.add(DayPlan(d, if (back) "back" else "ride", title, (route.km * (f1 - f0)).roundToInt(), oneWay / legDays, stop, if (last) (if (back) from else to) else ""))
        }
        val explore = days - 2 * legDays
        if (explore >= 0) {
            var d = 1
            for (k in 1..legDays) leg(d++, k, false)
            for (e in 1..explore) out.add(DayPlan(d++, "explore", "$to ghumo (din $e)", stop = route.line.lastOrNull(), stopName = to))
            for (k in 1..legDays) leg(d++, k, true)
        } else {
            var d = 1
            val forward = min(legDays, days)
            for (k in 1..forward) leg(d++, k, false)
            val left = days - forward
            if (left > 0) out.add(DayPlan(d, "explore", "$to ghumo", stop = route.line.lastOrNull(), stopName = to))
            warn = "$days din mein ${req.mode?.label?.lowercase(Locale.ROOT) ?: "road"} se aana-jaana nahi ho payega (sirf jaane mein ~${TripMath.hm(oneWay)}). Kam se kam ${2 * legDays + 1} din rakho, ya wapsi bus/train se."
        }
        return DaySplit(out, legDays, warn)
    }
}

object TripLinks {
    private fun e(s: String) = URLEncoder.encode(s, "UTF-8")
    /** Google Maps directions (official URL API). Two-wheeler is not a URL travelmode, so driving + tip to tap the 🏍️ tab. */
    fun maps(origin: LatLon, dest: LatLon, waypoints: List<LatLon> = emptyList()): String =
        "https://www.google.com/maps/dir/?api=1&origin=${e(origin.toString())}&destination=${e(dest.toString())}" +
            (if (waypoints.isNotEmpty()) "&waypoints=" + e(waypoints.take(8).joinToString("|") { it.toString() }) else "") + "&travelmode=driving"
    fun place(p: LatLon, name: String? = null): String = "https://www.google.com/maps/search/?api=1&query=" + e(if (name != null) "$name ${p}" else p.toString())
    fun search(query: String, near: String): String = "https://www.google.com/maps/search/?api=1&query=" + e("$query near $near")
    fun slug(s: String) = s.lowercase(Locale.ROOT).replace(Regex("[^a-z0-9]+"), "-").trim('-')
    fun redbus(from: String, to: String) = "https://www.redbus.in/bus-tickets/${slug(from)}-to-${slug(to)}"
    fun trains(from: String, to: String) = "https://www.google.com/search?q=" + e("trains from $from to $to")
    const val IRCTC = "https://www.irctc.co.in/nget/train-search"
    fun flights(from: String, to: String, date: String?) = "https://www.google.com/travel/flights?q=" + e("Flights to $to from $from" + (date?.let { " on $it" } ?: ""))
    fun osmAttribution() = "© OpenStreetMap contributors"
}

object TripTips {
    private val HILLS = Regex("(?i)\\b(?:manali|shimla|leh|ladakh|spiti|kasol|mussoorie|nainital|rishikesh|darjeeling|gangtok|ooty|munnar|kodaikanal|kedarnath|badrinath|auli|chopta|dharamshala|mcleodganj|kullu|kaza|tawang|lansdowne|dalhousie|mount abu|coorg|sikkim|kashmir|srinagar|gulmarg|pahalgam|mukteshwar|almora|tirthan|jibhi|bir)\\b")
    fun hilly(to: String) = HILLS.containsMatchIn(to)
    fun safety(mode: TripMode, to: String): List<String> {
        val t = ArrayList<String>()
        if (mode.twoWheeler) t += listOf("ISI helmet dono ke liye (peeche wale ka bhi), riding gloves", "Har ~2 ghante / 90 km pe 15-20 min break; tank half hote hi petrol bharwa lo")
        if (mode.road) t += "Documents: DL, RC, insurance, PUC (DigiLocker mein bhi rakho)"
        if (mode.rental) t += listOf("Kiraye pe: original DL + ID, deposit ki receipt lo", "Gaadi lene se pehle chaaro taraf ki video banao, brake/tyre/light check karo, fuel level note karo")
        if (mode.road && hilly(to)) t += "Pahadi raste pe raat ko mat chalao, sunset se pehle ruk jao; utarte waqt engine brake/low gear"
        if (mode.road) t += "Raat 10 ke baad highway riding avoid karo; offline map download kar lo (network jaata hai)"
        if (mode.publicTransport) t += listOf("Ticket confirm/PNR screenshot rakho", "Station/bus stand 30-45 min pehle pahuncho")
        return t
    }
    fun packing(mode: TripMode, minTemp: Double?, maxTemp: Double?, rainPct: Int?, to: String): List<String> {
        val p = arrayListOf("Power bank + charger", "ID card, thoda cash (UPI har jagah nahi chalta)", "Basic dawai: ORS, paracetamol, band-aid")
        if ((minTemp ?: 99.0) < 10 || hilly(to)) p += listOf("Jacket + thermal, gloves, woolen cap", "Lip balm, cold cream")
        if ((rainPct ?: 0) >= 40) p += listOf("Raincoat (2-piece), bag ka rain cover", "Phone ke liye zip pouch")
        if ((maxTemp ?: 0.0) >= 32) p += listOf("Sunscreen, cap/scarf, sunglasses", "1-2 litre paani ki bottle")
        if (mode.twoWheeler) p += listOf("Bungee cord, puncture kit, chain lube", "Riding jacket/knee guard agar hai")
        if (mode.road && !mode.twoWheeler) p += "Car mein: spare tyre check, jack, first-aid box"
        return p
    }
}

/** ≤ max messages for a WhatsApp quick-reply, each ≤ chars; the last gets a trailing note if text was cut. */
object TripText {
    fun split(text: String, max: Int = 3, chars: Int = 900): List<String> {
        val out = ArrayList<String>(); var cur = StringBuilder()
        val blocks = text.trim().split("\n")
        for (raw in blocks) {
            var line = raw
            while (line.length > chars) { if (cur.isNotEmpty()) { out.add(cur.toString().trimEnd()); cur = StringBuilder() }; out.add(line.take(chars)); line = line.drop(chars) }
            if (cur.length + line.length + 1 > chars) { out.add(cur.toString().trimEnd()); cur = StringBuilder() }
            cur.append(line).append('\n')
        }
        if (cur.isNotBlank()) out.add(cur.toString().trimEnd())
        val clean = out.filter { it.isNotBlank() }
        if (clean.size <= max) return clean
        val note = "\n…baaki app mein: 🧭 Trip Planner › Meri Trips"
        val kept = clean.take(max).toMutableList()
        kept[max - 1] = kept[max - 1].take(chars - note.length).trimEnd() + note
        return kept
    }
}
