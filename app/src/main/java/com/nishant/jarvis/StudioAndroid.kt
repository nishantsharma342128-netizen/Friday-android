package com.nishant.jarvis

import android.content.ContentValues
import android.content.Context
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import java.io.File
import java.util.UUID

/** v1.22 FRIDAY Creator Studio — Android glue: store, free RSS fetch with cache, one-call AI polish, carousel PNG renderer. */
object StudioStore {
    private var sp: SharedPreferences? = null
    private var dir: File? = null
    fun init(ctx: Context) { if (sp != null) return; sp = ctx.applicationContext.getSharedPreferences("friday_studio", Context.MODE_PRIVATE); dir = File(ctx.applicationContext.filesDir, "friday_studio").apply { mkdirs() } }
    fun reinit(ctx: Context) { sp = null; init(ctx) }
    private fun s(k: String) = sp?.getString(k, null)
    private fun put(k: String, v: String) { sp?.edit()?.putString(k, v)?.apply() }

    var channels: List<StudioChannels.Channel>
        get() = StudioChannels.decode(s("channels"))
        set(v) = put("channels", StudioChannels.encode(v))
    var calendar: List<StudioCalendar.Item>
        get() = StudioCalendar.decode(s("calendar"))
        set(v) = put("calendar", StudioCalendar.encode(v))
    var lastIdeas: String
        get() = s("ideas") ?: ""
        set(v) = put("ideas", v)

    fun newId() = UUID.randomUUID().toString().take(8)
    fun addPlan(day: String, minute: Int, channelId: String, topic: String, f: StudioIdeas.Format): StudioCalendar.Item {
        val it = StudioCalendar.Item(newId(), day, minute, channelId, topic.take(120), f)
        calendar = StudioCalendar.prune(calendar + it, System.currentTimeMillis(), McuStore.tz); return it
    }
    /** Mark done → v1.21 profile learning + video reminder state (FRIDAY stops nudging for today). */
    fun markDone(id: String) {
        val item = calendar.firstOrNull { it.id == id } ?: return
        calendar = StudioCalendar.markDone(calendar, id)
        try { McuStore.markVideoDone(item.topic) } catch (_: Exception) {}
    }
    fun todayTopic(now: Long = System.currentTimeMillis()): String? = try { StudioCalendar.todayPlan(calendar, now, McuStore.tz)?.topic } catch (_: Exception) { null }

    // ---- cache files (RSS, packs)
    fun cacheFile(name: String) = dir?.let { File(it, name) }
    fun cached(name: String, maxAgeMs: Long): String? = cacheFile(name)?.takeIf { it.exists() && System.currentTimeMillis() - it.lastModified() < maxAgeMs }?.readText()
    fun anyCached(name: String): String? = cacheFile(name)?.takeIf { it.exists() }?.readText()
    fun save(name: String, text: String) { try { cacheFile(name)?.writeText(text) } catch (_: Exception) {} }
}

/** Free signals with a 6 h cache (no key, no login). Failures → empty list + an honest note. */
object StudioNet {
    data class Signals(val uploads: List<StudioRss.Upload>, val trends: List<StudioRss.Trend>, val news: List<StudioRss.News>, val notes: List<String>)
    private const val AGE = 6 * 3_600_000L
    private fun fetch(name: String, url: String, force: Boolean): String? {
        if (!force) StudioStore.cached(name, AGE)?.let { return it }
        return try { Net.get(url).also { if (it.contains("<")) StudioStore.save(name, it) } } catch (_: Exception) { StudioStore.anyCached(name) }
    }
    /** Blocking. */
    fun signals(force: Boolean = false): Signals {
        val notes = ArrayList<String>()
        val uploads = ArrayList<StudioRss.Upload>()
        for (c in StudioStore.channels.filter { it.platform == StudioChannels.Platform.YOUTUBE && it.channelId.isNotBlank() }) {
            val x = fetch("yt_${c.id}.xml", StudioRss.ytFeedUrl(c.channelId), force)
            if (x == null) notes.add("${c.handle} feed nahi mila") else uploads += try { StudioRss.youtube(x) } catch (_: Exception) { emptyList() }
        }
        val tr = fetch("trends.xml", StudioRss.TRENDS_URL, force)?.let { try { StudioRss.trends(it) } catch (_: Exception) { null } } ?: run { notes.add("Google Trends nahi mila"); emptyList() }
        val nw = fetch("news.xml", StudioRss.NEWS_URL, force)?.let { try { StudioRss.news(it) } catch (_: Exception) { null } } ?: run { notes.add("Tech news nahi mili"); emptyList() }
        return Signals(uploads, tr, nw, notes)
    }
    /** Ideas from profile + signals + v1.6 clues + calendar (avoids uploaded and planned topics). Blocking. */
    fun ideas(ctx: Context, force: Boolean = false, n: Int = 6): Pair<List<StudioIdeas.Idea>, Signals> {
        val sig = signals(force)
        val now = System.currentTimeMillis()
        val interests = try { McuStore.profile().interests(now, 5).map { it.first } } catch (_: Exception) { emptyList() }
        val clues = try { FridayStore(ctx).clues().filter { FridayCore.isRecent(it, now) }.map { it.topic } } catch (_: Exception) { emptyList() }
        val planned = StudioStore.calendar.map { it.topic }
        val ideas = StudioIdeas.ideas(interests, sig.uploads.map { it.title }, sig.trends, sig.news, clues, planned, n, (now / 86_400_000L).toInt())
        StudioStore.lastIdeas = ideas.joinToString("\n") { it.topic }
        return ideas to sig
    }
}

/** ONE Gemini call per pack (quota-friendly), merged with the local pack; any failure keeps the local pack + Hinglish reason. */
object StudioAi {
    private const val SYS = "You are Karen, a careful YouTube/Instagram content assistant. Follow the JSON format exactly. Never invent analytics."
    fun polishVideo(p: StudioPacks.VideoPack, ch: StudioChannels.Channel): Pair<StudioPacks.VideoPack, String?> = try {
        StudioPacks.mergeVideo(p, com.nishant.jarvis.os.KarenAi.raw("studioandroid", SYS, StudioPacks.aiPrompt(p.topic, ch, false), Gemini.CHAT_MODELS, 1400, 0.6, null)) to null
    } catch (e: NetError) { p to GeminiErr.hinglish(e) } catch (e: Exception) { p to "AI polish nahi hua, local pack ready hai." }
    fun polishInsta(p: StudioPacks.InstaPack, ch: StudioChannels.Channel): Pair<StudioPacks.InstaPack, String?> = try {
        StudioPacks.mergeInsta(p, com.nishant.jarvis.os.KarenAi.raw("studioandroid", SYS, StudioPacks.aiPrompt(p.topic, ch, true), Gemini.CHAT_MODELS, 1400, 0.6, null)) to null
    } catch (e: NetError) { p to GeminiErr.hinglish(e) } catch (e: Exception) { p to "AI polish nahi hua, local pack ready hai." }
    fun replies(comment: String, ch: StudioChannels.Channel): Pair<List<String>, String?> {
        val local = StudioReplies.drafts(comment, ch)
        return try { StudioReplies.mergeAi(local, com.nishant.jarvis.os.KarenAi.raw("studioandroid", SYS, StudioReplies.aiPrompt(comment, ch), Gemini.CHAT_MODELS, 600, 0.7, null)) to null }
        catch (e: NetError) { local to GeminiErr.hinglish(e) } catch (e: Exception) { local to "AI drafts nahi bane, local drafts dikha rahi hoon." }
    }
}

/** 1080×1350 carousel slides in his palette (teal #0A343F / #04717F, orange #FA963D, yellow #FCC565). */
object CarouselRender {
    const val W = 1080; const val H = 1350
    val TEAL_DARK = Color.rgb(0x0A, 0x34, 0x3F); val TEAL = Color.rgb(0x04, 0x71, 0x7F); val ORANGE = Color.rgb(0xFA, 0x96, 0x3D); val YELLOW = Color.rgb(0xFC, 0xC5, 0x65)

    private fun layout(text: String, paint: TextPaint, width: Int): StaticLayout =
        StaticLayout.Builder.obtain(text, 0, text.length, paint, width).setAlignment(Layout.Alignment.ALIGN_NORMAL).setLineSpacing(0f, 1.12f).build()

    /** v1.59 slide design (design floor): solid teal ground, one yellow rule, big readable type, no fake phone art, no emoji icons. */
    val YELLOW_HI = Color.rgb(0xFD, 0xE5, 0x00)
    fun render(s: StudioPacks.Slide, total: Int, handle: String): Bitmap {
        val bmp = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val cta = s.kind == StudioPacks.SlideKind.CTA
        val cover = s.kind == StudioPacks.SlideKind.COVER
        val ink = if (cta) TEAL_DARK else Color.WHITE
        c.drawColor(if (cta) ORANGE else TEAL_DARK)
        val bold = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        val m = 96f
        // header: handle left, n/total right
        val head = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = if (cta) TEAL_DARK else YELLOW; textSize = 38f; typeface = bold }
        c.drawText(handle, m, 140f, head)
        c.drawText("${s.n}/$total", W - m - head.measureText("${s.n}/$total"), 140f, head)
        // body block
        val titleP = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = ink; textSize = if (cover) 118f else if (cta) 104f else 88f; typeface = bold }
        val tl = layout(s.title, titleP, (W - 2 * m).toInt())
        val code = s.kind == StudioPacks.SlideKind.CODE
        val bodyP = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = when { code -> YELLOW_HI; cta -> TEAL_DARK; cover -> YELLOW; else -> Color.argb(235, 255, 255, 255) }
            textSize = if (code) 54f else 60f; typeface = if (code) Typeface.MONOSPACE else Typeface.DEFAULT }
        val bl = layout(s.body, bodyP, (W - 2 * m - if (code) 80f else 0f).toInt())
        val gap = 56f
        val blockH = tl.height + gap + bl.height + (if (code) 80f else 0f)
        val top = if (cover) 330f else maxOf(230f, 200f + ((H - 170f - 200f) - blockH) / 2f)
        // the one accent: a short yellow rule above the title (orange-on-teal on the CTA)
        val rule = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = if (cta) TEAL_DARK else YELLOW_HI }
        c.drawRect(m, top - 48f, m + 120f, top - 36f, rule)
        c.save(); c.translate(m, top); tl.draw(c); c.restore()
        val y = top + tl.height + gap
        if (code) {
            val box = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = TEAL }
            c.drawRoundRect(RectF(m, y, W - m, y + bl.height + 80f), 28f, 28f, box)
            c.save(); c.translate(m + 40f, y + 40f); bl.draw(c); c.restore()
        } else { c.save(); c.translate(m, y); bl.draw(c); c.restore() }
        if (cover) {
            val tag = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = ORANGE; textSize = 48f; typeface = bold }
            c.drawText("No laptop needed", m, H - 230f, tag)
        }
        // footer: thin line + where to go next (text arrow, not an emoji)
        val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = if (cta) Color.argb(90, 10, 52, 63) else Color.argb(70, 255, 255, 255) }
        c.drawRect(m, H - 150f, W - m, H - 148f, line)
        val foot = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = if (cta) TEAL_DARK else ORANGE; textSize = 42f; typeface = bold }
        val sw = if (s.n < total) "Swipe →" else "Save it for later"
        c.drawText(sw, W - m - foot.measureText(sw), H - 80f, foot)
        return bmp
    }

    /** v1.59: saves every slide and returns the content uris (for one-tap share to Instagram). */
    fun saveAllUris(ctx: Context, slides: List<StudioPacks.Slide>, handle: String, base: String): List<android.net.Uri> {
        val out = ArrayList<android.net.Uri>()
        val stamp = System.currentTimeMillis() / 1000
        for (s in slides) {
            val bmp = render(s, slides.size, handle)
            val name = "carousel_${base.take(24).replace(Regex("[^A-Za-z0-9]+"), "_")}_${stamp}_${s.n}.png"
            try {
                if (Build.VERSION.SDK_INT >= 29) {
                    val cv = ContentValues().apply { put(MediaStore.Images.Media.DISPLAY_NAME, name); put(MediaStore.Images.Media.MIME_TYPE, "image/png"); put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/Karen") }
                    val uri = ctx.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, cv) ?: continue
                    ctx.contentResolver.openOutputStream(uri)?.use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
                    out.add(uri)
                } else {
                    val d = File(ctx.getExternalFilesDir(Environment.DIRECTORY_PICTURES), "Karen").apply { mkdirs() }
                    val f = File(d, name); f.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
                    out.add(android.net.Uri.fromFile(f))
                }
            } catch (_: Exception) {}
            bmp.recycle()
        }
        return out
    }

    /** Share sheet with all slides (Instagram shows them as one carousel post). */
    fun share(ctx: Context, uris: List<android.net.Uri>) {
        val list = uris.filter { it.scheme == "content" }
        if (list.isEmpty()) return
        val i = android.content.Intent(android.content.Intent.ACTION_SEND_MULTIPLE).setType("image/png")
            .putParcelableArrayListExtra(android.content.Intent.EXTRA_STREAM, ArrayList(list)).addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
        try { ctx.startActivity(android.content.Intent.createChooser(i, "Carousel share").addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (_: Exception) {}
    }

    /** Saves every slide to Pictures/JARVIS (MediaStore on 29+). Returns saved display names. */
    fun saveAll(ctx: Context, slides: List<StudioPacks.Slide>, handle: String, base: String): List<String> {
        val out = ArrayList<String>()
        val stamp = System.currentTimeMillis() / 1000
        for (s in slides) {
            val bmp = render(s, slides.size, handle)
            val name = "carousel_${base.take(24).replace(Regex("[^A-Za-z0-9]+"), "_")}_${stamp}_${s.n}.png"
            try {
                if (Build.VERSION.SDK_INT >= 29) {
                    val cv = ContentValues().apply { put(MediaStore.Images.Media.DISPLAY_NAME, name); put(MediaStore.Images.Media.MIME_TYPE, "image/png"); put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/Karen") }
                    val uri = ctx.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, cv) ?: continue
                    ctx.contentResolver.openOutputStream(uri)?.use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
                } else {
                    val d = File(ctx.getExternalFilesDir(Environment.DIRECTORY_PICTURES), "Karen").apply { mkdirs() }
                    File(d, name).outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
                }
                out.add(name)
            } catch (_: Exception) {}
            bmp.recycle()
        }
        return out
    }
}
