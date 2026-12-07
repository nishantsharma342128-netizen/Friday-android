package __PKG__

import android.os.Handler
import android.os.Looper
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

object SnDownloadKt {
    private val main = Handler(Looper.getMainLooper())

    fun download(url: String, out: File, onProgress: (Int) -> Unit, onDone: (File, String?) -> Unit) {
        Thread {
            var err: String? = null
            try {
                val con = URL(url).openConnection() as HttpURLConnection
                con.connectTimeout = 15000
                val total = con.contentLength
                var done = 0L
                var last = -1
                con.inputStream.use { input ->
                    out.outputStream().use { output ->
                        val buf = ByteArray(8192)
                        while (true) {
                            val n = input.read(buf)
                            if (n <= 0) break
                            output.write(buf, 0, n)
                            done += n
                            if (total > 0) {
                                val pct = (done * 100 / total).toInt()
                                if (pct != last) { last = pct; main.post { onProgress(pct) } }
                            }
                        }
                    }
                }
                con.disconnect()
            } catch (e: Exception) {
                err = e.toString()
            }
            main.post { onDone(out, err) }
        }.start()
    }
}
