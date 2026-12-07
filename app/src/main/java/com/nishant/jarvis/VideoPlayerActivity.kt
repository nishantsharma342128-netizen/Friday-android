package com.nishant.jarvis

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.view.Gravity
import android.view.SurfaceView
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.ArrayAdapter
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.exoplayer.ExoPlayer

/**
 * v0.9.0 Friday video player (MX-style, for the videos on the phone). Opened from Settings (Editing) or by "video chalao" in the Friday chat.
 * Plays through the app's own ExoPlayer (media3 1.6.1): play/pause, seek (±10 s and the bar), speed, audio track, embedded subtitle tracks,
 * and side-loaded SRT / WebVTT. No online source: only files on this phone (MediaStore list, or a file he picks).
 */
class VideoPlayerActivity : Activity() {

    companion object {
        const val REQ_PERM = 9041
        const val REQ_PICK = 9042
        const val REQ_SUB = 9043
        const val EXTRA_PICK = "pick"
    }

    private val ui = Handler(Looper.getMainLooper())
    private var player: ExoPlayer? = null
    private lateinit var root: FrameLayout
    private lateinit var libView: LinearLayout
    private lateinit var playView: FrameLayout
    private lateinit var libStatus: TextView
    private lateinit var libList: ListView
    private lateinit var surface: SurfaceView
    private lateinit var titleLbl: TextView
    private lateinit var timeLbl: TextView
    private lateinit var seek: SeekBar
    private lateinit var playBtn: TextView
    private lateinit var speedBtn: TextView
    private lateinit var controls: LinearLayout

    private val library = ArrayList<Pair<Uri, String>>()
    private var videoUri: Uri? = null
    private var videoName = ""
    private var speedIdx = 2
    private var userSeeking = false
    private var pendingSubLabel: String? = null
    private val sideSubs = ArrayList<MediaItem.SubtitleConfiguration>()

    private val tick = object : Runnable {
        override fun run() {
            val p = player
            if (p != null && playView.visibility == View.VISIBLE) {
                val pos = p.currentPosition.coerceAtLeast(0L)
                val dur = p.duration.let { if (it == C.TIME_UNSET || it < 0L) 0L else it }
                if (!userSeeking) seek.progress = VideoPlayerCore.barPos(pos, dur)
                timeLbl.text = VideoPlayerCore.timeText(pos) + " / " + VideoPlayerCore.timeText(dur)
            }
            ui.postDelayed(this, 500L)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        root = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        setContentView(root)
        buildLibrary()
        buildPlayer()
        root.addView(libView, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        root.addView(playView, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        playView.visibility = View.GONE
        val u = intent?.data
        if (u != null) {
            openUri(u, displayName(u))
        } else {
            showLibrary()
            if (intent?.getBooleanExtra(EXTRA_PICK, false) == true) pickFile()
            loadLibrary()
        }
        ui.post(tick)
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private fun button(label: String, onClick: () -> Unit): TextView = TextView(this).apply {
        text = label; textSize = 15f; setTextColor(Color.WHITE); gravity = Gravity.CENTER
        setPadding(dp(12), dp(10), dp(12), dp(10)); setBackgroundColor(0x44FFFFFF)
        setOnClickListener { onClick() }
    }

    // ---------------------------------------------------------------- library (phone videos + file picker)

    private fun buildLibrary() {
        libView = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setBackgroundColor(Color.BLACK); setPadding(dp(16), dp(36), dp(16), dp(12))
        }
        libView.addView(TextView(this).apply { text = "Friday video player"; textSize = 22f; setTextColor(Color.WHITE); typeface = Typeface.DEFAULT_BOLD })
        libView.addView(TextView(this).apply {
            text = "Phone ki videos. MP4, MKV, WebM, TS (phone jo decode kare vahi chalega). Speed, audio track, subtitles (SRT/VTT)."
            textSize = 13f; setTextColor(0xFFBDBDBD.toInt()); setPadding(0, dp(4), 0, dp(10))
        })
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        row.addView(button("📂 File chuno") { pickFile() }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        row.addView(button("🔄 Phone ki videos") { loadLibrary() }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { leftMargin = dp(8) })
        libView.addView(row)
        libStatus = TextView(this).apply { textSize = 13f; setTextColor(0xFFBDBDBD.toInt()); setPadding(0, dp(10), 0, dp(6)) }
        libView.addView(libStatus)
        libList = ListView(this).apply { divider = null; setBackgroundColor(Color.BLACK) }
        libView.addView(libList, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        libList.setOnItemClickListener { _, _, pos, _ -> library.getOrNull(pos)?.let { openUri(it.first, it.second) } }
    }

    private fun mediaPerm(): String = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_VIDEO else Manifest.permission.READ_EXTERNAL_STORAGE

    private fun loadLibrary() {
        if (checkSelfPermission(mediaPerm()) != PackageManager.PERMISSION_GRANTED) {
            libStatus.text = "Phone ki videos dekhne ke liye permission do. Ya 📂 se ek video chuno."
            requestPermissions(arrayOf(mediaPerm()), REQ_PERM)
            return
        }
        library.clear()
        try {
            val proj = arrayOf(MediaStore.Video.Media._ID, MediaStore.Video.Media.DISPLAY_NAME)
            contentResolver.query(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, proj, null, null,
                MediaStore.Video.Media.DATE_ADDED + " DESC")?.use { c ->
                val idI = c.getColumnIndexOrThrow(MediaStore.Video.Media._ID)
                val nI = c.getColumnIndexOrThrow(MediaStore.Video.Media.DISPLAY_NAME)
                while (c.moveToNext() && library.size < 500) {
                    val uri = ContentUris.withAppendedId(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, c.getLong(idI))
                    library.add(uri to (c.getString(nI) ?: "video"))
                }
            }
        } catch (e: Exception) {
            libStatus.text = "Phone ki video list nahi padh paayi. 📂 se video chuno."
        }
        libList.adapter = object : ArrayAdapter<String>(this, android.R.layout.simple_list_item_1, library.map { it.second }) {
            override fun getView(position: Int, convertView: View?, parent: ViewGroup): View =
                (super.getView(position, convertView, parent) as TextView).apply {
                    setTextColor(Color.WHITE); setPadding(dp(8), dp(12), dp(8), dp(12)); textSize = 15f
                }
        }
        libStatus.text = if (library.isEmpty()) "Phone pe koi video nahi mili. 📂 se video chuno." else "${library.size} videos"
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        if (requestCode == REQ_PERM) loadLibrary()
    }

    private fun showLibrary() {
        player?.pause()
        playView.visibility = View.GONE
        libView.visibility = View.VISIBLE
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    // ---------------------------------------------------------------- player

    private fun buildPlayer() {
        playView = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        surface = SurfaceView(this)
        playView.addView(surface, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        surface.setOnClickListener { controls.visibility = if (controls.visibility == View.VISIBLE) View.GONE else View.VISIBLE }

        controls = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setBackgroundColor(0xB0000000.toInt()); setPadding(dp(12), dp(8), dp(12), dp(12))
        }
        val top = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        top.addView(button("✕") { showLibrary() })
        titleLbl = TextView(this).apply { setTextColor(Color.WHITE); textSize = 14f; maxLines = 1; setPadding(dp(10), 0, 0, 0) }
        top.addView(titleLbl, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        top.addView(button("📂") { pickFile() })
        controls.addView(top)

        seek = SeekBar(this).apply { max = 1000 }
        seek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(bar: SeekBar?, progress: Int, fromUser: Boolean) {
                if (fromUser) { val d = player?.duration ?: 0L; if (d > 0L) timeLbl.text = VideoPlayerCore.timeText(d * progress / 1000L) + " / " + VideoPlayerCore.timeText(d) }
            }
            override fun onStartTrackingTouch(bar: SeekBar?) { userSeeking = true }
            override fun onStopTrackingTouch(bar: SeekBar?) {
                userSeeking = false
                val p = player ?: return
                val d = p.duration
                if (d > 0L) p.seekTo(d * (seek.progress.toLong()) / 1000L)
            }
        })
        controls.addView(seek)
        timeLbl = TextView(this).apply { setTextColor(0xFFBDBDBD.toInt()); textSize = 12f; setPadding(dp(2), 0, 0, dp(6)) }
        controls.addView(timeLbl)

        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        fun cell(v: View) = row.addView(v, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { setMargins(dp(3), 0, dp(3), 0) })
        cell(button("⏪10") { player?.let { it.seekTo(VideoPlayerCore.seekTarget(it.currentPosition, -10_000L, it.duration)) } })
        playBtn = button("▶") { togglePlay() }
        cell(playBtn)
        cell(button("10⏩") { player?.let { it.seekTo(VideoPlayerCore.seekTarget(it.currentPosition, 10_000L, it.duration)) } })
        speedBtn = button("1x") { pickSpeed() }
        cell(speedBtn)
        cell(button("🔊 Audio") { trackMenu(C.TRACK_TYPE_AUDIO, "Audio track", emptyList()) })
        cell(button("CC Subtitle") { trackMenu(C.TRACK_TYPE_TEXT, "Subtitles", listOf("📄 Subtitle file chuno (.srt / .vtt)" to { pickSub() }, "🚫 Subtitle band" to { disableText() })) })
        controls.addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(6) })
        playView.addView(controls, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM))
    }

    private fun ensurePlayer(): ExoPlayer {
        player?.let { return it }
        val p = ExoPlayer.Builder(this).setSeekBackIncrementMs(10_000L).setSeekForwardIncrementMs(10_000L).build()
        p.setVideoSurfaceView(surface)
        p.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                playBtn.text = if (isPlaying) "⏸" else "▶"
                if (isPlaying) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            }
            override fun onPlaybackStateChanged(state: Int) {
                if (state == Player.STATE_ENDED) playBtn.text = "▶"
            }
            override fun onTracksChanged(tracks: Tracks) { applyPendingSub(tracks) }
            override fun onPlayerError(error: PlaybackException) {
                playBtn.text = "▶"
                Toast.makeText(this@VideoPlayerActivity, "Ye video is phone pe nahi chal rahi (format ya codec phone ke decoder mein nahi). ${error.errorCodeName}", Toast.LENGTH_LONG).show()
            }
        })
        player = p
        return p
    }

    private fun itemFor(uri: Uri): MediaItem = MediaItem.Builder().setUri(uri).setMediaId(uri.toString()).setSubtitleConfigurations(sideSubs.toList()).build()

    private fun openUri(uri: Uri, name: String) {
        videoUri = uri; videoName = name; sideSubs.clear(); pendingSubLabel = null
        titleLbl.text = name
        libView.visibility = View.GONE
        playView.visibility = View.VISIBLE
        controls.visibility = View.VISIBLE
        val p = ensurePlayer()
        p.setMediaItem(itemFor(uri))
        p.setPlaybackSpeed(VideoPlayerCore.SPEEDS[speedIdx])
        p.prepare()
        p.playWhenReady = true
    }

    private fun togglePlay() {
        val p = player ?: return
        if (p.isPlaying) p.pause() else { if (p.playbackState == Player.STATE_ENDED) p.seekTo(0L); p.play() }
    }

    private fun pickSpeed() {
        val labels = VideoPlayerCore.SPEEDS.map { VideoPlayerCore.speedLabel(it) }.toTypedArray()
        AlertDialog.Builder(this).setTitle("Speed").setItems(labels) { _, w ->
            speedIdx = w
            player?.setPlaybackSpeed(VideoPlayerCore.SPEEDS[w])
            speedBtn.text = VideoPlayerCore.speedLabel(VideoPlayerCore.SPEEDS[w])
        }.show()
    }

    /** Lists the tracks of [type] the current file has; a tap selects one (ExoPlayer's own override). */
    private fun trackMenu(type: Int, title: String, extra: List<Pair<String, () -> Unit>>) {
        val p = player
        if (p == null || videoUri == null) { Toast.makeText(this, "Pehle koi video chuniye", Toast.LENGTH_SHORT).show(); return }
        val names = ArrayList<String>()
        val actions = ArrayList<() -> Unit>()
        for ((label, act) in extra) { names.add(label); actions.add(act) }
        var n = 0
        for (g in p.currentTracks.groups) {
            if (g.type != type) continue
            for (i in 0 until g.length) {
                val f = g.getTrackFormat(i)
                n++
                val ok = g.isTrackSupported(i)
                val base = VideoPlayerCore.trackLabel(n, f.language, f.label, if (type == C.TRACK_TYPE_AUDIO) f.channelCount else 0)
                names.add(if (ok) base else "$base (phone nahi chala sakta)")
                actions.add {
                    val pp = player ?: return@add
                    pp.trackSelectionParameters = pp.trackSelectionParameters.buildUpon()
                        .setTrackTypeDisabled(type, false)
                        .setOverrideForType(TrackSelectionOverride(g.mediaTrackGroup, i))
                        .build()
                }
            }
        }
        if (names.isEmpty()) {
            Toast.makeText(this, if (type == C.TRACK_TYPE_AUDIO) "Is video mein audio track nahi mila" else "Is video mein subtitle track nahi mila", Toast.LENGTH_SHORT).show()
            return
        }
        AlertDialog.Builder(this).setTitle(title).setItems(names.toTypedArray()) { _, w -> actions.getOrNull(w)?.invoke() }.show()
    }

    private fun disableText() {
        val p = player ?: return
        p.trackSelectionParameters = p.trackSelectionParameters.buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true).build()
    }

    /** After a side-loaded SRT/VTT is added, select its text track by the label it was given. */
    private fun applyPendingSub(tracks: Tracks) {
        val want = pendingSubLabel ?: return
        val p = player ?: return
        for (g in tracks.groups) {
            if (g.type != C.TRACK_TYPE_TEXT) continue
            for (i in 0 until g.length) {
                if (g.getTrackFormat(i).label == want) {
                    p.trackSelectionParameters = p.trackSelectionParameters.buildUpon()
                        .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                        .setOverrideForType(TrackSelectionOverride(g.mediaTrackGroup, i)).build()
                    pendingSubLabel = null
                    return
                }
            }
        }
    }

    private fun addSub(uri: Uri) {
        val name = displayName(uri)
        if (!VideoPlayerCore.isSubName(name)) {
            Toast.makeText(this, "Ye subtitle file nahi lagti. .srt ya .vtt chuniye.", Toast.LENGTH_LONG).show()
            return
        }
        try { contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) } catch (_: Exception) {}
        val label = name
        sideSubs.add(MediaItem.SubtitleConfiguration.Builder(uri)
            .setMimeType(VideoPlayerCore.subMime(name)).setLabel(label).setLanguage("und")
            .setSelectionFlags(C.SELECTION_FLAG_DEFAULT).build())
        pendingSubLabel = label
        val p = ensurePlayer()
        val pos = p.currentPosition.coerceAtLeast(0L)
        val uriNow = videoUri ?: return
        p.setMediaItem(itemFor(uriNow), pos)
        p.prepare()
        p.playWhenReady = true
        Toast.makeText(this, "Subtitle lagi: $name", Toast.LENGTH_SHORT).show()
    }

    // ---------------------------------------------------------------- file picking

    private fun pickFile() {
        val i = Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("video/*")
        try { startActivityForResult(i, REQ_PICK) } catch (_: Exception) { Toast.makeText(this, "File chooser nahi khul paaya", Toast.LENGTH_SHORT).show() }
    }

    private fun pickSub() {
        val i = Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*")
            .putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("application/x-subrip", "text/vtt", "text/plain", "application/octet-stream"))
        try { startActivityForResult(i, REQ_SUB) } catch (_: Exception) { Toast.makeText(this, "File chooser nahi khul paaya", Toast.LENGTH_SHORT).show() }
    }

    @Deprecated("framework callback")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (resultCode != RESULT_OK) return
        val uri = data?.data ?: return
        when (requestCode) {
            REQ_PICK -> {
                try { contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) } catch (_: Exception) {}
                openUri(uri, displayName(uri))
            }
            REQ_SUB -> addSub(uri)
        }
    }

    private fun displayName(uri: Uri): String {
        try {
            contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) { val s = c.getString(0); if (!s.isNullOrBlank()) return s }
            }
        } catch (_: Exception) {}
        return uri.lastPathSegment ?: "video"
    }

    // ---------------------------------------------------------------- lifecycle

    override fun onBackPressed() {
        if (playView.visibility == View.VISIBLE && intent?.data == null) showLibrary() else super.onBackPressed()
    }

    override fun onPause() {
        super.onPause()
        player?.pause()
    }

    override fun onDestroy() {
        ui.removeCallbacksAndMessages(null)
        player?.release()
        player = null
        super.onDestroy()
    }
}
