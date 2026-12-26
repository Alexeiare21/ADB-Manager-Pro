package com.androiddevicemanager.app.adb

import android.media.MediaScannerConnection
import com.androiddevicemanager.app.App
import com.androiddevicemanager.app.Task
import com.androiddevicemanager.app.freeName
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import kotlin.coroutines.coroutineContext

/** Un sitio con archivos: este teléfono o un equipo conectado. */
sealed interface Place {
    val id: String
    suspend fun list(path: String): List<Item>
    suspend fun mkdir(path: String)
    suspend fun move(from: String, to: String)
    suspend fun delete(paths: List<String>)
}

object Phone : Place {
    override val id = "phone"
    const val ROOT = "/storage/emulated/0"
    override suspend fun list(path: String) = withContext(Dispatchers.IO) {
        (File(path).listFiles() ?: throw IOException("Android no permite abrir esta carpeta")).map { Item(it.name, it.path, it.isDirectory, it.length(), it.lastModified()) }
    }
    override suspend fun mkdir(path: String) = withContext(Dispatchers.IO) { if (!File(path).let { it.isDirectory || it.mkdirs() }) throw IOException("No se pudo crear la carpeta") }
    override suspend fun move(from: String, to: String) = withContext(Dispatchers.IO) {
        val a = File(from); val b = File(to)
        if (b.exists()) throw IOException("Ya existe «${b.name}»")
        if (!a.renameTo(b)) throw IOException("No se pudo mover «${a.name}»")
        scan(a, b)
    }
    override suspend fun delete(paths: List<String>) = withContext(Dispatchers.IO) {
        paths.forEach { if (!File(it).deleteRecursively()) throw IOException("No se pudo eliminar «${File(it).name}»"); scan(File(it)) }
    }
    fun scan(vararg f: File) = MediaScannerConnection.scanFile(App.it, f.map { it.path }.toTypedArray(), null, null)
}

class Remote(val link: Link, override val id: String) : Place {
    private suspend fun run(cmd: String) { link.sh(cmd, 600_000).let { if (!it.ok || it.err.isNotBlank()) throw IOException(it.all.lineSequence().firstOrNull { l -> l.isNotBlank() } ?: "El equipo rechazó la operación") } }
    override suspend fun list(path: String) = link.list(path)
    override suspend fun mkdir(path: String) = run("mkdir -p ${q(path)}")
    override suspend fun move(from: String, to: String) {
        if (exists(to)) throw IOException("Ya existe «${to.substringAfterLast('/')}»")
        run("mv ${q(from)} ${q(to)}")
    }
    suspend fun exists(path: String) = link.sh("[ -e ${q(path)} ] && echo si").out.contains("si")
    suspend fun copy(from: String, to: String) = run("cp -r ${q(from)} ${q(to)}")
    override suspend fun delete(paths: List<String>) = paths.forEach { run("rm -r ${q(guard(it))}") }
    /** Última barrera: nunca borrar una raíz de almacenamiento ni del sistema. */
    private fun guard(p: String): String {
        val depth = p.trim('/').split('/').count { it.isNotBlank() }
        val roots = listOf("/sdcard", "/storage/emulated/0", "/storage/emulated", "/storage/self/primary", "/data/local/tmp")
        if (depth < 2 || p.trimEnd('/') in roots || p.contains("/../") || p.endsWith("/..")) throw IOException("Por seguridad no se puede eliminar $p")
        return p
    }
}

private class Entry(val item: Item, val rel: String)

private suspend fun walk(p: Place, items: List<Item>): List<Entry> {
    val out = ArrayList<Entry>()
    suspend fun go(i: Item, rel: String) {
        coroutineContext.ensureActive()
        out += Entry(i, rel)
        if (i.dir) p.list(i.path).forEach { go(it, "$rel/${it.name}") }
    }
    items.forEach { go(it, it.name) }
    return out
}

/** Copia o mueve entre cualquier par de sitios, verificando cada archivo. */
suspend fun Task.transfer(from: Place, items: List<Item>, to: Place, dir: String, move: Boolean): String {
    val base = dir.trimEnd('/')
    val taken = to.list(dir).map { it.name }.toHashSet()
    if (from.id == to.id) {
        for (i in items) {
            if (i.dir && ("$base/").startsWith(i.path.trimEnd('/') + "/")) throw IOException("No se puede copiar una carpeta dentro de sí misma")
            val same = i.path.substringBeforeLast('/') == base
            if (move && same) continue
            val name = freeName(i.name) { it in taken }; taken += name
            note = i.name
            if (move) to.move(i.path, "$base/$name")
            else if (to is Remote) to.copy(i.path, "$base/$name")
            else withContext(Dispatchers.IO) { val d = File("$base/$name"); if (!File(i.path).copyRecursively(d)) throw IOException("No se pudo copiar"); Phone.scan(d) }
        }
        return if (move) "Movido" else "Copiado"
    }
    note = "Preparando"
    val all = walk(from, items)
    total = all.filter { !it.item.dir }.sumOf { it.item.size }
    val names = items.associate { i -> i.name to freeName(i.name) { it in taken }.also { taken += it } }
    var n = 0; val files = all.count { !it.item.dir }
    for (e in all) {
        coroutineContext.ensureActive()
        val top = e.rel.substringBefore('/')
        val dst = "$base/${names[top]}${e.rel.removePrefix(top)}"
        if (e.item.dir) { to.mkdir(dst); continue }
        note = if (files > 1) "${++n} de $files: ${e.item.name}" else e.item.name
        when {
            from is Phone && to is Remote -> to.link.push(File(e.item.path), dst, ::add)
            from is Remote && to is Phone -> { from.link.pull(e.item.path, File(dst), ::add); Phone.scan(File(dst)) }
            from is Remote && to is Remote -> {
                val t = App.temp("paso")
                try { from.link.pull(e.item.path, t, ::add); to.link.push(t, dst) } finally { t.parentFile?.deleteRecursively() }
            }
        }
    }
    if (move) from.delete(items.map { it.path })
    // El equipo solo muestra lo nuevo en su galería y reproductores si se le avisa.
    if (to is Remote) runCatching { to.link.sh("content call --uri content://media --method scan_volume --arg external_primary", 15_000) }
    return (if (move) "Movido" else "Copiado") + if (files == 1) " y verificado" else ": $files archivos verificados"
}
