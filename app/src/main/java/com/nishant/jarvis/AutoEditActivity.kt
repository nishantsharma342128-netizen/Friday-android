package com.nishant.jarvis

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import android.widget.VideoView
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.transformer.Transformer
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.Executors

/**
 * v1.4/v1.5 FRIDAY auto editor screen (v1.5: PRO engine, reference styles, saved presets): pick raw video -> options (all ON) -> progress with spoken updates -> preview,
 * title/description/hashtags with Copy, share to WhatsApp / YouTube / Instagram. While open, follow-up voice edits
 * ("captions hatao", "music lagao", "hook badlo: ...", "grade hatao", "pehle 3 second kaato", "thumbnail lagao",
 * "dobara banao") re-export the video.
 */
@OptIn(markerClass = [UnstableApi::class])
class AutoEditActivity : Activity(), Assistant.EditorTarget {
    companion object {
        const val EXTRA_PICK = "pick"
        const val EXTRA_REF = "ref"
        const val EXTRA_STYLE = "style"
        private const val REQ_REF = 44
        private val SPEEDS = listOf(1.0f, 1.1f, 1.2f, 1.25f)
        private val SFX = listOf(0f to "Off", 0.6f to "Light", 1f to "Normal", 1.5f to "Heavy")
        private val TRANS = listOf("leak" to "Light leak", "glitch" to "Glitch", "flash" to "Flash", "none" to "Cut")
        const val EXTRA_REF_SHARED = "ref_shared"
        /** v1.33: the Video Editor hub already picked the video (content uri string) — skip the picker. */
        const val EXTRA_SOURCE_URI = "source_uri"
        /** v1.9: Focused Trader is the DEFAULT style. A v1.8 saved profile (no "scenes" key) moves onto it, keeping his cut settings;
         *  a style he picked in v1.9 ("scenes" saved, incl. "none" = Classic PRO) is respected. */
        fun defaultPro(): ProOptions {
            val saved = Prefs.proDefaults.takeIf { it.isNotBlank() }?.let { try { org.json.JSONObject(it) } catch (_: Exception) { null } }
            val base = saved?.let { try { ProOptionsJson.fromJson(it) } catch (_: Exception) { null } }
                ?.copy(hookText = null, thumbUri = null, trimStartMs = 0, trimEndMs = 0, forceKeep = emptyList(), forceCut = emptyList(), deepCut = false, studio = null, myClips = emptyList(),
                    directorPlan = null, videoType = null, videoRoi = null, videoWhy = null)
                ?: ProOptions(grade = Grades.of(Prefs.editGrade), music = Prefs.editMusic.ifBlank { null })
            // v1.32: Creator Reel (face first, no cards) is the default. The Focused Trader default he got before (white keyword
            // cards, template cards) moves onto it once; a style he picks after that (incl. Focused Trader again) is respected.
            val migrate = !Prefs.reelMigrated && saved?.optString("scenes") == FocusedTrader.ID
            if (!Prefs.reelMigrated) Prefs.reelMigrated = true
            val out = if (saved == null || !saved.has("scenes") || migrate) CreatorReel.options(base) else base
            // v1.28: "is link se reference le ke edit kar" → the reference's pace picks the cut strength for 24 h
            val o2 = try { JarvisApp.ctx?.let { RefStore.fresh(it) }?.let { out.copy(cutStrength = it.second.lowercase()) } ?: out } catch (_: Throwable) { out }
            // v1.64.1: 🎬 Smart Edit is the one editor — a new edit starts on it (Cartoon Short / saved styles are picked explicitly)
            return o2.copy(smartPro = true, smartPlan = null)
        }
        private const val REQ_VIDEO = 41
        private const val REQ_THUMB = 42
        private const val REQ_CLIPS = 46
        private const val REQ_PRESENTER = 47
        private const val REQ_MUSIC = 43
        private val MUSIC = listOf("loop_hiphop" to "Hip-hop (Mixkit)", "loop_lofi" to "Lo-fi", "loop_upbeat" to "Upbeat")
        private val io = Executors.newSingleThreadExecutor()
    }

    private lateinit var body: LinearLayout
    private lateinit var foot: LinearLayout
    private var job: AutoEditJob? = null
    private var busy = false
    private var progressBar: ProgressBar? = null
    private var progressText: TextView? = null
    private var spokenEta = false
    private val name get() = Prefs.userName.ifBlank { "boss" }
    private var pendingRef = false
    private var lastProfile: StyleProfile? = null
    private var pendingPro: ProOptions? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Persona.route(Persona.FRIDAY)
        // v1.11: simple UI: scrolling body + one orange button pinned in the footer
        val (root, b, f) = UiKit.screen(this)
        body = b; foot = f
        setContentView(root)
        Perms.applyInsets(root)
        if (Build.VERSION.SDK_INT >= 33) onBackInvokedDispatcher.registerOnBackInvokedCallback(android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT) { onBackStep() }
        job = AutoEditJob.last(this)?.takeIf { File(it.source).exists() }
        if (savedInstanceState == null) {
            pendingRef = intent.getBooleanExtra(EXTRA_REF, false)
            intent.getStringExtra(EXTRA_STYLE)?.let { n -> applyPreset(n, run = false) }
            // v1.9: a reel shared into JARVIS ("Reference add karo")
            if (intent.getBooleanExtra(EXTRA_REF_SHARED, false)) intent.data?.let { u -> body.post { learnRef(u) } }
        }
        val preUri = if (savedInstanceState == null) intent.getStringExtra(EXTRA_SOURCE_URI)?.let { try { Uri.parse(it) } catch (_: Exception) { null } } else null
        if (preUri != null) { showOptions(); useSource(preUri) }
        else if (intent.getBooleanExtra(EXTRA_PICK, false) && savedInstanceState == null) { pickVideo(); showOptions() }
        else if (EditRunner.exporting) { busy = true; EditRunner.job?.let { job = it }; showProgress(EditRunner.status) }
        else if (job?.outputFile?.let { File(it).exists() } == true) showResult() else showOptions()
    }

    @Deprecated("pre-Android 13 back")
    override fun onBackPressed() = onBackStep()

    override fun onResume() { super.onResume(); Assistant.editorTarget = this }
    override fun onPause() { if (Assistant.editorTarget === this) Assistant.editorTarget = null; super.onPause() }

    private fun say(s: String, then: (() -> Unit)? = null) = Assistant.say(s, then = then)

    // ------------------------------------------------------------------ v1.11 simple screens (3 steps, progress, error, result)
    private var step = 1
    private var where = "step"           // step | adv | cuts | progress | error | result
    private var ring: UiKit.RingView? = null
    private var statusLine: TextView? = null
    private var bigLine: TextView? = null
    private var stageRows: List<TextView> = emptyList()
    private var exportMode = true
    private var hookField: EditText? = null
    private var runStartedAt = 0L
    private var planning = false

    private fun opt(): ProOptions = job?.pro ?: pendingPro ?: defaultPro()
    private fun setOpt(o: ProOptions) { val j = job; if (j != null) { j.pro = o; j.save(this) } else pendingPro = o }
    private fun keepHook() { hookField?.let { f -> setOpt(opt().copy(hookText = f.text.toString().trim().ifBlank { null })) } }

    private fun frame(title: String, stepper: Int = 0, back: (() -> Unit)? = { onBackStep() }) {
        body.removeAllViews(); foot.removeAllViews()
        progressBar = null; progressText = null; ring = null; statusLine = null; bigLine = null; stageRows = emptyList(); hookField = null
        val mic = UiKit.text(this, "🎤", 22f).apply {
            gravity = Gravity.CENTER; background = UiKit.bg(context, UiKit.SURFACE, 24); contentDescription = "Bolo"
            setOnClickListener { Assistant.listenNow() }
        }
        body.addView(UiKit.appBar(this, title, back, mic.also { it.layoutParams = LinearLayout.LayoutParams(Ui.dp(this, 48), Ui.dp(this, 48)) }))
        if (stepper > 0) body.addView(UiKit.stepper(this, stepper))
    }

    private fun onBackStep() {
        when {
            where == "adv" || where == "cuts" || where == "error" -> { step = 3; showOptions() }
            where == "step" && step > 1 -> { keepHook(); step--; showOptions() }
            else -> finish()
        }
    }

    private fun showOptions() { where = "step"; planLine = null; when { job == null || step <= 1 -> showStep1(); step == 2 -> showStep2(); else -> showStep3() }; interruptedCard() }

    /** v1.55: small status line on step 3 while the preview finds the cuts (the export screen is only for the real edit). */
    private var planLine: TextView? = null

    /** v1.55 "fir se shuru karo": an edit that was killed with the app (or phone restart) is never silently forgotten. */
    private fun interruptedCard() {
        val src = EditRunner.interrupted(this) ?: return
        val card = UiKit.box(this, warn = true)
        card.addView(UiKit.text(this, "⚠️ Pichla edit poora nahi hua", 17f, UiKit.TEXT, bold = true))
        card.addView(UiKit.helper(this, "App ya phone band hone se beech mein ruk gaya. Wahi video phir se banau?"))
        card.addView(UiKit.primary(this, "🔁  Fir se shuru karo") {
            val j = AutoEditJob.last(this)?.takeIf { it.source == src } ?: job?.takeIf { it.source == src } ?: AutoEditJob(src, pro = opt())
            EditRunner.clearPending(this); job = j; run(j, analyze = j.speech.isEmpty())
        })
        card.addView(UiKit.ghost(this, "Chhodo") { EditRunner.clearPending(this); showOptions() })
        body.addView(card, minOf(1, body.childCount))
    }

    private fun showStep1() {
        step = 1
        val j = job
        frame("Video Edit", 1)
        body.addView(UiKit.title(this, "Kaunsi video edit karni hai?"))
        body.addView(UiKit.helper(this, "Apni raw video chuno. Lambi ho toh bhi chalega, Friday khud chhoti karega."))
        if (j == null) {
            val tile = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER; minimumHeight = Ui.dp(context, 200)
                background = UiKit.bg(context, UiKit.SURFACE, 20, UiKit.DASH, 2f, dashed = true); isClickable = true
                contentDescription = "Gallery se video chuno"; setOnClickListener { pickVideo() }
            }
            tile.addView(UiKit.text(this, "📁", 46f).apply { gravity = Gravity.CENTER })
            tile.addView(UiKit.text(this, "Gallery se video chuno", 20f, UiKit.TEXT, black = true).apply { gravity = Gravity.CENTER })
            tile.addView(UiKit.helper(this, "Ya Instagram/WhatsApp se “Share → Friday” karo").apply { gravity = Gravity.CENTER })
            body.addView(tile, UiKit.lp(this, 16))
        } else {
            val box = UiKit.box(this, ok = true)
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
            val thumb = android.widget.ImageView(this).apply { scaleType = android.widget.ImageView.ScaleType.CENTER_CROP; background = UiKit.bg(context, UiKit.BG, 12); clipToOutline = true }
            row.addView(thumb, LinearLayout.LayoutParams(Ui.dp(this, 84), Ui.dp(this, 132)).apply { marginEnd = Ui.dp(this@AutoEditActivity, 14) })
            val t = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            t.addView(UiKit.text(this, "✓ Video mil gayi", 18f, UiKit.OK, black = true))
            val info = UiKit.helper(this, File(j.source).name.take(28) + (if (j.durationMs > 0) " · ${(j.durationMs + 500) / 1000} sec" else ""))
            t.addView(info)
            t.addView(UiKit.text(this, "Badlo ›", 16f, UiKit.ACCENT, bold = true).apply { setPadding(0, Ui.dp(context, 10), 0, 0); minHeight = Ui.dp(context, 44); setOnClickListener { pickVideo() } })
            row.addView(t, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            box.addView(row)
            body.addView(box)
            io.execute {
                val r = android.media.MediaMetadataRetriever()
                try {
                    r.setDataSource(j.source)
                    val bm = r.getFrameAtTime(1_000_000)?.let { Bitmap.createScaledBitmap(it, 168, (168f * it.height / maxOf(1, it.width)).toInt().coerceAtLeast(1), true) }
                    val ms = r.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
                    val hasAudio = r.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO) == "yes"
                    val h = r.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
                    runOnUiThread {
                        bm?.let { thumb.setImageBitmap(it) }
                        if (ms > 0) info.text = File(j.source).name.take(28) + " · ${(ms + 500) / 1000} sec" + (if (h >= 720) " · HD" else "") + (if (hasAudio) " · awaaz hai ✓" else " · ⚠️ awaaz nahi")
                    }
                } catch (_: Throwable) { } finally { try { r.release() } catch (_: Throwable) { } }
            }
            body.addView(UiKit.secondary(this, "📁  Dusri video chuno") { pickVideo() })
        }
        val tip = UiKit.box(this)
        tip.addView(UiKit.text(this, "💡 Camera ki taraf dekh ke bolo. Friday ruk-ruk ke bola hua, retake aur side mein dekhna khud kaat dega.", 14f, UiKit.DIM))
        body.addView(tip)
        val next = UiKit.primary(this, "Aage: Style chuno  →") { step = 2; showOptions() }
        UiKit.setEnabledLook(next, j != null)
        foot.addView(next)
    }

    private fun styleThumb(file: File?, asset: String?): Bitmap? = try {
        when {
            file != null && file.exists() -> BitmapFactory.decodeFile(file.absolutePath)
            asset != null -> assets.open(asset).use { BitmapFactory.decodeStream(it) }
            else -> null
        }
    } catch (_: Throwable) { null }

    private fun styleTile(name: String, helper: String, thumb: Bitmap?, emoji: String, selected: Boolean, badge: String? = null, dashed: Boolean = false,
                          onLong: (() -> Unit)? = null, onClick: () -> Unit): View {
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setPadding(Ui.dp(context, 8), Ui.dp(context, 8), Ui.dp(context, 8), Ui.dp(context, 10))
            background = when { selected -> UiKit.bg(context, UiKit.SURFACE, 20, UiKit.ACCENT, 3f); dashed -> UiKit.bg(context, UiKit.BG, 20, UiKit.DASH, 2f, dashed = true); else -> UiKit.bg(context, UiKit.SURFACE, 20, UiKit.STROKE, 1.5f) }
            isClickable = true; contentDescription = name; setOnClickListener { onClick() }
            if (onLong != null) setOnLongClickListener { onLong(); true }
        }
        val pic = FrameLayout(this)
        if (thumb != null) pic.addView(android.widget.ImageView(this).apply { setImageBitmap(thumb); scaleType = android.widget.ImageView.ScaleType.CENTER_CROP; clipToOutline = true; background = UiKit.bg(context, UiKit.BG, 14) },
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        else pic.addView(UiKit.text(this, emoji, 44f).apply { gravity = Gravity.CENTER; background = UiKit.bg(context, if (dashed) UiKit.SURFACE else UiKit.PRIMARY, 14) },
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        if (badge != null) pic.addView(UiKit.text(this, badge, 13f, UiKit.ON_ACCENT, black = true).apply { setPadding(Ui.dp(context, 8), Ui.dp(context, 2), Ui.dp(context, 8), Ui.dp(context, 2)); background = UiKit.bg(context, UiKit.ACCENT, 10) },
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.START).apply { setMargins(Ui.dp(this@AutoEditActivity, 6), Ui.dp(this@AutoEditActivity, 6), 0, 0) })
        if (selected) pic.addView(UiKit.text(this, "✓", 18f, UiKit.ON_ACCENT, black = true).apply { gravity = Gravity.CENTER; background = android.graphics.drawable.GradientDrawable().apply { shape = android.graphics.drawable.GradientDrawable.OVAL; setColor(UiKit.ACCENT) } },
            FrameLayout.LayoutParams(Ui.dp(this, 32), Ui.dp(this, 32), Gravity.TOP or Gravity.END).apply { setMargins(0, Ui.dp(this@AutoEditActivity, 6), Ui.dp(this@AutoEditActivity, 6), 0) })
        col.addView(pic, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 138)))
        col.addView(UiKit.text(this, name, 17f, UiKit.TEXT, black = true).apply { setPadding(0, Ui.dp(context, 8), 0, 0); maxLines = 2 })
        col.addView(UiKit.text(this, helper, 13f, UiKit.DIM).apply { maxLines = 3 })
        return col
    }

    private fun showStep2() {
        step = 2
        frame("Video Edit", 2)
        body.addView(UiKit.title(this, "Video kaisi dikhe?"))
        body.addView(UiKit.helper(this, "Ek hi editor: 🎬 Smart Edit. Faceless channel ke liye Cartoon Short."))
        // v1.64.1 (his words: "purana editor hata ke, naya wala Gemini smart edit rehne de"): the old quick-edit styles
        // (Creator Reel / Viral / Focused / Simple / saved / reference) left this screen; Smart Edit is the ONE editor button.
        val o = opt()
        body.addView(UiKit.bigCard(this, "🎬", (if (o.smartPro) "✓ " else "") + "Smart Edit (pro)", SmartEntry.HELP) {
            pickSmartPro(); showOptions() }.apply { layoutParams = UiKit.lp(this@AutoEditActivity, 10) })
        val tiles = ArrayList<View>()
        tiles.add(styleTile(CartoonShort.NAME, "Faceless channel: cartoon presenter bolta hai, icons + tumhari clips, asli face kabhi nahi", styleThumb(null, "style_previews/cartoon.jpg"), "🧑‍🎨",
            CartoonShort.isOn(o)) { pickCartoon(); showOptions() })
        for (r in tiles.chunked(2)) {
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            for ((i, t) in r.withIndex()) row.addView(t, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f).apply { if (i == 0) marginEnd = Ui.dp(this@AutoEditActivity, 10) })
            if (r.size == 1) row.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
            body.addView(row, UiKit.lp(this, 12))
        }
        val nav = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        nav.addView(UiKit.secondary(this, "← Peeche") { step = 1; showOptions() }, LinearLayout.LayoutParams(0, Ui.dp(this, 60), 0.34f).apply { marginEnd = Ui.dp(this@AutoEditActivity, 10); topMargin = Ui.dp(this@AutoEditActivity, 10) })
        nav.addView(UiKit.primary(this, "Aage: Export →") { step = 3; showOptions() }, LinearLayout.LayoutParams(0, Ui.dp(this, 60), 0.66f).apply { topMargin = Ui.dp(this@AutoEditActivity, 10) })
        foot.addView(nav)
    }

    /** Long-press a saved style: rename (no delete API in StylePresets, so "Hatao" keeps the data but hides nothing). */
    private fun renamePreset(n: String) {
        val p = StylePresets.get(Prefs.stylePresets, n) ?: return
        val f = UiKit.field(this, "Naya naam", n)
        val wrap = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(Ui.dp(context, 20), Ui.dp(context, 8), Ui.dp(context, 20), 0); addView(f) }
        android.app.AlertDialog.Builder(this).setTitle("Naam badlo").setView(wrap)
            .setPositiveButton("Save") { _, _ ->
                val nn = f.text.toString().trim(); if (nn.isEmpty() || nn == n) return@setPositiveButton
                Prefs.stylePresets = StylePresets.put(Prefs.stylePresets, nn, p.copy(name = nn))
                try { val o = org.json.JSONObject(Prefs.stylePresets); o.keys().asSequence().toList().filter { StylePresets.key(it) == StylePresets.key(n) || StylePresets.key(o.optJSONObject(it)?.optString("name") ?: "") == StylePresets.key(n) }.forEach { o.remove(it) }; Prefs.stylePresets = o.toString() } catch (_: Exception) { }
                File(filesDir, "style_thumbs/${StylePresets.key(n)}.jpg").takeIf { it.exists() }?.renameTo(File(filesDir, "style_thumbs/${StylePresets.key(nn)}.jpg"))
                if (opt().styleName?.let { StylePresets.key(it) } == StylePresets.key(n)) setOpt(opt().copy(styleName = nn))
                showOptions()
            }.setNegativeButton("Cancel", null).show()
    }

    private fun showStep3() {
        step = 3
        val j = job ?: return showStep1()
        frame("Video Edit", 3)
        val o = opt()
        body.addView(UiKit.title(this, "Sab ready hai"))
        // summary card: "64s → 45s" + kept/cut bar + chips + Cuts dekho/badlo
        val card = UiKit.box(this)
        val inp = EditRunner.lastCut?.takeIf { it.source == j.source }
        if (inp != null) {
            val cp = inp.plan(o); val st = cp.stats
            card.addView(UiKit.text(this, "${UiCopy.secs(st.sourceMs)} → ${UiCopy.secs(st.keptMs)}", 30f, UiKit.TEXT, black = true))
            card.addView(UiKit.helper(this, "Style: " + UiCopy.styleLabel(if (o.scenes == null) null else (o.styleName ?: FocusedTrader.NAME))))
            card.addView(CutTimelineView(this).apply { totalMs = inp.totalMs; segs = cp.segs }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 22)).apply { topMargin = Ui.dp(this@AutoEditActivity, 10); bottomMargin = Ui.dp(this@AutoEditActivity, 10) })
            val chips = ArrayList<View>()
            card.addView(UiKit.text(this, "✂️ " + JumpCut.stats(cp.keep, st.sourceMs).line(), 16f, UiKit.TEXT, bold = true).apply { tag = "jumpStats" })
            if (st.retakes > 0) chips.add(UiKit.chip(this, "✓ ${st.retakes} retake hataya", UiKit.ChipKind.OK))
            if (st.lookAways > 0) chips.add(UiKit.chip(this, "✓ ${st.lookAways} baar side mein dekhna kata", UiKit.ChipKind.OK))
            if (o.captions) chips.add(UiKit.chip(this, if (Prefs.apiKey.isBlank()) "Captions: key nahi (approx)" else "✓ Captions", if (Prefs.apiKey.isBlank()) UiKit.ChipKind.WARN else UiKit.ChipKind.OK))
            chips.add(UiKit.chip(this, if (BrollPolicy.stockAllowed(o)) "Stock clips: ON (sirf matching)" else "✓ B-roll: tere zoom + cards", if (BrollPolicy.stockAllowed(o)) UiKit.ChipKind.WARN else UiKit.ChipKind.OK))
            card.addView(UiKit.chips(this, chips))
            if (o.captions && cp.words.isNotEmpty()) card.addView(UiKit.ghost(this, "✏️  Captions check karo (tap karke word theek karo)") { reviewCaptions(cp.words) })
            if (st.words > 0 && !st.transcriptOk) card.addView(UiKit.helper(this, UiCopy.NOTE_TRANSCRIPT).apply { setPadding(0, Ui.dp(context, 8), 0, 0) })
            else if (st.transcriptFix.isNotEmpty()) card.addView(UiKit.helper(this, UiCopy.NOTE_TRANSCRIPT_FIXED).apply { setPadding(0, Ui.dp(context, 8), 0, 0) })
        } else {
            card.addView(UiKit.text(this, "🎧 Video sun rahi hoon…", 20f, UiKit.TEXT, black = true))
            card.addView(UiKit.helper(this, "Kitni chhoti banegi aur kya katega, ye 10-30 sec mein yahan dikhega."))
            planLine = UiKit.helper(this, "💡 Abhi bhi \"🎬 Video banao\" daba sakte ho — wahi kaam aage video banayega, phir app band karo to bhi chalega.").also { card.addView(it) }
            if (!planning && !busy) {
                planning = true
                val ok = EditRunner.planOnly(this, j) { edl, _ -> planning = false; if (edl != null) job = j; if (where == "step" && step == 3) showOptions() }
                if (!ok) planning = false
            }
        }
        card.addView(UiKit.secondary(this, "✂️  Cuts dekho / badlo") { keepHook(); if (inp != null) { where = "cuts"; showCuts(j) } else previewCuts(j) })
        card.addView(UiKit.helper(this, "Koi zaroori baat kat gayi ho toh wapas la sakte ho"))
        body.addView(card)
        body.addView(UiKit.toggleRow(this, "💬", "Captions", "Bole hue words screen pe", o.captions) { keepHook(); setOpt(opt().copy(captions = it)) })
        body.addView(UiKit.toggleRow(this, "🎵", "Music", "Peeche halka gaana", o.music != null) { keepHook(); setOpt(opt().copy(music = if (it) (Prefs.editMusic.ifBlank { MUSIC.first().first }) else null)) })
        val hookWrap = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val hf = UiKit.field(this, "Khali chhodo = Friday likhega", o.hookText ?: "")
        hookField = hf
        hf.visibility = if (o.hook) View.VISIBLE else View.GONE
        hookWrap.addView(UiKit.toggleRow(this, "⚡", "Shuru ka title", "Pehle 2 sec bada text. Khali = Friday likhega", o.hook) { on -> keepHook(); setOpt(opt().copy(hook = on)); hf.visibility = if (on) View.VISIBLE else View.GONE })
        hookWrap.addView(hf)
        body.addView(hookWrap)
        body.addView(UiKit.bigCard(this, "🎛", "Timeline editor", "Timeline pe har clip, text, sticker, music, transition khud badlo — CapCut jaisa", hero = true) {
            keepHook(); startActivity(Intent(this, V165EditorActivity::class.java)) })
        body.addView(UiKit.valueRow(this, "⚙️", "Advanced (zyada options)", "Captions ka style, speed, colour, report", "") { keepHook(); showAdvanced() })
        foot.addView(UiKit.primary(this, "🎬  Video banao") {
            keepHook()
            val oo = opt()
            Prefs.editGrade = oo.grade; Prefs.editMusic = oo.music ?: ""; Prefs.proDefaults = ProOptionsJson.toJson(oo.copy(forceKeep = emptyList(), forceCut = emptyList(), deepCut = false, studio = null)).toString()
            val jj = job ?: run { pendingPro = oo; say("Pehle video chuno, $name."); pickVideo(); return@primary }
            jj.pro = oo; jj.save(this)
            run(jj, analyze = jj.speech.isEmpty())
        })
    }

    private fun choose(title: String, labels: List<String>, cur: Int, pick: (Int) -> Unit) {
        android.app.AlertDialog.Builder(this).setTitle(title).setSingleChoiceItems(labels.toTypedArray(), cur) { d, i -> d.dismiss(); pick(i); showAdvanced() }
            .setNegativeButton("Rehne do", null).show()
    }

    private fun showAdvanced() {
        where = "adv"
        frame("Advanced", 0)
        val o = opt()
        body.addView(UiKit.section(this, "Cuts"))
        body.addView(UiKit.toggleRow(this, "✂️", "Pauses + retakes kaato", "Normally ON rakho", o.cutPauses) { setOpt(opt().copy(cutPauses = it, removeFillers = it)) })
        val cs = CutStrength.of(o.cutStrength)
        body.addView(UiKit.valueRow(this, "🔪", "Cut strength", cs.helper, cs.label) {
            choose("Cut strength", CutStrength.values().map { it.label + " — " + it.helper }, CutStrength.of(opt().cutStrength).ordinal) { i -> setOpt(opt().copy(cutStrength = CutStrength.values()[i].id)) } }.apply { tag = "cutStrength" })
        body.addView(UiKit.section(this, "Problem ho toh"))
        body.addView(UiKit.valueRow(this, "📋", "Report copy karo", "Pichhli video ki details, Tab ko bhejo", "") {
            val rep = EditRunner.lastExportReport(this)
            if (rep.isBlank()) Toast.makeText(this, "Abhi koi report nahi hai", Toast.LENGTH_SHORT).show()
            else { copy(rep); Toast.makeText(this, "Copy ho gaya, ab WhatsApp pe paste karo", Toast.LENGTH_SHORT).show() }
        })
        val testJob = job?.takeIf { File(it.source).exists() }
        val test = UiKit.valueRow(this, "🧪", "Phone test chalao", if (testJob == null) "Pehle video chuno" else "Check karta hai phone pe kya chalega (video save nahi hogi)", "") {
            val tj = testJob ?: return@valueRow
            if (EditRunner.diagnose(this, tj)) { busy = true; keepScreenOn(true); showProgress("Export test shuru…") }
        }
        if (testJob == null) UiKit.setEnabledLook(test, false)
        body.addView(test)
        body.addView(UiKit.section(this, "Look"))
        val caps = CapStyle.values().toList()
        body.addView(UiKit.valueRow(this, "💬", "Captions ka style", null, o.capStyle.label.substringBefore(" (")) {
            choose("Captions ka style", caps.map { it.label }, caps.indexOf(opt().capStyle)) { i -> setOpt(opt().copy(capStyle = caps[i])) } })
        body.addView(UiKit.valueRow(this, "⏩", "Speed", null, "%.2fx".format(java.util.Locale.US, o.speed).replace(".00", ".0")) {
            choose("Speed", SPEEDS.map { "%.2fx".format(java.util.Locale.US, it).replace(".00", ".0") + if (it == 1.0f) " (normal)" else "" }, SPEEDS.indexOfFirst { kotlin.math.abs(it - opt().speed) < 0.01f }) { i -> setOpt(opt().copy(speed = SPEEDS[i])) } })
        val gIds = Grades.ALL.keys.toList()
        body.addView(UiKit.valueRow(this, "🎨", "Colour", null, Grades.ALL[o.grade] ?: o.grade) {
            choose("Colour", gIds.map { Grades.ALL[it] ?: it }, gIds.indexOf(opt().grade)) { i -> setOpt(opt().copy(grade = gIds[i])) } })
        body.addView(UiKit.valueRow(this, "🔊", "Sound effects", null, UiCopy.sfxLabel(o.sfxDensity, o.sfx)) {
            val cur = if (opt().sfx) opt().sfxDensity else 0f
            choose("Sound effects", SFX.map { UiCopy.sfxLabel(it.first, it.first > 0f) }, SFX.indexOfFirst { kotlin.math.abs(it.first - cur) < 0.05f }) { i ->
                val nx = SFX[i].first; setOpt(opt().copy(sfx = nx > 0f, sfxDensity = if (nx > 0f) nx else opt().sfxDensity)) } })
        val musicLabels = MUSIC.map { it.second } + listOf("Koi music nahi", "📂 Phone se gaana")
        body.addView(UiKit.valueRow(this, "🎵", "Music", null, MUSIC.firstOrNull { it.first == o.music }?.second ?: if (o.music == null) "Nahi" else "Phone se") {
            val m = opt().music
            choose("Music", musicLabels, MUSIC.indexOfFirst { it.first == m }.let { if (it >= 0) it else if (m == null) MUSIC.size else MUSIC.size + 1 }) { i ->
                when { i < MUSIC.size -> setOpt(opt().copy(music = MUSIC[i].first)); i == MUSIC.size -> setOpt(opt().copy(music = null)); else -> pickMusic() } } })
        body.addView(UiKit.valueRow(this, "🔀", "Cut ka effect", null, UiCopy.transLabel(o.transition)) {
            choose("Cut ka effect", TRANS.map { UiCopy.transLabel(it.first) }, TRANS.indexOfFirst { it.first == opt().transition }) { i -> setOpt(opt().copy(transition = TRANS[i].first)) } })
        body.addView(UiKit.section(this, "Aur"))
        body.addView(UiKit.toggleRow(this, "🎞️", "Internet stock clips", "Default OFF — random ho sakte hain. Zoom + cards hamesha", BrollPolicy.stockAllowed(o)) { setOpt(opt().copy(broll = it, stockOptIn = it)) })
        body.addView(UiKit.ghost(this, "📱  Meri clips / screen recording (${o.myClips.size}) — " + (if (CartoonShort.isOn(o)) "topic shots" else "phone frame mein")) { pickClips() })
        if (CartoonShort.isOn(o)) body.addView(UiKit.ghost(this, "🧑‍🎨  Presenter photo badlo (cartoon)" + (if (o.presenter == null) " — abhi: tumhara logo" else "")) { pickPresenter() })
        body.addView(UiKit.toggleRow(this, "📺", "1080x1920 export", "Upscale. OFF = teri video ki apni quality (kabhi kam nahi)", o.upscale1080) { setOpt(opt().copy(upscale1080 = it)) })
        body.addView(UiKit.toggleRow(this, "🖼️", "End mein thumbnail", "Aakhri 0.5 sec", o.thumbnail) { setOpt(opt().copy(thumbnail = it)) })
        body.addView(UiKit.ghost(this, "🖼️  Apni photo lagao (thumbnail)") { pickThumb() })
        body.addView(UiKit.toggleRow(this, "📊", "Neeche progress bar", null, o.progressBar) { setOpt(opt().copy(progressBar = it)) })
        foot.addView(UiKit.primary(this, "✓  Theek hai") { step = 3; showOptions() })
    }

    private fun showProgress(msg: String, export: Boolean = true) {
        exportMode = export
        where = "progress"
        frame(if (export) "Video ban rahi hai" else "Ek second…", 0) { finish() }
        val r = UiKit.RingView(this)
        ring = r
        body.addView(r, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 230)).apply { topMargin = Ui.dp(this@AutoEditActivity, 18) })
        bigLine = UiKit.text(this, if (export) UiCopy.progressLine(0f) else msg, 20f, UiKit.TEXT, black = true).apply { gravity = Gravity.CENTER }
        body.addView(bigLine, UiKit.lp(this, 14))
        statusLine = UiKit.helper(this, if (export) UiCopy.friendlyStatus(0f, msg) else "").apply { gravity = Gravity.CENTER }
        body.addView(statusLine)
        if (export && !msg.startsWith("Export test")) {
            val list = UiKit.box(this)
            stageRows = UiCopy.STAGES.map { s -> UiKit.text(this, "○  $s", 16f, UiKit.DIM).also { list.addView(it, UiKit.lp(this, 4)) } }
            body.addView(list)
        }
        val info = UiKit.box(this)
        info.addView(UiKit.text(this, "📱 Phone lock kar sakte ho ya doosra app khol sakte ho. Kaam chalta rahega, ho jaane pe notification aayega.", 14f, UiKit.DIM))
        body.addView(info)
        if (EditRunner.exporting || export) foot.addView(UiKit.secondary(this, "✋  Rok do") {
            android.app.AlertDialog.Builder(this).setTitle("Video banana rok du?").setMessage("Abhi tak ka kaam chala jayega.")
                .setPositiveButton("Haan, roko") { _, _ -> EditRunner.cancel(this); busy = false; keepScreenOn(false); say(Masti.maybe("Rok diya.", Masti.Ev.CANCEL)); step = 3; showOptions() }
                .setNegativeButton("Nahi, chalne do", null).show()
        })
    }

    private fun setProgress(p: Float, msg: String) {
        progressBar?.progress = (p * 1000).toInt(); progressText?.text = msg
        android.util.Log.d("JarvisEdit", msg)
        ring?.progress = p
        if (exportMode) {
            bigLine?.text = UiCopy.progressLine(p)
            statusLine?.text = UiCopy.friendlyStatus(p, msg)
            val st = UiCopy.stage(p)
            for ((i, t) in stageRows.withIndex()) {
                t.text = (if (i < st) "✅  " else if (i == st) "⏳  " else "○  ") + UiCopy.STAGES[i]
                t.setTextColor(if (i <= st) UiKit.TEXT else UiKit.DIM)
            }
        } else statusLine?.text = if (UiCopy.JARGON.containsMatchIn(msg)) "" else msg
    }

    private fun sendReport(report: String) {
        copy(report)
        val i = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, report)
        try { startActivity(Intent(i).setPackage("com.whatsapp")) } catch (_: Exception) { try { startActivity(Intent.createChooser(i, "Report bhejo")) } catch (_: Exception) { } }
    }

    private fun showError(msg: String) {
        where = "error"
        val j = job
        val hasFallback = j?.outputFile?.let { File(it) }?.let { it.exists() && it.length() > 0 && it.lastModified() >= runStartedAt - 1000 } == true
        val (title, reason) = UiCopy.friendlyError(msg, hasFallback)
        frame("Video Edit", 0)
        body.addView(UiKit.text(this, "😕", 60f).apply { gravity = Gravity.CENTER; setPadding(0, Ui.dp(context, 20), 0, 0) })
        body.addView(UiKit.text(this, title, 24f, UiKit.TEXT, black = true).apply { gravity = Gravity.CENTER })
        body.addView(UiKit.text(this, reason, 17f, UiKit.DIM).apply { gravity = Gravity.CENTER; setPadding(0, Ui.dp(context, 6), 0, 0) })
        if (hasFallback) body.addView(UiKit.box(this, ok = true).apply { addView(UiKit.text(this@AutoEditActivity, "✅ Ek simple version gallery mein save ho gaya hai.", 15f, UiKit.OK, bold = true)) })
        val report = EditRunner.lastExportReport(this).ifBlank { msg }
        body.addView(UiKit.helper(this, "Report WhatsApp pe bhejo, problem turant pakdi jayegi. Video ya password nahi jaata.").apply { gravity = Gravity.CENTER; setPadding(0, Ui.dp(context, 16), 0, 0) })
        body.addView(UiKit.secondary(this, "🔁  Dobara try karo") { val jj = job ?: return@secondary showOptions(); run(jj, analyze = false) })
        if (hasFallback) body.addView(UiKit.ghost(this, "▶  Simple version dekho") { showResult() })
        foot.addView(UiKit.primary(this, "📤  Report bhejo") { sendReport(report) })
    }

    /** v1.27: every caption line, tap one to fix a word before export (stored in ProOptions.capFix). */
    private var reviewWords: List<Word> = emptyList()
    internal fun reviewCaptions(words: List<Word>) {
        reviewWords = words
        val lines = CaptionFit.lines(CaptionFix.apply(words, opt().capFix))
        if (lines.isEmpty()) return
        android.app.AlertDialog.Builder(this).setTitle("Caption pe tap karo, galat word theek karo")
            .setItems(lines.map { "${JumpCut.sec(it.s)}s   ${it.text}" }.toTypedArray()) { _, i -> editCaption(lines[i]) }
            .setPositiveButton("Ho gaya", null).show()
    }

    private fun editCaption(l: CaptionFit.Line) {
        val et = android.widget.EditText(this).apply { setText(l.text); setSelectAllOnFocus(true) }
        android.app.AlertDialog.Builder(this).setTitle("Sahi likho").setView(et)
            .setPositiveButton("Save") { _, _ ->
                setOpt(opt().copy(capFix = CaptionFix.edit(opt().capFix, l.words, et.text.toString())))
                reviewCaptions(reviewWords)
            }
            .setNegativeButton("Cancel", null).show()
    }

    private fun showResult() {
        val j = job ?: return showOptions()
        where = "result"
        frame("Video taiyaar! 🎉", 0) { finish() }
        EditRunner.lastCut?.takeIf { it.source == j.source }?.let { inp ->
            body.addView(UiKit.text(this, "✂️ " + JumpCut.stats(inp.plan(opt()).keep, inp.totalMs).line(), 16f, UiKit.TEXT, bold = true).apply { tag = "jumpStatsResult" })
        }
        val f = j.outputFile?.let { File(it) }
        if (f != null && f.exists()) {
            val frameV = FrameLayout(this).apply { background = UiKit.bg(context, 0xFF000000.toInt(), 18) }
            val vv = VideoView(this)
            frameV.addView(vv, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT, Gravity.CENTER))
            body.addView(frameV, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (resources.displayMetrics.heightPixels * 0.42f).toInt()).apply { topMargin = Ui.dp(this@AutoEditActivity, 6) })
            vv.setVideoURI(Uri.fromFile(f))
            vv.setOnPreparedListener { it.isLooping = true; vv.start() }
            vv.setOnClickListener { if (vv.isPlaying) vv.pause() else vv.start() }
            val src = File(j.source)
            if (src.exists()) {
                val seg = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; background = UiKit.bg(context, UiKit.SURFACE, 16); setPadding(Ui.dp(context, 4), Ui.dp(context, 4), Ui.dp(context, 4), Ui.dp(context, 4)) }
                lateinit var a: TextView; lateinit var b: TextView
                fun mark(newOn: Boolean) {
                    a.background = if (newOn) UiKit.bg(this, UiKit.PRIMARY, 12) else null; b.background = if (!newOn) UiKit.bg(this, UiKit.PRIMARY, 12) else null
                    a.setTextColor(if (newOn) UiKit.TEXT else UiKit.DIM); b.setTextColor(if (!newOn) UiKit.TEXT else UiKit.DIM)
                }
                a = UiKit.text(this, "Naya (edit)", 15f, UiKit.TEXT, bold = true).apply { gravity = Gravity.CENTER; setOnClickListener { vv.setVideoURI(Uri.fromFile(f)); mark(true) } }
                b = UiKit.text(this, "Purana (raw)", 15f, UiKit.DIM, bold = true).apply { gravity = Gravity.CENTER; setOnClickListener { vv.setVideoURI(Uri.fromFile(src)); mark(false) } }
                seg.addView(a, LinearLayout.LayoutParams(0, Ui.dp(this, 44), 1f)); seg.addView(b, LinearLayout.LayoutParams(0, Ui.dp(this, 44), 1f))
                mark(true)
                body.addView(seg, UiKit.lp(this, 8))
            }
        }
        // v1.65: this exact edit opens in the TIMELINE editor — every clip, caption, 3D title, code window, strip, emoji, zoom is an item
        body.addView(UiKit.primary(this, "🎛️  Timeline mein kholo") {
            startActivity(Intent(this, V165EditorActivity::class.java).putExtra(V165EditorActivity.EXTRA_FROM_SMART, j.pro.smartPro && j.pro.timeline == null)) }
            .apply { contentDescription = "Timeline mein kholo"; tag = "v165Timeline" }, UiKit.lp(this, 10))
        body.addView(UiKit.helper(this, "Har clip, caption, 3D text, code, strip, emoji alag item — kheencho, kaato, hatao, text badlo, phir Export"))
        if (j.summary.isNotBlank()) {
            val parts = j.summary.split("·").map { it.trim() }.filter { it.isNotEmpty() }
            body.addView(UiKit.text(this, parts.first(), 28f, UiKit.TEXT, black = true).apply { setPadding(0, Ui.dp(context, 12), 0, 0) })
            for (p in parts.drop(1).take(6)) body.addView(UiKit.text(this, "✓ $p", 15f, UiKit.OK))
        }
        // v1.14: the REAL saved location (verified read-back), or the honest failure + recovery path
        val sv = EditRunner.lastSave
        body.addView(UiKit.helper(this, when {
            sv == null -> if (j.output != null) "Gallery mein save ho gayi" else "Video app mein hai — Meri Videos se Gallery mein save karo"
            sv.ok -> "✓ Saved: ${sv.target?.label} (check kiya)"
            else -> "⚠ Gallery mein save nahi hui (${sv.error.take(80)}). Video app mein safe hai — Meri Videos › 💾 Gallery mein save"
        }))
        body.addView(UiKit.secondary(this, "🎬  Meri Videos mein dekho") { startActivity(Intent(this, PowerActivity::class.java).putExtra(PowerActivity.EXTRA_SCREEN, PowerActivity.S_VIDEOS)) })
        val miss = UiCopy.missingChips(j.exportNote)
        if (miss.isNotEmpty()) body.addView(UiKit.chips(this, miss.map { UiKit.chip(this, it, UiKit.ChipKind.WARN) }).apply { setPadding(0, Ui.dp(context, 8), 0, 0) })
        body.addView(UiKit.section(this, "Share karo"))
        val share = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        for ((i, s) in listOf(Triple("💬", "WhatsApp", "whatsapp"), Triple("▶️", "YouTube", "youtube"), Triple("📸", "Insta", "instagram"), Triple("📤", "Aur", null)).withIndex()) {
            val t = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER; minimumHeight = Ui.dp(context, 76)
                background = if (i == 0) UiKit.bg(context, UiKit.ACCENT, 16) else UiKit.bg(context, UiKit.SURFACE, 16, UiKit.STROKE, 1f)
                isClickable = true; contentDescription = s.second; setOnClickListener { share(s.third) }
            }
            t.addView(UiKit.text(this, s.first, 22f).apply { gravity = Gravity.CENTER })
            t.addView(UiKit.text(this, s.second, 13f, if (i == 0) UiKit.ON_ACCENT else UiKit.TEXT, bold = true).apply { gravity = Gravity.CENTER })
            share.addView(t, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { if (i < 3) marginEnd = Ui.dp(this@AutoEditActivity, 8) })
        }
        body.addView(share)
        // v1.60 📅 Autopilot: this export straight into the YouTube/Insta schedule (title + hashtags prefilled)
        body.addView(UiKit.secondary(this, "📅 Schedule karo (YouTube / Insta)") {
            val pl = j.plan
            val i = Intent(this, PostSchedulerActivity::class.java)
            j.outputFile?.let { i.putExtra(PostSchedulerActivity.EXTRA_FILE, it) } ?: j.output?.let { i.putExtra(PostSchedulerActivity.EXTRA_URI, it) }
            if (pl != null && pl.title.isNotBlank()) i.putExtra("t", pl.title).putExtra("c", (pl.description + "\n\n" + pl.hashtags.joinToString(" ")).trim())
            startActivity(i)
        }.apply { contentDescription = "Schedule karo"; layoutParams = UiKit.lp(this@AutoEditActivity, 10) })
        V148AutoEdit.resultViews(this, body, V148AutoEdit.Out(j.output, j.outputFile, 0))            // v1.48: InShot mein kholo + clean copy
        val p = j.plan
        if (p != null && p.title.isNotBlank()) {
            val meta = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            meta.addView(meta("Title", p.title)); meta.addView(meta("Description", p.description)); meta.addView(meta("Hashtags", p.hashtags.joinToString(" ")))
            meta.addView(UiKit.secondary(this, "📋  Sab copy karo") { copy(p.title + "\n\n" + p.description + "\n\n" + p.hashtags.joinToString(" ")) })
            body.addView(UiKit.expander(this, "📝 Title + hashtags copy karo", meta))
        }
        // v1.15: pass WHICH export to open (its project + the mp4), so Studio never opens empty
        body.addView(UiKit.secondary(this, "✏️  Kuch badlo") { step = 3; showOptions() })
        body.addView(UiKit.secondary(this, "🎬  Nayi video") { job = null; step = 1; showOptions(); pickVideo() })
        body.addView(UiKit.helper(this, "Ya bolo: “captions hatao”, “music badlo”").apply { setPadding(0, Ui.dp(context, 8), 0, 0) })
        if (j.aiNote.isNotBlank()) body.addView(UiKit.helper(this, "ℹ️ " + j.aiNote))
        if (j.exportNote.isNotBlank()) body.addView(UiKit.ghost(this, "Kuch missing? Report bhejo") { sendReport(EditRunner.lastExportReport(this).ifBlank { j.exportNote }) })
    }

    private fun meta(label: String, value: String): View {
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, Ui.dp(context, 6), 0, Ui.dp(context, 6)) }
        row.addView(UiKit.text(this, "$label: $value", 14f), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        row.addView(small("Copy") { copy(value) })
        return row
    }

    private fun small(t: String, onClick: (View) -> Unit) = Button(this).apply {
        text = t; isAllCaps = false; textSize = 14f; setTextColor(UiKit.TEXT); background = UiKit.bg(context, UiKit.SURFACE2, 14, UiKit.STROKE2, 1f); stateListAnimator = null
        minHeight = Ui.dp(context, 48); minimumHeight = Ui.dp(context, 48); minWidth = Ui.dp(context, 48)
        setOnClickListener(onClick)
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginEnd = Ui.dp(context, 6) }
    }

    private fun copy(s: String) {
        (getSystemService(CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("Friday", s))
        Toast.makeText(this, "Copy ho gaya", Toast.LENGTH_SHORT).show()
    }

    private fun share(app: String?) {
        val j = job ?: return
        val uri = j.output?.let { Uri.parse(it) } ?: return
        val i = Intent(Intent.ACTION_SEND).setType("video/mp4").putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        j.plan?.let { p -> if (p.title.isNotBlank()) { i.putExtra(Intent.EXTRA_TITLE, p.title); i.putExtra(Intent.EXTRA_TEXT, p.title + "\n" + p.hashtags.joinToString(" ")) } }
        val pkg = when (app) { "whatsapp" -> "com.whatsapp"; "youtube" -> "com.google.android.youtube"; "instagram" -> "com.instagram.android"; else -> null }
        try {
            if (pkg != null) { i.setPackage(pkg); startActivity(i) } else startActivity(Intent.createChooser(i, "Share video"))
            say(when (app) { "whatsapp" -> "WhatsApp khol diya, contact chuno."; "youtube" -> "YouTube khul raha hai. Title copy kar liya hai na? Cover mein last frame chunna."; "instagram" -> "Instagram khul raha hai."; else -> "Share sheet khol di." })
        } catch (e: Exception) {
            startActivity(Intent.createChooser(i.setPackage(null), "Share video")); say("Wo app nahi mila, share sheet khol di.")
        }
    }

    // ------------------------------------------------------------------ pickers
    private fun pickVideo() {
        val i = if (Build.VERSION.SDK_INT >= 33) Intent(MediaStore.ACTION_PICK_IMAGES).setType("video/*")
                else Intent(Intent.ACTION_GET_CONTENT).setType("video/*").addCategory(Intent.CATEGORY_OPENABLE)
        try { startActivityForResult(i, REQ_VIDEO) } catch (_: Exception) { startActivityForResult(Intent(Intent.ACTION_GET_CONTENT).setType("video/*"), REQ_VIDEO) }
    }

    private fun pickThumb() {
        val i = if (Build.VERSION.SDK_INT >= 33) Intent(MediaStore.ACTION_PICK_IMAGES).setType("image/*") else Intent(Intent.ACTION_GET_CONTENT).setType("image/*")
        startActivityForResult(i, REQ_THUMB)
    }

    /** v1.32: his own B-roll (screen recordings / clips), shown in a phone frame in the Creator Reel. */
    private fun pickClips() {
        val i = Intent(Intent.ACTION_GET_CONTENT).setType("video/*").addCategory(Intent.CATEGORY_OPENABLE).putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
        try { startActivityForResult(i, REQ_CLIPS) } catch (_: Exception) { say("Gallery nahi khul paayi.") }
    }

    private fun addClips(uris: List<Uri>) {
        if (uris.isEmpty()) return
        say("${uris.size} clip copy kar rahi hoon…")
        io.execute {
            val paths = uris.take(6).mapIndexedNotNull { k, u -> copyIn(u, "myclip_${System.currentTimeMillis() % 100000}_$k.mp4")?.absolutePath }
            runOnUiThread {
                if (paths.isEmpty()) { say("Clips khul nahi payi."); return@runOnUiThread }
                val o = opt()
                val base = if (CreatorReel.isOn(o) || CartoonShort.isOn(o)) o else CreatorReel.options(o)
                setOpt(base.copy(myClips = (o.myClips + paths).takeLast(6)))
                val j = job
                if (j?.outputFile != null) { say("${paths.size} clip phone frame mein laga rahi hoon."); run(j, analyze = false) }
                else { say("${paths.size} clip set ho gayi, edit mein phone frame mein aayengi."); showOptions() }
            }
        }
    }

    private fun pickMusic() { startActivityForResult(Intent(Intent.ACTION_GET_CONTENT).setType("audio/*").addCategory(Intent.CATEGORY_OPENABLE), REQ_MUSIC) }

    /** v1.24-v1.32 picker result, and v1.33 the Video Editor hub's pre-picked video: copy in, new job, options. */
    private fun useSource(uri: Uri) {
        setProgressScreenFor("Video copy ho raha hai…")
        io.execute {
            val f = copyIn(uri, "source.mp4")
            runOnUiThread {
                if (f == null) { say(Masti.maybe("Ye video khul nahi paya, $name.", Masti.Ev.ERROR)); step = 1; showOptions(); return@runOnUiThread }
                // v1.64.1: smartPlan = null — the last video's director plan (its B-roll / masks) must never ride onto a new video
                job = AutoEditJob(f.absolutePath, pro = (pendingPro ?: job?.pro?.copy(hookText = null, thumbUri = null, trimStartMs = 0, trimEndMs = 0, forceKeep = emptyList(), forceCut = emptyList(), deepCut = false, studio = null, myClips = emptyList(), smartPlan = null) ?: defaultPro()))
                pendingPro = null
                job!!.save(this)
                step = if (pendingRef) 2 else 1
                showOptions()
                if (pendingRef) { pendingRef = false; say("Ab reference video chuno, jiski style copy karni hai."); pickRef() }
                else say(Masti.maybe("Video mil gayi. Aage dabao aur style chuno.", Masti.Ev.EDIT_PICKED))
            }
        }
    }

    @Deprecated("framework callback")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQ_CLIPS) {
            if (resultCode != RESULT_OK || data == null) return
            val list = ArrayList<Uri>()
            data.clipData?.let { cd -> for (i in 0 until cd.itemCount) list.add(cd.getItemAt(i).uri) }
            if (list.isEmpty()) data.data?.let { list.add(it) }
            addClips(list); return
        }
        val uri = data?.data ?: return
        when (requestCode) {
            REQ_VIDEO -> useSource(uri)
            REQ_THUMB -> {
                val f = copyIn(uri, "thumb_pick.jpg") ?: return
                val j = job ?: return
                j.pro = j.pro.copy(thumbnail = true, thumbUri = f.absolutePath); j.thumbFile = null; j.save(this)
                say("Thumbnail lag gaya, video dobara bana rahi hoon."); run(j, analyze = false)
            }
            REQ_MUSIC -> {
                val f = copyIn(uri, "music_pick." + (contentResolver.getType(uri)?.substringAfter('/')?.take(4) ?: "m4a")) ?: return
                val j = job ?: return
                j.pro = j.pro.copy(music = Uri.fromFile(f).toString()); j.save(this)
                if (j.outputFile != null) { say("Aapka music laga rahi hoon."); run(j, analyze = false) } else { say("Music set ho gaya."); if (where == "adv") showAdvanced() else showOptions() }
            }
            REQ_REF -> learnRef(uri)
            REQ_PRESENTER -> {
                val f = copyIn(uri, "presenter_${System.currentTimeMillis() % 100000}.jpg") ?: return
                val o = opt()
                setOpt((if (CartoonShort.isOn(o)) o else CartoonShort.options(o)).copy(presenter = f.absolutePath))
                job?.thumbFile = null
                val j = job
                if (j?.outputFile != null) { say("Naya presenter laga rahi hoon."); run(j, analyze = false) } else { say("Presenter set ho gaya."); showOptions() }
            }
        }
    }

    private fun setProgressScreenFor(msg: String) { showProgress(msg, export = false) }

    /** v1.55: one copy-in for every pick (app context, so it is not tied to this screen). */
    private fun copyIn(uri: Uri, name: String): File? = EditImport.copyIn(this, uri, name)

    // ------------------------------------------------------------------ v1.8 cut timeline
    private fun previewCuts(j: AutoEditJob) {
        val ok = EditRunner.planOnly(this, j) { edl, err ->
            busy = false; keepScreenOn(false)
            if (edl == null) { say(Masti.maybe("Cuts nahi bana payi: $err.", Masti.Ev.ERROR)); step = 3; showOptions() } else { job = j; where = "cuts"; showCuts(j) }
        }
        if (!ok) { say("Ek edit already chal raha hai, $name."); return }
        busy = true; keepScreenOn(true); showProgress("Video sun rahi hoon… cuts bana rahi hoon (video abhi nahi banegi)", export = false)
    }

    private fun fmt(ms: Long) = "%d:%04.1f".format(java.util.Locale.US, ms / 60000, (ms % 60000) / 1000.0)

    private fun showCuts(j: AutoEditJob) {
        val inp = EditRunner.lastCut?.takeIf { it.source == j.source } ?: return showOptions()
        where = "cuts"
        val cp = inp.plan(j.pro)
        val st = cp.stats
        frame("Cuts dekho / badlo", 0) { step = 3; showOptions() }
        body.addView(UiKit.text(this, "${UiCopy.secs(st.sourceMs)} → ${UiCopy.secs(st.keptMs)}", 28f, UiKit.TEXT, black = true))
        body.addView(UiKit.helper(this, "Har tukda tap karke badlo: hara = rakha, grey = chup kata, orange = dobara bola, peela = side mein dekh rahe, laal = tumne hataya."))
        if (st.words > 0 && !st.transcriptOk) body.addView(UiKit.helper(this, UiCopy.NOTE_TRANSCRIPT))
        else if (st.transcriptFix.isNotEmpty()) body.addView(UiKit.helper(this, UiCopy.NOTE_TRANSCRIPT_FIXED))
        if (st.audioPadded) body.addView(UiKit.helper(this, UiCopy.NOTE_DECODE))
        if (st.floorHit) {
            val w = UiKit.box(this, warn = true)
            w.addView(UiKit.text(this, UiCopy.DEEP_CUT, 15f))
            w.addView(UiKit.secondary(this, "Haan, zyada kaato") { j.pro = j.pro.copy(deepCut = true); j.save(this); showCuts(j) })
            body.addView(w)
        } else if (j.pro.deepCut) body.addView(UiKit.secondary(this, "↺ Kam kaato (safe)") { j.pro = j.pro.copy(deepCut = false); j.save(this); showCuts(j) })
        val bar = CutTimelineView(this).apply { totalMs = inp.totalMs; segs = cp.segs }
        bar.onTap = { s -> j.pro = SmartCut.toggle(j.pro, s); j.save(this); showCuts(j) }
        body.addView(bar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 54)).apply { topMargin = Ui.dp(this@AutoEditActivity, 10); bottomMargin = Ui.dp(this@AutoEditActivity, 8) })
        if (j.pro.forceCut.isNotEmpty() || j.pro.forceKeep.isNotEmpty()) body.addView(UiKit.ghost(this, "↺ Friday wale cuts wapas lao") { j.pro = j.pro.copy(forceCut = emptyList(), forceKeep = emptyList()); j.save(this); showCuts(j) })
        fun segRow(s: CutSeg, text: String) {
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; minimumHeight = Ui.dp(context, 56); setPadding(0, Ui.dp(context, 3), 0, Ui.dp(context, 3)) }
            row.addView(View(this).apply { setBackgroundColor(CutTimelineView.color(s)) }, LinearLayout.LayoutParams(Ui.dp(this, 6), Ui.dp(this, 40)).apply { marginEnd = Ui.dp(this@AutoEditActivity, 10) })
            row.addView(UiKit.text(this, text, 14f), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            row.addView(small(if (s.keep) "✂ Hatao" else "↩ Wapas") { j.pro = SmartCut.toggle(j.pro, s); j.save(this); showCuts(j) })
            body.addView(row)
        }
        // v1.10: retakes get their own rows up top, so a repeated line is obvious (and one tap to bring back)
        val retakes = cp.segs.filter { !it.keep && it.kind == CutKind.RETAKE }
        if (retakes.isNotEmpty()) {
            body.addView(UiKit.section(this, "🔁 Dobara bola (${retakes.size}): pehla hataya, aakhri rakha"))
            for (s in retakes) segRow(s, "${fmt(s.s)}–${fmt(s.e)} · ${"%.1f".format(java.util.Locale.US, s.len / 1000.0)}s · same line dobara bola")
        }
        if (st.joins > 0) body.addView(UiKit.helper(this, "🎚 ${st.joins} jod: har jod pe awaaz smooth milti hai aur zoom badalta hai" +
            (if (st.lookAways > 0) " · 👀 ${st.lookAways} jagah side mein dekh rahe the, kaata" else "")))
        body.addView(UiKit.section(this, "Video ke hisse · ${cp.segs.count { it.keep }} rakhe, ${cp.segs.count { !it.keep && it.len >= 80 }} kaate"))
        for (s in cp.segs) {
            if (!s.keep && s.len < 80) continue
            val said = if (s.keep) cp.words.filter { it.s >= s.s - 100 && it.e <= s.e + 100 }.joinToString(" ") { it.text }.let { if (it.length > 60) it.take(57) + "…" else it } else ""
            val what = if (s.keep) "✅ Rakha" + (if (s.user) " (tumne)" else "") else "${s.kind?.icon ?: "✂️"} ${UiCopy.cutReason(s.kind)}"
            segRow(s, "${fmt(s.s)}–${fmt(s.e)} · ${"%.1f".format(java.util.Locale.US, s.len / 1000.0)}s · $what" + (if (said.isNotBlank()) "\n“$said”" else ""))
        }
        foot.addView(UiKit.primary(this, "🎬  Isi cut se video banao") { j.save(this); run(j, analyze = false) })
    }

    // ------------------------------------------------------------------ the pipeline
    private fun run(j: AutoEditJob, analyze: Boolean) {
        if (!EditRunner.start(this, j, analyze)) { say("Ek edit already chal raha hai, $name."); return }
        busy = true; job = j; runStartedAt = System.currentTimeMillis()
        keepScreenOn(true)
        showProgress("Audio sun rahi hoon…")
        say(Masti.maybe("Shuru kar rahi hoon. Screen band ho ya app band karo, edit chalta rahega. Notification mein % dikhega.", Masti.Ev.EDIT_START))
    }

    /** v1.5: screen stays on while the editor is visible and an edit runs; the edit itself survives screen-off anyway. */
    private fun keepScreenOn(on: Boolean) {
        if (on) window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        else window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    private val runListener = object : EditRunner.Listener {
        override fun onStatus(p: Float, msg: String) {
            // v1.55: the step-3 preview plan is NOT the edit — it never takes over the screen (that made him close the app thinking it was editing)
            if (!EditRunner.exporting) { planLine?.text = "⏳ " + (if (UiCopy.JARGON.containsMatchIn(msg)) "Cuts dhoondh rahi hoon…" else msg); return }
            if (ring == null) showProgress(msg, export = true); setProgress(p, msg) }
        override fun onDone(job: AutoEditJob, cutSec: Long) { busy = false; keepScreenOn(false); this@AutoEditActivity.job = job; showResult() }
        override fun onError(msg: String) {
            // v1.11: a plain-Hinglish error screen with one "📤 Report bhejo" (the raw message stays in the report)
            busy = false; keepScreenOn(false); showError(msg)
        }
        override fun onReport(msg: String) {
            busy = false; keepScreenOn(false); step = 3; showOptions()
            val report = EditRunner.lastExportReport(this@AutoEditActivity)
            android.app.AlertDialog.Builder(this@AutoEditActivity)
                .setTitle("🧪 Phone test ka result")
                .setMessage(msg)
                .setPositiveButton("📤 Report bhejo") { _, _ -> sendReport(report.ifBlank { msg }) }
                .setNegativeButton("Theek hai", null).show()
        }
    }

    override fun onStart() {
        super.onStart()
        EditRunner.listener = runListener
        if (EditRunner.exporting) { busy = true; EditRunner.job?.let { job = it }; keepScreenOn(true); if (ring == null) showProgress(EditRunner.status) }
        else if (busy) {   // finished while we were away
            busy = false; keepScreenOn(false)
            job = AutoEditJob.last(this)?.takeIf { File(it.source).exists() } ?: job
            if (job?.outputFile?.let { File(it).exists() } == true) showResult() else showOptions()
        }
    }

    override fun onStop() { if (EditRunner.listener === runListener) EditRunner.listener = null; super.onStop() }

    // ------------------------------------------------------------------ v1.5 reference style
    private fun pickRef() {
        val i = if (Build.VERSION.SDK_INT >= 33) Intent(MediaStore.ACTION_PICK_IMAGES).setType("video/*") else Intent(Intent.ACTION_GET_CONTENT).setType("video/*").addCategory(Intent.CATEGORY_OPENABLE)
        try { startActivityForResult(i, REQ_REF) } catch (_: Exception) { startActivityForResult(Intent(Intent.ACTION_GET_CONTENT).setType("video/*"), REQ_REF) }
    }

    // ------------------------------------------------------------------ v1.9 presets + Reference add karo
    /** v1.64: true only while 🎬 Smart Edit (pro) is being picked; any other style turns it off. */
    private var smartPick = false
    private fun pickSmartPro() {
        smartPick = true
        try { setPro(SmartEntry.options(job?.pro ?: pendingPro ?: defaultPro()), "Style: 🎬 Smart Edit (pro) — Gemini video dekh ke khud edit karega (B-roll, 3D text, code, emoji), 10–25 min") } finally { smartPick = false }
        say("Smart Edit pro laga diya. Gemini poori video dekhega, phir B-roll, 3D text aur code khud lagayega. Thoda time lagega, quality pehle.")
    }

    private fun setPro(o0: ProOptions, msg: String) {
        val o = if (smartPick) o0 else o0.copy(smartPro = false, smartPlan = null)
        val j = job
        if (j == null) pendingPro = o else { j.pro = o; j.styleNote = msg; j.save(this) }
        // v1.32: the faceless Cartoon Short is picked per video (never becomes the default for his face videos)
        if (!CartoonShort.isOn(o)) Prefs.proDefaults = ProOptionsJson.toJson(o.copy(hookText = null, thumbUri = null, trimStartMs = 0, trimEndMs = 0, forceKeep = emptyList(), forceCut = emptyList(), deepCut = false, studio = null, myClips = emptyList(),
            directorPlan = null, videoType = null, videoRoi = null, videoWhy = null, smartPro = false, smartPlan = null)).toString()
    }

    /** v1.52: one simple row — Creator Reel (default, unchanged) / Viral Bright / Viral Dark (his 6 liked creators' look). */
    private fun presetRow(): View? {
        val o = opt()
        val cur = if (CreatorReel.isOn(o)) ViralPreset.of(o) else null
        val row = UiKit.chips(this, ViralPreset.Id.values().map { id ->
            UiKit.chip(this, (if (cur == id) "✓ " else "") + id.emoji + " " + id.label, if (cur == id) UiKit.ChipKind.OK else UiKit.ChipKind.NORMAL).apply {
                isClickable = true
                setOnClickListener { pickPreset(id); showOptions() }
            }
        })
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        col.addView(UiKit.label(this, "Preset"))
        col.addView(row)
        if (cur != null && cur != ViralPreset.Id.CREATOR_REEL) col.addView(UiKit.helper(this, "Keyword captions, har ~3 sec beat, stock clips + cards, end pe Comment + Follow." +
            if (Prefs.pixabayKey.isBlank()) " (Pixabay key nahi → free Wikimedia clips)" else " (Pixabay key lagi ✓)"))
        // v1.53 (his 12:48 PM "Mujhe nahi mila kahi bhi option"): a chip that opens AI Brain right at the Pixabay box
        if (cur != null && cur != ViralPreset.Id.CREATOR_REEL && Prefs.pixabayKey.isBlank())
            col.addView(UiKit.chips(this, listOf(UiKit.chip(this, "🎞️ Stock clips key daalo", UiKit.ChipKind.WARN).apply { contentDescription = "pixabay key chip"; setOnClickListener { KeyHome.open(this@AutoEditActivity, "pixabay") } })))
        // v1.52 🧠 Smart Edit: one toggle + the director's plan as a readable list (tap = next card, long-press = hatao)
        col.addView(UiKit.toggleRow(this, "🧠", "Smart Edit", "Video samajh ke khud card / text / overlay chunega", o.smartEdit) { on -> setOpt(opt().copy(smartEdit = on)); showOptions() })
        if (o.smartEdit) {
            val plan = Director.fromJson(o.directorPlan)
            if (plan == null) col.addView(UiKit.helper(this, "Plan edit shuru hote hi banega (Gemini key ho to Gemini, warna rules). Phir yahan dikhega, tap karke badal sakte ho."))
            else {
                col.addView(UiKit.helper(this, (if (plan.source == "gemini") "Gemini plan" else "Rules plan (${plan.reason})") + " · tap = card badlo · long-press = hatao"))
                for ((i, it) in plan.items.withIndex()) {
                    if (it.card == Director.CardT.NONE && it.style == Director.Style.NORMAL && it.overlay.isEmpty()) continue
                    col.addView(UiKit.text(this, Director.row(it), 14f, UiKit.TEXT).apply {
                        setPadding(0, Ui.dp(context, 6), 0, Ui.dp(context, 6)); isClickable = true
                        setOnClickListener { setOpt(opt().copy(directorPlan = Director.toJson(Director.cycle(plan, i)))); showOptions() }
                        setOnLongClickListener { setOpt(opt().copy(directorPlan = Director.toJson(Director.remove(plan, i)))); showOptions(); true }
                    })
                }
            }
        }
        return col
    }

    private fun pickPreset(id: ViralPreset.Id) {
        if (id == ViralPreset.Id.CREATOR_REEL) { pickReel(); return }
        val base = job?.pro ?: pendingPro ?: defaultPro()
        setPro(ViralPreset.options(base, id).copy(hookText = base.hookText, thumbUri = base.thumbUri, trimStartMs = base.trimStartMs, trimEndMs = base.trimEndMs, forceKeep = base.forceKeep, forceCut = base.forceCut),
            "Style: ${id.label} (keyword captions, ~3 sec beats, stock clips + cards, Comment + Follow end)")
        say("${id.label} preset laga diya.")
    }

    private fun pickReel() {
        val base = job?.pro ?: pendingPro ?: defaultPro()
        setPro(ViralPreset.options(base, ViralPreset.Id.CREATOR_REEL).copy(hookText = base.hookText, thumbUri = base.thumbUri, trimStartMs = base.trimStartMs, trimEndMs = base.trimEndMs, forceKeep = base.forceKeep, forceCut = base.forceCut),
            "Style: ${CreatorReel.NAME} (face pe focus, bold captions, smooth zoom, music, 1080p)")
        say("${CreatorReel.NAME} style laga diya.")
    }

    private fun pickCartoon() {
        val base = job?.pro ?: pendingPro ?: defaultPro()
        job?.thumbFile = null
        setPro(CartoonShort.options(base).copy(thumbUri = base.thumbUri, trimStartMs = base.trimStartMs, trimEndMs = base.trimEndMs, forceKeep = base.forceKeep, forceCut = base.forceCut,
            myClips = base.myClips, presenter = base.presenter),
            "Style: ${CartoonShort.NAME} (asli face kabhi nahi, cartoon presenter + icons + tumhari clips, chest captions, music)")
        say("${CartoonShort.NAME} laga diya. Tumhara asli face kahin nahi aayega, sirf awaaz.")
    }

    private fun pickPresenter() {
        val i = if (Build.VERSION.SDK_INT >= 33) Intent(MediaStore.ACTION_PICK_IMAGES).setType("image/*") else Intent(Intent.ACTION_GET_CONTENT).setType("image/*")
        try { startActivityForResult(i, REQ_PRESENTER) } catch (_: Exception) { say("Gallery nahi khul paayi.") }
    }

    private fun pickFocused() {
        val base = job?.pro ?: pendingPro ?: defaultPro()
        setPro(FocusedTrader.options(base).copy(hookText = base.hookText, thumbUri = base.thumbUri, trimStartMs = base.trimStartMs, trimEndMs = base.trimEndMs, forceKeep = base.forceKeep, forceCut = base.forceCut),
            "Style: ${FocusedTrader.NAME} (har 2-4 s kuch naya, keyword captions, split B-roll, cards, CTA)")
        say("${FocusedTrader.NAME} style laga diya.")
    }

    private fun pickClassic() {
        val base = job?.pro ?: pendingPro ?: defaultPro()
        val d = ProOptions()
        setPro(base.copy(scenes = null, capStyle = d.capStyle, capWords = d.capWords, capCase = d.capCase, capY = d.capY, accent = d.accent, hook = true, zoom = d.zoom, shake = true,
            stickers = true, transition = d.transition, brollMode = "full", brollMax = d.brollMax, grade = d.grade, musicLevel = 1f, styleName = null), "Style: Classic PRO")
        say("Classic PRO style laga diya.")
    }

    /** Learns a reel LOCALLY (Gemini optional), shows what it learned in Hinglish, saves it as a named preset. */
    private fun learnRef(uri: Uri) {
        setProgressScreenFor("Reference reel dekh rahi hoon (phone pe)…")
        io.execute {
            val f = copyIn(uri, "reference.mp4")
            if (f == null) { runOnUiThread { say("Reference video khul nahi paya."); step = 2; showOptions() }; return@execute }
            try {
                val rep = StyleRef.learnLocal(this, Uri.fromFile(f)) { s -> runOnUiThread { setProgress(0.05f, s) } }
                refThumb = try { val r = android.media.MediaMetadataRetriever(); r.setDataSource(f.absolutePath); val bm = r.getFrameAtTime(1_500_000); r.release(); bm?.let { Bitmap.createScaledBitmap(it, 270, (270f * it.height / maxOf(1, it.width)).toInt().coerceAtLeast(1), true) } } catch (_: Throwable) { null }
                var prof = rep.profile.copy(brollMode = "split")
                var extra = ""
                if (Prefs.apiKey.isNotBlank()) try {
                    runOnUiThread { setProgress(0.6f, "Gemini se bhi check kar rahi hoon…") }
                    val g = StyleRef.gemini(this, Uri.fromFile(f))
                    prof = prof.copy(colorLook = g.colorLook, accent = g.accent, sfxTypes = g.sfxTypes, notes = prof.notes + "; gemini: " + g.notes.take(80)); extra = " (Gemini ✓)"
                } catch (_: Throwable) { extra = " (Gemini nahi chala, sirf phone analysis)" }
                val msg = "Seekh liya: " + rep.hinglish() + extra
                runOnUiThread { askRefName(prof, msg) }
            } catch (e: Throwable) { runOnUiThread { say(Masti.maybe("Reference samajh nahi payi: ${e.message?.take(50)}.", Masti.Ev.ERROR)); step = 2; showOptions() } }
        }
    }

    private var refThumb: Bitmap? = null

    private fun askRefName(p: StyleProfile, msg: String) {
        if (job != null) step = 2
        showOptions()
        val n = StylePresets.names(Prefs.stylePresets).size + 1
        val input = EditText(this).apply { setText("Reference $n"); setSelection(text.length) }
        say(msg)
        android.app.AlertDialog.Builder(this).setTitle("Reference style").setMessage("$msg\n\nIs style ka naam?").setView(input)
            .setPositiveButton("Save + lagao") { _, _ ->
                val name = input.text.toString().trim().ifBlank { "Reference $n" }
                Prefs.stylePresets = StylePresets.put(Prefs.stylePresets, name, p.copy(name = name))
                refThumb?.let { bm -> try { val d = File(filesDir, "style_thumbs").apply { mkdirs() }; FileOutputStream(File(d, "${StylePresets.key(name)}.jpg")).use { bm.compress(Bitmap.CompressFormat.JPEG, 80, it) } } catch (_: Exception) { } }
                applyProfile(p.copy(name = name), run = false)
            }
            .setNegativeButton("Cancel", null).show()
    }

    private fun applyProfile(p: StyleProfile, run: Boolean) {
        lastProfile = p
        val j = job
        val base = j?.pro ?: defaultPro()
        val classic = StyleMapper.apply(p, base)
        // v1.9: built-in / learned reference styles run on the Focused Trader scene engine, tuned by the reference
        val m0 = if (p.capStyle == CapStyle.KEYWORD || p.brollMode == "split" || p.source == "builtin")
            FocusedTrader.options(base).copy(capY = classic.capY.coerceIn(0.70f, 0.80f), music = classic.music, musicLevel = classic.musicLevel.coerceAtMost(1f),
                sfx = classic.sfx, sfxDensity = classic.sfxDensity, grade = classic.grade, accent = if (p.accent == ProOptions.YELLOW) FocusedTrader.LEMON else p.accent, styleName = p.name.ifBlank { null })
        else classic
        val mapped = m0.copy(hookText = base.hookText, thumbUri = base.thumbUri, trimStartMs = base.trimStartMs, trimEndMs = base.trimEndMs,
            music = if (base.music != null && base.music!!.contains(":")) base.music else m0.music)
        val sum = StyleMapper.summary(p, mapped)
        if (j == null) { pendingPro = mapped; say(sum); showOptions(); return }
        j.pro = mapped; j.styleNote = sum; j.save(this)
        say(sum.substringBefore(":") + ". " + sum.substringAfter(": ").split(", ").take(4).joinToString(", ") + ". Edit shuru kar rahi hoon.".let { Masti.maybe(it, Masti.Ev.EDIT_START) })
        if (run) run(j, analyze = j.speech.isEmpty()) else showOptions()
    }

    private fun applyPreset(name: String, run: Boolean): Boolean {
        val k = StylePresets.key(name)
        if (StylePresets.get(Prefs.stylePresets, name) == null && (k.contains("cartoon") || k.contains("faceless") || k.contains("phone2code") || k.contains("animated"))) {
            pickCartoon(); val j = job; if (run && j != null) run(j, analyze = j.speech.isEmpty()) else showOptions(); return true }
        if (StylePresets.get(Prefs.stylePresets, name) == null && (k.contains("smart") || k.contains("proedit") || k == "pro")) {
            pickSmartPro(); val j = job; if (run && j != null) run(j, analyze = j.speech.isEmpty()) else showOptions(); return true }
        if (StylePresets.get(Prefs.stylePresets, name) == null && (k == "default" || k.contains("reel") || k.contains("creator") || k.contains("jaisa"))) {
            pickReel(); val j = job; if (run && j != null) run(j, analyze = j.speech.isEmpty()) else showOptions(); return true }
        if (StylePresets.get(Prefs.stylePresets, name) == null && (k.contains("focused") || k.contains("trader"))) {
            pickFocused(); val j = job; if (run && j != null) run(j, analyze = j.speech.isEmpty()) else showOptions(); return true }
        val p = StylePresets.get(Prefs.stylePresets, name) ?: run {
            CapStyle.values().firstOrNull { StylePresets.key(name) == it.id }?.let { cs ->
                val j = job; if (j != null) { j.pro = j.pro.copy(capStyle = cs); j.save(this) } else pendingPro = defaultPro().copy(capStyle = cs)
                if (run && j != null) run(j, false); return true }
            say("\"$name\" naam ki koi saved style nahi mili. Pehle reference se style banao, phir bolo: isko $name naam se save karo."); return false }
        applyProfile(p.copy(name = p.name.ifBlank { name }), run)
        return true
    }

    // ------------------------------------------------------------------ voice follow-ups
    override fun handleEditorText(text: String): Boolean {
        if (Regex("(?i)^(?:friday[ ,]+)?(?:shuru karo|start|edit karo|chalo|go)$").matches(text.trim()) && job != null && !busy) { run(job!!, analyze = job!!.speech.isEmpty()); return true }
        val e = VideoParser.edit(text) ?: return false
        val j = job
        if (j == null && e !is VEdit.NewVideo) { say("Pehle video chuno, $name."); pickVideo(); return true }
        if (busy && e !is VEdit.ShowMeta) { say("Abhi edit chal raha hai, khatam hone do."); return true }
        when (e) {
            is VEdit.Captions -> { j!!.pro = j.pro.copy(captions = e.on); redo(j, if (e.on) "Captions wapas laga rahi hoon." else "Captions hata rahi hoon.") }
            is VEdit.Music -> when {
                e.pick -> pickMusic()
                !e.on -> { j!!.pro = j.pro.copy(music = null); redo(j, "Music hata rahi hoon.") }
                else -> {
                    val cur = j!!.pro.music
                    val next = if (e.next || cur != null) MUSIC[(MUSIC.indexOfFirst { it.first == cur } + 1).mod(MUSIC.size)].first else (Prefs.editMusic.ifBlank { MUSIC[0].first })
                    j.pro = j.pro.copy(music = next); redo(j, "Music laga rahi hoon: " + MUSIC.first { it.first == next }.second + ".")
                }
            }
            is VEdit.HookText -> if (e.text == null) Assistant.ask("Naya hook kya rakhu?") { a -> handleEditorText("hook: $a") }
                                 else { j!!.pro = j.pro.copy(hook = true, hookText = e.text); j.thumbFile = null; redo(j, "Hook badal rahi hoon: ${e.text}.") }
            is VEdit.HookOff -> { j!!.pro = j.pro.copy(hook = false); redo(j, "Hook hata rahi hoon.") }
            is VEdit.Grade -> { j!!.pro = j.pro.copy(grade = e.look); redo(j, if (e.look == "none") "Color grade hata rahi hoon." else "${Grades.ALL[e.look] ?: e.look} grade laga rahi hoon.") }
            is VEdit.TrimStart -> { j!!.pro = j.pro.copy(trimStartMs = j.pro.trimStartMs + e.ms); redo(j, "Shuru ke ${e.ms / 1000} second kaat rahi hoon.") }
            is VEdit.TrimEnd -> { j!!.pro = j.pro.copy(trimEndMs = j.pro.trimEndMs + e.ms); redo(j, "Aakhri ${e.ms / 1000} second kaat rahi hoon.") }
            is VEdit.Thumbnail -> when {
                e.off -> { j!!.pro = j.pro.copy(thumbnail = false); redo(j, "Thumbnail hata rahi hoon.") }
                e.pick -> { say("Gallery se thumbnail image chuno."); pickThumb() }
                else -> { j!!.pro = j.pro.copy(thumbnail = true, thumbUri = null); j.thumbFile = null; redo(j, "Auto thumbnail bana rahi hoon.") }
            }
            is VEdit.Beats -> { j!!.pro = j.pro.copy(stickers = e.on, cards = e.on, zoom = if (e.on) 1f else 0f); redo(j, if (e.on) "Zoom aur emoji wapas." else "Zoom aur emoji hata rahi hoon.") }
            is VEdit.CutPauses -> { j!!.pro = j.pro.copy(cutPauses = e.on); redo(j, if (e.on) "Pauses kaat rahi hoon." else "Pauses wapas rakh rahi hoon.") }
            is VEdit.Redo -> { if (j!!.aiNote.isNotBlank()) { j.plan = null; j.planRaw = null }; redo(j, "Dobara bana rahi hoon.") }
            is VEdit.Share -> if (j!!.output == null) say("Pehle edit poora hone do.") else share(e.app)
            is VEdit.ShowMeta -> { val p = j?.plan; if (p == null || p.title.isBlank()) say("Title abhi nahi hai, captions ke saath banta hai.") else { showResult(); say("Title hai: ${p.title}. Copy button screen pe hai.") } }
            is VEdit.NewVideo -> { job = null; pickVideo(); showOptions() }
            is VEdit.Save -> say(if (j!!.output != null) "Already Movies Friday folder mein save hai, $name." else "Edit khatam hote hi save ho jayega.")
            is VEdit.Speed -> { val o = j!!.pro; val s = if (e.faster) minOf(1.3f, o.speed + 0.1f) else maxOf(1.0f, o.speed - 0.1f)
                j.pro = o.copy(speed = s, padMs = if (e.faster) 100 else o.padMs, minSilenceMs = if (e.faster) minOf(o.minSilenceMs, 240) else o.minSilenceMs)
                if (e.faster) j.speech = emptyList()
                redo(j, if (e.faster) "Aur fast kar rahi hoon, ${"%.1f".format(s)}x aur tight cuts." else "Thoda slow kar rahi hoon, ${"%.1f".format(s)}x.") }
            is VEdit.CaptionStyle -> { val cs = e.style ?: CapStyle.values()[(j!!.pro.capStyle.ordinal + 1) % CapStyle.values().size]
                j!!.pro = j.pro.copy(capStyle = cs, captions = true, capWords = when (cs) { CapStyle.MRBEAST -> 2; CapStyle.HORMOZI -> 3; CapStyle.MINIMAL -> 4; else -> 3 }); redo(j, "Captions ${cs.label} style mein kar rahi hoon.") }
            is VEdit.SfxLevel -> { val o = j!!.pro
                j.pro = when (e.level) { "less" -> o.copy(sfx = true, sfxDensity = maxOf(0.3f, o.sfxDensity - 0.4f)); "more" -> o.copy(sfx = true, sfxDensity = minOf(2f, o.sfxDensity + 0.5f)); "off" -> o.copy(sfx = false); else -> o.copy(sfx = true) }
                redo(j, when (e.level) { "less" -> "Sound effects kam kar rahi hoon."; "more" -> "Aur sound effects laga rahi hoon."; "off" -> "Sound effects hata rahi hoon."; else -> "Sound effects laga rahi hoon." }) }
            is VEdit.Broll -> { j!!.pro = j.pro.copy(broll = e.on, autoBroll = e.on); redo(j, if (e.on) "B-roll laga rahi hoon." else "B-roll hata rahi hoon.") }
            is VEdit.Transition -> { j!!.pro = j.pro.copy(transition = e.kind); redo(j, if (e.kind == "none") "Transitions hata rahi hoon." else "Transitions badal rahi hoon.") }
            is VEdit.Progress -> { j!!.pro = j.pro.copy(progressBar = e.on); redo(j, if (e.on) "Progress bar laga rahi hoon." else "Progress bar hata rahi hoon.") }
            is VEdit.Zoom -> { j!!.pro = j.pro.copy(zoom = if (e.more) minOf(2f, j.pro.zoom + 0.5f) else maxOf(0f, j.pro.zoom - 0.5f)); redo(j, if (e.more) "Zoom zyada kar rahi hoon." else "Zoom kam kar rahi hoon.") }
            is VEdit.Reference -> { val p = lastProfile; if (p != null) applyProfile(p, run = true) else { say("Reference video chuno, $name."); pickRef() } }
            is VEdit.ApplyStyle -> applyPreset(e.name, run = true)
            is VEdit.HookPunchy -> { j!!.pro = j.pro.copy(hook = true, hookText = null, hookStyle = "pop", zoom = maxOf(1f, j.pro.zoom)); j.thumbFile = null
                redo(j, "Hook tez kar rahi hoon: tumhari sabse strong line se, bada text, pehle frame se.") }
            is VEdit.MyClips -> { say("Apni screen recording ya clips chuno, phone frame mein lagaungi."); pickClips() }
            is VEdit.MusicSoft -> { j!!.pro = j.pro.copy(music = j.pro.music ?: Prefs.editMusic.ifBlank { "loop_hiphop" }, musicLevel = 0.9f); redo(j, "Halka music laga rahi hoon, awaaz ke neeche.") }
            is VEdit.SaveStyle -> { val p = lastProfile ?: StyleProfile(source = "preset", capStyle = j!!.pro.capStyle, capWords = j.pro.capWords, speed = j.pro.speed, sfxDensity = j.pro.sfxDensity,
                    colorLook = j.pro.grade, transition = j.pro.transition, brollPerMin = if (j.pro.broll) 3f else 0f, accent = j.pro.accent, progressBar = j.pro.progressBar)
                Prefs.stylePresets = StylePresets.put(Prefs.stylePresets, e.name, p); say("Save ho gaya: ${e.name}. Agli baar bolo: ${e.name} mein edit karo.") }
        }
        return true
    }

    private fun redo(j: AutoEditJob, line: String) { j.save(this); say(line); run(j, analyze = false) }

    // v1.5: leaving the screen does NOT cancel the edit (EditRunner + EditExportService own it).
}