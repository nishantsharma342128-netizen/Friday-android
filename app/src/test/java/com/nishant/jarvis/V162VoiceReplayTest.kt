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

/**
 * v1.62 (his Nov 2 "sare features check kar voice se link hai ya nahi … ek bhi feature mat chodna"): the voice audit's 136 features ×
 * their phrases (Latin + Devanagari as the हिंदी recogniser writes them) + the trip phrases, replayed through the REAL router
 * (Assistant.handleText, spoken). What each sentence reached is read from RouteProbe (the executors), the routeStage and the screens started.
 * Table: src/test/resources/v162_phrases.tsv — row, set, phrase, audit mark, accepted features (tool id, dest:x, cmd:X, act:Screen; "x*" = prefix).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class V162VoiceReplayTest {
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

    private fun install(pkg: String, label: String) {
        val pm = shadowOf(app.packageManager)
        val ai = ApplicationInfo().apply { packageName = pkg; name = label; nonLocalizedLabel = label }
        pm.installPackage(PackageInfo().apply { packageName = pkg; applicationInfo = ai })
        pm.addResolveInfoForIntent(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), ResolveInfo().apply {
            nonLocalizedLabel = label
            activityInfo = ActivityInfo().apply { packageName = pkg; name = "$pkg.Main"; applicationInfo = ai; nonLocalizedLabel = label } })
    }


    private val app get() = RuntimeEnvironment.getApplication()

    @Before fun setUp() {
        shadowOf(app).grantPermissions(Manifest.permission.RECORD_AUDIO, Manifest.permission.READ_CONTACTS)
        Prefs.onboarded = true
        Assistant.init(app)
        listOf("com.whatsapp" to "WhatsApp", "com.whatsapp.w4b" to "WhatsApp Business", "com.google.android.youtube" to "YouTube",
            "com.instagram.android" to "Instagram", "com.android.chrome" to "Chrome", "com.google.android.GoogleCamera" to "Camera",
            "com.google.android.calculator" to "Calculator").forEach { (p, l) -> install(p, l) }
        Actions.clearAppCache()
        ShadowContentResolver.registerProviderInternal(ContactsContract.AUTHORITY, FakeContacts().also { it.onCreate() })
        HandsFree.lockOverride = false
        TripActivity.liveMap = false
        // v1.67 boss rows: JARVIS/FRIDAY background jobs run inline with a stand-in builder (no network in the replay)
        TaskHub.inline = true; TaskHub.speak = { }
        for (k in TaskHubCore.Kind.values()) TaskHub.runners[k] = TaskHub.Runner { _, _, p -> p(50, "code"); "edith:replay" }
        reset()
    }
    @After fun tearDown() { repeat(5) { idle(); Thread.sleep(30) }; reset(); HandsFree.lockOverride = null; TaskHub.inline = false; TaskHub.runners.clear(); TaskHub.speak = { l -> try { Assistant.say(l) } catch (_: Throwable) {} } }
    private fun reset() {
        McuAgent.cancelForNew(); PowerPack.cancelForNew(); PowerPack.chainRunning = false; Assistant.pendingFollowUp = null; ActionLog.clear(); Assistant.log.clear(); Actions.bgOverride = false
        Assistant.editorTarget = null; Assistant.edithTarget = null; Assistant.sceneTarget = null; Assistant.partsTarget = null
        try { Persona.set(Persona.JARVIS); Prefs.bossMode = false; TaskHub.reset(app) } catch (_: Throwable) {}
        try { V146J2Translator.state = J2Trans.State() } catch (_: Throwable) {}
        try { if (LangRuntime.mode != Langs.HINGLISH) LangRuntime.mode = Langs.HINGLISH } catch (_: Throwable) {}
        try { ModesAndroid.stop(app, speak = false) } catch (_: Throwable) {}
        try { TripVoice.sayFn = { } } catch (_: Throwable) {}
        repeat(4) { idle(); Thread.sleep(120) }
        drain(); RouteProbe.take(); Assistant.pendingFollowUp = null
    }
    private fun drain(): List<Intent> { val l = ArrayList<Intent>(); while (true) { val i = shadowOf(app).nextStartedActivity ?: break; l.add(i) }; return l }
    private fun idle() { val s = shadowOf(Looper.getMainLooper()); s.idleFor(Duration.ofMillis(300)); s.idle() }

    data class Row(val row: Int, val set: String, val text: String, val audit: String, val want: List<String>)
    private fun table(): List<Row> {
        val f = listOf(File("src/test/resources/v162_phrases.tsv"), File("app/src/test/resources/v162_phrases.tsv")).first { it.exists() }
        return f.readLines().filter { it.isNotBlank() }.map { l -> val c = l.split("\t")
            Row(c[0].toInt(), c[1], c[2], c.getOrElse(3) { "" }, c.getOrElse(4) { "" }.split(",").map { it.trim() }.filter { it.isNotEmpty() }) }
    }

    /** Everything the sentence reached: probe hits, the last route stage, started screens / apps. */
    private fun signature(text: String, boss: Boolean = false): List<String> {
        reset()
        if (boss) { Prefs.bossMode = true; Persona.set(Persona.EDITH) }   // v1.67: ISHA (boss mode, the phone default) is the one he talks to
        Assistant.handleText(text, fromVoice = true)
        val started = ArrayList<Intent>()
        repeat(6) { idle(); started.addAll(drain()) }
        val sig = ArrayList<String>(RouteProbe.peek())
        sig.add("stage:" + Assistant.routeStage)
        started.forEach { i ->
            i.component?.className?.substringAfterLast('.')?.let { c -> sig.add("act:$c"); i.extras?.keySet()?.forEach { k -> val v = i.extras?.get(k); if (v is String && v.length < 30) sig.add("act:$c#$v") } }
            (i.component?.packageName ?: i.`package`)?.takeIf { it != app.packageName }?.let { sig.add("pkg:$it") }
            i.action?.let { sig.add("intent:$it") }
        }
        return sig
    }

    private fun matches(sig: List<String>, want: List<String>): Boolean = want.any { w0 ->
        val w = if (w0.contains(':')) w0 else "tool:$w0"
        if (w.endsWith("*")) sig.any { it.startsWith(w.dropLast(1)) } else sig.any { it == w }
    }

    @Test fun everyFeatureByVoice() {
        val rows = table()
        val out = StringBuilder("row\tset\tphrase\taudit\tresult\tsignature\troman\n"); val fails = ArrayList<String>()
        var judged = 0; var pass = 0
        for (r in rows) {
            val sig = try { signature(r.text, r.set.startsWith("boss")) } catch (e: Throwable) { listOf("crash:" + e.javaClass.simpleName + ":" + e.message?.take(80)) }
            val ok = if (r.want.isEmpty()) null else matches(sig, r.want)
            if (ok != null) { judged++; if (ok) pass++ else fails.add("[${r.row} ${r.set}] ${r.text} → want ${r.want}; got $sig") }
            out.append("${r.row}\t${r.set}\t${r.text}\t${r.audit}\t${ok?.let { if (it) "PASS" else "FAIL" } ?: "-"}\t${sig.joinToString(" ")}\t${if (r.set == "dev") AppCmd.preNormalize(r.text) else ""}\n")
        }
        try { File(System.getProperty("java.io.tmpdir"), "v162_replay.tsv").writeText(out.toString()) } catch (_: Throwable) {}
        println("V162 replay: $pass / $judged pass")
        // v1.62 floors (v1.61.3 baseline on this table: feat 255/352, dev 15/35, trip 8/26): every trip phrase, ≥ 33/35 Devanagari, ≥ 405/413 overall
        val tripFails = fails.filter { it.contains(" trip]") }; val devPass = rows.count { it.set == "dev" } - fails.count { it.contains(" dev]") }
        assertTrue("trip phrases failed:\n" + tripFails.joinToString("\n"), tripFails.isEmpty())
        assertTrue("Devanagari $devPass/35:\n" + fails.filter { it.contains(" dev]") }.joinToString("\n"), devPass >= 33)
        assertTrue("$pass / $judged (floor 426):\n" + fails.joinToString("\n"), pass >= 426)   // v1.67: 416 + the 11 ISHA-boss rows, 1 slack   // v1.66: 410/413 + the 7 Desk Buddy rows = 417 alone; 2 slack for the known order-flaky follow-up rows (row 111 seen once in a full run)
    }

    @Test fun version162() {
        assertTrue(AppVersion.CODE >= 76)   // v1.63 bumped to 77 (V163EditorTest pins it)
        val g = File("build.gradle").readText(); assertTrue(g.contains("versionCode ${AppVersion.CODE}"))
    }
}
