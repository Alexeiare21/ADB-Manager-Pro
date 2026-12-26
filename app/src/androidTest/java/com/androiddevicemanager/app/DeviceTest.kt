package com.androiddevicemanager.app

import android.graphics.SurfaceTexture
import android.util.Log
import android.view.Surface
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.androiddevicemanager.app.adb.*
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import kotlin.math.abs

/**
 * Recorre las funciones contra un equipo real por ADB. No borra nada que no haya creado la propia prueba.
 * adb shell am instrument -w -e equipo IP:PUERTO com.androiddevicemanager.app.test/androidx.test.runner.AndroidJUnitRunner
 */
@RunWith(AndroidJUnit4::class)
class DeviceTest {
    private companion object { var shared: Device? = null }
    private lateinit var d: Device
    private val l get() = Hub.links[d.id]!!
    private fun go(b: suspend CoroutineScope.() -> Unit) = runBlocking { withTimeout(400_000) { b() } }
    private fun say(t: String) { Log.i("PRUEBA", t) }

    /** Emparejamiento por código contra el `adbd` de verdad: -e pareo IP:PUERTO -e codigo 123456 */
    @Test fun emparejar() = go {
        val a = InstrumentationRegistry.getArguments(); val t = a.getString("pareo"); org.junit.Assume.assumeNotNull(t)
        val bad = runCatching { Hub.pair(t!!.substringBefore(':'), t.substringAfter(':').toInt(), a.getString("codigo")!!) }
        say("Emparejar: ${bad.exceptionOrNull() ?: "aceptado"}"); assertTrue(bad.isSuccess)
    }

    @Before fun connect() = go {
        if (InstrumentationRegistry.getArguments().containsKey("pareo")) return@go
        val t = InstrumentationRegistry.getArguments().getString("equipo") ?: "127.0.0.1:5555"
        shared?.let { d = it; return@go }
        d = withContext(Dispatchers.Main) { Hub.connect(t.substringBefore(':'), t.substringAfter(':').toInt()) }; shared = d
        say("Conectado: ${d.name}, ${d.kind}, Android ${d.android}, ${d.abis}")
    }

    @Test fun ordenes() = go {
        assertEquals("hola", l.sh("echo hola").out.trim())
        val r = l.sh("echo mal >&2; exit 7"); assertEquals(7, r.code); assertEquals("mal", r.err.trim())
        val j = launch(Dispatchers.Default) { l.sh("sleep 100") }; delay(500); j.cancelAndJoin(); assertEquals("ok", l.sh("echo ok").out.trim())
        val png = l.raw("screencap -p"); assertEquals('P'.code.toByte(), png[1]); say("Captura: ${png.size} bytes")
    }

    @Test fun archivos() = go {
        val a = App.temp("ñandú con espacio.bin").apply { writeBytes(ByteArray(3_000_001) { (it * 31 % 251).toByte() }) }
        val dir = "/sdcard/Download/adm prueba ${System.nanoTime()}"; val far = Remote(l, d.id)
        try {
            far.mkdir("$dir/sub"); var n = 0L
            l.push(a, "$dir/sub/${a.name}") { n += it }; assertEquals(a.length(), n)
            val i = l.list("$dir/sub").single(); assertEquals(a.name, i.name); assertEquals(a.length(), i.size); assertFalse(i.dir)
            assertTrue(l.list(dir).single().dir)
            val b = File(a.parentFile, "vuelta.bin"); l.pull(i.path, b); assertArrayEquals(a.readBytes(), b.readBytes())
            far.move(i.path, "$dir/otro.bin"); assertTrue(far.exists("$dir/otro.bin")); assertThrows(Exception::class.java) { runBlocking { far.move("$dir/sub", "$dir/otro.bin") } }
            far.copy("$dir/otro.bin", "$dir/sub/copia.bin"); assertEquals(1, l.list("$dir/sub").size)
            assertThrows(Exception::class.java) { runBlocking { far.delete(listOf("/sdcard")) } }
            assertThrows(Exception::class.java) { runBlocking { far.list("/data/data") } }
        } finally { far.delete(listOf(dir)) }
        assertFalse(far.exists(dir)); say("Archivos: ida y vuelta idéntica")
    }

    @Test fun aplicaciones() = go {
        val (all, full) = Apps.list(l); assertTrue(all.size > 10); assertTrue("sin nombres", full)
        val some = all.take(5); var icons = 0; Apps.icons(l, some) { _, _ -> icons++ }; assertTrue(icons > 0); say("Apps: ${all.size}, iconos $icons de 5")
        val apk = File(App.it.cacheDir, "prueba.apk"); InstrumentationRegistry.getInstrumentation().context.packageCodePath.let { File(it).copyTo(apk, true) }
        val mine = InstrumentationRegistry.getInstrumentation().context.packageName
        assumeOther()
        val t = Tasks.run("x", "y", "z") { with(Apps) { install(l, d, apk, true) } }
        while (t.active) delay(300)
        assertEquals(t.note, St.DONE, t.state)
        val p = Apps.list(l).first.first { it.pkg == mine }; assertFalse(p.system)
        Apps.enable(l, p, false); assertFalse(Apps.list(l).first.first { it.pkg == mine }.enabled); Apps.enable(l, p, true)
        Apps.stop(l, p); Apps.clear(l, p); Apps.uninstall(l, p); assertTrue(Apps.list(l).first.none { it.pkg == mine }); say("Apps: instalar, desactivar, activar, borrar datos y desinstalar")
    }

    private fun assumeOther() = org.junit.Assume.assumeTrue("El equipo es este mismo teléfono", !d.host.startsWith("127.") && d.host != Hub.localIp())

    @Test fun hora() = go {
        assumeOther()
        val was = l.prop("persist.sys.timezone")
        l.sh("cmd alarm set-timezone Asia/Tokyo"); l.sh("cmd alarm set-time 1577800000000")
        val a = TimeFix.read(l, null); assertTrue(abs(a.offset) > 86400 * 365); say("Hora rota: ${TimeFix.human(a.offset)}, ${a.zone}")
        val r = TimeFix.repair(l, "America/New_York", TimeFix.SERVERS[0]) { say("  ${it.ok} ${it.text}") }; say("Reparar: ${r.verdict.title}. ${r.detail}")
        assertEquals("America/New_York", r.now.zone); assertTrue(r.now.autoTime); assertEquals(TimeFix.SERVERS[0], r.now.server)
        assertTrue("dijo que estaba bien sin estarlo", abs(r.now.offset) <= 30 || r.verdict.good != true)
        val b = TimeFix.setNow(l); assertTrue(abs(b.offset) <= 5); assertTrue(b.autoTime); say("Poner la hora: ${b.offset} s de diferencia")
        TimeFix.setZone(l, was)
    }

    @Test fun mando() = go {
        val m = Mirror.start(l, false); l.sh("input keyevent 3"); val v = suspend { l.sh("dumpsys window | grep -E 'mCurrentFocus|mFocusedApp'").out }
        val x = v(); l.sh("am start -W -a android.settings.SETTINGS"); delay(3000); val y = v(); assertNotEquals(x, y)
        m.key(3); var z = y; for (i in 0..20) { delay(500); z = v(); if (z != y) break }
        assertNotEquals("la tecla Inicio no llegó", y, z); assertNull(m.ended); m.close(); say("Mando rápido: responde")
    }

    @Test fun pantalla() = go {
        val m = Mirror.start(l, true, 720, 2_000_000); val tex = SurfaceTexture(false).apply { setDefaultBufferSize(720, 720) }; val s = Surface(tex); var live = true
        m.play(s) { live }
        val t0 = System.currentTimeMillis(); while (m.frames < 3 && m.ended == null && System.currentTimeMillis() - t0 < 60_000) { delay(300); m.key(20) }
        say("Vídeo: ${m.width}x${m.height}, ${m.frames} fotogramas, ${m.ended}"); assertNull(m.ended, m.ended); assertTrue(m.width > 0 && m.frames >= 1)
        live = false; m.close(); s.release()
    }
}
