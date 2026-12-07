package __PKG__;

import android.content.Context;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;

/** Heading in degrees (0 = North). */
public final class SnCompass implements SensorEventListener {
    public interface OnHeading { void onHeading(float degrees); }

    private final SensorManager sm;
    private final OnHeading cb;
    private final float[] grav = new float[3], mag = new float[3];
    private boolean hasG, hasM;

    public SnCompass(Context c, OnHeading cb) {
        this.sm = (SensorManager) c.getSystemService(Context.SENSOR_SERVICE);
        this.cb = cb;
    }

    public void start() {
        if (sm == null) return;
        Sensor a = sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER);
        Sensor m = sm.getDefaultSensor(Sensor.TYPE_MAGNETIC_FIELD);
        if (a != null) sm.registerListener(this, a, SensorManager.SENSOR_DELAY_UI);
        if (m != null) sm.registerListener(this, m, SensorManager.SENSOR_DELAY_UI);
    }

    public void stop() { if (sm != null) sm.unregisterListener(this); }

    @Override public void onSensorChanged(SensorEvent e) {
        if (e.sensor.getType() == Sensor.TYPE_ACCELEROMETER) { System.arraycopy(e.values, 0, grav, 0, 3); hasG = true; }
        else { System.arraycopy(e.values, 0, mag, 0, 3); hasM = true; }
        if (!hasG || !hasM) return;
        float[] r = new float[9], o = new float[3];
        if (SensorManager.getRotationMatrix(r, null, grav, mag)) {
            SensorManager.getOrientation(r, o);
            cb.onHeading((float) ((Math.toDegrees(o[0]) + 360) % 360));
        }
    }

    @Override public void onAccuracyChanged(Sensor s, int a) { }

    public static String name(float deg) {
        String[] d = {"N", "NE", "E", "SE", "S", "SW", "W", "NW"};
        return d[Math.round(deg / 45f) % 8] + " " + Math.round(deg) + "°";
    }
}
