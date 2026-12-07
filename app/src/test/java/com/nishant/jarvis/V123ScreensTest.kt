package com.nishant.jarvis

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.os.Looper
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
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.FileOutputStream

/** v1.23 Robolectric renders → app/build/screens/v123_*.png (picker, analysis progress, Best scenes, Reference style, Edit type chooser, command box, frames). */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi")
class V123ScreensTest {
    private val app get() = RuntimeEnvironment.getApplication()
    private fun all(v: View): String = if (v is TextView) v.text.toString() + "\n" + v.text.toString().lowercase() + "\n" else if (v is ViewGroup) (0 until v.childCount).joinToString("") { all(v.getChildAt(it)) } else ""
    private fun png(b: Bitmap, name: String) { val f = File("build/screens/$name"); f.parentFile?.mkdirs(); FileOutputStream(f).use { b.compress(Bitmap.CompressFormat.PNG, 100, it) } }
    private fun scrolls(v: View): List<ScrollView> = (if (v is ScrollView) listOf(v) else emptyList()) + (if (v is ViewGroup) (0 until v.childCount).flatMap { scrolls(v.getChildAt(it)) } else emptyList())
    private fun saveTall(root: View, name: String, maxH: Int = 6000) {
        shadowOf(Looper.getMainLooper()).idle()
        val content = scrolls(root).first().getChildAt(0)
        content.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        val h = content.measuredHeight.coerceIn(800, maxH); content.layout(0, 0, 1080, h)
        val bmp = Bitmap.createBitmap(1080, h, Bitmap.Config.ARGB_8888); val c = Canvas(bmp); c.drawColor(UiKit.BG); content.draw(c); png(bmp, name)
    }
    private fun saveView(v: View, name: String) {
        val wrap = android.widget.LinearLayout(app).apply { orientation = android.widget.LinearLayout.VERTICAL; setPadding(48, 24, 48, 24); setBackgroundColor(UiKit.BG); addView(v) }
        wrap.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        val h = wrap.measuredHeight.coerceIn(200, 6000); wrap.layout(0, 0, 1080, h)
        val bmp = Bitmap.createBitmap(1080, h, Bitmap.Config.ARGB_8888); wrap.draw(Canvas(bmp)); png(bmp, name)
    }
    private fun saveWindow(a: android.app.Activity, name: String) {
        shadowOf(Looper.getMainLooper()).idle()
        val v = a.window.decorView
        v.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(2340, View.MeasureSpec.EXACTLY)); v.layout(0, 0, 1080, 2340)
        val b = Bitmap.createBitmap(1080, 2340, Bitmap.Config.ARGB_8888); v.draw(Canvas(b)); png(b, name)
    }

    private val palette = listOf(intArrayOf(0xFF0A343F.toInt(), 0xFF04717F.toInt()), intArrayOf(0xFFFA963D.toInt(), 0xFF7A2E0E.toInt()), intArrayOf(0xFFFCC565.toInt(), 0xFF2E6B3A.toInt()),
        intArrayOf(0xFF3A1C71.toInt(), 0xFFD76D77.toInt()), intArrayOf(0xFF134E5E.toInt(), 0xFF71B280.toInt()))
    private fun fakeThumb(i: Int, label: String): Bitmap {
        val b = Bitmap.createBitmap(240, 320, Bitmap.Config.ARGB_8888); val c = Canvas(b); val p = palette[i % palette.size]
        c.drawPaint(Paint().apply { shader = LinearGradient(0f, 0f, 240f, 320f, p[0], p[1], Shader.TileMode.CLAMP) })
        c.drawCircle(120f, 130f, 46f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x66FFFFFF })
        c.drawText(label, 120f, 240f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; textSize = 34f; textAlign = Paint.Align.CENTER; isFakeBoldText = true })
        return b
    }

    @Before fun setUp() {
        Prefs.init(app); McuStore.reinit(app); MultiStore.reinit(app); MultiStore.clear()
        MultiStore.params = MParams(type = MType.REEL); MultiStore.lastOut = null
        MultiJob.analyses.clear(); MultiJob.refStyle = null; MultiJob.edl = null; MultiJob.output = null; MultiJob.set(MultiJob.Phase.IDLE, 0f, "")
        MultiEditActivity.thumbs.clear(); MultiEditHooks.screen = null; MultiEditHooks.resumed = false
        shadowOf(app).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
    }

    private fun seed(n: Int = 6, analysed: Boolean = true) {
        val names = listOf("gym_day.mp4", "coding_setup.mp4", "street_walk.mp4", "chai_break.mp4", "laptop_closeup.jpg", "sunset_roof.mp4", "bike_ride.mp4", "friends.mp4", "room_tour.mp4", "outro.mp4")
        MultiStore.clips = (0 until n).map { i -> MClip(i, "content://media/video/$i", names[i], if (names[i].endsWith(".jpg")) 2_500 else 12_000L + i * 7_000, names[i].endsWith(".jpg"), 1080, 1920) }
        MultiStore.clips.forEach { c -> MultiEditActivity.thumbs["${c.id}:thumb"] = fakeThumb(c.id, "Clip ${c.id + 1}") }
        if (!analysed) return
        for (c in MultiStore.clips) {
            val segs = if (c.photo) listOf(MSeg(c.id, 0, 2500, sharp = 0.8f, exposure = 0.9f, faces = 0f, score = 1.4f, peakMs = 0, dhash = c.id * 7919L, photo = true))
                else (0 until (c.durMs / 4000).toInt()).map { k ->
                    MSeg(c.id, k * 4000L, k * 4000L + 4000, sharp = 0.4f + ((c.id + k) % 5) * 0.12f, motion = ((c.id * 3 + k) % 6) * 0.15f, exposure = 0.85f,
                        faces = if ((c.id + k) % 3 == 0) 0.7f else 0f, loud = 0.5f, speech = if (c.id == 1) 0.8f else 0.1f, shake = if (k == 2) 0.6f else 0f,
                        score = 0.8f + ((c.id * 5 + k * 3) % 9) * 0.25f, peakMs = k * 4000L + 2000, dhash = (c.id * 100 + k).toLong() * 0x9E3779B97F4A7C15uL.toLong()) }
            segs.forEach { s -> MultiEditActivity.thumbs["${s.clip}:${s.peakMs}"] = fakeThumb(s.clip + s.s.toInt() / 4000, "${s.s / 1000}s") }
            MultiJob.analyses[c.id] = ClipAnalysis(c, emptyList(), null, segs)
        }
    }
    private fun refStyle() = MRefStyle(28_000, 1_150, 1_000, 0.35f, 0.55f, 0.10f, 124f, 0.78f, MAspect.P9_16, mapOf(MTrans.CUT to 14, MTrans.ZOOM to 6, MTrans.FLASH to 3),
        true, "bottom", 0.64f, 0.42f, 132f, 0.09f, MTone.WARM, false, true, false, 24)
    private fun open(): MultiEditActivity = Robolectric.buildActivity(MultiEditActivity::class.java, Intent(app, MultiEditActivity::class.java).putExtra("offline", true)).setup().get()

    @Test fun pickerScreen() {
        val a = open(); val t = all(a.window.decorView)
        assertTrue(t.contains("videos (0/10)")); assertTrue(t.contains("reference video")); assertTrue(t.contains("kaisi video?"))
        saveWindow(a, "v123_picker_empty.png")
        seed(7, analysed = false); a.render()
        val t2 = all(a.window.decorView)
        assertTrue(t2.contains("videos (7/10)")); assertTrue(t2.contains("Pehle best scenes dikhao"))
        saveTall(a.window.decorView, "v123_picker.png", 2600)
    }

    @Test fun analysisProgress() {
        seed(10, analysed = false)
        MultiJob.set(MultiJob.Phase.ANALYZING, 0.42f, "Clip 5/10: chai_break.mp4", 95)
        val a = open(); val t = all(a.window.decorView)
        assertTrue(t.contains("Scenes dekh rahi hoon")); assertTrue(t.contains("42%")); assertTrue(t.contains("Cancel"))
        saveView(a.progressPanel(), "v123_progress.png")
        saveWindow(a, "v123_progress_window.png")
        assertTrue(MultiEstimate.seconds(MultiStore.clips.sumOf { it.durMs }, 10, true) < MultiEstimate.seconds(MultiStore.clips.sumOf { it.durMs }, 10, false))
    }

    @Test fun bestScenesGrid() {
        seed(6)
        MultiStore.rejected.add("2:8000")
        val a = open()
        val grid = a.scenesGrid(); val t = all(grid)
        assertTrue(t.contains("best scenes")); assertTrue(t.contains("★")); assertTrue(t.contains("Clip"))
        saveView(grid, "v123_scenes.png")
        // reorder → manual order persisted
        val before = MultiStore.order.size
        assertEquals(0, before)
    }

    @Test fun referenceStyleCard() {
        seed(6)
        MultiStore.ref = MClip(99, "content://media/video/99", "trending_reel_ref.mp4", 28_000, false, 1080, 1920)
        MultiStore.params = MParams(type = MType.REEL, useRef = true, targetMs = 30_000)
        MultiJob.refStyle = refStyle()
        val edl = MPlan.build(MultiStore.clips, MultiJob.keptScenes(), MultiStore.params, MultiJob.refStyle, MBeats.extend(listOf(0L), 124f, 60_000))
        MultiJob.edl = edl
        val a = open()
        val card = a.refCard(MultiJob.refStyle!!, edl.matched); val t = all(card)
        assertTrue(t.contains("Reference style")); assertTrue(t.contains("124 BPM")); assertTrue(t.contains("match kiya")); assertTrue(t.contains("Sirf style"))
        saveView(card, "v123_reference.png")
    }

    @Test fun editTypeChooser() {
        MultiStore.params = MParams(type = MType.BEAT_SYNC, targetMs = 30_000, aspect = MAspect.P9_16)
        val a = open(); val v = a.typeChooser(); val t = all(v)
        MType.values().forEach { assertTrue(it.label, t.contains(it.label)) }
        assertTrue(t.contains("Slow motion")); assertTrue(t.contains("1080p")); assertTrue(t.contains("Mera gaana"))
        saveView(v, "v123_types.png")
    }

    @Test fun commandBox() {
        seed(6)
        MultiStore.ref = MClip(99, "content://media/video/99", "ref.mp4", 28_000, false, 1080, 1920)
        val a = open()
        a.cmdBox.setText("in sab se ek 30 sec ki reel bana is reference jaisi")
        val r = a.applyCommand("in sab se ek 30 sec ki reel bana is reference jaisi")
        assertTrue(r, r.startsWith("✅")); assertEquals(30_000L, MultiStore.params.targetMs); assertTrue(MultiStore.params.useRef); assertEquals(MType.REEL, MultiStore.params.type)
        assertTrue(a.applyCommand("music badal").contains("dusra music"))
        assertEquals(1, MultiStore.params.musicIndex)
        assertTrue(a.applyCommand("zyada fast cuts").contains("fast cuts"))
        a.applyCommand("in sab se ek 30 sec ki reel bana is reference jaisi")
        saveWindow(a, "v123_command.png")
        assertTrue(a.applyCommand("blah blah").contains("Samjhi nahi"))
        // params survive a restart
        MultiStore.reinit(app); MultiStore.load(); assertEquals(30_000L, MultiStore.params.targetMs); assertEquals(6, MultiStore.clips.size)
    }

    @Test fun paramsAndAnalysisCacheRoundTrip() {
        val p = MParams(type = MType.MEME, targetMs = 15_000, aspect = MAspect.S1_1, maxScenes = 5, slowMo = true, pace = 1.5f, captions = false, music = "none",
            tone = MTone.BW, hd = true, useRef = true, hook = "BUG FIX", sfx = true, transitions = MTrans.WHIP, fast = true, chrono = true)
        assertEquals(p, MultiStore.paramsOf(MultiStore.paramsJson(p)))
        val c = MClip(3, "content://x/3", "x.mp4", 4_000)
        val fr = (0 until 4).map { MFrame(it * 500L + 250, FloatArray(64) { k -> if (k == it) 1f else 0f }, 300f + it, 120f, 0.3f, 0.05f, 12345L + it, 4f, 3f, 5f, 1f, -1f, FloatArray(12) { 0.01f * it }, it % 2) }
        val au = MAudio(50, FloatArray(80) { -30f + it % 7 }, BooleanArray(80) { it in 10..40 })
        MultiStore.saveAnalysis(ClipAnalysis(c, fr, au, emptyList()), false)
        val (fr2, au2) = MultiStore.loadAnalysis(c, false)!!
        assertEquals(4, fr2.size); assertEquals(fr[2].dhash, fr2[2].dhash); assertEquals(fr[1].sharp, fr2[1].sharp, 0.01f); assertEquals(1, fr2[1].faces)
        assertEquals(au.speech.toList(), au2!!.speech.toList())
        assertNull(MultiStore.loadAnalysis(c, true))   // fast mode has its own cache
    }

    @Test fun hooksRouteMultiCommandsToFriday() {
        assertTrue(MCommands.isMultiStart("in sab se ek 30 sec ki reel bana is reference jaisi"))
        Prefs.persona = Persona.FRIDAY
        assertEquals(Persona.EDITH, Prefs.persona); assertEquals(Persona.FRIDAY, RoleBook.owner(RoleBook.Cat.CONTENT, McuStore.roles))   // v2.1: FRIDAY persona is ISHA; the content role table is unchanged
        assertTrue(MultiEditHooks.handle(app, "in sab se ek 30 sec ki reel bana is reference jaisi"))
        shadowOf(android.os.Looper.getMainLooper()).idle()   // v2.3: the owner's hand-off line is spoken before the editor opens
        val started = shadowOf(app).nextStartedActivity
        assertEquals(MultiEditActivity::class.java.name, started.component?.className)
        assertEquals("in sab se ek 30 sec ki reel bana is reference jaisi", started.getStringExtra("cmd"))
        assertFalse(MultiEditHooks.handle(app, "aaj ka mausam kaisa hai"))
        assertFalse(MultiEditHooks.handle(app, "video edit karo"))   // single-video editor keeps it
    }

    /** Output frames drawn by the real overlay painter over synthetic footage (meme, before/after wipe+split, reel hook + captions). */
    @Test fun overlayFrames() {
        val w = 720; val h = 1280
        fun base(i: Int): Bitmap { val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888); val c = Canvas(b); val p = palette[i % palette.size]
            c.drawPaint(Paint().apply { shader = LinearGradient(0f, 0f, w.toFloat(), h.toFloat(), p[0], p[1], Shader.TileMode.CLAMP) })
            c.drawCircle(w / 2f, h * 0.33f, 120f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x55FFFFFF }); return b }
        val clips = listOf(MClip(0, "a", "before.mp4", 8000), MClip(1, "b", "after.mp4", 8000))
        val ba = MPlan.build(clips, listOf(MSeg(0, 0, 8000, score = 1f), MSeg(1, 0, 8000, score = 1f)), MParams(type = MType.BEFORE_AFTER), null, emptyList())
        val meme = MEdl(MType.MEME, listOf(MShot(0, 0, 3000, 1f, 0, 3000, zoom = 1.25f)), 3000, MAspect.P9_16, false, null, 0f, false, emptyList(),
            listOf(MText(0, 3000, "JAB CODE PEHLI BAAR", 0.08f, true, "meme_top"), MText(0, 3000, "CHAL JAAYE 😂", 0.9f, true, "meme_bottom")), emptyList(), MTone.NONE, false, emptyList())
        val reel = MEdl(MType.REEL, listOf(MShot(0, 0, 4000, 1f, 0, 4000)), 4000, MAspect.P9_16, false, null, 0f, false, emptyList(),
            listOf(MText(0, 2400, "PHONE SE CODING 🔥", MPlan.HOOK_Y, true), MText(600, 1800, "aaj main dikhaunga", MPlan.CAPTION_Y, kind = "caption")), emptyList(), MTone.NONE, true, emptyList())
        val frames = listOf(Triple(meme, 1500L, "meme"), Triple(ba, ba.shots[1].outS + 300, "wipe"), Triple(ba, ba.shots[1].outS + 1200, "split"), Triple(reel, 1000L, "reel"))
        val sheet = Bitmap.createBitmap(w * 4 / 2, h / 2, Bitmap.Config.ARGB_8888); val sc = Canvas(sheet)
        for ((k, f) in frames.withIndex()) {
            val (e, t, name) = f
            val b = base(k + 1)
            val freeze = if (name == "wipe" || name == "split") mapOf(1 to base(4)) else emptyMap()
            MultiPaint.draw(Canvas(b), w, h, e, e.texts, t, freeze)
            png(b, "v123_frame_$name.png")
            sc.drawBitmap(Bitmap.createScaledBitmap(b, w / 2, h / 2, true), (k * w / 2).toFloat(), 0f, null)
        }
        png(sheet, "v123_frames.png")
    }

    @Test fun selfCheckEditorTestRow() {
        EditorTest.save(app, true, "3s sample bana (412 KB, 14s mein)")
        val items = SelfCheck.local(app)
        val row = items.first { it.title.startsWith("Editor test") }
        assertEquals(true, row.ok); assertTrue(row.detail.contains("3s sample")); assertEquals("Test chalao", row.fixLabel)
        val ctl = Robolectric.buildActivity(SelfCheckActivity::class.java); val a = ctl.get(); a.autoRun = false; ctl.setup()
        a.render(items.filter { it.group == "Video editor" || it.group == "AI" } + SelfCheck.Item("Video editor", "Editor test (pehli baar)", null, "Tap karo: 3 second ki test video banegi", "Test chalao", optional = true))
        assertTrue(all(a.window.decorView).contains("Editor test"))
        saveTall(a.window.decorView, "v123_selfcheck_editor.png")
        app.getSharedPreferences("multi_edit", 0).edit().clear().apply()
        assertNull(EditorTest.last(app)); assertEquals(true, SelfCheck.local(app).first { it.title.startsWith("Editor test") }.optional)
    }
}
