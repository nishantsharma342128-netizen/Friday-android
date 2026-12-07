package com.nishant.jarvis

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.util.Locale
import java.util.UUID

/** v1.13 EDITH projects on disk: filesDir/edith/<id>.json (files + chat + version history). */
object EdithStore {
    fun dir(ctx: Context): File = File(ctx.filesDir, "edith").apply { mkdirs() }
    fun exportDir(ctx: Context): File = File(ctx.filesDir, "edith_export").apply { mkdirs() }
    private fun file(ctx: Context, id: String) = File(dir(ctx), "${id.replace(Regex("[^A-Za-z0-9_-]"), "")}.json")

    fun create(ctx: Context, name: String, kind: String = "web"): Edith.Project {
        val now = System.currentTimeMillis()
        val p = Edith.Project(UUID.randomUUID().toString().take(12), name.trim().ifBlank { "My Website" }.take(40), kind, created = now, updated = now)
        save(ctx, p); return p
    }

    fun save(ctx: Context, p: Edith.Project) {
        val f = file(ctx, p.id); val tmp = File(f.path + ".tmp")
        tmp.writeText(toJson(p).toString()); if (!tmp.renameTo(f)) { f.delete(); tmp.renameTo(f) }
        if (p.files.isNotEmpty()) HomeCards.webApp(p.id, p.name)   // v1.24 chat card
    }

    fun load(ctx: Context, id: String): Edith.Project? = try { file(ctx, id).takeIf { it.exists() }?.let { fromJson(JSONObject(it.readText())) } } catch (_: Exception) { null }

    fun all(ctx: Context): List<Edith.Project> = (dir(ctx).listFiles { f -> f.name.endsWith(".json") } ?: emptyArray())
        .mapNotNull { try { fromJson(JSONObject(it.readText())) } catch (_: Exception) { null } }.sortedByDescending { it.updated }

    fun delete(ctx: Context, id: String) { file(ctx, id).delete() }

    fun duplicate(ctx: Context, p: Edith.Project): Edith.Project {
        val now = System.currentTimeMillis()
        val c = p.copy(id = UUID.randomUUID().toString().take(12), name = (p.name + " copy").take(40), created = now, updated = now)
        save(ctx, c); return c
    }

    fun toJson(p: Edith.Project): JSONObject = JSONObject().put("id", p.id).put("name", p.name).put("kind", p.kind).put("theme", p.theme)
        .put("created", p.created).put("updated", p.updated)
        .put("files", JSONObject().apply { p.files.forEach { (k, v) -> put(k, v) } })
        .put("chat", JSONArray().apply { p.chat.takeLast(60).forEach { put(JSONArray().put(it.first).put(it.second)) } })
        .put("versions", JSONArray().apply {
            val keepFiles = if (p.totalChars() > 200_000) 10 else Edith.MAX_VERSIONS
            p.versions.forEachIndexed { i, v ->
                put(JSONObject().put("n", v.n).put("label", v.label).put("at", v.at)
                    .put("changes", JSONArray().apply { v.changes.forEach { put(JSONArray().put(it.path).put(it.kind)) } })
                    .put("files", if (i >= p.versions.size - keepFiles) JSONObject().apply { v.files.forEach { (k, s) -> put(k, s) } } else JSONObject()))
            }
        })

    fun fromJson(j: JSONObject): Edith.Project {
        fun map(o: JSONObject?): Map<String, String> = LinkedHashMap<String, String>().apply { o?.keys()?.forEach { put(it, o.getString(it)) } }
        val chat = ArrayList<Pair<String, String>>(); j.optJSONArray("chat")?.let { a -> for (i in 0 until a.length()) a.optJSONArray(i)?.let { chat.add(it.optString(0) to it.optString(1)) } }
        val vs = ArrayList<Edith.Version>()
        j.optJSONArray("versions")?.let { a ->
            for (i in 0 until a.length()) {
                val v = a.getJSONObject(i)
                val ch = ArrayList<Edith.Change>(); v.optJSONArray("changes")?.let { c -> for (k in 0 until c.length()) c.optJSONArray(k)?.let { ch.add(Edith.Change(it.optString(0), it.optString(1))) } }
                vs.add(Edith.Version(v.optInt("n"), v.optString("label"), v.optLong("at"), map(v.optJSONObject("files")), ch))
            }
        }
        return Edith.Project(j.getString("id"), j.optString("name", "Project"), j.optString("kind", "web"), map(j.optJSONObject("files")),
            j.optLong("created"), j.optLong("updated"), chat, vs.filter { it.files.isNotEmpty() || it == vs.lastOrNull() }, j.optString("theme", "#7c3aed"))
    }

    // ------------------------------------------------------------------ bundled quick starts (assets/edith_templates/<id>/...)
    fun starter(ctx: Context, id: String): Map<String, String>? = try {
        val names = ctx.assets.list("edith_templates/$id")?.toList().orEmpty()
        if (names.isEmpty()) null else LinkedHashMap<String, String>().apply {
            for (n in names) if (Edith.cleanPath(n) != null) put(n, ctx.assets.open("edith_templates/$id/$n").bufferedReader().use { it.readText() })
        }.takeIf { it.containsKey("index.html") }
    } catch (_: Exception) { null }

    // ------------------------------------------------------------------ icons + export
    fun iconPng(name: String, color: String, size: Int): ByteArray {
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val col = try { Color.parseColor(color) } catch (_: Exception) { Color.rgb(124, 58, 237) }
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { shader = LinearGradient(0f, 0f, size.toFloat(), size.toFloat(), col, Color.rgb(15, 23, 42), Shader.TileMode.CLAMP) }
        c.drawRoundRect(RectF(0f, 0f, size.toFloat(), size.toFloat()), size * 0.22f, size * 0.22f, p)
        val letter = (name.trim().firstOrNull { it.isLetterOrDigit() }?.uppercaseChar() ?: 'E').toString()
        val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = Color.WHITE; textAlign = Paint.Align.CENTER; textSize = size * 0.5f; typeface = Typeface.DEFAULT_BOLD }
        c.drawText(letter, size / 2f, size / 2f - (tp.descent() + tp.ascent()) / 2f, tp)
        return ByteArrayOutputStream().also { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
    }

    private val iconCache = HashMap<String, Map<String, ByteArray>>()
    fun icons(p: Edith.Project): Map<String, ByteArray> {
        val col = Edith.themeColor(p); val key = p.name + "|" + col
        synchronized(iconCache) { iconCache[key]?.let { return it } }
        val m = mapOf("icon-192.png" to iconPng(p.name, col, 192), "icon-512.png" to iconPng(p.name, col, 512))
        synchronized(iconCache) { if (iconCache.size > 8) iconCache.clear(); iconCache[key] = m }
        return m
    }

    /** The installable web app: project files + manifest + sw + icons. */
    fun webBundle(p: Edith.Project): Pair<Map<String, String>, Map<String, ByteArray>> = Edith.injectPwa(p) to icons(p)

    fun exportZip(ctx: Context, p: Edith.Project, android: Boolean): File {
        val (files, bin) = webBundle(p)
        val bytes = if (!android) Edith.zip(p, bin, files)
            else Edith.zip(p, bin.mapKeys { "app/src/main/assets/www/" + it.key } + mapOf("app/src/main/res/drawable-nodpi/ic_launcher_png.png" to bin.getValue("icon-512.png")),
                EdithAndroid.project(p, files), Edith.safeName(p.name) + "-android")
        val f = File(exportDir(ctx), Edith.safeName(p.name) + (if (android) "-android-studio" else "-website") + ".zip")
        f.writeBytes(bytes); return f
    }
}

/**
 * v1.13: tiny local web server (127.0.0.1 only) so "🌐 Browser mein kholo" opens the project in Chrome with a real
 * secure origin (localhost) — service worker + "Install app" work there. Stops after 30 min idle.
 */
object EdithServer {
    @Volatile var port = 0; private set
    @Volatile private var ss: ServerSocket? = null
    @Volatile private var provider: (() -> Pair<Map<String, String>, Map<String, ByteArray>>)? = null
    @Volatile private var lastHit = 0L

    @Synchronized fun start(p: () -> Pair<Map<String, String>, Map<String, ByteArray>>): Int {
        provider = p; lastHit = System.currentTimeMillis()
        if (ss != null && ss?.isClosed == false) return port
        var s: ServerSocket? = null
        for (candidate in listOf(8765, 8766, 8767, 0)) { try { s = ServerSocket(candidate, 16, InetAddress.getByName("127.0.0.1")); break } catch (_: Exception) {} }
        val server = s ?: throw IllegalStateException("no port")
        ss = server; port = server.localPort
        Thread({
            while (!server.isClosed) {
                val sock = try { server.accept() } catch (_: Exception) { break }
                Thread({ handle(sock) }, "edith-http").apply { isDaemon = true }.start()
                if (System.currentTimeMillis() - lastHit > 30 * 60_000L) stop()
            }
        }, "edith-server").apply { isDaemon = true }.start()
        return port
    }

    @Synchronized fun stop() { try { ss?.close() } catch (_: Exception) {}; ss = null; port = 0 }

    private fun handle(sock: Socket) {
        sock.use { s ->
            try {
                s.soTimeout = 10_000
                val inp = s.getInputStream().bufferedReader(Charsets.ISO_8859_1)
                val line = inp.readLine() ?: return
                while (true) { val h = inp.readLine() ?: break; if (h.isEmpty()) break }
                lastHit = System.currentTimeMillis()
                val (code, type, body) = respond(line, provider?.invoke())
                val head = "HTTP/1.1 $code\r\nContent-Type: $type\r\nContent-Length: ${body.size}\r\nCache-Control: no-cache\r\nConnection: close\r\n\r\n"
                s.getOutputStream().apply { write(head.toByteArray(Charsets.ISO_8859_1)); write(body); flush() }
            } catch (_: Exception) {}
        }
    }

    /** Pure request → (status, type, body). */
    fun respond(requestLine: String, site: Pair<Map<String, String>, Map<String, ByteArray>>?): Triple<String, String, ByteArray> {
        val parts = requestLine.split(" ")
        if (parts.size < 2 || (parts[0] != "GET" && parts[0] != "HEAD")) return Triple("405 Method Not Allowed", "text/plain", "GET only".toByteArray())
        if (site == null) return Triple("503 Service Unavailable", "text/plain", "no project".toByteArray())
        var path = try { URLDecoder.decode(parts[1].substringBefore('?').substringBefore('#'), "UTF-8") } catch (_: Exception) { "/" }
        path = path.trimStart('/')
        if (path.isEmpty() || path.endsWith("/")) path += "index.html"
        if (path.split('/').any { it == ".." }) return Triple("403 Forbidden", "text/plain", "no".toByteArray())
        site.first[path]?.let { return Triple("200 OK", mime(path), it.toByteArray(Charsets.UTF_8)) }
        site.second[path]?.let { return Triple("200 OK", mime(path), it) }
        return Triple("404 Not Found", "text/plain; charset=utf-8", "Friday: $path nahi mila".toByteArray())
    }

    fun mime(path: String): String = when (path.substringAfterLast('.').lowercase(Locale.ROOT)) {
        "html", "htm" -> "text/html; charset=utf-8"
        "css" -> "text/css; charset=utf-8"
        "js", "mjs" -> "application/javascript; charset=utf-8"
        "json", "webmanifest" -> "application/json; charset=utf-8"
        "svg" -> "image/svg+xml"
        "png" -> "image/png"
        "txt", "md" -> "text/plain; charset=utf-8"
        else -> "application/octet-stream"
    }
}
