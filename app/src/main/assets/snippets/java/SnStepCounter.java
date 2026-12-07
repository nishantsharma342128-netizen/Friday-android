package __PKG__;

import android.content.Context;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;

/** Counts steps since start() using TYPE_STEP_COUNTER. */
public final class SnStepCounter implements SensorEventListener {
    public interface OnSteps { void onSteps(int steps); }

    private final SensorManager sm;
    private final OnSteps cb;
    private float base = -1;

    public SnStepCounter(Context c, OnSteps cb) {
        this.sm = (SensorManager) c.getSystemService(Context.SENSOR_SERVICE);
        this.cb = cb;
    }

    /** Returns false if the phone has no step sensor. */
    public boolean start() {
        Sensor s = sm == null ? null : sm.getDefaultSensor(Sensor.TYPE_STEP_COUNTER);
        if (s == null) return false;
        base = -1;
        sm.registerListener(this, s, SensorManager.SENSOR_DELAY_NORMAL);
        return true;
    }

    public void stop() { if (sm != null) sm.unregisterListener(this); }

    @Override public void onSensorChanged(SensorEvent e) {
        if (base < 0) base = e.values[0];
        cb.onSteps((int) (e.values[0] - base));
    }

    @Override public void onAccuracyChanged(Sensor s, int a) { }
}
