package __PKG__

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build

/** Network checks (needs ACCESS_NETWORK_STATE). */
object SnNetworkKt {
    private fun caps(c: Context): NetworkCapabilities? {
        val cm = c.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return null
        if (Build.VERSION.SDK_INT < 23) return null
        val n = cm.activeNetwork ?: return null
        return cm.getNetworkCapabilities(n)
    }

    fun isOnline(c: Context) = caps(c)?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
    fun isWifi(c: Context) = caps(c)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
    fun describe(c: Context) = when {
        !isOnline(c) -> "Offline"
        isWifi(c) -> "WiFi"
        else -> "Mobile data"
    }
}
