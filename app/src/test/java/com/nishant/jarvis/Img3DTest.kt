package com.nishant.jarvis

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/** v1.11: free image-to-3D ladder helpers (no network) + real free-AI part-list replies through the validator. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class Img3DTest {
    @Test fun quotaAndSkipClassification() {
        // verbatim answers seen from the Spaces on 2026-10-26
        val q = Img3D.classify("You have exceeded your ZeroGPU quota (90s requested vs. 18s left). Try again in 9:45:12. Authenticate with a Hugging Face token for more quota")
        assertTrue(q is Img3D.QuotaError); assertEquals(9 * 3600 + 45 * 60 + 12L, (q as Img3D.QuotaError).waitSec)
        assertTrue(Img3D.classify("The requested GPU duration (270s) is larger than the maximum allowedSubscribe to Hugging Face PRO") is Img3D.SkipError)
        assertTrue(Img3D.classify("NameError") is Img3D.SkipError)
        assertEquals(125L, Img3D.parseWait("Try again in 2:05"))
    }

    @Test fun progressLinesInHinglish() {
        assertEquals("3D model ban raha hai… TRELLIS queue mein 3rd (~40s)", Img3D.progressText("TRELLIS", JSONObject().put("msg", "estimation").put("rank", 2).put("rank_eta", 40.5)))
        assertEquals("3D model ban raha hai… 50%", Img3D.progressText("X", JSONObject().put("msg", "progress").put("progress_data", JSONArray().put(JSONObject().put("index", 6).put("length", 12)))))
        assertEquals("11th", Img3D.ordinal(11)); assertEquals("22nd", Img3D.ordinal(22))
    }

    @Test fun findsTheGlbInNestedOutputs() {
        // TRELLIS-style output: [state, video, {value:{path..glb}}, {path..glb}]
        val out = JSONArray().put(JSONObject.NULL).put(JSONObject().put("video", JSONObject().put("path", "/tmp/a.mp4")))
            .put(JSONObject().put("value", JSONObject().put("path", "/tmp/gradio/x/sample.glb").put("url", "https://s.hf.space/gradio_api/file=/tmp/gradio/x/sample.glb")))
        val f = Img3D.files(out)
        assertEquals(1, f.count { Img3D.isMesh(it) })
        assertTrue(Img3D.LADDER.first().name.startsWith("TRELLIS"))
    }

    @Test fun realFreeAiRepliesValidate() {
        val dir = javaClass.classLoader!!.getResource("aispec") ?: return
        val out = File("build/spec3d").apply { mkdirs() }
        val notes = StringBuilder()
        File(dir.toURI()).listFiles()!!.filter { it.name.endsWith(".txt") }.sorted().forEach { f ->
            val s = try { Spec3D.parse(f.readText()) } catch (e: IllegalArgumentException) { notes.append(f.name).append(": unusable reply (").append(e.message).append(") -> app falls through to the next route\n"); return@forEach }
            val rep = Spec3D.validateAndRepair(s)
            val after = Spec3D.validateAndRepair(s, repair = false)
            assertTrue("${f.name}: ${after.issues}", after.issues.none { it.contains("floats") || it.contains("not symmetric") })
            notes.append(f.name).append(": parts=").append(s.parts.size).append(" ").append(rep.toString()).append('\n')
            File(out, "ai_" + f.name.removeSuffix(".txt") + ".json").writeText(s.json().toString(1))
        }
        File(out, "ai_reports.txt").writeText(notes.toString())
    }
}
