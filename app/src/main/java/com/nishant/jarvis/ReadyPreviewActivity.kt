package com.nishant.jarvis

import android.app.Activity
import android.content.Intent
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * v1.35 full-screen preview of a READY wallpaper: the picture cropped exactly as the phone will show it, a fake clock + app icons on top
 * (tap 👁 to hide), drag to move the crop, then Home / Lock / Dono, Download (Pictures/JARVIS), ❤️ Favourite, Share. Source credit small at the bottom.
 */
class ReadyPreviewActivity : Activity() {
    companion object { const val EXTRA_ITEM = "ready_item" }
    lateinit var item: ReadyItem
    lateinit var pv: PreviewView
    private lateinit var status: TextView
    private lateinit var favBtn: TextView
    var full: File? = null
    private var busy = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState); Prefs.init(this)
        item = try { ReadyItem.fromJson(JSONObject(intent.getStringExtra(EXTRA_ITEM) ?: "{}")) } catch (_: Exception) { ReadyBundle.items().first() }
        val root = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        pv = PreviewView(this)
        root.addView(pv, FrameLayout.LayoutParams(-1, -1))
        // top bar
        val top = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(UiKit.dp(context, 10), UiKit.dp(context, 10), UiKit.dp(context, 10), 0) }
        top.addView(round("←") { finish() })
        top.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
        top.addView(round("👁") { pv.overlay = !pv.overlay; pv.invalidate() })
        top.addView(round("⟲") { pv.offX = 0f; pv.offY = 0f; pv.invalidate() }, LinearLayout.LayoutParams(UiKit.dp(this, 44), UiKit.dp(this, 44)).apply { leftMargin = UiKit.dp(this@ReadyPreviewActivity, 8) })
        root.addView(top, FrameLayout.LayoutParams(-1, -2, Gravity.TOP))
        // bottom panel
        val panel = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(UiKit.dp(context, 14), UiKit.dp(context, 10), UiKit.dp(context, 14), UiKit.dp(context, 14)); background = UiKit.bg(context, 0xE6051B21.toInt(), 22) }
        status = UiKit.text(this, "👆 Drag karke position set karo · 👁 = clock hatao", 13f, UiKit.DIM)
        panel.addView(status)
        val r1 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        listOf(WallTarget.HOME to "🏠 Home", WallTarget.LOCK to "🔒 Lock", WallTarget.BOTH to "📱 Dono").forEachIndexed { i, (t, l) ->
            r1.addView(btn(l, i == 2) { apply(t) }, LinearLayout.LayoutParams(0, UiKit.dp(this, 50), 1f).apply { if (i < 2) rightMargin = UiKit.dp(this@ReadyPreviewActivity, 8); topMargin = UiKit.dp(this@ReadyPreviewActivity, 8) })
        }
        panel.addView(r1)
        val r2 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        favBtn = btn(favLabel(), false) { toggleFav() }
        r2.addView(btn("⬇️ Download", false) { download() }, LinearLayout.LayoutParams(0, UiKit.dp(this, 46), 1f).apply { rightMargin = UiKit.dp(this@ReadyPreviewActivity, 8); topMargin = UiKit.dp(this@ReadyPreviewActivity, 8) })
        r2.addView(favBtn, LinearLayout.LayoutParams(0, UiKit.dp(this, 46), 1f).apply { rightMargin = UiKit.dp(this@ReadyPreviewActivity, 8); topMargin = UiKit.dp(this@ReadyPreviewActivity, 8) })
        r2.addView(btn("📤 Share", false) { share() }, LinearLayout.LayoutParams(0, UiKit.dp(this, 46), 1f).apply { topMargin = UiKit.dp(this@ReadyPreviewActivity, 8) })
        panel.addView(r2)
        panel.addView(TextView(this).apply { text = "© " + item.credit + ReadyRes.badge(item.w, item.h).let { b -> if (b.isBlank()) "" else " · $b ${item.w}x${item.h}" }; textSize = 10f; setTextColor(0x99FFFFFF.toInt()); setPadding(0, UiKit.dp(context, 8), 0, 0); maxLines = 2 })
        root.addView(panel, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM).apply { setMargins(UiKit.dp(this@ReadyPreviewActivity, 8), 0, UiKit.dp(this@ReadyPreviewActivity, 8), UiKit.dp(this@ReadyPreviewActivity, 8)) })
        setContentView(root); try { Perms.applyInsets(root) } catch (_: Throwable) {}
        // thumbnail first (instant), then the full picture
        ReadyThumbs.get(item.thumb)?.let { pv.bitmap = it }
        if (WallpaperActivity.autoLoad) load()
    }

    private fun favLabel() = if (ReadyFavs.has(ReadyStore.favs(this), item.id)) "❤️ Saved" else "🤍 Favourite"
    private fun round(s: String, onClick: () -> Unit) = TextView(this).apply {
        text = s; textSize = 18f; gravity = Gravity.CENTER; setTextColor(Color.WHITE); background = UiKit.bg(context, 0x99000000.toInt(), 22)
        layoutParams = LinearLayout.LayoutParams(UiKit.dp(context, 44), UiKit.dp(context, 44)); setOnClickListener { onClick() } }
    private fun btn(s: String, primary: Boolean, onClick: () -> Unit) = TextView(this).apply {
        text = s; textSize = 15f; gravity = Gravity.CENTER; typeface = Typeface.DEFAULT_BOLD
        setTextColor(if (primary) UiKit.ON_ACCENT else UiKit.TEXT); background = UiKit.bg(context, if (primary) UiKit.ACCENT else UiKit.SURFACE2, 14, if (primary) 0 else UiKit.STROKE2, if (primary) 0f else 1f)
        setOnClickListener { onClick() } }

    fun setStatus(s: String) { status.text = s; status.setTextColor(if (s.startsWith("✅") || s.startsWith("⬇️ Gallery")) UiKit.OK else UiKit.TEXT) }

    private fun load() {
        setStatus("⏳ HD wallpaper aa raha hai…")
        Thread {
            val f = try { ReadyApply.fetchFull(this, item) } catch (_: Exception) { null }
            val b = f?.let { decodeFor(it) }
            runOnUiThread { if (isFinishing) return@runOnUiThread
                if (b != null) { full = f; pv.bitmap = b; setStatus("👆 Drag karke position set karo · 👁 = clock hatao") } else setStatus("HD image nahi aayi (internet?). Thumbnail dikh raha hai; lagane pe dobara try karunga.") }
        }.start()
    }
    private fun decodeFor(f: File): Bitmap? {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }; BitmapFactory.decodeFile(f.absolutePath, o)
        var s = 1; while (o.outWidth / (s * 2) >= 1080 && o.outHeight / (s * 2) >= 1600) s *= 2
        return BitmapFactory.decodeFile(f.absolutePath, BitmapFactory.Options().apply { inSampleSize = s })
    }

    private fun apply(target: Int) {
        if (busy) return; busy = true
        setStatus("Laga raha hoon (${WallTarget.label(target)})…")
        val ox = pv.offX; val oy = pv.offY
        Thread {
            val r = ReadyApply.apply(this, item, target, ox, oy)
            runOnUiThread { busy = false; setStatus(r.second); try { Assistant.say(r.second.replace("✅ ", ""), log = true) } catch (_: Throwable) {} }
        }.start()
    }
    private fun download() {
        setStatus("⬇️ Save kar raha hoon…")
        Thread { val f = full ?: try { ReadyApply.fetchFull(this, item) } catch (_: Exception) { null }
            val m = if (f == null) "Download nahi hua (internet?)." else ReadyDownload.save(this, f, item.id)
            runOnUiThread { setStatus(m) } }.start()
    }
    private fun toggleFav() {
        val on = ReadyStore.toggleFav(this, item)
        favBtn.text = favLabel(); setStatus(if (on) "❤️ Favourites mein save. Auto-change mein \"Favourites\" chuno to yahi badalte rahenge." else "Favourites se hata diya.")
    }
    private fun share() {
        Thread { val f = full ?: try { ReadyApply.fetchFull(this, item) } catch (_: Exception) { null }
            runOnUiThread {
                if (f == null) { setStatus("Share ke liye image nahi aayi."); return@runOnUiThread }
                try {
                    val out = File(Creations.dir(this), "JARVIS_wall_" + ReadyApply.safe(item.id) + ".jpg"); if (!out.isFile) f.copyTo(out, true)
                    startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("image/jpeg").putExtra(Intent.EXTRA_STREAM, ShareProvider.uri(out))
                        .putExtra(Intent.EXTRA_TEXT, "Wallpaper via Friday · " + item.credit).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), "Wallpaper share karo"))
                } catch (e: Exception) { setStatus("Share nahi hua: ${e.message?.take(40)}") }
            } }.start()
    }

    /** The picture as the phone will crop it + a fake lock/home overlay. */
    class PreviewView(ctx: Context) : View(ctx) {
        var bitmap: Bitmap? = null; set(v) { field = v; invalidate() }
        var overlay = true
        var offX = 0f; var offY = 0f
        private val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
        private val clock = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; textAlign = Paint.Align.CENTER; typeface = Typeface.create("sans-serif-light", Typeface.NORMAL); setShadowLayer(8f, 0f, 2f, 0x88000000.toInt()) }
        private val small = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; textAlign = Paint.Align.CENTER; setShadowLayer(6f, 0f, 1f, 0x88000000.toInt()) }
        private val icon = Paint(Paint.ANTI_ALIAS_FLAG)
        private var lx = 0f; private var ly = 0f
        /** Fixed demo time so screenshots are stable; on the phone it is the real time. */
        var fixedTime: String? = null
        override fun onDraw(c: Canvas) {
            val b = bitmap
            if (b == null) { c.drawColor(0xFF051B21.toInt()); return }
            val r = ReadyCrop.rect(b.width, b.height, width, height, offX, offY)
            c.drawBitmap(b, Rect(r.left, r.top, r.right, r.bottom), RectF(0f, 0f, width.toFloat(), height.toFloat()), paint)
            if (!overlay) return
            val w = width.toFloat(); val h = height.toFloat(); val d = resources.displayMetrics.density
            clock.textSize = 64 * d; small.textSize = 15 * d
            val now = Date()
            c.drawText(fixedTime ?: SimpleDateFormat("h:mm", Locale.US).format(now), w / 2, h * 0.17f, clock)
            c.drawText(if (fixedTime != null) "Friday, 30 October" else SimpleDateFormat("EEEE, d MMMM", Locale.US).format(now), w / 2, h * 0.17f + 26 * d, small)
            // two rows of app icons + a dock
            val cols = 4; val s = 50 * d; val gap = (w - cols * s) / (cols + 1)
            val colors = intArrayOf(0xFF25D366.toInt(), 0xFFFF0000.toInt(), 0xFFE1306C.toInt(), 0xFF2AABEE.toInt(), 0xFF04717F.toInt(), 0xFFFA963D.toInt(), 0xFF4285F4.toInt(), 0xFFFDE500.toInt())
            for (row in 0..1) for (i in 0 until cols) {
                val x = gap + i * (s + gap); val y = h * 0.52f + row * (s + 34 * d)
                icon.color = colors[(row * cols + i) % colors.size]; icon.alpha = 235
                c.drawRoundRect(RectF(x, y, x + s, y + s), 14 * d, 14 * d, icon)
                small.textSize = 11 * d; c.drawText(listOf("WhatsApp", "YouTube", "Insta", "Telegram", "Friday", "Friday", "Chrome", "Notes")[row * cols + i], x + s / 2, y + s + 15 * d, small)
            }
            icon.color = 0x55FFFFFF; c.drawRoundRect(RectF(gap / 2, h * 0.79f, w - gap / 2, h * 0.79f + s + 20 * d), 26 * d, 26 * d, icon)
        }
        override fun onTouchEvent(e: MotionEvent): Boolean {
            val b = bitmap ?: return true
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> { lx = e.x; ly = e.y }
                MotionEvent.ACTION_MOVE -> {
                    val r = ReadyCrop.rect(b.width, b.height, width, height, 0f, 0f)
                    val scale = r.width.toFloat() / width.coerceAtLeast(1)
                    offX = ReadyCrop.drag(offX, (e.x - lx) * scale, width, b.width - r.width)
                    offY = ReadyCrop.drag(offY, (e.y - ly) * scale, height, b.height - r.height)
                    lx = e.x; ly = e.y; invalidate()
                }
                MotionEvent.ACTION_UP -> performClick()
            }
            return true
        }
        override fun performClick(): Boolean { super.performClick(); return true }
    }
}
