package __PKG__

import android.os.CountDownTimer
import android.widget.TextView
import java.util.Locale

class SnCountdownKt(private val seconds: Long, private val view: TextView, private val onFinish: () -> Unit = {}) {
    private var timer: CountDownTimer? = null

    fun start() {
        cancel()
        timer = object : CountDownTimer(seconds * 1000, 250) {
            override fun onTick(left: Long) {
                val s = (left + 999) / 1000
                view.text = String.format(Locale.US, "%02d:%02d", s / 60, s % 60)
            }

            override fun onFinish() {
                view.text = "00:00"
                onFinish()
            }
        }.start()
    }

    fun cancel() { timer?.cancel(); timer = null }
}
