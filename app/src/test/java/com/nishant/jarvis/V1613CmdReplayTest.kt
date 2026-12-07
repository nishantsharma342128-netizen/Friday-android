package com.nishant.jarvis

import android.Manifest
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.ResolveInfo
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.Looper
import android.provider.ContactsContract
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowContentResolver
import java.io.File
import java.time.Duration

/** v1.61.3: his Nov 2 phone-command audit replayed through the REAL router (Assistant.handleText) — typed, spoken Latin, spoken Devanagari. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class V1613CmdReplayTest {
    class FakeContacts : ContentProvider() {
        val rows = listOf(Triple("Rahul Sharma", "+919811111111", 1L), Triple("Mummy", "+919822222222", 2L))
        override fun onCreate() = true
        override fun query(uri: Uri, projection: Array<out String>?, selection: String?, args: Array<out String>?, sort: String?): Cursor {
            val cols = projection ?: arrayOf(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME, ContactsContract.CommonDataKinds.Phone.NUMBER, ContactsContract.CommonDataKinds.Phone.CONTACT_ID)
            val c = MatrixCursor(cols)
            for ((n, num, id) in rows) c.addRow(cols.map { col -> when (col) {
                ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME, "display_name", "display_name_primary" -> n
                ContactsContract.CommonDataKinds.Phone.NUMBER, "data1", "normalized_number" -> num
                ContactsContract.CommonDataKinds.Phone.CONTACT_ID, "_id", "contact_id", "raw_contact_id" -> id
                ContactsContract.CommonDataKinds.Phone.MIMETYPE -> ContactsContract.CommonDataKinds.Phone.CONTENT_ITEM_TYPE
                else -> null } }.toTypedArray())
            return c
        }
        override fun getType(uri: Uri): String? = null
        override fun insert(uri: Uri, values: ContentValues?): Uri? = null
        override fun delete(uri: Uri, s: String?, a: Array<out String>?) = 0
        override fun update(uri: Uri, v: ContentValues?, s: String?, a: Array<out String>?) = 0
    }

    data class Res(val lines: List<String>, val actions: List<String>, val started: List<Intent>) {
        val text get() = lines.joinToString(" || ")
        fun startedStr() = started.joinToString(" ; ") { (it.action ?: "") + "|" + (it.component?.packageName ?: it.`package` ?: "") + "|" + (it.dataString ?: "") }
        fun opened(pkg: String) = started.any { it.component?.packageName == pkg && it.action == Intent.ACTION_MAIN }
        fun called() = started.any { it.data?.scheme == "tel" || it.action == Intent.ACTION_CALL || it.action == Intent.ACTION_DIAL } || lines.any { (it.contains("call kar raha") || it.contains("call laga raha")) && !it.contains("WhatsApp") }
        fun waText(): String? = started.firstOrNull { it.action == Intent.ACTION_VIEW && (it.`package` ?: "").startsWith("com.whatsapp") && it.dataString?.contains("whatsapp.com/send") == true }?.data?.getQueryParameter("text")
        fun waPhone(): String? = started.firstOrNull { it.action == Intent.ACTION_VIEW && (it.`package` ?: "").startsWith("com.whatsapp") }?.data?.getQueryParameter("phone")
        fun sms() = started.firstOrNull { it.action == Intent.ACTION_SENDTO && it.data?.scheme == "smsto" }
        fun plan() = lines.firstOrNull { it.contains("kaam:") || it.contains("steps:") || it.contains("Steps:") }?.lowercase()
    }

    private val app get() = RuntimeEnvironment.getApplication()
    private fun install(pkg: String, label: String) {
        val pm = shadowOf(app.packageManager)
        val ai = ApplicationInfo().apply { packageName = pkg; name = label; nonLocalizedLabel = label }
        pm.installPackage(PackageInfo().apply { packageName = pkg; applicationInfo = ai })
        pm.addResolveInfoForIntent(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), ResolveInfo().apply {
            nonLocalizedLabel = label
            activityInfo = ActivityInfo().apply { packageName = pkg; name = "$pkg.Main"; applicationInfo = ai; nonLocalizedLabel = label } })
    }

    @Before fun setUp() {
        shadowOf(app).grantPermissions(Manifest.permission.RECORD_AUDIO, Manifest.permission.READ_CONTACTS)
        Prefs.onboarded = true
        Assistant.init(app)
        listOf("com.whatsapp" to "WhatsApp", "com.whatsapp.w4b" to "WhatsApp Business", "com.google.android.youtube" to "YouTube",
            "com.instagram.android" to "Instagram", "com.android.chrome" to "Chrome").forEach { (p, l) -> install(p, l) }
        Actions.clearAppCache()
        ShadowContentResolver.registerProviderInternal(ContactsContract.AUTHORITY, FakeContacts().also { it.onCreate() })
        reset()
    }
    @After fun tearDown() { repeat(10) { idle(); Thread.sleep(50) }; reset() }
    private fun reset() {
        McuAgent.cancelForNew(); PowerPack.cancelForNew(); PowerPack.chainRunning = false; Assistant.pendingFollowUp = null; ActionLog.clear(); Assistant.log.clear(); Actions.bgOverride = false
        drain()
    }
    private fun drain(): List<Intent> { val l = ArrayList<Intent>(); while (true) { val i = shadowOf(app).nextStartedActivity ?: break; l.add(i) }; return l }
    private fun idle() { val s = shadowOf(Looper.getMainLooper()); s.idleFor(Duration.ofMillis(200)); s.idle() }

    private fun run(text: String, voice: Boolean, ok: (Res) -> Boolean): Pair<Boolean, Res> {
        reset(); val n0 = 0
        Assistant.handleText(text, fromVoice = voice)
        var res = Res(emptyList(), emptyList(), emptyList()); val started = ArrayList<Intent>()
        for (i in 0 until 30) {
            idle(); started.addAll(drain())
            res = Res(Assistant.log.drop(n0).map { it.who + ":" + it.text }, ActionLog.entries().map { it.action }, started.toList())
            if (ok(res)) return true to res
            Thread.sleep(60)
        }
        return false to res
    }

    /** (row, phrase, voice, what it must do). A negative check (must NOT happen) is written as "never" and judged after the full wait. */
    data class Case(val row: String, val text: String, val voice: Boolean, val want: String, val ok: (Res) -> Boolean, val never: Boolean = false)
    private val WA = "com.whatsapp"
    private fun open(row: String, t: String, v: Boolean, pkg: String = WA) = Case(row, t, v, "opens $pkg", { it.opened(pkg) && it.waText() == null })
    private fun waMsg(row: String, t: String, v: Boolean, msg: Regex) = Case(row, t, v, "WhatsApp Rahul '${msg.pattern}'", { r -> r.waPhone() == "919811111111" && r.waText()?.let { msg.matches(it.lowercase()) } == true })
    private fun noCall(row: String, t: String, v: Boolean, also: (Res) -> Boolean = { true }) = Case(row, t, v, "no call", { !it.called() && also(it) }, never = true)
    private fun acts(row: String, t: String, v: Boolean, vararg a: String) = Case(row, t, v, "action ${a.joinToString("/")}", { r -> a.any { x -> r.actions.contains(x) } })
    private fun said(row: String, t: String, v: Boolean, re: Regex) = Case(row, t, v, "says /${re.pattern}/", { r -> r.lines.any { re.containsMatchIn(it) } })
    private fun planHas(row: String, t: String, v: Boolean, vararg w: String) = Case(row, t, v, "all steps: ${w.joinToString("+")}", { r -> val all = r.text.lowercase(); w.all { all.contains(it) } && (r.plan() != null || r.lines.count { it.startsWith("SYS:") && it.contains("→") } >= 0) && r.plan()?.let { p -> w.all { p.contains(it) } } == true })
    private fun startedAct(row: String, t: String, v: Boolean, vararg act: String) = Case(row, t, v, "starts ${act.joinToString("/")}", { r -> r.started.any { it.action in act } })

    val cases: List<Case> get() = listOf(
        // ---- fix 1: open-app verbs (row 2, 3)
        open("2", "whatsapp open kar do", false), open("2", "whatsapp kholiye", false), open("2", "whatsapp kholna", false),
        open("2", "whatsapp chalu karo", false), open("2", "whatsapp chala do", false), open("2", "whatsapp start karo", false),
        open("2", "whatsapp app kholo", false), open("2", "whatsapp ko kholo", false), open("2", "whatsapp", false),
        open("2", "WhatsApp Business kholo", false, "com.whatsapp.w4b"), open("2", "whatsapp open kar do", true),
        open("2", "व्हाट्सएप ओपन कर दो", true), open("2", "व्हाट्सएप खोलिए", true), open("2", "व्हाट्सएप खोलना", true), open("2", "व्हाट्सएप चालू करो", true),
        open("3", "mera whatsapp kholo", false), open("1", "instagram open kar do", false, "com.instagram.android"),
        open("1", "youtube chalu karo", false, "com.google.android.youtube"), open("1", "instagram kholiye", false, "com.instagram.android"),
        open("1", "chrome start karo", false, "com.android.chrome"), open("1", "youtube ko kholo", false, "com.google.android.youtube"),
        open("1", "whatsapp kholo", false), open("1", "व्हाट्सएप खोलो", true), open("1", "open whatsapp", false),
        // ---- fix 2: chains run every step (row 63)
        planHas("63", "instagram kholo aur screenshot lo", false, "instagram", "screenshot"),
        planHas("63", "torch on karo aur volume full karo", false, "torch", "volume"),
        planHas("63", "whatsapp kholo aur screenshot lo", false, "whatsapp", "screenshot"),
        planHas("63", "इंस्टाग्राम खोलो और स्क्रीनशॉट लो", true, "instagram", "screenshot"),
        planHas("63", "torch on karo aur volume full karo", true, "torch", "volume"),
        // ---- fix 3: WhatsApp / SMS messages (rows 7, 8, 9, 13)
        waMsg("7", "Rahul ko whatsapp pe hello bhejo", false, Regex("hello")),
        waMsg("7", "Rahul ko whatsapp pe hello bhejo", true, Regex("hello")),
        waMsg("7", "राहुल को व्हाट्सएप पे हेलो भेजो", true, Regex("hel+o")),
        waMsg("8", "whatsapp kholo aur rahul ko hi bhejo", false, Regex("hi")),
        waMsg("8", "whatsapp kholke rahul ko hi bhej do", false, Regex("hi")),
        waMsg("9", "open whatsapp and send hi to rahul", false, Regex("hi")),
        waMsg("6", "Rahul ko whatsapp pe message bhejo ki main late aaunga", false, Regex("main late aaunga")),
        waMsg("6", "whatsapp pe rahul ko hello bolo", false, Regex("hello")),
        Case("13", "rahul ko sms bhejo ki main aa raha hu", false, "SMS composer prefilled", { r -> r.sms()?.let { it.dataString!!.contains("919811111111") && it.getStringExtra("sms_body") == "main aa raha hu" } == true && r.waText() == null }),
        Case("13", "rahul ko sms bhejo", false, "SMS composer", { r -> r.sms()?.dataString?.contains("919811111111") == true }),
        Case("13", "राहुल को एसएमएस भेजो कि मैं आ रहा हूं", true, "SMS composer (spoken)", { r -> r.sms()?.dataString?.contains("919811111111") == true }),
        // ---- fix 5: call guard + Devanagari words (rows 22, 26, 29, 50)
        noCall("50", "phone ki info batao", false), noCall("50", "फोन की इन्फो बताओ", true),
        noCall("29", "फोन लॉक करो", true), noCall("29", "फोन लॉक कर दो", true), noCall("29", "स्क्रीन लॉक करो", true),
        acts("29", "फोन लॉक करो", true, "Global"), acts("29", "स्क्रीन लॉक करो", true, "Global"), acts("28", "phone lock karo", false, "Global"),
        noCall("10", "xyzqw ko call karo", false), noCall("10", "phone karo", false),
        Case("10", "Rahul ko call karo", false, "dials Rahul", { r -> r.started.any { it.data?.scheme == "tel" && it.dataString!!.contains("919811111111") } }),
        startedAct("22", "मोबाइल डाटा ऑन करो", true, "android.settings.panel.action.INTERNET_CONNECTIVITY", "android.settings.DATA_ROAMING_SETTINGS", "android.settings.WIRELESS_SETTINGS"),
        startedAct("22", "मोबाइल डेटा बंद करो", true, "android.settings.panel.action.INTERNET_CONNECTIVITY", "android.settings.DATA_ROAMING_SETTINGS", "android.settings.WIRELESS_SETTINGS"),
        Case("26", "डीएनडी ऑन करो", true, "DND", { r -> r.lines.any { it.contains("DND") || it.contains("Do Not Disturb") } || r.started.any { it.action == android.provider.Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS } }),
        // ---- fix 6: wrong handlers (rows 11, 36, 38, 46)
        acts("11", "Rahul ko video call karo", false, "WaCall"), noCall("11", "Rahul ko video call karo", false),
        acts("38", "screen pe price dhundo", false, "ScreenSearch"),
        Case("38", "screen pe price dhundo", false, "not a web search", { r -> r.started.none { it.action == Intent.ACTION_WEB_SEARCH || it.dataString?.contains("google") == true } && !r.actions.contains("WebSearch") }, never = true),
        Case("46", "youtube pe lofi music chalao", false, "YouTube", { r -> r.actions.contains("YouTube") || r.started.any { (it.`package` ?: it.component?.packageName ?: "").contains("youtube") || it.dataString?.contains("youtube") == true } }),
        Case("46", "youtube pe lofi music chalao", false, "not JARVIS music", { r -> r.started.none { it.component?.className?.contains("Music") == true } }, never = true),
        acts("36", "hello type karo", false, "Type"),
        // ---- fix 7: missing commands (rows 16, 44, 55, 58, 59)
        said("16", "silent mode on karo", false, Regex("(?i)silent mode ke liye|phone silent")), said("16", "phone silent karo", false, Regex("(?i)silent mode ke liye|phone silent")),
        said("16", "vibrate mode on karo", false, Regex("(?i)vibrate")), said("16", "साइलेंट मोड ऑन करो", true, Regex("(?i)silent mode ke liye|phone silent")),
        said("16", "ringer normal karo", false, Regex("(?i)ringer normal|normal \\(ring\\)")),
        said("44", "pause karo", false, Regex("Pause kiya")), said("44", "play karo", false, Regex("Play kiya")), said("44", "resume karo", false, Regex("Play kiya")), said("44", "पॉज़ करो", true, Regex("Pause kiya")),
        startedAct("58", "selfie lo", false, android.provider.MediaStore.ACTION_IMAGE_CAPTURE, android.provider.MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA),
        startedAct("58", "photo khincho", false, android.provider.MediaStore.ACTION_IMAGE_CAPTURE, android.provider.MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA),
        startedAct("58", "सेल्फी लो", true, android.provider.MediaStore.ACTION_IMAGE_CAPTURE, android.provider.MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA),
        said("59", "auto rotate on karo", false, Regex("(?i)auto-rotate")),
        startedAct("59", "battery saver on karo", false, android.provider.Settings.ACTION_BATTERY_SAVER_SETTINGS),
        startedAct("59", "power saving on karo", false, android.provider.Settings.ACTION_BATTERY_SAVER_SETTINGS),
        said("55", "instagram lock schedule hatao", false, Regex("(?i)lock schedule laga hi nahi")),
        said("55", "lock schedule band karo", false, Regex("(?i)lock schedule laga hi nahi")),
        said("4", "phone ki settings kholo", false, Regex("Phone ki Settings khol di")),
        Case("4", "phone ki settings kholo", false, "the phone's Settings", { r -> r.started.any { it.action == android.provider.Settings.ACTION_SETTINGS } }),
        // ---- fix 8: wifi etc. without Screen Control = panel + one clear line (rows 19-24)
        Case("19", "wifi on karo", false, "WiFi panel + line", { r -> r.started.any { it.action == android.provider.Settings.Panel.ACTION_WIFI } && r.lines.any { it.contains("Screen Control") } }),
        Case("20", "bluetooth on karo", false, "BT settings + line", { r -> r.started.any { it.action == android.provider.Settings.ACTION_BLUETOOTH_SETTINGS } && r.lines.any { it.contains("Screen Control") } }),
        Case("24", "airplane mode on karo", false, "airplane + line", { r -> r.started.isNotEmpty() && r.lines.any { it.contains("Screen Control") } }),
        // ---- fix 10: advertised examples (section 4)
        noCall("§4.1", "phone ki info batao", false) { r -> r.lines.any { it.contains("GB") || it.contains("Android") || it.contains("Storage") || it.contains("storage") } },
    )

    @Test fun auditPhrasesDoWhatTheySay() {
        val out = StringBuilder("row\tmode\tphrase\twant\tresult\tactions\tstarted\tlog\n"); val fails = ArrayList<String>()
        for (c in cases) {
            val (hit, res) = run(c.text, c.voice, c.ok)
            val pass = if (c.never) c.ok(res) else hit
            val mode = if (!c.voice) "T" else if (c.text.any { it in '\u0900'..'\u097F' }) "D" else "V"
            out.append("${c.row}\t$mode\t${c.text}\t${c.want}\t${if (pass) "PASS" else "FAIL"}\t${res.actions.joinToString(",")}\t${res.startedStr()}\t${res.text.replace("\n", " ").take(300)}\n")
            if (!pass) fails.add("[${c.row} $mode] ${c.text} → want ${c.want}; got actions=${res.actions} started=${res.startedStr()} log=${res.text.take(250)}")
        }
        try { File(System.getProperty("java.io.tmpdir"), "v1613_replay.tsv").writeText(out.toString()) } catch (_: Throwable) {}
        assertTrue("${fails.size} of ${cases.size} failed:\n" + fails.joinToString("\n"), fails.isEmpty())
    }
}
