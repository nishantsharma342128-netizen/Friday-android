package com.nishant.jarvis

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Typeface
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Desktop proof of the v1.5 PRO engine: runs the app's own decision code (silence, retakes, fillers, word alignment,
 * captions, camera, stickers, cards, B-roll search, transitions, SFX, ducking, loudness), the app's ProPainter (native
 * graphics) and AudioBed mixer on a real clip. ffmpeg stands in only for the phone's media decoders (MediaCodec /
 * MediaMetadataRetriever) and for the final encode. JARVIS_PROOF132=<dir> JARVIS_MODE132=reel|focused
 * (v1.32: Creator Reel = the default style; "focused" re-creates the old default for the side-by-side).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class V132ProofTest {
    private fun pcmOf(f: File): ShortArray { val wav = f.readBytes(); val b = ByteBuffer.wrap(wav, 44, wav.size - 44).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer(); return ShortArray(b.remaining()).also { b.get(it) } }
    private fun sh(vararg cmd: String) { val p = ProcessBuilder(*cmd).redirectErrorStream(true).start(); p.inputStream.readBytes(); p.waitFor() }

    @Test fun render() {
        val dirName = System.getenv("JARVIS_PROOF132"); assumeTrue(dirName != null)
        val mode = System.getenv("JARVIS_MODE132") ?: "reel"
        val dir = File(dirName!!)
        val out = File(dir, mode).apply { deleteRecursively(); mkdirs() }
        val log = StringBuilder()
        // ---- options: default PRO, or mapped from the reference's style profile
        var o = if (mode == "focused") FocusedTrader.options(ProOptions()) else if (mode == "cartoon") CartoonShort.options(ProOptions()) else CreatorReel.options(ProOptions())
        System.getenv("JARVIS_CLIPS")?.split(",")?.filter { it.isNotBlank() }?.let { if (mode != "focused") o = o.copy(myClips = it) }
        System.getenv("JARVIS_CLIPS_CARTOON")?.split(",")?.filter { it.isNotBlank() }?.let { if (mode == "cartoon") o = o.copy(myClips = it) }
        if (mode == "ref") {
            val rd = File(dir, "ref_frames")
            val frames = rd.listFiles()!!.filter { it.name.endsWith(".png") }.sortedBy { it.name }.map { f ->
                val b = BitmapFactory.decodeFile(f.path); val px = IntArray(b.width * b.height); b.getPixels(px, 0, b.width, 0, 0, b.width, b.height); StyleAnalyzer.Frame(b.width, b.height, px) }
            val rpcm = pcmOf(File(dir, "ref16k.wav"))
            val (prof, st) = StyleAnalyzer.analyze(frames, 5f, rpcm, rpcm.size / 16L)
            o = StyleMapper.apply(prof)
            File(out, "profile.json").writeText(prof.toJson().toString(2))
            File(out, "summary.txt").writeText(StyleMapper.summary(prof, o) + "\n" + st + "\n" + o)
            log.append(StyleMapper.summary(prof, o)).append('\n')
        }
        System.getenv("JARVIS_OPTS")?.let { if (it.contains("hormozi")) o = o.copy(capStyle = CapStyle.HORMOZI) }
        // ---- analysis (device: MediaCodec decode + FaceDetector)
        val pcm = pcmOf(File(dir, "raw16k.wav"))
        val totalMs = pcm.size / 16L
        val db = Silence.frameDb(pcm, 16000)
        val speech = Silence.speech(db, Silence.Opts(padMs = o.padMs, minSilenceMs = o.minSilenceMs), totalMs)
        val plan = ProAi.parse(File(dir, "plan.json").readText())
        val face = File(dir, "face.txt").readText().trim().split(Regex("\\s+")).map { it.toFloat() }.let { NBox(it[0], it[1], it[2], it[3]) }
        // same call as EditRunner (VAD phrases from CutAudio, no facing track on the box), then the Studio layer (end card rule)
        val edl = Studio.apply(ProBuilder.build(speech, totalMs, plan, face, o, db, CutAudio.of(pcm), null), StudioEdits.decode(o.studio), "@phonetocode")
        // ---- B-roll (device: StockClient + MediaMetadataRetriever frames; here ffmpeg cuts the frames)
        val bdir = File(out, "broll")
        for ((i, b) in edl.broll.withIndex()) {
            if (b.query.startsWith(CreatorReel.MYCLIP)) {
                // his own clip: same rule as ProEngine.extractFrames(fromStart = true) — 0.3 s in, 15 fps, cover 540x960
                val path = o.myClips[b.query.removePrefix(CreatorReel.MYCLIP).toInt()]
                val fd = File(bdir, i.toString()).apply { mkdirs() }
                sh("ffmpeg", "-v", "error", "-y", "-ss", "0.3", "-i", path, "-t", "%.2f".format(b.dur / 1000f + 0.3f), "-vf",
                    "fps=15,scale=540:960:force_original_aspect_ratio=increase,crop=540:960", "-q:v", "4", File(fd, "f%04d.jpg").path)
                log.append("broll[$i] his clip -> $path\n")
                continue
            }
            val cached = File(dir, "stock/" + b.query.replace(" ", "_") + ".mp4")
            // desktop stand-in for StockClient (Pexels/Mixkit on the phone): a local pool clip per slot, logged as such
            if (!cached.exists()) {
                val pool = File(dir, "stock_pool").listFiles()?.filter { it.name.endsWith(".mp4") }?.sortedBy { it.name } ?: emptyList()
                if (pool.isNotEmpty()) { pool[i % pool.size].copyTo(cached, overwrite = true); log.append("broll[$i] '${b.query}' -> local pool ${pool[i % pool.size].name}\n") }
            }
            if (cached.exists()) {
                val fd = File(bdir, i.toString()).apply { mkdirs() }
                // same start rule as ProEngine.extractFrames (~35% in)
                val pr = ProcessBuilder("ffprobe", "-v", "error", "-show_entries", "format=duration", "-of", "csv=p=0", cached.path).start()
                val total = (pr.inputStream.readBytes().toString(Charsets.UTF_8).trim().toDoubleOrNull() ?: 3.0) * 1000
                val dur = b.dur + 300
                val start = if (total > dur + 1000) (total * 0.35).toLong().coerceIn(500L, (total - dur - 200).toLong()) else 0L
                sh("ffmpeg", "-v", "error", "-y", "-ss", "%.3f".format(start / 1000f), "-i", cached.path, "-t", "%.2f".format(b.dur / 1000f + 0.3f), "-vf",
                    "fps=15,scale=540:960:force_original_aspect_ratio=increase,crop=540:960", "-q:v", "4", File(fd, "f%04d.jpg").path)
            }
        }
        val frames = BrollFrames(bdir, edl.broll)
        // ---- fonts, thumbnail, avatar
        val assets = File("src/main/assets/fonts")
        fun tf(n: String) = Typeface.createFromFile(File(assets, n))
        val fonts = ProFonts(tf("Anton-Regular.ttf"), tf("Poppins-Black.ttf"), tf("Bangers-Regular.ttf"), tf("Poppins-SemiBoldItalic.ttf"), tf("MontserratAlternates-ExtraBold.ttf"), tf("Montserrat-ExtraBold.ttf"))
        val k = edl.keep
        val at = k[(k.size * 0.35f).toInt().coerceIn(0, k.size - 1)].let { (it.s + it.e) / 2 }
        val still = BitmapFactory.decodeFile(File(dir, "frames2/f%04d.jpg".format((at / 500 + 1).toInt())).path)
        val app = org.robolectric.RuntimeEnvironment.getApplication()
        val cartoon = CartoonShort.isOn(o)
        val thumb = if (cartoon) {     // same path as EditRunner.thumbnailFor for the faceless style: presenter + his strongest line
            val ws = edl.pages.flatMap { pg -> pg.words.map { Word(it.text, it.s, it.e) } }
            ThumbMaker.make(CartoonShort.thumbBase(app, edl, fonts), CreatorReel.pickHook(ws, null)?.text ?: HookText.fromWords(ws) ?: "", fonts.anton, SafeLayout.plan(CartoonShort.faceOut()))
        } else ThumbMaker.make(still, edl.hook?.text ?: (plan.base.hook ?: ""), fonts.anton, SafeLayout.plan(face))   // same fallback as EditRunner
        FileOutputStream(File(out, "thumb.jpg")).use { thumb.compress(Bitmap.CompressFormat.JPEG, 92, it) }
        val avatar = if (cartoon) CartoonShort.presenter(app, o) else ProAvatar.crop(still, face)
        val painter = ProPainter(edl, fonts, thumb, avatar) { s, r -> frames.frame(s, r) }
        if (cartoon) { painter.presenter = CartoonShort.presenter(app, o); check(painter.presenter != null) { "presenter asset" } }
        // ---- per-frame camera + overlays
        val cam = edl.camera()
        val n = (edl.outMs * 30 / 1000).toInt()
        File(out, "cam.txt").writeText((0 until n).joinToString("\n") { val c = cam.at(it * 1000L / 30); "%.5f %.5f %.5f".format(c.scale, c.left, c.top) })
        val bmp = Bitmap.createBitmap(ProPainter.W, ProPainter.H, Bitmap.Config.ARGB_8888)
        var last: String? = null; var idx = 0
        val index = StringBuilder()
        val only = System.getenv("JARVIS_ONLY")?.split(",")?.map { it.trim().toLong() }
        for (fr in 0 until n) {
            val t = fr * 1000L / 30
            if (only != null && only.none { kotlin.math.abs(it - t) < 17 }) continue
            val key = painter.key(t)
            if (key != last) {
                painter.draw(Canvas(bmp), t)
                FileOutputStream(File(out, "ov_%05d.png".format(idx))).use { bmp.compress(Bitmap.CompressFormat.PNG, 0, it) }
                index.append(fr).append(' ').append(idx).append('\n'); idx++; last = key
            }
        }
        File(out, "overlays.txt").writeText(index.toString())
        // ---- audio bed: music (device: MediaCodec -> 48k stereo; here ffmpeg decoded the same asset) + SFX + ducking
        val sfx = Sfx.NAMES.associateWith { AudioBed.readWav(File("src/main/assets/sfx/$it.wav").readBytes()).let { (r, ch, s) -> AudioBed.toStereo48k(s, r, ch).let { st -> ShortArray(st.size / 2) { i -> st[2 * i] } } } }
        val map = edl.map
        val vdb = AudioBed.voiceDbOut(db, map)
        var music: ShortArray? = null; var mg = 0f
        if (o.music != null) {
            val raw = File(dir, "music_${o.music}.raw").readBytes()
            val sb = ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer(); music = ShortArray(sb.remaining()).also { sb.get(it) }
            val mono = ShortArray(music.size / 2) { ((music[2 * it] + music[2 * it + 1]) / 2).toShort() }
            mg = AudioBed.musicGain(Loud.lufs(mono, 48000), o.musicLevel)
        }
        val env = Ducking.envelope(vdb, 20, AudioBed.MUSIC_OPEN_DB, 0f, edl.outMs)
        val bed = AudioBed.render(edl.outMs, music, mg, env, sfx, edl.sfx)
        File(out, "bed.wav").writeBytes(AudioBed.wav(bed))
        val vl = AudioBed.keptLufs(pcm, edl.keep)
        val gain = Loud.voiceGainDb(vl)
        val stills = (1..8).mapNotNull { BitmapFactory.decodeFile(File(dir, "frames2/f%04d.jpg".format(it * 15)).path) }.map { b -> IntArray(b.width * b.height).also { b.getPixels(it, 0, b.width, 0, 0, b.width, b.height) } }
        val rgb = if (o.autoBalance) ColorNorm.gains(stills) else floatArrayOf(1f, 1f, 1f)
        File(out, "edl.json").writeText(ProJson.edl(edl, gain, rgb))
        log.append("hookPick: " + CreatorReel.pickHook(edl.pages.flatMap { p -> p.words.map { Word(it.text, it.s, it.e) } }, null) + "\nkeep: " + edl.keep + "\ncut: " + (edl.cut?.let { it.toString().take(1500) } ?: "") + "\nendCard: " + edl.endCard + " hook: " + edl.hook + "\n")
        log.append("PROOF15 mode=$mode keep=${edl.keep.size} speed=${edl.speed} main=${edl.mainMs} out=${edl.outMs} pages=${edl.pages.size} punches=${edl.punches.size} stickers=${edl.stickers.size} cards=${edl.cards.size} broll=${edl.broll.size} sfx=${edl.sfx.size} overlays=$idx voiceLufs=$vl gain=$gain rgb=${rgb.toList()} layout=${edl.layout}\n")
        log.append("pages: " + edl.pages.joinToString(" | ") { p -> p.words.joinToString(" ") { if (it.emph) "*${it.text}*" else it.text } } + "\n")
        log.append("sfx: " + edl.sfx.joinToString { "${it.name}@${it.t}" } + "\nstickers: " + edl.stickers + "\ncards: " + edl.cards + "\nbroll: " + edl.broll + "\n")
        log.append("focus: " + (edl.focus?.summary() ?: "none") + "\n")
        edl.focus?.scenes?.forEach { log.append("  scene ${it.kind} ${it.s}-${it.e} '${it.text}' / '${it.sub}'\n") }
        log.append("keyword pages: " + edl.pages.joinToString(" | ") { FocusDirector.keyText(it) + "/" + FocusDirector.ctxText(it) } + "\n")
        File(out, "focus.txt").writeText(edl.focus?.scenes?.joinToString("\n") { "${it.kind} ${it.s} ${it.e}" } ?: "")
        File(out, "log.txt").writeText(log.toString())
        println(log)
    }
}
