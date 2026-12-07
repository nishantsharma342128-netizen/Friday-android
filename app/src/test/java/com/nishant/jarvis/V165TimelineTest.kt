package com.nishant.jarvis

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.net.Uri
import android.view.View
import android.view.ViewGroup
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
import org.robolectric.shadows.ShadowLooper
import java.io.File
import java.io.FileOutputStream

/**
 * v1.65 🎛️ Timeline editor: model ops (split / trim / reorder / undo), exact JSON round trip, the timeline → render mapping
 * (EVERY item type reaches what the renderer gets AND is painted — the v1.64 "planned but never painted" class of bug fails
 * [V165Compile.audit] and stops the export), Smart Edit plan → timeline import, the voice route, and the editor screen (PNGs).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class V165TimelineTest {
    private val app get() = RuntimeEnvironment.getApplication()
    private fun idle() = ShadowLooper.idleMainLooper()
    @Before fun setUp() { Prefs.init(app); Assistant.init(app) }

    private fun three(): TlProject {
        var p = TlProject()
        p = TlOps.addClip(p, "/v/a.mp4", 10_000); p = TlOps.addClip(p, "/v/b.mp4", 6_000); p = TlOps.addClip(p, "/v/c.jpg", 0, photo = true)
        return p
    }

    // ------------------------------------------------------------------ 1. model ops
    @Test fun splitTrimReorderDeleteDuplicateSpeed() {
        var p = three()
        assertEquals(19_000, p.duration)
        p = TlOps.split(p, 4_000)
        assertEquals(4, p.clips.size); assertEquals(4_000, p.clips[0].outMs); assertEquals(4_000, p.clips[1].inMs); assertEquals(19_000, p.duration)
        assertEquals("split too close to an edge does nothing", p, TlOps.split(p, 4_100))
        p = TlOps.trim(p, p.clips[1].id, 5_000, 9_000)
        assertEquals(4_000, p.clips[1].len); assertEquals(17_000, p.duration)
        p = TlOps.trim(p, p.clips[1].id, 8_900, 8_950)
        assertEquals("never below the minimum", V165.MIN_CLIP, p.clips[1].outMs - p.clips[1].inMs)
        val ids = p.clips.map { it.id }
        p = TlOps.move(p, 0, 3)
        assertEquals(listOf(ids[1], ids[2], ids[3], ids[0]), p.clips.map { it.id })
        p = TlOps.speed(p, ids[2], 2f); assertEquals(3_000, p.clips.first { it.id == ids[2] }.len)
        assertEquals(0.5f, TlOps.speed(p, ids[2], 0.1f).clips.first { it.id == ids[2] }.speed)
        p = TlOps.duplicateClip(p, ids[2]); assertEquals(5, p.clips.size); assertEquals(p.clips[1].path, p.clips[2].path); assertNotEquals(p.clips[1].id, p.clips[2].id)
        p = TlOps.deleteClip(p, ids[0]); assertEquals(4, p.clips.size)
        p = TlOps.rotate(TlOps.rotate(p, ids[2]), ids[2]); assertEquals(180, p.clips.first { it.id == ids[2] }.rotate)
        assertEquals("teal", TlOps.filter(p, ids[2], "teal").clips.first { it.id == ids[2] }.filter)
        assertEquals("none", TlOps.filter(p, ids[2], "nope").clips.first { it.id == ids[2] }.filter)
        // the transition into the next clip is dropped on the left half of a split (it is not at a clip boundary any more)
        val q = TlOps.transition(three(), three().clips[0].id, "whip")
        assertEquals("none", TlOps.split(q, 3_000).clips[0].trans); assertEquals("whip", TlOps.split(q, 3_000).clips[1].trans)
    }

    @Test fun itemsMoveTrimStayInsideAndUndoRedo() {
        val h = TlHistory(three())
        h.apply { TlOps.addText(it, "PHONE SE CODE", 2_000) }
        val id = h.now.items.single().id
        h.apply { TlOps.moveItem(it, id, 50_000) }
        assertEquals("clamped inside the project", h.now.duration - h.now.items.single().dur, h.now.items.single().t)
        h.apply { TlOps.trimItem(it, id, 1_000, 1_100) }
        assertEquals(V165.MIN_ITEM, h.now.items.single().dur)
        h.apply { TlOps.position(it, id, 1.4f, -1f) }
        assertEquals(0.94f, h.now.items.single().x); assertEquals(0.05f, h.now.items.single().y)
        assertTrue(h.undo()); assertTrue(h.undo()); assertEquals(h.now.duration - 2500, h.now.items.single().t)
        assertTrue(h.redo()); assertEquals(1_000, h.now.items.single().t)
        h.apply { TlOps.deleteItem(it, id) }; assertTrue(h.now.items.isEmpty()); assertFalse(h.canRedo)
        assertTrue(h.undo()); assertEquals(1, h.now.items.size)
        val before = h.now; h.apply { it }; assertSame("no-op is not an undo step", before, h.now)
    }

    // ------------------------------------------------------------------ 2. serialization
    @Test fun jsonRoundTripIsExact() {
        val p = full()
        val back = TlJson.read(TlJson.write(p))
        assertEquals(p, back)
        assertEquals(TlJson.write(p), TlJson.write(back))
    }

    // ------------------------------------------------------------------ 3. timeline → render: every item type reaches the renderer
    private fun full(): TlProject {
        var p = three()
        p = TlOps.transition(p, p.clips[0].id, "fade"); p = TlOps.transition(p, p.clips[1].id, "whip")
        p = TlOps.kenBurns(p, p.clips[2].id, true); p = TlOps.filter(p, p.clips[1].id, "warm"); p = TlOps.mute(p, p.clips[1].id, true); p = TlOps.volume(p, p.clips[0].id, 1.4f)
        p = TlOps.addText(p, "PHONE SE CODE", 1_000).let { q -> TlOps.item(q, q.items.last().id) { it.copy(font = "anton", animIn = "typewriter", animOut = "slide", color = V165.COLORS[3]) } }
        p = TlOps.addSticker(p, "🔥", 3_000)
        p = TlOps.addItem(p, TlItem(0, TlItem.TITLE, 5_000, 1_600, "B.TECH?", colorName = "orange"))
        p = TlOps.addItem(p, TlItem(0, TlItem.CODE, 7_000, 3_000, "skill.js", code = "let a = 1;\nconsole.log(a);", lang = "javascript", title = "skill.js"))
        p = TlOps.addItem(p, TlItem(0, TlItem.STRIP, 11_000, 2_000, "EK SKILL = JOB", colorName = "teal"))
        p = TlOps.addItem(p, TlItem(0, TlItem.ZOOM, 13_500, 450, "🔍"))
        p = TlOps.addAudio(p, "/a/song.m4a", "song", 60_000, 0)
        p = TlOps.addAudio(p, "/a/voice.m4a", "Meri awaaz", 4_000, 2_000, kind = "voice")
        return p.copy(captions = listOf(CapPage(500, 1800, listOf(CapWord("NAMASTE", 500, 900, true), CapWord("DOSTO", 900, 1800, false)), 0)))
    }

    @Test fun everyItemTypeReachesTheRenderer_andAuditCatchesALostOne() {
        val p = full()
        val segs = V165Compile.segments(p)
        val e = V165Compile.edl(p, CreatorReel.options(ProOptions()), NBox(0.3f, 0.2f, 0.7f, 0.45f))
        assertEquals(emptyList<String>(), V165Compile.audit(p, segs, e, p.audio.map { it.id }.toSet()))
        // what the renderer got, per type
        assertEquals(p.duration, e.outMs); assertEquals(listOf(Span(0, p.duration)), e.keep)
        assertEquals(2, e.layers.size); assertTrue(e.layers.any { it.emoji && it.text == "🔥" }); assertEquals("anton", e.layers.first { !it.emoji }.font)
        assertEquals(1, e.smart!!.titles.size); assertEquals(1, e.smart!!.codes.size); assertEquals(1, e.smart!!.strips.size)
        assertEquals(listOf(13_500L), e.punches); assertEquals(1, e.pages.size)
        assertEquals(listOf("none", "fade", "whip"), segs.map { it.transIn }); assertEquals(listOf("fade", "whip", "none"), segs.map { it.transOut })
        assertEquals(0f, segs[1].volume); assertEquals(1.4f, segs[0].volume); assertTrue(segs[2].kenBurns)
        // the v1.64 class of bug: an item planned but missing from the render is NAMED (and the export stops on it)
        val lost = e.copy(smart = e.smart!!.copy(codes = emptyList()), layers = e.layers.filter { !it.emoji }, punches = emptyList())
        val miss = V165Compile.audit(p, segs, lost, setOf(p.audio.first().id))
        assertEquals(listOf("sticker", "code", "zoom", "audio"), miss.map { it.substringBefore(' ') })
        assertEquals(listOf("clip ${p.clips[0].id}"), V165Compile.audit(p, segs.drop(1), e, p.audio.map { it.id }.toSet()))
        assertEquals(listOf("captions"), V165Compile.audit(p, segs, e.copy(pages = emptyList()), p.audio.map { it.id }.toSet()))
    }

    /** the painter really draws every overlay item at its time (not just "it is in the list") */
    @Test fun everyOverlayItemIsPainted() {
        val p = full()
        val e = V165Compile.edl(p, CreatorReel.options(ProOptions()), NBox(0.3f, 0.2f, 0.7f, 0.45f))
        val pp = ProPainter(e, ProEngine.fonts(app), null, null) { _, _ -> null }
        fun ink(t: Long): Long { val b = Bitmap.createBitmap(270, 480, Bitmap.Config.ARGB_8888); val c = Canvas(b); c.scale(0.25f, 0.25f); pp.draw(c, t)
            val px = IntArray(270 * 480); b.getPixels(px, 0, 270, 0, 0, 270, 480); return px.sumOf { (it ushr 24).toLong() } }
        val blank = ink(14_500)
        for (i in p.items.filter { it.kind != TlItem.ZOOM }) assertTrue("${i.kind} not painted at ${i.t + i.dur / 2}", ink(i.t + i.dur / 2) > blank + 2000)
        assertTrue("caption painted", ink(1_200) > blank + 2000)
    }

    @Test fun transitionKenBurnsFilterAndTextAnimationNumbers() {
        val segs = V165Compile.segments(full())
        val s0 = segs[0]; val s1 = segs[1]
        assertEquals(1f, V165Compile.look(s0, 0).alpha); assertTrue(V165Compile.look(s0, s0.len - 10).alpha < 0.1f)     // fade out
        assertTrue(V165Compile.look(s1, 5).alpha < 0.1f)                                                                  // fade in
        assertTrue(V165Compile.look(s1, s1.len - 10).dx < -0.4f)                                                          // whip out
        assertTrue(V165Compile.look(segs[2], segs[2].len - 1).scale > 1.1f)                                              // Ken-Burns
        assertNull(V165Compile.filterMatrix("none")); assertEquals(20, V165Compile.filterMatrix("bw")!!.size)
        assertEquals(1, V165Anim.at("typewriter", "none", 10, 3000, 13).chars); assertEquals(13, V165Anim.at("typewriter", "none", 2500, 3000, 13).chars)
        assertTrue(V165Anim.at("slide", "slide", 2950, 3000, 5).alpha < 0.3f)
        assertEquals(0, V165Anim.at("pop", "none", 3000, 3000, 5).chars)
        // audio fades
        val a = TlAudio(1, "x", "x", 0, 0, 4000, 0.5f, 1000, 1000)
        assertEquals(0f, V165Audio.gainAt(a, 0)); assertEquals(0.5f, V165Audio.gainAt(a, 2000)); assertEquals(0.25f, V165Audio.gainAt(a, 3500), 0.01f)
        val st = ShortArray(48000 * 2 * 5) { 16000 }
        val mx = V165Audio.mix(listOf(a), 6000) { st }
        assertEquals(setOf(1), mx.mixed); assertEquals(0, mx.pcm!![0].toInt()); assertTrue(mx.pcm!![2 * 96000] > 7000); assertEquals(0, mx.pcm!![2 * 48000 * 5].toInt())
        assertEquals(listOf("y"), V165Audio.mix(listOf(a.copy(label = "y")), 6000) { null }.missed)
    }

    // ------------------------------------------------------------------ 4. Smart Edit result → timeline (and back to the same render)
    @Test fun smartPlanImportsAsEditableItemsAndRendersTheSame() {
        val words = (0 until 60).map { Word("w$it", 1000L + it * 450, 1000L + it * 450 + 380) }
        val face = NBox(0.43f, 0.37f, 0.73f, 0.58f)
        val e0 = ProBuilder.build(listOf(Span(900, 13_000), Span(14_000, 28_500)), 30_000, ProPlan(AiPlan(words = words)), face, ProOptions(scenes = CreatorReel.ID))
        val plan = V164Smart.Plan(V164Smart.Hook("B.TECH = JOB?", "NAHI"), "upbeat", emptyList(), listOf(
            V164Smart.Mom(V164Smart.TITLE, 4000, 5500, text = "BEROZGAR", color = "orange"),
            V164Smart.Mom(V164Smart.CODE, 10_000, 13_000, title = "skill.js", lang = "javascript", code = "const a = 1;\nconsole.log(a);"),
            V164Smart.Mom(V164Smart.STRIP, 15_000, 17_000, text = "EK SKILL = JOB", color = "teal"),
            V164Smart.Mom(V164Smart.EMOJI, 18_000, emoji = "🎯"), V164Smart.Mom(V164Smart.ZOOM, 20_000)), null)
        val e = V164Smart.apply(e0, plan); val s = e.smart!!
        val p = V165Compile.fromEdit("/src/raw.mp4", e)
        assertEquals(e.keep.size, p.clips.size); assertTrue(kotlin.math.abs(e.mainMs - p.duration) <= 5)
        assertEquals(s.titles.map { it.text }, p.items.filter { it.kind == TlItem.TITLE }.map { it.text })
        assertEquals(s.codes.size, p.items.count { it.kind == TlItem.CODE }); assertEquals(s.strips.size, p.items.count { it.kind == TlItem.STRIP })
        assertEquals(s.emojis.map { it.emoji }, p.items.filter { it.kind == TlItem.STICKER }.map { it.text })
        assertEquals(e.pages.size, p.captions.size)
        // he edits it: moves the code window, changes a title, deletes the strip
        val code = p.items.first { it.kind == TlItem.CODE }; val title = p.items.first { it.kind == TlItem.TITLE && it.text == "BEROZGAR" }
        var q = TlOps.moveItem(p, code.id, code.t + 1000); q = TlOps.text(q, title.id, "NAUKRI?"); q = TlOps.deleteItem(q, q.items.first { it.kind == TlItem.STRIP }.id)
        val r = V165Compile.edl(q, e.opt, face)
        assertEquals(emptyList<String>(), V165Compile.audit(q, V165Compile.segments(q), r, emptySet()))
        assertEquals(q.items.first { it.id == code.id }.t, r.smart!!.codes.single().t)
        assertTrue("titles " + r.smart!!.titles.map { it.text }, r.smart!!.titles.any { it.text == "NAUKRI?" })
        assertEquals("strips", q.items.count { it.kind == TlItem.STRIP }, r.smart!!.strips.size)
        // his person mask follows the clip it came from (timeline ms → source ms)
        val m = V165Compile.maskSrc(p, "/src/raw.mp4")
        assertEquals(e.keep[0].s, V165Compile.maskTime(m, 0)); assertEquals(e.keep[1].s, V165Compile.maskTime(m, p.clipStart(1)))
    }

    /** the timeline job through the REAL export prep (ProEngine.prepare): nothing lost, smart + text layers in the project */
    @Test fun timelineJobThroughTheExportPrep() {
        val p = full().let { it.copy(audio = emptyList()) }
        val pf = File(app.filesDir, "tl_test.json").apply { writeText(TlJson.write(p)) }
        val src = File(app.cacheDir, "main_track.mp4").apply { writeBytes(ByteArray(4096)) }
        val j = AutoEditJob(src.absolutePath, durationMs = p.duration, speech = listOf(Span(0, p.duration)), pro = CreatorReel.options(ProOptions()).copy(timeline = pf.absolutePath))
        val pcm = ShortArray((p.duration * 16).toInt()) { ((it % 40) * 400 - 8000).toShort() }
        val prep = EditRunner.prepareJob(app, j, Uri.fromFile(src), pcm); idle()
        assertEquals(emptyList<String>(), prep.timelineMiss)
        assertEquals(2, prep.edl.layers.size); assertNotNull(prep.edl.smart); assertEquals(p.duration, prep.edl.outMs)
        // a project item that would not reach the renderer stops the export (named)
        val bad = p.copy(items = p.items + TlItem(99, "hologram", 1000, 1000, "?"))
        pf.writeText(TlJson.write(bad))
        assertEquals(listOf("hologram 99"), EditRunner.prepareJob(app, j, Uri.fromFile(src), pcm).timelineMiss)
    }

    /** 16:9 export: 1920x1080 stages, and the 9:16 overlay layout scaled uniformly into a centred column (no stretch) */
    @Test fun landscapeExportStagesAndOverlayColumn() {
        val st = ExportStage.ladder(1080, 1080).first()
        assertEquals(1080 to 1920, st.width to st.height)
        val l = st.copy(landscape = true); assertEquals(1920 to 1080, l.width to l.height)
        assertEquals(1920 to 1080, V165Run.outSize(TlProject(aspect = "16:9"))); assertEquals(1080 to 1920, V165Run.outSize(TlProject()))
        var p = three(); p = TlOps.addText(p, "WIDE TEST", 0).let { q -> TlOps.item(q, q.items.last().id) { it.copy(x = 0.5f, y = 0.5f, size = 0.12f, animIn = "none") } }
        val e = V165Compile.edl(p, CreatorReel.options(ProOptions()), null)
        val ov = ProEngine.ProOverlay(ProPainter(e, ProEngine.fonts(app), null, null) { _, _ -> null }, 480, 270)
        val b = ov.getBitmap(1_000_000)
        val px = IntArray(480 * 270); b.getPixels(px, 0, 480, 0, 0, 480, 270)
        fun colInk(x0: Int, x1: Int) = (0 until 270).sumOf { y -> (x0 until x1).sumOf { x -> (px[y * 480 + x] ushr 24).toLong() } }
        val colW = (1080f * 270 / 1920).toInt(); val left = (480 - colW) / 2
        assertTrue("text drawn in the centre column", colInk(left, left + colW) > 5000)
        assertEquals("nothing outside the 9:16 column", 0L, colInk(0, left - 2) + colInk(left + colW + 2, 480))
        assertTrue(AppVersion.CODE >= 80); assertTrue(AppVersion.NAME.startsWith("2."))   // v1.66 moved on (V166DeskBuddyTest checks the exact version)
    }

    // ------------------------------------------------------------------ 5. voice + entry points
    @Test fun voiceOpensTheTimeline_smartEditStillSmart() {
        for (s in listOf("timeline kholo", "editor kholo", "video editor kholo", "timeline editor kholo", "capcut jaisa editor kholo", "friday timeline kholo"))
            assertEquals(s, Cmd.AutoEditRef(VideoParser.TIMELINE_STYLE), CommandParser.parse(s).let { if (it is Cmd.Persona) CommandParser.parse(it.then!!) else it })
        assertEquals(Cmd.AutoEditRef("smart pro"), CommandParser.parse("smart edit karo"))
        assertEquals(Cmd.AutoEdit, CommandParser.parse("meri video edit karo"))
        Persona.set(Persona.FRIDAY)
        org.robolectric.Shadows.shadowOf(app).clearNextStartedActivities()
        Actions.execute(Cmd.AutoEditRef(VideoParser.TIMELINE_STYLE), "timeline kholo"); idle()
        assertEquals(V165EditorActivity::class.java.name, org.robolectric.Shadows.shadowOf(app).nextStartedActivity.component!!.className)
        val hub = Robolectric.buildActivity(VideoHubActivity::class.java).setup().get()
        val card = find(hub.window.decorView) { it is TextView && it.text.toString() == "Timeline editor" }!!
        var v: View = card; while (!v.isClickable) v = v.parent as View
        v.performClick(); idle()
        assertEquals(V165EditorActivity::class.java.name, org.robolectric.Shadows.shadowOf(hub).nextStartedActivity.component!!.className)
    }

    // ------------------------------------------------------------------ 6. the editor screen (PNGs for root)
    @Test fun editorScreenshots() {
        val dir = File(app.filesDir, "shots").apply { mkdirs() }
        val frames = listOf(1, 2, 3).map { k -> File(dir, "f$k.jpg").also { f ->
            val real = File("/home/user/tab/work/v165/frame$k.jpg")
            if (real.exists()) real.copyTo(f, overwrite = true)
            else FileOutputStream(f).use { Bitmap.createBitmap(540, 960, Bitmap.Config.ARGB_8888).apply { eraseColor(0xFF334455.toInt()) }.compress(Bitmap.CompressFormat.JPEG, 80, it) } } }
        var p = TlProject(name = "Mera project")
        for (f in frames) p = TlOps.addClip(p, f.absolutePath, 0, photo = true)
        p = TlOps.transition(p, p.clips[0].id, "slide")
        p = TlOps.addText(p, "B.TECH = JOB?", 300).let { q -> TlOps.item(q, q.items.last().id) { it.copy(y = 0.2f, font = "anton", size = 0.09f) } }
        p = TlOps.addSticker(p, "🔥", 1200)
        p = TlOps.addItem(p, TlItem(0, TlItem.CODE, 3200, 2600, "skill.js", code = "let skill = \"web dev\";\nwhile (days < 1460) {\n  practice(skill);\n}", lang = "javascript", title = "skill.js"))
        p = TlOps.addItem(p, TlItem(0, TlItem.STRIP, 6400, 2000, "EK SKILL = JOB", colorName = "teal"))
        p = TlOps.addAudio(p, frames[0].absolutePath, "lofi beat", 9000, 0)
        V165Run.save(app, p)
        Prefs.v163Shadow = false     // Robolectric decodes the grey+alpha bottom_shadow.png as a white wash (on the phone it is black); the export path is unchanged
        val a = Robolectric.buildActivity(V165EditorActivity::class.java).setup().get()
        idle()
        assertEquals(p, a.project)
        a.track.setPlayhead(600); a.onScrub(600)
        val s1 = shot(a, "JARVIS_v1.65_ui_1_timeline")
        // the overlay painter CLEARs its canvas: drawn straight on the view it punched a hole through the preview (caught here)
        val px = s1.getPixel(360, 560); assertTrue("preview shows the clip under the overlay: " + Integer.toHexString(px), (px and 0xFF) + (px shr 8 and 0xFF) + (px shr 16 and 0xFF) > 60)
        a.onSelect(TlSel(TlSel.CLIP, p.clips[1].id)); a.track.selected = TlSel(TlSel.CLIP, p.clips[1].id); a.onScrub(4000); a.track.setPlayhead(4000)
        shot(a, "JARVIS_v1.65_ui_2_clip_tools")
        val texts = texts(a.window.decorView)
        for (t in listOf("✂️ Split", "🗑 Delete", "⏩ Speed 1.0x", "🔇 Mute", "⟳ Rotate", "🎨 Filter")) assertTrue("$t missing: $texts", texts.any { it == t })
        val tid = p.items.first { it.kind == TlItem.TEXT }.id
        a.onSelect(TlSel(TlSel.ITEM, tid)); a.track.selected = TlSel(TlSel.ITEM, tid); a.onScrub(700); a.track.setPlayhead(700)
        shot(a, "JARVIS_v1.65_ui_3_text_tools")
        assertTrue(texts(a.window.decorView).containsAll(listOf("🔤 Font", "🎨 Colour", "▶ In: pop")))
        // drag the text on the preview: live while moving, ONE undo step on finger-up
        run {
            fun all(v: View): List<View> = listOf(v) + (if (v is ViewGroup) (0 until v.childCount).flatMap { all(v.getChildAt(it)) } else emptyList())
            val ov = all(a.window.decorView).first { it is V165EditorActivity.OverlayView }
            val before = a.project; val h0 = a.hist.canUndo
            fun ev(act: Int, x: Float, y: Float) = android.view.MotionEvent.obtain(0, 0, act, x, y, 0).also { ov.dispatchTouchEvent(it); it.recycle() }
            ev(android.view.MotionEvent.ACTION_DOWN, ov.width * 0.5f, ov.height * 0.2f)
            for (k in 1..12) ev(android.view.MotionEvent.ACTION_MOVE, ov.width * (0.5f - k * 0.02f), ov.height * (0.2f + k * 0.03f))
            assertSame("nothing committed while the finger is down", before, a.project)
            ev(android.view.MotionEvent.ACTION_UP, ov.width * 0.26f, ov.height * 0.56f)
            assertEquals(0.26f, a.project.items.first { it.id == tid }.x, 0.02f); assertEquals(0.56f, a.project.items.first { it.id == tid }.y, 0.02f)
            assertTrue(h0 || a.hist.canUndo); a.hist.undo(); assertEquals(before, a.project)
            a.change { before }
        }
        // an edit + undo from the screen
        a.change { TlOps.deleteItem(it, tid) }; assertTrue(a.project.items.none { it.id == tid })
        val undo = find(a.window.decorView) { it is TextView && it.text == "↶" }!!; undo.performClick(); idle()
        assertTrue(a.project.items.any { it.id == tid })
        assertEquals("autosaved", a.project, V165Run.load(app))
    }

    private fun shot(a: android.app.Activity, name: String, w: Int = 720, h: Int = 1520): Bitmap {
        Thread.sleep(400); idle(); val v = a.window.decorView
        v.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY)); v.layout(0, 0, w, h)
        v.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY)); v.layout(0, 0, w, h)
        val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888); val c = Canvas(b); c.drawColor(UiKit.BG); v.draw(c)
        val out = File("/home/user/tab/files").takeIf { it.isDirectory }?.let { File(it, "$name.png") } ?: File("build/$name.png")
        FileOutputStream(out).use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
        return b
    }
    private fun find(v: View, p: (View) -> Boolean): View? { if (p(v)) return v; if (v is ViewGroup) for (k in 0 until v.childCount) find(v.getChildAt(k), p)?.let { return it }; return null }
    private fun texts(v: View): List<String> { val out = ArrayList<String>(); fun w(x: View) { if (x is TextView && x.visibility == View.VISIBLE) out.add(x.text.toString()); if (x is ViewGroup) for (k in 0 until x.childCount) w(x.getChildAt(k)) }; w(v); return out }
}
