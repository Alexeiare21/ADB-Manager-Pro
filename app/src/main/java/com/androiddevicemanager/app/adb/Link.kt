package com.androiddevicemanager.app.adb

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.flyfishxu.kadb.Kadb
import com.flyfishxu.kadb.shell.AdbShellPacket
import com.flyfishxu.kadb.stream.AdbStream
import com.flyfishxu.kadb.stream.AdbSyncStream
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import okio.Buffer
import okio.ForwardingSink
import okio.ForwardingSource
import okio.HashingSink
import okio.HashingSource
import okio.buffer
import okio.sink
import okio.source
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicReference
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** Entrecomilla un argumento para el shell del dispositivo. */
fun q(s: String) = "'" + s.replace("'", "'\\''") + "'"

class Out(val out: String, val err: String, val code: Int) {
    val all get() = (out + err).trim()
    val ok get() = code == 0
}

private val pool = Executors.newCachedThreadPool { Thread(it, "adm-adb").apply { isDaemon = true } }

/** Trabajo bloqueante que, al cancelarse, cierra su recurso desde otro hilo para liberarse. */
suspend fun <S : AutoCloseable, T> using(open: () -> S, block: (S) -> T): T = suspendCancellableCoroutine { cont ->
    val held = AtomicReference<S?>()
    pool.execute {
        try {
            val s = open()
            held.set(s)
            if (!cont.isActive) throw IOException("Cancelado")
            val r = block(s)
            runCatching { s.close() }
            cont.resume(r)
        } catch (e: Throwable) {
            held.get()?.let { runCatching { it.close() } }
            if (cont.isActive) cont.resumeWithException(e)
        }
    }
    cont.invokeOnCancellation { pool.execute { held.get()?.let { runCatching { it.close() } } } }
}

/** Un dispositivo conectado. Todo lo que la app hace por ADB pasa por aquí. */
class Link(val key: String, val kadb: Kadb, val usb: Boolean) {
    var online by mutableStateOf(true)
    val alive get() = kadb.connectionCheck()

    suspend fun has(feature: String): Boolean = using({ AutoCloseable {} }) { kadb.supportsFeature(feature) }

    suspend fun sh(cmd: String, timeout: Long = 20_000, onText: ((String) -> Unit)? = null): Out {
        val v2 = has("shell_v2")
        return withTimeoutOrNull(timeout) {
            if (v2) using({ kadb.openShell(cmd) }) { s ->
                val o = ByteArrayOutputStream(); val e = ByteArrayOutputStream()
                while (true) {
                    when (val p = s.read()) {
                        is AdbShellPacket.StdOut -> { o.write(p.payload); onText?.invoke(p.payload.decodeToString()) }
                        is AdbShellPacket.StdError -> { e.write(p.payload); onText?.invoke(p.payload.decodeToString()) }
                        is AdbShellPacket.Exit -> return@using Out(o.toString("UTF-8"), e.toString("UTF-8"), p.payload[0].toInt() and 0xff)
                    }
                }
                @Suppress("UNREACHABLE_CODE") error("")
            } else using({ kadb.open("shell:$cmd\necho \"#fin\$?\"") }) { s ->
                // Android 6 y anteriores no devuelven el código de salida: se pide aparte.
                val t = s.source.readUtf8().replace("\r\n", "\n")
                val i = t.lastIndexOf("#fin")
                if (i < 0) Out(t, "", 0) else Out(t.substring(0, i), "", t.substring(i + 4).trim().toIntOrNull() ?: 0)
            }
        } ?: throw IOException("El dispositivo no respondió a tiempo")
    }

    /** Salida binaria tal cual, por ejemplo una captura. */
    suspend fun raw(cmd: String, timeout: Long = 30_000): ByteArray =
        withTimeoutOrNull(timeout) { using({ kadb.open("exec:$cmd") }) { it.source.readByteArray() } }
            ?: throw IOException("El dispositivo no respondió a tiempo")

    suspend fun prop(name: String) = sh("getprop ${q(name)}").out.trim()

    suspend fun list(path: String): List<Item> {
        val dir = if (path.endsWith("/")) path else "$path/"
        val found = using({ kadb.openSync() }) { it.list(dir) }.filter { it.name != "." && it.name != ".." }
        if (found.isEmpty()) sh("ls -a ${q(dir)}").let {
            if (!it.ok || it.all.contains("Permission denied")) throw IOException(if (it.all.contains("Permission denied")) "Android no permite abrir esta carpeta sin root" else it.all)
        }
        return found.map {
            val type = it.mode and 0xF000
            val target = if (type == 0xA000) runCatching { using({ kadb.openSync() }) { s -> s.list("$dir${it.name}/") }.isNotEmpty() }.getOrDefault(false) else false
            Item(it.name, dir + it.name, type == 0x4000 || target, it.size, it.mtimeSec * 1000)
        }
    }

    suspend fun push(src: File, remote: String, onBytes: (Long) -> Unit = {}) {
        val md5 = using({ src.source() }) { s ->
            val h = HashingSource.md5(s)
            val counted = object : ForwardingSource(h) {
                override fun read(sink: Buffer, byteCount: Long) = super.read(sink, byteCount).also { if (it > 0) onBytes(it) }
            }
            kadb.openSync().use { it.send(counted.buffer(), remote, 420 /* 0644 */, src.lastModified()) }
            h.hash.hex()
        }
        verify(remote, src.length(), md5)
    }

    suspend fun pull(remote: String, dst: File, onBytes: (Long) -> Unit = {}) {
        dst.parentFile?.mkdirs()
        val part = File(dst.parentFile, dst.name + ".parte")
        try {
            val md5 = using<AdbSyncStream, String>({ kadb.openSync() }) { sync ->
                val h = HashingSink.md5(part.sink())
                val counted = object : ForwardingSink(h) {
                    override fun write(source: Buffer, byteCount: Long) { super.write(source, byteCount); onBytes(byteCount) }
                }
                counted.use { sync.recv(it, remote) }
                h.hash.hex()
            }
            verify(remote, part.length(), md5)
            if (!part.renameTo(dst)) throw IOException("No se pudo guardar ${dst.name}")
        } finally {
            part.delete()
        }
    }

    /** Compara tamaño y, si el dispositivo trae md5sum, también el contenido. */
    private suspend fun verify(remote: String, size: Long, md5: String) {
        val r = sh("md5sum ${q(remote)}", 600_000)
        val got = Regex("\\b[0-9a-f]{32}\\b").find(r.out)?.value
        if (got != null) {
            if (got != md5) throw IOException("La copia no coincide con el original; vuelve a intentarlo")
        } else {
            val there = using({ kadb.openSync() }) { it.lstat(remote).size }
            if (there and 0xFFFFFFFFL != size and 0xFFFFFFFFL) throw IOException("La copia quedó incompleta ($there de $size bytes)")
        }
    }

    /** Instala uno o varios APK (base y divididos) en una sola operación. */
    suspend fun install(apks: List<File>, options: List<String>, onBytes: (Long) -> Unit): String {
        val stream = has("cmd")
        suspend fun pkg(vararg a: String, body: File? = null): String {
            if (stream) return using<AdbStream, String>({ kadb.execCmd("package", *a) }) { s ->
                body?.source()?.use { src ->
                    val b = Buffer()
                    while (true) { val n = src.read(b, 65536); if (n < 0) break; s.sink.write(b, n); onBytes(n) }
                    s.sink.flush()
                }
                s.source.readUtf8().trim()
            }
            return sh("pm " + a.joinToString(" ") { q(it) }, 600_000).all
        }
        val temp = if (stream) emptyList() else apks.mapIndexed { i, f -> "/data/local/tmp/adm-$i-${System.nanoTime()}.apk".also { push(f, it, onBytes) } }
        val opts = options.toTypedArray()
        try {
            if (apks.size == 1) {
                return if (stream) pkg("install", *opts, "-S", apks[0].length().toString(), body = apks[0]) else pkg("install", *opts, temp[0])
            }
            val made = pkg("install-create", *opts, "-S", apks.sumOf { it.length() }.toString())
            val id = Regex("\\[(\\d+)]").find(made)?.groupValues?.get(1) ?: throw IOException(made.ifBlank { "No se pudo iniciar la instalación" })
            try {
                apks.forEachIndexed { i, f ->
                    val r = if (stream) pkg("install-write", "-S", f.length().toString(), id, "$i.apk", "-", body = f)
                    else pkg("install-write", "-S", f.length().toString(), id, "$i.apk", temp[i])
                    if (!r.contains("Success")) throw IOException(r)
                }
                return pkg("install-commit", id)
            } catch (e: Throwable) {
                pool.execute { runCatching { kadb.shell("pm install-abandon $id") } }
                throw e
            }
        } finally {
            if (temp.isNotEmpty()) pool.execute { runCatching { kadb.shell("rm -f " + temp.joinToString(" ") { q(it) }) } }
        }
    }

    fun close() = pool.execute { runCatching { kadb.close() } }
}

data class Item(val name: String, val path: String, val dir: Boolean, val size: Long, val time: Long)
