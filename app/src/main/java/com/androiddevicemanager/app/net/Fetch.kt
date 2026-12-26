package com.androiddevicemanager.app.net

import com.androiddevicemanager.app.Store
import com.androiddevicemanager.app.Task
import com.androiddevicemanager.app.adb.Phone
import com.androiddevicemanager.app.freeName
import com.androiddevicemanager.app.safeName
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.net.URLDecoder

/** Descarga de apps por enlace o por código numérico de Downloader (aftv.news). */
object Fetch {
    fun address(input: String): String? {
        val t = input.trim()
        return when {
            t.matches(Regex("\\d{3,9}")) -> "https://aftv.news/$t"
            t.startsWith("http://", true) || t.startsWith("https://", true) -> runCatching { URI(t).toURL(); t }.getOrNull()
            t.contains('.') && !t.contains(' ') -> "https://$t"
            else -> null
        }
    }

    /** En una página, el destino de una redirección o el primer enlace directo a una app. */
    fun linkIn(html: String, base: String): String? {
        val raw = Regex("""http-equiv=["']?refresh["']?[^>]*url=([^"'>\s]+)""", RegexOption.IGNORE_CASE).find(html)?.groupValues?.get(1)
            ?: Regex("""(?:window\.)?location(?:\.href)?\s*=\s*["']([^"']+)["']""").find(html)?.groupValues?.get(1)
            ?: Regex("""href=["']([^"']+\.(?:apk|apks|xapk|apkm)(?:\?[^"']*)?)["']""", RegexOption.IGNORE_CASE).find(html)?.groupValues?.get(1)
            ?: return null
        return runCatching { URL(URL(base), raw.replace("&amp;", "&")).toString() }.getOrNull()?.takeIf { it.startsWith("http") }
    }

    private fun open(address: String): HttpURLConnection {
        var at = address
        repeat(10) {
            val c = URL(at).openConnection() as HttpURLConnection
            c.instanceFollowRedirects = false; c.connectTimeout = 15000; c.readTimeout = 30000
            c.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 Chrome/130 Mobile Safari/537.36")
            when (val code = c.responseCode) {
                in 200..299 -> return c
                301, 302, 303, 307, 308 -> { at = URL(URL(at), c.getHeaderField("Location") ?: throw IOException("La página no dijo adónde ir")).toString(); c.disconnect() }
                404 -> throw IOException("Ese código o enlace no existe")
                else -> throw IOException("El servidor respondió con el error $code")
            }
            if (!at.startsWith("http")) throw IOException("El enlace lleva a una dirección no admitida")
        }
        throw IOException("El enlace da demasiadas vueltas")
    }

    suspend fun Task.download(start: String): File = withContext(Dispatchers.IO) {
        note = "Buscando el archivo"
        var c = open(start); var hops = 0
        while (c.contentType.orEmpty().contains("text/html")) {
            val page = c.inputStream.use { it.readNBytes(600_000).decodeToString() }
            val next = linkIn(page, c.url.toString())
            if (next == null || next == c.url.toString() || hops++ >= 3) throw IOException("Ese enlace abre una página, no una app. Copia el enlace directo de descarga.")
            c = open(next)
        }
        val said = c.getHeaderField("Content-Disposition").orEmpty()
        val name = Regex("filename\\*=(?:UTF-8'')?\"?([^\";]+)", RegexOption.IGNORE_CASE).find(said)?.groupValues?.get(1)?.let { runCatching { URLDecoder.decode(it, "UTF-8") }.getOrNull() }
            ?: Regex("filename=\"?([^\";]+)", RegexOption.IGNORE_CASE).find(said)?.groupValues?.get(1)
            ?: URLDecoder.decode(c.url.path.substringAfterLast('/').ifBlank { "descarga" }, "UTF-8")
        total = c.contentLengthLong.coerceAtLeast(0)
        val dir = Store.folder("Descargas")
        val part = File(dir, ".${System.nanoTime()}.parte")
        try {
            note = safeName(name)
            c.inputStream.use { i -> part.outputStream().use { o -> val b = ByteArray(65536); while (true) { ensureActive(); val n = i.read(b); if (n < 0) break; o.write(b, 0, n); add(n.toLong()) } } }
            if (total > 0 && part.length() != total) throw IOException("La descarga se cortó. Vuelve a intentarlo.")
            var final = safeName(name)
            val magic = part.inputStream().use { it.readNBytes(2) }
            if (!final.contains('.') && magic.contentEquals(byteArrayOf(0x50, 0x4b))) final += ".apk"
            val f = File(dir, freeName(final) { File(dir, it).exists() })
            if (!part.renameTo(f)) throw IOException("No se pudo guardar el archivo")
            Phone.scan(f); f
        } catch (e: Throwable) { part.delete(); if (!coroutineContext[kotlinx.coroutines.Job]!!.isActive) throw CancellationException(); throw e }
    }
}
