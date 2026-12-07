package com.nishant.jarvis

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** v1.47 ✨ AI Photo Edit — pure parts: Hinglish → looks, identity-keeping prompts, provider plan, request/response formats, offline grade. */
@org.junit.runner.RunWith(org.robolectric.RobolectricTestRunner::class)
@org.robolectric.annotation.Config(sdk = [34])
class AiEditCoreTest {
    private fun ids(s: String) = AiParse.ask(s).looks.map { it.id }

    @Test fun hinglishToLooks() {
        assertEquals(listOf("shocked"), ids("photo me expression shocked kar"))
        assertEquals(listOf("suit"), ids("kapde suit kar do"))
        assertEquals(listOf("smile"), ids("photo mein smile wala face kar do"))
        assertEquals(listOf("serious"), ids("thumbnail me chehra serious kar do"))
        assertEquals(listOf("pointing"), ids("photo me ungli se ishara karta hua bana do"))
        assertEquals(listOf("hoodie"), ids("hoodie pehna do photo me"))
        assertEquals(listOf("prolight"), ids("photo ki lighting pro kar do"))
        AiParse.ask("laal t-shirt pehna do").let { assertEquals(listOf(AiLook.TSHIRT), it.looks); assertEquals("red", it.colour) }
        AiParse.ask("kapde neele kar do").let { assertEquals(listOf(AiLook.TSHIRT), it.looks) }
        AiParse.ask("kapde kale kar do").let { assertEquals(listOf(AiLook.TSHIRT), it.looks) }
        AiParse.ask("shocked face aur suit pehna do").let { assertEquals(setOf(AiLook.SHOCKED, AiLook.SUIT), it.looks.toSet()); assertTrue(it.needsInternet) }
        assertEquals(listOf("smile"), ids("serious nahi smile kar do"))
        assertFalse(AiParse.ask("photo ki lighting pro kar do").needsInternet)
        AiParse.ask("x", look = "tshirt", colour = "teal").let { assertEquals("teal", it.colour); assertTrue(it.label.contains("Teal")) }
        AiParse.ask("x", free = "chashma laga do").let { assertEquals(listOf(AiLook.FREE), it.looks) }
        assertTrue(AiParse.ask("aaj mausam kaisa hai").looks.isEmpty())
        assertEquals(8, AiLook.CHIPS.size)
    }

    @Test fun promptsKeepHisFaceAndFraming() {
        for (l in AiLook.CHIPS) {
            val p = AiPrompt.build(AiAsk(listOf(l), if (l == AiLook.TSHIRT) "red" else null))
            for (must in listOf("same face", "same identity", "same pose", "framing", "same background", "Photorealistic", "No added text")) assertTrue("$l: $must", p.contains(must))
            assertFalse("$l: placeholder left", p.contains("%s"))
        }
        val cloth = AiPrompt.build(AiParse.ask("kapde suit kar do"))
        assertTrue(cloth.contains("navy business suit") && cloth.contains("Keep his facial expression exactly"))
        val expr = AiPrompt.build(AiParse.ask("photo me expression shocked kar"))
        assertTrue(expr.contains("shocked") && expr.contains("Keep his clothes exactly"))
        assertTrue(AiPrompt.build(AiParse.ask("laal t-shirt pehna do")).contains("t-shirt in red"))
        assertTrue(AiPrompt.build(AiAsk(listOf(AiLook.FREE), free = "add black sunglasses")).contains("add black sunglasses."))
    }

    @Test fun planAndAspect() {
        val a = AiParse.ask("photo me expression shocked kar")
        assertEquals(listOf(AiProv.GEMINI, AiProv.HF, AiProv.OFFLINE), AiEditPlan.of(a, online = true, geminiKey = true))
        assertEquals(listOf(AiProv.HF, AiProv.OFFLINE), AiEditPlan.of(a, online = true, geminiKey = false))
        assertEquals(listOf(AiProv.OFFLINE), AiEditPlan.of(a, online = false, geminiKey = true))
        assertEquals(listOf(AiProv.HF, AiProv.OFFLINE), AiEditPlan.of(a, true, true, forced = AiProv.HF))
        assertEquals("9:16", AiEditPlan.aspect(480, 854)); assertEquals("16:9", AiEditPlan.aspect(1280, 720)); assertEquals("4:5", AiEditPlan.aspect(1080, 1350)); assertEquals("3:4", AiEditPlan.aspect(3000, 4000))
    }

    @Test fun geminiRequestBodiesMatchTheDocs() {
        val i = GeminiEditApi.interactionsBody("gemini-nano-banana-2.1", "P", "QUJD", "9:16")
        assertEquals("gemini-nano-banana-2.1", i.getString("model"))
        val inp = i.getJSONArray("input")
        assertEquals("text", inp.getJSONObject(0).getString("type")); assertEquals("P", inp.getJSONObject(0).getString("text"))
        assertEquals("image", inp.getJSONObject(1).getString("type")); assertEquals("image/jpeg", inp.getJSONObject(1).getString("mime_type")); assertEquals("QUJD", inp.getJSONObject(1).getString("data"))
        assertEquals("image", i.getJSONObject("response_format").getString("type")); assertEquals("9:16", i.getJSONObject("response_format").getString("aspect_ratio"))
        assertEquals(false, i.getBoolean("store"))
        val g = GeminiEditApi.legacyBody("P", "QUJD", "16:9")
        val parts = g.getJSONArray("contents").getJSONObject(0).getJSONArray("parts")
        assertEquals("P", parts.getJSONObject(0).getString("text")); assertEquals("QUJD", parts.getJSONObject(1).getJSONObject("inline_data").getString("data"))
        assertEquals("IMAGE", g.getJSONObject("generationConfig").getJSONArray("responseModalities").getString(1))
        assertEquals("16:9", g.getJSONObject("generationConfig").getJSONObject("imageConfig").getString("aspectRatio"))
    }

    @Test fun geminiRepliesParse() {
        val img = "A".repeat(400)
        val inter = """{"id":"int_1","status":"completed","steps":[{"type":"model_output","status":"done","content":[{"type":"text","text":"Here"},{"type":"image","mime_type":"image/jpeg","data":"$img"}]}]}"""
        assertEquals(img, GeminiEditApi.parseInteraction(inter).b64)
        assertEquals(img, GeminiEditApi.parseInteraction("""{"output_image":{"data":"$img"}}""").b64)
        assertTrue(GeminiEditApi.parseInteraction("""{"status":"completed","steps":[{"type":"model_output","content":[{"type":"text","text":"I can't edit this"}]}]}""").why!!.startsWith("no image"))
        val leg = """{"candidates":[{"content":{"parts":[{"text":"ok"},{"inlineData":{"mimeType":"image/png","data":"$img"}}]},"finishReason":"STOP"}]}"""
        assertEquals(img, GeminiEditApi.parseLegacy(leg).b64)
        assertEquals("finish: IMAGE_SAFETY", GeminiEditApi.parseLegacy("""{"candidates":[{"content":{"parts":[]},"finishReason":"IMAGE_SAFETY"}]}""").why)
        assertEquals("blocked: OTHER", GeminiEditApi.parseLegacy("""{"promptFeedback":{"blockReason":"OTHER"}}""").why)
        val free = """{"error":{"code":429,"message":"Quota exceeded for metric: generativelanguage.googleapis.com/generate_content_free_tier_requests, limit: 0, model: gemini-nano-banana-2.1","status":"RESOURCE_EXHAUSTED"}}"""
        assertEquals("free tier image nahi" to false, GeminiEditApi.classify(429, free))
        assertEquals(false, GeminiEditApi.classify(400, """{"error":{"message":"API key not valid. Please pass a valid API key."}}""").second)
        assertEquals(true, GeminiEditApi.classify(404, "not found").second)
        assertEquals(true, GeminiEditApi.classify(503, "overloaded").second)
    }

    @Test fun gradioFormatsAsTheLiveSpacesList() {
        // /gradio_api/info of the live Spaces (Oct 31 2026): Kontext /infer has 6 inputs, Qwen-Image-Edit-Fast 7
        val k = GradioEditApi.callBody(GradioEditApi.Kind.KONTEXT, "/tmp/gradio/x/photo.jpg", "P").getJSONArray("data")
        assertEquals(6, k.length()); assertEquals("/tmp/gradio/x/photo.jpg", k.getJSONObject(0).getString("path")); assertEquals("gradio.FileData", k.getJSONObject(0).getJSONObject("meta").getString("_type"))
        assertEquals("P", k.getString(1)); assertEquals(28, k.getInt(5))
        assertEquals(7, GradioEditApi.callBody(GradioEditApi.Kind.QWEN, "p", "P").getJSONArray("data").length())
        assertEquals("/tmp/gradio/963a/frame.jpg", GradioEditApi.uploadPath("""["/tmp/gradio/963a/frame.jpg"]"""))
        assertEquals("077b96a8dfc645fda6466d3cf372ad6b", GradioEditApi.eventId("""{"event_id":"077b96a8dfc645fda6466d3cf372ad6b"}"""))
        // the SSE the real FLUX.1 Kontext Space sent from the box (trimmed path)
        val sse = "event: heartbeat\ndata: null\n\nevent: complete\ndata: [{\"path\": \"/tmp/gradio/c01/image.webp\", \"url\": \"https://black-forest-labs-flux-1-kontext-dev.hf.space/gradio_api/file=/tmp/gradio/c01/image.webp\", \"size\": null, \"orig_name\": \"image.webp\", \"mime_type\": null, \"is_stream\": false, \"meta\": {\"_type\": \"gradio.FileData\"}}, 121080]\n"
        assertEquals("https://black-forest-labs-flux-1-kontext-dev.hf.space/gradio_api/file=/tmp/gradio/c01/image.webp", GradioEditApi.parseSse(sse).url)
        GradioEditApi.parseSse("event: error\ndata: null\n").let { assertNull(it.url); assertEquals("space error", it.error) }
        val q = GradioEditApi.parseSse("event: error\ndata: {\"error\": \"You have exceeded your free GPU quota (75s requested vs. 0s left). Try again in 21:13:04\"}\n")
        assertTrue(GradioEditApi.isQuota(q.error)); assertFalse(GradioEditApi.isQuota("space error"))
        assertEquals(2, GradioEditApi.SPACES.size)
    }

    @Test fun offlineGradeUsesTheLutAndLightsTheFace() {
        val n = 3; val id = ByteArray(1 + n * n * n * 3); id[0] = n.toByte()
        for (b in 0 until n) for (g in 0 until n) for (r in 0 until n) { val i = 1 + ((b * n + g) * n + r) * 3; id[i] = (r * 255 / (n - 1)).toByte(); id[i + 1] = (g * 255 / (n - 1)).toByte(); id[i + 2] = (b * 255 / (n - 1)).toByte() }
        val lut = AiEditLocal.Lut.of(id)!!
        val m = lut.map(0x80, 0x60, 0x40)
        for ((sh, want) in listOf(16 to 0x80, 8 to 0x60, 0 to 0x40)) assertTrue("identity LUT ch$sh", kotlin.math.abs(((m shr sh) and 255) - want) <= 1)
        val real = java.io.File("src/main/assets/lut/clean.lut").takeIf { it.exists() }?.readBytes()?.let { AiEditLocal.Lut.of(it) }
        assertNotNull("app's own clean LUT parses", real)
        val w = 60; val h = 100; val px = IntArray(w * h) { 0xFF707070.toInt() }
        val out = AiEditLocal.relight(px, w, h, TBox(0.35f, 0.2f, 0.65f, 0.4f), real)
        fun lum(p: Int) = ((p shr 16) and 255) + ((p shr 8) and 255) + (p and 255)
        assertTrue("face brighter than corner", lum(out[30 * w + 30]) > lum(out[0]) + 30)
        assertTrue("alpha kept", out.all { (it ushr 24) == 0xFF })
    }
}
