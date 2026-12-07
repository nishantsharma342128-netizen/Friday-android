package __PKG__;

import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.BatteryManager;

/** Battery percent and charging state via sticky broadcast. */
public final class SnBattery {
    private SnBattery() {}

    private static Intent status(Context c) {
        return c.registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
    }

    public static int level(Context c) {
        Intent i = status(c);
        if (i == null) return -1;
        int level = i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
        int scale = i.getIntExtra(BatteryManager.EXTRA_SCALE, 100);
        return scale > 0 ? level * 100 / scale : -1;
    }

    public static boolean isCharging(Context c) {
        Intent i = status(c);
        if (i == null) return false;
        int s = i.getIntExtra(BatteryManager.EXTRA_STATUS, -1);
        return s == BatteryManager.BATTERY_STATUS_CHARGING || s == BatteryManager.BATTERY_STATUS_FULL;
    }
}
