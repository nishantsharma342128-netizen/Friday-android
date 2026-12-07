package com.nishant.jarvis

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import kotlin.math.abs
import kotlin.math.sin

/** v1.48 FRIDAY Edit Studio project: Studio preview == export EDL, his edits to Auto Edit v2 items survive re-planning and reach the export. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class V148ProjectTest {
    private fun fx(n: String) = (javaClass.classLoader!!.getResourceAsStream("v146f/$n") ?: File("src/test/resources/v146f/$n").inputStream()).readBytes()
    private val ws by lazy { V146FEdit.wordsOf(String(fx("face_words.json"))).map { Word(it.w, (it.s * 1000).toLong(), (it.e * 1000).toLong()) } }
    private val faceN = NBox(0.42f, 0.37f, 0.74f, 0.66f)
    private val total get() = ws.last().e + 1200
    private val speech: List<Span> get() { val sp = ArrayList<Span>(); for (w in ws) { val l = sp.lastOrNull(); if (l != null && w.s - l.e < 300) sp[sp.size - 1] = Span(l.s, w.e) else sp.add(Span(w.s, w.e)) }; return sp }
    private val plan get() = ProPlan(AiPlan(words = ws))
    private val o0 = ProOptions(broll = false)
    // v1.63: these tests pin the v1.48 builder (auto code cards etc.); the v1.63 pass on the same project is V163VoiceUiTest.studioEqualsExportWithV163
    @org.junit.Before fun pinV148() { V163Edit.force = V163Edit.OFF }
    @org.junit.After fun unpin() { V163Edit.force = null }
    private fun build(o: ProOptions) = V148Project.edl(speech, total, plan, faceN, o, null, null, null)
    private fun with(o: ProOptions, f: (StudioEdits) -> StudioEdits) = o.copy(studio = f(StudioEdits.decode(o.studio)).encode())

    @Test fun a_studioAndExportBuildTheSameProject() {
        val e = build(o0)
        assertTrue("Auto Edit v2 stickers in the Studio project", e.stickers.isNotEmpty())
        assertTrue("v2 code / CTA cards in the Studio project", e.layers.any { V148Project.isV2Layer(it) })
        assertTrue("zoom beats", e.punches.isNotEmpty())
        // the export paths and the Studio call the ONE builder (no second recipe left)
        for (f in listOf("EditRunner.kt", "ProEngine.kt", "StudioActivity.kt")) {
            val src = File("src/main/java/com/nishant/jarvis/$f").readText()
            assertTrue("$f uses V148Project.edl", src.contains("V148Project.edl("))
            assertFalse("$f has no private upgrade recipe", src.contains("V146AE.upgrade(Studio.forJob("))
        }
        // StudioSession (the Studio's preview) == the same builder for the same job + audio
        val n = (total * 16).toInt()
        val p16 = ShortArray(n) { i -> val ms = i / 16L; if (ws.any { ms >= it.s && ms < it.e }) (9000 * sin(i * 0.09)).toInt().toShort() else (30 * sin(i * 1.3)).toInt().toShort() }
        val job = AutoEditJob("/tmp/none.mp4", durationMs = total, face = faceN, plan = AiPlan(words = ws), pro = o0)
        val ss = StudioSession(job, p16).build(o0)
        val db = Silence.frameDb(p16, 16000)
        val sp = Silence.speech(db, Silence.Opts(padMs = o0.padMs, minSilenceMs = o0.minSilenceMs), maxOf(total, db.size * 20L))
        val ex = V148Project.edl(sp, total, ProPlan(job.plan!!), faceN, o0, db, CutAudio.of(p16), FacingTrack.decode(null))
        assertEquals(ex.keep, ss.keep); assertEquals(ex.pages, ss.pages); assertEquals(ex.stickers, ss.stickers); assertEquals(ex.layers, ss.layers)
        assertEquals(ex.punches, ss.punches); assertEquals(ex.sfx, ss.sfx); assertEquals(ex.cards, ss.cards); assertEquals(ex.hook, ss.hook)
    }

    @Test fun b_v2EditsSurviveReplanAndReachTheExport() {
        val e = build(o0); val map = e.map
        val st = e.stickers.first(); val sk = Studio.stickerKey(map, st)
        val lay = e.layers.first { V148Project.isV2Layer(it) }; val lk = V148Project.layerKey(map, lay)
        val sfx = e.sfx.first(); val fk = Studio.sfxKey(map, sfx)
        // delete a v2 sticker, move + retext + recolour + grow a v2 code card, drop one sfx
        val o1 = with(o0) { s0 ->
            val s = V148Project.delete(V148Project.delete(s0, map, sk), map, fk)
            V148Project.scale(s.copy(moved = s.moved + (lk to (0.5f to 0.88f)), v148 = s.v148.copy(text = mapOf(lk to "print(\"hi\")"), color = mapOf(lk to ProOptions.YELLOW))), lk, 1.2f)
        }
        val e1 = build(o1)
        assertTrue("sticker gone", e1.stickers.none { Studio.stickerKey(e1.map, it) == sk })
        val l1 = e1.layers.first { V148Project.layerKey(e1.map, it) == lk }
        assertEquals("print(\"hi\")", l1.text); assertEquals(0.5f, l1.x, 1e-4f); assertEquals(0.88f, l1.y, 1e-4f); assertTrue(l1.size > lay.size)
        assertTrue("sfx gone", e1.sfx.none { Studio.sfxKey(e1.map, it) == fk })
        assertEquals("other stickers untouched", e.stickers.size - 1, e1.stickers.size)
        // re-running Auto Edit (same options re-planned → upgrade runs again) keeps every edit: deterministic
        val e1b = build(ProOptionsJson.fromJson(ProOptionsJson.toJson(o1)))
        assertEquals(e1.stickers, e1b.stickers); assertEquals(e1.layers, e1b.layers); assertEquals(e1.sfx, e1b.sfx)
        // zoom on/off per beat
        val z = e.punches.first()
        val (s2, on) = V148Project.toggleZoom(StudioEdits.decode(o0.studio), e, z + 100)
        assertFalse(on); val e2 = build(o0.copy(studio = s2.encode()))
        assertTrue("beat at $z off", e2.punches.none { abs(it - z) < 300 })
        val free = (2000L until e.mainMs - 2000 step 250).first { t -> e.punches.none { abs(it - t) < 1500 } }
        val (s3, on3) = V148Project.toggleZoom(s2, e2, free); assertTrue(on3)
        val e3 = build(o0.copy(studio = s3.encode()))
        assertTrue("new zoom at $free", e3.punches.any { abs(it - free) < 60 })
        val (s4, _) = V148Project.toggleZoom(s3, e3, free); assertTrue("added zoom removed from the list", s4.v148.addZoom.isEmpty())
        // duplicate a v2 sticker and a code card: his own copies, one beat later; delete takes his copy off the list
        val s5 = V148Project.duplicate(V148Project.duplicate(StudioEdits(), e, sk), e, lk)
        val e5 = build(o0.copy(studio = s5.encode()))
        assertEquals(e.stickers.size + 1, e5.stickers.size); assertEquals(1, s5.v148.stickers.size); assertEquals(1, s5.v148.codes.size)
        val copy = e5.stickers.first { it.t > st.t + st.dur && it.icon == st.icon }
        val s6 = V148Project.delete(s5, e5.map, Studio.stickerKey(e5.map, copy))
        assertTrue(s6.v148.stickers.isEmpty()); assertTrue(s6.hidden.isEmpty())
        assertTrue("code copy drawn as a v2 card", e5.layers.any { it.id >= V148Project.UCODE0 && it.text == lay.text })
        // voice level reaches the export's per-clip gains
        val e7 = build(with(o0) { it.copy(v148 = it.v148.copy(voiceDb = 6f)) })
        assertTrue(e7.keepGainDb!!.all { abs(it - 6f) < 0.01f }); assertEquals(e.keep.size, e7.keepGainDb!!.size)
        // nothing on his face / top 15 % after a drag
        val (x, y) = V148Project.stickerSpot(faceN, 0.58f, 0.5f, V146AE.STICKER)
        val b = V146FEdit.Box(x - 0.075f, y - 0.075f * ProPainter.W / ProPainter.H, x + 0.075f, y + 0.075f * ProPainter.W / ProPainter.H)
        assertFalse("dragged sticker pushed off the face ($x,$y)", b.hits(V146AE.safeFace(V146AE.box(faceN))))
        assertTrue(V148Project.stickerSpot(null, 0.5f, 0.02f, 0.15f).second >= V146AE.TOP_MIN)
    }

    @Test fun c_undoRedoAutosaveRoundTrip() {
        val e = build(o0); val map = e.map
        val ed = StudioEdits(hidden = setOf(Studio.stickerKey(map, e.stickers.first())), v148 = V148Edits(text = mapOf("v2l:12" to "x"), color = mapOf("v2l:12" to 1), scale = mapOf("sticker:3" to 1.44f),
            stickers = listOf(UStk("python", 4000, 1600, 0.85f, 0.5f, 0.15f)), codes = listOf(UCode("print(1)", 5000, 2500, 0.5f, 0.865f, 0.05f)), addZoom = listOf(7000), voiceDb = -3f))
        assertEquals(ed, StudioEdits.decode(ed.encode()))
        assertEquals("old projects (no v148 key) decode clean", V148Edits(), StudioEdits.decode(StudioEdits(duck = false).encode()).v148)
        val o1 = o0.copy(studio = ed.encode(), enhance = V148Enhance.AUTO.encode())
        // undo/redo store ProOptions JSON snapshots — the Studio project and the enhance survive them
        val back = ProOptionsJson.fromJson(org.json.JSONObject(ProOptionsJson.toJson(o1).toString()))
        assertEquals(ed, StudioEdits.decode(back.studio)); assertEquals(V148Enhance.AUTO, V148Enhance.Settings.decode(back.enhance))
        // autosave into the export's project file → reopening that project shows the edits (was: last.json only, the project reopened stale)
        val dir = File(System.getProperty("java.io.tmpdir"), "v148proj").apply { deleteRecursively(); mkdirs() }
        val src = File(dir, "x_src.mp4").apply { writeBytes(ByteArray(64)) }
        val j0 = AutoEditJob(src.absolutePath, durationMs = total, face = faceN, plan = AiPlan(words = ws), pro = o0).apply { outputFile = File(dir, "x.mp4").absolutePath }
        val pf = File(dir, "x.json").apply { writeText(org.json.JSONObject().put("base", "x").put("job", j0.toJson()).toString()) }
        val j1 = AutoEditJob("/elsewhere/raw.mp4", durationMs = total, face = faceN, plan = AiPlan(words = ws), pro = o1)
        assertTrue(V148Project.saveProject(pf, j1))
        val r = StudioLoad.resolve(pf, null, null, null) { 0L }
        assertEquals("project", r.route); assertNotNull(r.job)
        assertEquals(o1.studio, r.job!!.pro.studio); assertEquals(o1.enhance, r.job!!.pro.enhance)
        assertEquals("project keeps its own hard-linked clip", src.absolutePath, r.job!!.source)
        assertFalse(V148Project.saveProject(File(dir, "missing.json"), j1))
        assertEquals("✓ Saved", V148Project.savedLine(1000, 5000)); assertEquals("Auto-save on", V148Project.savedLine(0))
    }
}
