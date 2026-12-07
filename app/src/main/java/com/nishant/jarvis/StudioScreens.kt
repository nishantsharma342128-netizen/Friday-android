package com.nishant.jarvis

import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import kotlin.concurrent.thread

/** v1.22 FRIDAY Creator Studio screens: home, video pack, Insta pack, content calendar, comment reply helper. */
internal object StudioUi {
    val main = Handler(Looper.getMainLooper())
    fun init(a: Activity) { Prefs.init(a); McuStore.init(a); StudioStore.init(a) }
    fun copy(a: Context, label: String, text: String) {
        try { (a.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText(label, text)) } catch (_: Exception) {}
        Toast.makeText(a, "$label copy ho gaya 📋", Toast.LENGTH_SHORT).show()
    }
    fun share(a: Activity, text: String) { try { a.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), "Share")) } catch (_: Exception) {} }
    /** A titled block with the text and a copy button (FRIDAY never posts — copy/share only). */
    fun block(a: Activity, title: String, text: String, mono: Boolean = false): View = UiKit.box(a).apply {
        val head = LinearLayout(a).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        head.addView(UiKit.text(a, title, 14f, UiKit.ACCENT, bold = true), LinearLayout.LayoutParams(0, -2, 1f))
        head.addView(UiKit.chip(a, "📋 Copy").apply { isClickable = true; contentDescription = "Copy $title"; setOnClickListener { copy(a, title, text) } })
        addView(head)
        addView(UiKit.text(a, text, if (mono) 14f else 15f, UiKit.TEXT).apply { setTextIsSelectable(true); setPadding(0, UiKit.dp(a, 6), 0, 0); if (mono) typeface = android.graphics.Typeface.MONOSPACE })
    }
    fun honesty(a: Activity) = UiKit.box(a, warn = true).apply {
        addView(UiKit.text(a, "Sach: Friday khud kuch post/upload nahi karti — sirf Copy / Share button. Views, followers, watch time jaisa data yahan nahi dikhta (uske liye tumhara YouTube/Insta login chahiye) — YouTube Studio / Instagram Insights mein dekho. Trends = free public signals, guaranteed viral nahi.", 13.5f, UiKit.TEXT))
    }
    fun channelChips(a: Activity, chs: List<StudioChannels.Channel>, sel: String, onPick: (String) -> Unit): View =
        UiKit.chips(a, chs.map { c -> UiKit.chip(a, (if (c.id == sel) "✓ " else "") + (if (c.platform == StudioChannels.Platform.INSTAGRAM) "📸 " else if (c.face) "🎥 " else "🖥️ ") + c.handle + if (c.platform == StudioChannels.Platform.YOUTUBE) (if (c.face) " face" else " faceless") else "",
            if (c.id == sel) UiKit.ChipKind.WARN else UiKit.ChipKind.NORMAL).apply { isClickable = true; setOnClickListener { onPick(c.id) } } })
    fun bar(a: Activity, title: String) = UiKit.appBar(a, title, { a.finish() })
}

class FridayStudioActivity : Activity() {
    private var trends: List<TrendRadar.Item> = emptyList(); private var trendNote = ""   // v1.59
    lateinit var body: LinearLayout; private set
    var ideas: List<StudioIdeas.Idea> = emptyList()
    var note: String = ""
    override fun onCreate(b: Bundle?) {
        super.onCreate(b); StudioUi.init(this)
        val (root, c, f) = UiKit.screen(this); setContentView(root); Perms.applyInsets(root)
        c.addView(StudioUi.bar(this, "🎬 Friday Creator Studio"))
        body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }; c.addView(body)
        f.addView(UiKit.primary(this, "🎬 Video pack banao") { startActivity(Intent(this, VideoPackActivity::class.java)) })
        f.addView(UiKit.ghost(this, "🎞️ Video Editor (1 ya 10 videos)") { startActivity(Intent(this, VideoHubActivity::class.java)) })   // v1.33: one editor entry
        trends = try { TrendNet.cached(this) } catch (_: Exception) { emptyList() }
        ideas = StudioIdeas.ideas(try { McuStore.profile().interests(System.currentTimeMillis(), 5).map { it.first } } catch (_: Exception) { emptyList() },
            emptyList(), avoid = StudioStore.calendar.map { it.topic }, n = 6, seed = (System.currentTimeMillis() / 86_400_000L).toInt())
        note = "Local ideas (net se fresh signals la rahi hoon…)"
        render()
        if (intent?.getBooleanExtra("offline", false) != true) refresh(false)
    }
    override fun onResume() { super.onResume(); if (::body.isInitialized) try { render() } catch (_: Throwable) {} }   // v1.60: connect status after Google sign-in
    fun refresh(force: Boolean) {
        thread(name = "studio-signals") {
            val r = try { StudioNet.ideas(this, force) } catch (_: Exception) { null }
            val reel = try { ReelIdeaNet.today(this, force).map { ReelIdeas.toStudio(it) } } catch (_: Exception) { emptyList() }   // v1.59 idea engine
            val tr = try { TrendNet.items(this, force) } catch (_: Exception) { null }                                                // v1.59 trend radar
            StudioUi.main.post {
                if (isFinishing) return@post
                if (tr != null) { trends = tr.items; trendNote = if (tr.notes.isEmpty()) "" else tr.notes.joinToString(" · ") }
                if (r != null) { ideas = reel + r.first.filter { i -> reel.none { StudioIdeas.similar(it.topic, i.topic) } }.take(3); note = "Signals: ${r.second.uploads.size} purane uploads (repeat nahi), ${r.second.news.size} tech news, ${r.second.trends.size} Google Trends" + if (r.second.notes.isNotEmpty()) " · ${r.second.notes.joinToString(", ")}" else "" }
                else note = "Net nahi mila — local ideas dikha rahi hoon."
                render()
            }
        }
    }
    fun render() {
        val c = body; c.removeAllViews()
        c.addView(UiKit.helper(this, "Boss, ye Friday ka content desk hai: 3 channels ke ideas, ek tap video pack, Insta carousel, calendar aur comment replies. Titles/description/caption English mein, script Hinglish mein."))
        c.addView(UiKit.section(this, "Mere channels"))
        for (ch in StudioStore.channels) c.addView(UiKit.valueRow(this, if (ch.platform == StudioChannels.Platform.INSTAGRAM) "📸" else if (ch.face) "🎥" else "🖥️", ch.label, "${ch.niche} · ${ch.tone}", "Edit") { editChannel(ch) })
        c.addView(UiKit.section(this, "Aaj ke ideas"))
        c.addView(UiKit.helper(this, note))
        for (i in ideas) {
            val box = UiKit.box(this)
            box.addView(UiKit.text(this, i.hook.ifBlank { i.topic }, 16f, UiKit.TEXT, bold = true))   // v1.59: reel ideas lead with the hook
            box.addView(UiKit.text(this, "${i.angle}", 13.5f, UiKit.DIM))
            box.addView(UiKit.chips(this, listOf(UiKit.chip(this, "📍 ${i.source}", UiKit.ChipKind.OK), UiKit.chip(this, i.format.name.lowercase().replaceFirstChar { it.uppercase() }),
                UiKit.chip(this, "🎬 Pack").apply { isClickable = true; setOnClickListener { startActivity(Intent(this@FridayStudioActivity, VideoPackActivity::class.java).putExtra("topic", i.topic).putExtra("channel", if (i.channelId == StudioChannels.INSTA) StudioChannels.FACE else i.channelId)) } },
                UiKit.chip(this, "📸 Insta").apply { isClickable = true; setOnClickListener { startActivity(Intent(this@FridayStudioActivity, InstaPackActivity::class.java).putExtra("topic", i.topic)) } },
                UiKit.chip(this, "📅 Plan").apply { isClickable = true; setOnClickListener { plan(i) } }))
            )
            c.addView(box)
        }
        c.addView(UiKit.secondary(this, "🔄 Fresh ideas (net se)") { note = "Refresh ho raha hai…"; render(); refresh(true) }.apply { layoutParams = UiKit.lp(this@FridayStudioActivity, 10) })
        // v1.59 trend radar (coding / AI, free sources, 3 h cache)
        c.addView(UiKit.section(this, "📈 Trend radar"))
        if (trends.isEmpty()) c.addView(UiKit.helper(this, "Coding + AI trends: GitHub, Hacker News, dev.to, tech news. Fresh ideas dabao."))
        for (t in trends.take(6)) {
            val box = UiKit.box(this)
            box.addView(UiKit.text(this, t.title, 15f, UiKit.TEXT, bold = true))
            box.addView(UiKit.text(this, t.why, 13f, UiKit.DIM))
            box.addView(UiKit.text(this, "Reel: " + t.angle, 13.5f, UiKit.TEXT))
            box.isClickable = true; box.setOnClickListener { startActivity(Intent(this, InstaPackActivity::class.java).putExtra("topic", t.title.substringBefore(':').take(60))) }
            c.addView(box)
        }
        if (trendNote.isNotBlank()) c.addView(UiKit.helper(this, trendNote))
        // v1.60 📅 Autopilot: YouTube + Instagram connect, "bina pooche", next posts (the Post Scheduler's queue, official APIs)
        c.addView(try { AutopilotUi.build(this, AutopilotUi.state(this), full = false) { render() } } catch (_: Throwable) { View(this) })
        c.addView(UiKit.section(this, "Tools"))
        c.addView(UiKit.valueRow(this, "📸", "Instagram pack", "Reel script, caption, 3 hashtag sets, carousel PNGs", "Kholo") { startActivity(Intent(this, InstaPackActivity::class.java)) })
        c.addView(UiKit.valueRow(this, "📅", "Content calendar", "Hafte ka plan → reminder; done = Mere baare mein", "Kholo") { startActivity(Intent(this, ContentCalendarActivity::class.java)) })
        c.addView(UiKit.valueRow(this, "💬", "Comment reply helper", "Comment paste → 3 reply drafts tumhari style mein", "Kholo") { startActivity(Intent(this, CommentReplyActivity::class.java)) })
        c.addView(UiKit.valueRow(this, "⏰", "Video reminder", VideoNudge.describe(McuStore.nudge) + if (McuStore.nudge.enabled) "" else " (band)", "Set") { startActivity(Intent(this, VideoReminderActivity::class.java)) })   // v1.33: moved here from MCU Team
        // v1.33: "Creator desk (purana)" hidden — superseded by this studio (old screen still opens by voice "creator desk" → here)
        c.addView(StudioUi.honesty(this))
    }
    private fun plan(i: StudioIdeas.Idea) {
        val tz = McuStore.tz; val today = StudioCalendar.dayKey(System.currentTimeMillis(), tz)
        val free = StudioCalendar.weekDays(today, tz).firstOrNull { d -> StudioStore.calendar.none { it.day == d } } ?: today
        val at = McuStore.nudge.atMin
        StudioStore.addPlan(free, at, i.channelId, i.topic, i.format)
        Toast.makeText(this, "📅 ${StudioCalendar.label(free, tz)} ${VideoNudge.hm(at)} pe plan ho gaya (reminder ON)", Toast.LENGTH_LONG).show()
    }
    private fun editChannel(ch: StudioChannels.Channel) {
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(UiKit.dp(this@FridayStudioActivity, 16), 0, UiKit.dp(this@FridayStudioActivity, 16), 0) }
        val niche = EditText(this).apply { hint = "Niche"; setText(ch.niche) }; val tone = EditText(this).apply { hint = "Tone"; setText(ch.tone) }
        val aud = EditText(this).apply { hint = "Audience"; setText(ch.audience) }; val cid = EditText(this).apply { hint = "YouTube channel id (UC…)"; setText(ch.channelId) }
        box.addView(niche); box.addView(tone); box.addView(aud); if (ch.platform == StudioChannels.Platform.YOUTUBE) box.addView(cid)
        AlertDialog.Builder(this).setTitle(ch.label).setView(box).setPositiveButton("Save") { _, _ ->
            val id = cid.text.toString().trim().takeIf { it.isEmpty() || Regex("^UC[0-9A-Za-z_-]{22}$").matches(it) } ?: ch.channelId
            StudioStore.channels = StudioStore.channels.map { if (it.id == ch.id) it.copy(niche = niche.text.toString().trim().ifBlank { ch.niche }.take(200), tone = tone.text.toString().trim().ifBlank { ch.tone }.take(200),
                audience = aud.text.toString().trim().ifBlank { ch.audience }.take(200), channelId = id) else it }
            render()
        }.setNegativeButton("Cancel", null).show()
    }
}

class VideoPackActivity : Activity() {
    lateinit var body: LinearLayout; private set
    var pack: StudioPacks.VideoPack? = null
    var short = true
    var channel = StudioChannels.FACE
    private lateinit var topic: EditText
    private var status = ""
    override fun onCreate(b: Bundle?) {
        super.onCreate(b); StudioUi.init(this)
        val (root, c, f) = UiKit.screen(this); setContentView(root); Perms.applyInsets(root)
        c.addView(StudioUi.bar(this, "🎬 Video pack"))
        channel = intent?.getStringExtra("channel")?.takeIf { it == StudioChannels.FACE || it == StudioChannels.FACELESS } ?: StudioChannels.FACE
        topic = UiKit.field(this, "Topic, jaise: Python list comprehension", intent?.getStringExtra("topic") ?: "")
        c.addView(topic)
        body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }; c.addView(body)
        f.addView(UiKit.primary(this, "⚡ Pack banao (free, turant)") { build() })
        if (topic.text.isNotBlank()) build() else render()
    }
    fun build() {
        val t = topic.text.toString().trim(); if (t.isBlank()) { Toast.makeText(this, "Pehle topic likho", Toast.LENGTH_SHORT).show(); return }
        pack = StudioPacks.videoPack(t, StudioChannels.byId(StudioStore.channels, channel), StudioStore.channels); status = ""; render()
        HomeCards.pack(t, channel)   // v1.24 chat card
    }
    fun render() {
        val c = body; c.removeAllViews()
        c.addView(StudioUi.channelChips(this, StudioStore.channels.filter { it.platform == StudioChannels.Platform.YOUTUBE }, channel) { channel = it; if (pack != null) build() else render() })
        val p = pack
        if (p == null) { c.addView(UiKit.helper(this, "Topic likho aur \"Pack banao\" dabao: hook, Hinglish script, 3 English titles, description, tags, hashtags, thumbnail text, pinned comment — Short aur long dono.")); c.addView(StudioUi.honesty(this)); return }
        c.addView(UiKit.chips(this, listOf(UiKit.chip(this, (if (short) "✓ " else "") + "Short (≤45s)", if (short) UiKit.ChipKind.WARN else UiKit.ChipKind.NORMAL).apply { isClickable = true; setOnClickListener { short = true; render() } },
            UiKit.chip(this, (if (!short) "✓ " else "") + "Long (6–8 min)", if (!short) UiKit.ChipKind.WARN else UiKit.ChipKind.NORMAL).apply { isClickable = true; setOnClickListener { short = false; render() } },
            UiKit.chip(this, if (p.ai) "✨ AI polished" else "⚡ Local (0 quota)", UiKit.ChipKind.OK))))
        if (status.isNotBlank()) c.addView(UiKit.helper(this, status))
        c.addView(StudioUi.block(this, "Hook (pehle 3 sec)", p.hook))
        c.addView(StudioUi.block(this, "Script — " + (if (short) p.shorts.name else p.long.name), p.script(short) + "\n\n💡 " + (if (short) p.shorts.note else p.long.note)))
        val best = CreatorCheck.bestTitle(p.titles, p.topic, short)   // v1.33 title score
        p.titles.forEachIndexed { i, t -> val sc = CreatorCheck.title(t, p.topic, short)
            c.addView(StudioUi.block(this, "Title ${i + 1} (English) · ${sc.points}/100 ${sc.stars}" + if (i == best) " · BEST" else "", if (short) "$t #shorts" else t))
            if (sc.tips.isNotEmpty()) c.addView(UiKit.helper(this, "💡 " + sc.tips.joinToString(" · "))) }
        c.addView(StudioUi.block(this, "Description (English)", p.description))
        c.addView(StudioUi.block(this, "Tags", p.tags.joinToString(", ")))
        val yt = CreatorCheck.youtube(p.hashtags, p.topic, short)   // v1.33 cleaned to YouTube's rules
        c.addView(StudioUi.block(this, "Hashtags (${yt.tags.size})", yt.tags.joinToString(" ")))
        c.addView(UiKit.helper(this, "ℹ️ " + yt.note))
        c.addView(StudioUi.block(this, "Thumbnail text", p.thumbText))
        c.addView(UiKit.secondary(this, "🖼️ Thumbnail image banao (free)") { thumb(p) }.apply { layoutParams = UiKit.lp(this@VideoPackActivity, 6) })
        c.addView(StudioUi.block(this, "Pinned comment", p.pinned))
        c.addView(UiKit.secondary(this, "✨ AI se polish (1 Gemini request)") { polish(p) }.apply { layoutParams = UiKit.lp(this@VideoPackActivity, 10) })
        c.addView(UiKit.secondary(this, "📋 Sab copy") { StudioUi.copy(this, "Video pack", p.allText(short)) }.apply { layoutParams = UiKit.lp(this@VideoPackActivity, 8) })
        c.addView(UiKit.secondary(this, "📤 Share") { StudioUi.share(this, p.allText(short)) }.apply { layoutParams = UiKit.lp(this@VideoPackActivity, 8) })
        c.addView(UiKit.secondary(this, "📅 Calendar mein daalo") { val tz = McuStore.tz; val d = StudioCalendar.dayKey(System.currentTimeMillis(), tz)
            StudioStore.addPlan(d, McuStore.nudge.atMin, channel, p.topic, if (short) StudioIdeas.Format.SHORT else StudioIdeas.Format.LONG); Toast.makeText(this, "Aaj ${VideoNudge.hm(McuStore.nudge.atMin)} pe plan + reminder", Toast.LENGTH_SHORT).show() }.apply { layoutParams = UiKit.lp(this@VideoPackActivity, 8) })
        c.addView(UiKit.secondary(this, "💾 Creator desk mein draft save") { saveDraft(p) }.apply { layoutParams = UiKit.lp(this@VideoPackActivity, 8) })
        c.addView(StudioUi.honesty(this))
    }
    private fun saveDraft(p: StudioPacks.VideoPack) {
        val dest = if (channel == StudioChannels.FACELESS) FridayDestination.YOUTUBE_FACELESS else FridayDestination.YOUTUBE_FACE
        val base = FridayCore.generate(p.topic, dest)
        FridayStore(this).addDraft(base.copy(title = (p.titles.first() + if (short) " #shorts" else "").take(100), description = p.description, tags = p.tags.joinToString(", "), hook = p.hook))
        Toast.makeText(this, "Draft Creator desk mein save", Toast.LENGTH_SHORT).show()
    }
    private fun polish(p: StudioPacks.VideoPack) {
        status = "✨ Gemini se polish ho raha hai (1 request)…"; render()
        thread(name = "pack-ai") { val (np, err) = StudioAi.polishVideo(p, StudioChannels.byId(StudioStore.channels, channel))
            StudioUi.main.post { if (isFinishing) return@post; pack = np; status = err ?: "✨ AI polish ho gaya (English rule check pass)."; render() } }
    }
    private fun thumb(p: StudioPacks.VideoPack) {
        status = "🖼️ Thumbnail background ban raha hai (free image server, 20–60 sec)… Text \"${p.thumbText}\" khud upar likhna (Canva/editor)."; render()
        thread(name = "thumb") {
            val msg = try { ImageGen.make(p.thumbPrompt) { }.let { "🖼️ Thumbnail image Gallery (Pictures/Friday) mein save. Upar text likho: ${p.thumbText}" } } catch (e: Exception) { "Image nahi bani: ${e.message ?: "server busy"}. Thodi der baad try karo." }
            StudioUi.main.post { if (isFinishing) return@post; status = msg; render() }
        }
    }
}

class InstaPackActivity : Activity() {
    lateinit var body: LinearLayout; private set
    var pack: StudioPacks.InstaPack? = null
    private lateinit var topic: EditText
    private var status = ""
    private var saved: List<android.net.Uri> = emptyList()   // v1.59 slides saved this session (for share)
    override fun onCreate(b: Bundle?) {
        super.onCreate(b); StudioUi.init(this)
        val (root, c, f) = UiKit.screen(this); setContentView(root); Perms.applyInsets(root)
        c.addView(StudioUi.bar(this, "📸 Instagram pack"))
        topic = UiKit.field(this, "Topic, jaise: CSS Flexbox", intent?.getStringExtra("topic") ?: ""); c.addView(topic)
        body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }; c.addView(body)
        f.addView(UiKit.primary(this, "⚡ Insta pack banao") { build() })
        if (topic.text.isNotBlank()) { build(); if (intent?.getBooleanExtra("carousel", false) == true) pack?.let { renderAll(it) } } else render()   // v1.59 "carousel bana" → slides saved
    }
    private fun insta() = StudioChannels.byId(StudioStore.channels, StudioChannels.INSTA)
    fun build() { val t = topic.text.toString().trim(); if (t.isBlank()) { Toast.makeText(this, "Pehle topic likho", Toast.LENGTH_SHORT).show(); return }; pack = StudioPacks.instaPack(t, insta()); status = ""; saved = emptyList(); render(); HomeCards.insta(t) }
    fun render() {
        val c = body; c.removeAllViews()
        val p = pack
        if (p == null) { c.addView(UiKit.helper(this, "Reel script, English caption, 3 hashtag sets, 5–8 carousel slides (tumhare teal/orange colours mein PNG), story ideas.")); c.addView(StudioUi.honesty(this)); return }
        if (status.isNotBlank()) c.addView(UiKit.helper(this, status))
        c.addView(UiKit.section(this, "Carousel (${p.slides.size} slides · 1080×1350)"))
        val img = ImageView(this).apply { adjustViewBounds = true; contentDescription = "Carousel slide 1" }
        try { img.setImageBitmap(Bitmap.createScaledBitmap(CarouselRender.render(p.slides.first(), p.slides.size, insta().handle), 540, 675, true)) } catch (_: Exception) {}
        c.addView(img, LinearLayout.LayoutParams(-1, -2).apply { topMargin = UiKit.dp(this@InstaPackActivity, 8) })
        c.addView(StudioUi.block(this, "Slides ka text", p.slides.joinToString("\n") { "${it.n}. ${it.title} — ${it.body}" }))
        if (saved.isNotEmpty()) c.addView(UiKit.primary(this, "📤 ${saved.size} slides share karo") { CarouselRender.share(this, saved) }.apply { layoutParams = UiKit.lp(this@InstaPackActivity, 6) })
        else c.addView(UiKit.secondary(this, "🖼️ Saari slides PNG banao (Pictures/Friday)") { renderAll(p) }.apply { layoutParams = UiKit.lp(this@InstaPackActivity, 6) })
        c.addView(StudioUi.block(this, "Reel script (Hinglish)", p.reel.joinToString("\n") { "[${it.time}] ${it.label}: ${it.line}" }))
        c.addView(StudioUi.block(this, "Caption (English)", p.caption))
        val ig = CreatorCheck.insta(p.hashtagSets, p.topic)   // v1.33: Instagram's 5-hashtag limit
        c.addView(StudioUi.block(this, "✅ Hashtags — best 5 (ye lagao)", ig.tags.joinToString(" ")))
        c.addView(UiKit.helper(this, "ℹ️ " + ig.note))
        CreatorCheck.captionFirstLine(p.caption).let { sc -> c.addView(UiKit.helper(this, "Caption hook: ${sc.points}/100 ${sc.stars}" + if (sc.tips.isNotEmpty()) " · 💡 " + sc.tips.joinToString(" · ") else " · pehli line sahi hai")) }
        p.hashtagSets.forEach { (k, v) -> c.addView(StudioUi.block(this, "Hashtags · $k", v.joinToString(" "))) }
        c.addView(StudioUi.block(this, "Story poll / question ideas", p.stories.joinToString("\n") { "• $it" }))
        c.addView(UiKit.box(this).apply { addView(UiKit.text(this@InstaPackActivity, "⏰ " + p.postingTime, 14f, UiKit.DIM)) })
        c.addView(UiKit.secondary(this, "✨ AI se polish (1 Gemini request)") { polish(p) }.apply { layoutParams = UiKit.lp(this@InstaPackActivity, 10) })
        c.addView(UiKit.secondary(this, "📋 Sab copy") { StudioUi.copy(this, "Insta pack", p.allText()) }.apply { layoutParams = UiKit.lp(this@InstaPackActivity, 8) })
        c.addView(UiKit.secondary(this, "📤 Share") { StudioUi.share(this, p.allText()) }.apply { layoutParams = UiKit.lp(this@InstaPackActivity, 8) })
        c.addView(StudioUi.honesty(this))
    }
    private fun renderAll(p: StudioPacks.InstaPack) {
        status = "🖼️ ${p.slides.size} slides ban rahi hain…"; render()
        thread(name = "carousel") { val got = try { CarouselRender.saveAllUris(this, p.slides, insta().handle, p.topic) } catch (_: Exception) { emptyList() }
            StudioUi.main.post { if (isFinishing) return@post; saved = got; status = if (got.isEmpty()) "PNG save nahi hui — storage check karo." else "✅ ${got.size} slides Gallery › Pictures/Friday mein. Share dabao → Instagram → ek carousel post."; render() } }
    }
    private fun polish(p: StudioPacks.InstaPack) {
        status = "✨ Gemini se polish ho raha hai (1 request)…"; render()
        thread(name = "insta-ai") { val (np, err) = StudioAi.polishInsta(p, insta())
            StudioUi.main.post { if (isFinishing) return@post; pack = np; status = err ?: "✨ AI polish ho gaya."; render() } }
    }
}

class ContentCalendarActivity : Activity() {
    lateinit var body: LinearLayout; private set
    var weekStart: String = ""
    override fun onCreate(b: Bundle?) {
        super.onCreate(b); StudioUi.init(this)
        val (root, c, f) = UiKit.screen(this); setContentView(root); Perms.applyInsets(root)
        c.addView(StudioUi.bar(this, "📅 Content calendar"))
        body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }; c.addView(body)
        weekStart = StudioCalendar.weekStart(System.currentTimeMillis(), McuStore.tz)
        f.addView(UiKit.primary(this, "✨ Khaali din ideas se bharo") { autoPlan() })
        render()
    }
    override fun onResume() { super.onResume(); if (::body.isInitialized) render() }
    fun render() {
        val c = body; c.removeAllViews(); val tz = McuStore.tz
        c.addView(UiKit.helper(this, "Har plan ka time aate hi Friday reminder bhejegi (v1.21 video reminder ke saath, quiet hours mein chup). ✅ Done dabane pe \"Mere baare mein\" mein video count hota hai aur us din ka nudge band."))
        val days = StudioCalendar.weekDays(weekStart, tz)
        c.addView(MainRow.row(this, listOf(UiKit.chip(this, "◀ Pichla").apply { isClickable = true; setOnClickListener { weekStart = StudioCalendar.dayKey(StudioCalendar.at(weekStart, 720, tz) - 7 * 86_400_000L, tz); render() } },
            UiKit.text(this, "${StudioCalendar.label(days.first(), tz)} – ${StudioCalendar.label(days.last(), tz)}", 15f, UiKit.TEXT, bold = true),
            UiKit.chip(this, "Agla ▶").apply { isClickable = true; setOnClickListener { weekStart = StudioCalendar.dayKey(StudioCalendar.at(weekStart, 720, tz) + 7 * 86_400_000L, tz); render() } })))
        val today = StudioCalendar.dayKey(System.currentTimeMillis(), tz)
        for ((d, items) in StudioCalendar.week(StudioStore.calendar, weekStart, tz)) {
            val box = UiKit.box(this, ok = d == today)
            val head = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
            head.addView(UiKit.text(this, (if (d == today) "📍 " else "") + StudioCalendar.label(d, tz), 15f, UiKit.ACCENT, bold = true), LinearLayout.LayoutParams(0, -2, 1f))
            head.addView(UiKit.chip(this, "＋ Add").apply { isClickable = true; contentDescription = "Add plan ${StudioCalendar.label(d, tz)}"; setOnClickListener { add(d) } })
            box.addView(head)
            if (items.isEmpty()) box.addView(UiKit.text(this, "— khaali —", 13.5f, UiKit.DIM))
            for (it in items) {
                val ch = StudioChannels.byId(StudioStore.channels, it.channelId)
                box.addView(UiKit.text(this, "${if (it.done) "✅" else "🎬"} ${VideoNudge.hm(it.timeMin)} · ${it.topic}", 15f, if (it.done) UiKit.DIM else UiKit.TEXT, bold = !it.done).apply { setPadding(0, UiKit.dp(this@ContentCalendarActivity, 6), 0, 0) })
                box.addView(UiKit.chips(this, listOf(UiKit.chip(this, ch.handle + " · " + it.format.name.lowercase()),
                    UiKit.chip(this, if (it.done) "Done ✓" else "✅ Done", if (it.done) UiKit.ChipKind.OK else UiKit.ChipKind.NORMAL).apply { isClickable = !it.done; setOnClickListener { _ -> StudioStore.markDone(it.id); render() } },
                    UiKit.chip(this, if (it.remind) "🔔 Reminder" else "🔕 Off").apply { isClickable = true; setOnClickListener { _ -> StudioStore.calendar = StudioStore.calendar.map { x -> if (x.id == it.id) x.copy(remind = !x.remind) else x }; render() } },
                    UiKit.chip(this, "🎬 Pack").apply { isClickable = true; setOnClickListener { _ -> startActivity(Intent(this@ContentCalendarActivity, if (it.channelId == StudioChannels.INSTA) InstaPackActivity::class.java else VideoPackActivity::class.java).putExtra("topic", it.topic).putExtra("channel", it.channelId)) } },
                    UiKit.chip(this, "✕").apply { isClickable = true; contentDescription = "Delete"; setOnClickListener { _ -> StudioStore.calendar = StudioStore.calendar.filterNot { x -> x.id == it.id }; render() } })))
            }
            c.addView(box)
        }
        c.addView(StudioUi.honesty(this))
    }
    private fun add(day: String) {
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(UiKit.dp(this@ContentCalendarActivity, 16), 0, UiKit.dp(this@ContentCalendarActivity, 16), 0) }
        val t = EditText(this).apply { hint = "Topic"; setText(StudioStore.lastIdeas.lines().firstOrNull() ?: "") }
        val time = EditText(this).apply { hint = "Time (19:00)"; setText(VideoNudge.hm(McuStore.nudge.atMin).let { _ -> "%02d:%02d".format(McuStore.nudge.atMin / 60, McuStore.nudge.atMin % 60) }); inputType = InputType.TYPE_CLASS_DATETIME }
        var ch = StudioChannels.FACE
        val chs = StudioStore.channels
        val pick = TextView(this).apply { text = "Channel: ${StudioChannels.byId(chs, ch).label} (tap to change)"; setPadding(0, 20, 0, 20) }
        pick.setOnClickListener { val i = (chs.indexOfFirst { it.id == ch } + 1) % chs.size; ch = chs[i].id; pick.text = "Channel: ${chs[i].label} (tap to change)" }
        box.addView(t); box.addView(time); box.addView(pick)
        AlertDialog.Builder(this).setTitle("Plan · ${StudioCalendar.label(day, McuStore.tz)}").setView(box).setPositiveButton("Save") { _, _ ->
            val topic = t.text.toString().trim(); if (topic.isBlank()) return@setPositiveButton
            val m = Regex("(\\d{1,2})[:.](\\d{2})").find(time.text.toString())?.let { (it.groupValues[1].toInt().coerceIn(0, 23)) * 60 + it.groupValues[2].toInt().coerceIn(0, 59) } ?: McuStore.nudge.atMin
            StudioStore.addPlan(day, m, ch, topic, if (ch == StudioChannels.INSTA) StudioIdeas.Format.REEL else StudioIdeas.Format.SHORT); render()
        }.setNegativeButton("Cancel", null).show()
    }
    private fun autoPlan() {
        val tz = McuStore.tz
        val cached = StudioStore.lastIdeas.lines().filter { it.isNotBlank() }
        val ideas = if (cached.isNotEmpty()) cached.map { StudioIdeas.Idea(it, "", "", StudioIdeas.Format.SHORT, StudioChannels.FACE) }
            else StudioIdeas.ideas(try { McuStore.profile().interests(System.currentTimeMillis(), 5).map { it.first } } catch (_: Exception) { emptyList() }, emptyList(), avoid = StudioStore.calendar.map { it.topic }, n = 7)
        val nd = McuStore.nudge
        val before = StudioStore.calendar.size
        StudioStore.calendar = StudioCalendar.autoPlan(StudioStore.calendar, ideas, weekStart, tz, nd.atMin, if (nd.enabled) nd.days else emptySet()) { StudioStore.newId() }
        Toast.makeText(this, "${StudioStore.calendar.size - before} din plan ho gaye", Toast.LENGTH_SHORT).show(); render()
    }
}

internal object MainRow {
    fun row(a: Activity, views: List<View>) = LinearLayout(a).apply {
        orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; layoutParams = UiKit.lp(a, 8)
        views.forEachIndexed { i, v -> addView(v, if (i == 1) LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = UiKit.dp(a, 8); marginEnd = UiKit.dp(a, 8) } else LinearLayout.LayoutParams(-2, -2)) }
        (getChildAt(1) as? TextView)?.gravity = Gravity.CENTER
    }
}

class CommentReplyActivity : Activity() {
    lateinit var body: LinearLayout; private set
    var drafts: List<String> = emptyList()
    private lateinit var input: EditText
    private var channel = StudioChannels.FACE
    private var status = ""
    override fun onCreate(b: Bundle?) {
        super.onCreate(b); StudioUi.init(this)
        val (root, c, f) = UiKit.screen(this); setContentView(root); Perms.applyInsets(root)
        c.addView(StudioUi.bar(this, "💬 Comment reply"))
        input = UiKit.field(this, "Comment yahan paste karo", intent?.getStringExtra("comment") ?: "").apply { isSingleLine = false; minLines = 3; inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE }
        c.addView(input)
        body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }; c.addView(body)
        f.addView(UiKit.primary(this, "⚡ 3 reply drafts") { build() })
        if (input.text.isNotBlank()) build() else render()
    }
    fun build() { val t = input.text.toString().trim(); if (t.isBlank()) return; drafts = StudioReplies.drafts(t, StudioChannels.byId(StudioStore.channels, channel)); status = "Type: ${StudioReplies.kind(t).name.lowercase()} · local drafts (0 quota)"; render() }
    fun render() {
        val c = body; c.removeAllViews()
        c.addView(StudioUi.channelChips(this, StudioStore.channels, channel) { channel = it; if (drafts.isNotEmpty()) build() else render() })
        if (status.isNotBlank()) c.addView(UiKit.helper(this, status))
        drafts.forEachIndexed { i, d -> c.addView(StudioUi.block(this, "Draft ${i + 1}", d)) }
        if (drafts.isNotEmpty()) c.addView(UiKit.secondary(this, "✨ AI drafts (1 Gemini request)") {
            val t = input.text.toString().trim(); status = "✨ Gemini se drafts…"; render()
            thread(name = "reply-ai") { val (l, err) = StudioAi.replies(t, StudioChannels.byId(StudioStore.channels, channel)); StudioUi.main.post { if (isFinishing) return@post; drafts = l; status = err ?: "✨ AI drafts ready"; render() } }
        }.apply { layoutParams = UiKit.lp(this@CommentReplyActivity, 10) })
        c.addView(UiKit.helper(this, "Copy karke YouTube / Instagram app mein khud reply karo — Friday khud reply post nahi karti.").apply { layoutParams = UiKit.lp(this@CommentReplyActivity, 10) })
    }
}
