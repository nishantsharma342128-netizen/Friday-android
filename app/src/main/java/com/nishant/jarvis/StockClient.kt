package com.nishant.jarvis

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * v1.5 B-roll: stock clips for a keyword. Pexels (free API key pasted in Settings) first; without a key, Mixkit's
 * free stock library (public search page, no key — best effort, the page format can change). Clips are cut to
 * 15 fps JPEG frames (BrollFrames) that the overlay painter draws as full-screen or picture-in-picture cutaways.
 */
object StockClient {
    data class Clip(val url: String, val source: String, val page: String = "")

    private fun get(url: String, headers: Map<String, String> = emptyMap(), timeout: Int = 15000): String {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = timeout; c.readTimeout = timeout
        c.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 16) Friday/1.5")
        headers.forEach { (k, v) -> c.setRequestProperty(k, v) }
        val code = c.responseCode
        if (code !in 200..299) throw NetError(code, "stock $code")
        return c.inputStream.use { it.readBytes().toString(Charsets.UTF_8) }
    }

    fun search(query: String, pexelsKey: String?): Clip? {
        if (!pexelsKey.isNullOrBlank()) try { pexels(query, pexelsKey)?.let { return it } } catch (_: Exception) { }
        return try { mixkit(query) } catch (_: Exception) { null }
    }

    fun pexels(query: String, key: String): Clip? {
        val q = URLEncoder.encode(query, "UTF-8")
        val o = JSONObject(get("https://api.pexels.com/videos/search?query=$q&orientation=portrait&size=medium&per_page=6", mapOf("Authorization" to key)))
        val vids = o.optJSONArray("videos") ?: return null
        var best: Clip? = null; var bestScore = Int.MAX_VALUE
        for (i in 0 until vids.length()) {
            val v = vids.optJSONObject(i) ?: continue
            if (v.optInt("duration", 10) < 3) continue
            val files = v.optJSONArray("video_files") ?: continue
            for (j in 0 until files.length()) {
                val f = files.optJSONObject(j) ?: continue
                if (f.optString("file_type") != "video/mp4") continue
                val w = f.optInt("width"); val h = f.optInt("height")
                val score = kotlin.math.abs(minOf(w, h) - 720) + (if (h >= w) 0 else 400) + i * 50
                if (score < bestScore) { bestScore = score; best = Clip(f.optString("link"), "pexels", v.optString("url")) }
            }
        }
        return best
    }

    private val MIXKIT = Regex("https://assets\\.mixkit\\.co/videos/(\\d+)/\\1-(360|720)\\.mp4")

    fun parseMixkit(html: String): List<String> = MIXKIT.findAll(html).map { it.groupValues[1] }.distinct().toList()

    fun mixkit(query: String): Clip? {
        val words = query.lowercase().replace(Regex("[^a-z0-9 ]"), " ").split(" ").filter { it.length > 1 }
        if (words.isEmpty()) return null
        val tries = LinkedHashSet<String>()
        tries.add(words.joinToString("-")); if (words.size > 2) tries.add(words.take(2).joinToString("-"))
        words.sortedByDescending { it.length }.forEach { tries.add(it) }
        var id: String? = null
        for (slug in tries) {
            val ids = try { parseMixkit(get("https://mixkit.co/free-stock-video/$slug/")) } catch (_: Exception) { emptyList() }
            if (ids.isNotEmpty()) { id = ids.first(); break }
        }
        id ?: return null
        val hd = "https://assets.mixkit.co/videos/$id/$id-720.mp4"
        val ok = try { val c = URL(hd).openConnection() as HttpURLConnection; c.requestMethod = "HEAD"; c.connectTimeout = 8000; c.responseCode in 200..299 } catch (_: Exception) { false }
        return Clip(if (ok) hd else "https://assets.mixkit.co/videos/$id/$id-360.mp4", "mixkit", "https://mixkit.co/free-stock-video/$id/")
    }

    fun download(url: String, to: File, maxBytes: Long = 40L shl 20): File {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 15000; c.readTimeout = 30000
        c.setRequestProperty("User-Agent", "Mozilla/5.0 Friday/1.5")
        if (c.responseCode !in 200..299) throw NetError(c.responseCode, "download")
        to.parentFile?.mkdirs()
        c.inputStream.use { inp -> to.outputStream().use { out ->
            val buf = ByteArray(64 shl 10); var total = 0L
            while (true) { val n = inp.read(buf); if (n < 0) break; total += n; if (total > maxBytes) break; out.write(buf, 0, n) }
        } }
        return to
    }
}

/** 15 fps JPEG frames of each B-roll slot: <dir>/<slot>/f0001.jpg … (device: MediaMetadataRetriever; desktop proof: ffmpeg). */
class BrollFrames(private val dir: File, private val slots: List<BrollSlot>) {
    private var lastKey = ""
    private var last: Bitmap? = null
    fun frame(slot: BrollSlot, relMs: Long): Bitmap? {
        val i = slots.indexOf(slot); if (i < 0) return null
        val d = File(dir, i.toString())
        val n = d.list()?.size ?: 0
        if (n == 0) return null
        val idx = ((relMs * FPS / 1000).toInt() % n) + 1
        val k = "$i/$idx"
        if (k == lastKey) return last
        val f = File(d, "f%04d.jpg".format(idx))
        last = BitmapFactory.decodeFile(f.path) ?: last
        lastKey = k
        return last
    }
    companion object { const val FPS = 15 }
}
