package com.nishant.jarvis

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.MediaStore
import android.view.ViewGroup
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.ImageView
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * v1.25 JARVIS Music — Android side. See Music.kt for the tested logic.
 *  - Online songs: keyless search (YouTube Music InnerTube WEB_REMIX → its "videos" filter → youtube.com results page), played in
 *    YouTube's official IFrame embed inside a WebView (YouTube's own ads/terms; nothing downloaded or cached by JARVIS).
 *  - Phone songs: MediaStore audio, Media3 ExoPlayer.  - External: Spotify / YouTube Music / JioSaavn / Wynk / InnerTune & forks.
 */
object MusicStore {
    private var file: File? = null
    @Volatile private var st: MusicState = MusicState()
    private val listeners = LinkedHashSet<() -> Unit>()
    private val main = Handler(Looper.getMainLooper())

    @Synchronized fun init(ctx: Context) {
        if (file != null) return
        file = File(File(ctx.filesDir, "music").apply { mkdirs() }, "music.json")
        st = try { MusicState.decode(file?.takeIf { it.exists() }?.readText()) } catch (_: Exception) { MusicState() }
    }
    @Synchronized fun reinit(ctx: Context) { file = null; st = MusicState(); init(ctx) }
    val state: MusicState get() = st
    @Synchronized fun update(f: (MusicState) -> MusicState) {
        st = f(st)
        try { val fl = file; if (fl != null) { val tmp = File(fl.path + ".tmp"); tmp.writeText(st.encode()); if (!tmp.renameTo(fl)) { fl.delete(); tmp.renameTo(fl) } } } catch (_: Exception) {}
        main.post { listeners.toList().forEach { try { it() } catch (_: Exception) {} } }
    }
    fun on(l: () -> Unit) { listeners.add(l) }
    fun off(l: () -> Unit) { listeners.remove(l) }
}

/** Keyless search (no API key, nothing from him). */
object MusicNet {
    private const val UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0 Safari/537.36"
    fun online(ctx: Context): Boolean = try { NaturalVoice.online(ctx) } catch (_: Throwable) { true }

    private fun post(url: String, body: String): String? = try {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 8000; c.readTimeout = 12000; c.requestMethod = "POST"; c.doOutput = true
        c.setRequestProperty("Content-Type", "application/json"); c.setRequestProperty("User-Agent", UA)
        c.setRequestProperty("Origin", "https://music.youtube.com"); c.setRequestProperty("Referer", "https://music.youtube.com/")
        c.outputStream.use { it.write(body.toByteArray()) }
        if (c.responseCode in 200..299) c.inputStream.bufferedReader().use { it.readText() } else null
    } catch (_: Exception) { null }

    private fun get(url: String): String? = try {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 8000; c.readTimeout = 12000; c.setRequestProperty("User-Agent", UA); c.setRequestProperty("Accept-Language", "en-IN,en;q=0.9")
        if (c.responseCode in 200..299) c.inputStream.bufferedReader().use { it.readText() } else null
    } catch (_: Exception) { null }

    data class Found(val tracks: List<Track>, val via: String, val corrected: String? = null)

    @Volatile private var visitor: String? = null
    private val streams = HashMap<String, Pair<MusicStream.Stream, Long>>()   // memory only, until the URL expires
    fun forget(id: String) { synchronized(streams) { streams.remove(id) } }

    /** v1.26: audio stream for [id] from the resolver chain ([MusicChain]: InnerTube clients → NewPipe → Invidious → Piped), each URL test-read
     *  with its own client's UA before use. [skip] = resolvers that already failed for this song. Null → use the embed. */
    fun stream(ctx: Context, id: String, skip: Set<String> = emptySet()): MusicStream.Stream? {
        if (skip.isEmpty()) synchronized(streams) { streams[id]?.let { (s, exp) -> if (System.currentTimeMillis() < exp) return s } }
        val s = MusicChain.resolve(ctx, id, skip) { post("https://music.youtube.com/youtubei/v1/search?prettyPrint=false", MusicParse.searchBody("hits", MusicParse.SONGS))?.let { MusicStream.visitorData(it) } }
        lastStatus = MusicDoctor.recent().takeLast(3).joinToString(" · ") { it.resolver + ": " + it.detail }
        if (s != null) synchronized(streams) { streams[id] = s to (System.currentTimeMillis() + (s.expiresSec - 300).coerceAtLeast(60) * 1000) }
        return s
    }
    @Volatile var lastStatus = ""

    /** Songs first (clean title/artist), then music videos, then the youtube.com results page. Ranked. */
    fun search(q: String, collection: Boolean): Found {
        val base = "https://music.youtube.com/youtubei/v1/search?prettyPrint=false"
        var corrected: String? = null
        post(base, MusicParse.searchBody(q, MusicParse.SONGS))?.let { if (visitor == null) visitor = MusicStream.visitorData(it); val r = MusicParse.innerTubeSearch(it); corrected = r.corrected
            if (r.tracks.isNotEmpty()) return Found(MusicRank.rank(q, r.tracks), "ytmusic", corrected) }
        post(base, MusicParse.searchBody(q, MusicParse.VIDEOS))?.let { val r = MusicParse.innerTubeSearch(it); if (corrected == null) corrected = r.corrected
            if (r.tracks.isNotEmpty()) return Found(MusicRank.rank(q, r.tracks), "ytmusic-videos", corrected) }
        get("https://www.youtube.com/results?search_query=" + java.net.URLEncoder.encode(if (collection) q else "$q song", "UTF-8"))?.let { val w = MusicParse.webResults(it)
            if (w.isNotEmpty()) return Found(MusicRank.rank(q, w), "youtube-web", corrected) }
        return Found(emptyList(), "", corrected)
    }

    /** YouTube Music's own radio for a song ("agla gaana" after a single title). */
    fun radio(id: String): List<Track> = post("https://music.youtube.com/youtubei/v1/next?prettyPrint=false", MusicParse.nextBody(id))?.let { MusicParse.innerTubeNext(it) } ?: emptyList()
}

/** Phone songs (READ_MEDIA_AUDIO, asked only the first time he wants a phone song). */
object LocalSongs {
    val PERM: String get() = if (Build.VERSION.SDK_INT >= 33) "android.permission.READ_MEDIA_AUDIO" else android.Manifest.permission.READ_EXTERNAL_STORAGE
    fun has(ctx: Context) = ctx.checkSelfPermission(PERM) == android.content.pm.PackageManager.PERMISSION_GRANTED
    fun rows(ctx: Context): List<LocalMatch.Row> {
        if (!has(ctx)) return emptyList()
        val out = ArrayList<LocalMatch.Row>()
        try {
            ctx.contentResolver.query(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                arrayOf(MediaStore.Audio.Media._ID, MediaStore.Audio.Media.TITLE, MediaStore.Audio.Media.ARTIST, MediaStore.Audio.Media.ALBUM, MediaStore.Audio.Media.DURATION),
                MediaStore.Audio.Media.IS_MUSIC + " != 0", null, MediaStore.Audio.Media.TITLE + " ASC")?.use { c ->
                while (c.moveToNext() && out.size < 5000) out.add(LocalMatch.Row(c.getLong(0), c.getString(1) ?: "", c.getString(2) ?: "", c.getString(3) ?: "", c.getLong(4)))
            }
        } catch (_: Exception) {}
        return out
    }
}

/** The YouTube IFrame player page calls these (kept by proguard-rules.pro). */
class MusicBridge {
    @JavascriptInterface fun onReady() { MusicPlayer.post { MusicPlayer.onYtReady() } }
    @JavascriptInterface fun onState(s: Int) { MusicPlayer.post { MusicPlayer.onYtState(s) } }
    @JavascriptInterface fun onError(code: Int) { MusicPlayer.post { MusicPlayer.onYtError(code) } }
    @JavascriptInterface fun onTime(pos: Double, dur: Double) { MusicPlayer.post { MusicPlayer.onYtTime(pos, dur) } }
}

/** One player for the whole app. Main thread only.
 *  engine "stream" = YouTube audio stream in ExoPlayer (keeps playing with the screen off, inside [MusicService]);
 *  "local" = phone song in ExoPlayer; "yt" = official YouTube embed (fallback when no stream could be resolved; needs the screen on). */
@SuppressLint("StaticFieldLeak")
@OptIn(markerClass = [UnstableApi::class])
object MusicPlayer {
    private val main = Handler(Looper.getMainLooper())
    fun post(r: () -> Unit) { main.post { try { r() } catch (_: Throwable) {} } }
    private var app: Context? = null
    @Volatile var playing = false; private set
    @Volatile var paused = false; private set
    @Volatile var engine = ""; private set          // "stream" | "local" | "yt" | "" (no session)
    @Volatile var loading = false; private set
    var posSec = 0.0; private set
    var durSec = 0.0; private set
    var lastError = ""; private set
    var note = ""; private set                     // e.g. fallback mode warning
    val gate = FocusGate()
    private var web: WebView? = null
    private var webReady = false
    private var pendingJs: String? = null
    private var exo: ExoPlayer? = null
    private var embedFails = 0
    private var refilling = false
    private val listeners = LinkedHashSet<() -> Unit>()
    private var stateHooked = false
    private var busySince = 0L
    private var token = 0
    private var tries403 = 0
    private var curKey = ""; private var maxPos = 0.0; private var endedNaturally = false

    val current: Track? get() = if (engine.isBlank()) null else MusicStore.state.queue.current
    val active: Boolean get() = engine.isNotBlank() && MusicStore.state.queue.current != null
    fun on(l: () -> Unit) { listeners.add(l) }
    fun off(l: () -> Unit) { listeners.remove(l) }
    private fun changed() { listeners.toList().forEach { try { it() } catch (_: Exception) {} }; MusicNotify.update() }

    fun init(ctx: Context) {
        app = ctx.applicationContext; MusicStore.init(ctx)
        if (!stateHooked) { stateHooked = true; try { Assistant.onState { s -> post { onAssistant(s) } } } catch (_: Throwable) {} }
    }

    // ---------------------------------------------------------------- JARVIS listening/speaking → pause, then resume
    private fun busy(s: JState = Assistant.state) = s == JState.LISTENING || s == JState.SPEAKING || s == JState.THINKING
    private fun onAssistant(s: JState) {
        if (!active) return
        val b = busy(s)
        if (b && busySince == 0L) { busySince = System.currentTimeMillis(); main.postDelayed(watchdog, 30_000) } else if (!b) busySince = 0L
        when (gate.onAssistant(b, playing || loading)) { "pause" -> enginePause(); "resume" -> engineResume() }
    }
    private val watchdog = Runnable { if (busySince > 0 && System.currentTimeMillis() - busySince >= 29_000) { busySince = 0L; if (gate.onAssistant(false, playing) == "resume") engineResume() } }

    // ---------------------------------------------------------------- progress ticker (ExoPlayer) + listen log
    private val ticker = object : Runnable { override fun run() {
        val p = exo
        if (p != null && (engine == "stream" || engine == "local")) { posSec = p.currentPosition / 1000.0; val d = p.duration; if (d > 0) durSec = d / 1000.0; if (posSec > maxPos) maxPos = posSec }
        if (active) main.postDelayed(this, 1000)
    } }
    private fun logListen() {
        val q = MusicStore.state.queue; val t = q.items.firstOrNull { it.key == curKey } ?: return
        val dur = if (durSec > 0) durSec.toInt() else t.durSec
        val played = maxPos.toInt()
        if (played < 3 && !endedNaturally) { curKey = ""; return }
        val completed = endedNaturally || (dur > 0 && played >= dur * 0.85)
        val cal = java.util.Calendar.getInstance()
        MusicStore.update { it.listened(Listen(t.key, t.title, t.artist, played, dur, completed, !completed && played < 30, cal.get(java.util.Calendar.HOUR_OF_DAY), System.currentTimeMillis(), Taste.lang(t.title, t.artist))) }
        curKey = ""
        MusicHooks.maybeMixCard()
    }

    // ---------------------------------------------------------------- YouTube embed (fallback)
    @SuppressLint("SetJavaScriptEnabled")
    fun ensureWeb(): WebView? {
        web?.let { return it }
        val ctx = app ?: return null
        return try {
            WebView(ctx).also { w ->
                w.settings.javaScriptEnabled = true
                w.settings.mediaPlaybackRequiresUserGesture = false
                w.settings.domStorageEnabled = true
                w.setBackgroundColor(0xFF000000.toInt())
                w.webChromeClient = WebChromeClient()
                w.webViewClient = WebViewClient()
                w.addJavascriptInterface(MusicBridge(), "JMusic")
                val html = ctx.assets.open("jmusic/player.html").bufferedReader().use { it.readText() }
                // YouTube asks embedded players to identify the app (HTTP Referer = https://<package>); the page's base URL does that.
                w.loadDataWithBaseURL("https://${ctx.packageName}/", html, "text/html", "utf-8", null)
                web = w
            }
        } catch (_: Throwable) { null }
    }
    private fun js(s: String) { val w = ensureWeb() ?: return; if (!webReady) { pendingJs = s; return }; try { w.evaluateJavascript(s, null) } catch (_: Throwable) {} }
    fun onYtReady() { webReady = true; pendingJs?.let { pendingJs = null; js(it) } }
    fun onYtState(s: Int) {
        if (engine != "yt") return
        when (s) {
            1 -> { playing = true; paused = false; loading = false; embedFails = 0; lastError = "" }
            2 -> { playing = false; paused = true }
            0 -> { playing = false; endedNaturally = true; next(user = false); return }
            else -> {}
        }
        changed()
    }
    fun onYtError(code: Int) {
        if (engine != "yt") return
        embedFails++; loading = false
        lastError = when (code) { 101, 150 -> "is gaane ko app ke andar chalana mana hai"; 100 -> "video hata diya gaya hai"; else -> "YouTube error $code" }
        if (MusicStream.fallback(embedFails) == MusicStream.Fallback.EMBED) { Assistant.addLog("SYS", "⚠ ${current?.title ?: "Gaana"}: $lastError — agla try kar raha hoon"); next(user = false) }
        else { val t = current; stop(silent = true)
            Assistant.say("Ye gaane Friday ke andar nahi chal paa rahe (YouTube ne roka). Bolo \"YouTube Music pe ${t?.title ?: "gaana"} chala\" ya \"phone se chala\".") }
    }
    fun onYtTime(p: Double, d: Double) { if (engine != "yt") return; posSec = p; if (d > 0) durSec = d; if (p > maxPos) maxPos = p }
    /** The mini-player's video slot (only used in embed-fallback mode; YouTube's terms want the embed visible while it plays). */
    fun attach(slot: ViewGroup) {
        val w = web ?: if (engine == "yt") ensureWeb() else null
        if (w == null) return
        if (w.parent === slot) return
        (w.parent as? ViewGroup)?.removeView(w)
        slot.addView(w, 0, FrameLayout.LayoutParams(-1, -1))
    }
    fun detach(slot: ViewGroup) { web?.let { if (it.parent === slot) slot.removeView(it) } }

    // ---------------------------------------------------------------- ExoPlayer (YouTube audio streams + phone songs)
    private fun ensureExo(): ExoPlayer? {
        exo?.let { return it }
        val ctx = app ?: return null
        return try {
            ExoPlayer.Builder(ctx).setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(), true)
                .setHandleAudioBecomingNoisy(true).setWakeMode(C.WAKE_MODE_NETWORK).build().also { p ->
                    p.addListener(object : Player.Listener {
                        override fun onIsPlayingChanged(isPlaying: Boolean) { if (engine != "local" && engine != "stream") return; playing = isPlaying; if (isPlaying) { paused = false; loading = false }; changed() }
                        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                            // audio focus taken by a call / another app → it paused us; JARVIS shows it as paused
                            if (!playWhenReady && (engine == "local" || engine == "stream")) { paused = true; changed() } }
                        override fun onPlaybackStateChanged(state: Int) { if ((engine == "local" || engine == "stream") && state == Player.STATE_ENDED) { endedNaturally = true; next(user = false) } }
                        override fun onPlayerError(error: androidx.media3.common.PlaybackException) { post { exoError(error) } }
                    })
                    exo = p
                }
        } catch (_: Throwable) { null }
    }
    private fun exoError(error: androidx.media3.common.PlaybackException) {
        val t = current ?: return
        if (engine == "stream") {
            val http = (error.cause as? androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException)?.responseCode ?: 0
            MusicDoctor.lastHttp = http
            MusicDoctor.log(MusicDoctor.Try(curVia.ifBlank { "stream" }, false, "playing: ${error.errorCodeName}" + if (http > 0) " HTTP $http" else ""))
            // v1.26: a refused stream → the NEXT resolver (not the embed); the embed only after every resolver failed for this song
            if (curVia.isNotBlank()) failedVia += curVia
            MusicNet.forget(t.id)
            if (failedVia.size < MusicResolve.ORDER.size && tries403 < 4) { tries403++; playStream(t, token, true); return }
            startEmbed(t, "stream nahi mila (${error.errorCodeName}${if (http > 0) " $http" else ""})"); return
        }
        if (engine == "local") { Assistant.addLog("SYS", "⚠ Phone ka gaana nahi chala: ${error.errorCodeName}"); next(user = false) }
    }

    // ---------------------------------------------------------------- controls
    fun start(ctx: Context, q: MusicQueue) {
        init(ctx)
        vibeGate.reset()                          // v1.58: a new song / singer = a new vibe; an old refill is dropped
        MusicStore.update { it.copy(queue = q) }
        engine = if (q.current?.source == "local") "local" else "stream"
        playCurrent()
    }

    private fun playCurrent() {
        val t = MusicStore.state.queue.current ?: return
        if (curKey.isNotBlank() && curKey != t.key) logListen()
        curKey = t.key; maxPos = 0.0; endedNaturally = false; tries403 = 0
        MusicStore.update { it.played(t) }
        val now = gate.startWhenFree(busy())
        posSec = 0.0; durSec = t.durSec.toDouble(); note = ""; lastError = ""
        val my = ++token
        if (t.source == "local") {
            stopEmbed()
            engine = "local"; MusicDoctor.lastMode = "local"; MusicDoctor.lastTitle = t.title
            ensureExo()?.let { p -> p.setMediaSource(ProgressiveMediaSource.Factory(DefaultDataSource.Factory(app!!)).createMediaSource(MediaItem.fromUri(Uri.parse(t.uri)))); p.prepare(); p.playWhenReady = now }
            playing = false; paused = !now; loading = now
        } else {
            engine = "stream"; loading = true; playing = false; paused = !now
            exo?.let { try { it.stop() } catch (_: Throwable) {} }
            stopEmbed()
            playStream(t, my, now)
        }
        MusicCards.nowPlaying(t)
        MusicNotify.start()
        main.removeCallbacks(ticker); main.post(ticker)
        changed()
        maybeRefill()
        prefetchNext()
    }
    /** Resolve the next song's stream early, so the change happens instantly even with the screen off. */
    private fun prefetchNext() {
        val ctx = app ?: return
        val n = MusicStore.state.queue.next()?.current ?: return
        if (n.source != "yt") return
        Thread { try { Thread.sleep(4000); MusicNet.stream(ctx, n.id) } catch (_: Throwable) {} }.start()
    }

    /** Resolve the audio stream off the main thread, then play it in ExoPlayer; no stream → official embed. */
    private fun playStream(t: Track, my: Int, now: Boolean) {
        val ctx = app ?: return
        // screen off between songs: keep the CPU awake just for the lookup (ExoPlayer holds its own lock while playing)
        try { (ctx.getSystemService(Context.POWER_SERVICE) as android.os.PowerManager).newWakeLock(android.os.PowerManager.PARTIAL_WAKE_LOCK, "jarvis:music-resolve").acquire(20_000) } catch (_: Throwable) {}
        Thread {
            if (failedKey != t.key) { failedKey = t.key; failedVia.clear() }
            val s = try { MusicNet.stream(ctx, t.id, failedVia.toSet()) } catch (_: Throwable) { null }
            post {
                if (my != token || current?.key != t.key) return@post
                if (s == null) { startEmbed(t, "stream resolve nahi hua"); return@post }
                curVia = s.client; MusicDoctor.lastMode = "direct"; MusicDoctor.lastVia = s.client; MusicDoctor.lastTitle = t.title
                val ds = MusicChain.factory(s)
                ensureExo()?.let { p ->
                    p.setMediaSource(ProgressiveMediaSource.Factory(ds).createMediaSource(MediaItem.fromUri(s.url)))
                    p.prepare(); p.playWhenReady = now && !gate.autoPaused
                }
                engine = "stream"; if (s.durMs > 0) durSec = s.durMs / 1000.0
                changed()
            }
        }.start()
    }

    @Volatile private var curVia = ""
    private val failedVia = java.util.Collections.synchronizedSet(LinkedHashSet<String>())
    @Volatile private var failedKey = ""
    private fun startEmbed(t: Track, why: String) {
        exo?.let { try { it.stop() } catch (_: Throwable) {} }
        MusicDoctor.lastMode = "embed"; MusicDoctor.lastVia = "YouTube player"; MusicDoctor.lastTitle = t.title; curVia = ""
        MusicNotify.start()   // keep the foreground media service up in embed mode too (keeps the process alive with the screen off)
        engine = "yt"; loading = true
        note = "⚠ Is gaane ka seedha stream nahi mila, YouTube player se chal raha hai — screen band karne pe ruk sakta hai."
        Assistant.addLog("SYS", "⚠ \"${t.title}\": $why — YouTube player se chala raha hoon (screen on rakhna)")
        if (!MainActivityVisible.visible && !MusicPlayerActivity.visible) app?.let { c -> try { c.startActivity(Intent(c, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)) } catch (_: Throwable) {} }
        val now = !gate.autoPaused && !busy()
        js("load('${t.id.replace("'", "")}', ${if (now) "true" else "false"})")
        changed()
    }
    private fun stopEmbed() { if (web != null && webReady) try { web?.evaluateJavascript("cmd('stop')", null) } catch (_: Throwable) {} }

    fun pause(user: Boolean = true) { if (user) gate.userPaused(); enginePause() }
    fun resume() { if (!active) return; gate.userPaused(); engineResume() }
    fun toggle() { if (playing || (loading && !paused)) pause() else resume() }
    private fun enginePause() {
        if (engine == "yt") js("cmd('pause')") else exo?.pause()
        playing = false; paused = true; changed()
    }
    private fun engineResume() {
        if (engine == "yt") js("cmd('play')") else exo?.let { p -> if (p.playbackState == Player.STATE_IDLE) p.prepare(); p.play() }
        paused = false; changed()
    }

    fun next(user: Boolean = true) {
        val q = MusicStore.state.queue
        val n = q.next(auto = !user)
        if (n != null) { MusicStore.update { it.copy(queue = n) }; playCurrent(); return }
        val last = q.current
        // end of list → his taste (recommendations), else YouTube Music radio of the last song
        val seed = if (last != null && last.source == "yt") last.id else Taste.seeds(MusicStore.state.profile(System.currentTimeMillis()), 1).firstOrNull()
        if (seed == null) { if (user) Assistant.addLog("Friday", "List khatam. Bolo kaunsa gaana chalaun 🎵"); logListen(); playing = false; paused = true; changed(); return }
        refill(seed, fresh = true) { added -> if (added) { MusicStore.state.queue.next()?.let { nq -> MusicStore.update { it.copy(queue = nq) }; playCurrent() } }
            else { Assistant.addLog("Friday", "Aur gaane nahi mile. Bolo kaunsa chalaun 🎵"); playing = false; paused = true; changed() } }
    }
    fun prev() {
        if (posSec > 6) { if (engine == "yt") js("cmd('seek',0)") else exo?.seekTo(0); return }
        val q = MusicStore.state.queue; val p = q.prev()
        if (p.index != q.index) { MusicStore.update { it.copy(queue = p) }; playCurrent() } else { if (engine == "yt") js("cmd('seek',0)") else exo?.seekTo(0) }
    }
    fun stop(silent: Boolean = false) {
        logListen()
        gate.userPaused(); token++
        try { exo?.stop() } catch (_: Throwable) {}
        stopEmbed()
        engine = ""; playing = false; paused = false; loading = false; note = ""
        main.removeCallbacks(ticker)
        MusicNotify.stop()
        changed()
        if (!silent) Assistant.addLog("SYS", "⏹ Gaana band")
    }
    /** "ye pasand nahi" → remember, skip. */
    fun dislikeAndSkip() { val t = current ?: return; MusicStore.update { it.dislike(t) }; next() }
    fun repeat(): Repeat { val r = MusicStore.state.queue.repeat.next(); MusicStore.update { it.copy(queue = it.queue.copy(repeat = r)) }; changed(); return r }
    fun shuffle(): Boolean { val on = !MusicStore.state.queue.shuffle; MusicStore.update { it.copy(queue = it.queue.withShuffle(on)) }; changed(); return on }
    fun volume(ctx: Context, up: Boolean) {
        try { val am = ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
            am.adjustStreamVolume(AudioManager.STREAM_MUSIC, if (up) AudioManager.ADJUST_RAISE else AudioManager.ADJUST_LOWER, AudioManager.FLAG_SHOW_UI)
            am.adjustStreamVolume(AudioManager.STREAM_MUSIC, if (up) AudioManager.ADJUST_RAISE else AudioManager.ADJUST_LOWER, 0) } catch (_: Throwable) {}
    }

    /** A single title gets YouTube Music's radio behind it, so "agla gaana" (and the screen-off autoplay) always has something.
     *  v1.58: with "Same type ke gaane chalte raho" ON (default) the queue never runs dry — ≤2 left → more of the same vibe. */
    private fun maybeRefill() {
        val q = MusicStore.state.queue; val t = q.current ?: return
        if (MusicVibe.enabled()) { if (MusicVibe.needsMore(q)) extendVibe(); return }
        if (t.source != "yt" || q.items.size - q.index > 3) return
        refill(t.id, fresh = false) {}
    }

    private val vibeGate = MusicVibe.Gate()
    /** v1.58: true while JARVIS is fetching more same-vibe songs (player screen shows "dhoondh raha hoon…"). */
    @Volatile var extending = false; private set
    private fun extendVibe() {
        if (refilling || extending) return
        val q0 = MusicStore.state.queue; val g = vibeGate.gen; val forVibe = q0.vibe
        val ctx = app
        extending = true; changed()
        Thread {
            val more = try { MusicVibe.extend(q0, MusicStore.state, { id -> MusicNet.radio(id) },
                { s -> if (ctx == null || MusicNet.online(ctx)) MusicNet.search(s, true).tracks else emptyList() }) } catch (_: Throwable) { emptyList() }
            post {
                extending = false
                val st = MusicStore.state
                if (!vibeGate.current(g, forVibe, st.queue)) { changed(); return@post }       // he asked for something new meanwhile
                val pick = MusicVibe.pick(more, st)                                           // re-check against what changed meanwhile
                if (pick.isNotEmpty()) MusicStore.update { it.copy(queue = it.queue.append(pick)) }
                changed()
            }
        }.start()
    }

    /** v1.58 player screen: drag the seek bar. */
    fun seekTo(sec: Double) {
        if (!active) return
        val s = sec.coerceAtLeast(0.0)
        if (engine == "yt") js("cmd('seek',${s.toInt()})") else exo?.seekTo((s * 1000).toLong())
        posSec = s; changed()
    }
    /** v1.58 player screen: tap a song in "Agle gaane". */
    fun jumpTo(index: Int) {
        val q = MusicStore.state.queue
        if (index !in q.items.indices || index == q.index) return
        MusicStore.update { it.copy(queue = it.queue.jump(index)) }
        playCurrent()
    }
    private fun refill(id: String, fresh: Boolean, done: (Boolean) -> Unit) {
        if (refilling) { done(false); return }
        refilling = true
        Thread { val more = try { MusicNet.radio(id) } catch (_: Throwable) { emptyList() }
            post { refilling = false
                val st = MusicStore.state
                val pick = if (fresh) Taste.fresh(more, st.profile(System.currentTimeMillis()), st.heard() - st.queue.items.map { it.key }.toSet()).ifEmpty { more } else more.filterNot { it.key in st.disliked }
                val before = st.queue.items.size
                if (pick.isNotEmpty()) MusicStore.update { it.copy(queue = it.queue.append(pick)) }
                done(MusicStore.state.queue.items.size > before) } }.start()
    }

    /** For screenshots/tests: show a session without playing anything. */
    fun debugShow(ctx: Context, q: MusicQueue, isPlaying: Boolean, eng: String = "stream") {
        init(ctx); MusicStore.update { it.copy(queue = q) }; engine = eng; playing = isPlaying; paused = !isPlaying; loading = false; posSec = 83.0; durSec = (q.current?.durSec ?: 0).toDouble(); changed()
    }
    fun debugReset() { engine = ""; playing = false; paused = false; loading = false; changed() }
}

/** The now-playing card in the JARVIS chat (one card, kept at the end, updated in place). */
object MusicCards {
    /** "No result" card: 3 closest songs as buttons. */
    fun suggest(list: List<Track>) { try { ChatStore.card(ChatLog.Card(ChatLog.Kind.MUSIC, "music:sugg:${System.currentTimeMillis()}", "Shayad ye gaane?", list.joinToString(" · ") { it.title }, "sugg", list.joinToString("\n") { it.toJson().toString() }), "Friday") } catch (_: Throwable) {} }
    const val KEY = "music:now"
    fun nowPlaying(t: Track) { try {
        val sub = listOf(t.artist, if (t.source == "local") "📱 Phone se" else "🌐 Online").filter { it.isNotBlank() }.joinToString(" · ")
        ChatStore.card(ChatLog.Card(ChatLog.Kind.MUSIC, KEY, t.title, sub, t.key, t.thumb), "Friday")
    } catch (_: Throwable) {} }
    /** Buttons re-render from the player's state; nothing to store. */
    fun refresh() {}
}

/** Notification media controls (play/pause, next, previous, close) + lock-screen session. */
object MusicNotify {
    const val CH = "jarvis_music"; const val ID = 4125
    const val A_TOGGLE = "com.nishant.jarvis.music.TOGGLE"; const val A_NEXT = "com.nishant.jarvis.music.NEXT"; const val A_PREV = "com.nishant.jarvis.music.PREV"; const val A_CLOSE = "com.nishant.jarvis.music.CLOSE"
    private var session: MediaSession? = null
    private var started = false
    private var art: Pair<String, Bitmap>? = null

    private fun ctx(): Context? = try { Assistant.app } catch (_: Throwable) { null }
    fun start() { val c = ctx() ?: return
        if (!started) { started = true; try { if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(Intent(c, MusicService::class.java)) else c.startService(Intent(c, MusicService::class.java)) } catch (_: Throwable) { started = false; update() } }
        else update() }
    fun stop() { val c = ctx() ?: return; started = false
        try { c.stopService(Intent(c, MusicService::class.java)) } catch (_: Throwable) {}
        try { (c.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).cancel(ID) } catch (_: Throwable) {}
        try { session?.isActive = false } catch (_: Throwable) {} }
    fun update() { val c = ctx() ?: return; if (!MusicPlayer.active) return
        try { (c.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).notify(ID, build(c)) } catch (_: Throwable) {} }

    private fun pi(c: Context, a: String, code: Int) = PendingIntent.getBroadcast(c, code, Intent(c, MusicReceiver::class.java).setAction(a), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    private fun session(c: Context): MediaSession = session ?: MediaSession(c, "Friday Music").also { s ->
        s.setCallback(object : MediaSession.Callback() {
            override fun onPlay() { MusicPlayer.post { MusicPlayer.resume() } }
            override fun onPause() { MusicPlayer.post { MusicPlayer.pause() } }
            override fun onSkipToNext() { MusicPlayer.post { MusicPlayer.next() } }
            override fun onSkipToPrevious() { MusicPlayer.post { MusicPlayer.prev() } }
            override fun onStop() { MusicPlayer.post { MusicPlayer.stop() } }
            override fun onMediaButtonEvent(i: Intent): Boolean = (try { V146J2Headset.onButton(c, i) } catch (_: Throwable) { false }) || super.onMediaButtonEvent(i)   // v1.46 headset → JARVIS
        }); session = s }

    fun build(c: Context): Notification {
        val nm = c.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= 26) nm.createNotificationChannel(NotificationChannel(CH, "Friday Music", NotificationManager.IMPORTANCE_LOW).apply { setShowBadge(false) })
        val t = MusicPlayer.current
        val s = session(c)
        try {
            s.setMetadata(MediaMetadata.Builder().putString(MediaMetadata.METADATA_KEY_TITLE, t?.title ?: "Friday Music").putString(MediaMetadata.METADATA_KEY_ARTIST, t?.artist ?: "")
                .also { b -> art?.takeIf { it.first == t?.key }?.let { b.putBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART, it.second) } }.build())
            s.setPlaybackState(PlaybackState.Builder().setActions(PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_PLAY_PAUSE or PlaybackState.ACTION_SKIP_TO_NEXT or PlaybackState.ACTION_SKIP_TO_PREVIOUS or PlaybackState.ACTION_STOP)
                .setState(if (MusicPlayer.playing) PlaybackState.STATE_PLAYING else PlaybackState.STATE_PAUSED, (MusicPlayer.posSec * 1000).toLong(), 1f).build())
            s.isActive = true
        } catch (_: Throwable) {}
        val open = PendingIntent.getActivity(c, 7, Intent(c, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE)
        val b = (if (Build.VERSION.SDK_INT >= 26) Notification.Builder(c, CH) else @Suppress("DEPRECATION") Notification.Builder(c))
            .setSmallIcon(R.drawable.ic_stat_jarvis).setContentTitle(t?.title ?: "Friday Music").setContentText(t?.artist?.ifBlank { null } ?: if (t?.source == "local") "Phone se" else "Online")
            .setContentIntent(open).setOngoing(MusicPlayer.playing).setVisibility(Notification.VISIBILITY_PUBLIC).setShowWhen(false)
            .addAction(Notification.Action.Builder(android.graphics.drawable.Icon.createWithResource(c, android.R.drawable.ic_media_previous), "Pichla", pi(c, A_PREV, 1)).build())
            .addAction(Notification.Action.Builder(android.graphics.drawable.Icon.createWithResource(c, if (MusicPlayer.playing) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play), if (MusicPlayer.playing) "Ruko" else "Chalao", pi(c, A_TOGGLE, 2)).build())
            .addAction(Notification.Action.Builder(android.graphics.drawable.Icon.createWithResource(c, android.R.drawable.ic_media_next), "Agla", pi(c, A_NEXT, 3)).build())
            .addAction(Notification.Action.Builder(android.graphics.drawable.Icon.createWithResource(c, android.R.drawable.ic_menu_close_clear_cancel), "Band", pi(c, A_CLOSE, 4)).build())
            .setStyle(Notification.MediaStyle().setMediaSession(s.sessionToken).setShowActionsInCompactView(0, 1, 2))
        art?.takeIf { it.first == t?.key }?.let { b.setLargeIcon(it.second) }
        if (t != null && t.thumb.startsWith("https://") && art?.first != t.key) Thumbs.load(t.thumb) { bmp -> if (bmp != null) { art = t.key to bmp; update() } }
        return b.build()
    }
}

class MusicReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        MusicPlayer.post {
            when (intent.action) {
                MusicNotify.A_TOGGLE -> MusicPlayer.toggle(); MusicNotify.A_NEXT -> MusicPlayer.next(); MusicNotify.A_PREV -> MusicPlayer.prev(); MusicNotify.A_CLOSE -> MusicPlayer.stop()
            }
        }
    }
}

/** Keeps the app alive while a song plays (media-playback foreground service) and shows the controls. */
class MusicService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        try {
            val n = MusicNotify.build(this)
            if (Build.VERSION.SDK_INT >= 29) startForeground(MusicNotify.ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK) else startForeground(MusicNotify.ID, n)
        } catch (_: Throwable) { stopSelf() }
        return START_NOT_STICKY
    }
}

/** Small thumbnail cache (memory only; nothing written to the phone). */
object Thumbs {
    private val cache = object : android.util.LruCache<String, Bitmap>(24) {}
    private val main = Handler(Looper.getMainLooper())
    val offline: Boolean get() = Build.FINGERPRINT == "robolectric"
    fun cached(url: String): Bitmap? = cache.get(url)
    /** Tests / previews: a ready bitmap for [url]. */
    fun put(url: String, b: Bitmap) { cache.put(url, b) }
    fun load(url: String, done: (Bitmap?) -> Unit) {
        if (url.isBlank()) { done(null); return }
        cache.get(url)?.let { done(it); return }
        if (offline) { done(null); return }
        Thread { val b = try { val c = URL(url).openConnection() as HttpURLConnection; c.connectTimeout = 6000; c.readTimeout = 8000; c.inputStream.use { BitmapFactory.decodeStream(it) } } catch (_: Exception) { null }
            if (b != null) cache.put(url, b); main.post { done(b) } }.start()
    }
    fun into(iv: ImageView, url: String) { iv.tag = url; load(url) { b -> if (b != null && iv.tag == url) iv.setImageBitmap(b) } }
}

/** Runs a parsed music command (from HomeHooks, i.e. chat + voice). */
object MusicHooks {
    @Volatile var askPerm: ((String) -> Unit)? = null       // MainActivity asks READ_MEDIA_AUDIO
    private var pending: MusicCmd.Cmd.Play? = null

    fun ctx(c: Context): MusicCmd.Ctx {
        MusicPlayer.init(c)
        return MusicCmd.Ctx(MusicPlayer.active, MusicPlayer.active && !MusicPlayer.playing, isOther = { s -> isOther(c, s) })
    }
    /** "Instagram chalao" is an app, not a song. */
    private fun isOther(c: Context, s: String): Boolean = try {
        val a = Actions.findApp(s); a != null && TextUtil.matchScore(s, a.label) >= 0.86
    } catch (_: Throwable) { false }

    fun installed(c: Context): Set<String> = MusicApps.ALL.filter { a -> a.pkgs.any { p -> try { c.packageManager.getPackageInfo(p, 0); true } catch (_: Exception) { false } } }.map { it.id }.toSet()
    private fun pkgOf(c: Context, id: String): String? = MusicApps.byId(id)?.pkgs?.firstOrNull { p -> try { c.packageManager.getPackageInfo(p, 0); true } catch (_: Exception) { false } }

    fun run(c: Context, cmd: MusicCmd.Cmd) {
        MusicPlayer.init(c)
        when (cmd) {
            is MusicCmd.Cmd.Play -> play(c, cmd)
            MusicCmd.Cmd.Favourites -> playLiked(c, null)
            MusicCmd.Cmd.Mix -> { val mixes = MusicStore.state.mixes(System.currentTimeMillis()); val mix = mixes.firstOrNull { it.id == "for_you" } ?: mixes.firstOrNull()
                if (mix != null) { MusicPlayer.start(c, MusicQueue.start(mix.tracks, 0, mix.name)); MusicScreen.maybeOpen(c); Assistant.say("🎧 ${mix.name}: ${mix.tracks.size} gaane, teri pasand se.") }
                else { val f = MusicStore.state.favourites
                    val n = (Taste.MIN_FOR_MIXES - MusicStore.state.listens.filter { !it.skipped }.map { it.key }.toSet().size).coerceAtLeast(1)
                    if (f.isNotEmpty()) { MusicPlayer.start(c, MusicQueue.start(f, 0, "favourites")); Assistant.say("Teri playlist abhi ban rahi hai (aur $n gaane sun le). Tab tak tere ${f.size} favourite chala raha hoon ❤️") }
                    else Assistant.say("Teri playlist abhi ban rahi hai 🎧 Kuch din gaane sun, $n aur gaano ke baad Friday khud \"Tere liye Mix\" bana dega. Abhi koi gaana bolo, jaise \"Tum Hi Ho chala\".") } }
            is MusicCmd.Cmd.Recommend -> recommend(c, cmd.similar)
            MusicCmd.Cmd.Dislike -> { val t = MusicPlayer.current; if (t == null) Assistant.say("Abhi koi gaana nahi chal raha.") else { MusicPlayer.dislikeAndSkip(); quiet("👎 \"${t.title}\" ab kam aayega. Agla chala raha hoon") } }
            MusicCmd.Cmd.ClearHistory -> { MusicStore.update { it.clearHistory() }; Assistant.say("Gaano ki history aur pasand-napasand saaf kar di. Favourites bache hain.") }
            MusicCmd.Cmd.Next -> { MusicPlayer.next(); quiet("⏭ Agla gaana") }
            MusicCmd.Cmd.Prev -> { MusicPlayer.prev(); quiet("⏮ Pichla gaana") }
            MusicCmd.Cmd.Pause -> { MusicPlayer.pause(); quiet("⏸ Ruk gaya") }
            MusicCmd.Cmd.Resume -> { MusicPlayer.resume(); quiet("▶️ Chala diya") }
            MusicCmd.Cmd.Stop -> { MusicPlayer.stop(silent = true); Assistant.say("Gaana band kar diya.") }
            MusicCmd.Cmd.Repeat -> Assistant.say(MusicText.repeat(MusicPlayer.repeat()))
            MusicCmd.Cmd.Shuffle -> Assistant.say(if (MusicPlayer.shuffle()) "🔀 Shuffle ON." else "Shuffle band, list order mein.")
            MusicCmd.Cmd.WhatsPlaying -> Assistant.say(MusicText.now(MusicPlayer.current, MusicPlayer.playing))
            MusicCmd.Cmd.Doctor -> { Assistant.say(MusicDoctor.speak(doctorStatus(c)))
                try { c.startActivity(Intent(c, MusicSettingsActivity::class.java).putExtra("doctor", true).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (_: Throwable) {} }
            MusicCmd.Cmd.AddFavourite -> { val t = MusicPlayer.current
                if (t == null) Assistant.say("Abhi koi gaana nahi chal raha.") else { MusicStore.update { it.addFav(t) }; MusicCards.nowPlaying(t); Assistant.say("❤️ \"${t.title}\" favourites mein daal diya.") } }
            is MusicCmd.Cmd.Volume -> { MusicPlayer.volume(c, cmd.up); quiet(if (cmd.up) "🔊 Awaaz badha di" else "🔉 Awaaz kam kar di") }
        }
    }
    /** v1.58 "mere favourite song chala" / "like wale gaane chala": ALL liked songs, shuffled ([first] = start with this one), on the
     *  player screen; when they run out, same-vibe autoplay carries on from the liked songs (never stops). */
    const val NO_LIKES = "Abhi koi gaana like nahi kiya — player pe ♥ dabao"
    fun likedQueue(favs: List<Track>, first: Track?, rnd: kotlin.random.Random = kotlin.random.Random.Default): MusicQueue {
        val rest = favs.filter { it.key != first?.key }.shuffled(rnd)
        return MusicQueue.start(listOfNotNull(first) + rest, 0, LIKED_ORIGIN)
    }
    const val LIKED_ORIGIN = "❤️ Pasand ke gaane"
    fun playLiked(c: Context, first: Track?, speak: Boolean = true) {
        val f = MusicStore.state.favourites
        if (f.isEmpty()) { if (speak) Assistant.say(NO_LIKES); return }
        MusicPlayer.start(c, likedQueue(f, first))
        MusicScreen.maybeOpen(c)
        if (speak) Assistant.say(if (first != null) "❤️ \"${first.title}\" chala raha hoon, phir baaki pasand ke gaane." else "❤️ Tere ${f.size} pasand ke gaane shuffle mein. Khatam hone pe isi type ke aur chalenge.")
    }

    /** "kuch naya suggest kar" (his taste) / "aisa hi aur chala" (like the current song). Radio of seeds, minus what he already heard. */
    fun recommend(c: Context, similar: Boolean) {
        val st = MusicStore.state; val now = System.currentTimeMillis()
        val cur = MusicPlayer.current
        val seeds = if (similar && cur != null && cur.source == "yt") listOf(cur.id) else Taste.seeds(st.profile(now), 3).ifEmpty { listOfNotNull(cur?.takeIf { it.source == "yt" }?.id) }
        if (!MusicNet.online(c)) { Assistant.say(MusicSource.NO_NET); return }
        if (seeds.isEmpty()) { Assistant.say("Pehle 2-4 gaane sun lo, phir main teri pasand ke naye gaane dhoondh dunga 🎧 Abhi bolo, jaise \"Arijit ke gaane chala\"."); return }
        Assistant.addLog("SYS", "🔎 Teri pasand ke naye gaane dhoondh raha hoon…")
        Thread {
            val cands = seeds.flatMap { try { MusicNet.radio(it) } catch (_: Throwable) { emptyList() } }
            MusicPlayer.post {
                val s2 = MusicStore.state
                val heard = s2.heard() - (if (similar) emptySet() else emptySet())
                val list = Taste.fresh(cands, s2.profile(System.currentTimeMillis()), heard + listOfNotNull(cur?.key))
                if (list.isEmpty()) { Assistant.say("Abhi naye gaane nahi mile, thodi der baad try karo."); return@post }
                MusicPlayer.start(c, MusicQueue.start(list, 0, if (similar) "aise hi gaane" else "naye gaane")); MusicScreen.maybeOpen(c)
                Assistant.say((if (similar) "🎵 Isi tarah ke ${list.size} gaane" else "✨ Teri pasand ke ${list.size} naye gaane") + ", pehla \"${list[0].title}\"" + (if (list[0].artist.isNotBlank()) " (${list[0].artist})" else "") + ".")
            }
        }.start()
    }

    /** Once a day, when the taste mixes exist: "🎧 Tere liye nayi playlist bani" card. */
    fun maybeMixCard() {
        val st = MusicStore.state
        val day = java.text.SimpleDateFormat("yyyyMMdd", java.util.Locale.ROOT).format(java.util.Date()).toInt()
        if (st.mixDay == day) return
        val mixes = st.mixes(System.currentTimeMillis()); if (mixes.isEmpty()) return
        MusicStore.update { it.copy(mixDay = day) }
        try { ChatStore.card(ChatLog.Card(ChatLog.Kind.MUSIC, "music:mix:$day", "Tere liye nayi playlist bani 🎧", mixes.joinToString(" · ") { "${it.name} (${it.tracks.size})" }, "mix:${mixes[0].id}", ""), "Friday") } catch (_: Throwable) {}
    }

    /** One-time: Samsung One UI kills background apps; "Unrestricted" battery keeps the song going with the screen off. */
    @Volatile var askBattery: (() -> Unit)? = null
    @Volatile var askNotifs: (() -> Unit)? = null
    /** v1.26 Music Doctor status (what the last song used, resolver tries, battery + notification permission). */
    fun doctorStatus(c: Context): MusicDoctor.Status {
        val batt = try { Perms.batteryExempt(c) } catch (_: Throwable) { false }
        val notifs = (Build.VERSION.SDK_INT < 33 || c.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) == android.content.pm.PackageManager.PERMISSION_GRANTED) &&
            try { (c.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).areNotificationsEnabled() } catch (_: Throwable) { true }
        return MusicDoctor.Status(MusicDoctor.lastMode, MusicDoctor.lastVia, MusicDoctor.lastTitle, MusicDoctor.lastHttp, batt, notifs, MusicDoctor.recent())
    }
    fun maybeAskBattery(c: Context) {
        try { askNotifs?.invoke() } catch (_: Throwable) {}   // v1.26: notification controls need POST_NOTIFICATIONS on Android 13+
        if (MusicStore.state.battAsked || Perms.batteryExempt(c)) return
        val ask = askBattery ?: return
        MusicStore.update { it.copy(battAsked = true) }; ask()
    }

    private fun quiet(line: String) { Assistant.addLog("Friday", line); try { Assistant.resumeWake() } catch (_: Throwable) {} }

    fun play(c: Context, cmd: MusicCmd.Cmd.Play) {
        val st = MusicStore.state
        val online = MusicNet.online(c)
        val inst = installed(c)
        val needLocal = cmd.src == MusicCmd.Src.LOCAL || (cmd.app == null && cmd.src == null && st.pref == MusicCmd.Src.LOCAL) || !online
        if (needLocal && !LocalSongs.has(c)) {
            val ask = askPerm
            if (ask != null) { pending = cmd; ask(LocalSongs.PERM); Assistant.say("Phone ke gaane dhoondhne ke liye permission do — 'Allow' dabao."); return }
            if (cmd.src == MusicCmd.Src.LOCAL || !online) {
                pending = cmd
                try { c.startActivity(Intent(c, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP).putExtra(EXTRA_ASK_AUDIO, true)) } catch (_: Throwable) {}
                Assistant.say("Phone ke gaane ke liye ek permission chahiye, Friday khol raha hoon."); return
            }
        }
        Assistant.addLog("SYS", "🔎 \"${cmd.label}\" dhoondh raha hoon…")
        Thread {
            val local = if (needLocal) try { LocalMatch.find(cmd.query, LocalSongs.rows(c)) } catch (_: Throwable) { emptyList() } else emptyList()
            val pick = MusicSource.pick(cmd, st.pref, st.prefApp, inst, online, local.isNotEmpty())
            val found = if (pick.plan == MusicSource.Plan.InApp || (pick.plan is MusicSource.Plan.External && (pick.plan as MusicSource.Plan.External).appId in MusicApps.YTM_FRONTENDS && online))
                try { MusicNet.search(cmd.query, cmd.collection) } catch (_: Throwable) { MusicNet.Found(emptyList(), "") } else MusicNet.Found(emptyList(), "")
            MusicPlayer.post { finish(c, cmd, pick, local, found) }
        }.start()
    }

    private fun finish(c: Context, cmd: MusicCmd.Cmd.Play, pick: MusicSource.Pick, local: List<Track>, found: MusicNet.Found) {
        if (pick.note.isNotBlank()) Assistant.addLog("SYS", "⚠ ${pick.note}")
        when (val p = pick.plan) {
            MusicSource.Plan.NoInternet -> Assistant.say(MusicSource.NO_NET)
            MusicSource.Plan.Local -> {
                if (local.isEmpty()) { Assistant.say("Phone mein \"${cmd.label}\" jaisa koi gaana nahi mila."); return }
                MusicPlayer.start(c, MusicQueue.start(local, 0, "local")); MusicScreen.maybeOpen(c)
                Assistant.say(MusicText.playing(local[0], cmd.collection, cmd.label) + " (phone se)")
            }
            is MusicSource.Plan.External -> handoff(c, p.appId, cmd, found.tracks.firstOrNull()?.id)
            MusicSource.Plan.InApp -> {
                val tracks = found.tracks
                if (tracks.isEmpty()) {
                    val pool = MusicStore.state.history + MusicStore.state.favourites + local
                    val sugg = MusicRank.closest(cmd.query, pool)
                    val line = if (found.corrected != null && sugg.isEmpty()) "\"${cmd.label}\" nahi mila. Shayad aap \"${found.corrected}\" bolna chahte the? Bolo \"${found.corrected} chala\"." else MusicText.none(cmd.label, sugg)
                    if (sugg.isNotEmpty()) MusicCards.suggest(sugg)
                    Assistant.say(line); return
                }
                val q = if (cmd.collection) MusicQueue.start(tracks.take(25), 0, cmd.label) else MusicQueue.start(listOf(tracks[0]), 0, cmd.label)
                MusicPlayer.start(c, q)
                MusicScreen.maybeOpen(c)          // v1.58: the song opens on its own screen (setting "Song bolte hi player screen kholo")
                maybeAskBattery(c)
                val weak = !cmd.collection && MusicRank.weak(cmd.query, tracks[0])
                Assistant.say(MusicText.playing(tracks[0], cmd.collection, cmd.label) + if (weak && tracks.size > 1) ". Agar ye nahi tha to bolo \"agla gaana\"." else "")
            }
        }
    }

    /** Hand the song to an installed app; tries the standard "play from search", then the app's own link, then just opens it. */
    fun handoff(c: Context, appId: String, cmd: MusicCmd.Cmd.Play, videoId: String?) {
        val pkg = pkgOf(c, appId) ?: run { Assistant.say("${MusicApps.byId(appId)?.label ?: appId} phone mein nahi mila."); return }
        val label = MusicApps.byId(appId)?.label ?: appId
        if (MusicPlayer.active && MusicPlayer.playing) MusicPlayer.pause()
        for (w in MusicApps.ways(appId, pkg, cmd.query, videoId)) {
            val i = when (w.kind) {
                "search" -> Intent(MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH).setPackage(pkg).putExtra(android.app.SearchManager.QUERY, w.query)
                    .putExtra(MediaStore.EXTRA_MEDIA_FOCUS, if (cmd.collection) "vnd.android.cursor.item/artist" else "vnd.android.cursor.item/audio").also { if (!cmd.collection) it.putExtra(MediaStore.EXTRA_MEDIA_TITLE, w.query) }
                "view" -> Intent(Intent.ACTION_VIEW, Uri.parse(w.data)).setPackage(pkg)
                else -> c.packageManager.getLaunchIntentForPackage(pkg) ?: continue
            }.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            val ok = try { if (w.kind == "launch" || c.packageManager.queryIntentActivities(i, 0).isNotEmpty()) { c.startActivity(i); true } else false } catch (_: Exception) { false }
            if (ok) { Assistant.say(if (w.kind == "launch") "$label khol diya, wahan \"${cmd.label}\" search kar lo." else "🎵 $label pe \"${cmd.label}\" chala raha hoon."); return }
        }
        Assistant.say("$label nahi khula.")
    }

    fun onPermResult(c: Context, granted: Boolean) {
        val p = pending ?: return; pending = null
        if (granted) play(c, p) else Assistant.say("Permission nahi mili, isliye phone ke gaane nahi dikh rahe. Online gaana chalane ke liye bas naam bolo.")
    }

    /** A now-playing card button. */
    fun cardAction(c: Context, card: ChatLog.Card, action: String) {
        MusicPlayer.init(c)
        val isNow = MusicPlayer.current?.key == card.ref
        when (action) {
            "toggle" -> if (isNow) MusicPlayer.toggle() else replay(c, card)
            "next" -> if (MusicPlayer.active) MusicPlayer.next() else replay(c, card)
            "prev" -> if (MusicPlayer.active) MusicPlayer.prev() else replay(c, card)
            "fav" -> { val t = MusicStore.state.history.firstOrNull { it.key == card.ref } ?: MusicPlayer.current ?: return
                MusicStore.update { it.toggleFav(t) }; Assistant.addLog("SYS", if (MusicStore.state.isFav(t)) "❤️ \"${t.title}\" favourites mein" else "💔 \"${t.title}\" favourites se hataya"); MusicPlayer.post { ChatStore.card(card) } }
            "play" -> replay(c, card)
            "mix" -> run(c, MusicCmd.Cmd.Mix)
            "sugg" -> { val list = card.extra.split("\n").mapNotNull { try { Track.of(org.json.JSONObject(it)) } catch (_: Exception) { null } }
                if (list.isNotEmpty()) { MusicPlayer.start(c, MusicQueue.start(list, 0, "suggest")); Assistant.addLog("Friday", "🎵 \"${list[0].title}\" chala raha hoon") } }
        }
    }
    private fun replay(c: Context, card: ChatLog.Card) {
        val t = (MusicStore.state.history + MusicStore.state.favourites).firstOrNull { it.key == card.ref } ?: return
        MusicPlayer.start(c, MusicQueue.start(listOf(t), 0, "card"))
    }
    const val EXTRA_ASK_AUDIO = "ask_audio_perm"
}
