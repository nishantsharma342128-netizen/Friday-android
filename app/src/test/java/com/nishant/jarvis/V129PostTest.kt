package com.nishant.jarvis

import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.util.Calendar
import java.util.TimeZone

/** v1.29 Part 1 + 2: FRIDAY Post Scheduler + Drive Auto-Pilot (pure logic; fixtures from the box under src/test/resources/v129). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class V129PostTest {
    private val ist = TimeZone.getTimeZone("Asia/Kolkata")
    /** Thu 29 Oct 2026, 23:00 IST. */
    private val now = Calendar.getInstance(ist).apply { clear(); set(2026, Calendar.OCTOBER, 29, 23, 0, 0) }.timeInMillis
    private fun at(d: Int, h: Int, m: Int = 0, mo: Int = Calendar.OCTOBER) = Calendar.getInstance(ist).apply { clear(); set(2026, mo, d, h, m, 0) }.timeInMillis
    private fun p(s: String) = PostTime.parse(s, now, ist)
    private fun fx(n: String) = File("src/test/resources/v129/$n").readText()

    @Test fun timeParsing() {
        assertEquals(at(30, 18), p("FRIDAY, kal 6 baje ye video Instagram pe daal"))
        assertEquals(at(30, 9), p("kal subah 9 baje"))
        assertEquals(at(30, 18, 30), p("kal shaam saade 6 baje"))
        assertEquals(at(31, 10, 30), p("parso 10:30 am"))
        assertEquals(at(30, 21), p("kal raat 9 baje youtube pe"))
        assertEquals(at(30, 13), p("kal dopahar 1 baje"))
        assertEquals(at(30, 7), p("7 am"))                              // past today → tomorrow
        assertEquals(at(1, 18, mo = Calendar.NOVEMBER), p("sunday 6 baje"))
        assertEquals(at(30, 18), p("friday ko 6 baje"))       // Thu night → "friday ko" = tomorrow (Oct 30)
        assertEquals(at(30, 18), p("agle friday 6 baje"))
        assertEquals(at(30, 18), p("FRIDAY, 6 baje post kar"))                     // the persona name is not a weekday
        assertEquals(at(5, 20, mo = Calendar.NOVEMBER), p("5 nov 8 pm"))
        assertEquals(now + 10 * 60_000L, p("10 minute baad post kar"))
        assertEquals(at(30, 18), p("kal"))                              // day only → shaam 6
        assertNull(p("ye video instagram pe daal"))
        assertEquals(at(30, 18), p("FRIDAY, kal chhe baje daal"))
        assertEquals("Kal 6:00 PM", PostTime.label(at(30, 18), now, ist))
        assertEquals("kal shaam 6:00 baje", PostTime.spoken(at(30, 18), now, ist))
        assertEquals("Aaj", PostTime.dayLabel(now + 30 * 60_000L, now, ist))
    }

    @Test fun storeQueueLogAndDue() {
        val dir = File.createTempFile("postq", "").apply { delete(); mkdirs() }
        val st = PostStore(dir)
        val a = PostItem("a", "/v/a.mp4", "Title A", "cap #x", "", listOf(PostPlatform.IG, PostPlatform.YT), now + 3_600_000L, emptyMap(), createdAt = now)
        val b = PostItem("b", "/v/b.mp4", "Title B", "", "", listOf(PostPlatform.YT), now - 60_000L, emptyMap(), createdAt = now)
        st.put(a); st.put(b)
        assertEquals(listOf("b", "a"), st.upcoming().map { it.id })
        assertEquals(listOf("b"), st.due(now).map { it.id })
        st.update("b") { it.with(PostPlatform.YT, PostStatus.POSTED) }
        assertFalse(st.get("b")!!.open); assertTrue(st.get("b")!!.done)
        assertEquals(PostStatus.QUEUED, st.get("a")!!.statusOf(PostPlatform.IG))
        st.addLog(PostLogEntry(now, "b", PostPlatform.YT, PostStatus.POSTED, "ok", "Title B"))
        assertEquals(1, PostStore(dir).log().size)                     // survives a "restart" (new store on the same dir)
        assertEquals("Title B", st.get("b")!!.captionText)
        st.prune(now + 30L * 86_400_000L); assertEquals(listOf("a"), st.all().map { it.id })
        assertEquals(a.copy(status = emptyMap()).json().toString(), PostItem.from(a.json()).json().toString())
    }

    private fun ig(vararg n: UiNode) = n.toList()
    @Test fun instagramTapThrough() {
        val s = PostFlow.State(PostPlatform.IG, "Mera JARVIS 🤖 #coding", "Mera JARVIS", 0L)
        var t = 3000L
        // 1) a "New ways to share" pop-up
        val popup = ig(UiNode(text = "Reels are now shared"), UiNode(text = "OK", clickable = true))
        assertEquals("pop-up hataya", (PostFlow.next(s, popup, t) as PostFlow.Act.Tap).what.substringBefore(" ("))
        // 2) the reel editor: Discard + Next
        t += 2000
        val editor = ig(UiNode(desc = "Discard", clickable = true), UiNode(text = "Next", clickable = true, id = "com.instagram.android:id/clips_right_action_button"))
        val a2 = PostFlow.next(s, editor, t) as PostFlow.Act.Tap; assertEquals(1, a2.i)            // Next, never Discard
        // 3) the caption screen
        t += 2000
        val cap = ig(UiNode(text = "", hint = "Write a caption…", editable = true, id = "com.instagram.android:id/caption_input_text_view"), UiNode(text = "Share", clickable = true))
        val a3 = PostFlow.next(s, cap, t) as PostFlow.Act.Fill; assertEquals(0, a3.i); assertEquals("Mera JARVIS 🤖 #coding", a3.text)
        t += 2000
        val a4 = PostFlow.next(s, cap, t) as PostFlow.Act.Tap; assertEquals(1, a4.i); assertEquals("Share", a4.what)
        // 4) composer gone → done
        t += 2000
        assertEquals(PostFlow.Act.Wait, PostFlow.next(s, ig(UiNode(text = "Home")), t))
        val done = PostFlow.next(s, ig(UiNode(text = "Home")), t + 900) as PostFlow.Act.Done
        assertTrue(done.ok)
    }

    @Test fun youtubeShortsTapThrough() {
        val s = PostFlow.State(PostPlatform.YT, "Phone se coding #shorts", "Phone se JARVIS banaya", 0L)
        var t = 3000L
        val a1 = PostFlow.next(s, listOf(UiNode(desc = "Close", clickable = true), UiNode(text = "Next", clickable = true)), t) as PostFlow.Act.Tap; assertEquals(1, a1.i)
        t += 2000
        val details = listOf(UiNode(hint = "Caption your Short", editable = true), UiNode(text = "Select audience"), UiNode(text = "No, it's not made for kids", clickable = true),
            UiNode(text = "Upload Short", clickable = true))
        val f = PostFlow.next(s, details, t) as PostFlow.Act.Fill; assertEquals(0, f.i); assertEquals("Phone se JARVIS banaya", f.text)
        t += 2000
        val k = PostFlow.next(s, details, t) as PostFlow.Act.Tap; assertEquals(2, k.i)
        t += 2000
        val up = PostFlow.next(s, details, t) as PostFlow.Act.Tap; assertEquals(3, up.i); assertEquals("Upload", up.what)
        t += 2000
        assertTrue((PostFlow.next(s, listOf(UiNode(text = "Uploading…")), t) as PostFlow.Act.Done).ok)
        // Hindi labels
        val h = PostFlow.State(PostPlatform.YT, "", "", 0L)
        assertEquals(0, (PostFlow.next(h, listOf(UiNode(text = "अपलोड करें", clickable = true)), 5000) as PostFlow.Act.Tap).i)
    }

    @Test fun timeoutAndNeverDangerousTaps() {
        val s = PostFlow.State(PostPlatform.IG, "x", "x", 0L)
        val only = listOf(UiNode(text = "Discard", clickable = true), UiNode(text = "Delete", clickable = true), UiNode(text = "Cancel", clickable = true))
        assertEquals(PostFlow.Act.Wait, PostFlow.next(s, only, 5000))
        val d = PostFlow.next(s, only, PostFlow.TIMEOUT_MS + 1) as PostFlow.Act.Done
        assertFalse(d.ok); assertTrue(d.reason, d.reason.contains("time khatam"))
    }

    @Test fun shareTargetAndForm() {
        val ig = listOf("com.instagram.direct.share.handler.DirectShareHandlerActivity", "com.instagram.share.handleractivity.StoryShareHandlerActivity",
            "com.instagram.share.handleractivity.ReelShareHandlerActivity", "com.instagram.share.handleractivity.ShareHandlerActivity")
        assertEquals("com.instagram.share.handleractivity.ReelShareHandlerActivity", PostShare.pick(PostPlatform.IG, ig))
        assertEquals("com.instagram.share.handleractivity.ShareHandlerActivity", PostShare.pick(PostPlatform.IG, ig.filterNot { it.contains("Reel") }))
        assertEquals("com.google.android.apps.youtube.app.application.Shell\$UploadActivity", PostShare.pick(PostPlatform.YT, listOf("com.google.android.apps.youtube.app.application.Shell\$UploadActivity")))
        assertNull(PostShare.pick(PostPlatform.YT, emptyList()))
        assertEquals("Pehle video chuno.", PostCheck.form(false, now + 3_600_000L, now, setOf(PostPlatform.IG)))
        assertNotNull(PostCheck.form(true, now, now, setOf(PostPlatform.IG)))
        assertNull(PostCheck.form(true, now + 3_600_000L, now, setOf(PostPlatform.IG, PostPlatform.YT)))
        assertEquals(listOf(PostPlatform.IG), PostPlatform.of(ToolRouter.platformOf("kal 6 baje ye video instagram pe daal")))
        assertEquals(PostPlatform.ALL, PostPlatform.of(ToolRouter.platformOf("insta aur youtube dono pe")))
    }

    // ---------------------------------------------------------------- Auto-Pilot
    @Test fun driveLinksAndListing() {
        assertEquals("1wK8j3f4HNi-fvD7lYqSUfJq7MIQrSsMF", DriveFolder.id("https://drive.google.com/drive/folders/1wK8j3f4HNi-fvD7lYqSUfJq7MIQrSsMF?usp=sharing"))
        assertEquals("1wK8j3f4HNi-fvD7lYqSUfJq7MIQrSsMF", DriveFolder.id("https://drive.google.com/drive/u/0/folders/1wK8j3f4HNi-fvD7lYqSUfJq7MIQrSsMF"))
        assertEquals("1wK8j3f4HNi-fvD7lYqSUfJq7MIQrSsMF", DriveFolder.id("https://drive.google.com/open?id=1wK8j3f4HNi-fvD7lYqSUfJq7MIQrSsMF"))
        assertNull(DriveFolder.id("https://www.instagram.com/reel/abc"))
        // real public folder with videos, saved from the box on 2026-10-29
        val files = DriveFolder.parse(fx("drive_embedded_videos.html"))
        assertEquals(6, files.size)
        val vids = files.filter { it.isVideo }
        assertEquals(5, vids.size)
        assertTrue(files.any { !it.isVideo && it.name.startsWith("INSTRUCTIONS") })
        assertEquals("1Ffr5gfy5MK1vKqmRzGIe5phdY4yjNaa9", vids.first { it.name == "00Sabo Ross Opens_1.mp4" }.id)
        assertEquals("00Sabo Ross Opens_1.mp4", DriveFolder.pickNext(files, emptySet())!!.name)
        assertEquals("2025 RenFest B Roll 01.mp4", DriveFolder.pickNext(files, setOf("1Ffr5gfy5MK1vKqmRzGIe5phdY4yjNaa9"))!!.name)
        assertNull(DriveFolder.pickNext(files, vids.map { it.id }.toSet()))
        // gdown's public test folder: sub-folders + docs, no videos
        val g = DriveFolder.parse(fx("drive_embedded_gdown.html"))
        assertEquals(16, g.size); assertTrue(g.first().folder); assertTrue(g.none { it.isVideo })
        assertTrue(DriveFolder.looksPrivate(404, "<title>Error 404 (Not Found)!!1</title>"))
        assertFalse(DriveFolder.looksPrivate(200, fx("drive_embedded_videos.html")))
        assertEquals(listOf("clip 2.mp4", "clip 10.mp4"), listOf("clip 10.mp4", "clip 2.mp4").sortedWith(Comparator(DriveFolder::natural)))
    }

    @Test fun driveLargeFileConfirm() {
        val u = DriveFolder.confirmUrl(fx("drive_confirm.html"))!!
        assertTrue(u, u.startsWith("https://drive.usercontent.google.com/download?id=1l_5RK28JRL19wpT22B-DY9We3TVXnnQQ&export=download&confirm=t&uuid="))
        assertNull(DriveFolder.confirmUrl("<html>hello</html>"))
        assertTrue(DriveFolder.quotaHit("Sorry, you can't view or download this file at this time. Too many users have viewed or downloaded this file recently."))
        assertEquals("https://drive.usercontent.google.com/download?id=X1&export=download&confirm=t", DriveFolder.downloadUrl("X1"))
    }

    @Test fun metaAndConfig() {
        val off = PostAi.offline("my_jarvis_app_final_v2.mp4", "Aaj maine phone pe JARVIS banaya. Ye bahut simple hai.", "#coding #shorts")
        assertEquals("My jarvis app", off.title)
        assertTrue(off.captionFull, off.captionFull.contains("#coding") && off.captionFull.contains("Aaj maine phone pe JARVIS banaya."))
        val ai = PostAi.parse("""{"title":"Phone se JARVIS #ai","caption":"Dekho kaise 🤖","hashtags":["#ai","coding","#jarvis"]}""", off)
        assertTrue(ai.ai); assertEquals("Phone se JARVIS", ai.title); assertEquals(listOf("#ai", "#coding", "#jarvis"), ai.hashtags)
        assertFalse(PostAi.parse("not json", off).ai)
        // Gemini path with a fake transport (his key is never in the app; tests use a stub)
        val m = PostAi.meta("a.mp4", "", "#x", PostPlatform.ALL, key = "k") { _, _ -> """{"candidates":[{"content":{"parts":[{"text":"{\"title\":\"T\",\"caption\":\"C\",\"hashtags\":[\"#h\"]}"}]}}]}""" }
        assertEquals("T", m.title); assertTrue(m.ai)
        assertFalse(PostAi.meta("a.mp4", "", "#x", PostPlatform.ALL, key = "").ai)
        val c = AutoPilotConfig("u", "fid", 18 * 60 + 30, listOf(PostPlatform.YT), approve = false, enabled = true)
        assertEquals(c, AutoPilotConfig.from(c.json().toString()))
        assertEquals("6:30 PM", c.timeLabel)
        assertEquals(AutoPilotConfig(), AutoPilotConfig.from("garbage"))
    }

    @Test fun autoPilotNextRun() {
        val tz = TimeZone.getDefault(); TimeZone.setDefault(ist)
        try {
            val c = AutoPilotConfig(minuteOfDay = 18 * 60, enabled = true, folderId = "f")
            val morning = at(30, 9)
            assertEquals(at(30, 17), AutoPilot.nextRun(c, morning, null))                 // prep 1 h before 6 PM
            assertEquals(at(30, 17, 30) + 5_000L, AutoPilot.nextRun(c, at(30, 17, 30), null))   // inside the prep window → now
            assertEquals(at(31, 17), AutoPilot.nextRun(c, at(30, 17, 30), AutoPilot.dayKey(at(30, 17, 30))))   // already ran today
            assertEquals(at(31, 17), AutoPilot.nextRun(c, at(30, 20), null))               // window over → tomorrow
        } finally { TimeZone.setDefault(tz) }
    }

    @Test fun errorsAreHinglish() {
        assertEquals(AutoPilotErr.NET, AutoPilotErr.of(java.net.UnknownHostException("x")))
        assertEquals(AutoPilotErr.NOT_PUBLIC, AutoPilotErr.of(IllegalStateException("ERR:" + AutoPilotErr.NOT_PUBLIC)))
        assertTrue(AutoPilotErr.NOT_PUBLIC.contains("Anyone with the link"))
    }
}
