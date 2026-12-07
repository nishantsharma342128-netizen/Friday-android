package com.nishant.jarvis

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.location.LocationManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import kotlin.math.roundToInt
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import java.lang.ref.WeakReference
import java.net.HttpURLConnection
import java.net.URL

/** v1.26 live data (free, keyless). [http] is swappable so tests never touch the network. */
object RadarNet {
    const val ISS = "https://api.wheretheiss.at/v1/satellites/25544"
    const val ISS_FALLBACK = "http://api.open-notify.org/iss-now.json"
    fun usgs(week: Boolean) = "https://earthquake.usgs.gov/earthquakes/feed/v1.0/summary/4.5_${if (week) "week" else "day"}.geojson"
    @JvmStatic var http: (String) -> String? = { u -> get(u) }
    fun get(u: String): String? = try {
        val c = URL(u).openConnection() as HttpURLConnection
        c.connectTimeout = 7000; c.readTimeout = 9000; c.setRequestProperty("User-Agent", "Friday-Android/1.26")
        if (c.responseCode in 200..299) c.inputStream.bufferedReader().use { it.readText() } else null
    } catch (_: Exception) { null }
    fun iss(): IssPos? = http(ISS)?.let { RadarParse.wheretheiss(it) } ?: http(ISS_FALLBACK)?.let { RadarParse.openNotify(it) }
    fun quakes(week: Boolean): List<Quake>? = http(usgs(week))?.let { txt -> RadarParse.usgs(txt).takeIf { it.isNotEmpty() || txt.contains("\"features\"") } }
}

class RadarBridge(private val a: WeakReference<RadarActivity>) {
    @JavascriptInterface fun onReady() { a.get()?.let { r -> r.runOnUiThread { r.pageReady() } } }
    @JavascriptInterface fun onLite(on: Boolean, auto: Boolean) { a.get()?.let { r -> r.runOnUiThread { r.liteChanged(on, auto) } } }
    @JavascriptInterface fun onTap(id: String) { a.get()?.let { r -> r.runOnUiThread { r.tapped(id) } } }
    @JavascriptInterface fun onGuideDone() { a.get()?.let { r -> r.runOnUiThread { r.guideDone() } } }
}

/** 🌍 Orbital Radar: holographic globe (bundled offline Canvas renderer, radar/radar.html) + live ISS + USGS quakes. */
class RadarActivity : Activity() {
    companion object {
        const val EXTRA_FOCUS = "focus"; const val EXTRA_WEEK = "week"; const val EXTRA_PLACE = "place"; const val EXTRA_SPEAK = "speak"
        const val EXTRA_LAYER = "layer"; const val EXTRA_PASS = "pass"
        /** Robolectric has no real WebView: tests show the native placeholder (with the same HUD numbers). */
        @JvmStatic var liveWeb = true
        @JvmStatic var current: WeakReference<RadarActivity>? = null
        fun open(): RadarActivity? = current?.get()?.takeIf { !it.isFinishing && !it.isDestroyed }
    }
    private val main = Handler(Looper.getMainLooper())
    private var web: WebView? = null
    private var placeholder: TextView? = null
    private var ready = false
    private val queue = ArrayList<String>()
    private var week = false
    private var focus = RadarCmd.Focus.ALL
    private var lastIss: IssPos? = null
    private var prevLat: Double? = null
    private var quakes: List<Quake>? = null
    private var spoke = false
    private var lite = false
    private var stopped = true
    private lateinit var weekChip: TextView
    private lateinit var liteChip: TextView
    private lateinit var status: TextView
    // v1.29
    private val layers = linkedMapOf("iss" to true, "quakes" to true, "weather" to false, "flights" to false, "cams" to false)
    private val layerChips = HashMap<String, TextView>()
    var selected: String = ""; private set
    private var wx: List<Wx> = emptyList(); private var flights: List<Flight> = emptyList()
    private var tle: Tle? = null; var nextPass: IssPass? = null; private set
    private var home: City? = null
    private var camBox: FrameLayout? = null; private var camWeb: WebView? = null
    var playing: LiveCam? = null; private set
    var guideShowing = false; private set

    private fun dp(v: Int) = UiKit.dp(this, v)

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        current = WeakReference(this)
        try { Prefs.init(this) } catch (_: Throwable) {}
        week = intent.getBooleanExtra(EXTRA_WEEK, false)
        focus = try { RadarCmd.Focus.valueOf(intent.getStringExtra(EXTRA_FOCUS) ?: "ALL") } catch (_: Exception) { RadarCmd.Focus.ALL }
        lite = getSharedPreferences("radar", MODE_PRIVATE).getBoolean("lite", false)
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(Color.BLACK) }
        // top bar: ← · title · 24h/7d · Lite · 🔊
        val bar = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dp(6), dp(6), dp(6), dp(6)); setBackgroundColor(0xFF020F13.toInt()) }
        bar.addView(chip("←", "Wapas") { finish() })
        bar.addView(TextView(this).apply { text = "🌍 Orbital Radar"; setTextColor(0xFF9FF3FF.toInt()); textSize = 17f; typeface = Typeface.DEFAULT_BOLD; setPadding(dp(8), 0, 0, 0) }, LinearLayout.LayoutParams(0, -2, 1f))
        weekChip = chip(if (week) "7 din" else "24 ghante", "Bhukamp: 24 ghante / 7 din") { week = !week; weekChip.text = if (week) "7 din" else "24 ghante"; loadQuakes() }
        liteChip = chip(if (lite) "Lite ✓" else "Lite", "Lite mode (sasta phone)") { setLite(!lite) }
        bar.addView(weekChip); bar.addView(liteChip)
        bar.addView(chip("🔊", "Summary bolo") { speak(force = true) })
        root.addView(bar, LinearLayout.LayoutParams(-1, -2))
        // v1.29 layer + place chips
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(dp(4), dp(2), dp(6), dp(6)); setBackgroundColor(0xFF020F13.toInt()) }
        for ((k, lbl) in listOf("iss" to "🛰️ ISS", "quakes" to "🔴 Bhukamp", "weather" to "🌦️ Mausam", "flights" to "✈️ Flights", "cams" to "📷 Live cams")) {
            val c = chip(lbl, "Layer $lbl") { setLayer(k, layers[k] != true, speak = false) }; layerChips[k] = c; row.addView(c) }
        row.addView(chip("🌏 Earth 3D", "Friday Earth (3D map) kholo") { try { startActivity(android.content.Intent(this, EarthActivity::class.java)) } catch (_: Throwable) {} })   // v1.47
        row.addView(chip("🇮🇳 India", "India pe zoom") { focusPlace("india") })
        row.addView(chip("📍 Mera shahar", "Mere shahar pe zoom") { focusPlace("me") })
        row.addView(chip("🗣️ Ye kya hai?", "Jo select hai uske baare mein bolo") { explainSelected() })
        row.addView(chip("❓ Guide", "Guide dobara dikhao") { showGuide() })
        root.addView(android.widget.HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; setBackgroundColor(0xFF020F13.toInt()); addView(row) }, LinearLayout.LayoutParams(-1, -2))
        val stage = FrameLayout(this)
        if (liveWeb) {
            val w = WebView(this)
            w.settings.javaScriptEnabled = true; w.settings.allowFileAccess = true; w.settings.domStorageEnabled = true
            w.setBackgroundColor(Color.BLACK); w.webChromeClient = WebChromeClient(); w.webViewClient = WebViewClient()
            w.addJavascriptInterface(RadarBridge(WeakReference(this)), "JRadar")
            w.loadUrl("file:///android_asset/radar/radar.html")
            web = w; stage.addView(w, FrameLayout.LayoutParams(-1, -1))
        } else {
            placeholder = TextView(this).apply { setTextColor(0xFF9FF3FF.toInt()); textSize = 14f; gravity = Gravity.CENTER; setPadding(dp(16), dp(16), dp(16), dp(16)); text = "🌍 Holographic globe (WebView)\n\nISS dhoondh raha hoon…" }
            stage.addView(placeholder, FrameLayout.LayoutParams(-1, -1))
        }
        root.addView(stage, LinearLayout.LayoutParams(-1, 0, 1f))
        stageRef = stage
        status = TextView(this).apply { setTextColor(0xFFFA963D.toInt()); textSize = 12f; setPadding(dp(10), dp(4), dp(10), dp(6)); setBackgroundColor(0xFF020F13.toInt()); text = "📡 Live data: ISS har 5 sec · USGS bhukamp M4.5+" }
        root.addView(status, LinearLayout.LayoutParams(-1, -2))
        setContentView(root)
        intent.getStringExtra(EXTRA_PLACE)?.let { p -> RadarJs.focus(p)?.let { js(it) } }
        if (lite) js("setLite(true,false)")
        spoke = !intent.getBooleanExtra(EXTRA_SPEAK, true)
        maybeAskLocation()
        refreshChips()
        intent.getStringExtra(EXTRA_LAYER)?.let { setLayer(it, true, speak = true) }
        js(RadarJs2.cams(RadarCams.ALL))
        if (!getSharedPreferences("radar", MODE_PRIVATE).getBoolean("guide129", false)) showGuide()
        loadHome(); loadPass()
    }
    private var stageRef: FrameLayout? = null

    private fun chip(label: String, desc: String, onClick: () -> Unit) = TextView(this).apply {
        text = label; contentDescription = desc; setTextColor(0xFFFCC565.toInt()); textSize = 13f; typeface = Typeface.DEFAULT_BOLD
        setPadding(dp(10), dp(6), dp(10), dp(6)); background = UiKit.bg(this@RadarActivity, 0xFF0A343F.toInt(), 14, 0xFF04717F.toInt(), 1f)
        layoutParams = LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(4) }; setOnClickListener { onClick() }
    }

    override fun onStart() { super.onStart(); stopped = false; tick(); loadQuakes() }
    override fun onStop() { stopped = true; main.removeCallbacksAndMessages(null); super.onStop() }
    override fun onDestroy() { try { web?.destroy() } catch (_: Throwable) {}; if (current?.get() === this) current = null; super.onDestroy() }

    fun pageReady() { ready = true; queue.forEach { s -> try { web?.evaluateJavascript(s, null) } catch (_: Throwable) {} }; queue.clear() }
    fun liteChanged(on: Boolean, auto: Boolean) { lite = on; liteChip.text = if (on) "Lite ✓" else "Lite"; if (auto) status.text = "⚡ Phone thoda slow laga, Lite mode on kar diya (tap Lite se badlo)" }
    private fun setLite(on: Boolean) { lite = on; getSharedPreferences("radar", MODE_PRIVATE).edit().putBoolean("lite", on).apply(); liteChip.text = if (on) "Lite ✓" else "Lite"; js("setLite(${on},false)") }
    fun js(s: String) { val w = web ?: return; if (!ready) { queue += s; return }; try { w.evaluateJavascript(s, null) } catch (_: Throwable) {} }
    fun focusPlace(p: String) {
        when (p) {
            "india", "bharat" -> { js(RadarJs2.india()); status.text = "🇮🇳 India — shehar ke naam ke liye aur zoom karo" }
            "me" -> { val h = home; if (h != null) { js(RadarJs2.city(h)); status.text = "📍 ${h.name}" + (nextPass?.let { " · ISS agla pass: " + IssPasses.text(it, System.currentTimeMillis()) } ?: "") }
                else status.text = "📍 Location/shahar nahi mila — Settings mein apna shahar likho ya location do" }
            else -> RadarJs.focus(p)?.let { js(it) }
        }
    }

    // ---------------------------------------------------------------- v1.29 layers / tap-to-explain / pass / cams / guide
    private fun refreshChips() { for ((k, c) in layerChips) { val on = layers[k] == true
        c.setTextColor(if (on) 0xFF04121A.toInt() else 0xFFFCC565.toInt()); c.background = UiKit.bg(this, if (on) 0xFF40E6FF.toInt() else 0xFF0A343F.toInt(), 14, 0xFF04717F.toInt(), 1f) } }
    fun layerOn(k: String) = layers[k] == true
    fun setLayer(k: String, on: Boolean, speak: Boolean) {
        if (k !in layers) return
        layers[k] = on; refreshChips(); js(RadarJs2.layer(k, on))
        if (on) when (k) { "weather" -> loadWeather(); "flights" -> loadFlights(); "cams" -> { js(RadarJs2.cams(RadarCams.ALL)); status.text = "📷 ${RadarCams.ALL.size} live cams — sirf official/public channels. Pin pe tap karo." } }
        val line = when (k) { "weather" -> if (on) "Mausam layer on — India ke shehron ka live temperature." else "Mausam layer band."
            "flights" -> if (on) "Live flights on. ${RadarFlights.COVERAGE}" else "Flights band."
            "cams" -> if (on) "Live cams on — sirf official aur public cameras. Kisi pin pe tap karo." else "Live cams band."
            "iss" -> if (on) "ISS dikha raha hoon." else "ISS chhupa diya."; else -> if (on) "Bhukamp dikha raha hoon." else "Bhukamp chhupa diye." }
        if (speak) try { Assistant.say("🌍 $line") } catch (_: Throwable) {}
        hud()
    }
    private fun loadHome() {
        Thread {
            val me = myLocation()
            val c = me?.let { City(RadarWx.CITIES.minByOrNull { k -> RadarGeo.distanceKm(it.first, it.second, k.lat, k.lon) }?.takeIf { k -> RadarGeo.distanceKm(it.first, it.second, k.lat, k.lon) < 40 }?.name ?: "Aap", it.first, it.second) }
                ?: RadarPlace.resolve(try { Prefs.city } catch (_: Throwable) { "" }) { u -> RadarNet.http(u) }
            runOnUiThread { if (!isFinishing) { home = c; js(RadarJs2.cities(RadarWx.CITIES, c)); hud(); if (intent.getStringExtra(EXTRA_PLACE) == "me") focusPlace("me"); if (tle != null) computePass() } }
        }.start()
    }
    private fun loadPass() {
        val sp = getSharedPreferences("radar", MODE_PRIVATE)
        val cached = Tle.parse(sp.getString("tle", null))?.takeIf { System.currentTimeMillis() - sp.getLong("tleAt", 0) < 12 * 3_600_000L }
        if (cached != null) { tle = cached; computePass(); return }
        Thread {
            val t = Tle.parse(RadarNet.http(RadarPlace.TLE_URL)) ?: Tle.parse(sp.getString("tle", null))
            if (t != null && t.l1 != Tle.parse(sp.getString("tle", null))?.l1) sp.edit().putString("tle", "${t.name}\n${t.l1}\n${t.l2}").putLong("tleAt", System.currentTimeMillis()).apply()
            runOnUiThread { if (!isFinishing) { tle = t; computePass() } }
        }.start()
    }
    private fun computePass() {
        val t = tle ?: return; val h = home ?: RadarPlace.DEFAULT
        Thread {
            val list = try { IssPasses.find(t, h.lat, h.lon, System.currentTimeMillis()) } catch (_: Throwable) { emptyList() }
            runOnUiThread { if (isFinishing) return@runOnUiThread
                nextPass = IssPasses.next(list)
                val txt = nextPass?.let { "🛰️ Agla pass (${h.name}): " + IssPasses.text(it, System.currentTimeMillis()) } ?: "🛰️ Agle 3 din mein ${h.name} ke upar koi achha ISS pass nahi"
                js("setPass(${org.json.JSONObject.quote(txt)})"); hud()
                if (intent.getBooleanExtra(EXTRA_PASS, false)) { intent.removeExtra(EXTRA_PASS); speakPass(true) } }
        }.start()
    }
    fun speakPass(force: Boolean) {
        val p = nextPass
        val line = if (p != null) IssPasses.spoken(p, System.currentTimeMillis()) + (if (home == null) " (Delhi ke hisaab se — apna shahar Settings mein likho.)" else "") else if (tle == null) "ISS ka orbit data abhi load nahi hua, internet check karo." else "Agle 3 din mein aapke upar koi achha ISS pass nahi hai."
        try { Assistant.say("🛰️ $line") } catch (_: Throwable) {}
    }
    fun showWeather(list: List<Wx>) { wx = list; js(RadarJs2.weather(list)); if (list.isNotEmpty()) status.text = "🌦️ Mausam: ${list.size} shehar · Open-Meteo · ${RadarText.istClock(System.currentTimeMillis())}"; hud() }
    fun showFlights(list: List<Flight>, src: String) { flights = list; js(RadarJs2.flights(list)); status.text = if (list.isEmpty()) "✈️ Abhi koi flight data nahi mila (community feed) — thodi der baad" else "✈️ ${list.size} live flights · $src · India coverage patchy"; hud() }
    private fun loadWeather() {
        val cs = RadarWx.CITIES + listOfNotNull(home?.takeIf { h -> RadarWx.CITIES.none { it.name == h.name } })
        Thread { val l = RadarWx.parse(RadarNet.http(RadarWx.url(cs)), cs); runOnUiThread { if (!isFinishing) { if (l.isEmpty()) status.text = "🌦️ Mausam load nahi hua — internet check karo" else showWeather(l) } } }.start()
        main.postDelayed({ if (!stopped && layerOn("weather")) loadWeather() }, 15 * 60_000L)
    }
    private fun loadFlights() {
        val pts = RadarFlights.HUBS + listOfNotNull(home)
        Thread {
            val got = pts.map { c -> try { RadarFlights.parseAdsb(RadarNet.http(RadarFlights.adsbLol(c.lat, c.lon))) } catch (_: Throwable) { emptyList() } }
            var all = RadarFlights.merge(got); var src = "adsb.lol"
            if (all.isEmpty()) { all = RadarFlights.merge(listOf(RadarFlights.parseOpenSky(RadarNet.http(RadarFlights.OPENSKY_INDIA)))); src = "OpenSky" }
            runOnUiThread { if (!isFinishing) showFlights(all, src) }
        }.start()
        main.postDelayed({ if (!stopped && layerOn("flights")) loadFlights() }, 30_000L)
    }
    /** From the globe: "kind:id". */
    fun tapped(id: String) {
        selected = id
        if (id.startsWith("cam:")) RadarCams.ALL.firstOrNull { it.id == id.removePrefix("cam:") }?.let { playCam(it) }
        if (id.startsWith("flight:")) flights.firstOrNull { it.hex == id.removePrefix("flight:") }?.let { f -> js("showCard(${org.json.JSONObject.quote("✈️ " + f.call.ifBlank { f.hex })},${org.json.JSONObject.quote(RadarExplain.flight(f))})") }
        if (id.isNotBlank()) explainSelected(spoken = getSharedPreferences("radar", MODE_PRIVATE).getBoolean("tapSpeak", true))
    }
    fun explainText(): String {
        val id = selected; val k = id.substringBefore(':'); val v = id.substringAfter(':', "")
        return when (k) {
            "iss" -> RadarExplain.iss(lastIss, nextPass?.let { IssPasses.text(it, System.currentTimeMillis()) })
            "quake" -> quakes?.firstOrNull { it.id == v }?.let { RadarExplain.quake(it) }
            "flight" -> flights.firstOrNull { it.hex == v }?.let { RadarExplain.flight(it) }
            "wx" -> wx.firstOrNull { it.city.name == v }?.let { RadarExplain.weather(it) }
            "cam" -> RadarCams.ALL.firstOrNull { it.id == v }?.let { RadarExplain.cam(it) }
            "city" -> v.removePrefix("📍 ").let { n -> wx.firstOrNull { it.city.name == n }?.let { RadarExplain.weather(it) } ?: "📍 Ye $n hai." + (if (n == home?.name) nextPass?.let { " ISS agla pass: " + IssPasses.text(it, System.currentTimeMillis()) + "." }.orEmpty() else "") }
            else -> null
        } ?: RadarExplain.nothing()
    }
    fun explainSelected(spoken: Boolean = true) { val t = explainText(); status.text = t; if (spoken) try { Assistant.say(t) } catch (_: Throwable) {} }
    fun playCam(c: LiveCam) {
        playing = c; closeCam(false)
        val st = stageRef ?: return
        val box = FrameLayout(this).apply { setBackgroundColor(0xEE000000.toInt()) }
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(8), dp(8), dp(8), dp(8)) }
        col.addView(TextView(this).apply { text = "📷 ${c.name}\n${c.place} · ${c.who}${if (c.note.isNotBlank()) " · ${c.note}" else ""}"; setTextColor(0xFFFCC565.toInt()); textSize = 13f })
        if (liveWeb) {
            val w = WebView(this); w.settings.javaScriptEnabled = true; w.settings.mediaPlaybackRequiresUserGesture = false; w.settings.domStorageEnabled = true
            w.webChromeClient = WebChromeClient(); w.webViewClient = WebViewClient(); w.setBackgroundColor(Color.BLACK)
            w.loadDataWithBaseURL("https://com.nishant.jarvis/", RadarCams.embedHtml(c), "text/html", "utf-8", null)
            camWeb = w; col.addView(w, LinearLayout.LayoutParams(-1, dp(210)).apply { topMargin = dp(6) })
        } else col.addView(TextView(this).apply { text = "▶ ${c.name} (in-app YouTube player)"; setTextColor(Color.WHITE); gravity = Gravity.CENTER; setBackgroundColor(0xFF111111.toInt()) }, LinearLayout.LayoutParams(-1, dp(210)).apply { topMargin = dp(6) })
        val btns = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, dp(6), 0, 0) }
        btns.addView(chip("▶ YouTube mein kholo", "YouTube app mein kholo") { try { startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(RadarCams.watchUrl(c)))) } catch (_: Throwable) {} })
        btns.addView(chip("✕ Band", "Camera band karo") { closeCam(true) })
        col.addView(btns)
        box.addView(col, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))
        st.addView(box, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM)); camBox = box
    }
    fun closeCam(clear: Boolean) { camWeb?.let { try { it.destroy() } catch (_: Throwable) {} }; camWeb = null; camBox?.let { stageRef?.removeView(it) }; camBox = null; if (clear) playing = null }
    fun showGuide() { guideShowing = true; js(RadarJs2.guide(RadarExplain.GUIDE)); if (!liveWeb) hud() }
    fun guideDone() { guideShowing = false; getSharedPreferences("radar", MODE_PRIVATE).edit().putBoolean("guide129", true).apply(); hud() }

    private fun myLocation(): Pair<Double, Double>? = try {
        if (checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) != PackageManager.PERMISSION_GRANTED && checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) null
        else { val lm = getSystemService(Context.LOCATION_SERVICE) as LocationManager
            (lm.getProviders(true).mapNotNull { p -> try { lm.getLastKnownLocation(p) } catch (_: SecurityException) { null } }.maxByOrNull { it.time })?.let { it.latitude to it.longitude } }
    } catch (_: Throwable) { null }
    private fun maybeAskLocation() {
        val sp = getSharedPreferences("radar", MODE_PRIVATE)
        if (sp.getBoolean("askedLoc", false) || !liveWeb) return
        if (checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED) return
        sp.edit().putBoolean("askedLoc", true).apply()
        try { requestPermissions(arrayOf(Manifest.permission.ACCESS_COARSE_LOCATION), 2601) } catch (_: Throwable) {}
    }

    private fun tick() {
        if (stopped) return
        Thread {
            val p = try { RadarNet.iss() } catch (_: Throwable) { null }
            val me = myLocation()
            runOnUiThread { if (!isFinishing) showIss(p, me) }
        }.start()
        main.postDelayed({ tick() }, 5000)
    }
    private fun loadQuakes() {
        val w = week
        Thread { val q = try { RadarNet.quakes(w) } catch (_: Throwable) { null }; runOnUiThread { if (!isFinishing && w == week) showQuakes(q) } }.start()
        main.postDelayed({ if (!stopped) loadQuakes() }, 5 * 60_000L)
    }
    fun showIss(p: IssPos?, me: Pair<Double, Double>?) {
        if (p == null) { if (lastIss == null) offline(true); return }
        offline(false)
        val asc = Orbit.ascending(prevLat ?: lastIss?.lat, p.lat); prevLat = lastIss?.lat ?: p.lat
        val first = lastIss == null; lastIss = p
        val dist = me?.let { RadarGeo.distanceKm(it.first, it.second, p.lat, p.lon) }
        js(RadarJs.iss(p, Orbit.track(p.lat, p.lon, asc), follow = first && focus != RadarCmd.Focus.QUAKES && intent.getStringExtra(EXTRA_PLACE) == null, distKm = dist))
        js("setStatus(${org.json.JSONObject.quote("Update: " + RadarText.istClock(System.currentTimeMillis()) + " · " + p.source)})")
        status.text = "🛰️ ISS ${"%.1f".format(p.lat)}°, ${"%.1f".format(p.lon)}° · ${RadarGeo.region(p.lat, p.lon)} · ${RadarText.kmh(p.velKmh)} km/h · update ${RadarText.istClock(System.currentTimeMillis())}"
        hud(); maybeSpeak()
    }
    fun showQuakes(q: List<Quake>?) {
        if (q == null) { if (quakes == null) offline(lastIss == null) ; return }
        quakes = q; js(RadarJs.quakes(q, week))
        if (focus == RadarCmd.Focus.QUAKES && q.isNotEmpty() && intent.getStringExtra(EXTRA_PLACE) == null) { val b = q.first(); js("focus(${b.lon}, ${b.lat}, 1.2)") }
        hud(); maybeSpeak()
    }
    private fun hud() {
        val ph = placeholder ?: return
        val p = lastIss; val q = quakes
        ph.text = buildString {
            append("🌍 Holographic globe (WebView)\n\n")
            if (p != null) append("🛰️ ISS  ${"%.2f".format(p.lat)}°, ${"%.2f".format(p.lon)}°\n${p.altKm.toInt()} km · ${RadarText.kmh(p.velKmh)} km/h\n${RadarGeo.region(p.lat, p.lon)} ke upar\n\n")
            if (q != null && layerOn("quakes")) { append("🔴 Bhukamp M4.5+ (${if (week) "7 din" else "24 ghante"}): ${q.size}\n"); q.firstOrNull()?.let { append("Sabse bada: M${RadarText.mag(it.mag)} ${RadarGeo.shortPlace(it.place)}\n${RadarText.ist(it.timeMs)}\n") } }
            nextPass?.let { append("\n🛰️ Agla pass (${(home ?: RadarPlace.DEFAULT).name}): ${IssPasses.text(it, System.currentTimeMillis())}\n") }
            if (layerOn("weather") && wx.isNotEmpty()) append("\n🌦️ " + wx.take(6).joinToString(" · ") { "${it.city.name} ${RadarWx.emoji(it.code)}${it.tempC.roundToInt()}°" } + "\n")
            if (layerOn("flights")) append("\n✈️ Live flights: ${flights.size} (India coverage patchy)\n")
            if (layerOn("cams")) append("\n📷 Live cams: " + RadarCams.ALL.joinToString(" · ") { it.name.substringBefore(" —") } + "\n")
            if (guideShowing) append("\n— GUIDE —\n" + RadarExplain.GUIDE.joinToString("\n"))
        }
    }
    private fun offline(on: Boolean) {
        js("setOffline(${if (on) org.json.JSONObject.quote(RadarText.OFFLINE) else "''"})")
        if (on) status.text = RadarText.OFFLINE
    }
    private fun maybeSpeak() {
        if (spoke) return
        val need = when (focus) { RadarCmd.Focus.ISS -> lastIss != null; RadarCmd.Focus.QUAKES -> quakes != null; else -> lastIss != null && quakes != null }
        if (need) speak(false)
    }
    private fun speak(force: Boolean) {
        if (spoke && !force) return
        spoke = true
        val line = RadarText.summary(lastIss, quakes, week, focus)
        try { Assistant.say("🌍 $line") } catch (_: Throwable) {}
    }
}
