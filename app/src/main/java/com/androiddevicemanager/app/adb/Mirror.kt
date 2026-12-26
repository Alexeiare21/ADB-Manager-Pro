package com.androiddevicemanager.app.adb

import android.media.MediaCodec
import android.media.MediaFormat
import android.view.Surface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.androiddevicemanager.app.App
import com.flyfishxu.kadb.shell.AdbShellPacket
import com.flyfishxu.kadb.stream.AdbStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okio.Buffer
import java.io.File
import java.io.IOException
import java.util.concurrent.Executors
import kotlin.concurrent.thread
import kotlin.random.Random

/**
 * Pantalla y mando mediante scrcpy-server 5.2 (Apache 2.0, binario oficial sin cambios).
 * Con `video` apagado queda solo el canal de control, mucho más rápido que `input keyevent`.
 */
class Mirror private constructor(private val shell: AutoCloseable, private val video: AdbStream?, private val control: AdbStream) {
    var width by mutableStateOf(0); private set
    var height by mutableStateOf(0); private set
    var frames by mutableStateOf(0); private set
    var ended by mutableStateOf<String?>(null); private set
    @Volatile private var closed = false
    private val out = Executors.newSingleThreadExecutor()

    private fun send(b: Buffer.() -> Unit) {
        if (closed) return
        val data = Buffer().apply(b)
        out.execute { runCatching { control.sink.write(data, data.size); control.sink.flush() }.onFailure { if (!closed) ended = "Se perdió el control del equipo" } }
    }

    fun key(code: Int, long: Boolean = false) {
        keyEvent(0, code, 0)
        if (long) { keyEvent(0, code, 1); out.execute { Thread.sleep(700) } }
        keyEvent(1, code, 0)
    }

    private fun keyEvent(action: Int, code: Int, repeat: Int) = send { writeByte(0); writeByte(action); writeInt(code); writeInt(repeat); writeInt(0) }

    fun text(s: String) {
        if (s.all { it.code in 32..126 }) s.chunked(300).forEach { t -> send { writeByte(1); writeInt(t.length); writeUtf8(t) } }
        else send { val b = s.toByteArray(); writeByte(9); writeLong(0); writeByte(1); writeInt(b.size); write(b) } // tildes y ñ: por el portapapeles
    }

    fun touch(action: Int, id: Long, x: Float, y: Float) {
        val w = width; val h = height
        if (w == 0) return
        send {
            writeByte(2); writeByte(action); writeLong(id)
            writeInt((x * w).toInt().coerceIn(0, w - 1)); writeInt((y * h).toInt().coerceIn(0, h - 1)); writeShort(w); writeShort(h)
            writeShort(if (action == 1) 0 else 0xffff); writeInt(0); writeInt(0)
        }
    }

    /** Decodifica el vídeo sobre `surface` hasta que se cierre la sesión o cambie la superficie. */
    fun play(surface: Surface, alive: () -> Boolean) {
        val before = player
        player = thread(name = "adm-video", isDaemon = true) {
            // Dos lectores a la vez romperían el flujo: se espera a que el anterior suelte el suyo.
            if (before?.isAlive == true) { refresh(); before.join() }
            if (meta) refresh()
            decode(surface, alive)
        }
    }

    private var player: Thread? = null

    private fun decode(surface: Surface, alive: () -> Boolean) {
        val src = video!!.source
        var codec: MediaCodec? = null
        try {
            var config: ByteArray? = lastConfig
            if (config != null) codec = decoder(surface, config)
            else if (!meta) { if (src.readInt() != 0x68323634) throw IOException("El equipo no ofrece vídeo H.264"); meta = true }
            val info = MediaCodec.BufferInfo()
            while (!closed && alive()) {
                val head = src.readLong(); val tail = src.readInt()
                if (head < 0) { width = (head and 0xffffffffL).toInt(); height = tail; continue }
                val data = src.readByteArray(tail.toLong())
                if (head and (1L shl 62) != 0L) {
                    lastConfig = data; config = data
                    codec?.let { runCatching { it.stop() }; it.release() }
                    codec = decoder(surface, data)
                    continue
                }
                val c = codec ?: continue
                var i = c.dequeueInputBuffer(200_000)
                while (i < 0 && !closed && alive()) { drain(c, info); i = c.dequeueInputBuffer(50_000) }
                if (i < 0) break
                c.getInputBuffer(i)!!.put(data)
                c.queueInputBuffer(i, 0, data.size, head and ((1L shl 61) - 1), 0)
                drain(c, info)
            }
        } catch (e: Throwable) {
            if (!closed && alive()) ended = if (e is IOException) "Se cortó la imagen del equipo" else "Este teléfono no pudo mostrar el vídeo (${e.message})"
        } finally { codec?.let { runCatching { it.stop() }; it.release() } }
    }

    private var lastConfig: ByteArray? = null
    private var meta = false

    private fun decoder(s: Surface, config: ByteArray): MediaCodec {
        val f = MediaFormat.createVideoFormat("video/avc", width.coerceAtLeast(16), height.coerceAtLeast(16))
        f.setByteBuffer("csd-0", java.nio.ByteBuffer.wrap(config))
        if (android.os.Build.VERSION.SDK_INT >= 30) f.setInteger(MediaFormat.KEY_LOW_LATENCY, 1)
        return MediaCodec.createDecoderByType("video/avc").apply { configure(f, s, null, 0); start() }
    }

    private fun drain(c: MediaCodec, info: MediaCodec.BufferInfo) {
        while (true) {
            val o = c.dequeueOutputBuffer(info, 0)
            if (o >= 0) { c.releaseOutputBuffer(o, true); frames++ } else if (o != MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) return
        }
    }

    /** Pide un fotograma completo nuevo, necesario al girar o volver a la pantalla. */
    fun refresh() = send { writeByte(17) }

    fun close() {
        if (closed) return
        closed = true
        out.shutdownNow()
        thread(isDaemon = true) { listOf(video, control, shell).forEach { runCatching { it?.close() } } }
    }

    companion object {
        private const val VERSION = "5.2"
        private const val PATH = "/data/local/tmp/adm-scrcpy.jar"

        suspend fun start(l: Link, video: Boolean, size: Int = 1280, rate: Int = 4_000_000): Mirror {
            val jar = File(App.it.cacheDir, "scrcpy-server")
            withContext(Dispatchers.IO) { App.it.assets.open("scrcpy-server").use { i -> jar.outputStream().use { i.copyTo(it) } } }
            l.push(jar, PATH)
            val scid = Random.nextInt(1, Int.MAX_VALUE)
            val name = "scrcpy_%08x".format(scid)
            val cmd = "CLASSPATH=$PATH app_process / com.genymobile.scrcpy.Server $VERSION scid=%08x log_level=info tunnel_forward=true audio=false ".format(scid) +
                "video=$video max_size=$size video_bit_rate=$rate max_fps=30 send_device_meta=false clipboard_autosync=false cleanup=true power_on=$video stay_awake=$video"
            return withContext(Dispatchers.IO) {
                val shell: AutoCloseable; val said = StringBuffer()
                if (l.kadb.supportsFeature("shell_v2")) {
                    val s = l.kadb.openShell(cmd); shell = s
                    thread(isDaemon = true) { runCatching { while (true) { val p = s.read(); if (p is AdbShellPacket.Exit) break; said.append(p.payload.decodeToString()) } } }
                } else {
                    val s = l.kadb.open("shell:$cmd"); shell = s
                    thread(isDaemon = true) { runCatching { while (true) said.append(s.source.readUtf8Line() ?: break).append('\n') } }
                }
                fun dial(): AdbStream? = runCatching { l.kadb.open("localabstract:$name") }.getOrNull()
                try {
                    var first: AdbStream? = null
                    for (i in 0 until 120) {
                        val s = dial()
                        // El servidor envía un byte al aceptar la primera conexión.
                        if (s != null) { if (runCatching { s.source.readByte() }.isSuccess) { first = s; break } else runCatching { s.close() } }
                        if (said.contains("ERROR") || said.contains("Exception")) break
                        Thread.sleep(150)
                    }
                    if (first == null) throw IOException("El equipo no pudo iniciar el control remoto. ${said.lines().firstOrNull { it.contains("ERROR") || it.contains("Exception") }.orEmpty()}".trim())
                    val control = if (video) dial() ?: throw IOException("El equipo no aceptó el control") else first
                    Mirror(shell, if (video) first else null, control)
                } catch (e: Throwable) { runCatching { shell.close() }; throw e }
            }
        }
    }
}
