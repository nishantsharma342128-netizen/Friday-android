package com.nishant.jarvis

import android.content.Context
import android.content.Intent
import android.net.Uri
import java.io.File
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import kotlin.concurrent.thread

/**
 * v1.11 "📷 Camera mein dekho" (his 12:30 IST ask: see the 3D model in the real room).
 *  1. ARCore phone: Google Scene Viewer in AR, fed the current .glb by a tiny loopback HTTP server ([LocalGlbServer]),
 *     because Scene Viewer fetches its model by URL.
 *  2. Everyone else (his Galaxy M06 has no ARCore): Model3DActivity's camera mode — rear camera preview with the same
 *     three.js model drawn on a transparent WebView on top, and 📸 to save camera frame + model to the gallery.
 */
object ArView {
    const val ARCORE = "com.google.ar.core"

    fun hasArCore(ctx: Context): Boolean = try { ctx.packageManager.getPackageInfo(ARCORE, 0); true } catch (_: Exception) { false }

    fun sceneViewerUri(fileUrl: String, title: String): Uri = Uri.parse("https://arvr.google.com/scene-viewer/1.0").buildUpon()
        .appendQueryParameter("file", fileUrl).appendQueryParameter("mode", "ar_preferred").appendQueryParameter("title", title)
        .appendQueryParameter("resizable", "true").build()

    fun sceneViewerIntent(fileUrl: String, title: String): Intent = Intent(Intent.ACTION_VIEW).setData(sceneViewerUri(fileUrl, title))
        .setPackage(ARCORE).putExtra("browser_fallback_url", "about:blank").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    /** Center-crop scale (sx, sy) for a camera buffer [bw]x[bh] (landscape sensor) shown in a [vw]x[vh] view, rotated by [rot] degrees. */
    fun cropScale(bw: Int, bh: Int, vw: Int, vh: Int, rot: Int): Pair<Float, Float> {
        if (bw <= 0 || bh <= 0 || vw <= 0 || vh <= 0) return 1f to 1f
        val (iw, ih) = if (rot % 180 != 0) bh to bw else bw to bh      // image size as it appears on screen
        val s = maxOf(vw.toFloat() / iw, vh.toFloat() / ih)
        return (iw * s / vw) to (ih * s / vh)
    }

    /** The preview size closest to the screen aspect with at most ~1080p pixels (keeps the M06 smooth). */
    fun pickPreview(sizes: List<Pair<Int, Int>>, vw: Int, vh: Int): Pair<Int, Int>? {
        if (sizes.isEmpty()) return null
        val want = maxOf(vw, vh).toFloat() / maxOf(1, minOf(vw, vh))
        return sizes.filter { it.first * it.second <= 1920 * 1088 }.ifEmpty { sizes }
            .minByOrNull { (w, h) -> Math.abs(maxOf(w, h).toFloat() / minOf(w, h) - want) * 4f - (w * h) / (1920f * 1080f) }
    }
}

/** Serves one file on 127.0.0.1 so Scene Viewer (another app on the same phone) can fetch it. Stops after [ttlMs]. */
class LocalGlbServer(private val file: File, private val ttlMs: Long = 10 * 60_000L) {
    private var server: ServerSocket? = null
    val port: Int get() = server?.localPort ?: -1
    val url: String get() = "http://127.0.0.1:$port/model.glb"

    fun start(): LocalGlbServer {
        val ss = ServerSocket(0, 8, InetAddress.getByName("127.0.0.1"))
        server = ss
        val until = System.currentTimeMillis() + ttlMs
        thread(name = "glb-server", isDaemon = true) {
            try {
                ss.soTimeout = 2000
                while (!ss.isClosed && System.currentTimeMillis() < until) {
                    val s = try { ss.accept() } catch (_: java.net.SocketTimeoutException) { continue }
                    thread(isDaemon = true) { serve(s) }
                }
            } catch (_: Exception) {} finally { stop() }
        }
        return this
    }

    private fun serve(s: Socket) {
        s.use { sock ->
            sock.soTimeout = 10_000
            val req = sock.getInputStream().bufferedReader().readLine() ?: return
            val out = sock.getOutputStream()
            val head = req.startsWith("HEAD ")
            if (!(req.startsWith("GET ") || head) || !file.exists()) {
                out.write("HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray()); return
            }
            out.write(("HTTP/1.1 200 OK\r\nContent-Type: model/gltf-binary\r\nContent-Length: ${file.length()}\r\n" +
                "Access-Control-Allow-Origin: *\r\nCache-Control: no-store\r\nConnection: close\r\n\r\n").toByteArray())
            if (!head) file.inputStream().use { it.copyTo(out) }
            out.flush()
        }
    }

    fun stop() { try { server?.close() } catch (_: Exception) {} }
}
