package com.nishant.jarvis

import android.content.Intent
import android.net.Uri
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** v1.33 merge: every old entry / voice alias resolves to exactly one destination; the home has one entry per feature. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class V133HubTest {
    private val app get() = RuntimeEnvironment.getApplication()

    @Test fun everyOldIdBelongsToExactlyOneFeature() {
        for (d in HomeRegistry.ALL) {
            val owners = FeatureHub.ALL.filter { d.id in it.members }
            assertEquals("${d.id} owners: ${owners.map { it.id }}", 1, owners.size)
        }
        // and nothing in a feature that is not an old id
        for (f in FeatureHub.ALL) for (m in f.members) assertNotNull("${f.id}.$m", HomeRegistry.byId(m))
    }

    @Test fun homeIsSmallerAndGroupedByPersona() {
        assertEquals(72, HomeRegistry.ALL.size)   // v1.69: + karen_os, − roles   // v1.62: + idea_lab, ai_edit, code_library, video_hub, tools, yt_connect   // v1.56: + modes;   // v1.41: + ai_brain; v1.39: + connect_apps, bhasha; v1.40: + app_builder
        assertEquals(34, FeatureHub.ALL.size)   // v1.62: + Idea Lab   // v1.56: + Modes;   // v1.41: + AI Brain; v1.40: + App Builder   // v1.39: + Connect apps (Bhasha sits inside "Awaaz, bhasha & greeting")
        assertEquals(FeatureHub.ALL.size, FeatureHub.ALL.map { it.id }.toSet().size)
        assertEquals(FeatureHub.ALL.size, FeatureHub.ALL.map { it.title }.toSet().size)
        for (s in FeatureHub.Section.values()) assertTrue(s.name, FeatureHub.section(s).isNotEmpty())
        // the persona split he asked for
        assertEquals(FeatureHub.Section.FRIDAY, FeatureHub.featureOf("edit_anything")!!.section)
        assertEquals(FeatureHub.Section.FRIDAY, FeatureHub.featureOf("insta_pack")!!.section)
        assertEquals(FeatureHub.Section.EDITH, FeatureHub.featureOf("code_studio")!!.section)
        assertEquals(FeatureHub.Section.EDITH, FeatureHub.featureOf("edith")!!.section)
        assertEquals(FeatureHub.Section.JARVIS, FeatureHub.featureOf("app_lock")!!.section)
        assertEquals(FeatureHub.Section.JARVIS, FeatureHub.featureOf("wallpaper")!!.section)
        assertTrue(FeatureHub.summary().startsWith("71 purane rows → 34 entries"))   // v1.62
    }

    @Test fun duplicatesAreMerged() {
        fun same(vararg ids: String) { val f = ids.map { FeatureHub.featureOf(it)!!.id }.toSet(); assertEquals(ids.joinToString(), 1, f.size) }
        same("auto_edit", "edit_anything", "studio", "videos")          // 4 editors → Video Editor
        same("voices", "greeting"); same("look", "hud", "character"); same("ai_creator", "edith_ai_apps"); same("self_check", "editor_test")
        same("code_studio", "edith"); same("remote", "remote_schedule", "remote_lost"); same("trip", "trips"); same("memory", "profile")
        same("friday_studio", "video_pack", "insta_pack", "calendar", "video_reminder", "comment_reply", "creator_desk")
        same("cricket", "news", "weather", "rates"); same("post_scheduler", "autopilot"); same("settings_full", "permissions"); same("about", "intro")
        same("power", "dashboard", "app_lock", "files", "reminders"); same("wake_test", "gestures")   // v1.55: taali/hilana → Settings › More › Jagana
    }

    @Test fun everyFeatureOpensOneRealScreen() {
        val pm = app.packageManager
        for (f in FeatureHub.ALL) {
            val t = FeatureHub.target(f.id)
            val i = HomeNav.intent(app, t); assertNotNull("no screen for ${f.id} → $t", i)
            assertNotNull("not in manifest: ${f.id} ${i!!.component}", pm.resolveActivity(i, 0))
        }
        assertEquals(VideoHubActivity::class.java.name, HomeNav.intent(app, FeatureHub.target("video_editor"))!!.component!!.className)
    }

    @Test fun everyOldIdStillOpensExactlyOnePlace() {
        val pm = app.packageManager
        for (d in HomeRegistry.ALL) {
            if (d.say != null) continue
            val i = HomeNav.intent(app, d.id); assertNotNull(d.id, i); assertNotNull(d.id, pm.resolveActivity(i!!, 0))
        }
        // superseded screens redirect to the merged one
        assertEquals(FridayStudioActivity::class.java.name, HomeNav.intent(app, "creator_desk")!!.component!!.className)
        assertEquals(AiCreatorActivity::class.java.name, HomeNav.intent(app, "edith_ai_apps")!!.component!!.className)
        // sub-screens still open directly by voice ("app lock khol" → the lock screen, not the hub)
        assertEquals(PowerActivity.S_LOCK, HomeNav.intent(app, "app_lock")!!.getStringExtra(PowerActivity.EXTRA_SCREEN))
        assertEquals(RemoteLostActivity::class.java.name, HomeNav.intent(app, "remote_lost")!!.component!!.className)
    }

    @Test fun everyVoiceKeyResolvesToOneDestination() {
        var n = 0
        for (d in HomeRegistry.ALL) for (k in d.keys) {
            val hit = HomeRegistry.find(HomeText.norm(k)); assertNotNull("$k → nothing", hit)
            assertEquals("\"$k\" (${d.id}) → ${hit!!.id}", FeatureHub.featureOf(d.id)!!.id, FeatureHub.featureOf(hit.id)!!.id)
            if (hit.say == null) assertNotNull(k, HomeNav.intent(app, hit.id))
            n++
        }
        assertTrue("checked $n spoken keys", n > 250)
        // "X kholo" through the home command parser still lands on the same old screen ids
        for ((t, id) in listOf("app lock khol" to "app_lock", "edit anything khol" to "edit_anything", "video reminder kholo" to "video_reminder", "wallpaper screen kholo" to "wallpaper",
                "creator desk kholo" to "creator_desk", "purane trips dikhao" to "trips", "code studio khol" to "code_studio"))
            assertEquals(t, id, (HomeCmds.parse(t) as? HomeCmds.Cmd.Open)?.dest?.id ?: HomeRegistry.find(HomeText.norm(t))?.id)
    }

    @Test fun searchShowsOneRowPerFeaturePlusTheExactSubScreen() {
        val w = FeatureHub.search("wallpaper"); assertEquals(1, w.count { it.member == null }); assertEquals("wallpaper", w.first().feature.id)
        assertEquals("video_editor", FeatureHub.search("editor").first().feature.id)
        assertTrue(FeatureHub.search("awaaz").any { it.feature.id == "voices" })
        val lock = FeatureHub.search("app lock"); assertTrue(lock.any { it.feature.id == "power" && it.member?.id == "app_lock" })
        assertTrue(FeatureHub.search("timeline").any { it.member?.id == "studio" })
        assertTrue(FeatureHub.search("qqqq").isEmpty())
        // every old row is still findable by its old title
        for (d in HomeRegistry.ALL) assertTrue(d.title, FeatureHub.search(d.title.substringBefore(" (").substringBefore(" /")).isNotEmpty())
    }

    @Test fun recentList() {
        var l = emptyList<String>()
        l = FeatureHub.pushRecent(l, "app_lock"); l = FeatureHub.pushRecent(l, "wallpaper"); l = FeatureHub.pushRecent(l, "dashboard"); l = FeatureHub.pushRecent(l, "studio"); l = FeatureHub.pushRecent(l, "pdf_chat")
        assertEquals(listOf("pdf_chat", "video_editor", "power", "wallpaper"), l)
        assertEquals(l, FeatureHub.decodeRecent(FeatureHub.encodeRecent(l) + ",nonsense"))
        HubRecent.add(app, "remote_lost"); assertEquals("remote", HubRecent.get(app).first())
    }

    @Test fun videoHubRoutesByCount() {
        assertEquals(VideoHubCore.Editor.SINGLE, VideoHubCore.route(1).editor)
        assertEquals(VideoHubCore.Editor.MULTI, VideoHubCore.route(1, hasImage = true).editor)
        assertEquals(VideoHubCore.Editor.MULTI, VideoHubCore.route(4).editor)
        assertEquals(10, VideoHubCore.route(14).take); assertTrue(VideoHubCore.route(14).note.contains("pehli 10"))
        assertEquals(VideoHubCore.Editor.NONE, VideoHubCore.route(0).editor)
        val a = Robolectric.buildActivity(VideoHubActivity::class.java).setup().get()
        val one = a.open(listOf(Uri.parse("content://media/external/video/media/11")))!!
        assertEquals(AutoEditActivity::class.java.name, one.component!!.className)
        assertEquals("content://media/external/video/media/11", one.getStringExtra(AutoEditActivity.EXTRA_SOURCE_URI))
        val many = a.open((1..12).map { Uri.parse("content://media/external/video/media/$it") })!!
        assertEquals(MultiEditActivity::class.java.name, many.component!!.className)
        assertEquals(10, many.getStringArrayListExtra(MultiEditActivity.EXTRA_URIS)!!.size)
        assertTrue(many.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0)
        assertNull(a.open(emptyList()))
    }

    @Test fun oldHubsNoLongerRepeatFeatures() {
        val p = Robolectric.buildActivity(PowerActivity::class.java).setup().get(); val pt = V133Shots.all(p.window.decorView).split("\n").map { it.trim() }
        for (w in listOf("3D Scene Studio", "Trip Planner", "Remote JARVIS", "Meri Videos", "36 voices", "Wallpaper", "Multi-step commands", "16 HUD styles")) assertFalse(w, pt.contains(w))
        for (w in listOf("Live dashboard", "Voice app-lock", "Files by voice", "Health reminders")) assertTrue(w, pt.contains(w)); assertFalse(pt.contains("Clap + shake actions"))   // v1.55: in Settings › More › Jagana
        val m = Robolectric.buildActivity(McuHubActivity::class.java).setup().get(); val mt = V133Shots.all(m.window.decorView).split("\n").map { it.trim() }
        for (w in listOf("Bol ke baat (voice chat)", "Multi-step checklist", "AI Creator (ISHA)", "Video reminder")) assertFalse(w, mt.contains(w))
        assertFalse(mt.contains("Kaam ka batwara")); assertTrue(mt.contains("Quiet hours"))   // v1.68: persona roles row removed (Karen does every job)
        val f = Robolectric.buildActivity(FridayStudioActivity::class.java, Intent(app, FridayStudioActivity::class.java).putExtra("offline", true)).setup().get(); val ft = V133Shots.all(f.window.decorView)
        assertFalse(ft.contains("Creator desk (purana)")); assertTrue(ft.contains("Video reminder")); assertTrue(ft.contains("Video Editor"))
    }

    @Test fun supersededPowerScreensRedirect() {
        val c = Robolectric.buildActivity(PowerActivity::class.java, Intent(app, PowerActivity::class.java).putExtra(PowerActivity.EXTRA_SCREEN, PowerActivity.S_WALL)).setup()
        assertTrue(c.get().isFinishing)
        assertEquals(WallpaperActivity::class.java.name, shadowOf(c.get()).nextStartedActivity.component!!.className)
        val d = Robolectric.buildActivity(PowerActivity::class.java, Intent(app, PowerActivity::class.java).putExtra(PowerActivity.EXTRA_SCREEN, PowerActivity.S_CHAIN)).setup()
        assertEquals(AgentActivity::class.java.name, shadowOf(d.get()).nextStartedActivity.component!!.className)
    }

    @Test fun toolsHomeShowsPersonaSectionsSearchAndRecent() {
        // v1.55: "Saare features" = the 4-card Settings; the persona sections are the JARVIS / FRIDAY / EDITH pages (each feature once)
        HubRecent.add(app, "wallpaper")
        val top = Robolectric.buildActivity(SettingsActivity::class.java).setup().get(); val tt = V133Shots.all(top.window.decorView)
        assertTrue(tt.contains("Haal hi mein khola")); assertTrue(tt.contains("Wallpaper"))
        val t = listOf(SettingsTree.JARVIS, SettingsTree.FRIDAY, SettingsTree.EDITH).joinToString("\n") { p ->
            V133Shots.all(Robolectric.buildActivity(SettingsActivity::class.java, SettingsActivity.page(app, p)).setup().get().window.decorView) }
        for (f in FeatureHub.ALL.filter { it.section != FeatureHub.Section.SETTINGS }) assertTrue(f.title, t.contains(f.title))
        // old v1.24 titles that were duplicates are gone
        for (old in listOf("Auto edit (ek video)", "Studio (timeline editor)", "Editor test", "ISHA ke AI apps", "Purane trips", "Scheduled messages", "Creator desk (purana FRIDAY)")) assertFalse(old, t.contains(old))
        assertTrue(SettingsTree.search("app lock").any { it.second.target == "power" })
    }
}
