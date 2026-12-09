package com.nishant.jarvis

import android.content.ClipData
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.database.Cursor
import android.database.MatrixCursor
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.ParcelFileDescriptor
import android.provider.ContactsContract
import android.provider.MediaStore
import android.provider.OpenableColumns
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.Locale
import kotlin.random.Random

/** One thing JARVIS made: an image (jpg) or a 3D model (js source -> glb + png preview). */
class Creation(val id: String, val kind: String, val title: String, val prompt: String, val created: Long, val dir: File) {
    val isModel get() = kind == KIND_MODEL
    val image get() = File(dir, "$id.jpg")
    val code get() = File(dir, "$id.js")
    val glb get() = File(dir, "$id.glb")
    val png get() = File(dir, "$id.png")
    val meta get() = File(dir, "$id.json")
    /** What gets shared: the picture, or the preview + the .glb file. */
    fun shareFiles(): List<File> = if (isModel) listOf(png, glb).filter { it.exists() } else listOf(image).filter { it.exists() }
    fun ready() = if (isModel) glb.exists() else image.exists()
    fun safeName(): String = title.lowercase(Locale.ROOT).replace(Regex("[^a-z0-9]+"), "_").trim('_').take(32).ifBlank { "jarvis" }

    companion object {
        const val KIND_IMAGE = "image"
        const val KIND_MODEL = "model"
    }
}

object Creations {
    private val ctx: Context get() = Assistant.app
    fun dir(c: Context = ctx): File = File(c.filesDir, "creations").apply { mkdirs() }

    fun new(kind: String, title: String, prompt: String): Creation {
        val id = (if (kind == Creation.KIND_MODEL) "m" else "i") + System.currentTimeMillis()
        val c = Creation(id, kind, title.trim().ifBlank { "creation" }, prompt, System.currentTimeMillis(), dir())
        save(c)
        return c
    }

    fun save(c: Creation, extra: JSONObject? = null) {
        val j = (extra ?: JSONObject()).put("id", c.id).put("kind", c.kind).put("title", c.title).put("prompt", c.prompt).put("created", c.created)
        c.meta.writeText(j.toString())
    }

    fun get(id: String, context: Context = ctx): Creation? {
        val f = File(dir(context), "$id.json")
        if (!f.exists()) return null
        return try {
            val j = JSONObject(f.readText())
            Creation(j.getString("id"), j.getString("kind"), j.optString("title"), j.optString("prompt"), j.optLong("created"), dir(context))
        } catch (_: Exception) { null }
    }

    fun all(context: Context = ctx): List<Creation> =
        (dir(context).listFiles { f -> f.name.endsWith(".json") } ?: emptyArray())
            .mapNotNull { get(it.name.removeSuffix(".json"), context) }
            .sortedByDescending { it.created }

    /** The newest creation that is ready to send. */
    fun last(context: Context = ctx): Creation? = all(context).firstOrNull { it.ready() }

    fun recent(ms: Long): Creation? = last()?.takeIf { System.currentTimeMillis() - it.created < ms }

    fun delete(c: Creation) {
        listOf(c.image, c.code, c.glb, c.png, c.meta).forEach { it.delete() }
    }
}

/** Saves copies where the phone's Gallery / Files apps can see them. */
object PublicFiles {
    fun saveImage(ctx: Context, src: File, name: String, mime: String = "image/jpeg"): Boolean =
        save(ctx, src, name, mime, if (Build.VERSION.SDK_INT >= 29) MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY) else null, Environment.DIRECTORY_PICTURES)

    fun saveDownload(ctx: Context, src: File, name: String, mime: String): Boolean =
        save(ctx, src, name, mime, if (Build.VERSION.SDK_INT >= 29) MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY) else null, Environment.DIRECTORY_DOWNLOADS)

    private fun save(ctx: Context, src: File, name: String, mime: String, collection: Uri?, legacyDir: String): Boolean {
        return try {
            if (collection != null && Build.VERSION.SDK_INT >= 29) {
                val cv = ContentValues().apply {
                    put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                    put(MediaStore.MediaColumns.MIME_TYPE, mime)
                    put(MediaStore.MediaColumns.RELATIVE_PATH, "$legacyDir/Karen")
                    put(MediaStore.MediaColumns.IS_PENDING, 1)
                }
                val uri = ctx.contentResolver.insert(collection, cv) ?: return false
                ctx.contentResolver.openOutputStream(uri)?.use { out -> src.inputStream().use { it.copyTo(out) } }
                cv.clear(); cv.put(MediaStore.MediaColumns.IS_PENDING, 0)
                ctx.contentResolver.update(uri, cv, null, null)
                true
            } else {
                @Suppress("DEPRECATION")
                val d = File(Environment.getExternalStoragePublicDirectory(legacyDir), "Karen").apply { mkdirs() }
                src.copyTo(File(d, name), overwrite = true)
                true
            }
        } catch (e: Exception) {
            Assistant.addLog("SYS", "Save failed: ${e.message?.take(80)}")
            false
        }
    }
}

/** Read-only provider so WhatsApp / Gmail can read our files (no androidx needed). */
class ShareProvider : ContentProvider() {
    companion object {
        const val AUTHORITY = "com.nishant.jarvis.files"
        fun uri(f: File): Uri = Uri.parse("content://$AUTHORITY/" + Uri.encode(f.name))
        fun mime(name: String): String = when (name.substringAfterLast('.').lowercase(Locale.ROOT)) {
            "jpg", "jpeg" -> "image/jpeg"
            "png" -> "image/png"
            "glb" -> "model/gltf-binary"
            "zip" -> "application/zip"
            "caproj" -> "application/x-caproj"   // v1.41 CodeAssist package
            else -> "application/octet-stream"
        }
    }

    private fun file(uri: Uri): File? {
        val name = uri.lastPathSegment ?: return null
        if (name.contains('/') || name.contains("..")) return null
        val f = File(Creations.dir(context!!), name)
        if (f.exists()) return f
        val z = File(File(context!!.filesDir, "edith_export"), name)       // v1.13 EDITH ZIPs
        return if (z.exists()) z else null
    }

    override fun onCreate() = true
    override fun getType(uri: Uri): String = mime(uri.lastPathSegment ?: "")
    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor? {
        if (mode.contains('w')) throw SecurityException("read only")
        val f = file(uri) ?: throw java.io.FileNotFoundException(uri.toString())
        return ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY)
    }

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor {
        val f = file(uri)
        val cols = projection ?: arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE)
        val c = MatrixCursor(cols)
        if (f != null) c.addRow(cols.map { col ->
            when (col) {
                OpenableColumns.DISPLAY_NAME -> f.name
                OpenableColumns.SIZE -> f.length()
                else -> null
            }
        }.toTypedArray())
        return c
    }

    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?) = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?) = 0
}

/** Free text-to-image. Pollinations needs no key; Gemini image models are a fallback when his key allows them. */
object ImageGen {
    private const val IMG_SYS = "You turn a short request (Hindi, Hinglish or English, maybe with speech-recognition mistakes) into ONE vivid English prompt for an AI image generator. Keep exactly the subject the user asked for; add style, lighting, composition and detail words; if no style is given, make it a high-quality, photorealistic or cinematic image. Max 70 words. Output only the prompt, no quotes."

    /** Hinglish -> good English prompt with his Gemini key; falls back to the words as spoken. */
    fun enhance(subject: String): String {
        if (Prefs.apiKey.isNotBlank()) {
            try {
                val p = com.nishant.jarvis.os.KarenAi.raw("creator", IMG_SYS, subject, listOf(Prefs.model) + Prefs.FALLBACK_MODELS, 300, 0.8, "low").trim().trim('"').replace(Regex("\\s+"), " ")
                if (p.length in 3..900) return p
            } catch (_: Exception) {}
        }
        return TextUtil.transliterate(subject) + ", highly detailed, high quality"
    }

    fun pollinationsUrl(prompt: String, seed: Int, model: String? = "flux"): String =
        "https://image.pollinations.ai/prompt/" + Uri.encode(prompt.take(900)) +
            "?width=1024&height=1024&nologo=true&private=true&safe=true&seed=$seed" + (if (model != null) "&model=$model" else "")

    /** "Retry after 19s" in the free-tier refusal -> 19. */
    fun retryAfter(body: String): Int? = Regex("(?i)retry after (\\d+)\\s*s").find(body)?.groupValues?.get(1)?.toIntOrNull()

    /** Blocking. Returns the saved creation. [progress] is spoken. */
    fun make(subject: String, progress: (String) -> Unit): Creation {
        val prompt = enhance(subject)
        Assistant.addLog("SYS", "Image prompt: $prompt")
        var bytes: ByteArray? = null
        var lastErr = "unknown"
        val seed = Random.nextInt(1, 999_999)
        var waited = false
        for (attempt in 0 until 4) {
            try {
                val r = Net.getBytes(pollinationsUrl(prompt, seed, if (attempt < 3) "flux" else null), 120_000)
                if (r.code in 200..299 && r.type.startsWith("image") && r.body.size > 5000) { bytes = r.body; break }
                val txt = String(r.body.take(600).toByteArray())
                lastErr = "HTTP ${r.code}"
                val wait = retryAfter(txt) ?: if (r.code == 429 || r.code == 402 || r.code == 503) 15 else null
                if (wait != null && wait <= 75) {
                    if (!waited) progress("Free server busy hai, ${wait + 1} second mein dobara try kar raha hoon.")
                    waited = true
                    Thread.sleep((wait + 1) * 1000L)
                    continue
                }
                if (r.code in 500..599) { Thread.sleep(3000); continue }
                break
            } catch (e: Exception) {
                lastErr = e.javaClass.simpleName
                if (attempt >= 1) break
                Thread.sleep(2000)
            }
        }
        if (bytes == null && Prefs.apiKey.isNotBlank()) {
            try { bytes = Gemini.image(prompt) } catch (e: Exception) { lastErr += " / gemini ${e.message?.take(40)}" }
        }
        val b = bytes ?: throw NetError(0, lastErr)
        val c = Creations.new(Creation.KIND_IMAGE, subject, prompt)
        // normalise to JPEG (Gemini may send PNG)
        val bmp = BitmapFactory.decodeByteArray(b, 0, b.size)
        if (bmp != null && !(b.size > 3 && b[0] == 0xFF.toByte() && b[1] == 0xD8.toByte())) {
            val out = ByteArrayOutputStream(); bmp.compress(Bitmap.CompressFormat.JPEG, 92, out); c.image.writeBytes(out.toByteArray())
        } else c.image.writeBytes(b)
        bmp?.recycle()
        PublicFiles.saveImage(Assistant.app, c.image, "JARVIS_${c.safeName()}_${c.id}.jpg")
        return c
    }
}

/** Text -> three.js code (Gemini, free tier), rendered by the in-app viewer (assets/viewer3d.html). */
object Model3D {
    const val SYS = """You are a world-class three.js (r186) procedural 3D modeler. The user names an object (maybe in Hindi/Hinglish); you write JavaScript that BUILDS that object out of three.js primitives so it is instantly recognizable, detailed and good-looking.

Output ONLY JavaScript (no markdown fences, no explanation): exactly one function
function createModel(THREE) { ... return group; }
Rules:
- Use only the THREE object passed in. Available: all core three.js classes (r186) plus THREE.RoundedBoxGeometry(width,height,depth,segments,radius) and THREE.BufferGeometryUtils. No imports, no DOM, no window/document, no network, no textures/images/fonts, no loops that can run forever, no requestAnimationFrame, no global variables.
- The old THREE.Geometry class does NOT exist; use BoxGeometry, SphereGeometry, CylinderGeometry, ConeGeometry, CapsuleGeometry, TorusGeometry, TorusKnotGeometry, LatheGeometry (with THREE.Vector2 points), ExtrudeGeometry (with THREE.Shape, bevelEnabled), TubeGeometry (with THREE.CatmullRomCurve3), IcosahedronGeometry, etc.
- Build a THREE.Group; add 15-80 meshes with real-world proportions, the object standing upright on y=0 (bottom at y=0), facing +z, roughly 2-4 units in size.
- PARTS (important): organise the model as 6-25 NAMED parts. Each logical part is its own THREE.Group (or Mesh) added directly to the returned group, with .name in snake_case English (e.g. car: body, windows, wheel_FL, wheel_FR, wheel_RL, wheel_RR, headlight_L, headlight_R, taillight_L, taillight_R, mirror_L, mirror_R, grille, spoiler, exhaust; animal: body, head, eye_L, eye_R, ear_L, ear_R, leg_FL, leg_FR, leg_RL, leg_RR, tail) and .userData.label = a short human label ("Wheel front left"). Put each part's group position at the part's own centre (e.g. a wheel group at its axle) and build its meshes around (0,0,0) inside it, so each part can be selected, moved, scaled and rotated on its own.
- Use MeshStandardMaterial / MeshPhysicalMaterial with realistic colors, metalness and roughness (car paint: MeshPhysicalMaterial clearcoat 1; glass: transparent, opacity 0.35-0.9; chrome: metalness 1 roughness 0.15; rubber: dark, roughness 0.9). Emissive materials for lights/eyes/screens. Reuse materials. Give every mesh castShadow = true.
- Add the details that make it recognizable (e.g. car: body with curved cabin, windows, 4 wheels with rims and tyres, headlights, tail lights, grille, mirrors, bumpers; animal: head, eyes, ears, legs, tail; building: windows, door, roof).
- Use helper functions inside createModel for repeated parts. Rotate/position parts carefully so nothing floats or intersects badly.
- Keep it under 250 lines. Must run without errors."""

    /** A worked example for the stronger Gemini models (the tiny free model copies it too literally). */
    private const val EXAMPLE = """

Example of the expected quality, style and NAMED-PARTS structure (for "sports car"):
function createModel(THREE) {
  const car = new THREE.Group(); car.name = 'sports_car';
  const paint = new THREE.MeshPhysicalMaterial({ color: 0x1565c0, metalness: 0.6, roughness: 0.28, clearcoat: 1, clearcoatRoughness: 0.08 });
  const black = new THREE.MeshStandardMaterial({ color: 0x111317, roughness: 0.6, metalness: 0.3 });
  const glass = new THREE.MeshPhysicalMaterial({ color: 0x0b141c, metalness: 0.3, roughness: 0.05, transparent: true, opacity: 0.88 });
  const chrome = new THREE.MeshStandardMaterial({ color: 0xdddddd, metalness: 1, roughness: 0.15 });
  const tyre = new THREE.MeshStandardMaterial({ color: 0x151515, roughness: 0.9 });
  const head = new THREE.MeshStandardMaterial({ color: 0xffffff, emissive: 0xeaf6ff, emissiveIntensity: 1.2 });
  const tail = new THREE.MeshStandardMaterial({ color: 0xff2030, emissive: 0xff0018, emissiveIntensity: 1.4 });
  function part(name, label) { const g = new THREE.Group(); g.name = name; g.userData.label = label; car.add(g); return g; }
  // body
  const body = part('body', 'Body');
  const s = new THREE.Shape();
  s.moveTo(-2.15, 0.32); s.lineTo(2.1, 0.32); s.quadraticCurveTo(2.25, 0.34, 2.22, 0.55);
  s.quadraticCurveTo(2.15, 0.78, 1.2, 0.86); s.lineTo(0.55, 0.9); s.quadraticCurveTo(0.1, 1.32, -0.6, 1.3);
  s.quadraticCurveTo(-1.35, 1.22, -1.85, 0.98); s.quadraticCurveTo(-2.2, 0.9, -2.2, 0.62); s.lineTo(-2.15, 0.32);
  const shell = new THREE.Mesh(new THREE.ExtrudeGeometry(s, { depth: 1.7, bevelEnabled: true, bevelThickness: 0.12, bevelSize: 0.1, bevelSegments: 4, curveSegments: 24 }), paint);
  shell.position.z = -0.85; body.add(shell);
  const skirt = new THREE.Mesh(new THREE.BoxGeometry(2.0, 0.08, 2.02), black); skirt.position.set(0, 0.36, 0); body.add(skirt);
  // windows
  const win = part('windows', 'Windows (sheesha)');
  const w = new THREE.Shape();
  w.moveTo(0.42, 0.95); w.quadraticCurveTo(0.05, 1.27, -0.6, 1.25); w.quadraticCurveTo(-1.25, 1.18, -1.62, 0.98); w.lineTo(0.42, 0.95);
  const wm = new THREE.Mesh(new THREE.ExtrudeGeometry(w, { depth: 1.98, bevelEnabled: false, curveSegments: 20 }), glass);
  wm.position.z = -0.99; win.add(wm);
  // wheels: each a named group centred on its axle
  function wheel(name, label, x, z) {
    const wg = part(name, label);
    wg.add(new THREE.Mesh(new THREE.TorusGeometry(0.33, 0.13, 16, 40), tyre));
    const rim = new THREE.Mesh(new THREE.CylinderGeometry(0.29, 0.29, 0.2, 32), chrome); rim.rotation.x = Math.PI / 2; wg.add(rim);
    for (let i = 0; i < 5; i++) { const sp = new THREE.Mesh(new THREE.BoxGeometry(0.05, 0.5, 0.06), black); sp.rotation.z = i * Math.PI * 2 / 5; sp.position.z = Math.sign(z) * 0.1; wg.add(sp); }
    wg.position.set(x, 0.46, z);
  }
  wheel('wheel_FL', 'Wheel front left', 1.38, 0.92); wheel('wheel_FR', 'Wheel front right', 1.38, -0.92);
  wheel('wheel_RL', 'Wheel rear left', -1.38, 0.92); wheel('wheel_RR', 'Wheel rear right', -1.38, -0.92);
  // lights, mirrors, exhausts
  for (const [side, z] of [['L', 0.6], ['R', -0.6]]) {
    const hl = part('headlight_' + side, 'Headlight ' + (side === 'L' ? 'left' : 'right'));
    const h = new THREE.Mesh(new THREE.BoxGeometry(0.12, 0.08, 0.42), head); h.rotation.z = -0.35; hl.add(h); hl.position.set(2.3, 0.62, z);
    const tl = part('taillight_' + side, 'Tail light ' + (side === 'L' ? 'left' : 'right'));
    tl.add(new THREE.Mesh(new THREE.BoxGeometry(0.06, 0.07, 0.5), tail)); tl.position.set(-2.32, 0.78, z);
    const mi = part('mirror_' + side, 'Mirror ' + (side === 'L' ? 'left' : 'right'));
    mi.add(new THREE.Mesh(new THREE.BoxGeometry(0.16, 0.1, 0.12), paint)); mi.position.set(0.35, 0.98, z * 1.72);
  }
  const ex = part('exhaust', 'Exhaust pipes');
  for (const z of [-0.3, 0.3]) { const p = new THREE.Mesh(new THREE.CylinderGeometry(0.05, 0.05, 0.12, 16), chrome); p.rotation.z = Math.PI / 2; p.position.set(0, 0, z); ex.add(p); }
  ex.position.set(-2.33, 0.4, 0);
  const grille = part('grille', 'Grille'); grille.add(new THREE.Mesh(new THREE.BoxGeometry(0.06, 0.16, 1.1), black)); grille.position.set(2.32, 0.45, 0);
  const sp = part('spoiler', 'Spoiler');
  sp.add(new THREE.Mesh(new THREE.BoxGeometry(0.35, 0.04, 1.8), black));
  for (const z of [-0.6, 0.6]) { const st = new THREE.Mesh(new THREE.BoxGeometry(0.06, 0.16, 0.06), black); st.position.set(0, -0.09, z); sp.add(st); }
  sp.position.set(-2.0, 1.12, 0);
  car.traverse(o => { if (o.isMesh) o.castShadow = true; });
  return car;
}
(The example only shows the expected style and detail. Build the object the user asks for, not a car, unless they ask for a car.)"""

    private const val SYS_SHORT_NOTE = "\nKeep it SHORT: under 90 lines of compact code."

    fun clean(code: String): String {
        var c = code.trim()
        Regex("```(?:javascript|js)?\\s*([\\s\\S]*?)```", RegexOption.IGNORE_CASE).find(c)?.let { c = it.groupValues[1].trim() }
        val i = c.indexOf("function createModel")
        if (i > 0) c = c.substring(i)
        return c
    }

    fun looksValid(code: String) = code.contains("function createModel") && code.contains("return")

    /** v1.3: prompt for one new/rebuilt part inside the parts screen. */
    const val PART_SYS = """You are a world-class three.js (r186) procedural 3D modeler editing ONE part of an existing model by voice command (the command may be Hindi/Hinglish).
Output ONLY JavaScript (no markdown, no explanation): exactly one function
function createPart(THREE) { ... return group; }
Rules: use only the THREE object passed in (core three.js r186 classes, THREE.RoundedBoxGeometry, THREE.BufferGeometryUtils); no imports, DOM, window, network, textures, endless loops or globals. MeshStandardMaterial / MeshPhysicalMaterial with realistic colours, metalness and roughness; emissive for lights. 3-40 meshes, detailed and good-looking. Give the returned group a snake_case .name and .userData.label. Under 120 lines. Must run without errors.
Units, axes and the parts list (centre and size per part, in model units; y is up, the model faces +z, its bottom is at y=0) are given below."""

    /** Blocking: Gemini writes createPart(THREE) for an AI edit. mode "add": built in model coordinates; "replace": centred at origin. */
    fun generatePart(instruction: String, title: String, infoJson: String, add: Boolean, targetDesc: String?, prevCode: String? = null, error: String? = null): String {
        val user = buildString {
            append("Voice command: ").append(instruction).append("\n")
            append("Model: ").append(title).append("\n")
            append("Model bounds and parts: ").append(infoJson.take(5000)).append("\n\n")
            if (add) {
                append("TASK: build the NEW part(s) the command asks for, positioned and sized correctly IN MODEL COORDINATES so they attach naturally to the model")
                if (targetDesc != null) append(" (attach to/near: ").append(targetDesc).append(")")
                append(". Use the parts' centres and sizes to place it exactly (e.g. a spoiler sits on the rear top, wings on the sides).")
            } else {
                append("TASK: rebuild this part as the command says: ").append(targetDesc ?: "the selected part")
                append(". Build ONE copy CENTRED AT THE ORIGIN (0,0,0), oriented the same way as the original (compare its size per axis: the thin axis stays thin), roughly the same size. It will be scaled and placed onto every matching part automatically.")
            }
            if (error != null) {
                append("\n\nYour previous code failed with this error:\n").append(error.take(400))
                append("\nPrevious code:\n").append((prevCode ?: "").take(8000)).append("\nReturn the complete corrected code.")
            }
        }
        if (Prefs.apiKey.isBlank()) throw NetError(-1, "no key")
        val c = com.nishant.jarvis.os.KarenAi.raw("creator", PART_SYS, user, Gemini.CODE_MODELS, 12000, 0.5, "low").trim()
        var code = c
        Regex("```(?:javascript|js)?\\s*([\\s\\S]*?)```", RegexOption.IGNORE_CASE).find(code)?.let { code = it.groupValues[1].trim() }
        val k = code.indexOf("function createPart")
        if (k > 0) code = code.substring(k)
        if (!code.contains("function createPart")) throw NetError(0, "no createPart")
        return code
    }

    /** Blocking. First try his Gemini key (best quality), then the free no-key text model (basic quality). */
    fun generate(subject: String, prevCode: String? = null, error: String? = null): String {
        val user = buildString {
            append("Object: ").append(subject)
            if (error != null) {
                append("\n\nYour previous code failed in the browser with this error:\n").append(error.take(500))
                append("\n\nPrevious code:\n").append((prevCode ?: "").take(12000))
                append("\n\nReturn the complete corrected code (same rules).")
            }
        }
        var lastErr: Exception = NetError(0, "failed")
        if (Prefs.apiKey.isNotBlank()) {
            try {
                val c = clean(com.nishant.jarvis.os.KarenAi.raw("creator", SYS + EXAMPLE, user, Gemini.CODE_MODELS, 24000, 0.6, "low"))
                if (looksValid(c)) return c
                lastErr = NetError(0, "no createModel")
            } catch (e: NetError) {
                if (e.code == 401) throw e
                lastErr = e
            } catch (e: Exception) { lastErr = e }
        }
        // free fallback (no key): anonymous, 1 reply / 30 s per IP, small model
        try {
            val body = JSONObject().put("model", "openai").put("reasoning_effort", "low").put("max_tokens", 1500)
                .put("messages", JSONArray()
                    .put(JSONObject().put("role", "system").put("content", SYS.replace("Keep it under 250 lines.", "") + SYS_SHORT_NOTE))
                    .put(JSONObject().put("role", "user").put("content", user.take(6000))))
            for (attempt in 0..1) {
                try {
                    val resp = JSONObject(Net.postJson("https://text.pollinations.ai/openai", body, timeoutMs = 150_000))
                    val c = clean(resp.getJSONArray("choices").getJSONObject(0).getJSONObject("message").optString("content"))
                    if (looksValid(c)) return c
                    lastErr = NetError(0, "free model gave no code")
                } catch (e: NetError) {
                    lastErr = e
                    val w = ImageGen.retryAfter(e.message ?: "")
                    if (w != null && w <= 40 && attempt == 0) { Thread.sleep((w + 1) * 1000L); continue }
                }
                break
            }
        } catch (e: Exception) { lastErr = e }
        throw lastErr
    }
}

/** Optional "HQ 3D": text -> free image (Pollinations) -> free image-to-3D (TRELLIS on a public Hugging Face Space).
 *  Anonymous GPU quota is small (about 1-2 models a day per internet connection); a free HF token in Settings gives more. */
object HQ3D {
    const val BASE = "https://trellis-community-trellis.hf.space"

    class QuotaError(msg: String) : Exception(msg)

    private fun conn(url: String, method: String = "GET", timeoutMs: Int = 60_000): java.net.HttpURLConnection {
        val c = java.net.URL(url).openConnection() as java.net.HttpURLConnection
        c.requestMethod = method
        c.connectTimeout = 20_000
        c.readTimeout = timeoutMs
        c.setRequestProperty("User-Agent", "Karen-Android/1.1")
        if (Prefs.hfToken.isNotBlank()) c.setRequestProperty("Authorization", "Bearer " + Prefs.hfToken)
        return c
    }

    private fun read(c: java.net.HttpURLConnection): String {
        val code = c.responseCode
        val s = (if (code in 200..299) c.inputStream else c.errorStream)?.bufferedReader()?.use { it.readText() } ?: ""
        if (code !in 200..299) throw NetError(code, s.take(300))
        return s
    }

    private fun fnIds(): Map<String, Int> {
        val cfg = JSONObject(read(conn("$BASE/config")))
        val deps = cfg.getJSONArray("dependencies")
        val m = HashMap<String, Int>()
        for (i in 0 until deps.length()) {
            val d = deps.getJSONObject(i)
            val name = d.optString("api_name")
            if (name.isNotBlank() && name != "null") m[name] = if (d.has("id")) d.getInt("id") else i
        }
        return m
    }

    private fun upload(f: File): String {
        val boundary = "----jarvis" + System.currentTimeMillis()
        val c = conn("$BASE/gradio_api/upload", "POST")
        c.doOutput = true
        c.setRequestProperty("Content-Type", "multipart/form-data; boundary=$boundary")
        c.outputStream.use { o ->
            o.write("--$boundary\r\nContent-Disposition: form-data; name=\"files\"; filename=\"${f.name}\"\r\nContent-Type: image/jpeg\r\n\r\n".toByteArray())
            f.inputStream().use { it.copyTo(o) }
            o.write("\r\n--$boundary--\r\n".toByteArray())
        }
        return JSONArray(read(c)).getString(0)
    }

    /** Joins the queue and reads the session's event stream until this event completes. */
    private fun call(ids: Map<String, Int>, api: String, data: JSONArray, session: String, timeoutMs: Int): JSONArray {
        val id = ids[api] ?: throw NetError(0, "space changed: no $api")
        val j = conn("$BASE/gradio_api/queue/join", "POST")
        j.doOutput = true
        j.setRequestProperty("Content-Type", "application/json")
        val body = JSONObject().put("data", data).put("fn_index", id).put("session_hash", session).put("event_data", JSONObject.NULL).put("trigger_id", JSONObject.NULL)
        j.outputStream.use { it.write(body.toString().toByteArray()) }
        val eventId = JSONObject(read(j)).optString("event_id")
        val s = conn("$BASE/gradio_api/queue/data?session_hash=$session", timeoutMs = timeoutMs)
        s.setRequestProperty("Accept", "text/event-stream")
        if (s.responseCode !in 200..299) throw NetError(s.responseCode, "queue stream")
        s.inputStream.bufferedReader().use { r ->
            while (true) {
                val line = r.readLine() ?: break
                if (!line.startsWith("data:")) continue
                if (line.contains("quota", true) && line.contains("ZeroGPU", true)) throw QuotaError(line.take(200))
                val m = try { JSONObject(line.substring(5).trim()) } catch (_: Exception) { continue }
                if (m.optString("msg") != "process_completed") continue
                if (eventId.isNotBlank() && m.optString("event_id", eventId) != eventId) continue
                if (!m.optBoolean("success", false)) {
                    val err = m.optJSONObject("output")?.optString("error").orEmpty() + " " + m.optString("title")
                    if (err.contains("quota", true) || err.contains("GPU", true)) throw QuotaError(err)
                    throw NetError(0, "HQ failed: ${err.trim().ifBlank { "GPU busy or free limit" }}")
                }
                return m.getJSONObject("output").getJSONArray("data")
            }
        }
        throw NetError(0, "HQ stream ended")
    }

    /** Blocking: returns GLB bytes for the object in [image]. */
    fun make(image: File, progress: (String) -> Unit): ByteArray {
        val ids = fnIds()
        val session = java.util.UUID.randomUUID().toString().replace("-", "").take(11)
        val path = upload(image)
        val fd = JSONObject().put("path", path).put("meta", JSONObject().put("_type", "gradio.FileData")).put("orig_name", image.name).put("mime_type", "image/jpeg")
        try { call(ids, "start_session", JSONArray(), session, 60_000) } catch (e: QuotaError) { throw e } catch (_: Exception) {}
        val pre = call(ids, "preprocess_image", JSONArray().put(fd), session, 120_000).get(0)
        progress("Photo se 3D bana raha hoon, ek minute lagega.")
        val out = call(ids, "generate_and_extract_glb",
            JSONArray().put(pre).put(JSONArray()).put(Random.nextInt(0, 100000)).put(7.5).put(12).put(3.0).put(12).put("stochastic").put(0.95).put(1024),
            session, 300_000)
        val glbInfo = (1 until out.length()).asSequence().mapNotNull { out.optJSONObject(it) }.firstOrNull { it.optString("path").endsWith(".glb") || it.optString("url").endsWith(".glb") }
            ?: throw NetError(0, "no glb in result")
        val url = glbInfo.optString("url").ifBlank { "$BASE/gradio_api/file=" + glbInfo.getString("path") }
        val c = conn(url, timeoutMs = 120_000)
        if (c.responseCode !in 200..299) throw NetError(c.responseCode, "glb download")
        return c.inputStream.use { it.readBytes() }
    }

    /** Object photo for image-to-3D: one centred object on a plain background. */
    fun photo(subject: String, progress: (String) -> Unit): ByteArray {
        val base = ImageGen.enhance(subject)
        val prompt = "$base. Single object only, full view, centered, three-quarter angle, plain white studio background, no text, product render"
        var lastErr = "image"
        for (attempt in 0 until 3) {
            val r = Net.getBytes(ImageGen.pollinationsUrl(prompt, Random.nextInt(1, 999_999)), 120_000)
            if (r.code in 200..299 && r.type.startsWith("image") && r.body.size > 5000) return r.body
            lastErr = "HTTP ${r.code}"
            val w = ImageGen.retryAfter(String(r.body.take(600).toByteArray())) ?: 15
            if (w > 75) break
            progress("Free image server busy hai, ${w + 1} second ruk raha hoon.")
            Thread.sleep((w + 1) * 1000L)
        }
        throw NetError(0, lastErr)
    }
}

/** Sends a creation on WhatsApp (to a contact, to himself, or via WhatsApp's picker) or by email. */
object Sender {
    private val ctx: Context get() = Assistant.app
    private val name get() = Prefs.userName.ifBlank { "Boss" }
    private fun say(s: String) = Assistant.say(s)

    private fun waPackage(): String? {
        for (p in listOf("com.whatsapp", "com.whatsapp.w4b")) {
            try { ctx.packageManager.getPackageInfo(p, 0); return p } catch (_: Exception) {}
        }
        return null
    }

    private fun gmailInstalled(): Boolean = try { ctx.packageManager.getPackageInfo("com.google.android.gm", 0); true } catch (_: Exception) { false }

    fun buildIntent(files: List<File>, text: String?): Intent {
        val uris = ArrayList(files.map { ShareProvider.uri(it) })
        val i = if (uris.size == 1) {
            Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, uris[0]).setType(ShareProvider.mime(files[0].name))
        } else {
            Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris).setType("*/*")
        }
        if (text != null) i.putExtra(Intent.EXTRA_TEXT, text)
        val clip = ClipData.newRawUri("jarvis", uris[0])
        for (u in uris.drop(1)) clip.addItem(ClipData.Item(u))
        i.clipData = clip
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        return i
    }

    private fun caption(c: Creation) = if (c.isModel) "Karen ne banaya 3D model: ${c.title} (.glb file kisi bhi 3D viewer mein khulegi)" else "Karen ne banayi image: ${c.title}"

    fun send(c: Creation, via: SendVia, to: String?) {
        if (!c.ready()) { say(if (c.isModel) "3D model abhi ready nahi hua, ek second." else "Image file nahi mili."); return }
        when (via) {
            SendVia.WHATSAPP -> whatsApp(c, to)
            SendVia.EMAIL -> email(c, to)
        }
    }

    private fun whatsApp(c: Creation, to: String?) {
        val pkg = waPackage() ?: run { say("Phone mein WhatsApp nahi mila."); return }
        var number: String? = null
        var label = ""
        if (to != null) {
            val ct = Actions.findContact(to)
            if (ct == null) say("Contacts mein \"$to\" nahi mila, WhatsApp mein khud chun lo.")
            else { number = ct.number; label = ct.name }
        } else if (Prefs.myWhatsApp.isNotBlank()) {
            number = Prefs.myWhatsApp; label = "aapko"
        }
        val i = buildIntent(c.shareFiles(), caption(c)).setPackage(pkg)
        if (number != null) i.putExtra("jid", Actions.waNumber(number) + "@s.whatsapp.net")
        val auto = number != null && JarvisAccessibilityService.instance != null && Prefs.autoSendWhatsApp
        if (auto) JarvisAccessibilityService.armWhatsAppSend(pkg) { ok ->
            if (ok) say(if (label == "aapko") "WhatsApp pe bhej diya, $name." else "$label ko WhatsApp pe bhej diya.")
            else say("Send button nahi mila, khud Send dabao.")
        }
        if (!Actions.launch(i)) { say("WhatsApp khul nahi paya."); return }
        when {
            auto -> Assistant.addLog("Karen", "WhatsApp → ${label.ifBlank { "chat" }}: ${c.title}")
            number != null -> say("WhatsApp mein ${if (label == "aapko") "aapki chat" else "$label ki chat"} khol di, bas Send dabao.")
            else -> say("WhatsApp khol diya. Contact chuno, khud ko bhejna ho toh upar wala Message yourself chuno. Settings mein apna WhatsApp number daal do toh seedha bhej dunga.")
        }
    }

    fun findEmail(contactName: String): String? {
        if (contactName.contains("@")) return contactName.replace(" ", "")
        val ct = Actions.findContact(contactName) ?: return null
        return try {
            ctx.contentResolver.query(
                ContactsContract.CommonDataKinds.Email.CONTENT_URI,
                arrayOf(ContactsContract.CommonDataKinds.Email.ADDRESS),
                ContactsContract.CommonDataKinds.Email.CONTACT_ID + "=?", arrayOf(ct.id.toString()), null
            )?.use { cur -> if (cur.moveToFirst()) cur.getString(0) else null }
        } catch (_: Exception) { null }
    }

    private fun email(c: Creation, to: String?) {
        val addr = when {
            to != null -> findEmail(to) ?: run { say("$to ka email contacts mein nahi mila."); null }
            else -> Prefs.myEmail.ifBlank { null }
        }
        val i = buildIntent(c.shareFiles(), caption(c) + "\n\nPrompt: " + c.prompt.take(400))
            .putExtra(Intent.EXTRA_SUBJECT, "Karen: ${c.title}")
        if (addr != null) i.putExtra(Intent.EXTRA_EMAIL, arrayOf(addr))
        val gmail = gmailInstalled()
        val auto = addr != null && gmail && JarvisAccessibilityService.instance != null && Prefs.autoSendWhatsApp
        val launched = if (gmail) {
            i.setPackage("com.google.android.gm")
            if (auto) JarvisAccessibilityService.armWhatsAppSend("com.google.android.gm") { ok ->
                if (ok) say("Email bhej diya $addr pe.") else say("Gmail khul gaya, Send dabao.")
            }
            Actions.launch(i)
        } else Actions.launch(Intent.createChooser(i, "Email app chuno"))
        if (!launched) { say("Email app nahi khul paya."); return }
        when {
            auto -> Assistant.addLog("Karen", "Email → $addr: ${c.title}")
            addr == null && to == null -> say("Email likh diya, bas To mein address daal ke Send dabao. Settings mein apna email daal do toh agli baar seedha bhej dunga.")
            else -> say("Email ready hai${if (addr != null) " $addr ke liye" else ""}, Send dabao.")
        }
    }
}
