package com.nishant.jarvis

import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.security.MessageDigest
import java.security.SecureRandom
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.UUID
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory

/**
 * v1.3 "Natural voice (online, free)": Microsoft Edge's read-aloud neural TTS (the consumer endpoint the open-source
 * edge-tts project uses). Unofficial and free: no key, no account. Plain Kotlin: a tiny RFC 6455 websocket client over
 * the platform's TLS socket (no third-party library), the Sec-MS-GEC token, and WordBoundary metadata for lip sync.
 *
 * The service accepts one <voice> + one <prosody> per request (custom SSML such as <break> returns no audio, verified
 * 2026-10-25), so pauses come from punctuation and from the short gaps [NaturalVoice] puts between sentences.
 */
object EdgeTts {
    const val HOST = "speech.platform.bing.com"
    const val TRUSTED_CLIENT_TOKEN = "6A5AA1D4EAFF4E9FB37E23D68491D6F4"
    private const val PATH = "/consumer/speech/synthesize/readaloud/edge/v1"
    const val CHROMIUM_FULL_VERSION = "143.0.3650.75"
    private val CHROMIUM_MAJOR = CHROMIUM_FULL_VERSION.substringBefore('.')
    const val SEC_MS_GEC_VERSION = "2-$CHROMIUM_FULL_VERSION"
    const val DEFAULT_VOICE = "hi-IN-MadhurNeural"

    /** v1.13 "Boss" presets (his 6:18 PM ask, like a competitor reel): a neural voice + rate +8% + pitch +10 Hz. */
    data class Preset(val voice: String, val rateAdj: Int, val pitchHz: Int)
    /** v1.14: the presets live in [VoiceCatalog] (Boss, Deep, Cute, Calm, News anchor...). */
    val PRESETS: Map<String, Preset> get() = VoiceCatalog.PRESETS
    fun resolve(id: String): Preset {
        // v1.14.1 FRIDAY Masti mode: "masti:<voice id>" = that voice/preset, slightly warmer (+5% rate, +5 Hz pitch)
        if (id.startsWith(Masti.VOICE_PREFIX)) { val p = resolve(id.removePrefix(Masti.VOICE_PREFIX)); return Preset(p.voice, p.rateAdj + Masti.RATE_ADJ, p.pitchHz + Masti.PITCH_HZ) }
        return PRESETS[id] ?: Preset(id, 0, 0)
    }
    /** "+5%" + 8 → "+13%". */
    fun addPct(rate: String, adj: Int): String {
        val v = (rate.trim().removeSuffix("%").toIntOrNull() ?: 0) + adj
        return (if (v >= 0) "+" else "") + v + "%"
    }

    /** id -> label (Hinglish-friendly) for the Settings picker. */
    val VOICES = listOf(
        "boss:ava" to "★ Ava Boss (Hindi + English, female, confident) — Friday default",
        "boss:swara" to "Swara Boss (Hindi/Hinglish, female, confident)",
        "boss:emma" to "Emma Boss (Hindi + English, female) — Friday ★",
        "hi-IN-MadhurNeural" to "Madhur (Hindi/Hinglish, male) ★",
        "en-IN-PrabhatNeural" to "Prabhat (Indian English, male)",
        "hi-IN-SwaraNeural" to "Swara (Hindi/Hinglish, female)",
        "en-IN-NeerjaNeural" to "Neerja (Indian English, female)",
        "en-US-GuyNeural" to "Guy (American English, male)",
        // v1.4 (samples 1-6 he liked). Multilingual ones speak Hindi: Hinglish is converted to Devanagari for them.
        "en-US-AndrewMultilingualNeural" to "1 · Andrew (Hindi + English, male)",
        "en-US-BrianMultilingualNeural" to "2 · Brian (Hindi + English, male)",
        "en-AU-WilliamMultilingualNeural" to "3 · William (Hindi + English, male)",
        "en-GB-RyanNeural" to "4 · Ryan — Friday British (English only)",
        "en-GB-ThomasNeural" to "5 · Thomas — Friday British (English only)",
        "en-US-AvaMultilingualNeural" to "6 · Ava (Hindi + English, female) — Friday ★"
    )

    /** v1.4: "voice 1..6" = the numbered samples he heard. */
    val NUMBERED = listOf("en-US-AndrewMultilingualNeural", "en-US-BrianMultilingualNeural", "en-AU-WilliamMultilingualNeural",
        "en-GB-RyanNeural", "en-GB-ThomasNeural", "en-US-AvaMultilingualNeural")

    /** English-only voices (Hindi words would sound wrong): replies are asked in English for them. */
    fun englishOnly(voice: String) = VoiceCatalog.englishOnly(voice)

    /** Seconds to add to the phone clock (server Date minus phone time), learnt from a 403. */
    @Volatile var clockSkewSec: Double = 0.0

    data class Word(val offsetMs: Int, val durMs: Int, val text: String)
    class Result(val mp3: ByteArray, val words: List<Word>)
    class TtsError(msg: String, val status: Int = 0) : Exception(msg)

    // ------------------------------------------------------------------ SSML
    fun escapeXml(s: String): String {
        val sb = StringBuilder(s.length + 16)
        for (ch in s) {
            when {
                ch == '&' -> sb.append("&amp;")
                ch == '<' -> sb.append("&lt;")
                ch == '>' -> sb.append("&gt;")
                ch == '"' -> sb.append("&quot;")
                ch == '\'' -> sb.append("&apos;")
                // the service rejects control characters (vertical tab etc.)
                ch.code < 32 && ch != '\n' -> sb.append(' ')
                else -> sb.append(ch)
            }
        }
        return sb.toString()
    }

    fun ratePct(speed: Float): String {
        val p = Math.round((speed.coerceIn(0.5f, 2f) - 1f) * 100f)
        return (if (p >= 0) "+" else "") + p + "%"
    }

    fun pitchHz(hz: Int): String = (if (hz >= 0) "+" else "") + hz + "Hz"

    fun ssml(text: String, voice: String, rate: String, pitch: String): String =
        "<speak version='1.0' xmlns='http://www.w3.org/2001/10/synthesis' xml:lang='en-US'>" +
            "<voice name='$voice'><prosody pitch='$pitch' rate='$rate' volume='+0%'>" +
            escapeXml(text) + "</prosody></voice></speak>"

    // ------------------------------------------------------------------ metadata
    /** Parses one audio.metadata JSON body; returns WordBoundary entries (offsets in 100-ns ticks -> ms). */
    private val META_RE = Regex("\"Type\"\\s*:\\s*\"WordBoundary\"[\\s\\S]*?\"Offset\"\\s*:\\s*(\\d+)[\\s\\S]*?\"Duration\"\\s*:\\s*(\\d+)[\\s\\S]*?\"Text\"\\s*:\\s*\"((?:[^\"\\\\]|\\\\.)*)\"")

    fun parseMetadata(json: String): List<Word> {
        val out = ArrayList<Word>()
        try {
            for (m in META_RE.findAll(json)) {
                val text = m.groupValues[3].replace("\\\"", "\"").replace("\\\\", "\\")
                out.add(Word((m.groupValues[1].toLong() / 10_000L).toInt(), (m.groupValues[2].toLong() / 10_000L).toInt(), text))
            }
        } catch (_: Exception) {}
        return out
    }

    // ------------------------------------------------------------------ synthesis
    private fun jsDate(): String {
        val f = SimpleDateFormat("EEE MMM dd yyyy HH:mm:ss 'GMT+0000 (Coordinated Universal Time)'", Locale.US)
        f.timeZone = TimeZone.getTimeZone("UTC")
        return f.format(Date())
    }

    private fun connId() = UUID.randomUUID().toString().replace("-", "")

    private val rnd = SecureRandom()
    private fun muid(): String { val b = ByteArray(16); rnd.nextBytes(b); return b.joinToString("") { "%02X".format(it) } }

    /**
     * Blocking: synthesize [text] (keep it under ~1000 chars; [NaturalVoice] splits by sentence).
     * Throws [TtsError] / IOException on any failure so the caller can fall back to the phone voice.
     */
    fun synth(text: String, voice: String = DEFAULT_VOICE, rate: String = "+0%", pitch: String = "+0Hz",
              connectTimeoutMs: Int = 5000, readTimeoutMs: Int = 10000): Result {
        try {
            return synthOnce(text, voice, rate, pitch, connectTimeoutMs, readTimeoutMs)
        } catch (e: TtsError) {
            // 403 = token rejected, usually a wrong phone clock: learn the skew from the server Date and retry once
            if (e.status == 403) return synthOnce(text, voice, rate, pitch, connectTimeoutMs, readTimeoutMs)
            throw e
        }
    }

    private fun synthOnce(text: String, voice: String, rate: String, pitch: String, cto: Int, rto: Int): Result {
        val now = System.currentTimeMillis() / 1000.0 + clockSkewSec
        val url = "$PATH?TrustedClientToken=$TRUSTED_CLIENT_TOKEN&ConnectionId=${connId()}" +
            "&Sec-MS-GEC=${GecToken.generate(now)}&Sec-MS-GEC-Version=$SEC_MS_GEC_VERSION"
        val headers = linkedMapOf(
            "Pragma" to "no-cache",
            "Cache-Control" to "no-cache",
            "Origin" to "chrome-extension://jdiccldimpdaibmpdkjnbmckianbfold",
            "User-Agent" to "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) " +
                "Chrome/$CHROMIUM_MAJOR.0.0.0 Safari/537.36 Edg/$CHROMIUM_MAJOR.0.0.0",
            "Accept-Language" to "en-US,en;q=0.9",
            "Cookie" to "muid=${muid()};"
        )
        val ws = MiniWebSocket.connect(HOST, url, headers, cto, rto)
        try {
            ws.sendText("X-Timestamp:${jsDate()}\r\nContent-Type:application/json; charset=utf-8\r\nPath:speech.config\r\n\r\n" +
                "{\"context\":{\"synthesis\":{\"audio\":{\"metadataoptions\":{\"sentenceBoundaryEnabled\":\"false\",\"wordBoundaryEnabled\":\"true\"}," +
                "\"outputFormat\":\"audio-24khz-48kbitrate-mono-mp3\"}}}}\r\n")
            ws.sendText("X-RequestId:${connId()}\r\nContent-Type:application/ssml+xml\r\nX-Timestamp:${jsDate()}Z\r\nPath:ssml\r\n\r\n" +
                ssml(text, voice, rate, pitch))
            val audio = ByteArrayOutputStream()
            val words = ArrayList<Word>()
            while (true) {
                val msg = ws.receive() ?: throw TtsError("connection closed before turn.end")
                if (msg.text != null) {
                    val sep = msg.text.indexOf("\r\n\r\n")
                    val head = if (sep >= 0) msg.text.substring(0, sep) else msg.text
                    val body = if (sep >= 0) msg.text.substring(sep + 4) else ""
                    when {
                        head.contains("Path:audio.metadata") -> words.addAll(parseMetadata(body))
                        head.contains("Path:turn.end") -> break
                    }
                } else if (msg.binary != null) {
                    val b = msg.binary
                    if (b.size < 2) continue
                    val hl = ((b[0].toInt() and 0xff) shl 8) or (b[1].toInt() and 0xff)
                    if (hl + 2 > b.size) continue
                    val head = String(b, 2, hl, Charsets.US_ASCII)
                    if (!head.contains("Path:audio")) continue
                    val start = 2 + hl
                    if (b.size > start && head.contains("audio/mpeg")) audio.write(b, start, b.size - start)
                }
            }
            if (audio.size() == 0) throw TtsError("no audio received (voice or text rejected)")
            return Result(audio.toByteArray(), words)
        } finally {
            ws.close()
        }
    }

    fun sha1(s: String): String = MessageDigest.getInstance("SHA-1").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }

    // ================================================================== Sec-MS-GEC (v2)
    /** Port of edge-tts 7.3 drm.generate_sec_ms_gec_v2: "<cs64 16 hex>-<sha256 64 hex>" over the 5-minute tick string. */
    object GecToken {
        private const val WIN_EPOCH = 11644473600L
        private fun i(vararg v: Long) = IntArray(v.size) { v[it].toInt() }
        private val INITIAL = i(0x6A09E667, 0xBB67AE85, 0x3C6EF372, 0xA54FF53A, 0x510E527F, 0x9B05688C, 0x1F83D9AB, 0x5BE0CD19)
        private val STATE = i(0xFD9FBEA2, 0x91243CE7, 0xBE499094, 0xCD2E1E0A, 0x6C006F49, 0x04BD35AB, 0xFEB0A7E4, 0x03EFFBD2)
        private val SCHEDULE = i(0xEB24BF9E, 0x1558691F, 0xA0C09EE2, 0x0CFA32BA, 0xA622EE8C, 0xD1DD9491, 0xC0DD25A0,
            0xF9E70AB6, 0xF0C31573, 0x7058CE4E, 0x7188E606, 0x00E5AB33, 0xD258B060, 0x72766564)
        private val K = i(0x428A2F98, 0x71374491, 0xB5C0FBCF, 0xE9B5DBA5, 0x3956C25B, 0x59F111F1, 0x923F82A4, 0xAB1C5ED5,
            0xD807AA98, 0x12835B01, 0x243185BE, 0x550C7DC3, 0x72BE5D74, 0x80DEB1FE, 0x9BDC06A7, 0xC19BF174,
            0xE49B69C1, 0xEFBE4786, 0x0FC19DC6, 0x240CA1CC, 0x2DE92C6F, 0x4A7484AA, 0x5CB0A9DC, 0x76F988DA,
            0x983E5152, 0xA831C66D, 0xB00327C8, 0xBF597FC7, 0xC6E00BF3, 0xD5A79147, 0x06CA6351, 0x14292967,
            0x27B70A85, 0x2E1B2138, 0x4D2C6DFC, 0x53380D13, 0x650A7354, 0x766A0ABB, 0x81C2C92E, 0x92722C85,
            0xA2BFE8A1, 0xA81A664B, 0xC24B8B70, 0xC76C51A3, 0xD192E819, 0xD6990624, 0xF40E3585, 0x106AA070,
            0x19A4C116, 0x1E376C08, 0x2748774C, 0x34B0BCB5, 0x391C0CB3, 0x4ED8AA4A, 0x5B9CCA4F, 0x682E6FF3,
            0x748F82EE, 0x78A5636F, 0x84C87814, 0x8CC70208, 0x90BEFFFA, 0xA4506CEB, 0xBEF9A3F7, 0xC67178F2)
        private val ADJ = 0xC9DC06A7L.toInt()
        private val K_BLOCK = K.copyOf().also { it[14] = ADJ }
        private val SIGMA0_ADJ = 0x059C0B80
        private val SIGMA1_ADJ = 0x000B92C0
        private val CS64 = arrayOf(
            longArrayOf(0xE82E91B1, 0xB32700D0), longArrayOf(0x44DE24C6, 0x88DFF51D), longArrayOf(0x3BEB65BC, 0x29514038),
            longArrayOf(0xC89C5933, 0xB328CBDF), longArrayOf(0x8D1EC211, 0xD405B4D5), longArrayOf(0x314EF5D5, 0x26E55F3C),
            longArrayOf(0xE92491B1, 0x607801C6), longArrayOf(0xF0A5B9D5, 0x82B2C1FB), longArrayOf(0x06064CF3, 0xFA51A3DA),
            longArrayOf(0xDA79FA60, 0x207CC464), longArrayOf(0xBED20560, 0x3C3C74F3), longArrayOf(0x89F9C9F8, 0xD2D14B61),
            longArrayOf(0x35FA38C6, 0xBB04A2C1), longArrayOf(0xCB49E3C6, 0xC5626167))
        private val CS64_FACTOR = 0x82893933L.toInt()
        private val CS64_ADJ0 = 0xF2F90B1AL.toInt()
        private val CS64_ADJ1 = 0x0B1A0000

        private fun rol16(v: Int) = v.rotateLeft(16)
        private fun s0(x: Int) = (x ushr 7) xor (x shl 25) xor (x ushr 18) xor (x shl 14) xor (x ushr 3)
        private fun s1(x: Int) = (x ushr 17) xor (x shl 15) xor (x ushr 19) xor (x shl 13) xor (x ushr 10)

        private fun rounds(state: IntArray, w: IntArray, first: Int): IntArray {
            var a = state[0]; var b = state[1]; var c = state[2]; var d = state[3]
            var e = state[4]; var f = state[5]; var g = state[6]; var h = state[7]
            val k = if (first == 14) K_BLOCK else K
            for (idx in first until 64) {
                val t1 = h + (e.rotateRight(6) xor e.rotateRight(11) xor e.rotateRight(25)) + (g xor (e and (f xor g))) + k[idx] + w[idx]
                val t2 = (a.rotateRight(2) xor a.rotateRight(13) xor a.rotateRight(22)) + ((a and b) or (c and (a or b)))
                h = g; g = f; f = e; e = d + t1; d = c; c = b; b = a; a = t1 + t2
            }
            return intArrayOf(a, b, c, d, e, f, g, h)
        }

        private fun expand(w: IntArray, first: Int) {
            for (idx in first until 64) w[idx] = s1(w[idx - 2]) + w[idx - 7] + s0(w[idx - 15]) + w[idx - 16]
        }

        private fun be(b: ByteArray, from: Int, to: Int): Int { var v = 0; for (j in from until to) v = (v shl 8) or (b[j].toInt() and 0xff); return v }

        private fun init7(d: ByteArray): IntArray {
            val w = IntArray(64)
            w[14] = be(d, 0, 3); w[15] = be(d, 3, 7)
            for (idx in 16 until 30) {
                var v = SCHEDULE[idx - 16]
                if (idx - 2 >= 14) v += if (idx == 16) (s1(w[idx - 2]) xor SIGMA1_ADJ) else s1(w[idx - 2])
                if (idx - 7 >= 14) v += w[idx - 7]
                if (idx - 15 >= 14) v += if (idx == 29) (s0(w[idx - 15]) xor SIGMA0_ADJ) else s0(w[idx - 15])
                w[idx] = v
            }
            w[30] = s1(w[28]) + w[23] + s0(w[15]) + w[14] + ADJ - K[14]
            expand(w, 31)
            val working = rounds(STATE, w, 14)
            return IntArray(8) { INITIAL[it] + working[it] }
        }

        fun sha256(data: ByteArray): ByteArray {
            require(data.size >= 7)
            val length = 57L + data.size
            val padLen = Math.floorMod(55 - length, 64L).toInt()
            val rest = data.copyOfRange(7, data.size)
            val padded = ByteArray(rest.size + 1 + padLen + 8)
            System.arraycopy(rest, 0, padded, 0, rest.size)
            padded[rest.size] = 0x80.toByte()
            val bits = length * 8
            for (j in 0 until 8) padded[padded.size - 1 - j] = (bits ushr (8 * j)).toByte()
            var state = init7(data.copyOfRange(0, 7))
            var off = 0
            while (off < padded.size) {
                val w = IntArray(64)
                for (j in 0 until 16) w[j] = be(padded, off + 4 * j, off + 4 * j + 4)
                expand(w, 16)
                val working = rounds(state, w, 0)
                state = IntArray(8) { state[it] + working[it] }
                off += 64
            }
            val out = ByteArray(32)
            for (j in 0 until 8) for (q in 0 until 4) out[4 * j + q] = (state[j] ushr (24 - 8 * q)).toByte()
            return out
        }

        private fun le(b: ByteArray, o: Int) = (b[o].toInt() and 0xff) or ((b[o + 1].toInt() and 0xff) shl 8) or
            ((b[o + 2].toInt() and 0xff) shl 16) or ((b[o + 3].toInt() and 0xff) shl 24)

        fun cs64(data: ByteArray, digest: ByteArray): Pair<Int, Int> {
            val keyA = le(digest, 0) or 1
            val keyB = le(digest, 4) or 1
            val factors = intArrayOf(keyA * CS64_FACTOR, keyB * CS64_FACTOR)
            val terms = ArrayList<Int>(); val offsets = ArrayList<Int>()
            for ((idx, co) in CS64.withIndex()) { terms.add(co[0].toInt() * factors[idx % 2]); offsets.add(co[1].toInt()) }
            // little-endian words of 0x00 + data, zero-padded to an even word count
            val src = ByteArray(1 + data.size).also { System.arraycopy(data, 0, it, 1, data.size) }
            val padded = src.copyOf(src.size + Math.floorMod(-src.size, 4))
            var nWords = padded.size / 4
            val words = IntArray(nWords + (nWords % 2)) { if (it < nWords) le(padded, 4 * it) else 0 }
            nWords = words.size
            for (idx in 0 until nWords) {
                val word = words[idx]
                var term = word * (if (idx % 2 == 0) keyA else keyB)
                var offset = rol16(word) * (if (idx % 2 == 0) 0xEF0569FBL.toInt() else 0xC31713DBL.toInt())
                if (idx == 0) { term += CS64_ADJ0 * factors[0]; offset += CS64_ADJ1 }
                terms.add(term); offsets.add(offset)
            }
            var swapAcc = 0; var swapLast = 0; var state = 0; var acc = 0
            var idx = 0
            while (idx < terms.size) {
                val x = terms[idx]; val y = terms[idx + 1]
                var t = rol16(offsets[idx] + x)
                var q = t * 0x76F50F34
                swapAcc += rol16(q) * 0xC3EFEA97L.toInt() + q
                t = rol16(offsets[idx + 1] + y)
                q = t * 0x1881CE3C
                swapLast = rol16(q) * 0x35BD1EC9 + q
                swapAcc += swapLast
                state = state * keyA + x
                state = rol16(state) * 0xCF98B111L.toInt()
                state = rol16(state) * 0x87085B9FL.toInt()
                state = rol16(state) * 0x12CEB96D
                state = rol16(state) * 0x257E1D83
                acc += state
                t = state * keyB + y
                t = rol16(t) * 0xA27416F5L.toInt()
                t = rol16(t) * 0xD38396FFL.toInt()
                state = rol16(rol16(t) * 0x7C932B89) * 0xBFA49F69L.toInt()
                acc += state
                idx += 2
            }
            return (swapLast xor state) to (swapAcc xor acc)
        }

        fun ticks(unixSec: Double): Long {
            var s = Math.floor(unixSec).toLong() + WIN_EPOCH
            s -= Math.floorMod(s, 300L)
            return s * 10_000_000L
        }

        fun generate(unixSec: Double = System.currentTimeMillis() / 1000.0): String {
            val data = (ticks(unixSec).toString() + TRUSTED_CLIENT_TOKEN).toByteArray(Charsets.US_ASCII)
            val dig = sha256(data)
            val (a, b) = cs64(data, dig)
            val sb = StringBuilder()
            for (v in intArrayOf(a, b)) for (q in 0 until 4) sb.append("%02X".format((v ushr (8 * q)) and 0xff))
            sb.append('-')
            for (x in dig) sb.append("%02X".format(x.toInt() and 0xff))
            return sb.toString()
        }
    }
}

/** The smallest websocket client that does the job: TLS, upgrade handshake, masked client frames, fragmented server frames. */
class MiniWebSocket private constructor(private val sock: SSLSocket, private val ins: InputStream, private val out: OutputStream) {
    class Msg(val text: String?, val binary: ByteArray?)

    companion object {
        private val rnd = SecureRandom()

        fun connect(host: String, pathAndQuery: String, headers: Map<String, String>, connectTimeoutMs: Int, readTimeoutMs: Int): MiniWebSocket {
            val factory = SSLSocketFactory.getDefault() as SSLSocketFactory
            val raw = java.net.Socket()
            raw.connect(InetSocketAddress(host, 443), connectTimeoutMs)
            raw.soTimeout = readTimeoutMs
            val s = factory.createSocket(raw, host, 443, true) as SSLSocket
            s.soTimeout = readTimeoutMs
            try { s.sslParameters = s.sslParameters.apply { endpointIdentificationAlgorithm = "HTTPS" } } catch (_: Exception) {}
            s.startHandshake()
            val onAndroid = System.getProperty("java.vendor").orEmpty().contains("Android", ignoreCase = true)
            if (onAndroid && !HttpsURLConnection.getDefaultHostnameVerifier().verify(host, s.session)) {
                try { s.close() } catch (_: Exception) {}
                throw EdgeTts.TtsError("TLS hostname mismatch")
            }
            val ins = s.inputStream.buffered()
            val out = s.outputStream
            val keyBytes = ByteArray(16).also { rnd.nextBytes(it) }
            val key = java.util.Base64.getEncoder().encodeToString(keyBytes)
            val req = StringBuilder()
            req.append("GET ").append(pathAndQuery).append(" HTTP/1.1\r\n")
            req.append("Host: ").append(host).append("\r\n")
            req.append("Upgrade: websocket\r\nConnection: Upgrade\r\n")
            req.append("Sec-WebSocket-Key: ").append(key).append("\r\nSec-WebSocket-Version: 13\r\n")
            for ((k, v) in headers) req.append(k).append(": ").append(v).append("\r\n")
            req.append("\r\n")
            out.write(req.toString().toByteArray(Charsets.UTF_8)); out.flush()
            // read response head
            val head = StringBuilder()
            var last4 = 0
            while (true) {
                val c = ins.read()
                if (c < 0) throw EOFException("handshake: connection closed")
                head.append(c.toChar())
                last4 = (last4 shl 8) or c
                if (last4 == 0x0D0A0D0A) break
                if (head.length > 16384) throw EdgeTts.TtsError("handshake: header too long")
            }
            val lines = head.split("\r\n")
            val status = lines.firstOrNull()?.split(" ")?.getOrNull(1)?.toIntOrNull() ?: 0
            if (status != 101) {
                lines.firstOrNull { it.startsWith("Date:", ignoreCase = true) }?.let { line ->
                    try {
                        val f = SimpleDateFormat("EEE, dd MMM yyyy HH:mm:ss zzz", Locale.US)
                        val server = f.parse(line.substringAfter(':').trim())!!.time / 1000.0
                        EdgeTts.clockSkewSec += server - (System.currentTimeMillis() / 1000.0 + EdgeTts.clockSkewSec)
                    } catch (_: Exception) {}
                }
                try { s.close() } catch (_: Exception) {}
                throw EdgeTts.TtsError("handshake HTTP $status", status)
            }
            return MiniWebSocket(s, ins, out)
        }
    }

    @Synchronized private fun sendFrame(opcode: Int, payload: ByteArray) {
        val hdr = ByteArrayOutputStream()
        hdr.write(0x80 or opcode)
        val n = payload.size
        when {
            n < 126 -> hdr.write(0x80 or n)
            n < 65536 -> { hdr.write(0x80 or 126); hdr.write(n ushr 8); hdr.write(n and 0xff) }
            else -> { hdr.write(0x80 or 127); for (j in 7 downTo 0) hdr.write(((n.toLong() ushr (8 * j)) and 0xff).toInt()) }
        }
        val mask = ByteArray(4).also { rnd.nextBytes(it) }
        hdr.write(mask)
        val masked = ByteArray(n) { (payload[it].toInt() xor mask[it and 3].toInt()).toByte() }
        out.write(hdr.toByteArray()); out.write(masked); out.flush()
    }

    fun sendText(s: String) = sendFrame(0x1, s.toByteArray(Charsets.UTF_8))

    private fun readFully(n: Int): ByteArray {
        val b = ByteArray(n); var o = 0
        while (o < n) { val r = ins.read(b, o, n - o); if (r < 0) throw EOFException("socket closed"); o += r }
        return b
    }

    /** Next complete text/binary message, or null when the server closed. */
    fun receive(): Msg? {
        val buf = ByteArrayOutputStream()
        var msgOp = -1
        while (true) {
            val h = readFully(2)
            val fin = (h[0].toInt() and 0x80) != 0
            val op = h[0].toInt() and 0x0f
            val masked = (h[1].toInt() and 0x80) != 0
            var len = (h[1].toInt() and 0x7f).toLong()
            if (len == 126L) { val e = readFully(2); len = (((e[0].toInt() and 0xff) shl 8) or (e[1].toInt() and 0xff)).toLong() }
            else if (len == 127L) { val e = readFully(8); len = 0; for (x in e) len = (len shl 8) or (x.toLong() and 0xff) }
            if (len > 16L * 1024 * 1024) throw EdgeTts.TtsError("frame too large")
            val mk = if (masked) readFully(4) else null
            val p = readFully(len.toInt())
            if (mk != null) for (j in p.indices) p[j] = (p[j].toInt() xor mk[j and 3].toInt()).toByte()
            when (op) {
                0x8 -> return null
                0x9 -> { sendFrame(0xA, p); continue }
                0xA -> continue
                0x0, 0x1, 0x2 -> {
                    if (op != 0) msgOp = op
                    buf.write(p)
                    if (fin) {
                        val data = buf.toByteArray()
                        return if (msgOp == 0x1) Msg(String(data, Charsets.UTF_8), null) else Msg(null, data)
                    }
                }
                else -> continue
            }
        }
    }

    fun close() {
        try { sendFrame(0x8, byteArrayOf(0x03, 0xE8.toByte())) } catch (_: Exception) {}
        try { sock.close() } catch (_: Exception) {}
    }
}
