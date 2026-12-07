package __PKG__

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager

class SnStepsKt(c: Context, private val onSteps: (Int) -> Unit) : SensorEventListener {
    private val sm = c.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
    private var base = -1f

    /** false = phone has no step sensor. */
    fun start(): Boolean {
        val s = sm?.getDefaultSensor(Sensor.TYPE_STEP_COUNTER) ?: return false
        base = -1f
        sm.registerListener(this, s, SensorManager.SENSOR_DELAY_NORMAL)
        return true
    }

    fun stop() { sm?.unregisterListener(this) }

    override fun onSensorChanged(e: SensorEvent) {
        if (base < 0) base = e.values[0]
        onSteps((e.values[0] - base).toInt())
    }

    override fun onAccuracyChanged(s: Sensor?, a: Int) {}
}
