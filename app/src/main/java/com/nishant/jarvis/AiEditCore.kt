package com.nishant.jarvis

import org.json.JSONArray
import org.json.JSONObject

/**
 * v1.47 ✨ AI Photo Edit — PURE parts (no Android): looks + Hinglish parsing, identity-keeping prompts,
 * provider plan, request bodies + response parsers for Gemini (Interactions API + legacy generateContent)
 * and Hugging Face gradio Spaces (FLUX.1 Kontext / Qwen-Image-Edit), offline LUT grade + key light maths.
 */
enum class AiKind { EXPR, CLOTH, LIGHT, FREE }

enum class AiLook(val id: String, val chip: String, val kind: AiKind, val ask: String) {
    SHOCKED("shocked", "😲 Shocked", AiKind.EXPR, "Change only his facial expression to genuinely shocked, like a YouTube reaction thumbnail: eyebrows raised high, eyes wide open, mouth open in surprise."),
    SMILE("smile", "😄 Smile", AiKind.EXPR, "Change only his facial expression to a big, natural, confident smile showing teeth, eyes slightly squinted from smiling."),
    SERIOUS("serious", "😐 Serious", AiKind.EXPR, "Change only his facial expression to serious and focused: mouth closed, steady confident eyes looking at the camera, slight frown."),
    POINTING("pointing", "👉 Pointing", AiKind.EXPR, "Make him point with his index finger toward the empty side of the frame (away from his face), arm and hand natural and anatomically correct with five fingers; his head and face stay where they are."),
    SUIT("suit", "👔 Suit", AiKind.CLOTH, "Change only his clothes to a well-fitted dark navy business suit with a crisp white shirt, no tie."),
    HOODIE("hoodie", "🧥 Hoodie", AiKind.CLOTH, "Change only his clothes to a plain modern black hoodie, no logos, no text."),
    TSHIRT("tshirt", "👕 T-shirt colour", AiKind.CLOTH, "Change only his clothes to a plain crew-neck t-shirt in %s, no logos, no text."),
    PROLIGHT("prolight", "✨ Pro light", AiKind.LIGHT, "Relight the photo like a professional YouTube studio shot: soft key light on his face from the front-left, gentle rim light separating him from the background, balanced exposure, slightly richer colours."),
    FREE("free", "✍️ Apna text", AiKind.FREE, "%s");

    companion object {
        val CHIPS = listOf(SHOCKED, SMILE, SERIOUS, POINTING, SUIT, HOODIE, TSHIRT, PROLIGHT)
        fun byId(id: String?): AiLook? = values().firstOrNull { it.id == id?.trim()?.lowercase() }
    }
}

/** What he asked for, in one edit (looks can combine: "shocked + suit"). */
data class AiAsk(val looks: List<AiLook>, val colour: String? = null, val free: String? = null) {
    val needsInternet: Boolean get() = looks.any { it.kind != AiKind.LIGHT }
    val label: String get() = looks.joinToString(" + ") { if (it == AiLook.TSHIRT && colour != null) "👕 ${colour.replaceFirstChar { c -> c.uppercase() }} T-shirt" else if (it == AiLook.FREE) "✍️ ${free ?: ""}".trim() else it.chip }
}

object AiParse {
    private fun w(vararg s: String) = Regex("(?:^|[^\\p{L}\\p{N}])(?:" + s.joinToString("|") + ")(?:$|[^\\p{L}\\p{N}])")
    private val SHOCK = w("shocked", "shock", "shok", "shockd", "surprised", "surprise", "hairan", "hairaan", "heran", "chauka", "chaunka", "chonka", "muh khula", "munh khula", "omg", "😲", "😱", "🤯")
    private val SMILE = w("smile", "smiling", "smail", "muskura\\w*", "muskan", "hasta", "hasti", "hasta hua", "hansta", "hans\\w*", "hasi", "khush", "happy", "😄", "😁", "🙂")
    private val SERIOUS = w("serious", "seriyas", "sirius", "gambhir", "gambheer", "focused", "attitude", "angry", "gussa", "gusse", "😐", "😠")
    private val POINT = w("pointing", "point", "point karta", "ungli", "ungli se", "ishara", "ishaara", "👉", "☝️")
    private val SUIT = w("suit", "sut", "coat", "blazer", "formal", "formals", "👔")
    private val HOODIE = w("hoodie", "hoody", "hudi", "hoodi", "sweatshirt", "jacket", "🧥")
    private val TEE = w("t-shirt", "tshirt", "t shirt", "tee", "tishirt", "टीशर्ट", "👕")
    private val LIGHT = w("light", "lighting", "lights", "relight", "roshni", "roshani", "pro light", "glow", "studio light", "bright", "brightness", "andhera", "dark hai", "lightning", "✨")
    val COLOURS = linkedMapOf(
        "black" to listOf("black", "kala", "kaala", "kali", "kaali", "kale", "kaale"), "white" to listOf("white", "safed", "safaid"), "red" to listOf("red", "laal", "lal"),
        "navy blue" to listOf("navy", "navy blue"), "blue" to listOf("blue", "neela", "nila", "neeli", "nili", "neele", "nile", "aasmani"), "yellow" to listOf("yellow", "peela", "pila", "peeli", "pili", "peele", "pile"),
        "green" to listOf("green", "hara", "hari", "hare"), "orange" to listOf("orange", "narangi", "santri"), "pink" to listOf("pink", "gulabi"), "teal" to listOf("teal"),
        "purple" to listOf("purple", "baingani", "jamuni"), "grey" to listOf("grey", "gray", "sleti", "slaty"), "maroon" to listOf("maroon", "mehroon"), "brown" to listOf("brown", "bhura"),
        "olive green" to listOf("olive"), "beige" to listOf("beige", "cream", "krim"))

    fun colour(t: String): String? = COLOURS.entries.firstOrNull { (_, ws) -> ws.any { w(Regex.escape(it)).containsMatchIn(t) } }?.key

    /** "photo me expression shocked kar", "kapde suit kar do", "laal tshirt pehna do", "lighting pro kar". Empty looks = nothing recognised. */
    fun ask(raw: String, look: String? = null, colour: String? = null, free: String? = null): AiAsk {
        val t = " " + raw.lowercase().replace('’', '\'') + " "
        val out = LinkedHashSet<AiLook>()
        look?.split(',', '+', ' ')?.mapNotNull { AiLook.byId(it) }?.let { out += it }
        if (SHOCK.containsMatchIn(t)) out += AiLook.SHOCKED
        if (SMILE.containsMatchIn(t)) out += AiLook.SMILE
        if (SERIOUS.containsMatchIn(t)) out += AiLook.SERIOUS
        if (POINT.containsMatchIn(t)) out += AiLook.POINTING
        if (SUIT.containsMatchIn(t)) out += AiLook.SUIT
        if (HOODIE.containsMatchIn(t)) out += AiLook.HOODIE
        val col = colour?.takeIf { it.isNotBlank() } ?: colour(t)
        if (TEE.containsMatchIn(t) || (col != null && Regex("\\b(?:kapde|kapda|kapdon|shirt|pehna|pehna do|pehnao|dress|clothes)\\b").containsMatchIn(t) && AiLook.SUIT !in out && AiLook.HOODIE !in out)) out += AiLook.TSHIRT
        if (LIGHT.containsMatchIn(t)) out += AiLook.PROLIGHT
        // only one expression at a time (the last one named wins over SERIOUS if both, e.g. "serious nahi smile")
        val ex = out.filter { it.kind == AiKind.EXPR && it != AiLook.POINTING }
        if (ex.size > 1) { val keep = ex.maxByOrNull { e -> t.lastIndexOf(" " + e.id) }!!; out.removeAll(ex.filter { it != keep }.toSet()) }
        val fr = free?.trim()?.takeIf { it.isNotBlank() }
        if (fr != null) out += AiLook.FREE
        return AiAsk(out.toList(), if (AiLook.TSHIRT in out) (col ?: "black") else null, fr)
    }
}

object AiPrompt {
    const val KEEP = "Keep the exact same person: same face, same identity, same skin tone, same hairstyle and beard; do not beautify, slim or change his face shape or age. Keep the same pose, camera angle, framing and crop, and the same background. Photorealistic, natural skin texture, sharp focus. No added text, no watermark, no borders."

    fun build(a: AiAsk): String {
        val parts = a.looks.map { l ->
            when (l) {
                AiLook.TSHIRT -> l.ask.format(a.colour ?: "black")
                AiLook.FREE -> (a.free ?: "").trim().trimEnd('.') + "."
                else -> l.ask
            }
        }
        val keepExpr = a.looks.none { it.kind == AiKind.EXPR } && a.looks.any { it.kind == AiKind.CLOTH || it.kind == AiKind.LIGHT }
        val keepClothes = a.looks.none { it.kind == AiKind.CLOTH } && a.looks.any { it.kind == AiKind.EXPR || it.kind == AiKind.LIGHT }
        val extra = listOfNotNull(if (keepExpr) "Keep his facial expression exactly as it is." else null, if (keepClothes) "Keep his clothes exactly as they are." else null)
        return "Edit this photo of a man (a YouTube creator) for a thumbnail. " + (parts + extra).joinToString(" ") + " " + KEEP
    }
}

/** Provider plan: Gemini (his key) → free HF Space (his token if set, else anonymous) → offline grade + honest message. */
enum class AiProv { GEMINI, HF, OFFLINE, KAGGLE }

object AiEditPlan {
    fun of(a: AiAsk, online: Boolean, geminiKey: Boolean, forced: AiProv? = null): List<AiProv> {
        if (forced != null) return if (forced == AiProv.OFFLINE || !online) listOf(AiProv.OFFLINE) else listOf(forced, AiProv.OFFLINE)
        if (!online) return listOf(AiProv.OFFLINE)
        return (if (geminiKey) listOf(AiProv.GEMINI) else emptyList()) + listOf(AiProv.HF, AiProv.OFFLINE)
    }
    /** Supported output aspect ratios (Gemini image models) — nearest to the source keeps the framing. */
    val RATIOS = listOf("1:1", "2:3", "3:2", "3:4", "4:3", "4:5", "5:4", "9:16", "16:9", "21:9")
    fun aspect(w: Int, h: Int): String {
        val r = w.toDouble() / h.coerceAtLeast(1)
        return RATIOS.minByOrNull { val (a, b) = it.split(':').map { s -> s.toDouble() }; kotlin.math.abs(kotlin.math.ln(r / (a / b))) }!!
    }
}

/** Google Gemini image editing ("Nano Banana"). Checked Oct 31 2026 at ai.google.dev/gemini-api/docs/image-generation + /pricing. */
object GeminiEditApi {
    const val BASE = "https://generativelanguage.googleapis.com/v1beta"
    /** Interactions API (GA June 2026, recommended): model id from the docs' "Model selection". */
    val INTERACTION_MODELS = listOf("gemini-nano-banana-2.1")
    /** Legacy generateContent ("remains fully supported"). 2.5-flash-image shuts down Mar 15 2027 → not used. */
    val LEGACY_MODELS = listOf("gemini-3.1-flash-image", "gemini-3.1-flash-lite-image")

    fun interactionsBody(model: String, prompt: String, jpegB64: String, aspect: String): JSONObject = JSONObject()
        .put("model", model)
        .put("input", JSONArray().put(JSONObject().put("type", "text").put("text", prompt))
            .put(JSONObject().put("type", "image").put("mime_type", "image/jpeg").put("data", jpegB64)))
        .put("response_format", JSONObject().put("type", "image").put("mime_type", "image/jpeg").put("aspect_ratio", aspect))
        .put("store", false)

    fun legacyBody(prompt: String, jpegB64: String, aspect: String): JSONObject = JSONObject()
        .put("contents", JSONArray().put(JSONObject().put("role", "user").put("parts", JSONArray()
            .put(JSONObject().put("text", prompt))
            .put(JSONObject().put("inline_data", JSONObject().put("mime_type", "image/jpeg").put("data", jpegB64))))))
        .put("generationConfig", JSONObject().put("responseModalities", JSONArray().put("TEXT").put("IMAGE"))
            .put("imageConfig", JSONObject().put("aspectRatio", aspect)))

    class Out(val b64: String?, val why: String?)

    /** Interactions reply: steps[].type=model_output → content[] {type:image, data}. Tolerant: also outputs[] / output_image. */
    fun parseInteraction(s: String): Out {
        val j = JSONObject(s)
        j.optJSONObject("output_image")?.optString("data")?.takeIf { it.length > 100 }?.let { return Out(it, null) }
        for (key in listOf("steps", "outputs")) {
            val arr = j.optJSONArray(key) ?: continue
            for (i in arr.length() - 1 downTo 0) {
                val st = arr.optJSONObject(i) ?: continue
                if (st.optString("type") == "image" && st.optString("data").length > 100) return Out(st.optString("data"), null)
                if (st.has("type") && st.optString("type") !in setOf("model_output", "image")) continue
                val c = st.optJSONArray("content") ?: continue
                for (k in 0 until c.length()) { val p = c.optJSONObject(k) ?: continue; if (p.optString("type") == "image" && p.optString("data").length > 100) return Out(p.optString("data"), null) }
            }
        }
        val text = textOf(j.optJSONArray("steps"))
        return Out(null, if (j.optString("status") == "failed") "failed" else if (text.isNotBlank()) "no image: " + text.take(120) else "no image in reply")
    }

    private fun textOf(arr: JSONArray?): String {
        if (arr == null) return ""
        val sb = StringBuilder()
        for (i in 0 until arr.length()) { val c = arr.optJSONObject(i)?.optJSONArray("content") ?: continue; for (k in 0 until c.length()) sb.append(c.optJSONObject(k)?.optString("text", "") ?: "") }
        return sb.toString()
    }

    fun parseLegacy(s: String): Out {
        val j = JSONObject(s)
        j.optJSONObject("promptFeedback")?.optString("blockReason")?.takeIf { it.isNotBlank() }?.let { return Out(null, "blocked: $it") }
        val c = j.optJSONArray("candidates")?.optJSONObject(0) ?: return Out(null, "no candidates")
        val parts = c.optJSONObject("content")?.optJSONArray("parts")
        var text = ""
        if (parts != null) for (i in 0 until parts.length()) {
            val p = parts.optJSONObject(i) ?: continue
            val d = p.optJSONObject("inlineData") ?: p.optJSONObject("inline_data")
            if (d != null && d.optString("data").length > 100) return Out(d.optString("data"), null)
            text += p.optString("text", "")
        }
        val fr = c.optString("finishReason")
        return Out(null, if (fr.isNotBlank() && fr != "STOP") "finish: $fr" else if (text.isNotBlank()) "no image: " + text.take(120) else "no image in reply")
    }

    /** HTTP error → short reason + whether trying the next Gemini model makes sense. */
    fun classify(code: Int, body: String): Pair<String, Boolean> {
        val b = body.lowercase()
        return when {
            code == 400 && (b.contains("api key not valid") || b.contains("api_key_invalid")) -> "key galat" to false
            code == 401 || code == 403 -> "key/permission" to false
            code == 429 && (b.contains("free_tier") || b.contains("free tier") || b.contains("limit: 0")) -> "free tier image nahi" to false
            code == 429 -> "limit khatam" to true
            code == 404 -> "model nahi mila" to true
            code == 400 && (b.contains("billing") || b.contains("paid")) -> "billing chahiye" to false
            code >= 500 || code <= 0 -> "server busy" to true
            else -> "error $code" to true
        }
    }
}

/** Free Hugging Face ZeroGPU Spaces, gradio HTTP API (/gradio_api/upload → /gradio_api/call/infer → SSE). Checked from the box Oct 31 2026. */
object GradioEditApi {
    enum class Kind { KONTEXT, QWEN }
    class Space(val id: String, val sub: String, val kind: Kind)
    val SPACES = listOf(
        Space("black-forest-labs/FLUX.1-Kontext-Dev", "black-forest-labs-flux-1-kontext-dev", Kind.KONTEXT),
        Space("multimodalart/Qwen-Image-Edit-Fast", "multimodalart-qwen-image-edit-fast", Kind.QWEN))
    fun base(s: Space) = "https://${s.sub}.hf.space"

    fun file(path: String) = JSONObject().put("path", path).put("orig_name", "photo.jpg").put("mime_type", "image/jpeg").put("meta", JSONObject().put("_type", "gradio.FileData"))
    /** /infer params, as /gradio_api/info lists them: Kontext (input_image, prompt, seed, randomize_seed, guidance_scale 2.5, steps 28); Qwen-Fast (image, prompt, seed, randomize_seed, true_guidance_scale 1.0, num_inference_steps 8, rewrite_prompt). */
    fun callBody(k: Kind, path: String, prompt: String): JSONObject = JSONObject().put("data", when (k) {
        Kind.KONTEXT -> JSONArray().put(file(path)).put(prompt).put(0).put(true).put(2.5).put(28)
        Kind.QWEN -> JSONArray().put(file(path)).put(prompt).put(0).put(true).put(1.0).put(8).put(true)
    })
    fun uploadPath(s: String): String? = try { JSONArray(s).optString(0).takeIf { it.isNotBlank() } } catch (_: Exception) { null }
    fun eventId(s: String): String? = try { JSONObject(s).optString("event_id").takeIf { it.isNotBlank() } } catch (_: Exception) { null }

    class Sse(val url: String?, val error: String?)
    /** Reads the SSE text of /gradio_api/call/infer/{id}: "event: complete" + "data: [{path,url…}, seed]" or "event: error". */
    fun parseSse(text: String): Sse {
        var ev: String? = null
        for (raw in text.lines()) {
            val line = raw.trim()
            if (line.startsWith("event:")) ev = line.substringAfter("event:").trim()
            else if (line.startsWith("data:")) {
                val d = line.substringAfter("data:").trim()
                when (ev) {
                    "complete" -> return try {
                        val first = JSONArray(d).get(0)
                        val o = first as? JSONObject ?: (first as? JSONArray)?.optJSONObject(0)
                        Sse(o?.optString("url")?.takeIf { it.startsWith("http") }, if (o == null) "no file" else null)
                    } catch (_: Exception) { Sse(null, "bad reply") }
                    "error" -> return Sse(null, if (d == "null" || d.isBlank()) "space error" else try { JSONObject(d).optString("error", d) } catch (_: Exception) { d }.take(200))
                }
            }
        }
        return Sse(null, "no result")
    }
    fun isQuota(err: String?) = err != null && Regex("(?i)quota|gpu (?:time|limit)|exceeded|too many|rate limit").containsMatchIn(err)
}

/** Offline "pro light": the app's own colour grade LUT (assets/lut/<grade>.lut, 33³) + a soft key light on the face + vignette. Pure on ARGB ints. */
object AiEditLocal {
    class Lut(val n: Int, val rgb: ByteArray) {
        companion object { fun of(bytes: ByteArray): Lut? { val n = bytes.getOrNull(0)?.toInt()?.and(255) ?: return null; return if (n >= 2 && bytes.size >= 1 + n * n * n * 3) Lut(n, bytes) else null } }
        private fun at(r: Int, g: Int, b: Int, c: Int) = rgb[1 + ((b * n + g) * n + r) * 3 + c].toInt() and 255
        /** trilinear lookup, 0..255 in and out */
        fun map(r: Int, g: Int, b: Int): Int {
            val s = (n - 1) / 255f
            val fr = r * s; val fg = g * s; val fb = b * s
            val r0 = fr.toInt().coerceAtMost(n - 2); val g0 = fg.toInt().coerceAtMost(n - 2); val b0 = fb.toInt().coerceAtMost(n - 2)
            val dr = fr - r0; val dg = fg - g0; val db = fb - b0
            var out = 0
            for (c in 0..2) {
                fun l(a: Int, bb: Int, cc: Int) = at(r0 + a, g0 + bb, b0 + cc, c).toFloat()
                val c00 = l(0, 0, 0) * (1 - dr) + l(1, 0, 0) * dr; val c10 = l(0, 1, 0) * (1 - dr) + l(1, 1, 0) * dr
                val c01 = l(0, 0, 1) * (1 - dr) + l(1, 0, 1) * dr; val c11 = l(0, 1, 1) * (1 - dr) + l(1, 1, 1) * dr
                val v = ((c00 * (1 - dg) + c10 * dg) * (1 - db) + (c01 * (1 - dg) + c11 * dg) * db).toInt().coerceIn(0, 255)
                out = out or (v shl (16 - 8 * c))
            }
            return out
        }
    }

    /** px: ARGB, w*h. face: normalised box or null (centre-top guess). Returns a new array. */
    fun relight(px: IntArray, w: Int, h: Int, face: TBox?, lut: Lut?, strength: Float = 1f): IntArray {
        val f = face ?: TBox(0.3f, 0.2f, 0.7f, 0.5f)
        val cx = (f.l + f.r) / 2 * w; val cy = (f.t + f.b) / 2 * h
        val rad = maxOf((f.r - f.l) * w, (f.b - f.t) * h) * 1.6f
        val diag = kotlin.math.sqrt((w * w + h * h).toFloat()) / 2
        val out = IntArray(px.size)
        for (y in 0 until h) for (x in 0 until w) {
            val i = y * w + x; val p = px[i]
            var r = (p shr 16) and 255; var g = (p shr 8) and 255; var b = p and 255
            if (lut != null) { val m = lut.map(r, g, b); r = (m shr 16) and 255; g = (m shr 8) and 255; b = m and 255 }
            // gentle S-curve contrast + saturation
            val l = 0.299f * r + 0.587f * g + 0.114f * b
            fun sat(c: Int) = (l + (c - l) * (1 + 0.12f * strength))
            fun curve(v: Float): Float { val n = (v / 255f).coerceIn(0f, 1f); val s = n + 0.10f * strength * kotlin.math.sin((n - 0.5f) * 2 * Math.PI.toFloat()) / 2; return s * 255f }
            var rf = curve(sat(r)); var gf = curve(sat(g)); var bf = curve(sat(b))
            // key light on the face (warm, soft falloff) + vignette at the edges
            val dx = x - cx; val dy = y - cy
            val d = kotlin.math.sqrt(dx * dx + dy * dy)
            val key = (1f - (d / rad)).coerceIn(0f, 1f).let { it * it } * 0.16f * strength
            val vig = ((d / diag) - 0.55f).coerceAtLeast(0f) * 0.55f * strength
            rf *= (1 + key * 1.05f); gf *= (1 + key * 0.95f); bf *= (1 + key * 0.80f)   // warm gain (keeps colour, no grey wash)
            rf *= (1 - vig); gf *= (1 - vig); bf *= (1 - vig)
            out[i] = (p and 0xFF000000.toInt()) or (rf.toInt().coerceIn(0, 255) shl 16) or (gf.toInt().coerceIn(0, 255) shl 8) or bf.toInt().coerceIn(0, 255)
        }
        return out
    }
}

/** Short spoken Hinglish results. */
object AiEditSay {
    fun done(a: AiAsk, via: AiProv, ms: Long) = "✅ Photo edit ho gaya (${a.label}) — ${when (via) { AiProv.GEMINI -> "Gemini"; AiProv.HF -> "free HF AI"; AiProv.OFFLINE -> "offline"; AiProv.KAGGLE -> "Kaggle GPU" }}, ${ms / 1000}s. Thumbnail A/B/C mein laga diya, before/after dekh lo."
    const val OFFLINE_NEEDS = "📴 Expression aur kapde badalne ke liye internet + AI chahiye (Gemini key ya free HF). Abhi offline pro light + colour laga diya."
    const val ALL_FAILED = "⚠️ AI edit abhi nahi hua (Gemini aur free HF dono ne mana kiya). Offline pro light + colour laga diya; thodi der baad fir bolo."
    const val NO_PHOTO = "📷 Koi photo nahi mili. Pehle 'is video ka thumbnail bana' bolo ya photo share karke 'AI Photo Edit' chuno."
    const val NOTHING = "Kya badlun? Bolo: shocked / smile / serious / pointing, suit / hoodie / laal t-shirt, ya pro light."
    fun hfQuota(token: Boolean) = if (token) "HF ka free GPU quota aaj ka khatam (free account ~5 min/din)." else "HF free quota khatam (bina token ~2 min/din). Settings mein free HF token daal do, ~5 min/din milega."
    const val GEMINI_PAID = "Gemini image edit free tier mein nahi milta (Google ne free tier pe image output band rakha hai) — billing on karoge tabhi chalega, ~₹3 per edit."
}
