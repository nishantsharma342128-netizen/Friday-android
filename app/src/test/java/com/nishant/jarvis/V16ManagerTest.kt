package com.nishant.jarvis

import android.app.NotificationManager
import android.content.ClipboardManager
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import org.robolectric.shadows.ShadowAlertDialog
import android.content.Intent
import android.net.Uri
import android.content.pm.ResolveInfo
import android.content.pm.ActivityInfo
import android.widget.TextView
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class V16ManagerTest {
    @Test fun destinationFaceAndFacelessNeverCross() {
        val now = 1792980000000L
        val clue = TrendClue("phone se coding kaise kare", "phone se coding", now, FridayCore.autocompleteUrl("phone se coding"))
        val face = FridayCore.generate(clue.topic, FridayDestination.YOUTUBE_FACE, clue, now)
        val screen = FridayCore.generate(clue.topic, FridayDestination.YOUTUBE_FACELESS, clue, now)
        val ig = FridayCore.generate(clue.topic, FridayDestination.INSTAGRAM_FACELESS, clue, now)
        assertEquals("YouTube @phonetocode · face", face.destination.display)
        assertEquals("YouTube @phone2codee · faceless", screen.destination.display)
        assertEquals("Instagram @phone2codee · reel", ig.destination.display)
        assertTrue(face.hook.contains("Camera hook"))
        assertTrue(screen.hook.contains("On-screen hook"))
        assertEquals("Instagram", ig.destination.platform)
        val stored = FridayDraft.fromJson(ig.toJson())
        assertEquals(ig.destination, stored.destination)
        assertEquals(ig.caption, stored.caption)
    }

    @Test fun voiceRoutesToCreatorDesk() {
        for (phrase in listOf("trending topics dikhao", "coding ideas do", "creator desk kholo", "instagram report dikhao"))
            assertTrue(phrase, VideoParser.parse(phrase) is Cmd.ChannelReport)
    }

    @Test fun postingRequiresExplicitReviewAndCorrectDestination() {
        val d = FridayCore.generate("python on phone", FridayDestination.YOUTUBE_FACE)
        assertFalse(FridayCore.canHandoff(d, d.destination, false))
        assertFalse(FridayCore.canHandoff(d, FridayDestination.YOUTUBE_FACELESS, true))
        assertFalse(FridayCore.canHandoff(d, FridayDestination.INSTAGRAM_FACELESS, true))
        assertTrue(FridayCore.canHandoff(d, FridayDestination.YOUTUBE_FACE, true))
        val m = java.io.File("src/main/java/com/nishant/jarvis/FridayManagerActivity.kt").readText()
        assertTrue(m.contains("setPositiveButton(\"Copy draft & open app\")"))
        assertFalse(m.contains("videos.insert"))
        assertFalse(m.contains("instagram_content_publish"))
    }

    @Test fun observedSourceIsNotARecencyOrPopularityClaim() {
        val now = 1792980000000L
        val source = "[\"phone se coding\",[\"phone se coding kaise kare\",\"mobile se coding in hindi\",\"phone se code hatane ka tarika\"]]"
        val found = FridayCore.parseSuggestions(source, "phone se coding", now)
        assertEquals(2, found.size)
        assertEquals("phone se coding kaise kare", found.first().topic)
        assertTrue(found.all { it.sourceUrl.contains("ds=yt") && it.sourceUrl.contains("gl=IN") && it.observedAt == now })
        assertTrue(FridayCore.isRecent(found.first(), now + 23 * 3600_000L))
        assertFalse(FridayCore.isRecent(found.first(), now + 25 * 3600_000L))
        val manual = FridayCore.generate("AI coding", FridayDestination.YOUTUBE_FACE, null, now)
        assertEquals(0L, manual.sourceTime)
        assertTrue(manual.source.contains("Manual idea"))
        assertTrue(FridayCore.report(found, now + 25 * 3600_000L).contains("No fresh evidence"))
        assertTrue(FridayCore.report(found, now).contains("not verified trends"))
        assertFalse(FridayCore.report(found, now).contains("trending now"))
    }

    @Test fun dailyAlertDedupAndHistoryPersist() {
        val app = RuntimeEnvironment.getApplication()
        app.getSharedPreferences("friday_manager", 0).edit().clear().commit()
        val store = FridayStore(app)
        val now = 1792980000000L
        assertTrue(store.claimNotification(now))
        assertFalse(store.claimNotification(now + 60_000L))
        assertTrue(store.claimNotification(now + 25 * 3600_000L))
        val report = store.saveReport(now)
        assertEquals(report, FridayStore(app).reports().first())
        assertEquals(1, store.reports().size)
    }

    @Test fun reportReceiverDoesNotRepeatSameDay() {
        val app = RuntimeEnvironment.getApplication()
        app.getSharedPreferences("friday_manager", 0).edit().clear().commit()
        val store = FridayStore(app)
        store.setDailyEnabled(true)
        shadowOf(app).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
        val receiver = FridayReportReceiver()
        receiver.onReceive(app, Intent(app, FridayReportReceiver::class.java))
        receiver.onReceive(app, Intent(app, FridayReportReceiver::class.java))
        assertEquals(1, store.reports().size)
        store.setDailyEnabled(false)
    }

    @Test fun geminiAbsentKeyCannotSendAndOfflineDraftStillWorks() {
        val d = FridayCore.generate("phone pe Python", FridayDestination.INSTAGRAM_FACELESS)
        try { FridaySeo.enhance(d, ""); fail("no key should stop network") }
        catch (e: IllegalArgumentException) { assertTrue(e.message!!.contains("key")) }
        assertEquals(d.destination, FridayDraft.fromJson(d.toJson()).destination)
    }

    private fun buttons(v: View): List<Button> = (if (v is Button) listOf(v) else emptyList()) +
        (if (v is ViewGroup) (0 until v.childCount).flatMap { buttons(v.getChildAt(it)) } else emptyList())

    @Test fun uiHandoffRequiresDialogPositiveAndCopiesCorrectDraft() {
        val app = RuntimeEnvironment.getApplication()
        app.getSharedPreferences("friday_manager", 0).edit().clear().commit()
        val draft = FridayCore.generate("Python phone par", FridayDestination.YOUTUBE_FACELESS)
        FridayStore(app).addDraft(draft)
        shadowOf(app.packageManager).addResolveInfoForIntent(
            Intent(Intent.ACTION_VIEW, Uri.parse("https://studio.youtube.com/")),
            ResolveInfo().apply { activityInfo = ActivityInfo().apply { packageName = "com.android.browser"; name = "Browser" } })
        val a = Robolectric.buildActivity(FridayManagerActivity::class.java).setup().get()
        buttons(a.window.decorView).first { it.text.toString().contains("${draft.destination.display} · ${draft.topic}") }.performClick()
        buttons(a.window.decorView).first { it.text.toString().contains("Review handoff to") }.performClick()
        assertNull("Opening review must not launch a platform", shadowOf(a).nextStartedActivity)
        val dialog = ShadowAlertDialog.getLatestAlertDialog()
        assertTrue(dialog.isShowing)
        assertTrue(dialog.findViewById<android.widget.TextView>(android.R.id.message).text.contains("@phone2codee"))
        dialog.getButton(android.app.AlertDialog.BUTTON_NEGATIVE).performClick()
        assertNull("Cancel means no handoff", shadowOf(a).nextStartedActivity)
        buttons(a.window.decorView).first { it.text.toString().contains("Review handoff to") }.performClick()
        ShadowAlertDialog.getLatestAlertDialog().getButton(android.app.AlertDialog.BUTTON_POSITIVE).performClick()
        shadowOf(android.os.Looper.getMainLooper()).idle()
        val started = shadowOf(a).nextStartedActivity
        assertNotNull(started)
        assertEquals(Intent.ACTION_VIEW, started.action)
        assertEquals("https://studio.youtube.com/", started.data.toString())
        val clip = (a.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as ClipboardManager).primaryClip!!
        assertTrue(clip.getItemAt(0).text.contains(draft.title))
    }

    @Test fun activityShowsAccountsAndDoesNotLaunchUploadOnOpen() {
        val a = Robolectric.buildActivity(FridayManagerActivity::class.java).setup().get()
        val all = mutableListOf<String>()
        fun collect(v: View) {
            if (v is TextView) all += v.text.toString()
            if (v is ViewGroup) for (i in 0 until v.childCount) collect(v.getChildAt(i))
        }
        collect(a.window.decorView)
        assertTrue(all.any { it.contains("YouTube @phonetocode") })
        assertTrue(all.any { it.contains("YouTube @phone2codee") })
        assertTrue(all.any { it.contains("Instagram @phone2codee") })
        assertTrue(all.any { it.contains("No passwords") })
        assertNull(shadowOf(a).nextStartedActivity)
    }
}
