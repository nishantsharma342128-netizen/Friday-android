package com.nishant.jarvis

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.math.abs
import kotlin.math.sin

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class V15Test {
    private val face = NBox(0.30f, 0.25f, 0.72f, 0.63f)
    private fun words(): List<Word> = Transcript.wordsFromPhrases(listOf(
        Triple("Mere dost ne apni life ke", 1000L, 2400L), Triple("4 saal barbaad kar diye", 2500L, 4000L), Triple("umm", 4300L, 4600L),
        Triple("sirf ek galti ki wajah se", 4800L, 6400L), Triple("Python seekho focus karo", 7000L, 8800L), Triple("skill par focus karna hai", 9600L, 11200L),
        Triple("real projects banao simple", 12000L, 13600L), Triple("channel ko subscribe karo", 14500L, 16000L)))
    private fun plan() = ProPlan(AiPlan(words(), "4 saal barbaad?!", setOf("barbaad", "galti", "Python", "focus", "skill", "projects", "subscribe")),
        listOf(AiIcon(7100, "python"), AiIcon(9700, "target"), AiIcon(14600, "bell")), listOf(AiCard(9600, "THE FIX", "1 skill")), listOf(AiBroll(12000, 2000, "programmer laptop")))
    private fun speech() = listOf(Span(900, 4100), Span(4700, 6500), Span(6900, 11300), Span(11900, 13700), Span(14400, 16100))
    private fun edl(o: ProOptions = ProOptions()) = ProBuilder.build(speech(), 17000, plan(), face, o)

    @Test fun fillersAreCut() {
        val e = edl()
        val f = Fillers.find(words())
        assertEquals(1, f.size)
        assertTrue(e.keep.none { it.s < 4450 && it.e > 4450 })
        assertTrue(e.pages.none { p -> p.words.any { it.text.equals("UMM", true) } })
    }

    @Test fun speedShortensTheEdit() {
        val a = edl(ProOptions(speed = 1.0f)); val b = edl(ProOptions(speed = 1.25f))
        assertTrue(b.mainMs < a.mainMs * 0.82f)
        assertEquals(a.keep, b.keep)
    }

    @Test fun captionsAreSafeAndShort() {
        for (cs in CapStyle.values()) {
            val e = edl(ProOptions(capStyle = cs, capWords = 3))
            assertTrue(e.pages.isNotEmpty())
            assertTrue(e.pages.all { it.words.size in 1..3 })
            assertTrue(e.pages.zipWithNext().all { (a, b) -> a.e <= b.s })
            val l = e.layout
            assertTrue(l.capY - ProLayout.CAP_H / 2 >= ProLayout.TOP_LIMIT)
            val env = e.camera().faceEnvelope(e.mainMs)!!
            assertTrue("caption over face for $cs", l.capY - ProLayout.CAP_H / 2 >= env.b)
            assertTrue(l.hookY - ProLayout.HOOK_H / 2 >= env.b - 0.001f)
        }
    }

    @Test fun cameraWindowStaysInsideTheFrame() {
        val e = edl(ProOptions(zoom = 2f))
        val cam = e.camera()
        var t = 0L
        while (t < e.mainMs) {
            val c = cam.at(t)
            assertTrue(c.scale >= 1f)
            assertTrue(c.left >= 0f && c.left + 1f / c.scale <= 1.0001f)
            assertTrue(c.top >= 0f && c.top + 1f / c.scale <= 1.0001f)
            t += 33
        }
        // alternating framing on cuts
        assertTrue(e.shots.zipWithNext().any { (a, b) -> a.scale != b.scale })
    }

    @Test fun stickersNeverCoverTheFace() {
        val e = edl()
        val cam = e.camera()
        assertTrue(e.stickers.isNotEmpty())
        for (s in e.stickers) {
            val half = s.size / 2; val hh = half * 1080f / 1920f
            val box = NBox(s.x - half, s.y - hh, s.x + half, s.y + hh)
            assertTrue(box.t >= ProLayout.TOP_LIMIT)
            var t = s.t
            while (t < s.t + s.dur) { assertTrue(!cam.faceOut(t)!!.intersects(box)); t += 50 }
        }
    }

    @Test fun brollAndCardsNeverOverTheHook() {
        val e = edl()
        val hookEnd = e.hook!!.e
        assertTrue(e.broll.all { it.t >= hookEnd && it.dur in 900..2600 })
        assertTrue(e.cards.all { it.t >= hookEnd })
        assertTrue(e.cards.none { c -> e.broll.any { b -> c.t < b.t + b.dur && b.t < c.t + c.dur } })
    }

    @Test fun sfxDensityAndSpacing() {
        val e = edl()
        assertTrue(e.sfx.any { it.name == "whoosh" && it.t == 0L })
        assertTrue(e.sfx.any { it.name == "ding" })
        assertTrue(e.sfx.all { it.gainDb < -6f })
        assertTrue(edl(ProOptions(sfx = false)).sfx.isEmpty())
        val heavy = edl(ProOptions(sfxDensity = 2f)).sfx.size
        val light = edl(ProOptions(sfxDensity = 0.4f)).sfx.size
        assertTrue(heavy >= light)
    }

    @Test fun duckingDipsUnderSpeech() {
        val db = FloatArray(500) { if ((it / 50) % 2 == 0) -15f else -60f }
        val env = Ducking.envelope(db, 20, 7f, 0f, 10_000)
        assertTrue(env[190] > env[140] * 1.8f)      // a gap (frame 190) is louder than speech (frame 140)
        assertTrue(env[0] < 0.05f && env[env.size - 1] < 0.05f)   // fade in / out
    }

    @Test fun loudnessAndLimiter() {
        val pcm = ShortArray(48000 * 3) { (0.1 * 32767 * sin(2 * Math.PI * 997 * it / 48000.0)).toInt().toShort() }
        val l = Loud.lufs(pcm, 48000)
        assertTrue("lufs=$l", abs(l - (-23.0f)) < 0.6f)
        assertEquals(-14f - 0.4f - (l + 3.0103f), Loud.voiceGainDb(l), 0.05f)
        for (x in listOf(-3f, -1.2f, -0.9f, 0f, 0.5f, 0.85f, 1.5f, 4f)) assertTrue(abs(Loud.limit(x)) <= 0.9661f)
        assertEquals(0.5f, Loud.limit(0.5f), 1e-6f)
    }

    @Test fun bedRenderPlacesSfx() {
        val sfx = mapOf("pop" to ShortArray(480) { 10000 })
        val bed = AudioBed.render(1000, null, 0f, FloatArray(50) { 1f }, sfx, listOf(SfxCue(500, "pop", 0f)))
        assertEquals(48000 * 2, bed.size)
        assertEquals(0, bed[2 * 23999].toInt())
        assertTrue(bed[2 * 24000 + 10] > 9000)
        val wav = AudioBed.wav(bed); val (r, ch, s) = AudioBed.readWav(wav)
        assertEquals(48000, r); assertEquals(2, ch); assertEquals(bed.size, s.size)
    }

    @Test fun wordAlignSnapsToQuietFrames() {
        val w = Transcript.wordsFromPhrases(listOf(Triple("aaaa bbbb", 0L, 1000L)))
        val db = FloatArray(60) { -20f }.also { it[22] = -60f }       // a dip at 440 ms
        val r = WordAlign.refine(w, db)
        assertTrue(r[0].e in 440L..460L); assertEquals(r[0].e, r[1].s)
    }

    @Test fun phraseOnsetSnapsToSpeech() {
        val db = FloatArray(200) { if (it in 35..80) -12f else -70f }      // speech 700..1600 ms
        val w = Transcript.wordsFromPhrases(listOf(Triple("mere dost ne", 100L, 1600L)))
        val r = WordAlign.snapPhrases(w, db)
        assertTrue("start=${r[0].s}", r[0].s in 680L..720L)
        assertTrue(r.last().e <= 1620L)
    }

    @Test fun styleProfileJsonAndMapping() {
        val p = StyleProfile.fromJson("""```json
            {"avg_shot_sec":"1.2","speed":1.15,"caption_style":"MrBeast","words_per_caption":1,"caption_case":"UPPER","caption_y":72,"accent_color":"green",
             "zooms_per_min":25,"zoom_intensity":0.8,"transition":"glitch","sfx_density":1.6,"music_energy":"high","broll_per_min":5,"broll_mode":"picture in picture",
             "hook_style":"slide in","color_look":"teal orange","stickers":"yes","keyword_cards":false,"progress_bar":true,"energy":0.9}```""")
        assertEquals(CapStyle.MRBEAST, p.capStyle); assertEquals(0.72f, p.capY, 1e-4f); assertEquals("moody", p.colorLook); assertEquals("pip", p.brollMode)
        val o = StyleMapper.apply(p)
        assertEquals(1.15f, o.speed, 1e-4f); assertEquals("glitch", o.transition); assertEquals("loop_upbeat", o.music); assertTrue(o.progressBar)
        assertEquals("slide", o.hookStyle); assertTrue(o.zoom > 1.2f); assertEquals(100, o.padMs); assertEquals(0xFF3DFF6E.toInt(), o.accent)
        // top-of-frame captions in a reference are moved down — v1.63: to his reel's 73 % band (V163Edit.refLookSoft)
        assertEquals(0.73f, StyleMapper.apply(p.copy(capY = 0.1f)).capY, 1e-4f)
        val back = StyleProfile.fromJson(p.toJson().toString(), "x")
        assertEquals(p.capStyle, back.capStyle); assertEquals(p.accent, back.accent); assertEquals(p.brollPerMin, back.brollPerMin, 1e-4f)
        assertTrue(StyleMapper.summary(p, o).startsWith("Style matched (Gemini): fast cuts"))
    }

    @Test fun presetsSaveAndReuse() {
        var store = "{}"
        store = StylePresets.put(store, "MrBeast style", StyleProfile(capStyle = CapStyle.MRBEAST, speed = 1.2f))
        assertEquals(listOf("MrBeast style"), StylePresets.names(store))
        assertEquals(CapStyle.MRBEAST, StylePresets.get(store, "mrbeast")!!.capStyle)
        assertEquals(CapStyle.MRBEAST, StylePresets.get(store, "MrBeast style wala")!!.capStyle)
        assertNull(StylePresets.get(store, "hormozi"))
    }

    @Test fun optionsJsonRoundTrip() {
        val o = ProOptions(speed = 1.2f, capStyle = CapStyle.NEON, music = null, grade = "moody", broll = false, transition = "glitch", hookText = "Hi")
        val b = ProOptionsJson.fromJson(ProOptionsJson.toJson(o))
        assertEquals(o, b)
    }

    @Test fun planExtrasParse() {
        val p = ProAi.parse("""{"segments":[{"s":0.5,"e":1.5,"t":"aaj main"}],"hook":"X","icons":[{"t":"3.2","icon":"code"}],"cards":[{"t":5,"text":"STEP 1","sub":"setup"}],
            "broll":[{"t":7.5,"dur":2,"query":"laptop code"}],"fillers":[{"s":2.0,"e":2.3}]}""")
        assertEquals(2, p.base.words.size); assertEquals(3200L, p.icons[0].tMs); assertEquals("STEP 1", p.cards[0].text)
        assertEquals(2000L, p.broll[0].durMs); assertEquals(Span(2000, 2300), p.fillers[0])
    }

    @Test fun localAnalyzerFindsCutsAndCaptionBand() {
        val w = 36; val h = 64
        fun frame(scene: Int, text: Boolean): StyleAnalyzer.Frame {
            val px = IntArray(w * h) { i -> val y = i / w; if (scene == 0) (0xFF000000.toInt() or ((60 + y) shl 16) or (50 shl 8) or 40) else (0xFF000000.toInt() or (200 shl 16) or (220 shl 8) or (230 - y)) }
            if (text) for (y in 46..50) for (x in 8..27) if ((x / 2) % 2 == 0) px[y * w + x] = 0xFFFFFFFF.toInt() else px[y * w + x] = 0xFF000000.toInt()
            return StyleAnalyzer.Frame(w, h, px)
        }
        val frames = (0 until 100).map { i -> frame(if ((i / 10) % 5 == 4) 1 else 0, i % 3 != 0) }
        val (p, st) = StyleAnalyzer.analyze(frames, 5f, ShortArray(0), 20_000)
        assertTrue("cuts=${st.cuts}", st.cuts >= 3)
        assertTrue("band=${st.capBand}", st.capBand in 0.68f..0.85f)
        assertEquals("local", p.source)
        assertTrue(p.brollPerMin > 0f)
    }

    @Test fun mixkitParse() {
        val html = """<video src="https://assets.mixkit.co/videos/41639/41639-360.mp4"></video> x https://assets.mixkit.co/videos/41639/41639-720.mp4 y https://assets.mixkit.co/videos/7/7-360.mp4"""
        assertEquals(listOf("41639", "7"), StockClient.parseMixkit(html))
    }

    @Test fun followUpPhrases() {
        assertEquals(VEdit.Speed(true), VideoParser.edit("aur fast karo"))
        assertEquals(VEdit.Speed(true), VideoParser.edit("Friday thoda tez karo"))
        assertEquals(VEdit.Speed(false), VideoParser.edit("slow karo"))
        assertEquals(VEdit.CaptionStyle(null), VideoParser.edit("captions style badlo"))
        assertEquals(VEdit.CaptionStyle(CapStyle.HORMOZI), VideoParser.edit("captions hormozi style mein karo"))
        assertEquals(VEdit.SfxLevel("less"), VideoParser.edit("sfx kam karo"))
        assertEquals(VEdit.SfxLevel("more"), VideoParser.edit("sound effects zyada karo"))
        assertEquals(VEdit.SfxLevel("off"), VideoParser.edit("sfx hatao"))
        assertEquals(VEdit.Broll(true), VideoParser.edit("b-roll lagao"))
        assertEquals(VEdit.Broll(true), VideoParser.edit("broll lagao"))
        assertEquals(VEdit.Broll(false), VideoParser.edit("b roll hatao"))
        assertEquals(VEdit.Reference, VideoParser.edit("reference wala style lagao"))
        assertEquals(VEdit.Transition("glitch"), VideoParser.edit("glitch transition lagao"))
        assertEquals(VEdit.Progress(true), VideoParser.edit("progress bar lagao"))
        assertEquals(VEdit.Grade("moody"), VideoParser.edit("moody look lagao"))
        assertEquals(VEdit.ApplyStyle("mrbeast"), VideoParser.edit("mrbeast style mein edit karo"))
        val s = VideoParser.edit("isko 'MrBeast style' naam se save karo")
        assertTrue("$s", s is VEdit.SaveStyle && (s as VEdit.SaveStyle).name.equals("MrBeast style", true))
        // v1.4 phrasings still work
        assertEquals(VEdit.Captions(false), VideoParser.edit("captions hatao"))
        assertEquals(VEdit.Redo, VideoParser.edit("dobara banao"))
    }

    @Test fun topLevelReferenceCommands() {
        assertEquals(Cmd.AutoEditRef(null), VideoParser.parse("is video jaisa edit karo"))
        assertEquals(Cmd.AutoEditRef(null), VideoParser.parse("reference se edit karo"))
        assertEquals(Cmd.AutoEditRef("mrbeast"), VideoParser.parse("mrbeast style mein edit karo"))
        assertEquals(Cmd.AutoEdit, VideoParser.parse("shorts bana do"))
        val p = VideoParser.parse("friday is video jaisa edit karo")
        assertTrue("$p", p !is Cmd.Persona)   // v1.69: no persona switch; "is video jaisa edit karo" above is the route
    }

    @Test fun exportNotificationShowsProgress() {
        val ctx = org.robolectric.RuntimeEnvironment.getApplication()
        val n = EditExportService.build(ctx, 42, "Video bana rahi hoon… 42%")
        assertEquals(42, n.extras.getInt(android.app.Notification.EXTRA_PROGRESS))
        assertTrue((n.flags and android.app.Notification.FLAG_ONGOING_EVENT) != 0)
        assertEquals(1, n.actions.size)
        val si = ctx.packageManager.getServiceInfo(android.content.ComponentName(ctx, EditExportService::class.java), 0)
        assertTrue((si.foregroundServiceType and android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROCESSING) != 0)
        val perms = ctx.packageManager.getPackageInfo(ctx.packageName, android.content.pm.PackageManager.GET_PERMISSIONS).requestedPermissions!!.toList<String>()
        assertTrue(perms.containsAll(listOf("android.permission.WAKE_LOCK", "android.permission.FOREGROUND_SERVICE_MEDIA_PROCESSING")))
    }

    @Test fun editStateMachine() {
        val m = EditStateMachine()
        assertTrue(m.start(0)); assertTrue(m.busy)
        assertTrue(!m.start(10))                                   // second edit refused while one runs
        assertTrue(m.progress(0.10f, "a", 10_000)); assertEquals(10, m.pct); assertEquals(90, m.etaSec)
        assertTrue(!m.progress(0.10f, "a", 11_000))                // same % -> no notification refresh
        assertTrue(!m.progress(0.05f, "b", 12_000)); assertEquals(10, m.pct)   // never backwards
        assertTrue(m.progress(0.5f, "c", 20_000)); assertEquals(20, m.etaSec)
        assertTrue(m.progress(1f, "d", 30_000)); assertEquals(99, m.pct)        // 100 only on done
        m.done(); assertEquals(EditStateMachine.S.DONE, m.state); assertEquals(100, m.pct); assertTrue(!m.busy)
        assertTrue(!m.progress(0.2f, "late", 31_000))              // late progress after done is ignored
        assertTrue(m.start(40_000)); assertEquals(0, m.pct)
        m.cancel(); assertEquals(EditStateMachine.S.CANCELLED, m.state)
        assertTrue(m.start(50_000)); m.fail("x"); assertEquals(EditStateMachine.S.FAILED, m.state); assertEquals("x", m.message)
        m.done(); assertEquals(EditStateMachine.S.FAILED, m.state)  // done after fail ignored
    }

    @Test fun doneNotificationHasShare() {
        val ctx = org.robolectric.RuntimeEnvironment.getApplication()
        val ok = EditExportService.doneNotification(ctx, true, "12s kaate", "content://media/external/video/media/5")
        assertEquals("Share", ok.actions[0].title.toString())
        assertNotNull(ok.contentIntent)
        val bad = EditExportService.doneNotification(ctx, false, "error", null)
        assertTrue(bad.actions == null || bad.actions.isEmpty())
        val prog = EditExportService.build(ctx, 30, "x", 125)
        assertTrue(prog.extras.getString(android.app.Notification.EXTRA_TITLE)!!.contains("2 min baaki"))
    }

    @Test fun colorNormIsGentle() {
        val px = IntArray(1000) { 0xFF000000.toInt() or (160 shl 16) or (110 shl 8) or 90 }
        val g = ColorNorm.gains(listOf(px))
        assertTrue(g[0] >= 0.97f && g[1] > 1f && g[2] > g[1] - 0.2f)
        assertTrue(g.all { it in 0.9f..1.35f })
    }
}
