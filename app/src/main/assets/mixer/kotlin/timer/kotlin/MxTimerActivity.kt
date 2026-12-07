package __PKG__

import android.app.Activity
import android.content.Context
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import android.widget.Toast
import java.util.Locale

/** Timer block (ISHA App Mixer): countdown (vibrates at zero) + stopwatch with laps. */
class MxTimerActivity : Activity() {
    private val handler = Handler(Looper.getMainLooper())
    private lateinit var cdText: TextView
    private lateinit var swText: TextView
    private lateinit var laps: TextView
    private lateinit var minIn: EditText
    private lateinit var secIn: EditText
    private lateinit var cdStart: Button
    private lateinit var swStart: Button
    private var cdLeft = 0L
    private var cdEnd = 0L
    private var cdRunning = false
    private var swBase = 0L
    private var swAcc = 0L
    private var swRunning = false
    private var lapNo = 0
    private val lapText = StringBuilder()

    private val tick = object : Runnable {
        override fun run() {
            val now = SystemClock.elapsedRealtime()
            if (cdRunning) {
                cdLeft = maxOf(0L, cdEnd - now)
                cdText.text = fmtCd(cdLeft)
                if (cdLeft == 0L) { cdRunning = false; cdStart.text = "▶ Start"; done() }
            }
            if (swRunning) swText.text = fmtSw(swAcc + now - swBase)
            if (cdRunning || swRunning) handler.postDelayed(this, 100)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        val prefs = getSharedPreferences("app", MODE_PRIVATE)
        UiKit.theme(this)
        super.onCreate(savedInstanceState)
        setContentView(R.layout.mx_timer)
        UiKit.polish(this)
        findViewById<Button>(R.id.mx_back).setOnClickListener { finish() }
        cdText = findViewById<TextView>(R.id.mx_timer_cd)
        swText = findViewById<TextView>(R.id.mx_timer_sw)
        laps = findViewById<TextView>(R.id.mx_timer_laps)
        minIn = findViewById<EditText>(R.id.mx_timer_min)
        secIn = findViewById<EditText>(R.id.mx_timer_sec)
        cdStart = findViewById<Button>(R.id.mx_timer_cd_start)
        swStart = findViewById<Button>(R.id.mx_timer_sw_start)
        cdStart.setOnClickListener { toggleCountdown() }
        findViewById<Button>(R.id.mx_timer_cd_reset).setOnClickListener {
            cdRunning = false; cdLeft = 0L; cdText.text = "00:00"; cdStart.text = "▶ Start"
        }
        swStart.setOnClickListener {
            val now = SystemClock.elapsedRealtime()
            if (swRunning) { swAcc += now - swBase; swRunning = false; swStart.text = "▶ Start" }
            else { swBase = now; swRunning = true; swStart.text = "⏸ Pause"; kick() }
        }
        findViewById<Button>(R.id.mx_timer_sw_lap).setOnClickListener {
            if (swRunning) {
                lapNo++
                lapText.insert(0, "Lap $lapNo:  ${fmtSw(swAcc + SystemClock.elapsedRealtime() - swBase)}\n")
                laps.text = lapText.toString()
            }
        }
        findViewById<Button>(R.id.mx_timer_sw_reset).setOnClickListener {
            swRunning = false; swAcc = 0L; lapNo = 0; lapText.setLength(0)
            swText.text = "00:00.0"; laps.text = ""; swStart.text = "▶ Start"
        }
    }

    private fun toggleCountdown() {
        val now = SystemClock.elapsedRealtime()
        if (cdRunning) { cdLeft = maxOf(0L, cdEnd - now); cdRunning = false; cdStart.text = "▶ Start"; return }
        if (cdLeft == 0L) {
            cdLeft = (num(minIn) * 60L + num(secIn)) * 1000L
            if (cdLeft == 0L) { UiKit.snack(this, "Minute ya second daalo"); return }
        }
        cdEnd = now + cdLeft
        cdRunning = true
        cdStart.text = "⏸ Pause"
        kick()
    }

    private fun kick() { handler.removeCallbacks(tick); handler.post(tick) }

    private fun num(e: EditText): Int = e.text.toString().trim().toIntOrNull() ?: 0

    @Suppress("DEPRECATION")
    private fun done() {
        UiKit.snack(this, "⏰ Time khatam!")
        val v = getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator ?: return
        if (!v.hasVibrator()) return
        val pattern = longArrayOf(0, 400, 200, 400, 200, 600)
        if (Build.VERSION.SDK_INT >= 26) v.vibrate(VibrationEffect.createWaveform(pattern, -1)) else v.vibrate(pattern, -1)
    }

    private fun fmtCd(ms: Long): String { val s = (ms + 999) / 1000; return String.format(Locale.US, "%02d:%02d", s / 60, s % 60) }

    private fun fmtSw(ms: Long): String = String.format(Locale.US, "%02d:%02d.%d", ms / 60000, (ms / 1000) % 60, (ms / 100) % 10)

    override fun onDestroy() {
        handler.removeCallbacks(tick)
        super.onDestroy()
    }
}
