package com.nishant.jarvis

import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.abs
import kotlin.math.roundToLong

/** v1.19: free crypto (CoinGecko simple/price, no key) + currency (open.er-api.com, no key). 60 s cache, "as of HH:MM" in IST. */
object MarketRates {
    const val CG = "https://api.coingecko.com/api/v3/simple/price"
    const val ER = "https://open.er-api.com/v6/latest/USD"
    val COINS = linkedMapOf("bitcoin" to Triple("Bitcoin", "₿", listOf("bitcoin", "btc", "bit coin")), "ethereum" to Triple("Ethereum", "Ξ", listOf("ethereum", "eth", "ether")),
        "dogecoin" to Triple("Dogecoin", "🐕", listOf("dogecoin", "doge", "doge coin")), "solana" to Triple("Solana", "◎", listOf("solana")),
        "tether" to Triple("Tether USDT", "💲", listOf("usdt", "tether")), "binancecoin" to Triple("BNB", "🟡", listOf("bnb", "binance coin")),
        "ripple" to Triple("XRP", "✕", listOf("xrp", "ripple")), "cardano" to Triple("Cardano", "₳", listOf("cardano")), "shiba-inu" to Triple("Shiba Inu", "🐶", listOf("shiba", "shib")))
    val CURRENCIES = linkedMapOf("USD" to listOf("dollar", "usd", "doller", "dolar", "\\$"), "EUR" to listOf("euro", "eur"), "GBP" to listOf("pound", "gbp", "british pound"),
        "AED" to listOf("dirham", "aed", "dubai"), "SAR" to listOf("riyal", "sar", "saudi"), "JPY" to listOf("yen", "jpy"), "CAD" to listOf("canadian dollar", "cad"),
        "AUD" to listOf("australian dollar", "aud"), "SGD" to listOf("singapore dollar", "sgd"), "CNY" to listOf("yuan", "cny", "rmb"), "NPR" to listOf("nepali rupee", "npr"),
        "RUB" to listOf("ruble", "rouble", "rub"), "KWD" to listOf("kuwaiti dinar", "kwd", "dinar"))
    private val RATE_WORDS = Regex("(?i)\\b(?:rate|rates|price|prices|kitne|kitna|kitni|kya chal raha|bhav|bhaav|daam|value|keemat|kimat|in inr|in rupees|to inr|rupaye|rupay|rupees|inr|aaj ka|abhi ka|live)\\b")
    private fun has(s: String, alias: String) = Regex("(?i)(?:^|[^a-z])${alias}(?:[^a-z]|$)").containsMatchIn(s)

    fun coins(q: String): List<String> = COINS.filter { (_, v) -> v.third.any { has(q, Regex.escape(it)) } }.keys.toList()
        .ifEmpty { if (Regex("(?i)\\bcrypto\\b").containsMatchIn(q)) listOf("bitcoin", "ethereum", "dogecoin") else emptyList() }
    fun currencies(q: String): List<String> {
        val s = q.lowercase(Locale.ROOT)
        val found = CURRENCIES.filter { (code, aliases) -> aliases.any { if (it == "\\$") s.contains("$") else has(s, Regex.escape(it)) } && !(code == "USD" && Regex("(?i)(?:canadian|australian|singapore) dollar").containsMatchIn(s) && !Regex("(?i)\\bus dollar|\\busd\\b").containsMatchIn(s)) }.keys.toList()
        return found.ifEmpty { if (Regex("(?i)\\b(?:currency|exchange rate|forex)\\b").containsMatchIn(s)) listOf("USD", "EUR", "GBP", "AED") else emptyList() }
    }
    fun query(q: String): Boolean {
        val s = q.lowercase(Locale.ROOT)
        if (Regex("\\b(?:kya hai|kya hota|kaise|explain|samjhao|kaise kharide|invest kaise)\\b").containsMatchIn(s) && !Regex("\\b(?:rate|price|kitne|kitna|bhav)\\b").containsMatchIn(s)) return false
        return (coins(s).isNotEmpty() || currencies(s).isNotEmpty()) && RATE_WORDS.containsMatchIn(s)
    }
    fun amount(q: String): Double? = Regex("(?<![\\d.])(\\d+(?:\\.\\d+)?)\\s*(?:\\$|usd|dollar|doller|euro|eur|pound|gbp|dirham|aed|riyal|yen|btc|bitcoin|eth)").find(q.lowercase(Locale.ROOT))?.groupValues?.get(1)?.toDoubleOrNull()?.takeIf { it > 0 && it != 1.0 }

    private val IST = TimeZone.getTimeZone("Asia/Kolkata")
    fun hhmm(epochSec: Long): String = SimpleDateFormat("HH:mm", Locale.ROOT).apply { timeZone = IST }.format(Date(epochSec * 1000))
    fun dayHhmm(epochSec: Long): String = SimpleDateFormat("d MMM HH:mm", Locale.ENGLISH).apply { timeZone = IST }.format(Date(epochSec * 1000))

    fun inr(v: Double): String = when {
        v >= 100 -> TripMoney.rs(v.roundToLong().toInt())
        v >= 1 -> "₹" + String.format(Locale.ROOT, "%.2f", v)
        else -> "₹" + String.format(Locale.ROOT, "%.4f", v)
    }
    fun usd(v: Double): String = if (v >= 100) "$" + String.format(Locale.US, "%,d", v.roundToLong()) else if (v >= 1) "$" + String.format(Locale.US, "%.2f", v) else "$" + String.format(Locale.US, "%.5f", v)

    data class Coin(val id: String, val inr: Double, val usd: Double, val change24h: Double?, val updated: Long)
    fun parseCoins(json: String): List<Coin> { val o = JSONObject(json)
        return o.keys().asSequence().mapNotNull { id -> val c = o.optJSONObject(id) ?: return@mapNotNull null
            if (!c.has("inr")) null else Coin(id, c.getDouble("inr"), c.optDouble("usd", Double.NaN), if (c.has("inr_24h_change")) c.getDouble("inr_24h_change") else null, c.optLong("last_updated_at")) }.toList() }
    data class Fx(val rates: Map<String, Double>, val updated: Long)
    fun parseFx(json: String): Fx? { val o = JSONObject(json); if (o.optString("result") != "success") return null
        val r = o.getJSONObject("rates"); return Fx(r.keys().asSequence().associateWith { r.getDouble(it) }, o.optLong("time_last_update_unix")) }
    /** Rupees for one unit of [code]: INR per USD ÷ code per USD. */
    fun inrPer(fx: Fx, code: String): Double? { val inr = fx.rates["INR"] ?: return null; val c = fx.rates[code] ?: return null; return if (c == 0.0) null else inr / c }

    fun formatCoins(list: List<Coin>, order: List<String>, qty: Double? = null): String = order.mapNotNull { id -> list.firstOrNull { it.id == id } }.joinToString("\n") { c ->
        val (name, sym, _) = COINS[c.id] ?: Triple(c.id, "🪙", emptyList())
        val ch = c.change24h?.let { " · 24h ${if (it >= 0) "▲" else "▼"}${String.format(Locale.ROOT, "%.2f", abs(it))}%" } ?: ""
        val q = if (qty != null) "\n   $qty ${name} = ${inr(c.inr * qty)}" else ""
        "$sym $name: ${inr(c.inr)}${if (!c.usd.isNaN()) " (${usd(c.usd)})" else ""}$ch$q"
    } + (list.maxOfOrNull { it.updated }?.takeIf { it > 0 }?.let { "\nas of ${hhmm(it)} IST · CoinGecko" } ?: "")
    fun formatFx(fx: Fx, codes: List<String>, qty: Double? = null): String = codes.mapNotNull { code -> inrPer(fx, code)?.let { v ->
        val flag = mapOf("USD" to "💵", "EUR" to "💶", "GBP" to "💷", "JPY" to "💴").getOrDefault(code, "💱")
        "$flag 1 $code = ${"₹" + String.format(Locale.ROOT, if (v >= 10) "%.2f" else "%.3f", v)}" + (if (qty != null) "\n   ${qty.toCleanString()} $code = ${inr(v * qty)}" else "") } }.joinToString("\n") +
        "\nas of ${dayHhmm(fx.updated)} IST · open.er-api.com (din mein 1 baar update; bank/app ka rate thoda alag hota hai)"
    private fun Double.toCleanString() = if (this % 1.0 == 0.0) this.toLong().toString() else this.toString()

    private val cache = HashMap<String, Pair<Long, String>>()
    @Synchronized private fun cached(url: String, get: (String) -> String, now: Long): String {
        cache[url]?.let { if (now - it.first < 60_000) return it.second }
        val body = get(url); cache[url] = now to body; return body
    }
    @Synchronized fun clearCache() = cache.clear()

    /** Blocking. Null = nothing rate-like in [q]; throws on network failure. */
    fun answer(q: String, get: (String) -> String = { Net.get(it) }, now: Long = System.currentTimeMillis()): String? {
        if (!query(q)) return null
        val coins = coins(q); val cur = currencies(q); val qty = amount(q)
        val parts = ArrayList<String>()
        if (coins.isNotEmpty()) {
            val url = "$CG?ids=${coins.joinToString(",")}&vs_currencies=inr,usd&include_24hr_change=true&include_last_updated_at=true"
            val list = parseCoins(cached(url, get, now)); if (list.isNotEmpty()) parts.add(formatCoins(list, coins, qty))
        }
        if (cur.isNotEmpty() && !(coins.isNotEmpty() && cur == listOf("USD"))) {
            val fx = parseFx(cached(ER, get, now)); if (fx != null) parts.add(formatFx(fx, cur, qty))
        }
        return parts.joinToString("\n\n").ifBlank { null }
    }
}
