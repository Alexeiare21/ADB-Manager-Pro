package com.androiddevicemanager.app

import com.androiddevicemanager.app.adb.*
import com.androiddevicemanager.app.net.*
import com.androiddevicemanager.app.ui.risky
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class LogicTest {
    // ——— Paquetes de apps
    @Test fun eligeSoloLaArquitecturaDelEquipo() {
        val n = listOf("base.apk", "split_config.arm64_v8a.apk", "split_config.armeabi_v7a.apk", "split_config.es.apk", "split_config.xhdpi.apk")
        assertEquals(listOf("base.apk", "split_config.armeabi_v7a.apk", "split_config.es.apk", "split_config.xhdpi.apk"), Apps.choose(n, listOf("armeabi-v7a", "armeabi")))
        assertTrue("split_config.arm64_v8a.apk" in Apps.choose(n, listOf("arm64-v8a", "armeabi-v7a")))
    }
    @Test fun avisaSiNingunaArquitecturaSirve() {
        val e = assertThrows(IOException::class.java) { Apps.choose(listOf("base.apk", "split_config.x86.apk"), listOf("arm64-v8a")) }
        assertTrue(explain(e).contains("procesador"))
    }
    @Test fun entiendeApksDeBundletool() {
        val n = listOf("splits/base-master.apk", "splits/base-master_2.apk", "splits/base-arm64_v8a.apk", "standalones/standalone-x86.apk")
        assertEquals(setOf("splits/base-master.apk", "splits/base-arm64_v8a.apk"), Apps.choose(n, listOf("arm64-v8a")).toSet())
        assertEquals(listOf("universal.apk"), Apps.choose(listOf("toc.pb", "universal.apk"), emptyList()))
    }
    @Test fun abreXapkSinSalirDeLaCarpeta() {
        val dir = createTempDir(); val f = File(dir, "a.xapk")
        ZipOutputStream(f.outputStream()).use { z -> listOf("com.x.y.apk", "../../malo.apk", "Android/obb/com.x.y/main.1.com.x.y.obb").forEach { z.putNextEntry(ZipEntry(it)); z.write(ByteArray(10)); z.closeEntry() } }
        val out = File(dir, "o").apply { mkdirs() }; val b = Apps.unpack(f, out, emptyList())
        assertEquals("com.x.y", b.pkg); assertEquals(1, b.obb.size)
        assertTrue(b.apks.all { it.canonicalPath.startsWith(out.canonicalPath) })
        dir.deleteRecursively()
    }
    @Test fun leeLaListaDeApps() {
        val a = Apps.parse("ruido\napp\tcom.a\tMi app\t1.2\t12\tfalse\ttrue\t2048\t99\tcom.a/.Main\t30\r\n")
        assertEquals(Pkg("com.a", "Mi app", "1.2", 12, false, true, 2048, 99, "com.a/.Main", 30), a.single())
    }
    @Test fun leePermisos() {
        val d = "x\n      runtime permissions:\n        android.permission.CAMERA: granted=true, flags=[]\n        android.permission.RECORD_AUDIO: granted=false\n    otra cosa\n"
        assertEquals(listOf("android.permission.CAMERA" to true, "android.permission.RECORD_AUDIO" to false), Apps.parsePermissions(d))
    }
    // ——— Fecha y hora
    @Test fun juzgaSinPrometerDeMas() {
        assertEquals(TimeFix.Verdict.CONFIRMED, TimeFix.judge(true, true, 0, 9999))
        assertEquals(TimeFix.Verdict.PENDING, TimeFix.judge(true, true, 9999, 9999))
        assertEquals(TimeFix.Verdict.NO_NTP, TimeFix.judge(true, false, 0, 0))
        assertEquals(TimeFix.Verdict.RIGHT, TimeFix.judge(true, null, 2, 500))
        assertEquals(TimeFix.Verdict.APPLIED, TimeFix.judge(true, null, 500, 500))
        assertEquals(TimeFix.Verdict.DENIED, TimeFix.judge(false, null, 500, 500))
    }
    @Test fun interpretaForceRefresh() { assertEquals(true, TimeFix.forced("true\n")); assertEquals(false, TimeFix.forced("false")); assertNull(TimeFix.forced("Unknown command: force_refresh")); assertNull(TimeFix.forced("cmd: Can't find service")) }
    @Test fun leeNtp() {
        val b = ByteArray(48); b[1] = 2; ByteBuffer.wrap(b).putInt(40, (1_800_000_000L + 2208988800L).toInt()).putInt(44, 0x80000000.toInt())
        assertEquals(1_800_000_000_500L, TimeFix.ntpMillis(b))
        assertThrows(IllegalArgumentException::class.java) { TimeFix.ntpMillis(ByteArray(48)) }
    }
    // ——— Descargas y nombres
    @Test fun aceptaCodigosYEnlaces() { assertEquals("https://aftv.news/250931", Fetch.address(" 250931 ")); assertEquals("https://a.com/x.apk", Fetch.address("a.com/x.apk")); assertNull(Fetch.address("hola que tal")) }
    @Test fun sigueElEnlaceDeUnaPagina() {
        assertEquals("https://a.com/f/x.apk?k=1&b=2", Fetch.linkIn("<a href=\"/f/x.apk?k=1&amp;b=2\">", "https://a.com/p"))
        assertEquals("https://b.com/y", Fetch.linkIn("<meta http-equiv=\"refresh\" content=\"0;url=https://b.com/y\">", "https://a.com"))
        assertNull(Fetch.linkIn("<a href='javascript:x'>", "https://a.com"))
    }
    @Test fun nombresSeguros() { assertEquals("b.txt", safeName("../../a/b.txt")); assertEquals("x", safeName("..\\..\\.x")); assertEquals("archivo", safeName("/")); val t = setOf("a.txt", "a (1).txt"); assertEquals("a (2).txt", freeName("a.txt") { it in t }) }
    @Test fun leeCuerpoPorPartes() = assertEquals("hola mundo", Chunked(ByteArrayInputStream("4\r\nhola\r\n6;x=1\r\n mundo\r\n0\r\n\r\n".toByteArray())).readBytes().decodeToString())
    // ——— Terminal
    @Test fun entrecomilla() = assertEquals("'a'\\''b; rm \$x'", q("a'b; rm \$x"))
    @Test fun avisaDeOrdenesPeligrosas() {
        listOf("rm -rf /sdcard/x", "ls && rm a", "pm clear com.x", "reboot", "su -c 'x';dd if=/x", "pm uninstall com.a").forEach { assertTrue(it, risky(it)) }
        listOf("ls /sdcard", "getprop", "pm list packages", "echo format-x", "dumpsys alarm").forEach { assertFalse(it, risky(it)) }
    }
    @Test fun reconoceEquipos() {
        assertEquals(Kind.FIRE, Hub.kindOf("Amazon", "tv,nosdcard", "feature:amazon.hardware.fire_tv"))
        assertEquals(Kind.ANDROID_TV, Hub.kindOf("onn", "tv", "feature:android.software.leanback"))
        assertEquals(Kind.PHONE, Hub.kindOf("samsung", "phone", "feature:android.hardware.telephony\nfeature:android.hardware.touchscreen"))
    }

    // ——— Equipos con el mismo número de serie
    @Test fun noConfundeEquiposConElMismoNumeroDeSerie() {
        val sala = Device("ABC12345|TV Box", "Sala", "192.168.1.10", 5555); val cuarto = Device("ABC12345|Otro", "Cuarto", "192.168.1.20", 5555)
        val red = listOf(Near("adb-ABC12345", "192.168.1.20", 5555))
        assertEquals(listOf("192.168.1.10" to 5555), Hub.routes(sala, red, listOf(sala, cuarto)))
        assertEquals(listOf("192.168.1.10" to 5555, "192.168.1.20" to 5555), Hub.routes(sala, red, listOf(sala)))
    }
    @Test fun usaElPuertoQueAnunciaLaDepuracionInalambrica() {
        val tel = Device("XYZ98765|Pixel", "Tel", "192.168.1.30", 41000)
        assertEquals(listOf("192.168.1.30" to 42000, "192.168.1.30" to 41000), Hub.routes(tel, listOf(Near("adb-XYZ98765-a1", "192.168.1.30", 42000)), listOf(tel)))
        assertEquals("192.168.1.31" to 42000, Hub.routes(tel, listOf(Near("adb-XYZ98765-a1", "192.168.1.31", 42000)), listOf(tel)).last())
    }
}
