package com.nishant.jarvis

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.location.LocationManager
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.TextView
import org.json.JSONObject
import java.lang.ref.WeakReference
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

/** v1.47 network for JARVIS Earth: identifying User-Agent, ≥1.1 s between calls to the same host (Nominatim/OSRM/FOSSGIS rule), small cache. [http] is swappable for tests. */
object EarthNet {
    @JvmStatic var http: (String) -> String? = { u -> get(u) }
    private val last = HashMap<String, Long>()
    private val cache = object : LinkedHashMap<String, String>(64, 0.75f, true) { override fun removeEldestEntry(e: MutableMap.MutableEntry<String, String>?) = size > 60 }
    @JvmStatic var sleeper: (Long) -> Unit = { Thread.sleep(it) }
    fun gate(host: String, now: () -> Long = { System.currentTimeMillis() }) {
        val wait: Long
        synchronized(last) { val l = last[host] ?: 0L; val t = now(); wait = (l + EarthPolicy.MIN_GAP_MS - t).coerceAtLeast(0); last[host] = t + wait }
        if (wait > 0) sleeper(wait)
    }
    fun cached(u: String): String? {
        synchronized(cache) { cache[u] }?.let { return it }
        try { gate(URL(u).host) } catch (_: Exception) {}
        val r = http(u) ?: return null
        synchronized(cache) { cache[u] = r }
        return r
    }
    fun get(u: String): String? = try {
        val c = URL(u).openConnection() as HttpURLConnection
        c.connectTimeout = 8000; c.readTimeout = 12000; c.setRequestProperty("User-Agent", EarthPolicy.UA); c.setRequestProperty("Accept-Language", "en,hi")
        if (c.responseCode in 200..299) c.inputStream.bufferedReader().use { it.readText() } else null
    } catch (_: Exception) { null }
    fun clearForTests() { synchronized(last) { last.clear() }; synchronized(cache) { cache.clear() } }
}

/** JS → Android. Every call lands on the UI thread; network goes to [EarthActivity.bg]. */
class EarthBridge(private val a: WeakReference<EarthActivity>) {
    private fun ui(f: (EarthActivity) -> Unit) { a.get()?.let { r -> r.runOnUiThread { if (!r.isFinishing) f(r) } } }
    @JavascriptInterface fun onReady() = ui { it.pageReady() }
    @JavascriptInterface fun onStatus(t: String) = ui { it.status(t) }
    @JavascriptInterface fun onState(json: String) = ui { it.saveState(json) }
    @JavascriptInterface fun onLayer(k: String, on: Boolean) = ui { it.layerChanged(k, on) }
    @JavascriptInterface fun search(id: Int, q: String, lat: Double, lon: Double) = ui { it.search(id, q, lat, lon) }
    @JavascriptInterface fun submit(q: String) = ui { it.searchAndGo(q) }
    @JavascriptInterface fun route(id: Int, a: String, b: String, mode: String) = ui { it.routeIds(id, a, b, mode) }
    @JavascriptInterface fun routeWords(from: String, to: String, mode: String) = ui { it.routeWords(from, to, mode) }
    @JavascriptInterface fun needRain() = ui { it.loadRain() }
    @JavascriptInterface fun needLocation() = ui { it.locate(fly = true) }
    @JavascriptInterface fun mic() = ui { it.mic() }
    @JavascriptInterface fun openClassic() = ui { it.openClassic() }
    @JavascriptInterface fun share(name: String, lat: Double, lon: Double) = ui { it.sharePlace(name, lat, lon) }
    @JavascriptInterface fun navigate(lat: Double, lon: Double, mode: String) = ui { it.navigate(lat, lon, mode) }
    @JavascriptInterface fun onTap(kind: String, props: String) = ui { it.tapped(kind, props) }
    @JavascriptInterface fun onLongPress(lat: Double, lon: Double) = ui { it.longPress(lat, lon) }
    @JavascriptInterface fun saveHome(lat: Double, lon: Double) = ui { EarthExec.setHome(it, EPlace("Ghar", "", lat, lon, "home")) }
    @JavascriptInterface fun onPlace(json: String) {}
    @JavascriptInterface fun onRoute(json: String) {}
}

/** 🌏 JARVIS Earth: MapLibre GL JS globe (bundled in assets/earth, served from an https asset origin) + free keyless tiles + live Radar layers. */
class EarthActivity : Activity() {
    companion object {
        const val EXTRA_ACTION = "earth_action"   // open | globe | me | show | route | layer
        const val EXTRA_PLACE = "earth_place"; const val EXTRA_FROM = "earth_from"; const val EXTRA_TO = "earth_to"; const val EXTRA_MODE = "earth_mode"
        const val EXTRA_PICK_KIND = "earth_pick_kind"; const val EXTRA_PICK_ID = "earth_pick_id"; const val EXTRA_PICK_ON = "earth_pick_on"
        const val EXTRA_PLACE_JSON = "earth_place_json"; const val EXTRA_ROUTE_JSON = "earth_route_json"
        const val EXTRA_3D = "earth_3d"   // v1.62: route → terrain on + ~25 s fly-through
        const val ORIGIN = "https://appassets.androidplatform.net"
        const val PAGE = "$ORIGIN/earth/earth.html"
        /** Robolectric has no real WebView → a native placeholder, and every JS call is recorded in [jsLog]. */
        @JvmStatic var liveWeb = true
        @JvmStatic var current: WeakReference<EarthActivity>? = null
        fun open(): EarthActivity? = current?.get()?.takeIf { !it.isFinishing && !it.isDestroyed }
        /** Asset path for an intercepted request, or null (not ours / path escape). Pure → tested. */
        fun assetFor(url: String): String? {
            if (!url.startsWith("$ORIGIN/earth/")) return null
            val p = url.removePrefix("$ORIGIN/").substringBefore('?').substringBefore('#')
            return if (p.contains("..") || !Regex("^earth/[A-Za-z0-9_.-]+$").matches(p)) null else p
        }
        fun mime(p: String) = when (p.substringAfterLast('.')) { "html" -> "text/html"; "js" -> "application/javascript"; "css" -> "text/css"; "json" -> "application/json"; "png" -> "image/png"; else -> "text/plain" }
        fun intent(ctx: Context, action: String) = Intent(ctx, EarthActivity::class.java).putExtra(EXTRA_ACTION, action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
    }
    val bg = Executors.newFixedThreadPool(2)
    private val main = Handler(Looper.getMainLooper())
    private var web: WebView? = null
    private var placeholder: TextView? = null
    private var ready = false
    private val queue = ArrayList<String>()
    val jsLog = ArrayList<String>()
    var cfg = EarthLayers.Cfg(); private set
    var me: EPlace? = null; private set
    var lastRoute: ERoute? = null; private set
    var lastPlace: EPlace? = null; private set
    private var stopped = true
    private var tle: Tle? = null
    private var passText: String? = null

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        current = WeakReference(this)
        try { Prefs.init(this) } catch (_: Throwable) {}
        val sp = getSharedPreferences("earth", MODE_PRIVATE)
        cfg = EarthLayers.Cfg.parse(sp.getString("cfg", null))
        val root = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        if (liveWeb) {
            val w = WebView(this)
            w.settings.javaScriptEnabled = true; w.settings.domStorageEnabled = true
            w.settings.allowFileAccess = false; w.settings.allowContentAccess = false
            w.setBackgroundColor(Color.BLACK); w.webChromeClient = WebChromeClient()
            w.webViewClient = object : WebViewClient() {
                override fun shouldInterceptRequest(view: WebView?, req: WebResourceRequest?): WebResourceResponse? {
                    val p = assetFor(req?.url?.toString() ?: return null) ?: return null
                    return try { WebResourceResponse(mime(p), "utf-8", assets.open(p)).apply { responseHeaders = mapOf("Access-Control-Allow-Origin" to "*", "Cache-Control" to "max-age=86400") } } catch (_: Exception) { null }
                }
                override fun shouldOverrideUrlLoading(view: WebView?, req: WebResourceRequest?): Boolean {
                    val u = req?.url ?: return false
                    if (u.host == "appassets.androidplatform.net") return false
                    try { startActivity(Intent(Intent.ACTION_VIEW, u)) } catch (_: Throwable) {}; return true   // attribution links → browser
                }
            }
            w.addJavascriptInterface(EarthBridge(WeakReference(this)), "JEarth")
            w.loadUrl(PAGE)
            web = w; root.addView(w, FrameLayout.LayoutParams(-1, -1))
        } else {
            placeholder = TextView(this).apply { setTextColor(0xFF9FF3FF.toInt()); textSize = 14f; gravity = Gravity.CENTER; setPadding(40, 40, 40, 40); text = "🌏 Karen Earth (WebGL map)\n\nGlobe → gali tak zoom · 3D buildings · satellite · rasta" }
            root.addView(placeholder, FrameLayout.LayoutParams(-1, -1))
        }
        setContentView(root)
        val lite = try { getSharedPreferences("radar", MODE_PRIVATE).getBoolean("lite", false) } catch (_: Throwable) { false }
        js(EarthJs.start(cfg, lite || "lite" in cfg.on))
        if (!liveWeb) pageReady()
        handle(intent)
        maybeAskLocation()
        locate(fly = intent.getStringExtra(EXTRA_ACTION) == "me")
        loadPass()
    }
    override fun onNewIntent(i: Intent?) { super.onNewIntent(i); if (i != null) { setIntent(i); handle(i) } }
    override fun onStart() { super.onStart(); stopped = false; tick(); loadQuakes() }
    override fun onStop() { stopped = true; main.removeCallbacksAndMessages(null); super.onStop() }
    override fun onDestroy() { try { web?.destroy() } catch (_: Throwable) {}; bg.shutdownNow(); if (current?.get() === this) current = null; super.onDestroy() }

    /** Voice/tool → screen. */
    fun handle(i: Intent) {
        // v1.47: a location link from another app (geo:, Google Maps link, or shared text) → only the link is read, never our own extras.
        if (i.action == Intent.ACTION_VIEW || i.action == Intent.ACTION_SEND) {
            val t = linkTarget(i)
            if (t != null) openLink(t) else { js(EarthJs.toast("🔗 Is link mein jagah samajh nahi aayi — upar search mein naam likho")); say("Is link mein jagah nahi mili.") }
            return
        }
        when (i.getStringExtra(EXTRA_ACTION)) {
            "globe" -> js("E.globe()")
            "me" -> locate(fly = true)
            "show" -> { val pj = i.getStringExtra(EXTRA_PLACE_JSON); val p = EPlace.fromJson(pj?.let { try { JSONObject(it) } catch (_: Exception) { null } })
                if (p != null) showPlace(p) else i.getStringExtra(EXTRA_PLACE)?.let { searchAndGo(it) } }
            "trip" -> i.getStringExtra(EXTRA_ROUTE_JSON)?.let { tj -> js("E.showTrip($tj)") }   // v1.62: trip planner → own 3D map + fly-through
            "route" -> { val rj = i.getStringExtra(EXTRA_ROUTE_JSON)
                if (rj != null) js("E.showRoute($rj)") else routeWords(i.getStringExtra(EXTRA_FROM).orEmpty(), i.getStringExtra(EXTRA_TO).orEmpty(), i.getStringExtra(EXTRA_MODE) ?: "car")
                if (i.getBooleanExtra(EXTRA_3D, false)) js("E.fly3d()") }
            "layer" -> { val k = i.getStringExtra(EXTRA_PICK_KIND); val id = i.getStringExtra(EXTRA_PICK_ID); if (k != null && id != null) apply(EarthLayers.Pick(k, id, i.getBooleanExtra(EXTRA_PICK_ON, true))) }
        }
    }
    /** Last location link opened (tests + "share" card). */
    var lastLink: EarthLink.Target? = null; private set
    fun linkTarget(i: Intent): EarthLink.Target? = when (i.action) {
        Intent.ACTION_VIEW -> i.dataString?.takeIf { it.length <= 4_000 && IntentGuard.schemeOk(i.data?.scheme, setOf("geo", "https", "http")) }?.let { EarthLink.parse(it) }   // v1.68: validated
        Intent.ACTION_SEND -> EarthLink.fromShared(IntentGuard.text(i) ?: IntentGuard.subject(i))
        else -> null
    }
    fun openLink(t: EarthLink.Target) {
        lastLink = t
        when (t) {
            is EarthLink.Target.Pin -> showPlace(EPlace(t.label.ifBlank { "Shared location" }, "%.5f, %.5f · link se".format(java.util.Locale.US, t.lat, t.lon), t.lat, t.lon, "pin", "link")).also { js(EarthJs.toast("📍 Location link → Karen Earth", 5000)) }
            is EarthLink.Target.Search -> { js(EarthJs.toast(EarthLink.said(t))); searchAndGo(t.query) }
            is EarthLink.Target.Route -> { js(EarthJs.toast(EarthLink.said(t))); routeWords(t.from, t.to, t.mode) }
            is EarthLink.Target.Short -> { js(EarthJs.toast(EarthLink.said(t))); bg.execute {
                val r = try { EarthLink.resolve(t) } catch (_: Throwable) { null }
                runOnUiThread { if (!isFinishing) {
                    val next = r ?: EarthLink.offlineFallback(t)
                    if (next != null) { if (r == null) js(EarthJs.toast("📶 Chhota link khulne ko internet chahiye — naam se dhoondh raha hu")); openLink(next) }
                    else { js(EarthJs.toast("📶 Chhota maps link kholne ko internet chahiye. Upar search mein jagah ka naam likho.", 7000)); js("E.focusSearch()"); say("Is chhote link ke liye internet chahiye.") }
                } }
            } }
        }
    }
    fun js(s: String) { jsLog += s; val w = web ?: return; if (!ready) { queue += s; return }; try { w.evaluateJavascript(s, null) } catch (_: Throwable) {} }
    fun pageReady() { ready = true; val w = web; if (w != null) queue.forEach { s -> try { w.evaluateJavascript(s, null) } catch (_: Throwable) {} }; queue.clear(); dayNight() }
    fun status(t: String) { try { android.util.Log.i("JarvisEarth", t) } catch (_: Throwable) {} }
    fun saveState(json: String) { try { val o = JSONObject(json); cfg = EarthLayers.Cfg.parse(o.toString()); getSharedPreferences("earth", MODE_PRIVATE).edit().putString("cfg", cfg.json()).apply() } catch (_: Exception) {} }
    fun layerChanged(k: String, on: Boolean) {
        cfg = cfg.apply(EarthLayers.Pick("layer", k, on))
        if (on) when (k) { "weather" -> loadWeather(); "flights" -> loadFlights(); "iss" -> tick(); "quakes" -> loadQuakes() }
    }
    fun apply(p: EarthLayers.Pick) { cfg = cfg.apply(p); js(EarthLayers.js(p)) }
    fun showPlace(p: EPlace) { lastPlace = p; js(EarthJs.place(p)) }

    // ------------------------------------------------------------------ search + routes (network off the UI thread, policy-respecting)
    fun search(id: Int, q: String, lat: Double, lon: Double) = bg.execute {
        val l = EarthSearch.parsePhoton(EarthNet.cached(EarthSearch.photonUrl(q, lat, lon)))
        runOnUiThread { if (!isFinishing) js(EarthJs.search(id, EarthSearch.rank(l, q))) }
    }
    fun searchAndGo(q: String) = bg.execute {
        val c = me
        val l = EarthSearch.find(q, c?.lat, c?.lon) { EarthNet.cached(it) }
        runOnUiThread { if (!isFinishing) { if (l.isEmpty()) say("\"$q\" map pe nahi mila.") else { showPlace(l.first()); say("📍 ${l.first().name}" + (l.first().sub.takeIf { it.isNotBlank() }?.let { ", ${it.substringBefore(",")}" } ?: "")) } } }
    }
    fun routeIds(id: Int, a: String, b: String, mode: String) = bg.execute {
        val pa = EPlace.fromJson(try { JSONObject(a) } catch (_: Exception) { null }); val pb = EPlace.fromJson(try { JSONObject(b) } catch (_: Exception) { null })
        val r = if (pa != null && pb != null) EarthRoute.find(mode, pa, pb) { EarthNet.cached(it) } else null
        runOnUiThread { if (!isFinishing) { lastRoute = r; js(EarthJs.routeResult(id, r)); if (r != null && pa != null && pb != null) say(EarthRoute.spoken(r, pa.name, pb.name)) } }
    }
    fun routeWords(from: String, to: String, mode: String) = bg.execute {
        val res = EarthExec.resolveRoute(this, from, to, mode, me)
        runOnUiThread { if (!isFinishing) {
            if (res.error != null) say(res.error) else { lastRoute = res.route; js(EarthJs.route(res.route!!, res.from!!, res.to!!)); say(EarthRoute.spoken(res.route, res.from.name, res.to.name)) } } }
    }

    // ------------------------------------------------------------------ live layers (same sources as Orbital Radar)
    private fun tick() {
        if (stopped) return
        if ("iss" in cfg.on) bg.execute {
            val p = RadarNet.iss(); val t = tle; val now = System.currentTimeMillis()
            val track = try { t?.let { EarthIss.track(it, now) } } catch (_: Throwable) { null } ?: p?.let { Orbit.track(it.lat, it.lon, true).map { q -> doubleArrayOf(q.second, q.first) } } ?: emptyList()
            val pos = p?.let { it.lat to it.lon } ?: t?.let { EarthIss.now(it, now) }
            if (pos != null) runOnUiThread { if (!isFinishing) js(EarthIss.js(pos.first, pos.second, p?.altKm ?: 420.0, p?.velKmh ?: 27_600.0, track, passText)) }
        }
        main.postDelayed({ tick() }, 5000L)
    }
    private fun dayNight() { js(EarthJs.dayNight(System.currentTimeMillis())); main.postDelayed({ if (!stopped) dayNight() }, 60_000L) }
    private fun loadQuakes() { if ("quakes" in cfg.on) bg.execute { val q = RadarNet.quakes(false); if (q != null) runOnUiThread { if (!isFinishing) js(EarthJs.quakes(q)) } } }
    private fun loadWeather() { bg.execute { val cs = RadarWx.CITIES + listOfNotNull(me?.let { City("📍", it.lat, it.lon) }); val w = RadarWx.parse(RadarNet.http(RadarWx.url(cs)), cs); runOnUiThread { if (!isFinishing) js(EarthJs.weather(w)) } } }
    private fun loadFlights() {
        bg.execute {
            val pts = RadarFlights.HUBS + listOfNotNull(me?.let { City("me", it.lat, it.lon) })
            var all = RadarFlights.merge(pts.map { c -> try { RadarFlights.parseAdsb(RadarNet.http(RadarFlights.adsbLol(c.lat, c.lon))) } catch (_: Throwable) { emptyList() } })
            if (all.isEmpty()) all = RadarFlights.merge(listOf(RadarFlights.parseOpenSky(RadarNet.http(RadarFlights.OPENSKY_INDIA))))
            runOnUiThread { if (!isFinishing) js(EarthJs.flights(all)) }
        }
        main.postDelayed({ if (!stopped && "flights" in cfg.on) loadFlights() }, 30_000L)
    }
    fun loadRain() = bg.execute { val r = EarthJs.parseRain(EarthNet.cached("https://api.rainviewer.com/public/weather-maps.json?t=" + System.currentTimeMillis() / 600_000)); runOnUiThread { if (!isFinishing) { if (r != null) js(EarthJs.rain(r.first, r.second)) else say("🌧️ Baarish ka data abhi nahi mila.") } } }
    private fun loadPass() {
        val sp = getSharedPreferences("radar", MODE_PRIVATE)
        Tle.parse(sp.getString("tle", null))?.let { tle = it }
        bg.execute {
            val t = tle?.takeIf { System.currentTimeMillis() - sp.getLong("tleAt", 0) < 12 * 3_600_000L } ?: Tle.parse(RadarNet.http(RadarPlace.TLE_URL))?.also { sp.edit().putString("tle", "${it.name}\n${it.l1}\n${it.l2}").putLong("tleAt", System.currentTimeMillis()).apply() } ?: tle
            tle = t
            val m = me
            if (t != null && m != null) { val pass = try { IssPasses.next(IssPasses.find(t, m.lat, m.lon, System.currentTimeMillis())) } catch (_: Throwable) { null }; passText = pass?.let { IssPasses.text(it, System.currentTimeMillis()) } }
        }
    }

    // ------------------------------------------------------------------ location
    fun locate(fly: Boolean) {
        val p = myLocation()
        if (p != null) { me = EPlace("Meri location", "", p.first, p.second, "me"); js(EarthJs.me(p.first, p.second)); if (fly) js("E.flyTo(${p.second},${p.first},15,55,0)") }
        else if (fly) bg.execute {
            val c = RadarPlace.resolve(try { Prefs.city } catch (_: Throwable) { "" }) { u -> RadarNet.http(u) }
            runOnUiThread { if (c != null) { me = EPlace(c.name, "", c.lat, c.lon, "city"); js("E.flyTo(${c.lon},${c.lat},12,45,0)") } else say("📍 Location nahi mili — location permission do ya Settings mein apna shahar likho.") }
        }
    }
    private fun myLocation(): Pair<Double, Double>? = try {
        if (checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) != PackageManager.PERMISSION_GRANTED && checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) null
        else { val lm = getSystemService(Context.LOCATION_SERVICE) as LocationManager
            (lm.getProviders(true).mapNotNull { p -> try { lm.getLastKnownLocation(p) } catch (_: SecurityException) { null } }.maxByOrNull { it.time })?.let { it.latitude to it.longitude } }
    } catch (_: Throwable) { null }
    private fun maybeAskLocation() {
        if (!liveWeb) return
        if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED) return
        val sp = getSharedPreferences("earth", MODE_PRIVATE); if (sp.getBoolean("askedLoc", false)) return
        sp.edit().putBoolean("askedLoc", true).apply()
        try { requestPermissions(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION), 2701) } catch (_: Throwable) {}
    }
    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) { super.onRequestPermissionsResult(requestCode, permissions, grantResults); if (requestCode == 2701) { locate(false); loadPass() } }

    // ------------------------------------------------------------------ misc
    fun mic() { try { if (!BottomFace.show(this, true)) Assistant.say("Bolo — kaunsi jagah dikhaun?") } catch (_: Throwable) { try { Assistant.say("Bolo — kaunsi jagah dikhaun?") } catch (_: Throwable) {} } }
    fun openClassic() { try { startActivity(Intent(this, RadarActivity::class.java)) } catch (_: Throwable) {} }
    fun sharePlace(name: String, lat: Double, lon: Double) {
        val t = "$name\nhttps://www.openstreetmap.org/?mlat=%.6f&mlon=%.6f#map=17/%.6f/%.6f".format(java.util.Locale.ENGLISH, lat, lon, lat, lon)
        try { startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, t), "Jagah share karo")) } catch (_: Throwable) {}
    }
    fun navigate(lat: Double, lon: Double, mode: String) {
        try { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(EarthRoute.navUri(lat, lon, mode))).setPackage("com.google.android.apps.maps")) }
        catch (_: Throwable) { try { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(EarthRoute.webUri(lat, lon, mode)))) } catch (_: Throwable) {} }
    }
    fun tapped(kind: String, props: String) {
        val o = try { JSONObject(props) } catch (_: Exception) { JSONObject() }
        val line = when (kind) {
            "iss-dot" -> "🛰️ Ye ISS hai — International Space Station, ${o.optDouble("alt", 420.0).toInt()} km upar, ~27,600 km/h." + (passText?.let { " Agla pass: $it" } ?: "")
            "quakes" -> "🔴 Bhukamp M${o.optDouble("mag")} — ${o.optString("place")}, ${o.optDouble("depth").toInt()} km gehra."
            "flights" -> "✈️ Flight ${o.optString("call")} — ${o.optInt("alt")} ft."
            "weather" -> "🌦️ ${o.optString("id")}: ${o.optInt("t")}°C"
            else -> return
        }
        say(line)
    }
    fun longPress(lat: Double, lon: Double) {
        val p = EPlace("Pin", "%.5f, %.5f".format(java.util.Locale.ENGLISH, lat, lon), lat, lon, "pin")
        lastPlace = p; js("E.showPlace(${p.json().put("keep", true)})")
    }
    private fun say(t: String) { try { Assistant.say(t) } catch (_: Throwable) {} }
}

/** v1.47 hands-free handlers for the 4 Earth tools (called from HandsFree.native). Network runs here (hands-free thread); screens open on the UI thread. */
object EarthExec {
    data class RouteRes(val route: ERoute?, val from: EPlace?, val to: EPlace?, val error: String?)
    @Volatile var ui: (() -> Unit) -> Unit = { r -> Handler(Looper.getMainLooper()).post(r) }
    @Volatile var location: ((Context) -> EPlace?)? = null

    fun home(ctx: Context): EPlace? = try {
        ctx.getSharedPreferences("earth", Context.MODE_PRIVATE).getString("home", null)?.let { EPlace.fromJson(JSONObject(it)) }
    } catch (_: Exception) { null }
    fun setHome(ctx: Context, p: EPlace) = ctx.getSharedPreferences("earth", Context.MODE_PRIVATE).edit().putString("home", p.copy(name = "Ghar").json().toString()).apply()
    private fun here(ctx: Context): EPlace? = location?.invoke(ctx) ?: EarthActivity.open()?.me ?: lastKnown(ctx) ?: cityPlace()
    private fun lastKnown(ctx: Context): EPlace? = try {
        if (ctx.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) != PackageManager.PERMISSION_GRANTED && ctx.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) null
        else { val lm = ctx.getSystemService(Context.LOCATION_SERVICE) as LocationManager
            lm.getProviders(true).mapNotNull { p -> try { lm.getLastKnownLocation(p) } catch (_: SecurityException) { null } }.maxByOrNull { it.time }?.let { EPlace("Meri location", "", it.latitude, it.longitude, "me") } }
    } catch (_: Throwable) { null }
    private fun cityPlace(): EPlace? = try { RadarPlace.resolve(Prefs.city) { RadarNet.http(it) }?.let { EPlace(it.name, "", it.lat, it.lon, "city") } } catch (_: Throwable) { null }

    /** "ghar" → saved home (else asks him to save it); blank/"yahan" → GPS; anything else → Photon/Nominatim biased near him. */
    fun resolveRoute(ctx: Context, from0: String, to0: String, mode: String, me0: EPlace?): RouteRes {
        val me = me0 ?: here(ctx)
        fun place(w: String, bias: EPlace?): EPlace? = when {
            EarthIntent.isHome(w) -> home(ctx)
            EarthIntent.isMe(w) -> me
            else -> EarthSearch.find(w, bias?.lat, bias?.lon) { EarthNet.cached(it) }.firstOrNull()
        }
        val from = place(from0, me)
            ?: return RouteRes(null, null, null, if (EarthIntent.isHome(from0)) "🏠 Ghar ka pata save nahi hai. Karen Earth mein ghar pe lamba dabao → \"🏠 Ghar save karo\"." else if (EarthIntent.isMe(from0)) "📍 Aapki location nahi mili — location on karo ya \"kahan se\" bolo." else "\"$from0\" nahi mila.")
        val to = place(to0, from) ?: return RouteRes(null, from, null, if (EarthIntent.isHome(to0)) "🏠 Ghar ka pata save nahi hai — map pe ghar pe lamba dabao." else "\"$to0\" nahi mila.")
        val r = EarthRoute.find(mode, from, to) { EarthNet.cached(it) } ?: return RouteRes(null, from, to, "🧭 Rasta server se jawab nahi aaya (free server busy). Thodi der baad bolo.")
        return RouteRes(r, from, to, null)
    }

    fun run(ctx: Context, name: String, a: Map<String, String>, heard: String): HfResults.R = when (name) {
        "earth_open" -> { val v = a["view"].orEmpty(); open(ctx, EarthActivity.intent(ctx, when (v) { "globe" -> "globe"; "me" -> "me"; else -> "open" }))
            HandsFree.show("earth_open", "🌏 Karen Earth khol raha hoon — 2 ungli se ghumao/tilt karo, upar search.", "Karen Earth khol raha hoon.") }
        "earth_search" -> {
            val q = a["place"].orEmpty().ifBlank { (EarthIntent.parse(heard) as? EarthIntent.I.Show)?.place.orEmpty() }
            if (q.isBlank()) HandsFree.show("earth_search", "📍 Kaunsi jagah dikhaun? Bolo: \"Taj Mahal dikhao\"")
            else {
                val me = here(ctx)
                val hit = EarthSearch.find(q, me?.lat, me?.lon) { EarthNet.cached(it) }.firstOrNull()
                if (hit == null) HandsFree.show("earth_search", "📍 \"$q\" map pe nahi mila — naam thoda alag bolke dekho.")
                else {
                    val st = a["style"]?.takeIf { it in EarthLayers.STYLES }
                    val i = EarthActivity.intent(ctx, "show").putExtra(EarthActivity.EXTRA_PLACE_JSON, hit.json().toString())
                    open(ctx, i); st?.let { s -> ui { EarthActivity.open()?.apply(EarthLayers.Pick("style", s)) } }
                    HandsFree.show("earth_search", "📍 ${hit.name}" + (hit.sub.takeIf { it.isNotBlank() }?.let { " — $it" } ?: "") + "\n🌏 Map pe 3D mein dikha raha hoon.",
                        "${hit.name} dikha raha hoon.", mapOf("title" to hit.name, "url" to "https://www.openstreetmap.org/?mlat=${hit.lat}&mlon=${hit.lon}#map=17/${hit.lat}/${hit.lon}", "lat" to "${hit.lat}", "lon" to "${hit.lon}"))
                }
            }
        }
        "earth_route" -> {
            val parsed = EarthIntent.parse(heard) as? EarthIntent.I.Route
            val to = a["to"].orEmpty().ifBlank { parsed?.to.orEmpty() }; val from = a["from"].orEmpty().ifBlank { parsed?.from.orEmpty() }
            val mode = a["mode"]?.takeIf { it in EarthRoute.MODES } ?: parsed?.mode ?: EarthRoute.modeOf(heard)
            if (to.isBlank()) HandsFree.show("earth_route", "🧭 Kahan jaana hai? Bolo: \"ghar se station ka rasta\"")
            else {
                val res = resolveRoute(ctx, from, to, mode, null)
                if (res.error != null) HandsFree.show("earth_route", res.error)
                else {
                    val r = res.route!!
                    val fly3d = a["view"] == "3d" || parsed?.view3d == true || Regex("(?i)\\b3\\s?d\\b").containsMatchIn(heard)   // v1.62
                    open(ctx, EarthActivity.intent(ctx, "route").putExtra(EarthActivity.EXTRA_ROUTE_JSON, EarthJs.routeJson(r).toString() + "," + res.from!!.json() + "," + res.to!!.json())
                        .putExtra(EarthActivity.EXTRA_3D, fly3d))
                    val steps = r.steps.take(6).joinToString("\n") { "• " + EarthRoute.step(it) }
                    HandsFree.show("earth_route", "🧭 ${res.from.name} → ${res.to.name} (${EarthRoute.modeWord(r.mode)})\n⏱️ ${EarthRoute.dur(r.durationS)} · 📏 ${EarthRoute.dist(r.distanceM)} (bina traffic)\n$steps",
                        EarthRoute.spoken(r, res.from.name, res.to.name), mapOf("title" to "${res.from.name} → ${res.to.name}", "text" to "${res.to.name}: ${EarthRoute.dist(r.distanceM)}, ${EarthRoute.dur(r.durationS)}", "url" to EarthRoute.webUri(res.to.lat, res.to.lon, r.mode)))
                }
            }
        }
        "earth_layer" -> {
            val p = EarthTools.pick(a, heard)
            if (p == null) HandsFree.show("earth_layer", "🛰️ Kaunsa view? satellite / raat / holo / terrain / baarish / 3D buildings / ISS / flights")
            else {
                val live = EarthActivity.open()
                if (live != null) ui { live.apply(p) }
                else open(ctx, EarthActivity.intent(ctx, "layer").putExtra(EarthActivity.EXTRA_PICK_KIND, p.kind).putExtra(EarthActivity.EXTRA_PICK_ID, p.id).putExtra(EarthActivity.EXTRA_PICK_ON, p.on))
                HandsFree.show("earth_layer", EarthLayers.said(p))
            }
        }
        else -> HandsFree.show(name, "❌ $name abhi nahi")
    }
    private fun open(ctx: Context, i: Intent) = ui { try { ctx.startActivity(i) } catch (_: Throwable) {} }
}
