package com.nishant.jarvis

import org.junit.Assume.assumeTrue
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * v1.23 box-side harness (opt-in): JARVIS_V123_BOX=<dir> made by samples/v123_box_harness.py (3 real clips generated with ffmpeg,
 * their 2 fps 160 px rgb24 frames, 16 kHz mono audio, a 120 BPM music bed). Runs the app's own analysis → scene cuts → scores →
 * near-dup removal → beat detection → EDL code and writes <dir>/edl.txt for the ffmpeg renderer (a desktop stand-in for Media3).
 */
class V123BoxHarnessTest {
    @Test fun buildEdlFromRealClips() {
        val dir = System.getenv("JARVIS_V123_BOX")?.let { File(it) }
        assumeTrue("set JARVIS_V123_BOX to run", dir != null && File(dir, "manifest.txt").exists())
        dir!!
        val clips = ArrayList<MClip>(); val analyses = ArrayList<Pair<List<MFrame>, MAudio?>>()
        val log = StringBuilder()
        for (line in File(dir, "manifest.txt").readLines().filter { it.isNotBlank() && !it.startsWith("#") }) {
            // id|name|durMs|w|h|frameW|frameH|fps
            val p = line.split("|")
            val id = p[0].toInt(); val dur = p[2].toLong(); val fw = p[5].toInt(); val fh = p[6].toInt(); val fps = p[7].toFloat()
            val c = MClip(id, p[1], p[1], dur, false, p[3].toInt(), p[4].toInt()); clips.add(c)
            val raw = File(dir, "clip$id.rgb").readBytes(); val n = raw.size / (fw * fh * 3)
            val frames = ArrayList<MFrame>(); var prev: IntArray? = null
            for (k in 0 until n) {
                val px = IntArray(fw * fh) { i -> val o = (k * fw * fh + i) * 3; (0xFF shl 24) or ((raw[o].toInt() and 255) shl 16) or ((raw[o + 1].toInt() and 255) shl 8) or (raw[o + 2].toInt() and 255) }
                frames.add(MFeatures.of(((k + 0.5f) * 1000 / fps).toLong(), fw, fh, px, prev)); prev = px
            }
            val pcmB = File(dir, "clip$id.s16").readBytes()
            val pcm = ShortArray(pcmB.size / 2).also { ByteBuffer.wrap(pcmB).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(it) }
            val au = if (pcm.isEmpty()) null else MAudio.of(pcm)
            analyses.add(frames to au)
            log.append("clip $id ${p[1]}: ${frames.size} frames, cuts at ${MSceneCut.cuts(frames).map { frames[it].tMs }}, speech ${"%.2f".format(au?.speech?.count { it }?.toFloat()?.div(au.speech.size) ?: 0f)}\n")
        }
        val segs = clips.flatMapIndexed { i, c -> MScore.segments(c.id, analyses[i].first, analyses[i].second, c.durMs) }
        val kept = MScore.dedupe(segs)
        log.append("segments ${segs.size}, after near-dup removal ${kept.size}\n")
        for (s in kept.sortedByDescending { it.score }) log.append("  scene ${s.key} ${s.s}-${s.e} score ${"%.2f".format(s.score)} (${s.why()})\n")
        val mb = File(dir, "music.s16").readBytes()
        val music = ShortArray(mb.size / 2).also { ByteBuffer.wrap(mb).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(it) }
        val beat = MBeats.detect(music, 16000)
        log.append("music: ${"%.1f".format(beat.bpm)} BPM, ${beat.beats.size} beats\n")
        assertEquals(120f, beat.bpm, 3f)
        val type = System.getenv("JARVIS_V123_TYPE")?.let { MType.valueOf(it) } ?: MType.BEAT_SYNC
        val edl = MPlan.build(clips, kept, MParams(type = type, targetMs = 12_000, hook = "PHONE SE EDIT 🔥", sfx = true), null,
            MBeats.extend(beat.beats, beat.bpm, 120_000), clips.indices.associate { clips[it].id to (analyses[it].second?.speechSpans() ?: emptyList()) })
        assertTrue(edl.shots.isNotEmpty()); assertTrue(edl.outMs in 9_000..12_000)
        log.append("EDL ${edl.summary()}\n")
        val out = StringBuilder("# type|outMs|w|h|music|tone\n${edl.type}|${edl.outMs}|${edl.size.first}|${edl.size.second}|${edl.music}|${edl.tone}\n")
        for (s in edl.shots) out.append("shot|${s.clip}|${s.srcS}|${s.srcE}|${s.speed}|${s.outS}|${s.outE}|${s.transIn}|${s.zoom}|${s.sourceAudio}\n")
        for (t in edl.texts) out.append("text|${t.s}|${t.e}|${t.y}|${t.kind}|${t.text}\n")
        for (x in edl.sfx) out.append("sfx|${x.t}|${x.name}|${x.gainDb}\n")
        File(dir, "edl.txt").writeText(out.toString())
        File(dir, "analysis_log.txt").writeText(log.toString())
        println(log)
    }
}
