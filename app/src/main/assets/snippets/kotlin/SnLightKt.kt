package __PKG__

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager

class SnLightKt(c: Context, private val onUpdate: (lux: Float, near: Boolean) -> Unit) : SensorEventListener {
    private val sm = c.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
    private var lux = -1f
    private var near = false

    fun start() {
        val m = sm ?: return
        m.getDefaultSensor(Sensor.TYPE_LIGHT)?.let { m.registerListener(this, it, SensorManager.SENSOR_DELAY_UI) }
        m.getDefaultSensor(Sensor.TYPE_PROXIMITY)?.let { m.registerListener(this, it, SensorManager.SENSOR_DELAY_UI) }
    }

    fun stop() { sm?.unregisterListener(this) }

    override fun onSensorChanged(e: SensorEvent) {
        when (e.sensor.type) {
            Sensor.TYPE_LIGHT -> lux = e.values[0]
            Sensor.TYPE_PROXIMITY -> near = e.values[0] < e.sensor.maximumRange
        }
        onUpdate(lux, near)
    }

    override fun onAccuracyChanged(s: Sensor?, a: Int) {}
}
