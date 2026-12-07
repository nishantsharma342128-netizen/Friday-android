package com.nishant.jarvis

import android.graphics.Bitmap
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream

/**
 * v1.65 box render (runs only on the build box, where his sample video is): a sample timeline project from his own raw.mp4 →
 * the app's OWN compile (segments, looks, EDL) and the export's OWN overlay ([ProEngine.ProOverlay] + [ProPainter]) render
 * every overlay frame; samples/v165_box_render.py then joins the clips with ffmpeg (stand-in for the Media3 bake on the
 * phone, same segment list) and lays the frames on top. Output: /home/user/tab/files/JARVIS_v1.65_sample.mp4.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class V165BoxRenderTest {
    @Test fun renderSampleProject() {
        val raw = File("/home/user/tab/files/reel_nov2b/raw.mp4")
        val work = File("/home/user/tab/work/v165/box")
        assumeTrue(raw.exists() && System.getenv("V165_BOX") == "1")
        val app = RuntimeEnvironment.getApplication(); Prefs.init(app)
        work.deleteRecursively(); File(work, "ov").mkdirs()
        var p = TlProject(name = "box sample")
        p = TlOps.addClip(p, raw.absolutePath, 57_000)
        p = TlOps.trim(p, p.clips[0].id, 900, 6_200)
        p = TlOps.addClip(p, raw.absolutePath, 57_000); p = TlOps.trim(p, p.clips[1].id, 14_000, 20_000)
        p = TlOps.addClip(p, File("/home/user/tab/work/v165/frame3.jpg").absolutePath, 0, photo = true)
        p = TlOps.addClip(p, raw.absolutePath, 57_000); p = TlOps.trim(p, p.clips[3].id, 30_000, 36_000)
        p = TlOps.move(p, 3, 1)                                                       // reorder: the 30 s take goes second
        p = TlOps.speed(p, p.clips[2].id, 1.25f); p = TlOps.filter(p, p.clips[1].id, "warm"); p = TlOps.filter(p, p.clips[3].id, "teal")
        p = TlOps.kenBurns(p, p.clips[2].id, true)
        p = TlOps.transition(p, p.clips[0].id, "fade"); p = TlOps.transition(p, p.clips[1].id, "whip"); p = TlOps.transition(p, p.clips[2].id, "zoom")
        p = TlOps.addText(p, "B.TECH = JOB?", 300).let { q -> TlOps.item(q, q.items.last().id) { it.copy(y = 0.16f, font = "anton", size = 0.085f, color = V165.COLORS[5], animIn = "pop", dur = 2600) } }
        p = TlOps.addSticker(p, "🔥", 2_400)
        p = TlOps.addItem(p, TlItem(0, TlItem.TITLE, 5_600, 1_700, "BEROZGAR?", colorName = "orange"))
        p = TlOps.addItem(p, TlItem(0, TlItem.CODE, 8_000, 3_200, "skill.js", code = "let skill = \"web dev\";\nwhile (days < 1460) {\n  practice(skill);\n}", lang = "javascript", title = "skill.js"))
        p = TlOps.addItem(p, TlItem(0, TlItem.STRIP, 12_000, 2_200, "EK SKILL = JOB", colorName = "teal"))
        p = TlOps.addText(p, "typewriter wala text", 14_600).let { q -> TlOps.item(q, q.items.last().id) { it.copy(y = 0.3f, font = "poppins", animIn = "typewriter", animOut = "slide", color = V165.COLORS[3], dur = 2400) } }
        p = TlOps.addItem(p, TlItem(0, TlItem.ZOOM, 10_500, 450, "🔍"))
        val segs = V165Compile.segments(p)
        val e = V165Run.edl(p, CreatorReel.options(ProOptions()), null)
        check(V165Compile.audit(p, segs, e, emptySet()).isEmpty())
        File(work, "project.json").writeText(TlJson.write(p))
        val js = JSONArray(); for (s in segs) js.put(JSONObject().put("path", s.path).put("in", s.inMs).put("out", s.outMs).put("t", s.t).put("len", s.len).put("speed", s.speed.toDouble())
            .put("photo", s.photo).put("filter", s.filter).put("kb", s.kenBurns).put("tin", s.transIn).put("tout", s.transOut).put("fit", s.fit).put("rot", s.rotate)
            .put("fm", V165Compile.filterMatrix(s.filter)?.let { m -> JSONArray().apply { m.forEach { put(it.toDouble()) } } } ?: JSONObject.NULL))
        File(work, "segments.json").writeText(js.toString(1))
        // overlay frames through the export's own overlay class at half size, 15 fps
        val ov = ProEngine.ProOverlay(ProPainter(e, ProEngine.fonts(app), null, null) { _, _ -> null }.also { it.shadow = V163Shadow.get(app) }, 540, 960)
        val fps = 15; val n = (p.duration * fps / 1000).toInt()
        val looks = JSONArray()
        for (k in 0 until n) {
            val t = k * 1000L / fps
            FileOutputStream(File(work, "ov/%05d.png".format(k))).use { ov.getBitmap(t * 1000).compress(Bitmap.CompressFormat.PNG, 80, it) }
            val sg = segs.last { it.t <= t }; val l = V165Compile.look(sg, t - sg.t)
            looks.put(JSONArray().put(l.scale.toDouble()).put(l.dx.toDouble()).put(l.dy.toDouble()).put(l.alpha.toDouble()))
        }
        File(work, "looks.json").writeText(looks.toString())
        File(work, "meta.json").writeText(JSONObject().put("fps", fps).put("frames", n).put("dur", p.duration).put("items", p.items.size).put("punches", JSONArray(e.punches)).toString())
    }
}
