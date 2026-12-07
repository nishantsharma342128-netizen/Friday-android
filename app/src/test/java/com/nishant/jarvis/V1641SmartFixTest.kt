package com.nishant.jarvis

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.net.Uri
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import org.robolectric.RuntimeEnvironment
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLooper
import java.io.File
import kotlin.math.sin

/**
 * v1.64.1 — his v1.64 Smart Edit ran Gemini fine (broll 3, 3D 3, code 1, strips 3, emoji 5, person mask 81 frames) and the saved
 * video had NONE of the layers ("| (quick edit)"). Root cause (reproduced here first, on the v1.64 code): V164Smart.Place.emoji
 * threw "Cannot coerce value to an empty range" for any face wider than ~60 % of the frame (his selfie framing), inside
 * V164Smart.apply, and V148Project.finish swallowed it and rendered the plain v1.63 edit.
 *
 * These tests drive the REAL entry points (Video Hub, Edit Studio step-2 card, voice "video edit karo" / "smart edit karo",
 * FRIDAY) into the REAL job → project path the export uses (EditRunner.prepareJob → ProEngine.prepare → V148Project.edl →
 * V164Smart.apply), with a fake director plan in place of Gemini (the box has no Gemini quota; the plan is the real fixture the
 * director prompt produced for his Nov 2 video), and assert the project handed to the renderer carries the smart layers.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class V1641SmartFixTest {
    private val app get() = RuntimeEnvironment.getApplication()
    private fun idle() = ShadowLooper.idleMainLooper()
    private val DUR = 57_000L
    private fun fixture() = javaClass.getResourceAsStream("/v164/director_plan.json")!!.readBytes().toString(Charsets.UTF_8)
    /** his selfie framing: a face box ~70 % of the frame wide (the shape that crashed v1.64) */
    private val wideFace = NBox(0.15f, 0.22f, 0.85f, 0.62f)
    private val words = (0 until 120).map { Word(if (it % 7 == 0) "development" else "word$it", 1000L + it * 450, 1000L + it * 450 + 380) }

    @Before fun setUp() { Prefs.init(app); Assistant.init(app); Actions.bgOverride = false; SmartStats.reset() }

    // ------------------------------------------------------------------ 1. the root cause
    @Test fun rootCause_emojiPlacementNoLongerThrowsForWideFaces() {
        val faces = ArrayList<NBox>()
        for (l in listOf(0.0f, 0.05f, 0.1f, 0.15f, 0.2f, 0.25f, 0.3f, 0.4f)) for (w in listOf(0.3f, 0.5f, 0.6f, 0.7f, 0.8f, 0.9f, 1.0f))
            if (l + w <= 1.0f) for (t in listOf(0.05f, 0.2f, 0.35f)) faces.add(NBox(l, t, l + w, (t + w * 0.6f).coerceAtMost(0.98f)))
        for (f in faces) for (i in 0..5) {
            val (x, y) = V164Smart.Place.emoji(f, i)     // v1.64: IllegalArgumentException for 14 of 26 realistic faces
            assertTrue("emoji off screen $x,$y for $f", x in 0f..1f && y in 0f..1f)
            val faceFillsFrame = f.l <= 0.02f && f.r >= 0.98f && f.t <= 0.12f && f.b >= 0.9f
            if (!faceFillsFrame) assertFalse("emoji on face $f @$x,$y", x > f.l && x < f.r && y > f.t && y < f.b)
        }
    }

    @Test fun rootCause_applyKeepsAllLayersOnHisFraming() {
        val plan = directorPlan()
        for (face in listOf(wideFace, NBox(0.1f, 0.25f, 0.9f, 0.7f), NBox(0.43f, 0.37f, 0.73f, 0.58f))) {
            val e0 = ProBuilder.build(listOf(Span(900, 26_000), Span(27_000, 56_000)), DUR, ProPlan(AiPlan(words = words)), face, ProOptions(scenes = CreatorReel.ID))
            val e = V148Project.smartOf(e0.copy(opt = e0.opt.copy(smartPro = true, smartPlan = V164Smart.toJson(plan))))
            assertNull("apply failed for $face: ${e.smartError}", e.smartError)
            val s = e.smart!!
            assertTrue(s.titles.size >= 3); assertEquals(1, s.codes.size); assertTrue(s.strips.isNotEmpty())
            assertEquals("every planned emoji placed for $face", plan.moms.count { it.kind == V164Smart.EMOJI }, s.emojis.size)
            assertTrue(e.broll.all { it.query.startsWith(V164Smart.PREFIX) } && e.broll.isNotEmpty())
            assertTrue(s.skipped.isEmpty())
        }
    }

    // ------------------------------------------------------------------ 2. every entry point → the project the renderer gets
    @Test fun everyEntryPoint_handsTheRendererTheSmartLayers() {
        val entries = LinkedHashMap<String, ProOptions>()
        // a) Video Hub: the one "🎬 Smart Edit: video chuno" button → AutoEditActivity with the smart style
        val hub = Robolectric.buildActivity(VideoHubActivity::class.java).setup().get()
        val v = File(app.cacheDir, "hub.mp4").apply { writeBytes(ByteArray(2048) { it.toByte() }) }
        val hubIntent = hub.open(listOf(Uri.fromFile(v)))!!
        assertEquals(SmartEntry.STYLE, hubIntent.getStringExtra(AutoEditActivity.EXTRA_STYLE))
        entries["video hub"] = editorOptions(Intent(app, AutoEditActivity::class.java).putExtra(AutoEditActivity.EXTRA_STYLE, hubIntent.getStringExtra(AutoEditActivity.EXTRA_STYLE)))
        // b) Edit Studio step 2: tap the "🎬 Smart Edit (pro)" card
        entries["edit studio card"] = editorOptions(Intent(app, AutoEditActivity::class.java)) { a ->
            AutoEditActivity::class.java.getDeclaredMethod("showStep2").apply { isAccessible = true }.invoke(a)
            val card = find(a.window.decorView) { it is TextView && it.text.toString().contains("Smart Edit (pro)") }!!
            var p: View = card; while (!p.isClickable) p = p.parent as View
            p.performClick(); idle()
        }
        // c) Edit Studio opened with nothing picked: a new edit starts on Smart Edit
        entries["edit studio default"] = editorOptions(Intent(app, AutoEditActivity::class.java))
        // d) voice "meri video edit karo" and "smart edit karo", e) FRIDAY "friday smart edit karo"
        Persona.set(Persona.FRIDAY)
        for ((name, text) in listOf("voice video edit karo" to "meri video edit karo", "voice smart edit karo" to "smart edit karo", "friday" to "friday smart edit karo")) {
            var c = CommandParser.parse(text)
            if (c is Cmd.Persona) c = CommandParser.parse(c.then!!)
            shadowOf(app).clearNextStartedActivities()
            Actions.execute(c, text); idle()
            val started = shadowOf(app).nextStartedActivity ?: error("$name: nothing launched for $c")
            assertEquals(AutoEditActivity::class.java.name, started.component!!.className)
            assertEquals("$name launched without Smart Edit", SmartEntry.STYLE, started.getStringExtra(AutoEditActivity.EXTRA_STYLE))
            entries[name] = editorOptions(Intent(app, AutoEditActivity::class.java).putExtra(AutoEditActivity.EXTRA_STYLE, started.getStringExtra(AutoEditActivity.EXTRA_STYLE)))
        }
        assertEquals(6, entries.size)
        for ((name, o) in entries) {
            assertTrue("$name: smart off", o.smartPro); assertNull("$name: stale plan", o.smartPlan)
            val (j, prep) = runJob(o, wideFace)
            val e = prep.edl
            assertNull("$name: ${e.smartError}", e.smartError)
            assertNotNull("$name: the renderer got NO smart layers (the v1.64 bug)", e.smart); val s = e.smart!!
            assertTrue("$name titles ${s.titles.size}", s.titles.size >= 3)
            assertEquals("$name code", 1, s.codes.size); assertTrue("$name strips", s.strips.isNotEmpty()); assertTrue("$name emoji", s.emojis.size >= 4)
            assertTrue("$name: FRIDAY's keyword cards must be gone", e.cards.isEmpty())
            assertNull("$name guard", SmartGuard.check(j.pro, e))
            val report = EditRunner.planReport(j, prep)
            assertTrue("$name report: $report", report.contains("renderer ko diya: 3D ${s.titles.size}, code 1, strips ${s.strips.size}, emoji ${s.emojis.size}"))
            assertFalse(report.contains("quick edit"))
        }
    }

    // ------------------------------------------------------------------ 3. fail loud, never a silent plain edit
    @Test fun smartAskedButLayersMissing_failsLoud() {
        val (j, prep) = runJob(SmartEntry.options(ProOptions()), wideFace)
        val broken = prep.edl.copy(smart = null, smartError = "layers lagate waqt crash: IllegalArgumentException")
        val why = SmartGuard.check(j.pro, broken)
        assertNotNull(why); assertTrue(why!!.contains("IllegalArgumentException"))
        assertTrue(SmartGuard.planLine(j.pro, broken, "x").contains("❌ FAIL"))
        // an unreadable plan is named too (not swallowed)
        val e0 = prep.edl.copy(smart = null)
        assertEquals("plan JSON padha nahi gaya", V148Project.smartOf(e0.copy(opt = e0.opt.copy(smartPlan = "{not json"))).smartError)
        // Gemini really failed (no plan) → the backup planner, said plainly in the log; not a guard failure
        val noPlan = j.pro.copy(smartPlan = null)
        assertNull(SmartGuard.check(noPlan, prep.edl.copy(smart = null)))
        assertTrue(SmartGuard.planLine(noPlan, prep.edl.copy(smart = null), "Smart Director nahi chala (Gemini quota khatam) — backup planner (v1.63) se edit kiya").contains("backup planner"))
        // a crash inside the director step clears the plan (backup planner) instead of half-applying it
        val j2 = AutoEditJob(j.source, durationMs = DUR, speech = j.speech, face = wideFace, plan = AiPlan(words = words), pro = SmartEntry.options(ProOptions()))
        val p2 = EditRunner.prepareJob(app, j2, Uri.fromFile(File(j.source)), pcm()) { _, _, _, _ -> error("boom") }
        assertNull(p2.edl.smart); assertNull(j2.pro.smartPlan); assertTrue(V164Run.lastNote.contains("backup planner"))
    }

    // ------------------------------------------------------------------ 4. the log counts what was really painted
    @Test fun painterCountsEveryLayerItDraws() {
        val (_, prep) = runJob(SmartEntry.options(ProOptions()), wideFace)
        val e = prep.edl; val s = e.smart!!
        val fonts = ProFonts(android.graphics.Typeface.DEFAULT_BOLD, android.graphics.Typeface.DEFAULT_BOLD, android.graphics.Typeface.DEFAULT_BOLD, android.graphics.Typeface.DEFAULT, android.graphics.Typeface.DEFAULT)
        val vp = V164Painter(e, s, fonts, e.camera()) { null }
        val b = Bitmap.createBitmap(1080, 1920, Bitmap.Config.ARGB_8888); val c = Canvas(b)
        SmartStats.reset()
        var t = 0L; while (t < e.mainMs) { b.eraseColor(0); vp.drawUnder(c, t); vp.drawOver(c, t); t += 100 }
        assertEquals("smart painted: 3D ${s.titles.size}/${s.titles.size}, code 1/1, strips ${s.strips.size}/${s.strips.size}, emoji ${s.emojis.size}/${s.emojis.size}", SmartStats.line(e))
        assertEquals(0, SmartStats.errorCount())
    }

    // ------------------------------------------------------------------ 5. one editor button, his words
    @Test fun oldQuickEditLeftTheUi_oneSmartButton() {
        val hub = Robolectric.buildActivity(VideoHubActivity::class.java).setup().get()
        val hubTexts = texts(hub.window.decorView)
        assertEquals("$hubTexts", 1, hubTexts.count { it.contains("Smart Edit: Video chuno") })
        assertFalse(hubTexts.any { it.contains("Smart Edit (pro)") || it.contains("Creator Reel") || it.contains("Reference jaisa") })
        val a = Robolectric.buildActivity(AutoEditActivity::class.java).setup().get()
        AutoEditActivity::class.java.getDeclaredMethod("showStep2").apply { isAccessible = true }.invoke(a)
        val st = texts(a.window.decorView)
        assertEquals("$st", 1, st.count { it.contains("Smart Edit (pro)") })
        for (old in listOf(CreatorReel.NAME, FocusedTrader.NAME, "Simple", "Reference add karo", "Viral")) assertFalse("$old still on step 2: $st", st.any { it.contains(old) })
        assertTrue(st.any { it.contains(CartoonShort.NAME) })     // faceless channel stays (not a quick edit of his face)
        assertTrue(Actions.smartLine().contains("10 se 25 minute")); assertFalse(Actions.smartLine().contains("30 se 40"))
        assertFalse(SmartEntry.HELP.contains("30–40")); assertTrue(SmartEntry.HELP.contains("10–25 min"))
    }

    @Test fun versionIs1641() {
        assertTrue(AppVersion.CODE >= 79)      // v1.65 = 80
        val g = File("build.gradle").readText(); assertTrue(g.contains("versionCode ${AppVersion.CODE}") && g.contains("versionName '${AppVersion.NAME}'"))
    }

    // ------------------------------------------------------------------ helpers
    private fun directorPlan(): V164Smart.Plan {
        val p0 = V164Smart.parse(fixture(), DUR)!!
        val clip = File(app.cacheDir, "px_test.mp4").apply { writeBytes(ByteArray(1024)) }
        return V164Smart.validate(p0.copy(source = "fake director (test)"), DUR, words.first().s)
            .let { p -> p.copy(moms = p.moms.map { if (it.kind == V164Smart.BROLL) it.copy(clip = clip.absolutePath) else it }) }
    }

    /** speech-like noise on the word spans (16 kHz mono), silence between */
    private fun pcm(): ShortArray {
        val n = (DUR * 16).toInt(); val a = ShortArray(n)
        var seed = 7
        for (w in words) for (k in (w.s * 16).toInt() until minOf(n, (w.e * 16).toInt() + 1200)) { seed = seed * 1103515245 + 12345; a[k] = ((sin(k * 0.07) * 6000) + ((seed shr 16) % 3000)).toInt().toShort() }
        return a
    }

    /** The job as the export runs it: EditRunner.prepareJob with a fake director in place of Gemini. */
    private fun runJob(o: ProOptions, face: NBox): Pair<AutoEditJob, ProEngine.Prepared> {
        val src = File(app.cacheDir, "raw_${System.nanoTime()}.mp4").apply { writeBytes(ByteArray(4096) { (it % 251).toByte() }) }
        val j = AutoEditJob(src.absolutePath, durationMs = DUR, speech = listOf(Span(900, 26_000), Span(27_000, 56_000)), face = face, plan = AiPlan(words = words), pro = o)
        val plan = directorPlan()
        val prep = EditRunner.prepareJob(app, j, Uri.fromFile(src), pcm()) { _, jj, _, _ ->
            // what V164Run.ensure stores after Gemini + B-roll pick + masks
            jj.pro = jj.pro.copy(smartPlan = V164Smart.toJson(plan))
            V164Run.lastNote = "Smart Director (${plan.source}): ${plan.summary()}"
        }
        idle()
        return j to prep
    }

    private fun editorOptions(i: Intent, act: (AutoEditActivity) -> Unit = {}): ProOptions {
        File(app.filesDir, "autoedit").deleteRecursively()
        val a = Robolectric.buildActivity(AutoEditActivity::class.java, i).setup().get()
        act(a); idle()
        return AutoEditActivity::class.java.getDeclaredMethod("opt").apply { isAccessible = true }.invoke(a) as ProOptions
    }

    private fun find(v: View, p: (View) -> Boolean): View? {
        if (p(v)) return v
        if (v is ViewGroup) for (k in 0 until v.childCount) find(v.getChildAt(k), p)?.let { return it }
        return null
    }
    private fun texts(v: View): List<String> {
        val out = ArrayList<String>()
        fun walk(x: View) { if (x is TextView && x.visibility == View.VISIBLE) out.add(x.text.toString()); if (x is ViewGroup) for (k in 0 until x.childCount) walk(x.getChildAt(k)) }
        walk(v); return out
    }
}
