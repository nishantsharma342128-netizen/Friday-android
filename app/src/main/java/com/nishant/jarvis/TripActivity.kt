package com.nishant.jarvis

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.view.View
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.lang.ref.WeakReference

/** v1.19 🧭 Trip Planner: input → route + map + costs + day plan + POIs; auto-saved to Meri Trips. */
class TripActivity : Activity() {
    companion object {
        const val EXTRA_QUERY = "query"
        const val EXTRA_TRIP = "trip_id"
        /** v1.62: a ready request from voice (defaults already applied) → plan at once, speak, open the 3D map. */
        const val EXTRA_REQ = "trip_req"
        const val EXTRA_3D = "trip_3d"
        /** Robolectric has no real WebView/tiles: tests switch to a placeholder. */
        @JvmStatic var liveMap = true
        @JvmStatic var testResult: TripResult? = null
        /** v1.62: the trip on JARVIS Earth's own 3D map (MapLibre: 3D buildings + terrain + OSRM line, no key) — one map engine in the app. */
        fun earthJson(t: TripResult, fly: Boolean = true): JSONObject {
            val o = mapData(t)
            val line = o.getJSONArray("line")
            if (line.length() > 1500) { val step = Math.ceil(line.length() / 1500.0).toInt(); val thin = JSONArray()
                for (i in 0 until line.length() step step) thin.put(line.get(i)); thin.put(line.get(line.length() - 1)); o.put("line", thin) }
            val m = t.req.mode ?: TripMode.OWN_BIKE
            o.put("title", "${t.from.name} → ${t.to.name}").put("summary", TripVoice.numbers(t)).put("km", t.route?.km ?: 0.0).put("hours", t.rideHours)
                .put("mode", if (m.twoWheeler) "bike" else "car").put("fly", fly).put("secs", 25)
            val days = JSONArray(); t.days.forEach { d -> days.put("Din ${d.day}: ${d.title}${if (d.km > 0) " (${d.km} km)" else ""}") }
            return o.put("days", days)
        }
        fun earthIntent(ctx: android.content.Context, t: TripResult, fly: Boolean = true): Intent =
            EarthActivity.intent(ctx, "trip").putExtra(EarthActivity.EXTRA_ROUTE_JSON, earthJson(t, fly).toString())
        fun mapData(t: TripResult): JSONObject {
            val stops = JSONArray()
            stops.put(JSONObject().put("lat", t.from.at.lat).put("lon", t.from.at.lon).put("label", "S").put("cls", "start").put("name", "Start: ${t.from.name}"))
            t.days.filter { it.stop != null && it.kind == "ride" }.forEach { d ->
                val end = d.stopName == t.to.name
                stops.put(JSONObject().put("lat", d.stop!!.lat).put("lon", d.stop.lon).put("label", if (end) "🏁" else "${d.day}").put("cls", if (end) "end" else "").put("name", "Din ${d.day} raat: ${d.stopName}"))
            }
            if (t.days.none { it.stopName == t.to.name && it.kind == "ride" }) stops.put(JSONObject().put("lat", t.to.at.lat).put("lon", t.to.at.lon).put("label", "🏁").put("cls", "end").put("name", t.to.name))
            val line = JSONArray(); (t.route?.line ?: emptyList()).forEach { line.put(JSONArray().put(it.lat).put(it.lon)) }
            val pois = JSONArray(); t.pois.take(60).forEach { pois.put(JSONObject().put("lat", it.at.lat).put("lon", it.at.lon).put("k", it.kind).put("n", it.name)) }
            return JSONObject().put("line", line).put("stops", stops).put("pois", pois)
        }
    }

    private lateinit var body: LinearLayout
    private lateinit var footer: LinearLayout
    private val main = Handler(Looper.getMainLooper())
    private var pendingReq: TripRequest? = null
    private var pendingField: String? = null
    private var selectedMode: TripMode? = null
    private var current: TripResult? = null
    private var poisLoading = false
    /** v1.62: started by voice → speak the summary and open the 3D map when the plan is ready. */
    private var voice = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        try { Prefs.init(this) } catch (_: Throwable) {}
        TripVoice.current = WeakReference(this)
        val (root, b, f) = UiKit.screen(this); body = b; footer = f
        setContentView(root)
        val test = testResult
        val id = intent.getStringExtra(EXTRA_TRIP)
        val reqJson = intent.getStringExtra(EXTRA_REQ)
        when {
            test != null -> showResult(test)
            id != null -> TripStore.get(this, id)?.let { showResult(it); if (intent.getBooleanExtra(EXTRA_3D, false)) open3d(it) } ?: showInput(null)
            reqJson != null -> try { voice = true; startPlan(TripRequest.fromJson(JSONObject(reqJson))) } catch (_: Exception) { showInput(null) }
            else -> showInput(intent.getStringExtra(EXTRA_QUERY))
        }
    }

    // ------------------------------------------------------------------ input
    private lateinit var freeText: EditText
    private lateinit var fFrom: EditText; private lateinit var fTo: EditText; private lateinit var fDays: EditText
    private lateinit var fBudget: EditText; private lateinit var fPeople: EditText
    private var questionBox: TextView? = null
    private var modeRow: View? = null

    private fun numberField(hint: String, v: String) = UiKit.field(this, hint, v).apply { inputType = InputType.TYPE_CLASS_NUMBER }

    fun showInput(query: String?) {
        body.removeAllViews(); footer.removeAllViews(); current = null
        body.addView(UiKit.appBar(this, "🧭 Trip Planner", { finish() }))
        body.addView(UiKit.helper(this, "Bolo ya likho, Friday route + kharcha + din-wise plan bana dega. Jaise:\n“Manali trip plan kar bike se 3 din 8000 budget”\n“Jaipur jana hai kiraye ki gaadi se”"))
        freeText = UiKit.field(this, "Manali bike se 3 din, 8000 budget", query ?: "").apply { isSingleLine = false; minLines = 2 }
        body.addView(freeText)
        body.addView(UiKit.section(this, "Kaise jaoge"))
        modeRow = modeChips(); body.addView(modeRow)
        body.addView(UiKit.section(this, "Details (khaali chhodo to upar wale text se)"))
        fFrom = UiKit.field(this, "Kahan se (khaali = location / home city)", ""); body.addView(fFrom)
        fTo = UiKit.field(this, "Kahan jaana hai", ""); body.addView(fTo)
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        fDays = numberField("Din", ""); fBudget = numberField("Budget ₹", ""); fPeople = numberField("Log", "")
        listOf(fDays, fBudget, fPeople).forEachIndexed { i, e -> row.addView(e, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, if (i == 1) 1.4f else 1f).apply { if (i > 0) marginStart = UiKit.dp(this@TripActivity, 8) }) }
        body.addView(row)
        questionBox = UiKit.text(this, "", 16f, UiKit.ACCENT, bold = true).apply { visibility = View.GONE; setPadding(0, UiKit.dp(context, 12), 0, 0) }
        body.addView(questionBox)
        body.addView(UiKit.secondary(this, "📒 Meri Trips") { startActivity(Intent(this, TripListActivity::class.java)) })
        body.addView(UiKit.ghost(this, "⚙️ Kharcha settings (petrol, mileage, kiraya)") { settingsDialog() })
        body.addView(UiKit.helper(this, "Map: © OpenStreetMap contributors · route: OSRM · jagah: Overpass · mausam: Open-Meteo. Kharcha sirf andaza hai, live price nahi."))
        footer.addView(UiKit.primary(this, "🧭 Plan banao") { submit() })
        if (!query.isNullOrBlank()) {
            // v1.62 "never block on the form": only a missing destination is asked (and spoken); mode / days get sensible defaults
            val asked = TripParser.parse(query).req
            val p = TripParser.quick(asked, TripVoice.lastMode(this))
            if (p.question == null) { voice = true; TripVoice.say("${p.req.to} ka trip plan kar raha hoon." + (TripParser.assumedLine(asked, p.req)?.let { " $it" } ?: "")); startPlan(p.req) }
            else { pendingReq = p.req; pendingField = p.field; ask(p.question); fill(p.req); TripVoice.askBack(this, p.req, p.field ?: "to", p.question) }
        }
    }

    private fun fill(r: TripRequest) {
        r.from?.let { fFrom.setText(it) }; r.to?.let { fTo.setText(it) }; r.days?.let { fDays.setText(it.toString()) }
        r.budget?.let { fBudget.setText(it.toString()) }; if (!r.peopleGuessed) fPeople.setText(r.people.toString())
        if (r.mode != null && r.mode != TripMode.RENT_ANY) { selectedMode = r.mode; refreshModes() }
    }

    private val modes = listOf(TripMode.OWN_BIKE, TripMode.OWN_CAR, TripMode.RENT_SCOOTY, TripMode.RENT_BIKE, TripMode.RENT_CAR, TripMode.BUS, TripMode.TRAIN, TripMode.FLIGHT)
    private fun modeChips(): View = UiKit.chips(this, modes.map { m ->
        UiKit.chip(this, "${m.emoji} ${m.label}", if (m == selectedMode) UiKit.ChipKind.OK else UiKit.ChipKind.NORMAL).apply {
            setOnClickListener { selectedMode = if (selectedMode == m) null else m; refreshModes() } } })
    private fun refreshModes() { val old = modeRow ?: return; val i = body.indexOfChild(old); if (i < 0) return; body.removeViewAt(i); modeRow = modeChips(); body.addView(modeRow, i) }

    private fun ask(q: String) { questionBox?.apply { text = "❓ $q"; visibility = View.VISIBLE } }

    private fun submit() {
        val text = freeText.text.toString().trim()
        val base = pendingReq?.let { prev -> if (text.isNotBlank()) TripParser.merge(prev, text, pendingField).req else prev } ?: TripParser.parse(text).req
        var r = base
        fFrom.text.toString().trim().takeIf { it.isNotBlank() }?.let { r = r.copy(from = it) }
        fTo.text.toString().trim().takeIf { it.isNotBlank() }?.let { r = r.copy(to = it) }
        fDays.text.toString().toIntOrNull()?.let { r = r.copy(days = it.coerceIn(1, 30)) }
        fBudget.text.toString().toIntOrNull()?.let { r = r.copy(budget = it) }
        fPeople.text.toString().toIntOrNull()?.let { r = r.copy(people = it.coerceIn(1, 30), peopleGuessed = false) }
        selectedMode?.let { r = r.copy(mode = it) }
        val p = TripParser.quick(r, TripVoice.lastMode(this))   // v1.62: no mode / days question, only "kahan jaana hai"
        if (p.question != null) { pendingReq = r; pendingField = p.field; ask(p.question); freeText.setText(""); return }
        pendingReq = null; startPlan(p.req)
    }

    /** v1.62: his spoken answer to the trip question (or "car se" / "4 din" after a plan) → merged and planned again. */
    fun voiceUpdate(r: TripRequest) { if (!isFinishing) { voice = true; startPlan(r) } }
    fun open3d(t: TripResult) { try { startActivity(earthIntent(this, t)) } catch (_: Throwable) {} }

    private fun here(): LatLon? = try { if (!Prefs.lastLat.isNaN()) LatLon(Prefs.lastLat, Prefs.lastLon) else null } catch (_: Throwable) { null }

    private fun startPlan(r: TripRequest) {
        body.removeAllViews(); footer.removeAllViews()
        body.addView(UiKit.appBar(this, "🧭 Plan ban raha hai", { showInput(null) }))
        val box = UiKit.box(this)
        val status = UiKit.text(this, "Shuru…", 16f)
        box.addView(UiKit.label(this, "${r.mode?.emoji ?: ""} ${r.from ?: "Yahan"} → ${r.to}")); box.addView(status)
        body.addView(box)
        body.addView(UiKit.helper(this, "Free public servers hain, 10-40 sec lag sakte hain."))
        Thread {
            try {
                val t = TripPlanner.plan(this, r, here(), withPois = false) { s -> main.post { status.text = s } }
                TripStore.save(this, t)
                main.post { if (!isFinishing) { poisLoading = true; showResult(t)
                    if (voice) { voice = false; TripVoice.done(this, t); open3d(t) } } }
                val full = try { TripPlanner.addPois(t) } catch (_: Exception) { t }
                try { TripStore.save(this, full) } catch (_: Exception) {}
                main.post { poisLoading = false; if (!isFinishing && current?.id == t.id) showResult(full) }
            } catch (e: TripPlanner.TripError) {
                main.post { if (!isFinishing) { showInput(null); fill(r); val q = e.message ?: "Dobara try karo"; ask(q)
                    // v1.62: the question is spoken and his spoken answer goes back into THIS trip ("Kahan se shuru karoge?" → "Delhi se")
                    if (voice) TripVoice.askBack(this, r, if (q.startsWith("Kahan se")) "from" else "to", q) } }
            } catch (e: Exception) {
                main.post { if (!isFinishing) { showInput(null); fill(r); ask("Plan nahi ban paya: internet check karo aur dobara try karo.") } }
            }
        }.start()
    }

    // ------------------------------------------------------------------ result
    fun showResult(t: TripResult) {
        current = t
        body.removeAllViews(); footer.removeAllViews()
        val mode = t.req.mode ?: TripMode.OWN_BIKE
        body.addView(UiKit.appBar(this, "🧭 ${t.to.name} trip", { showInput(null) }))
        val head = UiKit.box(this, ok = true)
        head.addView(UiKit.label(this, "${mode.emoji} ${t.from.name} → ${t.to.name}"))
        head.addView(UiKit.helper(this, "${mode.label} · ${t.req.days ?: 1} din · ${t.req.people} ${if (t.req.people == 1) "insaan" else "log"} · shuru ${t.startDate}"))
        t.route?.let { r -> head.addView(UiKit.text(this, if (mode.road) "🛣️ ${r.km.toInt()} km one-way · ~${TripMath.hm(t.rideHours)} (breaks ke saath, ${if (mode.twoWheeler) "bike ~45" else "car ~55"} km/h avg)" else "🛣️ Road doori ${r.km.toInt()} km (fare/time site pe live)", 15f, UiKit.TEXT, bold = true)) }
        if (mode.road) t.route?.let { r -> val h = TripMath.rideHours(r, mode); val br = TripMath.breaks(h)
            if (br > 0) head.addView(UiKit.helper(this, "☕ $br break × ${TripMath.breakMinutes(mode)} min (har ~2 ghante)")) }
        body.addView(head)
        body.addView(mapView(t))
        if (mode.road) body.addView(UiKit.helper(this, "Maps app mein ${if (mode.twoWheeler) "🏍️ two-wheeler" else "🚗 car"} tab chun lo turn-by-turn ke liye."))
        t.warnings.forEach { w -> body.addView(UiKit.box(this, warn = true).apply { addView(UiKit.text(this@TripActivity, "⚠️ $w", 14f)) }) }

        body.addView(UiKit.section(this, "💰 Kharcha (andaza)"))
        body.addView(costCard(t.cost))

        body.addView(UiKit.section(this, "📅 Din-wise plan"))
        t.days.forEach { d ->
            val b = UiKit.box(this)
            b.addView(UiKit.label(this, "Din ${d.day}: ${d.title}"))
            val meta = listOfNotNull(if (d.km > 0) "${d.km} km" else null, if (d.hours > 0) "~${TripMath.hm(d.hours)}" else null,
                if (d.stopName.isNotBlank() && d.kind != "explore") "raat: ${d.stopName}" else null, d.weather.ifBlank { null }).joinToString(" · ")
            if (meta.isNotBlank()) b.addView(UiKit.helper(this, meta))
            if (d.kind == "ride" || d.kind == "back") b.addView(UiKit.helper(this, "Subah 6 baje niklo, sunset se pehle ruko."))
            body.addView(b)
        }
        if (t.itinerary.isNotBlank()) {
            val b = UiKit.box(this); b.addView(UiKit.label(this, if (t.aiUsed) "📝 Friday ka plan" else "📝 Plan (offline)")); b.addView(UiKit.text(this, t.itinerary, 14f)); body.addView(b)
        }
        if (mode.publicTransport) {
            body.addView(UiKit.section(this, "🎫 Tickets (live price site pe)"))
            TripPlanner.publicLinks(t).forEach { (label, url) -> body.addView(UiKit.secondary(this, label) { open(url) }) }
            body.addView(UiKit.helper(this, "Yahan koi live fare nahi dikhaya; seat aur price wahi sites batayengi."))
        }
        poiSection(t, "fuel", "⛽ Raste ke petrol pump", "petrol pump")
        if (mode.rental) poiSection(t, "rental", "🔑 Rental dukaan (${t.from.name} / ${t.to.name})", if (mode == TripMode.RENT_CAR) "self drive car rental" else "bike rental")
        poiSection(t, "stay", "🛏️ Raat ke liye hotel / guest house", "hotel")
        poiSection(t, "sight", "📸 Ghumne ki jagah", "tourist places")
        body.addView(UiKit.section(this, "🦺 Safety"))
        body.addView(UiKit.helper(this, t.tips.joinToString("\n") { "• $it" }))
        body.addView(UiKit.section(this, "🎒 Packing list"))
        body.addView(UiKit.helper(this, t.packing.joinToString("\n") { "• $it" }))
        val shareRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        shareRow.addView(UiKit.secondary(this, "📤 Text") { shareText(t) }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        shareRow.addView(UiKit.secondary(this, "🖼️ PNG") { sharePng(t) }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = UiKit.dp(this@TripActivity, 8) })
        body.addView(shareRow)
        body.addView(UiKit.ghost(this, "📒 Meri Trips mein save ho gaya ✓") { startActivity(Intent(this, TripListActivity::class.java)) })
        body.addView(UiKit.helper(this, "Map data © OpenStreetMap contributors. Route OSRM public server. Sab kharcha andaza; asli rate jagah pe alag ho sakta hai."))
        if (mode.road) footer.addView(UiKit.primary(this, "🧭 Google Maps mein kholo") { open(t.mapsUrl()) })
        else TripPlanner.publicLinks(t).firstOrNull()?.let { (l, u) -> footer.addView(UiKit.primary(this, l) { open(u) }) }
    }

    fun costCard(c: TripCost): View {
        val over = c.over > 0
        val b = UiKit.box(this, warn = over)
        c.lines.forEach { l ->
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            val left = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            left.addView(UiKit.text(this, l.label, 15f, UiKit.TEXT, bold = true)); if (l.note.isNotBlank()) left.addView(UiKit.text(this, l.note, 12f, UiKit.DIM))
            row.addView(left, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            row.addView(UiKit.text(this, if (l.amount == 0 && l.label.startsWith("✈")) "live" else TripMoney.rs(l.amount), 15f, UiKit.TEXT, bold = true))
            row.setPadding(0, UiKit.dp(this, 4), 0, UiKit.dp(this, 4)); b.addView(row)
        }
        b.addView(UiKit.text(this, "Total: ${TripMoney.rs(c.total)}${if (c.budget != null) "  /  budget ${TripMoney.rs(c.budget)}" else ""}", 18f, if (over) UiKit.ACCENT else UiKit.OK, black = true).apply { setPadding(0, UiKit.dp(context, 8), 0, 0) })
        c.warning()?.let { b.addView(UiKit.text(this, it, 14f, UiKit.ACCENT)) }
        if (c.midStayExtra > 0) b.addView(UiKit.helper(this, "Achha hotel + restaurant (mid) lo to ~${TripMoney.rs(c.midStayExtra)} aur."))
        if (c.excludesTravel) b.addView(UiKit.helper(this, "Flight ka kiraya total mein nahi (live price)."))
        b.addView(UiKit.helper(this, "Sab andaza hai, live price nahi. ⚙️ settings mein petrol/mileage/kiraya badlo."))
        return b
    }

    /** v1.62: one map engine — the trip opens on JARVIS Earth's 3D map (buildings + terrain + route + day stops, ~25 s fly-through). */
    private fun mapView(t: TripResult): View = UiKit.box(this, ok = true).apply {
        addView(UiKit.label(this@TripActivity, "🌍 3D map pe rasta"))
        addView(UiKit.helper(this@TripActivity, "${t.days.count { it.stop != null }} din-stops · 3D buildings + pahaad (terrain) · route OSRM · map © OpenStreetMap / OpenFreeMap"))
        addView(UiKit.primary(this@TripActivity, "▶️ 3D safar dekho") { open3d(t) })
        layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = UiKit.dp(this@TripActivity, 12) }
    }

    private fun poiSection(t: TripResult, kind: String, title: String, mapsQuery: String) {
        val list = t.pois.filter { it.kind == kind }.let { l -> if (kind == "fuel") l.distinctBy { "%.2f%.2f".format(Locale.ROOT, it.at.lat, it.at.lon) } else l }.take(5)
        body.addView(UiKit.section(this, title))
        if (list.isEmpty()) body.addView(UiKit.helper(this, if (poisLoading) "⏳ List aa rahi hai (free map server, 30-60 sec)…" else "OpenStreetMap pe yahan list nahi mili."))
        list.forEach { p ->
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, UiKit.dp(context, 6), 0, UiKit.dp(context, 6)) }
            row.addView(UiKit.text(this, p.name + (if (p.phone != null) "\n📞 ${p.phone}" else ""), 15f), LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            if (p.phone != null) row.addView(UiKit.chip(this, "📞").apply { setOnClickListener { try { startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + p.phone.replace(" ", "")))) } catch (_: Exception) {} } })
            row.addView(UiKit.chip(this, "📍 Maps").apply { setOnClickListener { open(TripLinks.place(p.at, p.name)) } })
            body.addView(row)
        }
        val near = if (kind == "rental" && (t.req.mode ?: TripMode.OWN_BIKE).rental) t.from.name else t.to.name
        body.addView(UiKit.ghost(this, "🔎 Google Maps pe \"$mapsQuery\" ($near)") { open(TripLinks.search(mapsQuery, near)) })
    }

    private fun open(url: String) { try { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) } catch (_: Exception) {} }

    private fun shareText(t: TripResult) {
        try { startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, t.shareText()), "Trip share karo")) } catch (_: Exception) {}
    }

    /** A clean summary card (not a screenshot) as PNG. */
    fun renderPng(t: TripResult, out: File): File {
        val card = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(UiKit.BG); setPadding(UiKit.dp(context, 18), UiKit.dp(context, 18), UiKit.dp(context, 18), UiKit.dp(context, 18)) }
        card.addView(UiKit.title(this, "🧭 ${t.from.name} → ${t.to.name}"))
        card.addView(UiKit.text(this, t.summary(), 15f))
        card.addView(UiKit.section(this, "Din-wise"))
        card.addView(UiKit.text(this, t.days.joinToString("\n") { "Din ${it.day}: ${it.title}${if (it.km > 0) " (${it.km} km)" else ""}${if (it.weather.isNotBlank()) " · ${it.weather}" else ""}" }, 14f))
        card.addView(costCard(t.cost))
        card.addView(UiKit.helper(this, "Friday Trip Planner · © OpenStreetMap contributors · kharcha andaza"))
        val w = 1080
        card.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        val h = card.measuredHeight.coerceIn(400, 6000)
        card.layout(0, 0, w, h)
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888); card.draw(Canvas(bmp))
        out.parentFile?.mkdirs(); FileOutputStream(out).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        return out
    }
    private fun sharePng(t: TripResult) {
        try {
            val f = renderPng(t, File(Creations.dir(this), "trip_${t.id}.png"))
            startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("image/png").putExtra(Intent.EXTRA_STREAM, ShareProvider.uri(f))
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), "Trip PNG share karo"))
        } catch (_: Exception) { shareText(t) }
    }

    // ------------------------------------------------------------------ settings
    private fun settingsDialog() {
        val r = TripStore.rates(this)
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(UiKit.dp(context, 18), UiKit.dp(context, 8), UiKit.dp(context, 18), 0) }
        fun f(label: String, v: String, number: Boolean = true) = UiKit.field(this, label, v).apply { if (number) inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL }.also { col.addView(UiKit.helper(this, label)); col.addView(it) }
        fun n(d: Double) = if (d % 1.0 == 0.0) d.toInt().toString() else d.toString()
        val home = f("Home city (shuruaat)", TripStore.homeCity(this), false)
        val petrol = f("Petrol ₹/litre", n(r.petrol)); val bike = f("Bike mileage km/l", n(r.bikeKmpl)); val car = f("Car mileage km/l", n(r.carKmpl))
        val sc = f("Scooty kiraya ₹/din", r.rentScooty.toString()); val bl = f("Bike kiraya kam ₹/din", r.rentBikeLow.toString()); val bh = f("Bike kiraya zyada ₹/din", r.rentBikeHigh.toString())
        val cr = f("Car kiraya ₹/din", r.rentCar.toString()); val sb = f("Hotel budget ₹/raat", r.stayBudget.toString()); val sm = f("Hotel mid ₹/raat", r.stayMid.toString())
        val fd = f("Khana ₹/din/insaan", r.foodBudget.toString())
        val scroll = android.widget.ScrollView(this).apply { addView(col) }
        AlertDialog.Builder(this).setTitle("⚙️ Trip kharcha settings").setView(scroll).setPositiveButton("Save") { _, _ ->
            fun d(e: EditText, def: Double) = e.text.toString().toDoubleOrNull()?.takeIf { it > 0 } ?: def
            fun i(e: EditText, def: Int) = e.text.toString().toDoubleOrNull()?.toInt()?.takeIf { it > 0 } ?: def
            TripStore.setRates(this, r.copy(petrol = d(petrol, r.petrol), bikeKmpl = d(bike, r.bikeKmpl), carKmpl = d(car, r.carKmpl), rentScooty = i(sc, r.rentScooty),
                rentBikeLow = i(bl, r.rentBikeLow), rentBikeHigh = i(bh, r.rentBikeHigh), rentCar = i(cr, r.rentCar), stayBudget = i(sb, r.stayBudget), stayMid = i(sm, r.stayMid), foodBudget = i(fd, r.foodBudget)))
            TripStore.setHomeCity(this, home.text.toString())
        }.setNegativeButton("Cancel", null).show()
    }
}

/** 📒 Meri Trips: saved plans, newest first. */
class TripListActivity : Activity() {
    override fun onResume() { super.onResume(); render() }
    override fun onCreate(savedInstanceState: Bundle?) { super.onCreate(savedInstanceState); try { Prefs.init(this) } catch (_: Throwable) {}; render() }
    private fun render() {
        val (root, body, footer) = UiKit.screen(this)
        setContentView(root)
        body.addView(UiKit.appBar(this, "📒 Meri Trips", { finish() }))
        val trips = TripStore.list(this)
        if (trips.isEmpty()) body.addView(UiKit.helper(this, "Abhi koi trip save nahi hai. “Manali bike se 3 din 8000 budget” bol ke pehli trip banao."))
        else body.addView(UiKit.helper(this, "Tap = kholo · lamba dabao = delete"))
        val fmt = SimpleDateFormat("d MMM, HH:mm", Locale.ENGLISH)
        trips.forEach { t ->
            val m = t.req.mode ?: TripMode.OWN_BIKE
            val row = UiKit.valueRow(this, m.emoji, "${t.from.name} → ${t.to.name}", "${m.label} · ${t.req.days ?: 1} din · ${t.route?.km?.toInt() ?: 0} km · ${fmt.format(Date(t.created))}",
                TripMoney.rs(t.cost.total)) { startActivity(Intent(this, TripActivity::class.java).putExtra(TripActivity.EXTRA_TRIP, t.id)) }
            row.setOnLongClickListener { AlertDialog.Builder(this).setTitle("Trip delete karein?").setMessage(t.title)
                .setPositiveButton("Delete") { _, _ -> TripStore.delete(this, t.id); render() }.setNegativeButton("Nahi", null).show(); true }
            body.addView(row)
        }
        footer.addView(UiKit.primary(this, "🧭 Nayi trip") { startActivity(Intent(this, TripActivity::class.java)) })
    }
}


/**
 * v1.62 (his Nov 2: "agar mai trip ke liye bol raha hu to iska jo khud ka map hai wo open ho aur 3D mai rasta dikhaye"):
 * the ONE voice path for a trip — parse → defaults (never a form) → plan → spoken summary → JARVIS Earth 3D map with fly-through.
 * A question that is truly needed ("kahan jaana hai?", "kahan se?") is SPOKEN and his spoken answer goes back into the same trip.
 */
object TripVoice {
    @Volatile var sayFn: ((String) -> Unit)? = null      // tests
    @Volatile var current: java.lang.ref.WeakReference<TripActivity>? = null
    private val main = Handler(Looper.getMainLooper())
    fun say(t: String) { (sayFn ?: { s -> try { Assistant.say(s) } catch (_: Throwable) {} })(t) }
    fun lastMode(c: android.content.Context): TripMode? = try { TripStore.list(c).firstOrNull()?.req?.mode } catch (_: Throwable) { null }

    /** "280 km · ~6 ghante · 3 din · ≈ ₹3,500" */
    fun numbers(t: TripResult): String {
        val km = t.route?.km?.toInt() ?: 0
        return "$km km · ~${TripMath.hm(t.rideHours)} · ${t.req.days ?: t.days.size} din · ≈ ${TripMoney.rs(t.cost.total)}"
    }
    fun summaryLine(t: TripResult): String {
        val m = t.req.mode ?: TripMode.OWN_BIKE
        val km = t.route?.km?.toInt() ?: 0
        val how = if (m.road) "${m.label.lowercase(Locale.ROOT)} se lagbhag ${TripMath.hm(t.rideHours).replace("min", "minute")}" else "${m.label.lowercase(Locale.ROOT)} se"
        return "${t.from.name} se ${t.to.name}, $km kilometre, $how, ${t.req.days ?: t.days.size} din, kharcha lagbhag ${TripMoney.rs(t.cost.total).replace("₹", "")} rupaye. 3D map pe rasta dikha raha hoon."
    }

    /** Actions (Cmd.Trip): screen when Android lets us, else plan in the background and leave a "tap to open" notification. */
    fun start(ctx: android.content.Context, text: String, blocked: Boolean) {
        if (!blocked) { Actions.launch(Intent(ctx, TripActivity::class.java).putExtra(TripActivity.EXTRA_QUERY, text)); return }
        val asked = TripParser.parse(text).req
        val p = TripParser.quick(asked, lastMode(ctx))
        if (p.question != null) { try { Assistant.ask(p.question) { ans -> start(ctx, "$text $ans", blocked) } } catch (_: Throwable) {}; return }
        planInBackground(ctx, p.req, TripParser.assumedLine(asked, p.req))
    }

    fun planInBackground(ctx: android.content.Context, r: TripRequest, assumed: String?) {
        say("${r.to} ka trip plan kar raha hoon." + (assumed?.let { " $it" } ?: ""))
        Thread {
            try {
                val here = try { if (!Prefs.lastLat.isNaN()) LatLon(Prefs.lastLat, Prefs.lastLon) else null } catch (_: Throwable) { null }
                val t = TripPlanner.plan(ctx, r, here, withPois = false)
                TripStore.save(ctx, t)
                say(summaryLine(t).replace("3D map pe rasta dikha raha hoon.", "Notification pe tap karo, 3D map pe rasta khul jaayega."))
                val i = Intent(ctx, TripActivity::class.java).putExtra(TripActivity.EXTRA_TRIP, t.id).putExtra(TripActivity.EXTRA_3D, true).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                try { HfNotif.post(ctx, 4162, "🧭 Trip ready: ${t.from.name} → ${t.to.name}", "${numbers(t)} · tap karke 3D map kholo",
                    android.app.PendingIntent.getActivity(ctx, 4162, i, android.app.PendingIntent.FLAG_IMMUTABLE or android.app.PendingIntent.FLAG_UPDATE_CURRENT)) } catch (_: Throwable) {}
                main.post { listenForChange(ctx, t.req) }
            } catch (e: TripPlanner.TripError) {
                val q = e.message ?: "Kahan se shuru karoge?"
                main.post { try { Assistant.ask(q) { ans -> planInBackground(ctx, merge(r, ans, if (q.startsWith("Kahan se")) "from" else "to"), null) } } catch (_: Throwable) {} }
            } catch (_: Exception) { say("Trip plan nahi ban paya, internet check karo.") }
        }.start()
    }

    /** His spoken answer to one trip question → the merged request (defaults applied). */
    fun merge(r: TripRequest, answer: String, field: String): TripRequest {
        val a = answer.lowercase(Locale.ROOT).replace(Regex("\\b(?:se shuru|shuru|se|from|karunga|karenge|jaunga|jana hai|jaana hai|chalenge)\\b\\s*$"), " ").trim()
        return TripParser.withDefaults(TripParser.merge(r, a, field).req, null)
    }

    /** The question on the trip screen: spoken, and the spoken answer re-plans this trip. */
    fun askBack(a: TripActivity, req: TripRequest, field: String, q: String) {
        val ref = java.lang.ref.WeakReference(a)
        try { Assistant.ask(q) { ans ->
            val r = merge(req, ans, field)
            val next = TripParser.quick(r, lastMode(a))
            val act = ref.get()
            if (next.question != null) { if (act != null && !act.isFinishing) askBack(act, next.req, next.field ?: "to", next.question) }
            else if (act != null && !act.isFinishing) act.runOnUiThread { act.voiceUpdate(next.req) }
            else Actions.launch(Intent(a.applicationContext, TripActivity::class.java).putExtra(TripActivity.EXTRA_REQ, next.req.toJson().toString()))
        } } catch (_: Throwable) {}
    }

    /** After a plan, for ~45 s: "car se" / "4 din ka karo" / "budget 5000" changes THIS trip; anything else goes to the normal router. */
    fun listenForChange(ctx: android.content.Context, prev: TripRequest) {
        try {
            Assistant.pendingFollowUp = { ans ->
                val p = TripParser.parse(ans).req
                val short = ans.trim().split(Regex("\\s+")).size <= 6
                if (short && (p.mode != null || p.days != null || p.budget != null) && p.to == null) {
                    val r = TripParser.withDefaults(prev.copy(mode = p.mode ?: prev.mode, days = p.days ?: prev.days, budget = p.budget ?: prev.budget), null)
                    say("Theek hai, ${r.mode?.label?.lowercase(Locale.ROOT) ?: ""}, ${r.days ?: ""} din ka plan dobara bana raha hoon.")
                    val act = current?.get()
                    if (act != null && !act.isFinishing) act.runOnUiThread { act.voiceUpdate(r) }
                    else if (Actions.bgLaunchBlocked()) planInBackground(ctx, r, null)
                    else Actions.launch(Intent(ctx, TripActivity::class.java).putExtra(TripActivity.EXTRA_REQ, r.toJson().toString()))
                } else Assistant.handleText(ans, fromVoice = true, langDone = true)
            }
        } catch (_: Throwable) {}
    }

    /** Plan ready on the screen: speak the summary, keep listening for "car se / 4 din". */
    fun done(a: TripActivity, t: TripResult) { say(summaryLine(t)); listenForChange(a.applicationContext, t.req) }
}
