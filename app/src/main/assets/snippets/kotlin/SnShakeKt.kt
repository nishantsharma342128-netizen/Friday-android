package __PKG__

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import kotlin.math.sqrt

class SnShakeKt(c: Context, private val onShake: () -> Unit) : SensorEventListener {
    private val sm = c.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
    private var last = 0L

    fun start() {
        val acc = sm?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) ?: return
        sm.registerListener(this, acc, SensorManager.SENSOR_DELAY_UI)
    }

    fun stop() { sm?.unregisterListener(this) }

    override fun onSensorChanged(e: SensorEvent) {
        val x = e.values[0] / SensorManager.GRAVITY_EARTH
        val y = e.values[1] / SensorManager.GRAVITY_EARTH
        val z = e.values[2] / SensorManager.GRAVITY_EARTH
        val g = sqrt(x * x + y * y + z * z)
        val now = System.currentTimeMillis()
        if (g > 2.5f && now - last > 1000) { last = now; onShake() }
    }

    override fun onAccuracyChanged(s: Sensor?, a: Int) {}
}
