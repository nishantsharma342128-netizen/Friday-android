package com.nishant.jarvis

import android.Manifest
import android.app.Activity
import android.app.NotificationManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import java.net.HttpURLConnection
import java.net.URL
import kotlin.concurrent.thread

/**
 * v1.20 "🩺 Self-check": on-device checks (permissions, special access, Gemini key ping, every free API) with ✅/❌ and a
 * fix button each, plus "Report copy karo" so Nishant can paste the exact result on WhatsApp.
 */
object SelfCheck {
    /** ok: true ✅, false ❌, null ⏳ (still checking) / ➖ (optional). */
    data class Item(val group: String, val title: String, val ok: Boolean?, val detail: String, val fixLabel: String? = null,
                    val optional: Boolean = false, val fix: ((Activity) -> Unit)? = null)

    data class Probe(val title: String, val url: String, val expect: String, val headers: Map<String, String> = emptyMap(), val anyHttp: Boolean = false)

    val PROBES: List<Probe> get() = listOf(
        Probe("Mausam (Open-Meteo)", "https://api.open-meteo.com/v1/forecast?latitude=28.61&longitude=77.21&current=temperature_2m", "temperature_2m"),
        Probe("Route (OSRM)", "https://router.project-osrm.org/route/v1/driving/77.21,28.61;77.31,28.58?overview=false", "\"Ok\""),
        Probe("Jagah dhundo (Nominatim)", "https://nominatim.openstreetmap.org/search?q=Delhi&format=jsonv2&limit=1", "\"lat\""),
        Probe("Cricket score (Cricbuzz)", CricketLive.CRICBUZZ, "live-cricket-scores", mapOf("User-Agent" to ToolExec.UA)),   // v1.28: browser UA (same as the score tool)
        Probe("Cricket backup (Cricinfo RSS)", CricketLive.CRICINFO_RSS, "<item>"),
        Probe("News (Google News)", "https://news.google.com/rss?hl=en-IN&gl=IN&ceid=IN:en", "<item>", mapOf("User-Agent" to ToolExec.UA)),
        Probe("Crypto rate (CoinGecko)", MarketRates.CG + "?ids=bitcoin&vs_currencies=inr", "bitcoin"),
        Probe("Dollar rate (er-api)", MarketRates.ER, "\"rates\""),
        Probe("Image banana (Pollinations)", "https://image.pollinations.ai/prompt/blue%20circle?width=64&height=64&nologo=true", "", anyHttp = false),
        Probe("Natural awaaz server", "https://speech.platform.bing.com/", "", anyHttp = true))

    private fun granted(c: Context, p: String) = c.checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED
    private fun ask(vararg p: String): (Activity) -> Unit = { a -> try { a.requestPermissions(arrayOf(*p), 120) } catch (_: Exception) { a.startActivity(Perms.appDetails(a)) } }
    private fun open(action: String, pkgUri: Boolean = false): (Activity) -> Unit = { a ->
        try { a.startActivity(if (pkgUri) Intent(action, Uri.parse("package:" + a.packageName)) else Intent(action)) } catch (_: Exception) { a.startActivity(Perms.appDetails(a)) } }

    /** Everything that can be read on the phone without network. */
    fun local(c: Context): List<Item> {
        val out = ArrayList<Item>()
        val key = Prefs.apiKey
        out += Item("AI", "Gemini key daali hai", key.isNotBlank(), if (key.isBlank()) "Bina key ke AI jawab, photo, video edit nahi chalenge" else "Key: ${key.take(4)}…${key.takeLast(3)}", "Key daalo",
            fix = { a -> a.startActivity(Intent(a, SettingsActivity::class.java)) })
        val nm = c.getSystemService(NotificationManager::class.java)
        out += Item("Permissions", "Notifications", nm?.areNotificationsEnabled() == true && (Build.VERSION.SDK_INT < 33 || granted(c, Manifest.permission.POST_NOTIFICATIONS)),
            "Reminder, alarm, Remote Friday, video export ki khabar", "Allow karo",
            fix = if (Build.VERSION.SDK_INT >= 33 && !granted(c, Manifest.permission.POST_NOTIFICATIONS)) ask(Manifest.permission.POST_NOTIFICATIONS)
                else { a: Activity -> try { a.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, a.packageName)) } catch (_: Exception) { a.startActivity(Perms.appDetails(a)) } })
        // v1.28: does every AI reach the app's features? (same list as the unit test)
        try {
            val rows = CapabilityTest.run(); val ok = rows.count { it.ok }
            out += Item("AI", "Capability test: AI features use karta hai", ok * 100 >= 95 * rows.size,
                "$ok/${rows.size} Hinglish sawaal sahi feature pe gaye (Friday, score, news, links)." + rows.filter { !it.ok }.take(3).joinToString("") { "\n❌ \"${it.case.text}\" → ${it.got}" })
        } catch (_: Throwable) {}
        out += Item("Permissions", "Microphone", granted(c, Manifest.permission.RECORD_AUDIO), "\"Friday\" bolna, voice commands", "Allow karo", fix = ask(Manifest.permission.RECORD_AUDIO))
        out += Item("Permissions", "Camera", granted(c, Manifest.permission.CAMERA), "📷 Photo se poocho ka Camera button", "Allow karo", fix = ask(Manifest.permission.CAMERA))
        out += Item("Permissions", "Contacts", granted(c, Manifest.permission.READ_CONTACTS), "\"Rahul ko call karo\", WhatsApp message", "Allow karo", fix = ask(Manifest.permission.READ_CONTACTS))
        out += Item("Permissions", "Phone call", granted(c, Manifest.permission.CALL_PHONE), "Seedha call lagana", "Allow karo", fix = ask(Manifest.permission.CALL_PHONE))
        out += Item("Permissions", "Call log", granted(c, Manifest.permission.READ_CALL_LOG), "\"missed calls\" (Remote Friday)", "Allow karo", optional = true, fix = ask(Manifest.permission.READ_CALL_LOG))
        val fine = granted(c, Manifest.permission.ACCESS_FINE_LOCATION)
        out += Item("Location", "Precise location", fine, "Mausam, Trip Planner start, Remote 'location'", "Allow karo",
            fix = ask(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
        out += Item("Location", "Location \"Allow all the time\"", granted(c, Manifest.permission.ACCESS_BACKGROUND_LOCATION),
            "Phone lock ho tab bhi Remote Friday location bhej sake. Settings mein \"Allow all the time\" chuno", "Kholo", optional = !RemoteState.on(c),
            fix = if (fine) ask(Manifest.permission.ACCESS_BACKGROUND_LOCATION) else ask(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
        out += Item("Location", "Phone ki Location ON", Compat.locationOn(c.getSystemService(android.location.LocationManager::class.java)), "GPS band ho to location nahi milegi", "Location kholo", fix = open(Settings.ACTION_LOCATION_SOURCE_SETTINGS))
        val remote = RemoteState.on(c)
        out += Item("Remote Friday", "Remote Friday ON (PIN set)", remote, if (remote) "WhatsApp/SMS commands sun raha hai" else "Band hai. Settings › 📡 Remote Friday mein PIN set karke ON karo", "Kholo", optional = true,
            fix = { a -> a.startActivity(Intent(a, RemoteActivity::class.java)) })
        out += Item("Remote Friday", "Notification access", JarvisNotifListener.enabled(c), "WhatsApp msg padhna/reply (Remote Friday, 'notifications padho')", "Allow karo", optional = !remote,
            fix = open("android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS"))
        out += Item("Remote Friday", "SMS padhna + bhejna", granted(c, Manifest.permission.RECEIVE_SMS) && granted(c, Manifest.permission.SEND_SMS), "Bina internet SMS se commands", "Allow karo", optional = !remote,
            fix = ask(Manifest.permission.RECEIVE_SMS, Manifest.permission.SEND_SMS))
        val pm = c.getSystemService(PowerManager::class.java)
        out += Item("Background", "Battery: Unrestricted", pm?.isIgnoringBatteryOptimizations(c.packageName) == true,
            "Samsung Friday ko sula na de. Settings › Battery › Background usage limits › Never sleeping apps mein bhi Friday daalo", "Fix karo",
            fix = { a -> try { a.startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:" + a.packageName))) } catch (_: Exception) { a.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) } })
        out += Item("Background", "Exact alarms", Compat.canExact(c), "Reminder/alarm time pe bajna (warna kuch minute late)", "Allow karo",
            fix = if (Build.VERSION.SDK_INT >= 31) open(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, true) else null)
        out += Item("Screen", "Accessibility: Friday Screen Control", Perms.a11yEnabled(c), "Tap/scroll/type, WhatsApp auto-send. Samsung: App info › ⋮ › Allow restricted settings pehle", "Kholo",
            fix = open(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        out += Item("Screen", "Display over other apps", Settings.canDrawOverlays(c), "Floating Friday / overlay character", "Allow karo", fix = open(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, true))
        if (Build.VERSION.SDK_INT >= 34) out += Item("Screen", "Full-screen alert", nm?.canUseFullScreenIntent() == true, "Lost mode / alarm lock screen pe dikhe", "Allow karo", optional = !remote,
            fix = open(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, true))
        // v1.23: "Editor test" — renders a 3 s sample through the multi-clip editor (Media3 + H.264/AAC encoders) on THIS phone
        val et = EditorTest.last(c)
        out += Item("Video editor", "Editor test (3 s sample video)", et?.first, et?.second ?: "Tap karo: 3 second ki test video banegi — encoder chal raha hai ya nahi pata chalega", "Test chalao",
            optional = et == null, fix = { a -> EditorTest.run(a) })
        try { out += HfReady.items(c) } catch (_: Throwable) {}   // v1.45 hands-free readiness score (optional rows, with Fix buttons)
        return out
    }

    /** One HTTP check. Blocking. Returns ok + short reason. */
    fun probe(p: Probe, timeoutMs: Int = 15000): Pair<Boolean, String> {
        val t0 = System.currentTimeMillis()
        return try {
            val c = URL(p.url).openConnection() as HttpURLConnection
            c.connectTimeout = timeoutMs; c.readTimeout = timeoutMs * 3
            c.setRequestProperty("User-Agent", "Friday-Android/1.20 (self-check)")
            p.headers.forEach { (k, v) -> c.setRequestProperty(k, v) }
            try {
                val code = c.responseCode
                val ms = System.currentTimeMillis() - t0
                if (p.anyHttp) return true to "Server mil gaya (${ms} ms)"
                if (code !in 200..299) return false to "Server ne mana kiya (HTTP $code)" + if (code == 429) ", abhi busy/limit" else ""
                val body = c.inputStream.use { s -> val b = ByteArray(65536); var n = 0; while (n < b.size) { val r = s.read(b, n, b.size - n); if (r < 0) break; n += r }; String(b, 0, n, Charsets.UTF_8) }
                if (p.expect.isNotEmpty() && !body.contains(p.expect, ignoreCase = true)) false to "Jawab aaya par ajeeb tha"
                else true to "Chal raha hai (${System.currentTimeMillis() - t0} ms)"
            } finally { c.disconnect() }
        } catch (e: java.net.UnknownHostException) { false to "Internet nahi / DNS fail" }
        catch (e: java.net.SocketTimeoutException) { false to "Bahut slow, time-out" }
        catch (e: Exception) { false to "Nahi pahunch paya (${e.javaClass.simpleName})" }
    }

    /** Gemini key ping: lists models (costs no generate quota). */
    fun geminiPing(key: String = Prefs.apiKey): Pair<Boolean, String> {
        if (key.isBlank()) return false to "Key nahi hai. ${GeminiErr.KEY_HELP}"
        return try {
            val c = URL("https://generativelanguage.googleapis.com/v1beta/models?pageSize=50").openConnection() as HttpURLConnection
            c.connectTimeout = 15000; c.readTimeout = 20000; c.setRequestProperty("x-goog-api-key", key)
            try {
                val code = c.responseCode
                if (code in 200..299) {
                    val body = c.inputStream.bufferedReader().use { it.readText() }
                    val chat = Prefs.model
                    val has = body.contains("models/$chat\"")
                    true to ("Key sahi hai ✓" + if (!has && chat.isNotBlank()) " (par model \"$chat\" list mein nahi, Settings mein auto/default rakho)" else "")
                } else {
                    val err = (c.errorStream?.bufferedReader()?.use { it.readText() } ?: "").take(600)
                    false to GeminiErr.hinglish(GeminiErr.classify(code, err, "https://generativelanguage.googleapis.com"))
                }
            } finally { c.disconnect() }
        } catch (e: java.net.UnknownHostException) { false to "Internet nahi, key check nahi ho payi" }
        catch (e: Exception) { false to "Gemini tak nahi pahunch paya (${e.javaClass.simpleName})" }
    }

    /** Plain-text report for WhatsApp. */
    fun report(items: List<Item>): String {
        val sb = StringBuilder("Friday v${AppVersion.NAME} Self-check (${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE})\n")
        val bad = items.filter { it.ok == false && !it.optional }
        sb.append(if (bad.isEmpty()) "Sab zaroori cheezein ✅\n" else "${bad.size} cheez fail ❌\n")
        for (i in items) sb.append(when (i.ok) { true -> "✅"; false -> if (i.optional) "➖" else "❌"; null -> "⏳" }).append(' ').append(i.title).append(" — ").append(i.detail).append('\n')
        return sb.toString().trim()
    }
}


class SelfCheckActivity : Activity() {
    private lateinit var list: LinearLayout
    private lateinit var summary: TextView
    var items: List<SelfCheck.Item> = emptyList(); private set
    private var net = LinkedHashMap<String, SelfCheck.Item>()
    private var running = false
    /** Tests set this false to render a fixed state without network. */
    var autoRun = true

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        Prefs.init(this)
        val (root, c, foot) = UiKit.screen(this)
        setContentView(root)
        Perms.applyInsets(root)
        c.addView(UiKit.appBar(this, "🩺 Self-check", { finish() }))
        c.addView(UiKit.helper(this, "Ek tap mein dekho tere phone pe kya chal raha hai ✅ aur kya nahi ❌. ❌ wale ke saamne button dabao. \"Report copy karo\" dabake WhatsApp pe bhej do."))
        summary = UiKit.text(this, "", 16f, UiKit.TEXT, bold = true).apply { layoutParams = UiKit.lp(this@SelfCheckActivity, 10) }
        c.addView(summary)
        list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        c.addView(list)
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        row.addView(UiKit.primary(this, "🔄 Dobara check") { runAll() }.apply { layoutParams = LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = UiKit.dp(this@SelfCheckActivity, 6) } })
        row.addView(UiKit.secondary(this, "📋 Report copy") { copyReport() }.apply { layoutParams = LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = UiKit.dp(this@SelfCheckActivity, 6) } })
        foot.addView(row)
    }

    override fun onResume() { super.onResume(); if (autoRun) runAll() else render(items) }

    fun runAll() {
        val local = SelfCheck.local(this)
        if (running) { render(local + net.values); return }
        running = true
        net = LinkedHashMap()
        net["gemini"] = SelfCheck.Item("AI", "Gemini key sahi hai (ping)", null, "Check ho raha hai…")
        SelfCheck.PROBES.forEach { p -> net[p.title] = SelfCheck.Item("Internet (free services)", p.title, null, "Check ho raha hai…", optional = p.anyHttp) }
        render(local + net.values)
        val cm = getSystemService(android.net.ConnectivityManager::class.java)
        val online = try { cm.getNetworkCapabilities(cm.activeNetwork)?.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET) == true } catch (_: Exception) { true }
        thread(name = "selfcheck") {
            val g = SelfCheck.geminiPing()
            post("gemini", SelfCheck.Item("AI", "Gemini key sahi hai (ping)", g.first, g.second, if (g.first) null else "Key daalo", fix = { a -> a.startActivity(Intent(a, SettingsActivity::class.java)) }))
            val workers = SelfCheck.PROBES.map { p -> thread(name = "probe") {
                val r = if (!online) false to "Phone pe internet nahi (WiFi/data ON karo)" else SelfCheck.probe(p)
                post(p.title, SelfCheck.Item("Internet (free services)", p.title, r.first, r.second, if (r.first) null else "Net settings", optional = p.anyHttp,
                    fix = { a -> try { a.startActivity(Intent(Settings.ACTION_WIRELESS_SETTINGS)) } catch (_: Exception) {} }))
            } }
            workers.forEach { it.join() }
            runOnUiThread { running = false; render(SelfCheck.local(this) + net.values) }
        }
    }

    private fun post(k: String, item: SelfCheck.Item) = runOnUiThread { net[k] = item; render(SelfCheck.local(this) + net.values) }

    /** Public for tests (fixed state). */
    fun render(all: List<SelfCheck.Item>) {
        items = all
        list.removeAllViews()
        val bad = all.count { it.ok == false && !it.optional }; val wait = all.count { it.ok == null }
        summary.text = when { wait > 0 -> "⏳ Check chal raha hai… (${all.count { it.ok == true }} ✅ ab tak)"; bad == 0 -> "✅ Sab zaroori cheezein theek hain"; else -> "❌ $bad cheez theek karni hai (upar se neeche)" }
        var group = ""
        // failing required checks first, so the problems are at the top of the screenshot
        val ordered = all.filter { it.ok == false && !it.optional }.map { it.copy(group = "❌ Pehle ye theek karo") } + all.filter { !(it.ok == false && !it.optional) }
        for (i in ordered) {
            if (i.group != group) { group = i.group; list.addView(UiKit.section(this, group)) }
            val box = UiKit.box(this, warn = i.ok == false && !i.optional, ok = i.ok == true)
            val icon = when (i.ok) { true -> "✅"; false -> if (i.optional) "➖" else "❌"; null -> "⏳" }
            box.addView(UiKit.text(this, "$icon  ${i.title}", 16f, UiKit.TEXT, bold = true))
            box.addView(UiKit.helper(this, i.detail))
            val f = i.fix
            if (i.ok == false && f != null && i.fixLabel != null) box.addView(UiKit.secondary(this, "🔧 ${i.fixLabel}") { f(this) })
            list.addView(box)
        }
    }

    private fun copyReport() {
        val text = SelfCheck.report(items)
        try { getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Friday self-check", text)) } catch (_: Exception) {}
        Toast.makeText(this, "Report copy ho gaya, WhatsApp pe paste karo", Toast.LENGTH_SHORT).show()
        try { startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), "Report bhejo")) } catch (_: Exception) {}
    }

    override fun onRequestPermissionsResult(req: Int, perms: Array<out String>, res: IntArray) { super.onRequestPermissionsResult(req, perms, res); render(SelfCheck.local(this) + net.values) }
}


/** v1.23 Self-check "Editor test": result kept so the row shows ✅/❌ with the last message. */
@androidx.annotation.OptIn(markerClass = [androidx.media3.common.util.UnstableApi::class])
object EditorTest {
    private fun prefs(c: Context) = c.getSharedPreferences("multi_edit", Context.MODE_PRIVATE)
    fun last(c: Context): Pair<Boolean, String>? = prefs(c).let { p -> if (!p.contains("selftest_ok")) null else p.getBoolean("selftest_ok", false) to (p.getString("selftest_msg", "") ?: "") }
    fun save(c: Context, ok: Boolean, msg: String) { prefs(c).edit().putBoolean("selftest_ok", ok).putString("selftest_msg", (if (ok) "✅ " else "❌ ") + msg + " · " + java.text.SimpleDateFormat("d MMM HH:mm", java.util.Locale.US).format(java.util.Date())).apply() }
    fun run(a: Activity) {
        Toast.makeText(a, "Editor test chal raha hai (~10–40 s)…", Toast.LENGTH_LONG).show()
        val t = MultiRender.selfTest(a.applicationContext) { ok, msg ->
            save(a, ok, msg)
            if (!a.isFinishing) { Toast.makeText(a, (if (ok) "✅ Editor test pass: " else "❌ Editor test fail: ") + msg, Toast.LENGTH_LONG).show(); (a as? SelfCheckActivity)?.runAll() }
        }
        if (t == null && last(a)?.first != true) (a as? SelfCheckActivity)?.runAll()
    }
}
