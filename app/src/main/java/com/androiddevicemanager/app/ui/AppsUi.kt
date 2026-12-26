package com.androiddevicemanager.app.ui

import android.content.pm.ApplicationInfo
import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import com.androiddevicemanager.app.*
import com.androiddevicemanager.app.adb.*
import com.androiddevicemanager.app.net.Fetch
import com.androiddevicemanager.app.net.size
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import android.os.Environment
import java.io.File
import java.text.DateFormat
import java.util.Date

@Composable fun AppIcon(b: Bitmap?, dim: Boolean = false) = if (b != null) Image(remember(b) { b.asImageBitmap() }, null, Modifier.size(44.dp).clip(RoundedCornerShape(11.dp)).alpha(if (dim) .45f else 1f)) else Badge1(Icons.Rounded.Android, size = 44.dp)

@OptIn(ExperimentalMaterial3Api::class)
@Composable fun AppsScreen(d: Device, l: Link) = Page("Aplicaciones", d.name) {
    var all by remember { mutableStateOf<List<Pkg>?>(null) }; var full by remember { mutableStateOf(true) }
    var gone by remember { mutableStateOf<List<String>>(emptyList()) }; var error by remember { mutableStateOf<String?>(null) }
    var tab by rememberSaveable { mutableStateOf("user") }; var find by rememberSaveable { mutableStateOf("") }
    var open by remember { mutableStateOf<Pkg?>(null) }; var turn by remember { mutableIntStateOf(0) }
    val icons = remember { mutableStateMapOf<String, Bitmap>() }
    LaunchedEffect(turn) {
        error = null
        try { val (a, f) = Apps.list(l); all = a.sortedBy { it.label.lowercase() }; full = f; open = open?.let { o -> a.firstOrNull { it.pkg == o.pkg } }; gone = runCatching { Apps.removed(l) }.getOrDefault(emptyList()) } catch (e: java.util.concurrent.CancellationException) { throw e } catch (e: Throwable) { error = explain(e) }
    }
    val shown = all.orEmpty().filter { p -> when (tab) { "user" -> !p.system; "sys" -> p.system; else -> !p.enabled } && (find.isBlank() || p.label.contains(find, true) || p.pkg.contains(find, true)) }
    LaunchedEffect(all, tab) {
        if (!full) return@LaunchedEffect
        val want = shown.filter { it.pkg !in icons }
        withContext(Dispatchers.IO) { want.mapNotNull { p -> Apps.cachedIcon(p)?.let { p.pkg to it } } }.forEach { icons[it.first] = it.second }
        runCatching { Apps.icons(l, want.filter { it.pkg !in icons }) { k, b -> icons[k] = b } }
    }
    val c = all
    when {
        error != null -> Empty(Icons.Rounded.ErrorOutline, "No se pudieron leer las aplicaciones", error!!) { Big("Reintentar") { turn++ } }
        c == null -> Loading("Leyendo las aplicaciones de ${d.name}")
        else -> {
            Find(find, { find = it }, "Buscar aplicación")
            Box(Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) { Pick(listOf("user" to "Instaladas (${c.count { !it.system }})", "sys" to "Del sistema", "off" to "Desactivadas (${c.count { !it.enabled }})", "gone" to "Quitadas (${gone.size})"), tab) { tab = it } }
            if (!full) Box(Modifier.padding(horizontal = 20.dp)) { Note("Este equipo solo deja ver los nombres técnicos.") }
            LazyColumn(contentPadding = pagePad, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (tab == "gone") {
                    val g = gone.filter { it.contains(find, true) }
                    if (g.isEmpty()) item { Empty(Icons.Rounded.Restore, "Nada que recuperar", "Aquí aparecen las apps del sistema que quites.") }
                    items(g) { k -> Box1(pad = 0.dp) { Line(Icons.Rounded.Restore, k, "Quitada para el usuario", end = { TextButton({ Ui.act("Recuperada") { Apps.restore(l, k); turn++ } }) { Text("Recuperar") } }) } }
                } else {
                    if (shown.isEmpty()) item { Empty(Icons.Rounded.Apps, "Sin resultados", "No hay aplicaciones en esta lista.") }
                    items(shown, { it.pkg }) { p ->
                        Box1(onClick = { open = p }, pad = 12.dp) { Row(verticalAlignment = Alignment.CenterVertically) {
                            AppIcon(icons[p.pkg], !p.enabled)
                            Column(Modifier.weight(1f).padding(start = 14.dp)) {
                                Text(p.label, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(listOfNotNull(if (!p.enabled) "Desactivada" else null, p.version.ifBlank { null }, if (p.size > 0) size(p.size) else null, if (!full) p.pkg else null).joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        } }
                    }
                }
            }
        }
    }
    open?.let { p -> ModalBottomSheet({ open = null }, containerColor = MaterialTheme.colorScheme.background) { AppSheet(d, l, p, icons[p.pkg]) { stay -> if (!stay) open = null; turn++ } } }
}

@Composable private fun AppSheet(d: Device, l: Link, p: Pkg, icon: Bitmap?, changed: (Boolean) -> Unit) = Column(Modifier.verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, bottom = 32.dp), gap) {
    var perms by remember { mutableStateOf<List<Pair<String, Boolean>>?>(null) }
    Row(verticalAlignment = Alignment.CenterVertically) { AppIcon(icon, !p.enabled); Column(Modifier.padding(start = 14.dp)) { Text(p.label, style = MaterialTheme.typography.titleLarge); Text(p.pkg, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) } }
    Note(listOfNotNull("Versión ${p.version}".takeIf { p.version.isNotBlank() }, if (p.size > 0) size(p.size) else null, if (p.updated > 0) "actualizada el ${DateFormat.getDateInstance().format(Date(p.updated))}" else null, if (p.system) "app del sistema" else null).joinToString(" · "))
    Big("Abrir en ${d.name}", Icons.AutoMirrored.Rounded.OpenInNew) { Ui.act("Abierta en ${d.name}") { Apps.open(l, p) } }
    Group {
        Line(Icons.Rounded.StopCircle, "Detener", "Cierra la app por completo") { Ui.act("${p.label} detenida") { Apps.stop(l, p) } }
        Line(Icons.Rounded.Download, "Guardar APK en este teléfono", "Queda en Descargas, Android Device Manager, Apps") {
            Tasks.run("Guardar ${p.label}", "De ${d.name}", d.id) { val f = with(Apps) { extract(l, p, Store.folder("Apps")) }; after = "Abrir" to { openFile(f) }; "Guardada: ${f.name}" }; Ui.say("Guardando ${p.label}")
        }
        Hub.saved.filter { it.id != d.id && Hub.links[it.id] != null }.forEach { o ->
            Line(Icons.Rounded.Sync, "Instalar también en ${o.name}", "Copia la app de un equipo al otro") {
                Tasks.run("Pasar ${p.label}", "De ${d.name} a ${o.name}", o.id) {
                    val t = App.temp("app").parentFile!!
                    try { val f = with(Apps) { note = "Leyendo la app"; extract(l, p, t) }; with(Apps) { install(Hub.links[o.id] ?: throw java.io.IOException("${o.name} está desconectado"), o, f, false) } } finally { t.deleteRecursively() }
                }
            }
        }
        Line(Icons.Rounded.Tune, "Abrir su ficha de ajustes", "En la pantalla de ${d.name}") { Ui.act("Abierta en ${d.name}") { Apps.settings(l, p) } }
        Line(Icons.Rounded.Security, if (perms == null) "Permisos" else "Ocultar permisos", "Ver, dar o quitar") { if (perms != null) perms = null else Ui.act { perms = Apps.permissions(l, p) } }
        perms?.let { list ->
            if (list.isEmpty()) Text("Esta app no pide permisos que se puedan cambiar.", Modifier.padding(20.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
            list.forEach { (k, on) -> Row(Modifier.fillMaxWidth().clickable { Ui.act { Apps.grant(l, p, k, !on); perms = Apps.permissions(l, p) } }.padding(horizontal = 20.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) { Text(k.substringAfterLast('.').replace('_', ' ').lowercase().replaceFirstChar { it.uppercase() }, Modifier.weight(1f)); Switch(on, null) } }
        }
    }
    Group {
        if (p.enabled) Line(Icons.Rounded.Block, "Desactivar", "Deja de funcionar y se oculta, sin borrarla") { Ui.ask("¿Desactivar ${p.label}?", "Se desactiva en ${d.name}. Puedes volver a activarla aquí.", "Desactivar", true) { Ui.act("Desactivada") { Apps.enable(l, p, false); changed(true) } } }
        else Line(Icons.Rounded.CheckCircle, "Activar", "Vuelve a estar disponible") { Ui.act("Activada") { Apps.enable(l, p, true); changed(true) } }
        Line(Icons.Rounded.CleaningServices, "Borrar datos", "Queda como recién instalada", danger = true) { Ui.ask("¿Borrar los datos de ${p.label}?", "En ${d.name} se perderán sus cuentas, ajustes y archivos internos. No se puede deshacer.", "Borrar datos", true) { Ui.act("Datos borrados") { Apps.clear(l, p) } } }
        Line(Icons.Rounded.Delete, "Desinstalar", if (p.system) "Se quita para el usuario; se puede recuperar" else "Se elimina con sus datos", danger = true) {
            Ui.ask("¿Desinstalar ${p.label}?", if (p.system) "Es una app del sistema de ${d.name}. Quitar algunas puede dejar el equipo sin funciones importantes. Podrás recuperarla en la pestaña «Quitadas»." else "Se eliminará de ${d.name} con todos sus datos.", "Desinstalar", true) { Ui.act("Desinstalada") { Apps.uninstall(l, p); changed(false) } }
        }
    }
}

/** Equipos conectados donde se instala: el actual y los que se añadan. */
@Composable private fun Targets(d: Device, on: MutableState<Set<String>>) {
    val all = Hub.saved.filter { Hub.links[it.id] != null }
    if (all.size > 1) { Heading("Instalar en"); FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { all.forEach { o -> FilterChip(o.id in on.value, { on.value = if (o.id in on.value && on.value.size > 1) on.value - o.id else on.value + o.id }, { Text(o.name) }) } } }
}

private class Own(val label: String, val info: ApplicationInfo)

@Composable fun InstallScreen(d: Device, l: Link) = Page("Instalar apps", d.name) {
    val busy = remember { mutableStateOf(false) }; val to = remember { mutableStateOf(setOf(d.id)) }
    var grant by rememberSaveable { mutableStateOf(false) }; var own by remember { mutableStateOf<List<Own>?>(null) }; var find by rememberSaveable { mutableStateOf("") }; var show by rememberSaveable { mutableStateOf(false) }
    fun targets() = Hub.saved.filter { it.id in to.value }
    val pick = rememberPicker(busy) { fs ->
        val bad = fs.filterNot { it.isApp() }
        if (bad.isNotEmpty()) Ui.say("No es una app: ${bad.joinToString { it.name }}. Elige archivos APK, APKS, XAPK o APKM.")
        fs.filter { it.isApp() }.forEach { f -> targets().forEach { installOn(it, f, grant) } }
    }
    var near by remember { mutableStateOf<List<File>>(emptyList()) }; val done = Tasks.all.count { !it.active }
    LaunchedEffect(done) { if (canFiles()) near = withContext(Dispatchers.IO) { Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS).walkTopDown().maxDepth(4).filter { it.isFile && it.isApp() }.sortedByDescending { it.lastModified() }.take(30).toList() } }
    LaunchedEffect(show) { if (show && own == null) own = withContext(Dispatchers.IO) { val pm = App.it.packageManager; pm.getInstalledApplications(0).filter { it.flags and ApplicationInfo.FLAG_SYSTEM == 0 && it.packageName != App.it.packageName }.map { Own(it.loadLabel(pm).toString(), it) }.sortedBy { it.label.lowercase() } } }
    LazyColumn(contentPadding = pagePad, verticalArrangement = gap) {
        item { Targets(d, to) }
        item { Box1 { Column(verticalArrangement = gap) {
            Text("Elige uno o varios archivos APK, APKS, XAPK o APKM guardados en este teléfono.")
            Big("Elegir archivos", Icons.Rounded.FolderOpen, busy = busy.value, onClick = pick)
            Row(Modifier.fillMaxWidth().clickable { grant = !grant }, verticalAlignment = Alignment.CenterVertically) { Column(Modifier.weight(1f)) { Text("Dar todos los permisos al instalar"); Text("La app no preguntará después", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }; Switch(grant, null) }
        } } }
        item { Group { Line(Icons.Rounded.CloudDownload, "Descargar con código o enlace", "Códigos de Downloader y enlaces directos") { Nav.go(Screen.On(d.id, Tool.DOWNLOAD)) }
            Line(Icons.Rounded.Smartphone, if (show) "Ocultar las apps de este teléfono" else "Enviar una app de este teléfono", "Instala en ${d.name} algo que ya tienes aquí") { show = !show } } }
        if (show) {
            val o = own
            if (o == null) item { Loading("Leyendo tus apps") } else {
                item { OutlinedTextField(find, { find = it }, Modifier.fillMaxWidth(), placeholder = { Text("Buscar en este teléfono") }, singleLine = true, shape = RoundedCornerShape(14.dp)) }
                items(o.filter { find.isBlank() || it.label.contains(find, true) }, { it.info.packageName }) { a ->
                    val b by produceState<Bitmap?>(null) { value = withContext(Dispatchers.IO) { runCatching { a.info.loadIcon(App.it.packageManager).toBitmap(96, 96) }.getOrNull() } }
                    Box1(pad = 12.dp) { Row(verticalAlignment = Alignment.CenterVertically) { AppIcon(b); Text(a.label, Modifier.weight(1f).padding(horizontal = 14.dp), style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        TextButton({ targets().forEach { t -> Tasks.run("Instalar ${a.label}", t.name, t.id) { with(Apps) { put(Hub.links[t.id] ?: throw java.io.IOException("${t.name} está desconectado"), t, Apps.Bundle(listOf(File(a.info.sourceDir)) + a.info.splitSourceDirs.orEmpty().map(::File), emptyList(), a.info.packageName), grant) } } } }) { Text("Instalar") } } }
                }
            }
        }
        if (!show && near.isNotEmpty()) {
            item { Heading("En tus descargas") }
            items(near, { it.path }) { f -> Box1(pad = 12.dp) { Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f).padding(horizontal = 4.dp)) { Text(f.name, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis); Text(size(f.length()), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                TextButton({ targets().forEach { installOn(it, f, grant) } }) { Text("Instalar") } } } }
        }
        item { Note("Si una app dividida es para otro tipo de procesador o pantalla, el equipo puede rechazarla.") }
    }
}

@Composable fun DownloadScreen(d: Device, l: Link) = Page("Descargar app", d.name) {
    var t by rememberSaveable { mutableStateOf("") }
    val to = remember { mutableStateOf(setOf(d.id)) }; var turn by remember { mutableIntStateOf(0) }
    val done = Tasks.all.count { !it.active }
    val files = remember(turn, done) { Store.folder("Descargas").listFiles()?.filter { it.isApp() }?.sortedByDescending { it.lastModified() }.orEmpty() }
    LaunchedEffect(Inbox.text) { Inbox.text?.let { t = it; Inbox.text = null } }
    fun get(install: Boolean) {
        val url = Fetch.address(t) ?: return Ui.say("Escribe un código numérico o un enlace completo")
        val where = Hub.saved.filter { it.id in to.value }
        Tasks.run("Descargar ${t.trim().removePrefix("https://").take(40)}", "A este teléfono", "red") {
            val f = with(Fetch) { download(url) }
            if (install) { if (!f.isApp()) throw java.io.IOException("Se descargó «${f.name}», pero no es una app"); withContext(Dispatchers.Main) { where.forEach { installOn(it, f) } } } else after = "Abrir" to { openFile(f) }
            "Guardado en Descargas: ${f.name}"
        }
    }
    LazyColumn(contentPadding = pagePad, verticalArrangement = gap) {
        item { Targets(d, to) }
        item { Box1 { Column(verticalArrangement = gap) {
            Field(t, { t = it }, "Código o enlace", type = KeyboardType.Uri)
            Note("Sirven los códigos de la app Downloader (aftv.news) y los enlaces directos a un APK.")
            Big("Descargar e instalar", Icons.Rounded.InstallMobile, enabled = t.isNotBlank()) { get(true) }
            Soft("Solo descargar", Icons.Rounded.Download, Modifier.fillMaxWidth(), t.isNotBlank()) { get(false) }
            Note("Instala solo apps de sitios en los que confíes.", icon = Icons.Rounded.Shield)
        } } }
        if (files.isNotEmpty()) item { Heading("Ya descargadas") }
        items(files, { it.path }) { f -> Box1(pad = 12.dp) { Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) { Text(f.name, maxLines = 2, overflow = TextOverflow.Ellipsis); Text(size(f.length()), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            TextButton({ Hub.saved.filter { it.id in to.value }.forEach { installOn(it, f) } }) { Text("Instalar") }
            IconButton({ Ui.ask("¿Eliminar ${f.name}?", "Se borra de este teléfono.", "Eliminar", true) { f.delete(); turn++ } }) { Icon(Icons.Rounded.Delete, "Eliminar ${f.name}") }
        } } }
    }
}
