package __PKG__

import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Handler
import android.os.Looper

object SnToneKt {
    private fun play(type: Int, ms: Int) {
        try {
            val tg = ToneGenerator(AudioManager.STREAM_MUSIC, 90)
            tg.startTone(type, ms)
            Handler(Looper.getMainLooper()).postDelayed({ tg.release() }, ms + 100L)
        } catch (e: RuntimeException) { }
    }

    fun beep() = play(ToneGenerator.TONE_PROP_BEEP, 150)
    fun success() = play(ToneGenerator.TONE_PROP_ACK, 300)
    fun error() = play(ToneGenerator.TONE_PROP_NACK, 300)
}
