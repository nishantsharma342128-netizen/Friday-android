package __PKG__

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.widget.TextView
import java.util.Locale

class SnStopwatchKt(private val view: TextView) {
    private val h = Handler(Looper.getMainLooper())
    private var startAt = 0L
    private var elapsed = 0L
    var running = false
        private set
    val laps = mutableListOf<String>()

    private val tick = object : Runnable {
        override fun run() {
            view.text = fmt(current())
            if (running) h.postDelayed(this, 100)
        }
    }

    init { view.text = fmt(0) }

    private fun current() = elapsed + if (running) SystemClock.elapsedRealtime() - startAt else 0

    fun toggle() {
        if (running) { elapsed += SystemClock.elapsedRealtime() - startAt; running = false }
        else { startAt = SystemClock.elapsedRealtime(); running = true; h.post(tick) }
    }

    fun lap() { laps.add(0, fmt(current())) }

    fun reset() { running = false; elapsed = 0; laps.clear(); h.removeCallbacks(tick); view.text = fmt(0) }

    private fun fmt(ms: Long) = String.format(Locale.US, "%02d:%02d.%d", ms / 60000, (ms / 1000) % 60, (ms / 100) % 10)
}
