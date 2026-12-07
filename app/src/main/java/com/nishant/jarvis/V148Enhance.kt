@file:androidx.annotation.OptIn(markerClass = [androidx.media3.common.util.UnstableApi::class])

package com.nishant.jarvis

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.opengl.GLES20
import androidx.media3.common.Effect
import androidx.media3.common.VideoFrameProcessingException
import androidx.media3.common.util.GlProgram
import androidx.media3.common.util.GlUtil
import androidx.media3.common.util.Size
import androidx.media3.effect.BaseGlShaderProgram
import androidx.media3.effect.GlEffect
import androidx.media3.effect.SingleColorLut
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * v1.48 FRIDAY Video Enhancer + full colour grading (offline, no new deps). Settings live in ProOptions.enhance (JSON)
 * so the Studio, the preview and the export all read the same thing. [Settings.on] = false means "no enhance" — the
 * export is then byte-for-byte the v1.47 graph.
 *
 * Colour (look, exposure, contrast, highlights, shadows, saturation, temperature, tint, HSL, curves, his own .cube LUT)
 * is baked into ONE 33^3 LUT by [V148Grade] and applied at export through Media3 SingleColorLut (the proven Grades
 * path); sharpen + denoise are one small GL shader ([DetailEffect]). Per-clip overrides ([Settings.clips], keyed by the
 * clip's SOURCE start ms, like StudioEdits) are applied per EditedMediaItem at export.
 */
object V148Enhance {
    data class Settings(
        val on: Boolean = false,
        val auto: Boolean = true,
        /** Exposure (-1..1 = ±1.5 stops). Named brightness for the v1.48 contract. */
        val brightness: Float = 0f,
        val contrast: Float = 0f,
        val saturation: Float = 0f,
        /** Temperature: + warm, - cool. */
        val warmth: Float = 0f,
        val sharpen: Float = 0f,
        val denoise: Float = 0f,
        /** Not available: Media3 has no stabiliser effect; kept so old JSON round-trips. */
        val stabilise: Boolean = false,
        val highlights: Float = 0f,
        val shadows: Float = 0f,
        /** + magenta, - green. */
        val tint: Float = 0f,
        /** 8 bands (Red, Orange, Yellow, Green, Aqua, Blue, Purple, Magenta) x (hue, sat, lum), -1..1. Empty = untouched. */
        val hsl: List<Float> = emptyList(),
        /** "m" master, "r","g","b" -> x0,y0,x1,y1,… (0..1). Empty / straight = untouched. */
        val curves: Map<String, List<Float>> = emptyMap(),
        val look: String? = null,
        val lookAmount: Float = 1f,
        /** His imported .cube (copied into app storage) + its name and strength. */
        val lutPath: String? = null,
        val lutName: String? = null,
        val lutAmount: Float = 1f,
        /** Auto numbers already measured from his frames (else the export measures them). */
        val analysed: Boolean = false,
        /** Per-clip overrides: clip SOURCE start ms -> that clip's own settings ("Sirf ye clip"). */
        val clips: Map<Long, Settings> = emptyMap(),
    ) {
        fun encode(): String = json().toString()

        fun json(): JSONObject = JSONObject().put("on", on).put("auto", auto).put("b", d(brightness)).put("c", d(contrast))
            .put("s", d(saturation)).put("w", d(warmth)).put("sh", d(sharpen)).put("dn", d(denoise)).put("stab", stabilise).also { j ->
                if (highlights != 0f) j.put("hi", d(highlights)); if (shadows != 0f) j.put("sd", d(shadows)); if (tint != 0f) j.put("tn", d(tint))
                if (hsl.any { it != 0f }) j.put("hsl", JSONArray(hsl.map { d(it) }))
                val cv = curves.filterValues { !V148Grade.isIdentityCurve(it) }
                if (cv.isNotEmpty()) j.put("cv", JSONObject().also { o -> cv.forEach { (k, v) -> o.put(k, JSONArray(v.map { d(it) })) } })
                look?.let { j.put("look", it) }; if (lookAmount != 1f) j.put("la", d(lookAmount))
                lutPath?.let { j.put("lp", it) }; lutName?.let { j.put("ln", it) }; if (lutAmount != 1f) j.put("ls", d(lutAmount))
                if (analysed) j.put("an", true)
                if (clips.isNotEmpty()) j.put("clips", JSONObject().also { o -> clips.forEach { (k, v) -> o.put(k.toString(), v.copy(clips = emptyMap()).json()) } })
            }

        /** Colour part only (for the LUT) — no detail, no clips. */
        fun params(): V148Grade.Params = V148Grade.Params(
            exp = brightness, con = contrast, hi = highlights, sh = shadows, sat = saturation, temp = warmth, tint = tint,
            hsl = hsl, curves = curves, look = look, lookAmt = lookAmount, user = lutPath?.let { loadCube(it) }, userAmt = lutAmount)

        val hasColour: Boolean get() = on && !params().neutral
        val hasDetail: Boolean get() = on && (sharpen > 0.01f || denoise > 0.01f)
        /** Anything for the export to do (this or any clip). */
        val active: Boolean get() = on && (hasColour || hasDetail || clips.values.any { it.on && (it.hasColour || it.hasDetail) })

        /** Settings for a clip whose source span is [s, e): its own override if one was set inside it, else the whole-video one. */
        fun forSpan(s: Long, e: Long): Settings = clips.entries.firstOrNull { it.key >= s - 50 && it.key < e }?.value?.copy(clips = emptyMap()) ?: copy(clips = emptyMap())
        fun withClip(srcStart: Long, c: Settings?): Settings = copy(clips = if (c == null) clips - srcStart else clips + (srcStart to c.copy(clips = emptyMap())))

        companion object {
            private fun d(f: Float) = (f * 1000f).roundToInt() / 1000.0
            fun decode(s: String?): Settings = try {
                if (s.isNullOrBlank()) Settings() else from(JSONObject(s))
            } catch (_: Throwable) { Settings() }

            fun from(j: JSONObject): Settings {
                fun f(k: String, def: Double = 0.0) = j.optDouble(k, def).toFloat().let { if (it.isNaN()) def.toFloat() else it }
                fun floats(a: JSONArray?) = if (a == null) emptyList() else List(a.length()) { a.optDouble(it, 0.0).toFloat() }
                val cv = j.optJSONObject("cv")?.let { o -> o.keys().asSequence().associateWith { floats(o.optJSONArray(it)) } } ?: emptyMap()
                val clips = j.optJSONObject("clips")?.let { o -> o.keys().asSequence().mapNotNull { k -> k.toLongOrNull()?.let { ms -> o.optJSONObject(k)?.let { ms to from(it).copy(clips = emptyMap()) } } }.toMap() } ?: emptyMap()
                return Settings(j.optBoolean("on", false), j.optBoolean("auto", true), f("b"), f("c"), f("s"), f("w"), f("sh"), f("dn"), j.optBoolean("stab", false),
                    highlights = f("hi"), shadows = f("sd"), tint = f("tn"), hsl = floats(j.optJSONArray("hsl")), curves = cv,
                    look = j.optString("look", "").ifBlank { null }, lookAmount = f("la", 1.0),
                    lutPath = j.optString("lp", "").ifBlank { null }, lutName = j.optString("ln", "").ifBlank { null }, lutAmount = f("ls", 1.0),
                    analysed = j.optBoolean("an", false), clips = clips)
            }
        }
    }

    /** One-tap "Auto enhance" defaults (before frame analysis). */
    val AUTO = Settings(on = true, auto = true, brightness = 0.06f, contrast = 0.12f, saturation = 0.12f, warmth = 0.08f, sharpen = 0.35f, denoise = 0.25f)

    /** Auto enhance measured from his frames (keeps his look / LUT / HSL / curves / clips). */
    fun autoFrom(base: Settings, frames: List<IntArray>): Settings {
        val a = V148Grade.autoFrom(frames)
        return base.copy(on = true, auto = true, analysed = true, brightness = a.exp, contrast = a.con, highlights = a.hi, shadows = a.sh,
            saturation = a.sat, warmth = a.temp, tint = a.tint, sharpen = a.sharpen, denoise = a.denoise)
    }
    fun autoFromBitmaps(base: Settings, frames: List<Bitmap>): Settings = autoFrom(base, frames.map { pixels(it) })

    /** Export side: ProOptions.enhance + the 5 white-balance frames ProEngine already pulled → final settings, or null = off (v1.47 graph). */
    fun resolve(json: String?, frames: List<Bitmap>): Settings? {
        val s = Settings.decode(json)
        if (!s.on) return null
        val r = if (s.auto && !s.analysed && frames.isNotEmpty()) try { autoFromBitmaps(s, frames) } catch (_: Throwable) { s } else s
        return r.takeIf { it.active }
    }

    // ------------------------------------------------------------------ LUT bake (cached)
    private val tables = object : LinkedHashMap<String, FloatArray>(8, 0.75f, true) { override fun removeEldestEntry(e: MutableMap.MutableEntry<String, FloatArray>?) = size > 6 }
    private val cubes = HashMap<String, Pair<Long, V148Grade.CubeLut?>>()

    fun loadCube(path: String): V148Grade.CubeLut? = synchronized(cubes) {
        val f = File(path); val stamp = if (f.exists()) f.lastModified() xor f.length() else -1L
        cubes[path]?.takeIf { it.first == stamp }?.second ?: (try { if (stamp == -1L) null else V148Grade.parseCube(f.readText()) } catch (_: Throwable) { null }).also { cubes[path] = stamp to it }
    }

    /** The colour of [s] as a red-fastest n^3 table (cached by the colour settings). */
    fun table(s: Settings, n: Int = 33): FloatArray {
        val key = n.toString() + s.copy(on = true, auto = false, analysed = false, sharpen = 0f, denoise = 0f, stabilise = false, clips = emptyMap()).encode()
        synchronized(tables) { tables[key]?.let { return it } }
        val t = V148Grade.Grader(s.params()).table(n)
        synchronized(tables) { tables[key] = t }
        return t
    }

    /** 4x5 Android ColorMatrix for the live video preview — the least-squares fit of the same LUT the export uses. */
    fun colorMatrix(s: Settings): FloatArray {
        val id = floatArrayOf(1f, 0f, 0f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 0f, 0f, 1f, 0f)
        if (!s.on || !s.hasColour) return id
        return V148Grade.fitMatrix(table(s, 9), 9)
    }

    fun pixels(b: Bitmap): IntArray = IntArray(b.width * b.height).also { b.getPixels(it, 0, b.width, 0, 0, b.width, b.height) }

    /** Exact before/after still: the export's own LUT (trilinear) + the CPU twin of the detail shader. */
    fun applyBitmap(src: Bitmap, s: Settings): Bitmap {
        if (!s.on || (!s.hasColour && !s.hasDetail)) return src
        var px = pixels(src)
        if (s.hasColour) V148Grade.applyTable(px, table(s), 33)
        if (s.hasDetail) px = V148Grade.detail(px, src.width, src.height, s.sharpen, s.denoise)
        return Bitmap.createBitmap(src.width, src.height, Bitmap.Config.ARGB_8888).also { it.setPixels(px, 0, src.width, 0, 0, src.width, src.height) }
    }

    // ------------------------------------------------------------------ words
    fun lookName(id: String?) = V148Grade.look(id)?.name
    private fun pct(v: Float) = (if (v > 0) "+" else "") + (v * 100).roundToInt()

    /** Short Hinglish summary, e.g. "Teal-Orange + auto enhance", "Moody 70% + LUT Kodak + 2 clips". */
    fun label(s: Settings): String {
        if (!s.on) return "Color off"
        val parts = ArrayList<String>()
        lookName(s.look)?.let { parts.add(if (s.lookAmount < 0.99f) "$it ${(s.lookAmount * 100).roundToInt()}%" else it) }
        if (s.auto) parts.add("auto enhance")
        else {
            val adj = listOf(s.brightness, s.contrast, s.highlights, s.shadows, s.saturation, s.warmth, s.tint).count { abs(it) > 0.005f } +
                (if (s.hsl.any { abs(it) > 0.005f }) 1 else 0) + s.curves.values.count { !V148Grade.isIdentityCurve(it) }
            if (adj > 0) parts.add("$adj adjust")
        }
        s.lutName?.takeIf { s.lutPath != null }?.let { parts.add("LUT $it") }
        if (!s.auto && s.hasDetail) parts.add("sharp ${(s.sharpen * 100).roundToInt()}%")
        if (s.clips.isNotEmpty()) parts.add("${s.clips.size} clip" + (if (s.clips.size > 1) "s" else ""))
        return if (parts.isEmpty()) "Color on (neutral)" else parts.joinToString(" + ")
    }
    fun detailLine(s: Settings) = String.format(Locale.ROOT, "exp %s, contrast %s, sat %s, temp %s", pct(s.brightness), pct(s.contrast), pct(s.saturation), pct(s.warmth))

    /** Suffix for the export result line: ", color: Teal-Orange + auto enhance" (what the winning stage carried). */
    fun resultSuffix(s: Settings?, st: ExportStage): String {
        if (s == null || !s.on || !s.active) return ""
        if (!st.grade) return ", color: off (is stage pe nahi)"
        return ", color: " + label(s) + (if (s.hasDetail && !detailOn(st)) " (sharpen/denoise off)" else "")
    }

    /** What this stage leaves out of the enhance (for the degraded list). */
    fun missing(s: Settings?, st: ExportStage): List<String> {
        if (s == null || !s.on || !s.active || !st.grade) return emptyList()     // "colour grade" is already named by ExportStage.missing
        return if (s.hasDetail && !detailOn(st)) listOf("sharpen/denoise") else emptyList()
    }

    // ------------------------------------------------------------------ export
    /** Suffix of the extra ladder rung: same stage, colour LUT kept, only the detail shader dropped. */
    const val COLOR_ONLY = "-color"
    fun detailOn(st: ExportStage) = !st.id.endsWith(COLOR_ONLY)

    /**
     * Ladder with one extra rung per graded stage when sharpen/denoise is on: right after it, the same stage again with
     * only the detail shader dropped (colour LUT kept, same size). So a phone whose GPU rejects the shader still gets
     * 1080p + colour before any "nograde" stage. Off / no detail = the ladder unchanged.
     */
    fun ladder(base: List<ExportStage>, s: Settings?): List<ExportStage> {
        if (s == null || !s.on || !(s.hasDetail || s.clips.values.any { it.hasDetail })) return base
        val out = ArrayList<ExportStage>()
        for (st in base) { out.add(st); if (st.grade && !st.legacy) out.add(st.copy(id = st.id + COLOR_ONLY)) }
        return out
    }

    /** Settings the export uses for [p] (measured at prepare), or null = off. */
    fun forExport(p: ProEngine.Prepared): Settings? = p.enhance ?: Settings.decode(p.edl.opt.enhance).takeIf { it.on && it.active }

    /** Media3 effects for one colour setting: the baked LUT, then the detail shader (when [detail]). Empty when neutral. */
    fun effects(s: Settings, detail: Boolean): List<Effect> {
        if (!s.on) return emptyList()
        val out = ArrayList<Effect>()
        if (s.hasColour) out.add(SingleColorLut.createFromCube(V148Grade.cubeOf(table(s), 33)))
        if (detail && s.hasDetail) out.add(DetailEffect(s.sharpen, s.denoise))
        return out
    }

    /** "Sirf ye clip" needs per-item effects; whole-video settings ride the composition (after white balance + Grade). */
    fun perClip(s: Settings?) = s != null && s.on && s.clips.isNotEmpty()

    // ------------------------------------------------------------------ his own LUT
    /** Copy a picked .cube into app storage (validated). Returns (path, title) or throws [V148Grade.CubeError]. */
    fun importLut(ctx: Context, uri: Uri): Pair<String, String> {
        val text = ctx.contentResolver.openInputStream(uri)?.use { ins ->
            val bytes = ins.readBytes()
            if (bytes.size > 14 * 1024 * 1024) throw V148Grade.CubeError("LUT file bahut badi hai (14 MB tak)")
            String(bytes, Charsets.UTF_8)
        } ?: throw V148Grade.CubeError("File khul nahi payi")
        val cube = V148Grade.parseCube(text)
        val name = (uri.lastPathSegment ?: "my_lut").substringAfterLast('/').substringAfterLast(':').substringBeforeLast('.').replace(Regex("[^A-Za-z0-9_ -]"), "").trim().ifBlank { "my_lut" }.take(24)
        val dir = File(ctx.filesDir, "v148_lut").apply { mkdirs() }
        val f = File(dir, name.replace(' ', '_') + ".cube"); f.writeText(text)
        return f.absolutePath to (cube.title.ifBlank { name })
    }

    // ------------------------------------------------------------------ detail shader
    /** Edge-aware 3x3 denoise + unsharp mask in one pass (GLSL ES 2). Same maths as [V148Grade.detail]. */
    class DetailEffect(val sharpen: Float, val denoise: Float) : GlEffect {
        override fun toGlShaderProgram(context: Context, useHdr: Boolean): BaseGlShaderProgram = DetailProgram(useHdr, sharpen, denoise)
        override fun isNoOp(inputWidth: Int, inputHeight: Int) = sharpen <= 0.01f && denoise <= 0.01f
    }

    const val VERTEX = """attribute vec4 aFramePosition;
varying vec2 vTexSamplingCoord;
void main() {
  gl_Position = aFramePosition;
  vTexSamplingCoord = aFramePosition.xy * 0.5 + 0.5;
}"""
    const val FRAGMENT = """precision mediump float;
uniform sampler2D uTexSampler;
uniform vec2 uTexel;
uniform float uSharpen;
uniform float uDenoise;
varying vec2 vTexSamplingCoord;
vec3 acc; float ws; vec3 blur; vec3 cen;
void tap(float dx, float dy, float k) {
  vec3 c = texture2D(uTexSampler, vTexSamplingCoord + vec2(dx, dy) * uTexel).rgb;
  blur += c * k;
  vec3 d = c - cen;
  float w = exp(-dot(d, d) * 400.0);
  acc += c * w; ws += w;
}
void main() {
  vec4 c0 = texture2D(uTexSampler, vTexSamplingCoord);
  cen = c0.rgb; acc = cen; ws = 1.0; blur = cen * 0.25;
  tap(-1.0, -1.0, 0.0625); tap(0.0, -1.0, 0.125); tap(1.0, -1.0, 0.0625);
  tap(-1.0, 0.0, 0.125);                          tap(1.0, 0.0, 0.125);
  tap(-1.0, 1.0, 0.0625);  tap(0.0, 1.0, 0.125);  tap(1.0, 1.0, 0.0625);
  vec3 dn = mix(cen, acc / ws, uDenoise);
  vec3 s = dn + (dn - blur) * uSharpen * 1.5;
  gl_FragColor = vec4(clamp(s, 0.0, 1.0), c0.a);
}"""

    class DetailProgram(useHdr: Boolean, private val sharpen: Float, private val denoise: Float) : BaseGlShaderProgram(useHdr, 1) {
        private val program: GlProgram = try { GlProgram(VERTEX, FRAGMENT) } catch (e: Exception) { throw VideoFrameProcessingException(e) }
        private var w = 1; private var h = 1
        init {
            program.setBufferAttribute("aFramePosition", GlUtil.getNormalizedCoordinateBounds(), GlUtil.HOMOGENEOUS_COORDINATE_VECTOR_SIZE)
        }
        override fun configure(inputWidth: Int, inputHeight: Int): Size { w = inputWidth; h = inputHeight; return Size(inputWidth, inputHeight) }
        override fun drawFrame(inputTexId: Int, presentationTimeUs: Long) {
            try {
                program.use()
                program.setSamplerTexIdUniform("uTexSampler", inputTexId, 0)
                program.setFloatsUniform("uTexel", floatArrayOf(1f / w, 1f / h))
                program.setFloatUniform("uSharpen", sharpen.coerceIn(0f, 1f))
                program.setFloatUniform("uDenoise", denoise.coerceIn(0f, 1f))
                program.bindAttributesAndUniforms()
                GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
                GlUtil.checkGlError()
            } catch (e: Exception) { throw VideoFrameProcessingException(e, presentationTimeUs) }
        }
        override fun release() {
            super.release()
            try { program.delete() } catch (e: Exception) { throw VideoFrameProcessingException(e) }
        }
    }
}
