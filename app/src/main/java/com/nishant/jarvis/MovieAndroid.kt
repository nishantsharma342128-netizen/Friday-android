package com.nishant.jarvis

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView

/**
 * v1.68 voice movies (Android half of [MovieCore]). Legal sources only: official apps / sites (deep link or search page),
 * the official YouTube IFrame player, and Internet Archive public-domain MP4s. Free sources first.
 */
object MovieAndroid {
    /** Gemini call (system, user, grounded) → reply text, or null. Replaced in tests with a canned reply. */
    @Volatile var llm: (String, String, Boolean) -> String? = { system, user, grounded ->
        if (Prefs.apiKey.isBlank()) null
        else try { com.nishant.jarvis.os.KarenAi.raw("movieandroid", system, user, if (grounded) Prefs.FALLBACK_MODELS.ifEmpty { PowerPack.ROUTER_MODELS } else PowerPack.ROUTER_MODELS, 300, 0.0, null, grounded) } catch (e: Exception) { Err.log("Movie", e); null }
    }
    /** HTTP GET → body, or null. Replaced in tests. */
    @Volatile var http: (String) -> String? = { url -> try { Net.get(url) } catch (e: Exception) { Err.log("Movie", e); null } }
    @Volatile var lastPlan: List<MovieCore.Target> = emptyList(); private set

    private val main = Handler(Looper.getMainLooper())
    /** A bare candidate that the classifier said is NOT a title goes on to chat once without asking again. */
    @Volatile private var passThrough: String? = null

    fun installedPkg(ctx: Context, p: MovieCore.Platform): String? = p.pkgs.firstOrNull { pkg -> try { ctx.packageManager.getPackageInfo(pkg, 0); true } catch (_: Exception) { false } }

    /** Assistant.handleText hook (before the other tool layers). */
    fun handleVoice(ctx: Context, text: String): Boolean {
        val ask = MovieCore.parse(text) ?: return false
        run(ctx, ask)
        return true
    }

    fun run(ctx: Context, ask: MovieCore.Ask) {
        RouteProbe.hit("tool", "movie")
        when (ask) {
            is MovieCore.Ask.Play -> play(ctx, ask.title, ask.platform)
            is MovieCore.Ask.Save -> {
                WatchLaterStore.add(ctx, ask.title)
                Assistant.say("${ask.title} watch later list mein daal di. Bolo \"watchlist se ${ask.title} chalao\" jab dekhni ho.")
            }
            is MovieCore.Ask.Remove -> {
                val hit = WatchLaterStore.remove(ctx, ask.title)
                Assistant.say(if (hit != null) "${hit.title} watch later list se hata di." else "${ask.title} watch later list mein nahi mili.")
            }
            MovieCore.Ask.ShowList -> {
                val list = WatchLaterStore.list(ctx)
                Assistant.say(WatchLater.speak(list))
                Actions.launch(Intent(ctx, WatchLaterActivity::class.java))
            }
            is MovieCore.Ask.PlayFromList -> {
                val list = WatchLaterStore.list(ctx)
                val item = ask.title?.let { WatchLater.find(list, it) } ?: ask.index?.let { WatchLater.at(list, it) }
                if (item == null) Assistant.say(if (list.isEmpty()) WatchLater.speak(list) else "Ye movie watch later list mein nahi mili. " + WatchLater.speak(list))
                else play(ctx, item.title, MovieCore.platformOf(item.platform))
            }
        }
    }

    /**
     * Bare title ("Karen, Pushpa 2"): called where an utterance fell through to chat (Cmd.Ai). Short, verb-less text is classified by
     * Gemini; a title plays, anything else goes on to [orElse] (the normal chat answer).
     */
    fun maybeBareTitle(ctx: Context, text: String, orElse: () -> Unit) {
        if (passThrough == text) { passThrough = null; orElse(); return }
        if (MovieCore.bareCandidate(text) == null || Prefs.apiKey.isBlank()) { orElse(); return }
        Assistant.io.execute {
            val play = try { resolveBare(text) } catch (e: Throwable) { Err.log("Movie", e); null }
            main.post { if (play != null) run(ctx, play) else orElse() }
        }
    }

    /** Blocking: the classifier's verdict for a bare utterance (uses [llm]). */
    fun resolveBare(text: String): MovieCore.Ask.Play? {
        if (MovieCore.bareCandidate(text) == null) return null
        return MovieCore.bareDecision(text, llm(MovieCore.CLASSIFY_SYSTEM, MovieCore.classifyPrompt(text), false))
    }

    fun play(ctx: Context, title: String, explicit: MovieCore.Platform?) {
        if (title.isBlank()) { Assistant.say("Kaunsi movie chalaun? Naam bolo."); return }
        Assistant.addLog("SYS", "🎬 ${title}" + (explicit?.let { " · ${it.label}" } ?: "") + " dhoondh rahi hoon…")
        try { Assistant.thinking(true) } catch (_: Throwable) {}
        Assistant.io.execute {
            val plan = try { resolve(title, explicit) { installedPkg(ctx, it) } } catch (e: Throwable) { Err.log("Movie", e); MovieCore.plan(title, explicit, null) { installedPkg(ctx, it) } }
            main.post { try { Assistant.thinking(false) } catch (_: Throwable) {}; open(ctx, title, plan) }
        }
    }

    /**
     * Blocking resolution (network via [llm] / [http]). Order: in-app free source when the lookup points to one
     * (YouTube official upload / Internet Archive public domain), then the platform plan. Offline → the fixed free-first plan.
     */
    fun resolve(title: String, explicit: MovieCore.Platform?, installed: (MovieCore.Platform) -> String?): List<MovieCore.Target> {
        val avail = if (explicit == null) MovieCore.parseAvail(llm(MovieCore.AVAIL_SYSTEM, MovieCore.availPrompt(title), true)) else null
        val out = ArrayList<MovieCore.Target>()
        // v1.72: from the home-screen widget a play only opens the official OTT app / site (no in-app players)
        val ottOnly = try { KarenWidgetSession.ottOnly() } catch (_: Throwable) { false }
        val inApp = MovieCore.wantsInApp(explicit, avail)
        if (!ottOnly && (inApp == MovieCore.Platform.ARCHIVE || (explicit == null && avail == null))) archive(title)?.let { out.add(it) }
        if (!ottOnly && inApp == MovieCore.Platform.YOUTUBE) youtube(title, avail?.url)?.let { out.add(MovieCore.Target.YouTubeEmbed(it)) }
        out.addAll(MovieCore.plan(title, explicit, avail, installed))
        val res = if (ottOnly) KarenWidgetCore.ottOnly(out) else out
        lastPlan = res
        return res
    }

    /** Internet Archive public-domain film → its MP4 (null when there is no legal match). */
    fun archive(title: String): MovieCore.Target.ArchiveFile? {
        val doc = MovieCore.pickArchive(title, MovieCore.parseArchiveSearch(http(MovieCore.archiveSearchUrl(title)))) ?: return null
        val mp4 = MovieCore.pickArchiveMp4(doc.identifier, http(MovieCore.archiveMetaUrl(doc.identifier))) ?: return null
        return MovieCore.Target.ArchiveFile(doc.identifier, mp4, doc.title)
    }

    /** Official YouTube upload id: from the lookup URL, the YouTube Data API (only if he saved a key), else Gemini; checked with oEmbed. */
    fun youtube(title: String, url: String?): String? {
        val key = try { Prefs.youtubeKey } catch (_: Throwable) { "" }
        val id = MovieCore.youtubeId(url)
            ?: (if (key.isNotBlank()) MovieCore.parseYtSearch(http(MovieCore.ytSearchApi(title, key))) else null)
            ?: MovieCore.parseYtId(llm(MovieCore.YT_ID_SYSTEM, MovieCore.ytIdPrompt(title), true))
            ?: return null
        return id.takeIf { MovieCore.oembedOk(http(MovieCore.oembedUrl(it))) }
    }

    private fun open(ctx: Context, title: String, plan: List<MovieCore.Target>) {
        for (t in plan) {
            val ok = when (t) {
                is MovieCore.Target.ArchiveFile -> Actions.launch(MoviePlayerActivity.mp4(ctx, t.mp4Url, title, MovieCore.Platform.ARCHIVE.searchUrl(title)))
                is MovieCore.Target.YouTubeEmbed -> Actions.launch(MoviePlayerActivity.youtube(ctx, t.videoId, title))
                is MovieCore.Target.Open -> {
                    val i = Intent(Intent.ACTION_VIEW, Uri.parse(t.url)).addCategory(Intent.CATEGORY_BROWSABLE)
                    if (t.pkg != null && Actions.launch(Intent(i).setPackage(t.pkg))) true
                    else if (t.pkg != null && Actions.launch(ctx.packageManager.getLaunchIntentForPackage(t.pkg) ?: Intent())) true   // app with no search deep link (e.g. Airtel Xstream) → just open it
                    else Actions.launch(i)
                }
            }
            if (ok) {
                Assistant.say(MovieCore.sayOpening(title, t))
                Assistant.addLog("SYS", "🎬 $title → ${t.platform.label}" + if (t.inApp) " (app mein)" else "")
                return
            }
        }
        Assistant.say("$title abhi khol nahi payi. Internet check karo, ya bolo \"YouTube pe $title movie chalao\".")
    }
}

/** Watch Later list in SharedPreferences "karen_watchlist" (JSON; case-insensitive de-dupe). */
object WatchLaterStore {
    private const val FILE = "karen_watchlist"; private const val KEY = "items"
    private fun sp(ctx: Context) = ctx.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)
    fun list(ctx: Context): List<WatchLater.Item> = WatchLater.fromJson(sp(ctx).getString(KEY, "[]"))
    private fun put(ctx: Context, l: List<WatchLater.Item>) { sp(ctx).edit().putString(KEY, WatchLater.toJson(l)).apply() }
    fun add(ctx: Context, title: String, platform: String? = null): List<WatchLater.Item> =
        WatchLater.add(list(ctx), WatchLater.Item(title.trim(), platform, System.currentTimeMillis())).also { put(ctx, it) }
    fun remove(ctx: Context, title: String): WatchLater.Item? { val (l, hit) = WatchLater.remove(list(ctx), title); if (hit != null) put(ctx, l); return hit }
}

/** v1.68: full-screen in-app movie player — ExoPlayer for Internet Archive public-domain MP4s, the official YouTube IFrame player for YouTube. */
class MoviePlayerActivity : Activity() {
    companion object {
        const val EXTRA_MODE = "mode"; const val EXTRA_URL = "url"; const val EXTRA_ID = "id"; const val EXTRA_TITLE = "title"; const val EXTRA_FALLBACK = "fallback"
        fun mp4(ctx: Context, url: String, title: String, fallback: String) = Intent(ctx, MoviePlayerActivity::class.java)
            .putExtra(EXTRA_MODE, "mp4").putExtra(EXTRA_URL, url).putExtra(EXTRA_TITLE, title).putExtra(EXTRA_FALLBACK, fallback)
        fun youtube(ctx: Context, id: String, title: String) = Intent(ctx, MoviePlayerActivity::class.java)
            .putExtra(EXTRA_MODE, "yt").putExtra(EXTRA_ID, id).putExtra(EXTRA_TITLE, title)
    }
    private var player: ExoPlayer? = null
    private var web: WebView? = null
    private var custom: View? = null
    private lateinit var root: FrameLayout

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        root = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        setContentView(root)
        immersive()
        val title = intent.getStringExtra(EXTRA_TITLE).orEmpty()
        when (intent.getStringExtra(EXTRA_MODE)) {
            "mp4" -> {
                val url = intent.getStringExtra(EXTRA_URL)
                if (url == null || !MovieCore.Platform.ARCHIVE.owns(url)) { finish(); return }   // only archive.org public-domain files
                playMp4(url, title)
            }
            "yt" -> {
                val id = intent.getStringExtra(EXTRA_ID)
                if (!MovieCore.isVideoId(id)) { finish(); return }
                playYouTube(id!!)
            }
            else -> finish()
        }
    }

    private fun playMp4(url: String, title: String) {
        val pv = PlayerView(this).apply { useController = true; setShowSubtitleButton(false); keepScreenOn = true }
        root.addView(pv, FrameLayout.LayoutParams(-1, -1))
        val p = ExoPlayer.Builder(this).build()
        player = p; pv.player = p
        p.setMediaItem(MediaItem.Builder().setUri(url).setMediaId(title).build())
        p.addListener(object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) {
                Toast.makeText(this@MoviePlayerActivity, "Video chal nahi paya — Internet Archive page khol rahi hoon", Toast.LENGTH_LONG).show()
                intent.getStringExtra(EXTRA_FALLBACK)?.let { f -> try { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(f))) } catch (_: Exception) {} }
                finish()
            }
        })
        p.prepare(); p.playWhenReady = true
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun playYouTube(id: String) {
        val w = WebView(this)
        web = w
        w.settings.javaScriptEnabled = true
        w.settings.domStorageEnabled = true
        w.settings.mediaPlaybackRequiresUserGesture = false
        w.setBackgroundColor(Color.BLACK)
        w.webViewClient = object : WebViewClient() {
            // the embed may only navigate inside YouTube's own player; anything else opens outside the app
            override fun shouldOverrideUrlLoading(view: WebView, req: WebResourceRequest): Boolean {
                val u = req.url.toString()
                if (u.startsWith("https://www.youtube.com/embed/") || u.startsWith("https://www.youtube-nocookie.com/embed/")) return false
                try { startActivity(Intent(Intent.ACTION_VIEW, req.url)) } catch (_: Exception) {}
                return true
            }
        }
        w.webChromeClient = object : WebChromeClient() {
            override fun onShowCustomView(view: View, callback: CustomViewCallback) {
                custom = view; root.addView(view, FrameLayout.LayoutParams(-1, -1)); w.visibility = View.GONE; immersive()
            }
            override fun onHideCustomView() { custom?.let { root.removeView(it) }; custom = null; w.visibility = View.VISIBLE }
        }
        root.addView(w, FrameLayout.LayoutParams(-1, -1))
        // official IFrame player; the page's origin is the app id (YouTube needs a referrer for embeds)
        val html = "<!doctype html><html><head><meta name=viewport content='width=device-width,initial-scale=1'>" +
            "<style>html,body{margin:0;height:100%;background:#000}iframe{position:fixed;inset:0;width:100%;height:100%;border:0}</style></head><body>" +
            "<iframe src='${MovieCore.embedUrl(id)}&origin=https://com.nishant.friday' allow='autoplay; encrypted-media; fullscreen; picture-in-picture' allowfullscreen></iframe></body></html>"
        w.loadDataWithBaseURL("https://com.nishant.friday/", html, "text/html", "utf-8", null)
        // escape hatch: the same video in the YouTube app (some uploads block embedding)
        root.addView(TextView(this).apply {
            text = "▶ YouTube app"; setTextColor(Color.WHITE); textSize = 12f; setPadding(24, 12, 24, 12); setBackgroundColor(0x66000000)
            setOnClickListener { try { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.youtube.com/watch?v=$id"))); finish() } catch (_: Exception) {} }
        }, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.END))
    }

    private fun immersive() {
        if (Build.VERSION.SDK_INT >= 30) window.insetsController?.let {
            it.hide(WindowInsets.Type.systemBars()); it.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        } else @Suppress("DEPRECATION") { window.decorView.systemUiVisibility = (View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY) }
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (custom != null) { web?.webChromeClient?.onHideCustomView(); return }
        @Suppress("DEPRECATION") super.onBackPressed()
    }
    override fun onPause() { super.onPause(); player?.pause(); web?.onPause() }
    override fun onResume() { super.onResume(); web?.onResume(); immersive() }
    override fun onDestroy() {
        player?.release(); player = null
        web?.let { (it.parent as? ViewGroup)?.removeView(it); it.destroy() }; web = null
        super.onDestroy()
    }
}

/** v1.68: the Watch Later screen — tap = play (same flow as voice), long press = remove. */
class WatchLaterActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) { super.onCreate(savedInstanceState); render() }
    override fun onResume() { super.onResume(); render() }
    private fun render() {
        val (root, c, foot) = UiKit.screen(this); setContentView(root); Perms.applyInsets(root)
        c.addView(UiKit.appBar(this, "🍿 Watch later", { finish() }))
        c.addView(UiKit.helper(this, "Bolo: \"Jawan watchlist mein daal do\" · \"watchlist se Jawan chalao\" · \"Jawan watchlist se hata do\". Tap = chalao, long press = hatao. Sirf legal sources (free pehle)."))
        val list = WatchLaterStore.list(this)
        if (list.isEmpty()) c.addView(UiKit.helper(this, "Abhi list khaali hai."))
        for (item in list) {
            val row = UiKit.valueRow(this, "🎬", item.title, item.platform?.let { MovieCore.platformOf(it)?.label ?: it }, "▶ Chalao") {
                MovieAndroid.play(this, item.title, MovieCore.platformOf(item.platform))
            }
            row.setOnLongClickListener {
                WatchLaterStore.remove(this, item.title)
                Toast.makeText(this, "${item.title} hata di", Toast.LENGTH_SHORT).show(); render(); true
            }
            c.addView(row)
        }
        foot.addView(UiKit.secondary(this, "Band karo") { finish() })
    }
}
