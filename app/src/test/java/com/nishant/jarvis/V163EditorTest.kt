package com.nishant.jarvis

import org.junit.Assert.*
import org.junit.Test
import java.io.File
import kotlin.math.abs

/** v1.63: EDITH's live voice + the real-editor pass (B-roll keywords, transition schedule, camera moves, SFX, punches, tight cuts, shadow). */
class V163EditorTest {
    private fun cw(text: String, s: Long, d: Long = 380, emph: Boolean = false) = CapWord(text, s, s + d, emph)

    // ------------------------------------------------------------------ (A) EDITH voice
    @Test fun edithVoiceIsLedaWithSassyStyle() {   // v1.68: Karen's one voice is Achernar (soft female), same sassy style
        assertEquals("Achernar", GeminiVoiceCore.EDITH_DEFAULT_VOICE)
        val e = GeminiVoiceCore.voiceFor(Persona.EDITH)!!
        assertEquals("Achernar", e.voice)
        assertTrue(e.style.contains("sassy") && e.style.contains("playful") && e.style.contains("naughty"))
        assertTrue("fun, not romantic", e.style.contains("never romantic"))
        // one assistant: the old owner ids speak in the same voice
        assertEquals("Achernar", GeminiVoiceCore.voiceFor(Persona.JARVIS)!!.voice)
        assertEquals("Achernar", GeminiVoiceCore.voiceFor(Persona.FRIDAY)!!.voice)
        val json = GeminiVoiceCore.setupJson("gemini-3.1-flash-live-preview", e)
        assertTrue(json.contains("\"voiceName\":\"Achernar\"")); assertTrue(json.contains("naughty"))
        // the brain's persona line asks for the same vibe and short replies
        val line = Persona.basePromptLine(Persona.EDITH)
        assertTrue(line.contains("sassy") && line.contains("chhote") && line.contains("kabhi romantic ya sexual nahi"))
    }

    @Test fun allThirtyGeminiVoicesListedFemaleFirstForEdith() {
        assertEquals(30, GeminiVoiceCore.ALL.size)
        assertEquals(30, GeminiVoiceCore.ALL.map { it.name }.toSet().size)
        for (n in listOf("Zephyr", "Puck", "Charon", "Kore", "Fenrir", "Leda", "Orus", "Aoede", "Callirrhoe", "Autonoe", "Enceladus", "Iapetus", "Umbriel",
            "Algieba", "Despina", "Erinome", "Algenib", "Rasalgethi", "Laomedeia", "Achernar", "Alnilam", "Schedar", "Gacrux", "Pulcherrima", "Achird",
            "Zubenelgenubi", "Vindemiatrix", "Sadachbia", "Sadaltager", "Sulafat")) assertNotNull(n, GeminiVoiceCore.known(n))
        assertEquals("youthful", GeminiVoiceCore.known("leda")!!.vibe)
        val ed = GeminiVoiceCore.ordered(Persona.EDITH, "Leda")
        assertEquals("Leda", ed.first().name)
        val firstMale = ed.indexOfFirst { !it.female }
        assertTrue("all female voices before the first male one", ed.drop(firstMale).none { it.female })
        val jv = GeminiVoiceCore.ordered(Persona.JARVIS, "Charon")
        assertEquals("Charon", jv.first().name); assertFalse(jv[1].female)
        // an unknown / old name falls back to the persona default; a picked one is used as-is
        assertEquals("Achernar", GeminiVoiceCore.pv(Persona.EDITH, "NotAVoice").voice)   // v1.68 default
        assertEquals("Kore", GeminiVoiceCore.pv(Persona.EDITH, "kore").voice)
        assertEquals(GeminiVoiceCore.EDITH_STYLE, GeminiVoiceCore.pv(Persona.EDITH, "Kore").style)
        assertTrue(GeminiVoiceCore.sampleLine(Persona.EDITH).contains("Karen"))   // v1.68
        // cache keys differ per voice, so a sample of Kore never plays for Leda
        assertNotEquals(GeminiVoiceCore.cacheKey(Persona.EDITH, "Leda", "x"), GeminiVoiceCore.cacheKey(Persona.EDITH, "Kore", "x"))
    }

    @Test fun edithPhoneFallbackPicksFemaleVoice() {
        val vs = listOf("hi-in-x-hid-local" to "hi", "hi-in-x-hia-local" to "hi", "en-in-x-end-network" to "en", "en-in-x-ena-local" to "en")
        assertEquals("hi-in-x-hia-local", V163Voice.femaleFor("hi-in-x-hid-local", "hi", vs))
        assertEquals("en-in-x-ena-local", V163Voice.femaleFor("en-in-x-end-network", "en", vs))
        assertNull("already female", V163Voice.femaleFor("hi-in-x-hia-local", "hi", vs))
        assertNull("no female voice → keep", V163Voice.femaleFor("hi-in-x-hid-local", "hi", listOf("hi-in-x-hid-local" to "hi")))
        assertEquals("boss:emma", Persona.EDITH_DEFAULT_VOICE)   // the online fallback was already female
    }

    // ------------------------------------------------------------------ 1. B-roll keyword matching
    @Test fun brollFromSpokenKeywords() {
        assertEquals("programmer coding laptop", V163Edit.queryFor("CODING"))
        assertEquals("college students campus", V163Edit.queryFor("btech"))
        assertEquals("smartphone hand", V163Edit.queryFor("phone"))
        assertEquals("money cash counting", V163Edit.queryFor("पैसा"))
        assertNull(V163Edit.queryFor("aur")); assertNull(V163Edit.queryFor("hai"))
        val words = listOf(cw("Aaj", 200), cw("main", 600), cw("coding", 3100, emph = true), cw("ke", 3500), cw("baare", 3700), cw("mein.", 3950),
            cw("college", 5200), cw("mein", 5600), cw("phone", 9000), cw("se", 9400), cw("paisa", 13000), cw("kamao.", 13450), cw("coding", 16000), cw("end", 19500))
        val busy = listOf(Span(12_500, 14_200))     // e.g. his own clip — must stay visible
        val picks = V163Edit.pickBroll(words, busy, hookEnd = 2200, main = 20_000, cuts = listOf(3300L, 9500L))
        assertTrue(picks.isNotEmpty())
        for (p in picks) {
            assertTrue("1–2.5 s insert: $p", p.dur in 1000..2500)
            assertTrue("after the hook", p.t >= 2500)
            assertTrue("not in the last second", p.t + p.dur <= 19_000)
            assertTrue("not over his clip", busy.none { p.t < it.e && it.s < p.t + p.dur })
        }
        assertEquals("distinct queries", picks.size, picks.map { it.query }.toSet().size)
        for (i in 1 until picks.size) assertTrue("≥ 3.5 s apart", picks[i].t - (picks[i - 1].t + picks[i - 1].dur) >= V163Edit.INSERT_GAP)
        assertEquals("the stressed word wins", "programmer coding laptop", picks.first().query)
        assertEquals(2980L, picks.first().t)          // 120 ms before the word
        assertTrue(picks.size <= V163Edit.maxInserts(20_000))
    }

    // ------------------------------------------------------------------ 2. transitions (not on every cut)
    @Test fun transitionScheduleNotOnEveryCut() {
        val ins = listOf(BrollSlot(4000, 2000, "b63:x", "full"), BrollSlot(11_000, 1500, "b63:y", "full"), BrollSlot(17_000, 1800, "b63:z", "full"))
        val cuts = (1..20).map { it * 1000L }
        val tr = V163Edit.schedule(ins, cuts, hookEnd = 2000, main = 24_000)
        assertEquals(listOf("zoom", "push", "whip"), ins.map { b -> tr.first { it.t == b.t }.kind })     // like his reel: zoom / slide / whip in turn
        for (b in ins) assertEquals("bump", tr.first { it.t == b.t + b.dur }.kind)
        val jump = tr.filter { x -> ins.none { x.t == it.t || x.t == it.t + it.dur } }
        assertTrue("some jump cuts get one", jump.isNotEmpty())
        assertTrue("NOT every cut", jump.size < cuts.size / 3)
        for (i in 1 until jump.size) assertTrue(jump[i].t - jump[i - 1].t >= V163Edit.CUT_TR_GAP)
        for (j in jump) { assertTrue(j.kind == "zoom" || j.kind == "whip"); assertTrue(ins.none { j.t > it.t - 800 && j.t < it.t + it.dur + 800 }) }
    }

    @Test fun cameraMovesAreSmallAndStayInFrame() {
        val base = Cam(1.2f, 0.08f, 0.05f)
        val mv = listOf(Transition(1000, "zoom"), Transition(3000, "whip"), Transition(5000, "push"), Transition(7000, "bump"))
        assertEquals(base, V163Edit.move(base, 2000, mv))                              // no move far from a transition
        val z = V163Edit.move(base, 1000, mv); assertTrue(z.scale > 1.3f && z.scale < 1.4f)
        val b = V163Edit.move(base, 7000, mv); assertEquals(1.2f * 1.07f, b.scale, 0.001f)
        val w1 = V163Edit.move(base, 2990, mv); val w2 = V163Edit.move(base, 3010, mv)
        assertTrue("whip pans one way then comes back", w1.left > w2.left)
        for (t in 0L..8000L step 10) { val c = V163Edit.move(base, t, mv); val w = 1f / c.scale
            assertTrue(c.left >= 0f && c.left <= 1f - w + 1e-4f && c.top >= 0f && c.top <= 1f - w + 1e-4f); assertTrue(c.scale <= 2.4f) }
        // the Camera applies them (ProEdl.camera passes the moves)
        val cam = Camera(emptyList(), emptyList(), NBox(0.4f, 0.3f, 0.6f, 0.5f), false, false, 1f, moves = listOf(Transition(500, "zoom")))
        val plain = Camera(emptyList(), emptyList(), NBox(0.4f, 0.3f, 0.6f, 0.5f), false, false, 1f)
        assertTrue(cam.at(500).scale > plain.at(500).scale); assertEquals(plain.at(3000), cam.at(3000))
    }

    // ------------------------------------------------------------------ 3. SFX
    @Test fun whooshOnTransitionsPopOnPops() {
        val tr = listOf(Transition(2000, "push"), Transition(6000, "whip"), Transition(9000, "zoom"), Transition(12_000, "bump"))
        val st = listOf(Sticker(4000, 1500, "code", 0.8f, 0.4f, 0.18f))
        val lay = listOf(TextLayer(46_500, "FOLLOW", 0, 1000, 0.5f, 0.8f, 0.09f, 0, t = 14_000))
        val s = V163Edit.sfx(emptyList(), tr, st, lay, 20_000)
        assertTrue(s.any { it.name == "whoosh" && it.t == 1910L })
        assertTrue(s.any { it.name == "whip" && it.t == 5880L })
        assertTrue(s.any { (it.name == "whoosh" || it.name == "swoosh") && it.t == 8940L })
        assertTrue("bump is silent", s.none { it.t in 11_800..12_200 })
        assertTrue(s.any { it.name == "pop" && it.t == 4000L }); assertTrue(s.any { it.name == "pop" && it.t == 14_000L })
        // never the same sound twice within 150 ms
        val again = V163Edit.sfx(s, tr, st, lay, 20_000)
        assertEquals(s.size, again.size)
        assertTrue(Sfx.NAMES.contains("whip")); assertTrue(File("src/main/assets/sfx/whip.wav").length() in 1000..60_000)
        assertTrue(File("src/main/assets/sfx/LICENSES.txt").readText().contains("CC0"))
    }

    // ------------------------------------------------------------------ 4. emphasis punch-ins
    @Test fun punchInOnEmphasisOnly() {
        val ws = listOf(cw("normal", 3000), cw("SKILL", 5000, emph = true), cw("DATA", 5800, emph = true), cw("JOB", 9000, emph = true), cw("BROLL", 13_000, emph = true))
        val p = V163Edit.punches(listOf(9100), ws, covered = listOf(Span(12_500, 14_000)), hookEnd = 2000, main = 20_000)
        assertEquals(listOf(5000L, 9100L), p)   // 5.8 s too close to 5.0; 9.0 has one; 13.0 is under B-roll
        assertEquals(0.10f, CreatorReel.PUNCH, 0.0001f)   // reel punch-in 1.10× (×zoom, ≤ 1.16×)
    }

    // ------------------------------------------------------------------ 5. smart cuts / silence removal
    @Test fun tightCutsRemoveShortSilencesAndFillers() {
        val o = V163Edit.options(ProOptions(), V163Edit.Cfg())
        assertEquals(110, o.padMs); assertEquals(250, o.minSilenceMs)
        assertEquals(ProOptions(), V163Edit.options(ProOptions(), V163Edit.OFF))
        // 2 s voice · 280 ms pause · 2 s voice: tight cuts the pause, the old 300 ms rule kept it
        val db = FloatArray(((600 + 2000 + 280 + 2000 + 600) / 20)) { i -> val ms = i * 20; if (ms < 600 || ms in 2600 until 2880 || ms >= 4880) -60f else -18f }
        val tight = Silence.speech(db, Silence.Opts(padMs = 20, minSilenceMs = o.minSilenceMs), 5480)
        val old = Silence.speech(db, Silence.Opts(padMs = 20, minSilenceMs = ProOptions().minSilenceMs), 5480)
        assertEquals(2, tight.size); assertEquals(1, old.size)
        // fillers from word timing (umm / aaa) are cut by the existing SmartCut path
        val f = SmartCut.fillers(listOf(Word("toh", 0, 300), Word("umm", 400, 700), Word("coding", 800, 1300)), emptyList())
        assertEquals(1, f.size); assertTrue(f[0].s <= 400 && f[0].e >= 700)
    }

    // ------------------------------------------------------------------ 6. 1080 export
    @Test fun export1080ByDefault() {
        val st = V146AE.ladder(1080, 0)
        assertEquals(1080, st.first().width); assertEquals(1920, st.first().height)
        assertTrue("never 480p", st.none { it.width < 720 })
    }

    // ------------------------------------------------------------------ 7. reference look
    @Test fun referenceLookIsHisReel() {
        val o = V163Edit.refLook(ProOptions(capY = 0.62f, accent = 0xFF35E8FF.toInt(), broll = false))
        assertEquals(0.73f, o.capY, 0.001f); assertEquals(CapStyle.CREATOR, o.capStyle)
        assertEquals(0xFFFDE500.toInt(), o.accent); assertEquals(0xFFFA963D.toInt(), o.accent2); assertEquals(0xFF0A343F.toInt(), o.capStroke); assertTrue(o.broll)
        val learned = StyleMapper.apply(StyleProfile(source = "local", capY = 0.9f, capStyle = CapStyle.MRBEAST, accent = 0xFF3DFF6E.toInt()), ProOptions())
        assertEquals(0.73f, learned.capY, 0.001f); assertEquals(V163Edit.TEAL, learned.capStroke); assertTrue(learned.broll)
        assertEquals("the reference's own style + colour stay", CapStyle.MRBEAST, learned.capStyle); assertEquals(0xFF3DFF6E.toInt(), learned.accent)
        val preset = StyleMapper.apply(StyleProfile(source = "preset", capY = 0.66f), ProOptions())
        assertEquals(0.66f, preset.capY, 0.001f)
    }

    // ------------------------------------------------------------------ shadow blend
    @Test fun shadowOverlayEqualsMultiply() {
        for (g in 0..255 step 5) for (v in 0..255 step 15) assertTrue(abs(V163Edit.overBlack(v, g) - V163Edit.multiply(v, g)) <= 1)
        val b = File("src/main/assets/edit/bottom_shadow.png").readBytes()
        fun be(o: Int) = ((b[o].toInt() and 255) shl 24) or ((b[o + 1].toInt() and 255) shl 16) or ((b[o + 2].toInt() and 255) shl 8) or (b[o + 3].toInt() and 255)
        assertEquals(360, be(16)); assertEquals(640, be(20)); assertEquals("RGBA", 6, b[25].toInt())     // PNG IHDR: 9:16, colour type 6
        assertTrue(File("src/main/assets/edit/bottom_shadow.png").length() < 60_000)
    }

    // ------------------------------------------------------------------ the pass on a whole edit
    private fun edl(layers: List<TextLayer> = emptyList(), broll: List<BrollSlot> = emptyList(), o: ProOptions = ProOptions(scenes = CreatorReel.ID)): ProEdl {
        val keep = listOf(Span(0, 4000), Span(4500, 9000), Span(9600, 15_000), Span(15_400, 22_000))
        val words = listOf(cw("AAJ", 300), cw("CODING", 3000, emph = true), cw("SEEKHO", 3400), cw("COLLEGE", 6000), cw("MEIN", 6400), cw("PHONE", 9200),
            cw("SE", 9600), cw("PAISA", 13_000, emph = true), cw("KAMAO", 13_400), cw("YOUTUBE", 16_500), cw("PE", 16_900), cw("DATA", 18_000), cw("END", 20_000))
        val pages = words.chunked(2).map { CapPage(it.first().s, it.last().e + 100, it, 0) }
        return ProEdl(22_000, keep, 1f, 20_500, null, 20_500, pages, ProHook("CODING", 0, 1800, "pop"), emptyList(), emptyList(), emptyList(), emptyList(),
            broll, emptyList(), emptyList(), ProLayout(0.73f, 0.72f, 0.5f, 0.6f), NBox(0.4f, 0.2f, 0.6f, 0.45f), o, null, layers = layers)
    }

    @Test fun passReplacesFillerCardsAndDropsGenericCodeCard() {
        val code = V148CodeCard.layer(0, "for i in range(10):\n    print(i)", 7000, 2000, 0.5f, 0.6f)
        val mine = TextLayer(V148Project.UCODE0, "print(\"meri\")", 0, 2000, 0.5f, 0.6f, 0.6f, 0, t = 11_000)
        val painted = listOf(BrollSlot(5000, 1800, AutoBroll.PREFIX + "CODE:x", AutoBroll.MODE), BrollSlot(12_000, 1800, AutoBroll.PREFIX + "CODE:y", AutoBroll.MODE))
        val e = edl(listOf(code, mine), painted)
        assertSame(e, V163Edit.apply(e, V163Edit.OFF))
        val on = V163Edit.apply(e, V163Edit.Cfg(pixabay = true))
        assertTrue("generic auto code card gone", on.layers.none { it.id == code.id }); assertTrue("his own code card stays", on.layers.any { it.id == mine.id })
        assertTrue("painted filler cards replaced", on.broll.none { it.mode == AutoBroll.MODE })
        val ours = on.broll.filter { V163Edit.isOurs(it) }
        assertTrue(ours.isNotEmpty()); assertTrue(ours.all { it.mode == "full" && it.dur in 1000..2500 })
        assertTrue(on.transitions.any { it.kind == "zoom" && it.t == ours.first().t })
        assertTrue(on.shadow)
        assertTrue(on.sfx.any { it.name == "whoosh" })
        // the camera of this edit carries the moves (GPU)
        assertTrue(on.camera().moves.isNotEmpty())
        // no key: painted cards stay, but each kind only once
        val nokey = V163Edit.apply(e, V163Edit.Cfg(pixabay = false))
        assertEquals(1, nokey.broll.count { it.mode == AutoBroll.MODE }); assertTrue(nokey.broll.none { V163Edit.isOurs(it) })
        // shadow toggle
        assertFalse(V163Edit.apply(e, V163Edit.Cfg(shadow = false)).shadow)
        // a missed clip leaves with its transitions
        val idx = on.broll.indexOfFirst { V163Edit.isOurs(it) }
        val dropped = V163Edit.dropInserts(on, setOf(idx))
        assertEquals(on.broll.size - 1, dropped.broll.size)
        assertTrue(dropped.transitions.none { it.t == on.broll[idx].t && it.kind in V163Edit.IN_KINDS })
    }

    @Test fun cartoonKeepsItsOwnLookButGetsShadow() {
        val e = edl(o = ProOptions(scenes = CartoonShort.ID))
        val on = V163Edit.apply(e, V163Edit.Cfg(pixabay = true))
        assertTrue(on.broll.isEmpty()); assertTrue(on.transitions.isEmpty()); assertTrue(on.shadow)
    }

    @Test fun versionIs163() {
        assertTrue(AppVersion.CODE >= 77); assertTrue(AppVersion.NAME >= "1.63")   // v1.64 moved on (V164SmartTest pins the exact version)
        val g = File("build.gradle").readText(); assertTrue(g.contains("versionCode ${AppVersion.CODE}") && g.contains("versionName '${AppVersion.NAME}'"))
    }
}
