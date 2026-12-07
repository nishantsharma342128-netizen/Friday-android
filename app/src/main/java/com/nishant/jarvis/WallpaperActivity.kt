package com.nishant.jarvis

import android.app.Activity
import android.content.Intent
import android.graphics.Bitmap
import android.os.Bundle
import android.view.View
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import java.io.File

/** v1.31 wallpaper screen: words → AI previews → pick → Home/Lock/Dono; live styles + video; 3D depth / arc reactor / planet; history. */
class WallpaperActivity : Activity() {
    companion object {
        const val EXTRA_PROMPT = "wall_prompt"; const val EXTRA_TARGET = "wall_target"; const val EXTRA_SECTION = "wall_section"
        const val EXTRA_OFFLINE = "wall_offline"; const val EXTRA_3D = "wall_3d"; const val EXTRA_PICK_VIDEO = "wall_pick_video"
        const val EXTRA_READY = "wall_ready"; const val EXTRA_TAB = "wall_tab"
        /** Tests switch this off so no real network runs inside Robolectric. */
        @Volatile var autoLoad = true
        val TABS = listOf("ready" to "🖼️ Ready", "ai" to "✨ AI", "3d" to "🪟 3D", "live" to "🌀 Live")
        private const val REQ_VIDEO = 4311
    }
    private lateinit var body: LinearLayout
    private var prompt = ""; private var target = WallTarget.BOTH; private var section = ""
    private var spec: WallSpec? = null
    val previews = ArrayList<WallGen.Preview>()
    private var picked: WallGen.Preview? = null
    private var busy: String? = null; private var note = ""
    private var want3d = false
    /** v1.35 tabs: "ready" (first, default) / "ai" / "3d" / "live". */
    var tab = "ready"
    // v1.35 Ready gallery state
    var readyCat = ReadyCats.TRENDING; var readyQuery = ""
    val readyItems = ArrayList<ReadyItem>()
    private var readyPage = 0; private var readyMore = true; private var readyLoading = false; var readyNote = ""; private var readyGen = 0
    var autoOpen = false
    private var grid: LinearLayout? = null
    private val onBus: () -> Unit = { if (!isFinishing && busy == null) render() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState); Prefs.init(this)
        val (root, c, _) = UiKit.screen(this); setContentView(root); try { Perms.applyInsets(root) } catch (_: Throwable) {}
        body = c
        (c.parent as? android.widget.ScrollView)?.setOnScrollChangeListener { v, _, y, _, _ ->
            val sv = v as android.widget.ScrollView; val child = sv.getChildAt(0) ?: return@setOnScrollChangeListener
            if (tab == "ready" && galleryOwner == "ready" && readyMore && !readyLoading && y + sv.height >= child.height - sv.height) loadReady(false) }
        readyCat = ReadyStore.lastCat(this).takeIf { it != ReadyCats.SEARCH } ?: ReadyCats.TRENDING
        handle(intent)
    }
    override fun onNewIntent(i: Intent) { super.onNewIntent(i); handle(i) }
    override fun onResume() { super.onResume(); HomeBus.on(onBus) }
    override fun onPause() { super.onPause(); HomeBus.off(onBus) }

    private fun handle(i: Intent) {
        section = i.getStringExtra(EXTRA_SECTION) ?: ""
        tab = when { !i.getStringExtra(EXTRA_PROMPT).isNullOrBlank() -> "ai"; section == "live" -> "live"; section == "3d" -> "3d"; else -> i.getStringExtra(EXTRA_TAB)?.takeIf { it in TABS.map { t -> t.first } } ?: tab }
        i.getStringExtra(EXTRA_READY)?.let { r -> ReadyCats.of(r)?.let { readyCat = it.id; tab = "ready"; readyItems.clear(); readyPage = 0 } }
        i.getIntExtra(EXTRA_TARGET, 0).takeIf { it in 1..3 }?.let { target = it }
        want3d = i.getBooleanExtra(EXTRA_3D, false)
        val p = i.getStringExtra(EXTRA_PROMPT)
        render()
        if (!p.isNullOrBlank()) { prompt = p; if (i.getBooleanExtra(EXTRA_OFFLINE, false)) offline() else generate() }
        if (i.getBooleanExtra(EXTRA_PICK_VIDEO, false)) pickVideo()
    }

    fun generate() {
        val sp = WallPrompt.build(prompt, (System.currentTimeMillis() % 1000).toInt()); spec = sp
        sp.target?.let { target = it }
        previews.clear(); picked = null; note = ""
        busy = "🎨 Bana raha hoon (2–3 option, ~15–40 sec)…"; tab = "ai"; render()
        WallGen.previews(this, sp, 3, onPreview = { pv -> runOnUiThread { previews.add(pv); if (picked == null) picked = pv; render() } },
            onDone = { _, n -> runOnUiThread { busy = null; note = n; render() } })
    }
    private fun offline() {
        val sp = WallPrompt.build(prompt); spec = sp; previews.clear(); busy = "🎨 Offline art…"; render()
        Thread {
            val (w, h) = WallGen.size(this); val a = OfflineArt.spec(sp, System.currentTimeMillis())
            val out = listOf(a, a.copy(seed = a.seed + 3, pattern = "gradient"), a.copy(seed = a.seed + 9, pattern = "geometric")).mapIndexed { i, s ->
                val f = File(WallStore.dir(this), "prev_${System.currentTimeMillis()}_o$i.jpg")
                f.outputStream().use { OfflinePainter.draw(s, w, h).compress(Bitmap.CompressFormat.JPEG, 92, it) }; WallGen.Preview(f.nameWithoutExtension, f, "Offline art", sp.prompt) }
            runOnUiThread { previews.addAll(out); picked = out.first(); busy = null; note = "Bina internet, tere colours mein (on-device)."; render() }
        }.start()
    }

    private fun applyPicked(as3d: Boolean) {
        val pv = picked ?: return
        busy = if (as3d) "🪟 3D depth bana raha hoon…" else "Laga raha hoon…"; render()
        Thread {
            val msg = if (as3d) LiveWall.parallax(this, pv.file).also { WallStore.saveHistory(this, WallHistory.add(WallStore.history(this), WallEntry(pv.file.absolutePath, pv.prompt, WallTarget.HOME, "image", System.currentTimeMillis()))) }
                else WallApply.apply(this, pv.file, target, spec?.prompt ?: pv.prompt).second
            runOnUiThread { busy = null; note = msg; render(); try { Assistant.say(msg.replace("✅ ", ""), log = true) } catch (_: Throwable) {} }
        }.start()
    }

    private fun pickVideo() { try { startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("video/*"), REQ_VIDEO) } catch (_: Exception) { note = "Video picker nahi khula."; render() } }
    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        val u = data?.data
        if (requestCode == REQ_VIDEO && resultCode == RESULT_OK && u != null) {
            busy = "🎬 Video copy kar raha hoon…"; render()
            Thread {
                val msg = try { contentResolver.openInputStream(u)!!.use { inp -> WallStore.videoFile(this).outputStream().use { inp.copyTo(it) } }; LiveWall.set(this, "video") } catch (e: Exception) { "Video nahi li: ${e.message?.take(50)}" }
                runOnUiThread { busy = null; note = msg; render() }
            }.start()
        }
    }

    // v1.37: the Ready tab and the 3D tab's "Ready 3D" gallery share one grid; each tab keeps its own chip.
    private var galleryOwner = "ready"
    private val stashCat = hashMapOf("ready" to ReadyCats.TRENDING, "3d" to Ready3D.TOP)
    private fun ensureGallery(k: String) {
        if (k != "ready" && k != "3d") return
        if (galleryOwner == k) return
        val fits = if (k == "3d") Ready3D.is3d(readyCat) else !Ready3D.is3d(readyCat)
        if (!fits) {
            stashCat[galleryOwner] = readyCat
            readyCat = stashCat[k] ?: (if (k == "3d") Ready3D.TOP else ReadyCats.TRENDING)
            readyItems.clear(); readyPage = 0; readyMore = true; readyNote = ""; readyGen++; readyLoading = false
        }
        galleryOwner = k
    }

    fun render() {
        ensureGallery(tab)
        val c = body; c.removeAllViews(); grid = null
        c.addView(UiKit.appBar(this, "🖼️ Friday Wallpaper", { finish() }))
        c.addView(tabRow())
        when (tab) {
            "ready" -> renderReady(c)
            "live" -> renderLive(c)
            "3d" -> render3d(c)
            else -> renderAi(c)
        }
        if (section.isNotBlank()) { val s = section; section = ""; c.post { val idx = (0 until c.childCount).firstOrNull { (c.getChildAt(it) as? TextView)?.text?.toString()?.contains(if (s == "3d") "3D WALL" else "LIVE WALL") == true }
            idx?.let { (c.parent as? View)?.scrollTo(0, c.getChildAt(it).top) } } }
    }

    private fun tabRow(): View {
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; layoutParams = UiKit.lp(this@WallpaperActivity, 6) }
        TABS.forEach { (k, l) ->
            val on = k == tab
            row.addView(TextView(this).apply {
                text = l; textSize = 14f; gravity = android.view.Gravity.CENTER; typeface = android.graphics.Typeface.DEFAULT_BOLD
                setTextColor(if (on) UiKit.ON_ACCENT else UiKit.TEXT); setPadding(0, UiKit.dp(context, 10), 0, UiKit.dp(context, 10))
                background = UiKit.bg(context, if (on) UiKit.ACCENT else UiKit.SURFACE2, 14, if (on) 0 else UiKit.STROKE2, if (on) 0f else 1f)
                setOnClickListener { if (tab != k) { tab = k; render(); (body.parent as? View)?.scrollTo(0, 0) } }
            }, LinearLayout.LayoutParams(0, -2, 1f).apply { rightMargin = UiKit.dp(this@WallpaperActivity, 6) })
        }
        return row
    }

    private fun renderAi(c: LinearLayout) {
        c.addView(UiKit.helper(this, "Jo bolo wahi banega — har baar naya, unique (AI abhi banata hai, koi random photo nahi). 2–3 option, tum chuno."))
        val f = UiKit.field(this, "Kya chahiye? jaise: neon Iron Man helmet", prompt)
        c.addView(f)
        c.addView(UiKit.chips(this, listOf("neon Iron Man helmet", "dark space with planets", "Krishna minimal art", "cyberpunk city in rain", "Friday arc reactor blue").map { ex ->
            UiKit.chip(this, ex).apply { isClickable = true; setOnClickListener { prompt = ex; generate() } } }))
        c.addView(UiKit.chips(this, listOf(WallTarget.HOME, WallTarget.LOCK, WallTarget.BOTH).map { t ->
            UiKit.chip(this, (if (t == target) "● " else "") + WallTarget.label(t), if (t == target) UiKit.ChipKind.WARN else UiKit.ChipKind.NORMAL).apply { isClickable = true; setOnClickListener { target = t; render() } } }))
        c.addView(UiKit.primary(this, "✨ Banao (AI, unique)") { prompt = f.text.toString().trim(); if (prompt.isBlank()) prompt = "wallpaper"; generate() }.apply { layoutParams = UiKit.lp(this@WallpaperActivity, 8) })
        spec?.let { c.addView(UiKit.text(this, "Friday ne samjha: " + it.prompt.substringBefore(", vertical phone"), 13f, UiKit.DIM)) }
        busy?.let { c.addView(UiKit.text(this, it, 15f, UiKit.ACCENT, bold = true)) }
        if (previews.isNotEmpty()) {
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            previews.forEach { pv ->
                val sel = pv == picked
                val fr = FrameLayout(this).apply { setPadding(UiKit.dp(context, 3), UiKit.dp(context, 3), UiKit.dp(context, 3), UiKit.dp(context, 3)); background = UiKit.bg(context, if (sel) UiKit.ACCENT else 0x22FFFFFF, 14) }
                val iv = ImageView(this).apply { scaleType = ImageView.ScaleType.CENTER_CROP; setImageBitmap(WallImg.load(pv.file, 360)); contentDescription = pv.source }
                fr.addView(iv, FrameLayout.LayoutParams(UiKit.dp(this, 120), UiKit.dp(this, 266)))
                fr.addView(TextView(this).apply { text = pv.source; textSize = 10f; setTextColor(0xFFFFFFFF.toInt()); setBackgroundColor(0x88000000.toInt()); setPadding(8, 2, 8, 2) }, FrameLayout.LayoutParams(-2, -2, android.view.Gravity.BOTTOM))
                fr.setOnClickListener { picked = pv; render() }
                row.addView(fr, LinearLayout.LayoutParams(-2, -2).apply { rightMargin = UiKit.dp(this@WallpaperActivity, 8) })
            }
            c.addView(HorizontalScrollView(this).apply { addView(row); layoutParams = UiKit.lp(this@WallpaperActivity, 10) })
            c.addView(UiKit.primary(this, "✅ Ye lagao (${WallTarget.label(target)})") { applyPicked(false) }.apply { layoutParams = UiKit.lp(this@WallpaperActivity, 10) })
            c.addView(UiKit.secondary(this, "🪟 Isko 3D depth wallpaper banao") { applyPicked(true) }.apply { layoutParams = UiKit.lp(this@WallpaperActivity, 8) })
            c.addView(UiKit.ghost(this, "🔁 Aur options") { generate() })
        }
        if (note.isNotBlank()) c.addView(UiKit.text(this, note, 14f, if (note.startsWith("✅") || note.startsWith("↩️")) UiKit.OK else UiKit.TEXT, bold = true))
        history(c)
        c.addView(UiKit.ghost(this, "🎨 Offline art (bina internet)") { prompt = f.text.toString().trim(); offline() })
        c.addView(UiKit.helper(this, "Bolke bhi: \"neon Iron Man wallpaper laga\" (AI), \"anime wallpaper laga do\" (Ready), \"live wallpaper laga\", \"3D wallpaper laga\", \"pichla wallpaper wapas\". Telegram se bhi."))
    }

    private fun renderLive(c: LinearLayout) {
        val a = this
        busy?.let { c.addView(UiKit.text(this, it, 15f, UiKit.ACCENT, bold = true)) }
        if (note.isNotBlank()) c.addView(UiKit.text(this, note, 14f, if (note.startsWith("✅") || note.startsWith("↩️")) UiKit.OK else UiKit.TEXT, bold = true))
        // v1.37 ready-made live wallpapers: 16 built-in (drawn on the phone) + free-licence video loops
        c.addView(UiKit.section(this, "Ready live wallpapers"))
        c.addView(UiKit.helper(this, "Tap = chalta hua preview → \"Home screen pe lagao\". Phone pe hi bante hain: internet nahi, 30 fps tak, screen band / app upar = ruk jaate hain."))
        val (cw, ch) = cellSize()
        val activeMode = if (LiveWall.isActive(this)) WallStore.liveMode(this) else ""
        val pg = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; layoutParams = UiKit.lp(a, 6) }
        LivePresets.ALL.chunked(3).forEach { rowItems ->
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            rowItems.forEach { p -> row.addView(liveCell(p.id, p.chip, null, cw, ch, p.id == activeMode), LinearLayout.LayoutParams(cw, ch).apply { rightMargin = UiKit.dp(a, 6); bottomMargin = UiKit.dp(a, 6) }) }
            pg.addView(row)
        }
        c.addView(pg)
        c.addView(UiKit.section(this, "Ready video live wallpapers"))
        c.addView(UiKit.helper(this, "Asli videos, free licence (Wikimedia Commons, credit preview mein). Ek baar download, phir bina net chalti hai. Awaaz band."))
        val vg = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; layoutParams = UiKit.lp(a, 6) }
        LiveVideos.ALL.chunked(3).forEach { rowItems ->
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            rowItems.forEach { v -> row.addView(liveCell(v.id, "${v.emoji} ${v.label}", v, cw, ch, false), LinearLayout.LayoutParams(cw, ch).apply { rightMargin = UiKit.dp(a, 6); bottomMargin = UiKit.dp(a, 6) }) }
            vg.addView(row)
        }
        c.addView(vg)
        c.addView(UiKit.text(this, LivePreviewActivity.LOCK_NOTE, 12f, UiKit.DIM).apply { setPadding(0, UiKit.dp(a, 6), 0, 0) })
        c.addView(UiKit.section(this, "Apna live wallpaper"))
        c.addView(UiKit.secondary(this, "🎬 Apni video chuno (loop, bina awaaz)") { pickVideo() }.apply { layoutParams = UiKit.lp(this@WallpaperActivity, 8) })
        c.addView(UiKit.secondary(this, "🎞️ Friday ki last edit video") {
            val v = LiveWall.fridayVideo(this); if (v == null) { note = "Friday ki koi edit video nahi mili."; render() } else Thread { val m = LiveWall.useVideo(this, v); runOnUiThread { note = m; render() } }.start() }.apply { layoutParams = UiKit.lp(this@WallpaperActivity, 8) })
        c.addView(UiKit.toggleRow(this, "🔋", "Low-power mode", "15 fps + sensor dheema. Screen band = sab band (hamesha).", WallStore.lowPower(this)) { WallStore.setLowPower(this, it) })
    }

    /** A live gallery tile: animated mini-render for presets, the clip's poster for videos (with size + ✅ when already downloaded). */
    private fun liveCell(id: String, label: String, v: LiveVideo?, cw: Int, ch: Int, active: Boolean): View {
        val fr = FrameLayout(this).apply { background = UiKit.bg(context, UiKit.SURFACE2, 12); clipToOutline = true; contentDescription = label }
        if (v == null) fr.addView(PresetView(this, id, 12).also { it.animate = autoLoad }, FrameLayout.LayoutParams(cw, ch))
        else { val iv = ImageView(this).apply { scaleType = ImageView.ScaleType.CENTER_CROP; setBackgroundColor(0xFF0A2A31.toInt()) }; fr.addView(iv, FrameLayout.LayoutParams(cw, ch))
            ReadyThumbs.get(v.thumb)?.let { b -> iv.setImageBitmap(b) } ?: if (autoLoad) ReadyThumbs.load(this, v.thumb, iv) else Unit
            fr.addView(TextView(this).apply { text = (if (LiveVideoStore.cached(context, v) != null) "✅ " else "⬇️ ") + "${v.approxMb.let { if (it < 10) String.format(java.util.Locale.US, "%.1f", it) else it.toInt().toString() }} MB · ${v.seconds}s"; textSize = 9f
                setTextColor(0xFFFFFFFF.toInt()); background = UiKit.bg(context, 0xAA000000.toInt(), 8); setPadding(8, 2, 8, 2) }, FrameLayout.LayoutParams(-2, -2, android.view.Gravity.TOP or android.view.Gravity.START).apply { setMargins(6, 6, 0, 0) }) }
        fr.addView(TextView(this).apply { text = (if (active) "● " else "") + label; textSize = 11f; typeface = android.graphics.Typeface.DEFAULT_BOLD; setTextColor(if (active) UiKit.ACCENT else 0xFFFFFFFF.toInt())
            setBackgroundColor(0x99000000.toInt()); setPadding(10, 6, 10, 6); maxLines = 2 }, FrameLayout.LayoutParams(-1, -2, android.view.Gravity.BOTTOM))
        fr.setOnClickListener { try { startActivity(Intent(this, LivePreviewActivity::class.java).putExtra(LivePreviewActivity.EXTRA_ID, id)) } catch (_: Exception) {} }
        return fr
    }

    private fun render3d(c: LinearLayout) {
        val a = this
        busy?.let { c.addView(UiKit.text(this, it, 15f, UiKit.ACCENT, bold = true)) }
        if (note.isNotBlank()) c.addView(UiKit.text(this, note, 14f, if (note.startsWith("✅") || note.startsWith("↩️")) UiKit.OK else UiKit.TEXT, bold = true))
        // v1.37 Ready 3D gallery (top)
        c.addView(UiKit.section(this, "Ready 3D wallpapers · 4K / HD"))
        c.addView(UiKit.helper(this, "Asli 3D render wallpapers — tap karke dekho, phir Home / Lock / Dono. Sirf SFW. Badge asli size batata hai: 4K sirf tab jab sach mein 4K ho."))
        val chips = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        Ready3D.CHIPS.forEach { id ->
            val on = id == readyCat
            chips.addView(UiKit.chip(this, ReadyCats.of(id)!!.chip, if (on) UiKit.ChipKind.WARN else UiKit.ChipKind.NORMAL).apply { isClickable = true; setOnClickListener { pickCat(id) } },
                LinearLayout.LayoutParams(-2, -2).apply { rightMargin = UiKit.dp(a, 8) })
        }
        c.addView(HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(chips); layoutParams = UiKit.lp(a, 8) })
        if (readyNote.isNotBlank()) c.addView(UiKit.text(this, readyNote, 13f, if (readyNote.startsWith("🚫")) UiKit.ACCENT else UiKit.DIM).apply { setPadding(0, UiKit.dp(a, 8), 0, 0) })
        val g = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; layoutParams = UiKit.lp(a, 8) }
        grid = g; c.addView(g); fillGrid()
        if (readyLoading) c.addView(UiKit.text(this, "⏳ 3D wallpapers aa rahe hain…", 14f, UiKit.ACCENT, bold = true).apply { setPadding(0, UiKit.dp(a, 10), 0, 0) })
        else if (readyMore && readyItems.isNotEmpty()) c.addView(UiKit.ghost(this, "⬇️ Aur 3D dikhao") { loadReady(false) })
        if (readyItems.isEmpty() && !readyLoading && readyPage == 0 && autoLoad) c.post { loadReady(true) }
        // v1.31 generated / live 3D (kept)
        c.addView(UiKit.section(this, "3D wallpaper · live (phone hilao to hilta hai)"))
        c.addView(UiKit.helper(this, "Photo wala: image ke 3 layer (peeche blur, beech, aage subject). Arc reactor / planet: asli 3D (OpenGL)."))
        c.addView(UiKit.chips(this, WallLive.THREE_D.map { (k, l) ->
            UiKit.chip(this, l).apply { isClickable = true; setOnClickListener {
                if (k == "parallax") { val src = picked?.file ?: WallStore.lastImage(this@WallpaperActivity)
                    if (src == null) { note = "Pehle ek wallpaper lagao/banao, phir \"3D depth\" dabao."; render() } else { busy = "🪟 3D depth bana raha hoon…"; render(); Thread { val m = LiveWall.parallax(this@WallpaperActivity, src); runOnUiThread { busy = null; note = m; render() } }.start() } }
                else { note = LiveWall.set(this@WallpaperActivity, k); render() } } } }))
        c.addView(UiKit.toggleRow(this, "🔋", "Low-power mode", "Kam FPS + sensor dheema. Screen band = sab band (hamesha).", WallStore.lowPower(this)) { WallStore.setLowPower(this, it) })
        c.addView(UiKit.helper(this, "Bolke bhi: \"Friday 3D wallpaper laga\", \"4K wallpaper dikhao\"."))
    }

    private fun history(c: LinearLayout) {
        c.addView(UiKit.section(this, "History"))
        val hist = WallStore.history(this)
        if (hist.size >= 2) c.addView(UiKit.secondary(this, "↩️ Pichla wallpaper wapas") { busy = "Wapas laga raha hoon…"; render(); Thread { val r = WallApply.previous(this); runOnUiThread { busy = null; note = r.second; render() } }.start() })
        if (hist.isEmpty()) c.addView(UiKit.helper(this, "Abhi koi wallpaper Friday ne nahi lagaya."))
        else {
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            hist.reversed().take(8).forEach { e -> val iv = ImageView(this).apply { scaleType = ImageView.ScaleType.CENTER_CROP; setImageBitmap(WallImg.load(File(e.path), 200)); contentDescription = e.prompt
                setOnClickListener { busy = "Laga raha hoon…"; render(); Thread { val r = WallApply.apply(this@WallpaperActivity, File(e.path), e.target, e.prompt); runOnUiThread { busy = null; note = r.second; render() } }.start() } }
                row.addView(iv, LinearLayout.LayoutParams(UiKit.dp(this, 64), UiKit.dp(this, 140)).apply { rightMargin = UiKit.dp(this@WallpaperActivity, 6) }) }
            c.addView(HorizontalScrollView(this).apply { addView(row); layoutParams = UiKit.lp(this@WallpaperActivity, 8) })
        }
    }

    // ------------------------------------------------------------------ v1.35 READY gallery
    private fun renderReady(c: LinearLayout) {
        val a = this
        c.addView(UiKit.helper(this, "Ready HD wallpapers — ek tap pe dekho, phir Home / Lock / Dono pe lagao. Sab free aur safe (SFW)."))
        // search
        val sr = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = android.view.Gravity.CENTER_VERTICAL; layoutParams = UiKit.lp(a, 6) }
        val q = UiKit.field(this, "🔍 Dhoondo: tiger, neon city, Goku…", readyQuery).apply { isSingleLine = true; imeOptions = android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH }
        q.setOnEditorActionListener { v, _, _ -> search(v.text.toString()); true }
        sr.addView(q, LinearLayout.LayoutParams(0, -2, 1f))
        sr.addView(TextView(this).apply { text = "Search"; textSize = 15f; typeface = android.graphics.Typeface.DEFAULT_BOLD; setTextColor(UiKit.ON_ACCENT); gravity = android.view.Gravity.CENTER
            setPadding(UiKit.dp(context, 14), UiKit.dp(context, 12), UiKit.dp(context, 14), UiKit.dp(context, 12)); background = UiKit.bg(context, UiKit.ACCENT, 14)
            setOnClickListener { search(q.text.toString()) } }, LinearLayout.LayoutParams(-2, -2).apply { leftMargin = UiKit.dp(a, 8); topMargin = UiKit.dp(a, 6) })
        c.addView(sr)
        // category chips (one scrolling row)
        val chips = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val ids = ReadyCats.CHIPS + (if (readyCat == ReadyCats.SEARCH) listOf(ReadyCats.SEARCH) else emptyList())
        ids.forEach { id ->
            val on = id == readyCat
            val label = if (id == ReadyCats.SEARCH) "🔍 \"${readyQuery.take(14)}\"" else ReadyCats.of(id)!!.chip
            chips.addView(UiKit.chip(this, label, if (on) UiKit.ChipKind.WARN else UiKit.ChipKind.NORMAL).apply { isClickable = true; setOnClickListener { pickCat(id) } },
                LinearLayout.LayoutParams(-2, -2).apply { rightMargin = UiKit.dp(a, 8) })
        }
        c.addView(HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(chips); layoutParams = UiKit.lp(a, 10) })
        // auto-change card (collapsed by default)
        c.addView(autoCard())
        if (readyNote.isNotBlank()) c.addView(UiKit.text(this, readyNote, 13f, if (readyNote.startsWith("🚫")) UiKit.ACCENT else UiKit.DIM).apply { setPadding(0, UiKit.dp(a, 8), 0, 0) })
        val g = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; layoutParams = UiKit.lp(a, 8) }
        grid = g; c.addView(g); fillGrid()
        if (readyLoading) c.addView(UiKit.text(this, "⏳ Wallpapers aa rahe hain…", 14f, UiKit.ACCENT, bold = true).apply { setPadding(0, UiKit.dp(a, 10), 0, 0) })
        else if (readyMore && readyItems.isNotEmpty()) c.addView(UiKit.ghost(this, "⬇️ Aur dikhao") { loadReady(false) })
        if (readyItems.isEmpty() && !readyLoading && readyPage == 0 && autoLoad) c.post { loadReady(true) }
        c.addView(UiKit.helper(this, "Bolke bhi: \"anime wallpaper laga do\", \"dark wallpaper lock screen pe\", \"favourite wallpaper laga\", \"Friday wallpaper badlo\". Apna unique chahiye? ✨ AI tab."))
        if (WallStore.history(this).size >= 2) c.addView(UiKit.ghost(this, "↩️ Pichla wallpaper wapas") { Thread { val r = WallApply.previous(this); runOnUiThread { readyNote = r.second; render() } }.start() })
    }

    private fun cellSize(): Pair<Int, Int> {
        val w = resources.displayMetrics.widthPixels - UiKit.dp(this, 36) - UiKit.dp(this, 12)
        val cw = (w / 3).coerceAtLeast(UiKit.dp(this, 90))
        return cw to (cw * 16 / 9)
    }

    private fun fillGrid() {
        val g = grid ?: return
        g.removeAllViews()
        val (cw, ch) = cellSize(); val favs = ReadyStore.favs(this).map { it.id }.toSet()
        readyItems.chunked(3).forEach { rowItems ->
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            rowItems.forEach { it -> row.addView(cell(it, cw, ch, it.id in favs), LinearLayout.LayoutParams(cw, ch).apply { rightMargin = UiKit.dp(this@WallpaperActivity, 6); bottomMargin = UiKit.dp(this@WallpaperActivity, 6) }) }
            g.addView(row)
        }
        if (readyItems.isEmpty() && !readyLoading && readyPage > 0) g.addView(UiKit.helper(this, if (readyCat == ReadyCats.FAV) "❤️ dabake wallpapers yahan save karo." else "Kuch nahi mila."))
    }

    private fun cell(it: ReadyItem, cw: Int, ch: Int, fav: Boolean): View {
        val fr = FrameLayout(this).apply { background = UiKit.bg(context, UiKit.SURFACE2, 12); clipToOutline = true; contentDescription = it.credit }
        val iv = ImageView(this).apply { scaleType = ImageView.ScaleType.CENTER_CROP; setBackgroundColor(0xFF0A2A31.toInt()) }
        fr.addView(iv, FrameLayout.LayoutParams(cw, ch))
        ReadyThumbs.get(it.thumb)?.let { b -> iv.setImageBitmap(b) } ?: ReadyThumbs.load(this, it.thumb, iv)
        if (fav) fr.addView(TextView(this).apply { text = "❤️"; textSize = 13f; setPadding(8, 4, 8, 4) }, FrameLayout.LayoutParams(-2, -2, android.view.Gravity.TOP or android.view.Gravity.END))
        // v1.37: truthful resolution badge (4K only when it really is)
        ReadyRes.badge(it.w, it.h).takeIf { b -> b.isNotBlank() }?.let { b -> fr.addView(TextView(this).apply { text = b; textSize = 10f; typeface = android.graphics.Typeface.DEFAULT_BOLD
            setTextColor(if (b == "4K") UiKit.ON_ACCENT else 0xFFFFFFFF.toInt()); background = UiKit.bg(context, if (b == "4K") UiKit.ACCENT else 0xAA000000.toInt(), 8); setPadding(10, 3, 10, 3) },
            FrameLayout.LayoutParams(-2, -2, android.view.Gravity.TOP or android.view.Gravity.START).apply { setMargins(8, 8, 0, 0) }) }
        fr.setOnClickListener { _ -> try { startActivity(Intent(this, ReadyPreviewActivity::class.java).putExtra(ReadyPreviewActivity.EXTRA_ITEM, it.toJson().toString())) } catch (_: Exception) {} }
        return fr
    }

    private fun pickCat(id: String) {
        if (id == readyCat && readyItems.isNotEmpty()) return
        readyCat = id; if (id != ReadyCats.SEARCH && !Ready3D.is3d(id)) ReadyStore.setLastCat(this, id)
        readyItems.clear(); readyPage = 0; readyMore = true; readyNote = ""; readyGen++
        render(); (body.parent as? View)?.scrollTo(0, 0)
        loadReady(true)
    }
    private fun search(text: String) {
        val t = text.trim(); if (t.isBlank()) return
        readyQuery = t
        try { (getSystemService(INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager).hideSoftInputFromWindow(body.windowToken, 0) } catch (_: Exception) {}
        if (ReadySfw.clean(t) == null) { readyNote = "🚫 Ye search allowed nahi. Sirf safe (SFW) wallpapers milte hain."; readyCat = ReadyCats.SEARCH; readyItems.clear(); readyPage = 1; readyMore = false; render(); return }
        readyCat = ReadyCats.SEARCH; readyItems.clear(); readyPage = 0; readyMore = true; readyNote = ""; readyGen++
        render(); loadReady(true)
    }
    /** Next page (background thread); results from a chip he already left are dropped. */
    fun loadReady(first: Boolean) {
        if (readyLoading || (!first && !readyMore)) return
        readyLoading = true; val gen = readyGen; val cat = readyCat; val page = readyPage + 1; val q = readyQuery
        if (first) render()
        Thread {
            val r = try { ReadyRepo.page(this, cat, page, q) } catch (e: Exception) { ReadyRepo.Result(emptyList(), "Load nahi hua: ${e.message?.take(40)}", false) }
            runOnUiThread {
                if (gen != readyGen || isFinishing) return@runOnUiThread
                readyLoading = false; readyPage = page
                val seen = readyItems.map { it.id }.toHashSet()
                readyItems.addAll(r.items.filter { seen.add(it.id) })
                readyMore = r.more && r.items.isNotEmpty() && readyItems.size < 600
                if (page == 1 || r.note.startsWith("Internet") || r.note.startsWith("Wallhaven")) readyNote = r.note
                render()
            }
        }.start()
    }

    private fun autoCard(): View {
        val a = this; val s = ReadyStore.auto(this)
        val box = UiKit.box(this)
        box.addView(LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = android.view.Gravity.CENTER_VERTICAL
            addView(UiKit.text(context, "🔁 Auto-change: " + ReadyAuto.describe(s), 14f, if (s.on) UiKit.OK else UiKit.TEXT, bold = true), LinearLayout.LayoutParams(0, -2, 1f))
            addView(UiKit.text(context, if (autoOpen) "▲" else "▼", 14f, UiKit.DIM))
            setOnClickListener { autoOpen = !autoOpen; render() } })
        if (!autoOpen) return box
        box.addView(UiKit.toggleRow(this, "🔁", "Khud wallpaper badlo", "Battery low ho to nahi chalega; Android thoda aage-peeche chala sakta hai.", s.on) { on -> save(s.copy(on = on)) })
        box.addView(UiKit.text(this, "Kitni der mein", 13f, UiKit.DIM).apply { setPadding(0, UiKit.dp(a, 8), 0, 0) })
        box.addView(UiKit.chips(this, ReadyAuto.INTERVALS.map { (k, l) -> UiKit.chip(this, (if (k == s.every) "● " else "") + l, if (k == s.every) UiKit.ChipKind.WARN else UiKit.ChipKind.NORMAL).apply { isClickable = true; setOnClickListener { save(s.copy(every = k)) } } }))
        box.addView(UiKit.text(this, "Kahan se", 13f, UiKit.DIM).apply { setPadding(0, UiKit.dp(a, 8), 0, 0) })
        box.addView(UiKit.chips(this, (listOf(ReadyCats.FAV) + ReadyCats.BROWSE + listOf(ReadyCats.TRENDING, ReadyCats.TODAY)).map { k -> val c = ReadyCats.of(k)!!
            UiKit.chip(this, (if (k == s.source) "● " else "") + c.chip, if (k == s.source) UiKit.ChipKind.WARN else UiKit.ChipKind.NORMAL).apply { isClickable = true; setOnClickListener { save(s.copy(source = k)) } } }))
        box.addView(UiKit.text(this, "Kahan lagaun", 13f, UiKit.DIM).apply { setPadding(0, UiKit.dp(a, 8), 0, 0) })
        box.addView(UiKit.chips(this, listOf(WallTarget.HOME, WallTarget.LOCK, WallTarget.BOTH).map { t -> UiKit.chip(this, (if (t == s.target) "● " else "") + WallTarget.label(t), if (t == s.target) UiKit.ChipKind.WARN else UiKit.ChipKind.NORMAL).apply { isClickable = true; setOnClickListener { save(s.copy(target = t)) } } }))
        box.addView(UiKit.toggleRow(this, "📶", "Sirf WiFi pe", "Mobile data bachega. Favourites phone mein save hote hain, unke liye net nahi chahiye.", s.wifiOnly) { on -> save(s.copy(wifiOnly = on)) })
        ReadyStore.lastRun(this).takeIf { it.isNotBlank() }?.let { box.addView(UiKit.text(this, "Pichli baar: $it", 12f, UiKit.DIM)) }
        box.addView(UiKit.secondary(this, "⚡ Abhi badlo") { readyNote = ReadyApply.startLine(s.source); render(); Thread { val m = ReadyAutoJob.runOnce(this); runOnUiThread { readyNote = m; render() } }.start() }.apply { layoutParams = UiKit.lp(a, 8) })
        return box
    }
    private fun save(s: ReadyAuto.Settings) {
        ReadyStore.saveAuto(this, s); val ok = ReadyAutoJob.schedule(this, s)
        readyNote = if (!s.on) "Auto-change band." else if (ok) "✅ Auto-change chalu: " + ReadyAuto.describe(s) else "Auto-change set nahi hua (phone ne mana kiya)."
        if (s.on && s.source == ReadyCats.FAV && ReadyStore.favs(this).isEmpty()) readyNote += "\nAbhi koi favourite nahi — kisi wallpaper pe ❤️ dabao."
        render()
    }

}
