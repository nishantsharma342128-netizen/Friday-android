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
 * Desktop proof of the v1.4 auto-edit decisions: runs the app's own silence detection, retake removal, caption /
 * beat / zoom / layout planning and OverlayPainter + ThumbMaker on a real clip, writing an EDL and the overlay
 * frames for an ffmpeg composite. Run: JARVIS_PROOF=<dir> ./gradlew testDebugUnitTest --tests '*AutoEditProofTest*'
 * <dir> holds raw16k.wav, plan.json (Gemini-format), face.txt ("l t r b"), frames2/ (2 fps stills), emoji/<hex>.png.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class AutoEditProofTest {
    @Test fun renderProof() {
        val dirName = System.getenv("JARVIS_PROOF")
        assumeTrue(dirName != null)
        val dir = File(dirName!!)
        val wav = File(dir, "raw16k.wav").readBytes()
        val pcm = ByteBuffer.wrap(wav, 44, wav.size - 44).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().let { b -> ShortArray(b.remaining()).also { b.get(it) } }
        val totalMs = pcm.size / 16L
        val db = Silence.frameDb(pcm, 16000)
        val speech = Silence.speech(db, Silence.Opts(), totalMs)
        val plan = FridayAi.parsePlan(File(dir, "plan.json").readText())
        val face = File(dir, "face.txt").readText().trim().split(Regex("\\s+")).map { it.toFloat() }.let { NBox(it[0], it[1], it[2], it[3]) }
        val edl = EdlBuilder.build(speech, totalMs, plan, face, EditOptions(music = "loop_lofi"))
        val out = File(dir, "proof").apply { deleteRecursively(); mkdirs() }
        File(out, "edl.json").writeText(EdlBuilder.toJson(edl))
        File(out, "speech.txt").writeText("threshold_db=" + Silence.threshold(db) + "\n" + speech.joinToString("\n") { "${it.s} ${it.e}" } +
            "\nretakes=" + Retakes.find(plan.words).joinToString { "${it.s}-${it.e}" })
        // zoom track (30 fps)
        val zoom = edl.zoom()
        val frames = (edl.outMs * 30 / 1000).toInt()
        File(out, "zoom.txt").writeText((0 until frames).joinToString("\n") { "%.4f".format(zoom.scaleAt(it * 1000L / 30)) })
        // fonts + emoji + auto thumbnail exactly like the app
        val assets = File("src/main/assets")
        val hook = Typeface.createFromFile(File(assets, "fonts/Anton-Regular.ttf"))
        val cap = Typeface.createFromFile(File(assets, "fonts/MontserratAlternates-ExtraBold.ttf"))
        val k = edl.keep
        val at = k[(k.size * 0.35f).toInt().coerceIn(0, k.size - 1)].let { (it.s + it.e) / 2 }
        val still = File(dir, "frames2/f%04d.jpg".format((at / 500 + 1).toInt()))
        val thumb = ThumbMaker.make(BitmapFactory.decodeFile(still.path), edl.hook!!.text, hook, edl.layout)
        FileOutputStream(File(out, "thumb.jpg")).use { thumb.compress(Bitmap.CompressFormat.JPEG, 92, it) }
        val emoji = { e: String, size: Int -> File(dir, "emoji/" + e.codePoints().toArray().joinToString("-") { Integer.toHexString(it) } + ".png").takeIf { it.exists() }?.let {
            Bitmap.createScaledBitmap(BitmapFactory.decodeFile(it.path), size, size, true) } }
        val painter = OverlayPainter(edl, hook, cap, thumb, emoji)
        val bmp = Bitmap.createBitmap(OverlayPainter.W, OverlayPainter.H, Bitmap.Config.ARGB_8888)
        var last: String? = null
        var idx = 0
        val index = StringBuilder()
        for (f in 0 until (edl.outMs * 30 / 1000).toInt()) {
            val t = f * 1000L / 30
            val key = painter.key(t)
            if (key != last) {
                painter.draw(Canvas(bmp), t)
                FileOutputStream(File(out, "ov_%05d.png".format(idx))).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
                index.append(f).append(' ').append(idx).append('\n')
                idx++; last = key
            }
        }
        File(out, "overlays.txt").writeText(index.toString())
        // layout must be face-safe
        check(SafeLayout.isSafe(edl.layout, face)) { "layout not safe" }
        println("PROOF keep=${edl.keep.size} out=${edl.outMs} captions=${edl.captions.size} beats=${edl.beats.size} overlays=$idx layout=${edl.layout}")
    }
}
