package com.nishant.jarvis

import android.app.Activity
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.TextView
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.FileOutputStream

/** v1.55 Settings redesign (his Nov 1 1:58 PM): 4 cards, persona pages from the owner map, More settings, nothing twice, ▶ samples. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi")
class V155SettingsTest {
    private val app get() = RuntimeEnvironment.getApplication()
    private fun all(v: View): List<View> = listOf(v) + if (v is ViewGroup) (0 until v.childCount).flatMap { all(v.getChildAt(it)) } else emptyList()
    private fun texts(a: Activity) = all(a.window.decorView).filterIsInstance<TextView>().filter { it !is EditText }.map { it.text.toString() }
    private fun idle() = Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
    private fun open(page: String) = Robolectric.buildActivity(SettingsActivity::class.java, SettingsActivity.page(app, page)).setup().get().also { idle() }

    @Before fun init() { Prefs.init(app) }

    private fun shot(a: Activity, name: String, h: Int = 2400) {
        idle()
        val v: View = a.window.decorView
        v.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY))
        v.layout(0, 0, 1080, h)
        val b = Bitmap.createBitmap(1080, h, Bitmap.Config.ARGB_8888); b.eraseColor(UiKit.BG); v.draw(Canvas(b))
        val f = File("build/v155/$name.png"); f.parentFile?.mkdirs()
        FileOutputStream(f).use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test fun a0_version() {
        assertTrue(AppVersion.CODE >= 61)   // v1.56 moved on; V156ModesUiTest pins the exact version
        val g = File("build.gradle").readText(); assertTrue(g.contains("versionCode ${AppVersion.CODE}")); assertTrue(g.contains("versionName '${AppVersion.NAME}'"))
    }

    @Test fun a_topIsExactlyFourCards() {
        assertEquals(listOf("ISHA (boss)", "FRIDAY", "JARVIS", "More settings"), SettingsTree.CARDS.map { it.title })   // v1.67 ISHA = boss (phone page), JARVIS = coding page
        assertEquals(SettingsTree.CARDS, SettingsTree.page(SettingsTree.TOP)!!.rows)
        val a = Robolectric.buildActivity(SettingsActivity::class.java).setup().get(); idle()   // every entry point = plain SettingsActivity
        val t = texts(a)
        for (c in listOf("ISHA (boss)", "FRIDAY", "JARVIS", "More settings")) assertTrue(c, t.contains(c))
        val cards = all(a.window.decorView).filter { it.contentDescription in setOf("ISHA (boss)", "FRIDAY", "JARVIS", "More settings") && it.isClickable }
        assertEquals(4, cards.size)
        assertTrue("big touch targets", cards.all { it.minimumHeight >= UiKit.dp(a, 96) })
        cards.first { it.contentDescription == "FRIDAY" }.performClick()
        val next = Shadows.shadowOf(a).nextStartedActivity
        assertEquals(SettingsActivity::class.java.name, next.component!!.className); assertEquals(SettingsTree.FRIDAY, next.getStringExtra(SettingsActivity.EXTRA_PAGE))
        shot(a, "top", 2000)
    }

    @Test fun b_noSettingOrFeatureAppearsTwice() {
        val rows = SettingsTree.ALL_ROWS.filter { it !in SettingsTree.CARDS }
        val dupId = rows.groupBy { it.id }.filter { it.value.size > 1 }.keys
        assertTrue("row ids twice: $dupId", dupId.isEmpty())
        val dupTarget = rows.groupBy { it.kind.name + ":" + it.target }.filter { it.value.size > 1 }.keys
        assertTrue("targets twice: $dupTarget", dupTarget.isEmpty())
        // every old destination id (voice phrases resolve through these) is answered by exactly ONE row
        val cover = HashMap<String, MutableList<String>>()
        for (p in SettingsTree.PAGES) for (r in p.rows) if (r !in SettingsTree.CARDS) for (id in SettingsTree.coversOf(r)) cover.getOrPut(id) { ArrayList() }.add("${p.id}/${r.id}")
        val twice = cover.filter { it.value.size > 1 }
        assertTrue("covered twice: $twice", twice.isEmpty())
        val missing = HomeRegistry.ALL.map { it.id }.filter { it != "settings_full" && it !in FeatureHub.REDIRECT && cover[it] == null }   // settings_full IS the tree
        assertTrue("old ids with no place: $missing", missing.isEmpty())
        // every persona feature exactly once, on its own persona's page
        for (f in FeatureHub.ALL.filter { it.section != FeatureHub.Section.SETTINGS }) {
            val at = SettingsTree.PAGES.filter { p -> p.rows.any { it.target == f.id } }.map { it.id }
            assertEquals(f.id, listOf(f.section.name.lowercase()), at)
        }
        // API keys: one place only
        val keyRows = rows.filter { it.title.contains("key", ignoreCase = true) || it.target == "ai_brain" }
        assertEquals(listOf("ai_brain"), keyRows.map { it.target })
        // inline controls (each a Prefs setting) once
        val inl = rows.filter { it.kind == SettingsTree.Kind.INLINE }.map { it.target }
        assertEquals(inl.size, inl.toSet().size)
    }

    @Test fun c_personaPagesHoldOnlyTheirOwnWork() {
        assertEquals(FeatureHub.Section.FRIDAY, FeatureHub.byId("gallery")!!.section)   // v1.54 owner = FRIDAY
        assertEquals(SettingsTree.FRIDAY, SettingsTree.locate("gallery")!!.first.id)
        assertEquals(SettingsTree.FRIDAY, SettingsTree.locate("auto_edit")!!.first.id)
        assertEquals(SettingsTree.FRIDAY, SettingsTree.locate("post_scheduler")!!.first.id)
        assertEquals(SettingsTree.EDITH, SettingsTree.locate("code_studio")!!.first.id)
        assertEquals(SettingsTree.JARVIS, SettingsTree.locate("remote")!!.first.id)
        assertEquals(SettingsTree.JARVIS, SettingsTree.locate("reminders")!!.first.id)
        assertEquals(SettingsTree.JARVIS, SettingsTree.locate("risk_mode")!!.first.id)
        // nothing on a persona page belongs to another persona (owner map)
        val owned = mapOf(SettingsTree.FRIDAY to listOf("gallery", "scene3d", "auto_edit", "post_scheduler"), SettingsTree.EDITH to listOf("code_studio", "app_builder", "designer"))
        for ((pg, ids) in owned) for (id in ids) assertNotEquals(SettingsTree.JARVIS, SettingsTree.locate(id)!!.first.id)
        for (t in listOf("gallery", "scene3d", "auto_edit")) assertEquals(Persona.FRIDAY, PersonaOwner.ownerOf(t))
        // More settings: what no AI runs
        val more = setOf(SettingsTree.MORE, SettingsTree.VOICE, SettingsTree.CHARACTER, SettingsTree.WAKE, SettingsTree.OVERLAY, SettingsTree.ADVANCED)
        for (id in listOf("voices", "character", "look", "ai_brain", "wake_test", "gestures", "bhasha", "permissions", "hud", "greeting", "about", "self_check", "mcu_hub", "roles"))
            assertTrue(id, SettingsTree.locate(id)!!.first.id in more)
    }

    @Test fun d_plainLabels_noJargonInTitles_everyRowHasAHelper() {
        for (r in SettingsTree.ALL_ROWS) {
            assertFalse("jargon in title: ${r.title}", SettingsTree.JARGON.containsMatchIn(r.title))
            assertTrue("no helper: ${r.id}", r.help.isNotBlank())
        }
        assertTrue(SettingsTree.ALL_ROWS.any { it.tech.isNotBlank() })   // technical words live in the small grey line
    }

    @Test fun e_oldPhrasesAndIdsResolveToTheNewPlace() {
        assertEquals(SettingsTree.VOICE, HomeNav.intent(app, "voices")!!.getStringExtra(SettingsActivity.EXTRA_PAGE))
        assertEquals(SettingsTree.CHARACTER, HomeNav.intent(app, "character")!!.getStringExtra(SettingsActivity.EXTRA_PAGE))
        assertEquals(SettingsTree.TOP, HomeNav.intent(app, "settings_full")!!.getStringExtra(SettingsActivity.EXTRA_PAGE))
        assertEquals(SettingsTree.WAKE, SettingsTree.locate("gestures")!!.first.id)
        assertEquals(SettingsTree.OVERLAY, SettingsTree.locate("hud")!!.first.id)
        for (q in listOf("awaaz", "pixabay key", "whatsapp", "character", "captions", "reminder")) assertTrue(q, SettingsTree.search(q).isNotEmpty())
        // "Saare features" is now the 4-card Settings
        val tc = Robolectric.buildActivity(ToolsActivity::class.java).setup(); idle()
        val nx = Shadows.shadowOf(tc.get()).nextStartedActivity
        assertEquals(SettingsActivity::class.java.name, nx.component!!.className)
        assertTrue(tc.get().isFinishing)
    }

    @Test fun f_everyPageRenders_andNoKeyBoxOutsideAiBrain() {
        for (p in SettingsTree.PAGES) {
            val a = open(p.id)
            val t = texts(a)
            for (r in p.rows) if (r.id != "voice_picker" && r.id != "voice_offline" && r.id != "char_look" && r.id != "char_tone" && r.id != "risk_mode" && r.id != "wake_status")
                assertTrue("${p.id}: ${r.title}", t.any { it.contains(r.title) })
            assertEquals("${p.id} has a key box", 0, all(a.window.decorView).filterIsInstance<EditText>().count { (it.inputType and android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD) != 0 || (it.inputType and android.text.InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD) == android.text.InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD })
            if (p.id in setOf(SettingsTree.JARVIS, SettingsTree.MORE, SettingsTree.FRIDAY)) shot(a, "page_" + p.id, 3000)
        }
    }

    @Test fun g_voiceSample_playsWithoutChanging_chunoSelects() {
        Prefs.naturalVoice = "boss:ava"
        val a = open(SettingsTree.VOICE)
        val rows = all(a.window.decorView).filter { (it.tag as? String)?.startsWith("voice:") == true }
        assertTrue("every voice has a row", rows.size >= VoiceCatalog.ALL.size)
        val swara = rows.first { it.tag == "voice:boss:swara" } as ViewGroup
        all(swara).first { it.tag == "play" }.performClick(); idle()
        assertEquals("▶ never changes the voice", "boss:ava", Prefs.naturalVoice)
        all(swara).first { it.tag == "choose" }.performClick(); idle()
        assertEquals("boss:swara", Prefs.naturalVoice)
        // every catalog voice has its ▶
        val playable = all(a.window.decorView).count { it.tag == "play" }
        assertTrue(playable >= VoiceCatalog.ALL.size)
        shot(a, "voice", 2600)
        Prefs.naturalVoice = "boss:ava"
    }

    @Test fun h_sampleLines_perPersona_andOfflineRule() {
        val j = VoiceSamples.line(Persona.JARVIS, false); val f = VoiceSamples.line(Persona.FRIDAY, false); val e = VoiceSamples.line(Persona.EDITH, false)
        assertTrue(j.contains("JARVIS")); assertTrue(f.contains("FRIDAY")); assertTrue(e.contains("ISHA"))
        assertEquals(3, setOf(j, f, e).size)
        assertTrue(f.contains("hai") && j.contains("karun"))   // Hinglish
        assertFalse(VoiceSamples.line(Persona.FRIDAY, true).contains("hai"))
        assertNotNull(VoiceSamples.blocked(cloud = true, online = false)); assertNull(VoiceSamples.blocked(cloud = false, online = false)); assertNull(VoiceSamples.blocked(true, true))
    }

    @org.junit.Ignore("v2.3 stale: asserts the old JARVIS/FRIDAY personas (one assistant since v2.1); rewrite pending")

    @Test fun i_characterOptions_perPersona() {
        assertEquals(4, CharacterStore.LOOKS.size); assertEquals(listOf("normal", "calm", "masti", "strict"), CharacterStore.TONES.map { it.id })
        assertTrue(CharacterStore.tonePrompt("strict").contains("strict")); assertEquals("", CharacterStore.tonePrompt("normal"))
        assertEquals(true, CharacterStore.lookPrefs("cartoon")!!.characterMode); assertEquals(true, CharacterStore.lookPrefs("orb")!!.assistOrb)
        CharacterStore.setTone(Persona.FRIDAY, "masti"); assertTrue(Prefs.mastiFor(Persona.FRIDAY)); assertEquals("masti", CharacterStore.tone(Persona.FRIDAY))
        CharacterStore.setTone(Persona.FRIDAY, "calm"); assertFalse(Prefs.mastiFor(Persona.FRIDAY)); assertEquals("calm", CharacterStore.tone(Persona.FRIDAY))
        Prefs.persona = Persona.EDITH
        assertTrue(Persona.promptLine().contains("Swabhaav").not())   // EDITH untouched by FRIDAY's choice
        Prefs.persona = Persona.FRIDAY
        assertTrue(Persona.promptLine().contains("Swabhaav").not())   // v2.1: FRIDAY is ISHA now; her own swabhaav line is gone
        // look applies when that AI becomes active
        Prefs.persona = Persona.JARVIS
        CharacterStore.setLook(Persona.EDITH, "orb"); CharacterStore.setLook(Persona.JARVIS, "cartoon")
        assertTrue(Prefs.characterMode)
        Persona.set(Persona.EDITH); assertTrue(Prefs.assistOrb); assertFalse(Prefs.characterMode)
        Persona.set(Persona.JARVIS); assertTrue(Prefs.characterMode)
        val a = open(SettingsTree.CHARACTER)
        val t = texts(a)
        for (o in CharacterStore.LOOKS + CharacterStore.TONES) assertTrue(o.label, t.any { it.contains(o.label) })
        shot(a, "character", 2400)
        CharacterStore.setTone(Persona.FRIDAY, "normal")
    }
}
