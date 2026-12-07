package com.nishant.jarvis

import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Base64
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import org.json.JSONObject
import java.io.File
import kotlin.concurrent.thread

/**
 * v1.15 "3D Scene Studio" (his 7:45 PM ask: "kya poora 3D scene create kar sakta hai"). Describe a scene by voice/text → many
 * objects + lights + sky (Gemini, or the offline composer) → orbit/pan/pinch, double-tap reset, tap an object and say/type an
 * edit ("lamp ko left karo", "plant hata do", "light blue karo", "raat se din karo") → reel export with a camera move
 * (1080x1920, 30 fps, 6-12 s, optional music) saved through the verified gallery path → Meri Videos / FRIDAY handoff.
 */
@android.annotation.SuppressLint("ResourceType") // literal RadioButton ids (200/300 series) are intentional
class SceneActivity : Activity(), Assistant.SceneTarget {
    companion object {
        const val EXTRA_PROMPT = "prompt"; const val EXTRA_ID = "scene_id"; const val EXTRA_VIDEO = "video"; const val EXTRA_EDIT = "edit"
        val EXAMPLES = listOf("ek desk pe laptop, lamp, plant, raat wala room", "space mein floating Friday logo", "ek ghar, do ped aur ek red car, din ka time",
            "beach pe sunset, palm trees", "gaming setup with monitor, keyboard aur headphones, neon room", "pahad aur jungle")
        private const val REQ_MUSIC = 7151
        fun open(ctx: Context, prompt: String? = null, video: Boolean = false) = ctx.startActivity(Intent(ctx, SceneActivity::class.java)
            .apply { if (!prompt.isNullOrBlank()) putExtra(EXTRA_PROMPT, prompt); if (video) putExtra(EXTRA_VIDEO, true); if (ctx !is Activity) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) })
    }

    private lateinit var web: WebView
    private lateinit var status: TextView
    private lateinit var promptBox: EditText
    private lateinit var editBox: EditText
    private lateinit var busyPanel: LinearLayout
    private lateinit var busyText: TextView
    private lateinit var busyBar: ProgressBar
    private lateinit var selChip: TextView
    private val main = Handler(Looper.getMainLooper())
    private val prefs by lazy { getSharedPreferences("scene3d", MODE_PRIVATE) }
    private var scene: Scene3D.Scene? = null
    private var sceneId: String? = null
    private var selected: String? = null
    private val undo = ArrayList<String>()
    private val cache = HashMap<String, Spec3D.Spec?>()
    private var ready = false
    private var pendingLoad: String? = null
    private var shotFor: String? = null
    private var destroyed = false
    private var quality: String get() = prefs.getString("quality", "high") ?: "high"; set(v) { prefs.edit().putString("quality", v).apply() }
    // export state
    private var enc: SceneEncoder? = null
    private var exportPrm: SceneCamera.Params? = null
    private var exportFile: File? = null
    private var exportMusic: Uri? = null
    private var exportStarted = 0L
    @Volatile private var exportCancel = false
    private var lastVideo: File? = null
    private var lastVideoItem: VideoLibrary.Item? = null

    private fun dp(v: Int) = Ui.dp(this, v)

    @SuppressLint("SetJavaScriptEnabled", "AddJavascriptInterface")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(UiKit.BG) }
        root.addView(UiKit.appBar(this, "🎬 3D Scene Studio", { finish() }, chipBtn("📂 Meri Scenes") { showScenes() }))
        // prompt row
        val pr = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dp(10), 0, dp(10), dp(4)) }
        promptBox = Ui.field(this, "Scene bolo / likho: desk pe laptop, lamp, raat wala room…", "").apply {
            maxLines = 2; imeOptions = android.view.inputmethod.EditorInfo.IME_ACTION_GO; setOnEditorActionListener { _, _, _ -> make(); true } }
        pr.addView(promptBox, LinearLayout.LayoutParams(0, -2, 1f))
        pr.addView(chipBtn("🎤") { Assistant.listenNow(withChirp = true) })
        pr.addView(accentBtn("✨ Banao") { make() })
        root.addView(pr)
        status = UiKit.text(this, "Ek scene bolo ya neeche example tap karo", 13f, UiKit.DIM).apply { setPadding(dp(14), 0, dp(14), dp(4)); maxLines = 2 }
        root.addView(status)
        // stage: the WebGL viewer + selection chip + busy panel
        val stage = FrameLayout(this)
        web = WebView(this)
        web.setBackgroundColor(Color.parseColor("#05080d"))
        web.settings.apply {
            javaScriptEnabled = true; allowFileAccess = true; allowContentAccess = false; blockNetworkLoads = true; domStorageEnabled = false
            @Suppress("DEPRECATION") databaseEnabled = false; mediaPlaybackRequiresUserGesture = true
        }
        web.webChromeClient = WebChromeClient()
        web.webViewClient = object : WebViewClient() { override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) = true }
        web.addJavascriptInterface(Bridge(), "JarvisScene")
        stage.addView(web, FrameLayout.LayoutParams(-1, -1))
        selChip = UiKit.text(this, "", 13f, UiKit.TEXT, bold = true).apply {
            background = UiKit.bg(context, 0xCC051B21.toInt(), 16, UiKit.STROKE2, 1f); setPadding(dp(12), dp(6), dp(12), dp(6)); visibility = View.GONE }
        stage.addView(selChip, FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.START).apply { setMargins(dp(10), 0, 0, dp(10)) })
        val hint = UiKit.text(this, "1 ungli ghumao • 2 ungli zoom/khiskao • double-tap reset • object pe tap = select", 11f, 0xCCFFFFFF.toInt()).apply {
            setShadowLayer(6f, 0f, 1f, Color.BLACK); setPadding(dp(10), dp(6), dp(10), 0); gravity = Gravity.CENTER }
        stage.addView(hint, FrameLayout.LayoutParams(-1, -2, Gravity.TOP))
        busyPanel = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER; setPadding(dp(20), dp(16), dp(20), dp(16))
            background = UiKit.bg(context, 0xE6051B21.toInt(), 18, UiKit.STROKE2, 1f); visibility = View.GONE }
        busyText = UiKit.text(this, "", 15f, UiKit.TEXT, bold = true).apply { gravity = Gravity.CENTER }
        busyBar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply { max = 1000 }
        busyPanel.addView(busyText); busyPanel.addView(busyBar, LinearLayout.LayoutParams(dp(220), dp(12)).apply { topMargin = dp(10) })
        busyPanel.addView(UiKit.ghost(this, "Cancel") { exportCancel = true })
        stage.addView(busyPanel, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER))
        root.addView(stage, LinearLayout.LayoutParams(-1, 0, 1f))
        // edit row
        val er = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dp(10), dp(6), dp(10), 0) }
        editBox = Ui.field(this, "Edit: lamp ko left karo / plant hata do / raat se din karo", "").apply {
            imeOptions = android.view.inputmethod.EditorInfo.IME_ACTION_DONE; setOnEditorActionListener { _, _, _ -> submitEdit(); true } }
        er.addView(editBox, LinearLayout.LayoutParams(0, -2, 1f))
        er.addView(chipBtn("Go") { submitEdit() })
        er.addView(chipBtn("↶") { undo() })
        root.addView(er)
        // tools
        val tools = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(dp(8), dp(6), dp(8), dp(4)) }
        tools.addView(accentBtn("🎥 Reel video") { videoDialog() })
        tools.addView(chipBtn("💾 Save") { save(true) })
        tools.addView(chipBtn("🖼 Photo share") { shotFor = "share"; js("SCENE.snapshot()") })
        tools.addView(chipBtn("☀️/🌙") { val s = scene ?: return@chipBtn; applyCmds(listOf(SceneCmd.Mood(if (s.mood == "night") "day" else "night"))) })
        tools.addView(chipBtn("🎯 Reset view") { js("SCENE.reset()") })
        tools.addView(chipBtn(qualityLabel()) { toggleQuality(it) })
        tools.addView(chipBtn("🎬 Meri Videos") { startActivity(Intent(this, PowerActivity::class.java).putExtra(PowerActivity.EXTRA_SCREEN, PowerActivity.S_VIDEOS)) })
        root.addView(HorizontalScrollView(this).apply { addView(tools); isHorizontalScrollBarEnabled = false })
        val ex = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(dp(8), 0, dp(8), dp(8)) }
        EXAMPLES.forEach { p -> ex.addView(UiKit.chip(this, "💡 $p").apply { isClickable = true; setOnClickListener { promptBox.setText(p); make() }
            layoutParams = LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(6) } }) }
        root.addView(HorizontalScrollView(this).apply { addView(ex); isHorizontalScrollBarEnabled = false })
        setContentView(root)

        web.loadUrl("file:///android_asset/scene3d.html#q=$quality")
        val p = intent.getStringExtra(EXTRA_PROMPT)
        val id = intent.getStringExtra(EXTRA_ID)
        when {
            !p.isNullOrBlank() -> { promptBox.setText(p); make() }
            id != null -> SceneStore.load(this, id)?.let { sceneId = id; setScene(it, false, "Khul gaya: ${it.name}") }
            else -> { val last = SceneStore.lastId(this)?.let { lid -> SceneStore.load(this, lid)?.also { sceneId = lid } }
                setScene(last ?: SceneCompose.compose(EXAMPLES[0]), false, if (last != null) "Pichla scene: ${last.name}" else "Example scene (offline) — apna scene bolo") }
        }
        if (intent.getBooleanExtra(EXTRA_VIDEO, false)) main.postDelayed({ if (!destroyed) videoDialog() }, 900)
        // v1.24: "3D scene mein background badal ke blue kar" from the JARVIS chat → open the last scene and apply the change here
        intent.getStringExtra(EXTRA_EDIT)?.takeIf { it.isNotBlank() }?.let { e -> main.postDelayed({ if (!destroyed) handleText(e) }, 700) }
    }

    override fun onResume() { super.onResume(); Assistant.sceneTarget = this }
    override fun onPause() { if (Assistant.sceneTarget === this) Assistant.sceneTarget = null; super.onPause() }
    override fun onDestroy() { destroyed = true; exportCancel = true; try { web.destroy() } catch (_: Exception) {}; super.onDestroy() }

    // ------------------------------------------------------------------ UI bits
    private fun chipBtn(label: String, onClick: (Button) -> Unit) = Button(this).apply {
        text = label; isAllCaps = false; textSize = 13f; setTextColor(UiKit.TEXT); minWidth = 0; minimumWidth = 0
        background = UiKit.bg(context, UiKit.SURFACE2, 20, UiKit.STROKE2, 1f); setPadding(dp(12), 0, dp(12), 0)
        layoutParams = LinearLayout.LayoutParams(-2, dp(40)).apply { marginStart = dp(4) }
        setOnClickListener { onClick(this) }
    }
    private fun accentBtn(label: String, onClick: () -> Unit) = Button(this).apply {
        text = label; isAllCaps = false; textSize = 14f; setTextColor(UiKit.ON_ACCENT); minWidth = 0; minimumWidth = 0
        background = UiKit.bg(context, UiKit.ACCENT, 20); setPadding(dp(14), 0, dp(14), 0)
        layoutParams = LinearLayout.LayoutParams(-2, dp(40)).apply { marginStart = dp(4) }
        setOnClickListener { onClick() }
    }
    private fun qualityLabel() = if (quality == "low") "⚡ Fast mode" else "💎 HD mode"
    private fun toggleQuality(b: Button) {
        quality = if (quality == "low") "high" else "low"; b.text = qualityLabel(); ready = false
        web.loadUrl("file:///android_asset/scene3d.html#q=$quality")
        scene?.let { pendingLoad = Scene3D.resolved(it, cache).toString() }
        toast(if (quality == "low") "Fast mode: kam shadows/detail, budget phone pe smooth" else "HD mode: shadows + smooth edges")
    }
    private fun setStatus(s: String) { if (!destroyed) status.text = s }
    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()
    private fun js(s: String) { if (!destroyed) web.evaluateJavascript(s, null) }
    private fun say(s: String) { setStatus(s); try { Assistant.say(s) } catch (_: Exception) {} }
    private fun busy(on: Boolean, text: String = "", prog: Float = -1f, cancel: Boolean = false) {
        busyPanel.visibility = if (on) View.VISIBLE else View.GONE; busyText.text = text
        busyBar.visibility = if (prog >= 0) View.VISIBLE else View.GONE; busyBar.progress = (prog * 1000).toInt()
        busyPanel.getChildAt(2).visibility = if (cancel) View.VISIBLE else View.GONE
    }

    // ------------------------------------------------------------------ scene life cycle
    private fun make() {
        val p = promptBox.text.toString().trim().ifBlank { EXAMPLES[0] }
        hideKeyboard(); busy(true, "Scene ban raha hai…"); setStatus("“$p”")
        thread {
            val out = SceneGen.scene(p) { msg -> main.post { if (!destroyed) busyText.text = msg } }
            main.post {
                if (destroyed) return@post
                busy(false); sceneId = null
                setScene(out.scene, true, "", fresh = true)
                val how = if (out.route == "gemini") "Gemini" else "offline composer"
                say("Scene ready Boss: ${out.scene.objects.size} cheezein ($how). Ungli se ghumao, kisi cheez pe tap karke bolo kya badalna hai.".let { if (Prefs.callBoss) it else it.replace(" Boss", "") })
                save(false)
            }
        }
    }

    private fun setScene(s: Scene3D.Scene, pushUndo: Boolean, msg: String, fresh: Boolean = false) {
        if (pushUndo) scene?.let { pushUndoState(it) }
        scene = s; if (fresh) { selected = null; selChip.visibility = View.GONE }
        val json = Scene3D.resolved(s, cache).toString()
        if (ready) { js("SCENE.hold(${!fresh});SCENE.load(${JSONObject.quote(json)})") } else pendingLoad = json
        if (msg.isNotBlank()) setStatus(msg + " · " + Scene3D.summary(s, null))
    }
    private fun pushUndoState(s: Scene3D.Scene) { undo.add(s.json().toString()); if (undo.size > 30) undo.removeAt(0) }
    private fun undo() {
        if (undo.isEmpty()) { toast("Undo karne ko kuch nahi"); return }
        val s = Scene3D.parse(undo.removeAt(undo.size - 1)); Scene3D.validateAndRepair(s, cache)
        setScene(s, false, "Undo kar diya"); selected = selected?.takeIf { s.obj(it) != null }; showSel()
    }
    private fun showSel() { val o = selected?.let { scene?.obj(it) }
        selChip.visibility = if (o == null) View.GONE else View.VISIBLE
        if (o != null) { selChip.text = "✦ ${o.label} — bolo: left/right, bada/chhota, laal karo, hata do"; js("SCENE.select(${JSONObject.quote(o.id)})") } }

    // ------------------------------------------------------------------ edits (local parser first, Gemini fallback)
    private fun submitEdit() { val t = editBox.text.toString().trim(); if (t.isBlank()) return; editBox.setText(""); hideKeyboard(); handleText(t) }

    /** Voice/typed text while this screen is open. Returns true when handled here. */
    override fun handleSceneText(text: String): Boolean { main.post { handleText(text) }; return true }

    private fun handleText(text: String) {
        val s = scene ?: return
        val t = SceneCatalog.norm(text)
        when {
            SceneIntent.isVideoRequest(text) -> { videoDialog(); return }
            t in setOf("undo", "wapas", "pehle jaisa", "undo karo") -> { undo(); return }
            t.contains("reset") || t == "seedha karo" -> { js("SCENE.reset()"); return }
            t.contains("save") -> { save(true); return }
        }
        SceneIntent.sceneRequest(text)?.takeIf { it.length > 3 }?.let { promptBox.setText(it); make(); return }
        // v1.24: background / sky colour by voice ("background blue kar", "aasmaan pink kar do")
        SceneBg.parse(text)?.let { (top, bottom) -> pushUndoState(s); s.sky = Scene3D.Sky("gradient", top, bottom, s.sky.stars, s.sky.fog); setScene(s, false, "Background badal diya"); say("Background badal diya"); save(false); return }
        val cmds = SceneEdit.parse(text, s, selected)
        if (cmds.isNotEmpty()) { applyCmds(cmds); return }
        if (Prefs.apiKey.isBlank()) { say("Ye samjha nahi. Aise bolo: lamp ko left karo, plant hata do, light blue karo"); return }
        busy(true, "Gemini se edit…")
        thread {
            val n = SceneGen.edit(s, text, selected)
            main.post { if (destroyed) return@post; busy(false)
                if (n == null) say("Ye edit nahi ho paya. Aise bolo: lamp ko left karo, plant hata do")
                else { setScene(n, true, "AI edit ho gaya"); say("Ho gaya"); save(false) } }
        }
    }

    private fun applyCmds(cmds: List<SceneCmd>) {
        val s = scene ?: return
        web.evaluateJavascript("SCENE.camYaw()") { v ->
            val yaw = v?.toDoubleOrNull() ?: 0.0
            pushUndoState(s)
            var last: SceneEdit.Result? = null
            for (c in cmds) { last = SceneEdit.apply(s, c, selected, yaw); if (last.ok) selected = last.selected }
            setScene(s, false, "")
            showSel()
            last?.let { say(it.say) }
            save(false)
        }
    }

    // ------------------------------------------------------------------ save / load / share
    private fun save(withThumb: Boolean) {
        val s = scene ?: return
        val id = sceneId ?: SceneStore.newId().also { sceneId = it }
        if (withThumb) { shotFor = "save"; js("SCENE.snapshot()") } else thread { SceneStore.save(this, id, s) }
    }
    private fun onShot(b64: String) {
        val png = try { Base64.decode(b64, Base64.DEFAULT) } catch (_: Exception) { null } ?: return
        val s = scene ?: return
        when (shotFor) {
            "save" -> { val id = sceneId ?: SceneStore.newId().also { sceneId = it }; thread { SceneStore.save(this, id, s, png); main.post { toast("Save ho gaya: Meri Scenes"); setStatus("💾 Saved: ${s.name}") } } }
            "share" -> thread {
                val f = File(Creations.dir(this), "scene_${System.currentTimeMillis()}.png"); f.writeBytes(png)
                val pub = PublicFiles.saveImage(this, f, f.name, "image/png")
                main.post {
                    toast(if (pub) "Photo Gallery › Pictures/Friday mein save" else "Photo bani (gallery save nahi hui)")
                    startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("image/png").putExtra(Intent.EXTRA_STREAM, ShareProvider.uri(f))
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), "Scene photo bhejo"))
                }
            }
        }
        shotFor = null
    }
    private fun showScenes() {
        val list = SceneStore.list(this)
        if (list.isEmpty()) { toast("Abhi koi saved scene nahi. 💾 Save dabao"); return }
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(14), dp(8), dp(14), dp(8)) }
        val dlg = AlertDialog.Builder(this).setTitle("📂 Meri Scenes (${list.size})").setView(ScrollView(this).apply { addView(col) }).setNegativeButton("Band karo", null).create()
        val tf = java.text.SimpleDateFormat("d MMM, h:mm a", java.util.Locale("en", "IN"))
        list.forEach { e ->
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, dp(6), 0, dp(6)) }
            row.addView(ImageView(this).apply { scaleType = ImageView.ScaleType.CENTER_CROP; setBackgroundColor(Color.BLACK)
                e.thumb?.let { f -> BitmapFactory.decodeFile(f.absolutePath, BitmapFactory.Options().apply { inSampleSize = 4 })?.let { setImageBitmap(it) } } }, LinearLayout.LayoutParams(dp(54), dp(90)).apply { marginEnd = dp(10) })
            val tx = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            tx.addView(UiKit.text(this, e.name, 15f, UiKit.TEXT, bold = true).apply { maxLines = 2 })
            tx.addView(UiKit.text(this, "${e.objects} cheezein · " + tf.format(java.util.Date(e.time)), 12f, UiKit.DIM))
            row.addView(tx, LinearLayout.LayoutParams(0, -2, 1f))
            row.addView(chipBtn("Kholo") { SceneStore.load(this, e.id)?.let { s -> Scene3D.validateAndRepair(s, cache); sceneId = e.id; setScene(s, true, "Khul gaya: ${s.name}", fresh = true) }; dlg.dismiss() })
            row.addView(chipBtn("🗑") { SceneStore.delete(this, e.id); row.visibility = View.GONE; if (sceneId == e.id) sceneId = null })
            col.addView(row)
        }
        dlg.show()
    }
    private fun hideKeyboard() { try { (getSystemService(INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager).hideSoftInputFromWindow(promptBox.windowToken, 0) } catch (_: Exception) {} }

    // ------------------------------------------------------------------ reel export
    private fun videoDialog() {
        val s = scene ?: return
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(18), dp(6), dp(18), dp(6)) }
        col.addView(UiKit.section(this, "Camera move"))
        val moves = RadioGroup(this)
        SceneCamera.MOVES.forEachIndexed { i, m -> moves.addView(RadioButton(this).apply { id = 100 + i; text = SceneCamera.LABELS[m]; setTextColor(UiKit.TEXT); isChecked = m == s.camera.move }) }
        col.addView(moves)
        col.addView(UiKit.section(this, "Lambai"))
        val secLbl = UiKit.text(this, "${s.camera.seconds.toInt()} sec", 14f, UiKit.TEXT, bold = true)
        val sec = SeekBar(this).apply { max = 6; progress = (s.camera.seconds.toInt() - 6).coerceIn(0, 6)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener { override fun onProgressChanged(b: SeekBar?, p: Int, u: Boolean) { secLbl.text = "${p + 6} sec" }
                override fun onStartTrackingTouch(b: SeekBar?) {}; override fun onStopTrackingTouch(b: SeekBar?) {} }) }
        col.addView(secLbl); col.addView(sec)
        col.addView(UiKit.section(this, "Music"))
        val music = RadioGroup(this)
        music.addView(RadioButton(this).apply { id = 200; text = "🔇 Silence"; setTextColor(UiKit.TEXT); isChecked = true })
        SceneMusic.BUNDLED.forEachIndexed { i, (_, label) -> music.addView(RadioButton(this).apply { id = 201 + i; text = label + " (free)"; setTextColor(UiKit.TEXT) }) }
        music.addView(RadioButton(this).apply { id = 250; text = if (exportMusic != null && exportMusic?.scheme == "content") "📁 Meri music ✓" else "📁 Apni music chuno…"; setTextColor(UiKit.TEXT)
            setOnClickListener { pickMusic() } })
        col.addView(music)
        col.addView(UiKit.section(this, "Quality"))
        val q = RadioGroup(this).apply { orientation = RadioGroup.HORIZONTAL }
        q.addView(RadioButton(this).apply { id = 300; text = "1080p HD"; setTextColor(UiKit.TEXT); isChecked = quality != "low" })
        q.addView(RadioButton(this).apply { id = 301; text = "720p fast"; setTextColor(UiKit.TEXT); isChecked = quality == "low" })
        col.addView(q)
        col.addView(UiKit.helper(this, "Vertical reel 9:16, 30 fps. Phone pe hi banti hai (internet nahi chahiye). Gallery › Movies/Friday + Meri Videos mein milegi."))
        fun chosenMove() = SceneCamera.MOVES[(moves.checkedRadioButtonId - 100).coerceIn(0, 3)]
        AlertDialog.Builder(this).setTitle("🎥 Scene ki reel").setView(ScrollView(this).apply { addView(col) })
            .setNeutralButton("👀 Preview") { _, _ -> s.camera.move = chosenMove(); s.camera.seconds = (sec.progress + 6).toDouble(); preview() }
            .setPositiveButton("Export") { _, _ ->
                s.camera.move = chosenMove(); s.camera.seconds = (sec.progress + 6).toDouble()
                val mu = when (val id = music.checkedRadioButtonId) { 200 -> null; 250 -> exportMusic?.takeIf { it.scheme == "content" }
                    else -> SceneMusic.BUNDLED.getOrNull(id - 201)?.let { SceneMusic.assetToFile(this, it.first) }?.let { Uri.fromFile(it) } }
                startExport(SceneCamera.params(s.camera.seconds, if (q.checkedRadioButtonId == 301) "fast" else "high"), mu)
            }.setNegativeButton("Cancel", null).show()
    }
    private fun pickMusic() {
        @Suppress("DEPRECATION") startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("audio/*"), REQ_MUSIC)
    }
    @Deprecated("framework") override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION") super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQ_MUSIC && resultCode == RESULT_OK) data?.data?.let { u ->
            try { contentResolver.takePersistableUriPermission(u, Intent.FLAG_GRANT_READ_URI_PERMISSION) } catch (_: Exception) {}
            exportMusic = u; toast("Music chun li ✓ — Export dabao"); videoDialog() }
    }
    private fun pathJson(s: Scene3D.Scene, frames: Int, aspect: Double): String {
        val f = SceneCamera.forScene(s, frames, aspect)
        val sb = StringBuilder(f.size * 8).append('[')
        for (i in f.indices) { if (i > 0) sb.append(','); sb.append(Math.round(f[i] * 100) / 100.0) }
        return sb.append(']').toString()
    }
    private fun preview() {
        val s = scene ?: return
        val prm = SceneCamera.params(s.camera.seconds)
        val aspect = web.width.toDouble() / web.height.coerceAtLeast(1)
        js("SCENE.playPath(${pathJson(s, prm.frames, aspect)},30)")
        setStatus("Preview: ${SceneCamera.LABELS[s.camera.move]} · ${prm.seconds.toInt()}s (screen pe tap = stop)")
    }

    private fun startExport(prm: SceneCamera.Params, music: Uri?) {
        val s = scene ?: return
        if (enc != null) return
        exportCancel = false; exportPrm = prm; exportStarted = System.currentTimeMillis()
        val dir = File(filesDir, "scene_videos").apply { mkdirs() }
        dir.listFiles()?.sortedByDescending { it.lastModified() }?.drop(8)?.forEach { it.delete() }
        exportFile = File(dir, SceneVideoMath.fileName(s.name, System.currentTimeMillis()))
        try { enc = SceneEncoder(prm, File(cacheDir, "scene_silent.mp4")) } catch (e: Exception) { say("Video encoder start nahi hua: ${e.javaClass.simpleName}"); return }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON); KeepAwake.exporting = true
        busy(true, "🎥 Reel ban rahi hai… 0%", 0f, cancel = true)
        pendingExportMusic = music
        js("SCENE.beginExport(${prm.width},${prm.height},${pathJson(s, prm.frames, prm.aspect)},${prm.fps});SCENE.renderFrame(0,'image/jpeg',0.92)")
    }
    private var pendingExportMusic: Uri? = null

    /** Bridge thread: decode + encode synchronously (natural back-pressure), then ask for the next frame. */
    private fun onFrame(i: Int, dataUrl: String) {
        val e = enc ?: return; val prm = exportPrm ?: return
        if (exportCancel) { main.post { finishExport(false, "cancel") }; return }
        try {
            val b64 = dataUrl.substring(dataUrl.indexOf(',') + 1)
            val bytes = Base64.decode(b64, Base64.DEFAULT)
            val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: throw IllegalStateException("frame $i decode")
            e.addFrame(bmp); bmp.recycle()
        } catch (x: Exception) { main.post { finishExport(false, x.javaClass.simpleName + ": " + (x.message ?: "").take(60)) }; return }
        val next = i + 1
        main.post {
            if (destroyed) return@post
            val pr = next.toFloat() / prm.frames
            val el = (System.currentTimeMillis() - exportStarted) / 1000f
            val eta = if (pr > 0.05f) " · ~${(el / pr * (1 - pr)).toInt()}s baaki" else ""
            busy(true, "🎥 Reel ban rahi hai… ${(pr * 100).toInt()}%$eta", pr * 0.92f, cancel = true)
            if (next < prm.frames) js("SCENE.renderFrame($next,'image/jpeg',0.92)") else finishExport(true, null)
        }
    }

    private fun finishExport(ok: Boolean, err: String?) {
        val e = enc ?: return; enc = null
        js("SCENE.endExport()")
        if (!ok) { thread { e.cancel() }; done(); busy(false); say(if (err == "cancel") "Reel cancel kar di" else "Reel nahi bani: $err"); return }
        val prm = exportPrm!!; val out = exportFile!!; val music = pendingExportMusic
        busy(true, "Video file bana raha hoon…", 0.93f)
        thread {
            val silent = try { e.finish() } catch (x: Exception) { main.post { done(); busy(false); say("Video save nahi hui: ${x.javaClass.simpleName}") }; return@thread }
            if (music != null) main.post {
                busy(true, "🎵 Music jod raha hoon…", 0.96f)
                SceneMusic.mux(this, silent, music, (prm.seconds * 1000).toLong(), out) { f, merr ->
                    thread { if (f == null) { silent.copyTo(out, overwrite = true); Assistant.addLog("SYS", "Scene music mux failed: $merr") }; publish(out, f == null && merr != null) } }
            } else { silent.copyTo(out, overwrite = true); publish(out, false) }
        }
    }
    private fun done() { window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON); KeepAwake.exporting = false }

    private fun publish(f: File, musicFailed: Boolean) {
        val r = VideoSave.saveVerified(this, f, f.name)
        main.post {
            done(); busy(false); if (destroyed) return@post
            lastVideo = f
            lastVideoItem = VideoLibrary.all(this).firstOrNull { it.title.contains(f.nameWithoutExtension) || it.file?.name == f.name }
            val where = if (r.ok) r.target?.label ?: "Gallery" else "sirf app mein (gallery save fail: ${r.error.take(60)})"
            say("Reel ready Boss! ${where} mein save hai.".let { if (Prefs.callBoss) it else it.replace(" Boss", "") } + if (musicFailed) " Music nahi jud paya, bina music ke hai." else "")
            resultDialog(f, where)
        }
    }
    private fun resultDialog(f: File, where: String) {
        val acts = listOf<Pair<String, () -> Unit>>(
            "▶ Play" to { lastVideoItem?.let { VideoLibrary.playIntent(it) }?.let { startActivity(it) } ?: toast("Meri Videos se kholo") },
            "📤 Share" to { lastVideoItem?.let { VideoLibrary.shareIntent(it, false) }?.let { startActivity(it) } ?: toast("Meri Videos se share karo") },
            "🎬 Meri Videos" to { startActivity(Intent(this, PowerActivity::class.java).putExtra(PowerActivity.EXTRA_SCREEN, PowerActivity.S_VIDEOS)) },
            "✂️ Friday se edit karo" to { fridayEdit(f) })
        // (an AlertDialog with a message hides setItems, so the actions are real buttons in a custom view)
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(Ui.dp(this@SceneActivity, 20), Ui.dp(this@SceneActivity, 4), Ui.dp(this@SceneActivity, 20), 0) }
        box.addView(UiKit.text(this, "${f.name}\n$where\n\nFRIDAY se captions / music / effects daal sakte ho.", 14f, UiKit.DIM))
        var dlg: AlertDialog? = null
        for ((i, a) in acts.withIndex()) box.addView(if (i == 0 || i == 3) UiKit.primary(this, a.first) { dlg?.dismiss(); a.second() } else UiKit.secondary(this, a.first) { dlg?.dismiss(); a.second() })
        dlg = AlertDialog.Builder(this).setTitle("🎉 Reel ready").setView(box).setNegativeButton("Theek hai", null).show()
    }
    /** Handoff to FRIDAY's auto editor with this reel as the source (her persona takes over in that screen). */
    private fun fridayEdit(f: File) {
        try { AutoEditJob(f.absolutePath).save(this); startActivity(Intent(this, AutoEditActivity::class.java)); say("Ye reel Friday ko de di") }
        catch (e: Exception) { toast("Friday editor nahi khula: ${e.javaClass.simpleName}") }
    }

    // ------------------------------------------------------------------ bridge (called on the WebView's JS thread)
    inner class Bridge {
        @JavascriptInterface fun onReady() { main.post { ready = true; pendingLoad?.let { js("SCENE.hold(false);SCENE.load(${JSONObject.quote(it)})") }; pendingLoad = null } }
        @JavascriptInterface fun onBuilt(n: Int) { main.post { if (selected != null) showSel() } }
        @JavascriptInterface fun onError(e: String) { main.post { setStatus("3D error: ${e.take(80)}") } }
        @JavascriptInterface fun onTap(id: String) { main.post {
            when (id) { "__reset" -> setStatus("View reset"); "" -> { selected = null; selChip.visibility = View.GONE }
                else -> { selected = id; showSel(); scene?.obj(id)?.let { setStatus("Selected: ${it.label}") } } } } }
        @JavascriptInterface fun onFrame(i: Int, url: String) { onFrame(i, url) }   // stays on this thread (encoder thread)
        @JavascriptInterface fun onShot(b64: String) { main.post { onShot(b64) } }
        @JavascriptInterface fun onPathDone(n: Int) { main.post { setStatus("Preview khatam · 🎥 Reel video se export karo") } }
    }

}
