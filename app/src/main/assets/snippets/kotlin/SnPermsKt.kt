package __PKG__

import android.app.Activity
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build

/** Runtime permission helpers (declare them in the manifest too). */
object SnPermsKt {
    const val REQ = 5103

    fun has(c: Context, perm: String) =
        Build.VERSION.SDK_INT < 23 || c.checkSelfPermission(perm) == PackageManager.PERMISSION_GRANTED

    fun hasAll(c: Context, vararg perms: String) = perms.all { has(c, it) }

    fun ask(a: Activity, vararg perms: String) {
        if (Build.VERSION.SDK_INT >= 23) a.requestPermissions(arrayOf(*perms), REQ)
    }

    /** Use in onRequestPermissionsResult. */
    fun granted(requestCode: Int, results: IntArray) =
        requestCode == REQ && results.isNotEmpty() && results.all { it == PackageManager.PERMISSION_GRANTED }
}
