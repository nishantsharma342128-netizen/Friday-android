package __PKG__;

import android.content.Context;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;

/** Calls onShake when acceleration crosses ~2.5g (max once per second). */
public final class SnShakeDetector implements SensorEventListener {
    private final SensorManager sm;
    private final Runnable onShake;
    private long last;

    public SnShakeDetector(Context c, Runnable onShake) {
        this.sm = (SensorManager) c.getSystemService(Context.SENSOR_SERVICE);
        this.onShake = onShake;
    }

    public void start() {
        Sensor acc = sm == null ? null : sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER);
        if (acc != null) sm.registerListener(this, acc, SensorManager.SENSOR_DELAY_UI);
    }

    public void stop() { if (sm != null) sm.unregisterListener(this); }

    @Override public void onSensorChanged(SensorEvent e) {
        float gx = e.values[0] / SensorManager.GRAVITY_EARTH;
        float gy = e.values[1] / SensorManager.GRAVITY_EARTH;
        float gz = e.values[2] / SensorManager.GRAVITY_EARTH;
        double g = Math.sqrt(gx * gx + gy * gy + gz * gz);
        long now = System.currentTimeMillis();
        if (g > 2.5 && now - last > 1000) {
            last = now;
            onShake.run();
        }
    }

    @Override public void onAccuracyChanged(Sensor s, int a) { }
}
