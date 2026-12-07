package com.nishant.jarvis

import android.content.Intent
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** v1.33 renders (720 px wide like his M06) → /home/user/tab/files/jarvis_v1.33_screens/ */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w360dp-h800dp-xhdpi")
class V133ScreensTest {
    private val app get() = RuntimeEnvironment.getApplication()
    private fun waitFor(ms: Long = 8000, c: () -> Boolean) { val end = System.currentTimeMillis() + ms; while (System.currentTimeMillis() < end) { V133Shots.idle(); if (c()) return; Thread.sleep(40) }; V133Shots.idle() }

    @Test fun homeAfter() {
        // v1.55: "Saare features" opens the 4-card Settings; the short list is now 4 cards (+ recents)
        Prefs.onboarded = true
        HubRecent.add(app, "pdf_chat"); HubRecent.add(app, "wallpaper"); HubRecent.add(app, "edit_anything")
        val c = Robolectric.buildActivity(SettingsActivity::class.java).setup(); val a = c.get()
        V133Shots.window(a, "after_home_features")
        val h = V133Shots.tall(a, "after_home_features_tall")
        assertTrue("4-card Settings is short: $h", h < 3000)
        c.pause().stop().destroy()
        val l = Robolectric.buildActivity(ToolsActivity::class.java, Intent(app, ToolsActivity::class.java).putExtra(ToolsActivity.EXTRA_SECTION, "look")).setup().get()
        val lt = V133Shots.all(l.window.decorView)
        assertTrue(lt.contains("Dark")); assertTrue("HUD is its own row in More settings now", !lt.contains("HUD style")); V133Shots.window(l, "after_look_page")
        val lv = Robolectric.buildActivity(ToolsActivity::class.java, Intent(app, ToolsActivity::class.java).putExtra(ToolsActivity.EXTRA_SECTION, "live")).setup().get()
        assertTrue(V133Shots.all(lv.window.decorView).contains("Cricket")); V133Shots.window(lv, "after_live_page")
    }

    @Test fun mergedScreens() {
        val v = Robolectric.buildActivity(VideoHubActivity::class.java).setup().get()
        val vt = V133Shots.all(v.window.decorView); assertTrue(vt.contains("Video chuno")); assertTrue(vt.contains("Cartoon Short")); assertTrue(vt.contains("Meri Videos")); assertTrue(vt.contains("Timeline"))
        V133Shots.window(v, "after_video_editor")
        V133Shots.tall(Robolectric.buildActivity(PowerActivity::class.java).setup().get(), "after_powerpack_hub")
        V133Shots.tall(Robolectric.buildActivity(McuHubActivity::class.java).setup().get(), "after_mcu_hub")
        V133Shots.tall(Robolectric.buildActivity(FridayStudioActivity::class.java, Intent(app, FridayStudioActivity::class.java).putExtra("offline", true)).setup().get(), "after_friday_studio")
        val w = Robolectric.buildActivity(WakeTestActivity::class.java).setup().get()
        assertTrue(V133Shots.all(w.window.decorView).contains("“JARVIS” bolke jagao")); V133Shots.window(w, "after_wake_word_with_switch")
        val cs = Robolectric.buildActivity(CodeStudioActivity::class.java).setup().get()
        assertTrue(V133Shots.all(cs.window.decorView).contains("Purane JARVIS projects")); V133Shots.tall(cs, "after_code_studio_home")
        val m = Robolectric.buildActivity(MemoryActivity::class.java).setup().get(); assertTrue(V133Shots.all(m.window.decorView).contains("seekha")); V133Shots.window(m, "after_memory_profile_link")
    }

    @Test fun codeStudioInputAndAutoFix() {
        val p0 = CodeRunner.post
        try {
            val p = CodeTemplates.newProject("python", "Quiz game", 1L).let { it.copy(files = mapOf(it.mainFile to "name = input('Naam? ')\nscore = int(input('Score? '))\nprint('Hi', name, 'score', score)\n")) }
            CodeStore.save(app, p)
            // 1) nothing typed in Input → the runner answers EOFError (what Judge0 CE really returns) → Hinglish hint, no blind auto-fix
            CodeRunner.post = { _, _ -> """{"stdout":"TmFhbT8g","stderr":"VHJhY2ViYWNrIChtb3N0IHJlY2VudCBjYWxsIGxhc3QpOgogIEZpbGUgInNjcmlwdC5weSIsIGxpbmUgMSwgaW4gPG1vZHVsZT4KRU9GRXJyb3I6IEVPRiB3aGVuIHJlYWRpbmcgYSBsaW5lCg==","compile_output":null,"message":null,"status":{"id":11,"description":"Runtime Error (NZEC)"}}""" }
            val a = Robolectric.buildActivity(CodeStudioActivity::class.java, Intent(app, CodeStudioActivity::class.java).putExtra(CodeStudioActivity.EXTRA_ID, p.id)).setup().get()
            fun find(v: android.view.View): android.widget.EditText? = if (v is android.widget.EditText && v.contentDescription == "Program input") v else if (v is android.view.ViewGroup) (0 until v.childCount).firstNotNullOfOrNull { find(v.getChildAt(it)) } else null
            val box = find(a.window.decorView); assertTrue("input box shown", box != null); assertTrue(box!!.hint.toString(), box.hint.toString().contains("2 baar poochega"))
            a.run(); waitFor { V133Shots.all(a.window.decorView).contains("Input box") }
            val t1 = V133Shots.all(a.window.decorView); assertTrue(t1, t1.contains("Input box")); assertTrue(!t1.contains("Auto-fix: JARVIS"))
            V133Shots.window(a, "after_code_input_eof")
            // 2) a real bug (NameError) → the ⚡ Auto-fix chip
            CodeRunner.post = { _, _ -> """{"stdout":null,"stderr":"VHJhY2ViYWNrIChtb3N0IHJlY2VudCBjYWxsIGxhc3QpOgogIEZpbGUgIi9ib3gvc2NyaXB0LnB5IiwgbGluZSAzLCBpbiA8bW9kdWxlPgogICAgcHJpbnQodG90YWwpCk5hbWVFcnJvcjogbmFtZSAndG90YWwnIGlzIG5vdCBkZWZpbmVkCg==","compile_output":null,"message":null,"status":{"id":11,"description":"Runtime Error (NZEC)"}}""" }
            a.run(); waitFor { V133Shots.all(a.window.decorView).contains("Auto-fix") }
            assertTrue(V133Shots.all(a.window.decorView).contains("Auto-fix: JARVIS theek kare"))
            V133Shots.window(a, "after_code_autofix_chip")
        } finally { CodeRunner.post = p0 }
    }

    @Test fun creatorPacks() {
        val vp = Robolectric.buildActivity(VideoPackActivity::class.java, Intent(app, VideoPackActivity::class.java).putExtra("topic", "Python list comprehension")).setup().get()
        val vt = V133Shots.all(vp.window.decorView); assertTrue(vt.contains("/100")); assertTrue(vt.contains("BEST")); assertTrue(vt.contains("3 dikhenge"))
        V133Shots.tall(vp, "after_youtube_pack_scores")
        val ip = Robolectric.buildActivity(InstaPackActivity::class.java, Intent(app, InstaPackActivity::class.java).putExtra("topic", "Python list comprehension")).setup().get()
        val it = V133Shots.all(ip.window.decorView); assertTrue(it.contains("best 5")); assertTrue(it.contains("Caption hook"))
        V133Shots.tall(ip, "after_insta_pack_best5")
    }

    @Test fun voiceChatSlowNet() {
        Prefs.persona = Persona.JARVIS
        val a = Robolectric.buildActivity(VoiceChatActivity::class.java).setup().get()
        a.loop.on(VoiceLoop.Ev.Start); a.loop.on(VoiceLoop.Ev.Heard("kal Delhi ka mausam kaisa rahega", 1_000))
        a.lastYou.text = "🗣️ kal Delhi ka mausam kaisa rahega"
        val acts = a.loop.on(VoiceLoop.Ev.Tick(13_500)); assertTrue(acts.contains(VoiceLoop.Act.SHOW_SLOW))
        val f = VoiceChatActivity::class.java.getDeclaredField("note"); f.isAccessible = true; f.set(a, "📶 Net slow hai… jawab aa raha hai (tap = rok ke phir bolo)")
        a.render(); assertTrue(V133Shots.all(a.window.decorView).contains("Net slow"))
        V133Shots.window(a, "after_voice_chat_slow_net")
    }
}
