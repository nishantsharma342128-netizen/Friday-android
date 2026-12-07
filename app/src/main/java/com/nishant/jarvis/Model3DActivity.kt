package com.nishant.jarvis

import android.annotation.SuppressLint
import android.app.Activity
import android.graphics.Color
import android.os.Bundle
import android.util.Base64
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import org.json.JSONObject

/** In-app 3D viewer: generates three.js code for the request, builds it in a sandboxed WebView
 *  (no network, local three.js), auto-exports .glb + .png, and offers WhatsApp / email / save. */
class Model3DActivity : Activity(), Assistant.PartsTarget {
    companion object {
        const val EXTRA_ID = "id"
        const val EXTRA_HQ = "hq"
        /** v1.3: open straight into the exploded parts view */
        const val EXTRA_PARTS = "parts"
        /** v1.67 "isko AR mein dikhao" / "kamre mein dikhao": open straight into AR (Scene Viewer with ARCore, else camera mode). */
        const val EXTRA_AR = "ar"
        /** v1.11: the creation's image is a gallery photo: "3d" = photo -> AI 3D, "logo" = trace + extrude */
        const val EXTRA_PHOTO = "photo"
        private const val REQ_PHOTO = 4711
        private const val REQ_CAM = 4712
        private const val BUILD_TIMEOUT_MS = 25_000L
        /** creation ids being generated right now (survives the activity being recreated) */
        private val generating = HashSet<String>()
    }

    private lateinit var web: WebView
    private lateinit var status: TextView
    private var creation: Creation? = null
    private var pageReady = false
    private var repairs = 0
    private var building = false
    private var destroyed = false
    private var announced = false
    private val watchdog = Runnable { if (building) buildFailed("Timed out while building (maybe an endless loop)", reload = true) }

    @SuppressLint("SetJavaScriptEnabled", "AddJavascriptInterface")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val id = intent.getStringExtra(EXTRA_ID)
        creation = id?.let { Creations.get(it, this) }
        hq = intent.getBooleanExtra(EXTRA_HQ, false)
        photoMode = intent.getStringExtra(EXTRA_PHOTO)
        val c = creation
        if (c == null) { Toast.makeText(this, "Model nahi mila", Toast.LENGTH_SHORT).show(); finish(); return }

        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(getColor(R.color.bg)) }
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(Ui.dp(context, 14), Ui.dp(context, 8), Ui.dp(context, 14), Ui.dp(context, 4))
        }
        header.addView(Ui.title(this, "3D • " + c.title.uppercase(), 18f).apply { maxLines = 1 }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        header.addView(smallBtn("🎤") { Assistant.listenNow() })
        root.addView(header)
        status = Ui.body(this, "", dim = true, size = 12f).apply { setPadding(Ui.dp(context, 14), 0, Ui.dp(context, 14), Ui.dp(context, 4)) }
        root.addView(status)

        web = WebView(this)
        web.setBackgroundColor(Color.parseColor("#05080d"))
        web.settings.apply {
            javaScriptEnabled = true
            allowFileAccess = true          // file:///android_asset only; network is blocked below
            allowContentAccess = false
            blockNetworkLoads = true
            domStorageEnabled = false
            @Suppress("DEPRECATION")
            databaseEnabled = false
            mediaPlaybackRequiresUserGesture = true
        }
        web.webChromeClient = WebChromeClient()
        web.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) = true
        }
        web.addJavascriptInterface(Bridge(), "JarvisBridge")
        // v1.11: the viewer sits on a stage with the rear-camera preview underneath (camera mode)
        val stage = FrameLayout(this)
        camView = android.view.TextureView(this).apply { visibility = View.GONE }
        stage.addView(camView, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        stage.addView(web, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        shotBtn = Button(this).apply {
            text = "📸  Photo lo"; isAllCaps = false; textSize = 17f; setTextColor(UiKit.ON_ACCENT); visibility = View.GONE
            background = UiKit.bg(context, UiKit.ACCENT, 28); setPadding(Ui.dp(context, 22), 0, Ui.dp(context, 22), 0)
            setOnClickListener { isEnabled = false; js("JARVIS_SHOT()") }
        }
        stage.addView(shotBtn, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, Ui.dp(this, 56), Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply { bottomMargin = Ui.dp(this@Model3DActivity, 16) })
        camHint = TextView(this).apply {
            text = "1 ungli = ghumao • 2 ungli = chhota/bada aur khiskao"; textSize = 13f; setTextColor(Color.WHITE); visibility = View.GONE
            setShadowLayer(6f, 0f, 1f, Color.BLACK); setPadding(Ui.dp(context, 12), Ui.dp(context, 10), Ui.dp(context, 12), 0); gravity = Gravity.CENTER
        }
        stage.addView(camHint, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP))
        root.addView(stage, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        val bar = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(Ui.dp(context, 8), Ui.dp(context, 6), Ui.dp(context, 8), Ui.dp(context, 6)) }
        camBtn = smallBtn("📷 Camera mein dekho") { cameraButton() }
        bar.addView(camBtn)
        bar.addView(smallBtn("WhatsApp") { send(SendVia.WHATSAPP) })
        bar.addView(smallBtn("Email") { send(SendVia.EMAIL) })
        bar.addView(smallBtn("Save .glb") { saveGlb(true) })
        bar.addView(smallBtn("Save PNG") { savePng(true) })
        bar.addView(smallBtn("Rotate") { autoRotate = !autoRotate; js("JARVIS_AUTOROTATE($autoRotate)") })
        bar.addView(smallBtn("Remake") { remake() })
        bar.addView(smallBtn("✨ AI 3D") {
            val m = Creations.new(Creation.KIND_MODEL, c.title, c.prompt)
            startActivity(android.content.Intent(this, Model3DActivity::class.java).putExtra(EXTRA_ID, m.id).putExtra(EXTRA_HQ, true))
        })
        bar.addView(smallBtn("📷 Photo se 3D") { pickPhoto() })
        bar.addView(smallBtn("🕸 Wire") { js("JARVIS_WIREFRAME()") })
        bar.addView(smallBtn("🏷 Labels") { js("JARVIS_LABELS()") })
        bar.addView(smallBtn("Gallery") { startActivity(android.content.Intent(this, GalleryActivity::class.java)) })
        // ---- v1.3 parts panel: part chips, tools, typed edit box
        partsPanel = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(Ui.dp(context, 6), 0, Ui.dp(context, 6), 0) }
        partsInfo = TextView(this).apply { setTextColor(getColor(R.color.teal)); textSize = 11f; typeface = android.graphics.Typeface.MONOSPACE; setPadding(Ui.dp(context, 4), Ui.dp(context, 2), 0, 0) }
        partsPanel.addView(partsInfo)
        chips = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        chipsScroll = HorizontalScrollView(this).apply { addView(chips); isHorizontalScrollBarEnabled = false; visibility = View.GONE }
        partsPanel.addView(chipsScroll)
        val tools = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        tools.addView(smallBtn("🧩 Parts") { runParts(PartCmd.Explode) })
        tools.addView(smallBtn("Jodo") { runParts(PartCmd.Assemble) })
        tools.addView(smallBtn("Sab") { runParts(PartCmd.ShowAll) })
        tools.addView(smallBtn("↶ Undo") { runParts(PartCmd.Undo) })
        tools.addView(smallBtn("↷ Redo") { runParts(PartCmd.Redo) })
        tools.addView(smallBtn("💾 Save edit") { runParts(PartCmd.Save) })
        tools.addView(smallBtn("🎤") { Assistant.listenNow(withChirp = true) })
        partsPanel.addView(HorizontalScrollView(this).apply { addView(tools); isHorizontalScrollBarEnabled = false })
        val editRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        editBox = Ui.field(this, "Type: isko laal karo / spoiler add karo / undo", "").apply {
            imeOptions = android.view.inputmethod.EditorInfo.IME_ACTION_DONE
            setOnEditorActionListener { _, _, _ -> submitTyped(); true }
        }
        editRow.addView(editBox, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        editRow.addView(smallBtn("Go") { submitTyped() })
        partsPanel.addView(editRow)
        root.addView(partsPanel)
        root.addView(HorizontalScrollView(this).apply { addView(bar); isHorizontalScrollBarEnabled = false })
        wantParts = intent.getBooleanExtra(EXTRA_PARTS, false)

        setContentView(root)
        Perms.applyInsets(root)
        web.loadUrl("file:///android_asset/viewer3d.html")
        if (intent.getBooleanExtra(EXTRA_AR, false)) root.postDelayed({ if (!isFinishing && !camWanted) cameraButton() }, 900)   // v1.67
    }

    // ================================================================ v1.3 parts mode
    private lateinit var partsPanel: LinearLayout
    private lateinit var partsInfo: TextView
    private lateinit var chips: LinearLayout
    private lateinit var chipsScroll: HorizontalScrollView
    private lateinit var editBox: android.widget.EditText
    private var wantParts = false
    private var exploded = false
    private var edited = false
    private var aiBusy = false
    private var pendingEdit: ((Creation) -> Unit)? = null
    private class PartRow(val i: Int, val name: String, val label: String, val hidden: Boolean, val selected: Boolean)
    /** visible parts, in chip order (chip n = "part n") */
    private var partRows: List<PartRow> = emptyList()

    override fun onResume() { super.onResume(); Assistant.partsTarget = this; if (camWanted && camDevice == null) startCamera() }
    override fun onPause() { if (Assistant.partsTarget === this) Assistant.partsTarget = null; closeCamera(); super.onPause() }

    // ================================================================ v1.11 "📷 Camera mein dekho"
    private lateinit var camView: android.view.TextureView
    private lateinit var shotBtn: Button
    private lateinit var camHint: TextView
    private lateinit var camBtn: Button
    private var camWanted = false
    private var camDevice: android.hardware.camera2.CameraDevice? = null
    private var camSession: android.hardware.camera2.CameraCaptureSession? = null
    private var glbServer: LocalGlbServer? = null

    private fun cameraButton() {
        if (camWanted) { setCameraMode(false); return }
        val c = creation ?: return
        // 1. ARCore phones: Google Scene Viewer in real AR
        if (ArView.hasArCore(this) && c.glb.exists() && c.glb.length() > 0) {
            try {
                glbServer?.stop()
                val srv = LocalGlbServer(c.glb).start(); glbServer = srv
                startActivity(ArView.sceneViewerIntent(srv.url, c.title))
                return
            } catch (_: Exception) { glbServer?.stop(); glbServer = null }
        }
        // 2. everyone else: camera preview + the same model on top
        if (checkSelfPermission(android.Manifest.permission.CAMERA) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            toastS("Model ko kamre mein dekhne ke liye camera chahiye, Allow dabao 📷")
            requestPermissions(arrayOf(android.Manifest.permission.CAMERA), REQ_CAM); return
        }
        setCameraMode(true)
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode != REQ_CAM) return
        if (grantResults.firstOrNull() == android.content.pm.PackageManager.PERMISSION_GRANTED) setCameraMode(true)
        else toastS("Camera permission nahi mili. Settings › Apps › Friday › Permissions › Camera se on kar sakte ho")
    }

    private fun setCameraMode(on: Boolean) {
        camWanted = on
        camBtn.text = if (on) "✕ Camera band" else "📷 Camera mein dekho"
        shotBtn.visibility = if (on) View.VISIBLE else View.GONE; shotBtn.isEnabled = true
        camHint.visibility = if (on) View.VISIBLE else View.GONE
        web.setBackgroundColor(if (on) Color.TRANSPARENT else Color.parseColor("#05080d"))
        js("JARVIS_CAMERA($on)")
        if (on) { autoRotate = false; startCamera() } else { closeCamera(); camView.visibility = View.GONE }
    }

    @SuppressLint("MissingPermission")
    private fun startCamera() {
        camView.visibility = View.VISIBLE
        if (!camView.isAvailable) {
            camView.surfaceTextureListener = object : android.view.TextureView.SurfaceTextureListener {
                override fun onSurfaceTextureAvailable(st: android.graphics.SurfaceTexture, w: Int, h: Int) { if (camWanted) startCamera() }
                override fun onSurfaceTextureSizeChanged(st: android.graphics.SurfaceTexture, w: Int, h: Int) {}
                override fun onSurfaceTextureDestroyed(st: android.graphics.SurfaceTexture) = true
                override fun onSurfaceTextureUpdated(st: android.graphics.SurfaceTexture) {}
            }
            return
        }
        if (camDevice != null) return
        try {
            val cm = getSystemService(android.hardware.camera2.CameraManager::class.java)
            val K = android.hardware.camera2.CameraCharacteristics.LENS_FACING
            val id = cm.cameraIdList.firstOrNull { cm.getCameraCharacteristics(it).get(K) == android.hardware.camera2.CameraCharacteristics.LENS_FACING_BACK }
                ?: cm.cameraIdList.firstOrNull() ?: run { toastS("Camera nahi mila"); setCameraMode(false); return }
            val ch = cm.getCameraCharacteristics(id)
            val sizes = ch.get(android.hardware.camera2.CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
                ?.getOutputSizes(android.graphics.SurfaceTexture::class.java)?.map { it.width to it.height } ?: emptyList()
            val (bw, bh) = ArView.pickPreview(sizes, camView.width, camView.height) ?: (1280 to 720)
            val st = camView.surfaceTexture ?: return
            st.setDefaultBufferSize(bw, bh)
            val rot = if (resources.configuration.orientation == android.content.res.Configuration.ORIENTATION_PORTRAIT) 90 else 0
            val (sx, sy) = ArView.cropScale(bw, bh, camView.width, camView.height, rot)
            camView.setTransform(android.graphics.Matrix().apply { setScale(sx, sy, camView.width / 2f, camView.height / 2f) })
            cm.openCamera(id, object : android.hardware.camera2.CameraDevice.StateCallback() {
                override fun onOpened(d: android.hardware.camera2.CameraDevice) {
                    if (!camWanted || destroyed) { d.close(); return }
                    camDevice = d
                    val surface = android.view.Surface(st)
                    val req = d.createCaptureRequest(android.hardware.camera2.CameraDevice.TEMPLATE_PREVIEW).apply {
                        addTarget(surface)
                        set(android.hardware.camera2.CaptureRequest.CONTROL_AF_MODE, android.hardware.camera2.CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE)
                    }
                    @Suppress("DEPRECATION")
                    d.createCaptureSession(listOf(surface), object : android.hardware.camera2.CameraCaptureSession.StateCallback() {
                        override fun onConfigured(s: android.hardware.camera2.CameraCaptureSession) {
                            if (camDevice !== d) { s.close(); return }
                            camSession = s
                            try { s.setRepeatingRequest(req.build(), null, null) } catch (_: Exception) {}
                        }
                        override fun onConfigureFailed(s: android.hardware.camera2.CameraCaptureSession) { runOnUiThread { toastS("Camera start nahi hua"); setCameraMode(false) } }
                    }, null)
                }
                override fun onDisconnected(d: android.hardware.camera2.CameraDevice) { d.close(); if (camDevice === d) camDevice = null }
                override fun onError(d: android.hardware.camera2.CameraDevice, error: Int) {
                    d.close(); if (camDevice === d) camDevice = null
                    runOnUiThread { toastS("Camera abhi busy hai (error $error)"); setCameraMode(false) }
                }
            }, null)
        } catch (e: Exception) { toastS("Camera nahi khula: ${e.message?.take(40)}"); setCameraMode(false) }
    }

    private fun closeCamera() {
        try { camSession?.close() } catch (_: Exception) {}
        try { camDevice?.close() } catch (_: Exception) {}
        camSession = null; camDevice = null
    }

    /** 📸: camera frame (as shown) + the WebGL model layer → one PNG in Pictures/JARVIS. */
    private fun onShot(b64: String) {
        shotBtn.isEnabled = true
        try {
            val w = web.width; val h = web.height
            if (w <= 0 || h <= 0) return
            val out = android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.ARGB_8888)
            val cv = android.graphics.Canvas(out)
            camView.getBitmap(w, h)?.let { cv.drawBitmap(it, 0f, 0f, null) }
            if (b64.isNotEmpty()) {
                val raw = Base64.decode(b64, Base64.DEFAULT)
                android.graphics.BitmapFactory.decodeByteArray(raw, 0, raw.size)?.let { fg ->
                    cv.drawBitmap(fg, null, android.graphics.Rect(0, 0, w, h), android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG))
                }
            }
            val f = java.io.File(cacheDir, "ar_shot.png")
            f.outputStream().use { out.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
            val name = "JARVIS_${creation?.safeName() ?: "model"}_camera_${System.currentTimeMillis() / 1000}.png"
            val ok = PublicFiles.saveImage(this, f, name, "image/png")
            toastS(if (ok) "📸 Gallery mein save ho gaya (Pictures/Friday)" else "Photo save nahi hui")
        } catch (e: Exception) { toastS("Photo nahi bani: ${e.message?.take(40)}") }
    }

    private fun submitTyped() {
        val t = editBox.text.toString().trim()
        if (t.isEmpty()) return
        editBox.setText("")
        Assistant.addLog("YOU", t)
        if (!handlePartsText(t)) Actions.execute(CommandParser.parse(t), t)
    }

    private fun onPartsJson(json: String) {
        try {
            val o = JSONObject(json)
            val arr = o.getJSONArray("parts")
            val rows = ArrayList<PartRow>()
            for (k in 0 until arr.length()) {
                val p = arr.getJSONObject(k)
                if (p.optBoolean("removed")) continue
                rows.add(PartRow(p.getInt("i"), p.optString("name"), p.optString("label"), p.optBoolean("hidden"), p.optBoolean("selected")))
            }
            partRows = rows
            exploded = o.optBoolean("exploded")
            val msg = o.optString("msg")
            if (msg in setOf("color", "material", "scale", "move", "rotate", "hide", "unhide", "duplicate", "ai", "undo", "redo", "split")) edited = true
            if (msg == "split") say("Is model ko ${rows.size} hisson mein baant diya. Ye best effort hai, naam Part 1, Part 2 aise rakhe hain.")
            renderChips()
        } catch (_: Exception) {}
    }

    private fun renderChips() {
        chips.removeAllViews()
        val sel = partRows.filter { it.selected }
        partsInfo.text = "PARTS: ${partRows.size}" + (if (sel.isNotEmpty()) "  •  SELECTED: " + sel.joinToString(", ") { it.label } else "") + (if (exploded) "  •  EXPLODED" else "")
        chipsScroll.visibility = if (partRows.size > 1) View.VISIBLE else View.GONE
        for ((n, r) in partRows.withIndex()) {
            val b = Button(this).apply {
                text = "${n + 1}. ${r.label}" + if (r.hidden) " (hidden)" else ""
                isAllCaps = false; textSize = 12f
                setTextColor(getColor(if (r.selected) R.color.bg else R.color.cyan))
                background = getDrawable(R.drawable.btn_hud)
                if (r.selected) setBackgroundColor(getColor(R.color.cyan))
                alpha = if (r.hidden) 0.45f else 1f
                minHeight = Ui.dp(context, 38); minimumHeight = Ui.dp(context, 38)
                setPadding(Ui.dp(context, 10), 0, Ui.dp(context, 10), 0)
                setOnClickListener { selectRows(listOf(r), speak = true) }
            }
            chips.addView(b, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginEnd = Ui.dp(this@Model3DActivity, 6) })
        }
    }

    private fun say(s: String) { Assistant.say(s) }

    private fun selectRows(rows: List<PartRow>, speak: Boolean) {
        js("PARTS.select(${rows.joinToString(",", "[", "]") { it.i.toString() }})")
        if (speak) say(if (rows.size == 1) "${rows[0].label} select kar liya." else "${rows.size} parts select kiye: ${rows.take(4).joinToString(", ") { it.label }}.")
    }

    /** Which parts a spoken target means; null target = the current selection. */
    private fun targetRows(target: String?): List<PartRow>? {
        if (target == null) return partRows.filter { it.selected }
        val idx = PartMatcher.resolve(target, partRows.map { it.name }, partRows.map { it.label })
        return idx.map { partRows[it] }
    }

    private fun labels(rows: List<PartRow>) = when {
        rows.size == 1 -> rows[0].label
        rows.size <= 3 -> rows.joinToString(" aur ") { it.label }
        else -> "${rows.size} parts"
    }

    override fun handlePartsText(text: String): Boolean {
        if (destroyed || !pageReady) return false
        val pc = PartsParser.parse(text)
        if (pc == null) {
            val m = CommandParser.parse(text)
            if (m is Cmd.SendLast) { sendEdited(m.via, m.to); return true }
            return false
        }
        return runParts(pc)
    }

    private fun needParts(): Boolean {
        if (partRows.size > 1) return true
        say("Pehle parts dikhata hoon.")
        runParts(PartCmd.Explode)
        return false
    }

    private fun runParts(pc: PartCmd): Boolean {
        if (!pageReady || building) { say("Model abhi ban raha hai, ek second ruko."); return true }
        fun withTarget(target: String?, act: (List<PartRow>) -> Unit) {
            val rows = targetRows(target)
            when {
                rows == null || (rows.isEmpty() && target == null) -> say("Pehle koi part select karo, tap karke ya bolo jaise wheel select karo.")
                rows.isEmpty() -> say("$target naam ka part nahi mila. Parts list mein se naam bolo, ya part number.")
                else -> act(rows)
            }
        }
        fun arr(rows: List<PartRow>) = rows.joinToString(",", "[", "]") { it.i.toString() }
        when (pc) {
            is PartCmd.Explode -> {
                js("PARTS.explode(true)")
                if (partRows.size > 1) say("Ye rahe saare ${partRows.size} parts. Kisi part pe tap karo, ya uska naam bolo.")
                else say("Is model ko parts mein tod raha hoon.")
            }
            is PartCmd.Assemble -> { js("PARTS.explode(false)"); say("Saare parts wapas jod diye.") }
            is PartCmd.ShowAll -> { js("PARTS.select([])"); say("Pura model dikha raha hoon.") }
            is PartCmd.Unhide -> { js("PARTS.unhide()"); say("Chhupe hue parts wapas aa gaye.") }
            is PartCmd.Undo -> web.evaluateJavascript("PARTS.undo()") { v -> say(if (v == "1") "Undo kar diya." else "Undo karne ko kuch nahi hai.") }
            is PartCmd.Redo -> web.evaluateJavascript("PARTS.redo()") { v -> say(if (v == "1") "Redo kar diya." else "Redo karne ko kuch nahi hai.") }
            is PartCmd.Save -> exportEdited { e -> say("Edit save ho gaya. Gallery mein ${e.title} naam se hai, aur .glb file Download Friday folder mein.") }
            is PartCmd.ResetView -> js("PARTS.resetView()")
            is PartCmd.Zoom -> js("PARTS.zoom(${pc.zoomIn})")
            is PartCmd.Select -> {
                if (partRows.size <= 1) { needParts(); return true }
                val rows = targetRows(pc.target).orEmpty()
                if (rows.isEmpty()) {
                    if (pc.target.startsWith("part ")) { say("Ye part number nahi hai. Total ${partRows.size} parts hain."); return true }
                    return false
                }
                selectRows(rows, speak = true)
            }
            is PartCmd.Color -> withTarget(pc.target) { r -> js("PARTS.color(${arr(r)},'${pc.hex}')"); say("Ho gaya, ${labels(r)} ab ${colorSay(pc.name)} hai.") }
            is PartCmd.Material -> withTarget(pc.target) { r -> js("PARTS.material(${arr(r)},'${pc.kind}')"); say("${labels(r)} ab ${matSay(pc.kind)} hai.") }
            is PartCmd.Scale -> withTarget(pc.target) { r -> js("PARTS.scale(${arr(r)},${pc.factor})"); say(if (pc.factor >= 1f) "${labels(r)} bada kar diya." else "${labels(r)} chhota kar diya.") }
            is PartCmd.Move -> withTarget(pc.target) { r -> js("PARTS.move(${arr(r)},${pc.dx},${pc.dy},${pc.dz})"); say("${labels(r)} khiska diya.") }
            is PartCmd.Rotate -> withTarget(pc.target) { r -> js("PARTS.rotate(${arr(r)},'${pc.axis}',${pc.degrees})"); say("${labels(r)} ${Math.abs(pc.degrees).toInt()} degree ghuma diya.") }
            is PartCmd.Hide -> withTarget(pc.target) { r -> js("PARTS.hide(${arr(r)})"); say("${labels(r)} hata diya. Wapas chahiye to bolo undo karo.") }
            is PartCmd.Duplicate -> withTarget(pc.target) { r -> js("PARTS.duplicate(${arr(r)})"); say("${labels(r)} ki copy bana di.") }
            is PartCmd.AiEdit -> aiEdit(pc)
        }
        return true
    }

    private fun colorSay(n: String) = when (n) { "red", "lal", "surkh" -> "laal"; "blue", "nila", "neeli", "neele" -> "neela"; "green", "hari", "hare" -> "hara"; "yellow", "pila", "peeli", "peele" -> "peela"
        "black", "kala", "kaali", "kali", "kaale" -> "kaala"; "white", "safaid", "sufaid" -> "safed"; else -> if (n.startsWith("#")) "naye colour ka" else n }
    private fun matSay(k: String) = when (k) { "chrome" -> "chrome jaisa chamkila"; "metal" -> "metal ka"; "glass" -> "kaanch jaisa"; "matte" -> "matte finish"; "glow" -> "glow karta hua"
        "gold" -> "sone jaisa"; "wood" -> "lakdi ka"; "rubber" -> "rubber ka"; "plastic" -> "plastic ka"; "carbon" -> "carbon fibre ka"; else -> k }

    private fun aiEdit(pc: PartCmd.AiEdit) {
        val c = creation ?: return
        if (Prefs.apiKey.isBlank()) { say("Is edit ke liye Gemini key chahiye. Settings mein key daal do. Colour, size, move jaise edits bina key ke chalte hain."); return }
        if (aiBusy) { say("Ek edit abhi chal raha hai, thoda ruko."); return }
        val targetRows = if (pc.target != null) targetRows(pc.target).orEmpty() else partRows.filter { it.selected }
        if (!pc.add && targetRows.isEmpty()) {
            if (pc.target != null) { say("${pc.target} naam ka part nahi mila."); return }
        }
        val add = pc.add || targetRows.isEmpty()
        aiBusy = true
        say(if (add) "Bana ke laga raha hoon boss, 10 se 20 second." else "${labels(targetRows)} naye design mein bana raha hoon, 10 se 20 second.")
        setStatus("AI edit: ${pc.instruction.take(60)}…")
        js("JARVIS_BUSY(true,'EDITING PART…')")
        web.evaluateJavascript("PARTS.info()") { infoRaw ->
            val info = try { org.json.JSONTokener(infoRaw).nextValue() as? String ?: "{}" } catch (_: Exception) { "{}" }
            val desc = if (targetRows.isEmpty()) null else targetRows.joinToString(", ") { "${it.label} (${it.name})" }
            val idx = targetRows.joinToString(",", "[", "]") { it.i.toString() }
            val label = if (add) null else targetRows.firstOrNull()?.name?.replace(Regex("_?(?:FL|FR|RL|RR|L|R|\\d+)$"), "")
            Assistant.io.execute {
                var code: String? = null; var err: String? = null; var result = "ERR no code"
                for (attempt in 0..1) {
                    try {
                        code = Model3D.generatePart(pc.instruction, c.title, info, add, desc, code, err)
                    } catch (e: Exception) { err = e.message ?: e.toString(); if (e is NetError && (e.code == 401 || e.code == 429 || e.code == -1)) break; continue }
                    val latch = java.util.concurrent.CountDownLatch(1)
                    val cc = code!!
                    runOnUiThread {
                        if (destroyed) { latch.countDown(); return@runOnUiThread }
                        web.evaluateJavascript("PARTS.addCode(${JSONObject.quote(cc)},'${if (add) "add" else "replace"}',$idx,${if (label == null) "null" else JSONObject.quote(label)})") { v ->
                            result = try { org.json.JSONTokener(v).nextValue() as? String ?: "ERR" } catch (_: Exception) { "ERR" }
                            latch.countDown()
                        }
                    }
                    latch.await(20, java.util.concurrent.TimeUnit.SECONDS)
                    if (result == "ok") break
                    err = result.removePrefix("ERR ")
                }
                runOnUiThread {
                    aiBusy = false
                    if (destroyed) return@runOnUiThread
                    js("JARVIS_BUSY(false)")
                    if (result == "ok") { setStatus("AI edit done • undo karo = wapas"); say("Ho gaya boss! Pasand nahi aaya to bolo undo karo.") }
                    else {
                        setStatus("AI edit failed: ${(err ?: result).take(80)}")
                        say(when {
                            (err ?: "").contains("429") || (err ?: "").contains("quota") -> "Free AI limit abhi khatam hai, thodi der baad try karo."
                            else -> "Ye edit nahi ban paya. Thoda simple bolo, jaise isme spoiler add karo."
                        })
                    }
                }
            }
        }
    }

    /** Exports the edited scene as a NEW gallery creation ("... (edited)") with .glb + .png. */
    private fun exportEdited(then: (Creation) -> Unit) {
        if (creation == null) return
        pendingEdit = then
        setStatus("Saving edited model…")
        js("JARVIS_EXPORT()")
    }

    private fun sendEdited(via: SendVia, to: String?) {
        val c = creation ?: return
        if (!edited) { if (c.ready()) Sender.send(c, via, to) else say("Model abhi ready nahi hai."); return }
        exportEdited { e -> Sender.send(e, via, to) }
    }

    private var autoRotate = true
    private var hq = false
    // v1.11
    private var photoMode: String? = null
    private var oldOnly = false
    private var routeNote: String? = null
    private var specOut: Gen3D.Out? = null
    private var critiques = 0

    private fun smallBtn(label: String, onClick: () -> Unit) = Button(this).apply {
        text = label; isAllCaps = false; textSize = 13f
        setTextColor(getColor(R.color.cyan)); background = getDrawable(R.drawable.btn_hud)
        minWidth = 0; minimumWidth = 0
        setPadding(Ui.dp(context, 12), 0, Ui.dp(context, 12), 0)
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, Ui.dp(context, 40)).apply { marginEnd = Ui.dp(context, 6) }
        setOnClickListener { onClick() }
    }

    private fun js(s: String) { if (!destroyed) web.evaluateJavascript(s, null) }

    private fun setStatus(s: String) { if (!destroyed) status.text = s }

    /** Page loaded: build if the code exists, else generate it. */
    private fun start() {
        val c = creation ?: return
        if (c.code.exists() && c.code.length() > 0) build(c.code.readText())
        else if (c.glb.exists() && c.glb.length() > 0) loadGlb()
        else if (photoMode == "logo" && c.image.exists()) traceLogo()
        else if (hq || photoMode == "3d") generateHq()
        else generate(null, null)
    }

    private fun generate(prev: String?, error: String?) {
        val c = creation ?: return
        if (prev == null && error == null && !oldOnly) { generateSmart(); return }
        js("JARVIS_BUSY(true, ${JSONObject.quote(if (error == null) "DESIGNING " + c.title.uppercase() + "…" else "FIXING MODEL…")})")
        setStatus(if (error == null) "Friday design kar raha hai… (20-40 sec)" else "Error mila, theek kar raha hoon…")
        synchronized(generating) {
            if (!generating.add(c.id) && error == null) {
                // another screen instance is already generating this one: wait for its file
                val poll = object : Runnable { override fun run() {
                    if (destroyed) return
                    if (c.code.exists() && c.code.length() > 0) build(c.code.readText()) else if (synchronized(generating) { generating.contains(c.id) }) web.postDelayed(this, 1500) else { js("JARVIS_BUSY(false)"); setStatus("Nahi ban paya. Remake dabao.") }
                } }
                web.postDelayed(poll, 1500)
                return
            }
        }
        Assistant.io.execute {
            val result = try { Result.success(Model3D.generate(c.prompt, prev, error)) } catch (e: Exception) { Result.failure(e) }
            synchronized(generating) { generating.remove(c.id) }
            result.onSuccess { c.code.writeText(it) }
            runOnUiThread {
                result.onSuccess { if (!destroyed) build(it) }
                result.onFailure { e ->
                    val why = (e as? NetError)?.let { "${it.code} ${it.message}" } ?: (e.message ?: e.javaClass.simpleName)
                    setStatus("Nahi ban paya: ${why.take(80)}")
                    js("JARVIS_BUSY(false)")
                    Actions.on3DFailed(c, why)
                }
            }
        }
    }

    /** v1.11 AI route: photo (generated from the prompt, or his gallery photo) -> free image-to-3D Spaces with fallback.
     *  Falls back to the accurate procedural model on quota / failure. */
    private fun generateHq() {
        val c = creation ?: return
        js("JARVIS_BUSY(true, ${JSONObject.quote("AI: PHOTO → 3D…")})")
        setStatus(if (c.image.exists()) "AI 3D: photo se 3D bana raha hoon (1-3 min)…" else "AI 3D: pehle photo, phir 3D (1-3 min)…")
        Assistant.io.execute {
            val r = try {
                if (!c.image.exists() || c.image.length() == 0L) {
                    val img = HQ3D.photo(c.prompt) { p -> runOnUiThread { setStatus(p) } }
                    c.image.writeBytes(img)
                }
                Result.success(Img3D.make(c.image) { p -> runOnUiThread { if (!destroyed) { setStatus(p); js("JARVIS_PROGRESS(${JSONObject.quote("AI: PHOTO → 3D…")}, ${JSONObject.quote(p)})") } } })
            } catch (e: Exception) { Result.failure(e) }
            runOnUiThread {
                if (destroyed) return@runOnUiThread
                r.onSuccess { res -> c.glb.writeBytes(res.glb); routeNote = "AI 3D: ${res.provider} (${res.seconds}s)"; saveGlb(false); loadGlb() }
                r.onFailure { e ->
                    Assistant.addLog("SYS", "AI 3D: ${e.message?.take(160)}")
                    val line = if (e is Img3D.QuotaError) Img3D.quotaLine(e.waitSec) else "Free AI-3D servers abhi busy hain, built-in accurate model bana raha hoon."
                    Assistant.say(line); setStatus(line)
                    hq = false; photoMode = null
                    generateSmart()
                }
            }
        }
    }

    /** v1.11 text ladder: logo/icon/emoji vector -> built-in template -> Gemini part spec -> free AI part spec -> old code path. */
    private fun generateSmart() {
        val c = creation ?: return
        js("JARVIS_BUSY(true, ${JSONObject.quote("DESIGNING " + c.title.uppercase() + "…")})")
        setStatus("Friday design kar raha hai…")
        Assistant.io.execute {
            val r: Result<Pair<String, String>> = try {
                val kind = Logo3D.detect(c.prompt)
                if (kind != null) {
                    val spec = Logo3D.resolve(kind, c.title, cacheDir) { p -> runOnUiThread { setStatus(p) } }
                        ?: Logo3D.aiSvg((kind as? Logo3D.Kind.Generic)?.subject ?: c.prompt)?.let { Logo3D.aiSpec(c.title, it) }
                    if (spec != null) Result.success(spec.toString() to (if (kind is Logo3D.Kind.Emoji) "Emoji: asli vector shape" else "Logo: asli vector shape + brand colours"))
                    else Result.success(specRoute(c))
                } else Result.success(specRoute(c))
            } catch (e: Exception) { Result.failure(e) }
            runOnUiThread {
                if (destroyed) return@runOnUiThread
                r.onSuccess { (code, note) -> c.code.writeText(code); routeNote = note; build(code) }
                r.onFailure { e -> Assistant.addLog("SYS", "3D ladder: ${e.message?.take(120)}"); oldOnly = true; generate(null, null) }
            }
        }
    }

    private fun specRoute(c: Creation): Pair<String, String> {
        val out = Gen3D.spec(c.prompt) { p -> runOnUiThread { setStatus(p) } }
        specOut = out
        val note = when {
            out.route.startsWith("template:") -> "Built-in accurate ${out.route.removePrefix("template:")} (asli size) • ✨ AI 3D se photo-jaisa bhi bana sakte ho"
            out.route == "gemini" -> "Gemini parts plan • " + Spec3D.summary(out.report)
            else -> "Free AI parts plan • " + Spec3D.summary(out.report)
        }
        return out.spec.json().toString() to note
    }

    /** Gemini looks at the render and fixes the part list (max 2 rounds, only for AI-written specs, only when his key works). */
    private fun maybeCritique() {
        val c = creation ?: return
        val out = specOut ?: return
        if (critiques >= 2 || Prefs.apiKey.isBlank() || out.route.startsWith("template")) return
        critiques++
        web.evaluateJavascript("JARVIS_PNG()") { v ->
            val b64 = v?.trim('"'); if (b64.isNullOrBlank() || b64 == "null") return@evaluateJavascript
            setStatus("Gemini model ko dekh ke check kar raha hai (${critiques}/2)…")
            Assistant.io.execute {
                val better = try { Gen3D.critique(c.prompt, out.spec, Base64.decode(b64, Base64.DEFAULT)) } catch (_: Exception) { null }
                runOnUiThread {
                    if (destroyed) return@runOnUiThread
                    if (better == null) { critiques = 2; setStatus((routeNote ?: "") + " • Gemini check ✓"); return@runOnUiThread }
                    specOut = Gen3D.Out(better, Spec3D.validateAndRepair(better, repair = false), out.route)
                    val code = better.json().toString(); c.code.writeText(code); c.glb.delete(); c.png.delete()
                    routeNote = "Gemini ne render dekh ke ${critiques} baar sudhaara"
                    build(code)
                }
            }
        }
    }

    /** Gallery photo of a logo/icon -> traced colour layers -> extruded. */
    private fun traceLogo() {
        val c = creation ?: return
        if (!pageReady) return
        routeNote = "Photo se logo trace kiya (colours alag layers)"
        js("JARVIS_TRACE_LOGO(\"${Base64.encodeToString(c.image.readBytes(), Base64.NO_WRAP)}\", ${JSONObject.quote(c.title)})")
    }

    private fun pickPhoto() {
        val i = if (android.os.Build.VERSION.SDK_INT >= 33) android.content.Intent(android.provider.MediaStore.ACTION_PICK_IMAGES).setType("image/*")
                else android.content.Intent(android.content.Intent.ACTION_GET_CONTENT).setType("image/*")
        try { startActivityForResult(i, REQ_PHOTO) } catch (_: Exception) { startActivityForResult(android.content.Intent(android.content.Intent.ACTION_GET_CONTENT).setType("image/*"), REQ_PHOTO) }
    }

    @Deprecated("platform API")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: android.content.Intent?) {
        @Suppress("DEPRECATION") super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != REQ_PHOTO || resultCode != RESULT_OK) return
        val uri = data?.data ?: return
        android.app.AlertDialog.Builder(this).setTitle("Is photo ka 3D?")
            .setItems(arrayOf("🧸 Asli cheez (photo → AI 3D model)", "🔷 Logo / icon (shape trace karke 3D)")) { _, which -> openPhoto(uri, if (which == 0) "3d" else "logo") }
            .show()
    }

    private fun openPhoto(uri: android.net.Uri, mode: String) {
        try {
            val m = Creations.new(Creation.KIND_MODEL, if (mode == "logo") "Photo logo" else "Photo 3D", "photo")
            val bmp = contentResolver.openInputStream(uri)!!.use { android.graphics.BitmapFactory.decodeStream(it) } ?: throw IllegalStateException("photo")
            val s = 1024f / maxOf(bmp.width, bmp.height)
            val sc = if (s < 1f) android.graphics.Bitmap.createScaledBitmap(bmp, (bmp.width * s).toInt(), (bmp.height * s).toInt(), true) else bmp
            m.image.outputStream().use { sc.compress(android.graphics.Bitmap.CompressFormat.JPEG, 92, it) }
            startActivity(android.content.Intent(this, Model3DActivity::class.java).putExtra(EXTRA_ID, m.id).putExtra(EXTRA_PHOTO, mode))
        } catch (e: Exception) { toastS("Photo nahi khuli: ${e.message?.take(40)}") }
    }

    private fun loadGlb() {
        val c = creation ?: return
        if (!pageReady) return
        building = true
        web.removeCallbacks(watchdog)
        web.postDelayed(watchdog, BUILD_TIMEOUT_MS * 2)
        setStatus("Loading HQ model…")
        val b64 = Base64.encodeToString(c.glb.readBytes(), Base64.NO_WRAP)
        js("JARVIS_LOAD_GLB(\"$b64\", ${JSONObject.quote(c.title)})")
    }

    private fun build(code: String) {
        val c = creation ?: return
        if (!pageReady) return
        building = true
        web.removeCallbacks(watchdog)
        web.postDelayed(watchdog, BUILD_TIMEOUT_MS)
        setStatus("Building…")
        when {
            Gen3D.isSpec(code) -> js("JARVIS_BUILD_SPEC(${JSONObject.quote(code)}, ${JSONObject.quote(c.title)})")
            Gen3D.isLogo(code) -> js("JARVIS_BUILD_LOGO(${JSONObject.quote(code)}, ${JSONObject.quote(c.title)})")
            else -> js("JARVIS_BUILD(${JSONObject.quote(code)}, ${JSONObject.quote(c.title)})")
        }
    }

    private fun builtOk(meshes: Int) {
        building = false
        web.removeCallbacks(watchdog)
        val c = creation ?: return
        setStatus((routeNote?.let { "$it\n" } ?: "") + "Ready: $meshes meshes • tap 🧩 Parts ya bolo \"parts dikhao\"")
        maybeCritique()
        if (wantParts) { wantParts = false; web.postDelayed({ if (!destroyed) js("PARTS.explode(true)") }, 400) }
        if (!c.glb.exists()) js("JARVIS_EXPORT()")
        else if (!c.png.exists()) {
            web.evaluateJavascript("JARVIS_PNG()") { v ->
                val b64 = v?.trim('"')
                if (!b64.isNullOrBlank() && b64 != "null") try { c.png.writeBytes(Base64.decode(b64, Base64.DEFAULT)); savePng(false) } catch (_: Exception) {}
                announceReady()
            }
        } else announceReady()
    }

    private fun buildFailed(err: String, reload: Boolean = false) {
        building = false
        web.removeCallbacks(watchdog)
        val c = creation ?: return
        Assistant.addLog("SYS", "3D build error: ${err.take(120)}")
        if (!c.code.exists() && c.glb.exists()) {
            // v1.11: an AI-3D GLB that will not load -> keep going with the accurate procedural model
            c.glb.delete(); setStatus("AI 3D file load nahi hui, accurate model bana raha hoon…"); hq = false; generateSmart(); return }
        val code = if (c.code.exists()) c.code.readText() else ""
        if (Gen3D.isSpec(code) || Gen3D.isLogo(code)) { Assistant.addLog("SYS", "3D spec build: ${err.take(120)}"); c.code.delete(); oldOnly = true; generate(null, null); return }
        if (repairs < 1) {
            repairs++
            val prev = if (c.code.exists()) c.code.readText() else null
            if (reload) { pageReady = false; pendingAfterReload = { generate(prev, err) }; web.reload() }
            else generate(prev, err)
        } else {
            setStatus("Model build nahi hua: ${err.take(80)}. Remake dabao.")
            Actions.on3DFailed(c, err)
        }
    }

    private var pendingAfterReload: (() -> Unit)? = null

    private fun exported(glbB64: String, pngB64: String) {
        val c = creation ?: return
        val pe = pendingEdit
        if (pe != null) {
            pendingEdit = null
            try {
                val e = Creations.new(Creation.KIND_MODEL, c.title.removeSuffix(" (edited)") + " (edited)", c.prompt)
                e.glb.writeBytes(Base64.decode(glbB64, Base64.DEFAULT))
                e.png.writeBytes(Base64.decode(pngB64, Base64.DEFAULT))
                PublicFiles.saveDownload(this, e.glb, "JARVIS_${e.safeName()}_${e.id}.glb", "model/gltf-binary")
                PublicFiles.saveImage(this, e.png, "JARVIS_${e.safeName()}_${e.id}.png", "image/png")
                edited = false
                setStatus("Saved edit • Gallery + Download/Friday (${e.glb.length() / 1024} KB)")
                pe(e)
            } catch (ex: Exception) { setStatus("Save error: ${ex.message?.take(60)}"); say("Edit save nahi ho paya.") }
            return
        }
        try {
            c.glb.writeBytes(Base64.decode(glbB64, Base64.DEFAULT))
            c.png.writeBytes(Base64.decode(pngB64, Base64.DEFAULT))
            saveGlb(false); savePng(false)
            setStatus("Ready • saved: Download/Friday/${glbName()} (${c.glb.length() / 1024} KB)")
        } catch (e: Exception) {
            setStatus("Export error: ${e.message?.take(60)}")
        }
        announceReady()
    }

    private fun announceReady() {
        if (announced) return
        announced = true
        val c = creation ?: return
        if (Actions.pendingSend.containsKey(c.id)) Actions.on3DReady(c)
    }

    private fun glbName() = creation?.let { "JARVIS_${it.safeName()}_${it.id}.glb" } ?: "model.glb"

    private fun saveGlb(toast: Boolean) {
        val c = creation ?: return
        if (!c.glb.exists()) { if (toast) toastS("Model abhi ready nahi"); return }
        val ok = PublicFiles.saveDownload(this, c.glb, glbName(), "model/gltf-binary")
        if (toast) toastS(if (ok) "Saved: Download/Friday/${glbName()}" else "Save nahi hua")
    }

    private fun savePng(toast: Boolean) {
        val c = creation ?: return
        if (toast && c.code.exists()) {
            // fresh screenshot from the current angle
            web.evaluateJavascript("JARVIS_PNG()") { v ->
                val b64 = v?.trim('"')
                if (!b64.isNullOrBlank() && b64 != "null") try { c.png.writeBytes(Base64.decode(b64, Base64.DEFAULT)) } catch (_: Exception) {}
                val ok = c.png.exists() && PublicFiles.saveImage(this, c.png, "JARVIS_${c.safeName()}_${System.currentTimeMillis()}.png", "image/png")
                toastS(if (ok) "Screenshot saved: Pictures/Friday" else "Save nahi hua")
            }
            return
        }
        if (c.png.exists()) PublicFiles.saveImage(this, c.png, "JARVIS_${c.safeName()}_${c.id}.png", "image/png")
    }

    private fun send(via: SendVia) {
        val c = creation ?: return
        if (!c.ready()) { toastS("Model abhi ready nahi"); return }
        sendEdited(via, null)
    }

    private fun remake() {
        val c = creation ?: return
        val wasHq = !c.code.exists() && c.glb.exists()
        c.code.delete(); c.glb.delete(); c.png.delete()
        repairs = 0; announced = true; critiques = 0; specOut = null; oldOnly = false
        if (wasHq) generateHq() else generate(null, null)
    }

    private fun toastS(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()

    override fun onDestroy() {
        closeCamera(); glbServer?.stop()
        destroyed = true
        if (::web.isInitialized) { web.removeCallbacks(watchdog); web.destroy() }
        super.onDestroy()
    }

    /** Called from viewer3d.html (on the WebView's JS thread). */
    inner class Bridge {
        @JavascriptInterface fun onReady() { runOnUiThread {
            pageReady = true
            val p = pendingAfterReload
            pendingAfterReload = null
            if (p != null) p() else start()
        } }
        @JavascriptInterface fun onBuilt(meshes: Int) { runOnUiThread { builtOk(meshes) } }
        @JavascriptInterface fun onBuildError(err: String) { runOnUiThread { buildFailed(err) } }
        @JavascriptInterface fun onExport(glbB64: String, pngB64: String) { runOnUiThread { exported(glbB64, pngB64) } }
        @JavascriptInterface fun onParts(json: String) { runOnUiThread { if (!destroyed) onPartsJson(json) } }
        @JavascriptInterface fun onPartTap(i: Int) { runOnUiThread {
            if (destroyed) return@runOnUiThread
            partRows.firstOrNull { it.i == i }?.let { Assistant.say("${it.label}.", log = false) }
        } }
        /** v1.11: a traced gallery logo, saved so the model rebuilds offline next time. */
        @JavascriptInterface fun onTraced(json: String) { runOnUiThread { creation?.let { if (!destroyed) it.code.writeText(json) } } }
        /** v1.11 camera mode: the model layer as PNG for the 📸 composite. */
        @JavascriptInterface fun onShot(b64: String) { runOnUiThread { if (!destroyed) onShot(b64) } }
        @JavascriptInterface fun onExportError(err: String) { runOnUiThread { setStatus("Export error: ${err.take(80)}"); announceReady() } }
    }
}
