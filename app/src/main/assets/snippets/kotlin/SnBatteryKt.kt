package __PKG__

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager

/** Battery state via the sticky ACTION_BATTERY_CHANGED intent. */
object SnBatteryKt {
    private fun status(c: Context): Intent? = c.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))

    fun level(c: Context): Int {
        val i = status(c) ?: return -1
        val level = i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = i.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
        return if (scale > 0) level * 100 / scale else -1
    }

    fun isCharging(c: Context): Boolean {
        val s = status(c)?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: return false
        return s == BatteryManager.BATTERY_STATUS_CHARGING || s == BatteryManager.BATTERY_STATUS_FULL
    }
}
