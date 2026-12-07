package __PKG__

import android.content.Context
import android.speech.tts.TextToSpeech
import java.util.Locale

/** TextToSpeech wrapper. */
class SnSpeakerKt(c: Context, private val hindi: Boolean = false) : TextToSpeech.OnInitListener {
    private val tts = TextToSpeech(c.applicationContext, this)
    private var ready = false
    private var pending: String? = null

    override fun onInit(status: Int) {
        if (status != TextToSpeech.SUCCESS) return
        tts.language = if (hindi) Locale("hi", "IN") else Locale.US
        ready = true
        pending?.let { say(it) }
        pending = null
    }

    fun say(text: String) {
        if (!ready) { pending = text; return }
        tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, "snkt")
    }

    fun shutdown() { tts.stop(); tts.shutdown() }
}
