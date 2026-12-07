@file:androidx.annotation.OptIn(markerClass = [androidx.media3.common.util.UnstableApi::class])
package com.nishant.jarvis

import android.content.Context
import android.net.Uri
import androidx.media3.common.C
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.TransferListener
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

// =============================================================================== v1.26: resolver chain (see MusicResolve in Music.kt)
/** Finds a stream URL that actually answers (test-read) for a video id, trying resolvers in order, remembering the one that worked. */
object MusicChain {
    @Volatile var lastGood: String? = null
    @Volatile private var invList: List<String>? = null
    @Volatile var visitor: String? = null

    /** GET a 2 KB byte range with the client's UA → HTTP status (0 = network error). */
    fun probe(url: String, ua: String): Int = try {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 7000; c.readTimeout = 9000; c.instanceFollowRedirects = true
        c.setRequestProperty("User-Agent", ua); c.setRequestProperty("Range", "bytes=0-${MusicResolve.PROBE_BYTES - 1}")
        MusicResolve.headersFor(url).forEach { (k, v) -> c.setRequestProperty(k, v) }
        val code = c.responseCode
        try { (if (code < 400) c.inputStream else c.errorStream)?.use { it.read(ByteArray(2048)) } } catch (_: Exception) {}
        c.disconnect(); code
    } catch (_: Exception) { 0 }

    private fun get(url: String, ua: String = MusicResolve.UA_FIREFOX, timeout: Int = 7000): Pair<Int, String?> = try {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = timeout; c.readTimeout = timeout + 3000; c.setRequestProperty("User-Agent", ua)
        val code = c.responseCode
        code to (if (code in 200..299) c.inputStream.bufferedReader().use { it.readText() } else null)
    } catch (e: Exception) { 0 to null }

    private fun innertube(c: MusicStream.Client, id: String): Pair<MusicStream.Stream?, String> {
        return try {
            val u = URL("https://www.youtube.com/youtubei/v1/player?prettyPrint=false").openConnection() as HttpURLConnection
            u.connectTimeout = 8000; u.readTimeout = 12000; u.requestMethod = "POST"; u.doOutput = true
            u.setRequestProperty("Content-Type", "application/json"); u.setRequestProperty("User-Agent", c.ua)
            u.setRequestProperty("X-YouTube-Client-Name", c.id.toString()); u.setRequestProperty("X-YouTube-Client-Version", c.version)
            visitor?.let { u.setRequestProperty("X-Goog-Visitor-Id", it) }
            u.outputStream.use { it.write(MusicStream.body(c, id, visitor).toByteArray()) }
            if (u.responseCode !in 200..299) return null to "HTTP ${u.responseCode}"
            val a = MusicStream.parse(u.inputStream.bufferedReader().use { it.readText() }, c)
            a.stream to (a.status + if (a.reason.isNotBlank()) " (" + a.reason.take(60) + ")" else "")
        } catch (e: Exception) { null to (e.javaClass.simpleName) }
    }

    private fun invidious(id: String): Pair<MusicStream.Stream?, String> {
        val hosts = (invList ?: run {
            val l = get("https://api.invidious.io/instances.json?sort_by=health", timeout = 5000).second?.let { MusicResolve.invidiousList(it) }.orEmpty()
            (l + MusicResolve.INVIDIOUS).distinct().take(8).also { invList = it }
        })
        var why = "koi instance nahi mila"
        for (h in hosts.take(5)) {
            val (code, txt) = get("https://$h/api/v1/videos/$id?local=true&fields=adaptiveFormats,lengthSeconds", timeout = 5000)
            val s = txt?.let { MusicResolve.invidious(it, h) }
            if (s != null) {
                val p = probe(s.url, s.ua)
                if (MusicResolve.probeOk(p)) return s to "$h ✓"
                why = "$h: stream HTTP $p"
            } else why = "$h: HTTP $code"
        }
        return null to why
    }

    private fun piped(id: String): Pair<MusicStream.Stream?, String> {
        var why = "koi instance nahi mila"
        for (h in MusicResolve.PIPED.take(4)) {
            val (code, txt) = get("https://$h/streams/$id", timeout = 5000)
            val s = txt?.let { MusicResolve.piped(it) }
            if (s != null) {
                val p = probe(s.url, s.ua)
                if (MusicResolve.probeOk(p)) return s to "$h ✓"
                why = "$h: stream HTTP $p"
            } else why = "$h: HTTP $code"
        }
        return null to why
    }

    /** One resolver → a stream that answered the test-read, or null + why (both logged to the Music Doctor). */
    fun tryOne(ctx: Context?, name: String, id: String): MusicStream.Stream? {
        val (s, why) = when (name) {
            "NEWPIPE" -> MusicNewPipe.stream(id)
            "INVIDIOUS" -> invidious(id)
            "PIPED" -> piped(id)
            else -> MusicStream.CLIENTS.firstOrNull { it.name == name }?.let { innertube(it, id) } ?: (null to "unknown")
        }
        if (s == null) { MusicDoctor.log(MusicDoctor.Try(name, false, why)); return null }
        if (name == "INVIDIOUS" || name == "PIPED") { MusicDoctor.log(MusicDoctor.Try(name, true, why)); return s }   // already test-read
        val ua = MusicResolve.uaFor(s.url, s.ua)
        val code = probe(s.url, ua)
        MusicDoctor.log(MusicDoctor.Try(name, MusicResolve.probeOk(code), "${why.take(40)} · test-read HTTP $code"))
        if (!MusicResolve.probeOk(code)) { MusicDoctor.lastHttp = code; return null }
        return s.copy(ua = ua)
    }

    /** Walk the chain. [skip] = resolvers that already failed for this song (e.g. a 403 mid-song). */
    fun resolve(ctx: Context?, id: String, skip: Set<String> = emptySet(), visitorFetch: (() -> String?)? = null): MusicStream.Stream? {
        if (visitor == null) visitor = try { visitorFetch?.invoke() } catch (_: Throwable) { null }
        for (r in MusicResolve.order(lastGood, skip)) {
            val s = tryOne(ctx, r, id) ?: continue
            lastGood = r; return s
        }
        return null
    }

    /** ExoPlayer source: same UA + client headers as the URL's client, 1 MB byte ranges. */
    fun httpParams(s: MusicStream.Stream): Pair<String, Map<String, String>> = MusicResolve.uaFor(s.url, s.ua) to MusicResolve.headersFor(s.url)
    fun factory(s: MusicStream.Stream): DataSource.Factory {
        val (ua, hdr) = httpParams(s)
        val http = DefaultHttpDataSource.Factory().setUserAgent(ua).setDefaultRequestProperties(hdr)
            .setAllowCrossProtocolRedirects(true).setConnectTimeoutMs(10_000).setReadTimeoutMs(15_000)
        val total = MusicResolve.clen(s.url)
        return DataSource.Factory { ChunkedDataSource(http.createDataSource(), MusicResolve.CHUNK, total) }
    }
}

/** Reads any byte range as a series of ≤[chunk] requests (YouTube cuts/403s large open-ended ranges). Transparent to ExoPlayer. */
class ChunkedDataSource(private val up: DataSource, private val chunk: Long, private val totalHint: Long?) : DataSource {
    private var spec: DataSpec? = null
    private var pos = 0L
    private var end = -1L            // absolute, exclusive; −1 = unknown
    private var left = 0L
    private var open = false
    private var total: Long? = null
    val requested = mutableListOf<Pair<Long, Long>>()   // (start, length) of every upstream request — tests read this

    override fun addTransferListener(transferListener: TransferListener) = up.addTransferListener(transferListener)
    override fun open(dataSpec: DataSpec): Long {
        spec = dataSpec; pos = dataSpec.position; total = totalHint
        end = if (dataSpec.length != C.LENGTH_UNSET.toLong()) pos + dataSpec.length else (total ?: -1L)
        if (!openChunk()) return 0
        return if (end >= 0) end - dataSpec.position else C.LENGTH_UNSET.toLong()
    }
    private fun openChunk(): Boolean {
        val want = if (end >= 0) end - pos else -1L
        if (want == 0L) return false
        val (s, len) = MusicResolve.chunk(pos, null, want, chunk)
        requested += s to len
        val got = up.open(spec!!.buildUpon().setPosition(s).setLength(len).build())
        open = true
        if (total == null) {
            val cr = up.responseHeaders.entries.firstOrNull { it.key.equals("Content-Range", true) }?.value?.firstOrNull()
            total = cr?.substringAfterLast('/')?.trim()?.toLongOrNull()
            if (end < 0 && total != null && spec!!.length == C.LENGTH_UNSET.toLong()) end = total!!
        }
        left = if (got != C.LENGTH_UNSET.toLong()) got else len
        return true
    }
    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        if (left <= 0L) {
            if (open) { up.close(); open = false }
            if (end >= 0 && pos >= end) return C.RESULT_END_OF_INPUT
            val more = try { openChunk() } catch (e: androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException) { if (e.responseCode == 416 && end < 0) false else throw e }
            if (!more) return C.RESULT_END_OF_INPUT
        }
        val n = up.read(buffer, offset, minOf(length.toLong(), left).toInt())
        if (n == C.RESULT_END_OF_INPUT) {
            if (open) { up.close(); open = false }
            if (end < 0 || pos >= end) return C.RESULT_END_OF_INPUT
            left = 0; return read(buffer, offset, length)
        }
        pos += n; left -= n
        return n
    }
    override fun getUri(): Uri? = up.uri ?: spec?.uri
    override fun getResponseHeaders(): Map<String, List<String>> = up.responseHeaders
    override fun close() { if (open) { try { up.close() } finally { open = false } } }
}

/** NewPipeExtractor (GPLv3, TeamNewPipe): deciphers YouTube's web/TV formats the plain InnerTube clients can't use. */
object MusicNewPipe {
    @Volatile private var inited = false
    private class Dl : org.schabi.newpipe.extractor.downloader.Downloader() {
        override fun execute(request: org.schabi.newpipe.extractor.downloader.Request): org.schabi.newpipe.extractor.downloader.Response {
            val c = URL(request.url()).openConnection() as HttpURLConnection
            c.connectTimeout = 8000; c.readTimeout = 12000; c.requestMethod = request.httpMethod()
            c.setRequestProperty("User-Agent", MusicResolve.UA_FIREFOX)
            request.headers().forEach { (k, vs) -> vs.forEach { v -> c.addRequestProperty(k, v) } }
            val data = request.dataToSend()
            if (data != null) { c.doOutput = true; c.outputStream.use { it.write(data) } }
            val code = c.responseCode
            if (code == 429) throw org.schabi.newpipe.extractor.exceptions.ReCaptchaException("rate limited", request.url())
            val body = try { (if (code < 400) c.inputStream else c.errorStream)?.bufferedReader()?.use { it.readText() } ?: "" } catch (_: Exception) { "" }
            val hdrs = c.headerFields.filterKeys { it != null }
            return org.schabi.newpipe.extractor.downloader.Response(code, c.responseMessage, hdrs, body, c.url.toString())
        }
    }
    @Synchronized private fun init() {
        if (inited) return
        org.schabi.newpipe.extractor.NewPipe.init(Dl(), org.schabi.newpipe.extractor.localization.Localization("en", "IN"), org.schabi.newpipe.extractor.localization.ContentCountry("IN"))
        inited = true
    }
    fun stream(id: String): Pair<MusicStream.Stream?, String> = try {
        init()
        val info = org.schabi.newpipe.extractor.stream.StreamInfo.getInfo(org.schabi.newpipe.extractor.ServiceList.YouTube, "https://www.youtube.com/watch?v=$id")
        val audio = info.audioStreams.filter { it.isUrl && it.deliveryMethod == org.schabi.newpipe.extractor.stream.DeliveryMethod.PROGRESSIVE_HTTP }
        val best = audio.sortedWith(compareByDescending<org.schabi.newpipe.extractor.stream.AudioStream> { if (it.format == org.schabi.newpipe.extractor.MediaFormat.M4A) 1 else 0 }.thenByDescending { it.averageBitrate }).firstOrNull()
        if (best == null) null to "audio stream nahi mila (${info.audioStreams.size} total)"
        else MusicStream.Stream(best.content, best.itag, best.format?.mimeType ?: "audio/mp4", best.averageBitrate * 1000, info.duration * 1000, 5 * 3600,
            MusicResolve.uaFor(best.content, MusicResolve.UA_FIREFOX), "NEWPIPE") to "OK"
    } catch (e: Throwable) { null to (e.javaClass.simpleName + ": " + (e.message ?: "").take(60)) }
}
