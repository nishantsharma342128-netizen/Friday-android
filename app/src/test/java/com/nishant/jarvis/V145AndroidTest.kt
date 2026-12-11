package com.nishant.jarvis

import android.app.AlarmManager
import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import android.app.RemoteInput
import android.appwidget.AppWidgetManager
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Looper
import android.widget.FrameLayout
import android.widget.TextView
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** v1.45 entry points + headless natives on Robolectric: widget, tile, launcher trampoline, type box, notification reply, reminders, chains, lock + confirm. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class V145AndroidTest {
    private val app: Application = org.robolectric.RuntimeEnvironment.getApplication()
    private fun idle() = shadowOf(Looper.getMainLooper()).idle()
    private fun logText(): String { idle(); return logOnly() }
    private fun logOnly() = Assistant.log.joinToString("\n") { it.who + ": " + it.text }

    private fun vr(id: String, title: String, owner: String) = """"videoRenderer":{"videoId":"$id","title":{"runs":[{"text":"$title"}]},"ownerText":{"runs":[{"text":"$owner"}]},"lengthText":{"simpleText":"58:10"}}"""
    private val YT = "<html>var ytInitialData = {" + vr("abc123XYZ00", "Python Full Course in 1 Hour", "Code Guru") + "," + vr("def456XYZ00", "Python for Beginners", "Learn Fast") + "};</html>"
    @Before fun setUp() {
        Prefs.init(app); Assistant.init(app); AppCtx.ctx = app; Prefs.apiKey = ""; Assistant.log.clear()
        HandsFree.syncForTests = true; HandsFree.lockOverride = false; HandsFree.aiOverride = null
        HfResults.clear(); app.getSharedPreferences("hands_free", Context.MODE_PRIVATE).edit().clear().commit()
        HandsFree.ytFetch = { _ -> YT }
    }
    @After fun tearDown() { HandsFree.syncForTests = false; HandsFree.lockOverride = null; HandsFree.ytFetch = null; HfReady.override = null }

    @Test fun widgetHasMicChipsAndType() {
        // v1.72: mic + quick buttons open the small Karen voice card (never the full app); default buttons Mausam / News / Score / Music
        val v = HfWidget.views(app, false).apply(app, FrameLayout(app))
        assertEquals("🌤 Mausam", v.findViewById<TextView>(R.id.hf_chip1).text.toString())
        assertEquals(4, HfWidget.CHIPS.size)
        v.findViewById<TextView>(R.id.hf_mic).performClick(); idle()
        val started = shadowOf(app).nextStartedActivity
        assertEquals(KarenWidgetVoiceActivity::class.java.name, started.component?.className)
        assertNull(started.getStringExtra(KarenWidgetVoiceActivity.EXTRA_TEXT))
        v.findViewById<TextView>(R.id.hf_type).performClick(); idle()
        assertEquals(HfListenActivity.ACTION_TYPE, shadowOf(app).nextStartedActivity.action)
        v.findViewById<TextView>(R.id.hf_chip3).performClick(); idle()
        val chip = shadowOf(app).nextStartedActivity
        assertEquals(KarenWidgetVoiceActivity::class.java.name, chip.component?.className); assertEquals("live score batao", chip.getStringExtra(KarenWidgetVoiceActivity.EXTRA_TEXT))
        val mini = HfWidget.views(app, true).apply(app, FrameLayout(app)); assertNotNull(mini.findViewById(R.id.hf_mic))
        // the providers are real installed widgets
        val mgr = AppWidgetManager.getInstance(app)
        val providers = app.packageManager.queryBroadcastReceivers(Intent(AppWidgetManager.ACTION_APPWIDGET_UPDATE).setPackage(app.packageName), 0).map { it.activityInfo.name }
        assertTrue(providers.toString(), HfWidget::class.java.name in providers && HfWidgetMini::class.java.name in providers)
        val id = shadowOf(mgr).createWidget(HfWidget::class.java, R.layout.hf_widget)
        assertNotNull(shadowOf(mgr).getViewFor(id))
    }

    @Test fun tileListensDirectly() {
        val tile = Robolectric.buildService(JarvisTileService::class.java).create().get()
        tile.onClick(); idle()
        val i = shadowOf(app).nextStartedActivity
        assertEquals(HfListenActivity::class.java.name, i?.component?.className)
    }

    @Test fun listenTrampolineStartsServiceOrFallsBack() {
        // no overlay permission → opens JARVIS listening screen
        Robolectric.buildActivity(HfListenActivity::class.java, Intent(app, HfListenActivity::class.java)).setup()
        assertEquals("listen", HfListenActivity.lastStarted)
        val f = shadowOf(app).nextStartedActivity; assertEquals(MainActivity.ACTION_LISTEN, f.action)
        // permissions there → straight to the listening service, no screen
        org.robolectric.shadows.ShadowSettings.setCanDrawOverlays(true); shadowOf(app).grantPermissions(android.Manifest.permission.RECORD_AUDIO)
        val a = Robolectric.buildActivity(HfListenActivity::class.java, Intent(app, HfListenActivity::class.java)).setup().get()
        val svcs = generateSequence { shadowOf(app).nextStartedService }.toList()
        assertTrue(svcs.toString(), svcs.any { it.action == JarvisService.ACTION_LISTEN })
        assertTrue(a.isFinishing)
        // "last answer" shortcut speaks the last result
        HandsFree.show("weather", "Delhi mein 31° aur dhoop")
        Robolectric.buildActivity(HfListenActivity::class.java, Intent(HfListenActivity.ACTION_LAST)).setup()
        assertEquals("last", HfListenActivity.lastStarted); idle()
        assertTrue(logText(), logText().contains("31°"))
    }

    @Test fun shortcutsPointToTrampoline() {
        val xml = app.resources.getXml(R.xml.shortcuts); var n = 0
        while (xml.next() != org.xmlpull.v1.XmlPullParser.END_DOCUMENT) if (xml.eventType == org.xmlpull.v1.XmlPullParser.START_TAG && xml.name == "intent") {
            assertEquals("com.nishant.jarvis.HfListenActivity", xml.getAttributeValue("http://schemas.android.com/apk/res/android", "targetClass")); n++ }
        assertEquals(3, n)
    }

    @Test fun typeBoxRunsCommandAndNotifies() {
        val c = Robolectric.buildActivity(HfTypeActivity::class.java).setup(); val act = c.get()
        val d = act.dialog!!; assertTrue(d.isShowing)
        val input = d.window!!.decorView.findViewWithTag<android.widget.EditText>("hf_type_input"); input.setText("ye note karo dahi lana hai")
        d.getButton(android.app.AlertDialog.BUTTON_POSITIVE).performClick(); idle()
        assertTrue(HfNotes.all(app).toString(), HfNotes.all(app).any { it.contains("dahi") })
        val nm = shadowOf(app.getSystemService(NotificationManager::class.java))
        val n = nm.allNotifications.firstOrNull { it.extras.getString(Notification.EXTRA_TITLE).orEmpty().startsWith("⌨️") || it.extras.getString(Notification.EXTRA_TITLE) == "🤖 JARVIS" }
        assertNotNull("typed command notification", n)
    }

    @Test fun serviceNotificationHasInlineLikhoAndRunsTypedText() {
        val c = Robolectric.buildService(JarvisService::class.java).create().startCommand(0, 1); idle()
        val nm = shadowOf(app.getSystemService(NotificationManager::class.java))
        val n = nm.allNotifications.first { it.actions?.any { a -> a.title.toString().contains("Likho") } == true }
        val act = n.actions.first { it.title.toString().contains("Likho") }
        assertEquals(HfNotif.KEY_TEXT, act.remoteInputs.single().resultKey)
        // what Android sends when he types "torch on" in the notification
        val i = Intent(app, JarvisService::class.java).setAction(JarvisService.ACTION_TYPED)
        RemoteInput.addResultsToIntent(act.remoteInputs, i, Bundle().apply { putCharSequence(HfNotif.KEY_TEXT, "mera note: kal gym jaana hai") })
        c.get().onStartCommand(i, 0, 2); idle()
        assertTrue(logText(), logText().contains("kal gym jaana hai"))
        c.destroy()
    }

    @Test fun voiceReminderSchedulesAndFires() {
        assertTrue(HandsFree.handle(app, "10 minute baad yaad dilana chai band karni hai")); shadowOf(Looper.getMainLooper()).idle()
        val r = HfReminders.all(app).single(); assertEquals("chai band karni hai", r.text)
        val am = shadowOf(app.getSystemService(AlarmManager::class.java))
        assertNotNull(am.peekNextScheduledAlarm())
        assertTrue(logText(), logText().contains("Reminder lag gaya"))
        HfReminders.fire(app, r.id); idle()
        val nm = shadowOf(app.getSystemService(NotificationManager::class.java))
        assertTrue(nm.allNotifications.any { it.extras.getCharSequence(Notification.EXTRA_TITLE).toString().contains("chai") })
        assertTrue("one-shot removed after firing", HfReminders.all(app).isEmpty())
        assertTrue(HandsFree.handle(app, "kal subah 8 baje yaad dilana doctor ke paas jaana hai")); shadowOf(Looper.getMainLooper()).idle()
        assertTrue(HandsFree.handle(app, "har roz raat 10 baje yaad dilana dawai leni hai")); shadowOf(Looper.getMainLooper()).idle()
        assertEquals(listOf("none", "daily"), HfReminders.all(app).map { it.repeat })
        assertTrue(HandsFree.handle(app, "mere reminders batao")); idle(); assertTrue(logText(), logText().contains("doctor"))
        assertTrue(HandsFree.handle(app, "doctor wala reminder cancel karo")); idle()   // v2.3: the owner hand-off line is spoken first, the cancel runs after it
        assertEquals(listOf("dawai leni hai"), HfReminders.all(app).map { it.text })
    }

    @Test fun chainSearchThenCopyThenShareConfirm() {
        assertTrue(HandsFree.handle(app, "youtube pe python tutorial dhundo, title copy karo"))
        idle()
        val clip = (app.getSystemService(ClipboardManager::class.java)).primaryClip?.getItemAt(0)?.text.toString()
        assertEquals("Python Full Course in 1 Hour", clip)
        // "ye share karo": the share sheet itself is the confirmation (nothing leaves without his tap)
        assertTrue(HandsFree.handle(app, "ye share karo")); idle()
        val started = shadowOf(app).nextStartedActivity
        assertTrue("share sheet opened", started != null && (started.action == Intent.ACTION_CHOOSER || started.action == Intent.ACTION_SEND))
        val sent = if (started.action == Intent.ACTION_CHOOSER) started.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)!! else started
        assertEquals("Python Full Course in 1 Hour", sent.getStringExtra(Intent.EXTRA_TEXT)?.lines()?.first())
        // a real outward step (WhatsApp message to someone) asks Haan/Nahi: delete-type tool here
        shadowOf(app).grantPermissions(android.Manifest.permission.RECORD_AUDIO)
        RiskPolicy.useStore(RiskPolicy.MemStore(RiskPolicy.Mode.HAR_BAAR.name))   // v1.53: "Har baar" = the old always-ask behaviour
        HandsFree.run(app, HfTools.byId("memory_forget")!!, mapOf("what" to "chai"), "chai wali baat bhool jao")
        assertTrue(logText(), logText().contains("Haan") || logText().contains("haan"))
        Assistant.handleText("nahi", fromVoice = false)
        assertTrue(logText(), logText().contains("nahi kiya"))
    }

    @Test fun lockScreenOnlySafe() {
        HandsFree.lockOverride = true
        HandsFree.run(app, HfTools.byId("wa_message")!!, mapOf("contact" to "Rahul", "text" to "hi"), "rahul ko whatsapp karo hi")
        assertTrue(logText(), logText().contains("unlock", ignoreCase = true))
        HandsFree.run(app, HfTools.byId("note_save")!!, mapOf("text" to "doodh lena"), "note karo doodh lena"); idle()
        assertTrue(HfNotes.all(app).contains("doodh lena"))
        HandsFree.lockOverride = false
        HandsFree.run(app, HfTools.byId("browser_agent")!!, mapOf("task" to "amazon pe order karke payment kar do"), "")
        assertTrue(logText(), logText().contains("payment", ignoreCase = true) || logText().contains("khud", ignoreCase = true))
    }

    @Test fun aiDecisionRunsToolsWithDataPassing() {
        val d = HfBrain.Decision(listOf(HfBrain.Call("youtube_search", mapOf("query" to "lofi")), HfBrain.Call("note_save", mapOf("text" to "{{s1.title}}"))), "Ho gaya", "groq", "Groq", "m", HfBrain.Mode.NATIVE, emptyList())
        HandsFree.runDecision(app, d, "lofi dhundo aur pehle ka naam note karo"); idle()
        assertTrue(HfNotes.all(app).toString(), HfNotes.all(app).contains("Python Full Course in 1 Hour"))
    }

    @Test fun codeSnippetAndPacksSpoken() {
        assertTrue(HandsFree.handle(app, "shared preferences ka code dikhao")); idle()
        assertTrue(logText(), logText().contains("SharedPreferences", ignoreCase = true) || logText().contains("snippet", ignoreCase = true))
        assertTrue(HandsFree.handle(app, "meri cooking video ke liye title aur hashtags do")); idle()
        assertTrue(logText(), logText().contains("#"))
    }

    @Test fun readinessRowsInSelfCheck() {
        HfReady.override = listOf(HfReady.Check("assistant", "Default assistant = JARVIS", false, "", "Set karo"), HfReady.Check("mic", "Mic", true, "", ""))
        val rows = SelfCheck.local(app).filter { it.group.startsWith("🎙️") }
        assertTrue(rows.toString(), rows.size == 3 && rows.all { it.optional }); assertTrue(rows[0].title.contains("50%"))
    }

    @Test fun typoAndTypedFallback() {
        HandsFree.handle(app, "batry kitne percent h"); idle()
        assertTrue(logText(), logText().contains("Battery"))
    }
}
