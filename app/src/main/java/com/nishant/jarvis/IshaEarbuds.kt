package com.nishant.jarvis

import android.content.Context
import android.content.Intent
import android.media.session.MediaSession
import android.media.session.PlaybackState

/**
 * v2.1 "Earbuds mode": an always-on media-button session, so the earbud / headset button reaches ISHA even when no
 * music is playing. Single press = ISHA listens (V146J2Headset.onKey); double press = music play/pause.
 * Setting: the existing "headset_wake" switch (V146J2Headset.on). Phone-only; untested on real earbuds in this build.
 */
object IshaEarbuds {
    private var session: MediaSession? = null

    fun start(c: Context) {
        if (session != null) return
        try {
            val app = c.applicationContext
            val s = MediaSession(app, "Friday Earbuds")
            s.setCallback(object : MediaSession.Callback() {
                override fun onMediaButtonEvent(i: Intent): Boolean =
                    (try { V146J2Headset.onButton(app, i) } catch (_: Throwable) { false }) || super.onMediaButtonEvent(i)
            })
            s.setPlaybackState(
                PlaybackState.Builder()
                    .setState(PlaybackState.STATE_PAUSED, 0L, 1f)
                    .setActions(PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_PLAY_PAUSE)
                    .build()
            )
            s.isActive = true
            session = s
        } catch (_: Throwable) {}
    }

    fun stop() {
        try { session?.isActive = false; session?.release() } catch (_: Throwable) {}
        session = null
    }
}
