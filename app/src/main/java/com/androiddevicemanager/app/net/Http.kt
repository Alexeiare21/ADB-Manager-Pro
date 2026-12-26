package com.androiddevicemanager.app.net

import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.EOFException
import java.io.InputStream
import java.io.OutputStream
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.util.concurrent.Executors
import kotlin.concurrent.thread

class Request(val method: String, val path: String, val query: Map<String, String>, val headers: Map<String, String>, val body: InputStream, val from: String) {
    fun text(max: Int = 2_000_000) = body.readNBytes(max).decodeToString()
}

class Response(private val out: OutputStream) {
    var sent = false; private set
    fun head(code: Int, type: String?, length: Long, extra: Map<String, String> = emptyMap()) {
        sent = true
        val why = mapOf(200 to "OK", 204 to "No Content", 303 to "See Other", 400 to "Bad Request", 401 to "Unauthorized", 403 to "Forbidden", 404 to "Not Found", 409 to "Conflict", 422 to "Unprocessable", 429 to "Too Many Requests")[code] ?: "Error"
        out.write(buildString {
            append("HTTP/1.1 $code $why\r\nConnection: close\r\nX-Content-Type-Options: nosniff\r\nContent-Length: $length\r\n")
            if (type != null) append("Content-Type: $type\r\n")
            extra.forEach { (k, v) -> append("$k: $v\r\n") }
            append("\r\n")
        }.toByteArray())
    }
    fun send(code: Int, text: String = "", type: String = "application/json; charset=utf-8", extra: Map<String, String> = emptyMap()) {
        val b = text.toByteArray(); head(code, type, b.size.toLong(), extra); out.write(b); out.flush()
    }
    fun stream(i: InputStream, onBytes: (Long) -> Unit = {}) { val b = ByteArray(65536); while (true) { val n = i.read(b); if (n < 0) break; out.write(b, 0, n); onBytes(n.toLong()) }; out.flush() }
}

/** Servidor HTTP mínimo para la red local: una petición por conexión. */
class Http(private val socket: ServerSocket, private val handle: (Request, Response) -> Unit) {
    private val pool = Executors.newFixedThreadPool(12)
    val port get() = socket.localPort

    init {
        thread(name = "adm-http", isDaemon = true) {
            while (!socket.isClosed) {
                val s = runCatching { socket.accept() }.getOrNull() ?: continue
                pool.execute { runCatching { s.use(::serve) } }
            }
        }
    }

    private fun serve(s: Socket) {
        s.soTimeout = 60_000
        val i = BufferedInputStream(s.getInputStream(), 65536); val o = BufferedOutputStream(s.getOutputStream(), 65536)
        val first = line(i).split(' ')
        if (first.size < 2) return
        val h = HashMap<String, String>()
        while (true) { val l = line(i); if (l.isEmpty()) break; if (h.size > 100) return; h[l.substringBefore(':').lowercase()] = l.substringAfter(':').trim() }
        if (h["expect"]?.lowercase() == "100-continue") { o.write("HTTP/1.1 100 Continue\r\n\r\n".toByteArray()); o.flush() }
        val body: InputStream = if (h["transfer-encoding"]?.lowercase()?.contains("chunked") == true) Chunked(i) else Limited(i, h["content-length"]?.toLongOrNull() ?: 0)
        fun dec(x: String) = runCatching { URLDecoder.decode(x, "UTF-8") }.getOrDefault("")
        val q = first[1].substringAfter('?', "").split('&').filter { it.contains('=') }.associate { dec(it.substringBefore('=')) to dec(it.substringAfter('=')) }
        val r = Response(o)
        try { handle(Request(first[0], dec(first[1].substringBefore('?').replace("+", "%2B")), q, h, body, s.inetAddress.hostAddress.orEmpty()), r) }
        catch (e: Throwable) { if (!r.sent) r.send(500, "{\"message\":\"Error\"}") }
        if (!r.sent) r.send(404)
        o.flush()
        // Vaciar lo que quede evita que el otro extremo vea un corte antes de leer la respuesta.
        runCatching { s.soTimeout = 1000; var left = 1_000_000L; while (left > 0) { val n = body.skip(65536); if (n <= 0) break; left -= n } }
    }

    fun close() { runCatching { socket.close() }; pool.shutdownNow() }

    companion object {
        fun line(i: InputStream): String {
            val b = StringBuilder()
            while (true) { val c = i.read(); if (c < 0) throw EOFException(); if (c == 10) return b.toString().trimEnd('\r'); if (b.length > 16_384) throw EOFException(); b.append(c.toChar()) }
        }
    }
}

class Limited(private val i: InputStream, private var left: Long) : InputStream() {
    override fun read(): Int { val b = ByteArray(1); return if (read(b, 0, 1) < 0) -1 else b[0].toInt() and 0xff }
    override fun read(b: ByteArray, o: Int, n: Int): Int {
        if (left <= 0) return -1
        val r = i.read(b, o, minOf(n.toLong(), left).toInt())
        if (r < 0) throw EOFException("cuerpo incompleto")
        left -= r; return r
    }
}

class Chunked(private val i: InputStream) : InputStream() {
    private var left = 0L; private var end = false; private var first = true
    override fun read(): Int { val b = ByteArray(1); return if (read(b, 0, 1) < 0) -1 else b[0].toInt() and 0xff }
    override fun read(b: ByteArray, o: Int, n: Int): Int {
        if (end) return -1
        if (left == 0L) {
            if (!first) Http.line(i); first = false
            left = Http.line(i).substringBefore(';').trim().toLong(16)
            if (left == 0L) { end = true; while (Http.line(i).isNotEmpty()) Unit; return -1 }
        }
        val r = i.read(b, o, minOf(n.toLong(), left).toInt()); if (r < 0) throw EOFException(); left -= r; return r
    }
}
