package com.androiddevicemanager.app.adb

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import com.androiddevicemanager.app.App
import com.androiddevicemanager.app.Store
import com.androiddevicemanager.app.Task
import com.androiddevicemanager.app.freeName
import com.androiddevicemanager.app.safeName
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

data class Pkg(
    val pkg: String, val label: String, val version: String = "", val code: Long = 0, val system: Boolean = false,
    val enabled: Boolean = true, val size: Long = 0, val updated: Long = 0, val launch: String = "", val target: Int = 0,
)

private const val JAR = "/data/local/tmp/adm-apps.jar"

object Apps {
    private suspend fun helper(l: Link, args: String): Out {
        val jar = File(App.it.cacheDir, "apps.jar")
        withContext(Dispatchers.IO) { App.it.assets.open("apps.jar").use { i -> jar.outputStream().use { i.copyTo(it) } } }
        if (!l.sh("ls $JAR").ok || !l.sh("md5sum $JAR").out.startsWith(md5(jar))) l.push(jar, JAR)
        return l.sh("CLASSPATH=$JAR app_process / Apps $args", 90_000)
    }

    private fun md5(f: File) = java.security.MessageDigest.getInstance("MD5").digest(f.readBytes()).joinToString("") { "%02x".format(it) }

    fun parse(out: String): List<Pkg> = out.lineSequence().map { it.trimEnd('\r').split('\t') }.filter { it.size >= 11 && it[0] == "app" }.map {
        Pkg(it[1], it[2].ifBlank { it[1] }, it[3].takeIf { v -> v != "null" }.orEmpty(), it[4].toLongOrNull() ?: 0, it[5] == "true", it[6] == "true",
            it[7].toLongOrNull() ?: 0, it[8].toLongOrNull() ?: 0, it[9], it[10].toIntOrNull() ?: 0)
    }.toList()

    /** Lista completa; si el equipo no deja usar el lector, al menos los nombres de paquete. */
    suspend fun list(l: Link): Pair<List<Pkg>, Boolean> {
        val full = runCatching { parse(helper(l, "lista").out) }.getOrDefault(emptyList())
        if (full.isNotEmpty()) return full to true
        fun names(o: Out) = o.out.lineSequence().filter { it.startsWith("package:") }.map { it.removePrefix("package:").trim() }.toSet()
        val sys = names(l.sh("pm list packages -s")); val off = names(l.sh("pm list packages -d"))
        val all = names(l.sh("pm list packages"))
        if (all.isEmpty()) throw IOException("El equipo no permite consultar sus aplicaciones")
        return all.map { Pkg(it, it, system = it in sys, enabled = it !in off) } to false
    }

    private fun iconFile(p: Pkg) = File(App.it.cacheDir, "icons/${p.pkg}-${p.code}.png")
    fun cachedIcon(p: Pkg): Bitmap? = iconFile(p).takeIf { it.length() > 0 }?.let { BitmapFactory.decodeFile(it.path) }

    suspend fun icons(l: Link, apps: List<Pkg>, on: (String, Bitmap) -> Unit) {
        val by = apps.associateBy { it.pkg }
        for (part in apps.chunked(24)) {
            val o = helper(l, "iconos " + part.joinToString(" ") { q(it.pkg) }).out
            withContext(Dispatchers.IO) {
                o.lineSequence().map { it.trim().split('\t') }.filter { it.size == 2 && it[1].isNotBlank() }.mapNotNull { (k, v) ->
                    val b = runCatching { Base64.decode(v, Base64.DEFAULT) }.getOrNull() ?: return@mapNotNull null
                    by[k]?.let { iconFile(it).apply { parentFile!!.mkdirs() }.writeBytes(b) }
                    BitmapFactory.decodeByteArray(b, 0, b.size)?.let { k to it }
                }.toList()
            }.forEach { (k, b) -> on(k, b) }
        }
    }

    private suspend fun must(l: Link, cmd: String, fail: String) {
        val r = l.sh(cmd, 120_000)
        if (!r.ok || r.all.contains("Failure") || r.all.contains("Error:") || r.all.contains("Exception")) {
            val why = r.all.lineSequence().firstOrNull { it.contains("Failure") || it.contains("Exception") || it.contains("Error") } ?: r.all
            throw IOException("$fail. ${if (why.contains("SecurityException") || why.contains("protected", true)) "El sistema de este equipo la protege." else why.trim().take(180)}")
        }
    }

    suspend fun open(l: Link, p: Pkg) =
        if (p.launch.isNotBlank()) must(l, "am start -n ${q(p.launch)}", "No se pudo abrir")
        else must(l, "monkey -p ${q(p.pkg)} -c android.intent.category.LAUNCHER 1", "Esta app no tiene pantalla propia")

    suspend fun stop(l: Link, p: Pkg) = must(l, "am force-stop ${q(p.pkg)}", "No se pudo detener")
    suspend fun clear(l: Link, p: Pkg) = must(l, "pm clear ${q(p.pkg)}", "No se pudieron borrar sus datos")
    suspend fun enable(l: Link, p: Pkg, on: Boolean) =
        must(l, if (on) "pm enable ${q(p.pkg)}" else "pm disable-user --user 0 ${q(p.pkg)}", if (on) "No se pudo activar" else "No se pudo desactivar")
    /** Las del sistema solo se quitan para el usuario: la copia de fábrica queda y se puede recuperar. */
    suspend fun uninstall(l: Link, p: Pkg) = must(l, if (p.system) "pm uninstall --user 0 ${q(p.pkg)}" else "pm uninstall ${q(p.pkg)}", "No se pudo desinstalar")
    suspend fun restore(l: Link, pkg: String) = must(l, "cmd package install-existing ${q(pkg)}", "No se pudo recuperar")
    suspend fun settings(l: Link, p: Pkg) = must(l, "am start -a android.settings.APPLICATION_DETAILS_SETTINGS -d ${q("package:" + p.pkg)}", "No se pudo abrir su ficha")

    /** Paquetes de sistema quitados para el usuario pero presentes en la imagen. */
    suspend fun removed(l: Link): List<String> {
        fun names(s: String) = s.lineSequence().filter { it.startsWith("package:") }.map { it.removePrefix("package:").trim() }.toSet()
        return (names(l.sh("pm list packages -u -s").out) - names(l.sh("pm list packages -s").out)).sorted()
    }

    suspend fun permissions(l: Link, p: Pkg): List<Pair<String, Boolean>> =
        parsePermissions(l.sh("dumpsys package ${q(p.pkg)}", 30_000).out)

    fun parsePermissions(dump: String): List<Pair<String, Boolean>> {
        val at = dump.indexOf("runtime permissions:")
        if (at < 0) return emptyList()
        return dump.substring(at).lineSequence().drop(1).takeWhile { it.contains("granted=") }
            .map { it.trim().substringBefore(':') to it.contains("granted=true") }.toList().sortedBy { it.first }
    }

    suspend fun grant(l: Link, p: Pkg, perm: String, on: Boolean) = must(l, "pm ${if (on) "grant" else "revoke"} ${q(p.pkg)} ${q(perm)}", "No se pudo cambiar el permiso")

    /** Trae la app tal como está instalada: un APK, o un APKS si viene dividida. */
    suspend fun Task.extract(l: Link, p: Pkg, dir: File): File {
        val paths = l.sh("pm path ${q(p.pkg)}").out.lineSequence().filter { it.startsWith("package:") }.map { it.removePrefix("package:").trim() }.toList()
        if (paths.isEmpty()) throw IOException("No se encontró el archivo de la app")
        total = p.size
        dir.mkdirs()
        val name = safeName("${p.label} ${p.version}".trim())
        fun free(ext: String) = File(dir, freeName("$name.$ext") { File(dir, it).exists() })
        if (paths.size == 1) return free("apk").also { l.pull(paths[0], it, ::add); Phone.scan(it) }
        val tmp = App.temp("x").parentFile!!
        try {
            paths.forEach { l.pull(it, File(tmp, it.substringAfterLast('/')), ::add) }
            val out = free("apks")
            withContext(Dispatchers.IO) {
                ZipOutputStream(out.outputStream().buffered()).use { z ->
                    z.setLevel(0)
                    tmp.listFiles()!!.filter { it.name.endsWith(".apk") }.forEach { f -> z.putNextEntry(ZipEntry(f.name)); f.inputStream().use { it.copyTo(z) }; z.closeEntry() }
                }
            }
            Phone.scan(out)
            return out
        } finally { tmp.deleteRecursively() }
    }

    suspend fun Task.install(l: Link, d: Device, file: File, grant: Boolean): String {
        val tmp = App.temp("x").parentFile!!
        try {
            note = "Preparando"
            return put(l, d, withContext(Dispatchers.IO) { unpack(file, tmp, d.abis.split(',').filter { it.isNotBlank() }) }, grant)
        } finally { tmp.deleteRecursively() }
    }

    suspend fun Task.put(l: Link, d: Device, b: Bundle, grant: Boolean): String {
        total = b.apks.sumOf { it.length() } + b.obb.sumOf { it.length() }
        note = "Instalando"
        val opts = listOf("-r", "-t") + if (grant && d.sdk >= 23) listOf("-g") else emptyList()
        var r = l.install(b.apks, opts, ::add)
        if ("DEPRECATED_SDK" in r) r = l.install(b.apks, opts + "--bypass-low-target-sdk-block", ::add)
        if ("Success" !in r) throw IOException(r.ifBlank { "INSTALL_FAILED_ABORTED" })
        if (b.obb.isNotEmpty()) {
            val pkg = b.pkg ?: throw IOException("La app se instaló, pero no se pudo saber dónde copiar sus datos adicionales")
            note = "Copiando datos adicionales"
            l.sh("mkdir -p ${q("/sdcard/Android/obb/$pkg")}")
            b.obb.forEach { l.push(it, "/sdcard/Android/obb/$pkg/${it.name}", ::add) }
        }
        val pkg = b.pkg ?: b.apks.firstNotNullOfOrNull { App.it.packageManager.getPackageArchiveInfo(it.path, 0)?.packageName }
        if (pkg != null) after = "Abrir" to { App.scope.launch { runCatching { open(l, list(l).first.firstOrNull { it.pkg == pkg } ?: Pkg(pkg, pkg)) } } }
        return "Instalada"
    }

    class Bundle(val apks: List<File>, val obb: List<File>, val pkg: String?)

    /** Abre APK, APKS, XAPK y APKM. Solo extrae los APK que ese equipo necesita, siempre dentro de `dir`. */
    fun unpack(f: File, dir: File, abis: List<String>): Bundle {
        val zip = runCatching { ZipFile(f) }.getOrNull() ?: throw IOException("El archivo está dañado, cifrado o no es una app de Android")
        zip.use { z ->
            val names = z.entries().asSequence().filter { !it.isDirectory }.map { it.name }.toList()
            if ("AndroidManifest.xml" in names) return Bundle(listOf(f), emptyList(), null)
            val chosen = choose(names, abis)
            if (chosen.isEmpty()) throw IOException("No hay ninguna app dentro de este archivo")
            val obb = names.filter { it.endsWith(".obb", true) }
            val need = (chosen + obb).sumOf { z.getEntry(it).size.coerceAtLeast(0) }
            if (need > dir.usableSpace - 50_000_000) throw IOException("No queda espacio en este teléfono para abrir el paquete")
            fun out(n: String) = File(dir, safeName(n)).also { o -> z.getInputStream(z.getEntry(n)).use { i -> o.outputStream().use { i.copyTo(it) } } }
            val pkg = obb.firstOrNull()?.let { Regex("Android/obb/([^/]+)/").find(it)?.groupValues?.get(1) ?: Regex("(?:main|patch)\\.\\d+\\.(.+)\\.obb").find(it)?.groupValues?.get(1) }
            return Bundle(chosen.map(::out), obb.map(::out), pkg?.takeIf { Regex("[A-Za-z0-9_.]+").matches(it) })
        }
    }

    private val ABI = listOf("arm64_v8a", "armeabi_v7a", "armeabi", "x86_64", "x86", "mips64", "mips")

    fun choose(names: List<String>, abis: List<String>): List<String> {
        val apks = names.filter { it.endsWith(".apk", true) }
        apks.firstOrNull { it.substringAfterLast('/') == "universal.apk" }?.let { return listOf(it) }
        // Los APKS de bundletool traen variantes numeradas (base-master_2.apk): sirve la primera.
        val main = apks.filter { !it.startsWith("standalones/") && !it.startsWith("instant/") }.ifEmpty { return apks.take(1) }
            .filter { n -> !(n.startsWith("splits/") && Regex("_\\d+\\.apk$").containsMatchIn(n)) }
        fun abiOf(n: String): String? {
            val b = n.substringAfterLast('/').removeSuffix(".apk").replace('-', '_')
            return ABI.firstOrNull { b.endsWith("config.$it") || b.endsWith("_$it") || b.endsWith(".$it") || b == it }
        }
        val want = abis.map { it.replace('-', '_') }
        val best = want.firstOrNull { w -> main.any { abiOf(it) == w } }
        val native = main.filter { abiOf(it) != null }
        if (native.isNotEmpty() && best == null && want.isNotEmpty()) throw IOException("INSTALL_FAILED_NO_MATCHING_ABIS")
        return main.filter { n -> abiOf(n)?.let { it == best || best == null } ?: true }.sortedBy { if (it.contains("base")) 0 else 1 }
    }
}
