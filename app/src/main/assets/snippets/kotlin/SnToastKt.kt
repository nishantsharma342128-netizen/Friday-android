package __PKG__

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.widget.Toast

/** Toast helpers; works from any thread. */
object SnToastKt {
    fun show(c: Context, msg: String, long: Boolean = false) {
        val app = c.applicationContext
        Handler(Looper.getMainLooper()).post {
            Toast.makeText(app, msg, if (long) Toast.LENGTH_LONG else Toast.LENGTH_SHORT).show()
        }
    }

    fun Context.toast(msg: String) = show(this, msg)
}
