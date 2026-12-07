package __PKG__

import android.media.AudioAttributes
import android.media.MediaPlayer

/** MediaPlayer wrapper for a URL or file path. */
class SnPlayerKt {
    private var mp: MediaPlayer? = null
    var onDone: (() -> Unit)? = null

    fun play(source: String) {
        release()
        val m = MediaPlayer()
        mp = m
        try {
            m.setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build())
            m.setDataSource(source)
            m.setOnPreparedListener { it.start() }
            m.setOnCompletionListener { onDone?.invoke() }
            m.prepareAsync()
        } catch (e: Exception) {
            release()
        }
    }

    fun toggle() {
        val m = mp ?: return
        if (m.isPlaying) m.pause() else m.start()
    }

    val isPlaying: Boolean get() = mp?.isPlaying == true

    fun release() { mp?.release(); mp = null }
}
