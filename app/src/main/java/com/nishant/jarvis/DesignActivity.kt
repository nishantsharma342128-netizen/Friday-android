package com.nishant.jarvis

import android.annotation.SuppressLint
import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.view.Gravity
import android.view.View
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.io.File
import java.lang.ref.WeakReference

/** The design he is working on (rebuilt from a short spec, so templates can improve without breaking saved state). */
object DesignStore {
    data class Spec(val template: String, val board: String, val dof: Int, val heavy: Boolean, val ultrasonic: Boolean)
    fun spec(d: Design) = Spec(d.template, d.board, d.parts.count { it.id.startsWith("servo_") }, d.parts.any { it.name.startsWith("MG996R") }, d.parts.any { it.id == "us" })
    fun encode(d: Design): String = if (d.spec.isNotBlank()) "ai#" + org.json.JSONObject(d.spec).put("mods", org.json.JSONArray(d.mods)).toString() else spec(d).let { "${it.template}|${it.board}|${it.dof}|${it.heavy}|${it.ultrasonic}|" + d.mods.joinToString(",") }
    fun decode(s: String?): Design? {
        if (s != null && s.startsWith("ai#")) return try { val j = org.json.JSONObject(s.removePrefix("ai#")); val sp = DSpec.parse(s.removePrefix("ai#"), "", j.optString("source", "ai")) ?: return null
            DesignBuild.build(sp.copy(source = j.optString("source", sp.source))).copy(mods = j.optJSONArray("mods")?.let { a -> (0 until a.length()).map { a.optString(it) } } ?: emptyList()) } catch (_: Exception) { null }
        val p = s?.split("|") ?: return null; if (p.size < 5) return null
        val mods = p.getOrNull(5)?.split(",")?.filter { it.isNotBlank() } ?: emptyList()
        val d = when (p[0]) {
            "arm" -> DesignTemplates.arm(p[1], p[2].toIntOrNull() ?: 4, p[3] == "true")
            "car" -> DesignTemplates.car(p[1], p[4] == "true")
            in DesignTemplates.IDS -> DesignTemplates.build(p[0])
            else -> return null
        }
        return d.copy(mods = mods)
    }
    @Volatile private var mem: String? = null
    fun save(ctx: Context?, d: Design) { mem = encode(d); try { ctx?.getSharedPreferences("designer", Context.MODE_PRIVATE)?.edit()?.putString("current", mem)?.apply() } catch (_: Throwable) {} }
    fun current(ctx: Context?): Design? = decode(mem ?: try { ctx?.getSharedPreferences("designer", Context.MODE_PRIVATE)?.getString("current", null) } catch (_: Throwable) { null })
    /** Binary STL → Download/JARVIS/<name>.stl (Android 10+), else app files. Returns a human path. */
    fun saveStl(ctx: Context, d: Design): Pair<String, File> {
        val name = "edith_${d.template}_${d.board.lowercase()}.stl"
        val bytes = Stl.binary(d.solids, d.title)
        val local = File(ctx.getExternalFilesDir(null) ?: ctx.filesDir, "designs").apply { mkdirs() }.let { File(it, name) }
        local.writeBytes(bytes)
        if (Build.VERSION.SDK_INT >= 29) try {
            val cv = ContentValues().apply { put(MediaStore.MediaColumns.DISPLAY_NAME, name); put(MediaStore.MediaColumns.MIME_TYPE, "model/stl"); put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/Friday") }
            val uri = ctx.contentResolver.insert(MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), cv)
            if (uri != null) { ctx.contentResolver.openOutputStream(uri)?.use { it.write(bytes) }; return "Download/JARVIS/$name" to local }
        } catch (_: Throwable) {}
        return local.absolutePath to local
    }
}

class DesignBridge(private val a: WeakReference<DesignActivity>) {
    @JavascriptInterface fun onReady() { a.get()?.let { d -> d.runOnUiThread { d.pageReady() } } }
}

/** 🤖 EDITH Designer screen: 🧊 3D (exploded ↔ assembled) · 🔌 Wiring · 💻 Code · 🧾 Parts · 📖 Guide · 📦 STL. */
class DesignActivity : Activity() {
    companion object {
        const val EXTRA_TAB = "tab"
        @JvmStatic var liveWeb = true
        @JvmStatic var current: WeakReference<DesignActivity>? = null
        fun open(): DesignActivity? = current?.get()?.takeIf { !it.isFinishing && !it.isDestroyed }
    }
    private var design: Design? = null
    private var web: WebView? = null
    private var ready = false
    private var tab = "3d"
    private lateinit var stage: FrameLayout
    private lateinit var title: TextView
    private val tabs = LinkedHashMap<String, TextView>()
    private fun dp(v: Int) = UiKit.dp(this, v)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        current = WeakReference(this)
        design = DesignStore.current(this) ?: DesignTemplates.build("arm").also { DesignStore.save(this, it) }
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(UiKit.BG) }
        val bar = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dp(6), dp(6), dp(10), dp(4)) }
        bar.addView(chip("←", "Wapas", false) { finish() })
        title = TextView(this).apply { setTextColor(UiKit.TEXT); textSize = 16f; typeface = Typeface.DEFAULT_BOLD; setPadding(dp(8), 0, 0, 0); maxLines = 2 }
        bar.addView(title, LinearLayout.LayoutParams(0, -2, 1f))
        root.addView(bar)
        val strip = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(dp(6), 0, dp(6), dp(6)) }
        listOf("pick" to "🗂️ Designs", "3d" to "🧊 3D", "edit" to "✏️ Badlo", "wiring" to "🔌 Wiring", "code" to "💻 Code", "parts" to "🧾 Parts", "guide" to "📖 Guide", "stl" to "📦 STL").forEach { (id, l) ->
            val c = chip(l, l, false) { show(id) }; tabs[id] = c; strip.addView(c) }
        root.addView(HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(strip) })
        stage = FrameLayout(this)
        root.addView(stage, LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(root)
        show(intent.getStringExtra(EXTRA_TAB) ?: "3d")
        intent.getStringExtra("idea")?.takeIf { it.isNotBlank() }?.let { create(it) }
    }
    override fun onDestroy() { try { web?.destroy() } catch (_: Throwable) {}; if (current?.get() === this) current = null; super.onDestroy() }

    private fun chip(label: String, desc: String, on: Boolean, onClick: () -> Unit) = TextView(this).apply {
        text = label; contentDescription = desc; textSize = 13f; typeface = Typeface.DEFAULT_BOLD; setPadding(dp(11), dp(7), dp(11), dp(7))
        layoutParams = LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(5) }; setOnClickListener { onClick() }; style(this, on)
    }
    private fun style(v: TextView, on: Boolean) { v.setTextColor(if (on) UiKit.ON_ACCENT else 0xFFFCC565.toInt()); v.background = UiKit.bg(this, if (on) UiKit.ACCENT else UiKit.SURFACE, 16, UiKit.PRIMARY, 1f) }

    fun refresh(d: Design) { design = d; ready = false; web?.let { try { it.destroy() } catch (_: Throwable) {} }; web = null; show(if (tab == "stl") "3d" else tab) }
    fun pageReady() { ready = true; push() }
    private fun push() { val d = design ?: return; if (tab == "3d") web?.evaluateJavascript("load(${DesignModel.json(d)}, ${org.json.JSONObject.quote(d.title)})", null) }

    @SuppressLint("SetJavaScriptEnabled")
    fun show(t: String) {
        val d = design ?: return
        tab = t; tabs.forEach { (id, v) -> style(v, id == t) }
        title.text = "${d.emoji} ${d.title}\n" + DesignText.sub(d)
        title.textSize = 15f
        stage.removeAllViews()
        when (t) {
            "pick" -> stage.addView(scroll(picker()))
            "edit" -> { editDialog(); tab = "3d"; show("3d"); return }
            "3d", "assemble" -> {
                tab = "3d"; style(tabs["3d"]!!, true)
                if (!liveWeb) { stage.addView(note("🧊 3D model (WebView + three.js)\n\n" + d.solids.filter { it.label.isNotBlank() }.joinToString(" · ") { it.label } + "\n\nExploded → assembled animation, ungli se ghumao/zoom")); return }
                val w = web ?: WebView(this).also { w ->
                    w.settings.javaScriptEnabled = true; w.settings.allowFileAccess = true; w.setBackgroundColor(Color.BLACK)
                    w.webChromeClient = WebChromeClient(); w.webViewClient = WebViewClient()
                    w.addJavascriptInterface(DesignBridge(WeakReference(this)), "JDesign")
                    w.loadUrl("file:///android_asset/designer/designer.html"); web = w }
                (w.parent as? FrameLayout)?.removeView(w)
                stage.addView(w, FrameLayout.LayoutParams(-1, -1))
                if (ready) push()
                if (t == "assemble") w.evaluateJavascript("play(true)", null)
            }
            "wiring" -> {
                val list = "🔌 Kaun sa taar kahan\n" + DesignText.wiringList(d) + "\n\n🔋 Power check\n" + DesignCheck.powerLines(d).joinToString("\n") + "\n\n" + pinStatus(d)
                if (!liveWeb) { stage.addView(scroll(text(list, false))); return }
                val html = "<html><head><meta name='viewport' content='width=device-width,initial-scale=1'></head><body style='margin:0;background:#051B21;color:#E6FFFF;font-family:sans-serif'>" +
                    DesignSvg.render(d).replace("<svg ", "<svg style='width:100%;height:auto' ") + "<pre style='white-space:pre-wrap;padding:10px;font-size:13px'>" +
                    list.replace("&", "&amp;").replace("<", "&lt;") + "</pre></body></html>"
                stage.addView(WebView(this).apply { settings.builtInZoomControls = true; settings.displayZoomControls = false; setBackgroundColor(UiKit.BG); loadDataWithBaseURL(null, html, "text/html", "utf-8", null) }, FrameLayout.LayoutParams(-1, -1))
            }
            "code" -> {
                val col = column()
                col.addView(text(pinStatus(d) + (if (d.libs.isNotEmpty()) "\n📚 Library: " + d.libs.joinToString(", ") else ""), false))
                col.addView(row(listOf("📋 Copy" to { copy(d.code) }, "📤 Share" to { share(d.title, d.code) })))
                col.addView(text(d.code, true))
                stage.addView(scroll(col))
            }
            "parts" -> {
                val col = column()
                col.addView(text(DesignText.partsList(d), false))
                col.addView(text("\n🛒 Kahan se lo (search, koi affiliate nahi):", false))
                d.parts.filter { it.buy.isNotBlank() }.forEach { p -> col.addView(row(listOf("${p.name.substringBefore(" (").take(20)} · Robu" to { openUrl(DesignText.buyLinks(p)[0].second) }, "Amazon" to { openUrl(DesignText.buyLinks(p)[1].second) }))) }
                col.addView(text("\n🔋 Power check\n" + DesignCheck.powerLines(d).joinToString("\n"), false))
                stage.addView(scroll(col))
            }
            "guide" -> stage.addView(scroll(text("📖 Kaise banaye (step by step)\n\n" + DesignText.guide(d), false)))
            "stl" -> {
                val col = column()
                val msg = try { val (path, _) = DesignStore.saveStl(this, d); "📦 STL save ho gayi: $path\n\n" + d.solids.filter { it.printable }.joinToString("\n") { "• ${it.label} (${it.w.toInt()}×${it.h.toInt()}×${it.d.toInt()} mm)" } +
                    "\n\nIse kisi 3D printing service (ya dost ke printer) ko bhejo. Simple blocky parts hain — screw holes/servo horn khud slicer/Tinkercad mein jodo." } catch (e: Throwable) { "STL save nahi hui: ${e.javaClass.simpleName}" }
                col.addView(text(msg, false))
                col.addView(row(listOf("📤 Share STL" to { shareStl(d) })))
                stage.addView(scroll(col))
            }
        }
    }
    // ---------------------------------------------------------------- v1.29 picker + AI create + edits
    private var busyNote = ""
    private fun picker(): View {
        val col = column()
        col.addView(text("✨ Koi bhi gadget — Friday design karega (3D + wiring + code + parts):", false))
        val f = android.widget.EditText(this).apply { hint = "jaise: smart dustbin, robotic hand, robot dog…"; setTextColor(UiKit.TEXT); setHintTextColor(UiKit.DIM); textSize = 15f; isSingleLine = true
            background = UiKit.bg(this@DesignActivity, UiKit.SURFACE, 12, UiKit.PRIMARY, 1f); setPadding(dp(12), dp(10), dp(12), dp(10)) }
        col.addView(f)
        col.addView(row(listOf("✨ Friday, bana" to { val idea = f.text.toString().trim(); if (idea.isNotBlank()) create(idea) })))
        if (busyNote.isNotBlank()) col.addView(text(busyNote, false))
        col.addView(text("\n🗂️ Ready designs (${DesignTemplates.IDS.size}):", false))
        DesignTemplates.IDS.forEach { id -> val d0 = DesignTemplates.build(id); col.addView(pickRow("${d0.emoji} ${d0.title}", DesignText.sub(d0)) { load(d0, "Ready design") }) }
        col.addView(text("\n📒 Friday recipe book (${DesignAi.RECIPES.size}):", false))
        DesignAi.RECIPES.forEach { r -> col.addView(pickRow("${r.spec.emoji} ${r.spec.title}", r.spec.parts.filter { DesignLib.get(it.type)!!.cat !in setOf("power", "mech") }.joinToString(" · ") { DesignLib.get(it.type)!!.name.substringBefore(" (").take(18) + if (it.qty > 1) " ×${it.qty}" else "" }) { load(DesignBuild.build(r.spec), "Friday recipe") }) }
        col.addView(text("\nℹ️ Library ke ${DesignLib.PARTS.size} parts se banta hai (servo, motor, sensors, ESP32/Uno, relay, OLED…). Free-form shapes nahi — simple blocks. AI ke liye Settings mein apni free Gemini key.", false))
        return col
    }
    private fun pickRow(title: String, sub: String, onClick: () -> Unit) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL; setPadding(dp(12), dp(9), dp(12), dp(9)); background = UiKit.bg(this@DesignActivity, UiKit.SURFACE, 12, UiKit.PRIMARY, 1f)
        layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6) }; contentDescription = title
        addView(TextView(this@DesignActivity).apply { text = title; setTextColor(UiKit.TEXT); textSize = 15f; typeface = Typeface.DEFAULT_BOLD })
        addView(TextView(this@DesignActivity).apply { text = sub; setTextColor(UiKit.DIM); textSize = 12.5f; maxLines = 2 })
        setOnClickListener { onClick() }
    }
    private fun load(d: Design, how: String) { DesignStore.save(this, d); design = d; ready = false; web?.let { try { it.destroy() } catch (_: Throwable) {} }; web = null; show("3d")
        try { Assistant.say(DesignText.say(d), "Friday", null) } catch (_: Throwable) {}; Toast.makeText(this, "${d.emoji} $how", Toast.LENGTH_SHORT).show() }
    fun create(idea: String) {
        busyNote = "⏳ Friday \"$idea\" design kar raha hai…"; show("pick")
        Thread { val r = try { DesignAi.create(idea) } catch (e: Throwable) { null }
            runOnUiThread { busyNote = ""; if (r == null) { busyNote = "❌ Design nahi bana — dobara try karo"; show("pick") } else load(r.design, r.how) } }.start()
    }
    private fun editDialog() {
        val d = design ?: return
        val f = android.widget.EditText(this).apply { hint = "isme buzzer jod / ultrasonic hata / 2 led laga"; setTextColor(UiKit.TEXT); setHintTextColor(UiKit.DIM) }
        android.app.AlertDialog.Builder(this).setTitle("✏️ Design badlo").setView(f).setPositiveButton("Badlo") { _, _ ->
            val r = DesignMods.apply(d, f.text.toString()) ?: DesignAi.edit(d, f.text.toString())
            if (r == null) Toast.makeText(this, "Part ka naam likho (servo, buzzer, led, ultrasonic, relay, oled…)", Toast.LENGTH_LONG).show()
            else { DesignStore.save(this, r.first); refresh(r.first); Toast.makeText(this, r.second, Toast.LENGTH_LONG).show() }
        }.setNegativeButton("Rehne do", null).show()
    }

    private fun pinStatus(d: Design): String { val e = DesignCheck.pins(d); return if (e.isEmpty()) "✅ Pin check: wiring aur code ke saare pins match" else "❌ Pin check: " + e.joinToString("; ") }
    private fun note(s: String) = TextView(this).apply { text = s; setTextColor(0xFF9FF3FF.toInt()); textSize = 14f; gravity = Gravity.CENTER; setPadding(dp(18), dp(18), dp(18), dp(18)); setBackgroundColor(0xFF020C10.toInt()) }
    private fun column() = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(12), dp(6), dp(12), dp(24)) }
    private fun scroll(v: View) = ScrollView(this).apply { addView(v) }
    private fun text(s: String, mono: Boolean) = TextView(this).apply { text = s; setTextColor(if (mono) 0xFFCFF8FF.toInt() else UiKit.TEXT); textSize = if (mono) 11.5f else 14f
        if (mono) { typeface = Typeface.MONOSPACE; setBackgroundColor(0xFF020C10.toInt()); setPadding(dp(8), dp(8), dp(8), dp(8)) } else setPadding(dp(2), dp(4), dp(2), dp(4)); setTextIsSelectable(true) }
    private fun row(btns: List<Pair<String, () -> Unit>>) = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, dp(4), 0, dp(4)); btns.forEach { (l, f) -> addView(chip(l, l, false, f)) } }
    private fun copy(s: String) { try { (getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("code", s)); Toast.makeText(this, "Code copy ho gaya", Toast.LENGTH_SHORT).show() } catch (_: Throwable) {} }
    private fun share(t: String, s: String) { try { startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_SUBJECT, t).putExtra(Intent.EXTRA_TEXT, s), "Share")) } catch (_: Throwable) {} }
    private fun shareStl(d: Design) { try { val (_, f) = DesignStore.saveStl(this, d); val u = Uri.parse("content://${AnyFileProvider.AUTHORITY}/" + Uri.encode(f.absolutePath))
        startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("model/stl").putExtra(Intent.EXTRA_STREAM, u).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), "STL share")) } catch (_: Throwable) {} }
    private fun openUrl(u: String) { try { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(u))) } catch (_: Throwable) {} }
}
