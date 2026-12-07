package com.nishant.jarvis

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import android.view.ViewGroup
import android.widget.ScrollView
import android.widget.TextView
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.FileOutputStream

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi")
class V121ScreensTest {
    private fun all(v: View): String = if (v is TextView) v.text.toString() + "\n" else if (v is ViewGroup) (0 until v.childCount).joinToString("") { all(v.getChildAt(it)) } else ""
    private fun saveTall(root: View, name: String) {
        fun scroll(v: View): ScrollView? = if (v is ScrollView) v else if (v is ViewGroup) (0 until v.childCount).firstNotNullOfOrNull { scroll(v.getChildAt(it)) } else null
        val content = scroll(root)!!.getChildAt(0)
        content.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        val h = content.measuredHeight.coerceIn(800, 9000)
        content.layout(0, 0, 1080, h)
        val bmp = Bitmap.createBitmap(1080, h, Bitmap.Config.ARGB_8888); val c = Canvas(bmp); c.drawColor(UiKit.BG); content.draw(c)
        val path = File("build/screens/$name"); path.parentFile?.mkdirs(); FileOutputStream(path).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Before fun setUp() {
        val app = RuntimeEnvironment.getApplication(); Prefs.init(app); McuStore.reinit(app); Prefs.persona = Persona.JARVIS
        org.robolectric.Shadows.shadowOf(app).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS, android.Manifest.permission.RECORD_AUDIO)
    }

    @Test fun rolesScreen() {
        McuStore.roles = RoleBook.DEFAULTS + (RoleBook.Cat.GENERAL to Persona.EDITH)
        val a = Robolectric.buildActivity(RolesActivity::class.java).setup().get()
        val t = all(a.window.decorView)
        assertTrue(t.contains("Kaam ka batwara")); assertTrue(t.contains("Ye ISHA ka kaam hai sir")); assertTrue(t.contains("ISHA: General sawaal, Coding"))
        saveTall(a.window.decorView, "v121_kaam_ka_batwara.png")
        McuStore.roles = RoleBook.DEFAULTS
    }

    @Test fun profileScreen() {
        val p = McuStore.profile(); val now = System.currentTimeMillis(); val d = ProfileModel.DAY
        listOf("python loop", "react hooks kya hai", "react useState", "react project", "termux setup", "python list", "cricket score").forEachIndexed { i, s -> p.learn(s, now - i * d / 2, if (i % 2 == 0) 21 else 22) }
        p.learn("instagram kholo", now, 21, "instagram"); p.learn("youtube kholo", now, 20, "youtube"); p.learn("youtube studio", now, 20, "youtube")
        repeat(3) { p.markVideo("Python tricks", now - it * d) }
        McuStore.saveProfile(); McuStore.log(Persona.FRIDAY, "reel ka hook likha"); McuStore.log(Persona.EDITH, "python code banaya", "JARVIS se mila")
        val a = Robolectric.buildActivity(ProfileActivity::class.java).setup().get()
        val t = all(a.window.decorView)
        assertTrue(t.contains("Mere baare mein")); assertTrue(t.contains("3 Python videos")); assertTrue(t.contains("React"))
        assertTrue(t.contains("Youtube ✕")); assertTrue(t.contains("Sab bhool jao")); assertTrue(t.contains("sentient nahi"))
        saveTall(a.window.decorView, "v121_mere_baare_mein.png")
        // delete everything → empty state, and it is persisted
        McuStore.forgetAll(); a.render()
        assertTrue(all(a.window.decorView).contains("Abhi kuch nahi seekha"))
        McuStore.reinit(RuntimeEnvironment.getApplication()); assertTrue(McuStore.profile().isEmpty())
    }

    @Test fun videoReminderScreen() {
        McuStore.nudge = VideoNudge.Settings(true, setOf(2, 3, 4, 5, 6), 19 * 60, 1)
        McuStore.profile().learn("python aur react", System.currentTimeMillis(), 20)
        val a = Robolectric.buildActivity(VideoReminderActivity::class.java).setup().get()
        val t = all(a.window.decorView)
        assertTrue(t.contains("Video reminder")); assertTrue(t.contains("7:00 PM")); assertTrue(t.contains("Aaj ka video ho gaya")); assertTrue(t.contains("Topic ideas"))
        saveTall(a.window.decorView, "v121_video_reminder.png")
        // persisted settings round-trip
        McuStore.reinit(RuntimeEnvironment.getApplication()); assertEquals(setOf(2, 3, 4, 5, 6), McuStore.nudge.days)
        McuStore.markVideoDone("Python"); assertEquals(1, McuStore.nudgeState.done.values.sum())
    }

    @Test fun voiceChatScreen() {
        Prefs.persona = Persona.FRIDAY
        val ctl = Robolectric.buildActivity(VoiceChatActivity::class.java).setup()
        val a = ctl.get()
        a.loop.on(VoiceLoop.Ev.Start); a.loop.on(VoiceLoop.Ev.Heard("FRIDAY, aaj ke video ka hook likho")); a.loop.on(VoiceLoop.Ev.ReplyStarted)
        a.lastYou.text = "🗣️ FRIDAY, aaj ke video ka hook likho"
        a.lastAi.text = "🤖 FRIDAY: Right so, Boss! Hook: \"Phone pe Python? Haan, 60 second mein dikhati hoon!\""
        a.render()
        val t = all(a.window.decorView)
        assertTrue(t.contains("Bol ke baat")); assertTrue(t.contains("ISHA bol rahi hai")); assertTrue(t.contains("barge-in"))
        saveTall(a.window.decorView, "v121_voice_chat.png")
        Prefs.persona = Persona.JARVIS
    }

    @Test fun agentChecklistScreen() {
        val plan = AgentPlanner.plan("Manali trip plan kar bike se 3 din, kal subah 6 baje alarm laga aur mummy ko message draft kar", RoleBook.DEFAULTS) { CommandParser.parse(it) }!!
        val extra = AgentPlanner.plan("FRIDAY reel ka hook likh aur ISHA python code likh", RoleBook.DEFAULTS) { CommandParser.parse(it) }!!
        val steps = (plan + extra).mapIndexed { i, s -> s.copy(index = i) }
        steps[0].status = AgentPlanner.Status.DONE; steps[1].status = AgentPlanner.Status.DONE
        steps[2].status = AgentPlanner.Status.ASK; steps[2].note = "Mummy ko kya likhna hai? (sirf draft)"
        val a = Robolectric.buildActivity(AgentActivity::class.java).setup().get()
        a.render(steps, running = true)
        val t = all(a.window.decorView)
        assertTrue(t.contains("✅")); assertTrue(t.contains("🔒")); assertTrue(t.contains("⏳")); assertTrue(t.contains("sirf draft")); assertTrue(t.contains("ISHA"))
        saveTall(a.window.decorView, "v121_multistep_checklist.png")
    }

    @Test fun hubScreenAndSettingsRow() {
        val a = Robolectric.buildActivity(McuHubActivity::class.java).setup().get()
        val t = all(a.window.decorView)
        assertTrue(t.contains("MCU Team")); assertTrue(t.contains("Sirf apna kaam")); assertTrue(t.contains("Quiet hours"))
        saveTall(a.window.decorView, "v121_mcu_hub.png")
        // v1.55: the AI team lives once in Settings › More settings
        val s = Robolectric.buildActivity(SettingsActivity::class.java, SettingsActivity.page(RuntimeEnvironment.getApplication(), SettingsTree.MORE)).setup().get()
        assertTrue(all(s.window.decorView).contains("AI team"))
    }

    @Test fun ecoTickPostsFridayNudgeAndRespectsQuietHours() {
        val app = RuntimeEnvironment.getApplication()
        Prefs.quietStart = 23; Prefs.quietEnd = 7
        McuStore.nudge = VideoNudge.Settings(true, (1..7).toSet(), 19 * 60, 1)
        McuStore.proactive = Proactive.Config(battery = false, morning = false, tips = false, weekly = false)
        val tz = McuStore.tz
        val c = java.util.Calendar.getInstance(tz).apply { set(2026, 9, 27, 19, 30, 0) }
        McuEco.tick(app, c.timeInMillis)
        val nm = app.getSystemService(android.app.NotificationManager::class.java)
        val posted = org.robolectric.Shadows.shadowOf(nm).allNotifications
        assertEquals(1, posted.size)
        assertEquals("FRIDAY", posted[0].extras.getString(android.app.Notification.EXTRA_TITLE))
        assertTrue(posted[0].extras.getCharSequence(android.app.Notification.EXTRA_TEXT).toString().startsWith("Bhai aaj ka video baaki hai"))
        assertEquals(2, posted[0].actions.size)
        // quiet hours: nothing at 23:30 even though LATE is due
        nm.cancelAll()
        c.set(java.util.Calendar.HOUR_OF_DAY, 23); McuEco.tick(app, c.timeInMillis)
        assertEquals(0, org.robolectric.Shadows.shadowOf(nm).allNotifications.size)
        McuStore.proactive = Proactive.Config()
    }

    @Test fun strictRoutePersistsReallotAndPromptCarriesTeam() {
        McuStore.roles = RoleBook.DEFAULTS
        McuStore.log(Persona.FRIDAY, "reel ka hook likha")
        val extra = McuHooks.promptExtra(Persona.EDITH)
        assertTrue(extra.contains("ISHA jaisi")); assertTrue(extra.contains("FRIDAY (")); assertTrue(extra.contains("reel ka hook likha"))
        McuStore.roles = RoleBook.DEFAULTS + (RoleBook.Cat.CODING to Persona.JARVIS)
        McuStore.reinit(RuntimeEnvironment.getApplication())
        assertEquals(Persona.JARVIS, McuStore.roles[RoleBook.Cat.CODING])
        McuStore.roles = RoleBook.DEFAULTS
    }
}
