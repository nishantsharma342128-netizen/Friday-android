package __PKG__;

import android.content.Context;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;

/** Reports ambient light (lux) and near/far from proximity sensor. */
public final class SnLightProximity implements SensorEventListener {
    public interface Listener { void onUpdate(float lux, boolean near); }

    private final SensorManager sm;
    private final Listener l;
    private float lux = -1;
    private boolean near;

    public SnLightProximity(Context c, Listener l) {
        this.sm = (SensorManager) c.getSystemService(Context.SENSOR_SERVICE);
        this.l = l;
    }

    public void start() {
        if (sm == null) return;
        Sensor light = sm.getDefaultSensor(Sensor.TYPE_LIGHT);
        Sensor prox = sm.getDefaultSensor(Sensor.TYPE_PROXIMITY);
        if (light != null) sm.registerListener(this, light, SensorManager.SENSOR_DELAY_UI);
        if (prox != null) sm.registerListener(this, prox, SensorManager.SENSOR_DELAY_UI);
    }

    public void stop() { if (sm != null) sm.unregisterListener(this); }

    @Override public void onSensorChanged(SensorEvent e) {
        if (e.sensor.getType() == Sensor.TYPE_LIGHT) lux = e.values[0];
        else if (e.sensor.getType() == Sensor.TYPE_PROXIMITY) near = e.values[0] < e.sensor.getMaximumRange();
        l.onUpdate(lux, near);
    }

    @Override public void onAccuracyChanged(Sensor s, int a) { }
}
