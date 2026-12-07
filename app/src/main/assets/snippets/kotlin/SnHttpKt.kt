package __PKG__

import android.os.Handler
import android.os.Looper
import java.net.HttpURLConnection
import java.net.URL

/** Tiny HTTP client: runs on a Thread, delivers on main thread. No coroutines needed. */
object SnHttpKt {
    private val main = Handler(Looper.getMainLooper())

    fun get(url: String, cb: (body: String?, error: String?) -> Unit) = request(url, "GET", null, cb)

    fun postJson(url: String, json: String, cb: (body: String?, error: String?) -> Unit) = request(url, "POST", json, cb)

    private fun request(url: String, method: String, body: String?, cb: (String?, String?) -> Unit) {
        Thread {
            var res: String? = null
            var err: String? = null
            try {
                val con = URL(url).openConnection() as HttpURLConnection
                con.requestMethod = method
                con.connectTimeout = 15000
                con.readTimeout = 30000
                if (body != null) {
                    con.doOutput = true
                    con.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                    con.outputStream.use { it.write(body.toByteArray()) }
                }
                val code = con.responseCode
                val stream = if (code < 400) con.inputStream else con.errorStream
                val text = stream?.bufferedReader()?.use { it.readText() } ?: ""
                if (code < 400) res = text else err = "HTTP $code: $text"
                con.disconnect()
            } catch (e: Exception) {
                err = e.toString()
            }
            main.post { cb(res, err) }
        }.start()
    }
}
