package com.nishant.jarvis

import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import kotlin.concurrent.thread

/** Minimal HTTP/1.1 mock server for the provider request-format tests (java.net only; Content-Length bodies, Connection: close). */
class AiMockServer(private val handler: (Req) -> Resp) {
    class Req(val method: String, val path: String, val headers: Map<String, String>, val body: ByteArray) { val text get() = String(body, Charsets.UTF_8) }
    class Resp(val code: Int, val type: String, val body: ByteArray)
    private val ss = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"))
    val port: Int get() = ss.localPort
    val base: String get() = "http://127.0.0.1:$port"
    @Volatile private var running = true

    init { thread(isDaemon = true, name = "ai-mock") { while (running) { val s = try { ss.accept() } catch (_: Exception) { break }; thread(isDaemon = true) { serve(s) } } } }

    private fun line(i: BufferedInputStream): String { val b = ByteArrayOutputStream(); while (true) { val c = i.read(); if (c < 0 || c == '\n'.code) break; if (c != '\r'.code) b.write(c) }; return b.toString("UTF-8") }

    private fun serve(s: Socket) = s.use {
        val i = BufferedInputStream(s.getInputStream())
        val first = line(i).split(' ')
        val h = LinkedHashMap<String, String>()
        while (true) { val l = line(i); if (l.isEmpty()) break; h[l.substringBefore(':').trim().lowercase()] = l.substringAfter(':').trim() }
        val n = h["content-length"]?.toIntOrNull() ?: 0
        val body = ByteArray(n); var off = 0; while (off < n) { val r = i.read(body, off, n - off); if (r < 0) break; off += r }
        val resp = try { handler(Req(first.getOrElse(0) { "" }, first.getOrElse(1) { "" }, h, body)) } catch (e: Exception) { Resp(500, "text/plain", (e.message ?: "err").toByteArray()) }
        val o = s.getOutputStream()
        o.write("HTTP/1.1 ${resp.code} X\r\nContent-Type: ${resp.type}\r\nContent-Length: ${resp.body.size}\r\nConnection: close\r\n\r\n".toByteArray()); o.write(resp.body); o.flush()
    }

    fun stop() { running = false; try { ss.close() } catch (_: Exception) {} }
}
