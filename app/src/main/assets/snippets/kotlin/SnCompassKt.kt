package __PKG__

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager

class SnCompassKt(c: Context, private val onHeading: (Float) -> Unit) : SensorEventListener {
    private val sm = c.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
    private val grav = FloatArray(3)
    private val mag = FloatArray(3)
    private var hasG = false
    private var hasM = false

    fun start() {
        val m = sm ?: return
        m.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)?.let { m.registerListener(this, it, SensorManager.SENSOR_DELAY_UI) }
        m.getDefaultSensor(Sensor.TYPE_MAGNETIC_FIELD)?.let { m.registerListener(this, it, SensorManager.SENSOR_DELAY_UI) }
    }

    fun stop() { sm?.unregisterListener(this) }

    override fun onSensorChanged(e: SensorEvent) {
        if (e.sensor.type == Sensor.TYPE_ACCELEROMETER) { e.values.copyInto(grav, 0, 0, 3); hasG = true }
        else { e.values.copyInto(mag, 0, 0, 3); hasM = true }
        if (!hasG || !hasM) return
        val r = FloatArray(9)
        val o = FloatArray(3)
        if (SensorManager.getRotationMatrix(r, null, grav, mag)) {
            SensorManager.getOrientation(r, o)
            onHeading(((Math.toDegrees(o[0].toDouble()) + 360) % 360).toFloat())
        }
    }

    override fun onAccuracyChanged(s: Sensor?, a: Int) {}

    companion object {
        fun name(deg: Float): String {
            val d = arrayOf("N", "NE", "E", "SE", "S", "SW", "W", "NW")
            return d[(Math.round(deg / 45f)) % 8] + " " + Math.round(deg) + "°"
        }
    }
}
