package com.nishant.jarvis

import org.json.JSONArray
import org.json.JSONObject
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone
import kotlin.math.*

// =============================================================================== v1.29 Orbital Radar upgrade (pure logic)
/** Two-line element set (CelesTrak). */
data class Tle(val name: String, val l1: String, val l2: String) {
    val epochJd: Double get() { val yy = l1.substring(18, 20).trim().toInt(); val doy = l1.substring(20, 32).trim().toDouble(); val yr = if (yy < 57) 2000 + yy else 1900 + yy; return Sgp4.jday(yr, 1, 0) + doy }
    companion object {
        /** Text with optional name line + "1 …" + "2 …" lines; checksums verified. */
        fun parse(text: String?): Tle? {
            val ls = text?.lines()?.map { it.trimEnd() }?.filter { it.isNotBlank() } ?: return null
            val i = ls.indexOfFirst { it.startsWith("1 ") && it.length >= 69 }; if (i < 0 || i + 1 >= ls.size || !ls[i + 1].startsWith("2 ")) return null
            val l1 = ls[i]; val l2 = ls[i + 1]
            if (!ok(l1) || !ok(l2)) return null
            return Tle(if (i > 0) ls[i - 1].trim() else "ISS", l1, l2)
        }
        fun ok(l: String): Boolean { if (l.length < 69) return false; var s = 0; for (c in l.substring(0, 68)) { if (c.isDigit()) s += c - '0' else if (c == '-') s += 1 }; return s % 10 == l[68] - '0' }
    }
}

/** SGP4 (near-earth, WGS-72) — Vallado/Spacetrack #3. Accurate to ~1 km for a fresh ISS TLE; enough for pass times to a few seconds. */
class Sgp4(t: Tle) {
    companion object {
        const val RE = 6378.135; const val MU = 398600.8; const val J2 = 0.001082616; const val J3 = -0.00000253881; const val J4 = -0.00000165597
        val XKE = 60.0 / sqrt(RE * RE * RE / MU); const val J3OJ2 = J3 / J2; const val TWO_PI = 2 * PI; const val X2O3 = 2.0 / 3.0
        fun jday(y: Int, m: Int, d: Int): Double = 367.0 * y - floor(7 * (y + floor((m + 9) / 12.0)) * 0.25) + floor(275.0 * m / 9.0) + d + 1721013.5
        fun jdOf(ms: Long) = ms / 86_400_000.0 + 2440587.5
        fun gmst(jd: Double): Double { val t = (jd - 2451545.0) / 36525.0
            var g = -6.2e-6 * t * t * t + 0.093104 * t * t + (876600.0 * 3600 + 8640184.812866) * t + 67310.54841
            g = (g * PI / 180.0 / 240.0) % TWO_PI; return if (g < 0) g + TWO_PI else g }
    }
    val epochJd = t.epochJd
    private val ecco = t.l2.substring(26, 33).trim().let { "0.$it".toDouble() }
    private val inclo = Math.toRadians(t.l2.substring(8, 16).trim().toDouble())
    private val nodeo = Math.toRadians(t.l2.substring(17, 25).trim().toDouble())
    private val argpo = Math.toRadians(t.l2.substring(34, 42).trim().toDouble())
    private val mo = Math.toRadians(t.l2.substring(43, 51).trim().toDouble())
    private val noKozai = t.l2.substring(52, 63).trim().toDouble() * TWO_PI / 1440.0
    private val bstar = t.l1.substring(53, 61).trim().let { s -> val m = s.dropLast(2).trim(); val e = s.takeLast(2); val sign = if (m.startsWith("-")) -1 else 1
        sign * ("0." + m.trimStart('-', '+').trim()).toDouble() * 10.0.pow(e.toInt()) }
    private val no: Double; private val ao: Double; private val con41: Double; private val x1mth2: Double; private val x7thm1: Double
    private val cc1: Double; private val cc4: Double; private val cc5: Double; private val d2: Double; private val d3: Double; private val d4: Double
    private val eta: Double; private val mdot: Double; private val argpdot: Double; private val nodedot: Double; private val omgcof: Double; private val xmcof: Double
    private val nodecf: Double; private val t2cof: Double; private val t3cof: Double; private val t4cof: Double; private val t5cof: Double; private val xlcof: Double
    private val aycof: Double; private val delmo: Double; private val sinmao: Double; private val isimp: Boolean
    init {
        val eccsq = ecco * ecco; val omeosq = 1 - eccsq; val rteosq = sqrt(omeosq); val cosio = cos(inclo); val cosio2 = cosio * cosio
        val ak = (XKE / noKozai).pow(X2O3); val d1 = 0.75 * J2 * (3 * cosio2 - 1) / (rteosq * omeosq)
        var del = d1 / (ak * ak); val adel = ak * (1 - del * del - del * (1.0 / 3.0 + 134 * del * del / 81.0)); del = d1 / (adel * adel)
        no = noKozai / (1 + del); ao = (XKE / no).pow(X2O3)
        val sinio = sin(inclo); val po = ao * omeosq; val con42 = 1 - 5 * cosio2; con41 = -con42 - cosio2 - cosio2; val posq = po * po; val rp = ao * (1 - ecco)
        var sfour = 78.0 / RE + 1; var qzms24 = ((120.0 - 78.0) / RE).pow(4)
        val perige = (rp - 1) * RE
        if (perige < 156) { sfour = if (perige < 98) 20.0 else perige - 78; qzms24 = ((120 - sfour) / RE).pow(4); sfour = sfour / RE + 1 }
        val pinvsq = 1 / posq; val tsi = 1 / (ao - sfour); eta = ao * ecco * tsi; val etasq = eta * eta; val eeta = ecco * eta; val psisq = abs(1 - etasq)
        val coef = qzms24 * tsi.pow(4); val coef1 = coef / psisq.pow(3.5)
        val cc2 = coef1 * no * (ao * (1 + 1.5 * etasq + eeta * (4 + etasq)) + 0.375 * J2 * tsi / psisq * con41 * (8 + 3 * etasq * (8 + etasq)))
        cc1 = bstar * cc2
        val cc3 = if (ecco > 1e-4) -2 * coef * tsi * J3OJ2 * no * sinio / ecco else 0.0
        x1mth2 = 1 - cosio2
        cc4 = 2 * no * coef1 * ao * omeosq * (eta * (2 + 0.5 * etasq) + ecco * (0.5 + 2 * etasq) - J2 * tsi / (ao * psisq) *
            (-3 * con41 * (1 - 2 * eeta + etasq * (1.5 - 0.5 * eeta)) + 0.75 * x1mth2 * (2 * etasq - eeta * (1 + etasq)) * cos(2 * argpo)))
        cc5 = 2 * coef1 * ao * omeosq * (1 + 2.75 * (etasq + eeta) + eeta * etasq)
        val cosio4 = cosio2 * cosio2; val temp1 = 1.5 * J2 * pinvsq * no; val temp2 = 0.5 * temp1 * J2 * pinvsq; val temp3 = -0.46875 * J4 * pinvsq * pinvsq * no
        mdot = no + 0.5 * temp1 * rteosq * con41 + 0.0625 * temp2 * rteosq * (13 - 78 * cosio2 + 137 * cosio4)
        argpdot = -0.5 * temp1 * con42 + 0.0625 * temp2 * (7 - 114 * cosio2 + 395 * cosio4) + temp3 * (3 - 36 * cosio2 + 49 * cosio4)
        val xhdot1 = -temp1 * cosio
        nodedot = xhdot1 + (0.5 * temp2 * (4 - 19 * cosio2) + 2 * temp3 * (3 - 7 * cosio2)) * cosio
        omgcof = bstar * cc3 * cos(argpo)
        xmcof = if (ecco > 1e-4) -X2O3 * coef * bstar / eeta else 0.0
        nodecf = 3.5 * omeosq * xhdot1 * cc1; t2cof = 1.5 * cc1
        xlcof = -0.25 * J3OJ2 * sinio * (3 + 5 * cosio) / (if (abs(cosio + 1) > 1.5e-12) 1 + cosio else 1.5e-12)
        aycof = -0.5 * J3OJ2 * sinio
        delmo = (1 + eta * cos(mo)).pow(3); sinmao = sin(mo); x7thm1 = 7 * cosio2 - 1
        isimp = perige < 220
        if (!isimp) { val cc1sq = cc1 * cc1; d2 = 4 * ao * tsi * cc1sq; val tmp = d2 * tsi * cc1 / 3; d3 = (17 * ao + sfour) * tmp; d4 = 0.5 * tmp * ao * tsi * (221 * ao + 31 * sfour) * cc1
            t3cof = d2 + 2 * cc1sq; t4cof = 0.25 * (3 * d3 + cc1 * (12 * d2 + 10 * cc1sq)); t5cof = 0.2 * (3 * d4 + 12 * cc1 * d3 + 6 * d2 * d2 + 15 * cc1sq * (2 * d2 + cc1sq)) }
        else { d2 = 0.0; d3 = 0.0; d4 = 0.0; t3cof = 0.0; t4cof = 0.0; t5cof = 0.0 }
    }
    /** TEME position (km) at [tsince] minutes from epoch. */
    fun pos(tsince: Double): DoubleArray {
        val t = tsince
        val xmdf = mo + mdot * t; val argpdf = argpo + argpdot * t; val nodedf = nodeo + nodedot * t
        var argpm = argpdf; var mm = xmdf; val t2 = t * t; var nodem = nodedf + nodecf * t2
        var tempa = 1 - cc1 * t; var tempe = bstar * cc4 * t; var templ = t2cof * t2
        if (!isimp) { val delomg = omgcof * t; val delm = xmcof * ((1 + eta * cos(xmdf)).pow(3) - delmo); val tmp = delomg + delm; mm = xmdf + tmp; argpm = argpdf - tmp
            val t3 = t2 * t; val t4 = t3 * t; tempa = tempa - d2 * t2 - d3 * t3 - d4 * t4; tempe += bstar * cc5 * (sin(mm) - sinmao); templ += t3cof * t3 + t4 * (t4cof + t * t5cof) }
        val am = (XKE / no).pow(X2O3) * tempa * tempa; val nm = XKE / am.pow(1.5)
        var em = ecco - tempe; if (em < 1e-6) em = 1e-6
        mm += no * templ
        var xlm = mm + argpm + nodem
        nodem %= TWO_PI; argpm %= TWO_PI; xlm %= TWO_PI; mm = (xlm - argpm - nodem) % TWO_PI
        val sinip = sin(inclo); val cosip = cos(inclo)
        val axnl = em * cos(argpm); var tmp = 1 / (am * (1 - em * em)); val aynl = em * sin(argpm) + tmp * aycof; val xl = mm + argpm + nodem + tmp * xlcof * axnl
        val u = (xl - nodem) % TWO_PI; var eo1 = u; var tem5 = 9999.9; var k = 1; var sineo1 = 0.0; var coseo1 = 0.0
        while (abs(tem5) >= 1e-12 && k <= 10) { sineo1 = sin(eo1); coseo1 = cos(eo1); tem5 = 1 - coseo1 * axnl - sineo1 * aynl
            tem5 = (u - aynl * coseo1 + axnl * sineo1 - eo1) / tem5; if (abs(tem5) >= 0.95) tem5 = if (tem5 > 0) 0.95 else -0.95; eo1 += tem5; k++ }
        val ecose = axnl * coseo1 + aynl * sineo1; val esine = axnl * sineo1 - aynl * coseo1; val el2 = axnl * axnl + aynl * aynl; val pl = am * (1 - el2)
        val rl = am * (1 - ecose); val betal = sqrt(1 - el2); tmp = esine / (1 + betal)
        val sinu = am / rl * (sineo1 - aynl - axnl * tmp); val cosu = am / rl * (coseo1 - axnl + aynl * tmp)
        var su = atan2(sinu, cosu); val sin2u = (cosu + cosu) * sinu; val cos2u = 1 - 2 * sinu * sinu
        tmp = 1 / pl; val temp1 = 0.5 * J2 * tmp; val temp2 = temp1 * tmp
        val mrt = rl * (1 - 1.5 * temp2 * betal * con41) + 0.5 * temp1 * x1mth2 * cos2u
        su -= 0.25 * temp2 * x7thm1 * sin2u
        val xnode = nodem + 1.5 * temp2 * cosip * sin2u; val xinc = inclo + 1.5 * temp2 * cosip * sinip * cos2u
        val sinsu = sin(su); val cossu = cos(su); val snod = sin(xnode); val cnod = cos(xnode); val sini = sin(xinc); val cosi = cos(xinc)
        val xmx = -snod * cosi; val xmy = cnod * cosi
        return doubleArrayOf(mrt * (xmx * sinsu + cnod * cossu) * RE, mrt * (xmy * sinsu + snod * cossu) * RE, mrt * sini * sinsu * RE)
    }
    fun posAt(ms: Long) = pos((Sgp4.jdOf(ms) - epochJd) * 1440.0)
}

/** Where things are in the sky for an observer. */
object Sky {
    private const val A = 6378.137; private const val E2 = 0.00669438
    fun ecef(teme: DoubleArray, jd: Double): DoubleArray { val g = Sgp4.gmst(jd); val c = cos(g); val s = sin(g); return doubleArrayOf(c * teme[0] + s * teme[1], -s * teme[0] + c * teme[1], teme[2]) }
    fun observer(lat: Double, lon: Double, hKm: Double = 0.0): DoubleArray { val p = Math.toRadians(lat); val l = Math.toRadians(lon); val n = A / sqrt(1 - E2 * sin(p) * sin(p))
        return doubleArrayOf((n + hKm) * cos(p) * cos(l), (n + hKm) * cos(p) * sin(l), (n * (1 - E2) + hKm) * sin(p)) }
    /** (elevation°, azimuth° from north, range km) */
    fun look(satEcef: DoubleArray, lat: Double, lon: Double): DoubleArray {
        val o = observer(lat, lon); val rx = satEcef[0] - o[0]; val ry = satEcef[1] - o[1]; val rz = satEcef[2] - o[2]
        val p = Math.toRadians(lat); val l = Math.toRadians(lon)
        val s = sin(p) * cos(l) * rx + sin(p) * sin(l) * ry - cos(p) * rz; val e = -sin(l) * rx + cos(l) * ry; val z = cos(p) * cos(l) * rx + cos(p) * sin(l) * ry + sin(p) * rz
        val r = sqrt(rx * rx + ry * ry + rz * rz)
        var az = Math.toDegrees(atan2(e, -s)); if (az < 0) az += 360.0
        return doubleArrayOf(Math.toDegrees(asin(z / r)), az, r)
    }
    /** Sun direction (ECI ≈ TEME, unit) — low precision (~0.01°). */
    fun sun(jd: Double): DoubleArray { val n = jd - 2451545.0; val L = Math.toRadians((280.460 + 0.9856474 * n) % 360); val g = Math.toRadians((357.528 + 0.9856003 * n) % 360)
        val lam = L + Math.toRadians(1.915) * sin(g) + Math.toRadians(0.020) * sin(2 * g); val eps = Math.toRadians(23.439 - 0.0000004 * n)
        return doubleArrayOf(cos(lam), cos(eps) * sin(lam), sin(eps) * sin(lam)) }
    fun sunElevation(jd: Double, lat: Double, lon: Double): Double { val s = sun(jd); return look(ecef(doubleArrayOf(s[0] * 1.496e8, s[1] * 1.496e8, s[2] * 1.496e8), jd), lat, lon)[0] }
    /** Cylindrical earth-shadow test. */
    fun sunlit(teme: DoubleArray, jd: Double): Boolean { val s = sun(jd); val dot = teme[0] * s[0] + teme[1] * s[1] + teme[2] * s[2]; if (dot > 0) return true
        val px = teme[0] - dot * s[0]; val py = teme[1] - dot * s[1]; val pz = teme[2] - dot * s[2]; return sqrt(px * px + py * py + pz * pz) > Sgp4.RE }
    /** Sub-satellite point (lat, lon) — spherical, for the globe. */
    fun subPoint(teme: DoubleArray, jd: Double): Pair<Double, Double> { val e = ecef(teme, jd); val lon = Math.toDegrees(atan2(e[1], e[0])); val lat = Math.toDegrees(atan2(e[2], sqrt(e[0] * e[0] + e[1] * e[1]))); return lat to lon }
    fun compass(az: Double): String = listOf("North", "North-East", "East", "South-East", "South", "South-West", "West", "North-West")[(((az + 22.5) % 360) / 45).toInt()]
    fun compassHi(az: Double): String = listOf("uttar (N)", "uttar-poorv (NE)", "poorv (E)", "dakshin-poorv (SE)", "dakshin (S)", "dakshin-pashchim (SW)", "pashchim (W)", "uttar-pashchim (NW)")[(((az + 22.5) % 360) / 45).toInt()]
}

data class IssPass(val startMs: Long, val maxMs: Long, val endMs: Long, val maxEl: Double, val startAz: Double, val endAz: Double, val visible: Boolean) {
    val minutes get() = ((endMs - startMs) / 60_000.0).roundToInt().coerceAtLeast(1)
}

object IssPasses {
    /** Passes above [minEl]° in the next [hours] h. Visible = observer in twilight/dark (sun < -6°) and ISS in sunlight at the highest point. */
    fun find(tle: Tle, lat: Double, lon: Double, fromMs: Long, hours: Int = 72, minEl: Double = 10.0): List<IssPass> {
        val sg = Sgp4(tle); val out = ArrayList<IssPass>(); val step = 20_000L
        fun el(ms: Long): Double { val jd = Sgp4.jdOf(ms); return Sky.look(Sky.ecef(sg.posAt(ms), jd), lat, lon)[0] }
        var t = fromMs; val end = fromMs + hours * 3_600_000L; var prev = el(t)
        while (t < end) {
            val nt = t + step; val e = el(nt)
            if (prev < 0 && e >= 0) {   // rise
                var a = t; var b = nt; repeat(12) { val m = (a + b) / 2; if (el(m) < 0) a = m else b = m }; val rise = b
                var s = rise; var best = rise; var bestEl = 0.0
                while (true) { val x = el(s); if (x > bestEl) { bestEl = x; best = s }; if (x < 0 && s > rise) break; s += step; if (s - rise > 25 * 60_000L) break }
                var a2 = s - step; var b2 = s; repeat(12) { val m = (a2 + b2) / 2; if (el(m) >= 0) a2 = m else b2 = m }; val set = a2
                run { var lo = best - step; var hi = best + step   // ternary search: the peak is sharp near zenith (~1°/s)
                    repeat(40) { val m1 = lo + (hi - lo) / 3; val m2 = hi - (hi - lo) / 3; if (el(m1) < el(m2)) lo = m1 else hi = m2 }
                    val m = (lo + hi) / 2; val x = el(m); if (x > bestEl) { bestEl = x; best = m } }
                if (bestEl >= minEl) {
                    val jd = Sgp4.jdOf(best); val vis = Sky.sunElevation(jd, lat, lon) < -6 && Sky.sunlit(sg.posAt(best), jd)
                    val az0 = Sky.look(Sky.ecef(sg.posAt(rise), Sgp4.jdOf(rise)), lat, lon)[1]; val az1 = Sky.look(Sky.ecef(sg.posAt(set), Sgp4.jdOf(set)), lat, lon)[1]
                    out += IssPass(rise, best, set, bestEl, az0, az1, vis)
                }
                t = s; prev = el(t); continue
            }
            prev = e; t = nt
        }
        return out
    }
    fun next(list: List<IssPass>): IssPass? = list.firstOrNull { it.visible } ?: list.firstOrNull()
    /** "Aaj raat 7:12 baje · 5 min · 58° oonchai · NW se SE · aankh se dikhega ✨" */
    fun text(p: IssPass, nowMs: Long, tz: TimeZone = TimeZone.getTimeZone("Asia/Kolkata")): String {
        val c = Calendar.getInstance(tz).apply { timeInMillis = p.startMs }; val n = Calendar.getInstance(tz).apply { timeInMillis = nowMs }
        val dd = ((c.get(Calendar.YEAR) * 400 + c.get(Calendar.DAY_OF_YEAR)) - (n.get(Calendar.YEAR) * 400 + n.get(Calendar.DAY_OF_YEAR)))
        val h = c.get(Calendar.HOUR_OF_DAY); val part = when (h) { in 4..11 -> "subah"; in 12..15 -> "dopahar"; in 16..18 -> "shaam"; else -> "raat" }
        val day = when (dd) { 0 -> if (part == "raat") "Aaj raat" else "Aaj $part"; 1 -> "Kal $part"; 2 -> "Parso $part"; else -> "${c.get(Calendar.DAY_OF_MONTH)} tareekh $part" }
        val clock = String.format(Locale.ENGLISH, "%d:%02d", if (h % 12 == 0) 12 else h % 12, c.get(Calendar.MINUTE))
        return "$day $clock baje · ${p.minutes} min · ${p.maxEl.roundToInt()}° oonchai · ${Sky.compass(p.startAz)} se ${Sky.compass(p.endAz)}" + if (p.visible) " · aankh se dikhega ✨" else " · (din/shadow — aankh se nahi dikhega)"
    }
    fun spoken(p: IssPass, nowMs: Long): String { val t = text(p, nowMs).substringBefore(" · ")
        return "ISS agli baar $t aapke upar se guzrega, ${p.maxEl.roundToInt()} degree tak upar, ${Sky.compassHi(p.startAz)} se ${Sky.compassHi(p.endAz)} ki taraf, lagbhag ${p.minutes} minute." +
            if (p.visible) " Aasmaan saaf ho to chamakta hua taara jaisa chalta dikhega — plane jaisa blink nahi karega." else " Ye pass din ya shadow mein hai, aankh se nahi dikhega." }
}

// ----------------------------------------------------------------------------- weather (Open-Meteo, keyless)
data class City(val name: String, val lat: Double, val lon: Double)
data class Wx(val city: City, val tempC: Double, val code: Int, val windKmh: Double, val humidity: Int)
object RadarWx {
    val CITIES = listOf(City("Delhi", 28.61, 77.21), City("Mumbai", 19.08, 72.88), City("Bengaluru", 12.97, 77.59), City("Kolkata", 22.57, 88.36), City("Chennai", 13.08, 80.27),
        City("Hyderabad", 17.39, 78.49), City("Ahmedabad", 23.02, 72.57), City("Pune", 18.52, 73.86), City("Jaipur", 26.91, 75.79), City("Lucknow", 26.85, 80.95),
        City("Guwahati", 26.14, 91.74), City("Srinagar", 34.08, 74.80), City("Bhopal", 23.26, 77.41), City("Patna", 25.59, 85.14), City("Kochi", 9.93, 76.27), City("Bhubaneswar", 20.30, 85.82))
    fun url(cs: List<City>) = "https://api.open-meteo.com/v1/forecast?latitude=${cs.joinToString(",") { "%.2f".format(Locale.ENGLISH, it.lat) }}&longitude=${cs.joinToString(",") { "%.2f".format(Locale.ENGLISH, it.lon) }}" +
        "&current=temperature_2m,weather_code,wind_speed_10m,relative_humidity_2m&timezone=Asia%2FKolkata"
    fun parse(text: String?, cs: List<City>): List<Wx> = try {
        val t = text?.trim() ?: return emptyList()
        val arr = if (t.startsWith("[")) JSONArray(t) else JSONArray().put(JSONObject(t))
        (0 until minOf(arr.length(), cs.size)).mapNotNull { i -> val c = arr.getJSONObject(i).optJSONObject("current") ?: return@mapNotNull null
            Wx(cs[i], c.optDouble("temperature_2m"), c.optInt("weather_code", -1), c.optDouble("wind_speed_10m", 0.0), c.optInt("relative_humidity_2m", 0)).takeIf { !it.tempC.isNaN() } }
    } catch (_: Exception) { emptyList() }
    fun emoji(code: Int) = when (code) { 0 -> "☀️"; 1, 2 -> "🌤️"; 3 -> "☁️"; 45, 48 -> "🌫️"; in 51..57 -> "🌦️"; in 61..67, in 80..82 -> "🌧️"; in 71..77, 85, 86 -> "❄️"; in 95..99 -> "⛈️"; else -> "🌡️" }
    fun words(code: Int) = when (code) { 0 -> "saaf aasmaan"; 1, 2 -> "halke baadal"; 3 -> "baadal"; 45, 48 -> "kohra (fog)"; in 51..57 -> "boonda-baandi"; in 61..65 -> "baarish"; 66, 67 -> "thandi baarish"
        in 71..77, 85, 86 -> "barf"; in 80..82 -> "tez bauchhaar"; in 95..99 -> "toofan / bijli"; else -> "mausam" }
}

// ----------------------------------------------------------------------------- flights (adsb.lol primary; OpenSky fallback)
data class Flight(val hex: String, val call: String, val reg: String, val type: String, val lat: Double, val lon: Double, val altFt: Int, val gsKt: Double, val track: Double, val ground: Boolean)
object RadarFlights {
    /** adsb.lol community feed (keyless). Max radius 250 nm per query → India hubs + his city. */
    fun adsbLol(lat: Double, lon: Double, nm: Int = 250) = "https://api.adsb.lol/v2/lat/${"%.2f".format(Locale.ENGLISH, lat)}/lon/${"%.2f".format(Locale.ENGLISH, lon)}/dist/${nm.coerceAtMost(250)}"
    const val OPENSKY_INDIA = "https://opensky-network.org/api/states/all?lamin=6&lomin=68&lamax=36&lomax=98"
    val HUBS = listOf(City("Delhi", 28.56, 77.10), City("Mumbai", 19.09, 72.87), City("Bengaluru", 13.20, 77.71), City("Kolkata", 22.65, 88.45), City("Hyderabad", 17.24, 78.43), City("Chennai", 12.99, 80.17), City("Ahmedabad", 23.07, 72.63), City("Guwahati", 26.11, 91.59))
    fun parseAdsb(text: String?): List<Flight> = try {
        val a = JSONObject(text ?: "").optJSONArray("ac") ?: JSONArray()
        (0 until a.length()).mapNotNull { i -> val o = a.getJSONObject(i); if (!o.has("lat") || !o.has("lon")) return@mapNotNull null
            val alt = o.opt("alt_baro"); val ground = alt == "ground"
            Flight(o.optString("hex"), o.optString("flight").trim(), o.optString("r"), o.optString("t"), o.getDouble("lat"), o.getDouble("lon"), if (alt is Number) alt.toInt() else 0,
                o.optDouble("gs", 0.0), o.optDouble("track", o.optDouble("true_heading", 0.0)), ground) }
    } catch (_: Exception) { emptyList() }
    fun parseOpenSky(text: String?): List<Flight> = try {
        val a = JSONObject(text ?: "").optJSONArray("states") ?: JSONArray()
        (0 until a.length()).mapNotNull { i -> val s = a.getJSONArray(i); if (s.isNull(5) || s.isNull(6)) return@mapNotNull null
            Flight(s.optString(0), s.optString(1).trim(), "", "", s.getDouble(6), s.getDouble(5), ((if (s.isNull(7)) 0.0 else s.getDouble(7)) * 3.281).roundToInt(), (if (s.isNull(9)) 0.0 else s.getDouble(9)) * 1.944, if (s.isNull(10)) 0.0 else s.getDouble(10), s.optBoolean(8)) }
    } catch (_: Exception) { emptyList() }
    fun merge(lists: List<List<Flight>>): List<Flight> = lists.flatten().filter { !it.ground }.distinctBy { it.hex.ifBlank { it.call + it.lat } }
    private val AIRLINE = mapOf("AIC" to "Air India", "IGO" to "IndiGo", "AKJ" to "Akasa Air", "SEJ" to "SpiceJet", "AXB" to "Air India Express", "VTI" to "Vistara", "UAE" to "Emirates", "QTR" to "Qatar Airways",
        "ETD" to "Etihad", "SIA" to "Singapore Airlines", "BAW" to "British Airways", "DLH" to "Lufthansa", "AFR" to "Air France", "THY" to "Turkish Airlines", "FDB" to "flydubai", "SVA" to "Saudia", "LLR" to "Alliance Air", "IAD" to "IAF")
    fun airline(call: String) = AIRLINE[call.take(3).uppercase(Locale.ROOT)] ?: ""
    const val COVERAGE = "Flights community receivers (adsb.lol) se aate hain — India mein coverage patchy hai: bade airports ke paas zyada, gaon/samundar ke upar kam. Har plane nahi dikhega."
}

// ----------------------------------------------------------------------------- live cams: ONLY official/public channels (checked live on 29 Oct 2026)
data class LiveCam(val id: String, val name: String, val place: String, val lat: Double, val lon: Double, val channelId: String, val handle: String, val who: String, val note: String = "")
object RadarCams {
    val ALL = listOf(
        LiveCam("ttd", "Tirumala — SVBC live", "Tirupati, Andhra Pradesh", 13.683, 79.347, "UCS2Y83GD-fc7qqgNW5uj41g", "@svbcttd", "TTD ka official channel (SVBC)"),
        LiveCam("kashi", "Kashi Vishwanath live darshan", "Varanasi, UP", 25.311, 83.011, "UCdMj2twWfMHXrWgX5oVdoyA", "@ShreeKashiVishwanathMandir", "Shree Kashi Vishwanath Mandir channel"),
        LiveCam("sgpc", "Golden Temple — Gurbani live", "Amritsar, Punjab", 31.620, 74.876, "", "@SGPCSriAmritsar", "SGPC official", "Kirtan ke time live hota hai"),
        LiveCam("nasa", "NASA Live", "NASA, Houston (USA)", 29.559, -95.089, "UCLA_DiR1FfKNvjuUpBHmylQ", "@NASA", "NASA official", "Mission/spacewalk ke time live"),
        LiveCam("spacecoast", "Space Coast 24/7 (rocket pads)", "Florida, USA", 28.573, -80.649, "UCSUu1lih2RifWkKtDOJdsBA", "@NASASpaceflight", "NASASpaceflight public stream"),
        LiveCam("timessq", "Times Square live", "New York, USA", 40.758, -73.985, "UC6qrG3W8SMK0jior2olka3g", "@earthcam", "EarthCam public webcam"),
        LiveCam("jh", "Jackson Hole Town Square", "Wyoming, USA", 43.480, -110.762, "UCEpDjqeFIGTqHwk-uULx72Q", "@seejh", "SeeJH tourism webcam"),
        LiveCam("skyline", "Europe tourism cams", "Spain / Italy", 40.416, -3.703, "UC2WMV4vCYurHdHPd9pCqYSg", "@SkylineWebcams", "SkylineWebcams public tourism cams"))
    fun watchUrl(c: LiveCam) = if (c.channelId.isNotBlank()) "https://www.youtube.com/channel/${c.channelId}/live" else "https://www.youtube.com/${c.handle}/live"
    /** In-app player page (loaded with an https base URL so YouTube gets a referrer). */
    fun embedHtml(c: LiveCam): String {
        val src = if (c.channelId.isNotBlank()) "https://www.youtube.com/embed/live_stream?channel=${c.channelId}&autoplay=1&playsinline=1" else ""
        val body = if (src.isNotBlank()) "<iframe src='$src' referrerpolicy='strict-origin-when-cross-origin' allow='autoplay; encrypted-media; picture-in-picture; fullscreen' allowfullscreen frameborder='0'></iframe>"
            else "<div class='m'>Ye channel abhi embed nahi hota — neeche \"YouTube mein kholo\" dabao.</div>"
        return "<!DOCTYPE html><html><head><meta name='viewport' content='width=device-width,initial-scale=1'><style>html,body{margin:0;height:100%;background:#000;color:#9ff3ff;font-family:sans-serif}iframe{position:absolute;inset:0;width:100%;height:100%}.m{padding:24px;text-align:center}</style></head><body>$body</body></html>"
    }
}

// ----------------------------------------------------------------------------- tap-to-explain (Hinglish) + guide
object RadarExplain {
    val GUIDE = listOf(
        "🌍 Ye Orbital Radar hai — asli live data wala 3D globe. Ungli se ghumao, do ungli se zoom karo.",
        "🛰️ Neeli chamakti dot = ISS (space station), 400 km upar. Peeli dotted line uska raasta. Neeche 'agla pass' — kab tumhare upar se guzrega.",
        "🔴 Laal pulse = pichhle 24 ghante ke bhukamp (M4.5+). Bada gola = bada bhukamp.",
        "Upar ki chips: 🌦️ mausam, ✈️ live flights, 📷 live cams. 🇮🇳 India aur 📍 Mera shahar se zoom karo.",
        "Kisi bhi cheez pe tap karo — Friday batayega 'ye kya hai'. Ya bolo: \"Friday, ye kya hai?\"")
    fun iss(p: IssPos?, pass: String?) = "🛰️ Ye ISS hai — International Space Station. ${p?.let { "Abhi ${RadarGeo.region(it.lat, it.lon)} ke upar, ${it.altKm.roundToInt()} km oonchai, ${RadarText.kmh(it.velKmh)} km/h ki speed. " } ?: ""}" +
        "Isme 7 astronaut rehte hain, aur ye har 92 minute mein dharti ka ek chakkar lagata hai." + (pass?.let { " Agla pass: $it." } ?: "")
    fun quake(q: Quake) = "🔴 Ye ek bhukamp hai — magnitude ${RadarText.mag(q.mag)}, ${RadarGeo.shortPlace(q.place)} mein, zameen se ${q.depthKm.roundToInt()} km neeche, ${RadarText.ist(q.timeMs)} ko. " +
        when { q.mag >= 7 -> "Ye bahut bada bhukamp hai — nuksaan ho sakta hai."; q.mag >= 6 -> "Ye strong bhukamp hai, aas-paas mehsoos hua hoga."; else -> "Ye moderate hai — aas-paas halka mehsoos hua hoga." }
    fun flight(f: Flight): String { val al = RadarFlights.airline(f.call)
        return "✈️ Ye ${if (f.call.isNotBlank()) "flight ${f.call}" else "ek plane"}${if (al.isNotBlank()) " ($al)" else ""} hai${if (f.type.isNotBlank()) ", ${f.type} aircraft" else ""} — ${"%,d".format(Locale.ENGLISH, f.altFt)} feet par, ${(f.gsKt * 1.852).roundToInt()} km/h, ${Sky.compass(f.track)} ki taraf ja raha hai. Data community receivers se live aata hai." }
    fun weather(w: Wx) = "${RadarWx.emoji(w.code)} ${w.city.name} mein abhi ${w.tempC.roundToInt()}°C, ${RadarWx.words(w.code)}, hawa ${w.windKmh.roundToInt()} km/h, nami ${w.humidity}%."
    fun cam(c: LiveCam) = "📷 Ye ${c.name} ka live camera hai — ${c.place}. Source: ${c.who}${if (c.note.isNotBlank()) " (${c.note})" else ""}. Tap karo to app ke andar chalega."
    fun nothing() = "Kisi cheez pe tap karo — ISS, laal bhukamp, plane, mausam ya camera — main bata dunga ye kya hai."
}

object RadarJs2 {
    fun cities(cs: List<City>, mine: City?) = "setCities(${JSONArray().apply { cs.forEach { put(JSONObject().put("n", it.name).put("lat", it.lat).put("lon", it.lon)) }; mine?.let { put(JSONObject().put("n", "📍 " + it.name).put("lat", it.lat).put("lon", it.lon).put("me", true)) } }})"
    fun weather(list: List<Wx>) = "setWeather(${JSONArray().apply { list.forEach { put(JSONObject().put("id", it.city.name).put("lat", it.city.lat).put("lon", it.city.lon).put("e", RadarWx.emoji(it.code)).put("t", it.tempC.roundToInt())) } }})"
    fun flights(list: List<Flight>) = "setFlights(${JSONArray().apply { list.take(600).forEach { put(JSONObject().put("id", it.hex).put("c", it.call).put("lat", (it.lat * 1000).roundToInt() / 1000.0).put("lon", (it.lon * 1000).roundToInt() / 1000.0).put("h", it.track.roundToInt())) } }})"
    fun cams(list: List<LiveCam>) = "setCams(${JSONArray().apply { list.forEach { put(JSONObject().put("id", it.id).put("n", it.name).put("lat", it.lat).put("lon", it.lon)) } }})"
    fun layer(name: String, on: Boolean) = "setLayer('$name',$on)"
    fun guide(steps: List<String>) = "showGuide(${JSONArray(steps)})"
    /** India ≈ zoom 2.4; a city ≈ zoom 7 (110m coastline gets coarse, city dot + label still placed right). */
    fun india() = "focus(80,22,2.4,'IND')"
    fun city(c: City) = "focus(${c.lon},${c.lat},7)"
}

object RadarPlace {
    const val TLE_URL = "https://celestrak.org/NORAD/elements/gp.php?CATNR=25544&FORMAT=TLE"
    val DEFAULT = City("Delhi", 28.61, 77.21)
    fun geoUrl(name: String) = "https://geocoding-api.open-meteo.com/v1/search?name=${java.net.URLEncoder.encode(name.trim(), "UTF-8")}&count=1&language=en&format=json"
    fun parseGeo(text: String?): City? = try { JSONObject(text ?: "").optJSONArray("results")?.optJSONObject(0)?.let { City(it.getString("name"), it.getDouble("latitude"), it.getDouble("longitude")) } } catch (_: Exception) { null }
    /** His city (Settings) → coordinates: built-in list first, then Open-Meteo geocoding (keyless). */
    fun resolve(name: String, http: (String) -> String?): City? {
        val n = name.trim(); if (n.isBlank()) return null
        RadarWx.CITIES.firstOrNull { it.name.equals(n, true) || (n.equals("bangalore", true) && it.name == "Bengaluru") || (n.equals("bombay", true) && it.name == "Mumbai") || (n.equals("new delhi", true) && it.name == "Delhi") }?.let { return it }
        return parseGeo(http(geoUrl(n)))
    }
}
