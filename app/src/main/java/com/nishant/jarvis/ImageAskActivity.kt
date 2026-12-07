package com.nishant.jarvis

import android.app.Activity
import android.content.ContentValues
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import kotlin.concurrent.thread

/**
 * v1.16 image understanding: "is photo mein kya hai" → pick a photo (gallery / camera / Share → JARVIS) → Gemini vision in the
 * current persona's voice, with follow-up questions on the same photo. The answer is spoken (short) and shown (full, markdown).
 */
class ImageAskActivity : Activity() {
    companion object { const val EXTRA_Q = "q"; const val EXTRA_SOURCE = "source"; private const val REQ_GALLERY = 41; private const val REQ_CAMERA = 42; private const val REQ_CAM_PERM = 43 }

    private lateinit var preview: ImageView
    private lateinit var answers: LinearLayout
    private lateinit var qField: android.widget.EditText
    private lateinit var askBtn: android.widget.Button
    private lateinit var placeholder: TextView
    var jpg: ByteArray? = null; private set
    var bitmap: Bitmap? = null; private set
    private val turns = ArrayList<Pair<String, String>>()
    private var cameraUri: Uri? = null
    private var busy = false

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        Prefs.init(this); BrainEngine.init(this)
        val (root, c, foot) = UiKit.screen(this)
        c.addView(UiKit.appBar(this, "📷 Photo se poocho", { finish() }))
        c.addView(UiKit.helper(this, "${Persona.name} photo dekh ke batayega: cheez kya hai, text padhna, homework solve, product, plant, kuch bhi."))
        val frame = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER; background = UiKit.bg(this@ImageAskActivity, UiKit.SURFACE, 18, UiKit.STROKE2, 1.5f, dashed = true); layoutParams = UiKit.lp(this@ImageAskActivity, 10, 300) }
        preview = ImageView(this).apply { scaleType = ImageView.ScaleType.FIT_CENTER; visibility = View.GONE; layoutParams = LinearLayout.LayoutParams(-1, -1) }
        placeholder = UiKit.text(this, "🖼️\nAbhi koi photo nahi\nGallery ya Camera dabao", 16f, UiKit.DIM).apply { gravity = Gravity.CENTER }
        frame.addView(placeholder); frame.addView(preview)
        c.addView(frame)
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; layoutParams = UiKit.lp(this@ImageAskActivity, 10) }
        row.addView(UiKit.secondary(this, "🖼️ Gallery") { pickGallery() }.apply { layoutParams = LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = UiKit.dp(this@ImageAskActivity, 6) } })
        row.addView(UiKit.secondary(this, "📸 Camera") { openCamera() }.apply { layoutParams = LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = UiKit.dp(this@ImageAskActivity, 6) } })
        c.addView(row)
        qField = UiKit.field(this, "Kya poochna hai? (jaise: is photo mein kya hai)", intent.getStringExtra(EXTRA_Q) ?: "Is photo mein kya hai? Short mein samjhao.")
        c.addView(qField)
        c.addView(UiKit.chips(this, listOf("Isme kya hai?", "Text padho", "Homework solve karo", "Hindi mein samjhao", "Aur detail do").map { s ->
            UiKit.chip(this, s).apply { setOnClickListener { qField.setText(s); ask() } } }))
        answers = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; layoutParams = UiKit.lp(this@ImageAskActivity, 8) }
        c.addView(answers)
        askBtn = UiKit.primary(this, "🧠 ${Persona.name} se poocho") { ask() }
        foot.addView(askBtn)
        setContentView(root)
        handleIncoming(intent, b == null)
    }

    override fun onNewIntent(i: Intent) { super.onNewIntent(i); setIntent(i); handleIncoming(i, true) }

    private fun handleIncoming(i: Intent, first: Boolean) {
        if (i.action == Intent.ACTION_SEND) { (if (Build.VERSION.SDK_INT >= 33) i.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java) else @Suppress("DEPRECATION") i.getParcelableExtra(Intent.EXTRA_STREAM))?.let { load(it); return } }
        i.getStringExtra(EXTRA_Q)?.let { qField.setText(it) }
        if (!first || jpg != null) return
        when (i.getStringExtra(EXTRA_SOURCE)) { "camera" -> openCamera(); "gallery" -> pickGallery() }
    }

    private fun pickGallery() {
        val i = Intent(Intent.ACTION_GET_CONTENT).setType("image/*").addCategory(Intent.CATEGORY_OPENABLE)
        try { startActivityForResult(Intent.createChooser(i, "Photo chuno"), REQ_GALLERY) } catch (_: Exception) { toast("Gallery nahi khuli") }
    }

    /** v1.20: JARVIS declares CAMERA in its manifest, and Android then throws SecurityException for ACTION_IMAGE_CAPTURE until
     *  the permission is granted (the 📸 button just toasted "Camera nahi khula: SecurityException"). Ask first. */
    private fun openCamera() {
        if (checkSelfPermission(android.Manifest.permission.CAMERA) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            try { requestPermissions(arrayOf(android.Manifest.permission.CAMERA), REQ_CAM_PERM) } catch (_: Exception) { toast("Camera permission nahi mili") }
            return
        }
        try {
            val i = Intent(MediaStore.ACTION_IMAGE_CAPTURE)
            if (Build.VERSION.SDK_INT >= 29) {
                val v = ContentValues().apply { put(MediaStore.Images.Media.DISPLAY_NAME, "jarvis_ask_${System.currentTimeMillis()}.jpg"); put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg"); put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/Friday") }
                cameraUri = contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, v)
                cameraUri?.let { i.putExtra(MediaStore.EXTRA_OUTPUT, it); i.addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION) }
            }
            startActivityForResult(i, REQ_CAMERA)
        } catch (e: Exception) { toast("Camera nahi khula: ${e.javaClass.simpleName}") }
    }

    override fun onRequestPermissionsResult(req: Int, perms: Array<out String>, res: IntArray) {
        super.onRequestPermissionsResult(req, perms, res)
        if (req != REQ_CAM_PERM) return
        if (res.firstOrNull() == android.content.pm.PackageManager.PERMISSION_GRANTED) openCamera()
        else toast("Camera permission nahi di. Settings › Apps › Friday › Permissions › Camera allow karo, ya Gallery use karo.")
    }

    @Deprecated("framework API")
    override fun onActivityResult(req: Int, res: Int, data: Intent?) {
        super.onActivityResult(req, res, data)
        if (res != RESULT_OK) { if (req == REQ_CAMERA) cameraUri?.let { try { contentResolver.delete(it, null, null) } catch (_: Exception) {} }; return }
        when (req) {
            REQ_GALLERY -> data?.data?.let { load(it) }
            REQ_CAMERA -> { val u = cameraUri; if (u != null) load(u) else (@Suppress("DEPRECATION") data?.extras?.get("data") as? Bitmap)?.let { setImage(it) } }
        }
    }

    private fun load(u: Uri) {
        try {
            val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            contentResolver.openInputStream(u)?.use { BitmapFactory.decodeStream(it, null, o) }
            var s = 1; while (maxOf(o.outWidth, o.outHeight) / (s * 2) >= 1280) s *= 2
            val bmp = contentResolver.openInputStream(u)?.use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = s }) }
            if (bmp == null) { toast("Photo khul nahi payi"); return }
            setImage(bmp)
            ask()
        } catch (e: Exception) { toast("Photo khul nahi payi") }
    }

    /** Public for the screen test. A new photo starts a new photo-chat. */
    fun setImage(bmp: Bitmap) {
        bitmap = bmp; jpg = PowerPack.jpeg(bmp, 1024); turns.clear(); answers.removeAllViews()
        preview.setImageBitmap(bmp); preview.visibility = View.VISIBLE; placeholder.visibility = View.GONE
    }

    private fun ask() {
        val img = jpg ?: run { toast("Pehle photo chuno"); pickGallery(); return }
        if (busy) return
        val q = qField.text.toString().trim().ifBlank { "Is photo mein kya hai?" }
        busy = true; askBtn.text = "⏳ ${Persona.name} dekh raha hai…"
        Assistant.thinking(true)
        thread(name = "image-ask") {
            val (text, ok) = try { BrainEngine.vision(img, turns.toList(), q) to true } catch (e: NetError) {
                GeminiErr.hinglish(e, BrainEngine.meter.resetIst()) to false
            } catch (e: java.io.IOException) { "Internet nahi mil raha, photo nahi bhej paya." to false
            } catch (e: Exception) { "Photo ka jawab samajh nahi aaya (${e.javaClass.simpleName}). Dobara try karo." to false }
            runOnUiThread { Assistant.thinking(false); showAnswer(q, text, ok) }
        }
    }

    /** Public for the screen test: adds one Q/A card (markdown rendered), speaks the short version, remembers the turn. */
    fun showAnswer(q: String, text: String, ok: Boolean = true, speak: Boolean = true) {
        busy = false; askBtn.text = "🧠 ${Persona.name} se poocho"
        if (ok) { turns.add(q to text); try { BrainEngine.convo.add(Prefs.persona, "[photo] $q", text) } catch (_: Exception) {} }
        val card = UiKit.box(this, warn = !ok).apply { layoutParams = UiKit.lp(this@ImageAskActivity, 10) }
        card.addView(UiKit.text(this, "🗨️ $q", 13f, UiKit.DIM))
        card.addView(TextView(this).apply { setText(MdRender.render(text, UiKit.TEXT), TextView.BufferType.SPANNABLE); textSize = 15.5f; setLineSpacing(0f, 1.15f); setTextIsSelectable(true); setPadding(0, UiKit.dp(this@ImageAskActivity, 6), 0, 0) })
        answers.addView(card)
        qField.setText("")
        if (speak) { Assistant.addLog(Persona.name, "📷 $text"); Assistant.say(SpeakShort.of(text), log = false) }
    }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()
}
