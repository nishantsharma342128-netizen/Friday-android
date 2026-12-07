package com.nishant.jarvis

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.graphics.Typeface
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/** v1.25 JARVIS Music views: the now-playing chat card, the slim mini-player above the input, the ⚙️ Music screen. */
object MusicUi {
    private fun dp(c: Context, v: Int) = UiKit.dp(c, v)

    /** Thumbnail (online art or 🎵), never blocks: loads in the background, memory cache only. */
    fun thumb(c: Context, url: String, sizeDp: Int, radius: Int = 12): View {
        val f = FrameLayout(c).apply { background = UiKit.bg(c, 0xFF0E4552.toInt(), radius); clipToOutline = true }
        f.addView(TextView(c).apply { text = "🎵"; textSize = sizeDp / 2.6f; gravity = Gravity.CENTER }, FrameLayout.LayoutParams(-1, -1))
        if (url.startsWith("https://")) {
            val iv = ImageView(c).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
            Thumbs.cached(url)?.let { iv.setImageBitmap(it) } ?: Thumbs.into(iv, url)
            f.addView(iv, FrameLayout.LayoutParams(-1, -1))
        }
        f.layoutParams = LinearLayout.LayoutParams(dp(c, sizeDp), dp(c, sizeDp))
        return f
    }

    private fun btn(c: Context, label: String, desc: String, big: Boolean = false, onClick: () -> Unit) = TextView(c).apply {
        text = label; textSize = HomeLook.sp(if (big) 22f else 19f); gravity = Gravity.CENTER; setTextColor(HomeLook.text); contentDescription = desc
        background = UiKit.bg(c, if (big) UiKit.ACCENT else HomeLook.surface2, 22); setOnClickListener { onClick() }
        if (big) setTextColor(UiKit.ON_ACCENT)
    }

    /** Chat card: the song now playing (or a mix / suggestion card). */
    fun card(a: Activity, item: ChatLog.Item, onAction: (ChatLog.Card, String) -> Unit): View {
        val c = item.card!!
        val color = 0xFFFA963D.toInt()
        val box = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(a, 12), dp(a, 12), dp(a, 12), dp(a, 12)); background = UiKit.bg(a, HomeLook.surface, 18, color, 1.5f) }
        val isNow = c.key == MusicCards.KEY
        val cur = MusicPlayer.current
        val live = isNow && cur != null && cur.key == c.ref
        if (isNow) return compactNow(a, c, live, onAction)
        if (item.text.isNotBlank()) box.addView(TextView(a).apply { text = item.text; textSize = HomeLook.sp(14f); setTextColor(HomeLook.dim) })
        val head = when { c.ref.startsWith("mix:") -> "🎧  TERE LIYE PLAYLIST · Friday"; c.ref == "sugg" -> "💡  SHAYAD YE GAANE · Friday"
            live && MusicPlayer.playing -> "🎵  ABHI CHAL RAHA HAI · Friday"; live && MusicPlayer.loading -> "⏳  LOAD HO RAHA HAI · Friday"; live -> "⏸  RUKA HUA · Friday"; else -> "🎵  GAANA · Friday" }
        box.addView(TextView(a).apply { text = head; textSize = HomeLook.sp(11f); setTextColor(color); typeface = Typeface.DEFAULT_BOLD; letterSpacing = 0.08f })
        val row = LinearLayout(a).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, dp(a, 8), 0, 0) }
        if (!c.ref.startsWith("mix:") && c.ref != "sugg") row.addView(thumb(a, c.extra, 64).also { (it.layoutParams as LinearLayout.LayoutParams).marginEnd = dp(a, 12) })
        val col = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL }
        col.addView(TextView(a).apply { text = c.title; textSize = HomeLook.sp(17f); setTextColor(HomeLook.text); typeface = Typeface.DEFAULT_BOLD; maxLines = 2; ellipsize = TextUtils.TruncateAt.END })
        if (c.sub.isNotBlank()) col.addView(TextView(a).apply { text = c.sub; textSize = HomeLook.sp(13f); setTextColor(HomeLook.dim); maxLines = 2; ellipsize = TextUtils.TruncateAt.END })
        if (live && MusicPlayer.note.isNotBlank()) col.addView(TextView(a).apply { text = MusicPlayer.note; textSize = HomeLook.sp(12f); setTextColor(UiKit.ACCENT) })
        row.addView(col, LinearLayout.LayoutParams(0, -2, 1f))
        box.addView(row)
        val bar = LinearLayout(a).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, dp(a, 10), 0, 0) }
        for ((label, action) in c.actions()) {
            val shown = when {
                action == "toggle" -> if (live && (MusicPlayer.playing || MusicPlayer.loading) && !MusicPlayer.paused) "⏸" else "▶️"
                action == "fav" -> if (MusicStore.state.history.firstOrNull { it.key == c.ref }?.let { MusicStore.state.isFav(it) } == true || MusicStore.state.favourites.any { it.key == c.ref }) "❤️" else "🤍"
                else -> label }
            val b = btn(a, shown, action, big = action == "toggle" || action == "mix" || action == "sugg") { onAction(c, action) }
            bar.addView(b, LinearLayout.LayoutParams(0, dp(a, 46), if (action == "toggle") 1.4f else 1f).apply { marginEnd = dp(a, 6) })
        }
        box.addView(bar)
        return LinearLayout(a).apply { orientation = LinearLayout.VERTICAL; setPadding(0, dp(a, 6), 0, dp(a, 6)); addView(box) }
    }

    /** v1.58: the now-playing card in chat is ONE compact line (art · title · ❤️ · ⏯); tap → the full player screen. */
    private fun compactNow(a: Activity, c: ChatLog.Card, live: Boolean, onAction: (ChatLog.Card, String) -> Unit): View {
        val color = 0xFFFA963D.toInt()
        val box = LinearLayout(a).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dp(a, 10), dp(a, 8), dp(a, 8), dp(a, 8))
            background = UiKit.bg(a, HomeLook.surface, 16, color, 1.2f); contentDescription = "Player kholo"; setOnClickListener { MusicScreen.open(a) } }
        box.addView(thumb(a, c.extra, 44, 10).also { (it.layoutParams as LinearLayout.LayoutParams).marginEnd = dp(a, 10) })
        val col = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL }
        val head = when { live && MusicPlayer.playing -> "🎵 ABHI CHAL RAHA HAI"; live && MusicPlayer.loading -> "⏳ LOAD HO RAHA HAI"; live -> "⏸ RUKA HUA"; else -> "🎵 GAANA" } + " · player ›"
        col.addView(TextView(a).apply { text = head; textSize = HomeLook.sp(10.5f); setTextColor(color); typeface = Typeface.DEFAULT_BOLD; letterSpacing = 0.06f; maxLines = 1 })
        col.addView(TextView(a).apply { text = c.title + (if (c.sub.isNotBlank()) "  ·  " + c.sub.substringBefore(" · ") else ""); textSize = HomeLook.sp(14.5f); setTextColor(HomeLook.text); maxLines = 1; ellipsize = TextUtils.TruncateAt.END })
        box.addView(col, LinearLayout.LayoutParams(0, -2, 1f))
        val fav = MusicStore.state.favourites.any { it.key == c.ref }
        box.addView(TextView(a).apply { text = if (fav) "❤️" else "🤍"; textSize = 17f; gravity = Gravity.CENTER; contentDescription = "fav"; setOnClickListener { onAction(c, "fav") } }, LinearLayout.LayoutParams(dp(a, 38), dp(a, 40)))
        box.addView(TextView(a).apply { text = if (live && (MusicPlayer.playing || MusicPlayer.loading) && !MusicPlayer.paused) "⏸" else "▶️"; textSize = HomeLook.sp(17f); gravity = Gravity.CENTER
            setTextColor(UiKit.ON_ACCENT); background = UiKit.bg(a, UiKit.ACCENT, 20); contentDescription = "toggle"; setOnClickListener { onAction(c, "toggle") } }, LinearLayout.LayoutParams(dp(a, 42), dp(a, 40)))
        return LinearLayout(a).apply { orientation = LinearLayout.VERTICAL; setPadding(0, dp(a, 4), 0, dp(a, 4)); addView(box) }
    }

    /** The slim player above the input bar (hidden when nothing plays). [slot] hosts the YouTube player only in embed-fallback mode. */
    class Mini(val a: Activity) {
        val view: LinearLayout = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL; visibility = View.GONE }
        val slot: FrameLayout = FrameLayout(a).apply { background = UiKit.bg(a, 0xFF000000.toInt(), 10); clipToOutline = true }
        private val row = LinearLayout(a).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dp(a, 8), dp(a, 6), dp(a, 6), dp(a, 6)) }
        private val art = FrameLayout(a)
        private val title = TextView(a).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END; typeface = Typeface.DEFAULT_BOLD }
        private val sub = TextView(a).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END }
        private val progress = View(a)
        private val play: TextView; private var lastArt = ""
        private var big = false
        init {
            row.addView(art, LinearLayout.LayoutParams(dp(a, 44), dp(a, 44)).apply { marginEnd = dp(a, 10) })
            // v1.58: tap → the full player screen; long-press → bigger YouTube video (embed fallback)
            val col = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL; contentDescription = "Player kholo"; setOnClickListener { MusicScreen.open(a) }; setOnLongClickListener { big = !big; render(); true } }
            art.setOnClickListener { MusicScreen.open(a) }
            col.addView(title); col.addView(sub)
            row.addView(col, LinearLayout.LayoutParams(0, -2, 1f))
            play = btn(a, "⏸", "Play pause", big = true) { MusicPlayer.toggle() }
            row.addView(play, LinearLayout.LayoutParams(dp(a, 48), dp(a, 48)).apply { marginEnd = dp(a, 4) })
            row.addView(btn(a, "⏭", "Agla gaana") { MusicPlayer.next() }, LinearLayout.LayoutParams(dp(a, 42), dp(a, 42)).apply { marginEnd = dp(a, 4) })
            row.addView(TextView(a).apply { text = "✕"; textSize = 16f; gravity = Gravity.CENTER; setTextColor(HomeLook.dim); contentDescription = "Gaana band"; setOnClickListener { MusicPlayer.stop() } }, LinearLayout.LayoutParams(dp(a, 32), dp(a, 42)))
            view.addView(slot, LinearLayout.LayoutParams(-1, 0))
            view.addView(row)
            view.addView(progress, LinearLayout.LayoutParams(0, dp(a, 3)))
        }
        fun render() {
            val t = MusicPlayer.current
            if (t == null) { view.visibility = View.GONE; MusicPlayer.detach(slot); return }
            view.visibility = View.VISIBLE
            view.background = UiKit.bg(a, HomeLook.surface, 18, 0xFFFA963D.toInt(), 1.2f)
            title.text = t.title; title.setTextColor(HomeLook.text); title.textSize = HomeLook.sp(15f)
            val state = when { MusicPlayer.loading && !MusicPlayer.paused -> "⏳ load ho raha…"; MusicPlayer.playing -> if (MusicPlayer.engine == "local") "📱 phone" else if (MusicPlayer.engine == "yt") "📺 YouTube" else "🌐 online"; else -> "⏸ ruka" }
            sub.text = listOf(state, t.artist).filter { it.isNotBlank() }.joinToString(" · "); sub.setTextColor(HomeLook.dim); sub.textSize = HomeLook.sp(12f)
            play.text = if ((MusicPlayer.playing || MusicPlayer.loading) && !MusicPlayer.paused) "⏸" else "▶️"
            if (lastArt != t.key) { lastArt = t.key; art.removeAllViews(); art.addView(thumb(a, t.thumb, 44, 10), FrameLayout.LayoutParams(-1, -1)) }
            // embed fallback: YouTube's player must be visible → show the video (bigger on tap)
            val embed = MusicPlayer.engine == "yt"
            val w = a.resources.displayMetrics.widthPixels - dp(a, 28)
            (slot.layoutParams as LinearLayout.LayoutParams).height = if (embed) (if (big) w * 9 / 16 else dp(a, 120)) else 0
            slot.requestLayout()
            if (embed) MusicPlayer.attach(slot)
            val d = MusicPlayer.durSec
            (progress.layoutParams as LinearLayout.LayoutParams).width = if (d > 0) ((w * (MusicPlayer.posSec / d)).toInt()).coerceIn(0, w) else 0
            progress.setBackgroundColor(UiKit.ACCENT); progress.requestLayout()
        }
    }

    /** One-time Hinglish ask: battery "Unrestricted" so One UI doesn't stop the song with the screen off. */
    fun batteryDialog(a: Activity) {
        try {
            AlertDialog.Builder(a).setTitle("🔋 Gaana band na ho")
                .setMessage("Samsung phone screen band hone pe apps ko sula deta hai. Gaana chalta rahe, iske liye Friday ko battery mein \"Unrestricted\" kar do.\n\n(⚙️ › Friday Music mein baad mein bhi kar sakte ho)")
                .setPositiveButton("Haan, kar do") { _, _ -> openBattery(a) }.setNegativeButton("Baad mein", null).show()
        } catch (_: Throwable) {}
    }
    @android.annotation.SuppressLint("BatteryLife")
    fun openBattery(a: Activity) {
        val pkg = Uri.parse("package:" + a.packageName)
        val tries = listOf(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, pkg), Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS), Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, pkg))
        for (i in tries) try { a.startActivity(i); return } catch (_: Exception) {}
    }
}

/** ⚙️ › 🎵 JARVIS Music: where songs play, favourites, history, his taste mixes, battery, how it works. */
class MusicSettingsActivity : Activity() {
    private lateinit var root: LinearLayout
    private val musicL: () -> Unit = { runOnUiThread { rebuild() } }
    private fun dp(v: Int) = UiKit.dp(this, v)
    private fun sp(v: Float) = HomeLook.sp(v)

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        MusicPlayer.init(this)
        root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        setContentView(root); Perms.applyInsets(root)
        rebuild()
    }
    override fun onResume() { super.onResume(); MusicStore.on(musicL); rebuild() }
    override fun onPause() { MusicStore.off(musicL); super.onPause() }

    private fun section(t: String) = TextView(this).apply { text = t.uppercase(); textSize = sp(13f); setTextColor(UiKit.ACCENT); typeface = Typeface.DEFAULT_BOLD; letterSpacing = 0.08f; setPadding(dp(4), dp(18), 0, dp(6)) }
    private fun row(emoji: String, title: String, sub: String, selected: Boolean? = null, onClick: (() -> Unit)?): View {
        val r = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; minimumHeight = dp(60); setPadding(dp(14), dp(8), dp(14), dp(8))
            background = UiKit.bg(context, HomeLook.surface, 16, if (selected == true) UiKit.ACCENT else HomeLook.stroke, if (selected == true) 2f else 1f)
            if (onClick != null) setOnClickListener { onClick() } }
        r.addView(TextView(this).apply { text = emoji; textSize = 22f; gravity = Gravity.CENTER }, LinearLayout.LayoutParams(dp(40), -2).apply { marginEnd = dp(10) })
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        col.addView(TextView(this).apply { text = title; textSize = sp(16f); setTextColor(HomeLook.text); typeface = Typeface.DEFAULT_BOLD; maxLines = 2; ellipsize = TextUtils.TruncateAt.END })
        if (sub.isNotBlank()) col.addView(TextView(this).apply { text = sub; textSize = sp(13f); setTextColor(HomeLook.dim); maxLines = 2; ellipsize = TextUtils.TruncateAt.END })
        r.addView(col, LinearLayout.LayoutParams(0, -2, 1f))
        if (selected != null) r.addView(TextView(this).apply { text = if (selected) "●" else "○"; textSize = 20f; setTextColor(if (selected) UiKit.ACCENT else HomeLook.dim) })
        return LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(0, dp(3), 0, dp(3)); addView(r) }
    }
    private fun songRow(t: Track, fav: Boolean): View = row(if (t.source == "local") "📱" else "🎵", t.title, listOf(t.artist, Track.fmt(t.durSec)).filter { it.isNotBlank() }.joinToString(" · "), null) {
        MusicPlayer.start(this, MusicQueue.start(listOf(t) + (if (fav) MusicStore.state.favourites.filter { it.key != t.key } else emptyList()), 0, if (fav) "favourites" else "history")) }

    fun rebuild() {
        root.removeAllViews(); root.setBackgroundColor(HomeLook.bg); window?.decorView?.setBackgroundColor(HomeLook.bg)
        val bar = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; minimumHeight = dp(60); setPadding(dp(12), dp(6), dp(12), 0) }
        bar.addView(TextView(this).apply { text = "‹"; textSize = 26f; setTextColor(HomeLook.text); gravity = Gravity.CENTER; background = UiKit.bg(context, HomeLook.surface, 24); contentDescription = "Peeche"; setOnClickListener { finish() } },
            LinearLayout.LayoutParams(dp(48), dp(48)).apply { marginEnd = dp(12) })
        bar.addView(TextView(this).apply { text = "🎵 Friday Music"; textSize = sp(22f); setTextColor(HomeLook.text); typeface = Typeface.DEFAULT_BOLD }, LinearLayout.LayoutParams(0, -2, 1f))
        root.addView(bar)
        val sv = ScrollView(this)
        val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(14), 0, dp(14), dp(24)) }
        sv.addView(list); root.addView(sv, LinearLayout.LayoutParams(-1, 0, 1f))
        val st = MusicStore.state
        list.addView(TextView(this).apply { text = "Bolo: \"Tum Hi Ho chala\", \"Arijit ke gaane\", \"agla gaana\", \"isko favourite mein daal\", \"tere liye mix chala\", \"kuch naya suggest kar\". Kuch download nahi hota, sab online chalta hai."; textSize = sp(14f); setTextColor(HomeLook.dim); setPadding(dp(4), dp(4), dp(4), 0) })

        // v1.26 🩺 Music Doctor: screenshot this and send it — shows exactly why a song did/didn't play with the screen off
        val ds = MusicHooks.doctorStatus(this)
        list.addView(section("🩺 Music Doctor"))
        val dl = MusicDoctor.lines(ds)
        list.addView(row(if (ds.mode == "direct" || ds.mode == "local") "✅" else if (ds.mode == "embed") "⚠️" else "🩺", dl[0], dl.drop(1).filterNot { it.startsWith("✅ ") || it.startsWith("❌ ") }.joinToString(" · "), null, null))
        val doc = TextView(this).apply { text = dl.drop(1).filter { it.startsWith("✅ ") || it.startsWith("❌ ") }.joinToString("\n").ifBlank { "Koi gaana chalao, phir yahan report aayegi." }; textSize = sp(13f); setTextColor(HomeLook.dim); setPadding(dp(8), dp(6), dp(8), dp(6)); setTextIsSelectable(true) }
        list.addView(doc)
        if (!ds.battery) list.addView(row("🔋", "Fix: Battery Unrestricted karo", "Samsung screen off pe gaana rok deta hai", null) { MusicUi.openBattery(this) })
        if (!ds.notifs) list.addView(row("🔔", "Fix: Notification permission do", "Lock screen pe ⏯ ⏭ controls ke liye", null) {
            if (android.os.Build.VERSION.SDK_INT >= 33 && checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED) requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 4127)
            else try { startActivity(Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, packageName)) } catch (_: Exception) {} })
        list.addView(row("🔁", "Report saaf karo", "Naya gaana chala ke dobara dekho", null) { MusicDoctor.clear(); rebuild() })

        // v1.58 player screen + endless same-vibe autoplay
        list.addView(section("Player screen"))
        list.addView(row("📺", "Song bolte hi player screen kholo", if (Prefs.musicOpenScreen) "ON · gaana bolte hi bada player khulega (lock screen pe nahi)" else "OFF · sirf chat mein chhota card", Prefs.musicOpenScreen) { Prefs.musicOpenScreen = !Prefs.musicOpenScreen; rebuild() })
        list.addView(row("∞", "Same type ke gaane chalte raho", if (Prefs.musicSameVibe) "ON · list khatam hone se pehle isi type ke gaane khud jud jaayenge" else "OFF · list khatam to ruk jaayega", Prefs.musicSameVibe) { Prefs.musicSameVibe = !Prefs.musicSameVibe; rebuild() })
        if (MusicPlayer.current != null) list.addView(row("🎧", "Player kholo", MusicPlayer.current?.title.orEmpty(), null) { MusicScreen.open(this) })

        list.addView(section("Gaana kahan se chale"))
        list.addView(row("🌐", "Friday ke andar (online)", "Search karke yahin chalega, screen band ho tab bhi", st.pref == MusicCmd.Src.IN_APP) { MusicStore.update { it.copy(pref = MusicCmd.Src.IN_APP) } })
        list.addView(row("📱", "Phone ke gaane pehle", "Phone mein save gaana mila to wahi, warna online", st.pref == MusicCmd.Src.LOCAL) { MusicStore.update { it.copy(pref = MusicCmd.Src.LOCAL) } })
        val inst = MusicHooks.installed(this)
        val appLabel = MusicApps.byId(st.prefApp)?.label
        list.addView(row("📲", "Doosra music app" + (appLabel?.let { ": $it" } ?: ""), if (inst.isEmpty()) "Koi music app nahi mila (Spotify, YouTube Music, JioSaavn, Wynk, InnerTune…)" else "Phone mein: " + inst.mapNotNull { MusicApps.byId(it)?.label }.joinToString(", "), st.pref == MusicCmd.Src.EXTERNAL) { pickApp(inst) })

        val now = System.currentTimeMillis()
        val mixes = st.mixes(now)
        list.addView(section("🎧 Tere liye playlists"))
        if (mixes.isEmpty()) {
            val n = (Taste.MIN_FOR_MIXES - st.listens.filter { !it.skipped }.map { it.key }.toSet().size).coerceAtLeast(0)
            list.addView(row("⏳", "Playlist ban rahi hai", "Aur $n gaane suno — Friday teri pasand seekh ke \"Tere liye Mix\" khud banayega", null, null))
        } else for (m in mixes) list.addView(row("🎧", m.name, "${m.tracks.size} gaane · ${m.sub}", null) { MusicPlayer.start(this, MusicQueue.start(m.tracks, 0, m.name)) })
        val top = Taste.topArtists(st.profile(now), 3)
        if (top.isNotEmpty()) list.addView(TextView(this).apply { text = "Tere favourite singer: " + top.joinToString(", ") { a -> a.split(" ").joinToString(" ") { w -> w.replaceFirstChar { it.uppercase() } } }; textSize = sp(13f); setTextColor(HomeLook.dim); setPadding(dp(4), dp(4), 0, 0) })

        list.addView(section("❤️ Favourites (${st.favourites.size})"))
        if (st.favourites.isEmpty()) list.addView(row("🤍", "Abhi khaali", "Gaana chalte waqt bolo \"isko favourite mein daal\" ya card pe ❤️ dabao", null, null))
        else st.favourites.take(30).forEach { list.addView(songRow(it, true)) }

        list.addView(section("🕘 Haal hi mein suna (${st.history.size})"))
        if (st.history.isEmpty()) list.addView(row("🎵", "Abhi kuch nahi suna", "Bolo \"Tum Hi Ho chala\"", null, null))
        else st.history.take(20).forEach { list.addView(songRow(it, false)) }
        if (st.history.isNotEmpty() || st.listens.isNotEmpty()) list.addView(row("🧹", "History saaf karo", "Suna hua, pasand-napasand mita do (favourites bache rahenge)", null) {
            AlertDialog.Builder(this).setMessage("Gaano ki history aur Friday ki seekhi pasand mita doon?").setPositiveButton("Haan") { _, _ -> MusicStore.update { it.clearHistory() } }.setNegativeButton("Nahi", null).show() })

        list.addView(section("Background"))
        val exempt = try { Perms.batteryExempt(this) } catch (_: Throwable) { false }
        list.addView(row("🔋", if (exempt) "Battery: Unrestricted ✅" else "Screen band hone pe bhi gaana chale", if (exempt) "Samsung Friday ko nahi sulayega" else "Tap karo → Friday ko \"Unrestricted\" karo (Samsung gaana na roke)", null) { MusicUi.openBattery(this) })
        list.addView(row("ℹ️", "Kaise kaam karta hai", "Online gaane YouTube se stream hote hain (download nahi). Internet chahiye.", null) { howItWorks() })
    }

    private fun pickApp(inst: Set<String>) {
        val apps = MusicApps.ALL.filter { it.id in inst }
        if (apps.isEmpty()) { AlertDialog.Builder(this).setMessage("Phone mein Spotify / YouTube Music / JioSaavn / Wynk / InnerTune jaisa koi app nahi mila. Friday ke andar hi gaana chalega.").setPositiveButton("Theek hai", null).show(); return }
        AlertDialog.Builder(this).setTitle("Kis app mein gaana chale?").setItems(apps.map { it.label }.toTypedArray()) { _, i -> MusicStore.update { it.copy(pref = MusicCmd.Src.EXTERNAL, prefApp = apps[i].id) } }.setNegativeButton("Rehne do", null).show()
    }
    private fun howItWorks() {
        AlertDialog.Builder(this).setTitle("Friday Music").setMessage(
            "• Gaana bolo → Friday YouTube Music pe search karta hai (koi key nahi chahiye) aur seedha audio stream chalata hai. Phone mein kuch save nahi hota.\n" +
            "• Screen band / lock ho tab bhi chalta rehta hai (notification mein ⏮ ⏯ ⏭).\n" +
            "• Kisi gaane ka stream na mile to YouTube ka apna player chalta hai — usme ad aa sakta hai aur screen on rakhni padti hai.\n" +
            "• Friday bolta/sunta hai to gaana ruk jata hai, phir khud chalu.\n" +
            "• YouTube kabhi apna system badle to ye kuch din ke liye ruk sakta hai — tab update aayega.").setPositiveButton("Samajh gaya", null).show()
    }
}
