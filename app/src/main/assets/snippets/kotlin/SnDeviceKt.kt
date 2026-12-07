package __PKG__

import android.app.ActivityManager
import android.content.Context
import android.os.Build

object SnDeviceKt {
    fun ramGb(c: Context): String {
        val am = c.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val mi = ActivityManager.MemoryInfo()
        am.getMemoryInfo(mi)
        return String.format("%.1f GB (free %.1f GB)", mi.totalMem / 1e9, mi.availMem / 1e9)
    }

    fun summary(c: Context): String {
        val dm = c.resources.displayMetrics
        return buildString {
            appendLine("Phone: ${Build.MANUFACTURER} ${Build.MODEL}")
            appendLine("Android: ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
            appendLine("Screen: ${dm.widthPixels}x${dm.heightPixels}")
            append("RAM: ${ramGb(c)}")
        }
    }
}
