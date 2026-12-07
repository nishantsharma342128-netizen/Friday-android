package __PKG__

import android.content.Context
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator

/** Vibration helpers (needs VIBRATE). */
object SnVibrateKt {
    private fun v(c: Context) = c.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator

    fun tap(c: Context) = buzz(c, 40)

    @Suppress("DEPRECATION")
    fun buzz(c: Context, ms: Long) {
        val v = v(c) ?: return
        if (!v.hasVibrator()) return
        if (Build.VERSION.SDK_INT >= 26) v.vibrate(VibrationEffect.createOneShot(ms, VibrationEffect.DEFAULT_AMPLITUDE))
        else v.vibrate(ms)
    }

    @Suppress("DEPRECATION")
    fun pattern(c: Context, timings: LongArray) {
        val v = v(c) ?: return
        if (Build.VERSION.SDK_INT >= 26) v.vibrate(VibrationEffect.createWaveform(timings, -1))
        else v.vibrate(timings, -1)
    }
}
