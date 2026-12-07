package __PKG__;

import android.content.Context;
import android.os.Build;
import android.os.VibrationEffect;
import android.os.Vibrator;

/** Vibration (needs VIBRATE permission). */
public final class SnVibrate {
    private SnVibrate() {}

    private static Vibrator v(Context c) { return (Vibrator) c.getSystemService(Context.VIBRATOR_SERVICE); }

    public static void tap(Context c) { buzz(c, 40); }

    @SuppressWarnings("deprecation")
    public static void buzz(Context c, long ms) {
        Vibrator v = v(c);
        if (v == null || !v.hasVibrator()) return;
        if (Build.VERSION.SDK_INT >= 26) v.vibrate(VibrationEffect.createOneShot(ms, VibrationEffect.DEFAULT_AMPLITUDE));
        else v.vibrate(ms);
    }

    @SuppressWarnings("deprecation")
    public static void pattern(Context c, long[] timings) {
        Vibrator v = v(c);
        if (v == null || !v.hasVibrator()) return;
        if (Build.VERSION.SDK_INT >= 26) v.vibrate(VibrationEffect.createWaveform(timings, -1));
        else v.vibrate(timings, -1);
    }
}
