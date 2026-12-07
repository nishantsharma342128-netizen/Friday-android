package com.nishant.jarvis

import android.app.Activity
import android.app.KeyguardManager
import android.app.UiModeManager
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView

/**
 * v1.58 — his Nov 2 5:37 AM ask: "music wali alag screen … jaise hi mai bolu 'ye song play kar' wo us screen mai open ho
 * jahan mai music play, next, back kar saku aur bich mai song ka icon aaye … abhi bs chat mai music aata hai, wo nahi aayega,
 * real ek screen par aayega".
 *
 * [MusicScreen] decides when a play command opens the screen (setting ON, phone unlocked, screen on, not car mode);
 * [MusicPlayerActivity] is the full-screen Now Playing: big artwork, title/artist, seek bar, ⏮ ▶/⏸ ⏭, shuffle/repeat,
 * ♥ favourite, "Agle gaane" (the same-vibe queue, tap to jump). Everything re-renders from [MusicPlayer]'s listener.
 */
object MusicScreen {
    /** Pure rule (unit-tested). */
    fun shouldOpen(pref: Boolean, locked: Boolean, screenOn: Boolean, carMode: Boolean): Boolean = pref && !locked && screenOn && !carMode

    fun enabled(): Boolean = try { Prefs.musicOpenScreen } catch (_: Throwable) { true }

    /** Test hooks: what the phone looks like right now (null = ask Android). */
    @Volatile var lockOverride: Boolean? = null
    @Volatile var screenOnOverride: Boolean? = null
    @Volatile var lastOpened: Intent? = null; private set

    private fun locked(c: Context): Boolean = lockOverride ?: try { (c.getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager).isKeyguardLocked } catch (_: Throwable) { false }
    private fun screenOn(c: Context): Boolean = screenOnOverride ?: try { (c.getSystemService(Context.POWER_SERVICE) as PowerManager).isInteractive } catch (_: Throwable) { true }
    private fun carMode(c: Context): Boolean = try { (c.getSystemService(Context.UI_MODE_SERVICE) as UiModeManager).currentModeType == Configuration.UI_MODE_TYPE_CAR } catch (_: Throwable) { false }

    fun intent(c: Context, fromOverlay: Boolean): Intent = Intent(c, MusicPlayerActivity::class.java)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
        .putExtra(MusicPlayerActivity.EXTRA_FROM_OVERLAY, fromOverlay)

    /** After a play command started a song: open the player (or not). Returns true when it opened. */
    fun maybeOpen(c: Context): Boolean {
        if (!shouldOpen(enabled(), locked(c), screenOn(c), carMode(c))) return false
        if (MusicPlayerActivity.visible) return true          // already in front: it updates itself
        val fromOverlay = !MainActivityVisible.visible
        val i = intent(c, fromOverlay)
        lastOpened = i
        return try { c.startActivity(i); true } catch (_: Throwable) { false }
    }

    /** Tap on the chat card / mini player. */
    fun open(c: Context) { try { c.startActivity(intent(c, false).also { lastOpened = it }) } catch (_: Throwable) {} }
}

/** Big artwork: the YouTube 4:3 thumb has black bars around a 16:9 picture → crop the middle square of the picture. */
object MusicArt {
    fun bigUrl(url: String): String = when {
        url.contains("googleusercontent.com") || url.contains("ggpht.com") -> url.replace(Regex("=w\\d+-h\\d+"), "=w544-h544").replace(Regex("=s\\d+"), "=s544")
        else -> url
    }
    /** (x, y, side) of the square to keep from a [w]×[h] thumbnail. */
    fun squareOf(w: Int, h: Int): Triple<Int, Int, Int> {
        if (w <= 0 || h <= 0) return Triple(0, 0, 0)
        val r = w.toFloat() / h
        return if (r in 1.25f..1.40f) {                       // 4:3 with letterbox → inner 16:9 band, then its centre square
            val band = (w * 9 / 16).coerceAtMost(h); val side = band
            Triple((w - side) / 2, (h - band) / 2, side)
        } else { val side = minOf(w, h); Triple((w - side) / 2, (h - side) / 2, side) }
    }
    fun square(b: Bitmap): Bitmap { val (x, y, s) = squareOf(b.width, b.height); return if (s <= 0 || (s == b.width && s == b.height)) b else try { Bitmap.createBitmap(b, x, y, s, s) } catch (_: Throwable) { b } }
    /** Square + rounded corners baked into the bitmap (looks the same on every phone, no outline clipping needed). */
    fun rounded(b: Bitmap, radiusFrac: Float = 0.075f): Bitmap = try {
        val sq = square(b); val s = sq.width
        val out = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888); val c = Canvas(out)
        val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply { shader = android.graphics.BitmapShader(sq, android.graphics.Shader.TileMode.CLAMP, android.graphics.Shader.TileMode.CLAMP) }
        c.drawRoundRect(RectF(0f, 0f, s.toFloat(), s.toFloat()), s * radiusFrac, s * radiusFrac, p); out
    } catch (_: Throwable) { square(b) }
}

/** Crisp drawn icons (no emoji boxes on Samsung). */
class PlayerIcon(c: Context, var kind: String, var color: Int) : View(c) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()
    var on = true
    override fun onDraw(cv: Canvas) {
        val w = width.toFloat(); val h = height.toFloat(); val s = minOf(w, h); val cx = w / 2; val cy = h / 2
        p.color = if (on) color else (color and 0x00FFFFFF) or 0x66000000
        p.style = Paint.Style.FILL; p.strokeCap = Paint.Cap.ROUND; p.strokeJoin = Paint.Join.ROUND
        path.reset()
        val u = s / 24f   // 24-unit grid
        fun X(v: Float) = cx + (v - 12f) * u
        fun Y(v: Float) = cy + (v - 12f) * u
        when (kind) {
            "play" -> { path.moveTo(X(8.5f), Y(5.5f)); path.lineTo(X(19f), Y(12f)); path.lineTo(X(8.5f), Y(18.5f)); path.close(); cv.drawPath(path, p) }
            "pause" -> { cv.drawRoundRect(RectF(X(7f), Y(5.5f), X(10.5f), Y(18.5f)), u, u, p); cv.drawRoundRect(RectF(X(13.5f), Y(5.5f), X(17f), Y(18.5f)), u, u, p) }
            "next" -> { path.moveTo(X(5.5f), Y(6f)); path.lineTo(X(15f), Y(12f)); path.lineTo(X(5.5f), Y(18f)); path.close(); cv.drawPath(path, p); cv.drawRoundRect(RectF(X(15.5f), Y(6f), X(18.5f), Y(18f)), u, u, p) }
            "prev" -> { path.moveTo(X(18.5f), Y(6f)); path.lineTo(X(9f), Y(12f)); path.lineTo(X(18.5f), Y(18f)); path.close(); cv.drawPath(path, p); cv.drawRoundRect(RectF(X(5.5f), Y(6f), X(8.5f), Y(18f)), u, u, p) }
            "back" -> { p.style = Paint.Style.STROKE; p.strokeWidth = 2.4f * u; path.moveTo(X(15f), Y(5f)); path.lineTo(X(8f), Y(12f)); path.lineTo(X(15f), Y(19f)); cv.drawPath(path, p) }
            "heart", "heart_o" -> {
                path.moveTo(X(12f), Y(20f)); path.cubicTo(X(4f), Y(14.5f), X(2.5f), Y(10f), X(4.5f), Y(7f)); path.cubicTo(X(6.5f), Y(4f), X(10.5f), Y(4.5f), X(12f), Y(7.5f))
                path.cubicTo(X(13.5f), Y(4.5f), X(17.5f), Y(4f), X(19.5f), Y(7f)); path.cubicTo(X(21.5f), Y(10f), X(20f), Y(14.5f), X(12f), Y(20f)); path.close()
                if (kind == "heart_o") { p.style = Paint.Style.STROKE; p.strokeWidth = 1.9f * u }
                cv.drawPath(path, p)
            }
            "shuffle" -> { p.style = Paint.Style.STROKE; p.strokeWidth = 1.9f * u
                path.moveTo(X(4f), Y(7f)); path.lineTo(X(8f), Y(7f)); path.cubicTo(X(12f), Y(7f), X(12f), Y(17f), X(16f), Y(17f)); path.lineTo(X(19.5f), Y(17f))
                path.moveTo(X(4f), Y(17f)); path.lineTo(X(8f), Y(17f)); path.cubicTo(X(12f), Y(17f), X(12f), Y(7f), X(16f), Y(7f)); path.lineTo(X(19.5f), Y(7f))
                path.moveTo(X(17f), Y(4.5f)); path.lineTo(X(19.7f), Y(7f)); path.lineTo(X(17f), Y(9.5f))
                path.moveTo(X(17f), Y(14.5f)); path.lineTo(X(19.7f), Y(17f)); path.lineTo(X(17f), Y(19.5f)); cv.drawPath(path, p) }
            "repeat", "repeat1" -> { p.style = Paint.Style.STROKE; p.strokeWidth = 1.9f * u
                path.moveTo(X(5f), Y(11f)); path.lineTo(X(5f), Y(9f)); path.quadTo(X(5f), Y(7f), X(7f), Y(7f)); path.lineTo(X(19f), Y(7f))
                path.moveTo(X(16.5f), Y(4.5f)); path.lineTo(X(19f), Y(7f)); path.lineTo(X(16.5f), Y(9.5f))
                path.moveTo(X(19f), Y(13f)); path.lineTo(X(19f), Y(15f)); path.quadTo(X(19f), Y(17f), X(17f), Y(17f)); path.lineTo(X(5f), Y(17f))
                path.moveTo(X(7.5f), Y(14.5f)); path.lineTo(X(5f), Y(17f)); path.lineTo(X(7.5f), Y(19.5f)); cv.drawPath(path, p)
                if (kind == "repeat1") { p.style = Paint.Style.FILL; p.textSize = 7f * u; p.typeface = Typeface.DEFAULT_BOLD; p.textAlign = Paint.Align.CENTER; cv.drawText("1", X(12f), Y(14.4f), p) } }
            "mic" -> { cv.drawRoundRect(RectF(X(9f), Y(3.5f), X(15f), Y(14.5f)), 3f * u, 3f * u, p); p.style = Paint.Style.STROKE; p.strokeWidth = 1.8f * u
                path.moveTo(X(6f), Y(11f)); path.quadTo(X(6f), Y(17.5f), X(12f), Y(17.5f)); path.quadTo(X(18f), Y(17.5f), X(18f), Y(11f)); path.moveTo(X(12f), Y(17.5f)); path.lineTo(X(12f), Y(20.5f)); cv.drawPath(path, p) }
            "note" -> { cv.drawOval(RectF(X(4f), Y(14f), X(10.5f), Y(19.5f)), p); cv.drawOval(RectF(X(13.5f), Y(12f), X(20f), Y(17.5f)), p)
                p.style = Paint.Style.STROKE; p.strokeWidth = 1.8f * u; path.moveTo(X(9.6f), Y(16.5f)); path.lineTo(X(9.6f), Y(5.5f)); path.lineTo(X(19.1f), Y(3.5f)); path.lineTo(X(19.1f), Y(14.5f)); cv.drawPath(path, p) }
            "infinity" -> { p.style = Paint.Style.STROKE; p.strokeWidth = 1.9f * u
                path.moveTo(X(12f), Y(12f)); path.cubicTo(X(9f), Y(7.5f), X(4f), Y(8f), X(4f), Y(12f)); path.cubicTo(X(4f), Y(16f), X(9f), Y(16.5f), X(12f), Y(12f))
                path.cubicTo(X(15f), Y(7.5f), X(20f), Y(8f), X(20f), Y(12f)); path.cubicTo(X(20f), Y(16f), X(15f), Y(16.5f), X(12f), Y(12f)); cv.drawPath(path, p) }
        }
    }
}

/** ⚙️-free full-screen Now Playing. */
class MusicPlayerActivity : Activity() {
    companion object {
        const val EXTRA_FROM_OVERLAY = "from_overlay"
        @Volatile var visible = false; private set
        /** Test hook: a ready bitmap for the artwork (Robolectric has no network). */
        @Volatile var artForTests: Bitmap? = null
    }
    private val main = Handler(Looper.getMainLooper())
    private var fromOverlay = false
    private lateinit var root: LinearLayout
    private lateinit var artBox: FrameLayout
    private lateinit var art: ImageView
    private lateinit var artNote: PlayerIcon
    private lateinit var slot: FrameLayout
    private lateinit var title: TextView
    private lateinit var artist: TextView
    private lateinit var status: TextView
    private lateinit var seek: SeekBar
    private lateinit var tPos: TextView
    private lateinit var tDur: TextView
    private lateinit var playBtn: FrameLayout
    private lateinit var playIcon: PlayerIcon
    private lateinit var shuffleIcon: PlayerIcon
    private lateinit var repeatIcon: PlayerIcon
    private lateinit var heartIcon: PlayerIcon
    private lateinit var vibeChip: TextView
    private lateinit var likedChip: TextView
    private lateinit var emptyLiked: TextView
    /** Open liked-songs list (tests read it). */
    var likedDialog: android.app.AlertDialog? = null; private set
    private lateinit var upList: LinearLayout
    private lateinit var upHead: TextView
    private lateinit var emptyView: LinearLayout
    private lateinit var body: View
    private var lastArtKey = ""
    private var lastUpSig = ""
    private var dragging = false
    private val listener: () -> Unit = { runOnUiThread { render() } }
    private val tick = object : Runnable { override fun run() { renderTime(); if (visible) main.postDelayed(this, 500) } }

    private fun dp(v: Int) = UiKit.dp(this, v)
    private fun sp(v: Float) = HomeLook.sp(v)

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        try { Prefs.init(this) } catch (_: Throwable) {}
        MusicPlayer.init(this)
        fromOverlay = intent?.getBooleanExtra(EXTRA_FROM_OVERLAY, false) == true
        try { window.statusBarColor = UiKit.BG; window.navigationBarColor = UiKit.BG } catch (_: Throwable) {}
        build()
        render()
    }
    override fun onNewIntent(i: Intent?) { super.onNewIntent(i); setIntent(i); if (i?.getBooleanExtra(EXTRA_FROM_OVERLAY, false) == true) fromOverlay = true; render() }
    override fun onResume() {
        super.onResume(); visible = true
        MusicPlayer.on(listener); MusicStore.on(listener); render(); main.removeCallbacks(tick); main.post(tick)
    }
    override fun onPause() {
        visible = false
        MusicPlayer.off(listener); MusicStore.off(listener); main.removeCallbacks(tick)
        MusicPlayer.detach(slot)
        super.onPause()
    }
    @Deprecated("Deprecated in Java") override fun onBackPressed() { goBack() }
    private fun goBack() {
        // from the overlay (another app was in front) → back to that app, not into JARVIS's chat
        if (fromOverlay) { try { moveTaskToBack(true) } catch (_: Throwable) {} }
        finish()
    }

    private fun circle(color: Int) = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(color) }
    private fun iconBtn(kind: String, sizeDp: Int, iconDp: Int, color: Int, bg: Int?, desc: String, onClick: () -> Unit): Pair<FrameLayout, PlayerIcon> {
        val f = FrameLayout(this).apply { contentDescription = desc; isClickable = true; isFocusable = true; if (bg != null) background = circle(bg); setOnClickListener { onClick() } }
        val ic = PlayerIcon(this, kind, color)
        f.addView(ic, FrameLayout.LayoutParams(dp(iconDp), dp(iconDp), Gravity.CENTER))
        f.layoutParams = LinearLayout.LayoutParams(dp(sizeDp), dp(sizeDp))
        return f to ic
    }

    private fun build() {
        root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL
            background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(0xFF0A3540.toInt(), UiKit.BG, UiKit.BG)) }
        setContentView(root); Perms.applyInsets(root)

        // top bar: ‹  ABHI CHAL RAHA HAI / origin  🎤
        val bar = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dp(12), dp(8), dp(12), dp(4)) }
        bar.addView(iconBtn("back", 46, 22, UiKit.TEXT, UiKit.SURFACE, "Peeche") { goBack() }.first)
        val mid = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER }
        mid.addView(TextView(this).apply { text = "ABHI CHAL RAHA HAI"; textSize = sp(11f); setTextColor(UiKit.ACCENT); typeface = Typeface.DEFAULT_BOLD; letterSpacing = 0.12f; gravity = Gravity.CENTER })
        status = TextView(this).apply { textSize = sp(13f); setTextColor(UiKit.DIM); gravity = Gravity.CENTER; maxLines = 1; ellipsize = TextUtils.TruncateAt.END }
        mid.addView(status)
        bar.addView(mid, LinearLayout.LayoutParams(0, -2, 1f))
        bar.addView(iconBtn("mic", 46, 22, UiKit.TEXT, UiKit.SURFACE, "Friday se bolo") { try { if (Assistant.hasMic()) Assistant.listenNow(origin = "player") } catch (_: Throwable) {} }.first)
        root.addView(bar)

        val sv = ScrollView(this).apply { isFillViewport = true; isVerticalScrollBarEnabled = false; overScrollMode = View.OVER_SCROLL_NEVER }
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL; setPadding(dp(24), dp(8), dp(24), dp(24)) }
        sv.addView(col); root.addView(sv, LinearLayout.LayoutParams(-1, 0, 1f))
        body = col

        // artwork (centre) — the song's icon, rounded square; embed fallback shows YouTube's player here instead
        val wPx = resources.displayMetrics.widthPixels
        val side = (wPx - dp(64)).coerceAtMost(dp(300)).coerceAtLeast(dp(180))
        artBox = FrameLayout(this).apply { background = UiKit.bg(context, UiKit.SURFACE2, 22, UiKit.STROKE2, 1.5f); clipToOutline = true; elevation = dp(10).toFloat() }
        artNote = PlayerIcon(this, "note", 0xFF6FC3CF.toInt())
        artBox.addView(artNote, FrameLayout.LayoutParams(side / 3, side / 3, Gravity.CENTER))
        art = ImageView(this).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
        artBox.addView(art, FrameLayout.LayoutParams(-1, -1))
        slot = FrameLayout(this).apply { setBackgroundColor(Color.BLACK); visibility = View.GONE }
        artBox.addView(slot, FrameLayout.LayoutParams(-1, side * 9 / 16, Gravity.CENTER))
        col.addView(artBox, LinearLayout.LayoutParams(side, side).apply { topMargin = dp(12); bottomMargin = dp(22) })

        // title + artist, with ♥ on the right
        val tRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val tCol = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        title = TextView(this).apply { textSize = sp(22f); setTextColor(UiKit.TEXT); typeface = Typeface.DEFAULT_BOLD; maxLines = 2; ellipsize = TextUtils.TruncateAt.END }
        artist = TextView(this).apply { textSize = sp(15f); setTextColor(UiKit.DIM); maxLines = 1; ellipsize = TextUtils.TruncateAt.END; setPadding(0, dp(3), 0, 0) }
        tCol.addView(title); tCol.addView(artist)
        tRow.addView(tCol, LinearLayout.LayoutParams(0, -2, 1f))
        val heart = iconBtn("heart_o", 46, 28, UiKit.ACCENT, null, "Favourite") { toggleLike() }
        heartIcon = heart.second; tRow.addView(heart.first)
        col.addView(tRow, LinearLayout.LayoutParams(-1, -2))

        // seek bar + times
        seek = SeekBar(this).apply { max = 1000; setPadding(dp(4), dp(14), dp(4), dp(6))
            try { progressTintList = android.content.res.ColorStateList.valueOf(UiKit.ACCENT); thumbTintList = android.content.res.ColorStateList.valueOf(UiKit.ACCENT)
                progressBackgroundTintList = android.content.res.ColorStateList.valueOf(UiKit.STROKE2) } catch (_: Throwable) {}
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar?, v: Int, fromUser: Boolean) { if (fromUser) tPos.text = Track.fmt((MusicPlayer.durSec * v / 1000).toInt()).ifBlank { "0:00" } }
                override fun onStartTrackingTouch(s: SeekBar?) { dragging = true }
                override fun onStopTrackingTouch(s: SeekBar?) { dragging = false; val d = MusicPlayer.durSec; if (d > 0) MusicPlayer.seekTo(d * (s?.progress ?: 0) / 1000.0) }
            }) }
        col.addView(seek, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12); marginStart = -dp(4); marginEnd = -dp(4) })
        val times = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        tPos = TextView(this).apply { textSize = sp(12f); setTextColor(UiKit.DIM) }
        tDur = TextView(this).apply { textSize = sp(12f); setTextColor(UiKit.DIM); gravity = Gravity.END }
        times.addView(tPos, LinearLayout.LayoutParams(0, -2, 1f)); times.addView(tDur, LinearLayout.LayoutParams(0, -2, 1f))
        col.addView(times, LinearLayout.LayoutParams(-1, -2))

        // controls: 🔀  ⏮  ▶/⏸  ⏭  🔁
        val ctl = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER; setPadding(0, dp(14), 0, dp(6)) }
        val sh = iconBtn("shuffle", 48, 24, UiKit.TEXT, null, "Shuffle") { MusicPlayer.shuffle(); render() }; shuffleIcon = sh.second
        val pr = iconBtn("prev", 62, 32, UiKit.TEXT, null, "Pichla gaana") { MusicPlayer.prev() }
        val pl = iconBtn("pause", 80, 38, UiKit.ON_ACCENT, UiKit.ACCENT, "Play pause") { MusicPlayer.toggle(); render() }; playBtn = pl.first; playIcon = pl.second
        playBtn.elevation = dp(6).toFloat()
        val nx = iconBtn("next", 62, 32, UiKit.TEXT, null, "Agla gaana") { MusicPlayer.next() }
        val rp = iconBtn("repeat", 48, 24, UiKit.TEXT, null, "Repeat") { MusicPlayer.repeat(); render() }; repeatIcon = rp.second
        fun gap() = View(this).also { ctl.addView(it, LinearLayout.LayoutParams(0, 1, 1f)) }
        ctl.addView(sh.first); gap(); ctl.addView(pr.first); gap(); ctl.addView(playBtn); gap(); ctl.addView(nx.first); gap(); ctl.addView(rp.first)
        col.addView(ctl, LinearLayout.LayoutParams(-1, -2))

        // chips: ♥ Pasand (N) = liked list · ∞ same-vibe autoplay (tap = on/off)
        val chips = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        likedChip = TextView(this).apply { textSize = sp(13f); gravity = Gravity.CENTER; setPadding(dp(14), dp(8), dp(14), dp(8)); typeface = Typeface.DEFAULT_BOLD
            setTextColor(UiKit.ACCENT); background = UiKit.bg(context, UiKit.SURFACE, 20, UiKit.ACCENT, 1f); contentDescription = "Pasand ke gaane"; setOnClickListener { showLiked() } }
        vibeChip = TextView(this).apply { textSize = sp(13f); gravity = Gravity.CENTER; setPadding(dp(14), dp(8), dp(14), dp(8)); typeface = Typeface.DEFAULT_BOLD
            setOnClickListener { val on = !MusicVibe.enabled(); try { Prefs.musicSameVibe = on } catch (_: Throwable) {}; toast(if (on) "Isi type ke gaane chalte rahenge" else "Same type autoplay band"); render() } }
        chips.addView(likedChip, LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(10) })
        chips.addView(vibeChip, LinearLayout.LayoutParams(-2, -2))
        col.addView(chips, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })

        // Agle gaane (up next)
        upHead = TextView(this).apply { text = "AGLE GAANE"; textSize = sp(12f); setTextColor(UiKit.ACCENT); typeface = Typeface.DEFAULT_BOLD; letterSpacing = 0.1f; setPadding(dp(2), dp(22), 0, dp(8)) }
        col.addView(upHead, LinearLayout.LayoutParams(-1, -2))
        upList = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        col.addView(upList, LinearLayout.LayoutParams(-1, -2))

        // nothing playing
        emptyView = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER; visibility = View.GONE; setPadding(dp(32), dp(40), dp(32), dp(40)) }
        emptyView.addView(PlayerIcon(this, "note", 0xFF6FC3CF.toInt()), LinearLayout.LayoutParams(dp(96), dp(96)))
        emptyView.addView(TextView(this).apply { text = "Abhi koi gaana nahi chal raha"; textSize = sp(18f); setTextColor(UiKit.TEXT); typeface = Typeface.DEFAULT_BOLD; gravity = Gravity.CENTER; setPadding(0, dp(16), 0, dp(6)) })
        emptyView.addView(TextView(this).apply { text = "Bolo: \"Tum Hi Ho chala\" ya \"Arijit ke gaane chala\""; textSize = sp(14f); setTextColor(UiKit.DIM); gravity = Gravity.CENTER })
        emptyLiked = TextView(this).apply { textSize = sp(15f); gravity = Gravity.CENTER; setPadding(dp(18), dp(12), dp(18), dp(12)); typeface = Typeface.DEFAULT_BOLD
            setTextColor(UiKit.ON_ACCENT); background = UiKit.bg(context, UiKit.ACCENT, 22); contentDescription = "Pasand ke gaane chalao"; setOnClickListener { MusicHooks.playLiked(this@MusicPlayerActivity, null, speak = false) } }
        emptyView.addView(emptyLiked, LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(22) })
        root.addView(emptyView, LinearLayout.LayoutParams(-1, 0, 1f))
    }

    private fun isPlayingNow() = (MusicPlayer.playing || MusicPlayer.loading) && !MusicPlayer.paused

    fun render() {
        if (!::root.isInitialized) return
        val t = MusicPlayer.current
        val st = MusicStore.state
        emptyLiked.text = "♥  Pasand ke gaane chalao (${st.favourites.size})"; emptyLiked.visibility = if (st.favourites.isEmpty()) View.GONE else View.VISIBLE
        likedDialog?.takeIf { it.isShowing }?.let { fillLiked() }
        if (t == null) { body.visibility = View.GONE; (body.parent as View).visibility = View.GONE; emptyView.visibility = View.VISIBLE; status.text = ""; MusicPlayer.detach(slot); return }
        (body.parent as View).visibility = View.VISIBLE; body.visibility = View.VISIBLE; emptyView.visibility = View.GONE
        title.text = t.title
        artist.text = t.artist.ifBlank { if (t.source == "local") "Phone ka gaana" else "" }
        status.text = when {
            MusicPlayer.loading && !MusicPlayer.paused -> "Load ho raha hai…"
            MusicPlayer.playing -> st.queue.origin.ifBlank { if (t.source == "local") "Phone se" else "Online" }
            else -> "Ruka hua"
        }
        // artwork
        if (lastArtKey != t.key) {
            lastArtKey = t.key; art.setImageDrawable(null); art.visibility = View.INVISIBLE
            val test = artForTests
            if (test != null) setArt(MusicArt.rounded(test), t.key)
            else if (t.thumb.startsWith("https://")) {
                val url = MusicArt.bigUrl(t.thumb)
                Thumbs.load(url) { b -> if (b != null) setArt(MusicArt.rounded(b), t.key) else if (url != t.thumb) Thumbs.load(t.thumb) { b2 -> if (b2 != null) setArt(MusicArt.rounded(b2), t.key) } }
            }
        }
        val embed = MusicPlayer.engine == "yt"
        slot.visibility = if (embed) View.VISIBLE else View.GONE
        if (embed) MusicPlayer.attach(slot) else MusicPlayer.detach(slot)
        // controls
        playIcon.kind = if (isPlayingNow()) "pause" else "play"; playIcon.invalidate()
        playBtn.contentDescription = if (isPlayingNow()) "Rok do" else "Chala do"
        shuffleIcon.color = if (st.queue.shuffle) UiKit.ACCENT else UiKit.DIM; shuffleIcon.invalidate()
        repeatIcon.kind = if (st.queue.repeat == Repeat.ONE) "repeat1" else "repeat"
        repeatIcon.color = if (st.queue.repeat != Repeat.OFF) UiKit.ACCENT else UiKit.DIM; repeatIcon.invalidate()
        val fav = st.isFav(t)
        heartIcon.kind = if (fav) "heart" else "heart_o"; heartIcon.color = if (fav) UiKit.ACCENT else UiKit.TEXT; heartIcon.invalidate(); (heartIcon.parent as View).contentDescription = if (fav) "Favourite hai" else "Favourite mein daalo"
        val vibeOn = MusicVibe.enabled()
        vibeChip.text = if (vibeOn) "∞  Isi type ke gaane" else "∞  Autoplay band"
        likedChip.text = "♥  Pasand (${st.favourites.size})"
        vibeChip.setTextColor(if (vibeOn) UiKit.OK else UiKit.DIM)
        vibeChip.background = UiKit.bg(this, if (vibeOn) UiKit.OK_BG else UiKit.SURFACE, 20, if (vibeOn) 0xFF1F7A5C.toInt() else UiKit.STROKE, 1f)
        renderUpNext(st.queue)
        renderTime()
    }

    private fun toast(s: String) { try { android.widget.Toast.makeText(this, s, android.widget.Toast.LENGTH_SHORT).show() } catch (_: Throwable) {} }

    /** ♥ = like / unlike the song playing now; saved at once. */
    private fun toggleLike() {
        val t = MusicPlayer.current ?: return
        MusicStore.update { it.toggleFav(t) }
        toast(if (MusicStore.state.isFav(t)) "❤️ Pasand mein add" else "Pasand se hata")
        render()
    }

    private var likedBox: LinearLayout? = null
    /** "♥ Pasand (N)": the liked songs — tap = play from it (rest shuffled), long-press = remove. */
    fun showLiked() {
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(16), dp(14), dp(16), dp(10)); setBackgroundColor(UiKit.BG) }
        likedBox = box
        fillLiked()
        val sv = ScrollView(this).apply { addView(box) }
        likedDialog = android.app.AlertDialog.Builder(this).setView(sv).create().also { d ->
            try { d.window?.setBackgroundDrawable(UiKit.bg(this, UiKit.BG, 22, UiKit.STROKE2, 1f)) } catch (_: Throwable) {}
            d.setOnDismissListener { likedBox = null }
            d.show()
        }
    }
    private fun fillLiked() {
        val box = likedBox ?: return
        box.removeAllViews()
        val favs = MusicStore.state.favourites
        box.addView(TextView(this).apply { text = "♥  Pasand ke gaane (${favs.size})"; textSize = sp(19f); setTextColor(UiKit.TEXT); typeface = Typeface.DEFAULT_BOLD })
        if (favs.isEmpty()) {
            box.addView(TextView(this).apply { text = MusicHooks.NO_LIKES; textSize = sp(14f); setTextColor(UiKit.DIM); setPadding(0, dp(10), 0, dp(10)) }); return
        }
        box.addView(TextView(this).apply { text = "Tap = chalao · lamba dabao = list se hatao"; textSize = sp(12f); setTextColor(UiKit.DIM); setPadding(0, dp(2), 0, dp(10)) })
        box.addView(TextView(this).apply { text = "▶  Sab chalao (shuffle)"; textSize = sp(15f); gravity = Gravity.CENTER; typeface = Typeface.DEFAULT_BOLD; setTextColor(UiKit.ON_ACCENT)
            background = UiKit.bg(context, UiKit.ACCENT, 20); contentDescription = "Sab chalao"; setPadding(0, dp(11), 0, dp(11))
            setOnClickListener { likedDialog?.dismiss(); MusicHooks.playLiked(this@MusicPlayerActivity, null, speak = false) } }, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) })
        for (tr in favs) {
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dp(6), dp(6), dp(8), dp(6))
                background = UiKit.bg(context, UiKit.SURFACE, 14); contentDescription = "Pasand: ${tr.title}"
                setOnClickListener { likedDialog?.dismiss(); MusicHooks.playLiked(this@MusicPlayerActivity, tr, speak = false) }
                setOnLongClickListener { MusicStore.update { it.removeFav(tr) }; toast("Pasand se hata: ${tr.title}"); fillLiked(); render(); true } }
            row.addView(MusicUi.thumb(this, tr.thumb, 40, 9).also { (it.layoutParams as LinearLayout.LayoutParams).marginEnd = dp(10) })
            val c = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            c.addView(TextView(this).apply { text = tr.title; textSize = sp(14.5f); setTextColor(UiKit.TEXT); maxLines = 1; ellipsize = TextUtils.TruncateAt.END })
            if (tr.artist.isNotBlank()) c.addView(TextView(this).apply { text = tr.artist; textSize = sp(12f); setTextColor(UiKit.DIM); maxLines = 1; ellipsize = TextUtils.TruncateAt.END })
            row.addView(c, LinearLayout.LayoutParams(0, -2, 1f))
            if (MusicPlayer.current?.key == tr.key) row.addView(TextView(this).apply { text = "▶"; textSize = sp(13f); setTextColor(UiKit.ACCENT) })
            box.addView(row, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(6) })
        }
    }

    private fun setArt(b: Bitmap, key: String) { if (key != lastArtKey) return; art.setImageBitmap(b); art.visibility = View.VISIBLE }

    private fun renderUpNext(q: MusicQueue) {
        val up = q.upNext(6)
        val sig = up.joinToString { it.second.key } + "|" + MusicPlayer.extending
        if (sig == lastUpSig) return
        lastUpSig = sig
        upList.removeAllViews()
        if (up.isEmpty()) {
            upList.addView(TextView(this).apply { text = if (MusicPlayer.extending) "Isi type ke gaane dhoondh raha hoon…" else "Bas yahi gaana. Bolo \"aisa hi aur chala\""; textSize = sp(14f); setTextColor(UiKit.DIM); setPadding(dp(2), dp(4), 0, dp(4)) })
            return
        }
        for ((i, tr) in up) {
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dp(8), dp(7), dp(10), dp(7))
                background = UiKit.bg(context, UiKit.SURFACE, 14); contentDescription = "Chalao: ${tr.title}"; setOnClickListener { MusicPlayer.jumpTo(i) } }
            row.addView(MusicUi.thumb(this, tr.thumb, 44, 10).also { (it.layoutParams as LinearLayout.LayoutParams).marginEnd = dp(12) })
            val c = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            c.addView(TextView(this).apply { text = tr.title; textSize = sp(15f); setTextColor(UiKit.TEXT); maxLines = 1; ellipsize = TextUtils.TruncateAt.END })
            val sub = listOf(tr.artist, Track.fmt(tr.durSec)).filter { it.isNotBlank() }.joinToString(" · ")
            if (sub.isNotBlank()) c.addView(TextView(this).apply { text = sub; textSize = sp(12f); setTextColor(UiKit.DIM); maxLines = 1; ellipsize = TextUtils.TruncateAt.END })
            row.addView(c, LinearLayout.LayoutParams(0, -2, 1f))
            row.addView(PlayerIcon(this, "play", UiKit.DIM), LinearLayout.LayoutParams(dp(20), dp(20)))
            upList.addView(row, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(6) })
        }
        if (MusicPlayer.extending) upList.addView(TextView(this).apply { text = "+ isi type ke aur gaane aa rahe hain…"; textSize = sp(12f); setTextColor(UiKit.DIM); setPadding(dp(4), dp(2), 0, 0) })
    }

    private fun renderTime() {
        if (!::seek.isInitialized || MusicPlayer.current == null) return
        val d = MusicPlayer.durSec; val p = MusicPlayer.posSec
        if (!dragging) { seek.progress = if (d > 0) ((p / d) * 1000).toInt().coerceIn(0, 1000) else 0; tPos.text = Track.fmt(p.toInt()).ifBlank { "0:00" } }
        tDur.text = Track.fmt(d.toInt()).ifBlank { "--:--" }
    }
}
