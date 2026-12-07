package com.nishant.jarvis

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognizerIntent
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import android.widget.VideoView
import kotlin.concurrent.thread
import kotlin.math.roundToInt

/**
 * v1.23 "🎬 Edit Anything": up to 10 clips (+ photos) → FRIDAY picks the best scenes, optional reference style,
 * 9 edit types, Hinglish command box (voice too), progress + cancel, preview + share. Keeps working in the background.
 */
class MultiEditActivity : Activity() {
    companion object {
        const val REQ_CLIPS = 7301; const val REQ_REF = 7302; const val REQ_MUSIC = 7303; const val REQ_VOICE = 7304
        /** v1.33: clips already picked in the Video Editor hub (content uri strings). */
        const val EXTRA_URIS = "uris"
        /** Thumbnails by "clip:ms" (tests inject synthetic ones). */
        val thumbs = HashMap<String, Bitmap>()
        val EXAMPLES = listOf("in sab se ek 30 sec ki reel bana is reference jaisi", "10 videos se vlog bana 1 minute ka", "beat sync montage bana is gaane pe",
            "sirf best 5 scenes rakh", "slow motion daal", "zyada fast cuts", "captions hata", "music badal", "colour warm kar", "kuch bhi bana de")
    }
    private val main = Handler(Looper.getMainLooper())
    lateinit var body: LinearLayout; private set
    lateinit var foot: LinearLayout; private set
    lateinit var cmdBox: EditText; private set
    var lastReply: String = ""; private set
    private var pendingRender = false
    private var shownPhase: MultiJob.Phase? = null
    private var progBar: ProgressBar? = null
    private var progText: TextView? = null
    /** Progress ticks only touch the bar + line (no full re-render while he types); a phase change re-renders. */
    private val listener: () -> Unit = {
        if (!isFinishing) {
            val bar = progBar; val txt = progText
            if (shownPhase == MultiJob.phase && MultiFlow.busy() && bar != null && txt != null) { bar.progress = (MultiJob.progress * 100).toInt(); txt.text = progressLine() }
            else render()
        }
    }
    private fun progressLine() = "${(MultiJob.progress * 100).toInt()}% · ${MultiJob.message}" + if (MultiJob.etaSec > 0) " · ${MultiEstimate.hinglish(MultiJob.etaSec)} baaki" else ""
    /** Tests: no thumbnail decoding / no background work. */
    var offline = false

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        MultiStore.init(this); MultiStore.ensureLoaded()
        offline = intent?.getBooleanExtra("offline", false) == true
        val (root, c, f) = UiKit.screen(this); setContentView(root); Perms.applyInsets(root)
        c.addView(UiKit.appBar(this, "🎬 Edit Anything", { finish() }))
        body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }; c.addView(body)
        foot = f
        cmdBox = UiKit.field(this, "Bolo ya likho: \"in sab se ek 30 sec ki reel bana\"", "")
        MultiEditHooks.screen = java.lang.ref.WeakReference(this)
        MultiJob.listen(listener)
        render()
        intent?.getStringExtra("cmd")?.let { if (it.isNotBlank()) main.post { applyCommand(it) } }
        if (b == null) intent?.getStringArrayListExtra(EXTRA_URIS)?.mapNotNull { try { Uri.parse(it) } catch (_: Exception) { null } }?.takeIf { it.isNotEmpty() }?.let { u -> u.forEach { keep(it) }; addClips(u) }
    }
    override fun onNewIntent(i: Intent?) { super.onNewIntent(i); i?.getStringExtra("cmd")?.let { if (it.isNotBlank()) applyCommand(it) } }
    override fun onResume() { super.onResume(); MultiEditHooks.resumed = true }
    override fun onPause() { MultiEditHooks.resumed = false; super.onPause() }
    override fun onDestroy() { MultiJob.unlisten(listener); if (MultiEditHooks.screen?.get() === this) MultiEditHooks.screen = null; super.onDestroy() }

    // ------------------------------------------------------------------ commands
    /** Text / voice command → params (+ picker / analyse / render). Returns the reply shown + spoken. */
    fun applyCommand(text: String): String {
        val p = MCommands.parse(text)
        val before = MultiStore.params
        MultiStore.params = MCommands.apply(before, p.ops, p.isNew && p.ops.any { it is MCommands.Op.Type })
        MultiStore.save()
        val desc = MCommands.describe(p.ops)
        val reply = replyFor(p, desc)
        lastReply = reply
        render()
        return reply
    }

    private fun replyFor(p: MCommands.Parsed, desc: String): String {
        if (p.ops.isEmpty()) return "Samjhi nahi 🙈 Aise bolo: \"30 sec ki reel bana\", \"slow motion daal\", \"music badal\", \"captions hata\""
        if (p.ops.any { it is MCommands.Op.PickClips }) { pickClips(); return "Videos chuno (max ${MultiEdit.MAX_CLIPS})" }
        if (p.ops.any { it is MCommands.Op.Share }) { share(); return "Share kar rahi hoon" }
        if (MultiStore.clips.isEmpty()) {
            pendingRender = true
            if (!offline) pickClips()
            return "Pehle videos chuno — ${desc.ifBlank { "edit" }} yaad rakh liya 👍"
        }
        if (p.ops.any { it is MCommands.Op.Music && it.mode == "own" } && !offline) pickMusic()
        if (MultiStore.params.useRef && MultiStore.ref == null) {
            pendingRender = true
            if (!offline) pickRef()
            return "Reference video chuno, phir bana dungi ($desc)"
        }
        val reEdit = MultiJob.phase == MultiJob.Phase.DONE || MultiJob.phase == MultiJob.Phase.READY || p.isNew || p.ops.any { it is MCommands.Op.Render }
        if (reEdit && !offline) go()
        return "✅ $desc" + if (reEdit) " — bana rahi hoon" else ""
    }

    /** Analyse if needed (with the M06 time warning), then render. */
    fun go() {
        if (MultiFlow.busy()) { Toast.makeText(this, "Pehle wala kaam chal raha hai", Toast.LENGTH_SHORT).show(); return }
        val missing = MultiStore.clips.count { it.id !in MultiJob.analyses }
        val total = MultiStore.clips.filter { it.id !in MultiJob.analyses }.sumOf { if (it.photo) 0L else it.durMs }
        if (missing > 0 && !MultiStore.params.fast && MultiEstimate.shouldOfferFast(total, missing)) {
            val normal = MultiEstimate.seconds(total, missing, false); val fast = MultiEstimate.seconds(total, missing, true)
            AlertDialog.Builder(this).setTitle("⏱ Thoda time lagega")
                .setMessage("$missing clips ko dhyan se dekhne mein tere phone pe ${MultiEstimate.hinglish(normal)} lag sakte hain.\n\n⚡ Fast mode: ${MultiEstimate.hinglish(fast)} (kam frames, thoda kam accurate).\n\nBackground mein chalega, notification mein % dikhega.")
                .setPositiveButton("⚡ Fast mode") { _, _ -> MultiStore.params = MultiStore.params.copy(fast = true); MultiStore.save(); MultiFlow.render(this) }
                .setNegativeButton("Normal") { _, _ -> MultiFlow.render(this) }.show()
            return
        }
        MultiFlow.render(this)
    }

    fun analyzeOnly() {
        if (MultiFlow.busy()) return
        val missing = MultiStore.clips.filter { it.id !in MultiJob.analyses }
        val total = missing.sumOf { if (it.photo) 0L else it.durMs }
        if (missing.isNotEmpty() && !MultiStore.params.fast && MultiEstimate.shouldOfferFast(total, missing.size)) {
            AlertDialog.Builder(this).setTitle("⏱ Thoda time lagega")
                .setMessage("Normal: ${MultiEstimate.hinglish(MultiEstimate.seconds(total, missing.size, false))}\n⚡ Fast mode: ${MultiEstimate.hinglish(MultiEstimate.seconds(total, missing.size, true))}")
                .setPositiveButton("⚡ Fast mode") { _, _ -> MultiStore.params = MultiStore.params.copy(fast = true); MultiStore.save(); MultiFlow.analyze(this) }
                .setNegativeButton("Normal") { _, _ -> MultiFlow.analyze(this) }.show()
        } else MultiFlow.analyze(this)
    }

    // ------------------------------------------------------------------ pickers
    fun pickClips() {
        val i = Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*")
            .putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("video/*", "image/*")).putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
        try { startActivityForResult(i, REQ_CLIPS) } catch (_: Exception) { Toast.makeText(this, "File picker nahi khula", Toast.LENGTH_SHORT).show() }
    }
    fun pickRef() {
        val i = Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("video/*").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
        try { startActivityForResult(i, REQ_REF) } catch (_: Exception) {}
    }
    fun pickMusic() {
        val i = Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("audio/*").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
        try { startActivityForResult(i, REQ_MUSIC) } catch (_: Exception) {}
    }
    private fun voice() {
        val i = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE, "hi-IN").putExtra(RecognizerIntent.EXTRA_PROMPT, "Bolo: \"in sab se 30 sec ki reel bana\"")
        try { startActivityForResult(i, REQ_VOICE) } catch (_: Exception) { Toast.makeText(this, "Is phone pe voice input nahi mila — likh do", Toast.LENGTH_SHORT).show() }
    }
    private fun keep(u: Uri) { try { contentResolver.takePersistableUriPermission(u, Intent.FLAG_GRANT_READ_URI_PERMISSION) } catch (_: Exception) {} }

    @Deprecated("framework callback")
    override fun onActivityResult(req: Int, res: Int, data: Intent?) {
        @Suppress("DEPRECATION") super.onActivityResult(req, res, data)
        if (res != RESULT_OK || data == null) return
        when (req) {
            REQ_VOICE -> data.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.let { cmdBox.setText(it); val r = applyCommand(it); try { Assistant.say(r, false) } catch (_: Exception) {} }
            REQ_CLIPS -> {
                val uris = ArrayList<Uri>()
                data.clipData?.let { cd -> for (k in 0 until cd.itemCount) uris.add(cd.getItemAt(k).uri) } ?: data.data?.let { uris.add(it) }
                uris.forEach { keep(it) }
                addClips(uris)
            }
            REQ_REF -> data.data?.let { u -> keep(u); thread { val c = MultiAnalyzer.probe(this, u, 99); main.post { if (c != null) { MultiStore.ref = c; MultiJob.refStyle = null; MultiStore.params = MultiStore.params.copy(useRef = true); MultiStore.save(); render(); if (pendingRender) { pendingRender = false; go() } } } } }
            REQ_MUSIC -> data.data?.let { u -> keep(u); MultiStore.params = MultiStore.params.copy(music = u.toString()); MultiStore.save(); render() }
        }
    }

    fun addClips(uris: List<Uri>) {
        thread(name = "multi-probe") {
            val have = MultiStore.clips.map { it.uri }.toSet()
            var next = (MultiStore.clips.maxOfOrNull { it.id } ?: -1) + 1
            val added = ArrayList<MClip>(); var dropped = 0; var bad = 0
            for (u in uris) {
                if (u.toString() in have) continue
                if (MultiStore.clips.size + added.size >= MultiEdit.MAX_CLIPS) { dropped++; continue }
                val c = MultiAnalyzer.probe(this, u, next) ?: run { bad++; null } ?: continue
                added.add(c); next++
            }
            main.post {
                MultiStore.clips = MultiStore.clips + added; MultiStore.save()
                val msg = "${added.size} add kiye" + (if (dropped > 0) " · $dropped chhod diye (max ${MultiEdit.MAX_CLIPS})" else "") + (if (bad > 0) " · $bad khul nahi paye" else "")
                Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
                render()
                if (pendingRender && added.isNotEmpty()) { pendingRender = false; if (MultiStore.params.useRef && MultiStore.ref == null) { pendingRender = true; pickRef() } else go() }
            }
        }
    }

    fun share() {
        val out = MultiJob.output ?: MultiStore.lastOut ?: run { Toast.makeText(this, "Abhi koi video bana nahi", Toast.LENGTH_SHORT).show(); return }
        try { startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("video/mp4").putExtra(Intent.EXTRA_STREAM, Uri.parse(out)).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), "Share video")) } catch (_: Exception) {}
    }

    // ------------------------------------------------------------------ UI
    private fun dp(v: Int) = UiKit.dp(this, v)

    private fun chipRow(items: List<Pair<String, Boolean>>, onPick: (Int) -> Unit): View = UiKit.chips(this, items.mapIndexed { i, (label, on) ->
        UiKit.chip(this, label, if (on) UiKit.ChipKind.WARN else UiKit.ChipKind.NORMAL).apply {
            if (on) background = UiKit.bg(context, Color.parseColor("#33FA963D"), 18, Color.parseColor("#FA963D"), 1.5f)
            setOnClickListener { onPick(i) }
        }
    })

    private fun thumbView(key: String, c: MClip, ms: Long, wDp: Int, hDp: Int, label: String): View {
        val fl = FrameLayout(this).apply { layoutParams = LinearLayout.LayoutParams(dp(wDp), dp(hDp)).apply { marginEnd = dp(8); bottomMargin = dp(8) }; background = UiKit.bg(context, Color.parseColor("#0A343F"), 12) }
        val iv = ImageView(this).apply { scaleType = ImageView.ScaleType.CENTER_CROP; clipToOutline = true; background = UiKit.bg(context, Color.parseColor("#04717F"), 12) }
        fl.addView(iv, FrameLayout.LayoutParams(-1, -1))
        val tv = TextView(this).apply { text = label; setTextColor(Color.WHITE); textSize = 11f; setShadowLayer(4f, 0f, 1f, Color.BLACK); setPadding(dp(6), dp(4), dp(6), dp(4)) }
        fl.addView(tv, FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.START))
        val cached = thumbs[key]
        if (cached != null) iv.setImageBitmap(cached)
        else if (!offline) thread(name = "multi-thumb") { val b = MultiAnalyzer.thumb(this, c, ms, 240); if (b != null) { thumbs[key] = b; main.post { iv.setImageBitmap(b) } } }
        return fl
    }

    fun render() {
        val c = body; c.removeAllViews()
        shownPhase = MultiJob.phase; progBar = null; progText = null
        val st = MultiStore; val job = MultiJob
        c.addView(UiKit.helper(this, "Boss, 10 tak videos/photos do — main khud best scenes chunungi (saaf, hilte, awaaz/baat wale, chehre wale), duplicate hataungi aur tumhare type ya reference ke style mein video bana dungi. Sab phone pe hi, free."))
        // progress / result first (what he is waiting for)
        if (job.phase == MultiJob.Phase.ANALYZING || job.phase == MultiJob.Phase.RENDERING) c.addView(progressPanel())
        else if (job.phase == MultiJob.Phase.ERROR) c.addView(UiKit.box(this, warn = true).apply { addView(UiKit.text(context, "❌ " + job.message, 15f)) })
        if (job.phase == MultiJob.Phase.DONE && job.output != null) c.addView(resultCard(job.output!!, job.message))
        // command box
        c.addView(UiKit.section(this, "💬 Bolo ya likho"))
        (cmdBox.parent as? android.view.ViewGroup)?.removeView(cmdBox)
        c.addView(cmdBox)
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        row.addView(UiKit.secondary(this, "🎤 Bolo") { voice() }.apply { layoutParams = LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = dp(6) } })
        row.addView(UiKit.secondary(this, "▶ Chalao") { val t = cmdBox.text.toString(); if (t.isNotBlank()) applyCommand(t) }.apply { layoutParams = LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(6) } })
        c.addView(row)
        if (lastReply.isNotBlank()) c.addView(UiKit.box(this, ok = lastReply.startsWith("✅")).apply { addView(UiKit.text(context, lastReply, 15f)) })
        c.addView(UiKit.chips(this, EXAMPLES.map { ex -> UiKit.chip(this, "“$ex”").apply { setOnClickListener { cmdBox.setText(ex); applyCommand(ex) } } }))

        // clips
        c.addView(UiKit.section(this, "1. Videos (${st.clips.size}/${MultiEdit.MAX_CLIPS})"))
        if (st.clips.isEmpty()) c.addView(UiKit.helper(this, "Abhi koi video nahi. Gallery se 10 tak videos ya photos chuno."))
        else {
            val grid = UiKit.chips(this, st.clips.map { cl ->
                val lab = (if (cl.photo) "🖼 " else "🎞 ") + "#${cl.id + 1} " + (if (cl.photo) "photo" else MRefStyle.fmtS(cl.durMs)) + if (cl.id in job.analyses) " ✅" else ""
                thumbView("${cl.id}:thumb", cl, cl.durMs / 3, 100, 140, lab).apply { setOnLongClickListener { st.clips = st.clips.filter { it !== cl }; job.analyses.remove(cl.id); st.save(); render(); true } }
            })
            c.addView(grid)
            c.addView(UiKit.helper(this, "Kisi clip ko hataana ho to us par long-press karo. Total: ${MRefStyle.fmtS(st.clips.sumOf { if (it.photo) 0L else it.durMs })} video${if (st.clips.any { it.photo }) " + ${st.clips.count { it.photo }} photo" else ""}."))
        }
        val r2 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        r2.addView(UiKit.secondary(this, "＋ Videos chuno") { pickClips() }.apply { layoutParams = LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = dp(6) } })
        r2.addView(UiKit.ghost(this, "🗑 Sab hatao") { st.clear(); job.analyses.clear(); job.refStyle = null; job.edl = null; job.set(MultiJob.Phase.IDLE, 0f, ""); render() }.apply { layoutParams = LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(6) } })
        c.addView(r2)

        // reference
        c.addView(UiKit.section(this, "2. Reference video (optional)"))
        val ref = st.ref
        if (ref == null) c.addView(UiKit.helper(this, "Kisi video jaisa banana hai? Uska reference do — main uski cut speed, transitions, beat, captions, size aur colour copy karungi. Uski footage/awaaz kabhi use nahi hogi, sirf style."))
        else {
            c.addView(UiKit.toggleRow(this, "🎯", "Reference jaisa banao", ref.name.take(40) + " · " + MRefStyle.fmtS(ref.durMs), st.params.useRef) { on -> st.params = st.params.copy(useRef = on); st.save(); render() })
            job.refStyle?.let { rs -> c.addView(refCard(rs, job.edl?.matched.orEmpty())) } ?: c.addView(UiKit.helper(this, "Style \"Scenes dhoondo\" ya \"Video banao\" dabane par napa jayega."))
        }
        c.addView(UiKit.secondary(this, if (ref == null) "🎯 Reference video do" else "🎯 Reference badlo") { pickRef() })

        // type chooser
        c.addView(typeChooser())

        // best scenes
        if (job.analyses.isNotEmpty()) c.addView(scenesGrid())

        c.addView(UiKit.helper(this, "Sach: sab phone pe banta hai, isliye M06 pe 10 clips mein kuch minute lagte hain (Fast mode jaldi). Reference ka style copy hota hai, hubahu nahi. Chehra Android ke built-in offline face detector se (andaza); reference ke captions ki jagah bhi andaza hai."))

        foot.removeAllViews()
        val analysed = st.clips.isNotEmpty() && st.clips.all { it.id in job.analyses }
        when {
            MultiFlow.busy() -> foot.addView(UiKit.secondary(this, "✋ Cancel") { MultiFlow.cancel(this) })
            st.clips.isEmpty() -> foot.addView(UiKit.primary(this, "＋ Videos chuno (10 tak)") { pickClips() })
            !analysed -> {
                foot.addView(UiKit.primary(this, "🎬 Video banao") { go() })
                foot.addView(UiKit.ghost(this, "🔍 Pehle best scenes dikhao") { analyzeOnly() })
            }
            else -> foot.addView(UiKit.primary(this, if (job.phase == MultiJob.Phase.DONE) "🔁 Dobara banao" else "🎬 Video banao") { go() })
        }
    }

    fun refCard(rs: MRefStyle, matched: List<String>): View = UiKit.box(this, ok = true).apply {
        addView(UiKit.label(context, "🎯 Reference style"))
        rs.card().forEach { addView(UiKit.text(context, it, 14f)) }
        if (matched.isNotEmpty()) {
            addView(UiKit.label(context, "✅ Tumhari edit mein match kiya").apply { setPadding(0, dp(10), 0, dp(2)) })
            matched.forEach { addView(UiKit.text(context, it, 14f)) }
        }
        addView(UiKit.helper(context, "Sirf style — reference ki footage/awaaz use nahi hoti."))
    }

    fun typeChooser(): View {
        val st = MultiStore; val p = st.params
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        col.addView(UiKit.section(this, "3. Kaisi video?"))
        val types = MType.values().toList()
        col.addView(chipRow(types.map { "${it.emoji} ${it.label}" to (it == p.type) }) { i -> st.params = p.copy(type = types[i]); st.save(); render() })
        col.addView(UiKit.helper(this, "${p.type.emoji} ${p.type.label}: ${p.type.help}"))
        val lens = listOf(0L, 15_000L, 30_000L, 60_000L, 90_000L)
        col.addView(UiKit.label(this, "⏱ Length").apply { setPadding(0, dp(10), 0, dp(4)) })
        col.addView(chipRow(lens.map { (if (it == 0L) "Auto" else MRefStyle.fmtS(it)) to (it == p.targetMs) }) { i -> st.params = p.copy(targetMs = lens[i]); st.save(); render() })
        val asp = listOf<MAspect?>(null) + MAspect.values().toList()
        col.addView(UiKit.label(this, "📐 Size").apply { setPadding(0, dp(10), 0, dp(4)) })
        col.addView(chipRow(asp.map { (it?.label ?: "Auto") to (it == p.aspect) }) { i -> st.params = p.copy(aspect = asp[i]); st.save(); render() })
        val music = listOf<String?>(null) + MRecipes.MUSIC + listOf("own", "none")
        val musicLabel = mapOf("loop_upbeat" to "🎵 Upbeat", "loop_hiphop" to "🎵 Hip-hop", "loop_lofi" to "🎵 Lo-fi", "own" to "📁 Mera gaana", "none" to "🔇 Bina music")
        col.addView(UiKit.label(this, "🎶 Music (beat-sync isi ki beat pe)").apply { setPadding(0, dp(10), 0, dp(4)) })
        val cur = p.music
        col.addView(chipRow(music.map { m -> (if (m == null) "Auto" else musicLabel[m] ?: m) to (m == cur || (m == "own" && (cur?.startsWith("content:") == true || cur?.startsWith("file:") == true))) }) { i ->
            when (val m = music[i]) { "own" -> pickMusic(); else -> { st.params = p.copy(music = m, musicIndex = 0); st.save(); render() } } })
        col.addView(UiKit.toggleRow(this, "🐢", "Slow motion", "Action wale shots 0.5x", p.slowMo) { on -> st.params = st.params.copy(slowMo = on); st.save() })
        col.addView(UiKit.toggleRow(this, "💬", "Captions", "${(MPlan.CAPTION_Y * 100).roundToInt()}% height, face/top pe kabhi nahi (bolne wali video mein)", p.captions ?: MRecipes.of(p.type).captions) { on -> st.params = st.params.copy(captions = on); st.save() })
        col.addView(UiKit.toggleRow(this, "🖥", "1080p export", "Default 1080p (phone pe fail ho to khud 720p)", p.hd) { on -> st.params = st.params.copy(hd = on); st.save() })
        col.addView(UiKit.toggleRow(this, "⚡", "Fast mode", "Kam frames dekhe — jaldi, thoda kam accurate", p.fast) { on -> st.params = st.params.copy(fast = on); st.save() })
        return col
    }

    fun progressPanel(): View = UiKit.box(this).apply {
        val job = MultiJob
        addView(UiKit.label(context, if (job.phase == MultiJob.Phase.ANALYZING) "🔍 Scenes dekh rahi hoon…" else "🎬 Video bana rahi hoon…"))
        addView(ProgressBar(context, null, android.R.attr.progressBarStyleHorizontal).apply { max = 100; progress = (job.progress * 100).toInt(); layoutParams = LinearLayout.LayoutParams(-1, dp(14)).apply { topMargin = dp(8); bottomMargin = dp(6) } }.also { progBar = it })
        addView(UiKit.text(context, progressLine(), 14f).also { progText = it })
        addView(UiKit.helper(context, "App band karo to bhi chalega (notification mein %). Cancel karo to jo clips ho chuke wo yaad rahenge."))
        addView(UiKit.secondary(context, "✋ Cancel") { MultiFlow.cancel(this@MultiEditActivity) })
    }

    fun resultCard(out: String, msg: String): View = UiKit.box(this, ok = true).apply {
        addView(UiKit.label(context, "✅ Video ready"))
        addView(UiKit.text(context, msg, 14f))
        if (!offline) {
            val vv = VideoView(context).apply { layoutParams = LinearLayout.LayoutParams(-1, dp(360)).apply { topMargin = dp(8) } }
            try { vv.setVideoURI(Uri.parse(out)); vv.setOnPreparedListener { it.isLooping = true; vv.start() } } catch (_: Exception) {}
            addView(vv)
        }
        val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        row.addView(UiKit.secondary(context, "📤 Share") { share() }.apply { layoutParams = LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = dp(6) } })
        row.addView(UiKit.secondary(context, "🎬 Meri Videos") { startActivity(Intent(context, PowerActivity::class.java).putExtra(PowerActivity.EXTRA_SCREEN, PowerActivity.S_VIDEOS)) }.apply { layoutParams = LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(6) } })
        addView(row)
        addView(UiKit.helper(context, "Badlaav bolo: \"music badal\", \"zyada fast cuts\", \"slow motion daal\", \"captions hata\", \"colour warm kar\" — main dobara bana dungi."))
    }

    fun scenesGrid(): View {
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val all = MultiJob.scenes()
        val order = MultiStore.order
        val list = if (order.isNotEmpty()) order.mapNotNull { k -> all.firstOrNull { it.key == k } } + all.filter { it.key !in order }.sortedByDescending { it.score }
                   else all.sortedByDescending { it.score }
        val dup = MultiJob.analyses.values.sumOf { it.segs.size } - all.size
        col.addView(UiKit.section(this, "4. Best scenes (${all.size - MultiStore.rejected.count { k -> all.any { it.key == k } }} rakhe)"))
        col.addView(UiKit.helper(this, "Sabse achhe upar. ✅ rakho / ❌ hatao, ⬆⬇ se order badlo (tab wahi order use hoga).${if (dup > 0) " $dup duplicate scenes khud hata diye." else ""}"))
        val clipById = MultiStore.clips.associateBy { it.id }
        for ((i, s) in list.take(40).withIndex()) {
            val cl = clipById[s.clip] ?: continue
            val rejected = s.key in MultiStore.rejected
            val card = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dp(8), dp(8), dp(8), dp(8))
                background = UiKit.bg(context, if (rejected) UiKit.SURFACE else UiKit.SURFACE2, 14, if (rejected) UiKit.STROKE else Color.parseColor("#04717F"), 1f)
                layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) }; alpha = if (rejected) 0.5f else 1f }
            card.addView(thumbView("${s.clip}:${s.peakMs}", cl, s.peakMs, 84, 112, MRefStyle.fmtS(s.len)))
            val info = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; layoutParams = LinearLayout.LayoutParams(0, -2, 1f) }
            val stars = "★".repeat((s.score.coerceIn(0f, 3.5f) / 0.7f).roundToInt().coerceIn(1, 5))
            info.addView(UiKit.text(this, "#${i + 1} · Clip ${cl.id + 1} · ${MRefStyle.fmtS(s.s)}–${MRefStyle.fmtS(s.e)}", 14f, UiKit.TEXT, bold = true))
            info.addView(UiKit.text(this, "$stars  ${s.why()}", 13f, Color.parseColor("#FCC565")))
            card.addView(info)
            val btns = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            fun b(t: String, on: () -> Unit) = TextView(this).apply { text = t; textSize = 18f; setPadding(dp(10), dp(4), dp(10), dp(4)); setOnClickListener { on() } }
            btns.addView(b(if (rejected) "✅" else "❌") { if (rejected) MultiStore.rejected.remove(s.key) else MultiStore.rejected.add(s.key); MultiStore.save(); render() })
            btns.addView(b("⬆") { move(list, i, -1) }); btns.addView(b("⬇") { move(list, i, 1) })
            card.addView(btns)
            col.addView(card)
        }
        if (list.size > 40) col.addView(UiKit.helper(this, "+${list.size - 40} aur scenes (kam score)"))
        return col
    }

    private fun move(list: List<MSeg>, i: Int, d: Int) {
        val keys = list.map { it.key }.toMutableList(); val j = i + d
        if (j !in keys.indices) return
        val t = keys[i]; keys[i] = keys[j]; keys[j] = t
        MultiStore.order = keys; MultiStore.save(); render()
    }
}
